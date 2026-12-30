package com.pretorian.tv

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.focusable
import androidx.activity.compose.BackHandler

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay



/* ---------------------------------------------------------------- Jezik */

@Composable
internal fun LanguageV2() {
    // owner 30.11.: the languages are the rotor (never a grid of cards); the media-description options follow on the same rotor
    val ctx = LocalContext.current
    var rev by remember { mutableIntStateOf(0) }
    var child by remember { mutableStateOf<String?>(null) }
    androidx.activity.compose.BackHandler(enabled = child != null) { child = null }
    val metaOpts = listOf("auto") + Langs.MEDIA.map { it.code }
    val metaNames = listOf(tr("Kao aplikacija")) + Langs.MEDIA.map { it.native }
    key(rev, Look.code, child) {
        if (child == "meta") {
            val curM = metaOpts.indexOf(Prefs.metaLang).coerceAtLeast(0)
            Rotor(metaOpts.mapIndexed { i, k -> RotorItem("m:$k", metaNames[i], check = i == curM) }, "m:" + metaOpts[curM], onSelect = {},
                title = tr("Opisi filmova i serija"), rowsWidth = .44f,
                onActivate = { ri -> Prefs.metaLang = ri.id.removePrefix("m:"); child = null; rev++ },
                onLeft = { child = null; true })
        } else {
            val flagLead: (Int) -> (@Composable (androidx.compose.ui.unit.Dp) -> Unit) = { flag -> { d ->
                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(flag), null,
                    Modifier.size(d * 1.2f, d * .8f).clip(Rnd(3.dp)), contentScale = androidx.compose.ui.layout.ContentScale.Crop) } }
            val items = Langs.APP.map { l -> RotorItem("lang:" + l.code, l.native, lead = flagLead(l.flag), check = l.code == Look.code) } +
                RotorItem("meta", tr("Opisi filmova i serija"), R.drawable.lc_file_text, chevron = true) +
                RotorItem("auto", tr("Automatski prevedi opise"), R.drawable.lc_sparkles)
            Rotor(items, LangMem.sel ?: ("lang:" + Look.code), onSelect = { LangMem.sel = it.id }, title = tr("Jezik"), rowsWidth = .44f,
                onActivate = { ri ->
                    when {
                        ri.id.startsWith("lang:") -> { setAppLang(ctx, ri.id.removePrefix("lang:")); rev++ }
                        ri.id == "meta" -> child = "meta"
                        ri.id == "auto" -> { Prefs.put("auto_translate", !AutoTranslate.on); rev++ }
                    }
                },
            ) { ri ->
                val l = Langs.APP.firstOrNull { "lang:" + it.code == ri.id }
                // owner 30.11. (S-09): the big flag, the native name, a sentence in THAT language, and the real active state
                if (l != null) Column(Modifier.fillMaxSize().padding(start = 12.dp, end = 24.dp), verticalArrangement = Arrangement.Center) {
                    Flag(l.flag, 140)
                    Spacer(Modifier.height(18.dp))
                    T(l.native, 34.sp, Rot.Text, FontWeight.SemiBold, maxLines = 1)
                    T(Langs.label(l.code), 17.sp, Rot.Soft, maxLines = 1)
                    Spacer(Modifier.height(12.dp))
                    val act = l.code == Look.code
                    T(LANG_SAY[l.code]?.let { if (act) it.first else it.second } ?: "", 18.sp, Rot.Text, maxLines = 3)
                    Spacer(Modifier.height(18.dp))
                    if (act) Row(Modifier.border(1.5.dp, C.Green, Rnd(6.dp)).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Ico(R.drawable.lc_check, 20.dp, C.Green); Spacer(Modifier.width(10.dp)); T(tr("Aktivan jezik"), 17.sp, C.Green, FontWeight.SemiBold)
                    } else T(tr("OK aktivira"), 14.sp, Rot.Soft)
                }
                else if (ri.id == "meta") RotorInfo(R.drawable.lc_languages, ri.label, tr("Jezik naslova i opisa filmova i serija."), tr("OK · Otvori")) {
                    ChosenList(listOf(metaNames[metaOpts.indexOf(Prefs.metaLang).coerceAtLeast(0)])) }
                else RotorInfo(R.drawable.lc_sparkles, ri.label, tr("Opisi kojih nema na tvom jeziku prevode se automatski."), tr("OK · Uključi / isključi")) {
                    ChosenList(listOf(tr(if (AutoTranslate.on) "Uključeno" else "Isključeno"))) }
            }
        }
    }
}

object LangMem { var sel: String? = null }

/** owner 30.11.: each app language says, in itself, that it is the active one — or how to choose it */
private val LANG_SAY: Map<String, Pair<String, String>> = mapOf(
    "bs" to Pair("Ovo je trenutno odabrani jezik.", "Pritisni OK da izabereš ovaj jezik."),  // i18n-ignore
    "hr" to Pair("Ovo je trenutačno odabrani jezik.", "Pritisni OK za odabir ovog jezika."),  // i18n-ignore
    "sr" to Pair("Ово је тренутно изабрани језик.", "Притисни ОК да изабереш овај језик."),  // i18n-ignore
    "sr-Latn" to Pair("Ovo je trenutno izabrani jezik.", "Pritisni OK da izabereš ovaj jezik."),  // i18n-ignore
    "en" to Pair("This is the currently selected language.", "Press OK to select this language."),  // i18n-ignore
    "de" to Pair("Dies ist die aktuell ausgewählte Sprache.", "Drücke OK, um diese Sprache zu wählen."),  // i18n-ignore
    "tr" to Pair("Şu anda seçili dil budur.", "Bu dili seçmek için OK'e bas."),  // i18n-ignore
    "it" to Pair("Questa è la lingua attualmente selezionata.", "Premi OK per scegliere questa lingua."),  // i18n-ignore
    "bg" to Pair("Това е текущо избраният език.", "Натисни OK, за да избереш този език."),  // i18n-ignore
    "ro" to Pair("Aceasta este limba selectată acum.", "Apasă OK pentru a alege această limbă."),  // i18n-ignore
    "ar" to Pair("هذه هي اللغة المختارة حاليًا.", "اضغط OK لاختيار هذه اللغة."),  // i18n-ignore
    "ru" to Pair("Это текущий выбранный язык.", "Нажми OK, чтобы выбрать этот язык."),  // i18n-ignore
)

/* ---------------------------------------------------------------- Izgled */


/* ---------------------------------------------------------------- Plejer */

