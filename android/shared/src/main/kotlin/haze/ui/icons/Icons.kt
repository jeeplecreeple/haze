package haze.ui.icons

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import haze.ui.theme.Haze

/** Lucide's look: 24-unit paths drawn with a 2-unit round stroke. */
internal fun strokeIcon(name: String, vararg paths: String, width: Float = 2f): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        for (d in paths) {
            addPath(
                pathData = addPathNodes(d),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()

internal fun fillIcon(name: String, vararg paths: String, strokeWidth: Float = 0f): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        for (d in paths) {
            addPath(
                pathData = addPathNodes(d),
                fill = SolidColor(Color.Black),
                stroke = if (strokeWidth > 0f) SolidColor(Color.Black) else null,
                strokeLineWidth = strokeWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()

/** Solid versions of a few Lucide shapes, for the big transport buttons and "liked". */
object Solid {
    val Play by lazy { fillIcon("play-fill", "M6.5 4.6a1.8 1.8 0 0 1 2.73-1.54l11.1 6.86a2.4 2.4 0 0 1 0 4.16l-11.1 6.86A1.8 1.8 0 0 1 6.5 19.4z") }
    val Pause by lazy {
        fillIcon(
            "pause-fill",
            "M7.5 4h2a1.5 1.5 0 0 1 1.5 1.5v13a1.5 1.5 0 0 1-1.5 1.5h-2A1.5 1.5 0 0 1 6 18.5v-13A1.5 1.5 0 0 1 7.5 4z",
            "M14.5 4h2a1.5 1.5 0 0 1 1.5 1.5v13a1.5 1.5 0 0 1-1.5 1.5h-2a1.5 1.5 0 0 1-1.5-1.5v-13A1.5 1.5 0 0 1 14.5 4z",
        )
    }
    val Next by lazy {
        fillIcon(
            "next-fill",
            "M4.5 5.6a1.5 1.5 0 0 1 2.3-1.27l9.2 6.1a1.9 1.9 0 0 1 0 3.14l-9.2 6.1a1.5 1.5 0 0 1-2.3-1.27z",
            "M18.25 4.5a1.25 1.25 0 0 1 1.25 1.25v12.5a1.25 1.25 0 0 1-2.5 0V5.75a1.25 1.25 0 0 1 1.25-1.25z",
        )
    }
    val Previous by lazy {
        fillIcon(
            "previous-fill",
            "M19.5 5.6a1.5 1.5 0 0 0-2.3-1.27l-9.2 6.1a1.9 1.9 0 0 0 0 3.14l9.2 6.1a1.5 1.5 0 0 0 2.3-1.27z",
            "M5.75 4.5A1.25 1.25 0 0 0 4.5 5.75v12.5a1.25 1.25 0 0 0 2.5 0V5.75A1.25 1.25 0 0 0 5.75 4.5z",
        )
    }
    val Heart by lazy {
        fillIcon(
            "heart-fill",
            "M2 9.5a5.5 5.5 0 0 1 9.591-3.676.56.56 0 0 0 .818 0A5.49 5.49 0 0 1 22 9.5c0 2.29-1.5 4-3 5.5l-5.492 5.313a2 2 0 0 1-3 .019L5 15c-1.5-1.5-3-3.2-3-5.5",
            strokeWidth = 2f,
        )
    }
    val Sparkle by lazy {
        fillIcon("sparkle-fill", "M12 1.5Q12.8 11.2 22.5 12Q12.8 12.8 12 22.5Q11.2 12.8 1.5 12Q11.2 11.2 12 1.5Z")
    }
}

@Composable
fun HazeIcon(icon: ImageVector, modifier: Modifier = Modifier, size: Dp = 22.dp, tint: Color = Haze.colors.text, contentDescription: String? = null) {
    Image(
        painter = rememberVectorPainter(icon),
        contentDescription = contentDescription,
        modifier = modifier.size(size),
        colorFilter = ColorFilter.tint(tint),
    )
}
