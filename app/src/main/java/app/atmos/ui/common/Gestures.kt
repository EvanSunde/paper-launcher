package app.atmos.ui.common

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.rememberCoroutineScope

/**
 * Tap to open; long-press opens a glide menu that follows the same finger, and lifting on an item runs it.
 * [onPress] reports touch-down/up so the icon can react instantly.
 */
fun Modifier.glideTarget(
    key: Any,
    menu: GlideMenuState,
    onPress: (Boolean) -> Unit,
    onTap: (bounds: Rect) -> Unit,
    onLongPress: (bounds: Rect) -> Unit,
): Modifier = composed {
    // Resolve the current transform only for the tapped icon, never for every row on scroll.
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
    fun bounds() = placed[0]?.takeIf { it.isAttached }?.boundsInRoot()
    val tap by rememberUpdatedState(onTap)
    val long by rememberUpdatedState(onLongPress)
    val press by rememberUpdatedState(onPress)
    this
        .onPlaced { placed[0] = it }
        .pointerInput(key) {
            awaitEachGesture {
                val down = awaitFirstDown()
                press(true)
                val longPressed = try {
                    withTimeout(viewConfiguration.longPressTimeoutMillis) {
                        val up = waitForUpOrCancellation()
                        press(false)
                        if (up != null) { up.consume(); bounds()?.let(tap) }
                        false
                    }
                } catch (_: PointerEventTimeoutCancellationException) {
                    true
                }
                if (!longPressed) return@awaitEachGesture
                val bounds = bounds() ?: return@awaitEachGesture
                long(bounds)
                // The icon springs back out as the menu appears, instead of staying pressed while you glide.
                press(false)
                val origin = Offset(bounds.left, bounds.top)
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) { menu.release(); break }
                    menu.glideTo(origin + ch.position)
                    ch.consume()
                }
                press(false)
            }
        }
}

/**
 * A tap target that always runs the *latest* [onTap] (a captured, stale lambda is how a play button ends
 * up sending "pause" again), with an instant spring press-in and a slightly bouncy release.
 */
fun Modifier.pressable(onTap: () -> Unit, pressedScale: Float = 0.93f): Modifier = composed {
    val tap by rememberUpdatedState(onTap)
    val scale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    this
        .graphicsLayer { val v = scale.value; scaleX = v; scaleY = v }
        .pointerInput(Unit) {
            detectTapGestures(
                onPress = {
                    scope.launch { scale.animateTo(pressedScale, spring(stiffness = 1600f)) }
                    tryAwaitRelease()
                    scope.launch { scale.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 700f)) }
                },
                onTap = { tap() },
            )
        }
}
