package `in`.home.tvremote

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteControllerTest {
    private val time = TestScope(StandardTestDispatcher())
    private val tv = FakeTv()
    private val player = FakePlayer(tv)
    private val settings = FakeSettings()
    private val buzzes = mutableListOf<Buzz>()
    private val remote by lazy { RemoteController(tv, player, settings, time.backgroundScope, { buzzes += it }, { time.testScheduler.currentTime }) }
    private val state get() = remote.state.value

    private val adding get() = state.panel as Panel.Adding

    private fun run(vararg steps: () -> Unit) { steps.forEach { it() }; time.runCurrent() }
    private fun pass(millis: Long) { time.advanceTimeBy(millis); time.runCurrent() }
    private fun connected(app: String = "com.google.android.tvlauncher") { run({ remote.start() }, { remote.ready("192.168.1.3") }, { remote.appOpened(app) }, { remote.power(true) }); tv.take() }

    @Test fun `first start looks for a TV, asks its code and its name, and leads to the remote`() {
        tv.isPaired = false; tv.tvs = emptyList(); tv.shares = null
        run({ remote.start() }); assertEquals(listOf("pair "), tv.take()); assertFalse(adding.asksCode); run({ remote.closePanel() }); assertTrue("nothing else to do yet", state.panel is Panel.Adding)
        run({ remote.pairingFailed("notfound") }); assertEquals("keeps looking", listOf("pair "), tv.take()); assertEquals(R.string.add_hint, adding.text); assertFalse(adding.stopped)
        run({ remote.codeShown() }); assertTrue(adding.asksCode)
        run({ remote.enterCode("12xz") }); assertEquals(emptyList<String>(), tv.take()); assertEquals(R.string.code_format, adding.text)
        run({ remote.enterCode(" 1cbdda ") }); assertEquals(listOf("code 1cbdda"), tv.take())
        run({ remote.wrongCode() }); assertTrue(adding.asksCode); assertEquals(R.string.wrong_code, adding.text)
        tv.isPaired = true; tv.tvs = listOf(nokia); tv.tv = "nokia"
        run({ remote.paired() }); assertEquals(Panel.Details("nokia", new = true), state.panel); assertNull(state.tvs[0].shares)
        run({ remote.ready("192.168.1.13") }, { remote.power(true) }); assertEquals(Status.On, state.status); assertEquals("so its address is asked", false, state.tvs[0].shares)
        run({ remote.saveTv("nokia", "Upstairs", "5C-12-34-00-00-01") }); assertNull(state.panel); assertEquals("Upstairs", state.tvs[0].name); assertEquals("5C:12:34:00:00:01", settings.wakes("nokia")); assertTrue(state.works)
    }

    @Test fun `several new TVs give a choice, and trouble says why`() {
        connected(); run({ remote.addTv() }); assertEquals("the one in use isn't new", listOf("pair  not 192.168.1.3"), tv.take())
        run({ remote.chooseTv(listOf(FoundTv("Hall", "192.168.1.5"), FoundTv("Bedroom", "192.168.1.9"))) }); assertEquals(2, adding.choices.size)
        run({ remote.pair("192.168.1.9") }); assertEquals(listOf("pair 192.168.1.9 not 192.168.1.3"), tv.take())
        run({ remote.pairingFailed("refused") }); assertTrue(adding.stopped); assertEquals(R.string.stopped_connecting, adding.text); assertEquals(Status.On, state.status)
    }

    @Test fun `news about pairing is ignored once it was closed`() {
        connected(); run({ remote.codeShown() }, { remote.pairingFailed("notfound") }, { remote.paired() }); assertNull(state.panel); assertTrue(state.works); assertEquals(emptyList<String>(), tv.take())
        run({ remote.addTv() }, { remote.closePanel() }); assertNull(state.panel); assertTrue(state.works)
    }

    @Test fun `a TV that forgot this phone shows a new code by itself`() {
        run({ remote.start() }); tv.take(); run({ remote.forgotten("192.168.1.3") }); assertEquals(R.string.forgotten, adding.text); assertEquals(listOf("pair 192.168.1.3"), tv.take())
        run({ remote.codeShown() }); assertEquals(R.string.forgotten, adding.text); assertTrue(adding.asksCode)
        run({ remote.paired() }); assertNull("it has a name already", state.panel); run({ remote.ready("192.168.1.3") }, { remote.power(true) }); assertTrue(state.works)
    }

    @Test fun `follows the app open on the TV`() {
        connected("com.google.android.youtube.tv"); assertEquals(TvApp.YouTube, state.app)
        run({ remote.appOpened("com.netflix.ninja") }); assertEquals(TvApp.Netflix, state.app)
        run({ remote.appOpened("com.android.vending") }); assertNull(state.app)
    }

    @Test fun `opening apps and going home`() {
        connected(); run({ remote.open(TvApp.YouTube) }); assertEquals(listOf("open vnd.youtube.launch://"), tv.take()); assertEquals(TvApp.YouTube, state.app)
        run({ remote.press(Key.Home) }); assertEquals(listOf("Home"), tv.take()); assertNull(state.app)
        tv.reachable = false; run({ remote.open(TvApp.Netflix) }); assertNull(state.app); assertEquals(R.string.no_answer, state.message?.text); assertEquals(Buzz.Fail, buzzes.last())
        pass(3600); assertNull(state.message)
    }

    @Test fun `going back to an app that is still open does not open it again`() {
        connected("com.google.android.youtube.tv"); run({ remote.leaveApp() }); assertNull(state.app)
        run({ remote.open(TvApp.YouTube) }); assertEquals(TvApp.YouTube, state.app); assertEquals(emptyList<String>(), tv.take())
        run({ remote.leaveApp() }, { remote.open(TvApp.Netflix) }); assertEquals(listOf("open ${TvApp.Netflix.link}"), tv.take())
        run({ remote.appOpened("com.google.android.youtube.tv") }, { remote.press(Key.Home) }, { remote.open(TvApp.YouTube) }); assertEquals(listOf("Home", "open ${TvApp.YouTube.link}"), tv.take())
    }

    @Test fun `extra taps are dropped if the TV falls behind`() { connected(); run({ repeat(9) { remote.press(Key.Up) } }); assertEquals(4, tv.take().size); run({ remote.press(Key.Down) }); assertEquals(listOf("Down"), tv.take()) }

    @Test fun `OK is one press, or down and up when held`() {
        connected(); run({ remote.okPressed() }); pass(500); run({ remote.okReleased(true) }); assertEquals(listOf("Ok"), tv.take())
        run({ remote.okPressed() }); pass(700); assertEquals(listOf("Ok down"), tv.take()); run({ remote.okReleased(false) }); assertEquals(listOf("Ok up"), tv.take())
        run({ remote.okPressed() }); pass(100); run({ remote.okReleased(false) }); pass(2000); assertEquals(emptyList<String>(), tv.take())
    }

    @Test fun `swipes stay bounded, turning drops old steps, and OK lands last`() {
        connected(); run({ repeat(12) { remote.swipe(Key.Right) } }); assertEquals(4, tv.take().size)
        run({ remote.swipe(Key.Right) }, { remote.swipe(Key.Right) }, { remote.swipe(Key.Down) }, { remote.okPressed() }, { remote.okReleased(true) }); assertEquals(listOf("Down", "Ok"), tv.take())
    }

    @Test fun `turning off sends one power key`() {
        connected("com.google.android.youtube.tv"); run({ remote.turnOff() }, { remote.turnOff() }); assertEquals(listOf("Power"), tv.take())
        assertEquals(Switching.Off, state.switching); assertEquals(Status.Off, state.status); assertNull(state.app)
        run({ remote.power(false) }); assertEquals(Switching.No, state.switching); assertEquals(Status.Off, state.status)
    }

    @Test fun `turning on sends one power key even if the TV reconnects`() {
        connected(); run({ remote.power(false) }); tv.take()
        run({ remote.turnOn() }, { remote.down() }, { remote.ready("192.168.1.3") }, { remote.power(false) }); assertEquals(listOf("wake 40:B8:9A:00:00:01", "Power"), tv.take())
        run({ remote.power(true) }); assertEquals(Status.On, state.status)
    }

    @Test fun `a sleeping TV is woken, then gets the power key if its screen is off`() {
        connected(); run({ remote.power(false) }, { remote.down() }); tv.take()
        run({ remote.turnOn() }); assertEquals(listOf("wake 40:B8:9A:00:00:01"), tv.take())
        run({ remote.ready("192.168.1.3") }, { remote.power(false) }); assertEquals(listOf("Power"), tv.take())
    }

    @Test fun `keeps calling a TV that shut down, for as long as it needs to start`() {
        connected(); run({ remote.power(false) }, { remote.down() }); tv.take(); run({ remote.turnOn() }); pass(41_000)
        assertEquals(List(9) { "wake 40:B8:9A:00:00:01" }, tv.take()); assertEquals(Switching.On, state.switching)
        run({ remote.ready("192.168.1.13") }, { remote.power(true) }); assertEquals(Status.On, state.status); pass(60_000); assertEquals(emptyList<String>(), tv.take()); assertNull(state.message)
        run({ remote.power(false) }, { remote.down() }, { remote.turnOn() }); pass(60_100); assertEquals(Status.NotFound, state.status); assertEquals(R.string.did_not_turn_on, state.problem); tv.take(); pass(20_000); assertEquals(emptyList<String>(), tv.take())
    }

    @Test fun `the address that wakes the TV can be typed in`() {
        tv.shares = null; connected(); assertEquals(false, state.tvs[0].shares); run({ remote.down() }); pass(7100); assertEquals(Status.NotFound, state.status)
        run({ remote.turnOn() }); assertEquals(R.string.cannot_turn_on, state.problem); assertEquals(Switching.No, state.switching); assertEquals(emptyList<String>(), tv.take())
        run({ remote.editTv("sony") }, { remote.saveTv("sony", "", "hello") }); assertEquals(R.string.not_mac, state.message?.text); assertEquals(Panel.Details("sony"), state.panel)
        run({ remote.saveTv("sony", "", "5c-12-34-ab-cd-ef") }); assertEquals("5C:12:34:AB:CD:EF", settings.wakes("sony")); assertNull(state.panel); assertNull(state.problem)
        run({ remote.turnOn() }); assertEquals("wake 5C:12:34:AB:CD:EF", tv.take().last()); assertEquals(Switching.On, state.switching)
    }

    @Test fun `an address typed for the wrong TV moves to the right one`() {
        tv.tvs += nokia; tv.shares = null; settings.setWakes("sony", "5C:12:34:AB:CD:EF"); connected()
        run({ remote.saveTv("nokia", "Brother", "5c1234abcdef") }, { remote.saveTv("sony", "Home", null) })
        assertNull(settings.wakes("sony")); assertEquals("5C:12:34:AB:CD:EF", settings.wakes("nokia")); assertEquals(listOf("Brother", "Home"), state.tvs.map { it.name })
        tv.shares = "40:B8:9A:00:00:01"; run({ remote.ready("192.168.1.3") }); assertEquals("40:B8:9A:00:00:01", settings.wakes("sony")); assertEquals(true, state.tvs[1].shares)
        tv.shares = null; run({ remote.ready("192.168.1.3") }); assertEquals("no answer this once", true, state.tvs[1].shares)
    }

    @Test fun `a TV that only stops answering has turned off`() {
        connected(); run({ remote.turnOff() }); assertEquals(Switching.Off, state.switching); run({ remote.down() })
        assertEquals(Switching.No, state.switching); assertEquals(Status.Off, state.status); pass(20_000); assertEquals(Status.Off, state.status); assertNull(state.message)
    }

    @Test fun `a TV that is shutting down isn't believed when it says it is on`() {
        connected(); run({ remote.turnOff() }, { remote.down() }); assertEquals(Status.Off, state.status)
        run({ remote.ready("192.168.1.3") }, { remote.power(true) }); assertEquals(Status.Off, state.status); assertEquals(Switching.No, state.switching); pass(10_000); run({ remote.down() }); pass(40_000); assertEquals(Status.Off, state.status)
    }

    @Test fun `while it only says it is on, it is still turning off`() {
        connected(); run({ remote.turnOff() }); pass(6100); run({ remote.ready("192.168.1.3") }, { remote.power(true) }); pass(10_000); assertEquals(Switching.Off, state.switching); assertEquals(Status.Off, state.status)
        run({ remote.down() }); assertEquals(Switching.No, state.switching); assertEquals(Status.Off, state.status)
    }

    @Test fun `a TV that is slow to answer isn't called lost`() {
        tv.tvs += nokia; tv.tv = "nokia"; run({ remote.start() }); tv.tv = "sony"; run({ remote.found() }); assertEquals("sony", state.tv)
        run({ remote.down() }); pass(28_000); assertEquals(Status.Connecting, state.status); run({ remote.ready("192.168.1.3") }, { remote.power(false) }); assertEquals(Status.Off, state.status)
        run({ remote.useTv("nokia") }); pass(7100); assertEquals(Status.NotFound, state.status); run({ remote.found() }); assertEquals(Status.Connecting, state.status); pass(35_100); assertEquals(Status.NotFound, state.status)
    }

    @Test fun `opened again in another home`() {
        tv.tvs += nokia; connected(); run({ remote.reopened() }); pass(1000); assertEquals("nothing changes if it's soon back", Status.On, state.status)
        pass(600); assertEquals(Status.Connecting, state.status); tv.tv = "nokia"; run({ remote.found() }); assertEquals("nokia", state.tv); run({ remote.ready("192.168.1.13") }, { remote.power(true) }); assertEquals(Status.On, state.status); pass(40_000); assertEquals(Status.On, state.status)
        run({ remote.power(false) }, { remote.reopened() }); pass(1600); assertEquals(Status.Connecting, state.status); pass(7100); assertEquals(Status.NotFound, state.status)
    }

    @Test fun `opened again with one TV that is off`() { connected(); run({ remote.power(false) }, { remote.down() }, { remote.reopened() }); pass(20_000); assertEquals(Status.Off, state.status) }

    @Test fun `a TV that stayed on gets its remote back`() {
        connected(); run({ remote.turnOff() }, { remote.down() }, { remote.ready("192.168.1.3") }, { remote.power(true) }); pass(35_100); assertEquals(Status.On, state.status)
        run({ remote.turnOff() }); pass(6100); run({ remote.ready("192.168.1.3") }, { remote.power(true) }); pass(29_100); assertEquals(Status.On, state.status); assertEquals(Switching.No, state.switching)
    }

    @Test fun `turned off and straight back on`() {
        connected(); run({ remote.turnOff() }, { remote.power(false) }, { remote.power(true) }); assertEquals("with its own remote", Status.On, state.status)
        run({ remote.turnOff() }, { remote.down() }, { remote.ready("192.168.1.3") }, { remote.power(true) }); tv.take(); run({ remote.turnOn() }); assertEquals("asked again, not switched off", "use sony", tv.take().first()); assertEquals(Switching.On, state.switching)
        run({ remote.ready("192.168.1.3") }, { remote.power(true) }); assertEquals(Status.On, state.status); assertEquals(Switching.No, state.switching)
    }

    @Test fun `asks again if the TV doesn't say it turned on or off`() {
        connected(); run({ remote.turnOff() }); tv.take(); pass(6100); assertEquals(listOf("use sony"), tv.take()); run({ remote.ready("192.168.1.3") }, { remote.power(false) }); assertEquals(Switching.No, state.switching); assertEquals(Status.Off, state.status)
        run({ remote.turnOn() }); tv.take(); pass(6100); assertEquals(listOf("use sony"), tv.take().filter { "wake" !in it }); run({ remote.ready("192.168.1.3") }, { remote.power(true) }); assertEquals(Status.On, state.status); assertEquals(Switching.No, state.switching)
        run({ remote.turnOff() }); pass(35_100); assertEquals("gone without a word", Status.Off, state.status); assertEquals(Switching.No, state.switching)
    }

    private val nokia = SavedTv("nokia", "Android TV", "192.168.1.13")

    @Test fun `with two TVs, either can be chosen`() {
        tv.tvs += nokia; connected("com.google.android.youtube.tv"); assertEquals(listOf("Android TV", "KDL-43W950C"), state.tvs.map { it.name }); assertEquals("sony", state.tv)
        run({ remote.openTvs() }, { remote.useTv("sony") }); assertEquals(emptyList<String>(), tv.take()); assertNull(state.panel); assertTrue(state.works)
        run({ remote.openTvs() }, { remote.useTv("nokia") }); assertEquals(listOf("use nokia"), tv.take()); assertNull(state.panel); assertEquals("nokia", state.tv); assertEquals(Status.Connecting, state.status); assertNull(state.app); assertNull(state.volume)
        run({ remote.ready("192.168.1.13") }, { remote.power(true) }); assertEquals(Status.On, state.status)
        run({ remote.useTv("sony") }); pass(7100); assertEquals(Status.NotFound, state.status)
    }

    @Test fun `only the chosen TV is turned on`() {
        tv.tvs += nokia; settings.setWakes("nokia", "5C:12:34:AB:CD:EF"); connected(); run({ remote.down() }); pass(7100); tv.take()
        run({ remote.turnOn() }); assertEquals(listOf("wake 40:B8:9A:00:00:01"), tv.take())
        run({ remote.useTv("nokia") }); assertEquals("choosing another stops it", Switching.No, state.switching); run({ remote.turnOn() }); assertEquals(listOf("use nokia", "wake 5C:12:34:AB:CD:EF"), tv.take()); pass(5100); assertEquals(listOf("wake 5C:12:34:AB:CD:EF"), tv.take())
        run({ remote.ready("192.168.1.13") }, { remote.power(true) }); assertEquals(Status.On, state.status)
    }

    @Test fun `counts down while turning on, and can be stopped`() {
        connected(); run({ remote.power(false) }, { remote.down() }, { remote.turnOn() }); assertEquals(60, state.secondsLeft); pass(10_000); assertEquals(50, state.secondsLeft); tv.take()
        run({ remote.stopTurningOn() }); assertEquals(Switching.No, state.switching); assertEquals(Status.NotFound, state.status); assertNull(state.problem); pass(60_000); assertEquals(emptyList<String>(), tv.take()); assertNull(state.problem)
        run({ remote.ready("192.168.1.3") }, { remote.power(true) }); assertEquals("it came on after all", Status.On, state.status)
    }

    @Test fun `says so if the TV did not turn on, until it does`() {
        connected(); run({ remote.power(false) }, { remote.turnOn() }); pass(6100); run({ remote.ready("192.168.1.3") }, { remote.power(false) }); assertEquals(Switching.On, state.switching); pass(24_000); assertEquals(R.string.did_not_turn_on, state.problem); assertEquals(Status.Off, state.status)
        pass(60_000); assertEquals(R.string.did_not_turn_on, state.problem); run({ remote.power(true) }); assertNull(state.problem); assertTrue(state.works)
    }

    @Test fun `power off that can't be sent leaves the remote up`() { connected(); tv.reachable = false; run({ remote.turnOff() }); assertEquals(Status.On, state.status); assertEquals(R.string.no_answer, state.message?.text) }

    @Test fun `a short drop changes nothing, a long one says so and recovers`() {
        connected(); run({ remote.down() }); pass(3000); assertEquals(Status.On, state.status); assertFalse(remote.volumeButtonsWorkTv)
        run({ remote.ready("192.168.1.3") }, { remote.power(true) }); pass(8000); assertEquals(Status.On, state.status); assertTrue(remote.volumeButtonsWorkTv)
        run({ remote.down() }); pass(7100); assertEquals(Status.NotFound, state.status)
        run({ remote.ready("192.168.1.3") }, { remote.power(true) }); assertEquals(Status.On, state.status)
    }

    @Test fun `spoken Marathi goes straight to a YouTube search`() {
        connected(); run({ remote.heard("मराठी न्यूज लाईव्ह") }); assertEquals(listOf("open https://www.youtube.com/results?search_query=marathi%20news%20live"), tv.take())
        assertEquals(Message(R.string.searching, "marathi news live"), state.message)
    }

    @Test fun `words are kept if a search can't be sent`() {
        connected(); tv.reachable = false; run({ remote.heard("मराठी नाटक") }); assertEquals(Screen.Type, state.screen); assertEquals("marathi natak", state.typed)
        tv.reachable = true; run({ remote.search() }); assertEquals(Screen.Remote, state.screen)
    }

    @Test fun `speech problems are explained`() {
        connected(); run({ remote.speechFailed(R.string.voice_needs_internet) }); assertEquals(R.string.voice_needs_internet, state.message?.text)
        run({ remote.openTyping() }, { remote.heard("") }); assertEquals(R.string.heard_nothing, state.speechHint)
    }

    @Test fun `listening for the TV stays up until it ends`() {
        connected(); run({ remote.listening() }, { remote.power(true) }); assertEquals(Screen.Listen, state.screen)
        run({ remote.endListening(R.string.tv_heard_nothing) }); assertEquals(Screen.Remote, state.screen); assertEquals(R.string.tv_heard_nothing, state.message?.text)
    }

    @Test fun `shared videos play, or wait for the TV to be on`() {
        connected(); run({ remote.share("Watch https://youtu.be/9xfr_cwCwMc?si=AbC_123&t=90") }); assertEquals(listOf("open https://www.youtube.com/watch?v=9xfr_cwCwMc&t=90"), tv.take())
        run({ remote.share("hello https://youtube.com.evil.com/watch?v=abcdefghijk") }); assertEquals(emptyList<String>(), tv.take()); assertEquals(R.string.only_youtube, state.message?.text)
        run({ remote.power(false) }, { remote.share("https://youtu.be/9xfr_cwCwMc") }); assertEquals(R.string.turn_on_to_play, state.message?.text)
        run({ remote.turnOn() }, { remote.power(true) }); tv.take(); pass(3100); assertEquals(listOf("open https://www.youtube.com/watch?v=9xfr_cwCwMc"), tv.take())
    }

    @Test fun `a saved video has its own screen until it ends`() {
        connected("com.google.android.youtube.tv"); run({ remote.share(FakeVideo()) }); assertEquals(listOf("play a.mp4 on 192.168.1.3"), tv.take())
        assertEquals(TvApp.Video, state.app); assertEquals(Showing.Starting, state.video)
        run({ remote.appOpened("com.google.android.apps.mediashell") }, { player.showing.value = Showing.Playing }); assertEquals(TvApp.Video, state.app); assertEquals(Showing.Playing, state.video)
        run({ remote.playPause() }, { remote.skip(-10) }); assertEquals(listOf("playPause", "skip -10"), tv.take()); assertEquals(Showing.Paused, state.video)
        run({ player.showing.value = Showing.Ended }); assertNull(state.app); assertNull(state.video); assertNull(state.message)
    }

    @Test fun `Home, Back and Turn off end the video`() {
        connected(); run({ remote.share(FakeVideo()) }); tv.take(); run({ remote.press(Key.Home) }); assertEquals(listOf("stop video", "Home"), tv.take().sorted().reversed()); assertNull(state.app)
        run({ remote.share(FakeVideo()) }); tv.take(); run({ remote.stopVideo() }); assertEquals(listOf("stop video"), tv.take()); assertNull(state.app)
        run({ remote.share(FakeVideo()) }); tv.take(); run({ remote.turnOff() }); assertEquals(setOf("stop video", "Power"), tv.take().toSet())
    }

    @Test fun `says why a video did not play`() {
        connected(); run({ remote.share(FakeVideo()) }); run({ player.showing.value = Showing.CannotPlay }); assertEquals(R.string.cannot_play_video, state.message?.text); assertNull(state.app)
        run({ remote.share(FakeVideo()) }); run({ player.showing.value = Showing.NoAnswer }); assertEquals(R.string.no_answer, state.message?.text)
    }

    @Test fun `opening the app again finds a playing video, but does not repeat old news`() {
        player.showing.value = Showing.CannotPlay; connected(); assertNull(state.message); run({ remote.share(FakeVideo()) }); assertEquals(Showing.Starting, state.video)
        run({ player.showing.value = Showing.CannotPlay }); assertEquals(R.string.cannot_play_video, state.message?.text)
    }

    @Test fun `opening the app during a video shows its buttons`() { player.showing.value = Showing.Paused; connected(); assertEquals(TvApp.Video, state.app); assertEquals(Showing.Paused, state.video) }

    @Test fun `a saved video waits for the TV, and one that can't be read says so`() {
        connected(); run({ remote.power(false) }, { remote.share(FakeVideo()) }); assertEquals(R.string.turn_on_to_play, state.message?.text); tv.take()
        run({ remote.power(true) }); assertEquals(listOf("play a.mp4 on 192.168.1.3"), tv.take())
        run({ remote.share(null as SentVideo?) }); assertEquals(R.string.cannot_send_video, state.message?.text)
    }

    @Test fun `a TV that turns off closes typing`() {
        connected("com.google.android.youtube.tv"); run({ remote.openTyping() }); assertEquals(Screen.Type, state.screen); run({ remote.power(false) }); assertEquals(Screen.Remote, state.screen); assertEquals(Status.Off, state.status); assertNull(state.app)
    }

    @Test fun `volume and mute`() { connected(); run({ remote.volume(9) }, { remote.volume(null) }); assertTrue(state.muted); run({ remote.volume(10) }); assertFalse(state.muted); assertEquals(10, state.volume) }

    @Test fun `choices are remembered`() { run({ remote.setLanguage("mr") }, { remote.setSwiping(true) }); assertEquals("mr", settings.language); assertTrue(settings.swiping) }
}
