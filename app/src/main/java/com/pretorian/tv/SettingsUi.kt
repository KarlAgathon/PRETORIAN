package com.pretorian.tv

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
import androidx.compose.runtime.CompositionLocalProvider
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

private data class Section(val id: String, val icon: Int, val title: String, val sub: String)



/** Playlist being edited in "Add playlist" (null = a new one). */
object EditPlaylist { var target: Playlist? = null }

/** The same ▲ ▼ buttons everywhere something is reordered (Home rows, playlists, EPG…): grey at the top / bottom,
 *  the focus stays on the button of the moved item, so it follows the row. */
@Composable
fun UpDown(key: String, index: Int, last: Int, onMove: (Int) -> Unit) {
    listOf(-1 to "▲", 1 to "▼").forEach { (d, g) ->  // i18n-ignore
        val can = if (d < 0) index > 0 else index < last
        Focusable(modifier = Modifier.size(48.dp).border(1.dp, C.Line, Rnd(12.dp)),
            onClick = { if (can) { onMove(d); SetFocus.last = "$key:$d"; SetFocus.pending = true } },
            focusRequester = setFocusFr("$key:$d"), shape = Rnd(12.dp), normal = Color.Transparent, focused = C.Red, zoom = 1f) { f ->
            T(g, 14.sp, if (!can) C.Line else if (f) C.OnRed else C.Text, FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
        }
    }
}

/** A row with its own on/off pill: OK on the name opens the menu, Right → the pill, OK switches it at once. */
@Composable
fun PillRow(key: String, title: String, sub: String?, on: Boolean, titleColor: Color? = null, modifier: Modifier = Modifier,
            onLong: (() -> Unit)? = null, onToggle: () -> Unit, onOpen: () -> Unit) {
    Row(modifier.height(if (sub != null) 56.dp else 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Focusable(modifier = Modifier.weight(1f).fillMaxHeight().border(1.dp, C.Line, Rnd(12.dp)),
            onClick = { SetFocus.last = key; onOpen() }, onMenu = onLong, onFocus = { SetFocus.last = key }, focusRequester = setFocusFr(key),
            shape = Rnd(12.dp), normal = C.Rail, focused = C.Red, zoom = 1f) { f ->
            Column(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.Center) {
                T(title, 15.sp, if (f) C.OnRed else (titleColor ?: C.Text), FontWeight.SemiBold, maxLines = 1)
                if (sub != null) T(sub, 12.sp, if (f) C.OnRed.copy(alpha = 0.65f) else C.Muted, maxLines = 1)
            }
        }
        Focusable(modifier = Modifier.width(118.dp).fillMaxHeight().border(1.dp, C.Line, Rnd(12.dp)),
            onClick = { SetFocus.last = "$key:sw"; SetFocus.pending = true; onToggle() }, focusRequester = setFocusFr("$key:sw"),
            shape = Rnd(12.dp), normal = C.Rail, focused = C.Red, zoom = 1f) { f ->
            Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                T(if (on) "Aktivna" else "Isključena", 12.sp, if (f) C.OnRed else if (on) C.Green else C.Muted, FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
                Toggle(on, f, height = 20.dp)
            }
        }
    }
}

/** EPG sources: all of them ([pl] null) or the ones that apply to one playlist (its menu › EPG of this playlist). */
@Composable
private fun EpgSourcesBlock(pl: Playlist?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var add by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<EpgSources.Src?>(null) }
    var menu by remember { mutableStateOf<EpgSources.Src?>(null) }
    var defFor by remember { mutableStateOf<EpgSources.Src?>(null) }
    var updating by remember { mutableStateOf(false) }
    val pls = remember { Store.playlists(ctx) }
    val all = remember(EpgSources.rev) { EpgSources.list() }
    val list = all.filter { pl == null || it.pid == null || it.pid == pl.id }
    if (Nd.on) { NdEpgRows(pl, pls, list, updating, { updating = it }, { add = true }, { menu = it }) } else {
    T("XMLTV link (.xml ili .xml.gz) ili fajl. Redoslijed: zadani EPG, pa ostali uključeni, pa providerov.", 12.sp, C.Muted, maxLines = 1)
    // the provider's own guide: can be switched off too, but not edited or deleted
    (if (pl != null) listOf(pl) else pls).filter { it.type == SourceType.XTREAM }.forEach { p ->
        PillRow("epgprov:${p.id}", trf("%s · od providera", p.name), tr("ugrađeni program providera"), EpgSources.providerOn(p.id),
            onToggle = { EpgSources.setProvider(p.id, !EpgSources.providerOn(p.id)); Repo.clear() }) { EpgSources.setProvider(p.id, !EpgSources.providerOn(p.id)); Repo.clear() }
    }
    list.forEachIndexed { i, s ->
        val defNames = if ("*" in s.def) listOf(tr("sve playliste")) else pls.filter { it.id in s.def }.map { it.name }
        val status = when {
            s.error != null -> trf("Greška: %s", s.error)
            s.channels >= 0 -> trf("%s kanala · osvježeno %s", s.channels, java.text.SimpleDateFormat("d. M. HH:mm", java.util.Locale.getDefault()).format(java.util.Date(s.at)))
            else -> tr("Još nije provjeren")
        }
        val sub = (if (defNames.isNotEmpty()) "⭐ " + trf("zadani za %s", defNames.joinToString(", ")) + " · " else "") + status
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PillRow("epg:${s.id}", s.name, sub, s.on, titleColor = if (s.error != null) C.Danger else null, modifier = Modifier.weight(1f),
                onLong = { EpgSources.update(s.copy(on = !s.on)); Repo.clear() },
                onToggle = { EpgSources.update(s.copy(on = !s.on)); Repo.clear() }) { menu = s }
            UpDown("epg:${s.id}", i, list.lastIndex) { d -> EpgSources.move(s, d) }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button("＋ Dodaj EPG", null) { add = true }  // i18n-ignore
        if (list.isNotEmpty()) Button(if (updating) "Osvježavam…" else "Osvježi sve EPG-ove", R.drawable.lc_refresh_cw) {
            if (updating) return@Button
            updating = true
            scope.launch { list.forEach { try { EpgSources.refresh(it) } catch (_: Exception) {} }; Repo.clear(); updating = false }
        }
    }
    }
    if (add) EpgForm(null, pl, onDismiss = { add = false }) { n, v, sh, ev, def ->
        add = false
        val s = EpgSources.add(v, null, n, def, sh, ev); scope.launch { EpgSources.refresh(s); Repo.clear() }
    }
    edit?.let { s ->
        EpgForm(s, pl, onDismiss = { edit = null }) { n, v, sh, ev, def ->
            edit = null
            val changed = v != s.url
            val e = s.copy(url = v, name = n.ifBlank { EpgSources.nameOf(v) }, shift = sh, every = ev, def = def,
                channels = if (changed) -1 else s.channels, error = if (changed) null else s.error)
            EpgSources.update(e); Repo.clear(); if (changed) scope.launch { EpgSources.refresh(e); Repo.clear() }
        }
    }
    if (Nd.on) menu?.let { s ->
        val i = list.indexOf(s)
        NdActionMenu(s.name, listOf(
            NdAction(if (s.on) R.drawable.lc_eye_off else R.drawable.lc_check, tr(if (s.on) "Ugasi" else "Uključi")) { EpgSources.update(s.copy(on = !s.on)); Repo.clear() },
            NdAction(R.drawable.lc_refresh_cw, tr("Osvježi sada")) { scope.launch { EpgSources.refresh(s); Repo.clear() } },
            NdAction(R.drawable.lc_pencil, tr("Uredi")) { edit = s },
            NdAction(R.drawable.lc_star, tr("Zadani za…")) { defFor = s },
            NdAction(R.drawable.lc_arrow_up, tr("Pomjeri gore"), enabled = i > 0) { EpgSources.move(s, -1) },
            NdAction(R.drawable.lc_arrow_down, tr("Pomjeri dolje"), enabled = i in 0 until list.lastIndex) { EpgSources.move(s, 1) },
            NdAction(R.drawable.lc_trash_2, tr("Obriši")) { EpgSources.delete(s); Repo.clear() },
        )) { menu = null; SetFocus.tick++ }
    } else menu?.let { s ->
        Popup(s.name, { menu = null; SetFocus.tick++ }) {
            T(s.url.removePrefix("file://"), 12.sp, C.Muted, maxLines = 2)
            OptionRow("⭐ Zadani za…", null, sub = tr("koje playliste ga koriste prvog")) { menu = null; defFor = s }  // i18n-ignore
            OptionRow("Uredi", R.drawable.lc_pencil) { menu = null; edit = s }
            OptionRow(if (s.on) "Ugasi" else "Uključi", R.drawable.lc_check) { EpgSources.update(s.copy(on = !s.on)); Repo.clear(); menu = null }
            OptionRow("Osvježi sada", R.drawable.lc_refresh_cw) { menu = null; scope.launch { EpgSources.refresh(s); Repo.clear() } }
            OptionRow("Obriši", R.drawable.lc_trash_2, color = C.Danger) { EpgSources.delete(s); Repo.clear(); menu = null }
        }
    }
    defFor?.let { s0 ->
        val s = all.firstOrNull { it.id == s0.id } ?: s0
        Popup(trf("%s · zadani za", s.name), { defFor = null; SetFocus.tick++ }, width = 600.dp) {
            fun set(d: Set<String>) { EpgSources.update(s.copy(def = d)); Repo.clear() }
            ToggleOption("Sve playliste", "*" in s.def) { set(if ("*" in s.def) emptySet() else setOf("*")) }
            pls.forEach { p -> ToggleOption(p.name, s.isDefault(p.id)) {
                val cur = if ("*" in s.def) pls.map { it.id }.toSet() else s.def
                set(if (p.id in cur) cur - p.id else cur + p.id)
            } }
            Button("Gotovo", R.drawable.lc_check, primary = true) { defFor = null; SetFocus.tick++ }
        }
    }
}

/** One choice with the pill switch (used in pickers). */
@Composable
fun ToggleOption(label: String, on: Boolean, onClick: () -> Unit) {
    Focusable(modifier = Modifier.fillMaxWidth().height(44.dp), onClick = onClick, shape = Rnd(10.dp), normal = Color.Transparent, focused = C.CardHi, zoom = 1f) { _ ->
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            T(label, 14.sp, if (on) C.Text else C.Muted, FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f))
            Toggle(on, height = 20.dp)
        }
    }
}

