package com.pretorian.tv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/* Live TV fullscreen player (spec 07): one authoritative overlay state, six small centred actions,
 * every floating panel centred on the screen and opening upward above the actions. */

val LIVE_ROTOR_PAGES = setOf("epg", "catchup", "picture", "history", "more", "more_audio", "more_subs", "more_info", "more_sleep")
object MoreMem { var sel: String? = null }

/** keeps the D-pad focus inside a full-screen player rotor (Back closes it from the player's key handler) */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.trapFocus(): Modifier = this.focusProperties { exit = { FocusRequester.Cancel } }.focusGroup()

object LiveUi {
    const val NONE = "none"
    const val INFO = "info"
    const val OPTIONS = "options"
    const val EPG = "epg"
    const val PICTURE = "picture"
    const val CATCHUP = "catchup"
    const val HISTORY = "history"
    const val MORE = "more"
    const val MORE_AUDIO = "more_audio"
    const val MORE_SUBS = "more_subs"
    const val MORE_INFO = "more_info"
    const val MORE_SLEEP = "more_sleep"
    /** the action icon a panel belongs to (focus goes back to it when the panel closes) */
    fun iconOf(state: String) = when (state) { MORE_AUDIO, MORE_SUBS, MORE_INFO, MORE_SLEEP -> MORE; else -> state }
    /** one step back: nested More pages → More, a panel → the actions, the actions / info → clean picture */
    fun back(state: String) = when (state) {
        // NEW DAWN: the Timer has its own button in the bar, so Back from it goes straight to the bar
        MORE_SLEEP -> if (Nd.on) OPTIONS else MORE
        MORE_AUDIO, MORE_SUBS, MORE_INFO -> MORE
        EPG, PICTURE, CATCHUP, HISTORY, MORE -> OPTIONS
        else -> NONE
    }
    /** NEW DAWN bar (approved): Od početka · Pauza · Favorit · EPG · Arhiva · Tajmer · Više — Slika and Historija live in Više */
    val ND_ACTIONS = listOf(
        Triple("fav", R.drawable.lc_star, "Favorit"), Triple(EPG, R.drawable.lc_calendar, "EPG"), Triple(CATCHUP, R.drawable.lc_rotate_ccw, "Arhiva"),
        Triple(MORE_SLEEP, R.drawable.lc_moon, "Tajmer"), Triple(MORE, R.drawable.lc_more_horizontal, "Više"),
    )
    val ACTIONS = listOf(
        Triple("fav", R.drawable.lc_star, "Favoriti"), Triple(EPG, R.drawable.lc_calendar, "EPG"), Triple(CATCHUP, R.drawable.lc_rotate_ccw, "Catch-up"),
        Triple(PICTURE, R.drawable.lc_monitor, "Slika"),
        Triple(HISTORY, R.drawable.lc_history, "Historija"), Triple(MORE, R.drawable.lc_more_horizontal, "Više"),
    )
}

private val PanelBg = Color(0xD9142036)
private val PanelLine = Color(0x29FFFFFF)

/** A restrained upward reveal for panels and the action bar. */
@Composable
private fun Modifier.reveal(): Modifier {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(180)) }
    return this.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 16f }
}

/** STATE B: compact channel information near the bottom (number, logo, name, quality, time, NOW with a thin bar, NEXT). */
@Composable
fun LiveInfoOverlay(item: PlayItem, number: Int, quality: String?, epg: List<EpgItem>?) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    val cur = epg?.firstOrNull { it.start <= now && it.end > now }
    val next = epg?.firstOrNull { it.start > now }
    val f = SimpleDateFormat("HH:mm", Locale.getDefault())  // i18n-ignore
    BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = 36.dp), contentAlignment = Alignment.BottomCenter) {
        Row(Modifier.reveal().widthIn(max = maxWidth * 0.72f).fillMaxWidth().clip(Rnd(16.dp)).background(PanelBg).border(1.dp, PanelLine, Rnd(16.dp))
            .padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            T(number.toString(), 22.sp, Color(0xFFB8BEC6), FontWeight.Medium)
            item.channel?.let { ChannelLogo(it, 48.dp) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    T(item.title, 18.sp, Color.White, FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
                    if (quality != null) Box(Modifier.border(1.dp, Color(0x99FFFFFF), Rnd(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                        T(quality, 11.sp, Color.White, FontWeight.Bold)
                    }
                    Spacer(Modifier.weight(1f))
                    T(f.format(Date(now)), 15.sp, Color(0xFFDDE1E6))
                }
                if (cur != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        T(tr("Sada").uppercase(), 12.sp, Color(0xFFB8BEC6), FontWeight.SemiBold)
                        T(cur.times(), 13.sp, Color(0xFFDDE1E6))
                        T(cur.title, 14.sp, Color.White, FontWeight.Medium, modifier = Modifier.weight(1f))
                    }
                    Box(Modifier.fillMaxWidth().height(3.dp).clip(Rnd(2.dp)).background(Color(0x33FFFFFF))) {
                        Box(Modifier.fillMaxWidth(cur.progress()).fillMaxHeight().background(Color(0xFFF2F3F5)))
                    }
                }
                if (next != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    T(tr("Zatim").uppercase(), 12.sp, Color(0xFFB8BEC6), FontWeight.SemiBold)
                    T(f.format(Date(next.start)), 13.sp, Color(0xFFDDE1E6))
                    T(next.title, 14.sp, Color(0xFFDDE1E6), modifier = Modifier.weight(1f))
                }
                // no guide: only the name line, never an empty bar
            }
        }
    }
}

