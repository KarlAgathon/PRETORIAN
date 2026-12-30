package com.pretorian.tv

import androidx.compose.foundation.layout.size
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.launch

/* ============================================================== Smart subtitles: one language, versions V1 · V2 · V3 */

/**
 * Online subtitles in exactly one language (Player settings › Subtitles). The sources are searched together,
 * a failing source never stops the others; the same file from two sources is shown once; the best fit is V1.
 * Results are kept per title for the session, so the menu opens at once and the order never jumps while you look.
 */
object SmartSubs {
    /** the one language online search uses */
    fun lang(): String = Prefs.subLangs.split(',').map { it.trim() }.firstOrNull { it.length == 2 } ?: Look.lang
    fun setLang(code: String) { Prefs.subLangs = code; SubStyle.rev++ }

    sealed class State { object Searching : State(); data class Found(val list: List<SubResult>) : State(); object None : State() }
    private val cache = java.util.concurrent.ConcurrentHashMap<String, State>()
    var rev by mutableIntStateOf(0)
    /** every language set in Settings › Subtitles, in that order (English and Croatian by default) */
    fun langs(): List<String> = Prefs.subLangs.split(',').map { it.trim().lowercase() }.filter { it.length == 2 }.distinct().ifEmpty { listOf(Look.lang) }
    private fun key(search: String, season: Int?, episode: Int?) = cleanTitle(search).first.lowercase() + "|" + (season ?: -1) + "|" + (episode ?: -1) + "|" + langs().joinToString(",")

    fun state(search: String, season: Int?, episode: Int?): State? = cache[key(search, season, episode)]

    /** starts the search once per title (on the film page already, so the player has it ready); never blocks playback */
    suspend fun prepare(search: String, season: Int?, episode: Int?): State {
        val k = key(search, season, episode)
        cache[k]?.let { if (it !is State.Searching) return it }
        cache[k] = State.Searching; rev++
        val ls = langs()
        val st = try {
            val all = Subs.search(search, season, episode).filter { it.lang in ls }
            // the same release from two sources counts once; the languages keep the order they were set in
            val uniq = all.distinctBy { it.lang + "|" + Sports.norm(it.release.substringBeforeLast('.')) }.sortedBy { ls.indexOf(it.lang) }
            if (uniq.isEmpty()) State.None else State.Found(uniq)
        } catch (e: Exception) { State.None }
        cache[k] = st; rev++
        return st
    }
    fun forget() { cache.clear(); pages.clear(); rev++ }
    private val pages = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** MORE: fetches the next page of the sources and adds only new versions; returns how many were added (0 = no more) */
    suspend fun more(search: String, season: Int?, episode: Int?): Int {
        val k = key(search, season, episode)
        val have = (cache[k] as? State.Found)?.list ?: emptyList()
        val next = (pages[k] ?: 1) + 1
        val ls = langs()
        val got = try { Subs.searchPage(search, season, episode, next).filter { it.lang in ls } } catch (_: Exception) { emptyList() }
        pages[k] = next
        val seen = have.map { it.provider + "|" + it.ref }.toHashSet()
        val add = got.filter { (it.provider + "|" + it.ref) !in seen }.distinctBy { it.provider + "|" + it.ref }
        if (add.isNotEmpty()) { cache[k] = State.Found(have + add); rev++ }
        return add.size
    }

    /** downloaded files, so a version is fetched only once (also the V1 fetched in the background on the film page) */
    private val files = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun fileOf(r: SubResult): java.io.File? = files[r.provider + "|" + r.ref]?.let { java.io.File(it) }?.takeIf { it.exists() }

    /** downloads one version and names it neatly: "Title (V1).en.srt" — never the release or file name of the source */
    suspend fun get(ctx: android.content.Context, r: SubResult, title: String, version: Int): java.io.File {
        fileOf(r)?.let { return it }
        val f = Subs.download(ctx, r)
        val clean = cleanTitle(title).first.replace(Regex("[^\\p{L}\\p{N} ]"), "").trim().take(40).ifBlank { "Subtitle" }  // i18n-ignore
        val nice = java.io.File(f.parentFile, "$clean (V$version).${r.lang}.srt")
        val out = if (nice.exists() || f.renameTo(nice)) nice else f
        files[r.provider + "|" + r.ref] = out.path
        return out
    }

    /** film page: finds the online subtitles and downloads V1 in the background, so the player has it at once */
    suspend fun prefetch(ctx: android.content.Context, search: String, season: Int?, episode: Int?) {
        val st = prepare(search, season, episode)
        if (st is State.Found) try { get(ctx, st.list.first(), search, 1) } catch (_: Exception) {}
    }
}

