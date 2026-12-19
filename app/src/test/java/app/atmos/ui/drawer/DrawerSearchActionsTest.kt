package app.atmos.ui.drawer

import android.content.Intent
import android.provider.AlarmClock
import app.atmos.search.Calculator
import app.atmos.search.SearchResult
import app.atmos.search.TypedCommand
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DrawerSearchActionsTest {
    @Test fun typedSideEffectsAndWebNeverRunOnEnterAndStaleResultsAreIgnored() {
        val command = SearchResult.Typed(TypedCommand.Dial("1234"))
        assertNull(DrawerSearchSnapshot("call 1234", listOf(command)).enterTarget("call 1234"))
        val web = SearchResult.Web("a query", Intent(Intent.ACTION_WEB_SEARCH))
        assertNull(DrawerSearchSnapshot("a query", listOf(web)).enterTarget("a query"))
        val calc = SearchResult.Calc("15% of 850", "127.5")
        val typed = DrawerSearchSnapshot("15% of 850", listOf(calc, web))
        assertEquals(calc, typed.enterTarget("15% of 850"))
        assertNull(typed.enterTarget("15% of 8500"))
        assertEquals("127.5", Calculator.evaluate("15% of 850"))
        assertEquals("3", Calculator.evaluate("13 % 5"))
    }

    @Test fun phoneIntentsOpenDialerAndAlarmRequiresClockReview() {
        val dial = commandIntent(TypedCommand.Dial("+9779812345678"))!!
        assertEquals(Intent.ACTION_DIAL, dial.action)
        assertEquals("tel", dial.data?.scheme)
        assertNull(commandIntent(TypedCommand.PickContact("Mom")))
        val alarm = commandIntent(TypedCommand.Alarm(7, 0, "Wake"))!!
        assertEquals(AlarmClock.ACTION_SET_ALARM, alarm.action)
        assertFalse(alarm.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, true))
        assertFalse(alarm.hasExtra(AlarmClock.EXTRA_DAYS))
    }

    @Test fun tomorrowReminderUsesLocalCalendarDateAcrossDaylightSaving() {
        val zone = ZoneId.of("America/New_York")
        val now = Instant.parse("2025-03-08T22:00:00Z").toEpochMilli()
        val tomorrow = TypedCommand.Reminder("submit", null, tomorrow = true)
        assertEquals(Instant.parse("2025-03-09T13:00:00Z").toEpochMilli(), reminderDue(tomorrow, now, zone))
        assertEquals(now + 20_000L, reminderDue(TypedCommand.Reminder("submit", 20), now, zone))
    }

    @Test fun clockTimePreviewRollsOnlyWhenDayWasUnspecifiedAndNeverRunsOnEnter() {
        val now = Instant.parse("2025-03-08T22:00:00Z").toEpochMilli()
        val zone = ZoneId.of("America/New_York")
        val cmd = TypedCommand.Reminder("stretch", null, localMinute = 7 * 60)
        val due = reminderDue(cmd, now, zone)
        assertEquals(Instant.parse("2025-03-09T11:00:00Z").toEpochMilli(), due)
        assertNull(reminderDue(cmd.copy(today = true), now, zone))
        assertTrue(describeCommand(cmd, emptyList(), false, due).canRun)
        assertFalse(describeCommand(cmd.copy(today = true), emptyList(), false, null).canRun)
        val query = "remind me to stretch at 7 am"
        assertNull(DrawerSearchSnapshot(query, listOf(SearchResult.Typed(cmd))).enterTarget(query))
    }
}
