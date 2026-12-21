package app.atmos.station

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar

enum class Module(val label: String) {
    Media("Media"), Today("Today"), Reminders("Reminders"), Notes("Notes"), Device("Device"),
    ScreenTime("Screen time"), Weather("Weather"), Health("Health"), Captures("Captures"), Digest("Catch up"), Widgets("Widgets"),
}

@Immutable
data class StationLayout(
    val order: List<Module> = Module.entries,
    val hidden: Set<Module> = setOf(Module.Weather, Module.Health, Module.Captures),
    val adaptive: Boolean = true,
    val weatherCity: String = "",
    val controls: List<QuickControl> = QuickControl.entries,
)

/** The fixed toolkit follows your order; explicit actions teach only the contextual Now tile. */
class StationStore(context: Context) {
    private val file = File(context.filesDir, "station.json")
    private val _layout = MutableStateFlow(StationLayout())
    val layout: StateFlow<StationLayout> = _layout
    private val use = HashMap<Module, FloatArray>()

    init { load() }

    fun update(t: (StationLayout) -> StationLayout) { _layout.value = t(_layout.value); save() }

    fun move(m: Module, delta: Int) = update { l ->
        val list = l.order.toMutableList(); val i = list.indexOf(m); val j = (i + delta).coerceIn(0, list.lastIndex)
        list.removeAt(i); list.add(j, m); l.copy(order = list)
    }

    /** A new order from dragging is always kept, including with the optional Now tile enabled. */
    fun reorder(order: List<Module>) = update { l -> l.copy(order = order + l.order.filter { it !in order }) }

    fun used(m: Module) {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val a = use.getOrPut(m) { FloatArray(24) }
        for (i in a.indices) a[i] *= 0.995f
        a[h] += 1f; a[(h + 1) % 24] += 0.4f; a[(h + 23) % 24] += 0.4f
        save()
    }

    fun habit(m: Module, now: Long = System.currentTimeMillis()): Float {
        val h = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
        return use[m]?.get(h) ?: 0f
    }

    /** Keep tool positions stable; Now is the only section that adapts. */
    fun ordered(l: StationLayout = _layout.value): List<Module> = l.order.filter { it !in l.hidden }

    private fun save() = runCatching {
        val l = _layout.value
        file.writeText(JSONObject().put("order", JSONArray(l.order.map { it.name })).put("hidden", JSONArray(l.hidden.map { it.name }))
            .put("controls", JSONArray(l.controls.map { it.name }))
            .put("adaptive", l.adaptive).put("city", l.weatherCity)
            .put("use", JSONObject().apply { use.forEach { (k, v) -> put(k.name, JSONArray(v.map { it.toDouble() })) } }).toString())
    }

    private fun load() = runCatching {
        if (!file.exists()) return@runCatching
        val o = JSONObject(file.readText())
        fun mods(a: JSONArray?) = a?.let { (0 until it.length()).mapNotNull { i -> runCatching { Module.valueOf(it.getString(i)) }.getOrNull() } }.orEmpty()
        val order = mods(o.optJSONArray("order")).let { it + Module.entries.filter { m -> m !in it } }
        val controls = o.optJSONArray("controls")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
        _layout.value = StationLayout(order, mods(o.optJSONArray("hidden")).toSet(), o.optBoolean("adaptive", true), o.optString("city"), restoreControls(controls))
        o.optJSONObject("use")?.let { u -> u.keys().forEach { k -> runCatching { val a = u.getJSONArray(k); use[Module.valueOf(k)] = FloatArray(24) { a.optDouble(it, 0.0).toFloat() } } } }
    }
}