/** Subtitle look: size Small/Medium/Large and one of six fonts the box has. */
object SubStyle {
    var rev by mutableIntStateOf(0)
    val FONTS = listOf("Sans" to "sans-serif", "Sans Medium" to "sans-serif-medium", "Condensed" to "sans-serif-condensed",
        "Serif" to "serif", "Monospace" to "monospace", "Casual" to "casual")
    // owner 30.11.: Small, Medium, Large, XL, XXL — chosen right from the player's Subtitles menu
    val SIZES = listOf("Mala", "Srednja", "Velika", "XL", "XXL")  // i18n-ignore
    val SCALE = listOf(0.75f, 1f, 1.3f, 1.6f, 1.95f)
    fun font() = Prefs.long("sub_font", 0).toInt().coerceIn(0, FONTS.lastIndex)
    fun size() = (Prefs.str("sub_size", "1").toIntOrNull() ?: 1).coerceIn(0, SIZES.lastIndex)
}

/** Applies size, font and outline to the player's subtitle view (works for text subtitles; picture subtitles keep their look). */
/** Picture subtitles (Blu-ray / DVD) ignore the text size: their cues are scaled here, kept at the bottom centre. */
fun scaleBitmapCues(cues: List<androidx.media3.common.text.Cue>): List<androidx.media3.common.text.Cue> {
    val k = SubStyle.SCALE[SubStyle.size()]
    if (k == 1f || cues.none { it.bitmap != null }) return cues
    return cues.map { c ->
        if (c.bitmap == null || c.size == androidx.media3.common.text.Cue.DIMEN_UNSET) c
        else {
            val w = (c.size * k).coerceAtMost(0.95f)
            val h = if (c.bitmapHeight != androidx.media3.common.text.Cue.DIMEN_UNSET) c.bitmapHeight * (w / c.size) else c.bitmapHeight
            c.buildUpon().setSize(w).setBitmapHeight(h)
                .setPosition(0.5f).setPositionAnchor(androidx.media3.common.text.Cue.ANCHOR_TYPE_MIDDLE)
                .setLine(0.94f, androidx.media3.common.text.Cue.LINE_TYPE_FRACTION).setLineAnchor(androidx.media3.common.text.Cue.ANCHOR_TYPE_END).build()
        }
    }
}

fun applySubStyle(sv: androidx.media3.ui.SubtitleView) {
    val size = SubStyle.SCALE[SubStyle.size()]
    sv.setFractionalTextSize(androidx.media3.ui.SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * size)
    sv.setApplyEmbeddedStyles(false)
    val tf = android.graphics.Typeface.create(SubStyle.FONTS[SubStyle.font()].second, android.graphics.Typeface.NORMAL)
    sv.setStyle(androidx.media3.ui.CaptionStyleCompat(android.graphics.Color.WHITE, android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT,
        androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, tf))
}

/**
 * The subtitle menu of films and series (approved): PROVIDER (the tracks of the stream, every language) and ONLINE
 * (versions in the one chosen language: Bosanski (V1), (V2), (V3)), then "Find more subtitles". OK applies at once.
 */
/** Provider subtitles show only the language; several of the same language become "English (V1)", "English (V2)". */
fun subTrackNames(tracks: List<TrackItem>): List<String> {
    val langs = tracks.map { t ->
        val f = try { t.group.getTrackFormat(t.index) } catch (_: Exception) { null }
        iso2(f?.language)?.let { Langs.label(it) } ?: tr("Nepoznat jezik")
    }
    val seen = HashMap<String, Int>()
    return langs.map { l -> if (langs.count { it == l } > 1) { val n = (seen[l] ?: 0) + 1; seen[l] = n; "$l (V$n)" } else l }
}

@Composable
fun SubsPanel(item: PlayItem, tracks: List<TrackItem>, current: String?, online: Boolean = true, onDismiss: () -> Unit, onOff: () -> Unit, onTrack: (TrackItem) -> Unit,
              onShift: (() -> Unit)? = null, shiftOk: Boolean = false, shift: SubShift? = null, onFile: (String) -> Unit) {
    val search = item.search ?: item.title
    val chosen = remember { mutableStateOf(Prefs.str("subpick_" + item.url.hashCode())) }
    val names = subTrackNames(tracks)
    SubsMenu(search, item.season, item.episode, online, names, { i -> current == null && tracks[i].selected },
        offOn = current == null && tracks.none { it.selected }, onOff = onOff, onProvider = { i -> onTrack(tracks[i]) },
        onlineOn = { id -> current != null && chosen.value == id }, onDismiss = onDismiss, onShift = onShift, shiftOk = shiftOk, shift = shift) { id, f ->
        Prefs.put("subpick_" + item.url.hashCode(), id); chosen.value = id; onFile(f.path)
    }
}

/**
 * The one Subtitles menu (redesign spec 03), the same on the movie / series view and in the player:
 * a language selector top right (default English, remembered), PROVIDER (Off + the stream's real tracks),
 * then ONLINE · language with "Eng ver.1", "Eng ver.2" … A ✓ only after the file really loaded; the film never restarts.
 */
