package app.atmos.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.atmos.core.motion.LocalMotionScale
import app.atmos.core.motion.Springs
import kotlin.math.roundToInt

/* ---------------------------------------------------------------------------------------------
 * The Settings visual system: grouped cards with inset dividers, section headers with an optional
 * overflow (reset with undo), compact rows, segmented choices, continuous sliders with value chips
 * and an animated "Advanced" disclosure. Everything here is presentation only: callers keep writing
 * the same store fields they always did.
 * ------------------------------------------------------------------------------------------- */

internal val CardShape = RoundedCornerShape(24.dp)
internal val Pill = RoundedCornerShape(50)
internal val RowPadding = 18.dp

/** The section a search result asked for; its header scrolls into view and the card briefly glows. */
internal val LocalSectionTarget = compositionLocalOf<String?> { null }
private val LocalSection = compositionLocalOf<String?> { null }

/** Shows a short message with an Undo action. */
internal fun interface SettingsUndo { fun show(message: String, undo: (() -> Unit)?) }
internal val LocalSettingsUndo = staticCompositionLocalOf { SettingsUndo { _, _ -> } }

/**
 * An overflow action in a section header. [run] performs it and returns how to undo it (or null).
 * With [confirm], a dialog asks first (for things that can't be undone).
 */
internal class SectionAction(val label: String, val confirm: String? = null, val done: String? = null, val run: () -> (() -> Unit)?)

@Composable internal fun motion(): Float = LocalMotionScale.current

// ---------------------------------------------------------------- Sections and cards

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SettingsSection(
    title: String?,
    supporting: String? = null,
    actions: List<SectionAction> = emptyList(),
    anchor: String? = title,
    content: @Composable () -> Unit,
) {
    val targeted = anchor != null && LocalSectionTarget.current == anchor
    val request = remember { BringIntoViewRequester() }
    val glow = remember { Animatable(0f) }
    LaunchedEffect(targeted) {
        if (targeted) {
            withFrameNanos { }
            request.bringIntoView()
            glow.snapTo(1f)
            glow.animateTo(0f, tween(1400, delayMillis = 350))
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = if (title == null) 6.dp else 20.dp)) {
        if (title != null) SectionHeader(title, supporting, actions, Modifier.bringIntoViewRequester(request))
        else Spacer(Modifier.height(0.dp).bringIntoViewRequester(request))
        val accent = MaterialTheme.colorScheme.primary
        SettingsCard(Modifier.drawWithContent {
            drawContent()
            if (glow.value > 0f) drawRoundRect(accent.copy(alpha = 0.7f * glow.value), cornerRadius = CornerRadius(24.dp.toPx()),
                style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        }) {
            CompositionLocalProvider(LocalSection provides anchor) { content() }
        }
    }
}

@Composable
private fun SectionHeader(title: String, supporting: String?, actions: List<SectionAction>, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().padding(start = 8.dp, bottom = 8.dp).heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, color = cs.primary, letterSpacing = 0.2.sp)
            supporting?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
        }
        if (actions.isNotEmpty()) SectionMenu(title, actions)
    }
}

@Composable
private fun SectionMenu(title: String, actions: List<SectionAction>) {
    var open by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf<SectionAction?>(null) }
    val undo = LocalSettingsUndo.current
    fun perform(a: SectionAction) {
        val back = a.run()
        undo.show(a.done ?: "$title reset", back)
    }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.offset(x = 8.dp)) {
            Icon(SettingsIcons.More, contentDescription = "$title options", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(open, onDismissRequest = { open = false }, shape = RoundedCornerShape(16.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
            actions.forEach { a ->
                DropdownMenuItem(text = { Text(a.label) },
                    leadingIcon = { Icon(SettingsIcons.Reset, null, Modifier.size(20.dp)) },
                    onClick = { open = false; if (a.confirm != null) confirming = a else perform(a) })
            }
        }
    }
    confirming?.let { a ->
        ConfirmDialog(a.label + "?", a.confirm ?: "", a.label, onDismiss = { confirming = null }) { confirming = null; perform(a) }
    }
}

@Composable
internal fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
}

