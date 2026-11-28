package haze.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import haze.settings.CoverShape
import haze.settings.LlmProvider
import haze.settings.PlayerLook
import haze.ui.components.Chip
import haze.ui.components.HSlider
import haze.ui.components.HText
import haze.ui.components.IconBtn
import haze.ui.components.Tag
import haze.ui.components.Toggle
import haze.ui.components.pressable
import haze.ui.components.readableOn
import haze.ui.components.rowPress
import haze.ui.icons.HazeIcon
import haze.ui.icons.Lucide
import haze.ui.icons.Solid
import haze.ui.player.PlayerLookPreview
import haze.ui.shapes.coverShape
import haze.ui.theme.Haze
import haze.ui.theme.Palette
import haze.ui.theme.Themes
import haze.ui.theme.parseHex
import kotlin.math.roundToInt

/** A small heading and the card under it that holds a few settings. */
@Composable
internal fun SettingsGroup(title: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = Haze.colors
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (title != null) {
            HText(
                title.uppercase(), Haze.type.caption.copy(fontSize = 12.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.SemiBold),
                Modifier.padding(start = 8.dp, top = 26.dp, bottom = 10.dp), color = c.muted, maxLines = 1,
            )
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Haze.shapes.large)).background(c.surface).padding(vertical = 6.dp), content = content)
    }
}

private val rowTitle @Composable get() = Haze.type.subtitle.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Medium)

/** A setting's name and what it does, with something on the right (a switch, a value, an arrow). */
@Composable
internal fun SettingRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
    trailing: @Composable (RowScope.() -> Unit)? = null,
) {
    val c = Haze.colors
    val text = if (danger) c.danger else if (enabled) c.text else c.text.copy(alpha = 0.4f)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (onClick != null && enabled) Modifier.rowPress(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            HazeIcon(icon, size = 22.dp, tint = if (danger) c.danger else c.text.copy(alpha = 0.8f))
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            HText(title, rowTitle, color = text)
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                HText(subtitle, Haze.type.bodySmall, color = if (enabled) c.muted else c.muted.copy(alpha = 0.5f))
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
internal fun ToggleRow(title: String, subtitle: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    SettingRow(title, subtitle, onClick = { onChange(!checked) }, enabled = enabled) {
        Toggle(checked, { if (enabled) onChange(it) }, Modifier.graphicsLayer { alpha = if (enabled) 1f else 0.4f })
    }
}

/** A link to another page or site. */
@Composable
internal fun LinkRow(title: String, subtitle: String? = null, icon: ImageVector? = null, external: Boolean = false, onClick: () -> Unit) {
    SettingRow(title, subtitle, icon, onClick) {
        HazeIcon(if (external) Lucide.ExternalLink else Lucide.ChevronRight, size = if (external) 18.dp else 20.dp, tint = Haze.colors.muted)
    }
}

@Composable
internal fun SliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    subtitle: String? = null,
    step: Float = 1f,
    label: (Float) -> String = { it.roundToInt().toString() },
    onChange: (Float) -> Unit,
) {
    val c = Haze.colors
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            HText(title, rowTitle, Modifier.weight(1f), maxLines = 1)
            HText(label(value), Haze.type.label.copy(fontSize = 14.sp), color = c.accent, maxLines = 1)
        }
        if (subtitle != null) {
            Spacer(Modifier.height(2.dp))
            HText(subtitle, Haze.type.bodySmall, Modifier.padding(horizontal = 16.dp), color = c.muted)
        }
        HSlider(value, onChange, range, Modifier.padding(horizontal = 4.dp), step = step)
    }
}

/** A choice of a few options, as chips that wrap onto more lines. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> ChoiceRow(title: String, options: List<T>, selected: T, subtitle: String? = null, label: (T) -> String, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        HText(title, rowTitle)
        if (subtitle != null) {
            Spacer(Modifier.height(2.dp))
            HText(subtitle, Haze.type.bodySmall, color = Haze.colors.muted)
        }
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { o -> Chip(label(o), o == selected, { onSelect(o) }) }
        }
    }
}

/**
 * A text setting. It keeps what you type itself, so typing never waits for the settings to save;
 * [secret] hides it behind dots with a button to show it.
 */