@Composable
fun SubsMenu(search: String, season: Int?, episode: Int?, online: Boolean, provider: List<String>, providerOn: (Int) -> Boolean,
             offOn: Boolean, onOff: () -> Unit, onProvider: (Int) -> Unit, onlineOn: (String) -> Boolean, onDismiss: () -> Unit,
             onShift: (() -> Unit)? = null, shiftOk: Boolean = false, shift: SubShift? = null,
             audio: List<String> = emptyList(), audioOn: (Int) -> Boolean = { false }, onAudio: ((Int) -> Unit)? = null,
             onOnline: (String, java.io.File) -> Unit) {
    // ROTOR 12 (final): ONE vertical rotor — PROVIDER (the stream's own tracks, or None), ONLINE (six real matches for the
    // subtitle language, most downloaded first), MORE; the focused version's real data on the right, nothing invented
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val r = SmartSubs.rev
    LaunchedEffect(search) { if (online && SmartSubs.state(search, season, episode) == null) SmartSubs.prepare(search, season, episode) }
    val langs = SmartSubs.langs()
    val lang = Prefs.str("sub_menu_lang", SmartSubs.lang()).let { if (it in langs) it else if ("en" in langs) "en" else langs.first() }
    var shown by remember { mutableIntStateOf(6) }
    var busy by remember { mutableStateOf<String?>(null) }
    var moreMsg by remember { mutableStateOf<String?>(null) }
    val st = if (online) SmartSubs.state(search, season, episode) else SmartSubs.State.None
    // most downloaded first; unknown counts after known ones; ties by provider and release (stable order)
    // owner 30.12.2026: best match first — release words that fit the title (quality, source, year), then downloads
    val ranked = ((st as? SmartSubs.State.Found)?.list ?: emptyList()).filter { it.lang == lang }
        .distinctBy { it.provider + "|" + it.ref }
        .sortedWith(compareBy<SubResult>({ -SubScore.of(it, search) }, { if (it.downloads >= 0) 0 else 1 }, { -it.downloads }, { it.provider }, { it.release }))
    val items = buildList {
        // owner 30.12.2026 (approved mockup subs_idea): SOUND and SUBTITLES on one screen
        if (Nd.on && audio.isNotEmpty() && onAudio != null) {
            add(RotorItem("h:aud", tr("Zvuk")))
            audio.forEachIndexed { i, n -> add(RotorItem("a:$i", n, R.drawable.lc_volume, check = if (audioOn(i)) true else null)) }
            add(RotorItem("h:subs", tr("Titlovi")))
        }
        add(RotorItem("off", tr("Isključeno"), check = if (offOn) true else null))
        add(RotorItem("h:prov", tr("Provider").uppercase()))
        if (provider.isEmpty()) add(RotorItem("none", tr("Nema")))
        provider.forEachIndexed { i, n -> add(RotorItem("p:$i", n, check = if (providerOn(i)) true else null)) }
        if (online) {
            add(RotorItem("h:on", tr("Online").uppercase()))
            when (st) {
                null, SmartSubs.State.Searching -> add(RotorItem("wait", tr("Tražim titlove…")))
                else -> if (ranked.isEmpty()) add(RotorItem("na", tr("Nije dostupno")))
            }
            ranked.take(shown).forEachIndexed { k, res ->
                val id = res.provider + "|" + res.ref
                add(RotorItem("o:$id", if (Nd.on) langName(lang) + (if (k > 0) " · " + (k + 1) else "") else subShort(lang) + " ver. " + (k + 1), check = if (onlineOn(id)) true else null,  // i18n-ignore
                    value = if (busy == id) tr("Preuzimam…") else if (Nd.on) tr("Online") + (if (res.downloads > 0) " · " + SubScore.short(res.downloads) else "") else null))
            }
            if (ranked.isNotEmpty()) add(RotorItem("more", tr("Više").uppercase()))
        }
        // owner 30.11.: size and timing right here, without going to Settings
        if (Nd.on) add(RotorItem("h:set", tr("Podešavanje titla")))
        add(RotorItem("size", tr("Veličina titla"), chevron = !Nd.on, value = if (Nd.on) tr(SubStyle.SIZES[SubStyle.size()]) else null))
        if (shift != null) add(RotorItem("shift", tr("Pomak titla (sync)"), chevron = true))
        else if (onShift != null) add(RotorItem("shift", tr("Pomak titla"), chevron = shiftOk))
    }.let { l ->
        // NEW DAWN (owner 29.12.): every row has its icon; "Više" is a row that loads more, not a heading
        if (!Nd.on) l else l.filter { it.id != "h:prov" && it.id != "h:on" && !(it.id == "none") }.map { r -> when {
            r.id.startsWith("h:") -> r
            r.id.startsWith("a:") -> r
            r.id == "off" -> r.copy(icon = R.drawable.lc_x)
            // owner 29.12.: the stream's own subtitles carry their language flag too (when the app knows the language)
            r.id.startsWith("p:") -> { val n = r.label.substringBefore(" (")
                Langs.MEDIA.firstOrNull { l -> n.equals(Langs.label(l.code), true) || n.equals(l.native, true) }?.flag
                ?.let { f -> r.copy(lead = { d -> androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(f), null,
                    Modifier.size(d * 1.2f, d * .8f).clip(Rnd(3.dp)), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }) }
                ?.let { it.copy(value = tr("Iz filma")) }
                ?: emojiFlag(n)?.let { r.copy(flag = it, label = langName(n), value = tr("Iz filma")) } ?: r.copy(icon = R.drawable.lc_captions, value = tr("Iz filma")) }
            r.id == "none" -> r.copy(icon = R.drawable.lc_captions)
            // owner 29.12.: online versions carry the flag of their language
            r.id.startsWith("o:") -> subFlag(lang)?.let { f -> r.copy(lead = { d -> androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(f), null,
                Modifier.size(d * 1.2f, d * .8f).clip(Rnd(3.dp)), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }) } ?: r.copy(icon = R.drawable.lc_globe)
            r.id == "wait" || r.id == "na" -> r.copy(icon = R.drawable.lc_globe)
            r.id == "more" -> r.copy(icon = R.drawable.lc_plus, label = tr("Drugi titlovi"))
            r.id == "size" -> r.copy(icon = R.drawable.lc_type)
            r.id == "shift" -> r.copy(icon = R.drawable.lc_clock)
            else -> r
        } }
    }
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    var page by remember { mutableStateOf("") }
    androidx.activity.compose.BackHandler(enabled = page.isNotEmpty()) { page = "" }
    if (page == "size") { RotorSheet({ page = "" }) { SubSizeRotor { page = "" } }; return }
    // owner 30.11.: with the stream's own subtitle on, the offset first switches to the best online version of the same language
    val autoOnline: (() -> Unit)? = ranked.firstOrNull()?.let { res -> {
        val id = res.provider + "|" + res.ref
        if (busy == null) { busy = id
            scope.launch {
                try { val f = SmartSubs.get(ctx, res, search, 1); onOnline(id, f)
                    Toast.makeText(ctx, tr("Online titl je uključen. Sada izaberi pomak."), Toast.LENGTH_LONG).show() }
                catch (_: Exception) { Toast.makeText(ctx, tr("Titl se nije mogao preuzeti, probaj drugu verziju"), Toast.LENGTH_SHORT).show() }
                busy = null
            } }
    } }
    if (page == "shift" && shift != null) { RotorSheet({ page = "" }) { SubShiftRotor(shift, autoOnline) { page = "" } }; return }
    RotorSheet(onDismiss, bg = R.drawable.nd_bg_set_glass) {
        androidx.compose.runtime.CompositionLocalProvider(LocalNdCaps provides Nd.on, LocalNdTop provides Nd.on) {
        Rotor(items, items.firstOrNull { it.check == true && !it.id.startsWith("a:") }?.id ?: items.first { !it.id.startsWith("h:") }.id, onSelect = { moreMsg = null }, rowsWidth = .34f,
            title = tr("Titlovi"), focusRequester = first,
            onActivate = act@{ a ->
                when {
                    a.id.startsWith("a:") -> onAudio?.invoke(a.id.removePrefix("a:").toInt())
                    a.id == "off" -> onOff()
                    a.id.startsWith("p:") -> onProvider(a.id.removePrefix("p:").toInt())
                    a.id == "size" -> page = "size"
                    a.id == "shift" -> if (shift != null) page = "shift" else if (shiftOk) onShift?.invoke()
                    a.id == "more" -> if (ranked.size > shown) shown += 6 else if (busy == null) {
                        busy = "more"; moreMsg = tr("Tražim titlove…")
                        scope.launch {
                            val n = try { SmartSubs.more(search, season, episode) } catch (_: Exception) { -1 }
                            moreMsg = when { n > 0 -> { shown += 6; null }; n == 0 -> tr("Nema više titlova"); else -> tr("Titl se nije mogao preuzeti, probaj drugu verziju") }
                            busy = null
                        }
                    }
                    a.id.startsWith("o:") -> {
                        val id = a.id.removePrefix("o:")
                        val k = ranked.indexOfFirst { it.provider + "|" + it.ref == id }
                        val res = ranked.getOrNull(k) ?: return@act
                        if (busy != null) return@act
                        busy = id
                        scope.launch {
                            try { val f = SmartSubs.get(ctx, res, search, k + 1); onOnline(id, f) }
                            catch (e: Exception) { Toast.makeText(ctx, tr("Titl se nije mogao preuzeti, probaj drugu verziju"), Toast.LENGTH_SHORT).show() }
                            busy = null
                        }
                    }
                }
            },
        ) { a -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
            if (Nd.on && a.id.startsWith("a:")) RotorInfo(R.drawable.lc_volume, a.label.uppercase(), tr("Zvuk filma na ovom jeziku i u ovom formatu."), null)
            else Column {
                SubInfoPanel(a, ranked, provider, lang, moreMsg, onlineOn)
                if (Nd.on && (a.id.startsWith("o:") || a.id.startsWith("p:") || a.id == "size")) {
                    // owner 30.12.2026: a small window that shows how the subtitle will look
                    Box(Modifier.padding(top = 16.dp).fillMaxWidth(.9f).height(110.dp).clip(Rnd(12.dp)).background(Color(0xFF14181F))
                        .border(1.dp, Color(0x33FFFFFF), Rnd(12.dp)), contentAlignment = Alignment.BottomCenter) {
                        T(tr("Ovako će izgledati titl na ekranu."), (14 + SubStyle.size() * 3).sp, Color.White, FontWeight.SemiBold, modifier = Modifier.padding(bottom = 12.dp))
                    }
                }
            }
        } }
        }
    }
}

