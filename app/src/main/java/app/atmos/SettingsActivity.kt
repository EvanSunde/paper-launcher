package app.atmos

import android.app.role.RoleManager
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.atmos.core.color.AtmosPalette
import app.atmos.core.color.stationSurfaceColors
import app.atmos.core.color.surfaceColors
import app.atmos.core.motion.LocalMotionScale
import app.atmos.core.motion.Springs
import app.atmos.data.AtmosSettings
import app.atmos.data.ClockMode
import app.atmos.data.DEFAULT_DOCK_ICON_DP
import app.atmos.data.DEFAULT_DRAWER_COLOR
import app.atmos.data.DEFAULT_DRAWER_TINT
import app.atmos.data.DockAlignment
import app.atmos.data.DrawerSpacing
import app.atmos.data.DrawerTintMode
import app.atmos.data.GlowSource
import app.atmos.data.IconBaseStyle
import app.atmos.data.IconInkStyle
import app.atmos.data.IconStyle
import app.atmos.data.MAX_PREDICTED_DOCK_APPS
import app.atmos.data.Moods
import app.atmos.data.SurfaceTone
import app.atmos.data.UsageAccess
import app.atmos.data.parseDrawerTintHex
import app.atmos.notify.NeedsSensitivity
import app.atmos.settings.ActionRow
import app.atmos.settings.AdvancedGroup
import app.atmos.settings.BackgroundPreview
import app.atmos.settings.ButtonRow
import app.atmos.settings.CaptionRow
import app.atmos.settings.CardButton
import app.atmos.settings.ConfirmDialog
import app.atmos.settings.DockPreview
import app.atmos.settings.DrawerPreview
import app.atmos.settings.DropdownRow
import app.atmos.settings.GlassLookPreview
import app.atmos.settings.GlassPreview
import app.atmos.settings.IconLook
import app.atmos.settings.IconPreview
import app.atmos.settings.IconTile
import app.atmos.settings.InfoRow
import app.atmos.settings.ItemRow
import app.atmos.settings.LiquidPreview
import app.atmos.settings.LocalPreviewBackdrop
import app.atmos.settings.LocalPreviewPalette
import app.atmos.settings.LocalSectionTarget
import app.atmos.settings.LocalSettingsUndo
import app.atmos.settings.MotionPreview
import app.atmos.settings.NavRow
import app.atmos.settings.RadioRows
import app.atmos.settings.Reveal
import app.atmos.settings.RowPadding
import app.atmos.settings.RowShell
import app.atmos.settings.RowText
import app.atmos.settings.SearchField
import app.atmos.settings.SectionAction
import app.atmos.settings.SegmentedRow
import app.atmos.settings.SettingsIcons
import app.atmos.settings.SettingsSection
import app.atmos.settings.SettingsUndo
import app.atmos.settings.SliderRow
import app.atmos.settings.StationPreview
import app.atmos.settings.StatusDot
import app.atmos.settings.ToggleRow
import app.atmos.settings.WallpaperHero
import app.atmos.ui.theme.Flex
import app.atmos.wallpaper.ColorPolicy
import app.atmos.wallpaper.Order
import app.atmos.wallpaper.Playlist
import app.atmos.wallpaper.Rotation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.abs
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
                .onSuccess { message = "Backup restored." }.onFailure { message = "That file is not a Paper Launcher backup." }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        refreshDefault()
        setContent {
            val palette by atmos.palette.palette.collectAsStateWithLifecycle()
            val photo by atmos.wallpapers.scene.collectAsStateWithLifecycle()
            val active = photo?.takeIf { atmos.wallpapers.isActive() }
            val wallpaper = active?.let { AtmosPalette.from(it.colors) } ?: palette
            val sample = active?.bitmap
            val backdrop = remember(sample) { sample?.asImageBitmap() }
            val material = remember(wallpaper) { surfaceColors(wallpaper, SurfaceTone.Wallpaper, 1f) }
            val ink = material.palette
            val base = material.veil.copy(alpha = 1f)
            val card = lerp(base, ink.onGlass, if (ink.isLight) 0.045f else 0.065f)
            val scheme = if (ink.isLight) lightColorScheme() else darkColorScheme()
            MaterialTheme(colorScheme = scheme.copy(
                background = base, onBackground = ink.onGlass, surface = base,
                surfaceContainer = card, surfaceContainerHigh = lerp(base, ink.onGlass, 0.12f),
                surfaceVariant = card, primary = ink.accent, onPrimary = base,
                onSurface = ink.onGlass, onSurfaceVariant = ink.onGlassMuted,
                primaryContainer = lerp(card, ink.accent, 0.13f), onPrimaryContainer = ink.onGlass,
                secondaryContainer = lerp(card, ink.accentAlt, 0.12f), onSecondaryContainer = ink.onGlass,
                tertiary = ink.accentAlt, outline = ink.onGlassMuted, outlineVariant = lerp(card, ink.onGlass, 0.16f),
            ), typography = settingsTypography) {
                Surface(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalPreviewPalette provides wallpaper, LocalPreviewBackdrop provides backdrop) { SettingsScreen(wallpaper) }
                }
            }
        }
    }

    override fun onResume() { super.onResume(); refreshDefault() }

    private fun refreshDefault() {
        isDefault = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
    }

    /** Titles in the launcher's own variable font; body text stays the system default for legibility. */
    private val settingsTypography: Typography by lazy {
        Typography().run {
            copy(
                displaySmall = displaySmall.copy(fontFamily = Flex.family(600, 100f, 36f)),
                titleLarge = titleLarge.copy(fontFamily = Flex.family(580, 100f, 22f)),
                titleMedium = titleMedium.copy(fontFamily = Flex.uiMedium),
                titleSmall = titleSmall.copy(fontFamily = Flex.uiMedium),
            )
        }
    }

    /** Settings, grouped: a short list of categories, each opening its own page. */
    private enum class Page(val title: String, val blurb: String) {
        Clock("Clock Studio", "Edit and preview on your actual wallpaper"),
        Wallpaper("Wallpaper & Spatial", "Photos, theme colors, depth and parallax"),
        Spatial("Spatial depth", "3D motion, layers and depth-guided clock"),
        Look("Icons & Glass", "Wallpaper-colored symbols, icon bases and menus"),
        Effects("Glass & effects", "Frosted panes, liquid response, icon lenses, background, water and glass clock"),
        Motion("Motion & accessibility", "Drawer timing, animation speed and visibility"),
        Home("Home & Dock", "Suggestions, dock and gestures"),
        Drawer("Drawer & Search", "Frost, icon lenses, tint and layout"),
        Surfaces("Station", "Layout, contrast and album-art tint"),
        Notifications("Notifications", "Needs you and VIPs"),
        Ai("AI", "On-device or your own provider"),
        Permissions("Permissions and downloads", "What Paper may use, and optional on-device models"),
        Privacy("Privacy and data", "Learning, export and restore");

        val icon: ImageVector get() = when (this) {
            Clock -> SettingsIcons.Clock; Wallpaper -> SettingsIcons.Wallpaper; Spatial -> SettingsIcons.Layers
            Look -> SettingsIcons.Icons; Effects -> SettingsIcons.Glass; Motion -> SettingsIcons.Motion
            Home -> SettingsIcons.Home; Drawer -> SettingsIcons.Drawer; Surfaces -> SettingsIcons.Station
            Notifications -> SettingsIcons.Bell; Ai -> SettingsIcons.Ai; Privacy -> SettingsIcons.Privacy
            Permissions -> SettingsIcons.Key
        }
        /** Where Back goes from this page. */
        val parent: Page? get() = if (this == Spatial) Wallpaper else null
        val depth: Int get() = if (parent == null) 1 else 2
    }

    private data class SettingMatch(val title: String, val page: Page, val section: String?, val terms: String)

    private val targets = listOf(
        SettingMatch("Permissions", Page.Permissions, null, "permission access allow grant notification listener usage access calendar contacts phone call photos reminders alarms accessibility live wallpaper home default"),
        SettingMatch("Optional models", Page.Permissions, "Downloads", "download model language understanding wallpaper understanding search minilm clip ai offline"),
        SettingMatch("Clock face and size", Page.Clock, null, "font typeface digits resize submerged style editor live preview"),
        SettingMatch("Perspective wrap", Page.Clock, "Defaults", "scene wrapping curvature tilt depth angle lane road flat"),
        SettingMatch("Clock color", Page.Clock, "Defaults", "ink tint neutral pigment"),
        SettingMatch("Liquid Glass clock", Page.Clock, null, "reflection refraction lens bend wallpaper sheen lit edge contrast bleed fill frosted occlusion finish"),
        SettingMatch("Submerged clock", Page.Clock, null, "water ripple motion gloss reflective dye density lens refraction aquarium waterline finish"),
        SettingMatch("Spatial wallpaper depth", Page.Spatial, "Depth Anything", "depth anything parallax foreground model layers geometry v2 v3 small download"),
        SettingMatch("Window perspective", Page.Spatial, "Camera motion", "window camera tilt depth parallax horizon roll pose photo camera"),
        SettingMatch("Depth light and atmosphere", Page.Spatial, "Light and air", "depth light sun relight shading lighting haze fog mist dusk golden hour moonlight rim finger touch lamp atmosphere air photo light v3"),
        SettingMatch("Depth focus in the drawer", Page.Spatial, "Drawer focus", "drawer selective focus defocus blur near far foreground distance"),
        SettingMatch("Blur behind the subject", Page.Spatial, "Wallpaper layering", "background fog blur portrait foreground subject wallpaper"),
        SettingMatch("Clock learning across wallpapers", Page.Clock, "Memory", "learn cross wallpaper style placement ergonomic thumb memory carry"),
        SettingMatch("Wallpaper rotation learning", Page.Wallpaper, null, "taste learn keep skip rotation next wallpaper"),
        SettingMatch("Composed clock", Page.Clock, "Composition", "procedural generative typography font weight width regenerate lock digit motion animation per wallpaper"),
        SettingMatch("Split hours and minutes", Page.Clock, "Composition", "split clock two parts digits placement"),
        SettingMatch("Wallpaper playlists", Page.Wallpaper, "Playlists", "folder album local photos slideshow rotation images"),
        SettingMatch("Wallpaper location", Page.Wallpaper, "Show Paper wallpapers on", "Home only lock screen wallpaper"),
        SettingMatch("At a glance", Page.Home, "At a glance", "glance relevance situation meeting timer navigation delivery missed call reply suggestions actions shortcuts private hide details sensitive"),
        SettingMatch("Icon auto contrast", Page.Look, "Icons", "automatic contrast brightness flicker scrolling symbols dock drawer"),
        SettingMatch("Icons and glow", Page.Look, "Icons", "icon style color pack ring luminous duotone two tone glowing"),
        SettingMatch("Favourite wallpapers", Page.Wallpaper, "Favourites", "favorite favourite heart liked wallpapers only favourites never shown hidden banned not interested"),
        SettingMatch("Find wallpapers", Page.Wallpaper, "Find wallpapers", "search describe similar like this wallpaper understanding clip"),
        SettingMatch("Learn how I choose", Page.Privacy, "How you choose", "prediction learned ranking model suggestions dock"),
        SettingMatch("Icon look", Page.Look, "Icon look", "icon preset original wallpaper glass brand adaptive"),
        SettingMatch("Frosted glass panes", Page.Effects, "Frosted glass", "frost blur darkness clarity vibrancy grain edge light drawer station dock cards auto manual"),
        SettingMatch("Liquid response", Page.Effects, "Liquid response", "reactive touch finger light swell stretch gel squash sway tilt swipe velocity water ripple tap"),
        SettingMatch("Icon glass lens", Page.Effects, "Icon glass", "bead lens refraction frost rim tint icon glass glow diffusion symbol size"),
        SettingMatch("Icon pack", Page.Effects, "Icon glass", "icon pack lawnicons arcticons adw nova third party line"),
        SettingMatch("Background effect", Page.Effects, "Background", "blur dim zoom behind drawer station wallpaper focus"),
        SettingMatch("Glass clock and water", Page.Effects, "Clock glass and water", "liquid glass frosted clear finish submerged water flow motion slosh"),
        SettingMatch("Clock vibrancy and glow", Page.Effects, "Clock glass and water", "vibrancy glow bloom shine clock glass water submerged colour color vivid light halo caustics"),
        SettingMatch("Widget card background", Page.Effects, "Station and widgets", "widget card glass tinted none background"),
        SettingMatch("Dock position and size", Page.Home, "Dock", "alignment center right maximum apps adaptive dock icon mis tap suggestions"),
        SettingMatch("Dock icon glass", Page.Look, "Dock icons", "frosted dock icons glass tint sheen reflection opacity strength no base wallpaper color"),
        SettingMatch("Date and status placement", Page.Home, "Date and status", "battery headphones sound notification chips glance center bottom date"),
        SettingMatch("Home gestures", Page.Home, "Gestures", "double tap swipe pinch shortcuts two finger previous wallpaper"),
        SettingMatch("Drawer tint and glass", Page.Drawer, "Appearance", "transparent solid custom color background hex frosted wallpaper"),
        SettingMatch("Drawer icon glass", Page.Look, "Drawer icons", "frosted drawer icons sheen reflection strength no base wallpaper color"),
        SettingMatch("Drawer icon size and spacing", Page.Drawer, "Layout", "larger bigger comfortable compact grid size icon labels rows density"),
        SettingMatch("Drawer layout and suggestions", Page.Drawer, "Layout", "grid list number categories sort next up labels"),
        SettingMatch("Drawer keyboard and clipboard", Page.Drawer, "Search", "auto keyboard open typing paste clipboard"),
        SettingMatch("Station appearance", Page.Surfaces, "Cards", "color contrast wallpaper tint readable panel frosted backdrop"),
        SettingMatch("Station media tint", Page.Surfaces, "Media", "album art poster player color playing now"),
        SettingMatch("Long-press menu appearance", Page.Look, "Press and hold", "color contrast popup wallpaper tint shortcuts context menu"),
        SettingMatch("App and drawer animations", Page.Motion, "Transitions", "opening closing gesture speed adaptive settle reduce motion animation"),
        SettingMatch("Hidden apps", Page.Drawer, "Apps", "hide unhide never suggest exclude"),
        SettingMatch("Notification priority", Page.Notifications, "Needs you", "notification VIP important apps alerts"),
        SettingMatch("AI and providers", Page.Ai, null, "assistant on device local claude key"),
        SettingMatch("Privacy and backups", Page.Privacy, null, "export import erase reset learning privacy data backup restore"),
    )

    private fun matches(query: String): List<SettingMatch> {
        val words = query.lowercase().trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return targets.filter { target ->
            val text = "${target.title} ${target.page.title} ${target.terms}".lowercase()
            words.all { it in text }
        }.sortedByDescending { target -> words.count { it in target.title.lowercase() } }
    }

    private val defaults = AtmosSettings()

    /**
     * A "Reset section" action: [fields] copies this section's fields from one settings value into another,
     * so the same function resets (from the defaults) and undoes (from the values before).
     */
    private fun resetAction(label: String, done: String, fields: (to: AtmosSettings, from: AtmosSettings) -> AtmosSettings) =
        SectionAction(label, done = done) {
            val before = atmos.settings.settings.value
            atmos.settings.update { fields(it, defaults) }
            ({ atmos.settings.update { fields(it, before) } })
        }

    private fun pct(v: Float) = "${(v * 100).roundToInt()}%"
    private fun speedName(v: Float) = when { v <= 0f -> "Off"; v < 0.8f -> "Gentle"; v > 1.2f -> "Quick"; else -> "Balanced" }
    private fun shortTone(t: SurfaceTone) = when (t) { SurfaceTone.Wallpaper -> "Wallpaper"; SurfaceTone.Light -> "Light"; SurfaceTone.Dark -> "Dark" }
    @Composable private fun RowDivider() =
        HorizontalDivider(Modifier.padding(horizontal = RowPadding), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

    /** What the content area shows; a change of this is animated. */
    private data class Screen(val page: String?, val anchor: String?, val searching: Boolean)

    @Composable
    private fun SettingsScreen(wallpaper: AtmosPalette) {
        val gesturesShortcut = intent.getStringExtra("section") == "gestures"
        var page by rememberSaveable { mutableStateOf<String?>(if (gesturesShortcut) Page.Home.name else null) }
        var query by rememberSaveable { mutableStateOf("") }
        var searchOpen by rememberSaveable { mutableStateOf(false) }
        var anchor by rememberSaveable { mutableStateOf<String?>(if (gesturesShortcut) "Gestures" else null) }
        val pg = Page.entries.firstOrNull { it.name == page }
        val focus = LocalFocusManager.current
        val s by atmos.settings.settings.collectAsStateWithLifecycle()
        val snackbar = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        val undo = remember {
            SettingsUndo { text, back ->
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar(text, actionLabel = if (back != null) "Undo" else null, withDismissAction = back == null)
                    if (result == SnackbarResult.ActionPerformed) back?.invoke()
                }
            }
        }
        LaunchedEffect(message) { message?.let { message = null; snackbar.showSnackbar(it, withDismissAction = true) } }

        fun closeSearch() { focus.clearFocus(); query = ""; searchOpen = false }
        fun go(destination: Page?, section: String? = null) {
            closeSearch()
            anchor = section
            page = destination?.name
        }
        BackHandler(enabled = pg != null || query.isNotEmpty() || searchOpen) {
            if (query.isNotEmpty() || searchOpen) closeSearch() else go(pg?.parent)
        }
        val m = s.motionScale
        CompositionLocalProvider(LocalMotionScale provides m, LocalSettingsUndo provides undo) {
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                    if (pg == null) OverviewHeader(query, { query = it }) { focus.clearFocus() }
                    else PageBar(pg.title, searchOpen, query, { query = it },
                        onBack = { if (searchOpen) closeSearch() else go(pg.parent) },
                        onSearch = { searchOpen = true }, onDone = { focus.clearFocus() })
                    AnimatedContent(
                        targetState = Screen(page, anchor, query.isNotBlank()),
                        transitionSpec = { screenTransition(initialState, targetState, m) },
                        label = "settingsPage",
                        modifier = Modifier.fillMaxSize(),
                    ) { screen ->
                        val shown = Page.entries.firstOrNull { it.name == screen.page }
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
                            if (screen.searching) {
                                SearchResults(query) { go(it.page, it.section) }
                            } else if (shown == null) {
                                Overview { go(it) }
                            } else {
                                CompositionLocalProvider(LocalSectionTarget provides screen.anchor) {
                                    when (shown) {
                                        Page.Clock -> ClockPage()
                                        Page.Wallpaper -> WallpaperPage { go(Page.Spatial) }
                                        Page.Spatial -> SpatialPage()
                                        Page.Surfaces -> SurfacesPage(wallpaper)
                                        Page.Look -> LookPage()
                                        Page.Effects -> EffectsPage()
                                        Page.Motion -> MotionPage { go(Page.Effects, "Liquid response") }
                                        Page.Home -> HomePage()
                                        Page.Drawer -> DrawerPage()
                                        Page.Notifications -> NotificationsPage()
                                        Page.Ai -> AiSettings()
                                        Page.Privacy -> WhatItKnows()
                                        Page.Permissions -> app.atmos.settings.PermissionsPage()
                                    }
                                }
                            }
                        }
                    }
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(16.dp)) { data ->
                    val cs = MaterialTheme.colorScheme
                    Snackbar(data, shape = RoundedCornerShape(18.dp), containerColor = cs.onSurface, contentColor = cs.surface,
                        actionColor = lerp(cs.primary, cs.surface, 0.3f), dismissActionContentColor = cs.surface)
                }
            }
        }
    }

    /** Deeper pages slide in from the end, Back slides the other way; search cross-fades. Motion scale 0 = instant. */
    private fun screenTransition(from: Screen, to: Screen, motionScale: Float): ContentTransform {
        if (motionScale <= 0f) return EnterTransition.None togetherWith ExitTransition.None
        val fade = Springs.Fluid.spec<Float>(motionScale)
        val out = Springs.Snappy.spec<Float>(motionScale)
        val slide = Springs.Fluid.spec(motionScale, IntOffset(1, 1))
        fun depth(sc: Screen) = Page.entries.firstOrNull { it.name == sc.page }?.depth ?: 0
        return if (from.searching != to.searching || depth(from) == depth(to)) {
            fadeIn(fade) togetherWith fadeOut(out)
        } else {
            val forward = depth(to) > depth(from)
            (slideInHorizontally(slide) { w -> if (forward) w / 4 else -w / 4 } + fadeIn(fade)) togetherWith
                (slideOutHorizontally(slide) { w -> if (forward) -w / 6 else w / 6 } + fadeOut(out))
        }
    }

    @Composable
    private fun OverviewHeader(query: String, onQuery: (String) -> Unit, onDone: () -> Unit) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp)) {
            Text("Paper Launcher", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            Text("Settings", Modifier.padding(top = 2.dp, bottom = 14.dp), style = MaterialTheme.typography.displaySmall)
            SearchField(query, onQuery, onDone = onDone)
        }
    }

    /** Sub-pages: back, title and a search button that expands into the field. */
    @Composable
    private fun PageBar(title: String, searchOpen: Boolean, query: String, onQuery: (String) -> Unit,
        onBack: () -> Unit, onSearch: () -> Unit, onDone: () -> Unit) {
        val m = LocalMotionScale.current
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(SettingsIcons.Back, if (searchOpen) "Close search" else "Back") }
            AnimatedContent(searchOpen, Modifier.weight(1f), label = "pageBar", transitionSpec = {
                if (m <= 0f) EnterTransition.None togetherWith ExitTransition.None
                else fadeIn(Springs.Snappy.spec(m)) togetherWith fadeOut(Springs.Snappy.spec(m))
            }) { open ->
                if (open) {
                    SearchField(query, onQuery, Modifier.padding(end = 10.dp), autoFocus = true, onDone = onDone)
                } else Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.titleLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = onSearch) { Icon(SettingsIcons.Search, "Search settings") }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }

    @Composable
    private fun SearchResults(query: String, open: (SettingMatch) -> Unit) {
        val found = remember(query) { matches(query) }
        SettingsSection(if (found.isEmpty()) "No matching settings" else "Search results",
            if (found.isEmpty()) "Try a short term such as dock, gestures, spatial, or wallpaper." else null) {
            if (found.isEmpty()) InfoRow("Search covers every page: glass, icons, clock, drawer, privacy and more.", SettingsIcons.Search)
            found.forEach { result ->
                NavRow(result.title, listOfNotNull(result.page.title, result.section).joinToString("  ›  "), result.page.icon) { open(result) }
            }
        }
    }

    @Composable
    private fun Overview(open: (Page) -> Unit) {
        val s by atmos.settings.settings.collectAsStateWithLifecycle()
        val wall by atmos.wallpapers.config.collectAsStateWithLifecycle()
        val spatial = atmos.wallpapers.spatial
        val depthModel by spatial.depthModel.collectAsStateWithLifecycle()
        val depthOn by spatial.enabled.collectAsStateWithLifecycle()
        val depthStatus by spatial.status.collectAsStateWithLifecycle()
        val wallpapersOn = atmos.wallpapers.isActive()
        if (!isDefault || !wallpapersOn) SettingsSection(null) {
            if (!isDefault) SetupRow(SettingsIcons.Home, "Make Paper Launcher your home app", "Paper works best as your Home screen.", "Set") {
                requestRole.launch(getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_HOME))
            }
            if (!wallpapersOn) SetupRow(SettingsIcons.Wallpaper, "Turn on Paper wallpapers", "Glass, depth and the clock read your photos.", "Open") {
                open(Page.Wallpaper)
            }
        }
        val ready = depthStatus == app.atmos.wallpaper.SpatialDepth.Status.Ready
        val status = mapOf(
            Page.Home to "Dock ${if (s.dockAlignment == DockAlignment.Right) "on the right" else "centered"} · up to ${s.dockAppLimit} apps",
            Page.Drawer to "${if (s.drawerList) "List" else "Grid"} · ${s.drawerSpacing.label} · ${s.drawerTintMode.label} tint",
            Page.Surfaces to "${shortTone(s.stationSurfaceTone)} tone · ${pct(s.stationGlassDensity)} backing",
            Page.Clock to "Default face: ${app.atmos.ui.clock.ClockFace.parse(s.clockFace)?.label ?: "Auto"} · ${s.clockMode.name}",
            Page.Wallpaper to "Depth: " + (if (depthOn) depthModel.label.removePrefix("Depth Anything ") + " · " + (if (ready) "ready" else depthStatus.label.lowercase())
                else "off") + " · changes ${wall.rotation.label.lowercase()}",
            Page.Effects to "Glass: ${if (s.glassAutoDarkness) "Auto" else "Custom ${pct(s.glassDarkness)}"} · Liquid ${if (s.glassReactive) pct(s.liquidAmount) else "off"}",
            Page.Look to "${s.iconStyle.name} icons · glow ${if (s.glowSource == GlowSource.Off) "off" else pct(s.glowIntensity)}",
            Page.Motion to "Animation: ${speedName(s.motionScale)}",
            Page.Notifications to "Needs you: ${runCatching { NeedsSensitivity.valueOf(s.needsSensitivity) }.getOrDefault(NeedsSensitivity.Balanced).label}" +
                if (s.vips.isNotEmpty()) " · ${s.vips.size} VIP${if (s.vips.size == 1) "" else "s"}" else "",
        )
        listOf(
            "Launcher" to listOf(Page.Home, Page.Drawer, Page.Surfaces),
            "Customize" to listOf(Page.Clock, Page.Wallpaper, Page.Effects, Page.Look, Page.Motion),
            "Notifications and data" to listOf(Page.Notifications, Page.Permissions, Page.Ai, Page.Privacy),
        ).forEach { (group, entries) ->
            SettingsSection(group) {
                entries.forEach { p -> NavRow(p.title, status[p] ?: p.blurb, p.icon) { open(p) } }
            }
        }
        val version = remember { runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() }
        version?.let {
            Text("Paper Launcher $it · by Evan", Modifier.fillMaxWidth().padding(top = 22.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
    }

    @Composable
    private fun SetupRow(icon: ImageVector, title: String, body: String, action: String, onClick: () -> Unit) {
        RowShell(minHeight = 72.dp) {
            IconTile(icon, MaterialTheme.colorScheme.tertiary)
            Spacer(Modifier.width(14.dp))
            RowText(title, body, true, Modifier.weight(1f).padding(end = 10.dp))
            CardButton(action, onClick = onClick)
        }
    }

    // ------------------------------------------------------------------ Clock

    @Composable
    private fun ClockPage() {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        SettingsSection(null) {
            WallpaperHero("Preview on Home", "Your wallpaper, actual clock and live controls.")
            InfoRow("Change a face, size, layer, reflection or waterline on Home. Save for this photo or set a default.")
            ButtonRow {
                CardButton("Open live clock editor", SettingsIcons.Clock, modifier = Modifier.weight(1f)) {
                    startActivity(Intent(this@SettingsActivity, LauncherActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra("app.atmos.EDIT_CLOCK", true))
                }
            }
        }
        SettingsSection("Defaults", "Used for photos you haven't styled in the editor.") {
            SegmentedRow("Default clock size", ClockMode.entries, s.clockMode, { it.name }) { v -> store.update { it.copy(clockMode = v) } }
            DropdownRow("Default face", listOf("Auto") + app.atmos.ui.clock.ClockFace.entries.map { it.name }, s.clockFace,
                { n -> app.atmos.ui.clock.ClockFace.parse(n)?.label ?: "Auto (fits the wallpaper)" }) { v -> store.update { it.copy(clockFace = v) } }
            SliderRow("Perspective wrap", s.clockPerspectiveStrength, 0f..1f, ::pct, ends = "Flat" to "Wrapped") { v ->
                store.update { it.copy(clockPerspectiveStrength = v) }
            }
            SliderRow("Wallpaper tint in digits", s.clockInkTint, 0f..1f, ::pct, ends = "Neutral" to "Wallpaper") { v ->
                store.update { it.copy(clockInkTint = v) }
            }
        }
        SettingsSection("Composition", "Paper reads each photo (subject, space, lines, light, depth) and sets the clock's type, material and depth for it.") {
            ToggleRow("Composed clock", s.clockGenerative,
                supporting = "Weight, width, spacing, arrangement, perspective and material made for this wallpaper. Regenerate or lock it in the editor. Off: the fixed faces.") { v ->
                store.update { it.copy(clockGenerative = v) }
            }
            ToggleRow("Digit motion", s.clockDigitMotion, supporting = "Changed digits slide and soften into the next minute.") { v ->
                store.update { it.copy(clockDigitMotion = v) }
            }
            ToggleRow("Split hours and minutes around the subject", s.splitClock) { v -> store.update { it.copy(splitClock = v) } }
            ToggleRow("Allow diagonal placement", s.splitAnywhere, enabled = s.splitClock) { v -> store.update { it.copy(splitAnywhere = v) } }
            ToggleRow("Date and glance take the clock's type", s.glanceFollowsClock,
                supporting = "The line under the clock uses a quiet cut of the same typeface: its weight and width.") { v ->
                store.update { it.copy(glanceFollowsClock = v) }
            }
        }
        SettingsSection("Memory", "Your adjustments to the clock on a wallpaper are always kept for that wallpaper.") {
            ToggleRow("Keep clear of where I always move it", s.clockErgonomicLearning,
                supporting = "Learns the band you keep the clock within on every wallpaper (away from the top edge, your thumb or widgets).") { v ->
                store.update { it.copy(clockErgonomicLearning = v) }
            }
            ToggleRow("Carry my clock style to other wallpapers", s.clockStyleLearning,
                supporting = "Off: every wallpaper gets its own fresh composition. On: placement you chose on similar photos is preferred.") { v ->
                store.update { it.copy(clockStyleLearning = v) }
            }
        }
    }

    // ------------------------------------------------------------------ Spatial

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
        val depthModel by spatial.depthModel.collectAsStateWithLifecycle()
        SettingsSection("Depth Anything", "Optional model, downloaded once. Paper estimates depth on your phone, once per photo, and keeps the result. Photos are never uploaded.") {
            CaptionRow("Depth model")
            RadioRows(app.atmos.wallpaper.SpatialModel.entries, depthModel, { it.label },
                { m -> m.blurb + if (spatial.isDownloaded(m)) " · downloaded" else " · downloads when selected" }) { m -> spatial.selectModel(m) }
            if (spatialInstalled) {
                ToggleRow("Spatial wallpaper depth", spatialEnabled, icon = SettingsIcons.Layers) { spatial.enable(it) }
            } else {
                ButtonRow {
                    CardButton("Download model and enable", SettingsIcons.Download, modifier = Modifier.weight(1f),
                        enabled = spatialStatus != app.atmos.wallpaper.SpatialDepth.Status.Downloading) { spatial.downloadAndEnable() }
                }
            }
            RowShell(minHeight = 48.dp) {
                StatusDot(when (spatialStatus) {
                    app.atmos.wallpaper.SpatialDepth.Status.Ready -> Color(0xFF5BD38A)
                    app.atmos.wallpaper.SpatialDepth.Status.DownloadFailed, app.atmos.wallpaper.SpatialDepth.Status.Unavailable -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                })
                Spacer(Modifier.width(12.dp))
                RowText(spatialStatus.label, "Cached depth helps Paper find readable open space. Your manual position and layer still win.", true, Modifier.weight(1f))
            }
        }
        if (spatialInstalled && spatialEnabled) {
            SettingsSection("Camera motion") {
                SegmentedRow("Camera style", app.atmos.wallpaper.SpatialCamera.entries, spatialPrefs.camera,
                    { if (it == app.atmos.wallpaper.SpatialCamera.Window) "Window" else it.label },
                    supporting = "Window perspective gives near and far scenery different motion, limited near the edges.") {
                    value -> spatial.tune { it.copy(camera = value) }
                }
                SegmentedRow("Spatial movement", app.atmos.wallpaper.SpatialStrength.entries, spatialPrefs.strength, { it.label }) {
                    value -> spatial.tune { it.copy(strength = value) }
                }
                ToggleRow("Follow the photo's camera", spatialPrefs.photoCamera,
                    supporting = "Motion runs along the photo's own ground and turns around its horizon, read from depth.") { value ->
                    spatial.tune { it.copy(photoCamera = value) }
                }
            }
            SettingsSection("Light and air", "Effects read from this photo's depth. They move only when the wallpaper does.") {
                SliderRow("Depth light", spatialPrefs.depthLight, 0f..1f, { if (it <= 0.005f) "Off" else pct(it) }, ends = "Off" to "Vivid",
                    supporting = "Ridges, faces and trunks catch light as the sun moves through the day and as you tilt.") { value ->
                    spatial.tune { it.copy(depthLight = value) }
                }
                SegmentedRow("Light", app.atmos.wallpaper.SpatialLightStyle.entries, spatialPrefs.lightStyle,
                    { if (it == app.atmos.wallpaper.SpatialLightStyle.Golden) "Golden" else if (it == app.atmos.wallpaper.SpatialLightStyle.Moon) "Moon" else if (it == app.atmos.wallpaper.SpatialLightStyle.Rim) "Rim" else it.label },
                    supporting = spatialPrefs.lightStyle.blurb, enabled = spatialPrefs.depthLight > 0f) { value ->
                    spatial.tune { it.copy(lightStyle = value) }
                }
                ToggleRow("Light follows your finger", spatialPrefs.touchLight, enabled = spatialPrefs.depthLight > 0f,
                    supporting = "While you touch the screen, the photo's surfaces turn toward your finger as if it were a lamp.") { value ->
                    spatial.tune { it.copy(touchLight = value) }
                }
                ToggleRow("Start from the photo's own light", spatialPrefs.photoLight, enabled = spatialPrefs.depthLight > 0f && spatialPrefs.lightStyle == app.atmos.wallpaper.SpatialLightStyle.Natural,
                    supporting = spatialResult?.geometry?.let { g ->
                        if (g.lightConfidence > 0.25f) "Read from this photo: light from the " + (if (g.lightX < -0.3f) "left" else if (g.lightX > 0.3f) "right" else "top") + "."
                        else "This photo's light is soft; Paper follows the time of day."
                    } ?: "Paper reads which side the photo was lit from.") { value ->
                    spatial.tune { it.copy(photoLight = value) }
                }
                SliderRow("Atmosphere", spatialPrefs.atmosphere, 0f..1f, { if (it <= 0.005f) "Off" else pct(it) }, ends = "Clear" to "Hazy",
                    supporting = "The distance takes on the colour of its own air.") { value ->
                    spatial.tune { it.copy(atmosphere = value) }
                }
                SegmentedRow("Air", app.atmos.wallpaper.SpatialAirStyle.entries, spatialPrefs.airStyle, { it.label },
                    supporting = spatialPrefs.airStyle.blurb, enabled = spatialPrefs.atmosphere > 0f) { value ->
                    spatial.tune { it.copy(airStyle = value) }
                }
            }
            SettingsSection("Clock depth") {
                ToggleRow("Use depth to fit the clock", spatialPrefs.adaptiveClock) { value -> spatial.tune { it.copy(adaptiveClock = value) } }
                ToggleRow("Protect the main subject", spatialPrefs.protectClockSubject, enabled = spatialPrefs.adaptiveClock) { value ->
                    spatial.tune { it.copy(protectClockSubject = value) }
                }
                AdvancedGroup("Foreground overlap, perspective and masking") {
                    ToggleRow("Allow foreground overlap in Auto", spatialPrefs.spatialClockOverlap) { value ->
                        spatial.tune { it.copy(spatialClockOverlap = value) }
                    }
                    ToggleRow("Let Perspective follow the surface", spatialPrefs.spatialClockPerspective) { value ->
                        spatial.tune { it.copy(spatialClockPerspective = value) }
                    }
                    CaptionRow("Foreground in front of the clock")
                    RadioRows(app.atmos.wallpaper.SpatialClockMask.entries, spatialPrefs.clockMask, { it.label }, { null }) { value ->
                        spatial.tune { it.copy(clockMask = value) }
                    }
                    if (spatialPrefs.clockMask == app.atmos.wallpaper.SpatialClockMask.DepthOnly) {
                        InfoRow("Depth Anything estimates distance, not object outlines. Paper leaves digits unobstructed when it can’t find a distinct foreground.")
                        if (spatialResult?.clockMask == app.atmos.wallpaper.SpatialClockMask.DepthOnly && spatialResult?.foreground == null)
                            InfoRow("No clear foreground in this photo. Spatial motion still works.")
                    }
                }
            }
            SettingsSection("Drawer focus") {
                ToggleRow("Use depth focus in the drawer", spatialPrefs.drawerFocus,
                    supporting = "Keeps one depth sharp behind the frosted drawer. Doesn’t blur Home or rerun the model.") {
                    value -> spatial.tune { it.copy(drawerFocus = value) }
                }
                Reveal(spatialPrefs.drawerFocus) {
                    RowDivider()
                    SegmentedRow("Keep in focus", app.atmos.wallpaper.FocusPlane.entries, spatialPrefs.drawerFocusPlane, { it.label }) {
                        value -> spatial.tune { it.copy(drawerFocusPlane = value) }
                    }
                    RowDivider()
                    SliderRow("Focus strength", spatialPrefs.drawerFocusStrength, 0f..1f, ::pct) { value ->
                        spatial.tune { it.copy(drawerFocusStrength = value) }
                    }
                }
            }
        }
        SettingsSection("Wallpaper layering") {
            ToggleRow("Subject steps in front of the clock", s.depthEffect) { v -> store.update { it.copy(depthEffect = v) } }
            ToggleRow("Blur behind the subject", s.depthBlur, enabled = s.depthEffect) { v -> store.update { it.copy(depthBlur = v) } }
            ToggleRow("Move wallpaper and clock when you tilt", s.tiltParallax) { v -> store.update { it.copy(tiltParallax = v) } }
        }
    }

    // ------------------------------------------------------------------ Station

    @Composable
    private fun SurfacesPage(wallpaper: AtmosPalette) {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        var density by remember(s.stationGlassDensity) { mutableStateOf(s.stationGlassDensity) }
        SettingsSection("Cards", "How Station cards sit on your wallpaper.") {
            val station = remember(wallpaper, s.stationSurfaceTone, density) { stationSurfaceColors(wallpaper, s.stationSurfaceTone, density) }
            val c = station.palette
            StationPreview(station.veil, c.onGlass, c.onGlassMuted, c.accent, c.glassEdge)
            SegmentedRow("Station tone", SurfaceTone.entries, s.stationSurfaceTone, ::shortTone) { v -> store.update { it.copy(stationSurfaceTone = v) } }
            SliderRow("Station card backing", s.stationGlassDensity, 0f..1f, ::pct, onLive = { density = it }) {
                value -> store.update { it.copy(stationGlassDensity = value) }
            }
            ToggleRow("One column for Station cards", s.stationSingleColumn) { v -> store.update { it.copy(stationSingleColumn = v) } }
        }
        SettingsSection("Media") {
            SliderRow("Album art tint", s.mediaArtTint, 0f..1f, ::pct,
                supporting = "Album art stays in the thumbnail. 0% keeps the regular Station glass.") {
                value -> store.update { it.copy(mediaArtTint = value) }
            }
        }
    }

    // ------------------------------------------------------------------ Wallpaper

    @Composable
    private fun WallpaperPage(openSpatial: () -> Unit) {
        val s by atmos.settings.settings.collectAsStateWithLifecycle()
        val wall by atmos.wallpapers.config.collectAsStateWithLifecycle()
        val systemOn = remember { atmos.wallpapers.systemActive() }
        val spatial = atmos.wallpapers.spatial
        val depthModel by spatial.depthModel.collectAsStateWithLifecycle()
        val depthOn by spatial.enabled.collectAsStateWithLifecycle()
        val depthStatus by spatial.status.collectAsStateWithLifecycle()
        SettingsSection(null) {
            NavRow("Spatial depth", if (depthOn) "${depthModel.label} · ${depthStatus.label}" else "Off · Depth Anything, layering and wallpaper motion",
                SettingsIcons.Layers, onClick = openSpatial)
        }
        SettingsSection("Show Paper wallpapers on",
            if (s.wallpaperHomeOnly) "Paper draws its wallpapers on Home itself. Your lock screen keeps the wallpaper set in the phone's settings" +
                (if (systemOn) " (right now still the Paper Launcher live wallpaper: pick another one there)." else ".")
            else if (systemOn) "Paper is the phone's live wallpaper, on Home and the lock screen." else "Pick Paper Launcher in the wallpaper picker that opens.") {
            SegmentedRow("Where", listOf(false, true), s.wallpaperHomeOnly, { if (it) "Home only" else "Home and lock screen" }) { homeOnly ->
                atmos.settings.update { it.copy(wallpaperHomeOnly = homeOnly) }
                if (!homeOnly && !atmos.wallpapers.systemActive()) runCatching { startActivity(atmos.wallpapers.liveWallpaperIntent()) }
            }
        }
        SettingsSection("Changing") {
            DropdownRow("Change every", Rotation.entries, wall.rotation, { it.label }) { atmos.wallpapers.setRotation(it) }
            SegmentedRow("Order", Order.entries, wall.order, { it.label }) { atmos.wallpapers.setOrder(it) }
            ToggleRow("Darker wallpapers at night", wall.nightDarker) { atmos.wallpapers.setNightDarker(it) }
            ToggleRow("Learn from what I keep and skip", wall.tasteRotation,
                supporting = "Steers which wallpaper comes next. It never changes how Paper designs around a wallpaper.") { atmos.wallpapers.setTasteRotation(it) }
            AdvancedGroup("System theme colors") {
                DropdownRow("Update system colors", ColorPolicy.entries, wall.colorPolicy, { it.label },
                    supporting = "Each update makes open apps reload their colors.") { atmos.wallpapers.setColorPolicy(it) }
            }
        }
        app.atmos.settings.WallpaperFinder()
        SettingsSection("Playlists") {
            DropdownRow("Playlist", wall.playlists, wall.playlists.first { it.id == wall.active }, { it.name }) { atmos.wallpapers.setActivePlaylist(it.id) }
            var smartName by remember { mutableStateOf("") }
            var smartQuery by remember { mutableStateOf("") }
            Column(Modifier.fillMaxWidth().padding(horizontal = RowPadding, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RowText("Smart playlist by description", "Uses on-device scene tags. Try \"dark nature\", \"calm sky\", \"no people\", \"colorful\".")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(smartName, { smartName = it }, label = { Text("Name") }, modifier = Modifier.weight(1f), singleLine = true,
                        shape = RoundedCornerShape(14.dp))
                    OutlinedTextField(smartQuery, { smartQuery = it }, label = { Text("Description") }, modifier = Modifier.weight(1.4f), singleLine = true,
                        shape = RoundedCornerShape(14.dp))
                }
                CardButton("Create playlist", tonal = true, enabled = smartQuery.isNotBlank()) {
                    if (smartQuery.isNotBlank()) {
                        val all = wall.playlists.first { it.id == "main" }
                        atmos.wallpapers.upsertPlaylist(Playlist("q" + System.currentTimeMillis(), smartName.ifBlank { smartQuery }, all.folders, all.images, smartQuery))
                        smartName = ""; smartQuery = ""
                    }
                }
            }
        }
        val undo = LocalSettingsUndo.current
        SettingsSection("Sets for situations and moods", "A playlist with a situation or mood takes over then, from the next screen-off.") {
            val extra = wall.playlists.filter { it.id != "main" }
            if (extra.isEmpty()) InfoRow("Create a smart playlist above, then pick when it plays: calm photos at work, darker ones at wind-down.")
            extra.forEach { p ->
                Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                    ItemRow(p.name, p.query.takeIf { it.isNotBlank() }?.let { "\"$it\"" }, "Delete", destructive = true) {
                        atmos.wallpapers.deletePlaylist(p.id)
                        undo.show("Playlist deleted") { atmos.wallpapers.upsertPlaylist(p) }
                    }
                    val options = atmos.contextEngine.situations + (Moods.builtIn + s.customMoods).map { "mood:" + it.name }
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = RowPadding), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        options.forEach { o ->
                            val on = o in p.whenContexts
                            FilterChip(selected = on, onClick = { atmos.wallpapers.setPlaylistContexts(p.id, if (on) p.whenContexts - o else p.whenContexts + o) },
                                label = { Text(o.removePrefix("mood:").let { if (o.startsWith("mood:")) "$it mood" else it }) },
                                shape = RoundedCornerShape(12.dp), colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = lerp(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.primary, 0.3f)))
                        }
                    }
                }
            }
        }
        val wallEntries by atmos.wallpapers.entries.collectAsStateWithLifecycle()
        val favs = remember(wall, wallEntries) { atmos.wallpapers.favoriteEntries(wall).map { it.id } }
        SettingsSection("Favourites", if (favs.isEmpty()) "Tap the heart in the wallpaper sheet to keep one here." else "Tap one to show it now.") {
            if (favs.isNotEmpty()) app.atmos.settings.Thumbs(favs) { atmos.wallpapers.select(it) }
            ToggleRow("Rotate only through favourites", wall.favoritesOnly, enabled = favs.isNotEmpty()) { atmos.wallpapers.setFavoritesOnly(it) }
        }
        val hidden = remember(wall, wallEntries) { atmos.wallpapers.bannedEntries(wall).map { it.id } }
        if (hidden.isNotEmpty()) SettingsSection("Never shown", "Tap one to show it again.") {
            app.atmos.settings.Thumbs(hidden) { atmos.wallpapers.unban(it) }
        }
    }

    // ------------------------------------------------------------------ Icons & Glass

    @Composable
    private fun LookPage() {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        var draft by remember(s) { mutableStateOf(s) }
        val dock = s.dockIconBaseStyle ?: (if (s.dockIconGlass && s.iconStyle == IconStyle.Line) IconBaseStyle.Frosted else IconBaseStyle.None)
        val drawer = s.drawerIconBaseStyle ?: (if (s.drawerIconGlass) IconBaseStyle.Lens else IconBaseStyle.None)
        fun look(base: IconBaseStyle, ink: IconInkStyle, strength: Float, backing: Boolean) = IconLook(
            draft.iconStyle, base, ink, draft.glowSource, draft.glowIntensity, draft.glowDiffusion, draft.iconSymbolScale, strength,
            draft.lensRefraction, draft.lensFrost, draft.lensRim, draft.lensTint, backing, size = 46.dp, autoContrast = draft.iconAutoContrast)
        SettingsSection(null) {
            IconPreview(listOf(
                "Dock" to look(dock, draft.dockIconInk, draft.dockIconGlassStrength, false),
                "Drawer" to look(drawer, draft.drawerIconInk, draft.drawerIconGlassStrength, draft.drawerLensDarkBacking),
            ))
        }
        SettingsSection("Icon look", "One tap sets the style, base, colour and glow below.") {
            val preset = app.atmos.data.IconPreset.of(s)
            RadioRows<app.atmos.data.IconPreset?>(app.atmos.data.IconPreset.entries, preset, { it?.label.orEmpty() }, { it?.blurb }) { p ->
                if (p != null) store.update { p.apply(it) }
            }
            if (preset == null) InfoRow("Custom: your own mix of the settings below.")
        }
        SettingsSection("Icons") {
            SegmentedRow("Icon style", IconStyle.entries, s.iconStyle, { it.name }) { v -> store.update { it.copy(iconStyle = v) } }
            ToggleRow("Icon auto contrast", s.iconAutoContrast,
                supporting = "Adjusts Auto and Wallpaper symbols to the light behind each icon. Turn off for a steady color everywhere.") { v ->
                store.update { it.copy(iconAutoContrast = v) }
            }
            SegmentedRow("Glow", GlowSource.entries, s.glowSource, { if (it == GlowSource.App) "App color" else it.name }) { v -> store.update { it.copy(glowSource = v) } }
            Reveal(s.glowSource != GlowSource.Off) {
                RowDivider()
                SliderRow("Glow strength", s.glowIntensity, 0f..1f, ::pct, onLive = { v -> draft = draft.copy(glowIntensity = v) }) { v ->
                    store.update { it.copy(glowIntensity = v) }
                }
            }
        }
        SettingsSection("Dock icons") {
            SegmentedRow("Dock icon base", IconBaseStyle.entries, dock, { it.name }) { v -> store.update { it.copy(dockIconBaseStyle = v) } }
            Reveal(dock != IconBaseStyle.None) {
                SliderRow("Dock icon glass strength", s.dockIconGlassStrength, 0.25f..1.25f, ::pct,
                    onLive = { v -> draft = draft.copy(dockIconGlassStrength = v) }) { v -> store.update { it.copy(dockIconGlassStrength = v) } }
            }
            DropdownRow("Dock icon color", IconInkStyle.entries, s.dockIconInk, ::inkLabel, supporting = inkHint(s.dockIconInk)) { v ->
                store.update { it.copy(dockIconInk = v) }
            }
        }
        SettingsSection("Drawer icons") {
            SegmentedRow("Drawer icon base", IconBaseStyle.entries, drawer, { it.name }) { v -> store.update { it.copy(drawerIconBaseStyle = v) } }
            Reveal(drawer != IconBaseStyle.None) {
                SliderRow("Drawer icon glass strength", s.drawerIconGlassStrength, 0.25f..1.25f, ::pct,
                    onLive = { v -> draft = draft.copy(drawerIconGlassStrength = v) }) { v -> store.update { it.copy(drawerIconGlassStrength = v) } }
            }
            DropdownRow("Drawer icon color", IconInkStyle.entries, s.drawerIconInk, ::inkLabel, supporting = inkHint(s.drawerIconInk)) { v ->
                store.update { it.copy(drawerIconInk = v) }
            }
            Reveal(drawer == IconBaseStyle.Lens) {
                ToggleRow("Lens contrast backing", s.drawerLensDarkBacking, supporting = "When off, Lens keeps its glass without a dark fill.") { v ->
                    store.update { it.copy(drawerLensDarkBacking = v) }
                }
            }
        }
        SettingsSection("Press and hold", "The menu uses one tint per wallpaper.") {
            SegmentedRow("Menu text and glass tone", SurfaceTone.entries, s.menuSurfaceTone, ::shortTone) { v -> store.update { it.copy(menuSurfaceTone = v) } }
            SliderRow("Backing behind menu labels", s.menuGlassDensity, 0f..1f, ::pct, supporting = "Support under the labels, not the glass itself.") {
                value -> store.update { it.copy(menuGlassDensity = value) }
            }
        }
        SettingsSection("Mood") {
            DropdownRow("Mood", Moods.builtIn.map { it.name } + s.customMoods.map { it.name }, s.mood, { it }) { name ->
                Moods.find(name, s.customMoods)?.let { m -> store.update { Moods.apply(it, m) } }
            }
            ToggleRow("Night mood from 22:00 to 06:00", s.autoNightMood) { v -> store.update { it.copy(autoNightMood = v) } }
            ToggleRow("Dim and warm late at night", s.nightDim) { v -> store.update { it.copy(nightDim = v) } }
        }
    }

    // ------------------------------------------------------------------ Glass & effects

    /** Every glass and effect in one place. Auto by default; the essentials up front, fine-tuning under Advanced. */
    @Composable
    private fun EffectsPage() {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        // A draft that follows the sliders while they are held, so previews react before anything is saved.
        var draft by remember(s) { mutableStateOf(s) }

        SettingsSection("Frosted glass", "One material for the drawer, Station, dock, search and cards.",
            actions = listOf(resetAction("Reset frosted glass", "Frosted glass reset") { to, from -> to.copy(
                glassAutoDarkness = from.glassAutoDarkness, glassDarkness = from.glassDarkness, glassClarity = from.glassClarity,
                glassBlur = from.glassBlur, glassVibrancy = from.glassVibrancy, glassEdgeLight = from.glassEdgeLight,
                glassThickness = from.glassThickness, glassGrain = from.glassGrain) })) {
            GlassPreview(GlassLookPreview(draft.glassAutoDarkness, draft.glassDarkness, draft.glassClarity, draft.glassBlur,
                draft.glassVibrancy, draft.glassEdgeLight, draft.glassThickness, draft.glassGrain))
            SegmentedRow("Darkness", listOf(true, false), s.glassAutoDarkness, { if (it) "Auto" else "Custom" },
                supporting = if (s.glassAutoDarkness) "Follows the wallpaper so text stays readable over each pane." else "One fixed darkness everywhere.") { v ->
                store.update { it.copy(glassAutoDarkness = v) }
            }
            if (s.glassAutoDarkness) {
                SliderRow("Clarity", s.glassClarity, 0f..1f, ::pct, supporting = "How much of the picture shows through",
                    onLive = { v -> draft = draft.copy(glassClarity = v) }) { v -> store.update { it.copy(glassClarity = v) } }
            } else {
                SliderRow("Darkness", s.glassDarkness, 0f..1f, ::pct,
                    onLive = { v -> draft = draft.copy(glassDarkness = v) }) { v -> store.update { it.copy(glassDarkness = v) } }
            }
            SliderRow("Blur", s.glassBlur, 0f..1f, ::pct, onLive = { v -> draft = draft.copy(glassBlur = v) }) { v -> store.update { it.copy(glassBlur = v) } }
            AdvancedGroup("Colour, edge light, thick edge and grain") {
                SliderRow("Colour (vibrancy)", s.glassVibrancy, 0f..1f, ::pct, onLive = { v -> draft = draft.copy(glassVibrancy = v) }) { v ->
                    store.update { it.copy(glassVibrancy = v) }
                }
                SliderRow("Edge light", s.glassEdgeLight, 0f..1f, ::pct, onLive = { v -> draft = draft.copy(glassEdgeLight = v) }) { v ->
                    store.update { it.copy(glassEdgeLight = v) }
                }
                SliderRow("Thick edge (refraction)", s.glassThickness, 0f..1f, ::pct, onLive = { v -> draft = draft.copy(glassThickness = v) }) { v ->
                    store.update { it.copy(glassThickness = v) }
                }
                SliderRow("Grain", s.glassGrain, 0f..1f, ::pct, onLive = { v -> draft = draft.copy(glassGrain = v) }) { v ->
                    store.update { it.copy(glassGrain = v) }
                }
            }
        }

        LiquidResponseSection(s, draft) { draft = it }

        SettingsSection("Icon glass", "Glowing symbols, and Lens beads that bend the wallpaper (Android 13+).",
            actions = listOf(resetAction("Reset icon glass", "Icon glass reset") { to, from -> to.copy(
                lensRefraction = from.lensRefraction, lensFrost = from.lensFrost, lensRim = from.lensRim, lensTint = from.lensTint,
                iconSymbolScale = from.iconSymbolScale, glowDiffusion = from.glowDiffusion) })) {
            IconPreview(listOf(null to IconLook(draft.iconStyle, IconBaseStyle.Lens, IconInkStyle.Auto, draft.glowSource, draft.glowIntensity,
                draft.glowDiffusion, draft.iconSymbolScale, 1f, draft.lensRefraction, draft.lensFrost, draft.lensRim, draft.lensTint, false, 54.dp, autoContrast = draft.iconAutoContrast)),
                "Preview of Lens icons")
            SliderRow("Symbol size", s.iconSymbolScale, 0.6f..1.4f, ::pct, onLive = { v -> draft = draft.copy(iconSymbolScale = v) }) { v ->
                store.update { it.copy(iconSymbolScale = v) }
            }
            SliderRow("Glow diffusion", s.glowDiffusion, 0f..1f, ::pct, ends = "Tight" to "Soft", onLive = { v -> draft = draft.copy(glowDiffusion = v) }) { v ->
                store.update { it.copy(glowDiffusion = v) }
            }
            val packs = remember { atmos.icons.packs.installed() }
            val packOptions = listOf("") + packs.map { it.pkg }
            DropdownRow("Icon pack", packOptions, s.iconPack.takeIf { it in packOptions } ?: "",
                { pkg -> if (pkg.isEmpty()) "App icons" else packs.first { it.pkg == pkg }.let { it.label + if (it.line) " (line)" else "" } },
                supporting = if (packs.isEmpty()) "None installed. Lawnicons and Arcticons work best: they become glowing, wallpaper-tinted symbols."
                    else "Line packs become glowing, wallpaper-tinted symbols. Uncovered apps keep their icon.") { v ->
                store.update { it.copy(iconPack = v) }; atmos.icons.clear()
            }
            AdvancedGroup("Refraction, frost, rim light and tint", title = "Lens beads") {
                SliderRow("Refraction", s.lensRefraction, 0f..1f, ::pct, onLive = { v -> draft = draft.copy(lensRefraction = v) }) { v ->
                    store.update { it.copy(lensRefraction = v) }
                }
                SliderRow("Frost inside the bead", s.lensFrost, 0f..1f, ::pct, onLive = { v -> draft = draft.copy(lensFrost = v) }) { v ->
                    store.update { it.copy(lensFrost = v) }
                }
                SliderRow("Rim light and glint", s.lensRim, 0f..1f, ::pct, onLive = { v -> draft = draft.copy(lensRim = v) }) { v ->
                    store.update { it.copy(lensRim = v) }
                }
                SliderRow("Tint (for symbol contrast)", s.lensTint, 0f..1f, ::pct, onLive = { v -> draft = draft.copy(lensTint = v) }) { v ->
                    store.update { it.copy(lensTint = v) }
                }
                InfoRow("Choose Lens under Icons & Glass for the dock or the drawer.")
            }
        }

        SettingsSection("Background", "What the wallpaper does while the drawer or Station is open.",
            actions = listOf(resetAction("Reset background", "Background reset") { to, from ->
                to.copy(bgBlur = from.bgBlur, bgDim = from.bgDim, bgZoom = from.bgZoom) })) {
            BackgroundPreview(draft.bgBlur, draft.bgDim, draft.bgZoom)
            SliderRow("Blur", s.bgBlur, 0f..1f, ::pct, onLive = { v -> draft = draft.copy(bgBlur = v) }) { v -> store.update { it.copy(bgBlur = v) } }
            SliderRow("Dim", s.bgDim, 0f..1f, ::pct, onLive = { v -> draft = draft.copy(bgDim = v) }) { v -> store.update { it.copy(bgDim = v) } }
            SliderRow("Zoom", s.bgZoom, 0f..1f, ::pct, onLive = { v -> draft = draft.copy(bgZoom = v) }) { v -> store.update { it.copy(bgZoom = v) } }
            ToggleRow("Drawer springs when it opens", s.drawerBounce) { v -> store.update { it.copy(drawerBounce = v) } }
        }

        SettingsSection("Clock glass and water") {
            SliderRow("Liquid Glass finish", s.clockGlassFrost, 0f..1f,
                { if (it < 0.15f) "Clear" else if (it > 0.85f) "Frosted" else pct(it) }, ends = "Clear" to "Frosted",
                supporting = "Clear bends the sharp picture through the digits; frosted shows a soft reflection of what is behind them.") { v ->
                store.update { it.copy(clockGlassFrost = v) }
            }
            ToggleRow("Submerged water keeps flowing", s.waterFlow, supporting = "Only while Home is on screen; stops in Battery Saver.") { v ->
                store.update { it.copy(waterFlow = v) }
            }
            ToggleRow("Water sloshes when the phone moves", s.waterMotion) { v -> store.update { it.copy(waterMotion = v) } }
            SliderRow("Vibrancy", s.clockGlassVibrancy, 0f..1f, { if (it < 0.01f) "Off" else pct(it) }, ends = "Natural" to "Vivid",
                supporting = "Lifts the colour seen through Liquid glass and Submerged digits so they stand out; more on dark photos, highlights kept.") { v ->
                store.update { it.copy(clockGlassVibrancy = v) }
            }
            SliderRow("Glow", s.clockGlassGlow, 0f..1f, { if (it < 0.01f) "Off" else pct(it) }, ends = "None" to "Radiant",
                supporting = "A lit edge, soft inner light and a bloom in the wallpaper's colour; Submerged also casts moving caustics while the water flows. Off in Battery Saver.") { v ->
                store.update { it.copy(clockGlassGlow = v) }
            }
        }

        SettingsSection("Station and widgets") {
            SegmentedRow("Widget card", listOf("Glass", "Tinted", "None"), s.widgetBackground, { it }) { v -> store.update { it.copy(widgetBackground = v) } }
            SliderRow("Album art lighting on the media card", s.mediaArtTint, 0f..1f, ::pct) { v -> store.update { it.copy(mediaArtTint = v) } }
        }
    }

    /** The liquid response: touch-lit glass, swelling and stretching surfaces, gel icons, swaying layers. */
    @Composable
    private fun LiquidResponseSection(s: AtmosSettings, draft: AtmosSettings, onDraft: (AtmosSettings) -> Unit) {
        val store = atmos.settings
        SettingsSection("Liquid response",
            "Glass lights up under your finger, surfaces swell and stretch as you drag, icons squash like gel, and swipes and tilt make the layers sway.",
            actions = listOf(resetAction("Reset liquid response", "Liquid response reset") { to, from ->
                to.copy(glassReactive = from.glassReactive, liquidAmount = from.liquidAmount, touchRipples = from.touchRipples) })) {
            LiquidPreview(s.glassReactive, draft.liquidAmount, s.motionScale)
            ToggleRow("Liquid response", s.glassReactive, icon = SettingsIcons.Water,
                supporting = if (s.motionScale <= 0f) "Needs animations: Animation speed is Off." else null) { v ->
                store.update { it.copy(glassReactive = v) }
            }
            Reveal(s.glassReactive) {
                RowDivider()
                SliderRow("Response strength", s.liquidAmount, 0f..1f, ::pct, ends = "Subtle" to "Fluid",
                    onLive = { v -> onDraft(draft.copy(liquidAmount = v)) }) { v -> store.update { it.copy(liquidAmount = v) } }
                RowDivider()
                ToggleRow("Tap ripples", s.touchRipples, supporting = "A tap also sends a ripple through the glass.") { v ->
                    store.update { it.copy(touchRipples = v) }
                }
            }
        }
    }

    // ------------------------------------------------------------------ Motion

    @Composable
    private fun MotionPage(openLiquid: () -> Unit) {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        val blurSupported = remember { getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled }
        val speeds = listOf(0f, 0.65f, 1f, 1.4f)
        SettingsSection("Transitions", "Drawer open and close follow your finger; release speed and distance decide how fast they finish.") {
            MotionPreview(s.motionScale)
            SegmentedRow("Animation speed", speeds, speeds.minBy { abs(it - s.motionScale) }, ::speedName) { v ->
                store.update { it.copy(motionScale = v) }
            }
            ToggleRow("App launch and Home return motion", s.animateAppTransitions, enabled = s.motionScale > 0f) { v ->
                store.update { it.copy(animateAppTransitions = v) }
            }
        }
        SettingsSection("Liquid response") {
            ToggleRow("Liquid response", s.glassReactive, icon = SettingsIcons.Water,
                supporting = "Touch-lit glass, gel icons and swaying layers. Turn off for a still screen.") { v ->
                store.update { it.copy(glassReactive = v) }
            }
            NavRow("Response strength and tap ripples",
                if (s.glassReactive) "Strength ${pct(s.liquidAmount)} · tap ripples ${if (s.touchRipples) "on" else "off"}" else "Off", null, onClick = openLiquid)
        }
        SettingsSection("Visibility") {
            ToggleRow("Thicker glass in bright sunlight", s.outdoorGlass) { v -> store.update { it.copy(outdoorGlass = v) } }
            ToggleRow(if (blurSupported) "System blur behind the drawer" else "System blur (not supported on this phone)", s.systemBlur && blurSupported, enabled = blurSupported) { v ->
                store.update { it.copy(systemBlur = v) }
            }
        }
    }

    // ------------------------------------------------------------------ Home & Dock

    @Composable
    private fun HomePage() {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        val apps by atmos.apps.apps.collectAsStateWithLifecycle()
        var iconDp by remember(s.dockIconDp) { mutableStateOf(s.dockIconDp.toFloat()) }
        val actions = buildList {
            add(SectionAction("Reset dock icon size", done = "Dock icon size reset") {
                val before = store.settings.value
                store.update { it.copy(dockIconDp = DEFAULT_DOCK_ICON_DP, dockBoost = 0, mistapScore = 0f) }
                ({ store.update { it.copy(dockIconDp = before.dockIconDp, dockBoost = before.dockBoost, mistapScore = before.mistapScore) } })
            })
            if (s.adaptiveDockSize && s.dockBoost > 0) add(SectionAction("Reset mis-tap growth", done = "Mis-tap growth reset") {
                val before = store.settings.value
                store.update { it.copy(dockBoost = 0, mistapScore = 0f) }
                ({ store.update { it.copy(dockBoost = before.dockBoost, mistapScore = before.mistapScore) } })
            })
        }
        SettingsSection("Dock", actions = actions) {
            val base = s.dockIconBaseStyle ?: (if (s.dockIconGlass && s.iconStyle == IconStyle.Line) IconBaseStyle.Frosted else IconBaseStyle.None)
            DockPreview(iconDp, s.dockAppLimit, s.dockAlignment == DockAlignment.Right, s.dockBackground,
                IconLook(s.iconStyle, base, s.dockIconInk, s.glowSource, s.glowIntensity, s.glowDiffusion, s.iconSymbolScale, s.dockIconGlassStrength,
                    s.lensRefraction, s.lensFrost, s.lensRim, s.lensTint, autoContrast = s.iconAutoContrast))
            SegmentedRow("Position", DockAlignment.entries, s.dockAlignment, { if (it == DockAlignment.Right) "Right side" else "Centered" }) { v ->
                store.update { it.copy(dockAlignment = v) }
            }
            SegmentedRow("Maximum apps", (1..MAX_PREDICTED_DOCK_APPS).toList(), s.dockAppLimit, { it.toString() },
                supporting = "A maximum, not a quota. Only strong predictions appear.") { v ->
                store.update { it.copy(dockAppLimit = v) }
            }
            SliderRow("Icon size", s.dockIconDp.toFloat(), 38f..62f, { "${it.roundToInt()} dp" }, onLive = { iconDp = it }) { v ->
                store.update { it.copy(dockIconDp = v.roundToInt()) }
            }
            ToggleRow("Glass panel behind the dock", s.dockBackground) { v -> store.update { it.copy(dockBackground = v) } }
            ToggleRow("Grow icons after likely mis-taps", s.adaptiveDockSize,
                supporting = if (s.adaptiveDockSize && s.dockBoost > 0) "Enlarged by ${s.dockBoost} dp so far. Reset from the menu above." else null) { v ->
                store.update { it.copy(adaptiveDockSize = v) }
            }
        }
        SettingsSection("Date and status") {
            SegmentedRow("Placement", listOf(false, true), s.bottomGlance, { if (it) "Bottom center" else "Below clock" }) { v ->
                store.update { it.copy(bottomGlance = v) }
            }
            ToggleRow("Status chips", s.showStatusChips, supporting = "Battery, headphones and sound") { v -> store.update { it.copy(showStatusChips = v) } }
        }
        SettingsSection("At a glance", "One line under the date for what matters now: a meeting, a timer, navigation, a delivery, a missed call. Tap it for actions. Swipe right to dismiss, left to snooze.") {
            val undo = LocalSettingsUndo.current
            ToggleRow("Open urgent items automatically", s.glanceAutoExpand,
                supporting = "Navigation, a call, a meeting about to start or a timer opens its card once.") { v -> store.update { it.copy(glanceAutoExpand = v) } }
            ToggleRow("Suggest actions", s.actionSuggestions,
                supporting = "Shortcuts you usually use around now, with headphones or while charging. Learned on this phone.") { v -> store.update { it.copy(actionSuggestions = v) } }
            ToggleRow("Hide details on Home", s.glancePrivate,
                supporting = "Show only the kind, like \"Message from 1 contact\" or \"Event in 10 min\".") { v -> store.update { it.copy(glancePrivate = v) } }
            ToggleRow("Swipe also clears the notification", s.glanceSwipeClearsNotification,
                supporting = "Swiping a message, missed call or code right also removes it from the notification shade. Ongoing ones stay.") { v -> store.update { it.copy(glanceSwipeClearsNotification = v) } }
            ActionRow("Forget what the glance learned", "What you tap, ignore and swipe away, and the actions it suggests") {
                atmos.glanceMemory.reset(); atmos.glanceDismissals.clear(); atmos.actions.reset()
                undo.show("Glance learning cleared", null)
            }
        }
        SettingsSection("Gestures", "Tap a gesture to choose what it does.") {
            GestureSettings(s, apps)
        }
    }

    // ------------------------------------------------------------------ Drawer

    @Composable
    private fun DrawerPage() {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        val apps by atmos.apps.apps.collectAsStateWithLifecycle()
        val labels = remember(apps) { apps.associate { it.key to it.label } }
        val palette = LocalPreviewPalette.current
        var draft by remember(s) { mutableStateOf(s) }
        val resetTint = SectionAction("Reset drawer tint", done = "Drawer tint reset") {
            val before = store.settings.value
            store.update { it.copy(drawerTintMode = DrawerTintMode.Wallpaper, drawerTintStrength = DEFAULT_DRAWER_TINT, drawerTintColor = DEFAULT_DRAWER_COLOR) }
            ({ store.update { it.copy(drawerTintMode = before.drawerTintMode, drawerTintStrength = before.drawerTintStrength, drawerTintColor = before.drawerTintColor) } })
        }
        SettingsSection("Appearance", actions = listOf(resetTint)) {
            val tint = when (draft.drawerTintMode) {
                DrawerTintMode.Wallpaper -> palette.accent
                DrawerTintMode.Neutral -> null
                DrawerTintMode.Custom -> parseDrawerTintHex(draft.drawerTintColor)?.let { Color(android.graphics.Color.parseColor(it)) }
            }
            val drawerBase = s.drawerIconBaseStyle ?: (if (s.drawerIconGlass) IconBaseStyle.Lens else IconBaseStyle.None)
            DrawerPreview(tint, draft.drawerTintStrength, draft.drawerFrost, draft.drawerIconDp.toFloat(), draft.drawerSpacing.tilePadding,
                draft.drawerLabels && !draft.drawerList,
                IconLook(s.iconStyle, drawerBase, s.drawerIconInk, s.glowSource, s.glowIntensity, s.glowDiffusion, s.iconSymbolScale, s.drawerIconGlassStrength,
                    s.lensRefraction, s.lensFrost, s.lensRim, s.lensTint, s.drawerLensDarkBacking, autoContrast = s.iconAutoContrast))
            ToggleRow("Frosted wallpaper backdrop", s.drawerFrost,
                supporting = "Uses the Paper wallpaper. Other wallpapers give their colors, but Android may not share their pixels.") { v ->
                store.update { it.copy(drawerFrost = v) }
            }
            ToggleRow("Light follows drawer motion", s.drawerReactiveGlass, enabled = s.drawerFrost) { v -> store.update { it.copy(drawerReactiveGlass = v) } }
            ToggleRow("Edge and colour follow the wallpaper", s.drawerFollowsWallpaper, supporting = "The rising edge traces the picture, and the accent comes from what is under it.") { v ->
                store.update { it.copy(drawerFollowsWallpaper = v) }
            }
            SegmentedRow("Tint source", DrawerTintMode.entries, s.drawerTintMode, { it.label }) { v -> store.update { it.copy(drawerTintMode = v) } }
            Reveal(s.drawerTintMode != DrawerTintMode.Neutral) {
                SliderRow("Tint strength", s.drawerTintStrength, 0f..1f, ::pct, onLive = { v -> draft = draft.copy(drawerTintStrength = v) }) { v ->
                    store.update { it.copy(drawerTintStrength = v) }
                }
            }
            Reveal(s.drawerTintMode == DrawerTintMode.Custom) {
                var hex by remember(s.drawerTintColor) { mutableStateOf(s.drawerTintColor) }
                val parsed = parseDrawerTintHex(hex)
                RowDivider()
                Column(Modifier.fillMaxWidth().padding(horizontal = RowPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(parsed?.let { Color(android.graphics.Color.parseColor(it)) }
                            ?: MaterialTheme.colorScheme.surfaceContainerHigh))
                        OutlinedTextField(hex, { hex = it.take(9) }, label = { Text("Color hex") },
                            supportingText = if (parsed == null) ({ Text("Use six hex digits, for example #8B86C8.") }) else null,
                            isError = parsed == null, modifier = Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(14.dp))
                        CardButton("Apply", tonal = true, enabled = parsed != null && parsed != s.drawerTintColor) {
                            parsed?.let { c -> store.update { it.copy(drawerTintColor = c) } }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf("Iris" to "#8B86C8", "Moss" to "#617C6A", "Ember" to "#AC6856", "Ocean" to "#5A819A").forEach { (name, c) ->
                            FilterChip(selected = s.drawerTintColor == c, onClick = { store.update { it.copy(drawerTintColor = c) } },
                                label = { Text(name) }, shape = RoundedCornerShape(12.dp),
                                leadingIcon = { Box(Modifier.size(14.dp).background(Color(android.graphics.Color.parseColor(c)), CircleShape)) })
                        }
                    }
                }
            }
        }

        SettingsSection("Layout") {
            SliderRow("App icon size", s.drawerIconDp.toFloat(), 36f..84f, { "${it.roundToInt()} dp" },
                onLive = { v -> draft = draft.copy(drawerIconDp = v.roundToInt()) }) { v ->
                store.update { it.copy(drawerIconDp = v.roundToInt()) }
            }
            SegmentedRow("Spacing", DrawerSpacing.entries, s.drawerSpacing, { it.label },
                supporting = "Larger icons and Comfortable spacing use fewer columns.") { v -> store.update { it.copy(drawerSpacing = v) } }
            SegmentedRow("View", listOf(false, true), s.drawerList, { if (it) "List" else "Grid" }) { v -> store.update { it.copy(drawerList = v) } }
            SegmentedRow("Sort", listOf("az", "used", "new"), s.drawerSort, { when (it) { "used" -> "Most used"; "new" -> "Recent"; else -> "A–Z" } }) { v ->
                store.update { it.copy(drawerSort = v) }
            }
            AdvancedGroup("Categories, app names and Next up", title = "More layout options") {
                ToggleRow("Group apps by category", s.drawerCategorized) { v -> store.update { it.copy(drawerCategorized = v) } }
                ToggleRow("App names in grid", s.drawerLabels, enabled = !s.drawerList) { v -> store.update { it.copy(drawerLabels = v) } }
                ToggleRow("Show Next up suggestions", s.drawerShowNextUp) { v -> store.update { it.copy(drawerShowNextUp = v) } }
            }
        }

        SettingsSection("Search") {
            ToggleRow("Open the keyboard with the drawer", s.autoKeyboard) { v -> store.update { it.copy(autoKeyboard = v) } }
            ToggleRow("Suggest actions from the clipboard", s.clipboardHints, supporting = "The clipboard is checked only when the drawer opens.") { v ->
                store.update { it.copy(clipboardHints = v) }
            }
        }
        SettingsSection("Apps") {
            if (s.hiddenApps.isEmpty() && s.neverSuggest.isEmpty() && s.focusApps.isEmpty() && s.pauseApps.isEmpty())
                InfoRow("No hidden, paused or excluded apps.")
            KeyList("Hidden apps", s.hiddenApps, labels, "Show") { k -> store.update { it.copy(hiddenApps = it.hiddenApps - k) } }
            KeyList("Never suggested", s.neverSuggest, labels, "Allow") { k -> store.update { it.copy(neverSuggest = it.neverSuggest - k) } }
            KeyList("Hidden during Focus", s.focusApps, labels, "Allow") { k -> store.update { it.copy(focusApps = it.focusApps - k) } }
            KeyList("Pause before opening", s.pauseApps, labels, "Stop") { k -> store.update { it.copy(pauseApps = it.pauseApps - k) } }
        }
    }

    // ------------------------------------------------------------------ Notifications

    @Composable
    private fun NotificationsPage() {
        val store = atmos.settings
        val s by store.settings.collectAsStateWithLifecycle()
        SettingsSection("Needs you", "Messages that look important and were dismissed or left unread come back in the Station.") {
            SegmentedRow("Sensitivity", NeedsSensitivity.entries, runCatching { NeedsSensitivity.valueOf(s.needsSensitivity) }.getOrDefault(NeedsSensitivity.Balanced),
                { if (it == NeedsSensitivity.Everything) "Everything" else it.label }) { v -> store.update { it.copy(needsSensitivity = v.name) } }
        }
        SettingsSection("VIPs", "People whose messages always count as important.") {
            var vip by remember { mutableStateOf("") }
            Row(Modifier.fillMaxWidth().padding(horizontal = RowPadding, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(vip, { vip = it }, label = { Text("Name as shown in messages") }, modifier = Modifier.weight(1f), singleLine = true,
                    shape = RoundedCornerShape(14.dp))
                CardButton("Add", tonal = true, enabled = vip.isNotBlank()) {
                    if (vip.isNotBlank()) { store.update { it.copy(vips = it.vips + vip.trim()) }; vip = "" }
                }
            }
            KeyList("VIPs", s.vips, emptyMap(), "Remove") { k -> store.update { it.copy(vips = it.vips - k) } }
        }
    }

    // ------------------------------------------------------------------ Privacy

    @Composable
    private fun WhatItKnows() {
        var tick by remember { mutableIntStateOf(0) }
        val stats = remember(tick) { atmos.usage.stats() }
        val taste = remember(tick) { atmos.wallpapers.taste.describe() }
        SettingsSection(null) {
            InfoRow("Everything below is stored only on this phone. Paper has no account and sends nothing, except weather and cloud AI when you turn them on.",
                SettingsIcons.Privacy)
        }
        val labelOf = { k: String -> atmos.apps.apps.value.firstOrNull { it.key == k }?.label ?: k.substringBefore('/') }
        SettingsSection("What Paper has learned", "Forget removes that learning for good.") {
            Fact("App habits", "${stats["apps"]} apps by hour, ${stats["sequences"]} app-to-app sequences, ${stats["contexts"]} context signals") { atmos.usage.reset(); tick++ }
            val weights = remember(tick) { atmos.usage.weightsDescription().sortedByDescending { it.second } }
            Fact("What matters most for you", weights.take(3).joinToString { (n, w) -> "$n ${(w * 100).toInt()}%" } + ". Learned from what you open.", null)
            Fact("Usage history", if (UsageAccess.granted(this@SettingsActivity)) "Imported from Android's usage access" else "Not granted (Settings > Usage access)", null)
            Fact("Notification habits", "Which apps and people you open or dismiss, and how fast. Message text is kept only for Needs you, up to 3 days.") { atmos.notifications.resetLearning(); tick++ }
            Fact("Wallpaper taste", if (taste.isEmpty()) "Nothing learned yet" else taste.take(4).joinToString { (k, v) -> "${k.removePrefix("tag:")} ${if (v > 0) "+" else "−"}" }) { atmos.wallpapers.taste.reset(); tick++ }
            Fact("Clock corrections", "${atmos.clockTweaks.lessonCount()} lessons from your adjustments") { atmos.clockTweaks.resetAll(); tick++ }
            Fact("Situation corrections", "${atmos.contextEngine.corrections()} times you corrected the situation chip") { atmos.contextEngine.reset(); tick++ }
        }
        val report = remember(tick) { atmos.usage.learnerReport() }
        val settingsNow by atmos.settings.settings.collectAsStateWithLifecycle()
        SettingsSection("How you choose", "A small model on this phone learns which app you pick out of what was likely, and is used only while it predicts better.") {
            ToggleRow("Learn how I choose", settingsNow.learnedRanking,
                supporting = "Off: suggestions use counted habits only.") { v -> atmos.settings.update { it.copy(learnedRanking = v) } }
            val status = when {
                report.judged < app.atmos.data.RankLearner.MIN_JUDGED -> "Learning: ${report.judged} of ${app.atmos.data.RankLearner.MIN_JUDGED} launches judged"
                report.inUse -> "In use: right ${(report.learnedHits * 100).toInt()}% of the time, counted habits ${(report.countedHits * 100).toInt()}%"
                else -> "Standing by: right ${(report.learnedHits * 100).toInt()}% of the time, counted habits ${(report.countedHits * 100).toInt()}%"
            }
            Fact("Learned ranking", status, null)
            report.habits.forEach { (appKey, where, _) ->
                val whenText = when {
                    where == "we" -> "at weekends"
                    where.startsWith("p") -> listOf("at night", "early in the day", "in the morning", "around midday", "in the afternoon", "in the evening").getOrElse(where.drop(1).toIntOrNull() ?: -1) { "at this time" }
                    where.startsWith("f:") -> when (val f = where.removePrefix("f:")) {
                        "headphones" -> "with headphones"; "car" -> "in the car"; "charging" -> "while charging"
                        "meeting", "meeting-soon" -> "around meetings"; else -> "during ${f.removePrefix("ctx:")}"
                    }
                    else -> "now and then"
                }
                ItemRow("${labelOf(appKey)} $whenText", "You pick it over the usual choice", "Forget") { atmos.usage.forgetHabit(appKey, where); tick++ }
            }
        }
        val triggers = remember(tick) { atmos.usage.learnedTriggers() }
        SettingsSection("Notifications that lead to apps") {
            if (triggers.isEmpty()) InfoRow("Nothing yet. When a kind of notification keeps leading you to the same app (a sign-in email to your authenticator, a finished download to Files), it shows up here and that app is suggested as soon as the notification arrives.")
            triggers.forEach { (tr, appKey, share) ->
                val from = if (tr.startsWith("app:")) "${labelOf(tr.removePrefix("app:"))} notification" else (app.atmos.data.UsageModel.TRIGGER_WORDS[tr.removePrefix("kind:")] ?: tr).replaceFirstChar { it.uppercase() }
                ItemRow("$from \u2192 ${labelOf(appKey)}", "${(share * 100).toInt()}% of the time", "Forget") { atmos.usage.forgetTrigger(tr, appKey); tick++ }
            }
        }
        SettingsSection("Backup", "One file with your settings and everything learned, for a new phone.") {
            ActionRow("Export backup", "Save a JSON file", SettingsIcons.Backup) { exporter.launch("paper-launcher-backup.json") }
            ActionRow("Restore", "Replace settings and learning from a backup file", SettingsIcons.Download) {
                importer.launch(arrayOf("application/json", "text/plain", "*/*"))
            }
        }
    }

    /** A learned fact; Forget asks first because it can't be undone. */
    @Composable
    private fun Fact(title: String, detail: String, onReset: (() -> Unit)?) {
        var confirm by remember { mutableStateOf(false) }
        RowShell {
            RowText(title, detail, true, Modifier.weight(1f).padding(end = 8.dp))
            onReset?.let { TextButton(onClick = { confirm = true }) { Text("Forget", color = MaterialTheme.colorScheme.error) } }
        }
        if (confirm && onReset != null) ConfirmDialog("Forget ${title.lowercase()}?", "Paper will start learning this again from scratch. This can't be undone.",
            "Forget", onDismiss = { confirm = false }) { confirm = false; onReset() }
    }

    // ------------------------------------------------------------------ Gestures

    @Composable
    private fun GestureSettings(s: AtmosSettings, apps: List<app.atmos.data.AppEntry>) {
        var picking by remember { mutableStateOf<app.atmos.data.HomeGesture?>(null) }
        var choosingApp by remember { mutableStateOf<app.atmos.data.HomeGesture?>(null) }
        app.atmos.data.HomeGesture.entries.forEach { g ->
            val (action, key) = app.atmos.data.GestureAction.parse(s.gestures[g])
            val label = if (action == app.atmos.data.GestureAction.App) apps.firstOrNull { it.key == key }?.label ?: "An app" else action.label
            RowShell(Modifier.clickable(onClickLabel = "Change ${g.label}", role = Role.Button) { picking = g }) {
                RowText(g.label, null, true, Modifier.weight(1f).padding(end = 10.dp))
                Text(label, Modifier.padding(end = 4.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(SettingsIcons.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!AtmosAccessibilityService.enabled && s.gestures.values.any { app.atmos.data.GestureAction.parse(it).first.accessibility }) {
            InfoRow("Lock screen, recent apps and screenshot need the Paper Launcher gestures accessibility service.", SettingsIcons.Gesture)
            ButtonRow {
                CardButton("Turn on in Accessibility", tonal = true) { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }
        }
        picking?.let { g ->
            val current = app.atmos.data.GestureAction.parse(s.gestures[g]).first
            AlertDialog(
                onDismissRequest = { picking = null },
                confirmButton = { TextButton(onClick = { picking = null }) { Text("Close") } },
                title = { Text(g.label) },
                shape = RoundedCornerShape(28.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        app.atmos.data.GestureAction.entries.forEach { a ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) {
                                if (a == app.atmos.data.GestureAction.App) { choosingApp = g; picking = null }
                                else { atmos.settings.update { it.copy(gestures = it.gestures + (g to a.name)) }; picking = null }
                            }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                                    if (a == current) Icon(SettingsIcons.Check, "Selected", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(a.label + if (a.accessibility) "  (accessibility)" else "", Modifier.weight(1f))
                            }
                        }
                    }
                },
            )
        }
        choosingApp?.let { g ->
            AlertDialog(
                onDismissRequest = { choosingApp = null },
                confirmButton = { TextButton(onClick = { choosingApp = null }) { Text("Close") } },
                title = { Text("Open which app?") },
                shape = RoundedCornerShape(28.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                text = {
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.height(420.dp)) {
                        items(apps.size) { i ->
                            val e = apps[i]
                            Text(e.label, Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                                .clickable(role = Role.Button) { atmos.settings.update { it.copy(gestures = it.gestures + (g to "App:" + e.key)) }; choosingApp = null }
                                .padding(horizontal = 8.dp, vertical = 14.dp))
                        }
                    }
                },
            )
        }
    }

    // ------------------------------------------------------------------ AI

    @Composable
    private fun AiSettings() {
        val ai = atmos.ai
        var tick by remember { mutableIntStateOf(0) }
        val status = remember(tick) { ai.statusText() }
        SettingsSection(null) {
            InfoRow(status, SettingsIcons.Ai)
            Column(Modifier.fillMaxWidth().padding(horizontal = RowPadding, vertical = 12.dp)) {
                ai.SettingsContent(onChanged = { tick++ })
            }
        }
    }

    @Composable
    private fun KeyList(title: String, keys: Set<String>, labels: Map<String, String>, action: String, onAction: (String) -> Unit) {
        if (keys.isEmpty()) return
        CaptionRow(title)
        keys.forEach { k -> ItemRow(labels[k] ?: k.substringBefore('/'), null, action) { onAction(k) } }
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

private fun inkLabel(i: IconInkStyle): String = when (i) {
    IconInkStyle.Auto -> "Auto"
    IconInkStyle.Wallpaper -> "Wallpaper"
    IconInkStyle.White -> "White"
    IconInkStyle.Black -> "Black"
    IconInkStyle.Duotone -> "Duotone"
    IconInkStyle.Luminous -> "Luminous"
}

private fun inkHint(i: IconInkStyle): String = when (i) {
    IconInkStyle.Duotone -> "Two tones from the wallpaper, on symbols and app artwork."
    IconInkStyle.Luminous -> "Icons become light: a bright core with a steady glow."
    else -> "Line symbols only; app artwork stays unchanged."
}
