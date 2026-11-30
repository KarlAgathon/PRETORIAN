package com.pretorian.tv

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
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

/*
 * SPORT · STADIUM NIGHT (owner 30.11., MEDIA_CENTER_SPORTS master instructions + three references):
 * Landing with five big tiles → browser (compact tabs on top, 2×2 match cards, pages) → full-screen Match Center
 * (kits in the teams' real colours, score, info strip, actions, "Live on TV" from the playlist + guide, bottom tabs).
 * No rotor here, no glow: matte cards and a 2–3 dp white focus frame. BACK always goes exactly one level.
 * Only real data: the score feeds already used (ESPN, OpenLigaDB, the user's own API-Football key); playable streams only
 * from the user's active playlist; nothing about the playlist or viewing is sent to a sport service.
 */

private val SN_CARD = Color(0xCC111C30)
private val SN_CARD_F = Color(0xE61B2A44)
private val SN_LINE = Color(0x2EFFFFFF)
private val SN_SOFT = Color(0xFFAEB8C8)
private val SN_LIVE = Color(0xFFD32F2F)
private val SN_FOCUS = Color(0xF2FFFFFF)

/** where you are in Sport; kept while the player is open, so BACK from full screen lands on the same match and button */
object SportNav {
    var level by mutableIntStateOf(0)          // 0 landing · 1 browser · 2 match center
    var cat by mutableStateOf("live")          // live · soon · done · my
    var bcOnly by mutableStateOf(false)        // Live: only matches with a channel in the playlist ("Prenosi uživo")
    var matchId by mutableStateOf<String?>(null)
    var sheet by mutableStateOf<String?>(null) // match center tab open: over · stats · lineups · table · h2h
    var tile = 0; var page = 0; var slot = 0
    var focus: String? = null                  // match center: semantic id of the focused control
    var last: SportEvent? = null               // the open match, also when the feed no longer lists it
}

class SportFeed(val list: List<SportEvent>, val loading: Boolean, val noSports: Boolean, val noneFor: List<String>, val at: Long)

/** The live feed of the chosen sports (the same sources, timing and guide matching as before), shared by all three levels. */
@Composable
fun rememberSportFeed(): SportFeed {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    var visible by remember { mutableStateOf(true) }
    DisposableEffect(lifecycle) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, _ -> visible = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) }
        lifecycle.addObserver(o); onDispose { lifecycle.removeObserver(o) }
    }
    val liveMs = SportPrefs.liveSecs * 1000L
    val soonMs = SportPrefs.soonMins * 60_000L
    LaunchedEffect(visible, liveMs) { if (visible) while (true) { delay(liveMs); tick++ } }
    val sports = remember(SportPrefs.rev) { SportPrefs.sports() }
    var today by remember { mutableStateOf(SportCache.today) }
    var soon by remember { mutableStateOf(SportCache.other["soon"]) }
    var loading by remember { mutableStateOf(today == null) }
    var at by remember { mutableLongStateOf(SportCache.todayAt) }
    LaunchedEffect(tick, SportCache.dataRev, visible) {
        if (!visible || sports.isEmpty()) return@LaunchedEffect
        if (SportCache.today == null || System.currentTimeMillis() - SportCache.todayAt > liveMs - 5_000L) {
            try { SportCache.today = Sports.day(0) { today = it; loading = false }; SportCache.todayAt = System.currentTimeMillis() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {}
        }
        today = SportCache.today; loading = false; at = SportCache.todayAt
        GoalNote.check(today.orEmpty())
    }
    LaunchedEffect(SportCache.dataRev, visible, (tick * liveMs) / soonMs) {
        if (!visible || sports.isEmpty()) return@LaunchedEffect
        if (SportCache.other["soon"] == null || System.currentTimeMillis() - (SportCache.otherAt["soon"] ?: 0L) > soonMs - 5_000L) {
            try { val r = Sports.upcoming(3) { soon = it }; SportCache.other["soon"] = r; SportCache.otherAt["soon"] = System.currentTimeMillis() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {}
        }
        soon = SportCache.other["soon"]
    }
    LaunchedEffect(visible, tick / 15) {
        if (!visible) return@LaunchedEffect
        val g = try { withContext(Dispatchers.IO) { Sports.guide(ctx, Store.actives(ctx)) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { return@LaunchedEffect }
        if (g !== SportCache.guide) { SportCache.guide = g; SportCache.guideRev++ }
    }
    val favNext by produceState<Pair<List<SportEvent>, List<String>>>(emptyList<SportEvent>() to emptyList(), SportPrefs.rev, sports) {
        value = try { FavNext.load() } catch (e: Exception) { emptyList<SportEvent>() to emptyList() }
    }
    val all = remember(today, soon, sports, favNext) {
        (today.orEmpty() + soon.orEmpty() + favNext.first).filter { !it.fromGuide && it.sport in sports && (it.state != "post" || System.currentTimeMillis() - it.start < 6 * 3600_000L) }
            .groupBy { it.id }.values.map { v -> v.maxBy { it.observedAt } }
    }
    val fixtures = remember(all) { all.map { e -> e.copy(state = "", clock = null, details = emptyList(), observedAt = 0, stage = "", halftime = null,
        home = e.home?.copy(score = null), away = e.away?.copy(score = null)) } }
    val matched by produceState(emptyList<SportEvent>(), fixtures, SportCache.guideRev) {
        val g = SportCache.guide ?: return@produceState
        value = withContext(Dispatchers.Default) { Sports.combine(fixtures, g, 0) }
    }
    val list = remember(all, matched, SportPrefs.rev, MatchFollow.rev) {
        val byId = matched.associateBy { it.id }
        // 3.0.2.5 (owner: "no live matches" while sport ran on his channels): a match your TV guide shows on air now is
        // listed under Live too ("On your channels", no score — the guide has none)
        val onAir = matched.filter { it.fromGuide && it.onAir && !it.replay && it.channels.isNotEmpty() }
        (all.map { e -> val m = byId[e.id]; if (m == null || m.start != e.start) e else e.copy(channels = m.channels, ai = m.ai, maybe = m.maybe) } + onAir)
            .sortedWith(compareBy({ SportPrefs.tier(it) }, { if (it.live) 0 else if (it.state == "pre") 1 else 2 }, { if (it.state == "post") -it.start else it.start }))
    }
    return SportFeed(list, loading, sports.isEmpty(), favNext.second, at)
}

private fun sportFilter(list: List<SportEvent>, cat: String, bcOnly: Boolean): List<SportEvent> = when (cat) {
    "live" -> list.filter { (it.live || it.onAir) && (!bcOnly || it.channels.isNotEmpty()) }.sortedBy { if (it.live) 0 else 1 }
    "soon" -> list.filter { it.state == "pre" }.sortedBy { it.start }
    "done" -> list.filter { it.over }.sortedByDescending { it.start }
    "my" -> list.filter { MatchFollow.has(it.id) }
    else -> list
}

private val CATS = listOf(
    Triple("live", "Uživo", R.drawable.lc_radio), Triple("soon", "Predstojeće", R.drawable.lc_calendar),
    Triple("done", "Završeno", R.drawable.lc_circle_check), Triple("my", "Moja lista", R.drawable.lc_star),
    Triple("search", "Pretraga", R.drawable.lc_search))  // i18n-ignore

/* =============================================================================================== screen */

@Composable
fun SportNight(nav: Nav) {
    val feed = rememberSportFeed()
    DisposableEffect(Unit) { onDispose { Preview.stop() } }
    // BACK: exactly one level — an open tab of the match first, then match → list → tiles → out of Sport
    androidx.activity.compose.BackHandler(enabled = SportNav.level > 0 || SportNav.sheet != null) {
        when {
            SportNav.sheet != null -> SportNav.sheet = null
            SportNav.level == 2 -> { SportNav.level = 1; SportNav.focus = null }
            else -> SportNav.level = 0
        }
    }
    Box(Modifier.fillMaxSize()) {
        StadiumBackground(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize()) {
            SportHeader()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (SportNav.level) {
                    0 -> SportLanding(feed, nav)
                    1 -> SportBrowser(feed, nav)
                    else -> {
                        val e = feed.list.firstOrNull { it.id == SportNav.matchId }?.also { SportNav.last = it }
                            ?: SportNav.last?.takeIf { it.id == SportNav.matchId }
                        if (e == null) { LaunchedEffect(Unit) { SportNav.level = 1 } } else MatchCenter(e, nav)
                    }
                }
            }
        }
    }
}

@Composable
private fun SportHeader() {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(20_000); now = System.currentTimeMillis() } }
    val crumb = when (SportNav.level) {
        0 -> null
        1 -> CATS.firstOrNull { it.first == SportNav.cat }?.second
        else -> tr("Utakmica")
    }
    Row(Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        T("PRETORIAN", 15.sp, Color.White, FontWeight.Bold)  // i18n-ignore
        Box(Modifier.padding(horizontal = 14.dp).width(1.dp).height(22.dp).background(SN_LINE))
        Ico(R.drawable.lc_trophy, 20.dp, Color.White)
        Spacer(Modifier.width(8.dp))
        T(tr("Sport"), 22.sp, Color.White, FontWeight.SemiBold)
        crumb?.let { T("  ›  " + tr(it), 18.sp, SN_SOFT) }  // i18n-ignore
        Spacer(Modifier.weight(1f))
        T(SimpleDateFormat("HH:mm", appLocale()).format(Date(now)), 20.sp, Color.White, FontWeight.SemiBold)  // i18n-ignore
        Box(Modifier.padding(horizontal = 12.dp).width(1.dp).height(20.dp).background(SN_LINE))
        T(SimpleDateFormat(HDR_DATE, appLocale()).format(Date(now)), 16.sp, SN_SOFT)
    }
}