@Composable
internal fun PlayerV2(openSub: (String) -> Unit) {
    val ctx = LocalContext.current
    var rev by remember { mutableIntStateOf(0) }
    var keyAsk by remember { mutableStateOf<String?>(null) }
    val langs = listOf("bs", "hr", "sr", "en", "de", "tr", "it", "ro", "bg", "ar", "ru")
    key(rev) {
        SetPage("Plejer") {
            // owner 30.11.: no preview box between the rows — only names on the arc
            SetSection("Titlovi")
            SetSwitch("Uključi titlove sami", "ugrađeni, na tvom jeziku", Prefs.autoSubs) { Prefs.autoSubs = it }
            // several languages at once: the player takes the first one the film or channel has; none ticked = provider default
            val subOn = if (!Prefs.autoSubs) emptyList() else Prefs.subLangs.split(',').filter { it.isNotBlank() && it in langs }
            SetMulti("Jezik titla", "više odjednom · ništa = od providera", langs.map { Langs.label(it) }, subOn.map { langs.indexOf(it) }.toSet(), all = false) { s2 ->
                val keep = subOn.filter { langs.indexOf(it) in s2 }; val added = s2.sorted().map { langs[it] }.filter { it !in keep }
                if (s2.isEmpty()) Prefs.autoSubs = false else { Prefs.autoSubs = true; Prefs.subLangs = (keep + added).joinToString(",") }
                rev++
            }
            SetDrop("Veličina titla", tr("Isto se bira i u plejeru: Titlovi › Veličina titla."), SubStyle.SIZES, SubStyle.size(), new = true) { Prefs.put("sub_size", it.toString()); SubStyle.rev++; rev++ }
            SetSwitch("Titlovi se pomjeraju uz listu", "kad je otvorena lista kanala ili vodič, titl ide u slobodni dio slike", Prefs.bool("sub_shift", true)) { Prefs.put("sub_shift", it); rev++ }
            SetDrop("Izgled titla", null, listOf("Sjena", "Okvir", "Tamna pozadina"), Prefs.str("sub_style", "0").toIntOrNull() ?: 0, new = true) { Prefs.put("sub_style", it.toString()); rev++ }
            SetRow("Kašnjenje titla", tr("Podešava se u plejeru: Titlovi › Pomak titla (−30 do +30 s, vrati na zadano)."), tr("u plejeru"), new = true) {}
            // owner 30.11.: more online sources — only services that really give a personal API key (free account)
            SetSection("Online titlovi")
            SetRow("OpenSubtitles.com ključ", "besplatan API ključ s opensubtitles.com (profil › API)", if (Prefs.osKey.isBlank()) tr("Nije unesen") else "••••" + Prefs.osKey.takeLast(4)) { keyAsk = "os" }  // i18n-ignore
            SetRow("SubDL ključ", "besplatan API ključ s subdl.com (panel › API)", if (Prefs.subdlKey.isBlank()) tr("Nije unesen") else "••••" + Prefs.subdlKey.takeLast(4)) { keyAsk = "subdl" }  // i18n-ignore
            SetSection("Zvuk")
            // owner directive S-07: exactly one default audio language (English first); the player still offers every track by hand
            val audOrder = listOf("en", "bs", "de", "hr", "sr") + langs.filter { it !in listOf("en", "bs", "de", "hr", "sr") }
            val audCur = (if (Prefs.bool("audio_default")) null else Prefs.audioLangs.split(',').firstOrNull { it.isNotBlank() && it in audOrder }) ?: "en"
            SetDrop("Jezik zvuka", tr("Jedan zadani jezik zvuka. Ako ga film ili kanal nema, svira zvuk providera; u plejeru se uvijek može izabrati bilo koji zvuk."),
                audOrder.map { Langs.label(it) }, audOrder.indexOf(audCur).coerceAtLeast(0)) { i ->
                Prefs.put("audio_default", false); Prefs.audioLangs = audOrder[i]; rev++
            }
            SetSwitch("Dolby zvuk direktno na TV (passthrough)", "ako neki kanali nemaju zvuk, ostavi isključeno", Prefs.bool("audio_passthrough", false)) { Prefs.put("audio_passthrough", it) }
            SetSwitch("Ugrađeni dekoder zvuka (FFmpeg)", "AC3, E-AC3, MP2, DTS kad ih box nema · pomaže kad kanal nema zvuka", Tech.ffmpeg, new = true) { Prefs.put("tech_ffmpeg", it); rev++ }
            SetSwitch("Pomak zvuka", "u plejeru: Više › Pomak zvuka · pamti se po kanalu", Tech.audioDelay, new = true) { Prefs.put("tech_adelay", it); rev++ }
            SetSection("Slika i dekoder")
            SetSwitch("Automatska frekvencija (AFR)", "TV prelazi na 24/25/50/60 Hz po videu · ekran može na tren pocrniti", Tech.afr, new = true) { Prefs.put("tech_afr", it); rev++ }
            SetDrop("Dekoder slike", "Softverski troši više procesora (ne za slabe boxove)", listOf("Automatski", "Hardverski", "Softverski"), Tech.decoder, new = true) { Prefs.put("tech_decoder", it.toLong()); rev++ }
            SetSection("Kanali uživo")
            SetSwitch("Rezervni stream", "kanal ne radi: isti kanal iz druge aktivne liste", Tech.backup, new = true) { Prefs.put("tech_backup", it); rev++ }
            SetSwitch("Pauza živog kanala", "pauza čuva ono što dolazi u memoriji plejera", Tech.livePause, new = true) { Prefs.put("tech_pause", it); rev++ }
            SetSwitch("Premotavanje unazad", "◀◀ na kanalima s arhivom (od providera)", Tech.rewind, new = true) { Prefs.put("tech_rewind", it); rev++ }
            SetSwitch("Arhiva za M3U liste", "kad lista ima catchup oznake", Tech.m3uCatchup, new = true) { Prefs.put("tech_m3ucatch", it); rev++ }
            SetSection("Održavanje")
            SetSwitch("Čišćenje baze", "stari program i obrisane liste se brišu sami · jednom sedmično se baza sabije", Tech.dbClean, new = true) { Prefs.put("tech_dbclean", it); rev++ }
            SetSwitch("Praćenje dugog rada", "memorija i procesor svake minute · Dijagnostika › Dugi rad · troši malo resursa", Tech.monitor, new = true) { Prefs.put("tech_monitor", it); rev++ }
            SetSection("Stream i bafer")
            SetSwitch(if (Nd.on) "Zaštita od zamrzavanja" else "Automatski oporavak", "zamrznut ili prekinut stream se tiho ponovo spoji", Recover.on) { Prefs.put("recover_on", it); rev++ }
            if (Recover.on) SetDrop(if (Nd.on) "Kad stane čekaj" else "Reaguj nakon", if (Recover.choice == 0) tr("Automatski") + ": " + (NetProfile.autoWait / 1000) + " s · " + NetProfile.why() else "bez slike, vremena ili podataka",
                Recover.SHOWN.map { Recover.OPTIONS[it] }, Recover.SHOWN.indexOf(Recover.choice).coerceAtLeast(0), new = true) { Prefs.put("recover_wait2", Recover.SHOWN[it].toLong()); rev++ }
            if (Recover.on && Nd.on) {
                SetDrop("Ako ne ide", "isti kanal iz drugog izvora · nikad više veza odjednom", Recover.FAIL_OPTIONS, Recover.ifFail, new = true) { Prefs.put("recover_fail", it.toLong()); rev++ }
                SetSwitch("Najbolji kvalitet prvi", "prvo izvor najboljeg kvaliteta koji je zadnji radio", Recover.bestFirst, new = true) { Prefs.put("recover_best", it); rev++ }
                SetSwitch("Pokaži šta se dešava", "mala oznaka gore desno dok se kanal ponovo spaja", Recover.showSteps, new = true) { Prefs.put("recover_steps", it); rev++ }
            }
            SetDrop("Bafer (video unaprijed)", if (Buffer.choice == 0) tr("Automatski") + ": " + NetProfile.autoBuffer + " MB · " + NetProfile.why() else "veći = manje zastoja, više memorije",  // i18n-ignore
                Buffer.OPTIONS, Buffer.choice, new = true, note = tr("Vrijedi od sljedećeg pokretanja kanala ili filma.")) { Prefs.put("buffer_mb", it.toLong()); rev++ }
            SetSection("Kontrole")
            SetDrop("Preskok ◀ ▶", null, listOf("10 s", "20 s", "30 s"), listOf(10, 20, 30).indexOf(Prefs.seekStep).coerceAtLeast(0)) { Prefs.seekStep = listOf(10, 20, 30)[it]; rev++ }
            SetDrop("Nastavi gdje si stao", null, listOf("Pitaj", "Uvijek nastavi", "Uvijek od početka"), Prefs.str("resume_mode", "0").toIntOrNull() ?: 0, new = true) {
                Prefs.put("resume_mode", it.toString()); rev++
            }
            SetSection("Serije")
            SetSwitch("Sljedeća epizoda sama", "odbrojava 10 s na kraju", Prefs.bool("next_ep", true)) { Prefs.put("next_ep", it) }
            // learned per series the first time you skip: then at the right second in every episode
            SetDrop("Preskoči prethodno", "„Previously on…“ na početku epizode, uči se za svaku seriju", listOf("Dugme", "Sam preskoči", "Isključeno"),
                    Prefs.long("skip_recap", 0).toInt().coerceIn(0, 2)) { Prefs.put("skip_recap", it.toLong()) }
                SetDrop("Preskoči uvod", "aplikacija nauči gdje je uvod u svakoj seriji", listOf("Dugme", "Sam preskoči", "Isključeno"),
                Prefs.long("skip_intro", 0).toInt()) { Prefs.put("skip_intro", it.toLong()); rev++ }
            SetSwitch("Sljedeća epizoda kad krene odjavna špica", "⏭ ili OK na kraju zapamti gdje špica počinje", Prefs.bool("skip_credits", true)) { Prefs.put("skip_credits", it) }
            SetSection("Trailer")
            // picked once here; the Trailer button then opens straight in this app
            // always the same list: Automatic, YouTube, SmartTube, TizenTube – the ones not installed are grey
            val slots = remember { TrailerApps.slots(ctx) }
            val auto = TrailerApps.chosen(ctx)
            val curPkg = Prefs.str("trailer_app")
            val sel = slots.indexOfFirst { it.second != null && it.second == curPkg } + 1
            SetDrop("Trailer otvaraj u", if (slots.all { it.second == null }) "nijedna YouTube aplikacija nije instalirana" else "bez pitanja, jednim klikom",
                listOf(tr("Automatski") + (slots.firstOrNull { it.second != null && it.second == auto }?.let { " · " + it.first } ?: "")) + slots.map { it.first },
                sel.coerceAtLeast(0), disabled = slots.indices.filter { slots[it].second == null }.map { it + 1 }.toSet()) { k ->
                Prefs.put("trailer_app", if (k == 0) "" else slots[k - 1].second ?: ""); rev++
            }
            // Phase A: the technical player options live one level down, in "Više opcija" (no Basic/Advanced mode)
            SetRow("Više opcija", "Vanjski plejer, jezici titla i zvuka, file manager", arrow = "›") { openSub("playermore") }
            ResetSection("Plejer", listOf("sub_size", "sub_style", "recover_on", "recover_wait2", "buffer_mb", "zap_updown", "resume_mode", "next_ep", "trailer_app", "audio_passthrough")) { rev++ }
        }
    }
    // the key is kept only on this TV and sent only to its own service; never logged or exported
    keyAsk?.let { k ->
        TextDialog(if (k == "os") "OpenSubtitles.com ključ" else "SubDL ključ", "API ključ", if (k == "os") Prefs.osKey else Prefs.subdlKey,  // i18n-ignore
            onDismiss = { keyAsk = null }) { v -> if (k == "os") Prefs.osKey = v else Prefs.subdlKey = v; SmartSubs.forget(); keyAsk = null; rev++ }
    }
}


/** Settings › Reprodukcija › Plejer › Više opcija: the technical player options (moved here unchanged from "Napredno"). */
@Composable
internal fun PlayerMoreV2() {
    val ctx = LocalContext.current
    var rev by remember { mutableIntStateOf(0) }
    key(rev) {
        SetPage("Više opcija") {
            var askReset by remember { mutableStateOf(false) }
            SetDrop("Vrijeme čekanja na vezu", "Koliko dugo plejer čeka server prije novog pokušaja", PlayOpts.TIMEOUTS.map { if (it == 0) tr("Automatski") else "$it s" },  // i18n-ignore
                PlayOpts.TIMEOUTS.indexOf(PlayOpts.timeout).coerceAtLeast(0)) { Prefs.put("conn_timeout", PlayOpts.TIMEOUTS[it].toLong()); rev++ }
            SetDrop("Titlovi", "Kada se titl uključuje sam", listOf(tr("Uvijek"), tr("Samo strani jezik"), tr("Isključeno")), PlayOpts.subBehaviour) { PlayOpts.setSubBehaviour(it); rev++ }
            // 3.0 provider protection: off = passive (lamps only from what you watch)
            SetSwitch("Aktivna provjera kanala", "isključeno po defaultu · uključi samo ako provider dozvoljava više konekcija · najviše 30 na sat", Prefs.bool("ch_probe_active", false)) { Prefs.put("ch_probe_active", it); rev++ }
            SetRow("Vrati postavke reprodukcije", "Playliste, EPG, favoriti i historija ostaju") { askReset = true }
            if (askReset) SetConfirm(tr("Vratiti postavke reprodukcije?"), tr("Plejer, zvuk, titlovi i stream vraćaju se na zadane vrijednosti."), tr("Vrati"),
                onCancel = { askReset = false }) { PlayOpts.reset(); askReset = false; rev++ }
            val players = remember { ExtPlayer.installed(ctx) }
            SetDrop("Plejer", "za filmove i serije", listOf(tr("Ugrađeni")) + players.map { it.label },
                if (!ExtPlayer.always) 0 else (players.indexOfFirst { it.pkg == ExtPlayer.saved } + 1).coerceAtLeast(0)) { i ->
                if (i == 0) ExtPlayer.always = false else { ExtPlayer.saved = players[i - 1].pkg; ExtPlayer.always = true }; rev++
            }
            var langEdit by remember { mutableStateOf<String?>(null) }
            SetRow("Jezici titlova po redu", "prvi koji postoji se uključi", langList(Prefs.subLangs)) { langEdit = "sub" }
            SetRow("Jezici zvuka po redu", "prvi koji postoji se uključi", langList(Prefs.audioLangs)) { langEdit = "audio" }
            val fm = listOf("" to tr("Pitaj svaki put"), "builtin" to tr("Ugrađeni")) + FileAccess.pickers(ctx).map { it.pkg to it.label }
            SetDrop("File manager", "za titlove i backup s USB-a", fm.map { it.second }, fm.indexOfFirst { it.first == FileAccess.app }.coerceAtLeast(0)) { FileAccess.app = fm[it].first; rev++ }
            when (langEdit) {
                "sub" -> LangOrderPicker("Jezici titla", Prefs.subLangs.split(',').filter { it.isNotBlank() }, onDismiss = { langEdit = null; SetFocus.tick++ }) { Prefs.subLangs = it.joinToString(","); langEdit = null; rev++ }
                "audio" -> LangOrderPicker("Jezici zvuka", (if (Prefs.bool("audio_default")) emptyList() else Prefs.audioLangs.split(',').filter { it.isNotBlank() }), single = true, onDismiss = { langEdit = null; SetFocus.tick++ }) { Prefs.put("audio_default", false); Prefs.audioLangs = it.take(1).joinToString(","); langEdit = null; rev++ }
            }
        }
    }
}

