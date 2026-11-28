package haze.dj

import androidx.compose.runtime.Immutable
import haze.data.MusicSource
import haze.model.HazeJson
import haze.model.Source
import haze.model.Track
import haze.player.PlayerController
import haze.settings.DjConfig
import haze.settings.DjMode
import haze.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** What the DJ knows about you when it plans the next few songs. */
data class DjContext(
    val nowPlaying: Track? = null,
    val history: List<Track> = emptyList(),
    val upNext: List<Track> = emptyList(),
    val topTracks: List<Track> = emptyList(),
    val topArtists: List<String> = emptyList(),
    /** What you asked for, e.g. "rainy day indie" (may be empty). */
    val request: String = "",
    /** The first set of a session gets an opening line. */
    val opening: Boolean = false,
)

private fun describe(t: Track) = "${t.name} - ${t.artistLine}"

/** The same instructions as the desktop DJ. */
fun systemPrompt(config: DjConfig): String = buildString {
    append("You are ${config.name}, a radio DJ inside a music player. Persona: ${config.persona}\n")
    append("You pick songs that flow well together and fit the listener's taste and request.\n")
    append("Only pick real songs that exist on Spotify; give the exact song title and main artist.\n")
    append("Discovery level ${config.discovery}/100: at 0 stick to the listener's favourites, at 100 pick songs they have probably never heard but will like.\n")
    if (!config.allowExplicit) append("Never pick songs with explicit lyrics.\n")
    when (config.mode) {
        DjMode.Queue -> append("Do not write any commentary. Leave opener and intro out.\n")
        DjMode.Talk, DjMode.Voice -> {
            append("Write short intros in ${config.language}, at most ${config.maxWords} words each, like a real radio host: a fact, a story or a segue, never a list. Don't invent facts you are unsure of. ")
            if (config.mode == DjMode.Voice) append("Intros are read aloud by a speech engine, so no emoji, hashtags or markdown.")
            append("\n")
        }
    }
    append("Reply with only a JSON object: {\"opener\": string or null, \"tracks\": [{\"title\": string, \"artist\": string, \"intro\": string or null}]}")
}

fun userPrompt(config: DjConfig, ctx: DjContext): String = buildString {
    fun list(title: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        append("$title:\n")
        tracks.forEach { append("- ${describe(it)}\n") }
    }
    ctx.nowPlaying?.let { append("Now playing: ${describe(it)}\n") }
    list("Recently played (oldest first)", ctx.history)
    list("Already queued", ctx.upNext)
    list("Listener's current favourite tracks", ctx.topTracks)
    if (ctx.topArtists.isNotEmpty()) append("Listener's favourite artists: ${ctx.topArtists.joinToString("; ")}\n")
    val request = ctx.request.trim()
    if (request.isNotEmpty()) append("The listener asked for: $request\n")
    append("\nPick the next ${config.batchSize.coerceIn(1, 20)} songs. Don't repeat anything listed above.\n")
    if (config.mode != DjMode.Queue) {
        val every = config.talkEvery.coerceAtLeast(1)
        if (every == 1) append("Give every song an intro.\n")
        else append("Give an intro to every ${every}th song only (the 1st, then every ${every}th); null for the rest.\n")
        if (ctx.opening) append("Also write an opener welcoming the listener to the set.\n")
    }
}

@Serializable
data class RawPick(val title: String = "", val artist: String = "", val intro: String? = null)

@Serializable
data class RawSet(val opener: String? = null, val tracks: List<RawPick> = emptyList())

/** Finds the JSON in a reply, even with code fences or chatter around it. */
fun parseSet(text: String): RawSet {
    val start = text.indexOf('{')
    val end = text.lastIndexOf('}')
    if (start < 0 || end <= start) throw LlmError("The DJ's reply had no song list in it")
    return runCatching { HazeJson.decodeFromString<RawSet>(text.substring(start, end + 1)) }
        .getOrElse { throw LlmError("The DJ's reply wasn't readable: ${it.message?.take(120)}") }
}

