package app.atmos.ui

import app.atmos.wallpaper.DepthReveal
import app.atmos.ui.clock.ClockFace
import app.atmos.ui.home.ClockSetup
import app.atmos.ui.home.ClockEdit
import app.atmos.data.HomeGesture
import app.atmos.data.GestureAction
import app.atmos.AtmosAccessibilityService
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Rect as AndroidRect
import android.os.Build
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import app.atmos.SettingsActivity
import app.atmos.atmos
import app.atmos.core.haptics.Haptics
import app.atmos.core.motion.DrawerMotion
import app.atmos.core.motion.Fling
import app.atmos.core.motion.Springs
import app.atmos.data.AppEntry
import app.atmos.data.AtmosSettings
import app.atmos.data.afterShortcutLaunch
import app.atmos.data.ClockAnchor
import app.atmos.data.ClockMode
import app.atmos.data.AUTOMATIC_CLOCK_FACE
import app.atmos.data.ClockLayer
import app.atmos.data.ChipKind
import app.atmos.data.ContextSnapshot
import app.atmos.data.Mood
import app.atmos.data.Moods
import app.atmos.data.StatusChip
import app.atmos.data.GlanceAction
import app.atmos.data.GlanceActionKind
import app.atmos.data.GlanceState
import app.atmos.data.GlanceDismissals
import app.atmos.data.GlanceKind
import app.atmos.data.GlanceMemory
import app.atmos.ui.home.GlanceComposer
import app.atmos.wallpaper.SceneProfile
import app.atmos.station.CalendarSource
import app.atmos.station.Event
import app.atmos.data.DockModel
import app.atmos.data.MAX_PREDICTED_DOCK_APPS
import app.atmos.data.UsageAccess
import app.atmos.data.UsageModel
import app.atmos.data.PredictionMode
import app.atmos.ui.common.GlideMenuState
import app.atmos.ui.common.Glyphs
import app.atmos.ui.common.MenuItem
import app.atmos.ui.common.MenuRequest
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * State and actions for the launcher window. Compose reads its fields; gestures write them.
 * The drawer's position is one number, [drawerProgress] (0 closed, 1 open), driven directly by the finger
 * and settled with a finite, velocity-aware path.
 */
class LauncherController(private val activity: ComponentActivity) {
    val app = activity.atmos
    val repo = app.apps
    val usage = app.usage
    val settings = app.settings
    val status = app.status
    val menu = GlideMenuState()

    lateinit var view: View
    /** Set by LauncherRoot from rememberCoroutineScope(): it carries Compose's frame clock, which springs need. */
    lateinit var uiScope: CoroutineScope
    val haptics by lazy { Haptics(view) }

    var drawerProgress by mutableFloatStateOf(0f)
        private set
    var query by mutableStateOf("")

    // Only resuming after a real app launch requests the short launcher-side return motion.
    var appReturnEpoch by mutableIntStateOf(0)
        private set
    private var appLaunchPending = false

    var dock by mutableStateOf<List<AppEntry?>>(List(DOCK_SLOTS) { null })
        private set
    var nextUp by mutableStateOf<List<AppEntry>>(emptyList())
        private set

    /** Which sheet covers Home, if any. */
    var sheet by mutableStateOf(Sheet.None)
        private set
    /** Full-screen wallpaper preview while gliding through the wallpaper filmstrip. */
    var previewImage by mutableStateOf<ImageBitmap?>(null)
    /** True while the Paper Launcher live wallpaper is the system wallpaper: glass, depth and playlists depend on it. */
    var wallpaperActive by mutableStateOf(false)
        private set
    @androidx.annotation.VisibleForTesting
    fun setWallpaperActiveForPreview(v: Boolean) { wallpaperActive = v }

    /** The Station, the page to the right of Home: 0 = Home, 1 = Station. Driven by the finger like the drawer. */
    var stationProgress by mutableFloatStateOf(0f)
        private set
    val stationVisible: Boolean get() = stationProgress > 0.5f
    var widthPx = 1080f
    /** Upcoming calendar events, refreshed when Home or the Station comes into view. */
    var events by mutableStateOf<List<Event>>(emptyList())
        private set
    /** Set by the activity. */
    var requestPermission: (String) -> Unit = {}
    var requestHealth: () -> Unit = {}
    var bindWidget: (Int, android.appwidget.AppWidgetProviderInfo) -> Unit = { _, _ -> }
    var pickerStack: String? = null
    private var stationJob: Job? = null

    /** Set by the activity: system pickers for wallpaper folders and photos. */
    var pickFolder: () -> Unit = {}
    var pickImages: () -> Unit = {}
    var pickPhoneContact: () -> Unit = {}
    /** Pixels of finger travel that take the drawer from closed to open. Set from layout. */
    var travelPx = 1600f
    /** The drawer rises from the bottom edge and follows the finger 1:1 over most of the screen. */
    val drawerTravelPx: Float get() = (travelPx / 0.62f * 0.86f).coerceAtLeast(1f)
    /** How far the drawer has sprung past open (0..~0.05): opening ends with a soft liquid settle. */
    var drawerStretch by mutableFloatStateOf(0f)
    /** Drawer speed (progress per second, + = opening), smoothed; it eases to 0 once motion stops. */
    var drawerVelocity by mutableFloatStateOf(0f)
        private set
    private var lastProgressAt = 0L
    private var velocityDecay: kotlinx.coroutines.Job? = null
        private set

    private val dockModel = DockModel(DOCK_SLOTS)
    private var settleJob: Job? = null
    private var downDrag = 0f
    private var shadeOpened = false
    private var crossedHalf = false

    init {
        // This field is no longer surfaced or recorded. Remove the obsolete query history on upgrade.
        activity.getSharedPreferences("atmos_search", android.content.Context.MODE_PRIVATE).let { old ->
            if (old.contains("recent")) old.edit().remove("recent").apply()
        }
        menu.onTick = { haptics.tick() }
        menu.onCommit = { haptics.confirm() }
    }

    // ---- Drawer physics -------------------------------------------------------------------------

    private var dragFromRight = false
    private var dragOnDrawer = false

    fun onDragStart(x: Float = 0f, fromDrawer: Boolean = drawerProgress > 0f) {
        collapseGlance()
        settleJob?.cancel()
        drawerStretch = 0f
        downDrag = 0f; shadeOpened = false; crossedHalf = drawerProgress >= 0.5f
        dragFromRight = widthPx > 0f && x > widthPx / 2f
        dragOnDrawer = fromDrawer
    }

    private val dp = activity.resources.displayMetrics.density

