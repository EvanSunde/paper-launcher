package app.atmos.ui.station

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import app.atmos.ui.common.pressable
import android.appwidget.AppWidgetProviderInfo
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import app.atmos.atmos
import app.atmos.core.motion.LocalMotionScale
import app.atmos.core.motion.popupSpec
import app.atmos.ui.LauncherController
import app.atmos.ui.glass.LocalPalette
import app.atmos.ui.glass.glass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Atmos's own widget picker: every installed widget with its preview, grouped by app. */
@Composable
fun WidgetPicker(controller: LauncherController) {
    val ctx = LocalContext.current
    val app = ctx.atmos
    val motion = LocalMotionScale.current
    val slide = remember { Animatable(1f) }
    val px = with(LocalDensity.current) { 700.dp.toPx() }
    LaunchedEffect(Unit) { slide.animateTo(0f, popupSpec(true, motion)) }
    val scope = rememberCoroutineScope()
    val closing = androidx.compose.runtime.remember { booleanArrayOf(false) }
    fun dismiss() = scope.launch {
        if (closing[0]) return@launch
        closing[0] = true
        slide.animateTo(1f, popupSpec(false, motion, 1f - slide.value)); controller.closeSheet()
    }
    BackHandler { dismiss() }
    val providers by produceState<List<AppWidgetProviderInfo>>(emptyList()) { value = withContext(Dispatchers.IO) { app.widgets.providers() } }
    // A soft scrim follows the sheet, so Home recedes as it rises.
    Box(Modifier.fillMaxSize().drawBehind { drawRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.24f * (1f - slide.value))) }
        .pointerInput(Unit) { detectTapGestures { dismiss() } }) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.82f)
                .graphicsLayer { translationY = slide.value * px }
                .glass(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp), emphasis = 1.9f)
                .pointerInput(Unit) { detectTapGestures { } }
                .navigationBarsPadding().padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Big("Add a widget", 22.sp)
            Body("Widgets take the wallpaper's colors. Add several to one stack and Paper shows the one you use at each hour.", muted = true, lines = 3, size = 13.sp)
            Spacer(Modifier.height(10.dp))
            // Grouped by app; each preview keeps the widget's own shape, at the width it will really have.
            val groups = remember(providers) { providers.groupBy { it.provider.packageName }.entries.toList() }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                groups.forEach { (pkg, list) ->
                    item("h:$pkg") {
                        val appName = remember(pkg) { runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg) }
                        Body(appName, muted = true, size = 12.sp, modifier = Modifier.padding(top = 10.dp, start = 4.dp))
                    }
                    items(list, key = { it.provider.flattenToShortString() }) { p ->
                        val preview by produceState<ImageBitmap?>(null, p) {
                            value = withContext(Dispatchers.IO) {
                                runCatching {
                                    val d = p.loadPreviewImage(ctx, 0) ?: p.loadIcon(ctx, 0) ?: return@runCatching null
                                    val iw = d.intrinsicWidth.coerceAtLeast(1); val ih = d.intrinsicHeight.coerceAtLeast(1)
                                    val w = 720.coerceAtMost(iw * 2); val h = (w.toFloat() * ih / iw).toInt().coerceIn(1, 1200)
                                    d.toBitmap(w, h).asImageBitmap()
                                }.getOrNull()
                            }
                        }
                        val dens = ctx.resources.displayMetrics.density
                        val cellsW = if (p.targetCellWidth > 0) p.targetCellWidth else ((p.minWidth / dens + 30) / 74).toInt().coerceIn(1, 5)
                        val cellsH = if (p.targetCellHeight > 0) p.targetCellHeight else ((p.minHeight / dens + 30) / 92).toInt().coerceIn(1, 6)
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(LocalPalette.current.glassTint)
                                .pressable({ controller.addWidget(p) }, pressedScale = 0.97f).padding(10.dp),
                        ) {
                            preview?.let { img ->
                                val aspect = img.width.toFloat() / img.height
                                Box(Modifier.fillMaxWidth().heightIn(max = 220.dp), contentAlignment = Alignment.Center) {
                                    Image(img, null, Modifier.fillMaxWidth(if (aspect < 1.2f) 0.55f else 1f).aspectRatio(aspect).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Fit)
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Body(p.loadLabel(ctx.packageManager), modifier = Modifier.weight(1f))
                                Body("$cellsW × $cellsH", muted = true, size = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
