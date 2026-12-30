package com.pretorian.tv

import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * NEW DAWN (owner 29.12.2026): the default design. One design language everywhere: a dark photographic background
 * darkened on the left, a glass focus row (light translucent fill + thin white border, no glow, no zoom, no rotor),
 * thin white line icons, Inter, the same panels, menus and toast. Colour only as small meaningful markers
 * (red = live / new / counts, yellow star = rating, green / yellow / red playlist days).
 * NAVY SKY (the rotor design) stays selectable in Settings › Izgled i jezik › Dizajn and is never removed.
 */
object Nd {
    /** "nd" (default on every install and update) or "navy" */
    var design by mutableStateOf(Prefs.str("design", "nd"))
        private set
    val on get() = design != "navy"  // i18n-ignore
    fun set(d: String) { design = d; Prefs.put("design", d) }

    // palette
    val Text = Color(0xFFFFFFFF)
    val Soft = Color(0xCCFFFFFF)
    val Dim = Color(0x99FFFFFF)
    val Faint = Color(0x66FFFFFF)
    val Line = Color(0x2EFFFFFF)
    val GlassFill = Color(0x1FFFFFFF)
    val GlassFill2 = Color(0x0DFFFFFF)
    val GlassBorder = Color(0xA6FFFFFF)
    val Panel = Color(0xB80E121A)
    val PanelBorder = Color(0x2EFFFFFF)
    val Red = Color(0xFFE5484D)
    val RedSoft = Color(0xFFFF8A8D)
    val Yellow = Color(0xFFF5C451)
    val Green = Color(0xFF46A758)
    val Ink = Color(0xFF07090D)

    /** the small toast at the bottom (with an optional Poništi action) */
    var toast by mutableStateOf<Pair<String, (() -> Unit)?>?>(null)
    var toastRev by mutableIntStateOf(0)
    fun say(text: String, undo: (() -> Unit)? = null) { toast = text to undo; toastRev++ }

    /** days left on the active playlist → its colour (green ≥ 7, yellow 3–6, red ≤ 2) */
    fun daysColor(days: Int): Color = when { days >= 7 -> Green; days >= 3 -> Yellow; else -> Red }
}

/** the background of the screen being drawn (each section sets its own photo) */
val LocalNdBg = androidx.compose.runtime.compositionLocalOf { R.drawable.nd_bg_set_remote }
/** over a playing picture: the right-hand explanation of a list stands on a see-through dark card (owner 29.12.) */
val LocalNdSideCard = androidx.compose.runtime.compositionLocalOf { false }
/** owner 29.12.: the TV channel list keeps its right side plain (big window + programme, no dark card behind) */
val LocalNdSidePlain = androidx.compose.runtime.compositionLocalOf { false }
/** player panels: DOWN on the last row may leave the list to the button bar */
val LocalNdLeaveDown = androidx.compose.runtime.compositionLocalOf { false }
/** the approved EPG focus style: no box, chosen row white + bold with ›, others grey */
val LocalNdArrowFocus = androidx.compose.runtime.compositionLocalOf { false }
/** owner 30.12.2026: TV, Movies and Series lists — every row (and the name on the right) in CAPITALS with a little spacing */
val LocalNdCaps = androidx.compose.runtime.compositionLocalOf { false }
/** owner 30.12.2026: channel lists start at the top (not in the middle), the preview at the height of the first channel */
val LocalNdTop = androidx.compose.runtime.compositionLocalOf { false }
/** owner 30.12.2026: menus that open over the player / film (sheets) are 20 % smaller than the main lists */
val LocalNdListScale = androidx.compose.runtime.compositionLocalOf { 1f }
/** owner 30.12.: in Settings every icon sits on its own soft, muted colour square (not loud) */
val LocalNdIconBadge = androidx.compose.runtime.compositionLocalOf { false }
private val SOFT = listOf(0xFF5B6FA8, 0xFF4E8F86, 0xFF8A6FB0, 0xFFB08A4E, 0xFFA8606E, 0xFF5E8FB0, 0xFF6E8F5A, 0xFF8F6A5A)
/** the same soft colour for the same icon everywhere */
fun ndSoftColor(icon: Int): Color = Color(SOFT[(icon and 0x7fffffff) % SOFT.size]).copy(alpha = .62f)
@Composable
fun NdIconBadge(icon: Int, size: androidx.compose.ui.unit.Dp) {
    Box(Modifier.size(size).clip(Rnd(size * .26f)).background(ndSoftColor(icon)), contentAlignment = Alignment.Center) { Ico(icon, size * .58f, Color.White) }
}

