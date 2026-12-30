package com.pretorian.tv

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/* ============================================================== Movies and Series: one menu at a time */

/** A film or series of the playlist. */
data class VItem(val id: String, val name: String, val image: String?, val rating: String?, val url: String, val series: Boolean, val pid: String) {
    val kind get() = if (series) "series" else "vod"
    fun vod() = Vod(id, name, image, rating, url)
    fun si() = SeriesItem(id, name, image, null, rating)
    fun open(nav: Nav) { VodMemory.returning = true; nav.push(if (series) Screen.SeriesDetail(si()) else Screen.MovieDetail(vod())) }
}

/** The streaming services of Series › Streaming: TMDB network ids of their own series (originals). */
private val COUNTRY_TAG = Regex("\\s*\\((US|UK|AU|CA|NZ|DE|IE)\\)\\s*$", RegexOption.IGNORE_CASE)

/** A streaming service: [networks] = its own productions on TMDB, [providers] = everything it streams (TMDB watch providers). */
data class Service(val name: String, val networks: String, val providers: String = "")
// owner 30.12.2026: one list for Movies and Series, in CAPITALS, in this order
val SERVICES = listOf(
    Service("NETFLIX", "213", "8"), Service("APPLE", "2552", "350"), Service("DISNEY", "2739", "337"),  // i18n-ignore
    Service("AMAZON", "1024", "9%7C119"), Service("HBO", "49%7C3186", "1899%7C384"), Service("PARAMOUNT", "4330", "531"),  // i18n-ignore
    Service("SHOWTIME", "67", "37%7C1773"), Service("AMC", "174", "526"), Service("HULU", "453", "15"),  // i18n-ignore
    Service("PEACOCK", "3353", "386"), Service("STARZ", "318", "43"), Service("WOW", "", "30"),  // i18n-ignore
)

