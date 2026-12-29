package com.pretorian.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Stream log (owner 30.12., approved pictures 1–4): on the right of Diagnostics — period chips, four numbers, a bar per day,
 * the channels that froze with their logos. RIGHT goes into the list, OK on a channel shows what happened there, Back returns.
 * Built only from the app's own freeze events (time, kind, channel name); nothing is sent anywhere.
 */
object StreamStats {
    /** one picture freeze: when, on which channel, whether it came back by itself, after how many seconds and tries */
    data class Inc(val ch: String, val t: Long, val ok: Boolean, val secs: Int?, val tries: Int)
    val PERIODS = listOf(1, 2, 3, 7, 30)
    var period by mutableIntStateOf(3)   // index in PERIODS, 7 days at first

    fun incidents(ev: List<StreamLog.Ev>): List<Inc> {
        val out = ArrayList<Inc>()
        ev.groupBy { it.ch }.forEach { (ch, l) ->
            var start: Long? = null; var tries = 0
            fun close(ok: Boolean, at: Long?) {
                val s = start ?: return
                out += Inc(ch, s, ok, if (ok && at != null) ((at - s) / 1000).toInt().coerceAtLeast(1) else null, tries.coerceAtLeast(1))
                start = null; tries = 0
            }
            l.sortedBy { it.t }.forEach { e ->
                when (e.kind) {
                    "freeze" -> { close(false, null); start = e.t }
                    "try" -> if (start != null) tries++
                    "ok" -> close(true, e.t)
                }
            }
            close(false, null)
        }
        return out.sortedByDescending { it.t }
    }

    fun since(days: Int): Long {
        val c = Calendar.getInstance(); c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        c.add(Calendar.DAY_OF_YEAR, -(days - 1)); return c.timeInMillis
    }
}

private fun periodLabel(d: Int) = if (d == 1) tr("Danas") else trf("%s dana", d)
private fun clock(t: Long) = SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY).format(Date(t))  // i18n-ignore

@Composable
private fun StatBox(value: String, label: String, color: Color, modifier: Modifier) {
    Column(modifier.clip(Rnd(14.dp)).background(Color(0x47000000)).border(1.dp, Color.White.copy(alpha = .12f), Rnd(14.dp)).padding(horizontal = 16.dp, vertical = 10.dp)) {
        T(value, 30.sp, color, FontWeight.Bold, maxLines = 1)
        T(label, 14.sp, Color(0xFFCFD5DE), maxLines = 1)
    }
}

@Composable
private fun Chip(label: String, on: Boolean, fr: FocusRequester?, onFocus: () -> Unit, onLeft: (() -> Unit)?) {
    var f by remember { mutableStateOf(false) }
    Box(Modifier.then(if (fr != null) Modifier.focusRequester(fr) else Modifier)
        .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
        .onPreviewKeyEvent { e -> if (onLeft != null && e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) { onLeft(); true } else false }
        .focusable()
        .clip(Rnd(10.dp)).background(if (on) Color.White else Color.White.copy(alpha = .08f))
        .border(if (f) 2.dp else 1.dp, if (f) Color.White else Color.White.copy(alpha = .2f), Rnd(10.dp))
        .padding(horizontal = 16.dp, vertical = 6.dp)) {
        T(label, 16.sp, if (on) Color(0xFF111111) else Color.White, if (on) FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable
private fun Bars(incs: List<StreamStats.Inc>, days: Int) {
    // one bar per day (per 4 hours when only today is chosen); a red bar when something did not come back by itself
    val now = System.currentTimeMillis()
    val buckets: List<Triple<String, Long, Long>> = if (days == 1) {
        val s = StreamStats.since(1); (0 until 6).map { i -> Triple(String.format(Locale.US, "%02d", i * 4), s + i * 4 * 3_600_000L, s + (i + 1) * 4 * 3_600_000L) }  // i18n-ignore
    } else {
        val s = StreamStats.since(days); val fmt = SimpleDateFormat("EEE", Locale(Look.lang))  // i18n-ignore
        (0 until days).map { i -> val a = s + i * 86_400_000L
            Triple(if (i == days - 1) tr("Danas") else if (days > 7) (if (i % 5 == 0) SimpleDateFormat("dd.MM.", Locale.GERMANY).format(Date(a)) else "") else fmt.format(Date(a)), a, a + 86_400_000L) }  // i18n-ignore
    }
    val counts = buckets.map { (_, a, b) -> incs.filter { it.t in a until b } }
    val mx = (counts.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(96.dp), horizontalArrangement = Arrangement.spacedBy(if (days > 7) 3.dp else 10.dp), verticalAlignment = Alignment.Bottom) {
            counts.forEachIndexed { i, l ->
                val bad = l.any { !it.ok }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                    if (l.isNotEmpty()) T(l.size.toString(), 12.sp, Color(0xFFCFD5DE), modifier = Modifier.align(Alignment.TopCenter).padding(top = ((1f - l.size.toFloat() / mx) * 70).dp))  // i18n-ignore
                    Box(Modifier.fillMaxWidth().fillMaxHeight((l.size.toFloat() / mx * .78f).coerceAtLeast(if (l.isEmpty()) .02f else .06f))
                        .clip(Rnd(5.dp)).background(if (l.isEmpty()) Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x33FFFFFF)))
                            else if (bad) Brush.verticalGradient(listOf(Color(0xFFFF8A80), Color(0xFFE5534B))) else Brush.verticalGradient(listOf(Color.White, Color(0xFF9FB3D6)))))
                }
                @Suppress("UNUSED_VARIABLE") val u = i
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = .25f)))
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(if (days > 7) 3.dp else 10.dp)) {
            buckets.forEach { (l, _, _) -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { T(l, 12.sp, Color(0xFFAEB6C2), maxLines = 1) } }
        }
    }
}

