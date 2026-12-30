package `in`.home.tvremote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URLEncoder

/**
 * What the remote does: how the TV is, what each button sends, and keeping in step with the TV.
 * Runs on one thread (the scope's), and knows nothing about Android's screens, so it can be tested on its own.
 */
class RemoteController(
    private val link: TvLink,
    private val player: VideoPlayer,
    private val settings: Settings,
    private val scope: CoroutineScope,
    private val buzz: (Buzz) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(RemoteState(language = settings.language, swiping = settings.swiping))
    val state: StateFlow<RemoteState> = _state.asStateFlow()

    private var linked = false          // connected to the TV
    private var address = ""            // where it is
    private var tvOn = false
    private var reached = false         // it was, but the TV hasn't said anything yet
    private var openApp: TvApp? = null  // as the TV last said
    private var lost: Job? = null
    private var switchTimeout: Job? = null
    private var waking: Job? = null
    private var powerKeySent = false    // it flips the TV, so once per change
    private var messageTimeout: Job? = null

    /** The phone's own volume buttons work the TV while it is on. */
    val volumeButtonsWorkTv get() = linked && tvOn

    fun start() {
        val old = player.showing.value?.takeIf { it > Showing.Paused } // how the last video ended was already said
        scope.launch { player.showing.dropWhile { it == old }.collect(::videoNews) }
        if (!link.isPaired) { addTv(); return }
        showTvs()
        lostSoon()
        link.connect()
    }

    /** The app was away for a while, and is looking for whichever TV is here now. */
    fun reopened() {
        linked = false
        reached = false
        lost?.cancel()
        lost = scope.launch {
            delay(1500) // usually it's the same TV and it answers before this
            val s = _state.value
            if (linked || s.switching != Switching.No) return@launch
            if (s.screen == Screen.Remote && (s.status != Status.Off || s.tvs.size > 1)) show(Status.Connecting)
            lostSoon()
        }
    }

    /** A TV that is off can take half a minute to say anything after it is reached. */
    fun found() {
        reached = true
        if (_state.value.status == Status.NotFound) show(Status.Connecting)
        showTvs()
        if (_state.value.status == Status.Connecting) lostSoon()
    }

    /** Anything but [Status.On] leaves only the remote, with its buttons resting. */
    private fun show(status: Status) = _state.update {
        if (status == Status.On) it.copy(status = status, problem = null) else it.copy(status = status, screen = Screen.Remote, app = null)
    }

    // ---- More than one TV, such as at home and at a relative's. Whichever is here is used; this is for when that isn't enough. ----

    private fun showTvs() {
        val tvs = link.tvs
        _state.update { it.copy(tv = link.tv, tvs = tvs.map { tv -> TvChoice(tv.key, tv.name, settings.wakes(tv.key), settings.shares(tv.key)) }.sortedBy(TvChoice::name)) }
    }

    fun openTvs() = _state.update { it.copy(panel = Panel.Tvs) }
    fun editTv(tv: String) = _state.update { it.copy(panel = Panel.Details(tv)) }

    /** Not before there is a TV: then the panel is all there is to do. */
    fun closePanel() {
        if (!link.isPaired) return
        link.cancelPairing()
        _state.update { it.copy(panel = null) }
    }

    fun useTv(tv: String) {
        closePanel()
        if (tv == link.tv && linked) return
        if (_state.value.video != null) player.stop()
        link.use(tv)
        startOver()
    }

    private fun startOver() {
        switchTimeout?.cancel()
        endShuttingDown()
        linked = false
        reached = false
        saysOn = false
        tvOn = false
        openApp = null
        _state.update { it.copy(problem = null, volume = null, muted = false, switching = Switching.No) }
        show(Status.Connecting)
        showTvs()
        lostSoon()
    }

    /** The name for a TV, and what wakes it: some shut down so far that only a wake-up signal reaches them, and don't tell apps where to send it. */
    fun saveTv(tv: String, name: String, typedAddress: String?) {
        val address = typedAddress?.let(::readHardwareAddress)
        if (!typedAddress.isNullOrBlank() && address == null) { buzz(Buzz.Fail); say(R.string.not_mac); return }
        if (name.trim() != link.tvs.find { it.key == tv }?.name) link.rename(tv, name.trim())
        if (typedAddress != null) {
            // An address belongs to one TV, so if another had it by mistake, it loses it.
            if (address != null) for (other in link.tvs) if (other.key != tv && settings.wakes(other.key) == address) settings.setWakes(other.key, null)
            settings.setWakes(tv, address)
        }
        _state.update { it.copy(panel = null, problem = null) }
        showTvs()
    }

    // ---- Buttons ----

    // Presses go to the TV one at a time and in order. Extra taps are dropped if it falls behind.
    private val line = Mutex()
    private var waiting = 0

    fun press(key: Key): Job = send {
        if (key == Key.Home && _state.value.video != null) player.stop()
        if (link.press(key)) {
            if (key == Key.Home) { openApp = null; _state.update { it.copy(app = null) } }
            true
        } else false
    }

    /** If the TV is already in the app, only its buttons come back: opening it a second time can leave the TV on a blank screen. */
    fun open(app: TvApp) {
        send {
            if (openApp == app) { followApp(); true }
            else link.open(app.link).also { ok -> if (ok) _state.update { it.copy(app = app) } }
        }
    }

    private fun send(action: suspend () -> Boolean): Job {
        if (waiting >= 4) return Job().apply { complete() }
        waiting++
        return scope.launch {
            try { if (!line.withLock { action() }) noAnswer() } finally { waiting-- }
        }
    }

    // Keeping OK pressed is a long press on the TV, which opens the menu for a video or app.
    private var okTimer: Job? = null
    private var okIsDown = false

    fun okPressed() {
        okTimer?.cancel()
        okTimer = scope.launch {
            delay(LONG_PRESS)
            okIsDown = true
            buzz(Buzz.Press)
            sendOk(true)
        }
    }

    // Swipe steps waiting to go. Few at a time, so the highlight never runs on long after the finger stops.
    private var swipeKey = Key.Up
    private var swipeSteps = 0
    private var swipes: Job? = null

    fun swipe(key: Key) {
        if (key != swipeKey) { swipeKey = key; swipeSteps = 0 } // turning drops steps the TV hasn't caught up with
        swipeSteps = minOf(swipeSteps + 1, 4)
        if (swipes?.isActive == true) return
        swipes = scope.launch { while (swipeSteps > 0) { swipeSteps--; press(swipeKey).join() } }
    }

    /** Pass false if the finger slid away, which is not a press. */
    fun okReleased(pressed: Boolean) {
        okTimer?.cancel()
        if (okIsDown) { okIsDown = false; sendOk(false) } else if (pressed) {
            val before = swipes?.takeIf { it.isActive }
            if (before == null) press(Key.Ok) else scope.launch { before.join(); press(Key.Ok) } // OK lands after any swipe still on its way
        }
    }

    // Never dropped, as the TV must always hear that OK was let go.
    private fun sendOk(down: Boolean) {
        scope.launch { if (!line.withLock { link.hold(Key.Ok, down) } && down) noAnswer() }
    }

    /** Leaves the YouTube or Netflix buttons without touching the TV. */
    fun leaveApp() = _state.update { it.copy(app = null) }

    fun setSwiping(on: Boolean) { settings.swiping = on; _state.update { it.copy(swiping = on) } }
    fun setLanguage(language: String) { settings.language = language; _state.update { it.copy(language = language) } }

    // ---- Power: the TV's remote has one key that flips it, so it is only sent when the TV is in the other state ----

    fun turnOff() {
        if (_state.value.switching != Switching.No || !tvOn) return
        if (_state.value.video != null) player.stop()
        switchPower(Switching.Off, SHUTTING_DOWN)
        shuttingDown?.cancel()
        shuttingDown = scope.launch {
            delay(SHUTTING_DOWN * 1000L)
            shuttingDown = null
            if (saysOn && linked && !tvOn && _state.value.switching == Switching.No) power(true) // so it really is on
        }
        scope.launch {
            if (sendPowerKey()) return@launch
            switchTimeout?.cancel()
            endShuttingDown()
            _state.update { it.copy(switching = Switching.No) }
            showPower()
            noAnswer()
        }
    }

    fun turnOn() {
        if (_state.value.switching != Switching.No || (tvOn && linked)) return
        val wakes = settings.wakes(link.tv)
        if (!linked && wakes == null) { failed(R.string.cannot_turn_on); return }
        if (linked && saysOn) { linked = false; link.use(link.tv) } // it was turning off, so ask it again instead of trusting that
        endShuttingDown()
        val asleep = !linked
        wakes?.let(link::wake)
        switchPower(Switching.On, if (asleep) 60 else 30) // a TV that had shut down has to start up from nothing
        waking?.cancel()
        waking = scope.launch {
            // Sent again until it answers: a TV that is only just turning off doesn't hear the first ones.
            while (true) {
                delay(5000)
                if (_state.value.switching != Switching.On) break
                if (!linked) settings.wakes(link.tv)?.let(link::wake)
            }
        }
        if (linked) scope.launch { if (!sendPowerKey()) noAnswer() }
    }

    /** Stops waiting. If the TV does come on, the remote is there all the same. */
    fun stopTurningOn() {
        if (_state.value.switching != Switching.On) return
        switchTimeout?.cancel()
        waking?.cancel()
        _state.update { it.copy(switching = Switching.No) }
        show(if (linked) Status.Off else Status.NotFound)
    }

    private fun failed(problem: Int) { buzz(Buzz.Fail); _state.update { it.copy(problem = problem) } }

    /** While a TV shuts down it can drop the connection, take a new one, and say there that it is on. Until this ends, that isn't believed. */
    private var shuttingDown: Job? = null
    private var saysOn = false
    private var justLinked = false
    private fun endShuttingDown() { shuttingDown?.cancel(); shuttingDown = null }

    private suspend fun sendPowerKey(): Boolean {
        if (powerKeySent) return true
        powerKeySent = true
        return link.press(Key.Power).also { if (!it) powerKeySent = false }
    }

    private fun switchPower(to: Switching, patience: Int) {
        _state.update { it.copy(switching = to, secondsLeft = patience, problem = null) }
        powerKeySent = false
        switchTimeout?.cancel()
        switchTimeout = scope.launch {
            for (passed in 0 until patience) {
                _state.update { it.copy(secondsLeft = patience - passed) }
                if (passed == ASK_AGAIN && linked && powerKeySent) { linked = false; link.use(link.tv) } // some TVs don't say when they turn on or off, but do on connecting
                delay(1000)
            }
            _state.update { it.copy(switching = Switching.No) }
            if (to == Switching.Off && !linked) tvOn = false
            if (linked || to == Switching.Off) showPower() else show(Status.NotFound)
            if (to == Switching.On && !tvOn) failed(R.string.did_not_turn_on)
        }
        showPower()
    }

    private fun showPower() = show(if (tvOn && _state.value.switching == Switching.No) Status.On else Status.Off)

    // ---- News from the TV ----

    fun ready(address: String) {
        linked = true
        reached = false
        justLinked = true
        this.address = address
        lost?.cancel()
        showTvs()
        val tv = link.tv
        scope.launch { // asked every time, so an address typed for the wrong TV puts itself right
            val found = link.hardwareAddress(address)
            if (found != null || settings.shares(tv) != true) settings.setShares(tv, found != null) // no answer this once doesn't change it
            if (found != null) settings.setWakes(tv, found)
            showTvs()
        }
    }

    fun power(on: Boolean) {
        val first = justLinked
        justLinked = false
        saysOn = on
        if (on && first && shuttingDown != null) { showPower(); return }
        tvOn = on
        val switching = _state.value.switching
        if (switching == (if (on) Switching.On else Switching.Off)) {
            switchTimeout?.cancel()
            _state.update { it.copy(switching = Switching.No) }
        } else if (switching == Switching.On) scope.launch { sendPowerKey() } // woken over the network, but the screen is still off
        showPower()
        followApp()
        if (on) scope.launch {
            if (switching == Switching.On) delay(3000) // a TV that has just woken needs a moment
            playShared()
        }
    }

    fun volume(level: Int?) = _state.update { it.copy(muted = level == null, volume = level ?: it.volume) }

    fun appOpened(packageName: String) { openApp = TvApp.of(packageName); followApp() }

    private fun followApp() {
        if (tvOn && _state.value.switching == Switching.No) _state.update { it.copy(app = if (it.video != null) TvApp.Video else openApp) }
    }

    fun down() {
        endListening()
        if (linked || lost == null) lostSoon()
        linked = false
        saysOn = false
        if (_state.value.switching == Switching.Off) { // that's it turning off
            switchTimeout?.cancel()
            tvOn = false
            _state.update { it.copy(switching = Switching.No) }
            showPower()
        }
    }

    // One dropped connection is normal on Wi-Fi, so only say so if it doesn't come back.
    private fun lostSoon() {
        lost?.cancel()
        lost = scope.launch {
            delay(if (reached) 35_000 else 7000)
            if (linked || _state.value.switching != Switching.No || _state.value.status == Status.Off) return@launch
            reached = false
            show(Status.NotFound)
        }
    }

    // ---- The TV wants to listen, and this phone is its microphone ----

    fun listening() = show(Screen.Listen)
    fun endListening(problem: Int? = null) {
        if (_state.value.screen == Screen.Listen) show(Screen.Remote)
        if (problem != null) { buzz(Buzz.Fail); say(problem) }
    }

    // ---- Searching YouTube, by typing or speaking ----

    fun openTyping(text: String = "") = _state.update { it.copy(screen = Screen.Type, typed = text, speechHint = R.string.speak_hint) }
    fun typed(text: String) = _state.update { it.copy(typed = text) }
    fun closeTyping() = show(Screen.Remote)

    fun search() {
        val text = EnglishLetters.from(_state.value.typed)
        _state.update { it.copy(typed = text) }
        if (text.isEmpty()) return
        scope.launch {
            // %20, not +, because the TV shows a + as it is.
            val query = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
            if (!link.open("https://www.youtube.com/results?search_query=$query")) {
                if (_state.value.screen == Screen.Remote) openTyping(text) // keep the words, ready to send again
                noAnswer()
                return@launch
            }
            if (_state.value.screen == Screen.Type) closeTyping()
            say(R.string.searching, text)
        }
    }

    fun heard(text: String) {
        if (text.isBlank()) { speechFailed(R.string.heard_nothing); return }
        _state.update { it.copy(typed = text, speechHint = R.string.speak_hint) }
        search()
    }

    fun speechFailed(problem: Int) {
        _state.update { it.copy(speechHint = problem) }
        if (_state.value.screen != Screen.Type) { buzz(Buzz.Fail); say(problem) }
    }

    // ---- A YouTube link or saved video shared to this app from WhatsApp, Gallery or anywhere else plays on the TV ----

    private var toPlay: (suspend () -> Unit)? = null
    private var playUntil = 0L

    fun share(text: String) {
        val video = videoLink(text)
        if (video == null) { buzz(Buzz.Fail); say(R.string.only_youtube); return }
        playSoon { if (link.open(video)) say(R.string.playing_on_tv) else noAnswer() }
    }

    /** Null if the phone could not read the video. */
    fun share(video: SentVideo?) {
        if (video == null) { buzz(Buzz.Fail); say(R.string.cannot_send_video); return }
        playSoon { player.play(video, address) }
    }

    private fun videoNews(now: Showing?) {
        _state.update { it.copy(video = now?.takeIf { v -> v <= Showing.Paused }, canTurn = player.canTurn) }
        followApp()
        when (now) {
            Showing.CannotPlay -> { buzz(Buzz.Fail); say(R.string.cannot_play_video) }
            Showing.NoAnswer -> noAnswer()
            else -> Unit
        }
    }

    fun playPause() = player.playPause()
    fun skip(seconds: Int) = player.skip(seconds)
    fun turnVideo() = player.turn()
    /** Ends the video; the TV then goes home by itself. */
    fun stopVideo() = player.stop()

    private fun playSoon(play: suspend () -> Unit) {
        toPlay = play
        playUntil = now() + 180_000
        if (!link.isPaired) say(R.string.connect_to_play)
        else if (linked && !tvOn) say(R.string.turn_on_to_play)
        else scope.launch { playShared() }
    }

    private suspend fun playShared() {
        val play = toPlay ?: return
        if (!linked || !tvOn || _state.value.switching != Switching.No) return // tried again when the TV is ready
        toPlay = null
        if (now() > playUntil) return
        if (_state.value.screen == Screen.Type) closeTyping()
        play()
    }

    // ---- Adding a TV ----

    private var knownBefore = emptySet<String>()

    /** Looks until a TV turns up. The one in use now isn't a new one. */
    fun addTv() = add(Panel.Adding())

    /** The TV at this address answers, but no longer knows this phone. */
    fun forgotten(address: String) { if (_state.value.panel !is Panel.Adding) add(Panel.Adding(R.string.forgotten), address) }

    fun pair(address: String) = add(Panel.Adding(), address)

    private fun add(panel: Panel.Adding, address: String = "") {
        link.cancelPairing()
        knownBefore = link.tvs.map { it.key }.toSet()
        _state.update { it.copy(panel = panel, problem = null) }
        look(address)
    }

    private fun look(address: String = "") = link.pair(address, if (linked) this.address else "")

    // These may arrive after the panel was closed, and are then ignored.
    private inline fun whileAdding(change: (Panel.Adding) -> Panel?) { (_state.value.panel as? Panel.Adding)?.let { now -> val next = change(now); _state.update { it.copy(panel = next) } } }

    fun enterCode(code: String) {
        if (Regex("[0-9a-fA-F]{6}").matches(code.trim())) link.enterCode(code.trim()) else whileAdding { it.copy(text = R.string.code_format) }
    }

    fun chooseTv(found: List<FoundTv>) = whileAdding { Panel.Adding(R.string.which_tv, choices = found) }
    fun codeShown() = whileAdding { it.copy(text = if (it.text == R.string.forgotten) it.text else R.string.only_once, asksCode = true) }
    fun wrongCode() = whileAdding { buzz(Buzz.Fail); it.copy(text = R.string.wrong_code) }

    fun paired() = whileAdding {
        startOver()
        if (link.tv in knownBefore) { say(R.string.connected); null } else Panel.Details(link.tv, new = true)
    }

    fun pairingFailed(why: String) = whileAdding {
        if (why == "notfound") { look(); it } // it may not be on yet
        else Panel.Adding(if (why == "refused") R.string.stopped_connecting else R.string.no_answer_unplug, stopped = true)
    }

    // ---- Small things ----

    fun updateNews(update: Update?) = _state.update { it.copy(update = update) }

    private fun show(screen: Screen) = _state.update { it.copy(screen = screen) }

    private fun noAnswer() { buzz(Buzz.Fail); say(R.string.no_answer) }

    private fun say(text: Int, value: String = "") {
        _state.update { it.copy(message = Message(text, value)) }
        messageTimeout?.cancel()
        messageTimeout = scope.launch { delay(3500); _state.update { it.copy(message = null) } }
    }

    companion object {
        private const val ASK_AGAIN = 6 // seconds
        private const val SHUTTING_DOWN = 35 // seconds
        const val LONG_PRESS = 650L // longer than Android's own half second, so a slow press is still a plain OK
    }
}
