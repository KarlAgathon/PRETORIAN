package com.pretorian.tv

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale

/**
 * NEW DAWN Settings › Sistem i održavanje (approved set_root / set_update / set_stats / set_diag / set_backup):
 * PREGLED · AŽURIRANJE · STATISTIKA · DIJAGNOSTIKA · BACKUP. Every number comes from what the app really recorded
 * (Stats, Traffic, StreamLog, the diagnostic store, Updater, Backup); a value the app does not have is "—".
 */

/** what the stability card needs: crash-like incidents (crash, ANR, native crash, out of memory) by time */
private data class SysHealth(val incidents: List<Long>, val anr: List<Long>, val appBytes: Long, val free: Long, val total: Long)

private suspend fun loadHealth(ctx: android.content.Context): SysHealth = withContext(Dispatchers.IO) {
    val inc = try { DiagStore.incidents() } catch (_: Throwable) { emptyList() }
    val bad = inc.filter { it.kind in setOf("crash", "anr", "native", "oom") }
    val app = try { (ctx.filesDir.parentFile?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L) +
        (ctx.getExternalFilesDir(null)?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L) } catch (_: Throwable) { 0L }
    val st = try { android.os.StatFs(android.os.Environment.getDataDirectory().path) } catch (_: Throwable) { null }
    SysHealth(bad.map { it.time }, bad.filter { it.kind == "anr" }.map { it.time }, app, st?.availableBytes ?: 0L, st?.totalBytes ?: 0L)
}

/** days of a period: 7, 30 or every kept day (at most a year) */
private fun periodDays(period: Int) = when (period) { 1 -> 7; 2 -> 30; else -> Stats.keptDays().coerceAtLeast(7) }

/** stability in % over [n] days: the share of days without a crash-like incident */
private fun stability(h: SysHealth, n: Int): Int {
    val now = System.currentTimeMillis()
    val badDays = h.incidents.map { ndDaysBetween(it, now) }.filter { it in 0 until n }.toSet().size
    return ((n - badDays) * 100 / n).coerceIn(0, 100)
}

private fun gbStr(b: Long) = if (b <= 0) "—" else fmtGb(b)
private fun mbitStr(bps: Long) = if (bps <= 0) "—" else String.format(Locale.US, "%.0f Mbit/s", bps / 1_000_000.0)  // i18n-ignore

/** the six cards of the overview (root preview and the PREGLED tab) */
@Composable
fun NdSystemOverview(ctl: NdSetCtl?) {
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val r1 = Stats.rev
    @Suppress("UNUSED_VARIABLE") val r2 = StreamLog.rev
    LaunchedEffect(Unit) { Stats.saveIfDirty() }
    val health by load("syshealth") { loadHealth(ctx) }
    val h = (health as? Load.Ok)?.value
    val now = System.currentTimeMillis(); val week = 7 * 86_400_000L
    val ev = remember(StreamLog.rev) { StreamLog.events() }
    val fz = ev.count { it.kind == "freeze" && now - it.t < week }
    val fixed = ev.count { it.kind == "ok" && now - it.t < week }.coerceAtMost(fz)
    val tv = Stats.sum("tv", 1); val mov = Stats.sum("mov", 1); val ser = Stats.sum("ser", 1)
    val tr7 = remember { Traffic.sum(1) }
    val u = Updater.available
    NdCardRow {
        NdCard(tr("Verzija"), Modifier.weight(1f), focusable = ctl != null, onClick = ctl?.let { c -> { c.tab(1) } }) {
            NdBig(BuildInfo.VERSION)
            T(u?.let { trf("● %s je dostupna", it.name) } ?: tr("instalirana verzija"), 13.sp, if (u != null) Nd.Yellow else Nd.Dim)
        }
        NdCard(tr("Stabilnost · 7 dana"), Modifier.weight(1f), focusable = ctl != null, onClick = ctl?.let { c -> { c.tab(3) } }) {
            if (h == null) NdBig("—") else {
                val p = stability(h, 7)
                NdBig("$p %", if (p >= 95) Nd.Green else if (p >= 80) Nd.Yellow else Nd.Red)
            }
            val last = h?.incidents?.maxOrNull()
            T(if (h == null) " " else if (last == null) tr("bez rušenja") else trf("bez rušenja %s dana", ndDaysBetween(last, now)), 13.sp, Nd.Dim)
        }
        NdCard(tr("Zastoji · 7 dana"), Modifier.weight(1f), focusable = ctl != null, onClick = ctl?.let { c -> { c.tab(3) } }) {
            NdBig(fz.toString())
            T(if (fz == 0) tr("nije bilo zastoja") else trf("%s popravljeno samo", fixed), 13.sp, Nd.Dim)
        }
    }
    NdCardRow {
        NdCard(tr("Gledano · 7 dana"), Modifier.weight(1f), focusable = ctl != null, onClick = ctl?.let { c -> { c.tab(2) } }) {
            NdBig(if (tv + mov + ser == 0L) "—" else fmtDur(tv + mov + ser))
            T(trf("TV %s · Filmovi %s · Serije %s", fmtDur(tv), fmtDur(mov), fmtDur(ser)), 13.sp, Nd.Dim)
        }
        NdCard(tr("Promet · 7 dana"), Modifier.weight(1f), focusable = ctl != null, onClick = ctl?.let { c -> { c.tab(2) } }) {
            NdBig(gbStr(tr7.rx + tr7.tx))
            T(trf("najveća brzina %s", mbitStr(tr7.max)), 13.sp, Nd.Dim)
        }
        NdCard(tr("Pohrana"), Modifier.weight(1f), focusable = ctl != null, onClick = ctl?.let { c -> { c.push("storage") } }) {
            NdBig(if (h == null) "—" else gbStr(h.appBytes))
            if (h != null && h.total > 0) NdBar(1f - h.free.toFloat() / h.total, NdChart.Tv, Modifier.fillMaxWidth().padding(vertical = 2.dp))
            T(if (h == null || h.total <= 0) " " else trf("slobodno %s od %s", gbStr(h.free), gbStr(h.total)), 13.sp, Nd.Dim)
        }
    }
}

