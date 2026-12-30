package `in`.home.tvremote.ui

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.style.TextAlign
import `in`.home.tvremote.Status
import `in`.home.tvremote.Switching
import kotlinx.coroutines.delay
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import `in`.home.tvremote.Key
import `in`.home.tvremote.R
import `in`.home.tvremote.RemoteController
import `in`.home.tvremote.RemoteState
import `in`.home.tvremote.Showing
import `in`.home.tvremote.TvApp
import `in`.home.tvremote.TvChoice
import `in`.home.tvremote.Update
import `in`.home.tvremote.UpdateStep

/** Heights that shrink on short phones, so everything always fits without scrolling. */
private class Sizes(height: Dp) {
    val gap = if (height < 640.dp) 8.dp else if (height < 740.dp) 11.dp else 14.dp
    val row = if (height < 640.dp) 48.dp else if (height < 740.dp) 56.dp else 64.dp
    val tall = if (height < 640.dp) 52.dp else if (height < 740.dp) 62.dp else 72.dp
}

@Composable
fun RemoteScreen(state: RemoteState, remote: RemoteController, speak: () -> Unit, updateApp: () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize(), Alignment.TopCenter) {
    val sizes = Sizes(maxHeight)
    val screen = maxWidth
    Column(Modifier.widthIn(max = 460.dp).fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(sizes.gap)) {
        Header(state, remote, narrow = screen < 340.dp)
        val shade by animateFloatAsState(if (state.works) 1f else .25f, label = "shade")
        CompositionLocalProvider(LocalKeysWork provides state.works) {
            Box(Modifier.weight(1f)) {
                Column(Modifier.fillMaxSize().alpha(shade), Arrangement.spacedBy(sizes.gap)) {
                    when (state.app) {
                        null -> HomeKeys(remote, speak, sizes)
                        TvApp.YouTube -> SearchKeys(remote, speak, sizes)
                        TvApp.Netflix, TvApp.Video -> Unit
                    }
                    if (state.app == TvApp.Video) Player(state.video, state.canTurn, remote, Modifier.weight(1f)) else Arrows(state, remote, Modifier.weight(1f))
                    Row(Modifier.height(sizes.row), Arrangement.spacedBy(12.dp)) {
                        RemoteKey(Modifier.weight(1f), onClick = { if (state.app == TvApp.Video) remote.stopVideo() else remote.press(Key.Back) }) { KeyLabel(stringResource(R.string.back), R.drawable.ic_back) }
                        RemoteKey(Modifier.weight(1f), container = MaterialTheme.colorScheme.tertiary, content = MaterialTheme.colorScheme.onTertiary, onClick = { remote.press(Key.Home) }) {
                            KeyLabel(stringResource(R.string.home), R.drawable.ic_home)
                        }
                    }
                    Volume(state, remote, sizes)
                }
                state.problem?.let { Problem(it, Modifier.align(Alignment.Center)) }
            }
        }
        state.update?.let { UpdateKey(it, updateApp) }
    }
}

/** Only there when this app has a newer version. */
@Composable
private fun UpdateKey(update: Update, updateApp: () -> Unit) {
    val waits = update.step == UpdateStep.Ready || update.step == UpdateStep.Failed
    RemoteKey(
        Modifier.fillMaxWidth().height(48.dp), container = MaterialTheme.colorScheme.inverseSurface, content = MaterialTheme.colorScheme.inverseOnSurface, corner = 14.dp, enabled = waits, onClick = updateApp,
    ) {
        Text(
            when (update.step) {
                UpdateStep.Ready -> stringResource(R.string.update_app)
                UpdateStep.Downloading -> stringResource(R.string.update_downloading, update.percent)
                UpdateStep.Installing -> stringResource(R.string.update_installing)
                UpdateStep.Failed -> stringResource(R.string.update_failed)
            },
            Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1, textAlign = TextAlign.Center, autoSize = TextAutoSize.StepBased(11.sp, MaterialTheme.typography.labelMedium.fontSize, 0.5.sp),
        )
    }
}

