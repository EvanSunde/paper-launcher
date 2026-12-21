package app.atmos.ui.home

import androidx.compose.runtime.Immutable
import app.atmos.data.ClockMode
import app.atmos.ui.clock.ClockFace
import app.atmos.ui.clock.ClockStyle
import org.json.JSONObject

/**
 * A finished clock for one wallpaper: the composed style (or a fixed face), the mode it was sized for,
 * and the resolved placement. Locking stores this, not the planner's inputs, so a locked clock stays
 * exactly as it was across restarts and future planner changes.
 */
@Immutable
data class ClockComposition(val face: ClockFace, val style: ClockStyle?, val mode: ClockMode, val placement: ClockPlacement) {
    fun toJson(): JSONObject = JSONObject()
        .put("format", FORMAT).put("face", face.name).put("mode", mode.name)
        .put("style", style?.toJson())
        .put("placement", placement.json())

    companion object {
        const val FORMAT = 1

        fun fromJson(o: JSONObject?): ClockComposition? = runCatching {
            if (o == null || o.optInt("format") != FORMAT) return null
            val face = ClockFace.parse(o.getString("face")) ?: return null
            val mode = ClockMode.entries.firstOrNull { it.name == o.optString("mode") } ?: return null
            val style = o.optJSONObject("style")?.let { ClockStyle.fromJson(it) ?: return null }
            ClockComposition(face, style, mode, placement(o.getJSONObject("placement")))
        }.getOrNull()

        private fun ClockPlacement.json(): JSONObject = JSONObject()
            .put("y", y.toDouble()).put("x", x.toDouble()).put("depth", depth).put("scale", scale.toDouble())
            .put("rawScale", rawScale.toDouble()).put("backdropLuma", backdropLuma?.toDouble())
            .put("ink", ink?.json()).put("quality", quality.toDouble()).put("contrast", contrast.toDouble())
            .put("split", split?.let { JSONObject().put("hours", it.hours.json()).put("minutes", it.minutes.json()) })
            .put("surface", surface?.let { JSONObject().put("across", it.across.toDouble()).put("down", it.down.toDouble()).put("confidence", it.confidence.toDouble()) })

        private fun InkPlan.json(): JSONObject = JSONObject().put("light", light).put("halo", halo.toDouble())
            .put("tintHue", tintHue?.toDouble()).put("tintChroma", tintChroma.toDouble())
            .put("lightness", lightness?.toDouble()).put("margin", margin.toDouble())

        private fun PartAt.json(): JSONObject = JSONObject().put("x", x.toDouble()).put("y", y.toDouble())
            .put("scale", scale.toDouble()).put("behind", behind).put("ink", ink?.json())

        private fun JSONObject.f(k: String) = getDouble(k).toFloat()
        private fun JSONObject.fOrNull(k: String) = if (has(k) && !isNull(k)) getDouble(k).toFloat() else null

        private fun ink(o: JSONObject?): InkPlan? = o?.let { InkPlan(it.getBoolean("light"), it.f("halo"), it.fOrNull("tintHue"), it.optDouble("tintChroma", 0.0).toFloat(),
            it.fOrNull("lightness"), it.optDouble("margin", 1.0).toFloat()) }

        private fun part(o: JSONObject) = PartAt(o.f("x"), o.f("y"), o.f("scale"), o.optBoolean("behind"), ink(o.optJSONObject("ink")))

        private fun placement(o: JSONObject) = ClockPlacement(
            y = o.f("y"), x = o.f("x"), depth = o.optBoolean("depth"), scale = o.f("scale"),
            backdropLuma = o.fOrNull("backdropLuma"),
            split = o.optJSONObject("split")?.let { SplitPlan(part(it.getJSONObject("hours")), part(it.getJSONObject("minutes"))) },
            ink = ink(o.optJSONObject("ink")),
            surface = o.optJSONObject("surface")?.let { SpatialClockSurface(it.f("across"), it.f("down"), it.f("confidence")) },
            rawScale = o.fOrNull("rawScale") ?: o.f("scale"),
            quality = o.optDouble("quality", 0.0).toFloat(), contrast = o.optDouble("contrast", 0.0).toFloat(),
        )
    }
}
