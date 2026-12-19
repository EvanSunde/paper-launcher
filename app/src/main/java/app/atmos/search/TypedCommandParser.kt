package app.atmos.search

sealed interface TypedCommand {
    data class Timer(val seconds: Int, val label: String?) : TypedCommand
    data class Alarm(val hour: Int, val minute: Int, val label: String?) : TypedCommand
    data class Dial(val number: String) : TypedCommand
    data class PickContact(val label: String) : TypedCommand
    data class Open(val appQuery: String) : TypedCommand
    data class Flashlight(val enabled: Boolean) : TypedCommand
    data class Reminder(val text: String, val delaySeconds: Long?, val tomorrow: Boolean = false, val localMinute: Int? = null,
        val today: Boolean = false) : TypedCommand
}

/** Parse only explicit, bounded phrases. Parsing never dispatches or asks for a permission. */
object TypedCommandParser {
    private val timer = pattern("(?:set (?:a )?)?timer (?:for )?(.+?)(?: (?:called|named) (.+))?")
    private val alarm = pattern("(?:set (?:an )?)?alarm (?:for )?([0-9]{1,2})(?::([0-9]{2}))? *(am|pm)?(?: (?:called|named) (.+))?")
    private val dial = pattern("(?:call|dial) (\\+?[0-9() .-]+)")
    private val contact = pattern("(?:call|dial) ([\\p{L}\\p{M}][\\p{L}\\p{M} .’'\\-]{0,79})")
    private val tomorrowReminder = pattern("(.+?) tomorrow")
    private val time = "([0-9]{1,2})(?::([0-9]{2}))? *(am|pm)?"
    private val absolute = pattern("(.+?) (?:(today|tomorrow) )?at " + time + "(?: (today|tomorrow))?")
    private val absolutePrefix = pattern("(?:(today|tomorrow) )?at " + time + "(?: (today|tomorrow))? to (.+)")
    private val unsupportedTiming = pattern(".* (?:at (?:[0-9].*|noon|midnight)|(?:today|tomorrow) .+|in [0-9].*|(?:on|next) (?:mon|tues|wednes|thurs|fri|satur|sun)day.*)")

    private val open = pattern("open (.+)")
    private val flashlight = pattern("(?:turn )?(?:the )?(?:flashlight|torch) (on|off)")
    private val reminder = pattern("(?:remind me (?:to )?|reminder )(.+)")
    private val durationSuffix = pattern("(.+?) in ([0-9].*)")
    private val durationPrefix = pattern("in ([0-9].*?) (?:to )(.+)")
    private val durationToken = pattern("([0-9]{1,6}) *(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s) *")
    private val spaces = Regex(" +")

    fun parse(query: String): TypedCommand? {
        if (query.length > 240 || query.any { it.isISOControl() }) return null
        val q = query.trim().replace(spaces, " ")
        timer.matchEntire(q)?.let { m ->
            return duration(m.groupValues[1], 86_400)?.let { TypedCommand.Timer(it.toInt(), m.groups[2]?.value) }
        }
        alarm.matchEntire(q)?.let { m ->
            val h = m.groupValues[1].toInt()
            val min = m.groups[2]?.value?.toInt() ?: 0
            if (min !in 0..59) return null
            val period = m.groups[3]?.value
            val hour = if (period == null) {
                if (h !in 0..23) return null
                h
            } else {
                if (h !in 1..12) return null
                h % 12 + if (period.equals("pm", ignoreCase = true)) 12 else 0
            }
            return TypedCommand.Alarm(hour, min, m.groups[4]?.value)
        }
        dial.matchEntire(q)?.let { m ->
            val number = m.groupValues[1].filter { it in '0'..'9' || it == '+' }
            if (number.count { it in '0'..'9' } !in 3..15) return null
            return TypedCommand.Dial(number)
        }
        contact.matchEntire(q)?.let { return TypedCommand.PickContact(it.groupValues[1]) }
        open.matchEntire(q)?.let { m ->
            return TypedCommand.Open(m.groupValues[1])
        }
        flashlight.matchEntire(q)?.let { m ->
            return TypedCommand.Flashlight(m.groupValues[1].equals("on", ignoreCase = true))
        }
        reminder.matchEntire(q)?.let { m ->
            val detail = m.groupValues[1]
            durationPrefix.matchEntire(detail)?.let { timed ->
                return duration(timed.groupValues[1], 7 * 86_400L)?.let { TypedCommand.Reminder(timed.groupValues[2], it) }
            }
            durationSuffix.matchEntire(detail)?.let { timed ->
                return duration(timed.groupValues[2], 7 * 86_400L)?.let { TypedCommand.Reminder(timed.groupValues[1], it) }
            }
            absolutePrefix.matchEntire(detail)?.let { m ->
                return absoluteReminder(m.groupValues[6], m.groups[1]?.value, m.groups[5]?.value,
                    m.groupValues[2], m.groups[3]?.value, m.groups[4]?.value)
            }
            absolute.matchEntire(detail)?.let { m ->
                return absoluteReminder(m.groupValues[1], m.groups[2]?.value, m.groups[6]?.value,
                    m.groupValues[3], m.groups[4]?.value, m.groups[5]?.value)
            }
            if (unsupportedTiming.matches(detail) || detail.startsWith("at ", ignoreCase = true) ||
                detail.startsWith("today ", ignoreCase = true) || detail.startsWith("tomorrow ", ignoreCase = true)) return null
            tomorrowReminder.matchEntire(detail)?.let { return TypedCommand.Reminder(it.groupValues[1], null, tomorrow = true) }
            if (detail.startsWith("in ", ignoreCase = true)) return null
            return TypedCommand.Reminder(detail, null)
        }
        return null
    }

    private fun absoluteReminder(text: String, dayBefore: String?, dayAfter: String?, hourText: String,
        minuteText: String?, period: String?): TypedCommand.Reminder? {
        if (dayBefore != null && dayAfter != null) return null
        val hour = hourText.toInt()
        val minute = minuteText?.toInt() ?: 0
        if (minute !in 0..59 || (period == null && hour !in 0..23) || (period != null && hour !in 1..12)) return null
        val h = if (period == null) hour else hour % 12 + if (period.equals("pm", true)) 12 else 0
        val day = dayBefore ?: dayAfter
        return TypedCommand.Reminder(text, null, tomorrow = day.equals("tomorrow", true), localMinute = h * 60 + minute,
            today = day.equals("today", true))
    }

    private fun duration(value: String, maxSeconds: Long): Long? {
        var position = 0
        var total = 0L
        var previousUnit = Long.MAX_VALUE
        while (position < value.length) {
            val part = durationToken.find(value, position)?.takeIf { it.range.first == position } ?: return null
            val unit = when (part.groupValues[2][0].lowercaseChar()) { 'h' -> 3600L; 'm' -> 60L; else -> 1L }
            if (unit >= previousUnit) return null
            previousUnit = unit
            total += part.groupValues[1].toLong() * unit
            if (total > maxSeconds) return null
            position = part.range.last + 1
        }
        return total.takeIf { it > 0L }
    }

    private fun pattern(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)
}
