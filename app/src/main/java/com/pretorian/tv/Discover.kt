package com.pretorian.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/* =====================================================================================================================
 * 3.0.2.3 (owner 30.11.): more ways into Movies and Series — Movies › Streaming, Top rated with filters, Collections /
 * Franchises, Because you watched, Series › New episodes. Every list shows ONLY titles that are in the playlist.
 * Speed: lists come from TMDB (kept on the box), are matched to the catalogue in ONE database pass per list, kept for a
 * day, and the heavy ones are prepared in the background while the remote is still.
 * =================================================================================================================== */

/** the streaming services of Movies › Streaming (TMDB watch-provider ids; films only) */
val MOVIE_SERVICES = listOf(
    Service("Netflix", "", "8"), Service("Prime Video", "", "9%7C119"), Service("Disney+", "", "337"),  // i18n-ignore
    Service("Apple TV+", "", "350"), Service("HBO Max", "", "1899%7C384"), Service("Paramount+", "", "531"),  // i18n-ignore
    Service("SkyShowtime", "", "1773"), Service("WOW", "", "30"), Service("Starz", "", "43"),  // i18n-ignore
    Service("AMC+", "", "526"), Service("Hulu", "", "15"), Service("Peacock", "", "386"),  // i18n-ignore
)

/** one entry on the left of a two-pane list */
class PaneGroup(val id: String, val name: String, val icon: Int? = null, val svc: Service? = null, val line: String? = null)

/**
 * The shared two-pane of these lists (same rules as Series › Streaming): the groups on the rotor on the left (arc from
 * corner to corner, full names), OK commits a group, its posters on the right (four whole posters per row, real poster
 * when the provider's picture is missing or not a poster). RIGHT enters the posters, LEFT on the first column or BACK
 * returns. [onAction] handles rows that are filters, not groups (returns true).
 */
@Composable
fun GroupTwoPane(groups: List<PaneGroup>, mem: HashMap<String, Int>, memKey: String, nav: Nav, header: (PaneGroup, Int?) -> String,
                 empty: String, waiting: String? = null, loadKey: Any? = null, onAction: ((PaneGroup) -> Boolean)? = null,
                 loader: suspend (PaneGroup) -> List<VItem>) {
    val scope = rememberCoroutineScope()
    if (groups.isEmpty()) { Box(Modifier.fillMaxSize().padding(start = 40.dp, top = 40.dp)) { T(tr(waiting ?: empty), 18.sp, Rot.Soft) }; return }
    var sel by remember { mutableStateOf(groups.getOrNull(mem[memKey] ?: 0)?.id ?: groups[0].id) }
    var committed by remember { mutableStateOf(groups.getOrNull(mem["$memKey.c"] ?: -1)?.id) }
    var inContent by remember { mutableStateOf(false) }
    val rotorFr = remember { FocusRequester() }
    val ctl = remember { PagerCtl(0) }
    androidx.activity.compose.BackHandler(enabled = inContent) { inContent = false; scope.launch { delay(40); rotorFr.tryFocus() } }
    val g = groups.firstOrNull { it.id == committed }
    val items by load(g?.id, loadKey) { g?.let { loader(it) } ?: emptyList() }
    fun enter(): Boolean {
        val ok = (items as? Load.Ok)?.value?.isNotEmpty() == true
        if (ok) { inContent = true; scope.launch { delay(30); ctl.focus() } }
        return ok
    }
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth(.30f).fillMaxHeight()) { androidx.compose.runtime.CompositionLocalProvider(LocalWindowArc provides true) {
            Rotor(groups.map { x -> RotorItem(x.id, x.name, icon = if (x.svc == null) x.icon else null,
                    lead = x.svc?.let { s -> @Composable { d: Dp -> ServiceLogo(s, d * 1.1f) } }, value = x.line,
                    check = if (x.id == committed) true else null) },
                sel, onSelect = { sel = it.id; mem[memKey] = groups.indexOfFirst { x -> x.id == it.id } },
                rowsWidth = .92f, focusRequester = rotorFr, scale = 1.3f,
                onActivate = { a -> val x = groups.firstOrNull { it.id == a.id } ?: return@Rotor
                    if (onAction?.invoke(x) == true) return@Rotor
                    committed = a.id; mem["$memKey.c"] = groups.indexOf(x); ctl.idx = 0; ctl.page = 0 },
                onRight = { if (sel == committed) enter() else false })
        } }
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 24.dp, end = 12.dp, top = 4.dp)) {
            if (g == null) { T(tr("Izaberi i pritisni OK"), 18.sp, Rot.Soft); return@Column }
            T(header(g, (items as? Load.Ok)?.value?.size), 28.sp, Rot.Text, FontWeight.SemiBold, maxLines = 1)
            Spacer(Modifier.height(14.dp))
            when (val st = items) {
                is Load.Loading -> T(tr("Učitavam…"), 15.sp, Rot.Soft)
                is Load.Err -> T(tr("Nije se učitalo"), 15.sp, Rot.Soft)
                is Load.Ok -> if (st.value.isEmpty()) T(tr(if (!Tmdb.enabled()) "Ova lista trenutno nije dostupna" else empty), 15.sp, Rot.Soft)
                    else PosterPager(st.value, ctl, Modifier.fillMaxWidth().weight(1f),
                        onLeftEdge = { inContent = false; scope.launch { delay(30); rotorFr.tryFocus() }; true }) { _, v -> v.open(nav) }
            }
        }
    }
}

