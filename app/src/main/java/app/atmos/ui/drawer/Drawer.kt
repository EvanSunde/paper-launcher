package app.atmos.ui.drawer

import app.atmos.ui.glass.liquidPress
import app.atmos.ui.glass.LiquidField
import app.atmos.ui.glass.LocalLiquid
import app.atmos.ui.common.pressable
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.atmos.atmos
import androidx.compose.ui.layout.onSizeChanged
import app.atmos.ui.common.AppIconView
import app.atmos.data.AppCategory
import app.atmos.data.DrawerTintMode
import app.atmos.core.color.AtmosPalette
import app.atmos.core.color.OkLch
import app.atmos.ui.glass.LocalBackdrop
import app.atmos.ui.glass.drawFrost
import app.atmos.ui.glass.Backdrop
import kotlinx.coroutines.delay
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import app.atmos.core.motion.LocalMotionScale
import app.atmos.core.motion.Springs
import app.atmos.data.AppEntry
import app.atmos.search.Commands
import app.atmos.search.SearchEngine
import app.atmos.search.SearchResult
import app.atmos.ui.LauncherController
import app.atmos.ui.common.AppTile
import app.atmos.ui.common.Glyphs
import app.atmos.ui.common.LocalDrawerIconWallpaper
import app.atmos.ui.common.LocalDrawerWallpaperInk
import app.atmos.ui.common.LocalSettings
import app.atmos.ui.common.glideTarget
import app.atmos.ui.glass.LocalPalette
import app.atmos.ui.glass.glass
import app.atmos.ui.theme.Flex
import app.atmos.ui.PredictedAction
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.semantics.onLongClick
import kotlinx.coroutines.launch
import kotlin.math.exp
import kotlin.math.roundToInt

private sealed interface Cell {
    data class Header(val letter: Char) : Cell
    data class App(val app: AppEntry, val prediction: Boolean = false) : Cell
    data class Group(val label: String, val count: Int? = null) : Cell
    /** A predicted app shortcut, shown under Next up. */
    data class Action(val action: PredictedAction) : Cell
}

private fun cellKey(c: Cell): String = when (c) {
    is Cell.Header -> "h:${c.letter}"; is Cell.App -> (if (c.prediction) "next:" else "app:") + c.app.key; is Cell.Group -> "g:${c.label}"
    is Cell.Action -> "act:" + c.action.suggestion.id
}

/**
 * The app drawer. It is always composed so it opens instantly, and is moved off-screen while closed so it
 * takes no touches. [progress] comes straight from the finger.
 */
