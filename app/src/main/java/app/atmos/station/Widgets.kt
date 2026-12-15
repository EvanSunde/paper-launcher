package app.atmos.station

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.util.SparseIntArray
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.toArgb
import app.atmos.core.color.AtmosPalette
import app.atmos.core.color.OkLch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar

/** Several widgets sharing one slot. The one shown follows the hour you usually want it. */
@Immutable
data class WidgetStack(val id: String, val widgets: List<Int>, val heightDp: Int = 180)

class Widgets(private val context: Context) {
    val host = AppWidgetHost(context, HOST_ID)
    val manager: AppWidgetManager = AppWidgetManager.getInstance(context)
    private val file = File(context.filesDir, "widgets.json")
    private val _stacks = MutableStateFlow<List<WidgetStack>>(emptyList())
    val stacks: StateFlow<List<WidgetStack>> = _stacks
    private val hourly = HashMap<Int, FloatArray>()

    init { load() }

    fun providers(): List<AppWidgetProviderInfo> = manager.installedProviders
        .sortedWith(compareBy({ it.loadLabel(context.packageManager).lowercase() }))

    fun allocate(): Int = host.allocateAppWidgetId()
    fun info(id: Int): AppWidgetProviderInfo? = manager.getAppWidgetInfo(id)
    fun bindIfAllowed(id: Int, p: AppWidgetProviderInfo) = manager.bindAppWidgetIdIfAllowed(id, p.provider)

    /**
     * The height a widget asks for, in dp: its target cell count when it declares one (Android 12+), else
     * its minimum height, never squeezed below what it needs.
     */
    fun naturalHeightDp(info: AppWidgetProviderInfo): Int {
        val d = context.resources.displayMetrics.density
        val cells = info.targetCellHeight
        val byCells = if (cells > 0) cells * 92 - 12 else 0
        val min = (info.minHeight / d).toInt()
        return maxOf(byCells, min, 64).coerceAtMost(520)
    }

    /** How short and how tall the widget lets itself be resized, in dp. */
    fun heightRangeDp(info: AppWidgetProviderInfo): IntRange {
        val d = context.resources.displayMetrics.density
        val lo = ((if (info.minResizeHeight > 0) info.minResizeHeight else info.minHeight) / d).toInt().coerceIn(48, 400)
        val hi = if (info.maxResizeHeight > 0) (info.maxResizeHeight / d).toInt() else 560
        return lo..hi.coerceIn(lo + 40, 640)
    }

    fun setHeight(stackId: String, dp: Int) {
        _stacks.value = _stacks.value.map { if (it.id == stackId) it.copy(heightDp = dp.coerceIn(48, 640)) else it }; save()
    }

    fun add(widgetId: Int, intoStack: String? = null) {
        val info = info(widgetId)
        val h = info?.let { naturalHeightDp(it) } ?: 180
        _stacks.value = if (intoStack != null && _stacks.value.any { it.id == intoStack })
            _stacks.value.map { if (it.id == intoStack) it.copy(widgets = it.widgets + widgetId) else it }
        else _stacks.value + WidgetStack("s$widgetId", listOf(widgetId), h)
        save()
    }

    fun remove(widgetId: Int) {
        host.deleteAppWidgetId(widgetId)
        _stacks.value = _stacks.value.map { it.copy(widgets = it.widgets - widgetId) }.filter { it.widgets.isNotEmpty() }
        hourly.remove(widgetId); save()
    }

    fun resize(stackId: String, deltaDp: Int) {
        _stacks.value = _stacks.value.map { if (it.id == stackId) it.copy(heightDp = (it.heightDp + deltaDp).coerceIn(90, 420)) else it }; save()
    }

    /** You swiped to [widgetId] at this hour: it will be shown first around this time. */
    fun chose(widgetId: Int) {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val a = hourly.getOrPut(widgetId) { FloatArray(24) }
        a[h] += 1f; a[(h + 1) % 24] += 0.5f; a[(h + 23) % 24] += 0.5f
        save()
    }

    fun preferred(stack: WidgetStack): Int {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return stack.widgets.maxByOrNull { hourly[it]?.get(h) ?: 0f }?.takeIf { (hourly[it]?.get(h) ?: 0f) > 0f } ?: stack.widgets.first()
    }

    private fun save() = runCatching {
        file.writeText(JSONObject().apply {
            put("stacks", JSONArray(_stacks.value.map { JSONObject().put("id", it.id).put("w", JSONArray(it.widgets)).put("h", it.heightDp) }))
            put("hourly", JSONObject().apply { hourly.forEach { (k, v) -> put(k.toString(), JSONArray(v.map { it.toDouble() })) } })
        }.toString())
    }

