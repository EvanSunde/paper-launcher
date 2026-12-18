package app.atmos.ui.common

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.asAndroidBitmap
import app.atmos.core.color.AtmosPalette
import app.atmos.core.color.POPUP_BACKDROP_CHROMA
import app.atmos.core.color.popupColors
import app.atmos.ui.glass.Backdrop
import app.atmos.ui.glass.LocalBackdrop
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.spring
import kotlinx.coroutines.launch
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.atmos.core.motion.LocalMotionScale
import app.atmos.core.motion.GlideMenuMotion
import app.atmos.core.motion.Springs
import app.atmos.ui.glass.LocalPalette
import app.atmos.ui.glass.glass
import app.atmos.ui.theme.Flex
import kotlinx.coroutines.delay

class MenuItem(
    val label: String,
    val icon: ImageVector? = null,
    val destructive: Boolean = false,
    val subtitle: String? = null,
    /** A second level: gliding onto it and pausing (or tapping it) opens these items in place. */
    val children: (() -> List<MenuItem>)? = null,
    val action: () -> Unit = {},
)

/**
 * [items] are the first level (things this app or place can do); [quick] is a row of round buttons above
 * them (app info, uninstall...). Launcher options go in an item with [MenuItem.children].
 */
class MenuRequest(
    val anchor: Rect,
    val title: String?,
    val items: List<MenuItem>,
    val subtitle: String? = null,
    val quick: List<MenuItem> = emptyList(),
)

private const val QUICK = 1000

/**
 * Press, slide, release — everywhere, every time. A long-press opens the menu under the finger; sliding
 * onto an item highlights it with a haptic tick, and lifting the finger runs it. If the finger lifts on
 * nothing, the menu stays open, and any new touch can slide across it the same way (or just tap).
 * Pausing on an item with a second level opens it in place.
 */
class GlideMenuState {
    var request by mutableStateOf<MenuRequest?>(null)
        private set
    /** The level shown now (first level, or a submenu with a Back row first). */
    var page by mutableStateOf<List<MenuItem>>(emptyList())
        private set
    var pageTitle by mutableStateOf<String?>(null)
        private set
    var highlighted by mutableIntStateOf(-1)
        private set
    internal val bounds = mutableStateMapOf<Int, Rect>()
    internal var panel: Rect = Rect.Zero
    /** Item bounds in the panel's own space (where the highlight is drawn), and that space. */
    internal val local = HashMap<Int, Rect>()
    internal var panelCoords: androidx.compose.ui.layout.LayoutCoordinates? = null
    /** The finger, in root coordinates (-1e4 = none): lights the highlight and pulls the panel. */
    internal var fingerX by androidx.compose.runtime.mutableFloatStateOf(-1e4f)
    internal var fingerY by androidx.compose.runtime.mutableFloatStateOf(-1e4f)
    private val stack = ArrayList<Pair<List<MenuItem>, String?>>()
    private var glided = false
    var onTick: () -> Unit = {}
    var onCommit: () -> Unit = {}

    val isOpen get() = request != null

    fun open(req: MenuRequest) {
        bounds.clear(); local.clear(); highlighted = -1; glided = false; stack.clear()
        fingerX = -1e4f; fingerY = -1e4f
        page = req.items; pageTitle = req.title
        request = req
    }

    internal fun itemFor(key: Int): MenuItem? =
        if (key >= QUICK) request?.quick?.getOrNull(key - QUICK) else page.getOrNull(key)

    /** [p] is in root (window) coordinates. */
    fun glideTo(p: Offset) {
        fingerX = p.x; fingerY = p.y
        val i = bounds.entries.firstOrNull { it.value.contains(p) }?.key ?: -1
        if (i != highlighted) {
            highlighted = i
            if (i >= 0) { glided = true; onTick() }
        }
    }

    /** Called by the gesture that opened the menu when its finger lifts. True when it ran an item. */
    fun release(): Boolean {
        fingerX = -1e4f; fingerY = -1e4f
        val k = highlighted
        if (k >= 0 && glided) { activate(k); return true }
        highlighted = -1
        return false
    }

