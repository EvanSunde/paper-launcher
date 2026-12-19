package app.atmos.wallpaper

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.AtomicFile
import android.util.Log
import android.util.LruCache
import android.view.WindowManager
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.atmos.core.color.OkLch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Calendar
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.random.Random

enum class Rotation(val minutes: Int, val label: String) {
    Off(0, "Off"), M15(15, "15 min"), M30(30, "30 min"), H1(60, "1 h"), H3(180, "3 h"), H6(360, "6 h"), Daily(1440, "Daily")
}

/** How often wallpaper colors are pushed to the system theme. Each push makes open apps reload their colors. */
enum class ColorPolicy(val label: String) { EveryChange("Every change"), Noticeable("Noticeable change"), Hourly("Hourly"), Daily("Daily"), Off("Off") }
enum class Order(val label: String) { Shuffle("Shuffle"), Sequential("In order") }

@Immutable
data class WallEntry(
    val id: String, val uri: String, val source: String, val modified: Long, val displayName: String = "",
)

@Immutable
data class Playlist(
    val id: String,
    val name: String,
    val folders: List<String> = emptyList(),
    val images: List<String> = emptyList(),
    /** Optional description filter over scene tags, e.g. "dark nature" or "no people". */
    val query: String = "",
    /** Situations ("Work", "Home"…) or moods ("mood:Focus") during which this playlist takes over. */
    val whenContexts: Set<String> = emptySet(),
)

@Immutable
data class WallConfig(
    val playlists: List<Playlist> = listOf(Playlist("main", "All wallpapers")),
    val active: String = "main",
    val rotation: Rotation = Rotation.H1,
    val colorPolicy: ColorPolicy = ColorPolicy.Noticeable,
    val order: Order = Order.Shuffle,
    /** Prefer darker wallpapers from 20:00 to 06:00 and while dark theme is on. */
    val nightDarker: Boolean = true,
    val learnRotationTaste: Boolean = false,
    val varyShuffleLooks: Boolean = false,
    val favorites: Set<String> = emptySet(),
    val banned: Set<String> = emptySet(),
)

/** Why the depth clock is or isn't showing on the current wallpaper. */
enum class DepthStatus(val label: String) {
    NoScene("Depth works with the Paper Launcher live wallpaper"),
    Finding("Finding the subject…"),
    ModelDownloading("Downloading Google's depth model; depth appears when it's done"),
    ModelUnavailable("Google Play services can't provide the depth model right now"),
    NoSubject("No clear subject in this photo; the clock blends with the scene instead"),
    Ready("Depth on"),
}

/** The wallpaper on screen now, with everything the launcher draws from it. */
class Scene(
    val entry: WallEntry,
    val bitmap: Bitmap,
    val profile: SceneProfile,
    val blur: ImageBitmap?,
    val cutout: ImageBitmap?,
    /** Background behind the subject, filled in (drawn at SceneAnalyzer.plateRect). */
    val plate: ImageBitmap? = null,
) {
    val colors: WallpaperColors
        get() = WallpaperColors(
            android.graphics.Color.valueOf(profile.primary), android.graphics.Color.valueOf(profile.secondary),
            android.graphics.Color.valueOf(profile.tertiary), profile.colorHints,
        )
}

/**
 * The Atmos wallpaper engine's brain. The live wallpaper service only draws [scene]; everything else
 * (playlists, folder sync, rotation at screen-off, system-color policy, taste) lives here, in the same
 * process as the launcher, so depth and glass line up exactly.
 */
class WallpaperRepo(private val context: Context, private val scope: CoroutineScope) {
    private val file = File(context.filesDir, "wallpapers.json")
    private val wallsDir = File(context.filesDir, "walls").apply { mkdirs() }
    private val io = Dispatchers.IO.limitedParallelism(1)
    // ML Kit and Depth Anything can each need a large native working set.
    // Serialize model work, while allowing the fast first frame to render immediately.
    private val inference = kotlinx.coroutines.sync.Mutex()
    val analyzer = SceneAnalyzer(context, inference)
    val spatial = SpatialDepth(context, scope, inference)
    val taste = TasteModel(context)

    private val _config = MutableStateFlow(WallConfig())
    val config: StateFlow<WallConfig> = _config
    private val _entries = MutableStateFlow<Map<String, WallEntry>>(emptyMap())
    val entries: StateFlow<Map<String, WallEntry>> = _entries
    private val _scene = MutableStateFlow<Scene?>(null)
    val scene: StateFlow<Scene?> = _scene
    /** Colors currently reported to the system; changes here trigger a system theme update. */
    private val _depth = MutableStateFlow(DepthStatus.NoScene)
    val depthStatus: StateFlow<DepthStatus> = _depth
    private val _reported = MutableStateFlow<WallpaperColors?>(null)
    val reported: StateFlow<WallpaperColors?> = _reported