@Composable
fun Drawer(
    controller: LauncherController, apps: List<AppEntry>, modifier: Modifier = Modifier,
    targetColors: AtmosPalette = LocalPalette.current, activeMap: app.atmos.wallpaper.WallpaperMap? = null,
) {
    val wallpaperPalette = targetColors
    val settings = LocalSettings.current
    val backdrop = LocalBackdrop.current
    val wallpaperMap = activeMap
    val follow = settings.drawerFollowsWallpaper
    // The part of the wallpaper the drawer rises over first: its lower half.
    val under = remember(wallpaperMap, follow) { wallpaperMap?.takeIf { follow }?.band(0.55f, 1f) }
    val contour = remember(wallpaperMap, follow) { wallpaperMap?.takeIf { follow }?.contour(CONTOUR_SAMPLES) }
    val target = remember(wallpaperPalette, settings.drawerTintMode, settings.drawerTintStrength, settings.drawerTintColor, under) {
        drawerAppearance(wallpaperPalette, settings.drawerTintMode, settings.drawerTintStrength, settings.drawerTintColor, under)
    }
    val fade = androidx.compose.animation.core.tween<Color>(if (settings.motionScale <= 0f) 0 else 360)
    val top by androidx.compose.animation.animateColorAsState(target.top, fade, label = "drawerTop")
    val middle by androidx.compose.animation.animateColorAsState(target.middle, fade, label = "drawerMiddle")
    val bottom by androidx.compose.animation.animateColorAsState(target.bottom, fade, label = "drawerBottom")
    val appearance = DrawerAppearance(app.atmos.ui.animatedPalette(target.palette, settings.motionScale), top, middle, bottom)
    val iconInk = remember(wallpaperPalette, appearance.palette.isLight) {
        val hue = OkLch.from(wallpaperPalette.accent)
        hue.copy(l = if (appearance.palette.isLight) 0.38 else 0.86).toColor()
    }
    // The drawer position is read only inside layout/draw lambdas below, so a swipe redraws without recomposing.
    val isOpen by remember(controller) { derivedStateOf { controller.drawerProgress >= 0.995f } }
    val isClosing by remember(controller) { derivedStateOf { controller.drawerProgress < 0.5f } }
    val openForAccessibility by remember(controller) { derivedStateOf { controller.drawerProgress >= 0.65f } }
    val focus = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }
    var searchFocused by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = rememberCoroutineScope()

    val visible = remember(apps, settings.hiddenApps) { apps.filter { it.key !in settings.hiddenApps } }

    // Pull down at the top of the list to close; push back up to reopen. The release velocity carries over.
    val nested = remember(controller) {
        object : NestedScrollConnection {
            private var draggingDrawer = false

            private fun drag(dy: Float): Offset {
                if (!draggingDrawer) {
                    draggingDrawer = true
                    controller.onDragStart(fromDrawer = true)
                }
                controller.onDrag(dy)
                return Offset(0f, dy)
            }
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && controller.drawerProgress < 1f && available.y < 0f) {
                    return drag(available.y)
                }
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && (draggingDrawer || controller.drawerProgress > 0f) && available.y > 0f) {
                    return drag(available.y)
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (draggingDrawer) {
                    draggingDrawer = false
                    // At the upper boundary the list can inherit an upward fling.
                    if (controller.drawerProgress >= 1f && available.y <= 0f) return Velocity.Zero
                    controller.settle(available.y)
                    return Velocity(0f, available.y)
                }
                return Velocity.Zero
            }
        }
    }

    // Opening: focus search if the user wants the keyboard. Closing: drop focus so the keyboard leaves with it.
    LaunchedEffect(isOpen) {
        if (!isOpen) return@LaunchedEffect
        // Let the drawer finish settling before IME insets remeasure the grid.
        delay(72)
        if (settings.autoKeyboard && !controller.searchRequested) runCatching { searchFocus.requestFocus() }
        // A gesture shortcut must still focus search when Auto keyboard is off, including if
        // a new shortcut request arrives while this drawer is already open.
        snapshotFlow { controller.searchRequested }.collect { requested ->
            if (requested) {
                runCatching { searchFocus.requestFocus() }
                controller.searchRequested = false
            }
        }
    }
    LaunchedEffect(isClosing) { if (isClosing) focus.clearFocus() }
    // Scrolling the list puts the keyboard away, as on iOS.
    LaunchedEffect(gridState, listState, settings.drawerList) {
        snapshotFlow { if (settings.drawerList) listState.isScrollInProgress else gridState.isScrollInProgress }
            .collect { if (it) focus.clearFocus() }
    }
    // Build the shortcut index for search in the background the first time the drawer opens.
    val appGraph = LocalContext.current.atmos
    LaunchedEffect(isOpen) { if (isOpen) withContext(Dispatchers.IO) { runCatching { appGraph.apps.shortcutIndex() } } }

    val shape = remember { RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp) }
    val liquid = LocalLiquid.current
    val drawerProgress = remember(controller) { { controller.drawerProgress } }
    BoxWithConstraints(
        modifier.fillMaxSize().clipToBounds().drawBehind {
            val p = controller.drawerProgress
            if (p > 0f) drawRect(appearance.palette.scrim.copy(alpha = appearance.palette.scrim.alpha * p))
        },
    ) {
        val available = (maxWidth.value - 50f).coerceAtLeast(1f)
        val cols = columnsForDrawer(available, settings.drawerIconDp, settings.drawerSpacing.sideRoom)
        val gridIcon = minOf(settings.drawerIconDp.toFloat(), (available / cols - 6f).coerceAtLeast(24f)).dp
        CompositionLocalProvider(LocalPalette provides appearance.palette, LocalBackdrop provides null, LocalDrawerIconWallpaper provides backdrop, LocalDrawerWallpaperInk provides iconInk) {
            Column(
                Modifier
                    .fillMaxSize()
                    // Keep the familiar floating entrance. Modulated alpha avoids the old
                    // full-surface offscreen pass, and no row runs its own entrance animation.
                    .offset { if (controller.drawerOnScreen) IntOffset.Zero else IntOffset(0, 100_000) }
                    .graphicsLayer {
                        val p = drawerProgress()
                        val stretch = controller.drawerStretch
                        if (stretch > 0f) {
                            // Past open: the pane stretches up from the bottom and settles back, like liquid.
                            translationY = 0f; scaleX = 1f
                            scaleY = 1f + stretch * 0.2f
                            transformOrigin = TransformOrigin(0.5f, 1f)
                        } else {
                            // Rises from the bottom edge with the finger; a slight scale gives it weight.
                            val zoom = 0.97f + 0.03f * p
                            // Speed shapes it like liquid: a fast fling draws the pane out along its travel
                            // and narrows it a touch; when it stops, it relaxes back with a soft wobble.
                            val v = if (settings.motionScale > 0f) controller.drawerVelocity else 0f
                            val s = (kotlin.math.abs(v) * 0.012f).coerceAtMost(0.05f) * (1f - p * 0.6f)
                            translationY = (1f - p) * controller.drawerTravelPx
                            scaleX = zoom * (1f - 0.35f * s); scaleY = zoom * (1f + s)
                            transformOrigin = TransformOrigin(0.5f, if (v >= 0f) 0f else 1f)
                        }
                        alpha = (p * 5f).coerceIn(0f, 1f)
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                    .clip(shape)
                    .contourEdge(contour, appearance.palette.glow, drawerProgress)
                    .drawerVeil(appearance, backdrop.takeIf { settings.drawerFrost }, shape, settings.drawerReactiveGlass && settings.drawerFrost, drawerProgress, settings.glassSpec, liquid) { controller.drawerTravelPx }
                    .then(if (openForAccessibility) Modifier else Modifier.semantics { hideFromAccessibility() })
                    .testTag("paper-drawer")
                    .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                DrawerHeading(visible.size, onOptions = controller::drawerOptions)
                SearchBar(controller, searchFocus, apps = visible, onFocus = { searchFocused = it })
                if (controller.query.isBlank()) {
                    if (!searchFocused) ClipHintRow(controller, isOpen)
                    val app = LocalContext.current.atmos
                    val badges by app.notifications.badges.collectAsStateWithLifecycle()
                    val counts = remember(isOpen) { app.usage.launchCounts() }
                    val now = remember(isOpen) { System.currentTimeMillis() }
                    val newCutoff = now - 3 * 86_400_000L
                    val filters = remember(visible, counts, now) { drawerFilters(visible, counts, now) }
                    var filter by remember { mutableStateOf("all") }
                    LaunchedEffect(filters) { if (filters.none { it.first == filter }) filter = "all" }
                    FilterRow(filters, filter, onPick = { filter = it; controller.haptics.tick(); scope.launch { if (settings.drawerList) listState.scrollToItem(0) else gridState.scrollToItem(0) } })
                    val shown = remember(visible, filter, settings.drawerSort, counts, now) {
                        val base = when (filter) {
                            "all" -> visible
                            "used" -> visible.filter { (counts[it.key] ?: 0f) > 0f }.sortedByDescending { counts[it.key] ?: 0f }.take(24)
                            "new" -> visible.filter { it.firstInstallTime > now - 14 * 86_400_000L }.sortedByDescending { it.firstInstallTime }
                            "work" -> visible.filter { it.isWork }
                            else -> visible.filter { it.category.name == filter }
                        }
                        if (filter != "all") base else when (settings.drawerSort) {
                            "used" -> base.sortedByDescending { counts[it.key] ?: 0f }
                            "new" -> base.sortedByDescending { it.firstInstallTime }
                            else -> base
                        }
                    }
                    val categorized = filter == "all" && settings.drawerCategorized
                    val headers = filter == "all" && settings.drawerSort == "az" && !categorized
                    val cellsShown = remember(shown, headers, categorized, counts) {
                        if (categorized) buildList<Cell> {
                            // Each kind of app, biggest first ("Other" last), most used apps first inside it.
                            shown.groupBy { it.category }.entries
                                .sortedWith(compareBy({ it.key == AppCategory.Other }, { -it.value.size }))
                                .forEach { (cat, list) ->
                                    add(Cell.Group(if (cat == AppCategory.Other) "Everything else" else cat.label, list.size))
                                    list.sortedWith(compareBy({ -(counts[it.key] ?: 0f) }, { it.label.lowercase() })).forEach { add(Cell.App(it)) }
                                }
                        } else if (!headers) shown.map<AppEntry, Cell> { Cell.App(it) } else buildList<Cell> {
                            shown.groupBy { it.section }.toSortedMap().forEach { (letter, entries) ->
                                add(Cell.Header(letter))
                                entries.forEach { add(Cell.App(it)) }
                            }
                        }
                    }
                    val nextUp = if (settings.drawerShowNextUp && filter == "all") controller.nextUp else emptyList()
                    val actions = if (settings.actionSuggestions && filter == "all") controller.predictedActions else emptyList()
                    val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
                    val entries = remember(cellsShown, nextUp, actions, settings.drawerList, rightToLeft, cols) {
                        val predictions = nextUp.take(minOf(3, cols))
                        if (predictions.isEmpty() && actions.isEmpty()) cellsShown else buildList<Cell> {
                            add(Cell.Group("Next up"))
                            // Fill the normal grid from its logical start, with the best of these
                            // cells on the physical right, without reserving any empty columns.
                            val ordered = if (settings.drawerList || rightToLeft) predictions else predictions.asReversed()
                            ordered.forEach { add(Cell.App(it, prediction = true)) }
                            // Learned actions (app shortcuts) follow the apps, each on its own row.
                            actions.forEach { add(Cell.Action(it)) }
                            if (actions.isNotEmpty() && cellsShown.firstOrNull() is Cell.App) add(Cell.Group("All apps"))
                            // Non-alphabetical, uncategorized sorting otherwise lets library
                            // items share the tail of the prediction grid row.
                            if (actions.isEmpty() && cellsShown.firstOrNull() is Cell.App) add(Cell.Group("All apps"))
                            addAll(cellsShown)
                        }
                    }
                    val sections = remember(entries) {
                        entries.withIndex().mapNotNull { (index, cell) -> (cell as? Cell.Header)?.let { it.letter to index } }.toMap()
                    }
                    Box(Modifier.weight(1f).graphicsLayer {
                        // The apps trail the pane slightly and arrive last: one fluid motion, not a slab.
                        val p = drawerProgress()
                        translationY = (1f - p) * (1f - p) * 64.dp.toPx()
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        alpha = ((p - 0.12f) / 0.45f).coerceIn(0f, 1f)
                    }) {
                        val cascadeOn = settings.motionScale > 0f
                        val badge = { a: AppEntry -> a.packageName in badges }
                        val isNew = { a: AppEntry -> a.firstInstallTime > newCutoff }
                        if (settings.drawerList) {
                            LazyColumn(
                                state = listState, modifier = Modifier.fillMaxSize().nestedScroll(nested).padding(end = if (headers) 30.dp else 0.dp),
                                contentPadding = PaddingValues(start = 12.dp, end = 6.dp, bottom = 32.dp),
                            ) {
                                itemsIndexed(entries, key = { _, c -> cellKey(c) }, contentType = { _, c -> c::class }) { i, c ->
                                    Box(Modifier.drawerItemMotion(cascadeOn, drawerProgress, liquid, 0.2f) { i - listState.firstVisibleItemIndex }) {
                                    when (c) {
                                        is Cell.Header -> SectionHeader(c.letter)
                                        is Cell.Group -> GroupHeader(c.label, c.count)
                                        is Cell.App -> DrawerRow(controller, c.app, badge(c.app), isNew(c.app), prediction = c.prediction)
                                        is Cell.Action -> ActionRow(controller, c.action)
                                    }
                                    }
                                }
                            }
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(cols),
                                state = gridState,
                                modifier = Modifier.fillMaxSize().nestedScroll(nested).padding(end = if (headers) 30.dp else 0.dp),
                                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 32.dp),
                            ) {
                                itemsIndexed(entries, key = { _, c -> cellKey(c) },
                                    span = { _, c -> if (c is Cell.App) GridItemSpan(1) else GridItemSpan(maxLineSpan) }, contentType = { _, c -> c::class }) { i, c ->
                                    // Columns float at slightly different depths, so a fling makes the grid sway like water.
                                    Box(Modifier.drawerItemMotion(cascadeOn, drawerProgress, liquid, 0.18f + 0.07f * (i % cols)) { (i - gridState.firstVisibleItemIndex) / cols }) {
                                    when (c) {
                                        is Cell.Header -> SectionHeader(c.letter)
                                        is Cell.Group -> GroupHeader(c.label, c.count)
                                        is Cell.App -> DrawerApp(controller, c.app, settings.drawerLabels, badge(c.app), isNew(c.app), prediction = c.prediction, iconSize = gridIcon)
                                        is Cell.Action -> ActionRow(controller, c.action)
                                    }
                                    }
                                }
                            }
                        }
                        if (headers) AlphabetScrubber(
                            letters = sections.keys.toList(),
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(0.92f).width(44.dp),
                            onLetter = { l -> sections[l]?.let { scope.launch { if (settings.drawerList) listState.scrollToItem(it) else gridState.scrollToItem(it) } } },
                            onTick = { controller.haptics.tick() },
                        )
                    }
                } else {
                    SearchResults(controller, visible, Modifier.nestedScroll(nested))
                }
            }
        }
    }
}

