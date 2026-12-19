package app.atmos.search

import android.app.SearchManager
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.Immutable
import app.atmos.data.AppEntry
import java.text.Normalizer
import java.util.Locale

@Immutable
sealed interface SearchResult {
    data class App(val app: AppEntry, val score: Int) : SearchResult
    data class Calc(val expression: String, val value: String) : SearchResult
    data class Typed(val command: TypedCommand) : SearchResult
    data class SettingsPage(val title: String, val intent: Intent) : SearchResult
    data class Web(val query: String, val intent: Intent) : SearchResult
}

/**
 * The drawer's command bar. Apps are matched by prefix, word start, initials ("yt" -> YouTube),
 * substring, letters in order, or one typo. Ties go to the app the prediction model ranks higher.
 */
object SearchEngine {

    fun search(query: String, apps: List<AppEntry>, predicted: List<String>): List<SearchResult> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val out = mutableListOf<SearchResult>()
        Calculator.evaluate(q)?.let { out += SearchResult.Calc(q, it) }
        TypedCommandParser.parse(q)?.let { out += SearchResult.Typed(it) }

        val nq = norm(q)
        val boost = predicted.withIndex().associate { (i, k) -> k to (10 - i).coerceAtLeast(0) }
        out += apps.mapNotNull { app ->
            val s = matchScore(nq, norm(app.label))
            if (s > 0) SearchResult.App(app, s + (boost[app.key] ?: 0)) else null
        }.sortedByDescending { it.score }.take(12)

        out += settingsPages.filter { (title, _) -> matchScore(nq, norm(title)) >= 70 }
            .take(3).map { (title, action) -> SearchResult.SettingsPage(title, Intent(action)) }

        out += SearchResult.Web(q, Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q))
        return out
    }

    fun matchScore(q: String, label: String): Int {
        if (q.isEmpty()) return 0
        if (label == q) return 120
        if (label.startsWith(q)) return 100
        val words = label.split(' ', '-', '_', '.').filter { it.isNotEmpty() }
        if (words.any { it.startsWith(q) }) return 90
        val initials = words.joinToString("") { it.take(1) }
        if (initials.length >= 2 && initials.startsWith(q)) return 85
        if (label.contains(q)) return 70
        if (isSubsequence(q, label.replace(" ", ""))) return 50
        if (q.length >= 4 && words.any { w -> osaDistance(q, w.take(q.length + 1)) <= 1 || osaDistance(q, w.take(q.length)) <= 1 }) return 40
        return 0
    }

    private fun norm(s: String) = Normalizer.normalize(s.lowercase(Locale.getDefault()), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")

    private fun isSubsequence(q: String, s: String): Boolean {
        var i = 0
        for (ch in s) if (i < q.length && q[i] == ch) i++
        return i == q.length
    }

    /** Optimal string alignment distance: edits, plus swapped neighbours ("whatsap" -> "whatsapp", "yuotube"). */
    private fun osaDistance(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }

    /** Explicit opening may only dispatch when this list contains exactly one visible app. */
    fun exactOpenMatches(appQuery: String, apps: List<AppEntry>): List<AppEntry> {
        val label = norm(appQuery.trim())
        return if (label.isEmpty()) emptyList() else apps.filter { norm(it.label) == label }
    }

    private val settingsPages = listOf(
        "Wi-Fi" to Settings.ACTION_WIFI_SETTINGS,
        "Bluetooth" to Settings.ACTION_BLUETOOTH_SETTINGS,
        "Mobile data" to Settings.ACTION_DATA_ROAMING_SETTINGS,
        "Hotspot tethering" to "android.settings.TETHER_SETTINGS",
        "Battery" to Intent.ACTION_POWER_USAGE_SUMMARY,
        "Display brightness" to Settings.ACTION_DISPLAY_SETTINGS,
        "Sound volume" to Settings.ACTION_SOUND_SETTINGS,
        "Notifications" to Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS,
        "Apps" to Settings.ACTION_APPLICATION_SETTINGS,
        "Location" to Settings.ACTION_LOCATION_SOURCE_SETTINGS,
        "Security" to Settings.ACTION_SECURITY_SETTINGS,
        "Storage" to Settings.ACTION_INTERNAL_STORAGE_SETTINGS,
        "Date time" to Settings.ACTION_DATE_SETTINGS,
        "Language keyboard" to Settings.ACTION_LOCALE_SETTINGS,
        "Accessibility" to Settings.ACTION_ACCESSIBILITY_SETTINGS,
        "Developer options" to Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
        "Default apps home" to Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS,
        "Do not disturb" to "android.settings.ZEN_MODE_SETTINGS",
        "NFC" to Settings.ACTION_NFC_SETTINGS,
        "Settings" to Settings.ACTION_SETTINGS,
    )
}

/** A small, safe expression evaluator: + - x / ^ % and parentheses. No variables, no code. */
object Calculator {
    private val allowed = Regex("^[0-9+\\-*/x×÷^%().,\\s]+$")

    private val percentOf = Regex("""^([+\-]?[0-9]+(?:\.[0-9]+)?)\s*%\s+of\s+([+\-]?[0-9]+(?:\.[0-9]+)?)$""", RegexOption.IGNORE_CASE)

    fun evaluate(input: String): String? {
        if (input.length > 240) return null
        val s = input.trim().removeSuffix("=").trimEnd()
        percentOf.matchEntire(s)?.let { match ->
            val rate = match.groupValues[1].toDoubleOrNull() ?: return null
            val amount = match.groupValues[2].toDoubleOrNull() ?: return null
            val answer = rate / 100.0 * amount
            return answer.takeIf(Double::isFinite)?.let(::format)
        }
        if (!allowed.matches(s)) return null
        if (s.none { it in "+-*/x×÷^%" }) return null
        if (s.count { it.isDigit() } < 2) return null
        return runCatching {
            val p = Parser(s.replace('x', '*').replace('×', '*').replace('÷', '/').replace(",", ""))
            val v = p.expr()
            if (p.pos != p.src.length || v.isNaN() || v.isInfinite()) null else format(v)
        }.getOrNull()
    }

    private fun format(v: Double): String =
        if (v == Math.floor(v) && kotlin.math.abs(v) < 1e15) v.toLong().toString()
        else "%.10f".format(Locale.US, v).trimEnd('0').trimEnd('.')

    private class Parser(val src: String) {
        var pos = 0
        private fun peek(): Char? { while (pos < src.length && src[pos] == ' ') pos++; return src.getOrNull(pos) }
        fun expr(): Double {
            var v = term()
            while (true) when (peek()) { '+' -> { pos++; v += term() }; '-' -> { pos++; v -= term() }; else -> return v }
        }
        private fun term(): Double {
            var v = power()
            while (true) when (peek()) {
                '*' -> { pos++; v *= power() }
                '/' -> { pos++; v /= power() }
                '%' -> { pos++; v %= power() }
                else -> return v
            }
        }
        private fun power(): Double {
            val base = unary()
            return if (peek() == '^') { pos++; Math.pow(base, power()) } else base
        }
        private fun unary(): Double = when (peek()) { '-' -> { pos++; -unary() }; '+' -> { pos++; unary() }; else -> atom() }
        private fun atom(): Double {
            if (peek() == '(') { pos++; val v = expr(); require(peek() == ')'); pos++; return v }
            val start = pos
            while (pos < src.length && (src[pos].isDigit() || src[pos] == '.')) pos++
            require(pos > start)
            return src.substring(start, pos).toDouble()
        }
    }
}
