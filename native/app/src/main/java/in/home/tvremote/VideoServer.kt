package `in`.home.tvremote

import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** A video saved on this phone. */
interface VideoFile {
    val name: String
    val type: String
    val size: Long
    /** Reads from this many bytes in. */
    fun open(from: Long): InputStream
}

/** A video on its way to the TV. */
interface SentVideo {
    val name: String
    val type: String
    /** Whether it can be shown another way up. */
    val canTurn: Boolean
    /** Where the TV at this address can get it, turned clockwise by this many quarters. */
    fun link(tv: String, quarters: Int = 0): String
}

/**
 * Hands one video to the TV over home Wi-Fi, in the pieces its player asks for, so skipping works.
 * The link can't be guessed, is new each time (players remember where they stopped by link), and works only for the TV.
 */
class VideoServer(private val file: VideoFile) : SentVideo, AutoCloseable {
    override val name get() = file.name
    override val type get() = file.type
    private val turner = Mp4Turner.find(file)
    override val canTurn get() = turner != null
    private val secret = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    private val socket = ServerSocket(0)
    private val busy = AtomicInteger()
    @Volatile private var lastUsed = System.nanoTime()
    @Volatile private var tv: InetAddress? = null

    /** How long since the TV last wanted anything. A paused player keeps its connection open, so it is not idle. */
    val idleMillis get() = if (busy.get() > 0) 0 else (System.nanoTime() - lastUsed) / 1_000_000

    init {
        thread(isDaemon = true, name = "video") {
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (e: IOException) { break }
                thread(isDaemon = true, name = "video-part") { serve(client) }
            }
        }
    }

    override fun link(tv: String, quarters: Int): String {
        val address = InetAddress.getByName(tv)
        this.tv = address
        // This phone's own address, as seen from the TV's network. Nothing is sent.
        val here = java.net.DatagramSocket().use { it.connect(address, 9); it.localAddress.hostAddress }
        return "http://$here:${socket.localPort}/$secret/$quarters/" + URLEncoder.encode(file.name, "UTF-8").replace("+", "%20")
    }

    private fun serve(client: Socket) {
        busy.incrementAndGet()
        try { client.use { if (it.inetAddress == tv) answer(it) } } catch (e: IOException) { /* the player stopped or skipped */ }
        finally { lastUsed = System.nanoTime(); busy.decrementAndGet() }
    }

    private fun answer(client: Socket) {
        client.soTimeout = 15_000
        val request = readHead(client.getInputStream()) ?: return
        val (method, path) = request.first().split(' ').let { it[0] to it.getOrElse(1) { "" } }
        val out = client.getOutputStream()
        fun head(status: String, vararg lines: String) =
            out.write((listOf("HTTP/1.1 $status", *lines, "Connection: close").joinToString("\r\n") + "\r\n\r\n").toByteArray())

        if (method != "GET" && method != "HEAD") { head("405 Method Not Allowed", "Content-Length: 0"); return }
        val quarters = path.removePrefix("/$secret/").takeIf { it != path }?.substringBefore('/')?.toIntOrNull()?.takeIf { it in 0..3 }
        if (quarters == null) { head("404 Not Found", "Content-Length: 0"); return }
        val asks = request.firstOrNull { it.startsWith("range:", ignoreCase = true) }?.substringAfter(':')?.trim()
        val part = if (asks == null) 0 until file.size else partOf(asks, file.size)
        if (part == null) { head("416 Range Not Satisfiable", "Content-Range: bytes */${file.size}", "Content-Length: 0"); return }
        val length = part.last - part.first + 1
        val about = arrayOf("Content-Type: ${file.type}", "Accept-Ranges: bytes", "Content-Length: $length")
        if (asks == null) head("200 OK", *about) else head("206 Partial Content", *about, "Content-Range: bytes ${part.first}-${part.last}/${file.size}")
        if (method == "HEAD") return
        val numbers = if (quarters == 0) null else turner?.turned(quarters)
        file.open(part.first).use { video ->
            val piece = ByteArray(64 * 1024)
            var left = length
            while (left > 0) {
                val read = video.read(piece, 0, minOf(left, piece.size.toLong()).toInt())
                if (read < 0) break
                if (numbers != null) putOver(piece, read, part.last + 1 - left, numbers, turner!!.at)
                out.write(piece, 0, read)
                left -= read
            }
        }
    }

    private fun readHead(from: InputStream): List<String>? {
        val text = StringBuilder()
        while (!text.endsWith("\r\n\r\n")) {
            val c = from.read()
            if (c < 0 || text.length > 16_000) return null
            text.append(c.toChar())
        }
        return text.trim().lines()
    }

    override fun close() = socket.close()

    companion object {
        /** Replaces whatever part of [new], which belongs at [newAt] in the file, falls in this piece. */
        private fun putOver(piece: ByteArray, length: Int, pieceAt: Long, new: ByteArray, newAt: Long) {
            val from = maxOf(pieceAt, newAt)
            val to = minOf(pieceAt + length, newAt + new.size)
            if (from < to) new.copyInto(piece, (from - pieceAt).toInt(), (from - newAt).toInt(), (to - newAt).toInt())
        }

        /** The bytes a player asks for, such as "bytes=500-" or "bytes=-500", or null if there are none. */
        fun partOf(asks: String, size: Long): LongRange? {
            val (from, to) = Regex("""bytes=(\d*)-(\d*).*""").matchEntire(asks)?.destructured ?: return 0 until size
            val part = when {
                from.isNotEmpty() -> (from.toLongOrNull() ?: return null)..minOf(to.toLongOrNull() ?: Long.MAX_VALUE, size - 1)
                to.isNotEmpty() -> maxOf(0, size - (to.toLongOrNull() ?: return null)) until size
                else -> 0 until size
            }
            return part.takeUnless { it.isEmpty() }
        }
    }
}
