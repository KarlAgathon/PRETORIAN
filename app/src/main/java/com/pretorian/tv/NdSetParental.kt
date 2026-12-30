package com.pretorian.tv

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * NEW DAWN Settings › Roditeljska kontrola (approved set_parental / set_parental_lock): PREGLED · ZAKLJUČANO ·
 * VRIJEME GLEDANJA · PIN. Like the old page, the whole category opens only after the PIN (once until the app is left);
 * there is no master PIN. Locks and hides use the same per-playlist overrides and Parental switches as before.
 */
object NdParMem { var open by mutableStateOf(false) }

/** locked groups (all kinds) and locked channels of a playlist */
private fun lockCounts(pid: String): Pair<Int, Int> = try {
    val o = JSONObject(Prefs.str("ovr_$pid", "{}"))
    listOf("live", "vod", "series").sumOf { o.optJSONArray("gLocked_$it")?.length() ?: 0 } to (o.optJSONArray("chLocked")?.length() ?: 0)
} catch (_: Exception) { 0 to 0 }

@Composable
fun NdPrivacyPreview() {
    NdCard(tr("Stanje")) {
        NdKv(tr("Sakrivene kategorije"), Parental.KINDS.count { Parental.on(it.first) }.toString())
        NdKv(tr("PIN"), tr(if (Lock.isDefault()) "zadani PIN je 0000" else "Postavljen ✓"), tag = if (Lock.isDefault()) Nd.Yellow else Nd.Green)
        NdKv(tr("Dnevno vrijeme gledanja"), if (WatchLimit.limitMin > 0) fmtDur(WatchLimit.limitMin * 60_000L) else tr("Bez ograničenja"))
        NdKv(tr("Noćna brava"), tr(NightLock.OPTIONS[NightLock.choice]))
        T(tr("Meni je zaštićen PIN-om"), 13.sp, Nd.Dim)
    }
}

@Composable
fun NdPrivacyTab(tab: Int, ctl: NdSetCtl) {
    var ask by remember { mutableStateOf(false) }
    if (!NdParMem.open) {
        NdCard(tr("Roditeljska kontrola")) {
            T(tr("Meni je zaštićen PIN-om"), 16.sp, Nd.Soft)
            NdBtn(tr("Otključaj"), R.drawable.lc_lock_open, primary = true) { ask = true }
        }
        if (ask) PinDialog("Roditeljska kontrola", tr("Unesi PIN"), onDismiss = { ask = false }) { pin -> val err = Lock.check(pin); if (err == null) { NdParMem.open = true; ask = false }; err }
        return
    }
    var rev by remember { mutableIntStateOf(0) }
    when (tab) {
        0 -> NdParOverview(ctl, rev) { rev++ }
        1 -> NdParLocks(rev) { rev++ }
        2 -> NdParTime(rev) { rev++ }
        else -> NdParPin(rev) { rev++ }
    }
}

