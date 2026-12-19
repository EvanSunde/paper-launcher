package app.atmos.data

import android.content.Context
import androidx.compose.runtime.Immutable
import app.atmos.wallpaper.SceneProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File

const val AUTOMATIC_CLOCK_FACE = "Auto"

/** null = inherit; explicit "Auto" = follow wallpaper even if the global face is fixed. */
fun effectiveClockFace(own: String?, global: String): String = own ?: global

data class ClockPositionPrior(val x: Float?, val y: Float?)

/** The band (fractions of screen height) the clock's top should stay within. */
data class ClockErgonomics(val minTop: Float, val maxTop: Float)

enum class ClockAnchor { Top, Middle, Bottom }

enum class ClockLayer(val label: String, val threshold: Float? = null) {
    Auto("Auto"), Front("Front"), Subject("Behind subject"),
    Near("Behind near", 0.78f), Middle("Behind middle", 0.57f), Far("Behind far", 0.36f);

    val usesSpatial: Boolean get() = threshold != null
    val hasForeground: Boolean get() = this != Auto && this != Front
}


/** A user's adjustment to the clock on one wallpaper. Null fields mean "let Atmos decide". */
@Immutable
data class ClockTweak(
    val anchor: ClockAnchor? = null,
    val centered: Boolean? = null,
    val scale: Float = 1f,
    val depth: Boolean? = null,
    /** Exact top of the clock (fraction of screen height), when dragged into place. */
    val y: Float? = null,
    /** Clock face name for this wallpaper (see ClockFace); null = the global choice. */
    val face: String? = null,
    /** Horizontal position, 0 = left edge, 0.5 = centered, 1 = right edge; null = let Atmos decide. */
    val x: Float? = null,
    /** Hours and minutes apart around the subject: true / false, or null = Atmos decides. */
    val split: Boolean? = null,
    /** Null uses the global default (or maps the legacy switch to Front). */
    val layer: ClockLayer? = null,
    val manualScale: Boolean = false,
    val sceneAnchor: SceneClockAnchor? = null,
    val splitHoursLayer: ClockLayer? = null,
    val splitMinutesLayer: ClockLayer? = null,
) {
    /** The horizontal position asked for, from [x] or the older left/centered switch. */
    val xBias: Float? get() = x ?: centered?.let { if (it) 0.5f else 0f }
}

/**
 * Learning from corrections: every tweak is saved for its wallpaper and also as a lesson for similar
 * scenes (same busyness, subject size and brightness bucket). New wallpapers in that bucket start from
 * what you chose before.
 */
class ClockCorrections(context: Context) {
    private val file = File(context.filesDir, "clock-tweaks.json")
    private val perWallpaper = HashMap<String, ClockTweak>()
    private val lessons = HashMap<String, MutableList<ClockTweak>>()
    /** Locked compositions per wallpaper id, stored as the UI's own JSON (see ClockComposition). */
    private val locks = HashMap<String, JSONObject>()
    private var globalLayer = ClockLayer.Auto
    private var globalHoursLayer: ClockLayer? = null
    private var globalMinutesLayer: ClockLayer? = null
    private val _version = MutableStateFlow(0)
    /** Bumps on every change so the UI recomputes placement. */
    val version: StateFlow<Int> = _version

    init { load() }

    fun bucket(p: SceneProfile): String {
        val busy = when { p.meanBusyness < 0.15f -> "calm"; p.meanBusyness < 0.3f -> "mid"; else -> "busy" }
        val subj = when { p.subjectCoverage < 0.03f -> "none"; p.subjectCoverage < 0.15f -> "small"; else -> "large" }
        val light = if (p.meanBrightness > 0.45f) "light" else "dark"
        return "$busy/$subj/$light"
    }

    @Synchronized
    fun tweakFor(p: SceneProfile?): ClockTweak {
        val own = perWallpaper[p?.id ?: NO_SCENE]
        if (own != null) return own.copy(layer = own.layer ?: if (own.depth == false) ClockLayer.Front else globalLayer,
            splitHoursLayer = own.splitHoursLayer ?: globalHoursLayer,
            splitMinutesLayer = own.splitMinutesLayer ?: globalMinutesLayer)
        return ClockTweak(layer = globalLayer, splitHoursLayer = globalHoursLayer, splitMinutesLayer = globalMinutesLayer)
    }

