package app.atmos.ui.home

import androidx.compose.runtime.Immutable
import app.atmos.data.ChipKind
import app.atmos.data.GlanceAction
import app.atmos.data.GlanceActionKind
import app.atmos.data.GlanceDetail
import app.atmos.data.GlanceDismissals
import app.atmos.data.GlanceKind
import app.atmos.data.GlanceMemory
import app.atmos.data.GlanceState
import app.atmos.data.StatusChip
import app.atmos.notify.AlertItem
import app.atmos.notify.AlertKind
import app.atmos.notify.CodeItem
import app.atmos.notify.LiveItem
import app.atmos.notify.LiveKind
import app.atmos.notify.MediaState
import app.atmos.notify.NeedItem
import app.atmos.station.Event
import java.util.Calendar
import kotlin.math.exp

/** One thing the glance line could show, before ranking. */
@Immutable
data class GlanceCandidate(
    val id: String,
    val kind: GlanceKind,
    val chip: ChipKind,
    val line: String,
    /** 0..1: how time-sensitive it is right now (decays with distance in time). */
    val urgency: Float,
    /** 0..1: how much it matters when it is urgent. */
    val importance: Float,
    val pkg: String? = null,
    val detail: GlanceDetail? = null,
    /** What you are doing now (headphones in, a meeting on) lifts or quiets it. */
    val activity: Float = 1f,
    /**
     * What must change for it to come back once swiped away: a new message, a new delivery state, a new
     * plug-in. Not the minute-by-minute text ("in 12 min"), which changes without anything new happening.
     */
    val signature: String = id,
    /** An event's start (its snooze ends 10 minutes before). */
    val startsAt: Long? = null,
    /** The notification it came from, when swiping it away may also clear that notification. */
    val notificationKey: String? = null,
)

/**
 * The Home glance as an information surface. Everything that could be on the line becomes a scored
 * candidate: live activities (navigation, calls, timers, deliveries, downloads, scores), events,
 * tonight's alarm, missed calls and messages, Needs you, media and headphones, charging and battery,
 * codes and the situation. Each scores
 *
 *   urgency (time proximity, decaying) x importance x habit (learned taps vs ignores, per kind and app)
 *   x available actions x current activity
 *
 * and the best wins, with hysteresis: whatever is on the line stays until a challenger beats it by
 * [MARGIN], so near-equal items never flicker. Chips carry the rest, most useful first.
 */
object GlanceComposer {
    /** A challenger must score this many times the held item to replace it. */
    const val MARGIN = 1.2f
    /** Below this, nothing is worth the line: the calm default (just the date). */
    const val FLOOR = 0.05f
    /** At or above this (and actionable), the line opens its detail by itself, once. */
    const val PROMINENT = 0.6f

    private fun mediaRelevant(media: MediaState): Boolean = media.title.isNotBlank() &&
        (media.playing || media.updatedAt <= 0L ||
            android.os.SystemClock.elapsedRealtime() - media.updatedAt in 0..30 * 60_000L)

    fun compose(
        status: GlanceState, live: List<LiveItem>, needs: Int, media: MediaState?, code: CodeItem?,
        events: List<Event>, context: String?, now: Long = System.currentTimeMillis(),
        alerts: List<AlertItem> = emptyList(),
        needItems: List<NeedItem> = emptyList(),
        hidden: Boolean = false,
        memory: GlanceMemory? = null,
        notificationEngagement: (String) -> Float = { 0.5f },
        formatTime: (Long) -> String = ::defaultTime,
        dismissals: GlanceDismissals? = null,
    ): GlanceState {
        // Swiped away (until it changes) or snoozed: out of the running, so the next best takes the line.
        val cands = candidates(status, live, needs, media, code, events, context, now, alerts, needItems, hidden, notificationEngagement, formatTime)
            .filterNot { dismissals?.isHidden(it.id, it.signature, now) == true }
        val habit: (GlanceCandidate) -> Float = { c -> memory?.habit(c.kind, c.pkg) ?: 1f }
        val picked = pick(cands, habit, memory?.heldId)
        memory?.hold(picked?.first?.id)
        val top = picked?.first
        val lineChip = top?.chip
        val chips = buildList {
            code?.takeIf { lineChip != ChipKind.Code && GlanceRelevance.codeIsFresh(now, it.time) }?.let { add(StatusChip(ChipKind.Code, if (hidden) "Copy code" else "Code ${it.code}", value = it.code)) }
            if (needs > 0 && lineChip != ChipKind.Needs) add(StatusChip(ChipKind.Needs, if (needs == 1) "1 needs you" else "$needs need you", warning = true))
            media?.takeIf { lineChip != ChipKind.Media && mediaRelevant(it) }?.let {
                add(StatusChip(ChipKind.Media, if (hidden) (if (it.playing) "Playing" else "Paused") else it.title.take(24) + if (it.playing) "" else " (paused)"))
            }
            addAll(status.chips.filter { it.kind != lineChip })
        }.filterNot { dismissals?.isHidden(chipId(it), chipSignature(it), now) == true }.take(5)
        val actionable = top?.detail?.actions?.isNotEmpty() == true
        return GlanceState(
            line = top?.line, lineKind = top?.chip, chips = chips,
            id = top?.id, surface = top?.kind, detail = top?.detail,
            prominent = picked != null && actionable && picked.second >= PROMINENT && top!!.kind in PROMINENT_KINDS,
            device = status.device,
            signature = top?.signature, startsAt = top?.startsAt, notificationKey = top?.notificationKey,
            pkg = top?.pkg ?: top?.detail?.actions?.firstNotNullOfOrNull { it.pkg },
        )
    }

