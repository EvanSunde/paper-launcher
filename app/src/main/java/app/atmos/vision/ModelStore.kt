package app.atmos.vision

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

/** One file of a downloadable model, pinned to a revision and verified by size and SHA-256. */
class ModelFile(val name: String, val url: String, val sha256: String, val size: Long)

/**
 * Optional on-device intelligence models. Each is downloaded only when the user turns its feature on,
 * stored with the app's files, verified, and run only in the :vision process. Nothing ships in the APK.
 */
enum class SmartModel(val label: String, val blurb: String, val files: List<ModelFile>) {
    /** MiniLM-L6-v2 (int8): sentence embeddings for natural-language search. */
    Language(
        "Language understanding", "23 MB · search by meaning: \"something to edit photos\", \"pay someone\"",
        listOf(
            ModelFile("model.onnx", "$MINILM/onnx/model_quantized.onnx", "afdb6f1a0e45b715d0bb9b11772f032c399babd23bfc31fed1c170afc848bdb1", 22_972_370),
            ModelFile("vocab.txt", "$MINILM/vocab.txt", "07eced375cec144d27c900241f3e339478dec958f92fddbc551f295c992038a3", 231_508),
        ),
    ),
    /** MobileCLIP-S0 image encoder (fp16): what a wallpaper is (style, place, light, mood). */
    Vision(
        "Wallpaper understanding", "23 MB · reads each wallpaper's style and mood for the design",
        listOf(
            ModelFile("image.onnx", "$CLIP/onnx/vision_model_fp16.onnx", "22b1d36ecc6837e8205aee05003440a25e1c1ee0c7e2945dbb9dd597211c59dc", 22_876_479),
        ),
    ),
    /** MobileCLIP-S0 text encoder (int8) + tokenizer: free-form wallpaper search ("foggy mountains"). */
    VisionSearch(
        "Wallpaper search", "45 MB · find wallpapers by describing them",
        listOf(
            ModelFile("text.onnx", "$CLIP/onnx/text_model_quantized.onnx", "b8557b10e5c23a0126c6d2e6eba48d240484979007917d128953b31618a04211", 42_799_238),
            ModelFile("tokenizer.json", "$CLIP/tokenizer.json", "72ed5c96db5729294468543e4bc75fce14ca63f58e37300290189ba1c1e52b85", 2_224_081),
        ),
    ),
    ;

    val bytes: Long get() = files.sumOf { it.size }
}

private const val MINILM = "https://huggingface.co/Xenova/all-MiniLM-L6-v2/resolve/751bff37182d3f1213fa05d7196b954e230abad9"
private const val CLIP = "https://huggingface.co/Xenova/mobileclip_s0/resolve/757d59c9c6870a76a4b0306f05f5061bca15c39f"

class ModelStore(context: Context, private val scope: CoroutineScope) {
    sealed interface State {
        data object Missing : State
        data class Downloading(val fraction: Float) : State
        data object Ready : State
        data class Failed(val reason: String) : State
    }

    private val root = File(context.noBackupFilesDir, "models")
    private val states = SmartModel.entries.associateWith { MutableStateFlow(if (isReady(it)) State.Ready else State.Missing) }
    private val jobs = HashMap<SmartModel, Job>()

    fun state(m: SmartModel): StateFlow<State> = states.getValue(m).asStateFlow()

    fun dir(m: SmartModel) = File(root, m.name.lowercase())
    /** A model file's path, to hand to the :vision process. */
    fun file(m: SmartModel, name: String) = File(dir(m), name)

    fun isReady(m: SmartModel) = m.files.all { file(m, it.name).length() == it.size }

    fun download(m: SmartModel) {
        if (jobs[m]?.isActive == true || isReady(m)) return
        val flow = states.getValue(m)
        jobs[m] = scope.launch(Dispatchers.IO) {
            flow.value = State.Downloading(0f)
            runCatching {
                var done = 0L
                for (f in m.files) {
                    val target = file(m, f.name)
                    if (target.length() != f.size) fetch(f, target) { n -> flow.value = State.Downloading(((done + n).toFloat() / m.bytes).coerceIn(0f, 1f)) }
                    done += f.size
                }
            }.onSuccess { flow.value = State.Ready }
             .onFailure { if (it is kotlinx.coroutines.CancellationException) flow.value = State.Missing else flow.value = State.Failed(it.message ?: "Download failed") }
        }
    }

    fun cancel(m: SmartModel) { jobs[m]?.cancel() }

    fun delete(m: SmartModel) {
        cancel(m)
        dir(m).deleteRecursively()
        states.getValue(m).value = State.Missing
    }

    fun bytesOnDisk(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private suspend fun fetch(f: ModelFile, target: File, progress: (Long) -> Unit) {
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, target.name + ".part")
        var url = URL(f.url)
        try {
            repeat(5) {
                currentCoroutineContext().ensureActive()
                val conn = url.openConnection() as HttpsURLConnection
                conn.connectTimeout = 18_000; conn.readTimeout = 25_000; conn.instanceFollowRedirects = false
                try {
                    val code = conn.responseCode
                    if (code in 300..399) {
                        val next = URL(url, checkNotNull(conn.getHeaderField("Location")))
                        require(next.protocol == "https" &&
                            (next.host == "huggingface.co" || next.host.endsWith(".huggingface.co") || next.host.endsWith(".hf.co")))
                        url = next
                    } else {
                        check(code == 200) { "HTTP $code" }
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
                                    check(total <= f.size) { "Unexpected size" }
                                    sha.update(buf, 0, n); out.write(buf, 0, n)
                                    progress(total)
                                }
                                check(total == f.size && sha.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == f.sha256) { "Verification failed" }
                                out.fd.sync()
                            }
                        }
                        check(part.renameTo(target))
                        return
                    }
                } finally { conn.disconnect() }
            }
            error("Too many redirects")
        } finally { part.delete() }
    }
}
