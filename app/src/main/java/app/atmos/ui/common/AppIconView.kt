package app.atmos.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import app.atmos.ui.glass.LocalBackdrop
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.atmos.data.AppEntry
import app.atmos.data.AtmosSettings
import app.atmos.data.GlowSource
import app.atmos.data.IconCache
import app.atmos.data.IconStyle
import app.atmos.ui.glass.LocalPalette
import app.atmos.ui.glass.glass
import app.atmos.ui.theme.Flex

val LocalIconCache = staticCompositionLocalOf<IconCache> { error("IconCache not provided") }
val LocalSettings = staticCompositionLocalOf { AtmosSettings() }
/** Battery saver or low battery: decorative effects (glow, tilt) switch off. */
val LocalLowPower = androidx.compose.runtime.compositionLocalOf { false }

/**
 * One app icon in Atmos style: a line drawing tinted with the wallpaper accent on a glass disc,
 * with an optional glow in the wallpaper's or the app's own color.
 *
 * [press] (0..1) brightens the glow; callers animate it with a spring.
 */
@Composable
fun AppIconView(
    app: AppEntry,
    size: Dp,
    modifier: Modifier = Modifier,
    press: Float = 0f,
    onGlass: Boolean = false,
    reflection: Float = 0f,
) {
    val cache = LocalIconCache.current
    val palette = LocalPalette.current
    val settings = LocalSettings.current
    val amount = if (reflection.isFinite()) reflection.coerceIn(0f, 1f) else 0f
    val lightFromRight = amount > 0f && (LocalBackdrop.current?.lightSide ?: 0f) > 0.12f
    val optics = remember(amount, palette.accent, lightFromRight) {
        if (amount > 0f) Modifier.iconLens(palette.accent, amount, lightFromRight) else Modifier
    }
    val px = with(LocalDensity.current) { size.roundToPx() }
    val icon by produceState(cache.peek(app.key, px), app.key, px) { value = cache.get(app, px) }

    val glowColor = if (LocalLowPower.current) null else when (settings.glowSource) {
        GlowSource.Wallpaper -> palette.glow
        GlowSource.App -> icon?.brand ?: palette.glow
        GlowSource.Off -> null
    }
    val glowAlpha = (0.30f * settings.glowIntensity + 0.35f * press).coerceIn(0f, 0.8f)

    // The glow lives *inside* the icon's disc, like light coming from behind the glyph: a soft halo
    // shaped like the glyph itself, and a faint radial light in the disc. Nothing is drawn outside the
    // icon's bounds, so a parent clip can never cut it into a rectangle.
    val glow = Modifier.drawWithCache {
        val r = this.size.minDimension / 2f
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val light = if (icon != null && glowColor != null && glowAlpha > 0.01f) Brush.radialGradient(
            0f to glowColor.copy(alpha = glowAlpha * 0.55f), 0.55f to glowColor.copy(alpha = glowAlpha * 0.18f), 1f to Color.Transparent,
            center = c + Offset(0f, r * 0.12f), radius = r * 0.98f,
        ) else null
        val halo = icon?.halo
        val haloFilter = glowColor?.let { ColorFilter.tint(it) }
        onDrawBehind {
            if (light != null) drawCircle(light, radius = r * 0.98f, center = c)
            if (halo != null && haloFilter != null && glowAlpha > 0.01f) {
                val s = (r * 2f * 0.9f).toInt()
                drawImage(
                    halo, dstOffset = androidx.compose.ui.unit.IntOffset((c.x - s / 2f).toInt(), (c.y - s / 2f).toInt()),
                    dstSize = androidx.compose.ui.unit.IntSize(s, s), alpha = (glowAlpha * 2.2f).coerceAtMost(1f), colorFilter = haloFilter,
                    filterQuality = FilterQuality.Low,
                )
            }
        }
    }

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        val i = icon ?: return@Box
        val line = i.line
        when {
            settings.iconStyle == IconStyle.Line && line != null -> Box(
                Modifier.size(size).glass(CircleShape, emphasis = if (onGlass) 0.8f else 1f).then(glow).then(optics),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = line,
                    contentDescription = app.label,
                    modifier = Modifier.size(size * (if (i.lineIsNative) 0.96f else 0.84f)),
                    colorFilter = ColorFilter.tint(if (onGlass) palette.onGlass else palette.accent),
                    filterQuality = FilterQuality.Medium,
                )
            }
            settings.iconStyle == IconStyle.Line -> Box(
                // No line source: the original icon sits inside the same glass disc so the set still reads as one family.
                Modifier.size(size).glass(CircleShape, emphasis = if (onGlass) 0.8f else 1f).then(glow).then(optics),
                contentAlignment = Alignment.Center,
            ) {
                Image(bitmap = i.full, contentDescription = app.label, modifier = Modifier.size(size * 0.70f), filterQuality = FilterQuality.Medium)
            }
            else -> Box(
                Modifier.size(size)
                    .then(if (amount > 0f) Modifier.glass(CircleShape, emphasis = 0.48f * amount) else Modifier)
                    .then(glow).then(optics),
                contentAlignment = Alignment.Center,
            ) {
                // Keep the original artwork legible: the material lives underneath, never on top of the logo.
                Image(bitmap = i.full, contentDescription = app.label, modifier = Modifier.size(size * 0.92f), filterQuality = FilterQuality.Medium)
            }
        }
    }
}