/** the page of one tab of Sistem */
@Composable
fun NdSystemTab(tab: Int, ctl: NdSetCtl) {
    when (tab) {
        0 -> {
            NdSystemOverview(ctl)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (Updater.available != null) NdBtn(tr("Ažuriraj sada"), R.drawable.lc_download, primary = true) { ctl.tab(1) }
                NdBtn(tr("Statistika"), R.drawable.lc_bar_chart) { ctl.tab(2) }
                NdBtn(tr("Dijagnostika"), R.drawable.lc_gauge2) { ctl.tab(3) }
                NdBtn(tr("Backup"), R.drawable.lc_archive) { ctl.tab(4) }
            }
            NdCard(null, pad = 8.dp) {
                NdLink(tr("Pohrana i resetovanje"), tr("Privremeni podaci i vraćanje na početno"), R.drawable.lc_trash_2) { ctl.push("storage") }
                NdLink(tr("O aplikaciji"), tr("Verzija, uređaj i licence"), R.drawable.lc_info) { ctl.push("about") }
            }
        }
        1 -> NdUpdateTab(ctl)
        2 -> NdStatsTab(ctl)
        3 -> NdDiagTab(ctl)
        else -> NdBackupTab(ctl)
    }
}

/* ------------------------------------------------------------------ AŽURIRANJE */

private object NdUpdMem { var checked = false }

