package app.atmos.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TypedCommandParserTest {
    @Test fun timerUsesBoundedExactUnits() {
        assertEquals(TypedCommand.Timer(3662, "Tea"), TypedCommandParser.parse("Set a timer for 1h 1 min 2 secs called Tea"))
        for (q in listOf("timer", "timer 1", "timer 0s", "timer 30h", "timer 9999999999m", "timer 2m 3m", "timer 5m please")) {
            assertNull(q, TypedCommandParser.parse(q))
        }
    }

    @Test fun alarmUnderstandsNoonAndMidnightButDoesNotPretendToSupportDates() {
        assertEquals(TypedCommand.Alarm(0, 0, null), TypedCommandParser.parse("alarm 12am"))
        assertEquals(TypedCommand.Alarm(12, 45, "Lunch"), TypedCommandParser.parse("alarm for 12:45 pm named Lunch"))
        assertEquals(TypedCommand.Alarm(23, 5, null), TypedCommandParser.parse("alarm 23:05"))
        for (q in listOf("alarm 0pm", "alarm 13am", "alarm 24:00", "alarm 8:60", "alarm 8 tomorrow")) assertNull(q, TypedCommandParser.parse(q))
    }

    @Test fun dialUsesPlainNumbersAndContactNamesRequireThePicker() {
        assertEquals(TypedCommand.Dial("+9779812345678"), TypedCommandParser.parse("Call +977 (981) 234-5678"))
        assertEquals(TypedCommand.Open("YouTube Music"), TypedCommandParser.parse("Open YouTube Music"))
        assertEquals(TypedCommand.PickContact("Evan"), TypedCommandParser.parse("call Evan"))
        for (q in listOf("call *123#", "call 123;567", "dial 123,456", "call 12", "open\nSettings")) assertNull(q, TypedCommandParser.parse(q))
    }

    @Test fun reminderAndFlashlightRequireExplicitRequests() {
        assertEquals(TypedCommand.Reminder("Feed the cat", 300L), TypedCommandParser.parse("Remind me to Feed the cat in 5 minutes"))
        assertEquals(TypedCommand.Reminder("Stretch", 600L), TypedCommandParser.parse("Remind me in 10m to Stretch"))
        assertEquals(TypedCommand.Reminder("buy milk", null), TypedCommandParser.parse("Reminder buy milk"))
        assertEquals(TypedCommand.Reminder("send the form", null, tomorrow = true), TypedCommandParser.parse("Remind me to send the form tomorrow"))
        assertEquals(TypedCommand.Flashlight(false), TypedCommandParser.parse("Turn the torch off"))
        for (q in listOf("flashlight", "flashlight toggle", "remind me to stretch in 0m", "remind me to stretch in 900h")) assertNull(q, TypedCommandParser.parse(q))
    }

    @Test fun explicitClockTimesAndUnsupportedSchedules() {
        assertEquals(TypedCommand.Reminder("stretch", null, true, 19 * 60 + 15),
            TypedCommandParser.parse("remind me to stretch tomorrow at 7:15 pm"))
        assertEquals(TypedCommand.Reminder("stretch", null, false, 17 * 60, today = true),
            TypedCommandParser.parse("remind me at 17:00 today to stretch"))
        assertEquals(TypedCommand.Reminder("stretch", null, true, 7 * 60),
            TypedCommandParser.parse("remind me to stretch at 7 am tomorrow"))
        for (q in listOf("remind me to stretch at 25:00", "remind me to stretch at 8:90",
            "remind me to stretch at 8pm today tomorrow", "remind me to stretch next Monday")) {
            assertNull(q, TypedCommandParser.parse(q))
        }
    }
}
