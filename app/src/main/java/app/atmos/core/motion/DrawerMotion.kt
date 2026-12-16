package app.atmos.core.motion

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Normalized progress and progress/s; positive velocity opens the drawer. */
internal object DrawerMotion {
    fun target(progress: Float, velocity: Float): Float {
        // Use a short projection: a flick can complete the gesture, but velocity cannot
        // dominate a barely moved drawer at the opposite edge.
        val prediction = progress + (velocity * 0.14f).coerceIn(-0.46f, 0.46f)
        return if (prediction >= 0.5f) 1f else 0f
    }

    data class Settle(val millis: Int, val slope: Float) {
        /** Monotone Hermite path: hand-off speed, exact endpoint, no overshoot or spring tail. */
        fun fraction(t: Float): Float {
            val x = t.coerceIn(0f, 1f)
            return (x * x * (3f - 2f * x) + slope * x * (1f - x) * (1f - x)).coerceIn(0f, 1f)
        }
    }

    fun settle(progress: Float, target: Float, velocity: Float, motionScale: Float, fromGesture: Boolean): Settle {
        val distance = abs(target - progress).coerceIn(0f, 1f)
        if (distance <= 0.001f || motionScale <= 0f) return Settle(0, 0f)
        val toward = (if (target > progress) velocity else -velocity).coerceAtLeast(0f)
        val baseline = when {
            fromGesture -> 70f + 172f * sqrt(distance)
            target > progress -> 90f + 152f * sqrt(distance)
            else -> 65f + 118f * sqrt(distance)
        }
        val distanceWeightedSpeed = toward / (0.55f + sqrt(distance))
        val speedUp = if (fromGesture) 1f + 0.28f * distanceWeightedSpeed else 1f
        val motionSpeed = sqrt(motionScale.coerceIn(0.45f, 2f))
        val millis = (baseline / (speedUp * motionSpeed)).roundToInt().coerceIn(44, 290)
        val slope = if (fromGesture) (toward * millis * 0.001f / distance).coerceIn(0f, 2.7f) else 1.55f
        return Settle(millis, slope)
    }
}
