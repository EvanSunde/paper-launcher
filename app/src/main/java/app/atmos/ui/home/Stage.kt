package app.atmos.ui.home

import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import app.atmos.ui.common.pressable
import app.atmos.ui.common.LocalSettings
import androidx.compose.foundation.horizontalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.semantics.role
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import app.atmos.ui.common.GlassSlider
import kotlin.math.roundToInt
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.first
import app.atmos.ui.clock.ClockPart
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.atmos.atmos
import app.atmos.core.color.AtmosPalette
import app.atmos.core.color.editorGlass
import app.atmos.data.AtmosSettings
import app.atmos.data.SceneClockAnchor
import app.atmos.data.AUTOMATIC_CLOCK_FACE
import app.atmos.data.effectiveClockFace
import app.atmos.data.ClockMode
import app.atmos.data.ClockLayer
import app.atmos.ui.LauncherController
import app.atmos.ui.clock.ClockFace
import app.atmos.ui.clock.ClockStyle
import app.atmos.data.ClockTweak
import app.atmos.ui.clock.GlassClockSettings
import app.atmos.ui.clock.WaterlineMode
import app.atmos.ui.clock.GlassLook
import app.atmos.ui.clock.ClockStage
import app.atmos.ui.clock.SceneClock
import app.atmos.ui.clock.SceneRead
import app.atmos.ui.glass.LocalPalette
import app.atmos.ui.glass.LocalBackdrop
import app.atmos.ui.glass.glass
import app.atmos.ui.theme.Flex
import app.atmos.ui.clock.ClockTypeEcho
import app.atmos.wallpaper.SceneSemanticsHub
import app.atmos.wallpaper.WallpaperMap
import app.atmos.wallpaper.WallpaperMapHub
import app.atmos.wallpaper.DepthReveal
import app.atmos.wallpaper.DepthStatus
import app.atmos.wallpaper.Scene
import app.atmos.wallpaper.SceneAnalyzer
import app.atmos.wallpaper.SceneProfile
import app.atmos.wallpaper.SpatialClockMask
import app.atmos.wallpaper.SpatialDepth
import app.atmos.wallpaper.SpatialForeground
import app.atmos.wallpaper.buildClockPlane
import app.atmos.wallpaper.manualOcclusionOpacity
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Parallax per layer, in dp at full tilt: the background moves least, the subject most. */
private const val BG_SHIFT = 4f
private const val CLOCK_SHIFT = 10f
private const val SUBJECT_SHIFT = 15f

/** Tilt and the depth reveal, shared by every layer of the scene. Read while drawing only. */
@Stable
class DepthMotion(val tilt: State<Offset>, val reveal: FloatState, val revealKey: State<Long>)

@Composable
fun rememberDepthMotion(tiltEnabled: Boolean, animate: Boolean = true): DepthMotion {
    val tilt = rememberTilt(tiltEnabled && animate)
    val start = DepthReveal.start.collectAsState()
    val reveal = remember { mutableFloatStateOf(1f) }
    LaunchedEffect(start.value, animate) {
        if (!animate) { reveal.floatValue = 1f; return@LaunchedEffect }
        if (start.value == 0L) return@LaunchedEffect
        while (true) {
            withFrameMillis { }
            val p = DepthReveal.progress()
            reveal.floatValue = p
            if (p >= 1f) break
        }
    }
    return remember { DepthMotion(tilt, reveal, start) }
}

/** A clock edit in progress: everything here previews live and is saved on Done. */
@Stable
class ClockEdit(face: ClockFace?, mode: ClockMode, y: Float?, x: Float?, scale: Float, depth: Boolean?, split: Boolean? = null, layer: ClockLayer = ClockLayer.Auto) {
    var face by mutableStateOf(face)
    var inheritFace by mutableStateOf(true)
    var resetRequested by mutableStateOf(false)
    var mode by mutableStateOf(mode)
    var y by mutableStateOf(y)
    /** 0 = left margin, 0.5 = centered, 1 = right margin; null = Atmos decides. */
    var x by mutableStateOf(x)
    var scale by mutableFloatStateOf(scale)
    var manualScale by mutableStateOf(false)
    var sceneAnchor by mutableStateOf<SceneClockAnchor?>(null)
    var depth by mutableStateOf(depth)
    var split by mutableStateOf(split)
    var layer by mutableStateOf(layer)
    var layerChanged by mutableStateOf(false)
    var splitHoursLayer by mutableStateOf<ClockLayer?>(null)
    var splitMinutesLayer by mutableStateOf<ClockLayer?>(null)
    var partLayersChanged by mutableStateOf(false)
    var allWallpapers by mutableStateOf(false)
    var finishDraft by mutableStateOf<GlassLook?>(null)
    /** Which generated clock the editor previews (Regenerate steps it; it wraps after the good ones). */
    var styleIndex by mutableIntStateOf(0)
    /** Preview the locked clock; Regenerate leaves it, and so does moving or restyling it. */
    var useLock by mutableStateOf(false)
    /** Lock state to save on Done. */
    var lockDraft by mutableStateOf(false)
    private var initialPose: List<Any?> = emptyList()
    private fun pose(): List<Any?> = listOf(face, inheritFace, mode, y, x, scale, manualScale, sceneAnchor, depth, split, layer, splitHoursLayer, splitMinutesLayer)
    /** True once anything that moves or reshapes the clock changed in this edit. */
    val poseChanged: Boolean get() = pose() != initialPose
    fun markPose() { initialPose = pose() }
}

/** Everything the clock and the depth layers need, decided once per frame of state. */
@Immutable
class ClockSetup(
    val scene: Scene?,
    val profile: SceneProfile?,
    val face: ClockFace,
    val autoFace: ClockFace,
    val mode: ClockMode,
    val placement: ClockPlacement,
    val ink: AtmosPalette,
    val stage: ClockStage?,
    val depthStatus: DepthStatus,
    val maps: SceneMaps? = null,
    /** False while a new wallpaper is still being read: the clock waits, so it moves only once. */
    val settled: Boolean = true,
    val modelOnlyClock: Boolean = false,
    val spatialForeground: SpatialForeground? = null,
    val glassLook: GlassLook = GlassLook(),
    val chosenLayer: ClockLayer = ClockLayer.Auto,
    val layerMessage: String? = null,
    val splitHoursLayer: ClockLayer? = null,
    val splitMinutesLayer: ClockLayer? = null,
    val splitPlanes: Map<ClockLayer, SpatialForeground?> = emptyMap(),
    val splitModelSubject: SpatialForeground? = null,
    val splitUsesModelSubject: Boolean = false,
    val spatialReady: Boolean = false,
    /** The composed style shown (null: a fixed face). */
    val style: ClockStyle? = null,
    /** A composition is locked to this wallpaper, and whether it is what is shown now. */
    val locked: Boolean = false,
    val lockShown: Boolean = false,
    /** Generated clocks available for this wallpaper, and which one is shown. */
    val styleCount: Int = 0,
    val styleIndex: Int = 0,
)