    private var currentId: String? = null
    private var history = ArrayDeque<String>()
    private var bag = ArrayList<String>()
    private var lastChange = 0L
    private var keepUntil = 0L
    private var lastScan = 0L
    private var lastReportAt = 0L
    private var loadJob: Job? = null
    private val thumbs = object : LruCache<String, ImageBitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.asAndroidBitmap().allocationByteCount
    }
    internal fun trimMemory() = thumbs.evictAll()

    val keptToday: Boolean get() = keepUntil > System.currentTimeMillis()
    val current: String? get() = currentId

    init {
        spatial.observe(scene)
        scope.launch(io) {
            load()
            currentId?.let { id -> _entries.value[id]?.let { loadScene(it) } }
        }
    }

    // ---- Queries -------------------------------------------------------------------------------

    /** Home-screen-only mode: the launcher draws the wallpaper itself; set from settings. */
    @Volatile var homeOnly = false

    /** Atmos wallpapers are showing on Home: as the system live wallpaper, or drawn by the launcher. */
    fun isActive(): Boolean = homeOnly || systemActive()

    /** The Atmos live wallpaper is the system wallpaper (Home and lock screen). */
    fun systemActive(): Boolean =
        WallpaperManager.getInstance(context).wallpaperInfo?.packageName == context.packageName

    fun liveWallpaperIntent(): Intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
        .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(context, AtmosWallpaperService::class.java))

    /** The playlist bound to the current situation or mood, if any (it wins over the chosen one). */
    @Volatile private var contextPlaylist: String? = null
    @Volatile private var pendingSwitch = false

    /** The playlist actually in use now. */
    val effectivePlaylist: String get() = contextPlaylist ?: _config.value.active

    /**
     * The situation (Work, Commute, Home…) or the mood changed. If a playlist is set for it, it takes over
     * at the next screen-off, so the wallpaper never jumps while you're looking.
     */
    fun onContext(situation: String?, mood: String) {
        val keys = setOfNotNull(situation, "mood:$mood")
        val bound = _config.value.playlists.firstOrNull { p -> p.whenContexts.any { it in keys } }?.id
        if (bound != contextPlaylist) { contextPlaylist = bound; pendingSwitch = true }
    }

    fun setPlaylistContexts(id: String, contexts: Set<String>) = update { c ->
        c.copy(playlists = c.playlists.map { if (it.id == id) it.copy(whenContexts = contexts) else it })
    }

    fun playlistEntries(cfg: WallConfig = _config.value): List<WallEntry> {
        val wanted = contextPlaylist ?: cfg.active
        val p = cfg.playlists.firstOrNull { it.id == wanted } ?: cfg.playlists.firstOrNull { it.id == cfg.active } ?: cfg.playlists.first()
        return entriesFor(p, cfg)
    }

    /** Lists a staged editor playlist without consulting or changing rotation state. */
    fun editorPlaylistEntries(id: String, cfg: WallConfig): List<WallEntry> =
        cfg.playlists.firstOrNull { it.id == id }?.let { entriesFor(it, cfg) }.orEmpty()

    private fun entriesFor(p: Playlist, cfg: WallConfig): List<WallEntry> {
        val all = _entries.value.values
        val inList = all.filter { e -> e.source in p.folders || e.id in p.images || (p.folders.isEmpty() && p.images.isEmpty()) }
            .filter { it.id !in cfg.banned }
        val q = p.query.trim()
        return if (q.isEmpty()) inList.sortedBy { it.uri } else inList.filter { e -> analyzer.cached(e.id)?.let { SmartQuery.matches(it, q) } ?: true }.sortedBy { it.uri }
    }

    /**
     * Opened only by the Home wallpaper editor's Browse panel. Reads metadata for the current
     * playlist; no image decoding, model loads or indexing on launcher startup.
     */
    internal suspend fun browsePhotos(list: List<WallEntry>, favorites: Set<String>): List<WallBrowsePhoto> =
        withContext(Dispatchers.IO) {
            list.map { entry ->
                currentCoroutineContext().ensureActive()
                val name = entry.displayName.ifEmpty {
                    if (entry.source == "picked") "" else Uri.parse(entry.uri).lastPathSegment
                        ?.substringAfterLast('/')?.substringAfterLast(':').orEmpty()
                }
                val look = readLook(entry)
                val tags = analyzer.browseTags(entry)
                WallBrowsePhoto(entry.id, name.substringBeforeLast('.', name), entry.id in favorites, look, tags)
            }
        }

    /** Explicit, cancellable small batches. Bounded decode size even for extreme panoramas. */
    internal suspend fun indexBrowseBatch(
        list: List<WallEntry>, exclude: Set<String>, first: String?,
    ): Set<String> = withContext(Dispatchers.IO) {
        val prioritized = first?.let { id -> list.firstOrNull { it.id == id } }
        val pending = (sequenceOf(prioritized).filterNotNull() + list.asSequence().filter { it.id != first })
            .filter { it.id !in exclude && readLook(it) == null }.take(32).toList()
        for (entry in pending) {
            currentCoroutineContext().ensureActive()
            val look = runCatching { extractLook(entry) }.getOrNull() ?: continue
            currentCoroutineContext().ensureActive()
            if (_entries.value[entry.id] == entry) writeLook(entry, look)
        }
        pending.mapTo(mutableSetOf()) { it.id }
    }

    private fun lookFile(entry: WallEntry): File? =
        entry.id.takeIf { it.matches(WALL_ID) }?.let { File(context.cacheDir, "wall-looks-v1/$it") }

    private fun readLook(entry: WallEntry): WallLook? = runCatching {
        val path = lookFile(entry) ?: return null
        if (!path.isFile || path.length() > 160) return null
        path.bufferedReader().use { reader ->
            if (reader.readLine()?.toLongOrNull() != entry.modified) null
            else reader.readLine()?.let(WallLook::decode)
        }
    }.getOrNull()

    private fun writeLook(entry: WallEntry, look: WallLook) {
        val path = lookFile(entry) ?: return
        runCatching {
            path.parentFile?.mkdirs()
            val file = AtomicFile(path)
            val output = file.startWrite()
            try {
                output.write("${entry.modified}\n${look.encode()}".toByteArray())
                file.finishWrite(output)
            } catch (e: Exception) {
                file.failWrite(output)
            }
        }
    }

    private fun extractLook(entry: WallEntry): WallLook {
        val uri = Uri.parse(entry.uri)
        val source = if (uri.scheme == "file") ImageDecoder.createSource(File(requireNotNull(uri.path)))
            else ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
            val scale = (128f / max(info.size.width, info.size.height)).coerceAtMost(1f)
            decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1),
                (info.size.height * scale).toInt().coerceAtLeast(1))
        }
        try {
            val sample = Bitmap.createScaledBitmap(bitmap, WallLook.SIDE, WallLook.SIDE, true)
            try {
                val pixels = IntArray(WallLook.SIDE * WallLook.SIDE)
                sample.getPixels(pixels, 0, WallLook.SIDE, 0, 0, WallLook.SIDE, WallLook.SIDE)
                return WallLook.fromPixels(pixels)
            } finally { if (sample !== bitmap) sample.recycle() }
        } finally { bitmap.recycle() }
    }

    suspend fun thumbnail(id: String): ImageBitmap? {
        thumbs.get(id)?.let { return it }
        val e = _entries.value[id] ?: return null
        return withContext(Dispatchers.IO) {
            runCatching { decodeCover(e, 180, 400)?.asImageBitmap() }.getOrNull()?.also { thumbs.put(id, it) }
        }
    }

    /** A half-resolution image for the full-screen preview while gliding through the filmstrip. */
    suspend fun preview(id: String): ImageBitmap? {
        val e = _entries.value[id] ?: return null
        val (w, h) = screen()
        return withContext(Dispatchers.IO) { runCatching { decodeCover(e, w / 2, h / 2)?.asImageBitmap() }.getOrNull() }
    }

    // ---- Changes -------------------------------------------------------------------------------

    fun next(manual: Boolean = true) = scope.launch(io) { advance(manual) }

    fun previous() = scope.launch(io) {
        if (history.size < 2) return@launch
        history.removeLast()
        val id = history.last()
        _entries.value[id]?.let { setCurrent(it, recordHistory = false) }
    }

    fun select(id: String) = scope.launch(io) { _entries.value[id]?.let { outgoingSignal(manual = true); setCurrent(it) } }

    /** Confirm the exact previewed candidate, without advancing a playlist or picking an intermediate photo. */
    suspend fun applyEditorSelection(playlistId: String, photoId: String): Boolean = withContext(io) {
        val cfg = _config.value
        val photo = editorPlaylistEntries(playlistId, cfg).firstOrNull { it.id == photoId }
            ?: return@withContext false
        val changingPlaylist = cfg.active != playlistId
        val changingPhoto = currentId != photoId
        if (!changingPlaylist && !changingPhoto) return@withContext true
        if (changingPhoto) outgoingSignal(manual = true)
        if (changingPlaylist) {
            _config.value = cfg.copy(active = playlistId)
            bag.clear()
        }
        if (changingPhoto) setCurrent(photo) else save()
        true
    }

    fun toggleFavorite() = scope.launch(io) {
        val id = currentId ?: return@launch
        val fav = id in _config.value.favorites
        update { it.copy(favorites = if (fav) it.favorites - id else it.favorites + id) }
        if (!fav) learn(id, liked = true, strength = 1.5f)
    }

    fun keepForToday() = scope.launch(io) {
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 4); set(Calendar.MINUTE, 0) }
        keepUntil = if (keptToday) 0L else cal.timeInMillis
        if (keepUntil > 0) currentId?.let { learn(it, liked = true) }
        save()
    }

    fun ban() = scope.launch(io) {
        val id = currentId ?: return@launch
        learn(id, liked = false, strength = 1.5f)
        update { it.copy(banned = it.banned + id, favorites = it.favorites - id) }
        advance(manual = false)
    }

    fun unban(id: String) = scope.launch(io) { update { it.copy(banned = it.banned - id) } }

    fun setRotation(r: Rotation) = scope.launch(io) { update { it.copy(rotation = r) } }
    fun setColorPolicy(p: ColorPolicy) = scope.launch(io) { update { it.copy(colorPolicy = p) } }
    fun setOrder(o: Order) = scope.launch(io) { update { it.copy(order = o) }; bag.clear() }
    fun setLearnRotationTaste(v: Boolean) = scope.launch(io) { update { it.copy(learnRotationTaste = v) } }
    fun setVaryShuffleLooks(v: Boolean) = scope.launch(io) { update { it.copy(varyShuffleLooks = v) } }
    fun setNightDarker(v: Boolean) = scope.launch(io) { update { it.copy(nightDarker = v) } }
    fun setActivePlaylist(id: String) = scope.launch(io) {
        val cfg = _config.value
        if (id == cfg.active || cfg.playlists.none { it.id == id }) return@launch
        update { it.copy(active = id) }
        bag.clear()
        advance(manual = false)
    }

    fun upsertPlaylist(p: Playlist) = scope.launch(io) {
        update { c -> c.copy(playlists = c.playlists.filter { it.id != p.id } + p) }
    }

    fun deletePlaylist(id: String) = scope.launch(io) {
        if (id == "main") return@launch
        update { c -> c.copy(playlists = c.playlists.filter { it.id != id }, active = if (c.active == id) "main" else c.active) }
    }

    /** Adds a folder (a persisted document-tree permission) to the active playlist and scans it. */
    fun addFolder(tree: Uri) = scope.launch(io) {
        runCatching { context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val f = tree.toString()
        update { c -> c.copy(playlists = c.playlists.map { if (it.id == c.active && f !in it.folders) it.copy(folders = it.folders + f) else it }) }
        scanFolder(f)
        save()
        if (currentId == null) advance(manual = false)
    }

    fun removeFolder(folder: String) = scope.launch(io) {
        update { c -> c.copy(playlists = c.playlists.map { it.copy(folders = it.folders - folder) }) }
        val removed = _entries.value.values.filter { it.source == folder }
        _entries.value = _entries.value.filterValues { it.source != folder }
        removed.forEach { lookFile(it)?.delete() }
        runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(folder), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        save()
    }

    /** Copies picked photos into Atmos storage (screen-sized), so they never depend on the picker's permission. */
    fun addImages(uris: List<Uri>) = scope.launch(io) {
        val (w, h) = screen()
        val added = uris.mapNotNull { u ->
            runCatching {
                val src = ImageDecoder.createSource(context.contentResolver, u)
                val bmp = ImageDecoder.decodeBitmap(src) { d, info, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val s = max(w.toFloat() / info.size.width, h.toFloat() / info.size.height).coerceAtMost(1f)
                    d.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
                }
                val id = hash(u.toString() + System.nanoTime())
                val out = File(wallsDir, "$id.jpg")
                try { out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) } }
                finally { bmp.recycle() }
                WallEntry(id, Uri.fromFile(out).toString(), "picked", out.lastModified(), pickedName(u))
            }.onFailure { Log.w(TAG, "could not add $u", it) }.getOrNull()
        }
        _entries.value = _entries.value + added.associateBy { it.id }
        update { c -> c.copy(playlists = c.playlists.map { if (it.id == c.active) it.copy(images = it.images + added.map { a -> a.id }) else it }) }
        if (currentId == null) added.firstOrNull()?.let { setCurrent(it) }
        save()
    }

    private fun pickedName(uri: Uri): String {
        if (uri.scheme == "file") return uri.lastPathSegment?.take(120).orEmpty()
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0)?.take(120) else null
            }
        }.getOrNull().orEmpty()
    }

    fun removeImage(id: String) = scope.launch(io) {
        val e = _entries.value[id] ?: return@launch
        if (e.source == "picked") Uri.parse(e.uri).path?.let { File(it).delete() }
        lookFile(e)?.delete()
        _entries.value = _entries.value - id
        update { c -> c.copy(playlists = c.playlists.map { it.copy(images = it.images - id) }, favorites = c.favorites - id) }
        if (currentId == id) advance(manual = false)
    }

    // ---- Battery-friendly triggers -------------------------------------------------------------

    /**
     * Called by the wallpaper engine when the screen turns off. If the interval has passed, the next
     * wallpaper is swapped in now, so the system theme (which Android applies at screen-off for live
     * wallpapers) and the launcher are both ready before the screen comes back on.
     */
    fun onScreenOff() = scope.launch(io) {
        val c = _config.value
        val now = System.currentTimeMillis()
        val switchNow = pendingSwitch && !keptToday
        if (switchNow) { pendingSwitch = false; bag.clear() }
        if (switchNow || (c.rotation != Rotation.Off && !keptToday && now - lastChange >= c.rotation.minutes * 60_000L)) {
            outgoingSignal(manual = false)
            advance(manual = false, signal = false)
        }
        maybeReportColors(force = false)
    }

    /** Called when Home comes to the front: a cheap folder re-scan at most once a day. */
    fun onHomeVisible() = scope.launch(io) {
        if (System.currentTimeMillis() - lastScan > 24 * 3_600_000L) scanAll()
        if (_scene.value == null) currentId?.let { id -> _entries.value[id]?.let { loadScene(it) } }
    }

    /** Background job (charging and idle only): re-scan folders and pre-analyse upcoming wallpapers. */
    suspend fun maintenance(maxDeep: Int = 12) = withContext(io) {
        scanAll()
        val (w, h) = screen()
        val upcoming = (bag.take(3) + playlistEntries().map { it.id }).distinct()
        var done = 0
        for (id in upcoming) {
            if (done >= maxDeep) break
            if (analyzer.cached(id)?.segmented == true) continue
            val e = _entries.value[id] ?: continue
            val bmp = runCatching { decodeCover(e, w, h) }.getOrNull() ?: continue
            try { analyzer.analyze(id, bmp, deep = true) } finally { bmp.recycle() }
            done++
        }
        prefetchDepth(4)
        if (_scene.value?.profile?.segmented == false) currentId?.let { id -> _entries.value[id]?.let { loadScene(it) } }
    }

    // ---- Internals -----------------------------------------------------------------------------

    private fun advance(manual: Boolean, signal: Boolean = true) {
        if (signal) outgoingSignal(manual)
        val cfg = _config.value
        val pool = playlistEntries(cfg)
        if (pool.isEmpty()) return
        val next = when (cfg.order) {
            Order.Sequential -> {
                val i = pool.indexOfFirst { it.id == currentId }
                pool[(i + 1).mod(pool.size)]
            }
            Order.Shuffle -> {
                val ids = pool.map { it.id }.toSet()
                bag.retainAll(ids)
                if (bag.isEmpty()) bag.addAll(ids.shuffled().filter { it != currentId }.ifEmpty { ids.toList() })
                // Taste and time of day weigh the next pick among the first few in the bag.
                val night = isNight()
                val ranked = bag.take(4).map { id ->
                    val p = analyzer.cached(id)
                    var s = 0.5f + Random.nextFloat() * 0.6f
                    if (p != null) {
                        if (cfg.learnRotationTaste && taste.updates >= 5) s += taste.score(p.features()) * 0.8f
                        if (cfg.nightDarker && night) s += (0.5f - p.meanBrightness) * 0.8f
                        s += (p.aesthetic - 0.5f) * 0.3f
                    }
                    if (id in cfg.favorites) s += 0.3f
                    id to s
                }.sortedByDescending { it.second }.map { it.first }
                val pick = if (cfg.varyShuffleLooks) {
                    val currentLook = currentId?.let { _entries.value[it] }?.let(::readLook)
                    if (currentLook == null) ranked.first() else WallpaperBrowse.differentPick(ranked.first(), currentLook,
                        ranked.mapNotNull { id -> _entries.value[id]?.let(::readLook)?.let { id to it } })
                } else ranked.first()
                bag.remove(pick)
                _entries.value.getValue(pick)
            }
        }
        setCurrent(next)
    }

    private var shownAt = 0L

    /** Taste signal for the wallpaper leaving the screen: a quick manual skip is a dislike, a full stay a like. */
    private fun outgoingSignal(manual: Boolean) {
        val id = currentId ?: return
        val stayed = System.currentTimeMillis() - shownAt
        when {
            manual && stayed < 45_000 -> learn(id, liked = false, strength = 0.6f)
            !manual -> learn(id, liked = true, strength = 0.3f)
        }
    }

    private fun learn(id: String, liked: Boolean, strength: Float = 1f) {
        if (!_config.value.learnRotationTaste) return
        analyzer.cached(id)?.let { taste.learn(it.features(), liked, strength) }
    }

    private fun setCurrent(e: WallEntry, recordHistory: Boolean = true) {
        currentId = e.id
        if (recordHistory) { history.addLast(e.id); while (history.size > 30) history.removeFirst() }
        lastChange = System.currentTimeMillis()
        shownAt = lastChange
        save()
        loadScene(e)
    }

    private fun loadScene(e: WallEntry) {
        loadJob?.cancel()
        loadJob = scope.launch(Dispatchers.Default) {
            val (w, h) = screen()
            val bmp = runCatching { decodeCover(e, w, h) }.onFailure { Log.w(TAG, "decode failed", it) }.getOrNull() ?: return@launch
            val fast = analyzer.analyze(e.id, bmp, deep = false)
            val blur = loadBlur(e.id)
            _scene.value = Scene(e, bmp, fast, blur, null)
            maybeReportColors(force = false)
            // The ML pass (subject mask, labels) follows; the depth layer appears when it lands.
            if (!fast.segmented) {
                _depth.value = DepthStatus.Finding
                if (!DepthModel.ensure(context)) {
                    // Resume this job with the already decoded photo. A wallpaper change
                    // cancels the wait along with the rest of this load.
                    _depth.value = DepthStatus.ModelDownloading
                    val state = DepthModel.state.first { it == DepthModel.State.Ready || it == DepthModel.State.Unavailable }
                    if (state != DepthModel.State.Ready) {
                        _depth.value = DepthStatus.ModelUnavailable
                        return@launch
                    }
                    _depth.value = DepthStatus.Finding
                }
            }
            val deep = if (fast.segmented) fast else analyzer.analyze(e.id, bmp, deep = true)
            if (currentId == e.id) {
                _depth.value = when {
                    !deep.segmented -> DepthStatus.ModelUnavailable
                    deep.subjectBox == null -> DepthStatus.NoSubject
                    else -> DepthStatus.Ready
                }
                if (deep.segmented) {
                    val cut = analyzer.cutoutFile(e.id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }
                    val plate = analyzer.plateFile(e.id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }
                    _scene.value = Scene(e, bmp, deep, blur, cut, plate)
                    DepthReveal.trigger()
                }
            }
            // While charging, read depth for the next few photos now, so they arrive with their layers.
            if (charging()) { kotlinx.coroutines.delay(8_000); prefetchDepth(3) }
        }
    }

    private fun charging(): Boolean = runCatching {
        context.getSystemService(android.os.BatteryManager::class.java).isCharging
    }.getOrDefault(false)

    /** Depth for the photos most likely to come next (they are read once and cached). */
    private suspend fun prefetchDepth(count: Int) {
        if (!spatial.enabled.value) return
        val (w, h) = screen()
        val ids = runCatching { bag.take(count).toList() }.getOrDefault(emptyList())
        for (id in ids) {
            val e = _entries.value[id] ?: continue
            if (!spatial.needsPrefetch(e, w, h)) continue
            val bmp = runCatching { decodeCover(e, w, h) }.getOrNull() ?: continue
            try { spatial.prefetch(e, bmp) } finally { bmp.recycle() }
        }
    }

    private fun loadBlur(id: String) = analyzer.blurFile(id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }

    private fun maybeReportColors(force: Boolean) {
        val scene = _scene.value ?: return
        val now = System.currentTimeMillis()
        val prev = _reported.value
        val next = scene.colors
        val push = force || prev == null || when (_config.value.colorPolicy) {
            ColorPolicy.EveryChange -> true
            ColorPolicy.Noticeable -> colorDistance(prev.primaryColor.toArgb(), next.primaryColor.toArgb()) > 0.06
            ColorPolicy.Hourly -> now - lastReportAt > 3_600_000L
            ColorPolicy.Daily -> now - lastReportAt > 86_400_000L
            ColorPolicy.Off -> false
        }
        if (push) { _reported.value = next; lastReportAt = now }
    }

    private fun colorDistance(a: Int, b: Int): Double {
        val x = OkLch.fromArgb(a); val y = OkLch.fromArgb(b)
        val ax = x.c * Math.cos(Math.toRadians(x.h)); val ay = x.c * Math.sin(Math.toRadians(x.h))
        val bx = y.c * Math.cos(Math.toRadians(y.h)); val by = y.c * Math.sin(Math.toRadians(y.h))
        return sqrt((x.l - y.l) * (x.l - y.l) + (ax - bx) * (ax - bx) + (ay - by) * (ay - by))
    }

    private fun isNight(): Boolean {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val dark = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        return h >= 20 || h < 6 || dark
    }

    private fun scanAll() {
        _config.value.playlists.flatMap { it.folders }.distinct().forEach { scanFolder(it) }
        lastScan = System.currentTimeMillis()
        save()
    }

    /** Lists images in a folder tree (two levels deep). One query per folder: cheap, and never kept running. */
    private fun scanFolder(folder: String) {
        val tree = Uri.parse(folder)
        val found = ArrayList<WallEntry>()
        fun walk(docId: String, depth: Int) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            runCatching {
                context.contentResolver.query(
                    children,
                    arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null, null, null,
                )?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getString(0); val mime = c.getString(1) ?: ""; val mod = c.getLong(2)
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) { if (depth < 2) walk(id, depth + 1) }
                        else if (mime.startsWith("image/")) {
                            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString()
                            val nameColumn = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                            val name = if (nameColumn < 0) "" else c.getString(nameColumn)?.take(120).orEmpty()
                            found += WallEntry(hash(uri), uri, folder, mod, name)
                        }
                    }
                }
            }.onFailure { Log.w(TAG, "scan failed for $folder", it) }
        }
        runCatching { walk(DocumentsContract.getTreeDocumentId(tree), 0) }
        if (found.isEmpty()) return
        val updated = found.associateBy { it.id }
        val removed = _entries.value.values.filter { it.source == folder && it.id !in updated }
        _entries.value = _entries.value.filterValues { it.source != folder } + updated
        removed.forEach { lookFile(it)?.delete() }
    }

    /** Decodes [e] to cover exactly [w] x [h] (center crop), like the wallpaper is shown. */
    fun decodeCover(e: WallEntry, w: Int, h: Int): Bitmap? {
        val uri = Uri.parse(e.uri)
        val src = if (uri.scheme == "file") ImageDecoder.createSource(File(uri.path!!)) else ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(src) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val s = max(w.toFloat() / info.size.width, h.toFloat() / info.size.height)
            val tw = (info.size.width * s).toInt().coerceAtLeast(w)
            val th = (info.size.height * s).toInt().coerceAtLeast(h)
            val x = (tw - w) / 2
            val y = (th - h) / 2
            d.setTargetSize(tw, th)
            d.setCrop(android.graphics.Rect(x, y, x + w, y + h))
        }
    }

    fun screen(): Pair<Int, Int> {
        val b = context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        return b.width() to b.height()
    }

    private fun update(t: (WallConfig) -> WallConfig) { _config.value = t(_config.value); save() }

    @androidx.annotation.VisibleForTesting
    fun setSceneForPreview(scene: Scene) {
        _scene.value = scene
        _depth.value = if (scene.profile.subjectBox != null) DepthStatus.Ready else DepthStatus.NoSubject
    }

    // ---- Persistence ---------------------------------------------------------------------------

    @Synchronized
    private fun save() {
        val c = _config.value
        val o = JSONObject().apply {
            put("v", 1)
            put("active", c.active); put("rotation", c.rotation.name); put("colorPolicy", c.colorPolicy.name)
            put("order", c.order.name); put("nightDarker", c.nightDarker); put("learnRotationTaste", c.learnRotationTaste); put("varyShuffleLooks", c.varyShuffleLooks)
            put("favorites", JSONArray(c.favorites.toList())); put("banned", JSONArray(c.banned.toList()))
            put("playlists", JSONArray(c.playlists.map { p ->
                JSONObject().put("id", p.id).put("name", p.name).put("query", p.query).put("when", JSONArray(p.whenContexts.toList()))
                    .put("folders", JSONArray(p.folders)).put("images", JSONArray(p.images))
            }))
            put("entries", JSONArray(_entries.value.values.map { JSONObject().put("id", it.id).put("uri", it.uri).put("src", it.source).put("mod", it.modified).put("name", it.displayName) }))
            put("current", currentId); put("history", JSONArray(history.toList())); put("bag", JSONArray(bag))
            put("lastChange", lastChange); put("keepUntil", keepUntil); put("lastScan", lastScan)
        }
        runCatching { val tmp = File(file.path + ".tmp"); tmp.writeText(o.toString()); tmp.renameTo(file) }
    }

    private fun load() {
        if (!file.exists()) return
        runCatching {
            val o = JSONObject(file.readText())
            fun strs(a: JSONArray?) = a?.let { (0 until it.length()).map { i -> it.getString(i) } }.orEmpty()
            val playlists = o.optJSONArray("playlists")?.let { a ->
                (0 until a.length()).map { i -> a.getJSONObject(i).let { p -> Playlist(p.getString("id"), p.getString("name"), strs(p.optJSONArray("folders")), strs(p.optJSONArray("images")), p.optString("query"), strs(p.optJSONArray("when")).toSet()) } }
            }.orEmpty().ifEmpty { listOf(Playlist("main", "All wallpapers")) }
            _config.value = WallConfig(
                playlists = playlists, active = o.optString("active", "main"),
                rotation = runCatching { Rotation.valueOf(o.getString("rotation")) }.getOrDefault(Rotation.H1),
                colorPolicy = runCatching { ColorPolicy.valueOf(o.getString("colorPolicy")) }.getOrDefault(ColorPolicy.Noticeable),
                order = runCatching { Order.valueOf(o.getString("order")) }.getOrDefault(Order.Shuffle),
                nightDarker = o.optBoolean("nightDarker", true),
                learnRotationTaste = o.optBoolean("learnRotationTaste", false),
                varyShuffleLooks = o.optBoolean("varyShuffleLooks", false),
                favorites = strs(o.optJSONArray("favorites")).toSet(), banned = strs(o.optJSONArray("banned")).toSet(),
            )
            val ea = o.optJSONArray("entries")
            _entries.value = ea?.let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { WallEntry(it.getString("id"), it.getString("uri"), it.getString("src"), it.optLong("mod"), it.optString("name")) } } }
                .orEmpty().associateBy { it.id }
            currentId = o.optString("current").ifEmpty { null }
            history = ArrayDeque(strs(o.optJSONArray("history")))
            bag = ArrayList(strs(o.optJSONArray("bag")))
            lastChange = o.optLong("lastChange"); keepUntil = o.optLong("keepUntil"); lastScan = o.optLong("lastScan")
            shownAt = lastChange
        }.onFailure { Log.w(TAG, "load failed", it) }
    }

    fun exportJson(): JSONObject = JSONObject(file.takeIf { it.exists() }?.readText() ?: "{}").put("taste", taste.export())

    companion object {
        private const val TAG = "AtmosWall"
        private val WALL_ID = Regex("[0-9a-f]{16}")
        fun hash(s: String): String = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
    }
}

