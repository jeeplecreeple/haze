package haze.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import haze.app.Load
import haze.app.LocalApp
import haze.data.SearchResults
import haze.model.Source
import haze.ui.Route
import haze.ui.TrackMenu
import haze.ui.UiState
import haze.ui.components.CardSpacing
import haze.ui.components.Chip
import haze.ui.components.Cover
import haze.ui.components.CoverCard
import haze.ui.components.EmptyState
import haze.ui.components.HText
import haze.ui.components.IconBtn
import haze.ui.components.LocalBottomSpace
import haze.ui.components.LocalInsets
import haze.ui.components.PageGlow
import haze.ui.components.SectionHeader
import haze.ui.components.Tag
import haze.ui.components.TopBar
import haze.ui.components.TrackRow
import haze.ui.components.pressable
import haze.ui.components.rowPress
import haze.ui.icons.HazeIcon
import haze.ui.icons.Lucide
import haze.ui.theme.Haze
import haze.ui.theme.hsl
import kotlinx.coroutines.delay

/** A rounded text field with a search icon and a clear button. */
@Composable
fun SearchField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector = Lucide.Search,
    action: ImeAction = ImeAction.Search,
    onSubmit: () -> Unit = {},
) {
    val c = Haze.colors
    Row(
        modifier.height(50.dp).clip(RoundedCornerShape(25.dp)).background(c.raised).padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HazeIcon(icon, size = 20.dp, tint = c.muted)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) HText(placeholder, Haze.type.body.copy(fontSize = 16.sp), color = c.muted, maxLines = 1)
            BasicTextField(
                value, onChange,
                Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = Haze.type.body.copy(fontSize = 16.sp, color = c.text),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = action),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }, onDone = { onSubmit() }, onSend = { onSubmit() }, onGo = { onSubmit() }),
            )
        }
        if (value.isNotEmpty()) IconBtn(Lucide.X, { onChange("") }, size = 18.dp, box = 38.dp, tint = c.muted, description = "Clear")
        else Spacer(Modifier.width(10.dp))
    }
}

private val genres = listOf(
    "Pop", "Hip-Hop", "Indie", "Electronic", "Chill", "R&B", "Rock", "Focus",
    "Jazz", "Workout", "Party", "Sleep", "Classical", "Latin", "K-Pop", "Throwback",
)

private enum class Filter(val label: String) { All("All"), Songs("Songs"), Artists("Artists"), Albums("Albums"), Playlists("Playlists") }