@Composable
fun rememberClockSetup(controller: LauncherController, settings: AtmosSettings): ClockSetup {
    val app = LocalContext.current.atmos
    val ctx = LocalContext.current
    val glassStore = remember(ctx) { GlassClockSettings.of(ctx) }
    val globalGlass by glassStore.look.collectAsStateWithLifecycle()
    val glassRevision by glassStore.photoRevision.collectAsStateWithLifecycle()
    val sceneAll by app.wallpapers.scene.collectAsStateWithLifecycle()
    val tweaks by app.clockTweaks.version.collectAsStateWithLifecycle()
    val depthStatus by app.wallpapers.depthStatus.collectAsStateWithLifecycle()
    val spatialResult by app.wallpapers.spatial.result.collectAsStateWithLifecycle()
    val spatialEnabled by app.wallpapers.spatial.enabled.collectAsStateWithLifecycle()
    val spatialPrefs by app.wallpapers.spatial.preferences.collectAsStateWithLifecycle()
    val spatialStatus by app.wallpapers.spatial.status.collectAsStateWithLifecycle()
    val scene = sceneAll?.takeIf { controller.wallpaperActive }
    val sourceProfile = scene?.profile
    val spatialAsset = spatialResult?.takeIf { spatialEnabled && it.bitmap === scene?.bitmap }
    val depthMap = spatialAsset?.map
    val onlyModel = spatialEnabled && spatialPrefs.clockMask == SpatialClockMask.DepthOnly
    val foreground = spatialAsset?.foreground?.takeIf { onlyModel }
    val profile = remember(sourceProfile, onlyModel, foreground) {
        if (!onlyModel) sourceProfile
        else sourceProfile?.copy(
            subjectBox = foreground?.box,
            subject = foreground?.coarse ?: FloatArray(0),
            subjectFine = foreground?.fine ?: FloatArray(0),
        )
    }
    val edit = controller.clockEdit
    val glass = edit?.finishDraft ?: remember(sourceProfile?.id, globalGlass, glassRevision) {
        glassStore.forPhoto(sourceProfile?.id, globalGlass)
    }
    val saved = remember(sourceProfile, tweaks) { app.clockTweaks.tweakFor(sourceProfile) }
    // Style memory across wallpapers is opt-in; ergonomic memory (where you keep the clock clear of) is on by default.
    val positionPrior = remember(sourceProfile, tweaks, settings.clockStyleLearning) { if (settings.clockStyleLearning) app.clockTweaks.positionPrior(sourceProfile) else null }
    val ergonomics = remember(tweaks, settings.clockErgonomicLearning) { if (settings.clockErgonomicLearning) app.clockTweaks.ergonomics() else null }
    val selectedLayer = edit?.layer ?: saved.layer ?: ClockLayer.Auto
    val positionTweak = edit?.let { saved.copy(y = it.y, x = it.x, centered = null, scale = it.scale, manualScale = it.manualScale, sceneAnchor = it.sceneAnchor, depth = it.depth, split = it.split, face = it.face?.name) } ?: saved
    // Compose the same layout for every layer choice. The old Boolean (including a migrated
    // Front preference) no longer alters the search; stacking is applied after composition.
    val tweak = positionTweak.copy(layer = null, depth = null)
    val lockedComposition = remember(sourceProfile?.id, tweaks) { ClockComposition.fromJson(app.clockTweaks.lockFor(sourceProfile)) }
    // A locked clock is shown as it was saved; in the editor until it is regenerated, moved or restyled.
    val lockApplies = lockedComposition != null && (edit == null || (edit.useLock && !edit.poseChanged))
    val mode = if (lockApplies) lockedComposition!!.mode else edit?.mode ?: settings.clockMode
    val bitmap = scene?.bitmap
    val anchor = tweak.sceneAnchor.takeIf { scene != null }
    val anchorLayer = anchor?.overlap == true && selectedLayer == ClockLayer.Auto
    val anchorThreshold = remember(depthMap, anchor, anchorLayer) {
        if (anchorLayer && anchor != null && depthMap != null) {
            // A median across a tiny patch rejects depth-map speckles at the tapped location.
            val samples = (-1..1).flatMap { j -> (-1..1).map { i ->
                depthMap.near(anchor.u + i * .007f, anchor.v + j * .007f)
            } }.sorted()
            ((samples[4] + .08f) * 64f).toInt().coerceIn(0, 64) / 64f
        } else null
    }
    val sampledPlane by produceState<Triple<android.graphics.Bitmap, Float, SpatialForeground?>?>(null, bitmap, depthMap, anchorThreshold) {
        val photo = bitmap
        val map = depthMap
        val threshold = anchorThreshold
        value = if (photo != null && map != null && threshold != null) {
            withContext(Dispatchers.Default) { Triple(photo, threshold, buildClockPlane(photo, map, threshold)) }
        } else null
    }
    val anchorMask = sampledPlane?.takeIf { it.first === bitmap && it.second == anchorThreshold }?.third
    val planningProfile = remember(profile, anchorMask) {
        if (anchorMask == null) profile else profile?.copy(subjectBox = anchorMask.box, subject = anchorMask.coarse, subjectFine = anchorMask.fine)
    }

    val candidatePlane by produceState<Triple<android.graphics.Bitmap, ClockLayer, SpatialForeground?>?>(null, bitmap, depthMap, selectedLayer) {
        val photo = bitmap
        val map = depthMap
        value = if (selectedLayer.usesSpatial && photo != null && map != null) {
            withContext(Dispatchers.Default) { Triple(photo, selectedLayer, buildClockPlane(photo, map, selectedLayer)) }
        } else null
    }
    val modelPlane = candidatePlane?.takeIf { it.first === bitmap && it.second == selectedLayer }
    val displayedForeground = if (selectedLayer.usesSpatial) modelPlane?.third else if (anchorLayer) anchorMask else foreground
    val chosenUsesModel = onlyModel || selectedLayer.usesSpatial || anchorLayer
    val manualMaskReady = when (selectedLayer) {
        ClockLayer.Auto, ClockLayer.Front -> false
        ClockLayer.Subject -> if (onlyModel) foreground != null else scene?.cutout != null
        else -> modelPlane?.third != null
    }
    val analysis by produceState<Pair<android.graphics.Bitmap, Pair<SceneRead?, SceneMaps?>>?>(null, bitmap) {
        value = bitmap?.let { b ->
            withContext(Dispatchers.Default) {
                b to (runCatching { SceneRead.of(b) }.getOrNull() to runCatching { SceneMaps.of(b) }.getOrNull())
            }
        }
    }
    val currentAnalysis = analysis?.takeIf { it.first === bitmap }?.second
    val read = currentAnalysis?.first
    val mapsNow = currentAnalysis?.second
    val geometryMap = depthMap.takeIf { spatialPrefs.adaptiveClock }
    // One shared reading of this wallpaper for every surface (glance, dock, drawer), built from the same maps.
    val wallpaperMap = remember(mapsNow, sourceProfile?.id, depthMap, spatialAsset?.geometry) {
        val m = mapsNow ?: return@remember null
        val id = sourceProfile?.id ?: return@remember null
        val geo = spatialAsset?.geometry?.takeIf { it.lightConfidence > 0.35f }
        WallpaperMap(id, m, sourceProfile.subjectFine, depthMap?.let { d -> { x: Float, y: Float -> d.near(x, y) } },
            lightSide = geo?.lightX?.coerceIn(-1f, 1f))
    }
    LaunchedEffect(wallpaperMap) { WallpaperMapHub.publish(wallpaperMap) }
    val autoFace = remember(profile, mode, read, mapsNow, geometryMap) {
        if (profile != null && mapsNow != null) ClockPlanner.autoFace(profile, mode, read, mapsNow, geometryMap) else ClockFace.auto(profile, mode)
    }
    val facePreference = if (edit == null) tweak.face else if (edit.inheritFace) null else edit.face?.name ?: AUTOMATIC_CLOCK_FACE
    val selectedFace = ClockFace.parse(effectiveClockFace(facePreference, settings.clockFace))
    var legacyFace = selectedFace ?: autoFace
    if (legacyFace == ClockFace.Window && scene == null) legacyFace = ClockFace.Poster // the cutout needs the picture
    val density = LocalDensity.current
    val win = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val planned = profile != null && mapsNow != null && win.width > 0 && win.height > 0
    val safeTop = WindowInsets.statusBars.getTop(density) + with(density) { 20.dp.toPx() }
    val canOcclude = settings.depthEffect && if (anchor != null) anchorMask != null else
        (geometryMap == null || spatialPrefs.spatialClockOverlap) && (if (onlyModel) foreground != null else scene?.cutout != null)
    val manualPosition = anchor != null || tweak.y != null || tweak.xBias != null
    // Fixed coordinates stay fixed, but can still read the surface slope under Perspective.
    val placementMap = if (anchor != null) depthMap else geometryMap
    val reserveBottom = if (settings.bottomGlance) with(density) { 72.dp.toPx() } else 0f
    fun baseInput(face: ClockFace, tweak: ClockTweak) = ClockPlanner.Input(
        ctx, mapsNow!!, planningProfile!!, read, mode, face, tweak, canOcclude,
        win.width.toFloat(), win.height.toFloat(), with(density) { 1.sp.toPx() }, density.density,
        splitAuto = settings.splitClock, splitAnywhere = settings.splitAnywhere, safeTopPx = safeTop, spatial = placementMap, positionPrior = positionPrior,
        protectDepthSubject = spatialPrefs.protectClockSubject, perspectiveAllowed = spatialPrefs.spatialClockPerspective,
        reserveBottomRowPx = reserveBottom, comparePlacements = edit != null && !manualPosition, anchorUsesDepth = anchorMask != null,
        ergonomics = ergonomics,
    )
    // Procedural typography: compose clocks for this photo once (off the main thread), best first. Position
    // edits do not regenerate them: dragging moves the clock, it does not change its type.
    val generative = settings.clockGenerative && scene != null
    val genTweak = tweak.copy(y = null, x = null, centered = null, sceneAnchor = null, scale = 1f, manualScale = false)
    val sceneGeometry = spatialAsset?.geometry
    val semanticsNow by SceneSemanticsHub.current.collectAsState()
    val semantics = semanticsNow?.takeIf { it.wallpaperId == sourceProfile?.id }
    val genKey = listOf(semantics, planningProfile, anchorMask, mode, selectedFace, autoFace, mapsNow, read, win, safeTop, reserveBottom, placementMap,
        canOcclude, genTweak, sceneGeometry, spatialPrefs.protectClockSubject, settings.splitClock, settings.splitAnywhere)
    var generated by remember(bitmap) { mutableStateOf<Pair<List<Any?>, List<ClockGenerator.Generated>>?>(null) }
    LaunchedEffect(genKey, planned, generative) {
        if (!planned || !generative) return@LaunchedEffect
        val base = baseInput(selectedFace ?: autoFace, genTweak)
        val list = withContext(Dispatchers.Default) {
            runCatching { ClockGenerator.generate(base, autoFace, selectedFace, sceneGeometry, semantics = semantics) }.getOrNull()
        }
        generated = genKey to list.orEmpty()
    }
    val styles = generated?.takeIf { it.first == genKey }?.second?.takeIf { generative }
    val stepped = if (edit != null) edit.styleIndex else controller.clockStyleIndex?.takeIf { it.first == sourceProfile?.id }?.second ?: 0
    // Regenerate is a real search: near the end of what was composed, a new round runs with a new seed,
    // told to stay away from every design already in the list (the ones you've seen and passed over).
    var rounds by remember(genKey) { mutableIntStateOf(0) }
    LaunchedEffect(genKey, stepped >= (styles?.size ?: Int.MAX_VALUE) - 2, rounds) {
        val list = styles ?: return@LaunchedEffect
        if (!generative || list.isEmpty() || stepped < list.size - 2 || rounds >= 6) return@LaunchedEffect
        val base = baseInput(selectedFace ?: autoFace, genTweak)
        val round = rounds + 1
        val more = withContext(Dispatchers.Default) {
            runCatching {
                ClockGenerator.generate(base, autoFace, selectedFace, sceneGeometry, seed = base.profile.id.hashCode() + round * 7907,
                    semantics = semantics, avoid = list, round = round)
            }.getOrNull()
        }.orEmpty()
        if (generated?.first == genKey) generated = genKey to (list + more)
        rounds = if (more.isEmpty()) 6 else round
    }
    // Hold the last choice during a refill. Only wrap once exploration is exhausted.
    val shownIndex = styles?.takeIf { it.isNotEmpty() }?.let {
        if (rounds >= 6) stepped.mod(it.size) else stepped.coerceIn(0, it.lastIndex)
    } ?: 0
    val pick = styles?.getOrNull(shownIndex)
    val style = if (lockedComposition != null && (edit == null || edit.useLock)) lockedComposition.style
        else pick?.style ?: generated?.second?.firstOrNull()?.style?.takeIf { generative }
    androidx.compose.runtime.SideEffect { if (edit == null) ClockTypeEcho.style = style }
    val face = if (lockApplies) lockedComposition!!.face else style?.material ?: legacyFace
    fun input() = with(ClockGenerator) { baseInput(face, tweak).with(style) }
    val fallback = remember(profile, mode, tweak, canOcclude, face, read, foreground, onlyModel) {
        ClockLayout.place(profile, mode, anchor?.let { tweak.copy(x = it.u, y = (it.v - .08f).coerceIn(.05f, .71f)) } ?: tweak, canOcclude && face != ClockFace.Lane, face, read)
    }
    // The finger's position previews immediately. Only the settled editor pose runs the glyph search.
    val key = listOf(planningProfile, anchorMask, mode, tweak, canOcclude, face, style, mapsNow, win, read, safeTop, reserveBottom, placementMap, positionPrior, ergonomics, spatialPrefs.protectClockSubject, spatialPrefs.spatialClockPerspective, foreground, onlyModel, settings.splitClock, settings.splitAnywhere)
    var asyncPlan by remember(bitmap, mode) { mutableStateOf<Pair<List<Any?>, ClockPlacement>?>(null) }
    LaunchedEffect(key, planned, edit != null, lockApplies) {
        if (!planned || lockApplies) return@LaunchedEffect
        if (edit != null) kotlinx.coroutines.delay(110)
        val inp = input()
        val p = withContext(Dispatchers.Default) { runCatching { ClockPlanner.plan(inp) }.getOrNull() }
        if (p != null) asyncPlan = key to p
    }
    val asyncNow = asyncPlan?.takeIf { it.first == key }?.second
    // While the full plan for a newly picked style runs, its quick generator plan stands in, so the clock
    // glides once to the generated pose instead of passing through a stale one.
    val interim = pick?.takeIf { it.style == style && !manualPosition && edit == null }?.placement
    val composed = when {
        lockApplies -> lockedComposition!!.placement
        !planned -> fallback
        asyncNow != null -> asyncNow
        interim != null -> interim
        edit != null || manualPosition -> fallback.copy(depth = false, ink = asyncPlan?.second?.ink)
        else -> asyncPlan?.second ?: fallback
    }
    val placement = composed.withLayer(selectedLayer, manualMaskReady)
    // A generated style may put the two halves at different depths; a hand-picked layer always wins.
    val hoursLayer = (if (edit != null) edit.splitHoursLayer else saved.splitHoursLayer) ?: style?.hoursLayer?.takeIf { depthMap != null }
    val minutesLayer = (if (edit != null) edit.splitMinutesLayer else saved.splitMinutesLayer) ?: style?.minutesLayer?.takeIf { depthMap != null }
    val requestedPlanes = remember(hoursLayer, minutesLayer, selectedLayer, placement.split != null) {
        if (placement.split == null) emptySet() else setOfNotNull(hoursLayer, minutesLayer).filter {
            it.usesSpatial && it != selectedLayer
        }.toSet()
    }
    val splitPlaneResult by produceState<Pair<android.graphics.Bitmap, Map<ClockLayer, SpatialForeground?>>?>(null, bitmap, depthMap, requestedPlanes) {
        val photo = bitmap
        val map = depthMap
        value = if (photo != null && map != null && requestedPlanes.isNotEmpty()) withContext(Dispatchers.Default) {
            photo to requestedPlanes.associateWith { buildClockPlane(photo, map, it) }
        } else null
    }
    val splitPlanes = splitPlaneResult?.takeIf { it.first === bitmap }?.second.orEmpty()
    val palette = LocalPalette.current
    val inkMemory = remember(sourceProfile?.id) { InkMemory() }
    val stableInk = remember(inkMemory, placement.ink) { placement.ink?.steadied(inkMemory) }
    val shownPlacement = remember(placement, stableInk) { if (stableInk == placement.ink) placement else placement.copy(ink = stableInk) }
    val ink = remember(palette, stableInk, placement.backdropLuma) {
        stableInk?.let { toneInk(palette, it) } ?: regionalInk(palette, placement.backdropLuma)
    }
    val subjectCoverage = profile?.subjectCoverage ?: 0f
    val stage = scene?.let { s ->
        remember(s, read, subjectCoverage) {
            ClockStage(s.bitmap, s.blur, s.profile.lightSide, s.bitmap.width, s.bitmap.height, read, subjectCoverage)
        }
    }
    val generating = generative && planned && generated?.first != genKey && lockedComposition == null
    val reading = scene != null && ((!onlyModel && depthStatus == DepthStatus.Finding) || mapsNow == null || generating ||
        (planned && edit == null && !lockApplies && asyncNow == null && interim == null))
    // A lock asked for in the editor is captured once the finished clock for the saved pose is planned.
    val pendingLock = controller.clockLockPending
    LaunchedEffect(pendingLock, composed, edit == null, reading) {
        if (pendingLock == null || pendingLock != sourceProfile?.id || edit != null || reading || asyncNow == null) return@LaunchedEffect
        app.clockTweaks.setLock(sourceProfile, ClockComposition(face, style, mode, composed).toJson())
        controller.clockLockPending = null
    }
    val status = when {
        scene == null -> DepthStatus.NoScene
        onlyModel && foreground != null -> DepthStatus.Ready
        onlyModel && spatialAsset != null -> DepthStatus.NoSubject
        onlyModel && spatialStatus in setOf(SpatialDepth.Status.NoDepth, SpatialDepth.Status.Unavailable, SpatialDepth.Status.Battery) -> DepthStatus.NoSubject
        onlyModel -> DepthStatus.Finding
        else -> depthStatus
    }
    val layerMessage = when {
        selectedLayer == ClockLayer.Auto && anchorLayer && !settings.depthEffect -> "Turn on Clock depth to layer this anchor."
        selectedLayer == ClockLayer.Auto && anchorLayer && depthMap == null -> "The point is locked. No cached depth yet."
        selectedLayer == ClockLayer.Auto && anchorLayer && placement.hasOcclusion -> "Closer scenery layers over the clock."
        selectedLayer == ClockLayer.Auto && anchorLayer -> "Clock stays in front where overlap would hide the digits."
        selectedLayer == ClockLayer.Auto -> null
        selectedLayer == ClockLayer.Front -> "Always in front, independent of Auto."
        selectedLayer == ClockLayer.Subject && !manualMaskReady -> "No usable subject cutout yet; the clock stays in front."
        selectedLayer.usesSpatial && !spatialEnabled -> "Enable Spatial in Clock settings to use this layer."
        selectedLayer.usesSpatial && depthMap == null -> "Waiting for this photo’s Spatial depth map."
        selectedLayer.usesSpatial && modelPlane == null -> "Preparing this depth plane…"
        selectedLayer.usesSpatial && !manualMaskReady -> "Nothing reaches this depth in the photo."
        selectedLayer == ClockLayer.Near -> "Only the closest scenery covers the clock."
        selectedLayer == ClockLayer.Middle -> "Near and middle-distance scenery cover the clock."
        selectedLayer == ClockLayer.Far -> "More of the scenery covers the clock; digits remain readable."
        else -> "The subject covers the clock; digits remain readable."
    }
    return ClockSetup(scene, sourceProfile, face, autoFace, mode, shownPlacement, ink, stage, status, mapsNow,
        settled = !reading, modelOnlyClock = chosenUsesModel, spatialForeground = displayedForeground, glassLook = glass,
        chosenLayer = selectedLayer, layerMessage = layerMessage, spatialReady = depthMap != null,
        splitHoursLayer = hoursLayer, splitMinutesLayer = minutesLayer, splitPlanes = splitPlanes,
        splitModelSubject = foreground, splitUsesModelSubject = onlyModel,
        style = style, locked = lockedComposition != null, lockShown = lockApplies,
        styleCount = styles?.size ?: 0, styleIndex = shownIndex)
}

