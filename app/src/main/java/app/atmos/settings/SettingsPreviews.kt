package app.atmos.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.atmos.core.color.AtmosPalette
import app.atmos.core.motion.Springs
import app.atmos.data.GlowSource
import app.atmos.data.IconBaseStyle
import app.atmos.data.IconInkStyle
import app.atmos.data.IconStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

/* ---------------------------------------------------------------------------------------------
 * Live previews for Settings. They approximate the launcher's materials with plain Compose drawing
 * so a change is visible right where it is made. Nothing animates unless asked; nothing allocates
 * per frame (the backdrop and grain images are built once per palette).
 * ------------------------------------------------------------------------------------------- */

/** The current wallpaper's colors, for the fallback backdrop and ink. */
internal val LocalPreviewPalette = compositionLocalOf { AtmosPalette.Default }
/** The Paper wallpaper picture when one is active, else null (a painted scene stands in). */
internal val LocalPreviewBackdrop = compositionLocalOf<ImageBitmap?> { null }

private val PreviewShape = RoundedCornerShape(20.dp)
private val LabelShadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 1f), 10f)

@Composable
private fun rememberBackdrop(): ImageBitmap {
    val photo = LocalPreviewBackdrop.current
    val palette = LocalPreviewPalette.current
    return photo ?: remember(palette) { paintedScene(palette) }
}

/** A small evening landscape in the wallpaper's colors: enough shapes and contrast for blur and glass to read. */
private fun paintedScene(p: AtmosPalette): ImageBitmap {
    val w = 360f; val h = 240f
    val image = ImageBitmap(w.toInt(), h.toInt())
    fun deep(c: Color, k: Float) = lerp(c, Color(0xFF070912), k)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(image), Size(w, h)) {
        drawRect(Brush.verticalGradient(listOf(deep(p.accentAlt, 0.62f), deep(lerp(p.accent, p.accentAlt, 0.35f), 0.25f), lerp(p.accent, Color(0xFFFFB98A), 0.45f))))
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFFE9C2), Color(0x00FFE9C2)), Offset(250f, 120f), 70f), 70f, Offset(250f, 120f))
        drawCircle(Color(0xFFFFF1D6), 17f, Offset(250f, 120f))
        val far = Path().apply { moveTo(0f, 150f); cubicTo(60f, 118f, 110f, 140f, 160f, 128f); cubicTo(220f, 112f, 290f, 150f, w, 132f); lineTo(w, h); lineTo(0f, h); close() }
        drawPath(far, deep(p.accentAlt, 0.35f))
        val near = Path().apply { moveTo(0f, 190f); cubicTo(80f, 160f, 150f, 200f, 220f, 182f); cubicTo(280f, 168f, 330f, 186f, w, 176f); lineTo(w, h); lineTo(0f, h); close() }
        drawPath(near, deep(p.accent, 0.72f))
        listOf(40f to 40f, 90f to 22f, 150f to 55f, 310f to 34f, 120f to 90f, 330f to 80f).forEach { (x, y) -> drawCircle(Color(0xCCFFFFFF), 1.6f, Offset(x, y)) }
    }
    return image
}

/** Fine monochrome noise, tiled for the grain of the glass. */
private val grainTile: ImageBitmap by lazy {
    val n = 64
    val rnd = java.util.Random(7)
    val px = IntArray(n * n) { val v = rnd.nextInt(256); android.graphics.Color.argb(rnd.nextInt(90), v, v, v) }
    android.graphics.Bitmap.createBitmap(px, n, n, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}

private fun saturation(s: Float) = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(s) })

/** Draws [image] center-cropped over the whole area, optionally zoomed. */
private fun DrawScope.drawCover(image: ImageBitmap, zoom: Float = 1f, filter: ColorFilter? = null) {
    val scale = max(size.width / image.width, size.height / image.height) * zoom
    val sw = (size.width / scale).roundToInt().coerceIn(1, image.width)
    val sh = (size.height / scale).roundToInt().coerceIn(1, image.height)
    val sx = ((image.width - sw) / 2).coerceAtLeast(0)
    val sy = ((image.height - sh) / 2).coerceAtLeast(0)
    drawImage(image, IntOffset(sx, sy), IntSize(sw, sh), IntOffset.Zero, IntSize(size.width.roundToInt(), size.height.roundToInt()), colorFilter = filter)
}