@Composable
internal fun TextRow(
    title: String,
    value: String,
    placeholder: String,
    subtitle: String? = null,
    secret: Boolean = false,
    singleLine: Boolean = true,
    onChange: (String) -> Unit,
) {
    val c = Haze.colors
    var text by remember { mutableStateOf(value) }
    var shown by remember { mutableStateOf(!secret) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        HText(title, rowTitle)
        if (subtitle != null) {
            Spacer(Modifier.height(2.dp))
            HText(subtitle, Haze.type.bodySmall, color = c.muted)
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(Haze.shapes.medium)).background(c.raised).padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).padding(vertical = 13.dp), contentAlignment = Alignment.CenterStart) {
                if (text.isEmpty()) HText(placeholder, Haze.type.body, color = c.muted, maxLines = if (singleLine) 1 else 4)
                BasicTextField(
                    text,
                    { text = it; onChange(it) },
                    Modifier.fillMaxWidth(),
                    singleLine = singleLine,
                    textStyle = Haze.type.body.copy(color = c.text),
                    cursorBrush = SolidColor(c.accent),
                    visualTransformation = if (secret && !shown) PasswordVisualTransformation() else VisualTransformation.None,
                )
            }
            if (secret) IconBtn(if (shown) Lucide.EyeOff else Lucide.Eye, { shown = !shown }, size = 18.dp, box = 40.dp, tint = c.muted, description = if (shown) "Hide" else "Show")
            else Spacer(Modifier.width(10.dp))
        }
    }
}

private val swatches = listOf(
    "#ff5c8a", "#ff6b4a", "#ff9f1c", "#ffd23f", "#7ed957", "#1ed760",
    "#2ec4b6", "#3da9fc", "#5b7cff", "#9b6bff", "#d85cff", "#f4f4f6",
)

/** A colour: a row of swatches, a "none" swatch when [none] says what empty means, and a hex box. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColorRow(title: String, value: String, subtitle: String? = null, none: String? = null, onChange: (String) -> Unit) {
    val c = Haze.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HText(title, rowTitle, Modifier.weight(1f))
            HText(value.ifBlank { none ?: "" }.uppercase(), Haze.type.label, color = c.muted, maxLines = 1)
        }
        if (subtitle != null) {
            Spacer(Modifier.height(2.dp))
            HText(subtitle, Haze.type.bodySmall, color = c.muted)
        }
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (none != null) {
                val selected = value.isBlank()
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(c.raised)
                        .border(if (selected) 2.5.dp else 1.dp, if (selected) c.text else c.outline, CircleShape)
                        .pressable { onChange("") },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(16.dp)) {
                        drawLine(c.muted, Offset(0f, size.height), Offset(size.width, 0f), 2.dp.toPx())
                    }
                }
            }
            swatches.forEach { hex ->
                val color = parseHex(hex) ?: return@forEach
                val selected = value.equals(hex, ignoreCase = true)
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(color)
                        .border(if (selected) 2.5.dp else 1.dp, if (selected) c.text else c.outline, CircleShape)
                        .pressable { onChange(hex) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) HazeIcon(Lucide.Check, size = 18.dp, tint = readableOn(color))
                }
            }
        }
    }
}

/** The themes as little pictures of the app in each one's colours. */
@Composable
internal fun ThemePicker(selected: String, onSelect: (String) -> Unit) {
    val c = Haze.colors
    LazyRow(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(Themes.names, key = { it }) { name ->
            val on = name == selected
            Column(Modifier.width(86.dp).pressable { onSelect(name) }, horizontalAlignment = Alignment.CenterHorizontally) {
                ThemeSwatch(Themes.preset(name), on, Modifier.fillMaxWidth().height(132.dp))
                Spacer(Modifier.height(8.dp))
                HText(Themes.label(name), Haze.type.caption.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold), color = if (on) c.accent else c.text, maxLines = 1)
            }
        }
    }
}

