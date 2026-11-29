package haze.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import haze.app.LocalApp
import haze.app.Download
import haze.app.Session
import haze.app.UpdateCheck
import haze.settings.CoverShape
import haze.settings.DjConfig
import haze.settings.DjMode
import haze.settings.HomeSection
import haze.settings.LibraryView
import haze.settings.LibrarySort
import haze.settings.LlmProvider
import haze.settings.LyricsSource
import haze.settings.PlayerBackground
import haze.settings.PlayerLook
import haze.settings.ProgressStyle
import haze.settings.Quality
import haze.settings.Settings
import haze.settings.Visualizer
import haze.settings.VisualizerColor
import haze.settings.keyUrl
import haze.ui.LocalPlatform
import haze.ui.Route
import haze.ui.SettingsSection
import haze.ui.UiState
import haze.ui.components.Avatar
import haze.ui.components.EmptyState
import haze.ui.components.HText
import haze.ui.components.HazeMark
import haze.ui.components.LocalBottomSpace
import haze.ui.components.LocalInsets
import haze.ui.components.PageGlow
import haze.ui.components.TopBar
import haze.ui.components.pressable
import haze.ui.components.rowPress
import haze.ui.components.softGlow
import haze.ui.icons.HazeIcon
import haze.ui.icons.Lucide
import haze.ui.player.PlayerLookPreview
import haze.ui.theme.Haze
import haze.ui.theme.hsl
import kotlin.math.roundToInt

private const val REPO = "https://github.com/jeeplecreeple/haze"

/** One setting: where it lives, and what to search it by. */
private class SettingEntry(
    val section: SettingsSection,
    val group: String,
    val title: String,
    keywords: String,
    val content: @Composable () -> Unit,
) {
    val haystack = "${section.label} $group $title $keywords".lowercase()
}

private fun pct(v: Float) = "${v.roundToInt()}%"

private fun ordinal(n: Int) = when {
    n % 100 in 11..13 -> "${n}th"
    n % 10 == 1 -> "${n}st"
    n % 10 == 2 -> "${n}nd"
    n % 10 == 3 -> "${n}rd"
    else -> "${n}th"
}

private val wavy = setOf(CoverShape.Cookie, CoverShape.Flower, CoverShape.Burst)