private fun clean(s: String?): String? = s?.trim()?.takeIf { it.isNotEmpty() && it != "null" }

data class DjSet(val opener: String?, val tracks: List<Pair<Track, String?>>, val missed: List<String>)

suspend fun planSet(llm: DjBrain, source: MusicSource, config: DjConfig, ctx: DjContext): DjSet {
    val raw = parseSet(llm.complete(config, systemPrompt(config), userPrompt(config, ctx)))
    val seen = (ctx.history + ctx.upNext + listOfNotNull(ctx.nowPlaying)).map { it.id }.toMutableSet()
    val talk = config.mode != DjMode.Queue
    val picks = mutableListOf<Pair<Track, String?>>()
    val missed = mutableListOf<String>()
    for (pick in raw.tracks.take(config.batchSize.coerceIn(1, 20))) {
        val track = runCatching { source.findTrack(pick.title, pick.artist) }.getOrNull()
        if (track != null && (config.allowExplicit || !track.explicit) && seen.add(track.id)) {
            picks += track to if (talk) clean(pick.intro) else null
        } else {
            missed += "${pick.title} - ${pick.artist}"
        }
    }
    if (picks.isEmpty()) throw LlmError("The DJ's picks couldn't be found on Spotify. Try again or ask for something else.")
    return DjSet(if (talk && ctx.opening) clean(raw.opener) else null, picks, missed)
}

/** Reads the DJ's lines aloud (the phone's text-to-speech). */
interface Speech {
    val available: Boolean
    fun speak(text: String, rate: Float, pitch: Float, onDone: () -> Unit)
    fun stop()
}

@Immutable
data class DjLine(val text: String, val track: Track?, val at: Long)

@Immutable
data class DjState(
    val on: Boolean = false,
    val thinking: Boolean = false,
    val speaking: Boolean = false,
    val request: String = "",
    /** The line on screen now, and the song it introduces. */
    val line: DjLine? = null,
    val lines: List<DjLine> = emptyList(),
    val picks: List<Track> = emptyList(),
    val error: String? = null,
)

