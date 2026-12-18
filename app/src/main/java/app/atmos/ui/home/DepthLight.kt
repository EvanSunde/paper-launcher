package app.atmos.ui.home

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import app.atmos.wallpaper.SceneGeometry
import app.atmos.wallpaper.SpatialMap
import java.util.Calendar
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Light that knows the photo's shape. Surfaces are derived from the depth map once per photo
 * (a small normal map); a light then moves over them: it follows the sun's side through the day and
 * the phone's tilt, so ridges, faces and trunks catch and lose light like a real scene. Drawn only
 * when the wallpaper redraws anyway (tilt, panels), never on a still Home.
 */
object DepthLight {
    /** Normal map from depth: R,G = surface normal x,y; B = nearness. Opaque, small (depth-map resolution). */
    fun normals(map: SpatialMap, relief: Float = 7f): Bitmap {
        val w = map.width; val h = map.height
        // Smooth the depth a little first, so model noise doesn't read as texture.
        val d = FloatArray(w * h) { (map.proximity[it].toInt() and 255) / 255f }
        val s = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var sum = 0f; var n = 0
            for (oy in -1..1) for (ox in -1..1) {
                val xx = (x + ox).coerceIn(0, w - 1); val yy = (y + oy).coerceIn(0, h - 1)
                sum += d[yy * w + xx]; n++
            }
            s[y * w + x] = sum / n
        }
        val px = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val l = s[y * w + (x - 1).coerceAtLeast(0)]; val r = s[y * w + (x + 1).coerceAtMost(w - 1)]
            val u = s[(y - 1).coerceAtLeast(0) * w + x]; val b = s[(y + 1).coerceAtMost(h - 1) * w + x]
            // Nearness rises toward the viewer, so its gradient points up the slope.
            var nx = -(r - l) * relief; var ny = -(b - u) * relief; var nz = 1f
            val len = sqrt(nx * nx + ny * ny + nz * nz); nx /= len; ny /= len; nz /= len
            val near = (s[y * w + x] * 255f).roundToInt().coerceIn(0, 255)
            fun c(v: Float) = ((v * 0.5f + 0.5f) * 255f).roundToInt().coerceIn(0, 255)
            px[y * w + x] = (0xff shl 24) or (c(nx) shl 16) or (c(ny) shl 8) or near
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private var program: RuntimeShader? = null
    private var bound: Bitmap? = null

    /**
     * Draws the light over the photo. [origin] is where the photo's (0,0) sits in this layer,
     * [photoW] its width in px; [shift] is the parallax the depth mesh applies to the nearest layer.
     */
    fun DrawScope.drawDepthLight(
        normals: Bitmap, origin: Offset, photoW: Int, photoH: Int, shift: Offset, tilt: Offset, amount: Float,
        geometry: SceneGeometry? = null, photoLight: Boolean = true, atmosphere: Float = 0f,
    ): Boolean {
        if (Build.VERSION.SDK_INT < 33 || (amount <= 0.01f && atmosphere <= 0.01f) || normals.isRecycled) return false
        val sh = program ?: runCatching { RuntimeShader(AGSL) }.getOrNull()?.also { program = it } ?: return false
        return runCatching {
            if (bound !== normals) {
                sh.setInputBuffer("normals", BitmapShader(normals, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    if (Build.VERSION.SDK_INT >= 33) filterMode = BitmapShader.FILTER_MODE_LINEAR
                })
                bound = normals
            }
            val (sun, warm, strength) = sun()
            sh.setFloatUniform("scale", normals.width.toFloat() / photoW.coerceAtLeast(1))
            sh.setFloatUniform("origin", origin.x, origin.y)
            sh.setFloatUniform("shift", shift.x, shift.y)
            // Start from the photo's own light when it can be read; the hour fills in when it can't.
            val k = if (photoLight && geometry != null) (geometry.lightConfidence * 1.4f).coerceIn(0f, 0.85f) else 0f
            val baseX = sun + (geometry?.lightX ?: 0f) * 0.9f * k - sun * k
            val baseY = -0.55f + ((geometry?.lightY ?: -0.6f) * 0.9f + 0.55f) * k
            sh.setFloatUniform("light", (baseX + tilt.x * 0.9f).coerceIn(-1.2f, 1.2f), (baseY + tilt.y * 0.9f).coerceIn(-1.2f, 1.2f), 0.8f)
            sh.setFloatUniform("amount", (amount * strength).coerceIn(0f, 1.2f))
            sh.setFloatUniform("warm", warm[0], warm[1], warm[2])
            val hz = geometry?.haze ?: 0xC8D2DC
            sh.setFloatUniform("haze", (hz shr 16 and 255) / 255f, (hz shr 8 and 255) / 255f, (hz and 255) / 255f, atmosphere.coerceIn(0f, 1f))
            sh.setFloatUniform("horizon", origin.y + (geometry?.horizon ?: 0.3f) * photoH, photoH.toFloat())
            drawRect(ShaderBrush(sh))
            true
        }.getOrDefault(false)
    }

