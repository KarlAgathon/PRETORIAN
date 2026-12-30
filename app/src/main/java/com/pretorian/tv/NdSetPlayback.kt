package com.pretorian.tv

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * NEW DAWN Settings › Reprodukcija (approved set_play_player / subs / audio / freeze): PLEJER · TITLOVI · ZVUK ·
 * ZAŠTITA OD ZAMRZAVANJA. Every row is one of the player's existing settings (same keys as the old page); nothing new
 * is invented. The old page with the rarer technical options stays one step away ("Više opcija").
 */

@Composable
fun NdPlaybackTab(tab: Int, ctl: NdSetCtl) {
    // a change only redraws the page (rev is read below); the focused row stays where it is
    var rev by remember { mutableIntStateOf(0) }
    when (tab) {
        0 -> NdPlayerTab(ctl, rev) { rev++ }
        1 -> NdSubsTab(rev) { rev++ }
        2 -> NdAudioTab(rev) { rev++ }
        else -> NdFreezeTab(rev) { rev++ }
    }
}

/** the overview on the right of the category list (nothing focusable) */
@Composable
fun NdPlaybackPreview() {
    NdCardRow {
        NdCard(tr("Titlovi"), Modifier.weight(1f)) {
            NdBig(langList(Prefs.subLangs).ifBlank { "—" }, size = 20)
            T(tr(listOf("Uvijek", "Samo strani jezik", "Isključeno")[PlayOpts.subBehaviour]), 13.sp, Nd.Dim)
        }
        NdCard(tr("Zvuk"), Modifier.weight(1f)) {
            NdBig(Prefs.audioLangs.split(',').firstOrNull { it.isNotBlank() }?.let { Langs.label(it) } ?: "—", size = 20)
            T(tr(if (Prefs.bool("audio_passthrough", false)) "Dolby direktno na TV" else "zvuk preko boxa"), 13.sp, Nd.Dim)
        }
        NdCard(tr("Zaštita od zamrzavanja"), Modifier.weight(1f)) {
            NdBig(tr(if (Recover.on) "Uključena" else "Isključena"), if (Recover.on) Nd.Green else Nd.Soft, size = 20)
            T(tr(Buffer.OPTIONS[Buffer.choice]), 13.sp, Nd.Dim)
        }
    }
}

/* ------------------------------------------------------------------ PLEJER */

