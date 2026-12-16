package app.atmos.core.motion

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.runtime.compositionLocalOf
import kotlin.math.abs
import kotlin.math.sign

/**
 * The three spring presets from the spec. Every animation in Atmos is one of these.
 * Stiffness is multiplied by the user's "motion personality" (0.6 = calm, 1.4 = lively).
 */
enum class Springs(val stiffness: Float, val dampingRatio: Float) {
    /** Presses, toggles, menus. */
    Snappy(700f, 0.85f),
    /** Drawer, Station, folders: anything that follows the finger. */
    Fluid(380f, 0.82f),
    /** Color, clock, wallpaper: things that should feel like they drift. */
    Gentle(180f, 0.95f);

    fun <T> spec(motionScale: Float = 1f, visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        if (motionScale <= 0f) snap() else spring(dampingRatio = dampingRatio, stiffness = stiffness * motionScale, visibilityThreshold = visibilityThreshold)
}

/** Motion personality, provided at the root from settings. */
val LocalMotionScale = compositionLocalOf { 1f }

object Fling {
    /**
     * Where a fling would come to rest, iOS-style: the distance a body covers while its velocity
     * decays by [decelerationRate] every millisecond. A short fast flick projects far; a slow drag barely moves.
     */
    fun project(position: Float, velocityPxPerSec: Float, decelerationRate: Float = 0.998f): Float =
        position + (velocityPxPerSec / 1000f) * decelerationRate / (1f - decelerationRate)

    /** Edge resistance that grows the further you pull, never quite reaching [dimension]. */
    fun rubberBand(overscroll: Float, dimension: Float, coefficient: Float = 0.55f): Float {
        if (dimension <= 0f) return 0f
        val x = abs(overscroll)
        return sign(overscroll) * (1f - 1f / (x * coefficient / dimension + 1f)) * dimension
    }
}

/** Popup surfaces use a bounded transition, not a long overshooting spring tail. */
internal fun <T> popupSpec(opening: Boolean, motionScale: Float, remaining: Float = 1f): FiniteAnimationSpec<T> {
    if (motionScale <= 0f) return snap()
    val duration = ((if (opening) 172f else 122f) *
        (0.38f + 0.62f * remaining.coerceIn(0f, 1f)) / motionScale.coerceIn(0.65f, 1.40f)).toInt()
    return androidx.compose.animation.core.tween(duration, easing = if (opening)
        androidx.compose.animation.core.FastOutSlowInEasing else androidx.compose.animation.core.FastOutLinearInEasing)
}