@Composable
private fun DrawerApp(controller: LauncherController, app: AppEntry, labels: Boolean, badge: Boolean = false, isNew: Boolean = false, prediction: Boolean = false, iconSize: androidx.compose.ui.unit.Dp = 53.dp) {
    val palette = LocalPalette.current
    val motion = LocalMotionScale.current
    val press = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxWidth()) {
        AppTile(
            app = app, iconSize = iconSize, showLabel = labels, labelColor = palette.onGlass, onGlass = false,
            glassAmount = LocalSettings.current.drawerIconMaterial,
            baseStyle = LocalSettings.current.drawerIconBaseStyle,
            inkStyle = LocalSettings.current.drawerIconInk,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(vertical = LocalSettings.current.drawerSpacing.tilePadding.dp, horizontal = 3.dp)
                .graphicsLayer {
                    // Gel: pressed, the icon squashes into the glass; let go, it overshoots and wobbles.
                    val p = press.value
                    scaleX = 1f - 0.055f * p; scaleY = 1f - 0.10f * p
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.62f)
                }
                .glideTarget(
                    key = app.key, menu = controller.menu,
                    onPress = { down -> scope.launch { if (down) press.animateTo(1f, Springs.Snappy.spec(motion)) else press.animateTo(0f, androidx.compose.animation.core.spring(0.3f, 420f)) } },
                    onTap = { b -> controller.launch(app, b, fromPrediction = prediction) },
                    onLongPress = { b -> controller.appMenu(app, b) },
                ),
        )
        if (badge || isNew) Box(
            Modifier.align(Alignment.TopCenter).offset(x = iconSize * 0.43f, y = LocalSettings.current.drawerSpacing.tilePadding.dp).size(if (badge) 10.dp else 8.dp)
                .background(if (badge) palette.accentAlt else palette.accent, CircleShape),
        )
    }
}

