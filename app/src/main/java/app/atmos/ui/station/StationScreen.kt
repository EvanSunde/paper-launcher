package app.atmos.ui.station

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.provider.Settings
import android.text.format.DateFormat
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import app.atmos.ui.common.pressable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.atmos.atmos
import app.atmos.data.UsageAccess
import app.atmos.notify.LiveItem
import app.atmos.notify.NeedItem
import app.atmos.station.CalendarSource
import app.atmos.station.Capture
import app.atmos.station.CaptureSource
import app.atmos.station.DeviceState
import app.atmos.station.HealthToday
import app.atmos.station.Module
import app.atmos.station.StationCandidate
import app.atmos.station.chooseStationNow
import app.atmos.station.ScreenTimeSource
import app.atmos.station.HealthSource
import androidx.compose.ui.graphics.asImageBitmap
import app.atmos.station.ScreenTime
import app.atmos.station.Weather
import app.atmos.station.Widgets
import app.atmos.ui.common.ReorderColumn
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.Canvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.mutableFloatStateOf
import app.atmos.ui.LauncherController
import app.atmos.ui.common.Glyphs
import app.atmos.ui.common.MenuItem
import app.atmos.ui.common.MenuRequest
import app.atmos.ui.glass.LocalPalette
import app.atmos.ui.common.LocalSettings
import app.atmos.ui.glass.glass
import app.atmos.ui.home.rememberMinute
import app.atmos.ui.theme.Flex
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Data the Station loads while it is on screen; refreshed every minute, never in the background. */
class StationData {
    var device by mutableStateOf<DeviceState?>(null)
    var screenTime by mutableStateOf<ScreenTime?>(null)
    var weather by mutableStateOf<Weather?>(null)
    var health by mutableStateOf<HealthToday?>(null)
    var capture by mutableStateOf<Capture?>(null)
}

