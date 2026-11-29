package haze.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import haze.app.AppModel
import haze.app.Download
import haze.app.Load
import haze.app.MemoryStorage
import haze.app.Session
import haze.app.UpdateCheck
import haze.data.Demo
import haze.model.Source
import haze.player.DemoEngine
import haze.settings.LibraryView
import haze.settings.PlayerLook
import haze.settings.Settings
import haze.ui.DemoArt
import haze.ui.HazeApp
import haze.ui.PlayerPage
import haze.ui.Platform
import haze.ui.Route
import haze.ui.SettingsSection
import haze.ui.Tab
import haze.ui.TrackMenu
import haze.ui.UiState
import haze.ui.components.Insets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.util.concurrent.Executors

/** Inter from the repository's assets, and the demo library's made-up covers. */
class DesktopPlatform(private val fonts: File) : Platform {
    private fun font(name: String, weight: FontWeight) = Font(File(fonts, name), weight, FontStyle.Normal)

    override val textFont = FontFamily(
        font("Inter-Regular.ttf", FontWeight.Normal),
        font("Inter-Regular.ttf", FontWeight.Medium),
        font("Inter-SemiBold.ttf", FontWeight.SemiBold),
        font("Inter-Bold.ttf", FontWeight.Bold),
        font("Inter-Bold.ttf", FontWeight.ExtraBold),
    )
    override val displayFont = FontFamily(
        font("InterDisplay-Bold.ttf", FontWeight.Bold),
        font("InterDisplay-ExtraBold.ttf", FontWeight.ExtraBold),
        font("Inter-SemiBold.ttf", FontWeight.SemiBold),
        font("Inter-Regular.ttf", FontWeight.Normal),
    )

    @Composable
    override fun image(url: String?, sizePx: Int): Painter? =
        if (url != null && url.startsWith("demo:")) remember(url) { DemoArt.painter(url) } else null

    override suspend fun accentOf(url: String): Color? = if (url.startsWith("demo:")) DemoArt.accent(url) else null

    @Composable
    override fun BackHandler(enabled: Boolean, onBack: () -> Unit) {}

    override fun openUrl(url: String) {}
    override val canBlur = true
    override val systemAccent: Color? = null
    override val appVersion = "0.6.0"
    override fun toast(message: String) {}
    override fun share(text: String) {}
    override fun installApk(file: java.io.File) {}
    override fun copyText(text: String) {}
}

/** One picture: how the app is set up, and what's open. */
class Scenario(
    val name: String,
    val settings: (Settings) -> Settings = { it },
    val playing: Boolean = true,
    val signedIn: Boolean = true,
    val setup: (AppModel, UiState) -> Unit = { _, _ -> },
)

private fun look(name: String): (Settings) -> Settings = { it.copy(player = PlayerLook.preset(name)) }

val scenarios = listOf(
    Scenario("home"),
    Scenario("home-light", settings = { it.copy(theme = "light") }),
    Scenario("home-idle", playing = false),
    Scenario("home-update") { app, _ -> app.showUpdateForPreview(UpdateCheck.Available("0.6.1", "https://github.com/jeeplecreeple/haze/releases")) },
    Scenario("home-update-downloading") { app, _ ->
        app.showUpdateForPreview(UpdateCheck.Available("0.6.1", "https://example.com/haze-android.apk", Download.Running(0.42f)))
    },
    Scenario("player") { _, ui -> ui.openPlayer() },
) + PlayerLook.PRESETS.map { name ->
    Scenario("player-${name.lowercase()}", settings = look(name)) { _, ui -> ui.openPlayer() }
} + listOf(
    Scenario("player-light", settings = { it.copy(theme = "light", player = PlayerLook.preset("Minimal")) }) { _, ui -> ui.openPlayer() },
    Scenario("lyrics") { _, ui -> ui.openPlayer(PlayerPage.Lyrics) },
    Scenario("queue") { app, ui ->
        app.player.addToQueue(Demo.tracks[20])
        app.player.addToQueue(Demo.tracks[33])
        ui.openPlayer(PlayerPage.Queue)
    },
    Scenario("search") { _, ui -> ui.select(Tab.Search) },
    Scenario("search-results") { _, ui ->
        ui.select(Tab.Search)
        ui.searchQuery = "Neon"
    },
    Scenario("library") { _, ui -> ui.select(Tab.Library) },
    Scenario("library-grid", settings = { it.copy(library = it.library.copy(view = LibraryView.Grid)) }) { _, ui -> ui.select(Tab.Library) },
    Scenario("album") { _, ui -> ui.open(Route.AlbumPage(Demo.albums[0].id, Demo.albums[0])) },
    Scenario("artist") { _, ui -> ui.open(Route.ArtistPage(Demo.artists[0].id, Demo.artists[0])) },
    Scenario("playlist") { _, ui -> ui.open(Route.PlaylistPage(Demo.playlists[0])) },
    Scenario("liked") { _, ui -> ui.open(Route.LikedPage) },
    Scenario("dj") { _, ui -> ui.select(Tab.Dj) },
    Scenario("dj-setup", playing = false) { app, ui ->
        app.demoDjUnset = true
        ui.select(Tab.Dj)
    },
    Scenario("dj-on") { app, ui ->
        app.dj.start("")
        ui.select(Tab.Dj)
    },
    Scenario("dj-light", settings = { it.copy(theme = "light") }) { app, ui ->
        app.dj.start("")
        ui.select(Tab.Dj)
    },
    Scenario("settings") { _, ui -> ui.open(Route.SettingsPage()) },
    Scenario("settings-appearance") { _, ui -> ui.open(Route.SettingsPage(SettingsSection.Appearance)) },
    Scenario("settings-player") { _, ui -> ui.open(Route.SettingsPage(SettingsSection.Player)) },
    Scenario("settings-lyrics") { _, ui -> ui.open(Route.SettingsPage(SettingsSection.Lyrics)) },
    Scenario("settings-dj") { _, ui -> ui.open(Route.SettingsPage(SettingsSection.Dj)) },
    Scenario("settings-about") { _, ui -> ui.open(Route.SettingsPage(SettingsSection.About)) },
    Scenario("settings-about-update") { app, ui ->
        app.showUpdateForPreview(UpdateCheck.Available("0.6.1", "https://github.com/jeeplecreeple/haze/releases"))
        ui.open(Route.SettingsPage(SettingsSection.About))
    },
    Scenario("settings-light", settings = { it.copy(theme = "light") }) { _, ui -> ui.open(Route.SettingsPage()) },
    Scenario("splash", playing = false, signedIn = false),
    Scenario("welcome", playing = false, signedIn = false) { app, _ -> app.showSessionForPreview(Session.SignedOut) },
    Scenario("welcome-signing-in", playing = false, signedIn = false) { app, _ ->
        app.showSessionForPreview(Session.SigningIn("Step 1 of 2: your library", "Sign in on Spotify's page and tap Agree. Haze comes back by itself."))
    },
    Scenario("welcome-app", playing = false, signedIn = false) { app, ui ->
        app.showSessionForPreview(Session.SignedOut)
        ui.spotifyAppPage = true
    },
    Scenario("welcome-app-filled", playing = false, signedIn = false, settings = { it.copy(spotifyClientId = "3f9a1c0e7b2d4e8f9a6c5b1d0e7f2a4c") }) { app, ui ->
        app.showSessionForPreview(Session.SignedOut)
        ui.spotifyAppPage = true
    },
    Scenario("welcome-has-app", playing = false, signedIn = false, settings = { it.copy(spotifyClientId = "3f9a1c0e7b2d4e8f9a6c5b1d0e7f2a4c") }) { app, _ ->
        app.showSessionForPreview(Session.SignedOut)
    },
    Scenario("welcome-failed", playing = false, signedIn = false) { app, _ -> app.showSessionForPreview(Session.Failed("Spotify Premium is needed to play music.")) },
    Scenario("setup-theme", playing = false, settings = { it.copy(setupDone = false) }),
    Scenario("setup-look", playing = false, settings = { it.copy(setupDone = false) }) { _, ui -> ui.setupStep = 1 },
    Scenario("setup-dj", playing = false, settings = { it.copy(setupDone = false) }) { _, ui -> ui.setupStep = 2 },
    Scenario("menu") { _, ui -> ui.menu = TrackMenu(Demo.tracks[3], Source.FromAlbum(Demo.albums[0])) },
)

