package com.pretorian.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 3.0.2.3 (owner): Sport › Tables — the league table of the competitions you follow (ESPN, the same free source as the
 * matches; kept on the box for an hour). Your teams are highlighted. When ESPN gives no table (cups, knock-out stages),
 * the screen says so instead of showing anything made up.
 */
object Standings {
    data class Row(val pos: Int, val team: String, val logo: String?, val gp: String, val w: String, val d: String, val l: String, val gd: String, val pts: String)
    data class Table(val name: String, val rows: List<Row>)

    suspend fun load(lg: League): List<Table> = withContext(Dispatchers.IO) {
        val f = DiskKv.file("st_" + lg.path)  // i18n-ignore
        val cached = try { val o = JSONObject(DiskKv.read(f) ?: "{}"); if (System.currentTimeMillis() - o.optLong("at") < 3600_000L) o.optString("raw") else null } catch (_: Exception) { null }
        val raw = cached ?: try {
            val c = java.net.URL("https://site.api.espn.com/apis/v2/sports/${lg.path}/standings").openConnection() as java.net.HttpURLConnection  // i18n-ignore
            c.connectTimeout = 8000; c.readTimeout = 8000; c.setRequestProperty("User-Agent", Net.UA)
            val t = try { if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}"); c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }  // i18n-ignore
            DiskKv.write(f, JSONObject().put("at", System.currentTimeMillis()).put("raw", t).toString()); t
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { return@withContext emptyList() }
        parse(raw)
    }

    private fun parse(raw: String): List<Table> = try {
        val o = JSONObject(raw)
        val groups = o.optJSONArray("children")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: listOf(o)
        groups.mapNotNull { g ->
            val entries = g.optJSONObject("standings")?.optJSONArray("entries") ?: return@mapNotNull null
            val rows = (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }.mapNotNull { e ->
                val t = e.optJSONObject("team") ?: return@mapNotNull null
                val st = HashMap<String, String>()
                e.optJSONArray("stats")?.let { s -> for (i in 0 until s.length()) s.optJSONObject(i)?.let { x -> st[x.str("name")] = x.str("displayValue").ifBlank { x.str("value") } } }
                Row(st["rank"]?.toDoubleOrNull()?.toInt() ?: 0, t.str("displayName"), t.optJSONArray("logos")?.optJSONObject(0)?.str("href")?.ifBlank { null },
                    st["gamesPlayed"] ?: "", st["wins"] ?: "", st["ties"] ?: "", st["losses"] ?: "", st["pointDifferential"] ?: "", st["points"] ?: "")  // i18n-ignore
            }.sortedBy { if (it.pos > 0) it.pos else 999 }
            if (rows.isEmpty()) null else Table(g.str("name"), rows)
        }
    } catch (_: Exception) { emptyList() }
}

@Composable
fun StandingsScreen(nav: Nav) {
    // football leagues you follow (a table exists for leagues, not for friendlies)
    val leagues = remember { Sports.activeLeagues().filter { it.path.startsWith("soccer/") && it.abbr != "FRI" } }
    var sel by remember { mutableStateOf(StandMem.sel ?: leagues.firstOrNull()?.abbr) }
    if (leagues.isEmpty()) { Message("Nijedna liga nije izabrana", "Izaberi takmičenja u Postavke › Sport"); return }
    // 3.0.2.5 (owner): RIGHT enters the table and ▲ ▼ scroll it, LEFT / BACK return to the competitions;
    // the table starts further right so the competition names on the left are whole
    val scope = rememberCoroutineScope()
    val rotorFr = remember { FocusRequester() }
    val tableFr = remember { FocusRequester() }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var inTable by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = inTable) { inTable = false; scope.launch { delay(30); rotorFr.tryFocus() } }
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth(.40f).fillMaxHeight()) { androidx.compose.runtime.CompositionLocalProvider(LocalWindowArc provides true) {
            Rotor(leagues.map { RotorItem(it.abbr, tr(it.name), R.drawable.lc_trophy, check = if (it.abbr == sel) true else null) }, sel,
                onSelect = {}, onActivate = { sel = it.id; StandMem.sel = it.id; scope.launch { listState.scrollToItem(0) } },
                onLeft = { nav.back(); true }, rowsWidth = .94f, focusRequester = rotorFr,
                onRight = { inTable = true; scope.launch { delay(30); tableFr.tryFocus() }; true })
        } }
        val lg = leagues.firstOrNull { it.abbr == sel }
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 56.dp, end = 48.dp, top = 6.dp)) {
            if (lg == null) { T(tr("Izaberi i pritisni OK"), 18.sp, Rot.Soft); return@Column }
            T(tr(lg.name), 28.sp, Rot.Text, FontWeight.SemiBold, maxLines = 1)
            Spacer(Modifier.height(10.dp))
            val tables by load(lg.path) { Standings.load(lg) }
            when (val st = tables) {
                is Load.Loading -> T(tr("Učitavam…"), 15.sp, Rot.Soft)
                is Load.Err -> T(tr("Nije se učitalo"), 15.sp, Rot.Soft)
                is Load.Ok -> if (st.value.isEmpty()) T(tr("Za ovo takmičenje tabela trenutno nije dostupna."), 16.sp, Rot.Soft)
                    else {
                        val mine = remember { Sports.teams() }
                        var fo by remember { mutableStateOf(false) }
                        LazyColumn(Modifier.fillMaxSize().clip(Rnd(10.dp)).border(if (fo) 2.dp else 0.dp, if (fo) Color.White else Color.Transparent, Rnd(10.dp))
                            .onFocusChanged { fo = it.isFocused; if (!it.isFocused) inTable = false }
                            .onPreviewKeyEvent { k ->
                                if (k.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when (k.key) {
                                    Key.DirectionDown -> { scope.launch { listState.animateScrollBy(160f) }; true }
                                    Key.DirectionUp -> { scope.launch { listState.animateScrollBy(-160f) }; true }
                                    Key.DirectionLeft -> { inTable = false; scope.launch { delay(30); rotorFr.tryFocus() }; true }
                                    Key.DirectionRight -> true
                                    else -> false
                                }
                            }.focusRequester(tableFr).focusable(), state = listState, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            st.value.forEach { t ->
                                if (st.value.size > 1 && t.name.isNotBlank()) item { T(t.name, 15.sp, Rot.Soft, FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)) }
                                item { TableRow(null, tr("Klub"), tr("Ut."), tr("Pob."), tr("Ner."), tr("Izg."), tr("Gol r."), tr("Bod."), head = true) }
                                items(t.rows) { r ->
                                    val my = mine.any { w -> Sports.norm(r.team).contains(w) }
                                    TableRow(r.logo, (if (r.pos > 0) "${r.pos}.  " else "") + r.team, r.gp, r.w, r.d, r.l, r.gd, r.pts, my = my)
                                }
                            }
                        }
                    }
            }
        }
    }
}

@Composable
private fun TableRow(logo: String?, team: String, gp: String, w: String, d: String, l: String, gd: String, pts: String, head: Boolean = false, my: Boolean = false) {
    val c = if (head) Rot.Soft else Rot.Text
    val fw = if (head || my) FontWeight.SemiBold else FontWeight.Normal
    Row(Modifier.fillMaxWidth().height(if (head) 30.dp else 38.dp).then(if (my) Modifier.background(Color(0x33FFFFFF)) else Modifier).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(26.dp)) { if (logo != null) coil.compose.AsyncImage(model = logo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
        Spacer(Modifier.width(10.dp))
        T(team, 17.sp, c, fw, maxLines = 1, modifier = Modifier.weight(1f))
        listOf(gp, w, d, l, gd).forEach { v -> T(v, 16.sp, c, fw, maxLines = 1, modifier = Modifier.width(52.dp), align = androidx.compose.ui.text.style.TextAlign.End) }
        T(pts, 17.sp, Color.White, FontWeight.Bold, maxLines = 1, modifier = Modifier.width(60.dp), align = androidx.compose.ui.text.style.TextAlign.End)
    }
}

object StandMem { var sel: String? = null }
