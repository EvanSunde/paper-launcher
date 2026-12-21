package app.atmos.ui.station

import app.atmos.ui.common.pressable
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.composed
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.atmos.core.motion.LocalMotionScale
import app.atmos.core.motion.Springs
import app.atmos.ui.glass.LocalPalette
import app.atmos.ui.glass.glass
import app.atmos.ui.glass.liquidPress
import app.atmos.ui.theme.Flex
import kotlinx.coroutines.launch

/**
 * One Station tile: glass with a soft inner light, a small icon badge and title, and its content.
 * [tint] washes the card in a color (Needs you, Live, media), so what matters stands out at a glance.
 * Presses give a gentle spring; size changes animate.
 */
/** The bounded contrast backing belongs to readable islands, never to the entire screen. */
internal val LocalStationCardBacking = androidx.compose.runtime.staticCompositionLocalOf<Color?> { null }

@Composable
internal fun Modifier.stationSurface(shape: androidx.compose.ui.graphics.Shape): Modifier {
    val backing = LocalStationCardBacking.current
    return if (backing == null) glass(shape, emphasis = 1.3f)
    else glass(shape, emphasis = 0.85f, backing = backing)
}

@Composable
fun Tile(
    title: String,
    icon: ImageVector?,
    modifier: Modifier = Modifier,
    accent: Color? = null,
    tint: Color? = null,
    trailing: (@Composable () -> Unit)? = null,
    onTap: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalPalette.current
    val motion = LocalMotionScale.current
    val press = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val tap by androidx.compose.runtime.rememberUpdatedState(onTap)
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier
            .liquidPress(swell = 0.45f, drift = 0.2f, stretch = 0f, cancelOnDrag = true)
            .graphicsLayer { val s = 1f - 0.022f * press.value; scaleX = s; scaleY = s }
            .stationSurface(shape)
            .then(if (tint != null) Modifier.background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(tint.copy(alpha = 0.24f), tint.copy(alpha = 0.08f)))) else Modifier)
            .then(
                if (onTap != null) Modifier.pointerInput(Unit) {
                    detectTapGestures(
                        onPress = { scope.launch { press.animateTo(1f, Springs.Snappy.spec(motion)) }; tryAwaitRelease(); scope.launch { press.animateTo(0f, Springs.Fluid.spec(motion)) } },
                        onTap = { tap?.invoke() },
                    )
                } else Modifier,
            )
            .animateContentSize(Springs.Fluid.spec(motion))
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            icon?.let {
                Box(Modifier.size(26.dp).clip(CircleShape).background((accent ?: tint ?: palette.accent).copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Image(it, null, Modifier.size(14.dp), colorFilter = ColorFilter.tint(accent ?: tint ?: palette.accent))
                }
                Spacer(Modifier.width(9.dp))
            }
            Text(title, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 13.5.sp, color = palette.onGlassMuted), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            trailing?.invoke()
        }
        Spacer(Modifier.height(12.dp))
        content()
    }
}