/** Why the TV didn't turn on, and what does work. */
@Composable
private fun Problem(@StringRes problem: Int, modifier: Modifier) = Surface(
    modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, MaterialTheme.shapes.large, MaterialTheme.colorScheme.inverseSurface, MaterialTheme.colorScheme.inverseOnSurface, shadowElevation = 8.dp,
) {
    Column(Modifier.padding(20.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Text(stringResource(problem), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(stringResource(R.string.use_its_remote), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Header(state: RemoteState, remote: RemoteController, narrow: Boolean) = Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
    BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().testTag("title"), Alignment.CenterStart) {
        val roomForName = maxWidth >= 118.dp
        when (state.app) {
            null -> TvName(state, remote::openTvs)
            TvApp.YouTube -> Image(painterResource(R.drawable.logo_youtube_on_dark), "YouTube", Modifier.padding(end = 10.dp).width(110.dp))
            TvApp.Video -> Row(verticalAlignment = Alignment.CenterVertically) {
                KeyIcon(R.drawable.ic_play, 34.dp)
                if (roomForName) Text(stringResource(R.string.video), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false)
            }
            TvApp.Netflix -> Image(painterResource(R.drawable.logo_netflix), "Netflix", Modifier.padding(end = 10.dp).width(102.dp))
        }
    }
    LanguagePicker(state.language, remote::setLanguage)
    Spacer(Modifier.width(if (narrow) 6.dp else 10.dp))
    PowerKey(state, remote, Modifier.width(if (narrow) 126.dp else 138.dp).fillMaxHeight())
}

/** Always in the same place: turns the TV off, or on, or counts down while it does. */
@Composable
private fun PowerKey(state: RemoteState, remote: RemoteController, modifier: Modifier) {
    var waited by remember { mutableStateOf(false) }
    LaunchedEffect(state.status) { waited = false; delay(1500); waited = true }
    val colours = MaterialTheme.colorScheme
    when {
        state.switching == Switching.On -> {
            val stop = stringResource(R.string.stop)
            Surface(remote::stopTurningOn, modifier.semantics { contentDescription = stop }, shape = MaterialTheme.shapes.medium, color = Color.Transparent, contentColor = colours.onBackground, border = BorderStroke(3.dp, colours.primary)) {
                Row(Modifier.clearAndSetSemantics {}, Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                    Text(state.secondsLeft.toString(), style = MaterialTheme.typography.headlineMedium, maxLines = 1)
                    Text(stop, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                }
            }
        }
        // Usually the TV answers right away, so there is nothing to turn on yet.
        state.switching == Switching.Off || state.status == Status.Connecting && !waited && state.tvs.isNotEmpty() -> Box(modifier, Alignment.Center) { CircularProgressIndicator(Modifier.size(34.dp), strokeWidth = 4.dp) }
        state.status == Status.On -> RemoteKey(modifier, container = colours.error, content = colours.onError, onClick = remote::turnOff) {
            KeyLabel(stringResource(R.string.turn_off), R.drawable.ic_power, MaterialTheme.typography.titleMedium, 26.dp)
        }
        else -> RemoteKey(modifier.alpha(if (state.tvs.isEmpty()) .25f else 1f), container = colours.primary, content = colours.onPrimary, onClick = remote::turnOn, enabled = state.tvs.isNotEmpty()) {
            KeyLabel(stringResource(R.string.turn_on), R.drawable.ic_power, MaterialTheme.typography.titleMedium, 26.dp)
        }
    }
}

@Composable
fun TvChoice.shownName() = name.ifEmpty { stringResource(R.string.a_tv) }

/** Which TV this is and, unless it is on, how it is. Opens the list of TVs. */
@Composable
private fun TvName(state: RemoteState, open: () -> Unit) {
    val name = state.tvs.find { it.key == state.tv }?.shownName() ?: stringResource(R.string.no_tv)
    val how = when {
        state.tvs.isEmpty() -> null
        state.switching == Switching.On -> R.string.turning_on
        state.switching == Switching.Off -> R.string.turning_off
        else -> when (state.status) { Status.On -> null; Status.Off -> R.string.tv_off; Status.Connecting -> R.string.connecting; Status.NotFound -> R.string.not_found }
    }?.let { stringResource(it) }
    val label = stringResource(R.string.your_tvs) + ": " + listOfNotNull(name, how).joinToString(", ")
    Surface(
        onClick = open, modifier = Modifier.padding(end = 6.dp).fillMaxHeight().semantics { contentDescription = label },
        shape = MaterialTheme.shapes.medium, color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(Modifier.padding(start = 8.dp, end = 1.dp).clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f, fill = false)) {
                Text(
                    name.replace("-", "-\u200B"), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium.copy(lineHeight = 1.1.em), // lets a model number break after its dash
                    maxLines = 2, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(11.sp, MaterialTheme.typography.labelMedium.fontSize, 0.5.sp),
                )
                if (how != null) Text(how, style = MaterialTheme.typography.labelSmall.copy(lineHeight = 1.2.em), color = MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(10.sp, MaterialTheme.typography.labelSmall.fontSize, 0.5.sp))
            }
            KeyIcon(R.drawable.ic_down, 20.dp)
        }
    }
}

@Composable
fun LanguagePicker(chosen: String, choose: (String) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.language)
    Surface(
        onClick = { open = true }, modifier = Modifier.size(52.dp).semantics { contentDescription = label },
        shape = MaterialTheme.shapes.medium, color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
    ) { Box(contentAlignment = Alignment.Center) { Text("अA", style = MaterialTheme.typography.labelMedium) } }
    DropdownMenu(open, { open = false }) {
        for ((code, name) in listOf("mr" to "मराठी", "en" to "English")) DropdownMenuItem(
            text = { Text(name, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleMedium, color = if (code == chosen) MaterialTheme.colorScheme.primary else Color.Unspecified) },
            onClick = { open = false; choose(code) },
        )
    }
}

/** A button that opens another screen has that screen's colours. */
@Composable
private fun HomeKeys(remote: RemoteController, speak: () -> Unit, sizes: Sizes) {
    Row(Modifier.height(sizes.tall), Arrangement.spacedBy(12.dp)) {
        RemoteKey(Modifier.weight(1f), "YouTube", Color.White, onClick = { remote.open(TvApp.YouTube) }) {
            Image(painterResource(R.drawable.logo_youtube_on_light), null, Modifier.width(122.dp))
        }
        RemoteKey(Modifier.weight(1f), "Netflix", Color.Black, onClick = { remote.open(TvApp.Netflix) }) {
            Image(painterResource(R.drawable.logo_netflix), null, Modifier.width(112.dp))
        }
    }
    SpeakKey(speak, Modifier.fillMaxWidth().height(sizes.tall)) {
        Image(painterResource(R.drawable.logo_youtube_play), null, Modifier.align(Alignment.CenterEnd).padding(end = 18.dp).size(36.dp))
    }
}

/** YouTube's red, because it searches YouTube. */
@Composable
private fun SpeakKey(speak: () -> Unit, modifier: Modifier, extra: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {}) =
    RemoteKey(modifier, stringResource(R.string.speak_to_search), YouTubeRed, Color.White, onClick = speak) {
        KeyLabel(stringResource(R.string.speak), R.drawable.ic_mic, MaterialTheme.typography.headlineMedium, 34.dp)
        extra()
    }

@Composable
private fun SearchKeys(remote: RemoteController, speak: () -> Unit, sizes: Sizes) = Row(Modifier.height(sizes.tall), Arrangement.spacedBy(12.dp)) {
    SpeakKey(speak, Modifier.weight(1.7f))
    RemoteKey(Modifier.weight(1f), onClick = { remote.openTyping() }) { KeyLabel(stringResource(R.string.type), R.drawable.ic_search) }
}

/** For a video from this phone. There is nothing to choose while it plays, so no arrows. */
@Composable
private fun Player(showing: Showing?, canTurn: Boolean, remote: RemoteController, modifier: Modifier) = Surface(modifier.fillMaxWidth(), MaterialTheme.shapes.extraLarge, MaterialTheme.colorScheme.surfaceContainer) {
    val waiting = showing == Showing.Starting || showing == Showing.Turning
    Column(Modifier.padding(14.dp), Arrangement.spacedBy(12.dp)) {
        BoxWithConstraints(Modifier.weight(1.7f).fillMaxWidth(), Alignment.Center) {
            val side = min(maxWidth, maxHeight - 40.dp)
            val words = stringResource(when (showing) { Showing.Starting -> R.string.starting_on_tv; Showing.Turning -> R.string.rotating; Showing.Paused -> R.string.play; else -> R.string.pause })
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // The TV takes about ten seconds to open its player.
                if (waiting) CircularProgressIndicator(Modifier.size(side).padding(8.dp), strokeWidth = 10.dp)
                else RemoteKey(
                    Modifier.size(side), words, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, corner = side / 2, onDown = remote::playPause,
                ) { KeyIcon(if (showing == Showing.Paused) R.drawable.ic_play else R.drawable.ic_pause, side * .62f) }
                Text(words, if (waiting) Modifier else Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            }
        }
        Row(Modifier.weight(1f), Arrangement.spacedBy(12.dp)) {
            val each = Modifier.weight(1f).fillMaxHeight()
            RemoteKey(each, corner = 24.dp, enabled = !waiting, onDown = { remote.skip(-10) }) { KeyStack(stringResource(R.string.rewind), R.drawable.ic_rewind) }
            RemoteKey(each, corner = 24.dp, enabled = !waiting, onDown = { remote.skip(10) }) { KeyStack(stringResource(R.string.forward), R.drawable.ic_forward) }
        }
        if (canTurn) RemoteKey(Modifier.fillMaxWidth().height(56.dp), enabled = !waiting, onClick = remote::turnVideo) { KeyLabel(stringResource(R.string.rotate), R.drawable.ic_rotate) }
    }
}

@Composable
private fun Arrows(state: RemoteState, remote: RemoteController, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxWidth(), Alignment.Center) {
    val watching = state.app != null // OK also plays and pauses, and left and right also skip, so they say so
    Surface(
        if (state.swiping) Modifier.fillMaxSize() else Modifier.size(width = min(maxWidth, maxHeight * 1.12f), height = min(maxHeight, maxWidth * if (watching) 1.5f else 1.15f)),
        shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        if (state.swiping) SwipePad(remote) else Column(Modifier.padding(12.dp), Arrangement.spacedBy(10.dp)) {
            Row(Modifier.weight(1f)) {
                Spacer(Modifier.weight(1f)); Spacer(Modifier.width(10.dp))
                Arrow(remote, Key.Up, R.string.up, R.drawable.ic_up, Modifier.weight(1.15f)); Spacer(Modifier.width(10.dp)); Spacer(Modifier.weight(1f))
            }
            Row(Modifier.weight(1.15f), Arrangement.spacedBy(10.dp)) {
                Arrow(remote, Key.Left, R.string.left, R.drawable.ic_left, Modifier.weight(1f), R.drawable.ic_rewind.takeIf { watching })
                RemoteKey(
                    Modifier.weight(1.15f).fillMaxHeight(), container = MaterialTheme.colorScheme.primary, content = MaterialTheme.colorScheme.onPrimary,
                    corner = 60.dp, onDown = remote::okPressed, onUp = remote::okReleased,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.ok), style = MaterialTheme.typography.headlineLarge)
                        if (watching) KeyIcon(R.drawable.ic_play_pause, 30.dp)
                    }
                }
                Arrow(remote, Key.Right, R.string.right, R.drawable.ic_right, Modifier.weight(1f), R.drawable.ic_forward.takeIf { watching })
            }
            Row(Modifier.weight(1f)) {
                Spacer(Modifier.weight(1f)); Spacer(Modifier.width(10.dp))
                Arrow(remote, Key.Down, R.string.down, R.drawable.ic_down, Modifier.weight(1.15f)); Spacer(Modifier.width(10.dp)); Spacer(Modifier.weight(1f))
            }
        }
        Box(Modifier.fillMaxSize().padding(12.dp), Alignment.TopStart) {
            OutlinedButton(
                onClick = { remote.setSwiping(!state.swiping) }, enabled = LocalKeysWork.current, border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground, disabledContainerColor = MaterialTheme.colorScheme.background, disabledContentColor = MaterialTheme.colorScheme.onBackground),
            ) { Text(stringResource(if (state.swiping) R.string.arrows else R.string.swipe), style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false) }
        }
    }
}

