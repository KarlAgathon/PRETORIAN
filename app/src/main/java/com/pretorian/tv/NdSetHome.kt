package com.pretorian.tv

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * NEW DAWN Settings › Početna i mreža (approved set_home): POČETNA · MREŽA. Start, Home menu order and visibility,
 * background work; the network as it is now. The speed test runs only on OK (never by itself, never during playback);
 * the server check is one login request of the active playlist, never a stream. The VPN is never switched from here.
 */

@Composable
fun NdHomePreview() {
    val ctx = LocalContext.current
    NdCardRow {
        NdCard(tr("Kad se box upali"), Modifier.weight(1f)) {
            NdBig(tr(listOf("Početna", "TV", "Filmovi", "Serije", "Sports Center", "Zadnji kanal")[General.start.coerceIn(0, 5)]), size = 20)
            T(tr(if (General.boot) "Pokreni s boxom" else "ručno pokretanje"), 13.sp, Nd.Dim)
        }
        NdCard(tr("Mreža sada"), Modifier.weight(1f)) {
            NdBig(remember { Traffic.network(ctx) }, size = 20)
            val vpnOn = remember { Traffic.vpnOn(ctx) }
            val vpnLbl = "VPN · "  // i18n-ignore
            T(vpnLbl + tr(if (vpnOn) "uključen" else "isključen"), 13.sp, Nd.Dim)
        }
    }
}

@Composable
fun NdHomeTab(tab: Int, ctl: NdSetCtl) {
    var rev by remember { mutableIntStateOf(0) }
    if (tab == 0) NdStartTab(ctl, rev) { rev++ } else NdNetTab(ctl, rev) { rev++ }
}

@Composable
private fun NdStartTab(ctl: NdSetCtl, rev: Int, changed: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val r0 = rev
    @Suppress("UNUSED_VARIABLE") val hr = NdHomeItems.rev
    var pick by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf<String?>(null) }
    val starts = listOf("Početna", "TV", "Filmovi", "Serije", "Sports Center", "Zadnji kanal")
    val names = mapOf("search" to "Pretraga", "tv" to "TV", "movies" to "Filmovi", "series" to "Serije", "sport" to "Sport", "settings" to "Postavke")
    NdCardRow {
        NdCard(tr("Kad se box upali"), Modifier.weight(1f), pad = 10.dp) {
            NdSwitch(tr("Pokreni s boxom"), General.boot, tr("Aplikacija se otvori kad se box upali")) { Prefs.put("gen_boot", it); changed() }
            NdPick(tr("Otvori na"), tr(starts[General.start.coerceIn(0, 5)])) { pick = "start" }
            NdSwitch(tr("Potvrdi izlaz"), General.confirmExit, tr("Nazad na Početnoj prvo pita")) { Prefs.put("gen_exit", it); changed() }
        }
        NdCard(tr("Početni meni · OK sakrij · drži OK pomjeri"), Modifier.weight(1f), pad = 10.dp) {
            NdHomeItems.order().forEach { k ->
                val fixed = k == "tv" || k == "settings"
                val hidden = NdHomeItems.hidden(k)
                NdRow(tr(names[k] ?: k), height = 42.dp, onLong = { menu = k },
                    trailing = { NdTag(tr(when { fixed -> "uvijek"; hidden -> "sakriven"; else -> "vidi se" }), if (hidden) Nd.Red else Nd.Green) }) {
                    if (!fixed) { NdHomeItems.setHidden(k, !hidden); changed() } }
            }
        }
    }
    NdCardRow {
        NdCard(tr("Rad u pozadini"), Modifier.weight(1f), pad = 10.dp) {
            NdPick(tr("Osvježi liste i EPG"), tr(AutoRefresh.OPTIONS[AutoRefresh.mode])) { pick = "auto" }
            NdSwitch(tr("Nove epizode serija koje gledaš"), Prefs.bool("bg_episodes", true), trf("svakih %s", everyStr(General.episodesEvery * 60))) { Prefs.put("bg_episodes", it); changed() }
        }
        NdCard(tr("Više"), Modifier.weight(1f), pad = 10.dp) {
            NdLink(tr("Štednja resursa i ostalo"), tr("slike, vodič, pretraga, rezultati utakmica, User-Agent, udpxy"), R.drawable.lc_settings) { ctl.push("general") }
        }
    }
    when (pick) {
        "start" -> NdChoice(tr("Otvori na"), starts, General.start, { pick = null }) { Prefs.put("start_screen", it.toLong()); pick = null; changed() }
        "auto" -> NdChoice(tr("Osvježi liste i EPG"), AutoRefresh.OPTIONS, AutoRefresh.mode, { pick = null }) { Prefs.put("auto_refresh", it.toLong()); pick = null; changed() }
    }
    menu?.let { k ->
        val o = NdHomeItems.order(); val i = o.indexOf(k)
        NdActionMenu(tr(names[k] ?: k), listOf(
            NdAction(R.drawable.lc_arrow_up, tr("Pomjeri gore"), enabled = i > 0) { NdHomeItems.move(k, -1); changed() },
            NdAction(R.drawable.lc_arrow_down, tr("Pomjeri dolje"), enabled = i in 0 until o.lastIndex) { NdHomeItems.move(k, 1); changed() },
        ), focus = 0) { menu = null }
    }
}

