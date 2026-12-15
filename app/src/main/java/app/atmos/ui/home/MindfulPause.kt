package app.atmos.ui.home

import app.atmos.ui.common.pressable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.atmos.core.motion.LocalMotionScale
import app.atmos.ui.LauncherController
import app.atmos.ui.common.AppIconView
import app.atmos.ui.glass.LocalPalette
import app.atmos.ui.glass.glass
import app.atmos.ui.theme.Flex

/**
 * A three-second breath before an app you asked Atmos to slow down. The ring fills while the icon
 * breathes; "Open" unlocks when it is full. "Not now" or Back dismisses it.
 */
@Composable
fun MindfulPause(p: LauncherController.Pause, onResolve: (Boolean) -> Unit) {
    val palette = LocalPalette.current
    val motion = LocalMotionScale.current
    val ring = remember(p) { Animatable(0f) }
    val appear = remember(p) { Animatable(0f) }
    LaunchedEffect(p) {
        appear.animateTo(1f, tween((260 / motion).toInt()))
        ring.animateTo(1f, tween(3000, easing = LinearEasing))
    }
    val ready = ring.value >= 1f
    // Slow in-out breathing of the icon: one breath over the three seconds.
    val breath = 1f + 0.08f * kotlin.math.sin(ring.value * Math.PI).toFloat()

    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = appear.value }
            .background(palette.scrim.copy(alpha = 0.55f))
            .pointerInput(p) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .graphicsLayer { val s = 0.94f + 0.06f * appear.value; scaleX = s; scaleY = s }
                .clip(RoundedCornerShape(28.dp))
                .glass(RoundedCornerShape(28.dp), emphasis = 1.4f)
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(112.dp)) {
                    val w = 3.dp.toPx()
                    drawArc(palette.glassEdge, 0f, 360f, false, style = Stroke(w))
                    drawArc(palette.accent, -90f, 360f * ring.value, false, style = Stroke(w, cap = StrokeCap.Round))
                }
                AppIconView(p.entry, 54.dp, Modifier.graphicsLayer { scaleX = breath; scaleY = breath }, onGlass = true)
            }
            Spacer(Modifier.height(16.dp))
            Text(
                if (ready) "Still want ${p.entry.label}?" else "Take a breath",
                style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 19.sp, color = palette.onGlass, textAlign = TextAlign.Center),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                when (p.opensToday) {
                    0 -> "First time today"
                    1 -> "Opened once today"
                    else -> "Opened ${p.opensToday} times today"
                },
                style = TextStyle(fontFamily = Flex.ui, fontSize = 13.sp, color = palette.onGlassMuted, textAlign = TextAlign.Center),
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PauseButton("Not now", strong = true) { onResolve(false) }
                PauseButton("Open", strong = false, enabled = ready) { onResolve(true) }
            }
        }
    }
}

@Composable
private fun PauseButton(label: String, strong: Boolean, enabled: Boolean = true, onTap: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        Modifier
            .width(112.dp)
            .clip(RoundedCornerShape(50))
            .background(if (strong) palette.accent.copy(alpha = 0.28f) else palette.glassTint)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .pressable({ if (enabled) onTap() })
            .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 14.sp, color = palette.onGlass))
    }
}
