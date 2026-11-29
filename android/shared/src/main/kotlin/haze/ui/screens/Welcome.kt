package haze.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import haze.app.LocalApp
import haze.app.Session
import haze.dj.DjState
import haze.settings.LlmProvider
import haze.settings.PlayerLook
import haze.settings.keyUrl
import haze.spotify.REDIRECT_URI
import haze.spotify.SPOTIFY_DASHBOARD
import haze.spotify.looksLikeClientId
import haze.ui.LocalPlatform
import haze.ui.UiState
import haze.ui.components.ButtonKind
import haze.ui.components.Chip
import haze.ui.components.HText
import haze.ui.components.HazeMark
import haze.ui.components.HazePink
import haze.ui.components.HazePurple
import haze.ui.components.LocalInsets
import haze.ui.components.PageGlow
import haze.ui.components.PillButton
import haze.ui.components.glass
import haze.ui.components.pressable
import haze.ui.components.softGlow
import haze.ui.icons.HazeIcon
import haze.ui.icons.Lucide
import haze.ui.icons.Solid
import haze.ui.player.PlayerLookPreview
import haze.ui.player.rememberTicker
import haze.ui.theme.Haze
import kotlin.math.cos
import kotlin.math.sin

private val HazeBlue = Color(0xFF4C7DFF)

/** Slow, soft colours drifting behind the welcome and splash screens. */
@Composable
private fun Aurora(modifier: Modifier = Modifier, strength: Float = 1f) {
    val clock = rememberTicker(true)
    Canvas(modifier) {
        val t = clock() / 1000f
        val w = size.width
        val h = size.height
        val glows = listOf(
            Triple(HazePink, Offset(w * (0.2f + 0.12f * sin(t * 0.21f)), h * (0.2f + 0.06f * cos(t * 0.17f))), w * 0.95f),
            Triple(HazePurple, Offset(w * (0.85f + 0.1f * cos(t * 0.15f)), h * (0.34f + 0.08f * sin(t * 0.19f))), w * 1.05f),
            Triple(HazeBlue, Offset(w * (0.45f + 0.18f * sin(t * 0.13f + 1f)), h * (0.62f + 0.05f * cos(t * 0.23f))), w * 0.9f),
        )
        for ((color, at, r) in glows) drawCircle(softGlow(color, 0.3f * strength, at, r), r, at)
    }
}

/** While Haze checks for a saved login: the logo on its own, as on the phone's own splash screen. */
@Composable
fun Splash() {
    val c = Haze.colors
    val grow = remember { Animatable(0.86f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 300f)) }
    Box(Modifier.fillMaxSize().background(c.background), contentAlignment = Alignment.Center) {
        Aurora(Modifier.fillMaxSize(), strength = 0.6f)
        HazeMark(Modifier.size(96.dp).graphicsLayer { scaleX = grow.value; scaleY = grow.value })
    }
}

/** The first screen: what Haze is, and signing in with Spotify. */
@Composable
fun WelcomeScreen(session: Session, ui: UiState) {
    val app = LocalApp.current
    val platform = LocalPlatform.current
    val c = Haze.colors
    val signIn = { app.signIn { platform.openUrl(it) } }
    platform.BackHandler(ui.spotifyAppPage) { ui.spotifyAppPage = false }
    Box(Modifier.fillMaxSize().background(c.background)) {
        Aurora(Modifier.fillMaxSize())
        AnimatedContent(
            ui.spotifyAppPage, Modifier.fillMaxSize(),
            transitionSpec = {
                val dir = if (targetState) 1 else -1
                (slideInHorizontally(tween(380)) { it / 4 * dir } + fadeIn(tween(380))) togetherWith
                    (slideOutHorizontally(tween(300)) { -it / 4 * dir } + fadeOut(tween(220)))
            },
            label = "welcome",
        ) { appPage ->
            if (appPage) {
                SpotifyAppPage(onBack = { ui.spotifyAppPage = false }) {
                    ui.spotifyAppPage = false
                    signIn()
                }
            } else {
                WelcomeMain(session, onSignIn = signIn, onChangeApp = { ui.spotifyAppPage = true })
            }
        }
    }
}

