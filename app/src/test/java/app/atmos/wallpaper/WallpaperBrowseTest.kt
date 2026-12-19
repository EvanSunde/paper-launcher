package app.atmos.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperBrowseTest {
    private fun solid(color: Long) = WallLook.fromPixels(IntArray(WallLook.SIDE * WallLook.SIDE) { color.toInt() })

    @Test fun basicCollectionsAreMeasuredNotInferredFromNames() {
        val navy = solid(0xff08245a)
        val sun = solid(0xffebba36)
        val paper = solid(0xffeeeeee)
        assertTrue(navy.belongsTo(WallCollection.Dark))
        assertTrue(navy.belongsTo(WallCollection.Cool))
        assertTrue(sun.belongsTo(WallCollection.Warm))
        assertTrue(sun.belongsTo(WallCollection.Vivid))
        assertTrue(paper.belongsTo(WallCollection.Quiet))
        assertTrue(paper.belongsTo(WallCollection.Bright))
        assertFalse(paper.belongsTo(WallCollection.Vivid))
        assertFalse(sun.belongsTo(WallCollection.Dark))
    }

    @Test fun descriptorsRoundTripAndCorruptCacheFailsClosed() {
        val look = solid(0xffe81054)
        assertEquals(look, WallLook.decode(look.encode()))
        assertNull(WallLook.decode("57,20"))
        assertNull(WallLook.decode(look.encode().replaceFirst(",100,", ",900,")))
        assertNull(WallLook.decode(" ".repeat(129)))
    }

    @Test fun similarityRespectsTheAnchorAndIgnoresUnknownsAndUnrelatedPhotos() {
        val photos = listOf(
            WallBrowsePhoto("anchor", "Full", false, solid(0xff08245a)),
            WallBrowsePhoto("same", "Another", false, solid(0xff08245a)),
            WallBrowsePhoto("close", "Close", false, solid(0xff0e285e)),
            WallBrowsePhoto("other", "Other", true, solid(0xffebba36)),
            WallBrowsePhoto("unknown", "Unknown", false),
        )
        assertEquals(listOf("same", "close"), WallpaperBrowse.ids(photos, WallCollection.Similar, "", "anchor"))
        assertEquals(emptyList<String>(), WallpaperBrowse.ids(photos, WallCollection.Similar, "", "unknown"))
        assertEquals(listOf("other"), WallpaperBrowse.ids(photos, WallCollection.Favorites, "", null))
    }

    @Test fun shuffleOnlyMovesAConfirmedNearRepeatWhenADifferentCandidateIsKnown() {
        val navy = solid(0xff08245a)
        val close = solid(0xff0e285e)
        val gold = solid(0xffebba36)
        val rank = listOf("close" to close, "gold" to gold)
        assertEquals("gold", WallpaperBrowse.differentPick("close", navy, rank))
        assertEquals("close", WallpaperBrowse.differentPick("close", navy, rank.take(1)))
        assertEquals("missing", WallpaperBrowse.differentPick("missing", navy, rank))
        assertEquals("gold", WallpaperBrowse.differentPick("gold", navy, rank))
        assertEquals("close", WallpaperBrowse.differentPick("close", null, rank))
    }

    @Test fun namesTagsAndAppearanceCanBeCombinedEvenWithSomeUnindexedPhotos() {
        val photos = listOf(
            WallBrowsePhoto("photo", "Népal sky", true, solid(0xff08245a), listOf("Mountain")),
            WallBrowsePhoto("bright", "Nepal trail", false, solid(0xffeeeeee), listOf("Mountain")),
            WallBrowsePhoto("name", "Dark Mountain", false),
        )
        assertEquals(listOf("photo"), WallpaperBrowse.ids(photos, WallCollection.All, "a dark mountain in Nepal", null))
        assertEquals(listOf("photo", "bright"), WallpaperBrowse.ids(photos, WallCollection.All, "Nepal", null))
        assertEquals(listOf("name", "photo", "bright"), WallpaperBrowse.ids(photos, WallCollection.All, "mountain", null))
        assertEquals(emptyList<String>(), WallpaperBrowse.ids(photos, WallCollection.All, "without mountain", null))
        assertEquals(listOf("photo"), WallpaperBrowse.ids(photos, WallCollection.Dark, "", null))
    }
}
