package com.pretorian.tv

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * NEW DAWN Settings › Playliste i EPG (approved set_pl1/2, set_epg, set_epg_assign, set_epg_search): PLAYLISTE · EPG ·
 * GRUPE I KANALI. Server and user name are always masked (••••); passwords never appear. Account facts (connections,
 * start of the package) come only from the provider's own login answer the app already reads — nothing extra is asked.
 */

object NdPlMem { var sel by mutableStateOf<String?>(null) }

private fun plType(t: SourceType) = when (t) { SourceType.XTREAM -> "Xtream"; SourceType.STALKER -> "Stalker"; else -> "M3U" }  // i18n-ignore

/** "••••.tv" — only the end of the host is shown */
private fun maskHost(s: String): String? {
    val host = try { java.net.URI(s.trim().let { if (it.contains("://")) it else "http://$it" }).host } catch (_: Exception) { null } ?: return null  // i18n-ignore
    return "••••." + host.substringAfterLast('.')  // i18n-ignore
}
private fun maskUser(u: String) = if (u.isBlank()) null else "••••" + u.takeLast(2)  // i18n-ignore

/** the provider's last login answer (connections, package start), stored by the login itself */
private fun acct(p: Playlist): JSONObject? = try { JSONObject(Prefs.str("diag_acct_" + ChannelHealth.key("pl:" + p.id))) } catch (_: Exception) { null }  // i18n-ignore

private fun expMs(p: Playlist): Long? = p.exp.toLongOrNull()?.takeIf { it > 0 }?.let { it * 1000 }
private fun dateStr(ms: Long) = java.text.SimpleDateFormat("dd.MM.yyyy", java.util.Locale.US).format(java.util.Date(ms))  // i18n-ignore
private fun daysLeft(p: Playlist): Int? = expMs(p)?.let { ndDaysBetween(System.currentTimeMillis(), it) }
private fun daysCol(d: Int?): Color = when { d == null -> Nd.Soft; d < 0 || d <= 2 -> Nd.Red; d <= 7 -> Nd.Yellow; else -> Nd.Green }

@Composable
fun NdSourcesTab(tab: Int, ctl: NdSetCtl) {
    when (tab) {
        0 -> NdPlaylistsTab(ctl)
        1 -> NdEpgTab(ctl)
        else -> NdGroupsTab(ctl)
    }
}