@Composable
private fun Logo(logos: Map<String, String?>, ch: String, w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp) {
    Box(Modifier.size(w, h)) { ChannelLogo(logos[ch], ch, fill = true) }
}

/** the right side of the "stream" row; [enter] grows when RIGHT was pressed on the row, [back] gives the focus to the list */
@Composable
fun NdStreamSide(enter: Int, back: () -> Unit) {
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val r = StreamLog.rev
    val all = remember(StreamLog.rev) { StreamStats.incidents(StreamLog.events()) }
    val days = StreamStats.PERIODS[StreamStats.period.coerceIn(0, StreamStats.PERIODS.lastIndex)]
    val incs = all.filter { it.t >= StreamStats.since(days) }
    val logos by produceState(emptyMap<String, String?>(), all.map { it.ch }.distinct().size) {
        value = withContext(Dispatchers.IO) {
            val names = all.map { it.ch }.toSet()
            try { Store.actives(ctx).flatMap { p -> try { Repo.allChannels(p) } catch (_: Exception) { emptyList() } }
                .filter { it.name in names }.associate { it.name to it.logo } } catch (_: Exception) { emptyMap() }
        }
    }
    var detail by remember { mutableStateOf<String?>(null) }
    val chipFr = remember { FocusRequester() }
    val rowFrs = remember { HashMap<String, FocusRequester>() }
    var lastRow by remember { mutableStateOf<String?>(null) }
    val byCh = incs.groupBy { it.ch }.entries.sortedByDescending { it.value.size }
    LaunchedEffect(enter) { if (enter > 0) { delay(30); (byCh.firstOrNull()?.key?.let { rowFrs.getOrPut(it) { FocusRequester() } } ?: chipFr).tryFocus() } }

    val d = detail
    if (d != null) {
        BackHandler { detail = null }
        val mine = all.filter { it.ch == d }
        val first = remember(d) { FocusRequester() }
        LaunchedEffect(d) { delay(40); first.tryFocus() }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Logo(logos, d, 120.dp, 70.dp)
                Column(Modifier.weight(1f)) {
                    T(d, 28.sp, Color.White, FontWeight.Bold, maxLines = 1)
                    val bad = mine.count { !it.ok }; val avg = mine.mapNotNull { it.secs }.takeIf { it.isNotEmpty() }?.average()?.toInt()
                    T(if (bad == 0) trf("Svaki put se sam vratio, prosječno za %s s.", avg ?: 0) else trf("%s od %s puta se nije vratio sam.", bad, mine.size), 16.sp, Color(0xFFD6DBE3), maxLines = 2)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StreamStats.PERIODS.forEach { p -> StatBox(mine.count { it.t >= StreamStats.since(p) }.toString(), periodLabel(p).lowercase(), Color.White, Modifier.weight(1f)) }
            }
            T(tr("Šta se desilo"), 18.sp, Color.White, FontWeight.Bold)
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(mine.size) { i -> val x = mine[i]
                    var f by remember { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth().height(50.dp).then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                        .onFocusChanged { f = it.isFocused }
                        .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) { detail = null; true } else false }
                        .focusable().clip(Rnd(10.dp)).background(if (f) Nd.GlassFill else Color.Transparent)
                        .border(if (f) 1.5.dp else 0.dp, if (f) Color.White.copy(alpha = .8f) else Color.Transparent, Rnd(10.dp)).padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.size(10.dp).background(if (x.ok) Color(0xFF7EE2A8) else Color(0xFFFF8A80), CircleShape))
                        T(clock(x.t), 18.sp, Color.White, FontWeight.Bold, modifier = Modifier.width(150.dp))
                        T(if (x.ok) trf("Slika je stala · vratila se sama za %s s", x.secs ?: 1) + (if (x.tries > 1) " · " + trf("%s. pokušaj", x.tries) else "")
                            else trf("Slika je stala · nije se vratila sama (%s pokušaja)", x.tries), 16.sp, Color(0xFFCFD5DE), maxLines = 1)
                    }
                }
            }
            T(tr("▲▼ listaj · Nazad: lista kanala"), 14.sp, Nd.Dim)
        }
        return
    }

    val bad = incs.count { !it.ok }
    val avg = incs.mapNotNull { it.secs }.takeIf { it.isNotEmpty() }?.average()?.toInt()
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        T(tr("Zapis streama"), 28.sp, Color.White, FontWeight.Bold)
        T(tr("Kad slika zastane, aplikacija sama pokušava ponovo. Ovdje vidiš koliko često i na kojim kanalima."), 16.sp, Color(0xFFD6DBE3), maxLines = 2)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StreamStats.PERIODS.forEachIndexed { i, p ->
                Chip(periodLabel(p), i == StreamStats.period, if (i == StreamStats.period) chipFr else null, onFocus = { StreamStats.period = i }, onLeft = if (i == 0) back else null)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatBox(incs.size.toString(), trf("zastoja · %s", periodLabel(days).lowercase()), Color.White, Modifier.weight(1f))
            StatBox((incs.size - bad).toString(), tr("vratilo se samo"), Color(0xFF7EE2A8), Modifier.weight(1f))
            StatBox(bad.toString(), tr("nije se vratilo"), if (bad > 0) Color(0xFFFF8A80) else Color.White, Modifier.weight(1f))
            StatBox(avg?.let { "$it s" } ?: "—", tr("prosječno do slike"), Color.White, Modifier.weight(1f))  // i18n-ignore
        }
        Bars(incs, days)
        if (byCh.isEmpty()) T(tr("U ovom periodu slika nije zastajala."), 17.sp, Color.White)
        else T(tr("Kanali koji su zastajali"), 18.sp, Color.White, FontWeight.Bold)
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(byCh.size, key = { byCh[it].key }) { i -> val (ch, l) = byCh[i]
                val fr = rowFrs.getOrPut(ch) { FocusRequester() }
                var f by remember { mutableStateOf(false) }
                val nb = l.count { !it.ok }; val av = l.mapNotNull { it.secs }.takeIf { it.isNotEmpty() }?.average()?.toInt()
                Row(Modifier.fillMaxWidth().height(56.dp).focusRequester(fr)
                    .onFocusChanged { f = it.isFocused; if (it.isFocused) lastRow = ch }
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.DirectionLeft -> { back(); true }
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { detail = ch; true }
                            else -> false
                        }
                    }
                    .focusable().clip(Rnd(10.dp)).background(if (f) Nd.GlassFill else Color.Transparent)
                    .border(if (f) 1.5.dp else 0.dp, if (f) Color.White.copy(alpha = .8f) else Color.Transparent, Rnd(10.dp)).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Logo(logos, ch, 76.dp, 44.dp)
                    NdCutText(ch, 20f, Color.White, FontWeight.SemiBold, Modifier.width(260.dp))
                    Box(Modifier.size(10.dp).background(if (nb > 0) Color(0xFFFF8A80) else if (l.size > 2) Color(0xFFFFD166) else Color(0xFF7EE2A8), CircleShape))
                    T(listOfNotNull(trf("%s zastoja", l.size), if (nb == 0) tr("svi se vratili") else trf("%s se nije vratilo", nb),
                        av?.let { trf("prosjek %s s", it) }, trf("zadnji %s", clock(l.first().t))).joinToString(" · "), 15.sp, Color(0xFFCFD5DE), maxLines = 1)  // i18n-ignore
                }
            }
        }
        if (byCh.isNotEmpty()) T(tr("▶ Desno: uđi u listu kanala · OK na kanal: detalji"), 14.sp, Nd.Dim)
    }
    @Suppress("UNUSED_VARIABLE") val u = lastRow
}
