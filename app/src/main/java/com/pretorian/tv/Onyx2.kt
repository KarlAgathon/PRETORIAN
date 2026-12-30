package com.pretorian.tv

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/* ============================================================== small pieces of the new look */

/** Glass panel: a see-through box with a thin line around it. */
fun Modifier.glass(r: Dp = 18.dp): Modifier = when (Look.theme) {
    "liquid" -> this.clip(Rnd(r)).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x14FFFFFF))))
        .border(1.dp, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0x66FFFFFF), Color(0x1AFFFFFF))), Rnd(r))
    "classic" -> this.clip(Rnd(r)).background(C.Tile)
    "reddawn" -> this.clip(Rnd(r)).background(C.Tile).border(1.dp, C.Line, Rnd(r))
    "papir" -> this.clip(Rnd(r)).background(Color.White).border(1.dp, C.Line, Rnd(r))
    // Settings › Appearance › Transparency: 0 % = fuller panels, 50 % = almost only the frame
    else -> this.clip(Rnd(r)).background((100 - Look.opacity).coerceIn(0, 50).let { t -> if (C.IsLight) Color.Black.copy(alpha = 0.09f - t * 0.0015f) else Color.White.copy(alpha = 0.12f - t * 0.002f) }).border(1.dp, C.Line, Rnd(r))
}

/** Small spaced capitals above a block ("MOJE", "KATEGORIJE PROVIDERA"). */
@Composable
fun Kicker(t: String, color: Color = C.Muted, size: TextUnit = 10.sp, modifier: Modifier = Modifier) {
    Text(tr(t).uppercase(), style = TextStyle(fontFamily = Inter, fontSize = size, color = color, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp),
        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = modifier)
}

/** What is on now, per channel, kept until the show ends (asked only for the rows you see, three at a time). */
object NowCache {
    private val m = HashMap<String, EpgItem>()
    private val none = HashMap<String, Long>()
    val gate = Semaphore(3)
    fun get(url: String): EpgItem? = synchronized(m) { m[url]?.takeIf { it.end > System.currentTimeMillis() } }
    fun put(url: String, e: EpgItem?) = synchronized(m) { if (e != null) m[url] = e else none[url] = System.currentTimeMillis() }
    fun empty(url: String) = synchronized(m) { (none[url] ?: 0L) > System.currentTimeMillis() - 10 * 60_000L }
    fun drop(url: String) = synchronized(m) { m.remove(url); none.remove(url); Unit }
    fun clear() = synchronized(m) { m.clear(); none.clear() }
}

@Composable
fun nowOf(ch: Channel, wait: Long = 400): EpgItem? {
    val ctx = LocalContext.current
    val v by produceState(NowCache.get(ch.url), ch.url, EpgShift.rev) {
        if (value != null || NowCache.empty(ch.url)) return@produceState
        delay(wait)   // while you scroll fast nothing is asked
        val p = Store.byId(ctx, ch.pid) ?: return@produceState
        val now = System.currentTimeMillis()
        val e = NowCache.gate.withPermit { try { Repo.epg(p, ch, 3) } catch (e: Exception) { emptyList() } }.firstOrNull { it.start <= now && it.end > now }
        NowCache.put(ch.url, e); value = e
    }
    return v
}

/** what is on now and the next shows of a channel (for the wide channel list); asked only after a short pause while scrolling */
object NextCache { val m = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<EpgItem>>>() }
@Composable
fun ThinBar(f: Float, color: Color, modifier: Modifier = Modifier, h: Dp = 2.dp) {
    Box(modifier.height(h).clip(Pill).background(C.Line)) { Box(Modifier.fillMaxWidth(f.coerceIn(0.02f, 1f)).fillMaxHeight().background(color)) }
}

/* ============================================================== TV */
/** Which playlists are unfolded in TV (only for this run of the app; with several playlists all start folded). */
object TvFold {
    val open = HashSet<String>()
    fun toggle(id: String) { if (!open.remove(id)) open.add(id) }
}