/* ------------------------------------------------------------------ PLAYLISTE */

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun NdPlaylistsTab(ctl: NdSetCtl) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val rr = RefreshCenter.rev
    var rev by remember { mutableIntStateOf(0) }
    val all = remember(rev, RefreshCenter.rev) { Store.playlists(ctx) }
    var del by remember { mutableStateOf<Playlist?>(null) }
    var pinDel by remember { mutableStateOf<Playlist?>(null) }
    var autoPick by remember { mutableStateOf(false) }
    if (all.isEmpty()) {
        NdCard(tr("Playliste")) {
            NdEmpty(tr("Još nema playliste. Dodaj Xtream, M3U ili Stalker — i s telefona preko QR koda."))
            NdBtn(tr("Nova playlista"), R.drawable.lc_plus, primary = true) { EditPlaylist.target = null; ctl.nav.push(Screen.AddPlaylist) }
        }
        return
    }
    val p = all.firstOrNull { it.id == NdPlMem.sel } ?: all.firstOrNull { it.active } ?: all.first()
    val a = remember(p.id, rev) { acct(p) }
    val chk = remember(p.id, rev, RefreshCenter.rev) { PlCheck.get(p.id) }
    val counts by load("plcnt", p.id, RefreshCenter.rev) { withContext(Dispatchers.IO) {
        val live = if (p.active) try { Repo.allChannels(p).size } catch (_: Throwable) { -1 } else -1
        Triple(live, CatalogDb.count(p.id, "vod"), CatalogDb.count(p.id, "series"))  // i18n-ignore
    } }
    val first = remember { FocusRequester() }
    NdCardRow {
        NdCard(null, Modifier.weight(1.45f)) {
            T((tr(if (p.active) "Aktivna" else "Isključena") + " · " + plType(p.type)).uppercase(), 12.sp, Nd.Dim, FontWeight.SemiBold)
            NdCutText(p.name, 30f, Nd.Text, FontWeight.Bold)
            T(listOfNotNull(maskHost(p.server.ifBlank { if (p.type == SourceType.M3U) "" else p.url })?.let { trf("server %s", it) }, maskUser(p.user)?.let { trf("korisnik %s", it) },
                chk?.let { trf("zadnje osvježeno %s", ndAgo(it.first)) }).joinToString(" · ").ifBlank { " " }, 13.sp, Nd.Dim, maxLines = 1)
            // two rows of two (owner photo 30.12.: four in one row were cut to "…")
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val d = daysLeft(p)
                NdMini(tr("Ističe"), expMs(p)?.let { dateStr(it) } ?: if (p.exp == "0") tr("nikad") else "—",
                    when { d == null -> " "; d < 0 -> tr("istekla"); else -> trf("još %s dana", d) }, daysCol(d), Modifier.weight(1f))
                val created = a?.optString("created")?.toLongOrNull()?.takeIf { it > 0 }?.let { it * 1000 }
                val months = if (created != null && expMs(p) != null) ((expMs(p)!! - created) / (30.4 * 86_400_000L)).toInt().takeIf { it > 0 } else null
                NdMini(tr("Traje od"), created?.let { dateStr(it) } ?: "—", months?.let { trf("paket %s mj.", it) } ?: " ", Nd.Text, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val mx = a?.optString("max")?.ifBlank { null }; val ac = a?.optString("active")?.ifBlank { null }
                NdMini(tr("Veze"), if (mx != null) (ac ?: "—") + " / " + mx else "—", tr("istovremeno"), Nd.Text, Modifier.weight(1f))
                NdMini(tr("Status"), when { chk == null -> "—"; chk.second -> tr("Radi"); else -> tr("Greška") },
                    chk?.let { if (!it.second && it.third.isNotBlank()) it.third else ndAgo(it.first) } ?: " ", if (chk?.second == false) Nd.Red else if (chk != null) Nd.Green else Nd.Soft, Modifier.weight(1f))
            }
            }
            val created = a?.optString("created")?.toLongOrNull()?.takeIf { it > 0 }?.let { it * 1000 }
            val e = expMs(p)
            if (created != null && e != null && e > created) NdBar((System.currentTimeMillis() - created).toFloat() / (e - created), daysCol(daysLeft(p)), Modifier.fillMaxWidth())
            RefreshCenter.label()?.let { T(it, 13.sp, Nd.Soft) }
            // the buttons go to a second line when they do not fit (never cut)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                fun toggle() {
                    Store.activate(ctx, p.id); Repo.clear(); ctl.nav.playlistsChanged(); rev++
                    if (Store.playlists(ctx).firstOrNull { it.id == p.id }?.active == true) Import.missing(ctx)
                }
                if (p.active) {
                    NdBtn(tr("Osvježi"), R.drawable.lc_refresh_cw, primary = true, focusRequester = first) { RefreshCenter.request(ctx, listOf(p.id)) }
                    NdBtn(tr("Uredi podatke"), R.drawable.lc_pencil) { EditPlaylist.target = p; ctl.nav.push(Screen.AddPlaylist) }
                    NdBtn(tr("Isključi"), R.drawable.lc_circle_slash) { toggle() }
                } else {
                    NdBtn(tr("Aktiviraj"), R.drawable.lc_play, primary = true, focusRequester = first) { toggle() }
                    NdBtn(tr("Osvježi"), R.drawable.lc_refresh_cw) { RefreshCenter.request(ctx, listOf(p.id)) }
                    NdBtn(tr("Uredi podatke"), R.drawable.lc_pencil) { EditPlaylist.target = p; ctl.nav.push(Screen.AddPlaylist) }
                    NdBtn(tr("Obriši"), R.drawable.lc_trash_2, danger = true) { if (Prefs.bool("pin_delpl") && Lock.hasPin()) pinDel = p else del = p }
                }
            }
        }
        NdCard(tr("Sadržaj"), Modifier.weight(1f), focusable = true) {
            val c = (counts as? Load.Ok)?.value
            val mx = listOfNotNull(c?.first, c?.second, c?.third).maxOrNull()?.coerceAtLeast(1) ?: 1
            listOf(tr("TV kanali") to c?.first, tr("Filmovi") to c?.second, tr("Serije") to c?.third).forEach { (l, n) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    T(l, 14.sp, Nd.Text, modifier = Modifier.width(110.dp))
                    NdBar(if (n != null && n > 0) n.toFloat() / mx else 0f, NdChart.Mov, Modifier.weight(1f))
                    T(if (n == null || n < 0) "—" else n.toString(), 13.sp, Nd.Soft)
                }
            }
            if (!p.active) T(tr("Brojevi se vide kad je playlista aktivna i učitana."), 12.sp, Nd.Dim, maxLines = 2)
        }
    }
    NdCardRow {
        NdCard(tr("Sve playliste · OK otvara"), Modifier.weight(1.3f), pad = 10.dp) {
            all.forEach { x ->
                val d = daysLeft(x)
                val tag = when { d != null && d < 0 -> tr("istekla"); d != null -> (if (x.active) tr("aktivna") else tr("isključena")) + " · " + trf("%s dana", d)
                    else -> tr(if (x.active) "aktivna" else "isključena") }
                NdRow((if (x.id == p.id) "▸ " else "") + x.name, height = 42.dp, trailing = { NdTag(tag, if (d != null && d < 0) Nd.Red else if (x.active) Nd.Green else daysCol(d)) }) {  // i18n-ignore
                    NdPlMem.sel = x.id; rev++ }
            }
        }
        NdCard(tr("Dodaj"), Modifier.weight(1f)) {
            T(tr("Xtream, M3U link ili fajl, Stalker portal. Podatke možeš poslati i s telefona."), 13.sp, Nd.Soft, maxLines = 3)
            NdBtn(tr("Nova playlista"), R.drawable.lc_plus) { EditPlaylist.target = null; ctl.nav.push(Screen.AddPlaylist) }
        }
        NdCard(tr("Automatsko osvježavanje"), Modifier.weight(1f), pad = 10.dp) {
            NdPick(tr("Liste i EPG"), tr(AutoRefresh.OPTIONS[AutoRefresh.mode])) { autoPick = true }
            if (all.size > 1) NdLink(tr("Promijeni redoslijed"), null, R.drawable.lc_move_vertical) { ctl.push("playlists") }
        }
    }
    if (autoPick) NdChoice(tr("Automatsko osvježavanje"), AutoRefresh.OPTIONS, AutoRefresh.mode, { autoPick = false }) { Prefs.put("auto_refresh", it.toLong()); autoPick = false; rev++ }
    pinDel?.let { x -> PinDialog(x.name, tr("Unesi PIN"), onDismiss = { pinDel = null }) { pin -> val err = Lock.check(pin); if (err == null) { pinDel = null; del = x }; err } }
    del?.let { x ->
        NdActionMenu(trf("Obrisati %s?", x.name), listOf(
            NdAction(R.drawable.lc_x, tr("Odustani")) { del = null },
            NdAction(R.drawable.lc_trash_2, tr("Obriši")) { deletePlaylist(ctx, x); del = null; NdPlMem.sel = null; ctl.nav.playlistsChanged(); rev++; Nd.say(tr("Obrisano")) },
        ), focus = 0) { del = null }
    }
    @Suppress("UNUSED_VARIABLE") val s = scope
}