/* ===================================================================================== background (original) */

/** An original night stadium painted in code (no photo, no brand): sky, stands with a hint of crowd, two floodlight banks,
 *  a striped pitch and its halfway line; a dark veil keeps every card readable. Painted once, cached by Compose. */
@Composable
fun StadiumBackground(modifier: Modifier) {
    val lite = Perf.lite
    Canvas(modifier) {
        val w = size.width; val h = size.height
        drawRect(Brush.verticalGradient(listOf(Color(0xFF040913), Color(0xFF0A1630), Color(0xFF0C1A34)), 0f, h * .60f))
        // stands
        drawRect(Brush.verticalGradient(listOf(Color(0xFF0B1428), Color(0xFF101C33), Color(0xFF0A1322)), h * .26f, h * .62f), Offset(0f, h * .26f), Size(w, h * .36f))
        if (!lite) {
            val rnd = java.util.Random(7)
            repeat(900) {
                val x = rnd.nextFloat() * w; val y = h * (.30f + rnd.nextFloat() * .30f); val a = .05f + rnd.nextFloat() * .10f
                drawRect(Color.White.copy(alpha = a), Offset(x, y), Size(2.2f, 2.2f))
            }
        }
        // the stands' roof edge
        drawLine(Color(0x33FFFFFF), Offset(0f, h * .27f), Offset(w, h * .24f), 2f)
        // floodlight banks (scenery, kept soft)
        for (side in 0..1) {
            val cx = if (side == 0) w * .17f else w * .83f; val cy = h * .12f
            drawCircle(Brush.radialGradient(listOf(Color(0x2EBFD8FF), Color.Transparent), Offset(cx, cy), w * .16f), w * .16f, Offset(cx, cy))
            for (r in 0..1) for (i in 0..6) drawRoundRect(Color(0xE6F4F8FF), Offset(cx - w * .045f + i * w * .014f, cy - h * .012f + r * h * .022f),
                Size(w * .009f, h * .014f), androidx.compose.ui.geometry.CornerRadius(2f, 2f))
        }
        // pitch: stripes that widen towards the viewer
        val top = h * .62f
        drawRect(Brush.verticalGradient(listOf(Color(0xFF0D3A22), Color(0xFF145531)), top, h), Offset(0f, top), Size(w, h - top))
        var y = top; var band = h * .025f; var k = 0
        while (y < h) { if (k % 2 == 0) drawRect(Color(0x14000000), Offset(0f, y), Size(w, band)); y += band; band *= 1.28f; k++ }
        drawLine(Color(0x59FFFFFF), Offset(0f, top + h * .03f), Offset(w, top + h * .03f), 2.5f)
        drawOval(Color(0x40FFFFFF), Offset(w * .36f, top + h * .14f), Size(w * .28f, h * .30f), style = Stroke(2.5f))
        // a veil for readability
        drawRect(Brush.verticalGradient(listOf(Color(0x99050A14), Color(0x33050A14), Color(0x8C050A14)), 0f, h))
    }
}

/* ============================================================================================= A · landing */

@Composable
private fun SportLanding(feed: SportFeed, nav: Nav) {
    val frs = remember { List(CATS.size + 2) { FocusRequester() } }
    LaunchedEffect(Unit) { delay(60); frs.getOrNull(SportNav.tile)?.tryFocus() }
    val nLive = feed.list.count { it.live || it.onAir }
    val nSoon = feed.list.count { it.state == "pre" }
    val nDone = feed.list.count { it.over }
    val nMy = feed.list.count { MatchFollow.has(it.id) }
    val next = feed.list.filter { it.state == "pre" }.minByOrNull { it.start }
    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(.7f))
        T(tr("Sport"), 46.sp, Color.White, FontWeight.Bold)
        T(when {
            feed.noSports -> tr("Nijedan sport nije izabran")
            feed.loading && feed.list.isEmpty() -> tr("Učitavam utakmice…")
            nLive > 0 -> trf("%s utakmica uživo", nLive) + (next?.let { " · " + trf("sljedeća %s", sportWhen(it.start)) } ?: "")
            next != null -> tr("Trenutno nema utakmica uživo") + " · " + trf("sljedeća %s", sportWhen(next.start))
            else -> tr("Trenutno nema utakmica")
        }, 18.sp, SN_SOFT)
        Spacer(Modifier.height(30.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            CATS.forEachIndexed { i, (id, label, icon) ->
                val count = when (id) { "live" -> nLive; "soon" -> nSoon; "done" -> nDone; "my" -> nMy; else -> -1 }
                SportTile(label, icon, if (count >= 0) count.toString() else null, frs[i], live = id == "live" && nLive > 0) {
                    SportNav.tile = i
                    if (id == "search") openSportSearch(nav)
                    else { SportNav.cat = id; SportNav.page = 0; SportNav.slot = 0; SportNav.level = 1 }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            SportChip(tr("Tabele"), R.drawable.lc_list, false, frs[CATS.size]) { SportNav.tile = CATS.size; Preview.stop(); nav.push(Screen.Standings) }
            SportChip(tr("Postavke"), R.drawable.lc_settings, false, frs[CATS.size + 1]) { SportNav.tile = CATS.size + 1; SettingsNav.section = "sports"; nav.push(Screen.Settings) }
        }
        Spacer(Modifier.weight(1.3f))
    }
}

private fun openSportSearch(nav: Nav) {
    SearchSession.reset(); SearchOnly.only = "sport"; SearchScope.cur = "sport"; SearchMem.q = ""; nav.push(Screen.Search)  // i18n-ignore
}

@Composable
private fun SportTile(label: String, icon: Int, count: String?, fr: FocusRequester, live: Boolean, onClick: () -> Unit) {
    Focusable(onClick = onClick, focusRequester = fr, shape = Rnd(18.dp), normal = SN_CARD, focused = SN_CARD_F,
        borderColor = SN_LINE, focusBorderColor = SN_FOCUS, zoom = 1.04f, modifier = Modifier.size(178.dp, 168.dp)) { f ->
        Column(Modifier.fillMaxSize().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Ico(icon, 46.dp, Color.White)
            Spacer(Modifier.height(14.dp))
            T(tr(label), 20.sp, Color.White, if (f) FontWeight.Bold else FontWeight.SemiBold)
            count?.let {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (live) Box(Modifier.size(8.dp).clip(CircleShape).background(SN_LIVE))
                    T(it, 14.sp, SN_SOFT)
                }
            }
        }
    }
}

