package com.pretorian.tv

import androidx.compose.foundation.layout.fillMaxHeight

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import android.view.KeyEvent as AKey
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.gestures.animateScrollBy
import kotlinx.coroutines.launch
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.composed
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * ROTARY 2027 — the one design (owner rule, 29.11.2026: docs/rotary2027/img/00_RULE_DESIGN_1/2.png).
 * A thin arc from the upper-left to the lower-left corner; the items (glyph + label + value) slide along it;
 * one rounded selector with a thin silver hairline stays fixed at half the height. Fading by distance 100 / 55 / 25 / 9 %.
 * Every menu of the app uses this one component; nothing else draws a navigation list.
 */
object Rot {
    // NEW DAWN: the same panels in neutral near-black (no navy); NAVY SKY keeps its blue
    val Bg1 get() = if (Nd.on) Color(0xFF0B0D12) else Color(0xFF13223A)        // upper-left of the background
    val Bg2 get() = if (Nd.on) Color(0xFF07080C) else Color(0xFF0A1322)        // lower-right
    val Arc = Color(0xFF9AA4B4)        // PRIME DIRECTIVE 29.11.: the arc is clearly visible, the dots sit on it
    val Sel = Color(0xE6202E46)        // fill of round logo slots / bar selector (the list selector is only a white outline)
    val Dot = Color(0xFFB4BCC8)        // a row's dot on the arc (white when it is the chosen row)
    val SelLine = Color(0xFFC9D1DD)    // selector hairline
    val Text = Color(0xFFE8ECF2)
    val Soft = Color(0xFF93A0B4)
    val Box = Color(0xFF6E7C90)        // checkbox / radio outline
    const val VISIBLE = 4f
    const val MS = 170
    fun alpha(steps: Float): Float = when {
        steps < 1f -> 1f - .45f * steps
        steps < 2f -> .55f - .30f * (steps - 1f)
        steps < 3f -> .25f - .16f * (steps - 2f)
        else -> (.09f * (4f - steps)).coerceAtLeast(0f)
    }
}

/** One entry of a rotor. [icon] a drawable, or [flag] an emoji flag, or [radio] a round marker (as in the rule images).
 *  On the right: [value] text, a [check] box, or a [chevron] for a child menu. */
data class RotorItem(
    val id: String,
    val label: String,
    val icon: Int? = null,
    val flag: String? = null,
    val radio: Boolean = false,
    val value: String? = null,
    val check: Boolean? = null,
    val chevron: Boolean = false,
    val badge: Boolean = false,
    /** a custom glyph (a channel logo, a poster) drawn in the glyph slot */
    val lead: (@Composable (Dp) -> Unit)? = null,
    /** an icon keeps its own colour (ROTOR 03: the gold favourite star) */
    val keepColor: Boolean = false,
    /** owner 30.11.: the row being rearranged shivers */
    val shake: Boolean = false,
    /** NEW DAWN: width of the lead slot in row heights (episode pictures are wider) */
    val leadW: Float = 1f,
    /** NEW DAWN: a row that cannot be played yet (grey label) */
    val dim: Boolean = false,
    /** owner 30.12.2026: a coloured value (green = watched, blue = coming) */
    val valueColor: Color? = null,
)

/** Rotor click (Codex's sample), quiet, only while the app is in front and nothing plays full screen. Settings › Appearance can turn it off. */
object RotorSound {
    private var pool: android.media.SoundPool? = null
    private var sample = 0
    private var ready = false
    var enabled: Boolean get() = Prefs.bool("rotor_sound", true); set(v) { Prefs.put("rotor_sound", v) }  // i18n-ignore
    fun preload(ctx: android.content.Context) {
        if (pool != null) return
        try {
            val a = android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            val p = android.media.SoundPool.Builder().setMaxStreams(1).setAudioAttributes(a).build()
            pool = p
            p.setOnLoadCompleteListener { _, id, st -> if (id == sample) ready = st == 0 }
            sample = p.load(ctx.applicationContext, R.raw.rotor_click, 1)
        } catch (_: Throwable) { pool = null }
    }
    fun step() {
        val p = pool ?: return
        if (!ready || !enabled || Preview.player != null) return
        try { p.play(sample, .2f, .2f, 1, 0, 1f) } catch (_: Throwable) {}
    }
}

/** The navy background with the faint line motif, shared by every rotary screen. */
@Composable
fun RotorSurface(dark: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    if (Nd.on) { Box(Modifier.fillMaxSize()) { content() }; return }   // NEW DAWN: the shell draws the photo
    // ROTOR 01: Home keeps the blue identity but restrained and darker, no decorative lines
    Box(Modifier.fillMaxSize().background(if (dark) Brush.linearGradient(listOf(Color(0xFF0D1830), Color(0xFF060B16))) else Brush.linearGradient(listOf(Rot.Bg1, Rot.Bg2)))) {
        if (!dark) Canvas(Modifier.fillMaxSize()) {
            for (line in 0..7) {
                val o = line * size.height * .016f
                val p = Path().apply {
                    moveTo(size.width * .55f, size.height * .86f + o)
                    cubicTo(size.width * .74f, size.height * .74f + o, size.width * .78f, size.height * .38f + o, size.width, size.height * .30f + o)
                }
                drawPath(p, Rot.Soft.copy(alpha = .04f), style = Stroke(1.dp.toPx()))
            }
        }
        content()
    }
}

/** small capitals, letter-spaced: the screen title in the upper right of every rotary screen */
@Composable
fun RotorKicker(text: String, modifier: Modifier = Modifier) =
    androidx.compose.material3.Text(text.uppercase(), modifier, color = Rot.Text.copy(alpha = .85f), fontSize = 12.sp, letterSpacing = 2.5.sp,
        fontFamily = Inter, fontWeight = FontWeight.Medium, maxLines = 1)

/**
 * The universal rotor. It fills its parent: arc and rows on the left, [side] (the information of the centred item) on the right,
 * [title] in the upper right, [hint] in the lower right. [rowsWidth] is the selector's width as a fraction of the screen.
 * UP/DOWN rotate, OK activates (short), long OK → [onLong], RIGHT → [onRight] (enter the side panel), LEFT → [onLeft].
 */