/** A rounded pane inset inside the full area; used to blur only the part of the picture behind the glass. */
private class PaneShape(val inset: Dp, val top: Dp, val radius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        Outline.Rounded(RoundRect(inset.toPx(), top.toPx(), size.width - inset.toPx(), size.height - inset.toPx(), CornerRadius(radius.toPx())))
    }
}

/** Glass parameters as the preview reads them (a draft while a slider is held). */
internal data class GlassLookPreview(
    val auto: Boolean, val darkness: Float, val clarity: Float, val blur: Float,
    val vibrancy: Float, val edgeLight: Float, val thickness: Float, val grain: Float,
)

/** A frosted pane over the wallpaper, with a clock, a line of text and a few icon beads. */
@Composable
internal fun GlassPreview(look: GlassLookPreview) {
    val image = rememberBackdrop()
    val palette = LocalPreviewPalette.current
    val inset = 14.dp; val top = 58.dp; val radius = 26.dp
    val pane = remember { PaneShape(inset, top, radius) }
    // Auto keeps text readable: darker when little picture should show through.
    val veil = if (look.auto) 0.62f - look.clarity * 0.42f else 0.08f + look.darkness * 0.72f
    Box(Modifier.fillMaxWidth().padding(14.dp).height(212.dp).clip(PreviewShape)
        .semantics { contentDescription = "Preview of the frosted glass" }) {
        Canvas(Modifier.matchParentSize()) { drawCover(image) }
        Canvas(Modifier.matchParentSize().blur(4.dp + 22.dp * look.blur, BlurredEdgeTreatment(pane))) {
            drawCover(image, 1.04f, saturation(0.55f + look.vibrancy * 1.1f))
        }
        Canvas(Modifier.matchParentSize()) {
            val l = inset.toPx(); val t = top.toPx(); val r = size.width - l; val b = size.height - l
            val rr = CornerRadius(radius.toPx())
            val paneSize = Size(r - l, b - t)
            drawRoundRect(Color.Black.copy(alpha = veil.coerceIn(0f, 0.9f)), Offset(l, t), paneSize, rr)
            if (look.grain > 0f) drawRoundRect(ShaderBrush(ImageShader(grainTile, TileMode.Repeated, TileMode.Repeated)), Offset(l, t), paneSize, rr,
                alpha = (look.grain * 0.9f).coerceIn(0f, 1f))
            // Thick edge: a soft bright band just inside the rim, wider with thickness.
            val band = 2.dp.toPx() + 9.dp.toPx() * look.thickness
            drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.10f + 0.16f * look.thickness), Color.Transparent,
                Color.White.copy(alpha = 0.05f + 0.10f * look.thickness)), t, b),
                Offset(l + band / 2, t + band / 2), Size(paneSize.width - band, paneSize.height - band), CornerRadius(rr.x - band / 2),
                style = Stroke(band))
            // Edge light: a hairline lit from the top left.
            if (look.edgeLight > 0f) drawRoundRect(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.95f * look.edgeLight), Color.White.copy(alpha = 0.06f),
                Color.White.copy(alpha = 0.45f * look.edgeLight)), Offset(l, t), Offset(r, b)), Offset(l, t), paneSize, rr, style = Stroke(1.4.dp.toPx()))
        }
        Column(Modifier.fillMaxSize().padding(start = inset + 18.dp, end = inset + 18.dp, top = top + 14.dp, bottom = inset + 14.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("9:41", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Light, lineHeight = 36.sp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.padding(bottom = 4.dp)) {
                    Text("Frosted glass", color = Color.White, style = MaterialTheme.typography.labelLarge)
                    Text("Text stays readable", color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsIcons.samples.take(4).forEach { icon ->
                    Box(Modifier.size(34.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.13f))
                        .border(1.dp, Color.White.copy(alpha = 0.10f + 0.3f * look.edgeLight), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(icon, null, Modifier.size(18.dp), tint = lerp(palette.accent, Color.White, 0.55f))
                    }
                }
            }
        }
    }
}

