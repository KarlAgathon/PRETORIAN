package com.pretorian.tv

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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

/**
 * NEW DAWN Settings › Playliste i EPG › GRUPE I KANALI (approved set_grp1/2/3). TV groups of the active playlist:
 * OK opens the group's channels, long OK: Pomjeri · Sakrij · Zaključaj PIN-om · Preimenuj · Obriši (own groups).
 * Pomjeri: the row shivers, ▲▼ move it, OK leaves it there, Back puts it back. Channels: search in every group,
 * OK marks with a check, then move to a group, add to favourites, hide or lock them all at once.
 * Everything goes through the same per-playlist overrides (Ovr) as the old editor, which stays reachable for films and series.
 */
private object NdGrpMem { var view by mutableIntStateOf(0); var group by mutableStateOf<String?>(null) }

@Composable
fun NdGroupsTab(ctl: NdSetCtl) {
    val ctx = LocalContext.current
    val p = remember { Store.active(ctx) }
    if (p == null) { NdCard(tr("Grupe i kanali")) { NdEmpty(tr("Nema aktivne playliste")) }; return }
    val ovr = remember(p.id) { Ovr(ctx, p.id) }
    var rev by remember { mutableIntStateOf(0) }
    val changed = remember { booleanArrayOf(false) }
    DisposableEffect(Unit) { onDispose { if (changed[0]) ctl.nav.playlistsChanged() } }
    fun done() { rev++; changed[0] = true }
    val gSt by load("ndg", p.id, rev, keep = true) { ovr.groups("live", Repo.liveGroups(p), all = true) }
    val groups = (gSt as? Load.Ok)?.value ?: emptyList()
    val chSt by load("ndc", p.id) { try { Repo.allChannels(p) } catch (_: Throwable) { emptyList() } }
    val all = (chSt as? Load.Ok)?.value
    val counts = remember(all) { all?.groupingBy { it.group }?.eachCount() ?: emptyMap() }
    var pinThen by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun locked(run: () -> Unit) { if (!Lock.hasPin()) pinThen = run else run() }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(tr("Grupe"), tr("Kanali · traži u svim grupama")).forEachIndexed { i, l ->
            val on = NdGrpMem.view == i
            Focusable(onClick = { NdGrpMem.view = i; if (i == 1) NdGrpMem.group = null }, shape = Rnd(8.dp), zoom = 1f, normal = if (on) Color(0x405E8FD8) else Color.Transparent,
                focused = Color(0x33FFFFFF), focusBorderColor = Color.White, modifier = Modifier.height(34.dp)) { _ ->
                T(l, 14.sp, if (on) Nd.Text else Nd.Soft, if (on) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.align(Alignment.Center).padding(horizontal = 12.dp))
            }
        }
    }
    if (NdGrpMem.view == 0) NdGroupList(p, ovr, groups, counts, gSt is Load.Loading, ::done, ::locked) { PlEdit.id = null; ctl.push("groups") }
    else NdChannelPick(p, ovr, groups, all, ::done, ::locked)
    pinThen?.let { run -> PinSetupDialog(onDismiss = { pinThen = null }) { run(); pinThen = null } }
}