@Composable
private fun SportChip(label: String, icon: Int?, on: Boolean, fr: FocusRequester?, modifier: Modifier = Modifier, onFocus: (() -> Unit)? = null, onClick: () -> Unit) {
    Focusable(onClick = onClick, onFocus = onFocus, focusRequester = fr, shape = Rnd(14.dp), normal = if (on) Color(0x33FFFFFF) else SN_CARD,
        focused = SN_CARD_F, borderColor = if (on) Color(0x80FFFFFF) else SN_LINE, focusBorderColor = SN_FOCUS, zoom = 1f,
        modifier = modifier.height(50.dp)) { f ->
        Row(Modifier.fillMaxHeight().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            icon?.let { Ico(it, 20.dp, Color.White) }
            T(label, 17.sp, Color.White, if (f || on) FontWeight.SemiBold else FontWeight.Normal)
        }
    }
}

/* ====================================================================================== B · browser 2×2 */

@Composable
private fun SportBrowser(feed: SportFeed, nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tabFrs = remember { List(CATS.size + 1) { FocusRequester() } }
    val slotFrs = remember { List(4) { FocusRequester() } }
    val cat = SportNav.cat
    val real = remember(feed.list, cat, SportNav.bcOnly, MatchFollow.rev) { sportFilter(feed.list, cat, SportNav.bcOnly) }
    // "Live" is never an empty page: with nothing live, the next matches stand under a note
    val fallback = cat == "live" && real.isEmpty() && !SportNav.bcOnly
    val items = if (fallback) sportFilter(feed.list, "soon", false).take(8) else real
    val pages = ((items.size + 3) / 4).coerceAtLeast(1)
    var page by remember { mutableIntStateOf(SportNav.page.coerceIn(0, pages - 1)) }
    if (page > pages - 1) page = pages - 1
    var want by remember { mutableStateOf<Int?>(SportNav.slot) }
    val shown = items.drop(page * 4).take(4)
    // the kits of the four matches on the page are looked up quietly, so the Match Center opens with them
    LaunchedEffect(shown.map { it.id }) {
        for (e in shown) for (t in listOfNotNull(e.home, e.away)) {
            if (e.sport != "football") continue
            try { withContext(Dispatchers.IO) { WikiKits.get(t, SportPrefs.isNational(e.leagueAbbr)) } } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (_: Exception) {}
        }
    }
    fun focusTabs() { scope.launch { delay(30); tabFrs[CATS.indexOfFirst { it.first == SportNav.cat }.coerceAtLeast(0)].tryFocus() } }
    LaunchedEffect(page, shown.size, want) {
        val w = want ?: return@LaunchedEffect
        if (shown.isEmpty()) { if (w >= 0) focusTabs(); want = null; return@LaunchedEffect }
        delay(40); slotFrs[w.coerceIn(0, shown.size - 1)].tryFocus(); want = null
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp)) {
        // compact tabs
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            CATS.forEachIndexed { i, (id, label, icon) ->
                SportChip(tr(label), icon, id == cat, tabFrs[i],
                    onFocus = { if (id != "search" && id != SportNav.cat) { SportNav.cat = id; SportNav.bcOnly = false; page = 0; SportNav.page = 0 } },
                    modifier = Modifier.onPreviewKeyEvent { k ->
                        if (k.type == KeyEventType.KeyDown && k.key == Key.DirectionDown) { if (shown.isNotEmpty()) want = 0; shown.isNotEmpty() } else false
                    }) {
                    if (id == "search") openSportSearch(nav) else if (shown.isNotEmpty()) want = 0
                }
            }
            if (cat == "live") SportChip(tr("Prenosi uživo"), R.drawable.lc_tv, SportNav.bcOnly, tabFrs[CATS.size]) {
                SportNav.bcOnly = !SportNav.bcOnly; page = 0; SportNav.page = 0
            }
        }
        Spacer(Modifier.height(14.dp))
        if (fallback && items.isNotEmpty()) T(tr("Trenutno nema utakmica uživo") + " · " + tr("Predstojeće"), 16.sp, SN_SOFT, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when {
                feed.noSports -> SportMessage(tr("Nijedan sport nije izabran"), tr("Izaberi sportove u Postavke › Sport"))
                items.isEmpty() && feed.loading -> SportMessage(tr("Učitavam utakmice…"), null)
                items.isEmpty() -> SportMessage(
                    tr(when { cat == "my" -> "Moja lista je prazna"; SportNav.bcOnly -> "Nijedna utakmica uživo nije na tvojim kanalima"; else -> "Trenutno nema utakmica" }),
                    tr(if (cat == "my") "Na utakmici: OK › Moja lista" else "Za izabrane sportove danas i narednih dana nema utakmica"))
                else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    for (r in 0..1) Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        for (c in 0..1) {
                            val i = r * 2 + c
                            val e = shown.getOrNull(i)
                            if (e == null) Spacer(Modifier.weight(1f)) else MatchCard(e, slotFrs[i], Modifier.weight(1f).fillMaxHeight(),
                                onKey = { key ->
                                    when (key) {
                                        Key.DirectionDown -> if (r == 0 && shown.size > i + 2) false
                                            else if (page < pages - 1) { page++; SportNav.page = page; want = (i % 2); true } else true
                                        Key.DirectionUp -> if (r == 1) false
                                            else if (page > 0) { page--; SportNav.page = page; want = 2 + (i % 2); true } else { focusTabs(); true }
                                        Key.DirectionRight -> if (c == 0 && shown.size > i + 1) false else true
                                        Key.DirectionLeft -> c == 0
                                        else -> false
                                    }
                                },
                                onLong = {
                                    val on = MatchFollow.toggle(e.id); if (on) FollowWatch.baseline(e)
                                    Toast.makeText(ctx, tr(if (on) "Dodano u Moju listu" else "Uklonjeno iz Moje liste"), Toast.LENGTH_SHORT).show()
                                }) {
                                SportNav.slot = i; SportNav.page = page; SportNav.matchId = e.id; SportNav.last = e
                                SportNav.focus = null; SportNav.sheet = null; SportNav.level = 2
                            }
                        }
                    }
                }
            }
        }
        // pages
        Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (pages > 1) {
                for (p in 0 until pages.coerceAtMost(8)) Box(Modifier.padding(horizontal = 3.dp).size(if (p == page) 22.dp else 8.dp, 8.dp).clip(Rnd(4.dp))
                    .background(if (p == page) Color.White else Color(0x59FFFFFF)))
                Spacer(Modifier.width(12.dp))
                T("${page + 1} / $pages", 16.sp, Color.White)  // i18n-ignore
            }
        }
    }
    LaunchedEffect(Unit) { if (items.isEmpty()) focusTabs() }
}

