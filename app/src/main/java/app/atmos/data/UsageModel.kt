package app.atmos.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import kotlin.math.exp

/**
 * On-phone prediction. Every app gets a score from seven signals:
 *
 * - **hour**: how often you open it around this time, on this kind of day (weekdays and weekends are
 *   learned apart, blended with all days while a kind of day has little history);
 * - **next**: how often you open it after the app you just left;
 * - **recency** and **frequency**;
 * - **context**: how strongly it goes with what is true now (headphones, car, a meeting, a situation);
 * - **fresh**: it just sent a notification you tend to act on;
 * - **cue**: a notification that usually *leads* you to it (a sign-in email to the authenticator, a
 *   finished download to Files, a payment message to the bank app), learned from what you open within
 *   15 minutes of each kind of notification.
 *
 * The weights of those signals are not fixed: they are learned for you. Each time you open an app at a
 * return Home, the signals that ranked it above the ones you skipped gain weight and the others lose a
 * little, so for one person the hour matters most and for another the app they just left.
 *
 * Counts decay by 2% a day so habits can change. Everything stays in one small local file.
 */
class UsageModel(context: Context, private val scope: CoroutineScope) {
    /** Maps a package to an app key; set by the app graph. */
    var keyForPackage: (String) -> String? = { null }
    private val recentAtmos = ArrayDeque<Pair<String, Long>>()
    private var lastImport = 0L
    private val file = File(context.filesDir, "usage-model.json")
    private val hourly = HashMap<String, FloatArray>()
    private val transitions = HashMap<String, HashMap<String, Float>>()
    private val lastUsed = HashMap<String, Long>()
    private val totals = HashMap<String, Float>()
    /** feature -> app -> count: launches seen with that context feature active. */
    private val contextCounts = HashMap<String, HashMap<String, Float>>()
    /** app -> times it was suggested at a return home and something else was opened instead. */
    private val ignored = HashMap<String, Float>()
    private var lastShown: Set<String> = emptySet()
    private var lastKey: String? = null
    private var lastTime = 0L
    private var lastDecayDay = 0L
    private var saveJob: Job? = null
    /** app -> 48 hourly counts: [0, 24) weekdays, [24, 48) weekends. */
    private val hourlyDay = HashMap<String, FloatArray>()
    /** Learned signal weights: hour, next, recency, frequency, context, fresh, cue. */
    private val weights = floatArrayOf(0.34f, 0.24f, 0.12f, 0.12f, 0.18f, 0.25f, 0.30f)
    private var lastScores: Map<String, Score> = emptyMap()
    /** Notification triggers: trigger -> how many times seen; trigger -> app -> times followed by it. */
    private val triggerSeen = HashMap<String, Float>()
    private val triggerFollow = HashMap<String, HashMap<String, Float>>()
    /** Recent notifications: (triggers, source app key, time). */
    private val recentNotes = ArrayDeque<Triple<List<String>, String?, Long>>()

    init { scope.launch(Dispatchers.IO) { load() } }

    /** A launch made through Atmos. Remembered briefly so the usage-history import does not count it twice. */
    @Synchronized
    fun recordLaunch(key: String, now: Long = System.currentTimeMillis(), features: Set<String> = emptySet()) {
        learnWeights(key)
        recentAtmos.addLast(key to now); while (recentAtmos.size > 200) recentAtmos.removeFirst()
        count(key, now)
        features.forEach { f -> val row = contextCounts.getOrPut(f) { HashMap() }; row[key] = (row[key] ?: 0f) + 1f }
        // Suggestions you saw and skipped count a little against them; the one you chose recovers.
        lastShown.filter { it != key }.forEach { ignored[it] = ((ignored[it] ?: 0f) + 0.3f).coerceAtMost(6f) }
        ignored[key] = ((ignored[key] ?: 0f) - 1f).coerceAtLeast(0f)
        lastShown = emptySet()
    }

