package com.pretorian.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 3.0.2.3 (owner): TV › What's on now. Nothing is loaded until a type is chosen (films, series, documentaries, sport,
 * news, kids); then ONE query in the guide already on the box (no channel is opened, no stream, no provider request)
 * gives at most 10 programmes running now — your favourite and recently watched channels first, one per channel.
 */
object NowOn {
    data class Hit(val ch: Channel, val title: String, val start: Long, val end: Long, val desc: String?)
    val TYPES = listOf("film" to "Filmovi", "series" to "Serije", "doc" to "Dokumentarni", "sport" to "Sport", "news" to "Vijesti", "kids" to "Za djecu")  // i18n-ignore
    private val CAT = mapOf(  // i18n-ignore
        "film" to Regex("film|movie|spielfilm|kino|cinema|thriller|komödie|comedy film", RegexOption.IGNORE_CASE),  // i18n-ignore
        "series" to Regex("serie|series|sitcom|soap|episode|folge|staffel", RegexOption.IGNORE_CASE),  // i18n-ignore
        "doc" to Regex("dokument|documentar|doku|nature|natur|wissen|history|geschichte|wildlife|science", RegexOption.IGNORE_CASE),  // i18n-ignore
        "sport" to Regex("sport|fußball|fussball|football|soccer|tennis|basketball|handball|hockey|motor", RegexOption.IGNORE_CASE),  // i18n-ignore
        "news" to Regex("news|nachrichten|vijesti|vesti|dnevnik|journal|aktuell|politik", RegexOption.IGNORE_CASE),  // i18n-ignore
        "kids" to Regex("kinder|children|kids|cartoon|crtani|djec|zeichentrick|anim", RegexOption.IGNORE_CASE),  // i18n-ignore
    )
    /** when the guide gives no category: the channel's name tells the kind */
    private val CH = mapOf(  // i18n-ignore
        "film" to Regex("hbo|cinemax|film|movie|kino|cinema|cine|tcm|amc|filmbox|star movies|sky cinema", RegexOption.IGNORE_CASE),  // i18n-ignore
        "series" to Regex("comedy central|axn|universal|sky one|13th street|syfy|warner|fox|series|serien|crime|showcase", RegexOption.IGNORE_CASE),  // i18n-ignore
        "doc" to Regex("discovery|nat ?geo|national geographic|history|viasat (explore|history|nature)|animal planet|dmax|explore|spektrum|planet earth|docu", RegexOption.IGNORE_CASE),  // i18n-ignore
        "sport" to Regex("sport|arena|eurosport|dazn|espn|bein|supersport|sportklub|sky sport", RegexOption.IGNORE_CASE),  // i18n-ignore
        "news" to Regex("news|cnn|bbc world|\\bn1\\b|al jazeera|euronews|\\bntv\\b|welt|tagesschau|cnbc|bloomberg|rtl nachrichten", RegexOption.IGNORE_CASE),  // i18n-ignore
        "kids" to Regex("kids|junior|nick|cartoon|disney|minimax|kika|toggo|baby|boomerang|pikaboo|duck ?tv", RegexOption.IGNORE_CASE),  // i18n-ignore
    )
    private val QUALITY = Regex("\\b(4K|UHD|FHD|HD|SD|HEVC|RAW|VIP|\\d{3,4}p)\\b|[ᴬ-ᵡ◉ⱽᴿ]+|\\[[^]]*]|\\|[^|]*\\|", RegexOption.IGNORE_CASE)

    suspend fun find(ctx: android.content.Context, type: String): List<Hit> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val pls = Store.actives(ctx)
        val srcs = (pls.filter { it.type == SourceType.XTREAM }.map { GuideDb.srcOf(it) } + EpgSources.urls(null).map { GuideDb.srcOf(it) })
            .distinct().filter { GuideDb.has(it) }
        if (srcs.isEmpty()) return@withContext emptyList()
        val progs = srcs.flatMap { GuideDb.nowAll(it, now) }.filter { it.end - now > 8 * 60_000L }
        if (progs.isEmpty()) return@withContext emptyList()
        // the playlist's channels by guide id (parental filter applied; hidden and locked channels are left out)
        val byEpg = HashMap<String, Channel>()
        pls.forEach { p ->
            val ovr = Ovr(ctx, p.id)
            Repo.allChannels(p).forEach { c -> val e = c.epg?.lowercase() ?: return@forEach
                if (!byEpg.containsKey(e) && !ovr.isChHidden(c) && !ovr.isChLocked(c)) byEpg[e] = c }
        }
        val cat = CAT[type]; val chRx = CH[type]
        val pref = (Favs.all(ctx).map { it.url } + Recent.list().map { it.ch.url }).toSet()
        val seenCh = HashSet<String>(); val seenTitle = HashSet<String>()
        progs.mapNotNull { pr -> byEpg[pr.channel.lowercase()]?.let { it to pr } }
            .filter { (c, pr) -> val k = pr.category.orEmpty()
                if (k.isNotBlank()) cat?.containsMatchIn(k) == true else chRx?.containsMatchIn(c.name) == true }
            .sortedWith(compareBy({ it.first.url !in pref }, { -(it.second.end - now) }))
            .filter { (c, pr) -> seenCh.add(c.name.replace(QUALITY, "").trim().lowercase()) && seenTitle.add(pr.title.lowercase()) }
            .take(10)
            .map { (c, pr) -> Hit(c, pr.title, pr.start, pr.end, pr.desc) }
    }
}

