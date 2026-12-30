package com.pretorian.tv

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * NEW DAWN Settings › Traži postavku (approved set_search): results while you type, each with its coloured icon, the
 * path and the value it has now. The focused result is shown on the right and a simple one (on / off, a short choice)
 * can be changed right there; OK goes to its page. Below: the last searched settings (only their ids are kept — never
 * what was typed, never a PIN) and three common questions. Pages that have no single setting come from the old index.
 */

/** one setting that search knows: where it lives, its current value, and how it can be changed on the right */
private class NdSetting(
    val id: String, val title: String, val icon: Int, val cat: String, val tab: Int, val words: String,
    val value: () -> String? = { null },
    val toggle: (() -> Boolean)? = null, val setToggle: ((Boolean) -> Unit)? = null,
    val options: List<String>? = null, val selected: (() -> Int)? = null, val choose: ((Int) -> Unit)? = null,
)

private fun ndSettings(): List<NdSetting> = listOf(
    NdSetting("subsize", "Veličina titla", R.drawable.lc_type, "playback", 1, "titl subtitle size velicina untertitel",  // i18n-ignore
        value = { tr(SubStyle.SIZES[SubStyle.size()]) }, options = SubStyle.SIZES, selected = { SubStyle.size() },
        choose = { Prefs.put("sub_size", it.toString()); SubStyle.rev++ }),
    NdSetting("sublangs", "Jezici titla", R.drawable.lc_languages, "playback", 1, "titl subtitle language jezik",  // i18n-ignore
        value = { langList(Prefs.subLangs) }),
    NdSetting("subauto", "Titl se uključuje sam", R.drawable.lc_type, "playback", 1, "titl subtitle auto automatski",  // i18n-ignore
        value = { tr(listOf("Uvijek", "Samo strani jezik", "Isključeno")[PlayOpts.subBehaviour]) }, options = listOf("Uvijek", "Samo strani jezik", "Isključeno"),
        selected = { PlayOpts.subBehaviour }, choose = { PlayOpts.setSubBehaviour(it) }),
    NdSetting("substyle", "Izgled titla", R.drawable.lc_type, "playback", 1, "titl subtitle style sjena okvir pozadina",  // i18n-ignore
        value = { tr(listOf("Sjena", "Okvir", "Tamna pozadina")[Prefs.str("sub_style", "0").toIntOrNull()?.coerceIn(0, 2) ?: 0]) },
        options = listOf("Sjena", "Okvir", "Tamna pozadina"), selected = { Prefs.str("sub_style", "0").toIntOrNull() ?: 0 }, choose = { Prefs.put("sub_style", it.toString()); SubStyle.rev++ }),
    NdSetting("subshift", "Pomak titla", R.drawable.lc_clock, "playback", 1, "titl subtitle delay offset pomak kasni"),  // i18n-ignore
    NdSetting("audiolang", "Jezik zvuka", R.drawable.lc_languages, "playback", 2, "zvuk audio sound language jezik",  // i18n-ignore
        value = { Prefs.audioLangs.split(',').firstOrNull { it.isNotBlank() }?.let { Langs.label(it) } }),
    NdSetting("dolby", "Dolby / DTS direktno na TV", R.drawable.lc_play, "playback", 2, "zvuk audio dolby dts passthrough nema zvuka",  // i18n-ignore
        value = { tr(if (Prefs.bool("audio_passthrough", false)) "uključeno" else "isključeno") }, toggle = { Prefs.bool("audio_passthrough", false) }, setToggle = { Prefs.put("audio_passthrough", it) }),
    NdSetting("ffmpeg", "FFmpeg zvuk kad box nema dekoder", R.drawable.lc_play, "playback", 2, "zvuk audio ffmpeg dekoder ac3 nema zvuka",  // i18n-ignore
        value = { tr(if (Tech.ffmpeg) "uključeno" else "isključeno") }, toggle = { Tech.ffmpeg }, setToggle = { Prefs.put("tech_ffmpeg", it) }),
    NdSetting("recover", "Zaštita od zamrzavanja", R.drawable.lc_shield_check, "playback", 3, "zamrzavanje freeze koci stane oporavak buffer",  // i18n-ignore
        value = { tr(if (Recover.on) "uključeno" else "isključeno") }, toggle = { Recover.on }, setToggle = { Prefs.put("recover_on", it) }),
    NdSetting("buffer", "Bafer (video unaprijed)", R.drawable.lc_gauge2, "playback", 3, "bafer buffer koci zastoj",  // i18n-ignore
        value = { tr(Buffer.OPTIONS[Buffer.choice]) }, options = Buffer.OPTIONS, selected = { Buffer.choice }, choose = { Prefs.put("buffer_mb", it.toLong()) }),
    NdSetting("nextep", "Sljedeća epizoda sama", R.drawable.lc_layers, "playback", 0, "epizoda serija next episode",  // i18n-ignore
        value = { tr(if (Prefs.bool("next_ep", true)) "uključeno" else "isključeno") }, toggle = { Prefs.bool("next_ep", true) }, setToggle = { Prefs.put("next_ep", it) }),
    NdSetting("resume", "Nastavi gdje si stao", R.drawable.lc_play, "playback", 0, "nastavi resume film",  // i18n-ignore
        value = { tr(listOf("Pitaj", "Uvijek nastavi", "Uvijek od početka")[Prefs.str("resume_mode", "0").toIntOrNull()?.coerceIn(0, 2) ?: 0]) },
        options = listOf("Pitaj", "Uvijek nastavi", "Uvijek od početka"), selected = { Prefs.str("resume_mode", "0").toIntOrNull() ?: 0 }, choose = { Prefs.put("resume_mode", it.toString()) }),
    NdSetting("afr", "Prilagodi frekvenciju TV-a (AFR)", R.drawable.lc_monitor, "playback", 0, "afr frekvencija hz refresh slika",  // i18n-ignore
        value = { tr(if (Tech.afr) "uključeno" else "isključeno") }, toggle = { Tech.afr }, setToggle = { Prefs.put("tech_afr", it) }),
    NdSetting("applang", "Jezik aplikacije", R.drawable.lc_languages, "appearance", 0, "jezik language sprache",  // i18n-ignore
        value = { Langs.of(Look.code)?.native }),
    NdSetting("translate", "Automatski prevedi opise", R.drawable.lc_languages, "appearance", 0, "prevod translate opis",  // i18n-ignore
        value = { tr(if (AutoTranslate.on) "uključeno" else "isključeno") }, toggle = { AutoTranslate.on }, setToggle = { Prefs.put("auto_translate", it) }),
    NdSetting("design", "Dizajn", R.drawable.lc_palette, "appearance", 1, "dizajn design new dawn navy sky izgled",  // i18n-ignore
        value = { if (Nd.on) "NEW DAWN" else "NAVY SKY" }),  // i18n-ignore
    NdSetting("textsize", "Veličina teksta", R.drawable.lc_type, "appearance", 1, "tekst velicina text size", value = { "${Tune.textSize} %" }),  // i18n-ignore
    NdSetting("perf", "Način rada", R.drawable.lc_gauge2, "appearance", 2, "lite full brzina performanse",  // i18n-ignore
        value = { tr(Perf.MODES[Perf.mode.coerceIn(0, Perf.MODES.lastIndex)]) }, options = Perf.MODES, selected = { Perf.mode }, choose = { Perf.set(it) }),
    NdSetting("playlists", "Playliste", R.drawable.lc_list, "sources", 0, "playlista xtream m3u stalker provajder server"),  // i18n-ignore
    NdSetting("autorefresh", "Automatsko osvježavanje", R.drawable.lc_refresh_cw, "sources", 0, "osvjezi refresh automatski",  // i18n-ignore
        value = { tr(AutoRefresh.OPTIONS[AutoRefresh.mode]) }, options = AutoRefresh.OPTIONS, selected = { AutoRefresh.mode }, choose = { Prefs.put("auto_refresh", it.toLong()) }),
    NdSetting("epgshift", "Pomak vremena", R.drawable.lc_clock, "sources", 1, "epg pomak vrijeme shift vodic"),  // i18n-ignore
    NdSetting("epgmissing", "Kanali bez programa", R.drawable.lc_calendar, "sources", 1, "epg program vodic nema programa"),  // i18n-ignore
    NdSetting("groups", "Grupe i kanali", R.drawable.lc_layers, "sources", 2, "grupe kanali sakrij redoslijed"),  // i18n-ignore
    NdSetting("pin", "PIN", R.drawable.lc_key_round, "privacy", 3, "pin sifra lozinka zakljucaj"),  // i18n-ignore
    NdSetting("parental", "Roditeljska kontrola", R.drawable.lc_shield_check, "privacy", 0, "djeca odrasli xxx sakrij roditeljska"),  // i18n-ignore
    NdSetting("boot", "Pokreni s boxom", R.drawable.lc_house, "home", 0, "start pokretanje box boot",  // i18n-ignore
        value = { tr(if (General.boot) "uključeno" else "isključeno") }, toggle = { General.boot }, setToggle = { Prefs.put("gen_boot", it) }),
    NdSetting("network", "Mreža sada", R.drawable.lc_wifi, "home", 1, "mreza vpn internet brzina ip network"),  // i18n-ignore
    NdSetting("reminders", "Podsjetnici", R.drawable.lc_clock, "notify", 0, "podsjetnik reminder"),  // i18n-ignore
    NdSetting("notes", "Obavještenja", R.drawable.lc_bell, "notify", 1, "obavjestenja zvono notifications",  // i18n-ignore
        value = { tr(if (Notes.master) "uključeno" else "isključeno") }, toggle = { Notes.master }, setToggle = { Prefs.put("notes_master", it) }),
    NdSetting("update", "Ažuriranje", R.drawable.lc_download, "system", 1, "azuriranje update verzija"),  // i18n-ignore
    NdSetting("autoupdate", "Automatsko ažuriranje", R.drawable.lc_download, "system", 1, "azuriranje update automatski",  // i18n-ignore
        value = { tr(if (Prefs.str("upd_inst", "0") == "1") "uključeno" else "isključeno") }, toggle = { Prefs.str("upd_inst", "0") == "1" }, setToggle = { Prefs.put("upd_inst", if (it) "1" else "0") }),
    NdSetting("stats", "Statistika", R.drawable.lc_bar_chart, "system", 2, "statistika gledanje promet"),  // i18n-ignore
    NdSetting("diag", "Dijagnostika", R.drawable.lc_gauge2, "system", 3, "dijagnostika izvjestaj zastoji rusenje"),  // i18n-ignore
    NdSetting("backup", "Backup", R.drawable.lc_archive, "system", 4, "backup vrati kopija"),  // i18n-ignore
)

