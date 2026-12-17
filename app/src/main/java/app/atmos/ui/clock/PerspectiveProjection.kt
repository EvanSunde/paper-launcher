package app.atmos.ui.clock

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Pinhole-style wrapping on a curved surface inside the planner's existing rectangle. */
internal class PerspectiveProjection(strength: Float, across: Float, down: Float) {
    private val amount = strength.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
    private val yaw = across.takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f
    private val pitch = down.takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f

    /** x/y range from -1 to 1, coordinates at the four edges of the original envelope. */
    fun x(x: Float, y: Float): Float {
        val u = x.coerceIn(-1f, 1f)
        val v = y.coerceIn(-1f, 1f)
        val arc = sin(u * 1.16f) / sin(1.16f)
        val converge = 1f - amount * (0.08f + 0.065f * v * pitch)
        val vanishing = amount * yaw * 0.08f * (1f - u * u)
        return (u + (arc - u) * (0.62f * amount)) * converge + vanishing
    }

    fun y(x: Float, y: Float): Float {
        val u = x.coerceIn(-1f, 1f)
        val v = y.coerceIn(-1f, 1f)
        val shoulder = 1f - cos(u * 1.15f)
        val crease = shoulder * (0.18f + pitch * 0.12f) + u * yaw * 0.08f
        val compression = amount * (0.13f + shoulder * 0.30f - yaw * u * 0.06f)
        return v * (1f - compression) + crease.coerceIn(-compression, compression) * amount
    }

    fun shade(x: Float): Float = amount * (abs(x) * 0.10f + yaw * x * 0.055f).coerceIn(0f, 0.18f)
}
