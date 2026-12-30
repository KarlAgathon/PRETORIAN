package com.pretorian.tv

import androidx.compose.ui.input.key.type

import androidx.compose.ui.input.key.key

import androidx.compose.ui.input.key.KeyEventType

import androidx.compose.ui.input.key.Key

import androidx.compose.ui.input.key.onPreviewKeyEvent

import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** which photo each section shows behind its lists */
fun ndBgOf(top: Screen): Int = when (top) {
    Screen.Tv, Screen.Catchup, Screen.NowOn -> R.drawable.nd_bg_tv_studio
    Screen.Movies, is Screen.MovieDetail -> R.drawable.nd_bg_movies
    Screen.Series, is Screen.SeriesDetail -> R.drawable.nd_bg_series
    Screen.Search -> R.drawable.nd_bg_search
    Screen.Sports, Screen.Standings -> R.drawable.nd_bg_set_stadium
    Screen.AddPlaylist -> R.drawable.nd_bg_onb_remote
    Screen.Settings -> R.drawable.nd_bg_set_remote
    else -> R.drawable.nd_bg_home
}

private fun ndCrumbOf(top: Screen): String = when (top) {
    Screen.Tv -> "TV"; Screen.Movies, is Screen.MovieDetail -> "Filmovi"; Screen.Series, is Screen.SeriesDetail -> "Serije"
    Screen.Catchup -> "Arhiva"; Screen.NowOn -> "Sada na TV-u"; Screen.Sports -> "Sport"; Screen.Standings -> "Tabele"
    Screen.Search -> "Pretraga"; Screen.Settings -> "Postavke"; Screen.AddPlaylist -> "Podešavanje"
    else -> ""
}

/**
 * NEW DAWN shell: Home draws itself; every other section gets its photo, the header (logo | path … bell, clock) and
 * the toast. Sections that draw their own full-screen picture (film / series details, Sport) are left alone.
 */
@Composable
fun NdShell(top: Screen, nav: Nav, content: @Composable () -> Unit) {
    val bg = NdBgOverride.res?.takeIf { top == Screen.Settings } ?: ndBgOf(top)
    // owner 29.12.2026 (first look on the TV): everything about 22 % bigger by default, so it fills the screen better
    val d = androidx.compose.ui.platform.LocalDensity.current
    val big = remember(d) { androidx.compose.ui.unit.Density(d.density * ND_SCALE, d.fontScale) }
    CompositionLocalProvider(LocalNdBg provides bg, androidx.compose.ui.platform.LocalDensity provides big) {
        Box(Modifier.fillMaxSize().background(Nd.Ink)) {
            when {
                top == Screen.Home -> NdHome(nav)
                top is Screen.MovieDetail || top is Screen.SeriesDetail -> CompositionLocalProvider(LocalNdListScale provides .82f) { content() }  // owner 30.12.2026: smaller, nothing cut
                top == Screen.Sports -> content()
                // the first run draws its own full screen (no header yet)
                top == Screen.AddPlaylist && Store.playlists(LocalContext.current).isEmpty() && Welcome.tab < 0 -> content()
                else -> {
                    NdBackground(bg)
                    Column(Modifier.fillMaxSize()) {
                        NdHeader(tr(ndCrumbOf(top)).let { if (Dawn.crumb.isNotEmpty()) "$it  ›  ${Dawn.crumb}" else it })
                        // owner 30.12.2026 (photo Movies: "a smaller font, more proportional"): every list inside is 14 % smaller
                        Box(Modifier.weight(1f).fillMaxWidth().padding(start = 8.dp, end = 10.dp, top = 8.dp, bottom = 12.dp)) {
                            CompositionLocalProvider(LocalNdListScale provides .86f) { content() } }
                    }
                }
            }
            NdToastHost()
            if (NdBellPanel.open) NdNoteCenter(nav) { NdBellPanel.open = false }
        }
    }
}

private class NdHomeItem(val screen: Screen, val icon: Int, val label: String, val desc: String, val badge: Int = 0)

/**
 * NEW DAWN Home (approved): six items on the left, the photo of the TV cabinet behind; moving only shows the title and
 * description on the right — nothing opens or loads until OK. UP from the first item reaches the top bar
 * (active playlist with its days, bell). OK on the days opens that playlist's options.
 */