@Composable
private fun NdUpdateTab(ctl: NdSetCtl) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var rev by remember { mutableIntStateOf(0) }
    var freq by remember { mutableStateOf(false) }
    var back by remember { mutableStateOf<Release?>(null) }
    var backDone by remember { mutableStateOf(false) }
    var backErr by remember { mutableStateOf<String?>(null) }
    // one check of GitHub per visit of Settings (never the provider)
    LaunchedEffect(Unit) {
        if (!NdUpdMem.checked) { NdUpdMem.checked = true; checking = true; try { Updater.check(ctx) } catch (_: Exception) {}; checking = false; rev++ }
    }
    val rels by load("ndrels") { Updater.releases() }
    val releases = (rels as? Load.Ok)?.value ?: emptyList()
    @Suppress("UNUSED_VARIABLE") val rr = rev
    val u = Updater.available
    val pr = Updater.progress
    val mine = releases.firstOrNull { it.name == BuildInfo.VERSION }
    fun older(a: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }; val y = BuildInfo.VERSION.split('.').map { it.toIntOrNull() ?: 0 }
        return (0 until 4).firstOrNull { x.getOrElse(it) { 0 } != y.getOrElse(it) { 0 } }?.let { x.getOrElse(it) { 0 } < y.getOrElse(it) { 0 } } ?: false
    }
    val prev = releases.filter { older(it.name) }
    NdCardRow {
        NdCard(if (u != null) tr("Nova verzija") else tr("Verzija"), Modifier.weight(1.15f)) {
            NdBig(u?.name ?: BuildInfo.VERSION, size = 36)
            val when0 = u?.let { nu -> releases.firstOrNull { it.name == nu.name }?.date }
            T(if (u != null) listOfNotNull(when0, trf("instalirana je %s", BuildInfo.VERSION)).joinToString(" · ")
                else if (checking) tr("Provjeravam…") else tr("✓ Imaš najnoviju verziju"), 13.sp, if (u == null && !checking) Nd.Green else Nd.Dim)
            if (pr in 0..100) {
                NdBar(pr / 100f, Nd.Text, Modifier.fillMaxWidth().padding(vertical = 4.dp))
                T(listOf(tr("Preuzimanje"), " · ", String.format(Locale.US, "%.1f", Updater.doneBytes / 1_048_576.0), " / ",  // i18n-ignore
                    String.format(Locale.US, "%.1f", Updater.totalBytes / 1_048_576.0), " MB · ", pr, " %").joinToString(""), 13.sp, Nd.Soft)  // i18n-ignore
            } else if (pr == 101) T(tr("Instaliram… Ne klikaj ponovo, Android sam završava i aplikacija se ponovo pokrene."), 13.sp, Nd.Soft, maxLines = 3)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    pr in 0..100 -> { NdBtn(tr("Pauza"), R.drawable.lc_pause) { Updater.pause() }; NdBtn(tr("Otkaži"), R.drawable.lc_x) { Updater.cancel = true } }
                    pr == 101 -> {}
                    u != null -> {
                        NdBtn(tr(if (Updater.paused) "Nastavi preuzimanje" else "Ažuriraj sada"), R.drawable.lc_download, primary = true) { scope.launch { Updater.install(ctx, u) } }
                        NdBtn(tr("Kasnije")) { Updater.snooze(24); Nd.say(tr("Podsjetit ću te sutra")) }
                    }
                    else -> NdBtn(tr(if (checking) "Provjeravam…" else "Provjeri novu verziju"), R.drawable.lc_refresh_cw) {
                        if (!checking) { checking = true; scope.launch { Prefs.put("upd_skip", ""); try { Updater.check(ctx) } catch (_: Exception) {}; checking = false; rev++ } }
                    }
                }
            }
            Updater.signature?.let { ok -> T(tr(if (ok) "Potpis provjeren" else "Potpis ne odgovara – instalacija zaustavljena"), 13.sp, if (ok) Nd.Green else Nd.Red, FontWeight.SemiBold) }
            Updater.status?.takeIf { u != null || pr >= 0 }?.let { T(it, 13.sp, Nd.Yellow, maxLines = 2) }
            T(tr("Tvoje playliste, lozinke i postavke ostaju — ažuriranje ništa ne briše."), 12.sp, Nd.Dim, maxLines = 2)
        }
        val notes = ((u?.let { nu -> releases.firstOrNull { it.name == nu.name }?.notes ?: nu.notes } ?: mine?.notes) ?: "").lines()
            .map { it.trim().removePrefix("-").removePrefix("•").removePrefix("*").trim() }.filter { it.isNotBlank() && !it.startsWith("#") }
        NdCard(tr("Šta je novo"), Modifier.weight(1f), focusable = true) {
            if (notes.isEmpty()) NdEmpty(if (rels is Load.Loading) tr("Učitavam verzije…") else "—")
            notes.take(10).forEach { l -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { T("•", 14.sp, Nd.Soft); T(l, 14.sp, Nd.Text, maxLines = 2) } }  // i18n-ignore
        }
    }
    NdCardRow {
        val freqs = listOf("1" to "Svaki sat", "2" to "Dnevno", "3d" to "Svaka 3 dana", "w" to "Sedmično", "3" to "Mjesečno")
        val curF = Prefs.str("upd_every", "1")
        NdCard(tr("Automatsko ažuriranje"), Modifier.weight(1f), pad = 10.dp) {
            key(rev) {
                NdSwitch(tr("Automatsko ažuriranje"), Prefs.str("upd_inst", "0") == "1", tr("instalira se pri sljedećem pokretanju, nikad za vrijeme gledanja")) {
                    Prefs.put("upd_inst", if (it) "1" else "0"); rev++ }
                NdPick(tr("Koliko često"), tr(freqs.firstOrNull { it.first == curF }?.second ?: "Dnevno")) { freq = true }
                NdKv(tr("Zadnja provjera"), Prefs.long("upd_checked_at").takeIf { it > 0 }?.let { ndAgo(it) })
            }
        }
        NdCard(tr("Vrati verziju"), Modifier.weight(1f), pad = 10.dp) {
            when {
                rels is Load.Loading -> NdEmpty(tr("Učitavam verzije…"))
                prev.isEmpty() -> NdEmpty(tr("Nema starijih verzija za vraćanje."))
                else -> prev.take(4).forEach { r -> NdPick(r.name, r.date) { back = r } }
            }
        }
    }
    if (freq) {
        val freqs = listOf("1" to "Svaki sat", "2" to "Dnevno", "3d" to "Svaka 3 dana", "w" to "Sedmično", "3" to "Mjesečno")
        NdChoice(tr("Koliko često"), freqs.map { it.second }, freqs.indexOfFirst { it.first == Prefs.str("upd_every", "1") }, { freq = false }) {
            Prefs.put("upd_every", freqs[it].first); freq = false; rev++ }
    }
    back?.let { r ->
        Popup(trf("Vrati na %s", r.name), { back = null; backDone = false; backErr = null }) {
            if (!backDone) {
                T("Android ne dozvoljava da se aplikacija sama vrati na stariju verziju. Zato aplikacija radi ovo:", 14.sp, C.Text, maxLines = 3)
                listOf("Sprema tvoje postavke u Download/MediaCenter", "Skida stariju verziju (APK) u isti folder", "Deinstalira se",
                    "Instaliraš stari APK (LEAD Launcher ili adb)", "Pri pokretanju vratiš postavke iz backupa").forEachIndexed { k, l -> T("${k + 1}. " + tr(l), 13.sp, C.Soft, maxLines = 2) }
                backErr?.let { T(trf("Nije uspjelo: %s", it), 12.sp, C.Danger, maxLines = 2) }
                OptionRow(if (Rollback.busy) "Pripremam…" else "OK, pripremi i deinstaliraj", R.drawable.lc_download, color = C.Amber) {
                    if (!Rollback.busy) scope.launch { val err = Rollback.prepare(ctx, r); if (err == null) backDone = true else backErr = err }
                }
                OptionRow("Odustani", R.drawable.lc_x) { back = null }
            } else {
                T(trf("Spremljeno u Download/MediaCenter: MediaCenter-%s.apk i backup.", r.name), 14.sp, C.Green, maxLines = 3)
                OptionRow("Deinstaliraj aplikaciju sada", R.drawable.lc_trash_2, color = C.Danger) { Rollback.uninstall(ctx) }
                OptionRow("Kasnije", R.drawable.lc_x) { back = null; backDone = false }
            }
        }
    }
}

