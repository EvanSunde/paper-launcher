package app.atmos.data

import org.junit.Assert.*
import org.junit.Test

class PaperSettingsCatalogTest {
    @Test fun naturalQueryPrefersExactDestination() {
        assertEquals("icon-pack", PaperSettingsCatalog.search("How do I change my icon pack?").first().id)
        assertEquals("depth-focus-in-the-drawer", PaperSettingsCatalog.search("drawer focus").first().id)
        assertEquals("apps-hidden-during-focus", PaperSettingsCatalog.search("focus mode").first().id)
        assertEquals("home-gestures", PaperSettingsCatalog.search("home gestures").first().id)
    }

    @Test fun aliasesAndPrefixesWorkWithoutUnrelatedSubstringMatches() {
        assertEquals("spatial-wallpaper-depth", PaperSettingsCatalog.search("depth anything").first().id)
        assertTrue(PaperSettingsCatalog.search("gestur").any { it.id == "home-gestures" })
        assertTrue(PaperSettingsCatalog.search("locksmith").isEmpty())
        assertTrue(PaperSettingsCatalog.search("please open the").isEmpty())
    }

    @Test fun allowlistHasUniqueIdsAndNeverInfersExternalTargets() {
        val all = PaperSettingsCatalog.entries
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertNull(PaperSettingsCatalog.find("android.settings.WIFI_SETTINGS"))
        assertTrue(PaperSettingsCatalog.search("clock", 2).size <= 2)
    }
}