/* ---------------------------------------------------------------- Sport */

@Composable
internal fun RemindersV2(nav: Nav) {
    var rev by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf<Reminder?>(null) }
    key(rev, Reminders.rev) {
        SetPage("Podsjetnici") {
            val all = Reminders.all().filter { it.start > System.currentTimeMillis() - 3600_000L }.sortedBy { it.start }
            SetSection(trf("Nadolazeći · %s", all.size))
            if (all.isEmpty()) T("Nema podsjetnika. U TV vodiču ili Sportu: OK na emisiji › Podsjeti me.", 12.sp, C.Muted, maxLines = 2)
            all.forEach { r ->
                SetRow(r.title, java.text.SimpleDateFormat("EEE d. M. HH:mm", appLocale()).format(java.util.Date(r.start)) + (r.channelName?.let { " · $it" } ?: ""), arrow = "›",
                    onLong = { menu = r }) { menu = r }
            }
            SetSection("Kad dođe vrijeme")
            SetDrop("Šta da uradi", null, listOf("Prikaži obavijest", "Prebaci na kanal sam"), Reminders.action) { Reminders.action = it; rev++ }
            // several times for the same show or match, e.g. 30 min (get ready) and 5 min (switch on)
            val offs = listOf(60, 30, 15, 5, 0)
            SetMulti("Podsjeti me", "više odjednom · emisije i utakmice", listOf("1 h prije", "30 min prije", "15 min prije", "5 min prije", "Na početku"),
                offs.indices.filter { offs[it] in Reminders.offsets() }.toSet(), all = false, new = true) { set ->
                Reminders.setOffsets(set.sorted().map { offs[it] }); rev++
            }
            SetSwitch("Utakmice koje pratiš", "same dobiju podsjetnik prije početka", Prefs.str("sport_team_remind", "1") != "0") { Prefs.put("sport_team_remind", if (it) "1" else "0"); rev++ }
            SetSection("Ostalo")
            SetDrop("Kad je aplikacija zatvorena", "ne radi na svim uređajima", listOf("Otvori aplikaciju", "Ništa"), if (Reminders.wake) 0 else 1, new = true) { Reminders.wake = it == 0; rev++ }
            SetDrop("Stari podsjetnici", null, listOf("Obriši nakon 1 dan", "Obriši nakon 7 dana", "Obriši odmah"),
                listOf(24, 168, 1).indexOf(Prefs.str("rem_keep", "24").toIntOrNull() ?: 24).coerceAtLeast(0), new = true) { Prefs.put("rem_keep", listOf(24, 168, 1)[it].toString()); rev++ }
        }
    }
    menu?.let { r ->
        Popup(r.title, { menu = null }) {
            if (r.channelUrl != null) OptionRow("Gledaj kanal sada", R.drawable.lc_play, color = C.Green) { menu = null; playReminder(nav, r) }
            OptionRow("Ukloni", R.drawable.lc_trash_2, color = C.Danger) { Reminders.remove(r.id); menu = null; rev++ }
            T("Promijeni vrijeme", 12.sp, C.Muted)
            OptionRow("Pomjeri 5 min ranije", R.drawable.lc_arrow_up) { Reminders.remove(r.id); Reminders.add(r.copy(start = r.start - 5 * 60_000L)); menu = null; rev++ }
            OptionRow("Pomjeri 5 min kasnije", R.drawable.lc_arrow_down) { Reminders.remove(r.id); Reminders.add(r.copy(start = r.start + 5 * 60_000L)); menu = null; rev++ }
            OptionRow("Zatvori", R.drawable.lc_x) { menu = null }
        }
    }
}

/* ---------------------------------------------------------------- Obavještenja */

/** What the app tells by itself: each kind on or off, sound and how long a notice stays. */
@Composable
internal fun NotificationsV2() {
    var rev by remember { mutableIntStateOf(0) }
    key(rev) {
        SetPage("Obavještenja", "Šta ti aplikacija sama javlja (zvonce gore desno)") {
            SetSwitch("Obavještenja", "Glavni prekidač · tvoji izbori ispod ostaju sačuvani", Notes.master) { Prefs.put("notes_master", it); rev++ }
            SetSwitch("Vrijeme bez ometanja", if (Quiet.on) trf("Od %s do %s h bez iskačućih obavještenja", Quiet.from, Quiet.to) else "Zvonce ih i dalje bilježi", Quiet.on) { Prefs.put("quiet_on", it); rev++ }
            if (Quiet.on) {
                SetDrop("Od", null, (0..23).map { "$it:00" }, Quiet.from) { Prefs.put("quiet_from", it.toLong()); rev++ }  // i18n-ignore
                SetDrop("Do", null, (0..23).map { "$it:00" }, Quiet.to) { Prefs.put("quiet_to", it.toLong()); rev++ }  // i18n-ignore
            }
            SetSection("Javi mi")
            Notes.KINDS.forEach { (k, t) -> SetSwitch(t, null, Prefs.bool("note_" + k, true)) { Prefs.put("note_" + k, it); rev++ } }
            SetSection("Sport")
            val ks = GoalNote.KINDS
            SetMulti("Za utakmice koje pratiš", null, ks.map { it.second }, ks.indices.filter { GoalNote.on(ks[it].first) }.toSet(), all = false) { s2 ->
                ks.forEachIndexed { i, k -> Prefs.put("sa_" + k.first, i in s2) }; rev++ }
            SetSection("Izgled")
            SetDrop("Obavještenje stoji", null, listOf("10 s", "20 s", "30 s"), listOf(10, 20, 30).indexOf(Reminders.popupSec).coerceAtLeast(1)) { Reminders.popupSec = listOf(10, 20, 30)[it]; rev++ }
            SetSwitch("Zvuk", null, Prefs.bool("rem_sound", true)) { Prefs.put("rem_sound", it) }
        }
    }
}

/* ---------------------------------------------------------------- PIN */

