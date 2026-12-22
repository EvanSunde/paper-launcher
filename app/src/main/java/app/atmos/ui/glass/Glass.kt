package app.atmos.ui.glass

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.atmos.core.color.AtmosPalette
import kotlin.math.roundToInt

val LocalPalette = compositionLocalOf { AtmosPalette.Default }

/**
 * The blurred copy of the Atmos wallpaper (1/8 size), aligned to the screen. Present only while the
 * Atmos live wallpaper is the system wallpaper; otherwise glass falls back to tint only.
 */
@Immutable
class Backdrop(
    val blur: ImageBitmap, val screenWidth: Int, val screenHeight: Int, val lightSide: Float,
    val lens: ImageBitmap = blur,
    /** Extra glass softness, prefiltered at blur resolution. Lenses and contrast still use the original. */
    val frost: ImageBitmap = blur,
)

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
            node.invalidateStyle()
            node.invalidateDraw()
        }
    }
}

private class GlassNode(var shape: Shape, var emphasis: Float, var backdropFilter: ColorFilter?, var backing: Color?, var classic: Boolean) :
    Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode, CompositionLocalConsumerModifierNode {

    private var originX = 0f
    private var originY = 0f
    // Compare fields directly so a cache hit creates no lists, boxed coordinates or radii.
    private var styleSize = Size.Unspecified
    private var stylePalette: AtmosPalette? = null
    private var hasBackdrop = false
    private var styleBoost = 0f
    private var direction: LayoutDirection? = null
    private var outline: Outline? = null
    private var tint = Color.Transparent
    private var sheen: Brush? = null
    private var edge: Brush? = null
    private var stroke = Stroke(1f)
    // Tint sampling has its own invalidation rules, independent of edge and sheen changes.
    private var frostSize = Size.Unspecified
    private var frostPalette: AtmosPalette? = null
    private var frostEmphasis = 0f
    private var frostBacking: Color? = null
    private var frostBackdrop: Backdrop? = null
    private var frostSpec: GlassSpec? = null
    private var frostX = 0
    private var frostY = 0
    private var frostTint = Color.Transparent
    private var frostAmount = 0.5f

    fun invalidateStyle() {
        stylePalette = null
    }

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
        if (size != styleSize || palette != stylePalette || (backdrop != null) != hasBackdrop ||
            boost != styleBoost || layoutDirection != direction
        ) {
            styleSize = size
            stylePalette = palette
            hasBackdrop = backdrop != null
            styleBoost = boost
            direction = layoutDirection
            outline = shape.createOutline(size, layoutDirection, this)
            val light = backdrop?.lightSide ?: 0f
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
            stroke = Stroke(0.8.dp.toPx() * 2f) // stroke is centered on the clipped edge: half of it shows
        }
        // The shared frosted material (Android 13+): same blur, light and grain as every other pane.
        if (backdrop != null && !classic && backdropFilter == null) {
            val o = outline
            if (o is Outline.Rounded || o is Outline.Rectangle) {
                val rect = (o as? Outline.Rounded)?.roundRect
                val top = rect?.topLeftCornerRadius?.x ?: 0f
                val bottom = rect?.bottomLeftCornerRadius?.x ?: 0f
                val spec = currentValueOf(LocalGlassSpec)
                val x = (originX / 24f).toInt()
                val y = (originY / 24f).toInt()
                if (x != frostX || y != frostY || size != frostSize || backdrop !== frostBackdrop ||
                    spec != frostSpec || palette != frostPalette || emphasis != frostEmphasis || backing != frostBacking
                ) {
                    frostSize = size
                    frostPalette = palette
                    frostEmphasis = emphasis
                    frostBacking = backing
                    frostX = x
                    frostY = y
                    frostBackdrop = backdrop
                    frostSpec = spec
                    val t = backing ?: palette.glassTint
                    val tl = 0.2126f * t.red + 0.7152f * t.green + 0.0722f * t.blue
                    frostTint = t.copy(alpha = 1f)
                    frostAmount = autoTint(spec, palette.isLight, tl, FrostProgram.behind(backdrop, originX, originY, size.width, size.height), emphasis * boost)
                }
                if (drawFrost(backdrop, spec, originX, originY, top, bottom, frostTint, frostAmount, palette.isLight,
                        field = currentValueOf(LocalLiquid))) {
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
        drawRect(backing ?: tint)
        sheen?.let { drawRect(it) }
        drawContent()
        val o = outline; val e = edge
        if (o != null && e != null) drawOutline(o, e, style = stroke)
    }
}