@Composable
private fun SectionHeader(letter: Char) {
    val palette = LocalPalette.current
    Text(
        letter.toString(),
        style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 13.sp, color = palette.accent),
        modifier = Modifier.padding(start = 10.dp, top = 14.dp, bottom = 4.dp),
    )
}

internal fun columnsForDrawer(availableDp: Float, iconDp: Int, roomDp: Int): Int =
    (availableDp / (iconDp + roomDp).coerceAtLeast(1)).toInt().coerceIn(1, 6)

/** List mode: icon, name, and what's going on with the app. */
@Composable
private fun DrawerRow(controller: LauncherController, app: AppEntry, badge: Boolean, isNew: Boolean, tag: String? = null, prediction: Boolean = false) {
    val palette = LocalPalette.current
    val motion = LocalMotionScale.current
    val press = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val detail = listOfNotNull(
        app.category.takeIf { it != AppCategory.Other }?.label,
        "New".takeIf { isNew }, "Unread".takeIf { badge }, "Work".takeIf { app.isWork },
    ).joinToString(" · ")
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .graphicsLayer { val s = 1f - 0.03f * press.value; scaleX = s; scaleY = s }
            .clip(RoundedCornerShape(18.dp))
            .drawBehind { val p = press.value; if (p > 0f) drawRect(palette.accent.copy(alpha = 0.10f * p)) }
            .glideTarget(
                key = app.key, menu = controller.menu,
                onPress = { down -> scope.launch { if (down) press.animateTo(1f, Springs.Snappy.spec(motion)) else press.animateTo(0f, androidx.compose.animation.core.spring(0.45f, 520f)) } },
                onTap = { b -> controller.launch(app, b, fromPrediction = prediction) },
                onLongPress = { b -> controller.appMenu(app, b) },
            )
            .padding(horizontal = 8.dp, vertical = (LocalSettings.current.drawerSpacing.tilePadding - 3).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconView(app, (LocalSettings.current.drawerIconDp - 11).coerceIn(30, 66).dp, glassAmount = LocalSettings.current.drawerIconMaterial, baseStyle = LocalSettings.current.drawerIconBaseStyle, inkStyle = LocalSettings.current.drawerIconInk)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(app.label, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 15.5.sp, color = palette.onGlass), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, style = TextStyle(fontFamily = Flex.ui, fontSize = 12.sp, color = palette.onGlassMuted), maxLines = 1)
        }
        if (badge) Box(Modifier.size(9.dp).background(palette.accentAlt, CircleShape))
    }
}

/** A learned action under Next up: the app's icon, the shortcut, and why it is suggested now. */
@Composable
private fun ActionRow(controller: LauncherController, action: PredictedAction) {
    val palette = LocalPalette.current
    val bounds = remember { arrayOfNulls<Rect>(1) }
    val private = LocalSettings.current.glancePrivate
    Row(
        Modifier
            .padding(horizontal = 6.dp, vertical = 3.dp)
            .fillMaxWidth()
            .testTag("drawer-action-${action.suggestion.shortcutId}")
            .clip(RoundedCornerShape(16.dp))
            .background(palette.onGlass.copy(alpha = 0.065f))
            .onGloballyPositioned { bounds[0] = it.boundsInRoot() }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick { controller.runPredictedAction(action, bounds[0]); true }
                onLongClick(label = "Options") { bounds[0]?.let { controller.actionMenu(action, it) }; true }
            }
            .pointerInput(action) {
                detectTapGestures(
                    onTap = { controller.runPredictedAction(action, bounds[0]) },
                    onLongPress = { bounds[0]?.let { controller.actionMenu(action, it) } },
                )
            }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconView(action.app, 26.dp, glassAmount = 0f)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(if (private) action.app.label else action.suggestion.label, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 14.5.sp, color = palette.onGlass), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${action.app.label} · ${action.suggestion.reason}", style = TextStyle(fontFamily = Flex.ui, fontSize = 12.sp, color = palette.onGlassMuted), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Image(Glyphs.Shortcut, null, Modifier.size(16.dp), colorFilter = ColorFilter.tint(palette.onGlassMuted))
    }
}

/** "All", "Most used", "New", the categories this phone has, and "Work"; plus the view options. */
private fun drawerFilters(apps: List<AppEntry>, counts: Map<String, Float>, now: Long): List<Pair<String, String>> = buildList {
    add("all" to "All")
    if (apps.any { (counts[it.key] ?: 0f) > 0f }) add("used" to "Most used")
    if (apps.any { it.firstInstallTime > now - 14 * 86_400_000L }) add("new" to "New")
    val present = apps.groupingBy { it.category }.eachCount()
    AppCategory.entries.filter { it != AppCategory.Other && (present[it] ?: 0) >= 2 }.forEach { add(it.name to it.label) }
    if (apps.any { it.isWork }) add("work" to "Work profile")
}

internal data class DrawerAppearance(val palette: AtmosPalette, val top: Color, val middle: Color, val bottom: Color)

