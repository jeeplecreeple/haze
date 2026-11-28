package haze.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import haze.app.LocalApp
import haze.data.Demo
import haze.model.Track
import haze.settings.PlayerLook
import haze.settings.ProgressStyle
import haze.settings.TextAlign
import haze.ui.components.HText
import haze.ui.icons.HazeIcon
import haze.ui.icons.Lucide
import haze.ui.icons.Solid
import haze.ui.theme.Haze
import haze.ui.theme.LocalPalette
import kotlin.math.min

private val PhoneWidth = 380.dp
private val PhoneHeight = 780.dp

/** Shown in the previews when nothing is playing: a song from the made-up demo library. */
private val Sample: Track get() = Demo.tracks[0]

/**
 * A small copy of Now Playing for Settings, showing how [look] will look with the song that's on.
 * It's laid out at phone size and shrunk to fit, so it matches the real screen. It takes no
 * touches except a tap, which calls [onTap] (scrolling past it still works). [still] draws one
 * frame instead of moving.
 */
@Composable
fun PlayerLookPreview(look: PlayerLook, modifier: Modifier = Modifier, still: Boolean = false, onTap: () -> Unit = {}) {
    val app = LocalApp.current
    val state by app.player.state.collectAsState()
    val coverAccent by app.coverAccent.collectAsState()
    val track = state.track ?: Sample
    val resting = still || state.track == null
    BoxWithConstraints(modifier) {
        val scale = min(maxWidth / PhoneWidth, maxHeight / PhoneHeight)
        Box(Modifier.requiredSize(PhoneWidth, PhoneHeight).graphicsLayer { scaleX = scale; scaleY = scale }) {
            CompositionLocalProvider(LocalPalette provides playerPalette(look)) {
                val c = Haze.colors
                val frame = rememberPlayerFrame(look, state.playing && !resting, resting)
                val edge = edgeColor(look, c, coverAccent)
                val glow = coverAccent ?: c.accent
                val center = look.align == TextAlign.Center
                Box(Modifier.fillMaxSize().background(c.background)) {
                    PlayerBackdrop(look, track, c, glow)
                    Column(Modifier.fillMaxSize().padding(top = 34.dp, bottom = 34.dp)) {
                        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                            HazeIcon(Lucide.ChevronDown, size = 28.dp, tint = c.text)
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                HText("NOW PLAYING", Haze.type.caption.copy(fontSize = 11.sp, letterSpacing = 1.1.sp), color = c.muted, maxLines = 1)
                                HText(state.source?.title ?: track.album, Haze.type.label.copy(fontSize = 14.sp), maxLines = 1)
                            }
                            HazeIcon(Lucide.EllipsisVertical, size = 22.dp, tint = c.text)
                        }
                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            val side = min(maxWidth.value - 24f, maxHeight.value - 8f).dp
                            CoverStage(
                                track, look, frame, coverFor(look, side, PhoneWidth),
                                colors = barColors(look, c, coverAccent, look.visualizerBars.coerceIn(8, 256)),
                                edge = edge, glowColor = glow, durationMs = track.durationMs, tick = { frame.frame },
                                interactive = false,
                            )
                        }
                        if (look.visualizer.isUnder) {
                            val colors = barColors(look, c, coverAccent, (look.visualizerBars / 2).coerceIn(16, 64))
                            Box(
                                Modifier.fillMaxWidth().padding(horizontal = 28.dp).height(54.dp).drawBehind {
                                    frame.frame
                                    drawUnder(frame, look, colors, look.barWidth.dp.toPx())
                                },
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                        Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
                                HText(
                                    track.name,
                                    Haze.type.headline.copy(fontSize = look.titleSize.sp, lineHeight = (look.titleSize * 1.18f).sp, fontWeight = FontWeight.ExtraBold),
                                    maxLines = 1,
                                )
                                Spacer(Modifier.height(3.dp))
                                HText(track.artistLine, Haze.type.subtitle.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium), color = c.text.copy(alpha = 0.72f), maxLines = 1)
                                if (look.showAlbum && track.album.isNotEmpty()) HText(track.album, Haze.type.bodySmall, color = c.muted.copy(alpha = 0.8f), maxLines = 1)
                            }
                            if (!center) {
                                Spacer(Modifier.width(12.dp))
                                HazeIcon(Solid.Heart, size = 26.dp, tint = c.accent)
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        if (look.progress != ProgressStyle.Ring && look.progress != ProgressStyle.Hidden) {
                            SeekBar(
                                look.progress, track.durationMs, state.playing && !resting, Modifier.padding(horizontal = 26.dp),
                                played = edge, rest = c.text.copy(alpha = 0.2f), showTimes = look.showTimes, tick = { frame.frame },
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        TransportRow(look, frame, Modifier.padding(horizontal = 10.dp), accent = c.accent, onAccent = c.onAccent)
                    }
                }
            }
        }
        // Takes the taps, so nothing in the copy can be pressed.
        Box(Modifier.matchParentSize().pointerInput(onTap) { detectTapGestures { onTap() } })
    }
}
