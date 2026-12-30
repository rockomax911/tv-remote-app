package `in`.home.tvremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextTest {
    /** Every answer here came from the earlier version of the app, so the spelling has not changed. */
    @Test fun `Marathi in English letters, as before`() {
        val cases = javaClass.getResource("/letters.tsv")!!.readText().trim().lines().map { it.split('\t') }
        assertTrue(cases.size > 150)
        val wrong = cases.filter { (marathi, english) -> EnglishLetters.from(marathi) != english }.map { "${it[0]}: ${EnglishLetters.from(it[0])}, not ${it[1]}" }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test fun `YouTube links`() {
        val plain = "https://www.youtube.com/watch?v=abcdefghijk"
        for (link in listOf("https://m.youtube.com/watch?v=abcdefghijk&list=RD1", "https://youtube.com/shorts/abcdefghijk?feature=share", "https://www.youtube.com/live/abcdefghijk", "see https://youtu.be/abcdefghijk now")) assertEquals(plain, videoLink(link))
        for (link in listOf("hello", "https://example.com/watch?v=abcdefghijk", "https://www.youtube.com/@channel", "https://youtu.be/short")) assertNull(videoLink(link))
    }

    @Test fun `hardware addresses, however they are typed`() {
        for (a in listOf("5C:12:34:AB:CD:EF", "5c-12-34-ab-cd-ef", " 5c1234abcdef ")) assertEquals("5C:12:34:AB:CD:EF", readHardwareAddress(a))
        for (a in listOf("", "5C:12:34:AB:CD", "5C:12:34:AB:CD:EG", "00:00:00:00:00:00", "FF:FF:FF:FF:FF:FF", "192.168.1.13")) assertNull(a, readHardwareAddress(a))
    }
}
