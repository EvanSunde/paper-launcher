package app.atmos

import android.app.Notification
import app.atmos.data.ChipKind
import app.atmos.data.DeviceFacts
import app.atmos.data.GlanceActionKind
import app.atmos.data.GlanceKind
import app.atmos.data.GlanceMemory
import app.atmos.data.GlanceState
import app.atmos.notify.AlertItem
import app.atmos.notify.AlertKind
import app.atmos.notify.LiveItem
import app.atmos.notify.LiveKind
import app.atmos.notify.MediaState
import app.atmos.notify.NotifAction
import app.atmos.notify.classifyLive
import app.atmos.station.Event
import app.atmos.ui.home.GlanceCandidate
import app.atmos.ui.home.GlanceComposer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar

/** The glance as an information surface: scoring, hysteresis and learning across everyday situations. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GlanceRankingTest {
    private val min = 60_000L
    /** Wednesday 16 December 2026, at [h]:[m] local time. */
    private fun at(h: Int, m: Int = 0) = Calendar.getInstance().apply { clear(); set(2026, Calendar.DECEMBER, 16, h, m) }.timeInMillis
    private val now = at(14)

    private fun event(id: Long, inMin: Long, lengthMin: Long = 30, join: String? = null, location: String? = null) =
        Event(id, "Design review", now + inMin * min, now + (inMin + lengthMin) * min, false, location, join, 0)
    private fun media(playing: Boolean) = MediaState("demo.music", "Midnight City", "Lo-fi Nights", null, playing, 0, 0, 0)
    private fun live(kind: LiveKind, title: String, text: String = "", progress: Float? = null, endsAt: Long? = null, actions: List<NotifAction> = emptyList()) =
        LiveItem("k-$title", "demo.app", title, text, progress, null, null, now - min, kind = kind, endsAt = endsAt, actions = actions)

    private fun compose(
        status: GlanceState = GlanceState(), live: List<LiveItem> = emptyList(), media: MediaState? = null, events: List<Event> = emptyList(),
        alerts: List<AlertItem> = emptyList(), context: String? = null, hidden: Boolean = false, memory: GlanceMemory? = null, at: Long = now,
    ) = GlanceComposer.compose(status, live, 0, media, null, events, context, at, alerts = alerts, hidden = hidden, memory = memory)

    @Test fun eventInFiveMinutesBeatsPausedMedia() {
        val g = compose(media = media(playing = false), events = listOf(event(1, 5, join = "https://meet.google.com/abc-defg-hij")))
        assertEquals(GlanceKind.EventSoon, g.surface)
        assertEquals("Design review in 5 min", g.line)
        assertTrue("A meeting about to start opens its detail", g.prominent)
        assertEquals(GlanceActionKind.JoinCall, g.detail!!.actions.first().kind)
    }

    @Test fun activeNavigationOutranksAnEventThreeHoursAway() {
        val g = compose(live = listOf(live(LiveKind.Navigation, "Turn left onto MG Road", "350 m")), events = listOf(event(2, 180)))
        assertEquals(GlanceKind.Navigation, g.surface)
        // Without navigation, the far event is only a gentle "Next:" line.
        val calm = compose(events = listOf(event(2, 180)))
        assertEquals(GlanceKind.EventLater, calm.surface)
        assertTrue(calm.line!!.startsWith("Next: Design review"))
    }

    @Test fun timerEndingSoonOutranksPlayingMedia() {
        val timer = live(LiveKind.Timer, "Timer", endsAt = now + 2 * min, actions = listOf(NotifAction("Pause", 0), NotifAction("+1:00", 1)))
        val g = compose(live = listOf(timer), media = media(playing = true))
        assertEquals(GlanceKind.Timer, g.surface)
        assertEquals("Timer · 2 min left", g.line)
        val kinds = g.detail!!.actions.map { it.kind }
        assertEquals(listOf(GlanceActionKind.NotifAction, GlanceActionKind.NotifAction, GlanceActionKind.OpenTimers), kinds)
    }

    @Test fun deliveryOutranksADownload() {
        val g = compose(live = listOf(live(LiveKind.Download, "report.pdf", progress = 0.4f), live(LiveKind.Delivery, "Food order", "Arriving in 6 min", progress = 0.7f)))
        assertEquals(GlanceKind.Delivery, g.surface)
    }

    @Test fun freshMissedCallOutranksChargingAndOffersCallBack() {
        val call = AlertItem("c1", "demo.dialer", AlertKind.MissedCall, "Mom", "", now - 3 * min, call = NotifAction("Call back", 0, Notification.Action.SEMANTIC_ACTION_CALL))
        val charging = GlanceState(device = DeviceFacts(batteryPct = 55, plugged = true, pluggedSince = now - 30 * min))
        val g = compose(status = charging, alerts = listOf(call))
        assertEquals(GlanceKind.MissedCall, g.surface)
        assertEquals("Missed call · Mom", g.line)
        assertEquals(GlanceActionKind.CallBack, g.detail!!.actions.first().kind)
    }

    @Test fun messageOffersReplyAndMarkReadAndHidesTextWhenPrivate() {
        val msg = AlertItem("m1", "demo.chat", AlertKind.Message, "Rahul", "Can you send the slides?", now - 2 * min,
            reply = NotifAction("Reply", 0, reply = true), markRead = NotifAction("Mark as read", 1, Notification.Action.SEMANTIC_ACTION_MARK_AS_READ))
        val open = compose(alerts = listOf(msg))
        assertEquals(GlanceKind.Message, open.surface)
        assertEquals(listOf(GlanceActionKind.Reply, GlanceActionKind.MarkRead, GlanceActionKind.OpenNotification), open.detail!!.actions.map { it.kind })
        val hidden = compose(alerts = listOf(msg), hidden = true)
        assertEquals("Message from 1 contact", hidden.line)
        assertFalse(hidden.detail!!.title.contains("Rahul"))
        assertNull(hidden.detail!!.subtitle)
    }

    @Test fun privateEventShowsOnlyItsKind() {
        val g = compose(events = listOf(event(3, 10, location = "Room 4")), hidden = true)
        assertEquals("Event in 10 min", g.line)
        assertFalse(g.detail!!.subtitle.orEmpty().contains("Room"))
    }

    @Test fun lowBatteryOffersSaverAndBeatsTheSituation() {
        val g = compose(status = GlanceState(device = DeviceFacts(batteryPct = 8)), context = "Work")
        assertEquals(GlanceKind.LowBattery, g.surface)
        assertEquals(GlanceActionKind.BatterySaver, g.detail!!.actions.first().kind)
    }

    @Test fun chargingShowsWhenJustPluggedThenStaysCalm() {
        val fresh = compose(status = GlanceState(device = DeviceFacts(batteryPct = 40, plugged = true, chargeLeftMs = 50 * min, pluggedSince = now - 10_000)))
        assertEquals(GlanceKind.Charging, fresh.surface)
        assertEquals("Charging · 40% · 50m to full", fresh.line)
        val later = compose(status = GlanceState(device = DeviceFacts(batteryPct = 60, plugged = true, pluggedSince = now - 60 * min)))
        assertNull("An hour on the charger is not news", later.line)
    }

    @Test fun headphonesJustConnectedOfferResumeAndOutput() {
        val phones = GlanceState(device = DeviceFacts(headphones = "Buds Air", headphonesSince = now - min))
        val g = compose(status = phones, media = media(playing = false))
        assertEquals(GlanceKind.Media, g.surface)
        assertEquals("Resume · Midnight City", g.line)
        assertTrue(g.detail!!.actions.any { it.kind == GlanceActionKind.OutputPicker })
        // Long after connecting, paused media sinks back.
        val stale = GlanceState(device = DeviceFacts(headphones = "Buds Air", headphonesSince = now - 90 * min))
        assertEquals(0.12f * 0.6f, GlanceComposer.candidates(stale, emptyList(), 0, media(false), null, emptyList(), null, now)
            .first { it.kind == GlanceKind.Media }.let { it.urgency * it.importance }, 1e-4f)
    }

    @Test fun morningFirstAppointmentIsCalledFirst() {
        val morning = at(7, 30)
        val e = Event(9, "Standup", morning + 90 * min, morning + 105 * min, false, null, null, 0)
        val g = compose(events = listOf(e), at = morning)
        assertTrue(g.line!!.startsWith("First: Standup"))
    }

    @Test fun tonightsAlarmMattersMoreInTheEvening() {
        val evening = at(22)
        val alarm = GlanceState(device = DeviceFacts(alarmAt = evening + 8 * 60 * min))
        val cands = { t: Long -> GlanceComposer.candidates(alarm, emptyList(), 0, null, null, emptyList(), null, t).first { it.kind == GlanceKind.Alarm } }
        assertTrue(GlanceComposer.score(cands(evening)) > GlanceComposer.score(cands(at(13))))
        assertEquals(GlanceKind.Alarm, compose(status = alarm, media = media(playing = false), at = evening).surface)
    }

    @Test fun hysteresisHoldsTheLineBetweenNearEqualItems() {
        val a = GlanceCandidate("a", GlanceKind.Sports, ChipKind.Live, "Score", 0.5f, 0.6f)
        val b = GlanceCandidate("b", GlanceKind.Download, ChipKind.Live, "Download", 0.52f, 0.6f)
        val neutral = { _: GlanceCandidate -> 1f }
        assertEquals("b", GlanceComposer.pick(listOf(a, b), neutral, held = null)!!.first.id)
        assertEquals("A slightly better challenger does not replace what is shown", "a", GlanceComposer.pick(listOf(a, b), neutral, held = "a")!!.first.id)
        val c = b.copy(id = "c", urgency = 0.7f)
        assertEquals("A clearly better one does", "c", GlanceComposer.pick(listOf(a, c), neutral, held = "a")!!.first.id)
        assertEquals("A vanished item releases the line", "b", GlanceComposer.pick(listOf(b), neutral, held = "a")!!.first.id)
    }

    @Test fun composeKeepsTheHeldItemAcrossUpdates() {
        val memory = GlanceMemory()
        val progress = live(LiveKind.Progress, "Backing up photos", progress = 0.3f)
        val parcel = live(LiveKind.Delivery, "Parcel", "Shipped")
        // On its own merits the parcel is a touch more relevant...
        assertEquals(GlanceKind.Delivery, compose(live = listOf(progress, parcel)).surface)
        // ...but not by enough to replace a line that is already showing.
        assertEquals(GlanceKind.Progress, compose(live = listOf(progress), memory = memory).surface)
        assertEquals(GlanceKind.Progress, compose(live = listOf(progress, parcel), memory = memory).surface)
    }

    @Test fun ignoredKindDecaysAndTappedKindRises() {
        val memory = GlanceMemory()
        val media = GlanceCandidate("m", GlanceKind.Media, ChipKind.Media, "Song", 0.5f, 0.6f)
        val sports = GlanceCandidate("s", GlanceKind.Sports, ChipKind.Live, "Score", 0.5f, 0.55f)
        val habit = { c: GlanceCandidate -> memory.habit(c.kind, c.pkg) }
        assertEquals("m", GlanceComposer.pick(listOf(media, sports), habit, null)!!.first.id)
        var t = now
        repeat(8) { memory.ignored(GlanceKind.Media, null, t); t += 31 * min }
        assertTrue(memory.kindFactor(GlanceKind.Media) < 0.8f)
        assertEquals("s", GlanceComposer.pick(listOf(media, sports), habit, null)!!.first.id)
        // Ignores within half an hour count once, so a busy evening does not bury a kind.
        val before = memory.kindFactor(GlanceKind.Sports)
        repeat(5) { memory.ignored(GlanceKind.Sports, null, t + it * min) }
        assertTrue(memory.kindFactor(GlanceKind.Sports) > 0.85f * before)
        repeat(3) { memory.tapped(GlanceKind.Media, null, t) }
        assertTrue(memory.kindFactor(GlanceKind.Media) > 0.8f)
    }

    @Test fun aLineSeenAndLeftAloneCountsAsIgnored() {
        val memory = GlanceMemory()
        memory.shown("x", GlanceKind.Download, "demo.files", now)
        memory.left(now + 5_000)
        assertTrue(memory.kindFactor(GlanceKind.Download) < 1f)
        memory.shown("y", GlanceKind.Message, "demo.chat", now + 60 * min)
        memory.tapped(GlanceKind.Message, "demo.chat", now + 60 * min + 1_000)
        memory.left(now + 61 * min)
        assertTrue(memory.kindFactor(GlanceKind.Message) > 1f)
    }

    @Test fun engagementPersists() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("glance-test", 0)
        prefs.edit().clear().commit()
        GlanceMemory(prefs).tapped(GlanceKind.Delivery, "demo.food", now)
        assertTrue(GlanceMemory(prefs).kindFactor(GlanceKind.Delivery) > 1f)
        assertTrue(GlanceMemory(prefs).appFactor("demo.food") > 1f)
    }

    @Test fun nothingRelevantLeavesTheCalmDefault() {
        val g = compose()
        assertNull(g.line); assertNull(g.detail); assertFalse(g.prominent)
    }

    @Test fun liveNotificationsAreClassifiedFromStandardFacts() {
        assertEquals(LiveKind.Navigation, classifyLive(Notification.CATEGORY_NAVIGATION, "demo.maps", "Turn left", false, false, false))
        assertEquals(LiveKind.Call, classifyLive(Notification.CATEGORY_CALL, "demo.dialer", "Mom", false, true, false))
        assertEquals(LiveKind.Timer, classifyLive(null, "com.google.android.deskclock", "4:58", false, true, false))
        assertEquals(LiveKind.Delivery, classifyLive(null, "demo.food", "Arriving", true, false, true))
        assertEquals(LiveKind.Sports, classifyLive(null, "demo.sport", "IND vs AUS · IND 182/4 (18.2 ov)", false, false, false))
        assertEquals(LiveKind.Sports, classifyLive(Notification.CATEGORY_EVENT, "demo.sport", "Arsenal 2 - 1 Chelsea · 67' live", false, false, false))
        assertEquals(LiveKind.Download, classifyLive(Notification.CATEGORY_PROGRESS, "demo.files", "report.pdf", true, false, false))
        assertEquals(LiveKind.Progress, classifyLive(null, "demo.backup", "Backing up photos", true, false, false))
    }
}
