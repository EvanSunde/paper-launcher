package app.atmos.data

import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.exp
import kotlin.math.pow

/** A learned action worth offering now: an app shortcut, why, and how sure Atmos is. */
@Immutable
data class ActionSuggestion(
    val appKey: String, val shortcutId: String, val label: String, val reason: String, val confidence: Float,
) {
    val id: String get() = "$appKey|$shortcutId"
}

/**
 * Learns which app shortcuts ("Scan QR", "New tab", "Message Mom") you start, and when: the time of day
 * (half-hour bins, smoothed), weekday or weekend, and the location-free signals of [ContextEngine]
 * (headphones, charging, car audio, a meeting, Do Not Disturb, the situation). Updated only when a
 * shortcut is started; nothing runs in the background. Suggestions appear only past [threshold].
 */
class ActionPredictor(private val prefs: SharedPreferences? = null) {
    private class Stat(
        val appKey: String, val shortcutId: String, var label: String,
        var total: Float = 0f, val bins: FloatArray = FloatArray(BINS), val days: FloatArray = FloatArray(2),
        val feats: HashMap<String, Float> = HashMap(), var last: Long = 0L,
        val previous: HashMap<String, Float> = HashMap(),
    )

    private val stats = LinkedHashMap<String, Stat>()
    private val blocked = HashSet<String>()
    private var lastDecayDay = 0L

    init { load() }

    /** A shortcut was started (from search, an app's menu, or a suggestion). */
    @Synchronized
    fun record(appKey: String, shortcutId: String, label: String, features: Set<String>, now: Long = System.currentTimeMillis(), priorApp: String? = null) {
        decay(now)
        val id = "$appKey|$shortcutId"
        val s = stats.getOrPut(id) { Stat(appKey, shortcutId, label) }
        s.label = label
        s.total += 1f
        s.bins[bin(now)] += 1f
        s.days[if (weekend(now)) 1 else 0] += 1f
        features.filter { tracked(it) }.forEach { f -> s.feats[f] = (s.feats[f] ?: 0f) + 1f }
        priorApp?.takeIf { it.isNotBlank() && it != appKey }?.let { previous ->
            s.previous[previous] = (s.previous[previous] ?: 0f) + 1f
            if (s.previous.size > 8) s.previous.minByOrNull { it.value }?.let { s.previous.remove(it.key) }
        }
        s.last = now
        if (stats.size > MAX_ACTIONS) stats.values.minByOrNull { it.total }?.let { stats.remove("${it.appKey}|${it.shortcutId}") }
        save()
    }

    /** The best actions for now, most confident first; empty unless something clearly fits. */
    @Synchronized
    fun predict(features: Set<String>, now: Long = System.currentTimeMillis(), max: Int = 2, threshold: Float = THRESHOLD, priorApp: String? = null, excludedApps: Set<String> = emptySet()): List<ActionSuggestion> {
        decay(now)
        return stats.values.asSequence()
            .filter { it.appKey !in excludedApps && "${it.appKey}|${it.shortcutId}" !in blocked }
            .mapNotNull { s -> score(s, features, now, priorApp)?.takeIf { it.confidence >= threshold } }
            .sortedWith(compareByDescending<ActionSuggestion> { it.confidence }.thenBy { it.id })
            .take(max.coerceAtLeast(0)).toList()
    }

    /** "Don't suggest this": the action is never offered again (until learning is reset). */
    @Synchronized
    fun block(id: String) { blocked += id; save() }

    @Synchronized
    fun reset() { stats.clear(); blocked.clear(); save() }

    @Synchronized
    fun size() = stats.size

    private fun score(s: Stat, features: Set<String>, now: Long, priorApp: String?): ActionSuggestion? {
        if (s.total < MIN_EVIDENCE) return null
        val support = s.total / (s.total + 2f)
        // Time: launches near this time of day, with a 45-minute kernel that wraps around midnight.
        val pos = minuteOfDay(now) / 30f
        var near = 0f
        for (b in 0 until BINS) {
            var d = kotlin.math.abs(b + 0.5f - pos)
            d = minOf(d, BINS - d)
            near += s.bins[b] * exp(-(d * d) / (2f * 1.5f * 1.5f))
        }
        val timeFit = (near / s.total).coerceIn(0f, 1f)
        // Day: weekday-only habits fade at weekends (and the reverse), relative to how many days each has.
        val we = weekend(now)
        val prior = if (we) 2f / 7f else 5f / 7f
        val dayShare = (s.days[if (we) 1 else 0] + 0.25f) / (s.total + 0.5f)
        val dayFit = (dayShare / prior).coerceIn(0f, 1f)
        // Context: a strong association that holds now can carry it; one that is missing now holds it back.
        var ctxFit = 0f
        var ctxReason: String? = null
        var missing = 1f
        s.feats.forEach { (f, c) ->
            val assoc = (c / s.total).coerceIn(0f, 1f)
            if (f in features) {
                if (assoc >= 0.6f && assoc > ctxFit) { ctxFit = assoc; ctxReason = reasonFor(f) }
            } else if (assoc > 0.2f) missing *= 1f - 0.75f * (assoc - 0.2f) / 0.8f
        }
        val sequenceCount = if (priorApp == null) 0f else s.previous[priorApp] ?: 0f
        val sequenceFit = (sequenceCount / s.total).takeIf { sequenceCount >= 2.7f && it >= 0.68f }
            ?.coerceIn(0f, 1f)?.times(0.88f) ?: 0f
        val relevance = maxOf(timeFit, ctxFit * 0.95f, sequenceFit)
        val confidence = (support * relevance * dayFit * missing).coerceIn(0f, 1f)
        val reason = when {
            sequenceFit > maxOf(timeFit, ctxFit * 0.95f) -> "Often after your last app"
            ctxReason != null && ctxFit * 0.95f >= timeFit -> ctxReason!!
            dayFit >= 0.9f && s.days[1] > s.days[0] * 2f && we -> "Usually on weekends around now"
            else -> "Usually around now"
        }
        return ActionSuggestion(s.appKey, s.shortcutId, s.label, reason, confidence)
    }

