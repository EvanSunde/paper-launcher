package app.atmos.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.atmos.core.color.OkLch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Immutable
class AppIcon(
    /** The app's own full-color icon. */
    val full: ImageBitmap,
    /** Line-style mask (alpha only), tinted at draw time. Null when no good line source exists. */
    val line: ImageBitmap?,
    /** True when [line] is the app's own themed-icon layer rather than a derived silhouette. */
    val lineIsNative: Boolean,
    /** The icon's most characteristic color, used for "app color" glow. */
    val brand: Color,
    /** A soft, blurred copy of [line] (or of the icon's shape), drawn tinted behind it: the inner glow. */
    val halo: ImageBitmap? = null,
)

/**
 * Renders icons once per size and keeps them in a memory-bounded cache (about 12 MB).
 * Line masks are ALPHA_8 bitmaps: a quarter of the memory of a color icon.
 */
class IconCache(private val context: Context, private val repo: AppRepository, private val pack: () -> String = { "" }) {
    val packs by lazy { IconPacks(context) }

    /** Forget rendered icons, e.g. after the icon pack changes. */
    fun clear() = cache.evictAll()
    fun trimMemory() = cache.trimToSize(cache.maxSize() / 2)

    private val cache = object : LruCache<String, AppIcon>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: AppIcon): Int =
            value.full.width * value.full.height * 4 + (value.line?.let { it.width * it.height } ?: 0) + (value.halo?.let { it.width * it.height } ?: 0)
    }

    @androidx.annotation.VisibleForTesting
    fun prime(key: String, sizePx: Int, icon: AppIcon) { cache.put("$key@$sizePx@${pack()}", icon) }

    fun peek(key: String, sizePx: Int): AppIcon? = cache.get("$key@$sizePx@${pack()}")

    suspend fun get(app: AppEntry, sizePx: Int): AppIcon? {
        val packName = pack()
        val cacheKey = "${app.key}@$sizePx@$packName"
        cache.get(cacheKey)?.let { return it }
        return withContext(Dispatchers.Default) {
            val info = repo.info(app.key) ?: return@withContext null
            val density = context.resources.displayMetrics.densityDpi
            val drawable = runCatching {
                if (app.isWork) info.getBadgedIcon(density) else info.getIcon(density)
            }.getOrNull() ?: return@withContext null
            // An icon pack's icon, if the chosen pack has one for this app.
            val packed = if (packName.isNotBlank() && !app.isWork) runCatching { packs.drawable(packName, app.component, density) }.getOrNull() else null
            val full = render(packed ?: drawable, sizePx)
            val (line, native) = if (packed != null && packs.isLinePack(packName)) packMask(packed, sizePx) to true
                else lineMask(drawable, sizePx)
            val icon = AppIcon(full.asImageBitmap(), line?.asImageBitmap(), native, brandColor(full), halo(line ?: full))
            cache.put(cacheKey, icon)
            icon
        }
    }

    private fun render(d: Drawable, size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        d.setBounds(0, 0, size, size)
        d.draw(c)
        return bmp
    }

    /**
     * Line source, in the spec's order:
     * 1. the app's own monochrome (themed) icon layer, Android 13+;
     * 2. the adaptive icon's foreground layer as a silhouette, when it is a logo rather than a full-bleed image.
     * (Icon packs come in a later phase.)
     */
    private fun lineMask(d: Drawable, size: Int): Pair<Bitmap?, Boolean> {
        if (d !is AdaptiveIconDrawable) return null to false
        if (Build.VERSION.SDK_INT >= 33) {
            d.monochrome?.let { return layerMask(it, size) to true }
        }
        val fg = d.foreground ?: return null to false
        val mask = layerMask(fg, size)
        // A foreground covering most of the safe zone is a picture, not a logo: a silhouette would be a blob.
        return if (coverage(mask) < 0.55f) mask to false else null to false
    }

    /** A line pack's drawing as an alpha mask: its strokes become Paper's tinted, glowing symbol. */
    private fun packMask(d: Drawable, size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8)
        val c = Canvas(bmp)
        val inset = (size * 0.06f).toInt()
        d.setBounds(inset, inset, size - inset, size - inset)
        d.draw(c)
        return bmp
    }

    /** Adaptive layers are 108 dp with a 72 dp visible area: draw at 150% so the visible part fills the bitmap. */
    private fun layerMask(layer: Drawable, size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8)
        val c = Canvas(bmp)
        val inset = size / 4
        layer.setBounds(-inset, -inset, size + inset, size + inset)
        layer.draw(c)
        return bmp
    }

    private fun coverage(mask: Bitmap): Float {
        val small = Bitmap.createScaledBitmap(mask, 16, 16, true)
        var opaque = 0
        for (y in 0 until 16) for (x in 0 until 16) if (android.graphics.Color.alpha(small.getPixel(x, y)) > 128) opaque++
        return opaque / 256f
    }

    /** The glyph at a third of its size, blurred: scaled back up it is a smooth light behind the glyph. */
    fun halo(src: Bitmap): ImageBitmap? = haloOf(src)

    companion object { fun haloOf(src: Bitmap): ImageBitmap? = runCatching {
        val w = (src.width / 3).coerceAtLeast(4); val h = (src.height / 3).coerceAtLeast(4)
        val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(small).drawBitmap(src, android.graphics.Rect(0, 0, src.width, src.height), android.graphics.Rect(0, 0, w, h), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply { color = android.graphics.Color.WHITE })
        val blurred = app.atmos.wallpaper.SceneAnalyzer.boxBlur(small, radius = (w / 14).coerceAtLeast(1), passes = 2)
        small.recycle()
        // Keep only the alpha: the glow is tinted when drawn.
        blurred.extractAlpha().also { blurred.recycle() }.asImageBitmap()
    }.getOrNull() }

    private fun brandColor(bmp: Bitmap): Color {
        val small = Bitmap.createScaledBitmap(bmp, 12, 12, true)
        var best: OkLch? = null
        var bestScore = -1.0
        for (y in 0 until 12) for (x in 0 until 12) {
            val px = small.getPixel(x, y)
            if (android.graphics.Color.alpha(px) < 200) continue
            val lch = OkLch.fromArgb(px)
            // Favour colorful, mid-lightness pixels: the "brand" color, not the white background.
            val score = lch.c * (1.0 - kotlin.math.abs(lch.l - 0.62))
            if (score > bestScore) { bestScore = score; best = lch }
        }
        val b = best ?: return Color(0xFF9AA4B5)
        return b.withL(b.l.coerceIn(0.55, 0.8)).withC(maxOf(b.c, 0.06)).toColor()
    }
}