/* ------------------------------------------------------------------------------------------------ Movies › Streaming */

@Composable
fun MovieStreamingPane(p: Playlist, mem: HashMap<String, Int>, nav: Nav) {
    GroupTwoPane(MOVIE_SERVICES.map { PaneGroup(it.name, it.name, svc = it) }, mem, "mst", nav,
        header = { g, n -> g.name + (n?.let { "  |  " + trf("Filmovi (%s)", it) } ?: "") },  // i18n-ignore
        empty = "U tvojoj playlisti nema filmova ovog servisa") { g ->
        val s = MOVIE_SERVICES.first { it.name == g.id }
        VodMatch.match(p, false, "msvc:" + s.name, Tmdb.providerMovies(s.providers))  // i18n-ignore
    }
}

/* ------------------------------------------------------------------------------------------------------- Top rated */

object TopFilter {
    val VOTES = listOf(8, 7, 9)
    /** null = every year */
    val YEARS: List<Pair<Int?, Int?>> = listOf(null to null, 2020 to null, 2010 to 2019, 2000 to 2009, null to 1999)
    val YEAR_NAMES = listOf("sve", "2020 i novije", "2010–2019", "2000–2009", "prije 2000")
    val MOVIE_GENRES = listOf(0 to "Svi žanrovi", 28 to "Akcija", 12 to "Avantura", 16 to "Animirani", 35 to "Komedija", 80 to "Kriminalistički",
        99 to "Dokumentarni", 18 to "Drama", 10751 to "Porodični", 14 to "Fantastika", 36 to "Historijski", 27 to "Horor", 9648 to "Misterija",
        10749 to "Romantični", 878 to "Naučna fantastika", 53 to "Triler", 10752 to "Ratni")
    val TV_GENRES = listOf(0 to "Svi žanrovi", 10759 to "Akcija i avantura", 16 to "Animirani", 35 to "Komedija", 80 to "Kriminalistički",
        99 to "Dokumentarni", 18 to "Drama", 10751 to "Porodični", 10762 to "Za djecu", 9648 to "Misterija", 10765 to "Naučna fantastika i fantastika",
        10768 to "Rat i politika")
    var vote by mutableIntStateOf(0)
    var year by mutableIntStateOf(0)