/** Add / edit an EPG: name, address (link or a file from USB / disk), time shift, refresh, default for… */
@Composable
internal fun EpgForm(src: EpgSources.Src?, pl: Playlist?, onDismiss: () -> Unit, onOk: (String, String, Int, Int, Set<String>) -> Unit) {
    val ctx = LocalContext.current
    val pls = remember { Store.playlists(ctx) }
    var name by remember { mutableStateOf(src?.name ?: "") }
    var link by remember { mutableStateOf(src?.url ?: "") }
    var shift by remember { mutableIntStateOf(src?.shift ?: 0) }
    var every by remember { mutableIntStateOf(src?.every ?: 0) }
    var def by remember { mutableStateOf(src?.def ?: (if (pl != null) setOf(pl.id) else emptySet())) }
    var pick by remember { mutableStateOf<String?>(null) }
    val fr = remember { FocusRequester() }
    val shifts = (-3..3).toList()
    val evs = listOf(0, 12, 24)
    val evNames = listOf("S playlistom", "Svakih 12 h", "Svaka 24 h")
    // directive S-04: the form centred on the screen (the arc never crosses the fields); the keyboard opens only on OK
    RotorSheet(onDismiss) { CompositionLocalProvider(LocalArcFrame provides null) {
    Column(Modifier.align(Alignment.Center).fillMaxWidth(.62f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        T(if (src == null) "Dodaj EPG" else "Uredi EPG", 28.sp, Rot.Text, FontWeight.Bold)
        Field("Ime", name, { name = it }, Modifier.fillMaxWidth().focusRequester(fr))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Field("Adresa (http://…/epg.xml ili .xml.gz)", link.removePrefix("file://"), { link = it }, Modifier.weight(1f), KeyboardType.Uri)
            Button("Fajl…", R.drawable.lc_file) { pick = "file" }
        }
        OptionRow("Pomak vremena", null, value = if (shift == 0) tr("Bez pomaka") else (if (shift > 0) "+" else "") + shift + " h") { pick = "shift" }  // i18n-ignore
        OptionRow("Osvježavanje", null, value = tr(evNames[evs.indexOf(every).coerceAtLeast(0)])) { pick = "every" }
        OptionRow("Zadani za…", null, value = if ("*" in def) tr("Sve playliste") else if (def.isEmpty()) tr("Nijednu") else pls.filter { it.id in def }.joinToString(", ") { it.name }) { pick = "def" }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)) {
            Button("Spremi", R.drawable.lc_check, primary = true) { if (link.isNotBlank()) onOk(name.trim(), link.trim(), shift, every, def) }
            Button("Odustani", R.drawable.lc_x) { onDismiss() }
        }
    } } }
    run {
        when (pick) {
            "shift" -> Popup("Pomak vremena", { pick = null }) { shifts.forEach { h ->
                OptionRow(if (h == 0) tr("Bez pomaka") else (if (h > 0) "+" else "") + h + " h", if (h == shift) R.drawable.lc_check else null, color = if (h == shift) C.Green else null) { shift = h; pick = null } } }  // i18n-ignore
            "every" -> Popup("Osvježavanje", { pick = null }) { evs.forEachIndexed { i, e ->
                OptionRow(evNames[i], if (e == every) R.drawable.lc_check else null, color = if (e == every) C.Green else null) { every = e; pick = null } } }
            "def" -> Popup("Zadani za…", { pick = null }, width = 600.dp) {
                ToggleOption("Sve playliste", "*" in def) { def = if ("*" in def) emptySet() else setOf("*") }
                pls.forEach { p -> ToggleOption(p.name, "*" in def || p.id in def) {
                    val cur = if ("*" in def) pls.map { it.id }.toSet() else def
                    def = if (p.id in cur) cur - p.id else cur + p.id
                } }
                Button("Gotovo", R.drawable.lc_check, primary = true) { pick = null }
            }
            "file" -> FilePicker("Izaberi EPG fajl", setOf("xml", "gz"), onDismiss = { pick = null }) { bytes, fname ->
                try {
                    val f = java.io.File(ctx.filesDir, "epg_" + System.currentTimeMillis().toString(36) + (if (fname.endsWith(".gz")) ".xml.gz" else ".xml"))
                    f.writeBytes(bytes); link = "file://" + f.path; if (name.isBlank()) name = fname.substringBefore('.')
                } catch (_: Exception) {}
                pick = null
            }
            else -> {}
        }
    }
    LaunchedEffect(Unit) { try { fr.requestFocus() } catch (_: Exception) {} }
}

