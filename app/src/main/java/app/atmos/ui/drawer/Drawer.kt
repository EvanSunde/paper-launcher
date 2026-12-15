package app.atmos.ui.drawer

import app.atmos.ui.common.pressable
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.lazy.grid.itemsIndexed
import app.atmos.core.motion.LocalMotionScale
import app.atmos.core.motion.Springs
import app.atmos.data.AppEntry
import app.atmos.search.SearchEngine
import app.atmos.search.SearchResult
import app.atmos.ui.LauncherController
import app.atmos.ui.common.AppTile
import app.atmos.ui.common.Glyphs
import app.atmos.ui.common.LocalSettings
import app.atmos.ui.common.glideTarget
import app.atmos.ui.glass.LocalPalette
import app.atmos.ui.glass.glass
import app.atmos.ui.theme.Flex
import kotlinx.coroutines.launch
import kotlin.math.exp
import kotlin.math.roundToInt

private sealed interface Cell {
    data class Header(val letter: Char) : Cell
    data class App(val app: AppEntry) : Cell
    data class Group(val label: String, val count: Int) : Cell
}

private fun cellKey(c: Cell): String = when (c) { is Cell.Header -> "h:${c.letter}"; is Cell.App -> c.app.key; is Cell.Group -> "g:${c.label}" }

/**
 * The app drawer. It is always composed so it opens instantly, and is moved off-screen while closed so it
 * takes no touches. [progress] comes straight from the finger.
 */
