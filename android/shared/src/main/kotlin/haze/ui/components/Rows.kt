package haze.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import haze.model.Track
import haze.model.formatDuration
import haze.ui.icons.HazeIcon
import haze.ui.icons.Lucide
import haze.ui.theme.Haze

/** Three little bars bouncing next to the song that's playing (still while paused). */
@Composable
fun PlayingBars(playing: Boolean, modifier: Modifier = Modifier, color: Color = Haze.colors.accent, size: Dp = 14.dp) {
    val transition = rememberInfiniteTransition(label = "bars")
    val phases = (0 until 3).map { i ->
        transition.animateFloat(
            0f, 1f,
            infiniteRepeatable(tween(520 + i * 170, easing = LinearEasing), RepeatMode.Reverse),
            label = "bar$i",
        )
    }
    Canvas(modifier.size(size)) {
        val w = this.size.width / 5f
        for (i in 0 until 3) {
            val t = if (playing) phases[i].value else listOf(0.45f, 0.8f, 0.3f)[i]
            val h = this.size.height * (0.25f + 0.75f * t)
            drawRoundRect(color, Offset(i * 2 * w, this.size.height - h), Size(w, h), CornerRadius(w / 2))
        }
    }
}

/** One song in a list. */
@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    index: Int? = null,
    showCover: Boolean = true,
    current: Boolean = false,
    playing: Boolean = false,
    onMore: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = Haze.colors
    Row(
        modifier
            .fillMaxWidth()
            .rowPress(onLongClick = onMore, onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index != null) {
            Box(Modifier.width(30.dp), contentAlignment = Alignment.CenterStart) {
                if (current) PlayingBars(playing) else HText("$index", Haze.type.body, color = c.muted, maxLines = 1)
            }
        }
        if (showCover) {
            Box {
                Cover(track.imageUrl, Modifier.size(50.dp), RoundedCornerShape(Haze.shapes.small), hint = 50.dp)
                if (current && index == null) {
                    Box(Modifier.size(50.dp).clip(RoundedCornerShape(Haze.shapes.small)).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                        PlayingBars(playing, color = Color.White, size = 16.dp)
                    }
                }
            }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            HText(track.name, Haze.type.subtitle.copy(fontSize = 15.5.sp), color = if (current) c.accent else c.text, maxLines = 1)
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (track.explicit) {
                    ExplicitBadge()
                    Spacer(Modifier.width(6.dp))
                }
                HText(track.artistLine, Haze.type.bodySmall, color = c.muted, maxLines = 1)
            }
        }
        if (trailing != null) trailing()
        if (onMore != null) IconBtn(Lucide.EllipsisVertical, onMore, size = 20.dp, tint = c.muted, box = 40.dp, description = "More")
        else Spacer(Modifier.width(12.dp))
    }
}

/** A playlist, album or artist in a list: cover, name, and a line under it. */
@Composable
fun ListRow(
    title: String,
    subtitle: String,
    art: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    round: Boolean = false,
    coverSize: Dp = 58.dp,
    pinned: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().rowPress(onClick = onClick).padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(art, Modifier.size(coverSize), if (round) CircleShape else RoundedCornerShape(Haze.shapes.cover), hint = coverSize, icon = if (round) Lucide.User else Lucide.ListMusic)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            HText(title, Haze.type.subtitle, maxLines = 1)
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (pinned) {
                    HazeIcon(Lucide.Pin, size = 13.dp, tint = Haze.colors.accent)
                    Spacer(Modifier.width(5.dp))
                }
                HText(subtitle, Haze.type.bodySmall, color = Haze.colors.muted, maxLines = 1)
            }
        }
        trailing?.invoke()
    }
}

/** A card in a sideways list: a big cover with its name under it. */
@Composable
fun CoverCard(
    title: String,
    subtitle: String,
    art: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 148.dp,
    round: Boolean = false,
    shape: Shape = if (round) CircleShape else RoundedCornerShape(Haze.shapes.cover + 2.dp),
) {
    Column(modifier.width(size).pressable(onClick = onClick), horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start) {
        Cover(art, Modifier.size(size), shape, hint = size, icon = if (round) Lucide.User else Lucide.Music)
        Spacer(Modifier.height(10.dp))
        HText(title, Haze.type.subtitle.copy(fontSize = 14.5.sp), maxLines = if (round) 1 else 2, align = if (round) TextAlign.Center else null)
        if (subtitle.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            HText(subtitle, Haze.type.bodySmall, color = Haze.colors.muted, maxLines = 1, align = if (round) TextAlign.Center else null)
        }
    }
}

/** A compact tile for "Jump back in": small cover on the left, name beside it. */
@Composable
fun ShortcutTile(title: String, art: String?, onClick: () -> Unit, modifier: Modifier = Modifier, playing: Boolean = false, round: Boolean = false) {
    Row(
        modifier
            .height(60.dp)
            .clip(RoundedCornerShape(Haze.shapes.medium))
            .background(Haze.colors.surface)
            .pressable(scale = 0.97f, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(art, Modifier.size(60.dp), if (round) CircleShape else RoundedCornerShape(0.dp), hint = 60.dp)
        Spacer(Modifier.width(10.dp))
        HText(title, Haze.type.label.copy(fontSize = 13.5.sp, lineHeight = 17.sp), Modifier.weight(1f), maxLines = 2)
        if (playing) {
            PlayingBars(true, Modifier.padding(end = 10.dp), size = 12.dp)
        } else Spacer(Modifier.width(8.dp))
    }
}

/** A pill-shaped sideways list spacer row. */
@Composable
fun RowGap(width: Dp = 14.dp) = Spacer(Modifier.width(width))

val CardSpacing = Arrangement.spacedBy(14.dp)

@Composable
fun Hairline(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Haze.colors.outline))

fun Long.asTime() = formatDuration(this)

@Composable
fun Tag(text: String, modifier: Modifier = Modifier, color: Color = Haze.colors.accent) {
    Box(modifier.widthIn(min = 0.dp).clip(CircleShape).background(color.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
        HText(text, Haze.type.caption.copy(fontSize = 11.5.sp), color = color, maxLines = 1)
    }
}