@Composable
private fun Arrow(remote: RemoteController, key: Key, label: Int, icon: Int, modifier: Modifier, also: Int? = null) =
    RepeatingKey({ remote.press(key) }, modifier.fillMaxHeight(), stringResource(label), 22.dp) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            KeyIcon(icon, 54.dp)
            if (also != null) Icon(painterResource(also), null, Modifier.size(26.dp), LocalContentColor.current.copy(alpha = .55f))
        }
    }

@Composable
private fun Volume(state: RemoteState, remote: RemoteController, sizes: Sizes) = Row(Modifier.height(sizes.tall), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    val each = Modifier.weight(1f).fillMaxHeight()
    RepeatingKey({ remote.press(Key.VolumeDown) }, each, stringResource(R.string.volume_down)) { KeyIcon(R.drawable.ic_minus, 40.dp) }
    Column(Modifier.width(74.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.volume), style = MaterialTheme.typography.bodySmall, maxLines = 1)
        Text(if (state.muted) stringResource(R.string.volume_off) else state.volume?.toString().orEmpty(), Modifier.testTag("level"), style = MaterialTheme.typography.headlineMedium.copy(lineHeight = 1.1.em), maxLines = 1, autoSize = TextAutoSize.StepBased(16.sp, MaterialTheme.typography.headlineMedium.fontSize, 1.sp))
    }
    RepeatingKey({ remote.press(Key.VolumeUp) }, each, stringResource(R.string.volume_up)) { KeyIcon(R.drawable.ic_plus, 40.dp) }
    RemoteKey(
        each, container = if (state.muted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
        content = if (state.muted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer, onDown = { remote.press(Key.Mute) },
    ) { Text(stringResource(if (state.muted) R.string.unmute else R.string.mute), style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false) }
}