/** Every setting, in the order the pages show them. */
@Composable
private fun settingEntries(ui: UiState, s: Settings): List<SettingEntry> {
    val app = LocalApp.current
    val platform = LocalPlatform.current
    val list = mutableListOf<SettingEntry>()
    fun add(section: SettingsSection, group: String, title: String, keywords: String = "", content: @Composable () -> Unit) {
        list += SettingEntry(section, group, title, keywords, content)
    }
    fun set(change: Settings.() -> Settings) = app.updateSettings { it.change() }
    fun look(change: PlayerLook.() -> PlayerLook) = app.updateSettings { it.copy(player = it.player.change()) }
    fun dj(change: DjConfig.() -> DjConfig) = app.updateSettings { it.copy(dj = it.dj.change()) }
    val p = s.player
    val d = s.dj

    // Appearance
    val A = SettingsSection.Appearance
    add(A, "Theme", "Theme", "dark light colours nord dracula catppuccin gruvbox spotify apple") {
        ThemePicker(s.theme) { name -> set { copy(theme = name) } }
    }
    add(A, "Colour", "Colour from the cover", "accent album art dynamic tint") {
        ToggleRow("Colour from the cover", "Buttons and highlights take the colour of the song that's playing", s.accentFromCover) { v -> set { copy(accentFromCover = v) } }
    }
    add(A, "Colour", "Wallpaper colours", "material you dynamic android 12") {
        val has = platform.systemAccent != null
        ToggleRow("Wallpaper colours", if (has) "Use your wallpaper's accent colour (Material You)" else "Needs Android 12 or newer", s.materialYou && has, enabled = has) { v -> set { copy(materialYou = v) } }
    }
    add(A, "Colour", "Accent colour", "highlight buttons custom hex") {
        ColorRow("Accent colour", s.accent, "Your own colour for buttons and highlights, when the cover's isn't used", none = "Theme") { hex -> set { copy(accent = hex) } }
    }
    add(A, "Look", "Frosted glass", "blur transparent panels") {
        ToggleRow("Frosted glass", if (platform.canBlur) "Panels blur what's behind them" else "Panels are see-through (real blur needs Android 12)", s.glass) { v -> set { copy(glass = v) } }
    }
    add(A, "Look", "Roundness", "corners radius") {
        SliderRow("Roundness", s.roundness, 0f..100f, "How round corners are, everywhere", label = ::pct) { v -> set { copy(roundness = v) } }
    }

    // Now Playing
    val P = SettingsSection.Player
    add(P, "Looks", "Ready-made looks", "presets halo vinyl minimal studio bloom pulse neon sunburst style") {
        LookPicker(p) { name -> look { PlayerLook.preset(name) } }
    }
    add(P, "Background", "Background", "blur glow gradient wallpaper") {
        ChoiceRow("Background", PlayerBackground.entries, p.background, label = { it.label }) { v -> look { copy(background = v) } }
    }
    add(P, "Cover", "Cover shape", "cookie circle flower burst hexagon squircle square album art") {
        ShapePicker("Cover shape", p.coverShape, p.waveCount, p.waveDepth) { v -> look { copy(coverShape = v) } }
    }
    add(P, "Cover", "Cover size", "big small") {
        SliderRow("Cover size", p.coverSize, 40f..95f, label = ::pct) { v -> look { copy(coverSize = v) } }
    }
    if (p.coverShape in wavy) {
        add(P, "Cover", "Waves", "bumps points petals") {
            SliderRow("Waves", p.waveCount.toFloat(), 3f..24f, "How many bumps the edge has") { v -> look { copy(waveCount = v.roundToInt()) } }
        }
        add(P, "Cover", "Wave depth", "bumps deep") {
            SliderRow("Wave depth", p.waveDepth, 0f..100f, label = ::pct) { v -> look { copy(waveDepth = v) } }
        }
    }
    add(P, "Cover", "Spin like a record", "rotate turn vinyl") {
        ToggleRow("Spin like a record", "The cover turns while music plays", p.spin) { v -> look { copy(spin = v) } }
    }
    if (p.spin) add(P, "Cover", "Spin speed", "rotate rpm") {
        SliderRow("Spin speed", p.spinSpeed, 1f..20f, step = 0.5f, label = { "${"%.1f".format(it).removeSuffix(".0")} turns a minute" }) { v -> look { copy(spinSpeed = v) } }
    }
    add(P, "Cover", "Beat pulse", "bounce bass swell") {
        SliderRow("Beat pulse", p.pulse, 0f..100f, "The cover swells on the bass", label = { if (it < 1f) "Off" else pct(it) }) { v -> look { copy(pulse = v) } }
    }
    add(P, "Cover", "Edge", "border outline line") {
        SliderRow("Edge", p.coverBorder, 0f..8f, "A line around the cover", step = 0.5f, label = { if (it <= 0f) "Off" else "%.1f".format(it).removeSuffix(".0") }) { v -> look { copy(coverBorder = v) } }
    }
    add(P, "Visualizer", "Visualizer style", "ring bars wave dots spikes spectrum equaliser") {
        ChoiceRow("Style", Visualizer.entries, p.visualizer, label = { it.label }) { v -> look { copy(visualizer = v) } }
    }
    if (p.visualizer != Visualizer.Off) {
        add(P, "Visualizer", "Visualizer colours", "rainbow gradient accent cover") {
            ChoiceRow("Colours", VisualizerColor.entries, p.visualizerColor, label = { it.label }) { v -> look { copy(visualizerColor = v) } }
        }
        if (p.visualizerColor == VisualizerColor.Custom || p.visualizerColor == VisualizerColor.Gradient) {
            add(P, "Visualizer", "Visualizer colour", "custom hex") {
                ColorRow(if (p.visualizerColor == VisualizerColor.Gradient) "From" else "Colour", p.visualizerCustom, none = "Accent") { hex -> look { copy(visualizerCustom = hex) } }
            }
        }
        if (p.visualizerColor == VisualizerColor.Gradient) {
            add(P, "Visualizer", "Gradient end", "custom hex second colour") {
                ColorRow("To", p.visualizerCustomEnd, none = "Accent") { hex -> look { copy(visualizerCustomEnd = hex) } }
            }
        }
        add(P, "Visualizer", "Bars", "count number") {
            SliderRow("Bars", p.visualizerBars.toFloat(), 16f..160f, step = 4f) { v -> look { copy(visualizerBars = v.roundToInt()) } }
        }
        add(P, "Visualizer", "Bar height", "tall reach") {
            SliderRow("Height", p.visualizerHeight, 5f..40f, label = ::pct) { v -> look { copy(visualizerHeight = v) } }
        }
        add(P, "Visualizer", "Bar width", "thick thin") {
            SliderRow("Bar width", p.barWidth, 1f..10f, step = 0.5f, label = { "%.1f".format(it).removeSuffix(".0") }) { v -> look { copy(barWidth = v) } }
        }
        add(P, "Visualizer", "Sensitivity", "loud react gain") {
            SliderRow("Sensitivity", p.visualizerSensitivity, 30f..250f, label = ::pct) { v -> look { copy(visualizerSensitivity = v) } }
        }
        add(P, "Visualizer", "Smoothing", "fall slow smooth") {
            SliderRow("Smoothing", p.visualizerSmoothing, 0f..95f, "Higher falls more slowly", label = ::pct) { v -> look { copy(visualizerSmoothing = v) } }
        }
        add(P, "Visualizer", "Mirror", "symmetric") {
            ToggleRow("Mirror", "Lows at both ends, highs in the middle", p.visualizerMirror) { v -> look { copy(visualizerMirror = v) } }
        }
        add(P, "Visualizer", "Glow", "soft light") {
            ToggleRow("Glow", "A soft light around the bars", p.visualizerGlow) { v -> look { copy(visualizerGlow = v) } }
        }
    }
    add(P, "Buttons", "Play button shape", "play pause cookie circle") {
        ShapePicker("Play button shape", p.playShape, p.waveCount, p.waveDepth) { v -> look { copy(playShape = v) } }
    }
    add(P, "Buttons", "Play button size", "big small") {
        SliderRow("Play button size", p.playSize, 48f..96f) { v -> look { copy(playSize = v) } }
    }
    add(P, "Buttons", "Turn the play button", "spin rotate") {
        ToggleRow("Turn the play button", "It slowly turns while music plays", p.playSpin) { v -> look { copy(playSpin = v) } }
    }
    add(P, "Buttons", "Shuffle and repeat", "buttons") {
        ToggleRow("Shuffle and repeat", null, p.showShuffleRepeat) { v -> look { copy(showShuffleRepeat = v) } }
    }
    add(P, "Seek bar", "Seek bar style", "progress wave line thick dots ring") {
        ChoiceRow("Style", ProgressStyle.entries, p.progress, label = { it.label }) { v -> look { copy(progress = v) } }
    }
    add(P, "Seek bar", "Times", "elapsed remaining duration") {
        ToggleRow("Times", "How far in, and how long the song is", p.showTimes) { v -> look { copy(showTimes = v) } }
    }
    add(P, "Text", "Line up", "align centre left") {
        ChoiceRow("Line up", haze.settings.TextAlign.entries, p.align, label = { it.label }) { v -> look { copy(align = v) } }
    }
    add(P, "Text", "Title size", "font big") {
        SliderRow("Title size", p.titleSize, 18f..36f) { v -> look { copy(titleSize = v) } }
    }
    add(P, "Text", "Album name", "show") {
        ToggleRow("Album name", null, p.showAlbum) { v -> look { copy(showAlbum = v) } }
    }
    add(P, "Text", "Lyrics card", "scroll down upcoming lines") {
        ToggleRow("Lyrics card", "Upcoming lines when you scroll down", p.lyricsCard) { v -> look { copy(lyricsCard = v) } }
    }
    add(P, "Start over", "Reset Now Playing", "default") {
        SettingRow("Reset Now Playing", "Back to the Halo look", Lucide.RotateCcw, onClick = { look { PlayerLook() } })
    }

    // Lyrics
    val L = SettingsSection.Lyrics
    val sources = s.lyrics.sources
    fun setSources(list: List<LyricsSource>) = app.updateSettings { it.copy(lyrics = it.lyrics.copy(sources = list)) }
    add(L, "Where from", "Spotify lyrics", "source synced") {
        ToggleRow("Spotify", "Synced lyrics for most songs", LyricsSource.Spotify in sources) { on ->
            setSources(if (on) (sources + LyricsSource.Spotify).distinct() else sources - LyricsSource.Spotify)
        }
    }
    add(L, "Where from", "LRCLIB lyrics", "source community free") {
        ToggleRow("LRCLIB", "Free community lyrics, for songs Spotify has none for", LyricsSource.Lrclib in sources) { on ->
            setSources(if (on) (sources + LyricsSource.Lrclib).distinct() else sources - LyricsSource.Lrclib)
        }
    }
    if (sources.size > 1) add(L, "Where from", "Try LRCLIB first", "order prefer") {
        ToggleRow("Try LRCLIB first", null, sources.first() == LyricsSource.Lrclib) { on -> setSources(if (on) sources.sortedBy { it != LyricsSource.Lrclib } else sources.sortedBy { it != LyricsSource.Spotify }) }
    }
    add(L, "Look", "Light up each word", "karaoke highlight word by word") {
        ToggleRow("Light up each word", "Words fill in as they're sung, where the timing allows", s.lyrics.wordHighlight) { v -> app.updateSettings { it.copy(lyrics = it.lyrics.copy(wordHighlight = v)) } }
    }
    add(L, "Look", "Shine", "glow line") {
        ToggleRow("Shine", "A soft glow on the line being sung", s.lyrics.shine) { v -> app.updateSettings { it.copy(lyrics = it.lyrics.copy(shine = v)) } }
    }
    add(L, "Look", "Text size", "font big small") {
        SliderRow("Text size", s.lyrics.fontSize, 18f..44f) { v -> app.updateSettings { it.copy(lyrics = it.lyrics.copy(fontSize = v)) } }
    }
    add(L, "Look", "Line up", "align centre left") {
        ChoiceRow("Line up", haze.settings.TextAlign.entries, s.lyrics.align, label = { it.label }) { v -> app.updateSettings { it.copy(lyrics = it.lyrics.copy(align = v)) } }
    }
    add(L, "Look", "Other lines", "dim brightness faded") {
        SliderRow("Other lines", s.lyrics.otherLines, 30f..200f, "How bright the lines not being sung are", label = ::pct) { v -> app.updateSettings { it.copy(lyrics = it.lyrics.copy(otherLines = v)) } }
    }
    add(L, "Timing", "Timing", "offset early late delay sync") {
        SliderRow(
            "Timing", s.lyrics.offsetMs.toFloat(), -2000f..2000f, "Move the lyrics if they're out of step", step = 50f,
            label = { if (it.roundToInt() == 0) "On time" else "%+.2f s".format(it / 1000f) },
        ) { v -> app.updateSettings { it.copy(lyrics = it.lyrics.copy(offsetMs = v.roundToInt())) } }
    }

    // Playback
    val B = SettingsSection.Playback
    add(B, "Sound quality", "Quality on Wi-Fi", "bitrate kbps high") {
        ChoiceRow("On Wi-Fi", Quality.entries, s.playback.quality, label = { it.label }) { v -> app.updateSettings { it.copy(playback = it.playback.copy(quality = v)) } }
    }
    add(B, "Sound quality", "Quality on mobile data", "bitrate kbps cellular 4g 5g") {
        ChoiceRow("On mobile data", Quality.entries, s.playback.mobileQuality, label = { it.label }) { v -> app.updateSettings { it.copy(playback = it.playback.copy(mobileQuality = v)) } }
    }
    add(B, "Sound", "Same loudness", "normalise normalize volume") {
        ToggleRow("Same loudness for every song", "Spotify's volume levelling", s.playback.normalise) { v -> app.updateSettings { it.copy(playback = it.playback.copy(normalise = v)) } }
    }
    add(B, "Sound", "Gapless", "pause between songs") {
        ToggleRow("Gapless", "No pause between songs", s.playback.gapless) { v -> app.updateSettings { it.copy(playback = it.playback.copy(gapless = v)) } }
    }
    add(B, "When a list ends", "Autoplay", "keep playing similar radio") {
        ToggleRow("Autoplay", "Keep playing similar songs (the DJ picks them when it's set up)", s.playback.autoplay) { v -> app.updateSettings { it.copy(playback = it.playback.copy(autoplay = v)) } }
    }

    // DJ
    val D = SettingsSection.Dj
    add(D, "AI service", "AI service", "provider groq ollama openai claude anthropic gemini mistral openrouter deepseek xai grok cerebras llm") {
        ProviderPicker(d.provider) { v -> dj { copy(provider = v) } }
    }
    add(D, "AI service", "API key", "token secret password") {
        TextRow(
            "API key", d.apiKey, if (d.provider.needsKey) "Paste your key" else "Not needed",
            if (d.provider == LlmProvider.Ollama) "Ollama needs no key" else "Stays on this phone and only goes to ${d.provider.label.substringBefore(" (")}",
            secret = true,
        ) { v -> dj { copy(apiKey = v.trim()) } }
    }
    add(D, "AI service", "Get a key", "sign up free") {
        LinkRow(
            if (d.provider == LlmProvider.Ollama) "Get Ollama" else "Get a ${d.provider.label.substringBefore(" (")} key",
            d.provider.keyUrl.removePrefix("https://"), Lucide.KeyRound, external = true,
        ) { platform.openUrl(d.provider.keyUrl) }
    }
    add(D, "AI service", "Model", "llm name version") {
        TextRow("Model", d.model, d.provider.defaultModel, "Leave empty for ${d.provider.defaultModel}") { v -> dj { copy(model = v.trim()) } }
    }
    add(D, "AI service", "Address", "url base server ollama ip") {
        TextRow(
            "Address", d.baseUrl, d.provider.defaultBaseUrl,
            if (d.provider == LlmProvider.Ollama) "Your computer's address on your Wi-Fi, with :11434/v1 at the end" else "Only for your own server; leave empty",
        ) { v -> dj { copy(baseUrl = v.trim()) } }
    }
    add(D, "How it talks", "Talking", "mode voice speak queue silent") {
        ChoiceRow("Talking", DjMode.entries, d.mode, label = { it.label }) { v -> dj { copy(mode = v) } }
    }
    add(D, "How it talks", "Name", "dj name call") {
        TextRow("Name", d.name, "Haz DJ") { v -> dj { copy(name = v.ifBlank { "DJ" }) } }
    }
    add(D, "How it talks", "Personality", "persona style character prompt") {
        TextRow("Personality", d.persona, "Warm, upbeat radio host", "How it talks and what it's like", singleLine = false) { v -> dj { copy(persona = v) } }
    }
    add(D, "How it talks", "Language", "english spanish french german") {
        TextRow("Language", d.language, "English") { v -> dj { copy(language = v.ifBlank { "English" }) } }
    }
    add(D, "How it talks", "How often it talks", "talk every song intro") {
        SliderRow("Talks before", d.talkEvery.toFloat(), 1f..6f, label = { val n = it.roundToInt(); if (n == 1) "Every song" else "Every ${ordinal(n)} song" }) { v -> dj { copy(talkEvery = v.roundToInt()) } }
    }
    add(D, "How it talks", "Longest intro", "words length short") {
        SliderRow("Longest intro", d.maxWords.toFloat(), 10f..100f, step = 5f, label = { "${it.roundToInt()} words" }) { v -> dj { copy(maxWords = v.roundToInt()) } }
    }
    add(D, "Picks", "Discovery", "new familiar favourites explore") {
        SliderRow("Discovery", d.discovery.toFloat(), 0f..100f, "Low sticks to your favourites; high finds music you haven't heard", label = { pct(it) }) { v -> dj { copy(discovery = v.roundToInt()) } }
    }
    add(D, "Picks", "Songs per set", "batch number") {
        SliderRow("Songs per set", d.batchSize.toFloat(), 2f..15f) { v -> dj { copy(batchSize = v.roundToInt()) } }
    }
    add(D, "Picks", "Explicit songs", "swearing clean") {
        ToggleRow("Explicit songs", null, d.allowExplicit) { v -> dj { copy(allowExplicit = v) } }
    }
    add(D, "Picks", "Creativity", "temperature random") {
        SliderRow("Creativity", d.temperature, 0f..1.5f, "Higher is more surprising", step = 0.05f, label = { "%.2f".format(it) }) { v -> dj { copy(temperature = v) } }
    }
    add(D, "Voice", "Voice speed", "speech rate talk out loud") {
        SliderRow("Speed", d.voiceRate, 50f..200f, "For “Talks out loud”", label = ::pct) { v -> dj { copy(voiceRate = v) } }
    }
    add(D, "Voice", "Voice pitch", "speech high low") {
        SliderRow("Pitch", d.voicePitch, 50f..200f, label = ::pct) { v -> dj { copy(voicePitch = v) } }
    }

    // Library and Home
    val Y = SettingsSection.Library
    add(Y, "Library", "Library view", "grid list") {
        ChoiceRow("View", LibraryView.entries, s.library.view, label = { if (it == LibraryView.Grid) "Grid" else "List" }) { v -> app.updateSettings { it.copy(library = it.library.copy(view = v)) } }
    }
    add(Y, "Library", "Sort by", "order recent name owner") {
        ChoiceRow("Sort by", LibrarySort.entries, s.library.sort, label = { it.label }) { v -> app.updateSettings { it.copy(library = it.library.copy(sort = v)) } }
    }
    add(Y, "Library", "Who made each playlist", "owner creator") {
        ToggleRow("Who made each playlist", null, s.library.showOwner) { v -> app.updateSettings { it.copy(library = it.library.copy(showOwner = v)) } }
    }
    add(Y, "Home", "Greeting", "good morning name") {
        ToggleRow("Greeting", "“Good morning” and your name at the top", s.home.greeting) { v -> app.updateSettings { it.copy(home = it.home.copy(greeting = v)) } }
    }
    HomeSection.entries.forEach { section ->
        add(Y, "Home", section.label, "home section show hide") {
            ToggleRow(section.label, null, section in s.home.sections) { on ->
                app.updateSettings {
                    val now = if (on) it.home.sections + section else it.home.sections - section
                    it.copy(home = it.home.copy(sections = HomeSection.entries.filter { e -> e in now }))
                }
            }
        }
    }

    // Account
    val U = SettingsSection.Account
    add(U, "Spotify", "Signed in", "account profile user premium") { AccountRow() }
    add(U, "Spotify", "Sign out", "log out leave") {
        SettingRow("Sign out", "Forget your Spotify login on this phone", Lucide.LogOut, onClick = { app.signOut() }, danger = true)
    }
    add(U, "Spotify", "Your Spotify app", "client id developer app dashboard") {
        TextRow("Your Spotify app", s.spotifyClientId, "Client ID", "Haze reads your library through it. A new one is used from the next time you sign in.") { v -> set { copy(spotifyClientId = v.trim()) } }
    }

    // About
    val O = SettingsSection.About
    add(O, "Help", "Guide", "help how manual docs") {
        LinkRow("Guide", "How everything works", Lucide.BookOpen, external = true) { platform.openUrl("$REPO/blob/main/GUIDE.md") }
    }
    add(O, "Help", "Report a problem", "bug issue feedback") {
        LinkRow("Report a problem", "On GitHub", Lucide.MessageSquareText, external = true) { platform.openUrl("$REPO/issues") }
    }
    add(O, "Help", "Source code", "github open") {
        LinkRow("Source code", "github.com/jeeplecreeple/haze", Lucide.Link, external = true) { platform.openUrl(REPO) }
    }
    add(O, "Updates", "Check for updates", "new version upgrade apk github") {
        ToggleRow("Check for updates", "Look on GitHub for a newer Haze when it opens", s.checkUpdates) { v -> set { copy(checkUpdates = v) } }
    }
    add(O, "Updates", "Check now", "new version upgrade download apk") { UpdateRow() }
    add(O, "Start over", "Run setup again", "first run welcome tour") {
        SettingRow("Run setup again", "Pick a theme, a look and the DJ again", Lucide.RefreshCw, onClick = { set { copy(setupDone = false) } })
    }
    add(O, "Credits", "Credits", "licence thanks librespot lrclib lucide inter") {
        NoteText("Music plays through librespot. Lyrics come from Spotify and LRCLIB. Icons by Lucide; text in Inter. Haze isn't made by Spotify or connected to it.")
    }
    return list
}

@Composable
private fun AccountRow() {
    val app = LocalApp.current
    val session by app.session.collectAsState()
    val user = (session as? Session.Ready)?.user
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(user?.imageUrl, Modifier.size(52.dp), hint = 52.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            HText(user?.name ?: "Not signed in", Haze.type.title, maxLines = 1)
            HText(
                listOfNotNull(if (user?.premium == true) "Spotify Premium" else if (user != null) "Spotify Free" else null, user?.country?.takeIf { it.isNotEmpty() }).joinToString(" · "),
                Haze.type.bodySmall, color = Haze.colors.muted, maxLines = 1,
            )
        }
    }
}

/** What the last look for a newer Haze found, and a way to look again or download it. */
@Composable
private fun UpdateRow() {
    val app = LocalApp.current
    val platform = LocalPlatform.current
    when (val check = app.update.collectAsState().value) {
        is UpdateCheck.Available -> SettingRow(
            if (check.download is Download.Done) "Install Haze ${check.version}" else "Update to Haze ${check.version}",
            updateDetail(app, check), Lucide.Download, onClick = { getUpdate(app, platform, check) },
            enabled = check.download !is Download.Running,
        )
        UpdateCheck.Checking -> SettingRow("Checking…", "Looking on GitHub", Lucide.RefreshCw, enabled = false)
        UpdateCheck.Newest -> SettingRow("Check again", "You have the newest Haze", Lucide.RefreshCw, onClick = { app.checkForUpdate() })
        UpdateCheck.Failed -> SettingRow("Try again", "Couldn't reach GitHub. Check your connection.", Lucide.RefreshCw, onClick = { app.checkForUpdate() })
        UpdateCheck.NotChecked -> SettingRow("Check now", "See if there's a newer Haze", Lucide.RefreshCw, onClick = { app.checkForUpdate() })
    }
}

/** A colour for each section's icon, so the list is quick to scan. */
private fun hue(section: SettingsSection): Float? = when (section) {
    SettingsSection.Appearance -> 330f
    SettingsSection.Player -> 18f
    SettingsSection.Lyrics -> 275f
    SettingsSection.Playback -> 150f
    SettingsSection.Dj -> 42f
    SettingsSection.Library -> 212f
    SettingsSection.Account -> 178f
    SettingsSection.About -> null
}

@Composable
fun SettingsScreen(ui: UiState, section: SettingsSection?) {
    val app = LocalApp.current
    val platform = LocalPlatform.current
    val c = Haze.colors
    val insets = LocalInsets.current
    val settings by app.settings.collectAsState()
    val entries = settingEntries(ui, settings)
    var query by rememberSaveable(section) { mutableStateOf("") }
    val list = rememberLazyListState()
    val title = section?.label ?: "Settings"
    val preview = section == SettingsSection.Player

    Box(Modifier.fillMaxSize()) {
        PageGlow(c.accent, height = 340.dp, strength = 0.16f)
        Column(Modifier.fillMaxSize()) {
            if (preview) {
                // Stays put while the settings under it scroll, so every change shows at once.
                Spacer(Modifier.height(insets.top + 56.dp))
                Box(Modifier.fillMaxWidth().height(250.dp).padding(top = 4.dp, bottom = 10.dp), contentAlignment = Alignment.Center) {
                    val shape = RoundedCornerShape(22.dp)
                    Box(Modifier.size(260.dp, 236.dp).drawBehind { drawCircle(softGlow(c.accent, 0.35f, center, size.minDimension * 0.6f), size.minDimension * 0.6f, center) })
                    PlayerLookPreview(settings.player, Modifier.size(114.dp, 234.dp).clip(shape).border(1.dp, c.text.copy(alpha = 0.16f), shape))
                }
            }
            LazyColumn(
                Modifier.weight(1f),
                state = list,
                contentPadding = PaddingValues(top = if (preview) 0.dp else insets.top + 56.dp, bottom = LocalBottomSpace.current + 32.dp),
            ) {
                if (!preview) item(key = "title") {
                    Column(Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 6.dp)) {
                        HText(title, Haze.type.display, maxLines = 1)
                        if (section != null) {
                            Spacer(Modifier.height(6.dp))
                            HText(section.blurb, Haze.type.body, color = c.muted)
                        }
                    }
                }
                if (section == null) {
                    item(key = "search") {
                        SearchField(query, { query = it }, "Search settings", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp))
                    }
                    if (query.isBlank()) {
                        item(key = "profile") { ProfileCard { ui.open(Route.SettingsPage(SettingsSection.Account)) } }
                        item(key = "sections") {
                            SettingsGroup(null, Modifier.padding(top = 14.dp)) {
                                SettingsSection.entries.forEach { s -> SectionRow(s) { ui.open(Route.SettingsPage(s)) } }
                            }
                        }
                        item(key = "footer") {
                            HText(
                                "Haze ${platform.appVersion}", Haze.type.caption, Modifier.fillMaxWidth().padding(top = 22.dp),
                                color = c.muted, align = TextAlign.Center,
                            )
                        }
                    } else {
                        val words = query.lowercase().split(' ').filter { it.isNotBlank() }
                        val found = entries.filter { e -> words.all { it in e.haystack } }
                        if (found.isEmpty()) item(key = "none") {
                            EmptyState(Lucide.Search, "Nothing matches “${query.trim()}”", "Try another word, like colour, lyrics or key.")
                        }
                        found.groupBy { it.section to it.group }.forEach { (where, group) ->
                            item(key = "found:${where.first.name}:${where.second}") {
                                SettingsGroup("${where.first.label} · ${where.second}") { group.forEach { it.content() } }
                            }
                        }
                    }
                } else {
                    if (section == SettingsSection.About) item(key = "hero") { AboutHero(platform.appVersion) }
                    entries.filter { it.section == section }.groupBy { it.group }.forEach { (group, items) ->
                        item(key = "group:$group") { SettingsGroup(group) { items.forEach { it.content() } } }
                    }
                }
            }
        }
        TopBar(title, preview || list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 90, onBack = { ui.back() })
    }
}

