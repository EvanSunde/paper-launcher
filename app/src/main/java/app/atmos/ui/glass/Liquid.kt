package app.atmos.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * The screen as one body of liquid glass. Touch lights the glass under the finger; a swipe or a
 * quick tilt pushes the layers ([sloshX]/[sloshY]), which then settle back with a soft wobble.
 * Everything here is snapshot state read while drawing, so reacting never recomposes the UI.
 */
class LiquidField {
    /** Where the finger is (window px) and how strongly the glass under it is lit, 0..1. */
    val touchX = mutableFloatStateOf(-1e4f)
    val touchY = mutableFloatStateOf(-1e4f)
    val touchGlow = mutableFloatStateOf(0f)
    /** Shared displacement in px; each layer multiplies it by its own depth. */
    val sloshX = mutableFloatStateOf(0f)
    val sloshY = mutableFloatStateOf(0f)
    /** 0..1: how stirred the liquid is right now (fast swipes, touches). */
    val energy = mutableFloatStateOf(0f)
    val tiltX = mutableFloatStateOf(0f)
    /** Optional tap ripple (a setting, off by default): seconds since the tap, < 0 = none. */
    val rippleX = mutableFloatStateOf(0f)
    val rippleY = mutableFloatStateOf(0f)
    val rippleAge = mutableFloatStateOf(-1f)

    /** 0..1 from settings: how far things move. */
    var amount = 0.6f
    var density = 2.75f

    private var vx = 0f; private var vy = 0f
    private var targetX = 0f; private var targetY = 0f
    private var glowTarget = 0f
    private var fingerVx = 0f; private var fingerVy = 0f
    private var lastMove = 0L
    private var lastPos = Offset.Zero
    private val wake = Channel<Unit>(Channel.CONFLATED)

    private val maxPx get() = 18f * density * (0.4f + amount)

    fun down(at: Offset, now: Long) {
        touchX.floatValue = at.x; touchY.floatValue = at.y
        lastPos = at; lastMove = now; fingerVx = 0f; fingerVy = 0f
        glowTarget = 1f; wake.trySend(Unit)
    }

    fun move(at: Offset, now: Long) {
        val dt = ((now - lastMove).coerceAtLeast(4L)) / 1000f
        val k = 0.35f
        fingerVx += ((at.x - lastPos.x) / dt - fingerVx) * k
        fingerVy += ((at.y - lastPos.y) / dt - fingerVy) * k
        lastPos = at; lastMove = now
        touchX.floatValue = at.x; touchY.floatValue = at.y
        // The layers are carried a little way along with the finger, more the faster it goes.
        val lim = maxPx
        targetX = lim * tanh(fingerVx * 0.016f * amount / lim)
        targetY = lim * tanh(fingerVy * 0.016f * amount / lim)
        wake.trySend(Unit)
    }

    fun up() {
        glowTarget = 0f; targetX = 0f; targetY = 0f
        // Let go mid-swipe: the liquid keeps a bit of the finger's speed, then wobbles back.
        vx += fingerVx * 0.10f * amount; vy += fingerVy * 0.10f * amount
        wake.trySend(Unit)
    }

    /** A quick tilt nudges the liquid the way the phone turned. */
    fun tilt(dx: Float, dy: Float) {
        if (amount <= 0f) return
        vx += dx * 520f * density * amount; vy += dy * 520f * density * amount
        wake.trySend(Unit)
    }

