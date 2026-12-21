package app.atmos.ui.home

import app.atmos.ui.glass.liquidPress
import app.atmos.ui.glass.liquidDrift
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.layout.onSizeChanged
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.AbsoluteAlignment
import app.atmos.data.DockAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.atmos.atmos
import app.atmos.core.motion.LocalMotionScale
import app.atmos.ui.common.glideTarget
import app.atmos.core.motion.Springs
import app.atmos.data.AppEntry
import app.atmos.data.HomeGesture
import app.atmos.data.ChipKind
import app.atmos.data.GlanceState
import app.atmos.data.StatusChip
import app.atmos.data.GlanceActionKind
import app.atmos.data.GlanceDetail
import app.atmos.ui.PredictedAction
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import app.atmos.ui.LauncherController
import app.atmos.ui.common.AppIconView
import app.atmos.ui.common.Glyphs
import app.atmos.ui.common.LocalSettings
import app.atmos.ui.glass.LocalPalette
import app.atmos.ui.glass.glass
import app.atmos.ui.theme.Flex
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp

/**
 * Empty-space gestures on Home: long-press opens the home menu and keeps gliding with the same finger;
 * double-tap, two-finger swipes and pinch run whatever is mapped in Settings → Gestures.
 * One-finger drags fall through to the drawer / shade handling on the root.
 */
@Composable
fun HomeBackgroundGestures(controller: LauncherController) {
    val density = LocalDensity.current
    val travel = with(density) { 70.dp.toPx() }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val deadline = SystemClock.uptimeMillis() + viewConfiguration.longPressTimeoutMillis
                    var longPressed = false
                    // Phase 1: tap, drag (not ours), a second finger, or a long press.
                    while (true) {
                        val ev = withTimeoutOrNull((deadline - SystemClock.uptimeMillis()).coerceAtLeast(1)) { awaitPointerEvent() }
                        if (ev == null) { longPressed = true; break }
                        val pressed = ev.changes.filter { it.pressed }
                        if (pressed.size >= 2) {
                            multiTouch(ev.changes, controller, travel)
                            return@awaitEachGesture
                        }
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                        if (!ch.pressed) {
                            // A tap: wait briefly for a second one.
                            val second = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) { awaitFirstDown() } ?: return@awaitEachGesture
                            val up = waitForUpOrCancellation()
                            if (up != null) { up.consume(); second.consume(); controller.onDoubleTap() }
                            return@awaitEachGesture
                        }
                        if ((ch.position - down.position).getDistance() > viewConfiguration.touchSlop) return@awaitEachGesture
                    }
                    if (!longPressed) return@awaitEachGesture
                    controller.homeMenu(Rect(down.position, Size(1f, 1f)))
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) { controller.menu.release(); break }
                        controller.menu.glideTo(ch.position)
                        ch.consume()
                    }
                }
            },
    )
}

/** Two fingers: follow both until they lift, then decide between a pinch and a two-finger swipe. */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.multiTouch(
    first: List<androidx.compose.ui.input.pointer.PointerInputChange>, controller: LauncherController, travel: Float,
) {
    val start = first.filter { it.pressed }.take(2).associate { it.id to it.position }
    val ids = start.keys.toList()
    fun span(m: Map<androidx.compose.ui.input.pointer.PointerId, Offset>) = if (m.size < 2) 0f else (m.getValue(ids[0]) - m.getValue(ids[1])).getDistance()
    fun centroidY(m: Map<androidx.compose.ui.input.pointer.PointerId, Offset>) = m.values.map { it.y }.average().toFloat()
    val last = HashMap(start)
    first.forEach { it.consume() }
    while (true) {
        val ev = awaitPointerEvent()
        ev.changes.forEach { c -> if (c.id in start) { if (c.pressed) last[c.id] = c.position }; c.consume() }
        if (ev.changes.none { it.pressed }) break
    }
    val s0 = span(start); val s1 = span(last)
    val dy = centroidY(last) - centroidY(start)
    when {
        s0 > 0f && s1 / s0 < 0.72f -> controller.runGesture(HomeGesture.Pinch)
        dy > travel -> controller.runGesture(HomeGesture.TwoFingerDown)
        dy < -travel -> controller.runGesture(HomeGesture.TwoFingerUp)
        // Both fingers barely moved: a two-finger tap (two of them = two-finger double-tap).
        abs(dy) < travel * 0.25f && (s0 <= 0f || abs(s1 - s0) < travel * 0.3f) -> controller.onTwoFingerTap()
    }
}