internal fun drawerAppearance(
    wallpaper: AtmosPalette, mode: DrawerTintMode, strength: Float, custom: String,
    under: app.atmos.wallpaper.WallpaperMap.Region? = null,
): DrawerAppearance {
    val tone = when (mode) {
        DrawerTintMode.Neutral -> OkLch(0.5, 0.0, 0.0)
        // The colour of what the drawer rises over, when that patch has one; else the wallpaper's accent.
        DrawerTintMode.Wallpaper -> under?.takeIf { it.chroma > 0.025f }?.let { OkLch(0.5, (it.chroma * 1.3).coerceAtMost(0.14), it.hue.toDouble()) }
            ?: OkLch.from(wallpaper.accent)
        DrawerTintMode.Custom -> custom.trim().removePrefix("#").takeIf { it.matches(Regex("[0-9a-fA-F]{6}")) }
            ?.toLongOrNull(16)?.let { OkLch.fromArgb(0xff000000.toInt() or it.toInt()) } ?: OkLch.from(wallpaper.accent)
    }
    val weight = strength.takeIf { it.isFinite() }?.coerceIn(0f, 1f)?.toDouble() ?: 0.55
    val light = wallpaper.isLight
    val surfaceChroma = (tone.c * 0.85).coerceAtMost(0.10) * weight
    val accentChroma = (tone.c * 1.1).coerceAtMost(0.16) * weight
    fun tint(l: Double, c: Double, a: Float = 1f) = OkLch(l, c, tone.h).toColor(a)
    // Preserve theme polarity but respond to illumination and texture inside each range.
    val exposure = under?.let { kotlin.math.sqrt(it.luma.coerceIn(0f, 1f)).toDouble() } ?: 0.5
    val lift = (exposure - 0.5) * 0.065
    val support = (under?.busy ?: 0f).coerceIn(0f, 1f) * 0.08f
    val ink = tint(if (light) 0.21 + lift else 0.96 + lift, surfaceChroma * 0.12)
    val muted = tint(if (light) 0.34 else 0.89, surfaceChroma * 0.3)
    val accent = tint(if (light) 0.43 else 0.84, accentChroma)
    val top = tint(if (light) 0.95 + lift else 0.265 + lift, surfaceChroma, 0.83f + support)
    val middle = tint(if (light) 0.96 + lift else 0.215 + lift, surfaceChroma * 0.67, 0.82f + support)
    val bottom = tint(if (light) 0.95 + lift else 0.185 + lift, surfaceChroma * 0.40, 0.80f + support)
    val palette = wallpaper.copy(
        onGlass = ink, onGlassMuted = muted, accent = accent, accentAlt = accent,
        glow = tint(if (light) 0.61 else 0.75, accentChroma),
        glassTint = middle.copy(alpha = 0.40f),
        glassEdge = ink.copy(alpha = 0.20f),
        scrim = tint(if (light) 0.88 else 0.15, surfaceChroma * 0.50, 0.31f),
    )
    return DrawerAppearance(palette, top, middle, bottom)
}

private const val CONTOUR_SAMPLES = 24

/**
 * For the first stretch of its travel the drawer's leading edge is not a ruler line: it dips where the
 * wallpaper below is busy and rides high over calm ground, like glass settling on the picture, then
 * flattens out by 40% open. A soft glow in the drawer's accent traces it. Costs nothing once past 40%.
 */
private fun Modifier.contourEdge(contour: FloatArray?, glow: Color, progress: () -> Float): Modifier =
    if (contour == null) this else drawWithCache {
        val path = androidx.compose.ui.graphics.Path()
        val edge = androidx.compose.ui.graphics.Path()
        val amplitude = 26.dp.toPx()
        val line = Stroke(2.dp.toPx())
        onDrawWithContent {
            val p = progress()
            val f = (1f - p / 0.4f).coerceIn(0f, 1f).let { it * it }
            if (f <= 0.001f) { drawContent(); return@onDrawWithContent }
            path.reset()
            val n = contour.size
            fun yAt(i: Int) = amplitude * f * (0.25f + 0.75f * contour[i.coerceIn(0, n - 1)])
            path.moveTo(0f, yAt(0))
            for (i in 0 until n) {
                val x0 = i / (n - 1f) * size.width
                val x1 = (i + 1) / (n - 1f) * size.width
                val y0 = yAt(i); val y1 = yAt(i + 1)
                if (i < n - 1) path.quadraticTo(x0, y0, (x0 + x1) / 2f, (y0 + y1) / 2f) else path.lineTo(x0, y0)
            }
            edge.reset(); edge.addPath(path)
            path.lineTo(size.width, size.height); path.lineTo(0f, size.height); path.close()
            clipPath(path) { this@onDrawWithContent.drawContent() }
            drawPath(edge, glow.copy(alpha = 0.55f * f), style = line)
        }
    }

private fun Modifier.drawerVeil(
    appearance: DrawerAppearance,
    backdrop: Backdrop?,
    shape: Shape,
    reactive: Boolean,
    progress: () -> Float,
    spec: app.atmos.ui.glass.GlassSpec = app.atmos.ui.glass.GlassSpec(),
    field: app.atmos.ui.glass.LiquidField? = null,
    travel: () -> Float,
): Modifier = drawWithCache {
    fun surface(c: Color) = c.copy(alpha = when {
        backdrop != null -> (c.alpha - 0.045f).coerceAtLeast(if (appearance.palette.isLight) 0.73f else 0.77f)
        else -> 0.91f
    })
    val veil = Brush.verticalGradient(
        0f to surface(appearance.top),
        0.35f to surface(appearance.middle),
        1f to surface(appearance.bottom),
    )
    val outline = shape.createOutline(size, layoutDirection, this)
    val lightSide = ((backdrop?.lightSide ?: -0.4f) * 0.5f + 0.5f).coerceIn(0f, 1f)
    val sheen = Brush.linearGradient(
        0f to Color.White.copy(alpha = if (appearance.palette.isLight) 0.23f else 0.11f),
        0.52f to Color.Transparent,
        start = Offset(size.width * lightSide, 0f),
        end = Offset(size.width * (0.85f - lightSide * 0.7f), size.height * 0.62f),
    )
    val edge = Brush.verticalGradient(
        0f to appearance.palette.onGlass.copy(alpha = if (reactive) 0.30f else 0.12f),
        0.67f to appearance.palette.onGlass.copy(alpha = if (reactive) 0.08f else 0.02f),
    )
    val stroke = Stroke(1.3.dp.toPx())
    val tintColor = appearance.middle.copy(alpha = 1f)
    // The sampled area is the entire screen. Only the origin moves as the drawer opens.
    val amount = if (backdrop != null && reactive) {
        val behind = app.atmos.ui.glass.FrostProgram.behind(backdrop, 0f, 0f, backdrop.screenWidth.toFloat(), backdrop.screenHeight.toFloat())
        val tintLuma = 0.2126f * tintColor.red + 0.7152f * tintColor.green + 0.0722f * tintColor.blue
        app.atmos.ui.glass.autoTint(spec, appearance.palette.isLight, tintLuma, behind, 1.15f)
    } else 0f
    val radius = 28.dp.toPx()
    onDrawWithContent {
        // The shared frosted material: the same blur, light and grain as the Station, dock and cards.
        if (backdrop != null && reactive) {
            val p = progress().coerceIn(0f, 1f)
            if (drawFrost(backdrop, spec, 0f, (1f - p) * travel(), radius, 0f, tintColor, amount, appearance.palette.isLight, field = field)) {
                drawContent()
                return@onDrawWithContent
            }
        }
        if (backdrop != null) {
            val rise = travel()
            // Counter-translate the cached wallpaper under the moving panel. The glass travels,
            // but samples roughly the same screen-space wallpaper pixels behind it.
            val p = progress().coerceIn(0f, 1f)
            val zoom = 0.985f + 0.015f * p
            val dw = (size.width / zoom).roundToInt().coerceAtLeast(1)
            val dh = (size.height / zoom).roundToInt().coerceAtLeast(1)
            val dx = ((size.width - dw) * 0.5f).roundToInt()
            val dy = -((1f - p) * rise / zoom).roundToInt()
            drawImage(backdrop.blur, dstOffset = IntOffset(dx, dy), dstSize = IntSize(dw, dh), filterQuality = FilterQuality.Low)
        }
        drawRect(veil)
        if (reactive && backdrop != null) {
            // A narrow top shoulder picks up displaced wallpaper colors instead of a flat white stripe.
            val shoulder = 25.dp.toPx()
            val p = progress().coerceIn(0f, 1f)
            val reflectedY = -((1f - p) * travel() + shoulder * 0.62f).roundToInt()
            clipRect(bottom = shoulder.coerceAtMost(size.height)) {
                withTransform({ scale(1.045f, 1f, pivot = Offset(size.width * lightSide, 0f)) }) {
                    drawImage(backdrop.blur, dstOffset = IntOffset(0, reflectedY),
                        dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)),
                        alpha = 0.18f, filterQuality = FilterQuality.Low)
                }
            }
            drawRect(sheen)
        }
        drawContent()
        drawOutline(outline, edge, style = stroke)
    }
}