/** owner 30.12.2026: how well an online subtitle fits the title (release words, year) and how popular it is */
object SubScore {
    private val Q = setOf("2160p", "1080p", "720p", "480p", "web", "webrip", "webdl", "web-dl", "bluray", "brrip", "bdrip", "hdtv", "dvdrip", "x264", "x265", "h264", "h265", "hevc", "remux", "hdr")  // i18n-ignore
    private fun words(s: String) = s.lowercase().split(Regex("[^a-z0-9-]+")).filter { it.isNotBlank() }.toSet()
    fun of(r: SubResult, title: String): Int {
        val rel = words(r.release); val t = words(title)
        val year = t.firstOrNull { it.length == 4 && it.all(Char::isDigit) && (it.startsWith("19") || it.startsWith("20")) }
        var s = (rel intersect Q).size.coerceAtMost(2) + (t intersect rel).count { it.length > 2 }.coerceAtMost(3)
        if (year != null && year in rel) s += 2
        s += when { r.downloads >= 5000 -> 3; r.downloads >= 1000 -> 2; r.downloads >= 100 -> 1; else -> 0 }
        return s
    }
    fun label(r: SubResult, title: String): String = when (of(r, title)) { in 7..99 -> "odlično"; in 4..6 -> "dobro"; else -> "slabo" }  // i18n-ignore
    fun short(n: Int): String = if (n >= 1000) "${n / 1000}k" else "$n"  // i18n-ignore
}