/* ------------------------------------------------------------------ STATISTIKA */

private object NdStatMem { var period by mutableIntStateOf(1) }

/** groups of days for a chart: one bar per day up to 31 days, else one per month */
private class Bucket(val label: String, val days: List<Int>)

private fun buckets(dayStarts: List<Long>): List<Bucket> {
    val loc = appLocale()
    if (dayStarts.size <= 7) return dayStarts.mapIndexed { i, t -> Bucket(java.text.SimpleDateFormat("EEEEE", loc).format(java.util.Date(t)), listOf(i)) }  // i18n-ignore
    if (dayStarts.size <= 31) return dayStarts.mapIndexed { i, t ->
        val c = Calendar.getInstance().apply { timeInMillis = t }
        Bucket(if (i % 5 == 0 || i == dayStarts.lastIndex) c.get(Calendar.DAY_OF_MONTH).toString() else "", listOf(i)) }
    val out = LinkedHashMap<String, MutableList<Int>>()
    dayStarts.forEachIndexed { i, t -> out.getOrPut(java.text.SimpleDateFormat("MMM yy", loc).format(java.util.Date(t))) { ArrayList() }.add(i) }  // i18n-ignore
    return out.map { (k, v) -> Bucket(k, v) }
}

@Composable
private fun NdStatsTab(ctl: NdSetCtl) {
    val period = NdStatMem.period
    LaunchedEffect(Unit) { Stats.saveIfDirty() }
    @Suppress("UNUSED_VARIABLE") val sr = Stats.rev
    NdPeriodChips(period) { NdStatMem.period = it }
    val n = periodDays(period)
    val days = remember(period, Stats.rev) { Stats.days(n) }
    val bks = remember(days) { buckets(days.map { it.first }) }
    val kinds = listOf("tv" to NdChart.Tv, "mov" to NdChart.Mov, "ser" to NdChart.Ser)
    val vals = bks.map { b -> kinds.map { (k, _) -> b.days.sumOf { days[it].second?.optLong(k) ?: 0L } } }
    val tot = kinds.indices.map { k -> vals.sumOf { it[k] } }
    val traffic = remember(period) { Traffic.days(n) }
    val tSum = remember(period) { Traffic.sum(period) }
    val tv = bks.map { b -> b.days.sumOf { traffic.getOrElse(it) { 0L } } }
    NdCardRow {
        NdCard(tr("Vrijeme gledanja") + " · " + (if (tot.sum() == 0L) "—" else fmtDur(tot.sum())), Modifier.weight(1.1f), focusable = true) {
            if (tot.sum() == 0L) NdEmpty(tr("Još nema podataka o gledanju za ovo razdoblje."))
            else {
                NdStackBars(vals, kinds.map { it.second }, Modifier.fillMaxWidth().height(170.dp))
                NdAxis(bks.map { it.label })
            }
            NdLegend(listOf(NdChart.Tv to trf("TV %s", fmtDur(tot[0])), NdChart.Mov to trf("Filmovi %s", fmtDur(tot[1])), NdChart.Ser to trf("Serije %s", fmtDur(tot[2]))))
        }
        NdCard(tr("Promet") + " · " + gbStr(tSum.rx + tSum.tx) + " · " + trf("najveća brzina %s", mbitStr(tSum.max)), Modifier.weight(1f), focusable = true) {
            if (tv.sum() == 0L) NdEmpty(tr("Još nema podataka o prometu za ovo razdoblje."))
            else {
                NdLine(tv, Modifier.fillMaxWidth().height(170.dp))
                NdAxis(bks.map { it.label })
            }
            T(trf("S VPN-om %s · bez VPN-a %s", gbStr(tSum.rxV + tSum.txV), gbStr((tSum.rx + tSum.tx - tSum.rxV - tSum.txV).coerceAtLeast(0))), 13.sp, Nd.Dim)
        }
    }
    val top = remember(period, Stats.rev) { Stats.channels(period).take(5) }
    val ev = remember(StreamLog.rev) { StreamLog.events() }
    val since = System.currentTimeMillis() - n * 86_400_000L
    val fz = ev.count { it.kind == "freeze" && it.t >= since }
    val ok = ev.count { it.kind == "ok" && it.t >= since }.coerceAtMost(fz)
    NdCardRow {
        NdCard(tr("Najgledaniji kanali"), Modifier.weight(1.4f), focusable = true) {
            if (top.isEmpty()) NdEmpty(tr("Još nema gledanih kanala."))
            val mx = top.firstOrNull()?.second?.coerceAtLeast(1L) ?: 1L
            top.forEach { (ch, ms) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    T(ch, 14.sp, Nd.Text, maxLines = 1, modifier = Modifier.width(150.dp))
                    NdBar(ms.toFloat() / mx, NdChart.Mov, Modifier.weight(1f))
                    T(fmtDur(ms), 13.sp, Nd.Soft, maxLines = 1)
                }
            }
        }
        NdCard(tr("Sam popravio"), Modifier.weight(1f), focusable = true) {
            NdBig(if (fz == 0) "—" else "$ok / $fz", if (fz > 0 && ok * 10 >= fz * 8) Nd.Green else Nd.Text)
            T(if (fz == 0) tr("nije bilo zastoja") else tr("zastoja riješeno bez tebe"), 13.sp, Nd.Dim)
            if (fz > 0) NdBar(ok.toFloat() / fz, Nd.Green, Modifier.fillMaxWidth())
        }
    }
    NdCard(null, pad = 8.dp) {
        NdLink(tr("Više detalja o prometu i VPN-u"), null, R.drawable.lc_bar_chart) { ctl.push("usage") }
    }
}