@Composable
private fun SportMessage(title: String, sub: String?) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        T(title, 24.sp, Color.White, FontWeight.SemiBold)
        sub?.let { T(it, 16.sp, SN_SOFT) }
    }
}

/** the team's crest as it is (no white disc); its short name in its colour when there is no crest */
@Composable
fun TeamBadge(t: Team, size: Dp) {
    if (t.logo != null) AsyncImage(model = t.logo, contentDescription = t.name, contentScale = ContentScale.Fit, modifier = Modifier.size(size))
    else Box(Modifier.size(size).clip(CircleShape).background(t.color ?: Color(0xFF334155)), contentAlignment = Alignment.Center) {
        T(t.abbr.take(3), (size.value * .3f).sp, Color.White, FontWeight.Bold)
    }
}

@Composable
private fun MatchCard(e: SportEvent, fr: FocusRequester, modifier: Modifier, onKey: (Key) -> Boolean, onLong: () -> Unit, onClick: () -> Unit) {
    val look = sportLook(e.sport)
    val tint = if (e.fromGuide) look.third else e.home?.color ?: Color(0xFF1B2A44)
    Focusable(onClick = onClick, onMenu = onLong, focusRequester = fr, shape = Rnd(16.dp), normal = Color.Transparent, focused = Color.Transparent,
        borderColor = SN_LINE, focusBorderColor = SN_FOCUS, zoom = 1.02f,
        modifier = modifier.onPreviewKeyEvent { k -> k.type == KeyEventType.KeyDown && onKey(k.key) }) { f ->
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(tint.copy(alpha = .30f).compositeOver(Color(0xFF0E1830)),
            if (f) SN_CARD_F else SN_CARD)), Rnd(16.dp)))
        if (e.sport == "f1") CheckerStrip(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(26.dp))
        if (e.fromGuide) { GuideCardBody(e, f); return@Focusable }
        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (e.country.isNotBlank()) T(flagEmoji(e.country), 22.sp)
                T(e.league.ifBlank { e.leagueAbbr }, 13.sp, Color.White, FontWeight.SemiBold, maxLines = 3, align = TextAlign.Center)
            }
            Box(Modifier.padding(horizontal = 12.dp).width(1.dp).fillMaxHeight(.6f).background(SN_LINE))
            if (e.home != null && e.away != null) {
                CardTeam(e.home, Modifier.weight(1f))
                Column(Modifier.widthIn(min = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) { MatchStatus(e, 30) }
                CardTeam(e.away, Modifier.weight(1f))
            } else Column(Modifier.weight(1f)) {
                T(e.title, 19.sp, Color.White, FontWeight.SemiBold, maxLines = 2)
                MatchStatus(e, 22)
            }
        }
    }
}

private fun Color.compositeOver(bg: Color): Color {
    val a = alpha
    return Color(red * a + bg.red * (1 - a), green * a + bg.green * (1 - a), blue * a + bg.blue * (1 - a), 1f)
}

@Composable
private fun CardTeam(t: Team, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TeamBadge(t, 54.dp)
        T(t.name, 17.sp, Color.White, FontWeight.SemiBold, maxLines = 2, align = TextAlign.Center)
    }
}

/** LIVE + score + minute, the final score, or the day and kick-off time. Never a score that is not known. */
@Composable
private fun MatchStatus(e: SportEvent, big: Int) {
    val score = if (e.home?.score != null && e.away?.score != null) e.home.score + " – " + e.away.score else null  // i18n-ignore
    when {
        e.live -> {
            LiveBadge(13)
            score?.let { T(it, big.sp, Color.White, FontWeight.Bold) }
            e.clock?.ifBlank { null }?.let { T(it, 15.sp, SN_SOFT) }
        }
        e.onAir -> {
            // owner 30.11.: what runs now is red, like every live match
            LiveBadge(13)
            T(trf("od %s", SimpleDateFormat("HH:mm", appLocale()).format(Date(e.start))), 14.sp, SN_SOFT)  // i18n-ignore
        }
        e.over -> { T(tr("Kraj"), 14.sp, SN_SOFT); score?.let { T(it, big.sp, Color.White, FontWeight.Bold) } }
        e.stale -> { T(tr("Rezultat kasni"), 13.sp, SN_SOFT); score?.let { T(it, big.sp, Color.White, FontWeight.Bold) } }
        else -> { T(sportDay(e.start), 15.sp, SN_SOFT); T(SimpleDateFormat("HH:mm", appLocale()).format(Date(e.start)), big.sp, Color.White, FontWeight.Bold) }  // i18n-ignore
    }
}

@Composable
private fun LiveBadge(size: Int) {
    Row(Modifier.clip(Rnd(6.dp)).background(SN_LIVE).padding(horizontal = 9.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(Color.White))
        T(tr("UŽIVO"), size.sp, Color.White, FontWeight.Bold)
    }
}

private fun sportDay(t: Long): String {
    var d = 0; while (d < 10 && t >= Sports.dayStart(d + 1)) d++
    return when { t < Sports.dayStart(0) -> SimpleDateFormat("EEE d.M.", appLocale()).format(Date(t)); d == 0 -> tr("Danas"); d == 1 -> tr("Sutra")  // i18n-ignore
        else -> SimpleDateFormat("EEE d.M.", appLocale()).format(Date(t)) }  // i18n-ignore
}
private fun sportWhen(t: Long) = sportDay(t) + " " + SimpleDateFormat("HH:mm", appLocale()).format(Date(t))  // i18n-ignore

/* ==================================================================================== C · match center */

private val MC_TABS = listOf(Triple("over", "Pregled utakmice", R.drawable.lc_info), Triple("stats", "Statistika", R.drawable.lc_bar_chart),
    Triple("lineups", "Postave", R.drawable.lc_users), Triple("table", "Tabela", R.drawable.lc_list), Triple("h2h", "Međusobni", R.drawable.lc_swords))  // i18n-ignore