/** one small box of the playlist card: caption, value, a line under it */
@Composable
private fun NdMini(cap: String, value: String, sub: String, color: Color, modifier: Modifier) {
    Column(modifier.clip(Rnd(10.dp)).background(Color(0x14FFFFFF)).padding(horizontal = 12.dp, vertical = 8.dp)) {
        T(cap.uppercase(), 11.sp, Nd.Dim, FontWeight.SemiBold, maxLines = 1)
        T(value, 18.sp, color, FontWeight.Bold, maxLines = 1)
        T(sub, 12.sp, Nd.Dim, maxLines = 1)
    }
}

/** the root preview of Playliste i EPG: every playlist with its state and days (nothing focusable) */
@Composable
fun NdSourcesPreview() {
    val ctx = LocalContext.current
    val all = remember { Store.playlists(ctx) }
    NdCard(tr("Playliste")) {
        if (all.isEmpty()) NdEmpty(tr("Još nema playliste. Dodaj Xtream, M3U ili Stalker — i s telefona preko QR koda."))
        all.take(6).forEach { x ->
            val d = daysLeft(x)
            NdKv(x.name + " · " + plType(x.type), when { d != null && d < 0 -> tr("istekla"); d != null -> (if (x.active) tr("aktivna") else tr("isključena")) + " · " + trf("%s dana", d)
                else -> tr(if (x.active) "aktivna" else "isključena") }, tag = if (d != null && d < 0) Nd.Red else if (x.active) Nd.Green else daysCol(d))
        }
    }
    NdCard(tr("EPG")) {
        NdKv(tr("Izvori programa"), (EpgSources.list().count { it.on } + Store.actives(ctx).count { it.type == SourceType.XTREAM && EpgSources.providerOn(it.id) }).toString())
        NdKv(tr("Osvježi program"), tr(AutoRefresh.OPTIONS[AutoRefresh.mode]))
    }
}

