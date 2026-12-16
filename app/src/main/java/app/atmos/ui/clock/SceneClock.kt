package app.atmos.ui.clock

import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import app.atmos.core.color.AtmosPalette
import app.atmos.data.ClockMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** What a face may borrow from the wallpaper: the image itself, its blurred copy, and its light. */
@Immutable
class ClockStage(
    val scene: android.graphics.Bitmap?,
    val blur: ImageBitmap?,
    val lightSide: Float,
    val screenWidth: Int,
    val screenHeight: Int,
    val read: SceneRead? = null,
    val subjectCoverage: Float = 0f,
) {
    /** The picture itself, for the cutout face. */
    val sceneImage: ImageBitmap? by lazy { scene?.asImageBitmap() }
}

/** Which part of the time this clock draws: all of it, or one half of a split clock. */
enum class ClockPart { Both, Hours, Minutes }

private class Slot(val ch: Char, val x: Float, val base: Float, val index: Int, val tile: Rect?)

private class Geometry(val slots: List<Slot>, val width: Float, val height: Float)

/** Where the clock is on screen (window pixels), kept outside snapshot state: read only while drawing. */
private class WindowPos { var x = 0f; var y = 0f }

/**
 * The scene clock. Every face draws the same pre-rendered digit masks ([DigitAtlas]) in its own way.
 *
 * [tilt] (-1..1 per axis) and [reveal] (0..1, see DepthReveal) are read while drawing only, so motion
 * never recomposes. Digits that change roll (or flip, on the board) on their own.
 */
@Composable
fun SceneClock(
    now: Long,
    mode: ClockMode,
    face: ClockFace,
    scale: Float,
    ink: AtmosPalette,
    stage: ClockStage?,
    tilt: () -> Offset,
    reveal: () -> Float,
    revealKey: Long,
    lowPower: Boolean,
    modifier: Modifier = Modifier,
    /** How lines of different widths line up: 0 = left, 0.5 = centered, 1 = right. */
    align: Float = 0f,
    /** The clock shrinks to fit this width (px), so a wide face never runs off the screen. */
    maxWidth: Float = Float.POSITIVE_INFINITY,
    part: ClockPart = ClockPart.Both,
    /** 0..1: a soft contrasting glow behind the digits, for when the background alone isn't enough. */
    halo: Float = 0f,
    glassLook: GlassLook = GlassLook(),
    perspectiveStrength: Float = 0.70f,
    perspectiveSurface: app.atmos.ui.home.SpatialClockSurface? = null,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val partBoost = if (part != ClockPart.Both && mode == ClockMode.Balanced) 1.25f else 1f
    val sizePx = with(density) { (face.sizeSp(mode) * scale * partBoost).sp.toPx() }
    val spec = face.font(mode)

    // The atlas for this face and size: built off the main thread. Meanwhile the previous one is drawn
    // scaled to the new size, so resizing is continuous instead of jumping when each atlas arrives.
    // While a pinch is still moving, builds wait until the size has been still for a moment.
    var held by remember { mutableStateOf<DigitAtlas?>(null) }
    val cached = DigitAtlas.cached(spec, sizePx)
    LaunchedEffect(spec, sizePx) {
        if (cached != null) { held = cached; return@LaunchedEffect }
        if (held?.let { it.size != sizePx } == true) kotlinx.coroutines.delay(140)
        held = withContext(Dispatchers.Default) { DigitAtlas.get(ctx, spec, sizePx) }
    }
    val atlas = cached ?: held ?: return
    val kSize = sizePx / atlas.size

    val is24 = DateFormat.is24HourFormat(ctx)
    val cal = Calendar.getInstance().apply { timeInMillis = now }
    val hh = cal.get(Calendar.HOUR_OF_DAY).let { if (is24) "%02d".format(it) else ((it + 11) % 12 + 1).toString() }
    val mm = "%02d".format(cal.get(Calendar.MINUTE))
    val stacked = part == ClockPart.Both && face.stacked(mode)
    val text = when (part) { ClockPart.Hours -> hh; ClockPart.Minutes -> mm; ClockPart.Both -> if (stacked) "$hh\n$mm" else "$hh:$mm" }

    // Roll / flip: when the text changes, changed characters animate from the previous text.
    var shown by remember { mutableStateOf(text) }
    var previous by remember { mutableStateOf(text) }
    val roll = remember { Animatable(1f) }
    LaunchedEffect(text) {
        if (text != shown) {
            previous = shown; shown = text
            roll.snapTo(0f)
            roll.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = if (face == ClockFace.Board) 160f else 240f))
        }
    }

    // A short-lived clock for the floating cloud: it runs for
    // a few seconds after each reveal and then stops, so a resting Home costs nothing.
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(revealKey, face, lowPower) {
        if (lowPower || face != ClockFace.Cloud) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) {
            val t = withFrameNanos { (it - start) / 1e9f }
            time = t
            if (t > 7f) break
        }
    }

    val geo = remember(atlas, shown, face, align) { geometry(atlas, shown, face, align) }
    val k = kSize * (maxWidth / (geo.width * kSize).coerceAtLeast(1f)).coerceAtMost(1f)
    val pos = remember { WindowPos() }
    val glassRefraction = glassLook.refractionAmount.coerceIn(0f, 1f)
    val glassOptics = glassRefraction > 0f || glassLook.reflection > 0f
    val lens = remember(face, stage?.scene, glassOptics) {
        when {
            face == ClockFace.Water -> lensShader(stage?.scene, WATER_AGSL)
            face == ClockFace.Glass && glassOptics -> lensShader(stage?.scene, GLASS_AGSL)
            else -> null
        }
    }
    val grain = remember(face) { if (face == ClockFace.Lane) grainTile() else null }
    val glass = remember(glassLook, stage?.subjectCoverage, halo) {
        glassMaterial(glassLook, stage?.subjectCoverage ?: 0f, halo)
    }

    val colorDensity = glassDensitySaturation(glass.density)
    val photoDensityFilter = remember(face, colorDensity) {
        if (face != ClockFace.Glass || colorDensity == 1f) null
        else ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(colorDensity) })
    }
    val w = with(density) { (geo.width * k).toDp() }
    val h = with(density) { (geo.height * k).toDp() }
    Canvas(
        modifier
            .size(w, h)
            .onGloballyPositioned { val p = it.positionInWindow(); pos.x = p.x; pos.y = p.y },
    ) {
        val r = reveal()
        if (halo > 0.02f && face != ClockFace.Window && face != ClockFace.Lane) {
            // Readability: a soft glow in the opposite tone, as wide as the background needs.
            val hc = if (ink.isLight) Color.White else Color.Black
            val dd = DrawCtx(this, atlas, geo, previous, roll.value, stacked)
            if (k != 1f) drawContext.transform.scale(k, k, Offset.Zero)
            val spread = atlas.size * 0.025f
            dd.all(atlas.soft, hc, alpha = 0.42f * halo)
            // A fine opposing keyline preserves the stroke on a split light/dark scene without a plate.
            dd.all(atlas.line, hc, alpha = 0.44f * halo)
            dd.all(atlas.soft, hc, alpha = 0.28f * halo, dx = spread, dy = spread)
            dd.all(atlas.soft, hc, alpha = 0.28f * halo, dx = -spread, dy = -spread)
            if (k != 1f) drawContext.transform.scale(1f / k, 1f / k, Offset.Zero)
        }
        val prev = previous
        val d = DrawCtx(this, atlas, geo, prev, roll.value, stacked)
        if (k != 1f) drawContext.transform.scale(k, k, Offset.Zero)
        when (face) {
            ClockFace.Poster -> drawPoster(d, ink, mode)
            ClockFace.Monolith -> drawMonolith(d, ink, tilt(), r, stage?.lightSide ?: 0f, lowPower)
            ClockFace.Glass -> drawGlass(d, ink, stage, pos, stage?.lightSide ?: 0f, k, glass, lens, glassRefraction, photoDensityFilter)
            ClockFace.Cloud -> drawCloud(d, ink, r, time)
            ClockFace.Water -> drawWater(d, ink, stage, pos, lens, k, density.density, glassLook)
            ClockFace.Lane -> grain?.let { drawPerspective(d, ink, stage, pos, k, it, perspectiveStrength.coerceIn(0f, 1f), perspectiveSurface) }
            ClockFace.Board -> drawBoard(d, ink, r)
            ClockFace.Neon -> drawNeon(d, ink, r)
            ClockFace.Outline -> drawOutline(d, ink)
            ClockFace.Window -> drawWindow(d, ink, stage, pos, k)
        }
    }
}

