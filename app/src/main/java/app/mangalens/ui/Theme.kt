package app.mangalens.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.mangalens.R
import kotlin.math.pow

/** Colours shared by the reader, setup and settings. The manga typeface is separate. */
@Immutable
internal data class ReaderPalette(
    val paper: Color, val surface: Color, val surfaceHi: Color,
    val ink: Color, val inkSoft: Color,
    val accent: Color, val onAccent: Color, val danger: Color,
    val peach: Color, val onPeach: Color, val indigoWash: Color,
    val indigo: Color, val stroke: Color, val line: Color,
    val sea: Color, val seaWash: Color, val sunset: Color, val sunsetWash: Color,
    val dark: Boolean,
)

internal val LightPalette = ReaderPalette(
    paper = Color(0xFFF5F6FC), surface = Color.White, surfaceHi = Color(0xFFE9ECF7),
    ink = Color(0xFF151C3B), inkSoft = Color(0xFF555F79),
    accent = Color(0xFF465ACC), onAccent = Color.White, danger = Color(0xFFB32C38),
    peach = Color(0xFFFFB78F), onPeach = Color(0xFF291937), indigoWash = Color(0xFFE7EBFF),
    indigo = Color(0xFF4153B6), stroke = Color(0xFF7984A2), line = Color(0xFFDFE3F1),
    sea = Color(0xFF087461), seaWash = Color(0xFFD9F6EE),
    sunset = Color(0xFFAB462A), sunsetWash = Color(0xFFFFE9DF),
    dark = false,
)

internal val DarkPalette = ReaderPalette(
    paper = Color(0xFF101426), surface = Color(0xFF1B2139), surfaceHi = Color(0xFF282F4C),
    ink = Color(0xFFF4F5FF), inkSoft = Color(0xFFB9C1D9),
    accent = Color(0xFFA8B7FF), onAccent = Color(0xFF111940), danger = Color(0xFFFFA99F),
    peach = Color(0xFFFFB997), onPeach = Color(0xFF291937), indigoWash = Color(0xFF29335C),
    indigo = Color(0xFFA9B9FF), stroke = Color(0xFF8794B6), line = Color(0xFF323A57),
    sea = Color(0xFF86E7CE), seaWash = Color(0xFF153D40),
    sunset = Color(0xFFFFB69B), sunsetWash = Color(0xFF452F39),
    dark = true,
)

internal val LocalPalette = staticCompositionLocalOf { LightPalette }

/**
 * True when the system's "Remove animations" is on. Compose already scales
 * finite tweens by the animator scale; this gate covers what it cannot:
 * infinite loops, keyframes and anything timed by a delay.
 */
internal val LocalReducedMotion = staticCompositionLocalOf { false }

internal val ComicNeue = FontFamily(
    Font(R.font.comic_neue_regular, FontWeight.Normal),
    Font(R.font.comic_neue_bold, FontWeight.Bold),
    Font(R.font.comic_neue_italic, FontWeight.Normal, FontStyle.Italic),
    Font(R.font.comic_neue_bold_italic, FontWeight.Bold, FontStyle.Italic),
)

private val Jakarta = FontFamily(
    Font(R.font.jakarta_regular),
    Font(R.font.jakarta_semibold, FontWeight.SemiBold),
    Font(R.font.jakarta_bold, FontWeight.ExtraBold),
)

private fun uiText(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, spacing: Float = 0f) =
    TextStyle(fontFamily = Jakarta, fontWeight = weight, fontSize = size.sp,
        lineHeight = line.sp, letterSpacing = spacing.sp)

internal val ReaderTypography = Typography(
    displayLarge = uiText(48, 56, FontWeight.ExtraBold, -1.6f),
    displayMedium = uiText(42, 50, FontWeight.ExtraBold, -1.4f),
    displaySmall = uiText(36, 44, FontWeight.ExtraBold, -1.2f),
    headlineLarge = uiText(32, 40, FontWeight.ExtraBold, -1f),
    headlineMedium = uiText(28, 36, FontWeight.ExtraBold, -.8f),
    headlineSmall = uiText(24, 31, FontWeight.ExtraBold, -.6f),
    titleLarge = uiText(20, 26, FontWeight.ExtraBold, -.45f),
    titleMedium = uiText(16, 22, FontWeight.SemiBold, -.2f),
    titleSmall = uiText(14, 20, FontWeight.SemiBold),
    bodyLarge = uiText(15, 23),
    bodyMedium = uiText(14, 21),
    bodySmall = uiText(13, 19),
    labelLarge = uiText(16, 22, FontWeight.ExtraBold, -.15f),
    labelMedium = uiText(13, 18, FontWeight.SemiBold),
    labelSmall = uiText(11, 16, FontWeight.ExtraBold, .7f),
)

/** Secrets, model ids and URLs: a monospace face makes a pasted key easy to check at a glance. */
internal val MonoStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp, lineHeight = 20.sp)

private fun schemeFor(p: ReaderPalette) = (if (p.dark) darkColorScheme() else lightColorScheme()).copy(
    primary = p.accent,
    onPrimary = p.onAccent,
    primaryContainer = p.indigoWash,
    onPrimaryContainer = p.ink,
    secondary = p.peach,
    onSecondary = p.onPeach,
    secondaryContainer = p.indigoWash,
    onSecondaryContainer = p.ink,
    tertiary = p.sea,
    onTertiary = p.seaWash,
    background = p.paper,
    onBackground = p.ink,
    surface = p.surface,
    onSurface = p.ink,
    surfaceVariant = p.surfaceHi,
    onSurfaceVariant = p.inkSoft,
    surfaceContainerLowest = p.surface,
    surfaceContainerLow = p.surface,
    surfaceContainer = p.surface,
    surfaceContainerHigh = p.surface,
    surfaceContainerHighest = p.surface,
    surfaceBright = p.surface,
    surfaceDim = p.surface,
    surfaceTint = Color.Transparent,
    inverseSurface = p.ink,
    inverseOnSurface = p.paper,
    outline = p.stroke,
    outlineVariant = p.inkSoft,
    error = p.danger,
    onError = p.paper,
    scrim = Color.Black.copy(alpha = 0.45f),
)

@Composable
fun MangaLensTheme(content: @Composable () -> Unit) {
    val palette = if (isSystemInDarkTheme()) DarkPalette else LightPalette
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = schemeFor(palette), typography = ReaderTypography, content = content)
    }
}

/**
 * The WCAG 2 contrast ratio of two opaque ARGB colours, from 1 (identical)
 * to 21 (black on white). Used by tests that hold the palette to its
 * contrast pairs; alpha is ignored, so composite first.
 */
internal fun contrastRatio(a: Int, b: Int): Double {
    fun channel(c: Int): Double {
        val s = c / 255.0
        return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }
    fun luminance(argb: Int): Double =
        0.2126 * channel((argb shr 16) and 0xFF) +
            0.7152 * channel((argb shr 8) and 0xFF) +
            0.0722 * channel(argb and 0xFF)
    val la = luminance(a)
    val lb = luminance(b)
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}
