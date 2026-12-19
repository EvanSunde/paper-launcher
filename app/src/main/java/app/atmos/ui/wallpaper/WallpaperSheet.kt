package app.atmos.ui.wallpaper

import app.atmos.core.color.editorGlass
import app.atmos.ui.glass.LocalBackdrop
import androidx.compose.runtime.CompositionLocalProvider
import app.atmos.ui.common.pressable
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.atmos.atmos
import app.atmos.core.motion.LocalMotionScale
import app.atmos.core.motion.popupSpec
import app.atmos.ui.LauncherController
import app.atmos.ui.common.Glyphs
import app.atmos.ui.glass.LocalPalette
import app.atmos.ui.glass.glass
import app.atmos.ui.theme.Flex
import app.atmos.wallpaper.ColorPolicy
import app.atmos.wallpaper.Rotation
import app.atmos.wallpaper.WallCollection
import app.atmos.wallpaper.WallBrowsePhoto
import app.atmos.wallpaper.WallpaperBrowse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Home wallpaper editor. A selected photo stays a draft until Apply. */
@Composable
fun WallpaperSheet(controller: LauncherController) {
    val ctx = LocalContext.current
    val repo = ctx.atmos.wallpapers
    val scenePalette = LocalPalette.current
    val material = remember(scenePalette) { editorGlass(scenePalette, 1.8f) }
    val palette = material.palette
    val motion = LocalMotionScale.current
    val config by repo.config.collectAsStateWithLifecycle()
    val entries by repo.entries.collectAsStateWithLifecycle()
    val scene by repo.scene.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val slide = remember { Animatable(1f) }
    val sheetPx = with(LocalDensity.current) { 640.dp.toPx() }
    LaunchedEffect(Unit) { slide.animateTo(0f, popupSpec(true, motion)) }
    val closing = androidx.compose.runtime.remember { booleanArrayOf(false) }
    fun dismiss() = scope.launch {
        if (closing[0]) return@launch
        closing[0] = true
        slide.animateTo(1f, popupSpec(false, motion, 1f - slide.value)); controller.closeSheet()
    }

    var draftPlaylist by remember(config.active) { mutableStateOf<String?>(null) }
    var playlistPicker by remember { mutableStateOf(false) }
    val playlistId = draftPlaylist?.takeIf { id -> config.playlists.any { it.id == id } } ?: config.active
    val playlistChanged = playlistId != config.active
    val list = remember(config, entries, playlistId) { repo.editorPlaylistEntries(playlistId, config) }
    val current = scene?.entry?.id
    val active = controller.wallpaperActive
    var draft by remember(playlistId) { mutableStateOf<String?>(null) }
    var draftThumb by remember(playlistId) { mutableStateOf<Pair<String, ImageBitmap>?>(null) }
    var applying by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val ids = remember(list) { list.map { it.id } }
    var browsing by remember(playlistId) { mutableStateOf(false) }
    var query by remember(playlistId) { mutableStateOf("") }
    var collection by remember(playlistId) { mutableStateOf(WallCollection.All) }
    var anchor by remember(playlistId) { mutableStateOf<String?>(null) }
    var indexRequest by remember(playlistId, list) { mutableStateOf<Pair<String?, Set<String>>?>(null) }
    var attempted by remember(playlistId, list) { mutableStateOf(emptySet<String>()) }
    var photos by remember(playlistId, list) { mutableStateOf<List<WallBrowsePhoto>?>(null) }
    var working by remember(playlistId, list) { mutableStateOf(false) }
    val anchorAvailable = anchor?.takeIf { it in ids }
    LaunchedEffect(browsing, list, config.favorites, indexRequest) {
        if (!browsing) return@LaunchedEffect
        working = true
        val request = indexRequest
        try {
            if (request != null) attempted = attempted + repo.indexBrowseBatch(list, request.second, request.first)
            photos = repo.browsePhotos(list, config.favorites)
        } finally {
            if (request != null && indexRequest == request) indexRequest = null
            working = false
        }
    }
    val chosen = if (collection == WallCollection.Similar && anchorAvailable == null) WallCollection.All else collection
    val rawFilter = browsing && (chosen != WallCollection.All || query.isNotBlank())
    val filtered by produceState<Pair<Triple<WallCollection, String, String?>, List<String>>?>(
        null, rawFilter, photos, chosen, query, anchorAvailable,
    ) {
        val data = photos
        value = if (!rawFilter || data == null) null else {
            val key = Triple(chosen, query, anchorAvailable)
            key to withContext(Dispatchers.Default) { WallpaperBrowse.ids(data, chosen, query, anchorAvailable) }
        }
    }
    val currentFilter = Triple(chosen, query, anchorAvailable)
    val matching = filtered?.takeIf { it.first == currentFilter }?.second
    val visibleIds = if (rawFilter) matching.orEmpty() else ids
    val selection = wallpaperDraft(draft, current, ids, playlistChanged)
    val previewId = selection.previewId
    val loaded by produceState<Pair<String, ImageBitmap?>?>(null, previewId) {
        value = previewId?.let { it to repo.preview(it) }
    }
    val sceneBitmap = scene?.takeIf { it.entry.id == previewId }?.bitmap
    val scenePreview = remember(sceneBitmap) { sceneBitmap?.asImageBitmap() }
    val detailPreview = loaded?.takeIf { it.first == previewId }?.second ?: scenePreview
    val preview = detailPreview ?: draftThumb?.takeIf { it.first == previewId }?.second

    fun apply() {
        val id = selection.applyId ?: return
        if (applying || preview == null) return
        applying = true
        failed = false
        scope.launch {
            val accepted = repo.applyEditorSelection(playlistId, id)
            // The repository schedules scene decoding separately from committing the selection.
            val shown = accepted && withTimeoutOrNull(12_000L) { repo.scene.first { it?.entry?.id == id } } != null
            applying = false
            if (shown) { draftPlaylist = null; draft = null; draftThumb = null; controller.haptics.confirm() } else failed = true
        }
    }
    BackHandler {
        if (expanded) expanded = false
        else if (!applying && playlistPicker) playlistPicker = false
        else if (!applying && browsing) browsing = false
        else if (!applying) dismiss()
    }

    CompositionLocalProvider(LocalPalette provides palette) {
    // A soft scrim follows the sheet, so Home recedes as it rises.
    Box(Modifier.fillMaxSize().drawBehind { drawRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.24f * (1f - slide.value))) }
        .pointerInput(applying) { detectTapGestures { if (!applying) dismiss() } }) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
                .graphicsLayer { translationY = slide.value * sheetPx }
                .glass(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp), emphasis = 1.8f)
                .background(material.support)
                .pointerInput(Unit) { detectTapGestures { } }
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            CompositionLocalProvider(LocalBackdrop provides null) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(width = 36.dp, height = 4.dp).background(palette.onGlassMuted, CircleShape))
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Wallpaper", style = TextStyle(fontFamily = Flex.family(650, 100f, 28f), fontSize = 22.sp, color = palette.onGlass))
                Spacer(Modifier.weight(1f))
                val pl = config.playlists.firstOrNull { it.id == playlistId }
                Pill(pl?.name ?: "Playlist", Glyphs.Folder) {
                    if (!applying && config.playlists.size > 1) playlistPicker = !playlistPicker
                }
            }
            if (playlistPicker) {
                Spacer(Modifier.height(8.dp))
                Label("PREVIEW A PLAYLIST")
                ChipRow(config.playlists.map { it.name }, config.playlists.indexOfFirst { it.id == playlistId }) { i ->
                    if (!applying) {
                        draftPlaylist = config.playlists[i].id
                        playlistPicker = false
                        failed = false
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (previewId != null) {
                Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(Modifier.width(100.dp).aspectRatio(0.53f).clip(RoundedCornerShape(18.dp))
                        .background(palette.glassTint).border(1.dp, palette.glassEdge, RoundedCornerShape(18.dp))
                        .pressable({ if (detailPreview != null) expanded = true }).testTag("wallpaper-crop-preview"),
                        contentAlignment = Alignment.Center) {
                        preview?.let { Image(it, "View full wallpaper preview", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                            ?: Text(if (loaded?.first == previewId) "Unavailable" else "Loading", color = palette.onGlassMuted, fontSize = 11.sp)
                    }
                    Column(Modifier.weight(1f)) {
                        Label("HOME PREVIEW")
                        Text(if (selection.applyId != null) "Selected photo" else "Current photo",
                            color = palette.onGlass, fontFamily = Flex.uiMedium, fontSize = 20.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(if (selection.applyId != null) "Not applied yet." else if (active) "In use by Paper." else "Ready for Paper wallpapers.",
                            color = palette.onGlassMuted, fontSize = 13.sp)
                        if (detailPreview != null) {
                            Spacer(Modifier.height(9.dp))
                            Pill("Full preview", null) { expanded = true }
                        }
                    }
                }
            }

            if (!active) {
                Row(
                    Modifier.fillMaxWidth().glass(RoundedCornerShape(18.dp), emphasis = 1.2f).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Turn on Paper wallpapers for playlists, frosted glass and the depth clock: on Home and the lock screen, or Home only.",
                        style = TextStyle(fontFamily = Flex.ui, fontSize = 13.sp, color = palette.onGlass), modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    var at by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
                    Box(Modifier.onGloballyPositioned { at = it.boundsInRoot() }) {
                        Pill("Turn on", Glyphs.Check) { controller.chooseWallpaperMode(at) }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            if (list.isEmpty()) {
                Text(
                    if (playlistChanged) "No photos in this playlist. Choose another to apply."
                    else "Add a folder (it is checked for new photos once a day) or pick some photos.",
                    style = TextStyle(fontFamily = Flex.ui, fontSize = 14.sp, color = palette.onGlassMuted),
                    modifier = Modifier.padding(vertical = 18.dp),
                )
            } else {
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Label("CHOOSE A PHOTO") }
                    Pill(if (browsing) "Close browse" else "Browse", if (browsing) Glyphs.Close else Glyphs.Search) {
                        if (!applying) browsing = !browsing
                    }
                }
                if (browsing) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it.take(WallpaperBrowse.QUERY_LIMIT) },
                        modifier = Modifier.fillMaxWidth().testTag("wallpaper-browse-search"),
                        label = { Text("Search names, tags and colors") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = palette.onGlass, unfocusedTextColor = palette.onGlass,
                            focusedBorderColor = palette.accent, unfocusedBorderColor = palette.glassEdge,
                            focusedLabelColor = palette.onGlass, unfocusedLabelColor = palette.onGlassMuted,
                            cursorColor = palette.onGlass,
                        ),
                    )
                    Spacer(Modifier.height(8.dp))
                    val collections = WallCollection.entries.filter { it != WallCollection.Similar || anchorAvailable != null }
                    ChipRow(collections.map { it.label }, collections.indexOf(chosen)) { collection = collections[it] }
                    Spacer(Modifier.height(8.dp))
                    val available = photos
                    val total = available?.size ?: 0
                    val analyzed = available?.count { it.look != null } ?: 0
                    val pending = available?.any { it.look == null && it.id !in attempted } == true
                    val previewLook = available?.any { it.id == previewId && it.look != null } == true
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (pending && !working) Pill(if (analyzed == 0) "Analyze colors" else "Analyze more", null) {
                            if (!working && !applying && indexRequest == null) indexRequest = previewId to attempted
                        }
                        if (previewLook) Pill("Find similar to preview", null) {
                            anchor = previewId
                            collection = WallCollection.Similar
                            query = ""
                        }
                        if (query.isNotBlank()) Pill("Clear search", Glyphs.Close) { query = "" }
                    }
                    val hint = when {
                        working -> "Reading wallpapers on this device…"
                        available == null -> "Loading your wallpaper library…"
                        chosen == WallCollection.Similar -> "Matched by palette and composition."
                        analyzed < total && pending -> "$analyzed of $total analyzed. Colors stay on this device."
                        analyzed < total -> "$analyzed of $total analyzed. Some photos could not be read."
                        else -> "$total photos · browsing doesn’t change rotation"
                    }
                    Text(hint, color = palette.onGlassMuted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 7.dp))
                }
                if (visibleIds.isEmpty()) {
                    Text(if (rawFilter && matching == null) "Searching…" else "No matching wallpapers.",
                        color = palette.onGlassMuted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp))
                } else Filmstrip(visibleIds, previewId, current, config.favorites, entries) { id, thumb ->
                    if (!applying) {
                        draft = id
                        draftThumb = thumb?.let { id to it }
                        failed = false
                        controller.haptics.tick()
                    }
                }
            }
            if (!playlistChanged) {
            Spacer(Modifier.height(14.dp))
            Label("APPLIED PHOTO TOOLS")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Action(Glyphs.Prev, "Previous") { if (!applying) repo.previous() }
                Action(if (current != null && current in config.favorites) Glyphs.HeartFilled else Glyphs.Heart, "Favorite") { if (!applying) repo.toggleFavorite() }
                Action(Glyphs.Keep, if (repo.keptToday) "Kept today" else "Keep today", on = repo.keptToday) { if (!applying) repo.keepForToday() }
                Action(Glyphs.Ban, "Never show") { if (!applying) repo.ban() }
                Action(Glyphs.Next, "Next") { if (!applying) repo.next() }
            }
            Spacer(Modifier.height(16.dp))
            Label("PLAYLIST OPTIONS · SAVE IMMEDIATELY")
            Label("Change every")
            ChipRow(Rotation.entries.map { it.label }, config.rotation.ordinal) { repo.setRotation(Rotation.entries[it]) }
            Spacer(Modifier.height(10.dp))
            Label("Update system colors")
            ChipRow(ColorPolicy.entries.map { it.label }, config.colorPolicy.ordinal) { repo.setColorPolicy(ColorPolicy.entries[it]) }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill("Add folder", Glyphs.Folder) { controller.pickFolder() }
                Pill("Add photos", Glyphs.Plus) { controller.pickImages() }
            }
            val folders = config.playlists.firstOrNull { it.id == config.active }?.folders.orEmpty()
            folders.forEach { f ->
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(Glyphs.Folder, null, Modifier.size(16.dp), colorFilter = ColorFilter.tint(palette.onGlassMuted))
                    Spacer(Modifier.width(8.dp))
                    Text(folderName(f), style = TextStyle(fontFamily = Flex.ui, fontSize = 13.sp, color = palette.onGlass), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${entries.values.count { it.source == f }} photos", style = TextStyle(fontFamily = Flex.ui, fontSize = 12.sp, color = palette.onGlassMuted))
                    Spacer(Modifier.width(8.dp))
                    Image(Glyphs.Close, "Remove folder", Modifier.size(18.dp).pointerInput(f) { detectTapGestures { repo.removeFolder(f) } }, colorFilter = ColorFilter.tint(palette.onGlassMuted))
                }
            }
            Spacer(Modifier.height(8.dp))
            }
            }
            if (failed) Text("Couldn’t apply this photo. Try again or choose another.", color = palette.onGlass, fontSize = 13.sp)
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Pill(if (selection.applyId != null || playlistChanged) "Cancel" else "Done", Glyphs.Close) { if (!applying) dismiss() }
                if (selection.applyId != null) {
                    if (applying) Label("Applying…")
                    else if (preview != null) Box(Modifier.testTag("wallpaper-apply")) {
                        Pill(if (playlistChanged) "Apply playlist" else "Apply photo", Glyphs.Check) { apply() }
                    }
                }
            }
            }
        }
        if (expanded && preview != null) {
            Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { expanded = false } }) {
                Image(preview, "Wallpaper preview", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(20.dp)
                    .background(material.support, RoundedCornerShape(50))) {
                    Pill("Back to editor", Glyphs.Close) { expanded = false }
                }
            }
        }
    }
    }
}

