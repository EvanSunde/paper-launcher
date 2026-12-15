package app.atmos.ui.clock

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.WeakHashMap

data class GlassLook(
    val bleed: Float = 0.72f,
    val fill: Float = 0.48f,
    val respectSubject: Boolean = true,
    val reflection: Float = DEFAULT_CLOCK_REFLECTION,
    val reflective: Boolean = true,
) {
    val reflectionAmount: Float get() = if (reflective) reflection else 0f
}

const val DEFAULT_CLOCK_REFLECTION = 0.55f

class GlassClockSettings private constructor(context: Context) {
    private val disk = context.getSharedPreferences("clock_glass", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(GlassLook(
        disk.getFloat("bleed", 0.72f).coerceIn(0f, 1f),
        disk.getFloat("fill", 0.48f).coerceIn(0f, 1f),
        disk.getBoolean("respectSubject", true),
        disk.getFloat("reflection", DEFAULT_CLOCK_REFLECTION).takeIf { it.isFinite() }
            ?.coerceIn(0f, 1f) ?: DEFAULT_CLOCK_REFLECTION,
        disk.getBoolean("reflective", true),
    ))
    val look = current.asStateFlow()

    fun update(change: (GlassLook) -> GlassLook) {
        val next = change(current.value)
        current.value = next
        disk.edit().putFloat("bleed", next.bleed).putFloat("fill", next.fill)
            .putBoolean("respectSubject", next.respectSubject)
            .putFloat("reflection", next.reflection.coerceIn(0f, 1f))
            .putBoolean("reflective", next.reflective).apply()
    }

    companion object {
        private val stores = WeakHashMap<Context, GlassClockSettings>()
        fun of(context: Context): GlassClockSettings {
            val app = context.applicationContext ?: context
            return synchronized(stores) { stores.getOrPut(app) { GlassClockSettings(app) } }
        }
    }
}

internal data class GlassMaterial(
    val pigment: Float,
    val colorDetail: Float,
    val chromaticRim: Float,
    val gleam: Float,
)

internal fun glassMaterial(look: GlassLook, subject: Float, legibility: Float): GlassMaterial {
    val crowding = if (look.respectSubject) ((subject - 0.12f) / 0.45f).coerceIn(0f, 1f) else 0f
    val bleed = look.bleed.coerceIn(0f, 1f)
    val fill = look.fill.coerceIn(0f, 1f)
    val contrast = legibility.coerceIn(0f, 1f)
    return GlassMaterial(
        // The user's fill is the main control. Only difficult backgrounds get extra contrast.
        pigment = (0.11f + 0.64f * fill + 0.13f * contrast + 0.10f * crowding).coerceAtMost(0.88f),
        colorDetail = 0.62f * bleed * (1f - 0.65f * crowding) * (1f - 0.50f * contrast),
        chromaticRim = 0.27f * bleed * (1f - 0.62f * crowding),
        gleam = 0.79f - 0.37f * crowding,
    )
}
