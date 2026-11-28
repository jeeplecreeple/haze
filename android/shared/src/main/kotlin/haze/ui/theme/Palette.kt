package haze.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The six colours every screen draws with, as on the desktop. */
@Immutable
data class Palette(
    val background: Color,
    val surface: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val danger: Color,
) {
    val dark: Boolean get() = background.luminance() < 0.4f

    /** Text and icons on top of the accent colour. */
    val onAccent: Color get() = if (accent.luminance() > 0.6f) Color(0xFF111116) else Color.White

    /** A step up from [surface]: pressed rows, chips, fields. */
    val raised: Color get() = lerp(surface, text, if (dark) 0.07f else 0.045f)

    /** Hairlines between things. */
    val outline: Color get() = text.copy(alpha = if (dark) 0.09f else 0.11f)

    val faint: Color get() = text.copy(alpha = 0.38f)

    fun withAccent(color: Color): Palette = copy(accent = color)
}

object Themes {
    val names = listOf("haze", "spotify", "apple-music", "apple-music-dark", "nord", "gruvbox", "catppuccin", "dracula", "light")

    fun label(name: String): String = when (name) {
        "haze" -> "Haze"
        "spotify" -> "Spotify"
        "apple-music" -> "Apple Music"
        "apple-music-dark" -> "Apple Music Dark"
        "nord" -> "Nord"
        "gruvbox" -> "Gruvbox"
        "catppuccin" -> "Catppuccin"
        "dracula" -> "Dracula"
        "light" -> "Light"
        else -> name.replaceFirstChar { it.uppercase() }
    }

    /** A built-in theme's colours (the same presets as the desktop app). */
    fun preset(name: String): Palette {
        val (bg, surface, text, muted, accent, danger) = when (name.lowercase()) {
            "spotify" -> listOf("#121212", "#181818", "#ffffff", "#b3b3b3", "#1db954", "#e22134")
            "apple-music" -> listOf("#ffffff", "#f5f5f7", "#1d1d1f", "#86868b", "#fa2d48", "#ff3b30")
            "apple-music-dark" -> listOf("#1c1c1e", "#2c2c2e", "#f5f5f7", "#98989d", "#fc3c44", "#ff453a")
            "nord" -> listOf("#2e3440", "#3b4252", "#eceff4", "#a3abbd", "#88c0d0", "#bf616a")
            "gruvbox" -> listOf("#282828", "#32302f", "#ebdbb2", "#a89984", "#fabd2f", "#fb4934")
            "catppuccin" -> listOf("#1e1e2e", "#27273a", "#cdd6f4", "#a6adc8", "#cba6f7", "#f38ba8")
            "dracula" -> listOf("#282a36", "#343746", "#f8f8f2", "#a4a8c2", "#ff79c6", "#ff5555")
            "light" -> listOf("#f6f6f8", "#ffffff", "#1c1c22", "#5f6070", "#7c3aed", "#d92d20")
            else -> listOf("#0f0f14", "#1a1a23", "#f1f1f5", "#9a9aae", "#ff5c8a", "#ff4d4f")
        }.map { parseHex(it)!! }
        return Palette(bg, surface, text, muted, accent, danger)
    }

    /** A full palette that goes with [accent]: dark or light page colours tinted toward its hue. */
    fun fromAccent(accent: Color, dark: Boolean): Palette {
        val (h, s, _) = accent.toHsl()
        val tint = min(s * 0.35f, 0.3f)
        fun c(s: Float, l: Float) = hsl(h, s, l)
        return if (dark) {
            Palette(c(tint, 0.07f), c(tint, 0.115f), c(tint * 0.4f, 0.95f), c(tint * 0.6f, 0.66f), accent, Color(0xFFFF4D4F))
        } else {
            Palette(c(tint, 0.965f), c(tint * 0.5f, 1f), c(tint, 0.12f), c(tint, 0.4f), accent, Color(0xFFD92D20))
        }
    }
}

private operator fun <T> List<T>.component6(): T = this[5]