// ------------------------------------------------------------------------------------------------- the stage

/** Scale that keeps the edges covered while a layer is shifted by [shift] px. */
private fun DrawScope.cover(shift: Offset) = 1f + 2f * max(abs(shift.x), abs(shift.y)) / min(size.width, size.height)

private inline fun DrawScope.sceneLayer(shift: Offset, zoom: Float, block: DrawScope.() -> Unit) =
    withTransform({ translate(shift.x, shift.y); scale(zoom, zoom, pivot = center) }, block)

/**
 * The back of the scene, drawn by the launcher itself so all layers move together: the wallpaper (with
 * the background behind the subject filled in), and the subject. The subject is drawn here once, so it
 * is always visible; [StageFront] draws it again above the clock as the reveal completes.
 *
 * A new wallpaper crossfades over the old one. [blurBackground] softens everything behind the subject
 * as it steps forward (a portrait look); [dim] darkens the picture for the cutout clock.
 */
@Composable
fun StageBack(
    setup: ClockSetup, motion: DepthMotion, editing: Boolean, depthOn: Boolean,
    blurBackground: Boolean = false, dim: Boolean = false,
    spatial: SpatialWarp? = null, drawer: () -> Float = { 0f }, drawerFocus: Boolean = true,
    /** Background effect while a panel (drawer, Station) is open, 0..1 each: blur, dim and a gentle zoom. */
    panelBlur: Float = 0.6f, panelDim: Float = 0.3f, panelZoom: Float = 0.5f,
    /** 0..1: light moving over the photo's depth surfaces (needs spatial depth). */
    depthLight: Float = 0f,
    photoLight: Boolean = true,
    atmosphere: Float = 0f,
    lightStyle: app.atmos.wallpaper.SpatialLightStyle = app.atmos.wallpaper.SpatialLightStyle.Natural,
    airStyle: app.atmos.wallpaper.SpatialAirStyle = app.atmos.wallpaper.SpatialAirStyle.Haze,
    touchLight: Boolean = false,
) {
    val scene = setup.scene ?: return
    val softImage = scene.blur
    val img = remember(scene.bitmap) { scene.bitmap.asImageBitmap() }
    var current by remember { mutableStateOf(img) }
    var previous by remember { mutableStateOf<ImageBitmap?>(null) }
    val fade = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(img) {
        if (current === img) return@LaunchedEffect
        previous = current; current = img
        fade.snapTo(0f)
        fade.animateTo(1f, androidx.compose.animation.core.tween(820, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)))
        previous = null
    }
    val view = LocalView.current
    val density = LocalDensity.current
    val bg = with(density) { BG_SHIFT.dp.toPx() }
    val subj = with(density) { SUBJECT_SHIFT.dp.toPx() }
    val box = scene.profile.subjectBox
    val plateAt = remember(box, scene.bitmap) { box?.let { SceneAnalyzer.plateRect(it, scene.bitmap.width, scene.bitmap.height) } }
    val spatialMesh = remember(spatial) { spatial?.mesh() }
    // The light map is built off the main thread, once per depth map.
    val lightMap by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, spatial?.scene?.map) {
        val m = spatial?.scene?.map
        value = if (m == null) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { DepthLight.normals(m) }.getOrNull() }
    }
    val spatialPlate = remember(spatial, plateAt) { if (plateAt != null) spatial?.mesh(plateAt) else null }
    val spatialCutout = remember(spatial, box) { if (box != null) spatial?.mesh(box) else null }
    val showDepth = !setup.modelOnlyClock && depthOn && scene.cutout != null && box != null
    val dimA by androidx.compose.animation.core.animateFloatAsState(if (dim) 0.52f else 0f, androidx.compose.animation.core.tween(600), label = "dim")
    // A depth map alone is not a portrait subject. Keep Home sharp unless the
    // explicit portrait setting has an actual foreground to work behind.
    val portraitSubject = showDepth ||
        (depthOn && setup.modelOnlyClock && !setup.chosenLayer.usesSpatial && setup.spatialForeground != null)
    val blurA by androidx.compose.animation.core.animateFloatAsState(
        if (blurBackground && portraitSubject) 1f else 0f, androidx.compose.animation.core.tween(500), label = "blur",
    )
    val blurPx = with(density) { 14.dp.toPx() }
    val pulse = if (editing && showDepth) {
        rememberInfiniteTransition(label = "edit").animateFloat(0.25f, 0.75f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
    } else null
    val accent = setup.ink.accent
    val loc = remember { IntArray(2) }
    val liquid = app.atmos.ui.glass.LocalLiquid.current
    Canvas(
        Modifier.fillMaxSize().graphicsLayer {
            val r = if (spatial == null) blurA * motion.reveal.floatValue * blurPx else 0f
            renderEffect = if (r > 0.5f) androidx.compose.ui.graphics.BlurEffect(r, r, androidx.compose.ui.graphics.TileMode.Clamp) else null
        },
    ) {
        view.getLocationOnScreen(loc)
        val t = motion.tilt.value
        val panel = drawer().coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
        val z = DepthReveal.zoom(motion.reveal.floatValue) * (1f + 0.05f * panelZoom * panel)
        // The wallpaper sits under the liquid: it drifts the other way from the glass and icons.
        val bgShift = Offset(t.x * bg - (liquid?.sloshX?.floatValue ?: 0f) * 0.3f, t.y * bg - (liquid?.sloshY?.floatValue ?: 0f) * 0.3f)
        val zc = z * cover(bgShift)
        sceneLayer(bgShift, zc) {
            // Zoom-through: the outgoing photo recedes a touch while the new one settles in from slightly closer.
            val through = if (previous != null) 1f - fade.value else 0f
            previous?.let { old -> withTransform({ scale(1f - 0.025f * (1f - through), 1f - 0.025f * (1f - through), center) }) { drawImage(old, dstOffset = IntOffset(-loc[0], -loc[1])) } }
            val alpha = if (previous != null) fade.value else 1f
            val reveal = motion.reveal.floatValue
            withTransform({ scale(1f + 0.05f * through * through, 1f + 0.05f * through * through, center) }) {
            if (spatialMesh != null && spatial != null && current === img) {
                spatialMesh.draw(this, scene.bitmap, loc, t, reveal, alpha)
                val soft = spatial.scene.farBlur
                val p = if (drawerFocus) drawer().coerceIn(0f, 1f) else 0f
                val blur = maxOf(p * p * (3f - 2f * p) * (0.35f + 0.6f * panelBlur), blurA * reveal * 0.52f)
                if (soft != null && blur > 0.01f) spatialMesh.draw(this, soft, loc, t, reveal, blur * alpha)
                // The photo's own shapes catch the light: the sun's side through the day, and the tilt.
                val lm = lightMap
                if (lm != null && (depthLight > 0f || atmosphere > 0f)) with(DepthLight) {
                    // The finger (window space) mapped into this layer, undoing its shift and zoom.
                    val glow = if (touchLight && depthLight > 0f) liquid?.touchGlow?.floatValue ?: 0f else 0f
                    val finger = if (glow > 0.001f) Offset(
                        (liquid!!.touchX.floatValue - loc[0] - size.width / 2f - bgShift.x) / zc + size.width / 2f,
                        (liquid.touchY.floatValue - loc[1] - size.height / 2f - bgShift.y) / zc + size.height / 2f,
                    ) else Offset.Zero
                    drawDepthLight(lm, Offset(-loc[0].toFloat(), -loc[1].toFloat()), scene.bitmap.width, scene.bitmap.height,
                        spatial.nearShift(t, reveal), t, depthLight * alpha * (1f - 0.6f * blur),
                        spatial.scene.geometry, photoLight, atmosphere * alpha, lightStyle, airStyle, finger, glow)
                }
            } else {
                drawImage(current, dstOffset = IntOffset(-loc[0], -loc[1]), alpha = alpha)
                // The wallpaper softens behind an open drawer or Station, for every photo (not only with depth).
                val b = panel * panelBlur * 0.9f
                if (softImage != null && b > 0.01f) drawImage(softImage, dstOffset = IntOffset(-loc[0], -loc[1]),
                    dstSize = IntSize(current.width, current.height), alpha = b * alpha, filterQuality = androidx.compose.ui.graphics.FilterQuality.Low)
            }
            }
            val plate = scene.plate
            if (showDepth && previous == null && plate != null && plateAt != null) {
                if (spatialPlate != null) spatialPlate.draw(this, plate.asAndroidBitmap(), loc, t, reveal)
                else drawImage(plate, dstOffset = IntOffset(plateAt.left - loc[0], plateAt.top - loc[1]), dstSize = IntSize(plateAt.width(), plateAt.height()))
            }
        }
        if (dimA > 0f) drawRect(Color.Black.copy(alpha = dimA))
        if (panel > 0f && panelDim > 0f) drawRect(Color.Black.copy(alpha = 0.45f * panelDim * panel))
    }
    if (showDepth) Canvas(Modifier.fillMaxSize()) {
        view.getLocationOnScreen(loc)
        val t = motion.tilt.value
        val zc = DepthReveal.zoom(motion.reveal.floatValue) * cover(Offset(t.x * bg, t.y * bg))
        sceneLayer(if (spatialCutout != null) Offset(t.x * bg, t.y * bg) else Offset(t.x * subj, t.y * subj), zc) {
            val cut = scene.cutout!!
            val at = IntOffset(box!!.left - loc[0], box.top - loc[1]); val sz = IntSize(box.width(), box.height())
            val a = if (previous != null) fade.value else 1f
            val through = if (previous != null) 1f - fade.value else 0f
            withTransform({ scale(1f + 0.05f * through * through, 1f + 0.05f * through * through, center) }) {
            val pulseAlpha = pulse?.value ?: 0f
            if (pulseAlpha > 0f) {
                // While editing, the subject's outline glows so you can see what the clock tucks behind.
                val g = 6.dp.roundToPx()
                drawImage(cut, dstOffset = IntOffset(at.x - g, at.y - g), dstSize = IntSize(sz.width + 2 * g, sz.height + 2 * g), alpha = pulseAlpha, colorFilter = ColorFilter.tint(accent))
            }
            if (spatialCutout != null) spatialCutout.draw(this, cut.asAndroidBitmap(), loc, t, motion.reveal.floatValue, a)
            else drawImage(cut, dstOffset = at, dstSize = sz, alpha = a)
            }
        }
    }
}

