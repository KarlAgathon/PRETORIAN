@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.pretorian.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * NEW DAWN Settings (owner-approved mockups set_*.png, 30.12.2026): the categories stay on the left; the right side shows
 * an overview of the focused category. OK or ▶ goes into the category: tabs on top (◀ ▶ switch, the page below is
 * replaced in place), ▲ ▼ move through the page, Back returns to the category list. Only real data is shown; what the
 * app does not know is "—". The old NAVY SKY Settings are untouched (this file is used only when [Nd.on]).
 */
object NdSet {
    /** the focused category on the left */
    var cat by mutableStateOf<String?>(null)
    /** true while the focus is inside a category (tabs and page on the right) */
    var inside by mutableStateOf(false)
    /** the open tab of every category */
    private val tabs = HashMap<String, Int>()
    var tabRev by mutableIntStateOf(0)
    fun tab(cat: String) = tabs[cat] ?: 0
    fun setTab(cat: String, i: Int) { if (tabs[cat] != i) { tabs[cat] = i; tabRev++ } }
    /** bumped to bring the focus back to the tabs (after a page below closes) */
    var focusTick by mutableIntStateOf(0)

    /** the categories drawn with tabs (the others still open their old pages) */
    val TABBED: Map<String, List<String>> = mapOf(
        "sources" to listOf("Playliste", "EPG", "Grupe i kanali"),
        "playback" to listOf("Plejer", "Titlovi", "Zvuk", "Zaštita od zamrzavanja"),
        "privacy" to listOf("Pregled", "Zaključano", "Vrijeme gledanja", "PIN"),
        "appearance" to listOf("Jezik", "Izgled", "Brzina"),
        "home" to listOf("Početna", "Mreža"),
        "notify" to listOf("Podsjetnici", "Obavještenja"),
        "search" to emptyList(),
        "system" to listOf("Pregled", "Ažuriranje", "Statistika", "Dijagnostika", "Backup"),
    )

    /** a page asked for by name (search, bell, a button elsewhere) → its category and tab, or null to open the old page */
    fun route(page: String): Pair<String, Int>? {
        val r = when (page) {
            "system" -> "system" to 0
            "update" -> "system" to 1
            "usage" -> "system" to 2
            "diagnostics" -> "system" to 3
            "backup" -> "system" to 4
            "sources", "playlists" -> "sources" to 0
            "pldetail" -> { NdPlMem.sel = PlEdit.id; "sources" to 0 }
            "epg", "plepg" -> "sources" to 1
            "groups" -> "sources" to 2
            "playback", "player" -> "playback" to 0
            "privacy", "parental" -> "privacy" to 0
            "pin" -> "privacy" to 3
            "appearance", "language" -> "appearance" to 0
            "look" -> "appearance" to 1
            "home", "general" -> "home" to 0
            "notify", "reminders" -> "notify" to 0
            "notifications" -> "notify" to 1
            else -> null
        } ?: return null
        return r.takeIf { it.first in TABBED }
    }

    /** opens [page] inside its category; false when that page is not part of a tabbed category */
    fun open(ses: SetSession, page: String): Boolean {
        if (!Nd.on) return false
        val (c, t) = route(page) ?: return false
        ses.openPath(SettingsTree.ROOT, false)
        cat = c; setTab(c, t); inside = true; focusTick++
        return true
    }

    fun reset() { inside = false; NdParMem.open = false }
}

/** title, icon and the short grey value of each category on the left */
private class NdCatRow(val id: String, val title: String, val icon: Int)

private val ND_CATS = listOf(
    NdCatRow("sources", "Playliste i EPG", R.drawable.lc_list),
    NdCatRow("playback", "Reprodukcija", R.drawable.lc_play),
    NdCatRow("appearance", "Izgled i jezik", R.drawable.lc_languages),
    NdCatRow("home", "Početna i mreža", R.drawable.lc_wifi),
    NdCatRow("privacy", "Roditeljska kontrola", R.drawable.lc_shield_check),
    NdCatRow("sportscenter", "Sport", R.drawable.lc_trophy),
    NdCatRow("notify", "Obavještenja", R.drawable.lc_bell),
    NdCatRow("system", "Sistem i održavanje", R.drawable.lc_settings),
)