    private fun load() = runCatching {
        if (!file.exists()) return@runCatching
        val o = JSONObject(file.readText())
        o.optJSONArray("stacks")?.let { a ->
            _stacks.value = (0 until a.length()).map { a.getJSONObject(it) }.map { s ->
                val w = s.getJSONArray("w"); WidgetStack(s.getString("id"), (0 until w.length()).map { w.getInt(it) }, s.optInt("h", 180))
            }
        }
        o.optJSONObject("hourly")?.let { h -> h.keys().forEach { k -> val a = h.getJSONArray(k); hourly[k.toInt()] = FloatArray(24) { a.optDouble(it, 0.0).toFloat() } } }
    }

    companion object {
        const val HOST_ID = 4120

        private val tones = intArrayOf(0, 10, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 1000)
        private val lightness = doubleArrayOf(1.0, 0.985, 0.955, 0.915, 0.84, 0.75, 0.66, 0.57, 0.49, 0.405, 0.325, 0.235, 0.0)

        private val accent1 = intArrayOf(android.R.color.system_accent1_0, android.R.color.system_accent1_10, android.R.color.system_accent1_50, android.R.color.system_accent1_100, android.R.color.system_accent1_200, android.R.color.system_accent1_300, android.R.color.system_accent1_400, android.R.color.system_accent1_500, android.R.color.system_accent1_600, android.R.color.system_accent1_700, android.R.color.system_accent1_800, android.R.color.system_accent1_900, android.R.color.system_accent1_1000)
        private val accent2 = intArrayOf(android.R.color.system_accent2_0, android.R.color.system_accent2_10, android.R.color.system_accent2_50, android.R.color.system_accent2_100, android.R.color.system_accent2_200, android.R.color.system_accent2_300, android.R.color.system_accent2_400, android.R.color.system_accent2_500, android.R.color.system_accent2_600, android.R.color.system_accent2_700, android.R.color.system_accent2_800, android.R.color.system_accent2_900, android.R.color.system_accent2_1000)
        private val accent3 = intArrayOf(android.R.color.system_accent3_0, android.R.color.system_accent3_10, android.R.color.system_accent3_50, android.R.color.system_accent3_100, android.R.color.system_accent3_200, android.R.color.system_accent3_300, android.R.color.system_accent3_400, android.R.color.system_accent3_500, android.R.color.system_accent3_600, android.R.color.system_accent3_700, android.R.color.system_accent3_800, android.R.color.system_accent3_900, android.R.color.system_accent3_1000)
        private val neutral1 = intArrayOf(android.R.color.system_neutral1_0, android.R.color.system_neutral1_10, android.R.color.system_neutral1_50, android.R.color.system_neutral1_100, android.R.color.system_neutral1_200, android.R.color.system_neutral1_300, android.R.color.system_neutral1_400, android.R.color.system_neutral1_500, android.R.color.system_neutral1_600, android.R.color.system_neutral1_700, android.R.color.system_neutral1_800, android.R.color.system_neutral1_900, android.R.color.system_neutral1_1000)
        private val neutral2 = intArrayOf(android.R.color.system_neutral2_0, android.R.color.system_neutral2_10, android.R.color.system_neutral2_50, android.R.color.system_neutral2_100, android.R.color.system_neutral2_200, android.R.color.system_neutral2_300, android.R.color.system_neutral2_400, android.R.color.system_neutral2_500, android.R.color.system_neutral2_600, android.R.color.system_neutral2_700, android.R.color.system_neutral2_800, android.R.color.system_neutral2_900, android.R.color.system_neutral2_1000)

        /**
         * Android 12+ widgets that use dynamic colors read these system tones. Overriding them on the host view
         * recolors widgets with the current wallpaper instantly, even while system-color updates are throttled.
         */
        fun colorResources(p: AtmosPalette): SparseIntArray {
            val a = OkLch.from(p.accent); val b = OkLch.from(p.accentAlt)
            val out = SparseIntArray()
            fun fill(ids: IntArray, hue: Double, chroma: Double) = ids.forEachIndexed { i, id ->
                out.put(id, OkLch(lightness[i], if (i == 0 || i == tones.lastIndex) 0.0 else chroma, hue).toColor().toArgb())
            }
            fill(accent1, a.h, a.c.coerceIn(0.05, 0.13))
            fill(accent2, a.h, 0.05)
            fill(accent3, b.h, b.c.coerceIn(0.05, 0.11))
            fill(neutral1, a.h, 0.012)
            fill(neutral2, a.h, 0.025)
            return out
        }
    }
}