/** STATE C: the six small actions, grouped and centred (not stretched across the screen). */
@Composable
fun LiveActionBar(fav: Boolean, catchupOk: Boolean, frs: Map<String, FocusRequester>, playing: Boolean = true, behind: Boolean = false, band: Boolean = true,
                  subsOn: Boolean = false, subFlag: String? = null, audFlag: String? = null, sleepOn: Boolean = false, onAction: (String) -> Unit) {
    // owner-approved live1 (30.12.2026): the TV bar is the film bar — OD POČETKA (only with archive) · PAUZA · FAVORIT · TITLOVI · AUDIO ·
    // TAJMER · VIŠE, the languages as flags; TITLOVI and AUDIO open the same short lists above the bar; EPG stays on ▶
    if (Nd.on) {
        val items = listOfNotNull(
            if (behind) RotorItem("live", tr("Uživo"), R.drawable.lc_radio) else null,
            if (catchupOk) RotorItem("start", tr("Od početka"), R.drawable.lc_rotate_ccw) else null,
            RotorItem("pause", tr(if (playing) "Pauza" else "Pusti"), if (playing) R.drawable.lc_pause else R.drawable.lc_play),
            RotorItem("fav", tr("Favorit"), if (fav) R.drawable.lc_star_filled else R.drawable.lc_star, keepColor = fav),
            RotorItem("lsubs", tr("Titlovi"), R.drawable.lc_captions, badge = subsOn, flag = if (subsOn) subFlag else null),
            RotorItem("laudio", tr("Audio"), R.drawable.lc_volume, flag = audFlag),
            RotorItem(LiveUi.MORE_SLEEP, tr("Tajmer"), R.drawable.lc_moon, badge = sleepOn),
            RotorItem(LiveUi.MORE, tr("Više"), R.drawable.lc_more_horizontal),
        )
        Box(Modifier.reveal().fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(if (band) listOf(Color(0xBF000000), Color(0xCC000000)) else listOf(Color.Transparent, Color.Transparent)))) {
            RotorBar(items, LiveBarMem.sel?.takeIf { k -> items.any { it.id == k } } ?: "pause", onSelect = { LiveBarMem.sel = it.id }, onActivate = { onAction(it.id) },
                focusRequester = frs.values.firstOrNull())
        }
        return
    }
    // ROTARY 2027 (owner 29.11., reference CH_OPT): the live actions are the horizontal rotor at the bottom, Pause in the middle first
    // NEW DAWN: Od početka only with archive (unsupported buttons are hidden), "Uživo" while behind live
    val lead = if (!Nd.on) emptyList() else listOfNotNull(
        // owner 29.12.: no "Od početka" button in the bar (it confused; the EPG keeps "OK · Gledaj od početka"), only "Uživo" while behind
        if (behind) RotorItem("live", tr("Uživo"), R.drawable.lc_radio) else null)
    val acts = if (Nd.on) LiveUi.ND_ACTIONS.filter { it.first != LiveUi.CATCHUP || catchupOk } else LiveUi.ACTIONS
    val items = lead + listOf(RotorItem("pause", tr(if (playing) "Pauza" else "Pusti"), if (playing) R.drawable.lc_pause else R.drawable.lc_play)) + acts.map { (id, icon, label) ->
        // ROTOR 03: the star itself shows the state — filled gold = in Favourites, empty white outline = not (no white dot)
        if (id == "fav") RotorItem(id, tr(label), if (fav) R.drawable.lc_star_filled else R.drawable.lc_star, keepColor = fav)
        // owner 30.11.: Catch-up is always in the bar (no detour through Settings); a channel without archive says so on OK
        else if (id == LiveUi.CATCHUP) RotorItem(id, tr(label), icon, badge = catchupOk)
        else RotorItem(id, tr(label), icon)
    }
    Box(Modifier.reveal().fillMaxWidth().background((if (Nd.on) /* owner 29.12.: see-through buttons on a soft dark fade, not a solid black band */ androidx.compose.ui.graphics.Brush.verticalGradient(if (band) listOf(Color(0xBF000000), Color(0xCC000000)) else listOf(Color.Transparent, Color.Transparent))  /* the same soft band as the channel info above, so the buttons read on any picture */
        else androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, 1f to Rot.Bg2.copy(alpha = .92f))))) {
        RotorBar(items, LiveBarMem.sel?.takeIf { k -> items.any { it.id == k } } ?: "pause", onSelect = { LiveBarMem.sel = it.id }, onActivate = { onAction(it.id) },
            focusRequester = frs.values.firstOrNull())
    }
}