@Composable
fun HomeContent(controller: LauncherController, glance: GlanceState, setup: ClockSetup, layout: HomeLayoutState, motion: DepthMotion, modifier: Modifier = Modifier) {
    val settings = LocalSettings.current
    val density = LocalDensity.current
    val now = rememberMinute()
    val atBottom = settings.bottomGlance
    val bias = if (atBottom) 0.5f else layout.glanceAlign
    val align = when { bias < 0.3f -> Alignment.Start; bias > 0.7f -> Alignment.End; else -> Alignment.CenterHorizontally }
    val predictions = controller.dock.filterNotNull()
    val preferredIcon = settings.dockIconDp + if (settings.adaptiveDockSize) settings.dockBoost else 0
    val nav = WindowInsets.navigationBars.getBottom(density)
    var dockHeight by remember { mutableIntStateOf(0) }
    // The line and chips only: the detail opening in place must not re-run this layout every frame.
    var lineHeight by remember { mutableIntStateOf(0) }
    var chipsHeight by remember { mutableIntStateOf(0) }
    val glanceHeight = lineHeight + chipsHeight
    val screenH = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.coerceAtLeast(1)
    val bottomPx = with(density) {
        if (predictions.isEmpty()) nav + 14.dp.roundToPx() else maxOf(dockHeight, nav + (preferredIcon + 36).dp.roundToPx()) + 9.dp.roundToPx()
    }
    val inkY = with(density) {
        if (atBottom) screenH - bottomPx - maxOf(glanceHeight, 30.dp.roundToPx()) else layout.clockBottom + 8.dp.roundToPx()
    }
    val glanceInk = remember(setup.maps, inkY / 16, bias, screenH) {
        setup.maps?.let { ClockPlanner.glanceInk(it, (inkY.toFloat() / screenH).coerceIn(0f, 1f), bias) }
    }
    val glanceMemory = remember(setup.profile?.id) { InkMemory() }
    val stableGlance = remember(glanceInk, glanceMemory) { glanceInk?.steadied(glanceMemory) }
    val targetGlance = remember(setup.ink, stableGlance) { stableGlance?.let { toneInk(setup.ink, it) } ?: setup.ink }
    val glancePalette = animatedInk(targetGlance, strength = 1f)
    val glanceShadow = animatedSupport(stableGlance?.halo ?: 0f)
    val float = with(density) { 10.dp.toPx() }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val tilt by motion.tilt
        CompositionLocalProvider(LocalPalette provides glancePalette, LocalGlanceShadow provides glanceShadow) {
            val placement = if (atBottom) {
                Modifier.align(Alignment.BottomCenter).padding(bottom = with(density) { bottomPx.toDp() })
                    .graphicsLayer { translationX = tilt.x * float * 0.5f; translationY = tilt.y * float * 0.5f }
            } else Modifier.offset { IntOffset(0, layout.clockBottom + with(density) { 6.dp.roundToPx() }) }
                .graphicsLayer { translationX = tilt.x * float; translationY = tilt.y * float }
            Column(
                placement.fillMaxWidth()
                    .testTag("home-glance")
                    .then(Modifier.liquidDrift(0.55f))
                    .padding(horizontal = 26.dp)
                    .graphicsLayer { alpha = if (controller.clockEdit != null) 0.25f else 1f },
                horizontalAlignment = align,
            ) {
                val undo = controller.glanceUndo
                Box(Modifier.onSizeChanged { lineHeight = it.height }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // The line gives way (ellipsis) so Undo always fits beside it.
                        Box(Modifier.weight(1f, fill = false)) { GlanceLine(now, glance, controller) }
                        if (undo != null && undo.place == LauncherController.UNDO_LINE) {
                            Spacer(Modifier.width(10.dp))
                            UndoPill(undo, controller)
                        }
                    }
                }
                GlanceDetailPanel(glance, controller)
                val statusChips = if (settings.showStatusChips) glance.chips else emptyList()
                val dismissVersion = controller.glanceDismissVersion
                val actions = if (settings.actionSuggestions) {
                    remember(controller.predictedActions, dismissVersion, now) { controller.visibleActions(controller.predictedActions) }
                } else emptyList()
                val chipUndo = undo?.takeIf { it.place == LauncherController.UNDO_CHIPS }
                val hasChips = statusChips.isNotEmpty() || actions.isNotEmpty() || chipUndo != null
                if (hasChips) {
                    Column(Modifier.onSizeChanged { chipsHeight = it.height }) {
                        Spacer(Modifier.height(12.dp))
                        ChipRow(statusChips, actions, controller, private = settings.glancePrivate, undo = chipUndo)
                    }
                }
                LaunchedEffect(hasChips) { if (!hasChips) chipsHeight = 0 }
            }
        }
        // The strongest prediction remains in the physical right slot, even if the dock is centered.
        if (predictions.isNotEmpty()) {
            val cell = dockCellSize(maxWidth.value, predictions.size, preferredIcon)
            CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr,
            ) {
                Dock(
                    controller, predictions,
                    Modifier.align(if (settings.dockAlignment == DockAlignment.Right) AbsoluteAlignment.BottomRight else Alignment.BottomCenter)
                        .onSizeChanged { dockHeight = it.height }
                        .navigationBarsPadding()
                        .padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
                        .width((16 + cell * predictions.size).dp),
                    iconDp = preferredIcon.toFloat().coerceAtMost((cell - 4f).coerceAtLeast(1f)),
                )
            }
        }
    }
}