@Composable
private fun NdPlayerTab(ctl: NdSetCtl, rev: Int, changed: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val r0 = rev
    val ctx = LocalContext.current
    var pick by remember { mutableStateOf<String?>(null) }
    val skip3 = listOf("Dugme", "Sam preskoči", "Isključeno")
    val resume = listOf("Pitaj", "Uvijek nastavi", "Uvijek od početka")
    val players = remember { ExtPlayer.installed(ctx) }
    val slots = remember { TrailerApps.slots(ctx) }
    NdCardRow {
        NdCard(tr("Filmovi i serije"), Modifier.weight(1f), pad = 10.dp) {
            NdPick(tr("Nastavi gdje si stao"), tr(resume[Prefs.str("resume_mode", "0").toIntOrNull()?.coerceIn(0, 2) ?: 0])) { pick = "resume" }
            NdSwitch(tr("Sljedeća epizoda sama"), Prefs.bool("next_ep", true), tr("odbrojava 10 s na kraju")) { Prefs.put("next_ep", it); changed() }
            NdPick(tr("Preskoči uvod"), tr(skip3[Prefs.long("skip_intro", 0).toInt().coerceIn(0, 2)])) { pick = "intro" }
            NdPick(tr("Preskoči prethodno"), tr(skip3[Prefs.long("skip_recap", 0).toInt().coerceIn(0, 2)])) { pick = "recap" }
            NdSwitch(tr("Sljedeća epizoda kad krene odjavna špica"), Prefs.bool("skip_credits", true)) { Prefs.put("skip_credits", it); changed() }
            NdPick(tr("Premotavanje ◀ ▶"), "${Prefs.seekStep} s") { pick = "seek" }  // i18n-ignore
        }
        NdCard(tr("Slika"), Modifier.weight(1f), pad = 10.dp) {
            val fmtNow = Prefs.long("vod_fmt", 0).toInt()  // i18n-ignore
            NdPick(tr("Format slike"), tr(VOD_FORMATS.firstOrNull { it.first == fmtNow }?.second ?: "Automatski")) { pick = "fmt" }
            NdSwitch(tr("Prilagodi frekvenciju TV-a (AFR)"), Tech.afr) { Prefs.put("tech_afr", it); changed() }
            NdPick(tr("Dekoder"), tr(listOf("Automatski", "Hardverski", "Softverski")[Tech.decoder.coerceIn(0, 2)])) { pick = "dec" }
            T(tr("Drugi plejer").uppercase(), 12.sp, Nd.Dim, FontWeight.SemiBold, modifier = Modifier.padding(start = 14.dp, top = 8.dp))
            NdPick(tr("Plejer za filmove i serije"), if (!ExtPlayer.always) tr("Ugrađeni") else players.firstOrNull { it.pkg == ExtPlayer.saved }?.label ?: tr("Ugrađeni")) { pick = "ext" }
            if (slots.any { it.second != null }) NdPick(tr("Trailer otvaraj u"), slots.firstOrNull { it.second != null && it.second == Prefs.str("trailer_app") }?.first ?: tr("Automatski")) { pick = "trailer" }
        }
    }
    NdCardRow {
        NdCard(tr("TV kanali"), Modifier.weight(1f), pad = 10.dp) {
            NdSwitch(tr("Rezervni stream"), Tech.backup, tr("kanal ne radi: isti kanal iz druge aktivne liste")) { Prefs.put("tech_backup", it); changed() }
            NdSwitch(tr("Pauza živog kanala"), Tech.livePause) { Prefs.put("tech_pause", it); changed() }
            NdSwitch(tr("Premotavanje unazad"), Tech.rewind, tr("◀◀ na kanalima s arhivom (od providera)")) { Prefs.put("tech_rewind", it); changed() }
            NdSwitch(tr("Arhiva za M3U liste"), Tech.m3uCatchup) { Prefs.put("tech_m3ucatch", it); changed() }
        }
        NdCard(tr("Održavanje"), Modifier.weight(1f), pad = 10.dp) {
            NdSwitch(tr("Čišćenje baze"), Tech.dbClean) { Prefs.put("tech_dbclean", it); changed() }
            NdSwitch(tr("Praćenje dugog rada"), Tech.monitor) { Prefs.put("tech_monitor", it); changed() }
            NdLink(tr("Više opcija"), tr("Vrijeme čekanja, aktivna provjera kanala, file manager, vrati zadano"), R.drawable.lc_settings) { ctl.push("playermore") }
        }
    }
    when (pick) {
        "resume" -> NdChoice(tr("Nastavi gdje si stao"), resume, Prefs.str("resume_mode", "0").toIntOrNull() ?: 0, { pick = null }) { Prefs.put("resume_mode", it.toString()); pick = null; changed() }
        "intro" -> NdChoice(tr("Preskoči uvod"), skip3, Prefs.long("skip_intro", 0).toInt(), { pick = null }) { Prefs.put("skip_intro", it.toLong()); pick = null; changed() }
        "recap" -> NdChoice(tr("Preskoči prethodno"), skip3, Prefs.long("skip_recap", 0).toInt(), { pick = null }) { Prefs.put("skip_recap", it.toLong()); pick = null; changed() }
        "seek" -> NdChoice(tr("Premotavanje ◀ ▶"), listOf("10 s", "20 s", "30 s"), listOf(10, 20, 30).indexOf(Prefs.seekStep), { pick = null }) { Prefs.seekStep = listOf(10, 20, 30)[it]; pick = null; changed() }  // i18n-ignore
        "fmt" -> NdChoice(tr("Format slike"), VOD_FORMATS.map { it.second }, VOD_FORMATS.indexOfFirst { it.first == Prefs.long("vod_fmt", 0).toInt() }, { pick = null }) { Prefs.put("vod_fmt", VOD_FORMATS[it].first.toLong()); pick = null; changed() }
        "dec" -> NdChoice(tr("Dekoder"), listOf("Automatski", "Hardverski", "Softverski"), Tech.decoder, { pick = null }) { Prefs.put("tech_decoder", it.toLong()); pick = null; changed() }
        "ext" -> NdChoice(tr("Plejer za filmove i serije"), listOf(tr("Ugrađeni")) + players.map { it.label },
            if (!ExtPlayer.always) 0 else (players.indexOfFirst { it.pkg == ExtPlayer.saved } + 1).coerceAtLeast(0), { pick = null }) { i ->
            if (i == 0) ExtPlayer.always = false else { ExtPlayer.saved = players[i - 1].pkg; ExtPlayer.always = true }; pick = null; changed() }
        "trailer" -> {
            val ok = slots.filter { it.second != null }
            NdChoice(tr("Trailer otvaraj u"), listOf(tr("Automatski")) + ok.map { it.first }, (ok.indexOfFirst { it.second == Prefs.str("trailer_app") } + 1).coerceAtLeast(0), { pick = null }) { k ->
                Prefs.put("trailer_app", if (k == 0) "" else ok[k - 1].second ?: ""); pick = null; changed() }
        }
    }
}

