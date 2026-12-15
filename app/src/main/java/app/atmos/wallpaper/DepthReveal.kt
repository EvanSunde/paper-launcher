package app.atmos.wallpaper

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.exp

/**
 * One shared, deterministic animation for the "depth reveal": the moment the scene settles and the
 * wallpaper's subject steps in front of the clock (on unlock, on a new wallpaper, after editing the clock).
 *
 * The live wallpaper (its own surface) and the launcher (the cut-out subject and the clock) both read
 * [progress] from the same start time and the same curve, so the cut-out stays glued to the wallpaper
 * while both zoom.
 */
object DepthReveal {
    private val _start = MutableStateFlow(0L)
    /** uptimeMillis of the latest trigger; 0 = never (everything at rest). */
    val start: StateFlow<Long> = _start

    /** Zoom of the whole scene at the start of a reveal. */
    const val ZOOM = 0.06f
    private const val OMEGA = 7.0f // critically damped spring, ~1.1 s to rest

    fun trigger(now: Long = SystemClock.uptimeMillis()) {
        if (now - _start.value > 350) _start.value = now
    }

    /** 0 → 1, eased like a soft critically damped spring. */
    fun progress(now: Long = SystemClock.uptimeMillis()): Float {
        val s = _start.value
        if (s == 0L) return 1f
        val t = (now - s).coerceAtLeast(0) / 1000f
        val p = 1f - exp(-OMEGA * t) * (1f + OMEGA * t)
        return if (p > 0.998f) 1f else p
    }

    fun zoom(p: Float): Float = 1f + ZOOM * (1f - p)
}
