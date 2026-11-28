package haze.settings

import kotlinx.serialization.Serializable

/** Everything you can change in Haze for Android. Saved as JSON; unknown or missing keys fall back to these defaults. */
@Serializable
data class Settings(
    val theme: String = "haze",
    /** Tint the accent colour from the playing song's cover. */
    val accentFromCover: Boolean = true,
    /** A colour of your own for buttons and highlights ("#rrggbb"); empty for the theme's. */
    val accent: String = "",
    /** Android 12+: take the accent from your wallpaper (Material You). */
    val materialYou: Boolean = false,
    /** Frosted-glass panels (blurs what's behind them where the phone supports it). */
    val glass: Boolean = true,
    /** Rounder or squarer corners everywhere, 0-100. */
    val roundness: Float = 60f,
    val player: PlayerLook = PlayerLook(),
    val playback: PlaybackPrefs = PlaybackPrefs(),
    val lyrics: LyricsPrefs = LyricsPrefs(),
    val dj: DjConfig = DjConfig(),
    val library: LibraryPrefs = LibraryPrefs(),
    val home: HomePrefs = HomePrefs(),
    /** Your own Spotify developer app for the Web API (optional; see the guide). */
    val spotifyClientId: String = "",
    val setupDone: Boolean = false,
    /** Look on GitHub for a newer Haze when it opens. */
    val checkUpdates: Boolean = true,
    /** The update you said "Later" to, so Home stops offering it. */
    val skippedUpdate: String = "",
)

@Serializable
enum class CoverShape(val label: String) {
    Cookie("Cookie"), Circle("Circle"), Flower("Flower"), Burst("Burst"),
    Hexagon("Hexagon"), Squircle("Squircle"), Rounded("Rounded"), Square("Square"),
}

@Serializable
enum class Visualizer(val label: String) {
    Ring("Ring of bars"), RingWave("Ring wave"), Dots("Ring of dots"), Spikes("Spiky ring"),
    Bars("Bars underneath"), Wave("Wave underneath"), Off("Off");

    val isRing: Boolean get() = this == Ring || this == RingWave || this == Dots || this == Spikes
    val isUnder: Boolean get() = this == Bars || this == Wave
}

@Serializable
enum class VisualizerColor(val label: String) {
    Accent("Accent"), Cover("Cover"), Rainbow("Rainbow"), Gradient("Gradient"), Text("Text"), Custom("Custom"),
}

@Serializable
enum class ProgressStyle(val label: String) {
    Wave("Wave"), Line("Thin line"), Thick("Thick bar"), Dots("Dots"), Ring("Ring around the cover"), Hidden("Hidden"),
}

@Serializable
enum class PlayerBackground(val label: String) {
    Blur("Blurred cover"), Glow("Soft glow"), Gradient("Cover gradient"), Theme("Theme colour"),
}

@Serializable
enum class TextAlign(val label: String) { Center("Centre"), Left("Left") }

