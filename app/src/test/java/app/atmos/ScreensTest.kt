package app.atmos

import app.atmos.ui.home.ClockSetup
import app.atmos.ui.home.ClockPlacement
import app.atmos.ui.clock.ClockFace
import android.app.WallpaperColors
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import app.atmos.core.color.AtmosPalette
import app.atmos.core.color.OkLch
import app.atmos.data.AppEntry
import app.atmos.data.AppIcon
import app.atmos.data.ChipKind
import app.atmos.data.ClockMode
import app.atmos.ui.clock.GlassClockSettings
import app.atmos.data.ClockLayer
import app.atmos.data.ClockCorrections
import app.atmos.data.DockAlignment
import app.atmos.data.GlanceState
import app.atmos.data.IconStyle
import app.atmos.data.StatusChip
import app.atmos.ui.LauncherController
import app.atmos.ui.LauncherRoot
import app.atmos.ui.Sheet
import app.atmos.notify.LiveItem
import app.atmos.notify.NeedItem
import app.atmos.notify.MediaState
import app.atmos.notify.DigestGroup
import app.atmos.notify.CodeItem
import app.atmos.ui.home.ClockLayout
import app.atmos.wallpaper.Scene
import app.atmos.wallpaper.WallEntry
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import app.atmos.notify.LiveKind
import androidx.compose.ui.test.assert
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the real launcher UI on the JVM at the Realme 9's screen size (1080 x 2400, about 411 x 914 dp)
 * over synthetic wallpapers, so the design can be checked without a phone. Output: app/build/screens/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class ScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val labels = listOf(
        "Calendar", "Camera", "Chrome", "Clock", "Contacts", "Drive", "Files", "Gallery", "Gmail", "Keep Notes",
        "Maps", "Messages", "Music", "Notes", "Phone", "Photos", "Play Store", "Settings", "Spotify", "Telegram",
        "Weather", "WhatsApp", "YouTube", "Zoom",
    )

    private fun setUp(
        wallpaper: Bitmap, mode: ClockMode, style: IconStyle = IconStyle.Line, subject: ((Canvas, Paint, Int, Int) -> Unit)? = null,
        face: String = "Auto", scene: Boolean = subject != null, sceneLabels: List<String> = emptyList(),
        direction: LayoutDirection = LayoutDirection.Ltr,
        observed: List<String> = listOf("Calendar", "Music", "Camera", "Maps", "Messages"),
    ): LauncherController {
        val app = compose.activity.atmos
        app.apps // starts the repository; its first (empty) scan must finish before the preview list is set
        Thread.sleep(400)
        val entries = labels.mapIndexed { i, l ->
            AppEntry("demo/$l", l, "demo.$i", ComponentName("demo.$i", "Main"), Process.myUserHandle(), false, 0L)
        }
        app.apps.setForPreview(entries)
        // Seed real observations for the visual fixtures; production no longer inserts filler apps.
        val now = System.currentTimeMillis()
        repeat(3) { round ->
            observed.forEachIndexed { i, label ->
                app.usage.recordLaunch("demo/$label", now = now - (3 - round) * 60_000L + i * 1_000L)
            }
        }
        val d = compose.activity.resources.displayMetrics.density
        val px = listOf(42, 43, 50, 53, 54).map { (it * d + 0.5f).toInt() }.distinct()
        entries.forEachIndexed { i, e -> px.forEach { s -> app.icons.prime(e.key, s, fakeIcon(e.label, i, s)) } }
        app.palette.set(AtmosPalette.from(WallpaperColors.fromBitmap(wallpaper)))
        app.status.setForPreview(
            GlanceState(
                line = "Alarm 6:30 · in 7h 10m", lineKind = ChipKind.Alarm,
                chips = listOf(StatusChip(ChipKind.Charging, "82% · 40m to full"), StatusChip(ChipKind.Headphones, "Buds Air"), StatusChip(ChipKind.Ringer, "Vibrate")),
            ),
        )
        app.settings.update { it.copy(clockMode = mode, iconStyle = style, clockFace = face) }
        val controller = LauncherController(compose.activity)
        var shown = wallpaper
        if (scene) {
            // Phase 2-3 path: a full Atmos scene (blurred glass backdrop, subject cut-out for depth).
            val w = compose.activity.resources.displayMetrics.widthPixels
            val h = compose.activity.resources.displayMetrics.heightPixels
            val full = Bitmap.createScaledBitmap(wallpaper, w, h, true)
            val sw = 270; val sh = (270f * h / w).toInt()
            val maskBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
            subject?.invoke(Canvas(maskBmp), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }, sw, sh)
            val conf = FloatArray(sw * sh) { i -> android.graphics.Color.alpha(maskBmp.getPixel(i % sw, i / sw)) / 255f }
            val id = "test-" + mode.name + face + sceneLabels.joinToString("")
            val profile = kotlinx.coroutines.runBlocking {
                val fast = app.wallpapers.analyzer.analyze(id, full, deep = false)
                app.wallpapers.analyzer.fromConfidence(id, full, fast, conf, sw, sh)
            }.let { pr -> if (sceneLabels.isEmpty()) pr else pr.copy(labels = sceneLabels.map { it to 0.9f }) }
            val blur = android.graphics.BitmapFactory.decodeFile(app.wallpapers.analyzer.blurFile(id).path).asImageBitmap()
            val cut = android.graphics.BitmapFactory.decodeFile(app.wallpapers.analyzer.cutoutFile(id).path)?.asImageBitmap()
            val plate = android.graphics.BitmapFactory.decodeFile(app.wallpapers.analyzer.plateFile(id).path)?.asImageBitmap()
            app.wallpapers.setSceneForPreview(Scene(WallEntry(id, "", "test", 0), full, profile, blur, if (subject != null) cut else null, if (subject != null) plate else null))
            controller.setWallpaperActiveForPreview(true)
            shown = full
        }
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                Image(shown.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                CompositionLocalProvider(LocalLayoutDirection provides direction) { LauncherRoot(controller) }
            }
        }
        compose.waitForIdle()
        return controller
    }

    private fun shot(name: String) = compose.onRoot().captureRoboImage("build/screens/$name.png")

    @Test fun bottomGlanceStaysCenteredAboveTheDock() {
        val controller = setUp(dusk(), ClockMode.Balanced)
        compose.runOnUiThread { compose.activity.atmos.settings.update { it.copy(bottomGlance = true) } }
        compose.waitForIdle()
        val first = compose.runOnIdle { controller.dock.filterNotNull().first().key }
        val dock = compose.onNodeWithTag("home-prediction-$first").fetchSemanticsNode().boundsInRoot
        val glance = compose.onNodeWithTag("home-glance", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertEquals(screen.center.x, glance.center.x, 1.5f)
        org.junit.Assert.assertTrue("Bottom date/status must not overlap dock apps", glance.bottom <= dock.top)
        org.junit.Assert.assertTrue("Date/status must stay in the bottom half", glance.top > screen.center.y)
        shot("40_bottom_glance")
    }

    @Test fun compactPredictionDockIsCenteredAndStrongestIsPhysicallyRightInRtl() {
        val controller = setUp(
            dusk(), ClockMode.Balanced,
            direction = LayoutDirection.Rtl, observed = listOf("Calendar", "Music"),
        )
        val keys = compose.runOnIdle { controller.dock.filterNotNull().map { it.key } }
        org.junit.Assert.assertEquals("Fixture needs only two learned suggestions", 2, keys.size)
        val left = compose.onNodeWithTag("home-prediction-${keys.first()}").fetchSemanticsNode().boundsInRoot
        val right = compose.onNodeWithTag("home-prediction-${keys.last()}").fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue("Highest priority should be right even in RTL", right.center.x > left.center.x)
        org.junit.Assert.assertEquals("Visible predictions should be horizontally centered", root.center.x, (left.left + right.right) / 2f, 2f)
        org.junit.Assert.assertTrue("Two predictions should not stretch across the screen", right.right - left.left < root.width / 2f)
    }

    @Test fun rightDockAndSingleAppCapKeepStrongestOnPhysicalRightInRtl() {
        val controller = setUp(
            dusk(), ClockMode.Balanced, direction = LayoutDirection.Rtl, observed = listOf("Calendar", "Music"),
        )
        val strongest = compose.runOnIdle { controller.dock.last { it != null }!!.key }
        compose.runOnIdle { controller.settings.update { it.copy(dockAlignment = DockAlignment.Right, dockAppLimit = 1) } }
        compose.waitForIdle()
        val remaining = compose.runOnIdle { controller.dock.filterNotNull().map { it.key } }
        org.junit.Assert.assertEquals(listOf(strongest), remaining)
        val icon = compose.onNodeWithTag("home-prediction-$strongest").fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue("The Right style must not flip in RTL", icon.center.x > root.width * 0.75f)
    }

    @Test fun homeDuskBalanced() { setUp(dusk(), ClockMode.Balanced); shot("1_home_dusk_balanced") }

    @Test fun homeDuskExpressive() { setUp(dusk(), ClockMode.Expressive); shot("2_home_dusk_expressive") }

    @Test fun homeShoreSubtle() { setUp(shore(), ClockMode.Subtle); shot("3_home_shore_subtle") }

    @Test fun drawerOpen() {
        val c = setUp(dusk(), ClockMode.Balanced)
        compose.runOnUiThread { c.open() }
        compose.mainClock.advanceTimeBy(1500)
        compose.waitForIdle()
        shot("4_drawer_dusk")
    }

    @Test fun drawerNextUpUsesRegularGridCells() {
        val c = setUp(dusk(), ClockMode.Balanced,
            observed = listOf("Weather", "WhatsApp", "YouTube", "Zoom", "Photos", "Telegram", "Spotify", "Settings"))
        compose.waitUntil(5_000) { c.nextUp.size >= 2 }
        val predicted = compose.runOnIdle { c.nextUp.take(2).map { it.label } }
        compose.runOnUiThread { c.open() }
        compose.mainClock.advanceTimeBy(1800)
        val header = compose.onNodeWithText("Next up").fetchSemanticsNode().boundsInRoot
        val first = compose.onAllNodesWithText(predicted.first())[0].fetchSemanticsNode().boundsInRoot
        val second = compose.onAllNodesWithText(predicted.last())[0].fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue(first.center.x > second.center.x)
        org.junit.Assert.assertEquals(first.center.y, second.center.y, 1f)
        org.junit.Assert.assertTrue(header.bottom < first.top)
        shot("drawer_next_up_grid")
    }

    @Test fun drawerHalfway() {
        val c = setUp(shore(), ClockMode.Balanced)
        compose.runOnUiThread { c.onDragStart(); c.onDrag(-c.travelPx * 0.45f) }
        compose.waitForIdle()
        shot("5_drawer_halfway_shore")
    }

    @Test fun searchCalc() {
        val c = setUp(dusk(), ClockMode.Balanced)
        compose.runOnUiThread { c.open() }
        compose.mainClock.advanceTimeBy(1500)
        compose.runOnUiThread { c.query = "12*7+3" }
        compose.waitForIdle()
        shot("6_search_calc")
    }

    @Test fun searchEnterDoesNotRunATimerButTheCommandCardDoes() {
        val c = setUp(shore(), ClockMode.Balanced)
        compose.runOnUiThread { c.open() }
        compose.mainClock.advanceTimeBy(1000)
        compose.runOnUiThread { c.query = "timer 10 minutes" }
        val shadow = org.robolectric.Shadows.shadowOf(compose.activity)
        while (shadow.nextStartedActivity != null) Unit
        compose.onNodeWithTag("drawer-typed-command").assertExists()
        compose.onNodeWithTag("drawer-search").performClick().performImeAction()
        org.junit.Assert.assertNull(shadow.nextStartedActivity)
        compose.onNodeWithTag("drawer-typed-command").performClick()
        val result = shadow.nextStartedActivity
        org.junit.Assert.assertEquals(android.provider.AlarmClock.ACTION_SET_TIMER, result?.action)
        org.junit.Assert.assertEquals(600, result?.getIntExtra(android.provider.AlarmClock.EXTRA_LENGTH, -1))
    }

    @Test fun searchReminderIsSavedOnlyWhenConfirmed() {
        val c = setUp(dusk(), ClockMode.Balanced)
        val repo = compose.activity.atmos.reminders
        val before = repo.items.value
        compose.runOnUiThread { c.open() }
        compose.mainClock.advanceTimeBy(1000)
        compose.runOnUiThread { c.query = "remind me to finish the chapter tomorrow" }
        compose.onNodeWithTag("drawer-typed-command").assertExists()
        org.junit.Assert.assertEquals(before, repo.items.value)
        compose.onNodeWithTag("drawer-typed-command").performClick()
        val result = repo.items.value.single { it.text == "finish the chapter" }
        org.junit.Assert.assertEquals("search", result.source)
        org.junit.Assert.assertNotNull(result.time)
    }

    @Test fun searchApps() {
        val c = setUp(shore(), ClockMode.Balanced)
        compose.runOnUiThread { c.open() }
        compose.mainClock.advanceTimeBy(1500)
        compose.runOnUiThread { c.query = "wa" }
        compose.waitForIdle()
        shot("7_search_initials_shore")
    }

    @Test fun appMenu() {
        val c = setUp(dusk(), ClockMode.Balanced)
        compose.runOnUiThread {
            val app = c.dock.firstNotNullOf { it }
            c.appMenu(app, Rect(120f, 2120f, 260f, 2260f))
            c.menu.glideTo(androidx.compose.ui.geometry.Offset(330f, 1700f))
        }
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        shot("8_glide_menu")
        // Closing starts with the same content and glass attached to the anchor.
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnUiThread { c.menu.dismiss() }
            compose.mainClock.advanceTimeBy(60)
            compose.onNodeWithText("App info", substring = false).assertExists()
            compose.mainClock.advanceTimeBy(900)
            compose.onNodeWithText("App info", substring = false).assertDoesNotExist()
        } finally {
            compose.mainClock.autoAdvance = true
        }
        // Enter through the real drawer tile, not a second copy of the menu.
        compose.runOnUiThread { c.open() }
        compose.mainClock.advanceTimeBy(800)
        compose.onAllNodesWithText("Calendar", substring = false)[0].performTouchInput { longClick() }
        compose.onNodeWithText("App info", substring = false).assertExists()
    }

    @Test fun originalIcons() { setUp(shore(), ClockMode.Expressive, IconStyle.Original); shot("9_home_shore_expressive_original_icons") }

    @Test fun depthExpressive() { setUp(lighthouseDusk(), ClockMode.Expressive, subject = ::lighthouse); shot("10_depth_expressive") }

    @Test fun depthBalanced() { setUp(lighthouseDusk(), ClockMode.Balanced, subject = ::lighthouse); shot("11_depth_balanced") }

    @Test fun frostedDrawer() {
        val c = setUp(lighthouseDusk(), ClockMode.Balanced, subject = ::lighthouse)
        compose.runOnUiThread { c.open() }
        compose.mainClock.advanceTimeBy(1500)
        compose.waitForIdle()
        shot("12_frosted_drawer")
    }

    @Test fun wallpaperSheet() {
        val c = setUp(lighthouseDusk(), ClockMode.Balanced, subject = ::lighthouse)
        compose.runOnUiThread { c.openSheet(Sheet.Wallpaper) }
        compose.mainClock.advanceTimeBy(1200)
        compose.waitForIdle()
        shot("13_wallpaper_sheet")
    }

    @Test fun wallpaperPreviewDoesNotApplyUntilConfirmed() {
        val c = setUp(lighthouseDusk(), ClockMode.Balanced, subject = ::lighthouse)
        val ctx = compose.activity
        val repo = ctx.atmos.wallpapers
        val files = listOf("first" to dusk(), "second" to shore()).map { (name, bitmap) ->
            java.io.File(ctx.cacheDir, "$name-wall-test.jpg").apply {
                outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            }
        }
        kotlinx.coroutines.runBlocking { repo.addImages(files.map(android.net.Uri::fromFile)).join() }
        val ids = repo.playlistEntries().map { it.id }
        org.junit.Assert.assertEquals(2, ids.size)
        compose.waitUntil(10_000) { repo.scene.value?.entry?.id?.let { it in ids } == true }
        val current = repo.scene.value!!.entry.id
        val other = ids.single { it != current }
        fun openAndChoose() {
            compose.runOnUiThread { c.openSheet(Sheet.Wallpaper) }
            compose.mainClock.advanceTimeBy(1000)
            compose.onNodeWithTag("wallpaper-photo-$other").performScrollTo().performClick()
            compose.onNodeWithText("Not applied yet.").assertExists()
            org.junit.Assert.assertEquals(current, repo.scene.value?.entry?.id)
        }
        openAndChoose()
        shot("13b_wallpaper_photo_draft")
        compose.onNodeWithText("Cancel").performClick()
        compose.mainClock.advanceTimeBy(1200)
        compose.waitForIdle()
        org.junit.Assert.assertEquals(Sheet.None, compose.runOnIdle { c.sheet })
        org.junit.Assert.assertEquals(current, repo.scene.value?.entry?.id)
        openAndChoose()
        compose.waitUntil(10_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Full preview")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Apply photo").performClick()
        compose.waitUntil(10_000) { repo.scene.value?.entry?.id == other }
        compose.onNodeWithText("Current photo").assertExists()
    }

    @Test fun wallpaperPlaylistBrowseDoesNotCommitUntilApply() {
        val c = setUp(lighthouseDusk(), ClockMode.Balanced, subject = ::lighthouse)
        val ctx = compose.activity
        val repo = ctx.atmos.wallpapers
        val files = listOf(0xff081a42.toInt(), 0xfffad985.toInt()).mapIndexed { i, color ->
            java.io.File(ctx.cacheDir, "playlist-test-$i.jpg").apply {
                val bitmap = Bitmap.createBitmap(64, 96, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(color)
                outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                bitmap.recycle()
            }
        }
        kotlinx.coroutines.runBlocking { repo.addImages(files.map(android.net.Uri::fromFile)).join() }
        val ids = repo.playlistEntries().map { it.id }
        org.junit.Assert.assertEquals(2, ids.size)
        compose.waitUntil(10_000) { repo.scene.value?.entry?.id in ids }
        val original = repo.scene.value!!.entry.id
        val target = ids.single { it != original }
        val originalConfig = repo.config.value
        fun openEditor() {
            compose.runOnUiThread { c.openSheet(Sheet.Wallpaper) }
            compose.mainClock.advanceTimeBy(1000)
        }
        fun dismissWith(label: String) {
            compose.onNodeWithText(label).performClick()
            compose.mainClock.advanceTimeBy(1200)
            compose.waitForIdle()
        }
        openEditor()
        compose.onNodeWithText("All wallpapers").performClick()
        dismissWith("Done")
        org.junit.Assert.assertEquals(original, repo.current)
        org.junit.Assert.assertEquals(originalConfig, repo.config.value)
        kotlinx.coroutines.runBlocking {
            repo.upsertPlaylist(app.atmos.wallpaper.Playlist("target-playlist", "Evening set", images = listOf(target))).join()
        }
        fun stageOtherPlaylist() {
            openEditor()
            compose.onNodeWithText("All wallpapers").performClick()
            compose.onNodeWithText("Evening set").performClick()
            compose.waitUntil(10_000) { compose.onNodeWithText("Apply playlist").isPresent() }
            org.junit.Assert.assertEquals(original, repo.current)
            org.junit.Assert.assertEquals(originalConfig.active, repo.config.value.active)
        }
        stageOtherPlaylist()
        dismissWith("Cancel")
        org.junit.Assert.assertEquals(original, repo.current)
        org.junit.Assert.assertEquals(originalConfig.active, repo.config.value.active)
        org.junit.Assert.assertEquals(originalConfig.rotation, repo.config.value.rotation)
        stageOtherPlaylist()
        compose.onNodeWithText("Apply playlist").performClick()
        compose.waitUntil(10_000) { repo.scene.value?.entry?.id == target }
        org.junit.Assert.assertEquals("target-playlist", repo.config.value.active)
        org.junit.Assert.assertEquals(originalConfig.rotation, repo.config.value.rotation)
        val history = repo.exportJson().getJSONArray("history")
        org.junit.Assert.assertEquals(listOf(original, target), (0 until history.length()).map(history::getString))
    }

    @Test fun wallpaperBrowseSearchAndColorsDoNotApplyOrRotate() {
        val c = setUp(lighthouseDusk(), ClockMode.Balanced, subject = ::lighthouse)
        val ctx = compose.activity
        val repo = ctx.atmos.wallpapers
        val inputs = listOf("midnight-harbor" to 0xff071c47.toInt(), "sunlit-field" to 0xffedde90.toInt())
        val files = inputs.map { (name, color) ->
            java.io.File(ctx.cacheDir, "$name.jpg").apply {
                val bmp = Bitmap.createBitmap(64, 96, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(color)
                outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                bmp.recycle()
            }
        }
        kotlinx.coroutines.runBlocking { repo.addImages(files.map(android.net.Uri::fromFile)).join() }
        val photos = repo.playlistEntries().associateBy { it.displayName }
        org.junit.Assert.assertEquals(2, photos.size)
        val dark = photos.getValue("midnight-harbor.jpg").id
        val bright = photos.getValue("sunlit-field.jpg").id
        compose.waitUntil(10_000) { repo.scene.value?.entry?.id in setOf(dark, bright) }
        val current = repo.scene.value!!.entry.id
        val rotation = repo.config.value.rotation
        compose.runOnUiThread { c.openSheet(Sheet.Wallpaper) }
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithText("Browse").performScrollTo().performClick()
        compose.onNodeWithTag("wallpaper-browse-search").performScrollTo().performTextInput("midnight")
        compose.waitUntil(10_000) {
            compose.onNodeWithTag("wallpaper-photo-$dark").isPresent() &&
                !compose.onNodeWithTag("wallpaper-photo-$bright").isPresent()
        }
        compose.onNodeWithText("Clear search").performScrollTo().performClick()
        compose.onNodeWithText("Analyze colors").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onNodeWithText("2 photos · browsing doesn’t change rotation").isPresent() }
        compose.onNodeWithText("Dark", substring = false).performScrollTo().performClick()
        compose.waitUntil(10_000) {
            compose.onNodeWithTag("wallpaper-photo-$dark").isPresent() &&
                !compose.onNodeWithTag("wallpaper-photo-$bright").isPresent()
        }
        org.junit.Assert.assertEquals(current, repo.scene.value?.entry?.id)
        org.junit.Assert.assertEquals(rotation, repo.config.value.rotation)
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.isPresent() =
        runCatching { fetchSemanticsNode() }.isSuccess

    @Test fun depthRock() { setUp(rockDusk(), ClockMode.Expressive, subject = ::rock); shot("14_depth_rock_expressive") }

    private fun stationData() {
        val app = compose.activity.atmos
        val now = System.currentTimeMillis()
        app.notifications // let the hub finish loading its saved state before the preview data goes in
        Thread.sleep(400)
        app.notifications.setForPreview(
            live = listOf(LiveItem("l1", "demo.food", "Food order · arriving in 6 min", "Rider is 1.2 km away", 0.72f, null, null, now)),
            needs = listOf(
                NeedItem("n1", "demo.chat", "Rahul", "Can you send the slides by 5? Need them for the review", now - 2 * 3_600_000L, "asks something · mentions by 5 · you usually reply", now + 3_600_000L, "by 5", 0.9f, false),
                NeedItem("n2", "demo.mail", "HR Team", "Reminder: submit the travel form before Friday", now - 5 * 3_600_000L, "mentions Friday", null, null, 0.7f, false),
            ),
            media = MediaState("demo.music", "Midnight City Drive", "Lo-fi Nights", null, true, 83_000, 214_000, 0),
            digest = listOf(DigestGroup("Rahul", 4), DigestGroup("Promotions", 12), DigestGroup("Bank", 2)),
            codes = listOf(CodeItem("c1", "demo.bank", "482913", now)),
        )
        if (app.reminders.items.value.isEmpty()) {
            app.reminders.add("Call dad", now + 2 * 3_600_000L)
            app.reminders.add("Buy milk", null)
        }
        if (app.notes.items.value.isEmpty()) app.notes.add("Trip list\n[x] Tickets\n[ ] Charger\n[ ] Passport")
    }

    @Test fun station() {
        stationData()
        val c = setUp(lighthouseDusk(), ClockMode.Balanced, subject = ::lighthouse)
        compose.runOnUiThread {
            compose.activity.atmos.reminders.add("Check the door", System.currentTimeMillis() - 60_000)
            c.openStation()
        }
        compose.mainClock.advanceTimeBy(1500)
        compose.waitForIdle()
        compose.onNodeWithTag("station-now").assertExists()
        shot("15_station")
        compose.onNodeWithTag("station").performScrollToIndex(5)
        compose.waitForIdle()
        shot("16_station_scrolled")
    }

    @Test fun homeGlanceLive() {
        stationData()
        setUp(shore(), ClockMode.Balanced)
        shot("17_home_glance_live")
    }

    private fun deliveryGlance() {
        val app = compose.activity.atmos
        app.notifications
        Thread.sleep(400)
        app.notifications.setForPreview(
            live = listOf(LiveItem("l1", "demo.food", "Food order", "Arriving in 6 min", 0.72f, null, null, System.currentTimeMillis(), kind = LiveKind.Delivery)),
            needs = emptyList(), media = null, digest = emptyList(),
        )
    }

    @Test fun homeGlanceExpandsInPlace() {
        deliveryGlance()
        setUp(shore(), ClockMode.Balanced)
        compose.onNodeWithTag("glance-line", useUnmergedTree = true).performClick()
        compose.mainClock.advanceTimeBy(900)
        compose.waitForIdle()
        compose.onNodeWithTag("glance-detail", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("glance-action-OpenLive", useUnmergedTree = true).assertExists()
        shot("41_home_glance_expanded")
        // Tapping the line again closes it.
        compose.onNodeWithTag("glance-line", useUnmergedTree = true).performClick()
        compose.mainClock.advanceTimeBy(1200)
        compose.waitForIdle()
        compose.onNodeWithTag("glance-detail", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun swipingTheGlanceLineDismissesItAndUndoBringsItBack() {
        deliveryGlance()
        val controller = setUp(shore(), ClockMode.Balanced)
        compose.onNodeWithTag("glance-line", useUnmergedTree = true).assert(androidx.compose.ui.test.hasText("Food order", substring = true))
        compose.onNodeWithTag("glance-line", useUnmergedTree = true).performTouchInput { swipeRight(durationMillis = 180) }
        compose.mainClock.advanceTimeBy(900)
        compose.waitForIdle()
        compose.onNodeWithTag("glance-line", useUnmergedTree = true).assert(androidx.compose.ui.test.hasText("Food order", substring = true).not())
        org.junit.Assert.assertFalse(compose.activity.atmos.glanceDismissals.isSnoozed("live:l1"))
        org.junit.Assert.assertTrue("Swiped right: dismissed, not snoozed", controller.glanceUndo?.label == "Dismissed")
        compose.onNodeWithTag("glance-undo", useUnmergedTree = true).assertExists()
        shot("43_home_glance_dismissed")
        compose.onNodeWithTag("glance-undo", useUnmergedTree = true).performClick()
        compose.mainClock.advanceTimeBy(900)
        compose.waitForIdle()
        compose.onNodeWithTag("glance-line", useUnmergedTree = true).assert(androidx.compose.ui.test.hasText("Food order", substring = true))
        // Swipe left: snoozed; the Undo offer lapses after a few seconds.
        compose.onNodeWithTag("glance-line", useUnmergedTree = true).performTouchInput { swipeLeft(durationMillis = 180) }
        compose.mainClock.advanceTimeBy(900)
        compose.waitForIdle()
        org.junit.Assert.assertTrue(compose.activity.atmos.glanceDismissals.isSnoozed("live:l1"))
        compose.onNodeWithTag("glance-line", useUnmergedTree = true).assert(androidx.compose.ui.test.hasText("Food order", substring = true).not())
        compose.mainClock.advanceTimeBy(LauncherController.UNDO_MS + 500)
        compose.waitForIdle()
        compose.onNodeWithTag("glance-undo", useUnmergedTree = true).assertDoesNotExist()
        org.junit.Assert.assertEquals("A swipe on the line never opens the Station", 0f, controller.stationProgress, 0f)
    }

    @Test fun swipingAChipAwayHidesItWithUndo() {
        val controller = setUp(shore(), ClockMode.Balanced)
        compose.onNodeWithTag("home-chip-Ringer", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("home-chip-Ringer", useUnmergedTree = true).performTouchInput { swipeRight(durationMillis = 160) }
        compose.mainClock.advanceTimeBy(900)
        compose.waitForIdle()
        compose.onNodeWithTag("home-chip-Ringer", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("home-chip-Headphones", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("glance-undo", useUnmergedTree = true).assertExists()
        org.junit.Assert.assertEquals("A swipe on a chip never opens the Station", 0f, controller.stationProgress, 0f)
        compose.onNodeWithTag("glance-undo", useUnmergedTree = true).performClick()
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        compose.onNodeWithTag("home-chip-Ringer", useUnmergedTree = true).assertExists()
    }

    @Test fun swipingTheOpenCardDownClosesIt() {
        deliveryGlance()
        setUp(shore(), ClockMode.Balanced)
        compose.onNodeWithTag("glance-line", useUnmergedTree = true).performClick()
        compose.mainClock.advanceTimeBy(900)
        compose.waitForIdle()
        compose.onNodeWithTag("glance-detail", useUnmergedTree = true).performTouchInput { swipeDown(durationMillis = 200) }
        compose.mainClock.advanceTimeBy(1200)
        compose.waitForIdle()
        compose.onNodeWithTag("glance-detail", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("glance-line", useUnmergedTree = true).assert(androidx.compose.ui.test.hasText("Food order", substring = true))
    }

    @Test fun privateGlanceShowsOnlyTheKind() {
        deliveryGlance()
        setUp(shore(), ClockMode.Balanced)
        compose.onNodeWithTag("glance-line", useUnmergedTree = true).assert(androidx.compose.ui.test.hasText("Food order", substring = true))
        compose.runOnUiThread { compose.activity.atmos.settings.update { it.copy(glancePrivate = true) } }
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        compose.onNodeWithTag("glance-line", useUnmergedTree = true).assert(androidx.compose.ui.test.hasText("Delivery on its way", substring = true))
        shot("42_home_glance_private")
    }

    /** A rounded rock rising from the lower left: broad enough to tuck under the clock's digits. */
    private fun rock(c: Canvas, p: Paint, w: Int, h: Int) {
        c.drawPath(Path().apply {
            moveTo(-w * 0.1f, h.toFloat()); lineTo(-w * 0.1f, h * 0.42f)
            cubicTo(w * 0.05f, h * 0.27f, w * 0.38f, h * 0.24f, w * 0.52f, h * 0.36f)
            cubicTo(w * 0.62f, h * 0.45f, w * 0.66f, h * 0.7f, w * 0.7f, h.toFloat()); close()
        }, p)
    }

    private fun rockDusk(): Bitmap {
        val b = dusk(); val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, b.height * 0.25f, b.width * 0.6f, b.height * 0.8f, 0xFF7A5A78.toInt(), 0xFF241B33.toInt(), Shader.TileMode.CLAMP)
        rock(c, p, b.width, b.height)
        return b
    }

    /** A lighthouse standing over the dusk sea: a clear subject for the depth clock. */
    private fun lighthouse(c: Canvas, p: Paint, w: Int, h: Int) {
        val cx = w * 0.62f
        val path = Path().apply {
            moveTo(cx - w * 0.07f, h * 0.86f); lineTo(cx - w * 0.045f, h * 0.24f); lineTo(cx + w * 0.045f, h * 0.24f); lineTo(cx + w * 0.07f, h * 0.86f); close()
        }
        c.drawPath(path, p)
        c.drawRect(cx - w * 0.06f, h * 0.2f, cx + w * 0.06f, h * 0.245f, p)
        c.drawRect(cx - w * 0.035f, h * 0.14f, cx + w * 0.035f, h * 0.2f, p)
        c.drawPath(Path().apply { moveTo(cx - w * 0.05f, h * 0.14f); lineTo(cx, h * 0.1f); lineTo(cx + w * 0.05f, h * 0.14f); close() }, p)
    }

    private fun lighthouseDusk(): Bitmap {
        val b = dusk()
        val c = Canvas(b)
        val w = b.width; val h = b.height
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(w * 0.55f, 0f, w * 0.69f, 0f, 0xFFF3E6D8.toInt(), 0xFFB9A4B8.toInt(), Shader.TileMode.CLAMP)
        lighthouse(c, p, w, h)
        p.shader = null; p.color = 0xFFC2453F.toInt()
        val cx = w * 0.62f
        c.drawRect(cx - w * 0.052f, h * 0.42f, cx + w * 0.052f, h * 0.47f, p)
        c.drawRect(cx - w * 0.061f, h * 0.62f, cx + w * 0.061f, h * 0.67f, p)
        p.color = 0xFFFFE7A3.toInt(); c.drawRect(cx - w * 0.025f, h * 0.15f, cx + w * 0.025f, h * 0.19f, p)
        return b
    }

    // ---- Synthetic wallpapers ----------------------------------------------------------------

    private fun dusk(): Bitmap {
        val w = 540; val h = 1200
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0xFF141B33.toInt(), 0xFF3B3560.toInt(), 0xFF8A577A.toInt(), 0xFFE29A6E.toInt()), floatArrayOf(0f, 0.45f, 0.68f, 0.82f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = RadialGradient(360f, 860f, 160f, intArrayOf(0x88FFD7A0.toInt(), 0x00FFD7A0), null, Shader.TileMode.CLAMP)
        c.drawCircle(360f, 860f, 160f, p)
        p.shader = null; p.color = 0xFFFFE2B8.toInt(); c.drawCircle(360f, 860f, 34f, p)
        fun ridge(color: Int, base: Float, amp: Float, seed: Int) {
            val path = Path().apply {
                moveTo(0f, h.toFloat()); lineTo(0f, base)
                var x = 0f; var i = seed
                while (x <= w) { lineTo(x, base - amp * (0.5f + 0.5f * kotlin.math.sin(i * 1.7f) * kotlin.math.cos(i * 0.6f))); x += 45f; i++ }
                lineTo(w.toFloat(), h.toFloat()); close()
            }
            p.color = color; c.drawPath(path, p)
        }
        ridge(0xFF4A3358.toInt(), 900f, 120f, 1)
        ridge(0xFF2A2340.toInt(), 960f, 140f, 5)
        ridge(0xFF15132A.toInt(), 1030f, 110f, 9)
        return b
    }

    private fun shore(): Bitmap {
        val w = 540; val h = 1200
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, 700f, intArrayOf(0xFFBFDCEF.toInt(), 0xFFEAF1F2.toInt(), 0xFFF6E8D6.toInt()), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), 700f, p)
        p.shader = LinearGradient(0f, 700f, 0f, 880f, 0xFF7FBCCB.toInt(), 0xFFA9D6DB.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 700f, w.toFloat(), 880f, p)
        p.shader = LinearGradient(0f, 860f, 0f, h.toFloat(), 0xFFF0DFC2.toInt(), 0xFFE3C9A2.toInt(), Shader.TileMode.CLAMP)
        val sand = Path().apply { moveTo(0f, 900f); cubicTo(180f, 860f, 360f, 930f, 540f, 880f); lineTo(540f, 1200f); lineTo(0f, 1200f); close() }
        c.drawPath(sand, p)
        p.shader = null; p.color = 0xFFFFFFFF.toInt(); p.alpha = 150; c.drawCircle(120f, 260f, 46f, p)
        return b
    }

    // ---- Stand-in icons: a colored disc (full icon) and a stroked letter (line mask) ----------

    private fun fakeIcon(label: String, i: Int, size: Int): AppIcon {
        val hue = (i * 47.0) % 360
        val brand = OkLch(0.66, 0.14, hue).toColor()
        val full = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { b ->
            val c = Canvas(b)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = android.graphics.Color.argb(255, (brand.red * 255).toInt(), (brand.green * 255).toInt(), (brand.blue * 255).toInt())
            c.drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), size * 0.3f, size * 0.3f, p)
            p.color = android.graphics.Color.WHITE; p.textSize = size * 0.48f; p.typeface = Typeface.DEFAULT_BOLD; p.textAlign = Paint.Align.CENTER
            c.drawText(label.take(1), size / 2f, size * 0.66f, p)
        }
        val line = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8).also { b ->
            val c = Canvas(b)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = size * 0.045f; color = android.graphics.Color.BLACK }
            val r = size * 0.22f
            when (i % 4) {
                0 -> c.drawCircle(size / 2f, size / 2f, r, p)
                1 -> c.drawRoundRect(size / 2f - r, size / 2f - r, size / 2f + r, size / 2f + r, r * 0.4f, r * 0.4f, p)
                2 -> c.drawPath(Path().apply { moveTo(size / 2f, size / 2f - r); lineTo(size / 2f + r, size / 2f + r * 0.8f); lineTo(size / 2f - r, size / 2f + r * 0.8f); close() }, p)
                else -> { c.drawCircle(size / 2f, size / 2f, r, p); c.drawCircle(size / 2f, size / 2f, r * 0.35f, p.apply { style = Paint.Style.FILL }) }
            }
        }
        return AppIcon(full.asImageBitmap(), line.asImageBitmap(), true, brand, app.atmos.data.IconCache.haloOf(line))
    }

    @Test fun mindfulPause() {
        val c = setUp(dusk(), ClockMode.Balanced)
        val app = compose.activity.atmos
        val yt = app.apps.apps.value.first { it.label == "YouTube" }
        app.settings.update { it.copy(pauseApps = setOf(yt.key)) }
        compose.runOnUiThread { c.launch(yt, null) }
        compose.mainClock.advanceTimeBy(1800)
        compose.waitForIdle()
        shot("18_mindful_pause")
        app.settings.update { it.copy(pauseApps = emptySet()) }
    }

    @Test fun askAtmos() {
        val c = setUp(shore(), ClockMode.Balanced)
        val ai = compose.activity.atmos.ai
        ai.providerOverride = app.atmos.ai.AiRouter.Provider.OnDevice
        compose.runOnUiThread { c.open() }
        compose.mainClock.advanceTimeBy(1500)
        compose.runOnUiThread { c.query = "remind me to call mom at 7pm" }
        compose.waitForIdle()
        shot("19_ask_atmos")
        ai.providerOverride = null
    }

    // ---- Phase 7: scene faces -----------------------------------------------------------------

    @Test fun faceMonolith() { setUp(rockDusk(), ClockMode.Expressive, subject = ::rock, sceneLabels = listOf("Rock", "Mountain")); shot("20_face_monolith_auto") }
    @Test fun faceGlass() { setUp(lighthouseDusk(), ClockMode.Balanced, subject = ::lighthouse, face = "Glass"); shot("21_face_glass") }
    @Test fun faceWater() {
        // Continuous flow never idles; the screenshot uses the settled surface.
        compose.activity.atmos.settings.update { it.copy(waterFlow = false, waterMotion = false) }
        setUp(shore(), ClockMode.Expressive, scene = true, sceneLabels = listOf("Sea", "Beach"), face = "Water"); shot("22_face_water")
    }
    @Test fun faceLane() { setUp(road(), ClockMode.Expressive, scene = true, sceneLabels = listOf("Road", "Asphalt")); shot("23_face_lane_auto") }
    @Test fun facePerspectiveWithoutRoad() {
        setUp(lighthouseDusk(), ClockMode.Balanced, subject = ::lighthouse, face = "Lane")
        shot("23b_face_perspective_no_road")
    }
    @Test fun faceBoard() { setUp(dusk(), ClockMode.Balanced, scene = true, face = "Board"); shot("24_face_board") }
    @Test fun faceNeon() { setUp(night(), ClockMode.Expressive, scene = true, sceneLabels = listOf("Night", "City")); shot("25_face_neon_auto") }
    @Test fun faceCloud() { setUp(shore(), ClockMode.Balanced, scene = true, face = "Cloud"); shot("26_face_cloud") }
    @Test fun faceOutline() { setUp(lighthouseDusk(), ClockMode.Expressive, subject = ::lighthouse, face = "Outline"); shot("27_face_outline_depth") }
    @Test fun facePosterSubtle() { setUp(lighthouseDusk(), ClockMode.Subtle, subject = ::lighthouse, face = "Poster"); shot("28_face_poster_subtle_depth") }

    @Test fun clockEditor() {
        val c = setUp(lighthouseDusk(), ClockMode.Expressive, subject = ::lighthouse)
        val app = compose.activity.atmos
        compose.runOnUiThread {
            c.editClock(app.wallpapers.scene.value!!.let { sc ->
                ClockSetup(sc, sc.profile, ClockFace.Poster, ClockFace.Poster, ClockMode.Expressive,
                    ClockPlacement(0.1f, 0f, true, 1f, null), app.palette.palette.value, null, app.wallpapers.depthStatus.value)
            })
        }
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        shot("29_clock_editor")
        compose.onNodeWithText("Layer", substring = false).performClick()
        compose.onNodeWithText("Front", substring = false).performClick()
        compose.onNodeWithText("Done", substring = false).performClick()
        compose.waitForIdle()
        val saved = compose.runOnIdle { app.clockTweaks.tweakFor(app.wallpapers.scene.value?.profile).layer }
        org.junit.Assert.assertEquals(ClockLayer.Front, saved)
    }

    @Test fun sceneAnchorLocksATappedPhotoEvenWithoutTheOptionalDepthModel() {
        val c = setUp(lighthouseDusk(), ClockMode.Balanced, subject = ::lighthouse)
        val app = compose.activity.atmos
        val sc = app.wallpapers.scene.value!!
        val setup = ClockSetup(sc, sc.profile, ClockFace.Poster, ClockFace.Poster, ClockMode.Balanced,
            ClockPlacement(0.15f, 0.1f, false, 1f, null), app.palette.palette.value, null, app.wallpapers.depthStatus.value)
        compose.runOnUiThread { c.editClock(setup) }
        compose.onNodeWithText("Size & position").performClick()
        compose.onNodeWithText("Pick scene anchor").performClick()
        compose.onRoot().performTouchInput { click(Offset(width * 0.62f, height * 0.30f)) }
        val preview = compose.runOnIdle { c.clockEdit?.sceneAnchor }
        org.junit.Assert.assertNotNull(preview)
        org.junit.Assert.assertEquals(0.62f, preview!!.u, 0.035f)
        org.junit.Assert.assertEquals(0.30f, preview.v, 0.035f)
        compose.onNodeWithText("Done", substring = false).performClick()
        org.junit.Assert.assertEquals(preview, compose.runOnIdle { app.clockTweaks.tweakFor(sc.profile).sceneAnchor })
    }

    @Test fun studioExposesGlassManualContrast() {
        val c = setUp(lighthouseDusk(), ClockMode.Balanced, subject = ::lighthouse, face = "Glass")
        val app = compose.activity.atmos
        val sc = app.wallpapers.scene.value!!
        val setup = ClockSetup(sc, sc.profile, ClockFace.Glass, ClockFace.Poster, ClockMode.Balanced,
            ClockPlacement(0.1f, 0f, false, 1f, null), app.palette.palette.value, null, app.wallpapers.depthStatus.value)
        compose.runOnUiThread { c.editClock(setup) }
        compose.onNodeWithText("Finish", substring = false).performClick()
        compose.onNodeWithText("Edge contrast", substring = false).assertDoesNotExist()
        compose.onNodeWithText("Auto contrast", substring = false).performClick()
        compose.onNodeWithText("Edge contrast", substring = false).assertExists()
        compose.onNodeWithText("Done", substring = false).performClick()
        org.junit.Assert.assertFalse(compose.runOnIdle {
            val store = GlassClockSettings.of(compose.activity)
            store.forPhoto(sc.profile.id, store.look.value).autoContrast
        })
    }

    @Test fun explicitAutoFaceAndCanceledResetPreserveGlobalFace() {
        val c = setUp(lighthouseDusk(), ClockMode.Expressive, subject = ::lighthouse, face = "Glass")
        val app = compose.activity.atmos
        val sc = app.wallpapers.scene.value!!
        val setup = ClockSetup(sc, sc.profile, ClockFace.Glass, ClockFace.Poster, ClockMode.Expressive,
            ClockPlacement(0.1f, 0f, false, 1f, null), app.palette.palette.value, null, app.wallpapers.depthStatus.value)
        compose.runOnUiThread { c.editClock(setup) }
        compose.onNodeWithText("Use default").assertExists()
        compose.onNodeWithText("Auto ·", substring = true).performClick()
        compose.onNodeWithText("Done", substring = false).performClick()
        compose.runOnIdle {
            org.junit.Assert.assertEquals("Auto", app.clockTweaks.tweakFor(sc.profile).face)
            org.junit.Assert.assertEquals("Glass", app.settings.settings.value.clockFace)
        }
        compose.runOnUiThread {
            c.editClock(setup)
            c.resetClockEdit()
            c.cancelClockEdit()
        }
        compose.runOnIdle {
            org.junit.Assert.assertEquals("Auto", app.clockTweaks.tweakFor(sc.profile).face)
            org.junit.Assert.assertEquals("Glass", app.settings.settings.value.clockFace)
        }
    }

    @Test fun manualClockCoordinatesStayOnTheirWallpaper() {
        setUp(lighthouseDusk(), ClockMode.Balanced, subject = ::lighthouse)
        val app = compose.activity.atmos
        val source = app.wallpapers.scene.value!!.profile
        val other = source.copy(id = source.id + "-another-photo")
        compose.runOnIdle {
            app.clockTweaks.apply(source) { it.copy(x = 0.74f, y = 0.36f, styleVariant = 2) }
            org.junit.Assert.assertNull(app.clockTweaks.tweakFor(other).xBias)
            org.junit.Assert.assertNull(app.clockTweaks.tweakFor(other).y)
            org.junit.Assert.assertEquals(0.74f, app.clockTweaks.tweakFor(source).xBias!!, 0.0001f)
            org.junit.Assert.assertFalse(app.clockTweaks.export().has("l"))
            val reopened = ClockCorrections(compose.activity)
            org.junit.Assert.assertEquals(2, reopened.tweakFor(source).styleVariant)
            org.junit.Assert.assertEquals(0, reopened.tweakFor(other).styleVariant)
        }
    }

    @Test fun faceCutout() { setUp(lighthouseDusk(), ClockMode.Expressive, scene = true, face = "Window"); shot("35_face_cutout") }

    @Test fun splitAroundSubject() {
        setUp(lighthouseDusk(), ClockMode.Expressive, subject = ::lighthouse, face = "Poster")
        val app = compose.activity.atmos
        compose.runOnUiThread { app.clockTweaks.apply(app.wallpapers.scene.value?.profile) { it.copy(split = true) } }
        // The plan is made off the main thread: give it real time, then let the UI settle.
        repeat(6) { Thread.sleep(700); compose.mainClock.advanceTimeBy(500); compose.waitForIdle() }
        val hours = compose.onNodeWithTag("clock-hours", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val minutes = compose.onNodeWithTag("clock-minutes", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val glance = compose.onNodeWithTag("home-glance", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue("Date and glance must not overlap the split digits", glance.top >= maxOf(hours.bottom, minutes.bottom) - 1f)
        shot("36_split_around_subject")
    }

    @Test fun depthBlurBackground() {
        setUp(rockDusk(), ClockMode.Expressive, subject = ::rock)
        compose.runOnUiThread { compose.activity.atmos.settings.update { it.copy(depthBlur = true) } }
        compose.mainClock.advanceTimeBy(1500)
        compose.waitForIdle()
        shot("37_depth_blur_background")
    }

    @Test fun faceLaneLeaning() { setUp(leaningRoad(), ClockMode.Expressive, scene = true, sceneLabels = listOf("Road", "Highway")); shot("30_face_lane_leaning") }

    @Test fun clockRight() {
        setUp(dusk(), ClockMode.Balanced, scene = true, face = "Poster")
        val app = compose.activity.atmos
        compose.runOnUiThread { app.clockTweaks.apply(app.wallpapers.scene.value?.profile) { it.copy(x = 1f, y = 0.3f, scale = 1.3f) } }
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()
        shot("31_clock_right")
    }

    @Test fun drawerCategories() {
        val c = setUp(dusk(), ClockMode.Balanced)
        compose.runOnUiThread { compose.activity.atmos.settings.update { it.copy(drawerCategorized = true) }; c.open() }
        compose.mainClock.advanceTimeBy(1500)
        compose.waitForIdle()
        shot("32_drawer_categories")
    }

    @Test fun searchSuggestions() {
        val c = setUp(dusk(), ClockMode.Balanced)
        compose.runOnUiThread { c.open() }
        compose.mainClock.advanceTimeBy(1500)
        compose.waitForIdle()
        compose.onNode(androidx.compose.ui.test.hasSetTextAction() and androidx.compose.ui.test.hasImeAction(androidx.compose.ui.text.input.ImeAction.Go)).performClick()
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()
        compose.onNodeWithText("Recent searches").assertDoesNotExist()
        shot("33_search_suggestions")
    }

    @Test fun stationEditor() {
        stationData()
        val c = setUp(lighthouseDusk(), ClockMode.Balanced, subject = ::lighthouse)
        compose.runOnUiThread { c.openStation() }
        compose.mainClock.advanceTimeBy(1500)
        compose.waitForIdle()
        // Edit now lives at the end of the Station (no title bar).
        compose.onNodeWithTag("station").performScrollToNode(androidx.compose.ui.test.hasText("Edit Station"))
        compose.onNodeWithText("Edit Station").performClick()
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
        compose.onNodeWithTag("station").performScrollToIndex(1)
        compose.waitForIdle()
        shot("34_station_editor")
    }

    /** A road that runs off to the right, with a yellow centre line. */
    private fun leaningRoad(): Bitmap {
        val w = 540; val h = 1200
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, 480f, 0xFF7FA8D6.toInt(), 0xFFE9CFAF.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), 480f, p)
        p.shader = LinearGradient(0f, 480f, 0f, h.toFloat(), 0xFFB79C6E.toInt(), 0xFF7D6A45.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 480f, w.toFloat(), h.toFloat(), p)
        p.shader = LinearGradient(0f, 480f, 0f, h.toFloat(), 0xFF5F5E5C.toInt(), 0xFF34332F.toInt(), Shader.TileMode.CLAMP)
        c.drawPath(Path().apply { moveTo(392f, 480f); lineTo(412f, 480f); lineTo(w + 120f, h.toFloat()); lineTo(-200f, h.toFloat()); close() }, p)
        p.shader = null; p.color = 0xFFE8B93A.toInt(); p.strokeWidth = 7f
        for (i in 0 until 9) { val t0 = i / 9f; val t1 = t0 + 0.05f + i * 0.004f
            c.drawLine(402f + (w / 2f - 40f - 402f) * t0 * t0, 480f + (h - 480f) * t0 * t0, 402f + (w / 2f - 40f - 402f) * t1 * t1, 480f + (h - 480f) * t1 * t1, p) }
        return b
    }

    private fun road(): Bitmap {
        val w = 540; val h = 1200
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, 520f, 0xFF9CC3E4.toInt(), 0xFFF2D7B8.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), 520f, p)
        p.shader = LinearGradient(0f, 520f, 0f, h.toFloat(), 0xFF6E6A66.toInt(), 0xFF3B3936.toInt(), Shader.TileMode.CLAMP)
        c.drawPath(Path().apply { moveTo(250f, 520f); lineTo(290f, 520f); lineTo(w + 260f, h.toFloat()); lineTo(-260f, h.toFloat()); close() }, p)
        p.shader = LinearGradient(0f, 520f, 0f, h.toFloat(), 0xFF8FA66B.toInt(), 0xFF56693C.toInt(), Shader.TileMode.CLAMP)
        c.drawPath(Path().apply { moveTo(0f, 520f); lineTo(250f, 520f); lineTo(-260f, h.toFloat()); lineTo(0f, h.toFloat()); close() }, p)
        c.drawPath(Path().apply { moveTo(290f, 520f); lineTo(w.toFloat(), 520f); lineTo(w.toFloat(), h.toFloat()); lineTo(w + 260f, h.toFloat()); close() }, p)
        p.shader = null; p.color = 0xFFF1E9D4.toInt(); p.strokeWidth = 6f
        for (i in 0 until 8) { val y0 = 540f + i * i * 11f; val y1 = y0 + 8f + i * 6f; c.drawLine(270f, y0, 270f, y1, p) }
        return b
    }

    private fun night(): Bitmap {
        val w = 540; val h = 1200
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF070A1A.toInt(), 0xFF1B1030.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        val rnd = java.util.Random(3)
        for (i in 0 until 14) {
            val bw = 30f + rnd.nextInt(50); val bh = 220f + rnd.nextInt(420); val x = i * 40f - 10f
            p.color = 0xFF0E1124.toInt(); c.drawRect(x, h - bh, x + bw, h.toFloat(), p)
            p.color = if (i % 2 == 0) 0xFFFFC46B.toInt() else 0xFF7FD6FF.toInt()
            for (k in 0 until 10) c.drawRect(x + 6f + (k % 3) * 8f, h - bh + 20f + k * 28f, x + 10f + (k % 3) * 8f, h - bh + 26f + k * 28f, p)
        }
        return b
    }
}