@Composable
internal fun PinV2() {
    val ctx = LocalContext.current
    var rev by remember { mutableIntStateOf(0) }
    var setup by remember { mutableStateOf(false) }
    key(rev) {
        SetPage("PIN") {
            if (Lock.isDefault()) Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(Rnd(12.dp)).background(C.Amber.copy(alpha = 0.16f))
                .border(1.dp, C.Amber.copy(alpha = 0.6f), Rnd(12.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Ico(R.drawable.lc_key_round, 18.dp, C.Amber)
                T("PIN je zadani 0000, promijeni ga", 14.sp, C.Amber, FontWeight.Bold, modifier = Modifier.weight(1f))
            }
            SetRow("PIN", if (Lock.isDefault()) "zadani PIN je 0000" else "promijeni ili postavi novi", tr(if (Lock.isDefault()) "0000" else "Postavljen ✓"),
                valueColor = if (Lock.isDefault()) C.Amber else C.Green) { setup = true }
            val pinFor = listOf("Zaključane grupe i kanali", "Postavke", "Brisanje playliste")
            val keys = listOf("pin_locked", "pin_settings", "pin_delpl")
            SetMulti("PIN traži za", "više odjednom", pinFor,
                keys.indices.filter { Prefs.bool(keys[it], it == 0) }.toSet(), all = false) { s -> keys.forEachIndexed { i, k -> Prefs.put(k, i in s) }; rev++ }
        }
    }
    if (setup) PinSetupDialog(onDismiss = { setup = false }) { setup = false; rev++; Toast.makeText(ctx, tr("PIN je postavljen"), Toast.LENGTH_SHORT).show() }
}



/* ---------------------------------------------------------------- Opće */

/** Start, exit and network – everything off or empty by default. */
@Composable
internal fun GeneralV2() {
    var rev by remember { mutableIntStateOf(0) }
    var edit by remember { mutableStateOf<String?>(null) }
    var pick by remember { mutableStateOf<String?>(null) }
    // long OK on a background row: how often it checks (the fastest choices use more internet and battery)
    pick?.let { k ->
        val close = { pick = null; rev++; SetFocus.tick++ }
        Popup(tr(if (k == "sport") "Rezultati utakmica koje pratiš" else "Nove epizode serija koje gledaš"), { close() }) {
            if (k == "sport") {
                T(tr("Obično"), 12.sp, C.Muted)
                listOf(1, 2, 3, 5, 10).forEach { m -> val cur = General.sportEvery == m
                    OptionRow(everyStr(m * 60) + if (m == 1) " · " + tr("troši više") else "", if (cur) R.drawable.lc_check else null, color = if (cur) C.Green else null) { Prefs.put("bg_sport_min", m.toLong()); close() } }
                T(tr("Dok utakmica traje"), 12.sp, C.Muted)
                listOf(20, 30, 60, 120).forEach { sec -> val cur = General.sportLive == sec
                    OptionRow(everyStr(sec) + if (sec == 30) " · " + tr("troši više") else "", if (cur) R.drawable.lc_check else null, color = if (cur) C.Green else null) { Prefs.put("bg_sport_live", sec.toLong()); close() } }
            } else listOf(15, 30, 60, 180, 360, 720, 1440).forEach { m -> val cur = General.episodesEvery == m
                OptionRow(everyStr(m * 60) + if (m == 15) " · " + tr("troši više") else "", if (cur) R.drawable.lc_check else null, color = if (cur) C.Green else null) { Prefs.put("bg_ep_min", m.toLong()); close() } }
        }
    }
    key(rev) {
        SetPage("Opće", "Sve je isključeno dok ga ne uključiš.") {
            // spec 02 §12: the two Home rows can be hidden and brought back here (hiding never deletes anything)
            SetSection("Početni ekran")
            if (Nd.on) {
                // NEW DAWN Home (approved): Filmovi, Serije, Sport and Pretraga can be hidden; TV and Postavke always stay
                listOf("movies" to "Filmovi", "series" to "Serije", "sport" to "Sport", "search" to "Pretraga").forEach { (k, t) ->
                    SetSwitch(trf("Na Početnoj: %s", tr(t)), "TV i Postavke su uvijek na Početnoj", !NdHomeItems.hidden(k)) { NdHomeItems.setHidden(k, !it); rev++ }
                }
            } else {
            SetSwitch("Gornji red (Nastavi gledati / novi filmovi)", null, HomeRows.upper) { HomeRows.upper = it; rev++ }
            SetSwitch("Donji red (TV kanali)", null, HomeRows.lower) { HomeRows.lower = it; rev++ }
            }
            SetSection("Pokretanje")
            SetDrop("Kad se aplikacija otvori, prvo vidiš", "Nazad s tog ekrana vodi na Početnu",
                listOf("Početna", "TV", "Filmovi", "Serije", "Sports Center", "Zadnji kanal"), General.start) { Prefs.put("start_screen", it.toLong()); rev++ }
            SetSwitch("Pokreni s boxom", "Aplikacija se otvori kad se box upali", General.boot) { Prefs.put("gen_boot", it); rev++ }
            SetSection("Izlaz")
            SetSwitch("Potvrdi izlaz", "Nazad na Početnoj prvo pita", General.confirmExit) { Prefs.put("gen_exit", it); rev++ }
            SetSection("Rad u pozadini")
            T(tr("Dugi OK na redu: koliko često provjerava"), 12.sp, C.Muted, maxLines = 1)
            SetSwitch("Rezultati utakmica koje pratiš", trf("svakih %s · uživo svakih %s", everyStr(General.sportEvery * 60), everyStr(General.sportLive)),
                Prefs.bool("bg_sport", true), onLong = { pick = "sport" }) { Prefs.put("bg_sport", it); rev++ }
            SetSwitch("Nove epizode serija koje gledaš", trf("svakih %s", everyStr(General.episodesEvery * 60)),
                Prefs.bool("bg_episodes", true), onLong = { pick = "ep" }) { Prefs.put("bg_episodes", it); rev++ }
            SetSection("Štednja resursa")
            T(tr("Sve je uključeno u Lite i Full modu · isključi ono što ti ne treba"), 12.sp, C.Muted, maxLines = 1)
            Lean.ALL.forEach { (k, t, sub) -> SetSwitch(t, sub, Prefs.bool(k, true)) { Prefs.put(k, it); rev++ } }
            SetSection("Mreža")
            SetRow("User-Agent", "za providere koji puštaju samo određene aplikacije", Prefs.str("net_ua").ifBlank { tr("zadani") }) { edit = "net_ua" }
            SetRow("UDP proxy (udpxy)", "za multicast IPTV od operatera, npr. 192.168.178.1:4022", Prefs.str("net_udpxy").ifBlank { tr("isključen") }) { edit = "net_udpxy" }
        }
    }
    edit?.let { k ->
        var v by remember(k) { mutableStateOf(Prefs.str(k)) }
        Popup(tr(if (k == "net_ua") "User-Agent" else "UDP proxy (udpxy)"), { edit = null }, width = 640.dp) {  // i18n-ignore
            Field(if (k == "net_ua") "npr. VLC/3.0.20 LibVLC/3.0.20" else "adresa:port", v, { v = it }, Modifier.fillMaxWidth())  // i18n-ignore
            OptionRow("Spremi", R.drawable.lc_check, color = C.Green) { Prefs.put(k, v.trim()); edit = null; rev++ }
            OptionRow("Obriši (zadano)", R.drawable.lc_x) { Prefs.put(k, ""); edit = null; rev++ }
        }
    }
}

/* ---------------------------------------------------------------- Roditeljska kontrola */

/** Hidden categories, behind the PIN: the page opens only with the PIN. */
@Composable
internal fun ParentalV2() {
    var open by remember { mutableStateOf(false) }
    var lockSearch by remember { mutableStateOf(false) }
    if (lockSearch) NdLockSearch { lockSearch = false }
    var ask by remember { mutableStateOf(true) }
    var rev by remember { mutableIntStateOf(0) }
    if (!open) {
        SetPage("Roditeljska kontrola", "Meni je zaštićen PIN-om") {
            SetRow("Otključaj", "upiši PIN", "›") { ask = true }
        }
        if (ask) PinDialog("Roditeljska kontrola", tr("Unesi PIN"), onDismiss = { ask = false }) { pin -> val err = Lock.check(pin); if (err == null) { open = true; ask = false }; err }
        return
    }
    key(rev) {
        SetPage("Roditeljska kontrola", "Sakrivene kategorije se ne vide u TV-u, Filmovima, Serijama ni u Pretrazi") {
            SetSection("Zaključaj")
            SetSwitch("Zaključaj kategorije za odrasle", "XXX, Adult, 18+ … traže PIN, same od sebe", Prefs.bool("adult_lock", true)) {
                Prefs.put("adult_lock", it); if (it) Prefs.put("adult_lock_gen", Prefs.long("adult_lock_gen", 0) + 1); Repo.clear()
            }
            val lim = listOf(0, 60, 120, 180, 240)
            SetDrop("Dnevno vrijeme gledanja", "1 h, 2 h, 3 h… pa traži PIN", listOf("Bez ograničenja", "1 h", "2 h", "3 h", "4 h"),
                lim.indexOf(WatchLimit.limitMin).coerceAtLeast(0),
                note = tr("Kad vrijeme istekne, plejer stane i traži PIN. Treba postaviti PIN.")) { Prefs.put("watch_limit", lim[it].toString()); rev++ }
            if (Nd.on) {
                SetRow("Zaključaj grupe i kanale", "pretraga po imenu · OK zaključa ili otključa", "›") { lockSearch = true }
                // the page is already behind the PIN: OK gives 30 more minutes today, long OK the rest of the day
                if (WatchLimit.limitMin > 0) SetRow("Danas gledano", trf("%s od %s min", WatchLimit.usedToday(), WatchLimit.limitMin) + " · " + tr("dugi OK: ostatak dana"), "+30",
                    onLong = { WatchLimit.allowToday(); Nd.say(tr("Gledanje dozvoljeno do kraja dana")); rev++ }) {
                    WatchLimit.plus30(); Nd.say(tr("Još 30 minuta danas")); rev++ }
                SetDrop("Noćna brava", "u ovo vrijeme gledanje traži PIN", NightLock.OPTIONS.mapIndexed { i, o -> if (i == 0) tr(o) else o }, NightLock.choice, new = true,
                    note = tr("Treba postaviti PIN.")) { Prefs.put("night_lock", it.toLong()); rev++ }
            }
            SetSection("Sakrij")
            Parental.KINDS.forEach { (k, label, sub) ->
                SetSwitch(label, sub, Parental.on(k)) { Parental.set(k, it) }
            }
            // spec 13 §12: one action that switches every hide filter OFF (PIN first when one is set); locks and limits stay
            var restoreAsk by remember { mutableStateOf(false) }
            SetRow("Vrati sve sakriveno", trf("Aktivnih filtera: %s", Parental.KINDS.count { Parental.on(it.first) }), "↺") { restoreAsk = true }
            if (restoreAsk) {
                if (Lock.hasPin()) PinDialog("Vrati sve sakriveno", tr("Unesi PIN"), onDismiss = { restoreAsk = false }) { pin ->
                    val err = Lock.check(pin); if (err == null) { Parental.KINDS.forEach { Parental.set(it.first, false) }; restoreAsk = false; rev++ }; err }
                else LaunchedEffect(Unit) { Parental.KINDS.forEach { Parental.set(it.first, false) }; restoreAsk = false; rev++ }
            }
            SetSection("Pregled")
            SetSwitch("Privremeno otključaj", if (Lock.allOpen) "Otključano do izlaska iz aplikacije" else "Zaključano", Lock.allOpen) { Lock.allOpen = it; rev++ }
            SetSwitch("Prikaži sakriveno do izlaska iz aplikacije", "bez ponovnog PIN-a", Parental.unlocked) { Parental.unlocked = it; Repo.clear(); SearchIndex.reset(); rev++ }
            ResetSection("Roditeljska kontrola", Parental.KINDS.map { "par_" + it.first }) { Repo.clear(); rev++ }
        }
    }
}

/* ---------------------------------------------------------------- Profili */


/* ---------------------------------------------------------------- Način rada */

@Composable
private fun VerBox(modifier: Modifier, label: String, value: String, color: Color, icon: Int, stable: Boolean = false) {
    Box(modifier.padding(top = 8.dp)) {
        Focusable(onClick = {}, shape = Rnd(16.dp), normal = color.copy(alpha = 0.14f), focused = color.copy(alpha = 0.3f), zoom = 1.01f,
            modifier = Modifier.fillMaxWidth().border(1.dp, color.copy(alpha = 0.55f), Rnd(16.dp))) { _ ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(38.dp).clip(Rnd(12.dp)).background(color), contentAlignment = Alignment.Center) { Ico(icon, 18.dp, Color(0xFF0F172A)) }
                Column(Modifier.weight(1f)) {
                    T(label, 11.sp, color, FontWeight.Bold, maxLines = 1)
                    FitText(value, 20.sp, C.Text, FontWeight.Bold)
                }
            }
        }
        // gold shield: this version is the Stable one
        if (stable) Row(Modifier.align(Alignment.TopEnd).offset(x = (-12).dp, y = (-9).dp).clip(Pill)
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFFFFE08A), Color(0xFFD4A537)))).padding(start = 6.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Ico(R.drawable.lc_shield_check, 13.dp, Color(0xFF5A3D00)); T("STABLE", 10.sp, Color(0xFF3A2700), FontWeight.ExtraBold)  // i18n-ignore
        }
    }
}

/** Settings › Updates (spec 06.09): five entries on the shared rotor — Restore Version · Check for Updates · Update Now ·
 *  Auto Update · Check Frequency. It reuses the working Stable update path (GitHub release, signature check, Android installer);
 *  the full page with progress, older versions and notes opens from Restore Version / Update Now. */