    /** [deltaPx]: positive = finger moving down. */
    fun onDrag(deltaPx: Float) {
        if (!dragOnDrawer && drawerProgress == 0f && (deltaPx > 0f || downDrag > 0f)) {
            // Swiping down on Home: a deliberate pull (about 2 cm) opens the shade while the finger is
            // still down; a shorter pull only counts if it ends in a real flick (see [settle]). A small
            // wobble at the start of another gesture no longer drops the shade.
            downDrag = (downDrag + deltaPx).coerceAtLeast(0f)
            if (!shadeOpened && downDrag > 120f * dp) swipeDown()
            return
        }
        if (deltaPx < 0f) dragOnDrawer = true
        setProgress(drawerProgress - deltaPx / drawerTravelPx, finishClosing = false)
    }

    /** [velocityY]: px/s, positive = down. Choose the end from a short projection of the actual release velocity. */
    fun settle(velocityY: Float) {
        if (shadeOpened) return
        if (drawerProgress == 0f && downDrag > 0f) {
            if (downDrag > 44f * dp && velocityY > 1100f * dp / 2.75f) swipeDown()
            return
        }
        val velocity = (-velocityY / drawerTravelPx).takeIf(Float::isFinite) ?: 0f
        animateTo(DrawerMotion.target(drawerProgress, velocity), velocity, fromGesture = true)
    }

    private fun swipeDown() {
        shadeOpened = true
        runGesture(if (dragFromRight) HomeGesture.SwipeDownRight else HomeGesture.SwipeDownLeft)
    }

    fun open() = animateTo(1f, 0f)
    fun close(animated: Boolean = true) {
        if (animated) animateTo(0f, 0f) else { settleJob?.cancel(); setProgress(0f) }
    }

    private fun animateTo(target: Float, velocity: Float, fromGesture: Boolean = false) {
        settleJob?.cancel()
        val start = drawerProgress + drawerStretch
        val s = settings.settings.value
        val scale = s.motionScale
        if (scale <= 0f || kotlin.math.abs(target - start) < 0.001f && kotlin.math.abs(velocity) < 0.01f) {
            drawerStretch = 0f; setProgress(target); return
        }
        // A real spring carrying the finger's release speed: opening may spring a touch past open
        // and settle like liquid; closing is quick and calm.
        val spec = if (target >= 1f) androidx.compose.animation.core.spring(if (s.drawerBounce) 0.74f else 0.92f, 420f * scale, 0.0005f)
            else androidx.compose.animation.core.spring(0.95f, 560f * scale, 0.0005f)
        settleJob = uiScope.launch {
            animate(start, target, velocity.coerceIn(-14f, 14f), spec) { v, _ ->
                drawerStretch = (v - 1f).coerceIn(0f, 0.06f)
                setProgress(v, finishClosing = false)
            }
            drawerStretch = 0f
            setProgress(target)
        }
    }

    private fun trackVelocity(v: Float) {
        val now = android.os.SystemClock.uptimeMillis()
        val dt = now - lastProgressAt
        lastProgressAt = now
        if (dt in 1..120) {
            val inst = ((v - drawerProgress) * 1000f / dt).coerceIn(-12f, 12f)
            drawerVelocity += (inst - drawerVelocity) * 0.35f
        }
        // When the drawer stops (finger resting, or settled), its shape relaxes back with a soft wobble.
        velocityDecay?.cancel()
        if (!::uiScope.isInitialized) { drawerVelocity = 0f; return }
        velocityDecay = uiScope.launch {
            kotlinx.coroutines.delay(70)
            androidx.compose.animation.core.animate(drawerVelocity, 0f, 0f, androidx.compose.animation.core.spring(0.45f, 300f)) { x, _ -> drawerVelocity = x }
        }
    }

    private fun setProgress(p: Float, finishClosing: Boolean = true) {
        val v = p.coerceIn(0f, 1f)
        val returnedHome = v == 0f && finishClosing
        if (v > 0f) predictionRefreshPending = true
        if (v >= 0.5f && !crossedHalf) { crossedHalf = true; haptics.threshold() }
        if (v < 0.5f) crossedHalf = false
        trackVelocity(v)
        drawerProgress = v
        if (returnedHome && query.isNotEmpty()) query = ""
        applySystemBlur(v)
        if (returnedHome && predictionRefreshPending) refreshSuggestions()
    }

    private var lastBlurStep = -1
    private fun applySystemBlur(p: Float) {
        if (Build.VERSION.SDK_INT < 31 || !settings.settings.value.systemBlur) return
        val wm = activity.getSystemService(WindowManager::class.java)
        if (!wm.isCrossWindowBlurEnabled) return
        // Quantised so the compositor is asked for a new radius at most 6 times per open.
        val step = (p * 6).toInt()
        if (step == lastBlurStep) return
        lastBlurStep = step
        activity.window.setBackgroundBlurRadius(step * 10)
    }

    // ---- Station physics (horizontal) ----------------------------------------------------------

    fun onHDragStart() { stationJob?.cancel(); collapseGlance() }

    /** [dx]: positive = finger moving right. */
    fun onHDrag(dx: Float) {
        stationProgress = (stationProgress - dx / widthPx).coerceIn(0f, 1f)
    }

    fun settleH(vx: Float) {
        val projected = Fling.project(stationProgress * widthPx, -vx) / widthPx
        animateStation(if (projected > 0.5f) 1f else 0f, -vx / widthPx)
    }

    fun openStation() = animateStation(1f, 0f)
    fun closeStation() = animateStation(0f, 0f)

    private fun animateStation(target: Float, velocity: Float) {
        stationJob?.cancel()
        stationJob = uiScope.launch {
            animate(stationProgress, target, velocity, Springs.Fluid.spec(settings.settings.value.motionScale, 0.001f)) { v, _ -> stationProgress = v.coerceIn(0f, 1f) }
            stationProgress = target
            if (target == 1f) haptics.threshold()
            else if (predictionRefreshPending) refreshSuggestions()
        }
    }

    fun refreshEvents() {
        uiScope.launch { events = CalendarSource.upcoming(activity); refreshContext() }
    }

