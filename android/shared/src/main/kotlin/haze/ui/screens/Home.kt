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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import haze.app.AppModel
import haze.app.Download
import haze.app.Load
import haze.app.LocalApp
import haze.app.Session
import haze.app.UpdateCheck
import haze.model.Source
import haze.settings.HomeSection
import haze.ui.LocalPlatform
import haze.ui.Platform
import haze.ui.Route
import haze.ui.SettingsSection
import haze.ui.Tab
import haze.ui.UiState
import haze.ui.components.Avatar
import haze.ui.components.CardSpacing
import haze.ui.components.CoverCard
import haze.ui.components.HText
import haze.ui.components.IconBtn
import haze.ui.components.LocalBottomSpace
import haze.ui.components.LocalInsets
import haze.ui.components.PageGlow
import haze.ui.components.PillButton
import haze.ui.components.SectionHeader
import haze.ui.components.ShortcutTile
import haze.ui.components.TopBar
import haze.ui.components.art
import haze.ui.components.pressable
import haze.ui.icons.HazeIcon
import haze.ui.icons.Lucide
import haze.ui.icons.Solid
import haze.ui.theme.Haze
import haze.ui.theme.hsl
import haze.ui.theme.toHsl
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** Opens the page for something songs come from. */
fun UiState.openSource(source: Source) {
    when (source) {
        is Source.FromPlaylist -> open(Route.PlaylistPage(source.playlist))
        is Source.FromAlbum -> open(Route.AlbumPage(source.album.id, source.album))
        is Source.FromArtist -> open(Route.ArtistPage(source.artist.id, source.artist))
        Source.Liked -> open(Route.LikedPage)
        is Source.Dj -> select(Tab.Dj)
        else -> {}
    }
}

/** Whether a list has scrolled far enough for the top bar to turn solid. */
@Composable
fun LazyListState.scrolledPast(px: Int = 140): Boolean {
    val past by remember(this) { derivedStateOf { firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > px } }
    return past
}

/** Scrolls back to the top when the tab is tapped again. */
@Composable
fun LazyListState.followScrollToTop(ui: UiState) {
    val bump = ui.scrollToTop
    LaunchedEffect(bump) { if (bump > 0) animateScrollToItem(0) }
}

private fun greeting(): String = when (LocalTime.now().hour) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    in 18..22 -> "Good evening"
    else -> "Up late"
}

