package com.pretorian.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * NEW DAWN Roditeljska kontrola › Zaključaj grupe i kanale (approved): type 2–3 letters, the matching groups (TV, films,
 * series) and TV channels of the active playlist are listed; OK locks or unlocks one. A locked group's channels stay
 * hidden until the PIN is entered. Opened only from the PIN-protected page.
 */
@Composable
fun NdLockSearch(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val p = remember { Store.active(ctx) }
    val ovr = remember(p?.id) { p?.let { Ovr(ctx, it.id) } }
    var q by remember { mutableStateOf("") }
    var rev by remember { mutableIntStateOf(0) }
    data class Hit(val kind: String, val id: String, val name: String, val ch: Channel?)
    var hits by remember { mutableStateOf<List<Hit>>(emptyList()) }
    LaunchedEffect(q) {
        delay(300)
        val pl = p ?: return@LaunchedEffect
        val t = Sports.norm(SearchFold.latin(q)).trim()
        if (t.length < 2) { hits = emptyList(); return@LaunchedEffect }
        hits = try {
            val groups = listOf("live" to Repo.liveGroups(pl), "vod" to Repo.vodGroups(pl), "series" to Repo.seriesGroups(pl))
                .flatMap { (k, l) -> l.filter { Sports.norm(it.name).contains(t) }.map { Hit(k, it.id, it.name, null) } }
            val chans = Repo.allChannels(pl).filter { Sports.norm(it.name).contains(t) }.take(30).map { Hit("ch", it.url, it.name, it) }
            (groups.take(30) + chans)
        } catch (_: Exception) { emptyList() }
    }
    RotorSheet(onDismiss) {
        Column(Modifier.fillMaxSize().padding(start = 58.dp, end = 58.dp, top = 40.dp, bottom = 24.dp)) {
            T("Zaključaj grupe i kanale", 30.sp, Nd.Text, FontWeight.SemiBold)
            T("Upiši 2–3 slova · OK zaključa ili otključa", 15.sp, Nd.Dim)
            Spacer(Modifier.height(12.dp))
            Field(tr("Traži"), q, { q = it }, Modifier.fillMaxWidth(.6f))
            Spacer(Modifier.height(10.dp))
            @Suppress("UNUSED_VARIABLE") val r = rev
            androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f).fillMaxWidth(.6f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(hits.size) { i ->
                    val h = hits[i]
                    val o = ovr ?: return@items
                    val locked = if (h.ch != null) o.isChLocked(h.ch) else o.isLocked(h.kind, h.id)
                    val where = when (h.kind) { "live" -> tr("TV grupa"); "vod" -> tr("Filmovi"); "series" -> tr("Serije"); else -> tr("Kanal") }
                    NdRow(h.name, if (locked) R.drawable.lc_lock else R.drawable.lc_lock_open, sub = where, value = if (locked) tr("Zaključano") else null) {
                        if (h.ch != null) o.toggleChLocked(h.ch) else o.toggleLocked(h.kind, h.id)
                        Repo.clear(); rev++
                    }
                }
            }
            if (q.trim().length >= 2 && hits.isEmpty()) T("Ništa nije pronađeno.", 15.sp, Nd.Dim)
        }
    }
}
