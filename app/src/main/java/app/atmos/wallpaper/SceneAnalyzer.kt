package app.atmos.wallpaper

import android.app.WallpaperColors
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The one-time analysis of a wallpaper: palette, brightness and busyness maps, a blurred copy for glass,
 * and (with Google Play services) the subject mask for the depth clock and scene labels.
 * Results live in cache/scenes/<id>/ and are reused until the image changes.
 */
class SceneAnalyzer(private val context: Context, private val inference: Mutex = Mutex()) {
    private val root = File(context.cacheDir, "scenes")

    fun dir(id: String) = File(root, id)
    fun blurFile(id: String) = File(dir(id), "blur.png")
    fun cutoutFile(id: String) = File(dir(id), "subject.webp")
    /** The background behind the subject, filled in from its surroundings (patch over [plateRect]). */
    fun plateFile(id: String) = File(dir(id), "plate.webp")
    private fun profileFile(id: String) = File(dir(id), "profile.json")

    fun cached(id: String): SceneProfile? = runCatching {
        profileFile(id).takeIf { it.exists() }?.readText()?.let { SceneProfile.fromJson(org.json.JSONObject(it)) }
    }.getOrNull()?.takeIf { blurFile(id).exists() }

    /**
     * Analyses [bitmap] (already cropped to the screen). [deep] runs the ML steps; when false only the
     * cheap steps run, so a new wallpaper appears instantly and the depth layer follows a moment later.
     */
    suspend fun analyze(id: String, bitmap: Bitmap, deep: Boolean): SceneProfile = withContext(Dispatchers.Default) {
        val previous = cached(id)
        if (previous != null && (previous.segmented || !deep)) return@withContext previous
        dir(id).mkdirs()

        val base = previous ?: run {
            val colors = WallpaperColors.fromBitmap(scaled(bitmap, 270))
            val grid = Bitmap.createScaledBitmap(bitmap, SceneProfile.COLS * 8, SceneProfile.ROWS * 8, true)
            val (bright, busy) = cellStats(grid)
            val light = lightSide(grid)
            saveBlur(id, bitmap)
            SceneProfile(
                id = id, width = bitmap.width, height = bitmap.height,
                primary = colors.primaryColor.toArgb(),
                secondary = colors.secondaryColor?.toArgb() ?: colors.primaryColor.toArgb(),
                tertiary = colors.tertiaryColor?.toArgb() ?: colors.primaryColor.toArgb(),
                colorHints = colors.colorHints,
                brightness = bright, busyness = busy, subject = FloatArray(0), subjectBox = null,
                lightSide = light, labels = emptyList(), aesthetic = aesthetic(bright, busy), segmented = false,
            )
        }
        val profile = if (deep) inference.withLock {
            cached(id)?.takeIf { it.segmented } ?: deepAnalyze(id, bitmap, base)
        } else base
        profileFile(id).writeText(profile.toJson().toString())
        profile
    }

    private suspend fun deepAnalyze(id: String, bitmap: Bitmap, base: SceneProfile): SceneProfile {
        val small = scaled(bitmap, 540)
        val labels = runCatching {
            ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS).use { client ->
                client.process(InputImage.fromBitmap(small, 0)).await()
            }
                .filter { it.confidence > 0.55f }.sortedByDescending { it.confidence }.take(8).map { it.text to it.confidence }
        }.onFailure { Log.w(TAG, "labeling unavailable: ${it.message}") }.getOrDefault(base.labels)