    suspend fun load(p: Playlist, series: Boolean, genre: Int): List<VItem> = withContext(Dispatchers.IO) {
        val v = VOTES[vote]; val (from, to) = YEARS[year]
        if (Tmdb.enabled()) {
            VodMatch.match(p, series, "top:$v:$year:$genre", Tmdb.topRated(series, v, from, to, genre.takeIf { it > 0 }))  // i18n-ignore
        } else {
            // no TMDB key: the provider's own ratings, newest filter by the year in the name; genre is not known then
            CatalogDb.topRated(p.id, if (series) "series" else "vod", v.toDouble()).filter { r ->  // i18n-ignore
                val y = cleanTitle(r.n).second?.toIntOrNull()
                (from == null || (y != null && y >= from)) && (to == null || (y != null && y <= to))
            }.map { r -> VItem(r.id, r.n, r.i, r.r, r.u, series, p.id) }
        }
    }
}

@Composable
fun TopRatedPane(p: Playlist, series: Boolean, mem: HashMap<String, Int>, nav: Nav) {
    val v = TopFilter.VOTES[TopFilter.vote]
    val genres = if (series) TopFilter.TV_GENRES else TopFilter.MOVIE_GENRES
    val groups = buildList {
        add(PaneGroup(F_VOTE, trf("Ocjena: %s–10", v), R.drawable.lc_star, line = tr("OK mijenja")))
        add(PaneGroup(F_YEAR, tr("Godina") + ": " + tr(TopFilter.YEAR_NAMES[TopFilter.year]), R.drawable.lc_calendar, line = tr("OK mijenja")))
        // the genre is only known with TMDB; without a key, one list of the provider's best-rated titles
        if (Tmdb.enabled()) genres.forEach { (id, n) -> add(PaneGroup("g:$id", tr(n), R.drawable.lc_layers)) }  // i18n-ignore
        else add(PaneGroup("g:0", tr("Svi žanrovi"), R.drawable.lc_layers))  // i18n-ignore
    }
    GroupTwoPane(groups, mem, if (series) "topS" else "topM", nav,  // i18n-ignore
        header = { g, n -> trf("Ocjena %s+", v) + " · " + g.name + (n?.let { " ($it)" } ?: "") },  // i18n-ignore
        empty = "Nema naslova s ovom ocjenom u tvojoj playlisti", loadKey = TopFilter.vote * 10 + TopFilter.year,
        onAction = { g -> when (g.id) {
            F_VOTE -> { TopFilter.vote = (TopFilter.vote + 1) % TopFilter.VOTES.size; true }
            F_YEAR -> { TopFilter.year = (TopFilter.year + 1) % TopFilter.YEARS.size; true }
            else -> false
        } }) { g -> TopFilter.load(p, series, g.id.removePrefix("g:").toIntOrNull() ?: 0) }
}
private const val F_VOTE = "f:vote"  // i18n-ignore
private const val F_YEAR = "f:year"  // i18n-ignore

/* ------------------------------------------------------------------------------------------- Collections / franchises */