/** glass focus: subtle translucent fill and a thin white border; nothing when not focused */
fun Modifier.ndGlass(focused: Boolean, r: Dp = 12.dp): Modifier =
    if (!focused) this.clip(Rnd(r)) else this.clip(Rnd(r))
        .background(Brush.horizontalGradient(listOf(Nd.GlassFill, Nd.GlassFill2)))
        .border(1.dp, Nd.GlassBorder.copy(alpha = .75f), Rnd(r))   // owner 29.12.: a thinner frame

fun Modifier.ndPanel(r: Dp = 16.dp): Modifier = this.clip(Rnd(r)).background(Nd.Panel).border(1.dp, Nd.PanelBorder, Rnd(r))

/** the photographic background with the left veil (and a top veil under the header) */
@Composable
fun NdBackground(res: Int, veil: Float = 1f) {
    Box(Modifier.fillMaxSize().background(Nd.Ink)) {
        if (!Perf.lite || res == R.drawable.nd_bg_home)
            Image(painterResource(res), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0f to Color(0xF505070B).copy(alpha = 0.96f * veil), 0.42f to Color(0xE605070B).copy(alpha = 0.9f * veil),
            // owner 29.12.: the photo less see-through on the right too, so text reads on it without any box
            0.66f to Color(0x8C05070B).copy(alpha = 0.74f * veil), 1f to Color(0x3305070B).copy(alpha = 0.58f * veil))))
        Box(Modifier.fillMaxWidth().height(140.dp).background(Brush.verticalGradient(listOf(Color(0xD905070B), Color(0x0005070B)))))
    }
}

@Composable
fun NdIcon(res: Int, size: Dp = 22.dp, tint: Color = Nd.Text, modifier: Modifier = Modifier) =
    Image(painterResource(res), null, modifier.size(size), colorFilter = ColorFilter.tint(tint))

/** the clock in the header (24 h) */
@Composable
fun NdClock(size: Int = 22) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(15_000) } }
    T(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now)), size.sp, Nd.Text)  // i18n-ignore
}

/**
 * Header: logo | breadcrumb … [extra] bell + clock. The bell is focusable (UP from the first row reaches it).
 */
@Composable
fun NdHeader(crumb: String, bellFocus: FocusRequester? = null, onBell: (() -> Unit)? = null, extra: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth()) {
        // owner 29.12.: slimmer header band (was 92) and closer to the edges, so the content gets the room
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 36.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.logo_pretorian), null, Modifier.height(32.dp))
            Box(Modifier.padding(horizontal = 14.dp).width(1.dp).height(22.dp).background(Color(0x66FFFFFF)))
            T(crumb.uppercase(), 17.sp, Nd.Text, modifier = Modifier.weight(1f))
            extra()
            NdBell(bellFocus, onBell)
            Spacer(Modifier.width(14.dp))
            NdClock()
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 22.dp).height(1.dp).background(Brush.horizontalGradient(listOf(Color(0x8CFFFFFF), Color(0x4DFFFFFF), Color(0x14FFFFFF)))))
    }
}