/* ------------------------------------------------------------------ TITLOVI */

/** a numbered language row with its flag */
@Composable
private fun NdLangLine(n: Int, code: String, note: String?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        T("$n.", 15.sp, Nd.Soft)
        Langs.of(code)?.flag?.let { Image(painterResource(it), null, Modifier.size(28.dp, 19.dp).clip(Rnd(3.dp))) }
        T(Langs.label(code), 15.sp, Nd.Text, modifier = Modifier.weight(1f))
        if (note != null) T(note, 13.sp, Nd.Dim)
    }
}

@Composable
private fun NdSubsTab(rev: Int, changed: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val r0 = rev
    var pick by remember { mutableStateOf<String?>(null) }
    var keyAsk by remember { mutableStateOf<String?>(null) }
    val subs = Prefs.subLangs.split(',').filter { it.isNotBlank() }
    NdCardRow {
        NdCard(tr("Moji jezici titla · redom kako se biraju"), Modifier.weight(1f), pad = 10.dp) {
            if (subs.isEmpty()) NdEmpty(tr("Nijedan jezik — titl od providera."))
            subs.forEachIndexed { i, c -> NdLangLine(i + 1, c, if (i == 0) tr("glavni") else null) }
            NdPick(tr("Dodaj jezik ili promijeni redoslijed"), null, R.drawable.lc_plus) { pick = "langs" }
            T(tr("Kako se bira titl").uppercase(), 12.sp, Nd.Dim, FontWeight.SemiBold, modifier = Modifier.padding(start = 14.dp, top = 8.dp))
            NdPick(tr("Titl se uključuje sam"), tr(listOf("Uvijek", "Samo strani jezik", "Isključeno")[PlayOpts.subBehaviour])) { pick = "behav" }
            NdSwitch(tr("Titlovi se pomjeraju uz listu"), Prefs.bool("sub_shift", true)) { Prefs.put("sub_shift", it); changed() }
        }
        NdCard(tr("Izgled titla · pregled uživo"), Modifier.weight(1f), pad = 10.dp) {
            NdSubPreview()
            NdPick(tr("Veličina"), tr(SubStyle.SIZES[SubStyle.size()])) { pick = "size" }
            NdPick(tr("Izgled"), tr(listOf("Sjena", "Okvir", "Tamna pozadina")[Prefs.str("sub_style", "0").toIntOrNull()?.coerceIn(0, 2) ?: 0])) { pick = "style" }
            NdPick(tr("Font"), SubStyle.FONTS[SubStyle.font()].first) { pick = "font" }
        }
    }
    NdCardRow {
        NdCard(tr("Online izvori"), Modifier.weight(1.2f), pad = 10.dp) {
            NdPick("OpenSubtitles", if (Prefs.osKey.isBlank()) tr("Nije unesen") else "••••" + Prefs.osKey.takeLast(4)) { keyAsk = "os" }  // i18n-ignore
            NdPick("SubDL", if (Prefs.subdlKey.isBlank()) tr("Nije unesen") else "••••" + Prefs.subdlKey.takeLast(4)) { keyAsk = "subdl" }  // i18n-ignore
            T(tr("besplatan API ključ s profila na stranici servisa; ostaje samo na ovom TV-u"), 12.sp, Nd.Dim, maxLines = 2, modifier = Modifier.padding(start = 14.dp))
        }
        NdCard(tr("Pomak"), Modifier.weight(1f), focusable = true) {
            T(tr("Titl kasni ili žuri — podešava se u gledanju (Titlovi › Pomak titla, −30 do +30 s)."), 13.sp, Nd.Soft, maxLines = 4)
        }
    }
    when (pick) {
        "langs" -> LangOrderPicker("Jezici titla", subs, onDismiss = { pick = null }) { Prefs.subLangs = it.joinToString(","); if (it.isNotEmpty() && PlayOpts.subBehaviour == 2) PlayOpts.setSubBehaviour(0); pick = null; changed() }
        "behav" -> NdChoice(tr("Titl se uključuje sam"), listOf("Uvijek", "Samo strani jezik", "Isključeno"), PlayOpts.subBehaviour, { pick = null }) { PlayOpts.setSubBehaviour(it); pick = null; changed() }
        "size" -> NdChoice(tr("Veličina"), SubStyle.SIZES, SubStyle.size(), { pick = null }) { Prefs.put("sub_size", it.toString()); SubStyle.rev++; pick = null; changed() }
        "style" -> NdChoice(tr("Izgled"), listOf("Sjena", "Okvir", "Tamna pozadina"), Prefs.str("sub_style", "0").toIntOrNull() ?: 0, { pick = null }) { Prefs.put("sub_style", it.toString()); SubStyle.rev++; pick = null; changed() }
        "font" -> NdChoice(tr("Font"), SubStyle.FONTS.map { it.first }, SubStyle.font(), { pick = null }) { Prefs.put("sub_font", it.toLong()); SubStyle.rev++; pick = null; changed() }
    }
    // the key is kept only on this TV and sent only to its own service; never logged or exported
    keyAsk?.let { k ->
        TextDialog(if (k == "os") "OpenSubtitles.com ključ" else "SubDL ključ", "API ključ", if (k == "os") Prefs.osKey else Prefs.subdlKey,  // i18n-ignore
            onDismiss = { keyAsk = null }) { v -> if (k == "os") Prefs.osKey = v else Prefs.subdlKey = v; SmartSubs.forget(); keyAsk = null; changed() }
    }
}