@Composable
fun StationScreen(controller: LauncherController, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val app = ctx.atmos
    val palette = LocalPalette.current
    val hub = app.notifications
    val live by hub.live.collectAsStateWithLifecycle()
    val needs by hub.needs.collectAsStateWithLifecycle()
    val codes by hub.codes.collectAsStateWithLifecycle()
    val media by hub.media.collectAsStateWithLifecycle()
    val digest by hub.digest.collectAsStateWithLifecycle()
    val layout by app.station.layout.collectAsStateWithLifecycle()
    val reminders by app.reminders.items.collectAsStateWithLifecycle()
    val notes by app.notes.items.collectAsStateWithLifecycle()
    val stacks by app.widgets.stacks.collectAsStateWithLifecycle()
    val data = remember { StationData() }
    val visible = controller.stationVisible
    var editing by remember { mutableStateOf(false) }
    val now = rememberMinute()

    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val active = visible && lifecycle == Lifecycle.State.RESUMED
    val list = rememberLazyListState()
    LaunchedEffect(editing) { if (editing) list.scrollToItem(0) }
    LaunchedEffect(active, layout.weatherCity, layout.hidden) {
        while (active) {
            controller.refreshEvents()
            data.device = runCatching { app.device.read() }.getOrNull()
            data.screenTime = runCatching { ScreenTimeSource.today(ctx) }.getOrNull()
            if (Module.Health !in layout.hidden) data.health = runCatching { HealthSource.today(ctx) }.getOrNull()
            if (Module.Captures !in layout.hidden) data.capture = CaptureSource.latest(ctx)
            if (Module.Weather !in layout.hidden) data.weather = app.weather.get(layout.weatherCity)
            delay(60_000)
        }
    }

    val modules = remember(layout) { app.station.ordered(layout) }
    val events = controller.events

    val currentActions = buildList {
        if (CalendarSource.granted(ctx)) events.filter {
            !it.allDay && it.end > now && it.begin - now <= 15 * 60_000L
        }.forEach { event ->
            CalendarSource.joinIntent(event)?.let { intent ->
                val inProgress = event.begin <= now
                add(StationAction(
                    StationCandidate("join:${event.id}", Module.Today, 2, if (inProgress) 2f else 1f - (event.begin - now) / 900_000f),
                    event.title, if (inProgress) "Meeting in progress" else "Starts in " + duration(event.begin - now),
                    "Join", Glyphs.Calendar,
                ) { runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess })
            }
        }
        reminders.asSequence().filter { !it.done && it.time != null && it.time - now in -30 * 60_000L..10 * 60_000L }
            .take(3).forEach { reminder ->
                val due = requireNotNull(reminder.time) <= now
                add(StationAction(StationCandidate("reminder:${reminder.id}", Module.Reminders, 1, if (due) 0.9f else 0.55f),
                    reminder.text, if (due) "Reminder due" else "Reminder coming up", "Done", Glyphs.Check) {
                    if (app.reminders.items.value.none { it.id == reminder.id && !it.done }) false
                    else { app.reminders.toggle(reminder.id); true }
                })
            }
        media?.takeIf { !it.playing && it.position > 0 && it.title.isNotBlank() }?.let { m ->
            add(StationAction(StationCandidate("resume:${m.pkg}:${m.title}", Module.Media, 1, 0.7f),
                m.title, "Paused in " + hub.appLabel(m.pkg), "Resume", Glyphs.Play) {
                val player = hub.media()?.takeIf { it.packageName == m.pkg && it.metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) == m.title }
                player != null && runCatching { player.transportControls.play() }.isSuccess
            })
        }
    }
    // Pick once per visit, after the swipe has settled. Refreshing content can hide an expired
    // action but cannot replace it beneath the user's finger until the next visit.
    var selected by remember(visible) { mutableStateOf<String?>(null) }
    val fullyOpen by remember(controller) { derivedStateOf { controller.stationProgress >= 0.995f } }
    val chosen = chooseStationNow(currentActions.map { it.candidate }, layout.hidden) { app.station.habit(it, now) }
    LaunchedEffect(fullyOpen, chosen?.key, layout.adaptive) {
        if (fullyOpen && layout.adaptive && selected == null && chosen != null) {
            delay(180)
            selected = chosen.key
        }
    }
    val featured = if (layout.adaptive && !editing) currentActions.firstOrNull {
        it.candidate.key == selected && it.candidate.module !in layout.hidden
    } else null

    // Live and inbox stay distinct from the fixed tool grid.
    class Card(val key: String, val small: Boolean, val content: @Composable (Modifier) -> Unit)
    val cards = buildList {
        codes.forEach { c ->
            add(Card("code:" + c.key, false) { m ->
                Tile("Code from ${hub.appLabel(c.pkg)}", Glyphs.Sparkle, m, tint = palette.accent) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Big(c.code.chunked(3).joinToString(" "), 32.sp, weight = 650)
                        Spacer(Modifier.weight(1f))
                        ActionChip("Copy", Glyphs.Check, strong = true) {
                            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("code", c.code)); controller.haptics.confirm()
                        }
                    }
                }
            })
        }
        live.forEach { item -> add(Card("live:" + item.key, false) { m -> LiveTile(controller, item, now, m) }) }
        if (needs.isNotEmpty()) add(Card("needs", false) { m -> NeedsTile(controller, needs, m) })
        modules.forEach { mod ->
            when (mod) {
                Module.Media -> media?.let { md -> add(Card("media", false) { m -> MediaTile(controller, md, m) }) }
                Module.Today -> if (CalendarSource.granted(ctx) && events.isNotEmpty()) add(Card("today", false) { m -> TodayTile(controller, events, now, m) })
                Module.Reminders -> add(Card("reminders", false) { m -> RemindersTile(controller, reminders, m) })
                Module.Notes -> add(Card("notes", false) { m -> NotesTile(controller, notes, m) })
                Module.Device -> data.device?.let { d -> add(Card("device", true) { m -> DeviceTile(controller, d, m) }) }
                Module.ScreenTime -> data.screenTime?.let { st -> add(Card("screen", true) { m -> ScreenTimeTile(controller, st, hub.receivedToday, m) }) }
                Module.Weather -> data.weather?.let { w -> add(Card("weather", true) { m -> WeatherTile(w, m) }) }
                Module.Health -> add(Card("health", data.health?.let { it.steps != null || it.sleepMinutes != null } == true) { m -> HealthTile(controller, data.health, m) })
                Module.Captures -> data.capture?.let { c -> add(Card("capture", false) { m -> CaptureTile(controller, c, m) }) }
                Module.Digest -> if (digest.isNotEmpty()) add(Card("digest", false) { m -> DigestTile(controller, digest, m) })
                Module.Widgets -> {
                    stacks.forEach { st -> add(Card("w:" + st.id, false) { m -> Box(m) { WidgetStackTile(controller, st) } }) }
                    add(Card("addwidget", false) { m -> Row(m.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { ActionChip("Add widget", Glyphs.Widget) { controller.openWidgetPicker() } } })
                }
            }
        }
    }
    val singleColumn = LocalSettings.current.stationSingleColumn
    // Pair consecutive small cards into rows.
    val rows = buildList<List<Card>> {
        var pending: Card? = null
        cards.forEach { c ->
            if (c.small && !singleColumn) { if (pending == null) pending = c else { add(listOf(pending!!, c)); pending = null } }
            else { pending?.let { add(listOf(it)); pending = null }; add(listOf(c)) }
        }
        pending?.let { add(listOf(it)) }
    }
    val progress = { controller.stationProgress }

    val date = remember(now) {
        SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEMMMMd"), Locale.getDefault()).format(Date(now))
    }
    LazyColumn(
        modifier.fillMaxSize().statusBarsPadding().imePadding().testTag("station"), state = list,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (!editing) item("control-center") {
            ControlCenter(controller, data.device, layout.controls, active, date,
                onEdit = { editing = true; controller.haptics.tick() },
                modifier = Modifier.animateItem().stationItem(progress, 0))
        }
        if (editing) item("edit-done") {
            Box(Modifier.fillMaxWidth().animateItem()) {
                Box(Modifier.align(AbsoluteAlignment.CenterRight)) { ActionChip("Done", Glyphs.Check, strong = true) { editing = false } }
            }
        }
        if (editing) item("edit") { EditPanel(controller, Modifier.animateItem()) }
        if (editing) {
            val setup = setupItems(controller, layout.hidden)
            if (setup.isNotEmpty()) item("setup") {
                Tile("Optional connections", Glyphs.Sparkle, Modifier.fillMaxWidth()) {
                    setup.forEach { (label, action) ->
                        Row(Modifier.padding(vertical = 3.dp)) { ActionChip(label, Glyphs.Check, onTap = action) }
                    }
                }
            }
        }
        featured?.let { action ->
            item("station-now") {
                NowTile(action, Modifier.animateItem()) {
                    if (action.perform()) {
                        app.station.used(action.candidate.module)
                        selected = ""
                        controller.haptics.confirm()
                    }
                }
            }
        }
        val liveRows = rows.takeWhile { row -> row.first().let { it.key.startsWith("code:") || it.key.startsWith("live:") || it.key == "needs" } }.size
        rows.forEachIndexed { i, row ->
            if (i == 0 && liveRows > 0) item("station-live-label") { StationSection("Live & inbox") }
            if (i == liveRows) item("station-tools-label") { StationSection("Your tools") }
            item(row.joinToString("+") { it.key }) {
                val m = Modifier.animateItem().stationItem(progress, i + 1)
                if (row.size == 1) row[0].content(m.fillMaxWidth())
                else Row(m.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { c -> c.content(Modifier.weight(1f)) }
                }
            }
        }
        if (!editing) item("edit-station") {
            Box(Modifier.fillMaxWidth().animateItem().stationItem(progress, rows.size + 1), contentAlignment = Alignment.Center) {
                ActionChip("Edit Station", Glyphs.Edit) { editing = true; controller.haptics.tick() }
            }
        }
    }
}

