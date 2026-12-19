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
}
