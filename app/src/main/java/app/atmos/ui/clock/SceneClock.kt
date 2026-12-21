package app.atmos.ui.clock

import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import app.atmos.ui.MotionBudget
import app.atmos.ui.glass.ShaderProgram
import kotlinx.coroutines.flow.first

import android.graphics.BitmapShader
import android.graphics.Shader
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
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
import app.atmos.core.motion.LocalMotionScale
import app.atmos.ui.common.LocalSettings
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
    /** Liquid Glass finish: 0 = clear and refracting, 1 = frosted (soft blurry reflection). */
    glassFinish: Float = 0.25f,
    /** Submerged: water keeps flowing while Home is visible (false: settles after each reveal). */
    waterFlow: Boolean = true,
    /** Submerged: the water sloshes when the phone moves. */
    waterReacts: Boolean = true,
    /** False while the drawer, Station or another app covers the clock: motion loops pause. */
    active: () -> Boolean = { true },
    perspectiveStrength: Float = 0.70f,
    perspectiveSurface: app.atmos.ui.home.SpatialClockSurface? = null,
    /** A composed style for this wallpaper; null draws the fixed face. */
    style: ClockStyle? = null,
    /** Changed digits slide and soften into the next minute (also needs launcher motion). */
    digitMotion: Boolean = true,
    /** Liquid glass and Submerged: 0..1 lift of the colour seen through the digits. */
    glassVibrancy: Float = LocalSettings.current.clockGlassVibrancy,
    /** Liquid glass and Submerged: 0..1 lit edge, inner light and bloom (off in low power). */
    glassGlow: Float = LocalSettings.current.clockGlassGlow,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val partBoost = if (part != ClockPart.Both && mode == ClockMode.Balanced) 1.25f else 1f
    val sizePx = with(density) { (face.sizeSp(mode) * (style?.size ?: 1f) * scale * partBoost).sp.toPx() }
    val spec = style?.font() ?: face.font(mode)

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
    val stacked = part == ClockPart.Both && (style?.stacked ?: face.stacked(mode))
    val text = when (part) { ClockPart.Hours -> hh; ClockPart.Minutes -> mm; ClockPart.Both -> if (stacked) "$hh\n$mm" else "$hh:$mm" }

    // Digit motion: when the minute turns, each changed digit (rightmost first, slightly staggered)
    // slides up and softens away while the next one rises in and sharpens. Only on a change; with
    // motion off it is instant. [roll] is linear time; each slot eases its own window of it.
    var shown by remember { mutableStateOf(text) }
    var previous by remember { mutableStateOf(text) }
    val roll = remember { Animatable(1f) }
    val motionScale = LocalMotionScale.current
    val animateDigits by androidx.compose.runtime.rememberUpdatedState(digitMotion && motionScale > 0f)
    val digitMillis by androidx.compose.runtime.rememberUpdatedState(
        ((if (face == ClockFace.Board) 900f else 700f) / motionScale.coerceAtLeast(0.05f)).toInt().coerceIn(160, 2400))
    LaunchedEffect(text) {
        if (text != shown) {
            previous = shown; shown = text
            if (!animateDigits) { roll.snapTo(1f); return@LaunchedEffect }
            roll.snapTo(0f)
            roll.animateTo(1f, androidx.compose.animation.core.tween(digitMillis, easing = androidx.compose.animation.core.LinearEasing))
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

    val launcherMotion = LocalMotionScale.current
    val waterMotion = glassLook.waterMotion.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f
    var waterTime by remember { mutableFloatStateOf(0f) }
    var slosh by remember { mutableFloatStateOf(0f) }
    var sloshPhase by remember { mutableFloatStateOf(0f) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val resumed by lifecycle.currentStateFlow.collectAsState()
    val running = resumed.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    val isActive by rememberUpdatedState(active)
    LaunchedEffect(face, revealKey, lowPower, waterMotion, launcherMotion, waterFlow, waterReacts, running) {
        if (face != ClockFace.Water || waterMotion == 0f || lowPower || launcherMotion <= 0f || !running) return@LaunchedEffect
        var last = withFrameNanos { it }
        var lastTilt = tilt()
        var t = 0f
        slosh = 0f
        while (waterFlow || t < 5f) {
            if (!isActive()) {
                snapshotFlow { isActive() }.first { it }
                last = withFrameNanos { it }
                lastTilt = tilt()
            }
            kotlinx.coroutines.delay(MotionBudget.waterDelayMs(t, slosh))
            val tick = withFrameNanos { it }
            val dt = ((tick - last) / 1e9f).coerceIn(0f, 0.1f)
            last = tick
            t += dt
            // Moving the phone stirs the surface; it settles again within a couple of seconds.
            if (waterReacts) {
                val now = tilt()
                val move = kotlin.math.abs(now.x - lastTilt.x) + kotlin.math.abs(now.y - lastTilt.y)
                slosh = (slosh * (1f - 1.4f * dt) + move * 5f).coerceIn(0f, 1f)
                sloshPhase += (now.x - lastTilt.x) * 3f + dt * slosh * 4f
                lastTilt = now
            }
            waterTime = t
        }
    }

    val geo = remember(atlas, shown, face, align, style?.tracking) { geometry(atlas, shown, face, align, style?.tracking) }
    val change = remember(geo, previous, shown) { DigitChange(geo, previous, shown) }
    val look = remember(style) { style?.let(::lookOf) ?: Look.NONE }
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
    val glass = remember(glassLook, stage?.subjectCoverage, halo) {
        glassMaterial(glassLook, stage?.subjectCoverage ?: 0f, halo)
    }

    // Vibrancy and glow (glass and water faces only). The glow's masks are made once per atlas, off the
    // main thread; until they exist the face draws without bloom and inner light.
    val glowFace = face == ClockFace.Glass || face == ClockFace.Water
    val vibAmount = if (glowFace) glassVibrancy.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f else 0f
    val glowAmount = if (glowFace && !lowPower) glassGlow.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f else 0f
    var glowMasks by remember(atlas, glowAmount > 0f) {
        mutableStateOf(if (glowAmount > 0f) GlowAtlas.cached(atlas) else null)
    }
    LaunchedEffect(atlas, glowAmount > 0f) {
        if (glowAmount <= 0f || glowMasks != null) return@LaunchedEffect
        val built = runCatching { withContext(Dispatchers.Default) { GlowAtlas.of(atlas) } }.getOrNull() ?: return@LaunchedEffect
        glowMasks = built
    }
    val caustics = remember(face, glowAmount > 0f) {
        if (face == ClockFace.Water && glowAmount > 0f && Build.VERSION.SDK_INT >= 33) runCatching { ShaderProgram(CAUSTIC_AGSL) }.getOrNull() else null
    }
    val tone = remember { ToneMemo() }
    val filters = remember { FilterMemo() }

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
        val native = drawContext.canvas.nativeCanvas
        val skew = style?.appliedSkew ?: 0f
        val rotation = style?.appliedRotation ?: 0f
        val opacity = style?.opacity?.coerceIn(0.35f, 1f) ?: 1f
        val restoreTo = native.save()
        if (skew != 0f || rotation != 0f) {
            // Perspective that follows the photo's lines, about the clock's centre.
            native.translate(size.width / 2f, size.height / 2f)
            native.rotate(rotation)
            native.skew(skew, 0f)
            native.translate(-size.width / 2f, -size.height / 2f)
        }
        if (opacity < 0.99f) native.saveLayerAlpha(-size.width * 0.5f, -size.height * 0.6f, size.width * 1.5f, size.height * 1.6f,
            (opacity * 255).roundToInt())
        val d = DrawCtx(this, atlas, geo, change, roll.value, stacked, look, filters)
        if (halo > 0.02f && face != ClockFace.Window && face != ClockFace.Lane) {
            // Readability: a soft glow in the opposite tone, as wide as the background needs.
            val hc = if (ink.isLight) Color.White else Color.Black
            if (k != 1f) drawContext.transform.scale(k, k, Offset.Zero)
            val spread = atlas.size * 0.025f
            val haloK = if (face == ClockFace.Glass) 0.6f else 1f
            d.all(atlas.soft, hc, alpha = 0.42f * halo * haloK)
            // A fine opposing keyline preserves the stroke on a split light/dark scene without a plate.
            d.all(atlas.line, hc, alpha = 0.44f * halo)
            d.all(atlas.soft, hc, alpha = 0.28f * halo, dx = spread, dy = spread)
            d.all(atlas.soft, hc, alpha = 0.28f * halo, dx = -spread, dy = -spread)
            if (k != 1f) drawContext.transform.scale(1f / k, 1f / k, Offset.Zero)
        }
        // What is behind the clock: its tone sets how much vibrancy lifts and the glow's colour.
        val behind = if (glowFace) tone.at(stage, pos, geo.width * k, geo.height * k) else null
        val luma = behind?.luma ?: if (ink.isLight) 0.68f else 0.30f
        val vib = clockVibrancy(vibAmount, luma)
        val glow = GlowPass(glowAmount, clockBloom(glowAmount, luma), glowMasks, stage?.lightSide ?: 0f)
        if (k != 1f) drawContext.transform.scale(k, k, Offset.Zero)
        when (face) {
            ClockFace.Poster -> drawPoster(d, ink, mode)
            ClockFace.Monolith -> drawMonolith(d, ink, tilt(), r, stage?.lightSide ?: 0f, lowPower)
            ClockFace.Glass -> drawGlass(d, ink, stage, pos, stage?.lightSide ?: 0f, k, glass, lens, glassRefraction,
                if (vib.identity) photoDensityFilter else filters.of(vib, colorDensity),
                glassOutlineContrast(glassLook, halo, stage?.scene != null), glassFinish,
                vib, glow.copy(tint = tone.tint(ink.accent, water = false)))
            ClockFace.Cloud -> drawCloud(d, ink, r, time)
            ClockFace.Water -> {
                val seconds = if (lowPower || launcherMotion <= 0f) 0f else waterTime
                // A gentle continuous flow, a swell after each reveal, and slosh when the phone moves.
                val flow = if (waterFlow && seconds > 0f) 0.32f * waterMotion else 0f
                val swell = max(waterRippleMotion(seconds, waterMotion), flow)
                val ripple = (swell + slosh * 0.7f * waterMotion).coerceIn(0f, 1.2f)
                // Caustics only while the water is actually moving: never on a still Home.
                val causticAmount = if (seconds > 0f && (waterFlow || seconds < 5f)) (swell * 4f + slosh * waterMotion).coerceIn(0f, 1f) else 0f
                drawWater(d, ink, stage, pos, lens, k, density.density, glassLook, ripple, seconds * 1.6f + sloshPhase + tilt().x * 1.2f,
                    vib, if (vib.identity) null else filters.of(vib, 1f),
                    glow.copy(tint = tone.tint(waterColor(glassLook, stage, ink), water = true)), caustics, causticAmount)
            }
            ClockFace.Lane -> drawPerspective(d, ink, stage, pos, k, perspectiveStrength, perspectiveSurface)
            ClockFace.Board -> drawBoard(d, ink, r)
            ClockFace.Neon -> drawNeon(d, ink, r)
            ClockFace.Outline -> drawOutline(d, ink)
            ClockFace.Window -> drawWindow(d, ink, stage, pos, k)
        }
        native.restoreToCount(restoreTo)
    }
}

/**
 * The style values the faces read while drawing. [NONE] reproduces the fixed faces exactly.
 * [shadowX]/[shadowY] are the shadow's offset as a fraction of the type size.
 */
private class Look(val styled: Boolean, val shadowX: Float, val shadowY: Float, val shadow: Float, val gradient: Float, val keyline: Float) {
    companion object { val NONE = Look(false, 0f, 0.025f, 0.5f, 0.5f, 0f) }
}

private fun lookOf(style: ClockStyle): Look {
    val reach = 0.012f + 0.03f * style.shadow.coerceIn(0f, 1f)
    return Look(true, kotlin.math.cos(style.shadowAngle) * reach, sin(style.shadowAngle) * reach,
        style.shadow.coerceIn(0f, 1f), style.gradient.coerceIn(0f, 1f),
        // Heavier outlines on a solid face read as a fine keyline around the paint.
        ((style.outline - 0.022f) * 14f).coerceIn(0f, 0.55f))
}

// ---------------------------------------------------------------------------------------------- layout

private fun geometry(a: DigitAtlas, text: String, face: ClockFace, align: Float, trackingOverride: Float? = null): Geometry {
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
    val tracking = trackingOverride?.let { it * a.size }
        ?: when (face) { ClockFace.Poster, ClockFace.Monolith, ClockFace.Lane -> -0.012f * a.size; ClockFace.Neon, ClockFace.Outline -> 0.01f * a.size; else -> 0f }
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

/** Slot matching and stagger depend on the time text, never on the animation frame. */
private class DigitChange(private val g: Geometry, prev: String, text: String) {
    /** The character each slot showed before, lined up from the right of its line (9:59 → 10:00 keeps the minutes aligned). */
    private val old = arrayOfNulls<Char>(g.slots.size)
    val start = FloatArray(g.slots.size)
    val span: Float

    init {
        val before = prev.split('\n')
        var i = 0
        text.split('\n').forEachIndexed { li, line ->
            val p = before.getOrNull(li).orEmpty()
            line.forEachIndexed { ci, c ->
                // The board has no slot for the colon.
                if (i < g.slots.size && g.slots[i].ch == c) { old[i] = p.getOrNull(p.length - line.length + ci); i++ }
            }
        }
        var rank = 0
        for (k in g.slots.indices.reversed()) {
            val o = old[k]
            if (o != null && o != g.slots[k].ch) { start[k] = rank * STAGGER; rank++ }
        }
        span = 1f - (rank - 1).coerceAtLeast(0) * STAGGER
    }

    /** The digit in slot [k] before the change, or null when it did not change. */
    fun before(k: Int): Char? = old[k]?.takeIf { it != g.slots[k].ch }
}

private class DrawCtx(
    val s: DrawScope, val a: DigitAtlas, val g: Geometry, private val change: DigitChange, val roll: Float, val stacked: Boolean,
    val look: Look, private val filters: FilterMemo,
) {
    /** While drawing a digit in motion: 0 = sharp, 1 = fully softened. Read by [glyph]. */
    var fading = 0f

    fun before(k: Int) = change.before(k)

    /** Eased progress of slot [k]'s change, 0..1. */
    fun progress(k: Int): Float {
        if (roll >= 1f) return 1f
        val t = ((roll - change.start[k]) / change.span).coerceIn(0f, 1f)
        val u = 1f - t
        return 1f - u * u * u
    }

    /** Calls [draw] for every visible character, including the outgoing one while a digit changes. */
    inline fun each(draw: (ch: Char, x: Float, base: Float, alpha: Float, dy: Float, slot: Slot) -> Unit) {
        val dist = a.capHeight * 0.6f
        g.slots.forEachIndexed { k, sl ->
            val was = before(k)
            val p = if (was != null) progress(k) else 1f
            if (was != null && p < 1f) {
                fading = p
                draw(was, sl.x, sl.base, 1f - p, -p * dist, sl)
                fading = 1f - p
                draw(sl.ch, sl.x, sl.base, p, (1f - p) * dist, sl)
                fading = 0f
            } else draw(sl.ch, sl.x, sl.base, 1f, 0f, sl)
        }
    }

    fun glyph(map: Map<Char, Glyph>, ch: Char, x: Float, base: Float, color: Color, alpha: Float = 1f, dx: Float = 0f, dy: Float = 0f, blend: BlendMode = BlendMode.SrcOver,
        softens: Boolean = map !== a.soft) {
        val gl = map[ch] ?: return
        if (alpha <= 0.003f) return
        // A digit in motion trades its sharp mask for the soft one: a cheap blur-fade.
        val soften = if (softens) fading else 0f
        val tint = filters.tint(color)
        if (soften < 0.98f) s.drawImage(
            gl.image, IntOffset.Zero, IntSize(gl.image.width, gl.image.height),
            IntOffset((x + gl.dx + dx).roundToInt(), (base + gl.dy + dy).roundToInt()), IntSize(gl.w, gl.h),
            alpha = (alpha * (1f - 0.85f * soften)).coerceIn(0f, 1f), colorFilter = tint, blendMode = blend, filterQuality = FilterQuality.Low,
        )
        if (soften > 0.02f) {
            val sg = a.soft[ch] ?: return
            s.drawImage(
                sg.image, IntOffset.Zero, IntSize(sg.image.width, sg.image.height),
                IntOffset((x + sg.dx + dx).roundToInt(), (base + sg.dy + dy).roundToInt()), IntSize(sg.w, sg.h),
                alpha = (alpha * 0.9f * soften).coerceIn(0f, 1f), colorFilter = tint, blendMode = blend, filterQuality = FilterQuality.Low,
            )
        }
    }

    /** All characters in one call: [map] masks tinted [color], shifted by (dx, dy). */
    fun all(map: Map<Char, Glyph>, color: Color, alpha: Float = 1f, dx: Float = 0f, dy: Float = 0f, blend: BlendMode = BlendMode.SrcOver,
        softens: Boolean = map !== a.soft) =
        each { ch, x, base, al, rdy, _ -> glyph(map, ch, x, base, color, alpha * al, dx, dy + rdy, blend, softens) }

    val bounds: Rect get() = Rect(-a.size * 0.5f, -a.size * 0.5f, g.width + a.size * 0.5f, g.height + a.size * 0.8f)

    /** An offscreen layer: draw masks, then fill them with SrcIn. */
    inline fun layer(alpha: Float = 1f, block: () -> Unit) {
        val c = s.drawContext.canvas
        c.saveLayer(bounds, Paint().apply { this.alpha = alpha })
        block()
        c.restore()
    }
}

/** Share of the digit-motion time by which each further changed digit starts later. */
private const val STAGGER = 0.14f

private fun darker(c: Color, f: Float) = lerp(c, Color.Black, f)
private fun lighter(c: Color, f: Float) = lerp(c, Color.White, f)

// ---------------------------------------------------------------------------------------------- faces

private fun drawPoster(d: DrawCtx, ink: AtmosPalette, mode: ClockMode) = with(d) {
    val gk = look.gradient / 0.5f
    fun mix(to: Color, f: Float) = lerp(ink.onWallpaper, to, (f * gk).coerceIn(0f, 1f))
    val (top, bottom) = when (mode) {
        ClockMode.Expressive -> mix(ink.accent, 0.38f) to mix(ink.accentAlt, 0.62f)
        ClockMode.Balanced -> mix(ink.accent, 0.35f) to mix(ink.accent, 0.6f)
        ClockMode.Subtle -> ink.onWallpaper to mix(ink.accent, 0.25f)
    }
    val shade = if (ink.isLight) Color.White else Color.Black
    all(a.soft, shade, alpha = (if (ink.isLight) 0.45f else 0.32f) * look.shadow / 0.5f, dx = a.size * look.shadowX, dy = a.size * look.shadowY)
    if (look.keyline > 0f) all(a.line, shade, alpha = look.keyline)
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
private fun drawGlass(d: DrawCtx, ink: AtmosPalette, stage: ClockStage?, pos: WindowPos, light: Float, k: Float, glass: GlassMaterial, lens: ShaderProgram?, refraction: Float, photoFilter: ColorFilter?, contrast: Float, finish: Float = 0.25f,
    vib: ClockVibrancy = ClockVibrancy.IDENTITY, glow: GlowPass = GlowPass.OFF) = with(d) {
    val darkInk = ink.isLight
    val edgeInk = if (darkInk) Color.Black else Color.White
    glowAround(glow)
    var lensDrawn = false
    all(a.soft, if (darkInk) Color.White else Color.Black, alpha = 0.32f * contrast * (if (look.styled) look.shadow / 0.5f else 1f),
        dx = if (look.styled) a.size * look.shadowX * 0.7f else 0f, dy = if (look.styled) a.size * look.shadowY * 0.7f else a.size * 0.018f)
    layer {
        all(a.fill, Color.White)
        val scene = stage?.sceneImage
        val photo = scene ?: stage?.blur
        if (photo != null && stage != null) {
            // Finish: Clear shows the sharp picture through the glass; Frosted is the soft, blurry
            // reflection of what is behind it (the pre-0.13 look). Colour always comes from the photo.
            drawGlassWallpaperBody(s, photo, stage.blur, stage.screenWidth, stage.screenHeight,
                Offset(pos.x, pos.y), bounds, k, max(glass.photoFrost, finish.coerceIn(0f, 1f)), photoFilter)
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
                lens.setVibrancy(vib)
                lens.setFloatUniform("glow", glow.amount)
                lens.setFloatUniform("glowColor", glow.tint.red, glow.tint.green, glow.tint.blue)
                lensDrawn = true
                each { ch, x, base, alpha, dy, _ ->
                    val glyph = a.fill[ch] ?: return@each
                    if (alpha <= 0.003f) return@each
                    val gx = (x + glyph.dx).roundToInt().toFloat()
                    val gy = (base + glyph.dy + dy).roundToInt().toFloat()
                    lens.setInputShader("glyphMask", glyph.maskShader)
                    lens.setFloatUniform("glyphOrigin", gx, gy)
                    lens.setFloatUniform("glyphSize", glyph.w.toFloat(), glyph.h.toFloat())
                    s.drawRect(lens.brush, Offset(gx, gy), Size(glyph.w.toFloat(), glyph.h.toFloat()),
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
            // A light glaze from the wallpaper's own colours gives the frosted finish body, so the digits
            // read on busy photos without turning into flat paint.
            val glaze = glass.pigment * (0.10f + 0.40f * finish.coerceIn(0f, 1f))
            if (glaze > 0.01f) {
                val top = lerp(ink.onWallpaper, ink.accent, 0.35f + glass.chromaticRim)
                val bottom = lerp(ink.onWallpaper, ink.accentAlt, 0.30f + glass.chromaticRim * 0.65f)
                s.drawRect(Brush.verticalGradient(0f to top.copy(alpha = glaze), 1f to bottom.copy(alpha = glaze * 0.8f),
                    startY = 0f, endY = g.height), bounds.topLeft, bounds.size, blendMode = BlendMode.SrcAtop)
            }
        } else {
            // Android may not expose the system wallpaper's pixels. Let that wallpaper show
            // through instead of replacing it with a solid opposite-colored digit.
            s.drawRect(ink.glassTint.copy(alpha = (0.045f + glass.pigment * 0.17f).coerceAtMost(0.20f)),
                bounds.topLeft, bounds.size, blendMode = BlendMode.SrcIn)
        }
        // The lens draws its own specular line from the true contour normal.
        glowWithin(glow, specular = !lensDrawn)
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
    if (glass.gleam > 0f) layer(alpha = (glass.gleam * (1f + 0.45f * glow.amount)).coerceAtMost(1f)) {
        all(a.fill, rim)
        all(a.fill, Color.White, dx = -lx * off, dy = off, blend = BlendMode.DstOut)
    }
    layer(alpha = 0.13f + 0.38f * contrast) {
        all(a.fill, Color.Black)
        all(a.fill, Color.Black, dx = lx * off, dy = -off, blend = BlendMode.DstOut)
    }
    // Keep the contour at the edge, separate from the decorative Fresnel and glass density.
    all(a.line, edgeInk, alpha = 0.78f * contrast)
}

/** One frame's glow: [amount] 0..1 (0 = none), [bloom] its adapted halo strength, and the light's side. */
private data class GlowPass(val amount: Float, val bloom: Float, val masks: GlowAtlas?, val light: Float, val tint: Color = Color.White) {
    companion object { val OFF = GlowPass(0f, 0f, null, 0f) }
}

private fun lightX(light: Float) = if (light > 0.2f) 1f else if (light < -0.2f) -1f else 0.4f

/** Light the glass gives off around itself: a wide bloom and a close glow, screened onto the wallpaper. */
private fun DrawCtx.glowAround(glow: GlowPass) {
    if (glow.amount <= 0f) return
    glow.masks?.let { all(it.bloom, glow.tint, alpha = (0.66f * glow.bloom).coerceAtMost(1f), blend = BlendMode.Screen, softens = false) }
    all(a.soft, glow.tint, alpha = 0.30f * glow.amount, blend = BlendMode.Screen, softens = false)
}

/**
 * Light inside the glass, drawn into a glyph layer (SrcAtop keeps it within the digits): a soft inner
 * light along the contour and, without the lens shader, a thin specular line on the side facing the light.
 */
private fun DrawCtx.glowWithin(glow: GlowPass, specular: Boolean) {
    if (glow.amount <= 0f) return
    glow.masks?.let { all(it.inner, lighter(glow.tint, 0.35f), alpha = 0.58f * glow.amount, blend = BlendMode.SrcAtop, softens = false) }
    if (specular) {
        val lx = lightX(glow.light)
        val off = max(1.6f, a.size * 0.009f) * 1.2f
        all(a.line, Color.White, alpha = 0.62f * glow.amount, dx = lx * off, dy = -off, blend = BlendMode.SrcAtop, softens = false)
    }
}

/** Moving caustics just around the submerged digits, masked by each digit's bloom. */
@androidx.annotation.RequiresApi(33)
private fun DrawCtx.drawCaustics(glow: GlowPass, shader: ShaderProgram, amount: Float, phase: Float, level: Float, tint: Color) {
    val masks = glow.masks ?: return
    // Offset past the pattern's symmetric start, where its filaments line up in a grid.
    shader.setFloatUniform("phase", phase * 0.42f + 11f)
    shader.setFloatUniform("cell", a.size * 0.62f)
    shader.setFloatUniform("level", level)
    shader.setFloatUniform("band", g.height * 0.45f)
    shader.setFloatUniform("tint", tint.red, tint.green, tint.blue)
    shader.setFloatUniform("amount", (amount * glow.amount * 1.1f).coerceAtMost(1f))
    // Caustics form under the surface only: the shader never runs above it.
    val top = level - g.height * 0.45f * 0.25f
    each { ch, x, base, alpha, dy, _ ->
        val m = masks.bloom[ch] ?: return@each
        val mask = masks.bloomShader(ch) ?: return@each
        if (alpha <= 0.003f) return@each
        val ox = (x + m.dx).roundToInt().toFloat()
        val oy = (base + m.dy + dy).roundToInt().toFloat()
        val from = max(oy, top)
        if (from >= oy + m.h) return@each
        shader.setInputShader("mask", mask)
        shader.setFloatUniform("maskOrigin", ox, oy)
        shader.setFloatUniform("maskScale", m.w.toFloat() / m.image.width.coerceAtLeast(1))
        s.drawRect(shader.brush, Offset(ox, from), Size(m.w.toFloat(), oy + m.h - from), alpha = alpha, blendMode = BlendMode.Screen)
    }
}

/** What is behind the clock, re-read only when the clock moves by a few pixels or the photo changes. */
private class ToneMemo {
    private var read: SceneRead? = null
    private var key = Long.MIN_VALUE
    private var value: ClockTone? = null

    fun at(stage: ClockStage?, pos: WindowPos, w: Float, h: Float): ClockTone? {
        val r = stage?.read ?: run { read = null; value = null; return null }
        val sw = stage.screenWidth.coerceAtLeast(1).toFloat()
        val sh = stage.screenHeight.coerceAtLeast(1).toFloat()
        fun q(v: Float) = (v / 24f).roundToInt().toLong() and 0xFFFF
        val key = q(pos.x) or (q(pos.y) shl 16) or (q(w) shl 32) or (q(h) shl 48)
        if (r === read && key == this.key) return value
        val m = h * 0.35f
        value = r.toneIn((pos.x - m) / sw, (pos.y - m) / sh, (pos.x + w + m) / sw, (pos.y + h + m) / sh)
        read = r
        this.key = key
        return value
    }

    private var tintFrom: ClockTone? = null
    private var tintBase = Color.Unspecified
    private var tintWater = false
    private var tint = Color.White

    /** The glow's colour for the last tone read, made again only when its inputs change. */
    fun tint(fallback: Color, water: Boolean): Color {
        if (tintFrom === value && tintBase == fallback && tintWater == water && tintBase != Color.Unspecified) return tint
        tint = clockGlowTint(value, fallback, mix = if (water) fallback else null)
        tintFrom = value; tintBase = fallback; tintWater = water
        return tint
    }
}

/** The vibrancy colour filter for the paths without a runtime shader, rebuilt only when it changes. */
private class FilterMemo {
    // A whole pass of digits usually shares one tint. Bound animated colours as well.
    private val tints = android.util.LongSparseArray<ColorFilter>(16)

    fun tint(color: Color): ColorFilter {
        val key = color.value.toLong()
        tints[key]?.let { return it }
        if (tints.size() >= 16) tints.clear()
        return ColorFilter.tint(color).also { tints.put(key, it) }
    }

    private var vib: ClockVibrancy? = null
    private var extra = Float.NaN
    private var filter: ColorFilter? = null

    fun of(v: ClockVibrancy, extraSaturation: Float): ColorFilter {
        filter?.let { if (v == vib && extraSaturation == extra) return it }
        return ColorFilter.colorMatrix(v.matrix(extraSaturation)).also { filter = it; vib = v; extra = extraSaturation }
    }
}

@androidx.annotation.RequiresApi(33)
private fun ShaderProgram.setVibrancy(v: ClockVibrancy) {
    setFloatUniform("vibSaturation", v.saturation)
    setFloatUniform("vibContrast", v.contrast)
    setFloatUniform("vibPivot", v.pivot)
    setFloatUniform("vibLift", v.lift)
}

/** Draw inside an existing digit mask; frost is a second photo sample, never a black or white wash. */
internal fun drawGlassWallpaperBody(scope: DrawScope, photo: ImageBitmap, blur: ImageBitmap?, screenW: Int, screenH: Int,
    origin: Offset, bounds: Rect, pixelScale: Float, frost: Float, filter: ColorFilter? = null) {
    val pos = WindowPos().apply { x = origin.x; y = origin.y }
    if (blur != null && blur !== photo && frost > 0.003f) {
        // Frost first, then the sharp photo over it: more frost, less of the sharp picture.
        drawPatch(scope, blur, screenW, screenH, pos, bounds, BlendMode.SrcIn, 1f, k = pixelScale, filter = filter)
        drawPatch(scope, photo, screenW, screenH, pos, bounds, BlendMode.SrcAtop, (1f - frost.coerceIn(0f, 1f)).coerceIn(0.05f, 1f), k = pixelScale, filter = filter)
    } else {
        drawPatch(scope, photo, screenW, screenH, pos, bounds, BlendMode.SrcIn, 1f, k = pixelScale, filter = filter)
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

/** Photo-derived transmission and glancing reflections, drawn only inside the glyph masks. */
private fun drawWater(
    d: DrawCtx, ink: AtmosPalette, stage: ClockStage?, pos: WindowPos, shader: ShaderProgram?,
    k: Float, dens: Float, look: GlassLook, ripple: Float, phase: Float,
    vib: ClockVibrancy = ClockVibrancy.IDENTITY, vibFilter: ColorFilter? = null, glow: GlowPass = GlowPass.OFF,
    caustics: ShaderProgram? = null, causticAmount: Float = 0f,
) = with(d) {
    val read = stage?.read
    val water = waterColor(look, stage, ink)
    val depth = look.waterDepth.coerceIn(0f, 1f)
    val dye = (look.waterDye * (0.36f + depth * 1.06f)).coerceIn(0f, 1f)
    val lens = look.waterLens.coerceIn(0f, 1f)
    val gloss = look.waterGloss.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0.60f
    val base = lerp(ink.onWallpaper, water, 0.27f * dye)
    val contrast = if (ink.isLight) Color.White else Color.Black
    val position = read?.horizon?.let { (it * (stage?.screenHeight ?: 1) - pos.y) / (k * g.height.coerceAtLeast(1f)) }
    val fraction = waterlineFraction(look.waterlineMode, position, look.waterlinePosition)
    val level = (fraction ?: 0f) * g.height
    val swell = if (fraction == null) 0f else (a.capHeight * 0.024f).coerceAtLeast(1f) * (0.42f + ripple)
    val waveWidth = (a.capHeight * 1.40f).coerceAtLeast(1f)
    val crestPhase = sin(phase) * ripple * 2.7f
    fun crest(x: Float) = level + swell * sin(x / waveWidth * 6.2831853f + crestPhase)
    val deep = lerp(base, water, 0.80f * dye)
    val photo = stage?.sceneImage
    glowAround(glow)
    if (Build.VERSION.SDK_INT >= 33 && caustics != null && causticAmount > 0.003f && glow.amount > 0f) {
        drawCaustics(glow, caustics, causticAmount, phase, if (fraction != null) level else -1e5f, lighter(glow.tint, 0.4f))
    }
    all(a.soft, contrast, alpha = 0.26f, dy = a.size * 0.02f)
    layer {
        all(a.fill, Color.White)
        s.drawRect(Brush.verticalGradient(0f to base, (fraction ?: 0.03f) to base,
            1f to deep, startY = 0f, endY = g.height.coerceAtLeast(1f)),
            bounds.topLeft, bounds.size, blendMode = BlendMode.SrcIn)
        if (photo != null && Build.VERSION.SDK_INT >= 33 && shader != null) {
            shader.alignScene(stage, pos, k)
            shader.setFloatUniform("level", level)
            shader.setFloatUniform("swell", swell)
            shader.setFloatUniform("waveWidth", waveWidth)
            shader.setFloatUniform("crestPhase", crestPhase)
            shader.setFloatUniform("surfaceVisible", if (fraction == null) 0f else 1f)
            shader.setFloatUniform("span", g.height.coerceAtLeast(1f))
            shader.setFloatUniform("amplitude", (a.size * k * 0.16f).coerceIn(2f, 34f) * lens)
            shader.setFloatUniform("dye", dye)
            shader.setFloatUniform("gloss", gloss)
            shader.setFloatUniform("ripple", ripple)
            shader.setFloatUniform("phase", phase)
            shader.setFloatUniform("waterColor", water.red, water.green, water.blue)
            shader.setVibrancy(vib)
            s.clipRect(bounds.left, if (fraction != null) level - swell - 2f else bounds.top, bounds.right, bounds.bottom) {
                s.drawRect(shader.brush, bounds.topLeft, bounds.size,
                    alpha = 0.89f, blendMode = BlendMode.SrcAtop)
            }
        } else {
            // Older devices still have a waterline, bent sample and a moving reflected highlight.
            if (stage != null && photo != null) {
                val wet = Rect(bounds.left, if (fraction != null) level else bounds.top, bounds.right, bounds.bottom)
                // Take the displaced photo through the same existing mask, not a tint plate.
                drawRefractedPatch(s, photo, stage.screenWidth, stage.screenHeight, Offset(pos.x, pos.y),
                    wet, k, lens, 0.69f * lens, colorFilter = vibFilter, wave = ripple * sin(phase))
                if (gloss > 0.003f) {
                    val reflectionBand = Rect(wet.left, wet.top, wet.right,
                        (wet.top + g.height * 0.40f).coerceAtMost(wet.bottom))
                    val canvas = s.drawContext.canvas
                    canvas.saveLayer(reflectionBand, Paint().apply { blendMode = BlendMode.SrcAtop; alpha = gloss * 0.37f })
                    drawPatch(s, photo, stage.screenWidth, stage.screenHeight, pos, reflectionBand, BlendMode.SrcOver,
                        1f, shift = Offset(g.width * 0.038f * (1f + ripple * sin(phase)), -g.height * 0.17f), k = k)
                    s.drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.56f),
                        0.30f to Color.White.copy(alpha = 0.74f), 1f to Color.Transparent,
                        startY = reflectionBand.top, endY = reflectionBand.bottom), reflectionBand.topLeft,
                        reflectionBand.size, blendMode = BlendMode.DstIn)
                    canvas.restore()
                }
            }
            // Soft cap on the reflected light, even when Android doesn't expose the photo pixels.
            if (gloss > 0.003f) {
                val top = if (fraction == null) 0f else level
                val sheenH = g.height * 0.34f
                s.drawRect(Brush.verticalGradient(0f to lighter(water, 0.73f).copy(alpha = gloss * 0.29f),
                    0.32f to lighter(water, 0.53f).copy(alpha = gloss * 0.18f), 1f to Color.Transparent,
                    startY = top, endY = top + sheenH), Offset(bounds.left, top), Size(bounds.width, sheenH),
                    blendMode = BlendMode.SrcAtop)
            }
        }
        if (fraction != null) {
            // The crest belongs to the surface: it never sticks to the rectangle outside the type.
            val ridge = Path().apply {
                moveTo(bounds.left, crest(bounds.left))
                for (i in 1..28) {
                    val x = bounds.left + bounds.width * i / 28f
                    lineTo(x, crest(x))
                }
            }
            val thin = (dens / k).coerceIn(0.5f, (a.capHeight * 0.12f).coerceAtLeast(0.5f))
            s.drawPath(ridge, deeperWaterEdge(water).copy(alpha = 0.33f + 0.20f * gloss),
                style = androidx.compose.ui.graphics.drawscope.Stroke(thin * 3f), blendMode = BlendMode.SrcAtop)
            s.drawPath(ridge, lighter(water, 0.74f).copy(alpha = 0.28f + 0.39f * gloss),
                style = androidx.compose.ui.graphics.drawscope.Stroke(thin * 1.3f), blendMode = BlendMode.SrcAtop)
        }
        glowWithin(glow, specular = true)
    }
    all(a.line, ink.onWallpaper, alpha = 0.37f)
}

private fun deeperWaterEdge(water: Color) = darker(water, 0.66f)

private fun waterColor(look: GlassLook, stage: ClockStage?, ink: AtmosPalette) =
    if (look.waterTint != 0) Color(look.waterTint) else stage?.read?.water ?: lerp(ink.accent, Color(0xFF367D99), 0.48f)

/**
 * A restrained curved projection: the photo's guide sets the direction of recession, but even
 * without a road the silhouette wraps. Digits shrink inward from the original layout footprint.
 */
private fun drawPerspective(d: DrawCtx, ink: AtmosPalette, stage: ClockStage?, pos: WindowPos, k: Float, strength: Float, surface: app.atmos.ui.home.SpatialClockSurface?) = with(d) {
    val read = stage?.read
    val center = stage?.let { (pos.y + g.height * k * 0.5f) / it.screenHeight.coerceAtLeast(1) } ?: 0.5f
    val fallbackAcross = (stage?.lightSide ?: 0f) * 0.62f
    val fallbackDown = ((center - (read?.horizon ?: 0.47f)) * 1.6f).coerceIn(-1f, 1f)
    val confidence = surface?.confidence?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
    val projection = PerspectiveProjection(strength,
        fallbackAcross * (1f - confidence) + (surface?.across ?: 0f) * confidence,
        fallbackDown * (1f - confidence) + (surface?.down ?: 0f) * confidence)
    val width = g.width.coerceAtLeast(1f)
    val height = g.height.coerceAtLeast(1f)
    val tone = read?.above ?: ink.accent
    val outline = if (ink.isLight) Color.White else Color.Black
    val native = s.drawContext.canvas.nativeCanvas
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
    val columns = 6
    val rows = 4
    val vertices = FloatArray((columns + 1) * (rows + 1) * 2)
    fun mesh(glyph: Glyph?, x: Float, base: Float, dy: Float, tint: Color, alpha: Float) {
        if (glyph == null || alpha <= 0.003f) return
        val left = (x + glyph.dx).roundToInt()
        val top = (base + glyph.dy + dy).roundToInt()
        var index = 0
        for (row in 0..rows) {
            val v = 2f * (top + glyph.h * row.toFloat() / rows) / height - 1f
            for (column in 0..columns) {
                val u = 2f * (left + glyph.w * column.toFloat() / columns) / width - 1f
                vertices[index++] = (projection.x(u, v) + 1f) * width * 0.5f
                vertices[index++] = (projection.y(u, v) + 1f) * height * 0.5f
            }
        }
        // ALPHA_8 atlas glyphs take their color from the paint; the mesh warps the entire stroke,
        // rather than placing rigid tilted digits side by side.
        paint.color = tint.copy(alpha = alpha.coerceIn(0f, 1f)).toArgb()
        native.drawBitmapMesh(glyph.image.asAndroidBitmap(), columns, rows, vertices, 0, null, 0, paint)
    }
    if (strength <= 0f) {
        all(a.fill, ink.onWallpaper)
        all(a.line, outline, 0.24f)
    } else {
        each { c, x, base, alpha, dy, _ ->
            val u = (2f * (x + a.advance(c) * 0.5f) / width - 1f).coerceIn(-1f, 1f)
            mesh(a.fill[c], x, base, dy, lerp(ink.onWallpaper, tone, 0.08f + projection.shade(u)), alpha)
            mesh(a.line[c], x, base, dy, outline, alpha * 0.24f)
        }
    }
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
    g.slots.forEachIndexed { k, sl ->
        val t = sl.tile ?: return@forEachIndexed
        val radius = CornerRadius(t.width * 0.12f)
        s.drawRoundRect(Color.Black.copy(alpha = 0.32f), Offset(t.left, t.top + t.height * 0.05f), t.size, radius)
        s.drawRoundRect(Brush.verticalGradient(listOf(tileTop, tileBottom), t.top, t.bottom), t.topLeft, t.size, radius)
        val stagger = ((r - sl.index * 0.06f) / 0.45f).coerceIn(0f, 1f)
        var old: Char? = before(k)
        var f = if (old != null) progress(k) else 1f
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
    if (look.styled) all(a.soft, if (ink.isLight) Color.White else Color.Black, alpha = 0.12f + 0.2f * look.shadow,
        dx = a.size * look.shadowX * 0.6f, dy = a.size * look.shadowY * 0.6f)
    else all(a.soft, if (ink.isLight) Color.White else Color.Black, alpha = 0.18f)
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
    pixelScale: Float, amount: Float, alpha: Float, colorFilter: ColorFilter? = null, wave: Float = 0f,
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
                translate(left = (t * t * 0.023f + sin(t * 4f + wave * 3f) * wave * 0.034f) * strength * area.height)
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

private const val GLASS_AGSL = LENS_COORDINATES + VIBRANCY_AGSL + """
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
uniform float glow;
uniform float3 glowColor;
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
    float2 fine = edge(local, bevel * 0.43);
    float2 gradient = edge(local, bevel) * 0.72 + fine * 0.28;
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
    float3 rich = vivid(clamp(mix(float3(grayValue), color, colorDensity), float3(0.0), float3(1.0)));
    // Glow: a thin specular line where the contour faces the light, and a faint lit shoulder all round.
    float rim = min(length(fine), 1.0);
    float lit = max(dot(fine / max(length(fine), 0.001), key), 0.0);
    float spec = glow * rim * (lit * lit * 0.9 + 0.12 * radius);
    rich = clamp(rich + spec * mix(float3(1.0), glowColor, 0.3), 0.0, 1.0);
    float opacity = a * max(min(transmission * densityWeight, 1.0), fresnel);
    return half4(half3(rich * opacity), half(opacity));
}
"""

private const val WATER_AGSL = LENS_COORDINATES + VIBRANCY_AGSL + """
uniform float level;
uniform float span;
uniform float swell;
uniform float waveWidth;
uniform float crestPhase;
uniform float surfaceVisible;
uniform float3 waterColor;
uniform float dye;
uniform float gloss;
uniform float ripple;
uniform float phase;
half4 main(float2 p) {
    float crest = level + swell * sin(p.x / waveWidth * 6.2831853 + crestPhase);
    float below = p.y - crest;
    float wet = mix(1.0, smoothstep(-1.0, 2.0, below), surfaceVisible);
    float depth = clamp(below / span, 0.0, 1.0);
    float2 q = origin + p * pixelScale;
    float flow = sin(phase) * ripple;
    float waveA = q.y * 0.061 + sin(q.x * 0.016 + flow * 2.0) * 0.82;
    float waveB = q.x * 0.029 - q.y * 0.032 + flow * 3.0;
    float2 shift = float2(sin(waveA + flow * 3.0), 0.52 * sin(waveB));
    float3 passed = float3(wall.eval((q + shift * amplitude * (0.53 + 0.47 * depth)) * textureScale).rgb);
    float3 water = float3(waterColor);
    float3 absorption = mix(float3(1.31, 0.79, 0.53), float3(1.50) - water, 0.54);
    float3 transmission = exp(-absorption * dye * (0.24 + 1.38 * depth));
    float3 body = passed * transmission + water * (1.0 - transmission) * 0.88;

    float normal = sin(waveA) * 0.6 + cos(waveB) * 0.4;
    float streak = pow(max(0.0, 0.5 + 0.5 * normal), 5.5);
    float3 reflected = float3(wall.eval((q + float2(shift.x * 13.0, -max(below, 0.0) * pixelScale * 0.75 - 12.0)) * textureScale).rgb);
    float fresnel = gloss * (0.08 + 0.41 * exp(-depth * 6.0)) * (0.45 + 0.55 * streak);
    float3 sheen = mix(reflected, float3(1.0), streak * 0.27);
    float3 color = vivid(clamp(mix(body, sheen, fresnel) + gloss * streak * 0.10 * exp(-depth * 2.5), 0.0, 1.0));
    return half4(half3(color * wet), half(wet));
}
"""

@androidx.annotation.RequiresApi(33)
private fun ShaderProgram.alignScene(stage: ClockStage, pos: WindowPos, k: Float) {
    val scene = stage.scene ?: return
    setFloatUniform("origin", pos.x, pos.y)
    setFloatUniform("textureScale", scene.width.toFloat() / stage.screenWidth.coerceAtLeast(1),
        scene.height.toFloat() / stage.screenHeight.coerceAtLeast(1))
    setFloatUniform("pixelScale", k)
}

private fun lensShader(scene: android.graphics.Bitmap?, program: String): ShaderProgram? {
    if (scene == null || Build.VERSION.SDK_INT < 33) return null
    return runCatching {
        val wall = BitmapShader(scene, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        wall.setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        ShaderProgram(program).apply { setInputShader("wall", wall) }
    }.getOrNull()
}
