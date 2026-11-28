package haze.android

import android.app.Application
import haze.app.AppModel
import haze.app.FileStorage
import haze.app.MemoryStorage
import haze.player.DemoEngine
import io.github.jeeplecreeple.haze.BuildConfig
import kotlinx.coroutines.MainScope
import java.io.File

/** Holds the one [AppModel], shared by the screen and the playback service (lock screen, notification). */
class HazeApplication : Application() {
    private var model: AppModel? = null

    /** The app's model, made on first use. [demo] makes the made-up library instead (for screenshots). */
    fun app(demo: Boolean = false): AppModel {
        model?.let { return it }
        val scope = MainScope()
        val created = if (demo) {
            AppModel(scope, MemoryStorage(), DemoEngine(), core = null, appVersion = BuildConfig.VERSION_NAME).also { app ->
                app.updateSettings { it.copy(setupDone = true) }
            }
        } else {
            var problem: String? = null
            val engine = runCatching { NativeEngine(this) }.onFailure { problem = it.message ?: it.javaClass.simpleName }.getOrNull()
            AppModel(
                scope, FileStorage(File(filesDir, "haze")), engine ?: DemoEngine(), core = engine, demo = false,
                appVersion = BuildConfig.VERSION_NAME, speech = AndroidSpeech(this), startProblem = problem,
                // Shared with the system installer through the FileProvider (res/xml/file_paths.xml).
                updatesDir = File(cacheDir, "updates"),
            ).also { app ->
                engine?.onInterrupt = { pause -> if (pause) app.player.pause() else app.player.play() }
            }
        }
        created.start()
        model = created
        return created
    }

    val appIfStarted: AppModel? get() = model
}