/**
 * Smart playlists by description, matched against on-device scene tags and measurements.
 * Words: dark, bright, calm, busy, colorful, muted, "no people"/"without people", plus any scene tag (sky, plant, water...).
 */
object SmartQuery {
    fun matches(p: SceneProfile, query: String): Boolean {
        val q = query.lowercase()
        val tags = p.labels.map { it.first.lowercase() }
        val chroma = OkLch.fromArgb(p.primary).c
        var ok = true
        if ("dark" in q) ok = ok && p.meanBrightness < 0.3f
        if ("bright" in q || "light" in q) ok = ok && p.meanBrightness > 0.4f
        if ("calm" in q || "minimal" in q) ok = ok && p.meanBusyness < 0.25f
        if ("busy" in q || "detailed" in q) ok = ok && p.meanBusyness > 0.3f
        if ("colorful" in q || "vivid" in q) ok = ok && chroma > 0.08
        if ("muted" in q) ok = ok && chroma < 0.06
        val noPeople = "no people" in q || "without people" in q
        if (noPeople) ok = ok && tags.none { it in setOf("person", "people", "selfie", "smile", "crowd") }
        val reserved = setOf("dark", "bright", "light", "calm", "minimal", "busy", "detailed", "colorful", "vivid", "muted", "no", "people", "without", "at", "night", "and", "with")
        val words = q.split(' ', ',').map { it.trim() }.filter { it.length > 2 && it !in reserved }
        if (words.isNotEmpty()) ok = ok && words.all { w -> tags.any { it.contains(w) } }
        return ok
    }
}
