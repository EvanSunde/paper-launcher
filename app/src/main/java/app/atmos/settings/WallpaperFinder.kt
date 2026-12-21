package app.atmos.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.atmos.AtmosApp
import app.atmos.ui.common.pressable
import app.atmos.vision.ModelStore
import app.atmos.vision.SmartModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Wallpapers by what they show: a description ("snowy peaks at dawn"), or more like the one on screen.
 * Needs the optional image model; description search also needs the text model.
 */
@Composable
internal fun WallpaperFinder() {
    val app = LocalContext.current.applicationContext as AtmosApp
    val sense = app.sense
    val wall = app.wallpapers
    val visionState by app.models.state(SmartModel.Vision).collectAsStateWithLifecycle()
    val searchState by app.models.state(SmartModel.VisionSearch).collectAsStateWithLifecycle()
    val scene by wall.scene.collectAsStateWithLifecycle()
    val entries by wall.entries.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var reading by remember { mutableStateOf(false) }

    SettingsSection("Find wallpapers", "Reads each photo on this phone with the optional image model. Nothing leaves the phone.") {
        if (visionState != ModelStore.State.Ready) {
            InfoRow("Get \u201cWallpaper understanding\u201d in Permissions and downloads to see similar photos, keep rotation varied, and (with \u201cWallpaper search\u201d) find photos by describing them.")
            return@SettingsSection
        }
        val read = remember(tick, entries.size) { sense.indexedCount().coerceAtMost(entries.size) }
        ActionRow(if (reading) "Reading your wallpapers\u2026" else "Read my wallpapers now",
            "$read of ${entries.size} read. Also done while charging overnight.", SettingsIcons.Sparkle) {
            if (reading) return@ActionRow
            reading = true
            scope.launch {
                runCatching { sense.index(entries.keys.toList(), 200) { id -> entries[id]?.let { e -> wall.screen().let { (w, h) -> wall.decodeCover(e, w / 2, h / 2) } } } }
                reading = false; tick++
            }
        }
        val current = scene?.entry?.id
        val like = remember(current, tick, entries.size) { current?.let { sense.similar(it, entries.keys, 8) }.orEmpty() }
        if (like.isNotEmpty()) {
            RowText("Like this one", null, true, Modifier.padding(start = RowPadding, top = 10.dp))
            Thumbs(like.map { it.first }) { wall.select(it) }
        }
        if (searchState == ModelStore.State.Ready) {
            var query by remember { mutableStateOf("") }
            var found by remember { mutableStateOf<List<String>>(emptyList()) }
            LaunchedEffect(query, tick) {
                if (query.trim().length < 3) { found = emptyList(); return@LaunchedEffect }
                delay(350)
                found = sense.search(query, entries.keys).map { it.first }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = RowPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, label = { Text("Describe a wallpaper") }, placeholder = { Text("snowy peaks at dawn") },
                    singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                if (query.trim().length >= 3 && found.isEmpty()) Text("No close match among the photos read so far.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (found.isNotEmpty()) Thumbs(found) { wall.select(it) }
        }
    }
}

@Composable
internal fun Thumbs(ids: List<String>, onPick: (String) -> Unit) {
    val wall = (LocalContext.current.applicationContext as AtmosApp).wallpapers
    LazyRow(contentPadding = PaddingValues(horizontal = RowPadding, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(ids, key = { it }) { id ->
            val thumb by produceState<ImageBitmap?>(null, id) { value = wall.thumbnail(id) }
            Box(
                Modifier.width(72.dp).height(128.dp).clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .semantics { contentDescription = "Use this wallpaper" }
                    .pressable({ onPick(id) }),
            ) {
                thumb?.let { Image(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop) }
            }
        }
    }
}