/** stacked bars: one bar per bucket, the parts in [colors] order */
@Composable
private fun NdStackBars(vals: List<List<Long>>, colors: List<Color>, modifier: Modifier) {
    val mx = vals.maxOfOrNull { it.sum() }?.coerceAtLeast(1L) ?: 1L
    Canvas(modifier) {
        val n = vals.size.coerceAtLeast(1)
        val slot = size.width / n
        val w = (slot * .55f).coerceAtMost(36.dp.toPx())
        vals.forEachIndexed { i, parts ->
            var y = size.height
            val x = i * slot + (slot - w) / 2
            parts.forEachIndexed { k, v ->
                val h = size.height * v / mx
                if (h > 0f) { drawRoundRect(colors[k], Offset(x, y - h), Size(w, h), CornerRadius(2.dp.toPx())); y -= h }
            }
        }
    }
}

/** a line with a soft fill under it */
@Composable
private fun NdLine(vals: List<Long>, modifier: Modifier) {
    val mx = vals.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val c = NdChart.Tv
    Canvas(modifier) {
        if (vals.isEmpty()) return@Canvas
        val step = if (vals.size > 1) size.width / (vals.size - 1) else size.width
        fun pt(i: Int) = Offset(if (vals.size > 1) i * step else size.width / 2, size.height - size.height * .92f * vals[i] / mx)
        val line = Path().apply { moveTo(pt(0).x, pt(0).y); for (i in 1 until vals.size) lineTo(pt(i).x, pt(i).y) }
        val fill = Path().apply { addPath(line); lineTo(pt(vals.lastIndex).x, size.height); lineTo(pt(0).x, size.height); close() }
        drawPath(fill, c.copy(alpha = .18f))
        drawPath(line, c, style = Stroke(2.dp.toPx()))
    }
}

/** the labels under a chart (empty labels keep their place) */
@Composable
private fun NdAxis(labels: List<String>) {
    Row(Modifier.fillMaxWidth()) {
        labels.forEach { l -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { T(l, 11.sp, Nd.Dim, maxLines = 1) } }  // i18n-ignore
    }
}

/* ------------------------------------------------------------------ DIJAGNOSTIKA */

/** one film or channel that did not start: how often and the last reason, from the player's own error events */
private data class Fail(val title: String, val n: Int, val why: String)

private fun failReason(msg: String): String {
    val code = msg.substringBefore(':').trim()
    val http = Regex("\\b([45]\\d\\d)\\b").find(msg)?.value
    return when {
        code.contains("BAD_HTTP_STATUS") -> if (http != null) trf("provajder odbio (%s)", http) else tr("provajder odbio")  // i18n-ignore
        code.contains("NETWORK") || code.contains("TIMEOUT") -> tr("veza prekinuta")  // i18n-ignore
        code.contains("PARSING") || code.contains("DECOD") || code.contains("FORMAT") -> tr("format nije podržan")  // i18n-ignore
        code.contains("FILE_NOT_FOUND") -> tr("nije nađeno kod provajdera")  // i18n-ignore
        else -> code.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ').ifBlank { "—" }  // i18n-ignore
    }
}

private suspend fun loadFails(since: Long): List<Fail> = withContext(Dispatchers.IO) {
    val m = LinkedHashMap<String, Pair<Int, String>>()
    fun take(line: String) {
        val p = line.split('|', limit = 4)
        if (p.size < 4 || p[2] != "player") return
        if (DiagEvents.parseTime(line) < since) return
        val title = p[3].substringAfterLast(" · ", "").trim().ifBlank { return }
        val old = m[title]
        m[title] = (old?.first ?: 0) + 1 to failReason(p[3])
    }
    try { DiagStore.eachEvent { take(it) } } catch (_: Throwable) {}
    if (m.isEmpty()) DiagEvents.lines().forEach { take(it) }
    m.entries.sortedByDescending { it.value.first }.take(5).map { Fail(it.key, it.value.first, it.value.second) }
}

private object NdDiagMem { var period by mutableIntStateOf(1) }