private val CAT_TITLES = mapOf("sources" to "Playliste i EPG", "playback" to "Reprodukcija", "appearance" to "Izgled i jezik", "home" to "Početna i mreža",
    "privacy" to "Roditeljska kontrola", "notify" to "Obavještenja", "system" to "Sistem i održavanje")

private fun ndPath(s: NdSetting): String = tr(CAT_TITLES[s.cat] ?: "") + " › " + tr(NdSet.TABBED[s.cat]?.getOrNull(s.tab) ?: "")

private fun normQ(t: String) = Sports.norm(SearchFold.latin(t))

/** recently opened results: only setting ids (nothing typed is kept) */
private object NdSearchRecent {
    fun list(): List<String> = Prefs.str("set_recent").split(',').filter { it.isNotBlank() }
    fun add(id: String) = Prefs.put("set_recent", (listOf(id) + list().filter { it != id }).take(5).joinToString(","))
}

private fun go(s: NdSetting) {
    NdSearchRecent.add(s.id)
    NdSet.cat = s.cat; NdSet.setTab(s.cat, s.tab); NdSet.inside = true; NdSet.focusTick++
}

@Composable
fun NdSearchPreview() {
    val all = remember { ndSettings() }
    NdCard(tr("Zadnje traženo")) {
        val rec = NdSearchRecent.list().mapNotNull { id -> all.firstOrNull { it.id == id } }
        if (rec.isEmpty()) NdEmpty(tr("Još ništa.")) else T(rec.joinToString(" · ") { tr(it.title) }, 14.sp, Nd.Soft, maxLines = 2)
    }
    NdCard(tr("Česta pitanja")) {
        T(tr("„Nema zvuka“ → Zvuk › Dolby · „Kanal koči“ → Zaštita od zamrzavanja · „Nema programa“ → EPG"), 14.sp, Nd.Soft, maxLines = 3)
    }
}

