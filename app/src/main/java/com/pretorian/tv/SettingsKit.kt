package com.pretorian.tv

import androidx.activity.compose.BackHandler

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay


/** Keeps the focus on the row you worked on: after a choice, a switch or a closed list the page is drawn again
 *  and the same row takes the focus back (it never jumps up to the menu). */
/** settings rows are solid, so the background picture never shows through them */
val SolidRow: Color get() = androidx.compose.ui.graphics.Color(0xFF1B1B1E).let { base -> C.Rail.compositeOverSafe(base) }
private fun Color.compositeOverSafe(b: Color): Color { val a = alpha; return Color(red * a + b.red * (1 - a), green * a + b.green * (1 - a), blue * a + b.blue * (1 - a), 1f) }

object SetFocus { var last: String? = null; var pending = false; var tick by mutableIntStateOf(0) }

@Composable
fun setFocusFr(id: String, given: FocusRequester? = null): FocusRequester {
    val fr = given ?: remember { FocusRequester() }
    LaunchedEffect(Unit) { if (SetFocus.pending && SetFocus.last == id) { SetFocus.pending = false; fr.tryFocus() } }
    LaunchedEffect(SetFocus.tick) { if (SetFocus.tick > 0 && SetFocus.last == id) { delay(60); fr.tryFocus() } }
    return fr
}

@Composable
fun SetPage(title: String, sub: String? = null, content: @Composable () -> Unit) {
    // ROTARY 2027: the page's controls on the shared arc, the focused one always in the middle
    // owner 30.11.: no sentence above the list — the explanation of the focused row stands on the right.
    // The scroll position lives outside the page, so a page that redraws itself after a switch does not jump to the top.
    val scroll = LocalSetScroll.current ?: rememberScrollState()
    // 3.0.2.4 (B2): the right-hand panel never shows a row of the page you came from ("Confirm exit" on Updates)
    remember(title) { SetInfo.clear(); 0 }
    RotaryFrame(title = tr(title), info = true) { pad ->
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(pad), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            content()
        }
    }
}

/** owner 30.11.: no headers between the rows of a settings page (only names on the arc) */
// NEW DAWN (approved pictures 29.12.): small grey section names above groups of rows, like "TITLOVI", "ZVUK I GLEDANJE"
@Composable
fun SetSection(t: String) {
    // owner 30.12.: section names are real white headings (Zaključavanje, Vrijeme…), not small grey capitals
    if (Nd.on) T(tr(t).lowercase().replaceFirstChar { it.uppercase() }, 18.sp, Color.White, FontWeight.Bold, maxLines = 1,
        modifier = Modifier.padding(start = 14.dp, top = 14.dp, bottom = 4.dp))
}