    internal fun activate(key: Int) {
        val item = itemFor(key) ?: return
        when {
            item === back -> goBack()
            item.children != null -> push(item)
            else -> { dismiss(); onCommit(); item.action() }
        }
    }

    internal fun push(item: MenuItem) {
        val kids = item.children?.invoke() ?: return
        stack += page to pageTitle
        page = listOf(back) + kids; pageTitle = item.label
        bounds.clear(); local.clear(); highlighted = -1; onTick()
    }

    private fun goBack() {
        val (p, t) = stack.removeLastOrNull() ?: return
        page = p; pageTitle = t; bounds.clear(); local.clear(); highlighted = -1; onTick()
    }

    fun select(i: Int) = activate(i)

    fun dismiss() {
        request = null; highlighted = -1; bounds.clear(); local.clear(); stack.clear()
        fingerX = -1e4f; fingerY = -1e4f
    }

    private val back = MenuItem("Back", Glyphs.Prev)
}

private val LocalLabelBacking = compositionLocalOf { Color.Transparent }

private fun sceneSample(backdrop: Backdrop?): List<Color> {
    if (backdrop == null) return emptyList()
    return runCatching {
        val bitmap = backdrop.blur.asAndroidBitmap()
        List(63) { i ->
            val x = ((0.5f + i % 7) * bitmap.width / 7f).toInt().coerceIn(0, bitmap.width - 1)
            val y = ((0.5f + i / 7) * bitmap.height / 9f).toInt().coerceIn(0, bitmap.height - 1)
            Color(bitmap.getPixel(x, y))
        }
    }.getOrDefault(emptyList())
}