    /**
     * Personal weights: the app you opened against the suggestions you skipped. Signals that favoured
     * your choice gain a little, signals that favoured the skipped ones lose a little (bounded, so no
     * signal ever dies out completely).
     */
    private fun learnWeights(chosen: String) {
        val c = lastScores[chosen] ?: return
        val others = lastShown.filter { it != chosen }.mapNotNull { lastScores[it] }
        if (others.isEmpty()) return
        fun v(x: Score) = floatArrayOf(x.hour, x.next, x.recency, x.freq, x.ctx, x.fresh, x.cue)
        val vc = v(c)
        val vo = FloatArray(7).also { m -> others.forEach { o -> v(o).forEachIndexed { i, f -> m[i] += f / others.size } } }
        val rate = 0.06f
        for (i in 0..6) weights[i] = (weights[i] * kotlin.math.exp(rate * (vc[i] - vo[i]) * 4f)).coerceIn(0.04f, 0.8f)
        // Keep the total where it was, so scores stay comparable over time.
        val sum = weights.sum(); for (i in 0..6) weights[i] *= 1.55f / sum
    }

    /** The current personal weights, for "What Atmos knows". */
    @Synchronized
    fun weightsDescription(): List<Pair<String, Float>> =
        listOf("Time of day", "App you just left", "Recently used", "Most used", "Situation", "New notification", "Notification that leads to it").zip(weights.map { it / weights.sum() })

    /**
     * A notification arrived. [kinds] say what it is about ("download", "signin", "payment"...); with
     * the app that sent it they become triggers, and what you open in the next 15 minutes is credited
     * to them.
     */
    @Synchronized
    fun noteNotification(pkg: String, kinds: Set<String>, now: Long = System.currentTimeMillis()) {
        val src = keyForPackage(pkg)
        val triggers = buildList { src?.let { add("app:$it") }; kinds.forEach { add("kind:$it") } }
        if (triggers.isEmpty()) return
        // The same app posting again within two minutes is the same event.
        if (recentNotes.any { it.second == src && now - it.third < 120_000 && it.first.toSet() == triggers.toSet() }) return
        triggers.forEach { triggerSeen[it] = (triggerSeen[it] ?: 0f) + 1f }
        recentNotes.addLast(Triple(triggers, src, now))
        while (recentNotes.size > 40) recentNotes.removeFirst()
        scheduleSave()
    }

    private fun creditTriggers(key: String, now: Long) {
        val credited = HashSet<String>()
        for ((triggers, src, t) in recentNotes) {
            if (now - t > 15 * 60_000 || now < t || src == key) continue
            val w = if (now - t < 3 * 60_000) 1f else 0.6f
            for (tr in triggers) if (credited.add(tr)) {
                val row = triggerFollow.getOrPut(tr) { HashMap() }
                row[key] = (row[key] ?: 0f) + w
            }
        }
    }

    /** Apps that notifications of the last 15 minutes usually lead to: key -> (strength 0..1, trigger). */
    private fun cues(now: Long): Map<String, Pair<Float, String>> {
        val out = HashMap<String, Pair<Float, String>>()
        for ((triggers, src, t) in recentNotes) {
            if (now - t > 15 * 60_000) continue
            val fade = 1f - (now - t) / (15 * 60_000f) * 0.5f
            for (tr in triggers) {
                val seen = triggerSeen[tr] ?: continue
                triggerFollow[tr]?.forEach { (app, n) ->
                    if (app == src || n < 2f) return@forEach
                    val p = (n / (seen + 1f)).coerceAtMost(1f) * fade
                    if (p >= 0.2f && p > (out[app]?.first ?: 0f)) out[app] = p to tr
                }
            }
        }
        return out
    }

    /** What notifications lead to, strongest first: (trigger, app key, share of times). */
    @Synchronized
    fun learnedTriggers(max: Int = 8): List<Triple<String, String, Float>> =
        triggerFollow.flatMap { (tr, row) -> row.filter { it.value >= 2f }.map { (app, n) -> Triple(tr, app, (n / ((triggerSeen[tr] ?: n) + 1f)).coerceAtMost(1f)) } }
            .filter { it.third >= 0.2f }.sortedByDescending { it.third }.take(max)

    @Synchronized
    fun forgetTrigger(trigger: String, app: String) { triggerFollow[trigger]?.remove(app); scheduleSave() }