@Composable
private fun MatchCenter(e: SportEvent, nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val frs = remember(e.id) { HashMap<String, FocusRequester>() }
    fun fr(id: String) = frs.getOrPut(id) { FocusRequester() }
    var ask by remember { mutableStateOf<String?>(null) }   // remind · team
    @Suppress("UNUSED_VARIABLE") val r1 = MatchFollow.rev
    @Suppress("UNUSED_VARIABLE") val r2 = SportPrefs.rev
    @Suppress("UNUSED_VARIABLE") val r3 = Reminders.rev
    val sure = e.channels.distinctBy { it.url }
    val maybe = (e.maybe + e.ai).distinctBy { it.url }.filter { m -> sure.none { it.url == m.url } }.take(8)
    val mine = (sure + maybe).map { Sports.norm(it.name) }
    val external = e.tv.filter { n -> val k = Sports.norm(n); mine.none { it.contains(k) || k.contains(it) } }.distinct().take(6)
    LaunchedEffect(e.id) { delay(80); (SportNav.focus?.let { frs[it] } ?: fr("a:watch")).tryFocus() }
    fun play(c: Channel) { SportNav.focus = "ch:" + c.url; Preview.stop(); playMatch(nav, e, c) }
    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp)) {
        MatchHero(e, Modifier.fillMaxWidth().height(186.dp))
        val sheet = SportNav.sheet
        if (sheet == null) {
            InfoStrip(e)
            Spacer(Modifier.height(10.dp))
            // actions
            val pre = e.state == "pre"
            val remOn = Reminders.all().any { it.id == remId(e) }
            val follow = MatchFollow.has(e.id)
            val teamOn = SportPrefs.favs().any { f -> f.id.isNotBlank() && (f.id == e.home?.id || f.id == e.away?.id) }
            val compOn = e.leagueAbbr in SportPrefs.comps()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                McAction("a:watch", tr("Gledaj"), R.drawable.lc_play, sure.isNotEmpty() || maybe.isNotEmpty(), false, fr("a:watch")) {
                    (sure + maybe).firstOrNull()?.let { play(it) } ?: Toast.makeText(ctx, tr("Nije pronađen kanal s prenosom"), Toast.LENGTH_SHORT).show()
                }
                McAction("a:remind", tr(if (remOn) "Podsjetnik ✓" else "Podsjeti"), R.drawable.lc_bell, pre, remOn, fr("a:remind")) {  // i18n-ignore
                    if (pre) ask = "remind" else Toast.makeText(ctx, tr("Utakmica je već počela"), Toast.LENGTH_SHORT).show()
                }
                McAction("a:my", tr(if (follow) "U mojoj listi" else "Moja lista"), if (follow) R.drawable.lc_star_filled else R.drawable.lc_star, true, follow, fr("a:my")) {
                    SportNav.focus = "a:my"; val on = MatchFollow.toggle(e.id); if (on) FollowWatch.baseline(e)
                }
                McAction("a:team", tr("Prati tim"), R.drawable.lc_shirt, e.home != null || e.away != null, teamOn, fr("a:team")) { SportNav.focus = "a:team"; ask = "team" }
                McAction("a:comp", tr(if (compOn) "Pratiš takmičenje" else "Prati takmičenje"), R.drawable.lc_trophy, e.leagueAbbr.isNotBlank(), compOn, fr("a:comp")) {
                    SportNav.focus = "a:comp"
                    SportPrefs.setComps(if (compOn) SportPrefs.comps() - e.leagueAbbr else SportPrefs.comps() + e.leagueAbbr)
                }
            }
            Spacer(Modifier.height(12.dp))
            T(tr("Uživo na TV"), 19.sp, Color.White, FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            if (sure.isEmpty() && maybe.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(70.dp).clip(Rnd(14.dp)).background(SN_CARD).border(1.dp, SN_LINE, Rnd(14.dp)).padding(horizontal = 18.dp),
                    contentAlignment = Alignment.CenterStart) {
                    Column {
                        T(tr("Nije pronađen kanal s prenosom"), 16.sp, Color.White, FontWeight.SemiBold)
                        T(if (external.isNotEmpty()) tr("Prenose i (nisu u tvojoj listi):") + " " + external.joinToString(", ")
                            else tr("U tvojoj listi kanala trenutno nema potvrđenog prenosa ove utakmice."), 13.sp, SN_SOFT, maxLines = 1)
                    }
                }
            } else {
                LazyRow(Modifier.fillMaxWidth().height(84.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(sure + maybe, key = { _, c -> c.url }) { _, c ->
                        val ok = sure.any { it.url == c.url }
                        ChannelCard(c, if (ok) tr("U TV vodiču") else tr("Moguće · nije potvrđeno"), ok, fr("ch:" + c.url)) { play(c) }
                    }
                }
                if (external.isNotEmpty()) T(tr("Prenose i (nisu u tvojoj listi):") + " " + external.joinToString(", "), 12.sp, SN_SOFT, maxLines = 1,
                    modifier = Modifier.padding(top = 4.dp))
            }
            Spacer(Modifier.weight(1f))
        } else {
            Spacer(Modifier.height(8.dp))
            McSheet(e, sheet, Modifier.fillMaxWidth().weight(1f))
            Spacer(Modifier.height(8.dp))
        }
        // bottom tabs
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp).height(52.dp).clip(Rnd(16.dp)).background(Color(0x99091222)).border(1.dp, SN_LINE, Rnd(16.dp)),
            verticalAlignment = Alignment.CenterVertically) {
            MC_TABS.forEach { (id, label, icon) ->
                Focusable(onClick = { SportNav.focus = "t:$id"; SportNav.sheet = if (SportNav.sheet == id) null else id },
                    onFocus = { SportNav.focus = "t:$id"; if (SportNav.sheet != null) SportNav.sheet = id },
                    focusRequester = fr("t:$id"), shape = Rnd(14.dp), normal = if (SportNav.sheet == id) Color(0x33FFFFFF) else Color.Transparent,
                    focused = SN_CARD_F, focusBorderColor = SN_FOCUS, zoom = 1f, modifier = Modifier.weight(1f).fillMaxHeight().padding(3.dp)) { f ->
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Ico(icon, 18.dp, Color.White); Spacer(Modifier.width(8.dp))
                        T(tr(label), 16.sp, Color.White, if (f || SportNav.sheet == id) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
        }
    }
    when (ask) {
        "remind" -> Popup(tr("Podsjeti me"), { ask = null }, width = 440.dp) {
            val on = Reminders.all().firstOrNull { it.id == remId(e) }
            listOf(0, 5, 10, 15, 30, 60).forEach { m ->
                OptionRow(if (m == 0) tr("Na početku") else trf("%s min prije", m), R.drawable.lc_bell, selected = on?.lead == m) {
                    val ch = sure.firstOrNull()
                    Reminders.add(Reminder(remId(e), matchTitle(e), e.start, ch?.url, ch?.name, ch?.logo, ch?.pid, "sport", lead = m))  // i18n-ignore
                    ask = null; Toast.makeText(ctx, tr("Podsjetnik postavljen"), Toast.LENGTH_SHORT).show()
                }
            }
            if (on != null) OptionRow(tr("Ukloni podsjetnik"), R.drawable.lc_trash_2) { Reminders.remove(on.id); ask = null }
        }
        "team" -> Popup(tr("Prati tim"), { ask = null }, width = 460.dp) {
            listOfNotNull(e.home, e.away).forEach { t ->
                val on = SportPrefs.favs().any { it.id == t.id && t.id.isNotBlank() } || (t.id.isBlank() && MyTeams.has(t.name))
                OptionRow(t.name, R.drawable.lc_shirt, sub = tr(if (on) "Pratiš · OK prestaje" else "OK počinje praćenje"), selected = on) {
                    if (t.id.isNotBlank()) {
                        val l = SportPrefs.favs()
                        SportPrefs.setFavs(if (on) l.filter { it.id != t.id } else l + TeamPick(t.id, t.name, t.logo, e.sport, e.leagueAbbr))
                    } else MyTeams.toggle(t.name)
                    ask = null
                }
            }
        }
    }
    @Suppress("UNUSED_VARIABLE") val unused = scope
}

private fun remId(e: SportEvent) = "spm" + e.id.hashCode()  // i18n-ignore
private fun matchTitle(e: SportEvent) = if (e.home != null && e.away != null) e.home.name + " – " + e.away.name else e.title  // i18n-ignore

@Composable
private fun MatchHero(e: SportEvent, modifier: Modifier) {
    val nat = SportPrefs.isNational(e.leagueAbbr)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (e.fromGuide) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val look = sportLook(e.sport)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Ico(look.first, 30.dp, Color.White); T(tr(look.second), 20.sp, Color.White, FontWeight.Bold)
            }
            T(e.title, 30.sp, Color.White, FontWeight.Bold, maxLines = 2, align = TextAlign.Center)
            MatchStatus(e, 30)
            T(tr("Iz TV vodiča tvojih kanala — rezultat nije poznat."), 14.sp, SN_SOFT)
        } else if (e.home != null && e.away != null) {
            HeroTeam(e.home, e.sport, nat, Modifier.weight(1f), left = true)
            Column(Modifier.width(300.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                HeroLeague(e)
                MatchStatus(e, 54)
            }
            HeroTeam(e.away, e.sport, nat, Modifier.weight(1f), left = false)
        } else Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HeroLeague(e)
            T(e.title, 32.sp, Color.White, FontWeight.Bold, maxLines = 2, align = TextAlign.Center)
            MatchStatus(e, 40)
        }
    }
}