/** Runs a DJ session: plans sets, queues them, and says the intros at the right songs. */
class DjController(
    private val scope: CoroutineScope,
    private val settings: StateFlow<Settings>,
    private val source: () -> MusicSource,
    private val player: PlayerController,
    private val llm: DjBrain,
    private val speech: Speech?,
    private val duck: (Boolean) -> Unit,
) {
    private val _state = MutableStateFlow(DjState())
    val state: StateFlow<DjState> = _state

    private val intros = mutableMapOf<String, String>()
    private val history = ArrayDeque<Track>()
    private var taste: Triple<List<Track>, List<String>, List<Track>>? = null
    private var planning: Job? = null
    private var lineTimer: Job? = null

    val config: DjConfig get() = settings.value.dj

    /** Starts a set: plans the first songs and plays them. */
    fun start(request: String = _state.value.request) {
        planning?.cancel()
        _state.update { it.copy(on = true, thinking = true, error = null, request = request) }
        planning = scope.launch {
            runCatching { plan(opening = true) }
                .onSuccess { set ->
                    player.playList(set.tracks.map { it.first }, 0, Source.Dj(config.name), shuffle = false)
                    _state.update { it.copy(thinking = false, picks = set.tracks.map { p -> p.first }) }
                    set.opener?.let { say(it, null) }
                }
                .onFailure { e -> _state.update { it.copy(thinking = false, on = false, error = e.message ?: "The DJ couldn't start") } }
        }
    }

    fun stop() {
        planning?.cancel()
        speech?.stop()
        duck(false)
        _state.update { it.copy(on = false, thinking = false, speaking = false, line = null) }
    }

    /** "More upbeat", "90s only"...: replans what's coming up. */
    fun steer(request: String) {
        if (!_state.value.on || player.state.value.source !is Source.Dj) {
            start(request)
            return
        }
        planning?.cancel()
        _state.update { it.copy(request = request, thinking = true, error = null) }
        planning = scope.launch {
            runCatching { plan(opening = false, includeQueued = false) }
                .onSuccess { set ->
                    player.replaceUpcoming(set.tracks.map { it.first })
                    _state.update { it.copy(thinking = false, picks = set.tracks.map { p -> p.first }) }
                    player.say("${config.name} changed what's coming up")
                }
                .onFailure { e -> _state.update { it.copy(thinking = false, error = e.message) } }
        }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    /** Called by the player when a song starts. */
    fun onTrackStarted(track: Track) {
        history.addLast(track)
        while (history.size > 20) history.removeFirst()
        if (!_state.value.on || player.state.value.source !is Source.Dj) return
        intros.remove(track.id)?.let { say(it, track) }
        // Plan the next set before this one runs out, so there's no gap.
        if (player.state.value.upcomingCount <= 1 && planning?.isActive != true) {
            planning = scope.launch {
                _state.update { it.copy(thinking = true) }
                runCatching { plan(opening = false) }
                    .onSuccess { set ->
                        player.append(set.tracks.map { it.first })
                        _state.update { it.copy(thinking = false, picks = (it.picks + set.tracks.map { p -> p.first }).takeLast(40)) }
                    }
                    .onFailure { e -> _state.update { it.copy(thinking = false, error = e.message) } }
            }
        }
    }

    /** For autoplay: songs to keep going with when a list ends (empty if the DJ isn't set up). */
    suspend fun continueFrom(): List<Track> {
        if (!config.ready) return emptyList()
        return runCatching { plan(opening = false) }.getOrNull()?.tracks?.map { it.first }.orEmpty()
    }

    private suspend fun plan(opening: Boolean, includeQueued: Boolean = true): DjSet {
        val src = source()
        val (top, artists, recent) = taste ?: run {
            val t = runCatching { src.topTracks().take(15) }.getOrDefault(emptyList())
            val a = runCatching { src.topArtists().take(10).map { a -> if (a.genres.isEmpty()) a.name else "${a.name} (${a.genres.take(3).joinToString()})" } }.getOrDefault(emptyList())
            val r = runCatching { src.recentTracks().take(10).reversed() }.getOrDefault(emptyList())
            Triple(t, a, r).also { taste = it }
        }
        val ps = player.state.value
        val ctx = DjContext(
            nowPlaying = ps.track,
            history = (recent + history).distinctBy { it.id }.takeLast(20),
            upNext = if (includeQueued) (ps.queue + ps.upcoming).take(20) else ps.queue,
            topTracks = top,
            topArtists = artists,
            request = _state.value.request,
            opening = opening,
        )
        val set = planSet(llm, src, config, ctx)
        set.tracks.forEach { (track, intro) -> if (intro != null) intros[track.id] = intro }
        return set
    }

    private fun say(text: String, track: Track?) {
        val line = DjLine(text, track, System.currentTimeMillis())
        _state.update { it.copy(line = line, lines = (it.lines + line).takeLast(30)) }
        lineTimer?.cancel()
        val c = config
        if (c.mode == DjMode.Voice && speech?.available == true) {
            duck(true)
            _state.update { it.copy(speaking = true) }
            speech.speak(text, c.voiceRate / 100f, c.voicePitch / 100f) {
                scope.launch {
                    duck(false)
                    _state.update { it.copy(speaking = false) }
                    hideLineLater(4_000)
                }
            }
        } else {
            hideLineLater(14_000)
        }
    }

    private fun hideLineLater(ms: Long) {
        lineTimer?.cancel()
        lineTimer = scope.launch {
            delay(ms)
            _state.update { it.copy(line = null) }
        }
    }
}