/** What happens to the wallpaper behind the drawer: blur, dim and zoom, with a sheet rising over it. */
@Composable
internal fun BackgroundPreview(blur: Float, dim: Float, zoom: Float) {
    val image = rememberBackdrop()
    Box(Modifier.fillMaxWidth().padding(14.dp).height(150.dp).clip(PreviewShape)
        .semantics { contentDescription = "Preview of the background behind the drawer" }) {
        Canvas(Modifier.matchParentSize().blur(26.dp * blur, BlurredEdgeTreatment.Rectangle)) { drawCover(image, 1f + 0.12f * zoom) }
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = dim * 0.78f)))
        Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 26.dp).fillMaxWidth().height(86.dp)
            .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(Color.White.copy(alpha = 0.10f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.align(Alignment.CenterHorizontally).width(34.dp).height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.4f)))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    repeat(5) { Box(Modifier.size(26.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f))) }
                }
            }
        }
    }
}

/** How one row of icons is drawn: base material, ink, glow, lens and size. */
internal data class IconLook(
    val style: IconStyle = IconStyle.Line,
    val base: IconBaseStyle = IconBaseStyle.None,
    val ink: IconInkStyle = IconInkStyle.Auto,
    val glow: GlowSource = GlowSource.Wallpaper,
    val glowIntensity: Float = 0.6f,
    val glowDiffusion: Float = 0.5f,
    val symbolScale: Float = 1f,
    val glassStrength: Float = 1f,
    val refraction: Float = 0.6f,
    val frost: Float = 0.3f,
    val rim: Float = 0.7f,
    val tint: Float = 0.35f,
    val backing: Boolean = false,
    val size: Dp = 50.dp,
    val autoContrast: Boolean = true,
)

private val sampleHues = listOf(Color(0xFF5BD38A), Color(0xFF5AA7FF), Color(0xFFFFB45A), Color(0xFFFF6FA8), Color(0xFFFF6A5A))

/** A strip of the wallpaper with sample icons drawn the way [rows] describe, each row with an optional caption. */
@Composable
internal fun IconPreview(rows: List<Pair<String?, IconLook>>, description: String = "Preview of app icons") {
    val image = rememberBackdrop()
    Box(Modifier.fillMaxWidth().padding(14.dp).clip(PreviewShape).semantics { contentDescription = description }) {
        Canvas(Modifier.matchParentSize()) { drawCover(image) }
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.12f)))
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rows.forEachIndexed { row, (caption, look) ->
                caption?.let { Text(it, Modifier.padding(start = 16.dp), color = Color.White.copy(alpha = 0.82f), style = MaterialTheme.typography.labelSmall) }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    SettingsIcons.samples.forEachIndexed { i, icon ->
                        SampleIcon(icon, i, look, image, (i + 0.5f) / SettingsIcons.samples.size, (row + 0.5f) / rows.size)
                    }
                }
            }
        }
    }
}