/** ROTOR 12: the right-hand information of the focused entry — only real data; "Nije dostupno" where the source gives nothing. */
@Composable
private fun SubInfoPanel(a: RotorItem, ranked: List<SubResult>, provider: List<String>, lang: String, moreMsg: String?, onlineOn: (String) -> Boolean) {
    // owner 29.12.: NEW DAWN — no box, the soft layer behind is enough; label and value in clean lines
    Column((if (Nd.on) Modifier.fillMaxWidth() else Modifier.fillMaxWidth(.92f).clip(Rnd(10.dp)).background(Color(0x66101C30)).border(1.dp, Color(0x33FFFFFF), Rnd(10.dp))).padding(if (Nd.on) 4.dp else 22.dp),
        verticalArrangement = Arrangement.spacedBy(if (Nd.on) 14.dp else 10.dp)) {
        @Composable fun line(k: String, v: String?) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            T(k, 16.sp, Rot.Soft, modifier = Modifier.width(if (Nd.on) 150.dp else 170.dp)); T(v ?: tr("Nije dostupno"), 16.sp, Color.White, FontWeight.SemiBold, maxLines = if (Nd.on) 2 else 3)
        }
        when {
            a.id.startsWith("o:") -> {
                val id = a.id.removePrefix("o:")
                val res = ranked.firstOrNull { it.provider + "|" + it.ref == id }
                T(a.label, 26.sp, Color.White, FontWeight.Bold)
                if (onlineOn(id)) T(tr("Odabrano"), 13.sp, Color.White, FontWeight.SemiBold)
                if (res != null) {
                    line(tr("Izvor"), res.provider)
                    line(tr("Izdanje"), res.release.ifBlank { null })
                    line(tr("Jezik"), Langs.label(res.lang))
                    line(tr("Preuzimanja"), if (res.downloads >= 0) String.format(java.util.Locale.GERMANY, "%,d", res.downloads) else null)  // i18n-ignore
                    line(tr("Format"), res.release.substringAfterLast('.', "").takeIf { it.length in 2..4 && it.all { c -> c.isLetter() } }?.uppercase())
                }
            }
            a.id.startsWith("p:") -> {
                T(a.label, 26.sp, Color.White, FontWeight.Bold)
                if (a.check == true) T(tr("Odabrano"), 13.sp, Color.White, FontWeight.SemiBold)
                line(tr("Izvor"), tr("Titl iz streama"))
            }
            a.id == "more" -> { T(tr("Više").uppercase(), 22.sp, Color.White, FontWeight.Bold); T(moreMsg ?: tr("OK učitava još titlova"), 15.sp, Rot.Soft) }
            a.id == "none" -> { if (Nd.on) { Ico(R.drawable.lc_captions, 40.dp, Color.White); T(a.label, 24.sp, Color.White, FontWeight.Bold) }
                T(tr("Stream nema svojih titlova."), 16.sp, Rot.Soft) }
            a.id == "off" -> { if (Nd.on) { Ico(R.drawable.lc_x, 40.dp, Color.White); T(a.label, 24.sp, Color.White, FontWeight.Bold) }
                T(tr("Titlovi su isključeni."), 16.sp, Rot.Soft) }
            else -> T(Langs.label(lang), 15.sp, Rot.Soft)
        }
    }
}