/** The themes in a grid, three to a row (first-run setup). */
@Composable
internal fun ThemeGrid(selected: String, onSelect: (String) -> Unit) {
    val c = Haze.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Themes.names.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { name ->
                    val on = name == selected
                    Column(Modifier.weight(1f).pressable { onSelect(name) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        ThemeSwatch(Themes.preset(name), on, Modifier.fillMaxWidth().aspectRatio(0.72f))
                        Spacer(Modifier.height(8.dp))
                        HText(Themes.label(name), Haze.type.label, color = if (on) c.accent else c.text, maxLines = 1)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ThemeSwatch(p: Palette, selected: Boolean, modifier: Modifier) {
    val c = Haze.colors
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier.clip(shape).background(p.background)
            .border(if (selected) 2.5.dp else 1.dp, if (selected) c.accent else c.outline, shape)
            .padding(9.dp),
    ) {
        Column {
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(9.dp))
                    .background(Brush.linearGradient(listOf(p.accent, lerp(p.accent, p.background, 0.6f)))),
            )
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth(0.8f).height(6.dp).clip(CircleShape).background(p.text))
            Spacer(Modifier.height(5.dp))
            Box(Modifier.fillMaxWidth(0.5f).height(5.dp).clip(CircleShape).background(p.muted.copy(alpha = 0.7f)))
        }
        Box(Modifier.align(Alignment.BottomEnd).size(20.dp).clip(CircleShape).background(p.accent), contentAlignment = Alignment.Center) {
            HazeIcon(Solid.Play, size = 10.dp, tint = p.onAccent)
        }
        if (selected) {
            Box(Modifier.align(Alignment.TopEnd).size(20.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) {
                HazeIcon(Lucide.Check, size = 12.dp, tint = c.onAccent)
            }
        }
    }
}

/** The cover (or play button) shapes, drawn. */
@Composable
internal fun ShapePicker(title: String, selected: CoverShape, waves: Int, depth: Float, onSelect: (CoverShape) -> Unit) {
    val c = Haze.colors
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp)) {
        HText(title, rowTitle, Modifier.padding(horizontal = 16.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(CoverShape.entries, key = { it.name }) { shape ->
                val on = shape == selected
                val grow by animateFloatAsState(if (on) 1f else 0.82f, spring(dampingRatio = 0.55f), label = "shape")
                Column(Modifier.width(64.dp).pressable { onSelect(shape) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(60.dp).clip(RoundedCornerShape(16.dp)).background(if (on) c.accent.copy(alpha = 0.16f) else c.raised),
                        contentAlignment = Alignment.Center,
                    ) {
                        val outline = remember(shape, waves, depth) { coverShape(shape, waves, depth) }
                        Box(
                            Modifier.size(40.dp * grow).clip(outline)
                                .background(if (on) Brush.linearGradient(listOf(c.accent, lerp(c.accent, Color.White, 0.35f))) else SolidColor(c.text.copy(alpha = 0.5f))),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    HText(shape.label, Haze.type.caption, color = if (on) c.accent else c.muted, maxLines = 1)
                }
            }
        }
    }
}

/** The ready-made Now Playing looks, each as a small picture of the player. */
@Composable
internal fun LookPicker(current: PlayerLook, cardWidth: androidx.compose.ui.unit.Dp = 104.dp, onPick: (String) -> Unit) {
    val c = Haze.colors
    LazyRow(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(PlayerLook.PRESETS, key = { it }) { name ->
            val look = remember(name) { PlayerLook.preset(name) }
            val on = current == look
            val shape = RoundedCornerShape(16.dp)
            Column(Modifier.width(cardWidth), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(cardWidth * 2.06f).clip(shape).border(if (on) 2.5.dp else 1.dp, if (on) c.accent else c.outline, shape)) {
                    PlayerLookPreview(look, Modifier.fillMaxSize(), still = true) { onPick(name) }
                }
                Spacer(Modifier.height(8.dp))
                HText(name, Haze.type.label, color = if (on) c.accent else c.text, maxLines = 1)
            }
        }
    }
}

private fun note(p: LlmProvider): String = when (p) {
    LlmProvider.Groq -> "Free and fast"
    LlmProvider.Ollama -> "Free, runs on your own computer"
    LlmProvider.OpenAI -> "GPT, or any service that works like it"
    LlmProvider.Anthropic -> "Claude; good, but costs more"
    LlmProvider.Gemini -> "Google's models"
    LlmProvider.Mistral -> "Mistral's models"
    LlmProvider.OpenRouter -> "Many models, some of them free"
    LlmProvider.DeepSeek -> "DeepSeek's models"
    LlmProvider.Xai -> "Grok"
    LlmProvider.Cerebras -> "Very fast, with a free tier"
}

/** Which AI service the DJ thinks with, as a list to pick one from. */
@Composable
internal fun ProviderPicker(selected: LlmProvider, onSelect: (LlmProvider) -> Unit) {
    val c = Haze.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        LlmProvider.entries.forEach { p ->
            val on = p == selected
            Row(
                Modifier.fillMaxWidth().rowPress { onSelect(p) }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val dot by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.6f), label = "radio")
                Box(
                    Modifier.size(22.dp).border(2.dp, if (on) c.accent else c.muted.copy(alpha = 0.6f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(11.dp * dot).clip(CircleShape).background(c.accent))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    HText(p.label.substringBefore(" ("), rowTitle, maxLines = 1)
                    HText(note(p), Haze.type.bodySmall, color = c.muted, maxLines = 1)
                }
                if (p == LlmProvider.Groq || p == LlmProvider.Ollama) Tag("Works best")
            }
        }
    }
}

/** A paragraph inside a settings card. */
@Composable
internal fun NoteText(text: String) {
    HText(text, Haze.type.bodySmall.copy(lineHeight = 19.sp), Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), color = Haze.colors.muted)
}