/** the short value on the right of a category row (real state only; null when there is nothing short to say) */
@Composable
private fun ndCatValue(id: String): String? {
    val ctx = LocalContext.current
    return when (id) {
        "sources" -> remember(NdSet.inside) { Store.actives(ctx).size }.let { n -> if (n == 0) tr("nijedna aktivna") else trf("aktivne: %s", n) }
        "playback" -> Prefs.subLangs.split(',').firstOrNull { it.isNotBlank() }?.let { trf("Titlovi %s", it.uppercase()) }
        "appearance" -> Langs.of(if (Look.lang == "sr" && Look.latin) "sr-Latn" else Look.lang)?.native  // i18n-ignore
        "home" -> remember { Traffic.network(ctx) }
        "privacy" -> tr(if (Parental.active) "Uključena" else "Isključena")
        "notify" -> Reminders.all().count { !it.fired && it.start > System.currentTimeMillis() }.takeIf { it > 0 }?.let { trf("podsjetnika: %s", it) }
        "system" -> Updater.available?.let { trf("nova verzija %s", it.name) } ?: BuildInfo.VERSION
        else -> null
    }
}

/** everything a tab needs from the Settings screen */
class NdSetCtl(val nav: Nav, val ses: SetSession, val cat: String) {
    /** opens an old Settings page on top (Back returns here) */
    fun push(page: String) { ses.push(page) }
    fun tab(i: Int) { NdSet.setTab(cat, i); NdSet.focusTick++ }
}