private fun folderName(uri: String): String = runCatching {
    Uri.decode(Uri.parse(uri).lastPathSegment ?: uri).substringAfterLast(':').ifEmpty { "Folder" }
}.getOrDefault("Folder")

@Composable
private fun Filmstrip(
    ids: List<String>, selectedId: String?, current: String?, favorites: Set<String>,
    entries: Map<String, app.atmos.wallpaper.WallEntry>, onPick: (String, ImageBitmap?) -> Unit,
) {
    val repo = LocalContext.current.atmos.wallpapers
    val palette = LocalPalette.current
    val state = rememberLazyListState()
    LaunchedEffect(current, ids) {
        val index = ids.indexOf(current)
        state.scrollToItem((index - 2).coerceAtLeast(0))
    }
    LazyRow(
        state = state,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().height(108.dp),
    ) {
        itemsIndexed(ids, key = { _, id -> id }) { position, id ->
            val name = entries[id]?.displayName.orEmpty().let { it.substringBeforeLast('.', it) }
                .ifBlank { "Wallpaper ${position + 1}" }
            val thumb by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, id) { value = repo.thumbnail(id) }
            Box(
                Modifier
                    .size(width = 64.dp, height = 104.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.glassTint)
                    .then(if (id == selectedId) Modifier.border(2.dp, palette.onGlass, RoundedCornerShape(14.dp)) else Modifier)
                    .semantics {
                        selected = id == selectedId
                        contentDescription = name
                    }
                    .testTag("wallpaper-photo-$id")
                    .pressable({ onPick(id, thumb) }),
            ) {
                thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                if (id == current) Text("Current", color = Color.White, fontSize = 10.sp,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.68f)).padding(4.dp))
                if (id in favorites) Image(Glyphs.HeartFilled, null, Modifier.align(Alignment.TopEnd).padding(5.dp).size(14.dp), colorFilter = ColorFilter.tint(palette.accent))
            }
        }
    }
}