@Composable
internal fun UpdatesRotary() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var child by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(Prefs.long("upd_last")) }
    var rev by remember { mutableIntStateOf(0) }
    androidx.activity.compose.BackHandler(enabled = child != null) { child = null }
    // owner 30.12.: in NEW DAWN Updates is the one centred page (like Signum), not a list with a side panel
    if (child == "details" || Nd.on) { UpdateV2(); return }
    if (child == "now") { Updater.available?.let { UpdateNowCentered(it) } ?: run { child = null }; return }
    // owner 30.11.: hourly, daily, every few days, weekly, monthly (older choices stay valid)
    val freqs = listOf("1" to "Svaki sat", "2" to "Dnevno", "3d" to "Svaka 3 dana", "w" to "Sedmično", "3" to "Mjesečno")
    val curF = Prefs.str("upd_every", "1")
    val curLabel = freqs.firstOrNull { it.first == curF }?.second ?: when (curF) { "0" -> "Pri pokretanju"; "6" -> "Svakih 6 sati"; "12" -> "Svakih 12 sati"; "m" -> "Samo ručno"; else -> "Dnevno" }
    if (child == "freq") {
        Rotor(freqs.map { (k, l) -> RotorItem(k, tr(l), radio = k != curF, check = if (k == curF) true else null) }, curF, onSelect = {},
            onActivate = { Prefs.put("upd_every", it.id); child = null }, onLeft = { child = null; true }, title = tr("Učestalost provjere")) { ri ->
            RotorInfo(R.drawable.lc_clock, ri.label, tr("Koliko često aplikacija u pozadini traži novu verziju."), tr("OK · Potvrdi"))
        }
        return
    }
    // owner 30.11.: no "Check for updates" — opening Updates checks at once (one request), the answer stands on the right
    LaunchedEffect(Unit) {
        if (!checking) { checking = true; try { Prefs.put("upd_skip", ""); Updater.check(ctx) } catch (_: Exception) {}; checking = false; checked = System.currentTimeMillis(); rev++ }
    }
    @Suppress("UNUSED_VARIABLE") val r = rev
    val u = Updater.available
    val auto = Prefs.str("upd_inst", "0") == "1"
    // owner 30.11.: Update now first, then Auto update and how often, Downgrade at the bottom; names only on the arc
    val items = listOf(
        RotorItem("now", tr("Ažuriraj sada"), R.drawable.lc_download, badge = u != null),
        RotorItem("auto", tr("Automatsko ažuriranje"), R.drawable.lc_history),
        RotorItem("freq", tr("Učestalost provjere"), R.drawable.lc_clock, chevron = true),
        RotorItem("restore", tr("Vrati verziju"), R.drawable.lc_rotate_ccw, chevron = true),
    )
    Rotor(items, UpdMem.sel ?: "now", onSelect = { UpdMem.sel = it.id }, title = tr("Ažuriranje"),
        onActivate = { ri ->
            when (ri.id) {
                "restore" -> child = "details"
                "now" -> when {
                    // owner 30.11.: one OK = download + install, on a centred page (only Android's own install question remains)
                    u != null -> { child = "now"; if (Updater.progress !in 0..101) scope.launch { Updater.install(ctx, u) } }
                    !checking -> { checking = true; scope.launch { Prefs.put("upd_skip", ""); try { Updater.check(ctx) } catch (_: Exception) {}; checking = false; checked = System.currentTimeMillis(); rev++ } }
                }
                "auto" -> { Prefs.put("upd_inst", if (auto) "0" else "1"); rev++ }
                "freq" -> child = "freq"
            }
        }) { ri ->
        val fmt = { t: Long -> if (t <= 0) "—" else java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(t)) }  // i18n-ignore
        val ver = listOf(trf("Instalirana verzija: %s", BuildInfo.VERSION)) + (u?.let { listOf(trf("Dostupna verzija: %s", it.name)) } ?: emptyList())
        when (ri.id) {
            "now" -> RotorInfo(ri.icon, ri.label,
                when { checking -> tr("Provjeravam…"); u != null -> tr("Preuzmi i instaliraj najnoviju Stable verziju."); else -> tr("✓ Imaš najnoviju verziju") + " · " + trf("Zadnja provjera: %s", fmt(checked)) },
                if (u != null) tr("OK · Ažuriraj") else null) { ChosenList(ver) }
            "auto" -> RotorInfo(ri.icon, ri.label, tr("Nova verzija se preuzme u pozadini i instalira pri sljedećem pokretanju (nikad za vrijeme gledanja)."), tr("OK · Uključi / isključi")) {
                ChosenList(listOf(tr(if (auto) "Uključeno" else "Isključeno"))) }
            "freq" -> RotorInfo(ri.icon, ri.label, tr("Koliko često aplikacija u pozadini traži novu verziju."), tr("OK · Otvori")) { ChosenList(listOf(tr(curLabel))) }
            else -> RotorInfo(ri.icon, ri.label, tr("Starije potpisane Stable verzije; Android ne dozvoljava tihi povratak — instalacija ide preko Android ekrana."), tr("OK · Otvori")) { ChosenList(ver) }
        }
    }
}

object UpdMem { var sel: String? = null }

/** owner 30.11. (B2): the update page centred on the screen — the version you have → the new one, ONE big button (focused
 *  at once), the download under it, "What's new" below (▲ ▼ scrolls it). The download starts with the OK that opened it. */
@Composable
internal fun UpdateNowCentered(u: UpdateInfo) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val btn = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); btn.tryFocus() }
    val pr = Updater.progress
    val notes = remember(u) { u.notes.lines().map { it.trim().removePrefix("-").removePrefix("•").trim() }.filter { it.isNotBlank() } }
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth(.62f).fillMaxHeight(.86f), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            T(tr("Ažuriranje"), 30.sp, Rot.Text, FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    T(tr("Trenutna verzija"), 13.sp, Rot.Soft); T(BuildInfo.VERSION, 24.sp, C.Green, FontWeight.Bold) }
                Ico(R.drawable.lc_chevron_right, 26.dp, Rot.Soft)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    T(tr("Nova verzija"), 13.sp, Rot.Soft); T(u.name, 24.sp, C.Amber, FontWeight.Bold) }
            }
            when {
                pr == 101 -> T(tr("Instaliram… Ne klikaj ponovo, Android sam završava i aplikacija se ponovo pokrene."), 15.sp, Rot.Text, maxLines = 2)
                pr in 0..100 -> {
                    val mb = { b: Long -> String.format("%.1f", b / 1_048_576.0) }
                    T(listOf(tr("Preuzimanje"), " · ", mb(Updater.doneBytes), " / ", mb(Updater.totalBytes), " MB · ", pr, " %").joinToString(""), 15.sp, Rot.Text)  // i18n-ignore
                    Box(Modifier.fillMaxWidth(.8f).height(8.dp).clip(Pill).background(C.Line)) { Box(Modifier.fillMaxWidth(pr / 100f).fillMaxHeight().background(C.Amber)) }
                    Button(if (Updater.paused) "Nastavi preuzimanje" else "Pauza", if (Updater.paused) R.drawable.lc_download else R.drawable.lc_pause,
                        primary = true, focusRequester = btn) { if (Updater.paused) scope.launch { Updater.install(ctx, u) } else Updater.pause() }
                }
                else -> Button(if (Updater.paused) "Nastavi preuzimanje" else "Ažuriraj sada", R.drawable.lc_download, primary = true,
                    modifier = Modifier.width(320.dp), focusRequester = btn) { scope.launch { Updater.install(ctx, u) } }
            }
            Updater.signature?.let { ok -> T(tr(if (ok) "Potpis provjeren" else "Potpis ne odgovara – instalacija zaustavljena"), 13.sp, if (ok) C.Green else C.Danger, FontWeight.SemiBold) }
            Updater.status?.let { T(it, 13.sp, C.Amber, maxLines = 2) }
            if (notes.isNotEmpty()) {
                T(tr("Šta je novo"), 16.sp, Rot.Text, FontWeight.SemiBold)
                var fo by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxWidth().weight(1f).clip(Rnd(12.dp)).border(if (fo) 2.dp else 1.dp, if (fo) Rot.Text else C.Line, Rnd(12.dp))
                    .onFocusChanged { fo = it.isFocused }
                    .onPreviewKeyEvent { e ->
                        if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key) {
                            androidx.compose.ui.input.key.Key.DirectionDown -> { if (scroll.value >= scroll.maxValue) false else { scope.launch { scroll.animateScrollBy(120f) }; true } }
                            androidx.compose.ui.input.key.Key.DirectionUp -> { if (scroll.value <= 0) false else { scope.launch { scroll.animateScrollBy(-120f) }; true } }
                            else -> false
                        }
                    }.focusable().padding(14.dp)) {
                    Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        notes.forEach { l -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { T("•", 14.sp, C.Amber, FontWeight.Bold); T(l, 14.sp, Rot.Text) } }  // i18n-ignore
                    }
                }
            }
        }
    }
}

