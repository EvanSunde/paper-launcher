package app.atmos.data

import androidx.compose.runtime.Immutable

/** A mood is a one-tap bundle of look and motion. Focus also hides the apps you mark as distracting. */
@Immutable
data class Mood(
    val name: String, val clockMode: ClockMode, val glow: Float, val glowSource: GlowSource, val motion: Float,
    val chips: Boolean = true, val description: String = "",
)

object Moods {
    val builtIn = listOf(
        Mood("Calm", ClockMode.Subtle, 0.3f, GlowSource.Wallpaper, 0.8f, description = "Small clock, soft glow, slower motion"),
        Mood("Focus", ClockMode.Subtle, 0f, GlowSource.Off, 0.9f, chips = false, description = "No glow or chips; distracting apps leave suggestions"),
        Mood("Vivid", ClockMode.Expressive, 0.9f, GlowSource.App, 1.25f, description = "Big clock, app-colored glow, lively motion"),
        Mood("Night", ClockMode.Subtle, 0.2f, GlowSource.Wallpaper, 0.75f, description = "Dim, warm and quiet"),
    )

    fun find(name: String, custom: List<Mood>): Mood? = (builtIn + custom).firstOrNull { it.name == name }

    fun apply(s: AtmosSettings, m: Mood): AtmosSettings = s.copy(
        mood = m.name, clockMode = m.clockMode, glowIntensity = m.glow, glowSource = m.glowSource, motionScale = m.motion, showStatusChips = m.chips,
    )

    fun fromCurrent(name: String, s: AtmosSettings) = Mood(name, s.clockMode, s.glowIntensity, s.glowSource, s.motionScale, s.showStatusChips, "Saved from your settings")

    fun encode(list: List<Mood>): String = org.json.JSONArray(list.map {
        org.json.JSONObject().put("n", it.name).put("c", it.clockMode.name).put("g", it.glow.toDouble()).put("gs", it.glowSource.name).put("m", it.motion.toDouble()).put("ch", it.chips)
    }).toString()

    fun decode(s: String?): List<Mood> = runCatching {
        val a = org.json.JSONArray(s ?: return emptyList())
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            Mood(it.getString("n"), ClockMode.valueOf(it.getString("c")), it.getDouble("g").toFloat(), GlowSource.valueOf(it.getString("gs")), it.getDouble("m").toFloat(), it.optBoolean("ch", true), "Your mood")
        }
    }.getOrDefault(emptyList())
}
