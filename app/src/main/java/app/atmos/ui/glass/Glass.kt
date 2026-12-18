package app.atmos.ui.glass

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.atmos.core.color.AtmosPalette
import app.atmos.core.color.SceneLightMap
import app.atmos.core.color.SceneLightSample
import app.atmos.core.color.sceneGlassTint
import kotlin.math.roundToInt

val LocalPalette = compositionLocalOf { AtmosPalette.Default }

/**
 * The blurred copy of the Atmos wallpaper (1/8 size), aligned to the screen. Present only while the
 * Atmos live wallpaper is the system wallpaper; otherwise glass falls back to tint only.
 */
@Immutable
class Backdrop(val blur: ImageBitmap, val screenWidth: Int, val screenHeight: Int, val lightSide: Float, val lens: ImageBitmap = blur, val sceneLight: SceneLightMap? = null)

val LocalBackdrop = compositionLocalOf<Backdrop?> { null }

/** Thicker glass in bright light (outdoors), so text on it stays readable. 1 = normal. */
val LocalGlassBoost = compositionLocalOf { 1f }

/**
 * Atmos glass: the patch of the pre-blurred wallpaper that sits behind this element, a wallpaper-tinted
 * layer, a soft sheen from the side the scene's light comes from, and a hairline edge.
 *
 * Implemented as a Modifier.Node: no recomposition, no state objects, nothing allocated per frame.
 * Moving (scrolling, sliding drawers) only re-draws the one bitmap patch.
 */
fun Modifier.glass(shape: Shape, emphasis: Float = 1f, backdropFilter: ColorFilter? = null, backing: Color? = null, classic: Boolean = false): Modifier =
    this.clip(shape).then(GlassElement(shape, emphasis, backdropFilter, backing, classic))

private data class GlassElement(val shape: Shape, val emphasis: Float, val backdropFilter: ColorFilter?, val backing: Color?, val classic: Boolean) : ModifierNodeElement<GlassNode>() {
    override fun create() = GlassNode(shape, emphasis, backdropFilter, backing, classic)
    override fun update(node: GlassNode) {
        if (node.shape != shape || node.emphasis != emphasis || node.backdropFilter != backdropFilter || node.backing != backing || node.classic != classic) {
            node.classic = classic
            node.shape = shape
            node.emphasis = emphasis
            node.backdropFilter = backdropFilter
            node.backing = backing
            node.cacheKey = null
            node.invalidateDraw()
        }
    }
}

