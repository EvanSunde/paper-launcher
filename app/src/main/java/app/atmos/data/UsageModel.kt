package app.atmos.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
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
 * Signal weights learn from explicit prediction taps, not from unrelated launches. Low-support
 * signals are shrunk toward zero, and predictions must pass an evidence floor.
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
    private var exposedScores: Map<String, Score> = emptyMap()
    private var lastKey: String? = null
    private var lastTime = 0L
    private var lastDecayDay = 0L
    private var saveJob: Job? = null
    /** app -> 48 hourly counts: [0, 24) weekdays, [24, 48) weekends. */
    private val hourlyDay = HashMap<String, FloatArray>()
    /** Learned signal weights: hour, next, recency, frequency, context, fresh, cue. */
    private val weights = DEFAULT_WEIGHTS.copyOf()
    /** Learns how you choose between apps; used for ranking only while it predicts better (see [RankLearner]). */
    private val learner = RankLearner(DEFAULT_WEIGHTS)
    /** Whether the learned order may be used once it has proven itself. Set from settings. */
    @Volatile var useLearned: Boolean = true
    private var lastScores: Map<String, Score> = emptyMap()
    /** Notification triggers: trigger -> how many times seen; trigger -> app -> times followed by it. */
    private val triggerSeen = HashMap<String, Float>()
    private val triggerFollow = HashMap<String, HashMap<String, Float>>()
    private data class Note(val triggers: List<String>, val source: String?, val time: Long, var used: Boolean = false)
    private val recentNotes = ArrayDeque<Note>()

    private val _ready = MutableStateFlow(false)
    val ready = _ready.asStateFlow()
    private data class PendingLaunch(val key: String, val now: Long, val features: Set<String>)
    private val pendingLaunches = ArrayDeque<PendingLaunch>()

    init {
        scope.launch(Dispatchers.IO) {
            synchronized(this@UsageModel) {
                load()
                _ready.value = true
                pendingLaunches.forEach { recordLaunch(it.key, it.now, it.features) }
                pendingLaunches.clear()
            }
        }
    }

    /** A launch made through Atmos. Remembered briefly so the usage-history import does not count it twice. */
    @Synchronized
    fun recordLaunch(key: String, now: Long = System.currentTimeMillis(), features: Set<String> = emptySet(), acceptedPrediction: Boolean = false) {
        if (!_ready.value) {
            pendingLaunches.addLast(PendingLaunch(key, now, features))
            if (pendingLaunches.size > 40) pendingLaunches.removeFirst()
            return
        }
        if (acceptedPrediction) learnWeights(key)
        train(key, now, features)
        exposedScores = emptyMap()
        recentAtmos.addLast(key to now); while (recentAtmos.size > 200) recentAtmos.removeFirst()
        count(key, now)
        features.forEach { f -> val row = contextCounts.getOrPut(f) { HashMap() }; row[key] = (row[key] ?: 0f) + 1f }
    }

    private fun learnWeights(chosen: String) {
        val selected = exposedScores[chosen] ?: return
        fun parts(x: Score) = floatArrayOf(x.hour, x.next, x.recency, x.freq, x.ctx, x.fresh, x.cue)
        val v = parts(selected)
        val baseline = FloatArray(weights.size)
        val alternatives = exposedScores.values.filter { it.key != chosen }
        alternatives.forEach { score -> parts(score).forEachIndexed { i, value -> baseline[i] += value / alternatives.size } }
        for (i in weights.indices) {
            // A small prior prevents a run of recent clicks from wiping out slower seasonal signals.
            val learned = weights[i] * exp(0.18f * (v[i] - baseline[i]))
            weights[i] = (learned * 0.995f + DEFAULT_WEIGHTS[i] * 0.005f).coerceIn(0.04f, 0.78f)
        }
        val sum = weights.sum()
        for (i in weights.indices) weights[i] *= DEFAULT_WEIGHTS.sum() / sum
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
        if (recentNotes.any { it.source == src && now - it.time in 0L until 120_000L && it.triggers.toSet() == triggers.toSet() }) return
        triggers.forEach { triggerSeen[it] = (triggerSeen[it] ?: 0f) + 1f }
        recentNotes.addLast(Note(triggers, src, now))
        while (recentNotes.size > 40) recentNotes.removeFirst()
        scheduleSave()
    }

    private fun creditTriggers(key: String, now: Long) {
        // Attribute at most one subsequent launch to each notification. Older unrelated
        // notifications are retired, not repeatedly credited for every app in the next 15 minutes.
        val note = recentNotes.lastOrNull { !it.used && now - it.time in 0L..300_000L } ?: return
        // Reading the originating email/message first is often part of the handoff.
        if (note.source == key) return
        recentNotes.forEach { if (it.time <= note.time) it.used = true }
        val w = if (now - note.time < 90_000L) 1f else 0.45f
        note.triggers.forEach { tr ->
            val row = triggerFollow.getOrPut(tr) { HashMap() }
            row[key] = (row[key] ?: 0f) + w
        }
    }

    /** Apps that notifications of the last 15 minutes usually lead to: key -> (strength 0..1, trigger). */
    private fun cues(now: Long): Map<String, Pair<Float, String>> {
        val out = HashMap<String, Pair<Float, String>>()
        for ((triggers, src, t, used) in recentNotes) {
            if (used || now - t !in 0L..900_000L) continue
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
    fun shown(keys: Collection<String>) { exposedScores = keys.mapNotNull { key -> lastScores[key]?.let { key to it } }.toMap() }

    /**
     * Imports app sessions from Android's usage history (needs "Usage access"), so apps opened from
     * notifications or other places count too. Incremental: only events since the last import.
     */
    fun importHistory(ctx: Context): Boolean {
        if (!_ready.value || !UsageAccess.granted(ctx)) return false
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
                // Replay history through the learner too: each launch is predicted, then learned from.
                train(key, t, emptySet())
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
        if (prev != null && prev != key && now - lastTime in 0L until 1_200_000L) {
            val row = transitions.getOrPut(prev) { HashMap() }
            row[key] = (row[key] ?: 0f) + 1f
        }
        lastUsed[key] = maxOf(lastUsed[key] ?: 0L, now)
        if (now >= lastTime) { lastKey = key; lastTime = now }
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
        hourly.clear(); transitions.clear(); lastUsed.clear(); totals.clear(); contextCounts.clear()
        hourlyDay.clear(); triggerSeen.clear(); triggerFollow.clear(); recentNotes.clear()
        DEFAULT_WEIGHTS.copyInto(weights)
        learner.reset(DEFAULT_WEIGHTS)
        exposedScores = emptyMap(); lastScores = emptyMap(); pendingLaunches.clear()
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
    fun scores(candidates: Collection<String>, now: Long, features: Set<String>, fresh: Map<String, Float>, includeNotificationCues: Boolean = true): List<Score> {
        if (totals.isEmpty() && fresh.isEmpty()) {
            lastScores = emptyMap()
            return emptyList()
        }
        var list = raw(candidates, now, features, fresh, includeNotificationCues).filter { it.second }.map { it.first }
            .sortedWith(compareByDescending<Score> { it.total }.thenBy { it.key })
        // The learned order, once it has beaten the counted one on your own launches.
        if (useLearned && learner.promoted) list = learner.order(list, moment(now, features), ::candidate)
        lastScores = list.associateBy { it.key }
        return list
    }

    private fun moment(now: Long, features: Set<String>) = RankLearner.Moment(RankLearner.partOfDay(hourOf(now)), weekend(now), features)
    private fun candidate(s: Score) = RankLearner.Candidate(s.key, floatArrayOf(s.hour, s.next, s.recency, s.freq, s.ctx, s.fresh, s.cue), s.total)

    /** One learning step for a launch of [chosen]: what was on offer is the top of the counted order plus what was shown. */
    private fun train(chosen: String, now: Long, features: Set<String>) {
        if (totals.size < 3) return
        val fresh = exposedScores.mapValues { it.value.fresh }.filterValues { it > 0f }
        val all = raw(totals.keys + exposedScores.keys + chosen, now, features, fresh, includeCues = true).map { it.first }
        val offered = all.sortedByDescending { it.total }.take(OFFERED).toMutableList()
        all.filter { it.key == chosen || it.key in exposedScores }.forEach { c -> if (offered.none { it.key == c.key }) offered += c }
        learner.learn(chosen, offered.map(::candidate), moment(now, features), now)
    }

    /** "What Paper knows" about the learned ranking: judged launches, both hit rates, whether it is in use. */
    @Synchronized
    fun learnerReport(): LearnerReport = LearnerReport(learner.judged, learner.learnedHits, learner.countedHits, learner.promoted && useLearned, learner.habits())

    @Synchronized
    fun forgetHabit(app: String, where: String) { learner.forget(app, where); scheduleSave() }

    class LearnerReport(val judged: Int, val learnedHits: Float, val countedHits: Float, val inUse: Boolean, val habits: List<Triple<String, String, Float>>)

    /** Every candidate's score, with whether it passes the evidence floor. Does not touch [lastScores]. */
    private fun raw(candidates: Collection<String>, now: Long, features: Set<String>, fresh: Map<String, Float>, includeCues: Boolean): List<Pair<Score, Boolean>> {
        val includeNotificationCues = includeCues
        decayIfNeeded(now)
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
        val cueMap = if (includeNotificationCues) cues(now) else emptyMap()
        val windowSum = totals.keys.sumOf { window(it).toDouble() }.toFloat()
        val totalSum = totals.values.sum().coerceAtLeast(1f)
        val prevRow = lastKey?.takeIf { now - lastTime in 0L until 1_200_000L }?.let { transitions[it] }
        val prevSum = prevRow?.values?.sum() ?: 0f
        val activeRows = features.sorted().mapNotNull { f -> contextCounts[f]?.let { Triple(f, it, it.values.sum()) } }
        return candidates.distinct().map { key ->
            val count = totals[key] ?: 0f
            val routineCount = window(key)
            val pHour = routineCount / (windowSum + 3f)
            val pNext = (prevRow?.get(key) ?: 0f) / (prevSum + 3f)
            val age = lastUsed[key]?.let { now - it }?.takeIf { it >= 0L }
            val rec = age?.let { exp(-it / (5.0 * 3_600_000)).toFloat() * (count / (count + 1f)) } ?: 0f
            val freq = count / (totalSum + 6f)
            var ctx = 0f; var ctxF: String? = null
            for ((f, row, support) in activeRows) {
                val p = (row[key] ?: 0f) / (support + 4f)
                // A common app alone is not evidence that this context specifically predicts it.
                val lift = (p - freq * 0.35f).coerceAtLeast(0f)
                if (lift > ctx) { ctx = lift; ctxF = f }
            }
            val fr = fresh[key]?.coerceIn(0f, 1f) ?: 0f
            val cue = cueMap[key]
            val w = weights
            val score = w[0] * pHour + w[1] * pNext + w[2] * rec + w[3] * freq + w[4] * ctx + w[5] * fr + w[6] * (cue?.first ?: 0f)
            // Evidence floor: no class defaults, list backfill, or confidence from an ancient
            // one-off. An acted-on notification, recent repeat, routine or sequence may qualify.
            val weak = score < 0.065f || ((routineCount < 1.4f || pHour < 0.10f) && pNext < 0.16f && rec < 0.18f &&
                        (count < 1.6f || freq < 0.12f) && ctx < 0.14f && fr < 0.26f && (cue?.first ?: 0f) < 0.22f)
            Score(key, score, pHour, pNext, rec, freq, ctx, ctxF, fr, cue?.first ?: 0f, cue?.second) to !weak
        }
    }

    /** "Why this?": the strongest reason this app is suggested now, in plain words. */
    @Synchronized
    fun explain(key: String, label: (String) -> String): String {
        val s = exposedScores[key] ?: lastScores[key] ?: return "Not enough history to explain this suggestion"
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
        /** How many of the counted model's best a learning step compares the chosen app against. */
        private const val OFFERED = 24
        private val DEFAULT_WEIGHTS = floatArrayOf(0.34f, 0.29f, 0.16f, 0.12f, 0.27f, 0.18f, 0.30f)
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
        contextCounts.values.forEach { row -> row.replaceAll { _, v -> v * f } }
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
    fun importJson(o: JSONObject) { file.writeText(o.toString()); learner.reset(DEFAULT_WEIGHTS); hourly.clear(); transitions.clear(); lastUsed.clear(); totals.clear(); contextCounts.clear(); hourlyDay.clear(); triggerSeen.clear(); triggerFollow.clear(); load() }

    @Synchronized
    private fun snapshot(): String = JSONObject().apply {
        put("v", 2)
        put("lastKey", lastKey)
        put("lastTime", lastTime)
        put("lastDecayDay", lastDecayDay)
        put("lastImport", lastImport)
        put("hourly", JSONObject().apply { hourly.forEach { (k, a) -> put(k, a.joinToString(",")) } })
        put("totals", JSONObject().apply { totals.forEach { (k, v) -> put(k, v.toDouble()) } })
        put("lastUsed", JSONObject().apply { lastUsed.forEach { (k, v) -> put(k, v) } })
        put("context", JSONObject().apply { contextCounts.forEach { (f, row) -> put(f, JSONObject().apply { row.forEach { (k, v) -> put(k, v.toDouble()) } }) } })
        put("hourlyDay", JSONObject().apply { hourlyDay.forEach { (k, a) -> put(k, a.joinToString(",")) } })
        put("weights", weights.joinToString(","))
        put("learner", learner.toJson())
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
            o.optJSONObject("hourlyDay")?.let { h -> h.keys().forEach { k -> hourlyDay[k] = h.getString(k).split(",").map { it.toFloat() }.toFloatArray().takeIf { it.size == 48 } ?: FloatArray(48) } }
            o.optJSONObject("learner")?.let { learner.load(it) }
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

/** Physical left-to-right slots: strongest prediction is always rightmost. */
class DockModel(private val slots: Int = 5) {
    fun refresh(scores: List<UsageModel.Score>, maxApps: Int = slots): List<String?> {
        val top = scores.take(maxApps.coerceIn(1, slots)).map { it.key }
        return List(slots - top.size) { null } + top.asReversed()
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
