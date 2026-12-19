package app.atmos

import app.atmos.data.ActionPredictor
import app.atmos.data.afterShortcutLaunch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ActionPredictorTest {
    /** December 2026: the 14th-18th are Monday-Friday, the 19th and 20th the weekend. */
    private fun at(day: Int, h: Int, m: Int = 0) = Calendar.getInstance().apply { clear(); set(2026, Calendar.DECEMBER, day, h, m) }.timeInMillis
    private val weekday = setOf("weekday")

    @Test fun repeatActionHandoffWorksOutsideTheUsualTimeWithoutFiller() {
        val model = app.atmos.data.ActionPredictor()
        val morning = java.util.Calendar.getInstance().apply {
            set(2026, 11, 14, 8, 0, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val later = morning + 6 * 3_600_000L
        repeat(4) { model.record("files", "upload", "Upload", emptySet(), morning + it * 6000, priorApp = "camera") }
        assertEquals(emptyList<String>(), model.predict(emptySet(), later, priorApp = "browser").map { it.shortcutId })
        assertEquals(listOf("upload"), model.predict(emptySet(), later, priorApp = "camera").map { it.shortcutId })
        model.block("files|upload")
        assertEquals(emptyList<String>(), model.predict(emptySet(), later, priorApp = "camera").map { it.shortcutId })
    }

    @Test fun excludedOwnersCannotFillPredictionSlots() {
        val p = ActionPredictor()
        (14..18).forEach { d ->
            p.record("a-hidden", "habit", "Hidden", weekday, at(d, 8, 10))
            p.record("b-visible", "habit", "Visible", weekday, at(d, 8, 10))
        }
        assertEquals(listOf("a-hidden"), p.predict(weekday, at(21, 8, 20), max = 1).map { it.appKey })
        assertEquals(listOf("b-visible"), p.predict(weekday, at(21, 8, 20), max = 1, excludedApps = setOf("a-hidden")).map { it.appKey })
    }

    @Test fun failedShortcutAttemptsDoNotBuildAHistory() {
        val p = ActionPredictor()
        var confirms = 0
        (14..18).forEach { d ->
            afterShortcutLaunch({ false }) { confirms++; p.record("transit", "ticket", "Day ticket", weekday, at(d, 8, 10)) }
        }
        assertEquals(0, confirms)
        assertTrue(p.predict(weekday, at(21, 8, 20)).isEmpty())
        (14..18).forEach { d ->
            afterShortcutLaunch({ true }) { confirms++; p.record("transit", "ticket", "Day ticket", weekday, at(d, 8, 10)) }
        }
        assertEquals(5, confirms)
        assertEquals(listOf("ticket"), p.predict(weekday, at(21, 8, 20)).map { it.shortcutId })
    }

    @Test fun coldStartSuggestsNothing() {
        val p = ActionPredictor()
        assertTrue(p.predict(weekday, at(16, 8)).isEmpty())
        p.record("bank", "scan", "Scan QR", weekday, at(14, 8, 5))
        assertTrue("One launch is not a habit", p.predict(weekday, at(16, 8, 10)).isEmpty())
    }

    @Test fun aMorningHabitIsSuggestedAroundThatTimeOnly() {
        val p = ActionPredictor()
        (14..18).forEach { d -> p.record("transit", "ticket", "Day ticket", weekday, at(d, 8, 10 + d % 3)) }
        val now = p.predict(weekday, at(21, 8, 20))
        assertEquals(listOf("Day ticket"), now.map { it.label })
        assertEquals("Usually around now", now.first().reason)
        assertTrue(now.first().confidence >= ActionPredictor.THRESHOLD)
        assertTrue("Not in the afternoon", p.predict(weekday, at(21, 15)).isEmpty())
        assertTrue("A weekday habit fades at the weekend", p.predict(setOf("weekend"), at(19, 8, 20)).isEmpty())
    }

    @Test fun aHeadphoneHabitFollowsTheHeadphones() {
        val p = ActionPredictor()
        listOf(7, 12, 17, 21).forEachIndexed { i, h -> p.record("music", "liked", "Liked songs", setOf("weekday", "headphones"), at(14 + i, h)) }
        val with = p.predict(setOf("weekday", "headphones"), at(18, 10))
        assertEquals("Liked songs", with.single().label)
        assertEquals("With headphones", with.single().reason)
        assertTrue(p.predict(weekday, at(18, 10)).isEmpty())
    }

    @Test fun topTwoMostConfidentFirstAndBlockedNeverReturn() {
        val p = ActionPredictor()
        (14..18).forEach { d ->
            p.record("mail", "compose", "New email", weekday, at(d, 9))
            p.record("chat", "team", "Team chat", weekday, at(d, 9, 10))
            if (d % 2 == 0) p.record("notes", "new", "New note", weekday, at(d, 9, 5))
        }
        val top = p.predict(weekday, at(21, 9, 5))
        assertEquals(2, top.size)
        assertTrue(top[0].confidence >= top[1].confidence)
        assertTrue("New note" !in top.map { it.label })
        p.block(top[0].id)
        assertTrue(top[0].id !in p.predict(weekday, at(21, 9, 5)).map { it.id })
    }

    @Test fun learningPersistsAndResets() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("actions-test", 0)
        prefs.edit().clear().commit()
        val p = ActionPredictor(prefs)
        (14..17).forEach { d -> p.record("cam", "scan", "Scan document", weekday, at(d, 18)) }
        assertEquals("Scan document", ActionPredictor(prefs).predict(weekday, at(18, 18)).single().label)
        ActionPredictor(prefs).reset()
        assertTrue(ActionPredictor(prefs).predict(weekday, at(18, 18)).isEmpty())
    }

    @Test fun oldHabitsFade() {
        val p = ActionPredictor()
        (1..4).forEach { d -> p.record("bank", "pay", "Pay bills", weekday, at(d, 20)) }
        // Months later the counts have decayed below the evidence floor.
        p.record("other", "x", "Other", weekday, Calendar.getInstance().apply { clear(); set(2027, Calendar.MARCH, 15, 12, 0) }.timeInMillis)
        assertTrue(p.predict(weekday, Calendar.getInstance().apply { clear(); set(2027, Calendar.MARCH, 16, 20, 0) }.timeInMillis).isEmpty())
    }
}
