package haze.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp

@Composable
fun HazeApp(engine: String) {
    Column(
        Modifier.fillMaxSize().background(Color(0xFF0F0F14)),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Haze", color = Color(0xFFF1F1F5), fontSize = 40.sp)
        Text("Playback engine $engine", color = Color(0xFF9A9AAE), fontSize = 14.sp)
    }
}