@Composable
private fun NdDiagTab(ctl: NdSetCtl) {
    val ctx = LocalContext.current
    val period = NdDiagMem.period
    var full by remember { mutableStateOf(false) }
    NdPeriodChips(period) { NdDiagMem.period = it }
    val n = periodDays(period)
    val now = System.currentTimeMillis()
    val since = now - n * 86_400_000L
    val ev = remember(StreamLog.rev) { StreamLog.events() }
    val frz = ev.filter { it.kind == "freeze" && it.t >= since }
    // weekday (Monday first) × hour
    val grid = remember(frz) {
        val g = Array(7) { IntArray(24) }
        val c = Calendar.getInstance()
        frz.forEach { e -> c.timeInMillis = e.t; g[(c.get(Calendar.DAY_OF_WEEK) + 5) % 7][c.get(Calendar.HOUR_OF_DAY)]++ }
        g
    }
    val byHour = (0 until 24).map { h -> grid.sumOf { it[h] } }
    val peak = byHour.indices.maxByOrNull { byHour[it] }?.takeIf { byHour[it] > 0 }
    NdCardRow {
        NdCard(tr("Zastoji po danima i satima") + (peak?.let { " · " + trf("najviše oko %s h", it) } ?: ""), Modifier.weight(1.2f), focusable = true) {
            if (frz.isEmpty()) NdEmpty(tr("U ovom razdoblju nije bilo zastoja slike."))
            else NdHeat(grid)
        }
        NdCard(tr("Kanali koji najčešće stanu"), Modifier.weight(1f), focusable = true) {
            val top = frz.groupingBy { it.ch }.eachCount().entries.sortedByDescending { it.value }.take(5)
            if (top.isEmpty()) NdEmpty(tr("Nijedan kanal nije stao."))
            top.forEach { (ch, c) ->
                val pct = c * 100 / frz.size.coerceAtLeast(1)
                NdKv(ch.ifBlank { "—" }, "$c× · $pct %", tag = if (pct >= 30) Nd.Red else if (pct >= 15) Nd.Yellow else Nd.Green)  // i18n-ignore
            }
        }
    }
    val fails by load("ndfails", period) { loadFails(since) }
    val health by load("syshealth2") { loadHealth(ctx) }
    val h = (health as? Load.Ok)?.value
    NdCardRow {
        NdCard(tr("Nije se pokrenulo"), Modifier.weight(1.3f), focusable = true) {
            when (val f = fails) {
                is Load.Ok -> if (f.value.isEmpty()) NdEmpty(tr("Sve što si pokrenuo je radilo.")) else f.value.forEach { x ->
                    NdKv(x.title, x.why + if (x.n > 1) " · ${x.n}×" else "") }  // i18n-ignore
                else -> NdEmpty(tr("Učitavam…"))
            }
        }
        NdCard(tr("Stabilnost"), Modifier.weight(1f), focusable = true) {
            if (h == null) NdBig("—") else {
                val p = stability(h, n)
                NdBig("$p %", if (p >= 95) Nd.Green else if (p >= 80) Nd.Yellow else Nd.Red)
                val last = h.incidents.maxOrNull()
                val anr = h.anr.count { it >= since }
                T((if (last == null) tr("bez rušenja") else trf("bez rušenja %s dana", ndDaysBetween(last, now))) + " · " + trf("zamrzavanja aplikacije: %s", anr), 13.sp, Nd.Dim, maxLines = 2)
            }
        }
        NdCard(tr("Kompletan izvještaj"), Modifier.weight(1.1f)) {
            T(tr("Jedan fajl: dijagnostika, rušenja, zastoji, uređaj, mreža. Skeniraj QR telefonom i preuzmi. Bez lozinki."), 13.sp, Nd.Soft, maxLines = 4)
            NdBtn(tr("Napravi izvještaj"), R.drawable.lc_upload, primary = true) { full = true }
        }
    }
    NdCard(null, pad = 8.dp) {
        NdLink(tr("Više: ID uređaja, zapis streama, brojači"), null, R.drawable.lc_gauge2) { ctl.push("diagnostics") }
    }
    if (full) DiagExportDialog(DiagReport.Kind.FULL) { full = false; NdSet.focusTick++ }
}