@Composable
private fun NdParOverview(ctl: NdSetCtl, rev: Int, changed: () -> Unit) {
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val r0 = rev
    var setup by remember { mutableStateOf(false) }
    var restoreAsk by remember { mutableStateOf(false) }
    val p = remember { Store.active(ctx) }
    val (lg, lc) = remember(rev) { p?.let { lockCounts(it.id) } ?: (0 to 0) }
    NdCardRow {
        NdCard(tr("Stanje"), Modifier.weight(1f), pad = 10.dp) {
            NdKv(tr("PIN"), tr(if (Lock.isDefault()) "zadani PIN je 0000" else "Postavljen ✓"), tag = if (Lock.isDefault()) Nd.Yellow else Nd.Green)
            NdSwitch(tr("Traži PIN za Postavke"), Prefs.bool("pin_settings")) { Prefs.put("pin_settings", it); changed() }
            NdKv(tr("Zaključane grupe"), lg.toString())
            NdKv(tr("Zaključani kanali"), lc.toString())
            NdSwitch(tr("Zaključaj kategorije za odrasle"), Prefs.bool("adult_lock", true), tr("XXX, Adult, 18+ … traže PIN, same od sebe")) {
                Prefs.put("adult_lock", it); if (it) Prefs.put("adult_lock_gen", Prefs.long("adult_lock_gen", 0) + 1); Repo.clear(); changed() }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(start = 6.dp, top = 6.dp)) {
                NdBtn(tr("Zaključaj grupu ili kanal"), R.drawable.lc_lock) { ctl.tab(1) }
                NdBtn(tr("Promijeni PIN"), R.drawable.lc_key_round) { setup = true }
            }
        }
        NdCard(tr("Sakrij kategorije"), Modifier.weight(1f), pad = 10.dp) {
            Parental.KINDS.forEach { (k, label, _) -> NdSwitch(tr(label), Parental.on(k)) { Parental.set(k, it); changed() } }
            NdPick(tr("Vrati sve sakriveno"), trf("Aktivnih filtera: %s", Parental.KINDS.count { Parental.on(it.first) }), R.drawable.lc_rotate_ccw) { restoreAsk = true }
        }
    }
    NdCardRow {
        NdCard(tr("Pregled"), Modifier.weight(1f), pad = 10.dp) {
            NdSwitch(tr("Privremeno otključaj"), Lock.allOpen, tr(if (Lock.allOpen) "Otključano do izlaska iz aplikacije" else "Zaključano")) { Lock.allOpen = it; changed() }
            NdSwitch(tr("Prikaži sakriveno do izlaska iz aplikacije"), Parental.unlocked, tr("bez ponovnog PIN-a")) { Parental.unlocked = it; Repo.clear(); SearchIndex.reset(); changed() }
        }
        NdCard(tr("Sigurnost"), Modifier.weight(1f), focusable = true) {
            T(tr("PIN je samo na ovom TV-u. Ne ide u backup, izvještaj ni QR. Nema glavnog PIN-a za zaobilaženje."), 13.sp, Nd.Soft, maxLines = 4)
        }
    }
    if (setup) PinSetupDialog(onDismiss = { setup = false }) { setup = false; changed(); Nd.say(tr("PIN je postavljen")) }
    if (restoreAsk) NdActionMenu(tr("Vrati sve sakriveno"), listOf(
        NdAction(R.drawable.lc_x, tr("Odustani")) { restoreAsk = false },
        NdAction(R.drawable.lc_rotate_ccw, tr("Vrati sve sakriveno")) { Parental.KINDS.forEach { Parental.set(it.first, false) }; restoreAsk = false; changed() },
    ), focus = 0) { restoreAsk = false }
}

/* ------------------------------------------------------------------ ZAKLJUČANO */

private class LockHit(val kind: String, val id: String, val name: String, val ch: Channel?, val where: String)