@Composable
private fun DrawerHeading(count: Int, onOptions: (Rect) -> Unit) {
    val palette = LocalPalette.current
    var anchor by remember { mutableStateOf(Rect.Zero) }
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Box(Modifier.width(22.dp).height(3.dp).clip(CircleShape).background(palette.accent))
            Spacer(Modifier.height(5.dp))
            Text("Apps", style = TextStyle(fontFamily = Flex.family(600, 98f, 32f), fontSize = 30.sp, color = palette.onGlass))
        }
        Text(count.toString(), style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 13.sp, color = palette.onGlassMuted))
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier.size(44.dp).clip(CircleShape)
                .background(palette.onGlass.copy(alpha = 0.07f))
                .border(1.dp, palette.onGlass.copy(alpha = 0.10f), CircleShape)
                .onGloballyPositioned { anchor = it.boundsInRoot() }
                .drawerButton { onOptions(anchor) },
            contentAlignment = Alignment.Center,
        ) { Image(Glyphs.Bars, "Drawer options", Modifier.size(18.dp), colorFilter = ColorFilter.tint(palette.onGlass)) }
    }
}

@Composable
private fun FilterRow(filters: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    if (filters.size <= 1) return
    val palette = LocalPalette.current
    LazyRow(
        Modifier.fillMaxWidth().padding(bottom = 3.dp),
        contentPadding = PaddingValues(horizontal = 17.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(filters, key = { it.first }) { (id, label) ->
            val on = id == selected
            val shape = RoundedCornerShape(14.dp)
            Box(
                Modifier.clip(shape)
                    .background(if (on) palette.accent.copy(alpha = 0.15f) else Color.Transparent)
                    .border(1.dp, (if (on) palette.accent else palette.onGlass).copy(alpha = if (on) 0.27f else 0.10f), shape)
                    .drawerButton { onPick(id) }
                    .heightIn(min = 38.dp).padding(horizontal = 13.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 13.sp, color = if (on) palette.onGlass else palette.onGlassMuted), maxLines = 1) }
        }
    }
}

/** Something just copied, offered once: open a link, dial a number, or search the words. Opt-in. */
private data class ClipHint(val stamp: Long, val icon: ImageVector, val title: String, val subtitle: String, val intent: Intent?)

private var lastClipActed = 0L

private fun readClipHint(ctx: Context): ClipHint? = runCatching {
    val cm = ctx.getSystemService(ClipboardManager::class.java)
    val desc = cm.primaryClipDescription ?: return null
    val stamp = desc.timestamp
    if (stamp == lastClipActed || System.currentTimeMillis() - stamp > 120_000) return null
    val text = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim().orEmpty()
    if (text.isEmpty() || text.length > 300) return null
    val f = app.atmos.notify.Extractor.read(text)
    when {
        f.url != null -> {
            val url = if (f.url.startsWith("http")) f.url else "https://${f.url}"
            ClipHint(stamp, Glyphs.Globe, "Open copied link", url.removePrefix("https://").take(60), Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        }
        f.phone != null -> ClipHint(stamp, Glyphs.Phone, "Call ${f.phone}", "Copied number", Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:" + f.phone)))
        text.length <= 80 && !text.contains('\n') -> ClipHint(stamp, Glyphs.Search, "Search \u201c${text.take(40)}\u201d", "Copied text",
            Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, text))
        else -> null
    }
}.getOrNull()

@Composable
private fun ClipHintRow(controller: LauncherController, open: Boolean) {
    val ctx = LocalContext.current
    if (!LocalSettings.current.clipboardHints) return
    var hint by remember { mutableStateOf<ClipHint?>(null) }
    LaunchedEffect(open) { hint = if (open) readClipHint(ctx) else null }
    hint?.let { h ->
        Box(Modifier.padding(horizontal = 18.dp)) {
            ResultCard(h.icon, h.title, h.subtitle) {
                lastClipActed = h.stamp; hint = null
                h.intent?.let { start(ctx, it) }
            }
        }
    }
}

@Composable
private fun GroupHeader(label: String, count: Int?) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 18.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 15.sp, color = palette.onGlass))
        if (count != null) {
            Spacer(Modifier.width(8.dp))
            Text("$count", style = TextStyle(fontFamily = Flex.ui, fontSize = 12.sp, color = palette.onGlassMuted))
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).height(0.8.dp).background(palette.glassEdge))
    }
}