/** 0..1: how much shadow the glance text needs to stand off the wallpaper behind it. */
val LocalGlanceShadow = androidx.compose.runtime.compositionLocalOf { 0f }

@Composable
private fun GlanceLine(now: Long, glance: GlanceState, controller: LauncherController) {
    val palette = LocalPalette.current
    val ctx = LocalContext.current
    val pattern = remember { DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd") }
    val date = remember(now / 60_000) { SimpleDateFormat(pattern, Locale.getDefault()).format(Date(now)) }
    // With the card open, the card carries the item; the line steps back to just the date.
    val text = listOfNotNull(date, glance.line.takeIf { controller.glanceExpanded == null }).joinToString("  ·  ")
    // Swipe the item right to dismiss it, left to snooze it; the next best slides in.
    val swipe = remember { GlanceSwipeState() }
    val swipeable = glance.id != null && glance.line != null && controller.glanceExpanded == null && controller.clockEdit == null
    AnimatedContent(
        targetState = text,
        transitionSpec = { fadeIn(Springs.Gentle.spec()) togetherWith fadeOut(Springs.Snappy.spec()) },
        label = "glance",
        modifier = Modifier.glanceSwipe(
            swipe, swipeable,
            onCommit = { right -> controller.dismissGlance(glance, snooze = !right) },
            onThreshold = { controller.haptics.threshold() },
        ),
    ) { t ->
        val clockType = app.atmos.ui.clock.ClockTypeEcho.style?.takeIf { LocalSettings.current.glanceFollowsClock }
        val family = remember(clockType) {
            clockType?.let { val (w, wd, g) = app.atmos.ui.clock.ClockTypeEcho.companion(it); Flex.family(w, wd, 16f, g) } ?: Flex.uiMedium
        }
        Text(
            t,
            style = TextStyle(
                fontFamily = family, fontSize = 16.sp,
                letterSpacing = (clockType?.tracking?.coerceIn(-0.01f, 0.04f) ?: 0f).em,
                color = androidx.compose.ui.graphics.lerp(palette.onWallpaperMuted, palette.onWallpaper, (LocalGlanceShadow.current / 0.55f).coerceIn(0f, 1f)),
                shadow = LocalGlanceShadow.current.takeIf { it > 0.05f }?.let { k ->
                    androidx.compose.ui.graphics.Shadow(if (palette.isLight) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.7f * k) else androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.75f * k), blurRadius = 10f + 14f * k)
                },
            ),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .testTag("glance-line")
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    onClick(label = if (glance.detail != null) "Show more" else null) { controller.toggleGlance(glance); true }
                    if (swipeable) customActions = glanceActions(glance, controller)
                }
                .pointerInput(glance) { detectTapGestures { controller.toggleGlance(glance) } },
        )
    }
}

