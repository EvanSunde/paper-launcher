package app.atmos

import app.atmos.data.IconBaseStyle
import app.atmos.data.IconInkStyle
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.Image
import android.content.Intent
import android.app.role.RoleManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.text.font.FontWeight
import app.atmos.core.color.AtmosPalette
import app.atmos.core.color.surfaceColors
import app.atmos.core.color.stationSurfaceColors
import app.atmos.data.SurfaceTone
import androidx.compose.ui.graphics.lerp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.atmos.data.ClockMode
import app.atmos.data.DockAlignment
import app.atmos.data.DrawerTintMode
import app.atmos.data.DrawerSpacing
import app.atmos.data.DEFAULT_DOCK_ICON_DP
import app.atmos.data.DEFAULT_DRAWER_COLOR
import app.atmos.data.DEFAULT_DRAWER_TINT
import app.atmos.data.parseDrawerTintHex
import app.atmos.data.MAX_PREDICTED_DOCK_APPS
import app.atmos.data.GlowSource
import app.atmos.data.IconStyle
import app.atmos.data.Moods
import app.atmos.data.UsageAccess
import app.atmos.notify.NeedsSensitivity
import app.atmos.ui.theme.Flex
import app.atmos.wallpaper.ColorPolicy
import app.atmos.wallpaper.Order
import app.atmos.wallpaper.Playlist
import app.atmos.wallpaper.Rotation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.roundToInt

