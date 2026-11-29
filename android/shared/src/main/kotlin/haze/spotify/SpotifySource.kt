package haze.spotify

import haze.data.AlbumPage
import haze.data.ArtistPage
import haze.data.MusicSource
import haze.data.SearchResults
import haze.model.Album
import haze.model.Artist
import haze.model.HazeJson
import haze.model.Playlist
import haze.model.Source
import haze.model.Track
import haze.model.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class SpotifyError(val status: Int, message: String) : Exception(message)

private const val API = "https://api.spotify.com/v1"
private const val MAX_LIST = 10_000

@Serializable private data class Img(val url: String = "", val width: Int? = null)
@Serializable private data class Followers(val total: Int = 0)
@Serializable private data class RArtist(val id: String? = null, val name: String = "", val images: List<Img> = emptyList(), val genres: List<String> = emptyList(), val followers: Followers? = null)
@Serializable private data class Page<T>(val items: List<T> = emptyList(), val next: String? = null, val total: Int = 0)
@Serializable private data class RAlbum(
    val id: String? = null, val name: String = "", val images: List<Img> = emptyList(), val artists: List<RArtist> = emptyList(),
    @SerialName("release_date") val releaseDate: String = "", @SerialName("total_tracks") val totalTracks: Int = 0,
    val tracks: Page<RTrack>? = null, val label: String = "",
)
@Serializable private data class RTrack(
    val id: String? = null, val uri: String? = null, val name: String? = null, val type: String? = null,
    @SerialName("duration_ms") val durationMs: Long = 0, val explicit: Boolean = false, @SerialName("is_local") val isLocal: Boolean = false,
    val artists: List<RArtist> = emptyList(), val album: RAlbum? = null,
)
@Serializable private data class Saved(val track: RTrack? = null, val item: RTrack? = null, val album: RAlbum? = null)
@Serializable private data class ROwner(val id: String = "", @SerialName("display_name") val displayName: String? = null)
@Serializable private data class Total(val total: Int = 0)
@Serializable private data class RPlaylist(
    val id: String = "", val name: String = "", val owner: ROwner? = null, val tracks: Total? = null, val items: Total? = null,
    val images: List<Img>? = null, val description: String? = null, val collaborative: Boolean = false,
)
@Serializable private data class RMe(val id: String = "", @SerialName("display_name") val displayName: String? = null, val images: List<Img> = emptyList(), val product: String? = null, val country: String? = null)
@Serializable private data class RSearch(val tracks: Page<RTrack>? = null, val artists: Page<RArtist>? = null, val albums: Page<RAlbum>? = null, val playlists: Page<RPlaylist?>? = null)
@Serializable private data class RFollowing(val artists: Page<RArtist> = Page())
@Serializable private data class RTop(val tracks: List<RTrack> = emptyList())
@Serializable private data class RContext(val type: String = "", val uri: String = "")
@Serializable private data class RPlayed(val track: RTrack? = null, val context: RContext? = null)

/** [seconds] in words: "40 seconds", "about 3 minutes", "about 17 hours". */
internal fun waitText(seconds: Long): String = when {
    seconds < 90 -> "$seconds seconds"
    seconds < 90 * 60 -> "about ${(seconds + 30) / 60} minutes"
    else -> "about ${(seconds + 1800) / 3600} hours"
}

private fun largest(images: List<Img>?): String? = images.orEmpty().maxByOrNull { it.width ?: 640 }?.url?.takeIf { it.isNotEmpty() }

private fun RTrack.toTrack(albumFallback: RAlbum? = null): Track? {
    if (isLocal || (type != null && type != "track")) return null
    val al = album ?: albumFallback
    return Track(
        id = id ?: return null,
        uri = uri ?: return null,
        name = name.orEmpty(),
        artists = artists.map { it.name },
        album = al?.name.orEmpty(),
        durationMs = durationMs,
        explicit = explicit,
        imageUrl = largest(al?.images),
        albumId = al?.id,
        artistIds = artists.mapNotNull { it.id },
    )
}

private fun RAlbum.toAlbum(): Album? = Album(id ?: return null, name, artists.map { it.name }, largest(images), releaseDate.take(4), totalTracks)
private fun RArtist.toArtist(): Artist? = Artist(id ?: return null, name, largest(images), genres)
private fun RPlaylist.toPlaylist(): Playlist = Playlist(
    id, name, owner?.displayName ?: owner?.id.orEmpty(), owner?.id.orEmpty(), largest(images),
    items?.total ?: tracks?.total ?: 0, description.orEmpty().replace(Regex("<[^>]*>"), ""), collaborative,
)

/**
 * Your Spotify library through the Web API, with playlists read through the playback engine
 * (Spotify's own servers, as the desktop does) so other people's playlists load too.
 */