    fun startIntent(i: Intent) {
        runCatching { activity.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun expandShade() = expandNotificationShade()

    fun launchUi(block: suspend () -> Unit) { uiScope.launch { block() } }

    fun openWidgetPicker(stack: String? = null) { pickerStack = stack; openSheet(Sheet.Widgets) }

    /** Allocates, binds (asking you once if needed) and configures a widget, then adds it to the Station. */
    fun addWidget(info: android.appwidget.AppWidgetProviderInfo) {
        val w = app.widgets
        val id = w.allocate()
        closeSheet()
        if (w.bindIfAllowed(id, info)) bindWidget(id, info) else bindWidget(-id - 1, info)
    }

    // ---- Apps ----------------------------------------------------------------------------------

    /** What is true right now (features for prediction, and the situation chip). */
    var snapshot by mutableStateOf(ContextSnapshot(emptySet(), null, null))
        private set
    /** Battery saver or battery at 20% or less: Atmos turns off tilt and glow. */
    var lowPower by mutableStateOf(false)
        private set
    private var lastDockLaunch = 0L

    /** A launch held back by the mindful pause. */
    data class Pause(val entry: AppEntry, val bounds: Rect?, val fromDock: Boolean, val fromPrediction: Boolean, val opensToday: Int,
        val comparison: UsageModel.PredictionExposure? = null)
    var pause by mutableStateOf<Pause?>(null)
        private set
    private val opensToday = HashMap<String, Int>()
    private var opensDay = 0L

    fun launch(entry: AppEntry, bounds: Rect?, fromDock: Boolean = false, skipPause: Boolean = false, fromPrediction: Boolean = false,
        visiblePredictions: List<String> = emptyList(), heldExposure: UsageModel.PredictionExposure? = null) {
        val preferences = settings.settings.value
        val exposed = when {
            fromDock && drawerProgress == 0f && stationProgress == 0f && sheet == Sheet.None && clockEdit == null ->
                dock.mapNotNull { it?.key }
            fromPrediction && drawerProgress >= 0.98f && query.isBlank() && preferences.drawerShowNextUp ->
                visiblePredictions.filter { key -> nextUp.any { it.key == key } }
            else -> emptyList()
        }.filter { it !in preferences.neverSuggest && it !in preferences.hiddenApps && it !in preferences.pinnedDock.values }
        val exposure = if (skipPause) heldExposure.takeIf { preferences.predictionMode != PredictionMode.Standard }
        else if (entry.key in exposed) usage.exposePrediction(if (fromDock) "dock" else "drawer", exposed, preferences.predictionMode,
            snapshot.features, System.currentTimeMillis())
        else null
        val day = System.currentTimeMillis() / 86_400_000L
        if (day != opensDay) { opensDay = day; opensToday.clear() }
        if (!skipPause && entry.key in settings.settings.value.pauseApps) {
            haptics.tick()
            pause = Pause(entry, bounds, fromDock, fromPrediction, opensToday[entry.key] ?: 0, exposure)
            return
        }
        val animateApp = settings.settings.value.let { it.animateAppTransitions && it.motionScale > 0f }
        if (!repo.launch(entry, view, bounds?.toAndroid()?.takeIf { animateApp }, revealFromDrawer = drawerProgress >= 0.99f && !fromDock)) {
            usage.clearPredictionExposure()
            return
        }
        appLaunchPending = animateApp
        opensToday[entry.key] = (opensToday[entry.key] ?: 0) + 1
        haptics.confirm()
        usage.recordLaunch(entry.key, features = snapshot.features,
            acceptedPrediction = entry.key in exposed || (skipPause && (fromDock || fromPrediction)), exposure = exposure)
        if (fromDock) {
            lastDockLaunch = System.currentTimeMillis()
            settings.update { it.copy(mistapScore = (it.mistapScore - 0.15f).coerceAtLeast(0f)) }
        }
    }

    fun resolvePause(open: Boolean) {
        val p = pause ?: return
        pause = null
        if (open) launch(p.entry, p.bounds, p.fromDock, skipPause = true, fromPrediction = p.fromPrediction, heldExposure = p.comparison)
        else { usage.clearPredictionExposure(); haptics.tick() }
    }

    /** Apps with a fresh notification get a boost, weighted by how often you act on that app's notifications. */
    private fun freshBoost(apps: List<AppEntry>): Map<String, Float> {
        val now = System.currentTimeMillis()
        val hub = app.notifications
        if (!hub.connected.value) return emptyMap()
        return hub.fresh.value.mapNotNull { (pkg, t) ->
            val key = apps.firstOrNull { it.packageName == pkg && !it.isWork }?.key ?: return@mapNotNull null
            key to (hub.predictionEngagementFor(pkg) * (1f - (now - t) / 600_000f)).coerceIn(0f, 1f)
        }.toMap()
    }

    fun whyText(entry: AppEntry): String = usage.explain(entry.key, { k -> repo.apps.value.firstOrNull { it.key == k }?.label ?: "that app" })

    fun refreshContext() {
        snapshot = app.contextEngine.snapshot(events)
        contextLabel = snapshot.label
        app.wallpapers.onContext(snapshot.label, settings.settings.value.mood)
        refreshSuggestions()
    }

    private fun showContextMenu() {
        val engine = app.contextEngine
        val items = engine.situations.map { s -> MenuItem(if (s == snapshot.label) "$s  \u2713" else s, Glyphs.Sparkle) { engine.correct(events, s); refreshContext(); refreshSuggestions(force = true) } } +
            MenuItem("Nothing special", Glyphs.Close) { engine.correct(events, null); refreshContext() }
        haptics.longPress()
        menu.open(MenuRequest(Rect(300f, 700f, 700f, 760f), snapshot.why?.let { "Guessed from: $it" } ?: "What are you doing?", items))
    }

    fun moodMenu(anchor: Rect) {
        val s = settings.settings.value
        val all = Moods.builtIn + s.customMoods
        menu.open(MenuRequest(anchor, "Mood", all.map { m ->
            MenuItem(if (m.name == s.mood) "${m.name}  \u2713" else m.name, Glyphs.Sparkle) { applyMood(m) }
        } + MenuItem("Save current look as a mood", Glyphs.Plus) {
            settings.update { it.copy(customMoods = it.customMoods.filter { m -> m.name != "Mine" } + Moods.fromCurrent("Mine", it), mood = "Mine") }
        }))
    }

    fun applyMood(m: Mood) {
        settings.update { Moods.apply(it, m) }
        app.wallpapers.onContext(snapshot.label, m.name)
        refreshSuggestions(force = true)
    }

    /** Night mood from 22:00 to 06:00 when enabled, and back to what you had. */
    private fun autoNight() {
        val s = settings.settings.value
        if (!s.autoNightMood) return
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val night = h >= 22 || h < 6
        if (night && s.mood != "Night") {
            val m = Moods.find("Night", s.customMoods) ?: return
            settings.update { Moods.apply(it, m).copy(moodBeforeNight = s.mood.ifEmpty { "Calm" }) }
        } else if (!night && s.mood == "Night" && s.moodBeforeNight.isNotEmpty()) {
            Moods.find(s.moodBeforeNight, s.customMoods)?.let { m -> settings.update { Moods.apply(it, m).copy(moodBeforeNight = "") } }
        }
    }

    /**
     * An app's long-press menu. First level: what this app can do right now (its shortcuts, its newest
     * notifications, playback if it's the media app) and a round-button row for app info, sharing and
     * uninstalling. Launcher options (dock, Focus, pause, suggestions, hiding) live one level down.
     */
    fun appMenu(entry: AppEntry, anchor: Rect) {
        haptics.longPress()
        val items = mutableListOf<MenuItem>()
        val media = app.notifications.media()
        if (media != null && media.packageName == entry.packageName) {
            val playing = media.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING
            val title = media.metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)
            items += MenuItem(if (playing) "Pause" else "Play", if (playing) Glyphs.Pause else Glyphs.Play, subtitle = title) {
                if (playing) media.transportControls.pause() else media.transportControls.play()
            }
            items += MenuItem("Next track", Glyphs.SkipNext) { media.transportControls.skipToNext() }
        }
        app.notifications.latestFor(entry.packageName).forEach { (key, title, text) ->
            items += MenuItem(title.ifEmpty { entry.label }, Glyphs.Bell, subtitle = text.ifEmpty { null }) { app.notifications.open(key, entry.packageName) }
        }
        repo.shortcuts(entry).take(4).forEach { sc ->
            items += MenuItem(sc.shortLabel?.toString() ?: "Shortcut", Glyphs.Shortcut) { startShortcut(entry, sc, anchor) }
        }
        items += MenuItem("Paper options", Glyphs.Sparkle, children = { launcherOptions(entry) })
        val quick = buildList {
            add(MenuItem("App info", Glyphs.Info) { repo.openAppInfo(entry, anchor.toAndroid()) })
            add(MenuItem("Share", Glyphs.Share) {
                startIntent(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "https://play.google.com/store/apps/details?id=${entry.packageName}"), entry.label))
            })
            if (!entry.isWork) add(MenuItem("Uninstall", Glyphs.Trash, destructive = true) { repo.uninstall(entry) })
        }
        val suggested = dock.any { it?.key == entry.key } || nextUp.any { it.key == entry.key }
        menu.open(MenuRequest(anchor, entry.label, items, subtitle = if (suggested) whyText(entry) else null, quick = quick))
    }

    private fun launcherOptions(entry: AppEntry): List<MenuItem> {
        val s = settings.settings.value
        val items = mutableListOf<MenuItem>()
        if (entry.key in s.focusApps) items += MenuItem("Allow during Focus", Glyphs.Sparkle) { settings.update { it.copy(focusApps = it.focusApps - entry.key) } }
        else items += MenuItem("Hide during Focus", Glyphs.Sparkle) { settings.update { it.copy(focusApps = it.focusApps + entry.key) }; refreshSuggestions(force = true) }
        if (entry.key in s.pauseApps) items += MenuItem("Stop pausing before opening", Glyphs.Pause) { settings.update { it.copy(pauseApps = it.pauseApps - entry.key) } }
        else items += MenuItem("Pause before opening", Glyphs.Pause, subtitle = "A breath before it opens") { settings.update { it.copy(pauseApps = it.pauseApps + entry.key) } }
        if (entry.key !in s.neverSuggest) items += MenuItem("Never suggest", Glyphs.Hide) {
            settings.update { it.copy(neverSuggest = it.neverSuggest + entry.key) }; refreshSuggestions(force = true)
        }
        items += MenuItem("Hide from drawer", Glyphs.Hide) { settings.update { it.copy(hiddenApps = it.hiddenApps + entry.key) }; refreshSuggestions(force = true) }
        return items
    }

    /** The clock being edited on Home, or null. */
    var clockEdit by mutableStateOf<ClockEdit?>(null)
        private set

    fun editClock(setup: ClockSetup) {
        haptics.longPress()
        val t = app.clockTweaks.tweakFor(setup.profile)
        clockEdit = ClockEdit(
            face = ClockFace.parse(t.face),
            mode = settings.settings.value.clockMode, y = t.y, x = t.xBias, scale = t.scale, depth = t.depth, split = t.split,
            layer = t.layer ?: ClockLayer.Auto,
        ).also {
            it.inheritFace = t.face == null
            it.sceneAnchor = t.sceneAnchor
            it.manualScale = t.manualScale || kotlin.math.abs(t.scale - 1f) > 0.01f
            it.splitHoursLayer = t.splitHoursLayer
            it.splitMinutesLayer = t.splitMinutesLayer
            it.styleIndex = if (setup.styleCount > 0) setup.styleIndex else t.styleVariant
            it.useLock = setup.locked
            it.lockDraft = setup.locked
            it.markPose()
        }
    }

    /** A lock chosen in Clock Studio, captured once the finished clock has been planned (wallpaper id). */
    var clockLockPending by mutableStateOf<String?>(null)

    /**
     * The next distinct, still-good composed clock for this wallpaper (wrapping round to the first).
     * In Clock Studio it previews; on Home it applies at once. A locked clock stays as it is.
     */
    fun regenerateClock() {
        clockEdit?.let { e ->
            e.useLock = false
            e.styleIndex++
            haptics.tick()
            return
        }
        if (!wallpaperActive) return
        val profile = app.wallpapers.scene.value?.profile ?: return
        if (app.clockTweaks.isLocked(profile.id)) return
        app.clockTweaks.apply(profile) { it.copy(styleVariant = (it.styleVariant + 1) % 1_000_001) }
    }

    fun resetClockEdit() {
        haptics.tick()
        clockEdit?.let { e ->
            e.face = null; e.y = null; e.x = null; e.scale = 1f; e.manualScale = false; e.sceneAnchor = null; e.depth = null; e.split = null
            e.styleIndex = 0
            e.inheritFace = true; e.resetRequested = true; e.allWallpapers = false
            e.layer = app.clockTweaks.globalLayer(); e.layerChanged = false
            e.splitHoursLayer = null; e.splitMinutesLayer = null; e.partLayersChanged = false
        }
        DepthReveal.trigger()
    }

    fun cancelClockEdit() { clockEdit = null; haptics.tick() }

    fun finishClockEdit(setup: ClockSetup, save: Boolean) {
        val e = clockEdit ?: return
        clockEdit = null
        if (!save) return
        haptics.confirm()
        val face = if (e.inheritFace) null else e.face?.name ?: AUTOMATIC_CLOCK_FACE
        settings.update { it.copy(clockMode = e.mode, clockFace = if (e.allWallpapers && face != null) face else it.clockFace) }
        if (e.resetRequested) app.clockTweaks.reset(setup.profile)
        setup.profile?.let { profile ->
            when {
                !e.lockDraft -> app.clockTweaks.setLock(profile, null)
                e.useLock && !e.poseChanged -> Unit // The locked clock was kept as it is.
                else -> { app.clockTweaks.setLock(profile, null); clockLockPending = profile.id }
            }
        }
        val ownLayer = app.clockTweaks.ownLayer(setup.profile)
        if (e.allWallpapers && e.layerChanged) app.clockTweaks.setGlobalLayer(e.layer)
        if (e.allWallpapers && e.partLayersChanged) app.clockTweaks.setGlobalSplitLayers(e.splitHoursLayer, e.splitMinutesLayer)
        app.clockTweaks.apply(setup.profile) {
            it.copy(
                y = e.y, x = e.x, centered = null, scale = e.scale, manualScale = e.manualScale, sceneAnchor = e.sceneAnchor,
                styleVariant = e.styleIndex.coerceIn(0, 1_000_000),
                depth = if (e.allWallpapers || e.layerChanged) null else e.depth,
                split = e.split, face = if (e.allWallpapers) null else face,
                layer = if (e.layerChanged) e.layer.takeUnless { e.allWallpapers } else ownLayer,
                splitHoursLayer = if (e.partLayersChanged) e.splitHoursLayer.takeUnless { e.allWallpapers } else it.splitHoursLayer,
                splitMinutesLayer = if (e.partLayersChanged) e.splitMinutesLayer.takeUnless { e.allWallpapers } else it.splitMinutesLayer,
            )
        }
        DepthReveal.trigger()
    }

    /** A tap on a Home chip: each opens the most useful place for it. */
    fun onChip(chip: StatusChip) {
        haptics.confirm()
        when (chip.kind) {
            ChipKind.Needs, ChipKind.Live, ChipKind.Event -> openStation()
            ChipKind.Media -> app.notifications.media()?.let { c ->
                val playing = c.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING
                if (playing) c.transportControls.pause() else c.transportControls.play()
            }
            ChipKind.Code -> chip.value?.let { v ->
                activity.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("code", v))
            }
            ChipKind.Alarm -> status.openAlarm()
            ChipKind.Context -> contextMenu()
            else -> status.intentFor(chip.kind)?.let { startIntent(it) }
        }
    }

    // ---- The glance surface (0.18) ----------------------------------------------------------------

    /** The id of the glance item opened in place, or null. A new item on the line starts closed. */
    var glanceExpanded by mutableStateOf<String?>(null)
        private set
    /** Items the user closed: an urgent item opens by itself only once. */
    private val glanceAutoOpened = HashSet<String>()
    /** The notification key whose inline reply box is open. */
    var glanceReplying by mutableStateOf<String?>(null)
        private set

    fun toggleGlance(g: GlanceState) {
        val id = g.id ?: return
        if (glanceExpanded == id) { collapseGlance(); haptics.tick(); return }
        if (g.detail == null) { g.surface?.let { app.glanceMemory.tapped(it, g.detail?.actions?.firstOrNull()?.pkg) }; onGlanceLine(g.lineKind); return }
        glanceExpanded = id
        glanceAutoOpened += id
        g.surface?.let { app.glanceMemory.tapped(it, g.detail.actions.firstOrNull()?.pkg) }
        haptics.tick()
    }

    /** Urgent and actionable: opens by itself the first time it reaches the line. */
    fun autoExpand(g: GlanceState) {
        val id = g.id ?: return
        if (!g.prominent || id in glanceAutoOpened || drawerProgress > 0f || stationProgress > 0f) return
        glanceAutoOpened += id
        if (glanceAutoOpened.size > 64) glanceAutoOpened.remove(glanceAutoOpened.first())
        glanceExpanded = id
    }

    fun collapseGlance() { glanceExpanded = null; glanceReplying = null }

    fun runGlanceAction(g: GlanceState, a: GlanceAction) {
        haptics.confirm()
        g.surface?.let { app.glanceMemory.tapped(it, a.pkg) }
        val hub = app.notifications
        val event = a.ref?.toLongOrNull()?.let { id -> events.firstOrNull { it.id == id } }
        fun media(block: (android.media.session.MediaController) -> Unit) { hub.media()?.let(block) }
        when (a.kind) {
            GlanceActionKind.OpenEvent -> event?.let { startIntent(CalendarSource.openIntent(it)) }
            GlanceActionKind.JoinCall -> event?.let { CalendarSource.joinIntent(it)?.let(::startIntent) }
            GlanceActionKind.Directions -> event?.let { CalendarSource.directionsIntent(it)?.let(::startIntent) }
            GlanceActionKind.PlayPause -> media { c ->
                if (c.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
            }
            GlanceActionKind.NextTrack -> media { it.transportControls.skipToNext() }
            GlanceActionKind.OutputPicker -> openOutputPicker(a.pkg ?: hub.media.value?.pkg)
            GlanceActionKind.OpenLive -> hub.live.value.firstOrNull { it.key == a.ref }?.let { hub.openLive(it) } ?: a.pkg?.let { hub.open(a.ref.orEmpty(), it) }
            GlanceActionKind.NotifAction, GlanceActionKind.MarkRead, GlanceActionKind.CallBack ->
                if (a.ref == null || !hub.runAction(a.ref, a.index)) a.pkg?.let { hub.open(a.ref.orEmpty(), it) }
            GlanceActionKind.Reply -> { glanceReplying = a.ref; return }
            GlanceActionKind.OpenNotification -> a.pkg?.let { hub.open(a.ref.orEmpty(), it) }
            GlanceActionKind.Notifications -> expandNotificationShade()
            GlanceActionKind.OpenStation -> openStation()
            GlanceActionKind.OpenTimers -> runCatching { activity.startActivity(Intent(android.provider.AlarmClock.ACTION_SHOW_TIMERS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { openClockApp() }
            GlanceActionKind.OpenAlarms -> if (status.let { runCatching { activity.getSystemService(android.app.AlarmManager::class.java).nextAlarmClock?.showIntent != null }.getOrDefault(false) }) status.openAlarm() else openClockApp()
            GlanceActionKind.CopyCode -> a.ref?.let { v ->
                activity.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("code", v))
            }
            GlanceActionKind.BatterySaver -> startIntent(Intent(android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS))
            GlanceActionKind.BatteryUsage -> startIntent(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
            GlanceActionKind.ChangeSituation -> contextMenu()
            GlanceActionKind.RunShortcut -> predictedActions.firstOrNull { it.suggestion.id == a.ref }?.let { runPredictedAction(it, null) }
        }
        // Media controls keep the card open; everything else has done its job.
        if (a.kind != GlanceActionKind.PlayPause && a.kind != GlanceActionKind.NextTrack && a.kind != GlanceActionKind.CopyCode) collapseGlance()
    }

    /** Sends an inline reply through the notification's own reply box. */
    fun sendGlanceReply(a: GlanceAction, text: String) {
        val key = a.ref ?: return
        if (text.isBlank()) return
        if (app.notifications.reply(key, a.index, text.trim())) haptics.confirm() else app.notifications.open(key, a.pkg.orEmpty())
        collapseGlance()
    }

    // ---- Glance gestures (0.18.1) ---------------------------------------------------------------

    /**
     * What was just swiped off Home, offered back in place for a few seconds. [place] is [UNDO_LINE] or
     * [UNDO_CHIPS] (then [index] is where the chip was). [clearKey] is a notification to clear once the
     * undo has lapsed: clearing waits, so Undo can still bring everything back.
     */
    data class GlanceUndo(
        val id: String, val place: Int, val label: String, val index: Int,
        val kind: GlanceKind?, val pkg: String?, val weight: Float, val clearKey: String?, val serial: Int,
    )

    var glanceUndo by mutableStateOf<GlanceUndo?>(null)
        private set
    /** Bumped whenever something is swiped away or brought back, so the glance is ranked again. */
    var glanceDismissVersion by mutableIntStateOf(0)
        private set
    private var undoSerial = 0

    /** Swipe right ([snooze] false): gone until it changes. Swipe left: back in an hour (events: 10 min before). */
    fun dismissGlance(g: GlanceState, snooze: Boolean) {
        val id = g.id ?: return
        val now = System.currentTimeMillis()
        commitGlanceUndo()
        val dismissals = app.glanceDismissals
        val sig = g.signature ?: id
        if (snooze) dismissals.snooze(id, sig, now, GlanceDismissals.snoozeUntil(now, g.startsAt)) else dismissals.dismiss(id, sig, now)
        val weight = if (snooze) GlanceMemory.SNOOZE_WEIGHT else GlanceMemory.DISMISS_WEIGHT
        g.surface?.let { app.glanceMemory.dismissed(it, g.pkg, now, weight) }
        val clear = g.notificationKey?.takeIf { !snooze && settings.settings.value.glanceSwipeClearsNotification }
        if (glanceExpanded == id) collapseGlance()
        glanceUndo = GlanceUndo(id, UNDO_LINE, if (snooze) "Snoozed" else "Dismissed", 0, g.surface, g.pkg, weight, clear, ++undoSerial)
        glanceDismissVersion++
    }

    /** A status chip swiped away: right until it changes (or a day), left for an hour. */
    fun dismissChip(chip: StatusChip, index: Int, snooze: Boolean) {
        val now = System.currentTimeMillis()
        commitGlanceUndo()
        val id = GlanceComposer.chipId(chip)
        val sig = GlanceComposer.chipSignature(chip)
        if (snooze) app.glanceDismissals.snooze(id, sig, now, GlanceDismissals.snoozeUntil(now)) else app.glanceDismissals.dismiss(id, sig, now)
        glanceUndo = GlanceUndo(id, UNDO_CHIPS, if (snooze) "Snoozed" else "Hidden", index, null, null, 0f, null, ++undoSerial)
        glanceDismissVersion++
    }

    /** A suggested action swiped away: right is "don't suggest now" (the rest of the day), left is an hour. */
    fun dismissAction(a: PredictedAction, index: Int, snooze: Boolean) {
        val now = System.currentTimeMillis()
        commitGlanceUndo()
        val id = actionDismissId(a)
        if (snooze) app.glanceDismissals.snooze(id, id, now, GlanceDismissals.snoozeUntil(now))
        else app.glanceDismissals.dismiss(id, id, now, ttl = 12 * GlanceDismissals.HOUR)
        glanceUndo = GlanceUndo(id, UNDO_CHIPS, if (snooze) "Snoozed" else "Not now", index, null, null, 0f, null, ++undoSerial)
        glanceDismissVersion++
    }

    /** Suggested actions that were not swiped away. */
    fun visibleActions(list: List<PredictedAction>, now: Long = System.currentTimeMillis()): List<PredictedAction> =
        list.filterNot { app.glanceDismissals.isHidden(actionDismissId(it), actionDismissId(it), now) }

    private fun actionDismissId(a: PredictedAction) = "action:${a.suggestion.id}"

    /** Brings back what was just swiped away, and takes back what the glance learned from it. */
    fun undoGlance() {
        val u = glanceUndo ?: return
        glanceUndo = null
        app.glanceDismissals.restore(u.id)
        u.kind?.let { app.glanceMemory.undoDismissed(it, u.pkg, u.weight) }
        glanceDismissVersion++
        haptics.tick()
    }

    /** The undo offer [serial] ran out: it goes, and a waiting notification clear goes through. */
    fun expireGlanceUndo(serial: Int) { if (glanceUndo?.serial == serial) commitGlanceUndo() }

    private fun commitGlanceUndo() {
        val u = glanceUndo ?: return
        glanceUndo = null
        u.clearKey?.let { app.notifications.clear(it) }
    }

    /** Android's own media output switcher (where the sound plays). */
    private fun openOutputPicker(pkg: String?) {
        val shown = Build.VERSION.SDK_INT >= 34 && runCatching {
            android.media.MediaRouter2.getInstance(activity).showSystemOutputSwitcher()
        }.getOrDefault(false)
        if (shown) return
        val panel = Intent("com.android.settings.panel.action.MEDIA_OUTPUT").apply { pkg?.let { putExtra("com.android.settings.panel.extra.PACKAGE_NAME", it) } }
        runCatching { activity.startActivity(panel.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { startIntent(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) }
    }

    // ---- Predicted actions (0.18) -------------------------------------------------------------

    /** App shortcuts you usually start around now; empty unless Atmos is fairly sure. */
    var predictedActions by mutableStateOf<List<PredictedAction>>(emptyList())
        private set
    private var actionsJob: Job? = null

    private fun AtmosSettings.shortcutExclusions() =
        hiddenApps + neverSuggest + if (mood == "Focus") focusApps else emptySet()

    /** Re-reads the learned actions for this moment; called with the app predictions (on events, never polled). */
    fun refreshActions() {
        val s = settings.settings.value
        actionsJob?.cancel()
        if (!s.actionSuggestions) { predictedActions = emptyList(); return }
        val excluded = s.shortcutExclusions()
        predictedActions = predictedActions.filterNot { it.app.key in excluded }
        val now = System.currentTimeMillis()
        val suggestions = app.actions.predict(snapshot.features, now, priorApp = usage.recentLaunchKey(now), excludedApps = excluded)
        if (suggestions.isEmpty()) { predictedActions = emptyList(); return }
        val byKey = repo.apps.value.associateBy { it.key }
        actionsJob = activity.lifecycleScope.launch {
            val resolved = kotlinx.coroutines.withContext(Dispatchers.IO) {
                suggestions.mapNotNull { sug ->
                    val owner = byKey[sug.appKey] ?: return@mapNotNull null
                    // Dynamic shortcuts come and go: offer only ones the app still publishes.
                    val sc = repo.findShortcut(owner, sug.shortcutId) ?: return@mapNotNull null
                    PredictedAction(sug.copy(label = (sc.shortLabel ?: sc.longLabel)?.toString() ?: sug.label), owner, sc)
                }
            }
            val latest = settings.settings.value
            predictedActions = if (latest.actionSuggestions) resolved.filterNot { it.app.key in latest.shortcutExclusions() } else emptyList()
        }
    }

    /** Starts an app shortcut and remembers it for action prediction. */
    fun startShortcut(owner: AppEntry, sc: android.content.pm.ShortcutInfo, bounds: Rect?) {
        afterShortcutLaunch({ repo.startShortcut(sc, bounds?.toAndroid()) }) {
            haptics.confirm()
            app.actions.record(owner.key, sc.id, (sc.shortLabel ?: sc.longLabel)?.toString() ?: "Shortcut", snapshot.features, priorApp = usage.recentLaunchKey())
        }
    }

    fun runPredictedAction(a: PredictedAction, bounds: Rect?) {
        val latest = settings.settings.value
        if (!latest.actionSuggestions || a.app.key in latest.shortcutExclusions()) return
        startShortcut(a.app, a.shortcut, bounds)
    }

    fun actionMenu(a: PredictedAction, anchor: Rect) {
        haptics.longPress()
        menu.open(MenuRequest(anchor, a.suggestion.label, listOf(
            MenuItem("Open ${a.app.label}", Glyphs.Shortcut) {
                val latest = settings.settings.value
                if (latest.actionSuggestions && a.app.key !in latest.shortcutExclusions()) launch(a.app, anchor)
            },
            MenuItem("Don't suggest this", Glyphs.Ban) {
                app.actions.block(a.suggestion.id)
                predictedActions = predictedActions.filter { it.suggestion.id != a.suggestion.id }
            },
        ), subtitle = a.suggestion.reason))
    }

    /** The situation Atmos thinks you are in ("Commute", "Work"...), shown as a chip. Set by the context engine. */
    var contextLabel by mutableStateOf<String?>(null)

    /** Overridden by phase 5's context engine. */
    var contextMenu: () -> Unit = { showContextMenu() }

    fun onGlanceLine(kind: ChipKind?) {
        when (kind) {
            ChipKind.Alarm -> status.openAlarm()
            ChipKind.Live, ChipKind.Event -> openStation()
            ChipKind.Context -> contextMenu()
            else -> Unit
        }
    }

    fun openClockApp() {
        runCatching { activity.startActivity(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** The drawer's view menu: order and layout. */
    /** Turning the Atmos wallpaper on: on Home and the lock screen (live wallpaper), or Home only. */
    fun chooseWallpaperMode(anchor: Rect) {
        haptics.tick()
        menu.open(MenuRequest(anchor, "Show Paper wallpapers on", listOf(
            MenuItem("Home and lock screen", Glyphs.Check, subtitle = "As the phone's live wallpaper") {
                settings.update { it.copy(wallpaperHomeOnly = false) }; startIntent(app.wallpapers.liveWallpaperIntent())
            },
            MenuItem("Home screen only", Glyphs.Check, subtitle = "Your lock screen keeps its own wallpaper") {
                settings.update { it.copy(wallpaperHomeOnly = true) }
                app.wallpapers.homeOnly = true
                wallpaperActive = true
                app.wallpapers.onHomeVisible()
            },
        )))
    }

    fun drawerOptions(anchor: Rect) {
        haptics.tick()
        val s = settings.settings.value
        fun mark(on: Boolean, label: String) = if (on) "$label  \u2713" else label
        menu.open(MenuRequest(anchor, "View", listOf(
            MenuItem(mark(s.drawerSort == "az" && !s.drawerCategorized, "A to Z"), Glyphs.Bars) { settings.update { it.copy(drawerSort = "az", drawerCategorized = false) } },
            MenuItem(mark(s.drawerCategorized, "By category"), Glyphs.Grid) { settings.update { it.copy(drawerCategorized = true) } },
            MenuItem(mark(s.drawerSort == "used" && !s.drawerCategorized, "Most used first"), Glyphs.Sparkle) { settings.update { it.copy(drawerSort = "used", drawerCategorized = false) } },
            MenuItem(mark(s.drawerSort == "new" && !s.drawerCategorized, "Newest first"), Glyphs.Plus) { settings.update { it.copy(drawerSort = "new", drawerCategorized = false) } },
            MenuItem(if (s.drawerList) "Show as grid" else "Show as list", Glyphs.Widget) { settings.update { it.copy(drawerList = !it.drawerList) } },
            MenuItem(if (s.drawerLabels) "Hide app names" else "Show app names", Glyphs.Edit) { settings.update { it.copy(drawerLabels = !it.drawerLabels) } },
        )))
    }

    fun homeMenu(anchor: Rect) {
        haptics.longPress()
        val s = settings.settings.value
        val moods = (Moods.builtIn + s.customMoods)
        menu.open(
            MenuRequest(
                anchor, null,
                listOf(
                    MenuItem("Edit clock", Glyphs.Alarm, subtitle = "Face, size, place and depth") { editClockFromMenu() },
                    MenuItem("Mood", Glyphs.Sparkle, subtitle = s.mood.ifEmpty { null }, children = {
                        moods.map { m -> MenuItem(if (m.name == s.mood) "${m.name}  \u2713" else m.name, Glyphs.Sparkle, subtitle = m.description) { applyMood(m) } }
                    }),
                    MenuItem("Station", Glyphs.Widget) { openStation() },
                    MenuItem("Gestures", Glyphs.Gesture) { activity.startActivity(Intent(activity, SettingsActivity::class.java).putExtra("section", "gestures")) },
                ),
                quick = listOf(
                    MenuItem("Wallpaper", Glyphs.Image) { openSheet(Sheet.Wallpaper) },
                    MenuItem("Widgets", Glyphs.Widget) { openWidgetPicker() },
                    MenuItem("Settings", Glyphs.Gear) { activity.startActivity(Intent(activity, SettingsActivity::class.java)) },
                ),
            ),
        )
    }

    /** The Home menu has no clock setup at hand: the clock layer picks the request up and opens the editor. */
    var clockEditRequested by mutableStateOf(false)
    private fun editClockFromMenu() { clockEditRequested = true }

    /**
     * Recomputes the predicted dock and Next up. The dock changes only here, which is called when you
     * return to Home, so icons never move under your thumb.
     */
    fun refreshSuggestions(force: Boolean = false) {
        val apps = repo.apps.value
        // Give an active press/glide/search a stable target. Deferred updates land on return Home.
        if (!usage.ready.value || (!force && (dockInteracting || drawerProgress > 0f || stationProgress > 0f || menu.isOpen || sheet != Sheet.None || pause != null || clockEdit != null))) {
            predictionRefreshPending = true
            return
        }
        predictionRefreshPending = false
        val s = settings.settings.value
        val byKey = apps.associateBy { it.key }
        val focusHidden = if (s.mood == "Focus") s.focusApps else emptySet()
        val candidates = apps.filter { it.key !in s.hiddenApps && it.key !in s.neverSuggest && it.key !in focusHidden }.map { it.key }
        val ranked = usage.scores(candidates, System.currentTimeMillis(), snapshot.features, freshBoost(apps), includeNotificationCues = app.notifications.connected.value, predictionMode = s.predictionMode)
        val slots = dockModel.refresh(ranked, s.dockAppLimit)
        dock = slots.map { k -> k?.let { byKey[it] } }
        val inDock = slots.filterNotNull().toSet()
        nextUp = ranked.asSequence().map { it.key }.filter { it !in inDock }.take(NEXT_UP).mapNotNull { byKey[it] }.toList()
        refreshActions()
    }

    private var predictionRefreshPending = false
    var dockInteracting = false

    fun finishDockInteraction() {
        dockInteracting = false
        if (predictionRefreshPending) refreshSuggestions()
    }

    fun predictedKeys(): List<String> = dock.asReversed().mapNotNull { it?.key } + nextUp.map { it.key }

    // ---- Lifecycle -----------------------------------------------------------------------------

    fun onHomeIntent() {
        if (menu.isOpen) menu.dismiss()
        if (sheet != Sheet.None) closeSheet()
        if (drawerProgress > 0f) close()
        else if (stationProgress > 0f) closeStation()
    }

    private var historyJob: Job? = null

    fun onResume() {
        if (appLaunchPending) {
            appLaunchPending = false
            if (settings.settings.value.animateAppTransitions) appReturnEpoch++
        }
        // A dock launch that bounced straight back is probably a mis-tap: enough of them enlarge the dock targets.
        if (settings.settings.value.adaptiveDockSize && lastDockLaunch > 0 && System.currentTimeMillis() - lastDockLaunch < 2_000) {
            settings.update { s ->
                val score = s.mistapScore + 1f
                s.copy(mistapScore = score, dockBoost = when { score >= 6f -> 8; score >= 3f -> 4; else -> s.dockBoost })
            }
        }
        lastDockLaunch = 0L
        lowPower = activity.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode ||
            activity.getSystemService(android.os.BatteryManager::class.java).getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) in 0..20
        autoNight()
        app.glanceMemory.resumed(System.currentTimeMillis())
        refreshContext()
        wallpaperActive = app.wallpapers.isActive()
        if (wallpaperActive) app.wallpapers.onHomeVisible()
        // Apps you opened from elsewhere (a notification, recents) since you left: read them right away,
        // so "the app you just left" and notification cues are current, then refresh the suggestions.
        if (historyJob?.isActive != true && UsageAccess.granted(activity)) {
            historyJob = activity.lifecycleScope.launch {
                val ready = withTimeoutOrNull(5_000L) {
                    usage.ready.first { it }
                    repo.apps.first { it.isNotEmpty() }
                }
                if (ready != null) {
                    val changed = kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { usage.importHistory(activity) }.getOrDefault(false) }
                    if (changed) refreshSuggestions()
                }
            }
        }
        if (this::uiScope.isInitialized) refreshEvents()
    }

    fun openSheet(s: Sheet) { menu.dismiss(); sheet = s }
    fun closeSheet() { sheet = Sheet.None; previewImage = null; if (predictionRefreshPending) refreshSuggestions() }

    /** Double-tap on empty Home: next wallpaper, or the wallpaper sheet when Atmos wallpaper is off. */
    fun onDoubleTap() = runGesture(HomeGesture.DoubleTap)

    private var lastTwoFingerTap = 0L
    /** Two fingers tapped without moving; two of those in quick succession is a two-finger double-tap. */
    fun onTwoFingerTap() {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastTwoFingerTap < 420) { lastTwoFingerTap = 0L; runGesture(HomeGesture.TwoFingerDoubleTap) }
        else lastTwoFingerTap = now
    }

    /** Opens the drawer with the keyboard up. */
    var searchRequested by mutableStateOf(false)

    /** Runs whatever the user mapped to [g] (Settings → Gestures). */
    fun runGesture(g: HomeGesture) {
        val (action, appKey) = GestureAction.parse(settings.settings.value.gestures[g])
        if (action != GestureAction.None) haptics.confirm()
        when (action) {
            GestureAction.None -> {}
            GestureAction.Notifications -> expandNotificationShade()
            GestureAction.QuickSettings -> expandQuickSettings()
            GestureAction.Drawer -> open()
            GestureAction.Search -> { searchRequested = true; open() }
            GestureAction.Station -> openStation()
            GestureAction.NextWallpaper -> if (wallpaperActive) app.wallpapers.next(manual = true) else openSheet(Sheet.Wallpaper)
            GestureAction.PreviousWallpaper -> if (wallpaperActive) app.wallpapers.previous() else openSheet(Sheet.Wallpaper)
            GestureAction.WallpaperSheet -> openSheet(Sheet.Wallpaper)
            GestureAction.EditClock -> clockEditRequested = true
            GestureAction.RegenerateClock -> regenerateClock()
            GestureAction.Mood -> moodMenu(Rect(widthPx / 2f - 1f, 600f, widthPx / 2f + 1f, 602f))
            GestureAction.Torch -> app.device.toggleTorch()
            GestureAction.PlayPause -> app.notifications.media()?.let { c ->
                if (c.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
            }
            GestureAction.Camera -> startIntent(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            GestureAction.LockScreen -> a11y(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            GestureAction.Recents -> a11y(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS)
            GestureAction.Screenshot -> a11y(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
            GestureAction.App -> repo.apps.value.firstOrNull { it.key == appKey }?.let { launch(it, null) }
        }
    }

    private fun a11y(action: Int) {
        if (!AtmosAccessibilityService.run(action)) startIntent(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    @SuppressLint("WrongConstant")
    private fun expandQuickSettings() {
        runCatching {
            val sb = activity.getSystemService("statusbar")
            sb.javaClass.getMethod("expandSettingsPanel").invoke(sb)
        }.onFailure { expandNotificationShade() }
    }

    fun onStop() {
        collapseGlance()
        commitGlanceUndo()
        app.glanceMemory.left(System.currentTimeMillis())
        // Leaving Home (an app opened): come back to a closed drawer, like every launcher users know.
        menu.dismiss()
        previewImage = null
        close(animated = false)
        stationJob?.cancel(); stationProgress = 0f
    }

    @SuppressLint("WrongConstant")
    private fun expandNotificationShade() {
        runCatching {
            val sb = activity.getSystemService("statusbar")
            sb.javaClass.getMethod("expandNotificationsPanel").invoke(sb)
        }
    }

    private fun Rect.toAndroid() = AndroidRect(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())

    init {
        activity.lifecycleScope.launch { usage.ready.collect { if (it) refreshSuggestions() } }
    }

    companion object {
        const val DOCK_SLOTS = MAX_PREDICTED_DOCK_APPS
        const val UNDO_LINE = 0
        const val UNDO_CHIPS = 1
        /** How long Undo stays after a swipe. */
        const val UNDO_MS = 4_000L
        const val NEXT_UP = 5
    }
}

enum class Sheet { None, Wallpaper, Widgets }

/** A predicted app shortcut, resolved against what the app publishes now. */
@androidx.compose.runtime.Immutable
data class PredictedAction(val suggestion: app.atmos.data.ActionSuggestion, val app: AppEntry, val shortcut: android.content.pm.ShortcutInfo)