@Composable
fun Rotor(
    items: List<RotorItem>,
    selectedId: String?,
    onSelect: (RotorItem) -> Unit,
    onActivate: (RotorItem) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    hint: String? = null,
    rowsWidth: Float = .60f,
    focusRequester: FocusRequester? = null,
    autoFocus: Boolean = true,
    onLong: ((RotorItem) -> Unit)? = null,
    onRight: (() -> Boolean)? = null,
    onLeft: (() -> Boolean)? = null,
    /** channel lists (owner reference LISTA_KANALA): round logos and a round selector around the centred logo */
    round: Boolean = false,
    /** ROTOR 01: Home reads from the sofa — about 25–30 % bigger text and icons */
    scale: Float = 1f,
    /** ROTOR 09: the right-hand mirror — arc from the top-right to the bottom-right corner, rows read towards it */
    mirror: Boolean = false,
    side: (@Composable BoxScope.(RotorItem) -> Unit)? = null,
) {
    if (items.isEmpty()) return
    // NEW DAWN (owner 29.12.2026): the same items, keys and side panel, drawn as a straight glass list (no arc)
    if (Nd.on) { NdRotorList(items, selectedId, onSelect, onActivate, modifier, title, hint, focusRequester, autoFocus, onLong, onRight, onLeft, side, rowsWidth, mirror, scale); return }
    // owner 30.11. (general rule): inside Settings the arc runs corner to corner of the whole TV, the focus sits at half the screen
    val win = LocalWindowArc.current
    if (mirror) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl) {
            Rotor(items, selectedId, onSelect, onActivate, modifier, title, hint, rowsWidth, focusRequester, autoFocus, onLong, onRight, onLeft, round, scale, mirror = false, side = side)
        }
        return
    }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    remember { RotorSound.preload(ctx); 0 }
    var cur by remember(selectedId) { mutableStateOf(selectedId ?: items[0].id) }
    if (items.none { it.id == cur }) cur = items[0].id
    val index = items.indexOfFirst { it.id == cur }.coerceAtLeast(0)
    val pos = remember { Animatable(index.toFloat()) }
    LaunchedEffect(index) { if (LookOpts.motion) pos.animateTo(index.toFloat(), tween(Rot.MS, easing = FastOutSlowInEasing)) else pos.snapTo(index.toFloat()) }
    val fr = focusRequester ?: remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf<String?>(null) }
    var longDone by remember { mutableStateOf(false) }
    LaunchedEffect(fr) { if (autoFocus) fr.tryFocus() }
    // owner 30.11.: nothing on the right may be cut — a panel taller than the screen is entered with RIGHT and read with ▲▼
    val sideScroll = remember { androidx.compose.foundation.ScrollState(0) }
    var inSide by remember { mutableStateOf(false) }
    val sideScope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(index) { inSide = false; sideScroll.scrollTo(0) }

    var wx by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }; var wy by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var winW by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }; var winH by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    BoxWithConstraints(modifier.fillMaxSize().then(if (win) Modifier.onGloballyPositioned { c ->
            val p = c.positionInWindow(); val r = c.findRootCoordinates().size
            if (p.x != wx) wx = p.x; if (p.y != wy) wy = p.y; if (r.width.toFloat() != winW) winW = r.width.toFloat(); if (r.height.toFloat() != winH) winH = r.height.toFloat()
        } else Modifier.clipToBounds())
        .focusRequester(fr)
        .onFocusChanged { focused = it.isFocused; if (!it.isFocused) pressed = null }
        .onPreviewKeyEvent { e ->
            if (!focused) return@onPreviewKeyEvent false
            val n = e.nativeKeyEvent; val down = n.action == AKey.ACTION_DOWN
            DiagII.key(down)
            if (inSide) {
                when (n.keyCode) {
                    AKey.KEYCODE_DPAD_UP, AKey.KEYCODE_DPAD_DOWN -> { if (down) sideScope.launch {
                        sideScroll.animateScrollBy((if (n.keyCode == AKey.KEYCODE_DPAD_UP) -1 else 1) * sideScroll.viewportSize * .4f) }; return@onPreviewKeyEvent true }
                    AKey.KEYCODE_DPAD_LEFT, AKey.KEYCODE_BACK, AKey.KEYCODE_ESCAPE -> { if (!down) inSide = false; return@onPreviewKeyEvent true }
                    AKey.KEYCODE_DPAD_RIGHT -> return@onPreviewKeyEvent true
                }
            }
            when (n.keyCode) {
                AKey.KEYCODE_DPAD_UP, AKey.KEYCODE_DPAD_DOWN -> {
                    val i = items.indexOfFirst { it.id == cur }.coerceAtLeast(0)
                    // At the upper boundary let Compose search for focus outside the rotor.
                    // Otherwise the status bar cannot be reached with the remote.
                    if (n.keyCode == AKey.KEYCODE_DPAD_UP && i == 0) return@onPreviewKeyEvent false
                    if (down) {
                        val t = (i + if (n.keyCode == AKey.KEYCODE_DPAD_UP) -1 else 1).coerceIn(items.indices)
                        if (t != i) { cur = items[t].id; onSelect(items[t]); RotorSound.step() }
                    }
                    true
                }
                AKey.KEYCODE_DPAD_CENTER, AKey.KEYCODE_ENTER, AKey.KEYCODE_NUMPAD_ENTER -> {
                    if (down && n.repeatCount == 0) { pressed = cur; longDone = false }
                    else if (down && !longDone && pressed == cur && (n.isLongPress || n.repeatCount >= 4) && onLong != null) {
                        longDone = true; items.firstOrNull { it.id == cur }?.let(onLong)
                    }
                    if (n.action == AKey.ACTION_UP) {
                        val t = items.firstOrNull { it.id == cur && it.id == pressed }?.takeUnless { n.isCanceled || longDone }
                        pressed = null; longDone = false
                        if (t != null) onActivate(t)
                    }
                    true
                }
                AKey.KEYCODE_DPAD_RIGHT -> if (down) (onRight?.invoke() == true || (sideScroll.canMore() && side != null).also { if (it) inSide = true })
                    else (onRight != null || (sideScroll.canMore() && side != null))
                AKey.KEYCODE_DPAD_LEFT -> if (down) onLeft?.invoke() == true else onLeft != null
                else -> false
            }
        }
        .semantics { contentDescription = items[index].label }
        .focusable()) {
        val W = maxWidth; val H = maxHeight
        val dens0 = androidx.compose.ui.platform.LocalDensity.current
        val wm = win && winH > 0f
        // window mode: the box's offset inside the window (dp) and the window's own size
        val oX = if (wm) with(dens0) { wx.toDp() } else 0.dp; val oY = if (wm) with(dens0) { wy.toDp() } else 0.dp
        val WW = if (wm) with(dens0) { winW.toDp() } else W; val WH = if (wm) with(dens0) { winH.toDp() } else H
        val cY = WH / 2 - oY                // the fixed focus line in this box's coordinates
        val apex = if (wm) WW * .075f - oX else W * .09f  // the arc's rightmost point (the selector sits on it) — owner 30.11.: a flatter belly, rows further left
        val step = H * .118f * (1f + (scale - 1f) * .6f)                // distance between two rows (three rows above and below the selector)
        val rowH = H * .085f * scale
        val selX = apex - H * .05f
        val dotR = H * .009f
        val selW = W * rowsWidth
        val font = (H.value * .041f * scale).coerceIn(14f, 40f)
        val glyph = (rowH * .62f)

        // the thin arc, corner to corner — the path is built once per size and drawn from its own cached layer
        Canvas(Modifier.fillMaxSize().graphicsLayer { }) {
            val a = apex.toPx()
            val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
            val p = if (wm) { val x0 = -oX.toPx(); val y0 = -oY.toPx(); val hh = WH.toPx(); val aa = (WW * .075f).toPx()
                    Path().apply { moveTo(x0, y0); quadraticTo(x0 + 2 * aa, y0 + hh / 2, x0, y0 + hh) } }
                else if (rtl) Path().apply { moveTo(size.width, 0f); quadraticTo(size.width - 2 * a, size.height / 2, size.width, size.height) }
                else Path().apply { moveTo(0f, 0f); quadraticTo(2 * a, size.height / 2, 0f, size.height) }
            drawPath(p, Rot.Arc, style = Stroke(1.2.dp.toPx()))
        }
        // the fixed selector
        if (round) {
            val r = rowH * .62f
            val gx = apex + H * .012f + glyph / 2
            Box(Modifier.offset(gx - r, cY - r).size(r * 2)
                .border(1.5.dp, if (focused) Rot.SelLine else Rot.SelLine.copy(alpha = .45f), CircleShape))
        } else Box(Modifier.offset(selX, cY - rowH / 2).size(selW, rowH)
            .border(2.dp, if (focused) Color.White else Color.White.copy(alpha = .45f), Rnd(3.dp)))

        // ROTOR 17 (performance): the animated position is read ONLY in the layout / draw phase of each visible row.
        // Composition changes only when the set of visible rows or the chosen index changes — never on every frame —
        // so the side panel, the texts and the logos are not rebuilt while the rows glide.
        val range by remember(items.size) { androidx.compose.runtime.derivedStateOf {
            floor(pos.value - Rot.VISIBLE).toInt().coerceAtLeast(0)..ceil(pos.value + Rot.VISIBLE).toInt().coerceAtMost(items.lastIndex) } }
        val dens = androidx.compose.ui.platform.LocalDensity.current
        val apexPx = with(dens) { apex.toPx() }; val stepPx = with(dens) { step.toPx() }; val hPx = with(dens) { H.toPx() }
        val rowHPx = with(dens) { rowH.toPx() }; val dotRPx = with(dens) { dotR.toPx() }; val gapPx = with(dens) { (H * .03f).toPx() }
        val leftMin = with(dens) { (W * .01f).toPx() }; val roundGap = with(dens) { (H * .012f).toPx() }
        val cYPx = with(dens) { cY.toPx() }; val oXPx = with(dens) { oX.toPx() }; val oYPx = with(dens) { oY.toPx() }
        val winHPx = with(dens) { WH.toPx() }; val aWinPx = with(dens) { (WW * .075f).toPx() }
        fun yOf(i: Int): Float = cYPx + stepPx * (i - pos.value)
        fun axOf(y: Float): Float = if (wm) { val sv = (y + oYPx - winHPx / 2) / (winHPx / 2); aWinPx * (1f - sv * sv) - oXPx }
            else { val sv = (y - hPx / 2) / (hPx / 2); apexPx * (1f - sv * sv) }
        val rowW = selW - (if (round) H * .012f else dotR + H * .03f) - (apex - selX) - H * .03f
        for (i in range) {
            val it = items[i]
            val on = i == index
            if (wm && cYPx + stepPx * (i - index) < rowHPx * .5f) continue
            key(it.id) {
                if (!round) {
                    val dr = dotR * (if (on) 1.35f else 1f)
                    Box(Modifier.offset {
                            val y = yOf(i); val r = dotRPx * (if (on) 1.35f else 1f)
                            androidx.compose.ui.unit.IntOffset((axOf(y) - r).toInt(), (y - r).toInt()) }
                        .size(dr * 2).graphicsLayer { alpha = Rot.alpha(abs(i - pos.value)) }
                        .background(if (on) Color.White else Rot.Dot, CircleShape))
                }
                Row(Modifier.then(if (it.shake) Modifier.shiver() else Modifier).offset {
                        val y = yOf(i); val ax = axOf(y)
                        val x = if (round) ax + roundGap else ax + dotRPx + gapPx
                        androidx.compose.ui.unit.IntOffset(x.coerceAtLeast(leftMin).toInt(), (y - rowHPx / 2).toInt()) }
                    .width(rowW).height(rowH)
                    .graphicsLayer { alpha = Rot.alpha(abs(i - pos.value)) },
                    verticalAlignment = Alignment.CenterVertically) {
                    if (round) Box(Modifier.size(glyph).graphicsLayer { val sc = if (on) 1.12f else 1f; scaleX = sc; scaleY = sc }
                        .clip(CircleShape).background(Rot.Sel), contentAlignment = Alignment.Center) { it.lead?.invoke(glyph * .8f) ?: it.icon?.let { ic -> Ico(ic, glyph * .6f, Rot.Text) } }
                    else if (it.lead != null || it.flag != null || it.icon != null) { RotorGlyph(it, glyph); Spacer(Modifier.width(H * .022f)) }
                    if (round) Spacer(Modifier.width(H * .04f))
                    RotorLabel(it.label, font, on, Modifier.weight(1f))
                    if (it.badge) Box(Modifier.padding(end = 8.dp).size(7.dp).background(Rot.Text, CircleShape))
                    if (it.value != null || it.check != null || it.chevron) Spacer(Modifier.width(H * .02f))
                    RotorTrail(it, glyph, font)
                }
            }
        }
        title?.let { RotorKicker(it, Modifier.align(Alignment.TopEnd).padding(top = H * .07f, end = W * .045f)) }
        if (side != null) Box(Modifier.offset(selX + selW + W * .04f, 0.dp).width(W - (selX + selW + W * .04f) - W * .045f)
            .padding(top = if (wm) H * .02f else H * .14f, bottom = if (wm) H * .04f else H * .14f).fillMaxSize()
            .then(if (inSide) Modifier.border(1.dp, Color.White.copy(alpha = .35f), Rnd(6.dp)).padding(start = 10.dp) else Modifier)) {
            androidx.compose.runtime.CompositionLocalProvider(LocalSideScroll provides sideScroll) { side(items[index]) }
            // there is more below: a small sign, RIGHT goes in (read in its own scope, so scrolling the panel does not rebuild the rotor)
            SideMore(sideScroll, inSide)
        }
        hint?.let { T(it, 12.sp, Rot.Soft, modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = H * .06f, end = W * .045f), maxLines = 1) }
    }
}

