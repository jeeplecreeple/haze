package haze.android

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.FileProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import coil3.ImageLoader
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import haze.ui.DemoArt
import haze.ui.Platform
import haze.ui.theme.accentFromPixels
import io.github.jeeplecreeple.haze.BuildConfig
import java.io.File

/** Spotify serves each cover in three sizes; ask for the smallest one that's big enough. */
fun spotifySized(url: String, px: Int): String {
    val match = Regex("ab67616d0000(b273|1e02|4851)").find(url) ?: return url
    val code = when {
        px <= 80 -> "4851"
        px <= 320 -> "1e02"
        else -> "b273"
    }
    return url.replaceRange(match.range, "ab67616d0000$code")
}

/** What the shared screens need from Android: fonts, pictures, the back gesture, links. */
class AndroidPlatform(private val activity: ComponentActivity, private val images: ImageLoader) : Platform {
    private val assets = activity.assets

    override val textFont = FontFamily(
        Font("Inter-Regular.ttf", assets, FontWeight.Normal),
        Font("Inter-Regular.ttf", assets, FontWeight.Medium),
        Font("Inter-SemiBold.ttf", assets, FontWeight.SemiBold),
        Font("Inter-Bold.ttf", assets, FontWeight.Bold),
        Font("Inter-Bold.ttf", assets, FontWeight.ExtraBold),
    )

    override val displayFont = FontFamily(
        Font("InterDisplay-Bold.ttf", assets, FontWeight.Bold),
        Font("InterDisplay-ExtraBold.ttf", assets, FontWeight.ExtraBold),
        Font("Inter-SemiBold.ttf", assets, FontWeight.SemiBold),
        Font("Inter-Regular.ttf", assets, FontWeight.Normal),
    )

    @Composable
    override fun image(url: String?, sizePx: Int): Painter? {
        if (url.isNullOrEmpty()) return null
        if (url.startsWith("demo:")) return remember(url) { DemoArt.painter(url) }
        val request = remember(url, sizePx) {
            ImageRequest.Builder(activity).data(spotifySized(url, sizePx)).size(sizePx.coerceAtLeast(1)).build()
        }
        val painter = rememberAsyncImagePainter(request, images)
        val state by painter.state.collectAsState()
        return if (state is AsyncImagePainter.State.Success) painter else null
    }

    override suspend fun accentOf(url: String): Color? {
        if (url.startsWith("demo:")) return DemoArt.accent(url)
        val request = ImageRequest.Builder(activity).data(spotifySized(url, 64)).size(24).allowHardware(false).build()
        val result = images.execute(request) as? SuccessResult ?: return null
        val bitmap = result.image.toBitmap(24, 24)
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return accentFromPixels(pixels)
    }

    @Composable
    override fun BackHandler(enabled: Boolean, onBack: () -> Unit) {
        androidx.activity.compose.BackHandler(enabled, onBack)
    }

    override fun openUrl(url: String) {
        val uri = Uri.parse(url)
        try {
            CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(activity, uri)
        } catch (_: ActivityNotFoundException) {
            runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        }
    }

    override val canBlur: Boolean = Build.VERSION.SDK_INT >= 31

    override val systemAccent: Color? =
        if (Build.VERSION.SDK_INT >= 31) Color(activity.getColor(android.R.color.system_accent1_300)) else null

    override val appVersion: String = BuildConfig.VERSION_NAME

    override fun toast(message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }

    override fun installApk(file: File) {
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
        val install = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The first time, Android's installer asks to allow Haze to install apps, then carries on.
        runCatching { activity.startActivity(install) }.onFailure { toast("Couldn't open Android's installer") }
    }

    override fun share(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        runCatching { activity.startActivity(Intent.createChooser(send, null)) }
    }

    override fun copyText(text: String) {
        val clipboard = activity.getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("Haze", text))
        // Android 13 and newer show their own note when something is copied.
        if (Build.VERSION.SDK_INT < 33) toast("Copied")
    }
}