@Composable
fun OnyxSearch(nav: Nav) {
    val ctx = LocalContext.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // back from a film, series or channel: the same search, the same column, the focus on the results
    val back = remember { SearchMem.q.isNotBlank() }
    var q by remember { mutableStateOf(SearchMem.q) }
    var query by remember { mutableStateOf(SearchMem.q.trim()) }
    var pick by remember { mutableStateOf<Hit?>(null) }
    val fr = remember { FocusRequester() }
    val firstFr = remember { FocusRequester() }
    var jump by remember { mutableIntStateOf(if (back) 1 else 0) }
    LaunchedEffect(q) { SearchMem.q = q; delay(250); query = q.trim() }
    val voice = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { q = it; query = it.trim(); SearchHistory.add(it); jump++ }
    }
    // what you searched for stays in "Recent searches" (also when you leave with a result open)
    val lastQuery = androidx.compose.runtime.rememberUpdatedState(query)
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { SearchHistory.add(lastQuery.value) } }
    val chIdx by load(Unit) { SearchIndex.channels(ctx) }
    val vodIdx by load(Unit) { SearchIndex.movies(ctx) }
    val serIdx by load(Unit) { SearchIndex.shows(ctx) }
    @Composable
    fun hitsOf(idx: Load<List<SearchIndex.Item>>, max: Int): State<List<Hit>> = produceState(emptyList<Hit>(), query, idx) {
        // results from the first letter (approved)
        value = if (query.isEmpty()) emptyList() else (idx as? Load.Ok)?.value?.let { SearchIndex.find(it, query, max) } ?: emptyList()
    }
    val chHits by hitsOf(chIdx, 30)
    val vodHits by hitsOf(vodIdx, 30)
    val serHits by hitsOf(serIdx, 30)
    val busy = chIdx is Load.Loading || vodIdx is Load.Loading || serIdx is Load.Loading
    // focus moves to the results only right after Search/Done or a recent search, never while typing
    val anyNow = androidx.compose.runtime.rememberUpdatedState(chHits.isNotEmpty() || vodHits.isNotEmpty() || serHits.isNotEmpty())
    val qNow = androidx.compose.runtime.rememberUpdatedState(q)
    LaunchedEffect(jump) {
        if (jump == 0) return@LaunchedEffect
        val at = qNow.value
        repeat(50) { if (qNow.value != at) return@LaunchedEffect; if (anyNow.value) { firstFr.tryFocus(); return@LaunchedEffect }; delay(100) }
    }
    val only = SearchOnly.only
    var favAsk by remember { mutableStateOf<Channel?>(null) }
    var chMenu by remember { mutableStateOf<Channel?>(null) }
    fun longOk(h: Hit) {
        // 3.0.0.8 (owner): long OK on a channel opens the same channel menu as everywhere else (nothing happens by itself)
        if (h is Hit.Ch) chMenu = h.ch else pick = h
    }

    val sScope = androidx.compose.runtime.rememberCoroutineScope()
    val scopeFr = remember { FocusRequester() }
    // owner 30.12.: from the field and its buttons every direction goes on — ◀ to the parts on the left, ▼ to the results
    fun Modifier.searchNav(isField: Boolean) = onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (e.key) {
            Key.DirectionDown -> try { firstFr.requestFocus(); true } catch (_: Exception) { false }
            Key.DirectionLeft -> if (only == null && (!isField || q.isEmpty())) { try { scopeFr.requestFocus(); true } catch (_: Exception) { false } } else false
            else -> false
        }
    }
    // ROTARY 2027 Smart Search (spec 06/06c): the five categories on the shared rotor on the left (not inside a section search)
    Row(Modifier.fillMaxSize()) {
    if (only == null) Box(Modifier.fillMaxWidth(if (Nd.on) .30f else .27f).fillMaxHeight()) {
        // NEW DAWN (owner 29.12.): how many were found stands beside each part, and "Obriši pretragu" is reachable here
        // owner 30.12.2026 (approved mockup): CAPITALS like TV, a count beside every part ("—" before searching),
        // the parts with nothing found greyed; clearing is the OBRIŠI button in the field (no extra row here)
        fun n(x: Int) = if (Nd.on) (if (query.isEmpty()) "—" else if (x >= 30) "30+" else x.toString()) else null  // i18n-ignore
        val setN = remember(query) { if (query.isEmpty()) 0 else SettingsSearchIndex.find(query).size }
        fun d(x: Int) = Nd.on && query.isNotEmpty() && x == 0
        val scopes = listOf(RotorItem("tv", tr("TV"), R.drawable.lc_tv, value = n(chHits.size), dim = d(chHits.size)),
            RotorItem("vod", tr("Filmovi"), R.drawable.lc_film, value = n(vodHits.size), dim = d(vodHits.size)),
            RotorItem("series", tr("Serije"), R.drawable.lc_layers, value = n(serHits.size), dim = d(serHits.size)),
            RotorItem("sport", tr("Sport"), R.drawable.lc_trophy, value = if (Nd.on && query.isEmpty()) "—" else null),  // i18n-ignore
            RotorItem("settings", tr("Postavke"), R.drawable.lc_settings, value = n(setN), dim = d(setN))) +
            (if (!Nd.on && q.isNotEmpty()) listOf(RotorItem("clear", tr("Obriši pretragu"), R.drawable.lc_x)) else emptyList())
        androidx.compose.runtime.CompositionLocalProvider(LocalNdCaps provides Nd.on) {
        Rotor(scopes, SearchScope.cur, focusRequester = scopeFr, onSelect = { if (it.id != "clear") { SearchScope.cur = it.id; SearchMem.open = it.id } }, autoFocus = false, rowsWidth = .80f,
            onActivate = { a -> if (a.id == "clear") { SearchHistory.add(q); q = ""; query = ""; SearchMem.clear() }; sScope.launch { fr.tryFocus() } },
            onRight = { sScope.launch { fr.tryFocus() }; true })
        }
    }
    // owner 29.12.: in NEW DAWN the search uses the width of the screen (less margin, so the posters can be bigger)
    Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = if (Nd.on) 4.dp else 28.dp), verticalArrangement = Arrangement.spacedBy(if (Nd.on) 6.dp else 10.dp)) {
        // the big search field, with the microphone
        // owner 29.12. (approved picture): NEW DAWN — a slim see-through glass field with square corners, not a big blue pill
        Row(Modifier.fillMaxWidth().padding(top = if (Nd.on) 2.dp else 6.dp).height(52.dp)
            .then(if (Nd.on) Modifier.clip(Rnd(10.dp)).background(Color(0x40000000)).border(1.dp, Color.White.copy(alpha = .35f), Rnd(10.dp))
                  else Modifier.clip(Pill).background(C.Rail).border(1.dp, C.Line, Pill)),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.padding(start = 18.dp)) { Ico(R.drawable.lc_search, 18.dp, C.Text) }
            androidx.compose.foundation.text.BasicTextField(q, { q = it }, singleLine = true,
                textStyle = TextStyle(fontFamily = Inter, fontSize = 18.sp, color = C.Text, fontWeight = FontWeight.SemiBold),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(C.RedText),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search, autoCorrectEnabled = false),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { query = q.trim(); SearchHistory.add(q); keyboard?.hide(); jump++ }),
                modifier = Modifier.weight(1f).padding(horizontal = 14.dp).focusRequesterSafe(fr).searchNav(true),
                decorationBox = { inner -> Box { if (q.isEmpty()) T(if (Nd.on) "Traži kanale, filmove, serije…" else "TV kanal, film, serija ili tim", 16.sp, C.Muted, maxLines = 1); inner() } })
            // clear the search
            if (q.isNotEmpty()) Focusable(onClick = { SearchHistory.add(q); q = ""; query = ""; SearchMem.clear(); try { fr.requestFocus() } catch (_: Exception) {} }, shape = if (Nd.on) Rnd(8.dp) else Pill, normal = Color.Transparent, focused = if (Nd.on) Nd.GlassFill else C.CardHi,
                focusBorderColor = if (Nd.on) Color.White else null, zoom = 1f, modifier = Modifier.padding(end = 6.dp).height(if (Nd.on) 36.dp else 40.dp)
                    .then(if (Nd.on) Modifier.border(1.dp, Color.White.copy(alpha = .3f), Rnd(8.dp)) else Modifier).searchNav(false)) { _ ->
                Row(Modifier.align(Alignment.Center).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Ico(R.drawable.lc_x, 16.dp, if (Nd.on) Nd.Text else C.Muted); T(if (Nd.on) tr("Obriši").uppercase() else "Obriši", 13.sp, if (Nd.on) Nd.Text else C.Muted)
                }
            }
            Focusable(onClick = {
                try { voice.launch(android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, Look.lang)) }
                catch (e: Exception) { Toast.makeText(ctx, tr("Glasovna pretraga nije dostupna na ovom uređaju"), Toast.LENGTH_LONG).show() }
            }, shape = if (Nd.on) Rnd(8.dp) else Pill, normal = Color.Transparent, focused = if (Nd.on) Nd.GlassFill else Color(0x1F000000),
                focusBorderColor = if (Nd.on) Color.White else null, zoom = 1f, modifier = Modifier.padding(end = 8.dp).height(if (Nd.on) 36.dp else 40.dp)
                    .then(if (Nd.on) Modifier.border(1.dp, Color.White.copy(alpha = .3f), Rnd(8.dp)) else Modifier).searchNav(false)) { _ ->
                Row(Modifier.align(Alignment.Center).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Ico(R.drawable.lc_mic, 16.dp, if (Nd.on) Nd.Text else C.Muted); T(if (Nd.on) tr("glasom").uppercase() else "glasom", 13.sp, if (Nd.on) Nd.Text else C.Muted)
                }
            }
        }
        if (query.isEmpty()) {
            if (Nd.on) NdSearchRecent { h -> q = h; query = h; jump++ } else SearchRecent { h -> q = h; query = h; jump++ }
            return@Column
        }
        // sport: matches already loaded in Sport (live scores) and sport broadcasts in the TV guide
        val sportHits by produceState(emptyList<SportEvent>(), query) {
            val nq = Sports.norm(query)
            value = if (nq.isEmpty()) emptyList() else withContext(Dispatchers.Default) {
                Sports.lastCombined.values.flatten().distinctBy { it.id }.filter { e ->
                    Sports.norm(listOfNotNull(e.home?.name, e.away?.name, e.title, e.league).joinToString(" ")).let { t -> nq.split(' ').all { w -> t.contains(w) } }
                }.sortedWith(compareBy({ !it.live }, { it.start })).take(30)
            }
        }
        val tvList = chHits
        val movies = vodHits
        val shows = serHits
        val setHits = remember(query, only) { if (only == null || only == "settings") SettingsSearchIndex.find(query) else emptyList() }
        if (!busy && tvList.isEmpty() && movies.isEmpty() && shows.isEmpty() && sportHits.isEmpty() && setHits.isEmpty()) { T("Ništa nije pronađeno", 15.sp, C.Soft); return@Column }
        // New Dawn: filters with counts on the left, one list of results on the right
        DawnSearchResults(query, if (only == null || only == "tv") tvList else emptyList(), if (only == null || only == "vod") movies else emptyList(),
            if (only == null || only == "series") shows else emptyList(), if (only == null) sportHits else emptyList(), setHits, firstFr,
            onHit = { h -> when (h) { is Hit.Ch -> playChannels(nav, listOf(h.ch), 0); is Hit.Movie -> nav.push(Screen.MovieDetail(h.v)); is Hit.Show -> nav.push(Screen.SeriesDetail(h.s)); else -> pick = h } },
            onMenu = { longOk(it) },
            onSport = { e -> val ch = (e.channels + e.ai + e.maybe).firstOrNull(); if (ch != null) playMatch(nav, e, ch) else nav.push(Screen.Sports) },
            onSetting = { h -> SettingsNav.section = h.id; nav.push(Screen.Settings) },
            modifier = Modifier.fillMaxWidth().weight(1f).padding(bottom = 8.dp), only = only,
            onSuggest = { t -> q = t; query = t; SearchHistory.add(t) })
        if (busy) T(tr("učitavam…"), 11.sp, C.Muted)
    }
    }
    pick?.let { h -> HitActions(h, nav) { pick = null } }
    chMenu?.let { c ->
        // a search result has no order of its own: move / top / bottom are offered inside its group, not here
        ChannelOptions(GroupRef(c.pid.ifBlank { Store.active(ctx)?.id ?: "" }, Category(c.group, c.group)), c, emptyList(), emptyList(),
            onDismiss = { chMenu = null }, quick = true) { _, close -> if (close) chMenu = null }
    }
    favAsk?.let { c ->
        Popup(c.name, { favAsk = null }, width = 460.dp) {
            T("Ukloniti kanal iz favorita?", 15.sp, C.Soft)
            OptionRow("Da, ukloni", R.drawable.lc_star, color = C.Danger) {
                Favs.flip(ctx, c); android.widget.Toast.makeText(ctx, tr("Uklonjeno iz favorita"), android.widget.Toast.LENGTH_SHORT).show(); favAsk = null
            }
            OptionRow("Ne", R.drawable.lc_x) { favAsk = null }
        }
    }
    LaunchedEffect(Unit) { if (!back) fr.tryFocus() }
}

