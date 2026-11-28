package haze.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import haze.app.Load
import haze.app.LocalApp
import haze.app.Session
import haze.model.Album
import haze.model.Artist
import haze.model.Playlist
import haze.settings.LibrarySort
import haze.settings.LibraryView
import haze.ui.Route
import haze.ui.Tab
import haze.ui.UiState
import haze.ui.components.Avatar
import haze.ui.components.Chip
import haze.ui.components.CoverCard
import haze.ui.components.DJ_ART
import haze.ui.components.EmptyState
import haze.ui.components.HText
import haze.ui.components.IconBtn
import haze.ui.components.LIKED_ART
import haze.ui.components.ListRow
import haze.ui.components.LocalBottomSpace
import haze.ui.components.LocalInsets
import haze.ui.components.PageGlow
import haze.ui.components.TopBar
import haze.ui.components.pressable
import haze.ui.icons.Lucide
import haze.ui.theme.Haze

/** One thing in your library, whatever kind it is. */
@Immutable
private sealed interface Entry {
    val key: String
    val name: String

    data class OfPlaylist(val playlist: Playlist) : Entry {
        override val key get() = "p:" + playlist.id
        override val name get() = playlist.name
    }

    data class OfAlbum(val album: Album) : Entry {
        override val key get() = "a:" + album.id
        override val name get() = album.name
    }

    data class OfArtist(val artist: Artist) : Entry {
        override val key get() = "r:" + artist.id
        override val name get() = artist.name
    }
}

private enum class Kind(val label: String) { Playlists("Playlists"), Albums("Albums"), Artists("Artists") }