@Composable
fun GlideMenuOverlay(state: GlideMenuState, wallpaper: AtmosPalette) {
    // The menu grows out of the point it was opened from and, when it closes, shrinks back into it
    // (the last request is kept on screen until that finishes).
    val live = state.request
    var shownReq by remember { mutableStateOf(live) }
    if (live != null && live !== shownReq) shownReq = live
    val appear = remember { Animatable(0f) }
    val motion = LocalMotionScale.current
    LaunchedEffect(live) {
        if (motion <= 0f) {
            appear.snapTo(if (live != null) 1f else 0f)
            if (live == null) shownReq = null
        } else if (live != null) {
            appear.snapTo(0f)
            appear.animateTo(1f, GlideMenuMotion.open(motion))
        } else if (shownReq != null) {
            appear.animateTo(0f, GlideMenuMotion.close())
            shownReq = null
        }
    }
    val req = shownReq ?: return
    val backdrop = LocalBackdrop.current
    val settings = LocalSettings.current
    val sceneColors = remember(backdrop) { sceneSample(backdrop) }
    val material = remember(wallpaper, sceneColors, settings.menuSurfaceTone, settings.menuGlassDensity) {
        popupColors(wallpaper, settings.menuSurfaceTone, sceneColors, settings.menuGlassDensity)
    }
    val backdropFilter = remember {
        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(POPUP_BACKDROP_CHROMA) })
    }
    // Match wallpaper (the default) is the original menu: the full-colour wallpaper glass and the
    // launcher palette, with no grey backing behind labels. Light/Dark keep the contrast-managed tone.
    val original = settings.menuSurfaceTone == app.atmos.data.SurfaceTone.Wallpaper
    val palette = if (original) LocalPalette.current else material.palette
    val danger = if (original) Color(0xFFFF7A7A) else material.danger
    val labelBacking = if (original) Color.Transparent else material.labelBacking
    // Where the pressed icon sits relative to the panel: the menu grows out of it and shrinks back in.
    val geo = remember { floatArrayOf(0f, 0f, 0.2f, 0.2f) }
    val dens = LocalDensity.current.density
    // The highlight: one tinted glass droplet that glides between items. Its leading edge moves first
    // and the trailing edge follows, so it stretches as it travels and settles like liquid.
    val hiTop = remember { Animatable(0f) }; val hiBottom = remember { Animatable(0f) }
    val hiLeft = remember { Animatable(0f) }; val hiRight = remember { Animatable(0f) }
    val hiAlpha = remember { Animatable(0f) }
    LaunchedEffect(state.highlighted, state.page) {
        val target = state.local[state.highlighted]
            ?: state.bounds[state.highlighted]?.translate(-state.panel.left, -state.panel.top)
        if (target == null) { hiAlpha.animateTo(0f, spring(1f, 900f)); return@LaunchedEffect }
        if (hiAlpha.value < 0.05f || motion <= 0f) {
            hiTop.snapTo(target.top); hiBottom.snapTo(target.bottom); hiLeft.snapTo(target.left); hiRight.snapTo(target.right)
            hiAlpha.animateTo(1f, spring(1f, if (motion <= 0f) 10_000f else 900f)); return@LaunchedEffect
        }
        val down = target.top > hiTop.value
        val right = target.left > hiLeft.value
        val fast = spring<Float>(0.62f, 900f / motion.coerceAtLeast(0.3f)); val slow = spring<Float>(0.7f, 330f / motion.coerceAtLeast(0.3f))
        launch { hiTop.animateTo(target.top, if (down) slow else fast) }
        launch { hiBottom.animateTo(target.bottom, if (down) fast else slow) }
        launch { hiLeft.animateTo(target.left, if (right) slow else fast) }
        launch { hiRight.animateTo(target.right, if (right) fast else slow) }
        hiAlpha.animateTo(1f, spring(1f, 900f))
    }
    val hiTint = remember(palette.accent, palette.glow, palette.isLight) {
        val base = androidx.compose.ui.graphics.lerp(palette.accent, palette.glow.copy(alpha = 1f), 0.35f)
        base.copy(alpha = 1f)
    }
    // Dwell: pausing on an item with a second level opens it, so gliding never has to lift.
    LaunchedEffect(state.highlighted, state.page) {
        val k = state.highlighted
        val item = state.itemFor(k) ?: return@LaunchedEffect
        if (item.children != null) { delay(340); if (state.highlighted == k) state.push(item) }
    }
    val margin = with(LocalDensity.current) { 12.dp.roundToPx() }

    CompositionLocalProvider(LocalPalette provides palette, LocalLabelBacking provides labelBacking) {
    Box(
        Modifier
            .fillMaxSize()
            .then(if (live == null) Modifier else Modifier.pointerInput(live) {
                // Every new touch while the menu is open: slide to highlight, lift to run, tap outside to close.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    state.glideTo(down.position)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) {
                            val k = state.highlighted
                            if (k >= 0) state.activate(k) else if (!state.panel.contains(ch.position)) state.dismiss()
                            break
                        }
                        state.glideTo(ch.position)
                        ch.consume()
                    }
                }
            }),
    ) {
        Layout(
            content = {
                Column(
                    Modifier
                        .width(256.dp)
                        .graphicsLayer {
                            val a = appear.value
                            val t = a.coerceAtLeast(0f)
                            // Out of the icon: from its size and place to the full panel, with a gel overshoot
                            // (the spring may pass 1). Height trails width a little, like a drop spreading.
                            val ty = (t * t * (3f - 2f * t.coerceAtMost(1f))).let { if (t > 1f) t else it }
                            alpha = GlideMenuMotion.opacity(a)
                            scaleX = geo[2] + (1f - geo[2]) * t
                            scaleY = geo[3] + (1f - geo[3]) * ty
                            translationX = geo[0] * (1f - t).coerceAtLeast(0f)
                            translationY = geo[1] * (1f - ty).coerceAtLeast(0f)
                            transformOrigin = TransformOrigin.Center
                            // Rubber band: past the panel's edge, it leans toward the finger and draws out.
                            val fy = state.fingerY
                            if (fy > -1e3f && a > 0.9f && size.height > 0f) {
                                val top = state.panel.top; val bottom = state.panel.bottom
                                val over = when { fy < top -> fy - top; fy > bottom -> fy - bottom; else -> 0f }
                                if (over != 0f) {
                                    val pull = 12f * dens * kotlin.math.tanh(over / (140f * dens))
                                    translationY += pull
                                    scaleY *= 1f + kotlin.math.abs(pull) / size.height * 0.6f
                                    scaleX *= 1f - kotlin.math.abs(pull) / size.height * 0.15f
                                }
                            }
                        }
                        .onGloballyPositioned { state.panel = it.boundsInRoot(); state.panelCoords = it }
                        .glass(RoundedCornerShape(26.dp), emphasis = 1.7f, backdropFilter = if (original) null else backdropFilter, classic = true)
                        .drawBehind {
                            val al = hiAlpha.value
                            if (al <= 0.01f) return@drawBehind
                            val top = hiTop.value; val bottom = hiBottom.value; val l = hiLeft.value; val r = hiRight.value
                            if (bottom - top < 1f || r - l < 1f) return@drawBehind
                            val h = bottom - top
                            val radius = androidx.compose.ui.geometry.CornerRadius(minOf(16f * dens, h / 2f, (r - l) / 2f))
                            val tl = Offset(l, top); val sz = androidx.compose.ui.geometry.Size(r - l, h)
                            // Wallpaper-tinted glass: a clear tint you can see on any photo, lit at the top edge.
                            val strong = if (palette.isLight) 0.30f else 0.38f
                            drawRoundRect(androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(hiTint.copy(alpha = strong * al), hiTint.copy(alpha = strong * 0.62f * al)), top, bottom),
                                tl, sz, radius)
                            // Light under the finger.
                            val fx = state.fingerX - state.panel.left; val fy = state.fingerY - state.panel.top
                            if (state.fingerX > -1e3f && fy in top..bottom) {
                                drawRoundRect(androidx.compose.ui.graphics.Brush.radialGradient(
                                    listOf(Color.White.copy(alpha = 0.22f * al), Color.Transparent), Offset(fx.coerceIn(l, r), (top + bottom) / 2f), h * 1.6f),
                                    tl, sz, radius)
                            }
                            drawRoundRect(androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(Color.White.copy(alpha = 0.34f * al), Color.White.copy(alpha = 0.06f * al)), top, bottom),
                                tl, sz, radius, style = androidx.compose.ui.graphics.drawscope.Stroke(1f * dens))
                        }
                        .padding(vertical = 8.dp),
                ) {
                    if (req.quick.isNotEmpty() && state.pageTitle == req.title) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                            req.quick.forEachIndexed { i, item -> QuickButton(state, QUICK + i, item, danger) }
                        }
                        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).height(0.7.dp).background(palette.glassEdge))
                    }
                    AnimatedContent(
                        targetState = state.page,
                        transitionSpec = {
                            val forward = targetState.firstOrNull()?.label == "Back"
                            (slideInHorizontally(Springs.Snappy.spec(motion)) { if (forward) it / 3 else -it / 3 } + fadeIn(Springs.Snappy.spec(motion))) togetherWith
                                (slideOutHorizontally(Springs.Snappy.spec(motion)) { if (forward) -it / 3 else it / 3 } + fadeOut(Springs.Snappy.spec(motion)))
                        },
                        label = "menuPage",
                    ) { items ->
                        Column {
                            state.pageTitle?.let { t ->
                                Column(Modifier.padding(horizontal = 14.dp, vertical = 3.dp).background(LocalLabelBacking.current, RoundedCornerShape(9.dp)).padding(horizontal = 4.dp, vertical = 3.dp)) {
                                    Text(t, style = TextStyle(fontFamily = Flex.uiMedium, fontSize = 13.sp, color = palette.onGlass), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (t == req.title) req.subtitle?.let { st ->
                                        Text(st, style = TextStyle(fontFamily = Flex.ui, fontSize = 11.5.sp, color = palette.onGlassMuted), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            items.forEachIndexed { i, item -> MenuRow(state, i, item, danger) }
                        }
                    }
                }
            },
        ) { measurables, constraints ->
            val p = measurables.first().measure(Constraints(maxWidth = (constraints.maxWidth - 2 * margin).coerceAtLeast(1)))
            layout(constraints.maxWidth, constraints.maxHeight) {
                val a = req.anchor
                val x = (a.center.x - p.width / 2f).toInt().coerceIn(margin, (constraints.maxWidth - p.width - margin).coerceAtLeast(margin))
                // Above the finger when there is room, so the hand does not cover the menu.
                val above = a.top - margin - p.height
                val y = (if (above > margin * 4) above.toInt() else (a.bottom + margin).toInt())
                    .coerceIn(margin, (constraints.maxHeight - p.height - margin).coerceAtLeast(margin))
                // From the icon's centre and size to the panel's.
                val pw = p.width.coerceAtLeast(1).toFloat(); val ph = p.height.coerceAtLeast(1).toFloat()
                geo[0] = a.center.x - (x + pw / 2f)
                geo[1] = a.center.y - (y + ph / 2f)
                geo[2] = (a.width / pw).coerceIn(0.12f, 0.6f)
                geo[3] = (a.height / ph).coerceIn(0.08f, 0.6f)
                p.place(x, y)
            }
        }
    }
    }
}

