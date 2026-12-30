package com.pretorian.tv

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material3.Text
import androidx.compose.foundation.horizontalScroll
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

// owner 30.12.: NEW DAWN — see-through dark glass with a thin white edge, no solid blue boxes and no pills
private val SN_CARD get() = if (Nd.on) Color(0x40000000) else Color(0xCC111C30)
private val SN_CARD_F get() = if (Nd.on) Color(0x33FFFFFF) else Color(0xE61B2A44)
private val SN_LINE get() = if (Nd.on) Color(0x33FFFFFF) else Color(0x2EFFFFFF)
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
    var from = 1                               // where the match was opened from: 0 landing, 1 list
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
            SportNav.level == 2 -> { SportNav.level = if (SportNav.from == 0) 0 else 1; SportNav.focus = null }
            else -> SportNav.level = 0
        }
    }
    Box(Modifier.fillMaxSize()) {
        // owner 30.12.: NEW DAWN — the stadium photo under one soft dark layer (no painted floodlight dots)
        if (Nd.on) { NdBackground(R.drawable.nd_bg_set_stadium); Box(Modifier.fillMaxSize().background(Color(0x73000000))) } else StadiumBackground(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize()) {
            SportHeader()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (SportNav.level) {
                    0, 1 -> if (Nd.on) NdSportMain(feed, nav) else if (SportNav.level == 0) SportLanding(feed, nav) else SportBrowser(feed, nav)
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
    // owner 30.11. ("build it your way"): one look tells what matters — the match for you, your teams, today on a time line;
    // the categories stay one row below
    val chipFrs = remember { List(CATS.size + 3) { FocusRequester() } }
    val heroFr = remember { FocusRequester() }
    @Suppress("UNUSED_VARIABLE") val r1 = MatchFollow.rev
    @Suppress("UNUSED_VARIABLE") val r2 = SportPrefs.rev
    val hero = remember(feed.list, r2) { heroPick(feed.list) }
    LaunchedEffect(Unit) { delay(60); if (SportNav.tile in chipFrs.indices && SportNav.tile > 0) chipFrs[SportNav.tile].tryFocus() else if (hero != null) heroFr.tryFocus() else chipFrs[0].tryFocus() }
    fun open(e: SportEvent) { SportNav.tile = 0; SportNav.matchId = e.id; SportNav.last = e; SportNav.focus = null; SportNav.sheet = null; SportNav.from = 0; SportNav.level = 2 }
    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp)) {
        when {
            feed.noSports -> HeroMessage(tr("Nijedan sport nije izabran"), tr("Izaberi sportove u Postavke › Sport"))
            hero == null && feed.loading -> HeroMessage(tr("Učitavam utakmice…"), null)
            hero == null -> HeroMessage(tr("Trenutno nema utakmica"), tr("Za izabrane sportove danas i narednih dana nema utakmica"))
            else -> HeroCard(hero, heroFr, { open(hero) }) { c -> SportNav.tile = 0; Preview.stop(); playMatch(nav, hero, c) }
        }
        Spacer(Modifier.height(10.dp))
        MyTeamsRow(feed.list, ::open) { SportNav.tile = 0; SettingsNav.section = "sports"; nav.push(Screen.Settings) }  // i18n-ignore
        Spacer(Modifier.height(10.dp))
        DayTimeline(feed.list, Modifier.fillMaxWidth().height(108.dp), ::open)
        Spacer(Modifier.weight(1f))
        val counts = remember(feed.list, r1) {
            mapOf("live" to feed.list.count { it.live || it.onAir }, "soon" to feed.list.count { it.state == "pre" }, "done" to feed.list.count { it.over }, "my" to feed.list.count { MatchFollow.has(it.id) })
        }
        val nLive = counts.getValue("live")  // i18n-ignore
        // 3.0.2.7: nine chips do not fit at full size — smaller, and the row moves with the focus (nothing cut off)
        Row(Modifier.fillMaxWidth().padding(bottom = 14.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CATS.forEachIndexed { i, (id, label, icon) ->
                SportChip(tr(label) + (counts[id]?.let { "  $it" } ?: ""), icon, id == "live" && nLive > 0, chipFrs[i], compact = true) {  // i18n-ignore
                    SportNav.tile = i
                    if (id == "search") openSportSearch(nav) else { SportNav.cat = id; SportNav.page = 0; SportNav.slot = 0; SportNav.level = 1 }
                }
            }
            SportChip(tr("Tabele"), R.drawable.lc_list, false, chipFrs[CATS.size], compact = true) { SportNav.tile = CATS.size; Preview.stop(); nav.push(Screen.Standings) }
            SportChip(tr(if (NoSpoil.on) "Bez spojlera ✓" else "Bez spojlera"), R.drawable.lc_eye_off, NoSpoil.on, chipFrs[CATS.size + 1], compact = true) { SportNav.tile = CATS.size + 1; NoSpoil.on = !NoSpoil.on }  // i18n-ignore
            SportChip(tr("Postavke"), R.drawable.lc_settings, false, chipFrs[CATS.size + 2], compact = true) { SportNav.tile = CATS.size + 2; SettingsNav.section = "sports"; nav.push(Screen.Settings) }  // i18n-ignore
        }
    }
}

/** the match that matters most to you now: your team / followed match / national team live, else live with a channel,
 *  else your next one, else the next big one */
private fun heroPick(list: List<SportEvent>): SportEvent? {
    val real = list.filter { !it.fromGuide }
    return real.filter { it.live && SportPrefs.tier(it) <= 2 }.minByOrNull { SportPrefs.tier(it) }
        ?: real.filter { it.live && it.channels.isNotEmpty() }.minByOrNull { SportPrefs.tier(it) }
        ?: real.filter { it.state == "pre" && SportPrefs.tier(it) <= 2 }.minByOrNull { it.start }
        ?: real.filter { it.live }.firstOrNull()
        ?: real.filter { it.state == "pre" }.minWithOrNull(compareBy({ SportPrefs.tier(it) }, { it.start }))
        ?: list.firstOrNull { it.onAir }
}

@Composable
private fun HeroMessage(title: String, sub: String?) {
    Column(Modifier.fillMaxWidth().height(150.dp).clip(Rnd(18.dp)).background(SN_CARD).border(1.dp, SN_LINE, Rnd(18.dp)).padding(22.dp),
        verticalArrangement = Arrangement.Center) {
        T(title, 24.sp, Color.White, FontWeight.SemiBold); sub?.let { T(it, 16.sp, SN_SOFT) }
    }
}

/** "For you": the big card on top — OK opens the match, the Watch button plays the best channel at once */
@Composable
private fun HeroCard(e: SportEvent, fr: FocusRequester, onOpen: () -> Unit, onPlay: (Channel) -> Unit) {
    val best = remember(e.channels, e.maybe, e.ai) { BestChannel.rank(e).firstOrNull() }
    val why = when { SportPrefs.tier(e) == 0 -> tr("Tvoj tim"); SportPrefs.tier(e) == 1 -> tr("Pratiš ovu utakmicu"); SportPrefs.tier(e) == 2 -> tr("Reprezentacija"); else -> tr("Za tebe") }
    Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Focusable(onClick = onOpen, focusRequester = fr, shape = Rnd(18.dp), normal = Color(0xE6182A47), focused = Color(0xF21E3356),
            borderColor = SN_LINE, focusBorderColor = SN_FOCUS, zoom = 1f, modifier = Modifier.weight(1f).fillMaxHeight()) { f ->
            Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 14.dp), verticalArrangement = Arrangement.Center) {
                T(why + " · " + e.league.ifBlank { e.leagueAbbr } + (e.round?.let { " · $it" } ?: ""), 14.sp, SN_SOFT, maxLines = 1)  // i18n-ignore
                Spacer(Modifier.height(8.dp))
                if (e.home != null && e.away != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TeamBadge(e.home, 46.dp); T(e.home.name, 24.sp, Color.White, FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f, false))
                    T(scoreOrTime(e), 34.sp, Color.White, FontWeight.ExtraBold)
                    T(e.away.name, 24.sp, Color.White, FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f, false)); TeamBadge(e.away, 46.dp)
                } else T(e.title, 24.sp, Color.White, FontWeight.Bold, maxLines = 1)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (e.live || e.onAir) LiveBadge(13) else T(sportWhen(e.start), 15.sp, Color.White, FontWeight.SemiBold)
                    e.clock?.ifBlank { null }?.takeIf { e.live }?.let { T(it, 15.sp, Color.White) }
                    T(best?.let { it.name.substringAfterLast('|').trim() + " · " + tr(BestChannel.why(it, e)) } ?: tr("Nije pronađen kanal s prenosom"), 15.sp, SN_SOFT, maxLines = 1)  // i18n-ignore
                }
            }
            @Suppress("UNUSED_VARIABLE") val u = f
        }
        if (best != null && !e.over) Focusable(onClick = { onPlay(best) }, shape = Rnd(18.dp), normal = Color(0xF2FFFFFF), focused = Color.White,
            borderColor = SN_LINE, focusBorderColor = Color(0xFF7FB2FF), zoom = 1.03f, modifier = Modifier.width(170.dp).fillMaxHeight()) { _ ->
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Ico(R.drawable.lc_play, 34.dp, Color(0xFF0A1428))
                T(tr("Gledaj"), 22.sp, Color(0xFF0A1428), FontWeight.Bold)
                T(tr("jedan OK"), 13.sp, Color(0xFF44506A))
            }
        }
    }
}

