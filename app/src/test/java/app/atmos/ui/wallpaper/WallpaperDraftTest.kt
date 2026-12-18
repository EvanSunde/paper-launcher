package app.atmos.ui.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WallpaperDraftTest {
    private val photos = listOf("day", "night")

    @Test fun newSelectionIsPreviewedWithoutReplacingTheCurrentPhoto() {
        assertEquals(WallpaperDraft("night", "night"), wallpaperDraft("night", "day", photos))
        assertEquals(WallpaperDraft("day", null), wallpaperDraft(null, "day", photos))
    }

    @Test fun deletedOrFilteredSelectionCannotBeApplied() {
        assertEquals(WallpaperDraft("day", null), wallpaperDraft("missing", "day", photos))
        assertNull(wallpaperDraft("missing", null, emptyList()).applyId)
    }

    @Test fun firstPhotoCanBeAppliedWhenNoneIsCurrent() {
        assertEquals(WallpaperDraft("day", "day"), wallpaperDraft(null, null, photos))
    }

    @Test fun anAppliedSelectionNoLongerHasAnApplyAction() {
        assertEquals(WallpaperDraft("night", null), wallpaperDraft("night", "night", photos))
    }
}
