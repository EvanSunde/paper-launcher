package app.atmos.search

import java.util.Locale

/**
 * What a typed line asks for, when it is a command. Parsed by rules, not by a model: the same words always
 * do the same thing, instantly and offline. Nothing here runs anything; the drawer turns a command into
 * an intent or an action and shows it as the first result, so a command is never carried out without a tap
 * (or Enter).
 */
sealed interface Command {
    data class Timer(val seconds: Int, val label: String? = null) : Command
    data class Alarm(val hour: Int, val minute: Int, val label: String? = null) : Command
    data class Call(val who: String) : Command
    data class Text(val who: String, val body: String?) : Command
    data class Open(val app: String) : Command
    data class Torch(val on: Boolean?) : Command
    data class Panel(val what: String) : Command
    data class Directions(val place: String) : Command
}

object Commands {
    private const val NUM = "(\\d+(?:[.,]\\d+)?|an?|one|two|three|four|five|ten|fifteen|twenty|thirty|forty five|half an?)"
    private const val UNIT = "(h|hrs?|hours?|m|mins?|minutes?|s|secs?|seconds?)"
    private val durPart = Regex("$NUM\\s*$UNIT\\b")
    private val durWhole = Regex("^(?:(?:$NUM\\s*$UNIT)(?:\\s*(?:and\\s+)?))+$")
    private val time = "(noon|midnight|\\d{1,2}(?::\\d{2}|\\.\\d{2})?\\s*(?:am|pm|a\\.m\\.|p\\.m\\.)?)"

    private val timerA = Regex("^(?:set\\s+)?(?:an?\\s+)?timer\\s+(?:for\\s+)?(.+)$")
    private val timerB = Regex("^(.+?)\\s+timer$")
    private val alarmA = Regex("^(?:set\\s+)?(?:an?\\s+)?alarm\\s+(?:for\\s+|at\\s+)?$time$")
    private val alarmB = Regex("^wake\\s+me\\s+(?:up\\s+)?(?:at\\s+)?$time$")
    private val remindAt = Regex("^remind\\s+me\\s+(?:to\\s+)?(.+?)\\s+at\\s+$time$")
    private val remindAtFirst = Regex("^remind\\s+me\\s+at\\s+$time\\s+(?:to\\s+)?(.+)$")
    private val remindIn = Regex("^remind\\s+me\\s+(?:to\\s+)?(.+?)\\s+in\\s+(.+)$")
    private val remindInFirst = Regex("^remind\\s+me\\s+in\\s+(.+?)\\s+(?:to\\s+)(.+)$")
    private val call = Regex("^(?:call|ring|phone|dial)\\s+(.+)$")
    private val text = Regex("^(?:text|message|sms|msg)\\s+(.+?)(?:\\s+(?:saying|that)\\s+(.+))?$")
    private val open = Regex("^(?:open|launch|start|run)\\s+(.+)$")
    private val torch = Regex("^(?:turn\\s+(on|off)\\s+)?(?:the\\s+)?(?:flash\\s*light|torch)(?:\\s+(on|off))?$")
    private val panel = Regex("^(?:turn\\s+(?:on|off)\\s+|enable\\s+|disable\\s+|toggle\\s+)?(?:the\\s+)?(wi-?fi|bluetooth|internet|mobile data|data|nfc|volume)(?:\\s+(?:on|off|settings))?$")
    private val directions = Regex("^(?:navigate|directions|take\\s+me|drive|route)\\s+(?:to\\s+)?(.+)$")