private fun scoreOrTime(e: SportEvent): String = when {
    (e.live || e.over) && NoSpoil.hidden(e) -> "– : –"  // i18n-ignore
    (e.live || e.over) && e.home?.score != null && e.away?.score != null -> e.home.score + " – " + e.away.score  // i18n-ignore
    else -> SimpleDateFormat("HH:mm", appLocale()).format(Date(e.start))  // i18n-ignore
}

/** your teams (Settings › Sport › Favourites and national teams): next match or last result, OK opens it */
@Composable
private fun MyTeamsRow(list: List<SportEvent>, open: (SportEvent) -> Unit, onAdd: () -> Unit) {
    // 3.0.2.7: a team chosen both as favourite and as national team ("Bosnia & Herzegovina" / "Bosnia-Herzegovina") is one card
    val teams = remember(SportPrefs.rev) { (SportPrefs.favs() + SportPrefs.nations()).distinctBy { SportPrefs.nameKey(it.name) }.take(4) }
    T(tr("Moji timovi"), 16.sp, Color.White, FontWeight.SemiBold, modifier = Modifier.padding(bottom = 6.dp))
    if (teams.isEmpty()) {
        SportChip(tr("Dodaj svoje timove u Postavke › Sport"), R.drawable.lc_plus, false, null, modifier = Modifier.fillMaxWidth()) { onAdd() }
        return
    }
    Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        teams.forEach { t ->
            val k = Sports.norm(t.name)
            fun has(e: SportEvent) = !e.fromGuide && listOfNotNull(e.home, e.away).any { (t.id.isNotBlank() && it.id == t.id) || Sports.norm(it.name) == k }
            val live = list.firstOrNull { it.live && has(it) }
            val next = list.filter { it.state == "pre" && has(it) }.minByOrNull { it.start }
            val last = list.filter { it.over && has(it) }.maxByOrNull { it.start }
            val ev = live ?: next ?: last
            val other = ev?.let { e -> listOfNotNull(e.home, e.away).firstOrNull { !((t.id.isNotBlank() && it.id == t.id) || Sports.norm(it.name) == k) }?.name }
            val line = when {
                live != null -> tr("UŽIVO") + " " + scoreOrTime(live) + (other?.let { " · $it" } ?: "")  // i18n-ignore
                next != null -> shortWhen(next.start) + (other?.let { " · $it" } ?: "")  // i18n-ignore
                last != null -> tr("Kraj") + " " + scoreOrTime(last) + (other?.let { " · $it" } ?: "")  // i18n-ignore
                else -> tr("nema zakazanih utakmica")
            }
            Focusable(onClick = { ev?.let(open) }, shape = Rnd(14.dp), normal = SN_CARD, focused = SN_CARD_F, borderColor = if (live != null) SN_LIVE else SN_LINE,
                focusBorderColor = SN_FOCUS, zoom = 1f, modifier = Modifier.weight(1f).fillMaxHeight()) { _ ->
                Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TeamBadge(Team(t.name, t.name.take(3).uppercase(), t.logo, null, null, null, t.id), 36.dp)
                    Column(Modifier.weight(1f)) {
                        T(t.name, 15.sp, Color.White, FontWeight.SemiBold, maxLines = 1)
                        T(line, 12.sp, if (live != null) Color(0xFFFF8A80) else SN_SOFT, maxLines = 2)
                    }
                }
            }
        }
    }
}