/** A square half-width tile: one big figure, a ring or a line, and a label. */
@Composable
fun SmallTile(title: String, icon: ImageVector?, modifier: Modifier = Modifier, onTap: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    Tile(title, icon, modifier.heightIn(min = 156.dp), onTap = onTap, content = content)

/** A progress ring, drawn: [fraction] of a full turn, from the top. */
@Composable
fun Ring(fraction: Float, size: Dp = 54.dp, stroke: Dp = 6.dp, color: Color? = null, content: @Composable () -> Unit = {}) {
    val p = LocalPalette.current
    val c = color ?: p.accent
    val animated by androidx.compose.animation.core.animateFloatAsState(fraction.coerceIn(0f, 1f), Springs.Gentle.spec(), label = "ring")
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.size(size)) {
            val w = stroke.toPx()
            val inset = w / 2
            val arc = androidx.compose.ui.geometry.Size(this.size.width - w, this.size.height - w)
            drawArc(p.glassEdge.copy(alpha = 0.35f), 0f, 360f, false, androidx.compose.ui.geometry.Offset(inset, inset), arc, style = androidx.compose.ui.graphics.drawscope.Stroke(w))
            drawArc(c, -90f, 360f * animated, false, androidx.compose.ui.geometry.Offset(inset, inset), arc, style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
        content()
    }
}

@Composable
fun Big(text: String, size: TextUnit = 30.sp, color: Color? = null, weight: Int = 560) =
    Text(text, style = TextStyle(fontFamily = Flex.family(weight, 96f, 36f), fontSize = size, color = color ?: LocalPalette.current.onGlass), maxLines = 1)

@Composable
fun Body(text: String, muted: Boolean = false, lines: Int = 1, size: TextUnit = 14.sp, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Text(text, style = TextStyle(fontFamily = if (muted) Flex.ui else Flex.uiMedium, fontSize = size, color = if (muted) p.onGlassMuted else p.onGlass), maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

/** A small glass action button. */
@Composable
fun ActionChip(label: String, icon: ImageVector? = null, strong: Boolean = false, onTap: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .liquidPress(swell = 1.4f, stretch = 0.6f)
            .clip(RoundedCornerShape(50))
            .background(if (strong) p.accent.copy(alpha = 0.22f) else p.glassTint)
            .pressable(onTap)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { Image(it, null, Modifier.size(14.dp), colorFilter = ColorFilter.tint(if (strong) p.accent else p.onGlass)); Spacer(Modifier.width(5.dp)) }
        Text(label, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 12.5.sp, color = p.onGlass), maxLines = 1)
    }
}

@Composable
fun IconButton(icon: ImageVector, desc: String, size: Dp = 40.dp, tint: Color? = null, onTap: () -> Unit) {
    val p = LocalPalette.current
    Box(Modifier.size(size).liquidPress(swell = 1.6f, stretch = 0.6f).glass(CircleShape, emphasis = 1.1f).pressable(onTap), contentAlignment = Alignment.Center) {
        Image(icon, desc, Modifier.size(size * 0.46f), colorFilter = ColorFilter.tint(tint ?: p.onGlass))
    }
}

@Composable
fun Progress(fraction: Float, modifier: Modifier = Modifier, color: Color? = null) {
    val p = LocalPalette.current
    val f by androidx.compose.animation.core.animateFloatAsState(fraction.coerceIn(0f, 1f), androidx.compose.animation.core.tween(400, easing = androidx.compose.animation.core.LinearEasing), label = "progress")
    Box(modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(p.glassEdge.copy(alpha = 0.35f))) {
        Box(Modifier.fillMaxWidth(f).height(5.dp).clip(CircleShape).background(color ?: p.accent))
    }
}

/**
 * Station items: they slide in one after another as the Station opens, and ease back (a little smaller,
 * a little fainter) as they scroll up under the top edge. Position is read in the layer only.
 */
fun Modifier.stationItem(progress: () -> Float, index: Int): Modifier = composed {
    var y by remember { androidx.compose.runtime.mutableFloatStateOf(Float.MAX_VALUE) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val edge = with(density) { 96.dp.toPx() }
    val motion = LocalMotionScale.current > 0f
    val travel = with(density) { 32.dp.toPx() }
    this
        .onGloballyPositioned { y = it.positionInRoot().y }
        .graphicsLayer {
            if (!motion) return@graphicsLayer
            // Every row reaches full opacity before the spring settles, even deep in a long list.
            val start = 0.12f + index.coerceAtMost(6) * 0.045f
            val t = ((progress() - start) / 0.58f).coerceIn(0f, 1f)
            val e = 1f - (1f - t) * (1f - t) * (1f - t)
            val under = ((edge - y) / (edge * 2f)).coerceIn(0f, 1f)
            val s = 1f - 0.035f * under - 0.04f * (1f - e)
            scaleX = s; scaleY = s
            alpha = e * (1f - 0.35f * under)
            translationX = (1f - e) * travel
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
        }
}

@Composable
fun Dot(color: Color, size: Dp = 8.dp) = Box(Modifier.size(size).clip(CircleShape).background(color))

fun Modifier.half(): Modifier = this

val TileGap = Arrangement.spacedBy(10.dp)

fun duration(ms: Long): String {
    val m = (ms / 60_000).coerceAtLeast(0)
    return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"
}