/** owner 30.11.: every settings row has an icon and a short explanation on the right (rows without their own line get one here) */
object SetMeta {
    private val ICONS = listOf(
        listOf("od providera") to R.drawable.lc_calendar_clock, listOf("dodaj") to R.drawable.lc_plus, listOf("osvjež") to R.drawable.lc_refresh_cw,  // i18n-ignore
        listOf("titl") to R.drawable.lc_captions, listOf("zvuk", "audio", "dolby", "passthrough") to R.drawable.lc_volume,  // i18n-ignore
        listOf("format sata") to R.drawable.lc_clock, listOf("datum") to R.drawable.lc_calendar, listOf("pozadin") to R.drawable.lc_wallpaper,  // i18n-ignore
        listOf("kontrast") to R.drawable.lc_sun, listOf("animacij") to R.drawable.lc_sparkles, listOf("veličina teksta") to R.drawable.lc_type,  // i18n-ignore
        listOf("način rada") to R.drawable.lc_gauge2, listOf("vrijeme gledanja") to R.drawable.lc_alarm_clock,  // i18n-ignore
        listOf("odrasl", "18+", "xxx", "trans", "lgbt", "sakri") to R.drawable.lc_eye_off,  // i18n-ignore
        listOf("pin", "zaključa", "otključa") to R.drawable.lc_lock, listOf("jezik") to R.drawable.lc_languages,  // i18n-ignore
        listOf("dekoder", "afr", "frekvencij") to R.drawable.lc_monitor, listOf("bafer", "oporav", "reaguj", "rezervni") to R.drawable.lc_refresh_cw,  // i18n-ignore
        listOf("lozink", "ključ") to R.drawable.lc_key_round, listOf("usb", "gdje", "fajl") to R.drawable.lc_folder,  // i18n-ignore
        listOf("kopij", "sačuvaj", "zamrzn", "backup") to R.drawable.lc_archive, listOf("vrati", "reset", "obriš") to R.drawable.lc_rotate_ccw,  // i18n-ignore
        listOf("trailer") to R.drawable.lc_film, listOf("epizod", "uvod", "preskoči") to R.drawable.lc_layers,  // i18n-ignore
        listOf("kanal", "arhiv", "pauza", "premota") to R.drawable.lc_tv, listOf("obavješt", "podsjet") to R.drawable.lc_bell,  // i18n-ignore
        listOf("mreža", "vpn", "internet") to R.drawable.lc_wifi, listOf("više opcija", "napredno") to R.drawable.lc_more_horizontal,  // i18n-ignore
        listOf("dizajn", "tema", "izgled") to R.drawable.lc_palette, listOf("brzin", "speed") to R.drawable.lc_gauge2,  // i18n-ignore
        listOf("kvalitet", "rezolucij", "slika", "omjer", "zoom") to R.drawable.lc_monitor, listOf("verzij", "o aplikac") to R.drawable.lc_info,  // i18n-ignore
        listOf("id uređaja", "id ") to R.drawable.lc_hash, listOf("naziv", "ime ") to R.drawable.lc_pencil, listOf("stabiln") to R.drawable.lc_shield_check,  // i18n-ignore
        listOf("izvještaj", "izvoz", "dijagnost", "log") to R.drawable.lc_file_text, listOf("epg", "vodič", "program") to R.drawable.lc_calendar_clock,  // i18n-ignore
        listOf("playlist", "server", "izvor") to R.drawable.lc_server, listOf("sport", "utakmic", "liga") to R.drawable.lc_trophy,  // i18n-ignore
        listOf("film", "serij") to R.drawable.lc_film, listOf("pretrag", "traž") to R.drawable.lc_search, listOf("telefon", "qr") to R.drawable.lc_smartphone,  // i18n-ignore
        listOf("noć", "spavanj", "tajmer") to R.drawable.lc_moon, listOf("ažurir", "update") to R.drawable.lc_cloud_download,  // i18n-ignore
        listOf("potrošnj", "promet", "podatak") to R.drawable.lc_bar_chart, listOf("početn", "home") to R.drawable.lc_house,  // i18n-ignore
        listOf("sat") to R.drawable.lc_clock, listOf("baz", "praćenje") to R.drawable.lc_hard_drive, listOf("nastavi") to R.drawable.lc_play,  // i18n-ignore
    )
    fun icon(title: String): Int { val t = title.lowercase(); return ICONS.firstOrNull { (ks, _) -> ks.any { t.contains(it) } }?.second ?: R.drawable.lc_sliders_horizontal }
    private val DESC = mapOf(
        "Pozadina" to "Boja pozadine iza svih ekrana: standardna ili tamnija.",
        "Kontrast teksta" to "Visok kontrast čini tekst svjetlijim i lakšim za čitanje s daljine.",
        "Animacije" to "Suptilno pomjeranje menija; isključeno je mirnije i štedi slabije uređaje.",
        "Sat" to "Sat u gornjem desnom uglu ekrana.",
        "Format sata" to "24-satni ili 12-satni prikaz vremena.",
        "Datum" to "Datum pored sata u gornjem desnom uglu.",
        "Izgled titla" to "Kako se titl ističe na slici: sjena, okvir ili tamna pozadina.",
        "Preskok ◀ ▶" to "Koliko sekundi ◀ i ▶ premotaju film ili epizodu.",
        "Nastavi gdje si stao" to "Šta se desi kad ponovo otvoriš film ili epizodu koju si počeo gledati.",
    )
    fun desc(title: String): String? = DESC[title]?.let { tr(it) }
}

/** the page's scroll position, kept by the Settings screen outside a page's own redraws */
val LocalSetScroll = androidx.compose.runtime.compositionLocalOf<androidx.compose.foundation.ScrollState?> { null }

