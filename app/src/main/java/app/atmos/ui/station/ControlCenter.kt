package app.atmos.ui.station

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.progressSemantics
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.atmos.atmos
import app.atmos.core.motion.LocalMotionScale
import app.atmos.core.motion.Springs
import app.atmos.search.Calculator
import app.atmos.station.DeviceState
import app.atmos.station.FAVORITE_COUNT
import app.atmos.station.QuickControl
import app.atmos.station.replaceFavorite
import app.atmos.station.timerIntent
import app.atmos.ui.LauncherController
import app.atmos.ui.common.Glyphs
import app.atmos.ui.glass.LocalPalette
import app.atmos.ui.theme.Flex
import kotlin.math.roundToInt

private fun QuickControl.glyph(): ImageVector = when (this) {
    QuickControl.Torch -> Glyphs.Flash
    QuickControl.Timer -> Glyphs.Timer
    QuickControl.Calculator -> Glyphs.Calc
    QuickControl.Camera -> Glyphs.Camera
    QuickControl.Alarm -> Glyphs.Alarm
    QuickControl.Calendar -> Glyphs.Calendar
    QuickControl.Display -> Glyphs.Sun
    QuickControl.Storage -> Glyphs.Folder
    QuickControl.Cast -> Glyphs.Cast
    QuickControl.Location -> Glyphs.Navigate
    QuickControl.Quiet -> Glyphs.Moon
    QuickControl.Saver -> Glyphs.Battery
    QuickControl.Apps -> Glyphs.Grid
    QuickControl.Airplane -> Glyphs.Plane
    QuickControl.Data -> Glyphs.Bars
    QuickControl.Hotspot -> Glyphs.Hotspot
}

