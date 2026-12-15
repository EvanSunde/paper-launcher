package app.atmos.wallpaper

import android.graphics.Rect
import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject

/**
 * Everything Atmos knows about one wallpaper, computed once and cached on disk.
 * Grids are [COLS] x [ROWS] cells over the screen-cropped image, row-major from the top-left.
 */
@Immutable
data class SceneProfile(
    val id: String,
    val width: Int,
    val height: Int,
    /** WallpaperColors as ARGB ints, plus its hint flags. */
    val primary: Int,
    val secondary: Int,
    val tertiary: Int,
    val colorHints: Int,
    /** Relative luminance 0..1 per cell. */
    val brightness: FloatArray,
    /** Edge density 0..1 per cell: how "busy" each area is. */
    val busyness: FloatArray,
    /** Share of each cell covered by the main subject (0..1). Empty until segmentation has run. */
    val subject: FloatArray,
    /** Subject bounding box in image pixels, or null when no clear subject was found. */
    val subjectBox: Rect?,
    /** The same subject share on a finer [FINE_COLS] x [FINE_ROWS] grid, for the clock's per-digit guard. */
    val subjectFine: FloatArray = FloatArray(0),
    /** Approximate side the light comes from: -1 = left, 1 = right, 0 = even. */
    val lightSide: Float,
    /** On-device scene labels with confidence, best first. */
    val labels: List<Pair<String, Float>>,
    /** 0..1: sharpness and contrast, used to lower the weight of poor images. */
    val aesthetic: Float,
    /** True once subject segmentation has run (successfully or not). */
    val segmented: Boolean,
) {
    val meanBrightness: Float get() = brightness.average().toFloat()
    val meanBusyness: Float get() = busyness.average().toFloat()
    val subjectCoverage: Float get() = if (subject.isEmpty()) 0f else subject.average().toFloat()

    /** Features for taste learning: brightness, busyness, colorfulness, subject, a few hue bins and labels. */
    fun features(): Map<String, Float> = buildMap {
        put("bright", meanBrightness)
        put("busy", meanBusyness)
        put("subject", subjectCoverage)
        put("aesthetic", aesthetic)
        val hue = app.atmos.core.color.OkLch.fromArgb(primary)
        put("chroma", (hue.c / 0.2).toFloat().coerceIn(0f, 1f))
        put("hue${(hue.h / 60).toInt()}", 1f)
        labels.take(5).forEach { (l, c) -> put("tag:${l.lowercase()}", c) }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("v", VERSION)
        put("id", id); put("w", width); put("h", height)
        put("p", primary); put("s", secondary); put("t", tertiary); put("hints", colorHints)
        put("bright", JSONArray(brightness.map { it.toDouble() }))
        put("busy", JSONArray(busyness.map { it.toDouble() }))
        put("subject", JSONArray(subject.map { it.toDouble() }))
        put("subjectFine", JSONArray(subjectFine.map { (it * 1000).toInt() }))
        subjectBox?.let { put("box", JSONArray(listOf(it.left, it.top, it.right, it.bottom))) }
        put("light", lightSide.toDouble())
        put("labels", JSONArray(labels.map { JSONArray(listOf(it.first, it.second.toDouble())) }))
        put("aesthetic", aesthetic.toDouble())
        put("segmented", segmented)
    }

    override fun equals(other: Any?) = other is SceneProfile && other.id == id && other.segmented == segmented && other.labels == labels
    override fun hashCode() = id.hashCode()

    companion object {
        const val VERSION = 4
        const val FINE_COLS = 24
        const val FINE_ROWS = 48
        const val COLS = 6
        const val ROWS = 12

        fun fromJson(o: JSONObject): SceneProfile? {
            if (o.optInt("v") != VERSION) return null
            fun floats(k: String) = o.optJSONArray(k)?.let { a -> FloatArray(a.length()) { a.getDouble(it).toFloat() } } ?: FloatArray(0)
            return SceneProfile(
                id = o.getString("id"), width = o.getInt("w"), height = o.getInt("h"),
                primary = o.getInt("p"), secondary = o.getInt("s"), tertiary = o.getInt("t"), colorHints = o.getInt("hints"),
                brightness = floats("bright"), busyness = floats("busy"), subject = floats("subject"),
                subjectBox = o.optJSONArray("box")?.let { Rect(it.getInt(0), it.getInt(1), it.getInt(2), it.getInt(3)) },
                subjectFine = o.optJSONArray("subjectFine")?.let { a -> FloatArray(a.length()) { a.getInt(it) / 1000f } } ?: FloatArray(0),
                lightSide = o.optDouble("light", 0.0).toFloat(),
                labels = o.optJSONArray("labels")?.let { a -> (0 until a.length()).map { i -> a.getJSONArray(i).let { it.getString(0) to it.getDouble(1).toFloat() } } }.orEmpty(),
                aesthetic = o.optDouble("aesthetic", 0.5).toFloat(),
                segmented = o.optBoolean("segmented"),
            )
        }
    }
}