/** one settings row on the arc: only its full name, one line (a long name fades out, never "…") */
@Composable
fun SetName(title: String, f: Boolean, modifier: Modifier = Modifier, sub: String? = null) {
    // owner 30.12. (approved settings pictures): a short grey line under the name when it helps (server · user, 8 of 160…)
    val sh = sub?.let { tr(it) }?.takeIf { Nd.on && it.length <= 42 }
    if (sh == null) RotorLabel(tr(title), (LocalConfiguration.current.screenHeightDp * .036f).coerceIn(16f, 30f), f, modifier)
    else androidx.compose.foundation.layout.Column(modifier) {
        RotorLabel(tr(title), (LocalConfiguration.current.screenHeightDp * .036f).coerceIn(16f, 30f), f, Modifier)
        T(sh, 12.sp, Nd.Dim, maxLines = 1)
    }
}

/** One settings row: title and a short line under it, the value on the right in a pill. */
@Composable
fun SetRow(title: String, sub: String? = null, value: String? = null, arrow: String = "›", valueColor: Color? = null, new: Boolean = false,
           focusRequester: FocusRequester? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val id = "row:$title"
    val fr = setFocusFr(id, focusRequester)
    val d = LocalSetDims.current
    // Phase A: New Dawn row – no box or border, the pale focus pill over the whole row, readable from the couch
    Focusable(modifier = Modifier.arcItem().fillMaxWidth().heightIn(min = rotRowH()),
        onClick = { SetFocus.last = id; SetFocus.pending = true; onClick() }, onMenu = onLong,
        onFocus = { SetFocus.last = id; SetInfo.show(SetMeta.icon(title), tr(title), sub?.let { tr(it) } ?: SetMeta.desc(title), listOfNotNull(value?.takeIf { it.isNotBlank() && it != "›" && it != "↺" }?.let { tr(it) })) },
        focusRequester = fr, shape = Rnd(if (Nd.on) 10.dp else 3.dp), normal = Color.Transparent, focused = if (Nd.on) Nd.GlassFill else Color.Transparent, focusBorderColor = if (Nd.on) Nd.GlassBorder else Color.White, zoom = 1f) { f ->
        Row(Modifier.fillMaxWidth().heightIn(min = rotRowH()).padding(start = if (Nd.on) 14.dp else ARC_ROW_START, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            // NEW DAWN (owner 29.12.): every settings row has its icon, and the chosen value stands on the right
            if (Nd.on) { NdIconBadge(SetMeta.icon(title), LocalSetDims.current.icon * 1.25f); Spacer(Modifier.width(14.dp)) }
            SetName(title, f, Modifier.weight(1f), sub = sub)
            if (Nd.on) value?.takeIf { it.isNotBlank() && it != "›" && it != "↺" && it != "▼" }?.let { NdCutText(tr(it), 16f, Nd.Soft, modifier = Modifier.widthIn(max = 220.dp)) }
            if (Nd.on && (arrow == "›" || arrow == "▼")) { Spacer(Modifier.width(8.dp)); Ico(R.drawable.lc_chevron_right, 16.dp, Nd.Dim) }
        }
    }
    // the value may change while the row is focused (a choice was made): the right panel follows
    if (SetFocus.last == id) LaunchedEffect(value, sub) { SetInfo.show(SetMeta.icon(title), tr(title), sub?.let { tr(it) } ?: SetMeta.desc(title), listOfNotNull(value?.takeIf { it.isNotBlank() && it != "›" && it != "↺" }?.let { tr(it) })) }
}

/** Drop-down: OK opens the list, OK on a choice picks it and closes. */
@Composable
fun SetDrop(title: String, sub: String? = null, options: List<String>, selected: Int, new: Boolean = false, note: String? = null,
            valueColor: Color? = null, disabled: Set<Int> = emptySet(), onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    SetRow(title, sub, tr(options.getOrElse(selected) { options.first() }), "▼", valueColor, new) { open = true }
    // owner 29.12.: NEW DAWN — the choices open as a glass card with an icon per choice and a check on the chosen one
    if (open && Nd.on) NdActionMenu(tr(title), options.mapIndexed { i, o ->
        NdAction(if (i == selected) R.drawable.lc_circle_check else SetMeta.icon(title), tr(o) + if (i in disabled) " · " + tr("nije instalirano") else "",
            enabled = i !in disabled) { open = false; onSelect(i); SetFocus.tick++ }
    }, focus = selected) { open = false; SetFocus.tick++ }
    else if (open) Popup(title, { open = false; SetFocus.tick++ }) {
        if (note != null) T(note, 12.sp, C.Soft, maxLines = 4)
        options.forEachIndexed { i, o ->
            // a choice that is not possible here (e.g. an app that is not installed) stays grey and does nothing
            if (i in disabled) OptionRow(tr(o) + " · " + tr("nije instalirano"), null, color = C.Muted) { }
            else OptionRow(o, if (i == selected) R.drawable.lc_check else null, color = if (i == selected) C.Green else null) { open = false; onSelect(i); SetFocus.tick++ }
        }
    }
}

/** On/off in lists: the same pill switch as everywhere (green = on, grey = off), only smaller. */
@Composable
fun Lamp(on: Boolean) = Toggle(on, height = 16.dp)

/** Several at once: lamps in a list; "Sve" first switches everything. */
@Composable
fun SetMulti(title: String, sub: String? = null, options: List<String>, on: Set<Int>, new: Boolean = false, all: Boolean = true,
             note: String? = null, none: Boolean = false, onChange: (Set<Int>) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var cur by remember(open) { mutableStateOf(on) }
    // short value, never cut: one name, or only how many are chosen
    val value = when {
        on.size == options.size && all -> tr("Sve") + " (${options.size})"
        on.isEmpty() -> tr("Ništa")
        on.size == 1 -> tr(options[on.first()])
        else -> trf("%s izabrano", on.size)
    }
    SetRow(title, sub, value, "▼", null, new) { open = true }
    if (open) Popup(title, { open = false; onChange(cur); SetFocus.tick++ }, width = 620.dp) {
        if (note != null) T(note, 12.sp, C.Soft, maxLines = 3)
        if (all) LampRow("Sve", cur.size == options.size) { cur = if (cur.size == options.size) emptySet() else options.indices.toSet() }
        if (none) LampRow("Nijedan", cur.isEmpty()) { cur = emptySet() }
        options.forEachIndexed { i, o -> LampRow(o, i in cur) { cur = if (i in cur) cur - i else cur + i } }
        Button("Gotovo", R.drawable.lc_check, primary = true) { open = false; onChange(cur); SetFocus.tick++ }
    }
}

@Composable
private fun LampRow(label: String, on: Boolean, onClick: () -> Unit) {
    Focusable(modifier = Modifier.fillMaxWidth().height(38.dp), onClick = onClick, shape = Rnd(10.dp), normal = Color.Transparent, focused = C.CardHi, zoom = 1f) { _ ->
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Lamp(on); T(label, 14.sp, if (on) C.Text else C.Muted, FontWeight.Medium, maxLines = 1)
        }
    }
}

