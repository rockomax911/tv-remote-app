package `in`.home.tvremote.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.home.tvremote.Buzz
import `in`.home.tvremote.Key
import `in`.home.tvremote.R
import `in`.home.tvremote.RemoteController
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sign

/** Each step of finger travel is one arrow press, a tap is OK, and holding still is a long OK. */
@Composable
fun SwipePad(remote: RemoteController) {
    val buzz = LocalBuzz.current
    val works = LocalKeysWork.current
    var arrow by remember { mutableStateOf<Key?>(null) }
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(arrow, touched) { if (!touched) { delay(350); arrow = null } }
    val colour by animateColorAsState(if (touched) MaterialTheme.colorScheme.outline.copy(alpha = .35f) else MaterialTheme.colorScheme.surfaceContainer, label = "pad")
    Box(
        Modifier.fillMaxSize().background(colour).testTag("pad").pointerInput(remote, works) {
            if (!works) return@pointerInput
            val step = 40.dp.toPx()
            val still = 14.dp.toPx()
            awaitEachGesture {
                val first = awaitFirstDown()
                first.consume()
                touched = true
                buzz(Buzz.Press)
                remote.okPressed()
                val startedAt = first.uptimeMillis
                var from = first.position
                var moved = false
                var lifted = false
                while (true) {
                    val finger = awaitPointerEvent().changes.find { it.id == first.id } ?: break
                    if (!finger.pressed) { lifted = true; break }
                    finger.consume()
                    if (!moved && finger.uptimeMillis - startedAt >= RemoteController.LONG_PRESS) continue // already a long OK
                    if ((finger.position - first.position).getDistance() > still && !moved) { moved = true; remote.okReleased(false) }
                    while (true) {
                        val by = finger.position - from
                        if (maxOf(abs(by.x), abs(by.y)) < step) break
                        // Follow the stronger direction and forget sideways drift.
                        val key: Key
                        if (abs(by.x) >= abs(by.y)) { key = if (by.x > 0) Key.Right else Key.Left; from = Offset(from.x + sign(by.x) * step, finger.position.y) }
                        else { key = if (by.y > 0) Key.Down else Key.Up; from = Offset(finger.position.x, from.y + sign(by.y) * step) }
                        buzz(Buzz.Step)
                        arrow = key
                        remote.swipe(key)
                    }
                }
                touched = false
                if (!moved) remote.okReleased(lifted)
            }
        },
        Alignment.Center,
    ) {
        val shown = arrow
        if (shown == null) Text(stringResource(R.string.swipe_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        else KeyIcon(when (shown) { Key.Up -> R.drawable.ic_up; Key.Down -> R.drawable.ic_down; Key.Left -> R.drawable.ic_left; else -> R.drawable.ic_right }, 130.dp)
    }
}
