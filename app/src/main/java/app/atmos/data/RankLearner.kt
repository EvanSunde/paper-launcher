package app.atmos.data

import org.json.JSONObject
import kotlin.math.exp
import kotlin.math.max

/**
 * A small online ranking model that learns how *you* choose between apps, on top of [UsageModel]'s
 * counted signals. It never leaves the phone and costs a few microseconds per launch.
 *
 * Each candidate app gets a logit:
 *
 *     shared weights · the seven counted signals (hour, after-app, recency, frequency, situation,
 *                      new notification, leading notification)
 *   + the app's own bias, on two timescales (a fast one that follows this week, a slow one for habits)
 *   + interactions: the app at this part of the day, on weekends, and with each active situation.
 *
 * Training is a softmax over what was on offer when you chose (a multinomial logistic regression,
 * one SGD step per launch). Apps that were suggested and passed over get pushed down by the same step:
 * that is the negative feedback. Biases and interactions decay, so old habits fade.
 *
 * It starts as a copy of the counted model (shared weights from its defaults, no biases) and is only
 * *used* once it has proven itself: every launch is first predicted, then learned from (prequential
 * evaluation), and the learned order takes over only while its hit rate beats the counted one.
 */
class RankLearner(defaults: FloatArray) {
    private val shared = FloatArray(SIGNALS) { defaults.getOrElse(it) { 0.2f } * SCALE }
    private val biasFast = HashMap<String, Float>()
    private val biasSlow = HashMap<String, Float>()
    private val inter = HashMap<String, Float>()

    /** Prequential top-[TOP] hit rates (exponential averages) and how many launches were judged. */
    var learnedHits = 0f; private set
    var countedHits = 0f; private set
    var judged = 0; private set
    var promoted = false; private set
    private var lastDecayDay = 0L

    class Candidate(val key: String, val signals: FloatArray, val baseline: Float)

    /** The context a choice is made in: part of day (0..5), weekend, and active situation features. */
    class Moment(val part: Int, val weekend: Boolean, val features: Collection<String>)

    private fun keys(app: String, m: Moment): List<String> = buildList {
        add("$app|p${m.part}")
        if (m.weekend) add("$app|we")
        m.features.forEach { add("$app|f:$it") }
    }

    fun logit(c: Candidate, m: Moment): Float {
        var z = 0f
        for (i in 0 until SIGNALS) z += shared[i] * c.signals[i]
        z += (biasFast[c.key] ?: 0f) + (biasSlow[c.key] ?: 0f)
        for (k in keys(c.key, m)) z += inter[k] ?: 0f
        return z
    }

    /** Orders [list] by the learned model, best first. */
    fun <T> order(list: List<T>, m: Moment, candidate: (T) -> Candidate): List<T> =
        list.map { it to logit(candidate(it), m) }.sortedByDescending { it.second }.map { it.first }

    /**
     * You opened [chosen] out of [offered]. First judge both models on it (did each have it in its top
     * [TOP]?), then take one learning step. [offered] must contain [chosen].
     */
    fun learn(chosen: String, offered: List<Candidate>, m: Moment, now: Long) {
        if (offered.size < 2 || offered.none { it.key == chosen }) return
        decay(now)
        // 1. Judge, before learning from this very launch.
        val byCounted = offered.sortedByDescending { it.baseline }.take(TOP).any { it.key == chosen }
        val logits = offered.map { logit(it, m) }
        val byLearned = offered.indices.sortedByDescending { logits[it] }.take(TOP).any { offered[it].key == chosen }
        val a = if (judged < 50) 1f / (judged + 1) else EMA
        learnedHits += a * ((if (byLearned) 1f else 0f) - learnedHits)
        countedHits += a * ((if (byCounted) 1f else 0f) - countedHits)
        judged++
        promoted = when {
            judged < MIN_JUDGED -> false
            promoted -> learnedHits >= countedHits - 0.01f
            else -> learnedHits >= countedHits + 0.015f
        }
        // 2. Learn: softmax gradient, y - p for each offered app.
        val top = logits.max()
        val e = logits.map { exp((it - top).toDouble()).toFloat() }
        val sum = e.sum()
        for ((j, c) in offered.withIndex()) {
            val g = (if (c.key == chosen) 1f else 0f) - e[j] / sum
            if (kotlin.math.abs(g) < 1e-4f) continue
            for (i in 0 until SIGNALS) shared[i] = (shared[i] + LR_SHARED * g * c.signals[i]).coerceIn(0f, 12f)
            biasFast[c.key] = ((biasFast[c.key] ?: 0f) + LR_FAST * g).coerceIn(-3f, 3f)
            biasSlow[c.key] = ((biasSlow[c.key] ?: 0f) * (1f - L2) + LR_SLOW * g).coerceIn(-3f, 3f)
            for (k in keys(c.key, m)) inter[k] = ((inter[k] ?: 0f) * (1f - L2) + LR_INTER * g).coerceIn(-3f, 3f)
        }
        if (inter.size > MAX_INTER) inter.entries.sortedBy { kotlin.math.abs(it.value) }.take(inter.size - MAX_INTER).forEach { inter.remove(it.key) }
    }

