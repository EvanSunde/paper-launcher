package app.atmos.ui

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import app.atmos.wallpaper.buildSpatialFocusPlate
import app.atmos.wallpaper.SpatialMap
import app.atmos.wallpaper.FocusPlane
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.produceState
import android.graphics.Bitmap
import androidx.compose.ui.unit.dp

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.collectAsState
import app.atmos.wallpaper.WallpaperMapHub
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.atmos.atmos
import app.atmos.core.color.AtmosPalette
import app.atmos.core.color.stationSurfaceColors
import app.atmos.data.SurfaceTone
import app.atmos.core.motion.LocalMotionScale
import app.atmos.core.motion.Springs
import app.atmos.ui.common.GlideMenuOverlay
import app.atmos.ui.home.MindfulPause
import app.atmos.ui.home.rememberDepthMotion
import app.atmos.ui.home.rememberClockSetup
import app.atmos.ui.home.StageFront
import app.atmos.ui.home.SpatialWarp
import app.atmos.ui.home.StageBack
import app.atmos.ui.home.HomeLayoutState
import app.atmos.ui.home.rememberShownSetup
import app.atmos.ui.clock.ClockFace
import app.atmos.ui.home.HomeClock
import app.atmos.ui.home.ClockEditor
import app.atmos.ui.common.LocalIconCache
import app.atmos.ui.common.LocalSettings
import app.atmos.ui.drawer.Drawer
import app.atmos.ui.glass.Backdrop
import app.atmos.ui.glass.prefilterFrost
import app.atmos.ui.glass.LocalBackdrop
import app.atmos.ui.glass.LocalGlassSpec
import app.atmos.ui.glass.LocalLiquid
import app.atmos.ui.glass.LiquidField
import app.atmos.ui.glass.LocalPalette
import app.atmos.ui.wallpaper.WallpaperSheet
import app.atmos.ui.station.StationScreen
import app.atmos.ui.station.LocalStationCardBacking
import app.atmos.ui.station.WidgetPicker
import app.atmos.ui.home.GlanceComposer
import app.atmos.ui.home.isLateNight
import app.atmos.ui.home.rememberMinute
import app.atmos.ui.home.rememberOutdoor
import app.atmos.ui.home.warmed
import app.atmos.ui.glass.LocalGlassBoost
import app.atmos.ui.common.LocalLowPower
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import app.atmos.ui.home.HomeBackgroundGestures
import app.atmos.ui.home.HomeContent

private data class DrawerFocusRequest(
    val photo: Bitmap, val map: SpatialMap, val blur: ImageBitmap, val plane: FocusPlane, val strength: Float,
)

@Composable
private fun rememberFocusedDrawer(request: DrawerFocusRequest?, baseline: Backdrop?): Backdrop? {
    val ready by produceState<Pair<DrawerFocusRequest, ImageBitmap>?>(null, request) {
        value = request?.let { req ->
            withContext(Dispatchers.Default) {
                runCatching { buildSpatialFocusPlate(req.photo, req.blur, req.map, req.plane, req.strength) }
                    .getOrNull()?.let { req to it.asImageBitmap() }
            }
        }
    }
    val texture = ready?.takeIf { it.first == request }?.second ?: return null
    return remember(texture, baseline) {
        baseline?.let { Backdrop(texture, it.screenWidth, it.screenHeight, it.lightSide, it.lens) }
    }
}

/**
 * Every palette token is animated with the same gentle spring in OKLab space (Compose's color converter),
 * so when the wallpaper changes, the clock, glass, icons and glow all shift together.
 */
@Composable
internal fun animatedPalette(target: AtmosPalette, motion: Float): AtmosPalette {
    val spec = Springs.Gentle.spec<androidx.compose.ui.graphics.Color>(motion)
    val onWallpaper by animateColorAsState(target.onWallpaper, spec, label = "p1")
    val onWallpaperMuted by animateColorAsState(target.onWallpaperMuted, spec, label = "p2")
    val accent by animateColorAsState(target.accent, spec, label = "p3")
    val accentAlt by animateColorAsState(target.accentAlt, spec, label = "p4")
    val glow by animateColorAsState(target.glow, spec, label = "p5")
    val glassTint by animateColorAsState(target.glassTint, spec, label = "p6")
    val onGlass by animateColorAsState(target.onGlass, spec, label = "p7")
    val onGlassMuted by animateColorAsState(target.onGlassMuted, spec, label = "p8")
    val glassEdge by animateColorAsState(target.glassEdge, spec, label = "p9")
    val scrim by animateColorAsState(target.scrim, spec, label = "p10")
    return AtmosPalette(target.isLight, onWallpaper, onWallpaperMuted, accent, accentAlt, glow, glassTint, onGlass, onGlassMuted, glassEdge, scrim)
}