// ---------------------------------------------------------------------------------------------- layout

private fun geometry(a: DigitAtlas, text: String, face: ClockFace, align: Float): Geometry {
    val lines = text.split('\n')
    val slots = ArrayList<Slot>()
    if (face == ClockFace.Board) {
        val tw = a.maxAdvance * 1.18f; val th = a.capHeight * 1.5f
        val gap = tw * 0.08f; val pairGap = tw * 0.32f; val lineGap = th * 0.12f
        var maxW = 0f
        var idx = 0
        lines.forEachIndexed { li, line ->
            var x = 0f
            val top = li * (th + lineGap)
            line.forEach { c ->
                if (c == ':') { x += pairGap - gap; return@forEach }
                val rect = Rect(x, top, x + tw, top + th)
                slots += Slot(c, x + (tw - a.advance(c)) / 2f, top + (th + a.capHeight) / 2f, idx++, rect)
                x += tw + gap
            }
            maxW = max(maxW, x - gap)
        }
        return Geometry(slots, maxW, lines.size * th + (lines.size - 1) * lineGap)
    }
    val tracking = when (face) { ClockFace.Poster, ClockFace.Monolith, ClockFace.Lane -> -0.012f * a.size; ClockFace.Neon, ClockFace.Outline -> 0.01f * a.size; else -> 0f }
    val gap = a.capHeight * (if (face == ClockFace.Monolith) 0.16f else 0.10f)
    val widths = lines.map { line -> line.sumOf { a.advance(it).toDouble() }.toFloat() + tracking * (line.length - 1) }
    val total = widths.maxOrNull() ?: 0f
    var idx = 0
    lines.forEachIndexed { li, line ->
        var x = (total - widths[li]) * align
        val base = a.capHeight * (li + 1) + gap * li
        line.forEach { c ->
            slots += Slot(c, x, base, idx++, null)
            x += a.advance(c) + tracking
        }
    }
    return Geometry(slots, total, a.capHeight * lines.size + gap * (lines.size - 1))
}

// ---------------------------------------------------------------------------------------------- drawing kit

private class DrawCtx(val s: DrawScope, val a: DigitAtlas, val g: Geometry, val prev: String, val roll: Float, val stacked: Boolean) {
    private val prevChars = prev.replace("\n", "")