    /** The dismissal id of a status chip: one per kind. */
    fun chipId(chip: StatusChip): String = "chip:${chip.kind.name}"

    /**
     * What must change for a swiped-away chip to return. Battery comes back at 10% and 5%; charging and
     * charging when it is full; counts, codes and tracks whenever they change.
     */
    fun chipSignature(chip: StatusChip): String = when (chip.kind) {
        ChipKind.Battery -> chip.label.filter(Char::isDigit).toIntOrNull()?.let { p -> when { p <= 5 -> "5"; p <= 10 -> "10"; else -> "20" } } ?: chip.label
        ChipKind.Charging -> if (chip.label == "Charged") "full" else "charging"
        ChipKind.Code -> chip.value ?: chip.label
        else -> chip.label
    }

    /** The score before ranking; [habit] is the learned 0.5..1.5 factor. */
    fun score(c: GlanceCandidate, habit: Float = 1f): Float {
        val direct = c.detail?.actions?.any { it.kind in DIRECT_ACTIONS } == true
        return c.urgency * c.importance * habit * GlanceRelevance.actionBoost(direct) * c.activity
    }

    /** The winner and its score, keeping the held item unless something clearly beats it. */
    fun pick(cands: List<GlanceCandidate>, habit: (GlanceCandidate) -> Float, held: String?): Pair<GlanceCandidate, Float>? {
        val scored = cands.map { it to score(it, habit(it)) }.filter { it.second >= FLOOR }
        val best = scored.maxByOrNull { it.second } ?: return null
        val kept = held?.let { id -> scored.firstOrNull { it.first.id == id } }
        return if (kept != null && best.second < kept.second * MARGIN) kept else best
    }

    @Suppress("UNUSED_PARAMETER")
    fun candidates(
        status: GlanceState, live: List<LiveItem>, needs: Int, media: MediaState?, code: CodeItem?,
        events: List<Event>, context: String?, now: Long,
        alerts: List<AlertItem> = emptyList(), needItems: List<NeedItem> = emptyList(), hidden: Boolean = false,
        notificationEngagement: (String) -> Float = { 0.5f }, formatTime: (Long) -> String = ::defaultTime,
    ): List<GlanceCandidate> = buildList {
        fun t(open: String, private: String) = if (hidden) private else open
        val device = status.device
        val inMeeting = events.any { !it.allDay && it.begin <= now && it.end > now }
        val hour = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)