private fun Context.message(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

/** OEMs sometimes omit a Settings panel. Try its full page before reporting unavailability. */
private fun Context.openTool(intent: Intent, fallback: String? = null) {
    fun launch(i: Intent) = runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    if (!launch(intent) && (fallback == null || !launch(Intent(fallback)))) message("Unavailable on this device")
}

@Composable
internal fun ControlCenter(
    controller: LauncherController, device: DeviceState?, controls: List<QuickControl>, active: Boolean,
    date: String, onEdit: () -> Unit, modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val motion = LocalMotionScale.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    var tool by rememberSaveable { mutableStateOf<QuickControl?>(null) }
    var slot by rememberSaveable { mutableIntStateOf(-1) }
    val editing = slot >= 0
    val torch = if (active) ctx.atmos.device.torchOn.collectAsStateWithLifecycle().value else device?.torchOn == true

    fun expand(value: Boolean) {
        if (value == expanded) return
        expanded = value
        if (!value) slot = -1
        controller.haptics.tick()
    }
    fun editFavorite(index: Int) {
        tool = null
        expanded = true
        slot = index.coerceAtMost(FAVORITE_COUNT - 1)
        controller.haptics.longPress()
    }
    fun activate(item: QuickControl) {
        if (editing) {
            ctx.atmos.station.update { it.copy(controls = it.controls.replaceFavorite(slot, item)) }
            slot = -1
            expanded = false
            controller.haptics.confirm()
            return
        }
        controller.haptics.tick()
        when (item) {
            QuickControl.Torch -> if (!ctx.atmos.device.toggleTorch()) ctx.message("Torch unavailable. Check if the camera is in use.")
            QuickControl.Calculator, QuickControl.Timer -> {
                tool = item.takeUnless { it == tool }
                expanded = false
            }
            else -> item.intent()?.let {
                val fallback = when (item) {
                    QuickControl.Hotspot -> Settings.ACTION_WIRELESS_SETTINGS
                    QuickControl.Quiet -> Settings.ACTION_SOUND_SETTINGS
                    else -> null
                }
                ctx.openTool(it, fallback)
            }
        }
    }

    BackHandler(enabled = active && (expanded || tool != null) && controller.sheet == app.atmos.ui.Sheet.None && !controller.menu.isOpen) {
        if (expanded) expand(false) else tool = null
    }
    Column(
        modifier.fillMaxWidth().testTag("controls").stationSurface(RoundedCornerShape(32.dp))
            .background(if (p.isLight) Color.White.copy(alpha = 0.23f) else Color(0xff12131a).copy(alpha = 0.35f))
            .background(Brush.linearGradient(listOf(p.accent.copy(alpha = 0.13f), Color.Transparent, p.accentAlt.copy(alpha = 0.08f))))
            .animateContentSize(Springs.Fluid.spec(motion))
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 2.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Station", color = p.onGlass, fontFamily = Flex.family(610, 98f, 32f), fontSize = 30.sp, letterSpacing = (-0.8).sp)
                Body(date, muted = true, size = 13.sp)
            }
            ControlIcon(Glyphs.Edit, "Edit Station", onEdit)
            Spacer(Modifier.width(6.dp))
            ControlIcon(Glyphs.Gear, "System settings") { ctx.openTool(Intent(Settings.ACTION_SETTINGS)) }
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val network = device?.network
            val connected = network != null && network != "Offline"
            Connection(Modifier.weight(1f), if (network == "Mobile") Glyphs.Bars else Glyphs.Wifi,
                "Internet", network ?: "Connections", connected) {
                ctx.openTool(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY), Settings.ACTION_WIRELESS_SETTINGS)
            }
            Connection(Modifier.weight(1f), Glyphs.Bluetooth, "Bluetooth", "Pair devices", false) {
                ctx.openTool(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            }
        }
        MediaVolume(active)
        if (editing) {
            Body("Choose a favorite, then its replacement", size = 13.sp, lines = 2,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(FAVORITE_COUNT) { index ->
                    PadKey((index + 1).toString(), Modifier.weight(1f), index == slot) { slot = index }
                }
            }
        }
        val shown = if (expanded) controls else controls.take(FAVORITE_COUNT)
        val columns = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f) 2 else 4
        shown.chunked(columns).forEachIndexed { row, items ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items.forEachIndexed { col, item ->
                    val i = row * columns + col
                    val selected = if (editing) slot == i else item == tool || item == QuickControl.Torch && torch
                    Shortcut(item, selected, Modifier.weight(1f), onTap = { activate(item) }, onHold = { editFavorite(i) })
                }
            }
        }
        if (expanded) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
                ActionChip(if (editing) "Cancel" else "Edit favorites", if (editing) Glyphs.Close else Glyphs.Pin) {
                    if (editing) slot = -1 else editFavorite(0)
                }
            }
        }
        if (tool != null && !expanded) {
            ToolPanel(tool!!, onClose = { tool = null })
        }
        val angle by animateFloatAsState(if (expanded) 180f else 0f, Springs.Snappy.spec(motion), label = "expand")
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(CircleShape).testTag("control-expand")
            .pointerInput(Unit) {
                var drag = 0f
                val threshold = 22.dp.toPx()
                detectVerticalDragGestures(onDragStart = { drag = 0f }, onDragEnd = {
                    if (drag > threshold) expand(true) else if (drag < -threshold) expand(false)
                }) { _, dy -> drag += dy }
            }
            .clickable(role = Role.Button) { expand(!expanded) }, horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically) {
            Body(if (expanded) "Fewer controls" else "More controls", size = 13.sp)
            Spacer(Modifier.width(6.dp))
            Image(Glyphs.Down, null, Modifier.size(16.dp).rotate(angle), colorFilter = ColorFilter.tint(p.onGlass))
        }
    }
}

@Composable
private fun ControlIcon(icon: ImageVector, label: String, onTap: () -> Unit) {
    val p = LocalPalette.current
    Box(Modifier.size(44.dp).clip(CircleShape).background(p.onGlass.copy(alpha = 0.09f))
        .clickable(role = Role.Button, onClick = onTap), contentAlignment = Alignment.Center) {
        Image(icon, label, Modifier.size(21.dp), colorFilter = ColorFilter.tint(p.onGlass))
    }
}

