package app.atmos.ui.clock

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.WeakHashMap

enum class WaterlineMode { Auto, Manual, Hidden }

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
    val waterTint: Int = 0,
    val waterDepth: Float = 0.60f,
    val waterlineMode: WaterlineMode = WaterlineMode.Auto,
    val waterlinePosition: Float = 0.50f,
    val reflection: Float = 0.65f,
    val density: Float = 0.50f,
    val autoContrast: Boolean = true,
    val contrast: Float = 0.30f,
    val waterGloss: Float = 0.60f,
    val waterMotion: Float = 0.55f,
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
        disk.getInt("waterTint", 0), disk.getFloat("waterDepth", 0.60f),
        WaterlineMode.entries.getOrElse(disk.getInt("waterlineMode", 0)) { WaterlineMode.Auto },
        disk.getFloat("waterlinePosition", 0.50f), disk.getFloat("reflection", 0.65f), disk.getFloat("density", 0.50f),
        autoContrast = disk.getBoolean("autoContrast", true),
        contrast = disk.getFloat("contrast", 0.30f),
        waterGloss = disk.getFloat("waterGloss", 0.60f),
        waterMotion = disk.getFloat("waterMotion", 0.55f),
    ))
    val look = current.asStateFlow()
    private val revision = MutableStateFlow(0)
    val photoRevision = revision.asStateFlow()

    fun forPhoto(id: String?, global: GlassLook): GlassLook {
        if (id == null) return global
        val p = "photo/$id/"
        return global.copy(
            bleed = disk.getFloat(p + "bleed", global.bleed),
            reflection = disk.getFloat(p + "reflection", global.reflection),
            density = disk.getFloat(p + "density", global.density),
            fill = disk.getFloat(p + "fill", global.fill),
            respectSubject = disk.getBoolean(p + "subject", global.respectSubject),
            edgeStrength = disk.getFloat(p + "edge", global.edgeStrength),
            litEdge = disk.getBoolean(p + "lit", global.litEdge),
            refractionStrength = disk.getFloat(p + "bend", global.refractionStrength),
            refractWallpaper = disk.getBoolean(p + "refract", global.refractWallpaper),
            waterLens = disk.getFloat(p + "waterLens", global.waterLens),
            waterDye = disk.getFloat(p + "waterDye", global.waterDye),
            autoContrast = disk.getBoolean(p + "autoContrast", global.autoContrast),
            contrast = disk.getFloat(p + "contrast", global.contrast),
            waterGloss = disk.getFloat(p + "waterGloss", global.waterGloss),
            waterMotion = disk.getFloat(p + "waterMotion", global.waterMotion),
            waterTint = disk.getInt(p + "waterTint", global.waterTint),
            waterDepth = disk.getFloat(p + "waterDepth", global.waterDepth),
            waterlineMode = WaterlineMode.entries.getOrElse(disk.getInt(p + "waterlineMode", global.waterlineMode.ordinal)) { WaterlineMode.Auto },
            waterlinePosition = disk.getFloat(p + "waterlinePosition", global.waterlinePosition),
        )
    }

    fun saveStudio(id: String?, look: GlassLook, inheritOnCurrentPhoto: String? = null) {
        if (id == null) {
            update { it.copy(bleed = look.bleed, fill = look.fill, respectSubject = look.respectSubject, edgeStrength = look.edgeStrength, litEdge = look.litEdge,
                refractionStrength = look.refractionStrength, refractWallpaper = look.refractWallpaper,
                waterLens = look.waterLens, waterDye = look.waterDye, waterTint = look.waterTint,
                waterDepth = look.waterDepth, waterlineMode = look.waterlineMode, waterlinePosition = look.waterlinePosition,
                reflection = look.reflection, density = look.density, autoContrast = look.autoContrast, contrast = look.contrast,
                waterGloss = look.waterGloss, waterMotion = look.waterMotion) }
            // Make default should preview the same result after Done. Only this photo falls back;
            // other photos retain their explicit finishes.
            inheritOnCurrentPhoto?.let {
                val prefix = "photo/$it/"
                val edit = disk.edit()
                disk.all.keys.filter { key -> key.startsWith(prefix) }.forEach { key -> edit.remove(key) }
                edit.apply()
                revision.value += 1
            }
            return
        }
        val p = "photo/$id/"
        disk.edit().putFloat(p + "bleed", look.bleed).putFloat(p + "fill", look.fill)
            .putBoolean(p + "subject", look.respectSubject).putFloat(p + "edge", look.edgeStrength)
            .putBoolean(p + "lit", look.litEdge).putFloat(p + "bend", look.refractionStrength)
            .putBoolean(p + "refract", look.refractWallpaper)
            .putFloat(p + "waterLens", look.waterLens).putInt(p + "waterTint", look.waterTint).putFloat(p + "waterDepth", look.waterDepth)
            .putInt(p + "waterlineMode", look.waterlineMode.ordinal)
            .putFloat(p + "waterlinePosition", look.waterlinePosition).putFloat(p + "reflection", look.reflection).putFloat(p + "density", look.density)
            .putFloat(p + "waterDye", look.waterDye).putBoolean(p + "autoContrast", look.autoContrast)
            .putFloat(p + "contrast", look.contrast).putFloat(p + "waterGloss", look.waterGloss).putFloat(p + "waterMotion", look.waterMotion).apply()
        revision.value += 1
    }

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
            .putInt("waterTint", next.waterTint).putFloat("waterDepth", next.waterDepth)
            .putInt("waterlineMode", next.waterlineMode.ordinal)
            .putFloat("waterlinePosition", next.waterlinePosition).putFloat("reflection", next.reflection).putFloat("density", next.density)
            .putBoolean("autoContrast", next.autoContrast).putFloat("contrast", next.contrast)
            .putFloat("waterGloss", next.waterGloss).putFloat("waterMotion", next.waterMotion)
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
    val reflection: Float = 0.65f,
    val density: Float = 0.50f,
    val photoFrost: Float = 0f,
)

