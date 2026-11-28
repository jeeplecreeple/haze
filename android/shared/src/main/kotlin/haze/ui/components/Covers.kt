package haze.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import haze.model.Source
import haze.ui.LocalPlatform
import haze.ui.icons.HazeIcon
import haze.ui.icons.Lucide
import haze.ui.icons.Solid
import haze.ui.theme.Haze
import haze.ui.theme.hsl
import haze.ui.theme.toHsl
import kotlin.math.exp

/** What the frosted panels blur: the page under them. Null where there's nothing to blur. */
val LocalHazeState = staticCompositionLocalOf<HazeState?> { null }

/** Settings > Appearance > Frosted glass, and whether the phone can do it. */
val LocalGlass = staticCompositionLocalOf { true }

/**
 * A frosted-glass panel: whatever scrolls behind it shows through, blurred and tinted.
 * Without blur (older phones, or glass turned off) it's a solid panel instead.
 */
@Composable
fun Modifier.glass(shape: Shape, tint: Color = Haze.colors.surface, strength: Float = 0.62f, edge: Boolean = true): Modifier {
    val state = LocalHazeState.current
    val c = Haze.colors
    val base = this.clip(shape)
    val filled = if (state != null && LocalGlass.current) {
        val style = remember(tint, strength, c.background) {
            HazeBlurStyle {
                blurRadius(26.dp)
                backgroundColor(c.background)
                noiseFactor(0.05f)
                colorEffects(listOf(HazeColorEffect.tint(tint.copy(alpha = strength))))
                fallbackColorEffect(HazeColorEffect.tint(tint.copy(alpha = 0.97f)))
            }
        }
        base.hazeBlur(HazeInput.Sources(state), style = style)
    } else {
        base.background(tint.copy(alpha = 0.97f))
    }
    return if (edge) filled.border(1.dp, Brush.verticalGradient(listOf(c.text.copy(alpha = 0.13f), c.text.copy(alpha = 0.03f))), shape) else filled
}

const val LIKED_ART = "haze:liked"
const val DJ_ART = "haze:dj"

fun Source.art(): String? = when (this) {
    is Source.FromPlaylist -> playlist.imageUrl
    is Source.FromAlbum -> album.imageUrl
    is Source.FromArtist -> artist.imageUrl
    Source.Liked -> LIKED_ART
    is Source.Dj -> DJ_ART
    else -> null
}

/**
 * Cover art, cut to [shape]. Fades in once loaded; until then (or with no picture) it's a soft
 * panel with [icon]. [hint] is roughly how big it's drawn, so a small enough copy is fetched.
 */
@Composable
fun Cover(
    url: String?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Haze.shapes.cover),
    hint: Dp = 64.dp,
    icon: ImageVector = Lucide.Music,
) {
    val c = Haze.colors
    when (url) {
        LIKED_ART -> {
            Box(
                modifier.clip(shape).background(Brush.linearGradient(listOf(Color(0xFF6E3BF5), c.accent, Color(0xFFFFB38A)), Offset.Zero, Offset.Infinite)),
                contentAlignment = Alignment.Center,
            ) { HazeIcon(Solid.Heart, size = hint * 0.36f, tint = Color.White) }
            return
        }
        DJ_ART -> {
            val (h, _, _) = c.accent.toHsl()
            Box(
                modifier.clip(shape).background(Brush.linearGradient(listOf(hsl(h - 40, 0.8f, 0.45f), c.accent, hsl(h + 50, 0.85f, 0.65f)), Offset.Zero, Offset.Infinite)),
                contentAlignment = Alignment.Center,
            ) { HazeIcon(Solid.Sparkle, size = hint * 0.4f, tint = Color.White) }
            return
        }
    }
    val px = with(LocalDensity.current) { hint.roundToPx() }
    val painter = if (url.isNullOrEmpty()) null else LocalPlatform.current.image(url, px)
    val alpha by animateFloatAsState(if (painter != null) 1f else 0f, tween(320), label = "cover")
    Box(modifier.clip(shape).background(c.raised), contentAlignment = Alignment.Center) {
        if (alpha < 1f) HazeIcon(icon, size = (hint * 0.32f).coerceAtMost(40.dp), tint = c.faint)
        if (painter != null) {
            Image(painter, null, Modifier.fillMaxSize().alpha(alpha), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
fun Avatar(url: String?, modifier: Modifier = Modifier, hint: Dp = 48.dp) =
    Cover(url, modifier, CircleShape, hint, Lucide.User)

/**
 * A round glow of [color] that fades out like a soft light (a bell curve, not a straight ramp,
 * so there's no visible edge where it ends).
 */
fun softGlow(color: Color, alpha: Float, center: Offset, radius: Float): Brush {
    val floor = exp(-5.76f)
    val stops = Array(8) { i ->
        val t = i / 7f
        val g = ((exp(-(t * 2.4f) * (t * 2.4f)) - floor) / (1f - floor)).coerceIn(0f, 1f)
        t to color.copy(alpha = alpha * g)
    }
    return Brush.radialGradient(*stops, center = center, radius = radius)
}

/** A soft blob of [color] behind something, without painting outside the box it's given. */
fun Modifier.glow(color: Color, strength: Float = 0.5f): Modifier = drawBehind {
    drawRect(softGlow(color, strength, center, size.minDimension / 2))
}