/** "Bosanski, Hrvatski, Engleski" from "bs,hr,en" */
fun langList(codes: String): String = codes.split(',').filter { it.isNotBlank() }.joinToString(", ") { Langs.label(it) }

/* ---------------------------------------------------------------- language */


fun setAppLang(ctx: android.content.Context, code: String) {
    if (code == "sr-Latn") { Look.lang = "sr"; Look.latin = true } else { Look.lang = code; Look.latin = false }  // i18n-ignore
    Look.save(ctx)
    val l = Langs.of(code)
    Toast.makeText(ctx, tr("Jezik promijenjen") + ": " + (l?.native ?: code), Toast.LENGTH_SHORT).show()
}

/* ---------------------------------------------------------------- reminders */


/* ---------------------------------------------------------------- backup */


/* ---------------------------------------------------------------- parental */


/* ---------------------------------------------------------------- update + about */


/** Osnovno shows only what everyone needs; Napredno shows everything. */
/** Every option is always there (Lite only saves the box, it hides nothing); only simple mode has no Settings. */
// eight categories in this order (approved), one menu at a time
private val SECTIONS2 = listOf(
    Section("sources", R.drawable.lc_list, "Playliste", "Dodaj, uredi, osvježi, EPG"),
    Section("playback", R.drawable.lc_play, "Reprodukcija", "Plejer, titlovi, zvuk, stream"),
    Section("appearance", R.drawable.lc_languages, "Izgled i jezik", "Jezik, veličina teksta, Lite / Full"),
    Section("home", R.drawable.lc_house, "Početna i navigacija", "Pokretanje s boxom, rad u pozadini, mreža"),
    Section("privacy", R.drawable.lc_shield_check, "Roditeljska kontrola", "PIN i skrivene kategorije"),
    Section("sportscenter", R.drawable.lc_trophy, "Sport", "Sportovi, timovi, takmičenja i obavještenja"),
    Section("system", R.drawable.lc_settings, "Sistem i održavanje", "Uređaj, backup, ažuriranje, dijagnostika"),
    Section("notify", R.drawable.lc_bell, "Obavještenja i podsjetnici", "Emisije i utakmice"),
)

