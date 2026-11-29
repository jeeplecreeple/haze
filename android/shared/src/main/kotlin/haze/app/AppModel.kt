package haze.app

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import haze.data.DemoBrain
import haze.data.DemoSource
import haze.data.MusicSource
import haze.dj.DjController
import haze.dj.Llm
import haze.dj.Speech
import haze.lyrics.Lrclib
import haze.lyrics.Lyrics
import haze.lyrics.parseLrc
import haze.lyrics.parseSpotify
import haze.model.Album
import haze.model.Artist
import haze.model.HazeJson
import haze.model.Playlist
import haze.model.Source
import haze.model.Track
import haze.model.User
import haze.player.Engine
import haze.player.PlayerController
import haze.player.SavedPlayback
import haze.settings.LyricsSource
import haze.settings.Settings
import haze.spotify.LIBRARY_SCOPES
import haze.spotify.OAuthToken
import haze.spotify.PLAYBACK_SCOPES
import haze.spotify.SPOTIFY_CLIENT_ID
import haze.spotify.SpotifyCore
import haze.spotify.SpotifyError
import haze.spotify.SpotifyLogin
import haze.spotify.SpotifySource
import haze.spotify.looksLikeClientId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** Something that loads: still loading, there, or failed with a message to show. */
@Immutable
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>

    val valueOrNull: T? get() = (this as? Ready<T>)?.value
}

@Immutable
sealed interface Session {
    /** Checking for a saved login. */
    data object Starting : Session
    data object SignedOut : Session
    /** [hint] is set while Spotify's page is open in the browser. */
    data class SigningIn(val step: String, val hint: String? = null) : Session
    data class Ready(val user: User) : Session
    data class Failed(val message: String) : Session
}

@Immutable
data class LibraryData(
    val playlists: Load<List<Playlist>> = Load.Loading,
    val liked: Load<List<Track>> = Load.Loading,
    val albums: Load<List<Album>> = Load.Loading,
    val artists: Load<List<Artist>> = Load.Loading,
)

@Immutable
data class HomeData(
    val recent: Load<List<Source>> = Load.Loading,
    val topTracks: Load<List<Track>> = Load.Loading,
    val topArtists: Load<List<Artist>> = Load.Loading,
)

@Immutable
data class LyricsState(val trackId: String? = null, val lyrics: Load<Lyrics?> = Load.Loading)

/**
 * Everything the screens show and do, in one place: settings, your Spotify session and library,
 * the player, lyrics and the DJ. The Android app makes one with the real engine; the previews and
 * demo mode make one with the demo library.
 */
