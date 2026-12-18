package app.atmos.ui

import kotlin.math.abs

/** Tilt is normalized to ±1 over 20 degrees. Ignore jitter without quantizing large movements. */
internal object MotionBudget {
    fun axis(filtered: Float, previous: Float): Float = when {
        abs(filtered) < 0.010f -> 0f
        abs(filtered - previous) < 0.007f -> previous
        else -> filtered
    }

    fun stirsGlass(dx: Float, dy: Float) = abs(dx) + abs(dy) >= 0.016f

    // Keep full frame rate during the reveal and when the surface is disturbed.
    fun waterDelayMs(seconds: Float, slosh: Float) =
        if (seconds >= 5f && slosh < 0.06f) 40L else 0L
}