@Composable
fun NdHome(nav: Nav) {
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val hv = NdHomeItems.rev
    val items = remember(NdHomeItems.rev) { NdHomeItems.visible().map { k ->
        when (k) {
            "tv" -> NdHomeItem(Screen.Tv, R.drawable.lc_tv, "TV", "Kanali uživo, programski vodič i arhiva.")
            "movies" -> NdHomeItem(Screen.Movies, R.drawable.lc_film, "Filmovi", "Filmovi iz tvoje liste, u kinima i po streaming servisima.", NewContent.count("vod"))
            "series" -> NdHomeItem(Screen.Series, R.drawable.lc_layers, "Serije", "Serije, sezone i nove epizode koje pratiš.", NewContent.count("series") + Follow.fresh().size)
            "sport" -> NdHomeItem(Screen.Sports, R.drawable.lc_trophy, "Sport", "Utakmice uživo, tvoji timovi i gdje ih gledati.")
            "search" -> NdHomeItem(Screen.Search, R.drawable.lc_search, "Pretraga", "Kanali, filmovi, serije, sport i postavke na jednom mjestu.")
            else -> NdHomeItem(Screen.Settings, R.drawable.lc_settings, "Postavke", "Liste, reprodukcija, izgled, roditeljska kontrola i sistem.", if (Updater.available != null) 1 else 0)
        }
    } }
    var recentAsk by remember { mutableStateOf(false) }
    @Suppress("UNUSED_VARIABLE") val rr = Recent.rev
    if (recentAsk) NdActionMenu(tr("Obrisati Nedavno gledano?"), listOf(
        NdAction(R.drawable.lc_x, tr("Odustani")) { recentAsk = false },
        NdAction(R.drawable.lc_trash_2, tr("Obriši historiju")) { Recent.clear(); clearPlayerChannelHistory(); recentAsk = false; Nd.say(tr("Nedavno gledano je obrisano")) },
    ), focus = 0) { recentAsk = false }
    var sel by remember { mutableStateOf((if (NdHomeMem.sel < 0) items.indexOfFirst { it.screen == Screen.Tv }.coerceAtLeast(0) else NdHomeMem.sel).coerceIn(0, items.lastIndex)) }
    val first = remember { FocusRequester() }
    val frs = remember(items.size) { List(items.size) { FocusRequester() } }
    LaunchedEffect(Unit) { (frs.getOrNull(sel) ?: first).tryFocus() }
    val now = System.currentTimeMillis()
    Box(Modifier.fillMaxSize()) {
        NdBackground(R.drawable.nd_bg_home, veil = 0.9f)
        Column(Modifier.fillMaxSize()) {
            NdHeader("", extra = {
                Store.actives(ctx).firstOrNull()?.let { p -> NdPlaylistBadge(p, now) { PlEdit.id = p.id; SettingsNav.section = "pldetail"; nav.root(Screen.Settings) }; Spacer(Modifier.width(14.dp)) }
            })
            // owner 29.12.: Home list right at the left edge, rows close together, a slim focus bar — all six rows
            // (Settings too) always fit on the TV; the column scrolls if the text size is raised
            // owner 30.12.2026 (approved mockup): the list at the left edge like the TV groups, a clear gap, the explanation
            // further right; everything in CAPITALS; Settings apart under a thin line; a green line with one useful fact
            Row(Modifier.fillMaxSize().padding(start = 8.dp, end = 40.dp)) {
                Column(Modifier.fillMaxWidth(.36f).widthIn(max = 300.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
                    items.forEachIndexed { i, it ->
                        if (it.screen == Screen.Settings && i > 0) Box(Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 10.dp).fillMaxWidth().height(1.dp).background(Color(0x2EFFFFFF)))
                        // owner 30.12.2026: on TV — RIGHT plays the last watched channel at once, holding OK empties Nedavno gledano
                        val isTv = it.screen == Screen.Tv
                        NdRow(tr(it.label), it.icon, height = 48.dp, focusRequester = frs[i], caps = true,
                            onFocus = { sel = i; NdHomeMem.sel = i },
                            onLong = if (isTv) ({ if (Recent.list().isNotEmpty()) recentAsk = true }) else null,
                            modifier = if (!isTv) Modifier else Modifier.onPreviewKeyEvent { e ->
                                if (e.key != Key.DirectionRight) return@onPreviewKeyEvent false
                                val r = Recent.list(); if (r.isEmpty()) return@onPreviewKeyEvent false
                                if (e.type == KeyEventType.KeyDown) { playChannels(nav, r.map { x -> x.ch }, 0) }
                                true
                            },
                            trailing = { if (it.badge > 0) Box(Modifier.size(22.dp).clip(CircleShape).background(Nd.Red), contentAlignment = Alignment.Center) {
                                T(if (it.badge > 99) "99" else it.badge.toString(), 11.sp, Nd.Text, FontWeight.SemiBold) } }) {
                            if (it.screen == Screen.Search) { SearchSession.reset(); SearchOnly.only = null; SearchMem.q = "" }
                            Dawn.last = it.screen; nav.root(it.screen)
                        }
                        Spacer(Modifier.height(3.dp))
                    }
                }
                Spacer(Modifier.width(150.dp))
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                    items.getOrNull(sel)?.let {
                        Box(Modifier.size(56.dp).clip(Rnd(14.dp)).background(Color(0x26FFFFFF)), contentAlignment = Alignment.Center) { NdIcon(it.icon, 30.dp, Nd.Text) }
                        Spacer(Modifier.height(14.dp))
                        NdCutText(tr(it.label).uppercase(), 30f, Nd.Text, FontWeight.SemiBold, spacing = .04f)
                        ndHomeFact(it.screen)?.let { f ->
                            Spacer(Modifier.height(10.dp))
                            Box(Modifier.clip(Rnd(8.dp)).background(Color(0x4034B27B)).border(1.dp, Color(0x9934B27B), Rnd(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                                T(f, 14.sp, Nd.Text, FontWeight.SemiBold, maxLines = 1) }
                            if (it.screen == Screen.Tv) T(tr("► pusti odmah  ·  Drži OK: obriši historiju"), 13.sp, Nd.Dim, modifier = Modifier.padding(top = 6.dp))
                        }
                        Spacer(Modifier.height(10.dp))
                        T(tr(it.desc), 16.sp, Nd.Soft, maxLines = 3, modifier = Modifier.widthIn(max = 340.dp))
                        Spacer(Modifier.height(18.dp))
                        Box(Modifier.clip(Rnd(8.dp)).background(Color(0x33FFFFFF)).padding(horizontal = 10.dp, vertical = 4.dp)) { T(tr("OK · Otvori"), 13.sp, Nd.Text, FontWeight.SemiBold) }
                    }
                }
            }
        }
    }
}

/** the green line on Home: one useful fact for the focused row, or nothing (owner 30.12.2026) */
@Composable
private fun ndHomeFact(screen: Screen): String? {
    @Suppress("UNUSED_VARIABLE") val r = Recent.rev
    return when (screen) {
        Screen.Tv -> Recent.list().firstOrNull()?.ch?.name?.let { trf("Zadnje gledano: %s", it) }
        Screen.Movies -> NewContent.count("vod").takeIf { it > 0 }?.let { trf("+%s novih filmova", it) }
        Screen.Series -> Follow.fresh().size.takeIf { it > 0 }?.let { trf("%s novih epizoda serija koje pratiš", it) }
            ?: NewContent.count("series").takeIf { it > 0 }?.let { trf("+%s novih serija", it) }
        Screen.Settings -> Updater.available?.let { trf("Nova verzija dostupna: %s", it.name) }
        else -> null
    }
}

/** -1 = the app was just started: owner 30.12.2026 — every start the focus is on TV (Search stays on top) */
object NdHomeMem { var sel = -1 }

/** Settings › Početna i navigacija › Stavke na Početnoj: Films, Series, Sport and Search can be hidden; TV and Settings always stay */
object NdHomeItems {
    // owner 30.12.2026: Search first, then TV, Movies, Series, Sport, Settings
    val ALL = listOf("search", "tv", "movies", "series", "sport", "settings")
    var rev by androidx.compose.runtime.mutableIntStateOf(0)
    fun order(): List<String> {
        // once: a saved order from before also gets Search on top
        if (!Prefs.bool("nd_home_search1")) {
            val o = Prefs.str("nd_home_order").split(',').filter { it in ALL }
            if (o.isNotEmpty()) Prefs.put("nd_home_order", (listOf("search") + o.filter { it != "search" }).joinToString(","))
            Prefs.put("nd_home_search1", true)
        }
        return Prefs.str("nd_home_order").split(',').filter { it in ALL }.let { o -> o + ALL.filter { it !in o } }
    }
    fun hidden(k: String) = k !in setOf("tv", "settings") && Prefs.bool("nd_home_hide_$k")
    fun visible() = order().filter { !hidden(it) }
    fun setHidden(k: String, h: Boolean) { if (k in setOf("tv", "settings")) return; Prefs.put("nd_home_hide_$k", h); rev++ }
    fun move(k: String, d: Int) {
        val o = order().toMutableList(); val i = o.indexOf(k); val j = i + d
        if (i < 0 || j !in o.indices) return
        o.removeAt(i); o.add(j, k); Prefs.put("nd_home_order", o.joinToString(",")); rev++
    }
}

/** the active playlist in the header: NAME [N DANA] — green ≥ 7, yellow 3–6, red ≤ 2; OK opens the playlist */
@Composable
fun NdPlaylistBadge(p: Playlist, now: Long, onClick: () -> Unit) {
    val sec = p.exp.toLongOrNull()?.takeIf { it > 0 }
    val days = sec?.let { val day = 86_400_000L; val tz = java.util.TimeZone.getDefault()
        ((it * 1000 + tz.getOffset(it * 1000)) / day - (now + tz.getOffset(now)) / day).toInt() }
    Focusable(onClick = onClick, shape = Rnd(10.dp), zoom = 1f, focused = Nd.GlassFill, focusBorderColor = Nd.GlassBorder, modifier = Modifier.height(46.dp)) { _ ->
        Row(Modifier.padding(horizontal = 12.dp).align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // owner 30.12.2026: only the days — white normally, a soft yellow frame at 7 days or less, red at 2 or less
            val (label, c) = when { days == null -> "—" to Nd.Dim; days < 0 -> tr("Istekla").uppercase() to Nd.Red  // i18n-ignore
                days <= 2 -> daysLabel(days) to Nd.Red; days <= 7 -> daysLabel(days) to Nd.Yellow; else -> daysLabel(days) to Color.White }
            Box(Modifier.clip(Rnd(8.dp)).background(c.copy(alpha = if (c == Color.White) .06f else .16f)).border(1.dp, c.copy(alpha = if (c == Color.White) .35f else .75f), Rnd(8.dp))
                .padding(horizontal = 10.dp, vertical = 3.dp)) { T(label, 15.sp, if (c == Color.White) Nd.Text else c, FontWeight.SemiBold) }
        }
    }
}

/** the bell panel: system notifications only, newest first; OK opens, long OK removes one; long OK on the title clears all */
@Composable
fun NdNoteCenter(nav: Nav, onDismiss: () -> Unit) {
    androidx.activity.compose.BackHandler { onDismiss() }
    val items = Notes.list.filter { it.kind != "sport" }.sortedByDescending { it.time }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { fr.tryFocus() }
    Box(Modifier.fillMaxSize().background(Color(0x66000000))) {
        Column(Modifier.align(Alignment.TopEnd).padding(top = 84.dp, end = 58.dp).width(520.dp).ndPanel(16.dp).padding(10.dp)) {
            NdRow(trf("Obavještenja · %s", Notes.unread()), R.drawable.lc_bell, focusRequester = fr,
                onLong = { Notes.clear(); Nd.say(tr("Obavještenja obrisana")); onDismiss() }, height = 40.dp) { Notes.readAll() }
            if (items.isEmpty()) T("Nema obavještenja.", 16.sp, Nd.Dim, modifier = Modifier.padding(14.dp))
            items.take(12).forEach { n ->
                val icon = when (n.kind) { "update" -> R.drawable.lc_download; "series" -> R.drawable.lc_layers; "vod" -> R.drawable.lc_film; "playlist" -> R.drawable.lc_calendar; else -> R.drawable.lc_bell }
                NdRow(n.text, icon, sub = ndAgo(n.time), onLong = { Notes.remove(n.id) },
                    trailing = { if (!n.read) Box(Modifier.size(8.dp).clip(CircleShape).background(Nd.Red)) }) {
                    Notes.markRead(n.id); onDismiss()
                    when (n.kind) {
                        "update" -> { SettingsNav.section = "update"; nav.root(Screen.Settings) }
                        "series" -> nav.root(Screen.Series)
                        "vod" -> nav.root(Screen.Movies)
                        "playlist" -> { SettingsNav.section = "playlists"; nav.root(Screen.Settings) }
                    }
                }
            }
            T("OK otvara · Drži OK › Ukloni · Back zatvara", 13.sp, Nd.Dim, modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 4.dp))
        }
    }
}

