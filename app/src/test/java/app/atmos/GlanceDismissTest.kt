package app.atmos

import android.app.Notification
import android.os.Process
import android.service.notification.StatusBarNotification
import app.atmos.data.ChipKind
import app.atmos.data.DeviceFacts
import app.atmos.data.GlanceDismissals
import app.atmos.data.GlanceKind
import app.atmos.data.GlanceMemory
import app.atmos.data.GlanceState
import app.atmos.data.StatusChip
import app.atmos.notify.AlertItem
import app.atmos.notify.AlertKind
import app.atmos.notify.LiveItem
import app.atmos.notify.LiveKind
import app.atmos.notify.canClear
import app.atmos.station.Event
import app.atmos.ui.home.GlanceComposer
import app.atmos.ui.home.GlanceSwipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar

/** Swiping glance items away: what stays hidden, for how long, and what the glance learns from it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GlanceDismissTest {
    private val min = 60_000L
    private val now = Calendar.getInstance().apply { clear(); set(2026, Calendar.DECEMBER, 16, 14, 0) }.timeInMillis

    private fun message(time: Long, people: Int = 1) =
        AlertItem("m1", "demo.chat", AlertKind.Message, "Rahul", "Can you send the slides?", time, people = people)
    private val charging = GlanceState(device = DeviceFacts(batteryPct = 60, plugged = true, pluggedSince = now - 2 * min))

    private fun compose(
        alerts: List<AlertItem> = emptyList(), events: List<Event> = emptyList(), live: List<LiveItem> = emptyList(),
        status: GlanceState = charging, dismissals: GlanceDismissals, at: Long = now, memory: GlanceMemory? = null,
    ) = GlanceComposer.compose(status, live, 0, null, null, events, null, at, alerts = alerts, dismissals = dismissals, memory = memory)

    /** Swipes the line the way the controller does. */
    private fun swipe(g: GlanceState, d: GlanceDismissals, snooze: Boolean, at: Long = now) {
        val id = g.id!!
        if (snooze) d.snooze(id, g.signature ?: id, at, GlanceDismissals.snoozeUntil(at, g.startsAt)) else d.dismiss(id, g.signature ?: id, at)
    }

    @Test fun dismissedItemStaysHiddenUntilItsContentChanges() {
        val d = GlanceDismissals()
        val first = compose(alerts = listOf(message(now - min)), dismissals = d)
        assertEquals(GlanceKind.Message, first.surface)
        assertEquals("m1", first.notificationKey)
        swipe(first, d, snooze = false)

        val next = compose(alerts = listOf(message(now - min)), dismissals = d)
        assertEquals("The next item takes the line", GlanceKind.Charging, next.surface)
        // Minutes passing change the wording and scores, not the content: still hidden.
        assertNotEquals(GlanceKind.Message, compose(alerts = listOf(message(now - min)), dismissals = d, at = now + 20 * min).surface)
        // A new message in the same conversation is news: it comes back.
        assertEquals(GlanceKind.Message, compose(alerts = listOf(message(now + 2 * min)), dismissals = d, at = now + 3 * min).surface)
    }

    @Test fun dismissalLapsesAfterADay() {
        val d = GlanceDismissals()
        val g = compose(alerts = listOf(message(now - min)), dismissals = d)
        swipe(g, d, snooze = false)
        assertTrue(d.isHidden(g.id!!, g.signature!!, now + 23 * 60 * min))
        assertFalse(d.isHidden(g.id!!, g.signature!!, now + 24 * 60 * min))
    }

    @Test fun deliveryComesBackWhenItsStateChanges() {
        val d = GlanceDismissals()
        fun food(text: String) = LiveItem("f1", "demo.food", "Food order", text, null, null, null, now - min, kind = LiveKind.Delivery)
        val g = compose(live = listOf(food("Preparing your order")), dismissals = d)
        assertEquals(GlanceKind.Delivery, g.surface)
        swipe(g, d, snooze = false)
        assertNotEquals(GlanceKind.Delivery, compose(live = listOf(food("Still preparing")), dismissals = d).surface)
        assertEquals(GlanceKind.Delivery, compose(live = listOf(food("Arriving in 4 min")), dismissals = d).surface)
    }

    @Test fun snoozeExpiresAfterAnHour() {
        val d = GlanceDismissals()
        val g = compose(alerts = listOf(message(now - min)), dismissals = d)
        swipe(g, d, snooze = true)
        assertTrue(d.isSnoozed(g.id!!))
        assertNotEquals(GlanceKind.Message, compose(alerts = listOf(message(now - min)), dismissals = d, at = now + 59 * min).surface)
        assertTrue(d.isHidden(g.id!!, g.signature!!, now + 59 * min))
        assertFalse(d.isHidden(g.id!!, g.signature!!, now + 60 * min))
    }

    @Test fun eventSnoozeEndsTenMinutesBeforeItStarts() {
        val d = GlanceDismissals()
        val begin = now + 3 * 60 * min
        val e = Event(7, "Design review", begin, begin + 30 * min, false, null, null, 0)
        val g = compose(events = listOf(e), status = GlanceState(), dismissals = d)
        assertEquals(GlanceKind.EventLater, g.surface)
        assertEquals(begin, g.startsAt)
        swipe(g, d, snooze = true)
        assertEquals(null, compose(events = listOf(e), status = GlanceState(), dismissals = d, at = now + 61 * min).surface)
        assertEquals(null, compose(events = listOf(e), status = GlanceState(), dismissals = d, at = begin - 11 * min).surface)
        // Ten minutes before, it is back (and is now "soon").
        assertEquals(GlanceKind.EventSoon, compose(events = listOf(e), status = GlanceState(), dismissals = d, at = begin - 10 * min).surface)
    }

    @Test fun snoozeTimes() {
        val h = GlanceDismissals.HOUR
        assertEquals(now + h, GlanceDismissals.snoozeUntil(now))
        assertEquals(now + 50 * min, GlanceDismissals.snoozeUntil(now, startsAt = now + 60 * min))
        assertEquals("Closer than 10 minutes: until it starts", now + 5 * min, GlanceDismissals.snoozeUntil(now, startsAt = now + 5 * min))
        assertEquals("Already started: an hour", now + h, GlanceDismissals.snoozeUntil(now, startsAt = now - 5 * min))
    }

    @Test fun swipesTeachTheGlanceAndUndoTakesItBack() {
        val memory = GlanceMemory()
        memory.dismissed(GlanceKind.Message, "demo.chat", now)
        val afterDismiss = memory.kindFactor(GlanceKind.Message)
        assertTrue("A dismissal is a strong ignore", afterDismiss < 0.85f)
        assertTrue(memory.appFactor("demo.chat") < 1f)

        val passive = GlanceMemory().apply { ignored(GlanceKind.Message, null, now) }
        assertTrue("Stronger than leaving it alone", afterDismiss < passive.kindFactor(GlanceKind.Message))

        val snoozed = GlanceMemory().apply { dismissed(GlanceKind.Message, null, now, GlanceMemory.SNOOZE_WEIGHT) }
        assertTrue("A snooze is a lighter signal", snoozed.kindFactor(GlanceKind.Message) in afterDismiss..1f)

        // Not throttled like passive ignores: two swipes in a row both count.
        memory.dismissed(GlanceKind.Message, "demo.chat", now + min)
        assertTrue(memory.kindFactor(GlanceKind.Message) < afterDismiss)

        memory.undoDismissed(GlanceKind.Message, "demo.chat")
        memory.undoDismissed(GlanceKind.Message, "demo.chat")
        assertEquals(1f, memory.kindFactor(GlanceKind.Message), 1e-4f)
    }

    @Test fun aDismissedKindRanksLower() {
        val memory = GlanceMemory()
        repeat(3) { memory.dismissed(GlanceKind.Charging, null, now + it * min) }
        assertTrue(memory.habit(GlanceKind.Charging, null) < 0.8f)
    }

    @Test fun undoRestoresAtOnce() {
        val d = GlanceDismissals()
        val g = compose(alerts = listOf(message(now - min)), dismissals = d)
        swipe(g, d, snooze = false)
        d.restore(g.id!!)
        assertEquals(GlanceKind.Message, compose(alerts = listOf(message(now - min)), dismissals = d).surface)
    }

    @Test fun dismissalsSurviveARestart() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("glance-dismiss-test", 0)
        GlanceDismissals(prefs).dismiss("alert:m1", "sig", now)
        GlanceDismissals(prefs).snooze("chip:Ringer", "Silent", now, now + 60 * min)
        val reloaded = GlanceDismissals(prefs)
        assertTrue(reloaded.isHidden("alert:m1", "sig", now + min))
        assertTrue(reloaded.isSnoozed("chip:Ringer"))
        assertFalse(reloaded.isHidden("alert:m1", "other", now + min))
    }

    @Test fun chipsComeBackOnlyWhenTheyMatter() {
        val d = GlanceDismissals()
        fun battery(p: Int) = GlanceState(chips = listOf(StatusChip(ChipKind.Battery, "$p% battery", warning = true)))
        val chip = battery(18).chips.single()
        d.dismiss(GlanceComposer.chipId(chip), GlanceComposer.chipSignature(chip), now)
        val compose = { s: GlanceState -> GlanceComposer.compose(s, emptyList(), 0, null, null, emptyList(), null, now, dismissals = d) }
        assertTrue(compose(battery(15)).chips.none { it.kind == ChipKind.Battery })
        assertTrue("At 10% the battery chip returns", compose(battery(9)).chips.any { it.kind == ChipKind.Battery })
    }

    @Test fun swipeOutcome() {
        val commit = 100f; val fling = 1000f; val slop = 8f
        assertEquals(0, GlanceSwipe.outcome(60f, 200f, commit, fling, slop))
        assertEquals(1, GlanceSwipe.outcome(120f, 0f, commit, fling, slop))
        assertEquals(-1, GlanceSwipe.outcome(-120f, 0f, commit, fling, slop))
        assertEquals("A quick flick commits early", 1, GlanceSwipe.outcome(30f, 1500f, commit, fling, slop))
        assertEquals("Flung back toward the start: springs back", 0, GlanceSwipe.outcome(120f, -900f, commit, fling, slop))
        assertTrue("Resistance: the surface trails the finger", GlanceSwipe.follow(200f, 300f) < 200f)
    }

    @Test fun onlyClearableNotificationsAreCleared() {
        val ctx = RuntimeEnvironment.getApplication()
        fun sbn(n: Notification) = StatusBarNotification("demo.chat", "demo.chat", 1, null, 0, 0, 0, n, Process.myUserHandle(), now)
        val plain = Notification.Builder(ctx, "c").setContentTitle("Hi").build()
        assertTrue(canClear(sbn(plain)))
        val ongoing = Notification.Builder(ctx, "c").setContentTitle("Navigating").setOngoing(true).build()
        assertFalse(canClear(sbn(ongoing)))
        val service = Notification.Builder(ctx, "c").setContentTitle("Sync").build().apply { flags = flags or Notification.FLAG_FOREGROUND_SERVICE }
        assertFalse(canClear(sbn(service)))
    }
}
