package `in`.home.tvremote

import android.annotation.SuppressLint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** How a video sent from this phone is getting on. The last three are endings. */
enum class Showing { Starting, Turning, Playing, Paused, Ended, CannotPlay, NoAnswer }

/** Plays a video from this phone on the TV. */
interface VideoPlayer {
    /** Null until something has been sent. */
    val showing: StateFlow<Showing?>
    val canTurn: Boolean
    fun play(video: SentVideo, tv: String)
    fun playPause()
    fun skip(seconds: Int)
    /** Shows it a quarter further clockwise, from the same moment on. */
    fun turn()
    /** Ends the video, and the TV goes back to what it was showing. */
    fun stop()
}

/**
 * [VideoPlayer] over Google Cast, which nearly every Android TV and Google TV has built in. The TV fetches the video itself.
 * Messages are JSON in small protobuf envelopes over TLS. "receiver-0" is the TV; its player has an address of its own.
 */
class CastPlayer(private val scope: CoroutineScope, private val connect: (String) -> Socket = ::castSocket) : VideoPlayer {
    override val showing = MutableStateFlow<Showing?>(null)
    override val canTurn get() = session?.video?.canTurn == true
    private var job: Job? = null
    @Volatile private var session: Session? = null
    private val inOrder = Dispatchers.IO.limitedParallelism(1)

    override fun play(video: SentVideo, tv: String) {
        val before = session
        val mine = Session(video, tv)
        session = mine
        showing.value = Showing.Starting
        job?.cancel()
        job = scope.launch(Dispatchers.IO) { before?.close(); mine.run() }
    }

    override fun playPause() = command { it.playPause() }
    override fun skip(seconds: Int) = command { it.skip(seconds) }
    override fun turn() = command { it.turn() }
    override fun stop() = command { it.stop() }
    private fun command(action: (Session) -> Unit) {
        val now = session ?: return
        scope.launch(inOrder) { try { now.serial { action(now) } } catch (e: IOException) { /* it is reconnecting */ } }
    }