class AppModel(
    val scope: CoroutineScope,
    private val storage: Storage,
    val engine: Engine,
    private val core: SpotifyCore?,
    val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build(),
    val demo: Boolean = core == null,
    val appVersion: String = "dev",
    speech: Speech? = null,
    /** Why the playback engine didn't start, when it didn't (shown instead of the sign-in page). */
    private val startProblem: String? = null,
    /** Where updates are downloaded to; null where Haze can't install them itself (it opens the link instead). */
    private val updatesDir: File? = null,
) {
    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<Settings> = _settings

    private val _session = MutableStateFlow<Session>(Session.Starting)
    val session: StateFlow<Session> = _session

    private val _library = MutableStateFlow(LibraryData())
    val library: StateFlow<LibraryData> = _library

    private val _home = MutableStateFlow(HomeData())
    val home: StateFlow<HomeData> = _home

    private val _liked = MutableStateFlow<Set<String>>(emptySet())
    val likedIds: StateFlow<Set<String>> = _liked

    private val _lyrics = MutableStateFlow(LyricsState())
    val lyrics: StateFlow<LyricsState> = _lyrics

    /** The playing cover's colour, for "accent from cover". Set by the UI, which can read pictures. */
    val coverAccent = MutableStateFlow<Color?>(null)

    private val _searches = MutableStateFlow(storage.read("searches.json")?.let { runCatching { HazeJson.decodeFromString<List<String>>(it) }.getOrNull() }.orEmpty())
    val recentSearches: StateFlow<List<String>> = _searches

    val login = SpotifyLogin(http)
    private var oauth: OAuthToken? = storage.read("oauth.json")?.let { runCatching { HazeJson.decodeFromString<OAuthToken>(it) }.getOrNull() }
    private val tokenLock = Mutex()
    private var signInJob: Job? = null

    var source: MusicSource = if (demo) DemoSource() else SpotifySource(http, ::token, core)
        private set

    val player = PlayerController(engine, scope)
    val dj = DjController(scope, settings, { source }, player, if (demo) DemoBrain() else Llm(http), speech) { duck -> engine.setVolume(if (duck) 0.35f else 1f) }

    /** Whether the DJ can start: it has what its AI service needs (the demo DJ needs nothing). */
    val djReady: Boolean get() = (demo && !demoDjUnset) || settings.value.dj.ready

    /** The music engine couldn't start on this phone, so signing in can't help. */
    val playerMissing: Boolean get() = !demo && core == null

    /** For the previews: shows the screen for [session] (welcome, signing in) without signing in. */
    fun showSessionForPreview(session: Session) {
        _session.value = session
    }

    /** For pictures of the DJ before it's set up, in demo mode. */
    var demoDjUnset = false

    private val _update = MutableStateFlow<UpdateCheck>(UpdateCheck.NotChecked)
    val update: StateFlow<UpdateCheck> = _update

    /** Looks on GitHub for a newer Haze. [quiet] (the check when Haze opens) doesn't report failures. */
    fun checkForUpdate(quiet: Boolean = false) {
        if (demo || _update.value == UpdateCheck.Checking) return
        _update.value = UpdateCheck.Checking
        scope.launch {
            _update.value = withContext(Dispatchers.IO) {
                runCatching { checkLatestRelease(http, appVersion) }
                    .getOrElse { if (quiet) UpdateCheck.NotChecked else UpdateCheck.Failed }
            }
        }
    }

    /** Whether tapping an update downloads and installs it right here (rather than opening its link). */
    fun installsUpdates(found: UpdateCheck.Available): Boolean = updatesDir != null && found.isApk

    /** Downloads the update that was found; the screen then hands the file to Android's installer. */
    fun downloadUpdate() {
        val found = _update.value as? UpdateCheck.Available ?: return
        val dir = updatesDir ?: return
        if (found.download is Download.Running || !found.isApk) return
        _update.value = found.copy(download = Download.Running(0f))
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    downloadApk(http, found.url, File(dir, "haze-${found.version}.apk")) { p ->
                        _update.value = found.copy(download = Download.Running(p))
                    }
                }
            }
            _update.value = found.copy(download = result.fold({ Download.Done(it) }, { Download.Failed }))
        }
    }

    /** For the previews: shows what an update check found. */
    fun showUpdateForPreview(check: UpdateCheck) {
        _update.value = check
    }
    private val lrclib = Lrclib(http, "haze-android/$appVersion (https://github.com/jeeplecreeple/haze)")
    private val lyricsCache = LinkedHashMap<String, Lyrics?>()
    private var lyricsJob: Job? = null

    init {
        applyPlayback()
        player.onTrackStarted = { track ->
            dj.onTrackStarted(track)
            loadLyrics(track)
            savePlaybackSoon()
        }
        player.onNeedMore = { _ ->
            if (_settings.value.playback.autoplay) dj.continueFrom().ifEmpty { similarTo(player.state.value.track) } else emptyList()
        }
        scope.launch {
            settings.drop(1).collectLatest {
                delay(400)
                withContext(Dispatchers.IO) { storage.write("settings.json", HazeJson.encodeToString(Settings.serializer(), it)) }
            }
        }
        scope.launch {
            settings.distinctUntilChangedBy { it.playback }.drop(1).collectLatest { applyPlayback() }
        }
        scope.launch {
            settings.distinctUntilChangedBy { it.lyrics.sources }.drop(1).collectLatest {
                lyricsCache.clear()
                player.state.value.track?.let(::loadLyrics)
            }
        }
    }

    private fun loadSettings(): Settings = storage.read("settings.json")?.let {
        runCatching { HazeJson.decodeFromString(Settings.serializer(), it) }.getOrNull()
    } ?: Settings()

    fun updateSettings(change: (Settings) -> Settings) = _settings.update(change)

    private fun applyPlayback() {
        val p = _settings.value.playback
        engine.configure(p.quality.kbps, p.normalise, p.gapless)
    }

    /** Checks for a saved login and signs in with it; called once at start. */
    fun start() {
        if (_settings.value.checkUpdates) checkForUpdate(quiet = true)
        // An update downloaded last time has been installed (or given up on) by now.
        updatesDir?.let { dir -> scope.launch(Dispatchers.IO) { dir.listFiles()?.forEach { it.delete() } } }
        scope.launch {
            if (demo) {
                signedIn(source.me())
                return@launch
            }
            val core = core ?: run {
                _session.value = Session.Failed("Haze's player didn't start on this phone: ${startProblem ?: "unknown problem"}")
                return@launch
            }
            val saved = withContext(Dispatchers.IO) { runCatching { core.hasSavedLogin() }.getOrDefault(false) }
            // Both logins have to be there: your Spotify app's (your library) and the player's.
            if (!saved || !hasLibraryLogin()) {
                _session.value = Session.SignedOut
                return@launch
            }
            _session.value = Session.SigningIn("Connecting to Spotify…")
            if (connectPlayer(null) != null) {
                _session.value = Session.SignedOut
                return@launch
            }
            loadProfile()
        }
    }

    /** Whether there's a library login from the Spotify app in Settings. */
    private fun hasLibraryLogin(): Boolean {
        val id = _settings.value.spotifyClientId.trim()
        return id.isNotEmpty() && oauth?.clientId == id
    }

    /**
     * Signs in twice, as on the desktop: to your library through your own Spotify app, then the
     * player's login with Spotify's own ID, the only kind Spotify streams to. The player's login is
     * kept, so that step only comes up the first time. [open] shows Spotify's page in the browser.
     */
    fun signIn(open: (String) -> Unit) {
        if (demo) return
        val core = core ?: return
        val appId = _settings.value.spotifyClientId.trim()
        if (!looksLikeClientId(appId)) return
        signInJob?.cancel()
        signInJob = scope.launch {
            try {
                val savedPlayer = withContext(Dispatchers.IO) { runCatching { core.hasSavedLogin() }.getOrDefault(false) }
                var browsed = false
                if (!hasLibraryLogin()) {
                    _session.value = Session.SigningIn(
                        if (savedPlayer) "Signing in to your library" else "Step 1 of 2: your library",
                        "Sign in on Spotify's page and tap Agree. Haze comes back by itself.",
                    )
                    saveOAuth(login.signIn(appId, LIBRARY_SCOPES, open))
                    browsed = true
                }
                _session.value = Session.SigningIn("Connecting to Spotify…")
                val playerReady = savedPlayer && connectPlayer(null) == null
                val problem = if (playerReady) null else {
                    // Gives the browser time to hand the phone back to Haze before it opens again.
                    if (browsed) delay(800)
                    _session.value = Session.SigningIn(
                        if (browsed) "Step 2 of 2: playing music" else "Signing in so Haze can play music",
                        "Spotify asks once more so Haze can play music. Tap Agree.",
                    )
                    val player = login.signIn(SPOTIFY_CLIENT_ID, PLAYBACK_SCOPES, open)
                    _session.value = Session.SigningIn("Connecting to Spotify…")
                    connectPlayer(player.accessToken)
                }
                if (problem != null) _session.value = Session.Failed(problem) else loadProfile()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _session.value = Session.Failed(e.message ?: "Sign-in failed")
            }
        }
    }

    /** For when the browser couldn't come back by itself; false if [address] isn't Spotify's reply. */
    fun pasteSignInAddress(address: String): Boolean = login.paste(address.trim())

    fun cancelSignIn() {
        signInJob?.cancel()
        signInJob = null
        _session.value = Session.SignedOut
    }

    /** Connects the player with a fresh login [token], or the saved one. What went wrong, or null. */
    private suspend fun connectPlayer(token: String?): String? {
        val core = core ?: return "Haze's player didn't start on this phone"
        val e = withContext(Dispatchers.IO) { runCatching { core.connect(token) } }.exceptionOrNull() ?: return null
        // The engine's message ends with librespot's reason, after its own "(Premium is needed): ".
        val why = e.message.orEmpty().substringAfter("): ")
        return if ("premium" in why.lowercase()) "Spotify Premium is needed to play music." else "Couldn't connect to Spotify: ${why.take(200)}"
    }

    /** Reads your profile (which also shows your Spotify app works) and opens Haze. */
    private suspend fun loadProfile() {
        val me = runCatching { source.me() }.getOrElse { e ->
            _session.value = Session.Failed(
                when ((e as? SpotifyError)?.status) {
                    403 -> "Spotify won't let your account use your Spotify app. On the Spotify dashboard, open the app, then User Management, and add the email you use for Spotify."
                    429 -> e.message.orEmpty()
                    else -> "Signed in, but Spotify wouldn't share your profile: ${friendly(e)}"
                },
            )
            return
        }
        signedIn(me)
    }

    private fun signedIn(user: User) {
        _session.value = Session.Ready(user)
        refreshLibrary()
        refreshHome()
        restorePlayback()
    }

    fun signOut() {
        scope.launch {
            player.pause()
            dj.stop()
            withContext(Dispatchers.IO) { runCatching { core?.forgetLogin() } }
            storage.delete("oauth.json")
            storage.delete("playback.json")
            oauth = null
            _library.value = LibraryData()
            _home.value = HomeData()
            _session.value = Session.SignedOut
        }
    }

    private fun saveOAuth(token: OAuthToken) {
        oauth = token
        storage.write("oauth.json", HazeJson.encodeToString(OAuthToken.serializer(), token))
    }

    /** A Web API token from your Spotify app's login, renewed when it's about to run out. */
    private suspend fun token(refresh: Boolean): String = tokenLock.withLock {
        var o = oauth ?: throw IllegalStateException("Sign in again")
        if (refresh || o.expiresSoon) {
            o = login.refresh(o)
            saveOAuth(o)
        }
        o.accessToken
    }

    fun refreshLibrary() {
        val src = source
        scope.launch {
            val playlists = async { load { src.playlists() } }
            val liked = async { load { src.liked() } }
            val albums = async { load { src.savedAlbums() } }
            val artists = async { load { src.followedArtists() } }
            _library.update { it.copy(playlists = playlists.await()) }
            val likedTracks = liked.await()
            _library.update { it.copy(liked = likedTracks) }
            likedTracks.valueOrNull?.let { list -> _liked.value = list.mapTo(HashSet()) { it.id } }
            _library.update { it.copy(albums = albums.await(), artists = artists.await()) }
        }
    }

    fun refreshHome() {
        val src = source
        scope.launch {
            val recent = async { load { src.recentSources() } }
            val top = async { load { src.topTracks() } }
            val artists = async { load { src.topArtists() } }
            _home.value = HomeData(recent.await(), top.await(), artists.await())
        }
    }

    suspend fun <T> load(block: suspend () -> T): Load<T> = withContext(Dispatchers.IO) {
        runCatching { Load.Ready(block()) }.getOrElse { Load.Failed(friendly(it)) }
    }

    fun friendly(e: Throwable): String {
        val m = e.message.orEmpty()
        return when {
            "Unable to resolve host" in m || "UnknownHost" in e.javaClass.simpleName -> "You're offline"
            "timeout" in m.lowercase() -> "Spotify took too long to answer"
            m.isNotBlank() -> m.take(360)
            else -> "Something went wrong"
        }
    }

    fun isLiked(track: Track) = track.id in _liked.value

    fun toggleLike(track: Track) {
        val liked = !isLiked(track)
        _liked.update { if (liked) it + track.id else it - track.id }
        _library.update { lib ->
            val list = lib.liked.valueOrNull ?: return@update lib
            lib.copy(liked = Load.Ready(if (liked) listOf(track) + list else list.filter { it.id != track.id }))
        }
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { source.setLiked(track, liked) } }.onFailure {
                _liked.update { ids -> if (liked) ids - track.id else ids + track.id }
                player.say("Couldn't update Liked Songs: ${friendly(it)}")
            }
        }
    }

    fun rememberSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        _searches.update { (listOf(q) + it.filter { s -> !s.equals(q, ignoreCase = true) }).take(10) }
        storage.write("searches.json", HazeJson.encodeToString(_searches.value))
    }

    fun forgetSearches() {
        _searches.value = emptyList()
        storage.delete("searches.json")
    }

    fun loadLyrics(track: Track) {
        if (_lyrics.value.trackId == track.id && _lyrics.value.lyrics is Load.Ready) return
        lyricsCache[track.id]?.let {
            _lyrics.value = LyricsState(track.id, Load.Ready(it))
            return
        }
        _lyrics.value = LyricsState(track.id, Load.Loading)
        lyricsJob?.cancel()
        lyricsJob = scope.launch {
            val found = withContext(Dispatchers.IO) { findLyrics(track) }
            lyricsCache[track.id] = found
            while (lyricsCache.size > 40) lyricsCache.remove(lyricsCache.keys.first())
            if (player.state.value.track?.id == track.id) _lyrics.value = LyricsState(track.id, Load.Ready(found))
        }
    }

    private fun findLyrics(track: Track): Lyrics? {
        if (demo) return parseLrc(track, haze.data.Demo.LYRICS_LRC, "Demo")
        for (src in _settings.value.lyrics.sources) {
            val found = runCatching {
                when (src) {
                    LyricsSource.Spotify -> core?.lyrics(track.id)?.let { parseSpotify(track, it) }
                    LyricsSource.Lrclib -> lrclib.fetch(track)
                }
            }.getOrNull()
            if (found != null) return found
        }
        return null
    }

    private suspend fun similarTo(track: Track?): List<Track> {
        val artistId = track?.artistIds?.firstOrNull() ?: return emptyList()
        return runCatching { source.artist(artistId).topTracks.filter { it.id != track.id }.shuffled().take(10) }.getOrDefault(emptyList())
    }

    private var saveJob: Job? = null

    fun savePlaybackSoon() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(1500)
            savePlayback()
        }
    }

    fun savePlayback() {
        val saved = player.saved() ?: return
        storage.write("playback.json", HazeJson.encodeToString(SavedPlayback.serializer(), saved))
    }

    private fun restorePlayback() {
        if (player.state.value.track != null) return
        val saved = storage.read("playback.json")?.let { runCatching { HazeJson.decodeFromString<SavedPlayback>(it) }.getOrNull() } ?: return
        player.restore(saved)
    }
}

val LocalApp = staticCompositionLocalOf<AppModel> { error("no AppModel") }
