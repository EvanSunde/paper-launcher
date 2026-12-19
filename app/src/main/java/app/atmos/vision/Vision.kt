package app.atmos.vision

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.SharedMemory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** Only handles cross Binder. No JPEG round trip, persistent photo files, or full-size byte arrays. */
internal object Vision {
    // Job ids. 1-9: depth and segmentation. 10-19: text embeddings (semantic search). 20-29: image
    // understanding (MobileCLIP). New jobs live in their own files and get one dispatch line in VisionService.
    const val DEPTH = 1
    const val SEGMENT = 2
    const val TEXT_EMBED = 10
    const val CLIP_IMAGE = 20
    const val CLIP_TEXT = 21
    const val TEXTS = "texts"
    const val OK = "ok"
    const val ERROR = "error"
    const val IMAGE = "image"
    const val OUT = "out"
    const val MODEL = "model"
    const val THREADS = "threads"
    const val DISTANCE = "distance"
    const val LABELS = "labels"
    const val LABEL_CONF = "labelConf"

    suspend fun depth(context: Context, photo: Bitmap, model: File, w: Int, h: Int, threads: Int, outputsDistance: Boolean): FloatArray {
        val scaled = Bitmap.createScaledBitmap(photo, w, h, true)
        try {
            val data = Bundle().apply {
                putString(MODEL, model.path)
                putInt(THREADS, threads)
                putBoolean(DISTANCE, outputsDistance)
            }
            return runJob(context, DEPTH, scaled, data, 180_000) { _, result ->
                FloatArray(result.remaining()).also { result.get(it) }
            }
        } finally {
            if (scaled !== photo) scaled.recycle()
        }
    }

    /** Unit-length sentence vectors for [texts], from the language model in [dir]. */
    suspend fun embedTexts(context: Context, dir: File, texts: List<String>): List<FloatArray> {
        if (texts.isEmpty()) return emptyList()
        val dim = TextEmbedder.DIM
        SharedMemory.create("paper-text", Math.multiplyExact(texts.size * dim, Float.SIZE_BYTES)).use { output ->
            val data = Bundle().apply {
                putString(MODEL, dir.path)
                putStringArray(TEXTS, texts.toTypedArray())
                putParcelable(OUT, output)
            }
            val reply = call(context.applicationContext, TEXT_EMBED, data, 60_000)
            if (!reply.getBoolean(OK)) throw IOException("Text job failed: ${reply.getString(ERROR)}")
            return readOutput(output) { buf -> List(texts.size) { FloatArray(dim).also { v -> buf.get(v) } } }
        }
    }

    /** One unit vector for a wallpaper, from the image model in [dir]. */
    suspend fun clipImage(context: Context, photo: Bitmap, dir: File): FloatArray {
        val s = 256f / minOf(photo.width, photo.height)
        val w = maxOf(256, (photo.width * s).toInt()); val h = maxOf(256, (photo.height * s).toInt())
        val scaled = Bitmap.createScaledBitmap(photo, w, h, true)
        try {
            SharedMemory.create("paper-clip", ClipModel.DIM * Float.SIZE_BYTES).use { output ->
                val image = scaled.asShared()
                val reply = try {
                    val data = Bundle().apply { putString(MODEL, dir.path); putParcelable(IMAGE, image); putParcelable(OUT, output) }
                    call(context.applicationContext, CLIP_IMAGE, data, 90_000)
                } finally { if (image !== scaled) image.recycle() }
                if (!reply.getBoolean(OK)) throw IOException("Image job failed: ${reply.getString(ERROR)}")
                return readOutput(output) { FloatArray(ClipModel.DIM).also { v -> it.get(v) } }
            }
        } finally {
            if (scaled !== photo) scaled.recycle()
        }
    }