    /** Spring physics: runs only while something is moving, then sleeps until the next touch. */
    suspend fun run() {
        val omega = 9.2f
        val zeta = 0.34f
        while (true) {
            wake.receive()
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                val dt = ((now - last) / 1e9f).coerceIn(0.001f, 0.033f); last = now
                val x = sloshX.floatValue; val y = sloshY.floatValue
                vx += (-omega * omega * (x - targetX) - 2f * zeta * omega * vx) * dt
                vy += (-omega * omega * (y - targetY) - 2f * zeta * omega * vy) * dt
                val lim = maxPx * 1.4f
                sloshX.floatValue = (x + vx * dt).coerceIn(-lim, lim)
                sloshY.floatValue = (y + vy * dt).coerceIn(-lim, lim)
                val g = touchGlow.floatValue
                // Light comes up quickly under a finger and fades slower, like iOS glass.
                touchGlow.floatValue = g + (glowTarget - g) * (1f - exp(-dt * if (glowTarget > g) 16f else 5f))
                val speed = hypot(vx, vy) / (900f * density)
                energy.floatValue = (maxOf(speed, touchGlow.floatValue * 0.6f)).coerceIn(0f, 1f)
                val settled = abs(sloshX.floatValue - targetX) < 0.2f && abs(sloshY.floatValue - targetY) < 0.2f &&
                    abs(vx) < 2f && abs(vy) < 2f && abs(touchGlow.floatValue - glowTarget) < 0.01f
                if (settled) {
                    sloshX.floatValue = targetX; sloshY.floatValue = targetY; vx = 0f; vy = 0f
                    touchGlow.floatValue = glowTarget; energy.floatValue = 0f
                    if (glowTarget == 0f) touchX.floatValue = -1e4f
                    break
                }
            }
        }
    }
}

val LocalLiquid = compositionLocalOf<LiquidField?> { null }

/**
 * A layer that floats in the liquid: it drifts by the shared slosh times [depth] (negative = moves
 * the other way, like the wallpaper behind the glass). Draw-phase only.
 */
fun Modifier.liquidDrift(depth: Float): Modifier = composed {
    val field = LocalLiquid.current ?: return@composed Modifier
    Modifier.graphicsLayer {
        translationX = field.sloshX.floatValue * depth
        translationY = field.sloshY.floatValue * depth
    }
}

/**
 * Liquid-glass touch response for a surface: it swells with a gel bounce when pressed, stretches
 * toward the finger as it drags (rubber-banded), and springs back with a wobble on release. It
 * only watches the pointer (never consumes it), so the surface's own taps and drags still work.
 */
fun Modifier.liquidPress(swell: Float = 1f, drift: Float = 0f, stretch: Float = 1f, cancelOnDrag: Boolean = false): Modifier = composed {
    val field = LocalLiquid.current ?: return@composed Modifier
    val scope = rememberCoroutineScope()
    val scale = remember { Animatable(1f) }
    val pull = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    Modifier
        .pointerInput(Unit) {
            val reach = 14f * density * stretch
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val grow = 0.035f * swell * (0.4f + field.amount)
                scope.launch { scale.animateTo(1f + grow, spring(dampingRatio = 0.5f, stiffness = 420f)) }
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) break
                    val d = ch.position - down.position
                    val len = sqrt(d.x * d.x + d.y * d.y)
                    // In a scrolling list a drag is a scroll, not a stretch: let the surface go.
                    if (cancelOnDrag && len > viewConfiguration.touchSlop) break
                    if (reach <= 0f) continue
                    // Rubber band: follows the finger at first, then resists.
                    val k = if (len < 0.5f) 0f else reach * tanh(len / (reach * 6f)) / len
                    scope.launch { pull.animateTo(Offset(d.x * k, d.y * k), spring(dampingRatio = 0.8f, stiffness = 900f)) }
                }
                scope.launch { scale.animateTo(1f, spring(dampingRatio = 0.38f, stiffness = 260f)) }
                scope.launch { pull.animateTo(Offset.Zero, spring(dampingRatio = 0.36f, stiffness = 240f)) }
            }
        }
        .graphicsLayer {
            val p = pull.value
            val s = scale.value
            val w = size.width.coerceAtLeast(1f); val h = size.height.coerceAtLeast(1f)
            // Stretch along the pull, thin across it, like a droplet being drawn out.
            val sx = 1f + abs(p.x) / w * 0.9f - abs(p.y) / h * 0.25f
            val sy = 1f + abs(p.y) / h * 0.9f - abs(p.x) / w * 0.25f
            scaleX = s * sx; scaleY = s * sy
            translationX = p.x * 0.6f
            translationY = p.y * 0.6f
            if (drift != 0f) {
                translationX += field.sloshX.floatValue * drift
                translationY += field.sloshY.floatValue * drift
            }
        }
}
