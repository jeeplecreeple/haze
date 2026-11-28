package haze.spotify

import haze.model.HazeJson
import haze.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlin.concurrent.thread
import kotlin.coroutines.resume

/** What the playback engine (librespot, on the phone) can do besides playing. */
interface SpotifyCore {
    fun hasSavedLogin(): Boolean

    /** Connects with a fresh login [token], or the saved login when it's null. Returns the username. */
    fun connect(token: String?): String
    fun forgetLogin()

    /** A Web API token from the playback login, and how many seconds it's good for. */
    fun webToken(): Pair<String, Long>
    fun playlistUris(id: String): List<String>
    fun tracks(uris: List<String>): List<Track>

    /** Spotify's lyrics for a song as JSON, or null if it has none. */
    fun lyrics(trackId: String): String?
}

/** Spotify's own client ID (the one its desktop app and librespot use): it's the only kind Spotify streams to. */
const val SPOTIFY_CLIENT_ID = "65b708073fc0480ea92a077233ca87bd"
const val REDIRECT_URI = "http://127.0.0.1:8898/login"
private const val REDIRECT_PORT = 8898

val LOGIN_SCOPES = listOf(
    "streaming", "user-read-private", "user-read-email", "user-library-read", "user-library-modify",
    "playlist-read-private", "playlist-read-collaborative", "playlist-modify-private", "playlist-modify-public",
    "user-top-read", "user-read-recently-played", "user-follow-read", "user-read-playback-state",
)

@Serializable
data class OAuthToken(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String = "",
    @SerialName("expires_in") val expiresIn: Long = 3600,
    /** When it runs out, in ms since 1970 (filled in by us). */
    val expiresAt: Long = 0,
) {
    val expiresSoon: Boolean get() = System.currentTimeMillis() + 60_000 >= expiresAt
}

/**
 * Signs in to Spotify with PKCE (no password ever reaches Haze): opens Spotify's sign-in page,
 * catches where it sends you back to on this phone, and trades the code for a token.
 */
class SpotifyLogin(private val http: OkHttpClient) {
    private val random = SecureRandom()
    @Volatile private var server: Loopback? = null
    @Volatile private var pending: Pending? = null

    private class Pending(val verifier: String, val state: String, val clientId: String)

    /**
     * Opens the sign-in page with [open] and waits for Spotify to send the browser back.
     * Returns the token, or throws with a message that can be shown as is.
     */
    suspend fun signIn(clientId: String = SPOTIFY_CLIENT_ID, open: (String) -> Unit): OAuthToken {
        val verifier = randomString(64)
        val state = randomString(16)
        pending = Pending(verifier, state, clientId)
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val url = "https://accounts.spotify.com/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("client_id", clientId)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("redirect_uri", REDIRECT_URI)
            .addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("code_challenge", challenge)
            .addQueryParameter("scope", LOGIN_SCOPES.joinToString(" "))
            .addQueryParameter("state", state)
            .build().toString()
        server?.close()
        val loopback = try {
            Loopback(REDIRECT_PORT)
        } catch (e: Exception) {
            throw IllegalStateException("Couldn't listen for Spotify's reply (port $REDIRECT_PORT is busy). Close other apps using it and try again.")
        }
        server = loopback
        try {
            open(url)
            val query = loopback.await()
            return finish(query)
        } finally {
            loopback.close()
            if (server === loopback) server = null
        }
    }

    /** For when the browser couldn't come back by itself: the address it ended up on, pasted in. */
    suspend fun finishWithPastedAddress(address: String): OAuthToken {
        val query = address.substringAfter('?', "").split('&').filter { '=' in it }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
        server?.close()
        return finish(query)
    }

    fun cancel() {
        server?.close()
    }