@Composable
private fun NdParLocks(rev: Int, changed: () -> Unit) {
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val r0 = rev
    val p = remember { Store.active(ctx) }
    if (p == null) { NdCard(tr("Zaključano")) { NdEmpty(tr("Nema aktivne playliste")) }; return }
    val ovr = remember(p.id) { Ovr(ctx, p.id) }
    val data by load("parlk", p.id) {
        val groups = listOf("live" to Repo.liveGroups(p), "vod" to Repo.vodGroups(p), "series" to Repo.seriesGroups(p))
        groups to (try { Repo.allChannels(p) } catch (_: Throwable) { emptyList() })
    }
    val d = (data as? Load.Ok)?.value
    var q by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<LockHit>>(emptyList()) }
    val picked = remember { mutableStateListOf<String>() }
    fun keyOf(h: LockHit) = h.kind + ":" + h.id
    fun where(k: String) = when (k) { "live" -> tr("TV grupa"); "vod" -> tr("Filmovi"); "series" -> tr("Serije"); else -> tr("Kanal") }
    val gName = remember(d) { d?.first?.flatMap { (k, l) -> l.map { (k + ":" + it.id) to it.name } }?.toMap() ?: emptyMap() }
    LaunchedEffect(q, d) {
        delay(250)
        val dd = d ?: return@LaunchedEffect
        // several words separated by commas: each one is searched on its own
        val words = q.split(',').map { Sports.norm(SearchFold.latin(it)).trim() }.filter { it.length >= 2 }
        if (words.isEmpty()) { hits = emptyList(); return@LaunchedEffect }
        fun m(n: String) = Sports.norm(SearchFold.latin(n)).let { x -> words.any { x.contains(it) } }
        val gs = dd.first.flatMap { (k, l) -> l.filter { m(it.name) }.map { LockHit(k, it.id, it.name, null, where(k)) } }
        val cs = dd.second.filter { m(it.name) }.take(40).map { LockHit("ch", it.url, it.name, it, gName["live:" + it.group]?.let { g -> trf("u grupi %s", g) } ?: where("ch")) }
        hits = gs.take(40) + cs
    }
    fun isLocked(h: LockHit) = if (h.ch != null) ovr.isChLocked(h.ch) else ovr.isLocked(h.kind, h.id)
    val sel = hits.filter { keyOf(it) in picked }
    val fr = remember { FocusRequester() }
    NdCardRow {
        NdCard(tr("Traži grupe i kanale · TV, filmovi, serije"), Modifier.weight(1.2f), pad = 10.dp) {
            Field("Traži", q, { q = it }, Modifier.fillMaxWidth().focusRequester(fr))
            T(tr("Više riječi odvoji zarezom · OK označi"), 12.sp, Nd.Dim)
            if (d == null) NdEmpty(tr("Učitavam…"))
            else if (q.isNotBlank() && hits.isEmpty()) NdEmpty(tr("Ništa nije pronađeno."))
            hits.forEach { h ->
                key(keyOf(h)) {
                    val on = keyOf(h) in picked
                    NdRow(h.name, height = 42.dp, lead = { NdCheck(on) }, value = h.where,
                        trailing = { if (isLocked(h)) NdTag(tr("Zaključano"), Nd.Yellow) }) { if (on) picked.remove(keyOf(h)) else picked.add(keyOf(h)) }
                }
            }
            if (hits.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(start = 6.dp, top = 6.dp)) {
                NdBtn(tr("Označi sve pronađeno")) { hits.forEach { if (keyOf(it) !in picked) picked.add(keyOf(it)) } }
                NdBtn(tr("Poništi")) { picked.clear() }
            }
        }
        NdCard(null, Modifier.weight(1f), pad = 12.dp) {
            val g = sel.count { it.ch == null }; val c = sel.size - g
            T(trf("Za zaključavanje · %s", sel.size).uppercase(), 12.sp, Nd.Dim, FontWeight.SemiBold)
            T(trf("Grupa: %s · kanala: %s", g, c), 22.sp, Nd.Text, FontWeight.Bold)
            sel.take(6).forEach { h -> NdKv(h.name, h.where) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NdBtn(trf("Zaključaj sve (%s)", sel.size), R.drawable.lc_lock, primary = true, enabled = sel.isNotEmpty()) {
                    sel.forEach { h -> if (!isLocked(h)) { if (h.ch != null) ovr.toggleChLocked(h.ch) else ovr.toggleLocked(h.kind, h.id) } }
                    Repo.clear(); picked.clear(); changed(); Nd.say(tr("Zaključano"))
                }
                NdBtn(tr("Sakrij sve"), R.drawable.lc_eye_off, enabled = sel.isNotEmpty()) {
                    sel.groupBy { it.kind }.forEach { (k, l) -> if (k == "ch") l.forEach { h -> h.ch?.let { if (!ovr.isChHidden(it)) ovr.toggleChHidden(it) } } else ovr.setHidden(k, l.map { it.id }, true) }
                    Repo.clear(); picked.clear(); changed(); Nd.say(tr("Sakriveno"))
                }
            }
            T(tr("Zaključano = vidi se s katancem, traži PIN. Sakriveno = ne vidi se nigdje."), 12.sp, Nd.Dim, maxLines = 3)
            // what is locked already: OK unlocks it
            val o = remember(rev) { try { JSONObject(Prefs.str("ovr_" + p.id, "{}")) } catch (_: Exception) { JSONObject() } }
            val lockedG = listOf("live", "vod", "series").flatMap { k -> o.optJSONArray("gLocked_$k")?.let { a -> (0 until a.length()).map { k to a.optString(it) } } ?: emptyList() }
            val lockedC = o.optJSONArray("chLocked")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
            T(trf("Već zaključano · %s", lockedG.size + lockedC.size).uppercase(), 12.sp, Nd.Dim, FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
            lockedG.take(8).forEach { (k, id) -> NdRow(gName["$k:$id"] ?: id, R.drawable.lc_lock, height = 40.dp, value = where(k)) { ovr.toggleLocked(k, id); Repo.clear(); changed() } }
            lockedC.take(8).forEach { u -> val ch = d?.second?.firstOrNull { it.url == u }
                if (ch != null) NdRow(ch.name, R.drawable.lc_lock, height = 40.dp, value = where("ch")) { ovr.toggleChLocked(ch); Repo.clear(); changed() } }
            if (lockedG.size + lockedC.size > 0) T(tr("OK otključa"), 12.sp, Nd.Dim)
        }
    }
}

/* ------------------------------------------------------------------ VRIJEME GLEDANJA */

