package app.atmos.ui.home

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.atmos.core.motion.LocalMotionScale
import app.atmos.core.motion.Springs
import app.atmos.data.ClockMode
import app.atmos.ui.glass.LocalPalette
import app.atmos.ui.theme.Flex
import kotlinx.coroutines.delay
import java.util.Calendar

/** Current time, updated on each minute boundary, only while Home is on screen. */
@Composable
fun rememberMinute(): Long {
    val owner = LocalLifecycleOwner.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(60_000 - now % 60_000 + 30)
            }
        }
    }
    return now
}

private class ClockStyle(val family: FontFamily, val size: TextUnit, val stacked: Boolean, val hours: Color, val minutes: Color)

/**
 * The adaptive clock. Phase 1 adapts color, weight, width and size to the wallpaper palette and mode.
 * Phase 3 adds the depth layer and placement from the wallpaper's scene profile.
 */
@Composable
fun AtmosClock(now: Long, mode: ClockMode, modifier: Modifier = Modifier, scale: Float = 1f, backdropLuma: Float? = null) {
    val ctx = LocalContext.current
    val basePalette = LocalPalette.current
    val palette = remember(basePalette, backdropLuma) { regionalInk(basePalette, backdropLuma) }
    val is24 = DateFormat.is24HourFormat(ctx)
    val cal = Calendar.getInstance().apply { timeInMillis = now }
    val h = cal.get(Calendar.HOUR_OF_DAY).let { if (is24) "%02d".format(it) else ((it + 11) % 12 + 1).toString() }
    val m = "%02d".format(cal.get(Calendar.MINUTE))

    AnimatedContent(
        targetState = mode,
        transitionSpec = {
            (fadeIn(Springs.Gentle.spec()) + scaleIn(Springs.Gentle.spec(), initialScale = 0.94f)) togetherWith
                (fadeOut(Springs.Snappy.spec()) + scaleOut(Springs.Snappy.spec(), targetScale = 1.04f)) using SizeTransform(clip = false)
        },
        contentAlignment = Alignment.TopStart,
        modifier = modifier,
        label = "clockMode",
    ) { md ->
        val style = when (md) {
            ClockMode.Subtle -> ClockStyle(Flex.family(300, 100f, 144f), 60.sp * scale, false, palette.onWallpaper, palette.onWallpaper)
            ClockMode.Balanced -> lerp(palette.onWallpaper, palette.accent, 0.45f).let { c ->
                ClockStyle(Flex.family(460, 82f, 144f), 100.sp * scale, false, c, c)
            }
            ClockMode.Expressive -> ClockStyle(Flex.family(780, 52f, 144f, grade = 60), 164.sp * scale, true, palette.accent, palette.accentAlt)
        }
        val shadow = Shadow(
            color = if (palette.isLight) Color.White.copy(alpha = 0.35f) else Color.Black.copy(alpha = 0.25f),
            offset = Offset(0f, 2f), blurRadius = 22f,
        )
        val base = TextStyle(
            fontFamily = style.family, fontSize = style.size, lineHeight = if (style.stacked) 0.84.em else 1.0.em, shadow = shadow,
            // Trim the font's built-in top and bottom space so stacked digits sit tight, like a poster.
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
        )
        if (style.stacked) {
            // Roboto Flex at display sizes carries tall ascender/descender space; clamp each row to the digits' own height.
            val rowHeight = Modifier.layout { measurable, constraints ->
                val p = measurable.measure(constraints)
                val h = (style.size.toPx() * 0.80f).toInt()
                layout(p.width, h) { p.place(0, (h - p.height) / 2) }
            }
            Column {
                Box(rowHeight) { Digits(h, base.copy(color = style.hours)) }
                Box(rowHeight) { Digits(m, base.copy(color = style.minutes)) }
            }
        } else {
            Row {
                Digits(h, base.copy(color = style.hours))
                Text(":", style = base.copy(color = style.hours.copy(alpha = style.hours.alpha * 0.8f)))
                Digits(m, base.copy(color = style.minutes))
            }
        }
    }
}

