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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
import kotlinx.coroutines.launch

/**
 * The wallpaper sheet, opened by long-pressing the wallpaper. Press and hold the filmstrip, then slide:
 * each wallpaper previews full-screen under your finger, and lifting applies it.
 */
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
    BackHandler { dismiss() }

    val list = remember(config, entries) { repo.playlistEntries(config) }
    val current = scene?.entry?.id
    val active = controller.wallpaperActive

    CompositionLocalProvider(LocalPalette provides palette) {
    // A soft scrim follows the sheet, so Home recedes as it rises.
    Box(Modifier.fillMaxSize().drawBehind { drawRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.24f * (1f - slide.value))) }
        .pointerInput(Unit) { detectTapGestures { dismiss() } }) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .graphicsLayer { translationY = slide.value * sheetPx }
                .glass(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp), emphasis = 1.8f)
                .background(material.support)
                .pointerInput(Unit) { detectTapGestures { } }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onVerticalDrag = { _, d -> scope.launch { slide.snapTo((slide.value + d / sheetPx).coerceIn(0f, 1f)) } },
                        onDragEnd = { if (slide.value > 0.25f) dismiss() else scope.launch { slide.animateTo(0f, popupSpec(true, motion, slide.value)) } },
                    )
                }
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            CompositionLocalProvider(LocalBackdrop provides null) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(width = 36.dp, height = 4.dp).background(palette.onGlassMuted, CircleShape))
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Wallpaper", style = TextStyle(fontFamily = Flex.family(650, 100f, 28f), fontSize = 22.sp, color = palette.onGlass))
                Spacer(Modifier.weight(1f))
                val pl = config.playlists.firstOrNull { it.id == config.active }
                Pill(pl?.name ?: "Playlist", Glyphs.Folder) {
                    val i = config.playlists.indexOfFirst { it.id == config.active }
                    repo.setActivePlaylist(config.playlists[(i + 1) % config.playlists.size].id)
                }
            }
            Spacer(Modifier.height(12.dp))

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
                    "Add a folder (it is checked for new photos once a day) or pick some photos.",
                    style = TextStyle(fontFamily = Flex.ui, fontSize = 14.sp, color = palette.onGlassMuted),
                    modifier = Modifier.padding(vertical = 18.dp),
                )
            } else {
                // All, your favourites, or what you said never to show (tap one there to allow it again).
                // The wallpaper on screen is always in the strip, even when the playlist's filter no longer
                // includes it (a description playlist, once the photo has been read).
                var view by remember { mutableIntStateOf(0) }
                val favs = remember(config, entries) { repo.favoriteEntries(config).map { it.id } }
                val banned = remember(config, entries) { repo.bannedEntries(config).map { it.id } }
                val strip = list.map { it.id }.let { ids -> if (current != null && current !in ids && current !in config.banned) listOf(current) + ids else ids }
                ChipRow(listOf("All ${strip.size}", "Favourites ${favs.size}", "Never shown ${banned.size}"), view) { view = it }
                Spacer(Modifier.height(8.dp))
                when (view) {
                    1 -> if (favs.isEmpty()) Hint("Tap the heart below to keep a wallpaper here.") else {
                        Filmstrip(controller, favs, current, config.favorites)
                        Spacer(Modifier.height(8.dp))
                        ChipRow(listOf("Rotate through all", "Only favourites"), if (config.favoritesOnly) 1 else 0) { repo.setFavoritesOnly(it == 1) }
                    }
                    2 -> if (banned.isEmpty()) Hint("Nothing hidden. \u201cNever show\u201d keeps a wallpaper out of rotation; it appears here.") else {
                        Hint("Tap one to show it again.")
                        Filmstrip(controller, banned, current, config.favorites, onPick = { id -> repo.unban(id); controller.haptics.confirm() })
                    }
                    else -> Filmstrip(controller, strip, current, config.favorites)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Action(Glyphs.Prev, "Previous") { repo.previous() }
                Action(if (current != null && current in config.favorites) Glyphs.HeartFilled else Glyphs.Heart, "Favorite") { repo.toggleFavorite() }
                Action(Glyphs.Keep, if (repo.keptToday) "Kept today" else "Keep today", on = repo.keptToday) { repo.keepForToday() }
                Action(Glyphs.Ban, "Never show") { repo.ban() }
                Action(Glyphs.Next, "Next") { repo.next() }
            }
            Spacer(Modifier.height(16.dp))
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
    }
    }
}

private fun folderName(uri: String): String = runCatching {
    Uri.decode(Uri.parse(uri).lastPathSegment ?: uri).substringAfterLast(':').ifEmpty { "Folder" }
}.getOrDefault("Folder")

@Composable
private fun Hint(text: String) {
    Text(text, style = TextStyle(fontFamily = Flex.ui, fontSize = 13.sp, color = LocalPalette.current.onGlassMuted), modifier = Modifier.padding(vertical = 6.dp))
}

@Composable
private fun Filmstrip(
    controller: LauncherController, ids: List<String>, current: String?, favorites: Set<String>,
    onPick: ((String) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val repo = ctx.atmos.wallpapers
    val palette = LocalPalette.current
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(current, ids) { ids.indexOf(current).takeIf { it >= 0 }?.let { state.scrollToItem((it - 2).coerceAtLeast(0)) } }
    LazyRow(
        state = state,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().height(150.dp).pointerInput(ids) {
            // Hold, then slide: previews follow the finger; lift applies. A plain swipe still scrolls.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                controller.haptics.longPress()
                var hovered: String? = null
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    ch.consume()
                    if (!ch.pressed) break
                    val x = ch.position.x.toInt()
                    val item = state.layoutInfo.visibleItemsInfo.firstOrNull { x in it.offset until it.offset + it.size }
                    val id = item?.let { ids.getOrNull(it.index) }
                    if (id != null && id != hovered) {
                        hovered = id
                        controller.haptics.tick()
                        scope.launch { val img = repo.preview(id); if (hovered == id) controller.previewImage = img }
                    }
                }
                hovered?.let { repo.select(it); controller.haptics.confirm() }
                controller.previewImage = null
            }
        },
    ) {
        items(ids, key = { it }) { id ->
            val thumb by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, id) { value = repo.thumbnail(id) }
            Box(
                Modifier
                    .size(width = 68.dp, height = 146.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.glassTint)
                    .then(if (id == current) Modifier.border(2.dp, palette.accent, RoundedCornerShape(14.dp)) else Modifier)
                    .pressable({ if (onPick != null) onPick(id) else { repo.select(id); controller.haptics.confirm() } }),
            ) {
                thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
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
                    .pressable({ onPick(i) })
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) { Text(l, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 12.5.sp, color = palette.onGlass)) }
        }
    }
}
