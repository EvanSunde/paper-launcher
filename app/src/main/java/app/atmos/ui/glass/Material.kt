package app.atmos.ui.glass

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.min

/**
 * How Paper's frosted glass looks, everywhere: drawer, Station, dock, search, sheets and widget
 * cards all use the same recipe, so blur and light are consistent. Values are 0..1.
 */
@Immutable
data class GlassSpec(
    /** Null = Auto: dark enough (or light enough) for text over whatever is behind it. */
    val darkness: Float? = null,
    /** How much of the picture shows through (only with Auto darkness). */
    val clarity: Float = 0.5f,
    /** Colour lift of the blurred picture. */
    val vibrancy: Float = 0.55f,
    /** Extra softness on top of the cached blur. */
    val blur: Float = 0.5f,
    /** Light on the glass edges. */
    val edgeLight: Float = 0.7f,
    /** Fine frosted grain. */
    val grain: Float = 0.45f,
    /** Thick-edge refraction. */
    val thickness: Float = 0.6f,
)

val LocalGlassSpec = compositionLocalOf { GlassSpec() }


/**
 * Apply the five glass samples once on the small wallpaper texture instead of at every screen
 * pixel on every frame. The bitmap shader clamps at the edges and interpolates fractional offsets.
 */
internal fun prefilterFrost(blur: ImageBitmap, width: Int, height: Int, spreadPx: Float): ImageBitmap {
    val source = blur.asAndroidBitmap()
    val dx = spreadPx * source.width / width.coerceAtLeast(1)
    val dy = spreadPx * source.height / height.coerceAtLeast(1)
    val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(result)
    val texture = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
        shader = texture
        blendMode = android.graphics.BlendMode.PLUS
    }
    val matrix = android.graphics.Matrix()
    fun sample(x: Float, y: Float, weight: Int) {
        matrix.setTranslate(x, y)
        texture.setLocalMatrix(matrix)
        paint.alpha = weight
        canvas.drawPaint(paint)
    }
    // 36% center, 16% per neighbour, keeping the sum exactly opaque.
    sample(0f, 0f, 91)
    sample(dx, 0f, 41)
    sample(-dx, 0f, 41)
    sample(0f, dy, 41)
    sample(0f, -dy, 41)
    return result.asImageBitmap()
}

/** Shared material programs, compiled once per frost image. */
internal object FrostProgram {
    private var image: Bitmap? = null
    private var shader: RuntimeShader? = null
    private val luma = WeakHashMap<Bitmap, FloatArray>()