        // Segment at (up to) full screen width: the mask edge is what makes depth look real, and a
        // half-resolution mask upscaled 2x leaves a soft, haloed outline around the subject.
        val segInput = scaled(bitmap, 1080)
        val client = runCatching {
            SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build())
        }.getOrElse {
            Log.w(TAG, "segmentation unavailable: ${it.message}")
            return base.copy(labels = labels, segmented = false)
        }
        return client.use {
            val seg = runCatching {
                client.process(InputImage.fromBitmap(segInput, 0)).await().foregroundConfidenceMask
            }.onFailure { Log.w(TAG, "segmentation unavailable: ${it.message}") }.getOrNull()
            if (seg == null) return@use base.copy(labels = labels, segmented = false)
            // Consume the confidence buffer directly while the client owns it.
            fromConfidence(id, bitmap, base.copy(labels = labels), seg, segInput.width, segInput.height)
        }
    }

    /** Turns a subject-confidence map (at [sw] x [sh]) into the depth layer, subject grid and box. */
    fun fromConfidence(id: String, bitmap: Bitmap, base: SceneProfile, conf: FloatArray, sw: Int, sh: Int): SceneProfile =
        fromConfidence(id, bitmap, base, FloatBuffer.wrap(conf), sw, sh)

    private fun fromConfidence(id: String, bitmap: Bitmap, base: SceneProfile, conf: FloatBuffer, sw: Int, sh: Int): SceneProfile {
        val cells = FloatArray(SceneProfile.COLS * SceneProfile.ROWS)
        val cellCounts = IntArray(cells.size)
        val fine = FloatArray(SceneProfile.FINE_COLS * SceneProfile.FINE_ROWS)
        val fineCounts = IntArray(fine.size)
        var minX = sw; var minY = sh; var maxX = -1; var maxY = -1
        for (i in 0 until sw * sh) {
            val c = conf[i]
            // Soft edge: confidence 0.35..0.65 fades in.
            val a = ((c - 0.35f) / 0.3f).coerceIn(0f, 1f)
            val x = i % sw; val y = i / sw
            val cell = (y * SceneProfile.ROWS / sh) * SceneProfile.COLS + (x * SceneProfile.COLS / sw)
            cells[cell] += a; cellCounts[cell]++
            val f = (y * SceneProfile.FINE_ROWS / sh) * SceneProfile.FINE_COLS + (x * SceneProfile.FINE_COLS / sw)
            fine[f] += a; fineCounts[f]++
            if (a > 0.5f) { minX = min(minX, x); minY = min(minY, y); maxX = max(maxX, x); maxY = max(maxY, y) }
        }
        for (i in cells.indices) cells[i] = if (cellCounts[i] == 0) 0f else cells[i] / cellCounts[i]
        for (i in fine.indices) fine[i] = if (fineCounts[i] == 0) 0f else fine[i] / fineCounts[i]
        val coverage = cells.average()
        // A subject that fills almost nothing or almost everything is not a usable depth layer.
        val box = if (maxX < 0 || coverage < 0.015 || coverage > 0.7) null else {
            val s = bitmap.width.toFloat() / sw
            Rect((minX * s).toInt(), (minY * s).toInt(), ((maxX + 1) * s).toInt().coerceAtMost(bitmap.width), ((maxY + 1) * s).toInt().coerceAtMost(bitmap.height))
        }
        if (box != null) {
            val mask = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
            try {
                val row = IntArray(sw)
                for (y in 0 until sh) {
                    for (x in row.indices) row[x] = ((conf[y * sw + x].coerceIn(0f, 1f) * 255).toInt() shl 24) or 0xFFFFFF
                    mask.setPixels(row, 0, sw, 0, y, sw, 1)
                }
                saveDepthLayers(id, bitmap, mask, box)
            } finally {
                mask.recycle()
            }
        } else {
            cutoutFile(id).delete()
            plateFile(id).delete()
        }
        val profile = base.copy(subject = cells, subjectFine = fine, subjectBox = box, segmented = true)
        runCatching { File(dir(id), "profile.json").writeText(profile.toJson().toString()) }
        return profile
    }

    /**
     * The two depth layers, both at full resolution:
     *  - the subject cut out (cropped to its box), drawn above the clock. The confidence map is upscaled
     *    smoothly first and only then turned into an edge, pulled ~1 px inward so no background fringe
     *    (halo) rides along with the subject;
     *  - a "plate": the background behind the subject, filled in from its surroundings (pull-push
     *    inpainting). When tilt moves the subject more than the background, the sliver it uncovers shows
     *    plausible background instead of a ghost copy of the subject.
     */
    private fun saveDepthLayers(id: String, full: Bitmap, confMask: Bitmap, box: Rect) {
        val region = plateRect(box, full.width, full.height)
        val rw = region.width(); val rh = region.height()
        val sx = confMask.width.toFloat() / full.width
        val src = Rect((region.left * sx).toInt(), (region.top * sx).toInt(), (region.right * sx).toInt().coerceAtMost(confMask.width), (region.bottom * sx).toInt().coerceAtMost(confMask.height))
        val up = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
        try {
            Canvas(up).drawBitmap(confMask, src, Rect(0, 0, rw, rh), Paint(Paint.FILTER_BITMAP_FLAG))
            writeLayers(id, full, box, region, up)
        } finally {
            up.recycle()
        }
    }

    private fun writeLayers(id: String, full: Bitmap, box: Rect, region: Rect, up: Bitmap) {
        val rw = region.width(); val rh = region.height()
        // Work one row at a time. Only the output and the upsampled mask need full resolution.
        val alpha = IntArray(rw)
        val pixels = IntArray(rw)
        val bw = box.width(); val bh = box.height()
        val ox = box.left - region.left; val oy = box.top - region.top
        val cut = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        try {
            for (y in 0 until bh) {
                up.getPixels(alpha, 0, bw, ox, oy + y, bw, 1)
                full.getPixels(pixels, 0, bw, box.left, box.top + y, bw, 1)
                for (x in 0 until bw) {
                    val c = (alpha[x] ushr 24) / 255f
                    val t = ((c - 0.47f) / 0.16f).coerceIn(0f, 1f)
                    val a = (t * t * (3f - 2f * t) * 255f).toInt()
                    pixels[x] = (a shl 24) or (pixels[x] and 0x00FFFFFF)
                }
                cut.setPixels(pixels, 0, bw, 0, y, bw, 1)
            }
            cutoutFile(id).outputStream().use { cut.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, it) }
        } finally {
            cut.recycle()
        }

        // Plate: sample directly into a quarter-resolution buffer for inpainting.
        val q = 4
        val qw = max(1, rw / q); val qh = max(1, rh / q)
        fun sample(source: Bitmap, area: Rect): IntArray {
            val small = Bitmap.createBitmap(qw, qh, Bitmap.Config.ARGB_8888)
            try {
                Canvas(small).drawBitmap(source, area, Rect(0, 0, qw, qh), Paint(Paint.FILTER_BITMAP_FLAG))
                return IntArray(qw * qh).also { small.getPixels(it, 0, qw, 0, 0, qw, qh) }
            } finally {
                small.recycle()
            }
        }
        val qPx = sample(full, region)
        val qc = sample(up, Rect(0, 0, rw, rh))
        val hole = BooleanArray(qw * qh) { (qc[it] ushr 24) > 40 }
        // Dilate by one quarter-pixel so the subject's soft edge is filled too.
        val holeD = BooleanArray(hole.size) { i ->
            val x = i % qw; val y = i / qw
            hole[i] || (x > 0 && hole[i - 1]) || (x < qw - 1 && hole[i + 1]) || (y > 0 && hole[i - qw]) || (y < qh - 1 && hole[i + qw])
        }
        val filled = pullPush(qPx, holeD, qw, qh)
        // Overwrite each consumed mask row with the finished plate.
        for (y in 0 until rh) {
            up.getPixels(alpha, 0, rw, 0, y, rw, 1)
            full.getPixels(pixels, 0, rw, region.left, region.top + y, rw, 1)
            for (x in 0 until rw) {
                val c = (alpha[x] ushr 24) / 255f
                if (c <= 0.12f) continue
                val t = ((c - 0.12f) / 0.25f).coerceIn(0f, 1f)
                val h = t * t * (3f - 2f * t)
                val f = sampleBilinear(filled, qw, qh, (x + 0.5f) / q - 0.5f, (y + 0.5f) / q - 0.5f)
                pixels[x] = mix(pixels[x], f, h)
            }
            up.setPixels(pixels, 0, rw, 0, y, rw, 1)
        }
        plateFile(id).outputStream().use { up.compress(Bitmap.CompressFormat.WEBP_LOSSY, 92, it) }
    }

    /** Pull-push inpainting: holes take the weighted average of ever coarser neighbourhoods. */
    private fun pullPush(px: IntArray, hole: BooleanArray, w0: Int, h0: Int): IntArray {
        class Level(val w: Int, val h: Int, val r: FloatArray, val g: FloatArray, val b: FloatArray, val wt: FloatArray)
        val n0 = w0 * h0
        val l0 = Level(w0, h0, FloatArray(n0) { ((px[it] shr 16) and 255).toFloat() }, FloatArray(n0) { ((px[it] shr 8) and 255).toFloat() },
            FloatArray(n0) { (px[it] and 255).toFloat() }, FloatArray(n0) { if (hole[it]) 0f else 1f })
        val levels = arrayListOf(l0)
        while (levels.last().w > 1 || levels.last().h > 1) {
            val a = levels.last()
            val w = (a.w + 1) / 2; val h = (a.h + 1) / 2
            val r = FloatArray(w * h); val g = FloatArray(w * h); val b = FloatArray(w * h); val wt = FloatArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                var sw = 0f; var sr = 0f; var sg = 0f; var sb = 0f
                for (dy in 0..1) for (dx in 0..1) {
                    val cx = x * 2 + dx; val cy = y * 2 + dy
                    if (cx >= a.w || cy >= a.h) continue
                    val j = cy * a.w + cx; val ww = a.wt[j]
                    sw += ww; sr += a.r[j] * ww; sg += a.g[j] * ww; sb += a.b[j] * ww
                }
                val i = y * w + x
                if (sw > 0f) { r[i] = sr / sw; g[i] = sg / sw; b[i] = sb / sw }
                wt[i] = min(1f, sw)
            }
            levels += Level(w, h, r, g, b, wt)
        }
        for (li in levels.size - 2 downTo 0) {
            val f = levels[li]; val c = levels[li + 1]
            for (y in 0 until f.h) for (x in 0 until f.w) {
                val i = y * f.w + x
                val ww = f.wt[i]
                if (ww >= 1f) continue
                val cx = ((x - 0.5f) / 2f).coerceIn(0f, (c.w - 1).toFloat()); val cy = ((y - 0.5f) / 2f).coerceIn(0f, (c.h - 1).toFloat())
                val x0 = cx.toInt(); val y0 = cy.toInt(); val x1 = min(x0 + 1, c.w - 1); val y1 = min(y0 + 1, c.h - 1)
                val fx = cx - x0; val fy = cy - y0
                fun bil(a: FloatArray) = (a[y0 * c.w + x0] * (1 - fx) + a[y0 * c.w + x1] * fx) * (1 - fy) + (a[y1 * c.w + x0] * (1 - fx) + a[y1 * c.w + x1] * fx) * fy
                f.r[i] = f.r[i] * ww + bil(c.r) * (1 - ww)
                f.g[i] = f.g[i] * ww + bil(c.g) * (1 - ww)
                f.b[i] = f.b[i] * ww + bil(c.b) * (1 - ww)
                f.wt[i] = 1f
            }
        }
        return IntArray(n0) { i -> (0xFF shl 24) or (l0.r[i].toInt().coerceIn(0, 255) shl 16) or (l0.g[i].toInt().coerceIn(0, 255) shl 8) or l0.b[i].toInt().coerceIn(0, 255) }
    }

    private fun sampleBilinear(px: IntArray, w: Int, h: Int, fx0: Float, fy0: Float): Int {
        val fx = fx0.coerceIn(0f, (w - 1).toFloat()); val fy = fy0.coerceIn(0f, (h - 1).toFloat())
        val x0 = fx.toInt(); val y0 = fy.toInt(); val x1 = min(x0 + 1, w - 1); val y1 = min(y0 + 1, h - 1)
        val tx = fx - x0; val ty = fy - y0
        return mix(mix(px[y0 * w + x0], px[y0 * w + x1], tx), mix(px[y1 * w + x0], px[y1 * w + x1], tx), ty)
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = (((a shr s) and 255) * (1 - t) + ((b shr s) and 255) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** A 1/8-size blurred copy. Drawn scaled up behind glass, it looks like live blur for nearly no GPU cost. */
    private fun saveBlur(id: String, full: Bitmap) {
        val small = Bitmap.createScaledBitmap(full, max(1, full.width / 8), max(1, full.height / 8), true)
        val blurred = boxBlur(small, radius = 5, passes = 3)
        blurFile(id).outputStream().use { blurred.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun cellStats(grid: Bitmap): Pair<FloatArray, FloatArray> {
        val w = grid.width; val h = grid.height
        val px = IntArray(w * h).also { grid.getPixels(it, 0, w, 0, 0, w, h) }
        val lum = FloatArray(px.size) { i -> luminance(px[i]) }
        val bright = FloatArray(SceneProfile.COLS * SceneProfile.ROWS)
        val busy = FloatArray(bright.size)
        val cw = w / SceneProfile.COLS; val ch = h / SceneProfile.ROWS
        for (cy in 0 until SceneProfile.ROWS) for (cx in 0 until SceneProfile.COLS) {
            var sum = 0f; var edges = 0f; var n = 0
            for (y in cy * ch until (cy + 1) * ch) for (x in cx * cw until (cx + 1) * cw) {
                val l = lum[y * w + x]
                sum += l; n++
                if (x + 1 < w) edges += abs(l - lum[y * w + x + 1])
                if (y + 1 < h) edges += abs(l - lum[(y + 1) * w + x])
            }
            bright[cy * SceneProfile.COLS + cx] = sum / n
            busy[cy * SceneProfile.COLS + cx] = (edges / n * 6f).coerceIn(0f, 1f)
        }
        return bright to busy
    }

    private fun lightSide(grid: Bitmap): Float {
        val w = grid.width; val h = grid.height
        var left = 0f; var right = 0f
        for (y in 0 until h) for (x in 0 until w) {
            val l = luminance(grid.getPixel(x, y))
            if (x < w / 2) left += l else right += l
        }
        val d = (right - left) / ((right + left).coerceAtLeast(1f))
        return (d * 4f).coerceIn(-1f, 1f)
    }

    private fun aesthetic(bright: FloatArray, busy: FloatArray): Float {
        val contrast = (bright.max() - bright.min()).coerceIn(0f, 1f)
        val detail = busy.average().toFloat()
        // Reward clear contrast and moderate detail; very flat or very noisy images score lower.
        return (0.55f * contrast + 0.45f * (1f - abs(detail - 0.3f) / 0.7f)).coerceIn(0f, 1f)
    }

    companion object {
        private const val TAG = "AtmosScene"

        /** The patch of screen the plate covers: the subject's box plus a margin. */
        fun plateRect(box: Rect, width: Int, height: Int): Rect {
            val m = max(24, (width * 0.04f).toInt())
            return Rect((box.left - m).coerceAtLeast(0), (box.top - m).coerceAtLeast(0), (box.right + m).coerceAtMost(width), (box.bottom + m).coerceAtMost(height))
        }

        fun luminance(c: Int): Float {
            fun ch(v: Int): Float { val d = v / 255f; return if (d <= 0.03928f) d / 12.92f else ((d + 0.055f) / 1.055f).pow(2.4f) }
            return 0.2126f * ch(Color.red(c)) + 0.7152f * ch(Color.green(c)) + 0.0722f * ch(Color.blue(c))
        }

        fun scaled(b: Bitmap, maxWidth: Int): Bitmap =
            if (b.width <= maxWidth) b else Bitmap.createScaledBitmap(b, maxWidth, (b.height * maxWidth.toFloat() / b.width).toInt(), true)

        /** Separable box blur, [passes] times: close to Gaussian, done in plain Kotlin on a tiny bitmap. */
        fun boxBlur(src: Bitmap, radius: Int, passes: Int): Bitmap {
            val w = src.width; val h = src.height
            var a = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }
            var b = IntArray(w * h)
            repeat(passes) {
                blurLine(a, b, w, h, radius, horizontal = true)
                blurLine(b, a, w, h, radius, horizontal = false)
            }
            return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888)
        }

        private fun blurLine(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
            val lines = if (horizontal) h else w
            val len = if (horizontal) w else h
            for (line in 0 until lines) {
                var sr = 0; var sg = 0; var sb = 0; var sa = 0
                fun idx(i: Int): Int { val k = i.coerceIn(0, len - 1); return if (horizontal) line * w + k else k * w + line }
                for (i in -r..r) { val c = src[idx(i)]; sa += c ushr 24; sr += (c shr 16) and 255; sg += (c shr 8) and 255; sb += c and 255 }
                val n = 2 * r + 1
                for (i in 0 until len) {
                    dst[idx(i)] = ((sa / n) shl 24) or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
                    val out = src[idx(i - r)]; val inn = src[idx(i + r + 1)]
                    sa += (inn ushr 24) - (out ushr 24)
                    sr += ((inn shr 16) and 255) - ((out shr 16) and 255)
                    sg += ((inn shr 8) and 255) - ((out shr 8) and 255)
                    sb += (inn and 255) - (out and 255)
                }
            }
        }
    }
}
