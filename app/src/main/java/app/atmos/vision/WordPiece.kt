package app.atmos.vision

import java.text.Normalizer

/**
 * The uncased BERT tokenizer the sentence model was trained with: clean, lowercase, strip accents, split
 * on whitespace and punctuation (CJK characters on their own), then greedy longest-match WordPiece.
 */
class WordPiece(vocab: List<String>) {
    private val ids = HashMap<String, Int>(vocab.size * 2).apply { vocab.forEachIndexed { i, t -> put(t, i) } }
    private val unk = ids["[UNK]"] ?: 100
    val cls = ids["[CLS]"] ?: 101
    val sep = ids["[SEP]"] ?: 102

    /** Token ids with [CLS] and [SEP], at most [maxLen] long. */
    fun encode(text: String, maxLen: Int = 64): IntArray {
        val out = ArrayList<Int>(maxLen)
        out += cls
        for (word in basic(text)) {
            val pieces = piece(word)
            if (out.size + pieces.size > maxLen - 1) break
            out += pieces
        }
        out += sep
        return out.toIntArray()
    }

    internal fun basic(text: String): List<String> {
        val sb = StringBuilder()
        for (ch in text) {
            val c = ch.code
            when {
                c == 0 || c == 0xFFFD || (Character.isISOControl(ch) && ch !in "\t\n\r") -> {}
                ch.isWhitespace() -> sb.append(' ')
                isCjk(c) -> sb.append(' ').append(ch).append(' ')
                else -> sb.append(ch)
            }
        }
        val lowered = Normalizer.normalize(sb.toString().lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        val words = ArrayList<String>()
        for (w in lowered.split(' ')) {
            if (w.isEmpty()) continue
            val cur = StringBuilder()
            for (ch in w) {
                if (isPunct(ch)) {
                    if (cur.isNotEmpty()) { words += cur.toString(); cur.clear() }
                    words += ch.toString()
                } else cur.append(ch)
            }
            if (cur.isNotEmpty()) words += cur.toString()
        }
        return words
    }

    internal fun piece(word: String): List<Int> {
        if (word.length > 100) return listOf(unk)
        val out = ArrayList<Int>()
        var start = 0
        while (start < word.length) {
            var end = word.length
            var found = -1
            while (start < end) {
                val sub = (if (start > 0) "##" else "") + word.substring(start, end)
                val id = ids[sub]
                if (id != null) { found = id; break }
                end--
            }
            if (found < 0) return listOf(unk)
            out += found
            start = end
        }
        return out
    }

    private fun isPunct(ch: Char): Boolean {
        val c = ch.code
        if (c in 33..47 || c in 58..64 || c in 91..96 || c in 123..126) return true
        return when (Character.getType(ch).toByte()) {
            Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION, Character.END_PUNCTUATION,
            Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION, Character.OTHER_PUNCTUATION -> true
            else -> false
        }
    }

    private fun isCjk(c: Int) = c in 0x4E00..0x9FFF || c in 0x3400..0x4DBF || c in 0x20000..0x2A6DF || c in 0x2A700..0x2B73F ||
        c in 0x2B740..0x2B81F || c in 0x2B820..0x2CEAF || c in 0xF900..0xFAFF || c in 0x2F800..0x2FA1F
}