/** the freezes by weekday (rows) and hour (columns): darker = fewer, bright red = most */
@Composable
private fun NdHeat(g: Array<IntArray>) {
    val mx = g.maxOf { r -> r.maxOrNull() ?: 0 }.coerceAtLeast(1)
    // Monday … Sunday, short, in the app language
    val names = remember(Look.lang) { val c = Calendar.getInstance(); (0 until 7).map { i -> c.set(Calendar.DAY_OF_WEEK, (Calendar.MONDAY + i - 1) % 7 + 1)
        java.text.SimpleDateFormat("EEE", appLocale()).format(c.time) } }  // i18n-ignore
    Row {
        Column(Modifier.padding(end = 6.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            names.forEach { T(it, 10.sp, Nd.Dim, maxLines = 1, modifier = Modifier.height(18.dp)) }
        }
        Column(Modifier.weight(1f)) {
            Canvas(Modifier.fillMaxWidth().height(126.dp)) {
                val cw = size.width / 24; val ch = size.height / 7
                for (d in 0 until 7) for (hh in 0 until 24) {
                    val v = g[d][hh]
                    val a = if (v == 0) .06f else .25f + .75f * v / mx
                    drawRoundRect(Nd.Red.copy(alpha = a), Offset(hh * cw + 1.5f, d * ch + 1.5f), Size(cw - 3f, ch - 3f), CornerRadius(2.dp.toPx()))
                }
            }
            Row(Modifier.fillMaxWidth()) {
                listOf("0", "6", "12", "18", "23").forEachIndexed { i, l -> T(l, 10.sp, Nd.Dim, modifier = Modifier.weight(if (i == 4) .5f else 1f)) }  // i18n-ignore
            }
        }
    }
}

/* ------------------------------------------------------------------ BACKUP */

@Composable
private fun NdBackupTab(ctl: NdSetCtl) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var rev by remember { mutableIntStateOf(0) }
    val found by load("ndbk", rev, keep = true) { withContext(Dispatchers.IO) { try { Backup.found(ctx) } catch (_: Exception) { emptyList() } } }
    val list = (found as? Load.Ok)?.value ?: emptyList()
    val parts = csv("backup_parts", (0 until 10).joinToString(",")).mapNotNull { it.toIntOrNull() }.toSet()
    var busy by remember { mutableStateOf(false) }
    var restoreMenu by remember { mutableStateOf(false) }
    var copy by remember { mutableStateOf<Backup.Found?>(null) }
    var delAsk by remember { mutableStateOf<Backup.Found?>(null) }
    var text by remember { mutableStateOf<String?>(null) }
    var step by remember { mutableStateOf<String?>(null) }
    var transfer by remember { mutableStateOf(false) }
    var auto by remember { mutableStateOf(false) }
    val latest = list.maxByOrNull { it.at }
    fun restoreNow(pass: String?) {
        try { Backup.restore(ctx, text ?: return, pass); android.widget.Toast.makeText(ctx, tr("Sve je vraćeno. Aplikacija se ponovo pokreće."), android.widget.Toast.LENGTH_LONG).show()
            (ctx as? android.app.Activity)?.recreate()
        } catch (e: Exception) { Nd.say(e.message ?: tr("Vraćanje nije uspjelo")) }
        step = null
    }
    fun read(f: Backup.Found) {
        scope.launch {
            val t = withContext(Dispatchers.IO) { try { f.read() } catch (_: Exception) { null } }
            if (t == null || Backup.summary(t) == null) Nd.say(tr("Fajl nije backup ove aplikacije")) else { text = t; step = "preview" }
        }
    }
    NdCardRow {
        NdCard(tr("Zadnji backup"), Modifier.weight(1.15f)) {
            NdBig(latest?.let { ndWhen(it.at) } ?: if (found is Load.Loading) "…" else tr("Nema"), size = 34)
            T(latest?.let { listOf(tr(when { it.frozen -> "Zamrznuta kopija"; it.auto -> "Automatska kopija"; else -> "Ručna kopija" }), tr(it.where)).joinToString(" · ") } ?: " ", 13.sp, Nd.Dim)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NdBtn(tr(if (busy) "Spremam…" else "Napravi backup sada"), R.drawable.lc_archive, primary = true) {
                    if (busy) return@NdBtn
                    busy = true
                    scope.launch {
                        val usb = Prefs.str("backup_where", "0") == "2" && Backup.usbDirs().isNotEmpty()
                        val r = withContext(Dispatchers.IO) { try { trf("✓ Spremljeno u %s", Backup.saveNow(ctx, usb, parts)) } catch (e: Exception) { e.message ?: tr("Nije uspjelo") } }
                        busy = false; Nd.say(r); rev++
                    }
                }
                NdBtn(tr("Vrati backup"), R.drawable.lc_rotate_ccw) { restoreMenu = true }
            }
        }
        NdCard(tr("Šta se čuva"), Modifier.weight(1f), focusable = true) {
            val inc = BACKUP_PARTS.indices.filter { it in parts && it != 10 }.map { tr(BACKUP_PARTS[it]) }
            T(inc.joinToString(" · ").ifBlank { "—" }, 13.sp, Nd.Soft, maxLines = 5)
            NdKv(tr("Lozinke playlista"), tr(if (Backup.pass.isBlank()) "nisu u fajlu bez lozinke" else "samo u zaključanom fajlu, nikad u QR-u"), tag = Nd.Yellow)
            NdKv(tr("PIN"), tr("nikad ne ide u backup"), tag = Nd.Green)
        }
    }
    NdCardRow {
        NdCard(tr("Prenesi na drugi TV"), Modifier.weight(1.3f)) {
            T(tr("QR otvara prenos u kućnoj mreži. Lozinke i PIN se nikad ne šalju — na drugom TV-u ih upišeš ponovo."), 13.sp, Nd.Soft, maxLines = 3)
            NdBtn(tr("QR za prenos"), R.drawable.lc_smartphone) { transfer = true }
        }
        NdCard(tr("Automatski"), Modifier.weight(1f), pad = 10.dp) {
            key(rev) {
                val sel = if (!Prefs.bool("backup_auto", true)) 0 else if (Prefs.bool("backup_daily")) 1 else 2
                NdPick(tr("Backup"), tr(listOf("Isključeno", "Dnevno", "Svakih 7 dana")[sel])) { auto = true }
                NdKv(tr("Čuva"), tr("zadnje 3"))
            }
        }
        NdCard(tr("Sačuvani"), Modifier.weight(1.1f), pad = 10.dp) {
            if (list.isEmpty()) NdEmpty(if (found is Load.Loading) tr("Učitavam…") else tr("Još nema kopija."))
            list.take(5).forEach { f -> NdPick(ndWhen(f.at), String.format(Locale.US, "%.0f KB", f.size / 1024.0)) { copy = f } }  // i18n-ignore
        }
    }
    NdCard(null, pad = 8.dp) {
        NdLink(tr("Napredno"), tr("Lozinka, gdje se sprema, šta uključiti, drugi fajl, reset"), R.drawable.lc_settings) { ctl.push("backup") }
    }
    if (auto) NdChoice(tr("Automatska kopija"), listOf("Isključeno", "Dnevno", "Svakih 7 dana"),
        if (!Prefs.bool("backup_auto", true)) 0 else if (Prefs.bool("backup_daily")) 1 else 2, { auto = false }) {
        Prefs.put("backup_auto", it != 0); Prefs.put("backup_daily", it == 1); auto = false; rev++ }
    if (restoreMenu) NdActionMenu(tr("Vrati backup"),
        list.take(8).map { f -> NdAction(R.drawable.lc_archive, ndWhen(f.at) + " · " + tr(when { f.frozen -> "Zamrznuta kopija"; f.auto -> "Automatska kopija"; else -> f.where })) { read(f) } } +
            listOf(NdAction(R.drawable.lc_smartphone, tr("S telefona (QR)")) { step = "phone" }, NdAction(R.drawable.lc_folder, tr("Iz drugog fajla…")) { step = "pick" }),
        focus = 0) { restoreMenu = false }
    copy?.let { f ->
        NdActionMenu(ndWhen(f.at), listOfNotNull(
            NdAction(R.drawable.lc_rotate_ccw, tr("Vrati")) { read(f) },
            if (f.delete != null) NdAction(R.drawable.lc_trash_2, tr("Obriši")) { delAsk = f } else null,
        )) { copy = null }
    }
    delAsk?.let { f ->
        NdActionMenu(tr("Obrisati ovu kopiju?"), listOf(
            NdAction(R.drawable.lc_x, tr("Odustani")) { delAsk = null },
            NdAction(R.drawable.lc_trash_2, tr("Obriši")) {
                val ok = try { f.delete?.invoke() == true } catch (_: Exception) { false }
                if (f.frozen && ok) Prefs.put("backup_frozen_at", 0L)
                Nd.say(tr(if (ok) "Obrisano" else "Nije uspjelo")); delAsk = null; rev++
            }), focus = 0) { delAsk = null }
    }
    when (step) {
        "phone" -> PhoneRestore(onDismiss = { step = null }) { t ->
            if (Backup.summary(t) == null) { Nd.say(tr("Fajl nije backup ove aplikacije")); step = null } else { text = t; step = "preview" } }
        "pick" -> FilePicker("Izaberi backup", setOf("json"), onDismiss = { step = null }) { bytes, _ ->
            val t = String(bytes)
            if (Backup.summary(t) == null) { Nd.say(tr("Fajl nije backup ove aplikacije")); step = null } else { text = t; step = "preview" } }
        "preview" -> {
            val sm = text?.let { Backup.summary(it) }
            if (sm == null) step = null
            else NdActionMenu(tr("Vratiti sve iz backupa?") + " · " + trf("Datum: %s · playlista: %s · lista favorita: %s", sm.date, sm.playlists, sm.favLists), listOf(
                NdAction(R.drawable.lc_x, tr("Odustani")) { step = null },
                NdAction(R.drawable.lc_rotate_ccw, tr("Vrati sve")) { if (sm.encrypted) step = "rpass" else restoreNow(null) },
            ), focus = 0) { if (step == "preview") step = null }
        }
        "rpass" -> TextDialog("Lozinka backupa", "Lozinka", onDismiss = { step = null }) { v -> restoreNow(v) }
        else -> {}
    }
    if (transfer) NdTransferQr(parts) { transfer = false }
}

