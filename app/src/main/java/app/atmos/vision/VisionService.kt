package app.atmos.vision

import android.app.Application
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.SharedMemory
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.MlKit
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter

internal class VisionIdleTimer(private val exit: Runnable) {
    private val main = Handler(Looper.getMainLooper())
    fun cancel() = main.removeCallbacks(exit)
    fun schedule() {
        cancel()
        main.postDelayed(exit, 12_000L)
    }
}

/** Runs uncached wallpaper inference outside Home. Only the app can bind this service. */
class VisionService : Service() {
    private lateinit var messenger: Messenger

    override fun onCreate() {
        super.onCreate()
        idle.cancel()
        messenger = Messenger(object : Handler(worker.looper) {
            override fun handleMessage(msg: Message) = handle(msg)
        })
    }

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onDestroy() {
        super.onDestroy()
        // A bound-only service can be destroyed after every photo. A subsequent instance
        // must be able to cancel the previous instance's timer before starting its work.
        if (Application.getProcessName() == "$packageName:vision") {
            idle.schedule()
        }
    }

    @Suppress("DEPRECATION")
    private fun handle(msg: Message) {
        val reply = Bundle()
        try {
            val data = msg.data
            if (msg.what == Vision.CLIP_IMAGE || msg.what == Vision.CLIP_TEXT) {
                clip(msg.what, data)
                reply.putBoolean(Vision.OK, true)
                runCatching { msg.replyTo?.send(Message.obtain(null, msg.what).also { it.data = reply }) }
                return
            }
            if (msg.what in 10..19) {
                text(msg.what, data)
                reply.putBoolean(Vision.OK, true)
                runCatching { msg.replyTo?.send(Message.obtain(null, msg.what).also { it.data = reply }) }
                return
            }
            val image = requireNotNull(data.getParcelable<Bitmap>(Vision.IMAGE))
            try {
                requireNotNull(data.getParcelable<SharedMemory>(Vision.OUT)).use { memory ->
                    val buffer = memory.mapReadWrite()
                    try {
                        buffer.order(ByteOrder.nativeOrder())
                        require(buffer.capacity() == image.width * image.height * Float.SIZE_BYTES)
                        when (msg.what) {
                            Vision.DEPTH -> depth(image, data, buffer)
                            Vision.SEGMENT -> segment(image, reply, buffer)
                            else -> error("Unknown vision job")
                        }
                    } finally {
                        SharedMemory.unmap(buffer)
                    }
                }
            } finally {
                image.recycle()
            }
            reply.putBoolean(Vision.OK, true)
        } catch (t: Throwable) {
            reply.putBoolean(Vision.OK, false)
            reply.putString(Vision.ERROR, t.toString())
        }
        runCatching { msg.replyTo?.send(Message.obtain(null, msg.what).also { it.data = reply }) }
    }

    @Suppress("DEPRECATION")
    private fun clip(what: Int, data: Bundle) {
        val dir = File(requireNotNull(data.getString(Vision.MODEL)))
        requireNotNull(data.getParcelable<SharedMemory>(Vision.OUT)).use { memory ->
            val buffer = memory.mapReadWrite()
            try {
                buffer.order(ByteOrder.nativeOrder())
                val out = buffer.asFloatBuffer()
                if (what == Vision.CLIP_IMAGE) {
                    val image = requireNotNull(data.getParcelable<Bitmap>(Vision.IMAGE))
                    try { ClipModel.embedImage(dir, image, out) } finally { image.recycle() }
                } else {
                    val texts = requireNotNull(data.getStringArray(Vision.TEXTS))
                    require(buffer.capacity() == texts.size * ClipModel.DIM * Float.SIZE_BYTES)
                    ClipModel.embedTexts(dir, texts, out)
                }
            } finally {
                SharedMemory.unmap(buffer)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun text(what: Int, data: Bundle) {
        val texts = requireNotNull(data.getStringArray(Vision.TEXTS))
        requireNotNull(data.getParcelable<SharedMemory>(Vision.OUT)).use { memory ->
            val buffer = memory.mapReadWrite()
            try {
                buffer.order(ByteOrder.nativeOrder())
                require(buffer.capacity() == texts.size * TextEmbedder.DIM * Float.SIZE_BYTES)
                when (what) {
                    Vision.TEXT_EMBED -> TextEmbedder.embed(File(requireNotNull(data.getString(Vision.MODEL))), texts, buffer.asFloatBuffer())
                    else -> error("Unknown text job")
                }
            } finally {
                SharedMemory.unmap(buffer)
            }
        }
    }

    private fun depth(image: Bitmap, data: Bundle, output: ByteBuffer) {
        val w = image.width
        val h = image.height
        val pixels = IntArray(w * h)
        image.getPixels(pixels, 0, w, 0, 0, w, h)
        val input = ByteBuffer.allocateDirect(pixels.size * 3 * 4).order(ByteOrder.nativeOrder())
        for (ch in 0..2) {
            val shift = 16 - ch * 8
            for (p in pixels) input.putFloat((((p ushr shift) and 255) / 255f - MEAN[ch]) / STD[ch])
        }
        input.rewind()
        Interpreter(File(requireNotNull(data.getString(Vision.MODEL))), Interpreter.Options().setNumThreads(data.getInt(Vision.THREADS, 2))).use { interpreter ->
            check(interpreter.getInputTensor(0).dataType() == DataType.FLOAT32)
            check(interpreter.getInputTensor(0).shape().contentEquals(intArrayOf(1, 3, h, w)))
            check(interpreter.getOutputTensor(0).dataType() == DataType.FLOAT32)
            val out = interpreter.getOutputTensor(0).shape()
            check(out.fold(1) { a, b -> a * b } == h * w && out.last() == w)
            interpreter.run(input, output)
        }
        output.rewind()
        if (data.getBoolean(Vision.DISTANCE)) {
            // Distance → nearness (inverse distance), so every model hands back the same kind of map.
            val f = output.asFloatBuffer()
            for (i in 0 until f.limit()) f.put(i, 1f / f.get(i).coerceAtLeast(1e-3f))
        }
    }

    private fun segment(image: Bitmap, reply: Bundle, output: ByteBuffer) {
        // ML Kit's startup provider runs only in the default process.
        MlKit.initialize(applicationContext)
        val small = app.atmos.wallpaper.SceneAnalyzer.scaled(image, 540)
        try {
            ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS).use { labeler ->
                val labels = Tasks.await(labeler.process(InputImage.fromBitmap(small, 0)), 30, TimeUnit.SECONDS)
                    .filter { it.confidence > 0.55f }.sortedByDescending { it.confidence }.take(8)
                reply.putStringArray(Vision.LABELS, labels.map { it.text }.toTypedArray())
                reply.putFloatArray(Vision.LABEL_CONF, labels.map { it.confidence }.toFloatArray())
            }
        } catch (e: Exception) {
            android.util.Log.w("PaperVision", "Image labels unavailable", e)
        } finally {
            if (small !== image) small.recycle()
        }
        val options = SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build()
        SubjectSegmentation.getClient(options).use { client ->
            val mask = Tasks.await(client.process(InputImage.fromBitmap(image, 0)), 60, TimeUnit.SECONDS)
                .foregroundConfidenceMask ?: error("No mask")
            mask.rewind()
            require(mask.remaining() == image.width * image.height)
            output.asFloatBuffer().put(mask)
        }
    }

    companion object {
        private val idle by lazy { VisionIdleTimer { Process.killProcess(Process.myPid()) } }
        private val worker by lazy { HandlerThread("vision", Process.THREAD_PRIORITY_BACKGROUND).also { it.start() } }
        private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)
    }
}
