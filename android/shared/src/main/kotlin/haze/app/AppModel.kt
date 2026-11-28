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
import haze.spotify.OAuthToken
import haze.spotify.SPOTIFY_CLIENT_ID
import haze.spotify.SpotifyCore
import haze.spotify.SpotifyLogin
import haze.spotify.SpotifySource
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
    data class SigningIn(val step: String) : Session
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
    private var webToken: Pair<String, Long>? = null
    private val tokenLock = Mutex()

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
            if (!saved) {
                _session.value = Session.SignedOut
                return@launch
            }
            _session.value = Session.SigningIn("Connecting to Spotify…")
            connect(null)
        }
    }

    /** Opens Spotify's sign-in page; [open] shows it (a browser tab on the phone). */
    fun signIn(open: (String) -> Unit) {
        if (demo) return
        scope.launch {
            _session.value = Session.SigningIn("Waiting for Spotify…")
            val token = runCatching { login.signIn(clientId, open) }.getOrElse { e ->
                _session.value = Session.Failed(e.message ?: "Sign-in failed")
                return@launch
            }
            saveOAuth(token)
            _session.value = Session.SigningIn("Connecting to Spotify…")
            connect(token.accessToken)
        }
    }

    /** For when the browser couldn't come back by itself. */
    fun signInWithPastedAddress(address: String) {
        scope.launch {
            val token = runCatching { login.finishWithPastedAddress(address) }.getOrElse { e ->
                _session.value = Session.Failed(e.message ?: "That address didn't work")
                return@launch
            }
            saveOAuth(token)
            _session.value = Session.SigningIn("Connecting to Spotify…")
            connect(token.accessToken)
        }
    }

    /** Spotify's sign-in app: your own from Settings > Account, or Haze's. */
    private val clientId: String get() = _settings.value.spotifyClientId.trim().ifEmpty { SPOTIFY_CLIENT_ID }

    fun cancelSignIn() {
        login.cancel()
        _session.value = Session.SignedOut
    }

    private suspend fun connect(token: String?) {
        val core = core ?: return
        val result = withContext(Dispatchers.IO) { runCatching { core.connect(token) } }
        result.onFailure { e ->
            val msg = e.message.orEmpty()
            _session.value = if (token == null) Session.SignedOut else Session.Failed(
                if ("premium" in msg.lowercase()) "Spotify Premium is needed to play music." else "Couldn't connect to Spotify: ${msg.take(200)}",
            )
            return
        }
        val me = runCatching { source.me() }.getOrElse { e ->
            _session.value = Session.Failed("Signed in, but Spotify wouldn't share your profile: ${e.message?.take(200)}")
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
            webToken = null
            _library.value = LibraryData()
            _home.value = HomeData()
            _session.value = Session.SignedOut
        }
    }

    private fun saveOAuth(token: OAuthToken) {
        oauth = token
        storage.write("oauth.json", HazeJson.encodeToString(OAuthToken.serializer(), token))
    }

    /** A Web API token: the playback login's (lasts an hour), else the browser login's. */
    private suspend fun token(refresh: Boolean): String = tokenLock.withLock {
        val now = System.currentTimeMillis()
        val cached = webToken
        if (!refresh && cached != null && cached.second - 60_000 > now) return cached.first
        val core = core
        if (core != null) {
            val fresh = withContext(Dispatchers.IO) { runCatching { core.webToken() }.getOrNull() }
            if (fresh != null) {
                webToken = fresh.first to now + fresh.second * 1000
                return fresh.first
            }
        }
        var o = oauth ?: throw IllegalStateException("Not signed in")
        if (refresh || o.expiresSoon) {
            o = login.refresh(o, clientId)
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
            m.isNotBlank() -> m.take(220)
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
