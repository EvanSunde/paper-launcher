package app.atmos.wallpaper

import android.content.Context
import org.json.JSONObject
import java.io.File
import kotlin.math.exp

/**
 * Learns which wallpapers you like from what you do with them: favorites, keep-for-today and full stays
 * count for; quick skips and bans count against. A small online logistic model over scene features.
 */
class TasteModel(context: Context) {
    private val file = File(context.filesDir, "taste.json")
    private val weights = HashMap<String, Float>()
    private var bias = 0f
    var updates = 0
        private set

    init { load() }

    @Synchronized
    fun score(features: Map<String, Float>): Float {
        var z = bias
        features.forEach { (k, v) -> z += (weights[k] ?: 0f) * v }
        return 1f / (1f + exp(-z))
    }

    @Synchronized
    fun learn(features: Map<String, Float>, liked: Boolean, strength: Float = 1f) {
        val y = if (liked) 1f else 0f
        val err = y - score(features)
        val lr = 0.15f * strength
        bias += lr * err
        features.forEach { (k, v) -> weights[k] = ((weights[k] ?: 0f) + lr * err * v).coerceIn(-4f, 4f) }
        updates++
        save()
    }

    @Synchronized
    fun reset() { weights.clear(); bias = 0f; updates = 0; file.delete() }

    @Synchronized
    fun describe(): List<Pair<String, Float>> = weights.entries.sortedByDescending { kotlin.math.abs(it.value) }.take(8).map { it.key to it.value }

    @Synchronized
    fun export(): JSONObject = JSONObject().apply {
        put("bias", bias.toDouble()); put("updates", updates)
        put("w", JSONObject().apply { weights.forEach { (k, v) -> put(k, v.toDouble()) } })
    }

    @Synchronized
    fun import(o: JSONObject) {
        weights.clear()
        bias = o.optDouble("bias", 0.0).toFloat(); updates = o.optInt("updates")
        o.optJSONObject("w")?.let { w -> w.keys().forEach { k -> weights[k] = w.getDouble(k).toFloat() } }
        save()
    }

    private fun save() = runCatching { file.writeText(export().toString()) }

    private fun load() = runCatching { if (file.exists()) import(JSONObject(file.readText())) }
}