/* ------------------------------------------------------------------ EPG */

private class Cov(val total: Int, val with: Int, val end: Long, val last: Long)

private suspend fun coverage(p: Playlist): Cov = withContext(Dispatchers.IO) {
    val srcs = (if (p.type == SourceType.XTREAM && EpgSources.providerOn(p.id)) listOf(GuideDb.srcOf(p)) else emptyList()) + EpgSources.urls(p.id).map { GuideDb.srcOf(it) }
    val (ids, end) = GuideDb.coverage(srcs)
    val ch = try { Repo.allChannels(p).distinctBy { it.url } } catch (_: Throwable) { emptyList() }
    val with = ch.count { c ->
        val id = EpgMap.of(p.id, c.url) ?: c.epg?.lowercase()?.ifBlank { null }
        (id != null && id in ids) || Sports.norm(c.name).replace(" ", "") in ids
    }
    Cov(ch.size, with, end, srcs.mapNotNull { GuideDb.at(it) }.maxOrNull() ?: 0L)
}

@Composable
private fun NdEpgTab(ctl: NdSetCtl) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = remember { Store.active(ctx) }
    @Suppress("UNUSED_VARIABLE") val er = EpgSources.rev
    @Suppress("UNUSED_VARIABLE") val sr = EpgShift.rev
    var mode by remember { mutableStateOf<String?>(null) }   // null, "src:<id>", "find"
    var add by remember { mutableStateOf(false) }
    var phone by remember { mutableStateOf(false) }
    var missing by remember { mutableStateOf(false) }
    var updating by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = mode != null) { mode = null; NdSet.focusTick++ }
    if (p == null) { NdCard(tr("EPG")) { NdEmpty(tr("Nema aktivne playliste")) }; return }
    val m = mode
    if (m != null && m.startsWith("src:")) { EpgSources.list().firstOrNull { it.id == m.removePrefix("src:") }?.let { NdEpgSource(it) { mode = null; NdSet.focusTick++ } } ?: run { mode = null }; return }
    if (m == "find") { NdEpgFind(p) { mode = null; NdSet.focusTick++ }; return }
    val cov by load("cov", p.id, EpgSources.rev) { coverage(p) }
    val c = (cov as? Load.Ok)?.value
    val list = EpgSources.list().filter { it.pid == null || it.pid == p.id }
    NdCardRow {
        NdCard(tr("Pokrivenost programa"), Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                val pct = if (c != null && c.total > 0) c.with * 100 / c.total else null
                NdDonut(listOf((pct ?: 0) / 100f to Nd.Green), pct?.let { "$it %" } ?: "—", Modifier.size(118.dp))
                Column(Modifier.weight(1f)) {
                    NdKv(tr("Kanali s programom"), c?.with?.toString())
                    NdKv(tr("Bez programa"), c?.let { (it.total - it.with).toString() }, tag = if (c != null && c.total > c.with) Nd.Yellow else null)
                    NdKv(tr("Program unaprijed"), c?.end?.takeIf { it > System.currentTimeMillis() }?.let { e -> val h = (e - System.currentTimeMillis()) / 3_600_000L
                        if (h >= 48) trf("%s dana", h / 24) else trf("%s h", h) })
                    NdKv(tr("Zadnje učitano"), c?.last?.takeIf { it > 0 }?.let { ndWhen(it) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NdBtn(tr(if (updating) "Osvježavam…" else "Osvježi EPG"), R.drawable.lc_refresh_cw, primary = true) {
                    if (updating) return@NdBtn
                    updating = true
                    scope.launch { list.filter { it.on }.forEach { try { EpgSources.refresh(it) } catch (_: Exception) {} }; GuideSync.later(ctx, force = true); Repo.clear(); updating = false; Nd.say(tr("EPG se osvježava u pozadini")) }
                }
                NdBtn(tr("Kanali bez programa"), R.drawable.lc_search) { missing = true }
            }
        }
        NdCard(tr("Izvori programa"), Modifier.weight(1f), pad = 10.dp) {
            var i = 0
            if (p.type == SourceType.XTREAM) {
                val on = EpgSources.providerOn(p.id)
                i++
                NdRow("$i. " + tr("Iz playliste (provajder)"), height = 42.dp, trailing = { NdTag(tr(if (on) "uključen" else "isključen"), if (on) Nd.Green else Nd.Dim) }) {  // i18n-ignore
                    EpgSources.setProvider(p.id, !on); Repo.clear() }
            }
            list.forEach { s ->
                i++
                val (t, col) = when { s.error != null -> tr("ne radi") to Nd.Red; !s.on -> tr("isključen") to Nd.Dim
                    s.channels >= 0 -> trf("uključen · %s kan.", s.channels) to Nd.Green; else -> tr("uključen") to Nd.Green }
                NdRow("$i. " + s.name, height = 42.dp, onLong = { EpgSources.update(s.copy(on = !s.on)); Repo.clear() }, trailing = { NdTag(t, col) }) { mode = "src:" + s.id }  // i18n-ignore
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                NdBtn(tr("Dodaj izvor"), R.drawable.lc_plus) { add = true }
                NdBtn(tr("Link s telefona"), R.drawable.lc_smartphone) { phone = true }
            }
        }
    }
    NdCardRow {
        NdCard(tr("Program za kanal"), Modifier.weight(1.2f)) {
            T(tr("Kanal nema program ili ima pogrešan? Traži u svim EPG izvorima i dodijeli ga."), 13.sp, Nd.Soft, maxLines = 3)
            NdBtn(tr("Traži program za kanal"), R.drawable.lc_search) { mode = "find" }
        }
        NdCard(tr("Pomak vremena"), Modifier.weight(1f)) {
            val cur = EpgShift.plMin(p.id)
            NdBig(EpgShift.label(cur))
            T(tr("za sve kanale ove playliste · kanal može imati svoj"), 12.sp, Nd.Dim, maxLines = 2)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NdBtn("−1 h") { EpgShift.setPl(p.id, cur - 60) }  // i18n-ignore
                NdBtn("+1 h") { EpgShift.setPl(p.id, cur + 60) }  // i18n-ignore
            }
        }
        NdCard(tr("Automatski"), Modifier.weight(1f), focusable = true) {
            NdKv(tr("Osvježi program"), tr(AutoRefresh.OPTIONS[AutoRefresh.mode]))
            NdKv(tr("Čuva"), trf("%s dana", GuideDb.KEEP / 86_400_000L))
            NdKv(tr("Unaprijed"), trf("%s h", GuideDb.ahead / 3_600_000L))
        }
    }
    if (missing) NdEpgMissing(p) { missing = false; NdSet.focusTick++ }
    if (add) EpgForm(null, null, onDismiss = { add = false }) { n, v, sh, ev, def ->
        add = false
        val s = EpgSources.add(v, null, n, def, sh, ev); scope.launch { EpgSources.refresh(s); Repo.clear() }
    }
    if (phone) NdEpgPhone { phone = false }
    @Suppress("UNUSED_VARIABLE") val x = ctl
}