/** The subject again, above the clock: it fades in as the reveal settles, so the subject steps in front. */
@Composable
fun StageFront(
    setup: ClockSetup, motion: DepthMotion, depthOn: Boolean,
    visible: State<Float>? = null, spatial: SpatialWarp? = null, layout: HomeLayoutState? = null,
    splitMask: ClockLayer? = null, splitRect: android.graphics.RectF? = null,
) {
    val scene = setup.scene ?: return
    if (!depthOn || (splitMask == null && !setup.placement.hasOcclusion)) return
    val layer = splitMask ?: setup.chosenLayer
    val modelCut = when {
        splitMask == null || splitMask == ClockLayer.Auto || splitMask == setup.chosenLayer -> setup.spatialForeground
        splitMask.usesSpatial -> setup.splitPlanes[splitMask]
        else -> setup.splitModelSubject
    }
    val useModel = when {
        splitMask == null || splitMask == ClockLayer.Auto || splitMask == setup.chosenLayer -> setup.modelOnlyClock
        splitMask.usesSpatial -> true
        else -> setup.splitUsesModelSubject
    }
    val box = (if (useModel) modelCut?.box else scene.profile.subjectBox) ?: return
    val cut = (if (useModel) modelCut?.image else scene.cutout) ?: return
    val view = LocalView.current
    val subj = with(LocalDensity.current) { SUBJECT_SHIFT.dp.toPx() }
    val bg = with(LocalDensity.current) { BG_SHIFT.dp.toPx() }
    val mesh = remember(spatial, box) { spatial?.takeIf { it.scene.bitmap === scene.bitmap }?.mesh(box) }
    val followsBase = mesh != null || useModel
    val loc = remember { IntArray(2) }
    val eraser = remember { Paint().apply { blendMode = BlendMode.DstOut } }
    Canvas(Modifier.fillMaxSize()) {
        val p = motion.reveal.floatValue
        val r = splitRect ?: layout?.clockRect
        val guard = if (layer.hasForeground) {
            val fine = if (useModel) modelCut?.fine else scene.profile.subjectFine
            if (r == null || r.isEmpty || fine == null) 0.40f
            else manualOcclusionOpacity(fine, r.left / size.width, r.top / size.height, r.right / size.width, r.bottom / size.height)
        } else 1f
        val a = ((p - 0.3f) / 0.5f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) } * (visible?.value ?: 1f) * guard
        if (a <= 0f) return@Canvas
        view.getLocationOnScreen(loc)
        val t = motion.tilt.value
        val zc = DepthReveal.zoom(p) * cover(Offset(t.x * bg, t.y * bg))
        sceneLayer(if (followsBase) Offset(t.x * bg, t.y * bg) else Offset(t.x * subj, t.y * subj), zc) {
            val blend = if (splitMask == null) BlendMode.SrcOver else BlendMode.DstOut
            if (mesh != null) {
                val canvas = drawContext.canvas
                if (splitMask != null) {
                    val pad = 38.dp.toPx()
                    val area = Rect(box.left - loc[0] - pad, box.top - loc[1] - pad, box.right - loc[0] + pad, box.bottom - loc[1] + pad)
                    canvas.saveLayer(area, eraser)
                    try { mesh.draw(this, cut.asAndroidBitmap(), loc, t, p, a) } finally { canvas.restore() }
                } else mesh.draw(this, cut.asAndroidBitmap(), loc, t, p, a)
            } else drawImage(cut, dstOffset = IntOffset(box.left - loc[0], box.top - loc[1]), dstSize = IntSize(box.width(), box.height()), alpha = a, blendMode = blend)
        }
    }
}