@Composable
private fun WelcomeMain(session: Session, onSignIn: () -> Unit, onChangeApp: () -> Unit) {
    val app = LocalApp.current
    val platform = LocalPlatform.current
    val settings by app.settings.collectAsState()
    val c = Haze.colors
    val insets = LocalInsets.current
    val appId = settings.spotifyClientId.trim()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tall = maxHeight
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = tall)
                .padding(start = 24.dp, end = 24.dp, top = insets.top + 20.dp, bottom = insets.bottom + 20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(24.dp))
                LogoWithRings(Modifier.size(210.dp))
                Spacer(Modifier.height(14.dp))
                HText("Haze", Haze.type.display.copy(fontSize = 48.sp, lineHeight = 52.sp))
                Spacer(Modifier.height(6.dp))
                HText("Your music, your way.", Haze.type.title.copy(fontSize = 20.sp), color = c.text.copy(alpha = 0.9f))
                Spacer(Modifier.height(22.dp))
                Features()
            }
            Column(Modifier.fillMaxWidth().padding(top = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                when {
                    app.playerMissing -> Problem(
                        (session as? Session.Failed)?.message ?: "Haze's player didn't start on this phone.",
                        action = "Report a problem",
                    ) { platform.openUrl("https://github.com/jeeplecreeple/haze/issues") }
                    session is Session.SigningIn -> SigningIn(session)
                    else -> {
                        if (session is Session.Failed) {
                            Problem(session.message)
                            Spacer(Modifier.height(14.dp))
                        }
                        PillButton(
                            if (session is Session.Failed) "Try again" else "Sign in with Spotify",
                            { if (looksLikeClientId(appId)) onSignIn() else onChangeApp() },
                            Modifier.fillMaxWidth(), icon = Lucide.LogIn, height = 56.dp, color = HazePink,
                        )
                        if (looksLikeClientId(appId)) {
                            Spacer(Modifier.height(6.dp))
                            Row(
                                Modifier.clip(CircleShape).pressable(onClick = onChangeApp).padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                HText("Your Spotify app: ${appId.take(4)}…${appId.takeLast(4)}", Haze.type.caption, color = c.muted)
                                Spacer(Modifier.width(8.dp))
                                HText("Change", Haze.type.caption.copy(fontWeight = FontWeight.SemiBold))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                HText(
                    "Needs Spotify Premium. Haze isn't made by Spotify.",
                    Haze.type.caption, color = c.muted, align = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * Before the first sign-in: Haze reads your library through a Spotify app of your own (Spotify
 * turns its own app's library requests away), so this shows how to make one and takes its Client ID.
 */
@Composable
private fun SpotifyAppPage(onBack: () -> Unit, onSignIn: () -> Unit) {
    val app = LocalApp.current
    val platform = LocalPlatform.current
    val settings by app.settings.collectAsState()
    val c = Haze.colors
    val insets = LocalInsets.current
    val id = settings.spotifyClientId.trim()
    val ok = looksLikeClientId(id)
    val shape = RoundedCornerShape(Haze.shapes.large)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = insets.top, bottom = insets.bottom + 20.dp)) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).pressable(onClick = onBack), contentAlignment = Alignment.Center) {
                HazeIcon(Lucide.ArrowLeft, size = 24.dp, tint = c.text)
            }
        }
        StepTitle(
            "Your Spotify app",
            "Haze reads your library through a free Spotify app of your own, like Haze on a computer. Already made one for Haze? Use its Client ID.",
        )
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(shape).glass(shape, strength = 0.6f).padding(vertical = 6.dp)) {
            NumberedStep(1, "Open Spotify's developer dashboard and log in.") {
                Spacer(Modifier.height(10.dp))
                PillButton("Open the dashboard", { platform.openUrl(SPOTIFY_DASHBOARD) }, kind = ButtonKind.Tonal, icon = Lucide.ExternalLink, height = 40.dp)
            }
            NumberedStep(2, "Tap Create app. Any name will do. Under Redirect URIs, add this address:") {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Haze.shapes.medium)).background(c.raised).padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HText(REDIRECT_URI, Haze.type.bodySmall.copy(fontFamily = FontFamily.Monospace), Modifier.weight(1f).padding(vertical = 10.dp), maxLines = 1)
                    Box(Modifier.size(40.dp).clip(CircleShape).pressable { platform.copyText(REDIRECT_URI) }, contentAlignment = Alignment.Center) {
                        HazeIcon(Lucide.Copy, size = 18.dp, tint = c.text)
                    }
                }
            }
            NumberedStep(3, "Tick Web API and Web Playback SDK, save, then copy the Client ID from the app's Settings.")
        }
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(shape).glass(shape, strength = 0.6f).padding(vertical = 4.dp)) {
            TextRow(
                "Client ID", id, "Paste your Client ID",
                if (id.isNotEmpty() && !ok) "That doesn't look like a Client ID. It's 32 letters and numbers." else null,
            ) { v -> app.updateSettings { it.copy(spotifyClientId = v.trim()) } }
        }
        Spacer(Modifier.height(20.dp))
        PillButton(
            "Sign in with Spotify", onSignIn, Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            enabled = ok, icon = Lucide.LogIn, height = 56.dp, color = HazePink,
        )
        HText(
            "The Client ID isn't a password. Haze signs in with PKCE, which needs no secret.",
            Haze.type.caption, Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 14.dp), color = c.muted, align = TextAlign.Center,
        )
    }
}

