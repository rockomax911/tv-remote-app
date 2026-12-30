package `in`.home.tvremote

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Joins the remote to this phone: the TV connection, microphone and vibration. */
class RemoteViewModel(app: Application) : AndroidViewModel(app) {
    private val main = Handler(Looper.getMainLooper())
    private val google = GoogleRemote(app.getSharedPreferences("google", Context.MODE_PRIVATE), TvFinder(app)) { event, value -> main.post { news(event, value) } }
    private val vibration = Vibration(app)
    private val microphone = TvMicrophone()
    val remote = RemoteController(GoogleTvLink(google), VideoService.player, SavedSettings(app.getSharedPreferences("app", Context.MODE_PRIVATE), google.pairedTv()), viewModelScope, vibration::play)

    private val askForMicrophone = Channel<Unit>(Channel.CONFLATED)
    val microphoneRequests = askForMicrophone.receiveAsFlow()
    private var voice = -1 // the TV's voice request being answered, or -1
    private var inFront = false
    private var leftAt = 0L
    private var lookWhenBack = false // it was looking for a TV to add, which it only does while the app is open
    private var disconnect: Job? = null

    private val updates = AppUpdates(app, viewModelScope)

    init {
        remote.start()
        viewModelScope.launch { updates.news.collect(remote::updateNews) }
    }

    fun updateApp() = updates.install()

    fun buzz(buzz: Buzz) = vibration.play(buzz)

    fun play(video: Uri) { viewModelScope.launch { remote.share(withContext(Dispatchers.IO) { VideoService.send(getApplication(), video) }) } }

    private fun news(event: String, value: String) {
        if (event == "found" || event == "ready" || event == "power" || event == "down") Log.i("TvRemote", "TV: $event $value")
        when (event) {
            "found" -> remote.found()
            "ready" -> remote.ready(value)
            "power" -> remote.power(value == "on")
            "volume" -> remote.volume(value.toIntOrNull())
            "app" -> remote.appOpened(value)
            "voice" -> voiceWanted(value.toInt())
            "voice-end" -> stopVoice()
            "down" -> { stopVoice(); remote.down() }
            "forgotten" -> remote.forgotten(value)
            "choose" -> remote.chooseTv(GoogleTvLink.readTvs(value))
            "pair-code" -> remote.codeShown()
            "wrong-code" -> remote.wrongCode()
            "paired" -> remote.paired()
            "pair-failed" -> if (value == "notfound" && !inFront) lookWhenBack = true else remote.pairingFailed(value)
        }
    }

    // ---- Something on the TV wants to listen, such as the microphone button in Play Store: lend it this phone's ----

    private fun voiceWanted(session: Int) {
        stopVoice()
        if (!inFront) { google.endVoice(session); return }
        voice = session
        val allowed = getApplication<Application>().checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (allowed) listen() else askForMicrophone.trySend(Unit)
    }

    fun microphoneAnswered(allowed: Boolean) {
        if (voice < 0) return
        if (allowed) listen() else stopVoice(R.string.allow_microphone)
    }

    private fun listen() {
        val session = voice
        google.acceptVoice(session)
        remote.listening()
        microphone.start({ google.sound(session, it) }) { heard ->
            main.post { if (voice == session) stopVoice(if (heard) null else R.string.tv_heard_nothing) }
        }
    }

    fun stopVoice(problem: Int? = null) {
        if (voice < 0) return
        microphone.stop()
        google.endVoice(voice)
        voice = -1
        remote.endListening(problem)
    }

    // ---- Stay connected through short interruptions such as the speech screen ----

    fun resumed() {
        inFront = true
        disconnect?.cancel()
        // Android may have frozen the app before it could disconnect, and this may be another home by now.
        val away = leftAt > 0 && SystemClock.elapsedRealtime() - leftAt >= STAY_CONNECTED
        if (away) google.stop()
        google.start()
        updates.look()
        if (away) remote.reopened()
        if (lookWhenBack) { lookWhenBack = false; remote.pairingFailed("notfound") }
    }
    fun paused() {
        inFront = false
        leftAt = SystemClock.elapsedRealtime()
        microphone.stop()
        disconnect = viewModelScope.launch { delay(STAY_CONNECTED); google.stop() }
    }

    override fun onCleared() {
        microphone.stop()
        updates.close()
        google.stop()
        google.cancelPairing()
    }

    private companion object { const val STAY_CONNECTED = 30_000L }
}
