package app.atmos.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommandsTest {
    @Test fun timers() {
        assertEquals(Command.Timer(300), Commands.parse("timer 5m"))
        assertEquals(Command.Timer(300), Commands.parse("5 min timer"))
        assertEquals(Command.Timer(4800), Commands.parse("set a timer for 1 hour and 20 minutes"))
        assertEquals(Command.Timer(1800), Commands.parse("timer for half an hour"))
        assertEquals(Command.Timer(90), Commands.parse("Timer 90 seconds"))
    }

    @Test fun alarms() {
        assertEquals(Command.Alarm(7, 0), Commands.parse("alarm 7"))
        assertEquals(Command.Alarm(18, 30), Commands.parse("set an alarm for 6:30 pm"))
        assertEquals(Command.Alarm(6, 45), Commands.parse("wake me up at 6.45"))
        assertEquals(Command.Alarm(12, 0), Commands.parse("alarm at noon"))
    }

    @Test fun reminders() {
        assertEquals(Command.Timer(600, "Check the oven"), Commands.parse("remind me to check the oven in 10 minutes"))
        assertEquals(Command.Alarm(17, 0, "Call mom"), Commands.parse("remind me to call mom at 5pm"))
        assertEquals(Command.Timer(1200, "Stretch"), Commands.parse("remind me in 20 min to stretch"))
    }

    @Test fun people() {
        assertEquals(Command.Call("mom"), Commands.parse("call mom"))
        assertEquals(Command.Text("sam", "running late"), Commands.parse("text Sam saying running late"))
    }

    @Test fun deviceAndPlaces() {
        assertEquals(Command.Torch(true), Commands.parse("turn on the flashlight"))
        assertEquals(Command.Torch(null), Commands.parse("torch"))
        assertEquals(Command.Panel("wifi"), Commands.parse("turn off wi-fi"))
        assertEquals(Command.Directions("the airport"), Commands.parse("navigate to the airport"))
        assertEquals(Command.Open("spotify"), Commands.parse("open Spotify"))
    }

    @Test fun plainWordsAreNotCommands() {
        assertNull(Commands.parse("spotify"))
        assertNull(Commands.parse("timer"))
        assertNull(Commands.parse("alarm clock"))
        assertNull(Commands.parse("ca"))
    }
}
