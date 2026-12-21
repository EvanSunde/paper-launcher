package app.atmos.ui.common

import app.atmos.ui.glass.LocalLiquid
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.atmos.ui.glass.FrostProgram
import app.atmos.core.color.AdaptiveInk
import app.atmos.wallpaper.WallpaperMapHub
import app.atmos.core.color.OkLch
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalWindowInfo
import app.atmos.ui.glass.Backdrop
import kotlin.math.roundToInt
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.atmos.data.AppEntry
import app.atmos.data.AtmosSettings
import app.atmos.data.clearDrawerLens
import app.atmos.data.GlowSource
import app.atmos.data.IconBaseStyle
import app.atmos.data.IconInkStyle
import app.atmos.data.IconCache
import app.atmos.data.IconStyle
import app.atmos.ui.glass.LocalBackdrop
import app.atmos.ui.glass.LocalPalette
import app.atmos.ui.glass.glass
import app.atmos.ui.theme.Flex

// Inside the drawer only. Its blurred panel and clear lenses share the same photo.
val LocalDrawerIconWallpaper = staticCompositionLocalOf<Backdrop?> { null }
val LocalDrawerWallpaperInk = staticCompositionLocalOf<Color?> { null }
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
    glassAmount: Float = 1f,
    baseStyle: IconBaseStyle? = null,
    inkStyle: IconInkStyle = IconInkStyle.Auto,
) {
    val cache = LocalIconCache.current
    val palette = LocalPalette.current
    val settings = LocalSettings.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val icon by produceState(cache.peek(app.key, px), app.key, px, settings.iconPack) { value = cache.get(app, px) }

    val mode = inkStyle
    val luminous = mode == IconInkStyle.Luminous
    val duotone = mode == IconInkStyle.Duotone
    val lowPower = LocalLowPower.current
    // Luminous icons are the light: their glow never drops below a clear, steady level.
    val glowAlpha = ((if (luminous) maxOf(0.62f, 0.30f * settings.glowIntensity + 0.3f) else 0.30f * settings.glowIntensity) + 0.35f * press).coerceIn(0f, 0.85f)
    // Duotone: two tones from the wallpaper, kept apart enough that the symbol still has shape.
    val tones = remember(palette.accent, palette.accentAlt) {
        val a = palette.accent; var b = palette.accentAlt
        if (kotlin.math.abs(a.luminance() - b.luminance()) < 0.18f) b = androidx.compose.ui.graphics.lerp(b, if (a.luminance() > 0.5f) Color.Black else Color.White, 0.5f)
        a to b
    }

    // The glow lives *inside* the icon's disc, like light coming from behind the glyph: a soft halo
    // shaped like the glyph itself, and a faint radial light in the disc. Nothing is drawn outside the
    // icon's bounds, so a parent clip can never cut it into a rectangle.
    val drawerWallpaper = LocalDrawerIconWallpaper.current
    val drawerInk = LocalDrawerWallpaperInk.current
    val wallpaper = drawerWallpaper ?: LocalBackdrop.current
    val base = baseStyle ?: if (glassAmount <= 0f) IconBaseStyle.None
        else if (drawerInk != null) IconBaseStyle.Lens else IconBaseStyle.Frosted
    val clearLens = drawerInk != null && clearDrawerLens(base, settings.drawerLensDarkBacking)
    val hasBase = base != IconBaseStyle.None && glassAmount > 0f
    val autoFrost = base == IconBaseStyle.Frosted && !onGlass && settings.iconStyle == IconStyle.Line &&
        (inkStyle == IconInkStyle.Auto || inkStyle == IconInkStyle.Wallpaper)
    val usePhoto = wallpaper != null && (base == IconBaseStyle.Lens || drawerWallpaper != null || autoFrost)
    // Icons over the photo itself (a clear lens, or a bare symbol) read the patch right behind them, so
    // ink and bead tone are chosen for *that* patch, not for the wallpaper as a whole.
    val resolvedInk = inkStyle.resolved(base)
    val followsPatch = wallpaper != null && !onGlass && (resolvedInk == IconInkStyle.Auto || resolvedInk == IconInkStyle.Wallpaper) &&
        (usePhoto || !hasBase)
    val coordinates = remember { mutableStateOf(Offset.Zero) }
    val window = LocalWindowInfo.current.containerSize
    val map by WallpaperMapHub.current.collectAsState()
    val polarity = remember(app.key) { IconTone.Memory() }
    val accentForInk = if (resolvedInk == IconInkStyle.Wallpaper) drawerInk ?: palette.accent else palette.accent
    val patch by remember(wallpaper, followsPatch, px, accentForInk, window, polarity) {
        derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) {
            if (!followsPatch || wallpaper == null) null else {
                val p = coordinates.value
                // The shared wallpaper map gives colour and texture too; the blurred frost grid is the fallback.
                val m = map
                val g = if (m != null && window.width > 0 && window.height > 0) {
                    val r = m.region(p.x / window.width, p.y / window.height, (p.x + px) / window.width, (p.y + px) / window.height)
                    AdaptiveInk.Ground(r.minLuma, r.luma, r.maxLuma, r.hue, r.chroma, r.busy)
                } else {
                    val (lo, mean, hi) = FrostProgram.behind(wallpaper, p.x, p.y, px.toFloat(), px.toFloat())
                    fun lin(v: Float) = Math.pow(v.toDouble(), 2.2).toFloat()
                    AdaptiveInk.Ground(lin(lo), lin(mean), lin(hi))
                }
                IconTone.resolve(g, accentForInk, polarity.light)
            }
        }
    }
    val track = if (usePhoto || followsPatch) Modifier.onGloballyPositioned { coordinates.value = it.positionInRoot() } else Modifier
    // Only a committed frame can affect the next polarity decision.
    val tone = patch
    androidx.compose.runtime.SideEffect { polarity.light = tone?.inkLight }
    val localColor = remember(tone, palette.glow) { tone?.glow() ?: palette.glow }
    val glowTarget = when (settings.glowSource) {
        GlowSource.App -> icon?.brand ?: palette.glow
        GlowSource.Wallpaper -> localColor
        GlowSource.Off -> if (luminous) palette.glow else null
    }
    val fadeMs = if (lowPower) 0 else 240
    val glowColor = if (lowPower || glowTarget == null) null else
        androidx.compose.animation.animateColorAsState(glowTarget, androidx.compose.animation.core.tween(fadeMs), label = "iconGlow").value
    // A light bead (white glass) carries dark ink, and the other way round.
    val beadLight = tone?.let { !it.inkLight } ?: palette.isLight
    val beadTint = if (usePhoto && hasBase) androidx.compose.animation.animateColorAsState(
        if (beadLight) Color.White else Color(0xFF0E1118), androidx.compose.animation.core.tween(fadeMs), label = "beadTint",
    ).value else Color.Transparent
    val frost = when {
        !hasBase -> track
        usePhoto && wallpaper != null -> {
            track.wallpaperIconBase(wallpaper, window, { coordinates.value }, beadTint, glowColor ?: localColor, glassAmount, base, clearLens, settings, LocalLiquid.current)
        }
        clearLens -> Modifier.clearLensRim(glassAmount)
        else -> Modifier.glass(CircleShape, emphasis = glassAmount * if (onGlass) 0.8f else 1f)
    }
    val inkTarget = when (resolvedInk) {
        IconInkStyle.White -> Color.White
        IconInkStyle.Black -> Color.Black
        IconInkStyle.Wallpaper -> tone?.ink() ?: drawerInk ?: palette.accent
        IconInkStyle.Auto -> if (onGlass) palette.onGlass else tone?.ink() ?: palette.accent
        IconInkStyle.Duotone -> Color.White
        IconInkStyle.Luminous -> androidx.compose.ui.graphics.lerp(Color.White, glowColor ?: palette.glow, 0.18f)
    }
    // Ink eases between the patches it passes over (scrolling, a new wallpaper) instead of snapping.
    val ink by androidx.compose.animation.animateColorAsState(inkTarget, androidx.compose.animation.core.tween(fadeMs), label = "iconInk")
    val duo = if (duotone) Modifier
        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(Brush.linearGradient(listOf(tones.first, tones.second), start = Offset.Zero, end = Offset(this.size.width, this.size.height)),
                blendMode = androidx.compose.ui.graphics.BlendMode.SrcIn)
        } else Modifier
    // Full-colour artwork in Duotone: its brightness is remapped onto the two tones.
    val fullFilter = when {
        duotone -> ColorFilter.colorMatrix(duotoneMatrix(tones.first, tones.second))
        luminous -> ColorFilter.colorMatrix(luminousMatrix())
        else -> null
    }
    // A narrow, cached contrast halo follows only the symbol, not the lens disc. This
    // keeps clear optics legible over bright and dark patches without hiding the photo.
    val support = if (tone != null) androidx.compose.animation.core.animateFloatAsState(
        tone.halo, androidx.compose.animation.core.tween(fadeMs), label = "iconSupport",
    ).value else 0f
    val contrastHalo = (inkStyle.isFixed || support > 0.01f) &&
        settings.iconStyle == IconStyle.Line && icon?.line != null
    val contrastColor = if (ink.luminance() >= 0.22f) Color.Black else Color.White
    val fullHasBase = hasBase && baseStyle != null
    val glow = Modifier.drawWithCache {
        val r = this.size.minDimension / 2f
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val light = if (icon != null && glowColor != null && glowAlpha > 0.01f) Brush.radialGradient(
            0f to glowColor.copy(alpha = glowAlpha * 0.55f), 0.55f to glowColor.copy(alpha = glowAlpha * 0.18f), 1f to Color.Transparent,
            center = c + Offset(0f, r * 0.12f), radius = r * 0.98f,
        ) else null
        val halo = icon?.halo
        val haloFilter = if (contrastHalo) ColorFilter.tint(contrastColor) else glowColor?.let { ColorFilter.tint(it) }
        val haloOpacity = if (contrastHalo) (if (inkStyle.isFixed) 0.60f else 0.85f * support) else (glowAlpha * 2.2f).coerceAtMost(1f)
        val haloSize = if (contrastHalo) (if (icon?.lineIsNative == true) 0.96f else 0.84f) else if (luminous) 1.0f else 0.90f
        onDrawBehind {
            if (light != null) drawCircle(light, radius = r * 0.98f, center = c)
            if (halo != null && haloFilter != null && haloOpacity > 0.01f) {
                val s = (r * 2f * haloSize).toInt()
                drawImage(
                    halo, dstOffset = androidx.compose.ui.unit.IntOffset((c.x - s / 2f).toInt(), (c.y - s / 2f).toInt()),
                    dstSize = androidx.compose.ui.unit.IntSize(s, s), alpha = haloOpacity, colorFilter = haloFilter,
                    filterQuality = FilterQuality.Low,
                )
            }
        }
    }

    // Diffusion: the glow breathes softly past the disc, like light through frosted glass. Drawn on the
    // outer box, outside the disc's clip.
    val spread = if (luminous) maxOf(settings.glowDiffusion, 0.7f).coerceIn(0f, 1f) else settings.glowDiffusion.coerceIn(0f, 1f)
    val bloom = Modifier.drawWithCache {
        val r = this.size.minDimension / 2f
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val outer = r * (1.05f + 0.45f * spread)
        val brush = if (spread > 0.02f && icon != null && glowColor != null && glowAlpha > 0.01f) Brush.radialGradient(
            0f to glowColor.copy(alpha = glowAlpha * 0.32f * spread), 0.62f to glowColor.copy(alpha = glowAlpha * 0.10f * spread),
            1f to Color.Transparent, center = c, radius = outer,
        ) else null
        onDrawBehind { if (brush != null) drawCircle(brush, radius = outer, center = c) }
    }
    Box(modifier = modifier.size(size).then(bloom), contentAlignment = Alignment.Center) {
        val i = icon ?: return@Box
        val line = i.line
        when {
            settings.iconStyle == IconStyle.Line && line != null -> Box(
                Modifier.size(size).then(frost).then(glow),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = line,
                    contentDescription = app.label,
                    modifier = Modifier.size(size * (if (i.lineIsNative) 0.96f else 0.84f) * settings.iconSymbolScale).then(duo),
                    colorFilter = ColorFilter.tint(ink),
                    filterQuality = FilterQuality.Medium,
                )
            }
            settings.iconStyle == IconStyle.Line -> Box(
                // No line source: the original icon sits inside the same glass disc so the set still reads as one family.
                Modifier.size(size).then(frost).then(glow),
                contentAlignment = Alignment.Center,
            ) {
                Image(bitmap = i.full, contentDescription = app.label, modifier = Modifier.size(size * (if (hasBase) 0.70f else 0.92f) * settings.iconSymbolScale), colorFilter = fullFilter, filterQuality = FilterQuality.Medium)
            }
            else -> Box(Modifier.size(size).then(if (fullHasBase) frost else Modifier).then(glow), contentAlignment = Alignment.Center) {
                Image(bitmap = i.full, contentDescription = app.label, modifier = Modifier.size(size * (if (fullHasBase) 0.74f else 0.92f) * settings.iconSymbolScale), colorFilter = fullFilter, filterQuality = FilterQuality.Medium)
            }
        }
    }
}

