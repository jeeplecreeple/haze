package haze.android

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import haze.core.Native
import haze.model.HazeJson
import haze.model.Track
import haze.player.Engine
import haze.player.EngineEvent
import haze.spotify.SpotifyCore
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.math.max

/**
 * The real player: the Rust engine (librespot) decodes, this plays its sound through an
 * AudioTrack, turns its events into [EngineEvent]s on the main thread, and keeps the position
 * in step with what you actually hear (the decoder runs a little ahead of the speaker).
 */
class NativeEngine(context: Context) : Engine, SpotifyCore {
    private val main = Handler(Looper.getMainLooper())
    private var listener: (EngineEvent) -> Unit = {}
    private val commands = Executors.newSingleThreadExecutor { r -> Thread(r, "haze-commands") }
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    // Where the song is: [basePos] was heard at [baseAt] (elapsed realtime), and it moves on while playing.
    @Volatile private var basePos = 0L
    @Volatile private var baseAt = 0L
    @Volatile private var playing = false
    @Volatile private var anchorPending = false
    @Volatile private var volume = 1f
    @Volatile private var duck = 1f

    /** Asks the app to pause (true) or resume (false) when another app takes or gives back the sound. */
    var onInterrupt: (pause: Boolean) -> Unit = {}
    private var resumeOnGain = false

    private val rate = 44_100
    private val track: AudioTrack
    private val lock = Object()
    private var framesWritten = 0L
    private var generation = 0

    init {
        val problem = Native.init(File(context.cacheDir, "spotify").absolutePath)
        if (problem.isNotEmpty()) throw IllegalStateException(problem)
        val minBuffer = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(max(minBuffer * 2, rate * 4 / 4)) // about a quarter of a second
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        thread(name = "haze-audio", isDaemon = true) { audioLoop() }
        thread(name = "haze-events", isDaemon = true) { eventLoop() }
    }

    // ---- Sound ----

