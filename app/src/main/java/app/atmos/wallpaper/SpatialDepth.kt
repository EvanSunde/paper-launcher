package app.atmos.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.PowerManager
import android.util.AtomicFile
import android.util.Log
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlin.math.abs
import kotlin.math.roundToInt

/** Grayscale proximity (0 = far, 255 = near). Source coordinates stay in wallpaper crop space. */
class SpatialMap(val width: Int, val height: Int, internal val proximity: ByteArray) {
    init { require(width > 1 && height > 1 && proximity.size == width * height) }

    fun near(x: Float, y: Float): Float {
        val fx = x.coerceIn(0f, 1f) * (width - 1)
        val fy = y.coerceIn(0f, 1f) * (height - 1)
        val ix = fx.toInt()
        val iy = fy.toInt()
        val rx = (ix + 1).coerceAtMost(width - 1)
        val by = (iy + 1).coerceAtMost(height - 1)
        val a = (proximity[iy * width + ix].toInt() and 255) / 255f
        val b = (proximity[iy * width + rx].toInt() and 255) / 255f
        val c = (proximity[by * width + ix].toInt() and 255) / 255f
        val d = (proximity[by * width + rx].toInt() and 255) / 255f
        val t = fx - ix
        val u = fy - iy
        return (a + (b - a) * t) * (1f - u) + (c + (d - c) * t) * u
    }
}

/**
 * Depth models Paper can run, each downloaded on demand (no model ships in the APK). Both are Apache-2.0.
 * V2 Small is compact and quick. V3 Small reads geometry more faithfully (continuous distance, cleaner
 * edges, real ground and sky gradients) at about twice the download and a few more seconds per new photo.
 */
enum class SpatialModel(
    val label: String, val blurb: String,
    internal val file: String, internal val url: String, internal val hash: String, internal val size: Long,
    internal val inputW: Int, internal val inputH: Int,
    /** True when the model outputs distance (far = larger), not nearness. */
    internal val outputsDistance: Boolean, internal val threads: Int,
) {
    V2Small("Depth Anything V2 Small", "28 MB · fast · good everyday depth",
        "depth-anything-v2-small-int8.tflite",
        "https://huggingface.co/litert-community/depth-anything-v2-small/resolve/3bcf9458f0491af76e60346ab3cd2d2cd4bbc566/tflite/depth_anything_v2_small_wi8_afp32.tflite",
        "f74509422e4a9270a354b249a9193abdd4903354be63701262238a7f4b869611", 27_733_680L, 686, 518, false, 2),
    V3Small("Depth Anything 3 Small", "55 MB · a few seconds per new photo · sharper, more faithful geometry",
        "depth-anything-3-small-fp16.tflite",
        "https://huggingface.co/litert-community/Depth-Anything-3-Small/resolve/5cd25d936e3fde2edef68f53b4123401454ac9c8/da3_small_gpu_fp16.tflite",
        "e170369a72ba1bba7486a4d2de555639fccd0595a9bb5b5349f7733ed4aebd1f", 55_035_456L, 504, 896, true, 4),
}

enum class SpatialStrength(val label: String, val fraction: Float) {
    Still("Still", 0f), Gentle("Gentle", 0.58f), Balanced("Balanced", 1f), Strong("Strong", 1.28f),
}
enum class SpatialClockMask(val label: String) {
    Subject("ML Kit subject (recommended)"), DepthOnly("Depth Anything only (experimental)"),
}
data class SpatialPreferences(
    val strength: SpatialStrength = SpatialStrength.Balanced,
    val drawerFocus: Boolean = true,
    val adaptiveClock: Boolean = true,
    val protectClockSubject: Boolean = true,
    val spatialClockOverlap: Boolean = true,
    val spatialClockPerspective: Boolean = true,
    val clockMask: SpatialClockMask = SpatialClockMask.Subject,
    val camera: SpatialCamera = SpatialCamera.Layered,
    val drawerFocusPlane: FocusPlane = FocusPlane.Foreground,
    val drawerFocusStrength: Float = 0.74f,
    /** 0..1: light that moves over the photo's surfaces (its own sun, the time of day, the tilt). 0 = off. */
    val depthLight: Float = 0.5f,
    /** Start that light from the direction the photo was actually lit from (when it can be read). */
    val photoLight: Boolean = true,
    /** Move the parallax camera along the photo's own ground plane and horizon. */
    val photoCamera: Boolean = true,
    /** 0..1: haze in the distance, in the colour of the photo's own far air. */
    val atmosphere: Float = 0.25f,
    /** The character of the depth light. */
    val lightStyle: SpatialLightStyle = SpatialLightStyle.Natural,
    /** The character of the air in the distance. */
    val airStyle: SpatialAirStyle = SpatialAirStyle.Haze,
    /** A finger on the screen becomes a light that the photo's surfaces turn toward. */
    val touchLight: Boolean = true,
)