/** watch time of the last 7 days (TV + films + series), the daily limit as a dashed line, days over it in red */
@Composable
private fun NdWatchChart(modifier: Modifier) {
    val days = remember(Stats.rev) { Stats.days(7) }
    val vals = days.map { (_, d) -> (d?.optLong("tv") ?: 0L) + (d?.optLong("mov") ?: 0L) + (d?.optLong("ser") ?: 0L) }
    val lim = WatchLimit.limitMin * 60_000L
    val mx = maxOf(vals.maxOrNull() ?: 0L, lim).coerceAtLeast(1L)
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(140.dp)) {
            val slot = size.width / 7; val w = slot * .5f
            vals.forEachIndexed { i, v ->
                val h = size.height * v / mx
                if (h > 0f) drawRoundRect(if (lim > 0 && v > lim) Nd.Red else NdChart.Tv, Offset(i * slot + (slot - w) / 2, size.height - h), Size(w, h), CornerRadius(3.dp.toPx()))
            }
            if (lim > 0) { val y = size.height - size.height * lim / mx
                drawLine(Nd.Yellow, Offset(0f, y), Offset(size.width, y), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))) }
        }
        Row(Modifier.fillMaxWidth()) {
            days.forEach { (t, _) -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val lbl = java.text.SimpleDateFormat("EEEEE", appLocale()).format(java.util.Date(t))  // i18n-ignore
                T(lbl, 11.sp, Nd.Dim) } }
        }
    }
}

@Composable
private fun NdParTime(rev: Int, changed: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val r0 = rev
    var pick by remember { mutableStateOf<String?>(null) }
    val lim = listOf(0, 60, 120, 180, 240)
    val limNames = listOf("Bez ograničenja", "1 h", "2 h", "3 h", "4 h")  // i18n-ignore
    NdCardRow {
        NdCard(tr("Vrijeme gledanja · zadnjih 7 dana") + if (WatchLimit.limitMin > 0) " · " + trf("limit %s", fmtDur(WatchLimit.limitMin * 60_000L)) else "", Modifier.weight(1.2f), focusable = true) {
            NdWatchChart(Modifier.fillMaxWidth())
            T(tr("Sve što se gledalo na ovom TV-u (TV, filmovi, serije)."), 12.sp, Nd.Dim)
        }
        NdCard(tr("Ograničenja"), Modifier.weight(1f), pad = 10.dp) {
            NdPick(tr("Dnevni limit"), tr(limNames[lim.indexOf(WatchLimit.limitMin).coerceAtLeast(0)])) { pick = "lim" }
            NdPick(tr("Noćna brava"), tr(NightLock.OPTIONS[NightLock.choice])) { pick = "night" }
            if (WatchLimit.limitMin > 0) {
                NdKv(tr("Danas gledano"), trf("%s od %s min", WatchLimit.usedToday(), WatchLimit.limitMin))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(start = 6.dp)) {
                    NdBtn("+30 min") { WatchLimit.plus30(); Nd.say(tr("Još 30 minuta danas")); changed() }  // i18n-ignore
                    NdBtn(tr("Do kraja dana")) { WatchLimit.allowToday(); Nd.say(tr("Gledanje dozvoljeno do kraja dana")); changed() }
                }
            }
            T(tr("Kad vrijeme istekne, plejer stane i traži PIN."), 12.sp, Nd.Dim, maxLines = 2, modifier = Modifier.padding(start = 14.dp))
        }
    }
    when (pick) {
        "lim" -> NdChoice(tr("Dnevni limit"), limNames, lim.indexOf(WatchLimit.limitMin).coerceAtLeast(0), { pick = null }) { Prefs.put("watch_limit", lim[it].toString()); pick = null; changed() }
        "night" -> NdChoice(tr("Noćna brava"), NightLock.OPTIONS, NightLock.choice, { pick = null }) { Prefs.put("night_lock", it.toLong()); pick = null; changed() }
    }
}

/* ------------------------------------------------------------------ PIN */

@Composable
private fun NdParPin(rev: Int, changed: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val r0 = rev
    var setup by remember { mutableStateOf(false) }
    NdCardRow {
        NdCard(tr("PIN"), Modifier.weight(1f), pad = 12.dp) {
            NdBig(tr(if (Lock.isDefault()) "0000" else "Postavljen ✓"), if (Lock.isDefault()) Nd.Yellow else Nd.Green)
            if (Lock.isDefault()) T(tr("PIN je zadani 0000, promijeni ga"), 14.sp, Nd.Yellow)
            NdBtn(tr("Promijeni PIN"), R.drawable.lc_key_round, primary = true) { setup = true }
        }
        NdCard(tr("PIN traži za"), Modifier.weight(1f), pad = 10.dp) {
            listOf("pin_locked" to "Zaključane grupe i kanali", "pin_settings" to "Postavke", "pin_delpl" to "Brisanje playliste").forEachIndexed { i, (k, l) ->
                NdSwitch(tr(l), Prefs.bool(k, i == 0)) { Prefs.put(k, it); changed() }
            }
        }
    }
    if (setup) PinSetupDialog(onDismiss = { setup = false }) { setup = false; changed(); Nd.say(tr("PIN je postavljen")) }
}
