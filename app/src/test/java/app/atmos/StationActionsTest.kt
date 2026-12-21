package app.atmos

import android.provider.AlarmClock
import app.atmos.station.Reminders
import app.atmos.station.timerIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StationActionsTest {
    @Test fun presetTimersUseSecondsAndCustomOpensThePicker() {
        val preset = timerIntent(25)
        assertEquals(AlarmClock.ACTION_SET_TIMER, preset.action)
        assertEquals(1500, preset.getIntExtra(AlarmClock.EXTRA_LENGTH, 0))
        assertTrue(preset.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false))
        assertFalse(timerIntent(null).hasExtra(AlarmClock.EXTRA_LENGTH))
        assertFalse(timerIntent(null).hasExtra(AlarmClock.EXTRA_SKIP_UI))
    }

    @Test fun snoozingKeepsTheReminderAndPersistsItsNewTime() {
        val context = RuntimeEnvironment.getApplication()
        val reminders = Reminders(context)
        val old = reminders.add("Tea", null)
        val later = System.currentTimeMillis() + 900_000L
        reminders.reschedule(old.id, later)
        assertEquals(old.copy(time = later), Reminders(context).items.value.single())
        reminders.toggle(old.id)
        reminders.reschedule(old.id, later + 1000L)
        assertEquals(old.copy(done = true, time = later), Reminders(context).items.value.single())
    }
}
