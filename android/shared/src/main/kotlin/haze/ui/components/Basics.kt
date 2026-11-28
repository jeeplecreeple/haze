package haze.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import haze.ui.icons.HazeIcon
import haze.ui.theme.Haze
import kotlin.math.roundToInt

/** Space the floating player and tab bar take at the bottom, so lists can scroll clear of them. */
val LocalBottomSpace = staticCompositionLocalOf { 0.dp }

/** The phone's status bar and gesture bar heights. */
data class Insets(val top: Dp = 0.dp, val bottom: Dp = 0.dp, val ime: Dp = 0.dp)

val LocalInsets = staticCompositionLocalOf { Insets() }

/** Shrinks a little while pressed and springs back: the app's tap feedback. */
fun Modifier.pressable(
    enabled: Boolean = true,
    scale: Float = 0.95f,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) scale else 1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium), label = "press")
    this
        .graphicsLayer { scaleX = s; scaleY = s }
        .combinedClickable(interactionSource = interaction, indication = null, enabled = enabled, onLongClick = onLongClick, onClick = onClick)
}

/** A row that lights up softly while pressed (lists of songs and settings). */
fun Modifier.rowPress(onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val color by animateColorAsState(if (pressed) Haze.colors.raised else Haze.colors.raised.copy(alpha = 0f), tween(if (pressed) 60 else 300), label = "row")
    this
        .background(color)
        .combinedClickable(interactionSource = interaction, indication = null, onLongClick = onLongClick, onClick = onClick)
}

@Composable
fun HText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Haze.colors.text,
    maxLines: Int = Int.MAX_VALUE,
    weight: FontWeight? = null,
    align: androidx.compose.ui.text.style.TextAlign? = null,
) {
    Text(
        text = text,
        modifier = modifier,
        style = if (weight != null) style.copy(fontWeight = weight) else style,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        textAlign = align,
    )
}

/** A round icon button with a generous touch area. */
@Composable
fun IconBtn(
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = Haze.colors.text,
    background: Color = Color.Transparent,
    box: Dp = 44.dp,
    enabled: Boolean = true,
    description: String? = null,
    onLongClick: (() -> Unit)? = null,
) {
    Box(
        modifier
            .size(box)
            .clip(CircleShape)
            .background(background)
            .pressable(enabled = enabled, scale = 0.86f, onLongClick = onLongClick, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        HazeIcon(icon, size = size, tint = if (enabled) tint else tint.copy(alpha = 0.35f), contentDescription = description)
    }
}

enum class ButtonKind { Primary, Tonal, Outline, Ghost }

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    kind: ButtonKind = ButtonKind.Primary,
    enabled: Boolean = true,
    height: Dp = 48.dp,
    color: Color = Haze.colors.accent,
) {
    val c = Haze.colors
    val (bg, fg) = when (kind) {
        ButtonKind.Primary -> color to if (color == c.accent) c.onAccent else readableOn(color)
        ButtonKind.Tonal -> c.raised to c.text
        ButtonKind.Outline -> Color.Transparent to c.text
        ButtonKind.Ghost -> Color.Transparent to c.text
    }
    Row(
        modifier
            .heightIn(min = height)
            .clip(CircleShape)
            .background(if (enabled) bg else bg.copy(alpha = bg.alpha * 0.4f))
            .then(if (kind == ButtonKind.Outline) Modifier.border(1.dp, c.text.copy(alpha = 0.25f), CircleShape) else Modifier)
            .pressable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (kind == ButtonKind.Ghost) 12.dp else 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            HazeIcon(icon, size = 20.dp, tint = if (enabled) fg else fg.copy(alpha = 0.5f))
            Spacer(Modifier.width(8.dp))
        }
        HText(text, Haze.type.label.copy(fontSize = 15.sp), color = if (enabled) fg else fg.copy(alpha = 0.5f), maxLines = 1)
    }
}

fun readableOn(color: Color): Color = if (color.luminance() > 0.55f) Color(0xFF111116) else Color.White

/** A filter chip: Playlists, Albums, Songs... */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val c = Haze.colors
    val bg by animateColorAsState(if (selected) c.accent else c.raised, tween(220), label = "chip")
    val fg by animateColorAsState(if (selected) c.onAccent else c.text, tween(220), label = "chipText")
    Row(
        modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(bg)
            .pressable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            HazeIcon(icon, size = 16.dp, tint = fg)
            Spacer(Modifier.width(6.dp))
        }
        HText(text, Haze.type.label, color = fg, maxLines = 1)
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 28.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HText(title, Haze.type.title, Modifier.weight(1f), maxLines = 1)
        if (action != null && onAction != null) {
            HText(action, Haze.type.label, Modifier.clip(CircleShape).pressable(onClick = onAction).padding(horizontal = 10.dp, vertical = 6.dp), color = Haze.colors.muted)
        }
    }
}

