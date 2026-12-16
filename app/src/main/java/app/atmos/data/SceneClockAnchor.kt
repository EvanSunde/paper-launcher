package app.atmos.data

/** A normalized point on the wallpaper crop, independent of the clock face and size. */
data class SceneClockAnchor(val u: Float, val v: Float, val overlap: Boolean = false) {
    fun x(width: Float, clockWidth: Float, margin: Float): Float =
        (u * width - clockWidth / 2f).coerceIn(margin, (width - margin - clockWidth).coerceAtLeast(margin))

    fun y(height: Float, clockHeight: Float, top: Float, bottom: Float): Float =
        (v * height - clockHeight / 2f).coerceIn(top, (bottom - clockHeight).coerceAtLeast(top))

    companion object {
        fun of(u: Float, v: Float, overlap: Boolean = false): SceneClockAnchor? =
            if (u.isFinite() && v.isFinite()) SceneClockAnchor(u.coerceIn(0f, 1f), v.coerceIn(0f, 1f), overlap) else null
    }
}
