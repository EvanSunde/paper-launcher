package app.atmos

import android.app.role.RoleManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.togetherWith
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
import androidx.compose.material3.dynamicDarkColorScheme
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
            MaterialTheme(colorScheme = dynamicDarkColorScheme(this)) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { SettingsScreen() }
            }
        }
    }

    override fun onResume() { super.onResume(); refreshDefault() }

    private fun refreshDefault() {
        isDefault = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
    }

    /** Settings, grouped: a short list of categories, each opening its own page. */
    private enum class Page(val title: String, val blurb: String) {
        Clock("Clock", "Style, face, depth and where it sits"),
        Wallpaper("Wallpaper", "Playlists, how often it changes, Home only"),
        Look("Look and feel", "Mood, icons, glow, motion"),
        Home("Home and dock", "Dock size, position and gestures"),
        Drawer("Drawer and search", "Tint, layout, keyboard and hidden apps"),
        Notifications("Notifications", "Needs you, VIPs"),
        Ai("AI", "On the phone, or Claude with your key"),
        Privacy("Privacy and data", "What Atmos knows, backup"),
    }

    @Composable
    private fun SettingsScreen() {
        var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
        androidx.activity.compose.BackHandler(enabled = page != null) { page = null }
        androidx.compose.animation.AnimatedContent(
            targetState = page,
            transitionSpec = {
                val forward = targetState != null
                (androidx.compose.animation.slideInHorizontally { if (forward) it / 4 else -it / 4 } + androidx.compose.animation.fadeIn()) togetherWith
                    (androidx.compose.animation.slideOutHorizontally { if (forward) -it / 4 else it / 4 } + androidx.compose.animation.fadeOut())
            },
            label = "settingsPage",
        ) { current ->
            Column(
                Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val pg = current?.let { n -> Page.entries.firstOrNull { it.name == n } }
                if (pg == null) Overview { page = it.name } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { page = null }) { Text("\u2039  Settings") }
                    }
                    Text(pg.title, style = TextStyle(fontFamily = Flex.family(650, 100f, 48f), fontSize = 30.sp, color = MaterialTheme.colorScheme.onSurface))
                    Spacer(Modifier.height(6.dp))
                    when (pg) {
                        Page.Clock -> ClockPage()
                        Page.Wallpaper -> WallpaperPage()
                        Page.Look -> LookPage()
                        Page.Home -> HomePage()
                        Page.Drawer -> DrawerPage()
                        Page.Notifications -> NotificationsPage()
                        Page.Ai -> AiSettings()
                        Page.Privacy -> WhatItKnows()
                    }
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }

    @Composable
    private fun Overview(open: (Page) -> Unit) {
        Text("Paper Preview", style = TextStyle(fontFamily = Flex.family(700, 100f, 72f), fontSize = 40.sp, color = MaterialTheme.colorScheme.primary))
        Text(runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        message?.let { Text(it, color = MaterialTheme.colorScheme.tertiary) }
        Spacer(Modifier.height(8.dp))
        if (!isDefault) {
            Button(onClick = { requestRole.launch(getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_HOME)) }, modifier = Modifier.fillMaxWidth()) { Text("Make Paper Preview your home app") }
        }
        if (!atmos.wallpapers.isActive()) OutlinedButton(onClick = { open(Page.Wallpaper) }, modifier = Modifier.fillMaxWidth()) { Text("Turn on Atmos wallpapers") }
        Spacer(Modifier.height(8.dp))
        Page.entries.forEach { p ->
            Surface(
                onClick = { open(p) }, shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(horizontal = 18.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.title, color = MaterialTheme.colorScheme.onSurface, fontSize = 17.sp)
                        Text(p.blurb, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                    Text("\u203A", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 22.sp)
                }
            }
        }
    }

    @Composable
    private fun ClockPage() {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        Hint("Long-press the clock on Home (or pinch) to move it, resize it, split it around the subject and preview faces.")
        Choice("Size", ClockMode.entries, s.clockMode, { it.name }) { v -> store.update { it.copy(clockMode = v) } }
        Choice("Face", listOf("Auto") + app.atmos.ui.clock.ClockFace.entries.map { it.name }, s.clockFace, { n -> app.atmos.ui.clock.ClockFace.parse(n)?.label ?: "Auto (fits the wallpaper)" }) { v -> store.update { it.copy(clockFace = v) } }
        Section("Clock color")
        TuningSlider("Wallpaper tint in the digits", s.clockInkTint, 0f..1f, steps = 19,
            display = { "${(it * 100).roundToInt()}%" }) { v -> store.update { it.copy(clockInkTint = v) } }
        Hint("Set to 0% for neutral ink. The clock still picks light or dark for readability.")
        Section("Liquid Glass style")
        val glassStore = remember { app.atmos.ui.clock.GlassClockSettings.of(this@SettingsActivity) }
        val glassLook by glassStore.look.collectAsStateWithLifecycle()
        TuningSlider("Wallpaper color bleed", glassLook.bleed, 0f..1f, steps = 19,
            display = { "${(it * 100).roundToInt()}%" }) { v -> glassStore.update { it.copy(bleed = v) } }
        TuningSlider("Ink fill", glassLook.fill, 0f..1f, steps = 19,
            display = { "${(it * 100).roundToInt()}%" }) { v -> glassStore.update { it.copy(fill = v) } }
        Toggle("Water reflections", glassLook.reflective) { v -> glassStore.update { it.copy(reflective = v) } }
        if (glassLook.reflective) {
            TuningSlider("Reflection strength", glassLook.reflection, 0f..1f, steps = 19,
                display = { "${(it * 100).roundToInt()}%" }) { v -> glassStore.update { it.copy(reflection = v) } }
        }
        Toggle("Keep glass quieter over large subjects", glassLook.respectSubject) { v ->
            glassStore.update { it.copy(respectSubject = v) }
        }
        Hint("Applies when you choose Liquid glass, or Auto chooses it. Increase fill for stronger digits or bleed for more local wallpaper color.")
        TextButton(onClick = { glassStore.update { app.atmos.ui.clock.GlassLook() } }) { Text("Reset Liquid Glass style") }
        Section("Depth")
        Toggle("Subject steps in front of the clock", s.depthEffect) { v -> store.update { it.copy(depthEffect = v) } }
        Toggle("Blur the background behind the subject", s.depthBlur, enabled = s.depthEffect) { v -> store.update { it.copy(depthBlur = v) } }
        Toggle("Clock floats as you tilt the phone", s.tiltParallax) { v -> store.update { it.copy(tiltParallax = v) } }
        val spatial = atmos.wallpapers.spatial
        val spatialInstalled by spatial.installed.collectAsStateWithLifecycle()
        val spatialEnabled by spatial.enabled.collectAsStateWithLifecycle()
        val spatialStatus by spatial.status.collectAsStateWithLifecycle()
        val spatialPrefs by spatial.preferences.collectAsStateWithLifecycle()
        val spatialResult by spatial.result.collectAsStateWithLifecycle()
        Section("Spatial (experimental)")
        Hint("Optional 27.73 MB model. Paper estimates relative depth on your phone, once per photo and crop. Photos are never uploaded.")
        if (spatialInstalled) {
            Toggle("Spatial wallpaper depth", spatialEnabled) { spatial.enable(it) }
            if (spatialEnabled) {
                Choice("Spatial movement", app.atmos.wallpaper.SpatialStrength.entries, spatialPrefs.strength, { it.label }) {
                    value -> spatial.tune { it.copy(strength = value) }
                }
                Toggle("Soften distant scenery in the drawer", spatialPrefs.drawerFocus) {
                    value -> spatial.tune { it.copy(drawerFocus = value) }
                }
                Choice("Foreground in front of the clock", app.atmos.wallpaper.SpatialClockMask.entries,
                    spatialPrefs.clockMask, { it.label }) { value -> spatial.tune { it.copy(clockMask = value) } }
                if (spatialPrefs.clockMask == app.atmos.wallpaper.SpatialClockMask.DepthOnly) {
                    Hint("Depth Anything estimates distance, not object outlines. Paper leaves digits unobstructed when it can’t find a distinct foreground.")
                    if (spatialResult?.clockMask == app.atmos.wallpaper.SpatialClockMask.DepthOnly && spatialResult?.foreground == null)
                        Hint("No clear foreground in this photo. Spatial motion still works.")
                }
            }
        } else {
            OutlinedButton(onClick = { spatial.downloadAndEnable() },
                enabled = spatialStatus != app.atmos.wallpaper.SpatialDepth.Status.Downloading) {
                Text("Download model and enable")
            }
        }
        Hint(spatialStatus.label)
        Section("Split")
        Toggle("Hours and minutes may part around the subject", s.splitClock) { v -> store.update { it.copy(splitClock = v) } }
        Toggle("Anywhere on the picture (diagonally too), not only straight above, below or level", s.splitAnywhere, enabled = s.splitClock) { v -> store.update { it.copy(splitAnywhere = v) } }
        Hint("Per wallpaper, the clock editor's Split button can also force it on or off.")
        Hint("Depth, faces and colours that read the picture need Atmos wallpapers (see Wallpaper).")
    }

    @Composable
    private fun WallpaperPage() {
        val s by atmos.settings.settings.collectAsStateWithLifecycle()
        val wall by atmos.wallpapers.config.collectAsStateWithLifecycle()
        val systemOn = remember { atmos.wallpapers.systemActive() }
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
        val blurSupported = remember { getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled }
        Section("Mood")
        Choice("Mood", Moods.builtIn.map { it.name } + s.customMoods.map { it.name }, s.mood, { it }) { name ->
            Moods.find(name, s.customMoods)?.let { m -> store.update { Moods.apply(it, m) } }
        }
        Toggle("Night mood from 22:00 to 06:00", s.autoNightMood) { v -> store.update { it.copy(autoNightMood = v) } }
        Toggle("Dim and warm late at night", s.nightDim) { v -> store.update { it.copy(nightDim = v) } }
        Section("Icons")
        Choice("Icon style", IconStyle.entries, s.iconStyle, { it.name }) { v -> store.update { it.copy(iconStyle = v) } }
        Choice("Glow", GlowSource.entries, s.glowSource, { if (it == GlowSource.App) "App color" else it.name }) { v -> store.update { it.copy(glowSource = v) } }
        SliderRow("Glow strength", s.glowIntensity, 0f..1f) { v -> store.update { it.copy(glowIntensity = v) } }
        Section("Glass and motion")
        Toggle("Thicker glass in bright sunlight", s.outdoorGlass) { v -> store.update { it.copy(outdoorGlass = v) } }
        Toggle(if (blurSupported) "System blur behind the drawer" else "System blur (not supported on this phone)", s.systemBlur && blurSupported, enabled = blurSupported) { v -> store.update { it.copy(systemBlur = v) } }
        SliderRow("Personality: calm to lively", s.motionScale, 0.6f..1.4f) { v -> store.update { it.copy(motionScale = v) } }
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
        Toggle("Reflective dock icons", s.dockReflectiveIcons) { v -> store.update { it.copy(dockReflectiveIcons = v) } }
        if (s.dockReflectiveIcons) {
            TuningSlider("Icon reflection strength", s.dockIconReflection, 0f..1f, steps = 19,
                display = { "${(it * 100).roundToInt()}%" }) { v -> store.update { it.copy(dockIconReflection = v) } }
        }
        if (s.adaptiveDockSize && s.dockBoost > 0) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Dock icons enlarged by ${s.dockBoost} dp after likely mis-taps", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { store.update { it.copy(dockBoost = 0, mistapScore = 0f) } }) { Text("Reset") }
        }
        TextButton(onClick = { store.update { it.copy(dockIconDp = DEFAULT_DOCK_ICON_DP, dockBoost = 0, mistapScore = 0f) } }) {
            Text("Reset dock icon size")
        }
        Section("Under the clock")
        Toggle("Status chips (battery, headphones, sound)", s.showStatusChips) { v -> store.update { it.copy(showStatusChips = v) } }
        Section("Gestures")
        GestureSettings(s, apps)
    }

    @Composable
    private fun DrawerPage() {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        val apps by atmos.apps.apps.collectAsStateWithLifecycle()
        val labels = apps.associate { it.key to it.label }
        Section("Appearance")
        Toggle("Wallpaper-reactive glass", s.drawerReactiveGlass) { v -> store.update { it.copy(drawerReactiveGlass = v) } }
        Hint("Turn off for a solid drawer with the same tint.")
        Toggle("Reflective app icons", s.drawerReflectiveIcons) { v -> store.update { it.copy(drawerReflectiveIcons = v) } }
        if (s.drawerReflectiveIcons) {
            TuningSlider("Icon reflection strength", s.drawerIconReflection, 0f..1f, steps = 19,
                display = { "${(it * 100).roundToInt()}%" }) { v -> store.update { it.copy(drawerIconReflection = v) } }
        }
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
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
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

    @Composable
    private fun Section(title: String) {
        Spacer(Modifier.height(18.dp))
        Text(title, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 14.sp, color = MaterialTheme.colorScheme.primary))
    }

    @Composable
    private fun <T> Choice(label: String, options: List<T>, selected: T, name: (T) -> String, onPick: (T) -> Unit) {
        Column(Modifier.padding(vertical = 4.dp)) {
            Text(label, color = MaterialTheme.colorScheme.onSurface)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { o -> FilterChip(selected = o == selected, onClick = { onPick(o) }, label = { Text(name(o)) }) }
            }
        }
    }

    @Composable
    private fun Toggle(label: String, value: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().toggleable(value, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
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
                Text(label, color = MaterialTheme.colorScheme.onSurface)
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
