package app.atmos.vision

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.sqrt

/**
 * MobileCLIP-S0 in the vision process: pictures and words into the same 512-number space, so a
 * wallpaper can be described ("mountain, at night, moody"), compared with others, and found by text.
 * Sessions live only as long as the vision process does.
 */
internal object ClipModel {
    const val DIM = 512
    private const val SIDE = 256
    private var image: OrtSession? = null
    private var imageFrom: String? = null
    private var text: OrtSession? = null
    private var textFrom: String? = null
    private var tokenizer: ClipTokenizer? = null

    private fun options() = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(2)
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
    }

    /**
     * One vector for a whole (usually tall) wallpaper: the shortest side is scaled to 256 and three square
     * crops (top, middle, bottom) are averaged, so the sky and the ground both count. [photo] arrives
     * already scaled so its shortest side is 256.
     */
    @Synchronized
    fun embedImage(dir: File, photo: Bitmap, out: FloatBuffer) {
        val path = File(dir, "image.onnx").path
        if (imageFrom != path) { image?.close(); image = OrtEnvironment.getEnvironment().createSession(path, options()); imageFrom = path }
        val w = photo.width; val h = photo.height
        require(minOf(w, h) == SIDE)
        val crops = if (h > w) listOf(0f, 0.5f, 1f).map { 0 to ((h - SIDE) * it).toInt() }
            else listOf(0f, 0.5f, 1f).map { ((w - SIDE) * it).toInt() to 0 }
        val px = IntArray(SIDE * SIDE)
        val input = FloatBuffer.allocate(crops.size * 3 * SIDE * SIDE)
        for ((x, y) in crops) {
            photo.getPixels(px, 0, SIDE, x, y, SIDE, SIDE)
            // NCHW, 0..1, no mean/std: the model's own preprocessing.
            for (ch in 0..2) { val shift = 16 - ch * 8; for (p in px) input.put(((p ushr shift) and 255) / 255f) }
        }
        input.rewind()
        val env = OrtEnvironment.getEnvironment()
        OnnxTensor.createTensor(env, input, longArrayOf(crops.size.toLong(), 3, SIDE.toLong(), SIDE.toLong())).use { t ->
            image!!.run(mapOf("pixel_values" to t)).use { r ->
                @Suppress("UNCHECKED_CAST")
                val e = r[0].value as Array<FloatArray>
                val mean = FloatArray(DIM)
                for (v in e) { val n = norm(v); for (d in 0 until DIM) mean[d] += v[d] / n }
                val n = norm(mean)
                for (d in 0 until DIM) out.put(mean[d] / n)
            }
        }
    }

    /** Unit vectors for [texts], in the same space as the pictures. */
    @Synchronized
    fun embedTexts(dir: File, texts: Array<String>, out: FloatBuffer) {
        val path = File(dir, "text.onnx").path
        if (textFrom != path) {
            text?.close()
            text = OrtEnvironment.getEnvironment().createSession(path, options())
            tokenizer = ClipTokenizer(File(dir, "tokenizer.json").readText())
            textFrom = path
        }
        val env = OrtEnvironment.getEnvironment()
        for (t in texts) {
            val ids = LongBuffer.wrap(tokenizer!!.encode(t))
            OnnxTensor.createTensor(env, ids, longArrayOf(1, ClipTokenizer.CONTEXT.toLong())).use { tensor ->
                text!!.run(mapOf("input_ids" to tensor)).use { r ->
                    @Suppress("UNCHECKED_CAST")
                    val v = (r[0].value as Array<FloatArray>)[0]
                    val n = norm(v)
                    for (d in 0 until DIM) out.put(v[d] / n)
                }
            }
        }
    }

    private fun norm(v: FloatArray): Float { var s = 0f; for (x in v) s += x * x; return sqrt(s).coerceAtLeast(1e-6f) }
}