/** No wallpaper bitmap is available for arbitrary system wallpapers; keep an unfilled optical edge. */
private fun Modifier.clearLensRim(amount: Float): Modifier = drawWithCache {
    val strength = (amount / 1.25f).coerceIn(0f, 1f)
    val width = (size.minDimension * 0.048f).coerceAtLeast(1f)
    val edge = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f * strength),
        Color.Transparent, Color.White.copy(alpha = 0.21f * strength)))
    onDrawBehind { drawCircle(edge, radius = (size.minDimension - width) * 0.5f, style = Stroke(width)) }
}

/** Two texture samples of the actual patch behind this icon. Scroll updates coordinates, not composition. */
private fun Modifier.wallpaperIconBase(backdrop: Backdrop, screen: IntSize, position: () -> Offset,
    tint: Color, accent: Color, amount: Float, base: IconBaseStyle, clearLens: Boolean,
    settings: AtmosSettings = AtmosSettings(), liquid: app.atmos.ui.glass.LiquidField? = null): Modifier = clip(CircleShape).drawWithCache {
    val isLens = base == IconBaseStyle.Lens
    val wallpaper = if (isLens) backdrop.lens else backdrop.blur
    val radius = size.minDimension / 2f
    val strength = (amount / 1.25f).coerceIn(0f, 1f)
    val sx = wallpaper.width.toFloat() / screen.width.coerceAtLeast(1)
    val sy = wallpaper.height.toFloat() / screen.height.coerceAtLeast(1)
    val rim = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1))
    val innerD = (radius * 1.7f).roundToInt().coerceAtLeast(1)
    val inner = IntSize(innerD, innerD)
    val inset = IntOffset(((size.width - innerD) / 2).toInt(), ((size.height - innerD) / 2).toInt())
    val circle = Path().apply { addOval(Rect(center = Offset(size.width / 2, size.height / 2), radius = innerD / 2f)) }
    val rimStroke = Stroke(width = (radius * 0.105f).coerceAtLeast(1f))
    val rimLight = Brush.linearGradient(
        listOf(Color.White.copy(alpha = 0.66f * strength), accent.copy(alpha = 0.22f * strength),
            Color.Black.copy(alpha = 0.35f * strength)),
        start = Offset(size.width * (0.5f + 0.35f * backdrop.lightSide), 0f),
        end = Offset(size.width * (0.5f - 0.35f * backdrop.lightSide), size.height),
    )
    onDrawBehind {
        val pos = position()
        if (!pos.x.isFinite() || !pos.y.isFinite()) return@onDrawBehind
        fun sample(factor: Float, dx: Float, dy: Float, target: IntSize, offset: IntOffset) {
            val w = (size.width * factor * sx).roundToInt().coerceIn(1, wallpaper.width)
            val h = (size.height * factor * sy).roundToInt().coerceIn(1, wallpaper.height)
            val x = ((pos.x + size.width * (0.5f + dx)) * sx - w * 0.5f).roundToInt().coerceIn(0, wallpaper.width - w)
            val y = ((pos.y + size.height * (0.5f + dy)) * sy - h * 0.5f).roundToInt().coerceIn(0, wallpaper.height - h)
            drawImage(wallpaper, srcOffset = IntOffset(x, y), srcSize = IntSize(w, h),
                dstOffset = offset, dstSize = target, alpha = (strength * if (clearLens) 0.95f else 1.8f).coerceAtMost(1f), filterQuality = FilterQuality.Low)
        }
        // Android 13+: a real glass bead (IconLens). Older phones keep the two-sample lens below.
        if (isLens && with(IconLens) {
                // Auto contrast: each bead is tinted just enough that its symbol reads over what is behind it.
                val (lo, mean, hi) = FrostProgram.behind(backdrop, pos.x, pos.y, size.width, size.height)
                val tl = 0.2126f * tint.red + 0.7152f * tint.green + 0.0722f * tint.blue
                val need = if (tl < 0.5f) { val bg = hi * 0.5f + mean * 0.5f; (bg - 0.34f) / (bg - tl).coerceAtLeast(0.05f) }
                    else { val bg = lo * 0.5f + mean * 0.5f; (0.74f - bg) / (tl - bg).coerceAtLeast(0.05f) }
                val tintAmount = maxOf(settings.lensTint * (if (clearLens) 0.45f else 1f) * (0.7f + 0.3f * strength), need.coerceIn(0f, 0.82f))
                drawBead(backdrop, pos.x, pos.y, screen.width, screen.height, settings.lensRefraction * (0.5f + 0.5f * strength),
                    settings.lensFrost, settings.lensRim, tint, tintAmount, liquid)
            }) return@onDrawBehind
        if (isLens) {
            // At the rounded shoulder the sample broadens and turns inward. The center magnifies.
            withTransform({ scale(-1f, 1f, center) }) {
                sample(1f + 0.38f * strength, -backdrop.lightSide * strength * 0.15f, -0.16f * strength, rim, IntOffset.Zero)
            }
            clipPath(circle) {
                sample(1f - 0.46f * strength, backdrop.lightSide * strength * 0.10f, 0.12f * strength, inner, inset)
            }
            if (!clearLens) drawCircle(tint.copy(alpha = (0.78f - strength * 0.20f) * (strength * 1.8f).coerceAtMost(1f)), radius = radius)
            drawCircle(rimLight, radius = radius - rimStroke.width / 2f, style = rimStroke)
        } else {
            sample(1f, 0f, 0f, rim, IntOffset.Zero)
            drawCircle(tint.copy(alpha = 0.46f * strength), radius = radius)
            drawCircle(accent.copy(alpha = 0.24f * strength), radius = radius - rimStroke.width / 4f,
                style = Stroke(rimStroke.width / 2f))
        }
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
    glassAmount: Float = 1f,
    baseStyle: IconBaseStyle? = null,
    inkStyle: IconInkStyle = IconInkStyle.Auto,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        AppIconView(app, iconSize, press = press, onGlass = onGlass, glassAmount = glassAmount, baseStyle = baseStyle, inkStyle = inkStyle)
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

/** Brightness → a blend of two colours: dark parts take [dark], light parts [light]. Alpha is kept. */
internal fun duotoneMatrix(dark: Color, light: Color): androidx.compose.ui.graphics.ColorMatrix {
    val lr = 0.2126f; val lg = 0.7152f; val lb = 0.0722f
    fun row(d: Float, l: Float) = floatArrayOf((l - d) * lr, (l - d) * lg, (l - d) * lb, 0f, d * 255f)
    return androidx.compose.ui.graphics.ColorMatrix(
        row(dark.red, light.red) + row(dark.green, light.green) + row(dark.blue, light.blue) + floatArrayOf(0f, 0f, 0f, 1f, 0f),
    )
}

/** Luminous: colour washed toward white light, lifted, so the artwork reads as glowing. */
internal fun luminousMatrix(): androidx.compose.ui.graphics.ColorMatrix {
    val k = 0.45f // saturation kept
    val lr = 0.2126f * (1 - k); val lg = 0.7152f * (1 - k); val lb = 0.0722f * (1 - k)
    val gain = 1.15f; val lift = 40f
    return androidx.compose.ui.graphics.ColorMatrix(floatArrayOf(
        (lr + k) * gain, lg * gain, lb * gain, 0f, lift,
        lr * gain, (lg + k) * gain, lb * gain, 0f, lift,
        lr * gain, lg * gain, (lb + k) * gain, 0f, lift,
        0f, 0f, 0f, 1f, 0f,
    ))
}


/**
 * The ink for one icon, from the patch right behind it (see [AdaptiveInk]): lightness, colour and halo all
 * continuous, polarity kept steady in the dead zone by [Memory]. Quantized to small steps, so an icon
 * recomposes only when its answer visibly changes, not on every pixel of a scroll.
 */
@androidx.compose.runtime.Immutable
internal data class IconTone(
    val inkLight: Boolean, val lightness: Float, val hue: Float, val chroma: Float, val halo: Float,
    val glowHue: Float, val glowChroma: Float,
) {
    fun ink(): Color = OkLch(lightness.toDouble(), chroma.toDouble(), hue.toDouble()).toColor()
    /** A light from the patch's own colour, bright enough to glow on either ground. */
    fun glow(): Color = OkLch(0.80, maxOf(glowChroma, 0.07f).toDouble(), glowHue.toDouble()).toColor()

    /** The last polarity, so a near-tie keeps its side. */
    class Memory { var light: Boolean? = null }

    companion object {
        fun of(g: AdaptiveInk.Ground, accent: Color, memory: Memory): IconTone =
            resolve(g, accent, memory.light).also { memory.light = it.inkLight }

        fun resolve(g: AdaptiveInk.Ground, accent: Color, previous: Boolean?): IconTone {
            val a = OkLch.from(accent)
            val ink = AdaptiveInk.choose(g, a.h.toFloat(), a.c.toFloat(), previous = previous)
            fun q(v: Float, step: Float) = (v / step).let { kotlin.math.round(it) } * step
            val glowHue = ink.hue
            return IconTone(ink.light, q(ink.lightness, 0.02f), q(ink.hue, 6f), q(ink.chroma, 0.01f), q(ink.halo, 0.1f),
                q(glowHue, 8f), q(maxOf(g.chroma, a.c.toFloat()) * 1.3f, 0.02f).coerceAtMost(0.16f))
        }
    }
}