fun main(args: Array<String>) {
    val wanted = args.getOrElse(0) { "all" }.split(',').map { it.trim() }
    val out = File(args.getOrElse(1) { "build/screens" }).apply { mkdirs() }
    val fonts = File(System.getProperty("haze.fonts") ?: "../../assets/fonts")
    val platform = DesktopPlatform(fonts)
    val chosen = scenarios.filter { "all" in wanted || it.name in wanted || wanted.any { w -> w.endsWith("*") && it.name.startsWith(w.dropLast(1)) } }
    if (chosen.isEmpty()) error("No screens called $wanted; there are: ${scenarios.joinToString { it.name }}")
    for (s in chosen) {
        val file = File(out, "${s.name}.png")
        render(s, platform, file)
        println("drew ${file.path}")
    }
    kotlin.system.exitProcess(0)
}

private fun render(s: Scenario, platform: Platform, file: File) {
    val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "haze-preview").apply { isDaemon = true } }
    val dispatcher = thread.asCoroutineDispatcher()
    val scope = CoroutineScope(SupervisorJob() + dispatcher)
    val engine = DemoEngine(clock = { 1_000_000L }).apply { durationOf = { uri -> Demo.tracks.firstOrNull { it.uri == uri }?.durationMs ?: 210_000L } }
    val app = AppModel(scope, MemoryStorage(), engine, core = null, appVersion = "0.6.0")
    app.updateSettings { s.settings(it.copy(setupDone = true)) }
    val ui = UiState()
    if (s.signedIn) {
        app.start()
        waitFor { app.library.value.playlists is Load.Ready && app.home.value.recent is Load.Ready }
    }
    if (s.playing) {
        val album = Demo.albums[0]
        runOn(thread) { app.player.playList(Demo.tracks.filter { it.albumId == album.id }, 0, Source.FromAlbum(album)) }
        waitFor { app.player.state.value.track != null }
        engine.frozenAt = 74_300L
    }
    runOn(thread) { s.setup(app, ui) }
    if (app.dj.state.value.on) waitFor { app.dj.state.value.picks.isNotEmpty() }
    Thread.sleep(150)

    val density = 2f
    val scene = ImageComposeScene((412 * density).toInt(), (915 * density).toInt(), Density(density), content = {
        HazeApp(app, platform, Insets(top = 30.dp, bottom = 18.dp), ui)
    })
    var image = scene.render(0L)
    // Let animations, pictures and the visualizer settle.
    for (i in 1..90) {
        image = scene.render(i * 16_666_667L)
        if (i % 10 == 0) Thread.sleep(10)
    }
    file.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
    scene.close()
    scope.cancel()
    thread.shutdownNow()
}

private fun runOn(executor: java.util.concurrent.ExecutorService, block: () -> Unit) {
    executor.submit(block).get()
}

private fun waitFor(timeoutMs: Long = 5000, check: () -> Boolean) {
    val end = System.currentTimeMillis() + timeoutMs
    while (!check()) {
        if (System.currentTimeMillis() > end) error("timed out waiting for the demo library")
        Thread.sleep(10)
    }
}
