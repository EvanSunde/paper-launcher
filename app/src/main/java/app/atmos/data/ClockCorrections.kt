package app.atmos.data

import android.content.Context
import androidx.compose.runtime.Immutable
import app.atmos.wallpaper.SceneProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File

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
    private var globalLayer = ClockLayer.Auto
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
        if (own != null) return own.copy(layer = own.layer ?: if (own.depth == false) ClockLayer.Front else globalLayer)
        if (p == null) return ClockTweak(layer = globalLayer)
        val ls = lessons[bucket(p)].orEmpty()
        if (ls.isEmpty()) return ClockTweak(layer = globalLayer)
        fun <T> vote(sel: (ClockTweak) -> T?): T? = ls.mapNotNull(sel).groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        return ClockTweak(
            anchor = vote { it.anchor }, centered = vote { it.centered },
            scale = ls.map { it.scale }.average().toFloat(), depth = vote { it.depth },
            y = ls.mapNotNull { it.y }.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
            x = ls.mapNotNull { it.x }.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
            layer = globalLayer,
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
    fun hasOwnTweak(id: String) = perWallpaper.containsKey(id)

    @Synchronized
    fun apply(p: SceneProfile?, change: (ClockTweak) -> ClockTweak) {
        if (p == null) { perWallpaper[NO_SCENE] = change(tweakFor(null)); save(); _version.value++; return }
        val next = change(perWallpaper[p.id] ?: tweakFor(p))
        perWallpaper[p.id] = next
        val list = lessons.getOrPut(bucket(p)) { mutableListOf() }
        list += next
        while (list.size > 12) list.removeAt(0)
        save(); _version.value++
    }

    @Synchronized
    fun reset(p: SceneProfile?) { perWallpaper.remove(p?.id ?: NO_SCENE); save(); _version.value++ }

    private companion object {
        /** The clock's own position when the wallpaper is not the Atmos one (there is no scene to key it to). */
        const val NO_SCENE = "_no_scene"
    }

    @Synchronized
    fun resetAll() { perWallpaper.clear(); lessons.clear(); globalLayer = ClockLayer.Auto; file.delete(); _version.value++ }

    @Synchronized
    fun lessonCount() = lessons.values.sumOf { it.size }

    private fun ClockTweak.json() = JSONObject().put("a", anchor?.name).put("c", centered).put("s", scale.toDouble()).put("d", depth).put("y", y?.toDouble()).put("f", face).put("x", x?.toDouble()).put("sp", split).put("layer", layer?.name)
    private fun tweak(o: JSONObject) = ClockTweak(
        anchor = o.optString("a").takeIf { it.isNotEmpty() && it != "null" }?.let { runCatching { ClockAnchor.valueOf(it) }.getOrNull() },
        centered = if (o.has("c") && !o.isNull("c")) o.getBoolean("c") else null,
        scale = o.optDouble("s", 1.0).toFloat(),
        depth = if (o.has("d") && !o.isNull("d")) o.getBoolean("d") else null,
        y = if (o.has("y") && !o.isNull("y")) o.getDouble("y").toFloat() else null,
        face = o.optString("f").takeIf { it.isNotEmpty() && it != "null" },
        x = if (o.has("x") && !o.isNull("x")) o.getDouble("x").toFloat() else null,
        split = if (o.has("sp") && !o.isNull("sp")) o.getBoolean("sp") else null,
        layer = ClockLayer.entries.firstOrNull { it.name == o.optString("layer") },
    )

    @Synchronized
    fun export(): JSONObject = JSONObject().apply {
        put("globalLayer", globalLayer.name)
        put("w", JSONObject().apply { perWallpaper.forEach { (k, v) -> put(k, v.json()) } })
        put("l", JSONObject().apply { lessons.forEach { (k, v) -> put(k, org.json.JSONArray(v.map { it.json() })) } })
    }

    @Synchronized
    fun import(o: JSONObject) {
        perWallpaper.clear(); lessons.clear()
        globalLayer = ClockLayer.entries.firstOrNull { it.name == o.optString("globalLayer") } ?: ClockLayer.Auto
        o.optJSONObject("w")?.let { w -> w.keys().forEach { k -> perWallpaper[k] = tweak(w.getJSONObject(k)) } }
        o.optJSONObject("l")?.let { l -> l.keys().forEach { k -> val a = l.getJSONArray(k); lessons[k] = (0 until a.length()).map { tweak(a.getJSONObject(it)) }.toMutableList() } }
        save(); _version.value++
    }

    private fun save() = runCatching { file.writeText(export().toString()) }
    private fun load() = runCatching { if (file.exists()) import(JSONObject(file.readText())) }
}
