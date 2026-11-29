package haze.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import haze.app.AppModel
import haze.app.Download
import haze.app.LocalApp
import haze.app.Session
import haze.app.UpdateCheck
import haze.settings.Settings
import haze.ui.components.Dock
import haze.ui.components.DockHeight
import haze.ui.components.Insets
import haze.ui.components.LocalBottomSpace
import haze.ui.components.LocalGlass
import haze.ui.components.LocalHazeState
import haze.ui.components.LocalInsets
import haze.ui.components.MiniPlayer
import haze.ui.components.MiniPlayerHeight
import haze.ui.components.ToastHost
import haze.ui.player.NowPlayingSheet
import haze.ui.screens.AlbumScreen
import haze.ui.screens.ArtistScreen
import haze.ui.screens.DjScreen
import haze.ui.screens.HomeScreen
import haze.ui.screens.LibraryScreen
import haze.ui.screens.LikedScreen
import haze.ui.screens.PlaylistScreen
import haze.ui.screens.SearchScreen
import haze.ui.screens.SettingsScreen
import haze.ui.screens.SetupFlow
import haze.ui.screens.Splash
import haze.ui.screens.TrackMenuSheet
import haze.ui.screens.WelcomeScreen
import haze.ui.theme.HazeTheme
import haze.ui.theme.Palette
import haze.ui.theme.Themes
import haze.ui.theme.animatePalette
import haze.ui.theme.parseHex
import haze.ui.theme.readableAccent

/** The colours everything is drawn with: the theme, with the accent from your choice, your wallpaper or the cover. */
fun paletteFor(settings: Settings, coverAccent: Color?, systemAccent: Color?): Palette {
    val base = Themes.preset(settings.theme)
    val chosen = parseHex(settings.accent)
    val accent = when {
        settings.accentFromCover && coverAccent != null -> readableAccent(coverAccent, base.background)
        chosen != null -> readableAccent(chosen, base.background)
        settings.materialYou && systemAccent != null -> readableAccent(systemAccent, base.background)
        else -> base.accent
    }
    return base.withAccent(accent)
}

/** The whole app. The Android activity and the desktop previews both draw this. */
@Composable
fun HazeApp(app: AppModel, platform: Platform, insets: Insets = Insets(), ui: UiState = remember { UiState() }) {
    val settings by app.settings.collectAsState()
    val coverAccent by app.coverAccent.collectAsState()
    val player by app.player.state.collectAsState()

    // The playing cover's colour, for "accent from cover" and the player's glow.
    val art = player.track?.imageUrl
    LaunchedEffect(art) {
        app.coverAccent.value = art?.let { runCatching { platform.accentOf(it) }.getOrNull() }
    }

    // An update that finished downloading goes straight to Android's installer.
    val update by app.update.collectAsState()
    val downloaded = ((update as? UpdateCheck.Available)?.download as? Download.Done)?.file
    LaunchedEffect(downloaded) {
        downloaded?.let(platform::installApk)
    }

    val palette = animatePalette(paletteFor(settings, coverAccent, platform.systemAccent))
    CompositionLocalProvider(
        LocalApp provides app,
        LocalPlatform provides platform,
        LocalInsets provides insets,
        LocalGlass provides (settings.glass && platform.canBlur),
    ) {
        HazeTheme(palette, platform.textFont, platform.displayFont, settings.roundness) {
            val session by app.session.collectAsState()
            Box(Modifier.fillMaxSize().background(palette.background)) {
                when (val s = session) {
                    Session.Starting -> Splash()
                    is Session.Ready -> if (settings.setupDone) MainScreen(ui) else SetupFlow(ui)
                    else -> WelcomeScreen(s, ui)
                }
            }
        }
    }
}

@Immutable
private data class PageKey(val tab: Tab, val route: Route)

@Composable
private fun MainScreen(ui: UiState) {
    val app = LocalApp.current
    val platform = LocalPlatform.current
    val insets = LocalInsets.current
    val player by app.player.state.collectAsState()
    val hazeState = rememberHazeState()
    val holder = rememberSaveableStateHolder()
    val hasTrack = player.track != null
    val bottomSpace = insets.bottom + 8.dp + DockHeight + (if (hasTrack) MiniPlayerHeight + 8.dp else 0.dp)

    platform.BackHandler(ui.canGoBack) { ui.back() }

    CompositionLocalProvider(LocalHazeState provides hazeState, LocalBottomSpace provides bottomSpace) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().hazeSource(hazeState)) {
                AnimatedContent(
                    PageKey(ui.tab, ui.route),
                    transitionSpec = {
                        when {
                            initialState.tab != targetState.tab -> fadeIn(tween(220, delayMillis = 40)) togetherWith fadeOut(tween(120))
                            ui.forward -> (slideInHorizontally(tween(340, easing = FastOutSlowInEasing)) { it / 3 } + fadeIn(tween(240))) togetherWith
                                (slideOutHorizontally(tween(340, easing = FastOutSlowInEasing)) { -it / 8 } + fadeOut(tween(200)))
                            else -> (slideInHorizontally(tween(340, easing = FastOutSlowInEasing)) { -it / 8 } + fadeIn(tween(240))) togetherWith
                                (slideOutHorizontally(tween(340, easing = FastOutSlowInEasing)) { it / 3 } + fadeOut(tween(200)))
                        }
                    },
                    contentKey = { "${it.tab}/${it.route.key}" },
                    label = "pages",
                ) { page ->
                    holder.SaveableStateProvider("${page.tab}/${page.route.key}") {
                        Page(ui, page.route)
                    }
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = insets.bottom + 8.dp)) {
                ToastHost(ui, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp))
                AnimatedVisibility(hasTrack, enter = fadeIn() + expandVertically(spring(dampingRatio = 0.8f)), exit = fadeOut() + shrinkVertically()) {
                    Column {
                        MiniPlayer(ui)
                        Spacer(Modifier.height(8.dp))
                    }
                }
                Dock(ui)
            }
        }
        NowPlayingSheet(ui)
        TrackMenuSheet(ui)
    }
}

@Composable
private fun Page(ui: UiState, route: Route) {
    when (route) {
        Route.Home -> HomeScreen(ui)
        Route.Search -> SearchScreen(ui)
        Route.Library -> LibraryScreen(ui)
        Route.Dj -> DjScreen(ui)
        Route.LikedPage -> LikedScreen(ui)
        is Route.PlaylistPage -> PlaylistScreen(ui, route.playlist)
        is Route.AlbumPage -> AlbumScreen(ui, route.id, route.album)
        is Route.ArtistPage -> ArtistScreen(ui, route.id, route.artist)
        is Route.SettingsPage -> SettingsScreen(ui, route.section)
    }
}
