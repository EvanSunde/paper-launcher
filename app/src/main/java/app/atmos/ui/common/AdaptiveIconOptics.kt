package app.atmos.ui.common

internal data class AdaptiveIconOptics(val lightInk: Boolean, val tintWeight: Float, val useBrand: Boolean)

internal fun adaptiveIconOptics(luma: Float?, detail: Float?, hasBrand: Boolean): AdaptiveIconOptics {
    val b = luma?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: .32f
    val d = detail?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: .25f
    // Black meets a stronger contrast floor than white on mid-light scenes.
    return AdaptiveIconOptics(b < .18f, (.24f - d * .20f).coerceAtLeast(.04f),
        hasBrand && d < .34f && (b < .38f || b > .65f))
}