/** One numbered step of a how-to, with anything extra (a button) under its text. */
@Composable
private fun NumberedStep(n: Int, text: String, extra: @Composable ColumnScope.() -> Unit = {}) {
    val c = Haze.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
            HText("$n", Haze.type.label, color = c.accent)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(top = 3.dp)) {
            HText(text, Haze.type.body)
            extra()
        }
    }
}

@Composable
private fun LogoWithRings(modifier: Modifier = Modifier) {
    val clock = rememberTicker(true)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val t = clock() / 1000f
            val r0 = size.minDimension * 0.27f
            drawCircle(softGlow(HazePink, 0.45f, center, size.minDimension * 0.5f), size.minDimension * 0.5f, center)
            // Rings spreading out, like sound.
            for (i in 0 until 3) {
                val phase = ((t * 0.32f + i / 3f) % 1f)
                val r = r0 + phase * size.minDimension * 0.24f
                drawCircle(Color.White.copy(alpha = 0.22f * (1f - phase)), r, center, style = Stroke(1.5.dp.toPx()))
            }
        }
        HazeMark(Modifier.size(104.dp))
    }
}

@Composable
private fun Features() {
    val c = Haze.colors
    val shape = RoundedCornerShape(Haze.shapes.large)
    Column(Modifier.fillMaxWidth().clip(shape).glass(shape, strength = 0.55f).padding(vertical = 8.dp)) {
        Feature(Lucide.Palette, "Shapes, visualizers and themes", "Make the player look the way you like")
        Feature(Lucide.MicVocal, "Lyrics in time", "Synced, word by word")
        Feature(Lucide.Sparkles, "Your own AI DJ", "Picks songs you'll love and talks between them")
    }
}

@Composable
private fun Feature(icon: ImageVector, title: String, body: String) {
    val c = Haze.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            HazeIcon(icon, size = 20.dp, tint = c.text)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            HText(title, Haze.type.subtitle.copy(fontSize = 15.5.sp), maxLines = 1)
            HText(body, Haze.type.bodySmall, color = c.muted, maxLines = 2)
        }
    }
}