fun ndAgo(t: Long): String {
    val m = (System.currentTimeMillis() - t) / 60_000
    return when { m < 1 -> tr("upravo"); m < 60 -> trf("prije %s min", m); m < 24 * 60 -> trf("prije %s h", m / 60); else -> trf("prije %s dana", m / 1440) }
}

/** a screen can choose its own photo (Settings: one per section, approved mockups) */
object NdBgOverride { var res by androidx.compose.runtime.mutableStateOf<Int?>(null) }

fun ndSettingsBg(page: String): Int? = when (page) {
    "diagnostics" -> R.drawable.nd_bg_set_board
    "backup" -> R.drawable.nd_bg_set_tablet
    "about", "device", "update" -> R.drawable.nd_bg_set_manual
    "storage" -> R.drawable.nd_bg_set_device
    else -> when (SettingsTree.sectionOf(page)) {
        "sources" -> R.drawable.nd_bg_set_records
        "playback" -> R.drawable.nd_bg_set_vhs
        "appearance" -> R.drawable.nd_bg_set_glass   // owner 29.12.: the letters and glass tiles
        "privacy" -> R.drawable.nd_bg_set_drawer
        "sportscenter" -> R.drawable.nd_bg_set_stadium
        "system" -> R.drawable.nd_bg_set_device
        "notify" -> R.drawable.nd_bg_set_cards
        else -> null
    }
}

/** NEW DAWN: how much bigger than the system size every NEW DAWN screen is drawn (owner: 20–30 %) */
const val ND_SCALE = 1.22f