/**
 * NEW DAWN list: left ~46 % a vertical list of glass rows (the chosen one has the glass fill and thin white border),
 * right the same side panel as the rotor. One focus for the whole list, exactly the rotor's keys: ▲▼ move, ▲ on the
 * first row leaves upwards (to the header / bell), OK activates, a long OK opens the row's menu, ▶ goes into a long panel.
 */
@Composable
private fun NdRotorList(
    items: List<RotorItem>, selectedId: String?, onSelect: (RotorItem) -> Unit, onActivate: (RotorItem) -> Unit,
    modifier: Modifier, title: String?, hint: String?, focusRequester: FocusRequester?, autoFocus: Boolean,
    onLong: ((RotorItem) -> Unit)?, onRight: (() -> Boolean)?, onLeft: (() -> Boolean)?,
    side: (@Composable BoxScope.(RotorItem) -> Unit)?,
    rowsWidth: Float = .46f, mirror: Boolean = false, scale: Float = 1f,
) {
    // rows whose id starts with "h:" are section labels (BRZINA, TAJMER…): drawn small, never focused
    fun head(i: Int) = items.getOrNull(i)?.id?.startsWith("h:") == true
    val firstReal = items.indexOfFirst { !it.id.startsWith("h:") }.coerceAtLeast(0)
    var cur by remember(selectedId) { mutableStateOf(selectedId ?: items[firstReal].id) }
    if (items.none { it.id == cur } || cur.startsWith("h:")) cur = items[firstReal].id
    val index = items.indexOfFirst { it.id == cur }.coerceAtLeast(0)
    val fr = focusRequester ?: remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf<String?>(null) }
    var longDone by remember { mutableStateOf(false) }
    LaunchedEffect(fr) { if (autoFocus) fr.tryFocus() }
    val sideScroll = remember { androidx.compose.foundation.ScrollState(0) }
    var inSide by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // owner 30.12.2026 (photo: the first row cut at the top): NEW DAWN lists always open from the very top; they scroll
    // only when the focused row would really leave the screen
    val list = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = if (Nd.on) 0 else (index - 3).coerceAtLeast(0))
    val leaveDown = LocalNdLeaveDown.current
    val arrowStyle = LocalNdArrowFocus.current
    LaunchedEffect(index) {
        inSide = false; sideScroll.scrollTo(0)
        val vis = list.layoutInfo.visibleItemsInfo
        val first = vis.firstOrNull()?.index ?: 0; val last = vis.lastOrNull()?.index ?: 0
        // owner 29.12.: continuous smooth scroll — ND keeps the focused row one row away from the edge, moving one row at a time
        if (Nd.on && vis.isNotEmpty()) {
            val rowPx = vis.first().size.toFloat()
            when {
                index < first -> list.animateScrollToItem(index)
                index > last -> list.animateScrollToItem((index - (vis.size - 2)).coerceAtLeast(0))
                index == 0 -> list.animateScrollToItem(0)   // the very first row always whole, never cut at the top
                first == 0 && list.firstVisibleItemScrollOffset == 0 && !list.canScrollForward -> {}   // everything fits: never move
                index <= first && first > 0 -> list.animateScrollBy(-rowPx, androidx.compose.animation.core.tween(180))
                index >= last - 1 && last < items.lastIndex -> list.animateScrollBy(rowPx, androidx.compose.animation.core.tween(180))
                else -> {
                    // owner 29.12.: the focused row (also the very last one) is always shown whole, never cut by the edge
                    val it = vis.firstOrNull { v -> v.index == index }
                    val over = if (it == null) 0 else it.offset + it.size - list.layoutInfo.viewportEndOffset
                    if (over > 0) list.animateScrollBy(over.toFloat() + 4f, androidx.compose.animation.core.tween(180))
                }
            }
        } else if (index <= first || index >= last) list.animateScrollToItem((index - 3).coerceAtLeast(0))
    }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize()
        .focusRequester(fr)
        .onFocusChanged { focused = it.isFocused; if (!it.isFocused) pressed = null }
        .onPreviewKeyEvent { e ->
            if (!focused) return@onPreviewKeyEvent false
            val n = e.nativeKeyEvent; val down = n.action == AKey.ACTION_DOWN
            DiagII.key(down)
            if (inSide) {
                when (n.keyCode) {
                    AKey.KEYCODE_DPAD_UP, AKey.KEYCODE_DPAD_DOWN -> { if (down) scope.launch {
                        sideScroll.animateScrollBy((if (n.keyCode == AKey.KEYCODE_DPAD_UP) -1 else 1) * sideScroll.viewportSize * .4f) }; return@onPreviewKeyEvent true }
                    AKey.KEYCODE_DPAD_LEFT, AKey.KEYCODE_BACK, AKey.KEYCODE_ESCAPE -> { if (!down) inSide = false; return@onPreviewKeyEvent true }
                    AKey.KEYCODE_DPAD_RIGHT -> return@onPreviewKeyEvent true
                }
            }
            when (n.keyCode) {
                AKey.KEYCODE_DPAD_UP, AKey.KEYCODE_DPAD_DOWN -> {
                    val i = items.indexOfFirst { it.id == cur }.coerceAtLeast(0)
                    val step = if (n.keyCode == AKey.KEYCODE_DPAD_UP) -1 else 1
                    var t = i + step
                    while (t in items.indices && head(t)) t += step
                    if (n.keyCode == AKey.KEYCODE_DPAD_UP && t < 0) return@onPreviewKeyEvent false
                    // owner 29.12.: DOWN on the last row leaves the list (in the player: down to the button bar)
                    if (n.keyCode == AKey.KEYCODE_DPAD_DOWN && t > items.lastIndex && leaveDown) return@onPreviewKeyEvent false
                    if (down && t in items.indices && t != i) { cur = items[t].id; onSelect(items[t]) }
                    true
                }
                AKey.KEYCODE_DPAD_CENTER, AKey.KEYCODE_ENTER, AKey.KEYCODE_NUMPAD_ENTER -> {
                    if (down && n.repeatCount == 0) { pressed = cur; longDone = false }
                    else if (down && !longDone && pressed == cur && (n.isLongPress || n.repeatCount >= 4) && onLong != null) {
                        longDone = true; items.firstOrNull { it.id == cur }?.let(onLong)
                    }
                    if (n.action == AKey.ACTION_UP) {
                        val t = items.firstOrNull { it.id == cur && it.id == pressed }?.takeUnless { n.isCanceled || longDone }
                        pressed = null; longDone = false
                        if (t != null) onActivate(t)
                    }
                    true
                }
                AKey.KEYCODE_DPAD_RIGHT -> if (down) (onRight?.invoke() == true || (sideScroll.canMore() && side != null).also { if (it) inSide = true })
                    else (onRight != null || (sideScroll.canMore() && side != null))
                AKey.KEYCODE_DPAD_LEFT -> if (down) onLeft?.invoke() == true else onLeft != null
                else -> false
            }
        }
        .semantics { contentDescription = items[index].label }
        .focusable()) {
        val W = maxWidth; val H = maxHeight
        // owner 29.12.: lists never smaller than normal in NEW DAWN, and a bit larger letters
        val ls = LocalNdListScale.current
        val rowH = ((H.value * .094f).coerceIn(44f, 70f) * scale.coerceIn(1f, 1.3f) * ls).dp  // owner 29.12.: +10 %
        val font = (rowH.value * .39f).coerceIn(15f * ls, 25f)
        val glyph = rowH * .6f   // owner 29.12.: bigger icons
        // NEW DAWN: the list keeps the caller's width (narrow panels in the player stay narrow); with a side panel at most half
        val listW = W * (if (side != null) rowsWidth.coerceIn(.3f, .5f) else rowsWidth.coerceIn(.3f, 1f))
        val listX = if (mirror) W - listW else 0.dp
        val gap = W * (if (LocalNdSidePlain.current) .045f else .05f)   // owner: a clear gap between the list and the right column
        val sideX = if (mirror) 0.dp else listW + gap
        // owner 29.12.: a list shorter than the screen stands in the middle between the top and the bottom edge
        val total = rowH * items.size
        val topPad = if (total < H * .96f && !LocalNdTop.current) (H - total) / 2 else H * .02f
        androidx.compose.foundation.lazy.LazyColumn(Modifier.offset(listX, 0.dp).width(listW).fillMaxSize().padding(top = topPad), state = list,
            userScrollEnabled = false) {
            items(items.size, key = { items[it].id }) { i ->
                val it = items[i]; val on = i == index
                if (head(i)) {
                    // owner 30.12.: the section name (Brzina, Tajmer…) is a real heading, bigger and white
                    // owner 30.12.2026 (approved film page): in a CAPITALS list a heading is small and grey (e.g. NAPREDNO)
                    if (LocalNdCaps.current) NdCutText(tr(it.label).uppercase(), font * .62f, Nd.Dim, FontWeight.SemiBold, Modifier.height(rowH).padding(start = 10.dp, top = rowH * .45f), spacing = .1f)
                    else T(it.label.lowercase().replaceFirstChar { c -> c.uppercase() }, (font * 1.05f).sp, Color.White, FontWeight.Bold,
                        modifier = Modifier.height(rowH).padding(start = 8.dp, top = rowH * .28f))
                    return@items
                }
                Row(Modifier.fillMaxWidth().height(rowH).padding(vertical = 4.dp)
                    .then(if (it.shake) Modifier.shiver() else Modifier)
                    .then(if (arrowStyle) Modifier else Modifier.ndGlass(on && focused, 10.dp))
                    .then(if (on && !focused && !arrowStyle) Modifier.clip(Rnd(10.dp)).border(1.dp, Color.White.copy(alpha = .3f), Rnd(10.dp)) else Modifier)
                    .padding(start = 6.dp, end = 12.dp),   // owner 29.12.: the focus bar starts right at the logo
                    verticalAlignment = Alignment.CenterVertically) {
                    if (it.lead != null) { Box(Modifier.width(rowH * it.leadW).height(rowH * .8f), contentAlignment = Alignment.Center) { it.lead.invoke(rowH * .7f) }; Spacer(Modifier.width(10.dp)) }
                    else if (it.flag != null || it.icon != null || it.radio) { RotorGlyph(it, glyph); Spacer(Modifier.width(12.dp)) }
                    // owner 29.12. (approved style C for the EPG): the chosen row white and bold with a ›, the others softly grey
                    val caps = LocalNdCaps.current
                    val lbl = if (caps) tr(it.label).uppercase() else it.label
                    val sp = if (caps) .06f else 0f
                    if (arrowStyle) NdCutText(lbl, font, if (on) Color.White else Color.White.copy(alpha = .55f), if (on) FontWeight.Bold else FontWeight.Normal, Modifier.weight(1f), spacing = sp)
                    else NdCutText(lbl, font, if (it.dim) Color.White.copy(alpha = .45f) else Color.White, modifier = Modifier.weight(1f), spacing = sp)
                    if (arrowStyle && on) T("›", (font * 1.5f).sp, Color.White, FontWeight.Bold)  // i18n-ignore
                    if (it.badge) Box(Modifier.padding(end = 8.dp).size(8.dp).background(Nd.Red, CircleShape))
                    if (it.value != null || it.check != null || it.chevron) Spacer(Modifier.width(10.dp))
                    RotorTrail(it, glyph, font * .9f)
                }
            }
        }
        // owner 29.12.: in NEW DAWN the right text always sits on a dark glass card, never straight on the photo
        val card = LocalNdSideCard.current
        val inPlayer = LocalNdSideCard.current
        if (side != null) Box(Modifier.offset(sideX, 0.dp).width(W - listW - gap).fillMaxSize()
            // owner 30.12.: the top of the right side stands in one line with the first row of the list
            .padding(top = if (inPlayer) H * .14f else if (card) H * .05f else maxOf(topPad, H * .02f) + 4.dp, bottom = if (inPlayer) H * .14f else if (card) H * .05f else H * .02f)
            .then(if (card) Modifier.clip(Rnd(16.dp)).background(Color(0x99000000)).padding(22.dp) else Modifier)
            .then(if (inSide) Modifier.border(1.dp, Color.White.copy(alpha = .35f), Rnd(6.dp)).padding(start = 10.dp) else Modifier)) {
            Box(Modifier.fillMaxSize().padding(bottom = 24.dp)) {
                androidx.compose.runtime.CompositionLocalProvider(LocalSideScroll provides sideScroll) { side(items[index]) }
            }
            SideMore(sideScroll, inSide)
        }
        // owner 30.12.: no faint screen title in the corner any more (the list and the header already say where you are)
        hint?.let { T(it, 13.sp, Nd.Dim, modifier = Modifier.align(Alignment.BottomStart), maxLines = 1) }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.SideMore(sc: androidx.compose.foundation.ScrollState, inSide: Boolean) {
    if (!inSide && sc.canMore() && sc.value < sc.maxValue)
        T("▶ " + tr("više") + "  ▼", 13.sp, Rot.Soft, modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp))  // i18n-ignore
}

