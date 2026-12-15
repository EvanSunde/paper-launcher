package app.atmos.core.color

import androidx.compose.ui.graphics.Color
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * OKLCH: lightness 0..1, chroma ~0..0.37, hue in degrees.
 * Used for every palette decision because equal steps look equal to the eye,
 * and hue stays put when lightness changes (no muddy greys).
 */
data class OkLch(val l: Double, val c: Double, val h: Double) {

    /** Converts to an sRGB color, reducing chroma until it fits the sRGB gamut. */
    fun toColor(alpha: Float = 1f): Color {
        var lo = 0.0
        var hi = c
        var rgb = lchToLinear(l, hi, h)
        if (!inGamut(rgb)) {
            repeat(18) {
                val mid = (lo + hi) / 2
                if (inGamut(lchToLinear(l, mid, h))) lo = mid else hi = mid
            }
            rgb = lchToLinear(l, lo, h)
        }
        return Color(
            red = encode(rgb[0]).toFloat(),
            green = encode(rgb[1]).toFloat(),
            blue = encode(rgb[2]).toFloat(),
            alpha = alpha,
        )
    }

    fun withL(value: Double) = copy(l = value.coerceIn(0.0, 1.0))
    fun withC(value: Double) = copy(c = value.coerceAtLeast(0.0))

    companion object {
        fun from(color: Color): OkLch {
            val r = decode(color.red.toDouble())
            val g = decode(color.green.toDouble())
            val b = decode(color.blue.toDouble())
            val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
            val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
            val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
            val okL = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
            val okA = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
            val okB = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
            val c = sqrt(okA * okA + okB * okB)
            var h = Math.toDegrees(atan2(okB, okA))
            if (h < 0) h += 360.0
            return OkLch(okL, c, h)
        }

        fun fromArgb(argb: Int) = from(Color(argb))

        private fun lchToLinear(l: Double, c: Double, h: Double): DoubleArray {
            val a = c * cos(Math.toRadians(h))
            val b = c * sin(Math.toRadians(h))
            val l1 = (l + 0.3963377774 * a + 0.2158037573 * b).pow(3)
            val m1 = (l - 0.1055613458 * a - 0.0638541728 * b).pow(3)
            val s1 = (l - 0.0894841775 * a - 1.2914855480 * b).pow(3)
            return doubleArrayOf(
                4.0767416621 * l1 - 3.3077115913 * m1 + 0.2309699292 * s1,
                -1.2684380046 * l1 + 2.6097574011 * m1 - 0.3413193965 * s1,
                -0.0041960863 * l1 - 0.7034186147 * m1 + 1.7076147010 * s1,
            )
        }

        private fun inGamut(rgb: DoubleArray) = rgb.all { it in -0.0001..1.0001 }
        private fun decode(v: Double) = if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        private fun encode(v: Double): Double {
            val x = v.coerceIn(0.0, 1.0)
            return if (x <= 0.0031308) 12.92 * x else 1.055 * x.pow(1 / 2.4) - 0.055
        }
    }
}

object Contrast {
    /** WCAG relative luminance. */
    fun luminance(c: Color): Double {
        fun ch(v: Float): Double { val d = v.toDouble(); return if (d <= 0.03928) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * ch(c.red) + 0.7152 * ch(c.green) + 0.0722 * ch(c.blue)
    }

    fun ratio(a: Color, b: Color): Double {
        val la = luminance(a); val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /**
     * Moves [fg]'s lightness away from [bg] along the same hue until the pair reaches [target].
     * This is the "contrast guard": colors shift, they never jump to plain white or black.
     */
    fun ensure(fg: OkLch, bg: Color, target: Double): OkLch {
        if (ratio(fg.toColor(), bg) >= target) return fg
        val goLighter = luminance(bg) < 0.18
        var candidate = fg
        repeat(40) {
            candidate = candidate.withL(candidate.l + if (goLighter) 0.02 else -0.02)
            if (ratio(candidate.toColor(), bg) >= target) return candidate
        }
        return candidate
    }

    /** Composites [top] (with its alpha) over an opaque [bottom]. */
    fun over(top: Color, bottom: Color): Color {
        val a = top.alpha
        return Color(
            red = top.red * a + bottom.red * (1 - a),
            green = top.green * a + bottom.green * (1 - a),
            blue = top.blue * a + bottom.blue * (1 - a),
        )
    }
}