@Composable
private fun StationSection(title: String) {
    val p = LocalPalette.current
    // A quiet label, not a button: soft shadow for legibility over the wallpaper.
    Text(title.uppercase(), fontFamily = Flex.uiMedium, fontSize = 11.5.sp, letterSpacing = 1.4.sp,
        style = TextStyle(color = p.onGlassMuted, shadow = androidx.compose.ui.graphics.Shadow(
            if (p.isLight) Color.White.copy(alpha = 0.6f) else Color.Black.copy(alpha = 0.55f), blurRadius = 8f)),
        modifier = Modifier.padding(start = 9.dp, top = 5.dp))
}

private data class StationAction(
    val candidate: StationCandidate,
    val title: String,
    val reason: String,
    val label: String,
    val icon: ImageVector,
    val perform: () -> Boolean,
)

@Composable
private fun NowTile(action: StationAction, modifier: Modifier = Modifier, onAct: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(30.dp)
    Box(modifier.fillMaxWidth().stationSurface(shape).testTag("station-now")) {
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
            listOf(p.accent.copy(alpha = 0.17f), p.accentAlt.copy(alpha = 0.06f), Color.Transparent),
        )))
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Image(action.icon, null, Modifier.size(17.dp), colorFilter = ColorFilter.tint(p.onGlass))
                Text("NOW", color = p.onGlassMuted, fontSize = 11.sp, letterSpacing = 1.8.sp)
            }
            Spacer(Modifier.height(9.dp))
            Text(action.title, color = p.onGlass, fontSize = 27.sp, lineHeight = 31.sp, fontFamily = Flex.family(620, 96f, 26f),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Body(action.reason, muted = true)
            Spacer(Modifier.height(9.dp))
            Box(Modifier.fillMaxWidth()) {
                Box(Modifier.align(AbsoluteAlignment.CenterRight)) { ActionChip(action.label, action.icon, strong = true, onTap = onAct) }
            }
        }
    }
}

private fun setupItems(controller: LauncherController, hidden: Set<Module>): List<Pair<String, () -> Unit>> {
    val ctx = controller.view.context
    val app = ctx.atmos
    return buildList {
        if (!app.notifications.isAccessGranted()) add("Allow notification access (Live, Needs you, media)" to { controller.startIntent(app.notifications.accessIntent()) })
        if (!UsageAccess.granted(ctx)) add("Allow usage access (screen time, better predictions)" to { controller.startIntent(UsageAccess.intent()) })
        if (Module.Today !in hidden && !CalendarSource.granted(ctx)) add("Show your calendar" to { controller.requestPermission(android.Manifest.permission.READ_CALENDAR) })
        if (!app.reminders.canNotify()) add("Allow reminder notifications" to { controller.requestPermission(android.Manifest.permission.POST_NOTIFICATIONS) })
        if (Module.Captures !in hidden && !CaptureSource.granted(ctx)) add("Show recent screenshots" to { controller.requestPermission(CaptureSource.permission()) })
    }
}

@Composable
private fun LiveTile(controller: LauncherController, item: LiveItem, now: Long, modifier: Modifier = Modifier) {
    val hub = LocalContext.current.atmos.notifications
    Tile("Live · ${hub.appLabel(item.pkg)}", Glyphs.Sparkle, modifier, tint = LocalPalette.current.accentAlt, onTap = { hub.openLive(item) }) {
        Body(item.title, lines = 1, size = 16.sp)
        if (item.text.isNotBlank()) Body(item.text, muted = true, lines = 2)
        item.chronometerBase?.let { base ->
            var t by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(base, controller.stationVisible) { while (controller.stationVisible) { t = System.currentTimeMillis(); delay(1000) } }
            val s = kotlin.math.abs(t - base) / 1000
            Big(if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60), 26.sp)
        }
        item.progress?.let { Spacer(Modifier.height(10.dp)); Progress(it) }
    }
}

@Composable
private fun NeedsTile(controller: LauncherController, needs: List<NeedItem>, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val app = ctx.atmos
    Tile("Needs you · ${needs.size}", Glyphs.Bell2, modifier, tint = LocalPalette.current.accent) {
        needs.forEachIndexed { i, n ->
            if (i > 0) Box(Modifier.fillMaxWidth().padding(vertical = 10.dp).height(0.8.dp).background(LocalPalette.current.glassEdge.copy(alpha = 0.4f)))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Body(n.sender, size = 15.sp, modifier = Modifier.weight(1f))
                Body(app.notifications.appLabel(n.pkg) + " · " + ago(n.time), muted = true, size = 12.sp)
            }
            Body(n.text, muted = false, lines = 2, size = 14.sp)
            Body(n.reason, muted = true, size = 12.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = TileGap) {
                val remindAt = n.suggestedTime?.let { it - 30 * 60_000L }?.takeIf { it > System.currentTimeMillis() } ?: (System.currentTimeMillis() + 3_600_000L)
                ActionChip("Remind " + timeLabel(ctx, remindAt), Glyphs.Bell2, strong = true) {
                    app.reminders.add("Reply to ${n.sender}: ${n.text.take(60)}", remindAt, source = "needs"); app.notifications.done(n.key); controller.haptics.confirm()
                }
                ActionChip("Open") { if (app.notifications.open(n.key, n.pkg)) app.notifications.done(n.key) }
                ActionChip("Done", Glyphs.Check) { app.notifications.done(n.key) }
                ActionChip("…") {
                    controller.menu.open(MenuRequest(androidx.compose.ui.geometry.Rect(200f, 600f, 600f, 700f), n.sender, listOf(
                        MenuItem("Remind tonight", Glyphs.Moon) { app.reminders.add("Reply to ${n.sender}", tonight(), "needs"); app.notifications.done(n.key) },
                        MenuItem("Remind tomorrow morning", Glyphs.Sun) { app.reminders.add("Reply to ${n.sender}", tomorrowMorning(), "needs"); app.notifications.done(n.key) },
                        MenuItem("Not important", Glyphs.Ban) { app.notifications.notImportant(n.key) },
                    )))
                }
            }
        }
    }
}

