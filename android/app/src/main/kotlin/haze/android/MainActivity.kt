package haze.android

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.core.view.WindowCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil3.ImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.google.common.util.concurrent.ListenableFuture
import haze.app.AppModel
import haze.app.Session
import haze.data.Demo
import haze.model.Source
import haze.settings.PlayerBackground
import haze.ui.HazeApp
import haze.ui.PlayerPage
import haze.ui.Route
import haze.ui.SettingsSection
import haze.ui.Tab
import haze.ui.TrackMenu
import haze.ui.UiState
import haze.ui.components.Insets
import haze.ui.theme.Themes

class MainActivity : ComponentActivity() {
    private lateinit var app: AppModel
    private val ui = UiState()
    private var demo = false
    private var controller: ListenableFuture<MediaController>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        demo = intent?.getStringExtra("demo") != null
        app = (application as HazeApplication).app(demo)
        val images = ImageLoader.Builder(this)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { app.http })) }
            .build()
        val platform = AndroidPlatform(this, images)
        if (savedInstanceState == null) intent?.getStringExtra("screen")?.let(::show)
        setContent {
            val density = LocalDensity.current
            val insets = with(density) {
                Insets(
                    top = WindowInsets.statusBars.getTop(density).toDp(),
                    bottom = WindowInsets.navigationBars.getBottom(density).toDp(),
                    ime = WindowInsets.ime.getBottom(density).toDp(),
                )
            }
            SystemBarColours()
            HazeApp(app, platform, insets, ui)
        }
    }

    /** Dark icons over light themes, light icons over dark ones (and over the blurred player). */
    @Composable
    private fun SystemBarColours() {
        val settings by app.settings.collectAsState()
        val dark = Themes.preset(settings.theme).dark || (ui.playerOpen && settings.player.background == PlayerBackground.Blur)
        SideEffect {
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            bars.isAppearanceLightStatusBars = !dark
            bars.isAppearanceLightNavigationBars = !dark
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // haze://login: back from Spotify's sign-in page. The app already has the answer (the
        // browser handed it to the app's own little web server), so there's nothing more to do.
        intent.getStringExtra("screen")?.let(::show)
    }

    override fun onStart() {
        super.onStart()
        if (!demo && controller == null) {
            // Connecting to the playback service lets it show the notification and lock-screen controls.
            controller = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        }
    }

    override fun onStop() {
        super.onStop()
        app.savePlayback()
        controller?.let { MediaController.releaseFuture(it) }
        controller = null
    }

    /** For screenshots: `adb shell am start -n …/haze.android.MainActivity --es demo 1 --es screen player`. */
    private fun show(screen: String) {
        if (demo && app.player.state.value.track == null) {
            val album = Demo.albums[0]
            app.player.playList(Demo.tracks.filter { it.albumId == album.id }, 0, Source.FromAlbum(album))
        }
        when (screen) {
            "player" -> ui.openPlayer()
            "lyrics" -> ui.openPlayer(PlayerPage.Lyrics)
            "queue" -> ui.openPlayer(PlayerPage.Queue)
            "search" -> ui.select(Tab.Search)
            "library" -> ui.select(Tab.Library)
            "dj" -> ui.select(Tab.Dj)
            "album" -> ui.open(Route.AlbumPage(Demo.albums[0].id, Demo.albums[0]))
            "artist" -> ui.open(Route.ArtistPage(Demo.artists[0].id, Demo.artists[0]))
            "settings" -> ui.open(Route.SettingsPage())
            "settings-player" -> ui.open(Route.SettingsPage(SettingsSection.Player))
            "settings-appearance" -> ui.open(Route.SettingsPage(SettingsSection.Appearance))
            "settings-dj" -> ui.open(Route.SettingsPage(SettingsSection.Dj))
            "dj-on" -> {
                app.dj.start("")
                ui.select(Tab.Dj)
            }
            "menu" -> ui.menu = TrackMenu(Demo.tracks[3], Source.FromAlbum(Demo.albums[0]))
            "setup" -> app.updateSettings { it.copy(setupDone = false) }
            "welcome" -> app.showSessionForPreview(Session.SignedOut)
        }
    }
}