private data class SettingsLink(val id: String, val title: String, val sub: String, val icon: Int)
private val SETTINGS_LINKS = mapOf(
    "sources" to listOf(
        SettingsLink("playlists", "Playliste", "Dodavanje, aktivacija i osvježavanje", R.drawable.lc_list),
        SettingsLink("epg", "EPG izvori", "Programski vodič i pomak vremena", R.drawable.lc_calendar),
        SettingsLink("groups", "Grupe i kanali", "Redoslijed, skrivanje i zaključavanje", R.drawable.lc_layers),
    ),
    "playback" to listOf(
        SettingsLink("player", "Plejer", "Titlovi, zvuk, stream i kontrole", R.drawable.lc_play),
    ),
    "appearance" to listOf(
        SettingsLink("language", "Jezik", "Jezik menija i opisa sadržaja", R.drawable.lc_languages),
        SettingsLink("look", "Izgled", "Veličina teksta i performanse", R.drawable.lc_palette),
    ),
    "home" to listOf(
        SettingsLink("general", "Pokretanje i mreža", "Start s boxom, rad u pozadini, mreža", R.drawable.lc_settings),
    ),
    "privacy" to listOf(
        SettingsLink("pin", "PIN", "Promijeni PIN i gdje se traži", R.drawable.lc_key_round),
        SettingsLink("parental", "Roditeljska kontrola", "Skrivene kategorije i vrijeme gledanja", R.drawable.lc_lock),
    ),
    "sportscenter" to listOf(
        SettingsLink("sports", "Sport", "Država, timovi i obavještenja", R.drawable.lc_trophy),
    ),
    // notifications (what the app tells by itself) and reminders (what you asked for) are two different things
    "notify" to listOf(
        SettingsLink("notifications", "Obavještenja", "Šta ti aplikacija sama javlja", R.drawable.lc_bell),
        SettingsLink("reminders", "Podsjetnici", "Emisije, filmovi, serije i utakmice", R.drawable.lc_clock),
    ),
    // Updates first; device facts are in About (approved)
    "system" to listOf(
        SettingsLink("update", "Ažuriranje", "Provjeri i instaliraj novu verziju", R.drawable.lc_download),
        SettingsLink("backup", "Backup i vraćanje", "Sačuvaj ili vrati postavke", R.drawable.lc_archive),
        SettingsLink("diagnostics", "Dijagnostika", "Zastoji, pali kanali i rušenja", R.drawable.lc_gauge2),
        SettingsLink("usage", "Statistika korištenja", "Gledanje, promet, VPN i kvalitet", R.drawable.lc_bar_chart),
        SettingsLink("storage", "Pohrana i resetovanje", "Privremeni podaci i vraćanje na početno", R.drawable.lc_trash_2),
        SettingsLink("about", "O aplikaciji", "Verzija, uređaj i licence", R.drawable.lc_info),
    ),
)