/**
 * The glance line opened in place: a fuller title, one supporting line, progress and 1-3 actions, on
 * glass. It grows from the line with one spring read only in layout and draw, so it never recomposes per
 * frame; tapping the line again, or any swipe on Home, closes it.
 */
@Composable
private fun GlanceDetailPanel(glance: GlanceState, controller: LauncherController) {
    val detail = glance.detail
    val expanded = detail != null && glance.id != null && controller.glanceExpanded == glance.id
    val motion = LocalMotionScale.current
    val open = remember { Animatable(0f) }
    // The content stays while it closes, even if the line has already moved on.
    var shown by remember { mutableStateOf<Pair<GlanceState, GlanceDetail>?>(null) }
    LaunchedEffect(expanded, detail) { if (expanded && detail != null) shown = glance to detail }
    LaunchedEffect(expanded) { open.animateTo(if (expanded) 1f else 0f, Springs.Gentle.spec(motion)) }
    val present by remember { derivedStateOf { open.value > 0.002f || open.targetValue > 0f } }
    val swipe = remember { GlanceSwipeState() }
    LaunchedEffect(expanded) { if (expanded) { swipe.x.snapTo(0f); swipe.y.snapTo(0f) } }
    val (owner, content) = shown ?: return
    if (!present) return
    Box(
        Modifier
            .layout { m, c ->
                val pl = m.measure(c.copy(minHeight = 0))
                val f = open.value.coerceIn(0f, 1f)
                layout(pl.width, (pl.height * f).roundToInt()) { pl.placeRelative(0, 0) }
            }
            .graphicsLayer {
                val f = open.value.coerceIn(0f, 1f)
                // Clipped only while it grows or shrinks, so a card being swiped can leave its slot.
                alpha = f; clip = f < 0.999f
                val k = 0.94f + 0.06f * f
                scaleX = k; scaleY = k
                transformOrigin = TransformOrigin(0.5f, 0f)
            }
            .padding(top = 10.dp)
            .testTag("glance-detail"),
    ) {
        // Sideways puts the item away (the card flies off and closes); down closes it, like a tap on the line.
        val swipeable = expanded && controller.glanceReplying == null
        Box(
            Modifier
                .glanceSwipe(
                    swipe, swipeable,
                    onCommit = { right -> controller.dismissGlance(owner, snooze = !right) },
                    onThreshold = { controller.haptics.threshold() },
                    onPullDown = { controller.collapseGlance(); controller.haptics.tick() },
                    slideIn = false,
                )
                .semantics {
                    if (swipeable) customActions = glanceActions(owner, controller) + CustomAccessibilityAction("Close") { controller.collapseGlance(); true }
                },
        ) {
            GlanceCard(owner, content, controller)
        }
    }
}

@Composable
private fun GlanceCard(glance: GlanceState, detail: GlanceDetail, controller: LauncherController) {
    val palette = LocalPalette.current
    val replyAction = detail.actions.firstOrNull { it.kind == GlanceActionKind.Reply && it.ref != null && it.ref == controller.glanceReplying }
    Column(
        Modifier
            .widthIn(max = 360.dp)
            .liquidPress(swell = 0.45f, stretch = 0.5f)
            .glass(RoundedCornerShape(22.dp))
            .padding(horizontal = 16.dp, vertical = 13.dp),
    ) {
        Text(detail.title, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 15.sp, color = palette.onGlass), maxLines = 2, overflow = TextOverflow.Ellipsis)
        detail.subtitle?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(3.dp))
            Text(it, style = TextStyle(fontFamily = Flex.ui, fontSize = 13.sp, color = palette.onGlassMuted), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        detail.progress?.let { f ->
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(palette.onGlass.copy(alpha = 0.14f))) {
                Box(Modifier.fillMaxWidth(f.coerceIn(0f, 1f)).height(4.dp).clip(RoundedCornerShape(50)).background(palette.accent))
            }
        }
        if (replyAction != null) {
            Spacer(Modifier.height(10.dp))
            ReplyBox(onSend = { controller.sendGlanceReply(replyAction, it) })
        } else if (detail.actions.isNotEmpty()) {
            Spacer(Modifier.height(11.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                detail.actions.take(3).forEach { a ->
                    androidx.compose.runtime.key(a.kind, a.index, a.ref) {
                        Pill(glyphFor(a.kind), a.label, palette.onGlass, tag = "glance-action-${a.kind.name}", subtle = true) { controller.runGlanceAction(glance, a) }
                    }
                }
            }
        }
    }
}