    /** Calls [draw] for every visible character, including the outgoing one while a digit rolls. */
    inline fun each(draw: (ch: Char, x: Float, base: Float, alpha: Float, dy: Float, slot: Slot) -> Unit) {
        val dist = a.capHeight * 0.6f
        g.slots.forEach { sl ->
            val old = prevChars.getOrNull(sl.index)
            if (roll < 1f && old != null && old != sl.ch) {
                draw(old, sl.x, sl.base, 1f - roll, -roll * dist, sl)
                draw(sl.ch, sl.x, sl.base, roll, (1f - roll) * dist, sl)
            } else draw(sl.ch, sl.x, sl.base, 1f, 0f, sl)
        }
    }

    fun glyph(map: Map<Char, Glyph>, ch: Char, x: Float, base: Float, color: Color, alpha: Float = 1f, dx: Float = 0f, dy: Float = 0f, blend: BlendMode = BlendMode.SrcOver) {
        val gl = map[ch] ?: return
        if (alpha <= 0.003f) return
        s.drawImage(
            gl.image, IntOffset.Zero, IntSize(gl.image.width, gl.image.height),
            IntOffset((x + gl.dx + dx).roundToInt(), (base + gl.dy + dy).roundToInt()), IntSize(gl.w, gl.h),
            alpha = alpha.coerceIn(0f, 1f), colorFilter = ColorFilter.tint(color), blendMode = blend, filterQuality = FilterQuality.Low,
        )
    }

    /** All characters in one call: [map] masks tinted [color], shifted by (dx, dy). */
    fun all(map: Map<Char, Glyph>, color: Color, alpha: Float = 1f, dx: Float = 0f, dy: Float = 0f, blend: BlendMode = BlendMode.SrcOver) =
        each { ch, x, base, al, rdy, _ -> glyph(map, ch, x, base, color, alpha * al, dx, dy + rdy, blend) }

    val bounds: Rect get() = Rect(-a.size * 0.5f, -a.size * 0.5f, g.width + a.size * 0.5f, g.height + a.size * 0.8f)

    /** An offscreen layer: draw masks, then fill them with SrcIn. */
    inline fun layer(alpha: Float = 1f, block: () -> Unit) {
        val c = s.drawContext.canvas
        c.saveLayer(bounds, Paint().apply { this.alpha = alpha })
        block()
        c.restore()
    }
}

private fun darker(c: Color, f: Float) = lerp(c, Color.Black, f)
private fun lighter(c: Color, f: Float) = lerp(c, Color.White, f)

// ---------------------------------------------------------------------------------------------- faces

private fun drawPoster(d: DrawCtx, ink: AtmosPalette, mode: ClockMode) = with(d) {
    val (top, bottom) = when (mode) {
        ClockMode.Expressive -> lerp(ink.onWallpaper, ink.accent, 0.38f) to lerp(ink.onWallpaper, ink.accentAlt, 0.62f)
        ClockMode.Balanced -> lerp(ink.onWallpaper, ink.accent, 0.35f) to lerp(ink.onWallpaper, ink.accent, 0.6f)
        ClockMode.Subtle -> ink.onWallpaper to lerp(ink.onWallpaper, ink.accent, 0.25f)
    }
    all(a.soft, if (ink.isLight) Color.White else Color.Black, alpha = if (ink.isLight) 0.45f else 0.32f, dy = a.size * 0.025f)
    layer {
        all(a.fill, Color.White)
        val middle = lerp(top, bottom, 0.28f)
        s.drawRect(Brush.verticalGradient(0f to top, 0.58f to middle, 1f to bottom, startY = 0f, endY = g.height),
            topLeft = bounds.topLeft, size = bounds.size, blendMode = BlendMode.SrcIn)
    }
}

/** Carved blocks: an extrusion away from the light that swings with tilt, a lit face and a bevel. */
private fun drawMonolith(d: DrawCtx, ink: AtmosPalette, tilt: Offset, r: Float, light: Float, low: Boolean) = with(d) {
    var vx = 0.35f - light * 0.25f - tilt.x * 0.9f
    var vy = 0.85f - tilt.y * 0.7f
    val len = sqrt(vx * vx + vy * vy).coerceAtLeast(0.1f); vx /= len; vy /= len
    val depth = a.size * 0.085f * (0.1f + 0.9f * r)
    val n = if (low) 8 else 18
    val side = darker(ink.accent, 0.62f)
    val sideNear = darker(ink.accent, 0.38f)
    all(a.soft, Color.Black, alpha = 0.38f * r, dx = vx * depth * 1.5f, dy = vy * depth * 1.5f + a.size * 0.02f)
    for (i in n downTo 1) {
        val t = i / n.toFloat()
        all(a.fill, lerp(sideNear, side, t), dx = vx * depth * t, dy = vy * depth * t)
    }
    all(a.fill, lighter(ink.accent, 0.55f), alpha = 0.8f, dx = -vx * 2.2f, dy = -vy * 2.2f)
    layer {
        all(a.fill, Color.White)
        s.drawRect(
            Brush.linearGradient(listOf(lighter(ink.accent, 0.22f), ink.accent, darker(ink.accent, 0.12f)), start = Offset(-vx * g.width, -vy * g.height), end = Offset(g.width, g.height)),
            topLeft = bounds.topLeft, size = bounds.size, blendMode = BlendMode.SrcIn,
        )
    }
}