object LiveBarMem { var sel: String? = null }

/** The shared floating panel: centred on the screen, above the actions, stays put — only its content scrolls.
 *  The focus cannot leave it with the arrows (Back closes it and the focus goes back to its icon). */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LivePanel(title: String, icon: Int?, wide: Boolean, first: FocusRequester, content: @Composable ColumnScope.() -> Unit) {
    // ROTARY 2027 (owner reference EPG_ADAPT): every live sub-menu is the same rotary sheet on the left, the picture stays
    // visible on the right through a soft fade; the focused row sits in the middle
    val h = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * .74f).dp
    Box(Modifier.reveal().fillMaxWidth().height(h)
        .background(androidx.compose.ui.graphics.Brush.horizontalGradient(0f to Rot.Bg1.copy(alpha = .96f), .45f to Rot.Bg1.copy(alpha = .88f), .8f to Color.Transparent))
        .focusProperties { exit = { FocusRequester.Cancel } }.focusGroup()) {
        @Suppress("UNUSED_VARIABLE") val unused = icon to wide
        RotaryFrame(title = title, widthFraction = .46f) { pad ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
        }
    }
    LaunchedEffect(Unit) { delay(60); first.tryFocus() }
}

/** A row of a vertical panel: focus = the pill with a white border, the active choice = ✓ (never confused). */
@Composable
fun LiveRow(label: String, on: Boolean = false, sub: String? = null, value: String? = null, fr: FocusRequester? = null, icon: Int? = null,
            dimValue: Boolean = false, onClick: () -> Unit) {
    Focusable(onClick = onClick, focusRequester = fr, shape = Rnd(if (Nd.on) 10.dp else 3.dp), normal = Color.Transparent, focused = if (Nd.on) Nd.GlassFill else Color.Transparent, focusBorderColor = if (Nd.on) Nd.GlassBorder else Color.White, zoom = 1f,
        modifier = Modifier.arcItem().fillMaxWidth().heightIn(min = rotRowH())) { f ->
        Row(Modifier.fillMaxWidth().padding(start = ARC_ROW_START, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (icon != null) Ico(icon, 18.dp, Color(0xFFDDE1E6))
            Column(Modifier.weight(1f)) {
                T(label, rotFont(), Color.White, if (f) FontWeight.Bold else if (on) FontWeight.SemiBold else FontWeight.Normal)
                if (sub != null) T(sub, rotFont(.66f), Color(0xFFB8BEC6), maxLines = 2)
            }
            if (value != null) T(value, 13.sp, if (dimValue) Color(0x80DDE1E6) else Color(0xFFDDE1E6))
            if (on) Ico(R.drawable.lc_check, 17.dp, Color.White)
        }
    }
}

/** Floating EPG: about three programmes visible, the rows scroll inside; NOW is a small mark, independent of the focus.
 *  OK on a programme shows its details with only the actions that really exist. */
@Composable
fun LiveEpgPanel(chName: String, epg: List<EpgItem>?, canFromStart: (EpgItem) -> Boolean, onFromStart: (EpgItem) -> Unit, first: FocusRequester) {
    var sel by remember { mutableStateOf<EpgItem?>(null) }
    val now = System.currentTimeMillis()
    LivePanel(tr("EPG") + " — " + chName.uppercase(), R.drawable.lc_calendar, true, first) {
        val d = sel
        when {
            epg == null -> LiveRow(tr("Učitavam program…"), fr = first) {}
            epg.isEmpty() -> LiveRow(tr("Nema EPG podataka."), fr = first) {}
            d != null -> {
                T(d.times() + "  •  " + d.title, 16.sp, Color.White, FontWeight.SemiBold, maxLines = 2)  // i18n-ignore
                T(d.desc?.ifBlank { null } ?: tr("Opis nije dostupan."), 13.sp, Color(0xFFDDE1E6), maxLines = 5)
                if (d.start <= now && canFromStart(d)) LiveRow(tr("Gledaj od početka"), fr = first) { onFromStart(d) }
                LiveRow(tr("Nazad na program"), fr = if (d.start <= now && canFromStart(d)) null else first) { sel = null }
            }
            else -> {
                val st = rememberLazyListState()
                val curIdx = epg.indexOfFirst { it.start <= now && it.end > now }.coerceAtLeast(0)
                LaunchedEffect(Unit) { st.scrollToItem(curIdx) }
                LazyColumn(Modifier.fillMaxWidth().height(210.dp), state = st, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(epg) { i, e ->
                        val isNow = e.start <= now && e.end > now
                        Focusable(onClick = { sel = e }, focusRequester = if (i == curIdx) first else null, shape = Rnd(10.dp), normal = Color(0x0FFFFFFF),
                            focused = Dawn.pill, zoom = 1f, modifier = Modifier.fillMaxWidth().height(64.dp)) { _ ->
                            Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                T(e.times(), 14.sp, Color(0xFFDDE1E6), modifier = Modifier.width(104.dp))
                                Box(Modifier.width(1.dp).height(34.dp).background(Color(0x33FFFFFF)))
                                Column(Modifier.weight(1f)) {
                                    T(e.title, 15.sp, Color.White, FontWeight.SemiBold)
                                    e.desc?.ifBlank { null }?.let { T(it, 12.sp, Color(0xFFB8BEC6)) }
                                }
                                if (isNow) Box(Modifier.clip(Rnd(6.dp)).background(Color(0x33FFFFFF)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                                    T(tr("Sada").uppercase(), 11.sp, Color.White, FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Floating Catch-up: the archived shows of the channel (newest first), day · time — title; OK plays it from its start. */
/** "Danas", "Jučer" or the weekday. */
fun dayLabel(t: Long): String {
    val d0 = Sports.dayStart(0)
    return when {
        t >= d0 -> tr("Danas")
        t >= Sports.dayStart(-1) -> tr("Jučer")
        else -> SimpleDateFormat("EEEE", appLocale()).format(Date(t)).replaceFirstChar { it.uppercase() }  // i18n-ignore
    }
}

/** Floating History: the last ten different channels in one row (◀ ▶ go round), Clear history below. */
@Composable
fun LiveHistoryPanel(list: List<Channel>, onPick: (Channel) -> Unit, onClear: () -> Unit, first: FocusRequester) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LivePanel(tr("Historija – zadnjih 10 kanala"), R.drawable.lc_history, true, first) {
        if (list.isEmpty()) { LiveRow(tr("Još nema gledanih kanala."), fr = first) {}; return@LivePanel }
        val wrap = remember(list.size) { RowWrap(list.size) }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = 8.dp
            val n = ((maxWidth + gap) / (96.dp + gap)).toInt().coerceIn(1, 10)
            val tw = (maxWidth - gap * (n - 1)) / n
            LazyRow(state = wrap.state, horizontalArrangement = Arrangement.spacedBy(gap), contentPadding = PaddingValues(0.dp)) {
                itemsIndexed(list) { i, ch ->
                    Focusable(onClick = { onPick(ch) }, focusRequester = if (i == 0) first else wrap.fr(i), shape = Rnd(10.dp), normal = Color(0x14FFFFFF),
                        focused = Dawn.pill, zoom = 1f, modifier = Modifier.width(tw).height(tw * 0.8f).then(wrap.keys(i, scope))) { _ ->
                        HistoryTile(ch)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Focusable(onClick = onClear, shape = Rnd(10.dp), normal = Color(0x14FFFFFF), focused = Dawn.pill, borderColor = Color(0x29FFFFFF), zoom = 1f,
                modifier = Modifier.height(40.dp)) { _ ->
                Row(Modifier.align(Alignment.Center).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Ico(R.drawable.lc_trash_2, 16.dp, Color.White); T(tr("Obriši historiju"), 14.sp, Color.White)
                }
            }
        }
    }
}

@Composable
private fun HistoryTile(ch: Channel) {
    val src = rememberLogo(ch.logo, ch.name, ch.group)
    Column(Modifier.fillMaxSize().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            if (src.url != null) AsyncImage(model = src.request, contentDescription = ch.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(), onError = { src.failed(it.result.throwable) })
            else T(shortName(ch.name), 13.sp, Color.White, FontWeight.Bold, maxLines = 2, align = TextAlign.Center)
        }
        T(ch.name.substringAfterLast('|').trim(), 11.sp, Color(0xFFDDE1E6), maxLines = 1, align = TextAlign.Center)
    }
}

/**
 * Same event on other channels (spec 11): conservative, from the guide only. The programme now on the current channel must be
 * a real event (≥ 30 min, not a generic title); another channel qualifies only if its programme starts within 15 min, overlaps
 * ≥ 80 % and names the same event — both sides of "A – B" found in its title, or almost the same title for a single event.
 * Channels that share the current channel's guide id (the same channel in another quality) always qualify while it has a guide.
 * Computed off the UI thread from the guide already kept on the box (ProgIndex), cached per channel and programme.
 */
object SameEvent {
    private val generic = "fudbal football soccer sport sports live uzivo highlights pregled studio najava najave magazin vijesti news replay snimak emisija program prijenos prenos utakmica match game".split(' ').toSet()  // i18n-ignore
    private val noise = setOf("fc", "fk", "nk", "sc", "cf", "ac", "afc", "sk", "vs", "the", "und", "and", "live", "uzivo", "hd", "fhd", "uhd", "4k")  // i18n-ignore
    private val cache = HashMap<String, List<Channel>>()
    private val ONE_EVENT = Regex("(?i)formula|grand prix|\\bgp\\b|motogp|\\bufc\\b|boxing|boks|\\bnba\\b|\\bnfl\\b|\\batp\\b|\\bwta\\b|tennis|tenis|rally|reli|ski|biathlon|tour de|olymp|olimp|darts|snooker")  // i18n-ignore
    private val TAGS = Regex("(?i)\\b(uhd|fhd|hd|sd|4k|hevc|h265|backup|raw|vip|50fps)\\b|[ᴴᴰᵁᶠⱽᴵᴾᴿᴬᵂʰᵈ]+|^[a-z]{2,3}\\s*[:|/]\\s*")  // i18n-ignore
    private fun nameKey(n: String) = Sports.norm(TAGS.replace(n.substringAfterLast('|').lowercase(), " ")).replace(" ", "")

    private fun toks(t: String): Set<String> = Sports.norm(t).split(Regex("[^a-z0-9]+")).filter { it.length >= 3 && it !in noise }.toSet()
    private fun sides(t: String): List<Set<String>>? {
        val parts = Sports.norm(t).split(Regex("\\s+(?:vs\\.?|v|-|–|—|:)\\s+"))
        if (parts.size != 2) return null
        val s = parts.map { toks(it) }
        return s.takeIf { it.all { x -> x.isNotEmpty() } }
    }
    private fun same(mine: String, other: String, mySides: List<Set<String>>?): Boolean {
        val o = toks(other)
        if (o.isEmpty() || o.all { it in generic }) return false
        if (mySides != null) return mySides.all { side -> side.any { it in o } }
        val m = toks(mine)
        if (m.size < 2) return false
        val inter = m.intersect(o).size.toFloat(); val union = m.union(o).size.toFloat()
        return union > 0 && inter / union >= 0.8f
    }

    suspend fun find(ctx: android.content.Context, cur: Channel): List<Channel> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        try {
            val data = ProgIndex.get(ctx)
            val now = System.currentTimeMillis()
            val epgId = cur.epg?.lowercase()?.ifBlank { null } ?: return@withContext emptyList()
            val mine = data.firstOrNull { it.first.epg?.lowercase() == epgId && it.second.start <= now && it.second.end > now }?.second ?: return@withContext emptyList()
            val key = cur.url + "|" + mine.start
            cache[key]?.let { return@withContext it }
            val all = Store.actives(ctx).flatMap { p -> try { Repo.allChannels(p) } catch (_: Exception) { emptyList() } }
            val byEpg = all.filter { !it.epg.isNullOrBlank() }.groupBy { it.epg!!.lowercase() }
            val out = LinkedHashMap<String, Channel>()
            // the same channel in another quality: same guide id AND the same name once quality / country tags are gone
            // (3.0.2.5, owner: providers give "Discovery" and "Discovery ID" one guide id — they are not the same channel)
            val myName = nameKey(cur.name)
            byEpg[epgId]?.filter { it.url != cur.url && nameKey(it.name) == myName }?.forEach { out[it.url] = it }
            val t = toks(mine.title)
            val real = mine.end - mine.start >= 30 * 60_000L && t.isNotEmpty() && !t.all { it in generic }
            if (real) {
                val mySides = sides(mine.title)
                // a single title (no "A – B") only for real one-off sport events (a Grand Prix, a fight night…): two channels
                // that both run "How It's Made" are not the same event
                if (mySides == null && !ONE_EVENT.containsMatchIn(mine.title)) return@withContext (if (out.isEmpty()) emptyList() else listOf(cur) + out.values.take(12)).also { cache[key] = it }
                data.forEach { (c, e) ->
                    val id = c.epg?.lowercase() ?: return@forEach
                    if (id == epgId) return@forEach
                    if (kotlin.math.abs(e.start - mine.start) > 15 * 60_000L) return@forEach
                    val ov = (minOf(e.end, mine.end) - maxOf(e.start, mine.start)).toFloat() / (mine.end - mine.start)
                    if (ov < 0.8f || !same(mine.title, e.title, mySides)) return@forEach
                    byEpg[id]?.forEach { out[it.url] = it }
                }
            }
            val res = if (out.isEmpty()) emptyList() else listOf(cur) + out.values.take(12)
            cache[key] = res
            res
        } catch (_: Exception) { emptyList() }
    }
}

/** The SAME EVENT panel top right while the dock is open; only shown when there are real alternatives. */
@Composable
fun SameEventPanel(list: List<Channel>, playingUrl: String, fr: FocusRequester? = null, onPick: (Channel) -> Unit) {
    // ROTOR 09 + owner 30.11.: the mirrored rotor on the right, sitting higher on the screen (above the control bar);
    // UP from the control bar enters it, OK switches to the channel, Back returns to the bar
    if (Nd.on) {
        // owner 29.12.: NEW DAWN — top right, no box: logo (filling its box) and the full channel name, one under the other;
        // UP from the bar reaches it, OK switches
        Box(Modifier.reveal().fillMaxSize()
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(.55f to Color.Transparent, 1f to Color(0x8C000000)))) {
            T(tr("Isti događaj").uppercase(), 13.sp, Color(0xFFDDE1E6), FontWeight.SemiBold, modifier = Modifier.align(Alignment.TopEnd).padding(top = 22.dp, end = 28.dp))
            Box(Modifier.fillMaxWidth().fillMaxHeight(.62f).align(Alignment.TopCenter).padding(top = 44.dp, end = 12.dp)) {
                androidx.compose.runtime.CompositionLocalProvider(LocalNdSidePlain provides true) {
                Rotor(list.map { c ->
                        RotorItem(c.url, c.name, lead = { d -> Box(Modifier.size(d * 1.4f, d * .9f)) { ChannelLogo(c.logo, c.name, fill = true) } },
                            badge = c.url == playingUrl)
                    }, playingUrl, onSelect = {}, rowsWidth = .36f, autoFocus = false, mirror = true, focusRequester = fr,
                    onActivate = { a -> if (a.id != playingUrl) list.firstOrNull { it.url == a.id }?.let(onPick) })
                }
            }
        }
        return
    }
    Box(Modifier.reveal().fillMaxSize()
        .background(androidx.compose.ui.graphics.Brush.horizontalGradient(.45f to Color.Transparent, 1f to Rot.Bg1.copy(alpha = .85f)))) {
        T(tr("Isti događaj").uppercase(), 13.sp, Color(0xFFDDE1E6), FontWeight.SemiBold, modifier = Modifier.align(Alignment.TopEnd).padding(top = 28.dp, end = 40.dp))
        Box(Modifier.fillMaxWidth().fillMaxHeight(.72f).align(Alignment.TopCenter)) {
            Rotor(list.map { c ->
                    RotorItem(c.url, c.name.substringAfterLast('|').trim(), lead = { d -> Box(Modifier.size(d * 1.25f, d)) { ChannelLogo(c.logo, c.name) } },
                        badge = c.url == playingUrl, value = qualityTag(c.name))
                }, playingUrl, onSelect = {}, rowsWidth = .46f, autoFocus = false, mirror = true, focusRequester = fr,
                onActivate = { a -> if (a.id != playingUrl) list.firstOrNull { it.url == a.id }?.let(onPick) })
        }
    }
}
