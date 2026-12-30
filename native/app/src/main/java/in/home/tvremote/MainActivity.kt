package `in`.home.tvremote

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.content.IntentCompat
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.home.tvremote.ui.LocalBuzz
import `in`.home.tvremote.ui.RemoteApp

class MainActivity : ComponentActivity() {
    private val model: RemoteViewModel by viewModels()
    private val remote get() = model.remote
    private var volumeAt = 0L

    private val speech = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        when (result.resultCode) {
            RESULT_OK -> remote.heard(heard.orEmpty())
            RESULT_CANCELED -> Unit
            RecognizerIntent.RESULT_NETWORK_ERROR -> remote.speechFailed(R.string.voice_needs_internet)
            else -> remote.speechFailed(R.string.heard_nothing)
        }
    }
    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { model.microphoneAnswered(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        // Not again when Android reopens the app from the recent apps list.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) takeShared(intent)
        setContent {
            val state by remote.state.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { model.microphoneRequests.collect { microphone.launch(Manifest.permission.RECORD_AUDIO) } }
            CompositionLocalProvider(LocalBuzz provides model::buzz) { RemoteApp(state, remote, ::speak, model::stopVoice, model::updateApp) }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); takeShared(intent) }

    private fun takeShared(intent: Intent) {
        val video = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> return
        }
        if (video != null) model.play(video) else intent.getStringExtra(Intent.EXTRA_TEXT)?.let(remote::share)
    }

    /** The phone's own speech screen. Marathi also understands English words. */
    private fun speak() {
        val listen = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "mr-IN")
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "mr-IN")
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        try { speech.launch(listen) } catch (e: ActivityNotFoundException) { remote.speechFailed(R.string.no_voice_typing) }
    }

    // The phone's volume buttons work the TV while it is on, and the phone otherwise.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val key = when (event.keyCode) { KeyEvent.KEYCODE_VOLUME_UP -> Key.VolumeUp; KeyEvent.KEYCODE_VOLUME_DOWN -> Key.VolumeDown; else -> null }
        if (key == null || !remote.volumeButtonsWorkTv) return super.dispatchKeyEvent(event)
        val held = event.repeatCount > 0
        if (event.action == KeyEvent.ACTION_DOWN && (!held || event.eventTime - volumeAt >= 140)) {
            volumeAt = event.eventTime
            model.buzz(if (held) Buzz.Step else Buzz.Press)
            remote.press(key)
        }
        return true
    }

    override fun onResume() { super.onResume(); model.resumed() }
    override fun onPause() { super.onPause(); model.paused() }
}
