package `in`.home.tvremote

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class VideoServerTest {
    private val video = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private val server = VideoServer(object : VideoFile {
        override val name = "आजीचा वाढदिवस 1.mp4"
        override val type = "video/mp4"
        override val size = video.size.toLong()
        override fun open(from: Long) = video.inputStream().also { it.skip(from) }
    })
    private fun get(link: String, range: String? = null, method: String = "GET") = (URL(link).openConnection() as HttpURLConnection).apply {
        connectTimeout = 3000; readTimeout = 3000; requestMethod = method; range?.let { setRequestProperty("Range", it) }
    }
    @After fun close() = server.close()

    @Test fun `gives the whole video or any part of it`() {
        val link = server.link("127.0.0.1"); assertTrue(link, link.endsWith("%201.mp4"))
        get(link).run { assertEquals(200, responseCode); assertEquals("video/mp4", contentType); assertArrayEquals(video, inputStream.readBytes()) }
        get(link, "bytes=1000-").run { assertEquals(206, responseCode); assertEquals("bytes 1000-299999/300000", getHeaderField("Content-Range")); assertArrayEquals(video.copyOfRange(1000, 300_000), inputStream.readBytes()) }
        get(link, "bytes=5-9").run { assertArrayEquals(video.copyOfRange(5, 10), inputStream.readBytes()) }
        get(link, "bytes=300000-").run { assertEquals(416, responseCode) }
        get(link, method = "HEAD").run { assertEquals(200, responseCode); assertEquals("300000", getHeaderField("Content-Length")) }
    }

    @Test fun `only for the TV, and only with the link`() {
        val link = server.link("127.0.0.1")
        assertEquals(404, get(link.replace(Regex("/[0-9a-f]{32}/"), "/guess/")).responseCode)
        assertEquals(405, get(link, method = "DELETE").responseCode)
        server.link("192.168.1.3"); assertTrue(runCatching { get(link).responseCode }.getOrDefault(-1) != 200)
    }

    @Test fun `turns the picture and nothing else`() {
        val small = javaClass.getResource("/small.mp4")!!.readBytes()
        VideoServer(object : VideoFile { override val name = "small.mp4"; override val type = "video/mp4"; override val size = small.size.toLong(); override fun open(from: Long) = small.inputStream().also { it.skip(from) } }).use { server ->
            assertTrue(server.canTurn); assertArrayEquals(small, get(server.link("127.0.0.1")).inputStream.readBytes())
            for (quarters in 1..3) {
                val link = server.link("127.0.0.1", quarters); val turned = get(link).inputStream.readBytes(); java.io.File("build/turned-$quarters.mp4").writeBytes(turned)
                val changed = small.indices.filter { small[it] != turned[it] }; assertEquals(small.size, turned.size); assertTrue(changed.last() - changed.first() < Mp4Turner.NUMBERS)
                val middle = changed.first() + 2; assertArrayEquals("in parts", turned, get(link, "bytes=0-${middle - 1}").inputStream.readBytes() + get(link, "bytes=$middle-").inputStream.readBytes())
            }
            assertEquals(404, get(server.link("127.0.0.1", 7)).responseCode)
        }
    }

    @Test fun `only an MP4 can be turned`() = assertEquals(false, server.canTurn)

    @Test fun `parts`() {
        assertEquals(90L..99L, VideoServer.partOf("bytes=-10", 100)); assertEquals(0L..99L, VideoServer.partOf("bytes=0-500", 100))
        assertEquals(0L..99L, VideoServer.partOf("pages=1", 100)); assertNull(VideoServer.partOf("bytes=100-", 100)); assertNull(VideoServer.partOf("bytes=9-5", 100))
    }
}
