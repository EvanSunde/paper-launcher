package app.atmos.ui.home

internal object ClockFit {
    fun rungs(max: Float, modeLimit: Float, requested: Float? = null): List<Float> {
        if (requested != null) return listOf(requested.coerceIn(0.01f, max.coerceAtLeast(0.01f)))
        val top = minOf(max, modeLimit).coerceAtLeast(0.01f)
        return listOf(1f, .87f, .74f, .61f, .48f).map { (top * it).coerceAtLeast(0.01f) }.distinct()
    }

    /** Choose the largest pose that gives up only a small amount of the best legibility score. */
    fun <T> choose(candidates: List<T>, scale: (T) -> Float, cost: (T) -> Float): T? {
        val bestCost = candidates.minOfOrNull(cost) ?: return null
        return candidates.asSequence().filter { cost(it) <= bestCost + 0.12f }
            .sortedWith(compareByDescending(scale).thenBy(cost)).firstOrNull()
    }
}
