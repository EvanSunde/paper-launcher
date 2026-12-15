package app.atmos.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import app.atmos.ui.glass.LocalPalette
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * A slim continuous slider: touch anywhere on it and slide. The thumb swells while held and springs
 * back on release. [ticks] are values that hold the thumb lightly (a tick, then it moves on).
 */
@Composable
fun GlassSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    ticks: FloatArray = FloatArray(0),
    onTick: () -> Unit = {},
    onChange: (Float) -> Unit,
) {
    val p = LocalPalette.current
    val change by rememberUpdatedState(onChange)
    val tick by rememberUpdatedState(onTick)
    val current by rememberUpdatedState(value)
    val held = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var lastTick by remember { mutableFloatStateOf(Float.NaN) }
    val span = range.endInclusive - range.start
    Canvas(
        modifier
            .height(32.dp)
            .pointerInput(range) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    scope.launch { held.animateTo(1f, spring(0.6f, 900f)) }
                    val w = size.width.toFloat()
                    // Relative drag from wherever you touched, so a tap doesn't jump the value.
                    var v = current
                    var lastX = down.position.x
                    down.consume()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        v = (v + (c.position.x - lastX) / w * span).coerceIn(range.start, range.endInclusive)
                        lastX = c.position.x
                        c.consume()
                        val near = ticks.firstOrNull { abs(it - v) < span * 0.025f }
                        if (near != null && near != lastTick) { lastTick = near; tick() }
                        if (near == null) lastTick = Float.NaN
                        change(near ?: v)
                    }
                    scope.launch { held.animateTo(0f, spring(0.55f, 600f)) }
                }
            },
    ) {
        val f = ((value - range.start) / span).coerceIn(0f, 1f)
        val track = 4.dp.toPx(); val cy = size.height / 2
        drawRoundRect(p.onGlass.copy(alpha = 0.16f), Offset(0f, cy - track / 2), Size(size.width, track), CornerRadius(track))
        drawRoundRect(p.accent.copy(alpha = 0.9f), Offset(0f, cy - track / 2), Size(size.width * f, track), CornerRadius(track))
        ticks.forEach { t ->
            val tx = (t - range.start) / span * size.width
            drawCircle(p.onGlass.copy(alpha = 0.5f), 2.dp.toPx(), Offset(tx, cy))
        }
        val r = (9f + 4f * held.value).dp.toPx()
        val x = (size.width * f).coerceIn(r, size.width - r)
        drawCircle(p.accent.copy(alpha = 0.18f * held.value), r + 8.dp.toPx(), Offset(x, cy))
        drawCircle(p.onGlass, r, Offset(x, cy))
    }
}