@Composable
fun Drawer(controller: LauncherController, apps: List<AppEntry>, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val settings = LocalSettings.current
    // The drawer position is read only inside layout/draw lambdas below, so a swipe redraws without recomposing.
    val isOpen by remember { derivedStateOf { controller.drawerProgress >= 0.999f } }
    val isClosing by remember { derivedStateOf { controller.drawerProgress < 0.5f } }
    val focus = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }
    // Tapping the search field (not the keyboard opening by itself with the drawer) shows suggestions.
    var searchFocused by remember { mutableStateOf(false) }
    var autoFocusing by remember { mutableStateOf(false) }
    var suggest by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = rememberCoroutineScope()

    val visible = remember(apps, settings.hiddenApps) { apps.filter { it.key !in settings.hiddenApps } }
    val cells = remember(visible) {
        buildList {
            var last: Char? = null
            visible.forEach { a -> if (a.section != last) { last = a.section; add(Cell.Header(a.section)) }; add(Cell.App(a)) }
        }
    }
    val sectionIndex = remember(cells) { cells.withIndex().filter { it.value is Cell.Header }.associate { (it.value as Cell.Header).letter to it.index } }

    // Pull down at the top of the list to close; push back up to reopen. The release velocity carries over.
    val nested = remember(controller) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && controller.drawerProgress < 1f && available.y < 0f) {
                    controller.onDrag(available.y); return Offset(0f, available.y)
                }
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    controller.onDrag(available.y); return Offset(0f, available.y)
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (controller.drawerProgress < 1f) { controller.settle(available.y); return available }
                return Velocity.Zero
            }
        }
    }

    // Opening: focus search if the user wants the keyboard. Closing: drop focus so the keyboard leaves with it.
    LaunchedEffect(isOpen) {
        if (isOpen && (settings.autoKeyboard || controller.searchRequested)) { autoFocusing = true; runCatching { searchFocus.requestFocus() } }
        if (isOpen) controller.searchRequested = false
    }
    LaunchedEffect(isClosing) { if (isClosing) { focus.clearFocus(); suggest = false } }
    // Scrolling the list puts the keyboard away, as on iOS.
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.isScrollInProgress }.collect { if (it) focus.clearFocus() }
    }
    // Build the shortcut index for search in the background the first time the drawer opens.
    val appGraph = LocalContext.current.atmos
    LaunchedEffect(isOpen) { if (isOpen) withContext(Dispatchers.IO) { runCatching { appGraph.apps.shortcutIndex() } } }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .offset { if (controller.drawerProgress == 0f) IntOffset(0, 100_000) else IntOffset.Zero }
            .graphicsLayer { alpha = (controller.drawerProgress * 1.4f).coerceIn(0f, 1f) }
            .background(palette.scrim)
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } },
    ) {
        val cols = ((maxWidth - 64.dp) / 84.dp).toInt().coerceIn(4, 6)
        Column(
            Modifier
                .fillMaxSize()
                .glass(RoundedCornerShape(0.dp), emphasis = 1.2f)
                .statusBarsPadding()
                .imePadding()
                .graphicsLayer {
                    val p = controller.drawerProgress
                    translationY = (1f - p) * 90.dp.toPx()
                    val s = 0.96f + 0.04f * p
                    scaleX = s; scaleY = s
                    transformOrigin = TransformOrigin(0.5f, 0f)
                },
        ) {
            SearchBar(controller, searchFocus, apps = visible, onFocus = { f ->
                searchFocused = f
                suggest = f && !autoFocusing
                autoFocusing = false
            }, onTapField = { suggest = true })
            if (controller.query.isBlank() && suggest && searchFocused) {
                SearchSuggestions(controller, visible, cols) { suggest = false; focus.clearFocus() }
            } else if (controller.query.isBlank()) {
                ClipHintRow(controller, isOpen)
                val app = LocalContext.current.atmos
                val badges by app.notifications.badges.collectAsStateWithLifecycle()
                val counts = remember(isOpen) { app.usage.launchCounts() }
                val now = remember(isOpen) { System.currentTimeMillis() }
                val newCutoff = now - 3 * 86_400_000L
                val filters = remember(visible, counts) { drawerFilters(visible, counts, now) }
                var filter by remember { mutableStateOf("all") }
                if (filters.none { it.first == filter }) filter = "all"
                FilterRow(filters, filter, onPick = { filter = it; controller.haptics.tick(); scope.launch { gridState.scrollToItem(0) } }, onOptions = { r -> controller.drawerOptions(r) })
                val shown = remember(visible, filter, settings.drawerSort, counts) {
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
                        var last: Char? = null
                        shown.forEach { a -> if (a.section != last) { last = a.section; add(Cell.Header(a.section)) }; add(Cell.App(a)) }
                    }
                }
                val nextUpFirst = filter == "all" && controller.nextUp.isNotEmpty()
                val sections = remember(cellsShown, nextUpFirst) {
                    cellsShown.withIndex().filter { it.value is Cell.Header }.associate { (it.value as Cell.Header).letter to it.index + if (nextUpFirst) 1 else 0 }
                }
                Box(Modifier.weight(1f)) {
                    val badge = { a: AppEntry -> a.packageName in badges }
                    val isNew = { a: AppEntry -> a.firstInstallTime > newCutoff }
                    if (settings.drawerList) {
                        LazyColumn(
                            state = listState, modifier = Modifier.fillMaxSize().nestedScroll(nested).padding(end = if (headers) 30.dp else 0.dp),
                            contentPadding = PaddingValues(start = 12.dp, end = 6.dp, bottom = 32.dp),
                        ) {
                            if (nextUpFirst) item(key = "next", contentType = "next") { NextUpRow(controller, cols) }
                            items(cellsShown, key = ::cellKey, contentType = { it::class }) { c ->
                                when (c) {
                                    is Cell.Header -> SectionHeader(c.letter)
                                    is Cell.Group -> GroupHeader(c.label, c.count)
                                    is Cell.App -> DrawerRow(controller, c.app, badge(c.app), isNew(c.app), counts[c.app.key])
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
                            if (nextUpFirst) item(key = "next", span = { GridItemSpan(maxLineSpan) }, contentType = "next") { NextUpRow(controller, cols) }
                            itemsIndexed(cellsShown, key = { _, c -> cellKey(c) },
                                span = { _, c -> if (c is Cell.App) GridItemSpan(1) else GridItemSpan(maxLineSpan) }, contentType = { _, c -> c::class }) { i, c ->
                                when (c) {
                                    is Cell.Header -> SectionHeader(c.letter)
                                    is Cell.Group -> GroupHeader(c.label, c.count)
                                    is Cell.App -> DrawerApp(controller, c.app, settings.drawerLabels, badge(c.app), isNew(c.app), row = i / cols)
                                }
                            }
                        }
                    }
                    if (headers) AlphabetScrubber(
                        letters = sections.keys.toList(),
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(44.dp).navigationBarsPadding(),
                        onLetter = { l -> sections[l]?.let { scope.launch { if (settings.drawerList) listState.scrollToItem(it) else gridState.scrollToItem(it) } } },
                        onTick = { controller.haptics.tick() },
                    )
                }
            } else {
                SearchResults(controller, visible)
            }
        }
    }
}

