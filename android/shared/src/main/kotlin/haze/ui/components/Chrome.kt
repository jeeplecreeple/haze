package haze.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import haze.app.LocalApp
import haze.ui.PlayerPage
import haze.ui.Tab
import haze.ui.UiState
import haze.ui.icons.HazeIcon
import haze.ui.icons.Lucide
import haze.ui.icons.Solid
import haze.ui.player.rememberTicker
import haze.ui.theme.Haze
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** How tall the floating tab bar and mini player are, without the gesture bar under them. */
val DockHeight = 64.dp
val MiniPlayerHeight = 62.dp

/** The soft wash of colour at the top of a page; it follows the accent, so the playing cover tints it. */
@Composable
fun PageGlow(color: Color, modifier: Modifier = Modifier, height: Dp = 440.dp, strength: Float = 0.32f) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(
                        0f to color.copy(alpha = strength * 0.85f),
                        0.5f to color.copy(alpha = strength * 0.28f),
                        1f to color.copy(alpha = 0f),
                    ),
                )
                drawRect(softGlow(color, strength * 0.9f, Offset(size.width * 0.12f, size.height * 0.05f), size.width * 1.1f))
            },
    )
}

/**
 * The bar across the top of a page. Clear until you scroll ([solid]), then frosted glass with
 * the page's title in it.
 */
@Composable
fun TopBar(
    title: String,
    solid: Boolean,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    overImage: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val insets = LocalInsets.current
    val shown by animateFloatAsState(if (solid) 1f else 0f, tween(240), label = "topBar")
    Box(modifier.fillMaxWidth()) {
        if (shown > 0.01f) {
            Box(Modifier.matchParentSize().graphicsLayer { alpha = shown }.glass(RectangleShape, strength = 0.72f, edge = false))
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(1.dp).graphicsLayer { alpha = shown }.background(Haze.colors.outline))
        }
        Row(
            Modifier.fillMaxWidth().padding(top = insets.top).height(56.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                val dim = overImage && shown < 0.5f
                IconBtn(
                    Lucide.ChevronLeft, onBack, size = 26.dp, box = 42.dp,
                    tint = if (dim) Color.White else Haze.colors.text,
                    background = if (dim) Color.Black.copy(alpha = 0.3f) else Color.Transparent,
                    description = "Back",
                )
                Spacer(Modifier.width(6.dp))
            } else Spacer(Modifier.width(10.dp))
            HText(title, Haze.type.title.copy(fontSize = 17.sp), Modifier.weight(1f).graphicsLayer { alpha = shown }, maxLines = 1)
            actions()
        }
    }
}

/** The floating tab bar. */
@Composable
fun Dock(ui: UiState, modifier: Modifier = Modifier) {
    Row(
        modifier
            .padding(horizontal = 14.dp)
            .fillMaxWidth()
            .height(DockHeight)
            .glass(RoundedCornerShape(DockHeight / 2), strength = 0.7f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(6.dp))
        for (tab in Tab.entries) DockItem(tab, ui.tab == tab) { ui.select(tab) }
        Spacer(Modifier.width(6.dp))
    }
}

@Composable
private fun RowScope.DockItem(tab: Tab, selected: Boolean, onClick: () -> Unit) {
    val c = Haze.colors
    val pill by animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.7f), label = "pill")
    val tint by animateColorAsState(if (selected) c.accent else c.text.copy(alpha = 0.72f), tween(200), label = "tabTint")
    Column(
        Modifier.weight(1f).fillMaxHeight().pressable(scale = 0.88f, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(width = 54.dp, height = 30.dp)
                .drawBehind {
                    if (pill > 0.01f) {
                        val w = size.width * (0.55f + 0.45f * pill)
                        drawRoundRect(
                            c.accent.copy(alpha = 0.18f * pill),
                            topLeft = Offset((size.width - w) / 2f, 0f),
                            size = androidx.compose.ui.geometry.Size(w, size.height),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f),
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            HazeIcon(tab.icon, size = 22.dp, tint = tint, contentDescription = tab.label)
        }
        Spacer(Modifier.height(3.dp))
        HText(tab.label, Haze.type.caption.copy(fontSize = 11.sp, lineHeight = 13.sp), color = tint, maxLines = 1, weight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else null)
    }
}

/** The song that's playing, floating above the tab bar. Tap to open Now Playing, swipe for next or previous. */
@Composable
fun MiniPlayer(ui: UiState, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val state by app.player.state.collectAsState()
    val liked by app.likedIds.collectAsState()
    val track = state.track ?: return
    val c = Haze.colors
    val swipe = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val tick = rememberTicker(state.playing, everyMs = 250)
    val density = LocalDensity.current
    Box(
        modifier
            .padding(horizontal = 10.dp)
            .fillMaxWidth()
            .height(MiniPlayerHeight)
            .glass(RoundedCornerShape(Haze.shapes.large), strength = 0.74f)
            .pointerInput(Unit) {
                val threshold = with(density) { 64.dp.toPx() }
                detectHorizontalDragGestures(
                    onDragEnd = {
                        val dx = swipe.value
                        scope.launch {
                            when {
                                dx < -threshold -> app.player.next()
                                dx > threshold -> app.player.previous()
                            }
                            swipe.animateTo(0f, spring(dampingRatio = 0.72f))
                        }
                    },
                    onDragCancel = { scope.launch { swipe.animateTo(0f) } },
                ) { change, dx ->
                    change.consume()
                    scope.launch { swipe.snapTo(swipe.value + dx * 0.55f) }
                }
            }
            .pressable(scale = 0.985f) { ui.openPlayer() },
    ) {
        Row(
            Modifier.fillMaxSize().padding(start = 9.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).graphicsLayer {
                    translationX = swipe.value
                    alpha = 1f - min(abs(swipe.value) / (size.width * 0.9f), 0.7f)
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(track.imageUrl, Modifier.size(44.dp), RoundedCornerShape(Haze.shapes.small), hint = 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    HText(track.name, Haze.type.subtitle.copy(fontSize = 14.5.sp, lineHeight = 18.sp), maxLines = 1)
                    HText(track.artistLine, Haze.type.bodySmall.copy(fontSize = 12.5.sp), color = c.muted, maxLines = 1)
                }
            }
            val isLiked = track.id in liked
            IconBtn(
                if (isLiked) Solid.Heart else Lucide.Heart, { app.toggleLike(track) }, size = 21.dp, box = 42.dp,
                tint = if (isLiked) c.accent else c.text.copy(alpha = 0.8f), description = if (isLiked) "Remove from Liked Songs" else "Add to Liked Songs",
            )
            IconBtn(
                if (state.playing) Solid.Pause else Solid.Play, { app.player.toggle() }, size = 25.dp, box = 46.dp,
                description = if (state.playing) "Pause" else "Play",
            )
        }
        // The progress line along the bottom edge.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 14.dp)
                .fillMaxWidth()
                .height(2.5.dp)
                .drawBehind {
                    tick()
                    val duration = max(track.durationMs, 1L)
                    val share = (app.player.position().toFloat() / duration).coerceIn(0f, 1f)
                    val y = size.height / 2f
                    drawLine(c.text.copy(alpha = 0.14f), Offset(0f, y), Offset(size.width, y), size.height, StrokeCap.Round)
                    if (share > 0f) drawLine(c.accent, Offset(0f, y), Offset(size.width * share, y), size.height, StrokeCap.Round)
                },
        )
    }
}