/** Parses "#rgb", "#rrggbb" or "#rrggbbaa" (the "#" is optional). */
fun parseHex(hex: String): Color? {
    val h = hex.trim().removePrefix("#")
    fun byte(i: Int) = h.substring(i, i + 2).toIntOrNull(16)
    return when (h.length) {
        3 -> {
            val d = h.map { it.digitToIntOrNull(16) ?: return null }
            Color(d[0] * 17, d[1] * 17, d[2] * 17)
        }
        6 -> Color(byte(0) ?: return null, byte(2) ?: return null, byte(4) ?: return null)
        8 -> Color(byte(0) ?: return null, byte(2) ?: return null, byte(4) ?: return null, byte(6) ?: return null)
        else -> null
    }
}

fun Color.toHex(): String {
    fun b(v: Float) = (v * 255f + 0.5f).toInt().coerceIn(0, 255).toString(16).padStart(2, '0')
    return "#${b(red)}${b(green)}${b(blue)}"
}

/** Hue (0-360), saturation and lightness (0-1). */
fun Color.toHsl(): Triple<Float, Float, Float> {
    val mx = max(red, max(green, blue))
    val mn = min(red, min(green, blue))
    val l = (mx + mn) / 2f
    if (mx - mn < 1e-6f) return Triple(0f, 0f, l)
    val d = mx - mn
    val s = if (l > 0.5f) d / (2f - mx - mn) else d / (mx + mn)
    val h = when (mx) {
        red -> (green - blue) / d + if (green < blue) 6f else 0f
        green -> (blue - red) / d + 2f
        else -> (red - green) / d + 4f
    }
    return Triple(h * 60f, s, l)
}

fun hsl(h: Float, s: Float, l: Float, alpha: Float = 1f): Color {
    val hh = ((h % 360f) + 360f) % 360f
    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs((hh / 60f) % 2f - 1f))
    val m = l - c / 2f
    val (r, g, b) = when ((hh / 60f).toInt()) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color((r + m).coerceIn(0f, 1f), (g + m).coerceIn(0f, 1f), (b + m).coerceIn(0f, 1f), alpha)
}

/**
 * A vivid colour from cover art (pixels of a small, about 24 by 24 copy, as ARGB ints). Picks the
 * most saturated, reasonably bright pixels and averages them; null for a greyscale cover.
 * The same as the desktop app's `accent_from_image`.
 */
fun accentFromPixels(pixels: IntArray): Color? {
    if (pixels.isEmpty()) return null
    data class Scored(val score: Float, val r: Float, val g: Float, val b: Float)
    val scored = pixels.map { p ->
        val r = ((p shr 16) and 0xff) / 255f
        val g = ((p shr 8) and 0xff) / 255f
        val b = (p and 0xff) / 255f
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val sat = if (mx > 0f) (mx - mn) / mx else 0f
        Scored(sat * min(0.35f + mx, 1f) * (if (mx < 0.25f) 0.2f else 1f), r, g, b)
    }.sortedByDescending { it.score }
    val top = scored.take(24)
    if (top.first().score < 0.15f) return null
    val n = top.size.toFloat()
    val r = top.sumOf { it.r.toDouble() }.toFloat() / n
    val g = top.sumOf { it.g.toDouble() }.toFloat() / n
    val b = top.sumOf { it.b.toDouble() }.toFloat() / n
    // Lift dark picks so the accent stays readable on dark themes.
    val lift = max(0.6f - max(r, max(g, b)), 0f)
    return Color(min(r + lift, 1f), min(g + lift, 1f), min(b + lift, 1f))
}

/** Keeps an accent readable against [background]: lightens or darkens it until it stands out. */
fun readableAccent(accent: Color, background: Color): Color {
    val (h, s, l) = accent.toHsl()
    val darkBg = background.luminance() < 0.4f
    var light = l
    var color = accent
    repeat(12) {
        val contrast = contrast(color, background)
        if (contrast >= 3.2f) return color
        light = if (darkBg) min(light + 0.05f, 0.92f) else max(light - 0.05f, 0.18f)
        color = hsl(h, s, light)
    }
    return color
}

fun contrast(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f
    val lb = b.luminance() + 0.05f
    return max(la, lb) / min(la, lb)
}
