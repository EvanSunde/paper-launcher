package app.atmos.ui.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import app.atmos.R

/**
 * Roboto Flex is one variable font with weight, width, optical size and grade axes.
 * Each combination needs its own Font instance, so families are built once and cached.
 */
@OptIn(ExperimentalTextApi::class)
object Flex {
    private val cache = object : LinkedHashMap<String, FontFamily>(48, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FontFamily>) = size > 48
    }

    fun family(weight: Int, width: Float = 100f, opticalSize: Float = 14f, grade: Int = 0): FontFamily {
        val key = "$weight/$width/$opticalSize/$grade"
        return synchronized(cache) {
            cache.getOrPut(key) {
                FontFamily(
                    Font(
                        R.font.roboto_flex,
                        weight = FontWeight(weight.coerceIn(100, 1000)),
                        variationSettings = FontVariation.Settings(
                            FontVariation.weight(weight.coerceIn(100, 1000)),
                            FontVariation.width(width.coerceIn(25f, 151f)),
                            FontVariation.Setting("opsz", opticalSize.coerceIn(8f, 144f)),
                            FontVariation.grade(grade.coerceIn(-200, 150)),
                        ),
                    ),
                )
            }
        }
    }

    val ui by lazy { family(430, 100f, 14f) }
    val uiMedium by lazy { family(560, 100f, 14f) }
    val label by lazy { family(500, 92f, 11f) }
}