/** The body is the photo itself. Use a shaped edge, not contrasting ink, for legibility. */
private fun drawGlass(d: DrawCtx, ink: AtmosPalette, stage: ClockStage?, pos: WindowPos, light: Float, k: Float, glass: GlassMaterial, lens: RuntimeShader?, refraction: Float, photoFilter: ColorFilter?) = with(d) {
    val darkInk = ink.isLight
    val edgeInk = if (darkInk) Color.Black else Color.White
    all(a.soft, edgeInk, alpha = if (darkInk) 0.18f else 0.15f, dy = a.size * 0.024f)
    layer {
        all(a.fill, Color.White)
        val scene = stage?.sceneImage
        val photo = scene ?: stage?.blur
        if (photo != null && stage != null) {
            drawGlassWallpaperBody(s, photo, stage.blur, stage.screenWidth, stage.screenHeight,
                Offset(pos.x, pos.y), bounds, k, glass.photoFrost, photoFilter)
            if (Build.VERSION.SDK_INT >= 33 && lens != null && scene != null) {
                lens.alignScene(stage, pos, k)
                val travel = (a.size * k * 0.16f).coerceIn(3f, 30f)
                lens.setFloatUniform("amplitude", travel * refraction)
                lens.setFloatUniform("reflectionSpread", travel * (0.55f + glass.reflection * 0.65f))
                lens.setFloatUniform("transmission", (0.28f + 0.72f * refraction).coerceIn(0f, 1f))
                lens.setFloatUniform("densityWeight", glassDensityWeight(glass.density))
                lens.setFloatUniform("colorDensity", glassDensitySaturation(glass.density))
                lens.setFloatUniform("bevel", (a.size * 0.055f).coerceAtLeast(1f))
                lens.setFloatUniform("incidence", light.coerceIn(-1f, 1f))
                lens.setFloatUniform("reflectivity", 0.66f * glass.reflection)
                each { ch, x, base, alpha, dy, _ ->
                    val glyph = a.fill[ch] ?: return@each
                    if (alpha <= 0.003f) return@each
                    val gx = (x + glyph.dx).roundToInt().toFloat()
                    val gy = (base + glyph.dy + dy).roundToInt().toFloat()
                    lens.setInputShader("glyphMask", BitmapShader(glyph.image.asAndroidBitmap(), Shader.TileMode.DECAL, Shader.TileMode.DECAL))
                    lens.setFloatUniform("glyphOrigin", gx, gy)
                    lens.setFloatUniform("glyphSize", glyph.w.toFloat(), glyph.h.toFloat())
                    s.drawRect(ShaderBrush(lens), Offset(gx, gy), Size(glyph.w.toFloat(), glyph.h.toFloat()),
                        alpha = alpha * (0.22f + glass.colorDetail * 0.33f + max(refraction, glass.reflection * 0.82f) * 0.64f).coerceIn(0f, 0.94f),
                        blendMode = BlendMode.SrcAtop)
                }
            } else if (scene != null && refraction > 0f) {
                // The portable path still treats every glyph as a separate, magnifying bead.
                each { ch, x, base, alpha, dy, _ ->
                    val sprite = a.fill[ch] ?: return@each
                    if (alpha <= 0.003f) return@each
                    val gx = (x + sprite.dx).roundToInt().toFloat()
                    val gy = (base + sprite.dy + dy).roundToInt().toFloat()
                    val glyphBounds = Rect(gx, gy, gx + sprite.w, gy + sprite.h)
                    drawRefractedPatch(s, scene, stage.screenWidth, stage.screenHeight, Offset(pos.x, pos.y),
                        glyphBounds, k, refraction, alpha * ((glass.colorDetail + refraction * 0.72f) * glassDensityWeight(glass.density)).coerceIn(0f, 0.97f), photoFilter)
                }
            }
        } else {
            // Android may not expose the system wallpaper's pixels. Let that wallpaper show
            // through instead of replacing it with a solid opposite-colored digit.
            s.drawRect(ink.glassTint.copy(alpha = (0.045f + glass.pigment * 0.17f).coerceAtMost(0.20f)),
                bounds.topLeft, bounds.size, blendMode = BlendMode.SrcIn)
        }
    }
    val lx = if (light > 0.2f) 1f else if (light < -0.2f) -1f else 0.4f
    val off = max(1.6f, a.size * 0.009f)
    val rim = lerp(Color.White, if (darkInk) ink.accentAlt else ink.accent, glass.chromaticRim)
    val reflectedPhoto = stage?.sceneImage
    if (lens == null && stage != null && reflectedPhoto != null && glass.reflection > 0.003f) layer(alpha = glass.reflection * 0.68f) {
        all(a.fill, Color.White)
        all(a.fill, Color.White, dx = -lx * off * 2.4f, dy = off * 2.5f, blend = BlendMode.DstOut)
        drawPatch(s, reflectedPhoto, stage.screenWidth, stage.screenHeight, pos, bounds, BlendMode.SrcIn,
            1f, shift = Offset(-lx * a.size * 0.12f, -a.size * 0.09f), k = k, filter = photoFilter)
    }
    if (glass.gleam > 0f) layer(alpha = glass.gleam) {
        all(a.fill, rim)
        all(a.fill, Color.White, dx = -lx * off, dy = off, blend = BlendMode.DstOut)
    }
    layer(alpha = if (darkInk) 0.50f else 0.34f) {
        all(a.fill, Color.Black)
        all(a.fill, Color.Black, dx = lx * off, dy = -off, blend = BlendMode.DstOut)
    }
}

/** Draw inside an existing digit mask; frost is a second photo sample, never a black or white wash. */
internal fun drawGlassWallpaperBody(scope: DrawScope, photo: ImageBitmap, blur: ImageBitmap?, screenW: Int, screenH: Int,
    origin: Offset, bounds: Rect, pixelScale: Float, frost: Float, filter: ColorFilter? = null) {
    val pos = WindowPos().apply { x = origin.x; y = origin.y }
    drawPatch(scope, photo, screenW, screenH, pos, bounds, BlendMode.SrcIn, 1f, k = pixelScale, filter = filter)
    if (blur != null && blur !== photo && frost > 0.003f) {
        drawPatch(scope, blur, screenW, screenH, pos, bounds, BlendMode.SrcAtop, frost.coerceIn(0f, 1f), k = pixelScale, filter = filter)
    }
}