@Composable
fun NdBell(fr: FocusRequester? = null, onClick: (() -> Unit)? = null) {
    LaunchedEffect(Unit) { Notes.load() }
    val n = Notes.unread()
    Focusable(onClick = { onClick?.invoke() ?: NdBellPanel.toggle() }, shape = Rnd(10.dp), zoom = 1f, focusRequester = fr,
        modifier = Modifier.size(46.dp), focusBorderColor = Nd.GlassBorder, focused = Nd.GlassFill) { _ ->
        NdIcon(R.drawable.lc_bell, 26.dp, modifier = Modifier.align(Alignment.Center))
        if (n > 0) Box(Modifier.align(Alignment.TopEnd).offset((-4).dp, 4.dp).size(15.dp).clip(CircleShape).background(Nd.Red), contentAlignment = Alignment.Center) {
            T(if (n > 9) "9+" else n.toString(), 9.sp, Nd.Text, FontWeight.SemiBold)
        }
    }
}

/** section label above a group of rows */
@Composable
fun NdSection(text: String) = T(text.uppercase(), 13.sp, Nd.Dim, FontWeight.SemiBold, modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 4.dp))

/** the standard row: icon, label (+ sub line), value / toggle / chevron on the right; glass focus */
@Composable
fun NdRow(
    label: String,
    icon: Int? = null,
    sub: String? = null,
    value: String? = null,
    valueColor: Color = Nd.Dim,
    toggle: Boolean? = null,
    chevron: Boolean = false,
    dim: Boolean = false,
    danger: Boolean = false,
    height: Dp = if (sub != null) 52.dp else 44.dp,
    focusRequester: FocusRequester? = null,
    onFocus: (() -> Unit)? = null,
    onLong: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    caps: Boolean = false,
    lead: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Focusable(onClick = onClick, onLongClick = onLong, shape = Rnd(10.dp), zoom = 1f, focusRequester = focusRequester, onFocus = onFocus,
        focused = Nd.GlassFill, focusBorderColor = Nd.GlassBorder, modifier = modifier.fillMaxWidth().height(height)) { f ->
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val col = when { danger -> Nd.RedSoft; dim && !f -> Nd.Faint; else -> Nd.Text }
            if (icon != null) NdIcon(icon, 21.dp, col)
            lead?.invoke()
            Column(Modifier.weight(1f)) {
                val ls = LocalNdListScale.current
                if (caps) NdCutText(label.uppercase(), 18f * ls, col, spacing = .06f) else T(label, (18f * ls).sp, col)
                if (sub != null) T(sub, (12.5f * ls.coerceAtLeast(.9f)).sp, Nd.Dim)
            }
            if (value != null) T(value, (15.5f * LocalNdListScale.current).sp, valueColor)
            if (toggle != null) NdToggle(toggle)
            trailing?.invoke()
            if (chevron) NdIcon(R.drawable.lc_chevron_right, 17.dp, Nd.Dim)
        }
    }
}

@Composable
fun NdToggle(on: Boolean) {
    // owner 30.12.: a modern switch — soft green when on, grey when off, the knob slides
    val x by androidx.compose.animation.core.animateDpAsState(if (on) 22.dp else 0.dp, label = "tog")  // i18n-ignore
    Box(Modifier.width(48.dp).height(26.dp).clip(Rnd(13.dp)).background(if (on) Color(0xFF34B27B) else Color(0x40FFFFFF))) {
        Box(Modifier.padding(3.dp).size(20.dp).offset(x = x).clip(CircleShape).background(if (on) Color.White else Color(0xFFCFD5DE)))
    }
}

@Composable
fun NdCheck(on: Boolean) {
    Box(Modifier.size(21.dp).clip(Rnd(5.dp)).background(if (on) Nd.Text else Color.Transparent).border(1.5.dp, if (on) Nd.Text else Color(0x80FFFFFF), Rnd(5.dp)), contentAlignment = Alignment.Center) {
        if (on) NdIcon(R.drawable.lc_check, 15.dp, Nd.Ink)
    }
}