/** Each digit rolls to its next value on its own, so only the digits that change move. */
@Composable
private fun Digits(text: String, style: TextStyle) {
    val motion = LocalMotionScale.current
    Row {
        text.forEachIndexed { i, ch ->
            AnimatedContent(
                targetState = ch,
                transitionSpec = {
                    (slideInVertically(Springs.Gentle.spec(motion)) { it / 2 } + fadeIn(Springs.Gentle.spec(motion))) togetherWith
                        (slideOutVertically(Springs.Gentle.spec(motion)) { -it / 2 } + fadeOut(Springs.Snappy.spec(motion))) using
                        SizeTransform(clip = false)
                },
                label = "digit$i",
            ) { c -> Text(c.toString(), style = style) }
        }
    }
}

/**
 * The clock reads the wallpaper right behind it, not the average: on a dark sky over a bright beach
 * it stays light even though the image as a whole is bright, and the other way round.
 */
fun regionalInk(p: app.atmos.core.color.AtmosPalette, luma: Float?): app.atmos.core.color.AtmosPalette {
    if (luma == null) return p
    val a = app.atmos.core.color.AdaptiveInk.choose(app.atmos.core.color.AdaptiveInk.Ground(luma, luma, luma), 0f, 0f)
    return toneInk(p, a.light, lightness = a.lightness)
}

/**
 * Remembers which way an ink went, so a near-tie does not flip it from frame to frame or plan to plan:
 * inside the dead zone the previous polarity stays, with the classic (most contrasting) ink and a
 * stronger halo making up for the less favourable side.
 */
class InkMemory { var light: Boolean? = null }

fun InkPlan.steadied(memory: InkMemory): InkPlan {
    val prev = memory.light
    val out = if (prev != null && prev != light && margin < 0.25f) copy(light = prev, lightness = null, halo = maxOf(halo, 0.6f)) else this
    memory.light = out.light
    return out
}

/** The palette for an [InkPlan], continuous lightness included. */
fun toneInk(p: app.atmos.core.color.AtmosPalette, ink: InkPlan): app.atmos.core.color.AtmosPalette =
    toneInk(p, ink.light, ink.tintHue, ink.tintChroma, ink.lightness)

/** The palette's own hues, toned to light ink (on dark backgrounds) or dark ink (on light ones). */
fun toneInk(
    p: app.atmos.core.color.AtmosPalette, wantLight: Boolean,
    tintHue: Float? = null, tintChroma: Float = 0f,
    /** Continuous ink lightness from [app.atmos.core.color.AdaptiveInk]; null keeps the classic endpoints. */
    lightness: Float? = null,
): app.atmos.core.color.AtmosPalette {
    val baseHue = app.atmos.core.color.OkLch.from(p.accent).h
    val hue = tintHue?.toDouble() ?: baseHue
    val altHue = if (tintHue != null) (hue + 22.0) % 360.0 else app.atmos.core.color.OkLch.from(p.accentAlt).h
    val c = if (tintHue != null) (tintChroma * 0.65).coerceIn(0.025, 0.075)
        else app.atmos.core.color.OkLch.from(p.accent).c.coerceIn(0.03, 0.15)
    fun ink(l: Double, h: Double, cc: Double = c) = app.atmos.core.color.OkLch(l, cc, h).toColor()
    // The main ink follows the ground continuously; softer ink (farther from the extreme) carries more colour.
    if (wantLight) {
        val l = (lightness ?: 0.97f).toDouble().coerceIn(0.84, 0.985)
        val soft = ((0.985 - l) / 0.12).coerceIn(0.0, 1.0)
        val main = ink(l, hue, 0.015 + c * 0.55 * soft)
        return p.copy(isLight = false, onWallpaper = main, onWallpaperMuted = main.copy(alpha = 0.76f),
            accent = ink((l - 0.11).coerceAtLeast(0.74), hue), accentAlt = ink((l - 0.13).coerceAtLeast(0.72), altHue))
    }
    val l = (lightness ?: 0.22f).toDouble().coerceIn(0.18, 0.42)
    val soft = ((l - 0.18) / 0.22).coerceIn(0.0, 1.0)
    val main = ink(l, hue, 0.03 + c * 0.6 * soft)
    return p.copy(isLight = true, onWallpaper = main, onWallpaperMuted = main.copy(alpha = 0.74f),
        accent = ink((l + 0.18).coerceAtMost(0.52), hue), accentAlt = ink((l + 0.20).coerceAtMost(0.54), altHue))
}