@Composable
fun HomeScreen(ui: UiState) {
    val app = LocalApp.current
    val c = Haze.colors
    val insets = LocalInsets.current
    val home by app.home.collectAsState()
    val library by app.library.collectAsState()
    val settings by app.settings.collectAsState()
    val session by app.session.collectAsState()
    val player by app.player.state.collectAsState()
    val update by app.update.collectAsState()
    val user = (session as? Session.Ready)?.user
    val list = rememberLazyListState()
    list.followScrollToTop(ui)

    Box(Modifier.fillMaxSize()) {
        PageGlow(c.accent, Modifier.graphicsLayer { translationY = if (list.firstVisibleItemIndex == 0) -list.firstVisibleItemScrollOffset.toFloat() else -2000f })
        LazyColumn(state = list, contentPadding = PaddingValues(bottom = LocalBottomSpace.current + 28.dp)) {
            item(key = "header") {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = insets.top + 30.dp, bottom = 18.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column(Modifier.weight(1f)) {
                        val today = LocalDate.now()
                        HText(
                            today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()).uppercase() + " · " +
                                today.dayOfMonth + " " + today.month.getDisplayName(TextStyle.FULL, Locale.getDefault()).uppercase(),
                            Haze.type.label.copy(fontSize = 12.sp, letterSpacing = 1.2.sp), color = c.accent, maxLines = 1,
                        )
                        Spacer(Modifier.height(6.dp))
                        HText(if (settings.home.greeting) greeting() + (user?.name?.let { ",\n$it" } ?: "") else "Home", Haze.type.display, maxLines = 3)
                    }
                    Avatar(user?.imageUrl, Modifier.size(44.dp).pressable { ui.open(Route.SettingsPage()) }, hint = 44.dp)
                }
            }
            (update as? UpdateCheck.Available)?.takeIf { it.version != settings.skippedUpdate }?.let { found ->
                item(key = "update") {
                    UpdateBanner(
                        found, onLater = { app.updateSettings { it.copy(skippedUpdate = found.version) } },
                        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 18.dp),
                    )
                }
            }
            for (section in settings.home.sections) {
                when (section) {
                    HomeSection.Shortcuts -> item(key = "shortcuts") {
                        val recent = home.recent.valueOrNull.orEmpty()
                        val tiles = (listOf<Source>(Source.Liked) + recent.filter { it != Source.Liked }).take(8)
                        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (home.recent is Load.Loading) {
                                repeat(3) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        repeat(2) { Box(Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(Haze.shapes.medium)).background(c.surface)) }
                                    }
                                }
                            }
                            tiles.chunked(2).forEach { pair ->
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    pair.forEach { source ->
                                        ShortcutTile(
                                            source.title, source.art(), { ui.openSource(source) }, Modifier.weight(1f),
                                            playing = player.playing && player.source == source, round = source is Source.FromArtist,
                                        )
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    HomeSection.Dj -> item(key = "dj") { DjHeroCard(ui, Modifier.padding(start = 16.dp, end = 16.dp, top = 26.dp)) }
                    HomeSection.TopTracks -> {
                        val tracks = home.topTracks.valueOrNull.orEmpty()
                        if (tracks.isNotEmpty()) item(key = "top") {
                            SectionHeader("On repeat")
                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = CardSpacing) {
                                items(tracks.size, key = { tracks[it].id }) { i ->
                                    val t = tracks[i]
                                    CoverCard(t.name, t.artistLine, t.imageUrl, { app.player.playList(tracks, i, Source.Other("On repeat")) }, size = 150.dp)
                                }
                            }
                        }
                    }
                    HomeSection.Playlists -> {
                        val playlists = library.playlists.valueOrNull.orEmpty()
                        if (playlists.isNotEmpty()) item(key = "playlists") {
                            SectionHeader("Your playlists", action = "Show all", onAction = { ui.select(Tab.Library) })
                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = CardSpacing) {
                                items(playlists, key = { it.id }) { p ->
                                    CoverCard(p.name, if (p.trackCount > 0) "${p.trackCount} songs" else p.owner, p.imageUrl, { ui.open(Route.PlaylistPage(p)) }, size = 150.dp)
                                }
                            }
                        }
                    }
                    HomeSection.TopArtists -> {
                        val artists = home.topArtists.valueOrNull.orEmpty()
                        if (artists.isNotEmpty()) item(key = "artists") {
                            SectionHeader("Your artists")
                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = CardSpacing) {
                                items(artists, key = { it.id }) { a ->
                                    CoverCard(a.name, "Artist", a.imageUrl, { ui.open(Route.ArtistPage(a.id, a)) }, size = 128.dp, round = true)
                                }
                            }
                        }
                    }
                }
            }
        }
        TopBar("Home", list.scrolledPast(220)) {
            Avatar(user?.imageUrl, Modifier.padding(end = 8.dp).size(32.dp).graphicsLayer { alpha = if (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 220) 1f else 0f }.pressable { ui.open(Route.SettingsPage()) }, hint = 32.dp)
        }
    }
}

/** What tapping an update does: download and install it inside Haze where it can, or open its link. */
internal fun getUpdate(app: AppModel, platform: Platform, found: UpdateCheck.Available) {
    val download = found.download
    when {
        !app.installsUpdates(found) -> platform.openUrl(found.url)
        download is Download.Done -> platform.installApk(download.file)
        download is Download.Running -> {}
        else -> app.downloadUpdate()
    }
}

/** A line under an update's name saying what tapping it does, or how its download is going. */
internal fun updateDetail(app: AppModel, found: UpdateCheck.Available): String = when (val d = found.download) {
    is Download.Running -> if (d.progress < 0f) "Downloading…" else "Downloading… ${(d.progress * 100).roundToInt()}%"
    is Download.Done -> "Downloaded. Tap to install it."
    Download.Failed -> "The download stopped. Tap to try again."
    Download.NotStarted ->
        if (app.installsUpdates(found)) "Tap to update. Your login and settings stay."
        else "Tap to download it, then open the file to update."
}

