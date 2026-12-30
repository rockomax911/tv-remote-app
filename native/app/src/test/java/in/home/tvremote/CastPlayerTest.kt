package `in`.home.tvremote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.DataInputStream
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Against a pretend Cast TV that answers as the Bravia did. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class CastPlayerTest {
    private val door = ServerSocket(0)
    private val heard = LinkedBlockingQueue<JSONObject>()
    @Volatile private var line: Socket? = null
    @Volatile private var open = false
    @Volatile private var slow = false
    private val player = CastPlayer(CoroutineScope(Dispatchers.Default)) { Socket("127.0.0.1", door.localPort) }

    init {
        thread(isDaemon = true) {
            try { while (true) { val s = door.accept(); line = s; thread(isDaemon = true) { listen(s) } } } catch (e: IOException) { }
        }
    }
    @After fun close() = door.close()

    private fun listen(s: Socket) = try {
        val input = DataInputStream(s.getInputStream())
        while (true) {
            val m = CastPlayer.readMessage(input) ?: continue
            when (m.getString("type")) { "PING", "CONNECT" -> continue; "LAUNCH" -> if (!slow) { open = true; apps() }; "GET_STATUS" -> apps() }
            heard += m
        }
    } catch (e: IOException) { }

    private fun say(m: JSONObject) { line!!.getOutputStream().write(CastPlayer.envelope("sender-0", "any", m.toString(), "receiver-0")) }
    private fun apps() = say(JSONObject().put("type", "RECEIVER_STATUS").put("status", JSONObject().put("applications", JSONArray().apply {
        if (open) put(JSONObject().put("appId", "CC1AD845").put("transportId", "web-1").put("sessionId", "s-1"))
    })))
    private fun media(state: String, at: Double = 0.0, why: String? = null, id: Int = 7, link: String = "http://192.168.1.2:9/a.mp4") = say(JSONObject().put("type", "MEDIA_STATUS").put("status", JSONArray().put(
        JSONObject().put("mediaSessionId", id).put("playerState", state).put("currentTime", at).put("media", JSONObject().put("contentId", link)).apply { why?.let { put("idleReason", it) } })))
    private fun next(type: String): JSONObject { while (true) { val m = heard.poll(5, TimeUnit.SECONDS) ?: throw AssertionError("no $type"); if (m.getString("type") == type) return m } }
    private fun becomes(want: Showing) { val end = System.nanoTime() + 6e9.toLong(); while (player.showing.value != want && System.nanoTime() < end) Thread.sleep(10); assertEquals(want, player.showing.value) }
    private fun playing() { player.play(FakeVideo(), "tv"); next("LOAD"); media("PLAYING", 30.0); becomes(Showing.Playing) }

    @Test fun `opens the player, plays, pauses, skips and ends`() {
        player.play(FakeVideo("आजी 1.mp4"), "tv"); assertEquals(Showing.Starting, player.showing.value); assertEquals("CC1AD845", next("LAUNCH").getString("appId"))
        next("LOAD").getJSONObject("media").run { assertEquals("http://192.168.1.2:9/आजी 1.mp4", getString("contentId")); assertEquals("video/mp4", getString("contentType")) }
        media("PLAYING", link = "http://something/else", id = 3); Thread.sleep(150); assertEquals("news of an older video", Showing.Starting, player.showing.value)
        media("PLAYING", 30.0, link = "http://192.168.1.2:9/आजी 1.mp4"); becomes(Showing.Playing)
        player.playPause(); assertEquals(7, next("PAUSE").getInt("mediaSessionId")); media("PAUSED", 40.0); becomes(Showing.Paused); Thread.sleep(100)
        player.skip(10); player.skip(10); player.skip(-10); assertEquals(listOf(50.0, 60.0, 50.0), List(3) { next("SEEK").getDouble("currentTime") })
        player.playPause(); next("PLAY"); becomes(Showing.Playing)
        media("IDLE", why = "FINISHED"); becomes(Showing.Ended); assertEquals("s-1", next("STOP").getString("sessionId"))
    }

    @Test fun `stopping closes the player`() { playing(); player.stop(); becomes(Showing.Ended); assertEquals("s-1", next("STOP").getString("sessionId")) }

    @Test fun `stopping while the player is still opening closes it once it is there`() {
        slow = true; player.play(FakeVideo(), "tv"); next("LAUNCH"); player.stop(); becomes(Showing.Ended); assertEquals(null, heard.poll(300, TimeUnit.MILLISECONDS))
        open = true; apps(); assertEquals("s-1", heard.poll(5, TimeUnit.SECONDS)?.also { assertEquals("STOP", it.getString("type")) }?.getString("sessionId")); assertEquals(Showing.Ended, player.showing.value)
    }

    @Test fun `finds the video again after a Wi-Fi drop`() {
        playing(); line!!.close(); next("GET_STATUS"); Thread.sleep(200); assertEquals(Showing.Playing, player.showing.value); media("PAUSED", 50.0); becomes(Showing.Paused); player.skip(10); assertEquals(60.0, next("SEEK").getDouble("currentTime"), .01)
    }

    @Test fun `turns, and carries on from the same moment`() {
        playing(); player.turn(); next("LOAD").run { assertEquals("http://192.168.1.2:9/1/a.mp4", getJSONObject("media").getString("contentId")); assertEquals(30.0, getDouble("currentTime"), 1.0); assertEquals(true, getBoolean("autoplay")) }
        becomes(Showing.Turning); player.turn(); player.skip(10)
        media("IDLE", why = "INTERRUPTED"); media("PLAYING", 31.0, id = 8, link = "http://192.168.1.2:9/1/a.mp4"); becomes(Showing.Playing); assertEquals("nothing else sent", null, heard.poll(200, TimeUnit.MILLISECONDS))
        player.playPause(); assertEquals(8, next("PAUSE").getInt("mediaSessionId")); media("PAUSED", 40.0, id = 8); Thread.sleep(100)
        player.turn(); next("LOAD").run { assertEquals("http://192.168.1.2:9/2/a.mp4", getJSONObject("media").getString("contentId")); assertEquals(40.0, getDouble("currentTime"), .01); assertEquals(false, getBoolean("autoplay")) }
    }

    @Test fun `a Wi-Fi drop while turning sends it again`() {
        playing(); player.turn(); next("LOAD"); line!!.close(); assertEquals("http://192.168.1.2:9/1/a.mp4", next("LOAD").getJSONObject("media").getString("contentId")); media("PLAYING", 31.0, id = 8, link = "http://192.168.1.2:9/1/a.mp4"); becomes(Showing.Playing)
    }

    @Test fun `ends if something else was opened on the TV`() { playing(); open = false; apps(); becomes(Showing.Ended) }

    @Test fun `a video it can't play`() { player.play(FakeVideo(), "tv"); next("LOAD"); say(JSONObject().put("type", "LOAD_FAILED")); becomes(Showing.CannotPlay) }

    @Test fun `a TV without Cast`() { door.close(); player.play(FakeVideo(), "tv"); becomes(Showing.NoAnswer) }

    @Test fun `a second video takes over`() { playing(); player.play(FakeVideo("b.mp4"), "tv"); assertEquals("http://192.168.1.2:9/b.mp4", next("LOAD").getJSONObject("media").getString("contentId")); media("PLAYING", id = 8, link = "http://192.168.1.2:9/b.mp4"); becomes(Showing.Playing) }
}
