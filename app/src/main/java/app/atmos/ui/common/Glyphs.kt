package app.atmos.ui.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import app.atmos.data.ChipKind

/** Small line glyphs in the same stroke language as the icons. Tinted at draw time. */
object Glyphs {
    private fun line(name: String, vararg paths: String, filled: Set<Int> = emptySet()): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEachIndexed { i, p ->
                addPath(
                    pathData = addPathNodes(p),
                    fill = if (i in filled) SolidColor(Color.Black) else null,
                    stroke = if (i in filled) null else SolidColor(Color.Black),
                    strokeLineWidth = 1.8f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    val Bolt = line("bolt", "M13 3 L5 13.5 H11 L10 21 L18.5 10 H12.5 Z")
    val Battery = line("battery", "M4 8 H18 V16 H4 Z", "M20 10.5 V13.5", "M6.5 10.5 V13.5")
    val Sliders = line("sliders", "M4 7 H9 M13 7 H20 M4 17 H13 M17 17 H20", "M13 7 A2 2 0 1 1 9 7 A2 2 0 1 1 13 7 M17 17 A2 2 0 1 1 13 17 A2 2 0 1 1 17 17")
    val Wifi = line("wifi", "M2 8 Q12 0 22 8 M5.5 12 Q12 6.5 18.5 12 M9 16 Q12 13.3 15 16 M12 19 V19.3")
    val Bluetooth = line("bluetooth", "M6 6 L17 16 L11 21 V3 L17 8 L6 18")
    val Camera = line("camera", "M3 7 H7 L9 4 H15 L17 7 H21 V20 H3 Z", "M16 13 A4 4 0 1 1 8 13 A4 4 0 1 1 16 13")
    val Cast = line("cast", "M3 7 V4 H21 V19 H15 M3 11 A8 8 0 0 1 11 19 M3 15 A4 4 0 0 1 7 19 M3 19 H3.2")
    val Mute = line("mute", "M4 9.5 H8 L13 5 V19 L8 14.5 H4 Z M17 10 L21 14 M21 10 L17 14")
    val Hotspot = line("hotspot", "M9 21 L12 12 L15 21 M8.5 14 A5 5 0 1 1 15.5 14 M5.5 17 A9 9 0 1 1 18.5 17")
    val NoNet = line("nonet", "M2.5 9 C8 3.8 16 3.8 21.5 9", "M5.5 12.3 C9.4 8.8 14.6 8.8 18.5 12.3", "M9 15.6 C10.8 14.2 13.2 14.2 15 15.6", "M3 3 L21 21")
    val Plane = line("plane", "M12 2.8 C13 2.8 13.4 4 13.4 5 V9.5 L21 14 V16 L13.4 13.6 V18 L15.6 19.8 V21.2 L12 20.2 L8.4 21.2 V19.8 L10.6 18 V13.6 L3 16 V14 L10.6 9.5 V5 C10.6 4 11 2.8 12 2.8 Z")
    val Moon = line("moon", "M20 14.5 A8 8 0 1 1 9.5 4 A6.5 6.5 0 0 0 20 14.5 Z")
    val Bell = line("bell", "M6 16.5 V11 A6 6 0 0 1 18 11 V16.5 L19.5 18 H4.5 Z", "M10 20.5 H14")
    val Headphones = line("headphones", "M4 15 V12 A8 8 0 0 1 20 12 V15", "M4 14 H7 V20 H4 Z", "M17 14 H20 V20 H17 Z")
    val Alarm = line("alarm", "M12 21 A7.5 7.5 0 1 0 12 6 A7.5 7.5 0 1 0 12 21 Z", "M12 9.5 V13.5 L14.5 15", "M4 5.5 L6.5 3.5", "M20 5.5 L17.5 3.5")
    val Search = line("search", "M10.5 17 A6.5 6.5 0 1 0 10.5 4 A6.5 6.5 0 1 0 10.5 17 Z", "M15.5 15.5 L20.5 20.5")
    val Info = line("info", "M12 21 A9 9 0 1 0 12 3 A9 9 0 1 0 12 21 Z", "M12 11 V16.5", "M12 7.6 V7.8")
    val Trash = line("trash", "M4.5 6.5 H19.5", "M9.5 6.5 V4.5 H14.5 V6.5", "M6.5 6.5 L7.5 20 H16.5 L17.5 6.5")
    val Hide = line("hide", "M2.5 12 C5 7.5 8.3 5.5 12 5.5 C15.7 5.5 19 7.5 21.5 12 C19 16.5 15.7 18.5 12 18.5 C8.3 18.5 5 16.5 2.5 12 Z", "M12 14.8 A2.8 2.8 0 1 0 12 9.2 A2.8 2.8 0 1 0 12 14.8 Z", "M4 4 L20 20")
    val Pin = line("pin", "M9 3.5 H15 L14 9 L17.5 12.5 H6.5 L10 9 Z", "M12 12.5 V20.5")
    val Gear = line("gear", "M12 15 A3 3 0 1 0 12 9 A3 3 0 1 0 12 15 Z", "M12 2.5 V5 M12 19 V21.5 M2.5 12 H5 M19 12 H21.5 M5.3 5.3 L7.1 7.1 M16.9 16.9 L18.7 18.7 M5.3 18.7 L7.1 16.9 M16.9 7.1 L18.7 5.3")
    val Image = line("image", "M4 5 H20 V19 H4 Z", "M4 16 L9 11 L13 15 L15.5 12.5 L20 17", "M15.5 9.2 A1.4 1.4 0 1 0 15.5 6.4 A1.4 1.4 0 1 0 15.5 9.2 Z")
    val Shortcut = line("shortcut", "M7 17 L17 7", "M9 7 H17 V15")
    val Calc = line("calc", "M6 3.5 H18 V20.5 H6 Z", "M8.5 7 H15.5", "M9 11.5 H9.2 M12 11.5 H12.2 M15 11.5 H15.2 M9 14.5 H9.2 M12 14.5 H12.2 M15 14.5 H15.2 M9 17.5 H9.2 M12 17.5 H12.2 M15 17.5 H15.2")
    val Globe = line("globe", "M12 21 A9 9 0 1 0 12 3 A9 9 0 1 0 12 21 Z", "M3 12 H21", "M12 3 C9.3 6 9.3 18 12 21 C14.7 18 14.7 6 12 3 Z")
    val Timer = line("timer", "M12 21 A7.5 7.5 0 1 0 12 6 A7.5 7.5 0 1 0 12 21 Z", "M12 13.5 L15 10.5", "M10 2.8 H14")

    val Heart = line("heart", "M12 20 C5 15 3 11.5 3 8.6 C3 6 5 4 7.4 4 C9.3 4 10.9 5.1 12 6.8 C13.1 5.1 14.7 4 16.6 4 C19 4 21 6 21 8.6 C21 11.5 19 15 12 20 Z")
    val HeartFilled = line("heartf", "M12 20 C5 15 3 11.5 3 8.6 C3 6 5 4 7.4 4 C9.3 4 10.9 5.1 12 6.8 C13.1 5.1 14.7 4 16.6 4 C19 4 21 6 21 8.6 C21 11.5 19 15 12 20 Z", filled = setOf(0))
    val Prev = line("prev", "M15 5 L8 12 L15 19")
    val Next = line("next", "M9 5 L16 12 L9 19")
    val Keep = line("keep", "M6 4 H18 V20 L12 15.5 L6 20 Z")
    val Ban = line("ban", "M12 21 A9 9 0 1 0 12 3 A9 9 0 1 0 12 21 Z", "M5.6 5.6 L18.4 18.4")
    val Folder = line("folder", "M3.5 6.5 H9.5 L11.5 8.5 H20.5 V18.5 H3.5 Z")
    val Plus = line("plus", "M12 5 V19", "M5 12 H19")
    val Close = line("close", "M6 6 L18 18", "M18 6 L6 18")
    val Play = line("play", "M8 5 L19 12 L8 19 Z", filled = setOf(0))
    val Pause = line("pause", "M7 5 H10 V19 H7 Z", "M14 5 H17 V19 H14 Z", filled = setOf(0, 1))
    val SkipNext = line("skipn", "M6 5 L15 12 L6 19 Z", "M17 5 V19", filled = setOf(0))
    val SkipPrev = line("skipp", "M18 5 L9 12 L18 19 Z", "M7 5 V19", filled = setOf(0))
    val Check = line("check", "M5 12.5 L10 17.5 L19 7")
    val Note = line("note", "M5 4 H15 L19 8 V20 H5 Z", "M15 4 V8 H19", "M8 12 H16 M8 15.5 H14")
    val Calendar = line("calendar", "M4 6 H20 V20 H4 Z", "M4 10 H20", "M8 3.5 V7 M16 3.5 V7")
    val Bars = line("bars", "M5 20 V13 M10 20 V8 M15 20 V11 M20 20 V5")
    val Phone = line("phone", "M8 3 H16 V21 H8 Z", "M11 18 H13")
    val Widget = line("widget", "M4 4 H11 V11 H4 Z", "M13 4 H20 V11 H13 Z", "M4 13 H11 V20 H4 Z", "M13 13 H20 V20 H13 Z")
    val Bell2 = line("bellring", "M6 16.5 V11 A6 6 0 0 1 18 11 V16.5 L19.5 18 H4.5 Z", "M10 20.5 H14", "M3 8 C3.5 6 4.5 4.6 6 3.6 M21 8 C20.5 6 19.5 4.6 18 3.6")
    val Flash = line("flash", "M8 3 H16 L14 9 V21 H10 V9 Z")
    val Sun = line("sun", "M12 16 A4 4 0 1 0 12 8 A4 4 0 1 0 12 16 Z", "M12 2.5 V5 M12 19 V21.5 M2.5 12 H5 M19 12 H21.5 M5.3 5.3 L7 7 M17 17 L18.7 18.7 M5.3 18.7 L7 17 M17 7 L18.7 5.3")
    val Steps = line("steps", "M8 3.5 C10 3.5 10.5 6 10 9 C9.6 11 7 11.5 6.2 9.6 C5.4 7.5 6 3.5 8 3.5 Z", "M16 9.5 C18 9.5 18.5 12 18 15 C17.6 17 15 17.5 14.2 15.6 C13.4 13.5 14 9.5 16 9.5 Z")
    val Sparkle = line("sparkle", "M12 3 L13.8 10.2 L21 12 L13.8 13.8 L12 21 L10.2 13.8 L3 12 L10.2 10.2 Z")
    val Share = line("share", "M8 12 a2.4 2.4 0 1 1 -4.8 0 a2.4 2.4 0 1 1 4.8 0", "M20.4 6 a2.4 2.4 0 1 1 -4.8 0 a2.4 2.4 0 1 1 4.8 0", "M20.4 18 a2.4 2.4 0 1 1 -4.8 0 a2.4 2.4 0 1 1 4.8 0", "M7.8 10.9 L15.8 7.1", "M7.8 13.1 L15.8 16.9")
    val Gesture = line("gesture", "M9 11 V5.5 a1.5 1.5 0 0 1 3 0 V11", "M12 10 V8.5 a1.5 1.5 0 0 1 3 0 V11", "M15 10.5 a1.5 1.5 0 0 1 3 0 V15 a6 6 0 0 1 -6 6 H11 a5 5 0 0 1 -4 -2 L4.5 15.5 a1.5 1.5 0 0 1 2.3 -1.9 L9 15.5")
    val Edit = line("edit", "M4 20 H8 L19 9 L15 5 L4 16 Z", "M13 7 L17 11")
    val Up = line("up", "M6 15 L12 9 L18 15")
    val Down = line("down", "M6 9 L12 15 L18 9")
    val More = line("more", "M5 12 h0.01", "M12 12 h0.01", "M19 12 h0.01")
    val Grid = line("grid", "M4 4 H10 V10 H4 Z", "M14 4 H20 V10 H14 Z", "M4 14 H10 V20 H4 Z", "M14 14 H20 V20 H14 Z")
    val Clock = line("clock", "M12 21 A9 9 0 1 0 12 3 A9 9 0 1 0 12 21 Z", "M12 7.5 V12 L15 14")

    val Reply = line("reply", "M10 6 L4 11.5 L10 17", "M4.5 11.5 H14 C17.5 11.5 20 14 20 18")
    val Call = line("call", "M5 4 H9 L10.5 8.5 L8.3 10 C9.3 12.2 11.8 14.7 14 15.7 L15.5 13.5 L20 15 V19 C20 19.6 19.6 20 19 20 C11 20 4 13 4 5 C4 4.4 4.4 4 5 4 Z")
    val Video = line("video", "M3.5 7 H15 V17 H3.5 Z", "M15 10.5 L20.5 7.5 V16.5 L15 13.5")
    val Navigate = line("navigate", "M12 3 L19.5 20 L12 16 L4.5 20 Z")
    val Copy = line("copy", "M8 8 H19 V20 H8 Z", "M5 16 V4 H16")
    val Speaker = line("speaker", "M4 9.5 H8 L13 5 V19 L8 14.5 H4 Z", "M16.5 9 C17.7 10.7 17.7 13.3 16.5 15", "M19 6.5 C21.4 9.8 21.4 14.2 19 17.5")
    val Open = line("open", "M14 4 H20 V10", "M20 4 L11 13", "M18 14 V20 H4 V6 H10")

    fun forChip(kind: ChipKind): ImageVector = when (kind) {
        ChipKind.Battery -> Battery
        ChipKind.Charging -> Bolt
        ChipKind.Network -> NoNet
        ChipKind.Airplane -> Plane
        ChipKind.Dnd -> Moon
        ChipKind.Ringer -> Bell
        ChipKind.Headphones -> Headphones
        ChipKind.Alarm -> Alarm
        ChipKind.Needs -> Bell2
        ChipKind.Media -> Play
        ChipKind.Code -> Sparkle
        ChipKind.Live -> Sparkle
        ChipKind.Event -> Calendar
        ChipKind.Context -> Sparkle
    }
}
