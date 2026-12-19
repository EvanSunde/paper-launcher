package app.atmos.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * One consistent line-icon set for Settings: 24 dp grid, 1.8 dp round strokes. Drawn here so Settings
 * needs no icon library. Tint with Icon(tint = ...); the black stroke is only a placeholder for the tint.
 */
internal object SettingsIcons {
    private fun line(vararg paths: String, filled: String? = null, width: Float = 1.8f): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
            paths.forEach { d ->
                addPath(addPathNodes(d), stroke = SolidColor(Color.Black), strokeLineWidth = width,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            }
            filled?.let { addPath(addPathNodes(it), fill = SolidColor(Color.Black)) }
        }.build()

    private const val RING = "a7 7 0 1 0 0 14a7 7 0 1 0 0-14z"

    val Back by lazy { line("M19 12H5", "M11 6l-6 6 6 6") }
    val Search by lazy { line("M11 4$RING", "M20 20l-4-4") }
    val Close by lazy { line("M6.5 6.5l11 11", "M17.5 6.5l-11 11") }
    val More by lazy { line("M12 5.5v0.01", "M12 12v0.01", "M12 18.5v0.01", width = 2.6f) }
    val ChevronRight by lazy { line("M9.5 6l6 6-6 6") }
    val ChevronDown by lazy { line("M6 9.5l6 6 6-6") }
    val Check by lazy { line("M5 12.5l4.5 4.5L19 7.5", width = 2.1f) }
    val Home by lazy { line("M4 11l8-7 8 7", "M6 9.5V20h12V9.5", "M10 20v-5h4v5") }
    val Drawer by lazy { line("M5 5h5v5H5z", "M14 5h5v5h-5z", "M5 14h5v5H5z", "M14 14h5v5h-5z") }
    val Station by lazy { line("M4 5h16v6H4z", "M4 14h7v5H4z", "M14 14h6v5h-6z") }
    val Clock by lazy { line("M12 5$RING", "M12 8.5V12l2.8 1.8") }
    val Wallpaper by lazy { line("M4 5h16v14H4z", "M4 16l5-5 4 4 2.5-2.5L20 17", "M15.5 8.5v0.01", width = 1.8f) }
    val Glass by lazy { line("M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z", "M18.5 16.5l.6 1.4 1.4.6-1.4.6-.6 1.4-.6-1.4-1.4-.6 1.4-.6z") }
    val Icons by lazy { line("M8 4h8a4 4 0 0 1 4 4v8a4 4 0 0 1-4 4H8a4 4 0 0 1-4-4V8a4 4 0 0 1 4-4z", "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6z") }
    val Motion by lazy { line("M3 14c3 0 3-6 6-6s3 8 6 8 3-6 6-6") }
    val Bell by lazy { line("M6 16v-5a6 6 0 0 1 12 0v5l1.5 2h-15z", "M10 20.5h4") }
    val Ai by lazy { line("M10 4l1.4 4.1 4.1 1.4-4.1 1.4L10 15l-1.4-4.1-4.1-1.4 4.1-1.4z", "M17.5 14l.7 1.8 1.8.7-1.8.7-.7 1.8-.7-1.8-1.8-.7 1.8-.7z") }
    val Key = line("M8 15a4 4 0 1 1 3.87-5H21v3h-2v2.5h-3V13h-4.13A4 4 0 0 1 8 15z", "M7 11h.01")
    val Privacy by lazy { line("M12 3l7 3v5c0 4.5-3 8-7 10-4-2-7-5.5-7-10V6z", "M9 12l2 2 4-4") }
    val Layers by lazy { line("M12 4l8 4-8 4-8-4z", "M4 12l8 4 8-4", "M4 16l8 4 8-4") }
    val Lock by lazy { line("M6.5 11h11v9h-11z", "M9 11V8.2a3 3 0 0 1 6 0V11") }
    val Undo by lazy { line("M9 6L4 11l5 5", "M4 11h10.5a5 5 0 0 1 0 10H11") }
    val Sparkle by lazy { line("M12 3.5l1.7 5 5 1.7-5 1.7-1.7 5-1.7-5-5-1.7 5-1.7z", "M18.5 15.5l.7 2 2 .7-2 .7-.7 2-.7-2-2-.7 2-.7z") }
    val Reset by lazy { line("M5.5 12a6.5 6.5 0 1 0 2-4.7", "M5 4.5v4h4") }
    val Tune by lazy { line("M4 7h8", "M18 7h2", "M4 17h2", "M12 17h8", "M15 5a2 2 0 1 0 0 4a2 2 0 1 0 0-4z", "M9 15a2 2 0 1 0 0 4a2 2 0 1 0 0-4z") }
    val Play by lazy { line(filled = "M8 5.5v13l10.5-6.5z") }
    val Info by lazy { line("M12 5$RING", "M12 11.5v4", "M12 8.5v0.01") }
    val Download by lazy { line("M12 4v11", "M7 10l5 5 5-5", "M5 20h14") }
    val Drop by lazy { line("M12 3.5c3.5 4.2 6 7.4 6 10.5a6 6 0 0 1-12 0c0-3.1 2.5-6.3 6-10.5z") }
    val Dock by lazy { line("M4 14h16a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-3a1 1 0 0 1 1-1z", "M7.5 16.5v0.01", "M12 16.5v0.01", "M16.5 16.5v0.01", "M8 5h8v6H8z") }
    val Gesture by lazy { line("M9 11V5.5a1.5 1.5 0 0 1 3 0V10", "M12 9.5a1.5 1.5 0 0 1 3 0V11", "M15 10.5a1.5 1.5 0 0 1 3 0V15a6 6 0 0 1-6 6h-1a5 5 0 0 1-4-2l-3-4a1.5 1.5 0 0 1 2.3-1.9L9 15") }
    val Text by lazy { line("M5 6h14", "M12 6v13", "M9 19h6") }
    val Water by lazy { line("M3 9c2 0 2-2 4.5-2S9.5 9 12 9s2-2 4.5-2S19 9 21 9", "M3 14c2 0 2-2 4.5-2s2 2 4.5 2 2-2 4.5-2 2.5 2 4.5 2", "M3 19c2 0 2-2 4.5-2s2 2 4.5 2 2-2 4.5-2 2.5 2 4.5 2") }
    val Cards by lazy { line("M5 8h14v11H5z", "M7 5h10") }
    val Backup by lazy { line("M7 18a4 4 0 0 1-.5-8A6 6 0 0 1 18 9a4.5 4.5 0 0 1-1 9", "M12 11v7", "M9.5 13.5L12 11l2.5 2.5") }
    val Forget by lazy { line("M5 7h14", "M10 7V5h4v2", "M7 7l1 12h8l1-12") }

    // Sample app symbols for the live previews.
    val SamplePhone by lazy { line("M7 4h3l1.5 4-2 1.2a10 10 0 0 0 5.3 5.3l1.2-2 4 1.5v3a2 2 0 0 1-2 2A15 15 0 0 1 5 6a2 2 0 0 1 2-2z") }
    val SampleMessage by lazy { line("M4 6h16v10H9l-5 4z") }
    val SampleCamera by lazy { line("M4 8h4l2-2.5h4L16 8h4v11H4z", "M12 10a3 3 0 1 0 0 6a3 3 0 1 0 0-6z") }
    val SampleMusic by lazy { line("M9 17.5V6l10-2v11.5", "M6.5 15a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5z", "M16.5 13a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5z") }
    val SampleMap by lazy { line("M12 21s-6-5.5-6-11a6 6 0 0 1 12 0c0 5.5-6 11-6 11z", "M12 8a2 2 0 1 0 0 4a2 2 0 1 0 0-4z") }
    val samples by lazy { listOf(SamplePhone, SampleMessage, SampleCamera, SampleMusic, SampleMap) }
}
