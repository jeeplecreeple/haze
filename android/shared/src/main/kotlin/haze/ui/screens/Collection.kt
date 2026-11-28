package haze.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import haze.app.Load
import haze.app.LocalApp
import haze.data.AlbumPage
import haze.data.ArtistPage
import haze.model.Album
import haze.model.Artist
import haze.model.Playlist
import haze.model.Source
import haze.model.Track
import haze.model.formatLength
import haze.ui.LocalPlatform
import haze.ui.Route
import haze.ui.Tab
import haze.ui.TrackMenu
import haze.ui.UiState
import haze.ui.components.ButtonKind
import haze.ui.components.CardSpacing
import haze.ui.components.Cover
import haze.ui.components.CoverCard
import haze.ui.components.EmptyState
import haze.ui.components.HText
import haze.ui.components.LIKED_ART
import haze.ui.components.LocalBottomSpace
import haze.ui.components.LocalInsets
import haze.ui.components.PageGlow
import haze.ui.components.PillButton
import haze.ui.components.SectionHeader
import haze.ui.components.Tag
import haze.ui.components.TopBar
import haze.ui.components.TrackRow
import haze.ui.components.pressable
import haze.ui.components.softGlow
import haze.ui.icons.Lucide
import haze.ui.icons.Solid
import haze.ui.theme.Haze
import haze.ui.theme.readableAccent

/** The colour of a picture, made readable on this theme; the accent until it's known. */
@Composable
fun rememberArtColor(url: String?): Color {
    val platform = LocalPlatform.current
    val c = Haze.colors
    val found by produceState<Color?>(null, url) { value = url?.let { runCatching { platform.accentOf(it) }.getOrNull() } }
    return found?.let { readableAccent(it, c.background) } ?: c.accent
}

@Composable
fun PlaylistScreen(ui: UiState, playlist: Playlist) {
    val app = LocalApp.current
    val tracks by produceState<Load<List<Track>>>(Load.Loading, playlist.id) {
        value = app.load { app.source.playlistTracks(playlist) { first -> value = Load.Ready(first) } }
    }
    val count = tracks.valueOrNull?.size ?: playlist.trackCount
    CollectionPage(
        ui, playlist.name, playlist.imageUrl, Source.FromPlaylist(playlist), tracks,
        kind = "Playlist", byline = playlist.owner.ifEmpty { null }, about = playlist.description.ifEmpty { null },
        countHint = count, numbered = false,
    )
}

@Composable
fun LikedScreen(ui: UiState) {
    val app = LocalApp.current
    val library by app.library.collectAsState()
    CollectionPage(ui, "Liked Songs", LIKED_ART, Source.Liked, library.liked, kind = "Playlist", byline = "You", about = null, countHint = 0, numbered = false)
}

@Composable
fun AlbumScreen(ui: UiState, id: String, album: Album?) {
    val app = LocalApp.current
    val page by produceState<Load<AlbumPage>>(Load.Loading, id) { value = app.load { app.source.album(id) } }
    val loaded = page.valueOrNull
    val a = loaded?.album ?: album
    val tracks: Load<List<Track>> = when (val p = page) {
        is Load.Ready -> Load.Ready(p.value.tracks)
        is Load.Failed -> p
        Load.Loading -> Load.Loading
    }
    CollectionPage(
        ui, a?.name ?: "", a?.imageUrl, a?.let { Source.FromAlbum(it) }, tracks,
        kind = if ((a?.trackCount ?: 0) in 1..3) "Single" else "Album", byline = a?.artists?.joinToString(", "),
        about = listOfNotNull(a?.year?.ifEmpty { null }, loaded?.label?.ifEmpty { null }).joinToString(" · ").ifEmpty { null },
        countHint = a?.trackCount ?: 0, numbered = true,
        onByline = { loaded?.tracks?.firstOrNull()?.artistIds?.firstOrNull()?.let { ui.open(Route.ArtistPage(it)) } },
    )
}