/** The app's switch: a pill whose knob slides across and fills with the accent colour. */
@Composable
fun Toggle(on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val c = Haze.colors
    val knob by animateDpAsState(if (on) 22.dp else 2.dp, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow), label = "knob")
    val track by animateColorAsState(if (on) c.accent else c.text.copy(alpha = 0.16f), tween(200), label = "track")
    val knobColor by animateColorAsState(if (on) c.onAccent else c.text.copy(alpha = 0.85f), tween(200), label = "knobColor")
    Box(
        modifier
            .size(48.dp, 28.dp)
            .clip(CircleShape)
            .background(track)
            .pressable(scale = 0.92f) { onChange(!on) },
    ) {
        Box(Modifier.offset(x = knob, y = 2.dp).size(24.dp).clip(CircleShape).background(knobColor))
    }
}

/** A slider: drag or tap anywhere on it. [steps] snaps to whole steps when > 0. */
@Composable
fun HSlider(
    value: Float,
    onChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    step: Float = 0f,
    onDone: () -> Unit = {},
) {
    val c = Haze.colors
    var dragging by remember { mutableStateOf(false) }
    val thumb by animateDpAsState(if (dragging) 24.dp else 20.dp, label = "thumb")
    BoxWithConstraints(modifier.fillMaxWidth().height(36.dp)) {
        val widthPx = constraints.maxWidth.toFloat()
        val density = LocalDensity.current
        val pad = with(density) { 12.dp.toPx() }
        fun valueAt(x: Float): Float {
            val t = ((x - pad) / (widthPx - 2 * pad)).coerceIn(0f, 1f)
            var v = range.start + t * (range.endInclusive - range.start)
            if (step > 0f) v = range.start + ((v - range.start) / step).roundToInt() * step
            return v.coerceIn(range)
        }
        val t = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
        Box(
            Modifier
                .matchParentSize()
                .pointerInput(range, step) {
                    detectTapGestures(onPress = {
                        onChange(valueAt(it.x))
                        dragging = true
                        tryAwaitRelease()
                        dragging = false
                        onDone()
                    })
                }
                .pointerInput(range, step) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragging = true },
                        onDragEnd = { dragging = false; onDone() },
                        onDragCancel = { dragging = false },
                    ) { change, _ -> onChange(valueAt(change.position.x)) }
                }
                .drawBehind {
                    val y = size.height / 2
                    val h = 4.dp.toPx()
                    val x = pad + t * (size.width - 2 * pad)
                    drawRoundRect(c.text.copy(alpha = 0.14f), Offset(pad, y - h / 2), Size(size.width - 2 * pad, h), CornerRadius(h / 2))
                    drawRoundRect(c.accent, Offset(pad, y - h / 2), Size(x - pad, h), CornerRadius(h / 2))
                    val r = thumb.toPx() / 2
                    drawCircle(c.accent.copy(alpha = 0.22f), r * 1.7f, Offset(x, y))
                    drawCircle(c.accent, r, Offset(x, y))
                    drawCircle(c.onAccent.copy(alpha = 0.9f), r * 0.32f, Offset(x, y))
                },
        )
    }
}

/** A panel a step up from the page. */
@Composable
fun Card(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Haze.shapes.large),
    color: Color = Haze.colors.surface,
    padding: PaddingValues = PaddingValues(16.dp),
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .clip(shape)
            .background(color)
            .border(1.dp, Brush.verticalGradient(listOf(Haze.colors.text.copy(alpha = 0.08f), Haze.colors.text.copy(alpha = 0.02f))), shape)
            .padding(padding),
    ) { content() }
}

@Composable
fun ExplicitBadge(modifier: Modifier = Modifier) {
    Box(
        modifier.size(16.dp).clip(RoundedCornerShape(3.dp)).background(Haze.colors.muted.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center,
    ) {
        Text("E", style = Haze.type.caption.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold, lineHeight = 10.sp), color = Haze.colors.background)
    }
}

/** A message in the middle of an empty page, with an optional button. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(Haze.colors.accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            HazeIcon(icon, size = 32.dp, tint = Haze.colors.accent)
        }
        Spacer(Modifier.height(18.dp))
        HText(title, Haze.type.title, align = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        HText(body, Haze.type.body, color = Haze.colors.muted, align = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            PillButton(action, onAction)
        }
    }
}

@Composable
fun RowScope.Grow() = Spacer(Modifier.weight(1f))