/** Search › Settings: every settings page by its name, what it holds and the words people use for it. */
data class SettingHit(val id: String, val title: String, val path: String)
object SettingsSearchIndex {
    private val WORDS = mapOf(
        "playlists" to "playlista, Xtream, M3U, Stalker, dodaj, osvježi, provajder, server",
        "epg" to "EPG, vodič, program, pomak, vrijeme",
        "groups" to "grupe, kanali, redoslijed, sakrij, zaključaj",
        "player" to "plejer, titl, titlovi, zvuk, audio, dekoder, bafer, AFR, pomak zvuka, eksterni plejer, trailer",
        "general" to "start, pokretanje, box, pozadina, mreža, User-Agent, udpxy",
        "reminders" to "podsjetnik, emisija, utakmica, obavijest",
        "sports" to "sport, tim, liga, država, rezultati",
        "language" to "jezik, prevod, meni",
        "look" to "izgled, tekst, veličina, Lite, Full, performanse, zvuk rotora, pozadina, kontrast",
        "pin" to "PIN, šifra, zaključavanje",
        "parental" to "roditeljska kontrola, djeca, odrasli, kategorije, vrijeme gledanja",
        "backup" to "backup, vraćanje, USB, fajl, lozinka",
        "update" to "ažuriranje, nova verzija",
        "about" to "o aplikaciji, verzija, licence, privatnost, pomoć",
        "diagnostics" to "dijagnostika, zapis, greške, stream log",
        "device" to "uređaj, box, memorija, RAM, mreža, IP, keš, ocjena",
        "playermore" to "eksterni plejer, vanjski plejer, jezici titla, jezici zvuka, file manager",
    )
    /** sub-pages that open from inside a page: searchable, opened with their full path */
    private val SUB_LINKS = listOf(
        "playback" to SettingsLink("playermore", "Više opcija plejera", "Vanjski plejer, jezici titla i zvuka, file manager", R.drawable.lc_play),
        "system" to SettingsLink("device", "O uređaju", "Procesor, RAM, ekran, mreža", R.drawable.lc_info),
    )
    /** directive S-01: words in other languages, abbreviations and the names of the options inside each page (search only, never shown) */
    private val ALIASES = mapOf(
        "player" to ("subtitle subtitles subs untertitel sottotitoli altyazi subtitrare titlove titl size velicina delay offset sync pomak audio sound ton zvuk language jezik decoder dekoder buffer bafer afr efr frame rate refresh passthrough dolby ffmpeg external vanjski recover oporavak trailer skip intro credits"), // i18n-ignore
        "playermore" to ("external player externer vanjski file manager audio languages subtitle languages reset channel check"), // i18n-ignore
        "playlists" to ("playlist m3u xtream stalker portal provider refresh osvjezi add dodaj"), // i18n-ignore
        "epg" to ("epg guide tv guide programm vodic time shift pomak xml"), // i18n-ignore
        "groups" to ("groups channels gruppen kanaele hide lock rename rearrange order"), // i18n-ignore
        "language" to ("language sprache lingua dil limba app language"), // i18n-ignore
        "look" to ("appearance text size contrast background animation clock date rotor sound lite full performance"), // i18n-ignore
        "general" to ("start boot autostart background vpn network user agent udpxy exit"), // i18n-ignore
        "parental" to ("parental kids adult xxx 18 pin lock hide watching time"), // i18n-ignore
        "pin" to ("pin code password lock"), // i18n-ignore
        "sports" to ("sport football soccer team league competition notifications background refresh"), // i18n-ignore
        "update" to ("update updates version downgrade rollback auto update"), // i18n-ignore
        "backup" to ("backup restore frozen usb export import"), // i18n-ignore
        "diagnostics" to ("diagnostics report stream log stability crash device id qr export"), // i18n-ignore
        "storage" to ("storage cache reset delete data space"), // i18n-ignore
        "about" to ("about version licenses privacy device score whats new"), // i18n-ignore
        "device" to ("device cpu ram gpu memory network ip score"), // i18n-ignore
        "notifications" to ("notifications alerts bell"), // i18n-ignore
        "reminders" to ("reminders reminder alarm"), // i18n-ignore
    )
    private fun norm(t: String) = java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        .replace('đ', 'd').replace("ß", "ss")
    fun find(query: String): List<SettingHit> {
        val words = norm(query).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return (SETTINGS_LINKS.toList() + SUB_LINKS.map { it.first to listOf(it.second) }).flatMap { (sec, links) ->
            val group = SECTIONS2.firstOrNull { it.id == sec }?.title ?: ""
            links.map { l -> Triple(l, group, listOf(l.title, l.sub, WORDS[l.id] ?: "").joinToString(", ")) }
        }.mapNotNull { (l, group, text) ->
            // every word must start a word of the page's text (any language); names rank above descriptions and aliases
            val name = norm(l.title + " " + tr(l.title))
            val all = norm(text + " " + tr(text) + " " + (ALIASES[l.id] ?: ""))
            fun hit(hay: String, w: String) = Regex("(^|[^\\p{L}\\p{N}])" + Regex.escape(w)).containsMatchIn(hay)
            if (!words.all { w -> hit(all, w) || hit(name, w) }) null
            else Triple(l, group, if (words.all { hit(name, it) }) 0 else 1)
        }.sortedBy { it.third }
            .map { (l, group, _) -> SettingHit(l.id, tr(l.title), tr("Postavke") + " › " + tr(group)) }
    }
}