private class GlassNode(var shape: Shape, var emphasis: Float, var backdropFilter: ColorFilter?, var backing: Color?, var classic: Boolean) :
    Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode, CompositionLocalConsumerModifierNode {

    private var originX = 0f
    private var originY = 0f
    var cacheKey: Any? = null
    private var outline: androidx.compose.ui.graphics.Outline? = null
    private var tint = Color.Transparent
    private var sheen: Brush? = null
    private var edge: Brush? = null
    private var edgePx = 1f
    private var frostKey: Any? = null
    private var frostTint = Color.Transparent
    private var frostAmount = 0.5f
    private var localKey: Any? = null
    private var regional: SceneLightSample? = null
    private var regionalTint = Color.Unspecified
    private var regionalSpec: GlassSpec? = null

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val p = coordinates.positionInWindow()
        if (p.x != originX || p.y != originY) {
            originX = p.x; originY = p.y
            if (currentValueOf(LocalBackdrop) != null) invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val palette = currentValueOf(LocalPalette)
        val backdrop = currentValueOf(LocalBackdrop)
        val boost = currentValueOf(LocalGlassBoost)
        val spec = currentValueOf(LocalGlassSpec)
        val local = backdrop?.sceneLight
        val bucket = if (local != null) listOf(local, (originX / 24f).toInt(), (originY / 24f).toInt(), size, palette, backing, spec) else null
        if (bucket != localKey) {
            localKey = bucket
            regional = if (backdrop != null && local != null) local.sample(
                (originX + size.width * 0.5f) / backdrop.screenWidth.coerceAtLeast(1),
                (originY + size.height * 0.5f) / backdrop.screenHeight.coerceAtLeast(1),
            ) else null
            regionalTint = regional?.let { sceneGlassTint(backing ?: palette.glassTint, it, guarded = backing != null) } ?: Color.Unspecified
            regionalSpec = regional?.let {
                spec.copy(blur = (spec.blur + (it.detail - 0.26f) * 0.20f).coerceIn(0f, 1f))
            }
        }
        val key = listOf(size, palette, backdrop != null, boost, layoutDirection, regional?.light ?: backdrop?.lightSide)
        if (key != cacheKey) {
            cacheKey = key
            outline = shape.createOutline(size, layoutDirection, this)
            val light = regional?.light ?: backdrop?.lightSide ?: 0f
            val tintAlpha = palette.glassTint.alpha * emphasis * boost * (if (backdrop != null) 0.62f else 1f)
            tint = palette.glassTint.copy(alpha = tintAlpha.coerceIn(0f, 1f))
            sheen = Brush.linearGradient(
                0f to Color.White.copy(alpha = (if (palette.isLight) 0.18f else 0.10f) * emphasis),
                0.5f to Color.Transparent,
                start = Offset(if (light > 0.2f) size.width else if (light < -0.2f) 0f else size.width / 2, 0f),
                end = Offset(size.width / 2, size.height),
            )
            edge = Brush.verticalGradient(
                0f to palette.glassEdge.copy(alpha = palette.glassEdge.alpha * emphasis),
                1f to palette.glassEdge.copy(alpha = palette.glassEdge.alpha * 0.25f * emphasis),
            )
            edgePx = 0.8.dp.toPx() * 2f // stroke is centered on the clipped edge: half of it shows
        }
        // The shared frosted material (Android 13+): same blur, light and grain as every other pane.
        if (backdrop != null && !classic && backdropFilter == null) {
            val o = outline
            val radii = when (o) {
                is androidx.compose.ui.graphics.Outline.Rounded -> o.roundRect.topLeftCornerRadius.x to o.roundRect.bottomLeftCornerRadius.x
                is androidx.compose.ui.graphics.Outline.Rectangle -> 0f to 0f
                else -> null
            }
            if (radii != null) {
                val frostSpec = regionalSpec ?: spec
                val frostBucket = listOf((originX / 24f).toInt(), (originY / 24f).toInt(), size, backdrop, frostSpec, palette, emphasis, backing, boost)
                if (frostBucket != frostKey) {
                    frostKey = frostBucket
                    val t = if (regionalTint != Color.Unspecified) regionalTint else backing ?: palette.glassTint
                    val tl = 0.2126f * t.red + 0.7152f * t.green + 0.0722f * t.blue
                    frostTint = t.copy(alpha = 1f)
                    frostAmount = autoTint(frostSpec, palette.isLight, tl, FrostProgram.behind(backdrop, originX, originY, size.width, size.height), emphasis * boost)
                }
                if (drawFrost(backdrop, frostSpec, originX, originY, radii.first, radii.second, frostTint, frostAmount, palette.isLight,
                        field = currentValueOf(LocalLiquid), lightDirection = regional?.light ?: backdrop.lightSide)) {
                    drawContent()
                    return
                }
            }
        }
        if (backdrop != null) {
            val sx = backdrop.blur.width.toFloat() / backdrop.screenWidth
            val sy = backdrop.blur.height.toFloat() / backdrop.screenHeight
            val srcX = (originX * sx).roundToInt().coerceIn(0, backdrop.blur.width - 1)
            val srcY = (originY * sy).roundToInt().coerceIn(0, backdrop.blur.height - 1)
            val srcW = (size.width * sx).roundToInt().coerceIn(1, backdrop.blur.width - srcX)
            val srcH = (size.height * sy).roundToInt().coerceIn(1, backdrop.blur.height - srcY)
            drawImage(
                backdrop.blur, srcOffset = IntOffset(srcX, srcY), srcSize = IntSize(srcW, srcH),
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                alpha = (0.92f * emphasis).coerceAtMost(1f), filterQuality = FilterQuality.Low, colorFilter = backdropFilter,
            )
        }
        drawRect(if (regionalTint == Color.Unspecified) backing ?: tint else regionalTint.copy(alpha = backing?.alpha ?: tint.alpha))
        sheen?.let { drawRect(it) }
        drawContent()
        val o = outline; val e = edge
        if (o != null && e != null) drawOutline(o, e, style = Stroke(edgePx))
    }
}