/** the right-hand description panel (title, text, small hint) */
@Composable
fun NdInfo(title: String, text: String? = null, note: String? = null, modifier: Modifier = Modifier, content: (@Composable ColumnScope.() -> Unit)? = null) {
    Column(modifier.ndPanel().padding(26.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        T(title, 26.sp, Nd.Text, FontWeight.SemiBold, maxLines = 2)
        if (text != null) T(text, 17.sp, Nd.Soft, maxLines = 6)
        content?.invoke(this)
        if (note != null) T(note, 14.sp, Nd.Dim, maxLines = 4)
    }
}

/** a standard two-part page: header, list on the left (~45 %), description on the right */
@Composable
fun NdPage(bg: Int, crumb: String, left: @Composable ColumnScope.() -> Unit, right: @Composable BoxScope.() -> Unit = {}) {
    Box(Modifier.fillMaxSize()) {
        NdBackground(bg)
        Column(Modifier.fillMaxSize()) {
            NdHeader(crumb)
            Row(Modifier.fillMaxSize().padding(start = 58.dp, end = 58.dp, top = 14.dp, bottom = 20.dp)) {
                Column(Modifier.weight(0.47f).fillMaxHeight(), content = left)
                Spacer(Modifier.width(48.dp))
                Box(Modifier.weight(0.53f).fillMaxHeight(), content = right)
            }
        }
        NdToastHost()
    }
}

/** the toast at the bottom centre; disappears after 4 s; Poništi when there is an undo */
@Composable
fun BoxScope.NdToastHost() {
    val t = Nd.toast ?: return
    LaunchedEffect(Nd.toastRev) { delay(4_000); Nd.toast = null }
    Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp).ndPanel(12.dp).padding(horizontal = 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        NdIcon(R.drawable.lc_check, 18.dp)
        T(t.first, 17.sp, Nd.Text)
        t.second?.let { undo ->
            Focusable(onClick = { undo(); Nd.toast = null }, shape = Rnd(8.dp), zoom = 1f, focused = Nd.GlassFill, focusBorderColor = Nd.GlassBorder,
                borderColor = Color(0xB3FFFFFF), modifier = Modifier.height(32.dp)) { _ ->
                T("Poništi", 15.sp, Nd.Text, FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center).padding(horizontal = 12.dp))
            }
        }
    }
}

/** the small hold-OK menu: title + rows, same look everywhere */
@Composable
fun NdMenu(title: String, items: List<Triple<Int, String, () -> Unit>>, onDismiss: () -> Unit) {
    androidx.activity.compose.BackHandler { onDismiss() }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { try { fr.requestFocus() } catch (_: Exception) {} }
    Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) {
        Column(Modifier.width(380.dp).ndPanel(16.dp).padding(10.dp)) {
            T(title.uppercase(), 13.sp, Nd.Dim, FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 8.dp))
            items.forEachIndexed { i, (ic, label, act) ->
                NdRow(label, ic, focusRequester = if (i == 0) fr else null) { onDismiss(); act() }
            }
        }
    }
}

/** the bell panel (system-only notifications) */
object NdBellPanel {
    var open by mutableStateOf(false)
    fun toggle() { open = !open }
}

/**
 * NEW DAWN quick group pick (approved): every group starts unchosen; OK marks a group with its number (the order you
 * pick is the order on top), OK again removes it; "Gotovo" puts the chosen groups on top and hides the rest.
 * Nothing changes before Gotovo; afterwards a "Poništi" toast puts everything back.
 */
