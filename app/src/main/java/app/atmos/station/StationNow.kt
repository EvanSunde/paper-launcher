package app.atmos.station

/** Pure selection. A habit can break ties, but cannot outrank an imminent meeting. */
internal data class StationCandidate(
    val key: String,
    val module: Module,
    val urgency: Int,
    val rank: Float,
)

internal fun chooseStationNow(
    candidates: List<StationCandidate>,
    hidden: Set<Module>,
    habit: (Module) -> Float,
): StationCandidate? = candidates.asSequence().filterNot { it.module in hidden }.maxWithOrNull(
    compareBy<StationCandidate>(
        { it.urgency },
        { it.rank + habit(it.module).coerceIn(0f, 3f) * 0.16f },
        { it.key },
    ),
)