    private inner class Session(val video: SentVideo, private val tv: String) {
        private var socket: Socket? = null
        private var requests = 0
        private var closed = false
        private var player: String? = null      // the player's address on the TV
        private var playerSession: String? = null
        private var link: String? = null        // once the TV has been told to play it
        @Volatile private var media: Int? = null // the TV's number for this video
        private var quarters = 0
        private var paused = false              // was paused before being turned
        private var position = 0.0              // seconds, as of positionAt
        private var positionAt = 0L
        private var unwanted = false            // stopped while the TV was still opening its player

        inline fun <T> serial(action: () -> T): T = synchronized(this) { action() }

        suspend fun run() {
            var triesLeft = TRIES
            while (true) {
                try {
                    val open = connect(tv)
                    serial { if (closed) { open.close(); return }; socket = open }
                    talk(open) { triesLeft = TRIES }
                    return
                } catch (e: IOException) {
                    serial { socket?.close(); socket = null }
                    if (serial { closed }) return
                    // The TV carries on without us, so after a Wi-Fi drop find it again. Before the video starts, one more go is enough.
                    if (--triesLeft == 0 || (link == null && triesLeft < TRIES - 1)) { end(Showing.NoAnswer); return }
                    delay(2000)
                }
            }
        }

        private suspend fun talk(open: Socket, joined: () -> Unit) = coroutineScope {
            val input = DataInputStream(open.getInputStream().buffered())
            player = null
            serial {
                send(TV, CONNECTION, "CONNECT")
                if (link == null) send(TV, RECEIVER, "LAUNCH") { put("appId", PLAYER) } else send(TV, RECEIVER, "GET_STATUS")
            }
            val beat = launch { while (true) { delay(5000); try { serial { send(TV, HEARTBEAT, "PING") } } catch (e: IOException) { break } } }
            val patience = launch { delay(45_000); if (media == null) { try { serial { quitPlayer() } } catch (e: IOException) { /* gone anyway */ }; end(Showing.NoAnswer) } }
            try {
                while (!serial { closed }) {
                    ensureActive()
                    val message = readMessage(input) ?: continue
                    serial { if (!closed) heard(message, joined) }
                }
            } finally { beat.cancel(); patience.cancel(); open.close() }
        }

        private fun heard(message: JSONObject, joined: () -> Unit) {
            when (message.optString("type")) {
                "PING" -> send(TV, HEARTBEAT, "PONG")
                "RECEIVER_STATUS" -> {
                    val apps = message.optJSONObject("status")?.optJSONArray("applications")
                    val ours = (0 until (apps?.length() ?: 0)).map { apps!!.getJSONObject(it) }.find { it.optString("appId") == PLAYER }
                    val at = ours?.optString("transportId").orEmpty()
                    if (at.isEmpty()) { if (link != null) end(Showing.Ended); return } // something else was opened on the TV
                    if (at == player) return
                    player = at
                    playerSession = ours!!.optString("sessionId")
                    if (unwanted) { stop(); return }
                    joined()
                    send(at, CONNECTION, "CONNECT")
                    if (media == null) load(at) else send(at, MEDIA, "GET_STATUS")
                }
                "LAUNCH_ERROR" -> end(Showing.NoAnswer)
                "LOAD_FAILED", "LOAD_CANCELLED", "INVALID_REQUEST" -> if (media == null) { quitPlayer(); end(Showing.CannotPlay) }
                "MEDIA_STATUS" -> message.optJSONArray("status")?.optJSONObject(0)?.let(::mediaNews)
            }
        }

        private fun load(at: String) {
            val address = video.link(tv, quarters) // a new link each time it is turned, or the player would use what it already has
            link = address
            send(at, MEDIA, "LOAD") {
                put("autoplay", !paused)
                put("currentTime", position)
                put("media", JSONObject().put("contentId", address).put("contentType", video.type).put("streamType", "BUFFERED")
                    .put("metadata", JSONObject().put("metadataType", 0).put("title", video.name)))
            }
        }

        private fun mediaNews(status: JSONObject) {
            val id = status.optInt("mediaSessionId")
            // The player may still be talking about the video before this one.
            if (media == null && status.optJSONObject("media")?.optString("contentId") == link) media = id
            if (media != id) return
            position = status.optDouble("currentTime", position)
            positionAt = System.nanoTime()
            when (status.optString("playerState")) {
                "PLAYING" -> showing.value = Showing.Playing
                "PAUSED" -> showing.value = Showing.Paused
                "IDLE" -> when (status.optString("idleReason")) {
                    "ERROR" -> { quitPlayer(); end(Showing.CannotPlay) }
                    "FINISHED", "CANCELLED" -> { quitPlayer(); end(Showing.Ended) }
                    "INTERRUPTED" -> end(Showing.Ended) // another phone sent something
                }
            }
        }

        private fun now() = if (showing.value == Showing.Playing) position + (System.nanoTime() - positionAt) / 1e9 else position

        fun playPause() {
            val playing = showing.value == Showing.Playing
            position = now()
            positionAt = System.nanoTime()
            if (tell(if (playing) "PAUSE" else "PLAY")) showing.value = if (playing) Showing.Paused else Showing.Playing
        }

        fun skip(seconds: Int) {
            val to = maxOf(0.0, now() + seconds)
            if (tell("SEEK") { put("currentTime", to) }) { position = to; positionAt = System.nanoTime() } // so the next skip adds to this one
        }

        fun turn() {
            val at = player ?: return
            if (!video.canTurn || media == null || showing.value !in setOf(Showing.Playing, Showing.Paused)) return
            position = now()
            paused = showing.value == Showing.Paused
            quarters = (quarters + 1) % 4
            media = null // until the TV has it the new way up. If the connection drops before that, it's sent again.
            showing.value = Showing.Turning
            load(at)
        }

        fun stop() {
            // A player that is still opening can only be closed once it's there, so this stays connected until then.
            if (playerSession == null && socket != null && !closed) { unwanted = true; showing.value = Showing.Ended }
            else try { quitPlayer() } finally { end(Showing.Ended) }
        }

        private fun quitPlayer() { playerSession?.let { id -> send(TV, RECEIVER, "STOP") { put("sessionId", id) } } }

        private fun end(how: Showing) {
            serial { if (closed) return; close() }
            if (session === this && !unwanted) showing.value = how
        }

        fun close() { serial { closed = true; socket?.close() } }

        private fun tell(type: String, more: JSONObject.() -> Unit = {}): Boolean {
            val id = media ?: return false
            send(player ?: return false, MEDIA, type) { put("mediaSessionId", id); more() }
            return true
        }

        private fun send(to: String, about: String, type: String, more: JSONObject.() -> Unit = {}) {
            val out = socket?.getOutputStream() ?: throw IOException("not connected")
            out.write(envelope(to, about, JSONObject().put("type", type).put("requestId", ++requests).apply(more).toString()))
            out.flush()
        }
    }