/** Switch row: OK turns it on or off. */
@Composable
fun SetSwitch(title: String, sub: String? = null, on: Boolean, new: Boolean = false, onLong: (() -> Unit)? = null, onChange: (Boolean) -> Unit) {
    val id = "sw:$title"
    val fr = setFocusFr(id)
    var cur by remember(on) { mutableStateOf(on) }
    fun info(v: Boolean) = SetInfo.show(SetMeta.icon(title), tr(title), sub?.let { tr(it) } ?: SetMeta.desc(title), listOf(tr(if (v) "Uključeno" else "Isključeno")))
    var ask by remember { mutableStateOf(false) }
    // owner 30.11.: OK does not switch at once (that confused people) — it opens Uključeno / Isključeno with a ✓ on the current one
    Focusable(modifier = Modifier.arcItem().fillMaxWidth().heightIn(min = rotRowH()),
        // NEW DAWN (owner 29.12.): OK switches at once and the switch on the right shows it — no extra window
        onClick = { SetFocus.last = id; if (Nd.on) { cur = !cur; info(cur); onChange(cur) } else ask = true }, onMenu = onLong,
        onFocus = { SetFocus.last = id; info(cur) }, focusRequester = fr,
        shape = Rnd(if (Nd.on) 10.dp else 3.dp), normal = Color.Transparent, focused = if (Nd.on) Nd.GlassFill else Color.Transparent, focusBorderColor = if (Nd.on) Nd.GlassBorder else Color.White, zoom = 1f) { f ->
        Row(Modifier.fillMaxWidth().heightIn(min = rotRowH()).padding(start = if (Nd.on) 14.dp else ARC_ROW_START, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (Nd.on) { NdIconBadge(SetMeta.icon(title), LocalSetDims.current.icon * 1.25f); Spacer(Modifier.width(14.dp)) }
            SetName(title, f, Modifier.weight(1f), sub = sub)
            if (Nd.on) NdToggle(cur)
        }
    }
    if (ask) Popup(title, { ask = false; SetFocus.pending = true; SetFocus.tick++ }) {
        listOf(true, false).forEach { v ->
            OptionRow(if (v) "Uključeno" else "Isključeno", if (v == cur) R.drawable.lc_check else null, color = if (v == cur) C.Green else null) {
                ask = false; SetFocus.pending = true
                if (v != cur) { cur = v; info(v); onChange(v) }
                SetFocus.tick++
            }
        }
    }
}

/** Slider: the row shows the value; OK opens a small window where ◀ ▶ change it, OK or Back closes it.
 *  (◀ ▶ on the row itself move between rows, like everywhere else.) */
/** which slider popup is open: kept outside the row, so a page that redraws itself on every change (key(rev)) does not close it */
object SliderOpen { var id by mutableStateOf<String?>(null) }

@Composable
fun SetSlider(title: String, sub: String?, value: Int, min: Int, max: Int, step: Int, fmt: (Int) -> String = { "$it" }, onChange: (Int) -> Unit) {
    val open = SliderOpen.id == "sl:$title"
    var cur by remember(value) { mutableIntStateOf(value) }
    val id = "sl:$title"
    val fr = setFocusFr(id)
    @Composable
    fun Bar(v: Int, f: Boolean, h: androidx.compose.ui.unit.Dp) {
        Box(Modifier.fillMaxWidth().height(h).clip(Pill).background(if (f) Color(0x33000000) else C.Line)) {
            Box(Modifier.fillMaxWidth(((v - min).toFloat() / (max - min).coerceAtLeast(1)).coerceIn(0.02f, 1f)).fillMaxHeight().background(Silver.TextSoft))
        }
    }
    Focusable(modifier = Modifier.arcItem().fillMaxWidth().heightIn(min = rotRowH()),
        onClick = { SetFocus.last = id; SliderOpen.id = "sl:$title" }, onFocus = { SetFocus.last = id; SetInfo.show(SetMeta.icon(title), tr(title), sub?.let { tr(it) } ?: SetMeta.desc(title), listOf(fmt(cur))) }, focusRequester = fr,
        shape = Rnd(if (Nd.on) 10.dp else 3.dp), normal = Color.Transparent, focused = if (Nd.on) Nd.GlassFill else Color.Transparent, focusBorderColor = if (Nd.on) Nd.GlassBorder else Color.White, zoom = 1f) { f ->
        Row(Modifier.fillMaxWidth().heightIn(min = rotRowH()).padding(start = if (Nd.on) 14.dp else ARC_ROW_START, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (Nd.on) { NdIconBadge(SetMeta.icon(title), LocalSetDims.current.icon * 1.25f); Spacer(Modifier.width(14.dp)) }
            SetName(title, f, Modifier.weight(1f), sub = sub)
            if (Nd.on) T(fmt(cur), 16.sp, Nd.Soft)
        }
    }
    if (SetFocus.last == id) LaunchedEffect(cur) { SetInfo.show(SetMeta.icon(title), tr(title), sub?.let { tr(it) } ?: SetMeta.desc(title), listOf(fmt(cur))) }
    if (open) Popup(title, { SliderOpen.id = null; SetFocus.tick++ }, width = 520.dp) {
        val pfr = remember { FocusRequester() }
        Focusable(onClick = { SliderOpen.id = null; SetFocus.tick++ }, focusRequester = pfr, shape = Rnd(14.dp), normal = C.Card, focused = C.CardHi, zoom = 1f,
            modifier = Modifier.fillMaxWidth().height(96.dp).onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> { cur = (cur - step).coerceAtLeast(min); onChange(cur); true }
                    Key.DirectionRight -> { cur = (cur + step).coerceAtMost(max); onChange(cur); true }
                    else -> false
                }
            }) { _ ->
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("◀", 18.sp, C.Text); Spacer(Modifier.weight(1f))
                    T(fmt(cur), 26.sp, C.Text, FontWeight.ExtraBold)
                    Spacer(Modifier.weight(1f)); T("▶", 18.sp, C.Text)
                }
                Bar(cur, false, 8.dp)
            }
        }
        T("◀ ▶ mijenja · OK ili Nazad zatvara", 12.sp, C.Muted)
        LaunchedEffect(Unit) { pfr.tryFocus() }
    }
}



