package `in`.home.tvremote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume

data class FoundTv(val name: String, val address: String)

/** Everything the remote asks of the TV. Sending returns false if the TV could not be reached. */
interface TvLink {
    val isPaired: Boolean
    /** Every TV this phone is paired with. */
    val tvs: List<SavedTv>
    /** The key of the one in use, or used last. */
    val tv: String
    /** Connects to that TV and no other; [connect] takes whichever is here. Also gets fresh news of whether it is on. */
    fun use(tv: String)
    fun rename(tv: String, name: String)
    fun connect()
    suspend fun press(key: Key): Boolean
    suspend fun hold(key: Key, down: Boolean): Boolean
    suspend fun open(link: String): Boolean
    /** Pairs with the TV at this address, or if empty, with the one found on the network apart from [except]. */
    fun pair(address: String = "", except: String = "")
    fun enterCode(code: String)
    fun cancelPairing()
    fun wake(hardwareAddress: String)
    /** The address needed to wake the TV, which only Sony TVs share. */
    suspend fun hardwareAddress(at: String): String?
}

/** [TvLink] over Google's Android TV Remote protocol. */
internal class GoogleTvLink(private val google: GoogleRemote) : TvLink {
    override val isPaired get() = google.isPaired
    override val tvs: List<SavedTv> get() = google.pairedTvs()
    override val tv: String get() = google.pairedTv()
    override fun use(tv: String) = google.use(tv)
    override fun rename(tv: String, name: String) = google.rename(tv, name)
    override fun connect() = google.start()
    override suspend fun press(key: Key) = sent { google.key(key.code, GoogleRemote.PRESS, it) }
    override suspend fun hold(key: Key, down: Boolean) = sent { google.key(key.code, if (down) GoogleRemote.DOWN else GoogleRemote.UP, it) }
    override suspend fun open(link: String) = sent { google.open(link, it) }
    override fun pair(address: String, except: String) = google.pair(address, except)
    override fun enterCode(code: String) = google.enterCode(code)
    override fun cancelPairing() = google.cancelPairing()
    override fun wake(hardwareAddress: String) { Thread { TvFinder.wake(hardwareAddress) }.start() }

    private suspend fun sent(send: (GoogleRemote.Done) -> Unit): Boolean =
        suspendCancellableCoroutine { waiting -> send(GoogleRemote.Done { ok -> waiting.resume(ok) }) }

    override suspend fun hardwareAddress(at: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val request = URL("http://$at/sony/system").openConnection() as HttpURLConnection
            request.connectTimeout = 4000
            request.readTimeout = 4000
            request.doOutput = true
            request.outputStream.use { it.write("""{"method":"getSystemSupportedFunction","params":[],"id":1,"version":"1.0"}""".toByteArray()) }
            val features = JSONObject(request.inputStream.bufferedReader().use { it.readText() }).getJSONArray("result").getJSONArray(0)
            (0 until features.length()).map(features::getJSONObject).first { it.getString("option") == "WOL" }.getString("value")
                .takeIf { Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}").matches(it) }
        }.getOrNull()
    }

    companion object {
        fun readTvs(json: String): List<FoundTv> = JSONArray(json).let { list ->
            (0 until list.length()).map { list.getJSONObject(it) }.map { FoundTv(it.getString("name"), it.getString("address")) }
        }
    }
}