/** A newer Haze is on GitHub. Tapping downloads it and opens Android's installer. */
@Composable
private fun UpdateBanner(update: UpdateCheck.Available, onLater: () -> Unit, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val platform = LocalPlatform.current
    val c = Haze.colors
    val progress = (update.download as? Download.Running)?.progress
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Haze.shapes.large))
            .background(c.surface)
            .background(Brush.horizontalGradient(listOf(c.accent.copy(alpha = 0.24f), c.accent.copy(alpha = 0.04f))))
            .pressable(scale = 0.98f) { getUpdate(app, platform, update) },
    ) {
        Row(Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) {
                HazeIcon(Lucide.Download, size = 20.dp, tint = c.onAccent)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                HText("Haze ${update.version} is out", Haze.type.title, maxLines = 1)
                Spacer(Modifier.height(2.dp))
                HText(updateDetail(app, update), Haze.type.bodySmall, color = c.muted, maxLines = 2)
            }
            IconBtn(Lucide.X, onLater, size = 18.dp, tint = c.muted, description = "Not now")
        }
        if (progress != null) {
            // A thin bar along the bottom edge while it downloads.
            val shown by animateFloatAsState(progress.coerceAtLeast(0f), tween(300), label = "updateProgress")
            Box(Modifier.fillMaxWidth().height(3.dp).background(c.text.copy(alpha = 0.08f))) {
                Box(Modifier.fillMaxWidth(shown).height(3.dp).background(c.accent))
            }
        }
    }
}

/** The DJ's card on Home: start it, or set it up. */
@Composable
fun DjHeroCard(ui: UiState, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val settings by app.settings.collectAsState()
    val dj by app.dj.state.collectAsState()
    val c = Haze.colors
    val (h, _, _) = c.accent.toHsl()
    val from = hsl(h - 35, 0.72f, 0.42f)
    val to = hsl(h + 40, 0.8f, 0.6f)
    val ready = app.djReady
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Haze.shapes.large + 4.dp))
            .drawBehind {
                drawRect(Brush.linearGradient(listOf(from, c.accent, to), Offset.Zero, Offset(size.width, size.height)))
                drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.32f), Color.White.copy(alpha = 0f)), Offset(size.width * 0.88f, size.height * 0.18f), size.height * 0.9f))
                drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0f), Color.Black.copy(alpha = 0.28f))))
                // Soft rings, like sound spreading out from the corner.
                for (i in 1..4) {
                    drawCircle(Color.White.copy(alpha = 0.07f * (5 - i) / 4f), size.height * 0.22f * i, Offset(size.width * 0.86f, size.height * 0.26f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
                }
            }
            .pressable(scale = 0.98f) { ui.select(Tab.Dj) }
            .padding(20.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(30.dp).background(Color.White.copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) {
                    HazeIcon(Solid.Sparkle, size = 16.dp, tint = Color.White)
                }
                Spacer(Modifier.width(10.dp))
                HText(if (dj.on) "ON AIR" else "YOUR DJ", Haze.type.label.copy(fontSize = 12.sp, letterSpacing = 1.4.sp), color = Color.White.copy(alpha = 0.9f))
            }
            Spacer(Modifier.height(16.dp))
            HText(settings.dj.name, Haze.type.headline.copy(fontSize = 30.sp, lineHeight = 34.sp), color = Color.White, maxLines = 1)
            Spacer(Modifier.height(6.dp))
            HText(
                when {
                    dj.on && dj.line != null -> "“${dj.line!!.text}”"
                    dj.on -> "Playing music picked just for you."
                    ready -> "Picks songs for you from what you love, and talks between them like a radio host."
                    else -> "An AI host that picks songs from your taste. Add a free Groq key to start."
                },
                Haze.type.body, color = Color.White.copy(alpha = 0.88f), maxLines = 3,
            )
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ready) {
                    PillButton(
                        if (dj.on) "Open" else "Start the DJ", { if (dj.on) ui.select(Tab.Dj) else app.dj.start("") },
                        icon = if (dj.on) Lucide.ArrowRight else Solid.Play, color = Color.White, height = 44.dp,
                    )
                } else {
                    PillButton("Set it up", { ui.open(Route.SettingsPage(SettingsSection.Dj)) }, icon = Lucide.KeyRound, color = Color.White, height = 44.dp)
                }
                Spacer(Modifier.weight(1f))
                if (dj.thinking) HText("Picking songs…", Haze.type.label, color = Color.White.copy(alpha = 0.85f))
            }
        }
    }
}

/** A grey stand-in while something loads. */
@Composable
fun Placeholder(modifier: Modifier, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(Haze.shapes.cover)) {
    Box(modifier.clip(shape).background(Haze.colors.surface))
}

@Composable
fun CoverRowPlaceholder() {
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        repeat(3) {
            Column {
                Placeholder(Modifier.size(150.dp))
                Spacer(Modifier.height(10.dp))
                Placeholder(Modifier.width(110.dp).height(12.dp), CircleShape)
            }
        }
    }
}