@Composable
private fun HeroLeague(e: SportEvent) {
    T(e.league.ifBlank { e.leagueAbbr }, 20.sp, Color.White, FontWeight.Bold, maxLines = 1, align = TextAlign.Center)
    e.round?.ifBlank { null }?.let { T(it, 15.sp, SN_SOFT, maxLines = 1) }
}

/** a generic shirt in the team's real colours (Wikipedia kit / ESPN colours — no invented sponsor), its crest beside it */
@Composable
private fun HeroTeam(t: Team, sport: String, national: Boolean, modifier: Modifier, left: Boolean) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            if (left) TeamBadge(t, 84.dp)
            if (sport == "football" || t.color != null) Box(Modifier.size(120.dp)) { TeamKit(t, national, 120.dp) }
            if (!left) TeamBadge(t, 84.dp)
        }
        T(t.name, 24.sp, Color.White, FontWeight.Bold, maxLines = 1, align = TextAlign.Center)
    }
}

@Composable
private fun InfoStrip(e: SportEvent) {
    val parts = buildList {
        e.venue?.ifBlank { null }?.let { add(R.drawable.lc_map_pin to it) }
        add(R.drawable.lc_calendar to SimpleDateFormat("EEE, d. MMM yyyy", appLocale()).format(Date(e.start)))  // i18n-ignore
        add(R.drawable.lc_clock to SimpleDateFormat("HH:mm", appLocale()).format(Date(e.start)))  // i18n-ignore
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 60.dp).height(40.dp).clip(Rnd(20.dp)).background(Color(0x8C091222)).border(1.dp, SN_LINE, Rnd(20.dp)),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        parts.forEachIndexed { i, (icon, text) ->
            if (i > 0) Box(Modifier.width(1.dp).height(18.dp).background(SN_LINE))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Ico(icon, 17.dp, Color.White); T(text, 15.sp, Color.White, maxLines = 1)
            }
        }
    }
}

@Composable
private fun RowScope.McAction(id: String, label: String, icon: Int, enabled: Boolean, on: Boolean, fr: FocusRequester, onClick: () -> Unit) {
    Focusable(onClick = onClick, onFocus = { SportNav.focus = id }, focusRequester = fr, shape = Rnd(14.dp),
        normal = if (on) Color(0x33FFFFFF) else SN_CARD, focused = SN_CARD_F, borderColor = SN_LINE, focusBorderColor = SN_FOCUS, zoom = 1f,
        modifier = Modifier.weight(1f).height(50.dp)) { f ->
        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Ico(icon, 19.dp, if (enabled) Color.White else Color(0x66FFFFFF)); Spacer(Modifier.width(8.dp))
            T(label, 16.sp, if (enabled) Color.White else Color(0x80FFFFFF), if (f) FontWeight.SemiBold else FontWeight.Normal)
        }
    }
}

@Composable
private fun ChannelCard(c: Channel, state: String, sure: Boolean, fr: FocusRequester, onClick: () -> Unit) {
    Focusable(onClick = onClick, onFocus = { SportNav.focus = "ch:" + c.url }, focusRequester = fr, shape = Rnd(14.dp), normal = SN_CARD, focused = SN_CARD_F,
        borderColor = SN_LINE, focusBorderColor = SN_FOCUS, zoom = 1f, modifier = Modifier.width(230.dp).fillMaxHeight()) { f ->
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ChannelLogo(c.logo, c.name)
            Column(Modifier.weight(1f)) {
                T(c.name, 16.sp, Color.White, if (f) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(if (sure) Color(0xFF4CAF50) else Color(0xFFFFB300)))
                    T(state + (qualityTag(c.name)?.let { " · $it" } ?: ""), 12.sp, SN_SOFT, maxLines = 1)
                }
            }
        }
    }
}

/* ------------------------------------------------------------------------------------- match center tabs */

@Composable
private fun McSheet(e: SportEvent, tab: String, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var fo by remember { mutableStateOf(false) }
    // 3.0.2.5 (crash 30.11. 18:05): switching tabs showed the previous tab's data for one frame under the new tab's
    // layout (Table read as Line-ups). Each result now carries the tab it belongs to; another tab's result is never drawn.
    val loaded by produceState<Pair<String, Load<Any>>>(tab to Load.Loading, e.id, tab, e.state, e.home?.score, e.away?.score) {
        val r: Load<Any> = try { Load.Ok(withContext(Dispatchers.IO) { McData.load(e, tab) }) } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) { Load.Err(x.message ?: "") }
        value = tab to r
    }
    val data: Load<Any> = if (loaded.first == tab) loaded.second else Load.Loading
    Box(modifier.clip(Rnd(18.dp)).background(Color(0xD9091222)).border(if (fo) 2.dp else 1.dp, if (fo) SN_FOCUS else SN_LINE, Rnd(18.dp))
        .onFocusChanged { fo = it.isFocused }
        .onPreviewKeyEvent { k ->
            if (k.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (k.key) {
                Key.DirectionDown -> if (scroll.value >= scroll.maxValue) false else { scope.launch { scroll.animateScrollBy(140f) }; true }
                Key.DirectionUp -> if (scroll.value <= 0) false else { scope.launch { scroll.animateScrollBy(-140f) }; true }
                else -> false
            }
        }.focusable().padding(horizontal = 22.dp, vertical = 14.dp)) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (val d = data) {
                is Load.Loading -> T(tr("Učitavam…"), 16.sp, SN_SOFT)
                is Load.Err -> T(tr("Nije se učitalo"), 16.sp, SN_SOFT)
                is Load.Ok -> McContent(e, tab, d.value)
            }
        }
    }
}