/**
 * Player settings (approved): Subtitles (the one online language) · Audio · Subtitle font · Subtitle size ·
 * Skip forward · Skip back · Display format; series also: Autoplay next episode, Skip intro, Skip recap.
 * Every choice applies at once; one list at a time, Back goes one step out.
 */
@Composable
fun PlayerSettings(series: Boolean, audio: String?, resize: Int, onDismiss: () -> Unit, onAudio: () -> Unit, onFormat: () -> Unit,
                   onSubDelay: (() -> Unit)? = null, onAudioDelay: (() -> Unit)? = null, audioDelayLabel: String? = null) {
    var sub by remember { mutableStateOf("") }
    var rev by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_VARIABLE") val rr = rev
    when (sub) {
        "" -> Popup("", onDismiss, width = 760.dp) {
            OptionRow("Titlovi", R.drawable.lc_message_square, value = Langs.label(SmartSubs.lang())) { sub = "lang" }
            OptionRow("Audio", R.drawable.lc_headphones, value = audio ?: "—") { onAudio() }
            OptionRow("Font titlova", R.drawable.lc_type, value = SubStyle.FONTS[SubStyle.font()].first) { sub = "font" }
            OptionRow("Veličina titlova", R.drawable.lc_type, value = tr(SubStyle.SIZES[SubStyle.size()])) { sub = "size" }
            if (series) {
                OptionRow("Automatski sljedeća epizoda", R.drawable.lc_play, value = tr(if (Prefs.bool("next_ep", true)) "Uključeno" else "Isključeno")) {
                    Prefs.put("next_ep", !Prefs.bool("next_ep", true)); rev++ }
                val intro = Prefs.long("skip_intro", 0).toInt() != 2
                OptionRow("Preskoči uvod (Intro)", R.drawable.lc_rotate_cw, value = tr(if (intro) "Uključeno" else "Isključeno")) {
                    Prefs.put("skip_intro", if (intro) 2L else 1L); rev++ }
                val recap = Prefs.long("skip_recap", 0).toInt() != 2
                OptionRow("Preskoči sažetak (Recap)", R.drawable.lc_rotate_cw, value = tr(if (recap) "Uključeno" else "Isključeno")) {
                    Prefs.put("skip_recap", if (recap) 2L else 1L); rev++ }
            }
            OptionRow("Preskakanje naprijed", R.drawable.lc_rotate_cw, value = trf("+%s s", Prefs.long("skip_fwd", 10))) { sub = "fwd" }
            OptionRow("Preskakanje nazad", R.drawable.lc_rotate_ccw, value = trf("−%s s", Prefs.long("skip_back", 10))) { sub = "back" }
            OptionRow("Format prikaza", R.drawable.lc_rectangle_horizontal, value = tr(VOD_FORMATS.firstOrNull { it.first == resize }?.second ?: "Automatski")) { onFormat() }
            onSubDelay?.let { f -> OptionRow("Pomak titla", R.drawable.lc_clock, sub = "ako titl kasni ili žuri") { f() } }
            onAudioDelay?.let { f -> OptionRow("Pomak zvuka", R.drawable.lc_volume, value = audioDelayLabel) { f() } }
        }
        "lang" -> Popup("Titlovi", { sub = "" }) {
            T("Jezik u kojem se titlovi traže online. Titlovi providera ostaju svi dostupni.", 13.sp, C.Soft, maxLines = 3)
            Langs.APP.filter { it.code.length == 2 }.forEach { l -> OptionRow(l.native, null, selected = SmartSubs.lang() == l.code) { SmartSubs.setLang(l.code); sub = "" } }
        }
        "font" -> Popup("Font titlova", { sub = "" }) {
            SubStyle.FONTS.forEachIndexed { i, (n, _) -> OptionRow(n, R.drawable.lc_type, selected = SubStyle.font() == i) { Prefs.put("sub_font", i.toLong()); SubStyle.rev++; sub = "" } }
        }
        "size" -> Popup("Veličina titlova", { sub = "" }) {
            SubStyle.SIZES.forEachIndexed { i, n -> OptionRow(n, R.drawable.lc_type, selected = SubStyle.size() == i) { Prefs.put("sub_size", i.toString()); SubStyle.rev++; sub = "" } }
        }
        "fwd", "back" -> Popup(if (sub == "fwd") "Preskakanje naprijed" else "Preskakanje nazad", { sub = "" }) {
            val k = if (sub == "fwd") "skip_fwd" else "skip_back"
            listOf(5L, 10L, 15L, 30L).forEach { n -> OptionRow(trf("%s s", n), null, selected = Prefs.long(k, 10) == n) { Prefs.put(k, n); sub = "" } }
        }
    }
}