    private fun decay(now: Long) {
        val day = now / 86_400_000
        if (lastDecayDay == 0L) { lastDecayDay = day; return }
        val days = (day - lastDecayDay).toInt()
        if (days <= 0) return
        val fast = Math.pow(0.88, days.toDouble()).toFloat()
        val slow = Math.pow(0.995, days.toDouble()).toFloat()
        val mid = Math.pow(0.985, days.toDouble()).toFloat()
        biasFast.replaceAll { _, v -> v * fast }
        biasSlow.replaceAll { _, v -> v * slow }
        inter.replaceAll { _, v -> v * mid }
        biasFast.values.removeAll { kotlin.math.abs(it) < 0.01f }
        lastDecayDay = day
    }

    /** The strongest learned habits, for "What Paper knows": (app, where, strength). */
    fun habits(max: Int = 6): List<Triple<String, String, Float>> = inter.entries
        .filter { it.value > 0.25f }
        .sortedByDescending { it.value }
        .take(max)
        .map { (k, v) -> val (app, where) = k.split('|', limit = 2); Triple(app, where, v) }

    fun forget(app: String, where: String) { inter.remove("$app|$where") }

    /** Shared weights as shares, in the counted model's signal order. */
    fun sharedShares(): List<Float> { val s = max(shared.sum(), 1e-6f); return shared.map { it / s } }

    fun reset(defaults: FloatArray) {
        for (i in 0 until SIGNALS) shared[i] = defaults.getOrElse(i) { 0.2f } * SCALE
        biasFast.clear(); biasSlow.clear(); inter.clear()
        learnedHits = 0f; countedHits = 0f; judged = 0; promoted = false; lastDecayDay = 0L
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("shared", shared.joinToString(","))
        put("fast", JSONObject(biasFast.mapValues { it.value.toDouble() }))
        put("slow", JSONObject(biasSlow.mapValues { it.value.toDouble() }))
        put("inter", JSONObject(inter.mapValues { it.value.toDouble() }))
        put("learnedHits", learnedHits.toDouble()); put("countedHits", countedHits.toDouble())
        put("judged", judged); put("promoted", promoted); put("decayDay", lastDecayDay)
    }

    fun load(o: JSONObject) {
        o.optString("shared").split(",").mapNotNull { it.toFloatOrNull() }.takeIf { it.size == SIGNALS }?.forEachIndexed { i, v -> shared[i] = v }
        fun map(name: String, into: HashMap<String, Float>) = o.optJSONObject(name)?.let { m -> m.keys().forEach { k -> into[k] = m.getDouble(k).toFloat() } }
        map("fast", biasFast); map("slow", biasSlow); map("inter", inter)
        learnedHits = o.optDouble("learnedHits", 0.0).toFloat(); countedHits = o.optDouble("countedHits", 0.0).toFloat()
        judged = o.optInt("judged"); promoted = o.optBoolean("promoted"); lastDecayDay = o.optLong("decayDay")
    }

    companion object {
        const val SIGNALS = 7
        const val TOP = 5
        const val MIN_JUDGED = 40
        /** Counted signals are probabilities around 0..0.5; scale them into logit range. */
        private const val SCALE = 8f
        private const val EMA = 0.02f
        private const val LR_SHARED = 0.25f
        private const val LR_FAST = 0.30f
        private const val LR_SLOW = 0.06f
        private const val LR_INTER = 0.10f
        private const val L2 = 0.002f
        private const val MAX_INTER = 1500

        /** Six parts of the day: night, early, morning, midday, afternoon, evening. */
        fun partOfDay(hour: Int): Int = when (hour) { in 0..4 -> 0; in 5..7 -> 1; in 8..11 -> 2; in 12..14 -> 3; in 15..18 -> 4; else -> 5 }
    }
}
