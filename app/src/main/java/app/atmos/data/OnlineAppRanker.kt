package app.atmos.data

import kotlin.math.exp

/** Secondary ordering only. Callers own eligibility, user pins and actual view exposure. */
internal class OnlineAppRanker {
    data class Candidate(val key: String, val baseline: Float, val features: FloatArray)
    data class Snapshot(
        val weights: List<Float>, val pairs: Int, val evaluated: Int,
        val baselineMrrSum: Double, val candidateMrrSum: Double,
        val baselineTop1: Int, val candidateTop1: Int,
    )
    private data class Exposure(
        val id: Long, val surface: String, val time: Long, val candidates: List<Candidate>,
        val baselineOrder: List<String>, val candidateOrder: List<String>,
    )

    private val weights = FloatArray(FEATURES)
    private var pairs = 0
    private var evaluated = 0
    private var baselineMrrSum = 0.0
    private var candidateMrrSum = 0.0
    private var baselineTop1 = 0
    private var candidateTop1 = 0
    private var exposure: Exposure? = null
    private var nextId = 0L

    /** The same unchanged visible set is the same impression; do not extend its expiry. */
    fun expose(surface: String, now: Long, candidates: List<Candidate>): Long {
        val valid = candidates.asSequence().filter {
            it.key.isNotEmpty() && it.baseline.isFinite() && valid(it.features)
        }.distinctBy { it.key }.take(MAX_CANDIDATES).map {
            it.copy(features = FloatArray(FEATURES) { i -> it.features[i].coerceIn(0f, 1f) })
        }.toList()
        val previous = exposure
        if (previous != null && previous.surface == surface && now - previous.time in 0..TTL &&
            previous.candidates.map { it.key } == valid.map { it.key }
        ) return previous.id
        val id = ++nextId
        exposure = if (valid.isEmpty()) null else Exposure(id, surface, now, valid,
            order(valid) { it.baseline }, order(valid) { it.baseline + correction(it.features) })
        return id
    }

    fun clearExposure(surface: String? = null) {
        if (surface == null || exposure?.surface == surface) exposure = null
    }

    /** Log both rankings from before this click, then perform one averaged SGD update. */
    fun accept(surface: String, key: String, now: Long, exposureId: Long? = null): Boolean {
        val seen = exposure ?: return false
        if (seen.surface != surface || (exposureId != null && seen.id != exposureId)) return false
        exposure = null
        if (now - seen.time !in 0..TTL) return false
        val winner = seen.candidates.firstOrNull { it.key == key } ?: return false
        val rivals = seen.candidates.filter { it.key != key && !it.features.contentEquals(winner.features) }
            .sortedWith(compareByDescending<Candidate> { it.baseline }.thenBy { it.key }).take(MAX_PAIRS_PER_CLICK)
        if (seen.candidates.size < 2) return false
        // Warmup and identical feature choices are still observable comparisons. They
        // must not be deleted post hoc based on whether the click yielded a gradient.
        if (evaluated < MAX_COUNT) {
            val b = seen.baselineOrder.indexOf(key) + 1
            val c = seen.candidateOrder.indexOf(key) + 1
            evaluated++
            baselineMrrSum += 1.0 / b
            candidateMrrSum += 1.0 / c
            if (b == 1) baselineTop1++
            if (c == 1) candidateTop1++
        }
        if (rivals.isEmpty()) return true
        val gradient = FloatArray(FEATURES)
        for (rival in rivals) {
            val delta = FloatArray(FEATURES) { winner.features[it] - rival.features[it] }
            val margin = dot(delta)
            val scale = 1f / (1f + exp(margin))
            for (i in gradient.indices) gradient[i] += delta[i] * scale
        }
        for (i in weights.indices) {
            weights[i] = (weights[i] + RATE * (gradient[i] / rivals.size - L2 * weights[i]))
                .coerceIn(-WEIGHT_CAP, WEIGHT_CAP)
        }
        pairs = (pairs + rivals.size).coerceAtMost(MAX_COUNT)
        return true
    }

