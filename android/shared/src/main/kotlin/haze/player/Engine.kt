package haze.player

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/** What the playback engine tells the player. Events can arrive on any thread. */
sealed interface EngineEvent {
    val uri: String

    data class Loading(override val uri: String) : EngineEvent
    data class Playing(override val uri: String, val positionMs: Long) : EngineEvent
    data class Paused(override val uri: String, val positionMs: Long) : EngineEvent
    /** A seek landed. */
    data class Position(override val uri: String, val positionMs: Long) : EngineEvent
    /** The song is nearly over: a good moment to get the next one ready. */
    data class Preload(override val uri: String) : EngineEvent
    data class Ended(override val uri: String) : EngineEvent
    data class Unavailable(override val uri: String, val why: String?) : EngineEvent
    data class Stopped(override val uri: String = "") : EngineEvent
}

/** Plays songs by their Spotify link. The real one is librespot on the phone; the previews use [DemoEngine]. */
interface Engine {
    fun setListener(listener: (EngineEvent) -> Unit)
    fun load(uri: String, play: Boolean, positionMs: Long)
    fun preload(uri: String)
    fun play()
    fun pause()
    fun seek(positionMs: Long)
    fun stop()

    /** How far into the song you are hearing right now, in ms. Cheap enough to call every frame. */
    fun positionMs(): Long

    /** Fills [out] with how loud each frequency band is right now (0-1, low to high), for the visualizer. */
    fun spectrum(out: FloatArray)

    fun configure(bitrate: Int, normalise: Boolean, gapless: Boolean)

    /** 0-1; the DJ turns the music down while it talks. */
    fun setVolume(volume: Float)
}

/**
 * Pretends to play: a clock that runs while "playing" and a spectrum that moves like music
 * (a kick drum on the beat, a melody wandering above it). Used by the previews and demo mode.
 */
class DemoEngine(private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) : Engine {
    private var listener: (EngineEvent) -> Unit = {}
    private var uri = ""
    private var playing = false
    private var base = 0L
    private var startedAt = 0L
    var durationOf: (String) -> Long = { 210_000L }

    /** For still pictures: freeze time at this position (and this moment of the beat). */
    var frozenAt: Long? = null

    override fun setListener(listener: (EngineEvent) -> Unit) {
        this.listener = listener
    }

    override fun load(uri: String, play: Boolean, positionMs: Long) {
        this.uri = uri
        base = positionMs
        startedAt = clock()
        playing = play
        listener(EngineEvent.Loading(uri))
        listener(if (play) EngineEvent.Playing(uri, positionMs) else EngineEvent.Paused(uri, positionMs))
    }

    override fun preload(uri: String) {}

    override fun play() {
        if (playing || uri.isEmpty()) return
        startedAt = clock()
        playing = true
        listener(EngineEvent.Playing(uri, base))
    }

    override fun pause() {
        if (!playing) return
        base = positionMs()
        playing = false
        listener(EngineEvent.Paused(uri, base))
    }

    override fun seek(positionMs: Long) {
        base = positionMs
        startedAt = clock()
        listener(EngineEvent.Position(uri, positionMs))
    }

    override fun stop() {
        playing = false
        base = 0
        listener(EngineEvent.Stopped(uri))
    }

    override fun positionMs(): Long {
        frozenAt?.let { return it }
        val pos = if (playing) base + (clock() - startedAt) else base
        val duration = durationOf(uri)
        if (playing && pos >= duration) {
            playing = false
            base = duration
            listener(EngineEvent.Ended(uri))
        }
        return pos.coerceAtMost(duration)
    }

    override fun spectrum(out: FloatArray) {
        val t = (frozenAt ?: if (playing) positionMs() else base) / 1000.0
        val beat = (t * 2.0) % 1.0 // 120 bpm
        val kick = exp(-beat * 9.0).toFloat()
        val n = out.size
        for (i in 0 until n) {
            val f = i / (n - 1f).coerceAtLeast(1f)
            val body = 0.55f * (1f - f) + 0.15f
            val melody = 0.35f * abs(sin(t * 1.7 + f * 9.0 + sin(t * 0.6) * 2.0)).toFloat()
            val shimmer = 0.18f * abs(sin(t * 7.3 + i * 1.91)).toFloat() * f
            val k = kick * (1f - f).let { it * it }
            val level = (body * (0.6f + 0.4f * kick) + melody * (0.4f + 0.6f * f) + shimmer + k * 0.5f) * if (playing || frozenAt != null) 1f else 0f
            out[i] = level.coerceIn(0f, 1f)
        }
    }

    override fun configure(bitrate: Int, normalise: Boolean, gapless: Boolean) {}

    override fun setVolume(volume: Float) {}
}