@Composable
internal fun SettingsCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(), shape = CardShape, color = cs.surfaceContainer,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.35f))) {
        DividedColumn(content = content)
    }
}

private class DividerLines { var ys by mutableStateOf(IntArray(0)) }

/** A column that draws an inset hairline between its (non-empty) children. */
@Composable
internal fun DividedColumn(modifier: Modifier = Modifier, leading: Boolean = false, content: @Composable () -> Unit) {
    val color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    val lines = remember { DividerLines() }
    Layout(content, modifier.fillMaxWidth().drawWithContent {
        drawContent()
        val inset = RowPadding.toPx()
        lines.ys.forEach { y ->
            drawLine(color, Offset(inset, y.toFloat()), Offset(size.width - inset, y.toFloat()), strokeWidth = 1.dp.toPx() * 0.7f)
        }
    }) { measurables, constraints ->
        val child = constraints.copy(minHeight = 0)
        val placeables = measurables.map { it.measure(child) }
        val width = constraints.maxWidth.takeIf { constraints.hasBoundedWidth } ?: (placeables.maxOfOrNull { it.width } ?: 0)
        val ys = ArrayList<Int>()
        var y = 0
        var seen = leading
        placeables.forEach { p ->
            if (p.height > 0) { if (seen) ys += y; seen = true }
            y += p.height
        }
        val next = ys.toIntArray()
        // Read without observing (only the draw pass observes the lines), write only on change.
        if (!next.contentEquals(androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { lines.ys })) lines.ys = next
        layout(width, y) { var top = 0; placeables.forEach { it.place(0, top); top += it.height } }
    }
}

// ---------------------------------------------------------------- Rows

@Composable
internal fun RowShell(modifier: Modifier = Modifier, minHeight: Dp = 56.dp, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = minHeight).padding(horizontal = RowPadding, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
internal fun RowText(title: String, supporting: String?, enabled: Boolean = true, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = if (enabled) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.7f))
        supporting?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.7f)) }
    }
}

@Composable
internal fun IconTile(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.primary, size: Dp = 40.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(tint.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.55f), tint = tint)
    }
}