    private fun decay(now: Long) {
        val day = now / 86_400_000L
        if (lastDecayDay == 0L) { lastDecayDay = day; return }
        val days = (day - lastDecayDay).coerceIn(0L, 365L).toInt()
        if (days == 0) return
        val k = 0.98f.pow(days)
        stats.values.forEach { s ->
            s.total *= k
            for (i in s.bins.indices) s.bins[i] *= k
            for (i in s.days.indices) s.days[i] *= k
            s.feats.keys.toList().forEach { f -> s.feats[f] = s.feats.getValue(f) * k }
            s.previous.replaceAll { _, count -> count * k }
            s.previous.values.removeAll { it < 0.1f }
        }
        stats.values.removeAll { it.total < 0.3f }
        lastDecayDay = day
    }

    private fun save() {
        val p = prefs ?: return
        val arr = JSONArray()
        stats.values.forEach { s ->
            arr.put(JSONObject().put("a", s.appKey).put("s", s.shortcutId).put("l", s.label).put("t", s.total.toDouble()).put("last", s.last)
                .put("b", JSONArray(s.bins.map { it.toDouble() })).put("d", JSONArray(s.days.map { it.toDouble() }))
                .put("f", JSONObject().apply { s.feats.forEach { (k, v) -> put(k, v.toDouble()) } })
                .put("priorApp", JSONObject().apply { s.previous.forEach { (k, v) -> put(k, v.toDouble()) } }))
        }
        p.edit().putString("model", JSONObject().put("stats", arr).put("blocked", JSONArray(blocked.toList())).put("day", lastDecayDay).toString()).apply()
    }

    private fun load() {
        val raw = prefs?.getString("model", null) ?: return
        runCatching {
            val o = JSONObject(raw)
            lastDecayDay = o.optLong("day")
            o.optJSONArray("blocked")?.let { b -> for (i in 0 until b.length()) blocked += b.getString(i) }
            val arr = o.optJSONArray("stats") ?: return@runCatching
            for (i in 0 until arr.length()) {
                val j = arr.getJSONObject(i)
                val bins = j.getJSONArray("b"); val days = j.getJSONArray("d"); val f = j.getJSONObject("f")
                val s = Stat(j.getString("a"), j.getString("s"), j.getString("l"), j.getDouble("t").toFloat(),
                    FloatArray(BINS) { bins.optDouble(it, 0.0).toFloat() }, FloatArray(2) { days.optDouble(it, 0.0).toFloat() },
                    HashMap<String, Float>().apply { f.keys().forEach { k -> put(k, f.getDouble(k).toFloat()) } }, j.optLong("last"))
                j.optJSONObject("priorApp")?.let { previous ->
                    previous.keys().asSequence().take(8).forEach { k ->
                        val v = previous.optDouble(k, Double.NaN).toFloat()
                        if (v.isFinite() && v > 0f && v <= s.total) s.previous[k] = v
                    }
                }
                stats["${s.appKey}|${s.shortcutId}"] = s
            }
        }
    }

    companion object {
        const val THRESHOLD = 0.45f
        const val MIN_EVIDENCE = 2.5f
        private const val BINS = 48
        private const val MAX_ACTIONS = 60
        private val TRACKED = setOf("headphones", "charging", "car", "meeting", "dnd")

        private fun tracked(f: String) = f in TRACKED || f.startsWith("ctx:")

        internal fun reasonFor(f: String): String = when (f) {
            "headphones" -> "With headphones"
            "charging" -> "While charging"
            "car" -> "In the car"
            "meeting" -> "During meetings"
            "dnd" -> "In Do Not Disturb"
            else -> "Often during ${f.removePrefix("ctx:").lowercase()}"
        }

        private fun cal(now: Long) = Calendar.getInstance().apply { timeInMillis = now }
        private fun minuteOfDay(now: Long) = cal(now).let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
        private fun bin(now: Long) = (minuteOfDay(now) / 30).coerceIn(0, BINS - 1)
        private fun weekend(now: Long) = cal(now).get(Calendar.DAY_OF_WEEK).let { it == Calendar.SATURDAY || it == Calendar.SUNDAY }
    }
}


/** Success feedback belongs to accepted launches, not stale/disabled shortcut attempts. */
internal inline fun afterShortcutLaunch(launch: () -> Boolean, onSuccess: () -> Unit) {
    if (launch()) onSuccess()
}