/**
 * Now playing: keep the artwork sharp in its thumbnail and let its color tint the Station glass;
 * controls read the player's live state (never a remembered one), so play after pause always works.
 */
@Composable
private fun MediaTile(controller: LauncherController, m: app.atmos.notify.MediaState, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val hub = ctx.atmos.notifications
    val palette = LocalPalette.current
    val tintAmount = LocalSettings.current.mediaArtTint.coerceIn(0f, 1f)
    val tint = m.artColor?.let { lerp(palette.accent, it, 0.78f) } ?: palette.accent
    // Ink follows the lit card: dark on bright artwork, light on dark artwork.
    val artLit = m.artBlur != null && m.artColor != null && tintAmount > 0.3f
    val onArt = if (artLit) (if (m.artColor!!.luminance() > 0.5f) Color(0xFF14151B) else Color.White) else palette.onGlass
    val shape = RoundedCornerShape(28.dp)
    fun toggle() {
        hub.media()?.let { c ->
            val wasPlaying = c.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING
            val sent = runCatching { if (wasPlaying) c.transportControls.pause() else c.transportControls.play() }.isSuccess
            if (sent && !wasPlaying) ctx.atmos.station.used(Module.Media)
        }
        controller.haptics.confirm()
    }
    Box(modifier.fillMaxWidth().stationSurface(shape)) {
        // The album art lights the card: its blurred colours behind, washed toward the art's main colour.
        m.artBlur?.takeIf { tintAmount > 0f }?.let { blur ->
            Image(blur, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alpha = (0.30f + 0.55f * tintAmount).coerceAtMost(0.85f))
        }
        if (m.artColor != null && tintAmount > 0f) {
            Box(Modifier.matchParentSize().background(Brush.linearGradient(
                listOf(tint.copy(alpha = 0.40f * tintAmount), tint.copy(alpha = 0.15f * tintAmount), Color.Transparent),
            )))
        }
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(88.dp).graphicsLayer { shadowElevation = 18f; this.shape = RoundedCornerShape(18.dp); clip = true }.background(Color.Black.copy(alpha = 0.2f))) {
                    m.art?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(hub.appLabel(m.pkg), style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 12.sp, color = onArt.copy(alpha = 0.7f)), maxLines = 1)
                    Text(m.title, style = TextStyle(fontFamily = Flex.family(640, 96f, 24f), fontSize = 18.sp, color = onArt), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(m.artist, style = TextStyle(fontFamily = Flex.ui, fontSize = 14.sp, color = onArt.copy(alpha = 0.75f)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(14.dp))
            if (m.duration > 0) StationMediaProgress(m, controller.stationVisible, onArt) { position ->
                hub.media()?.transportControls?.seekTo(position)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                MediaButton(Glyphs.SkipPrev, onArt, 44.dp) { hub.media()?.transportControls?.skipToPrevious(); controller.haptics.tick() }
                MediaButton(if (m.playing) Glyphs.Pause else Glyphs.Play, onArt, 62.dp, filled = true) { toggle() }
                MediaButton(Glyphs.SkipNext, onArt, 44.dp) { hub.media()?.transportControls?.skipToNext(); controller.haptics.tick() }
            }
        }
    }
}

@Composable
private fun MediaButton(icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, size: androidx.compose.ui.unit.Dp, filled: Boolean = false, onTap: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(if (filled) color.copy(alpha = 0.92f) else Color.Transparent).pressable(onTap),
        contentAlignment = Alignment.Center,
    ) {
        Image(icon, null, Modifier.size(size * 0.42f), colorFilter = ColorFilter.tint(if (filled) (if (color == Color.White) Color(0xFF14141A) else Color.White) else color))
    }
}

@Composable
private fun StationMediaProgress(m: app.atmos.notify.MediaState, visible: Boolean, ink: Color, onSeek: (Long) -> Unit) {
    var t by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(visible, m.playing, m.updatedAt) {
        t = android.os.SystemClock.elapsedRealtime()
        while (visible && m.playing) { delay(250); t = android.os.SystemClock.elapsedRealtime() }
    }
    val seek by androidx.compose.runtime.rememberUpdatedState(onSeek)
    val advanced = if (m.playing && m.updatedAt > 0) (t - m.updatedAt).coerceAtLeast(0L) else 0L
    val position = (m.position + advanced).coerceIn(0L, m.duration)
    Progress(position.toFloat() / m.duration, Modifier.pointerInput(m.duration) {
        detectTapGestures { at -> seek(((at.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f) * m.duration).toLong()) }
    }, color = ink)
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(mmss(position), style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 11.sp, color = ink.copy(alpha = 0.76f)), modifier = Modifier.weight(1f))
        Text("-" + mmss(m.duration - position), style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 11.sp, color = ink.copy(alpha = 0.76f)))
    }
}

private fun mmss(ms: Long): String { val t = ms / 1000; return "%d:%02d".format(t / 60, t % 60) }

@Composable
private fun TodayTile(controller: LauncherController, events: List<app.atmos.station.Event>, now: Long, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    Tile("Today", Glyphs.Calendar, modifier) {
        events.take(5).forEachIndexed { i, e ->
            if (i > 0) Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.pointerInput(e.id) { detectTapGestures { controller.startIntent(CalendarSource.openIntent(e)) } }) {
                Dot(Color(e.color or 0xFF000000.toInt()))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Body(e.title)
                    val start = if (e.allDay) "All day" else DateFormat.getTimeFormat(ctx).format(Date(e.begin))
                    val delta = e.begin - now
                    val rel = when { e.allDay -> ""; delta in 1..3_600_000L -> " · in ${duration(delta)}"; delta <= 0 && e.end > now -> " · now"; else -> "" }
                    Body(start + rel + (e.location?.let { " · $it" } ?: ""), muted = true, size = 12.sp)
                }
                CalendarSource.joinIntent(e)?.let { j -> ActionChip("Join", strong = true) { controller.startIntent(j) } }
                    ?: CalendarSource.directionsIntent(e)?.let { d -> ActionChip("Directions") { controller.startIntent(d) } }
            }
        }
    }
}

