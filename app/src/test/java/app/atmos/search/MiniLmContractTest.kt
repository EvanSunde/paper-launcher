package app.atmos.search

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class MiniLmContractTest {
    // Sparse copy of public vocabulary indices exercised by these fixtures.
    private val tokenizer = MiniLmTokenizer(MutableList(15537) { "<not used:$it>" }.apply {
        mapOf(0 to "[PAD]", 100 to "[UNK]", 101 to "[CLS]", 102 to "[SEP]", 103 to "[MASK]",
            999 to "!", 1010 to ",", 1011 to "-", 1012 to ".", 2189 to "music",
            2330 to "open", 2377 to "play", 3531 to "please", 7668 to "cafe",
            10882 to "fi", 15536 to "wi").forEach { (id, token) -> this[id] = token }
    })

    @Test fun uncasedWordPieceAndPunctuation() {
        assertArrayEquals(longArrayOf(101, 2330, 15536, 1011, 10882, 1010, 3531, 999, 102),
            tokenizer.encode("Open Wi-Fi, please!").inputIds)
        assertArrayEquals(longArrayOf(101, 7668, 1012, 102), tokenizer.encode("CAFÉ.").inputIds)
        assertArrayEquals(longArrayOf(101, 2377, 2189, 100, 102), tokenizer.encode("play music 🎵").inputIds)
    }

    @Test fun paddingTruncationAndSpecialTokens() {
        val padded = tokenizer.encode("[MASK] Café", 6, padToLength = true)
        assertArrayEquals(longArrayOf(101, 103, 7668, 102, 0, 0), padded.inputIds)
        assertArrayEquals(longArrayOf(1, 1, 1, 1, 0, 0), padded.attentionMask)
        assertArrayEquals(LongArray(6), padded.tokenTypeIds)
        assertArrayEquals(longArrayOf(101, 2330, 102), tokenizer.encode("open Wi-Fi", 3).inputIds)
    }

    @Test fun meanPoolingMasksPaddingAndNormalizes() {
        val hidden = arrayOf(floatArrayOf(3f, 0f), floatArrayOf(0f, 4f), floatArrayOf(999f, 999f))
        assertArrayEquals(floatArrayOf(0.6f, 0.8f), miniLmPool(hidden, longArrayOf(1, 1, 0), 2), 1e-6f)
        assertArrayEquals(FloatArray(2), miniLmPool(hidden, longArrayOf(0, 0, 0), 2), 0f)
        assertNull(miniLmPool(hidden, longArrayOf(1), 2))
    }

    @Test fun verifierRejectsWrongSizeOrHashAndBoundsStaging() {
        val pin = MiniLmContract.Artifact("test", 3, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        assertTrue(pin.verifyTo("abc".byteInputStream()))
        assertFalse(pin.verifyTo("aaa".byteInputStream()))
        assertFalse(pin.verifyTo("ab".byteInputStream()))
        val out = ByteArrayOutputStream()
        assertFalse(pin.verifyTo("abcd".byteInputStream(), out))
        assertArrayEquals("abc".toByteArray(), out.toByteArray())
    }
}
