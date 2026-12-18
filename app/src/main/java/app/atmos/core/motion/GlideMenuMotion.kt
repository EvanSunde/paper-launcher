package app.atmos.core.motion

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring

/** The original anchored stretch and spring. Deliberately independent of drawer and sheet timing. */
internal object GlideMenuMotion {
    fun open(motionScale: Float): SpringSpec<Float> = spring(
        // A gel overshoot: the panel swells a touch past full size out of the icon, then settles.
        dampingRatio = 0.66f,
        stiffness = 440f / motionScale.coerceAtLeast(0.3f),
    )

    fun close(): SpringSpec<Float> = spring(dampingRatio = 0.92f, stiffness = 700f)

    fun scaleX(progress: Float) = 0.55f + 0.45f * progress
    fun scaleY(progress: Float) = 0.35f + 0.65f * progress
    fun opacity(progress: Float) = (progress * 3f).coerceIn(0f, 1f)
}
