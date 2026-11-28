package haze.android

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import haze.dj.Speech
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** The DJ's voice: the phone's own text-to-speech (Settings > System > Text-to-speech on the phone). */
class AndroidSpeech(context: Context) : Speech {
    private val main = Handler(Looper.getMainLooper())
    private val waiting = ConcurrentHashMap<String, () -> Unit>()

    @Volatile private var ready = false

    private val tts = TextToSpeech(context.applicationContext) { status -> ready = status == TextToSpeech.SUCCESS }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}

            override fun onDone(utteranceId: String?) = finished(utteranceId)

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = finished(utteranceId)

            override fun onError(utteranceId: String?, errorCode: Int) = finished(utteranceId)
        })
    }

    private fun finished(id: String?) {
        val done = id?.let { waiting.remove(it) } ?: return
        main.post(done)
    }

    override val available: Boolean get() = ready

    override fun speak(text: String, rate: Float, pitch: Float, onDone: () -> Unit) {
        if (!ready) {
            onDone()
            return
        }
        tts.setSpeechRate(rate.coerceIn(0.5f, 2f))
        tts.setPitch(pitch.coerceIn(0.5f, 2f))
        val id = UUID.randomUUID().toString()
        waiting[id] = onDone
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id) != TextToSpeech.SUCCESS) finished(id)
    }

    override fun stop() {
        tts.stop()
        val pending = waiting.values.toList()
        waiting.clear()
        pending.forEach { main.post(it) }
    }
}