@Composable
fun NowOnScreen(nav: Nav) {
    val ctx = LocalContext.current
    var type by remember { mutableStateOf<String?>(null) }
    androidx.activity.compose.BackHandler(enabled = type != null) { type = null }
    val t = type
    if (t == null) {
        Rotor(NowOn.TYPES.map { (id, n) -> RotorItem(id, tr(n), when (id) { "film" -> R.drawable.lc_film; "series" -> R.drawable.lc_tv; "doc" -> R.drawable.lc_layers  // i18n-ignore
                "sport" -> R.drawable.lc_trophy; "news" -> R.drawable.lc_file_text; else -> R.drawable.lc_sparkles }, chevron = true) },  // i18n-ignore
            NowOnMem.type, onSelect = { NowOnMem.type = it.id }, onActivate = { type = it.id }, onLeft = { nav.back(); true },
            rowsWidth = .44f, title = tr("Šta je sada")) { ri ->
            RotorInfo(ri.icon, ri.label, tr("Šta je sada na tvojim kanalima — do 10 emisija, omiljeni i nedavno gledani kanali prvi."), tr("OK · Prikaži"))
        }
        return
    }
    val hits by load(t) { NowOn.find(ctx, t) }
    when (val h = hits) {
        is Load.Loading -> Loading("Učitavam…")
        is Load.Err -> Message("Nije se učitalo", h.message)
        is Load.Ok -> if (h.value.isEmpty()) Box(Modifier.fillMaxSize().padding(48.dp)) {
                Message(tr(NowOn.TYPES.first { it.first == t }.second), "Trenutno ništa od ovoga u programu tvojih kanala (ili kanali nemaju TV vodič).")
            } else {
            val fmt = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()) }  // i18n-ignore
            Rotor(h.value.mapIndexed { i, x -> RotorItem("n:$i", x.title, lead = { d -> Box(Modifier.size(d * 1.25f, d)) { ChannelLogo(x.ch.logo, x.ch.name) } }) },  // i18n-ignore
                null, onSelect = {}, onActivate = { a -> val i = a.id.removePrefix("n:").toIntOrNull() ?: return@Rotor
                    playChannels(nav, h.value.map { it.ch }, i) },
                onLeft = { type = null; true }, rowsWidth = .52f, title = tr(NowOn.TYPES.first { it.first == t }.second)) { ri ->
                val x = h.value.getOrNull(ri.id.removePrefix("n:").toIntOrNull() ?: 0) ?: return@Rotor
                Column(Modifier.fillMaxSize().padding(start = 12.dp, end = 24.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                    T(x.ch.name, 15.sp, Rot.Soft, maxLines = 1)
                    Spacer(Modifier.height(6.dp))
                    T(x.title, 26.sp, Rot.Text, FontWeight.SemiBold, maxLines = 2)
                    Spacer(Modifier.height(8.dp))
                    T(fmt.format(java.util.Date(x.start)) + " – " + fmt.format(java.util.Date(x.end)), 16.sp, Rot.Soft)  // i18n-ignore
                    val f = ((System.currentTimeMillis() - x.start).toFloat() / (x.end - x.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                    Spacer(Modifier.height(8.dp)); ThinBar(f, Color.White, Modifier.fillMaxWidth(.6f), 4.dp)
                    x.desc?.let { cleanDesc(it) }?.let { Spacer(Modifier.height(12.dp)); T(it, 15.sp, Rot.Soft, maxLines = 5) }
                    Spacer(Modifier.height(16.dp)); T(tr("OK · Gledaj"), 13.sp, Rot.Soft)
                }
            }
        }
    }
}

object NowOnMem { var type: String? = null }
