package app.atmos.ui.common

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import app.atmos.ui.glass.Backdrop

/**
 * A glass bead: a small dome of glass that magnifies the wallpaper behind its middle and squeezes in
 * what lies around it at the rim, splits colour a little at the edge, gathers light on the side away
 * from the scene's light (caustic) and glints on the side towards it. One program per wallpaper, shared
 * by every icon: each sets its own uniforms right before it draws.
 */
internal object IconLens {
    private var key: Bitmap? = null
    private var frostKey: Bitmap? = null
    private var shader: RuntimeShader? = null

    private fun sampled(b: Bitmap) = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
    }

    fun program(backdrop: Backdrop): RuntimeShader? {
        if (Build.VERSION.SDK_INT < 33) return null
        val sharp = runCatching { backdrop.lens.asAndroidBitmap() }.getOrNull() ?: return null
        val frost = runCatching { backdrop.blur.asAndroidBitmap() }.getOrNull() ?: return null
        // A failed compilation on an OEM driver should fall back once, not retry for each icon.
        if (sharp !== key || frost !== frostKey) {
            key = sharp
            frostKey = frost
            shader = runCatching {
                RuntimeShader(BEAD).apply {
                    setInputShader("wall", sampled(sharp))
                    setInputShader("frost", sampled(frost))
                }
            }.getOrNull()
        }
        return shader
    }

    /** Draws the bead over this icon's square. Returns false if it could not (fallback then). */
    fun DrawScope.drawBead(
        backdrop: Backdrop, windowX: Float, windowY: Float, screenW: Int, screenH: Int,
        refraction: Float, frost: Float, rim: Float, tint: Color, tintAmount: Float,
        liquid: app.atmos.ui.glass.LiquidField? = null,
    ): Boolean {
        val sh = program(backdrop) ?: return false
        return runCatching {
            sh.setFloatUniform("origin", windowX, windowY)
            sh.setFloatUniform("wallScale", backdrop.lens.width.toFloat() / screenW.coerceAtLeast(1), backdrop.lens.height.toFloat() / screenH.coerceAtLeast(1))
            sh.setFloatUniform("frostScale", backdrop.blur.width.toFloat() / screenW.coerceAtLeast(1), backdrop.blur.height.toFloat() / screenH.coerceAtLeast(1))
            sh.setFloatUniform("size", size.width, size.height)
            sh.setFloatUniform("refraction", refraction.coerceIn(0f, 1f))
            sh.setFloatUniform("frosting", frost.coerceIn(0f, 1f))
            sh.setFloatUniform("rim", rim.coerceIn(0f, 1f))
            sh.setFloatUniform("tint", tint.red, tint.green, tint.blue, tintAmount.coerceIn(0f, 0.9f))
            val tilt = liquid?.tiltX?.floatValue ?: 0f
            sh.setFloatUniform("light", -0.25f + backdrop.lightSide.coerceIn(-1f, 1f) * 0.5f + tilt * 0.6f, -0.9f)
            // A finger nearby becomes the light: the bead's highlight turns toward it and it brightens.
            sh.setFloatUniform("touch", liquid?.touchX?.floatValue ?: -1e4f, liquid?.touchY?.floatValue ?: -1e4f,
                (liquid?.touchGlow?.floatValue ?: 0f) * (liquid?.let { 0.5f + it.amount } ?: 0f))
            drawRect(ShaderBrush(sh))
            true
        }.getOrDefault(false)
    }

    private const val BEAD = """
uniform shader wall;
uniform shader frost;
uniform float2 origin;
uniform float2 wallScale;
uniform float2 frostScale;
uniform float2 size;
uniform float refraction;
uniform float frosting;
uniform float rim;
uniform half4 tint;
uniform float2 light;
uniform float3 touch;

half4 main(float2 p) {
    float R = min(size.x, size.y) * 0.5;
    float2 C = size * 0.5;
    float2 d = (p - C) / R;
    float r2 = dot(d, d);
    if (r2 > 1.0) return half4(0.0);
    float z = sqrt(1.0 - r2);
    float k = mix(1.0 + 0.34 * refraction, 1.0 - 0.52 * refraction, z);
    float2 s = origin + C + (p - C) * k;
    float disp = 0.045 * refraction * (1.0 - z);
    half3 c = half3(
        wall.eval((origin + C + (p - C) * (k + disp)) * wallScale).r,
        wall.eval(s * wallScale).g,
        wall.eval((origin + C + (p - C) * (k - disp)) * wallScale).b);
    c = mix(c, frost.eval(s * frostScale).rgb, frosting);
    c = mix(c, tint.rgb, tint.a);
    float2 tp = (touch.xy - (origin + C)) / R;
    float near = clamp(touch.z, 0.0, 1.5) * exp(-dot(tp, tp) / 9.0);
    float2 L = normalize(mix(light, normalize(tp + float2(0.0, -0.001)), clamp(near, 0.0, 0.85)));
    c = c + (1.0 - c) * half3(near * 0.16);
    float2 far = d + L * 0.55;
    c += c * exp(-dot(far, far) * 7.0) * 0.5 * rim;
    float fres = pow(1.0 - z, 2.6);
    float facing = dot(d, L);
    c = mix(c, half3(1.0), clamp(fres * (0.20 + 0.55 * max(facing, 0.0)) * rim, 0.0, 1.0));
    c *= 1.0 - 0.32 * fres * max(-facing, 0.0) * rim;
    float2 g = d - L * 0.52;
    c += half3(exp(-dot(g, g) * 34.0) * 0.55 * rim);
    float a = 1.0 - smoothstep(1.0 - 1.6 / R, 1.0, sqrt(r2));
    return half4(clamp(c, 0.0, 1.0) * a, a);
}
"""
}