/** owner 30.12.2026: a service is shown only when the playlist has at least one of its titles (checked one by one, kept) */
object StreamAvail {
    private val known = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    suspend fun has(p: Playlist, series: Boolean, s: Service): Boolean {
        val k = p.id + "|" + series + "|" + s.name
        known[k]?.let { return it }
        val n = try {
            if (series) VodMatch.match(p, true, "svc:" + s.name, (Tmdb.network(s.networks) + Tmdb.provider(s.providers)).distinctBy { it.id }).size
            else VodMatch.match(p, false, "msvc:" + s.name, Tmdb.providerMovies(s.providers)).size  // i18n-ignore
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { return false }
        return (n > 0).also { known[k] = it }
    }
}

/** the services that have titles; null while the first ones are still being checked */
@Composable
fun rememberServices(p: Playlist, series: Boolean): List<Service>? {
    var list by remember(p.id, series) { mutableStateOf<List<Service>?>(null) }
    LaunchedEffect(p.id, series) {
        val found = ArrayList<Service>()
        for (s in SERVICES) { if (StreamAvail.has(p, series, s)) { found.add(s); list = found.toList() } }
        if (list == null) list = emptyList()
    }
    return list
}

/** TMDB titles → the same titles in the playlist (name and year must agree). Nothing is shown that the playlist does not have. */
object VodMatch {
    /** owner 30.11.: the series of every streaming service are matched quietly in the background, one service at a time,
     *  only while nothing plays and no playlist loads — Streaming then opens at once */
    suspend fun prefetchServices(p: Playlist) {
        for (s in SERVICES) {
            // 3.0.2.2: only while nobody is pressing the remote — background work never competes with a moving screen
            UserIdle.await()
            if (Work.playing() || Import.busy()) return
            try { match(p, true, "svc:" + s.name, (Tmdb.network(s.networks) + Tmdb.provider(s.providers)).distinctBy { it.id }) } catch (_: Exception) {}
            kotlinx.coroutines.delay(4_000)
        }
    }
    /** 3.0.2.3: the films of every streaming service, matched the same way (Movies › Streaming opens at once) */
    suspend fun prefetchMovieServices(p: Playlist) {
        for (s in MOVIE_SERVICES) {
            UserIdle.await()
            if (Work.playing() || Import.busy()) return
            try { match(p, false, "msvc:" + s.name, Tmdb.providerMovies(s.providers)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {}  // i18n-ignore
            kotlinx.coroutines.delay(3_000)
        }
    }
    private val mem = java.util.concurrent.ConcurrentHashMap<String, List<VItem>>()
    suspend fun match(p: Playlist, series: Boolean, key: String, hits: List<Tmdb.Hit>): List<VItem> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { matchNow(p, series, key, hits) }
    private suspend fun matchNow(p: Playlist, series: Boolean, key: String, hits: List<Tmdb.Hit>): List<VItem> {
        val ck = p.id + "|" + key
        mem[ck]?.let { return it }
        // 3.0.2.3 (Strong report: 1590 database searches in 6 min): a match is kept on the box for a day, so a restart
        // does not search the whole catalogue again for every streaming service
        val disk = DiskKv.file("vm_" + ck.hashCode())  // i18n-ignore
        try { val o = org.json.JSONObject(DiskKv.read(disk) ?: "{}")
            if (System.currentTimeMillis() - o.optLong("at") < 86_400_000L && o.optString("pl") == p.id) {
                val a = o.getJSONArray("l")
                val l = (0 until a.length()).map { i -> val x = a.getJSONObject(i)
                    VItem(x.str("id"), x.str("n"), x.str("i").ifBlank { null }, x.str("r").ifBlank { null }, x.str("u"), series, p.id) }
                mem[ck] = l; return l
            } } catch (_: Exception) {}
        val kind = if (series) "series" else "vod"
        // 3.0.2.2: only make sure the catalogue is there — never read the whole of it (that was the Movies / movie page stall)
        try { CatalogDb.prepare(p, kind) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {}
        val out = LinkedHashMap<String, VItem>()
        // 3.0.2.4 (speed): an indexed lookup of the exact title keys (TMDB title and original title), year checked in memory
        val pool = CatalogDb.byTitles(p.id, kind, hits.flatMap { listOf(Sports.norm(it.title), Sports.norm(it.original)) }).groupBy { CatalogDb.titleKey(it.n) }
        hits.forEach { h ->
            val want = setOf(Sports.norm(h.title), Sports.norm(h.original)).filter { it.isNotBlank() }
            want.flatMap { pool[it].orEmpty() }.take(40).forEach { r ->
                val y = cleanTitle(r.n).second
                // a series' year is the year of its latest season, so it is not compared
                val yOk = series || y == null || h.year == null || kotlin.math.abs((y.toIntOrNull() ?: 0) - (h.year.toIntOrNull() ?: 0)) <= 1
                if (yOk && out.values.none { it.id == r.id }) out[h.id.toString() + "|" + r.id] = VItem(r.id, r.n, h.poster ?: r.i, r.r, r.u, series, p.id)
            }
        }
        // one entry per TMDB title (the playlist may have the same film twice, e.g. in two languages)
        val list = out.entries.distinctBy { it.key.substringBefore('|') }.map { it.value }
        mem[ck] = list
        if (hits.isNotEmpty() && !key.startsWith("sim:")) try { val a = org.json.JSONArray()
            list.take(400).forEach { v -> a.put(org.json.JSONObject().put("id", v.id).put("n", v.name).put("i", v.image ?: "").put("r", v.rating ?: "").put("u", v.url)) }
            DiskKv.write(disk, org.json.JSONObject().put("at", System.currentTimeMillis()).put("pl", p.id).put("l", a).toString()) } catch (_: Exception) {}
        return list
    }
}

/** "Continue watching" entries that were removed: hidden until the title is watched again (the progress itself is kept). */
object ContinueHidden {
    private fun all(): JSONObject = try { JSONObject(Prefs.str("cw_hidden", "{}")) } catch (e: Exception) { JSONObject() }
    fun hide(url: String) { Prefs.put("cw_hidden", all().put(url, System.currentTimeMillis()).toString()); Watch.rev++ }
    fun hidden(url: String, ts: Long): Boolean = all().optLong(url, 0L).let { it > 0 && it >= ts }
}

private sealed class VL {
    object Menu : VL()
    data class Gallery(val id: String, val title: String, val icon: Int) : VL()
    object Streaming : VL()
    data class Svc(val s: Service) : VL()
    /** 3.0.2.3: Movies › Streaming, Top rated, Collections / Franchises, Because you watched */
    data class Pane(val kind: String, val title: String) : VL()
    val key get() = when (this) { Menu -> "m"; is Gallery -> "g:$id"; Streaming -> "st"; is Svc -> "sv:" + s.name; is Pane -> "pn:$kind" }
}

const val VG_CONT = "__continue__"
const val VG_NEW = "__new__"
const val VG_MY = "__mylist__"
const val VG_CINEMA = "__cinema__"
const val VG_NEWEP = "__newep__"
private const val PN_STREAM = "mstream"  // i18n-ignore
private const val PN_TOP = "top"  // i18n-ignore
private const val PN_FR = "fr"  // i18n-ignore
private const val PN_BEC = "bec"  // i18n-ignore

@Composable
fun DawnVod(nav: Nav, series: Boolean) {
    val ctx = LocalContext.current
    val p = remember { Store.active(ctx) } ?: run { NoPlaylist(nav); return }
    val kind = if (series) "series" else "vod"
    val mem = remember { VodMemory.levels.getOrPut(kind) { HashMap() } }
    // 3.0.0.4: opened anew (Home, menu) → the menu, focus on the first row; back from a title, the player or Search
    // → exactly the level and row you left (one step back)
    val stack = remember {
        val s = VodMemory.stack.getOrPut(kind) { mutableStateListOf<Any>(VL.Menu) }
        val fresh = SectionEntry.take(if (series) Screen.Series else Screen.Movies)
        if (fresh && !VodMemory.returning) { s.clear(); s.add(VL.Menu); mem.clear(); TwoColMemory.forget(mem) }
        VodMemory.returning = false
        s
    }
    val top = stack.last() as VL
    BackHandler(enabled = stack.size > 1) { stack.removeAt(stack.lastIndex) }
    val gate = remember { PinGate() }
    val ovr = remember { Ovr(ctx, p.id) }
    var groupMenu by remember { mutableStateOf<Category?>(null) }
    val vodRearr = remember { Rearrange() }
    var clearNew by remember { mutableStateOf(false) }
    var cats by remember { mutableStateOf(emptyList<Category>()) }
    var rev by remember { mutableStateOf(0) }
    LaunchedEffect(top) {
        Dawn.crumb = when (top) { VL.Menu -> ""; is VL.Gallery -> top.title; VL.Streaming -> "Streaming"; is VL.Svc -> top.s.name; is VL.Pane -> top.title }
    }
    DisposableEffect(Unit) { onDispose { Dawn.crumb = "" } }
    Box(Modifier.fillMaxSize().padding(start = if (Nd.on) 0.dp else 34.dp, end = if (Nd.on) 0.dp else 38.dp, top = 6.dp, bottom = 8.dp)) {
        key(top.key) {
            when (top) {
                VL.Menu -> {
                    val groups by load(p.id, rev, Parental.rev) { if (p.type == SourceType.M3U) emptyList() else ovr.groups(kind, if (series) Repo.seriesGroups(p) else Repo.vodGroups(p)) }
                    // 3.0.2.2: counted off the screen's thread (a GROUP BY over 46 000 rows froze the menu)
                    val totals by produceState(emptyMap<String, Int>(), p.id) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { CatalogDb.counts(p.id, kind) } }
                    val newByCat = remember(NewContent.rev, p.id) { NewContent.countsByCat(p.id, kind) }
                    LaunchedEffect(groups) { (groups as? Load.Ok)?.value?.let { cats = it } }
                    // spec 13: rows on the left, the focused category on the right, one button, the module's own illustration
                    val myCount = remember(MyList.rev) { MyList.items(kind).size }
                    val newAll = remember(NewContent.rev) { NewContent.count(kind) }
                    val newEp = remember(Follow.rev) { if (series) Follow.fresh().size else 0 }
                    fun plus(n: Int) = if (n > 0) trf("+%s novih", n) else null
                    // FIX 1: "U kinima" only when at least one current cinema film is in the playlist
                    val cinemaN by produceState<Int?>(null, p.id) { value = if (series) 0 else runCatching { VodMatch.match(p, false, "cinema", Tmdb.nowPlaying()).size }.getOrDefault(0) }
                    val fixed = listOfNotNull(
                        // search only movies / only series (owner); one OK opens it
                        BrowseRow("find", tr(if (series) "Traži serije" else "Traži filmove"), R.drawable.lc_search, direct = true) { openScopedSearch(nav, if (series) "series" else "vod") },
                        BrowseRow("cont", tr("Nastavi gledati"), R.drawable.lc_play) { stack.add(VL.Gallery(VG_CONT, tr("Nastavi gledati"), R.drawable.lc_play)) },
                        BrowseRow("new", tr("Nedavno dodano"), R.drawable.lc_clock, badge = plus(newAll), onLong = { clearNew = true }) { stack.add(VL.Gallery(VG_NEW, tr("Nedavno dodano"), R.drawable.lc_clock)) },
                        // 3.0.2.3 (owner): Series › New episodes of the series you follow
                        if (series) BrowseRow("newep", tr("Nove epizode"), R.drawable.lc_bell, badge = newEp.takeIf { it > 0 }?.let { trf("+%s novih", it) }) { stack.add(VL.Gallery(VG_NEWEP, tr("Nove epizode"), R.drawable.lc_bell)) } else null,
                        if (series) BrowseRow("stream", tr("Streaming"), R.drawable.lc_tv) { stack.add(VL.Streaming) }
                        else if ((cinemaN ?: 0) == 0) null
                        else BrowseRow("cinema", tr("U kinima"), R.drawable.lc_film) { stack.add(VL.Gallery(VG_CINEMA, tr("U kinima"), R.drawable.lc_film)) },
                        // 3.0.2.3 (owner): Movies › Streaming — films only, by service
                        if (series) null else BrowseRow("mstream", tr("Streaming"), R.drawable.lc_tv) { stack.add(VL.Pane(PN_STREAM, tr("Streaming"))) },
                        BrowseRow("top", tr("Najbolje ocijenjeno"), R.drawable.lc_star) { stack.add(VL.Pane(PN_TOP, tr("Najbolje ocijenjeno"))) },
                        BrowseRow("fr", tr(if (series) "Franšize" else "Kolekcije"), R.drawable.lc_layers) { stack.add(VL.Pane(PN_FR, tr(if (series) "Franšize" else "Kolekcije"))) },
                        BrowseRow("bec", tr("Zato što si gledao"), R.drawable.lc_sparkles) { stack.add(VL.Pane(PN_BEC, tr("Zato što si gledao"))) },
                        BrowseRow("my", tr("Moja lista"), R.drawable.lc_bookmark, count = myCount.takeIf { it > 0 }?.toString()) { stack.add(VL.Gallery(VG_MY, tr("Moja lista"), R.drawable.lc_bookmark)) },
                    )
                    // NEW DAWN order (approved): Traži, Nastavi, U kinima, Nedavno dodano, (Nove epizode), Moja lista, Streaming,
                    // then the extra lists (kept, not removed) and the provider's categories
                    // owner 30.12.2026 — Movies: Search, Recently added, In cinemas, Streaming, Continue watching, My list, then the groups
                    // owner 30.12.2026 (corrected order) — Series: Search, Recently added, Streaming, Continue watching, My list, groups
                    val ndOrder = if (series) listOf("find", "new", "stream", "cont", "my")
                        else listOf("find", "new", "cinema", "mstream", "cont", "my")
                    val fixedRows = if (Nd.on) fixed.filter { it.id in ndOrder }.sortedBy { ndOrder.indexOf(it.id).let { i -> if (i < 0) 99 else i } } else fixed
                    val provider = ((groups as? Load.Ok)?.value ?: emptyList()).mapIndexed { i, g ->
                        val locked = ovr.isLocked(kind, g.id)
                        BrowseRow("g:" + g.id, if (Nd.on) ndGroupLabel(g.name, max = 40) else g.name, if (locked) R.drawable.lc_lock else R.drawable.lc_layers, count = totals[g.id]?.takeIf { it > 0 }?.toString(),
                            badge = if (locked) null else plus(newByCat[g.id] ?: 0), gapBefore = i == 0, onLong = { groupMenu = g }) {
                            gate.run("$kind:${g.id}", locked) { stack.add(VL.Gallery(g.id, g.name, R.drawable.lc_layers)) }
                        }
                    }
                    androidx.compose.runtime.CompositionLocalProvider(LocalNdCaps provides Nd.on) {
                    TwoColBrowser(fixedRows + provider, mem, "menu", tr("Pregledaj kategoriju"), R.drawable.lc_chevron_right, defaultId = provider.firstOrNull()?.id, rearrange = vodRearr,
                        art = if (series) R.drawable.pretorian_tv_camera else R.drawable.pretorian_film_reel,
                        panel = { r ->
                            val desc = when (r.id) {
                                "find" -> if (series) "Traži samo serije iz tvoje playliste." else "Traži samo filmove iz tvoje playliste."
                                "cont" -> if (series) "Serije koje si počeo gledati, od mjesta gdje si stao." else "Filmovi koje si počeo gledati, od mjesta gdje si stao."
                                "new" -> if (series) "Najnovije serije u tvojoj playlisti." else "Najnoviji filmovi u tvojoj playlisti."
                                "cinema" -> "Filmovi koji su sada u kinima, a nalaze se u tvojoj playlisti."
                                "stream" -> "Serije po streaming servisima, iz tvoje playliste."
                                "mstream" -> "Filmovi po streaming servisima, iz tvoje playliste."
                                "newep" -> "Serije koje pratiš, a imaju novu epizodu."
                                "top" -> if (series) "Najbolje ocijenjene serije iz tvoje playliste, po ocjeni, godini i žanru." else "Najbolje ocijenjeni filmovi iz tvoje playliste, po ocjeni, godini i žanru."
                                "fr" -> if (series) "Serije istog svijeta zajedno, npr. Star Trek, Marvel, NCIS." else "Filmske kolekcije redom, npr. Harry Potter, James Bond, Marvel."
                                "bec" -> if (series) "Preporuke na osnovu serija koje si gledao." else "Preporuke na osnovu filmova koje si gledao."
                                "my" -> "Naslovi koje si sačuvao za kasnije."
                                else -> if (series) "Pregledaj serije u ovoj kategoriji." else "Pregledaj filmove u ovoj kategoriji."
                            }
                            val facts = listOfNotNull(r.count?.let { trf("Naslova: %s", it) }, r.badge).joinToString(" · ").ifBlank { null }
                            // owner 30.12.: the same right side as TV — icon, name, one line, OK · Otvori, in the middle of the height
                            if (Nd.on) RotorInfo(r.icon, r.title, facts ?: tr(desc), tr("OK · Otvori"))
                            else BrowsePanelText(tr("KATEGORIJA"), r.title, facts, tr(desc))
                        })
                    }
                }
                is VL.Gallery -> VodGalleryLevel(p, series, top, mem, nav)
                is VL.Pane -> when (top.kind) {
                    PN_STREAM -> MovieStreamingPane(p, mem, nav)
                    PN_TOP -> TopRatedPane(p, series, mem, nav)
                    PN_FR -> FranchisePane(p, series, mem, nav)
                    else -> BecausePane(p, series, mem, nav)
                }
                VL.Streaming -> StreamingTwoPane(p, mem, nav)
                is VL.Svc -> {
                    val items by load(top.s.name) { VodMatch.match(p, true, "svc:" + top.s.name, (Tmdb.network(top.s.networks) + Tmdb.provider(top.s.providers)).distinctBy { it.id }) }
                    VodGalleryBody(top.s.name, R.drawable.lc_tv, items, mem, top.key, nav,
                        empty = if (!Tmdb.enabled()) "Ova lista trenutno nije dostupna" else "U tvojoj playlisti nema serija ovog servisa")
                }
            }
        }
    }
    // FIX 2: long OK on "Nedavno dodano" clears it, after a question (focus on Odustani)
    if (clearNew) Popup(tr("Očistiti Nedavno dodano?"), onDismiss = { clearNew = false }) {
        OptionRow("Odustani", R.drawable.lc_x) { clearNew = false }
        OptionRow("Očisti", R.drawable.lc_trash_2, sub = "Naslovi ostaju u svojim kategorijama.") { NewContent.clear(kind); clearNew = false; rev++ }
    }
    groupMenu?.let { g ->
        GroupOptions(kind, g, ovr, cats, onDismiss = { groupMenu = null },
            onRearrange = { groupMenu = null; vodRearr.start("g:" + g.id, cats.map { "g:" + it.id }) { order -> ovr.setGroupOrder(kind, order.map { it.removePrefix("g:") }); rev++ } }) { close -> rev++; if (close) groupMenu = null }
    }
    PinGateDialog(gate)
}

/** One category: Continue watching has its own gallery; everything else the cinematic browser. */
@Composable
private fun VodGalleryLevel(p: Playlist, series: Boolean, g: VL.Gallery, mem: HashMap<String, Int>, nav: Nav) {
    val ctx = LocalContext.current
    val kind = if (series) "series" else "vod"
    if (g.id == VG_CONT) { ContinueGallery(series, mem, g.key, nav); return }
    val items by load(g.id, MyList.rev, NewContent.rev) {
        when (g.id) {
            VG_NEW -> NewContent.items(p.id, kind).map { o -> VItem(o.str("id"), o.str("n"), o.str("i").orNullIfBlank(), o.str("r").orNullIfBlank(), o.str("u"), series, p.id) }
            VG_MY -> MyList.items(kind).map { o -> VItem(o.str("id"), o.str("n"), o.str("i").orNullIfBlank(), null, o.str("u"), series, o.str("p").ifBlank { p.id }) }
            VG_CINEMA -> VodMatch.match(p, false, "cinema", Tmdb.nowPlaying())
            VG_NEWEP -> Follow.fresh().map { f -> VItem(f.id, f.name, f.cover, null, "", true, f.pid) }
            else -> if (series) Repo.series(p, g.id).map { VItem(it.id, it.name, it.cover, it.rating, "", true, p.id) }
                    else Repo.movies(p, g.id).map { VItem(it.id, it.name, it.poster, it.rating, it.url, false, p.id) }
        }
    }
    LaunchedEffect(g.id) { if (g.id != VG_NEW && g.id != VG_MY && g.id != VG_CINEMA && g.id != VG_NEWEP) (items as? Load.Ok)?.value?.forEach { VodMemory.catOf[it.id] = g.title } }
    VodGalleryBody(g.title, g.icon, items, mem, g.key, nav, my = g.id == VG_MY, empty = when (g.id) {
        VG_MY -> "Lista je prazna. U detaljima filma ili serije izaberi „Dodaj na moju listu“."
        VG_NEW -> "Ništa novo od zadnjeg ažuriranja playliste"
        VG_NEWEP -> "Nema novih epizoda u serijama koje gledaš."
        VG_CINEMA -> if (!Tmdb.enabled()) "Ova lista trenutno nije dostupna" else "Nijedan film iz kina trenutno nije u tvojoj playlisti"
        else -> "Kategorija je prazna"
    })
}

/**
 * The poster gallery (redesign spec 02, one shared component for Movies and Series):
 * the upper ~40 % shows the CONFIRMED title (OK on a poster confirms it and moves the focus to Watch),
 * the lower ~60 % rows of six whole 2:3 posters with the title below and the rating on the poster.
 * Watch opens the single movie / series view; Back leaves the category (one level).
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun VodGalleryBody(title: String, icon: Int, items: Load<List<VItem>>, mem: HashMap<String, Int>, key: String, nav: Nav, empty: String, my: Boolean = false) {
    val ctx = LocalContext.current
    when (items) {
        is Load.Loading -> { Loading("Učitavam…"); return }
        is Load.Err -> { Message("Nije se učitalo", items.message); return }
        is Load.Ok -> if (items.value.isEmpty()) { Box(Modifier.fillMaxSize().then(if (Nd.on) Modifier.background(androidx.compose.ui.graphics.Color(0x66000000)) else Modifier.glassCard())) { Message(title, empty) }; return }  // owner 30.12.2026: ND — only the picture, softly darkened, no blue card
    }
    val list = (items as Load.Ok).value
    val cols = 6
    val start = (mem[key] ?: 0).coerceIn(0, list.lastIndex)
    var shown by remember { mutableStateOf(list[(mem[key + ":c"] ?: start).coerceIn(0, list.lastIndex)]) }
    var focusIdx by remember { mutableStateOf(start) }
    val m by load(shown.name, shown.series, Prefs.tmdbKey) { Tmdb.find(shown.name, tv = shown.series) }
    val meta = (m as? Load.Ok)?.value
    // BUG 10: without TMDB (no key in the build, or no match) the provider's own film info fills the hero: story, cast, director, picture
    val prov by load(shown.id, meta == null && m !is Load.Loading) {
        if (meta != null || shown.series) null else Store.byId(ctx, shown.pid)?.let { p -> try { Repo.movieInfo(p, shown.id) } catch (_: Exception) { null } }
    }
    val pi = (prov as? Load.Ok)?.value
    val gs = androidx.compose.foundation.lazy.grid.rememberLazyGridState(initialFirstVisibleItemIndex = (start / cols) * cols)
    val fr = remember { FocusRequester() }
    val watchFr = remember { FocusRequester() }
    var toWatch by remember { mutableStateOf(0) }
    var lastPosterOk by remember { mutableStateOf(0L) }
    var lastOpen by remember { mutableStateOf(0L) }
    // one open per 1.5 s, whether it came from Watch or from a double OK: never two views from one gesture
    fun openOnce() { val now = System.currentTimeMillis(); if (now - lastOpen > 1500) { lastOpen = now; shown.open(nav) } }
    LaunchedEffect(toWatch) { if (toWatch > 0) { delay(30); watchFr.tryFocus() } }
    @Suppress("UNUSED_VARIABLE") val unusedHero = Triple(meta, pi, cols)
    @Suppress("UNUSED_VARIABLE") val unusedG = Triple(gs, watchFr, lastPosterOk) to fr
    // ROTOR 10/11/15: the category name with its count, then ONE row of at most four complete posters (shared pager)
    val ctl = remember(key) { PagerCtl(start) }
    var ctxMenu by remember { mutableStateOf<VItem?>(null) }
    var askClear by remember { mutableStateOf(false) }
    val menuFr = remember { FocusRequester() }
    androidx.activity.compose.BackHandler(enabled = ctxMenu != null) { ctxMenu = null; ctl.tick++ }
    Row(Modifier.fillMaxSize()) {
        // ROTOR 13: My List keeps a separate left area for its contextual rotor; the posters stand further right
        if (my) Box(Modifier.fillMaxWidth(.30f).fillMaxHeight()) {
            ctxMenu?.let { v ->
                Rotor(listOf(RotorItem("rm", tr("Ukloni s moje liste"), R.drawable.lc_trash_2), RotorItem("clear", tr("Obriši moju listu"), R.drawable.lc_trash_2)),
                    "rm", onSelect = {}, rowsWidth = .92f, focusRequester = menuFr,
                    onActivate = { a ->
                        if (a.id == "rm") {
                            MyList.toggle(v.kind, v.id, v.name, v.image, v.url.ifBlank { null }, v.pid)
                            ctl.idx = (list.indexOf(v)).coerceAtMost(list.size - 2).coerceAtLeast(0); ctl.page = ctl.idx / 4
                            ctxMenu = null; ctl.tick++
                        } else askClear = true
                    })
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 12.dp, end = 12.dp, top = 4.dp)) {
            T(title + " (" + list.size + ")", if (Nd.on) 18.sp else 28.sp, Rot.Text, FontWeight.SemiBold, maxLines = 1)  // i18n-ignore — owner 29.12.: the size of the header crumb
            Spacer(Modifier.height(if (Nd.on) 6.dp else 14.dp))
            PosterPager(list, ctl, Modifier.fillMaxWidth().weight(1f), entry = fr,
                onFocusIdx = { i -> mem[key] = i; focusIdx = i },
                // owner 30.12.2026: hold OK on a poster puts it on My list, holding again takes it off
                onLong = if (my) { _, v -> ctxMenu = v } else { _, v ->
                    val on = MyList.toggle(if (v.series) "series" else "vod", v.id, v.name, v.image, v.url, v.pid)  // i18n-ignore
                    if (Nd.on) Nd.say(tr(if (on) "Dodano na moju listu" else "Uklonjeno s moje liste"))
                    else android.widget.Toast.makeText(ctx, tr(if (on) "Dodano na moju listu" else "Uklonjeno s moje liste"), android.widget.Toast.LENGTH_SHORT).show()
                }) { i, v ->
                mem[key] = i; mem[key + ":c"] = i; shown = v
                // ROTOR 13: in My List OK on a movie plays it at once (resume where it stopped); a series opens as before
                if (my && !v.series && v.url.isNotBlank()) playDirect(ctx, nav, v) else openOnce()
            }
        }
    }
    LaunchedEffect(ctxMenu) { if (ctxMenu != null) { delay(60); menuFr.tryFocus() } }
    if (askClear) Popup(tr("Obrisati moju listu?"), onDismiss = { askClear = false }) {
        OptionRow("Odustani", R.drawable.lc_x) { askClear = false }
        OptionRow("Obriši", R.drawable.lc_trash_2, sub = tr(if (list.firstOrNull()?.series == true) "Briše se samo lista serija." else "Briše se samo lista filmova.")) {
            MyList.clear(list.firstOrNull()?.kind ?: "vod"); askClear = false; ctxMenu = null
        }
    }
    LaunchedEffect(Unit) { delay(60); fr.tryFocus() }
}

/** ROTOR 13: a movie from My List straight into the player, from where it stopped. */
fun playDirect(ctx: Context, nav: Nav, v: VItem) {
    val pr = Watch.get(ctx, v.url)?.takeIf { it.started && !it.watched }
    VodMemory.returning = true
    nav.push(Screen.Player(listOf(PlayItem(cleanTitle(v.name).first, v.url, v.image, null, null, v.name, startAt = pr?.pos ?: 0L)), 0, live = false))
}

/** One poster of the gallery: whole 2:3 picture (never stretched), rating badge top-left, title below.
 *  Focus: a little bigger and lifted, thin white border. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PosterCell(it: VItem, modifier: Modifier, posterH: androidx.compose.ui.unit.Dp, fr: FocusRequester?, onFocus: () -> Unit, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    // ROTOR 10/11/15: the poster never grows out of its slot — a thin square white frame only, the whole artwork (Fit)
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val f by src.collectIsFocusedAsState()
    LaunchedEffect(f) { if (f) onFocus() }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(posterH)
            .then(if (fr != null) Modifier.focusRequester(fr) else Modifier)
            .background(Color(0xFF0E1828))
            .border(if (f) 2.dp else 1.dp, if (f) Color.White else Color(0x1FFFFFFF), Rnd(2.dp))
            .padding(2.dp)
            .combinedClickable(interactionSource = src, indication = null, onClick = onClick, onLongClick = onLong)) {
            // BUG 02C / 03B: the whole poster, centred, its own shape (no zoom); a quiet graphite plate fills any space left
            // 3.0.2.3 (owner): every box full with the real poster — a missing, failing or landscape provider picture is
            // replaced by the official poster found on the internet (TMDB, or Cinemeta without a key)
            SmartPoster(it, Modifier.fillMaxSize())
            val r = it.rating?.replace(',', '.')?.toDoubleOrNull()?.takeIf { v -> v > 0.0 && v <= 10.0 }
            if (r != null) Row(Modifier.align(Alignment.TopStart).padding(6.dp).clip(Rnd(6.dp)).background(Color(0xCC0B0C0D)).padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                T("★", 11.sp, Color(0xFFF5C518), FontWeight.Bold)  // i18n-ignore
                T(String.format(java.util.Locale.US, "%.1f", r), 12.sp, Color.White, FontWeight.SemiBold)  // i18n-ignore
            }
        }
        Spacer(Modifier.height(8.dp))
        if (Nd.on) NdCutText(cleanTitle(it.name).first, 15f, if (f) Color.White else Nd.Soft, if (f) FontWeight.SemiBold else FontWeight.Normal,
            Modifier.padding(horizontal = 2.dp))
        else T(cleanTitle(it.name).first, 13.sp, if (f) Color.White else Silver.TextSoft, if (f) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1,
            modifier = Modifier.padding(horizontal = 2.dp))
    }
}

/** ROTOR 10/11/15 — the ONE poster page component for every poster screen (categories, New, My List, Streaming, Search):
 *  one row of at most four complete posters (Fit, never cropped); DOWN / UP move a whole group of four with a short
 *  vertical slide and snap; the column is kept; no partial neighbouring row is ever left on screen. */
class PagerCtl(start: Int = 0) {
    var idx by androidx.compose.runtime.mutableIntStateOf(start)
    var page by androidx.compose.runtime.mutableIntStateOf(start / 4)
    var tick by androidx.compose.runtime.mutableIntStateOf(0)
    private val frs = HashMap<Int, FocusRequester>()
    fun fr(i: Int) = frs.getOrPut(i) { FocusRequester() }
    suspend fun focus() { fr(idx).tryFocus() }
}

@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
fun PosterPager(
    list: List<VItem>, ctl: PagerCtl, modifier: Modifier = Modifier, entry: FocusRequester? = null,
    onFocusIdx: (Int) -> Unit = {}, onUp: (() -> Boolean)? = null, onLeftEdge: (() -> Boolean)? = null,
    onLong: ((Int, VItem) -> Unit)? = null,
    /** posters per row (NEW DAWN Streaming: 3, bigger) */
    cols: Int = 4,
    onOpen: (Int, VItem) -> Unit,
) {
    if (list.isEmpty()) return
    if (Nd.on) { NdPosterRows(list, ctl, modifier, entry, onFocusIdx, onUp, onLeftEdge, onLong, cols, onOpen); return }
    val last = (list.size - 1) / cols
    if (ctl.page > last) ctl.page = last
    if (ctl.idx > list.lastIndex) ctl.idx = list.lastIndex
    LaunchedEffect(ctl.tick) { if (ctl.tick > 0) { delay(30); ctl.focus() } }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize().onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val col = ctl.idx % cols
        when (e.key) {
            Key.DirectionDown -> { if (ctl.page < last) { ctl.page++; ctl.idx = minOf(ctl.page * cols + col, list.lastIndex); ctl.tick++ }; true }
            Key.DirectionUp -> if (ctl.page > 0) { ctl.page--; ctl.idx = ctl.page * cols + col; ctl.tick++; true } else onUp?.invoke() ?: false
            Key.DirectionLeft -> if (col == 0) onLeftEdge?.invoke() ?: false else false
            Key.DirectionRight -> col == cols - 1 || ctl.idx == list.lastIndex
            else -> false
        }
    }) {
        // owner 29.12.: NEW DAWN posters closer together and bigger
        val gap = if (Nd.on) (maxWidth * .012f).coerceIn(8.dp, 16.dp) else (maxWidth * .022f).coerceIn(12.dp, 28.dp)
        val titleH = if (Nd.on) 24.dp else 30.dp
        val slotW = (maxWidth - gap * (cols - 1)) / cols
        val posterH = minOf(slotW * 1.5f, maxHeight - titleH - (if (Nd.on) 4.dp else 12.dp)).coerceAtLeast(80.dp)
        val posterW = minOf(slotW, posterH / 1.5f)
        androidx.compose.animation.AnimatedContent(ctl.page, Modifier.fillMaxSize(), label = "pages",  // i18n-ignore
            transitionSpec = {
                val down = targetState > initialState
                (androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(220)) { h -> if (down) h else -h } +
                    androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220))) togetherWith
                    (androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(220)) { h -> if (down) -h else h } +
                    androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)))
            }) { pg ->
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                for (c in 0 until cols) {
                    val i = pg * cols + c
                    Box(Modifier.width(slotW).height(posterH + titleH), contentAlignment = Alignment.TopCenter) {
                        val v = list.getOrNull(i)
                        if (v != null) key(v.id + v.url) {
                            val frm = ctl.fr(i).let { r -> if (entry != null && i == pg * cols) Modifier.focusRequester(entry) else Modifier }
                            PosterCell(v, frm.width(posterW).height(posterH + titleH), posterH, ctl.fr(i),
                                onFocus = { ctl.idx = i; onFocusIdx(i) },
                                onLong = onLong?.let { l -> { l(i, v) } }) { ctl.idx = i; onOpen(i, v) }
                        }
                    }
                }
            }
        }
    }
}