@Composable
private fun DrawerApp(controller: LauncherController, app: AppEntry, labels: Boolean, badge: Boolean = false, isNew: Boolean = false, row: Int = 0, prediction: Boolean = false) {
    val palette = LocalPalette.current
    val motion = LocalMotionScale.current
    val press = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val rise = with(LocalDensity.current) { 26.dp.toPx() }
    Box(
        Modifier.fillMaxWidth().graphicsLayer {
            // Rows arrive one after another as the drawer opens (read in the layer only: no recomposition).
            val t = ((controller.drawerProgress - 0.45f - row.coerceAtMost(8) * 0.04f) / 0.4f).coerceIn(0f, 1f)
            val e = 1f - (1f - t) * (1f - t)
            alpha = e
            translationY = (1f - e) * rise
        },
    ) {
        AppTile(
            app = app, iconSize = 54.dp, showLabel = labels, labelColor = palette.onGlass, press = press.value, onGlass = false,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 2.dp)
                .graphicsLayer { val s = 1f - 0.08f * press.value; scaleX = s; scaleY = s }
                .glideTarget(
                    key = app.key, menu = controller.menu,
                    onPress = { down -> scope.launch { if (down) press.animateTo(1f, Springs.Snappy.spec(motion)) else press.animateTo(0f, androidx.compose.animation.core.spring(0.45f, 520f)) } },
                    onTap = { b -> controller.launch(app, b, fromPrediction = prediction) },
                    onLongPress = { b -> controller.appMenu(app, b) },
                ),
        )
        if (badge || isNew) Box(
            Modifier.align(Alignment.TopCenter).offset(x = 24.dp, y = 10.dp).size(if (badge) 10.dp else 8.dp)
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

/** List mode: icon, name, and what's going on with the app. */
@Composable
private fun DrawerRow(controller: LauncherController, app: AppEntry, badge: Boolean, isNew: Boolean, uses: Float?) {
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
            .graphicsLayer { val s = 1f - 0.03f * press.value; scaleX = s; scaleY = s }
            .clip(RoundedCornerShape(18.dp))
            .background(palette.accent.copy(alpha = 0.10f * press.value))
            .glideTarget(
                key = app.key, menu = controller.menu,
                onPress = { down -> scope.launch { if (down) press.animateTo(1f, Springs.Snappy.spec(motion)) else press.animateTo(0f, androidx.compose.animation.core.spring(0.45f, 520f)) } },
                onTap = { b -> controller.launch(app, b) },
                onLongPress = { b -> controller.appMenu(app, b) },
            )
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconView(app, 42.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(app.label, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 15.5.sp, color = palette.onGlass), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, style = TextStyle(fontFamily = Flex.ui, fontSize = 12.sp, color = palette.onGlassMuted), maxLines = 1)
        }
        if (badge) Box(Modifier.size(9.dp).background(palette.accentAlt, CircleShape))
    }
}

