package app.atmos.data

import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import org.json.JSONObject
import kotlin.math.pow

/** What a glance candidate is about. Engagement is learned per kind (and per app). */
enum class GlanceKind {
    Navigation, Call, Timer, Delivery, Download, Sports, Progress,
    EventSoon, EventNow, EventLater, Alarm,
    MissedCall, Message, Needs,
    Media, Headphones, Charging, Charged, LowBattery,
    Code, Routine, Context, Status,
}

/** Device facts read on demand by [StatusMonitor]; the ranker scores them. */
@Immutable
data class DeviceFacts(
    val alarmAt: Long? = null,
    val batteryPct: Int = -1,
    val plugged: Boolean = false,
    /** Android's own estimate, or -1 when it has none. */
    val chargeLeftMs: Long = -1L,
    val pluggedSince: Long = 0L,
    val headphones: String? = null,
    val headphonesSince: Long = 0L,
    val powerSave: Boolean = false,
)

enum class GlanceActionKind {
    OpenEvent, JoinCall, Directions,
    PlayPause, NextTrack, OutputPicker,
    OpenLive, NotifAction, Reply, MarkRead, CallBack, OpenNotification, Notifications, OpenStation,
    OpenTimers, OpenAlarms, CopyCode, BatterySaver, BatteryUsage, ChangeSituation, RunShortcut,
}

/** One button in the expanded glance. [ref] is the item it acts on (a notification key, an event id...). */
@Immutable
data class GlanceAction(val kind: GlanceActionKind, val label: String, val ref: String? = null, val index: Int = -1, val pkg: String? = null)

/** The glance line opened in place: a fuller title, one supporting line, optional progress and 1-3 actions. */
@Immutable
data class GlanceDetail(val title: String, val subtitle: String?, val progress: Float?, val actions: List<GlanceAction>)

/**
 * The glance's memory: which kinds (and apps) you act on or ignore, and which item is on the line now.
 * Updated only on events (a tap, Home shown or left). A few numbers in SharedPreferences.
 */
class GlanceMemory(private val prefs: SharedPreferences? = null) {
    private class Tally(var taps: Float = 0f, var ignores: Float = 0f)

    private val kinds = HashMap<String, Tally>()
    private val apps = HashMap<String, Tally>()
    private val lastIgnore = HashMap<String, Long>()
    private var lastDecayDay = 0L

    /** The item on the line and the score it had: a challenger must beat it clearly to replace it. */
    var heldId: String? = null
        private set
    private var shownKind: GlanceKind? = null
    private var shownPkg: String? = null
    private var shownAt = 0L
    private var actedThisVisit = false

    init { load() }

    /** 0.5 (always ignored) .. 1.5 (always used); 1 with no history. */
    @Synchronized
    fun kindFactor(kind: GlanceKind): Float = factor(kinds[kind.name])

    @Synchronized
    fun appFactor(pkg: String?): Float = pkg?.let { factor(apps[it]) } ?: 1f

    /** Kind habits dominate; the app adds a lighter personal touch. */
    fun habit(kind: GlanceKind, pkg: String?): Float = kindFactor(kind).pow(0.7f) * appFactor(pkg).pow(0.3f)

    private fun factor(t: Tally?): Float = if (t == null) 1f else 0.5f + (t.taps + 1f) / (t.taps + t.ignores + 2f)

    @Synchronized
    fun hold(id: String?) { heldId = id }

    /** The line now shows [id]. A line replaced while unanswered counts as a light ignore. */
    @Synchronized
    fun shown(id: String?, kind: GlanceKind?, pkg: String?, now: Long) {
        if (id == heldIdShown) return
        settleVisit(now)
        heldIdShown = id; shownKind = kind; shownPkg = pkg; shownAt = now; actedThisVisit = false
    }
    private var heldIdShown: String? = null

    /** Home came back into view: the line gets a fresh chance. */
    @Synchronized
    fun resumed(now: Long) { shownAt = now; actedThisVisit = false }

    /** Home left view (an app opened, the screen went off). */
    @Synchronized
    fun left(now: Long) { settleVisit(now); shownAt = 0L }

    /** The user expanded the line or used one of its actions. */
    @Synchronized
    fun tapped(kind: GlanceKind, pkg: String?, now: Long = System.currentTimeMillis()) {
        decay(now)
        kinds.getOrPut(kind.name) { Tally() }.taps += 1f
        pkg?.let { apps.getOrPut(it) { Tally() }.taps += 1f }
        actedThisVisit = true
        save()
    }

    /** Seen for a while and left alone. At most one ignore per kind per half hour, so a habit fades slowly. */
    @Synchronized
    fun ignored(kind: GlanceKind, pkg: String?, now: Long, weight: Float = 0.25f) {
        val last = lastIgnore[kind.name] ?: 0L
        if (now - last < 30 * 60_000L) return
        lastIgnore[kind.name] = now
        decay(now)
        kinds.getOrPut(kind.name) { Tally() }.ignores += weight
        pkg?.let { apps.getOrPut(it) { Tally() }.ignores += weight }
        save()
    }

    private fun settleVisit(now: Long) {
        val kind = shownKind ?: return
        if (shownAt > 0L && !actedThisVisit && now - shownAt >= 2_000L) ignored(kind, shownPkg, now)
    }