@Composable
fun QuickGroupPick(groups: List<Pair<String, String>>, onDismiss: () -> Unit, onDone: (List<String>) -> Unit) {
    val picked = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateListOf<String>() }
    // owner 30.12.: the list on the left with icons, on the right what will happen and the chosen order with numbers
    RotorSheet(onDismiss, bg = R.drawable.nd_bg_set_cards) {
        Row(Modifier.fillMaxSize()) {
            val fr = androidx.compose.runtime.remember { FocusRequester() }
            Column(Modifier.fillMaxWidth(.46f).fillMaxHeight()) {
                T(tr("Brzi izbor grupa"), 24.sp, Nd.Text, FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item {
                        NdRow(trf("Gotovo · %s izabrano", picked.size), R.drawable.lc_circle_check, focusRequester = fr, dim = picked.isEmpty()) {
                            if (picked.isNotEmpty()) onDone(picked.toList()) }
                    }
                    items(groups.size) { i ->
                        val (id, name) = groups[i]
                        val n = picked.indexOf(id)
                        NdRow(name, R.drawable.lc_folder, trailing = {
                            if (n >= 0) Box(Modifier.size(28.dp).clip(CircleShape).background(Color(0xFF34B27B)), contentAlignment = Alignment.Center) {
                                T((n + 1).toString(), 14.sp, Color.White, FontWeight.Bold) }
                            else Box(Modifier.size(24.dp).border(1.5.dp, Nd.Dim, CircleShape))
                        }) { if (n >= 0) picked.remove(id) else picked.add(id) }
                    }
                }
            }
            Spacer(Modifier.width(36.dp))
            Column(Modifier.weight(1f).fillMaxHeight().padding(top = 40.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(72.dp).clip(Rnd(16.dp)).background(Color(0x26FFFFFF)), contentAlignment = Alignment.Center) { Ico(R.drawable.lc_check, 40.dp, Color.White) }
                T(tr("Izaberi samo grupe koje gledaš"), 28.sp, Color.White, FontWeight.Bold, maxLines = 2)
                T(tr("OK označi grupu. Redoslijed kojim biraš je redoslijed na vrhu liste. Sve ostale grupe se sakriju, a možeš ih kasnije vratiti sa Prikaži sve grupe."), 17.sp, Color(0xFFDDE1E6), maxLines = 5)
                androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(picked.size.toString() to tr("izabrano"), (groups.size - picked.size).coerceAtLeast(0).toString() to tr("biće sakriveno")).forEach { (v, l) ->
                        Column(Modifier.clip(Rnd(14.dp)).background(Color(0x47000000)).border(1.dp, Color.White.copy(alpha = .12f), Rnd(14.dp)).padding(horizontal = 18.dp, vertical = 10.dp)) {
                            T(v, 28.sp, Color.White, FontWeight.Bold); T(l, 14.sp, Color(0xFFCFD5DE)) }
                    }
                }
                if (picked.isNotEmpty()) {
                    T(tr("Novi redoslijed"), 17.sp, Color.White, FontWeight.Bold)
                    picked.take(6).forEachIndexed { i, id ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(24.dp).clip(CircleShape).background(Color(0xFF34B27B)), contentAlignment = Alignment.Center) { T((i + 1).toString(), 12.sp, Color.White, FontWeight.Bold) }
                            Spacer(Modifier.width(10.dp)); NdCutText(groups.firstOrNull { it.first == id }?.second ?: id, 16f, Color.White, modifier = Modifier.weight(1f))
                        }
                    }
                    if (picked.size > 6) T("+" + (picked.size - 6), 15.sp, Nd.Dim)  // i18n-ignore
                }
            }
            LaunchedEffect(Unit) { fr.tryFocus() }
        }
    }
}

/**
 * One line of text that never wraps and never shows "…": a name that does not fit is cut at the last letter that fits
 * and ends with "." (owner 29.12.2026: "STRANI FILMOV." rather than two lines or three dots).
 */