/** a ring: the parts as shares of the whole, the text in the middle */
@Composable
fun NdDonut(parts: List<Pair<Float, Color>>, center: String, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.minDimension * .14f
            val r = Size(size.minDimension - w, size.minDimension - w)
            val tl = Offset((size.width - r.width) / 2, (size.height - r.height) / 2)
            drawArc(Color(0x26FFFFFF), 0f, 360f, false, tl, r, style = Stroke(w))
            var a = -90f
            parts.forEach { (f, c) -> val sw = 360f * f.coerceIn(0f, 1f); if (sw > 0f) drawArc(c, a, sw, false, tl, r, style = Stroke(w, cap = StrokeCap.Butt)); a += sw }
        }
        T(center, 20.sp, Nd.Text, FontWeight.Bold)
    }
}

/** one EPG source: for which playlists it is the default, on / off, order, refresh, remove — and what is known about it */
@Composable
private fun NdEpgSource(s: EpgSources.Src, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pls = remember { Store.playlists(ctx) }
    var def by remember(s.id) { mutableStateOf(if ("*" in s.def) pls.map { it.id }.toSet() else s.def) }
    var ask by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    val list = EpgSources.list()
    val i = list.indexOfFirst { it.id == s.id }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.tryFocus() }
    NdCardRow {
        NdCard(null, Modifier.weight(1.1f), pad = 12.dp) {
            T((tr("Izvor") + " · " + s.name).uppercase(), 12.sp, Nd.Dim, FontWeight.SemiBold, maxLines = 1)
            T(tr("Zadani za…"), 26.sp, Nd.Text, FontWeight.Bold)
            T(tr("OK uključi / isključi · označene playliste ga koriste prvog"), 13.sp, Nd.Dim, maxLines = 2)
            pls.forEachIndexed { k, p ->
                val on = p.id in def
                NdRow(p.name, height = 42.dp, focusRequester = if (k == 0) first else null, lead = { NdCheck(on) },
                    value = expMs(p)?.let { e -> if (e < System.currentTimeMillis()) tr("istekla") else null }) { def = if (on) def - p.id else def + p.id }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                NdBtn(tr("Sačuvaj"), R.drawable.lc_check, primary = true, focusRequester = if (pls.isEmpty()) first else null) {
                    EpgSources.update(s.copy(def = if (pls.isNotEmpty() && def.containsAll(pls.map { it.id })) setOf("*") else def)); Repo.clear(); Nd.say(tr("Spremljeno")); onBack() }
                NdBtn(tr("Osvježi izvor"), R.drawable.lc_refresh_cw) { scope.launch { try { EpgSources.refresh(s) } catch (_: Exception) {}; Repo.clear(); Nd.say(tr("Osvježeno")) } }
                NdBtn(tr("Ukloni izvor"), R.drawable.lc_trash_2, danger = true) { ask = true }
            }
        }
        NdCard(tr("O izvoru"), Modifier.weight(1f), pad = 10.dp) {
            NdKv(tr("Link"), Redact.text(s.url.removePrefix("file://")).let { if (it.length > 42) "…" + it.takeLast(40) else it })  // i18n-ignore
            NdKv(tr("Kanala u izvoru"), s.channels.takeIf { it >= 0 }?.toString())
            NdKv(tr("Zadnje učitano"), s.at.takeIf { it > 0 }?.let { ndWhen(it) })
            NdKv(tr("Stanje"), when { s.error != null -> tr("ne radi"); !s.on -> tr("isključen"); else -> tr("radi") }, tag = if (s.error != null) Nd.Red else if (s.on) Nd.Green else Nd.Dim)
            NdSwitch(tr("Uključen"), s.on) { EpgSources.update(s.copy(on = it)); Repo.clear() }
            NdPick(tr("Pomjeri gore"), null, R.drawable.lc_arrow_up) { if (i > 0) EpgSources.move(s, -1) }
            NdPick(tr("Pomjeri dolje"), null, R.drawable.lc_arrow_down) { if (i in 0 until list.lastIndex) EpgSources.move(s, 1) }
            NdPick(tr("Uredi"), null, R.drawable.lc_pencil) { edit = true }
        }
    }
    if (ask) NdActionMenu(trf("Ukloniti %s?", s.name), listOf(
        NdAction(R.drawable.lc_x, tr("Odustani")) { ask = false },
        NdAction(R.drawable.lc_trash_2, tr("Ukloni izvor")) { EpgSources.delete(s); Repo.clear(); ask = false; onBack() },
    ), focus = 0) { ask = false }
    if (edit) EpgForm(s, null, onDismiss = { edit = false }) { n, v, sh, ev, d ->
        edit = false
        val changed = v != s.url
        val e = s.copy(url = v, name = n.ifBlank { EpgSources.nameOf(v) }, shift = sh, every = ev, def = d,
            channels = if (changed) -1 else s.channels, error = if (changed) null else s.error)
        EpgSources.update(e); Repo.clear(); if (changed) scope.launch { EpgSources.refresh(e); Repo.clear() }
    }
}