@Composable
fun NdSettingsSearch(ctl: NdSetCtl) {
    val all = remember { ndSettings() }
    var q by remember { mutableStateOf("") }
    var sel by remember { mutableStateOf<NdSetting?>(null) }
    var rev by remember { mutableIntStateOf(0) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { fr.tryFocus() }
    val words = normQ(q).split(' ').filter { it.isNotBlank() }
    val hits = if (words.isEmpty()) emptyList() else all.filter { s ->
        val hay = normQ(s.title + " " + tr(s.title) + " " + s.words + " " + ndPath(s))
        words.all { hay.contains(it) }
    }
    // pages without one single setting (sport, storage, about…) from the old index
    val pages = if (words.isEmpty()) emptyList() else SettingsSearchIndex.find(q).filter { h -> NdSet.route(h.id) == null }.take(4)
    NdCardRow {
        NdCard(tr("Traži postavku"), Modifier.weight(1.2f), pad = 12.dp) {
            Field("Traži postavku", q, { q = it }, Modifier.fillMaxWidth().focusRequester(fr))
            T(trf("%s pronađeno · rezultati dok pišeš · OK vodi ravno na postavku", hits.size + pages.size), 12.sp, Nd.Dim)
            hits.take(12).forEach { s ->
                @Suppress("UNUSED_VARIABLE") val r = rev
                NdRow(tr(s.title), sub = ndPath(s), value = s.value(), height = 52.dp, lead = { NdIconBadge(s.icon, 30.dp) },
                    onFocus = { sel = s }) { go(s) }
            }
            pages.forEach { h -> NdRow(h.title, sub = h.path, height = 52.dp, lead = { NdIconBadge(R.drawable.lc_settings, 30.dp) }) {
                if (!NdSet.open(ctl.ses, h.id)) ctl.ses.openPath(h.id, false) } }
            if (words.isNotEmpty() && hits.isEmpty() && pages.isEmpty()) NdEmpty(tr("Nema rezultata!"))
        }
        NdCard(sel?.let { tr(it.title) + " · " + tr("pregled") }, Modifier.weight(1f), pad = 12.dp) {
            val s = sel
            @Suppress("UNUSED_VARIABLE") val r = rev
            if (s == null) NdEmpty(tr("Pomjeri se na rezultat: ovdje ga možeš odmah promijeniti."))
            else {
                if (s.id == "subsize" || s.id == "substyle") NdSubPreview()
                if (s.toggle != null && s.setToggle != null) NdSwitch(tr(s.title), s.toggle.invoke()) { s.setToggle.invoke(it); rev++ }
                if (s.options != null && s.selected != null && s.choose != null) {
                    val cur = s.selected.invoke()
                    s.options.forEachIndexed { i, o -> NdRow(tr(o), height = 40.dp, trailing = { if (i == cur) NdTag("✓", Nd.Green) }) { s.choose.invoke(i); rev++ } }  // i18n-ignore
                }
                if (s.toggle != null || s.options != null) T(tr("Mijenjaš odmah ovdje — ne moraš ići na stranicu."), 12.sp, Nd.Dim)
                NdBtn(tr("Otvori stranicu"), R.drawable.lc_chevron_right) { go(s) }
            }
            T(tr("Zadnje traženo").uppercase(), 12.sp, Nd.Dim, FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            val rec = NdSearchRecent.list().mapNotNull { id -> all.firstOrNull { it.id == id } }
            if (rec.isEmpty()) NdEmpty(tr("Još ništa."))
            rec.forEach { x -> NdRow(tr(x.title), sub = ndPath(x), height = 46.dp) { go(x) } }
            T(tr("Česta pitanja").uppercase(), 12.sp, Nd.Dim, FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            listOf(Pair("Nema zvuka", "dolby"), Pair("Kanal koči", "recover"), Pair("Nema programa", "epgmissing")).forEach { (l, id) ->  // i18n-ignore
                val t = all.first { it.id == id }
                NdRow("„" + tr(l) + "“ → " + tr(t.title), height = 42.dp) { go(t) }  // i18n-ignore
            }
        }
    }
}