@Composable
private fun NdNetTab(ctl: NdSetCtl, rev: Int, changed: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val r0 = rev
    var testing by remember { mutableStateOf(false) }
    var srvMs by remember { mutableStateOf<Long?>(null) }
    var srvErr by remember { mutableStateOf(false) }
    var srvBusy by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<String?>(null) }
    val net = remember(rev) { Traffic.network(ctx) }
    val vpn = remember(rev) { Traffic.vpnOn(ctx) }
    val ip = remember(rev) { PhoneLink.lanIp() }
    val online = net != tr("Nema mreže")
    NdCardRow {
        NdCard(tr("Mreža sada"), Modifier.weight(1.2f), pad = 14.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                NdBig(net, size = 30); NdTag(tr(if (online) "povezano" else "nije povezano"), if (online) Nd.Green else Nd.Red)
            }
            NdKv(tr("Brzina (zadnje mjerenje)"), Prefs.long("net_mbps").takeIf { it > 0 }?.let { "$it Mbit/s · " + ndAgo(Prefs.long("net_test_at")) })  // i18n-ignore
            NdKv(tr("Odziv servera liste"), when { srvBusy -> tr("Provjeravam…"); srvErr -> tr("ne odgovara"); else -> srvMs?.let { "$it ms" } })  // i18n-ignore
            NdKv("VPN", tr(if (vpn) "uključen" else "isključen"), tag = if (vpn) Nd.Green else Nd.Dim)  // i18n-ignore
            NdKv(tr("Lokalna IP"), ip)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                NdBtn(tr(if (testing) "Mjerim…" else "Testiraj brzinu"), R.drawable.lc_gauge2, primary = true) {
                    if (testing) return@NdBtn
                    testing = true
                    scope.launch {
                        val r = NetInfo.measure()
                        if (r != null) { Prefs.put("net_mbps", r.first); Prefs.put("net_test_at", System.currentTimeMillis()) } else Nd.say(tr("Mjerenje nije uspjelo"))
                        testing = false; changed()
                    }
                }
                NdBtn(tr("Provjeri server liste"), R.drawable.lc_server) {
                    val p = Store.active(ctx) ?: return@NdBtn
                    if (srvBusy) return@NdBtn
                    srvBusy = true; srvErr = false
                    // one login request (never a stream), timed
                    scope.launch {
                        val t0 = System.currentTimeMillis()
                        try { Repo.test(p); srvMs = System.currentTimeMillis() - t0 } catch (_: Exception) { srvErr = true; srvMs = null }
                        srvBusy = false
                    }
                }
            }
        }
        NdCard(tr("Kad VPN padne"), Modifier.weight(1f), focusable = true) {
            val drops = remember(rev) { Traffic.drops() }
            val week = drops.count { System.currentTimeMillis() - it < 7 * 86_400_000L }
            NdKv(tr("Padovi VPN-a · 7 dana"), week.toString())
            NdKv(tr("Zadnji pad"), drops.firstOrNull()?.let { ndWhen(it) })
            T(tr("Aplikacija samo bilježi kad VPN padne. VPN aplikacija se nikad ne gasi iz ove aplikacije."), 13.sp, Nd.Soft, maxLines = 3)
        }
    }
    NdCardRow {
        NdCard(tr("Napredno"), Modifier.weight(1f), pad = 10.dp) {
            NdPick("User-Agent", Prefs.str("net_ua").ifBlank { tr("zadani") }) { edit = "net_ua" }  // i18n-ignore
            NdPick(tr("UDP proxy (udpxy)"), Prefs.str("net_udpxy").ifBlank { tr("isključen") }) { edit = "net_udpxy" }
        }
        NdCard(tr("Telefon"), Modifier.weight(1f), focusable = true) {
            T(tr("Slanje s telefona (QR) radi samo u kućnoj mreži."), 13.sp, Nd.Soft, maxLines = 3)
        }
    }
    edit?.let { k ->
        TextDialog(if (k == "net_ua") "User-Agent" else "UDP proxy (udpxy)", if (k == "net_ua") "npr. VLC/3.0.20 LibVLC/3.0.20" else "adresa:port", Prefs.str(k),  // i18n-ignore
            onDismiss = { edit = null }) { v -> Prefs.put(k, v.trim()); edit = null; changed() }
    }
    @Suppress("UNUSED_VARIABLE") val c = ctl
}
