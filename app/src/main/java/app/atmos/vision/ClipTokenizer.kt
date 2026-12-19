package app.atmos.vision

import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

/**
 * CLIP's byte-level BPE tokenizer, read from the model's own tokenizer.json: NFC, whitespace folded,
 * lowercase; split into words, letters runs, single digits and symbol runs; bytes mapped to printable
 * characters; then merges by rank with "</w>" ending each word. Wrapped in start/end of text, padded to 77.
 */
class ClipTokenizer(json: String) {
    private val vocab = HashMap<String, Int>(50_000)
    private val ranks = HashMap<String, Int>(50_000)
    private val cache = HashMap<String, List<Int>>()

    init {
        val model = JSONObject(json).getJSONObject("model")
        val v = model.getJSONObject("vocab")
        v.keys().forEach { k -> vocab[k] = v.getInt(k) }
        val merges = model.getJSONArray("merges")
        for (i in 0 until merges.length()) {
            val m = merges.get(i)
            val key = if (m is String) m else (m as org.json.JSONArray).let { "${it.getString(0)} ${it.getString(1)}" }
            ranks[key] = i
        }
    }

    fun encode(text: String): LongArray {
        val ids = ArrayList<Int>(CONTEXT)
        ids += START
        val norm = Normalizer.normalize(text, Normalizer.Form.NFC).replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
        for (m in SPLIT.findAll(norm)) {
            for (piece in BYTE_SPLIT.findAll(m.value)) {
                val mapped = buildString { piece.value.toByteArray(Charsets.UTF_8).forEach { append(BYTES[it.toInt() and 0xFF]) } }
                ids += bpe(mapped)
                if (ids.size >= CONTEXT - 1) break
            }
        }
        val out = LongArray(CONTEXT)
        val n = minOf(ids.size, CONTEXT - 1)
        for (i in 0 until n) out[i] = ids[i].toLong()
        out[n] = END.toLong()
        return out
    }

    /** The ids without padding, for tests. */
    fun ids(text: String): List<Int> = encode(text).toList().map { it.toInt() }.let { l -> l.subList(0, l.indexOf(END) + 1) }

    private fun bpe(word: String): List<Int> = cache.getOrPut(word) {
        if (word.isEmpty()) return@getOrPut emptyList()
        val parts = ArrayList<String>(word.length)
        var i = 0
        while (i < word.length) {
            val cp = word.codePointAt(i); val n = Character.charCount(cp)
            parts += word.substring(i, i + n); i += n
        }
        parts[parts.size - 1] = parts.last() + "</w>"
        while (parts.size > 1) {
            var best = -1; var bestRank = Int.MAX_VALUE
            for (k in 0 until parts.size - 1) {
                val r = ranks["${parts[k]} ${parts[k + 1]}"] ?: continue
                if (r < bestRank) { bestRank = r; best = k }
            }
            if (best < 0) break
            val a = parts[best]; val b = parts[best + 1]
            // Merge every occurrence of this pair, left to right.
            val merged = ArrayList<String>(parts.size)
            var k = 0
            while (k < parts.size) {
                if (k < parts.size - 1 && parts[k] == a && parts[k + 1] == b) { merged += a + b; k += 2 } else { merged += parts[k]; k++ }
            }
            parts.clear(); parts.addAll(merged)
        }
        parts.map { vocab[it] ?: vocab["<|endoftext|>"] ?: END }
    }

    companion object {
        const val CONTEXT = 77
        const val START = 49406
        const val END = 49407
        private val SPLIT = Regex("'s|'t|'re|'ve|'m|'ll|'d|[\\p{L}]+|[\\p{N}]|[^\\s\\p{L}\\p{N}]+")
        private val BYTE_SPLIT = Regex("'s|'t|'re|'ve|'m|'ll|'d| ?\\p{L}+| ?\\p{N}+| ?[^\\s\\p{L}\\p{N}]+|\\s+(?!\\S)|\\s+")

        /** GPT-2's reversible byte → printable character table. */
        private val BYTES: Array<String> = run {
            val bs = ArrayList<Int>()
            bs += ('!'.code..'~'.code); bs += ('¡'.code..'¬'.code); bs += ('®'.code..'ÿ'.code)
            val cs = ArrayList(bs)
            var n = 0
            for (b in 0..255) if (b !in bs) { bs += b; cs += 256 + n; n++ }
            val table = arrayOfNulls<String>(256)
            for (i in bs.indices) table[bs[i]] = String(Character.toChars(cs[i]))
            Array(256) { table[it]!! }
        }
    }
}