/** an EPG link typed on the phone: the phone form's EPG (or link) field becomes a new source; nothing else is used */
@Composable
private fun NdEpgPhone(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf<String?>(null) }
    var got by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        url = PhoneLink.start { d ->
            val u = d.epg.ifBlank { d.url }.trim()
            if (u.isNotBlank()) { val s = EpgSources.add(u, null); scope.launch { try { EpgSources.refresh(s) } catch (_: Exception) {}; Repo.clear() }; got = true }
        }
        onDispose { PhoneLink.stop() }
    }
    val qr = remember(url) { url?.let { PhoneLink.qr(it) }?.asImageBitmap() }
    Popup("Link s telefona", onDismiss = onDismiss) {
        when {
            got -> T("✓ Primljeno s telefona", 16.sp, C.Green, FontWeight.SemiBold)
            qr == null -> T("QR kod nije dostupan bez kućne mreže.", 14.sp, C.Soft, maxLines = 2)
            else -> {
                Image(qr, null, Modifier.size(220.dp).background(Color.White).padding(6.dp))
                T("Skeniraj QR, upiši EPG link (XMLTV) na telefonu i pošalji na TV.", 14.sp, C.Soft, maxLines = 3)
            }
        }
        OptionRow("Zatvori", R.drawable.lc_x) { onDismiss() }
    }
}