/** focusRequester that does not crash when the item is not on screen yet. */
fun Modifier.focusRequesterSafe(fr: FocusRequester): Modifier = this.focusRequester(fr)

/* ============================================================== film and series pages */

object Welcome { var tab by mutableIntStateOf(-1) }



/* ============================================================== groups and channels, several at once */

/** Settings › Playlists › Groups and channels, like a file manager (FIX 5): groups left, the opened group's channels right.
 *  OK on a group opens its channels, ◀ goes back. Long OK = small menu. "Pomjeri" lifts the row: ▲▼ move it, OK puts it down, Back cancels. */
@Composable
fun BulkEditor(nav: Nav) {
    val ctx = LocalContext.current
    val p = remember { PlEdit.id?.let { id -> Store.playlists(ctx).firstOrNull { it.id == id } } ?: Store.active(ctx) } ?: run { NoPlaylist(nav); return }
    val ovr = remember(p.id) { Ovr(ctx, p.id) }
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var rev by remember { mutableIntStateOf(0) }
    val changed = remember { booleanArrayOf(false) }
    DisposableEffect(Unit) { onDispose { if (changed[0]) nav.playlistsChanged() } }
    val kind = listOf("live", "vod", "series")[tab]
    val st by load(p.id, kind, rev, keep = true) {
        ovr.groups(kind, when (kind) { "live" -> Repo.liveGroups(p); "vod" -> Repo.vodGroups(p); else -> Repo.seriesGroups(p) }, all = true)
    }
    val groups = (st as? Load.Ok)?.value ?: emptyList()
    var cur by remember { mutableStateOf<Category?>(null) }
    val chSt by load(p.id, cur?.id, rev, keep = true) {
        val g = cur ?: return@load emptyList<Channel>()
        if (g.id.startsWith("my_")) ovr.channels(g.id, emptyList(), all = true) else ovr.channels(g.id, Repo.channels(p, g.id), all = true)
    }
    val chans = if (kind == "live" && cur != null) (chSt as? Load.Ok)?.value ?: emptyList() else emptyList()
    var menuG by remember { mutableStateOf<Category?>(null) }
    var menuC by remember { mutableStateOf<Channel?>(null) }
    var renameC by remember { mutableStateOf<Channel?>(null) }
    var renameG by remember { mutableStateOf<Category?>(null) }
    var moveTo by remember { mutableStateOf<Channel?>(null) }
    var askAll by remember { mutableStateOf<String?>(null) }      // "g" or "c": hide all, asked first
    var quick by remember { mutableStateOf(false) }               // NEW DAWN quick group pick
    var pinThen by remember { mutableStateOf<(() -> Unit)?>(null) }
    // carrying a row: its id (group id or channel url), the column, the order while it moves
    var moving by remember { mutableStateOf<String?>(null) }
    var movingCol by remember { mutableStateOf("") }
    var work by remember { mutableStateOf<List<String>>(emptyList()) }
    var refocus by remember { mutableStateOf<String?>(null) }
    val gState = androidx.compose.foundation.lazy.rememberLazyListState()
    val cState = androidx.compose.foundation.lazy.rememberLazyListState()
    val reqs = remember { HashMap<String, FocusRequester>() }
    fun req(id: String) = reqs.getOrPut(id) { FocusRequester() }
    LaunchedEffect(tab) { cur = null; moving = null }
    fun done() { rev++; changed[0] = true }
    fun locked(run: () -> Unit) { if (!Lock.hasPin()) pinThen = run else run() }
    val gIds = groups.map { it.id }; val cIds = chans.map { it.url }
    val shownG = if (moving != null && movingCol == "g") work.mapNotNull { id -> groups.firstOrNull { it.id == id } } else groups
    val shownC = if (moving != null && movingCol == "c") work.mapNotNull { u -> chans.firstOrNull { it.url == u } } else chans
    // 3.0.0.9 (owner): moving a group or channel here uses the same "Moving:" window as the TV list, so the carried row
    // and its neighbours are always in view (before, the row could go above the top of the list and out of sight)
    var moveDlg by remember { mutableStateOf<Pair<String, String>?>(null) }
    // NEW DAWN (owner 29.12.): "Pomjeri" carries the row right in the list (it shivers): ▲▼ move, ◀ top, ▶ bottom, OK saves, Back cancels
    val gRearr = remember { Rearrange() }
    val cRearr = remember { Rearrange() }
    fun startMove(col: String, id: String) {
        if (!Nd.on) { moveDlg = col to id; return }
        if (col == "g") gRearr.start("g:$id", gIds.map { "g:$it" }) { o -> ovr.setGroupOrder(kind, o.map { it.removePrefix("g:") }); done() }
        else cRearr.start("c:$id", cIds.map { "c:$it" }) { o -> cur?.let { ovr.setChannelOrder(it.id, o.map { u -> u.removePrefix("c:") }) }; done() }
    }
    fun place(col: String, id: String, top: Boolean) {
        val l = (if (col == "g") gIds else cIds).toMutableList(); if (!l.remove(id)) return
        if (top) l.add(0, id) else l.add(id)
        if (col == "g") ovr.setGroupOrder(kind, l) else cur?.let { ovr.setChannelOrder(it.id, l) }
        done(); refocus = id
    }
    fun step(d: Int) {
        val id = moving ?: return
        val l = work.toMutableList(); val i = l.indexOf(id); val j = i + d
        if (i < 0 || j !in l.indices) return
        l.removeAt(i); l.add(j, id); work = l
        val stt = if (movingCol == "g") gState else cState
        scope.launch {
            val vis = stt.layoutInfo.visibleItemsInfo
            if (vis.isEmpty() || j <= vis.first().index || j >= vis.last().index) stt.scrollToItem((j - 3).coerceAtLeast(0))
        }
    }
    fun finish(save: Boolean) {
        val id = moving ?: return
        if (save) { if (movingCol == "g") ovr.setGroupOrder(kind, work) else cur?.let { ovr.setChannelOrder(it.id, work) }; done() }
        moving = null; refocus = id
    }
    LaunchedEffect(refocus, shownG.size, shownC.size) { val id = refocus ?: return@LaunchedEffect; delay(60); reqs[id]?.tryFocus(4); refocus = null }
    // keys while a row is carried: ▲▼ move, OK puts down, Back cancels, ◀▶ do nothing
    val armed = remember { booleanArrayOf(false) }
    LaunchedEffect(moving) { armed[0] = false }
    fun Modifier.carry(id: String) = onPreviewKeyEvent { e ->
        if (moving != id) return@onPreviewKeyEvent false
        val down = e.type == KeyEventType.KeyDown
        when (e.key) {
            Key.DirectionUp -> { if (down) step(-1); true }
            Key.DirectionDown -> { if (down) step(1); true }
            Key.DirectionLeft, Key.DirectionRight -> true
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { if (down) armed[0] = true else if (armed[0]) finish(true); true }
            Key.Back, Key.Escape -> { if (!down) finish(false); true }
            else -> false
        }
    }
    // owner 30.11. (S-05): groups and channels on the shared rotor — TV / Filmovi / Serije → groups → channels.
    // OK opens (live groups) or shows the options, long OK always shows the options, Back / ◀ goes one level up.
    var level by remember { mutableIntStateOf(0) }
    androidx.activity.compose.BackHandler(enabled = level > 0) { level--; if (level < 2) cur = null }
    val rf = remember { FocusRequester() }
    val anyDlg = menuG != null || menuC != null || moveDlg != null || renameC != null || renameG != null || askAll != null || quick || moveTo != null || pinThen != null
    LaunchedEffect(anyDlg, level) { if (!anyDlg) { delay(80); rf.tryFocus() } }
    fun stIcon(hidden: Boolean, lk: Boolean, base: Int) = when { lk -> R.drawable.lc_lock; hidden -> R.drawable.lc_eye_off; else -> base }
    fun states(hidden: Boolean, lk: Boolean, byPar: Boolean) = listOfNotNull(
        tr(if (hidden) "Skriveno" else "Vidljivo"), if (lk) tr("Zaključano") else null, if (byPar) tr("Sakriveno roditeljskom zaštitom") else null)
    key(level, tab, rev) {
        when (level) {
            0 -> {
                val kinds = listOf(Triple("k:0", "TV kanali", R.drawable.lc_tv), Triple("k:1", "Filmovi", R.drawable.lc_film), Triple("k:2", "Serije", R.drawable.lc_layers))
                Rotor(kinds.map { (id, t, ic) -> RotorItem(id, tr(t), ic, chevron = true) }, "k:$tab", onSelect = {},
                    title = tr("Grupe i kanali") + " · " + p.name, rowsWidth = .44f, focusRequester = rf,
                    onActivate = { ri -> tab = ri.id.removePrefix("k:").toInt(); cur = null; BulkMem.g = null; level = 1 }) { ri ->
                    val k = kinds.first { it.first == ri.id }
                    RotorInfo(k.third, ri.label, tr("Redoslijed, imena, skrivanje i zaključavanje grupa i kanala."), tr("OK · Otvori"))
                }
            }
            1 -> {
                if (st is Load.Loading && groups.isEmpty()) Loading("")
                else if (groups.isEmpty()) Message("Nema grupa", "")
                else Rotor((if (Nd.on && gRearr.id == null) listOf(RotorItem("h:all", tr("Sve odjednom")),
                        RotorItem("a:quick", tr("Brzi izbor grupa"), R.drawable.lc_check, chevron = true),
                        RotorItem("a:hide", tr("Sakrij sve grupe"), R.drawable.lc_eye_off), RotorItem("a:show", tr("Prikaži sve grupe"), R.drawable.lc_eye),
                        RotorItem("h:list", trf("Grupe · %s", groups.size))) else emptyList()) +
                    gRearr.apply(groups.map { g -> val h = ovr.hiddenNow(kind, g); RotorItem("g:" + g.id, g.name, stIcon(h, ovr.isLocked(kind, g.id), R.drawable.lc_folder), chevron = kind == "live") }),
                    gRearr.id ?: (BulkMem.g ?: groups.firstOrNull()?.id)?.let { "g:$it" }, onSelect = { if (it.id.startsWith("g:")) BulkMem.g = it.id.removePrefix("g:") }, modifier = gRearr.keys(),
                    title = trf("Grupe · %s", groups.size), rowsWidth = .44f, focusRequester = rf,
                    onActivate = { ri ->
                        when (ri.id) { "a:quick" -> { quick = true; return@Rotor }; "a:hide" -> { askAll = "g"; return@Rotor }
                            "a:show" -> { ovr.setHidden(kind, gIds, false); done(); Nd.say(tr("Sve grupe su vidljive")); return@Rotor } }
                        val g = groups.firstOrNull { "g:" + it.id == ri.id } ?: return@Rotor
                        if (kind == "live") { cur = g; BulkMem.c = null; level = 2 } else menuG = g },
                    onLong = { ri -> groups.firstOrNull { "g:" + it.id == ri.id }?.let { menuG = it } },
                    onLeft = { level = 0; true }) { ri ->
                    if (ri.id.startsWith("a:")) RotorInfo(ri.icon, ri.label, tr(when (ri.id) {
                        "a:quick" -> "Označi grupe koje želiš gledati; sve ostale se sakriju odjednom."
                        "a:hide" -> "Sakrije sve grupe odjednom (pita prije). Poslije otkriješ samo one koje želiš."
                        else -> "Vrati na vidljivo sve grupe koje su bile sakrivene." }), tr("OK"))
                    val i = groups.indexOfFirst { "g:" + it.id == ri.id }; val g = groups.getOrNull(i)
                    if (g != null) { val h = ovr.hiddenNow(kind, g); val lk = ovr.isLocked(kind, g.id)
                        RotorInfo(stIcon(h, lk, R.drawable.lc_folder), g.name, trf("Mjesto %s od %s", i + 1, groups.size),
                            tr(if (kind == "live") "OK · Kanali · drži OK · Opcije" else "OK · Opcije")) { ChosenList(states(h, lk, h && !ovr.isHidden(kind, g.id))) } }
                }
            }
            else -> {
                val g = cur
                if (g == null) LaunchedEffect(Unit) { level = 1 }
                else if (chSt is Load.Loading && chans.isEmpty()) Loading("")
                else if (chans.isEmpty()) Message("Nema kanala", "")
                else Rotor((if (Nd.on && cRearr.id == null) listOf(RotorItem("h:all", tr("Sve odjednom")),
                        RotorItem("a:hide", tr("Sakrij sve kanale"), R.drawable.lc_eye_off), RotorItem("a:show", tr("Prikaži sve kanale"), R.drawable.lc_eye),
                        RotorItem("h:list", trf("Kanali · %s", chans.size))) else emptyList()) +
                    cRearr.apply(chans.map { c -> RotorItem("c:" + c.url, ovr.chName(c), stIcon(ovr.isChHidden(c), ovr.isChLocked(c), R.drawable.lc_tv),
                        value = if (Nd.on && Store.isFavorite(ctx, p.id, c)) "★" else null) }),  // i18n-ignore
                    cRearr.id ?: (BulkMem.c ?: chans.firstOrNull()?.url)?.let { "c:$it" }, onSelect = { if (it.id.startsWith("c:")) BulkMem.c = it.id.removePrefix("c:") }, modifier = cRearr.keys(),
                    title = trf("Kanali · %s", g.name), rowsWidth = .44f, focusRequester = rf,
                    onActivate = { ri ->
                        when (ri.id) { "a:hide" -> askAll = "c"
                            "a:show" -> { chans.forEach { if (ovr.isChHidden(it)) ovr.toggleChHidden(it) }; done(); Nd.say(tr("Svi kanali su vidljivi")) }
                            else -> chans.firstOrNull { "c:" + it.url == ri.id }?.let { menuC = it } } },
                    onLong = { ri -> chans.firstOrNull { "c:" + it.url == ri.id }?.let { menuC = it } },
                    onLeft = { level = 1; cur = null; true }) { ri ->
                    if (ri.id.startsWith("a:")) RotorInfo(ri.icon, ri.label, tr(if (ri.id == "a:hide") "Sakrije sve kanale ove grupe odjednom (pita prije)." else "Vrati na vidljivo sve kanale ove grupe."), tr("OK"))
                    val i = chans.indexOfFirst { "c:" + it.url == ri.id }; val c = chans.getOrNull(i)
                    if (c != null) { val h = ovr.isChHidden(c); val lk = ovr.isChLocked(c)
                        RotorInfo(stIcon(h, lk, R.drawable.lc_tv), ovr.chName(c), trf("Mjesto %s od %s", i + 1, chans.size), tr("OK · Opcije")) { ChosenList(states(h, lk, false)) } }
                }
            }
        }
    }
    moveDlg?.let { (col, id) ->
        val ids = if (col == "g") gIds else cIds
        val names = if (col == "g") groups.map { it.name } else chans.map { ovr.chName(it) }
        val from = ids.indexOf(id)
        val name = names.getOrNull(from)
        if (from < 0 || name == null) { moveDlg = null; return@let }
        MoveDialog(name, names, from, onDone = { to ->
            val l = ids.toMutableList(); l.removeAt(from); l.add(to.coerceIn(0, l.size), id)
            if (col == "g") ovr.setGroupOrder(kind, l) else cur?.let { ovr.setChannelOrder(it.id, l) }
            moveDlg = null; done(); refocus = id
        }, onCancel = { moveDlg = null; refocus = id })
    }
    if (Nd.on) menuG?.let { g ->
        val hidden = ovr.hiddenNow(kind, g); val lk = ovr.isLocked(kind, g.id)
        NdActionMenu(g.name, listOfNotNull(
            NdAction(R.drawable.lc_grip_vertical, tr("Pomjeri")) { startMove("g", g.id) },
            NdAction(R.drawable.lc_chevrons_up, tr("Na vrh")) { place("g", g.id, true) },
            NdAction(R.drawable.lc_chevrons_down, tr("Na dno")) { place("g", g.id, false) },
            NdAction(if (hidden) R.drawable.lc_eye else R.drawable.lc_eye_off, tr(if (hidden) "Prikaži" else "Sakrij")) { ovr.setHidden(kind, listOf(g.id), !hidden); done(); refocus = g.id },
            NdAction(if (lk) R.drawable.lc_lock_open else R.drawable.lc_lock, tr(if (lk) "Otključaj" else "Zaključaj PIN-om")) { locked { ovr.toggleLocked(kind, g.id); done(); refocus = g.id } },
            NdAction(R.drawable.lc_pencil, tr("Preimenuj")) { renameG = g },
            if (g.id.startsWith("my_")) NdAction(R.drawable.lc_trash_2, tr("Obriši grupu")) { ovr.deleteGroup(g.id); if (cur?.id == g.id) cur = null; done() } else null,
        ), focus = 0) { menuG = null; refocus = g.id }
    } else menuG?.let { g ->
        val hidden = ovr.hiddenNow(kind, g); val lk = ovr.isLocked(kind, g.id)
        Popup(g.name, { menuG = null; refocus = g.id }) {
            OptionRow("Pomjeri", R.drawable.lc_grip_vertical) { menuG = null; startMove("g", g.id) }
            OptionRow("Na vrh", R.drawable.lc_chevrons_up) { menuG = null; place("g", g.id, true) }
            OptionRow("Na dno", R.drawable.lc_chevrons_down) { menuG = null; place("g", g.id, false) }
            OptionRow(if (hidden) "Prikaži" else "Sakrij", if (hidden) R.drawable.lc_eye else R.drawable.lc_eye_off) { ovr.setHidden(kind, listOf(g.id), !hidden); menuG = null; done(); refocus = g.id }
            OptionRow(if (lk) "Otključaj" else "Zaključaj PIN-om", if (lk) R.drawable.lc_lock_open else R.drawable.lc_lock) { menuG = null; locked { ovr.toggleLocked(kind, g.id); done(); refocus = g.id } }
            OptionRow("Preimenuj", R.drawable.lc_pencil) { menuG = null; renameG = g }
            OptionRow("Brzi izbor grupa", R.drawable.lc_check) { menuG = null; quick = true }
            OptionRow("Sakrij sve", R.drawable.lc_eye_off) { menuG = null; askAll = "g" }
            OptionRow("Prikaži sve", R.drawable.lc_eye) { ovr.setHidden(kind, gIds, false); menuG = null; done(); refocus = g.id }
            if (g.id.startsWith("my_")) OptionRow("Obriši grupu", R.drawable.lc_trash_2, color = C.Danger) { ovr.deleteGroup(g.id); menuG = null; if (cur?.id == g.id) cur = null; done() }
        }
    }
    if (Nd.on) menuC?.let { c ->
        val hidden = ovr.isChHidden(c); val lk = ovr.isChLocked(c); val fav = Store.isFavorite(ctx, p.id, c)
        // owner 30.12.: favourites first, then moving, then hiding/locking, then name and group; "all at once" is in the list itself
        NdActionMenu(ovr.chName(c), listOf(
            NdAction(R.drawable.lc_star, tr(if (fav) "Ukloni iz favorita" else "Dodaj u favorite")) { Store.toggleFavorite(ctx, p.id, c); done(); refocus = c.url },
            NdAction(R.drawable.lc_grip_vertical, tr("Pomjeri")) { startMove("c", c.url) },
            NdAction(R.drawable.lc_chevrons_up, tr("Na vrh")) { place("c", c.url, true) },
            NdAction(R.drawable.lc_chevrons_down, tr("Na dno")) { place("c", c.url, false) },
            NdAction(if (hidden) R.drawable.lc_eye else R.drawable.lc_eye_off, tr(if (hidden) "Prikaži" else "Sakrij")) { ovr.toggleChHidden(c); done(); refocus = c.url },
            NdAction(if (lk) R.drawable.lc_lock_open else R.drawable.lc_lock, tr(if (lk) "Otključaj" else "Zaključaj PIN-om")) { locked { ovr.toggleChLocked(c); done(); refocus = c.url } },
            NdAction(R.drawable.lc_pencil, tr("Preimenuj")) { renameC = c },
            NdAction(R.drawable.lc_layers, tr("Premjesti u grupu")) { moveTo = c },
        ), focus = 0) { menuC = null; refocus = c.url }
    } else menuC?.let { c ->
        val hidden = ovr.isChHidden(c); val lk = ovr.isChLocked(c)
        Popup(ovr.chName(c), { menuC = null; refocus = c.url }) {
            OptionRow("Pomjeri", R.drawable.lc_grip_vertical) { menuC = null; startMove("c", c.url) }
            OptionRow("Na vrh", R.drawable.lc_chevrons_up) { menuC = null; place("c", c.url, true) }
            OptionRow("Na dno", R.drawable.lc_chevrons_down) { menuC = null; place("c", c.url, false) }
            OptionRow(if (hidden) "Prikaži" else "Sakrij", if (hidden) R.drawable.lc_eye else R.drawable.lc_eye_off) { ovr.toggleChHidden(c); menuC = null; done(); refocus = c.url }
            OptionRow(if (lk) "Otključaj" else "Zaključaj PIN-om", if (lk) R.drawable.lc_lock_open else R.drawable.lc_lock) { menuC = null; locked { ovr.toggleChLocked(c); done(); refocus = c.url } }
            OptionRow("Preimenuj", R.drawable.lc_pencil) { menuC = null; renameC = c }
            OptionRow("Premjesti u grupu", R.drawable.lc_layers) { menuC = null; moveTo = c }
            OptionRow("Sakrij sve", R.drawable.lc_eye_off) { menuC = null; askAll = "c" }
            OptionRow("Prikaži sve", R.drawable.lc_eye) { chans.forEach { if (ovr.isChHidden(it)) ovr.toggleChHidden(it) }; menuC = null; done(); refocus = c.url }
        }
    }
    if (quick) QuickGroupPick(groups.map { it.id to ovr.groupName(kind, it) }, onDismiss = { quick = false }) { picked ->
        quick = false
        val before = ovr.quickPick(kind, picked, gIds); done()
        Nd.say(trf("Izabrano grupa: %s · ostale su sakrivene", picked.size)) { ovr.restorePick(kind, before); done() }
    }
    askAll?.let { col ->
        Popup(if (col == "g") "Sakriti sve grupe?" else "Sakriti sve kanale ove grupe?", { askAll = null }) {
            OptionRow("Odustani", R.drawable.lc_x) { askAll = null }
            OptionRow("Sakrij sve", R.drawable.lc_eye_off) {
                if (col == "g") ovr.setHidden(kind, gIds, true) else chans.forEach { if (!ovr.isChHidden(it)) ovr.toggleChHidden(it) }
                askAll = null; done()
            }
        }
    }
    pinThen?.let { run -> PinSetupDialog(onDismiss = { pinThen = null }) { pinThen = null; run() } }
    moveTo?.let { c ->
        Popup("Premjesti u grupu", { moveTo = null }) {
            groups.filter { it.id != cur?.id }.forEach { tg ->
                OptionRow(tg.name, R.drawable.lc_layers) {
                    ovr.moveChannelTo(c, tg.id)
                    Toast.makeText(ctx, trf("Premješteno u %s", tg.name), Toast.LENGTH_SHORT).show()
                    moveTo = null; done()
                }
            }
        }
    }
    renameC?.let { c -> TextDialog("Preimenuj kanal", "Novi naziv", ovr.chName(c), onDismiss = { renameC = null }) { v -> if (v.isNotBlank()) ovr.renameChannel(c, v); renameC = null; done(); refocus = c.url } }
    renameG?.let { g -> TextDialog("Preimenuj grupu", "Novi naziv", g.name, onDismiss = { renameG = null }) { v -> if (v.isNotBlank()) ovr.renameGroup(kind, g.id, v); renameG = null; done(); refocus = g.id } }
}