@Composable
private fun RotorGlyph(it: RotorItem, size: Dp) {
    when {
        it.lead != null -> Box(Modifier.size(size * 1.25f, size), contentAlignment = Alignment.Center) { it.lead.invoke(size) }
        it.flag != null -> T(it.flag, (size.value * .78f).sp, Color.White, maxLines = 1)
        it.icon != null && Nd.on && LocalNdIconBadge.current && !it.keepColor -> NdIconBadge(it.icon, size * .9f)
        it.icon != null -> Ico(it.icon, size * .82f, Rot.Text)
        it.radio -> Box(Modifier.size(size * .62f).border(1.3.dp, Rot.Text, CircleShape))
    }
}

@Composable
private fun RotorTrail(it: RotorItem, size: Dp, font: Float) {
    when {
        // owner 29.12.: NEW DAWN — only the chosen row shows a round check, the others stay clean (no empty boxes)
        it.check != null && Nd.on -> if (it.check) Ico(R.drawable.lc_circle_check, size * .7f, Color.White)
        it.check != null -> Box(Modifier.size(size * .62f).border(1.3.dp, Rot.Box, Rnd(4.dp)), contentAlignment = Alignment.Center) {
            if (it.check) Ico(R.drawable.lc_check, size * .5f, Rot.Text)
        }
        it.value != null -> T(it.value, (font * .9f).sp, it.valueColor ?: Rot.Soft, maxLines = 1)
        it.chevron -> T("›", (font * 1.1f).sp, Rot.Soft)  // i18n-ignore
    }
}