    private fun audioLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val buffer = ByteBuffer.allocateDirect(16_384).order(ByteOrder.nativeOrder())
        while (true) {
            buffer.clear()
            val n = runCatching { Native.read(buffer, 100) }.getOrDefault(0)
            if (n <= 0) continue
            val gen = synchronized(lock) { generation }
            if (playing && track.playState != AudioTrack.PLAYSTATE_PLAYING) runCatching { track.play() }
            buffer.limit(n)
            while (buffer.hasRemaining()) {
                val wrote = track.write(buffer, buffer.remaining(), AudioTrack.WRITE_BLOCKING)
                if (wrote <= 0) break
                synchronized(lock) {
                    if (generation != gen) {
                        // Flushed (a seek or a new song) while this was waiting: drop the old sound.
                        buffer.position(buffer.limit())
                    } else framesWritten += wrote / 4
                }
            }
            if (anchorPending) {
                // The first sound after a load or seek: the song starts when it reaches the speaker.
                anchorPending = false
                baseAt = SystemClock.elapsedRealtime() + queuedMs()
            }
        }
    }

    /** Sound handed to the speaker but not heard yet, in milliseconds. */
    private fun queuedMs(): Long = synchronized(lock) {
        val head = track.playbackHeadPosition.toLong() and 0xffffffffL
        max(framesWritten - head, 0L) * 1000L / rate
    }

    private fun flushAudio() = synchronized(lock) {
        generation++
        runCatching {
            track.pause()
            track.flush()
        }
        framesWritten = 0
    }

    private fun applyVolume() {
        runCatching { track.setVolume(volume * duck) }
    }

    // ---- Events ----

    private fun eventLoop() {
        while (true) {
            val json = runCatching { Native.nextEvent(1000) }.getOrNull() ?: continue
            val o: JsonObject = runCatching { HazeJson.parseToJsonElement(json).jsonObject }.getOrNull() ?: continue
            val uri = o["uri"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val pos = o["pos"]?.jsonPrimitive?.longOrNull
            val buffered = o["buf"]?.jsonPrimitive?.longOrNull ?: 0L
            fun mark(isPlaying: Boolean) {
                if (pos != null) {
                    basePos = max(pos - buffered - queuedMs(), 0L)
                    baseAt = SystemClock.elapsedRealtime()
                }
                playing = isPlaying
            }
            val event = when (o["type"]?.jsonPrimitive?.contentOrNull) {
                "loading" -> EngineEvent.Loading(uri)
                "playing" -> {
                    mark(true)
                    main.post { requestFocus() }
                    EngineEvent.Playing(uri, positionMs())
                }
                "paused" -> {
                    mark(false)
                    EngineEvent.Paused(uri, positionMs())
                }
                "position" -> {
                    mark(playing)
                    EngineEvent.Position(uri, positionMs())
                }
                "preload" -> EngineEvent.Preload(uri)
                "end" -> EngineEvent.Ended(uri)
                "unavailable" -> EngineEvent.Unavailable(uri, o["why"]?.jsonPrimitive?.contentOrNull)
                "stopped" -> {
                    playing = false
                    EngineEvent.Stopped(uri)
                }
                else -> null
            } ?: continue
            main.post { listener(event) }
        }
    }

    // ---- Engine ----

    override fun setListener(listener: (EngineEvent) -> Unit) {
        this.listener = listener
    }

    override fun load(uri: String, play: Boolean, positionMs: Long) {
        flushAudio()
        basePos = positionMs
        baseAt = SystemClock.elapsedRealtime()
        playing = play
        anchorPending = true
        commands.execute {
            val problem = runCatching { Native.load(uri, play, positionMs.toInt()) }.getOrElse { it.message ?: "The player stopped" }
            if (problem.isNotEmpty()) main.post { listener(EngineEvent.Unavailable(uri, problem)) }
        }
    }

    override fun preload(uri: String) {
        commands.execute { runCatching { Native.preload(uri) } }
    }

    override fun play() {
        playing = true
        baseAt = SystemClock.elapsedRealtime()
        requestFocus()
        commands.execute { runCatching { Native.play() } }
        runCatching { track.play() }
    }

    override fun pause() {
        basePos = positionMs()
        baseAt = SystemClock.elapsedRealtime()
        playing = false
        runCatching { track.pause() }
        commands.execute { runCatching { Native.pause() } }
    }

    override fun seek(positionMs: Long) {
        flushAudio()
        basePos = positionMs
        baseAt = SystemClock.elapsedRealtime()
        anchorPending = true
        commands.execute { runCatching { Native.seek(positionMs.toInt()) } }
    }

    override fun stop() {
        playing = false
        flushAudio()
        commands.execute { runCatching { Native.stop() } }
    }

    override fun positionMs(): Long {
        val now = SystemClock.elapsedRealtime()
        return if (playing && now > baseAt) basePos + (now - baseAt) else basePos
    }

    override fun spectrum(out: FloatArray) {
        // The levels of the sound you're hearing now, not the sound just decoded.
        runCatching { Native.spectrum(out, (queuedMs() + 40).toInt()) }
    }

    override fun configure(bitrate: Int, normalise: Boolean, gapless: Boolean) {
        commands.execute { runCatching { Native.configure(bitrate, normalise, gapless) } }
    }

    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 1f)
        applyVolume()
    }

    // ---- Audio focus: pause for calls and other apps, and duck under notifications ----

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnGain = false
                onInterrupt(true)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnGain = playing
                if (playing) onInterrupt(true)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                duck = 0.3f
                applyVolume()
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                duck = 1f
                applyVolume()
                if (resumeOnGain) onInterrupt(false)
                resumeOnGain = false
            }
        }
    }

    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        .setOnAudioFocusChangeListener(focusListener, main)
        .setWillPauseWhenDucked(false)
        .build()

    private fun requestFocus() {
        runCatching { audioManager.requestAudioFocus(focusRequest) }
    }

    // ---- SpotifyCore ----

    override fun hasSavedLogin(): Boolean = Native.hasSavedLogin()

    override fun connect(token: String?): String {
        val o = HazeJson.parseToJsonElement(Native.connect(token)).jsonObject
        o["error"]?.jsonPrimitive?.contentOrNull?.let { throw IllegalStateException(it) }
        return o["user"]?.jsonPrimitive?.contentOrNull.orEmpty()
    }

    override fun forgetLogin() = Native.forgetLogin()

    override fun webToken(): Pair<String, Long> {
        val o = HazeJson.parseToJsonElement(Native.webToken()).jsonObject
        o["error"]?.jsonPrimitive?.contentOrNull?.let { throw IllegalStateException(it) }
        val token = o["token"]?.jsonPrimitive?.contentOrNull ?: throw IllegalStateException("No token")
        return token to (o["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L)
    }

    override fun playlistUris(id: String): List<String> {
        val json = Native.playlistUris(id)
        failIfError(json)
        return HazeJson.decodeFromString(ListSerializer(String.serializer()), json)
    }

    override fun tracks(uris: List<String>): List<Track> {
        val json = Native.tracks(HazeJson.encodeToString(ListSerializer(String.serializer()), uris))
        failIfError(json)
        return HazeJson.decodeFromString(ListSerializer(Track.serializer()), json)
    }

    override fun lyrics(trackId: String): String? {
        val json = Native.lyrics(trackId)
        return if (json.trimStart().startsWith("{\"error\"")) null else json
    }

    private fun failIfError(json: String) {
        if (json.trimStart().startsWith("{")) {
            val error = runCatching { HazeJson.parseToJsonElement(json).jsonObject["error"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            throw IllegalStateException(error ?: "Spotify sent something unexpected")
        }
    }
}
