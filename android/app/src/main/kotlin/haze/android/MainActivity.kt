package haze.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import haze.core.Native
import haze.ui.HazeApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val engine = runCatching { Native.version() }.getOrElse { "not loaded (${it.message})" }
        setContent { HazeApp(engine) }
    }
}
