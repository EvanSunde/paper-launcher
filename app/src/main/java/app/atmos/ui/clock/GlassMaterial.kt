package app.atmos.ui.clock

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.WeakHashMap

data class GlassLook(
    val bleed: Float = 0.72f,
    val fill: Float = 0.48f,
    val respectSubject: Boolean = true,
    val litEdge: Boolean = true,
    val edgeStrength: Float = 1f,
    val refractWallpaper: Boolean = true,
    val refractionStrength: Float = 0.70f,
    val waterLens: Float = 0.66f,
    val waterDye: Float = 0.58f,
) {
    val refractionAmount: Float
        get() = if (refractWallpaper) refractionStrength.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.60f else 0f
}

class GlassClockSettings private constructor(context: Context) {
    private val disk = context.getSharedPreferences("clock_glass", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(GlassLook(
        disk.getFloat("bleed", 0.72f).coerceIn(0f, 1f),
        disk.getFloat("fill", 0.48f).coerceIn(0f, 1f),
        disk.getBoolean("respectSubject", true),
        disk.getBoolean("litEdge", true),
        disk.getFloat("edgeStrength", 1f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f,
        disk.getBoolean("refractWallpaper", true),
        disk.getFloat("refractionStrength", 0.70f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.70f,
        disk.getFloat("waterLens", 0.66f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.66f,
        disk.getFloat("waterDye", 0.58f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.58f,
    ))
    val look = current.asStateFlow()

    fun update(change: (GlassLook) -> GlassLook) {
        val next = change(current.value)
        current.value = next
        disk.edit().putFloat("bleed", next.bleed).putFloat("fill", next.fill)
            .putBoolean("respectSubject", next.respectSubject)
            .putBoolean("litEdge", next.litEdge)
            .putFloat("edgeStrength", next.edgeStrength.coerceIn(0f, 1f))
            .putBoolean("refractWallpaper", next.refractWallpaper)
            .putFloat("refractionStrength", next.refractionStrength.coerceIn(0f, 1f))
            .putFloat("waterLens", next.waterLens.coerceIn(0f, 1f)).putFloat("waterDye", next.waterDye.coerceIn(0f, 1f))
            .apply()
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
        gleam = if (look.litEdge) (0.79f - 0.37f * crowding) * look.edgeStrength.coerceIn(0f, 1f) else 0f,
    )
}
