package haze.data

import haze.dj.DjBrain
import haze.dj.RawPick
import haze.dj.RawSet
import haze.model.Album
import haze.model.HazeJson
import haze.model.Artist
import haze.model.Playlist
import haze.model.Source
import haze.model.Track
import haze.model.User
import haze.settings.DjConfig
import haze.settings.DjMode
import kotlinx.coroutines.delay

/**
 * A made-up library (every artist and song here is invented), so the screens can be shown and
 * tested without a Spotify account: the previews, the emulator screenshots and demo mode.
 */
object Demo {
    val artists = listOf(
        "Neon Harbor", "Velvet Static", "Luma Park", "Saint Ivory", "Pale Coast", "Midnight Arcade",
        "Juniper Lane", "Kite Theory", "Ocean Hymns", "Glass Lanterns", "Sora Vale", "The Quiet Fires",
    ).mapIndexed { i, name -> Artist("artist$i", name, "demo:artist:$name", listOf(listOf("synthpop", "dream pop", "indie", "electronic", "alt r&b", "chillwave")[i % 6])) }

    private data class AlbumSeed(val name: String, val artist: Int, val year: String, val songs: List<String>)

    private val albumSeeds = listOf(
        AlbumSeed("Afterglow Drive", 0, "2025", listOf("Afterglow Drive", "Satellite Hearts", "Neon Rain", "Run the Coastline", "Lowlight", "Polaroid Summer", "Signal Fire", "Overpass")),
        AlbumSeed("Static Bloom", 1, "2024", listOf("Static Bloom", "Honey & Smoke", "Velvet Hours", "Undertow", "Paper Moons", "Glasshouse")),
        AlbumSeed("Weightless", 2, "2026", listOf("Weightless", "Golden Hour", "Slow Motion City", "Fever Dream", "Northern Lights", "Halo Effect", "Silver Lining")),
        AlbumSeed("Ivory Tapes", 3, "2023", listOf("Midnight Pool", "Echoes in Blue", "Sundays", "Cassette Heart", "Holding Pattern")),
        AlbumSeed("Tidal", 4, "2025", listOf("Tidal", "Salt & Sugar", "Lighthouse", "Drift", "Seaglass", "Marina")),
        AlbumSeed("Insert Coin", 5, "2024", listOf("Insert Coin", "High Score", "Pixel Kiss", "Arcade Lights", "Continue?", "Game Over (Reprise)")),
        AlbumSeed("Wildflower Radio", 6, "2026", listOf("Wildflower Radio", "Porch Light", "Rivers Run Slow", "Bluebird", "County Line")),
        AlbumSeed("Lift", 7, "2025", listOf("Lift", "Paper Planes at Dawn", "Updraft", "Kite String", "Thermals", "Crosswind")),
    )

    private val lengths = listOf(212_000L, 187_000L, 241_000L, 198_000L, 226_000L, 175_000L, 263_000L, 204_000L)

    val albums: List<Album> = albumSeeds.mapIndexed { i, a ->
        Album("album$i", a.name, listOf(artists[a.artist].name), "demo:album:${a.name}", a.year, a.songs.size)
    }

    val tracks: List<Track> = albumSeeds.flatMapIndexed { ai, a ->
        a.songs.mapIndexed { si, song ->
            val featuring = if ((ai + si) % 5 == 3) listOf(artists[(a.artist + 3) % artists.size].name) else emptyList()
            Track(
                id = "t${ai}_$si",
                uri = "spotify:track:demo${ai}_$si",
                name = song,
                artists = listOf(artists[a.artist].name) + featuring,
                album = a.name,
                durationMs = lengths[(ai * 3 + si) % lengths.size],
                explicit = (ai + si) % 7 == 2,
                imageUrl = "demo:album:${a.name}",
                albumId = "album$ai",
                artistIds = listOf(artists[a.artist].id),
            )
        }
    }

    private fun pick(vararg ids: Int) = ids.map { tracks[it % tracks.size] }

    val playlists = listOf(
        Playlist("pl0", "Late Night Drive", "Haz", "haz", "demo:pl:late night", 0, "Neon, rain and empty roads."),
        Playlist("pl1", "Sunday Slow", "Haz", "haz", "demo:pl:sunday slow", 0, "Coffee, sunlight, no plans."),
        Playlist("pl2", "Focus Flow", "Haz", "haz", "demo:pl:focus", 0, "Head down, headphones on."),
        Playlist("pl3", "Golden Hour", "Luma Park", "luma", "demo:pl:golden hour", 0, "Warm songs for the last light of the day."),
        Playlist("pl4", "Gym Mode", "Haz", "haz", "demo:pl:gym", 0, "No skips."),
        Playlist("pl5", "Rainy Window", "Pale Coast", "pale", "demo:pl:rainy", 0, ""),
        Playlist("pl6", "Arcade Nights", "Haz", "haz", "demo:pl:arcade", 0, "Synths and high scores."),
        Playlist("pl7", "Road Trip 2026", "Juniper", "juniper", "demo:pl:road trip", 0, "Windows down.", collaborative = true),
    )

    val playlistTracks: Map<String, List<Track>> = mapOf(
        "pl0" to pick(0, 2, 8, 14, 21, 3, 33, 12, 27, 6, 18, 40),
        "pl1" to pick(9, 22, 30, 35, 17, 4, 26, 13),
        "pl2" to pick(15, 19, 11, 31, 24, 7, 36, 28, 1),
        "pl3" to pick(10, 16, 23, 5, 29, 34),
        "pl4" to pick(25, 27, 0, 32, 20, 37, 2),
        "pl5" to pick(12, 3, 9, 26, 30, 38),
        "pl6" to pick(27, 28, 29, 30, 31, 32, 0, 2),
        "pl7" to pick(36, 37, 38, 39, 40, 1, 10, 16, 22),
    )

