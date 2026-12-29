package com.pretorian.tv

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * NEW DAWN Sistem › Statistika korištenja (approved). Only what Android really tells this app:
 * the app's own downloaded / uploaded bytes (TrafficStats of this app), split by "VPN on / off" at the time,
 * the highest speed seen over 10 s, and when the VPN dropped. No MAC address (Android gives none), no speed test.
 */
object Traffic {
    private var lastRx = -1L; private var lastTx = -1L; private var lastAt = 0L
    private var lastVpn: Boolean? = null
    private fun dayKey(t: Long = System.currentTimeMillis()) = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date(t))  // i18n-ignore
    private fun root(): JSONObject = try { JSONObject(Prefs.str("traffic", "{}")) } catch (_: Exception) { JSONObject() }

    /** called about every 10 s while the app runs */
    fun sample(ctx: Context) {
        val uid = android.os.Process.myUid()
        val rx = android.net.TrafficStats.getUidRxBytes(uid); val tx = android.net.TrafficStats.getUidTxBytes(uid)
        if (rx < 0 || tx < 0) return   // not supported on this box
        val now = android.os.SystemClock.elapsedRealtime()
        val vpn = vpnOn(ctx)
        if (lastRx >= 0 && rx >= lastRx && tx >= lastTx) {
            val dRx = rx - lastRx; val dTx = tx - lastTx; val dt = (now - lastAt).coerceAtLeast(1)
            val r = root(); val k = dayKey()
            val d = r.optJSONObject(k) ?: JSONObject().also { r.put(k, it) }
            fun inc(n: String, v: Long) = d.put(n, d.optLong(n) + v)
            inc("rx", dRx); inc("tx", dTx)
            if (vpn) { inc("rxV", dRx); inc("txV", dTx) }
            val bps = dRx * 8 * 1000 / dt
            if (bps > d.optLong("max")) d.put("max", bps)
            if (lastVpn == true && !vpn) {
                val a = r.optJSONArray("drops") ?: JSONArray().also { r.put("drops", it) }
                a.put(System.currentTimeMillis()); while (a.length() > 30) a.remove(0)
            }
            // keep one year
            val cut = dayKey(System.currentTimeMillis() - 366L * 86_400_000L)
            r.keys().asSequence().filter { it.length == 8 && it < cut }.toList().forEach { r.remove(it) }
            Prefs.put("traffic", r.toString())
        }
        lastRx = rx; lastTx = tx; lastAt = now; lastVpn = vpn
    }

    fun vpnOn(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true
    } catch (_: Exception) { false }

    fun network(ctx: Context): String = try {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val c = cm.getNetworkCapabilities(cm.activeNetwork)
        when {
            c == null -> tr("Nema mreže")
            c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> tr("Kabl (Ethernet)")
            c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"  // i18n-ignore
            else -> tr("Druga mreža")
        }
    } catch (_: Exception) { tr("Nepoznato") }

    /** the VPN tunnel's own address, when a VPN is on */
    fun vpnIp(): String? = try {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && Regex("^(tun|ppp|wg|ipsec|tap|nordlynx|vpn)").containsMatchIn(it.name) }  // i18n-ignore
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it is java.net.Inet4Address }?.hostAddress
    } catch (_: Exception) { null }

    data class Sum(val rx: Long, val tx: Long, val rxV: Long, val txV: Long, val max: Long)
    fun sum(period: Int): Sum {
        val r = root(); val n = when (period) { 0 -> 1; 1 -> 7; 2 -> 30; else -> 365 }
        val cut = dayKey(System.currentTimeMillis() - (n - 1) * 86_400_000L)
        val days = r.keys().asSequence().filter { it.length == 8 && it >= cut }.mapNotNull { r.optJSONObject(it) }.toList()
        return Sum(days.sumOf { it.optLong("rx") }, days.sumOf { it.optLong("tx") }, days.sumOf { it.optLong("rxV") }, days.sumOf { it.optLong("txV") },
            days.maxOfOrNull { it.optLong("max") } ?: 0L)
    }
    fun drops(): List<Long> = root().optJSONArray("drops")?.let { a -> (0 until a.length()).map { a.optLong(it) } }?.reversed() ?: emptyList()
    fun reset() = Prefs.put("traffic", "{}")
}

private fun mbit(bps: Long) = if (bps <= 0) "—" else String.format(java.util.Locale.US, "%.1f Mbit/s", bps / 1_000_000.0)  // i18n-ignore