@Composable
internal fun ToggleRow(title: String, checked: Boolean, supporting: String? = null, enabled: Boolean = true,
    icon: ImageVector? = null, onChange: (Boolean) -> Unit) {
    RowShell(Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)) {
        icon?.let { IconTile(it, size = 36.dp); Spacer(Modifier.width(14.dp)) }
        RowText(title, supporting, enabled, Modifier.weight(1f).padding(end = 14.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
internal fun NavRow(title: String, subtitle: String?, icon: ImageVector?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    RowShell(modifier.clickable(onClickLabel = "Open", onClick = onClick), minHeight = 68.dp) {
        icon?.let { IconTile(it); Spacer(Modifier.width(14.dp)) }
        RowText(title, subtitle, true, Modifier.weight(1f).padding(end = 10.dp))
        Icon(SettingsIcons.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun ActionRow(title: String, subtitle: String? = null, icon: ImageVector? = null, enabled: Boolean = true,
    destructive: Boolean = false, onClick: () -> Unit) {
    val tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    RowShell(Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)) {
        icon?.let { Icon(it, null, Modifier.size(22.dp), tint = if (enabled) tint else tint.copy(alpha = 0.4f)); Spacer(Modifier.width(16.dp)) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                color = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** A short, muted note inside a card. */
@Composable
internal fun InfoRow(text: String, icon: ImageVector = SettingsIcons.Info) {
    Row(Modifier.fillMaxWidth().padding(horizontal = RowPadding, vertical = 12.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, Modifier.padding(top = 1.dp).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A row label for a small group inside a card (e.g. a list title). */
@Composable
internal fun CaptionRow(text: String) {
    Text(text.uppercase(), Modifier.fillMaxWidth().padding(start = RowPadding, end = RowPadding, top = 14.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelSmall, letterSpacing = 0.8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A trailing text action on a simple label row (list entries such as hidden apps). */
@Composable
internal fun ItemRow(title: String, subtitle: String? = null, action: String, destructive: Boolean = false, onAction: () -> Unit) {
    RowShell(minHeight = 52.dp) {
        RowText(title, subtitle, true, Modifier.weight(1f).padding(end = 8.dp))
        TextButton(onClick = onAction, modifier = Modifier.offset(x = 8.dp)) {
            Text(action, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        }
    }
}

// ---------------------------------------------------------------- Choices

/** All options visible: for two to five short options. */
@Composable
internal fun <T> SegmentedRow(title: String, options: List<T>, selected: T, label: (T) -> String, supporting: String? = null,
    enabled: Boolean = true, onPick: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = RowPadding, vertical = 14.dp)) {
        RowText(title, supporting, enabled)
        Spacer(Modifier.height(10.dp))
        Segmented(options.map(label), options.indexOf(selected), enabled, Modifier.testTag("choice:$title")) { onPick(options[it]) }
    }
}

@Composable
internal fun Segmented(labels: List<String>, selected: Int, enabled: Boolean = true, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val m = motion()
    val indicator = lerp(cs.surfaceContainerHigh, cs.primary, 0.42f)
    BoxWithConstraints(modifier.fillMaxWidth().height(48.dp).graphicsLayer { alpha = if (enabled) 1f else 0.5f }
        .clip(Pill).background(cs.surface.copy(alpha = 0.75f)).padding(4.dp)) {
        val n = labels.size.coerceAtLeast(1)
        val w = maxWidth / n
        val x by animateDpAsState(w * selected.coerceAtLeast(0), Springs.Snappy.spec(m), label = "segment")
        if (selected >= 0) Box(Modifier.offset(x = x).width(w).fillMaxHeight().shadow(2.dp, Pill).clip(Pill).background(indicator))
        Row(Modifier.fillMaxSize().selectableGroup()) {
            labels.forEachIndexed { i, text ->
                val on = i == selected
                val color by animateColorAsState(if (on) cs.onSurface else cs.onSurfaceVariant, Springs.Snappy.spec(m), label = "segmentInk")
                Box(Modifier.weight(1f).fillMaxHeight().clip(Pill)
                    .selectable(on, enabled = enabled, role = Role.RadioButton) { if (!on) onSelect(i) },
                    contentAlignment = Alignment.Center) {
                    Text(text, Modifier.padding(horizontal = 6.dp), color = color, style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Long lists: one row with the current value, a menu with the rest. */
@Composable
internal fun <T> DropdownRow(title: String, options: List<T>, selected: T, label: (T) -> String, supporting: String? = null,
    enabled: Boolean = true, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth()) {
        RowShell(Modifier.clickable(enabled = enabled, role = Role.DropdownList, onClickLabel = "Choose") { open = true }) {
            RowText(title, supporting, enabled, Modifier.weight(1f).padding(end = 12.dp))
            Text(label(selected).ifBlank { "Default" }, Modifier.widthIn(max = 168.dp), color = if (enabled) cs.primary else cs.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(SettingsIcons.ChevronDown, null, Modifier.padding(start = 4.dp).size(18.dp), tint = cs.onSurfaceVariant)
        }
        DropdownMenu(open, onDismissRequest = { open = false }, shape = RoundedCornerShape(16.dp), containerColor = cs.surfaceContainerHigh) {
            options.forEach { o ->
                val on = o == selected
                DropdownMenuItem(
                    text = { Text(label(o), fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal) },
                    leadingIcon = { if (on) Icon(SettingsIcons.Check, "Selected", Modifier.size(20.dp), tint = cs.primary) else Spacer(Modifier.size(20.dp)) },
                    onClick = { open = false; onPick(o) },
                )
            }
        }
    }
}

/** Options with a description each (e.g. models): radio rows. */
@Composable
internal fun <T> RadioRows(options: List<T>, selected: T, title: (T) -> String, detail: (T) -> String?, enabled: Boolean = true, onPick: (T) -> Unit) {
    Column(Modifier.selectableGroup()) {
        options.forEach { o ->
            RowShell(Modifier.selectable(o == selected, enabled = enabled, role = Role.RadioButton) { onPick(o) }, minHeight = 60.dp) {
                RadioButton(selected = o == selected, onClick = null, enabled = enabled)
                Spacer(Modifier.width(14.dp))
                RowText(title(o), detail(o), enabled, Modifier.weight(1f))
            }
        }
    }
}

// ---------------------------------------------------------------- Sliders

/**
 * A continuous slider with its value in a chip. [onLive] follows the finger (for previews);
 * [onFinished] commits once, on release, rounded to [step].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    display: (Float) -> String,
    supporting: String? = null,
    enabled: Boolean = true,
    ends: Pair<String, String>? = null,
    step: Float = if (range.endInclusive - range.start > 2f) 1f else 0.01f,
    onLive: ((Float) -> Unit)? = null,
    onFinished: (Float) -> Unit,
) {
    var pending by remember(value) { mutableFloatStateOf(value.coerceIn(range)) }
    var dragging by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(start = RowPadding, end = RowPadding, top = 14.dp, bottom = if (ends == null) 4.dp else 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RowText(title, supporting, enabled, Modifier.weight(1f).padding(end = 12.dp))
            ValueChip(display(pending), dragging, enabled)
        }
        Slider(
            value = pending,
            onValueChange = { pending = it; dragging = true; onLive?.invoke(it) },
            onValueChangeFinished = {
                dragging = false
                val snapped = (((pending - range.start) / step).roundToInt() * step + range.start).coerceIn(range)
                pending = snapped
                onLive?.invoke(snapped)
                onFinished(snapped)
            },
            valueRange = range,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = title },
            thumb = { SliderThumb(enabled, dragging) },
            track = { state -> SliderTrack(state, enabled) },
        )
        ends?.let { (a, b) ->
            Row(Modifier.fillMaxWidth().offset(y = (-6).dp)) {
                Text(a, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text(b, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun ValueChip(text: String, active: Boolean, enabled: Boolean = true) {
    val cs = MaterialTheme.colorScheme
    val m = motion()
    val bg by animateColorAsState(if (active) cs.primary.copy(alpha = 0.26f) else cs.surface.copy(alpha = 0.75f), Springs.Snappy.spec(m), label = "chip")
    val ink by animateColorAsState(if (active) cs.primary else if (enabled) cs.onSurface else cs.onSurfaceVariant, Springs.Snappy.spec(m), label = "chipInk")
    val scale by animateFloatAsState(if (active) 1.08f else 1f, Springs.Snappy.spec(m), label = "chipScale")
    Box(Modifier.graphicsLayer { scaleX = scale; scaleY = scale }.clip(Pill).background(bg)
        .animateContentSize(Springs.Snappy.spec(m)).padding(horizontal = 11.dp, vertical = 5.dp)) {
        Text(text, color = ink, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SliderThumb(enabled: Boolean, dragging: Boolean) {
    val m = motion()
    val size by animateDpAsState(if (dragging) 26.dp else 22.dp, Springs.Snappy.spec(m), label = "thumb")
    Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size).shadow(3.dp, CircleShape).background(if (enabled) Color.White else Color(0xFF9A9AA2), CircleShape))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SliderTrack(state: SliderState, enabled: Boolean) {
    val cs = MaterialTheme.colorScheme
    val active = if (enabled) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.5f)
    val inactive = cs.onSurface.copy(alpha = 0.12f).compositeOver(cs.surfaceContainer)
    val span = (state.valueRange.endInclusive - state.valueRange.start).takeIf { it > 0f } ?: 1f
    val fraction = ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f)
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val r = CornerRadius(size.height / 2f)
        drawRoundRect(inactive, cornerRadius = r)
        if (fraction > 0f) drawRoundRect(active, size = Size((size.width * fraction).coerceAtLeast(size.height), size.height), cornerRadius = r)
    }
}

// ---------------------------------------------------------------- Disclosure

/** Fine-tuning that stays out of the way until asked for. Opens by itself when search points at its section. */
@Composable
internal fun AdvancedGroup(summary: String, title: String = "Advanced", content: @Composable () -> Unit) {
    val section = LocalSection.current
    val target = LocalSectionTarget.current
    var open by rememberSaveable(section, title) { mutableStateOf(section != null && section == target) }
    val m = motion()
    val turn by animateFloatAsState(if (open) 180f else 0f, Springs.Snappy.spec(m), label = "disclosure")
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        RowShell(Modifier.clickable(onClickLabel = if (open) "Hide $title" else "Show $title") { open = !open }
            .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }) {
            Icon(SettingsIcons.Tune, null, Modifier.size(22.dp), tint = cs.primary)
            Spacer(Modifier.width(16.dp))
            RowText(title, if (open) null else summary, true, Modifier.weight(1f))
            Icon(SettingsIcons.ChevronDown, null, Modifier.size(20.dp).rotate(turn), tint = cs.onSurfaceVariant)
        }
        AnimatedVisibility(open,
            enter = expandVertically(Springs.Fluid.spec(m), expandFrom = Alignment.Top) + fadeIn(Springs.Fluid.spec(m)),
            exit = shrinkVertically(Springs.Snappy.spec(m), shrinkTowards = Alignment.Top) + fadeOut(Springs.Snappy.spec(m))) {
            DividedColumn(Modifier.background(cs.surface.copy(alpha = 0.32f)), leading = true, content = content)
        }
    }
}

/** Content that appears and disappears with a short, smooth size change (e.g. a strength slider under a toggle). */
@Composable
internal fun Reveal(visible: Boolean, content: @Composable () -> Unit) {
    val m = motion()
    AnimatedVisibility(visible,
        enter = expandVertically(Springs.Fluid.spec(m)) + fadeIn(Springs.Fluid.spec(m)),
        exit = shrinkVertically(Springs.Snappy.spec(m)) + fadeOut(Springs.Snappy.spec(m))) { Column { content() } }
}

// ---------------------------------------------------------------- Search

@Composable
internal fun SearchField(query: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, autoFocus: Boolean = false, onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    TextField(
        value = query, onValueChange = onChange, singleLine = true,
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp).focusRequester(focus),
        placeholder = { Text("Find a setting", color = cs.onSurfaceVariant) },
        leadingIcon = { Icon(SettingsIcons.Search, null, Modifier.size(22.dp), tint = cs.onSurfaceVariant) },
        trailingIcon = if (query.isNotEmpty()) ({
            IconButton(onClick = { onChange("") }) { Icon(SettingsIcons.Close, "Clear search", Modifier.size(20.dp)) }
        }) else null,
        shape = Pill,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onDone() }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = cs.surfaceContainerHigh, unfocusedContainerColor = cs.surfaceContainer,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
        ),
    )
}

/** A filled pill button used inside cards. */
@Composable
internal fun CardButton(text: String, icon: ImageVector? = null, enabled: Boolean = true, tonal: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val bg = if (tonal) lerp(cs.surfaceContainerHigh, cs.primary, 0.22f) else cs.primary
    val ink = if (tonal) cs.onSurface else cs.onPrimary
    Row(modifier.heightIn(min = 48.dp).clip(Pill).background(if (enabled) bg else cs.onSurface.copy(alpha = 0.1f))
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        icon?.let { Icon(it, null, Modifier.size(18.dp), tint = if (enabled) ink else cs.onSurfaceVariant); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = if (enabled) ink else cs.onSurfaceVariant)
    }
}

/** A row holding one or more buttons, padded like the other rows. */
@Composable
internal fun ButtonRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = RowPadding, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

/** A little circular status dot, e.g. "ready". */
@Composable
internal fun StatusDot(color: Color) {
    Box(Modifier.size(8.dp).clip(CircleShape).background(color).border(1.dp, color.copy(alpha = 0.4f), CircleShape))
}