/** Something went wrong, with an optional way out. */
@Composable
private fun Problem(message: String, action: String? = null, onAction: () -> Unit = {}) {
    val c = Haze.colors
    val shape = RoundedCornerShape(Haze.shapes.large)
    Column(Modifier.fillMaxWidth().clip(shape).background(c.danger.copy(alpha = 0.14f)).padding(16.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            HazeIcon(Lucide.TriangleAlert, size = 20.dp, tint = c.danger)
            Spacer(Modifier.width(12.dp))
            HText(message, Haze.type.body, Modifier.weight(1f))
        }
        if (action != null) {
            Spacer(Modifier.height(12.dp))
            PillButton(action, onAction, Modifier.padding(start = 32.dp), kind = ButtonKind.Tonal, icon = Lucide.ExternalLink, height = 40.dp)
        }
    }
}

/** Waiting for Spotify's sign-in page, with a way back if the browser doesn't return by itself. */
@Composable
private fun SigningIn(session: Session.SigningIn) {
    val app = LocalApp.current
    val c = Haze.colors
    val shape = RoundedCornerShape(Haze.shapes.large)
    // A new step (the player's login after the library's) starts with an empty box.
    var paste by rememberSaveable(session.step) { mutableStateOf(false) }
    var address by rememberSaveable(session.step) { mutableStateOf("") }
    var wrong by rememberSaveable(session.step) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(shape).glass(shape, strength = 0.7f).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(22.dp), color = HazePink, strokeWidth = 2.5.dp)
            Spacer(Modifier.width(14.dp))
            HText(session.step, Haze.type.subtitle)
        }
        if (session.hint != null) {
            Spacer(Modifier.height(8.dp))
            HText(session.hint, Haze.type.bodySmall, color = c.muted)
        }
        AnimatedVisibility(paste && session.hint != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column {
                Spacer(Modifier.height(6.dp))
                TextRow(
                    "Address from the browser", address, "http://127.0.0.1:…",
                    if (wrong) "That address doesn't have Spotify's reply in it. Copy the whole address from the browser."
                    else "If the browser ends on a page that won't load, copy its address and paste it here.",
                ) {
                    address = it
                    wrong = false
                }
                PillButton(
                    "Continue", { wrong = !app.pasteSignInAddress(address) },
                    Modifier.padding(start = 16.dp), enabled = address.isNotBlank(), height = 44.dp,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Cancel", { app.cancelSignIn() }, kind = ButtonKind.Tonal, height = 40.dp)
            if (!paste && session.hint != null) PillButton("Paste the address", { paste = true }, kind = ButtonKind.Ghost, icon = Lucide.ClipboardPaste, height = 40.dp)
        }
    }
}

/** The first time you sign in: a theme, a look for Now Playing and the DJ, each skippable. */
@Composable
fun SetupFlow(ui: UiState) {
    val app = LocalApp.current
    val platform = LocalPlatform.current
    val c = Haze.colors
    val insets = LocalInsets.current
    val step = ui.setupStep
    val last = 2
    fun finish() {
        ui.setupStep = 0
        app.updateSettings { it.copy(setupDone = true) }
    }
    platform.BackHandler(step > 0) { ui.setupStep-- }
    Box(Modifier.fillMaxSize().background(c.background)) {
        PageGlow(c.accent, height = 460.dp, strength = 0.24f)
        Column(Modifier.fillMaxSize().padding(top = insets.top, bottom = insets.bottom)) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 22.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(last + 1) { i ->
                        Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(if (i <= step) c.accent else c.text.copy(alpha = 0.14f)))
                    }
                }
                Spacer(Modifier.width(10.dp))
                HText("Skip", Haze.type.label, Modifier.clip(CircleShape).pressable { finish() }.padding(horizontal = 12.dp, vertical = 8.dp), color = c.muted)
            }
            AnimatedContent(
                step, Modifier.weight(1f),
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(tween(380)) { it / 4 * dir } + fadeIn(tween(380))) togetherWith
                        (slideOutHorizontally(tween(300)) { -it / 4 * dir } + fadeOut(tween(220)))
                },
                label = "setup",
            ) { s ->
                when (s) {
                    0 -> ThemeStep()
                    1 -> LookStep()
                    else -> DjStep()
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (step > 0) PillButton("Back", { ui.setupStep-- }, kind = ButtonKind.Tonal, height = 54.dp)
                PillButton(
                    if (step == last) "Start listening" else "Next",
                    { if (step == last) finish() else ui.setupStep++ },
                    Modifier.weight(1f), icon = if (step == last) Solid.Play else null, height = 54.dp,
                )
            }
        }
    }
}

