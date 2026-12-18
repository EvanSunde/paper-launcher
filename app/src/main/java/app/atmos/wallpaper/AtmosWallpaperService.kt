package app.atmos.wallpaper

import android.app.WallpaperColors
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.SurfaceHolder
import androidx.core.content.ContextCompat
import app.atmos.atmos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max

/**
 * The Atmos live wallpaper. It only draws; [WallpaperRepo] decides what to show.
 *
 * Draws happen on change only: a new image (700 ms crossfade), a surface change, or the short
 * "settle" zoom when you unlock. Between those it uses no CPU or GPU at all.
 */
class AtmosWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = AtmosEngine()

    inner class AtmosEngine : Engine(), Choreographer.FrameCallback {
        private val repo get() = applicationContext.atmos.wallpapers
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private var shown: Bitmap? = null
        private var incoming: Bitmap? = null
        private var fadeStart = 0L
        private var colors: WallpaperColors? = null
        private var visible = false

        // Depth reveal: the scene settles from a slight zoom, in lock-step with the launcher (see DepthReveal).
        private var zoom = 1f
        private var surfaceReady = false
        private var animating = false

        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.action) {
                    Intent.ACTION_SCREEN_OFF -> if (!isPreview) repo.onScreenOff()
                    Intent.ACTION_USER_PRESENT -> if (!isPreview) DepthReveal.trigger()
                }
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setOffsetNotificationsEnabled(false)
            if (!isPreview) {
                val f = IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT) }
                ContextCompat.registerReceiver(applicationContext, receiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)
            }
            scope.launch {
                repo.scene.collectLatest { s ->
                    val b = s?.bitmap ?: return@collectLatest
                    if (shown == null || !visible || !surfaceReady) {
                        shown = b
                        incoming = null
                        if (visible && surfaceReady) draw()
                    }
                    else if (b !== (incoming ?: shown)) { incoming = b; fadeStart = 0L; startFrames() }
                }
            }
            scope.launch { DepthReveal.start.collect { if (it != 0L && !isPreview) startFrames() } }
            scope.launch {
                repo.reported.collectLatest { c -> if (c != null && !isPreview) { colors = c; notifyColorsChanged() } }
            }
        }

        override fun onDestroy() {
            scope.cancel()
            stopFrames()
            if (!isPreview) runCatching { applicationContext.unregisterReceiver(receiver) }
            super.onDestroy()
        }

        override fun onComputeColors(): WallpaperColors? = colors ?: repo.reported.value ?: repo.scene.value?.colors

        override fun onVisibilityChanged(v: Boolean) {
            visible = v
            if (v) refresh() else stopFrames()
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            surfaceReady = true
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            surfaceReady = false
            stopFrames()
            super.onSurfaceDestroyed(holder)
        }

        private fun refresh() {
            if (!visible || !surfaceReady) return
            zoom = if (isPreview) 1f else DepthReveal.zoom(DepthReveal.progress())
            draw()
            if (zoom != 1f) startFrames()
        }

        private fun stopFrames() {
            Choreographer.getInstance().removeFrameCallback(this)
            animating = false
            incoming?.let { shown = it }
            incoming = null
            fadeStart = 0L
            zoom = 1f
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height); refresh()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) { draw() }

        private fun startFrames() {
            if (animating || !visible || !surfaceReady) return
            animating = true
            Choreographer.getInstance().postFrameCallback(this)
        }

        override fun doFrame(frameTimeNanos: Long) {
            if (!animating || !visible || !surfaceReady) return
            zoom = if (isPreview) 1f else DepthReveal.zoom(DepthReveal.progress())
            if (fadeStart == 0L && incoming != null) fadeStart = frameTimeNanos
            // End the fade even when the system temporarily cannot provide a canvas.
            if (incoming != null && frameTimeNanos - fadeStart >= 700_000_000L) {
                shown = incoming
                incoming = null
                fadeStart = 0L
            }
            draw(frameTimeNanos)
            animating = zoom != 1f || incoming != null
            if (animating) Choreographer.getInstance().postFrameCallback(this)
        }

        private fun draw(frameTimeNanos: Long = System.nanoTime()) {
            if (!surfaceReady) return
            val holder = surfaceHolder ?: return
            val canvas: Canvas = runCatching { holder.lockHardwareCanvas() }.getOrNull() ?: return
            try {
                canvas.drawColor(Color.BLACK)
                val w = canvas.width.toFloat(); val h = canvas.height.toFloat()
                shown?.let { drawCover(canvas, it, w, h, 255) }
                val inc = incoming
                if (inc != null && fadeStart != 0L) {
                    val t = ((frameTimeNanos - fadeStart) / 700_000_000f).coerceIn(0f, 1f)
                    val e = t * t * (3 - 2 * t)
                    drawCover(canvas, inc, w, h, (e * 255).toInt())
                }
            } finally {
                holder.unlockCanvasAndPost(canvas)
            }
        }

        private val m = Matrix()
        private fun drawCover(c: Canvas, b: Bitmap, w: Float, h: Float, alpha: Int) {
            val s = max(w / b.width, h / b.height) * zoom
            m.reset()
            m.postScale(s, s)
            m.postTranslate((w - b.width * s) / 2f, (h - b.height * s) / 2f)
            paint.alpha = alpha
            c.drawBitmap(b, m, paint)
        }
    }
}
