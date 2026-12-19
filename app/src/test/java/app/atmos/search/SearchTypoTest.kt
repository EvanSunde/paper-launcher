package app.atmos.search

import org.junit.Assert.*
import org.junit.Test

class SearchTypoTest {
    @Test fun supportsSingleEditAndAdjacentSwap() {
        for ((a,b) in listOf("yuotube" to "youtube", "youtbe" to "youtube",
            "youutube" to "youtube", "youmube" to "youtube", "abcd" to "abcdx")) {
            assertTrue("$a vs $b", withinOneSearchEdit(a,b,b.length))
        }
        assertFalse(withinOneSearchEdit("youtba", "youtube", 7))
        assertFalse(withinOneSearchEdit("q".repeat(80_000), "youtube", 7))
    }
}