/** owner 30.11.: the player's subtitle timing — the shift of the active subtitle file, applied at once to the whole subtitle */
class SubShift(val totalMs: Long, val canShift: Boolean, val apply: (Long) -> Unit, val reset: () -> Unit, val sync: () -> Unit = {},
               /** false for the stream's own subtitle: it can only come later (its future lines are not known yet) */
               val earlierOk: Boolean = true)

/**
 * 3.0.2.2 (owner): shift of the stream's own (embedded) subtitle, without switching to an online file. Each line Media3
 * delivers is held back by [ms], measured in playback position — so pause, rewind and seek stay in step. Only later (+)
 * is possible: a line that is not delivered yet cannot be shown earlier.
 */
class EmbShift {
    var ms by androidx.compose.runtime.mutableLongStateOf(0L); private set
    private val q = ArrayDeque<Pair<Long, List<androidx.media3.common.text.Cue>>>()
    private val h = android.os.Handler(android.os.Looper.getMainLooper())
    private var view: androidx.media3.ui.SubtitleView? = null
    private var pl: androidx.media3.common.Player? = null
    private val tick = object : Runnable { override fun run() {
        val p = pl ?: return; val v = view ?: return
        val now = try { p.currentPosition } catch (_: Exception) { return }
        var show: List<androidx.media3.common.text.Cue>? = null
        while (q.isNotEmpty() && q.first().first <= now) show = q.removeFirst().second
        show?.let { v.setCues(scaleBitmapCues(it)) }
        if (q.isNotEmpty()) h.postDelayed(this, 40)
    } }
    fun set(v: Long, @Suppress("UNUSED_PARAMETER") at: Long) { ms = v.coerceAtLeast(0L); clear() }
    fun clear() { q.clear(); h.removeCallbacks(tick) }
    fun hold(pos: Long, cues: List<androidx.media3.common.text.Cue>, v: androidx.media3.ui.SubtitleView, p: androidx.media3.common.Player) {
        view = v; pl = p
        q.addLast(pos + ms to cues)
        h.removeCallbacks(tick); h.postDelayed(tick, 40)
    }
}

private const val SHIFT_RESET = "reset"  // i18n-ignore
private val SHIFT_STEPS = listOf(-30, -20, -15, -10, -5, -3, -2, -1, 1, 2, 3, 5, 10, 15, 20, 30)

private fun signedSec(ms: Long): String = (if (ms > 0) "+" else if (ms < 0) "−" else "") + String.format(java.util.Locale.US, "%.0f s", kotlin.math.abs(ms) / 1000.0)  // i18n-ignore

