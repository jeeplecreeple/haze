package haze.player

import androidx.compose.runtime.Immutable
import haze.model.Source
import haze.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
enum class Repeat { Off, All, One }

@Immutable
data class PlayerState(
    val track: Track? = null,
    val source: Source? = null,
    /** Playing, or about to (loading with play pressed). */
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: Repeat = Repeat.Off,
    /** Songs you added with "Add to queue" / "Play next". */
    val queue: List<Track> = emptyList(),
    /** The next songs from what's playing (up to 100), in the order they'll play. */
    val upcoming: List<Track> = emptyList(),
    val upcomingCount: Int = 0,
    /** Whether there's a song to go back to. */
    val canGoBack: Boolean = false,
    /** Said once, then cleared with [PlayerController.clearMessage]. */
    val message: String? = null,
)

/** What's needed to pick up where you left off after the app restarts. */
@Serializable
data class SavedPlayback(
    val tracks: List<Track>,
    val order: List<Int>,
    val cursor: Int,
    val queue: List<Track> = emptyList(),
    val current: Track? = null,
    val positionMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Repeat = Repeat.Off,
    val source: Source? = null,
)

/**
 * The play queue, as on the desktop: a list of songs from somewhere (a playlist, an album, the DJ)
 * played in order or shuffled, with your own queue ("play next") going first.
 * All of it runs on [scope]'s thread; engine events are moved there.
 */
