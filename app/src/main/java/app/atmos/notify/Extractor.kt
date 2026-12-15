package app.atmos.notify

import android.util.Patterns
import java.util.Calendar
import java.util.Locale

/**
 * Reads the useful facts out of a message, entirely on the phone with no model download:
 * a date or time, a code, an amount, a link, a phone number, and whether it asks something of you.
 */
object Extractor {
    data class Facts(
        val time: Long? = null,
        val timeText: String? = null,
        val code: String? = null,
        val amount: String? = null,
        val url: String? = null,
        val phone: String? = null,
        val asks: Boolean = false,
        val delivery: Boolean = false,
    ) {
        val kinds: Set<String> get() = buildSet {
            if (time != null) add("time"); if (code != null) add("code"); if (amount != null) add("amount")
            if (url != null) add("link"); if (phone != null) add("phone"); if (asks) add("request"); if (delivery) add("delivery")
        }
    }

    private val clock = Regex("""\b(?:at|by|before|around|@)?\s*(\d{1,2})(?:[:.](\d{2}))?\s*(am|pm|a\.m\.|p\.m\.)""", RegexOption.IGNORE_CASE)
    private val clock24 = Regex("""\b(?:at|by|before|around)\s+(\d{1,2})(?:[:.](\d{2}))?\b(?!\s*(?:%|min|hours?|days?))""", RegexOption.IGNORE_CASE)
    private val bare24 = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")
    private val days = listOf("sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday")
    private val dayRe = Regex("""\b(today|tonight|tomorrow|tmrw|tmr|${days.joinToString("|")}|mon|tue|tues|wed|thu|thurs|fri|sat|sun)\b""", RegexOption.IGNORE_CASE)
    private val codeRe = Regex("""\b(\d{4,8})\b""")
    private val codeWords = Regex("""\b(otp|code|verification|verify|passcode|pin|one[- ]time)\b""", RegexOption.IGNORE_CASE)
    private val amountRe = Regex("""(₹|rs\.?|inr|\$|usd|€|eur|£)\s?([\d,]+(?:\.\d{1,2})?)""", RegexOption.IGNORE_CASE)
    private val askRe = Regex("""\?|\b(can you|could you|would you|please|pls|plz|need you to|send me|call me|let me know|lmk|reply|asap|urgent|remind)\b""", RegexOption.IGNORE_CASE)
    private val deliveryRe = Regex("""\b(out for delivery|arriving|on (?:the|its) way|shipped|dispatched|delivered|order (?:is )?(?:ready|picked))\b""", RegexOption.IGNORE_CASE)

    fun read(text: String, now: Long = System.currentTimeMillis()): Facts {
        val t = text.take(2000)
        val code = if (codeWords.containsMatchIn(t)) codeRe.findAll(t).map { it.groupValues[1] }.firstOrNull { it.length in 4..8 } else null
        val amount = amountRe.find(t)?.value?.trim()
        val url = Patterns.WEB_URL.matcher(t).let { if (it.find()) it.group() else null }?.takeIf { it.contains('.') && it.length > 6 }
        val phone = Patterns.PHONE.matcher(t).let { if (it.find()) it.group() else null }?.takeIf { p -> p.count { it.isDigit() } >= 8 && p != code }
        val (time, timeText) = when (val w = when_(t, now)) { null -> null to null; else -> w }
        return Facts(time, timeText, code, amount, url, phone, askRe.containsMatchIn(t), deliveryRe.containsMatchIn(t))
    }

    /** "call dad 7pm" -> (time, "call dad"). Used for natural-language reminders. */
    fun parseReminder(input: String, now: Long = System.currentTimeMillis()): Pair<String, Long?> {
        val w = when_(input, now)
        var text = input
        listOf(clock, clock24, bare24, dayRe).forEach { text = it.replace(text, " ") }
        text = text.replace(Regex("""\b(at|by|on|in)\s*$""", RegexOption.IGNORE_CASE), "").replace(Regex("""\s+"""), " ").trim()
        return (text.ifEmpty { input.trim() }) to w?.first
    }

    /** Finds a moment in [t]: a clock time, optionally with a day word. Returns epoch millis and the matched words. */
    private fun when_(t: String, now: Long): Pair<Long, String>? {
        val cal = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val day = dayRe.find(t)
        var h: Int? = null; var m = 0; var words = ""
        clock.find(t)?.let { mt ->
            h = mt.groupValues[1].toInt(); m = mt.groupValues[2].toIntOrNull() ?: 0; words = mt.value.trim()
            val pm = mt.groupValues[3].lowercase().startsWith("p")
            if (pm && h!! < 12) h = h!! + 12
            if (!pm && h == 12) h = 0
        } ?: (clock24.find(t) ?: bare24.find(t))?.let { mt ->
            h = mt.groupValues[1].toInt(); m = mt.groupValues[2].toIntOrNull() ?: 0; words = mt.value.trim()
            // "by 5" with no am/pm: people mean the afternoon for small hours.
            if (h!! in 1..7) h = h!! + 12
        }
        val hour = h
        if (hour == null && day == null) return null
        if (hour != null && (hour > 23 || m > 59)) return null
        val dw = day?.value?.lowercase(Locale.ROOT)
        when {
            dw == null || dw == "today" -> Unit
            dw == "tonight" -> if (hour == null) { cal.set(Calendar.HOUR_OF_DAY, 20); cal.set(Calendar.MINUTE, 0) }
            dw.startsWith("tom") || dw == "tmr" || dw == "tmrw" -> cal.add(Calendar.DAY_OF_YEAR, 1)
            else -> {
                val target = days.indexOfFirst { it.startsWith(dw.take(3)) } + 1
                if (target > 0) {
                    var add = (target - cal.get(Calendar.DAY_OF_WEEK) + 7) % 7
                    if (add == 0) add = 7
                    cal.add(Calendar.DAY_OF_YEAR, add)
                }
            }
        }
        if (hour != null) { cal.set(Calendar.HOUR_OF_DAY, hour); cal.set(Calendar.MINUTE, m) }
        else if (dw != "tonight") { cal.set(Calendar.HOUR_OF_DAY, 9); cal.set(Calendar.MINUTE, 0) }
        // A time already past today means the next occurrence.
        if (cal.timeInMillis < now - 60_000 && (dw == null || dw == "today")) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis to listOfNotNull(day?.value, words.ifEmpty { null }).joinToString(" ")
    }
}