/** Short messages ("Added to queue"), floating above the player. */
@Composable
fun ToastHost(ui: UiState, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val state by app.player.state.collectAsState()
    LaunchedEffect(state.message) {
        state.message?.let {
            ui.say(it)
            app.player.clearMessage()
        }
    }
    LaunchedEffect(ui.toastId) {
        if (ui.toast != null) {
            delay(3200)
            ui.toast = null
        }
    }
    var last by remember { mutableStateOf("") }
    ui.toast?.let { last = it }
    AnimatedVisibility(
        ui.toast != null,
        modifier,
        enter = fadeIn(tween(180)) + slideInVertically(spring(dampingRatio = 0.75f)) { it / 2 },
        exit = fadeOut(tween(220)),
    ) {
        Box(
            Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 420.dp)
                .glass(RoundedCornerShape(50), tint = Haze.colors.raised, strength = 0.85f)
                .padding(horizontal = 18.dp, vertical = 11.dp),
        ) {
            HText(last, Haze.type.label.copy(fontSize = 14.sp), maxLines = 3)
        }
    }
}

/**
 * A panel that slides up from the bottom over a dimmed page: the song menu, pickers.
 * Drag it down or tap outside to close.
 */
@Composable
fun BottomSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val insets = LocalInsets.current
    val scrim by animateFloatAsState(if (visible) 1f else 0f, tween(260), label = "scrim")
    Box(Modifier.fillMaxSize()) {
        if (scrim > 0.01f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = scrim }
                    .background(Color.Black.copy(alpha = 0.5f))
                    .then(if (visible) Modifier.clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss) else Modifier),
            )
        }
        var drag by remember { mutableFloatStateOf(0f) }
        val dragState = rememberDraggableState { d -> drag = max(drag + d, 0f) }
        val scope = rememberCoroutineScope()
        AnimatedVisibility(
            visible,
            Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(spring(dampingRatio = 0.86f, stiffness = 420f)) { it } + fadeIn(tween(120)),
            exit = slideOutVertically(tween(220)) { it } + fadeOut(tween(200)),
        ) {
            LaunchedEffect(Unit) { drag = 0f }
            Column(
                modifier
                    .fillMaxWidth()
                    .heightIn(max = 720.dp)
                    .graphicsLayer { translationY = drag }
                    .glass(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), tint = Haze.colors.surface, strength = 0.86f)
                    .draggable(
                        dragState, Orientation.Vertical,
                        onDragStopped = { v ->
                            if (drag > 140f || v > 1400f) onDismiss()
                            else scope.launch {
                                val from = drag
                                androidx.compose.animation.core.animate(from, 0f, animationSpec = spring(dampingRatio = 0.8f)) { value, _ -> drag = value }
                            }
                        },
                    )
                    .padding(bottom = insets.bottom + 10.dp),
            ) {
                Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(width = 38.dp, height = 4.5.dp).background(Haze.colors.text.copy(alpha = 0.22f), CircleShape))
                }
                content()
            }
        }
    }
}

/** A row in a sheet or menu: an icon and what it does. */
@Composable
fun MenuRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit, tint: Color = Haze.colors.text, detail: String? = null) {
    Row(
        Modifier.fillMaxWidth().rowPress(onClick = onClick).padding(horizontal = 22.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HazeIcon(icon, size = 22.dp, tint = tint)
        Spacer(Modifier.width(18.dp))
        HText(text, Haze.type.subtitle.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), Modifier.weight(1f), color = tint, maxLines = 1)
        if (detail != null) HText(detail, Haze.type.bodySmall, color = Haze.colors.muted, maxLines = 1)
    }
}

/** For pages that open Now Playing's extras straight away. */
fun UiState.openLyrics() = openPlayer(PlayerPage.Lyrics)

/** Lays out [content] with the page's own scroll-aware top bar on top of it. */
@Composable
fun PageFrame(
    modifier: Modifier = Modifier,
    topBar: @Composable BoxScope.() -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.fillMaxSize()) {
        content()
        topBar()
    }
}