@Composable
private fun McContent(e: SportEvent, tab: String, v: Any) {
    val none = tr("Za ovu utakmicu izvor trenutno nema ove podatke.")
    when (tab) {
        "over" -> {
            val lines = (v as? List<*>).orEmpty()
            if (e.state == "pre") {
                T(tr("Početak") + ": " + sportWhen(e.start), 17.sp, Color.White)
                e.venue?.let { T(tr("Mjesto") + ": " + it, 16.sp, SN_SOFT) }
                if (e.tv.isNotEmpty()) T(tr("Prenose:") + " " + e.tv.distinct().take(8).joinToString(", "), 16.sp, SN_SOFT, maxLines = 3)
            }
            if (lines.isEmpty() && e.state != "pre") T(none, 16.sp, SN_SOFT)
            lines.forEach { T(it.toString(), 16.sp, Color.White, maxLines = 2) }
        }
        "stats" -> {
            val st = (v as? List<*>).orEmpty().filterIsInstance<Triple<String, String, String>>()
            if (st.isEmpty()) T(if (e.state == "pre") tr("Statistika je dostupna kad utakmica počne.") else none, 16.sp, SN_SOFT)
            st.forEach { (label, h, a) -> McStat(tr(label), h, a) }
        }
        "lineups" -> {
            val l = (v as? List<*>).orEmpty().filterIsInstance<McData.Lineup>()
            if (l.isEmpty()) T(if (e.state == "pre") tr("Postave se objavljuju oko sat vremena prije početka.") else none, 16.sp, SN_SOFT)
            else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(30.dp)) {
                l.take(2).forEach { x ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        T(x.team + (x.formation?.let { "  ·  $it" } ?: ""), 18.sp, Color.White, FontWeight.Bold)  // i18n-ignore
                        x.starters.forEach { T(it, 15.sp, Color.White) }
                        if (x.subs.isNotEmpty()) { T(tr("Klupa"), 14.sp, SN_SOFT, FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp)); x.subs.forEach { T(it, 14.sp, SN_SOFT) } }
                    }
                }
            }
        }
        "table" -> {
            val t = (v as? List<*>).orEmpty().filterIsInstance<Standings.Table>()
            if (t.isEmpty()) T(none, 16.sp, SN_SOFT)
            val mine = setOfNotNull(e.home?.name, e.away?.name).map { Sports.norm(it) }
            t.forEach { tb ->
                if (t.size > 1) T(tb.name, 16.sp, Color.White, FontWeight.Bold)
                Row { listOf("#" to 30, tr("Tim") to 0, tr("Ut.") to 40, tr("Pob.") to 40, tr("Ner.") to 40, tr("Izg.") to 40, tr("Gol r.") to 52, tr("Bod.") to 52).forEach { (h, w) ->  // i18n-ignore
                    T(h, 13.sp, SN_SOFT, FontWeight.SemiBold, modifier = if (w == 0) Modifier.weight(1f) else Modifier.width(w.dp)) } }
                tb.rows.forEach { r ->
                    val my = Sports.norm(r.team) in mine
                    Row(Modifier.fillMaxWidth().clip(Rnd(6.dp)).background(if (my) Color(0x33FFFFFF) else Color.Transparent).padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        T("${r.pos}", 15.sp, Color.White, modifier = Modifier.width(30.dp))
                        T(r.team, 15.sp, Color.White, if (my) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                        listOf(r.gp, r.w, r.d, r.l).forEach { T(it, 15.sp, Color.White, modifier = Modifier.width(40.dp)) }
                        T(r.gd, 15.sp, Color.White, modifier = Modifier.width(52.dp)); T(r.pts, 15.sp, Color.White, FontWeight.Bold, modifier = Modifier.width(52.dp))
                    }
                }
            }
        }
        else -> {
            val g = (v as? List<*>).orEmpty().filterIsInstance<McData.Game>()
            if (g.isEmpty()) T(none, 16.sp, SN_SOFT)
            g.forEach { x ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    T(x.date, 15.sp, SN_SOFT, modifier = Modifier.width(110.dp))
                    T(x.home, 16.sp, Color.White, modifier = Modifier.weight(1f), align = TextAlign.End)
                    T(x.score, 17.sp, Color.White, FontWeight.Bold, modifier = Modifier.width(90.dp), align = TextAlign.Center)
                    T(x.away, 16.sp, Color.White, modifier = Modifier.weight(1f))
                    T(x.comp, 13.sp, SN_SOFT, modifier = Modifier.width(160.dp), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun McStat(label: String, h: String, a: String) {
    val x = h.removeSuffix("%").toFloatOrNull() ?: 0f; val y = a.removeSuffix("%").toFloatOrNull() ?: 0f
    val f = if (x + y > 0) x / (x + y) else .5f
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(Modifier.fillMaxWidth()) {
            T(h, 16.sp, Color.White, FontWeight.Bold, modifier = Modifier.width(60.dp))
            T(label, 15.sp, SN_SOFT, modifier = Modifier.weight(1f), align = TextAlign.Center)
            T(a, 16.sp, Color.White, FontWeight.Bold, modifier = Modifier.width(60.dp), align = TextAlign.End)
        }
        Row(Modifier.fillMaxWidth().height(6.dp).clip(Rnd(3.dp)).background(Color(0x33FFFFFF))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(f.coerceIn(.02f, .98f)).background(Color.White))
        }
    }
}

/** ESPN's match summary (one request, cached: 1 min while live, 30 min otherwise) and what the tabs read from it. */
object McData {
    data class Lineup(val team: String, val formation: String?, val starters: List<String>, val subs: List<String>)
    data class Game(val date: String, val home: String, val away: String, val score: String, val comp: String)
    private val mem = HashMap<String, Pair<Long, JSONObject>>()

    private fun league(e: SportEvent) = Sports.LEAGUES.firstOrNull { e.id.startsWith(it.path + "/") }

    private fun summary(e: SportEvent): JSONObject? {
        val lg = league(e) ?: return null
        val ttl = if (e.live) 60_000L else 30 * 60_000L
        synchronized(mem) { mem[e.id]?.let { if (System.currentTimeMillis() - it.first < ttl) return it.second } }
        val id = e.id.substringAfterLast('/')
        val c = java.net.URL("https://site.api.espn.com/apis/site/v2/sports/${lg.path}/summary?event=$id").openConnection() as java.net.HttpURLConnection  // i18n-ignore
        c.connectTimeout = 8000; c.readTimeout = 10000; c.setRequestProperty("User-Agent", Net.UA)
        val t = try { if (c.responseCode !in 200..299) return null; c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
        val o = JSONObject(t)
        synchronized(mem) { if (mem.size > 30) mem.clear(); mem[e.id] = System.currentTimeMillis() to o }
        return o
    }

    suspend fun load(e: SportEvent, tab: String): Any = when (tab) {
        "over" -> overview(e)
        "stats" -> Sports.stats(e)
        "lineups" -> lineups(e)
        "table" -> league(e)?.let { Standings.load(it) }?.let { t ->
            val mine = setOfNotNull(e.home?.name, e.away?.name).map { Sports.norm(it) }
            // a league with groups: only the group(s) of these two teams
            val g = t.filter { tb -> tb.rows.any { Sports.norm(it.team) in mine } }
            g.ifEmpty { t }
        } ?: emptyList<Standings.Table>()
        else -> h2h(e)
    }

    private suspend fun overview(e: SportEvent): List<String> {
        val own = e.details.map { d ->
            val k = when { d.kind.startsWith("goal") -> "⚽"; d.kind.startsWith("red") -> "🟥"; d.kind.startsWith("yellow") -> "🟨"; else -> "•" }  // i18n-ignore
            listOf(d.minute, k, d.player, "(" + ((if (d.side == "h") e.home?.name else e.away?.name) ?: "") + ")").filter { it.isNotBlank() && it != "()" }.joinToString("  ")  // i18n-ignore
        }
        val ht = e.halftime?.let { listOf(tr("Poluvrijeme") + ": " + it) } ?: emptyList()
        if (own.isNotEmpty()) return ht + own
        return ht + (if (e.state == "pre") emptyList() else try { Sports.details(e) } catch (_: Exception) { emptyList() })
    }

    private fun lineups(e: SportEvent): List<Lineup> = try {
        val r = summary(e)?.optJSONArray("rosters") ?: org.json.JSONArray()
        (0 until r.length()).mapNotNull { r.optJSONObject(it) }.mapNotNull { x ->
            val list = x.optJSONArray("roster") ?: return@mapNotNull null
            val pl = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.map { p ->
                val n = p.optJSONObject("athlete")?.str("displayName") ?: ""
                val no = p.str("jersey"); val pos = p.optJSONObject("position")?.str("abbreviation") ?: ""
                Triple(p.optBoolean("starter"), listOf(no, n).filter { it.isNotBlank() }.joinToString("  ") + if (pos.isNotBlank()) "  ·  $pos" else "", n)  // i18n-ignore
            }.filter { it.third.isNotBlank() }
            if (pl.isEmpty()) null else Lineup(x.optJSONObject("team")?.str("displayName") ?: "", x.str("formation").ifBlank { null },
                pl.filter { it.first }.map { it.second }, pl.filter { !it.first }.map { it.second })
        }.let { l -> if (e.home != null) l.sortedBy { if (Sports.norm(it.team) == Sports.norm(e.home.name)) 0 else 1 } else l }
    } catch (_: Exception) { emptyList() }

    private fun h2h(e: SportEvent): List<Game> = try {
        val a = summary(e)?.optJSONArray("headToHeadGames") ?: org.json.JSONArray()
        val names = HashMap<String, String>()
        e.home?.let { if (it.id.isNotBlank()) names[it.id] = it.name }; e.away?.let { if (it.id.isNotBlank()) names[it.id] = it.name }
        val fmt = SimpleDateFormat("d.M.yyyy", appLocale())  // i18n-ignore
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }  // i18n-ignore
        val out = ArrayList<Game>()
        for (i in 0 until a.length()) {
            val g = a.optJSONObject(i) ?: continue
            val evs = g.optJSONArray("events") ?: continue
            for (j in 0 until evs.length()) {
                val x = evs.optJSONObject(j) ?: continue
                val hid = x.str("homeTeamId"); val aid = x.str("awayTeamId")
                val hs = x.str("homeTeamScore"); val asc = x.str("awayTeamScore")
                val score = if (hs.isNotBlank() && asc.isNotBlank()) "$hs – $asc" else x.str("score")  // i18n-ignore
                val h = names[hid] ?: continue; val aw = names[aid] ?: continue
                if (score.isBlank()) continue
                val d = x.str("gameDate").let { s -> try { fmt.format(iso.parse(s.take(16))!!) } catch (_: Exception) { s.take(10) } }
                out += Game(d, h, aw, score, x.str("leagueName").ifBlank { x.str("leagueAbbreviation") })
            }
        }
        out.distinctBy { it.date + it.home }.take(10)
    } catch (_: Exception) { emptyList() }
}
private const val HDR_DATE = "EEE, d.M.yyyy"  // i18n-ignore

/** icon, name and a matte accent per sport (cards from the TV guide, Match Center) */
private fun sportLook(sport: String): Triple<Int, String, Color> = when (sport) {
    "football" -> Triple(R.drawable.lc_ball, "Fudbal", Color(0xFF1E6B3A))
    "basketball" -> Triple(R.drawable.lc_basketball, "Košarka", Color(0xFF8A4B16))
    "tennis" -> Triple(R.drawable.lc_ball, "Tenis", Color(0xFF6B7A1E))
    "f1" -> Triple(R.drawable.lc_flag, "Formula 1", Color(0xFF7A1A1A))
    "motogp" -> Triple(R.drawable.lc_flag, "MotoGP", Color(0xFF6E2A12))
    "hockey" -> Triple(R.drawable.lc_trophy, "Hokej na ledu", Color(0xFF1C4F7A))
    "handball" -> Triple(R.drawable.lc_ball, "Rukomet", Color(0xFF3A2F7A))
    "volleyball" -> Triple(R.drawable.lc_ball, "Odbojka", Color(0xFF7A5A12))
    "waterpolo" -> Triple(R.drawable.lc_ball, "Vaterpolo", Color(0xFF125A7A))
    "winter" -> Triple(R.drawable.lc_snowflake, "Zimski sportovi", Color(0xFF2B5C86))  // i18n-ignore
    "athletics" -> Triple(R.drawable.lc_dumbbell, "Atletika", Color(0xFF5C3A7A))
    "fight" -> Triple(R.drawable.lc_dumbbell, "Borilački sportovi", Color(0xFF5A1E2E))
    else -> Triple(R.drawable.lc_trophy, "Sport", Color(0xFF26344F))
}

/** a programme from the TV guide: its own title (never cut into made-up "teams"), the channel that shows it */
@Composable
private fun GuideCardBody(e: SportEvent, f: Boolean) {
    val look = sportLook(e.sport)
    Row(Modifier.fillMaxSize().padding(start = 16.dp, end = if (e.sport == "f1") 40.dp else 16.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Ico(look.first, 34.dp, Color.White)
            T(tr(look.second), 13.sp, Color.White, FontWeight.SemiBold, maxLines = 2, align = TextAlign.Center)
        }
        Box(Modifier.padding(horizontal = 12.dp).width(1.dp).fillMaxHeight(.6f).background(SN_LINE))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            T(e.title, 19.sp, Color.White, if (f) FontWeight.Bold else FontWeight.SemiBold, maxLines = 2)
            e.channels.firstOrNull()?.let { c ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChannelLogo(c.logo, c.name)
                    T(c.name.substringAfterLast('|').trim() + if (e.channels.size > 1) "  +" + (e.channels.size - 1) else "", 14.sp, SN_SOFT, maxLines = 1)  // i18n-ignore
                }
            }
        }
        Column(Modifier.widthIn(min = 92.dp).padding(start = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) { MatchStatus(e, 26) }
    }
}

/** a chequered strip (motor racing), drawn — no picture, no brand */
@Composable
private fun CheckerStrip(modifier: Modifier) {
    Canvas(modifier) {
        val n = 2; val cell = size.width / n
        var y = 0f; var row = 0
        while (y < size.height) {
            for (i in 0 until n) if ((i + row) % 2 == 0) drawRect(Color(0x59FFFFFF), Offset(i * cell, y), Size(cell, cell))
            y += cell; row++
        }
    }
}
