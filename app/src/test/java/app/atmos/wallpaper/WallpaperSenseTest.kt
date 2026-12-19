package app.atmos.wallpaper

import androidx.test.core.app.ApplicationProvider
import app.atmos.AtmosApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.DataInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WallpaperSenseTest {
    private val app = ApplicationProvider.getApplicationContext<AtmosApp>()

    private fun concept(id: String): FloatArray = DataInputStream(app.assets.open("scene_concepts.bin").buffered()).use { inp ->
        val n = inp.readInt(); val dim = inp.readInt()
        var found: FloatArray? = null
        repeat(n) {
            val name = ByteArray(inp.readUnsignedShort()).also { inp.readFully(it) }.toString(Charsets.UTF_8)
            val v = FloatArray(dim) { inp.readFloat() }
            if (name == id) found = v
        }
        found!!
    }

    @Test fun assetCoversEveryConcept() {
        val ids = DataInputStream(app.assets.open("scene_concepts.bin").buffered()).use { inp ->
            val n = inp.readInt(); val dim = inp.readInt()
            List(n) { ByteArray(inp.readUnsignedShort()).also { inp.readFully(it) }.toString(Charsets.UTF_8).also { inp.skipBytes(dim * 4) } }
        }
        assertEquals(SceneConcepts.ALL, ids)
    }

    @Test fun scoresCompeteWithinGroups() {
        val scores = app.sense.score(concept(SceneConcepts.MOUNTAIN))
        assertEquals(1f, scores.getValue(SceneConcepts.MOUNTAIN), 1e-4f)
        // Every group has its own leader at 1.
        SceneConcepts.GROUPS.forEach { g -> assertTrue(g.any { (scores[it] ?: 0f) > 0.999f }) }
    }
}
