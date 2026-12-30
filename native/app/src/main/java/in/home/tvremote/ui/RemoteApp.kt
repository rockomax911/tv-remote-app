package `in`.home.tvremote.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import `in`.home.tvremote.Message
import `in`.home.tvremote.RemoteController
import `in`.home.tvremote.RemoteState
import `in`.home.tvremote.Screen
import `in`.home.tvremote.TvApp
import `in`.home.tvremote.inLanguage

@Composable
fun RemoteApp(state: RemoteState, remote: RemoteController, speak: () -> Unit, stopVoice: () -> Unit, updateApp: () -> Unit = {}) = InLanguage(state.language) {
    val app = state.app.takeIf { state.screen == Screen.Remote || state.screen == Screen.Type }
    RemoteTheme(app) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                Box(Modifier.fillMaxSize().safeDrawingPadding()) { when (state.screen) {
                    Screen.Remote -> { BackHandler(state.app != null && state.app != TvApp.Video, remote::leaveApp); RemoteScreen(state, remote, speak, updateApp) }
                    Screen.Type -> { BackHandler(onBack = remote::closeTyping); TypeScreen(state, remote, speak) }
                    Screen.Listen -> { BackHandler(onBack = stopVoice); ListenScreen(stopVoice) }
                } }
                state.panel?.let { BackHandler(onBack = remote::closePanel); TvPanel(it, state, remote) }
                Notice(state.message, Modifier.align(Alignment.TopCenter).statusBarsPadding())
            }
        }
    }
}

/** A short note at the top. It takes no touches, so it is never in the way of the buttons underneath. */
@Composable
private fun Notice(message: Message?, modifier: Modifier) {
    var last by remember { mutableStateOf(message) }
    if (message != null) last = message
    AnimatedVisibility(message != null, modifier, enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
        last?.let {
            Text(
                stringResource(it.text, it.value),
                Modifier.padding(12.dp).fillMaxWidth().shadow(8.dp, MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.inverseSurface, MaterialTheme.shapes.medium)
                    .padding(18.dp, 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

/** Shows the app in the chosen language, or the phone's own if none was chosen. */
@Composable
private fun InLanguage(language: String, content: @Composable () -> Unit) {
    if (language.isEmpty()) { content(); return }
    val context = LocalContext.current
    val phone = LocalConfiguration.current
    val resources = remember(context, phone, language) { context.inLanguage(language).resources }
    val configuration = resources.configuration
    CompositionLocalProvider(LocalConfiguration provides configuration, LocalResources provides resources, content = content)
}
