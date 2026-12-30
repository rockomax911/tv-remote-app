package `in`.home.tvremote

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.Collections

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SavedTvsTest {
    private val saved = RuntimeEnvironment.getApplication().getSharedPreferences("test", Context.MODE_PRIVATE)
    private val sony = SavedTv("s", "KDL-43W950C", "192.168.1.3")
    private val nokia = SavedTv("n", "Android TV", "192.168.1.13")

    @Test fun `the TV paired with an earlier version is kept`() {
        saved.edit().putString("tvKey", "s").putString("address", "192.168.1.3").commit()
        assertEquals(listOf(SavedTv("s", "", "192.168.1.3", knows = SavedTv.SHARED_NAME)), SavedTvs(saved).all); assertFalse(saved.contains("tvKey")); assertEquals(1, SavedTvs(saved).all.size)
    }

    @Test fun `a TV keeps knowing this phone by the old shared name until it is paired again`() {
        saved.edit().putString("tvs", """[{"key":"s","name":"Home","address":"192.168.1.3","named":true}]""").commit()
        val tvs = SavedTvs(saved); fun knows() = SavedTvs(saved).all.associate { it.key to it.knows }
        tvs.use("s", address = "192.168.1.9"); tvs.rename("s", "Hall"); tvs.use("n", nokia.name, nokia.address); assertEquals(mapOf("s" to SavedTv.SHARED_NAME, "n" to SavedTv.OWN_NAME), knows())
        tvs.paired("s"); assertEquals(SavedTv.OWN_NAME, knows()["s"]); assertEquals("Hall", tvs.all.first { it.key == "s" }.name)
    }

    @Test fun `remembers every TV, the last used first`() {
        val tvs = SavedTvs(saved); assertTrue(tvs.all.isEmpty())
        tvs.use("s", sony.name, sony.address); tvs.use("n", nokia.name, nokia.address); assertEquals(listOf(nokia, sony), SavedTvs(saved).all)
        tvs.use("s", address = "192.168.1.9"); assertEquals(listOf(sony.copy(address = "192.168.1.9"), nokia), tvs.all)
        tvs.rename("s", "Home"); tvs.use("s", "KDL-43W950C"); assertEquals("a chosen name stays", "Home", SavedTvs(saved).all[0].name); tvs.rename("s", ""); tvs.use("s", "KDL-43W950C"); assertEquals("KDL-43W950C", tvs.all[0].name)
    }

    private val closed = Collections.synchronizedList(mutableListOf<String>())
    private fun connect(vararg millis: Pair<SavedTv, Long>, grace: Long = 300) = connectToOne(millis.map { it.first }, { tv ->
        val wait = millis.first { it.first == tv }.second; Thread.sleep(Math.abs(wait)); if (wait < 0) throw IOException(tv.key); tv.key
    }, { closed += it }, grace)

    @Test fun `connects to the TV that is here`() { assertEquals("n", connect(sony to -10, nokia to 60)); assertEquals("n", connect(sony to 900, nokia to 10)); Thread.sleep(1000); assertEquals("late, so closed", listOf("s"), closed) }
    @Test fun `prefers the one used last`() { assertEquals("s", connect(sony to 150, nokia to 10)); Thread.sleep(50); assertEquals(listOf("n"), closed) }
    @Test fun `says what went wrong with the one used last`() { assertEquals("s", assertThrows(IOException::class.java) { connect(sony to -60, nokia to -10) }.message); assertTrue(closed.isEmpty()) }
}
