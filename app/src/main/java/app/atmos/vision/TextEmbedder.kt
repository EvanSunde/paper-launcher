package app.atmos.vision

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.sqrt

/**
 * Sentence embeddings (MiniLM-L6, 384 numbers per text, unit length) for search by meaning. Runs only in
 * the vision process. The session stays loaded while that process lives, which is the length of a search
 * session plus the vision process's short idle grace, then goes with it.
 */
internal object TextEmbedder {
    const val DIM = 384
    private const val BATCH = 16
    private var session: OrtSession? = null
    private var tokenizer: WordPiece? = null
    private var loadedFrom: String? = null

    @Synchronized
    private fun load(dir: File): Pair<OrtSession, WordPiece> {
        if (loadedFrom != dir.path) {
            session?.close()
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            session = env.createSession(File(dir, "model.onnx").path, opts)
            tokenizer = WordPiece(File(dir, "vocab.txt").readLines())
            loadedFrom = dir.path
        }
        return session!! to tokenizer!!
    }

    /** Writes one unit-length vector per text into [out], in order. */
    @Synchronized
    fun embed(dir: File, texts: Array<String>, out: FloatBuffer) {
        val (s, tok) = load(dir)
        val env = OrtEnvironment.getEnvironment()
        for (from in texts.indices step BATCH) {
            val batch = texts.copyOfRange(from, minOf(texts.size, from + BATCH)).map { tok.encode(it) }
            val len = batch.maxOf { it.size }
            val n = batch.size
            val ids = LongBuffer.allocate(n * len); val mask = LongBuffer.allocate(n * len); val types = LongBuffer.allocate(n * len)
            for (t in batch) for (i in 0 until len) {
                ids.put(if (i < t.size) t[i].toLong() else 0L)
                mask.put(if (i < t.size) 1L else 0L)
                types.put(0L)
            }
            ids.rewind(); mask.rewind(); types.rewind()
            val shape = longArrayOf(n.toLong(), len.toLong())
            OnnxTensor.createTensor(env, ids, shape).use { a ->
                OnnxTensor.createTensor(env, mask, shape).use { b ->
                    OnnxTensor.createTensor(env, types, shape).use { c ->
                        s.run(mapOf("input_ids" to a, "attention_mask" to b, "token_type_ids" to c)).use { result ->
                            @Suppress("UNCHECKED_CAST")
                            val hidden = result[0].value as Array<Array<FloatArray>>
                            for ((k, t) in batch.withIndex()) {
                                // Mean of the real tokens, then unit length: cosine becomes a dot product.
                                val v = FloatArray(DIM)
                                for (i in t.indices) { val h = hidden[k][i]; for (d in 0 until DIM) v[d] += h[d] }
                                var norm = 0f
                                for (d in 0 until DIM) { v[d] /= t.size; norm += v[d] * v[d] }
                                norm = sqrt(norm).coerceAtLeast(1e-6f)
                                for (d in 0 until DIM) out.put(v[d] / norm)
                            }
                        }
                    }
                }
            }
        }
    }
}
