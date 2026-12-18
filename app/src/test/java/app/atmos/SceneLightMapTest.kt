package app.atmos

import androidx.compose.ui.graphics.Color
import app.atmos.core.color.Contrast
import app.atmos.core.color.SceneLightMap
import app.atmos.core.color.sceneGlassTint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneLightMapTest {
    private val map = SceneLightMap.fromGrid(2, 2,
        intArrayOf(0xFF10264B.toInt(), 0xFFE46921.toInt(), 0xFF10264B.toInt(), 0xFFE46921.toInt()),
        floatArrayOf(0.09f, 0.69f, 0.09f, 0.69f), 0f)

    @Test fun regionsBorrowDifferentLightAndTextureWithoutDiscreteCategories() {
        val left = map.sample(0f, 0.5f)
        val right = map.sample(1f, 0.5f)
        val middle = map.sample(0.5f, 0.5f)
        assertTrue(left.tint.blue > left.tint.red)
        assertTrue(right.tint.red > right.tint.blue)
        assertTrue(middle.luma in left.luma..right.luma)
        assertEquals(0.39f, middle.detail, 0.001f)
        assertTrue(right.light > 0f)
        assertEquals(map.sample(0.5f, 1f), map.sample(Float.NaN, 2f))
    }

    @Test fun localHueDoesNotReplaceTheCardsOpacityOrInvertTheirContrast() {
        for (base in listOf(Color(0xCB171923), Color(0xCBE1E5EF))) {
            val ink = if (Contrast.luminance(base) < 0.2) Color.White else Color.Black
            val left = sceneGlassTint(base, map.sample(0f, 0.5f), guarded = true)
            val right = sceneGlassTint(base, map.sample(1f, 0.5f), guarded = true)
            assertEquals(base.alpha, left.alpha, 0.005f)
            assertEquals(base.alpha, right.alpha, 0.005f)
            assertTrue(left != right)
            listOf(left, right).forEach { material ->
                listOf(Color.Black, Color.White).forEach { wallpaper ->
                    assertTrue(Contrast.ratio(ink, Contrast.over(material, wallpaper)) >= 4.5)
                }
            }
        }
    }
}