@Composable
fun NdUsagePage() {
    val ctx = LocalContext.current
    var period by remember { mutableIntStateOf(1) }
    var rev by remember { mutableIntStateOf(0) }
    var publicIp by remember { mutableStateOf<String?>(null) }
    var askIp by remember { mutableStateOf(false) }
    LaunchedEffect(askIp) {
        if (!askIp) return@LaunchedEffect
        // asks ONE service only, only after OK; nothing else is sent
        publicIp = withContext(Dispatchers.IO) { try {
            val c = java.net.URL("https://api.ipify.org").openConnection() as java.net.HttpURLConnection  // i18n-ignore
            c.connectTimeout = 6000; c.readTimeout = 6000
            c.inputStream.bufferedReader().use { it.readText().trim().take(45) }
        } catch (_: Exception) { tr("Nije dostupno") } }
        askIp = false
    }
    val periods = listOf("Danas", "7 dana", "30 dana", "Godina")
    key(rev, period) {
        val u_tv = Stats.sum("tv", period); val u_mov = Stats.sum("mov", period); val u_ser = Stats.sum("ser", period)  // i18n-ignore
        val u_b_tv = Stats.sum("b_tv", period); val u_b_mov = Stats.sum("b_mov", period); val u_b_ser = Stats.sum("b_ser", period)  // i18n-ignore
        val u_stall = Stats.sum("stall", period); val u_rec = Stats.sum("rec", period)  // i18n-ignore
        SetPage("Statistika korištenja") {
            SetDrop("Period", null, periods, period) { period = it }
            SetSection("Gledanje")
            SetRow("TV kanali", null, fmtDur(u_tv), arrow = "") {}
            SetRow("Filmovi", null, fmtDur(u_mov), arrow = "") {}
            SetRow("Serije", null, fmtDur(u_ser), arrow = "") {}
            Stats.topChannel(period)?.let { SetRow("Najduže gledan kanal", null, it, arrow = "") {} }
            SetSection("Promet aplikacije")
            val t = Traffic.sum(period)
            SetRow("Preuzeto", tr("sve što je ova aplikacija primila"), fmtGb(t.rx), arrow = "") {}
            SetRow("Poslano", tr("samo količina · brzina slanja se ne mjeri"), fmtGb(t.tx), arrow = "") {}
            SetRow("Najveća brzina", tr("najveće preuzimanje u 10 sekundi"), mbit(t.max), arrow = "") {}
            SetRow("TV · Filmovi · Serije", null, listOf(fmtGb(u_b_tv), fmtGb(u_b_mov), fmtGb(u_b_ser)).joinToString(" · "), arrow = "") {}
            SetRow("Ostalo (EPG, slike, ažuriranja)", null, fmtGb((t.rx - u_b_tv - u_b_mov - u_b_ser).coerceAtLeast(0)), arrow = "") {}
            SetSection("Mreža i VPN")
            val vpn = Traffic.vpnOn(ctx)
            SetRow("VPN", null, tr(if (vpn) "Uključen" else "Isključen"), arrow = "") {}
            SetRow("Mreža", null, Traffic.network(ctx), arrow = "") {}
            SetRow("Lokalna IP adresa", null, PhoneLink.lanIp() ?: "—", arrow = "") {}
            if (vpn) SetRow("VPN IP adresa", null, Traffic.vpnIp() ?: "—", arrow = "") {}
            SetRow("Javna IP adresa", tr("OK pita jedan servis (ipify.org) · samo tada"), publicIp ?: tr("OK · prikaži"), arrow = "") { askIp = true }
            SetRow("S VPN-om / bez VPN-a", null, fmtGb(t.rxV) + " / " + fmtGb((t.rx - t.rxV).coerceAtLeast(0)), arrow = "") {}
            val drops = Traffic.drops()
            val df = remember { java.text.SimpleDateFormat("dd.MM. HH:mm", java.util.Locale.getDefault()) }  // i18n-ignore
            SetRow("VPN pao", if (drops.isEmpty()) tr("nije zabilježeno") else drops.take(5).joinToString(" · ") { df.format(java.util.Date(it)) }, drops.size.toString(), arrow = "") {}
            SetSection("Kvalitet")
            SetRow("Zastoji slike", null, fmtDur(u_stall), arrow = "") {}
            SetRow("Sam popravio", tr("koliko puta se kanal sam ponovo spojio"), u_rec.toString(), arrow = "") {}
            SetRow("Obriši statistiku prometa", null, "↺", arrow = "") { Traffic.reset(); rev++ }
        }
    }
}