    fun correction(features: FloatArray): Float {
        if (pairs < WARMUP || !valid(features)) return 0f
        val trust = ((pairs - WARMUP + 1) / 40f).coerceIn(0f, 1f)
        var score = 0f
        for (i in weights.indices) score += weights[i] * features[i].coerceIn(0f, 1f)
        return trust * (score * LOGIT_SCALE).coerceIn(-CORRECTION_CAP, CORRECTION_CAP)
    }

    /**
     * Conservative product guard, not a statistical significance claim. These are
     * pre-click comparisons on the same observed impressions, not randomised traffic.
     * The shadow candidate and learner stay active irrespective of this guard.
     */
    fun hasOrderingEvidence(): Boolean =
        pairs >= WARMUP && evaluated >= MIN_ORDERING_COMPARISONS &&
            candidateMrrSum - baselineMrrSum >= evaluated * MIN_MRR_LIFT &&
            candidateTop1 - baselineTop1 >= evaluated * MIN_TOP1_LIFT

    fun snapshot() = Snapshot(weights.toList(), pairs, evaluated, baselineMrrSum, candidateMrrSum, baselineTop1, candidateTop1)

    /** Reject malformed state atomically. No exposure or individual launch is persisted. */
    fun restore(snapshot: Snapshot): Boolean {
        if (snapshot.weights.size != FEATURES || snapshot.weights.any { !it.isFinite() || it !in -WEIGHT_CAP..WEIGHT_CAP } ||
            snapshot.pairs !in 0..MAX_COUNT || snapshot.evaluated !in 0..MAX_COUNT ||
            snapshot.pairs > snapshot.evaluated * MAX_PAIRS_PER_CLICK ||
            !validMetrics(snapshot.evaluated, snapshot.baselineTop1, snapshot.baselineMrrSum) ||
            !validMetrics(snapshot.evaluated, snapshot.candidateTop1, snapshot.candidateMrrSum)
        ) return false
        snapshot.weights.forEachIndexed { i, weight -> weights[i] = weight }
        pairs = snapshot.pairs
        evaluated = snapshot.evaluated
        baselineMrrSum = snapshot.baselineMrrSum
        candidateMrrSum = snapshot.candidateMrrSum
        baselineTop1 = snapshot.baselineTop1
        candidateTop1 = snapshot.candidateTop1
        clearExposure()
        return true
    }

    fun reset() { restore(Snapshot(List(FEATURES) { 0f }, 0, 0, 0.0, 0.0, 0, 0)) }

    private fun valid(v: FloatArray) = v.size == FEATURES && v.all { it.isFinite() }
    private fun validMetrics(n: Int, top1: Int, mrr: Double) =
        top1 in 0..n && mrr.isFinite() && mrr in top1.toDouble()..n.toDouble()
    private fun dot(v: FloatArray): Float = weights.indices.fold(0f) { sum, i -> sum + weights[i] * v[i] }
    private fun order(candidates: List<Candidate>, score: (Candidate) -> Float): List<String> =
        candidates.sortedWith(compareByDescending<Candidate>(score).thenBy { it.key }).map { it.key }

    companion object {
        private const val FEATURES = 7
        private const val MAX_CANDIDATES = 8
        private const val MAX_PAIRS_PER_CLICK = 4
        private const val TTL = 120_000L
        private const val MAX_COUNT = 1_000_000
        private const val WARMUP = 40
        private const val MIN_ORDERING_COMPARISONS = 80
        private const val MIN_MRR_LIFT = 0.015
        private const val MIN_TOP1_LIFT = 0.02
        private const val RATE = 0.14f
        private const val L2 = 0.035f
        private const val WEIGHT_CAP = 1.8f
        private const val LOGIT_SCALE = 0.03f
        private const val CORRECTION_CAP = 0.04f
    }
}