class SettingsActivity : ComponentActivity() {
    private var isDefault by mutableStateOf(false)
    private var message by mutableStateOf<String?>(null)
    private val requestRole = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refreshDefault() }
    private val exporter = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@registerForActivityResult
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { contentResolver.openOutputStream(uri)?.use { it.write(Backup.export(this@SettingsActivity).toString(2).toByteArray()) } }
                .onSuccess { message = "Backup saved." }.onFailure { message = "Could not save the backup." }
        }
    }
    private val importer = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@registerForActivityResult
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { contentResolver.openInputStream(uri)?.use { Backup.import(this@SettingsActivity, JSONObject(it.readBytes().decodeToString())) } }
                .onSuccess { message = "Backup restored." }.onFailure { message = "That file is not an Atmos backup." }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        refreshDefault()
        setContent {
            val palette by atmos.palette.palette.collectAsStateWithLifecycle()
            val photo by atmos.wallpapers.scene.collectAsStateWithLifecycle()
            val wallpaper = photo?.takeIf { atmos.wallpapers.isActive() }?.let { AtmosPalette.from(it.colors) } ?: palette
            val material = remember(wallpaper) { surfaceColors(wallpaper, SurfaceTone.Wallpaper, 1f) }
            val ink = material.palette
            val base = material.veil.copy(alpha = 1f)
            val card = lerp(base, ink.onGlass, if (ink.isLight) 0.045f else 0.07f)
            val scheme = if (ink.isLight) lightColorScheme() else darkColorScheme()
            MaterialTheme(colorScheme = scheme.copy(
                background = base, onBackground = ink.onGlass, surface = base,
                surfaceContainer = card, surfaceContainerHigh = lerp(base, ink.onGlass, 0.10f),
                surfaceVariant = card, primary = ink.accent, onPrimary = base,
                onSurface = ink.onGlass, onSurfaceVariant = ink.onGlassMuted,
                primaryContainer = lerp(card, ink.accent, 0.13f), onPrimaryContainer = ink.onGlass,
                secondaryContainer = lerp(card, ink.accentAlt, 0.12f), onSecondaryContainer = ink.onGlass,
                tertiary = ink.accentAlt, outline = ink.onGlassMuted, outlineVariant = lerp(card, ink.onGlass, 0.18f),
            )) { Surface(Modifier.fillMaxSize()) { SettingsScreen(wallpaper) } }
        }
    }

    override fun onResume() { super.onResume(); refreshDefault() }

    private fun refreshDefault() {
        isDefault = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
    }

    /** Settings, grouped: a short list of categories, each opening its own page. */
    private enum class Page(val title: String, val blurb: String, val mark: String) {
        Clock("Clock Studio", "Edit and preview on your actual wallpaper", "◷"),
        Wallpaper("Wallpaper & Spatial", "Photos, theme colors, depth and parallax", "▧"),
        Spatial("Spatial depth", "3D motion, layers and depth-guided clock", "◈"),
        Look("Icons & Glass", "Wallpaper-colored symbols, icon bases and menus", "✦"),
        Effects("Glass & effects", "Frosted panes, icon lenses, background, water and glass clock", "❖"),
        Motion("Motion & accessibility", "Drawer timing, animation speed and visibility", "〰"),
        Home("Home & Dock", "Suggestions, dock and gestures", "⌂"),
        Drawer("Drawer & Search", "Frost, icon lenses, tint and layout", "▦"),
        Surfaces("Station", "Layout, contrast and album-art tint", "◫"),
        Notifications("Notifications", "Needs you and VIPs", "♢"),
        Ai("AI", "On-device or your own provider", "◇"),
        Privacy("Privacy and data", "Learning, export and restore", "◉"),
    }

    private data class SettingMatch(val title: String, val page: Page, val section: String?, val terms: String)

    private val targets = listOf(
        SettingMatch("Clock face and size", Page.Clock, null, "font typeface digits resize submerged style editor live preview"),
        SettingMatch("Perspective wrap", Page.Clock, "Defaults", "scene wrapping curvature tilt depth angle lane road flat"),
        SettingMatch("Clock color", Page.Clock, "Defaults", "ink tint neutral pigment"),
        SettingMatch("Liquid Glass clock", Page.Clock, null, "reflection refraction lens bend wallpaper sheen lit edge contrast bleed fill frosted occlusion finish"),
        SettingMatch("Submerged clock", Page.Clock, null, "water ripple motion gloss reflective dye density lens refraction aquarium waterline finish"),
        SettingMatch("Spatial wallpaper depth", Page.Spatial, "Depth Anything", "depth anything parallax foreground model layers geometry"),
        SettingMatch("Window perspective", Page.Spatial, "Camera motion", "window camera tilt depth parallax"),
        SettingMatch("Depth focus in the drawer", Page.Spatial, "Drawer focus", "drawer selective focus defocus blur near far foreground distance"),
        SettingMatch("Blur behind the subject", Page.Spatial, "Wallpaper layering", "background fog blur portrait foreground subject wallpaper"),
        SettingMatch("Split hours and minutes", Page.Clock, "Composition", "split clock two parts digits placement"),
        SettingMatch("Wallpaper playlists", Page.Wallpaper, "Playlists", "folder album local photos slideshow rotation images"),
        SettingMatch("Wallpaper location", Page.Wallpaper, "Show Atmos wallpapers on", "Home only lock screen wallpaper"),
        SettingMatch("Icons and glow", Page.Look, "Icons", "icon style color pack ring luminous"),
        SettingMatch("Frosted glass panes", Page.Effects, "Frosted glass", "frost blur darkness clarity vibrancy grain edge light drawer station dock cards auto manual"),
        SettingMatch("Icon glass lens", Page.Effects, "Icon glass", "bead lens refraction frost rim tint icon glass glow diffusion symbol size"),
        SettingMatch("Icon pack", Page.Effects, "Icon glass", "icon pack lawnicons arcticons adw nova third party line"),
        SettingMatch("Background effect", Page.Effects, "Background", "blur dim zoom behind drawer station wallpaper focus"),
        SettingMatch("Glass clock and water", Page.Effects, "Clock glass and water", "liquid glass frosted clear finish submerged water flow motion slosh"),
        SettingMatch("Widget card background", Page.Effects, "Station and widgets", "widget card glass tinted none background"),
        SettingMatch("Dock position and size", Page.Home, "Dock", "alignment center right maximum apps adaptive dock icon mis tap suggestions"),
        SettingMatch("Dock icon glass", Page.Look, "Dock icons", "frosted dock icons glass tint sheen reflection opacity strength no base wallpaper color"),
        SettingMatch("Date and status placement", Page.Home, "Date and status", "battery headphones sound notification chips glance center bottom date"),
        SettingMatch("Home gestures", Page.Home, "Gestures", "double tap swipe pinch shortcuts"),
        SettingMatch("Drawer tint and glass", Page.Drawer, "Appearance", "transparent solid custom color background hex frosted wallpaper"),
        SettingMatch("Drawer icon glass", Page.Look, "Drawer icons", "frosted drawer icons sheen reflection strength no base wallpaper color"),
        SettingMatch("Drawer icon size and spacing", Page.Drawer, "Layout", "larger bigger comfortable compact grid size icon labels rows density"),
        SettingMatch("Drawer layout and suggestions", Page.Drawer, "Layout", "grid list number categories sort next up labels"),
        SettingMatch("Drawer keyboard and clipboard", Page.Drawer, "Search", "auto keyboard open typing paste clipboard"),
        SettingMatch("Station appearance", Page.Surfaces, "Backdrop", "color contrast wallpaper tint readable panel frosted"),
        SettingMatch("Station media tint", Page.Surfaces, "Media", "album art poster player color playing now"),
        SettingMatch("Long-press menu appearance", Page.Look, "Press and hold", "color contrast popup wallpaper tint shortcuts context menu"),
        SettingMatch("App and drawer animations", Page.Motion, "Transitions", "opening closing gesture speed adaptive settle reduce motion animation"),
        SettingMatch("Hidden apps", Page.Drawer, "Apps", "hide unhide never suggest exclude"),
        SettingMatch("Notification priority", Page.Notifications, "Needs you", "notification VIP important apps alerts"),
        SettingMatch("AI and providers", Page.Ai, null, "assistant on device local claude key"),
        SettingMatch("Privacy and backups", Page.Privacy, null, "export import erase reset learning privacy data backup restore"),
    )

    private val sectionTarget = compositionLocalOf<String?> { null }

    private fun matches(query: String): List<SettingMatch> {
        val words = query.lowercase().trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return targets.filter { target ->
            val text = "${target.title} ${target.page.title} ${target.terms}".lowercase()
            words.all { it in text }
        }.sortedByDescending { target -> words.count { it in target.title.lowercase() } }
    }

    @Composable
    private fun SettingsScreen(wallpaper: AtmosPalette) {
        val gesturesShortcut = intent.getStringExtra("section") == "gestures"
        var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(if (gesturesShortcut) Page.Home.name else null) }
        var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
        var anchor by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(if (gesturesShortcut) "Gestures" else null) }
        val pg = Page.entries.firstOrNull { it.name == page }
        val focus = LocalFocusManager.current
        fun go(destination: Page, section: String? = null) {
            focus.clearFocus()
            query = ""
            anchor = section
            page = destination.name
        }
        androidx.activity.compose.BackHandler(enabled = pg != null || query.isNotEmpty()) {
            focus.clearFocus()
            if (query.isNotEmpty()) query = "" else { page = null; anchor = null }
        }
        Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    if (pg != null) {
                        TextButton(onClick = { focus.clearFocus(); page = null; query = ""; anchor = null }) { Text("‹  Settings") }
                        if (query.isBlank()) {
                            Text(pg.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                            Text(pg.blurb, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        }
                    } else {
                        Text("Paper / Preferences", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                        Text("Settings", Modifier.padding(top = 2.dp, bottom = 12.dp),
                            style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        label = { Text("Find a setting") }, singleLine = true, shape = RoundedCornerShape(22.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                        trailingIcon = if (query.isNotEmpty()) ({ TextButton(onClick = { query = "" }) { Text("Clear") } }) else null,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            key(page, anchor, query.isNotBlank()) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    if (query.isNotBlank()) {
                        val found = remember(query) { matches(query) }
                        Text(if (found.isEmpty()) "No matching settings" else "Search results", style = MaterialTheme.typography.titleLarge)
                        if (found.isEmpty()) Hint("Try a short term such as dock, gestures, spatial, or wallpaper.")
                        found.forEach { result ->
                            NavigationRow(result.title, result.page.title) { go(result.page, result.section) }
                        }
                    } else if (pg == null) {
                        Overview { go(it) }
                    } else {
                        CompositionLocalProvider(sectionTarget provides anchor) {
                            when (pg) {
                                Page.Clock -> ClockPage(wallpaper)
                                Page.Wallpaper -> WallpaperPage { go(Page.Spatial) }
                                Page.Spatial -> SpatialPage()
                                Page.Surfaces -> SurfacesPage(wallpaper)
                                Page.Look -> LookPage()
                                Page.Effects -> EffectsPage()
                                Page.Motion -> MotionPage()
                                Page.Home -> HomePage()
                                Page.Drawer -> DrawerPage()
                                Page.Notifications -> NotificationsPage()
                                Page.Ai -> AiSettings()
                                Page.Privacy -> WhatItKnows()
                            }
                        }
                    }
                    Spacer(Modifier.height(28.dp))
                }
            }
        }
    }

    @Composable
    private fun NavigationRow(title: String, subtitle: String, mark: String = "·", open: () -> Unit) {
        Surface(onClick = open, shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.heightIn(min = 66.dp).padding(horizontal = 13.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center) {
                    Text(mark, color = MaterialTheme.colorScheme.primary, fontSize = 20.sp)
                }
                Spacer(Modifier.size(13.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                Text("›", Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.primary, fontSize = 22.sp)
            }
        }
    }

    @Composable
    private fun Overview(open: (Page) -> Unit) {
        message?.let { Text(it, color = MaterialTheme.colorScheme.tertiary) }
        if (!isDefault) {
            Button(onClick = { requestRole.launch(getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_HOME)) },
                modifier = Modifier.fillMaxWidth()) { Text("Make Paper Preview your home app") }
        }
        if (!atmos.wallpapers.isActive()) OutlinedButton(onClick = { open(Page.Wallpaper) }, modifier = Modifier.fillMaxWidth()) { Text("Turn on Atmos wallpapers") }
        listOf(
            "Launcher" to listOf(Page.Home, Page.Drawer, Page.Surfaces),
            "Customize" to listOf(Page.Clock, Page.Wallpaper, Page.Effects, Page.Look, Page.Motion),
            "Notifications and data" to listOf(Page.Notifications, Page.Ai, Page.Privacy),
        ).forEach { (group, entries) ->
            Section(group)
            entries.forEach { p -> NavigationRow(p.title, p.blurb, p.mark) { open(p) } }
        }
        val version = remember { runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() }
        version?.let { Hint("Paper Preview · $it") }
    }

    @Composable
    private fun ClockPage(wallpaper: AtmosPalette) {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        val scene by atmos.wallpapers.scene.collectAsStateWithLifecycle()
        val sample = scene.takeIf { atmos.wallpapers.isActive() }?.bitmap
        val photo = remember(sample) { sample?.asImageBitmap() }
        val shape = RoundedCornerShape(24.dp)
        Box(Modifier.fillMaxWidth().height(158.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            photo?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x33070712), Color(0xB8070712)))))
            Column(Modifier.align(Alignment.BottomStart).padding(17.dp)) {
                Text("Preview on Home", color = Color.White, style = MaterialTheme.typography.titleLarge)
                Text("Your wallpaper, actual clock and live controls.", color = Color(0xFFE5E7EE),
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
        Button(onClick = {
            startActivity(Intent(this@SettingsActivity, LauncherActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("app.atmos.EDIT_CLOCK", true))
        }, modifier = Modifier.fillMaxWidth()) { Text("Open live clock editor") }
        Hint("Change a face, size, layer, reflection or waterline on Home. Save for this photo or set a default.")
        Section("Defaults")
        Choice("Default clock size", ClockMode.entries, s.clockMode, { it.name }) { v -> store.update { it.copy(clockMode = v) } }
        Choice("Default face", listOf("Auto") + app.atmos.ui.clock.ClockFace.entries.map { it.name }, s.clockFace,
            { n -> app.atmos.ui.clock.ClockFace.parse(n)?.label ?: "Auto (fits the wallpaper)" }) { v -> store.update { it.copy(clockFace = v) } }
        TuningSlider("Perspective wrap", s.clockPerspectiveStrength, 0f..1f, 19, { "${(it * 100).roundToInt()}%" }) { v ->
            store.update { it.copy(clockPerspectiveStrength = v) }
        }
        TuningSlider("Wallpaper tint in digits", s.clockInkTint, 0f..1f, 19, { "${(it * 100).roundToInt()}%" }) { v ->
            store.update { it.copy(clockInkTint = v) }
        }
        Section("Composition")
        Toggle("Split hours and minutes around the subject", s.splitClock) { v -> store.update { it.copy(splitClock = v) } }
        Toggle("Allow diagonal placement", s.splitAnywhere, enabled = s.splitClock) { v -> store.update { it.copy(splitAnywhere = v) } }
    }

    @Composable
    private fun SpatialPage() {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        val spatial = atmos.wallpapers.spatial
        val spatialInstalled by spatial.installed.collectAsStateWithLifecycle()
        val spatialEnabled by spatial.enabled.collectAsStateWithLifecycle()
        val spatialStatus by spatial.status.collectAsStateWithLifecycle()
        val spatialPrefs by spatial.preferences.collectAsStateWithLifecycle()
        val spatialResult by spatial.result.collectAsStateWithLifecycle()
        Section("Depth Anything")
        Hint("Optional 27.73 MB model. Paper estimates relative depth on your phone, once per photo and crop. Photos are never uploaded.")
        if (spatialInstalled) {
            Toggle("Spatial wallpaper depth", spatialEnabled) { spatial.enable(it) }
            if (spatialEnabled) {
                Section("Camera motion")
                Choice("Camera style", app.atmos.wallpaper.SpatialCamera.entries, spatialPrefs.camera, { it.label }) {
                    value -> spatial.tune { it.copy(camera = value) }
                }
                Choice("Spatial movement", app.atmos.wallpaper.SpatialStrength.entries, spatialPrefs.strength, { it.label }) {
                    value -> spatial.tune { it.copy(strength = value) }
                }
                Hint("Window perspective gives foreground and distant scenery different motion. It limits travel near the picture edges.")
                Section("Clock depth")
                Toggle("Use depth to fit the clock", spatialPrefs.adaptiveClock) {
                    value -> spatial.tune { it.copy(adaptiveClock = value) }
                }
                Toggle("Protect the main subject", spatialPrefs.protectClockSubject, enabled = spatialPrefs.adaptiveClock) { value ->
                    spatial.tune { it.copy(protectClockSubject = value) }
                }
                Toggle("Allow foreground overlap in Auto", spatialPrefs.spatialClockOverlap) { value ->
                    spatial.tune { it.copy(spatialClockOverlap = value) }
                }
                Toggle("Let Perspective follow the surface", spatialPrefs.spatialClockPerspective) { value ->
                    spatial.tune { it.copy(spatialClockPerspective = value) }
                }
                Choice("Foreground in front of the clock", app.atmos.wallpaper.SpatialClockMask.entries,
                    spatialPrefs.clockMask, { it.label }) { value -> spatial.tune { it.copy(clockMask = value) } }
                if (spatialPrefs.clockMask == app.atmos.wallpaper.SpatialClockMask.DepthOnly) {
                    Hint("Depth Anything estimates distance, not object outlines. Paper leaves digits unobstructed when it can’t find a distinct foreground.")
                    if (spatialResult?.clockMask == app.atmos.wallpaper.SpatialClockMask.DepthOnly && spatialResult?.foreground == null)
                        Hint("No clear foreground in this photo. Spatial motion still works.")
                }
                Section("Drawer focus")
                Toggle("Use depth focus in the drawer", spatialPrefs.drawerFocus) {
                    value -> spatial.tune { it.copy(drawerFocus = value) }
                }
                if (spatialPrefs.drawerFocus) {
                    Choice("Keep in focus", app.atmos.wallpaper.FocusPlane.entries, spatialPrefs.drawerFocusPlane, { it.label }) {
                        value -> spatial.tune { it.copy(drawerFocusPlane = value) }
                    }
                    TuningSlider("Focus strength", spatialPrefs.drawerFocusStrength, 0f..1f, 19,
                        { "${(it * 100).roundToInt()}%" }) { value -> spatial.tune { it.copy(drawerFocusStrength = value) } }
                    Hint("With a Paper wallpaper and drawer frosting on, the chosen depth keeps more detail. It doesn’t blur Home or rerun the model.")
                }
            }
        } else {
            OutlinedButton(onClick = { spatial.downloadAndEnable() },
                enabled = spatialStatus != app.atmos.wallpaper.SpatialDepth.Status.Downloading) {
                Text("Download model and enable")
            }
        }
        Hint(spatialStatus.label)
        Hint("Cached depth helps Paper find readable open space. Your manual position and layer still win.")
        Section("Wallpaper layering")
        Toggle("Subject steps in front of the clock", s.depthEffect) { v -> store.update { it.copy(depthEffect = v) } }
        Toggle("Blur behind the subject", s.depthBlur, enabled = s.depthEffect) { v -> store.update { it.copy(depthBlur = v) } }
        Toggle("Move wallpaper and clock when you tilt", s.tiltParallax) { v -> store.update { it.copy(tiltParallax = v) } }
    }

    @Composable
    private fun SurfacesPage(wallpaper: AtmosPalette) {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        Section("Cards")
        val station = remember(wallpaper, s.stationSurfaceTone, s.stationGlassDensity) {
            stationSurfaceColors(wallpaper, s.stationSurfaceTone, s.stationGlassDensity)
        }
        SurfacePreview("Station card", "Wallpaper stays visible between cards", station)
        Choice("Station tone", SurfaceTone.entries, s.stationSurfaceTone, { it.label }) { v -> store.update { it.copy(stationSurfaceTone = v) } }
        TuningSlider("Station card backing", s.stationGlassDensity, 0f..1f, 19, { "${(it * 100).roundToInt()}%" }) {
            value -> store.update { it.copy(stationGlassDensity = value) }
        }
        Toggle("One column for Station cards", s.stationSingleColumn) { v -> store.update { it.copy(stationSingleColumn = v) } }
        Section("Media")
        TuningSlider("Album art tint", s.mediaArtTint, 0f..1f, 19, { "${(it * 100).roundToInt()}%" }) {
            value -> store.update { it.copy(mediaArtTint = value) }
        }
        Hint("Album art stays in the thumbnail. Set this to 0% for the regular Station glass.")
    }

    @Composable
    private fun SurfacePreview(title: String, body: String, material: app.atmos.core.color.SurfaceColors) {
        val colors = material.palette
        Surface(shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, colors.glassEdge),
            color = material.veil.copy(alpha = 1f), contentColor = colors.onGlass, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Preview", color = colors.accent, style = MaterialTheme.typography.labelMedium)
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(body, color = colors.onGlassMuted, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    @Composable
    private fun WallpaperPage(openSpatial: () -> Unit) {
        val s by atmos.settings.settings.collectAsStateWithLifecycle()
        val wall by atmos.wallpapers.config.collectAsStateWithLifecycle()
        val systemOn = remember { atmos.wallpapers.systemActive() }
        NavigationRow("Spatial depth", "Depth Anything, layering and wallpaper motion", "◈", openSpatial)
        Section("Show Atmos wallpapers on")
        Choice("Where", listOf(false, true), s.wallpaperHomeOnly, { if (it) "Home screen only" else "Home and lock screen" }) { homeOnly ->
            atmos.settings.update { it.copy(wallpaperHomeOnly = homeOnly) }
            if (!homeOnly && !atmos.wallpapers.systemActive()) runCatching { startActivity(atmos.wallpapers.liveWallpaperIntent()) }
        }
        Hint(
            if (s.wallpaperHomeOnly) "Atmos draws its wallpapers on Home itself. Your lock screen keeps whatever wallpaper you set in the phone's settings" +
                (if (systemOn) " (right now that is still the Atmos live wallpaper: pick another one there for the lock screen)." else ".")
            else if (systemOn) "Atmos is the phone's live wallpaper, on Home and the lock screen." else "Pick Atmos in the wallpaper picker that opens.",
        )
        Section("Changing")
        Choice("Change every", Rotation.entries, wall.rotation, { it.label }) { atmos.wallpapers.setRotation(it) }
        Choice("Order", Order.entries, wall.order, { it.label }) { atmos.wallpapers.setOrder(it) }
        Choice("Update system colors", ColorPolicy.entries, wall.colorPolicy, { it.label }) { atmos.wallpapers.setColorPolicy(it) }
        Toggle("Darker wallpapers at night", wall.nightDarker) { atmos.wallpapers.setNightDarker(it) }
        Section("Playlists")
        Choice("Playlist", wall.playlists, wall.playlists.first { it.id == wall.active }, { it.name }) { atmos.wallpapers.setActivePlaylist(it.id) }
        var smartName by remember { mutableStateOf("") }
        var smartQuery by remember { mutableStateOf("") }
        Text("Smart playlist by description", color = MaterialTheme.colorScheme.onSurface)
        Hint("Uses on-device scene tags. Try \"dark nature\", \"calm sky\", \"no people\", \"colorful\".")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(smartName, { smartName = it }, label = { Text("Name") }, modifier = Modifier.weight(1f), singleLine = true)
            OutlinedTextField(smartQuery, { smartQuery = it }, label = { Text("Description") }, modifier = Modifier.weight(1.4f), singleLine = true)
        }
        TextButton(onClick = {
            if (smartQuery.isNotBlank()) {
                val all = wall.playlists.first { it.id == "main" }
                atmos.wallpapers.upsertPlaylist(Playlist("q" + System.currentTimeMillis(), smartName.ifBlank { smartQuery }, all.folders, all.images, smartQuery))
                smartName = ""; smartQuery = ""
            }
        }) { Text("Create playlist") }
        Section("Sets for situations and moods")
        Hint("Give a playlist a situation or a mood and it takes over then (switching at the next screen-off): calm photos at work, darker ones at wind-down.")
        wall.playlists.filter { it.id != "main" }.forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.name + (p.query.takeIf { it.isNotBlank() }?.let { " (\"$it\")" } ?: ""), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
                TextButton(onClick = { atmos.wallpapers.deletePlaylist(p.id) }) { Text("Delete") }
            }
            val options = atmos.contextEngine.situations + (Moods.builtIn + s.customMoods).map { "mood:" + it.name }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                options.forEach { o ->
                    val on = o in p.whenContexts
                    FilterChip(selected = on, onClick = { atmos.wallpapers.setPlaylistContexts(p.id, if (on) p.whenContexts - o else p.whenContexts + o) },
                        label = { Text(o.removePrefix("mood:").let { if (o.startsWith("mood:")) "$it mood" else it }) })
                }
            }
        }
        KeyList("Never shown wallpapers", wall.banned, emptyMap(), "Allow") { atmos.wallpapers.unban(it) }
    }

    @Composable
    private fun LookPage() {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        Section("Icons")
        Choice("Icon style", IconStyle.entries, s.iconStyle, { it.name }) { v -> store.update { it.copy(iconStyle = v) } }
        Choice("Glow", GlowSource.entries, s.glowSource, { if (it == GlowSource.App) "App color" else it.name }) { v -> store.update { it.copy(glowSource = v) } }
        SliderRow("Glow strength", s.glowIntensity, 0f..1f) { v -> store.update { it.copy(glowIntensity = v) } }
        Section("Dock icons")
        val dock = s.dockIconBaseStyle ?: (if (s.dockIconGlass && s.iconStyle == IconStyle.Line) IconBaseStyle.Frosted else IconBaseStyle.None)
        Choice("Dock icon base", IconBaseStyle.entries, dock, { it.name }) { v -> store.update { it.copy(dockIconBaseStyle = v) } }
        if (dock != IconBaseStyle.None) {
            TuningSlider("Dock icon glass strength", s.dockIconGlassStrength, 0.25f..1.25f, 19,
                { "${(it * 100).roundToInt()}%" }) { v -> store.update { it.copy(dockIconGlassStrength = v) } }
        }
        Choice("Dock icon color", IconInkStyle.entries, s.dockIconInk, { it.name }) { v ->
            store.update { it.copy(dockIconInk = v) }
        }
        Section("Drawer icons")
        val drawer = s.drawerIconBaseStyle ?: (if (s.drawerIconGlass) IconBaseStyle.Lens else IconBaseStyle.None)
        Choice("Drawer icon base", IconBaseStyle.entries, drawer, { it.name }) { v -> store.update { it.copy(drawerIconBaseStyle = v) } }
        if (drawer != IconBaseStyle.None) {
            TuningSlider("Drawer icon glass strength", s.drawerIconGlassStrength, 0.25f..1.25f, 19,
                { "${(it * 100).roundToInt()}%" }) { v -> store.update { it.copy(drawerIconGlassStrength = v) } }
        }
        Choice("Drawer icon color", IconInkStyle.entries, s.drawerIconInk, { it.name }) { v ->
            store.update { it.copy(drawerIconInk = v) }
        }
        if (drawer == IconBaseStyle.Lens) {
            Toggle("Lens contrast backing", s.drawerLensDarkBacking) { v ->
                store.update { it.copy(drawerLensDarkBacking = v) }
            }
        }
        Hint("Icon color applies to Line symbols only; original app artwork stays unchanged. Lens can keep the glass without a dark fill.")
        Section("Press and hold")
        Choice("Menu text and glass tone", SurfaceTone.entries, s.menuSurfaceTone, { it.label }) { v -> store.update { it.copy(menuSurfaceTone = v) } }
        TuningSlider("Backing behind menu labels", s.menuGlassDensity, 0f..1f, 19, { "${(it * 100).roundToInt()}%" }) {
            value -> store.update { it.copy(menuGlassDensity = value) }
        }
        Hint("The menu uses one tint per wallpaper. This adjusts support under the labels, not the glass itself.")
        Section("Mood")
        Choice("Mood", Moods.builtIn.map { it.name } + s.customMoods.map { it.name }, s.mood, { it }) { name ->
            Moods.find(name, s.customMoods)?.let { m -> store.update { Moods.apply(it, m) } }
        }
        Toggle("Night mood from 22:00 to 06:00", s.autoNightMood) { v -> store.update { it.copy(autoNightMood = v) } }
        Toggle("Dim and warm late at night", s.nightDim) { v -> store.update { it.copy(nightDim = v) } }
    }

    /** Every glass and effect in one place. Auto by default; each slider is a tweak, with a reset per section. */
    @Composable
    private fun EffectsPage() {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        fun pct(v: Float) = "${(v * 100).roundToInt()}%"
        val defaults = remember { app.atmos.data.AtmosSettings() }

        Section("Frosted glass")
        Hint("One material for the drawer, Station, dock, search and cards: the same blur, light and grain everywhere.")
        Toggle("Darkness from the wallpaper (Auto)", s.glassAutoDarkness) { v -> store.update { it.copy(glassAutoDarkness = v) } }
        if (s.glassAutoDarkness) {
            TuningSlider("Clarity (how much picture shows)", s.glassClarity, 0f..1f, 19, ::pct) { v -> store.update { it.copy(glassClarity = v) } }
            Hint("Auto keeps text readable over whatever is behind each pane; clarity lets more of the picture through.")
        } else {
            TuningSlider("Darkness", s.glassDarkness, 0f..1f, 19, ::pct) { v -> store.update { it.copy(glassDarkness = v) } }
        }
        TuningSlider("Blur", s.glassBlur, 0f..1f, 19, ::pct) { v -> store.update { it.copy(glassBlur = v) } }
        TuningSlider("Colour (vibrancy)", s.glassVibrancy, 0f..1f, 19, ::pct) { v -> store.update { it.copy(glassVibrancy = v) } }
        TuningSlider("Edge light", s.glassEdgeLight, 0f..1f, 19, ::pct) { v -> store.update { it.copy(glassEdgeLight = v) } }
        TuningSlider("Thick edge (refraction)", s.glassThickness, 0f..1f, 19, ::pct) { v -> store.update { it.copy(glassThickness = v) } }
        TuningSlider("Grain", s.glassGrain, 0f..1f, 19, ::pct) { v -> store.update { it.copy(glassGrain = v) } }
        TextButton(onClick = { store.update { it.copy(glassAutoDarkness = defaults.glassAutoDarkness, glassDarkness = defaults.glassDarkness,
            glassClarity = defaults.glassClarity, glassBlur = defaults.glassBlur, glassVibrancy = defaults.glassVibrancy,
            glassEdgeLight = defaults.glassEdgeLight, glassThickness = defaults.glassThickness, glassGrain = defaults.glassGrain) } }) { Text("Reset frosted glass") }

        Section("Icon glass")
        Hint("Lens icons are small glass beads that bend the wallpaper behind them (Android 13+). Choose Lens under Icons & Glass for dock or drawer.")
        TuningSlider("Refraction", s.lensRefraction, 0f..1f, 19, ::pct) { v -> store.update { it.copy(lensRefraction = v) } }
        TuningSlider("Frost inside the bead", s.lensFrost, 0f..1f, 19, ::pct) { v -> store.update { it.copy(lensFrost = v) } }
        TuningSlider("Rim light and glint", s.lensRim, 0f..1f, 19, ::pct) { v -> store.update { it.copy(lensRim = v) } }
        TuningSlider("Tint (for symbol contrast)", s.lensTint, 0f..1f, 19, ::pct) { v -> store.update { it.copy(lensTint = v) } }
        TuningSlider("Symbol size", s.iconSymbolScale, 0.6f..1.4f, 15, ::pct) { v -> store.update { it.copy(iconSymbolScale = v) } }
        TuningSlider("Glow diffusion", s.glowDiffusion, 0f..1f, 19, ::pct) { v -> store.update { it.copy(glowDiffusion = v) } }
        val packs = remember { atmos.icons.packs.installed() }
        val packOptions = listOf("") + packs.map { it.pkg }
        Choice("Icon pack", packOptions, s.iconPack.takeIf { it in packOptions } ?: "",
            { pkg -> if (pkg.isEmpty()) "App icons" else packs.first { it.pkg == pkg }.let { it.label + if (it.line) " (line)" else "" } }) { v ->
            store.update { it.copy(iconPack = v) }; atmos.icons.clear()
        }
        Hint(if (packs.isEmpty()) "No icon packs installed. Lawnicons and Arcticons (line icons) work best: they become glowing, wallpaper-tinted symbols."
            else "Line packs (Lawnicons, Arcticons) become Paper's glowing, wallpaper-tinted symbols. Apps the pack doesn't cover keep their own icon.")
        TextButton(onClick = { store.update { it.copy(lensRefraction = defaults.lensRefraction, lensFrost = defaults.lensFrost,
            lensRim = defaults.lensRim, lensTint = defaults.lensTint, iconSymbolScale = defaults.iconSymbolScale, glowDiffusion = defaults.glowDiffusion) } }) { Text("Reset icon glass") }

        Section("Background")
        Hint("What the wallpaper does while the drawer or Station is open.")
        TuningSlider("Blur", s.bgBlur, 0f..1f, 19, ::pct) { v -> store.update { it.copy(bgBlur = v) } }
        TuningSlider("Dim", s.bgDim, 0f..1f, 19, ::pct) { v -> store.update { it.copy(bgDim = v) } }
        TuningSlider("Zoom", s.bgZoom, 0f..1f, 19, ::pct) { v -> store.update { it.copy(bgZoom = v) } }
        Toggle("Drawer springs when it opens", s.drawerBounce) { v -> store.update { it.copy(drawerBounce = v) } }

        Section("Clock glass and water")
        TuningSlider("Liquid Glass finish (clear → frosted)", s.clockGlassFrost, 0f..1f, 19,
            { if (it < 0.15f) "Clear" else if (it > 0.85f) "Frosted" else pct(it) }) { v -> store.update { it.copy(clockGlassFrost = v) } }
        Hint("Clear bends the sharp picture through the digits. Frosted shows a soft, blurry reflection of what is behind them.")
        Toggle("Submerged water keeps flowing", s.waterFlow) { v -> store.update { it.copy(waterFlow = v) } }
        Toggle("Water sloshes when the phone moves", s.waterMotion) { v -> store.update { it.copy(waterMotion = v) } }
        Hint("Flow runs only while Home is on screen, and stops in battery saver.")

        Section("Station and widgets")
        Choice("Widget card", listOf("Glass", "Tinted", "None"), s.widgetBackground, { it }) { v -> store.update { it.copy(widgetBackground = v) } }
        TuningSlider("Album art lighting on the media card", s.mediaArtTint, 0f..1f, 19, ::pct) { v -> store.update { it.copy(mediaArtTint = v) } }
    }

    @Composable
    private fun MotionPage() {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        val blurSupported = remember { getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled }
        Section("Transitions")
        Hint("Drawer open and close follow your finger. Release speed and distance determine how quickly they finish.")
        Choice("Animation speed", listOf(0f, 0.65f, 1f, 1.4f), s.motionScale,
            { when (it) { 0f -> "Off"; 0.65f -> "Gentle"; 1.4f -> "Quick"; else -> "Balanced" } }) { v ->
            store.update { it.copy(motionScale = v) }
        }
        Toggle("App launch and Home return motion", s.animateAppTransitions, enabled = s.motionScale > 0f) { v ->
            store.update { it.copy(animateAppTransitions = v) }
        }
        Section("Visibility")
        Toggle("Thicker glass in bright sunlight", s.outdoorGlass) { v -> store.update { it.copy(outdoorGlass = v) } }
        Toggle(if (blurSupported) "System blur behind the drawer" else "System blur (not supported on this phone)", s.systemBlur && blurSupported, enabled = blurSupported) { v ->
            store.update { it.copy(systemBlur = v) }
        }
    }

    @Composable
    private fun HomePage() {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        val apps by atmos.apps.apps.collectAsStateWithLifecycle()
        Section("Dock")
        Choice("Position", DockAlignment.entries, s.dockAlignment, { if (it == DockAlignment.Right) "Right side" else "Centered" }) { v ->
            store.update { it.copy(dockAlignment = v) }
        }
        Choice("Maximum apps", (1..MAX_PREDICTED_DOCK_APPS).toList(), s.dockAppLimit, { it.toString() }) { v ->
            store.update { it.copy(dockAppLimit = v) }
        }
        Hint("A maximum, not a quota. Only strong predictions appear.")
        TuningSlider("Icon size", s.dockIconDp.toFloat(), 38f..62f, steps = 11,
            display = { "${it.roundToInt()} dp" }) { v -> store.update { it.copy(dockIconDp = v.roundToInt()) } }
        Toggle("Grow icons after likely mis-taps", s.adaptiveDockSize) { v -> store.update { it.copy(adaptiveDockSize = v) } }
        Toggle("Glass panel behind the dock", s.dockBackground) { v -> store.update { it.copy(dockBackground = v) } }
        if (s.adaptiveDockSize && s.dockBoost > 0) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Dock icons enlarged by ${s.dockBoost} dp after likely mis-taps", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { store.update { it.copy(dockBoost = 0, mistapScore = 0f) } }) { Text("Reset") }
        }
        TextButton(onClick = { store.update { it.copy(dockIconDp = DEFAULT_DOCK_ICON_DP, dockBoost = 0, mistapScore = 0f) } }) {
            Text("Reset dock icon size")
        }
        Section("Date and status")
        Choice("Placement", listOf(false, true), s.bottomGlance, { if (it) "Bottom center" else "Below clock" }) { v ->
            store.update { it.copy(bottomGlance = v) }
        }
        Toggle("Status chips (battery, headphones, sound)", s.showStatusChips) { v -> store.update { it.copy(showStatusChips = v) } }
        Section("Gestures")
        GestureSettings(s, apps)
    }

    @Composable
    private fun DrawerPage() {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        val apps by atmos.apps.apps.collectAsStateWithLifecycle()
        val labels = remember(apps) { apps.associate { it.key to it.label } }
        Section("Appearance")
        Toggle("Frosted wallpaper backdrop", s.drawerFrost) { v -> store.update { it.copy(drawerFrost = v) } }
        Toggle("Light follows drawer motion", s.drawerReactiveGlass, enabled = s.drawerFrost) { v -> store.update { it.copy(drawerReactiveGlass = v) } }
        Hint("Frost uses the Paper wallpaper. Other wallpapers provide their colors but Android may not expose their pixels.")
        Choice("Tint source", DrawerTintMode.entries, s.drawerTintMode, { it.label }) { v ->
            store.update { it.copy(drawerTintMode = v) }
        }
        if (s.drawerTintMode != DrawerTintMode.Neutral) {
            TuningSlider("Tint strength", s.drawerTintStrength, 0f..1f, steps = 19,
                display = { "${(it * 100).roundToInt()}%" }) { v -> store.update { it.copy(drawerTintStrength = v) } }
        }
        if (s.drawerTintMode == DrawerTintMode.Custom) {
            var hex by remember(s.drawerTintColor) { mutableStateOf(s.drawerTintColor) }
            val parsed = parseDrawerTintHex(hex)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(hex, { hex = it.take(9) }, label = { Text("Color hex") },
                    supportingText = if (parsed == null) ({ Text("Use six hex digits, for example #8B86C8.") }) else null,
                    isError = parsed == null, modifier = Modifier.weight(1f), singleLine = true)
                TextButton(onClick = { parsed?.let { c -> store.update { it.copy(drawerTintColor = c) } } },
                    enabled = parsed != null && parsed != s.drawerTintColor) { Text("Apply") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                listOf("Iris" to "#8B86C8", "Moss" to "#617C6A", "Ember" to "#AC6856", "Ocean" to "#5A819A").forEach { (name, c) ->
                    FilterChip(selected = s.drawerTintColor == c, onClick = { store.update { it.copy(drawerTintColor = c) } },
                        label = { Text(name) }, leadingIcon = { Box(Modifier.size(12.dp).background(Color(android.graphics.Color.parseColor(c)), CircleShape)) })
                }
            }
        }
        TextButton(onClick = { store.update { it.copy(
            drawerTintMode = DrawerTintMode.Wallpaper, drawerTintStrength = DEFAULT_DRAWER_TINT, drawerTintColor = DEFAULT_DRAWER_COLOR,
        ) } }) { Text("Reset drawer tint") }

        Section("Layout")
        TuningSlider("App icon size", s.drawerIconDp.toFloat(), 36f..84f, 23, { "${it.roundToInt()} dp" }) { v ->
            store.update { it.copy(drawerIconDp = v.roundToInt()) }
        }
        Choice("Spacing", DrawerSpacing.entries, s.drawerSpacing, { it.label }) { v -> store.update { it.copy(drawerSpacing = v) } }
        Hint("Comfortable leaves more room between icons. The grid uses fewer columns when larger icons need space.")
        Choice("View", listOf(false, true), s.drawerList, { if (it) "List" else "Grid" }) { v -> store.update { it.copy(drawerList = v) } }
        Choice("Sort", listOf("az", "used", "new"), s.drawerSort, { when (it) { "used" -> "Most used"; "new" -> "Recently installed"; else -> "A–Z" } }) { v ->
            store.update { it.copy(drawerSort = v) }
        }
        Toggle("Group apps by category", s.drawerCategorized) { v -> store.update { it.copy(drawerCategorized = v) } }
        Toggle("App names in grid", s.drawerLabels, enabled = !s.drawerList) { v -> store.update { it.copy(drawerLabels = v) } }
        Toggle("Show Next up suggestions", s.drawerShowNextUp) { v -> store.update { it.copy(drawerShowNextUp = v) } }

        Section("Search")
        Toggle("Open the keyboard with the drawer", s.autoKeyboard) { v -> store.update { it.copy(autoKeyboard = v) } }
        Toggle("Suggest actions from the clipboard", s.clipboardHints) { v -> store.update { it.copy(clipboardHints = v) } }
        Hint("If enabled, the clipboard is checked only when the drawer opens.")
        Section("Apps")
        KeyList("Hidden apps", s.hiddenApps, labels, "Show") { k -> store.update { it.copy(hiddenApps = it.hiddenApps - k) } }
        KeyList("Never suggested", s.neverSuggest, labels, "Allow") { k -> store.update { it.copy(neverSuggest = it.neverSuggest - k) } }
        KeyList("Hidden during Focus", s.focusApps, labels, "Allow") { k -> store.update { it.copy(focusApps = it.focusApps - k) } }
        KeyList("Pause before opening", s.pauseApps, labels, "Stop") { k -> store.update { it.copy(pauseApps = it.pauseApps - k) } }
    }

    @Composable
    private fun NotificationsPage() {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        Section("Needs you")
        Hint("Messages that look important and were dismissed or left unread come back in the Station.")
        Choice("Sensitivity", NeedsSensitivity.entries, runCatching { NeedsSensitivity.valueOf(s.needsSensitivity) }.getOrDefault(NeedsSensitivity.Balanced), { it.label }) { v -> store.update { it.copy(needsSensitivity = v.name) } }
        var vip by remember { mutableStateOf("") }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(vip, { vip = it }, label = { Text("Add a VIP (name as shown in messages)") }, modifier = Modifier.weight(1f), singleLine = true)
            TextButton(onClick = { if (vip.isNotBlank()) { store.update { it.copy(vips = it.vips + vip.trim()) }; vip = "" } }) { Text("Add") }
        }
        KeyList("VIPs", s.vips, emptyMap(), "Remove") { k -> store.update { it.copy(vips = it.vips - k) } }
    }

    @Composable
    private fun Hint(text: String) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
    }

    @Composable
    private fun WhatItKnows() {
        var tick by remember { mutableStateOf(0) }
        val stats = remember(tick) { atmos.usage.stats() }
        val taste = remember(tick) { atmos.wallpapers.taste.describe() }
        Text(
            "Everything below is stored only on this phone. Atmos has no account and sends nothing, except weather and cloud AI when you turn them on.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
        )
        Fact("App habits", "${stats["apps"]} apps by hour, ${stats["sequences"]} app-to-app sequences, ${stats["contexts"]} context signals") { atmos.usage.reset(); tick++ }
        val labelOf = { k: String -> atmos.apps.apps.value.firstOrNull { it.key == k }?.label ?: k.substringBefore('/') }
        val weights = remember(tick) { atmos.usage.weightsDescription().sortedByDescending { it.second } }
        Fact("What matters most for you", weights.take(3).joinToString { (n, w) -> "$n ${(w * 100).toInt()}%" } + ". Learned from what you open.", null)
        val triggers = remember(tick) { atmos.usage.learnedTriggers() }
        Text("Notifications that lead to apps", color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 6.dp))
        if (triggers.isEmpty()) Hint("Nothing yet. When a kind of notification keeps leading you to the same app (a sign-in email to your authenticator, a finished download to Files), it shows up here and that app is suggested as soon as the notification arrives.")
        triggers.forEach { (tr, appKey, share) ->
            val from = if (tr.startsWith("app:")) "${labelOf(tr.removePrefix("app:"))} notification" else (app.atmos.data.UsageModel.TRIGGER_WORDS[tr.removePrefix("kind:")] ?: tr).replaceFirstChar { it.uppercase() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$from \u2192 ${labelOf(appKey)}  \u00B7  ${(share * 100).toInt()}% of the time", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                TextButton(onClick = { atmos.usage.forgetTrigger(tr, appKey); tick++ }) { Text("Forget") }
            }
        }
        Fact("Usage history", if (UsageAccess.granted(this)) "Imported from Android's usage access" else "Not granted (Settings > Usage access)", null)
        Fact("Notification habits", "Which apps and people you open or dismiss, and how fast. Message text is kept only for Needs you, up to 3 days.") { atmos.notifications.resetLearning(); tick++ }
        Fact("Wallpaper taste", if (taste.isEmpty()) "Nothing learned yet" else taste.take(4).joinToString { (k, v) -> "${k.removePrefix("tag:")} ${if (v > 0) "+" else "−"}" }) { atmos.wallpapers.taste.reset(); tick++ }
        Fact("Clock corrections", "${atmos.clockTweaks.lessonCount()} lessons from your adjustments") { atmos.clockTweaks.resetAll(); tick++ }
        Fact("Situation corrections", "${atmos.contextEngine.corrections()} times you corrected the situation chip") { atmos.contextEngine.reset(); tick++ }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            OutlinedButton(onClick = { exporter.launch("atmos-backup.json") }) { Text("Export backup") }
            OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("Restore") }
        }
    }

    @Composable
    private fun Fact(title: String, detail: String, onReset: (() -> Unit)?) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = MaterialTheme.colorScheme.onSurface)
                Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
            onReset?.let { TextButton(onClick = it) { Text("Forget") } }
        }
    }

    @Composable
    private fun GestureSettings(s: app.atmos.data.AtmosSettings, apps: List<app.atmos.data.AppEntry>) {
        var picking by remember { mutableStateOf<app.atmos.data.HomeGesture?>(null) }
        var choosingApp by remember { mutableStateOf<app.atmos.data.HomeGesture?>(null) }
        app.atmos.data.HomeGesture.entries.forEach { g ->
            val (action, key) = app.atmos.data.GestureAction.parse(s.gestures[g])
            val label = if (action == app.atmos.data.GestureAction.App) apps.firstOrNull { it.key == key }?.label ?: "An app" else action.label
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(g.label, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                TextButton(onClick = { picking = g }) { Text(label) }
            }
        }
        if (!AtmosAccessibilityService.enabled && s.gestures.values.any { app.atmos.data.GestureAction.parse(it).first.accessibility }) {
            Text("Lock screen, recent apps and screenshot need the Paper Preview gestures accessibility service.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            OutlinedButton(onClick = { startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Turn on in Accessibility") }
        }
        picking?.let { g ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { picking = null },
                confirmButton = { TextButton(onClick = { picking = null }) { Text("Close") } },
                title = { Text(g.label) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        app.atmos.data.GestureAction.entries.forEach { a ->
                            TextButton(onClick = {
                                if (a == app.atmos.data.GestureAction.App) { choosingApp = g; picking = null }
                                else { atmos.settings.update { it.copy(gestures = it.gestures + (g to a.name)) }; picking = null }
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text(a.label + if (a.accessibility) "  (accessibility)" else "", modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                },
            )
        }
        choosingApp?.let { g ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { choosingApp = null },
                confirmButton = { TextButton(onClick = { choosingApp = null }) { Text("Close") } },
                title = { Text("Open which app?") },
                text = {
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.height(420.dp)) {
                        items(apps.size) { i ->
                            val e = apps[i]
                            TextButton(onClick = { atmos.settings.update { it.copy(gestures = it.gestures + (g to "App:" + e.key)) }; choosingApp = null }, modifier = Modifier.fillMaxWidth()) {
                                Text(e.label, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                },
            )
        }
    }

    @Composable
    private fun AiSettings() {
        val ai = atmos.ai
        var tick by remember { mutableStateOf(0) }
        val status = remember(tick) { ai.statusText() }
        Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        ai.SettingsContent(onChanged = { tick++ })
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun Section(title: String) {
        val targeted = sectionTarget.current == title
        val request = remember { BringIntoViewRequester() }
        LaunchedEffect(targeted) {
            if (targeted) { withFrameNanos { }; request.bringIntoView() }
        }
        Spacer(Modifier.height(13.dp))
        Text(title, modifier = Modifier.bringIntoViewRequester(request).padding(vertical = 5.dp),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary)
    }

    @Composable
    private fun <T> Choice(label: String, options: List<T>, selected: T, name: (T) -> String, onPick: (T) -> Unit) {
        var expanded by remember { mutableStateOf(false) }
        Box(Modifier.fillMaxWidth()) {
            Surface(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(14.dp)) {
                Row(Modifier.heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                        Text(name(selected).ifBlank { "Default" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("⌄", color = MaterialTheme.colorScheme.primary)
                }
            }
            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                options.forEach { o ->
                    DropdownMenuItem(text = { Text((if (o == selected) "✓  " else "     ") + name(o)) },
                        onClick = { expanded = false; onPick(o) })
                }
            }
        }
    }

    @Composable
    private fun Toggle(label: String, value: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).toggleable(value, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f).padding(end = 12.dp), color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            Switch(checked = value, onCheckedChange = null, enabled = enabled)
        }
    }

    @Composable
    private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
        Column {
            Text(label, color = MaterialTheme.colorScheme.onSurface)
            Slider(value = value, onValueChange = onChange, valueRange = range)
        }
    }

    @Composable
    private fun TuningSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>,
        steps: Int, display: (Float) -> String, onFinished: (Float) -> Unit) {
        var pending by remember(value) { mutableStateOf(value.coerceIn(range)) }
        Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(label, modifier = Modifier.weight(1f).padding(end = 10.dp), color = MaterialTheme.colorScheme.onSurface)
                Text(display(pending), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Slider(pending, { pending = it }, valueRange = range, steps = steps, onValueChangeFinished = { onFinished(pending) })
        }
    }

    @Composable
    private fun KeyList(title: String, keys: Set<String>, labels: Map<String, String>, action: String, onAction: (String) -> Unit) {
        if (keys.isEmpty()) return
        Text(title, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 8.dp))
        keys.forEach { k ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(labels[k] ?: k.substringBefore('/'), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { onAction(k) }) { Text(action) }
            }
        }
    }
}

/** One JSON file with settings and everything learned, for moving to a new phone. */
object Backup {
    fun export(a: android.content.Context): JSONObject {
        val app = a.atmos
        return JSONObject()
            .put("atmos", 1)
            .put("settings", app.settings.exportJson())
            .put("usage", app.usage.exportJson())
            .put("taste", app.wallpapers.taste.export())
            .put("clock", app.clockTweaks.export())
    }

    suspend fun import(a: android.content.Context, o: JSONObject) = withContext(Dispatchers.Main) {
        require(o.optInt("atmos") == 1)
        val app = a.atmos
        o.optJSONObject("settings")?.let { app.settings.importJson(it) }
        o.optJSONObject("usage")?.let { app.usage.importJson(it) }
        o.optJSONObject("taste")?.let { app.wallpapers.taste.import(it) }
        o.optJSONObject("clock")?.let { app.clockTweaks.import(it) }
    }
}