    /**
     * Swiped away on Home: a deliberate "not this". Unlike a passive [ignored] it is never throttled, and it
     * counts several times as much, so the kind (and app) fades from the line. Snoozing passes a lighter weight.
     * Also settles the visit, so leaving Home does not count the same item again.
     */
    @Synchronized
    fun dismissed(kind: GlanceKind, pkg: String?, now: Long, weight: Float = DISMISS_WEIGHT) {
        decay(now)
        kinds.getOrPut(kind.name) { Tally() }.ignores += weight
        pkg?.let { apps.getOrPut(it) { Tally() }.ignores += weight }
        actedThisVisit = true
        save()
    }

    /** Undo of [dismissed]: takes the same weight back. */
    @Synchronized
    fun undoDismissed(kind: GlanceKind, pkg: String?, weight: Float = DISMISS_WEIGHT) {
        kinds[kind.name]?.let { it.ignores = (it.ignores - weight).coerceAtLeast(0f) }
        pkg?.let { p -> apps[p]?.let { it.ignores = (it.ignores - weight).coerceAtLeast(0f) } }
        save()
    }

    @Synchronized
    fun reset() { kinds.clear(); apps.clear(); lastIgnore.clear(); heldId = null; save() }

    companion object {
        /** A swipe right: four times a passive ignore. */
        const val DISMISS_WEIGHT = 1f
        /** A swipe left: "later", not "never". */
        const val SNOOZE_WEIGHT = 0.35f
    }

    private fun decay(now: Long) {
        val day = now / 86_400_000L
        if (lastDecayDay == 0L) { lastDecayDay = day; return }
        val days = (day - lastDecayDay).coerceIn(0L, 365L).toInt()
        if (days == 0) return
        val k = 0.98f.pow(days)
        (kinds.values + apps.values).forEach { it.taps *= k; it.ignores *= k }
        lastDecayDay = day
    }

    private fun save() {
        val p = prefs ?: return
        fun enc(m: Map<String, Tally>) = JSONObject().apply { m.forEach { (k, t) -> put(k, "${t.taps},${t.ignores}") } }
        p.edit().putString("kinds", enc(kinds).toString()).putString("apps", enc(apps.filterValues { it.taps + it.ignores > 0.05f }).toString())
            .putLong("day", lastDecayDay).apply()
    }

    private fun load() {
        val p = prefs ?: return
        fun dec(raw: String?, into: HashMap<String, Tally>) = runCatching {
            val o = JSONObject(raw ?: return@runCatching)
            o.keys().forEach { k -> val parts = o.getString(k).split(','); into[k] = Tally(parts[0].toFloat(), parts[1].toFloat()) }
        }
        dec(p.getString("kinds", null), kinds)
        dec(p.getString("apps", null), apps)
        lastDecayDay = p.getLong("day", 0L)
    }
}

/**
 * What was swiped off Home's glance (the line, its card, a chip) and until when. A dismissed item stays
 * hidden until its content materially changes (its [signature]: a new message, a new delivery state, a
 * new plug-in) or a day passes; a snoozed one until its time is up (or it materially changes). A handful
 * of strings in SharedPreferences, written only when you swipe.
 */
class GlanceDismissals(private val prefs: SharedPreferences? = null) {
    private class Entry(val signature: String, val until: Long, val snoozed: Boolean)

    private val entries = LinkedHashMap<String, Entry>()

    init { load() }

    /** Swipe right: hidden while the content stays the same, for at most [ttl]. */
    @Synchronized
    fun dismiss(id: String, signature: String, now: Long, ttl: Long = DAY) {
        prune(now)
        entries.remove(id); entries[id] = Entry(signature, now + ttl, snoozed = false)
        save()
    }

    /** Swipe left: hidden until [until] (see [snoozeUntil]). */
    @Synchronized
    fun snooze(id: String, signature: String, now: Long, until: Long) {
        prune(now)
        entries.remove(id); entries[id] = Entry(signature, until, snoozed = true)
        save()
    }

    /** Undo: the item comes back at once. */
    @Synchronized
    fun restore(id: String) { if (entries.remove(id) != null) save() }

    @Synchronized
    fun isHidden(id: String, signature: String, now: Long): Boolean {
        val e = entries[id] ?: return false
        return now < e.until && e.signature == signature
    }

    @Synchronized
    fun isSnoozed(id: String): Boolean = entries[id]?.snoozed == true

    @Synchronized
    fun clear() { entries.clear(); save() }

    private fun prune(now: Long) {
        entries.entries.removeAll { it.value.until <= now }
        while (entries.size > MAX) entries.remove(entries.keys.first())
    }

    private fun save() {
        val p = prefs ?: return
        val o = JSONObject()
        entries.forEach { (k, e) -> o.put(k, JSONObject().put("s", e.signature).put("u", e.until).put("z", e.snoozed)) }
        p.edit().putString(KEY, o.toString()).apply()
    }

    private fun load() {
        val raw = prefs?.getString(KEY, null) ?: return
        runCatching {
            val o = JSONObject(raw)
            o.keys().forEach { k -> val e = o.getJSONObject(k); entries[k] = Entry(e.getString("s"), e.getLong("u"), e.optBoolean("z")) }
        }
    }

    companion object {
        private const val KEY = "dismissed"
        private const val MAX = 64
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val DAY = 24 * HOUR

        /**
         * A snooze lasts an hour; an event's lasts until it is 10 minutes away (or, already that close,
         * until it starts).
         */
        fun snoozeUntil(now: Long, startsAt: Long? = null): Long {
            if (startsAt != null) {
                val tenBefore = startsAt - 10 * MINUTE
                if (tenBefore > now) return tenBefore
                if (startsAt > now) return startsAt
            }
            return now + HOUR
        }
    }
}