    @Synchronized
    fun globalLayer(): ClockLayer = globalLayer

    /**
     * Ergonomics, learned across every wallpaper: the vertical band you keep the clock within (away from
     * the top edge, your thumb or your widgets). A constraint for the planner, not a style to copy.
     * Needs a few adjustments before it says anything.
     */
    @Synchronized
    fun ergonomics(): ClockErgonomics? {
        val ys = lessons.values.flatten().mapNotNull { it.y }.sorted()
        if (ys.size < 3) return null
        fun q(f: Float) = ys[((ys.size - 1) * f).toInt()]
        return ClockErgonomics(minTop = (q(0.1f) - 0.06f).coerceIn(0f, 0.9f), maxTop = (q(0.9f) + 0.06f).coerceIn(0.1f, 1f))
    }

    /** Learned coordinates are a small planner preference, never a manual pin. */
    @Synchronized
    fun positionPrior(p: SceneProfile?): ClockPositionPrior? {
        if (p == null) return null
        val samples = lessons[bucket(p)].orEmpty()
        val xs = samples.mapNotNull { it.xBias }
        val ys = samples.mapNotNull { it.y }
        return if (xs.isEmpty() && ys.isEmpty()) null else ClockPositionPrior(
            xs.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
            ys.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
        )
    }

    @Synchronized
    fun ownLayer(profile: SceneProfile?): ClockLayer? = perWallpaper[profile?.id ?: NO_SCENE]?.layer

    @Synchronized
    fun setGlobalLayer(value: ClockLayer) {
        globalLayer = value
        save()
        _version.value++
    }

    @Synchronized
    fun setGlobalSplitLayers(hours: ClockLayer?, minutes: ClockLayer?) {
        globalHoursLayer = hours
        globalMinutesLayer = minutes
        save()
        _version.value++
    }

    @Synchronized
    fun hasOwnTweak(id: String) = perWallpaper.containsKey(id)

    @Synchronized
    fun apply(p: SceneProfile?, change: (ClockTweak) -> ClockTweak) {
        if (p == null) { perWallpaper[NO_SCENE] = change(tweakFor(null)); save(); _version.value++; return }
        val previous = perWallpaper[p.id] ?: ClockTweak()
        val next = change(previous)
        if (next == previous) return
        perWallpaper[p.id] = next
        val list = lessons.getOrPut(bucket(p)) { mutableListOf() }
        if ((next.xBias != previous.xBias || next.y != previous.y) && (next.xBias != null || next.y != null)) list += next
        while (list.size > 12) list.removeAt(0)
        save(); _version.value++
    }

    /** The composition pinned to this wallpaper, if any. Survives restarts and new planner versions. */
    @Synchronized
    fun lockFor(p: SceneProfile?): JSONObject? = p?.let { locks[it.id] }?.let { JSONObject(it.toString()) }

    @Synchronized
    fun isLocked(id: String?): Boolean = id != null && locks.containsKey(id)

    /** Pins [composition] to this wallpaper, or unlocks it with null. */
    @Synchronized
    fun setLock(p: SceneProfile?, composition: JSONObject?) {
        val id = p?.id ?: return
        if (composition == null) { if (locks.remove(id) == null) return } else locks[id] = JSONObject(composition.toString())
        save(); _version.value++
    }

    @Synchronized
    fun reset(p: SceneProfile?) { perWallpaper.remove(p?.id ?: NO_SCENE); save(); _version.value++ }

    private companion object {
        /** The clock's own position when the wallpaper is not the Atmos one (there is no scene to key it to). */
        const val NO_SCENE = "_no_scene"
    }

    @Synchronized
    fun resetAll() { perWallpaper.clear(); lessons.clear(); locks.clear(); globalLayer = ClockLayer.Auto; globalHoursLayer = null; globalMinutesLayer = null; file.delete(); _version.value++ }