class PlayerController(private val engine: Engine, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state

    private var context: List<Track> = emptyList()
    private var order: List<Int> = emptyList()
    private var cursor = -1
    private val userQueue = ArrayDeque<Track>()
    private var current: Track? = null
    private var currentFromQueue = false
    private var failures = 0
    private var fetchingMore = false

    /** Called when the list runs out (autoplay, the DJ): songs to keep going with, or none to stop. */
    var onNeedMore: (suspend (PlayerState) -> List<Track>)? = null

    /** Called each time a new song starts. */
    var onTrackStarted: ((Track) -> Unit)? = null

    init {
        engine.setListener { event -> scope.launch { handle(event) } }
    }

    fun position(): Long = engine.positionMs()

    fun spectrum(out: FloatArray) = engine.spectrum(out)

    private fun handle(event: EngineEvent) {
        val track = current ?: return
        if (event.uri.isNotEmpty() && event.uri != track.uri) return
        when (event) {
            is EngineEvent.Loading -> _state.update { it.copy(buffering = true) }
            is EngineEvent.Playing -> {
                failures = 0
                _state.update { it.copy(playing = true, buffering = false) }
            }
            is EngineEvent.Paused -> _state.update { it.copy(playing = false, buffering = false) }
            is EngineEvent.Position -> _state.update { it.copy(buffering = false) }
            is EngineEvent.Preload -> peekNext()?.let { engine.preload(it.uri) }
            is EngineEvent.Ended -> advance(auto = true)
            is EngineEvent.Unavailable -> {
                failures++
                _state.update { it.copy(message = "Can't play “${track.name}”" + (event.why?.let { w -> ": $w" } ?: "")) }
                if (failures < 5) advance(auto = true) else _state.update { it.copy(playing = false, buffering = false) }
            }
            is EngineEvent.Stopped -> _state.update { it.copy(playing = false, buffering = false) }
        }
    }

    /** Plays [tracks] from [start], remembering they came from [source]. */
    fun playList(tracks: List<Track>, start: Int, source: Source?, shuffle: Boolean? = null) {
        if (tracks.isEmpty()) return
        val first = start.coerceIn(tracks.indices)
        val shuffled = shuffle ?: _state.value.shuffle
        context = tracks
        order = if (shuffled) listOf(first) + tracks.indices.filter { it != first }.shuffled() else tracks.indices.toList()
        cursor = if (shuffled) 0 else first
        _state.update { it.copy(source = source, shuffle = shuffled) }
        startCurrent(context[order[cursor]], fromQueue = false)
    }

    /** Shuffles all of [tracks] (the big shuffle button on a playlist). */
    fun shuffleList(tracks: List<Track>, source: Source?) {
        if (tracks.isEmpty()) return
        playList(tracks, tracks.indices.random(), source, shuffle = true)
    }

    private fun startCurrent(track: Track, fromQueue: Boolean, play: Boolean = true, positionMs: Long = 0) {
        current = track
        currentFromQueue = fromQueue
        engine.load(track.uri, play, positionMs)
        publish { it.copy(track = track, playing = play, buffering = true) }
        onTrackStarted?.invoke(track)
    }

    private fun publish(change: (PlayerState) -> PlayerState = { it }) {
        val ahead = if (cursor + 1 <= order.size) order.drop((cursor + 1).coerceAtLeast(0)) else emptyList()
        _state.update {
            change(it).copy(
                queue = userQueue.toList(),
                upcoming = ahead.take(100).map { i -> context[i] },
                upcomingCount = ahead.size,
                canGoBack = cursor > 0,
            )
        }
    }

    fun toggle() = if (_state.value.playing) pause() else play()

    fun play() {
        if (current == null) {
            if (context.isNotEmpty()) startCurrent(context[order[cursor.coerceAtLeast(0)]], false)
            return
        }
        engine.play()
        _state.update { it.copy(playing = true) }
    }

    fun pause() {
        engine.pause()
        _state.update { it.copy(playing = false) }
    }

    fun seek(positionMs: Long) {
        engine.seek(positionMs.coerceAtLeast(0))
    }

    fun next() = advance(auto = false)

    /** Back to the start of the song, or to the one before if you're right at the start. */
    fun previous() {
        if (engine.positionMs() > 3_000 || cursor <= 0) {
            seek(0)
            if (!_state.value.playing) play()
            return
        }
        if (currentFromQueue) current?.let { userQueue.addFirst(it) }
        cursor--
        startCurrent(context[order[cursor]], fromQueue = false)
    }

    private fun peekNext(): Track? = when {
        _state.value.repeat == Repeat.One -> current
        userQueue.isNotEmpty() -> userQueue.first()
        cursor + 1 < order.size -> context[order[cursor + 1]]
        _state.value.repeat == Repeat.All && order.isNotEmpty() -> context[order[0]]
        else -> null
    }

    private fun advance(auto: Boolean) {
        val now = current
        if (auto && _state.value.repeat == Repeat.One && now != null) {
            startCurrent(now, currentFromQueue)
            return
        }
        if (userQueue.isNotEmpty()) {
            startCurrent(userQueue.removeFirst(), fromQueue = true)
            return
        }
        if (cursor + 1 < order.size) {
            cursor++
            startCurrent(context[order[cursor]], fromQueue = false)
            return
        }
        if (_state.value.repeat == Repeat.All && order.isNotEmpty()) {
            if (_state.value.shuffle) order = order.shuffled()
            cursor = 0
            startCurrent(context[order[cursor]], fromQueue = false)
            return
        }
        val more = onNeedMore
        if (more == null || fetchingMore) {
            if (auto) {
                engine.pause()
                engine.seek(0)
            }
            _state.update { it.copy(playing = false, buffering = false) }
            return
        }
        fetchingMore = true
        _state.update { it.copy(buffering = true) }
        scope.launch {
            val extra = runCatching { more(_state.value) }.getOrElse { emptyList() }
            fetchingMore = false
            if (extra.isEmpty()) {
                _state.update { it.copy(playing = false, buffering = false) }
                return@launch
            }
            append(extra)
            cursor++
            startCurrent(context[order[cursor]], fromQueue = false)
        }
    }

    /** Adds songs to the end of what's playing (the DJ and autoplay use this). */
    fun append(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val start = context.size
        context = context + tracks
        order = order + (start until context.size)
        publish()
    }

    /** Swaps what's coming up for [tracks], keeping the current song (the DJ steering). */
    fun replaceUpcoming(tracks: List<Track>) {
        val kept = order.take(cursor + 1).map { context[it] }
        context = kept + tracks
        order = context.indices.toList()
        cursor = kept.size - 1
        publish()
    }

    fun toggleShuffle() {
        val on = !_state.value.shuffle
        val playingIndex = if (cursor in order.indices) order[cursor] else -1
        if (context.isNotEmpty()) {
            if (on) {
                val rest = context.indices.filter { it != playingIndex }.shuffled()
                order = if (playingIndex >= 0) listOf(playingIndex) + rest else rest
                cursor = if (playingIndex >= 0) 0 else -1
            } else {
                order = context.indices.toList()
                cursor = playingIndex
            }
        }
        publish { it.copy(shuffle = on) }
    }

    fun cycleRepeat() {
        val next = when (_state.value.repeat) {
            Repeat.Off -> Repeat.All
            Repeat.All -> Repeat.One
            Repeat.One -> Repeat.Off
        }
        _state.update { it.copy(repeat = next) }
    }

    fun addToQueue(track: Track) {
        userQueue.addLast(track)
        publish { it.copy(message = "Added to queue") }
    }

    fun playNext(track: Track) {
        userQueue.addFirst(track)
        publish { it.copy(message = "Playing next") }
    }

    fun removeFromQueue(index: Int) {
        if (index in userQueue.indices) userQueue.removeAt(index)
        publish()
    }

    fun clearQueue() {
        userQueue.clear()
        publish()
    }

    /** Plays a song from your queue, dropping the ones before it. */
    fun jumpToQueued(index: Int) {
        if (index !in userQueue.indices) return
        repeat(index) { userQueue.removeFirst() }
        startCurrent(userQueue.removeFirst(), fromQueue = true)
    }

    /** Plays a song from further down the list, skipping the ones before it. */
    fun jumpToUpcoming(index: Int) {
        val target = cursor + 1 + index
        if (target !in order.indices) return
        cursor = target
        startCurrent(context[order[cursor]], fromQueue = false)
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    fun say(message: String) = _state.update { it.copy(message = message) }

    fun saved(): SavedPlayback? {
        val track = current ?: return null
        // Keep the file small: the songs around the current one are what matter.
        val keep = 500
        if (context.size <= keep) {
            return SavedPlayback(context, order, cursor, userQueue.toList(), track, engine.positionMs(), _state.value.shuffle, _state.value.repeat, _state.value.source)
        }
        val window = order.drop(cursor.coerceAtLeast(0)).take(keep)
        val tracks = window.map { context[it] }
        return SavedPlayback(tracks, tracks.indices.toList(), 0, userQueue.toList(), track, engine.positionMs(), _state.value.shuffle, _state.value.repeat, _state.value.source)
    }

    /** Puts back a saved queue, paused at where it was. */
    fun restore(saved: SavedPlayback) {
        if (saved.tracks.isEmpty() && saved.current == null) return
        context = saved.tracks
        order = saved.order.filter { it in context.indices }.ifEmpty { context.indices.toList() }
        cursor = saved.cursor.coerceIn(-1, order.size - 1)
        userQueue.clear()
        userQueue.addAll(saved.queue)
        _state.update { it.copy(shuffle = saved.shuffle, repeat = saved.repeat, source = saved.source) }
        val track = saved.current ?: context.getOrNull(order.getOrNull(cursor) ?: -1) ?: return
        startCurrent(track, fromQueue = false, play = false, positionMs = saved.positionMs)
        _state.update { it.copy(buffering = false) }
    }
}