internal fun csv(k: String, def: String) = Prefs.str(k, def).split(',').filter { it.isNotBlank() }
private fun onOff(b: Boolean) = if (b) 0 else 1

/* ---------------------------------------------------------------- Phase A: shared New Dawn Settings components */

/** Row sizes (start values, tuned on the box): normal, and compact below about 540 dp of height. */
class SetDims(val row: Dp, val icon: Dp, val title: TextUnit, val sub: TextUnit, val gap: Dp, val pad: Dp)
val SetDimsNormal = SetDims(68.dp, 30.dp, 20.sp, 15.sp, 8.dp, 24.dp)
val SetDimsCompact = SetDims(58.dp, 26.dp, 18.sp, 14.sp, 6.dp, 20.dp)
val LocalSetDims = androidx.compose.runtime.compositionLocalOf { SetDimsNormal }

/** keeps the focused row fully visible with about half a row of air above and below (never clipped at an edge) */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
class SetBringSpec(private val marginPx: Float) : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val m = marginPx.coerceAtMost(((containerSize - size) / 2f).coerceAtLeast(0f))
        val end = offset + size
        return when {
            offset < m -> offset - m
            end > containerSize - m -> end - (containerSize - m)
            else -> 0f
        }
    }
}

/** one item of a [SetList]: a stable [key] (never an index alone) and its content, given its own focus requester */
class SetItem(val key: String, val content: @Composable (FocusRequester) -> Unit)