/** Soft, lit digits floating in the sky: a shaded underside, a white top, and a faint shadow far below. */
private fun drawCloud(d: DrawCtx, ink: AtmosPalette, r: Float, time: Float) = with(d) {
    val rise = (1f - r) * a.size * 0.35f
    val bob = sin(time * 1.4f) * a.size * 0.012f * (1f - (time / 7f).coerceIn(0f, 1f))
    val dy = rise + bob
    val shade = lerp(darker(ink.accent, 0.35f), Color(0xFF6F7F99), 0.5f)
    all(a.soft, darker(ink.accent, 0.6f), alpha = 0.22f * r, dy = a.size * 0.36f + rise * 0.3f)
    all(a.soft, shade, alpha = 0.45f * r, dy = dy + a.size * 0.03f)
    all(a.fill, shade, alpha = 0.85f * r, dy = dy + a.size * 0.018f)
    layer(alpha = r) {
        all(a.fill, Color.White, dy = dy)
        s.drawRect(Brush.verticalGradient(listOf(Color.White, Color(0xFFF2F5FA), lighter(shade, 0.45f)), 0f, g.height), bounds.topLeft, bounds.size, blendMode = BlendMode.SrcIn)
    }
    all(a.soft, Color.White, alpha = 0.35f * r, dy = dy - a.size * 0.02f)
}

/** Wet depth grades across each digit without a moving fill or detached highlights. */
private fun drawWater(d: DrawCtx, ink: AtmosPalette, stage: ClockStage?, pos: WindowPos, shader: RuntimeShader?, k: Float, dens: Float, look: GlassLook) = with(d) {
    val read = stage?.read
    val water = if (look.waterTint != 0) Color(look.waterTint) else read?.water ?: lerp(ink.accent, Color(0xFF367D99), 0.48f)
    val depth = look.waterDepth.coerceIn(0f, 1f)
    val dye = (look.waterDye * (0.35f + depth * 1.1f)).coerceIn(0f, 1f)
    val lens = look.waterLens.coerceIn(0f, 1f)
    val base = lerp(ink.onWallpaper, water, 0.38f * dye)
    val contrast = if (ink.isLight) Color.White else Color.Black
    // An absent/distant horizon should not flatten the face into all-dry or unreadably dark.
    val position = read?.horizon?.let { (it * (stage?.screenHeight ?: 1) - pos.y) / (k * g.height.coerceAtLeast(1f)) }
    val fraction = when (look.waterlineMode) {
        WaterlineMode.Auto -> position?.takeIf { it in 0.04f..0.94f }
        WaterlineMode.Manual -> look.waterlinePosition.coerceIn(0.04f, 0.94f)
        WaterlineMode.Hidden -> null
    }
    val level = (fraction ?: 0.04f) * g.height
    val shallow = lerp(base, water, 0.12f)
    val deep = lerp(base, water, 0.74f * dye)
    all(a.soft, contrast, alpha = 0.18f, dy = a.size * 0.018f)
    layer {
        all(a.fill, Color.White)
        val fill = Brush.verticalGradient(
            0f to base, (fraction ?: 0.04f) to shallow, 1f to deep,
            startY = 0f, endY = g.height.coerceAtLeast(1f),
        )
        s.drawRect(fill, bounds.topLeft, bounds.size, blendMode = BlendMode.SrcIn)
        if (Build.VERSION.SDK_INT >= 33 && shader != null && stage?.scene != null) {
            shader.alignScene(stage, pos, k)
            shader.setFloatUniform("level", level)
            shader.setFloatUniform("span", g.height.coerceAtLeast(1f))
            shader.setFloatUniform("amplitude", (a.size * k * 0.09f).coerceIn(2f, 24f) * lens)
            shader.setFloatUniform("dye", dye)
            shader.setFloatUniform("waterColor", water.red, water.green, water.blue)
            s.clipRect(bounds.left, if (fraction != null) level else bounds.top, bounds.right, bounds.bottom) {
                s.drawRect(ShaderBrush(shader), bounds.topLeft, bounds.size, alpha = (lens * 0.84f).coerceAtMost(0.78f), blendMode = BlendMode.SrcAtop)
            }
        } else if (stage != null) {
            val wetBounds = Rect(bounds.left, if (fraction != null) level else bounds.top, bounds.right, bounds.bottom)
            stage.sceneImage?.let { photo ->
                drawRefractedPatch(s, photo, stage.screenWidth, stage.screenHeight, Offset(pos.x, pos.y),
                    wetBounds, k, lens, lens * 0.68f)
            }
        }
        if (fraction != null) {
            val thickness = 1.35f * dens / k
            val ridge = Brush.verticalGradient(
                listOf(Color.Transparent, lighter(water, 0.48f).copy(alpha = 0.23f), Color.Transparent),
                level - thickness, level + thickness,
            )
            s.drawRect(ridge, Offset(bounds.left, level - thickness), Size(bounds.width, thickness * 2f),
                blendMode = BlendMode.SrcAtop)
        }
    }
    all(a.line, contrast, alpha = 0.24f)
}

/**
 * A restrained curved projection: the photo's guide sets the direction of recession, but even
 * without a road the silhouette wraps. Digits shrink inward from the original layout footprint.
 */
