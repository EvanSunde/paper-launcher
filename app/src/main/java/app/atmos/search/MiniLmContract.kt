package app.atmos.search

import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import kotlin.math.sqrt

/** No network or native runtime at initialization. Callers must explicitly opt into any download. */
internal object MiniLmContract {
    const val revision = "5641a7880f40ebf4035d05e60c5f9b7a9c272c84"
    const val source = "https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2"
    const val license = "Apache-2.0"
    const val dimensions = 384
    const val maxLength = 256
    val model = Artifact("onnx/model_qint8_arm64.onnx", 23_026_053L,
        "4278337fd0ff3c68bfb6291042cad8ab363e1d9fbc43dcb499fe91c871902474")
    val vocabulary = Artifact("vocab.txt", 231_508L,
        "07eced375cec144d27c900241f3e339478dec958f92fddbc551f295c992038a3")

    data class Artifact(val path: String, val bytes: Long, val sha256: String) {
        val url: String get() = "$source/resolve/$revision/$path"

        /**
         * Copy to caller-owned private staging only. Do not publish until both assets verify;
         * discard staging on exception, false, or cancellation. Never trusts Content-Length.
         */
        fun verifyTo(input: InputStream, stage: OutputStream? = null, checkCancelled: () -> Unit = {}): Boolean {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(32 * 1024)
            var remaining = bytes
            while (remaining > 0L) {
                checkCancelled()
                val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (n <= 0) return false
                digest.update(buffer, 0, n)
                stage?.write(buffer, 0, n)
                remaining -= n
            }
            checkCancelled()
            return input.read() == -1 && digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) } == sha256
        }
    }
}

internal class MiniLmTokenizer(vocabulary: List<String>) {
    private val ids = vocabulary.withIndex().associate { (id, token) -> token to id.toLong() }
    private val specials = setOf("[UNK]", "[CLS]", "[SEP]", "[PAD]", "[MASK]")
    private val cls = ids.getValue("[CLS]")
    private val sep = ids.getValue("[SEP]")
    private val pad = ids.getValue("[PAD]")
    private val unk = ids.getValue("[UNK]")
    private val specialPattern = Regex("\\[(?:UNK|CLS|SEP|PAD|MASK)]")

    data class Encoded(val inputIds: LongArray, val attentionMask: LongArray, val tokenTypeIds: LongArray)

    fun encode(text: String, length: Int = MiniLmContract.maxLength, padToLength: Boolean = false): Encoded {
        require(length in 2..MiniLmContract.maxLength)
        val pieces = ArrayList<Long>(length)
        pieces += cls
        val tokens = sequence {
            var offset = 0
            for (match in specialPattern.findAll(text)) {
                yieldAll(basic(text.substring(offset, match.range.first)))
                yield(match.value)
                offset = match.range.last + 1
            }
            yieldAll(basic(text.substring(offset)))
        }
        loop@ for (token in tokens) {
            for (id in wordPieces(token)) {
                if (pieces.size == length - 1) break@loop
                pieces += id
            }
        }
        pieces += sep
        val size = if (padToLength) length else pieces.size
        return Encoded(LongArray(size) { pieces.getOrElse(it) { pad } },
            LongArray(size) { if (it < pieces.size) 1L else 0L }, LongArray(size))
    }

    private fun basic(text: String): Sequence<String> = sequence {
        val cleaned = StringBuilder()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            when {
                cp == 0 || cp == 0xfffd -> Unit
                cp in 9..10 || cp == 13 || Character.getType(cp) == Character.SPACE_SEPARATOR.toInt() -> cleaned.append(' ')
                Character.getType(cp) in controlTypes -> Unit
                cjk(cp) -> cleaned.append(' ').appendCodePoint(cp).append(' ')
                else -> cleaned.appendCodePoint(cp)
            }
        }
        val normalized = Normalizer.normalize(cleaned.toString().lowercase(Locale.ROOT), Normalizer.Form.NFD)
        val token = StringBuilder()
        i = 0
        while (i < normalized.length) {
            val cp = normalized.codePointAt(i)
            i += Character.charCount(cp)
            if (Character.getType(cp) == Character.NON_SPACING_MARK.toInt()) continue
            val punct = cp in 33..47 || cp in 58..64 || cp in 91..96 || cp in 123..126 ||
                Character.getType(cp) in punctuationTypes
            if (cp == 32 || punct) {
                if (token.isNotEmpty()) { yield(token.toString()); token.setLength(0) }
                if (punct) yield(String(Character.toChars(cp)))
            } else token.appendCodePoint(cp)
        }
        if (token.isNotEmpty()) yield(token.toString())
    }

    private fun wordPieces(token: String): List<Long> {
        if (token in specials) return listOf(ids[token] ?: unk)
        val count = token.codePointCount(0, token.length)
        if (count > 100) return listOf(unk)
        val offsets = IntArray(count + 1)
        for (i in 0 until count) offsets[i + 1] = token.offsetByCodePoints(offsets[i], 1)
        var start = 0
        val result = ArrayList<Long>()
        while (start < count) {
            var end = count
            var id: Long? = null
            while (end > start) {
                id = ids[(if (start > 0) "##" else "") + token.substring(offsets[start], offsets[end])]
                if (id != null) break
                end--
            }
            if (id == null) return listOf(unk)
            result += id
            start = end
        }
        return result
    }

    private fun cjk(cp: Int): Boolean = cp in 0x4e00..0x9fff || cp in 0x3400..0x4dbf ||
        cp in 0x20000..0x2a6df || cp in 0x2a700..0x2b73f || cp in 0x2b740..0x2b81f ||
        cp in 0x2b820..0x2ceaf || cp in 0xf900..0xfaff || cp in 0x2f800..0x2fa1f

    private companion object {
        val controlTypes = setOf(Character.CONTROL.toInt(), Character.FORMAT.toInt(),
            Character.SURROGATE.toInt(), Character.PRIVATE_USE.toInt(), Character.UNASSIGNED.toInt())
        val punctuationTypes = setOf(Character.CONNECTOR_PUNCTUATION.toInt(), Character.DASH_PUNCTUATION.toInt(),
            Character.START_PUNCTUATION.toInt(), Character.END_PUNCTUATION.toInt(), Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
            Character.FINAL_QUOTE_PUNCTUATION.toInt(), Character.OTHER_PUNCTUATION.toInt())
    }
}

/** Sentence-Transformers attention-masked mean, then L2 normalization. Non-finite outputs are invalid. */
internal fun miniLmPool(hidden: Array<FloatArray>, mask: LongArray, width: Int = MiniLmContract.dimensions): FloatArray? {
    if (width < 1 || hidden.size != mask.size || mask.any { it != 0L && it != 1L }) return null
    val sum = DoubleArray(width)
    var count = 0
    for (row in hidden.indices) {
        if (hidden[row].size != width) return null
        if (mask[row] == 0L) continue
        count++
        for (i in 0 until width) {
            val value = hidden[row][i]
            if (!value.isFinite()) return null
            sum[i] += value.toDouble()
        }
    }
    if (count == 0) return FloatArray(width)
    val mean = DoubleArray(width) { sum[it] / count }
    val norm = sqrt(mean.sumOf { it * it }).coerceAtLeast(1e-12)
    return FloatArray(width) { (mean[it] / norm).toFloat() }
}