/**
 * The Settings list: as many complete rows as fit (no fixed count), focus-following scroll with a margin,
 * and the focused row and scroll position restored from [entry] when the page comes back.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SetList(entry: SetEntry, rows: List<SetItem>, modifier: Modifier = Modifier, takeFocus: Boolean = true) {
    val dims = LocalSetDims.current
    val state = remember(entry) { androidx.compose.foundation.lazy.LazyListState(entry.scrollIndex, entry.scrollOffset) }
    val frs = remember(entry) { HashMap<String, FocusRequester>() }
    fun fr(k: String) = frs.getOrPut(k) { FocusRequester() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val spec = remember(dims) { SetBringSpec(with(density) { dims.row.toPx() / 2f }) }
    // keep the place for when this page comes back
    LaunchedEffect(state) {
        androidx.compose.runtime.snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
            .collect { (i, o) -> entry.scrollIndex = i; entry.scrollOffset = o }
    }
    if (takeFocus) LaunchedEffect(entry, rows.size) {
        if (rows.isEmpty()) return@LaunchedEffect
        val k = entry.focus?.takeIf { f -> rows.any { it.key == f } } ?: rows.first().key
        val idx = rows.indexOfFirst { it.key == k }.coerceAtLeast(0)
        if (state.layoutInfo.visibleItemsInfo.none { it.index == idx }) runCatching { state.scrollToItem(idx) }
        delay(40)
        fr(k).tryFocus()
    }
    @Suppress("UNUSED_VARIABLE") val oldSpec = spec
    // ROTARY 2027: the same arc and the focused row always in the middle
    RotaryFrame(modifier, info = true) { pad ->
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), state = state,
            verticalArrangement = Arrangement.spacedBy(dims.gap), contentPadding = pad) {
            items(rows.size, key = { rows[it].key }) { i ->
                val it2 = rows[i]
                Box(Modifier.onFocusChanged { f -> if (f.hasFocus) entry.focus = it2.key }) { it2.content(fr(it2.key)) }
            }
        }
    }
}

/** A navigation row: monochrome icon, title, optional subtitle, optional value, chevron when it opens a page. */
@Composable
fun SetNavRow(title: String, sub: String? = null, icon: Int? = null, value: String? = null, chevron: Boolean = true,
              badge: Int = 0, focusRequester: FocusRequester? = null, info: List<String>? = null, onClick: () -> Unit) {
    val d = LocalSetDims.current
    Focusable(modifier = Modifier.arcItem().fillMaxWidth().heightIn(min = rotRowH()), onClick = onClick, focusRequester = focusRequester,
        onFocus = { SetInfo.show(icon, tr(title), sub?.let { tr(it) }, info ?: listOfNotNull(value)) },
        shape = Rnd(if (Nd.on) 10.dp else 3.dp), normal = Color.Transparent, focused = if (Nd.on) Nd.GlassFill else Color.Transparent, focusBorderColor = if (Nd.on) Nd.GlassBorder else Color.White, zoom = 1f) { f ->
        val fg = if (f) Color.White else C.Text
        if (Nd.on) {
            // owner 30.12.: like every settings row — soft icon square, the name, the value on the right, the arrow only when it opens something
            Row(Modifier.fillMaxWidth().heightIn(min = rotRowH()).padding(start = 14.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                NdIconBadge(icon ?: SetMeta.icon(title), d.icon * 1.25f); Spacer(Modifier.width(14.dp))
                SetName(title, f, Modifier.weight(1f), sub = sub)
                if (badge > 0) Box(Modifier.padding(end = 8.dp).size(20.dp).clip(CircleShape).background(C.Danger), contentAlignment = Alignment.Center) { T(badge.toString(), 11.sp, Color.White, FontWeight.Bold) }
                value?.takeIf { it.isNotBlank() }?.let { NdCutText(it, 16f, Nd.Soft, modifier = Modifier.widthIn(max = 260.dp)) }
                if (chevron) { Spacer(Modifier.width(8.dp)); Ico(R.drawable.lc_chevron_right, 16.dp, Nd.Dim) }
            }
            return@Focusable
        }
        Row(Modifier.fillMaxWidth().heightIn(min = rotRowH()).padding(start = ARC_ROW_START, end = 18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (icon != null) Ico(icon, d.icon, fg)
            SetName(title, f, Modifier.weight(1f))
            if (badge > 0) Box(Modifier.size(20.dp).clip(CircleShape).background(C.Danger), contentAlignment = Alignment.Center) {
                T(badge.toString(), 11.sp, Color.White, FontWeight.Bold)
            }
        }
    }
}

/** A short centred confirmation: focus starts on Odustani; Back cancels and returns focus to the row that opened it. */
@Composable
fun SetConfirm(title: String, message: String?, confirm: String, danger: Boolean = false, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val cancelFr = remember { FocusRequester() }
    Popup(title, onCancel) {
        if (message != null) T(message, 15.sp, C.Soft, maxLines = 4)
        Focusable(modifier = Modifier.fillMaxWidth().height(52.dp), onClick = onCancel, focusRequester = cancelFr, shape = Rnd(12.dp),
            normal = Color.Transparent, focused = Dawn.pill, zoom = 1f) { f ->
            Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Ico(R.drawable.lc_x, 18.dp, if (f) Dawn.onPill else C.Text); T("Odustani", 16.sp, if (f) Dawn.onPill else C.Text, FontWeight.SemiBold)
            }
        }
        Focusable(modifier = Modifier.fillMaxWidth().height(52.dp), onClick = onConfirm, shape = Rnd(12.dp),
            normal = Color.Transparent, focused = Dawn.pill, zoom = 1f) { f ->
            val c = if (f) Dawn.onPill else if (danger) C.Danger else C.Text
            Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Ico(if (danger) R.drawable.lc_trash_2 else R.drawable.lc_check, 18.dp, c); T(confirm, 16.sp, c, FontWeight.SemiBold)
            }
        }
    }
    LaunchedEffect(Unit) { delay(60); cancelFr.tryFocus() }
}