@Composable
fun SearchScreen(ui: UiState) {
    val app = LocalApp.current
    val c = Haze.colors
    val insets = LocalInsets.current
    val recent by app.recentSearches.collectAsState()
    val player by app.player.state.collectAsState()
    val query = ui.searchQuery
    var filter by rememberSaveable { mutableStateOf(Filter.All) }
    val results by produceState<Load<SearchResults>?>(null, query) {
        if (query.isBlank()) {
            value = null
            return@produceState
        }
        delay(300)
        if (value == null) value = Load.Loading
        value = app.load { app.source.search(query) }
    }
    val list = rememberLazyListState()
    list.followScrollToTop(ui)
    fun remember() = app.rememberSearch(query)

    Box(Modifier.fillMaxSize()) {
        PageGlow(c.accent, Modifier.graphicsLayer { translationY = if (list.firstVisibleItemIndex == 0) -list.firstVisibleItemScrollOffset.toFloat() else -2000f }, height = 320.dp, strength = 0.22f)
        LazyColumn(state = list, contentPadding = PaddingValues(bottom = LocalBottomSpace.current + 24.dp)) {
            item(key = "title") {
                HText("Search", Haze.type.display, Modifier.padding(start = 20.dp, top = insets.top + 30.dp, bottom = 16.dp))
            }
            stickyHeader(key = "field") {
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    SearchField(query, { ui.searchQuery = it }, "Songs, artists, albums, playlists", Modifier.fillMaxWidth(), onSubmit = ::remember)
                }
            }
            val r = results
            if (r == null) {
                if (recent.isNotEmpty()) {
                    item(key = "recentHeader") { SectionHeader("Recent searches", action = "Clear", onAction = { app.forgetSearches() }) }
                    items(recent, key = { "r:$it" }) { q ->
                        Row(Modifier.fillMaxWidth().rowPress { ui.searchQuery = q }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            HazeIcon(Lucide.RotateCcwClock, size = 20.dp, tint = c.muted)
                            Spacer(Modifier.width(16.dp))
                            HText(q, Haze.type.body.copy(fontSize = 16.sp), Modifier.weight(1f), maxLines = 1)
                            HazeIcon(Lucide.ArrowUpRight, size = 18.dp, tint = c.muted)
                        }
                    }
                }
                item(key = "browseHeader") { SectionHeader("Browse") }
                items(genres.chunked(2), key = { "g:" + it.first() }) { pair ->
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        pair.forEach { g -> GenreTile(g, Modifier.weight(1f)) { ui.searchQuery = g } }
                    }
                }
            } else {
                item(key = "chips") {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(Filter.entries) { f -> Chip(f.label, filter == f, { filter = f }) }
                    }
                }
                when (r) {
                    Load.Loading -> items(6) { TrackPlaceholder() }
                    is Load.Failed -> item { EmptyState(Lucide.WifiOff, "Search didn't work", r.message) }
                    is Load.Ready -> {
                        val res = r.value
                        if (res.isEmpty) item { EmptyState(Lucide.Search, "Nothing found", "No songs, artists or playlists match “$query”. Check the spelling, or try fewer words.") }
                        val source = Source.Search(query)
                        if (filter == Filter.All) {
                            val artist = res.artists.firstOrNull()
                            val topTrack = res.tracks.firstOrNull()
                            val artistFirst = artist != null && artist.name.contains(query.trim(), ignoreCase = true)
                            if (artistFirst || topTrack != null) item(key = "top") {
                                SectionHeader("Top result")
                                TopResult(
                                    title = if (artistFirst) artist!!.name else topTrack!!.name,
                                    subtitle = if (artistFirst) "Artist" else "Song · ${topTrack!!.artistLine}",
                                    art = if (artistFirst) artist!!.imageUrl else topTrack!!.imageUrl,
                                    round = artistFirst,
                                ) {
                                    remember()
                                    if (artistFirst) ui.open(Route.ArtistPage(artist!!.id, artist)) else app.player.playList(res.tracks, 0, source)
                                }
                            }
                        }
                        if (filter == Filter.All || filter == Filter.Songs) {
                            val songs = if (filter == Filter.All) res.tracks.take(4) else res.tracks
                            if (songs.isNotEmpty()) {
                                if (filter == Filter.All) item(key = "songsHeader") { SectionHeader("Songs") }
                                items(songs.size, key = { "s:${songs[it].id}:$it" }) { i ->
                                    val t = songs[i]
                                    TrackRow(t, { remember(); app.player.playList(res.tracks, i, source) }, current = t.id == player.track?.id, playing = player.playing, onMore = { ui.menu = TrackMenu(t, source) })
                                }
                            }
                        }
                        if ((filter == Filter.All || filter == Filter.Artists) && res.artists.isNotEmpty()) {
                            if (filter == Filter.All) item(key = "artists") {
                                SectionHeader("Artists")
                                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = CardSpacing) {
                                    items(res.artists, key = { it.id }) { a -> CoverCard(a.name, "Artist", a.imageUrl, { remember(); ui.open(Route.ArtistPage(a.id, a)) }, size = 120.dp, round = true) }
                                }
                            } else items(res.artists, key = { "a:" + it.id }) { a ->
                                haze.ui.components.ListRow(a.name, "Artist", a.imageUrl, { remember(); ui.open(Route.ArtistPage(a.id, a)) }, round = true)
                            }
                        }
                        if ((filter == Filter.All || filter == Filter.Albums) && res.albums.isNotEmpty()) {
                            if (filter == Filter.All) item(key = "albums") {
                                SectionHeader("Albums")
                                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = CardSpacing) {
                                    items(res.albums, key = { it.id }) { a -> CoverCard(a.name, a.artists.joinToString(", "), a.imageUrl, { remember(); ui.open(Route.AlbumPage(a.id, a)) }, size = 140.dp) }
                                }
                            } else items(res.albums, key = { "al:" + it.id }) { a ->
                                haze.ui.components.ListRow(a.name, "Album · " + a.artists.joinToString(", "), a.imageUrl, { remember(); ui.open(Route.AlbumPage(a.id, a)) })
                            }
                        }
                        if ((filter == Filter.All || filter == Filter.Playlists) && res.playlists.isNotEmpty()) {
                            if (filter == Filter.All) item(key = "playlists") {
                                SectionHeader("Playlists")
                                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = CardSpacing) {
                                    items(res.playlists, key = { it.id }) { p -> CoverCard(p.name, p.owner, p.imageUrl, { remember(); ui.open(Route.PlaylistPage(p)) }, size = 140.dp) }
                                }
                            } else items(res.playlists, key = { "p:" + it.id }) { p ->
                                haze.ui.components.ListRow(p.name, "Playlist · " + p.owner, p.imageUrl, { remember(); ui.open(Route.PlaylistPage(p)) })
                            }
                        }
                    }
                }
            }
        }
        TopBar("Search", list.scrolledPast(90))
    }
}

@Composable
private fun TopResult(title: String, subtitle: String, art: String?, round: Boolean, onClick: () -> Unit) {
    val c = Haze.colors
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(Haze.shapes.large))
            .background(c.surface)
            .pressable(scale = 0.98f, onClick = onClick)
            .padding(18.dp),
    ) {
        Cover(art, Modifier.size(96.dp), if (round) CircleShape else RoundedCornerShape(Haze.shapes.cover), hint = 96.dp, icon = if (round) Lucide.User else Lucide.Music)
        Spacer(Modifier.height(16.dp))
        HText(title, Haze.type.headline, maxLines = 2)
        Spacer(Modifier.height(6.dp))
        Tag(subtitle, color = c.text)
    }
}

/** A coloured tile for a genre or mood, with a record peeking out of the corner. */
@Composable
private fun GenreTile(name: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val hue = (name.hashCode() and 0x7fffffff) % 360
    val from = hsl(hue.toFloat(), 0.62f, 0.46f)
    val to = hsl(hue + 38f, 0.72f, 0.36f)
    Box(
        modifier
            .height(96.dp)
            .clip(RoundedCornerShape(Haze.shapes.medium))
            .drawBehind { drawRect(Brush.linearGradient(listOf(from, to), Offset.Zero, Offset(size.width, size.height))) }
            .pressable(scale = 0.96f, onClick = onClick),
    ) {
        HText(name, Haze.type.title.copy(fontSize = 18.sp), Modifier.padding(14.dp), color = Color.White, maxLines = 2)
        Canvas(Modifier.size(74.dp).align(Alignment.BottomEnd).offset(x = 18.dp, y = 16.dp).graphicsLayer { rotationZ = 24f }) {
            val r = size.minDimension / 2f
            drawCircle(Color(0xFF101014), r)
            for (i in 1..4) drawCircle(Color.White.copy(alpha = 0.07f), r * (0.45f + i * 0.12f), style = Stroke(1.dp.toPx()))
            drawCircle(Brush.linearGradient(listOf(to, from)), r * 0.34f)
            drawCircle(Color(0xFF101014), r * 0.06f)
        }
    }
}