@Composable
private fun StepTitle(title: String, body: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(top = 12.dp, bottom = 20.dp)) {
        HText(title, Haze.type.display)
        Spacer(Modifier.height(8.dp))
        HText(body, Haze.type.body.copy(fontSize = 16.sp, lineHeight = 23.sp), color = Haze.colors.muted)
    }
}

@Composable
private fun ThemeStep() {
    val app = LocalApp.current
    val settings by app.settings.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        StepTitle("Make it yours", "Pick a theme. You can change this and much more later in Settings.")
        ThemeGrid(settings.theme) { name -> app.updateSettings { it.copy(theme = name) } }
        Spacer(Modifier.height(10.dp))
        SettingsGroup(null) {
            ToggleRow("Colour from the cover", "Buttons and highlights take the colour of the song that's playing", settings.accentFromCover) { v ->
                app.updateSettings { it.copy(accentFromCover = v) }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun LookStep() {
    val app = LocalApp.current
    val settings by app.settings.collectAsState()
    val c = Haze.colors
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        StepTitle("Pick a look", "This is Now Playing. Each part (the shape, the visualizer, the buttons) can be changed later too.")
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val shape = RoundedCornerShape(26.dp)
            Box(Modifier.size(320.dp, 330.dp).drawBehind { drawCircle(softGlow(c.accent, 0.38f, center, size.minDimension * 0.62f), size.minDimension * 0.62f, center) })
            PlayerLookPreview(settings.player, Modifier.size(160.dp, 330.dp).clip(shape).background(c.surface))
        }
        Spacer(Modifier.height(6.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(PlayerLook.PRESETS, key = { it }) { name ->
                Chip(name, settings.player == PlayerLook.preset(name), { app.updateSettings { it.copy(player = PlayerLook.preset(name)) } })
            }
        }
    }
}

@Composable
private fun DjStep() {
    val app = LocalApp.current
    val platform = LocalPlatform.current
    val settings by app.settings.collectAsState()
    val c = Haze.colors
    val d = settings.dj
    val choices = listOf(LlmProvider.Groq, LlmProvider.Ollama, LlmProvider.Gemini, LlmProvider.OpenAI, LlmProvider.OpenRouter, LlmProvider.Mistral)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        DjOrb(DjState(), playing = false, running = true, modifier = Modifier.fillMaxWidth().height(200.dp))
        StepTitle("Meet your DJ", "An AI host that picks songs from what you love and talks between them like a radio DJ. It thinks with an AI service of your choice; Groq's is free.")
        SettingsGroup(null) {
            ChoiceRow("AI service", choices, if (d.provider in choices) d.provider else LlmProvider.Groq, label = { it.label.substringBefore(" (") }) { v ->
                app.updateSettings { it.copy(dj = it.dj.copy(provider = v)) }
            }
            if (d.provider.needsKey) {
                TextRow("API key", d.apiKey, "Paste your key", secret = true) { v -> app.updateSettings { it.copy(dj = it.dj.copy(apiKey = v.trim())) } }
            } else if (d.provider == LlmProvider.Ollama) {
                TextRow("Address", d.baseUrl, d.provider.defaultBaseUrl, "Your computer's address on your Wi-Fi, with :11434/v1 at the end") { v ->
                    app.updateSettings { it.copy(dj = it.dj.copy(baseUrl = v.trim())) }
                }
            }
            LinkRow(
                if (d.provider == LlmProvider.Ollama) "Get Ollama" else "Get a ${d.provider.label.substringBefore(" (")} key",
                d.provider.keyUrl.removePrefix("https://"), Lucide.KeyRound, external = true,
            ) { platform.openUrl(d.provider.keyUrl) }
        }
        HText(
            "You can skip this and set it up later in Settings, under DJ.",
            Haze.type.bodySmall, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), color = c.muted,
        )
    }
}