private fun drawPerspective(d: DrawCtx, ink: AtmosPalette, stage: ClockStage?, pos: WindowPos, k: Float, grain: ImageBitmap, strength: Float, surface: app.atmos.ui.home.SpatialClockSurface?) = with(d) {
    val read = stage?.read
    val road = read?.road
    val light = stage?.lightSide ?: 0f
    val cue = (road?.lean?.times(2.2f) ?: (light * 0.46f + 0.25f)).coerceIn(-0.7f, 0.7f)
    val confidence = surface?.confidence ?: 0f
    val lean = cue * (1f - confidence) + (surface?.across ?: 0f).coerceIn(-0.7f, 0.7f) * confidence
    val anchor = read?.horizon ?: 0.47f
    val y = stage?.let { (pos.y + g.height * k * 0.5f) / it.screenHeight.coerceAtLeast(1) } ?: 0.5f
    val turn = ((y - anchor) * (1f - confidence) + (surface?.down ?: 0f) * confidence).coerceIn(-0.55f, 0.55f)
    val curve = 0.048f + (kotlin.math.abs(turn) * 0.065f)
    val width = g.width.coerceAtLeast(1f)
    val height = a.capHeight
    val sceneTone = road?.color ?: read?.above ?: ink.accent
    val paint = lerp(ink.onWallpaper, sceneTone, 0.12f)
    val shadow = if (ink.isLight) Color.White else Color.Black
    fun projected(draw: (Char, Float, Float, Float, Float, Float) -> Unit) {
        each { c, x, baseline, alpha, dy, _ ->
            val cx = x + a.advance(c) * 0.5f
            val u = (2f * cx / width - 1f).coerceIn(-1f, 1f)
            val towards = u * lean
            val foreshorten = (0.96f - 0.092f * kotlin.math.abs(u) + 0.095f * towards).coerceIn(0.80f, 0.98f)
            val arc = (u * u * curve + towards * (0.055f + 0.035f * kotlin.math.abs(turn))) * height
            val pivot = Offset(cx, baseline - height * 0.43f)
            s.withTransform({
                translate(top = (arc - height * 0.045f) * strength)
                rotate((4.8f * u + lean * 3f) * strength * (if (turn < -0.16f) -1f else 1f), pivot)
                scale(1f - (0.02f + 0.075f * kotlin.math.abs(u)) * strength, 1f + (foreshorten - 1f) * strength, pivot)
            }) { draw(c, x, baseline, alpha, dy, towards) }
        }
    }
    layer {
        projected { c, x, base, alpha, dy, towards ->
            glyph(a.fill, c, x, base, lerp(paint, sceneTone, (0.08f - towards * 0.06f).coerceIn(0f, 0.14f)),
                alpha = alpha, dy = dy)
        }
        s.drawRect(ShaderBrush(ImageShader(grain, TileMode.Repeated, TileMode.Repeated)),
            bounds.topLeft, bounds.size, blendMode = BlendMode.SrcAtop)
    }
    projected { c, x, base, alpha, dy, _ -> glyph(a.line, c, x, base, shadow, alpha = alpha * 0.20f, dy = dy) }
}

/**
 * Cutout: the wallpaper around the clock is dimmed (by the stage behind it) and the digits are windows
 * onto the picture at full brightness, with a fine bright rim.
 */
private fun drawWindow(d: DrawCtx, ink: AtmosPalette, stage: ClockStage?, pos: WindowPos, k: Float) = with(d) {
    val img = stage?.sceneImage
    if (img == null) { drawPoster(d, ink, ClockMode.Balanced); return@with }
    layer {
        all(a.fill, Color.White)
        // The picture, a touch brighter than it really is, so the windows glow against the dimmed rest.
        val lift = ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix().apply { setToScale(1.22f, 1.22f, 1.22f, 1f) })
        // The whole picture, placed so it lines up with the screen; the layer keeps only the digits.
        val sw = stage.screenWidth.toFloat() / img.width; val sh = stage.screenHeight.toFloat() / img.height
        s.drawImage(
            img, IntOffset.Zero, IntSize(img.width, img.height),
            IntOffset((-pos.x / k).roundToInt(), (-pos.y / k).roundToInt()),
            IntSize((img.width * sw / k).roundToInt(), (img.height * sh / k).roundToInt()),
            blendMode = BlendMode.SrcIn, colorFilter = lift, filterQuality = FilterQuality.Low,
        )
    }
    all(a.line, Color.White, alpha = 0.32f)
}

