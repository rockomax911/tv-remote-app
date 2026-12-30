package `in`.home.tvremote

import androidx.annotation.StringRes

/** Android key codes. */
enum class Key(val code: Int) {
    Up(19), Down(20), Left(21), Right(22), Ok(23), Back(4), Home(3),
    VolumeUp(24), VolumeDown(25), Mute(164),
    Power(26),
}

/** Apps with their own screen on the remote. */
enum class TvApp(val packages: Set<String>, val link: String) {
    YouTube(setOf("com.google.android.youtube.tv"), "vnd.youtube.launch://"),
    Netflix(setOf("com.netflix.ninja"), "https://www.netflix.com/title"),
    /** A video sent from this phone, for as long as it plays. */
    Video(emptySet(), "");

    companion object { fun of(packageName: String) = entries.find { packageName in it.packages } }
}

/** Nearly always the remote itself. */
enum class Screen { Remote, Type, Listen }

/** How things are with the TV. The buttons only work while it is on. */
enum class Status { Connecting, On, Off, NotFound }

/** The TV takes a few seconds to turn on or off. */
enum class Switching { No, On, Off }

data class Message(@param:StringRes val text: Int, val value: String = "")

/** The small panel over the remote, for choosing and adding TVs. */
sealed interface Panel {
    data object Tvs : Panel

    /** Looks for a TV until one turns up, then asks for its code. */
    data class Adding(
        @param:StringRes val text: Int = R.string.add_hint,
        val asksCode: Boolean = false,
        val choices: List<FoundTv> = emptyList(),
        /** It stopped, and [text] says why. */
        val stopped: Boolean = false,
    ) : Panel

    data class Details(val tv: String, /** Straight after adding it. */ val new: Boolean = false) : Panel
}

/** A TV to choose from. */
data class TvChoice(val key: String, /** Empty if it has none. */ val name: String, /** The address that wakes it, if known. */ val wakes: String? = null, /** It says so itself. Null until it was asked. */ val shares: Boolean? = null)

data class RemoteState(
    val screen: Screen = Screen.Remote,
    val status: Status = Status.Connecting,
    val panel: Panel? = null,
    /** What went wrong turning the TV on. Stays until something is done about it. */
    @param:StringRes val problem: Int? = null,
    val app: TvApp? = null,
    /** The video from this phone on the TV, if any. */
    val video: Showing? = null,
    val canTurn: Boolean = false,
    val volume: Int? = null,
    val muted: Boolean = false,
    val switching: Switching = Switching.No,
    /** How much longer turning on may take. */
    val secondsLeft: Int = 0,
    /** Every TV this phone is paired with, usually one. */
    val tvs: List<TvChoice> = emptyList(),
    /** The key of the one in use, or used last. */
    val tv: String = "",
    val swiping: Boolean = false,
    val typed: String = "",
    @param:StringRes val speechHint: Int = R.string.speak_hint,
    val message: Message? = null,
    /** A newer version of this app, if there is one. */
    val update: Update? = null,
    /** "mr" or "en", or empty to follow the phone. */
    val language: String = "",
) {
    val works get() = status == Status.On && switching == Switching.No
}
