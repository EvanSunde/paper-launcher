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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The launcher's side of [VisionService]: hands a photo to the ":vision" process and waits for the
 * result. Nothing model-related is ever loaded into the launcher's own process.
 */
object Vision {
    // Job ids. 1-9: depth and segmentation. 10-19: text embeddings (semantic search). 20-29: image
    // understanding (MobileCLIP). New jobs live in their own files and get one dispatch line in VisionService.
    internal const val DEPTH = 1
    internal const val SEGMENT = 2
    internal const val OK = "ok"; internal const val ERROR = "error"
    internal const val IMAGE = "image"; internal const val SMALL = "small"; internal const val OUT = "out"
    internal const val MODEL = "model"; internal const val W = "w"; internal const val H = "h"
    internal const val THREADS = "threads"; internal const val DISTANCE = "distance"
    internal const val LABELS = "labels"; internal const val LABEL_CONF = "labelConf"; internal const val LABEL_ERROR = "labelError"

    class Segmentation(val labels: List<Pair<String, Float>>?, val confidence: FloatArray, val width: Int, val height: Int)

    /**
     * Depth for [photo] from [model] at its input size [w]×[h]. Returns nearness (larger = nearer),
     * row-major [w]×[h]. Throws if the vision process could not run it.
     */
    suspend fun depth(context: Context, photo: Bitmap, model: File, w: Int, h: Int, threads: Int, outputsDistance: Boolean): FloatArray =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "vision").apply { mkdirs() }
            val input = File.createTempFile("depth", ".png", dir)
            val out = File.createTempFile("depth", ".f32", dir)
            try {
                val scaled = Bitmap.createScaledBitmap(photo, w, h, true)
                FileOutputStream(input).use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
                if (scaled !== photo) scaled.recycle()
                val r = call(context, DEPTH, Bundle().apply {
                    putString(IMAGE, input.path); putString(OUT, out.path); putString(MODEL, model.path)
                    putInt(W, w); putInt(H, h); putInt(THREADS, threads); putBoolean(DISTANCE, outputsDistance)
                }, timeoutMs = 180_000)
                if (!r.getBoolean(OK)) throw IOException("depth: ${r.getString(ERROR)}")
                readFloats(out, w * h)
            } finally {
                input.delete(); out.delete()
            }
        }

    /** Subject confidence for [photo] (and labels from [small], when available). Throws on failure. */
    suspend fun segment(context: Context, photo: Bitmap, small: Bitmap): Segmentation = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "vision").apply { mkdirs() }
        val input = File.createTempFile("seg", ".jpg", dir)
        val thumb = File.createTempFile("lab", ".jpg", dir)
        val out = File.createTempFile("seg", ".f32", dir)
        try {
            FileOutputStream(input).use { photo.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            FileOutputStream(thumb).use { small.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            val r = call(context, SEGMENT, Bundle().apply {
                putString(IMAGE, input.path); putString(SMALL, thumb.path); putString(OUT, out.path)
            }, timeoutMs = 120_000)
            if (!r.getBoolean(OK)) throw IOException("segmentation: ${r.getString(ERROR)}")
            val w = r.getInt(W); val h = r.getInt(H)
            val names = r.getStringArray(LABELS); val conf = r.getFloatArray(LABEL_CONF)
            val labels = if (names != null && conf != null && names.size == conf.size) names.zip(conf.toList()) else null
            Segmentation(labels, readFloats(out, w * h), w, h)
        } finally {
            input.delete(); thumb.delete(); out.delete()
        }
    }

    private fun readFloats(file: File, n: Int): FloatArray {
        val bytes = file.readBytes()
        if (bytes.size < n * 4) throw IOException("short result")
        return FloatArray(n).also { ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder()).asFloatBuffer().get(it) }
    }

    /** Binds, sends one job, waits for its reply, unbinds. The service ends its process when idle. */
    private suspend fun call(context: Context, what: Int, data: Bundle, timeoutMs: Long): Bundle = withTimeout(timeoutMs) {
        val app = context.applicationContext
        val mainThread = Handler(Looper.getMainLooper())
        suspendCancellableCoroutine { cont ->
            var done = false
            lateinit var conn: ServiceConnection
            fun finish(result: Result<Bundle>) {
                if (done) return
                done = true
                runCatching { app.unbindService(conn) }
                cont.resumeWith(result)
            }
            conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    val reply = Messenger(Handler(Looper.getMainLooper()) { m -> finish(Result.success(Bundle(m.data ?: Bundle()))); true })
                    try {
                        Messenger(service).send(Message.obtain(null, what).also { it.data = data; it.replyTo = reply })
                    } catch (e: Exception) {
                        finish(Result.failure(IOException("vision: could not send", e)))
                    }
                }
                override fun onServiceDisconnected(name: ComponentName?) = finish(Result.failure(IOException("vision process ended")))
                override fun onBindingDied(name: ComponentName?) = finish(Result.failure(IOException("vision process died")))
                override fun onNullBinding(name: ComponentName?) = finish(Result.failure(IOException("vision: no binding")))
            }
            mainThread.post {
                if (done) return@post
                val bound = runCatching { app.bindService(Intent(app, VisionService::class.java), conn, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
                if (!bound) finish(Result.failure(IOException("vision: could not bind")))
            }
            cont.invokeOnCancellation { mainThread.post { if (!done) { done = true; runCatching { app.unbindService(conn) } } } }
        }
    }
}
