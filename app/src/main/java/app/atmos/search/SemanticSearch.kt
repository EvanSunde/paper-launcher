package app.atmos.search

import android.content.Context
import app.atmos.data.AppCategory
import app.atmos.data.AppEntry
import app.atmos.vision.ModelStore
import app.atmos.vision.SmartModel
import app.atmos.vision.Vision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * Search by meaning, for when the name doesn't come to mind: "edit photos", "pay rent", "train tickets".
 * Each app is described in a sentence (its name, its kind, and words people use for that kind); the
 * optional language model turns sentences and the query into vectors, and the closest apps are offered
 * under the name matches. Works only when the model is downloaded; otherwise nothing changes.
 *
 * Vectors for app descriptions are kept in a small file, so only new apps and the query need the model.
 */
class SemanticSearch(private val context: Context, private val models: ModelStore) {
    private val lock = Mutex()
    private val vectors = HashMap<String, FloatArray>()
    private val queries = object : LinkedHashMap<String, FloatArray>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>) = size > 32
    }
    private var loaded = false
    private val file get() = File(context.noBackupFilesDir, "semantic-index.bin")

    fun available(): Boolean = models.isReady(SmartModel.Language)

    /** Apps whose description is close in meaning to [query], best first, leaving out [exclude]. */
    suspend fun related(query: String, apps: List<AppEntry>, exclude: Set<String>, max: Int = 4): List<Pair<AppEntry, Float>> {
        val q = query.trim()
        if (q.length < 3 || !available()) return emptyList()
        return lock.withLock {
            withContext(Dispatchers.IO) {
                load()
                val dir = models.dir(SmartModel.Language)
                val docs = apps.associateWith { describe(it) }
                val missing = docs.values.filter { it !in vectors }.distinct()
                if (missing.isNotEmpty()) {
                    missing.chunked(64).forEach { chunk ->
                        Vision.embedTexts(context, dir, chunk).forEachIndexed { i, v -> vectors[chunk[i]] = v }
                    }
                    save(docs.values.toSet())
                }
                val qv = queries[q.lowercase()] ?: Vision.embedTexts(context, dir, listOf(q)).first().also { queries[q.lowercase()] = it }
                val scored = docs.entries
                    .mapNotNull { (app, d) -> vectors[d]?.let { app to dot(qv, it) } }
                    .sortedByDescending { it.second }
                // Clearly the best fits only: above a floor, and close to the best one.
                val best = scored.firstOrNull()?.second ?: return@withContext emptyList()
                scored.filter { it.second >= THRESHOLD && it.second >= best * RELATIVE && it.first.key !in exclude }.take(max)
            }
        }
    }

    /** Forget every stored vector (the model was removed or replaced). */
    fun clear() { vectors.clear(); queries.clear(); file.delete() }

    private fun dot(a: FloatArray, b: FloatArray): Float { var s = 0f; for (i in a.indices) s += a[i] * b[i]; return s }

    private fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            if (!file.exists()) return
            DataInputStream(file.inputStream().buffered()).use { inp ->
                if (inp.readInt() != VERSION) return
                repeat(inp.readInt()) {
                    val text = inp.readUTF()
                    vectors[text] = FloatArray(inp.readInt()) { inp.readFloat() }
                }
            }
        }
    }

    /** Keeps only descriptions of apps that are still installed. */
    private fun save(keep: Set<String>) {
        vectors.keys.retainAll(keep)
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            DataOutputStream(tmp.outputStream().buffered()).use { out ->
                out.writeInt(VERSION); out.writeInt(vectors.size)
                vectors.forEach { (t, v) -> out.writeUTF(t); out.writeInt(v.size); v.forEach(out::writeFloat) }
            }
            tmp.renameTo(file)
        }
    }

    companion object {
        private const val VERSION = 1
        /** Cosine similarity a description must reach to be offered (calibrated on the shipped model). */
        const val THRESHOLD = 0.18f
        /** And it must be at least this share of the best match's similarity. */
        const val RELATIVE = 0.75f

        /** One sentence about an app: its name, the words in its package, its kind and what that kind is for. */
        fun describe(app: AppEntry): String {
            val pkgWords = app.packageName.split('.').drop(1)
                .filter { it.length > 2 && it !in setOf("android", "app", "apps", "com", "mobile", "google", "client", "main", "free", "pro", "lite") }
                .take(3).joinToString(" ")
            val kind = if (app.category == AppCategory.Other) "" else "${app.category.label}: ${WORDS[app.category].orEmpty()}"
            return listOf(app.label, pkgWords, kind).filter { it.isNotBlank() }.joinToString(". ")
        }

        private val WORDS = mapOf(
            AppCategory.Social to "chat, message friends, social network, share posts, video call",
            AppCategory.Media to "music, videos, movies, shows, podcasts, listen, watch, stream",
            AppCategory.Photos to "camera, pictures, gallery, edit photos, filters, design",
            AppCategory.Work to "email, documents, notes, calendar, meetings, files, tasks, office",
            AppCategory.Money to "bank, pay, send money, bills, rent, wallet, investments, UPI",
            AppCategory.Games to "play games, puzzles, fun",
            AppCategory.Travel to "maps, directions, taxi, ride, train and flight tickets, hotels, navigation",
            AppCategory.Shopping to "buy, order, food delivery, groceries, online store",
            AppCategory.News to "news, read books, articles, magazines",
            AppCategory.Tools to "utilities, files, settings, clock, calculator, browser, security",
        )
    }
}
