package haze.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.font.FontFamily
import java.io.File

/**
 * What the shared screens need from the system they run on: the Android app provides the real
 * thing, the desktop previews a stand-in.
 */
interface Platform {
    /** Inter for text, Inter Display for big titles and lyrics. */
    val textFont: FontFamily
    val displayFont: FontFamily

    /** The picture at [url], scaled to about [sizePx] pixels; null while it loads (or without a url). */
    @Composable
    fun image(url: String?, sizePx: Int): Painter?

    /** A vivid colour from the picture at [url] (see accentFromPixels), or null. */
    suspend fun accentOf(url: String): Color?

    /** Calls [onBack] instead of leaving when the system back gesture happens. */
    @Composable
    fun BackHandler(enabled: Boolean, onBack: () -> Unit)

    fun openUrl(url: String)

    /** Real blur (Android 12 and newer, and the desktop). */
    val canBlur: Boolean

    /** The wallpaper's accent colour (Material You), where the system has one. */
    val systemAccent: Color?

    val appVersion: String

    /** A short message at the bottom of the screen. */
    fun toast(message: String)

    /** Hands [text] (a link) to another app: the share sheet on Android. */
    fun share(text: String)

    /** Puts [text] on the clipboard. */
    fun copyText(text: String)

    /** Opens the system installer for a downloaded update (Android). */
    fun installApk(file: File)
}

val LocalPlatform = staticCompositionLocalOf<Platform> { error("no Platform provided") }
