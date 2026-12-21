package app.atmos.wallpaper

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import app.atmos.core.color.OkLch
import app.atmos.ui.home.SceneMaps
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One reading of the current wallpaper that every surface asks about its own patch of screen: the clock,
 * the glance, the dock, the drawer's edge. It is built once from the planner's [SceneMaps] (and the
 * subject mask and depth when there are any), so no surface measures the photo again.
 *
 * Coordinates are fractions of the screen, 0..1, with y growing down.
 */
@Immutable
class WallpaperMap(
    val wallpaperId: String,
    private val maps: SceneMaps,
    /** Subject coverage per planner cell (C x R), or empty. */
    private val subject: FloatArray = FloatArray(0),
    /** Nearness 0 (far) .. 1 (near) at a screen point, when depth is known. */
    private val near: ((Float, Float) -> Float)? = null,
    /**
     * Where the photo's light comes from across the screen, -1 left .. 1 right, when depth could tell
     * (the surfaces' shading). Every glass highlight, icon rim and the clock use it, so they agree.
     */
    val lightSide: Float? = null,
) {
    internal val iconField by lazy {
        app.atmos.core.color.IconField(SceneMaps.C, SceneMaps.R,
            FloatArray(maps.luma.size) { sqrt(maps.luma[it]) }, maps.busy, maps.sat, maps.hue)
    }

    /** What a patch of the wallpaper is like. Luma is linear (as contrast is measured); chroma and hue OkLCh. */
    @Immutable
    data class Region(
        val luma: Float, val busy: Float, val chroma: Float, val hue: Float,
        val subject: Float, val depth: Float?,
        /** The single darkest and brightest cells, for worst-case legibility. */
        val minLuma: Float, val maxLuma: Float,
    ) {
        val isLight: Boolean get() = luma > 0.30f
        /** Calm, even ground: good for thin type and clear glass. */
        val calm: Boolean get() = busy < 0.12f && maxLuma - minLuma < 0.25f

        /** The patch's own colour, as the eye averages it. */
        fun color(alpha: Float = 1f): Color = OkLch(oklabL(luma).toDouble(), chroma.toDouble(), hue.toDouble()).toColor(alpha)

        /** An accent drawn from the patch: its hue, lifted to a readable tone on light or dark glass. */
        fun accent(onLight: Boolean, strength: Float = 1f): Color =
            OkLch(if (onLight) 0.45 else 0.84, (chroma * 1.4f).coerceIn(0.03f, 0.16f).toDouble() * strength, hue.toDouble()).toColor()
    }

    fun region(left: Float, top: Float, right: Float, bottom: Float): Region {
        val c0 = (left.coerceIn(0f, 1f) * SceneMaps.C).toInt().coerceIn(0, SceneMaps.C - 1)
        val c1 = (right.coerceIn(0f, 1f) * SceneMaps.C).toInt().coerceIn(c0, SceneMaps.C - 1)
        val r0 = (top.coerceIn(0f, 1f) * SceneMaps.R).toInt().coerceIn(0, SceneMaps.R - 1)
        val r1 = (bottom.coerceIn(0f, 1f) * SceneMaps.R).toInt().coerceIn(r0, SceneMaps.R - 1)
        var l = 0f; var b = 0f; var s = 0f; var subj = 0f; var n = 0
        var hx = 0f; var hy = 0f; var lo = 1f; var hi = 0f
        val hasSubject = subject.size == SceneMaps.C * SceneMaps.R
        for (y in r0..r1) for (x in c0..c1) {
            val k = y * SceneMaps.C + x
            val lk = maps.luma[k]
            l += lk; b += maps.busy[k]; s += maps.sat[k]
            if (lk < lo) lo = lk
            if (lk > hi) hi = lk
            // Hue is circular: average it as a vector weighted by how colourful each cell is.
            val a = Math.toRadians(maps.hue[k].toDouble()).toFloat()
            hx += cos(a) * maps.sat[k]; hy += sin(a) * maps.sat[k]
            if (hasSubject) subj += subject[k]
            n++
        }
        val inv = 1f / max(n, 1)
        var hue = Math.toDegrees(atan2(hy, hx).toDouble()).toFloat()
        if (hue < 0f) hue += 360f
        val depth = near?.let { f -> f((left + right) / 2f, (top + bottom) / 2f) }
        return Region(l * inv, b * inv, s * inv, hue, subj * inv, depth, lo, hi)
    }

    /** A horizontal band of the screen, full width. */
    fun band(top: Float, bottom: Float): Region = region(0f, top, 1f, bottom)

    /**
     * The skyline of the lower screen: for each of [samples] columns, how far up from [bottom] the
     * picture stays calm. The drawer's leading edge follows it while it starts to rise.
     */
    fun contour(samples: Int, top: Float = 0.55f, bottom: Float = 0.98f): FloatArray {
        val out = FloatArray(samples)
        val r0 = (top * SceneMaps.R).toInt().coerceIn(0, SceneMaps.R - 1)
        val r1 = (bottom * SceneMaps.R).toInt().coerceIn(r0, SceneMaps.R - 1)
        for (i in 0 until samples) {
            val cx = ((i + 0.5f) / samples * SceneMaps.C).toInt().coerceIn(0, SceneMaps.C - 1)
            var edge = 0f
            for (y in r0..r1) {
                val k = y * SceneMaps.C + cx
                val above = if (y > 0) maps.luma[k - SceneMaps.C] else maps.luma[k]
                edge = max(edge, maps.busy[k] * 0.6f + kotlin.math.abs(sqrt(maps.luma[k]) - sqrt(above)) * 2f)
            }
            out[i] = edge.coerceIn(0f, 1f)
        }
        // Smooth across columns so the edge reads as a curve, not a bar chart.
        val smooth = FloatArray(samples)
        for (i in 0 until samples) {
            var sum = 0f; var w = 0f
            for (d in -2..2) {
                val j = (i + d).coerceIn(0, samples - 1); val k = 3f - kotlin.math.abs(d)
                sum += out[j] * k; w += k
            }
            smooth[i] = sum / w
        }
        return smooth
    }

    private companion object {
        /** OkLab lightness from linear luminance (cube root, as OkLab does). */
        fun oklabL(linear: Float): Float = Math.cbrt(linear.coerceIn(0f, 1f).toDouble()).toFloat()
    }
}

/** The map of the wallpaper on screen now, published by the home stage once its reading is done. */
object WallpaperMapHub {
    private val state = MutableStateFlow<WallpaperMap?>(null)
    val current: StateFlow<WallpaperMap?> = state.asStateFlow()
    fun publish(map: WallpaperMap?) { if (state.value !== map) state.value = map }
}