object Franchise {
    /** film collections, searched on TMDB by name; "Marvel" is the Marvel Studios catalogue */
    val MOVIES = listOf("Marvel", "Harry Potter", "James Bond", "Fast & Furious", "Star Wars", "The Lord of the Rings", "The Hobbit",  // i18n-ignore
        "Mission: Impossible", "Jurassic Park", "John Wick", "The Matrix", "Pirates of the Caribbean", "Indiana Jones", "Back to the Future",  // i18n-ignore
        "The Terminator", "Die Hard", "Rocky", "Creed", "The Hunger Games", "Transformers", "The Dark Knight", "The Godfather", "Alien",  // i18n-ignore
        "Toy Story", "Shrek", "Despicable Me", "Minions", "Ice Age", "Kung Fu Panda", "Madagascar", "Cars", "Frozen", "Finding Nemo",  // i18n-ignore
        "The Twilight", "X-Men", "Deadpool", "The Bourne", "Ocean's", "Men in Black", "Home Alone", "The Conjuring", "Insidious", "Saw",  // i18n-ignore
        "Scream", "Halloween", "Planet of the Apes", "Mad Max", "Bad Boys", "Rush Hour", "Taken", "The Expendables", "Kill Bill", "Dune",  // i18n-ignore
        "Avatar", "Jumanji", "Night at the Museum", "Paddington", "Now You See Me", "Sherlock Holmes", "The Equalizer", "Ghostbusters",  // i18n-ignore
        "Austin Powers", "Resident Evil", "Underworld", "Godzilla", "Venom", "Spider-Man", "The Purge", "Pitch Perfect", "Hotel Transylvania")  // i18n-ignore
    /** series franchises: the names that belong to them (a show counts when its title contains one of them) */
    val SERIES: List<Pair<String, List<String>>> = listOf(
        "Star Trek" to listOf("Star Trek"),  // i18n-ignore
        "Star Wars" to listOf("Star Wars", "The Mandalorian", "Andor", "The Book of Boba Fett", "Obi-Wan Kenobi", "Ahsoka", "The Acolyte", "Skeleton Crew"),  // i18n-ignore
        "Marvel" to listOf("Marvel", "WandaVision", "Loki", "Hawkeye", "Moon Knight", "She-Hulk", "Secret Invasion", "Agatha All Along", "Daredevil",  // i18n-ignore
            "Jessica Jones", "Luke Cage", "Iron Fist", "The Punisher", "The Defenders", "The Falcon and the Winter Soldier"),  // i18n-ignore
        "DC" to listOf("Arrow", "The Flash", "Supergirl", "Legends of Tomorrow", "Superman & Lois", "Peacemaker", "Titans", "Doom Patrol", "Gotham", "The Penguin"),  // i18n-ignore
        "Game of Thrones" to listOf("Game of Thrones", "House of the Dragon", "A Knight of the Seven Kingdoms"),  // i18n-ignore
        "The Walking Dead" to listOf("The Walking Dead"),  // i18n-ignore
        "Breaking Bad" to listOf("Breaking Bad", "Better Call Saul"),  // i18n-ignore
        "Yellowstone" to listOf("Yellowstone", "1883", "1923"),  // i18n-ignore
        "The Boys" to listOf("The Boys", "Gen V"),  // i18n-ignore
        "NCIS" to listOf("NCIS"), "CSI" to listOf("CSI"), "Law & Order" to listOf("Law & Order"), "FBI" to listOf("FBI"),  // i18n-ignore
        "Chicago" to listOf("Chicago Fire", "Chicago P.D.", "Chicago Med"),  // i18n-ignore
        "9-1-1" to listOf("9-1-1"), "Grey's Anatomy" to listOf("Grey's Anatomy", "Station 19"),  // i18n-ignore
        "Dexter" to listOf("Dexter"), "Stargate" to listOf("Stargate"), "The Witcher" to listOf("The Witcher"),  // i18n-ignore
        "Pretty Little Liars" to listOf("Pretty Little Liars"), "Doctor Who" to listOf("Doctor Who", "Torchwood"),  // i18n-ignore
    )
    /** the groups found in the playlist (name → how many titles), filled in the background; kept on the box */
    val readyMovies = mutableStateListOf<Pair<String, Int>>()
    val readySeries = mutableStateListOf<Pair<String, Int>>()
    @Volatile private var running = false

    private fun file(series: Boolean, p: Playlist) = DiskKv.file("fr_ready_" + (if (series) "s_" else "m_") + p.id)  // i18n-ignore
    fun loadReady(p: Playlist, series: Boolean) {
        val list = if (series) readySeries else readyMovies
        if (list.isNotEmpty()) return
        try { val o = org.json.JSONObject(DiskKv.read(file(series, p)) ?: return)
            val a = o.getJSONArray("l"); list.addAll((0 until a.length()).map { val x = a.getJSONObject(it); x.str("n") to x.optInt("c") }) } catch (_: Exception) {}
    }

    suspend fun items(p: Playlist, series: Boolean, name: String): List<VItem> = withContext(Dispatchers.IO) {
        val hits = if (series) Tmdb.franchiseTv(name, SERIES.firstOrNull { it.first == name }?.second ?: listOf(name))
            else if (name == "Marvel") Tmdb.companyMovies(420) else Tmdb.collection(name)  // i18n-ignore
        VodMatch.match(p, series, "fr:" + name, hits)  // i18n-ignore
    }