/** the settings for another TV as one file over the home network: no playlist passwords or logins, no PIN, no keys */
@Composable
private fun NdTransferQr(parts: Set<Int>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var url by remember { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf(false) }
    var served by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        var id = -1L
        val job = kotlinx.coroutines.MainScope().launch {
            val f = withContext(Dispatchers.IO) {
                try {
                    val dir = java.io.File(ctx.cacheDir, "transfer").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                    // without a password the export leaves out every login, password, link with a login and key; the PIN never goes
                    java.io.File(dir, Backup.fileName()).also { it.writeText(Backup.export(ctx, null, parts - 10)) }
                } catch (_: Exception) { null }
            }
            if (f != null) PhoneLink.startDownload(f.name, f, "application/json") { served = true }?.let { (u, s) -> url = u; id = s }  // i18n-ignore
            ready = true
        }
        onDispose { job.cancel(); if (id >= 0) PhoneLink.stop(id) }
    }
    val qr = remember(url) { url?.let { PhoneLink.qr(it) }?.asImageBitmap() }
    Popup("Prenesi na drugi TV", onDismiss = onDismiss) {
        when {
            !ready -> T("Pripremam…", 15.sp, C.Soft)
            qr == null -> T("Box nije na kućnoj mreži (Wi-Fi ili kabl). Spoji ga pa pokušaj ponovo.", 15.sp, C.Soft, maxLines = 3)
            else -> {
                Image(qr, null, Modifier.size(220.dp).background(Color.White).padding(6.dp))
                T("1. Skeniraj QR telefonom i preuzmi fajl  2. Na drugom TV-u: Postavke › Sistem › Backup › Vrati backup › S telefona", 14.sp, C.Soft, maxLines = 4)
                T("Lozinke playlista i PIN nisu u ovom fajlu.", 13.sp, C.Muted, maxLines = 2)
                if (served) T("✓ Preuzeto", 14.sp, C.Green, FontWeight.SemiBold)
            }
        }
        OptionRow("Zatvori", R.drawable.lc_x) { onDismiss() }
    }
}
