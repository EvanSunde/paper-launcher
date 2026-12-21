package app.atmos.ui.clock

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import app.atmos.data.ClockLayer
import org.json.JSONObject

/** Hours and minutes on one line, or hours over minutes. */
enum class ClockArrangement { Line, Stacked }

/**
 * One clock composed for one wallpaper: every value is continuous and chosen by [app.atmos.ui.home.ClockGenerator]
 * from what the photo shows, then judged by the planner. [material] picks the renderer (solid paint,
 * outline, liquid glass, water...); everything else shapes the type and how it sits in the scene.
 */
@Immutable
data class ClockStyle(
    /** The generator seed this style came from (stable per wallpaper). */
    val seed: Int,
    val material: ClockFace,
    /** Roboto Flex axes: weight 100..1000, width 25..151, figure height 560..788, grade -200..150. */
    val weight: Int,
    val width: Float,
    val figureHeight: Int = 738,
    val grade: Int = 0,
    /** Letter spacing as a fraction of the type size (-0.04..0.08). */
    val tracking: Float = 0f,
    /** Digit scale relative to the clock mode's base size. */
    val size: Float = 1f,
    val arrangement: ClockArrangement = ClockArrangement.Line,
    /** Horizontal shear (tan of the angle), following the photo's receding lines; kept small. */
    val skew: Float = 0f,
    /** Rotation in degrees, following a tilted horizon; kept small. */
    val rotation: Float = 0f,
    /** 0..1: how far the fill runs from the ink colour into the scene's accents, top to bottom. */
    val gradient: Float = 0.5f,
    /** 0..1 overall opacity of the digits (translucent type lets the photo through). */
    val opacity: Float = 1f,
    /** Direction the shadow falls, in radians (image plane, y down: π/2 = straight down). */
    val shadowAngle: Float = (Math.PI / 2).toFloat(),
    /** 0..1 shadow strength. */
    val shadow: Float = 0.5f,
    /** Outline stroke as a fraction of the type size (0.008..0.06). */
    val outline: Float = 0.02f,
    /** Depth placement: true seeks the subject's overlap, false keeps clear of it, null lets the planner decide. */
    val depth: Boolean? = null,
    /** Different depth layers for the two halves of a split clock (null = follow the subject). */
    val hoursLayer: ClockLayer? = null,
    val minutesLayer: ClockLayer? = null,
    /** The scene tendency that shaped this style, for the editor's label. */
    val mood: String = "",
    /**
     * The composition this style was made for: where on screen it wants to sit (fractions; null lets the
     * planner choose) and whether it parts around the subject (null: the planner decides). The planner
     * still judges legibility everywhere; the layout only says where to look first.
     */
    val layout: String = "",
    val zoneX: Float? = null,
    val zoneY: Float? = null,
    val split: Boolean? = null,
) {
    val stacked: Boolean get() = arrangement == ClockArrangement.Stacked

    fun font(): FontSpec = FontSpec(weight.coerceIn(100, 1000), width.coerceIn(25f, 151f), grade.coerceIn(-200, 150),
        figureHeight.coerceIn(560, 788), outline.coerceIn(0.006f, 0.08f))

    /** Photo-sampling materials stay upright: shearing them would misalign the picture inside the digits. */
    val upright: Boolean get() = material == ClockFace.Glass || material == ClockFace.Water ||
        material == ClockFace.Window || material == ClockFace.Lane || material == ClockFace.Board

    /** Shear and rotation actually applied (none for [upright] materials). */
    val appliedSkew: Float get() = if (upright) 0f else skew.coerceIn(-MAX_SKEW, MAX_SKEW)
    val appliedRotation: Float get() = if (upright) 0f else rotation.coerceIn(-MAX_ROTATION, MAX_ROTATION)

    /** A short description for the editor, e.g. "Condensed 640 · Liquid glass". */
    val label: String get() {
        val shape = when { width < 70f -> "Condensed"; width > 118f -> "Wide"; else -> "Regular" }
        return "$shape ${weight.coerceIn(100, 1000)} · ${material.label}"
    }

    fun toJson(): JSONObject = JSONObject()
        .put("seed", seed).put("material", material.name).put("weight", weight).put("width", width.toDouble())
        .put("figureHeight", figureHeight).put("grade", grade).put("tracking", tracking.toDouble()).put("size", size.toDouble())
        .put("arrangement", arrangement.name).put("skew", skew.toDouble()).put("rotation", rotation.toDouble())
        .put("gradient", gradient.toDouble()).put("opacity", opacity.toDouble()).put("shadowAngle", shadowAngle.toDouble())
        .put("shadow", shadow.toDouble()).put("outline", outline.toDouble()).put("depth", depth)
        .put("hoursLayer", hoursLayer?.name).put("minutesLayer", minutesLayer?.name).put("mood", mood)
        .put("layout", layout).put("zoneX", zoneX?.toDouble()).put("zoneY", zoneY?.toDouble()).put("split", split)

    companion object {
        const val MAX_SKEW = 0.16f
        const val MAX_ROTATION = 6f

        fun fromJson(o: JSONObject): ClockStyle? = runCatching {
            fun f(k: String, d: Float) = o.optDouble(k, d.toDouble()).toFloat().takeIf { it.isFinite() } ?: d
            ClockStyle(
                seed = o.optInt("seed"),
                material = ClockFace.parse(o.getString("material")) ?: return null,
                weight = o.optInt("weight", 600), width = f("width", 100f), figureHeight = o.optInt("figureHeight", 738),
                grade = o.optInt("grade"), tracking = f("tracking", 0f), size = f("size", 1f),
                arrangement = ClockArrangement.entries.firstOrNull { it.name == o.optString("arrangement") } ?: ClockArrangement.Line,
                skew = f("skew", 0f), rotation = f("rotation", 0f), gradient = f("gradient", 0.5f), opacity = f("opacity", 1f),
                shadowAngle = f("shadowAngle", (Math.PI / 2).toFloat()), shadow = f("shadow", 0.5f), outline = f("outline", 0.02f),
                depth = if (o.has("depth") && !o.isNull("depth")) o.getBoolean("depth") else null,
                hoursLayer = ClockLayer.entries.firstOrNull { it.name == o.optString("hoursLayer") },
                minutesLayer = ClockLayer.entries.firstOrNull { it.name == o.optString("minutesLayer") },
                mood = o.optString("mood"),
                layout = o.optString("layout"),
                zoneX = if (o.has("zoneX") && !o.isNull("zoneX")) f("zoneX", 0.5f) else null,
                zoneY = if (o.has("zoneY") && !o.isNull("zoneY")) f("zoneY", 0.1f) else null,
                split = if (o.has("split") && !o.isNull("split")) o.getBoolean("split") else null,
            )
        }.getOrNull()
    }
}

/**
 * The generated style on screen now, so the date and glance under the clock can take a quiet cut of the
 * same type. Written by the home stage; read in composition.
 */
object ClockTypeEcho {
    var style by androidx.compose.runtime.mutableStateOf<ClockStyle?>(null)

    /** Roboto Flex axes for small text that belongs with [s]: its width and grade, a calmer weight. */
    fun companion(s: ClockStyle): Triple<Int, Float, Int> = Triple(
        (s.weight * 0.45f + 300f).toInt().coerceIn(380, 640),
        s.width.coerceIn(78f, 122f),
        s.grade.coerceIn(-50, 80),
    )
}
