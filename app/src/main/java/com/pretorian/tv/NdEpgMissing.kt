package com.pretorian.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** how alike a playlist channel name and a guide channel name are, 0..100 (country prefixes and quality tags ignored) */
object EpgMatch {
    private val PREFIX = Regex("^[\\p{L}]{2,4}\\s*[|:]\\s*")
    private val NOISE = Regex("\\b(fhd|uhd|hd|sd|4k|hevc|h265|vip|raw|backup|50fps|60fps|hq|lq|tv)\\b")  // i18n-ignore
    fun key(name: String): String = Sports.norm(SearchFold.latin(name.replace(PREFIX, ""))).replace(NOISE, " ").replace(Regex("\\s+"), " ").trim()
    fun score(a: String, b: String): Int {
        val x = key(a); val y = key(b)
        if (x.isEmpty() || y.isEmpty()) return 0
        if (x == y) return 100
        if (x.replace(" ", "") == y.replace(" ", "")) return 97
        val tx = x.split(' ').toSet(); val ty = y.split(' ').toSet()
        val inter = tx.intersect(ty).size.toDouble(); val uni = tx.union(ty).size.toDouble()
        val j = if (uni == 0.0) 0.0 else inter / uni
        // a number that differs ("Sport 1" ↔ "Sport 2") is never a match
        val nx = tx.filter { t -> t.all(Char::isDigit) }.toSet(); val ny = ty.filter { t -> t.all(Char::isDigit) }.toSet()
        if (nx != ny) return (j * 50).toInt()
        return (j * 95).toInt()
    }
}

/**
 * NEW DAWN Playliste i EPG › Kanali bez EPG-a (approved): the TV channels of this playlist that no guide covers, each with
 * the most alike guide channel and its % · OK accepts the suggestion, long OK chooses by hand, "Prihvati sve preko 90 %".
 * Only names are compared on the box; nothing is sent anywhere.
 */
@Composable
fun NdEpgMissing(p: Playlist, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var rev by remember { mutableIntStateOf(0) }
    var manual by remember { mutableStateOf<Channel?>(null) }
    data class Row(val ch: Channel, val g: GuideChannels.G?, val pct: Int)
    val rows by produceState<List<Row>?>(null, p.id, rev) {
        value = withContext(Dispatchers.IO) { try {
            val urls = EpgSources.srcs(p.id).map { it.url } + (if (p.type == SourceType.XTREAM && EpgSources.providerOn(p.id)) listOf(Xtream(p).xmltvUrl()) else emptyList())
            val guide = urls.distinct().flatMap { GuideChannels.of(ctx, it) }.distinctBy { it.id.lowercase() }
            val ids = guide.map { it.id.lowercase() }.toSet()
            val byKey = guide.groupBy { EpgMatch.key(it.name).take(3) }
            Repo.allChannels(p).filter { c -> EpgMap.of(p.id, c.url) == null && (c.epg.isNullOrBlank() || c.epg.lowercase() !in ids) }
                .distinctBy { it.url }.take(400).map { c ->
                    // only guide names that start alike are compared (fast on 30 000 guide channels)
                    val cand = byKey[EpgMatch.key(c.name).take(3)].orEmpty()
                    val best = cand.maxByOrNull { EpgMatch.score(c.name, it.name) }
                    Row(c, best, best?.let { EpgMatch.score(c.name, it.name) } ?: 0)
                }.sortedByDescending { it.pct }
        } catch (_: Throwable) { emptyList() } }
    }
    manual?.let { c -> GuidePick(p, c, onBack = { manual = null }, onDone = { manual = null; rev++ }); return }
    RotorSheet(onDismiss) {
        Column(Modifier.fillMaxSize().padding(start = 58.dp, end = 58.dp, top = 40.dp, bottom = 24.dp)) {
            T("Kanali bez EPG-a", 30.sp, Nd.Text, FontWeight.SemiBold)
            T("OK prihvati prijedlog · dugi OK izaberi sam", 15.sp, Nd.Dim)
            Spacer(Modifier.height(12.dp))
            val l = rows
            when {
                l == null -> T("Tražim kanale i vodiče…", 16.sp, Nd.Soft)
                l.isEmpty() -> T("Svi kanali imaju EPG.", 16.sp, Nd.Soft)
                else -> androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f).fillMaxWidth(.75f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val sure = l.filter { it.g != null && it.pct > 90 }
                    if (sure.isNotEmpty()) item {
                        NdRow(trf("Prihvati sve preko 90 %% (%s)", sure.size), R.drawable.lc_check) {
                            val before = sure.map { it.ch.url }
                            sure.forEach { r -> EpgMap.set(p.id, r.ch.url, r.g!!.id) }
                            GuideSync.later(ctx, force = true); rev++
                            Nd.say(trf("Povezano kanala: %s", sure.size)) { before.forEach { EpgMap.set(p.id, it, null) }; GuideSync.later(ctx, force = true); rev++ }
                        }
                    }
                    items(l.size) { i ->
                        val r = l[i]
                        val col = when { r.pct > 90 -> Nd.Green; r.pct >= 70 -> Nd.Yellow; else -> Nd.Dim }
                        NdRow(r.ch.name, R.drawable.lc_tv, sub = r.g?.let { "→ " + it.name } ?: tr("nema prijedloga"), value = if (r.g != null) "${r.pct} %" else null,  // i18n-ignore
                            valueColor = col, onLong = { manual = r.ch }) {
                            val g = r.g
                            if (g == null) manual = r.ch
                            else { EpgMap.set(p.id, r.ch.url, g.id); GuideSync.later(ctx, force = true); rev++
                                Nd.say(r.ch.name + " → " + g.name) { EpgMap.set(p.id, r.ch.url, null); rev++ } }  // i18n-ignore
                        }
                    }
                }
            }
        }
    }
}
