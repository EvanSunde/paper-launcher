package app.atmos.data

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class DrawerSpacing(val label: String, val tilePadding: Int, val sideRoom: Int) {
    Compact("Compact", 7, 13), Balanced("Balanced", 10, 22), Comfortable("Comfortable", 14, 42)
}
enum class SurfaceTone(val label: String) { Wallpaper("Match wallpaper"), Light("Always light"), Dark("Always dark") }
enum class IconStyle { Line, Original }
enum class GlowSource { Wallpaper, App, Off }
enum class ClockMode { Subtle, Balanced, Expressive }
enum class DockAlignment { Centered, Right }
enum class DrawerTintMode(val label: String) { Wallpaper("Wallpaper"), Neutral("Neutral"), Custom("Custom") }
const val DEFAULT_ICON_GLASS = 1f
const val MIN_ICON_GLASS = 0.25f
const val MAX_ICON_GLASS = 1.25f
internal fun iconGlassAmount(enabled: Boolean, strength: Float): Float =
    if (enabled) strength.takeIf { it.isFinite() }?.coerceIn(MIN_ICON_GLASS, MAX_ICON_GLASS) ?: DEFAULT_ICON_GLASS else 0f

const val DEFAULT_DOCK_ICON_DP = 50
const val DEFAULT_DRAWER_TINT = 0.55f
const val DEFAULT_DRAWER_COLOR = "#8B86C8"

fun parseDrawerTintHex(raw: String): String? =
    raw.trim().removePrefix("#").uppercase().takeIf { it.length == 6 && it.all { ch -> ch in '0'..'9' || ch in 'A'..'F' } }
        ?.let { "#$it" }
const val MAX_PREDICTED_DOCK_APPS = 5