/** guide channels of every EPG source of the playlist, with the source's name */
private class GHit(val g: GuideChannels.G, val src: String, val url: String, val pct: Int)

@Composable
private fun NdEpgFind(p: Playlist, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var ch by remember { mutableStateOf<Channel?>(null) }
    var q by remember { mutableStateOf("") }
    val chans by produceState<List<Channel>?>(null, p.id) { value = try { Repo.allChannels(p) } catch (_: Throwable) { emptyList() } }
    val fr = remember { FocusRequester() }
    LaunchedEffect(ch) { fr.tryFocus() }
    val c = ch
    androidx.activity.compose.BackHandler(enabled = c != null) { ch = null; q = "" }
    if (c == null) {
        NdCard(tr("Program za kanal") + " · " + tr("izaberi kanal"), pad = 14.dp) {
            Field("Traži kanal", q, { q = it }, Modifier.fillMaxWidth().focusRequester(fr))
            val l = chans
            when {
                l == null -> NdEmpty(tr("Učitavam kanale…"))
                else -> {
                    val words = q.lowercase().split(' ').filter { it.isNotBlank() }
                    val hits = l.filter { h -> words.all { w -> h.name.lowercase().contains(w) } }.take(12)
                    if (hits.isEmpty()) NdEmpty(tr("Nema rezultata!"))
                    hits.forEach { h -> NdRow(h.name, R.drawable.lc_tv, height = 42.dp, value = EpgMap.of(p.id, h.url)?.let { "✓ $it" }) { ch = h; q = "" } }  // i18n-ignore
                }
            }
        }
        return
    }
    // the guides: the provider's own and every EPG source of this playlist (their channel lists, kept on the box for a day)
    val guides by produceState<List<Triple<String, String, List<GuideChannels.G>>>?>(null, p.id) {
        val srcs = (if (p.type == SourceType.XTREAM && EpgSources.providerOn(p.id)) listOf(tr("provajder") to Xtream(p).xmltvUrl()) else emptyList()) +
            EpgSources.srcs(p.id).map { it.name to it.url }
        value = srcs.distinctBy { it.second }.map { (n, u) -> Triple(n, u, try { GuideChannels.of(ctx, u) } catch (_: Throwable) { emptyList() }) }
    }
    var query by remember(c) { mutableStateOf(c.name.replace(Regex("^[A-Z]{2,3}\\s*[|:]\\s*"), "").replace(Regex("(?i)\\b(fhd|uhd|hd|sd|4k|raw|vip)\\b"), "").trim()) }
    var sel by remember(c) { mutableStateOf<GHit?>(null) }
    val cur = EpgMap.of(p.id, c.url)
    val hits = remember(guides, query) {
        val words = query.lowercase().split(' ').filter { it.isNotBlank() }
        guides?.flatMap { (n, u, l) -> l.filter { g -> words.all { w -> g.name.lowercase().contains(w) || g.id.lowercase().contains(w) } }
            .map { g -> GHit(g, n, u, EpgMatch.score(query.ifBlank { c.name }, g.name)) } }?.sortedByDescending { it.pct }?.take(10)
    }
    NdCardRow {
        NdCard(null, Modifier.weight(1.1f), pad = 14.dp) {
            T(tr("Program za kanal").uppercase(), 12.sp, Nd.Dim, FontWeight.SemiBold)
            NdCutText(c.name, 22f, Nd.Text, FontWeight.Bold)
            T(cur?.let { trf("Sada: %s", it) } ?: tr("Trenutno: nema ručno dodijeljenog programa"), 13.sp, Nd.Dim, maxLines = 1)
            Field("Traži u vodiču", query, { query = it }, Modifier.fillMaxWidth().focusRequester(fr))
            T(tr("Traži u svim EPG izvorima · rezultati dok pišeš"), 12.sp, Nd.Dim)
            when {
                guides == null -> NdEmpty(tr("Učitavam listu kanala iz vodiča…"))
                hits.isNullOrEmpty() -> NdEmpty(tr("Nema rezultata!"))
                else -> {
                    T(trf("Pronađeno · %s", hits.size).uppercase(), 12.sp, Nd.Dim, FontWeight.SemiBold)
                    hits.forEach { h -> NdRow(h.g.name, height = 42.dp, value = h.src + " · " + h.pct + " %", valueColor = if (h.pct >= 90) Nd.Green else Nd.Dim,  // i18n-ignore
                        onFocus = { sel = h }) { sel = h } }
                }
            }
        }
        val h = sel
        NdCard(tr("Provjeri prije dodjele") + (h?.let { " · " + it.g.name } ?: ""), Modifier.weight(1f), pad = 14.dp) {
            if (h == null) NdEmpty(tr("Izaberi rezultat lijevo."))
            else {
                val prog by produceState<List<EpgItem>?>(null, h.g.id, h.url) {
                    value = withContext(Dispatchers.IO) { GuideDb.items(if (h.url == (if (p.type == SourceType.XTREAM) Xtream(p).xmltvUrl() else "")) GuideDb.srcOf(p) else GuideDb.srcOf(h.url), h.g.id, 5) }
                }
                val l = prog
                when {
                    l == null -> NdEmpty(tr("Učitavam…"))
                    l.isEmpty() -> NdEmpty(tr("Ovaj vodič još nema program ovog kanala na boxu. Poslije dodjele se učita pri sljedećem osvježavanju."))
                    else -> l.forEach { it2 ->
                        val now = System.currentTimeMillis()
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            T(java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it2.start)), 14.sp, Nd.Text, FontWeight.SemiBold)  // i18n-ignore
                            T(it2.title, 14.sp, Nd.Text, maxLines = 1, modifier = Modifier.weight(1f))
                            if (now in it2.start until it2.end) NdTag(tr("SADA"), Nd.Red)
                        }
                    }
                }
                T(tr("Poklapa li se s onim što kanal sada prikazuje? Ako da — dodijeli."), 12.sp, Nd.Dim, maxLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NdBtn(tr("Dodijeli ovom kanalu"), R.drawable.lc_check, primary = true) {
                        EpgMap.set(p.id, c.url, h.g.id); GuideSync.later(ctx, force = true)
                        Nd.say(c.name + " → " + h.g.name) { EpgMap.set(p.id, c.url, cur) }; onBack() }  // i18n-ignore
                    if (cur != null) NdBtn(tr("Ukloni program")) { EpgMap.set(p.id, c.url, null); Nd.say(tr("Uklonjeno")); onBack() }
                }
            }
        }
    }
}