@Composable
private fun Action(icon: ImageVector, label: String, on: Boolean = false, onTap: () -> Unit) {
    val palette = LocalPalette.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp).pressable(onTap)) {
        Box(Modifier.size(46.dp).glass(CircleShape, emphasis = if (on) 2.2f else 1.2f), contentAlignment = Alignment.Center) {
            Image(icon, label, Modifier.size(21.dp), colorFilter = ColorFilter.tint(if (on) palette.accent else palette.onGlass))
        }
        Spacer(Modifier.height(5.dp))
        Text(label, style = TextStyle(fontFamily = Flex.label, fontSize = 11.sp, color = palette.onGlassMuted), maxLines = 1)
    }
}

@Composable
fun Pill(label: String, icon: ImageVector?, onTap: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.glass(RoundedCornerShape(50), emphasis = 1.4f).pressable(onTap).padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { Image(it, null, Modifier.size(16.dp), colorFilter = ColorFilter.tint(palette.accent)); Spacer(Modifier.width(6.dp)) }
        Text(label, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 13.sp, color = palette.onGlass), maxLines = 1)
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 13.sp, color = LocalPalette.current.onGlassMuted), modifier = Modifier.padding(bottom = 6.dp))
}

@Composable
fun ChipRow(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    val palette = LocalPalette.current
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { i, l ->
            val on = i == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) palette.accent.copy(alpha = 0.28f) else palette.glassTint)
                    .border(0.8.dp, if (on) palette.accent else palette.glassEdge, RoundedCornerShape(50))
                    .semantics { this.selected = on }
                    .pressable({ onPick(i) })
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) { Text(l, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 12.5.sp, color = palette.onGlass)) }
        }
    }
}