@Composable
internal fun UpdateV2() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var checkedAt by remember { mutableStateOf(0L) }
    var rev by remember { mutableIntStateOf(0) }
    var later by remember { mutableStateOf(false) }
    var usb by remember { mutableStateOf(false) }
    var back by remember { mutableStateOf<Release?>(null) }
    var backDone by remember { mutableStateOf(false) }
    var backErr by remember { mutableStateOf<String?>(null) }
    var showAll by remember { mutableStateOf<Release?>(null) }
    val rels by load(rev / 1000) { Updater.releases() }
    val releases = (rels as? Load.Ok)?.value ?: emptyList()
    // opening Updates checks at once and, when there is a new version, downloads and installs it in the same step (approved)
    LaunchedEffect(Unit) {
        checking = true
        try { Prefs.put("upd_skip", ""); Updater.check(ctx) } catch (_: Exception) {}
        checking = false; checkedAt = System.currentTimeMillis()
        Updater.available?.let { nu -> if (Updater.progress !in 0..101) Updater.install(ctx, nu) }
    }
    val u = Updater.available
    if (Nd.on) key(rev) {
        // owner 30.12. (like Signum): one centred column — logo, version, Stable, the check, how often, going back and
        // what is new, in normal letters, everything scrolls; nothing squeezed to the left
        val prev = releases.filter { it.name != BuildInfo.VERSION && (it.name.split('.').map { x -> x.toIntOrNull() ?: 0 }.let { a ->
            val b = BuildInfo.VERSION.split('.').map { x -> x.toIntOrNull() ?: 0 }; (0 until 4).firstOrNull { i -> a.getOrElse(i) { 0 } != b.getOrElse(i) { 0 } }?.let { i -> a.getOrElse(i) { 0 } < b.getOrElse(i) { 0 } } ?: false }) }
        val stable = releases.firstOrNull()
        val mine = releases.firstOrNull { it.name == BuildInfo.VERSION }
        val pr = Updater.progress
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(80); first.tryFocus() }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.fillMaxWidth(.58f).widthIn(max = 760.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PretorianLogo(Modifier.height(54.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    T(BuildInfo.VERSION, 34.sp, Color.White, FontWeight.Bold)
                    if (Updater.stableName == BuildInfo.VERSION) Row(Modifier.clip(Rnd(8.dp)).background(Color(0x33FFFFFF)).padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) { Ico(R.drawable.lc_shield_check, 16.dp, Color.White); Spacer(Modifier.width(6.dp)); T("Stable", 15.sp, Color.White, FontWeight.SemiBold) }  // i18n-ignore
                }
                mine?.date?.let { T(it, 15.sp, Nd.Dim) }
                when {
                    checking -> T(tr("Provjeravam…"), 17.sp, Color.White)
                    u != null -> T(trf("Nova verzija: %s", u.name), 18.sp, C.Amber, FontWeight.SemiBold)
                    else -> T(tr("✓ Imaš najnoviju verziju"), 17.sp, C.Green, FontWeight.SemiBold)
                }
                if (u != null && pr !in 0..101) SetRow(if (Updater.paused) "Nastavi preuzimanje" else "Ažuriraj sada", null, u.name, focusRequester = first) { scope.launch { Updater.install(ctx, u) } }
                SetRow(if (checking) "Provjeravam…" else "Provjeri novu verziju", null, null, focusRequester = if (u == null || pr in 0..101) first else null) {
                    if (!checking) { checking = true; scope.launch { Prefs.put("upd_skip", ""); Updater.check(ctx); checking = false; checkedAt = System.currentTimeMillis() } }
                }
                if (pr in 0..100) {
                    val mb = { b: Long -> String.format("%.1f", b / 1_048_576.0) }
                    T(listOf(tr("Preuzimanje"), " · ", mb(Updater.doneBytes), " / ", mb(Updater.totalBytes), " MB · ", pr, " %").joinToString(""), 15.sp, Color.White)  // i18n-ignore
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(Pill).background(C.Line)) { Box(Modifier.fillMaxWidth(pr / 100f).fillMaxHeight().background(Color.White)) }
                    SetRow("Pauza", null, null) { Updater.pause() }
                    SetRow("Otkaži", null, null) { Updater.cancel = true }
                } else if (pr == 101) T(tr("Instaliram… Ne klikaj ponovo, Android sam završava i aplikacija se ponovo pokrene."), 15.sp, Color.White, maxLines = 3)
                Updater.signature?.let { ok -> T(tr(if (ok) "Potpis provjeren" else "Potpis ne odgovara – instalacija zaustavljena"), 14.sp, if (ok) C.Green else C.Danger, FontWeight.SemiBold) }
                Updater.status?.let { T(it, 14.sp, C.Amber, maxLines = 3) }
                SetDrop("Provjeravaj", "nove verzije", listOf("Pri pokretanju", "Svaki sat", "Dnevno", "Mjesečno"),
                    Prefs.str("upd_every", "1").toIntOrNull() ?: 1) { Prefs.put("upd_every", it.toString()); rev++ }
                SetSwitch("Automatsko ažuriranje", "Nova verzija se preuzme u pozadini i instalira pri sljedećem pokretanju (nikad za vrijeme gledanja).",
                    Prefs.str("upd_inst", "0") == "1") { Prefs.put("upd_inst", if (it) "1" else "0") }
                val p0 = prev.firstOrNull()
                SetRow("Prethodna verzija", p0?.let { it.name + " · " + it.date } ?: if (rels is Load.Loading) tr("Učitavam verzije…") else tr("Nema starijih verzija za vraćanje."),
                    if (p0 != null) "›" else "", onLong = { p0?.let { back = it } }) { p0?.let { back = it } }
                SetRow("Zadnja Stable", stable?.let { it.name + " · " + it.date + if (it.name == BuildInfo.VERSION) " · " + tr("instalirana") else "" } ?: "",
                    if (stable != null && stable.name != BuildInfo.VERSION) "›" else "") { stable?.takeIf { it.name != BuildInfo.VERSION }?.let { back = it } }
                // what is new in the installed version, in full; ▲ ▼ scrolls it
                val notes = ((u?.let { nu -> releases.firstOrNull { it.name == nu.name } } ?: mine)?.notes ?: "").lines()
                    .map { it.trim().removePrefix("-").removePrefix("•").trim() }.filter { it.isNotBlank() }
                if (notes.isNotEmpty()) {
                    T(tr("Šta je novo"), 18.sp, Color.White, FontWeight.Bold, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    val ns = rememberScrollState()
                    var fo by remember { mutableStateOf(false) }
                    Box(Modifier.fillMaxWidth().heightIn(max = 300.dp).clip(Rnd(12.dp)).background(Color(0x40000000))
                        .border(if (fo) 1.5.dp else 1.dp, Color.White.copy(alpha = if (fo) .8f else .2f), Rnd(12.dp))
                        .onFocusChanged { fo = it.isFocused }
                        .onPreviewKeyEvent { e ->
                            if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                androidx.compose.ui.input.key.Key.DirectionDown -> { if (ns.value >= ns.maxValue) false else { scope.launch { ns.animateScrollBy(140f) }; true } }
                                androidx.compose.ui.input.key.Key.DirectionUp -> { if (ns.value <= 0) false else { scope.launch { ns.animateScrollBy(-140f) }; true } }
                                else -> false
                            }
                        }.focusable().padding(16.dp)) {
                        Column(Modifier.verticalScroll(ns), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            notes.forEach { l -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { T("•", 16.sp, Color.White, FontWeight.Bold); T(l, 16.sp, Color(0xFFDDE1E6)) } }  // i18n-ignore
                        }
                    }
                }
            }
        }
    } else key(rev) {
        SetPage("Ažuriranje") {
            // ---- on top: the version you have (green) and, next to it, the new one (yellow)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                VerBox(Modifier.weight(1f), "Trenutna verzija", BuildInfo.VERSION, C.Green, R.drawable.lc_check,
                    stable = Updater.stableName == BuildInfo.VERSION)
                if (u != null) VerBox(Modifier.weight(1f), "Nova verzija", u.name + (releases.firstOrNull { it.name == u.name }?.date?.let { " · $it" } ?: ""), C.Amber, R.drawable.lc_download)
            }
            val pr = Updater.progress
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // "Update now": downloads and installs at once, no extra question
                if (u != null && pr !in 0..101) Button(if (Updater.paused) "Nastavi preuzimanje" else "Ažuriraj sada", R.drawable.lc_download, primary = true) { scope.launch { Updater.install(ctx, u) } }
                // the page is not rebuilt after the check: focus stays on this button, the answer shows next to it
                Button(if (checking) "Provjeravam…" else "Provjeri novu verziju", R.drawable.lc_refresh_cw) {
                    if (!checking) { checking = true; scope.launch { Prefs.put("upd_skip", ""); Updater.check(ctx); checking = false; checkedAt = System.currentTimeMillis() } }
                }
                if (checkedAt > 0 && !checking && Updater.available == null) T("✓ Imaš najnoviju verziju", 13.sp, C.Green, FontWeight.SemiBold, modifier = Modifier.align(Alignment.CenterVertically))
            }
            if (u != null && pr !in 0..101) {
                val lines = u.lines.ifEmpty { releases.firstOrNull { it.name == u.name }?.notes?.lines()?.map { it.trim().removePrefix("-").trim() }?.filter { it.isNotBlank() }?.take(4) ?: emptyList() }
                lines.forEach { l -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { T("•", 13.sp, C.Amber, FontWeight.Bold); T(l, 13.sp, C.Text, maxLines = 2) } }
            }
            if (pr in 0..100) {
                val mb = { b: Long -> String.format("%.1f", b / 1_048_576.0) }
                val leftS = if (Updater.speed > 0 && Updater.totalBytes > 0) ((Updater.totalBytes - Updater.doneBytes) / Updater.speed).toInt() else -1
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(listOf(tr("Preuzimanje"), " · ", mb(Updater.doneBytes), " / ", mb(Updater.totalBytes), " MB · ", pr, " %").joinToString(""), 12.sp, C.Text, modifier = Modifier.weight(1f))  // i18n-ignore
                    T(mb(Updater.speed) + " MB/s" + if (leftS >= 0) " · " + trf("još %s s", leftS) else "", 12.sp, Silver.TextSoft)
                }
                Box(Modifier.fillMaxWidth().height(6.dp).clip(Pill).background(C.Line)) { Box(Modifier.fillMaxWidth(pr / 100f).fillMaxHeight().background(Silver.TextSoft)) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button("Pauza", R.drawable.lc_pause) { Updater.pause() }
                    Button("Otkaži", R.drawable.lc_x) { Updater.cancel = true }
                }
            } else if (pr == 101) T("Instaliram… Ne klikaj ponovo, Android sam završava i aplikacija se ponovo pokrene.", 12.sp, C.Text, maxLines = 2)
            Updater.signature?.let { ok ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Ico(if (ok) R.drawable.lc_shield_check else R.drawable.lc_x, 14.dp, if (ok) C.Green else C.Danger)
                    T(if (ok) "Potpis provjeren" else "Potpis ne odgovara – instalacija zaustavljena", 12.sp, if (ok) C.Green else C.Danger, FontWeight.Bold)
                }
            }
            Updater.status?.let { T(it, 12.sp, C.Amber, maxLines = 2) }
            // ---- how often
            SetSection("Provjera")
            SetDrop("Provjeravaj", "nove verzije", listOf("Pri pokretanju", "Svaki sat", "Dnevno", "Mjesečno"),
                Prefs.str("upd_every", "1").toIntOrNull() ?: 1) { Prefs.put("upd_every", it.toString()); rev++ }
            // ---- going back
            val prev = releases.filter { it.name != BuildInfo.VERSION && (it.name.split('.').map { x -> x.toIntOrNull() ?: 0 }.let { a ->
                val b = BuildInfo.VERSION.split('.').map { x -> x.toIntOrNull() ?: 0 }; (0 until 3).firstOrNull { i -> a.getOrElse(i) { 0 } != b.getOrElse(i) { 0 } }?.let { i -> a.getOrElse(i) { 0 } < b.getOrElse(i) { 0 } } ?: false }) }
            val stable = releases.firstOrNull()
            SetSection("Vrati verziju")
            val p0 = prev.firstOrNull()
            SetRow("Prethodna verzija", p0?.let { it.name + " · " + it.date + " · " + tr("drži OK: Vrati odmah") } ?: if (rels is Load.Loading) tr("Učitavam verzije…") else tr("Nema starijih verzija za vraćanje."),
                if (p0 != null) "›" else "", onLong = { p0?.let { back = it } }) { p0?.let { back = it } }
            SetRow("Zadnja Stable", stable?.let { it.name + " · " + it.date + if (it.name == BuildInfo.VERSION) " · " + tr("instalirana") else "" } ?: "",
                if (stable != null && stable.name != BuildInfo.VERSION) "›" else "") { stable?.takeIf { it.name != BuildInfo.VERSION }?.let { back = it } }
        }
    }
    if (later && u != null) Popup("Podsjeti me", { later = false }, width = 460.dp) {
        listOf(1 to "Za 1 sat", 24 to "Sutra", 72 to "Za 3 dana").forEach { (h, l) -> OptionRow(l, R.drawable.lc_clock) { Updater.snooze(h); later = false; rev++ } }
    }
    showAll?.let { r -> Popup(trf("Verzija %s", r.name), { showAll = null }) {
        T(r.date, 12.sp, C.Muted); T(r.notes.ifBlank { tr("Bez opisa.") }, 14.sp, C.Text, maxLines = 40)
    } }
    if (usb) FilePicker("Izaberi APK", setOf("apk"), onDismiss = { usb = false }) { bytes, _ -> usb = false; scope.launch { Updater.installBytes(ctx, bytes) } }
    back?.let { r ->
        Popup(trf("Vrati na %s", r.name), { back = null; backDone = false; backErr = null }) {
            if (!backDone) {
                T("Android ne dozvoljava da se aplikacija sama vrati na stariju verziju. Zato aplikacija radi ovo:", 14.sp, C.Text, maxLines = 3)
                listOf("Sprema tvoje postavke u Download/MediaCenter", "Skida stariju verziju (APK) u isti folder", "Deinstalira se",
                    "Instaliraš stari APK (LEAD Launcher ili adb)", "Pri pokretanju vratiš postavke iz backupa").forEachIndexed { k, l -> T("${k + 1}. " + tr(l), 13.sp, C.Soft, maxLines = 2) }
                backErr?.let { T(trf("Nije uspjelo: %s", it), 12.sp, C.Danger, maxLines = 2) }
                OptionRow(if (Rollback.busy) "Pripremam…" else "OK, pripremi i deinstaliraj", R.drawable.lc_download, color = C.Amber) {
                    if (!Rollback.busy) scope.launch { val err = Rollback.prepare(ctx, r); if (err == null) backDone = true else backErr = err }
                }
                OptionRow("Odustani", R.drawable.lc_x) { back = null }
            } else {
                T(trf("Spremljeno u Download/MediaCenter: MediaCenter-%s.apk i backup.", r.name), 14.sp, C.Green, maxLines = 3)
                OptionRow("Deinstaliraj aplikaciju sada", R.drawable.lc_trash_2, color = C.Danger) { Rollback.uninstall(ctx) }
                OptionRow("Kasnije", R.drawable.lc_x) { back = null; backDone = false }
            }
        }
    }
}