    /** checks every collection / franchise once a day in the background (remote still, nothing playing): only the ones
     *  with at least two titles in the playlist are shown */
    suspend fun prepare(p: Playlist, series: Boolean) {
        if (running || !Tmdb.enabled()) return
        val f = file(series, p)
        try { val o = org.json.JSONObject(DiskKv.read(f) ?: "{}"); if (System.currentTimeMillis() - o.optLong("at") < 86_400_000L) { loadReady(p, series); return } } catch (_: Exception) {}
        running = true
        try {
            val names = if (series) SERIES.map { it.first } else MOVIES
            val found = ArrayList<Pair<String, Int>>()
            for (n in names) {
                UserIdle.await()
                if (Work.playing() || Import.busy()) return
                val c = try { items(p, series, n).size } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { 0 }
                if (c >= 2) { found += n to c; val list = if (series) readySeries else readyMovies; if (list.none { it.first == n }) list.add(n to c) }
                delay(1_500)
            }
            val a = org.json.JSONArray(); found.forEach { a.put(org.json.JSONObject().put("n", it.first).put("c", it.second)) }
            DiskKv.write(f, org.json.JSONObject().put("at", System.currentTimeMillis()).put("l", a).toString())
            val list = if (series) readySeries else readyMovies
            list.clear(); list.addAll(found)
        } finally { running = false }
    }
}

@Composable
fun FranchisePane(p: Playlist, series: Boolean, mem: HashMap<String, Int>, nav: Nav) {
    LaunchedEffect(series) { Franchise.loadReady(p, series); Franchise.prepare(p, series) }
    val ready = if (series) Franchise.readySeries else Franchise.readyMovies
    GroupTwoPane(ready.map { (n, c) -> PaneGroup(n, n, R.drawable.lc_layers, line = "$c") }, mem, if (series) "frS" else "frM", nav,  // i18n-ignore
        header = { g, n -> g.name + (n?.let { "  |  " + trf(if (series) "Serije (%s)" else "Filmovi (%s)", it) } ?: "") },  // i18n-ignore
        empty = "Nijedan naslov ove kolekcije nije u tvojoj playlisti",
        waiting = if (!Tmdb.enabled()) "Ova lista trenutno nije dostupna" else "Kolekcije se pripremaju u pozadini, za koji trenutak su ovdje.") { g ->
        Franchise.items(p, series, g.id)
    }
}

/* ------------------------------------------------------------------------------------------------ Because you watched */

@Composable
fun BecausePane(p: Playlist, series: Boolean, mem: HashMap<String, Int>, nav: Nav) {
    val ctx = LocalContext.current
    // the last titles you watched (a series once, not per episode), newest first
    val watched = remember(Watch.rev) { Watch.history(ctx).filter { (it.series != null) == series }
        .map { cleanTitle(it.series ?: it.title).first }.filter { it.isNotBlank() }.distinct().take(10) }
    GroupTwoPane(watched.map { PaneGroup(it, it, if (series) R.drawable.lc_tv else R.drawable.lc_film) }, mem, if (series) "becS" else "becM", nav,  // i18n-ignore
        header = { g, n -> trf("Zato što si gledao: %s", g.name) + (n?.let { " ($it)" } ?: "") },  // i18n-ignore
        empty = "Nema preporuka iz tvoje playliste za ovaj naslov",
        waiting = if (series) "Pogledaj neku seriju i ovdje dobijaš preporuke." else "Pogledaj neki film i ovdje dobijaš preporuke.") { g ->
        val hits = if (series) Tmdb.similarTv(g.id) else Tmdb.similar(g.id)
        val seen = Watch.history(ctx).map { FreeMeta.key(cleanTitle(it.series ?: it.title).first) }.toSet()
        VodMatch.match(p, series, "bec:" + g.id, hits).filter { FreeMeta.key(cleanTitle(it.name).first) !in seen }  // i18n-ignore
    }
}