/** A playlist, album or Liked Songs: a big cover with its colour glowing behind, then the songs. */
@Composable
private fun CollectionPage(
    ui: UiState,
    title: String,
    art: String?,
    source: Source?,
    tracks: Load<List<Track>>,
    kind: String,
    byline: String?,
    about: String?,
    countHint: Int,
    numbered: Boolean,
    onByline: (() -> Unit)? = null,
) {
    val app = LocalApp.current
    val player by app.player.state.collectAsState()
    val c = Haze.colors
    val insets = LocalInsets.current
    val color = rememberArtColor(art)
    val list = rememberLazyListState()
    val songs = tracks.valueOrNull.orEmpty()
    Box(Modifier.fillMaxSize()) {
        PageGlow(color, Modifier.graphicsLayer { translationY = if (list.firstVisibleItemIndex == 0) -list.firstVisibleItemScrollOffset.toFloat() else -2000f }, height = 560.dp, strength = 0.42f)
        LazyColumn(state = list, contentPadding = PaddingValues(bottom = LocalBottomSpace.current + 24.dp)) {
            item(key = "hero") {
                Column(Modifier.fillMaxWidth().padding(top = insets.top + 52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(300.dp).drawBehind { drawRect(softGlow(color, 0.55f, center, size.minDimension / 2f)) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Cover(art, Modifier.size(232.dp), RoundedCornerShape(Haze.shapes.cover + 4.dp), hint = 232.dp)
                    }
                    HText(
                        title, Haze.type.headline.copy(fontSize = 28.sp, lineHeight = 33.sp), Modifier.padding(horizontal = 28.dp),
                        maxLines = 2, align = TextAlign.Center,
                    )
                    if (byline != null) {
                        Spacer(Modifier.height(6.dp))
                        HText(
                            byline, Haze.type.subtitle.copy(fontSize = 16.sp), Modifier.padding(horizontal = 28.dp).then(if (onByline != null) Modifier.pressable(scale = 0.97f, onClick = onByline) else Modifier),
                            color = color, maxLines = 1,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    val count = if (songs.isNotEmpty()) songs.size else countHint
                    val meta = listOfNotNull(
                        kind,
                        if (count > 0) "$count songs" else null,
                        if (songs.isNotEmpty()) formatLength(songs.sumOf { it.durationMs }) else null,
                    ).joinToString(" · ")
                    HText(meta, Haze.type.bodySmall, color = c.muted, maxLines = 1)
                    if (about != null) {
                        Spacer(Modifier.height(10.dp))
                        HText(about, Haze.type.bodySmall, Modifier.padding(horizontal = 36.dp), color = c.muted, maxLines = 3, align = TextAlign.Center)
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PillButton("Play", { if (songs.isNotEmpty()) app.player.playList(songs, 0, source, shuffle = false) }, Modifier.weight(1f), icon = Solid.Play, color = color, enabled = songs.isNotEmpty())
                        PillButton("Shuffle", { if (songs.isNotEmpty()) app.player.shuffleList(songs, source) }, Modifier.weight(1f), icon = Lucide.Shuffle, kind = ButtonKind.Tonal, enabled = songs.isNotEmpty())
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }
            when (tracks) {
                Load.Loading -> if (songs.isEmpty()) items(8) { TrackPlaceholder() }
                is Load.Failed -> item { EmptyState(Lucide.WifiOff, "Couldn't load the songs", tracks.message) }
                is Load.Ready -> if (songs.isEmpty()) item {
                    EmptyState(Lucide.Music, "Nothing here yet", if (source == Source.Liked) "Tap the heart on any song to save it here." else "This list has no songs.")
                }
            }
            trackItems(songs, source, ui, numbered, player.track?.id, player.playing)
        }
        TopBar(title, list.scrolledPast(520), onBack = { ui.back() })
    }
}

fun LazyListScope.trackItems(tracks: List<Track>, source: Source?, ui: UiState, numbered: Boolean, currentId: String?, playing: Boolean) {
    itemsIndexed(tracks, key = { i, t -> "$i-${t.id}" }) { i, t ->
        val app = LocalApp.current
        TrackRow(
            t, { app.player.playList(tracks, i, source) },
            index = if (numbered) i + 1 else null, showCover = !numbered,
            current = t.id == currentId, playing = playing,
            onMore = { ui.menu = TrackMenu(t, source) },
        )
    }
}

@Composable
fun TrackPlaceholder() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Placeholder(Modifier.size(50.dp), RoundedCornerShape(Haze.shapes.small))
        Spacer(Modifier.width(14.dp))
        Column {
            Placeholder(Modifier.width(170.dp).height(13.dp), CircleShape)
            Spacer(Modifier.height(8.dp))
            Placeholder(Modifier.width(110.dp).height(11.dp), CircleShape)
        }
    }
}

@Composable
fun ArtistScreen(ui: UiState, id: String, artist: Artist?) {
    val app = LocalApp.current
    val player by app.player.state.collectAsState()
    val c = Haze.colors
    val insets = LocalInsets.current
    val page by produceState<Load<ArtistPage>>(Load.Loading, id) { value = app.load { app.source.artist(id) } }
    val loaded = page.valueOrNull
    val a = loaded?.artist ?: artist
    val color = rememberArtColor(a?.imageUrl)
    val list = rememberLazyListState()
    val source = a?.let { Source.FromArtist(it) }
    val top = loaded?.topTracks.orEmpty()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = list, contentPadding = PaddingValues(bottom = LocalBottomSpace.current + 24.dp)) {
            item(key = "hero") {
                Box(Modifier.fillMaxWidth().height(400.dp)) {
                    val painter = LocalPlatform.current.image(a?.imageUrl, 640)
                    Box(
                        Modifier.matchParentSize().graphicsLayer {
                            // A little parallax as the page scrolls.
                            translationY = if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset * 0.45f else 0f
                        },
                    ) {
                        if (painter != null) {
                            androidx.compose.foundation.Image(painter, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                        } else {
                            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(color, c.background))))
                        }
                    }
                    Box(
                        Modifier.matchParentSize().background(
                            Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.25f), 0.45f to Color.Transparent, 0.78f to c.background.copy(alpha = 0.75f), 1f to c.background),
                        ),
                    )
                    Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp, vertical = 8.dp)) {
                        if (loaded != null && loaded.followers > 0) {
                            HText(followers(loaded.followers), Haze.type.label, color = c.text.copy(alpha = 0.85f))
                            Spacer(Modifier.height(2.dp))
                        }
                        HText(a?.name ?: "", Haze.type.display.copy(fontSize = 46.sp, lineHeight = 50.sp), maxLines = 2)
                    }
                }
            }
            item(key = "actions") {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    if (!a?.genres.isNullOrEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(a!!.genres.take(4)) { Tag(it, color = color) }
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PillButton("Play", { if (top.isNotEmpty()) app.player.playList(top, 0, source, shuffle = false) }, Modifier.weight(1f), icon = Solid.Play, color = color, enabled = top.isNotEmpty())
                        PillButton("Ask the DJ", {
                            a?.let { app.dj.start("Music like ${it.name}") }
                            ui.select(Tab.Dj)
                        }, Modifier.weight(1f), icon = Lucide.Sparkles, kind = ButtonKind.Tonal)
                    }
                }
            }
            if (page is Load.Failed) item { EmptyState(Lucide.WifiOff, "Couldn't load this artist", (page as Load.Failed).message) }
            if (top.isNotEmpty()) {
                item { SectionHeader("Popular") }
                trackItems(top, source, ui, numbered = false, currentId = player.track?.id, playing = player.playing)
            } else if (page is Load.Loading) items(5) { TrackPlaceholder() }
            val albums = loaded?.albums.orEmpty()
            if (albums.isNotEmpty()) item {
                SectionHeader("Albums and singles")
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = CardSpacing) {
                    items(albums, key = { it.id }) { al ->
                        CoverCard(al.name, al.year, al.imageUrl, { ui.open(Route.AlbumPage(al.id, al)) }, size = 148.dp)
                    }
                }
            }
        }
        TopBar(a?.name ?: "", list.scrolledPast(600), onBack = { ui.back() }, overImage = true)
    }
}

private fun followers(n: Int): String = when {
    n >= 1_000_000 -> "%.1fM followers".format(n / 1_000_000.0).replace(".0M", "M")
    n >= 10_000 -> "${n / 1000}K followers"
    else -> "$n followers"
}
