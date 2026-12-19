package app.atmos

import android.app.Application
import android.content.Context
import app.atmos.core.color.PaletteEngine
import app.atmos.data.AppRepository
import app.atmos.data.ClockCorrections
import app.atmos.data.ContextEngine
import app.atmos.data.IconCache
import app.atmos.data.SettingsStore
import app.atmos.data.StatusMonitor
import app.atmos.data.UsageModel
import app.atmos.notify.NotificationHub
import app.atmos.station.DeviceSource
import app.atmos.station.Notes
import app.atmos.station.Reminders
import app.atmos.station.StationStore
import app.atmos.station.WeatherSource
import app.atmos.station.Widgets
import app.atmos.wallpaper.MaintenanceWorker
import app.atmos.wallpaper.WallpaperRepo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** One small object graph for the whole process. No DI framework: it costs start-up time. */
class AtmosApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings by lazy { SettingsStore(this) }
    val palette by lazy { PaletteEngine(this, scope).also { it.start() } }
    val apps by lazy { AppRepository(this, scope).also { it.start() } }
    private val iconDelegate = lazy { IconCache(this, apps) { settings.settings.value.iconPack } }
    val icons by iconDelegate
    /** Optional downloadable models (language and wallpaper understanding); run only in :vision. */
    val models by lazy { app.atmos.vision.ModelStore(this, scope) }
    val contacts by lazy { app.atmos.search.ContactIndex(this) }
    val semantic by lazy { app.atmos.search.SemanticSearch(this, models) }
    val sense by lazy { app.atmos.wallpaper.WallpaperSense(this, models) }
    val usage by lazy { UsageModel(this, scope) }
    val status by lazy { StatusMonitor(this) }
    private val wallpaperDelegate = lazy { WallpaperRepo(this, scope) }
    val wallpapers by wallpaperDelegate
    val clockTweaks by lazy { ClockCorrections(this) }
    val notifications by lazy { NotificationHub(this, scope) }
    val reminders by lazy { Reminders(this) }
    val notes by lazy { Notes(this) }
    val widgets by lazy { Widgets(this) }
    val station by lazy { StationStore(this) }
    val device by lazy { DeviceSource(this) }
    val weather by lazy { WeatherSource(this) }
    val ai by lazy { app.atmos.ai.AiRouter(this) }
    val contextEngine by lazy { ContextEngine(this) }
    /** What the glance learned you act on or ignore. */
    val glanceMemory by lazy { app.atmos.data.GlanceMemory(getSharedPreferences("atmos_glance", MODE_PRIVATE)) }
    val glanceDismissals by lazy { app.atmos.data.GlanceDismissals(getSharedPreferences("atmos_glance", MODE_PRIVATE)) }
    /** App shortcuts you start, by time and situation. */
    val actions by lazy { app.atmos.data.ActionPredictor(getSharedPreferences("atmos_actions", MODE_PRIVATE)) }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (getProcessName() == "$packageName:vision") return
        val hidden = level == android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        if (!hidden && level < android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) return
        // Compose and the wallpaper service still own the displayed scene. Drop reusable items only.
        if (wallpaperDelegate.isInitialized()) wallpapers.trimMemory()
        if (iconDelegate.isInitialized()) {
            if (hidden) icons.trimMemory() else icons.clear()
        }
        app.atmos.ui.clock.DigitAtlas.trimMemory()
    }

    override fun onCreate() {
        super.onCreate()
        if (getProcessName() == "$packageName:vision") return
        usage.keyForPackage = { pkg -> apps.keyForPackage(pkg) }
        // Needs-you preferences follow settings.
        scope.launch {
            settings.settings.collect { s ->
                notifications.sensitivity = runCatching { app.atmos.notify.NeedsSensitivity.valueOf(s.needsSensitivity) }.getOrDefault(app.atmos.notify.NeedsSensitivity.Balanced)
                notifications.vips = s.vips
            }
        }
        // Home-screen-only wallpapers: no wallpaper engine is running, so the app itself swaps pictures at
        // screen-off, plays the depth reveal on unlock, and takes its colours from the scene.
        scope.launch {
            kotlinx.coroutines.flow.combine(settings.settings, wallpapers.scene) { s, sc -> s.wallpaperHomeOnly to sc }.collect { (homeOnly, sc) ->
                wallpapers.homeOnly = homeOnly
                palette.follow(if (homeOnly && !wallpapers.systemActive()) sc?.colors else null)
            }
        }
        val screen = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: android.content.Intent) {
                if (!wallpapers.homeOnly || wallpapers.systemActive()) return
                when (i.action) {
                    android.content.Intent.ACTION_SCREEN_OFF -> wallpapers.onScreenOff()
                    android.content.Intent.ACTION_USER_PRESENT -> app.atmos.wallpaper.DepthReveal.trigger()
                }
            }
        }
        runCatching {
            registerReceiver(screen, android.content.IntentFilter().apply { addAction(android.content.Intent.ACTION_SCREEN_OFF); addAction(android.content.Intent.ACTION_USER_PRESENT) }, RECEIVER_NOT_EXPORTED)
        }
        runCatching { MaintenanceWorker.schedule(this) }
    }
}

val Context.atmos: AtmosApp get() = applicationContext as AtmosApp