    /** The sun's side (-1 east … 1 west), its colour, and how strong it is at this hour. */
    internal fun sun(cal: Calendar = Calendar.getInstance()): Triple<Float, FloatArray, Float> {
        val h = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60f
        return when {
            h < 5.5f || h >= 20f -> Triple(0f, floatArrayOf(0.74f, 0.82f, 1f), 0.55f)       // night: soft, cool, from above
            h < 8.5f -> Triple(-0.75f, floatArrayOf(1f, 0.84f, 0.66f), 1f)                  // morning, golden
            h >= 17f -> Triple(0.75f, floatArrayOf(1f, 0.8f, 0.6f), 1f)                     // evening, golden
            else -> Triple(((h - 12.5f) / 5f).coerceIn(-0.6f, 0.6f), floatArrayOf(1f, 0.97f, 0.92f), 0.85f)
        }
    }

    private const val AGSL = """
uniform shader normals;
uniform float scale;
uniform float2 origin;
uniform float2 shift;
uniform float3 light;
uniform float amount;
uniform half3 warm;
uniform half4 haze;
uniform float2 horizon;

half4 main(float2 p) {
    float2 q = p - origin;
    // Follow the depth mesh: near surfaces were moved by the parallax, so look up where they came from.
    float near0 = normals.eval(q * scale).b;
    half4 t = normals.eval((q - shift * near0 * near0) * scale);
    float near = t.b;
    float2 nxy = t.rg * 2.0 - 1.0;
    float3 n = float3(nxy, sqrt(max(1.0 - dot(nxy, nxy), 0.0025)));
    float3 L = normalize(light);
    // Flat ground and sky stay as they are; only surfaces that turn toward or away from the light change.
    float shade = clamp((dot(n, L) - L.z) * 1.8, -1.0, 1.0) * amount * (0.35 + 0.65 * near);
    float3 h = normalize(L + float3(0.0, 0.0, 1.0));
    float spec = pow(max(dot(n, h), 0.0), 40.0) * near * amount * 0.18 * step(0.02, 1.0 - n.z);
    // Atmosphere: the distance takes on the colour of its own air, strongest just under the horizon.
    float far = 1.0 - near;
    float band = smoothstep(horizon.x - 0.10 * horizon.y, horizon.x + 0.02 * horizon.y, p.y);
    float ha = clamp(haze.a * 0.5 * far * far * mix(0.35, 1.0, band), 0.0, 0.5);
    half3 hc = haze.rgb * ha;
    // Light composited over the haze (premultiplied), so one pass draws both.
    if (shade >= 0.0) {
        float a = clamp(shade * 0.24 + spec, 0.0, 0.5);
        return half4(warm * a + hc * (1.0 - a), a + ha * (1.0 - a));
    }
    float a = clamp(-shade * 0.22, 0.0, 0.4);
    return half4(hc * (1.0 - a), a + ha * (1.0 - a));
}
"""
}