/** The Now Playing screen, as on the desktop (Settings > Player there). */
@Serializable
data class PlayerLook(
    val background: PlayerBackground = PlayerBackground.Blur,
    val coverShape: CoverShape = CoverShape.Cookie,
    /** Cover width as a share of the screen, 40-95 percent. */
    val coverSize: Float = 74f,
    val spin: Boolean = false,
    val spinSpeed: Float = 4f,
    val waveDepth: Float = 45f,
    val waveCount: Int = 12,
    /** How much the cover swells on the beat, 0-100. */
    val pulse: Float = 0f,
    val coverBorder: Float = 0f,
    val visualizer: Visualizer = Visualizer.Ring,
    val visualizerColor: VisualizerColor = VisualizerColor.Accent,
    val visualizerCustom: String = "",
    val visualizerCustomEnd: String = "",
    val visualizerBars: Int = 72,
    val visualizerHeight: Float = 22f,
    val visualizerSensitivity: Float = 100f,
    val visualizerSmoothing: Float = 60f,
    val visualizerMirror: Boolean = true,
    val visualizerGlow: Boolean = true,
    val barWidth: Float = 4f,
    val playShape: CoverShape = CoverShape.Cookie,
    val playSize: Float = 72f,
    val playSpin: Boolean = true,
    val progress: ProgressStyle = ProgressStyle.Wave,
    val showTimes: Boolean = true,
    val showShuffleRepeat: Boolean = true,
    val showAlbum: Boolean = true,
    /** A card of upcoming lyric lines under the controls. */
    val lyricsCard: Boolean = true,
    val titleSize: Float = 26f,
    val align: TextAlign = TextAlign.Left,
) {
    companion object {
        val PRESETS = listOf("Halo", "Vinyl", "Minimal", "Studio", "Bloom", "Pulse", "Neon", "Sunburst")

        /** The same looks as the desktop app's presets. */
        fun preset(name: String): PlayerLook {
            val base = PlayerLook()
            return when (name) {
                "Vinyl" -> base.copy(
                    coverShape = CoverShape.Circle, spin = true, visualizer = Visualizer.RingWave,
                    visualizerColor = VisualizerColor.Cover, playShape = CoverShape.Circle, playSpin = false,
                    progress = ProgressStyle.Line,
                )
                "Minimal" -> base.copy(
                    coverShape = CoverShape.Rounded, visualizer = Visualizer.Off, playShape = CoverShape.Circle,
                    playSpin = false, playSize = 60f, progress = ProgressStyle.Line, lyricsCard = false,
                    background = PlayerBackground.Glow, titleSize = 22f, coverSize = 84f,
                )
                "Studio" -> base.copy(
                    coverShape = CoverShape.Square, visualizer = Visualizer.Bars, visualizerBars = 48,
                    visualizerColor = VisualizerColor.Text, visualizerGlow = false, playShape = CoverShape.Squircle,
                    playSpin = false, progress = ProgressStyle.Thick, align = TextAlign.Left, coverSize = 82f,
                )
                "Bloom" -> base.copy(
                    coverShape = CoverShape.Flower, waveCount = 8, waveDepth = 55f, visualizer = Visualizer.Ring,
                    visualizerColor = VisualizerColor.Rainbow, visualizerBars = 96, playShape = CoverShape.Flower,
                    progress = ProgressStyle.Dots,
                )
                "Pulse" -> base.copy(
                    coverShape = CoverShape.Circle, pulse = 60f, visualizer = Visualizer.Dots,
                    visualizerColor = VisualizerColor.Gradient, visualizerBars = 60, barWidth = 5f,
                    playShape = CoverShape.Circle, playSpin = false, progress = ProgressStyle.Ring,
                )
                "Neon" -> base.copy(
                    coverShape = CoverShape.Hexagon, coverBorder = 3f, visualizer = Visualizer.Spikes,
                    visualizerColor = VisualizerColor.Gradient, visualizerCustom = "#ff3df0",
                    visualizerCustomEnd = "#3dd8ff", visualizerBars = 90, visualizerHeight = 26f,
                    playShape = CoverShape.Hexagon, playSpin = false, progress = ProgressStyle.Thick,
                    background = PlayerBackground.Glow,
                )
                "Sunburst" -> base.copy(
                    coverShape = CoverShape.Burst, waveCount = 16, waveDepth = 60f, spin = true, spinSpeed = 2f,
                    pulse = 35f, visualizer = Visualizer.Spikes, visualizerColor = VisualizerColor.Rainbow,
                    visualizerBars = 120, playShape = CoverShape.Burst, progress = ProgressStyle.Dots,
                )
                else -> base
            }
        }
    }
}

@Serializable
enum class Quality(val label: String, val kbps: Int) {
    Low("Low · 96 kbit/s", 96), Normal("Normal · 160 kbit/s", 160), High("High · 320 kbit/s", 320),
}

@Serializable
data class PlaybackPrefs(
    val quality: Quality = Quality.High,
    /** Used instead of [quality] on mobile data. */
    val mobileQuality: Quality = Quality.Normal,
    val normalise: Boolean = false,
    val gapless: Boolean = true,
    /** Keep playing similar music when a list ends (asks the DJ when it's set up). */
    val autoplay: Boolean = false,
)

@Serializable
enum class LyricsSource(val label: String) { Spotify("Spotify"), Lrclib("LRCLIB") }

@Serializable
data class LyricsPrefs(
    val sources: List<LyricsSource> = listOf(LyricsSource.Spotify, LyricsSource.Lrclib),
    /** Light up each word as it's sung, not just the line. */
    val wordHighlight: Boolean = true,
    val fontSize: Float = 30f,
    val align: TextAlign = TextAlign.Left,
    /** Shift lyrics earlier (negative) or later (positive), in milliseconds. */
    val offsetMs: Int = 0,
    /** How bright the lines that aren't being sung are, 30-200 percent. */
    val otherLines: Float = 100f,
    val shine: Boolean = true,
)