/** A one-line reply sent through the app's own notification reply (RemoteInput). */
@Composable
private fun ReplyBox(onSend: (String) -> Unit) {
    val palette = LocalPalette.current
    var text by remember { mutableStateOf("") }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.text.BasicTextField(
            text, { text = it },
            Modifier.weight(1f).focusRequester(focus)
                .clip(RoundedCornerShape(50)).background(palette.onGlass.copy(alpha = 0.08f))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            textStyle = TextStyle(fontFamily = Flex.ui, fontSize = 14.sp, color = palette.onGlass),
            singleLine = true,
            cursorBrush = androidx.compose.ui.graphics.SolidColor(palette.accent),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { onSend(text) }),
            decorationBox = { inner -> Box { if (text.isEmpty()) Text("Reply", style = TextStyle(fontFamily = Flex.ui, fontSize = 14.sp, color = palette.onGlassMuted)); inner() } },
        )
        Spacer(Modifier.width(8.dp))
        Pill(Glyphs.Reply, "Send", palette.onGlass, subtle = true) { onSend(text) }
    }
}

private fun glyphFor(kind: GlanceActionKind) = when (kind) {
    GlanceActionKind.OpenEvent -> Glyphs.Calendar
    GlanceActionKind.JoinCall -> Glyphs.Video
    GlanceActionKind.Directions -> Glyphs.Navigate
    GlanceActionKind.PlayPause -> Glyphs.Play
    GlanceActionKind.NextTrack -> Glyphs.SkipNext
    GlanceActionKind.OutputPicker -> Glyphs.Speaker
    GlanceActionKind.OpenLive, GlanceActionKind.OpenNotification, GlanceActionKind.OpenStation -> Glyphs.Open
    GlanceActionKind.NotifAction -> Glyphs.Sparkle
    GlanceActionKind.Reply -> Glyphs.Reply
    GlanceActionKind.MarkRead -> Glyphs.Check
    GlanceActionKind.CallBack -> Glyphs.Call
    GlanceActionKind.Notifications -> Glyphs.Bell
    GlanceActionKind.OpenTimers -> Glyphs.Timer
    GlanceActionKind.OpenAlarms -> Glyphs.Alarm
    GlanceActionKind.CopyCode -> Glyphs.Copy
    GlanceActionKind.BatterySaver, GlanceActionKind.BatteryUsage -> Glyphs.Battery
    GlanceActionKind.ChangeSituation -> Glyphs.Sparkle
    GlanceActionKind.RunShortcut -> Glyphs.Shortcut
}

/** "Dismiss" and "Snooze" for TalkBack: the same as swiping the item right or left. */
private fun glanceActions(glance: GlanceState, controller: LauncherController) = listOf(
    CustomAccessibilityAction("Dismiss") { controller.dismissGlance(glance, snooze = false); true },
    CustomAccessibilityAction("Snooze") { controller.dismissGlance(glance, snooze = true); true },
)

/**
 * Chips can be swiped away like the line: right hides one (for a suggestion: not now), left snoozes it.
 * While the row can still scroll in the swipe's direction, the swipe scrolls instead.
 */