@Composable
private fun RemindersTile(controller: LauncherController, items: List<app.atmos.station.Reminder>, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val app = ctx.atmos
    var input by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    var all by rememberSaveable { mutableStateOf(false) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    fun schedule(at: Long? = null) {
        if (input.isBlank()) return
        val r = if (at == null) app.reminders.addNatural(input) else app.reminders.add(input, at)
        input = ""
        focus.clearFocus()
        controller.haptics.confirm()
        if (r.time != null && !app.reminders.canNotify()) controller.requestPermission(android.Manifest.permission.POST_NOTIFICATIONS)
    }
    Tile("Reminders", Glyphs.Bell2, modifier, trailing = { if (items.any { it.done }) ActionChip("Clear done") { app.reminders.clearDone() } }) {
        InputLine(input, "Add a reminder, e.g. call Dad 7pm", onChange = { input = it }) { schedule() }
        if (input.isNotBlank()) {
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionChip("15 min") { schedule(System.currentTimeMillis() + 900_000L) }
                ActionChip("1 hour") { schedule(System.currentTimeMillis() + 3_600_000L) }
                ActionChip("Add", Glyphs.Plus, strong = true) { schedule() }
            }
        }
        (if (all) items else items.take(4)).forEach { r ->
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clickable {
                    app.reminders.toggle(r.id)
                    if (!r.done) app.station.used(Module.Reminders)
                    selected = null
                    controller.haptics.tick()
                }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(22.dp).clip(CircleShape).background(if (r.done) LocalPalette.current.accent else LocalPalette.current.glassTint)
                        .border(1.4.dp, LocalPalette.current.accent, CircleShape), contentAlignment = Alignment.Center) {
                        if (r.done) Image(Glyphs.Check, "Completed", Modifier.size(14.dp), colorFilter = ColorFilter.tint(LocalPalette.current.glassTint.copy(alpha = 1f)))
                    }
                }
                Row(Modifier.weight(1f).clickable { selected = if (selected == r.id) null else r.id }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Body(r.text, muted = r.done, lines = 3)
                        r.time?.let { Body(timeLabel(ctx, it), muted = true, size = 12.sp) }
                    }
                    Image(if (selected == r.id) Glyphs.Up else Glyphs.Down, "Reminder actions", Modifier.size(18.dp),
                        colorFilter = ColorFilter.tint(LocalPalette.current.onGlassMuted))
                }
            }
            if (selected == r.id) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!r.done) {
                        ActionChip("In 15 min", Glyphs.Timer) {
                            app.reminders.reschedule(r.id, System.currentTimeMillis() + 900_000L)
                            selected = null
                            if (!app.reminders.canNotify()) controller.requestPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        }
                        ActionChip("Tomorrow") {
                            app.reminders.reschedule(r.id, tomorrowMorning())
                            selected = null
                            if (!app.reminders.canNotify()) controller.requestPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    ActionChip("Delete", Glyphs.Trash) { app.reminders.delete(r.id); selected = null }
                }
            }
        }
        if (items.size > 4) ActionChip(if (all) "Show less" else "All reminders (${items.size})") { all = !all }
        if (items.any { !it.done && it.time != null } && !app.reminders.canExact()) {
            Spacer(Modifier.height(6.dp))
            ActionChip("Allow precise alerts", Glyphs.Alarm) { controller.startIntent(app.reminders.exactIntent()) }
        }
    }
}

@Composable
private fun NotesTile(controller: LauncherController, notes: List<app.atmos.station.Note>, modifier: Modifier = Modifier) {
    val app = LocalContext.current.atmos
    var input by rememberSaveable { mutableStateOf("") }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editText by rememberSaveable { mutableStateOf("") }
    var checklist by rememberSaveable { mutableStateOf(false) }
    var all by rememberSaveable { mutableStateOf(false) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    fun save() {
        if (input.isBlank()) return
        app.notes.add(if (checklist) checklistText(input) else input)
        input = ""
        focus.clearFocus()
        controller.haptics.confirm()
    }
    Tile("Notes", Glyphs.Note, modifier, trailing = {
        ActionChip(if (checklist) "Note" else "Checklist", if (checklist) Glyphs.Note else Glyphs.Check) { checklist = !checklist }
    }) {
        InputLine(input, if (checklist) "One item per line" else "Write a quick note", onChange = { input = it }, single = false) { save() }
        if (input.isNotBlank()) Row(Modifier.padding(top = 8.dp)) { ActionChip(if (checklist) "Save checklist" else "Save note", Glyphs.Check, strong = true) { save() } }
        (if (all) notes else notes.take(3)).forEach { n ->
            var bounds by remember(n.id) { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
            Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(LocalPalette.current.glassTint).padding(12.dp)
                .onGloballyPositioned { bounds = it.boundsInRoot() }
                .pointerInput(n, editingId) {
                    if (editingId == n.id) return@pointerInput
                    detectTapGestures(
                        onTap = { editingId = n.id; editText = n.text },
                        onLongPress = { o ->
                            controller.haptics.longPress()
                            controller.menu.open(MenuRequest(bounds, "Note", listOf(
                                MenuItem(if (n.pinned) "Unpin" else "Pin", Glyphs.Pin) { app.notes.togglePin(n.id) },
                                MenuItem("Copy", Glyphs.Note) { controller.view.context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("note", n.text)) },
                                MenuItem("Delete", Glyphs.Trash, destructive = true) { app.notes.delete(n.id) },
                            )))
                        },
                    )
                }) {
                if (editingId == n.id) {
                    InputLine(editText, "", onChange = { editText = it }, single = false) { app.notes.update(n.id, editText); editingId = null }
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionChip("Cancel") { editingId = null }
                        if (editText.isNotBlank()) ActionChip("Save", Glyphs.Check, strong = true) { app.notes.update(n.id, editText); editingId = null }
                    }
                } else n.text.lines().take(6).forEachIndexed { li, line ->
                    val check = line.startsWith("[ ]") || line.startsWith("[x]")
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = if (check) Modifier.pointerInput(n.id to li) { detectTapGestures { app.notes.toggleLine(n.id, li) } } else Modifier) {
                        if (check) { Body(if (line.startsWith("[x]")) "☑" else "☐"); Spacer(Modifier.width(6.dp)) }
                        Body(if (check) line.drop(3).trim() else line, muted = line.startsWith("[x]"), lines = 2)
                    }
                }
            }
        }
        if (notes.size > 3) ActionChip(if (all) "Show less" else "All notes (${notes.size})") { all = !all }
    }
}