/** "All", "Most used", "New", the categories this phone has, and "Work"; plus the view options. */
private fun drawerFilters(apps: List<AppEntry>, counts: Map<String, Float>, now: Long): List<Pair<String, String>> = buildList {
    add("all" to "All")
    if (counts.isNotEmpty()) add("used" to "Most used")
    if (apps.any { it.firstInstallTime > now - 14 * 86_400_000L }) add("new" to "New")
    val present = apps.groupingBy { it.category }.eachCount()
    AppCategory.entries.filter { it != AppCategory.Other && (present[it] ?: 0) >= 2 }.forEach { add(it.name to it.label) }
    if (apps.any { it.isWork }) add("work" to "Work profile")
}

@Composable
private fun FilterRow(filters: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit, onOptions: (Rect) -> Unit) {
    val palette = LocalPalette.current
    var optionsAt by remember { mutableStateOf(Rect.Zero) }
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.lazy.LazyRow(
            Modifier.weight(1f), contentPadding = PaddingValues(start = 18.dp, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(filters.size, key = { filters[it].first }) { i ->
                val (id, label) = filters[i]
                val on = id == selected
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (on) palette.accent.copy(alpha = 0.26f) else palette.glassTint)
                        .pressable({ onPick(id) })
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) { Text(label, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 13.sp, color = if (on) palette.onGlass else palette.onGlassMuted), maxLines = 1) }
            }
        }
        Box(
            Modifier
                .padding(end = 14.dp)
                .size(38.dp)
                .clip(CircleShape)
                .background(palette.glassTint)
                .onGloballyPositioned { optionsAt = it.boundsInRoot() }
                .pressable({ onOptions(optionsAt) }),
            contentAlignment = Alignment.Center,
        ) { Image(Glyphs.Bars, null, Modifier.size(17.dp), colorFilter = ColorFilter.tint(palette.onGlass)) }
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
private fun NextUpRow(controller: LauncherController, cols: Int) {
    val palette = LocalPalette.current
    // Same columns as the grid below, so every icon lines up with the ones under it.
    Column {
        Text("Next up", style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 13.sp, color = palette.onGlassMuted), modifier = Modifier.padding(start = 10.dp, bottom = 2.dp))
        PredictionIcons(controller, cols, LocalSettings.current.drawerLabels)
        Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp).height(0.8.dp).background(palette.glassEdge))
    }
}

/** Keep prediction priority on the physical right without mirroring normal drawer content. */
@Composable
private fun PredictionIcons(controller: LauncherController, cols: Int, labels: Boolean) {
    val apps = controller.nextUp.take(cols)
    val contentDirection = LocalLayoutDirection.current
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth()) {
            repeat(cols - apps.size) { Spacer(Modifier.weight(1f)) }
            apps.asReversed().forEach { app ->
                androidx.compose.runtime.key(app.key) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        CompositionLocalProvider(LocalLayoutDirection provides contentDirection) {
                            DrawerApp(controller, app, labels, prediction = true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupHeader(label: String, count: Int) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 18.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 15.sp, color = palette.onGlass))
        Spacer(Modifier.width(8.dp))
        Text("$count", style = TextStyle(fontFamily = Flex.ui, fontSize = 12.sp, color = palette.onGlassMuted))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).height(0.8.dp).background(palette.glassEdge))
    }
}

/**
 * What you see when you tap the search field before typing: apps you're likely to want, what you
 * searched for before, and the kinds of things search can do, each one tap away.
 */
