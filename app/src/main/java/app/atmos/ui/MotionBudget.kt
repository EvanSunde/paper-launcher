package app.atmos.ui

import kotlin.math.abs

/** Tilt is normalized to ±1 over 20 degrees. Ignore jitter without quantizing large movements. */
internal object MotionBudget {
    fun axis(filtered: Float, previous: Float): Float = when {
        // Separate entry and exit thresholds prevent rapid flipping around center.
        abs(filtered) < (if (previous == 0f) 0.012f else 0.006f) -> 0f
        abs(filtered - previous) < 0.008f -> previous
        else -> filtered
    }

    fun glassLight(next: Float, shown: Float): Float =
        if (next == 0f || abs(next - shown) >= 0.020f) next else shown

    fun stirsGlass(dx: Float, dy: Float) = abs(dx) + abs(dy) >= 0.020f

    // Keep full frame rate during the reveal and when the surface is disturbed.
    fun waterDelayMs(seconds: Float, slosh: Float) =
        if (seconds >= 5f && slosh < 0.06f) 40L else 0L
}