internal fun checklistText(input: String): String = input.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
    .joinToString("\n") { if (it.startsWith("[ ]") || it.startsWith("[x]")) it else "[ ] $it" }

@Composable
private fun DeviceTile(controller: LauncherController, d: DeviceState, modifier: Modifier = Modifier) {
    SmallTile("Battery", if (d.charging) Glyphs.Bolt else Glyphs.Battery, modifier, onTap = { controller.startIntent(Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ring(d.battery / 100f, 52.dp, color = if (d.battery <= 15 && !d.charging) LocalPalette.current.accentAlt else null) {
                Body("${d.battery}%", size = 13.sp)
            }
            Spacer(Modifier.width(9.dp))
            Body(d.minutesToFull?.let { duration(it * 60_000L) + " to full" } ?: d.minutesLeft?.let { "~" + duration(it * 60_000L) + " left" }
                ?: if (d.charging) "Charging" else "%.0f°C".format(d.tempC), size = 12.sp, lines = 3)
        }
        if (d.storageTotalGb > 0f) {
            Column(Modifier.fillMaxWidth().clickable { controller.startIntent(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)) }
                .padding(top = 12.dp, bottom = 3.dp)) {
                Progress(1f - d.storageFreeGb / d.storageTotalGb)
                Body("%.1f GB free".format(d.storageFreeGb), size = 12.sp, muted = true, modifier = Modifier.padding(top = 5.dp))
            }
        }
    }
}

@Composable
private fun ScreenTimeTile(controller: LauncherController, s: ScreenTime, notificationsToday: Int, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    SmallTile("Screen time", Glyphs.Bars, modifier) {
        Big(duration(s.todayMs), 30.sp, weight = 520)
        if (s.averageMs > 0) {
            val pace = s.averageMs * hourFraction()
            val ratio = if (pace > 0) (s.todayMs / pace).coerceIn(0f, 2f) else 1f
            Spacer(Modifier.height(8.dp))
            Progress(ratio / 2f, color = if (ratio > 1.15f) LocalPalette.current.accentAlt else null)
            Body(if (ratio > 1.1f) "Above usual pace" else if (ratio < 0.9f) "Below usual pace" else "About usual", muted = true, size = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
        Body("${s.pickups} pickups · $notificationsToday alerts", muted = true, size = 12.sp, lines = 2)
        if (s.top.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            ActionChip(if (expanded) "Less" else "Top apps", if (expanded) Glyphs.Up else Glyphs.Down) {
                expanded = !expanded
                controller.haptics.tick()
            }
            if (expanded) s.top.forEach { (name, time) ->
                Row(Modifier.fillMaxWidth().padding(top = 7.dp)) {
                    Body(name, modifier = Modifier.weight(1f), size = 12.sp)
                    Body(duration(time), size = 12.sp, muted = true)
                }
            }
        }
    }
}

private fun hourFraction(): Float {
    val c = java.util.Calendar.getInstance()
    return (c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)) / 1440f
}

@Composable
private fun WeatherTile(w: Weather, modifier: Modifier = Modifier) {
    SmallTile(w.place, Glyphs.Sun, modifier) {
        Big("%.0f°".format(w.tempC), 40.sp, weight = 340)
        Body(w.summary, muted = true, size = 13.sp)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            w.hourly.take(4).forEach { (h, t) -> Column(horizontalAlignment = Alignment.CenterHorizontally) { Body("%02d".format(h), muted = true, size = 10.5.sp); Body("%.0f°".format(t), size = 12.sp) } }
        }
    }
}

@Composable
private fun HealthTile(controller: LauncherController, h: HealthToday?, modifier: Modifier = Modifier) {
    if (h == null || (h.steps == null && h.sleepMinutes == null)) {
        Tile("Activity", Glyphs.Steps, modifier, trailing = { ActionChip("Connect", Glyphs.Open) { controller.requestHealth() } }) {
            Body("No steps or sleep recorded. Check Health Connect access and your data sources.", muted = true, size = 13.sp, lines = 3)
        }
        return
    }
    SmallTile("Activity", Glyphs.Steps, modifier) {
        h.steps?.let { st ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Ring(st / 8000f, 58.dp) { Image(Glyphs.Steps, null, Modifier.size(18.dp), colorFilter = ColorFilter.tint(LocalPalette.current.accent)) }
                Spacer(Modifier.width(10.dp))
                Column { Body("%,d".format(st), size = 17.sp); Body("steps", muted = true, size = 12.sp) }
            }
        }
        h.sleepMinutes?.let { Spacer(Modifier.height(8.dp)); Body(duration(it * 60_000L) + " sleep", muted = true, size = 13.sp) }
    }
}