/** Split-flap tiles in a row; changed digits flip, and on reveal the tiles flip in one after another. */
private fun drawBoard(d: DrawCtx, ink: AtmosPalette, r: Float) = with(d) {
    val tileTop = lerp(Color(0xFF26262B), ink.accent, 0.10f)
    val tileBottom = lerp(Color(0xFF151518), ink.accent, 0.06f)
    val digit = Color(0xFFF4EFE6)
    val prevChars = prev.replace("\n", "").replace(":", "")
    g.slots.forEach { sl ->
        val t = sl.tile ?: return@forEach
        val radius = CornerRadius(t.width * 0.12f)
        s.drawRoundRect(Color.Black.copy(alpha = 0.32f), Offset(t.left, t.top + t.height * 0.05f), t.size, radius)
        s.drawRoundRect(Brush.verticalGradient(listOf(tileTop, tileBottom), t.top, t.bottom), t.topLeft, t.size, radius)
        val stagger = ((r - sl.index * 0.06f) / 0.45f).coerceIn(0f, 1f)
        var old: Char? = prevChars.getOrNull(sl.index)
        var f = if (old != null && old != sl.ch) roll else 1f
        if (stagger < 1f) { old = ' '; f = stagger }
        val split = t.top + t.height / 2f
        // Static halves: new digit on top, old on the bottom until the flap lands.
        s.clipRect(t.left, t.top, t.right, split) { glyph(a.fill, sl.ch, sl.x, sl.base, digit) }
        s.clipRect(t.left, split, t.right, t.bottom) { glyph(a.fill, if (f < 1f && old != null) old else sl.ch, sl.x, sl.base, digit) }
        if (f < 1f) {
            val firstHalf = f < 0.5f
            val sy = if (firstHalf) 1f - 2f * f else 2f * f - 1f
            val ch = if (firstHalf) old ?: ' ' else sl.ch
            s.clipRect(t.left, if (firstHalf) t.top else split, t.right, if (firstHalf) split else t.bottom) {
                s.withTransform({ scale(1f, sy.coerceAtLeast(0.001f), pivot = Offset(t.center.x, split)) }) {
                    s.drawRoundRect(Brush.verticalGradient(listOf(tileTop, tileBottom), t.top, t.bottom), t.topLeft, t.size, radius)
                    glyph(a.fill, ch, sl.x, sl.base, digit)
                    s.drawRect(Color.Black.copy(alpha = 0.35f * (1f - sy)), t.topLeft, t.size)
                }
            }
        }
        s.drawRect(Color.Black.copy(alpha = 0.55f), Offset(t.left, split - 1.5f), Size(t.width, 3f))
        s.drawRect(Color.White.copy(alpha = 0.06f), Offset(t.left, split + 1.5f), Size(t.width, 1f))
        s.drawRoundRect(Color.White.copy(alpha = 0.07f), t.topLeft, Size(t.width, t.height * 0.5f), radius)
    }
}

/** Thin glowing tubes that flicker on, in a saturated version of the wallpaper's accent. */
private fun drawNeon(d: DrawCtx, ink: AtmosPalette, r: Float) = with(d) {
    val on = when {
        r < 0.12f -> 0f; r < 0.18f -> 0.75f; r < 0.26f -> 0.1f; r < 0.38f -> 1f; r < 0.44f -> 0.55f; else -> 1f
    }
    val base = app.atmos.core.color.OkLch.from(ink.accent)
    val glow = app.atmos.core.color.OkLch(0.72, maxOf(base.c, 0.19), base.h).toColor()
    val tube = app.atmos.core.color.OkLch(0.90, maxOf(base.c, 0.12), base.h).toColor()
    all(a.soft, glow, alpha = 1f * on)
    all(a.soft, glow, alpha = 0.7f * on, dy = a.size * 0.01f)
    all(a.soft, glow, alpha = 0.18f * on, dy = a.size * 0.30f) // light spilling on the scene below
    all(a.fill, tube, alpha = on)
    all(a.fill, Color.White, alpha = 0.55f * on, dy = -1f)
}

private fun drawOutline(d: DrawCtx, ink: AtmosPalette) = with(d) {
    all(a.soft, if (ink.isLight) Color.White else Color.Black, alpha = 0.18f)
    all(a.line, ink.onWallpaper)
}

// ---------------------------------------------------------------------------------------------- helpers

/** Draws the part of a screen-aligned image (e.g. the blurred wallpaper) that lies under [area]. */
private fun drawPatch(s: DrawScope, img: ImageBitmap, screenW: Int, screenH: Int, pos: WindowPos, area: Rect, blend: BlendMode, alpha: Float, shift: Offset = Offset.Zero, k: Float = 1f, filter: ColorFilter? = null) {
    // [area] is in the clock's own units; on screen it is scaled by [k] from the clock's top-left.
    val sx = img.width.toFloat() / screenW; val sy = img.height.toFloat() / screenH
    val left = ((pos.x + (area.left + shift.x) * k) * sx).roundToInt(); val top = ((pos.y + (area.top + shift.y) * k) * sy).roundToInt()
    val srcL = left.coerceIn(0, img.width - 1); val srcT = top.coerceIn(0, img.height - 1)
    val srcW = (area.width * k * sx).roundToInt().coerceIn(1, img.width - srcL)
    val srcH = (area.height * k * sy).roundToInt().coerceIn(1, img.height - srcT)
    s.drawImage(
        img, IntOffset(srcL, srcT), IntSize(srcW, srcH),
        IntOffset(area.left.roundToInt() + ((srcL - left) / (sx * k)).roundToInt(), area.top.roundToInt() + ((srcT - top) / (sy * k)).roundToInt()),
        IntSize((srcW / (sx * k)).roundToInt(), (srcH / (sy * k)).roundToInt()),
        alpha = alpha, blendMode = blend, filterQuality = FilterQuality.Low, colorFilter = filter,
    )
}

/**
 * Hardware-independent lens. Seven clipped bands sample one wallpaper texture inside the existing
 * digit mask. Variable magnification keeps the optical effect if runtime shaders are unavailable.
 */