@Composable
fun LibraryScreen(ui: UiState) {
    val app = LocalApp.current
    val c = Haze.colors
    val insets = LocalInsets.current
    val library by app.library.collectAsState()
    val settings by app.settings.collectAsState()
    val session by app.session.collectAsState()
    val user = (session as? Session.Ready)?.user
    val prefs = settings.library
    var kind by rememberSaveable { mutableStateOf<Kind?>(null) }
    val list = rememberLazyListState()
    list.followScrollToTop(ui)

    val entries = buildList {
        if (kind == null || kind == Kind.Playlists) library.playlists.valueOrNull?.forEach { add(Entry.OfPlaylist(it)) }
        if (kind == null || kind == Kind.Albums) library.albums.valueOrNull?.forEach { add(Entry.OfAlbum(it)) }
        if (kind == null || kind == Kind.Artists) library.artists.valueOrNull?.forEach { add(Entry.OfArtist(it)) }
    }.let { all ->
        when (prefs.sort) {
            LibrarySort.Recent -> all
            LibrarySort.Name -> all.sortedBy { it.name.lowercase() }
            LibrarySort.Owner -> all.sortedBy {
                when (it) {
                    is Entry.OfPlaylist -> it.playlist.owner.lowercase()
                    is Entry.OfAlbum -> it.album.artists.firstOrNull().orEmpty().lowercase()
                    is Entry.OfArtist -> it.artist.name.lowercase()
                }
            }
        }
    }
    val likedCount = library.liked.valueOrNull?.size
    val loading = library.playlists is Load.Loading

    fun open(e: Entry) = when (e) {
        is Entry.OfPlaylist -> ui.open(Route.PlaylistPage(e.playlist))
        is Entry.OfAlbum -> ui.open(Route.AlbumPage(e.album.id, e.album))
        is Entry.OfArtist -> ui.open(Route.ArtistPage(e.artist.id, e.artist))
    }

    fun subtitle(e: Entry): String = when (e) {
        is Entry.OfPlaylist -> listOfNotNull("Playlist", e.playlist.owner.takeIf { prefs.showOwner && it.isNotEmpty() }, e.playlist.trackCount.takeIf { it > 0 }?.let { "$it songs" }).joinToString(" · ")
        is Entry.OfAlbum -> "Album · " + e.album.artists.joinToString(", ")
        is Entry.OfArtist -> "Artist"
    }

    Box(Modifier.fillMaxSize()) {
        PageGlow(c.accent, Modifier.graphicsLayer { translationY = if (list.firstVisibleItemIndex == 0) -list.firstVisibleItemScrollOffset.toFloat() else -2000f }, height = 300.dp, strength = 0.2f)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val cardSize = (maxWidth - 16.dp * 2 - 14.dp) / 2
            LazyColumn(state = list, contentPadding = PaddingValues(bottom = LocalBottomSpace.current + 24.dp)) {
                item(key = "header") {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = insets.top + 26.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(user?.imageUrl, Modifier.size(38.dp).pressable { ui.open(Route.SettingsPage()) }, hint = 38.dp)
                        Spacer(Modifier.width(12.dp))
                        HText("Your Library", Haze.type.headline, Modifier.weight(1f), maxLines = 1)
                        IconBtn(Lucide.Search, { ui.select(Tab.Search) }, size = 22.dp, description = "Search")
                        IconBtn(
                            if (prefs.view == LibraryView.Grid) Lucide.List else Lucide.LayoutGrid,
                            { app.updateSettings { it.copy(library = it.library.copy(view = if (it.library.view == LibraryView.Grid) LibraryView.List else LibraryView.Grid)) } },
                            size = 22.dp, description = "Grid or list",
                        )
                    }
                }
                item(key = "chips") {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(Kind.entries) { k -> Chip(k.label, kind == k, { kind = if (kind == k) null else k }) }
                    }
                }
                item(key = "sort") {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 14.dp, bottom = 4.dp)
                            .pressable(scale = 0.98f) {
                                val next = LibrarySort.entries[(prefs.sort.ordinal + 1) % LibrarySort.entries.size]
                                app.updateSettings { it.copy(library = it.library.copy(sort = next)) }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        haze.ui.icons.HazeIcon(Lucide.ArrowDownUp, size = 16.dp, tint = c.text.copy(alpha = 0.8f))
                        Spacer(Modifier.width(8.dp))
                        HText(prefs.sort.label, Haze.type.label, color = c.text.copy(alpha = 0.85f))
                    }
                }
                if (kind == null || kind == Kind.Playlists) {
                    item(key = "liked") {
                        ListRow("Liked Songs", "Playlist · " + (likedCount?.let { "$it songs" } ?: "…"), LIKED_ART, { ui.open(Route.LikedPage) }, pinned = true)
                    }
                    item(key = "dj") {
                        ListRow(settings.dj.name, "Your AI DJ", DJ_ART, { ui.select(Tab.Dj) }, pinned = true)
                    }
                }
                if (loading && entries.isEmpty()) items(6) { TrackPlaceholder() }
                (library.playlists as? Load.Failed)?.let { failed ->
                    item(key = "failed") {
                        EmptyState(Lucide.WifiOff, "Couldn't load your library", failed.message, action = "Try again", onAction = { app.refreshLibrary() })
                    }
                }
                if (prefs.view == LibraryView.List) {
                    items(entries, key = { it.key }) { e ->
                        val art = when (e) {
                            is Entry.OfPlaylist -> e.playlist.imageUrl
                            is Entry.OfAlbum -> e.album.imageUrl
                            is Entry.OfArtist -> e.artist.imageUrl
                        }
                        ListRow(e.name, subtitle(e), art, { open(e) }, round = e is Entry.OfArtist)
                    }
                } else {
                    items(entries.chunked(2), key = { it.first().key }) { pair ->
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            pair.forEach { e ->
                                val art = when (e) {
                                    is Entry.OfPlaylist -> e.playlist.imageUrl
                                    is Entry.OfAlbum -> e.album.imageUrl
                                    is Entry.OfArtist -> e.artist.imageUrl
                                }
                                CoverCard(e.name, subtitle(e), art, { open(e) }, size = cardSize, round = e is Entry.OfArtist)
                            }
                        }
                    }
                }
            }
        }
        TopBar("Your Library", list.scrolledPast(80))
    }
}
