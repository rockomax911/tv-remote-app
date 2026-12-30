package `in`.home.tvremote

/** A TV that writes down what it is told. */
class FakeTv(override var isPaired: Boolean = true) : TvLink {
    val heard = mutableListOf<String>()
    override var tvs = listOf(SavedTv("sony", "KDL-43W950C", "192.168.1.3"))
    override var tv = "sony"
    override fun use(tv: String) { note("use $tv"); this.tv = tv }
    override fun rename(tv: String, name: String) { tvs = tvs.map { if (it.key == tv) it.copy(name = name) else it } }
    var reachable = true
    private fun note(what: String): Boolean { heard += what; return reachable }
    fun take() = heard.toList().also { heard.clear() }

    override fun connect() { note("connect") }
    override suspend fun press(key: Key) = note("$key")
    override suspend fun hold(key: Key, down: Boolean) = note("$key ${if (down) "down" else "up"}")
    override suspend fun open(link: String) = note("open $link")
    override fun pair(address: String, except: String) { note("pair $address" + if (except.isEmpty()) "" else " not $except") }
    override fun enterCode(code: String) { note("code $code") }
    override fun cancelPairing() {}
    override fun wake(hardwareAddress: String) { note("wake $hardwareAddress") }
    var shares: String? = "40:B8:9A:00:00:01"
    override suspend fun hardwareAddress(at: String): String? = shares
}

class FakeSettings(override var language: String = "", override var swiping: Boolean = false) : Settings {
    val addresses = mutableMapOf<String, String?>()
    override fun wakes(tv: String) = addresses[tv]
    override fun setWakes(tv: String, address: String?) { addresses[tv] = address }
    private val sharing = mutableMapOf<String, Boolean>()
    override fun shares(tv: String) = sharing[tv]
    override fun setShares(tv: String, shares: Boolean) { sharing[tv] = shares }
}

class FakePlayer(private val tv: FakeTv) : VideoPlayer {
    override val showing = kotlinx.coroutines.flow.MutableStateFlow<Showing?>(null)
    override fun play(video: SentVideo, tv: String) { this.tv.heard += "play ${video.name} on $tv"; showing.value = Showing.Starting }
    override fun playPause() { tv.heard += "playPause"; showing.value = if (showing.value == Showing.Playing) Showing.Paused else Showing.Playing }
    override var canTurn = true
    override fun turn() { tv.heard += "turn" }
    override fun skip(seconds: Int) { tv.heard += "skip $seconds" }
    override fun stop() { tv.heard += "stop video"; showing.value = Showing.Ended }
}

class FakeVideo(override val name: String = "a.mp4", override val type: String = "video/mp4") : SentVideo {
    override val canTurn = true
    override fun link(tv: String, quarters: Int) = "http://192.168.1.2:9/" + (if (quarters == 0) "" else "$quarters/") + name
}
