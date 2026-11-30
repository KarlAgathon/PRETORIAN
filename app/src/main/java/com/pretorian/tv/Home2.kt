package com.pretorian.tv

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/* owner 30.11.2026: the weather (Open-Meteo) was removed completely — no menu, no status, no network request. */

/* ------------------------------------------------------------------ Home (final spec 06) */

/** The element of Home that had the focus: Back from a section, a title or the player lands on it again. */
/** the PRETORIAN logo (owner 30.11.2026): white wordmark, the blue play ring as the O, the thin arc */
@Composable
fun PretorianLogo(modifier: Modifier = Modifier) =
    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.logo_pretorian), "PRETORIAN", modifier,  // i18n-ignore
        contentScale = androidx.compose.ui.layout.ContentScale.Fit)

object HomeMem { var key: String? = null; var rotor: String? = null }

private data class NavItem(val screen: Screen, val icon: Int, val label: String, val badge: Int = 0, val kind: String? = null)

/** One card of the upper section: a title in Continue Watching (with real progress) or a recently added film (no progress). */
private class HomeCard(val title: String, val series: Boolean, val image: String?, val pr: Progress?, val row: CatalogDb.Row?)

/**
 * Home (final spec 06): the PRETORIAN ROOM background, a strict two-column layout — wordmark and navigation on the left
 * (nothing under Settings), status bar, the upper media section (Continue Watching, else Recently added movies; 1 / 2 / 3
 * cards in one fixed frame) and the TV row (Recently watched TV, else Recently added TV channels; whole tiles only) on the right.
 * All positions are fractions of the screen, so the alignments hold on every TV.
 */
