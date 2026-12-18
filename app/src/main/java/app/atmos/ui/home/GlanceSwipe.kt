package app.atmos.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import app.atmos.core.motion.Fling
import app.atmos.core.motion.LocalMotionScale
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/** Where a swipeable glance surface is: its offset across (and, for the card, down). Read only in draw. */
@Stable
internal class GlanceSwipeState {
    val x = Animatable(0f)
    val y = Animatable(0f)
}

/** Rules for a glance swipe, kept apart from pointer handling so they can be tested. */
internal object GlanceSwipe {
    /** Past this much of the surface's width (raw finger travel), letting go commits. */
    const val COMMIT_FRACTION = 0.38f
    /** A flick this fast (dp/s) in the direction of travel commits from any distance past the slop. */
    const val FLING_DP = 650f

    /** The surface follows the finger, then resists more the further it goes. */
    fun follow(raw: Float, width: Float): Float = Fling.rubberBand(raw, width * 1.6f, 1f)

    /**
     * Which way a released swipe goes: +1 right, -1 left, 0 springs back. A fast flick in the direction
     * of travel commits; past the threshold commits unless flicked back toward the start.
     */
    fun outcome(raw: Float, velocity: Float, commitAt: Float, flingAt: Float, slop: Float): Int = when {
        abs(velocity) > flingAt && abs(raw) > slop && sign(velocity) == sign(raw) -> sign(raw).toInt()
        abs(raw) >= commitAt && velocity * sign(raw) > -flingAt * 0.5f -> sign(raw).toInt()
        else -> 0
    }
}

/**
 * Swipe a glance surface (the line, its card, a chip) sideways to put it away: it follows the finger
 * with rubber-band resistance, tilts and fades a little, ticks once at the threshold, and on release
 * either flies off (then [onCommit], right = true) or springs back with a small bounce. With [onPullDown]
 * a downward drag pulls the surface (the card) down and, far or fast enough, calls it.
 *
 * Only a drag that is clearly sideways (or clearly down, with [onPullDown]) is taken; anything else is
 * left to the drawer, the shade and the Station on the root. [canClaim] can refuse a direction (a chip
 * row that can still scroll that way). Everything animates in the draw phase; at rest nothing runs.
 */
internal fun Modifier.glanceSwipe(
    state: GlanceSwipeState,
    enabled: Boolean,
    onCommit: (right: Boolean) -> Unit,
    onThreshold: () -> Unit,
    canClaim: (right: Boolean) -> Boolean = { true },
    onPullDown: (() -> Unit)? = null,
    slideIn: Boolean = true,
): Modifier = composed {
    val motion = LocalMotionScale.current
    val scope = rememberCoroutineScope()
    val commit by rememberUpdatedState(onCommit)
    val threshold by rememberUpdatedState(onThreshold)
    val claim by rememberUpdatedState(canClaim)
    val pull by rememberUpdatedState(onPullDown)
    val pullable = onPullDown != null
    val bounce = remember(motion) { spring<Float>(dampingRatio = 0.56f, stiffness = 420f * motion.coerceAtLeast(0.05f)) }
    val away = remember(motion) { spring<Float>(dampingRatio = 1f, stiffness = 520f * motion.coerceAtLeast(0.05f)) }
    this
        .pointerInput(enabled, pullable) {
            if (!enabled) return@pointerInput
            val slop = viewConfiguration.touchSlop
            val flingAt = GlanceSwipe.FLING_DP.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var total = Offset.Zero
                var mode = 0 // 1 = sideways, 2 = down
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                while (mode == 0) {
                    val ev = awaitPointerEvent()
                    if (ev.changes.count { it.pressed } > 1) return@awaitEachGesture
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                    if (!ch.pressed || ch.isConsumed) return@awaitEachGesture
                    total += ch.positionChange()
                    tracker.addPosition(ch.uptimeMillis, ch.position)
                    if (total.getDistance() < slop) continue
                    val sideways = abs(total.x) > abs(total.y) * 1.2f
                    mode = when {
                        sideways && claim(total.x > 0f) -> 1
                        pullable && !sideways && total.y > abs(total.x) -> 2
                        else -> return@awaitEachGesture
                    }
                    ch.consume()
                }
                val w = size.width.toFloat().coerceAtLeast(1f)
                val h = size.height.toFloat().coerceAtLeast(1f)
                val commitAt = (w * GlanceSwipe.COMMIT_FRACTION).coerceIn(44.dp.toPx(), 140.dp.toPx())
                val pullAt = 56.dp.toPx()
                // Grabbing a surface that is still springing back continues from where it is.
                var raw = if (mode == 1) state.x.value else state.y.value
                var past = false
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    tracker.addPosition(ch.uptimeMillis, ch.position)
                    if (!ch.pressed) break
                    val d = ch.positionChange()
                    ch.consume()
                    val over: Boolean
                    if (mode == 1) {
                        raw += d.x
                        val v = GlanceSwipe.follow(raw, w)
                        scope.launch { state.x.snapTo(v) }
                        over = abs(raw) >= commitAt
                    } else {
                        raw += d.y
                        val v = if (raw >= 0f) Fling.rubberBand(raw, h * 1.2f, 0.9f) else Fling.rubberBand(raw, 24.dp.toPx(), 0.4f)
                        scope.launch { state.y.snapTo(v) }
                        over = raw >= pullAt
                    }
                    if (over != past) { past = over; if (over) threshold() }
                }
                val vel = tracker.calculateVelocity()
                if (mode == 2) {
                    val go = raw >= pullAt || (vel.y > flingAt && raw > slop)
                    if (go) pull?.invoke()
                    scope.launch { if (motion <= 0f) state.y.snapTo(0f) else state.y.animateTo(0f, bounce, initialVelocity = vel.y) }
                    return@awaitEachGesture
                }
                var dir = GlanceSwipe.outcome(raw, vel.x, commitAt, flingAt, slop)
                if (dir != 0 && !claim(dir > 0)) dir = 0
                scope.launch {
                    if (dir == 0) {
                        if (motion <= 0f) state.x.snapTo(0f) else state.x.animateTo(0f, bounce, initialVelocity = vel.x)
                        return@launch
                    }
                    val target = dir * (w * 1.25f + 48.dp.toPx())
                    if (motion <= 0f) state.x.snapTo(target) else state.x.animateTo(target, away, initialVelocity = vel.x)
                    commit(dir > 0)
                    if (slideIn) {
                        // The next item arrives from the other side and settles.
                        state.x.snapTo(-dir * 28.dp.toPx())
                        if (motion <= 0f) state.x.snapTo(0f) else state.x.animateTo(0f, bounce)
                    }
                }
            }
        }
        .graphicsLayer {
            val x = state.x.value
            val y = state.y.value
            val w = size.width.coerceAtLeast(1f)
            val f = abs(x) / w
            translationX = x
            translationY = y
            rotationZ = (x / w * 6f).coerceIn(-8f, 8f)
            val s = 1f - 0.05f * f.coerceAtMost(1f) - 0.03f * (y / size.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
            scaleX = s; scaleY = s
            alpha = (1f - f * 0.95f).coerceIn(0f, 1f) * (1f - 0.35f * (y / (size.height.coerceAtLeast(1f) * 1.5f)).coerceIn(0f, 1f))
            transformOrigin = TransformOrigin(0.5f, 1f)
        }
}