/** where the groups-and-channels rotor stood (kept while its page redraws after a change) */
object BulkMem { var g: String? = null; var c: String? = null }

/** One row of the group/channel editor: number, name, small state icons; a carried row is lifted with ☰ and an outline. */
@Composable
private fun EditRow(n: Int, name: String, hidden: Boolean, locked: Boolean, byParental: Boolean = false, open: Boolean = false, carried: Boolean = false,
                    chevron: Boolean = false, modifier: Modifier, onLong: () -> Unit, onClick: () -> Unit) {
    Focusable(onClick = onClick, onMenu = onLong, shape = Rnd(12.dp), normal = if (carried) C.CardHi else if (open) C.Card else Color.Transparent,
        focused = if (carried) C.CardHi else Silver.Focus, zoom = 1f, borderColor = if (carried) Color.White else null,
        focusBorderColor = if (carried) Color.White else null, modifier = modifier.fillMaxWidth().height(50.dp)) { _ ->
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (carried) Ico(R.drawable.lc_grip_vertical, 16.dp, Color.White)
            T("$n", 12.sp, C.Muted, modifier = Modifier.width(30.dp))
            T(name, 15.sp, if (hidden) C.Muted else C.Text, FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (byParental) Ico(R.drawable.lc_shield_check, 14.dp, C.Muted)
            if (hidden) Ico(R.drawable.lc_eye_off, 14.dp, C.Muted)
            if (locked) Ico(R.drawable.lc_lock, 14.dp, C.Soft)
            if (chevron) Ico(R.drawable.lc_chevron_right, 14.dp, if (open) C.Text else C.Muted)
        }
    }
}


/** The last search, kept while you look at a result (cleared with "Obriši" or when you go to another part of the app). */
object SearchMem {
    var q = ""
    var open: String? = null
    fun clear() { q = "" }  // the last category stays remembered
}