/**
 * A curved specular crest inside the existing frosted disc. The drawable geometry is cached by
 * size/light, with no per-icon blur, extra backdrop capture, offscreen layer, or animation.
 * Composited behind the glyph so it doesn't wash out dark or detailed artwork.
 */
private fun Modifier.iconLens(color: Color, strength: Float, lightFromRight: Boolean) = drawWithCache {
    val diameter = size.minDimension
    val radius = diameter * 0.48f
    val cx = size.width * 0.5f
    val cy = size.height * 0.5f
    val left = cx - radius
    val top = cy - radius
    fun x(t: Float) = left + 2f * radius * (if (lightFromRight) 1f - t else t)
    fun y(t: Float) = top + 2f * radius * t
    val light = Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.31f * strength),
        0.58f to Color.White.copy(alpha = 0.11f * strength),
        1f to Color.Transparent,
        startY = y(0.09f), endY = y(0.57f),
    )
    val base = Brush.verticalGradient(
        0f to Color.Transparent,
        0.52f to Color.Black.copy(alpha = 0.09f * strength),
        0.88f to color.copy(alpha = 0.16f * strength),
        1f to Color.Black.copy(alpha = 0.15f * strength),
        startY = top, endY = cy + radius,
    )
    val crest = Path().apply {
        moveTo(x(0.13f), y(0.40f))
        cubicTo(x(0.21f), y(0.08f), x(0.63f), y(0.01f), x(0.81f), y(0.26f))
        cubicTo(x(0.61f), y(0.18f), x(0.40f), y(0.53f), x(0.13f), y(0.40f))
        close()
    }
    val rim = Stroke(width = (diameter * 0.017f).coerceAtLeast(0.8f))
    val oval = Size(2f * radius, 2f * radius)
    onDrawBehind {
        drawCircle(base, radius = radius)
        drawPath(crest, light)
        drawArc(Color.White.copy(alpha = 0.56f * strength), if (lightFromRight) 285f else 187f, 68f, false,
            topLeft = Offset(left, top), size = oval, style = rim)
        drawArc(color.copy(alpha = 0.38f * strength), if (lightFromRight) 56f else 31f, 86f, false,
            topLeft = Offset(left, top), size = oval, style = rim)
    }
}

@Composable
fun AppTile(
    app: AppEntry,
    iconSize: Dp,
    showLabel: Boolean,
    labelColor: Color,
    modifier: Modifier = Modifier,
    press: Float = 0f,
    onGlass: Boolean = false,
    reflection: Float = 0f,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        AppIconView(app, iconSize, press = press, onGlass = onGlass, reflection = reflection)
        if (showLabel) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = app.label,
                style = TextStyle(fontFamily = Flex.label, fontSize = 11.5.sp, color = labelColor, textAlign = TextAlign.Center),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