// ------------------------------------------------------------------------------------------------- the clock layer

/** Shared with the glance below the clock. */
@Stable
class HomeLayoutState {
    var clockBottom by mutableIntStateOf(0)
    /** How the glance lines up under the clock: 0 = left, 0.5 = centre, 1 = right. */
    var glanceAlign by mutableFloatStateOf(0f)
    /** The clock's bounds in this window, for the editor's guides. Not snapshot state: read while drawing. */
    val clockRect = android.graphics.RectF()
}

/**
 * Wallpaper changes, choreographed: the clock fades out with the old picture, waits until the new one
 * has been read (subject, depth, the planned spot), and comes back once, already in its new place and
 * colour, as the depth reveal plays. Without this the clock jumped two or three times as each piece of
 * the analysis arrived. Within one wallpaper, changes pass straight through (and animate in [HomeClock]).
 */
@Composable
fun rememberShownSetup(setup: ClockSetup): Pair<ClockSetup, State<Float>> {
    val latest by rememberUpdatedState(setup)
    var shown by remember { mutableStateOf(setup) }
    var swapping by remember { mutableStateOf(false) }
    val vis = remember { androidx.compose.animation.core.Animatable(1f) }
    val bmp = setup.scene?.bitmap
    LaunchedEffect(bmp) {
        if (shown.scene?.bitmap === bmp) return@LaunchedEffect
        swapping = true
        vis.animateTo(0f, androidx.compose.animation.core.tween(240, easing = androidx.compose.animation.core.FastOutLinearInEasing))
        kotlinx.coroutines.withTimeoutOrNull(1800) { androidx.compose.runtime.snapshotFlow { latest.settled }.first { it } }
        shown = latest
        swapping = false
        DepthReveal.trigger()
        vis.animateTo(1f, androidx.compose.animation.core.tween(560, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
    }
    val result = if (!swapping && setup.scene?.bitmap === shown.scene?.bitmap) setup else shown
    // Only a new picture needs remembering here; within one picture the live setup passes straight through.
    androidx.compose.runtime.SideEffect { if (!swapping && shown.scene?.bitmap !== result.scene?.bitmap) shown = result }
    return result to vis.asState()
}

/** The ink's main colours glide to new values instead of switching. */
@Composable
internal fun animatedSupport(target: Float): Float =
    androidx.compose.animation.core.animateFloatAsState(target, androidx.compose.animation.core.tween(320), label = "inkSupport").value

@Composable
internal fun animatedInk(ink: AtmosPalette, strength: Float = LocalSettings.current.clockInkTint): AtmosPalette {
    val toned = remember(ink, strength) {
        fun tint(color: Color): Color {
            if (strength >= 0.999f) return color
            val lch = app.atmos.core.color.OkLch.from(color)
            return lch.copy(c = lch.c * strength).toColor(color.alpha)
        }
        ink.copy(onWallpaper = tint(ink.onWallpaper), onWallpaperMuted = tint(ink.onWallpaperMuted),
            accent = tint(ink.accent), accentAlt = tint(ink.accentAlt))
    }
    val spec = androidx.compose.animation.core.tween<Color>(520)
    val on by androidx.compose.animation.animateColorAsState(toned.onWallpaper, spec, label = "on")
    val muted by androidx.compose.animation.animateColorAsState(toned.onWallpaperMuted, spec, label = "muted")
    val acc by androidx.compose.animation.animateColorAsState(toned.accent, spec, label = "acc")
    val alt by androidx.compose.animation.animateColorAsState(toned.accentAlt, spec, label = "alt")
    return toned.copy(onWallpaper = on, onWallpaperMuted = muted, accent = acc, accentAlt = alt)
}

/** What makes two clocks different things to draw (rather than one clock in two places): crossfaded, not glided. */
@Immutable
private data class ClockLook(val face: ClockFace, val style: ClockStyle?, val mode: ClockMode, val split: Boolean)

/** The clock's pose, animated once for every look so a morph glides and crossfades at the same time. */
@Stable
private class ClockPose(
    val y: State<Float>, val x: State<Float>, val scale: State<Float>,
    val hx: State<Float>, val hy: State<Float>, val hs: State<Float>,
    val mx: State<Float>, val my: State<Float>, val ms: State<Float>,
)

@Composable
fun HomeClock(controller: LauncherController, setup: ClockSetup, motion: DepthMotion, layout: HomeLayoutState, visible: State<Float>, modifier: Modifier = Modifier, depthOn: Boolean = false, spatial: SpatialWarp? = null) {
    LaunchedEffect(controller.clockEditRequested) {
        if (controller.clockEditRequested) { controller.clockEditRequested = false; controller.editClock(setup) }
    }
    val motionScale = app.atmos.core.motion.LocalMotionScale.current
    val look = ClockLook(setup.face, setup.style, setup.mode, setup.placement.split != null)
    val morphMillis = (480f / motionScale.coerceAtLeast(0.05f)).toInt().coerceIn(140, 1600)
    // Dragging in the editor follows the finger exactly; everything else glides, including a
    // regenerated or restyled clock while the editor is open.
    var gliding by remember { mutableStateOf(false) }
    var firstLook by remember { mutableStateOf(true) }
    LaunchedEffect(look) {
        if (firstLook) { firstLook = false; return@LaunchedEffect }
        gliding = true
        kotlinx.coroutines.delay(morphMillis + 400L)
        gliding = false
    }
    val follow = controller.clockEdit != null && !gliding
    fun spec(): androidx.compose.animation.core.AnimationSpec<Float> =
        if (follow || motionScale <= 0f) androidx.compose.animation.core.snap()
        else androidx.compose.animation.core.spring(0.86f, 160f * motionScale)
    val p = setup.placement
    var heldSplit by remember { mutableStateOf(p.split) }
    androidx.compose.runtime.SideEffect { if (p.split != null) heldSplit = p.split }
    val sp = p.split ?: heldSplit
    val glide = spec()
    val pose = ClockPose(
        animateFloatAsState(p.y, glide, label = "y"), animateFloatAsState(p.x, glide, label = "x"),
        animateFloatAsState(p.scale, glide, label = "scale"),
        animateFloatAsState(sp?.hours?.x ?: p.x, glide, label = "hx"), animateFloatAsState(sp?.hours?.y ?: p.y, glide, label = "hy"),
        animateFloatAsState(sp?.hours?.scale ?: p.scale, glide, label = "hs"),
        animateFloatAsState(sp?.minutes?.x ?: p.x, glide, label = "mx"), animateFloatAsState(sp?.minutes?.y ?: p.y, glide, label = "my"),
        animateFloatAsState(sp?.minutes?.scale ?: p.scale, glide, label = "ms"),
    )
    val latest = remember { HashMap<ClockLook, ClockSetup>() }
    latest[look] = setup
    if (motionScale <= 0f) {
        latest.keys.retainAll { it == look }
        HomeClockBody(controller, setup, motion, layout, visible, modifier, depthOn, spatial, pose, primary = true)
        return
    }
    LaunchedEffect(look) {
        kotlinx.coroutines.delay(morphMillis + 250L)
        latest.keys.retainAll { it == look }
    }
    androidx.compose.animation.Crossfade(look, Modifier.fillMaxSize(), androidx.compose.animation.core.tween(morphMillis), label = "clock-morph") { shown ->
        HomeClockBody(controller, latest[shown] ?: setup, motion, layout, visible, modifier, depthOn, spatial, pose, primary = shown == look)
    }
}

@Composable
private fun HomeClockBody(
    controller: LauncherController, setup: ClockSetup, motion: DepthMotion, layout: HomeLayoutState, visible: State<Float>,
    modifier: Modifier, depthOn: Boolean, spatial: SpatialWarp?, pose: ClockPose, primary: Boolean,
) {
    val density = LocalDensity.current
    val topInset = WindowInsets.statusBars.getTop(density)
    val clockPx = with(density) { CLOCK_SHIFT.dp.toPx() }
    val sink = with(density) { 26.dp.toPx() }
    val now = rememberMinute()
    val edit = controller.clockEdit
    val p = setup.placement
    val split = p.split
    if (split != null) {
        SplitHomeClock(controller, setup, motion, layout, visible, modifier, depthOn, split, now, spatial, pose, primary)
        return
    }
    val ay = pose.y.value
    val ax = pose.x.value
    val asc = pose.scale.value
    val ink = animatedInk(setup.ink)
    val halo = animatedSupport(p.ink?.halo ?: 0f)
    BoxWithConstraints(clockMotion(modifier.fillMaxSize(), motion, visible, clockPx, sink)) {
        val height = constraints.maxHeight
        val width = constraints.maxWidth
        val clockMaxW = (width - with(density) { 52.dp.toPx() }).coerceAtLeast(1f)
        val tap = if (edit == null && primary) Modifier.pointerInput(setup.profile?.id) {
            detectTapGestures(onTap = { controller.openClockApp() }, onLongPress = { controller.editClock(setup) })
        } else Modifier
        val clockY = maxOf(topInset + with(density) { 20.dp.roundToPx() }, (ay * height).toInt())
        var clockH by remember { mutableIntStateOf(0) }
        val clockBottom = clockY + clockH
        if (primary) androidx.compose.runtime.SideEffect {
            layout.clockBottom = clockBottom
            layout.glanceAlign = when { ax < 0.3f -> 0f; ax > 0.7f -> 1f; else -> 0.5f }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(0, clockY) }
                .padding(horizontal = 26.dp),
            contentAlignment = BiasAlignment(ax * 2f - 1f, -1f),
        ) {
            SceneClock(
                now = now, mode = setup.mode, face = setup.face, scale = asc, ink = ink, stage = setup.stage,
                tilt = { motion.tilt.value }, reveal = { motion.reveal.floatValue }, revealKey = motion.revealKey.value,
                lowPower = controller.lowPower, align = ax, glassFinish = LocalSettings.current.clockGlassFrost, waterFlow = LocalSettings.current.waterFlow, waterReacts = LocalSettings.current.waterMotion, active = { controller.drawerProgress < 0.05f && controller.stationProgress < 0.05f }, maxWidth = clockMaxW, halo = halo, glassLook = setup.glassLook,
                perspectiveStrength = LocalSettings.current.clockPerspectiveStrength, perspectiveSurface = setup.placement.surface,
                style = setup.style, digitMotion = LocalSettings.current.clockDigitMotion,
                modifier = Modifier
                    .onSizeChanged { clockH = it.height }
                    .onGloballyPositioned { c -> if (primary) { val b = c.boundsInWindow(); layout.clockRect.set(b.left, b.top, b.right, b.bottom) } }
                    .then(tap),
            )
        }
    }
}

private fun clockMotion(modifier: Modifier, motion: DepthMotion, visible: State<Float>, shift: Float, sink: Float) =
    modifier.graphicsLayer {
        val r = motion.reveal.floatValue
        val t = motion.tilt.value
        val v = visible.value
        val z = DepthReveal.zoom(r) * (1f + 0.05f * (1f - r)) * (0.97f + 0.03f * v)
        scaleX = z; scaleY = z
        alpha = v
        transformOrigin = TransformOrigin.Center
        translationX = t.x * shift
        translationY = t.y * shift - (1f - r) * sink
    }

/** Limit the mask layer to the visible digit group instead of allocating a fullscreen buffer. */
private fun Modifier.splitMaskLayer(bounds: () -> Rect, viewOrigin: () -> Offset): Modifier =
    drawWithCache {
        val paint = Paint()
        val pad = 38.dp.toPx()
        onDrawWithContent {
            val r = bounds()
            if (r.width <= 0f || r.height <= 0f) return@onDrawWithContent
            val origin = viewOrigin()
            val left = (r.left - origin.x - pad).coerceAtLeast(0f)
            val top = (r.top - origin.y - pad).coerceAtLeast(0f)
            val right = (r.right - origin.x + pad).coerceAtMost(size.width)
            val bottom = (r.bottom - origin.y + pad).coerceAtMost(size.height)
            if (left >= right || top >= bottom) return@onDrawWithContent
            clipRect(left, top, right, bottom) {
                val canvas = drawContext.canvas
                canvas.saveLayer(Rect(left, top, right, bottom), paint)
                try { this@onDrawWithContent.drawContent() } finally { canvas.restore() }
            }
        }
    }

@Composable
private fun SplitHomeClock(
    controller: LauncherController, setup: ClockSetup, motion: DepthMotion, layout: HomeLayoutState,
    visible: State<Float>, modifier: Modifier, depthOn: Boolean, split: SplitPlan, now: Long, spatial: SpatialWarp?,
    pose: ClockPose, primary: Boolean,
) {
    val density = LocalDensity.current
    val palette = LocalPalette.current
    val top = WindowInsets.statusBars.getTop(density) + with(density) { 20.dp.roundToPx() }
    val shift = with(density) { CLOCK_SHIFT.dp.toPx() }
    val sink = with(density) { 26.dp.toPx() }
    var hourH by remember { mutableIntStateOf(0) }
    var minuteH by remember { mutableIntStateOf(0) }
    val rects = remember { arrayOf(android.graphics.RectF(), android.graphics.RectF()) }
    val drawRects = remember { Array(2) { mutableStateOf(Rect.Zero) } }
    val viewOrigins = remember { Array(2) { mutableStateOf(Offset.Zero) } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = constraints.maxHeight
        val width = constraints.maxWidth
        val maxWidth = (width - with(density) { 44.dp.toPx() }).coerceAtLeast(1f)
        // Each half glides on its own when the composition changes (the pose is shared across a morph).
        val glided = listOf(
            split.hours.copy(x = pose.hx.value, y = pose.hy.value, scale = pose.hs.value),
            split.minutes.copy(x = pose.mx.value, y = pose.my.value, scale = pose.ms.value),
        )
        fun y(at: PartAt) = (at.y * height).toInt().coerceAtLeast(top)
        // Read measured heights in composition so the first layout invalidates this block.
        val clockBottom = maxOf(y(glided[0]) + hourH, y(glided[1]) + minuteH)
        if (primary) androidx.compose.runtime.SideEffect {
            layout.clockBottom = clockBottom
            val lower = if (split.minutes.y >= split.hours.y) split.minutes else split.hours
            layout.glanceAlign = when { lower.x < 0.25f -> 0f; lower.x > 0.45f -> 1f; else -> 0.5f }
        }
        val tap = if (controller.clockEdit == null && primary) Modifier.pointerInput(setup.profile?.id) {
            detectTapGestures(onTap = { controller.openClockApp() }, onLongPress = { controller.editClock(setup) })
        } else Modifier
        val positions = glided
        // The cutout is composited between independent clock layers. A front digit does not
        // require punching a rectangular hole through the foreground subject.
        val independent = listOfNotNull(setup.splitHoursLayer, setup.splitMinutesLayer).any { it != ClockLayer.Auto }
        repeat(if (independent) 1 else 2) { pass ->
            positions.forEachIndexed { index, at ->
                val choice = if (index == 0) setup.splitHoursLayer else setup.splitMinutesLayer
                val inherited = choice == null || choice == ClockLayer.Auto
                val occlude = independent && (if (inherited) at.behind && depthOn else choice?.hasForeground == true)
                val mask = if (inherited) setup.chosenLayer else choice ?: ClockLayer.Auto
                androidx.compose.runtime.key(index, at.behind) {
                    if (independent || (pass == 0) == at.behind) {
                        val x = (at.x * width).toInt()
                        val y = y(at)
                        val partMemory = remember(setup.profile?.id, index) { InkMemory() }
                        val part = remember(partMemory, at.ink) { at.ink?.steadied(partMemory) }
                        val partInk = animatedInk(part?.let { toneInk(palette, it) } ?: setup.ink)
                        val partHalo = animatedSupport(part?.halo ?: 0f)
                        val drawLayer = if (occlude) {
                            Modifier.onGloballyPositioned { viewOrigins[index].value = it.positionInWindow() }
                                .splitMaskLayer({ drawRects[index].value }, { viewOrigins[index].value })
                        } else Modifier
                        Box(Modifier.fillMaxSize().then(drawLayer)) {
                            Box(clockMotion(modifier.fillMaxSize(), motion, visible, shift, sink)) {
                            SceneClock(
                                now = now, mode = setup.mode, face = setup.face, scale = at.scale, ink = partInk,
                                stage = setup.stage, tilt = { motion.tilt.value }, reveal = { motion.reveal.floatValue },
                                revealKey = motion.revealKey.value, lowPower = controller.lowPower, glassFinish = LocalSettings.current.clockGlassFrost, waterFlow = LocalSettings.current.waterFlow, waterReacts = LocalSettings.current.waterMotion, active = { controller.drawerProgress < 0.05f && controller.stationProgress < 0.05f },
                                part = if (index == 0) ClockPart.Hours else ClockPart.Minutes,
                                halo = partHalo, maxWidth = maxWidth, glassLook = setup.glassLook,
                                perspectiveStrength = LocalSettings.current.clockPerspectiveStrength, perspectiveSurface = setup.placement.surface,
                                style = setup.style, digitMotion = LocalSettings.current.clockDigitMotion,
                                modifier = Modifier.offset { IntOffset(x, y) }
                                    .testTag(if (index == 0) "clock-hours" else "clock-minutes")
                                    .onSizeChanged { if (index == 0) hourH = it.height else minuteH = it.height }
                                    .onGloballyPositioned { c ->
                                        val b = c.boundsInWindow()
                                        drawRects[index].value = b
                                        rects[index].set(b.left, b.top, b.right, b.bottom)
                                        if (primary) { layout.clockRect.set(rects[0]); layout.clockRect.union(rects[1]) }
                                    }.then(tap),
                            )
                            }
                            if (occlude) StageFront(setup, motion, true, visible, spatial, splitMask = mask, splitRect = rects[index])
                        }
                    }
                }
            }
            if (!independent && pass == 0) StageFront(setup, motion, depthOn, visible, spatial, layout)
        }
    }
}

// ------------------------------------------------------------------------------------------------- the editor

/** Positions the clock likes to rest at: the left margin, the middle, the right margin. */
private val SNAPS = floatArrayOf(0f, 0.5f, 1f)

/**
 * Clock editing, in place. One finger moves the clock anywhere, following the finger exactly; it settles
 * softly onto the left margin, the center and the right margin (with a tick and a guide line). Two fingers
 * resize it smoothly, or use the Size slider. Faces preview live; depth can be turned off per wallpaper.
 */
@Composable
fun ClockEditor(controller: LauncherController, setup: ClockSetup, layout: HomeLayoutState) {
    val edit = controller.clockEdit
    val currentSetup by rememberUpdatedState(setup)
    AnimatedVisibility(edit != null, enter = fadeIn(), exit = fadeOut()) {
        val e = edit ?: return@AnimatedVisibility
        val context = LocalContext.current
        val glassStore = remember(context) { GlassClockSettings.of(context) }
        var tab by remember { mutableIntStateOf(0) }
        var layerTarget by remember { mutableIntStateOf(0) }
        var detailedFinish by remember { mutableStateOf(false) }
        var pickingAnchor by remember(e) { mutableStateOf(false) }
        // While a finger moves the clock, the panel steps back so the wallpaper and clock are clear.
        var dragging by remember { mutableStateOf(false) }
        var collapsed by remember(e) { mutableStateOf(false) }
        val scenePalette = LocalPalette.current
        val material = remember(scenePalette) { editorGlass(scenePalette, 1.5f) }
        val palette = material.palette
        val density = LocalDensity.current
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val h = constraints.maxHeight.toFloat()
            val w = constraints.maxWidth.toFloat()
            val margin = with(density) { 26.dp.toPx() }
            val magnet = with(density) { 14.dp.toPx() }
            val panelMax = maxHeight * 0.45f
            // Where the finger would put the clock, before snapping: kept so a snap releases smoothly.
            var rawX by remember { mutableFloatStateOf(Float.NaN) }
            var snapped by remember { mutableIntStateOf(-1) }
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            dragging = true
                            do {
                                val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            } while (ev.changes.any { it.pressed })
                            dragging = false
                        }
                    }
                    .pointerInput(e, pickingAnchor) {
                        if (pickingAnchor) {
                            detectTapGestures { point ->
                                e.sceneAnchor = SceneClockAnchor.of(point.x / w, point.y / h, e.sceneAnchor?.overlap == true)
                                e.x = null; e.y = null; rawX = Float.NaN; snapped = -1
                                pickingAnchor = false
                                controller.haptics.tick()
                            }
                            return@pointerInput
                        }
                        detectTransformGestures { _, pan, zoom, _ ->
                            if (pan != Offset.Zero) {
                                e.sceneAnchor = null
                                val clockW = layout.clockRect.width().coerceAtLeast(1f)
                                val travel = (w - 2 * margin - clockW).coerceAtLeast(1f)
                                if (rawX.isNaN()) rawX = e.x ?: currentSetup.placement.x
                                rawX = (rawX + pan.x / travel).coerceIn(-0.05f, 1.05f)
                                val near = SNAPS.indexOfFirst { abs(rawX - it) * travel < magnet }
                                if (near != snapped) { snapped = near; if (near >= 0) controller.haptics.tick() }
                                e.x = if (near >= 0) SNAPS[near] else rawX.coerceIn(0f, 1f)
                                val y0 = e.y ?: currentSetup.placement.y
                                e.y = (y0 + pan.y / h).coerceIn(0.04f, 0.72f)
                            }
                            if (abs(zoom - 1f) > 0.002f) {
                                val prior = if (e.manualScale) e.scale else currentSetup.placement.rawScale
                                e.scale = (prior * zoom).coerceIn(0.25f, 1.8f); e.manualScale = true
                            }
                        }
                    },
            )
            // Guides: a soft frame around the clock, and the line it snapped to.
            val accent = palette.accent
            Canvas(Modifier.fillMaxSize()) {
                val r = layout.clockRect
                if (r.width() > 0f) {
                    val pad = 10.dp.toPx()
                    drawRoundRect(
                        accent.copy(alpha = 0.55f), topLeft = Offset(r.left - pad, r.top - pad),
                        size = androidx.compose.ui.geometry.Size(r.width() + 2 * pad, r.height() + 2 * pad),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(18.dp.toPx()),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(1.2.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
                    )
                }
                e.sceneAnchor?.let { a ->
                    val point = Offset(a.u * size.width, a.v * size.height)
                    drawCircle(accent, 8.dp.toPx(), point, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                    drawCircle(accent, 2.dp.toPx(), point)
                }
                val gx = when (snapped) { 0 -> margin; 1 -> size.width / 2; 2 -> size.width - margin; else -> -1f }
                if (gx >= 0f) drawLine(accent.copy(alpha = 0.7f), Offset(gx, 0f), Offset(gx, size.height), 1.dp.toPx())
            }
            val stepBack = androidx.compose.animation.core.animateFloatAsState(if (dragging && !pickingAnchor) 1f else 0f,
                androidx.compose.animation.core.spring(0.9f, 420f), label = "stepBack")
            CompositionLocalProvider(LocalPalette provides palette) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(12.dp)
                    .graphicsLayer {
                        val k = stepBack.value
                        alpha = 1f - 0.72f * k
                        translationY = k * 36.dp.toPx()
                    }
                    .glass(RoundedCornerShape(28.dp), emphasis = 1.5f)
                    .background(material.support)
                    .animateContentSize(androidx.compose.animation.core.spring(0.85f, 500f))
                    .padding(top = 6.dp, bottom = 14.dp),
            ) {
                CompositionLocalProvider(LocalBackdrop provides null) {
                // Handle: tap to fold the panel down to this header and see more of the wallpaper.
                Box(Modifier.fillMaxWidth().height(22.dp).pressable({ collapsed = !collapsed })
                    .semantics { contentDescription = if (collapsed) "Show controls" else "Hide controls" },
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(width = 36.dp, height = 4.dp).clip(RoundedCornerShape(50)).background(palette.onGlassMuted.copy(alpha = 0.5f)))
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    EditChip("Cancel") { controller.cancelClockEdit() }
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text("Clock Studio", style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 16.sp, color = palette.onGlass), maxLines = 1)
                        Text(when {
                            setup.lockShown || (e.lockDraft && setup.locked) -> "Locked to this photo"
                            setup.style != null && setup.styleCount > 0 -> "Composed for this photo · ${setup.styleIndex + 1} of ${setup.styleCount}"
                            e.allWallpapers -> "Default for all wallpapers"
                            setup.profile != null -> "This photo"
                            else -> "This wallpaper"
                        }, style = TextStyle(fontFamily = Flex.ui, fontSize = 12.sp, color = palette.onGlassMuted), maxLines = 1)
                    }
                    EditChip("Done", strong = true) {
                        e.finishDraft?.let { draft ->
                            val photo = setup.profile?.id
                            glassStore.saveStudio(photo.takeUnless { e.allWallpapers }, draft, photo.takeIf { e.allWallpapers })
                        }
                        controller.finishClockEdit(setup, save = true)
                    }
                }
                // Quick actions, always in reach: a new composition, keep this one, back to automatic, undo.
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    val canCompose = setup.profile != null && (setup.styleCount > 1 || setup.locked)
                    StudioAction(app.atmos.settings.SettingsIcons.Reset, "Regenerate", enabled = canCompose) { controller.regenerateClock() }
                    StudioAction(app.atmos.settings.SettingsIcons.Lock, if (e.lockDraft) "Locked" else "Lock", selected = e.lockDraft, enabled = setup.profile != null) {
                        e.lockDraft = !e.lockDraft; controller.haptics.tick()
                    }
                    StudioAction(app.atmos.settings.SettingsIcons.Sparkle, "Auto", selected = e.inheritFace && e.x == null && e.y == null && !e.manualScale && e.sceneAnchor == null) {
                        e.inheritFace = true; e.face = null; e.x = null; e.y = null; e.sceneAnchor = null; e.scale = 1f; e.manualScale = false
                        pickingAnchor = false; rawX = Float.NaN; snapped = -1; DepthReveal.trigger(); controller.haptics.tick()
                    }
                    StudioAction(app.atmos.settings.SettingsIcons.Undo, "Undo") { rawX = Float.NaN; snapped = -1; controller.editClock(setup) }
                }
                androidx.compose.animation.AnimatedVisibility(!collapsed) {
                Column {
                Spacer(Modifier.height(10.dp))
                StudioTabs(listOf("Style", "Place", "Depth", "Finish"), tab) { tab = it }
                Spacer(Modifier.height(8.dp))
                Column(Modifier.heightIn(max = panelMax).verticalScroll(rememberScrollState())) {
                when (tab) {
                    0 -> {
                        StudioStrip {
                            item { EditChip("Use default", selected = e.inheritFace) { e.inheritFace = true; e.face = null; DepthReveal.trigger() } }
                            item { EditChip("Auto · ${if (LocalSettings.current.clockGenerative && setup.scene != null) "composed" else setup.autoFace.label}", selected = !e.inheritFace && e.face == null) { e.inheritFace = false; e.face = null; DepthReveal.trigger() } }
                            items(ClockFace.entries) { face ->
                                EditChip(face.label, selected = !e.inheritFace && face == e.face, announceSelection = true) {
                                    e.inheritFace = false; e.face = face; DepthReveal.trigger()
                                }
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        StudioStrip {
                            items(ClockMode.entries) { mode -> EditChip("${mode.name} · global", selected = e.mode == mode) { e.mode = mode } }
                        }
                    }
                    1 -> {
                        val scale = if (e.manualScale) e.scale else setup.placement.rawScale
                        StudioSlider("Size", scale.coerceIn(0.25f, 1.8f), 0.25f..1.8f) { e.scale = it; e.manualScale = true }
                        var suggestions by remember(setup.profile?.id, setup.face, setup.mode) { mutableStateOf(emptyList<ClockAlternative>()) }
                        LaunchedEffect(setup.placement.alternatives) {
                            if (setup.placement.alternatives.isNotEmpty()) suggestions = setup.placement.alternatives
                        }
                        if (suggestions.isNotEmpty()) StudioStrip {
                            items(suggestions.size) { index ->
                                val alternate = suggestions[index]
                                EditChip("Try layout ${index + 2}", selected = e.x == alternate.x && e.y == alternate.y) {
                                    e.x = alternate.x; e.y = alternate.y
                                    if (!e.manualScale) { e.scale = alternate.size; e.manualScale = true }
                                    rawX = Float.NaN; snapped = -1
                                }
                            }
                        }
                        StudioStrip {
                            item { EditChip("Auto size", selected = !e.manualScale) { e.scale = 1f; e.manualScale = false } }
                            item { EditChip("Auto position", selected = e.x == null && e.y == null && e.sceneAnchor == null) { pickingAnchor = false; e.sceneAnchor = null; e.x = null; e.y = null; rawX = Float.NaN; snapped = -1 } }
                            if (setup.face.supportsSplit && (setup.profile?.subjectBox != null || setup.spatialReady || e.split != null)) {
                                item {
                                    EditChip(when (e.split) { null -> "Split: auto"; true -> "Split: on"; false -> "Split: off" }) {
                                        e.split = when (e.split) { null -> true; true -> false; false -> null }
                                        if (e.split == true) { e.sceneAnchor = null; pickingAnchor = false; e.x = null; e.y = null; rawX = Float.NaN; snapped = -1 }
                                        DepthReveal.trigger()
                                    }
                                }
                            }
                        }
                        if (setup.scene != null) {
                            StudioStrip {
                                    item { EditChip(if (pickingAnchor) "Cancel tap" else if (e.sceneAnchor != null) "Move scene anchor" else "Pick scene anchor", selected = pickingAnchor) { pickingAnchor = !pickingAnchor } }
                                    if (e.sceneAnchor != null) {
                                        item { EditChip("Unlock anchor") { e.sceneAnchor = null; pickingAnchor = false } }
                                        item { EditChip("Layer at point", selected = e.sceneAnchor?.overlap == true) {
                                            e.sceneAnchor = e.sceneAnchor?.let { it.copy(overlap = !it.overlap) }
                                        } }
                                    }
                            }
                        }
                        StudioHint(when {
                            pickingAnchor -> "Tap the wallpaper where the clock should sit."
                            e.sceneAnchor != null && !setup.spatialReady -> "Point locked. Cached Spatial depth isn't available for this photo."
                            e.sceneAnchor?.overlap == true && e.layer != ClockLayer.Auto -> "The selected clock layer takes priority. Select Auto to layer at the point."
                            e.sceneAnchor?.overlap == true -> setup.layerMessage ?: "Layering from the selected point."
                            e.sceneAnchor != null -> "Clock locked to this point. Drag to place it freely again."
                            else -> "Drag to move · pinch to resize"
                        })
                    }
                    2 -> if (setup.scene != null) {
                        val splitActive = setup.placement.split != null
                        val target = if (splitActive) layerTarget else 0
                        if (splitActive) StudioStrip {
                            listOf("Both", "Hours", "Minutes").forEachIndexed { i, label ->
                                item { EditChip(label, selected = target == i, announceSelection = true) { layerTarget = i } }
                            }
                        }
                        val choice = when (target) { 1 -> e.splitHoursLayer; 2 -> e.splitMinutesLayer; else -> e.layer } ?: ClockLayer.Auto
                        StudioStrip {
                            items(ClockLayer.entries, key = { it.name }) { candidate ->
                                val label = if (target != 0 && candidate == ClockLayer.Auto) "Follow both" else candidate.label
                                EditChip(label, selected = choice == candidate, announceSelection = true) {
                                    when (target) {
                                        1 -> { e.splitHoursLayer = candidate; e.partLayersChanged = true }
                                        2 -> { e.splitMinutesLayer = candidate; e.partLayersChanged = true }
                                        else -> { e.layer = candidate; e.layerChanged = true; e.depth = null }
                                    }
                                    controller.haptics.tick()
                                }
                            }
                        }
                        if (target == 0) setup.layerMessage?.let { StudioHint(it) }
                        if (target != 0 && choice.usesSpatial && !setup.spatialReady) {
                            StudioHint("This layer needs a Spatial depth map. This half stays in front until one is ready.")
                        }
                    } else {
                        StudioHint("Layers need a Paper wallpaper.")
                        StudioStrip {
                            item { EditChip("Set Paper wallpaper") { controller.chooseWallpaperMode(androidx.compose.ui.geometry.Rect(w * 0.2f, h * 0.55f, w * 0.8f, h * 0.6f)) } }
                        }
                    }
                    else -> {
                        val finish = e.finishDraft ?: setup.glassLook
                        when (setup.face) {
                            ClockFace.Glass -> {
                                StudioSlider("Reflection", finish.reflection) { e.finishDraft = finish.copy(reflection = it) }
                                StudioSlider("Bend", finish.refractionAmount) { e.finishDraft = finish.copy(refractionStrength = it, refractWallpaper = it > 0f) }
                                StudioSlider("Glass density", finish.density) { e.finishDraft = finish.copy(density = it) }
                                StudioStrip {
                                    item {
                                        EditChip("Auto contrast", selected = finish.autoContrast, announceSelection = true) {
                                            e.finishDraft = finish.copy(autoContrast = !finish.autoContrast)
                                        }
                                    }
                                }
                                if (!finish.autoContrast) {
                                    StudioSlider("Edge contrast", finish.contrast) { e.finishDraft = finish.copy(contrast = it) }
                                }
                                StudioSlider("Color bleed", finish.bleed) { e.finishDraft = finish.copy(bleed = it) }
                                StudioStrip {
                                    item { EditChip(if (detailedFinish) "Less" else "More finish controls", selected = detailedFinish) { detailedFinish = !detailedFinish } }
                                }
                                if (detailedFinish) {
                                    StudioSlider("Rim strength", finish.edgeStrength) { e.finishDraft = finish.copy(edgeStrength = it, litEdge = it > 0f) }
                                    StudioSlider("Photo frost", finish.fill) { e.finishDraft = finish.copy(fill = it) }
                                    StudioStrip {
                                        item { EditChip("Protect subject", selected = finish.respectSubject, announceSelection = true) { e.finishDraft = finish.copy(respectSubject = !finish.respectSubject) } }
                                        item { EditChip("Rim light", selected = finish.litEdge, announceSelection = true) { e.finishDraft = finish.copy(litEdge = !finish.litEdge) } }
                                    }
                                }
                                if (setup.scene == null) StudioHint("Other wallpapers show through the glass but only Paper photos can be bent or reflected.")
                            }
                            ClockFace.Water -> {
                                StudioStrip {
                                    listOf("Photo tint" to 0, "Ocean" to 0xFF327799.toInt(), "Lagoon" to 0xFF35877D.toInt(), "Ink" to 0xFF4D527E.toInt()).forEach { (name, tint) ->
                                        item { EditChip(name, selected = finish.waterTint == tint, announceSelection = true) { e.finishDraft = finish.copy(waterTint = tint) } }
                                    }
                                }
                                StudioSlider("Gloss and reflection", finish.waterGloss) { e.finishDraft = finish.copy(waterGloss = it) }
                                StudioSlider("Ripple motion", finish.waterMotion) { e.finishDraft = finish.copy(waterMotion = it) }
                                StudioSlider("Water depth", finish.waterDepth) { e.finishDraft = finish.copy(waterDepth = it) }
                                StudioSlider("Bend through water", finish.waterLens) { e.finishDraft = finish.copy(waterLens = it) }
                                StudioStrip {
                                    items(WaterlineMode.entries) { mode ->
                                        EditChip("Line: ${mode.name.lowercase()}", selected = finish.waterlineMode == mode, announceSelection = true) {
                                            e.finishDraft = finish.copy(waterlineMode = mode)
                                        }
                                    }
                                }
                                if (finish.waterlineMode == WaterlineMode.Manual) StudioSlider("Line height", finish.waterlinePosition, 0.04f..0.94f) {
                                    e.finishDraft = finish.copy(waterlinePosition = it)
                                }
                                StudioHint("Ripples settle after Home opens. Paper photos add reflected detail; reduced motion keeps the water still.")
                            }
                            else -> StudioHint("Choose Liquid Glass or Submerged for adjustable optical finishes.")
                        }
                    }
                }
                }
                Spacer(Modifier.height(10.dp))
                if (e.lockDraft || setup.lockShown) StudioHint(when {
                    setup.lockShown -> "Locked: this clock stays as it is on this photo." + (setup.style?.let { " ${it.label}." } ?: "")
                    setup.locked -> "Saving locks the clock as it looks now."
                    else -> "Done locks this clock to this photo."
                })
                if (setup.profile != null) {
                    // What Done applies to.
                    StudioTabs(listOf("This photo", "All wallpapers"), if (e.allWallpapers) 1 else 0) { e.allWallpapers = it == 1 }
                    if (e.allWallpapers) StudioHint("Face, layer and finish become defaults. Position and size stay with this photo.")
                }
                if (tab == 1) StudioStrip { item { EditChip("Reset position and size") { rawX = Float.NaN; snapped = -1; controller.resetClockEdit() } } }
                }
                }
                }
            }
            }
        }
    }
}