@Composable
fun HomeV2(nav: Nav) {
    @Suppress("UNUSED_VARIABLE") val r = NewContent.rev + Follow.rev + Watch.rev + Recent.rev
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val items = listOf(
        NavItem(Screen.Tv, R.drawable.lc_tv, "TV"),
        NavItem(Screen.Movies, R.drawable.lc_film, "Filmovi", NewContent.count("vod"), "vod"),
        NavItem(Screen.Series, R.drawable.lc_layers, "Serije", NewContent.count("series") + Follow.fresh().size, "series"),
        NavItem(Screen.Sports, R.drawable.lc_trophy, "Sport"),
        NavItem(Screen.Search, R.drawable.lc_search, "Pretraga"),
        NavItem(Screen.Settings, R.drawable.lc_settings, "Postavke", if (Updater.available != null) 1 else 0, "system"),
    )
    val frs = remember { HashMap<String, FocusRequester>() }
    fun fr(k: String) = frs.getOrPut(k) { FocusRequester() }
    val rotorFr = remember { FocusRequester() }
    var clear by remember { mutableStateOf<NavItem?>(null) }
    var askClearRecent by remember { mutableStateOf(false) }
    var askClearCont by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<Progress?>(null) }
    var chMenu by remember { mutableStateOf<Pair<Channel, Boolean>?>(null) }
    var rowsMenu by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { Chrome.inRail = false } }

    // ---- upper row: Continue Watching (one card per series), else the newest films of the catalogue
    val p = remember { Store.active(ctx) }
    val cont = remember(Watch.rev) {
        // owner 29.11.: Home shows no rows any more (nothing is loaded for them); Continue Watching lives in Movies / Series
        emptyList<Progress>()
    }
    val newest by produceState(emptyList<CatalogDb.Row>(), p?.id, Import.finished, cont.isEmpty(), Parental.rev) {
        value = if (true) emptyList() else withContext(Dispatchers.IO) {
            val rows = CatalogDb.newest(p!!.id, "vod", 40)
            val ok = Parental.catalog(p, "vod", rows.map { JSONObject().put("c", it.c).put("n", it.n).put("id", it.id) }).map { it.optString("id") }.toSet()
            rows.filter { it.id in ok }.take(12)
        }
    }
    val cards = if (cont.isNotEmpty()) cont.map { HomeCard(it.series ?: it.title, it.series != null, it.poster, it, null) }
                else newest.map { HomeCard(it.n, false, it.i, null, it) }
    val upperTitle = if (cont.isNotEmpty()) "Nastavi gledati" else "Nedavno dodani filmovi"

    // ---- lower row: recently watched channels (max 10), else the newest channels of the playlist
    val recent = remember(Recent.rev) { emptyList<Pair<Channel, String?>>() }
    val newCh by produceState(emptyList<Channel>(), p?.id, recent.isEmpty(), Parental.rev) {
        value = if (true) emptyList() else try {
            val all = Repo.allChannels(p!!).filter { !isSeparatorName(it.name) }
            if (all.isNotEmpty() && all.all { it.id.toLongOrNull() != null }) all.sortedByDescending { it.id.toLong() }.take(10) else all.reversed().take(10)
        } catch (_: Exception) { emptyList() }
    }
    val tiles: List<Pair<Channel, String?>> = if (recent.isNotEmpty()) recent else newCh.map { it to p?.id }
    val lowerTitle = if (recent.isNotEmpty()) "Nedavno gledani TV kanali" else "Nedavno dodani TV kanali"
    val showUpper = HomeRows.upper && cards.isNotEmpty()
    val showLower = HomeRows.lower && tiles.isNotEmpty()

    // ---- first focus: the card that had it before (Back from a title / player), else the rotor
    LaunchedEffect(cards.size, tiles.size) {
        delay(120)
        val k = HomeMem.key?.takeIf { it in frs }
        if (k != null) frs[k]?.tryFocus() else rotorFr.tryFocus()
    }
    fun enterContent(): Boolean {
        val k = when { showUpper -> "card:0"; showLower -> "tile:0"; else -> return false }
        scope.launch { frs[k]?.tryFocus() }; return true
    }

    Box(Modifier.fillMaxSize()) {
        Rotor(
            items.map { RotorItem(it.label, tr(it.label), it.icon, badge = it.badge > 0) },
            HomeMem.rotor, onSelect = { HomeMem.rotor = it.id },
            onActivate = { ri ->
                val it = items.first { n -> n.label == ri.id }
                HomeMem.key = null
                if (it.screen == Screen.Search) { SearchSession.reset(); SearchOnly.only = null; SearchMem.q = "" }
                Chrome.inRail = false; Dawn.last = it.screen; nav.root(it.screen)
            },
            onLong = { ri -> items.first { n -> n.label == ri.id }.let { if (it.badge > 0 && it.kind != null && it.kind != "system") clear = it } },
            title = null, rowsWidth = .30f,  // i18n-ignore
            focusRequester = rotorFr, autoFocus = false, scale = 1.28f,
        ) { ri ->
            // ROTOR 01: no repeated icon / name / "OK · Open" — only a short description in the middle of the free area,
            // changing with the focus, never focusable
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                T(tr(HOME_DESC[ri.id] ?: ""), 24.sp, Color(0xFFDCE3EE), align = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(.82f), maxLines = 3)
            }
        }
        // owner 29.11.: one status bar at the top — PRETORIAN on the left, time · playlist · days · bell on the right
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(start = 48.dp, end = 40.dp, top = 22.dp).height(36.dp),
            verticalAlignment = Alignment.CenterVertically) {
            // owner 30.11.: the PRETORIAN logo instead of the text name
            PretorianLogo(Modifier.height(34.dp))
            Spacer(Modifier.weight(1f))
            HomeStatus(nav, Modifier.height(36.dp))
        }
    }
    if (rowsMenu) {
        Popup(tr("Početni ekran"), onDismiss = { rowsMenu = false }) {
            OptionRow(if (HomeRows.upper) "Sakrij gornji red" else "Prikaži gornji red", R.drawable.lc_eye) { HomeRows.upper = !HomeRows.upper; rowsMenu = false; HomeMem.key = null }
            OptionRow(if (HomeRows.lower) "Sakrij donji red" else "Prikaži donji red", R.drawable.lc_eye) { HomeRows.lower = !HomeRows.lower; rowsMenu = false; HomeMem.key = null }
            if (cont.isNotEmpty()) OptionRow("Obriši „Nastavi gledati“", R.drawable.lc_trash_2) { rowsMenu = false; askClearCont = true }
            if (recent.isNotEmpty()) OptionRow("Obriši historiju", R.drawable.lc_trash_2) { rowsMenu = false; askClearRecent = true }
        }
    }
    if (askClearRecent) {
        Popup(tr("Obrisati nedavno gledane kanale?"), onDismiss = { askClearRecent = false }) {
            OptionRow("Obriši", R.drawable.lc_trash_2, color = C.Danger) {
                Recent.clear(); clearPlayerChannelHistory(); askClearRecent = false; HomeMem.key = null
            }
            OptionRow("Odustani", R.drawable.lc_x) { askClearRecent = false }
        }
    }
    if (askClearCont) {
        Popup(tr("Obrisati „Nastavi gledati“?"), onDismiss = { askClearCont = false }) {
            OptionRow("Obriši", R.drawable.lc_trash_2, color = C.Danger) {
                cont.forEach { ContinueHidden.hide(it.url) }; askClearCont = false; HomeMem.key = null
            }
            OptionRow("Odustani", R.drawable.lc_x) { askClearCont = false }
        }
    }
    chMenu?.let { (ch, inHistory) ->
        val fav = Favs.inAny(ctx, ch)
        Popup(ch.name, { chMenu = null }) {
            OptionRow("Gledaj kanal", R.drawable.lc_play) { chMenu = null; playChannels(nav, listOf(ch), 0) }
            OptionRow(if (fav) "Ukloni iz favorita" else "Dodaj u favorite", R.drawable.lc_star) { Favs.flip(ctx, ch); chMenu = null }
            if (inHistory) OptionRow("Ukloni iz nedavno gledanih", R.drawable.lc_trash_2) { Recent.remove(ch.url); chMenu = null; HomeMem.key = null }
        }
    }
    clear?.let { item ->
        Popup(item.label, onDismiss = { clear = null }) {
            OptionRow("Obriši obavještenja", R.drawable.lc_trash_2) {
                item.kind?.let { Notes.clearKind(it) }
                clear = null
            }
        }
    }
    menu?.let { pr ->
        val ep = if (pr.season != null && pr.episode != null) " – S${pr.season} • E${pr.episode}" else ""  // i18n-ignore
        Popup(cleanTitle(pr.series ?: pr.title).first, { menu = null }) {
            OptionRow(tr("Nastavi") + ep, R.drawable.lc_play) { menu = null; resumeContinue(ctx, nav, pr, false) }
            OptionRow(tr("Pusti od početka") + ep, R.drawable.lc_rotate_ccw) { menu = null; resumeContinue(ctx, nav, pr, true) }
            OptionRow("Ukloni iz „Nastavi gledati“", R.drawable.lc_trash_2) {
                menu = null; ContinueHidden.hide(pr.url); HomeMem.key = null
                Toast.makeText(ctx, tr("Uklonjeno iz „Nastavi gledati“"), Toast.LENGTH_SHORT).show()
            }
        }
    }
}