@Composable
private fun CaptureTile(controller: LauncherController, c: Capture, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var thumb by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(c.uri) {
        thumb = runCatching { ctx.contentResolver.loadThumbnail(c.uri, android.util.Size(300, 600), null) }.getOrNull()?.asImageBitmap()
    }
    Tile("Screenshot · ${ago(c.time)}", Glyphs.Image, modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 64.dp, height = 110.dp).clip(RoundedCornerShape(12.dp)).background(LocalPalette.current.glassTint)) {
                thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            Spacer(Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionChip("Share", strong = true) { controller.startIntent(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/*").putExtra(Intent.EXTRA_STREAM, c.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share")) }
                ActionChip("Edit") { controller.startIntent(Intent(Intent.ACTION_EDIT).setDataAndType(c.uri, "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)) }
                ActionChip("Open") { controller.startIntent(Intent(Intent.ACTION_VIEW).setDataAndType(c.uri, "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
            }
        }
    }
}

@Composable
private fun DigestTile(controller: LauncherController, groups: List<app.atmos.notify.DigestGroup>, modifier: Modifier = Modifier) {
    val ai = LocalContext.current.atmos.ai
    var summary by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Tile("Catch up", Glyphs.Bell, modifier, onTap = { controller.expandShade() }) {
        Row(horizontalArrangement = TileGap, modifier = Modifier.fillMaxWidth()) {
            groups.take(3).forEach { g -> ActionChip("${g.label} · ${g.count}") { controller.expandShade() } }
        }
        if (groups.size > 3) Body("and ${groups.drop(3).sumOf { it.count }} more", muted = true, size = 12.sp, modifier = Modifier.padding(top = 6.dp))
        summary?.let { Spacer(Modifier.height(8.dp)); Body(it, lines = 6) }
        if (ai.canSummarize()) {
            Spacer(Modifier.height(8.dp))
            ActionChip(if (busy) "Summarizing…" else "Summarize", Glyphs.Sparkle, strong = true) {
                if (!busy) { busy = true; controller.launchUi { summary = ai.summarizeDigest(); busy = false } }
            }
        }
    }
}

/**
 * A widget stack, sized by the widget: it starts at the height the widget asks for and reports its real
 * size to the widget, so the widget lays itself out for the space instead of being squeezed into a fixed
 * box. Drag the handle under it to resize (within the widget's own limits); the menu opens at the button.
 */
@Composable
private fun WidgetStackTile(controller: LauncherController, stack: app.atmos.station.WidgetStack) {
    val ctx = LocalContext.current
    val app = ctx.atmos
    val palette = LocalPalette.current
    val density = LocalDensity.current
    var shown by remember(stack) { mutableStateOf(app.widgets.preferred(stack)) }
    val info = remember(shown) { app.widgets.info(shown) }
    val range = remember(info) { info?.let { app.widgets.heightRangeDp(it) } ?: 90..420 }
    var liveH by remember(stack.heightDp, range) { mutableFloatStateOf(stack.heightDp.toFloat().coerceIn(range.first.toFloat(), range.last.toFloat())) }
    var resizing by remember { mutableStateOf(false) }
    var sizeDp by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val hostView = remember(shown) { arrayOfNulls<android.appwidget.AppWidgetHostView>(1) }
    var anchor by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    LaunchedEffect(sizeDp, resizing, shown) {
        if (resizing || sizeDp.width == 0) return@LaunchedEffect
        delay(120)
        runCatching { hostView[0]?.updateAppWidgetSize(android.os.Bundle(), listOf(android.util.SizeF(sizeDp.width.toFloat(), sizeDp.height.toFloat()))) }
    }
    Column(Modifier.fillMaxWidth()) {
        if (info == null) Box(Modifier.fillMaxWidth().stationSurface(RoundedCornerShape(26.dp)).padding(16.dp)) { Body("Widget unavailable", muted = true) }
        else {
            val colors = remember(palette) { Widgets.colorResources(palette) }
            // Widget card: Glass (the shared material), Tinted (with the wallpaper accent) or None.
            val bgStyle = LocalSettings.current.widgetBackground
            val card = when (bgStyle) {
                "None" -> Modifier
                "Tinted" -> Modifier.stationSurface(RoundedCornerShape(26.dp)).background(palette.accent.copy(alpha = 0.14f)).padding(6.dp)
                else -> Modifier.stationSurface(RoundedCornerShape(26.dp)).padding(6.dp)
            }
            Box(Modifier.fillMaxWidth().then(card)) {
            AndroidView(
                factory = { c ->
                    FrameLayout(c).apply {
                        val hv = app.widgets.host.createView(c, shown, info)
                        hv.setColorResources(colors)
                        hv.setPadding(0, 0, 0, 0)
                        hostView[0] = hv
                        addView(hv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    }
                },
                update = { fl -> (fl.getChildAt(0) as? android.appwidget.AppWidgetHostView)?.setColorResources(colors) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(liveH.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .onSizeChanged { with(density) { sizeDp = androidx.compose.ui.unit.IntSize(it.width.toDp().value.toInt(), it.height.toDp().value.toInt()) } },
            )
            }
        }
        Row(Modifier.fillMaxWidth().height(30.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f)) {
                if (stack.widgets.size > 1) stack.widgets.forEach { id ->
                    Box(Modifier.padding(4.dp).size(if (id == shown) 8.dp else 6.dp).clip(CircleShape).background(if (id == shown) palette.accent else palette.onWallpaperMuted)
                        .pointerInput(id) { detectTapGestures { shown = id; app.widgets.chose(id); controller.haptics.tick() } })
                }
            }
            // Resize handle: press and drag up or down.
            if (info != null) Box(
                Modifier
                    .size(width = 64.dp, height = 30.dp)
                    .pointerInput(stack.id, range) {
                        var lastTick = 0
                        detectVerticalDragGestures(
                            onDragStart = { resizing = true; lastTick = (liveH / 24).toInt(); controller.haptics.tick() },
                            onVerticalDrag = { c, dy ->
                                c.consume()
                                liveH = (liveH + dy / density.density).coerceIn(range.first.toFloat(), range.last.toFloat())
                                val t = (liveH / 24).toInt(); if (t != lastTick) { lastTick = t; controller.haptics.tick() }
                            },
                            onDragEnd = { resizing = false; app.widgets.setHeight(stack.id, liveH.toInt()) },
                            onDragCancel = { resizing = false; app.widgets.setHeight(stack.id, liveH.toInt()) },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(width = if (resizing) 44.dp else 34.dp, height = 5.dp).clip(CircleShape).background(if (resizing) palette.accent else palette.onWallpaperMuted.copy(alpha = 0.7f)))
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                Box(Modifier.onGloballyPositioned { anchor = it.boundsInRoot() }) {
                    IconButton(Glyphs.More, "Widget options", 28.dp) {
                        controller.menu.open(MenuRequest(anchor, info?.loadLabel(ctx.packageManager) ?: "Widget", listOfNotNull(
                            MenuItem("Add to this stack", Glyphs.Plus) { controller.openWidgetPicker(stack.id) },
                            info?.let { i -> MenuItem("Fit to widget", Glyphs.Widget) { app.widgets.setHeight(stack.id, app.widgets.naturalHeightDp(i)) } },
                            MenuItem("Remove", Glyphs.Trash, destructive = true) { app.widgets.remove(shown) },
                        )))
                    }
                }
            }
        }
    }
}

/** The Station editor: hold any row and drag it to a new place; tap Shown/Hidden to toggle. */
@Composable
private fun EditPanel(controller: LauncherController, modifier: Modifier = Modifier) {
    val app = LocalContext.current.atmos
    val palette = LocalPalette.current
    val layout by app.station.layout.collectAsStateWithLifecycle()
    var city by remember { mutableStateOf(layout.weatherCity) }
    Tile("Arrange the Station", Glyphs.Edit, modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
            Column(Modifier.weight(1f)) {
                Body("Adapt the Now card")
                Body("Learns from actions you take. Tools keep their places.", muted = true, size = 12.sp, lines = 2)
            }
            ActionChip(if (layout.adaptive) "On" else "Off", strong = layout.adaptive) { app.station.update { it.copy(adaptive = !it.adaptive) } }
        }
        Body("Hold a card and drag it", muted = true, size = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
        ReorderColumn(
            items = layout.order, key = { it.name },
            onReorder = { app.station.reorder(it); controller.haptics.confirm() },
            onPickUp = { controller.haptics.longPress() }, onPass = { controller.haptics.tick() },
        ) { m, lifted ->
            val on = m !in layout.hidden
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                    .background(if (lifted) palette.accent.copy(alpha = 0.22f) else palette.glassTint)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(18.dp)) {
                    val c = palette.onGlassMuted; val w = size.width
                    for (k in 0..2) drawLine(c, androidx.compose.ui.geometry.Offset(w * 0.15f, w * (0.3f + 0.2f * k)), androidx.compose.ui.geometry.Offset(w * 0.85f, w * (0.3f + 0.2f * k)), 1.6.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                }
                Spacer(Modifier.width(12.dp))
                Body(m.label, muted = !on, modifier = Modifier.weight(1f))
                ActionChip(if (on) "Shown" else "Hidden", strong = on) { app.station.update { l -> l.copy(hidden = if (on) l.hidden + m else l.hidden - m) } }
            }
        }
        Spacer(Modifier.height(12.dp))
        Body("Weather city (uses the internet, hourly at most)", muted = true, size = 12.sp)
        InputLine(city, "e.g. Mumbai", onChange = { city = it }) { app.station.update { it.copy(weatherCity = city.trim(), hidden = it.hidden - Module.Weather) } }
        Spacer(Modifier.height(8.dp))
        ActionChip("Connect Health Connect (steps, sleep)", Glyphs.Steps) { controller.requestHealth() }
    }
}

@Composable
fun InputLine(value: String, hint: String, onChange: (String) -> Unit, single: Boolean = true, onDone: () -> Unit) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.glassTint).padding(horizontal = 12.dp, vertical = 10.dp)) {
        if (value.isEmpty()) Text(hint, style = TextStyle(fontFamily = Flex.ui, fontSize = 14.sp, color = p.onGlassMuted), maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicTextField(
            value, onChange, singleLine = single,
            textStyle = TextStyle(fontFamily = Flex.ui, fontSize = 14.sp, color = p.onGlass), cursorBrush = SolidColor(p.accent),
            keyboardOptions = KeyboardOptions(imeAction = if (single) ImeAction.Done else ImeAction.Default),
            keyboardActions = KeyboardActions(onDone = { onDone() }), modifier = Modifier.fillMaxWidth(),
        )
    }
}

fun ago(t: Long): String {
    val m = ((System.currentTimeMillis() - t) / 60_000).coerceAtLeast(0)
    return when { m < 1 -> "now"; m < 60 -> "${m}m ago"; m < 1440 -> "${m / 60}h ago"; else -> "${m / 1440}d ago" }
}

fun timeLabel(ctx: android.content.Context, t: Long): String {
    val cal = java.util.Calendar.getInstance(); val today = cal.get(java.util.Calendar.DAY_OF_YEAR)
    cal.timeInMillis = t
    val time = DateFormat.getTimeFormat(ctx).format(Date(t))
    return when (cal.get(java.util.Calendar.DAY_OF_YEAR) - today) { 0 -> time; 1 -> "tomorrow $time"; else -> SimpleDateFormat("EEE", Locale.getDefault()).format(Date(t)) + " " + time }
}

fun tonight(): Long = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 20); set(java.util.Calendar.MINUTE, 30); if (timeInMillis < System.currentTimeMillis()) add(java.util.Calendar.DAY_OF_YEAR, 1) }.timeInMillis
fun tomorrowMorning(): Long = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, 1); set(java.util.Calendar.HOUR_OF_DAY, 9); set(java.util.Calendar.MINUTE, 0) }.timeInMillis
