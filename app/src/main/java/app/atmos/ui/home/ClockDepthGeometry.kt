package app.atmos.ui.home

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.max

/** Relative image-depth gradients over the clock footprint, not metric or camera angles. */
data class SpatialClockSurface(val across: Float, val down: Float, val confidence: Float)

internal class ClockDepthGeometry(private val near: (Float, Float) -> Float) {
    data class Region(val depth: Float, val nearCoverage: Float, val residual: Float, val surface: SpatialClockSurface) {
        // A smooth slope is a usable surface. A discontinuity is a competing silhouette.
        val openCost: Float get() = depth * 0.09f + nearCoverage * 0.12f + residual * 0.48f
    }

    fun region(x: Float, y: Float, w: Float, h: Float): Region {
        var sum = 0f
        var across = 0f
        var down = 0f
        var close = 0
        var squared = 0f
        for (j in -2..2) for (i in -2..2) {
            val d = near(x + w * (0.5f + i / 5f), y + h * (0.5f + j / 5f))
            squared += d * d
            sum += d
            across += i * d
            down += j * d
            if (d >= 0.68f) close++
        }
        val mean = sum / 25f
        across /= 50f
        down /= 50f
        val residual = sqrt((squared / 25f - mean * mean - 2f * (across * across + down * down)).coerceAtLeast(0f))
        val relief = max(abs(across), abs(down)) * 5f
        val confidence = ((relief - 0.04f) / 0.2f).coerceIn(0f, 1f) *
            (1f - residual / 0.048f).coerceIn(0f, 1f)
        return Region(mean, close / 25f, residual,
            SpatialClockSurface(across * 5f, down * 5f, confidence))
    }

    /** Neither a single spurious pixel nor a smooth road slope is a split-clock divider. */
    fun divider(ax: Float, ay: Float, bx: Float, by: Float): Float {
        val end = max(near(ax, ay), near(bx, by))
        var prior = 0f
        var peak = 0f
        for (i in 2..14) {
            val f = i / 16f
            val rise = near(ax + (bx - ax) * f, ay + (by - ay) * f) - end
            peak = max(peak, minOf(prior, rise))
            prior = rise
        }
        return (peak / 0.46f).coerceIn(0f, 1f)
    }
}
