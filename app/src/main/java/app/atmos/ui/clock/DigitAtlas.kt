package app.atmos.ui.clock

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.atmos.R
import app.atmos.wallpaper.SceneAnalyzer
import java.io.File
import kotlin.math.max

/** One pre-rendered character: an alpha mask plus where it sits relative to the pen at the baseline. */
class Glyph(
    val image: ImageBitmap,
    /** Bitmap's top-left relative to the pen position on the baseline. */
    val dx: Float, val dy: Float,
    /** Drawn size (the soft variant is stored at 1/4 and scaled up). */
    val w: Int, val h: Int,
    val advance: Float,
) {
    /** The mask as a shader, made once: lens faces sample it every frame. */
    val maskShader: android.graphics.BitmapShader by lazy {
        android.graphics.BitmapShader(image.asAndroidBitmap(),
            android.graphics.Shader.TileMode.DECAL, android.graphics.Shader.TileMode.DECAL)
    }
}

/** Roboto Flex settings for one clock face. YTFI = figure height (taller digits), a Flex parametric axis. */
data class FontSpec(
    val weight: Int, val width: Float, val grade: Int = 0, val figureHeight: Int = 738,
    /** Outline mask stroke, as a fraction of the size. */
    val stroke: Float = 0.02f,
) {
    fun variation() = "'wght' $weight, 'wdth' $width, 'opsz' 144, 'GRAD' $grade, 'YTFI' $figureHeight"
}

/**
 * Every character the clock needs ("0"–"9" and ":"), rendered once per face and size as alpha masks:
 * a solid fill, a hairline outline, and a soft (blurred) copy for glows and shadows. Faces then draw
 * these bitmaps with tints, blends and offsets — extrusion, glass, water, paint — at almost no cost per
 * frame, instead of laying out large text (which Android draws as paths) every frame.
 */