    companion object {
        private const val PLAYER = "CC1AD845" // Google's own video player, on every Cast device
        private const val TV = "receiver-0"
        private const val TRIES = 6
        private const val CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
        private const val HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
        private const val RECEIVER = "urn:x-cast:com.google.cast.receiver"
        private const val MEDIA = "urn:x-cast:com.google.cast.media"

        /** Protobuf: version 0, from, to, namespace, text 0, the text; after its length in four bytes. */
        internal fun envelope(to: String, about: String, text: String, from: String = "sender-0"): ByteArray {
            val body = ByteArrayOutputStream()
            fun number(n: Int) { var left = n; while (left > 127) { body.write(left and 127 or 128); left = left ushr 7 }; body.write(left) }
            fun words(field: Int, s: String) { val b = s.toByteArray(); number(field shl 3 or 2); number(b.size); body.write(b) }
            number(1 shl 3); number(0); words(2, from); words(3, to); words(4, about); number(5 shl 3); number(0); words(6, text)
            return byteArrayOf((body.size() ushr 24).toByte(), (body.size() ushr 16).toByte(), (body.size() ushr 8).toByte(), body.size().toByte()) + body.toByteArray()
        }

        /** The text of the next message, or null if it isn't one we understand. */
        internal fun readMessage(from: DataInputStream): JSONObject? {
            val size = from.readInt()
            if (size !in 0..1_000_000) throw IOException("bad message")
            val body = ByteArray(size).also(from::readFully)
            var at = 0
            fun number(): Int { var n = 0; var shift = 0; while (true) { val b = body[at++].toInt(); n = n or (b and 127 shl shift); if (b >= 0) return n; shift += 7 } }
            return try {
                var text: String? = null
                while (at < size) {
                    val tag = number()
                    when (tag and 7) {
                        0 -> number()
                        2 -> { val length = number(); if (tag ushr 3 == 6) text = String(body, at, length); at += length }
                        else -> return null
                    }
                }
                text?.let(::JSONObject)
            } catch (e: IndexOutOfBoundsException) { null } catch (e: org.json.JSONException) { null }
        }
    }
}

/** TVs sign their own certificates for this, so there is nothing to check them against. The connection stays inside the home. */
private fun castSocket(tv: String): Socket {
    @SuppressLint("CustomX509TrustManager")
    val anyTv = object : X509TrustManager {
        @SuppressLint("TrustAllX509TrustManager") override fun checkClientTrusted(chain: Array<X509Certificate>, type: String) = Unit
        @SuppressLint("TrustAllX509TrustManager") override fun checkServerTrusted(chain: Array<X509Certificate>, type: String) = Unit
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
    }
    val plain = Socket()
    try {
        plain.connect(InetSocketAddress(tv, 8009), 6000)
        plain.tcpNoDelay = true
        plain.soTimeout = 15_000 // it answers a heartbeat every five seconds
        return SSLContext.getInstance("TLS").apply { init(null, arrayOf(anyTv), null) }.socketFactory.createSocket(plain, tv, 8009, true)
    } catch (e: IOException) { plain.close(); throw e }
}