    fun parse(input: String): Command? {
        val q = input.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trimEnd('.', '!', '?')
        if (q.length < 3) return null
        remindAtFirst.matchEntire(q)?.let { m -> clock(m.groupValues[1])?.let { (h, mi) -> return Command.Alarm(h, mi, cap(m.groupValues[2])) } }
        remindInFirst.matchEntire(q)?.let { m -> duration(m.groupValues[1])?.let { return Command.Timer(it, cap(m.groupValues[2])) } }
        remindAt.matchEntire(q)?.let { m -> clock(m.groupValues[2])?.let { (h, mi) -> return Command.Alarm(h, mi, cap(m.groupValues[1])) } }
        remindIn.matchEntire(q)?.let { m -> duration(m.groupValues[2])?.let { return Command.Timer(it, cap(m.groupValues[1])) } }
        timerA.matchEntire(q)?.let { m -> duration(m.groupValues[1])?.let { return Command.Timer(it) } }
        timerB.matchEntire(q)?.let { m -> duration(m.groupValues[1])?.let { return Command.Timer(it) } }
        (alarmA.matchEntire(q) ?: alarmB.matchEntire(q))?.let { m -> clock(m.groupValues[1])?.let { (h, mi) -> return Command.Alarm(h, mi) } }
        torch.matchEntire(q)?.let { m ->
            val word = m.groupValues[1].ifEmpty { m.groupValues[2] }
            return Command.Torch(when (word) { "on" -> true; "off" -> false; else -> null })
        }
        panel.matchEntire(q)?.let { m -> return Command.Panel(m.groupValues[1].replace("-", "").let { if (it == "data") "mobile data" else it }) }
        call.matchEntire(q)?.let { return Command.Call(it.groupValues[1]) }
        text.matchEntire(q)?.let { m -> return Command.Text(m.groupValues[1], m.groupValues[2].ifEmpty { null }) }
        directions.matchEntire(q)?.let { return Command.Directions(it.groupValues[1]) }
        open.matchEntire(q)?.let { return Command.Open(it.groupValues[1]) }
        return null
    }

    /** "1h 20m", "90 seconds", "half an hour", "an hour and 5 minutes" → seconds; null if not a duration. */
    fun duration(s: String): Int? {
        val t = s.trim()
        if (!durWhole.matches(t)) return null
        var total = 0.0
        for (m in durPart.findAll(t)) {
            val n = number(m.groupValues[1]) ?: return null
            total += n * when (m.groupValues[2].first()) { 'h' -> 3600.0; 'm' -> 60.0; else -> 1.0 }
        }
        return total.toInt().takeIf { it in 1..(24 * 3600) }
    }

    private fun number(w: String): Double? = when (w) {
        "a", "an", "one" -> 1.0; "two" -> 2.0; "three" -> 3.0; "four" -> 4.0; "five" -> 5.0; "ten" -> 10.0
        "fifteen" -> 15.0; "twenty" -> 20.0; "thirty" -> 30.0; "forty five" -> 45.0
        "half a", "half an" -> 0.5
        else -> w.replace(',', '.').toDoubleOrNull()
    }

    /** "7", "7:30", "7.30pm", "noon" → (hour, minute) on a 24-hour clock. A bare hour under 7 means the evening only if "pm". */
    fun clock(s: String): Pair<Int, Int>? {
        val t = s.trim().replace(".", ":").replace("a:m:", "am").replace("p:m:", "pm").replace(" ", "")
        if (t == "noon") return 12 to 0
        if (t == "midnight") return 0 to 0
        val m = Regex("^(\\d{1,2})(?::(\\d{2}))?(am|pm)?$").matchEntire(t) ?: return null
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toIntOrNull() ?: 0
        when (m.groupValues[3]) {
            "pm" -> if (h < 12) h += 12
            "am" -> if (h == 12) h = 0
        }
        return if (h in 0..23 && min in 0..59) h to min else null
    }

    private fun cap(s: String) = s.trim().replaceFirstChar { it.titlecase(Locale.getDefault()) }

    /** A human description of a duration: "1 h 20 min". */
    fun describe(seconds: Int): String {
        val h = seconds / 3600; val m = (seconds % 3600) / 60; val s = seconds % 60
        return listOfNotNull(h.takeIf { it > 0 }?.let { "$it h" }, m.takeIf { it > 0 }?.let { "$it min" }, s.takeIf { it > 0 }?.let { "$it s" }).joinToString(" ")
    }
}