    private suspend fun finish(query: Map<String, String>): OAuthToken {
        val p = pending ?: throw IllegalStateException("Start signing in first")
        query["error"]?.let { throw IllegalStateException(if (it == "access_denied") "Sign-in was cancelled" else "Spotify said: $it") }
        val code = query["code"] ?: throw IllegalStateException("Spotify didn't send a sign-in code back")
        if (query["state"] != null && query["state"] != p.state) throw IllegalStateException("That sign-in reply was for an older attempt. Try again.")
        val form = FormBody.Builder()
            .add("client_id", p.clientId)
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", REDIRECT_URI)
            .add("code_verifier", p.verifier)
            .build()
        return tokenRequest(form).also { pending = null }
    }

    suspend fun refresh(token: OAuthToken, clientId: String = SPOTIFY_CLIENT_ID): OAuthToken {
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("grant_type", "refresh_token")
            .add("refresh_token", token.refreshToken)
            .build()
        val fresh = tokenRequest(form)
        return if (fresh.refreshToken.isEmpty()) fresh.copy(refreshToken = token.refreshToken) else fresh
    }

    private suspend fun tokenRequest(form: FormBody): OAuthToken = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("https://accounts.spotify.com/api/token").post(form).build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body.string()
            if (!resp.isSuccessful) throw IllegalStateException("Spotify refused the sign-in (${resp.code}): ${body.take(200)}")
            val token = HazeJson.decodeFromString<OAuthToken>(body)
            token.copy(expiresAt = System.currentTimeMillis() + token.expiresIn * 1000)
        }
    }

    private fun randomString(n: Int): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
        return String(CharArray(n) { chars[random.nextInt(chars.length)] })
    }
}

/** A one-request web server on 127.0.0.1 that catches Spotify's redirect. */
private class Loopback(port: Int) : Closeable {
    private val socket = ServerSocket(port, 8, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 1000 }
    @Volatile private var closed = false

    suspend fun await(): Map<String, String> = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { close() }
        thread(name = "haze-login", isDaemon = true) {
            val started = System.currentTimeMillis()
            while (!closed && System.currentTimeMillis() - started < 15 * 60_000) {
                val client = try {
                    socket.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: Exception) {
                    break
                }
                client.use { c ->
                    c.soTimeout = 5000
                    val reader = c.getInputStream().bufferedReader()
                    val requestLine = runCatching { reader.readLine() }.getOrNull().orEmpty()
                    val path = requestLine.split(' ').getOrNull(1).orEmpty()
                    if (!path.startsWith("/login")) {
                        c.getOutputStream().write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        return@use
                    }
                    val query = path.substringAfter('?', "").split('&').filter { '=' in it }.associate {
                        URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
                    }
                    val ok = query.containsKey("code")
                    val page = donePage(ok)
                    // Sends the browser straight back to the app; the page is there in case it can't.
                    val head = "HTTP/1.1 302 Found\r\nLocation: haze://login?done=${if (ok) 1 else 0}\r\nContent-Type: text/html; charset=utf-8\r\n" +
                        "Content-Length: ${page.toByteArray().size}\r\nConnection: close\r\n\r\n"
                    c.getOutputStream().write((head + page).toByteArray())
                    c.getOutputStream().flush()
                    if (cont.isActive) cont.resume(query)
                    closed = true
                }
            }
            if (cont.isActive) cont.resume(mapOf("error" to "timed out"))
        }
    }

    override fun close() {
        closed = true
        runCatching { socket.close() }
    }

    private fun donePage(ok: Boolean) = """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<style>body{font-family:system-ui,sans-serif;background:#0f0f14;color:#f1f1f5;text-align:center;padding:22vh 24px 0}
a{display:inline-block;margin-top:24px;padding:14px 28px;border-radius:999px;background:#ff5c8a;color:#111116;font-weight:600;text-decoration:none}</style></head>
<body><h1>${if (ok) "You're signed in" else "Sign-in didn't finish"}</h1><p>${if (ok) "Head back to Haze." else "Go back to Haze and try again."}</p>
<a href="haze://login">Back to Haze</a></body></html>"""
}