@Composable
private fun SearchSuggestions(controller: LauncherController, apps: List<AppEntry>, cols: Int, onDone: () -> Unit) {
    val palette = LocalPalette.current
    val now = remember { System.currentTimeMillis() }
    val fresh = remember(apps) { apps.filter { it.firstInstallTime > now - 7 * 86_400_000L }.sortedByDescending { it.firstInstallTime }.take(cols) }
    val tries = listOf("timer 10m" to Glyphs.Timer, "alarm 7am" to Glyphs.Alarm, "18% of 2400" to Glyphs.Calc, "wifi" to Glyphs.Gear, "bluetooth" to Glyphs.Gear)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 32.dp)) {
        if (controller.nextUp.isNotEmpty()) item("s") {
            Column(Modifier.animateItem()) {
                SuggestTitle("Suggested")
                PredictionIcons(controller, cols, labels = true)
            }
        }
        if (controller.recentSearches.isNotEmpty()) item("r") {
            Column(Modifier.animateItem()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SuggestTitle("Recent", Modifier.weight(1f))
                    Text("Clear", style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 12.sp, color = palette.accent),
                        modifier = Modifier.padding(end = 12.dp, top = 12.dp).pressable({ controller.clearRecentSearches() }))
                }
                androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(controller.recentSearches.size) { i ->
                        val q = controller.recentSearches[i]
                        SuggestChip(q, Glyphs.Clock) { controller.query = q }
                    }
                }
            }
        }
        item("t") {
            Column(Modifier.animateItem()) {
                SuggestTitle("Try")
                androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(tries.size) { i -> SuggestChip(tries[i].first, tries[i].second) { controller.query = tries[i].first } }
                }
            }
        }
        if (fresh.isNotEmpty()) item("n") {
            Column(Modifier.animateItem()) {
                SuggestTitle("Recently installed")
                Row(Modifier.fillMaxWidth()) {
                    fresh.forEach { a -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { DrawerApp(controller, a, true) } }
                    repeat(cols - fresh.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        item("x") {
            Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.Center) {
                Text("Show all apps", style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 13.sp, color = palette.onGlassMuted),
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(palette.glassTint).pressable(onDone).padding(horizontal = 16.dp, vertical = 9.dp))
            }
        }
    }
}

@Composable
private fun SuggestTitle(t: String, modifier: Modifier = Modifier) {
    Text(t, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 13.sp, color = LocalPalette.current.onGlassMuted), modifier = modifier.padding(start = 12.dp, top = 14.dp, bottom = 6.dp))
}

@Composable
private fun SuggestChip(label: String, icon: ImageVector, onTap: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(palette.glassTint).pressable(onTap).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(icon, null, Modifier.size(15.dp), colorFilter = ColorFilter.tint(palette.accent))
        Spacer(Modifier.width(8.dp))
        Text(label, style = TextStyle(fontFamily = Flex.ui, fontSize = 13.5.sp, color = palette.onGlass), maxLines = 1)
    }
}

@Composable
private fun SearchBar(controller: LauncherController, focus: FocusRequester, apps: List<AppEntry>, onFocus: (Boolean) -> Unit = {}, onTapField: () -> Unit = {}) {
    val palette = LocalPalette.current
    val ctx = LocalContext.current
    Row(
        Modifier
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .fillMaxWidth()
            .height(52.dp)
            .glass(RoundedCornerShape(26.dp), emphasis = 1.3f)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(Glyphs.Search, null, Modifier.size(20.dp), colorFilter = ColorFilter.tint(palette.onGlassMuted))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            if (controller.query.isEmpty()) {
                Text("Search apps, settings, math, \"timer 5m\"", style = TextStyle(fontFamily = Flex.ui, fontSize = 16.sp, color = palette.onGlassMuted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = controller.query,
                onValueChange = { controller.query = it },
                singleLine = true,
                textStyle = TextStyle(fontFamily = Flex.ui, fontSize = 16.sp, color = palette.onGlass),
                cursorBrush = SolidColor(palette.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { runTopResult(ctx, controller, apps) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus)
                    .onFocusChanged { onFocus(it.isFocused) }
                    .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false); onTapField() } },
            )
        }
    }
}