    val liked: List<Track> = pick(0, 9, 14, 16, 21, 27, 30, 35, 38, 12, 2, 23)

    val user = User("haz", "Haz", "demo:user:haz", premium = true, country = "GB")

    /** Words for the demo's first song, with times, as LRC (written for the demo). */
    const val LYRICS_LRC = """[00:00.50] ♪
[00:08.40] Headlights drawing silver lines
[00:12.60] Across the edges of the night
[00:16.80] You said the city never sleeps
[00:21.00] But it was dreaming when you smiled
[00:25.40] ♪
[00:29.20] So turn it up, the radio's on fire
[00:33.40] We're chasing every streetlight higher
[00:37.60] Hold on to the afterglow
[00:41.80] Don't let the morning know
[00:46.20] Afterglow, afterglow
[00:50.40] Keep the engine running slow
[00:54.60] Every song we never wrote
[00:58.80] Is playing on the afterglow
[01:03.20] ♪
[01:10.00] Rear-view mirror full of gold
[01:14.20] A neon sign we never told
[01:18.40] We'll find the ending down the coast
[01:22.60] And call it home"""
}

class DemoSource : MusicSource {
    private val likedNow = Demo.liked.toMutableList()

    override suspend fun me() = Demo.user

    override suspend fun playlists() = Demo.playlists.map { it.copy(trackCount = Demo.playlistTracks[it.id]?.size ?: 0) }

    override suspend fun playlistTracks(playlist: Playlist, onFirstPage: (List<Track>) -> Unit): List<Track> =
        Demo.playlistTracks[playlist.id].orEmpty().also(onFirstPage)

    override suspend fun liked() = likedNow.toList()

    override suspend fun savedAlbums() = Demo.albums.take(6)

    override suspend fun followedArtists() = Demo.artists.take(8)

    override suspend fun album(id: String): AlbumPage {
        val album = Demo.albums.first { it.id == id }
        return AlbumPage(album, Demo.tracks.filter { it.albumId == id }, "Haze Demo Records")
    }

    override suspend fun artist(id: String): ArtistPage {
        val artist = Demo.artists.first { it.id == id }
        val top = Demo.tracks.filter { artist.name in it.artists }.take(5)
        val albums = Demo.albums.filter { artist.name in it.artists }
        return ArtistPage(artist, top.ifEmpty { Demo.tracks.take(5) }, albums, followers = 120_000 + artist.name.length * 7_311)
    }

    override suspend fun search(query: String): SearchResults {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return SearchResults()
        fun hit(vararg s: String) = s.any { it.lowercase().contains(q) }
        return SearchResults(
            tracks = Demo.tracks.filter { hit(it.name, it.artistLine, it.album) }.ifEmpty { Demo.tracks.shuffled().take(6) },
            artists = Demo.artists.filter { hit(it.name) }.ifEmpty { Demo.artists.take(3) },
            albums = Demo.albums.filter { hit(it.name, *it.artists.toTypedArray()) },
            playlists = Demo.playlists.filter { hit(it.name, it.description) },
        )
    }

    override suspend fun topTracks() = listOf(0, 16, 9, 27, 21, 38, 14, 2).map { Demo.tracks[it] }

    override suspend fun topArtists() = Demo.artists.take(8)

    override suspend fun recentSources(): List<Source> = listOf(
        Source.Liked,
        Source.FromPlaylist(Demo.playlists[0]),
        Source.FromAlbum(Demo.albums[2]),
        Source.FromPlaylist(Demo.playlists[2]),
        Source.FromAlbum(Demo.albums[0]),
        Source.FromPlaylist(Demo.playlists[6]),
        Source.FromPlaylist(Demo.playlists[3]),
        Source.FromAlbum(Demo.albums[4]),
    )

    override suspend fun recentTracks() = Demo.tracks.take(10)

    override suspend fun findTrack(title: String, artist: String): Track? =
        Demo.tracks.firstOrNull { it.name.equals(title, ignoreCase = true) } ?: Demo.tracks.random()

    override suspend fun setLiked(track: Track, liked: Boolean) {
        if (liked) likedNow.add(0, track) else likedNow.removeAll { it.id == track.id }
    }
}

/** The demo DJ: picks songs from the made-up library and says made-up lines, with no AI service. */
class DemoBrain : DjBrain {
    private val openers = listOf(
        "Evening! I've pulled a set from your late-night favourites. We start somewhere neon and rainy.",
        "Welcome back. Headphones on? Good. I've got a run of songs I think you'll love.",
    )
    private val flavour = listOf(
        "Made for empty roads after midnight.",
        "That synth line still gets me every time.",
        "Turn this one up a little.",
        "A slower one, so you can catch your breath.",
        "The chorus was built for singing in the car.",
        "Something you haven't heard in a while.",
    )

    override suspend fun complete(config: DjConfig, system: String, user: String): String {
        delay(600)
        val talk = config.mode != DjMode.Queue
        val every = config.talkEvery.coerceAtLeast(1)
        val picks = Demo.tracks.shuffled().take(config.batchSize.coerceIn(1, 20))
        val set = RawSet(
            opener = if (talk && "opener" in user) openers.random() else null,
            tracks = picks.mapIndexed { i, t ->
                RawPick(t.name, t.artists.first(), if (talk && i % every == 0) "Here's ${t.name} from ${t.artists.first()}. ${flavour.random()}" else null)
            },
        )
        return HazeJson.encodeToString(RawSet.serializer(), set)
    }
}