/** row heading in small capitals with a discreet ⋯ for row visibility and clearing (spec 02 §11–12) */
@Composable
private fun HomeRowHead(title: String, onMenu: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RotorKicker(tr(title))
        Spacer(Modifier.width(10.dp))
        Focusable(onClick = onMenu, shape = Pill, normal = Color.Transparent, focused = Rot.Sel, focusBorderColor = Rot.SelLine, zoom = 1f,
            modifier = Modifier.size(30.dp, 22.dp)) { _ ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Ico(R.drawable.lc_more_horizontal, 16.dp, Rot.Soft) }
        }
    }
}

/** Which Home rows are shown (also in Settings › Home); hiding never deletes anything. */
object HomeRows {
    var rev by mutableIntStateOf(0)
    var upper: Boolean get() = rev.let { Prefs.bool("home_row_upper", true) }; set(v) { Prefs.put("home_row_upper", v); rev++ }
    var lower: Boolean get() = rev.let { Prefs.bool("home_row_lower", true) }; set(v) { Prefs.put("home_row_lower", v); rev++ }
}

/** the catalogue row of the series a progress entry belongs to (same matching Home always used) */
internal fun seriesRowFor(ctx: android.content.Context, pr: Progress): CatalogDb.Row? {
    val s = pr.series ?: return null
    val pid = pr.pid.ifBlank { Store.active(ctx)?.id ?: "" }
    val words = Sports.norm(cleanTitle(s).first).split(' ').filter { it.length >= 2 }.take(3)
    val hits = try { CatalogDb.search(listOf(pid), "series", words, 60) } catch (_: Exception) { emptyList() }
    return hits.firstOrNull { it.n == s } ?: hits.firstOrNull { cleanTitle(it.n).first.equals(cleanTitle(s).first, true) }
}

/** OK on a Home card opens the title's own view (never plays at once): a recently added film → its movie view;
 *  Continue Watching → the movie / series view with Resume (the series view waits on that episode). */
internal fun openHomeCard(ctx: android.content.Context, nav: Nav, pr: Progress?, row: CatalogDb.Row?) {
    VodMemory.stack.remove("vod"); VodMemory.stack.remove("series")
    if (row != null) { nav.push(Screen.MovieDetail(Vod(row.id, row.n, row.i, row.r, row.u))); return }
    pr ?: return
    val pid = pr.pid.ifBlank { Store.active(ctx)?.id ?: "" }
    val name = pr.series ?: pr.title
    val words = Sports.norm(cleanTitle(name).first).split(' ').filter { it.length >= 2 }.take(3)
    val hits = try { CatalogDb.search(listOf(pid), if (pr.series != null) "series" else "vod", words, 60) } catch (_: Exception) { emptyList() }
    if (pr.series != null) {
        val h = seriesRowFor(ctx, pr)
        if (h != null) {
            if (pr.season != null && pr.episode != null) { SeriesJump.id = h.id; SeriesJump.season = pr.season; SeriesJump.num = pr.episode }
            nav.push(Screen.SeriesDetail(SeriesItem(h.id, h.n, h.i, null, h.r))); return
        }
    } else {
        val h = hits.firstOrNull { it.u == pr.url } ?: hits.firstOrNull { it.n == pr.title }
        if (h != null) { nav.push(Screen.MovieDetail(Vod(h.id, h.n, h.i, h.r, h.u.ifBlank { pr.url }))); return }
    }
    // the title is no longer in the catalogue: resume it directly
    resumeContinue(ctx, nav, pr, false)
}