@Composable
private fun StudioStrip(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp), content = content)
}

/** A segmented control with a sliding glass indicator. */
@Composable
private fun StudioTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val p = LocalPalette.current
    val motion = app.atmos.core.motion.LocalMotionScale.current
    val at by animateFloatAsState(selected.toFloat(), if (motion <= 0f) androidx.compose.animation.core.snap() else androidx.compose.animation.core.spring(0.78f, 520f / motion.coerceAtLeast(0.3f)), label = "tab")
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(40.dp).clip(RoundedCornerShape(50)).background(p.glassTint)) {
        val w = maxWidth / labels.size
        Box(Modifier.offset(x = w * at).width(w).fillMaxHeight().padding(3.dp).clip(RoundedCornerShape(50)).background(p.accent.copy(alpha = 0.30f)))
        Row(Modifier.fillMaxSize()) {
            labels.forEachIndexed { i, label ->
                Box(Modifier.weight(1f).fillMaxHeight().pressable({ onSelect(i) }).semantics { this.selected = i == selected; this.role = androidx.compose.ui.semantics.Role.Tab },
                    contentAlignment = Alignment.Center) {
                    Text(label, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 13.sp, color = if (i == selected) p.onGlass else p.onGlassMuted), maxLines = 1)
                }
            }
        }
    }
}