private fun pageTitle(id: String): String = when (id) {
    "playermore" -> "Više opcija"
    "pldetail" -> "Playlista"
    "plepg" -> "EPG"
    "device" -> "O uređaju"
    else -> SECTIONS2.firstOrNull { it.id == id }?.title
        ?: SETTINGS_LINKS.values.flatten().firstOrNull { it.id == id }?.let { l ->
            // a section with only this page is shown under the section's name
            val sec = SETTINGS_LINKS.entries.first { e -> e.value.any { it.id == id } }
            if (sec.value.size == 1) SECTIONS2.firstOrNull { it.id == sec.key }?.title ?: l.title else l.title
        } ?: "Postavke"
}

/** old names of pages that other screens may still ask for */
private fun pageId(id: String): String = when (id) { "plists" -> "playlists"; else -> id }

/**
 * Settings (Phase A): one menu at a time. Only the top page of the Settings stack is drawn; Back removes one level and
 * the page below comes back on the same row and scroll position. The app's menu rail stays hidden in Settings.
 */
@Composable
fun SettingsScreen(nav: Nav) {
    // optional: Settings behind the PIN
    var unlocked by remember { mutableStateOf(!(Prefs.bool("pin_settings") && Lock.hasPin())) }
    if (!unlocked) {
        PinDialog("Postavke", tr("Unesi PIN"), onDismiss = { nav.back() }) { pin -> val err = Lock.check(pin); if (err == null) unlocked = true; err }
        return
    }
    val ses = remember {
        SettingsStack.current().also { s ->
            SettingsNav.section?.let { id -> SettingsNav.section = null; if (!NdSet.open(s, pageId(id))) s.openPath(pageId(id), SettingsStack.openedFromSearch()) }
            if (s.stack.size == 1) SettingsNav.last?.let { s.stack[0].focus = SettingsTree.rowKey(it) }
        }
    }
    // a request while Settings is already open (a notification, a button elsewhere)
    LaunchedEffect(SettingsNav.section) { SettingsNav.section?.let { id -> SettingsNav.section = null; if (!NdSet.open(ses, pageId(id))) ses.openPath(pageId(id), false) } }
    DisposableEffect(Unit) {
        Chrome.driven = true; Chrome.rail = 0
        onDispose { Chrome.driven = false; Chrome.rail = 2 }
    }
    // Back: exactly one level; below the first level (or below a page opened from search) Settings closes
    BackHandler(enabled = true) {
        if (ses.pop()) SetFocus.pending = true else nav.back()
    }
    val top = ses.top
    LaunchedEffect(top.id) { SettingsTree.sectionOf(top.id)?.let { SettingsNav.last = it }; NdBgOverride.res = ndSettingsBg(top.id) }
    DisposableEffect(Unit) { onDispose { NdBgOverride.res = null; if (Nd.on) { Dawn.crumb = ""; NdSet.reset() } } }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val dims = if (maxHeight < 540.dp) SetDimsCompact else SetDimsNormal
        val pageScroll = remember(top) { androidx.compose.foundation.ScrollState(0) }
        CompositionLocalProvider(LocalSetDims provides dims, LocalWindowArc provides true, LocalSetScroll provides pageScroll) {
            // owner 29.12.: in NEW DAWN the list starts near the left edge (the shell already keeps the margin)
            Column(Modifier.fillMaxSize().padding(start = if (Nd.on) 0.dp else dims.pad + 12.dp, end = if (Nd.on) 0.dp else dims.pad + 12.dp, top = 4.dp)) {
                // breadcrumb: where you are, nothing to click
                val crumb = (listOf(tr("Postavke")) + ses.stack.drop(1).map { tr(pageTitle(it.id)) }).distinct().joinToString("  ›  ")
                // NEW DAWN: the path stands in the header (logo | POSTAVKE › …), not twice
                if (Nd.on) LaunchedEffect(crumb) { Dawn.crumb = ses.stack.drop(1).map { tr(pageTitle(it.id)) }.distinct().joinToString("  ›  ") }
                else T(crumb, dims.sub, C.Muted, FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(bottom = 6.dp))
                Box(Modifier.fillMaxSize()) {
                    key(top) { SettingsPage(nav, ses, top) }
                }
            }
        }
    }
}