@Composable
private fun SampleIcon(icon: ImageVector, index: Int, look: IconLook, image: ImageBitmap, x: Float, y: Float = 0.5f) {
    val palette = LocalPreviewPalette.current
    val hue = sampleHues[index % sampleHues.size]
    val adaptive = look.autoContrast && look.style == IconStyle.Line &&
        (look.ink == IconInkStyle.Auto || look.ink == IconInkStyle.Wallpaper)
    val tone = remember(image, x, y, adaptive, palette) {
        if (!adaptive) null else {
            val backdrop = app.atmos.ui.glass.Backdrop(image, image.width, image.height, 0f)
            app.atmos.ui.glass.FrostProgram.iconField(backdrop)?.let { field ->
                app.atmos.core.color.IconContrast(palette.accent, palette.isLight).resolve(field.sample(x, y, 0.16f, 0.25f))
            }
        }
    }
    val glowColor = when (look.glow) { GlowSource.Wallpaper -> tone?.glow ?: palette.glow.copy(alpha = 1f); GlowSource.App -> hue; GlowSource.Off -> Color.Transparent }
    val ink = when (look.ink) {
        IconInkStyle.White -> Color.White
        IconInkStyle.Black -> Color(0xFF121318)
        IconInkStyle.Wallpaper, IconInkStyle.Auto -> tone?.ink ?: palette.accent
        // Preview approximations: Duotone leans to the wallpaper's second tone, Luminous to near-white light.
        IconInkStyle.Duotone -> lerp(palette.accent, palette.glow.copy(alpha = 1f), if (index % 2 == 0) 0.2f else 0.7f)
        IconInkStyle.Luminous -> lerp(Color.White, palette.glow.copy(alpha = 1f), 0.15f)
    }
    val s = look.size
    val g = look.glassStrength.coerceIn(0f, 1.25f)
    Box(Modifier.size(s + 10.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val c = center
            val r = s.toPx() / 2f
            if (look.glow != GlowSource.Off && look.glowIntensity > 0f) {
                val spread = r * (0.75f + look.glowDiffusion * 0.75f)
                drawCircle(Brush.radialGradient(listOf(glowColor.copy(alpha = (0.75f - 0.3f * look.glowDiffusion) * look.glowIntensity), Color.Transparent), c, spread), spread, c)
            }
            if (tone != null && look.base != IconBaseStyle.None) {
                drawCircle((if (palette.isLight) Color.White else Color.Black).copy(alpha = tone.tint), r, c)
            }
            when (look.base) {
                IconBaseStyle.None -> Unit
                IconBaseStyle.Frosted -> {
                    drawCircle(Color.White.copy(alpha = 0.16f * g), r, c)
                    drawCircle(Color.Black.copy(alpha = 0.10f * g), r, c)
                    drawCircle(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.55f * g), Color.White.copy(alpha = 0.06f)), Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r)), r, c, style = Stroke(1.2.dp.toPx()))
                }
                IconBaseStyle.Lens -> {
                    if (look.backing) drawCircle(Color.Black.copy(alpha = 0.35f * g), r, c)
                    drawCircle(Color.Black.copy(alpha = look.tint * 0.5f * g), r, c)
                    drawCircle(Color.White.copy(alpha = look.frost * 0.32f * g), r, c)
                    // Refraction: the far rim darkens and the near rim brightens as the bead bends light.
                    val shift = r * 0.22f * look.refraction
                    drawCircle(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.32f * look.refraction * g)), Offset(c.x + shift, c.y + shift), r * 1.05f), r, c)
                    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.22f * look.refraction * g), Color.Transparent), Offset(c.x - shift, c.y - shift), r * 0.8f), r, c)
                    drawCircle(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.85f * look.rim * g), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.4f * look.rim * g)),
                        Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r)), r - 0.6.dp.toPx(), c, style = Stroke(1.3.dp.toPx()))
                    drawArc(Color.White.copy(alpha = 0.7f * look.rim * g), 200f, 50f, false, Offset(c.x - r * 0.72f, c.y - r * 0.72f), Size(r * 1.44f, r * 1.44f),
                        style = Stroke(2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
            }
            if (look.style == IconStyle.Original) {
                val a = r * 0.78f
                drawRoundRect(Brush.verticalGradient(listOf(lerp(hue, Color.White, 0.2f), hue), c.y - a, c.y + a), Offset(c.x - a, c.y - a), Size(a * 2, a * 2), CornerRadius(a * 0.5f))
            }
        }
        val symbol = 24.dp * look.symbolScale * (s / 50.dp)
        Icon(icon, null, Modifier.size(symbol), tint = if (look.style == IconStyle.Original) Color.White else ink)
    }
}

/** The dock as it sits on Home: icon size, position, panel and how many apps. */
@Composable
internal fun DockPreview(iconDp: Float, count: Int, rightAligned: Boolean, panel: Boolean, look: IconLook) {
    val image = rememberBackdrop()
    Box(Modifier.fillMaxWidth().padding(14.dp).height(118.dp).clip(PreviewShape).semantics { contentDescription = "Preview of the dock" }) {
        Canvas(Modifier.matchParentSize()) { drawCover(image) }
        Box(Modifier.align(if (rightAligned) Alignment.BottomEnd else Alignment.BottomCenter).padding(12.dp)
            .then(if (panel) Modifier.clip(RoundedCornerShape(28.dp)).background(Color.White.copy(alpha = 0.14f))
                .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(28.dp)) else Modifier).padding(horizontal = 6.dp, vertical = 4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsIcons.samples.take(count.coerceIn(1, 5)).forEachIndexed { i, icon -> SampleIcon(icon, i, look.copy(size = (iconDp * 0.86f).dp), image, (i + 0.5f) / count.coerceIn(1, 5)) }
            }
        }
    }
}

