package app.atmos

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.atmos.ui.clock.drawGlassWallpaperBody
import app.atmos.core.color.AtmosPalette
import app.atmos.core.color.Contrast
import app.atmos.core.color.editorGlass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class EditorGlassTest {
    @Test fun liquidGlassDoesNotInvertWhiteOrBlackOrWashOutLocalColor() {
        for (argb in intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFFD14F42.toInt(), 0xFF57A5CE.toInt())) {
            val photo = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(argb) }
            val blurred = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888).apply { eraseColor(argb) }
            val output = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
            val inner = Rect(8f, 8f, 40f, 40f)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(output.asImageBitmap()), Size(48f, 48f)) {
                drawRect(Color.White, inner.topLeft, inner.size)
                drawGlassWallpaperBody(this, photo.asImageBitmap(), blurred.asImageBitmap(), 48, 48, Offset.Zero, inner, 1f, 0.58f)
            }
            assertEquals(argb, output.getPixel(24, 24))
            assertEquals(0, output.getPixel(2, 2))
        }
    }

    @Test fun selectedChipsAndSmallLabelsStayReadableOnBothEditorTrays() {
        val colors = listOf(Color.Black, Color.White, Color.Blue, Color.Cyan, Color.Red, Color.Green)
        for (seed in colors) for (light in listOf(true, false)) for (strength in listOf(1.5f, 1.8f)) {
            val source = AtmosPalette.build(seed, seed, seed, light)
            val style = editorGlass(source, strength)
            val coat = style.palette.glassTint.copy(alpha = style.palette.glassTint.alpha * strength * 0.62f)
            for (photo in colors) {
                val bare = Contrast.over(coat, photo)
                val sheen = if (light) bare else Contrast.over(Color.White.copy(alpha = 0.10f * strength), bare)
                val background = Contrast.over(style.support, sheen)
                val selected = Contrast.over(style.palette.accent.copy(alpha = 0.32f), background)
                assertTrue(Contrast.ratio(style.palette.onGlass, selected) >= 4.5)
                assertTrue(Contrast.ratio(style.palette.onGlassMuted, background) >= 4.5)
            }
        }
    }
}