@Composable
fun NdCutText(text: String, size: Float, color: Color = Nd.Text, weight: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier, spacing: Float = 0f) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val m = androidx.compose.ui.text.rememberTextMeasurer()
        val style = androidx.compose.ui.text.TextStyle(fontFamily = Inter, fontSize = size.sp, fontWeight = weight, letterSpacing = spacing.em)
        val maxPx = constraints.maxWidth
        val shown = remember(text, size, maxPx, weight, spacing) {
            val t = tr(text)
            fun w(s: String) = m.measure(s, style, maxLines = 1, softWrap = false).size.width
            if (maxPx == androidx.compose.ui.unit.Constraints.Infinity || w(t) <= maxPx) t
            else {
                var lo = 1; var hi = t.length - 1; var best = 1
                while (lo <= hi) { val mid = (lo + hi) / 2; if (w(t.take(mid).trimEnd() + ".") <= maxPx) { best = mid; lo = mid + 1 } else hi = mid - 1 }
                t.take(best).trimEnd() + "."
            }
        }
        androidx.compose.material3.Text(shown, style = style.copy(color = color), maxLines = 1, softWrap = false,
            overflow = androidx.compose.ui.text.style.TextOverflow.Clip)
    }
}

class NdAction(val icon: Int, val label: String, val enabled: Boolean = true, val run: () -> Unit)

/**
 * NEW DAWN hold-OK menu (owner 29.12.): a small dark glass card in the middle with the title and every action;
 * an action that does not apply right now stays in its place, grey, and does nothing. Back closes.
 */
@Composable
fun NdActionMenu(title: String, actions: List<NdAction>, focus: Int = -1, onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        val fr = remember { FocusRequester() }
        LaunchedEffect(Unit) { fr.tryFocus() }
        val first = if (focus in actions.indices && actions[focus].enabled) focus else actions.indexOfFirst { it.enabled }.coerceAtLeast(0)
        // owner 30.12. (bug: the menu opened and closed at once and ran its first action): the OK that opened the menu
        // must never reach it — every OK is ignored until a fresh press starts inside the menu
        val armed = remember { booleanArrayOf(false) }
        Box(Modifier.fillMaxSize().background(Color(0x99000000)).onPreviewKeyEvent { e ->
                val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                if (!ok || armed[0]) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) { armed[0] = true; false } else true
            }, contentAlignment = Alignment.Center) {
            // owner 29.12.: wide enough that every option reads whole (about 60 % of the screen), not a narrow column
            Column(Modifier.fillMaxWidth(.62f).widthIn(min = 460.dp, max = 820.dp).ndPanel(18.dp).padding(horizontal = 18.dp, vertical = 14.dp)) {
                NdCutText(title, 20f, Nd.Text, FontWeight.SemiBold, Modifier.padding(start = 12.dp, top = 4.dp, bottom = 10.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Nd.Line))
                Spacer(Modifier.height(8.dp))
                // a long list of choices scrolls inside the card (focus brings the row into view smoothly)
                Column(Modifier.heightIn(max = 470.dp).verticalScroll(rememberScrollState())) {
                    actions.forEachIndexed { i, a ->
                        NdRow(a.label, a.icon, dim = !a.enabled, height = 50.dp, focusRequester = if (i == first) fr else null) {
                            if (a.enabled) { onDismiss(); a.run() } }
                    }
                }
            }
        }
    }
}

/** NEW DAWN full-screen menus and sheets: a margin from the TV's edges and the same 22 % bigger size as the screens */
@Composable
fun BoxScope.NdSheetFrame(content: @Composable BoxScope.() -> Unit) {
    val d = androidx.compose.ui.platform.LocalDensity.current
    val big = remember(d) { androidx.compose.ui.unit.Density(d.density * ND_SCALE, d.fontScale) }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides big) {
        Box(Modifier.fillMaxSize().padding(start = 10.dp, end = 16.dp, top = 24.dp, bottom = 24.dp), content = content)   // owner 29.12.: the same margin as everywhere
    }
}


/** owner 30.12.2026 (real TV photos): pages designed as 1920×1080 mockups are drawn at the mockup proportions — text and boxes
 *  together 28 % under the big NEW DAWN scale, and never bigger with the system font size */
@Composable
fun NdMockScale(content: @Composable () -> Unit) {
    val d = androidx.compose.ui.platform.LocalDensity.current
    val small = androidx.compose.runtime.remember(d) { androidx.compose.ui.unit.Density(d.density * .72f, d.fontScale.coerceAtMost(1f)) }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides small, content = content)
}
