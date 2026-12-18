package app.atmos

import androidx.compose.runtime.Composable
import app.atmos.data.AtmosSettings
import app.atmos.settings.Reveal
import app.atmos.settings.SliderRow
import app.atmos.settings.ToggleRow
import app.atmos.data.IconStyle
import app.atmos.data.MAX_ICON_GLASS
import app.atmos.data.MIN_ICON_GLASS
import app.atmos.data.SettingsStore
import app.atmos.ui.clock.GlassClockSettings
import app.atmos.ui.clock.GlassLook
import kotlin.math.roundToInt

@Composable
internal fun DockIconGlassSettings(s: AtmosSettings, store: SettingsStore) {
    FinishControl("Frosted dock icons", "Line icons only. Separate from the glass dock panel.",
        "Dock icon glass strength", s.dockIconGlass, s.dockIconGlassStrength, MIN_ICON_GLASS..MAX_ICON_GLASS,
        allowed = s.iconStyle == IconStyle.Line,
        onToggle = { v -> store.update { it.copy(dockIconGlass = v) } },
        onStrength = { v -> store.update { it.copy(dockIconGlassStrength = v) } })
}

@Composable
internal fun DrawerIconGlassSettings(s: AtmosSettings, store: SettingsStore) {
    FinishControl("Wallpaper glass icons", "Curved wallpaper glass around app icons. Separate from the drawer frost.",
        "Drawer icon glass strength", s.drawerIconGlass, s.drawerIconGlassStrength, MIN_ICON_GLASS..MAX_ICON_GLASS,
        onToggle = { v -> store.update { it.copy(drawerIconGlass = v) } },
        onStrength = { v -> store.update { it.copy(drawerIconGlassStrength = v) } })
}

@Composable
internal fun ClockSheenSettings(look: GlassLook, store: GlassClockSettings) {
    FinishControl("Bend wallpaper through the digits", "Uses the Paper wallpaper. Turn off for the original frosted finish.",
        "Refraction strength", look.refractWallpaper, look.refractionStrength, 0f..1f,
        onToggle = { v -> store.update { it.copy(refractWallpaper = v) } },
        onStrength = { v -> store.update { it.copy(refractionStrength = v) } })
    FinishControl("Lit edge", "Highlights the beveled edges of the Liquid Glass digits.",
        "Lit edge strength", look.litEdge, look.edgeStrength, 0f..1f,
        onToggle = { v -> store.update { it.copy(litEdge = v) } },
        onStrength = { v -> store.update { it.copy(edgeStrength = v) } })
}

/** A finish that can be switched on, with its strength revealed under it (Settings' shared row and slider). */
@Composable
private fun FinishControl(
    label: String,
    detail: String,
    strengthLabel: String,
    enabled: Boolean,
    strength: Float,
    range: ClosedFloatingPointRange<Float>,
    allowed: Boolean = true,
    onToggle: (Boolean) -> Unit,
    onStrength: (Float) -> Unit,
) {
    ToggleRow(label, enabled, supporting = detail, enabled = allowed, onChange = onToggle)
    Reveal(enabled && allowed) {
        SliderRow(strengthLabel, strength, range, { "${(it * 100).roundToInt()}%" }, onFinished = onStrength)
    }
}
