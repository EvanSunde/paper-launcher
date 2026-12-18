package app.atmos.ui.home

import kotlin.math.exp

internal object GlanceRelevance {
    private const val MINUTE = 60_000L

    fun codeIsFresh(now: Long, posted: Long): Boolean = now - posted in 0 until 10 * MINUTE

    fun canJoin(now: Long, begin: Long, end: Long): Boolean =
        now < end && now >= begin - 10 * MINUTE

    fun directionsUseful(now: Long, begin: Long, end: Long): Boolean =
        now < end && now >= begin - 90 * MINUTE

    fun eventInProgress(now: Long, begin: Long, end: Long, joinable: Boolean): Float {
        val min = (now - begin).coerceAtLeast(0L) / MINUTE.toFloat()
        val remaining = ((end - now) / (12f * MINUTE)).coerceIn(0f, 1f)
        return if (joinable) (0.30f + 0.50f * exp(-min / 12f)) * (0.55f + 0.45f * remaining)
        else 0.27f * exp(-min / 49f)
    }

    /** An extra generic Open/Settings button doesn't make this item more pressing. */
    fun actionBoost(hasDirectAction: Boolean): Float = if (hasDirectAction) 1.11f else 1f
}