@Composable
private fun SearchBar(controller: LauncherController, focus: FocusRequester, apps: List<AppEntry>, onFocus: (Boolean) -> Unit) {
    val palette = LocalPalette.current
    val ctx = LocalContext.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.padding(start = 18.dp, end = 18.dp, top = 3.dp, bottom = 10.dp)
            .liquidPress(swell = 0.5f, stretch = 0.5f)
            .fillMaxWidth().heightIn(min = 52.dp).clip(shape)
            .background(palette.onGlass.copy(alpha = if (focused) 0.10f else 0.07f))
            .border(1.dp, (if (focused) palette.accent else palette.onGlass).copy(alpha = if (focused) 0.46f else 0.13f), shape)
            .padding(start = 14.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(Glyphs.Search, null, Modifier.size(20.dp), colorFilter = ColorFilter.tint(palette.onGlassMuted))
        Spacer(Modifier.width(12.dp))
        BasicTextField(
            value = controller.query,
            onValueChange = { controller.query = it },
            singleLine = true,
            textStyle = TextStyle(fontFamily = Flex.ui, fontSize = 16.sp, color = palette.onGlass),
            cursorBrush = SolidColor(palette.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { runTopResult(ctx, controller, apps) }),
            modifier = Modifier.weight(1f).heightIn(min = 52.dp).focusRequester(focus)
                .onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
                .testTag("drawer-search"),
            decorationBox = { field ->
                Box(Modifier.fillMaxWidth().heightIn(min = 52.dp), contentAlignment = Alignment.CenterStart) {
                    if (controller.query.isEmpty()) Text(
                        "Search apps",
                        style = TextStyle(fontFamily = Flex.ui, fontSize = 16.sp, color = palette.onGlassMuted),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    field()
                }
            },
        )
        if (controller.query.isNotEmpty()) {
            Box(Modifier.size(44.dp).clip(CircleShape).drawerButton { controller.query = "" },
                contentAlignment = Alignment.Center) {
                Image(Glyphs.Close, "Clear search", Modifier.size(17.dp), colorFilter = ColorFilter.tint(palette.onGlassMuted))
            }
        }

    }
}

/** Enter runs the top result: copy a calculation, run a command, or launch the best app. */
private fun runTopResult(ctx: Context, controller: LauncherController, apps: List<AppEntry>) {
    val top = SearchEngine.search(controller.query, apps, controller.predictedKeys(), ctx.atmos.contacts).firstOrNull() ?: return
    perform(ctx, controller, top)
}

private fun perform(ctx: Context, controller: LauncherController, r: SearchResult) {
    when (r) {
        is SearchResult.App -> controller.launch(r.app, null)
        is SearchResult.Calc -> {
            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("result", r.value))
            controller.haptics.confirm()
        }
        is SearchResult.Command -> start(ctx, r.intent)
        is SearchResult.Action -> { r.run(ctx); controller.haptics.confirm() }
        is SearchResult.Related -> controller.launch(r.app, null)
        is SearchResult.SettingsPage -> start(ctx, r.intent)
        is SearchResult.Web -> start(ctx, r.intent)
    }
}

private fun kindGlyph(k: SearchResult.Kind): ImageVector = when (k) {
    SearchResult.Kind.Clock -> Glyphs.Timer
    SearchResult.Kind.Call -> Glyphs.Call
    SearchResult.Kind.Message -> Glyphs.Reply
    SearchResult.Kind.Map -> Glyphs.Navigate
    SearchResult.Kind.Panel -> Glyphs.Gear
    SearchResult.Kind.Flash -> Glyphs.Flash
}

private fun start(ctx: Context, i: Intent) {
    runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
private fun SearchResults(controller: LauncherController, apps: List<AppEntry>, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    // Contacts are read once per search session (when allowed), off the main thread.
    var contactsReady by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { ctx.atmos.contacts.refresh() }; contactsReady++ }
    val results = remember(controller.query, apps, contactsReady) { SearchEngine.search(controller.query, apps, controller.predictedKeys(), ctx.atmos.contacts) }
    val appHits = results.filterIsInstance<SearchResult.App>()
    val appGraph = ctx.atmos
    val shortcutHits = remember(controller.query) {
        val q = controller.query.trim().lowercase()
        if (q.length < 2) emptyList() else appGraph.apps.cachedShortcuts().mapNotNull { pair ->
            val label = (pair.second.shortLabel ?: pair.second.longLabel)?.toString()?.lowercase() ?: return@mapNotNull null
            val sc = SearchEngine.matchScore(q, label).let { if (it < 70 && pair.first.label.lowercase().startsWith(q.substringBefore(' ')) && q.contains(' ')) SearchEngine.matchScore(q.substringAfter(' '), label) else it }
            if (sc >= 70) pair to sc else null
        }.sortedByDescending { it.second }.take(4).map { it.first }
    }
    // By meaning: a short pause after typing, then apps whose purpose fits the words (optional model).
    val semantic = ctx.atmos.semantic
    var related by remember(controller.query) { mutableStateOf<List<AppEntry>>(emptyList()) }
    LaunchedEffect(controller.query, apps) {
        val q = controller.query
        if (q.trim().length < 3 || Commands.parse(q) != null || !semantic.available()) return@LaunchedEffect
        kotlinx.coroutines.delay(180)
        val exclude = appHits.map { it.app.key }.toSet()
        related = runCatching { semantic.related(q, apps, exclude) }.getOrDefault(emptyList()).map { it.first }
    }
    val ai = ctx.atmos.ai
    val canAsk = remember(controller.query) { ai.looksLikeRequest(controller.query) }
    var askReply by remember(controller.query) { mutableStateOf<String?>(null) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp)) {
        results.filterIsInstance<SearchResult.Calc>().forEach { c ->
            item {
                ResultCard(Glyphs.Calc, "= ${c.value}", "Tap to copy", big = true) { perform(ctx, controller, c) }
            }
        }
        results.filter { it is SearchResult.Command || it is SearchResult.Action }.forEach { c ->
            val (icon, title, subtitle) = when (c) {
                is SearchResult.Command -> Triple(kindGlyph(c.kind), c.title, c.subtitle)
                is SearchResult.Action -> Triple(kindGlyph(c.kind), c.title, c.subtitle)
                else -> return@forEach
            }
            item { ResultCard(icon, title, subtitle) { perform(ctx, controller, c) } }
        }
        if (appHits.isNotEmpty()) {
            item(key = "matches-label") {
                Text("Apps", modifier = Modifier.padding(start = 8.dp, top = 3.dp, bottom = 4.dp),
                    style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 12.sp, color = LocalPalette.current.onGlassMuted))
            }
            items(appHits, key = { "app:${it.app.key}" }) { hit ->
                DrawerRow(controller, hit.app, badge = false, isNew = false, tag = "drawer-match-${hit.app.key}")
            }
        }
        if (related.isNotEmpty()) {
            item(key = "related-label") {
                Text("By meaning", modifier = Modifier.padding(start = 8.dp, top = 6.dp, bottom = 4.dp),
                    style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 12.sp, color = LocalPalette.current.onGlassMuted))
            }
            items(related, key = { "related:${it.key}" }) { app ->
                DrawerRow(controller, app, badge = false, isNew = false, tag = "drawer-related-${app.key}")
            }
        }
        if (shortcutHits.isNotEmpty()) items(shortcutHits, key = { it.second.id + it.first.key }) { (owner, sc) ->
            ResultCard(Glyphs.Shortcut, sc.shortLabel?.toString() ?: "Shortcut", owner.label) {
                controller.startShortcut(owner, sc, null)
            }
        }
        items(results.filterIsInstance<SearchResult.SettingsPage>()) { s -> ResultCard(Glyphs.Gear, s.title, "Settings") { perform(ctx, controller, s) } }
        if (canAsk) {
            item {
                ResultCard(Glyphs.Sparkle, askReply ?: "Ask Paper", if (askReply == null) "\u201c${controller.query.trim()}\u201d" else "Tap to ask again", tag = "drawer-ask") {
                    val q = controller.query
                    askReply = "Thinking\u2026"
                    controller.haptics.tick()
                    controller.launchUi { askReply = ai.runCommand(q); controller.haptics.confirm() }
                }
            }
        }
        items(results.filterIsInstance<SearchResult.Web>()) { w -> ResultCard(Glyphs.Globe, "Search the web for \"${w.query}\"", "Browser") { perform(ctx, controller, w) } }
    }
}