@Composable
private fun ChipRow(chips: List<StatusChip>, actions: List<PredictedAction>, controller: LauncherController, private: Boolean, undo: LauncherController.GlanceUndo? = null) {
    val scroll = androidx.compose.foundation.rememberScrollState()
    val canClaim: (Boolean) -> Boolean = { right -> if (right) scroll.value <= 0 else scroll.value >= scroll.maxValue }
    Row(Modifier.horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val total = chips.size + actions.size
        val undoAt = undo?.index?.coerceIn(0, total)
        chips.forEachIndexed { i, chip ->
            if (undoAt == i) key("undo") { UndoPill(undo, controller) }
            key(chip.kind) {
                val swipe = remember { GlanceSwipeState() }
                Chip(
                    chip,
                    Modifier.glanceSwipe(
                        swipe, controller.clockEdit == null,
                        onCommit = { right -> controller.dismissChip(chip, i, snooze = !right) },
                        onThreshold = { controller.haptics.threshold() },
                        canClaim = canClaim, slideIn = false,
                    ),
                    listOf(
                        CustomAccessibilityAction("Dismiss") { controller.dismissChip(chip, i, snooze = false); true },
                        CustomAccessibilityAction("Snooze") { controller.dismissChip(chip, i, snooze = true); true },
                    ),
                ) { controller.onChip(chip) }
            }
        }
        actions.forEachIndexed { j, a ->
            val i = chips.size + j
            if (undoAt == i) key("undo") { UndoPill(undo, controller) }
            key(a.suggestion.id) {
                val swipe = remember { GlanceSwipeState() }
                ActionChip(
                    a, controller, private,
                    Modifier.glanceSwipe(
                        swipe, controller.clockEdit == null,
                        onCommit = { right -> controller.dismissAction(a, i, snooze = !right) },
                        onThreshold = { controller.haptics.threshold() },
                        canClaim = canClaim, slideIn = false,
                    ),
                    listOf(
                        CustomAccessibilityAction("Not now") { controller.dismissAction(a, i, snooze = false); true },
                        CustomAccessibilityAction("Snooze") { controller.dismissAction(a, i, snooze = true); true },
                    ),
                )
            }
        }
        if (undoAt == total) key("undo") { UndoPill(undo, controller) }
    }
}

/**
 * A small glass "Undo" where the item was, for a few seconds after a swipe. It eases in; when it lapses,
 * the swipe is final (and a notification waiting to be cleared is cleared).
 */
@Composable
private fun UndoPill(undo: LauncherController.GlanceUndo, controller: LauncherController) {
    val palette = LocalPalette.current
    val motion = LocalMotionScale.current
    val appear = remember(undo.serial) { Animatable(if (motion <= 0f) 1f else 0f) }
    LaunchedEffect(undo.serial) {
        launch { appear.animateTo(1f, Springs.Fluid.spec(motion)) }
        kotlinx.coroutines.delay(LauncherController.UNDO_MS)
        controller.expireGlanceUndo(undo.serial)
    }
    Pill(
        Glyphs.Reply, "Undo", palette.onGlass, hint = undo.label, tag = "glance-undo",
        modifier = Modifier.graphicsLayer {
            val f = appear.value
            alpha = f.coerceIn(0f, 1f)
            val k = 0.86f + 0.14f * f
            scaleX = k; scaleY = k
        },
    ) { controller.undoGlance() }
}

/**
 * A predicted action (an app shortcut you usually start around now): the app's icon, the action and
 * why. Long-press for "Don't suggest this".
 */
@Composable
private fun ActionChip(
    a: PredictedAction, controller: LauncherController, private: Boolean,
    modifier: Modifier = Modifier, actions: List<CustomAccessibilityAction> = emptyList(),
) {
    val palette = LocalPalette.current
    val bounds = remember { arrayOfNulls<Rect>(1) }
    Pill(
        icon = null, label = if (private) a.app.label else a.suggestion.label, tint = palette.onGlass,
        hint = a.suggestion.reason, tag = "home-action-${a.suggestion.shortcutId}",
        leading = { AppIconView(a.app, 17.dp, glassAmount = 0f) },
        modifier = modifier.onGloballyPositioned { bounds[0] = it.boundsInRoot() },
        accessibilityActions = actions,
        onLongPress = { bounds[0]?.let { controller.actionMenu(a, it) } },
    ) { controller.runPredictedAction(a, bounds[0]) }
}

@Composable
private fun key(k: Any, content: @Composable () -> Unit) = androidx.compose.runtime.key(k) { content() }

@Composable
private fun Chip(chip: StatusChip, modifier: Modifier = Modifier, actions: List<CustomAccessibilityAction> = emptyList(), onTap: () -> Unit) {
    val palette = LocalPalette.current
    Pill(
        Glyphs.forChip(chip.kind), chip.label, if (chip.warning) palette.accentAlt else palette.onGlass,
        modifier = modifier, tag = "home-chip-${chip.kind.name}", accessibilityActions = actions, onTap = onTap,
    )
}

/**
 * The Home pill: a glass capsule with the liquid press. [subtle] draws a lighter fill for pills that
 * already sit on a glass card (so glass is never stacked on glass).
 */
