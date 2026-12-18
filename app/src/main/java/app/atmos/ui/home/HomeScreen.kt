package app.atmos.ui.home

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
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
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
    var glanceHeight by remember { mutableIntStateOf(0) }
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
    val glancePalette = remember(setup.ink, glanceInk) { glanceInk?.let { toneInk(setup.ink, it.light) } ?: setup.ink }
    val glanceShadow = glanceInk?.halo ?: 0f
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
                    .onSizeChanged { glanceHeight = it.height }
                    .padding(horizontal = 26.dp)
                    .graphicsLayer { alpha = if (controller.clockEdit != null) 0.25f else 1f },
                horizontalAlignment = align,
            ) {
                GlanceLine(now, glance, controller)
                if (settings.showStatusChips && glance.chips.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    ChipRow(glance.chips, controller)
                }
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
    val text = listOfNotNull(date, glance.line).joinToString("  ·  ")
    AnimatedContent(
        targetState = text,
        transitionSpec = { fadeIn(Springs.Gentle.spec()) togetherWith fadeOut(Springs.Snappy.spec()) },
        label = "glance",
    ) { t ->
        Text(
            t,
            style = TextStyle(
                fontFamily = Flex.uiMedium, fontSize = 16.sp,
                color = if (LocalGlanceShadow.current > 0.3f) palette.onWallpaper else palette.onWallpaperMuted,
                shadow = LocalGlanceShadow.current.takeIf { it > 0.05f }?.let { k ->
                    androidx.compose.ui.graphics.Shadow(if (palette.isLight) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.7f * k) else androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.75f * k), blurRadius = 10f + 14f * k)
                },
            ),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.pointerInput(glance.lineKind) {
                detectTapGestures { controller.onGlanceLine(glance.lineKind) }
            },
        )
    }
}

@Composable
private fun ChipRow(chips: List<StatusChip>, controller: LauncherController) {
    val ctx = LocalContext.current
    Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        chips.forEach { chip ->
            key(chip.kind) {
                Chip(chip) { controller.onChip(chip) }
            }
        }
    }
}

@Composable
private fun key(k: Any, content: @Composable () -> Unit) = androidx.compose.runtime.key(k) { content() }

@Composable
private fun Chip(chip: StatusChip, onTap: () -> Unit) {
    val palette = LocalPalette.current
    val motion = LocalMotionScale.current
    val press = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val tint = if (chip.warning) palette.accentAlt else palette.onGlass
    Row(
        Modifier
            .graphicsLayer { val s = 1f - 0.06f * press.value; scaleX = s; scaleY = s }
            .glass(RoundedCornerShape(50))
            .pointerInput(chip) {
                detectTapGestures(
                    onPress = {
                        scope.launch { press.animateTo(1f, Springs.Snappy.spec(motion)) }
                        tryAwaitRelease()
                        scope.launch { press.animateTo(0f, Springs.Snappy.spec(motion)) }
                    },
                    onTap = { onTap() },
                )
            }
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(Glyphs.forChip(chip.kind), null, Modifier.size(15.dp), colorFilter = ColorFilter.tint(tint))
        Spacer(Modifier.width(6.dp))
        Text(chip.label, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 13.sp, color = tint), maxLines = 1)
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

    Box(modifier.fillMaxWidth()) {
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