enum class SpatialLightStyle(val label: String, val blurb: String) {
    Natural("Natural", "The photo's own sun, following the time of day"),
    Golden("Golden hour", "Low, warm light raking across the scene"),
    Moon("Moonlight", "Cool, soft light from above with deeper shade"),
    Rim("Rim light", "Edges of near things glow, like light from behind"),
}

enum class SpatialAirStyle(val label: String, val blurb: String) {
    Haze("Haze", "The colour of the photo's own far air"),
    Mist("Mist", "Pale mist lying low along the horizon"),
    Dusk("Dusk", "Warm at the horizon, fading to violet above"),
}
class SpatialScene(
    val bitmap: Bitmap, val map: SpatialMap, val farBlur: Bitmap?,
    val clockMask: SpatialClockMask = SpatialClockMask.Subject,
    val foreground: SpatialForeground? = null,
    val model: SpatialModel = SpatialModel.V2Small,
    /** The camera and light read from this photo's depth (single view). */
    val geometry: SceneGeometry? = null,
)

/** Downloads only the signed-by-hash model asset. Photos and all inference stay on this device. */
class SpatialDepth(
    private val context: Context,
    private val scope: CoroutineScope,
    private val inference: Mutex = Mutex(),
) {
    enum class Status(val label: String) {
        Off("Off"), Missing("Model not downloaded"), Downloading("Downloading model…"),
        Waiting("Choose a photo in Paper’s wallpaper tools"), Processing("Reading this photo on this device…"),
        Battery("Depth analysis paused in Battery Saver"), Ready("Spatial depth ready"),
        NoDepth("No reliable depth in this photo; using the standard layers"),
        DownloadFailed("Couldn’t verify the model download. Try again."),
        Unavailable("Depth couldn’t run on this device; using the standard layers"),
    }

    private val settings = context.getSharedPreferences("spatial", Context.MODE_PRIVATE)
    private val _model = MutableStateFlow(SpatialModel.entries.firstOrNull { it.name == settings.getString("model", null) } ?: SpatialModel.V2Small)
    /** The depth model in use. Switching re-reads the current photo; each model keeps its own cache. */
    val depthModel = _model.asStateFlow()
    private fun fileOf(m: SpatialModel) = File(context.noBackupFilesDir, "spatial/" + m.file)
    private val model: File get() = fileOf(_model.value)
    // Depth maps live with the app's files (not the cache the system may clear), bounded by size.
    private val cache = File(context.filesDir, "spatial-maps").also { dir ->
        File(context.cacheDir, "spatial-v1").takeIf { it.isDirectory }?.let { old -> runCatching { old.deleteRecursively() } }
        dir.mkdirs()
    }
    private val _enabled = MutableStateFlow(settings.getBoolean("enabled", false) && model.isFile)
    val enabled = _enabled.asStateFlow()
    private val _preferences = MutableStateFlow(SpatialPreferences(
        SpatialStrength.entries.firstOrNull { it.name == settings.getString("strength", null) } ?: SpatialStrength.Balanced,
        drawerFocus = settings.getBoolean("drawerFocus", true),
        adaptiveClock = settings.getBoolean("adaptiveClock", true),
        protectClockSubject = settings.getBoolean("protectClockSubject", true),
        spatialClockOverlap = settings.getBoolean("spatialClockOverlap", true),
        spatialClockPerspective = settings.getBoolean("spatialClockPerspective", true),
        clockMask = SpatialClockMask.entries.firstOrNull { it.name == settings.getString("clockMask", null) } ?: SpatialClockMask.Subject,
        camera = SpatialCamera.entries.firstOrNull { it.name == settings.getString("camera", null) } ?: SpatialCamera.Layered,
        drawerFocusPlane = FocusPlane.entries.firstOrNull { it.name == settings.getString("drawerFocusPlane", null) } ?: FocusPlane.Foreground,
        drawerFocusStrength = settings.getFloat("drawerFocusStrength", 0.74f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.74f,
        depthLight = settings.getFloat("depthLight", 0.5f).coerceIn(0f, 1f),
        photoLight = settings.getBoolean("photoLight", true),
        photoCamera = settings.getBoolean("photoCamera", true),
        atmosphere = settings.getFloat("atmosphere", 0.25f).coerceIn(0f, 1f),
        lightStyle = SpatialLightStyle.entries.firstOrNull { it.name == settings.getString("lightStyle", null) } ?: SpatialLightStyle.Natural,
        airStyle = SpatialAirStyle.entries.firstOrNull { it.name == settings.getString("airStyle", null) } ?: SpatialAirStyle.Haze,
        touchLight = settings.getBoolean("touchLight", true),
    ))
    val preferences = _preferences.asStateFlow()

    fun tune(change: (SpatialPreferences) -> SpatialPreferences) {
        val next = change(_preferences.value)
        settings.edit().putString("strength", next.strength.name).putBoolean("drawerFocus", next.drawerFocus)
            .putBoolean("adaptiveClock", next.adaptiveClock)
            .putBoolean("protectClockSubject", next.protectClockSubject).putBoolean("spatialClockOverlap", next.spatialClockOverlap)
            .putBoolean("spatialClockPerspective", next.spatialClockPerspective).putString("clockMask", next.clockMask.name)
            .putString("camera", next.camera.name).putString("drawerFocusPlane", next.drawerFocusPlane.name)
            .putFloat("drawerFocusStrength", next.drawerFocusStrength.coerceIn(0f, 1f))
            .putFloat("depthLight", next.depthLight.coerceIn(0f, 1f)).putBoolean("photoLight", next.photoLight)
            .putBoolean("photoCamera", next.photoCamera).putFloat("atmosphere", next.atmosphere.coerceIn(0f, 1f))
            .putString("lightStyle", next.lightStyle.name).putString("airStyle", next.airStyle.name)
            .putBoolean("touchLight", next.touchLight).apply()
        _preferences.value = next
    }

    private val _installed = MutableStateFlow(model.length() == _model.value.size)
    /** Which models are on the phone. */
    fun isDownloaded(m: SpatialModel) = fileOf(m).length() == m.size

    /** Choose the depth model. If it isn't downloaded yet, it downloads (and then turns Spatial on). */
    fun selectModel(m: SpatialModel) {
        if (m == _model.value) return
        settings.edit().putString("model", m.name).apply()
        _model.value = m
        _installed.value = isDownloaded(m)
        if (!_installed.value) {
            _enabled.value = false
            _status.value = Status.Missing
            if (settings.getBoolean("enabled", false)) downloadAndEnable()
        } else if (settings.getBoolean("enabled", false)) _enabled.value = true
    }

    /** Remove a model that is not in use, to free space. */
    fun deleteModel(m: SpatialModel) { if (m != _model.value) fileOf(m).delete() }

    /** Space used by cached depth maps, in bytes. */
    fun cacheBytes(): Long = cache.listFiles()?.sumOf { it.length() } ?: 0L
    fun clearCache() { cache.listFiles()?.forEach { it.delete() } }
    val installed = _installed.asStateFlow()
    private val _status = MutableStateFlow(if (_installed.value) Status.Off else Status.Missing)
    val status = _status.asStateFlow()
    private val _result = MutableStateFlow<SpatialScene?>(null)
    val result = _result.asStateFlow()
    private val batterySaver = MutableStateFlow(context.getSystemService(PowerManager::class.java).isPowerSaveMode)
    private var downloadJob: Job? = null

    fun batterySaverChanged() {
        batterySaver.value = context.getSystemService(PowerManager::class.java).isPowerSaveMode
    }

    fun enable(value: Boolean) {
        if (value && !_installed.value) return
        settings.edit().putBoolean("enabled", value).apply()
        _enabled.value = value
    }

    fun downloadAndEnable() {
        if (downloadJob?.isActive == true) return
        if (_installed.value) { enable(true); return }
        _status.value = Status.Downloading
        downloadJob = scope.launch(Dispatchers.IO) {
            try {
                download()
                _installed.value = true
                enable(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Model download failed", e)
                _status.value = Status.DownloadFailed
            }
        }
    }

    fun observe(scenes: kotlinx.coroutines.flow.StateFlow<Scene?>) {
        scope.launch {
            // The cutout arrives as a second scene with the same source bitmap.
            // Keep the current inference running when only the ML Kit layers change.
            val sources = scenes.distinctUntilChanged { old, new -> old?.bitmap === new?.bitmap }
            val requests = combine(sources, enabled, batterySaver, _model) { scene, on, saver, _ -> Triple(scene, on, saver) }
            val masks = preferences.map { it.clockMask }.distinctUntilChanged()
            combine(requests, masks) { request, mask -> request to mask }
                .collectLatest { (request, mask) ->
                    val (scene, on, saver) = request
                    if (!on) {
                        _result.value = null
                        if (_status.value !in setOf(Status.Downloading, Status.DownloadFailed)) {
                            _status.value = if (_installed.value) Status.Off else Status.Missing
                        }
                        return@collectLatest
                    }
                    if (scene == null) { _result.value = null; _status.value = Status.Waiting; return@collectLatest }
                    val previous = _result.value?.takeIf { it.bitmap === scene.bitmap && it.model == _model.value }
                    if (previous?.clockMask == mask) return@collectLatest
                    if (previous == null) _result.value = null
                    val item = File(cache, cacheKey(scene) + ".png")
                    val blank = File(cache, cacheKey(scene) + ".flat")
                    try {
                        val ready = withContext(Dispatchers.IO) {
                            val map = previous?.map ?: readMap(item) ?: inference.withLock {
                                readMap(item)?.let { return@withLock it }
                                if (blank.isFile || saver) return@withLock null
                                _status.value = Status.Processing
                                val depth = infer(scene.bitmap)
                                cache.mkdirs()
                                if (depth != null) writeMap(item, depth)
                                else blank.writeText("")
                                trim()
                                depth
                            }
                            map?.let {
                                val foreground = if (mask == SpatialClockMask.DepthOnly) spatialForeground(scene.bitmap, it) else null
                                SpatialScene(scene.bitmap, it, previous?.farBlur ?: buildFarBlur(scene, it), mask, foreground, _model.value,
                                    previous?.geometry ?: runCatching { SceneGeometry.estimate(it, scene.bitmap) }.getOrNull())
                            }
                        }
                        _result.value = ready
                        _status.value = when {
                            ready != null -> Status.Ready
                            blank.isFile -> Status.NoDepth
                            saver -> Status.Battery
                            else -> Status.NoDepth
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Spatial depth is unavailable", e)
                        _status.value = Status.Unavailable
                    } catch (e: OutOfMemoryError) {
                        // V3 needs a few hundred MB for a moment; on a tight phone, keep the standard layers.
                        Log.w(TAG, "Not enough memory for depth", e)
                        _status.value = Status.Unavailable
                    } catch (e: LinkageError) {
                        Log.w(TAG, "LiteRT is unavailable on this device", e)
                        _status.value = Status.Unavailable
                    }
                }
        }
    }

    private fun cacheKey(scene: Scene): String = cacheKey(scene.entry, scene.bitmap.width, scene.bitmap.height)

    // The model, the photo (id and modification time) and the crop size identify a map.
    private fun cacheKey(e: WallEntry, w: Int, h: Int): String =
        digest("${_model.value.hash.take(16)}|${e.id}|${e.modified}|${w}x$h".toByteArray()).take(36)

    // Check before decoding the screen-sized source. Recheck in prefetch to handle races.
    internal fun needsPrefetch(entry: WallEntry, width: Int, height: Int): Boolean {
        if (!_enabled.value || batterySaver.value || !_installed.value) return false
        val key = cacheKey(entry, width, height)
        return !File(cache, "$key.png").isFile && !File(cache, "$key.flat").isFile
    }

    /**
     * Reads depth for a photo that is not on screen yet (the next few in the queue), so the depth
     * layers are there the moment it is shown. Skipped in Battery Saver or when it is already cached.
     * Returns true if it ran the model.
     */
    suspend fun prefetch(entry: WallEntry, bitmap: Bitmap): Boolean = withContext(Dispatchers.IO) {
        if (!_enabled.value || batterySaver.value || !_installed.value) return@withContext false
        val key = cacheKey(entry, bitmap.width, bitmap.height)
        val item = File(cache, "$key.png")
        val blank = File(cache, "$key.flat")
        if (item.isFile || blank.isFile) return@withContext false
        runCatching {
            inference.withLock {
                if (item.isFile || blank.isFile) return@withLock
                val depth = infer(bitmap)
                cache.mkdirs()
                if (depth != null) writeMap(item, depth) else blank.writeText("")
                trim()
            }
        }.onFailure { if (it is CancellationException) throw it; Log.w(TAG, "Depth prefetch skipped", it) }
        true
    }

    private suspend fun download() {
        val m = _model.value
        val model = fileOf(m)
        val SIZE = m.size
        val HASH = m.hash
        model.parentFile?.mkdirs()
        val part = File(model.parentFile, model.name + ".part")
        var url = URL(m.url)
        try {
            repeat(5) {
                currentCoroutineContext().ensureActive()
                val conn = url.openConnection() as HttpsURLConnection
                conn.connectTimeout = 18_000
                conn.readTimeout = 25_000
                conn.instanceFollowRedirects = false
                try {
                    val code = conn.responseCode
                    if (code in 300..399) {
                        val next = URL(url, checkNotNull(conn.getHeaderField("Location")))
                        require(next.protocol == "https" &&
                            (next.host == "huggingface.co" || next.host.endsWith(".huggingface.co") || next.host.endsWith(".hf.co")))
                        url = next
                    } else {
                        check(code == 200)
                        val sha = MessageDigest.getInstance("SHA-256")
                        conn.inputStream.use { input ->
                            part.outputStream().use { out ->
                                val buf = ByteArray(64 * 1024)
                                var total = 0L
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    total += n
                                    check(total <= SIZE)
                                    sha.update(buf, 0, n)
                                    out.write(buf, 0, n)
                                }
                                check(total == SIZE && sha.digest().hex() == HASH)
                                out.fd.sync()
                            }
                        }
                        check(part.renameTo(model))
                        return
                    }
                } finally { conn.disconnect() }
            }
            error("Too many model download redirects")
        } finally { part.delete() }
    }

    /** Bounded CPU-only inference, called on a worker and not from either rendering path. */
    private fun infer(crop: Bitmap): SpatialMap? {
        val m = _model.value
        val INPUT_W = m.inputW
        val INPUT_H = m.inputH
        val scaled = Bitmap.createScaledBitmap(crop, INPUT_W, INPUT_H, true)
        val pixels = IntArray(INPUT_W * INPUT_H)
        scaled.getPixels(pixels, 0, INPUT_W, 0, 0, INPUT_W, INPUT_H)
        if (scaled !== crop) scaled.recycle()
        val input = ByteBuffer.allocateDirect(pixels.size * 3 * 4).order(ByteOrder.nativeOrder())
        for (ch in 0..2) {
            val shift = 16 - ch * 8
            for (p in pixels) input.putFloat((((p ushr shift) and 255) / 255f - MEAN[ch]) / STD[ch])
        }
        input.rewind()
        val output = ByteBuffer.allocateDirect(pixels.size * 4).order(ByteOrder.nativeOrder())
        Interpreter(model, Interpreter.Options().setNumThreads(m.threads)).use { interpreter ->
            check(interpreter.getInputTensor(0).dataType() == DataType.FLOAT32)
            check(interpreter.getInputTensor(0).shape().contentEquals(intArrayOf(1, 3, INPUT_H, INPUT_W)))
            check(interpreter.getOutputTensor(0).dataType() == DataType.FLOAT32)
            val out = interpreter.getOutputTensor(0).shape()
            check(out.fold(1) { a, b -> a * b } == INPUT_H * INPUT_W && out.last() == INPUT_W)
            interpreter.run(input, output)
        }
        output.rewind()
        val raw = FloatArray(pixels.size)
        output.asFloatBuffer().get(raw)
        // V3 outputs distance; Paper works in nearness (inverse distance), like V2's output.
        if (m.outputsDistance) for (i in raw.indices) raw[i] = 1f / raw[i].coerceAtLeast(1e-3f)
        val h = (CACHE_W * crop.height.toFloat() / crop.width).roundToInt().coerceIn(80, 560)
        return normalizeDepth(raw, INPUT_W, INPUT_H, CACHE_W, h)
    }

    private fun readMap(file: File): SpatialMap? {
        val bitmap = BitmapFactory.decodeFile(file.path) ?: return null
        return try {
            if (bitmap.width != CACHE_W || bitmap.height !in 80..560) return null
            val px = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(px, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            file.setLastModified(System.currentTimeMillis())
            SpatialMap(bitmap.width, bitmap.height, ByteArray(px.size) { (px[it] and 255).toByte() })
        } finally { bitmap.recycle() }
    }

    private fun writeMap(file: File, map: SpatialMap) {
        val px = IntArray(map.proximity.size) { 0xff000000.toInt() or ((map.proximity[it].toInt() and 255) * 0x010101) }
        val bitmap = Bitmap.createBitmap(px, map.width, map.height, Bitmap.Config.ARGB_8888)
        val atomic = AtomicFile(file)
        var out: FileOutputStream? = null
        try {
            out = atomic.startWrite()
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
            atomic.finishWrite(out)
        } catch (e: Exception) {
            out?.let { atomic.failWrite(it) }
            throw e
        } finally { bitmap.recycle() }
    }

    private fun trim() {
        val files = cache.listFiles()?.filter { it.extension in setOf("png", "flat") } ?: return
        // Keep the most recently used maps, up to about 24 MB (a map is ~20-60 KB, so hundreds of photos).
        var used = 0L
        files.sortedByDescending { it.lastModified() }.forEach { f ->
            used += f.length()
            if (used > CACHE_BYTES) f.delete()
        }
    }

    private fun buildFarBlur(scene: Scene, map: SpatialMap): Bitmap? {
        val blur = scene.blur?.asAndroidBitmap() ?: return null
        val w = blur.width
        val h = blur.height
        val colors = IntArray(w * h)
        blur.getPixels(colors, 0, w, 0, 0, w, h)
        for (y in 0 until h) for (x in 0 until w) {
            val far = (1f - map.near(x / (w - 1f).coerceAtLeast(1f), y / (h - 1f).coerceAtLeast(1f)))
            val alpha = (255f * far * far * (3f - 2f * far)).roundToInt()
            val at = y * w + x
            colors[at] = (colors[at] and 0x00ffffff) or (alpha shl 24)
        }
        return Bitmap.createBitmap(colors, w, h, Bitmap.Config.ARGB_8888)
    }

    companion object {
        private const val TAG = "PaperSpatial"
        private const val CACHE_BYTES = 24L * 1024 * 1024
        private const val CACHE_W = 180
        private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)
        private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).hex()
        private fun ByteArray.hex() = joinToString("") { "%02x".format(it.toInt() and 255) }

        /** Robust endpoint clipping, ignoring sparse invalid/extreme depth outliers. */
        internal fun normalizeDepth(raw: FloatArray, iw: Int, ih: Int, w: Int, h: Int): SpatialMap? {
            val samples = FloatArray((raw.size + 8) / 9)
            var count = 0
            for (i in raw.indices step 9) if (raw[i].isFinite()) samples[count++] = raw[i]
            if (count < samples.size * 0.9f || count < 2) return null
            samples.sort(0, count)
            val low = samples[(count - 1) * 3 / 100]
            val high = samples[(count - 1) * 97 / 100]
            val range = high - low
            if (!range.isFinite() || range <= maxOf(0.0001f, abs(high) * 0.015f)) return null
            fun level(value: Float) = if (value.isFinite()) ((value - low) / range).coerceIn(0f, 1f) else 0.5f
            val out = ByteArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                val fx = x * (iw - 1f) / (w - 1)
                val fy = y * (ih - 1f) / (h - 1)
                val ix = fx.toInt(); val iy = fy.toInt()
                val rx = (ix + 1).coerceAtMost(iw - 1)
                val by = (iy + 1).coerceAtMost(ih - 1)
                val a = level(raw[iy * iw + ix]); val b = level(raw[iy * iw + rx])
                val c = level(raw[by * iw + ix]); val d = level(raw[by * iw + rx])
                val dx = fx - ix; val dy = fy - iy
                val z = (a + (b - a) * dx) * (1f - dy) + (c + (d - c) * dx) * dy
                out[y * w + x] = (255f * z).roundToInt().toByte()
            }
            return SpatialMap(w, h, out)
        }
    }
}