@Composable
private fun Pill(
    icon: androidx.compose.ui.graphics.vector.ImageVector?, label: String, tint: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier, hint: String? = null, tag: String? = null, subtle: Boolean = false,
    leading: (@Composable () -> Unit)? = null, onLongPress: (() -> Unit)? = null,
    accessibilityActions: List<CustomAccessibilityAction> = emptyList(), onTap: () -> Unit,
) {
    val palette = LocalPalette.current
    val motion = LocalMotionScale.current
    val press = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .liquidPress(swell = 1.3f, stretch = 0.7f)
            .graphicsLayer { val s = 1f - 0.06f * press.value; scaleX = s; scaleY = s }
            .then(if (subtle) Modifier.clip(shape).background(palette.onGlass.copy(alpha = 0.1f)) else Modifier.glass(shape))
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick(label = label) { onTap(); true }
                if (onLongPress != null) onLongClick(label = "Options") { onLongPress(); true }
                if (accessibilityActions.isNotEmpty()) customActions = accessibilityActions
            }
            .pointerInput(onTap, onLongPress) {
                detectTapGestures(
                    onPress = {
                        scope.launch { press.animateTo(1f, Springs.Snappy.spec(motion)) }
                        tryAwaitRelease()
                        scope.launch { press.animateTo(0f, Springs.Snappy.spec(motion)) }
                    },
                    onLongPress = onLongPress?.let { f -> { _: Offset -> f() } },
                    onTap = { onTap() },
                )
            }
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) { leading(); Spacer(Modifier.width(6.dp)) }
        else if (icon != null) { Image(icon, null, Modifier.size(15.dp), colorFilter = ColorFilter.tint(tint)); Spacer(Modifier.width(6.dp)) }
        Text(label, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 13.sp, color = tint), maxLines = 1)
        hint?.let {
            Spacer(Modifier.width(6.dp))
            Text(it, style = TextStyle(fontFamily = Flex.ui, fontSize = 12.sp, color = palette.onGlassMuted), maxLines = 1)
        }
    }
}

/**
 * The predicted dock. Tap launches. Slide sideways and the icons magnify under the finger like a lens,
 * with a tick per icon; lift to launch the one under the finger. Long-press opens the app menu, and the
 * same finger can glide onto an item. A vertical swipe is left to the drawer and notification shade.
 *
 * While sliding, move the finger well above the dock (or off its ends) to cancel: the lens relaxes and
 * lifting there opens nothing. The glass panel is a separate layer, so magnified icons are never cut.
 */
