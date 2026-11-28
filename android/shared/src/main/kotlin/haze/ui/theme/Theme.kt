package haze.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

@Immutable
data class HazeType(
    val display: TextStyle,
    val headline: TextStyle,
    val title: TextStyle,
    val subtitle: TextStyle,
    val body: TextStyle,
    val bodySmall: TextStyle,
    val label: TextStyle,
    val caption: TextStyle,
    val displayFamily: FontFamily,
)

fun hazeType(text: FontFamily, display: FontFamily) = HazeType(
    display = TextStyle(fontFamily = display, fontWeight = FontWeight.ExtraBold, fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-0.02).em),
    headline = TextStyle(fontFamily = display, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 31.sp, letterSpacing = (-0.015).em),
    title = TextStyle(fontFamily = text, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 24.sp, letterSpacing = (-0.01).em),
    subtitle = TextStyle(fontFamily = text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp),
    body = TextStyle(fontFamily = text, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = text, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    label = TextStyle(fontFamily = text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 17.sp, letterSpacing = 0.01.em),
    caption = TextStyle(fontFamily = text, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    displayFamily = display,
)

/** Corner sizes, from Settings > Appearance > Roundness. */
@Immutable
data class HazeShapes(val small: Dp, val medium: Dp, val large: Dp, val cover: Dp) {
    val smallShape get() = RoundedCornerShape(small)
    val mediumShape get() = RoundedCornerShape(medium)
    val largeShape get() = RoundedCornerShape(large)
    val coverShape get() = RoundedCornerShape(cover)

    companion object {
        fun of(roundness: Float): HazeShapes {
            val r = roundness.coerceIn(0f, 100f) / 100f
            return HazeShapes(small = (4 + 10 * r).dp, medium = (6 + 18 * r).dp, large = (10 + 26 * r).dp, cover = (3 + 13 * r).dp)
        }
    }
}

val LocalPalette = staticCompositionLocalOf { Themes.preset("haze") }
val LocalType = staticCompositionLocalOf<HazeType> { error("no HazeType") }
val LocalShapes = staticCompositionLocalOf { HazeShapes.of(60f) }

object Haze {
    val colors: Palette
        @Composable @ReadOnlyComposable get() = LocalPalette.current
    val type: HazeType
        @Composable @ReadOnlyComposable get() = LocalType.current
    val shapes: HazeShapes
        @Composable @ReadOnlyComposable get() = LocalShapes.current
}

/** Animates every colour of a palette, so theme and cover-accent changes fade. */
@Composable
fun animatePalette(target: Palette): Palette {
    val spec = tween<Color>(600)
    val bg by animateColorAsState(target.background, spec)
    val surface by animateColorAsState(target.surface, spec)
    val text by animateColorAsState(target.text, spec)
    val muted by animateColorAsState(target.muted, spec)
    val accent by animateColorAsState(target.accent, spec)
    val danger by animateColorAsState(target.danger, spec)
    return Palette(bg, surface, text, muted, accent, danger)
}

@Composable
fun HazeTheme(palette: Palette, textFont: FontFamily, displayFont: FontFamily, roundness: Float, content: @Composable () -> Unit) {
    val type = remember(textFont, displayFont) { hazeType(textFont, displayFont) }
    val shapes = remember(roundness) { HazeShapes.of(roundness) }
    val scheme = if (palette.dark) {
        darkColorScheme(
            primary = palette.accent, onPrimary = palette.onAccent, secondary = palette.accent, onSecondary = palette.onAccent,
            background = palette.background, onBackground = palette.text, surface = palette.surface, onSurface = palette.text,
            surfaceVariant = palette.raised, onSurfaceVariant = palette.muted, surfaceContainer = palette.surface,
            surfaceContainerHigh = palette.raised, surfaceContainerHighest = palette.raised,
            surfaceContainerLow = lerp(palette.background, palette.surface, 0.5f), outline = palette.outline,
            outlineVariant = palette.outline, error = palette.danger, secondaryContainer = palette.accent.copy(alpha = 0.22f),
            onSecondaryContainer = palette.text, primaryContainer = palette.accent.copy(alpha = 0.22f), onPrimaryContainer = palette.text,
        )
    } else {
        lightColorScheme(
            primary = palette.accent, onPrimary = palette.onAccent, secondary = palette.accent, onSecondary = palette.onAccent,
            background = palette.background, onBackground = palette.text, surface = palette.surface, onSurface = palette.text,
            surfaceVariant = palette.raised, onSurfaceVariant = palette.muted, surfaceContainer = palette.surface,
            surfaceContainerHigh = palette.raised, surfaceContainerHighest = palette.raised,
            surfaceContainerLow = lerp(palette.background, palette.surface, 0.5f), outline = palette.outline,
            outlineVariant = palette.outline, error = palette.danger, secondaryContainer = palette.accent.copy(alpha = 0.18f),
            onSecondaryContainer = palette.text, primaryContainer = palette.accent.copy(alpha = 0.18f), onPrimaryContainer = palette.text,
        )
    }
    val typography = MaterialTheme.typography.copy(
        bodyLarge = type.body, bodyMedium = type.body, bodySmall = type.bodySmall,
        labelLarge = type.label, labelMedium = type.label, labelSmall = type.caption,
        titleLarge = type.title, titleMedium = type.subtitle, titleSmall = type.label,
        headlineSmall = type.headline, headlineMedium = type.headline, headlineLarge = type.display,
    )
    CompositionLocalProvider(LocalPalette provides palette, LocalType provides type, LocalShapes provides shapes) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