/** the Settings root in NEW DAWN */
@Composable
fun NdSettingsRoot(nav: Nav, ses: SetSession, e: SetEntry) {
    val rowFrs = remember { ND_CATS.associate { it.id to FocusRequester() } + ("search" to FocusRequester()) }
    if (NdSet.cat == null) NdSet.cat = SettingsNav.last?.takeIf { s -> ND_CATS.any { it.id == s } } ?: ND_CATS.first().id
    val cat = NdSet.cat ?: ND_CATS.first().id
    val inside = NdSet.inside && cat in NdSet.TABBED
    fun open(id: String) {
        NdSet.cat = id
        if (id in NdSet.TABBED) { NdSet.inside = true; NdSet.focusTick++ }
        else { SettingsNav.last = id; ses.push(SettingsTree.pathTo(id).last()) }
    }
    androidx.activity.compose.BackHandler(enabled = inside) { NdSet.inside = false }
    LaunchedEffect(inside) {
        val crumbTitle = ND_CATS.firstOrNull { it.id == cat }?.title ?: if (cat == "search") "Traži postavku" else ""  // i18n-ignore
        Dawn.crumb = if (inside) tr(crumbTitle) else ""
        if (!inside) { kotlinx.coroutines.delay(60); rowFrs[cat]?.tryFocus() }
    }
    CompositionLocalProviderIcon {
        Row(Modifier.fillMaxSize().padding(start = 4.dp, end = 18.dp)) {
            // ---- the categories (never focusable while the page on the right has the focus)
            // owner 30.12.2026: an opened category takes the whole screen (the list on the left hides); Back brings the list again
            if (!inside) Column(Modifier.width(330.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                // owner-approved set_search: the search opens on the right, results while typing
                NdRow(tr("Traži postavku"), caps = true, height = 46.dp, focusRequester = rowFrs["search"],
                    lead = { NdIconBadge(R.drawable.lc_search, 30.dp) },
                    modifier = Modifier
                        .then(if (cat == "search" && inside) Modifier.clip(Rnd(10.dp)).border(1.dp, Color.White.copy(alpha = .45f), Rnd(10.dp)).background(Nd.GlassFill2) else Modifier)
                        .focusProperties { canFocus = !inside }
                        .onPreviewKeyEvent { k -> if (k.key == Key.DirectionRight) { if (k.type == KeyEventType.KeyDown) open("search"); true } else false },
                    onFocus = { NdSet.cat = "search"; e.focus = SettingsTree.SEARCH_ROW }) { open("search") }
                ND_CATS.forEach { c ->
                    val on = c.id == cat
                    NdRow(tr(c.title), caps = true, height = 46.dp, focusRequester = rowFrs[c.id],
                        value = ndCatValue(c.id),
                        lead = { NdIconBadge(c.icon, 30.dp) },
                        trailing = { if (c.id == "system" && Updater.available != null) Box(Modifier.size(8.dp).clip(CircleShape).background(Nd.Red)) },
                        modifier = Modifier
                            .then(if (on && inside) Modifier.clip(Rnd(10.dp)).border(1.dp, Color.White.copy(alpha = .45f), Rnd(10.dp)).background(Nd.GlassFill2) else Modifier)
                            .focusProperties { canFocus = !inside }
                            .onPreviewKeyEvent { k ->
                                if (k.key == Key.DirectionRight && c.id in NdSet.TABBED) { if (k.type == KeyEventType.KeyDown) open(c.id); true } else false
                            },
                        onFocus = { NdSet.cat = c.id; e.focus = SettingsTree.rowKey(c.id); SettingsNav.last = c.id }) { open(c.id) }
                }
            }
            if (!inside) Spacer(Modifier.width(36.dp)) else Spacer(Modifier.width(14.dp))
            // the hint has its own line under the page (it never lies over the cards)
            Column(Modifier.weight(1f).fillMaxHeight()) {
                val ctl = remember(cat) { NdSetCtl(nav, ses, cat) }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    if (inside) NdTabbed(ctl)
                    else NdCatPreview(cat)
                }
                T(if (inside) tr("◀ ▶ kartice · ▲ ▼ pomjeri stranicu · Nazad · lista") else tr("OK · otvori · ▶ kartice desno · Nazad · početna"),
                    12.sp, Nd.Dim, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
            }
        }
    }
}

@Composable
private fun CompositionLocalProviderIcon(content: @Composable () -> Unit) {
    // owner 30.12.2026 (real TV photo, "pogledaj font proporcije"): the Settings pages were drawn at the big NEW DAWN scale,
    // so tiles, buttons and cards were cut ("…"). Settings is drawn 28 % smaller as a whole (text and boxes together, the
    // proportions of the approved mockups) and never grows with the system font size beyond the design.
    val d = androidx.compose.ui.platform.LocalDensity.current
    val small = remember(d) { androidx.compose.ui.unit.Density(d.density * .72f, d.fontScale.coerceAtMost(1f)) }
    androidx.compose.runtime.CompositionLocalProvider(LocalNdIconBadge provides true, androidx.compose.ui.platform.LocalDensity provides small, content = content)
}

/** the right side while a category is only focused: its overview, nothing focusable */
@Composable
private fun NdCatPreview(cat: String) {
    Column(Modifier.fillMaxSize().padding(top = 6.dp, bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val c = ND_CATS.firstOrNull { it.id == cat }
        when (cat) {
            "search" -> {
                NdCatHead(tr("Traži postavku"), tr("Pronađi bilo koju postavku po imenu"))
                NdSearchPreview()
            }
            "system" -> {
                NdCatHead(tr(c?.title ?: ""), tr("Stanje aplikacije na prvi pogled. OK otvara detalje."))
                NdSystemOverview(null)
            }
            "sources" -> {
                NdCatHead(tr(c?.title ?: ""), tr("Dodaj, uredi, osvježi, EPG"))
                NdSourcesPreview()
            }
            "notify" -> {
                NdCatHead(tr(c?.title ?: ""), tr("Emisije i utakmice"))
                NdNotifyPreview()
            }
            "home" -> {
                NdCatHead(tr(c?.title ?: ""), tr("Pokretanje s boxom, rad u pozadini, mreža"))
                NdHomePreview()
            }
            "appearance" -> {
                NdCatHead(tr(c?.title ?: ""), tr("Jezik, veličina teksta, Lite / Full"))
                NdLookPreview()
            }
            "privacy" -> {
                NdCatHead(tr(c?.title ?: ""), tr("PIN i skrivene kategorije"))
                NdPrivacyPreview()
            }
            "playback" -> {
                NdCatHead(tr(c?.title ?: ""), tr("Plejer, titlovi, zvuk, stream"))
                NdPlaybackPreview()
            }
            else -> {
                val sub = when (cat) {
                    "sources" -> "Dodaj, uredi, osvježi, EPG"
                    "playback" -> "Plejer, titlovi, zvuk, stream"
                    "appearance" -> "Jezik, veličina teksta, Lite / Full"
                    "home" -> "Pokretanje s boxom, rad u pozadini, mreža"
                    "privacy" -> "PIN i skrivene kategorije"
                    "sportscenter" -> "Sportovi, timovi, takmičenja i obavještenja"
                    else -> "Emisije i utakmice"
                }
                NdCatHead(tr(c?.title ?: ""), tr(sub))
            }
        }
    }
}

@Composable
fun NdCatHead(title: String, sub: String?) {
    Column(Modifier.padding(bottom = 4.dp)) {
        NdCutText(title.uppercase(), 26f, Nd.Text, FontWeight.SemiBold, spacing = .03f)
        if (sub != null) T(sub, 15.sp, Nd.Soft, maxLines = 2)
    }
}

/** inside a category: the tabs and the page of the chosen tab */
@Composable
private fun NdTabbed(ctl: NdSetCtl) {
    val names = NdSet.TABBED[ctl.cat] ?: return
    @Suppress("UNUSED_VARIABLE") val tr0 = NdSet.tabRev
    val cur = NdSet.tab(ctl.cat).coerceIn(0, maxOf(0, names.lastIndex))
    val frs = remember(ctl.cat) { List(names.size) { FocusRequester() } }
    LaunchedEffect(NdSet.focusTick, ctl.cat) { frs.getOrNull(cur)?.tryFocus() }
    // owner 30.12.2026: ◀ at the left edge of the page goes back to the list (not only the Back key)
    Column(Modifier.fillMaxSize().focusProperties { exit = { dir -> if (dir == androidx.compose.ui.focus.FocusDirection.Left) NdSet.inside = false; FocusRequester.Cancel } }.focusGroup()) {
        if (names.isNotEmpty()) Row(Modifier.padding(top = 4.dp, bottom = 12.dp).focusProperties { enter = { frs.getOrNull(NdSet.tab(ctl.cat)) ?: FocusRequester.Default } }.focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            names.forEachIndexed { i, n ->
                val sel = i == cur
                Focusable(onClick = { NdSet.setTab(ctl.cat, i) }, onFocus = { NdSet.setTab(ctl.cat, i) }, focusRequester = frs[i],
                    shape = Rnd(10.dp), zoom = 1f, normal = if (sel) Color(0x26FFFFFF) else Color(0x14FFFFFF), focused = Color(0x33FFFFFF),
                    focusBorderColor = Color.White, borderColor = if (sel) Color.White.copy(alpha = .55f) else Color.White.copy(alpha = .14f),
                    modifier = Modifier.height(38.dp).onPreviewKeyEvent { k ->
                        if (i == 0 && k.key == Key.DirectionLeft) { if (k.type == KeyEventType.KeyDown) NdSet.inside = false; true } else false
                    }) { _ ->
                    T(tr(n).uppercase(), 13.sp, Nd.Text, FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center).padding(horizontal = 16.dp))
                }
            }
        }
        // the page of the tab: replaced in place, scrolls with the focus
        androidx.compose.runtime.key(ctl.cat, cur) {
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 30.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (ctl.cat) {
                    "system" -> NdSystemTab(cur, ctl)
                    "sources" -> NdSourcesTab(cur, ctl)
                    "playback" -> NdPlaybackTab(cur, ctl)
                    "privacy" -> NdPrivacyTab(cur, ctl)
                    "appearance" -> NdLookTab(cur, ctl)
                    "home" -> NdHomeTab(cur, ctl)
                    "notify" -> NdNotifyTab(cur, ctl)
                    "search" -> NdSettingsSearch(ctl)
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ shared pieces of the NEW DAWN Settings pages */

/** a dark glass card with a small grey caption; focusable when it has nothing focusable inside (so ▲ ▼ can reach it) */
@Composable
fun NdCard(title: String?, modifier: Modifier = Modifier, focusable: Boolean = false, onClick: (() -> Unit)? = null,
           pad: Dp = 18.dp, content: @Composable ColumnScope.() -> Unit) {
    val inner: @Composable (Boolean) -> Unit = { _ ->
        Column(Modifier.fillMaxWidth().padding(pad), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (title != null) T(title.uppercase(), 12.sp, Nd.Dim, FontWeight.SemiBold, maxLines = 1)
            content()
        }
    }
    if (focusable || onClick != null) Focusable(onClick = { onClick?.invoke() }, shape = Rnd(14.dp), zoom = 1f, normal = Nd.Panel, focused = Color(0xCC1A1F29),
        focusBorderColor = Color.White.copy(alpha = .8f), borderColor = Nd.PanelBorder, modifier = modifier) { f -> inner(f) }
    else Box(modifier.ndPanel(14.dp)) { inner(false) }
}

/** a row of cards with equal or given widths */
@Composable
fun NdCardRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top, content = content)

/** label … value on one line, with a thin line under it (not focusable) */
@Composable
fun NdKv(label: String, value: String?, valueColor: Color = Nd.Soft, tag: Color? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        T(label, 15.sp, Nd.Text, maxLines = 1, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        if (tag != null && value != null) NdTag(value, tag) else T(value ?: "—", 14.sp, valueColor, maxLines = 1)
    }
}

/** a small coloured label (green = works / on, yellow = soon / warning, red = broken / expired) */
@Composable
fun NdTag(text: String, color: Color) {
    Box(Modifier.clip(Rnd(6.dp)).background(color.copy(alpha = .18f)).border(1.dp, color.copy(alpha = .45f), Rnd(6.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) {
        T(text, 12.sp, color.copy(alpha = 1f).let { if (it == Nd.Green) Color(0xFF7EE2A0) else it }, FontWeight.SemiBold, maxLines = 1)
    }
}

/** the big number of a card */
@Composable
fun NdBig(text: String, color: Color = Nd.Text, size: Int = 30) = T(text, size.sp, color, FontWeight.Bold, maxLines = 1)

/** a glass button; [primary] = the green main action */
@Composable
fun NdBtn(text: String, icon: Int? = null, primary: Boolean = false, danger: Boolean = false, enabled: Boolean = true,
          focusRequester: FocusRequester? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg = if (primary) Color(0xFF2FA36B) else Color(0x1FFFFFFF)
    Focusable(onClick = { if (enabled) onClick() }, focusRequester = focusRequester, shape = Rnd(10.dp), zoom = 1f, normal = bg,
        focused = if (primary) Color(0xFF38B97A) else Color(0x40FFFFFF), focusBorderColor = Color.White, borderColor = Color.White.copy(alpha = .16f),
        modifier = modifier.height(44.dp)) { _ ->
        Row(Modifier.align(Alignment.Center).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val fg = when { !enabled -> Nd.Faint; danger -> Nd.RedSoft; else -> Nd.Text }
            if (icon != null) Ico(icon, 17.dp, fg)
            T(text, 15.sp, fg, FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** period chips: 7 dana · 30 dana · Sve (stored period numbers of Stats: 1, 2, 3) */
@Composable
fun NdPeriodChips(period: Int, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(1 to "7 dana", 2 to "30 dana", 3 to "Sve").forEach { (p, l) ->
            val on = p == period
            Focusable(onClick = { onPick(p) }, shape = Rnd(8.dp), zoom = 1f, normal = if (on) Color(0x405E8FD8) else Color.Transparent,
                focused = Color(0x33FFFFFF), focusBorderColor = Color.White, modifier = Modifier.height(32.dp)) { _ ->
                T(tr(l), 14.sp, if (on) Nd.Text else Nd.Soft, if (on) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.align(Alignment.Center).padding(horizontal = 12.dp))
            }
        }
    }
}

/** a thin horizontal bar (share of a whole) */
@Composable
fun NdBar(f: Float, color: Color, modifier: Modifier = Modifier, h: Dp = 6.dp) {
    Box(modifier.height(h).clip(Rnd(h)).background(Color(0x26FFFFFF))) {
        Box(Modifier.fillMaxWidth(f.coerceIn(0f, 1f)).fillMaxHeight().clip(Rnd(h)).background(color))
    }
}

/** the colours of the charts (TV, films, series) */
object NdChart {
    val Tv = Color(0xFF58A6FF)
    val Mov = Color(0xFF8B6CF6)
    val Ser = Color(0xFF34C38F)
    val Warn = Color(0xFFE5A54B)
}

@Composable
fun NdLegend(items: List<Pair<Color, String>>) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        items.forEach { (c, l) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(9.dp).clip(Rnd(2.dp)).background(c)); T(l, 13.sp, Nd.Soft, maxLines = 1)
            }
        }
    }
}

/** "nothing yet" inside a card */
@Composable
fun NdEmpty(text: String) = T(text, 14.sp, Nd.Dim, maxLines = 3)

/** a wide row inside a card that can be chosen (value on the right) */
@Composable
fun NdPick(label: String, value: String?, icon: Int? = null, valueColor: Color = Nd.Dim, focusRequester: FocusRequester? = null,
           onLong: (() -> Unit)? = null, onClick: () -> Unit) =
    NdRow(label, icon, value = value, valueColor = valueColor, height = 42.dp, focusRequester = focusRequester, onLong = onLong, onClick = onClick)

/** a row that opens another page (name, a short line under it, ›) */
@Composable
fun NdLink(label: String, sub: String?, icon: Int? = null, onClick: () -> Unit) =
    NdRow(label, icon, sub = sub, chevron = true, onClick = onClick)

/** a wide switch row inside a card */
@Composable
fun NdSwitch(label: String, on: Boolean, sub: String? = null, onChange: (Boolean) -> Unit) =
    NdRow(label, sub = sub, toggle = on, height = if (sub != null) 52.dp else 42.dp) { onChange(!on) }

/** a choice from a short list: the NEW DAWN menu with the chosen one marked */
@Composable
fun NdChoice(title: String, options: List<String>, selected: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    NdActionMenu(title, options.mapIndexed { i, o -> NdAction(if (i == selected) R.drawable.lc_circle_check else R.drawable.lc_circle, tr(o)) { onPick(i) } },
        focus = selected.coerceAtLeast(0)) { onDismiss() }
}

/** whole days between two times in the local calendar */
fun ndDaysBetween(a: Long, b: Long): Int {
    val tz = java.util.TimeZone.getDefault(); val day = 86_400_000L
    return ((b + tz.getOffset(b)) / day - (a + tz.getOffset(a)) / day).toInt()
}

/** "danas 09:12", "jučer 21:10", "28.12. 09:05" */
fun ndWhen(t: Long): String {
    if (t <= 0) return "—"
    val d = ndDaysBetween(t, System.currentTimeMillis())
    val hm = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(t))  // i18n-ignore
    return when (d) {
        0 -> trf("danas %s", hm)
        1 -> trf("jučer %s", hm)
        else -> java.text.SimpleDateFormat("dd.MM. HH:mm", java.util.Locale.getDefault()).format(java.util.Date(t))  // i18n-ignore
    }
}