@Composable
private fun Connection(modifier: Modifier, icon: ImageVector, title: String, subtitle: String, connected: Boolean, onTap: () -> Unit) {
    val p = LocalPalette.current
    val ink = if (connected) { if (p.isLight) Color.White else Color(0xff10141c) } else p.onGlass
    val bg = if (connected) p.accent else p.onGlass.copy(alpha = 0.10f)
    Row(modifier.clip(RoundedCornerShape(22.dp)).background(bg).clickable(role = Role.Button, onClick = onTap)
        .heightIn(min = 70.dp).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(icon, null, Modifier.size(23.dp), colorFilter = ColorFilter.tint(if (icon == Glyphs.Bluetooth) lerp(p.onGlass, Color(0xff549fff), 0.55f) else ink))
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontFamily = Flex.uiMedium, fontSize = 14.sp, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontFamily = Flex.ui, fontSize = 12.sp, color = ink.copy(alpha = 0.84f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Shortcut(item: QuickControl, selected: Boolean, modifier: Modifier, onTap: () -> Unit, onHold: () -> Unit) {
    val p = LocalPalette.current
    val color = when (item) {
        QuickControl.Torch, QuickControl.Display, QuickControl.Alarm, QuickControl.Saver -> Color(0xffffb543)
        QuickControl.Camera, QuickControl.Data, QuickControl.Cast, QuickControl.Hotspot -> Color(0xff60c6ff)
        QuickControl.Timer, QuickControl.Storage, QuickControl.Location, QuickControl.Calendar -> Color(0xff51d8b3)
        else -> Color(0xffb897ff)
    }
    val ink = lerp(p.onGlass, color, if (p.isLight) 0.46f else 0.76f)
    val scale by animateFloatAsState(if (selected) 1.08f else 1f, Springs.Snappy.spec(LocalMotionScale.current), label = "favorite")
    Column(modifier.clip(RoundedCornerShape(18.dp)).testTag("quick-" + item.name)
        .combinedClickable(role = Role.Button, onClick = onTap, onLongClickLabel = "Edit favorites", onLongClick = onHold)
        .padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(49.dp).clip(CircleShape).background(if (selected) ink else ink.copy(alpha = 0.14f))
            .border(1.dp, ink.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
            Image(item.glyph(), null, Modifier.size(23.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                colorFilter = ColorFilter.tint(if (selected) { if (p.isLight) Color.White else Color.Black } else ink))
        }
        Spacer(Modifier.height(6.dp))
        Text(item.label, color = p.onGlass, fontFamily = Flex.uiMedium, fontSize = 12.sp, textAlign = TextAlign.Center,
            lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MediaVolume(active: Boolean) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val audio = remember(ctx) { ctx.getSystemService(AudioManager::class.java) }
    val stream = AudioManager.STREAM_MUSIC
    var max by remember { mutableIntStateOf(1) }
    var level by remember { mutableIntStateOf(0) }
    var previous by rememberSaveable { mutableIntStateOf(0) }
    var fixed by remember { mutableStateOf(false) }
    var adjusting by remember { mutableStateOf(false) }
    fun refresh() {
        runCatching {
            max = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
            level = audio.getStreamVolume(stream).coerceIn(0, max)
            fixed = audio.isVolumeFixed
        }.onFailure { fixed = true }
    }
    fun change(value: Int) {
        if (value == level) return
        if (level > 0) previous = level
        runCatching {
            audio.setStreamVolume(stream, value.coerceIn(0, max), 0)
            level = value.coerceIn(0, max)
        }.onFailure { fixed = true; ctx.message("Use the system volume panel") }
    }
    fun panel() = ctx.openTool(Intent(Settings.Panel.ACTION_VOLUME), Settings.ACTION_SOUND_SETTINGS)
    DisposableEffect(ctx, active) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { if (!adjusting) refresh() }
        }
        if (active) {
            refresh()
            runCatching { ctx.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, observer) }
        }
        onDispose { if (active) ctx.contentResolver.unregisterContentObserver(observer) }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        ControlIcon(if (level > 0) Glyphs.Speaker else Glyphs.Mute, if (level > 0) "Mute media" else "Unmute media") {
            if (fixed) panel() else {
                change(if (level > 0) 0 else if (previous > 0) previous else (max / 3).coerceAtLeast(1))
                refresh()
            }
        }
        VolumeTrack(level, max, active && !fixed, Modifier.weight(1f).padding(horizontal = 7.dp),
            change = { adjusting = true; change(it) }, finish = { if (adjusting) { adjusting = false; refresh() } })
        ControlIcon(Glyphs.Sliders, "All volume controls", ::panel)
    }
}

/** Decide the axis before the page drag sees this gesture. Vertical motion still scrolls the list. */
@Composable
private fun VolumeTrack(
    level: Int, max: Int, enabled: Boolean, modifier: Modifier, change: (Int) -> Unit, finish: () -> Unit,
) {
    val p = LocalPalette.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val update by rememberUpdatedState(change)
    val release by rememberUpdatedState(finish)
    val progress by animateFloatAsState(level.toFloat() / max, Springs.Snappy.spec(LocalMotionScale.current), label = "volume")
    Row(modifier.heightIn(min = 46.dp).clip(CircleShape).testTag("media-volume")
        .background(p.onGlass.copy(alpha = 0.10f))
        .drawBehind {
            val width = size.width * progress.coerceIn(0f, 1f)
            drawRect(p.accent.copy(alpha = 0.30f), Offset(if (rtl) size.width - width else 0f, 0f), Size(width, size.height))
            if (width > 5.dp.toPx() && width < size.width - 5.dp.toPx()) {
                val x = if (rtl) size.width - width else width
                drawLine(p.accent, Offset(x, 9.dp.toPx()), Offset(x, size.height - 9.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
            }
        }
        .progressSemantics(level.toFloat(), 0f..max.toFloat(), max - 1)
        .semantics {
            if (enabled) setProgress { update(it.roundToInt().coerceIn(0, max)); release(); true }
            else disabled()
        }
        .pointerInput(enabled, max, rtl) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var dragging = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (ch.isConsumed || event.changes.size > 1) break
                        val distance = ch.position - down.position
                        if (!dragging && distance.getDistance() > viewConfiguration.touchSlop) {
                            if (abs(distance.y) >= abs(distance.x)) break
                            dragging = true
                        }
                        if (dragging || !ch.pressed) {
                            ch.consume()
                            val x = (ch.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            update(((if (rtl) 1f - x else x) * max).roundToInt())
                        }
                        if (!ch.pressed) break
                    }
                } finally {
                    release()
                }
            }
        }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Body("Media volume", size = 13.sp, modifier = Modifier.weight(1f))
        Body("${(100f * level / max).roundToInt()}%", size = 13.sp)
    }
}

@Composable
private fun ToolPanel(tool: QuickControl, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(20.dp))
        .background(p.onGlass.copy(alpha = 0.07f)).padding(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Body(if (tool == QuickControl.Timer) "Start a timer" else "Calculator", modifier = Modifier.weight(1f).padding(start = 6.dp))
            ControlIcon(Glyphs.Close, "Close tool", onClose)
        }
        if (tool == QuickControl.Timer) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(5, 15, 25, null).forEach { minutes ->
                    PadKey(minutes?.let { "${it}m" } ?: "Other", Modifier.weight(1f), true) {
                        ctx.openTool(timerIntent(minutes))
                    }
                }
            }
        } else {
            var expression by rememberSaveable { mutableStateOf("") }
            val result = remember(expression) { Calculator.evaluate(expression) }
            Column(Modifier.fillMaxWidth().padding(8.dp), horizontalAlignment = Alignment.End) {
                Body(expression.ifEmpty { "0" }, muted = true, lines = 2)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (result != null) ControlIcon(Glyphs.Copy, "Copy result") {
                        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("result", result))
                        ctx.message("Result copied")
                    }
                    Spacer(Modifier.weight(1f))
                    Text(result ?: expression.ifEmpty { "0" }, fontSize = 25.sp, color = p.onGlass, fontFamily = Flex.uiMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(5f), textAlign = TextAlign.End)
                }
            }
            listOf("C()÷", "789×", "456-", "123+", ".0⌫=").forEach { line ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    line.forEach { key ->
                        PadKey(key.toString(), Modifier.weight(1f), !key.isDigit() && key != '.') {
                            expression = when (key) {
                                'C' -> ""
                                '⌫' -> expression.dropLast(1)
                                '=' -> result?.takeIf { it.length <= 48 } ?: expression.also { ctx.message("Check the expression") }
                                else -> (expression + key).take(48)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PadKey(label: String, modifier: Modifier, accent: Boolean, onTap: () -> Unit) {
    val p = LocalPalette.current
    Box(modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp))
        .background(if (accent) p.accent.copy(alpha = 0.18f) else p.onGlass.copy(alpha = 0.08f))
        .clickable(role = Role.Button, onClick = onTap), contentAlignment = Alignment.Center) { Body(label, size = 16.sp) }
}