/** time • Playlist: status (Exp. …) | bell */
@Composable
private fun HomeStatus(nav: Nav, modifier: Modifier) {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { now = Date(); delay(15_000) } }
    val c = Color(0xFFDDE1E6)
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
        val dot: @Composable () -> Unit = { T("•", 14.sp, Silver.TextSoft) }  // i18n-ignore
        if (LookOpts.clockOn) T(LookOpts.time(ctx, now), 14.sp, c)
        Store.actives(ctx).firstOrNull()?.let { p -> dot(); PlaylistStatus(p, now.time) }
        Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(22.dp).background(Color(0x33FFFFFF)))
        NoteBell(nav)
    }
}

@Composable
private fun HomeTile(ch: Channel) {
    val src = rememberLogo(ch.logo, ch.name, ch.group)
    Box(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        if (src.url != null) AsyncImage(model = src.request, contentDescription = ch.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(), onError = { src.failed(it.result.throwable) })
        // no logo: the channel's name in clean white text (never a broken image or a TV icon)
        else T(ch.name.substringAfterLast('|').trim().ifBlank { ch.name }, 12.sp, Color.White, FontWeight.SemiBold, maxLines = 2, align = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** "HRT 1 HD" → "HRT 1"; the short channel name in capitals. */
fun shortName(n: String): String = n.substringAfterLast('|').substringAfterLast(':').trim()
    .replace(Regex("\\b(FHD|UHD|HD|SD|4K|HEVC|H265|RAW)\\b", RegexOption.IGNORE_CASE), "").trim().uppercase().ifBlank { "TV" }

/** Home poster (spec 02 §6): 2:3, whole picture, title + S·E + real progress and remaining time; generated fallback when no art. */
@Composable
private fun HomePoster(c: HomeCard, modifier: Modifier, memKey: String, fr: FocusRequester, onOpen: () -> Unit, onMenu: (Progress) -> Unit) {
    val pr = c.pr
    val (name, _) = cleanTitle(c.title)
    Focusable(onClick = { HomeMem.key = memKey; onOpen() }, onMenu = if (pr != null) ({ HomeMem.key = memKey; onMenu(pr) }) else null,
        onFocus = { HomeMem.key = memKey }, focusRequester = fr, shape = Rnd(10.dp), normal = Rot.Sel.copy(alpha = .6f), focused = Rot.Sel,
        focusBorderColor = Rot.SelLine, borderColor = Color(0x22FFFFFF), zoom = 1f, modifier = modifier) { _ ->
        // the no-art fallback underneath: the title on the navy card (never an empty rectangle)
        Box(Modifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.Center) {
            T(titleCase(name), 15.sp, Rot.Text, FontWeight.SemiBold, maxLines = 4, align = androidx.compose.ui.text.style.TextAlign.Center)
        }
        if (!c.image.isNullOrBlank()) OnyxImage(c.image, "hp:" + c.title, Modifier.fillMaxSize(), maxW = 360)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color(0x00000000), 1f to Color(0xE6070B14))))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 9.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            T(titleCase(name), 13.sp, Color.White, FontWeight.SemiBold, maxLines = 1)
            if (c.series && pr?.season != null && pr.episode != null) T("S%02d · E%02d".format(pr.season, pr.episode), 11.sp, Rot.Soft)  // i18n-ignore
            if (pr != null && pr.dur > 0) {
                Box(Modifier.fillMaxWidth().height(3.dp).clip(Rnd(2.dp)).background(Color(0x40FFFFFF))) {
                    Box(Modifier.fillMaxWidth(pr.fraction.coerceIn(0.02f, 1f)).fillMaxHeight().background(Color(0xFFF2F3F5)))
                }
                T(trf("još %s min", ((pr.dur - pr.pos) / 60_000).toInt().coerceAtLeast(1)), 11.sp, Rot.Soft)
            }
        }
    }
}


/** ROTOR 01: one sentence per Home section (shown in the centre, informational only) */
val HOME_DESC = mapOf(
    "TV" to "Gledaj TV uživo, istraži programski vodič i nadoknadi propuštene emisije.",
    "Filmovi" to "Otkrij filmove i nastavi gledati svoje omiljene.",
    "Serije" to "Istraži omiljene serije i nove epizode.",
    "Sport" to "Prati sport uživo i nadolazeće događaje.",
    "Pretraga" to "Pronađi kanale, filmove i serije na jednom mjestu.",
    "Postavke" to "Prilagodi PRETORIAN sebi.",
)