    /** Unit vectors for [texts] in the image model's space, from the text model in [dir]. */
    suspend fun clipTexts(context: Context, dir: File, texts: List<String>): List<FloatArray> {
        if (texts.isEmpty()) return emptyList()
        SharedMemory.create("paper-cliptext", texts.size * ClipModel.DIM * Float.SIZE_BYTES).use { output ->
            val data = Bundle().apply { putString(MODEL, dir.path); putStringArray(TEXTS, texts.toTypedArray()); putParcelable(OUT, output) }
            val reply = call(context.applicationContext, CLIP_TEXT, data, 60_000)
            if (!reply.getBoolean(OK)) throw IOException("Text job failed: ${reply.getString(ERROR)}")
            return readOutput(output) { buf -> List(texts.size) { FloatArray(ClipModel.DIM).also { v -> buf.get(v) } } }
        }
    }

    /** The mask is a borrowed read-only view. Consume it before returning from [read]. */
    suspend fun <T> segment(context: Context, photo: Bitmap, read: (List<Pair<String, Float>>?, FloatBuffer) -> T): T =
        runJob(context, SEGMENT, photo, Bundle(), 120_000) { reply, mask ->
            val names = reply.getStringArray(LABELS)
            val conf = reply.getFloatArray(LABEL_CONF)
            val labels = if (names != null && conf != null && names.size == conf.size) names.zip(conf.toList()) else null
            read(labels, mask)
        }

    private suspend fun <T> runJob(
        context: Context, what: Int, photo: Bitmap, data: Bundle, timeoutMs: Long,
        read: (Bundle, FloatBuffer) -> T,
    ): T {
        val bytes = Math.multiplyExact(Math.multiplyExact(photo.width, photo.height), Float.SIZE_BYTES)
        SharedMemory.create("paper-result", bytes).use { output ->
            val image = photo.asShared()
            val reply = try {
                data.putParcelable(IMAGE, image)
                data.putParcelable(OUT, output)
                call(context.applicationContext, what, data, timeoutMs)
            } finally {
                if (image !== photo) image.recycle()
            }
            if (!reply.getBoolean(OK)) throw IOException("Vision job failed: ${reply.getString(ERROR)}")
            return readOutput(output) { read(reply, it) }
        }
    }

    internal fun <T> readOutput(output: SharedMemory, read: (FloatBuffer) -> T): T {
        val buffer = output.mapReadOnly()
        try {
            return read(buffer.order(ByteOrder.nativeOrder()).asFloatBuffer().asReadOnlyBuffer())
        } finally {
            SharedMemory.unmap(buffer)
        }
    }

    // Bind, reply and cleanup run on the main looper, including cancellation and binder death.
    internal suspend fun call(app: Context, what: Int, data: Bundle, timeoutMs: Long): Bundle =
        withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.Main.immediate) {
                var connection: ServiceConnection? = null
                try {
                    suspendCancellableCoroutine<Bundle> { cont ->
                        fun finish(result: Result<Bundle>) {
                            if (cont.isActive) cont.resumeWith(result)
                        }
                        fun failed(reason: String) = finish(Result.failure(IOException(reason)))
                        val conn = object : ServiceConnection {
                            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                                if (!cont.isActive) return
                                val reply = Messenger(Handler(Looper.getMainLooper()) { msg ->
                                    finish(Result.success(msg.data))
                                    true
                                })
                                try {
                                    Messenger(service).send(Message.obtain(null, what).also { it.data = data; it.replyTo = reply })
                                } catch (e: Exception) {
                                    finish(Result.failure(IOException("Vision send failed", e)))
                                }
                            }
                            override fun onServiceDisconnected(name: ComponentName) = failed("Vision disconnected")
                            override fun onBindingDied(name: ComponentName) = failed("Vision process died")
                            override fun onNullBinding(name: ComponentName) = failed("No vision binding")
                        }
                        connection = conn
                        if (!app.bindService(Intent(app, VisionService::class.java), conn, Context.BIND_AUTO_CREATE)) {
                            failed("Cannot bind vision service")
                        }
                    }
                } finally {
                    connection?.let { runCatching { app.unbindService(it) } }
                }
            }
        } ?: throw IOException("Vision job timed out")
}