/* ---------------------------------------------------------------- O aplikaciji */

@Composable
internal fun AboutV2(onSub: (String) -> Unit, onSection: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var dlg by remember { mutableStateOf<String?>(null) }
    val crash = remember { try { java.io.File(ctx.filesDir, "last_crash.txt").takeIf { it.exists() }?.readText() } catch (e: Exception) { null } }
    // directive S-15: the shared rotor; About opens on Device Score with its score and reason already on the right
    val u = Updater.available
    val items = listOf(
        RotorItem("ver", tr("Verzija"), R.drawable.lc_info),
        RotorItem("new", tr("Šta je novo"), R.drawable.lc_sparkles),
        RotorItem("dev", tr("O uređaju"), R.drawable.lc_tv, chevron = true),
        RotorItem("score", tr("Ocjena uređaja"), R.drawable.lc_gauge2),
        RotorItem("crash", tr("Izvještaj o greškama"), R.drawable.lc_file_text),
        RotorItem("priv", tr("Privatnost"), R.drawable.lc_shield_check),
        RotorItem("lic", tr("Licence"), R.drawable.lc_file),
        RotorItem("help", tr("Pomoć"), R.drawable.lc_message_square),
    )
    Rotor(items, AboutMem.sel ?: "score", onSelect = { AboutMem.sel = it.id }, rowsWidth = .40f, title = tr("O aplikaciji"),
        onActivate = { ri ->
            when (ri.id) {
                "ver" -> onSection("update"); "new" -> WhatsNew.show = true; "dev" -> onSub("device")
                // owner 30.12.: NEW DAWN — the score stands on the right; OK measures again (no window)
                "score" -> if (Nd.on) { Perf.remeasure(ctx); Nd.say(trf("Izmjereno: %s / 100", Perf.score)) } else dlg = ri.id
                "crash", "priv", "lic", "help" -> dlg = ri.id
            }
        }) { ri ->
        when (ri.id) {
            "ver" -> RotorInfo(null, ri.label, if (u != null) trf("Dostupna %s", u.name) else tr("✓ Najnovija verzija"), tr("OK · Otvori")) {
                androidx.compose.foundation.layout.Column { PretorianLogo(Modifier.height(64.dp)); Spacer(Modifier.height(10.dp)); ChosenList(listOf("PRETORIAN " + BuildInfo.VERSION)) } }  // i18n-ignore
            "new" -> RotorInfo(ri.icon, ri.label, tr("Šta je novo u ovoj verziji."), tr("OK · Otvori")) {
                if (Nd.on) { val nb = remember { WhatsNew.notes(ctx).take(2) }
                    androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        nb.forEach { (h, ls) -> T(h, 19.sp, Color.White, FontWeight.Bold, maxLines = 2); ls.take(3).forEach { l -> T("• $l", 16.sp, Color(0xFFDDE1E6), maxLines = 2) } }  // i18n-ignore
                    } } else ChosenList(listOf(trf("Verzija %s", BuildInfo.VERSION))) }
            "dev" -> RotorInfo(ri.icon, ri.label, tr("procesor, RAM, ekran, mreža"), tr("OK · Otvori")) { ChosenList(listOf(android.os.Build.MODEL)) }
            "score" -> if (Nd.on) NdScoreSide() else RotorInfo(ri.icon, ri.label, tr("Koliko je uređaj jak za PRETORIAN (procesor, memorija, ekran). To nije mjerenje brzine same aplikacije ni stabilnosti streama."), tr("OK · Detalji")) {
                androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        T(Perf.score.toString(), 44.sp, Rot.Text, FontWeight.Bold); T(" / 100", 20.sp, Rot.Soft)  // i18n-ignore
                        Spacer(Modifier.width(16.dp)); T(android.os.Build.MODEL + " · " + (if (Perf.lite) "Lite" else "Full"), 16.sp, Rot.Soft, maxLines = 1)  // i18n-ignore
                    }
                    Box(Modifier.width(320.dp).height(8.dp).clip(Pill).background(Color(0x33FFFFFF))) {
                        Box(Modifier.fillMaxWidth((Perf.score / 100f).coerceIn(0f, 1f)).fillMaxHeight().background(Color(0xFF5EEAD4)))
                    }
                    Perf.parts.take(5).forEach { (k, v) -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        T(k, 15.sp, Rot.Soft, modifier = Modifier.width(200.dp), maxLines = 1); T(v, 15.sp, Rot.Text, FontWeight.SemiBold, maxLines = 1) } }
                }
            }
            "crash" -> RotorInfo(ri.icon, ri.label, tr("pogledaj ili izvezi zapis"), tr("OK · Otvori")) { ChosenList(listOf(if (crash == null) tr("Nema grešaka") else tr("Ima zapis"))) }
            "priv" -> RotorInfo(ri.icon, ri.label, tr("Playliste, lozinke, PIN, favoriti i gledano čuvaju se samo na ovom uređaju. Na internet idu samo zahtjevi prema tvom provideru, slike i opisi filmova (TMDB) i provjera nove verzije."), tr("OK · Otvori"))
            "lic" -> RotorInfo(ri.icon, ri.label, tr("Otvoreni kod"), tr("OK · Otvori"))
            else -> RotorInfo(ri.icon, ri.label, tr("prvi koraci, daljinski, prečice"), tr("OK · Otvori"))
        }
    }
    when (dlg) {
        "score" -> Popup(trf("Ocjena boxa %s/100", Perf.score), { dlg = null }, width = 600.dp) {
            Perf.parts.forEach { (k, v) ->
                Row(Modifier.fillMaxWidth().clip(Rnd(10.dp)).background(C.Rail).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    T(k, 13.sp, C.Muted, modifier = Modifier.weight(1f)); T(v, 13.sp, C.Text, FontWeight.Bold)
                }
            }
            T("Ocjena se izmjeri jednom i ostaje ista.", 12.sp, C.Muted)
            OptionRow("Izmjeri ponovo", R.drawable.lc_refresh_cw) { Perf.remeasure(ctx); dlg = null; scope.launch { delay(50); dlg = "score" } }
        }
        "help" -> HelpCenter({ dlg = null }) { id -> dlg = null; onSection(id) }
        "lic" -> TextSheet(tr("Licence"), { dlg = null }, R.drawable.lc_file) {
            T(tr("PRETORIAN koristi ove biblioteke otvorenog koda. Hvala njihovim autorima."), 18.sp, Rot.Soft, maxLines = 3)
            TextSection(R.drawable.lc_layout_grid, "Jetpack Compose · Apache 2.0", listOf(tr("Crta sve ekrane i menije aplikacije.")))  // i18n-ignore
            TextSection(R.drawable.lc_play, "Media3 / ExoPlayer · Apache 2.0", listOf(tr("Plejer: kanali, filmovi, serije, titlovi i zvuk.")))  // i18n-ignore
            TextSection(R.drawable.lc_volume, "FFmpeg audio (Jellyfin media3-ffmpeg-decoder) · GPL-3.0", listOf(tr("Dekoder zvuka AC3, E-AC3, MP2 i DTS kad ih uređaj nema."), tr("Izvorni kod je javan na GitHubu:"), GH_SRC))
            TextSection(R.drawable.lc_image, "Coil · Apache 2.0", listOf(tr("Učitava i čuva postere, logotipe i slike.")))  // i18n-ignore
            TextSection(R.drawable.lc_cloud, "OkHttp · Apache 2.0", listOf(tr("Mrežni zahtjevi prema provajderu i servisima.")))  // i18n-ignore
            TextSection(R.drawable.lc_smartphone, "ZXing · Apache 2.0", listOf(tr("Pravi QR kodove za telefon (playlista, izvještaj).")))  // i18n-ignore
            TextSection(R.drawable.lc_shapes, "Lucide · ISC", listOf(tr("Ikone u aplikaciji.")))  // i18n-ignore
            TextSection(R.drawable.lc_type, "Inter · SIL Open Font License 1.1", listOf(tr("Font svih tekstova.")))  // i18n-ignore
            TextSection(R.drawable.lc_film, "TMDB", listOf("This product uses the TMDB API but is not endorsed or certified by TMDB."))  // i18n-ignore
        }
        "priv" -> TextSheet(tr("Privatnost"), { dlg = null }, R.drawable.lc_shield_check) {
            T(tr("Šta PRETORIAN čuva, šta šalje na internet i kome — jasno i bez sitnih slova."), 19.sp, Rot.Soft, maxLines = 3)
            TextSection(R.drawable.lc_hard_drive, tr("Ostaje samo na ovom uređaju"), listOf(
                tr("Playliste i prijave (korisnik, lozinka, adresa servera)."), tr("PIN, roditeljska kontrola i sakrivene kategorije."),
                tr("Favoriti, Moja lista, Nastavi gledati i historija."), tr("Sve postavke, zapisi dijagnostike i automatske kopije (backup).")))
            TextSection(R.drawable.lc_cloud, tr("Šta ide na internet i kome"), listOf(
                tr("Tvoj provajder: lista kanala, filmova i serija, EPG i sam stream."),
                tr("Opisi i slike filmova i serija: TMDB, Cinemeta, TVmaze i Wikipedia (samo naziv i godina naslova)."),
                tr("Logotipi kanala: iptv-org; automatski prijevod opisa: Google Translate (samo tekst opisa)."),
                tr("Titlovi: Podnapisi; OpenSubtitles.com i SubDL samo ako uneseš svoj ključ."),
                tr("Sport: ESPN (rezultati i raspored); API-Football samo s tvojim ključem."),
                tr("Ažuriranje: GitHub (provjera i preuzimanje nove verzije)."),
                tr("Kad tvoj DNS ne radi: upit za adresu servera preko Cloudflare ili Google DNS-a."),
                tr("Test brzine (Cloudflare) samo kad ga ti pokreneš u Dijagnostici.")))
            TextSection(R.drawable.lc_eye_off, tr("Šta se nikad ne šalje"), listOf(
                tr("Nema reklama, praćenja ni analitike."),
                tr("Dijagnostički izvještaj napušta uređaj samo kad ga ti preuzmeš telefonom preko QR koda, u kućnoj mreži."),
                tr("Lozinke, PIN i ključevi nikad nisu u izvještaju.")))
            TextSection(R.drawable.lc_trash_2, tr("Kako sve obrisati"), listOf(
                tr("Postavke › Sistem i održavanje › Pohrana i resetovanje › Obriši sve podatke aplikacije."),
                tr("Backup kopije možeš zaključati lozinkom (Backup i vraćanje › Napredno).")))
        }
        "crash" -> TextSheet(tr("Izvještaj o greškama"), { dlg = null }, R.drawable.lc_file_text) {
            T(tr(if (crash == null) "Nema grešaka" else "Zadnji pad ili zamrzavanje:"), 20.sp, Rot.Text, FontWeight.SemiBold)
            crash?.let { T(it.take(4000), 15.sp, Rot.Soft, maxLines = 200) }
            T(tr("Kompletan izvještaj: Postavke › Sistem i održavanje › Dijagnostika › Kreiraj kompletan izvještaj."), 16.sp, Rot.Soft, maxLines = 3)
        }
        else -> {}
    }
}