internal fun drawRefractedPatch(
    scope: DrawScope, image: ImageBitmap, screenW: Int, screenH: Int, origin: Offset, area: Rect,
    pixelScale: Float, amount: Float, alpha: Float, colorFilter: ColorFilter? = null,
) = with(scope) {
    if (area.width <= 0f || area.height <= 0f || amount <= 0f || alpha <= 0f || pixelScale <= 0f) return@with
    val dstOffset = IntOffset((-origin.x / pixelScale).roundToInt(), (-origin.y / pixelScale).roundToInt())
    val dstSize = IntSize((screenW / pixelScale).roundToInt().coerceAtLeast(1), (screenH / pixelScale).roundToInt().coerceAtLeast(1))
    val bandCount = 7
    val strength = amount.coerceIn(0f, 1f)
    for (row in 0 until bandCount) {
        val t = 2f * (row + 0.5f) / bandCount - 1f
        val top = area.top + area.height * row / bandCount
        val bottom = area.top + area.height * (row + 1) / bandCount
        val bend = 1f - t * t * 0.68f
        clipRect(area.left, top, area.right, bottom) {
            withTransform({
                scale(1f + 0.16f * strength * bend, 1f + 0.09f * strength, pivot = area.center)
                translate(left = t * t * strength * area.height * 0.023f)
            }) {
                drawImage(image, IntOffset.Zero, IntSize(image.width, image.height), dstOffset, dstSize,
                    alpha = alpha, filterQuality = FilterQuality.Low, blendMode = BlendMode.SrcAtop, colorFilter = colorFilter)
            }
        }
    }
}

// All input coordinates are in the cropped Paper scene; the base sample is exactly under the digit.
private const val LENS_COORDINATES = """
uniform shader wall;
uniform float2 origin;
uniform float2 textureScale;
uniform float pixelScale;
uniform float amplitude;
"""

private const val GLASS_AGSL = LENS_COORDINATES + """
uniform shader glyphMask;
uniform float2 glyphOrigin;
uniform float2 glyphSize;
uniform float bevel;
uniform float incidence;
uniform float reflectivity;
uniform float reflectionSpread;
uniform float transmission;
uniform float densityWeight;
uniform float colorDensity;
float coverage(float2 p) { return float(glyphMask.eval(p).a); }
float2 edge(float2 p, float b) {
    return float2(coverage(p - float2(b, 0.0)) - coverage(p + float2(b, 0.0)),
                  coverage(p - float2(0.0, b)) - coverage(p + float2(0.0, b)));
}
half4 main(float2 p) {
    float2 local = p - glyphOrigin;
    float a = coverage(local);
    if (a < 0.004) { return half4(0.0); }
    // The contour, including the counter holes, shapes the bead's two-scale rounded shoulder.
    float2 gradient = edge(local, bevel) * 0.72 + edge(local, bevel * 0.43) * 0.28;
    float2 core = (local / max(glyphSize, float2(1.0)) - 0.5) * 2.0;
    float2 q = origin + p * pixelScale;
    float2 bend = amplitude * (core * 0.27 + gradient * 0.73);
    float3 transmitted = float3(wall.eval((q - bend - float2(0.16, -0.12) * amplitude) * textureScale).rgb);
    float radius = min(length(gradient), 1.0);
    float2 key = normalize(float2(incidence * 0.72 - 0.28, -0.88));
    float facing = max(dot(gradient, key), 0.0);
    float fresnel = reflectivity * radius * (0.27 + 0.73 * facing);
    float3 reflected = float3(wall.eval((q + gradient * reflectionSpread + key * reflectionSpread * 0.86) * textureScale).rgb);
    float3 color = mix(transmitted, mix(reflected, float3(1.0), facing * 0.12), fresnel);
    float grayValue = dot(color, float3(0.213, 0.715, 0.072));
    float3 rich = clamp(mix(float3(grayValue), color, colorDensity), float3(0.0), float3(1.0));
    float opacity = a * max(min(transmission * densityWeight, 1.0), fresnel);
    return half4(half3(rich * opacity), half(opacity));
}
"""

private const val WATER_AGSL = LENS_COORDINATES + """
uniform float level;
uniform float span;
uniform float3 waterColor;
uniform float dye;
half4 main(float2 p) {
    float depth = clamp((p.y - level) / span, 0.0, 1.0);
    float2 q = origin + p * pixelScale;
    // Broad, stable waves bend the sampled image, with no synthetic glints or moving noise.
    float2 shift = float2(sin(q.y * 0.031 + sin(q.x * 0.012) * 0.6),
                          0.43 * sin(q.x * 0.022 + q.y * 0.010));
    float3 sampleColor = float3(wall.eval((q + shift * amplitude * (0.63 + 0.37 * depth)) * textureScale).rgb);
    float3 water = float3(waterColor);
    float3 absorption = mix(float3(1.28, 0.88, 0.62), float3(1.50) - water, 0.6);
    float3 transmission = exp(-absorption * dye * (0.30 + 0.95 * depth));
    return half4(half3(sampleColor * transmission + water * (1.0 - transmission) * 0.78), 1.0);
}
"""

@androidx.annotation.RequiresApi(33)
private fun RuntimeShader.alignScene(stage: ClockStage, pos: WindowPos, k: Float) {
    val scene = stage.scene ?: return
    setFloatUniform("origin", pos.x, pos.y)
    setFloatUniform("textureScale", scene.width.toFloat() / stage.screenWidth.coerceAtLeast(1),
        scene.height.toFloat() / stage.screenHeight.coerceAtLeast(1))
    setFloatUniform("pixelScale", k)
}

private fun lensShader(scene: android.graphics.Bitmap?, program: String): RuntimeShader? {
    if (scene == null || Build.VERSION.SDK_INT < 33) return null
    return runCatching {
        val wall = BitmapShader(scene, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        wall.setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        RuntimeShader(program).apply { setInputShader("wall", wall) }
    }.getOrNull()
}

/** Stable, balanced light and dark pigment particles. No alpha holes in the paint. */
private fun grainTile(): ImageBitmap {
    val n = 96
    val rnd = java.util.Random(7)
    val px = IntArray(n * n) {
        val tone = if (rnd.nextBoolean()) 0xFFFFFF else 0
        (rnd.nextInt(15) shl 24) or tone
    }
    return android.graphics.Bitmap.createBitmap(px, n, n, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}