@Composable
private fun SettingsPage(nav: Nav, ses: SetSession, e: SetEntry) {
    val ctx = LocalContext.current
    when {
        // NEW DAWN (approved 30.12.2026): categories left, overview / tabs right; NAVY SKY keeps the rotor
        e.id == SettingsTree.ROOT -> if (Nd.on) NdSettingsRoot(nav, ses, e) else SettingsRoot(nav, ses, e)
        e.id in SettingsTree.SECTIONS && (SETTINGS_LINKS[e.id]?.size ?: 0) > 1 -> SettingsHub(ses, e)
        e.id == "playlists" -> PlaylistsOverview(nav, ses, e)
        e.id == "pldetail" -> PlaylistDetail(nav, ses, e)
        e.id == "plepg" -> PlaylistEpg(ses, e)
        else -> LegacyPage {
            when (e.id) {
                "groups" -> GroupManager(nav)
                "epg" -> { val epl = PlEdit.id?.let { id -> Store.playlists(ctx).firstOrNull { it.id == id } }
                    var missing by remember { mutableStateOf(false) }
                    val mp = epl ?: Store.active(ctx)
                    if (missing && mp != null) NdEpgMissing(mp) { missing = false }
                    SetPage(if (epl != null) trf("EPG · %s", epl.name) else tr("EPG izvori"), "OK: meni · desno: uključi/ugasi · ▲ ▼ redoslijed") {
                        if (Nd.on && mp != null) SetRow("Kanali bez EPG-a", tr("prijedlozi s % sličnosti · prihvati sve preko 90 %"), "›") { missing = true }
                        EpgSourcesBlock(epl) } }
                "device" -> DeviceV2()
                "pin" -> PinV2()
                "parental" -> ParentalV2()
                "general" -> GeneralV2()
                "player" -> PlayerV2 { ses.push(it) }
                "playermore" -> PlayerMoreV2()
                "look" -> AppearanceV2()
                "storage" -> StorageResetPage()
                "language" -> LanguageV2()
                "sports" -> SportSettingsRotary()
                "reminders" -> RemindersV2(nav)
                "notifications" -> NotificationsV2()
                "diagnostics" -> DiagnosticsV2()
                "usage" -> NdUsagePage()
                "backup" -> BackupSettings()
                "update" -> UpdatesRotary()
                "about" -> AboutV2(onSub = { ses.push(it) }, onSection = { id -> if (!NdSet.open(ses, id)) ses.openPath(id, false) })
                else -> SettingsHub(ses, e)
            }
        }
    }
}

/** The main Settings menu (ROTARY 2027): the shared rotor — search first, then the eight categories. */
@Composable
private fun SettingsRoot(nav: Nav, ses: SetSession, e: SetEntry) {
    val items = ArrayList<RotorItem>()
    items += RotorItem(SettingsTree.SEARCH_ROW, tr("Traži postavku"), R.drawable.lc_search, chevron = true)
    val subs = HashMap<String, String>()
    subs[SettingsTree.SEARCH_ROW] = tr("Pronađi bilo koju postavku po imenu")
    SettingsTree.SECTIONS.forEach { id ->
        val s = SECTIONS2.firstOrNull { it.id == id } ?: return@forEach
        items += RotorItem(SettingsTree.rowKey(id), tr(s.title), s.icon, chevron = true, badge = id == "system" && Updater.available != null)
        subs[SettingsTree.rowKey(id)] = tr(s.sub)
    }
    Rotor(items, e.focus, onSelect = { e.focus = it.id },
        onActivate = { ri ->
            if (ri.id == SettingsTree.SEARCH_ROW) openScopedSearch(nav, "settings")
            else ses.push(SettingsTree.pathTo(ri.id.removePrefix("row:")).last())
        },
        onLeft = { nav.back(); true }, rowsWidth = .44f, title = SETTINGS_TITLE,
    ) { ri -> RotorInfo(ri.icon, ri.label, subs[ri.id], tr("OK · Otvori")) }
}

