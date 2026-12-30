package `in`.home.tvremote

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SettingsTest {
    private val saved = RuntimeEnvironment.getApplication().getSharedPreferences("test", Context.MODE_PRIVATE)
    @Test fun `each TV keeps its own address`() {
        SavedSettings(saved, "sony").setWakes("sony", "40:B8:9A:00:00:01"); val settings = SavedSettings(saved, "nokia"); assertEquals("40:B8:9A:00:00:01", settings.wakes("sony")); assertNull(settings.wakes("nokia"))
        settings.setWakes("sony", null); assertNull(settings.wakes("sony"))
    }

    @Test fun `an address saved by an earlier version stays with the TV it was for`() {
        saved.edit().putString("hardwareAddress", "40:B8:9A:00:00:01").commit(); val settings = SavedSettings(saved, "sony")
        assertEquals("40:B8:9A:00:00:01", settings.wakes("sony")); assertNull(settings.wakes("nokia")); assertFalse(saved.contains("hardwareAddress"))
    }

    @Test fun `only newer, well-formed versions count`() {
        val sha = "a".repeat(64); fun listed(code: Long = 20, sum: String = sha, size: Long = 1_300_000) = """{"versionCode":$code,"sha256":"$sum","size":$size}"""
        assertEquals(NewVersion(20, sha, 1_300_000), newVersion(listed(), 19)); assertEquals(sha, newVersion(listed(sum = sha.uppercase()), 19)?.sha256)
        for (bad in listOf(listed(code = 19), listed(code = 3), listed(sum = "12"), listed(size = 0), listed(size = 900_000_000), "", "404: Not Found", "{}")) assertNull(bad, newVersion(bad, 19))
    }
}