@Composable
private fun MenuRow(state: GlideMenuState, i: Int, item: MenuItem, danger: Color) {
    val palette = LocalPalette.current
    val hi = state.highlighted == i
    val tint = if (item.destructive) danger else palette.onGlass
    // The item under the finger lifts a touch, like the dock's icons.
    val lift by androidx.compose.animation.core.animateFloatAsState(if (hi) 1f else 0f, spring(0.55f, 700f), label = "lift")
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .onGloballyPositioned { c ->
                state.bounds[i] = c.boundsInRoot()
                state.panelCoords?.takeIf { it.isAttached }?.let { state.local[i] = it.localBoundingBoxOf(c) }
            }
            .padding(horizontal = 12.dp, vertical = if (item.subtitle != null) 8.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item.icon?.let {
            Image(it, null, Modifier.size(19.dp).graphicsLayer { val k = 1f + 0.12f * lift; scaleX = k; scaleY = k }, colorFilter = ColorFilter.tint(tint))
            Spacer(Modifier.width(13.dp))
        }
        Column(Modifier.weight(1f).background(LocalLabelBacking.current, RoundedCornerShape(7.dp)).padding(horizontal = 4.dp, vertical = 2.dp)) {
            Text(item.label, style = TextStyle(fontFamily = Flex.ui, fontSize = 15.sp, color = tint), maxLines = 1, overflow = TextOverflow.Ellipsis)
            item.subtitle?.let { Text(it, style = TextStyle(fontFamily = Flex.ui, fontSize = 12.sp, color = palette.onGlassMuted), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (item.children != null) Image(Glyphs.Next, null, Modifier.size(15.dp), colorFilter = ColorFilter.tint(palette.onGlassMuted))
    }
}

@Composable
private fun QuickButton(state: GlideMenuState, key: Int, item: MenuItem, danger: Color) {
    val palette = LocalPalette.current
    val hi = state.highlighted == key
    val tint = if (item.destructive) danger else palette.onGlass
    Column(
        Modifier.width(58.dp).onGloballyPositioned { state.bounds[key] = it.boundsInRoot() }.padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(42.dp)
                .onGloballyPositioned { c -> state.panelCoords?.takeIf { it.isAttached }?.let { state.local[key] = it.localBoundingBoxOf(c) } }
                .clip(CircleShape).background(palette.glassTint),
            contentAlignment = Alignment.Center,
        ) { item.icon?.let { Image(it, null, Modifier.size(19.dp), colorFilter = ColorFilter.tint(tint)) } }
        Spacer(Modifier.height(4.dp))
        Text(item.label, modifier = Modifier.background(LocalLabelBacking.current, RoundedCornerShape(6.dp)).padding(horizontal = 3.dp), style = TextStyle(fontFamily = Flex.ui, fontSize = 10.5.sp, color = palette.onGlassMuted, textAlign = TextAlign.Center), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
