package app.atmos.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch

/**
 * A short list you rearrange by holding an item and dragging it. The held item lifts (scales up, rides
 * above the others) and follows the finger; the others spring out of its way as it passes them. The new
 * order is reported once, on release.
 */
@Composable
fun <T : Any> ReorderColumn(
    items: List<T>,
    key: (T) -> Any,
    onReorder: (List<T>) -> Unit,
    modifier: Modifier = Modifier,
    spacing: Dp = 6.dp,
    onPickUp: () -> Unit = {},
    onPass: () -> Unit = {},
    content: @Composable (item: T, lifted: Boolean) -> Unit,
) {
    val order = remember { mutableStateListOf<T>() }
    var held by remember { mutableStateOf<Any?>(null) }
    if (held == null && order.map(key) != items.map(key)) { order.clear(); order.addAll(items) }
    val heights = remember { mutableStateMapOf<Any, Int>() }
    val shifts = remember { HashMap<Any, Animatable<Float, *>>() }
    var dragY by remember { mutableFloatStateOf(0f) }
    val lift = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val gap = with(LocalDensity.current) { spacing.toPx() }
    val report by rememberUpdatedState(onReorder)
    val pickUp by rememberUpdatedState(onPickUp)
    val pass by rememberUpdatedState(onPass)

    fun shiftOf(k: Any) = shifts.getOrPut(k) { Animatable(0f) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing)) {
        order.forEach { item ->
            val k = key(item)
            key(k) {
                val isHeld = held == k
                Box(
                    Modifier
                        .fillMaxWidth()
                        .zIndex(if (isHeld) 1f else 0f)
                        .onSizeChanged { heights[k] = it.height }
                        .graphicsLayer {
                            if (isHeld) {
                                translationY = dragY
                                val s = 1f + 0.035f * lift.value
                                scaleX = s; scaleY = s
                                shadowElevation = 18f * lift.value
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp)
                                clip = false
                            } else translationY = shiftOf(k).value
                        }
                        .pointerInput(k) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    held = k; dragY = 0f; pickUp()
                                    scope.launch { lift.animateTo(1f, spring(0.55f, 700f)) }
                                },
                                onDrag = { c, d ->
                                    c.consume()
                                    dragY += d.y
                                    val i = order.indexOfFirst { key(it) == k }
                                    val hMine = (heights[k] ?: 0) + gap
                                    // Passed the middle of a neighbour: swap, and let that neighbour spring over.
                                    if (dragY > 0 && i < order.lastIndex) {
                                        val nk = key(order[i + 1]); val hn = (heights[nk] ?: 0) + gap
                                        if (dragY > hn / 2f) {
                                            order.add(i + 1, order.removeAt(i)); dragY -= hn; pass()
                                            scope.launch { shiftOf(nk).snapTo(hMine); shiftOf(nk).animateTo(0f, spring(0.8f, 500f)) }
                                        }
                                    } else if (dragY < 0 && i > 0) {
                                        val pk = key(order[i - 1]); val hp = (heights[pk] ?: 0) + gap
                                        if (-dragY > hp / 2f) {
                                            order.add(i - 1, order.removeAt(i)); dragY += hp; pass()
                                            scope.launch { shiftOf(pk).snapTo(-hMine); shiftOf(pk).animateTo(0f, spring(0.8f, 500f)) }
                                        }
                                    }
                                },
                                onDragEnd = {
                                    report(order.toList())
                                    val from = dragY
                                    scope.launch {
                                        androidx.compose.animation.core.animate(from, 0f, animationSpec = spring(0.7f, 600f)) { v, _ -> dragY = v }
                                        held = null
                                    }
                                    scope.launch { lift.animateTo(0f, spring(0.7f, 500f)) }
                                },
                                onDragCancel = {
                                    scope.launch { lift.animateTo(0f); held = null; dragY = 0f }
                                },
                            )
                        },
                ) { content(item, isHeld) }
            }
        }
    }
}