@Immutable
data class AtmosSettings(
    val iconAutoContrast: Boolean = true,
    val iconStyle: IconStyle = IconStyle.Line,
    val glowSource: GlowSource = GlowSource.Wallpaper,
    val glowIntensity: Float = 0.6f,
    val clockMode: ClockMode = ClockMode.Balanced,
    val animateAppTransitions: Boolean = true,
    val drawerLabels: Boolean = true,
    /** Motion personality: 0.6 calm ... 1.4 lively. Scales spring stiffness. */
    val motionScale: Float = 1f,
    val autoKeyboard: Boolean = true,
    val showStatusChips: Boolean = true,
    val bottomGlance: Boolean = false,
    val mediaArtTint: Float = 0.6f,
    /** Compositor blur behind the drawer, only where the phone supports it. Off by default on low-end GPUs. */
    val systemBlur: Boolean = false,
    /** Depth clock: the wallpaper's subject drawn above the digits (Atmos wallpaper only). */
    val depthEffect: Boolean = true,
    /** The clock floats slightly as the phone tilts. Sensor runs only while Home is visible. */
    val tiltParallax: Boolean = true,
    val pinnedDock: Map<Int, String> = emptyMap(),
    val hiddenApps: Set<String> = emptySet(),
    val mood: String = "",
    val customMoods: List<Mood> = emptyList(),
    /** Switch to the Night mood from 22:00 to 06:00, and back. */
    val autoNightMood: Boolean = false,
    val moodBeforeNight: String = "",
    /** Apps hidden from suggestions while the Focus mood is on. */
    val focusApps: Set<String> = emptySet(),
    /** Dim the wallpaper and warm the glow late at night. */
    val nightDim: Boolean = true,
    /** Thicker glass in bright sunlight (light sensor, only while Home is visible). */
    val outdoorGlass: Boolean = true,
    /** Learned from likely mis-taps on the dock: extra dp added to dock icons (0, 4 or 8). */
    val dockBoost: Int = 0,
    val mistapScore: Float = 0f,
    /** How readily messages enter Needs you: VIPs only, balanced, or catch everything. */
    val needsSensitivity: String = "Balanced",
    /** People (as they appear in notifications) whose messages always count as important. */
    val vips: Set<String> = emptySet(),
    /** Apps the user asked never to be suggested in the dock or Next up. */
    val neverSuggest: Set<String> = emptySet(),
    /** Use the learned ranking once it predicts your launches better than the counted one. */
    val learnedRanking: Boolean = true,
    /** Apps that get a short breathing pause before they open. */
    val pauseApps: Set<String> = emptySet(),
    /** Offer to act on something just copied (link, number, code) when the drawer opens. Reads the clipboard only then. */
    val clipboardHints: Boolean = false,
    /** Clock face: "Auto" picks one from the wallpaper's scene; otherwise a ClockFace name. */
    val clockFace: String = "Auto",
    /** Home gesture → action ("NextWallpaper", "App:<key>", ...). */
    val gestures: Map<HomeGesture, String> = GestureAction.defaults,
    /** Drawer order: "az", "used" or "new". */
    val drawerSort: String = "az",
    /** Drawer as a list with details instead of a grid. */
    val drawerList: Boolean = false,
    /** Auto may split hours and minutes around the subject. */
    val splitClock: Boolean = true,
    /** Split parts may sit anywhere (diagonally too), not only straight above/below or level. */
    val splitAnywhere: Boolean = true,
    /** Atmos wallpapers on Home only: the launcher draws them itself and the lock screen keeps its own. */
    val wallpaperHomeOnly: Boolean = false,
    /** Blur the background behind the depth subject, like a portrait photo. */
    val depthBlur: Boolean = false,
    /** Drawer grouped by kind of app (Social, Media, Work…) instead of A to Z. */
    val drawerCategorized: Boolean = false,
    /** The glass panel behind the dock icons; off = icons float on the wallpaper. */
    val dockBackground: Boolean = true,
    val dockIconBaseStyle: IconBaseStyle? = null,
    val drawerIconBaseStyle: IconBaseStyle? = null,
    val dockIconInk: IconInkStyle = IconInkStyle.Auto,
    val drawerIconInk: IconInkStyle = IconInkStyle.Auto,
    val drawerLensDarkBacking: Boolean = false,
    val dockIconGlass: Boolean = true,
    val dockIconGlassStrength: Float = DEFAULT_ICON_GLASS,
    val drawerIconGlass: Boolean = true,
    val drawerIconGlassStrength: Float = DEFAULT_ICON_GLASS,
    /** Limit, not a target: if fewer predictions qualify, no generic apps fill the gaps. */
    val dockAppLimit: Int = MAX_PREDICTED_DOCK_APPS,
    val dockAlignment: DockAlignment = DockAlignment.Centered,
    val dockIconDp: Int = DEFAULT_DOCK_ICON_DP,
    val adaptiveDockSize: Boolean = true,
    val drawerTintMode: DrawerTintMode = DrawerTintMode.Wallpaper,
    val drawerTintStrength: Float = DEFAULT_DRAWER_TINT,
    val drawerTintColor: String = DEFAULT_DRAWER_COLOR,
    val drawerShowNextUp: Boolean = true,
    val drawerIconDp: Int = 53,
    val drawerSpacing: DrawerSpacing = DrawerSpacing.Balanced,
    val stationSingleColumn: Boolean = false,
    val drawerFrost: Boolean = true,
    val drawerReactiveGlass: Boolean = true,
    /** The drawer's leading edge follows the wallpaper's contour as it starts to rise, and takes its colours. */
    val drawerFollowsWallpaper: Boolean = true,
    val stationSurfaceTone: SurfaceTone = SurfaceTone.Wallpaper,
    val stationGlassDensity: Float = 0.36f,
    val menuSurfaceTone: SurfaceTone = SurfaceTone.Wallpaper,
    val menuGlassDensity: Float = 0.54f,
    val clockInkTint: Float = 1f,
    val clockPerspectiveStrength: Float = 0.70f,
    // ---- 0.17: shared glass, icon lens, background, water, icon packs (0..1 unless noted)
    val drawerBounce: Boolean = true,
    val glassAutoDarkness: Boolean = true,
    val glassDarkness: Float = 0.55f,
    val glassClarity: Float = 0.5f,
    val glassVibrancy: Float = 0.55f,
    val glassBlur: Float = 0.5f,
    val glassEdgeLight: Float = 0.7f,
    val glassGrain: Float = 0.45f,
    val glassThickness: Float = 0.6f,
    val lensRefraction: Float = 0.6f,
    val lensFrost: Float = 0.3f,
    val lensRim: Float = 0.7f,
    val lensTint: Float = 0.35f,
    val iconSymbolScale: Float = 1f,
    val glowDiffusion: Float = 0.5f,
    val iconPack: String = "",
    val bgBlur: Float = 0.6f,
    val bgDim: Float = 0.3f,
    val bgZoom: Float = 0.5f,
    val clockGlassFrost: Float = 0.25f,
    val waterFlow: Boolean = true,
    val waterMotion: Boolean = true,
    val widgetBackground: String = "Glass",
    /** Glass ripples where you tap and its light follows the phone's tilt. */
    val glassReactive: Boolean = true,
    /** 0..1: how far layers move and how much glass swells in the liquid response. */
    val liquidAmount: Float = 0.6f,
    /** A tap also sends a ripple through the glass. */
    val touchRipples: Boolean = false,
    // Intelligence (0.18)
    /** Home's glance shows only what kind of thing it is ("Message from 1 contact", "Event in 10 min"). */
    val glancePrivate: Boolean = false,
    /** Suggest app shortcuts you usually start around now, on Home and in the drawer. */
    val actionSuggestions: Boolean = true,
    /** Urgent, actionable items (navigation, a call, an event about to start) open their detail by themselves. */
    val glanceAutoExpand: Boolean = true,
    // Clock studio (0.18)
    /** The clock's typography and material are composed for each wallpaper (off: the fixed faces). */
    val clockGenerative: Boolean = true,
    /** Changed digits slide and soften into the next minute. */
    val clockDigitMotion: Boolean = true,
    // Glance gestures (0.18.1)
    /** Swiping a glance item right also clears its notification (clearable ones only). */
    val glanceSwipeClearsNotification: Boolean = false,
    // Clock glow (0.18.1)
    /** Liquid glass and Submerged: 0..1 lift of the colour seen through the digits (0 = off). */
    val clockGlassVibrancy: Float = 0.5f,
    /** Liquid glass and Submerged: 0..1 light the glass catches and gives off: lit edge, inner light, bloom (0 = off). */
    val clockGlassGlow: Float = 0.5f,
    // Memory (0.19)
    /** Learn clock style and placement from one wallpaper and carry it to others (off: every wallpaper starts fresh). */
    val clockStyleLearning: Boolean = false,
    val glanceFollowsClock: Boolean = true,
    /** Learn where you keep the clock clear of (top edge, thumb, widgets) on every wallpaper. */
    val clockErgonomicLearning: Boolean = true,
) {
    val glassSpec: app.atmos.ui.glass.GlassSpec get() = app.atmos.ui.glass.GlassSpec(
        darkness = if (glassAutoDarkness) null else glassDarkness, clarity = glassClarity, vibrancy = glassVibrancy,
        blur = glassBlur, edgeLight = glassEdgeLight, grain = glassGrain, thickness = glassThickness,
    )
    val dockIconMaterial: Float get() = iconGlassAmount(dockIconBaseStyle?.let { it != IconBaseStyle.None } ?: dockIconGlass, dockIconGlassStrength)
    val drawerIconMaterial: Float get() = iconGlassAmount(drawerIconBaseStyle?.let { it != IconBaseStyle.None } ?: drawerIconGlass, drawerIconGlassStrength)
}