private fun Modifier.drawerButton(action: () -> Unit): Modifier = this
    .semantics(mergeDescendants = true) {
        role = Role.Button
        onClick { action(); true }
    }
    .pressable(action)

@Composable
private fun ResultCard(icon: ImageVector, title: String, subtitle: String, big: Boolean = false, tag: String? = null, onTap: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .padding(vertical = 5.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.onGlass.copy(alpha = 0.065f))
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .drawerButton(onTap)
            .padding(horizontal = 16.dp, vertical = if (big) 16.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(palette.accent.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
            Image(icon, null, Modifier.size(19.dp), colorFilter = ColorFilter.tint(palette.accent))
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = TextStyle(fontFamily = if (big) Flex.family(600, 100f, 32f) else Flex.uiMedium, fontSize = if (big) 26.sp else 15.sp, color = palette.onGlass), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = TextStyle(fontFamily = Flex.ui, fontSize = 12.sp, color = palette.onGlassMuted))
        }
    }
}

/**
 * A–Z scrubber: press and slide; letters near the finger swell like a lens, a bubble shows the current
 * letter beside the thumb, each new letter ticks and jumps the list there.
 *
 * Every letter owns an equal slice of the strip's *current* height (it shrinks when the keyboard is up),
 * so the letter under the thumb is always the one that's picked and the one that swells. The touch strip
 * is wider (44 dp) than the letters, so it's easy to catch.
 */
@Composable
private fun AlphabetScrubber(letters: List<Char>, modifier: Modifier, onLetter: (Char) -> Unit, onTick: () -> Unit) {
    if (letters.isEmpty()) return
    val palette = LocalPalette.current
    var fingerY by remember { mutableFloatStateOf(-1f) }
    var current by remember { mutableStateOf<Char?>(null) }
    var height by remember { mutableFloatStateOf(1f) }
    val bubble = with(LocalDensity.current) { 64.dp.toPx() }
    val latest by androidx.compose.runtime.rememberUpdatedState(letters)
    val selectLetter by androidx.compose.runtime.rememberUpdatedState(onLetter)
    val tick by androidx.compose.runtime.rememberUpdatedState(onTick)
    Box(
        modifier
            .onSizeChanged { height = it.height.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    fun pick(y: Float) {
                        val ls = latest
                        if (ls.isEmpty()) return
                        fingerY = y.coerceIn(0f, height)
                        val i = (fingerY / height * ls.size).toInt().coerceIn(0, ls.lastIndex)
                        if (ls[i] != current) { current = ls[i]; tick(); selectLetter(ls[i]) }
                    }
                    pick(down.position.y)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        pick(ch.position.y); ch.consume()
                    }
                    fingerY = -1f; current = null
                }
            },
    ) {
        Box(Modifier.align(Alignment.Center).fillMaxHeight().width(25.dp).clip(CircleShape)
            .background(palette.onGlass.copy(alpha = 0.075f)))
        Column(Modifier.fillMaxSize()) {
            letters.forEachIndexed { i, l ->
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        l.toString(),
                        style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 10.5.sp, color = if (current == l) palette.accent else palette.onGlassMuted),
                        modifier = Modifier.graphicsLayer {
                            val fy = fingerY
                            val f = if (fy < 0f) 0f else {
                                val slot = height / letters.size
                                val d = (fy - (i + 0.5f) * slot) / (slot * 1.8f)
                                exp(-d * d)
                            }
                            scaleX = 1f + 0.9f * f; scaleY = 1f + 0.9f * f
                            translationX = -16.dp.toPx() * f
                        },
                    )
                }
            }
        }
        val c = current
        if (c != null && fingerY >= 0f) {
            Box(
                Modifier
                    .offset { IntOffset((-bubble * 1.5f).roundToInt(), (fingerY - bubble / 2).roundToInt()) }
                    .size(64.dp)
                    .glass(CircleShape, emphasis = 2f),
                contentAlignment = Alignment.Center,
            ) {
                Text(c.toString(), style = TextStyle(fontFamily = Flex.family(700, 90f, 48f), fontSize = 30.sp, color = palette.accent))
            }
        }
    }
}

/**
 * Rows arrive one after another as the drawer opens: each visible row trails the one above by a beat,
 * so the grid pours in like a liquid instead of landing as a slab. Read in the draw phase only.
 */
private fun Modifier.drawerItemMotion(
    cascade: Boolean, progress: () -> Float, liquid: LiquidField?, depth: Float, row: () -> Int,
): Modifier = if (!cascade && liquid == null) this else graphicsLayer {
    // Reuse the entrance layer for drift. Hidden rows never subscribe to touch or tilt.
    val p = progress()
    if (p <= 0f) return@graphicsLayer
    if (liquid != null) {
        translationX = liquid.sloshX.floatValue * depth
        translationY = liquid.sloshY.floatValue * depth
    }
    if (!cascade || p >= 0.999f) return@graphicsLayer
    val r = row().coerceIn(0, 8)
    val t = ((p - 0.15f - 0.055f * r) / 0.5f).coerceIn(0f, 1f)
    val e = 1f - (1f - t) * (1f - t) * (1f - t)
    translationY += (1f - e) * (14f + 9f * r) * density
    alpha = 0.35f + 0.65f * e
}