/** owner 29.12.: NEW DAWN — posters scroll smoothly row by row (the next row peeks in), no page jumps */
@Composable
private fun NdPosterRows(
    list: List<VItem>, ctl: PagerCtl, modifier: Modifier, entry: FocusRequester?,
    onFocusIdx: (Int) -> Unit, onUp: (() -> Boolean)?, onLeftEdge: (() -> Boolean)?,
    onLong: ((Int, VItem) -> Unit)?, cols: Int, onOpen: (Int, VItem) -> Unit,
) {
    val last = (list.size - 1) / cols
    if (ctl.page > last) ctl.page = last
    if (ctl.idx > list.lastIndex) ctl.idx = list.lastIndex
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(ctl.tick) { if (ctl.tick > 0) { delay(30); ctl.focus() } }
    var dir by remember { mutableIntStateOf(1) }
    // owner 30.12.: exactly one row of three posters on the screen; DOWN slides the next three in softly and the
    // old three leave completely — never a cut row, never a jump back
    fun go(row: Int, i: Int) {
        dir = if (row > ctl.page) 1 else -1
        ctl.page = row; ctl.idx = i
        scope.launch { delay(40); ctl.focus() }
    }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize().clipToBounds().onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val col = ctl.idx % cols
        when (e.key) {
            Key.DirectionDown -> { if (ctl.page < last) go(ctl.page + 1, minOf((ctl.page + 1) * cols + col, list.lastIndex)); true }
            Key.DirectionUp -> if (ctl.page > 0) { go(ctl.page - 1, (ctl.page - 1) * cols + col); true } else onUp?.invoke() ?: false
            Key.DirectionLeft -> if (col == 0) onLeftEdge?.invoke() ?: false else false
            Key.DirectionRight -> col == cols - 1 || ctl.idx == list.lastIndex
            else -> false
        }
    }) {
        val gap = (maxWidth * .012f).coerceIn(8.dp, 16.dp)
        val titleH = 22.dp
        val slotW = (maxWidth - gap * (cols - 1)) / cols
        val posterH = minOf(slotW * 1.5f, maxHeight - titleH - 6.dp).coerceAtLeast(80.dp)
        val posterW = minOf(slotW, posterH / 1.5f)
        androidx.compose.animation.AnimatedContent(ctl.page, Modifier.fillMaxSize(), label = "posterRow",  // i18n-ignore
            transitionSpec = {
                val t = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(320, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                (androidx.compose.animation.slideInVertically(t) { h -> h * dir } + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(320))) togetherWith
                    (androidx.compose.animation.slideOutVertically(t) { h -> -h * dir } + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(220)))
            }) { r ->
            // owner 30.12.: the row stands in the middle of the height, so there is no big empty band under the posters
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
                // posters close together, the group to the right (the list stays on the left)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap, Alignment.End)) {
                    for (c in 0 until cols) {
                        val i = r * cols + c
                        Box(Modifier.width(posterW).height(posterH + titleH), contentAlignment = Alignment.TopCenter) {
                            val v = list.getOrNull(i)
                            if (v != null) key(v.id + v.url) {
                                val frm = if (entry != null && i == ctl.page * cols) Modifier.focusRequester(entry) else Modifier
                                PosterCell(v, frm.width(posterW).height(posterH + titleH), posterH, ctl.fr(i),
                                    onFocus = { ctl.idx = i; onFocusIdx(i) },
                                    onLong = onLong?.let { l -> { l(i, v) } }) { ctl.idx = i; onOpen(i, v) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HeroBtn(label: String, icon: Int, primary: Boolean = false, colored: Boolean = false, fr: FocusRequester? = null, onClick: () -> Unit) {
    // redesign: glass buttons with a hairline; focus = translucent white pill with a white border; Watch is solid white
    Focusable(onClick = onClick, shape = Rnd(24.dp), normal = if (primary) Color(0xF2FFFFFF) else Color(0x8C142036), focused = if (primary) Color.White else Dawn.pill,
        focusBorderColor = Color.White, borderColor = if (primary) Color.Transparent else Color(0x33FFFFFF), zoom = 1.04f, focusRequester = fr,
        modifier = Modifier.height(46.dp)) { f ->
        val fg = if (primary) Color(0xFF111113) else Color.White
        Row(Modifier.align(Alignment.Center).padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (colored) androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(icon), null, Modifier.size(22.dp)) else Ico(icon, 18.dp, fg)
            T(label, 16.sp, fg, FontWeight.SemiBold)
        }
    }
}

/** My List: add or remove at once, a short note, no question. */
fun myListToggle(ctx: Context, it: VItem) {
    val on = MyList.toggle(it.kind, it.id, it.name, it.image, it.url.ifBlank { null }, it.pid)
    Toast.makeText(ctx, tr(if (on) "Dodano na vašu listu" else "Uklonjeno s vaše liste"), Toast.LENGTH_SHORT).show()
}

/* ------------------------------------------------------------ Continue watching */

private fun leftText(pr: Progress): String? = if (pr.dur > 0 && pr.pos > 0) trf("još %s min", ((pr.dur - pr.pos) / 60_000).toInt().coerceAtLeast(1)) else null

/** Resume a Continue watching entry: the saved place (series: the unfinished episode, or the next one). [fromStart] = the same title at 00:00. */
fun resumeContinue(ctx: Context, nav: Nav, pr: Progress, fromStart: Boolean) {
    VodMemory.returning = true
    val q = Watch.playable(ctx, pr)
    val at = if (fromStart || !q.started) 0L else q.pos
    // 3.0.0.8 (owner, the one exception to the one-step Back rule): an episode started from Continue watching plays at once,
    // and Back lands on that series' page at the season and episode, not on the Continue watching list
    if (q.series != null) seriesRowFor(ctx, q)?.let { h ->
        if (q.season != null && q.episode != null) { SeriesJump.id = h.id; SeriesJump.season = q.season; SeriesJump.num = q.episode }
        nav.push(Screen.SeriesDetail(SeriesItem(h.id, h.n, h.i, null, h.r)))
    }
    nav.push(Screen.Player(listOf(PlayItem(q.title, q.url, q.poster, null, null, q.series, q.season, q.episode, startAt = at)), 0, live = false))
}

/** Continue watching: posters with a thin progress line. OK resumes at once; hold OK: Continue · Play from the beginning · Remove. */
/** Home › Continue watching: Movies (or Series) opens straight on its Continue watching list; Back goes to that section's menu. */
fun openContinue(series: Boolean) {
    VodMemory.stack[if (series) "series" else "vod"] = mutableStateListOf(VL.Menu, VL.Gallery(VG_CONT, tr("Nastavi gledati"), R.drawable.lc_play))
    VodMemory.returning = true
}

@Composable
private fun ContinueGallery(series: Boolean, mem: HashMap<String, Int>, key: String, nav: Nav) {
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val r = Watch.rev
    val list = remember(Watch.rev) { Watch.continueList(ctx).filter { (it.series != null) == series && !ContinueHidden.hidden(it.url, it.ts) } }
    var menu by remember { mutableStateOf<Progress?>(null) }
    if (list.isEmpty()) { Box(Modifier.fillMaxSize().dawnGlass()) { Message("Nastavi gledati", if (series) "Ovdje se pojave serije koje nisi dogledao." else "Ovdje se pojave filmovi koje nisi dogledao.") }; return }
    val start = (mem[key] ?: 0).coerceIn(0, list.lastIndex)
    val fr = remember(list.size) { FocusRequester() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(start = 8.dp, top = 6.dp)) {
            Ico(if (series) R.drawable.lc_layers else R.drawable.lc_film, 24.dp, C.Text)
            T(tr(if (series) "Serije" else "Filmovi") + " – " + tr("Nastavi gledati"), 26.sp, C.Text, FontWeight.Bold)
        }
        Spacer(Modifier.height(30.dp))
        val st = rememberLazyListState(initialFirstVisibleItemIndex = (start - 2).coerceAtLeast(0))
        LazyRow(state = st, horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)) {
            itemsIndexed(list, key = { _, it -> it.url }) { i, pr ->
                Focusable(onClick = { mem[key] = i; resumeContinue(ctx, nav, pr, false) }, onMenu = { mem[key] = i; menu = pr }, onFocus = { mem[key] = i },
                    focusRequester = if (i == start) fr else null, shape = Rnd(14.dp), normal = Color.Transparent, focused = Color.Transparent,
                    focusBorderColor = Color.White, zoom = 1.04f, modifier = Modifier.width(200.dp).aspectRatio(2f / 3f)) { _ ->
                    OnyxImage(pr.poster, "cw:" + pr.url, Modifier.fillMaxSize().clip(Rnd(14.dp)), maxW = 400)
                    Box(Modifier.fillMaxSize().clip(Rnd(14.dp)).background(Brush.verticalGradient(0.55f to Color(0x00000000), 1f to Color(0xE6000000))))
                    Column(Modifier.align(Alignment.BottomCenter).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (pr.poster == null) T(cleanTitle(pr.series ?: pr.title).first, 15.sp, C.Text, FontWeight.SemiBold, maxLines = 2)
                        val line = listOfNotNull(if (pr.season != null && pr.episode != null) "S${pr.season} • E${pr.episode}" else null, leftText(pr)?.let { "($it)" }).joinToString("  ")  // i18n-ignore
                        if (line.isNotBlank()) T(line, 13.sp, C.Text, maxLines = 1)
                        ThinBar(pr.fraction, Color.White, Modifier.fillMaxWidth(), 4.dp)
                    }
                }
            }
        }
        T("OK: nastavi · Drži OK: opcije", 13.sp, C.Muted, modifier = Modifier.padding(start = 8.dp))
    }
    LaunchedEffect(list.size) { delay(60); fr.tryFocus() }
    menu?.let { pr ->
        val ep = if (pr.season != null && pr.episode != null) " – S${pr.season} • E${pr.episode}" else ""  // i18n-ignore
        Popup(cleanTitle(pr.series ?: pr.title).first, { menu = null }) {
            OptionRow(tr("Nastavi") + ep, R.drawable.lc_play) { menu = null; resumeContinue(ctx, nav, pr, false) }
            OptionRow(tr("Pusti od početka") + ep, R.drawable.lc_rotate_ccw) { menu = null; resumeContinue(ctx, nav, pr, true) }
            OptionRow("Ukloni iz „Nastavi gledati“", R.drawable.lc_trash_2) {
                menu = null; ContinueHidden.hide(pr.url)
                Toast.makeText(ctx, tr("Uklonjeno iz „Nastavi gledati“"), Toast.LENGTH_SHORT).show()
            }
        }
    }
}

/* ------------------------------------------------------------ Series › Streaming */

/** ROTOR 14: Series › Streaming — the services on the rotor on the left (logo + name), the committed service's series
 *  on the right (shared four-poster pager). OK commits a service, RIGHT enters its posters, LEFT on the first column
 *  or BACK returns to the services. Only one side owns the focus. */
@Composable
private fun StreamingTwoPane(p: Playlist, mem: HashMap<String, Int>, nav: Nav) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val SERVICES = rememberServices(p, true) ?: run { Box(Modifier.fillMaxSize().padding(start = 40.dp, top = 40.dp)) { T(tr("Tražim servise…"), 18.sp, Rot.Soft) }; return }
    if (SERVICES.isEmpty()) { Box(Modifier.fillMaxSize().padding(start = 40.dp, top = 40.dp)) {
        T(tr(if (!Tmdb.enabled()) "Ova lista trenutno nije dostupna" else "U tvojoj playlisti nema serija streaming servisa"), 18.sp, Rot.Soft) }; return }
    var sel by remember { mutableStateOf(SERVICES.getOrNull(mem["st"] ?: 0)?.name ?: SERVICES[0].name) }
    var committed by remember { mutableStateOf(SERVICES.getOrNull(mem["stc"] ?: -1)?.name) }
    var inContent by remember { mutableStateOf(false) }
    val rotorFr = remember { FocusRequester() }
    val ctl = remember { PagerCtl(0) }
    androidx.activity.compose.BackHandler(enabled = inContent) { inContent = false; scope.launch { delay(40); rotorFr.tryFocus() } }
    val svc = SERVICES.firstOrNull { it.name == committed }
    val items by load(svc?.name) { svc?.let { s -> VodMatch.match(p, true, "svc:" + s.name, (Tmdb.network(s.networks) + Tmdb.provider(s.providers)).distinctBy { it.id }) } ?: emptyList() }
    fun enter(): Boolean {
        val ok = (items as? Load.Ok)?.value?.isNotEmpty() == true
        if (ok) { inContent = true; scope.launch { delay(30); ctl.focus() } }
        return ok
    }
    Row(Modifier.fillMaxSize()) {
        // owner 30.11.: the arc from corner to corner of the TV, bigger service logos
        Box(Modifier.fillMaxWidth(if (Nd.on) .30f else .30f).fillMaxHeight()) { androidx.compose.runtime.CompositionLocalProvider(LocalWindowArc provides true) {  // owner 30.12.: PARAMOUNT whole
            Rotor(SERVICES.map { s -> RotorItem(s.name, s.name, lead = { d -> ServiceLogo(s, d * 1.1f) }, check = if (s.name == committed) true else null) },
                sel, onSelect = { sel = it.id; mem["st"] = SERVICES.indexOfFirst { s -> s.name == it.id } },
                rowsWidth = .92f, focusRequester = rotorFr, scale = if (Nd.on) 1f else 1.08f,
                onActivate = { a -> committed = a.id; mem["stc"] = SERVICES.indexOfFirst { s -> s.name == a.id }; ctl.idx = 0; ctl.page = 0 },
                onRight = { if (sel == committed) enter() else false })
        } }
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = if (Nd.on) 30.dp else 24.dp, end = if (Nd.on) 0.dp else 12.dp, top = 4.dp)) {
            if (svc == null) { T(tr("Izaberi servis i pritisni OK"), 18.sp, Rot.Soft); return@Column }
            val n = (items as? Load.Ok)?.value?.size
            T(svc.name + (n?.let { "  |  " + trf("Serije (%s)", it) } ?: ""), if (Nd.on) 18.sp else 28.sp, Rot.Text, FontWeight.SemiBold, maxLines = 1)  // i18n-ignore
            Spacer(Modifier.height(if (Nd.on) 8.dp else 14.dp))
            when (val st = items) {
                is Load.Loading -> T(tr("Učitavam…"), 15.sp, Rot.Soft)
                is Load.Err -> T(tr("Nije se učitalo"), 15.sp, Rot.Soft)
                is Load.Ok -> if (st.value.isEmpty()) T(tr(if (!Tmdb.enabled()) "Ova lista trenutno nije dostupna" else "U tvojoj playlisti nema serija ovog servisa"), 15.sp, Rot.Soft)
                    else PosterPager(st.value, ctl, Modifier.fillMaxWidth().weight(1f), cols = if (Nd.on) 3 else 4,
                        onLeftEdge = { inContent = false; scope.launch { delay(30); rotorFr.tryFocus() }; true }) { _, v -> v.open(nav) }
            }
        }
    }
}

