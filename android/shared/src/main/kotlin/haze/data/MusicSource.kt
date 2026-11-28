package haze.data

import androidx.compose.runtime.Immutable
import haze.model.Album
import haze.model.Artist
import haze.model.Playlist
import haze.model.Source
import haze.model.Track
import haze.model.User

@Immutable
data class SearchResults(
    val tracks: List<Track> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
) {
    val isEmpty: Boolean get() = tracks.isEmpty() && artists.isEmpty() && albums.isEmpty() && playlists.isEmpty()
}

@Immutable
data class AlbumPage(val album: Album, val tracks: List<Track>, val label: String = "")

@Immutable
data class ArtistPage(
    val artist: Artist,
    val topTracks: List<Track>,
    val albums: List<Album>,
    val followers: Int = 0,
)

/** Where the music and your library come from: Spotify, or the demo library. */
interface MusicSource {
    suspend fun me(): User
    suspend fun playlists(): List<Playlist>

    /** A playlist's songs; [onFirstPage] gets the first few as soon as they're in, so the page fills quickly. */
    suspend fun playlistTracks(playlist: Playlist, onFirstPage: (List<Track>) -> Unit = {}): List<Track>
    suspend fun liked(): List<Track>
    suspend fun savedAlbums(): List<Album>
    suspend fun followedArtists(): List<Artist>
    suspend fun album(id: String): AlbumPage
    suspend fun artist(id: String): ArtistPage
    suspend fun search(query: String): SearchResults
    suspend fun topTracks(): List<Track>
    suspend fun topArtists(): List<Artist>

    /** Lists you played lately, newest first ("Jump back in"). */
    suspend fun recentSources(): List<Source>
    suspend fun recentTracks(): List<Track>

    /** The best match for a song the DJ named. */
    suspend fun findTrack(title: String, artist: String): Track?
    suspend fun setLiked(track: Track, liked: Boolean)
}
