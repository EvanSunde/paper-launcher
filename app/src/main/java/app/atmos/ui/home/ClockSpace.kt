package app.atmos.ui.home

import kotlin.math.abs
import kotlin.math.sqrt

/** A reading of the open spaces in the actual crop. Values are normalised screen coordinates. */
internal data class ClockSpace(val x: Float, val y: Float, val room: Float)

/**
 * Scan the cached 24 x 48 map once per search. Favour a quiet interior, with an edge just outside the
 * numerals (ridge, waterline, roof). Avoid foreground pixels. The glyph planner still has final say.
 */
internal fun clockSpaces(input: ClockPlanner.Input): Map<ClockComposeLayout, ClockSpace> {
    val m = input.maps
    val mask = input.profile.subjectFine
    val cols = SceneMaps.C
    val rows = SceneMaps.R
    val bottom = (rows * 0.69f).toInt()
    val light = FloatArray(m.luma.size) { sqrt(m.luma[it]) }
    fun scan(layout: ClockComposeLayout, width: Int, height: Int, start: Int, end: Int): ClockSpace {
        var best = Float.NEGATIVE_INFINITY
        var result = ClockSpace(0.5f, layout.zoneY ?: 0.33f, 0f)
        val half = height / 2
        for (cy in start..end) for (x in 1 until cols - width) {
            if (layout.sided && x != 1 && x != cols - width - 1) continue
            var texture = 0f
            var covered = 0f
            var sum = 0f
            var sumSq = 0f
            var boundary = 0f
            for (i in x until x + width) {
                for (j in cy - half until cy + half) {
                    val k = j * cols + i
                    val v = light[k]
                    sum += v
                    sumSq += v * v
                    texture += m.busy[k]
                    covered += mask.getOrNull(k) ?: 0f
                }
                val below = (cy + half) * cols + i
                boundary += abs(light[below + cols] - light[below - cols])
            }
            val count = (width * height).toFloat()
            val mean = sum / count
            val variation = sqrt((sumSq / count - mean * mean).coerceAtLeast(0f))
            val quiet = 1f - (texture + 1.6f * covered) / count - variation
            val bias = (x - 1f) / (cols - width - 2)
            val y = cy.toFloat() / rows
            val score = quiet + 0.32f * (boundary / width).coerceAtMost(0.4f) -
                0.07f * abs(bias - 0.5f) - 0.18f * abs(y - (layout.zoneY ?: y))
            if (score > best) {
                best = score
                result = ClockSpace(bias, y, score.coerceIn(0f, 1f))
            }
        }
        return result
    }
    return mapOf(
        ClockComposeLayout.Crown to scan(ClockComposeLayout.Crown, 18, 6, 6, 11),
        ClockComposeLayout.Corner to scan(ClockComposeLayout.Corner, 9, 8, 7, 12),
        ClockComposeLayout.Column to scan(ClockComposeLayout.Column, 10, 14, 12, 22),
        ClockComposeLayout.Middle to scan(ClockComposeLayout.Middle, 17, 6, 14, 23),
        ClockComposeLayout.Low to scan(ClockComposeLayout.Low, 15, 6, 24, bottom - 3),
    )
}
