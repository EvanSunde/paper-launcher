package app.atmos.search

import android.app.SearchManager
import android.content.Intent
import android.provider.AlarmClock
import android.provider.Settings
import androidx.compose.runtime.Immutable
import app.atmos.data.AppEntry
import java.text.Normalizer
import java.util.Locale

@Immutable
sealed interface SearchResult {
    data class App(val app: AppEntry, val score: Int) : SearchResult
    data class Calc(val expression: String, val value: String) : SearchResult
    data class Command(val title: String, val subtitle: String, val intent: Intent, val kind: Kind = Kind.Clock) : SearchResult
    /** Something Paper does itself, without another app (the flashlight). */
    data class Action(val title: String, val subtitle: String, val kind: Kind, val run: (android.content.Context) -> Unit) : SearchResult
    /** Found by meaning rather than by name ("edit photos" → an editor), with the reason shown. */
    data class Related(val app: AppEntry, val similarity: Float) : SearchResult
    enum class Kind { Clock, Call, Message, Map, Panel, Flash }
    data class SettingsPage(val title: String, val intent: Intent) : SearchResult
    data class Web(val query: String, val intent: Intent) : SearchResult
}

/**
 * The drawer's command bar. Apps are matched by prefix, word start, initials ("yt" -> YouTube),
 * substring, letters in order, or one typo. Ties go to the app the prediction model ranks higher.
 */
object SearchEngine {

    fun search(query: String, apps: List<AppEntry>, predicted: List<String>, contacts: ContactIndex? = null): List<SearchResult> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val out = mutableListOf<SearchResult>()
        Calculator.evaluate(q)?.let { out += SearchResult.Calc(q, it) }
        val parsed = Commands.parse(q)
        if (parsed is Command.Open) {
            // "open maps": the app itself goes first.
            val target = norm(parsed.app)
            apps.map { it to matchScore(target, norm(it.label)) }.filter { it.second >= 70 }.maxByOrNull { it.second }
                ?.let { (app, sc) -> out += SearchResult.App(app, 200 + sc) }
        } else if (parsed != null) out += results(parsed, contacts)

        val nq = norm(q)
        val boost = predicted.withIndex().associate { (i, k) -> k to (10 - i).coerceAtLeast(0) }
        val opened = out.filterIsInstance<SearchResult.App>().map { it.app.key }.toSet()
        out += apps.filter { it.key !in opened }.mapNotNull { app ->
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

    /** Commands as results: an intent for another app, or an action Paper runs itself. */
    fun results(c: Command, contacts: ContactIndex?): List<SearchResult> = when (c) {
        is Command.Timer -> listOf(SearchResult.Command(
            c.label?.let { "Remind me: $it" } ?: "Start a ${Commands.describe(c.seconds)} timer",
            if (c.label != null) "In ${Commands.describe(c.seconds)} \u00b7 Clock" else "Clock",
            Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, c.seconds).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .apply { c.label?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) } },
        ))
        is Command.Alarm -> {
            val at = "%d:%02d".format(c.hour, c.minute)
            listOf(SearchResult.Command(
                c.label?.let { "Remind me: $it" } ?: "Set an alarm for $at",
                if (c.label != null) "At $at \u00b7 Clock" else "Clock",
                Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, c.hour).putExtra(AlarmClock.EXTRA_MINUTES, c.minute)
                    .apply { c.label?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) } },
            ))
        }
        is Command.Call -> {
            val digits = c.who.filter { it.isDigit() || it == '+' }
            val direct = contacts?.canCall() == true
            fun dial(number: String) = Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, android.net.Uri.parse("tel:" + android.net.Uri.encode(number)))
            when {
                digits.length >= 3 && digits.length >= c.who.count { !it.isWhitespace() } - 2 ->
                    listOf(SearchResult.Command("Call $digits", "Phone", dial(digits), SearchResult.Kind.Call))
                contacts?.granted() == true -> contacts.find(c.who, 2).map { p -> SearchResult.Command("Call ${p.name}", p.number, dial(p.number), SearchResult.Kind.Call) }
                else -> listOf(SearchResult.Command("Call \u201c${c.who}\u201d", "Allow contacts in Paper's permissions to call by name",
                    Intent(Intent.ACTION_DIAL), SearchResult.Kind.Call))
            }
        }
        is Command.Text -> {
            fun sms(number: String) = Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("smsto:" + android.net.Uri.encode(number)))
                .apply { c.body?.let { putExtra("sms_body", it) } }
            if (contacts?.granted() == true) contacts.find(c.who, 2).map { p ->
                SearchResult.Command("Text ${p.name}", c.body?.let { "\u201c$it\u201d" } ?: p.number, sms(p.number), SearchResult.Kind.Message)
            } else emptyList()
        }
        is Command.Torch -> listOf(SearchResult.Action(
            when (c.on) { true -> "Turn the flashlight on"; false -> "Turn the flashlight off"; null -> "Flashlight on or off" },
            "Flashlight", SearchResult.Kind.Flash,
        ) { ctx -> Torch.set(ctx, c.on) })
        is Command.Panel -> {
            val (title, action) = when (c.what) {
                "wifi" -> "Wi-Fi" to android.provider.Settings.Panel.ACTION_WIFI
                "internet", "mobile data" -> "Internet" to android.provider.Settings.Panel.ACTION_INTERNET_CONNECTIVITY
                "nfc" -> "NFC" to android.provider.Settings.Panel.ACTION_NFC
                "volume" -> "Volume" to android.provider.Settings.Panel.ACTION_VOLUME
                else -> "Bluetooth" to Settings.ACTION_BLUETOOTH_SETTINGS
            }
            listOf(SearchResult.Command(title, "Quick setting", Intent(action), SearchResult.Kind.Panel))
        }
        is Command.Directions -> listOf(SearchResult.Command("Directions to ${c.place}", "Maps",
            Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=" + android.net.Uri.encode(c.place))), SearchResult.Kind.Map))
        is Command.Open -> emptyList()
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

/** The camera flash as a torch. Remembers its state from the system's callback, so "flashlight" toggles. */
object Torch {
    @Volatile private var on = false
    @Volatile private var watching = false

    fun set(context: android.content.Context, wanted: Boolean?) {
        val cm = context.getSystemService(android.hardware.camera2.CameraManager::class.java) ?: return
        val id = runCatching {
            cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        }.getOrNull() ?: return
        if (!watching) {
            watching = true
            cm.registerTorchCallback(object : android.hardware.camera2.CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { if (cameraId == id) on = enabled }
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        }
        runCatching { cm.setTorchMode(id, wanted ?: !on) }
    }
}

/** A small, safe expression evaluator: + - x / ^ % and parentheses. No variables, no code. */
object Calculator {
    private val allowed = Regex("^[0-9+\\-*/x×÷^%().,\\s]+$")

    fun evaluate(input: String): String? {
        val s = input.trim().removeSuffix("=")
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