        // ---- Live activities -------------------------------------------------------------------
        live.forEach { l ->
            val pct = l.progress?.let { " · ${(it * 100).toInt()}%" } ?: ""
            val short = l.critical ?: l.text.takeIf { it.isNotBlank() && it.length < 40 }
            val open = GlanceAction(GlanceActionKind.OpenLive, "Open", l.key, pkg = l.pkg)
            val buttons = l.actions.takeUnless { hidden }.orEmpty().map { GlanceAction(GlanceActionKind.NotifAction, it.label, l.key, it.index, l.pkg) }
            fun detail(subtitle: String?, actions: List<GlanceAction>) =
                GlanceDetail(t(l.title, "In progress"), if (hidden) null else subtitle, l.progress, actions.take(3))
            val c = when (l.kind) {
                LiveKind.Navigation -> GlanceCandidate("live:${l.key}", GlanceKind.Navigation, ChipKind.Live,
                    t(listOfNotNull(l.critical, l.title).first() + (l.text.takeIf { l.critical == null && it.isNotBlank() && it.length < 30 }?.let { " · $it" } ?: ""), "Navigation active"),
                    0.95f, 1f, l.pkg, detail(l.text, listOf(open.copy(label = "Directions")) + buttons.take(1)))
                LiveKind.Call -> GlanceCandidate("live:${l.key}", GlanceKind.Call, ChipKind.Live,
                    t("On call · ${l.title}", "Call in progress"), 0.95f, 1f, l.pkg, detail(l.text, listOf(open.copy(label = "Return to call")) + buttons.take(2)))
                LiveKind.Timer -> {
                    val left = l.endsAt?.let { ((it - now) / 60_000L).coerceAtLeast(0L) }
                    val line = when {
                        left == null -> t(l.title, "Timer running")
                        left < 1 -> "Timer · under a minute"
                        else -> "Timer · $left min left"
                    }
                    val u = left?.let { 0.55f + 0.4f * exp(-it / 5f) } ?: 0.6f
                    GlanceCandidate("live:${l.key}", GlanceKind.Timer, ChipKind.Live, line, u, 0.9f, l.pkg,
                        GlanceDetail(line, l.endsAt?.let { "Ends at ${formatTime(it)}" }, null,
                            (buttons.take(2) + GlanceAction(GlanceActionKind.OpenTimers, "Clock")).take(3)))
                }
                LiveKind.Delivery -> GlanceCandidate("live:${l.key}", GlanceKind.Delivery, ChipKind.Live,
                    t(l.title + (short?.let { " · $it" } ?: pct), "Delivery on its way$pct"),
                    if (ARRIVING.containsMatchIn(l.title + " " + l.text)) 0.7f else 0.55f, 0.85f, l.pkg,
                    detail(l.text, listOf(open.copy(label = "Track")) + buttons.take(1)))
                LiveKind.Download -> GlanceCandidate("live:${l.key}", GlanceKind.Download, ChipKind.Live,
                    t(l.title + pct, "Download$pct"), 0.4f, 0.55f, l.pkg, detail(l.text, buttons.take(2) + open))
                LiveKind.Sports -> GlanceCandidate("live:${l.key}", GlanceKind.Sports, ChipKind.Live,
                    t(l.title + (short?.let { " · $it" } ?: ""), "Live score"), 0.5f, 0.7f, l.pkg, detail(l.text, listOf(open)))
                LiveKind.Progress -> GlanceCandidate("live:${l.key}", GlanceKind.Progress, ChipKind.Live,
                    t(l.title + (if (pct.isNotEmpty()) pct else short?.let { " · $it" } ?: ""), "In progress$pct"),
                    0.6f, 0.75f, l.pkg, detail(l.text, listOf(open) + buttons.take(2)))
            }
            // A new state (delivered, finished, a goal) is news; the minutes ticking down are not.
            val stage = when (l.kind) {
                LiveKind.Delivery -> "${l.title}|${ARRIVING.containsMatchIn(l.title + " " + l.text)}"
                LiveKind.Download, LiveKind.Progress -> "${l.title}|" + when { l.progress == null -> "-"; l.progress >= 0.999f -> "done"; else -> "run" }
                LiveKind.Sports -> l.title
                else -> ""
            }
            add(c.copy(signature = "${c.id}|$stage", notificationKey = l.key))
        }

