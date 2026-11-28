package haze.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One JSON setup for everything: lenient about what servers add or leave out. */
val HazeJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    encodeDefaults = true
    isLenient = true
}

/** A song. The field names match the playback engine's JSON (android/core/src/lists.rs). */
@Serializable
data class Track(
    val id: String,
    val uri: String,
    val name: String,
    val artists: List<String> = emptyList(),
    val album: String = "",
    @SerialName("duration_ms") val durationMs: Long = 0,
    val explicit: Boolean = false,
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("album_id") val albumId: String? = null,
    @SerialName("artist_ids") val artistIds: List<String> = emptyList(),
) {
    val artistLine: String get() = artists.joinToString(", ")
}

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val owner: String = "",
    @SerialName("owner_id") val ownerId: String = "",
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("track_count") val trackCount: Int = 0,
    val description: String = "",
    val collaborative: Boolean = false,
)

@Serializable
data class Album(
    val id: String,
    val name: String,
    val artists: List<String> = emptyList(),
    @SerialName("image_url") val imageUrl: String? = null,
    val year: String = "",
    @SerialName("track_count") val trackCount: Int = 0,
)

@Serializable
data class Artist(
    val id: String,
    val name: String,
    @SerialName("image_url") val imageUrl: String? = null,
    val genres: List<String> = emptyList(),
)

@Serializable
data class User(
    val id: String,
    val name: String,
    @SerialName("image_url") val imageUrl: String? = null,
    val premium: Boolean = true,
    val country: String = "",
)

/** Something a list of songs can come from, so the player can say where it's playing from. */
@Serializable
sealed interface Source {
    val title: String

    @Serializable @SerialName("playlist")
    data class FromPlaylist(val playlist: Playlist) : Source {
        override val title: String get() = playlist.name
    }

    @Serializable @SerialName("album")
    data class FromAlbum(val album: Album) : Source {
        override val title: String get() = album.name
    }

    @Serializable @SerialName("artist")
    data class FromArtist(val artist: Artist) : Source {
        override val title: String get() = artist.name
    }

    @Serializable @SerialName("liked")
    data object Liked : Source {
        override val title: String get() = "Liked Songs"
    }

    @Serializable @SerialName("search")
    data class Search(val query: String) : Source {
        override val title: String get() = "“$query”"
    }

    @Serializable @SerialName("dj")
    data class Dj(val name: String) : Source {
        override val title: String get() = name
    }

    @Serializable @SerialName("other")
    data class Other(override val title: String) : Source
}

fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}" else "$m:${s.toString().padStart(2, '0')}"
}

/** "1 hr 12 min" or "38 min" for a whole list. */
fun formatLength(ms: Long): String {
    val minutes = (ms / 60_000).toInt()
    return if (minutes >= 60) "${minutes / 60} hr ${minutes % 60} min" else "$minutes min"
}
