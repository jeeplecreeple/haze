package haze.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke

/** Haze's pink-to-purple colours, as in the app icon. */
val HazePink = Color(0xFFF5589A)
val HazePurple = Color(0xFF8A3EE6)

/** The app icon, drawn: a note and a sparkle on a pink-to-purple tile (the same shapes as the launcher icon). */
@Composable
fun HazeMark(modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(percent = 26)).background(Brush.linearGradient(listOf(HazePink, HazePurple)))) {
        Canvas(Modifier.fillMaxSize()) {
            // The launcher icon is drawn on 108 units, of which the middle 72 show.
            val u = size.width / 72f
            fun at(x: Float, y: Float) = Offset((x - 18f) * u, (y - 18f) * u)
            fun note(x: Float, y: Float) = at(31.9f + 2.05f * x, 32.4f + 2.05f * y)
            val head = 3.8f * 2.05f * u
            drawCircle(Color.White, head, note(5.9f, 18f))
            drawCircle(Color.White, head, note(17.9f, 16f))
            val stem = Path().apply {
                note(9f, 18f).let { moveTo(it.x, it.y) }
                note(9f, 5f).let { lineTo(it.x, it.y) }
                note(21f, 3f).let { lineTo(it.x, it.y) }
                note(21f, 16f).let { lineTo(it.x, it.y) }
            }
            drawPath(stem, Color.White, style = Stroke(2.7f * 2.05f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
            val c = at(35.5f, 36f)
            val r = 8f * u
            val star = Path().apply {
                moveTo(c.x, c.y - r)
                quadraticTo(c.x, c.y, c.x + r, c.y)
                quadraticTo(c.x, c.y, c.x, c.y + r)
                quadraticTo(c.x, c.y, c.x - r, c.y)
                quadraticTo(c.x, c.y, c.x, c.y - r)
                close()
            }
            drawPath(star, Color.White)
        }
    }
}