        // ---- Events ------------------------------------------------------------------------------
        val timed = events.filter { !it.allDay && it.end > now }.sortedWith(compareBy<Event> { it.begin }.thenBy { it.id })
        fun eventActions(e: Event) = listOfNotNull(
            e.joinUrl?.takeIf { it.isNotBlank() && GlanceRelevance.canJoin(now, e.begin, e.end) }?.let { GlanceAction(GlanceActionKind.JoinCall, "Join", e.id.toString()) },
            e.location?.takeIf { it.isNotBlank() && GlanceRelevance.directionsUseful(now, e.begin, e.end) }?.let { GlanceAction(GlanceActionKind.Directions, "Directions", e.id.toString()) },
            GlanceAction(GlanceActionKind.OpenEvent, "Open", e.id.toString()),
        ).take(3)
        fun eventDetail(e: Event) = GlanceDetail(
            t(e.title, "Event"), if (hidden) "${formatTime(e.begin)} – ${formatTime(e.end)}"
            else listOfNotNull("${formatTime(e.begin)} – ${formatTime(e.end)}", e.location).joinToString(" · "), null, eventActions(e),
        )
        timed.asSequence().filter { it.begin - now in 1..60 * 60_000L }.take(4).forEach { e ->
            val m = (e.begin - now) / 60_000L
            val line = if (m < 1) t("${e.title} · starting now", "Event starting now") else t("${e.title} in $m min", "Event in $m min")
            add(GlanceCandidate("event:${e.id}:${e.begin}", GlanceKind.EventSoon, ChipKind.Event, line, exp(-m / 18f), 1f, detail = eventDetail(e), startsAt = e.begin))
        }
        timed.asSequence().filter { it.begin <= now }.sortedByDescending { it.begin }.take(4).forEach { e ->
            val joinable = !e.joinUrl.isNullOrBlank() && GlanceRelevance.canJoin(now, e.begin, e.end)
            add(GlanceCandidate("event:${e.id}:${e.begin}", GlanceKind.EventNow, ChipKind.Event,
                t("${e.title} · now", "Event in progress"), GlanceRelevance.eventInProgress(now, e.begin, e.end, joinable), 0.8f, detail = eventDetail(e),
                signature = "event:${e.id}:${e.begin}|now", startsAt = e.begin))
        }
        timed.firstOrNull { it.begin - now in 60 * 60_000L + 1..4 * 60 * 60_000L }?.let { e ->
            val m = (e.begin - now) / 60_000f
            // Waking up: the day's first appointment matters more in the morning.
            val first = events.none { !it.allDay && it.begin < e.begin && it.begin >= startOfDay(now) }
            val morning = hour in 5..10 && first
            add(GlanceCandidate("event:${e.id}:${e.begin}", GlanceKind.EventLater, ChipKind.Event,
                t("${if (morning) "First" else "Next"}: ${e.title} at ${formatTime(e.begin)}", "Next event at ${formatTime(e.begin)}"),
                (0.08f + 0.15f * exp(-(m - 60f) / 90f)) * if (morning) 1.8f else 1f, 0.8f, detail = eventDetail(e), startsAt = e.begin))
        }

        // ---- Tonight's alarm --------------------------------------------------------------------
        val alarmAt = device.alarmAt
        if (alarmAt != null && alarmAt > now) {
            val evening = when { hour >= 21 || hour < 3 -> 1f; hour >= 18 -> 0.55f; else -> 0.2f }
            val line = status.line?.takeIf { status.lineKind == ChipKind.Alarm } ?: "Alarm ${formatTime(alarmAt)}"
            add(GlanceCandidate("alarm", GlanceKind.Alarm, ChipKind.Alarm, line, 0.15f + 0.35f * evening, 0.8f,
                detail = GlanceDetail(line, null, null, listOf(GlanceAction(GlanceActionKind.OpenAlarms, "Alarms"))), signature = "alarm|$alarmAt"))
        } else if (status.line != null) {
            // A device line without structured facts (previews, older producers).
            val alarm = status.lineKind == ChipKind.Alarm
            add(GlanceCandidate("status", if (alarm) GlanceKind.Alarm else GlanceKind.Status, status.lineKind ?: ChipKind.Context, status.line, 0.3f, 0.7f,
                detail = if (alarm) GlanceDetail(status.line, null, null, listOf(GlanceAction(GlanceActionKind.OpenAlarms, "Alarms"))) else null,
                signature = "status|${status.line}"))
        }