/** Two equal actions side by side (◀ ▶ between them); one under the other when the page is narrow. */
@Composable
fun SetActionPair(a: Pair<String, Int>, b: Pair<String, Int>, onA: () -> Unit, onB: () -> Unit, trailing: Int? = R.drawable.lc_refresh_cw) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val d = LocalSetDims.current
        val wide = maxWidth > 520.dp
        @Composable fun Act(t: Pair<String, Int>, on: () -> Unit, m: Modifier) =
            Focusable(modifier = m.height(d.row), onClick = on, shape = Rnd(14.dp), normal = C.Card, focused = Dawn.pill, zoom = 1f) { f ->
                val fg = if (f) Dawn.onPill else C.Text
                Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Ico(t.second, d.icon * 0.8f, fg)
                    T(t.first, d.sub, fg, FontWeight.SemiBold, maxLines = 2, modifier = Modifier.weight(1f))
                    if (trailing != null) Ico(trailing, 16.dp, fg)
                }
            }
        if (wide) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(d.gap)) {
            Act(a, onA, Modifier.weight(1f)); Act(b, onB, Modifier.weight(1f))
        } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(d.gap)) {
            Act(a, onA, Modifier.fillMaxWidth()); Act(b, onB, Modifier.fillMaxWidth())
        }
    }
}