@Composable
fun Dock(controller: LauncherController, apps: List<AppEntry?>, modifier: Modifier = Modifier, iconDp: Float = 50f) {
    val motion = LocalMotionScale.current
    val scope = rememberCoroutineScope()
    val lens = remember { Animatable(0f) }
    val press = remember { Animatable(0f) }
    var fingerX by remember { mutableFloatStateOf(-1f) }
    var highlighted by remember { mutableIntStateOf(-1) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val rects = remember { arrayOfNulls<Rect>(LauncherController.DOCK_SLOTS) }
    val lift = with(LocalDensity.current) { 14.dp.toPx() }
    val cancelAbove = with(LocalDensity.current) { 64.dp.toPx() }
    var dockSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val settings = LocalSettings.current
    val showPanel = settings.dockBackground
    val iconGlass = settings.dockIconMaterial

    fun indexAt(x: Float): Int {
        var best = -1; var bestD = Float.MAX_VALUE
        rects.forEachIndexed { i, r -> if (r != null && apps.getOrNull(i) != null) { val d = abs(r.center.x - x); if (d < bestD) { bestD = d; best = i } } }
        return best
    }

    // The dock is one piece of liquid glass: it swells under the finger and is drawn out along a glide.
    Box(modifier.fillMaxWidth().liquidPress(swell = 0.55f, drift = 0.45f, stretch = 0.8f)) {
    if (showPanel) Box(Modifier.matchParentSize().glass(RoundedCornerShape(32.dp)))
    Row(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { origin = it.positionInRoot(); dockSize = it.size }
            .pointerInput(apps) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    controller.dockInteracting = true
                    try {
                        val slop = viewConfiguration.touchSlop
                        val deadline = SystemClock.uptimeMillis() + viewConfiguration.longPressTimeoutMillis
                        var mode = 0 // 0 = pressed, 1 = gliding, 2 = menu
                        val downX = origin.x + down.position.x
                        highlighted = indexAt(downX).takeIf { i ->
                            val r = rects.getOrNull(i)
                            r != null && downX >= r.left && downX <= r.right
                        } ?: -1
                        scope.launch { press.snapTo(0f); press.animateTo(1f, Springs.Snappy.spec(motion)) }
                        while (true) {
                            val ev = if (mode == 0) {
                                withTimeoutOrNull((deadline - SystemClock.uptimeMillis()).coerceAtLeast(1)) { awaitPointerEvent() }
                            } else awaitPointerEvent()
                            if (ev == null) {
                                val app = apps.getOrNull(highlighted)
                                val r = rects.getOrNull(highlighted)
                                if (app == null || r == null) break
                                mode = 2
                                controller.appMenu(app, r)
                                continue
                            }
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            val pos = origin + ch.position
                            if (!ch.pressed) {
                                when (mode) {
                                    0, 1 -> if (highlighted >= 0) apps.getOrNull(highlighted)?.let { controller.launch(it, rects[highlighted], fromDock = true) }
                                    2 -> controller.menu.release()
                                }
                                break
                            }
                            val d = ch.position - down.position
                            if (mode == 0) {
                                if (abs(d.y) > slop && abs(d.y) > abs(d.x)) break // a swipe: the drawer or shade takes it
                                if (abs(d.x) > slop) { mode = 1; scope.launch { lens.animateTo(1f, Springs.Snappy.spec(motion)) } }
                            }
                            when (mode) {
                                1 -> {
                                    // Above the dock or past its ends: cancelled (until the finger comes back).
                                    val out = ch.position.y < -cancelAbove || ch.position.x < -cancelAbove / 2 || ch.position.x > dockSize.width + cancelAbove / 2
                                    if (out) {
                                        if (highlighted >= 0) { highlighted = -1; controller.haptics.tick(); scope.launch { lens.animateTo(0f, Springs.Fluid.spec(motion)) } }
                                    } else {
                                        if (lens.targetValue == 0f) scope.launch { lens.animateTo(1f, Springs.Snappy.spec(motion)) }
                                        fingerX = pos.x
                                        val i = indexAt(pos.x)
                                        if (i != highlighted && i >= 0) { highlighted = i; controller.haptics.tick() }
                                    }
                                    ch.consume()
                                }
                                2 -> { controller.menu.glideTo(pos); ch.consume() }
                            }
                        }
                    } finally {
                        controller.finishDockInteraction()
                        highlighted = -1
                        scope.launch { lens.animateTo(0f, Springs.Fluid.spec(motion)) }
                        scope.launch { press.animateTo(0f, Springs.Snappy.spec(motion)) }
                    }
                }
            }
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        apps.forEachIndexed { i, app ->
            Box(
                Modifier
                    .weight(1f).heightIn(min = 48.dp)
                    .then(if (app == null) Modifier else Modifier
                        .testTag("home-prediction-${app.key}")
                        .semantics(mergeDescendants = true) {
                            role = Role.Button
                            onClick(label = "Open ${app.label}") {
                                controller.launch(app, rects[i], fromDock = true); true
                            }
                            onLongClick(label = "Options for ${app.label}") {
                                val rect = rects[i] ?: return@onLongClick false
                                controller.appMenu(app, rect); true
                            }
                        })
                    .onGloballyPositioned { rects[i] = it.boundsInRoot() }
                    .graphicsLayer {
                        // Read in the draw phase: the lens follows the finger without recomposing anything.
                        val r = rects[i]
                        val f = if (r == null || fingerX < 0f) 0f
                        else exp(-((r.center.x - fingerX) / (r.width * 0.95f)).let { it * it }) * lens.value
                        val p = if (highlighted == i) press.value * (1f - lens.value).coerceIn(0f, 1f) else 0f
                        val s = 1f + 0.32f * f - 0.07f * p
                        scaleX = s; scaleY = s
                        translationY = -lift * f
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    },
                contentAlignment = Alignment.Center,
            ) {
                val iconSize = iconDp.dp
                if (app != null) AppIconView(app, iconSize, press = if (highlighted == i) press.value else 0f, glassAmount = iconGlass, baseStyle = settings.dockIconBaseStyle, inkStyle = settings.dockIconInk)
                else Spacer(Modifier.size(iconSize))
            }
        }
    }
    }
}