@Composable
internal fun ServiceLogo(s: Service, d: androidx.compose.ui.unit.Dp) {
    val logo by produceState<String?>(null, s.networks) { value = try { Tmdb.providerLogo(s.providers) ?: Tmdb.networkLogo(s.networks) } catch (_: Exception) { null } }
    if (logo != null) coil.compose.AsyncImage(model = logo, contentDescription = s.name, contentScale = ContentScale.Fit, modifier = Modifier.size(d * 1.25f, d))
    else Ico(R.drawable.lc_tv, d * .8f, Rot.Text)
}

/** The category the title was opened from (for the breadcrumb of the movie / series view). */
fun vodCrumb(series: Boolean): String? = when (val t = VodMemory.stack[if (series) "series" else "vod"]?.lastOrNull()) {
    is VL.Gallery -> t.title; is VL.Svc -> t.s.name; VL.Streaming -> "Streaming"; is VL.Pane -> t.title; else -> null
}


/** ▲ ▼ in the poster gallery: the focused row always lands with its top at the same place (one row per step, animated),
 *  instead of the default "scroll as little as possible", which left rows half visible. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
class RowSnap(private val padPx: Float) : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> =
        androidx.compose.animation.core.tween(140, easing = androidx.compose.animation.core.FastOutSlowInEasing)
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - padPx
}
