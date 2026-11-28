package haze.app

import haze.model.HazeJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/** What the last look on GitHub for a newer Haze found. */
sealed interface UpdateCheck {
    data object NotChecked : UpdateCheck
    data object Checking : UpdateCheck
    data object Newest : UpdateCheck

    /** [url] is the release's APK, or its page when it has none yet. */
    data class Available(val version: String, val url: String, val download: Download = Download.NotStarted) : UpdateCheck {
        val isApk: Boolean get() = url.endsWith(".apk")
    }
    data object Failed : UpdateCheck
}

/** How downloading an update inside Haze is going. */
sealed interface Download {
    data object NotStarted : Download
    data class Running(val progress: Float) : Download
    data class Done(val file: File) : Download
    data object Failed : Download
}

private const val LATEST_RELEASE = "https://api.github.com/repos/jeeplecreeple/haze/releases/latest"

@Serializable
private class GithubRelease(
    @SerialName("tag_name") val tag: String,
    @SerialName("html_url") val page: String,
    val assets: List<GithubAsset> = emptyList(),
)

@Serializable
private class GithubAsset(val name: String, @SerialName("browser_download_url") val url: String)

/** Asks GitHub for the newest release (blocking); throws when GitHub can't be reached. */
internal fun checkLatestRelease(http: OkHttpClient, current: String): UpdateCheck {
    val request = Request.Builder().url(LATEST_RELEASE)
        .header("Accept", "application/vnd.github+json")
        .header("User-Agent", "haze-android/$current")
        .build()
    http.newCall(request).execute().use { resp ->
        if (!resp.isSuccessful) throw IOException("GitHub answered ${resp.code}")
        val release = HazeJson.decodeFromString(GithubRelease.serializer(), resp.body.string())
        val version = release.tag.trimStart('v', 'V')
        if (!isNewer(version, current)) return UpdateCheck.Newest
        val apk = release.assets.firstOrNull { it.name.endsWith(".apk") }
        return UpdateCheck.Available(version, apk?.url ?: release.page)
    }
}

/**
 * Downloads the APK at [url] to [to] (blocking), reporting each whole percent to [progress].
 * Older downloads in the same folder are deleted first.
 */
internal fun downloadApk(http: OkHttpClient, url: String, to: File, progress: (Float) -> Unit): File {
    val dir = to.parentFile ?: throw IOException("No folder for the download")
    dir.mkdirs()
    dir.listFiles()?.forEach { it.delete() }
    val part = File(dir, to.name + ".part")
    http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
        if (!resp.isSuccessful) throw IOException("GitHub answered ${resp.code}")
        val total = resp.body.contentLength()
        var done = 0L
        var shown = -1
        part.outputStream().use { out ->
            resp.body.byteStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    done += n
                    val percent = if (total > 0) (done * 100 / total).toInt() else -1
                    if (percent != shown) {
                        shown = percent
                        progress(percent / 100f)
                    }
                }
            }
        }
        if (total > 0 && done != total) throw IOException("The download stopped early")
    }
    if (!part.renameTo(to)) throw IOException("Couldn't save the download")
    return to
}

/** Whether version [a] comes after [b], number by number (so 0.5.10 is after 0.5.9). */
internal fun isNewer(a: String, b: String): Boolean {
    fun parts(v: String) = v.split('.').map { p -> p.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    val x = parts(a)
    val y = parts(b)
    for (i in 0 until maxOf(x.size, y.size)) {
        val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
        if (d != 0) return d > 0
    }
    return false
}
