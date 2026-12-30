package `in`.home.tvremote.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.home.tvremote.R
import `in`.home.tvremote.TvApp

val YouTubeRed = Color(0xFFE1002D)

/** background: the page. surfaceContainer: behind the arrows. secondaryContainer: buttons. primary: OK. tertiary: Home. error: Turn off. */
private fun scheme(page: Long, well: Long, key: Long, onKey: Long, ok: Long, onOk: Long, line: Long, soft: Long) = darkColorScheme(
    background = Color(page), onBackground = Color.White,
    surface = Color(page), onSurface = Color.White, onSurfaceVariant = Color(soft),
    surfaceContainer = Color(well), surfaceContainerHigh = Color(well), surfaceContainerHighest = Color(well),
    secondaryContainer = Color(key), onSecondaryContainer = Color(onKey),
    primary = Color(ok), onPrimary = Color(onOk),
    tertiary = Color(0xFF1F6FA8), onTertiary = Color.White,
    error = Color(0xFFC9253A), onError = Color.White,
    outline = Color(line), outlineVariant = Color(line),
    inverseSurface = Color.White, inverseOnSurface = Color(0xFF10252F),
)

private val Home = scheme(page = 0xFF0F2E3D, well = 0xFF0A2230, key = 0xFFF2F5F0, onKey = 0xFF10252F, ok = 0xFFFFB81C, onOk = 0xFF10252F, line = 0xFF5C8496, soft = 0xFFB9CED4)
private val YouTube = scheme(page = 0xFF0F0F0F, well = 0xFF262626, key = 0xFFF1F1F1, onKey = 0xFF0F0F0F, ok = 0xFFE1002D, onOk = 0xFFFFFFFF, line = 0xFF7A7A7A, soft = 0xFFC8C8C8)
private val Netflix = scheme(page = 0xFF000000, well = 0xFF191919, key = 0xFF3A3A3A, onKey = 0xFFFFFFFF, ok = 0xFFE50914, onOk = 0xFFFFFFFF, line = 0xFF7A7A7A, soft = 0xFFC8C8C8)

private val Video = scheme(page = 0xFF17131F, well = 0xFF262033, key = 0xFFF3F1F6, onKey = 0xFF17131F, ok = 0xFFFFB81C, onOk = 0xFF17131F, line = 0xFF7D7490, soft = 0xFFCBC5D6)

/** Drawn by the Braille Institute for low-vision readers. Marathi falls back to the phone's own font. */
private val Atkinson = FontFamily(Font(R.font.atkinson_regular), Font(R.font.atkinson_bold, FontWeight.Bold))

private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(fontFamily = Atkinson, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)
private val Type = Typography(
    headlineLarge = style(34, 40, FontWeight.Bold),
    headlineMedium = style(28, 34, FontWeight.Bold),
    titleLarge = style(23, 29, FontWeight.Bold),
    titleMedium = style(20, 26, FontWeight.Bold),
    bodyLarge = style(21, 29),
    bodyMedium = style(18, 24),
    bodySmall = style(16, 21),
    labelLarge = style(21, 27, FontWeight.Bold),
    labelMedium = style(17, 22, FontWeight.Bold),
    labelSmall = style(14, 18, FontWeight.Bold),
)

@Composable
fun RemoteTheme(app: TvApp?, content: @Composable () -> Unit) {
    val target = when (app) { TvApp.YouTube -> YouTube; TvApp.Netflix -> Netflix; TvApp.Video -> Video; null -> Home }
    MaterialTheme(
        colorScheme = target.animated(),
        typography = Type,
        shapes = Shapes(small = RoundedCornerShape(14.dp), medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(40.dp)),
        content = content,
    )
}

/** Moving between Home, YouTube and Netflix fades the colours instead of jumping. */
@Composable
private fun ColorScheme.animated(): ColorScheme {
    @Composable fun fade(to: Color) = animateColorAsState(to, tween(220), label = "colour").value
    return copy(
        background = fade(background), surface = fade(surface), onSurfaceVariant = fade(onSurfaceVariant),
        surfaceContainer = fade(surfaceContainer), secondaryContainer = fade(secondaryContainer), onSecondaryContainer = fade(onSecondaryContainer),
        primary = fade(primary), onPrimary = fade(onPrimary), outline = fade(outline),
    )
}
