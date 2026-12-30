package `in`.home.tvremote

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import `in`.home.tvremote.ui.RemoteApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The real screens, drawn and touched on this computer, against a pretend TV. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h740dp-xhdpi", application = android.app.Application::class)
class ScreenTest {
    @get:Rule val compose = createComposeRule()
    private val tv = FakeTv()
    private val player = FakePlayer(tv)
    private val settings = FakeSettings(language = "en")
    private lateinit var remote: RemoteController
    private var spoke = 0
    private var updates = 0

    private fun open(app: String = "com.google.android.tvlauncher", on: Boolean = true) {
        remote = RemoteController(tv, player, settings, CoroutineScope(Dispatchers.Main.immediate), {})
        compose.setContent { val state by remote.state.collectAsState(); RemoteApp(state, remote, { spoke++ }, { remote.endListening() }, { updates++ }) }
        compose.runOnIdle {
            remote.start()
            if (tv.isPaired) { remote.ready("192.168.1.3"); remote.volume(9); remote.appOpened(app); remote.power(on) }
            tv.take()
        }
        compose.waitForIdle()
    }
    private fun key(name: String) = compose.onNode((hasText(name) or hasContentDescription(name)) and hasClickAction())
    private fun picture(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage("build/pictures/$name.png") }

    /** Every button is on the screen, big enough for a thumb, and its words fit inside it. */
    private fun everythingFits() {
        val root = compose.onRoot().getUnclippedBoundsInRoot()
        val buttons = compose.onAllNodes(hasClickAction())
        for (i in buttons.fetchSemanticsNodes().indices) {
            val b = buttons[i].getUnclippedBoundsInRoot()
            assertTrue("$b outside $root", b.left >= 0.dp && b.top >= 0.dp && b.right <= root.right && b.bottom <= root.bottom)
            assertTrue("$b too small", b.right - b.left >= 40.dp && b.bottom - b.top >= 40.dp)
        }
        val cut = compose.onAllNodes(hasText("", substring = true), useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { node ->
            val drawn = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(drawn)
drawn.firstOrNull()?.let { text ->
                val lines = 0 until text.lineCount
                val width = lines.maxOf { text.getLineRight(it) - text.getLineLeft(it) }
                val cutOff = width > text.size.width + 1 || text.multiParagraph.height > text.size.height + 2 || text.multiParagraph.didExceedMaxLines || lines.any(text::isLineEllipsized)
                val words = text.layoutInput.text.text
                val splitWord = text.lineCount > words.trim().split(' ', '\n', '\u200B').size
                if (cutOff || splitWord) "$words (letters ${width.toInt()} wide, room ${text.size.width}, lines ${text.lineCount})" else null
            }
        }
        assertEquals("words cut off", emptyList<String>(), cut)
    }

    private fun allScreens(size: String) {
        for (language in listOf("en", "mr")) {
            compose.runOnIdle { remote.setLanguage(language) }
            for ((name, app) in listOf("home" to "x", "youtube" to "com.google.android.youtube.tv", "netflix" to "com.netflix.ninja", "video" to "")) {
                compose.runOnIdle { player.showing.value = if (app == "") Showing.Playing else null; remote.appOpened(app) }
                picture("$size-$language-$name"); everythingFits()
            }
        }
    }
    @Test fun `fits a usual phone`() { open(); allScreens("usual") }
    @Test @Config(qualifiers = "w360dp-h592dp-xhdpi") fun `fits a short phone`() { open(); allScreens("short") }
    @Test @Config(qualifiers = "w412dp-h880dp-xhdpi") fun `fits a tall phone`() { open(); allScreens("tall") }
    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi") fun `fits a narrow phone`() { open(); allScreens("narrow") }

    @Test fun `fits with the largest usual text size`() { RuntimeEnvironment.setFontScale(1.3f); open(); allScreens("large") }

    @Test fun `every button sends its key`() {
        open("com.google.android.youtube.tv")
        for ((name, sent) in listOf("Up" to "Up", "Down" to "Down", "Left" to "Left", "Right" to "Right", "OK" to "Ok", "Back" to "Back",
            "Volume up" to "VolumeUp", "Volume down" to "VolumeDown", "Mute" to "Mute", "Turn off" to "Power")) {
            key(name).performTouchInput { click() }; compose.waitForIdle(); assertEquals(name, listOf(sent), tv.take())
            if (name == "Turn off") return
        }
    }

    @Test fun `a video from the phone has only what it needs`() {
        open(); compose.runOnIdle { player.showing.value = Showing.Playing }; compose.waitForIdle()
        for (name in listOf("Up", "OK", "Swipe")) key(name).assertDoesNotExist()
    }

    @Test fun `screen readers can press them too`() {
        open(); for ((name, sent) in listOf("Up" to "Up", "OK" to "Ok", "Mute" to "Mute", "Back" to "Back")) { key(name).performSemanticsAction(SemanticsActions.OnClick); compose.waitForIdle(); assertEquals(listOf(sent), tv.take()) }
    }

    @Test fun `holding repeats arrows, and is a long press for OK`() {
        open(); compose.mainClock.autoAdvance = false
        key("Up").performTouchInput { down(center) }; compose.mainClock.advanceTimeBy(1500); key("Up").performTouchInput { up() }; compose.mainClock.advanceTimeBy(100)
        val sent = tv.take(); assertTrue("$sent", sent.size in 4..9 && sent.all { it == "Up" }); compose.mainClock.advanceTimeBy(1000); assertEquals(emptyList<String>(), tv.take())
    }

    @Test fun `opens YouTube and Netflix, comes home, and speaks`() {
        open(); key("YouTube").performClick(); compose.waitForIdle(); assertEquals(TvApp.YouTube, remote.state.value.app); key("Home").performClick(); compose.waitForIdle()
        key("Netflix").performClick(); compose.waitForIdle(); assertEquals(TvApp.Netflix, remote.state.value.app); key("Home").performClick(); compose.waitForIdle()
        key("Speak to search YouTube").performClick(); compose.waitForIdle(); assertEquals(1, spoke)
    }

    @Test fun `swipe pad`() {
        open(); key("Swipe").performClick(); compose.waitForIdle(); picture("swipe"); assertTrue(settings.swiping); tv.take()
        val pad = compose.onNodeWithTag("pad")
        pad.performTouchInput { click() }; compose.waitForIdle(); assertEquals(listOf("Ok"), tv.take())
        pad.performTouchInput { down(center); repeat(9) { moveBy(androidx.compose.ui.geometry.Offset(10.dp.toPx(), 1f)) }; up() }; compose.waitForIdle(); assertEquals(listOf("Right", "Right"), tv.take())
        pad.performTouchInput { down(center); repeat(5) { moveBy(androidx.compose.ui.geometry.Offset(0f, -10.dp.toPx())) }; up() }; compose.waitForIdle(); assertEquals(listOf("Up"), tv.take())
        key("Arrows").performClick(); compose.waitForIdle(); key("Up").assertIsDisplayed()
    }

    @Test fun `sending a saved video`() {
        open(); compose.mainClock.autoAdvance = false; compose.runOnIdle { remote.share(FakeVideo()) }; compose.mainClock.advanceTimeBy(1200); compose.onRoot().captureRoboImage("build/pictures/video-starting.png")
        compose.mainClock.autoAdvance = true; compose.runOnIdle { player.showing.value = Showing.Playing }; picture("video-playing"); tv.take()
        for ((name, sent) in listOf("Pause" to "playPause", "Rewind" to "skip -10", "Forward" to "skip 10", "Rotate" to "turn", "Play" to "playPause", "Back" to "stop video")) {
            if (name == "Play") { compose.mainClock.advanceTimeBy(600); picture("video-paused") }
            key(name).performTouchInput { click() }; compose.waitForIdle(); assertEquals(name, listOf(sent), tv.take())
        }
        key("Up").assertIsDisplayed()
        compose.runOnIdle { player.showing.value = Showing.CannotPlay }; picture("video-cannot-play")
        compose.runOnIdle { player.canTurn = false; player.showing.value = Showing.Playing }; compose.waitForIdle(); key("Rotate").assertDoesNotExist()
        compose.runOnIdle { remote.share(null as SentVideo?) }; picture("video-cannot-send")
        compose.runOnIdle { remote.power(false); remote.share(FakeVideo()) }; picture("video-tv-off")
    }

    @Test fun `typing a search`() {
        open("com.google.android.youtube.tv"); key("Type").performClick(); compose.waitForIdle(); compose.onNodeWithTag("text").performTextInput("lata mangeshkar"); picture("type"); key("Search").performClick(); compose.waitForIdle()
        assertEquals(listOf("open https://www.youtube.com/results?search_query=lata%20mangeshkar"), tv.take()); assertEquals(Screen.Remote, remote.state.value.screen); picture("notice")
    }

    @Test fun `adding the first TV`() {
        val sony = tv.tvs; tv.isPaired = false; tv.tvs = emptyList(); compose.mainClock.autoAdvance = false; open(); compose.mainClock.advanceTimeBy(600); still("add-looking")
        compose.runOnIdle { remote.start(); tv.take(); remote.codeShown() }; compose.mainClock.autoAdvance = true; compose.waitForIdle()
        compose.onNodeWithTag("code").performTextInput("1cbdda"); picture("add-code"); key("Done").performClick(); compose.waitForIdle(); assertEquals(listOf("code 1CBDDA"), tv.take())
        compose.runOnIdle { remote.chooseTv(listOf(FoundTv("KDL-43W950C", "192.168.1.3"), FoundTv("", "192.168.1.9"))) }; picture("add-choose"); key("192.168.1.9").performClick(); compose.mainClock.autoAdvance = false; assertEquals(listOf("pair 192.168.1.9"), tv.take())
        compose.runOnIdle { remote.pairingFailed("lost") }; compose.mainClock.advanceTimeBy(500); still("add-stopped"); key("Try again").assertIsDisplayed()
        tv.shares = null; compose.runOnIdle { remote.addTv(); remote.codeShown(); tv.isPaired = true; tv.tvs = sony; remote.paired(); remote.ready("192.168.1.3"); remote.power(true) }; compose.mainClock.autoAdvance = true; picture("add-name")
        compose.onNodeWithTag("mac").performTextInput("5c1234abcdef"); key("Done").performClick(); compose.waitForIdle(); assertEquals("5C:12:34:AB:CD:EF", settings.wakes("sony")); picture("add-done"); key("Up").performTouchInput { click() }; compose.waitForIdle(); assertTrue(tv.take().contains("Up"))
    }

    @Test fun `the list of TVs`() {
        tv.tvs = listOf(SavedTv("sony", "Lounge Sony Bravia", "192.168.1.3"), SavedTv("nokia", "Upstairs Nokia TV", "192.168.1.13")); open(); key("Your TVs: Lounge Sony Bravia").performClick(); picture("tvs")
        key("Edit Upstairs Nokia TV").performClick(); compose.waitForIdle(); picture("tv-edit"); compose.onNodeWithTag("mac").performTextInput("5c1234abcdef"); compose.onNodeWithTag("name").performTextInput("My "); key("Done").performClick(); compose.waitForIdle()
        assertEquals("5C:12:34:AB:CD:EF", settings.wakes("nokia")); assertTrue(remote.state.value.tvs.any { "My" in it.name })
        compose.runOnIdle { remote.editTv("sony") }; compose.waitForIdle(); compose.onNodeWithTag("mac").assertDoesNotExist(); compose.onNodeWithTag("outside").performTouchInput { click(topCenter) }; compose.waitForIdle(); assertEquals(null, remote.state.value.panel)
        compose.runOnIdle { remote.setLanguage("mr"); remote.openTvs() }; picture("tvs-mr"); compose.runOnIdle { remote.editTv("nokia") }; picture("tv-edit-mr")
    }

    private fun still(name: String) = compose.onRoot().captureRoboImage("build/pictures/$name.png")

    @Test fun `the same remote, whatever the TV is doing`() {
        tv.tvs = listOf(SavedTv("sony", "Lounge Sony Bravia", "192.168.1.3"), SavedTv("nokia", "Upstairs Nokia TV", "192.168.1.13")); tv.tv = "nokia"; tv.shares = null; settings.setWakes("nokia", "5C:12:34:AB:CD:EF"); open(on = false)
        compose.mainClock.autoAdvance = false
        for (language in listOf("en", "mr")) {
            fun shot(name: String) { compose.mainClock.advanceTimeBy(2000); still("one-$name-$language"); everythingFits() }
            compose.runOnIdle { remote.setLanguage(language); remote.power(false) }; shot("off")
            compose.runOnIdle { remote.down(); remote.turnOn() }; shot("turning-on"); compose.runOnIdle { remote.stopTurningOn() }; shot("not-found")
            compose.runOnIdle { settings.setWakes("nokia", null); remote.turnOn(); settings.setWakes("nokia", "5C:12:34:AB:CD:EF") }; shot("problem")
            compose.runOnIdle { remote.ready("192.168.1.13"); remote.power(true) }; shot("on"); compose.runOnIdle { remote.turnOff() }; shot("turning-off")
        }
    }

    @Test fun `resting buttons send nothing`() {
        open(on = false); compose.waitForIdle()
        for (name in listOf("Up", "OK", "Home", "Volume up", "YouTube", "Speak to search YouTube")) { key(name).performTouchInput { click() }; compose.waitForIdle(); assertEquals(name, emptyList<String>(), tv.take()) }
        assertEquals(0, spoke); key("Turn on").performTouchInput { click() }; compose.mainClock.autoAdvance = false; compose.mainClock.advanceTimeBy(300); assertTrue(tv.take().contains("Power")); key("Stop").performClick(); compose.mainClock.advanceTimeBy(300); assertEquals(Switching.No, remote.state.value.switching)
    }

    @Test fun `a new version of the app`() {
        open(on = false); key("New version: tap to update").assertDoesNotExist(); compose.mainClock.autoAdvance = false
        for (language in listOf("en", "mr")) for (step in UpdateStep.entries) {
            compose.runOnIdle { remote.setLanguage(language); remote.updateNews(Update(step, 40)) }; compose.mainClock.advanceTimeBy(1000); still("update-$step-$language"); everythingFits()
        }
        compose.runOnIdle { remote.setLanguage("en"); remote.updateNews(Update(UpdateStep.Ready)) }; compose.mainClock.advanceTimeBy(500); key("New version: tap to update").performTouchInput { click() }; compose.mainClock.advanceTimeBy(300); assertEquals("works while the TV is off", 1, updates)
    }
    @Test @Config(qualifiers = "w320dp-h592dp-xhdpi") fun `a new version on a small phone`() { open(); compose.runOnIdle { remote.updateNews(Update(UpdateStep.Ready)) }; picture("update-small"); everythingFits() }

    @Test fun `listening for the TV`() { open(); compose.runOnIdle { remote.listening() }; picture("listen"); key("Done").performClick(); compose.waitForIdle(); assertEquals(Screen.Remote, remote.state.value.screen) }

    @Test fun `two TVs`() {
        tv.tvs += SavedTv("nokia", "Android TV", "192.168.1.13"); open(); picture("two-tvs"); everythingFits()
        key("Your TVs: KDL-43W950C").performClick(); compose.waitForIdle(); compose.onNodeWithTag("tv nokia").performClick(); compose.mainClock.autoAdvance = false; assertEquals(listOf("use nokia"), tv.take())
        compose.runOnIdle { remote.ready("192.168.1.13"); remote.power(true) }; compose.mainClock.autoAdvance = true; compose.waitForIdle(); key("Your TVs: Android TV").assertIsDisplayed()
        compose.runOnIdle { remote.power(false) }; picture("two-tvs-off"); key("Your TVs: Android TV, Off").performClick(); compose.waitForIdle(); compose.mainClock.autoAdvance = false; key("Add a TV").performClick(); compose.mainClock.advanceTimeBy(300); assertTrue(remote.state.value.panel is Panel.Adding)
    }

    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi") fun `two TVs on a narrow phone`() { tv.tvs += SavedTv("nokia", "Android TV", "192.168.1.13"); open(); picture("two-tvs-narrow"); everythingFits() }

    @Test fun `long TV names`() {
        tv.tvs = listOf(SavedTv("sony", "Lounge Sony Bravia", "192.168.1.3"), SavedTv("nokia", "Upstairs Nokia TV", "192.168.1.13")); open(); picture("long-names"); everythingFits()
        compose.runOnIdle { tv.shares = null; remote.useTv("nokia"); remote.ready("192.168.1.13"); remote.power(true) }; picture("long-names-2"); everythingFits()
    }

    @Test fun `language changes on the spot`() {
        open(); compose.onNode(hasContentDescription("Language")).performClick(); compose.waitForIdle(); compose.onNodeWithText("मराठी").performClick(); compose.waitForIdle()
        assertEquals("mr", settings.language); compose.onNodeWithText("बंद करा").assertIsDisplayed(); assertEquals(0, compose.onAllNodesWithText("Turn off").fetchSemanticsNodes().size)
    }
}
