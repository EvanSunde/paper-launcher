package app.atmos

import android.content.ComponentName
import android.graphics.Bitmap
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import app.atmos.data.AppEntry
import app.atmos.data.AppIcon
import app.atmos.data.AtmosSettings
import app.atmos.data.GlowSource
import app.atmos.ui.common.AppIconView
import app.atmos.ui.common.LocalDrawerIconWallpaper
import app.atmos.ui.common.LocalIconCache
import app.atmos.ui.common.LocalSettings
import app.atmos.ui.glass.Backdrop
import app.atmos.wallpaper.WallpaperMapHub
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class IconScrollTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun movingAnIconChangesOnlyTheAdaptiveColorAndReversesExactly() {
        val app = AppEntry("demo/sample", "Sample", "demo", ComponentName("demo", "Main"), Process.myUserHandle(), false, 0L)
        val cache = compose.activity.atmos.icons
        val px = (48 * compose.activity.resources.displayMetrics.density).roundToInt()
        val mask = Bitmap.createBitmap(px, px, Bitmap.Config.ALPHA_8).apply { eraseColor(-1) }.asImageBitmap()
        cache.prime(app.key, px, AppIcon(mask, mask, true, Color.White))
        val gradient = Bitmap.createBitmap(6, 12, Bitmap.Config.ARGB_8888).apply {
            for (row in 0 until 12) for (col in 0 until 6) {
                val level = row * 23
                setPixel(col, row, android.graphics.Color.rgb(level, level, level))
            }
        }
        val photo = Backdrop(gradient.asImageBitmap(), 1233, 2742, 0f)
        val y = mutableStateOf(0)
        val auto = mutableStateOf(true)
        WallpaperMapHub.publish(null)
        compose.setContent {
            CompositionLocalProvider(LocalIconCache provides cache, LocalDrawerIconWallpaper provides photo,
                LocalSettings provides AtmosSettings(iconAutoContrast = auto.value, glowSource = GlowSource.Off)) {
                Box(Modifier.fillMaxSize()) {
                    AppIconView(app, 48.dp, Modifier.offset(80.dp, y.value.dp).testTag("sample"), glassAmount = 0f)
                }
            }
        }
        fun sample(at: Int): Color {
            compose.runOnIdle { y.value = at }
            compose.waitForIdle()
            val center = compose.onNodeWithTag("sample").fetchSemanticsNode().boundsInRoot.center
            // Draw the content directly. PixelCopy requires a real Android window surface.
            return compose.runOnIdle {
                val content = compose.activity.findViewById<android.view.View>(android.R.id.content)
                val image = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(image)
                canvas.translate(px / 2f - center.x, px / 2f - center.y)
                content.draw(canvas)
                Color(image.getPixel(px / 2, px / 2)).also { image.recycle() }
            }
        }
        val stops = listOf(50, 230, 410, 590, 770)
        val down = stops.map { sample(it) }
        assertTrue("Expected a range of icon colors, got $down", down.distinct().size >= 4)
        assertEquals(down, stops.reversed().map { sample(it) }.reversed())
        compose.runOnIdle { auto.value = false }
        assertEquals(sample(stops.first()), sample(stops.last()))
    }
}
