package haze.app

import haze.model.HazeJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** What the last look on GitHub for a newer Haze found. */
sealed interface UpdateCheck {
    data object NotChecked : UpdateCheck
    data object Checking : UpdateCheck
    data object Newest : UpdateCheck

    /** [url] downloads the APK, or opens the release page when the release has none yet. */
    data class Available(val version: String, val url: String) : UpdateCheck
    data object Failed : UpdateCheck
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
