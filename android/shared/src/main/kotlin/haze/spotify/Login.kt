package haze.spotify

import haze.model.HazeJson
import haze.model.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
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
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlin.concurrent.thread

/** What the playback engine (librespot, on the phone) can do besides playing. */
interface SpotifyCore {
    fun hasSavedLogin(): Boolean

    /** Connects with a fresh login [token], or the saved login when it's null. Returns the username. */
    fun connect(token: String?): String
    fun forgetLogin()

    fun playlistUris(id: String): List<String>
    fun tracks(uris: List<String>): List<Track>

    /** Spotify's lyrics for a song as JSON, or null if it has none. */
    fun lyrics(trackId: String): String?
}

/**
 * Spotify's own client ID (the one its desktop app and librespot use). It's the only kind Spotify
 * streams to, but the Web API (your library, search) turns its tokens away, so Haze reads those
 * through your own Spotify app instead, as on the desktop.
 */
const val SPOTIFY_CLIENT_ID = "65b708073fc0480ea92a077233ca87bd"
const val REDIRECT_URI = "http://127.0.0.1:8898/login"
private const val REDIRECT_PORT = 8898

/** Where you make your own Spotify app. */
const val SPOTIFY_DASHBOARD = "https://developer.spotify.com/dashboard"

/** What Haze reads and changes through your Spotify app. */
val LIBRARY_SCOPES = listOf(
    "user-read-private", "user-read-email", "user-library-read", "user-library-modify",
    "playlist-read-private", "playlist-read-collaborative", "playlist-modify-private", "playlist-modify-public",
    "user-top-read", "user-read-recently-played", "user-follow-read",
)

/** The player's login only needs to stream. */
val PLAYBACK_SCOPES = listOf("streaming")

/** Whether [id] looks like a Spotify Client ID: 32 letters and numbers (0-9 and a-f). */
fun looksLikeClientId(id: String): Boolean = id.trim().let { t -> t.length == 32 && t.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' } }

@Serializable
data class OAuthToken(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String = "",
    @SerialName("expires_in") val expiresIn: Long = 3600,
    /** When it runs out, in ms since 1970 (filled in by us). */
    val expiresAt: Long = 0,
    /** The Spotify app it's for (filled in by us); refreshing it needs the same one. */
    val clientId: String = "",
) {
    val expiresSoon: Boolean get() = System.currentTimeMillis() + 60_000 >= expiresAt
}

/**
 * Signs in to Spotify with PKCE (no password ever reaches Haze): opens Spotify's sign-in page,
 * catches where it sends you back to on this phone, and trades the code for a token.
 */
class SpotifyLogin(private val http: OkHttpClient) {
    private val random = SecureRandom()
    @Volatile private var pending: Pending? = null

    private class Pending(val verifier: String, val state: String, val clientId: String) {
        /** Where Spotify sent the browser back to: caught on the phone, or pasted in. */
        val reply = CompletableDeferred<Map<String, String>>()
    }

    /**
     * Opens the sign-in page of the Spotify app [clientId] with [open] and waits for Spotify to send
     * the browser back (or for [paste]). Returns the token, or throws with a message that can be shown as is.
     */
    suspend fun signIn(clientId: String, scopes: List<String>, open: (String) -> Unit): OAuthToken {
        val p = Pending(randomString(64), randomString(16), clientId)
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(p.verifier.toByteArray()))
        val url = "https://accounts.spotify.com/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("client_id", clientId)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("redirect_uri", REDIRECT_URI)
            .addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("code_challenge", challenge)
            .addQueryParameter("scope", scopes.joinToString(" "))
            .addQueryParameter("state", p.state)
            .build().toString()
        val loopback = try {
            Loopback(REDIRECT_PORT)
        } catch (_: Exception) {
            throw IllegalStateException("Couldn't listen for Spotify's reply (port $REDIRECT_PORT is busy). Close other apps using it and try again.")
        }
        pending = p
        try {
            loopback.start { p.reply.complete(it) }
            open(url)
            return finish(p, p.reply.await())
        } finally {
            loopback.close()
            if (pending === p) pending = null
        }
    }

    /** For when the browser couldn't come back by itself: the address it ended up on, pasted in. False if it isn't one. */
    fun paste(address: String): Boolean {
        val query = queryOf(address.substringAfter('?', ""))
        if ("code" !in query && "error" !in query) return false
        return pending?.reply?.complete(query) == true
    }

    private suspend fun finish(p: Pending, query: Map<String, String>): OAuthToken {
        query["error"]?.let {
            throw IllegalStateException(
                when (it) {
                    "access_denied" -> "Sign-in was cancelled"
                    TIMED_OUT -> "Spotify's page didn't come back in time. Try again."
                    else -> "Spotify said: $it"
                },
            )
        }
        val code = query["code"] ?: throw IllegalStateException("Spotify didn't send a sign-in code back")
        if (query["state"] != null && query["state"] != p.state) throw IllegalStateException("That sign-in reply was for an older attempt. Try again.")
        val form = FormBody.Builder()
            .add("client_id", p.clientId)
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", REDIRECT_URI)
            .add("code_verifier", p.verifier)
            .build()
        return tokenRequest(form, p.clientId)
    }

    /** A new token from the same Spotify app as [token]. */
    suspend fun refresh(token: OAuthToken): OAuthToken {
        val form = FormBody.Builder()
            .add("client_id", token.clientId)
            .add("grant_type", "refresh_token")
            .add("refresh_token", token.refreshToken)
            .build()
        val fresh = tokenRequest(form, token.clientId)
        return if (fresh.refreshToken.isEmpty()) fresh.copy(refreshToken = token.refreshToken) else fresh
    }

    private suspend fun tokenRequest(form: FormBody, clientId: String): OAuthToken = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("https://accounts.spotify.com/api/token").post(form).build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body.string()
            if (!resp.isSuccessful) throw IllegalStateException("Spotify refused the sign-in (${resp.code}): ${body.take(200)}")
            val token = HazeJson.decodeFromString<OAuthToken>(body)
            token.copy(expiresAt = System.currentTimeMillis() + token.expiresIn * 1000, clientId = clientId)
        }
    }

    private fun randomString(n: Int): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
        return String(CharArray(n) { chars[random.nextInt(chars.length)] })
    }
}