@Composable
private fun SubShiftRotor(sh: SubShift, autoOnline: (() -> Unit)?, onBack: () -> Unit) {
    val ctx = LocalContext.current
    // owner 30.11.: Reset to default on top, SYNC right under it, then the steps
    val items = buildList {
        add(RotorItem(SHIFT_RESET, tr("Vrati na zadano"), R.drawable.lc_rotate_ccw, check = if (sh.totalMs == 0L) true else null))  // i18n-ignore
        add(RotorItem(SHIFT_SYNC, tr("Sinhronizuj (SYNC)"), R.drawable.lc_check))
        SHIFT_STEPS.forEach { st -> add(RotorItem("s:$st", (if (st > 0) "+" else "−") + kotlin.math.abs(st) + " s")) }  // i18n-ignore
    }
    Rotor(items, ShiftMem.sel ?: "s:1", onSelect = { ShiftMem.sel = it.id }, rowsWidth = .30f, title = tr("Pomak titla (sync)"), onLeft = { onBack(); true },
        onActivate = { a ->
            // OK always answers: never a silent nothing
            if (!sh.canShift) {
                if (autoOnline != null) autoOnline()
                else Toast.makeText(ctx, tr("Za ovaj film nema online titla. Pomak radi samo za online i preuzete titlove."), Toast.LENGTH_LONG).show()
                return@Rotor
            }
            // the stream's own subtitle: later (+) works directly; earlier (−) needs a subtitle file
            val step = a.id.removePrefix("s:").toLongOrNull()
            if (!sh.earlierOk && step != null && sh.totalMs + step * 1000L < 0) {
                if (autoOnline != null) autoOnline()
                else Toast.makeText(ctx, tr("Titl iz streama može samo kasnije (+). Za ranije (−) treba online ili preuzeti titl."), Toast.LENGTH_LONG).show()
                return@Rotor
            }
            when (a.id) {
                SHIFT_RESET -> { sh.reset(); Toast.makeText(ctx, tr("Titl je vraćen na zadano."), Toast.LENGTH_SHORT).show() }
                SHIFT_SYNC -> { sh.sync(); Toast.makeText(ctx, tr("Titl usklađen i snimljen za ovaj film"), Toast.LENGTH_SHORT).show() }
                else -> { val d = a.id.removePrefix("s:").toLong() * 1000L; sh.apply(d)
                    Toast.makeText(ctx, trf("Pomak %s primijenjen", signedSec(sh.totalMs + d)), Toast.LENGTH_SHORT).show() }
            }
        }) { a ->
        RotorInfo(R.drawable.lc_clock, a.label,
            when {
                !sh.canShift && autoOnline != null -> tr("Uključen je titl iz streama. OK uključuje najbolju online verziju istog jezika, pa onda biraš pomak.")
                !sh.canShift -> tr("Za ovaj film nema online titla. Pomak radi samo za online i preuzete titlove.")
                a.id == SHIFT_RESET -> tr("Titl se vraća tačno kako je bio.")
                a.id == SHIFT_SYNC -> tr("Trenutni pomak se trajno snima za ovaj film ili epizodu. Ako titl kasnije opet pobjegne, SYNC na drugom mjestu ispravlja i klizanje.")
                !sh.earlierOk -> tr("Titl iz streama: sa + dolazi kasnije, odmah i bez online titla. Ranije (−) uključuje online verziju istog jezika.")
                else -> tr("Sa + titl dolazi kasnije, sa − ranije. Svaki OK se odmah primijeni na cijeli titl i doda se na pomak.")
            },
            tr("OK · Primijeni")) { ChosenList(listOf(trf("Trenutni pomak: %s", signedSec(sh.totalMs)))) }
    }
}

private const val SHIFT_SYNC = "sync"  // i18n-ignore

object ShiftMem { var sel: String? = null }

@Composable
private fun SubSizeRotor(onBack: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val r = SubStyle.rev
    val cur = SubStyle.size()
    val items = SubStyle.SIZES.mapIndexed { i, n -> RotorItem("z:$i", tr(n), R.drawable.lc_type, check = if (i == cur) true else null) }
    Rotor(items, "z:$cur", onSelect = {}, rowsWidth = .30f, title = tr("Veličina titla"), onLeft = { onBack(); true },
        onActivate = { a -> Prefs.put("sub_size", a.id.removePrefix("z:")); SubStyle.rev++ }) { a ->
        RotorInfo(R.drawable.lc_type, a.label, tr("Veličina titla na ekranu. Vrijedi odmah i za sve filmove, serije i kanale (isto kao u Postavkama)."),
            tr("OK · Izaberi")) { ChosenList(listOf(tr(SubStyle.SIZES[SubStyle.size()]))) }
    }
}


/** the flag of a subtitle language, when the app has one */
fun subFlag(lang: String): Int? = when (lang) { "sr" -> R.drawable.flag_rs; else -> Langs.APP.firstOrNull { it.code == lang }?.flag }


/** a flag for a language the app has no picture for ("FA" → Iran); null when unknown */
fun emojiFlag(code: String): String? {
    val cc = "fa:IR fr:FR es:ES pt:PT nl:NL pl:PL cs:CZ sk:SK sl:SI hu:HU el:GR sv:SE da:DK no:NO fi:FI he:IL hi:IN ja:JP ko:KR zh:CN uk:UA mk:MK sq:AL ru:RU ar:SA tr:TR de:DE it:IT en:GB"  // i18n-ignore
        .split(' ').map { it.split(':') }.firstOrNull { it[0] == code.lowercase().take(2) }?.get(1) ?: return null
    return String(Character.toChars(0x1F1E6 + (cc[0] - 'A'))) + String(Character.toChars(0x1F1E6 + (cc[1] - 'A')))
}

/** "FA" → the language's own name from the system ("Persian"), else the code */
fun langName(code: String): String = if (code.length == 2) java.util.Locale(code.lowercase()).getDisplayLanguage(java.util.Locale(Look.lang)).ifBlank { code } .replaceFirstChar { it.uppercase() } else code
