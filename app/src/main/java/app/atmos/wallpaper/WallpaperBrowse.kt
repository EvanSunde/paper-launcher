package app.atmos.wallpaper

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class WallCollection(val label: String) {
    All("All"), Favorites("Favorites"), Dark("Dark"), Bright("Bright"),
    Quiet("Quiet"), Vivid("Vivid"), Warm("Warm"), Cool("Cool"), Similar("Similar"),
}

/** Compact, local-only description of a photo's palette and structure, not an AI caption. */
internal data class WallLook(val light: Int, val detail: Int, val palette: List<Int>, val layout: List<Int>) {
    fun belongsTo(collection: WallCollection): Boolean = when (collection) {
        WallCollection.Dark -> light <= 92
        WallCollection.Bright -> light >= 157
        WallCollection.Quiet -> detail <= 19
        WallCollection.Vivid -> palette.drop(1).sum() >= 57
        WallCollection.Warm -> temperature(1, 2, 3) >= 38
        WallCollection.Cool -> temperature(5, 6, 7) >= 38
        else -> false
    }

    private fun temperature(a: Int, b: Int, c: Int): Int = palette[a] + palette[b] + palette[c]

    fun distance(other: WallLook): Float {
        val colors = palette.indices.sumOf { abs(palette[it] - other.palette[it]) } / 200f
        val structure = layout.indices.sumOf { abs(layout[it] - other.layout[it]) } / (layout.size * 255f)
        val lighting = abs(light - other.light) / 255f
        val texture = abs(detail - other.detail) / 100f
        return .48f * colors + .30f * structure + .14f * lighting + .08f * texture
    }

    fun encode() = (listOf(light, detail) + palette + layout).joinToString(",")

    companion object {
        const val SIDE = 32
        fun decode(encoded: String): WallLook? {
            if (encoded.length > 128) return null
            val values = encoded.split(',').map { it.toIntOrNull() ?: return null }
            if (values.size != 26 || values[0] !in 0..255 || values[1] !in 0..100 ||
                values.subList(2, 10).any { it !in 0..100 } ||
                values.subList(2, 10).sum() !in 96..104 ||
                values.drop(10).any { it !in 0..255 }
            ) return null
            return WallLook(values[0], values[1], values.subList(2, 10), values.drop(10))
        }

        fun fromPixels(pixels: IntArray): WallLook {
            require(pixels.size == SIDE * SIDE)
            val buckets = IntArray(8)
            val layout = IntArray(16)
            val luma = IntArray(pixels.size)
            var light = 0
            var detail = 0
            for (i in pixels.indices) {
                val color = pixels[i]
                val r = color ushr 16 and 255
                val g = color ushr 8 and 255
                val b = color and 255
                val level = (54 * r + 183 * g + 19 * b) / 256
                val x = i % SIDE
                val y = i / SIDE
                luma[i] = level
                light += level
                layout[y / 8 * 4 + x / 8] += level
                if (x > 0) detail += abs(level - luma[i - 1])
                if (y > 0) detail += abs(level - luma[i - SIDE])
                val hi = maxOf(r, g, b)
                val range = hi - minOf(r, g, b)
                if (hi < 35 || range < 24 || range * 4 < hi) {
                    buckets[0]++
                } else {
                    val h = when (hi) {
                        r -> (g - b) / range.toFloat()
                        g -> 2f + (b - r) / range.toFloat()
                        else -> 4f + (r - g) / range.toFloat()
                    } * 60f
                    val degrees = (h + 360f) % 360f
                    val bucket = when {
                        degrees < 20 || degrees >= 345 -> 1
                        degrees < 45 -> 2
                        degrees < 75 -> 3
                        degrees < 150 -> 4
                        degrees < 195 -> 5
                        degrees < 265 -> 6
                        else -> 7
                    }
                    buckets[bucket]++
                }
            }
            return WallLook(
                light / pixels.size,
                (detail / (SIDE * (SIDE - 1) * 2f) * 2f).roundToInt().coerceAtMost(100),
                buckets.map { (it * 100f / pixels.size).roundToInt() },
                layout.map { it / 64 },
            )
        }
    }
}