private const val SETTINGS_TITLE = "PRETORIAN / SETTINGS"  // i18n-ignore

/** A category with several pages: the same rotor, one entry per page; Back returns to the category on the root rotor. */
@Composable
private fun SettingsHub(ses: SetSession, e: SetEntry) {
    val links = SETTINGS_LINKS[e.id].orEmpty()
    val items = links.map { l -> RotorItem(SettingsTree.rowKey(l.id), tr(l.title), l.icon, chevron = true) }
    val subs = links.associate { SettingsTree.rowKey(it.id) to tr(it.sub) }
    Rotor(items, e.focus, onSelect = { e.focus = it.id }, onActivate = { ri -> ses.push(ri.id.removePrefix("row:")) },
        onLeft = { if (ses.pop()) SetFocus.pending = true; true }, rowsWidth = .44f, title = SETTINGS_TITLE,
    ) { ri -> RotorInfo(ri.icon, ri.label, subs[ri.id], tr("OK · Otvori")) }
}

/**
 * An existing settings page inside the new frame: the focus goes into the page when it opens,
 * and back to the row you came from (through [SetFocus]) when a level above it closes.
 */
@Composable
private fun LegacyPage(content: @Composable () -> Unit) {
    val fr = remember { FocusRequester() }
    var inside by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().onFocusChanged { inside = it.hasFocus }.focusRequester(fr).focusGroup()) { content() }
    LaunchedEffect(Unit) {
        delay(180)
        if (!inside) try { fr.requestFocus() } catch (_: Exception) {}
    }
}

/* ---------------------------------------------------------------- Početna */


/* ---------------------------------------------------------------- building blocks */

/** "Restore defaults" for one section: only its own settings go back, nothing else. */
@Composable
fun ResetSection(name: String, keys: List<String>, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var ask by remember { mutableStateOf(false) }
    SetRow("Vrati zadano", trf("samo postavke sekcije %s", tr(name)), "↺") { ask = true }
    if (ask) Popup(trf("Vratiti zadano za %s?", tr(name)), { ask = false; SetFocus.tick++ }) {
        OptionRow("Da, vrati zadano", R.drawable.lc_rotate_ccw, color = C.Amber) {
            Prefs.remove(*keys.toTypedArray()); ask = false
            android.widget.Toast.makeText(ctx, tr("Vraćeno na zadano"), android.widget.Toast.LENGTH_SHORT).show(); onDone()
        }
        OptionRow("Ne", R.drawable.lc_x) { ask = false; SetFocus.tick++ }
    }
}


/** owner 29.12.: NEW DAWN EPG sources like the approved picture — icon, name, a short state on the right; OK = menu */
@Composable
private fun NdEpgRows(pl: Playlist?, pls: List<Playlist>, list: List<EpgSources.Src>, updating: Boolean, setUpdating: (Boolean) -> Unit,
                      onAdd: () -> Unit, onMenu: (EpgSources.Src) -> Unit) {
    val scope = rememberCoroutineScope()
    SetSection("Izvori programa")
    (if (pl != null) listOf(pl) else pls).filter { it.type == SourceType.XTREAM }.forEach { p ->
        SetSwitch(trf("%s · od providera", p.name), "ugrađeni program providera", EpgSources.providerOn(p.id)) {
            EpgSources.setProvider(p.id, it); Repo.clear() }
    }
    list.forEach { s ->
        val status = when {
            s.error != null -> trf("Greška: %s", s.error)
            s.channels >= 0 -> trf("%s kanala · osvježeno %s", s.channels, java.text.SimpleDateFormat("d. M. HH:mm", java.util.Locale.getDefault()).format(java.util.Date(s.at)))
            else -> tr("Još nije provjeren")
        }
        SetRow(s.name, status, tr(if (s.error != null) "Greška" else if (s.on) "Uključen" else "Isključen"), "›",
            valueColor = if (s.error != null) C.Danger else null,
            onLong = { EpgSources.update(s.copy(on = !s.on)); Repo.clear() }) { onMenu(s) }
    }
    SetSection("Dodavanje i osvježavanje")
    SetRow("Dodaj EPG", "XMLTV link (.xml ili .xml.gz) ili fajl. Redoslijed: zadani EPG, pa ostali uključeni, pa providerov.", "", "›") { onAdd() }
    if (list.isNotEmpty()) SetRow("Osvježi sve EPG-ove", null, if (updating) tr("Osvježavam…") else "", "↺") {
        if (!updating) { setUpdating(true); scope.launch { list.forEach { try { EpgSources.refresh(it) } catch (_: Exception) {} }; Repo.clear(); setUpdating(false) } }
    }
}