    /** The apps shown in the dock and Next up at this return home. */
    @Synchronized
    fun shown(keys: Collection<String>) { lastShown = keys.toSet() }

    /**
     * Imports app sessions from Android's usage history (needs "Usage access"), so apps opened from
     * notifications or other places count too. Incremental: only events since the last import.
     */
    fun importHistory(ctx: Context): Boolean {
        if (!UsageAccess.granted(ctx)) return false
        val usm = ctx.getSystemService(android.app.usage.UsageStatsManager::class.java) ?: return false
        val now = System.currentTimeMillis()
        val from = synchronized(this) { maxOf(lastImport, now - 14L * 86_400_000L) }
        val events = runCatching { usm.queryEvents(from, now) }.getOrNull() ?: return false
        val e = android.app.usage.UsageEvents.Event()
        val lastSeen = HashMap<String, Long>()
        val own = ctx.packageName
        val launches = ArrayList<Pair<String, Long>>()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType != android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED) continue
            val pkg = e.packageName ?: continue
            if (pkg == own) continue
            val t = e.timeStamp
            // A new session only: resumes of the same app within a minute are the same visit.
            if (t - (lastSeen[pkg] ?: 0L) < 60_000) { lastSeen[pkg] = t; continue }
            lastSeen[pkg] = t
            val key = keyForPackage(pkg) ?: continue
            launches += key to t
        }
        synchronized(this) {
            for ((key, t) in launches) {
                if (recentAtmos.any { it.first == key && kotlin.math.abs(it.second - t) < 10_000 }) continue
                count(key, t)
            }
            lastImport = now
        }
        if (launches.isNotEmpty()) scheduleSave()
        return launches.isNotEmpty()
    }

    @Synchronized
    private fun count(key: String, now: Long) {
        decayIfNeeded(now)
        val h = hourOf(now)
        hourly.getOrPut(key) { FloatArray(24) }[h] += 1f
        hourlyDay.getOrPut(key) { FloatArray(48) }[h + if (weekend(now)) 24 else 0] += 1f
        creditTriggers(key, now)
        totals[key] = (totals[key] ?: 0f) + 1f
        val prev = lastKey
        if (prev != null && prev != key && now - lastTime < 20 * 60_000) {
            val row = transitions.getOrPut(prev) { HashMap() }
            row[key] = (row[key] ?: 0f) + 1f
        }
        lastUsed[key] = now
        lastKey = key
        lastTime = now
        scheduleSave()
    }

    @Synchronized
    fun lastImportTime() = lastImport

    @Synchronized
    fun hasHistory(): Boolean = totals.isNotEmpty()

    /** How often each app was opened (decayed), for the drawer's "Most used" order. */
    @Synchronized fun launchCounts(): Map<String, Float> = HashMap(totals)

    /** Forgets everything learned. */
    @Synchronized
    fun reset() {
        hourly.clear(); transitions.clear(); lastUsed.clear(); totals.clear(); contextCounts.clear(); ignored.clear()
        hourlyDay.clear(); triggerSeen.clear(); triggerFollow.clear(); recentNotes.clear()
        floatArrayOf(0.34f, 0.24f, 0.12f, 0.12f, 0.18f, 0.25f, 0.30f).copyInto(weights)
        lastKey = null; lastTime = 0L
        file.delete()
    }

    /** Ranks [candidates] (app keys) best-first. */
    @Synchronized
    fun rank(
        candidates: Collection<String>, now: Long = System.currentTimeMillis(),
        features: Set<String> = emptySet(), fresh: Map<String, Float> = emptyMap(),
    ): List<String> = scores(candidates, now, features, fresh).map { it.key }

    /** Per-app score parts: hour, sequence, recency, frequency, context, fresh notification. */
    class Score(val key: String, val total: Float, val hour: Float, val next: Float, val recency: Float, val freq: Float, val ctx: Float, val ctxFeature: String?, val fresh: Float, val cue: Float = 0f, val cueTrigger: String? = null)

    @Synchronized
    fun scores(candidates: Collection<String>, now: Long, features: Set<String>, fresh: Map<String, Float>): List<Score> {
        if (totals.isEmpty() && fresh.isEmpty()) return emptyList()
        val h = hourOf(now)
        val off = if (weekend(now)) 24 else 0
        // This kind of day counts more as it builds up history; all days fill in meanwhile.
        val dayTotal = hourlyDay.values.sumOf { a -> (off until off + 24).sumOf { a[it].toDouble() } }.toFloat()
        val dayShare = (dayTotal / (dayTotal + 40f)).coerceIn(0f, 0.75f)
        fun window(key: String): Float {
            val a = hourly[key] ?: return 0f
            val all = a[h] + 0.5f * (a[(h + 23) % 24] + a[(h + 1) % 24])
            val d = hourlyDay[key] ?: return all
            val day = d[off + h] + 0.5f * (d[off + (h + 23) % 24] + d[off + (h + 1) % 24])
            return all * (1f - dayShare) + day * dayShare * 2.4f
        }
        val cueMap = cues(now)
        val windowSum = candidates.sumOf { window(it).toDouble() }.toFloat().coerceAtLeast(1f)
        val totalSum = totals.values.sum().coerceAtLeast(1f)
        val prevRow = lastKey?.takeIf { now - lastTime < 20 * 60_000 }?.let { transitions[it] }
        val prevSum = prevRow?.values?.sum()?.coerceAtLeast(1f) ?: 1f
        val activeRows = features.mapNotNull { f -> contextCounts[f]?.let { f to it } }
        return candidates.map { key ->
            val pHour = window(key) / windowSum
            val pNext = (prevRow?.get(key) ?: 0f) / prevSum
            val rec = lastUsed[key]?.let { exp(-(now - it) / (6.0 * 3_600_000)).toFloat() } ?: 0f
            val freq = (totals[key] ?: 0f) / totalSum
            // Context: how strongly this app goes with what is true right now (headphones, car, a meeting...).
            var ctx = 0f; var ctxF: String? = null
            for ((f, row) in activeRows) {
                val sum = row.values.sum().coerceAtLeast(1f)
                val p = (row[key] ?: 0f) / sum
                if (p > ctx) { ctx = p; ctxF = f }
            }
            val fr = fresh[key] ?: 0f
            val cue = cueMap[key]
            val penalty = 1f / (1f + 0.15f * (ignored[key] ?: 0f))
            val w = weights
            val total = (w[0] * pHour + w[1] * pNext + w[2] * rec + w[3] * freq + w[4] * ctx + w[5] * fr + w[6] * (cue?.first ?: 0f)) * penalty
            Score(key, total, pHour, pNext, rec, freq, ctx, ctxF, fr, cue?.first ?: 0f, cue?.second)
        }.filter { it.total > 0f }.sortedByDescending { it.total }.also { list ->
            if (candidates.size > 1) lastScores = list.associateBy { it.key }
        }
    }

    /** "Why this?": the strongest reason this app is suggested now, in plain words. */
    @Synchronized
    fun explain(key: String, label: (String) -> String, features: Set<String>, fresh: Map<String, Float>): String {
        val s = scores(listOf(key), System.currentTimeMillis(), features, fresh).firstOrNull() ?: return "You pinned it, or it is a common first app"
        val prev = lastKey?.takeIf { it != key }
        val w = weights
        fun trigger(t: String?): String = when {
            t == null -> "a notification"
            t.startsWith("app:") -> "${label(t.removePrefix("app:"))} notification"
            else -> TRIGGER_WORDS[t.removePrefix("kind:")] ?: "notification"
        }
        val reasons = listOf(
            s.cue * w[6] to "You usually open it after a ${trigger(s.cueTrigger)}",
            s.fresh * w[5] to "It has a new notification",
            s.next * w[1] to "You often open it after ${prev?.let(label) ?: "the last app"}",
            s.hour * w[0] to (if (weekend(System.currentTimeMillis())) "You often open it around this time at weekends" else "You often open it around this time"),
            s.ctx * w[4] to when (s.ctxFeature) {
                "headphones" -> "You use it with headphones"; "car" -> "You use it in the car"; "charging" -> "You use it while charging"
                "meeting", "meeting-soon" -> "You use it around meetings"; null -> "It fits this moment"
                else -> if (s.ctxFeature.startsWith("ctx:")) "You use it during ${s.ctxFeature.removePrefix("ctx:")}" else "It fits this moment"
            },
            s.recency * w[2] to "You used it recently",
            s.freq * w[3] to "It is one of your most used apps",
        )
        return reasons.maxBy { it.first }.second
    }

    @Synchronized
    fun stats(): Map<String, Int> = mapOf("apps" to totals.size, "contexts" to contextCounts.size, "sequences" to transitions.values.sumOf { it.size })

    private fun hourOf(t: Long) = Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.HOUR_OF_DAY)
    private fun weekend(t: Long) = Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.DAY_OF_WEEK).let { it == Calendar.SATURDAY || it == Calendar.SUNDAY }

    companion object {
        /** Plain words for notification kinds, for explanations. */
        val TRIGGER_WORDS = mapOf(
            "download" to "finished download", "file" to "received file", "signin" to "sign-in or security email",
            "code" to "one-time code", "payment" to "payment message", "amount" to "payment message", "delivery" to "delivery update",
            "message" to "message", "email" to "email", "call" to "missed call", "event" to "calendar reminder", "link" to "message with a link",
        )
    }

    private fun decayIfNeeded(now: Long) {
        val day = now / 86_400_000
        if (lastDecayDay == 0L) { lastDecayDay = day; return }
        val days = (day - lastDecayDay).toInt()
        if (days <= 0) return
        val f = Math.pow(0.98, days.toDouble()).toFloat()
        hourly.values.forEach { a -> for (i in a.indices) a[i] *= f }
        hourlyDay.values.forEach { a -> for (i in a.indices) a[i] *= f }
        triggerFollow.values.forEach { row -> row.replaceAll { _, v -> v * f } }
        triggerSeen.replaceAll { _, v -> v * f }
        totals.replaceAll { _, v -> v * f }
        transitions.values.forEach { row -> row.replaceAll { _, v -> v * f } }
        lastDecayDay = day
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch(Dispatchers.IO) { delay(2_000); save() }
    }

    @Synchronized
    fun exportJson(): JSONObject = JSONObject(snapshot())

    @Synchronized
    fun importJson(o: JSONObject) { file.writeText(o.toString()); hourly.clear(); transitions.clear(); lastUsed.clear(); totals.clear(); contextCounts.clear(); ignored.clear(); hourlyDay.clear(); triggerSeen.clear(); triggerFollow.clear(); load() }

    @Synchronized
    private fun snapshot(): String = JSONObject().apply {
        put("v", 1)
        put("lastKey", lastKey)
        put("lastTime", lastTime)
        put("lastDecayDay", lastDecayDay)
        put("lastImport", lastImport)
        put("hourly", JSONObject().apply { hourly.forEach { (k, a) -> put(k, a.joinToString(",")) } })
        put("totals", JSONObject().apply { totals.forEach { (k, v) -> put(k, v.toDouble()) } })
        put("lastUsed", JSONObject().apply { lastUsed.forEach { (k, v) -> put(k, v) } })
        put("context", JSONObject().apply { contextCounts.forEach { (f, row) -> put(f, JSONObject().apply { row.forEach { (k, v) -> put(k, v.toDouble()) } }) } })
        put("ignored", JSONObject().apply { ignored.forEach { (k, v) -> put(k, v.toDouble()) } })
        put("hourlyDay", JSONObject().apply { hourlyDay.forEach { (k, a) -> put(k, a.joinToString(",")) } })
        put("weights", weights.joinToString(","))
        put("triggerSeen", JSONObject().apply { triggerSeen.forEach { (k, v) -> put(k, v.toDouble()) } })
        put("triggerFollow", JSONObject().apply { triggerFollow.forEach { (k, row) -> put(k, JSONObject().apply { row.forEach { (k2, v) -> put(k2, v.toDouble()) } }) } })
        put("transitions", JSONObject().apply {
            transitions.forEach { (k, row) -> put(k, JSONObject().apply { row.forEach { (k2, v) -> put(k2, v.toDouble()) } }) }
        })
    }.toString()

    private fun save() {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(snapshot())
        tmp.renameTo(file)
    }

    @Synchronized
    private fun load() {
        if (!file.exists()) return
        runCatching {
            val o = JSONObject(file.readText())
            lastKey = o.optString("lastKey").ifEmpty { null }
            lastTime = o.optLong("lastTime")
            lastDecayDay = o.optLong("lastDecayDay")
            lastImport = o.optLong("lastImport")
            o.optJSONObject("hourly")?.let { h -> h.keys().forEach { k -> hourly[k] = h.getString(k).split(",").map { it.toFloat() }.toFloatArray() } }
            o.optJSONObject("totals")?.let { t -> t.keys().forEach { k -> totals[k] = t.getDouble(k).toFloat() } }
            o.optJSONObject("lastUsed")?.let { t -> t.keys().forEach { k -> lastUsed[k] = t.getLong(k) } }
            o.optJSONObject("context")?.let { t -> t.keys().forEach { f -> val row = t.getJSONObject(f); contextCounts[f] = HashMap<String, Float>().apply { row.keys().forEach { k -> put(k, row.getDouble(k).toFloat()) } } } }
            o.optJSONObject("ignored")?.let { t -> t.keys().forEach { k -> ignored[k] = t.getDouble(k).toFloat() } }
            o.optJSONObject("hourlyDay")?.let { h -> h.keys().forEach { k -> hourlyDay[k] = h.getString(k).split(",").map { it.toFloat() }.toFloatArray().takeIf { it.size == 48 } ?: FloatArray(48) } }
            o.optString("weights").takeIf { it.isNotEmpty() }?.split(",")?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 7 }?.forEachIndexed { i, f -> weights[i] = f }
            o.optJSONObject("triggerSeen")?.let { t -> t.keys().forEach { k -> triggerSeen[k] = t.getDouble(k).toFloat() } }
            o.optJSONObject("triggerFollow")?.let { t -> t.keys().forEach { k -> val row = t.getJSONObject(k); triggerFollow[k] = HashMap<String, Float>().apply { row.keys().forEach { k2 -> put(k2, row.getDouble(k2).toFloat()) } } } }
            o.optJSONObject("transitions")?.let { t ->
                t.keys().forEach { k ->
                    val row = t.getJSONObject(k)
                    transitions[k] = HashMap<String, Float>().apply { row.keys().forEach { k2 -> put(k2, row.getDouble(k2).toFloat()) } }
                }
            }
        }
    }
}