/** the big information of the centred item in the right panel: icon, title, line, OK hint (rule layout of every section) */
@Composable
fun RotorInfo(icon: Int?, title: String, line: String? = null, ok: String? = null, center: Boolean = true, extra: @Composable (() -> Unit)? = null) {
    // owner 30.11. (sport settings reference): the explanation is left-aligned, wraps naturally and has room
    val sc = LocalSideScroll.current ?: androidx.compose.foundation.rememberScrollState()
    // speed 3.0.2.1: no BoxWithConstraints (no sub-composition on every focus change) — the column centres itself in the panel
    if (Nd.on) {
        // owner 30.12.: the explanation stands on the right side of the screen, bigger, with room, never a lost small column
        // owner 30.12. (TV groups, then "the whole system must be like this"): the explanation in the middle of the height
        // owner 30.12.2026 (more_v2): in menus over the player / film the explanation starts at the height of the first row,
        // not alone in the middle
        val cen = center && LocalNdListScale.current >= 1f
        Box(Modifier.fillMaxSize(), contentAlignment = if (cen) Alignment.CenterEnd else Alignment.TopEnd) {
            androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth(.84f).verticalScroll(sc).padding(end = 14.dp, top = 0.dp, bottom = if (cen) 0.dp else 48.dp)) {
                icon?.let { Box(Modifier.size(56.dp).clip(Rnd(14.dp)).background(if (LocalNdIconBadge.current) ndSoftColor(it) else Color(0x26FFFFFF)), contentAlignment = Alignment.Center) { Ico(it, 30.dp, Color.White) }; Spacer(Modifier.height(14.dp)) }
                // owner 30.12.: the name always in one line, in the same size as the explanation's heading everywhere
                // owner 30.12. (approved pictures): the name a little bigger than the list, the explanation smaller than the list
                val ls = LocalNdListScale.current
                if (LocalNdCaps.current) NdCutText(tr(title).uppercase(), 21f * ls, Color.White, FontWeight.Bold, spacing = .04f)
                else NdCutText(title, 21f * ls, Color.White, FontWeight.Bold)
                line?.let { Spacer(Modifier.height(8.dp)); T(it, (14f * ls.coerceAtLeast(.9f)).sp, Color(0xFFDDE1E6), maxLines = 9) }
                extra?.let { Spacer(Modifier.height(20.dp)); it() }
                ok?.let { Spacer(Modifier.height(22.dp))
                    Box(Modifier.clip(Rnd(8.dp)).background(Color(0x33FFFFFF)).padding(horizontal = 10.dp, vertical = 4.dp)) { T(it, 13.sp, Color.White, FontWeight.SemiBold) } }
            }
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
    androidx.compose.foundation.layout.Column(Modifier.align(Alignment.CenterStart).fillMaxWidth().verticalScroll(sc).padding(start = 12.dp, end = 24.dp, top = 8.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.Start) {
        icon?.let { Ico(it, 40.dp, Rot.Text); Spacer(Modifier.height(14.dp)) }
        T(title, 26.sp, Rot.Text, FontWeight.SemiBold, maxLines = 2)
        line?.let { Spacer(Modifier.height(8.dp)); T(it, 16.sp, Rot.Soft, maxLines = 8) }
        extra?.let { Spacer(Modifier.height(16.dp)); it() }
        ok?.let { Spacer(Modifier.height(18.dp)); T(it, 13.sp, Rot.Soft) }
    }
    }
}

/** the scroll of a rotor's right panel (RIGHT enters it, ▲▼ read, LEFT / Back return) */
val LocalSideScroll = androidx.compose.runtime.compositionLocalOf<androidx.compose.foundation.ScrollState?> { null }

/** separator line brightest in the middle (between rotor and the right panel) */
@Composable
fun RotorSeparator(modifier: Modifier) = Canvas(modifier) {
    drawLine(Brush.verticalGradient(0f to Color.Transparent, .5f to Rot.Soft.copy(alpha = .5f), 1f to Color.Transparent),
        Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx())
}

/** centred scrolling: the focused element always comes to the vertical middle — the fixed selector line of the rotor */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
object CenterBring : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset + size / 2f - containerSize / 2f
}