@Composable
fun LauncherRoot(controller: LauncherController) {
    val view = LocalView.current
    controller.view = view
    controller.uiScope = rememberCoroutineScope()
    val app = view.context.atmos
    val settings by app.settings.settings.collectAsStateWithLifecycle()
    val targetPalette by app.palette.palette.collectAsStateWithLifecycle()
    val apps by app.apps.apps.collectAsStateWithLifecycle()
    val status by app.status.state.collectAsStateWithLifecycle()
    val live by app.notifications.live.collectAsStateWithLifecycle()
    val needs by app.notifications.needs.collectAsStateWithLifecycle()
    val media by app.notifications.media.collectAsStateWithLifecycle()
    val codes by app.notifications.codes.collectAsStateWithLifecycle()
    val alerts by app.notifications.alerts.collectAsStateWithLifecycle()
    val contextLabel = controller.contextLabel
    val glanceMinute = rememberMinute()
    val glancePrivate = settings.glancePrivate
    val events = controller.events
    val timeFormat = remember { android.text.format.DateFormat.getTimeFormat(view.context) }
    // Ranked once per change (or minute), never per frame: the palette animation below recomposes this scope.
    val dismissVersion = controller.glanceDismissVersion
    val glance = remember(status, live, needs, media, codes, alerts, events, contextLabel, glanceMinute, glancePrivate, dismissVersion) {
        GlanceComposer.compose(
            status, live, needs.size, media, codes.lastOrNull(), events, contextLabel, now = System.currentTimeMillis(),
            alerts = alerts, needItems = needs, hidden = glancePrivate, memory = app.glanceMemory,
            notificationEngagement = app.notifications::engagementFor,
            formatTime = { t -> timeFormat.format(java.util.Date(t)) },
            dismissals = app.glanceDismissals,
        )
    }
    LaunchedEffect(glance.id) { app.glanceMemory.shown(glance.id, glance.surface, glance.pkg, System.currentTimeMillis()) }
    LaunchedEffect(glance.id, glance.prominent, settings.glanceAutoExpand) { if (settings.glanceAutoExpand) controller.autoExpand(glance) }
    val scene by app.wallpapers.scene.collectAsStateWithLifecycle()
    val active = controller.wallpaperActive
    // With the Atmos wallpaper, the launcher follows the image itself, even when system-color updates are throttled.
    val sourcePalette = scene?.takeIf { active }?.let { s -> remember(s.profile.id) { AtmosPalette.from(s.colors) } } ?: targetPalette
    val now = rememberMinute()
    val night = settings.nightDim && isLateNight(now)
    val targetColors = if (night) warmed(sourcePalette) else sourcePalette
    val palette = animatedPalette(targetColors, settings.motionScale)
    val wallpaperMap by WallpaperMapHub.current.collectAsState()
    val activeMap = wallpaperMap?.takeIf { active && it.wallpaperId == scene?.profile?.id }
    val outdoor by rememberOutdoor(settings.outdoorGlass)
    val homeReturn = remember { Animatable(1f) }
    val returnEpoch = controller.appReturnEpoch
    // While another app covers Home, quietly pose it slightly zoomed out; on return it settles in.
    // Posing at stop time (not on resume) avoids the visible jump of 0.16.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val returnScope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.compose.runtime.DisposableEffect(lifecycleOwner, settings.animateAppTransitions, controller.lowPower) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP && settings.animateAppTransitions && settings.motionScale > 0f && !controller.lowPower)
                returnScope.launch { homeReturn.snapTo(0.94f) }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(returnEpoch) {
        if (returnEpoch > 0 && settings.animateAppTransitions && settings.motionScale > 0f && !controller.lowPower) {
            homeReturn.animateTo(1f, androidx.compose.animation.core.spring(0.82f, 300f * settings.motionScale, 0.0005f))
        } else homeReturn.snapTo(1f)
    }
    val backdrop = scene?.takeIf { active }?.let { s ->
        // One light for every surface: the shading-derived direction when depth found it, else the brightness side.
        val light = activeMap?.lightSide ?: s.profile.lightSide
        s.blur?.let { b ->
            val spread = androidx.compose.ui.platform.LocalDensity.current.density * (3f + 14f * settings.glassBlur)
            // Reset immediately on a photo change so a late result cannot flash the old wallpaper.
            val frost by androidx.compose.runtime.key(b, s.bitmap, spread) {
                produceState(b) {
                    if (android.os.Build.VERSION.SDK_INT >= 33) value = withContext(Dispatchers.Default) {
                        runCatching { prefilterFrost(b, s.bitmap.width, s.bitmap.height, spread) }.getOrDefault(b)
                    }
                }
            }
            remember(s.bitmap, b, light, frost) {
                Backdrop(b, s.bitmap.width, s.bitmap.height, light, s.bitmap.asImageBitmap(), frost)
            }
        }
    }

    // First load, and whenever the app list changes (install, uninstall), refill the dock.
    LaunchedEffect(apps, settings.hiddenApps, settings.neverSuggest, settings.dockAppLimit) { controller.refreshSuggestions() }
    // A notification that usually leads you to an app moves that app up while you're on Home.
    val ctxApp = androidx.compose.ui.platform.LocalContext.current.atmos
    LaunchedEffect(Unit) { ctxApp.notifications.fresh.collect { kotlinx.coroutines.delay(300); controller.refreshSuggestions() } }

    val backEnabled by remember { derivedStateOf { controller.drawerProgress > 0f || controller.stationProgress > 0f || controller.menu.isOpen || controller.sheet != Sheet.None || controller.pause != null || controller.clockEdit != null } }
    BackHandler(enabled = backEnabled) {
        when {
            controller.pause != null -> controller.resolvePause(false)
            controller.clockEdit != null -> controller.cancelClockEdit()
            controller.menu.isOpen -> controller.menu.dismiss()
            controller.sheet != Sheet.None -> controller.closeSheet()
            controller.stationProgress > 0f -> controller.closeStation()
            else -> controller.close()
        }
    }

    val liquid = remember { LiquidField() }
    val liquidOn = settings.glassReactive && !controller.lowPower && settings.motionScale > 0f
    liquid.amount = settings.liquidAmount * settings.motionScale.coerceAtMost(1f)
    liquid.density = androidx.compose.ui.platform.LocalDensity.current.density
    LaunchedEffect(liquid) { liquid.run() }
    val rippleScope = androidx.compose.runtime.rememberCoroutineScope()
    val rippleJobs = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    CompositionLocalProvider(
        LocalLiquid provides liquid.takeIf { liquidOn },
        LocalPalette provides palette,
        LocalSettings provides settings,
        LocalMotionScale provides settings.motionScale,
        LocalIconCache provides app.icons,
        LocalBackdrop provides backdrop,
        LocalGlassSpec provides settings.glassSpec,
        LocalGlassBoost provides if (outdoor) 1.6f else 1f,
        LocalLowPower provides controller.lowPower,
    ) {
        val dragState = rememberDraggableState { delta -> controller.onDrag(delta) }
        val hDragState = rememberDraggableState { delta -> controller.onHDrag(delta) }
        val hEnabled by remember { derivedStateOf { controller.drawerProgress == 0f && !controller.menu.isOpen && controller.sheet == Sheet.None && controller.clockEdit == null } }
        val vEnabled by remember { derivedStateOf { controller.stationProgress == 0f && !controller.menu.isOpen && controller.sheet == Sheet.None && controller.clockEdit == null } }
        Box(
            Modifier
                .fillMaxSize()
                .onSizeChanged { controller.travelPx = it.height * 0.62f; controller.widthPx = it.width.toFloat() }
                // Liquid glass: the finger lights the glass under it and carries the layers with its
                // speed; they settle back with a wobble. Only watches (never consumes) the pointer.
                .pointerInput(liquidOn, settings.touchRipples) {
                    if (!liquidOn) return@pointerInput
                    awaitEachGesture {
                        val pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial
                        val down = awaitFirstDown(requireUnconsumed = false, pass = pass)
                        liquid.down(down.position, down.uptimeMillis)
                        var moved = false
                        while (true) {
                            val ev = awaitPointerEvent(pass)
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            if ((ch.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                            liquid.move(ch.position, ch.uptimeMillis)
                        }
                        liquid.up()
                        if (moved || !settings.touchRipples) return@awaitEachGesture
                        // Optional: a tap also sends one ripple through the glass.
                        liquid.rippleX.floatValue = down.position.x
                        liquid.rippleY.floatValue = down.position.y
                        rippleJobs[0]?.cancel()
                        rippleJobs[0] = rippleScope.launch {
                            val start = androidx.compose.runtime.withFrameNanos { it }
                            while (true) {
                                val t = androidx.compose.runtime.withFrameNanos { (it - start) / 1e9f }
                                if (t > 1.3f) break
                                liquid.rippleAge.floatValue = t
                            }
                            liquid.rippleAge.floatValue = -1f
                        }
                    }
                }
                .draggable(
                    state = dragState,
                    orientation = Orientation.Vertical,
                    enabled = vEnabled,
                    onDragStarted = { pos -> controller.onDragStart(pos.x) },
                    onDragStopped = { v -> controller.settle(v) },
                )
                .draggable(
                    state = hDragState,
                    orientation = Orientation.Horizontal,
                    enabled = hEnabled,
                    onDragStarted = { controller.onHDragStart() },
                    onDragStopped = { v -> controller.settleH(v) },
                ),
        ) {
            // The scene: wallpaper and subject drawn by the launcher (when the Atmos wallpaper is on), the clock
            // in between, so all three layers zoom and parallax together.
            val editingClock = controller.clockEdit != null
            val depthAsset by ctxApp.wallpapers.spatial.result.collectAsStateWithLifecycle()
            val spatialEnabled by ctxApp.wallpapers.spatial.enabled.collectAsStateWithLifecycle()
            val spatialPrefs by ctxApp.wallpapers.spatial.preferences.collectAsStateWithLifecycle()
            val still = spatialEnabled && spatialPrefs.strength.fraction == 0f
            val motionAllowed = !editingClock && !controller.lowPower && !still && settings.motionScale > 0.05f
            val covered by remember(controller) {
                derivedStateOf { controller.drawerProgress >= 0.995f || controller.stationProgress >= 0.995f }
            }
            val motion = rememberDepthMotion(settings.tiltParallax && controller.wallpaperActive && !covered, animate = motionAllowed)
            // The light on glass edges follows the same tilt as the wallpaper's parallax, and a quick
            // turn of the phone sloshes the layers a little.
            LaunchedEffect(motion, liquidOn) {
                if (!liquidOn) { liquid.tiltX.floatValue = 0f; return@LaunchedEffect }
                var last = motion.tilt.value
                androidx.compose.runtime.snapshotFlow { motion.tilt.value }.collect { t ->
                    val light = liquid.tiltX
                    light.floatValue = MotionBudget.glassLight(t.x, light.floatValue)
                    val delta = t - last
                    if (MotionBudget.stirsGlass(delta.x, delta.y)) {
                        liquid.tilt(delta.x, delta.y)
                        last = t
                    } else if (t == androidx.compose.ui.geometry.Offset.Zero) {
                        last = t
                    }
                }
            }
            val liveSetup = rememberClockSetup(controller, settings)
            // The clock and glance show [setup], which waits for a new wallpaper to be fully read.
            val (setup, clockVisible) = rememberShownSetup(liveSetup)
            val homeLayout = remember { HomeLayoutState() }
            val factor = if (motionAllowed) spatialPrefs.strength.fraction * settings.motionScale.coerceAtMost(1f) else 0f
            val spatialStrength = with(androidx.compose.ui.platform.LocalDensity.current) { 13.dp.toPx() } * factor
            val preserveClockPixels = setup.face == ClockFace.Window || setup.face == ClockFace.Glass ||
                setup.face == ClockFace.Water || setup.face == ClockFace.Lane
            val spatial = remember(depthAsset, liveSetup.scene?.bitmap, spatialEnabled, spatialStrength, factor, preserveClockPixels, spatialPrefs.camera) {
                depthAsset?.takeIf { spatialEnabled && it.bitmap === liveSetup.scene?.bitmap }
                    ?.let {
                        SpatialWarp(it, spatialStrength, { controller.drawerProgress },
                            motionFactor = factor, protectedClock = { if (preserveClockPixels) homeLayout.clockRect else null },
                            camera = spatialPrefs.camera, geometry = it.geometry.takeIf { spatialPrefs.photoCamera })
                    }
            }
            val drawerFocusAllowed = spatialEnabled && spatialPrefs.drawerFocus && !editingClock && !controller.lowPower &&
                spatialPrefs.drawerFocusStrength > 0.005f
            // The drawer frost uses the same clean blur as every pane; depth focus acts on the wallpaper behind it.
            val matchingScene = setup.scene?.bitmap === liveSetup.scene?.bitmap
            val depthOn = (settings.depthEffect || setup.chosenLayer.hasForeground) && setup.placement.hasOcclusion && matchingScene
            StageBack(
                liveSetup, motion, editing = controller.clockEdit != null,
                depthOn = depthOn || (settings.depthEffect && settings.depthBlur && matchingScene),
                blurBackground = settings.depthBlur, dim = setup.face == ClockFace.Window,
                spatial = spatial, drawer = { maxOf(controller.drawerProgress, controller.stationProgress) },
                drawerFocus = drawerFocusAllowed || spatial != null,
                panelBlur = settings.bgBlur, panelDim = settings.bgDim, panelZoom = settings.bgZoom,
                depthLight = if (controller.lowPower) 0f else spatialPrefs.depthLight,
                photoLight = spatialPrefs.photoLight, atmosphere = spatialPrefs.atmosphere,
                lightStyle = spatialPrefs.lightStyle, airStyle = spatialPrefs.airStyle, touchLight = spatialPrefs.touchLight,
            )
            controller.previewImage?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            // Late at night the wallpaper dims a little, so Home is easy on the eyes in the dark.
            if (night) Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.22f)))
            HomeBackgroundGestures(controller)
            val homeFade = Modifier.graphicsLayer {
                val p = controller.drawerProgress
                val q = controller.stationProgress
                val sc = (1f - 0.07f * p - 0.05f * q) * homeReturn.value
                scaleX = sc; scaleY = sc
                alpha = (1f - p * 1.6f - q * 1.4f).coerceIn(0f, 1f)
                translationY = -p * 48f
                translationX = -q * size.width * 0.22f
            }
            HomeClock(controller, setup, motion, homeLayout, clockVisible, homeFade, depthOn = depthOn, spatial = spatial)
            if (setup.placement.split == null) StageFront(setup, motion, depthOn, clockVisible, spatial, homeLayout)
            HomeContent(
                controller, glance, setup, homeLayout, motion,
                Modifier.graphicsLayer {
                    // Home recedes as the drawer arrives: a little smaller, a little higher, then gone.
                    val p = controller.drawerProgress
                    val q = controller.stationProgress
                    val s = (1f - 0.07f * p - 0.05f * q) * homeReturn.value
                    scaleX = s; scaleY = s
                    alpha = (1f - p * 1.6f - q * 1.4f).coerceIn(0f, 1f)
                    translationY = -p * 48f
                    translationX = -q * size.width * 0.22f
                },
            )
            // Resolve the ink and backing together, but only apply the material under cards.
            val station = remember(targetColors, activeMap, settings.stationSurfaceTone, settings.stationGlassDensity) {
                val patch = activeMap?.band(0.10f, 0.86f)
                val support = if (patch == null || settings.stationSurfaceTone != SurfaceTone.Wallpaper) 0f else {
                    val opposite = if (targetColors.isLight) 1f - patch.luma else patch.luma
                    (opposite * 0.22f + patch.busy * 0.18f) * (1f - settings.stationGlassDensity)
                }
                stationSurfaceColors(targetColors, settings.stationSurfaceTone, settings.stationGlassDensity + support)
            }
            val stationPalette = animatedPalette(station.palette, settings.motionScale)
            val stationVeil by animateColorAsState(station.veil, Springs.Gentle.spec(settings.motionScale), label = "stationVeil")
            CompositionLocalProvider(LocalPalette provides stationPalette, LocalStationCardBacking provides stationVeil) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .offset { if (controller.stationOnScreen) IntOffset.Zero else IntOffset(100_000, 0) }
                        .graphicsLayer {
                            val q = controller.stationProgress
                            translationX = (1f - q) * size.width * 0.45f
                            // The tiles already composite their own fades. Avoid another screen-sized buffer.
                            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                            alpha = (q * 1.3f).coerceIn(0f, 1f)
                        }
                        .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } },
                ) {
                    StationScreen(controller)
                }
            }
            CompositionLocalProvider(LocalBackdrop provides backdrop) { Drawer(controller, apps, targetColors = targetColors, activeMap = activeMap) }
            if (controller.sheet == Sheet.Wallpaper) WallpaperSheet(controller)
            if (controller.sheet == Sheet.Widgets) WidgetPicker(controller)
            controller.pause?.let { MindfulPause(it, onResolve = controller::resolvePause) }
            ClockEditor(controller, liveSetup, homeLayout)
            GlideMenuOverlay(controller.menu, if (night) warmed(sourcePalette) else sourcePalette)
        }
    }
}