/** An icon action with a short label (Regenerate, Lock, Auto, Undo). */
@Composable
private fun StudioAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, selected: Boolean = false, enabled: Boolean = true, onTap: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.width(72.dp).graphicsLayer { alpha = if (enabled) 1f else 0.38f }
        .then(if (enabled) Modifier.pressable(onTap) else Modifier)
        .semantics { contentDescription = label; this.selected = selected; this.role = androidx.compose.ui.semantics.Role.Button },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(50)).background(if (selected) p.accent.copy(alpha = 0.34f) else p.glassTint), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Image(icon, null, Modifier.size(20.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(p.onGlass))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 11.sp, color = if (selected) p.onGlass else p.onGlassMuted), maxLines = 1)
    }
}

@Composable
private fun StudioHint(text: String) {
    Text(text, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 12.sp, color = LocalPalette.current.onGlassMuted),
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 5.dp), maxLines = 2)
}

@Composable
private fun StudioSlider(title: String, value: Float, range: ClosedFloatingPointRange<Float> = 0f..1f, onChange: (Float) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.width(94.dp), style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 12.sp, color = p.onGlass))
        GlassSlider(value, range, Modifier.weight(1f).semantics { contentDescription = title }, onChange = onChange)
        Text("${(value * 100).roundToInt()}%", modifier = Modifier.width(39.dp).padding(start = 5.dp),
            style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 12.sp, color = p.onGlassMuted))
    }
}

@Composable
private fun EditChip(label: String, selected: Boolean = false, strong: Boolean = false, announceSelection: Boolean = false, onTap: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(when { strong -> p.accent.copy(alpha = 0.32f); selected -> p.accent.copy(alpha = 0.22f); else -> p.glassTint })
            .pressable(onTap)
            .then(if (announceSelection) Modifier.semantics { this.selected = selected } else Modifier)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        Text(label, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 13.sp, color = if (selected || strong) p.onGlass else p.onGlassMuted), maxLines = 1)
    }
}