/** Enter runs the top result: copy a calculation, run a command, or launch the best app. */
private fun runTopResult(ctx: Context, controller: LauncherController, apps: List<AppEntry>) {
    val top = SearchEngine.search(controller.query, apps, controller.predictedKeys()).firstOrNull() ?: return
    perform(ctx, controller, top)
}

private fun perform(ctx: Context, controller: LauncherController, r: SearchResult) {
    controller.recordSearch()
    when (r) {
        is SearchResult.App -> controller.launch(r.app, null)
        is SearchResult.Calc -> {
            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("result", r.value))
            controller.haptics.confirm()
        }
        is SearchResult.Command -> start(ctx, r.intent)
        is SearchResult.SettingsPage -> start(ctx, r.intent)
        is SearchResult.Web -> start(ctx, r.intent)
    }
}

private fun start(ctx: Context, i: Intent) {
    runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
private fun SearchResults(controller: LauncherController, apps: List<AppEntry>) {
    val palette = LocalPalette.current
    val ctx = LocalContext.current
    val results = remember(controller.query, apps) { SearchEngine.search(controller.query, apps, controller.predictedKeys()) }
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
    val ai = ctx.atmos.ai
    val canAsk = remember(controller.query) { ai.looksLikeRequest(controller.query) }
    var askReply by remember(controller.query) { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp)) {
        if (canAsk) {
            item {
                ResultCard(Glyphs.Sparkle, askReply ?: "Ask Atmos", if (askReply == null) "\u201c${controller.query.trim()}\u201d" else "Tap to ask again") {
                    val q = controller.query
                    askReply = "Thinking\u2026"
                    controller.haptics.tick()
                    controller.launchUi { askReply = ai.runCommand(q); controller.haptics.confirm() }
                }
            }
        }
        results.filterIsInstance<SearchResult.Calc>().forEach { c ->
            item {
                ResultCard(Glyphs.Calc, "= ${c.value}", "Tap to copy", big = true) { perform(ctx, controller, c) }
            }
        }
        results.filterIsInstance<SearchResult.Command>().forEach { c ->
            item { ResultCard(Glyphs.Timer, c.title, c.subtitle) { perform(ctx, controller, c) } }
        }
        if (appHits.isNotEmpty()) {
            item {
                Column(Modifier.padding(vertical = 6.dp)) {
                    appHits.chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { hit -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { DrawerApp(controller, hit.app, true) } }
                            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        if (shortcutHits.isNotEmpty()) items(shortcutHits, key = { it.second.id + it.first.key }) { (owner, sc) ->
            ResultCard(Glyphs.Shortcut, sc.shortLabel?.toString() ?: "Shortcut", owner.label) {
                appGraph.apps.startShortcut(sc, null); controller.haptics.confirm()
            }
        }
        items(results.filterIsInstance<SearchResult.SettingsPage>()) { s -> ResultCard(Glyphs.Gear, s.title, "Settings") { perform(ctx, controller, s) } }
        items(results.filterIsInstance<SearchResult.Web>()) { w -> ResultCard(Glyphs.Globe, "Search the web for \"${w.query}\"", "Browser") { perform(ctx, controller, w) } }
    }
}

@Composable
private fun ResultCard(icon: ImageVector, title: String, subtitle: String, big: Boolean = false, onTap: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .padding(vertical = 5.dp)
            .fillMaxWidth()
            .glass(RoundedCornerShape(20.dp), emphasis = 1.2f)
            .pressable(onTap)
            .padding(horizontal = 16.dp, vertical = if (big) 16.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).glass(CircleShape), contentAlignment = Alignment.Center) {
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
    Box(
        modifier
            .onSizeChanged { height = it.height.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    fun pick(y: Float) {
                        val ls = latest
                        fingerY = y.coerceIn(0f, height)
                        val i = (fingerY / height * ls.size).toInt().coerceIn(0, ls.lastIndex)
                        if (ls[i] != current) { current = ls[i]; onTick(); onLetter(ls[i]) }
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
