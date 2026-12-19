package app.atmos.vision

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Checks the tokenizer against ids produced by the reference implementation for the shipped
 * tokenizer.json. The 2 MB file is not in the repository: point PAPER_CLIP_TOKENIZER at a copy to run it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClipTokenizerTest {
    @Test fun matchesReference() {
        val path = System.getenv("PAPER_CLIP_TOKENIZER")
        assumeTrue(path != null && File(path).exists())
        val t = ClipTokenizer(File(path!!).readText())
        val expected = mapOf(
            "a photo of a mountain" to listOf(49406, 320, 1125, 539, 320, 3965, 49407),
            "Neon-lit cyberpunk city at night!" to listOf(49406, 13919, 268, 4350, 36896, 1305, 536, 930, 256, 49407),
            "dog's 3 balls" to listOf(49406, 1929, 568, 274, 6927, 49407),
            "café  golden_hour" to listOf(49406, 15304, 3878, 318, 2232, 49407),
            "  ÉTÉ 2024 \uD83D\uDE00" to listOf(49406, 3459, 39694, 273, 271, 273, 275, 7334, 49407),
            "snowy peaks at dawn" to listOf(49406, 14191, 14067, 536, 7689, 49407),
        )
        expected.forEach { (text, ids) -> assertEquals(text, ids, t.ids(text)) }
        assertEquals(ClipTokenizer.CONTEXT, t.encode("x").size)
    }
}
