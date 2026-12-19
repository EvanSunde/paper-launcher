package app.atmos.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import app.atmos.vision.ModelStore
import app.atmos.vision.SmartModel
import app.atmos.vision.Vision
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.exp

/**
 * What each wallpaper shows, from the optional image model (MobileCLIP-S0, on the phone): one vector per
 * photo, kept in a small file. From it come
 *
 * - **concepts** for the design engine ([SceneSemanticsHub]): style, subject and light/mood, each group
 *   scored against the others in it, never as a template;
 * - **similar wallpapers**, and rotation that avoids showing two near-identical photos in a row;
 * - **search by description** ("snowy peaks at dawn"), with the optional text model.
 *
 * The concepts' own vectors were computed once from the same model and ship as an asset.
 */
class WallpaperSense(private val context: Context, private val models: ModelStore) {
    private val lock = Mutex()
    private val vectors = HashMap<String, FloatArray>()
    private var loaded = false
    private val file get() = File(context.noBackupFilesDir, "wallpaper-sense.bin")
    private val concepts: List<Pair<String, FloatArray>> by lazy { readConcepts() }

    fun available(): Boolean = models.isReady(SmartModel.Vision)
    fun searchable(): Boolean = available() && models.isReady(SmartModel.VisionSearch)

    /** Publishes what [id] shows: at once when known, else after reading [photo] (call off the main thread). */
    suspend fun understand(id: String, photo: Bitmap?) {
        if (!available()) { SceneSemanticsHub.publish(null); return }
        val v = lock.withLock {
            load()
            vectors[id] ?: photo?.let { p ->
                runCatching { Vision.clipImage(context, p, models.dir(SmartModel.Vision)) }
                    .onFailure { Log.w(TAG, "image model failed", it) }.getOrNull()
                    ?.also { vectors[id] = it; save() }
            }
        } ?: return
        SceneSemanticsHub.publish(SceneSemantics(id, score(v)))
    }

    /** Reads up to [max] wallpapers that have no vector yet, decoding each with [decode]. For maintenance. */
    suspend fun index(ids: List<String>, max: Int, decode: (String) -> Bitmap?) {
        if (!available()) return
        var done = 0
        for (id in ids) {
            if (done >= max) break
            if (lock.withLock { load(); id in vectors }) continue
            val bmp = runCatching { decode(id) }.getOrNull() ?: continue
            try {
                val v = runCatching { Vision.clipImage(context, bmp, models.dir(SmartModel.Vision)) }.getOrNull() ?: continue
                lock.withLock { vectors[id] = v; save() }
                done++
            } finally { bmp.recycle() }
        }
    }

    /** Cosine similarity of two wallpapers, when both have been read. */
    fun similarity(a: String?, b: String?): Float? {
        if (a == null || b == null) return null
        val va = vectors[a] ?: return null; val vb = vectors[b] ?: return null
        return dot(va, vb)
    }

    /** The wallpapers most like [id] among [pool], best first. */
    fun similar(id: String, pool: Collection<String>, max: Int = 6): List<Pair<String, Float>> {
        val v = vectors[id] ?: return emptyList()
        return pool.filter { it != id }.mapNotNull { o -> vectors[o]?.let { o to dot(v, it) } }.sortedByDescending { it.second }.take(max)
    }

    /** Wallpapers in [pool] that fit a description, best first. Needs both image and text models. */
    suspend fun search(query: String, pool: Collection<String>, max: Int = 12): List<Pair<String, Float>> {
        if (!searchable() || query.isBlank()) return emptyList()
        lock.withLock { load() }
        val q = runCatching { Vision.clipTexts(context, models.dir(SmartModel.VisionSearch), listOf("a photo of ${query.trim()}")).first() }
            .onFailure { Log.w(TAG, "text model failed", it) }.getOrNull() ?: return emptyList()
        val scored = pool.mapNotNull { id -> vectors[id]?.let { id to dot(q, it) } }.sortedByDescending { it.second }
        val best = scored.firstOrNull()?.second ?: return emptyList()
        // Pictures and words sit further apart than pictures do: keep those near the best match.
        return scored.filter { it.second >= best - 0.04f && it.second > 0.15f }.take(max)
    }

    fun indexedCount(): Int = vectors.size

    fun clear() { vectors.clear(); file.delete(); SceneSemanticsHub.publish(null) }

    /** Concept scores: within each group, a softmax at CLIP's temperature, rescaled so the strongest is 1. */
    internal fun score(v: FloatArray): Map<String, Float> {
        val byId = concepts.associate { it.first to dot(v, it.second) }
        val out = HashMap<String, Float>()
        for (group in SceneConcepts.GROUPS) {
            val cos = group.mapNotNull { k -> byId[k]?.let { k to it } }
            if (cos.isEmpty()) continue
            val top = cos.maxOf { it.second }
            cos.forEach { (k, c) -> out[k] = exp(100f * (c - top)) }
        }
        return out.filterValues { it > 0.05f }
    }

    private fun dot(a: FloatArray, b: FloatArray): Float { var s = 0f; for (i in a.indices) s += a[i] * b[i]; return s }

    private fun readConcepts(): List<Pair<String, FloatArray>> = runCatching {
        DataInputStream(context.assets.open("scene_concepts.bin").buffered()).use { inp ->
            val n = inp.readInt(); val dim = inp.readInt()
            List(n) {
                val name = ByteArray(inp.readUnsignedShort()).also { inp.readFully(it) }.toString(Charsets.UTF_8)
                name to FloatArray(dim) { inp.readFloat() }
            }
        }
    }.getOrElse { Log.w(TAG, "concepts missing", it); emptyList() }

    private fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            if (!file.exists()) return
            DataInputStream(file.inputStream().buffered()).use { inp ->
                if (inp.readInt() != VERSION) return
                repeat(inp.readInt()) { vectors[inp.readUTF()] = FloatArray(inp.readInt()) { inp.readFloat() } }
            }
        }
    }

    private fun save() {
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            DataOutputStream(tmp.outputStream().buffered()).use { out ->
                out.writeInt(VERSION); out.writeInt(vectors.size)
                vectors.forEach { (k, v) -> out.writeUTF(k); out.writeInt(v.size); v.forEach(out::writeFloat) }
            }
            tmp.renameTo(file)
        }
    }

    private companion object {
        const val TAG = "PaperSense"
        const val VERSION = 1
    }
}