private const val TIMED_OUT = "timed out"

private fun queryOf(query: String): Map<String, String> = query.split('&').filter { '=' in it }.associate {
    URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
}

/** A small web server on 127.0.0.1 that catches Spotify's redirect. */
private class Loopback(port: Int) : Closeable {
    private val socket = ServerSocket(port, 8, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 1000 }
    @Volatile private var closed = false

    /** Listens on its own thread and hands the first sign-in reply to [onReply] (or an error after 15 minutes). */
    fun start(onReply: (Map<String, String>) -> Unit) {
        thread(name = "haze-login", isDaemon = true) {
            val started = System.currentTimeMillis()
            while (!closed) {
                if (System.currentTimeMillis() - started > 15 * 60_000) {
                    onReply(mapOf("error" to TIMED_OUT))
                    break
                }
                val client = try {
                    socket.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: Exception) {
                    break
                }
                val query = runCatching { client.use(::answer) }.getOrNull() ?: continue
                onReply(query)
                break
            }
            close()
        }
    }

    /** Answers one request: the sign-in reply's query, or null for anything else (such as a favicon). */
    private fun answer(c: Socket): Map<String, String>? {
        c.soTimeout = 5000
        val requestLine = runCatching { c.getInputStream().bufferedReader().readLine() }.getOrNull().orEmpty()
        val path = requestLine.split(' ').getOrNull(1).orEmpty()
        if (!path.startsWith("/login")) {
            c.getOutputStream().write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return null
        }
        val query = queryOf(path.substringAfter('?', ""))
        val ok = query.containsKey("code")
        val page = donePage(ok)
        // Sends the browser straight back to the app; the page is there in case it can't.
        val head = "HTTP/1.1 302 Found\r\nLocation: haze://login?done=${if (ok) 1 else 0}\r\nContent-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${page.toByteArray().size}\r\nConnection: close\r\n\r\n"
        c.getOutputStream().write((head + page).toByteArray())
        c.getOutputStream().flush()
        return query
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