/** A slice of the drawer: frost, tint, icon size, spacing and labels. */
@Composable
internal fun DrawerPreview(tint: Color?, tintStrength: Float, frost: Boolean, iconDp: Float, tilePadding: Int, labels: Boolean, look: IconLook) {
    val image = rememberBackdrop()
    Box(Modifier.fillMaxWidth().padding(14.dp).clip(PreviewShape).semantics { contentDescription = "Preview of the app drawer" }) {
        Canvas(Modifier.matchParentSize().then(if (frost) Modifier.blur(18.dp, BlurredEdgeTreatment.Rectangle) else Modifier)) { drawCover(image, 1.05f) }
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = if (frost) 0.34f else 0.62f)))
        tint?.let { Box(Modifier.matchParentSize().background(it.copy(alpha = 0.55f * tintStrength))) }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
            val tile = iconDp.dp + (tilePadding * 2).dp
            val n = ((maxWidth - 16.dp) / tile).toInt().coerceIn(2, 5)
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf("Phone", "Messages", "Camera", "Music", "Maps").take(n).forEachIndexed { i, name ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = tilePadding.dp / 2)) {
                        SampleIcon(SettingsIcons.samples[i], i, look.copy(size = iconDp.dp * 0.9f), image, (i + 0.5f) / n)
                        if (labels) Text(name, color = Color.White.copy(alpha = 0.86f), fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** A card on the wallpaper in the chosen Station material. */
@Composable
internal fun StationPreview(veil: Color, ink: Color, muted: Color, accent: Color, edge: Color) {
    val image = rememberBackdrop()
    Box(Modifier.fillMaxWidth().padding(14.dp).clip(PreviewShape).semantics { contentDescription = "Preview of a Station card" }) {
        Canvas(Modifier.matchParentSize()) { drawCover(image) }
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(veil).border(1.dp, edge, RoundedCornerShape(20.dp)).padding(16.dp)) {
                Text("Preview", color = accent, style = MaterialTheme.typography.labelMedium)
                Text("Station card", color = ink, style = MaterialTheme.typography.titleLarge)
                Text("Wallpaper stays visible between cards", color = muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** A stage where a sheet rises with the chosen animation speed, on request only. */
@Composable
internal fun MotionPreview(scale: Float) {
    val scope = rememberCoroutineScope()
    val rise = remember { Animatable(1f) }
    val image = rememberBackdrop()
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 14.dp).height(150.dp).clip(PreviewShape)
            .semantics { contentDescription = "Animation speed preview" }) {
            Canvas(Modifier.matchParentSize()) { drawCover(image) }
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.18f + 0.3f * (1f - rise.value).coerceIn(0f, 1f))))
            Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 22.dp).fillMaxWidth().height(112.dp)
                .graphicsLayer { translationY = rise.value * size.height * 1.05f }
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(Color.White.copy(alpha = 0.16f))
                .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.align(Alignment.CenterHorizontally).width(34.dp).height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.45f)))
                    repeat(2) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            repeat(5) { Box(Modifier.size(24.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.26f))) }
                        }
                    }
                }
            }
            if (rise.value >= 0.999f) Text(if (scale <= 0f) "Animations are off: changes appear instantly" else "Tap Preview to open a sample sheet",
                Modifier.align(Alignment.Center).padding(horizontal = 24.dp), color = Color.White, style = MaterialTheme.typography.labelLarge.copy(shadow = LabelShadow))
        }
        ButtonRow {
            CardButton("Preview", SettingsIcons.Play, tonal = true) {
                scope.launch {
                    rise.snapTo(1f)
                    rise.animateTo(0f, Springs.Fluid.spec(scale))
                    delay(650)
                    rise.animateTo(1f, Springs.Fluid.spec(scale))
                }
            }
            Text(when { scale <= 0f -> "Off"; scale < 0.8f -> "Gentle"; scale > 1.2f -> "Quick"; else -> "Balanced" } + " spring",
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** A hero image of the current wallpaper with a title and a line of text. */
@Composable
internal fun WallpaperHero(title: String, body: String, height: Dp = 164.dp) {
    val image = rememberBackdrop()
    Box(Modifier.fillMaxWidth().padding(14.dp).height(height).clip(PreviewShape)) {
        Canvas(Modifier.matchParentSize()) { drawCover(image) }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color(0x22070712), Color(0xC0070712)))))
        Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
            Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(body, color = Color(0xFFE5E7EE), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/**
 * Liquid response, to try: touch the pane and it lights under the finger and swells; drag and it
 * stretches toward the motion; let go and it settles with a soft wobble. Idle unless touched.
 */
@Composable
internal fun LiquidPreview(enabled: Boolean, amount: Float, motionScale: Float) {
    val image = rememberBackdrop()
    val scope = rememberCoroutineScope()
    val glow = remember { Animatable(0f) }
    val press = remember { Animatable(0f) }
    val pull = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val touch = remember { androidx.compose.runtime.mutableStateOf(Offset.Unspecified) }
    val on = enabled && motionScale > 0f
    val k = amount.coerceIn(0f, 1f)
    Box(Modifier.fillMaxWidth().padding(14.dp).height(150.dp).clip(PreviewShape)
        .semantics { contentDescription = "Liquid response preview: touch and drag the glass" }) {
        Canvas(Modifier.matchParentSize()) { drawCover(image) }
        Box(Modifier.align(Alignment.Center).padding(horizontal = 30.dp).fillMaxWidth().height(86.dp)
            .graphicsLayer {
                val swell = 1f + 0.05f * k * press.value
                val stretchX = 1f + (kotlin.math.abs(pull.value.x) / size.width.coerceAtLeast(1f)) * 0.5f * k
                val stretchY = 1f + (kotlin.math.abs(pull.value.y) / size.height.coerceAtLeast(1f)) * 0.3f * k
                scaleX = swell * stretchX; scaleY = swell * stretchY
                translationX = pull.value.x * 0.25f * k; translationY = pull.value.y * 0.25f * k
            }
            .clip(RoundedCornerShape(26.dp))
            .background(Color.Black.copy(alpha = 0.16f))
            .background(Color.White.copy(alpha = 0.10f))
            .border(1.dp, Color.White.copy(alpha = 0.28f + 0.4f * glow.value * k), RoundedCornerShape(26.dp))
            .liquidTouch(on, scope, glow, press, pull, touch, motionScale)) {
            Canvas(Modifier.matchParentSize()) {
                val t = touch.value
                if (glow.value > 0.01f && t.isSpecified) {
                    val r = size.minDimension * (0.9f + 0.6f * k)
                    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.45f * glow.value * (0.4f + 0.6f * k)), Color.Transparent), t, r), r, t)
                }
            }
            Text(if (on) "Touch and drag the glass" else if (motionScale <= 0f) "Needs animations on" else "Liquid response is off",
                Modifier.align(Alignment.Center), color = Color.White, style = MaterialTheme.typography.labelLarge.copy(shadow = LabelShadow))
        }
    }
}

private fun Modifier.liquidTouch(
    on: Boolean, scope: kotlinx.coroutines.CoroutineScope, glow: Animatable<Float, *>, press: Animatable<Float, *>,
    pull: Animatable<Offset, *>, touch: androidx.compose.runtime.MutableState<Offset>, motionScale: Float,
): Modifier = if (!on) this else this.then(Modifier.pointerInput(motionScale) {
    awaitEachGesture {
        val down = awaitFirstDown()
        touch.value = down.position
        scope.launch { glow.animateTo(1f, Springs.Snappy.spec(motionScale)) }
        scope.launch { press.animateTo(1f, Springs.Snappy.spec(motionScale)) }
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            touch.value = change.position
            val d = change.position - down.position
            scope.launch { pull.snapTo(Offset(d.x.coerceIn(-120f, 120f), d.y.coerceIn(-80f, 80f))) }
            change.consume()
        }
        scope.launch { glow.animateTo(0f, Springs.Gentle.spec(motionScale)) }
        scope.launch { press.animateTo(0f, androidx.compose.animation.core.spring(0.35f, 260f * motionScale)) }
        scope.launch { pull.animateTo(Offset.Zero, androidx.compose.animation.core.spring(0.32f, 240f * motionScale)) }
    }
})