@Composable
private fun NdGroupList(p: Playlist, ovr: Ovr, groups: List<Category>, counts: Map<String, Int>, loading: Boolean, done: () -> Unit, locked: (() -> Unit) -> Unit, onOld: () -> Unit) {
    var focusG by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf<Category?>(null) }
    var rename by remember { mutableStateOf<Category?>(null) }
    var delAsk by remember { mutableStateOf<Category?>(null) }
    var newGroup by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<String?>(null) }
    var order by remember { mutableStateOf<List<String>>(emptyList()) }
    val frs = remember { HashMap<String, FocusRequester>() }
    fun fr(id: String) = frs.getOrPut(id) { FocusRequester() }
    androidx.activity.compose.BackHandler(enabled = moving != null) { moving = null; order = emptyList() }
    val shown = if (moving != null) order.mapNotNull { id -> groups.firstOrNull { it.id == id } } else groups
    LaunchedEffect(order, moving) { moving?.let { fr(it).tryFocus() } }
    NdCardRow {
        NdCard(tr("Grupe") + " · " + p.name + " · " + tr("drži OK za opcije"), Modifier.weight(1.2f), pad = 10.dp) {
            if (loading && groups.isEmpty()) NdEmpty(tr("Učitavam…"))
            shown.forEach { g ->
                key(g.id) {
                    val hidden = ovr.hiddenNow("live", g); val lk = ovr.isLocked("live", g.id)
                    val mv = moving == g.id
                    NdRow(g.name, R.drawable.lc_layers, height = 42.dp, focusRequester = fr(g.id),
                        value = (counts[g.id] ?: 0).takeIf { it > 0 }?.toString(),
                        trailing = {
                            if (lk) NdTag(tr("zaključana"), Nd.Yellow)
                            if (hidden) NdTag(tr("skrivena"), Nd.Red)
                        },
                        onFocus = { focusG = g.id },
                        onLong = if (moving == null) ({ menu = g }) else null,
                        modifier = (if (mv) Modifier.shiver().then(Modifier.ndGlass(true, 10.dp)) else Modifier).onPreviewKeyEvent { e ->
                            if (!mv) return@onPreviewKeyEvent false
                            val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                            when {
                                e.key == Key.DirectionUp || e.key == Key.DirectionDown -> {
                                    if (e.type == KeyEventType.KeyDown) {
                                        val i = order.indexOf(g.id); val j = i + if (e.key == Key.DirectionUp) -1 else 1
                                        if (i >= 0 && j in order.indices) order = order.toMutableList().also { l -> l.add(j, l.removeAt(i)) }
                                    }
                                    true
                                }
                                ok -> { if (e.type == KeyEventType.KeyUp) { ovr.setGroupOrder("live", order); moving = null; order = emptyList(); done(); Nd.say(tr("Spremljeno")) }; true }
                                e.key == Key.DirectionLeft || e.key == Key.DirectionRight -> true
                                else -> false
                            }
                        }) { if (moving == null) { NdGrpMem.group = g.id; NdGrpMem.view = 1 } }
                }
            }
            NdLink(tr("Nova grupa"), tr("tvoja grupa, u nju premjestiš kanale"), R.drawable.lc_plus) { newGroup = true }
        }
        val g = groups.firstOrNull { it.id == (moving ?: focusG) }
        NdCard(if (moving != null) tr("Pomjeranje") else (g?.name ?: tr("Grupe")), Modifier.weight(1f), focusable = moving == null) {
            if (moving != null && g != null) {
                NdCutText(g.name, 24f, Nd.Text, FontWeight.Bold)
                T(tr("Grupa se blago trese — znači da je u tvojoj ruci."), 14.sp, Nd.Soft, maxLines = 2)
                T(tr("▲ ▼ pomjeri gore / dole"), 14.sp, Nd.Text); T(tr("OK — ostavi je tu (bez pitanja)"), 14.sp, Nd.Text); T(tr("Nazad — vrati gdje je bila"), 14.sp, Nd.Text)
            } else if (g != null) {
                T(trf("%s kanala · OK otvara kanale grupe · drži OK za opcije", counts[g.id] ?: 0), 14.sp, Nd.Soft, maxLines = 3)
                NdLink(tr("Filmovi i serije"), tr("Redoslijed, sakrivanje i zaključavanje"), R.drawable.lc_film) { onOld() }
            } else NdEmpty(tr("Izaberi grupu lijevo."))
        }
    }
    menu?.let { g ->
        val hidden = ovr.hiddenNow("live", g); val lk = ovr.isLocked("live", g.id)
        NdActionMenu(g.name, listOf(
            NdAction(R.drawable.lc_grip_vertical, tr("Pomjeri")) { order = groups.map { it.id }; moving = g.id },
            NdAction(if (hidden) R.drawable.lc_eye else R.drawable.lc_eye_off, tr(if (hidden) "Prikaži" else "Sakrij")) { ovr.setHidden("live", listOf(g.id), !hidden); done() },
            NdAction(if (lk) R.drawable.lc_lock_open else R.drawable.lc_lock, tr(if (lk) "Otključaj" else "Zaključaj PIN-om")) { locked { ovr.toggleLocked("live", g.id); done() } },
            NdAction(R.drawable.lc_pencil, tr("Preimenuj")) { rename = g },
            NdAction(R.drawable.lc_trash_2, tr("Obriši"), enabled = g.id.startsWith("my_")) { delAsk = g },
        ), focus = 0) { menu = null }
    }
    rename?.let { g -> TextDialog("Preimenuj", "Novo ime", g.name, onDismiss = { rename = null }) { v -> if (v.isNotBlank()) { ovr.renameGroup("live", g.id, v); done() }; rename = null } }
    if (newGroup) TextDialog("Nova grupa", "Ime grupe", onDismiss = { newGroup = false }) { v -> if (v.isNotBlank()) { ovr.addGroup(v); done() }; newGroup = false }
    delAsk?.let { g ->
        NdActionMenu(trf("Obrisati grupu %s?", g.name), listOf(
            NdAction(R.drawable.lc_x, tr("Odustani")) { delAsk = null },
            NdAction(R.drawable.lc_trash_2, tr("Obriši")) { ovr.deleteGroup(g.id); delAsk = null; done(); Nd.say(tr("Obrisano")) },
        ), focus = 0) { delAsk = null }
    }
}