/**
 * The rotary frame for pages whose entries are real controls (switches, sliders, fields, rows with values):
 * the same arc on the left, the focused control always scrolled to the middle, the others fading toward both ends,
 * the page title in small capitals top-right. [content] gets the padding that lets the first and last control reach the middle.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun RotaryFrame(modifier: Modifier = Modifier, title: String? = null, widthFraction: Float = .64f,
                /** owner 30.11. (general rule): rows show only their names, the focused row's explanation and values stand on the right */
                info: Boolean = false,
                content: @Composable (androidx.compose.foundation.layout.PaddingValues) -> Unit) {
    if (Nd.on) {
        // NEW DAWN: a straight list on the left (no arc), the focused row's explanation on the right
        BoxWithConstraints(modifier.fillMaxSize()) {
            val W = maxWidth; val H = maxHeight
            val wf = if (info) .46f else widthFraction
            // owner 30.12.: no faint corner title in NEW DAWN (the header already names the page)
            Box(Modifier.width(W * wf).fillMaxSize()) {
                content(androidx.compose.foundation.layout.PaddingValues(top = H * .02f, bottom = H * .25f))
            }
            if (info) Box(Modifier.absoluteOffset(W * (wf + .05f), 0.dp).width(W * (1f - wf - .05f)).fillMaxSize()
                // owner 29.12.: no box — the photo behind is veiled enough that the text reads on it
                .padding(top = H * .06f, bottom = H * .06f)) { SetInfoPanel() }
        }
        return
    }
    val frame = remember { ArcFrame() }
    val win = LocalWindowArc.current
    BoxWithConstraints(modifier.fillMaxSize().onGloballyPositioned { c ->
        val p = c.positionInWindow()
        if (win) { val r = c.findRootCoordinates().size; frame.x0 = 0f; frame.y0 = 0f; frame.full = r.height.toFloat(); frame.winW = r.width.toFloat(); frame.bX = p.x; frame.bY = p.y }
        else { frame.x0 = p.x; frame.y0 = p.y; frame.full = c.size.height.toFloat(); frame.bX = p.x; frame.bY = p.y }
    }) {
        val W = maxWidth; val H = maxHeight
        val dens = androidx.compose.ui.platform.LocalDensity.current
        val wm = win && frame.full > 0f && frame.winW > 0f
        val apex = W * .09f
        Canvas(Modifier.fillMaxSize()) {
            if (wm) {
                val a = frame.winW * .075f; val x0 = -frame.bX; val y0 = -frame.bY; val hh = frame.full
                drawPath(Path().apply { moveTo(x0, y0); quadraticTo(x0 + 2 * a, y0 + hh / 2, x0, y0 + hh) }, Rot.Arc, style = Stroke(1.2.dp.toPx()))
            } else {
                val a = apex.toPx()
                val p = Path().apply { moveTo(0f, 0f); quadraticTo(2 * a, size.height / 2, 0f, size.height) }
                drawPath(p, Rot.Arc, style = Stroke(1.2.dp.toPx()))
            }
        }
        title?.let { RotorKicker(it, Modifier.align(Alignment.TopEnd).padding(top = H * .04f, end = W * .045f)) }
        frame.apex = if (wm) frame.winW * .075f else with(dens) { apex.toPx() }
        val rowsX = if (wm) with(dens) { (frame.winW * .075f - frame.bX).toDp() } - H * .03f else apex - H * .03f
        val wf = if (info) .40f else widthFraction
        val spec = remember(frame) { WinCenterBring(frame) }
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides (if (wm) spec else CenterBring), LocalArcFrame provides frame) {
            Box(Modifier.absoluteOffset(rowsX, 0.dp).width(W * wf).fillMaxSize()
                .onGloballyPositioned { c -> frame.top = c.positionInWindow().y; frame.height = c.size.height.toFloat() }) {
                content(if (wm) androidx.compose.foundation.layout.PaddingValues(top = H * .5f, bottom = H * .5f)
                    else androidx.compose.foundation.layout.PaddingValues(top = H * .40f, bottom = H * .44f))
            }
        }
        if (info) Box(Modifier.absoluteOffset(rowsX + W * (wf + .06f), 0.dp).width(W * (1f - wf - .06f) - (rowsX + W * .045f).coerceAtLeast(0.dp))
            .fillMaxSize().padding(top = H * .12f, bottom = H * .08f)) { SetInfoPanel() }
    }
}

/** the focused settings row's information (owner 30.11.): icon, name, one or two sentences and what is chosen, 3–5 lines, the rest fading */
object SetInfo {
    var icon by mutableStateOf<Int?>(null)
    var title by mutableStateOf("")
    var line by mutableStateOf<String?>(null)
    var values by mutableStateOf<List<String>>(emptyList())
    fun clear() { title = ""; icon = null; line = null; values = emptyList() }
    fun show(icon: Int?, title: String, line: String?, values: List<String>) {
        if (this.title != title) this.title = title
        if (this.icon != icon) this.icon = icon
        if (this.line != line) this.line = line
        if (this.values != values) this.values = values
    }
}

@Composable
fun SetInfoPanel() {
    if (SetInfo.title.isEmpty()) return
    RotorInfo(SetInfo.icon, SetInfo.title, SetInfo.line, extra = if (SetInfo.values.isEmpty()) null else ({ ChosenList(SetInfo.values) }))
}

/** "Izabrano": the first values one under another, the 4th and 5th fading out, a "+N" for the rest */
@Composable
fun ChosenList(values: List<String>) {
    if (Nd.on) {
        // owner 30.12.: no "CHOSEN" label — the current values as soft chips
        androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            values.take(6).forEach { v -> Box(Modifier.clip(Rnd(8.dp)).background(Color(0x26FFFFFF)).padding(horizontal = 10.dp, vertical = 4.dp)) { T(v, 13.sp, Color.White, FontWeight.SemiBold, maxLines = 1) } }
        }
        return
    }
    androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        T(tr("Izabrano").uppercase(), 12.sp, Rot.Soft, FontWeight.SemiBold, maxLines = 1)
        values.take(5).forEachIndexed { i, v ->
            T(v, 17.sp, Rot.Text.copy(alpha = when (i) { 0, 1, 2 -> 1f; 3 -> .55f; else -> .25f }), FontWeight.Medium, maxLines = 1)
        }
        if (values.size > 5) T("+" + (values.size - 5), 14.sp, Rot.Soft, maxLines = 1)  // i18n-ignore
    }
}

/** window mode: the focused element is brought to the middle of the TV screen, not to the middle of its own list */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
class WinCenterBring(private val f: ArcFrame) : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val target = (f.full / 2f - f.top).takeIf { f.full > 0f && it in 0f..containerSize } ?: (containerSize / 2f)
        return offset + size / 2f - target
    }
}

/** fade toward both ends (100 % in the middle), for lists that scroll their focused row to the middle */
fun Modifier.rotaryFade(): Modifier = this.graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = .10f), .22f to Color.Black.copy(alpha = .35f), .38f to Color.Black.copy(alpha = .7f),
            .5f to Color.Black, .62f to Color.Black.copy(alpha = .7f), .78f to Color.Black.copy(alpha = .35f), 1f to Color.Black.copy(alpha = .10f)),
            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
    }

/** lists inside [content] keep their focused row in the middle (the rotor's fixed selector line) */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun CenterFocus(content: @Composable () -> Unit) =
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides CenterBring, content = content)

/**
 * The horizontal variant of the same rotor (player bars): the items slide along a shallow arc at the bottom,
 * one fixed round selector in the middle with the name of the centred action under it. ◀ ▶ rotate, OK activates.
 */