internal fun glassMaterial(look: GlassLook, subject: Float, legibility: Float): GlassMaterial {
    val crowding = if (look.respectSubject) ((subject - 0.12f) / 0.45f).coerceIn(0f, 1f) else 0f
    val bleed = look.bleed.coerceIn(0f, 1f)
    val fill = look.fill.coerceIn(0f, 1f)
    val contrast = legibility.coerceIn(0f, 1f)
    return GlassMaterial(
        // Ink is a fallback for a wallpaper Android doesn’t expose. On a Paper photo, fill softens the photo instead.
        pigment = (0.11f + 0.64f * fill + 0.13f * contrast + 0.10f * crowding).coerceAtMost(0.88f),
        photoFrost = (fill * (0.54f - 0.33f * bleed) + 0.08f * crowding).coerceIn(0f, 0.60f),
        colorDetail = 0.62f * bleed * (1f - 0.65f * crowding) * (1f - 0.50f * contrast),
        chromaticRim = 0.27f * bleed * (1f - 0.62f * crowding),
        reflection = look.reflection.coerceIn(0f, 1f),
        density = look.density.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.50f,
        gleam = if (look.litEdge) (0.79f - 0.37f * crowding) * look.edgeStrength.coerceIn(0f, 1f) else 0f,
    )
}

/** Concentrates the displaced photo sample without changing the digit mask or reflection. */
internal fun glassDensityWeight(density: Float): Float =
    0.30f + 1.4f * (density.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.50f)

/** Thicker glass deepens existing chroma. Black, white and neutral grays are unchanged. */
internal fun glassDensitySaturation(density: Float): Float {
    val amount = density.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.50f
    return 1f + (amount - 0.50f) * if (amount < 0.50f) 0.40f else 0.56f
}

/** This is a contour-only adjustment: the wallpaper's pixels in the body stay unchanged. */
internal fun glassOutlineContrast(look: GlassLook, sceneDifficulty: Float, hasPhoto: Boolean): Float =
    if (look.autoContrast) {
        val difficulty = sceneDifficulty.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f
        (0.46f + difficulty * 0.47f + if (hasPhoto) 0f else 0.16f).coerceAtMost(0.94f)
    } else look.contrast.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0.30f

/** Coordinate the ridge and ripple displacement, and settle to the exact resting pose. */
internal fun waterRippleMotion(seconds: Float, strength: Float): Float {
    if (!seconds.isFinite() || !strength.isFinite() || seconds <= 0f || seconds >= 5f) return 0f
    val envelope = (seconds * 3f).coerceAtMost(1f) * (1f - seconds / 5f).let { it * it }
    return strength.coerceIn(0f, 1f) * envelope
}

internal fun waterlineFraction(mode: WaterlineMode, photoLine: Float?, manual: Float): Float? = when (mode) {
    WaterlineMode.Hidden -> null
    WaterlineMode.Manual -> manual.takeIf(Float::isFinite)?.coerceIn(0.04f, 0.94f) ?: 0.50f
    // A clock on an ordinary photo still has a water surface; distant horizons are not forced into it.
    WaterlineMode.Auto -> photoLine?.takeIf { it in 0.20f..0.72f } ?: 0.44f
}