/** the playlist whose groups/channels or EPG are being edited (null = all / the active one) */
object PlEdit { var id: String? = null }

object AboutMem { var sel: String? = null }

/** owner 30.11.: Help — topics on the rotor with their explanation on the right, and a search through Help AND Settings */
private val HELP = listOf(
    Triple(R.drawable.lc_sliders_horizontal, "Daljinski i navigacija", "▲▼ kreću kroz meni na luku, OK otvara, dugi OK otvara opcije (premjesti, sakrij, ukloni). Nazad uvijek ide jedan korak nazad i vraća te na isti red. ◀ i ▶ prelaze između lijeve i desne strane."),
    Triple(R.drawable.lc_tv, "TV i EPG", "Grupe pa kanali na luku; prvi OK pokazuje kanal u malom prozoru, drugi OK preko cijelog ekrana. U plejeru ▲▼ otvaraju radnje (Favoriti, EPG, Catch-up, Slika, Historija, Više), CH+ i CH− mijenjaju kanal, brojevi biraju kanal."),
    Triple(R.drawable.lc_film, "Filmovi i serije", "Kategorije na luku, desno po četiri cijela plakata. OK otvara film ili seriju, dugi OK dodaje u Moju listu. Nastavi gledati pamti gdje si stao."),
    Triple(R.drawable.lc_captions, "Titlovi i zvuk", "U plejeru Titlovi: titlovi providera, online verzije, veličina titla i pomak (sync). Zvuk bira drugi jezik ili pomak zvuka. Zadani jezici se biraju u Postavke › Plejer."),
    Triple(R.drawable.lc_rotate_ccw, "Catch-up", "Kanali s arhivom imaju Catch-up u traci plejera: izaberi dan i emisiju, OK je pušta od početka."),
    Triple(R.drawable.lc_trophy, "Sport", "Utakmice uživo, predstojeće i završene; ◀ otvara kategorije. OK na utakmici s kanalom pokazuje pregled, drugi OK preko cijelog ekrana. Sportove, timove i takmičenja biraš u Postavke › Sport."),
    Triple(R.drawable.lc_star, "Favoriti i liste", "Zvijezda u plejeru dodaje kanal u Favorite. Dugi OK na grupi ili kanalu › Promijeni raspored: ▲▼ jedno mjesto, ◀ na vrh, ▶ na dno, OK sprema."),
    Triple(R.drawable.lc_lock, "Roditeljska kontrola i PIN", "Zadani PIN je 0000 — promijeni ga u Postavke › Roditeljska kontrola. Tamo sakrivaš kategorije za odrasle i biraš dnevno vrijeme gledanja."),
    Triple(R.drawable.lc_archive, "Backup i ažuriranje", "Backup i vraćanje čuva postavke i liste; zamrznuta kopija se nikad ne briše sama. Ažuriranje sam provjerava novu verziju; Ažuriraj sada je instalira."),
    Triple(R.drawable.lc_gauge2, "Dijagnostika i problemi sa streamom", "Zapis streama pokazuje zastoje i kanale koji najčešće staju. Kreiraj kompletan izvještaj pa ga skeniraj telefonom i pošalji developeru."),
)

@Composable
internal fun HelpCenter(onDismiss: () -> Unit, openSetting: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    var ask by remember { mutableStateOf(false) }
    val topics = HELP.filter { (_, t, b) -> q.isBlank() || listOf(t, b, tr(t), tr(b)).any { it.contains(q, ignoreCase = true) } }
    val hits = if (q.length >= 2) SettingsSearchIndex.find(q) else emptyList()
    val items = listOf(RotorItem("q", if (q.isBlank()) tr("Traži u pomoći i postavkama") else "\u201C" + q + "\u201D", R.drawable.lc_search)) +
        topics.mapIndexed { i, (ic, t, _) -> RotorItem("t:" + HELP.indexOfFirst { it.second == t }, tr(t), ic) } +
        hits.map { h -> RotorItem("s:" + h.id, h.title, R.drawable.lc_settings, chevron = true) }
    RotorSheet(onDismiss) {
        Rotor(items, HelpMem.sel ?: items.getOrNull(1)?.id ?: "q", onSelect = { HelpMem.sel = it.id }, rowsWidth = .40f, title = tr("Pomoć"),
            onActivate = { ri -> when {
                ri.id == "q" -> ask = true
                ri.id.startsWith("s:") -> openSetting(ri.id.removePrefix("s:"))
            } }) { ri ->
            when {
                ri.id == "q" -> RotorInfo(R.drawable.lc_search, ri.label, tr("Upiši riječ (npr. titl, PIN, catch-up): pokazuju se teme pomoći i postavke s tim imenom. OK na postavci te vodi pravo na nju."), tr("OK · Traži"))
                ri.id.startsWith("s:") -> RotorInfo(R.drawable.lc_settings, ri.label, hits.firstOrNull { "s:" + it.id == ri.id }?.path, tr("OK · Otvori"))
                else -> HELP.getOrNull(ri.id.removePrefix("t:").toIntOrNull() ?: -1)?.let { (ic, t, b) -> RotorInfo(ic, tr(t), tr(b)) }
            }
        }
    }
    if (ask) TextDialog(tr("Pomoć"), tr("Traži"), q, onDismiss = { ask = false }) { v -> q = v; ask = false; HelpMem.sel = null }
}

object HelpMem { var sel: String? = null }
private const val GH_SRC = "github.com/KarlAgathon/PRETORIAN"  // i18n-ignore



/** 30 s, 5 min, 3 h, daily — for the background check intervals */
fun everyStr(sec: Int): String = when {
    sec < 60 -> trf("%s s", sec)
    sec < 3600 -> trf("%s min", sec / 60)
    sec >= 86400 -> tr("dnevno")
    else -> trf("%s h", sec / 3600)
}

/** Settings › Appearance & Language › Appearance: one design for everyone, only text size and the performance profile. */
@Composable
internal fun AppearanceV2() {
    var rev by remember { mutableIntStateOf(0) }
    key(rev) {
        SetPage("Izgled") {
            // NEW DAWN is the default look; NAVY SKY (the rotor) stays available and is never removed
            SetDrop("Dizajn", tr("NEW DAWN: staklene liste i fotografije. NAVY SKY: klasični rotor."), listOf("NEW DAWN", "NAVY SKY"),  // i18n-ignore
                if (Nd.on) 0 else 1) { Nd.set(if (it == 0) "nd" else "navy"); rev++ }  // i18n-ignore
            SetSlider("Veličina teksta", "za gledanje s daljeg kauča · 90 – 120 %", Tune.textSize, 90, 120, 5, { "$it %" }) { Tune.textSize = it; Tune.save() }
            if (!Nd.on) SetSwitch("Zvuk rotora", "tihi klik pri svakom koraku menija", RotorSound.enabled) { RotorSound.enabled = it; rev++ }
            LookOptions()
            SetSection("Rad")
            // owner 30.11.: only the name on the arc; what Lite / Full does and what runs now stand on the right
            SetDrop("Način rada", tr("Lite štedi memoriju i procesor na slabijim uređajima. Izgled i funkcije ostaju isti.") + " " +
                trf("Sada radi: %s", if (Perf.lite) "Lite" else "Full") + " · " + trf("Ocjena uređaja %s/100 · %s GB RAM", Perf.score, String.format("%.1f", Perf.ramGb)),  // i18n-ignore
                Perf.MODES, Perf.mode.coerceIn(0, Perf.MODES.lastIndex)) { Perf.set(it); rev++ }
        }
    }
}


/** owner 30.12. (approved picture 10): a ring with the score, one sentence, a bar per part with its points */
@Composable
private fun NdScoreSide() {
    val sc = Perf.score
    val word = tr(when { sc >= 85 -> "Odlično"; sc >= 70 -> "Vrlo dobro"; sc >= 50 -> "Dobro"; else -> "Slabije" })
    val weak = Perf.parts.minByOrNull { (_, v) -> v.split('/').let { (it.getOrNull(0)?.toFloatOrNull() ?: 0f) / (it.getOrNull(1)?.toFloatOrNull() ?: 1f) } }?.first
    Column(Modifier.fillMaxSize().padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    val st = androidx.compose.ui.graphics.drawscope.Stroke(12.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    drawArc(Color.White.copy(alpha = .15f), 0f, 360f, false, style = st)
                    drawArc(Color.White, -90f, 360f * sc / 100f, false, style = st)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) { T(sc.toString(), 40.sp, Color.White, FontWeight.Bold); T(tr("od 100"), 14.sp, Color(0xFFCFD5DE)) }
            }
            Spacer(Modifier.width(24.dp))
            Column(Modifier.weight(1f)) {
                NdCutText(tr("Ocjena uređaja") + " · " + word, 22f, Color.White, FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                T(trf("%s · %s. Slabija tačka: %s.", android.os.Build.MODEL, if (Perf.lite) "Lite" else "Full", weak ?: "—"), 17.sp, Color(0xFFDDE1E6), maxLines = 3)  // i18n-ignore
            }
        }
        Perf.parts.take(6).forEach { (k, v) ->
            val (a, b) = v.split('/').let { (it.getOrNull(0)?.toFloatOrNull() ?: 0f) to (it.getOrNull(1)?.toFloatOrNull() ?: 1f) }
            val f = (a / b).coerceIn(0f, 1f)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                NdCutText(k, 17f, Color.White, FontWeight.SemiBold, Modifier.width(190.dp))
                Box(Modifier.weight(1f).height(12.dp).clip(Rnd(6.dp)).background(Color(0x26FFFFFF))) {
                    Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(Rnd(6.dp)).background(if (f < .6f) Color(0xFFFFD166) else Color.White)) }
                Spacer(Modifier.width(14.dp))
                T(v, 17.sp, Color.White, FontWeight.Bold, modifier = Modifier.width(64.dp))
            }
        }
        Box(Modifier.clip(Rnd(8.dp)).background(Color(0x33FFFFFF)).padding(horizontal = 12.dp, vertical = 6.dp)) { T(tr("OK · Izmjeri ponovo"), 15.sp, Color.White, FontWeight.SemiBold) }
    }
}