@Composable
fun RotorBar(
    items: List<RotorItem>,
    selectedId: String?,
    onSelect: (RotorItem) -> Unit,
    onActivate: (RotorItem) -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onLong: ((RotorItem) -> Unit)? = null,
) {
    if (items.isEmpty()) return
    var cur by remember(selectedId) { mutableStateOf(selectedId ?: items[0].id) }
    if (items.none { it.id == cur }) cur = items[0].id
    val index = items.indexOfFirst { it.id == cur }.coerceAtLeast(0)
    val pos = remember { Animatable(index.toFloat()) }
    LaunchedEffect(index) { if (LookOpts.motion) pos.animateTo(index.toFloat(), tween(Rot.MS, easing = FastOutSlowInEasing)) else pos.snapTo(index.toFloat()) }
    val fr = focusRequester ?: remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf<String?>(null) }
    var longDone by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier.fillMaxWidth().height(if (Nd.on) 74.dp else 150.dp)
        .focusRequester(fr)
        .onFocusChanged { focused = it.isFocused }
        .onPreviewKeyEvent { e ->
            if (!focused) return@onPreviewKeyEvent false
            val n = e.nativeKeyEvent; val down = n.action == AKey.ACTION_DOWN
            when (n.keyCode) {
                AKey.KEYCODE_DPAD_LEFT, AKey.KEYCODE_DPAD_RIGHT -> {
                    if (down) {
                        val i = items.indexOfFirst { it.id == cur }.coerceAtLeast(0)
                        val t = (i + if (n.keyCode == AKey.KEYCODE_DPAD_LEFT) -1 else 1).coerceIn(items.indices)
                        if (t != i) { cur = items[t].id; onSelect(items[t]); RotorSound.step() }
                    }
                    true
                }
                AKey.KEYCODE_DPAD_CENTER, AKey.KEYCODE_ENTER, AKey.KEYCODE_NUMPAD_ENTER -> {
                    if (down && n.repeatCount == 0) { pressed = cur; longDone = false }
                    else if (down && !longDone && pressed == cur && (n.isLongPress || n.repeatCount >= 4) && onLong != null) {
                        longDone = true; items.firstOrNull { it.id == cur }?.let(onLong)
                    }
                    if (n.action == AKey.ACTION_UP) {
                        val t = items.firstOrNull { it.id == cur && it.id == pressed }?.takeUnless { n.isCanceled || longDone }
                        pressed = null; longDone = false
                        if (t != null) onActivate(t)
                    }
                    true
                }
                else -> false
            }
        }
        .focusable()) {
        if (Nd.on) {
            // NEW DAWN: one straight row of buttons (icon + name), the chosen one in glass; no arc
            // approved picture (NEW_DAWN_Kanal_1_traka): icon above the name, the buttons spread evenly over the width
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                items.forEachIndexed { i, it ->
                    val on = i == index
                    Column(Modifier.height(62.dp).widthIn(min = 96.dp).ndGlass(on && focused, 12.dp)
                        .then(if (on && !focused) Modifier.border(1.dp, Color.White.copy(alpha = .3f), Rnd(12.dp)) else Modifier)
                        .padding(horizontal = 14.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                        Box {
                            it.icon?.let { ic -> if (it.keepColor) androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(ic), null, Modifier.size(24.dp)) else Ico(ic, 24.dp, Color.White) }
                            if (it.badge && it.flag == null) Box(Modifier.align(Alignment.TopEnd).offset(4.dp, (-2).dp).size(6.dp).background(Nd.Red, CircleShape))
                            // owner 30.12.2026 (approved mockup player_bar): the language of subtitles / sound as a small flag badge
                            it.flag?.let { f -> Box(Modifier.align(Alignment.TopEnd).offset(18.dp, (-4).dp)) { NdLangBadge(f) } }
                        }
                        T(it.label, 15.sp, Color.White, maxLines = 1)
                    }
                }
            }
            return@BoxWithConstraints
        }
        val W = maxWidth
        val cx = W / 2; val cy = 56.dp
        val step = 112.dp; val depth = 26.dp
        val sel = 66.dp
        Canvas(Modifier.fillMaxSize()) {
            val x = cx.toPx(); val y = cy.toPx(); val span = (step * Rot.VISIBLE).toPx(); val d = depth.toPx()
            val p = Path().apply { moveTo(x - span, y + d); quadraticTo(x, y - d, x + span, y + d) }
            drawPath(p, Rot.Arc, style = Stroke(1.2.dp.toPx()))
        }
        Box(Modifier.absoluteOffset(cx - sel / 2, cy - sel / 2).size(sel)
            .background(Rot.Sel, CircleShape).border(1.dp, if (focused) Rot.SelLine else Rot.SelLine.copy(alpha = .45f), CircleShape))
        val a = pos.value
        val first = floor(a - Rot.VISIBLE).toInt().coerceAtLeast(0)
        val last = ceil(a + Rot.VISIBLE).toInt().coerceAtMost(items.lastIndex)
        for (i in first..last) {
            val it = items[i]
            val d = i - a
            val steps = abs(d)
            if (steps >= Rot.VISIBLE) continue
            val u = d / Rot.VISIBLE
            val x = cx + step * d
            val y = cy + depth * (u * u * 2f - .0f)
            key(it.id) {
                Box(Modifier.absoluteOffset(x - 22.dp, y - 22.dp).size(44.dp).graphicsLayer { alpha = Rot.alpha(steps); val sc = if (steps < .5f) 1.15f else 1f; scaleX = sc; scaleY = sc },
                    contentAlignment = Alignment.Center) {
                    it.icon?.let { ic -> if (it.keepColor) androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(ic), null, Modifier.size(28.dp)) else Ico(ic, 28.dp, Rot.Text) }
                    if (it.badge) Box(Modifier.align(Alignment.TopEnd).size(7.dp).background(Rot.Text, CircleShape))
                }
            }
        }
        T(items[index].label, 17.sp, Rot.Text, FontWeight.SemiBold, modifier = Modifier.align(Alignment.TopCenter).padding(top = cy + sel / 2 + 8.dp), maxLines = 1)
    }
}


/** where the current rotary frame sits on screen (window px), so its rows can follow the arc */
class ArcFrame {
    var top by androidx.compose.runtime.mutableFloatStateOf(0f); var height by androidx.compose.runtime.mutableFloatStateOf(0f); var apex by androidx.compose.runtime.mutableFloatStateOf(0f)
    /** the canvas the arc is drawn on (window px) */
    var x0 by androidx.compose.runtime.mutableFloatStateOf(0f); var y0 by androidx.compose.runtime.mutableFloatStateOf(0f); var full by androidx.compose.runtime.mutableFloatStateOf(0f)
    /** window mode: the window's width, and where the frame's own box starts in the window */
    var winW by androidx.compose.runtime.mutableFloatStateOf(0f); var bX by androidx.compose.runtime.mutableFloatStateOf(0f); var bY by androidx.compose.runtime.mutableFloatStateOf(0f)
    /** window x of the arc at window y */
    fun arcX(y: Float): Float { if (full <= 0f) return x0 + apex; val sv = (y - y0 - full / 2f) / (full / 2f); return x0 + apex * (1f - sv * sv) }
}
val LocalArcFrame = androidx.compose.runtime.compositionLocalOf<ArcFrame?> { null }
/** owner 30.11.: true inside Settings — rotors and rotary frames draw the arc over the whole TV, corner to corner */
val LocalWindowArc = androidx.compose.runtime.compositionLocalOf { false }

/**
 * A row inside a rotary frame (menus, settings, sub-menus): it follows the curve of the arc and fades by its distance
 * from the middle, exactly like a rotor entry (100 / 55 / 25 / 9 %). Outside a rotary frame it does nothing.
 */
fun Modifier.arcItem(dot: Boolean = true): Modifier = this.then(Modifier.composed {
    val f = LocalArcFrame.current ?: return@composed Modifier
    var y by remember { androidx.compose.runtime.mutableFloatStateOf(Float.NaN) }
    var x by remember { androidx.compose.runtime.mutableFloatStateOf(Float.NaN) }
    var focus by remember { mutableStateOf(false) }
    val dens = androidx.compose.ui.platform.LocalDensity.current
    val inset = with(dens) { ARC_DOT_INSET.toPx() }
    Modifier.onGloballyPositioned { c -> y = c.positionInWindow().y + c.size.height / 2f; x = c.positionInWindow().x }
        .onFocusEvent { focus = it.hasFocus }
        .graphicsLayer {
            val h = f.height
            if (!y.isNaN() && h > 0f) {
                val mid = if (f.winW > 0f) f.full / 2f else f.top + h / 2f
                val u = ((y - mid) / (h / 2f)).coerceIn(-1.3f, 1.3f)
                // PRIME DIRECTIVE: the row's dot sits exactly on the drawn arc
                translationX = f.arcX(y) - inset - x
                alpha = Rot.alpha(abs(u) * 3.4f).coerceAtLeast(.05f)
            }
        }
        .drawBehind {
            if (dot) {
                val r = (if (focus) 5.dp else 3.6.dp).toPx()
                drawCircle(if (focus) Color.White else Rot.Dot, r, androidx.compose.ui.geometry.Offset(inset, size.height / 2f))
            }
        }
})

