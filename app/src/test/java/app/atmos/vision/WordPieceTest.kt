package app.atmos.vision

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class WordPieceTest {
    // A tiny vocabulary laid out like the real one: [PAD]=0, [UNK]=100, [CLS]=101, [SEP]=102.
    private val vocab = MutableList(110) { "[unused$it]" }.apply {
        this[0] = "[PAD]"; this[100] = "[UNK]"; this[101] = "[CLS]"; this[102] = "[SEP]"
        addAll(listOf("hello", "world", ",", "!", "edit", "##ing", "photo", "##s", "naive"))
    }
    private val wp = WordPiece(vocab)
    private fun id(t: String) = vocab.indexOf(t)

    @Test fun basicSplitsLowercasesAndStripsAccents() {
        assertEquals(listOf("hello", ",", "world", "!", "naive"), wp.basic("Hello, World! Naïve"))
    }

    @Test fun piecesAndSpecialTokens() {
        assertArrayEquals(intArrayOf(101, id("edit"), id("##ing"), id("photo"), id("##s"), 102), wp.encode("Editing photos"))
        assertArrayEquals(intArrayOf(101, 100, 102), wp.encode("xyz"))
    }

    @Test fun respectsMaxLength() {
        assertEquals(6, wp.encode("hello world hello world hello world", maxLen = 6).size)
    }
}