/**
 * Keeps the predicted dock calm: it only changes when you return home, never moves an app that is
 * still predicted, and swaps at most two apps per return. Pinned slots never change.
 */
class DockModel(private val slots: Int = 5) {
    var current: List<String?> = List(slots) { null }
        private set

    fun refresh(ranked: List<String>, pinned: Map<Int, String>, installed: Set<String>, maxSwaps: Int = 2): List<String?> {
        val next = current.toMutableList()
        pinned.forEach { (i, k) -> if (i in 0 until slots) next[i] = k }
        val free = (0 until slots).filter { it !in pinned.keys }
        val candidates = ranked.filter { it in installed && it !in pinned.values }
        // Hysteresis: an app stays while it is within the top (free + 1) predictions.
        val keep = candidates.take(free.size + 1).toSet()
        val empties = free.filter { next[it] == null || next[it] !in installed || next[it] in pinned.values }
        val weak = free.filter { it !in empties && next[it] !in keep }
            .sortedByDescending { i -> candidates.indexOf(next[i]).let { if (it < 0) Int.MAX_VALUE else it } }
        val pool = candidates.filter { it !in next }.toMutableList()
        empties.forEach { i -> next[i] = pool.removeFirstOrNull() }
        weak.take(maxSwaps).forEach { i -> pool.removeFirstOrNull()?.let { next[i] = it } }
        current = next
        return next
    }
}

object UsageAccess {
    fun granted(ctx: Context): Boolean {
        val ops = ctx.getSystemService(android.app.AppOpsManager::class.java) ?: return false
        return ops.unsafeCheckOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), ctx.packageName) ==
            android.app.AppOpsManager.MODE_ALLOWED
    }

    fun intent() = android.content.Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
}