@Composable
private fun NdChannelPick(p: Playlist, ovr: Ovr, groups: List<Category>, all: List<Channel>?, done: () -> Unit, locked: (() -> Unit) -> Unit) {
    val ctx = LocalContext.current
    var q by remember { mutableStateOf("") }
    val picked = remember { mutableStateListOf<String>() }
    var moveMenu by remember { mutableStateOf(false) }
    val gid = NdGrpMem.group
    val names = remember(groups) { groups.associate { it.id to it.name } }
    val inGroup by load("ndgc", p.id, gid) {
        val g = gid ?: return@load null
        if (g.startsWith("my_")) ovr.channels(g, emptyList(), all = true) else ovr.channels(g, try { Repo.channels(p, g) } catch (_: Throwable) { emptyList() }, all = true)
    }
    val words = q.lowercase().split(' ', ',').filter { it.isNotBlank() }
    val base: List<Channel>? = if (gid != null) (inGroup as? Load.Ok)?.value else all
    val hits = base?.filter { c -> words.all { w -> c.name.lowercase().contains(w) } }?.take(if (gid != null) 300 else 60)
    val sel = all.orEmpty().filter { it.url in picked } + (base.orEmpty().filter { it.url in picked && all.orEmpty().none { a -> a.url == it.url } })
    val fr = remember { FocusRequester() }
    NdCardRow {
        NdCard((if (gid != null) tr("Kanali") + " · " + (names[gid] ?: "") else tr("Kanali · traži u svim grupama")), Modifier.weight(1.2f), pad = 10.dp) {
            Field("Traži kanal", q, { q = it }, Modifier.fillMaxWidth().focusRequester(fr))
            T(trf("%s pronađeno · OK označi · drži OK opcije", hits?.size ?: 0), 12.sp, Nd.Dim)
            if (hits == null) NdEmpty(tr("Učitavam kanale…"))
            else if (hits.isEmpty()) NdEmpty(tr("Nema rezultata!"))
            hits?.forEach { c ->
                key(c.url) {
                    val on = c.url in picked
                    NdRow(ovr.chName(c), height = 42.dp, lead = { NdCheck(on) },
                        value = if (gid == null) names[c.group] ?: "" else null,
                        trailing = {
                            if (ovr.isChLocked(c)) NdTag(tr("zaključan"), Nd.Yellow)
                            if (ovr.isChHidden(c)) NdTag(tr("skriven"), Nd.Red)
                        },
                        onLong = { if (c.url !in picked) picked.add(c.url); moveMenu = false }) { if (on) picked.remove(c.url) else picked.add(c.url) }
                }
            }
        }
        NdCard(null, Modifier.weight(1f), pad = 14.dp) {
            T(trf("Označeno · %s kanala", picked.size).uppercase(), 12.sp, Nd.Dim, FontWeight.SemiBold)
            T(tr("Šta s njima?"), 24.sp, Nd.Text, FontWeight.Bold)
            val none = picked.isEmpty()
            val allHidden = sel.isNotEmpty() && sel.all { ovr.isChHidden(it) }
            val allLocked = sel.isNotEmpty() && sel.all { ovr.isChLocked(it) }
            NdRow(tr("Premjesti u grupu") + " ›", R.drawable.lc_layers, dim = none, height = 46.dp) { if (!none) moveMenu = true }  // i18n-ignore
            NdRow(tr("Dodaj u favorite"), R.drawable.lc_star, dim = none, height = 46.dp) {
                if (none) return@NdRow
                val id = Favs.mainId(ctx)
                sel.forEach { c -> if (!Favs.contains(id, c)) Favs.toggle(id, c) }
                Nd.say(trf("Dodano u favorite: %s", sel.size)); done()
            }
            NdRow(tr(if (allHidden) "Prikaži" else "Sakrij"), if (allHidden) R.drawable.lc_eye else R.drawable.lc_eye_off, dim = none, height = 46.dp) {
                if (none) return@NdRow
                sel.forEach { c -> if (ovr.isChHidden(c) == allHidden) ovr.toggleChHidden(c) }; done()
            }
            NdRow(tr(if (allLocked) "Otključaj" else "Zaključaj PIN-om"), if (allLocked) R.drawable.lc_lock_open else R.drawable.lc_lock, dim = none, height = 46.dp) {
                if (none) return@NdRow
                locked { sel.forEach { c -> if (ovr.isChLocked(c) == allLocked) ovr.toggleChLocked(c) }; done() }
            }
            NdRow(tr("Poništi oznake"), R.drawable.lc_x, dim = none, height = 46.dp) { picked.clear() }
            T(tr("Premjesti = nestaju iz stare grupe i pojave se u izabranoj."), 12.sp, Nd.Dim, maxLines = 2)
        }
    }
    if (moveMenu) NdActionMenu(tr("Premjesti u grupu"), groups.map { g -> NdAction(R.drawable.lc_layers, g.name) {
        sel.forEach { c -> ovr.moveChannelTo(c, g.id) }; Nd.say(trf("Premješteno: %s", sel.size)); picked.clear(); done() } }) { moveMenu = false }
}