class SettingsStore(context: Context) {
    /** Every preference as JSON, for backup. */
    fun exportJson(): org.json.JSONObject = org.json.JSONObject().apply {
        prefs.all.forEach { (k, v) -> put(k, if (v is Set<*>) org.json.JSONArray(v.toList()) else v) }
    }

    fun importJson(o: org.json.JSONObject) {
        val e = prefs.edit().clear()
        val intKeys = setOf("dockBoost", "dockAppLimit", "dockIconDp", "drawerIconDp")
        o.keys().forEach { k ->
            when (val v = o.get(k)) {
                is Boolean -> e.putBoolean(k, v)
                is Int -> if (k in intKeys) e.putInt(k, v) else e.putFloat(k, v.toFloat())
                is Double -> if (k in intKeys) e.putInt(k, v.toInt()) else e.putFloat(k, v.toFloat())
                is String -> e.putString(k, v)
                is org.json.JSONArray -> e.putStringSet(k, (0 until v.length()).map { v.getString(it) }.toSet())
            }
        }
        e.apply()
        _settings.value = read()
    }

    private val prefs = context.getSharedPreferences("atmos", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AtmosSettings> = _settings

    fun update(transform: (AtmosSettings) -> AtmosSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        write(next)
    }

    private fun read() = AtmosSettings(
        iconAutoContrast = prefs.getBoolean("iconAutoContrast", true),
        iconStyle = enumOr(prefs.getString("iconStyle", null), IconStyle.Line),
        glowSource = enumOr(prefs.getString("glowSource", null), GlowSource.Wallpaper),
        drawerBounce = prefs.getBoolean("drawerBounce", true),
        glassAutoDarkness = prefs.getBoolean("glassAutoDarkness", true),
        glassDarkness = prefs.getFloat("glassDarkness", 0.55f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.55f,
        glassClarity = prefs.getFloat("glassClarity", 0.5f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.5f,
        glassVibrancy = prefs.getFloat("glassVibrancy", 0.55f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.55f,
        glassBlur = prefs.getFloat("glassBlur", 0.5f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.5f,
        glassEdgeLight = prefs.getFloat("glassEdgeLight", 0.7f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.7f,
        glassGrain = prefs.getFloat("glassGrain", 0.45f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.45f,
        glassThickness = prefs.getFloat("glassThickness", 0.6f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.6f,
        lensRefraction = prefs.getFloat("lensRefraction", 0.6f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.6f,
        lensFrost = prefs.getFloat("lensFrost", 0.3f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.3f,
        lensRim = prefs.getFloat("lensRim", 0.7f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.7f,
        lensTint = prefs.getFloat("lensTint", 0.35f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.35f,
        iconSymbolScale = prefs.getFloat("iconSymbolScale", 1f).takeIf { it.isFinite() }?.coerceIn(0.6f, 1.4f) ?: 1f,
        glowDiffusion = prefs.getFloat("glowDiffusion", 0.5f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.5f,
        iconPack = prefs.getString("iconPack", null) ?: "",
        bgBlur = prefs.getFloat("bgBlur", 0.6f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.6f,
        bgDim = prefs.getFloat("bgDim", 0.3f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.3f,
        bgZoom = prefs.getFloat("bgZoom", 0.5f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.5f,
        clockGlassFrost = prefs.getFloat("clockGlassFrost", 0.25f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.25f,
        waterFlow = prefs.getBoolean("waterFlow", true),
        waterMotion = prefs.getBoolean("waterMotion", true),
        widgetBackground = prefs.getString("widgetBackground", null) ?: "Glass",
        glassReactive = prefs.getBoolean("glassReactive", true),
        liquidAmount = prefs.getFloat("liquidAmount", 0.6f),
        touchRipples = prefs.getBoolean("touchRipples", false),
        // Intelligence (0.18)
        glancePrivate = prefs.getBoolean("glancePrivate", false),
        actionSuggestions = prefs.getBoolean("actionSuggestions", true),
        glanceAutoExpand = prefs.getBoolean("glanceAutoExpand", true),
        glowIntensity = prefs.getFloat("glowIntensity", 0.6f),
        clockMode = enumOr(prefs.getString("clockMode", null), ClockMode.Balanced),
        animateAppTransitions = prefs.getBoolean("animateAppTransitions", true),
        drawerLabels = prefs.getBoolean("drawerLabels", true),
        motionScale = prefs.getFloat("motionScale", 1f),
        autoKeyboard = prefs.getBoolean("autoKeyboard", true),
        bottomGlance = prefs.getBoolean("bottomGlance", false),
        mediaArtTint = prefs.getFloat("mediaArtTint", 0.6f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.28f,
        showStatusChips = prefs.getBoolean("showStatusChips", true),
        systemBlur = prefs.getBoolean("systemBlur", false),
        depthEffect = prefs.getBoolean("depthEffect", true),
        tiltParallax = prefs.getBoolean("tiltParallax", true),
        pinnedDock = prefs.getString("pinnedDock", "").orEmpty().split(';').mapNotNull { e ->
            val i = e.indexOf('='); if (i <= 0) null else e.substring(0, i).toIntOrNull()?.let { it to e.substring(i + 1) }
        }.toMap(),
        hiddenApps = prefs.getStringSet("hiddenApps", emptySet()).orEmpty().toSet(),
        neverSuggest = prefs.getStringSet("neverSuggest", emptySet()).orEmpty().toSet(),
        learnedRanking = prefs.getBoolean("learnedRanking", true),
        mood = prefs.getString("mood", "").orEmpty(),
        customMoods = Moods.decode(prefs.getString("customMoods", null)),
        autoNightMood = prefs.getBoolean("autoNightMood", false),
        moodBeforeNight = prefs.getString("moodBeforeNight", "").orEmpty(),
        focusApps = prefs.getStringSet("focusApps", emptySet()).orEmpty().toSet(),
        nightDim = prefs.getBoolean("nightDim", true),
        outdoorGlass = prefs.getBoolean("outdoorGlass", true),
        dockBoost = prefs.getInt("dockBoost", 0),
        mistapScore = prefs.getFloat("mistapScore", 0f),
        needsSensitivity = prefs.getString("needsSensitivity", "Balanced").orEmpty(),
        vips = prefs.getStringSet("vips", emptySet()).orEmpty().toSet(),
        pauseApps = prefs.getStringSet("pauseApps", emptySet()).orEmpty().toSet(),
        clipboardHints = prefs.getBoolean("clipboardHints", false),
        clockFace = prefs.getString("clockFace", "Auto").orEmpty(),
        gestures = GestureAction.decode(prefs.getString("gestures", null)),
        drawerSort = prefs.getString("drawerSort", "az").orEmpty(),
        drawerList = prefs.getBoolean("drawerList", false),
        splitClock = prefs.getBoolean("splitClock", true),
        splitAnywhere = prefs.getBoolean("splitAnywhere", true),
        wallpaperHomeOnly = prefs.getBoolean("wallpaperHomeOnly", false),
        depthBlur = prefs.getBoolean("depthBlur", false),
        drawerCategorized = prefs.getBoolean("drawerCategorized", false),
        dockBackground = prefs.getBoolean("dockBackground", true),
        dockIconBaseStyle = IconBaseStyle.entries.firstOrNull { it.name == prefs.getString("dockIconBaseStyle", null) },
        drawerIconBaseStyle = IconBaseStyle.entries.firstOrNull { it.name == prefs.getString("drawerIconBaseStyle", null) },
        dockIconInk = IconInkStyle.entries.firstOrNull { it.name == prefs.getString("dockIconInk", null) } ?: IconInkStyle.Auto,
        drawerIconInk = IconInkStyle.entries.firstOrNull { it.name == prefs.getString("drawerIconInk", null) }
            ?: if (prefs.getBoolean("drawerWallpaperGlyphs", false)) IconInkStyle.Wallpaper else IconInkStyle.Auto,
        drawerLensDarkBacking = prefs.getBoolean("drawerLensDarkBacking", false),
        dockIconGlass = prefs.getBoolean("dockIconGlass", true),
        dockIconGlassStrength = iconGlassAmount(true, prefs.getFloat("dockIconGlassStrength", DEFAULT_ICON_GLASS)),
        drawerIconGlass = prefs.getBoolean("drawerIconGlass", true),
        drawerIconGlassStrength = iconGlassAmount(true, prefs.getFloat("drawerIconGlassStrength", DEFAULT_ICON_GLASS)),
        dockAppLimit = prefs.getInt("dockAppLimit", MAX_PREDICTED_DOCK_APPS).coerceIn(1, MAX_PREDICTED_DOCK_APPS),
        dockAlignment = enumOr(prefs.getString("dockAlignment", null), DockAlignment.Centered),
        dockIconDp = prefs.getInt("dockIconDp", DEFAULT_DOCK_ICON_DP).coerceIn(38, 62),
        adaptiveDockSize = prefs.getBoolean("adaptiveDockSize", true),
        drawerTintMode = enumOr(prefs.getString("drawerTintMode", null), DrawerTintMode.Wallpaper),
        drawerTintStrength = prefs.getFloat("drawerTintStrength", DEFAULT_DRAWER_TINT).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: DEFAULT_DRAWER_TINT,
        drawerTintColor = parseDrawerTintHex(prefs.getString("drawerTintColor", null).orEmpty()) ?: DEFAULT_DRAWER_COLOR,
        drawerShowNextUp = prefs.getBoolean("drawerShowNextUp", true),
        drawerIconDp = prefs.getInt("drawerIconDp", 53).coerceIn(36, 84),
        drawerSpacing = enumOr(prefs.getString("drawerSpacing", null), DrawerSpacing.Balanced),
        stationSingleColumn = prefs.getBoolean("stationSingleColumn", false),
        drawerFrost = prefs.getBoolean("drawerFrost", true),
        drawerReactiveGlass = prefs.getBoolean("drawerReactiveGlass", true),
        drawerFollowsWallpaper = prefs.getBoolean("drawerFollowsWallpaper", true),
        clockPerspectiveStrength = prefs.getFloat("clockPerspectiveStrength", 0.70f)
            .takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.70f,
        stationSurfaceTone = enumOr(prefs.getString("stationSurfaceTone", null), SurfaceTone.Wallpaper),
        stationGlassDensity = prefs.getFloat("stationGlassDensity", 0.36f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.36f,
        menuSurfaceTone = enumOr(prefs.getString("menuSurfaceTone", null), SurfaceTone.Wallpaper),
        menuGlassDensity = prefs.getFloat("menuGlassDensity", 0.54f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.54f,
        clockInkTint = prefs.getFloat("clockInkTint", 1f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f,
        // Clock studio (0.18)
        clockGenerative = prefs.getBoolean("clockGenerative", true),
        clockDigitMotion = prefs.getBoolean("clockDigitMotion", true),
        // Glance gestures (0.18.1)
        glanceSwipeClearsNotification = prefs.getBoolean("glanceSwipeClearsNotification", false),
        // Clock glow (0.18.1)
        clockGlassVibrancy = prefs.getFloat("clockGlassVibrancy", 0.5f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.5f,
        clockGlassGlow = prefs.getFloat("clockGlassGlow", 0.5f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.5f,
        // Memory (0.19)
        clockStyleLearning = prefs.getBoolean("clockStyleLearning", false),
        glanceFollowsClock = prefs.getBoolean("glanceFollowsClock", true),
        clockErgonomicLearning = prefs.getBoolean("clockErgonomicLearning", true),
    )

    private fun write(s: AtmosSettings) {
        prefs.edit()
            .putBoolean("iconAutoContrast", s.iconAutoContrast)
            .putString("iconStyle", s.iconStyle.name)
            .putString("glowSource", s.glowSource.name)
            .putFloat("glowIntensity", s.glowIntensity)
            .putString("clockMode", s.clockMode.name)
            .putBoolean("animateAppTransitions", s.animateAppTransitions)
            .putBoolean("drawerLabels", s.drawerLabels)
            .putFloat("motionScale", s.motionScale)
            .putBoolean("autoKeyboard", s.autoKeyboard)
            .putBoolean("bottomGlance", s.bottomGlance)
            .putFloat("mediaArtTint", s.mediaArtTint.coerceIn(0f, 1f))
            .putBoolean("showStatusChips", s.showStatusChips)
            .putBoolean("systemBlur", s.systemBlur)
            .putBoolean("depthEffect", s.depthEffect)
            .putBoolean("tiltParallax", s.tiltParallax)
            .putString("pinnedDock", s.pinnedDock.entries.joinToString(";") { "${it.key}=${it.value}" })
            .putStringSet("hiddenApps", s.hiddenApps)
            .putStringSet("neverSuggest", s.neverSuggest)
            .putBoolean("learnedRanking", s.learnedRanking)
            .putString("mood", s.mood)
            .putString("customMoods", Moods.encode(s.customMoods))
            .putBoolean("autoNightMood", s.autoNightMood)
            .putString("moodBeforeNight", s.moodBeforeNight)
            .putStringSet("focusApps", s.focusApps)
            .putBoolean("nightDim", s.nightDim)
            .putBoolean("outdoorGlass", s.outdoorGlass)
            .putInt("dockBoost", s.dockBoost)
            .putFloat("mistapScore", s.mistapScore)
            .putString("needsSensitivity", s.needsSensitivity)
            .putStringSet("vips", s.vips)
            .putStringSet("pauseApps", s.pauseApps)
            .putBoolean("clipboardHints", s.clipboardHints)
            .putString("clockFace", s.clockFace)
            .putString("gestures", GestureAction.encode(s.gestures))
            .putString("drawerSort", s.drawerSort)
            .putBoolean("drawerList", s.drawerList)
            .putBoolean("splitClock", s.splitClock)
            .putBoolean("splitAnywhere", s.splitAnywhere)
            .putBoolean("wallpaperHomeOnly", s.wallpaperHomeOnly)
            .putBoolean("depthBlur", s.depthBlur)
            .putBoolean("drawerCategorized", s.drawerCategorized)
            .putBoolean("dockBackground", s.dockBackground)
            .putString("dockIconBaseStyle", s.dockIconBaseStyle?.name)
            .putString("drawerIconBaseStyle", s.drawerIconBaseStyle?.name)
            .putString("dockIconInk", s.dockIconInk.name)
            .putString("drawerIconInk", s.drawerIconInk.name)
            .remove("drawerWallpaperGlyphs")
            .putBoolean("drawerLensDarkBacking", s.drawerLensDarkBacking)
            .putBoolean("dockIconGlass", s.dockIconGlass)
            .putFloat("dockIconGlassStrength", iconGlassAmount(true, s.dockIconGlassStrength))
            .putBoolean("drawerIconGlass", s.drawerIconGlass)
            .putFloat("drawerIconGlassStrength", iconGlassAmount(true, s.drawerIconGlassStrength))
            .putInt("dockAppLimit", s.dockAppLimit.coerceIn(1, MAX_PREDICTED_DOCK_APPS))
            .putString("dockAlignment", s.dockAlignment.name)
            .putInt("dockIconDp", s.dockIconDp.coerceIn(38, 62))
            .putBoolean("adaptiveDockSize", s.adaptiveDockSize)
            .putString("drawerTintMode", s.drawerTintMode.name)
            .putFloat("drawerTintStrength", s.drawerTintStrength.coerceIn(0f, 1f))
            .putString("drawerTintColor", parseDrawerTintHex(s.drawerTintColor) ?: DEFAULT_DRAWER_COLOR)
            .putBoolean("drawerShowNextUp", s.drawerShowNextUp)
            .putInt("drawerIconDp", s.drawerIconDp.coerceIn(36, 84))
            .putString("drawerSpacing", s.drawerSpacing.name)
            .putBoolean("stationSingleColumn", s.stationSingleColumn)
            .putBoolean("drawerFrost", s.drawerFrost)
            .putBoolean("drawerReactiveGlass", s.drawerReactiveGlass)
            .putBoolean("drawerFollowsWallpaper", s.drawerFollowsWallpaper)
            .putFloat("clockPerspectiveStrength", s.clockPerspectiveStrength.coerceIn(0f, 1f))
            .putString("stationSurfaceTone", s.stationSurfaceTone.name)
            .putFloat("stationGlassDensity", s.stationGlassDensity)
            .putString("menuSurfaceTone", s.menuSurfaceTone.name)
            .putFloat("menuGlassDensity", s.menuGlassDensity)
            .putFloat("clockInkTint", s.clockInkTint.coerceIn(0f, 1f))
            .putBoolean("drawerBounce", s.drawerBounce)
            .putBoolean("glassAutoDarkness", s.glassAutoDarkness)
            .putFloat("glassDarkness", s.glassDarkness)
            .putFloat("glassClarity", s.glassClarity)
            .putFloat("glassVibrancy", s.glassVibrancy)
            .putFloat("glassBlur", s.glassBlur)
            .putFloat("glassEdgeLight", s.glassEdgeLight)
            .putFloat("glassGrain", s.glassGrain)
            .putFloat("glassThickness", s.glassThickness)
            .putFloat("lensRefraction", s.lensRefraction)
            .putFloat("lensFrost", s.lensFrost)
            .putFloat("lensRim", s.lensRim)
            .putFloat("lensTint", s.lensTint)
            .putFloat("iconSymbolScale", s.iconSymbolScale)
            .putFloat("glowDiffusion", s.glowDiffusion)
            .putString("iconPack", s.iconPack)
            .putFloat("bgBlur", s.bgBlur)
            .putFloat("bgDim", s.bgDim)
            .putFloat("bgZoom", s.bgZoom)
            .putFloat("clockGlassFrost", s.clockGlassFrost)
            .putBoolean("waterFlow", s.waterFlow)
            .putBoolean("waterMotion", s.waterMotion)
            .putString("widgetBackground", s.widgetBackground)
            .putBoolean("glassReactive", s.glassReactive)
            .putFloat("liquidAmount", s.liquidAmount)
            .putBoolean("touchRipples", s.touchRipples)
            // Intelligence (0.18)
            .putBoolean("glancePrivate", s.glancePrivate)
            .putBoolean("actionSuggestions", s.actionSuggestions)
            .putBoolean("glanceAutoExpand", s.glanceAutoExpand)
            // Clock studio (0.18)
            .putBoolean("clockGenerative", s.clockGenerative)
            .putBoolean("clockDigitMotion", s.clockDigitMotion)
            // Glance gestures (0.18.1)
            .putBoolean("glanceSwipeClearsNotification", s.glanceSwipeClearsNotification)
            // Clock glow (0.18.1)
            .putFloat("clockGlassVibrancy", s.clockGlassVibrancy)
            .putFloat("clockGlassGlow", s.clockGlassGlow)
            // Memory (0.19)
            .putBoolean("clockStyleLearning", s.clockStyleLearning)
            .putBoolean("glanceFollowsClock", s.glanceFollowsClock)
            .putBoolean("clockErgonomicLearning", s.clockErgonomicLearning)
            .apply()
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default
}