    @Synchronized
    fun lessonCount() = lessons.values.sumOf { it.size }

    private fun ClockTweak.json() = JSONObject().put("a", anchor?.name).put("c", centered).put("s", scale.toDouble())
        .put("manualScale", manualScale).put("d", depth).put("y", y?.toDouble()).put("f", face)
        .put("x", x?.toDouble()).put("sp", split).put("layer", layer?.name)
        .put("sceneAnchor", sceneAnchor?.let { JSONObject().put("u", it.u.toDouble()).put("v", it.v.toDouble()).put("overlap", it.overlap) })
        .put("hoursLayer", splitHoursLayer?.name).put("minutesLayer", splitMinutesLayer?.name)
    private fun tweak(o: JSONObject) = ClockTweak(
        anchor = o.optString("a").takeIf { it.isNotEmpty() && it != "null" }?.let { runCatching { ClockAnchor.valueOf(it) }.getOrNull() },
        centered = if (o.has("c") && !o.isNull("c")) o.getBoolean("c") else null,
        scale = o.optDouble("s", 1.0).toFloat(),
        manualScale = o.optBoolean("manualScale", kotlin.math.abs(o.optDouble("s", 1.0) - 1.0) > 0.01),
        depth = if (o.has("d") && !o.isNull("d")) o.getBoolean("d") else null,
        y = if (o.has("y") && !o.isNull("y")) o.getDouble("y").toFloat() else null,
        face = o.optString("f").takeIf { it.isNotEmpty() && it != "null" },
        x = if (o.has("x") && !o.isNull("x")) o.getDouble("x").toFloat() else null,
        split = if (o.has("sp") && !o.isNull("sp")) o.getBoolean("sp") else null,
        sceneAnchor = o.optJSONObject("sceneAnchor")?.let { SceneClockAnchor.of(it.optDouble("u").toFloat(), it.optDouble("v").toFloat(), it.optBoolean("overlap")) },
        layer = ClockLayer.entries.firstOrNull { it.name == o.optString("layer") },
        splitHoursLayer = ClockLayer.entries.firstOrNull { it.name == o.optString("hoursLayer") },
        splitMinutesLayer = ClockLayer.entries.firstOrNull { it.name == o.optString("minutesLayer") },
    )

    @Synchronized
    fun export(): JSONObject = JSONObject().apply {
        put("globalLayer", globalLayer.name)
        put("globalHoursLayer", globalHoursLayer?.name); put("globalMinutesLayer", globalMinutesLayer?.name)
        put("w", JSONObject().apply { perWallpaper.forEach { (k, v) -> put(k, v.json()) } })
        put("l", JSONObject().apply { lessons.forEach { (k, v) -> put(k, org.json.JSONArray(v.map { it.json() })) } })
        put("locks", JSONObject().apply { locks.forEach { (k, v) -> put(k, v) } })
    }

    @Synchronized
    fun import(o: JSONObject) {
        perWallpaper.clear(); lessons.clear(); locks.clear()
        globalLayer = ClockLayer.entries.firstOrNull { it.name == o.optString("globalLayer") } ?: ClockLayer.Auto
        globalHoursLayer = ClockLayer.entries.firstOrNull { it.name == o.optString("globalHoursLayer") }
        globalMinutesLayer = ClockLayer.entries.firstOrNull { it.name == o.optString("globalMinutesLayer") }
        o.optJSONObject("w")?.let { w -> w.keys().forEach { k -> perWallpaper[k] = tweak(w.getJSONObject(k)) } }
        o.optJSONObject("locks")?.let { l -> l.keys().forEach { k -> l.optJSONObject(k)?.let { locks[k] = it } } }
        o.optJSONObject("l")?.let { l -> l.keys().forEach { k -> val a = l.getJSONArray(k); lessons[k] = (0 until a.length()).map { tweak(a.getJSONObject(it)) }.toMutableList() } }
        save(); _version.value++
    }

    private fun save() = runCatching { file.writeText(export().toString()) }
    private fun load() = runCatching { if (file.exists()) import(JSONObject(file.readText())) }
}
