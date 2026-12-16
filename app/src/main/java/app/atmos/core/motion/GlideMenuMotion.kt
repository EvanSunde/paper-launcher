package app.atmos.core.motion

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring

/** The original anchored stretch and spring. Deliberately independent of drawer and sheet timing. */
internal object GlideMenuMotion {
    fun open(motionScale: Float): SpringSpec<Float> = spring(
        dampingRatio = 0.78f,
        stiffness = 520f / motionScale.coerceAtLeast(0.3f),
    )

    fun close(): SpringSpec<Float> = spring(dampingRatio = 1f, stiffness = 900f)

    fun scaleX(progress: Float) = 0.55f + 0.45f * progress
    fun scaleY(progress: Float) = 0.35f + 0.65f * progress
    fun opacity(progress: Float) = (progress * 1.6f).coerceIn(0f, 1f)
}