    fun get(backdrop: Backdrop): RuntimeShader? {
        if (Build.VERSION.SDK_INT < 33) return null
        val frost = runCatching { backdrop.frost.asAndroidBitmap() }.getOrNull() ?: return null
        if (frost !== image) {
            image = frost
            shader = runCatching {
                RuntimeShader(FROST_AGSL).apply {
                    setInputShader("frost", BitmapShader(frost, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                        .apply { setFilterMode(BitmapShader.FILTER_MODE_LINEAR) })
                }
            }.getOrNull()
        }
        return shader
    }

    /** A 6x12 grid of the frost image's brightness, read once per image (it is tiny). */
    private fun grid(b: Bitmap): FloatArray? = synchronized(luma) {
        luma[b] ?: runCatching {
            FloatArray(72) { i ->
                val x = ((i % 6 + 0.5f) / 6f * b.width).toInt().coerceIn(0, b.width - 1)
                val y = ((i / 6 + 0.5f) / 12f * b.height).toInt().coerceIn(0, b.height - 1)
                val c = b.getPixel(x, y)
                fun ch(s: Int) = ((c shr s) and 255) / 255f
                0.2126f * ch(16) + 0.7152f * ch(8) + 0.0722f * ch(0)
            }
        }.getOrNull()?.also { luma[b] = it }
    }

    /** Fallback while a new photo is being analysed. Share the same cached brightness samples. */
    fun iconField(backdrop: Backdrop): app.atmos.core.color.IconField? {
        val bitmap = runCatching { backdrop.blur.asAndroidBitmap() }.getOrNull() ?: return null
        return grid(bitmap)?.let { app.atmos.core.color.IconField(6, 12, it) }
    }

    /** Darkest, mean and brightest brightness behind a screen rectangle. */
    fun behind(backdrop: Backdrop, x: Float, y: Float, w: Float, h: Float): Triple<Float, Float, Float> {
        val b = runCatching { backdrop.blur.asAndroidBitmap() }.getOrNull() ?: return Triple(0.5f, 0.5f, 0.5f)
        val g = grid(b) ?: return Triple(0.5f, 0.5f, 0.5f)
        val sw = backdrop.screenWidth.coerceAtLeast(1).toFloat(); val sh = backdrop.screenHeight.coerceAtLeast(1).toFloat()
        val c0 = (x / sw * 6).toInt().coerceIn(0, 5); val c1 = ((x + w) / sw * 6).toInt().coerceIn(c0, 5)
        val r0 = (y / sh * 12).toInt().coerceIn(0, 11); val r1 = ((y + h) / sh * 12).toInt().coerceIn(r0, 11)
        var hi = 0f; var lo = 1f; var sum = 0f; var n = 0
        for (r in r0..r1) for (c in c0..c1) { val v = g[r * 6 + c]; hi = max(hi, v); lo = min(lo, v); sum += v; n++ }
        return if (n == 0) Triple(0.5f, 0.5f, 0.5f) else Triple(lo, sum / n, hi)
    }
}

/**
 * The tint strength that keeps text readable on this glass. Dark glass (light text) brings the
 * bright parts behind it down; light glass (dark text) lifts the dark parts. Manual darkness wins.
 */
internal fun autoTint(spec: GlassSpec, lightGlass: Boolean, tintLuma: Float, behind: Triple<Float, Float, Float>, emphasis: Float): Float {
    spec.darkness?.let { return (0.15f + 0.8f * it).coerceIn(0f, 0.95f) }
    val clarity = spec.clarity.coerceIn(0f, 1f)
    val (lo, mean, hi) = behind
    val weight = 0.85f + 0.15f * emphasis.coerceIn(0f, 1.5f)
    val need = if (!lightGlass) {
        val bg = hi * 0.6f + mean * 0.4f
        (bg - (0.20f + 0.10f * clarity)) / (bg - tintLuma).coerceAtLeast(0.05f)
    } else {
        val bg = lo * 0.6f + mean * 0.4f
        ((0.80f - 0.08f * clarity) - bg) / (tintLuma - bg).coerceAtLeast(0.05f)
    }
    // Mixed ground (a bright sky edge under a dark hill): a little more body, so text keeps one ground.
    val mixed = ((hi - lo) - 0.30f).coerceAtLeast(0f) * 0.25f
    return ((need.coerceIn(0.30f - 0.14f * clarity, 0.9f) + mixed) * weight).coerceIn(0f, 0.95f)
}

/**
 * Draws the material over [size] at window position ([x], [y]). Corner radii are px; [raised] lifts
 * the surface for cards that sit on another pane. Returns false if it could not draw (fallback then).
 */
internal fun DrawScope.drawFrost(
    backdrop: Backdrop, spec: GlassSpec, x: Float, y: Float, rTop: Float, rBottom: Float,
    tint: Color, tintAmount: Float, lightGlass: Boolean, raised: Float = 0f, area: Size = size,
    field: LiquidField? = null,
): Boolean {
    val sh = FrostProgram.get(backdrop) ?: return false
    return runCatching {
        sh.setFloatUniform("frostScale", backdrop.blur.width.toFloat() / backdrop.screenWidth.coerceAtLeast(1),
            backdrop.blur.height.toFloat() / backdrop.screenHeight.coerceAtLeast(1))
        sh.setFloatUniform("origin", x, y)
        sh.setFloatUniform("size", area.width, area.height)
        sh.setFloatUniform("rTop", rTop.coerceAtMost(min(area.width, area.height) / 2f))
        sh.setFloatUniform("rBottom", rBottom.coerceAtMost(min(area.width, area.height) / 2f))
        sh.setFloatUniform("tint", tint.red, tint.green, tint.blue, tintAmount.coerceIn(0f, 1f))
        sh.setFloatUniform("vibrancy", 1f + 1.2f * spec.vibrancy.coerceIn(0f, 1f))
        sh.setFloatUniform("lip", density * (2f + 14f * spec.thickness.coerceIn(0f, 1f)))
        sh.setFloatUniform("edgeLight", spec.edgeLight.coerceIn(0f, 1f) * (if (lightGlass) 0.8f else 1f))
        sh.setFloatUniform("grain", 0.05f * spec.grain.coerceIn(0f, 1f))
        val tilt = field?.tiltX?.floatValue ?: 0f
        val drift = (field?.sloshX?.floatValue ?: 0f) / (24f * density)
        sh.setFloatUniform("lightX", (backdrop.lightSide.coerceIn(-1f, 1f) * 0.6f + tilt * 0.5f + drift * 0.4f).coerceIn(-1f, 1f))
        val glow = field?.touchGlow?.floatValue ?: 0f
        sh.setFloatUniform("touch", field?.touchX?.floatValue ?: -1e4f, field?.touchY?.floatValue ?: -1e4f, glow * (field?.let { 0.5f + it.amount } ?: 0f), 64f)
        sh.setFloatUniform("stir", field?.energy?.floatValue ?: 0f)
        val age = field?.rippleAge?.floatValue ?: -1f
        sh.setFloatUniform("ripple", field?.rippleX?.floatValue ?: 0f, field?.rippleY?.floatValue ?: 0f, age)
        sh.setFloatUniform("density", density)
        sh.setFloatUniform("lifted", raised)
        drawRect(ShaderBrush(sh), size = area)
        true
    }.getOrDefault(false)
}

private const val FROST_AGSL = """
uniform shader frost;
uniform float2 frostScale;
uniform float2 origin;
uniform float2 size;
uniform float rTop;
uniform float rBottom;
uniform half4 tint;
uniform float vibrancy;
uniform float lip;
uniform float edgeLight;
uniform float grain;
uniform float lightX;
uniform float density;
uniform float lifted;
uniform float3 ripple;
uniform float4 touch;
uniform float stir;

float hash(float2 p) { return fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453); }
half4 main(float2 p) {
    float2 c = p - size * 0.5;
    // Rounded box distance and analytic outward normal, including the flat sides.
    float r = c.y < 0.0 ? rTop : rBottom;
    float2 q = abs(c) - size * 0.5 + r;
    float2 corner = max(q, 0.0);
    float len = length(corner);
    float d = r - len - min(max(q.x, q.y), 0.0);
    float2 side = q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
    float2 n = sign(c) * (len > 0.0 ? corner / max(len, 1e-4) : side);
    float rim = 1.0 - smoothstep(0.0, lip, d);
    // A tap sends one ring through the glass: it bends what is behind and catches a little light.
    float2 bend = float2(0.0);
    float wave = 0.0;
    if (ripple.z >= 0.0) {
        float2 rp = origin + p - ripple.xy;
        float rr = length(rp);
        float front = ripple.z * 620.0 * density;
        float delta = (rr - front) / (46.0 * density);
        float ring = exp(-delta * delta);
        wave = ring * exp(-ripple.z * 2.6) * sin(rr / (8.0 * density) - ripple.z * 16.0);
        if (rr > 0.5) bend = rp / rr * wave * 5.0 * density;
    }
    // Under a finger the glass gathers light and swells into a lens: what is behind is magnified.
    float lit = 0.0;
    if (touch.z > 0.0) {
        float2 tp = origin + p - touch.xy;
        float radius = touch.w * density;
        lit = touch.z * exp(-dot(tp, tp) / (radius * radius));
        bend -= tp * lit * 0.18;
    }
    float2 uv = origin + p + n * rim * rim * lip * (0.85 + 0.5 * lit) + bend;
    half3 col = frost.eval(uv * frostScale).rgb;
    float lum = dot(col, half3(0.2126, 0.7152, 0.0722));
    col = clamp(mix(half3(lum), col, vibrancy), 0.0, 1.0);
    half3 g = mix(col, tint.rgb + (col - lum) * 0.35, tint.a);
    g += lifted * 0.035;
    g += (1.0 - g) * half3(lit * 0.26);
    // Beyond this band even the widest edge highlight is below one color step.
    if (d < 48.0 * density) {
        float2 L = normalize(float2(lightX, -1.0));
        float facing = clamp(dot(n, L) * 0.5 + 0.5, 0.0, 1.0);
        float dd = max(d, 0.0);
        g += half3(edgeLight * (exp(-dd / (0.9 * density)) * (0.15 + 0.55 * facing) + exp(-dd / (10.0 * density)) * 0.07 * facing));
        g *= 1.0 - edgeLight * 0.12 * exp(-dd / (5.0 * density)) * (1.0 - facing);
        // Lit glass: a soft bloom under the finger, a brighter rim near it, and edges that wake up while stirred.
        g += half3(lit * 0.7 * exp(-dd / (1.6 * density)) + lit * 0.12 * exp(-dd / (9.0 * density)));
        g += half3(stir * edgeLight * 0.10 * exp(-dd / (1.2 * density)) * facing);
    }
    g += half3(max(wave, 0.0) * 0.05);
    g += (hash(floor(p / density)) - 0.5) * grain;
    float a = clamp(d + 0.5, 0.0, 1.0);
    return half4(clamp(g, 0.0, 1.0) * a, a);
}
"""