@Serializable
enum class LibraryView { Grid, List }

@Serializable
enum class LibrarySort(val label: String) { Recent("Recently added"), Name("Name"), Owner("Owner") }

@Serializable
data class LibraryPrefs(
    val view: LibraryView = LibraryView.List,
    val sort: LibrarySort = LibrarySort.Recent,
    val showOwner: Boolean = true,
)

@Serializable
enum class HomeSection(val label: String) {
    Shortcuts("Jump back in"), Dj("Your DJ"), Playlists("Your playlists"), TopTracks("On repeat"), TopArtists("Your artists"),
}

@Serializable
data class HomePrefs(
    val sections: List<HomeSection> = HomeSection.entries.toList(),
    val greeting: Boolean = true,
)

@Serializable
enum class DjMode(val label: String) { Queue("Only picks songs"), Talk("Talks (on screen)"), Voice("Talks out loud") }

@Serializable
enum class LlmProvider(val label: String, val defaultModel: String, val defaultBaseUrl: String, val needsKey: Boolean = true) {
    Groq("Groq (free tier)", "openai/gpt-oss-120b", "https://api.groq.com/openai/v1"),
    Ollama("Ollama (your computer)", "llama3.2", "http://192.168.1.2:11434/v1", needsKey = false),
    OpenAI("OpenAI / compatible", "gpt-4o-mini", "https://api.openai.com/v1", needsKey = false),
    Anthropic("Anthropic (Claude)", "claude-opus-5-5", "https://api.anthropic.com/v1"),
    Gemini("Google Gemini", "gemini-3.5-flash", "https://generativelanguage.googleapis.com/v1beta"),
    Mistral("Mistral", "mistral-small-latest", "https://api.mistral.ai/v1"),
    OpenRouter("OpenRouter", "openrouter/free", "https://openrouter.ai/api/v1"),
    DeepSeek("DeepSeek", "deepseek-chat", "https://api.deepseek.com"),
    Xai("xAI (Grok)", "grok-4-1-fast-non-reasoning", "https://api.x.ai/v1"),
    Cerebras("Cerebras", "gpt-oss-120b", "https://api.cerebras.ai/v1"),
}

/** Where to get a key for [this] (for Ollama, the app itself). The same pages as the guide. */
val LlmProvider.keyUrl: String
    get() = when (this) {
        LlmProvider.Groq -> "https://console.groq.com/keys"
        LlmProvider.Ollama -> "https://ollama.com"
        LlmProvider.OpenAI -> "https://platform.openai.com/api-keys"
        LlmProvider.Anthropic -> "https://console.anthropic.com/settings/keys"
        LlmProvider.Gemini -> "https://aistudio.google.com/apikey"
        LlmProvider.Mistral -> "https://console.mistral.ai/api-keys"
        LlmProvider.OpenRouter -> "https://openrouter.ai/keys"
        LlmProvider.DeepSeek -> "https://platform.deepseek.com/api_keys"
        LlmProvider.Xai -> "https://console.x.ai"
        LlmProvider.Cerebras -> "https://cloud.cerebras.ai"
    }

/** The AI DJ, as on the desktop. */
@Serializable
data class DjConfig(
    val provider: LlmProvider = LlmProvider.Groq,
    /** Empty for the provider's default model. */
    val model: String = "",
    /** Empty for the provider's usual address. */
    val baseUrl: String = "",
    val apiKey: String = "",
    val mode: DjMode = DjMode.Talk,
    val name: String = "Haz DJ",
    val persona: String = "Warm, upbeat late-night radio host. Knows music history and loves a good segue.",
    val batchSize: Int = 5,
    val talkEvery: Int = 2,
    val maxWords: Int = 45,
    val discovery: Int = 40,
    val allowExplicit: Boolean = true,
    val language: String = "English",
    val temperature: Float = 0.9f,
    /** Speech rate and pitch for the voice mode, 50-200 percent. */
    val voiceRate: Float = 100f,
    val voicePitch: Float = 100f,
) {
    fun modelOrDefault(): String = model.trim().ifEmpty { provider.defaultModel }
    fun baseUrlOrDefault(): String = baseUrl.trim().trimEnd('/').ifEmpty { provider.defaultBaseUrl }
    val ready: Boolean get() = !provider.needsKey || apiKey.isNotBlank()
}
