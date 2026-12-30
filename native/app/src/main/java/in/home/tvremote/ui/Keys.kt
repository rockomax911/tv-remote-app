package `in`.home.tvremote.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.home.tvremote.Buzz
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

val LocalBuzz = staticCompositionLocalOf<(Buzz) -> Unit> { {} }

/** Whether the TV is there to press anything on. */
val LocalKeysWork = staticCompositionLocalOf { true }

private val Lit = Color(0xFF7FD4FF)
private val OnLit = Color(0xFF10252F)

/**
 * A button on the remote. It buzzes and lights up as soon as it is touched, and its corners tighten while held.
 * [onDown] acts on touch, for keys where every moment counts; otherwise [onClick] acts on letting go.
 */
@Composable
fun RemoteKey(
    modifier: Modifier = Modifier,
    description: String? = null,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    content: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    corner: Dp = 18.dp,
    onClick: () -> Unit = {},
    onDown: (() -> Unit)? = null,
    onUp: ((pressed: Boolean) -> Unit)? = null,
    enabled: Boolean = true,
    body: @Composable BoxScope.() -> Unit,
) {
    val touches = remember { MutableInteractionSource() }
    val buzz = LocalBuzz.current
    val down by rememberUpdatedState(onDown)
    val up by rememberUpdatedState(onUp)
    var held by remember { mutableStateOf(false) }
    var lit by remember { mutableStateOf(false) }
    var presses by remember { mutableIntStateOf(0) }
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(touches) {
        touches.interactions.collect {
            when (it) {
                is PressInteraction.Press -> { touched = true; held = true; lit = true; presses++; buzz(Buzz.Press); down?.invoke() }
                is PressInteraction.Release -> { held = false; up?.invoke(true) }
                is PressInteraction.Cancel -> { held = false; touched = false; up?.invoke(false) }
            }
        }
    }
    // Long enough to notice around a fingertip. Counting presses catches a tap so quick that held never seems to change.
    LaunchedEffect(held, presses) { if (!held) { delay(140); lit = false } }
    val colour by animateColorAsState(if (lit) Lit else container, if (lit) snap() else tween(180), label = "key")
    val ink by animateColorAsState(if (lit) OnLit else content, if (lit) snap() else tween(180), label = "ink")
    val round by animateDpAsState(if (held) corner * .6f else corner, label = "corner")
    Surface(
        onClick = {
            // Screen readers and keyboards click without touching.
            if (!touched) { down?.invoke(); up?.invoke(true) }
            touched = false
            onClick()
        },
        modifier = if (description == null) modifier else modifier.semantics { contentDescription = description },
        enabled = enabled && LocalKeysWork.current, shape = RoundedCornerShape(round), color = colour, contentColor = ink, interactionSource = touches,
    ) { Box(Modifier.fillMaxSize(), Alignment.Center, content = body) }
}

/** Presses once on touch, and again and again while held. */
@Composable
fun RepeatingKey(onPress: () -> Job, modifier: Modifier = Modifier, description: String? = null, corner: Dp = 18.dp, body: @Composable BoxScope.() -> Unit) {
    var held by remember { mutableStateOf(false) }
    val press by rememberUpdatedState(onPress)
    val buzz = LocalBuzz.current
    LaunchedEffect(held) {
        if (!held) return@LaunchedEffect
        delay(450)
        while (true) { buzz(Buzz.Step); press().join(); delay(140) }
    }
    RemoteKey(modifier, description, corner = corner, onDown = { press(); held = true }, onUp = { held = false }, body = body)
}

@Composable
fun KeyIcon(@DrawableRes icon: Int, size: Dp = 30.dp) = Icon(painterResource(icon), null, Modifier.size(size))

@Composable
fun KeyLabel(text: String, @DrawableRes icon: Int? = null, style: TextStyle = MaterialTheme.typography.labelLarge, iconSize: Dp = 28.dp) =
    Row(Modifier.padding(horizontal = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (icon != null) KeyIcon(icon, iconSize)
        Text(text, style = style, maxLines = 1, softWrap = false)
    }

@Composable
fun KeyStack(text: String, @DrawableRes icon: Int) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    KeyIcon(icon, 60.dp)
    Text(text, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(12.sp, MaterialTheme.typography.labelLarge.fontSize, 1.sp))
}