/** today on a time line (8 hours in view, a red line for "now"); ◀ ▶ walk the matches in time order, OK opens one */
@Composable
private fun DayTimeline(list: List<SportEvent>, modifier: Modifier, open: (SportEvent) -> Unit) {
    // 3.0.2.7 (owner: "what is this squeezed in here?"): only real matches of the score feed (the guide's broadcasts are under
    // Live), in time order, at most two side by side — a match that would be the third at the same time is counted, not drawn
    val dur = { e: SportEvent -> if (e.sport == "football") 2 * 3600_000L else 90 * 60_000L }
    val (today, lanes, hiddenN) = remember(list) {
        val all = list.filter { !it.fromGuide && it.start >= Sports.dayStart(0) && it.start < Sports.dayStart(1) }
            .sortedWith(compareBy({ SportPrefs.tier(it) }, { it.start }))
        val ends = longArrayOf(0L, 0L); val keep = ArrayList<Pair<SportEvent, Int>>()
        all.sortedBy { it.start }.sortedBy { SportPrefs.tier(it) }.forEach { e ->
            // the matches that matter to you get a lane first
            val l = (0..1).firstOrNull { ln -> keep.none { (o, lo) -> lo == ln && o.start < e.start + dur(e) && e.start < o.start + dur(o) } }
            if (l != null) keep += e to l
        }
        @Suppress("UNUSED_VARIABLE") val unused = ends
        val k = keep.sortedBy { it.first.start }
        Triple(k.map { it.first }, k.map { it.second }, all.size - k.size)
    }
    val guideN = remember(list) { list.count { it.fromGuide && it.onAir } }
    T(tr("Danas") + "  ·  " + tr("◀ ▶ kroz sate") + (if (hiddenN > 0) "  ·  " + trf("još %s u Predstojeće", hiddenN) else "") +  // i18n-ignore
        (if (guideN > 0) "  ·  " + trf("%s prenosa uživo na tvojim kanalima", guideN) else ""), 15.sp, Color.White, FontWeight.SemiBold, maxLines = 1,  // i18n-ignore
        modifier = Modifier.padding(bottom = 6.dp))
    if (today.isEmpty()) { SportChip(tr("Danas nema utakmica za izabrane sportove"), R.drawable.lc_calendar, false, null, modifier = Modifier.fillMaxWidth()) {}; return }
    val now = System.currentTimeMillis()
    var sel by remember(today.size) { mutableIntStateOf(today.indexOfFirst { it.live || it.onAir }.takeIf { it >= 0 } ?: today.indexOfFirst { it.start >= now }.takeIf { it >= 0 } ?: (today.size - 1)) }
    var fo by remember { mutableStateOf(false) }
    val hour = 3600_000L; val span = 8 * hour
    val ws = ((today[sel.coerceIn(0, today.size - 1)].start - 2 * hour) / hour * hour).coerceAtLeast(Sports.dayStart(0)).coerceAtMost(Sports.dayStart(1) - span)
    val hm = remember { SimpleDateFormat("HH:mm", appLocale()) }  // i18n-ignore
    BoxWithConstraints(modifier.clip(Rnd(16.dp)).background(SN_CARD).border(if (fo) 2.5.dp else 1.dp, if (fo) SN_FOCUS else SN_LINE, Rnd(16.dp))
        .onFocusChanged { fo = it.isFocused }
        .onPreviewKeyEvent { k ->
            if (k.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (k.key) {
                Key.DirectionRight -> { if (sel < today.size - 1) { sel++; true } else true }
                Key.DirectionLeft -> { if (sel > 0) { sel--; true } else true }
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { open(today[sel]); true }
                else -> false
            }
        }.focusable()) {
        val w = maxWidth
        fun x(t: Long) = w * ((t - ws).toFloat() / span)
        for (h in 0..8 step 2) T(hm.format(Date(ws + h * hour)), 12.sp, SN_SOFT, modifier = Modifier.offset(x = (x(ws + h * hour) + 6.dp).coerceAtMost(w - 44.dp), y = 4.dp))
        if (now in ws..(ws + span)) Box(Modifier.offset(x = x(now)).padding(top = 22.dp).width(3.dp).fillMaxHeight().background(SN_LIVE))
        today.forEachIndexed { i, e ->
            val x0 = x(e.start); val x1 = x(e.start + dur(e))
            if (x1 < 0.dp || x0 > w) return@forEachIndexed
            val on = i == sel && fo
            val look = sportLook(e.sport)
            Box(Modifier.offset(x = x0.coerceAtLeast(0.dp) + 2.dp, y = (24 + lanes[i] * 41).dp).width((x1 - x0.coerceAtLeast(0.dp) - 4.dp).coerceAtLeast(40.dp)).height(38.dp)
                .clip(Rnd(10.dp)).background(if (e.live || e.onAir) Color(0xF2241F33) else look.third.copy(alpha = .55f))
                .border(if (on) 2.5.dp else 1.dp, if (on) SN_FOCUS else if (e.live || e.onAir) SN_LIVE else SN_LINE, Rnd(10.dp)).padding(horizontal = 8.dp),
                contentAlignment = Alignment.CenterStart) {
                Column {
                    T(when { e.live || e.onAir -> tr("UŽIVO") + (e.clock?.let { " $it" } ?: ""); e.over -> tr("Kraj"); else -> hm.format(Date(e.start)) } + " · " + e.leagueAbbr.ifBlank { e.league },  // i18n-ignore
                        11.sp, if (e.live || e.onAir) Color(0xFFFF8A80) else SN_SOFT, maxLines = 1)
                    T(if (e.home != null && e.away != null) e.home.name + " " + scoreOrTime(e).let { if (e.state == "pre") "–" else it } + " " + e.away.name else e.title,  // i18n-ignore
                        13.sp, Color.White, FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

/** Sport › "No spoilers": finished (and running) scores stay hidden until you open the match and ask for it */
object NoSpoil {
    var on: Boolean
        get() = rev.let { Prefs.bool(NS_KEY, false) }
        set(v) { Prefs.put(NS_KEY, v); rev++ }
    var rev by mutableIntStateOf(0)
    private val shown = HashSet<String>()
    fun hidden(e: SportEvent) = on && e.over && e.id !in shown
    fun show(id: String) { shown += id; rev++ }
}
private const val NS_KEY = "sp_nospoil"  // i18n-ignore

/** the channels of a match from the best for you: worked when last tried, then FHD / UHD before HD, then your region */
object BestChannel {
    fun rank(e: SportEvent): List<Channel> {
        val sure = e.channels.distinctBy { it.url }
        val maybe = (e.maybe + e.ai).distinctBy { it.url }.filter { m -> sure.none { it.url == m.url } }
        fun q(c: Channel) = when (qualityTag(c.name)) { "UHD", "4K", "FHD" -> 0; "HD" -> 1; else -> 2 }  // i18n-ignore
        fun h(c: Channel) = when (ChannelHealth.of(c.url)) { true -> 0; null -> 1; false -> 3 }
        val cmp = compareBy<Channel>({ h(it) }, { q(it) }, { Sports.regionRank(it.name) })
        return sure.sortedWith(cmp) + maybe.sortedWith(cmp)
    }
    fun why(c: Channel, e: SportEvent): String {
        val sure = e.channels.any { it.url == c.url }
        return when {
            !sure -> "moguće · nije potvrđeno"
            ChannelHealth.of(c.url) == true -> "radio pri zadnjoj provjeri"
            ChannelHealth.of(c.url) == false -> "zadnji put nije radio"
            else -> "u TV vodiču"
        }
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
private fun SportChip(label: String, icon: Int?, on: Boolean, fr: FocusRequester?, modifier: Modifier = Modifier, onFocus: (() -> Unit)? = null,
                      compact: Boolean = false, onClick: () -> Unit) {
    Focusable(onClick = onClick, onFocus = onFocus, focusRequester = fr, shape = Rnd(14.dp), normal = if (on) Color(0x33FFFFFF) else SN_CARD,
        focused = SN_CARD_F, borderColor = if (on) Color(0x80FFFFFF) else SN_LINE, focusBorderColor = SN_FOCUS, zoom = 1f,
        modifier = modifier.height(if (compact) 44.dp else 50.dp)) { f ->
        Row(Modifier.fillMaxHeight().padding(horizontal = if (compact) 13.dp else 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            icon?.let { Ico(it, if (compact) 17.dp else 20.dp, Color.White) }
            T(label, if (compact) 15.sp else 17.sp, Color.White, if (f || on) FontWeight.SemiBold else FontWeight.Normal)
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
                                SportNav.focus = null; SportNav.sheet = null; SportNav.from = 1; SportNav.level = 2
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
        e.over && NoSpoil.hidden(e) -> { T(tr("Kraj"), 14.sp, SN_SOFT); T(tr("Rezultat skriven"), (big * .5f).toInt().coerceAtLeast(14).sp, SN_SOFT, FontWeight.SemiBold) }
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
/** "25.3. 20:45" — no weekday, for narrow places */
private fun shortWhen(t: Long): String = if (t < Sports.dayStart(2)) sportWhen(t) else SimpleDateFormat("d.M. HH:mm", appLocale()).format(Date(t))  // i18n-ignore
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
    LaunchedEffect(e.id) { delay(120); if (!(SportNav.focus?.let { frs[it] }?.tryFocus() ?: false)) fr("a:watch").tryFocus() }
    fun play(c: Channel) { SportNav.focus = "ch:" + c.url; Preview.stop(); playMatch(nav, e, c) }
    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp)) {
        MatchHero(e, Modifier.fillMaxWidth().height(168.dp))
        val sheet = SportNav.sheet
        if (sheet == null) {
            val hidden = NoSpoil.hidden(e)
            if (!e.fromGuide && (e.live || e.over) && !hidden && e.details.isNotEmpty()) MatchFlow(e, Modifier.fillMaxWidth().height(52.dp))
            else InfoStrip(e)
            Spacer(Modifier.height(12.dp))
            val ranked = remember(e.channels, e.maybe, e.ai) { BestChannel.rank(e) }
            val extra by produceState<McData.Extra?>(null, e.id) {
                value = if (e.fromGuide) null else try { withContext(Dispatchers.IO) { McData.extra(e) } } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (_: Exception) { null }
            }
            Row(Modifier.fillMaxWidth().height(118.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // owner 30.12.: every card can be reached with ◀ ▶ (form opens head-to-head, information the other channels)
                if (!e.fromGuide) Focusable(onClick = { SportNav.focus = "c:form"; SportNav.sheet = "h2h" }, onFocus = { SportNav.focus = "c:form" }, focusRequester = fr("c:form"),
                    shape = Rnd(16.dp), normal = Color.Transparent, focused = Color.Transparent, focusBorderColor = SN_FOCUS, zoom = 1f,
                    modifier = Modifier.weight(1f).fillMaxHeight()) { _ -> FormCard(e, extra, Modifier.fillMaxSize()) }
                val odds = extra?.odds
                if (odds != null && !hidden && e.state == "pre") OddsCard(e, odds, Modifier.weight(1f).fillMaxHeight())
                else Focusable(onClick = { SportNav.focus = "c:info"; ask = "channels" }, onFocus = { SportNav.focus = "c:info" }, focusRequester = fr("c:info"),
                    shape = Rnd(16.dp), normal = Color.Transparent, focused = Color.Transparent, focusBorderColor = SN_FOCUS, zoom = 1f,
                    modifier = Modifier.weight(1f).fillMaxHeight()) { _ -> InfoCard(e, external, Modifier.fillMaxSize()) }
                BestCard(e, ranked, fr("a:watch"), Modifier.weight(1.25f).fillMaxHeight(), onMore = { SportNav.focus = "a:watch"; ask = "channels" }) { play(it) }
            }
            Spacer(Modifier.height(12.dp))
            val pre = e.state == "pre"
            val remOn = Reminders.all().any { it.id == remId(e) }
            val follow = MatchFollow.has(e.id)
            val teamOn = SportPrefs.favs().any { f -> f.id.isNotBlank() && (f.id == e.home?.id || f.id == e.away?.id) }
            val compOn = e.leagueAbbr in SportPrefs.comps()
            @Suppress("UNUSED_VARIABLE") val rc = ScoreCorner.rev
            val cornerOn = ScoreCorner.id == e.id
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (hidden) McAction("a:reveal", tr("Prikaži rezultat"), R.drawable.lc_eye, true, false, fr("a:reveal")) { SportNav.focus = "a:reveal"; NoSpoil.show(e.id) }
                if (pre) McAction("a:remind", tr(if (remOn) "Podsjetnik ✓" else "Podsjeti"), R.drawable.lc_bell, true, remOn, fr("a:remind")) { SportNav.focus = "a:remind"; ask = "remind" }  // i18n-ignore
                McAction("a:my", tr(if (follow) "U mojoj listi" else "Moja lista"), if (follow) R.drawable.lc_star_filled else R.drawable.lc_star, true, follow, fr("a:my")) {
                    SportNav.focus = "a:my"; val on = MatchFollow.toggle(e.id); if (on) FollowWatch.baseline(e)
                }
                if (!e.fromGuide) McAction("a:team", tr("Prati tim"), R.drawable.lc_shirt, e.home != null || e.away != null, teamOn, fr("a:team")) { SportNav.focus = "a:team"; ask = "team" }
                if (!e.fromGuide && e.leagueAbbr.isNotBlank()) McAction("a:comp", tr(if (compOn) "Pratiš takmičenje" else "Prati takmičenje"), R.drawable.lc_trophy, true, compOn, fr("a:comp")) {
                    SportNav.focus = "a:comp"
                    SportPrefs.setComps(if (compOn) SportPrefs.comps() - e.leagueAbbr else SportPrefs.comps() + e.leagueAbbr)
                }
                if (!e.fromGuide && !e.over) McAction("a:corner", tr(if (cornerOn) "Rezultat u uglu ✓" else "Rezultat u uglu"), R.drawable.lc_tv, true, cornerOn, fr("a:corner")) {  // i18n-ignore
                    SportNav.focus = "a:corner"; ScoreCorner.toggle(e)
                    Toast.makeText(ctx, tr(if (ScoreCorner.id == e.id) "Rezultat ove utakmice stoji u uglu ekrana dok gledaš" else "Rezultat u uglu isključen"), Toast.LENGTH_SHORT).show()
                }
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
        "channels" -> Popup(tr("Kanali s prenosom"), { ask = null }, width = 560.dp) {
            BestChannel.rank(e).forEach { c -> OptionRow(c.name.substringAfterLast('|').trim(), R.drawable.lc_tv, sub = tr(BestChannel.why(c, e)) + (qualityTag(c.name)?.let { " · $it" } ?: "")) { ask = null; play(c) } }  // i18n-ignore
        }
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
    Row(Modifier.fillMaxWidth().padding(horizontal = 60.dp).height(40.dp).clip(Rnd(if (Nd.on) 10.dp else 20.dp)).background(if (Nd.on) Color(0x33000000) else Color(0x8C091222)).border(1.dp, SN_LINE, Rnd(if (Nd.on) 10.dp else 20.dp)),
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
        modifier = Modifier.weight(1f).height(if (Nd.on) 60.dp else 50.dp)) { f ->
        // owner 30.12.: NEW DAWN — the sign above a short name (like the player bar), never a cut "Follow te…"
        if (Nd.on) Column(Modifier.fillMaxSize().padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Ico(icon, 20.dp, if (enabled) Color.White else Color(0x66FFFFFF)); Spacer(Modifier.height(4.dp))
            NdCutText(label, 14f, if (enabled) Color.White else Color(0x80FFFFFF), if (f) FontWeight.SemiBold else FontWeight.Normal)
        } else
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

    /** form of both teams (W / D / L, oldest first) and ESPN's pre-match projection (home, draw, away in %) */
    class Extra(val formHome: String, val formAway: String, val odds: Triple<Float, Float, Float>?)
    fun extra(e: SportEvent): Extra? {
        val o = summary(e) ?: return null
        fun form(a: org.json.JSONArray?, teamId: String?, name: String?): String {
            if (a == null) return ""
            for (i in 0 until a.length()) {
                val t = a.optJSONObject(i) ?: continue
                val tid = t.optJSONObject("team")?.str("id") ?: ""
                val tn = t.optJSONObject("team")?.str("displayName") ?: ""
                if (!(teamId?.isNotBlank() == true && tid == teamId) && Sports.norm(tn) != Sports.norm(name ?: "-")) continue
                val ev = t.optJSONArray("events") ?: continue
                return (0 until ev.length()).mapNotNull { ev.optJSONObject(it)?.str("gameResult")?.firstOrNull()?.uppercaseChar() }
                    .filter { it == 'W' || it == 'D' || it == 'L' }.reversed().joinToString("")
            }
            return ""
        }
        val fa = o.optJSONArray("lastFiveGames") ?: o.optJSONObject("boxscore")?.optJSONArray("form")
        val fh = form(fa, e.home?.id, e.home?.name); val fw = form(fa, e.away?.id, e.away?.name)
        val pr = o.optJSONObject("predictor")
        val odds = pr?.let { p ->
            val h = p.optJSONObject("homeTeam")?.str("gameProjection")?.toFloatOrNull()
            val a = p.optJSONObject("awayTeam")?.str("gameProjection")?.toFloatOrNull()
            val d = p.optJSONObject("homeTeam")?.str("teamChanceTie")?.toFloatOrNull() ?: if (h != null && a != null) (100f - h - a).coerceAtLeast(0f) else null
            if (h != null && a != null && h + a > 0f) Triple(h, d ?: 0f, a) else null
        }
        return Extra(fh, fw, odds)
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

/* ---------------------------------------------------------------------------------- match center cards (owner 30.11.) */

/** the match on a line from 0 to 90' (120' in extra time): goals and cards at their minute, in the teams' colours, a red line
 *  where a running match is now. Only events the score feed reported. */
@Composable
private fun MatchFlow(e: SportEvent, modifier: Modifier) {
    val evs = e.details.filter { it.kind.startsWith("goal") || it.kind.startsWith("yellow") || it.kind.startsWith("red") }
    fun min(s: String) = Regex("\\d+").findAll(s).map { it.value.toInt() }.toList().let { l -> if (l.isEmpty()) null else l.sum() }
    val nowMin = if (e.live) e.clock?.let { min(it) } else null
    val end = maxOf(90, evs.mapNotNull { min(it.minute) }.maxOrNull() ?: 0, nowMin ?: 0).let { if (it > 90) 120 else 90 }
    BoxWithConstraints(modifier.clip(Rnd(14.dp)).background(SN_CARD).border(1.dp, SN_LINE, Rnd(14.dp))) {
        val w = maxWidth - 24.dp
        fun x(m: Int) = 12.dp + w * (m.toFloat() / end).coerceIn(0f, 1f)
        Box(Modifier.offset(x = x(45)).padding(vertical = 6.dp).width(1.dp).fillMaxHeight().background(Color(0x4DFFFFFF)))
        nowMin?.let { Box(Modifier.offset(x = x(it)).padding(vertical = 4.dp).width(3.dp).fillMaxHeight().background(SN_LIVE)) }
        evs.forEach { d ->
            val m = min(d.minute) ?: return@forEach
            val home = d.side == "h"
            val icon = when { d.kind.startsWith("goal") -> "⚽"; d.kind.startsWith("red") -> "🟥"; else -> "🟨" }  // i18n-ignore
            val col = when { d.kind.startsWith("goal") -> Color.White; d.kind.startsWith("red") -> Color(0xFFFF6B6B); else -> Color(0xFFFFC94D) }
            T(icon + " " + d.minute + " " + d.player.substringAfterLast(' '), 12.sp, col, FontWeight.SemiBold, maxLines = 1,  // i18n-ignore
                modifier = Modifier.offset(x = (x(m) - 10.dp).coerceIn(4.dp, maxWidth - 120.dp), y = if (home) 5.dp else 28.dp))
        }
        T((e.home?.abbr ?: "") , 11.sp, SN_SOFT, modifier = Modifier.align(Alignment.TopEnd).padding(end = 8.dp, top = 5.dp))
        T((e.away?.abbr ?: ""), 11.sp, SN_SOFT, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 5.dp))
    }
}

@Composable
private fun CardTitle(t: String) = T(t, 13.sp, SN_SOFT, maxLines = 1)

/** the last five results of both teams (ESPN), green win · grey draw · red loss */
@Composable
private fun FormCard(e: SportEvent, x: McData.Extra?, modifier: Modifier) {
    Column(modifier.clip(Rnd(14.dp)).background(SN_CARD).border(1.dp, SN_LINE, Rnd(14.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CardTitle(tr("Forma · zadnjih 5"))
        if (x == null || (x.formHome.isEmpty() && x.formAway.isEmpty())) { T(tr("Forma trenutno nije dostupna."), 14.sp, SN_SOFT); return@Column }
        listOf(e.home to x.formHome, e.away to x.formAway).forEach { (t, f) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                T(t?.abbr?.ifBlank { null } ?: t?.name?.take(3) ?: "", 15.sp, Color.White, FontWeight.Bold, modifier = Modifier.width(48.dp))
                f.takeLast(5).forEach { r -> Box(Modifier.size(12.dp).clip(CircleShape).background(when (r) { 'W' -> Color(0xFF4CAF50); 'L' -> Color(0xFFE53935); else -> Color(0xFF9E9E9E) })) }
            }
        }
    }
}

/** ESPN's projection before kick-off, when it gives one */
@Composable
private fun OddsCard(e: SportEvent, o: Triple<Float, Float, Float>, modifier: Modifier) {
    Column(modifier.clip(Rnd(14.dp)).background(SN_CARD).border(1.dp, SN_LINE, Rnd(14.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CardTitle(tr("Šanse (ESPN)"))
        val (h, d, a) = o
        Row(Modifier.fillMaxWidth().height(12.dp).clip(Rnd(6.dp))) {
            Box(Modifier.weight(h.coerceAtLeast(.01f)).fillMaxHeight().background(e.home?.color ?: Color(0xFF4F8EF7)))
            if (d > 0f) Box(Modifier.weight(d).fillMaxHeight().background(Color(0xFF9E9E9E)))
            Box(Modifier.weight(a.coerceAtLeast(.01f)).fillMaxHeight().background(e.away?.color ?: Color(0xFFF7B24F)))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val hl = (e.home?.abbr ?: "") + " " + h.toInt() + PCT; val al = (e.away?.abbr ?: "") + " " + a.toInt() + PCT
            T(hl, 14.sp, Color.White)
            if (d > 0f) T(trf("neriješeno %s", d.toInt()) + PCT, 14.sp, SN_SOFT)
            T(al, 14.sp, Color.White)
        }
    }
}

/** where and when, and the stations that carry it elsewhere */
@Composable
private fun InfoCard(e: SportEvent, external: List<String>, modifier: Modifier) {
    Column(modifier.clip(Rnd(14.dp)).background(SN_CARD).border(1.dp, SN_LINE, Rnd(14.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CardTitle(tr("Informacije o utakmici"))
        e.venue?.ifBlank { null }?.let { Row(verticalAlignment = Alignment.CenterVertically) { Ico(R.drawable.lc_map_pin, 15.dp, Color.White); Spacer(Modifier.width(6.dp)); T(it, 14.sp, Color.White) } }
        Row(verticalAlignment = Alignment.CenterVertically) { Ico(R.drawable.lc_calendar, 15.dp, Color.White); Spacer(Modifier.width(6.dp)); T(sportWhen(e.start), 14.sp, Color.White) }
        if (external.isNotEmpty()) T(tr("Prenose i (nisu u tvojoj listi):") + " " + external.joinToString(", "), 12.sp, SN_SOFT, maxLines = 2)
    }
}

/** the best channel for you (worked when last tried, best picture, your region) — OK plays it; the rest one OK away */
@Composable
private fun BestCard(e: SportEvent, ranked: List<Channel>, fr: FocusRequester, modifier: Modifier, onMore: () -> Unit, onPlay: (Channel) -> Unit) {
    val ctx = LocalContext.current
    val best = ranked.firstOrNull()
    Focusable(onClick = { if (best != null) onPlay(best) else Toast.makeText(ctx, tr("Nije pronađen kanal s prenosom"), Toast.LENGTH_SHORT).show() },
        onMenu = if (ranked.size > 1) onMore else null, onFocus = { SportNav.focus = "a:watch" }, focusRequester = fr, shape = Rnd(14.dp),
        normal = Color(0xE61B2B44), focused = SN_CARD_F, borderColor = SN_LINE, focusBorderColor = SN_FOCUS, zoom = 1f, modifier = modifier) { _ ->
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CardTitle(tr("Najbolji kanal za tebe"))
            if (best == null) { T(tr("Nije pronađen kanal s prenosom"), 16.sp, Color.White, FontWeight.SemiBold, maxLines = 2); return@Column }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Ico(R.drawable.lc_play, 18.dp, Color.White)
                T(best.name.substringAfterLast('|').trim(), 18.sp, Color.White, FontWeight.Bold, maxLines = 1)
            }
            T(listOfNotNull(qualityTag(best.name), tr(BestChannel.why(best, e))).joinToString(" · "), 13.sp, SN_SOFT, maxLines = 1)  // i18n-ignore
            if (ranked.size > 1) T(trf("još %s kanala · drži OK", ranked.size - 1), 12.sp, SN_SOFT, maxLines = 1)
        }
    }
}

/** Sport › "Score in the corner": the score of one match stays in a small box in the corner while you watch anything else */
object ScoreCorner {
    var rev by mutableIntStateOf(0)
    var id by mutableStateOf<String?>(null)
    var ev by mutableStateOf<SportEvent?>(null)
    fun toggle(e: SportEvent) { if (id == e.id) { id = null; ev = null } else { id = e.id; ev = e }; rev++ }
}

@Composable
fun ScoreCornerOverlay() {
    val id = ScoreCorner.id ?: return
    LaunchedEffect(id) {
        while (ScoreCorner.id == id) {
            try {
                if (SportCache.today == null || System.currentTimeMillis() - SportCache.todayAt > 60_000L) {
                    SportCache.today = withContext(Dispatchers.IO) { Sports.day(0) }; SportCache.todayAt = System.currentTimeMillis()
                }
                SportCache.today?.firstOrNull { it.id == id }?.let { ScoreCorner.ev = it }
            } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (_: Exception) {}
            val e = ScoreCorner.ev
            // a finished match stays 10 minutes, then the box closes by itself
            if (e != null && e.over && System.currentTimeMillis() - e.observedAt > 10 * 60_000L) { ScoreCorner.id = null; ScoreCorner.ev = null; ScoreCorner.rev++; break }
            delay(60_000)
        }
    }
    val e = ScoreCorner.ev ?: return
    if (e.home == null || e.away == null) return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
        Row(Modifier.padding(top = 18.dp, end = 24.dp).clip(Rnd(10.dp)).background(Color(0xE6091222)).border(1.dp, SN_LINE, Rnd(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (e.live) Box(Modifier.size(8.dp).clip(CircleShape).background(SN_LIVE))
            TeamBadge(e.home, 20.dp)
            T(e.home.abbr.ifBlank { e.home.name.take(3) } + "  " + scoreOrTime(e) + "  " + e.away.abbr.ifBlank { e.away.name.take(3) }, 15.sp, Color.White, FontWeight.Bold)  // i18n-ignore
            TeamBadge(e.away, 20.dp)
            (if (e.live) e.clock else if (e.over) tr("Kraj") else null)?.let { T(it, 13.sp, SN_SOFT) }
        }
    }
}

private const val PCT = " %"  // i18n-ignore


/* ============================================================== NEW DAWN Sport (approved picture ND_Sport_01, 29.12.2026) */

object NdSportMem { var cat by mutableStateOf("live"); var sport by mutableStateOf("all"); var focus: String? = null }

private fun ndSportCats() = listOf("live" to "UŽIVO SADA", "today" to "DANAS", "tomorrow" to "SUTRA", "my" to "MOJI TIMOVI", "done" to "ZAVRŠENO")

private fun ndSportFilter(list: List<SportEvent>, cat: String, sport: String): List<SportEvent> {
    val d0 = Sports.dayStart(0); val d1 = Sports.dayStart(1); val d2 = Sports.dayStart(2)
    val l = if (sport == "all") list else list.filter { it.sport == sport }
    return when (cat) {
        "live" -> l.filter { it.live || it.onAir }.sortedBy { if (it.live) 0 else 1 }
        "today" -> l.filter { it.start in d0 until d1 }.sortedBy { it.start }
        "tomorrow" -> l.filter { it.start in d1 until d2 }.sortedBy { it.start }
        "my" -> l.filter { SportPrefs.tier(it) == 0 || MatchFollow.has(it.id) }.sortedBy { it.start }
        else -> l.filter { it.over }.sortedByDescending { it.start }
    }
}

/** the left list, sport chips on top, one match per row: league · home + crest · score / minute · crest + away · ★ 📺 */
@Composable
private fun NdSportMain(feed: SportFeed, nav: Nav) {
    val cats = ndSportCats()
    val sports = remember(SportPrefs.rev) { SportPrefs.sports() }
    val shown = remember(feed.list, NdSportMem.cat, NdSportMem.sport, MatchFollow.rev) { ndSportFilter(feed.list, NdSportMem.cat, NdSportMem.sport) }
    val catFr = remember { cats.associate { it.first to FocusRequester() } }
    val firstMatch = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); (catFr[NdSportMem.cat] ?: catFr.values.first()).tryFocus() }
    // owner 30.12.: the list at the left edge, the matches to the right edge, one font size
    Row(Modifier.fillMaxSize().padding(start = 14.dp, end = 18.dp, top = 6.dp, bottom = 10.dp)) {
        Column(Modifier.width(260.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NdSportLeft(R.drawable.lc_search, tr("Traži"), null, false, null) { openSportSearch(nav) }
            cats.forEach { (k, l) ->
                val n = ndSportFilter(feed.list, k, NdSportMem.sport).size
                NdSportLeft(when (k) { "live" -> null; "my" -> R.drawable.lc_star; "done" -> R.drawable.lc_circle_check; else -> R.drawable.lc_calendar },
                    tr(l), if (n > 0) n.toString() else null, NdSportMem.cat == k, catFr[k], liveDot = k == "live",
                    onRight = { firstMatch.tryFocusNow() }) { NdSportMem.cat = k }
            }
        }
        Spacer(Modifier.width(28.dp))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                (listOf("all") + sports).forEach { s ->
                    var f by remember { mutableStateOf(false) }
                    val on = NdSportMem.sport == s
                    Row(Modifier.height(40.dp).onFocusChanged { f = it.isFocused }.clickable { NdSportMem.sport = s }
                        .clip(Rnd(10.dp)).background(if (on) Color.White else Color(0x26FFFFFF))
                        .border(if (f) 2.dp else 1.dp, if (f) Color.White else Color.White.copy(alpha = .25f), Rnd(10.dp)).padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (s != "all") { Box(Modifier.size(24.dp).clip(Rnd(6.dp)).background(sportColor(s)), contentAlignment = Alignment.Center) { Ico(sportIcon(s), 15.dp, Color.White) }; Spacer(Modifier.width(8.dp)) }
                        T(if (s == "all") tr("Sve") else tr(SportPrefs.SUPPORTED.firstOrNull { it.first == s }?.second ?: s), 17.sp, if (on) Color(0xFF111111) else Color.White, if (on) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            when {
                feed.noSports -> NdSportNote(tr("Nijedan sport nije izabran"), tr("Postavke › Sport › Sportovi"))
                feed.loading && shown.isEmpty() -> NdSportNote(tr("Učitavam utakmice…"), null)
                shown.isEmpty() -> NdSportNote(tr(if (NdSportMem.cat == "live") "Trenutno se ništa ne igra uživo" else "Nema utakmica"), tr("Izaberi drugu listu lijevo ili drugi sport gore."))
                else -> androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(shown.size, key = { shown[it].id }) { i -> val e = shown[i]
                        NdMatchRow(e, if (i == 0) firstMatch else null,
                            onLeft = { (catFr[NdSportMem.cat])?.tryFocusNow() },
                            onLong = { MatchFollow.toggle(e.id) }) { SportNav.matchId = e.id; SportNav.from = 1; SportNav.last = e; SportNav.level = 2 }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                T("OK", 15.sp, Color.White, FontWeight.Bold); T(" · " + tr("Utakmica") + "    ", 15.sp, Nd.Soft)  // i18n-ignore
                T(tr("Drži OK"), 15.sp, Color.White, FontWeight.Bold); T(" · " + tr("Prati utakmicu") + "    ", 15.sp, Nd.Soft)  // i18n-ignore
                Spacer(Modifier.weight(1f)); Ico(R.drawable.lc_tv, 16.dp, Nd.Soft); T(" = " + tr("ima u tvojoj listi"), 15.sp, Nd.Soft, maxLines = 1)  // i18n-ignore
            }
        }
    }
}

private fun FocusRequester.tryFocusNow(): Boolean = try { requestFocus(); true } catch (_: Exception) { false }

@Composable
private fun NdSportNote(title: String, sub: String?) {
    Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Ico(R.drawable.lc_trophy, 48.dp, Color.White); Spacer(Modifier.height(12.dp))
        T(title, 24.sp, Color.White, FontWeight.Bold); sub?.let { Spacer(Modifier.height(6.dp)); T(it, 16.sp, Nd.Soft) }
    }
}

@Composable
private fun NdSportLeft(icon: Int?, label: String, count: String?, on: Boolean, fr: FocusRequester?, liveDot: Boolean = false, onRight: (() -> Boolean)? = null, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(52.dp).then(if (fr != null) Modifier.focusRequester(fr) else Modifier)
        .onFocusChanged { f = it.isFocused; if (it.isFocused && fr != null) onClick() }
        .onPreviewKeyEvent { e -> if (onRight != null && e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) onRight() else false }
        .clickable { onClick() }.clip(Rnd(10.dp)).background(if (f) Nd.GlassFill else Color.Transparent)
        .border(if (f || on) 1.5.dp else 0.dp, if (f) Color.White.copy(alpha = .8f) else if (on) Color.White.copy(alpha = .3f) else Color.Transparent, Rnd(10.dp))
        .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (liveDot) Box(Modifier.size(14.dp).background(SN_LIVE, CircleShape)) else if (icon != null) Ico(icon, 22.dp, Color.White) else Spacer(Modifier.width(22.dp))
        Spacer(Modifier.width(14.dp))
        NdCutText(label, 18f, Color.White, if (on) FontWeight.Bold else FontWeight.Normal, Modifier.weight(1f))
        count?.let { T(it, 17.sp, Nd.Soft) }
    }
}

@Composable
private fun NdMatchRow(e: SportEvent, fr: FocusRequester?, onLeft: () -> Unit, onLong: () -> Unit, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    var longDone by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(72.dp).then(if (fr != null) Modifier.focusRequester(fr) else Modifier)
        .onFocusChanged { f = it.isFocused }
        .onPreviewKeyEvent { k ->
            val ok = k.key == Key.DirectionCenter || k.key == Key.Enter || k.key == Key.NumPadEnter
            when {
                k.type == KeyEventType.KeyDown && k.key == Key.DirectionLeft -> { onLeft(); true }
                ok && k.type == KeyEventType.KeyDown && k.nativeKeyEvent.repeatCount == 0 -> { longDone = false; true }
                ok && k.type == KeyEventType.KeyDown && !longDone && k.nativeKeyEvent.repeatCount >= 4 -> { longDone = true; onLong(); true }
                ok && k.type == KeyEventType.KeyUp -> { if (!longDone) onClick(); longDone = false; true }
                else -> false
            }
        }.focusable().clip(Rnd(12.dp)).background(if (f) Nd.GlassFill else Color.Transparent)
        .border(if (f) 1.5.dp else 0.dp, if (f) Color.White.copy(alpha = .8f) else Color.Transparent, Rnd(12.dp)).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(e.league, maxLines = 2, fontSize = 14.sp, color = Nd.Soft, modifier = Modifier.width(140.dp))
        val h = e.home; val a = e.away
        if (h != null && a != null) {
            // owner 30.12.: the team names always show, in one line, the same size as the list on the left
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { NdCutText(h.name.ifBlank { h.abbr }, 18f, Color.White) }
            Spacer(Modifier.width(12.dp)); TeamBadge(h, 40.dp)
            Column(Modifier.width(130.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (e.live || e.over) T(scoreOrTime(e), 26.sp, Color.White, FontWeight.Bold) else T("–", 20.sp, Color.White)  // i18n-ignore
                if (e.live) Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(9.dp).background(SN_LIVE, CircleShape)); Spacer(Modifier.width(5.dp)); T(e.clock ?: tr("uživo"), 15.sp, SN_LIVE, FontWeight.SemiBold) }
                else if (!e.over) T(shortWhen(e.start), 15.sp, Nd.Soft) else T(tr("kraj"), 14.sp, Nd.Soft)
            }
            TeamBadge(a, 40.dp); Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { NdCutText(a.name.ifBlank { a.abbr }, 18f, Color.White) }
        } else {
            NdCutText(e.title, 18f, Color.White, modifier = Modifier.weight(1f))
            T(if (e.live) (e.clock ?: tr("uživo")) else shortWhen(e.start), 16.sp, if (e.live) SN_LIVE else Nd.Soft)
        }
        Spacer(Modifier.width(10.dp))
        if (MatchFollow.has(e.id)) Ico(R.drawable.lc_star, 20.dp, Color(0xFFFFD166))
        if (e.channels.isNotEmpty()) { Spacer(Modifier.width(6.dp)); Ico(R.drawable.lc_tv, 20.dp, Color.White) }
    }
}