internal data class WallBrowsePhoto(
    val id: String,
    val name: String,
    val favorite: Boolean,
    val look: WallLook? = null,
    val tags: List<String> = emptyList(),
) {
    internal val nameWords by lazy { WallpaperBrowse.words(name) }
    internal val tagWords by lazy { tags.flatMap(WallpaperBrowse::words).toSet() }
}

internal object WallpaperBrowse {
    const val QUERY_LIMIT = 100
    private val separators = Regex("[^\\p{L}\\p{N}]+")
    private val combining = Regex("\\p{M}+")
    private val toneNames = mapOf(
        "dark" to WallCollection.Dark, "bright" to WallCollection.Bright,
        "quiet" to WallCollection.Quiet, "calm" to WallCollection.Quiet, "minimal" to WallCollection.Quiet,
        "vivid" to WallCollection.Vivid, "colorful" to WallCollection.Vivid, "colourful" to WallCollection.Vivid,
        "warm" to WallCollection.Warm, "cool" to WallCollection.Cool,
    )
    private val negative = setOf("no", "not", "without", "except")
    private val filler = setOf("a", "an", "the", "with", "in", "and", "show", "me", "wallpaper", "wallpapers", "photo", "photos")
    internal fun words(s: String): List<String> = separators
        .split(Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFKD).replace(combining, ""))
        .filter(String::isNotEmpty)

    /** Only switch when both cached looks support a clear improvement; unknowns never get penalized. */
    fun differentPick(preferred: String, current: WallLook?, looks: List<Pair<String, WallLook>>): String {
        if (current == null) return preferred
        val repeat = looks.firstOrNull { it.first == preferred }?.second ?: return preferred
        val repeatDistance = current.distance(repeat)
        if (repeatDistance > .12f) return preferred
        return looks.firstOrNull { (id, look) ->
            id != preferred && current.distance(look) >= repeatDistance + .17f
        }?.first ?: preferred
    }

    fun ids(photos: List<WallBrowsePhoto>, collection: WallCollection, query: String, anchorId: String?): List<String> {
        val tokens = words(query.take(QUERY_LIMIT)).filterNot { it in filler }.distinct()
        // This is deterministic browse, not a parser for negative or open-ended descriptions.
        if (tokens.any { it in negative }) return emptyList()
        val anchor = if (collection == WallCollection.Similar) {
            photos.firstOrNull { it.id == anchorId }?.look ?: return emptyList()
        } else null
        return photos.asSequence().filter { photo ->
            when (collection) {
                WallCollection.All -> true
                WallCollection.Favorites -> photo.favorite
                WallCollection.Similar -> photo.id != anchorId && photo.look != null
                else -> photo.look?.belongsTo(collection) == true
            }
        }.mapNotNull { photo ->
            if (tokens.isEmpty()) return@mapNotNull photo to 0
            val name = photo.nameWords
            val tags = photo.tagWords
            var score = 0
            for (token in tokens) {
                score += when {
                    token in name -> 4
                    token in tags -> 3
                    toneNames[token]?.let { photo.look?.belongsTo(it) } == true -> 2
                    token.length >= 3 && name.any { it.startsWith(token) } -> 1
                    else -> return@mapNotNull null
                }
            }
            photo to score
        }.let { matches ->
            if (anchor != null) matches.map { (photo, score) -> Triple(photo, score, anchor.distance(checkNotNull(photo.look))) }
                .filter { it.third <= .42f }
                .sortedWith(compareBy<Triple<WallBrowsePhoto, Int, Float>> { it.third }.thenByDescending { it.second })
                .map { it.first.id }
            else matches.sortedByDescending { it.second }.map { it.first.id }
        }.toList()
    }
}