@Composable
private fun ProfileCard(onClick: () -> Unit) {
    val app = LocalApp.current
    val session by app.session.collectAsState()
    val user = (session as? Session.Ready)?.user
    val c = Haze.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(Haze.shapes.large))
            .background(c.surface).pressable(scale = 0.98f, onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(user?.imageUrl, Modifier.size(56.dp), hint = 56.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            HText(user?.name ?: "Spotify", Haze.type.title, maxLines = 1)
            Spacer(Modifier.height(2.dp))
            HText(if (user?.premium == false) "Spotify Free" else "Spotify Premium", Haze.type.bodySmall, color = c.muted, maxLines = 1)
        }
        HazeIcon(Lucide.ChevronRight, size = 20.dp, tint = c.muted)
    }
}

@Composable
private fun SectionRow(section: SettingsSection, onClick: () -> Unit) {
    val c = Haze.colors
    val tile = hue(section)?.let { hsl(it, 0.62f, if (c.dark) 0.52f else 0.56f) } ?: c.muted.copy(alpha = 0.9f)
    Row(Modifier.fillMaxWidth().rowPress(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(tile), contentAlignment = Alignment.Center) {
            HazeIcon(section.icon, size = 20.dp, tint = Color.White)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            HText(section.label, Haze.type.subtitle.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Medium), maxLines = 1)
            HText(section.blurb, Haze.type.bodySmall, color = c.muted, maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        HazeIcon(Lucide.ChevronRight, size = 20.dp, tint = c.muted)
    }
}

@Composable
private fun AboutHero(version: String) {
    val c = Haze.colors
    Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        HazeMark(Modifier.size(96.dp))
        Spacer(Modifier.height(14.dp))
        HText("Haze", Haze.type.headline)
        HText("Version $version", Haze.type.bodySmall, color = c.muted)
    }
}