/** where a row's dot sits inside the row (rows start their text after [ARC_ROW_START]) */
val ARC_DOT_INSET = 14.dp
val ARC_ROW_START = 30.dp


/** A rotor row's label: one line, never "…" — a long name fades out at the right edge (owner rule 30.11.). */
@Composable
fun RotorLabel(text: String, font: Float, on: Boolean, modifier: Modifier) {
    var w by remember { mutableStateOf(0) }
    val c = if (on) Color.White else Rot.Text
    val fw = if (on) FontWeight.Bold else FontWeight.Normal
    val st = if (w > 0) androidx.compose.ui.text.TextStyle(brush = Brush.horizontalGradient(.84f to c, 1f to c.copy(alpha = 0f), startX = 0f, endX = w.toFloat()),
            fontFamily = Inter, fontSize = font.sp, fontWeight = fw)
        else androidx.compose.ui.text.TextStyle(color = c, fontFamily = Inter, fontSize = font.sp, fontWeight = fw)
    androidx.compose.material3.Text(text, style = st, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
        modifier = modifier.onSizeChanged { w = it.width })
}


/** owner 30.11. (one size everywhere): the text size of every menu row on the arc, proportional to the TV screen —
 *  the same as the main rotors (about 4 % of the screen height). */
@Composable
fun rotFont(k: Float = 1f): androidx.compose.ui.unit.TextUnit =
    ((androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * .038f * k).coerceIn(14f, 34f)).sp
@Composable
fun rotRowH(): Dp = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * .085f).coerceIn(44f, 96f).dp


/** owner 30.11.: a small, steady shiver (the row that is being carried to a new place) */
@Composable
fun Modifier.shiver(): Modifier {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "shiver")  // i18n-ignore
    val a by t.animateFloat(-1.2f, 1.2f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(110),
        androidx.compose.animation.core.RepeatMode.Reverse), label = "a")  // i18n-ignore
    return this.graphicsLayer { rotationZ = a; translationX = a * 1.5f }
}

/**
 * owner 30.11. — "Promijeni raspored" straight from the list, only with the remote (no extra menus):
 * the chosen row shivers; UP / DOWN one place, LEFT to the top, RIGHT to the bottom, OK saves, BACK cancels.
 */
class Rearrange {
    var id by mutableStateOf<String?>(null); private set
    var order by mutableStateOf<List<String>>(emptyList()); private set
    private var save: (List<String>) -> Unit = {}
    val active get() = id != null
    fun start(moving: String, ids: List<String>, onSave: (List<String>) -> Unit) { if (moving in ids) { order = ids; id = moving; save = onSave } }
    fun stop() { id = null }
    private fun put(to: Int) { val m = id ?: return; val l = order.toMutableList(); l.remove(m); l.add(to.coerceIn(0, l.size), m); order = l }
    /** the rotor rows with the movable ones in their new order (they keep the slots the movable rows had) */
    fun apply(items: List<RotorItem>): List<RotorItem> {
        if (id == null) return items
        val set = order.toHashSet()
        val byId = items.associateBy { it.id }
        val seq = order.mapNotNull { byId[it] }.iterator()
        return items.map { r -> if (r.id in set && seq.hasNext()) seq.next().let { x -> if (x.id == id) x.copy(shake = true) else x } else r }
    }
    fun keys(): Modifier = Modifier.onPreviewKeyEvent { e ->
        val m = id ?: return@onPreviewKeyEvent false
        val i = order.indexOf(m)
        val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
        val back = e.key == Key.Back || e.key == Key.Escape
        if (e.type == KeyEventType.KeyUp) { if (ok) { save(order); id = null }; if (back) id = null; return@onPreviewKeyEvent ok || back || e.key in listOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight) }
        when (e.key) {
            Key.DirectionUp -> put(i - 1)
            Key.DirectionDown -> put(i + 1)
            Key.DirectionLeft -> put(0)
            Key.DirectionRight -> put(order.size)
        }
        true
    }
}

/** 3.0.2.3: a panel that never attached the scroll reports Int.MAX_VALUE — that is "nothing to scroll", not "more below"
 *  (the "▶ more ▼" sign stood under panels with nothing more, e.g. Movies › In cinemas) */
fun androidx.compose.foundation.ScrollState.canMore(): Boolean = maxValue in 1 until Int.MAX_VALUE


/** a small language badge in the colours of the language's flag (BS, DE, EN …); unknown languages are grey */
@Composable
fun NdLangBadge(code: String) {
    val c = code.lowercase().take(2)
    // owner 30.12.2026: the real flag when the app has it (picture, then the system's emoji flag); the coloured code only otherwise
    subFlag(c)?.let { res ->
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(res), null, Modifier.size(26.dp, 18.dp).clip(Rnd(3.dp)).border(1.dp, Color(0x66FFFFFF), Rnd(3.dp)),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop); return }
    emojiFlag(c)?.let { e -> T(e, 15.sp, Color.White, maxLines = 1); return }
    val cols = when (c) {  // i18n-ignore
        "bs" -> listOf(Color(0xFF002395), Color(0xFFFECB00)); "hr" -> listOf(Color(0xFFFF0000), Color(0xFFFFFFFF), Color(0xFF171796))
        "sr" -> listOf(Color(0xFFC6363C), Color(0xFF0C4076), Color(0xFFFFFFFF)); "de" -> listOf(Color(0xFF000000), Color(0xFFDD0000), Color(0xFFFFCE00))
        "en" -> listOf(Color(0xFF012169), Color(0xFFC8102E)); "tr" -> listOf(Color(0xFFE30A17)); "it" -> listOf(Color(0xFF009246), Color(0xFFFFFFFF), Color(0xFFCE2B37))
        "fr" -> listOf(Color(0xFF0055A4), Color(0xFFFFFFFF), Color(0xFFEF4135)); "es" -> listOf(Color(0xFFAA151B), Color(0xFFF1BF00), Color(0xFFAA151B))
        "ru" -> listOf(Color(0xFFFFFFFF), Color(0xFF0039A6), Color(0xFFD52B1E)); "bg" -> listOf(Color(0xFFFFFFFF), Color(0xFF00966E), Color(0xFFD62612))
        "ro" -> listOf(Color(0xFF002B7F), Color(0xFFFCD116), Color(0xFFCE1126)); "ar" -> listOf(Color(0xFF006C35)); "sl" -> listOf(Color(0xFFFFFFFF), Color(0xFF0000FF), Color(0xFFFF0000))
        "mk" -> listOf(Color(0xFFD20000), Color(0xFFFFE600)); "sq" -> listOf(Color(0xFFE41E20), Color(0xFF000000)); "nl" -> listOf(Color(0xFFAE1C28), Color(0xFFFFFFFF), Color(0xFF21468B))
        "pl" -> listOf(Color(0xFFFFFFFF), Color(0xFFDC143C)); "pt" -> listOf(Color(0xFF006600), Color(0xFFFF0000))
        else -> listOf(Color(0xFF555A66))
    }
    Box(Modifier.size(26.dp, 16.dp).clip(Rnd(3.dp)).border(1.dp, Color(0x66FFFFFF), Rnd(3.dp))) {
        Row(Modifier.matchParentSize()) { cols.forEach { Box(Modifier.weight(1f).fillMaxHeight().background(it)) } }
        Box(Modifier.matchParentSize().background(Color(0x59000000)), contentAlignment = Alignment.Center) {
            T(c.uppercase(), 9.sp, Color.White, FontWeight.Bold, maxLines = 1)
        }
    }
}