class DigitAtlas(
    val size: Float,
    val fill: Map<Char, Glyph>,
    val line: Map<Char, Glyph>,
    val soft: Map<Char, Glyph>,
    /** Height of the digits above the baseline. */
    val capHeight: Float,
    val maxAdvance: Float,
) {
    fun advance(c: Char) = fill[c]?.advance ?: 0f

    companion object {
        const val CHARS = "0123456789:"
        // A large clock can cost several MiB per size. Budget pixels, not font variations.
        private val cache = object : LruCache<String, DigitAtlas>(8 * 1024 * 1024) {
            override fun sizeOf(key: String, value: DigitAtlas): Int =
                listOf(value.fill, value.line, value.soft).sumOf { layer ->
                    layer.values.sumOf { it.image.asAndroidBitmap().allocationByteCount }
                }
        }

        internal fun trimMemory() {
            cache.evictAll()
            faces.evictAll()
            planningGlyphs.evictAll()
            GlowAtlas.trimMemory()
        }

        @Volatile private var fontFile: File? = null

        fun cached(spec: FontSpec, sizePx: Float): DigitAtlas? = cache.get(key(spec, sizePx))

        private fun key(spec: FontSpec, sizePx: Float) = "${spec.variation()}/${spec.stroke}@${sizePx.toInt()}"

        /** Builds (or returns) the atlas. Call off the main thread: ~10–30 ms for a large face. */
        fun get(context: Context, spec: FontSpec, sizePx: Float): DigitAtlas {
            cache.get(key(spec, sizePx))?.let { return it }
            val tf = cachedFace(context, spec)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = tf; textSize = sizePx; color = android.graphics.Color.WHITE }
            val stroke = Paint(paint).apply { style = Paint.Style.STROKE; strokeWidth = max(1.5f, sizePx * spec.stroke); strokeJoin = Paint.Join.ROUND }
            val pad = (sizePx * 0.14f).toInt().coerceAtLeast(6)
            val fill = HashMap<Char, Glyph>(); val line = HashMap<Char, Glyph>(); val soft = HashMap<Char, Glyph>()
            var cap = 0f; var maxAdv = 0f
            for (ch in CHARS) {
                val s = ch.toString()
                val b = Rect().also { paint.getTextBounds(s, 0, 1, it) }
                val w = b.width() + 2 * pad; val h = b.height() + 2 * pad
                val adv = paint.measureText(s)
                if (ch.isDigit()) { cap = max(cap, -b.top.toFloat()); maxAdv = max(maxAdv, adv) }
                fun render(p: Paint): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8).also {
                    Canvas(it).drawText(s, (pad - b.left).toFloat(), (pad - b.top).toFloat(), p)
                }
                val dx = (b.left - pad).toFloat(); val dy = (b.top - pad).toFloat()
                val f = render(paint)
                fill[ch] = Glyph(f.asImageBitmap(), dx, dy, w, h, adv)
                line[ch] = Glyph(render(stroke).asImageBitmap(), dx, dy, w, h, adv)
                // Soft copy at 1/4 size, box-blurred: drawn scaled up it is a smooth glow or shadow.
                val small = Bitmap.createBitmap(max(1, w / 4), max(1, h / 4), Bitmap.Config.ARGB_8888)
                Canvas(small).drawBitmap(f, Rect(0, 0, w, h), Rect(0, 0, small.width, small.height), Paint(Paint.FILTER_BITMAP_FLAG))
                soft[ch] = Glyph(SceneAnalyzer.boxBlur(small, radius = 2, passes = 3).asImageBitmap(), dx, dy, w, h, adv)
                small.recycle()
            }
            return DigitAtlas(sizePx, fill, line, soft, cap, maxAdv).also { cache.put(key(spec, sizePx), it) }
        }

        /**
         * Compact normalized samples of the actual Roboto Flex ink, by numeral. The planner
         * tests every numeral in each slot (not just the current time), so the layout stays put
         * when the digits change. Only the planner asks for these, not the frame renderer.
         */
        private val planningGlyphs = LruCache<FontSpec, List<FloatArray>>(12)

        fun planningGlyphs(context: Context, spec: FontSpec): List<FloatArray> {
            planningGlyphs.get(spec)?.let { return it }
            val font = cachedFace(context, spec)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = font
                textSize = 44f
                color = android.graphics.Color.WHITE
            }
            val advance = (0..9).maxOf { paint.measureText(it.toString()) }.coerceAtLeast(1f)
            val cap = (0..9).maxOf {
                val b = Rect()
                val text = it.toString()
                paint.getTextBounds(text, 0, 1, b)
                -b.top
            }.coerceAtLeast(1)
            val w = kotlin.math.ceil(advance).toInt()
            val result = (0..9).map { value ->
                val glyph = Bitmap.createBitmap(w, cap, Bitmap.Config.ARGB_8888)
                Canvas(glyph).drawText(value.toString(), 0f, cap.toFloat(), paint)
                val px = IntArray(w * cap)
                glyph.getPixels(px, 0, w, 0, 0, w, cap)
                glyph.recycle()
                val xy = ArrayList<Float>(120)
                // Average within coarse cells, rather than relying on one pixel to hit a thin stroke.
                for (y in 0 until cap step 3) for (x in 0 until w step 3) {
                    var sum = 0; var xSum = 0; var ySum = 0
                    for (dy in y until minOf(y + 3, cap)) for (dx in x until minOf(x + 3, w)) {
                        val a = px[dy * w + dx] ushr 24
                        sum += a; xSum += dx * a; ySum += dy * a
                    }
                    if (sum > 140) {
                        xy += ((xSum.toFloat() / sum + 0.5f) / advance).coerceIn(0f, 1f)
                        xy += (ySum.toFloat() / sum + 0.5f) / cap
                    }
                }
                xy.toFloatArray()
            }
            planningGlyphs.put(spec, result)
            return result
        }

        private val faces = LruCache<String, Typeface>(24)

        private fun cachedFace(context: Context, spec: FontSpec): Typeface = synchronized(faces) {
            val key = spec.variation()
            faces.get(key) ?: typeface(context, spec).also { faces.put(key, it) }
        }

        /**
         * Width of [text] and the digits' cap height, in px, for this font and size, without rendering
         * anything: used to plan where the clock goes before it is drawn.
         */
        fun measure(context: Context, spec: FontSpec, sizePx: Float, text: String): Pair<Float, Float> {
            val tf = cachedFace(context, spec)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; textSize = sizePx }
            val b = Rect().also { paint.getTextBounds("0", 0, 1, it) }
            return paint.measureText(text) to (-b.top).toFloat()
        }

        /** Envelope for any time, including the widest digit and cap-height combination. */
        fun clockEnvelope(context: Context, spec: FontSpec, sizePx: Float, digits: Int, separator: Boolean): Pair<Float, Float> {
            val tf = cachedFace(context, spec)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = tf; textSize = sizePx }
            val b = Rect()
            var width = 0f
            var cap = 0f
            for (ch in '0'..'9') {
                val ink = ch.toString()
                paint.getTextBounds(ink, 0, 1, b)
                width = max(width, max(paint.measureText(ink), b.right.toFloat()) - minOf(0, b.left))
                cap = max(cap, -b.top.toFloat())
            }
            return (width * digits + if (separator) paint.measureText(":") else 0f) to cap
        }

        private fun typeface(context: Context, spec: FontSpec): Typeface {
            val f = fontFile ?: synchronized(this) {
                fontFile ?: File(context.filesDir, "fonts/roboto_flex.ttf").also { out ->
                    if (!out.exists() || out.length() == 0L) {
                        out.parentFile?.mkdirs()
                        context.resources.openRawResource(R.font.roboto_flex).use { i -> out.outputStream().use { i.copyTo(it) } }
                    }
                    fontFile = out
                }
            }
            return runCatching { Typeface.Builder(f).setFontVariationSettings(spec.variation()).build() }.getOrNull() ?: Typeface.DEFAULT_BOLD
        }
    }
}
