package haze.core

import java.nio.ByteBuffer

/**
 * The playback engine (android/core, in Rust: librespot like the desktop app). Every function is
 * safe to call from any thread. The ones marked "blocks" wait on the network, so call them off
 * the main thread. Results that can fail come back as JSON with an "error" key, or as an error
 * message where an empty string means success.
 */
object Native {
    init {
        System.loadLibrary("haze_core")
    }

    @JvmStatic external fun version(): String

    /** Starts the engine, keeping its login and temporary files in [cacheDir]. "" or the error. */
    @JvmStatic external fun init(cacheDir: String): String

    @JvmStatic external fun hasSavedLogin(): Boolean

    /** Blocks. Logs in with a Spotify access token, or the saved login when null. {"user"} or {"error"}. */
    @JvmStatic external fun connect(token: String?): String

    @JvmStatic external fun forgetLogin()

    /** Sound quality: [bitrate] is 96, 160 or 320. */
    @JvmStatic external fun configure(bitrate: Int, normalise: Boolean, gapless: Boolean)

    /** Blocks if the session needs reconnecting. "" or the error. */
    @JvmStatic external fun load(uri: String, play: Boolean, positionMs: Int): String

    @JvmStatic external fun preload(uri: String)

    @JvmStatic external fun play(): Boolean

    @JvmStatic external fun pause()

    @JvmStatic external fun seek(positionMs: Int)

    @JvmStatic external fun stop()

    /** Blocks up to [timeoutMs]. Fills a direct [buffer] with 16-bit stereo 44.1 kHz samples; returns the byte count. */
    @JvmStatic external fun read(buffer: ByteBuffer, timeoutMs: Int): Int

    /** How much decoded audio is waiting to be read, in milliseconds. */
    @JvmStatic external fun bufferedMs(): Int

    /** Blocks up to [timeoutMs]. The next player event as JSON, or null. */
    @JvmStatic external fun nextEvent(timeoutMs: Int): String?

    /** Fills [out] with band levels (0 to 1) for the audio [delayMs] behind what was last read. */
    @JvmStatic external fun spectrum(out: FloatArray, delayMs: Int)

    /** Blocks. A Web API token from the playback login: {"token", "expires_in"} or {"error"}. */
    @JvmStatic external fun webToken(): String

    /** Blocks. A playlist's song links as a JSON array, or {"error"}. */
    @JvmStatic external fun playlistUris(id: String): String

    /** Blocks. Song details for a JSON array of song links, as a JSON array, or {"error"}. */
    @JvmStatic external fun tracks(urisJson: String): String

    /** Blocks. Spotify's own lyrics JSON for a song, or {"error"}. */
    @JvmStatic external fun lyrics(trackId: String): String
}
