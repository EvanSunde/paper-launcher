package app.atmos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.atmos.data.AtmosSettings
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
    FinishControl("Frosted drawer icons", "Line icons only. Separate from the drawer background.",
        "Drawer icon glass strength", s.drawerIconGlass, s.drawerIconGlassStrength, MIN_ICON_GLASS..MAX_ICON_GLASS,
        allowed = s.iconStyle == IconStyle.Line,
        onToggle = { v -> store.update { it.copy(drawerIconGlass = v) } },
        onStrength = { v -> store.update { it.copy(drawerIconGlassStrength = v) } })
}

@Composable
internal fun ClockSheenSettings(look: GlassLook, store: GlassClockSettings) {
    FinishControl("Bend wallpaper through the digits", "Uses the Paper wallpaper. Turn off for the original frosted finish.",
        "Refraction strength", look.refractWallpaper, look.refractionStrength, 0f..1f,
        onToggle = { v -> store.update { it.copy(refractWallpaper = v) } },
        onStrength = { v -> store.update { it.copy(refractionStrength = v) } })
    FinishControl("Lit edge", "The original glint along the Liquid Glass digits.",
        "Lit edge strength", look.litEdge, look.edgeStrength, 0f..1f,
        onToggle = { v -> store.update { it.copy(litEdge = v) } },
        onStrength = { v -> store.update { it.copy(edgeStrength = v) } })
}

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
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(enabled, enabled = allowed, role = Role.Switch, onValueChange = onToggle)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = if (allowed) c.onSurface else c.onSurfaceVariant)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        Switch(checked = enabled, onCheckedChange = null, enabled = allowed)
    }
    if (enabled && allowed) {
        var pending by remember(strength) { mutableFloatStateOf(strength.coerceIn(range)) }
        Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(strengthLabel, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text("${(pending * 100).roundToInt()}%", color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        Slider(pending, { pending = it }, valueRange = range, steps = 19,
            modifier = Modifier.semantics { contentDescription = strengthLabel },
            onValueChangeFinished = { onStrength(pending) })
    }
}