class SpotifySource(
    private val http: OkHttpClient,
    private val token: suspend (refresh: Boolean) -> String,
    private val core: SpotifyCore?,
) : MusicSource {
    private var myPlaylists: List<Playlist> = emptyList()
    private var country = ""

    private suspend inline fun <reified T> get(path: String): T = HazeJson.decodeFromString(call("GET", path))

    /** One Web API request, retried when rate-limited and once with a fresh token on 401. */
    suspend fun call(method: String, path: String, body: String? = null): String = withContext(Dispatchers.IO) {
        val url = if (path.startsWith("http")) path else API + path
        var refreshed = false
        repeat(4) { attempt ->
            val bearer = token(refreshed)
            val builder = Request.Builder().url(url).header("Authorization", "Bearer $bearer")
            when (method) {
                "GET" -> builder.get()
                else -> builder.method(method, (body ?: "").toRequestBody("application/json".toMediaType()))
            }
            http.newCall(builder.build()).execute().use { resp ->
                when {
                    resp.isSuccessful -> return@withContext resp.body.string()
                    resp.code == 401 && !refreshed -> { refreshed = true }
                    resp.code == 429 -> {
                        val wait = resp.header("Retry-After")?.toLongOrNull() ?: 2
                        if (wait > 30 || attempt == 3) {
                            throw SpotifyError(429, "Spotify says too many requests came from your Spotify app. Try again in ${waitText(wait)}.")
                        }
                        delay(wait * 1000)
                    }
                    else -> {
                        val text = resp.body.string()
                        val message = runCatching {
                            HazeJson.parseToJsonElement(text).jsonObject["error"]?.let { e ->
                                (e as? kotlinx.serialization.json.JsonObject)?.get("message")?.toString()?.trim('"')
                            }
                        }.getOrNull()
                        throw SpotifyError(resp.code, "Spotify ${resp.code}: ${message ?: text.take(160)}")
                    }
                }
            }
        }
        throw SpotifyError(401, "Spotify didn't take Haze's sign-in. Sign out and in again.")
    }

    private suspend fun <T> paged(first: String, limit: Int = MAX_LIST, parse: (String) -> Page<T>): List<T> {
        val out = mutableListOf<T>()
        var next: String? = first
        while (next != null && out.size < limit) {
            val page = parse(call("GET", next))
            out += page.items
            next = page.next
        }
        return out
    }

    override suspend fun me(): User {
        val me: RMe = get("/me")
        country = me.country.orEmpty()
        return User(me.id, me.displayName ?: me.id, largest(me.images), me.product == "premium", me.country.orEmpty())
    }

    override suspend fun playlists(): List<Playlist> =
        paged("/me/playlists?limit=50") { HazeJson.decodeFromString<Page<RPlaylist>>(it) }.map { it.toPlaylist() }.also { myPlaylists = it }

    override suspend fun playlistTracks(playlist: Playlist, onFirstPage: (List<Track>) -> Unit): List<Track> = withContext(Dispatchers.IO) {
        val core = core
        var playerProblem: String? = null
        if (core != null) {
            val viaCore = runCatching {
                val uris = core.playlistUris(playlist.id).filter { it.startsWith("spotify:track:") }
                val out = ArrayList<Track>(uris.size)
                // A small first batch so the page shows songs straight away.
                val first = uris.take(30)
                out += core.tracks(first)
                onFirstPage(out.toList())
                for (chunk in uris.drop(30).chunked(100)) out += core.tracks(chunk)
                out
            }
            viaCore.getOrNull()?.let { return@withContext it }
            playerProblem = viaCore.exceptionOrNull()?.message
        }
        val id = playlist.id
        val parse = { text: String -> HazeJson.decodeFromString<Page<Saved>>(text) }
        val items = try {
            try {
                paged("/playlists/$id/items?limit=50", parse = parse)
            } catch (e: SpotifyError) {
                if (e.status != 404) throw e
                paged("/playlists/$id/tracks?limit=50", parse = parse)
            }
        } catch (e: SpotifyError) {
            // Your Spotify app may only read your own playlists, so the player's error is the one that says what went wrong.
            val why = playerProblem ?: throw e
            throw SpotifyError(e.status, "The player couldn't read this playlist ($why), and Spotify only lets your app read your own.")
        }
        items.mapNotNull { (it.track ?: it.item)?.toTrack() }
    }

    override suspend fun liked(): List<Track> =
        paged("/me/tracks?limit=50") { HazeJson.decodeFromString<Page<Saved>>(it) }.mapNotNull { (it.track ?: it.item)?.toTrack() }

    override suspend fun savedAlbums(): List<Album> =
        paged("/me/albums?limit=50", limit = 500) { HazeJson.decodeFromString<Page<Saved>>(it) }.mapNotNull { it.album?.toAlbum() }

    override suspend fun followedArtists(): List<Artist> {
        val out = mutableListOf<Artist>()
        var next: String? = "/me/following?type=artist&limit=50"
        while (next != null && out.size < 500) {
            val page: RFollowing = HazeJson.decodeFromString(call("GET", next))
            out += page.artists.items.mapNotNull { it.toArtist() }
            next = page.artists.next
        }
        return out
    }

    override suspend fun album(id: String): AlbumPage {
        val raw: RAlbum = get("/albums/$id")
        val album = raw.toAlbum() ?: throw SpotifyError(404, "Album not found")
        val first = raw.tracks?.items.orEmpty().mapNotNull { it.toTrack(raw) }
        val rest = raw.tracks?.next?.let { next ->
            paged(next) { HazeJson.decodeFromString<Page<RTrack>>(it) }.mapNotNull { it.toTrack(raw) }
        }.orEmpty()
        return AlbumPage(album, first + rest, raw.label)
    }

    override suspend fun artist(id: String): ArtistPage {
        val raw: RArtist = get("/artists/$id")
        val artist = raw.toArtist() ?: throw SpotifyError(404, "Artist not found")
        val market = country.ifEmpty { "from_token" }
        val top = runCatching { get<RTop>("/artists/$id/top-tracks?market=$market").tracks.mapNotNull { it.toTrack() } }
            .getOrElse { runCatching { searchTracks("artist:\"${artist.name}\"", 10) }.getOrDefault(emptyList()) }
        val albums = runCatching {
            get<Page<RAlbum>>("/artists/$id/albums?include_groups=album,single&limit=20").items.mapNotNull { it.toAlbum() }
        }.getOrDefault(emptyList())
        return ArtistPage(artist, top.take(10), albums.distinctBy { it.name.lowercase() }, raw.followers?.total ?: 0)
    }

    private suspend fun searchTracks(query: String, limit: Int): List<Track> {
        val url = "$API/search".toHttpUrl().newBuilder().addQueryParameter("type", "track")
            .addQueryParameter("limit", limit.coerceIn(1, 10).toString()).addQueryParameter("q", query).build().toString()
        return get<RSearch>(url).tracks?.items.orEmpty().mapNotNull { it.toTrack() }
    }

    override suspend fun search(query: String): SearchResults {
        val url = "$API/search".toHttpUrl().newBuilder().addQueryParameter("type", "track,artist,album,playlist")
            .addQueryParameter("limit", "10").addQueryParameter("q", query).build().toString()
        val raw: RSearch = get(url)
        return SearchResults(
            tracks = raw.tracks?.items.orEmpty().mapNotNull { it.toTrack() },
            artists = raw.artists?.items.orEmpty().mapNotNull { it.toArtist() },
            albums = raw.albums?.items.orEmpty().mapNotNull { it.toAlbum() },
            playlists = raw.playlists?.items.orEmpty().filterNotNull().map { it.toPlaylist() },
        )
    }

    override suspend fun topTracks(): List<Track> =
        get<Page<RTrack>>("/me/top/tracks?time_range=short_term&limit=20").items.mapNotNull { it.toTrack() }

    override suspend fun topArtists(): List<Artist> =
        get<Page<RArtist>>("/me/top/artists?time_range=medium_term&limit=20").items.mapNotNull { it.toArtist() }

    private var played: List<RPlayed>? = null

    private suspend fun playedItems(): List<RPlayed> =
        played ?: get<Page<RPlayed>>("/me/player/recently-played?limit=50").items.also { played = it }

    override suspend fun recentSources(): List<Source> {
        played = null
        val items = playedItems()
        val seen = LinkedHashMap<String, Source>()
        for (item in items) {
            val ctx = item.context ?: continue
            if (ctx.uri in seen) continue
            val parts = ctx.uri.split(':')
            val id = parts.lastOrNull().orEmpty()
            val source: Source? = when (ctx.type) {
                "collection" -> Source.Liked
                "album" -> item.track?.album?.toAlbum()?.let { Source.FromAlbum(it) }
                "playlist" -> (myPlaylists.firstOrNull { it.id == id } ?: runCatching {
                    get<RPlaylist>("/playlists/$id?fields=id,name,images,owner(id,display_name),description").toPlaylist()
                }.getOrNull())?.let { Source.FromPlaylist(it) }
                "artist" -> item.track?.artists?.firstOrNull { it.id == id }?.toArtist()?.let { Source.FromArtist(it) }
                else -> null
            }
            if (source != null) seen[ctx.uri] = source
            if (seen.size >= 8) break
        }
        return seen.values.toList()
    }

    override suspend fun recentTracks(): List<Track> = playedItems().mapNotNull { it.track?.toTrack() }.distinctBy { it.id }

    override suspend fun findTrack(title: String, artist: String): Track? {
        var hits = runCatching { searchTracks("track:$title artist:$artist", 5) }.getOrDefault(emptyList())
        if (hits.isEmpty()) hits = searchTracks("$title $artist", 5)
        val want = artist.lowercase()
        return hits.firstOrNull { t -> t.artists.any { want.contains(it.lowercase()) || it.lowercase().contains(want) } } ?: hits.firstOrNull()
    }

    override suspend fun setLiked(track: Track, liked: Boolean) {
        val method = if (liked) "PUT" else "DELETE"
        try {
            call(method, "/me/tracks?ids=${track.id}")
        } catch (e: SpotifyError) {
            // Newer API versions keep everything you save under one /me/library endpoint.
            if (e.status != 404 && e.status != 410 && e.status != 403) throw e
            call(method, "/me/library?uris=${track.uri}")
        }
    }

    /** Raw JSON for anything not covered above. */
    suspend fun json(path: String): JsonElement = HazeJson.parseToJsonElement(call("GET", path))
}