        // ---- Missed calls and messages ----------------------------------------------------------
        alerts.filter { it.kind == AlertKind.MissedCall }.maxByOrNull { it.time }?.let { a ->
            val age = (now - a.time).coerceAtLeast(0L) / 60_000f
            val acts = listOfNotNull(
                a.call?.let { GlanceAction(GlanceActionKind.CallBack, "Call back", a.key, it.index, a.pkg) }
                    ?: GlanceAction(GlanceActionKind.OpenNotification, "Open missed call", a.key, pkg = a.pkg),
                a.reply?.let { GlanceAction(GlanceActionKind.Reply, "Message", a.key, it.index, a.pkg) },
            )
            add(GlanceCandidate("alert:${a.key}", GlanceKind.MissedCall, ChipKind.Needs, t("Missed call · ${a.who}", "Missed call"),
                0.1f + 0.7f * exp(-age / 45f), 0.9f, a.pkg, GlanceDetail(t("Missed call from ${a.who}", "Missed call"), null, null, acts),
                signature = "alert:${a.key}|${a.time}", notificationKey = a.key))
        }
        alerts.filter { it.kind == AlertKind.Message }.maxByOrNull { it.time }?.let { a ->
            val age = (now - a.time).coerceAtLeast(0L) / 60_000f
            val people = a.people.coerceAtLeast(1)
            val acts = listOfNotNull(
                a.reply?.let { GlanceAction(GlanceActionKind.Reply, "Reply", a.key, it.index, a.pkg) },
                a.markRead?.let { GlanceAction(GlanceActionKind.MarkRead, it.label.ifBlank { "Mark read" }, a.key, it.index, a.pkg) },
                GlanceAction(GlanceActionKind.OpenNotification, "Open", a.key, pkg = a.pkg),
            )
            add(GlanceCandidate("alert:${a.key}", GlanceKind.Message, ChipKind.Needs,
                t("${a.who}: ${a.text}".take(60), if (people == 1) "Message from 1 contact" else "Messages from $people contacts"),
                0.05f + 0.55f * exp(-age / 20f), 0.45f + 0.5f * notificationEngagement(a.pkg).coerceIn(0f, 1f), a.pkg,
                GlanceDetail(t(a.who, "Message"), if (hidden) null else a.text.take(140), null, acts),
                signature = "alert:${a.key}|${a.time}|$people", notificationKey = a.key))
        }
        if (needs > 0) {
            val first = needItems.firstOrNull()
            add(GlanceCandidate("needs", GlanceKind.Needs, ChipKind.Needs,
                if (hidden || first == null) (if (needs == 1) "Message from 1 contact" else "$needs need you") else "${first.sender} is waiting · ${first.text}".take(60),
                0.4f + 0.08f * minOf(needs, 3), 0.75f, first?.pkg,
                GlanceDetail(if (hidden || first == null) "$needs need you" else first.sender, first?.takeIf { !hidden }?.reason, null, listOfNotNull(
                    first?.let { GlanceAction(GlanceActionKind.OpenNotification, "Open", it.key, pkg = it.pkg) },
                    GlanceAction(GlanceActionKind.Notifications, "Notifications"),
                )), signature = "needs|$needs|${first?.key}", notificationKey = first?.key))
        }

        // ---- Media and headphones ---------------------------------------------------------------
        val headphonesFor = if (device.headphones != null && device.headphonesSince > 0L) (now - device.headphonesSince) / 60_000f else null
        val mediaRelevant = media?.takeIf(::mediaRelevant)
        val output = device.headphones?.let { GlanceAction(GlanceActionKind.OutputPicker, "Output") }
        mediaRelevant?.let { m ->
            val freshPhones = headphonesFor != null && headphonesFor < 10f
            val u = when { m.playing -> 0.35f; freshPhones -> 0.45f; else -> 0.12f }
            val activity = (if (device.headphones != null) 1.2f else 1f) * (if (inMeeting) 0.7f else 1f)
            val line = when {
                m.playing -> t(listOf(m.title, m.artist).filter { it.isNotBlank() }.joinToString(" · "), "Playing")
                freshPhones -> t("Resume · ${m.title}", "Resume playback")
                else -> t("Paused · ${m.title}", "Paused")
            }
            add(GlanceCandidate("media:${m.pkg}", GlanceKind.Media, ChipKind.Media, line, u, 0.6f, m.pkg,
                GlanceDetail(t(m.title, if (m.playing) "Playing" else "Paused"), t(m.artist, "").ifBlank { null }, null, listOfNotNull(
                    GlanceAction(GlanceActionKind.PlayPause, if (m.playing) "Pause" else if (freshPhones) "Resume" else "Play", pkg = m.pkg),
                    GlanceAction(GlanceActionKind.NextTrack, "Next", pkg = m.pkg),
                    output,
                )), activity, signature = "media:${m.pkg}|${m.playing}"))
        }
        if (headphonesFor != null && headphonesFor in 0f..10f && mediaRelevant == null) {
            add(GlanceCandidate("headphones", GlanceKind.Headphones, ChipKind.Headphones, t("${device.headphones} connected", "Headphones connected"),
                0.15f + 0.35f * exp(-headphonesFor / 4f), 0.6f,
                detail = GlanceDetail(if (hidden) "Headphones connected" else "${device.headphones} connected", null, null, listOfNotNull(output)), activity = if (inMeeting) 0.7f else 1f, signature = "headphones|${device.headphones}|${device.headphonesSince}"))
        }