/** a sample line drawn with the chosen size, look and font over a soft picture */
@Composable
internal fun NdSubPreview() {
    @Suppress("UNUSED_VARIABLE") val r = SubStyle.rev
    val style = Prefs.str("sub_style", "0").toIntOrNull() ?: 0
    val fam = when (SubStyle.FONTS[SubStyle.font()].second) { "serif" -> FontFamily.Serif; "monospace" -> FontFamily.Monospace; "casual" -> FontFamily.Cursive; else -> FontFamily.SansSerif }  // i18n-ignore
    Box(Modifier.fillMaxWidth().height(130.dp).clip(Rnd(10.dp)).background(Brush.linearGradient(listOf(Color(0xFF3B4A5C), Color(0xFF8A6E55)))), contentAlignment = Alignment.BottomCenter) {
        val txt = tr("Sad ću malo pojačati vatru.")
        val size = (17f * SubStyle.SCALE[SubStyle.size()]).sp
        val ts = TextStyle(fontFamily = fam, fontSize = size, color = Color.White, fontWeight = if (SubStyle.FONTS[SubStyle.font()].second.endsWith("medium")) FontWeight.Medium else FontWeight.Normal,  // i18n-ignore
            shadow = if (style == 0 || style == 1) Shadow(Color.Black, blurRadius = if (style == 0) 6f else 2f) else null)
        Box(Modifier.padding(bottom = 12.dp).then(if (style == 2) Modifier.background(Color(0xB3000000), Rnd(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp) else Modifier)) {
            androidx.compose.material3.Text(txt, style = ts, maxLines = 2)
        }
    }
}

/* ------------------------------------------------------------------ ZVUK */

@Composable
private fun NdAudioTab(rev: Int, changed: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val r0 = rev
    var pick by remember { mutableStateOf(false) }
    val langs = listOf("bs", "hr", "sr", "en", "de", "tr", "it", "ro", "bg", "ar", "ru")
    val audOrder = listOf("en", "bs", "de", "hr", "sr") + langs.filter { it !in listOf("en", "bs", "de", "hr", "sr") }
    val audCur = (if (Prefs.bool("audio_default")) null else Prefs.audioLangs.split(',').firstOrNull { it.isNotBlank() && it in audOrder })
    NdCardRow {
        NdCard(tr("Moj jezik zvuka"), Modifier.weight(1f), pad = 10.dp) {
            if (audCur == null) NdEmpty(tr("zvuk providera")) else NdLangLine(1, audCur, tr("glavni"))
            NdPick(tr("Jezik zvuka"), audCur?.let { Langs.label(it) } ?: tr("od providera")) { pick = true }
            T(tr("Ako ga film ili kanal nema, svira zvuk providera; u plejeru se uvijek može izabrati bilo koji zvuk."), 12.sp, Nd.Dim, maxLines = 3, modifier = Modifier.padding(start = 14.dp))
        }
        NdCard(tr("Zvučnici"), Modifier.weight(1f), pad = 10.dp) {
            NdSwitch(tr("Dolby / DTS direktno na TV"), Prefs.bool("audio_passthrough", false)) { Prefs.put("audio_passthrough", it); changed() }
            NdSwitch(tr("FFmpeg zvuk kad box nema dekoder"), Tech.ffmpeg) { Prefs.put("tech_ffmpeg", it); changed() }
            NdSwitch(tr("Pomak zvuka po kanalu"), Tech.audioDelay, tr("u plejeru: Više › Pomak zvuka")) { Prefs.put("tech_adelay", it); changed() }
            T(tr("Uključi Dolby samo ako TV ili soundbar zna Dolby — inače neki kanali ostanu bez zvuka."), 12.sp, Nd.Dim, maxLines = 3, modifier = Modifier.padding(start = 14.dp, top = 4.dp))
        }
    }
    if (pick) NdChoice(tr("Jezik zvuka"), audOrder.map { Langs.label(it) }, audOrder.indexOf(audCur ?: "en").coerceAtLeast(0), { pick = false }) { i ->
        Prefs.put("audio_default", false); Prefs.audioLangs = audOrder[i]; pick = false; changed() }
}

/* ------------------------------------------------------------------ ZAŠTITA OD ZAMRZAVANJA */

@Composable
private fun NdFreezeTab(rev: Int, changed: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val r0 = rev
    var pick by remember { mutableStateOf<String?>(null) }
    val now = System.currentTimeMillis(); val week = 7 * 86_400_000L
    val ev = remember(StreamLog.rev) { StreamLog.events() }
    val fz = ev.count { it.kind == "freeze" && now - it.t < week }
    val ok = ev.count { it.kind == "ok" && now - it.t < week }.coerceAtMost(fz)
    NdCardRow {
        NdCard(tr("Kad slika stane"), Modifier.weight(1f), pad = 10.dp) {
            NdSwitch(tr("Zaštita uključena"), Recover.on, tr("zamrznut ili prekinut stream se tiho ponovo spoji")) { Prefs.put("recover_on", it); changed() }
            if (Recover.on) {
                NdPick(tr("Čekaj prije popravke"), if (Recover.choice == 0) tr("Automatski") + " · " + (NetProfile.autoWait / 1000) + " s" else tr(Recover.OPTIONS[Recover.choice])) { pick = "wait" }  // i18n-ignore
                NdPick(tr("Ako ne proradi"), tr(Recover.FAIL_OPTIONS[Recover.ifFail])) { pick = "fail" }
                NdSwitch(tr("Najbolji kvalitet prvi"), Recover.bestFirst) { Prefs.put("recover_best", it); changed() }
                NdSwitch(tr("Pokaži šta se dešava"), Recover.showSteps, tr("mala oznaka gore desno dok se kanal ponovo spaja")) { Prefs.put("recover_steps", it); changed() }
            }
            NdPick(tr("Bafer (video unaprijed)"), if (Buffer.choice == 0) tr("Automatski") + " · " + NetProfile.autoBuffer + " MB" else tr(Buffer.OPTIONS[Buffer.choice])) { pick = "buf" }  // i18n-ignore
        }
        NdCard(tr("Kako to izgleda"), Modifier.weight(1f), focusable = true) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(tr("slika stala"), tr("spajam 1/4"), tr("drugi izvor"), tr("radi")).forEachIndexed { i, s ->
                    if (i > 0) T("→", 13.sp, Nd.Dim)  // i18n-ignore
                    Box(Modifier.weight(1f).clip(Rnd(8.dp)).border(1.dp, if (i == 3) Nd.Green else Nd.Line, Rnd(8.dp)).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        T(s, 12.sp, Nd.Text, maxLines = 1) }
                }
            }
            T(tr("Uvijek se prvo zatvori stari tok — provajder dozvoljava samo jednu vezu, nikad dvije odjednom."), 13.sp, Nd.Soft, maxLines = 3)
            T(tr("Zadnjih 7 dana").uppercase(), 12.sp, Nd.Dim, FontWeight.SemiBold)
            NdBig(if (fz == 0) "—" else "$ok / $fz", if (fz > 0 && ok * 10 >= fz * 8) Nd.Green else Nd.Text)
            T(if (fz == 0) tr("nije bilo zastoja") else tr("zastoja popravljeno samo"), 13.sp, Nd.Dim)
        }
    }
    when (pick) {
        "wait" -> NdChoice(tr("Čekaj prije popravke"), Recover.SHOWN.map { Recover.OPTIONS[it] }, Recover.SHOWN.indexOf(Recover.choice), { pick = null }) { Prefs.put("recover_wait2", Recover.SHOWN[it].toLong()); pick = null; changed() }
        "fail" -> NdChoice(tr("Ako ne proradi"), Recover.FAIL_OPTIONS, Recover.ifFail, { pick = null }) { Prefs.put("recover_fail", it.toLong()); pick = null; changed() }
        "buf" -> NdChoice(tr("Bafer (video unaprijed)"), Buffer.OPTIONS, Buffer.choice, { pick = null }) { Prefs.put("buffer_mb", it.toLong()); pick = null; changed() }
    }
}