        // ---- Battery ----------------------------------------------------------------------------
        val pct = device.batteryPct
        if (pct >= 0 && device.plugged) {
            val usage = GlanceAction(GlanceActionKind.BatteryUsage, "Battery")
            if (pct >= 100) {
                add(GlanceCandidate("charged", GlanceKind.Charged, ChipKind.Charging, "Fully charged", 0.3f, 0.55f,
                    detail = GlanceDetail("Fully charged", null, 1f, listOf(usage)), signature = "charged|${device.pluggedSince}"))
            } else {
                val since = if (device.pluggedSince > 0L) (now - device.pluggedSince) / 60_000f else 60f
                val left = device.chargeLeftMs.takeIf { it > 0 }?.let { " · ${duration(it)} to full" } ?: ""
                add(GlanceCandidate("charging", GlanceKind.Charging, ChipKind.Charging, "Charging · $pct%$left",
                    0.06f + 0.4f * exp(-since / 2f), 0.5f,
                    detail = GlanceDetail("Charging · $pct%", device.chargeLeftMs.takeIf { it > 0 }?.let { "Full at ${formatTime(now + it)}" }, pct / 100f, listOf(usage)),
                    signature = "charging|${device.pluggedSince}"))
            }
        } else if (pct in 0..20) {
            add(GlanceCandidate("battery", GlanceKind.LowBattery, ChipKind.Battery, "$pct% battery" + if (device.powerSave) " · saver on" else "",
                0.3f + 0.6f * (20 - pct) / 20f, 0.85f,
                detail = GlanceDetail("$pct% battery left", if (device.powerSave) "Battery saver is on" else null, pct / 100f, listOfNotNull(
                    GlanceAction(GlanceActionKind.BatterySaver, "Battery saver").takeIf { !device.powerSave },
                    GlanceAction(GlanceActionKind.BatteryUsage, "Usage"),
                )), signature = "battery|" + when { pct <= 5 -> 5; pct <= 10 -> 10; else -> 20 }))
        }

        // ---- Codes and the situation ------------------------------------------------------------
        code?.takeIf { GlanceRelevance.codeIsFresh(now, it.time) }?.let { c ->
            val age = (now - c.time).coerceAtLeast(0L) / 60_000f
            add(GlanceCandidate("code:${c.key}", GlanceKind.Code, ChipKind.Code, t("Code ${c.code}", "Verification code"),
                0.9f * exp(-age / 4f), 0.9f, c.pkg,
                GlanceDetail(t("Code ${c.code}", "Verification code"), null, null, listOf(GlanceAction(GlanceActionKind.CopyCode, "Copy", c.code))),
                signature = "code:${c.key}|${c.code}", notificationKey = c.key))
        }

    }

    private val DIRECT_ACTIONS = setOf(
        GlanceActionKind.JoinCall, GlanceActionKind.Directions, GlanceActionKind.PlayPause,
        GlanceActionKind.Reply, GlanceActionKind.CallBack, GlanceActionKind.CopyCode, GlanceActionKind.BatterySaver,
    )
    private val PROMINENT_KINDS = setOf(GlanceKind.Navigation, GlanceKind.Call, GlanceKind.EventSoon, GlanceKind.Timer, GlanceKind.MissedCall)
    private val ARRIVING = Regex("""\b(arriving|nearby|\d+\s*min|out for delivery|almost there)\b""", RegexOption.IGNORE_CASE)

    private fun startOfDay(now: Long) = Calendar.getInstance().apply {
        timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun defaultTime(t: Long): String = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(t))

    private fun duration(ms: Long): String {
        val totalMin = (ms / 60_000).coerceAtLeast(1)
        val h = totalMin / 60; val m = totalMin % 60
        return when { h == 0L -> "${m}m"; m == 0L -> "${h}h"; else -> "${h}h ${m}m" }
    }
}
