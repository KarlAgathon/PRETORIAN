package com.pretorian.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * First-time setup: 01 language · 02 device identity (3.0.0.1) · 03 legal notice · 04 how to begin (Xtream, M3U, Stalker or Skip).
 * The step reached is saved, so an interrupted setup (app closed, box restarted) continues where it was.
 * Onboarding being finished is its own state: a user who skipped has finished it and is never sent back.
 * Adding a playlist later (Settings › Playlists) shows only step 03, never the language or the notice again.
 */
object Onboard {
    const val LEGAL_VERSION = 1
    var step by mutableIntStateOf(Prefs.long("onboard_step", 0).toInt())
    fun done(ctx: android.content.Context): Boolean = Prefs.bool("onboard_done") || Store.playlists(ctx).isNotEmpty()
    val legalOk get() = Prefs.long("legal_ack_v", 0) >= LEGAL_VERSION
    fun finish() { Prefs.put("onboard_done", true) }
    /** fr4: the first playlist is loading — the full loading page is shown instead of the small window */
    var loading by mutableStateOf(false)
}

/** Shown by Add playlist when there is no playlist yet. */
@Composable
fun OnboardingScreen(nav: Nav) {
    val ctx = LocalContext.current
    val first = remember { Onboard.done(ctx) || Onboard.legalOk }
    var step by remember { mutableIntStateOf(if (first) 3 else Onboard.step.coerceIn(0, 3)) }
    // an existing user without a playlist who already finished setup gets the name step once, nothing else
    LaunchedEffect(step) { Onboard.step = step; if (!first) Prefs.put("onboard_step", step.toLong()) }
    // NEW DAWN first run (approved): legal notice with a language row → language list → how to begin; the device name
    // is not part of the first run any more (Postavke › O aplikaciji › Uređaj)
    if (Nd.on) { NdOnboarding(nav, first || Onboard.legalOk, showSkip = !Onboard.done(ctx)); return }
    if (first && !DeviceIdentity.hasName()) { Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 900.dp).fillMaxWidth(0.78f).dawnGlass(22.dp).verticalScroll(rememberScrollState()).padding(horizontal = 36.dp, vertical = 26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) { DeviceIdentityStep { } } }; return }
    BackHandler(enabled = step > 0 && !first) { step-- }
    @Suppress("UNUSED_VARIABLE") val dRev = DeviceIdentity.rev
    // ROTARY 2027 Initial Setup: choosing the language and how to begin are rotors; the name and the notice stay text steps
    if (step == 0 && !first) { SetupLanguageRotor { step = 1 }; return }
    if (step >= 3) { SetupSourceRotor(nav, showSkip = !Onboard.done(ctx)); return }
    Box(Modifier.fillMaxSize().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        // the panel scrolls when the screen is small (phones, big text): Continue is always reachable
        Column(Modifier.widthIn(max = 900.dp).fillMaxWidth(0.78f).dawnGlass(22.dp).verticalScroll(rememberScrollState()).padding(horizontal = 36.dp, vertical = 26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (!first) Row(verticalAlignment = Alignment.CenterVertically) {
                T("PRVO POKRETANJE", 12.sp, C.Muted, FontWeight.Bold, modifier = Modifier.weight(1f))
                T("0${step + 1} / 04", 12.sp, C.Muted, FontWeight.Bold)  // i18n-ignore
            }
            when (step) {
                0 -> LanguageStep { step = 1 }
                1 -> DeviceIdentityStep { step = 2 }
                2 -> LegalStep { Prefs.put("legal_ack_v", Onboard.LEGAL_VERSION.toLong()); step = 3 }
                else -> SourceStep(nav, showSkip = !Onboard.done(ctx))
            }
        }
    }
}

@Composable
private fun LanguageStep(onNext: () -> Unit) {
    val ctx = LocalContext.current
    var rev by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf(false) }
    val cont = remember { FocusRequester() }
    val drop = remember { FocusRequester() }
    val cur = remember { FocusRequester() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // English first, then German, then the rest in the app's order; the order never follows the device language
    val langs = remember { Langs.APP.sortedBy { when (it.code) { "en" -> 0; "de" -> 1; else -> 2 } } }
    androidx.activity.compose.BackHandler(enabled = open) { open = false; scope.launch { drop.tryFocus() } }
    key(rev) {
        T("Dobrodošli u vaš media centar.", 26.sp, C.Text, FontWeight.Bold)
        T("Nova era zabave počinje ovdje.", 17.sp, C.Soft)
        T("Složeno iznutra. Jednostavno spolja.", 13.sp, C.Muted)
        Spacer(Modifier.height(4.dp))
        // one row "Language: English ▾"; OK opens the list, OK on a language applies it at once (no extra question)
        val now = langs.firstOrNull { it.code == Look.code } ?: langs.first()
        Focusable(onClick = { open = !open }, focusRequester = drop, shape = Rnd(12.dp), normal = Color(0x14FFFFFF), focused = C.Red,
            focusBorderColor = Color.Transparent, zoom = 1f, modifier = Modifier.fillMaxWidth().height(50.dp).border(1.dp, Color(0x4DFFFFFF), Rnd(12.dp))) { f ->
            Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Ico(R.drawable.lc_globe, 18.dp, if (f) C.OnRed else C.Text)
                T("Jezik", 15.sp, if (f) C.OnRed else C.Soft)
                T(now.native, 17.sp, if (f) C.OnRed else C.Text, FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Ico(R.drawable.lc_chevron_down, 18.dp, if (f) C.OnRed else C.Text)
            }
        }
        if (open) {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max = 260.dp).dawnGlass().padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(langs.size) { i ->
                    val l = langs[i]; val sel = l.code == Look.code
                    Focusable(onClick = { open = false; if (!sel) { setAppLang(ctx, l.code); rev++ } else scope.launch { cont.tryFocus() } },
                        focusRequester = if (sel) cur else null, shape = Rnd(10.dp), normal = Color.Transparent, focused = C.Red,
                        focusBorderColor = Color.Transparent, zoom = 1f, modifier = Modifier.fillMaxWidth().height(44.dp)) { f ->
                        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            T(l.native, 16.sp, if (f) C.OnRed else C.Text, if (sel) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
                            if (sel) Ico(R.drawable.lc_check, 16.dp, if (f) C.OnRed else C.Text)
                        }
                    }
                }
            }
            LaunchedEffect(Unit) { cur.tryFocus() }
        }
        Spacer(Modifier.height(4.dp))
        Button("Nastavi", R.drawable.lc_chevron_right, primary = true, focusRequester = cont) { onNext() }
    }
    // first open: on the language row; after a language was chosen: on Continue
    LaunchedEffect(rev) { if (rev == 0) drop.tryFocus() else cont.tryFocus() }
}

@Composable
private fun LegalStep(onAccept: () -> Unit) {
    val fr = remember { FocusRequester() }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Ico(R.drawable.lc_shield_check, 26.dp, C.Text)
        T("Pravna napomena", 28.sp, C.Text, FontWeight.Bold)
    }
    T("Napravljeno za zabavu. Namijenjeno zakonitoj upotrebi.", 16.sp, C.Soft)
    Column(Modifier.fillMaxWidth().height(230.dp).verticalScroll(rememberScrollState()).clip12().padding(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            "Ovaj softver je media plejer namijenjen zakonitoj upotrebi.",
            "Programer ne pruža, ne hostuje, ne prodaje, ne distribuira niti podržava neovlaštene streamove, sadržaj zaštićen autorskim pravima distribuiran bez dozvole ili nezakonite streaming usluge.",
            "Korisnici su odgovorni da sadržaj, playliste i streaming usluge kojima pristupaju budu zakonito odobreni za njihovu upotrebu.",
            "Koristite ovaj media centar samo sa sadržajem i uslugama kojima imate zakonito pravo pristupa.",
        ).forEach { T(it, 15.sp, C.Text, maxLines = 6) }
    }
    Button("Razumijem i nastavljam", R.drawable.lc_check, primary = true, focusRequester = fr) { onAccept() }
    LaunchedEffect(Unit) { fr.tryFocus() }
}

@Composable
private fun SourceStep(nav: Nav, showSkip: Boolean) {
    val first = remember { FocusRequester() }
    T("Kako želite početi?", 28.sp, C.Text, FontWeight.Bold)
    T("Dodajte svoj izvor sada ili prvo istražite aplikaciju.", 16.sp, C.Soft)
    Spacer(Modifier.height(2.dp))
    listOf(
        Triple("Xtream Codes", "Server · korisničko ime · lozinka", R.drawable.lc_server) to 0,
        Triple("M3U playlista", "Link playliste · EPG po želji", R.drawable.lc_list) to 1,
        Triple("Stalker portal", "Adresa portala · MAC adresa", R.drawable.lc_tv) to 2,
    ).forEachIndexed { i, (t, tab) ->
        Focusable(onClick = { Welcome.tab = tab }, focusRequester = if (i == 0) first else null, shape = Rnd(14.dp), normal = C.Card, focused = C.Red,
            focusBorderColor = Color.Transparent, zoom = 1f, modifier = Modifier.fillMaxWidth().height(64.dp).border(1.dp, Silver.Border, Rnd(14.dp))) { f ->
            Row(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Ico(t.third, 22.dp, if (f) C.OnRed else C.Text)
                Column(Modifier.weight(1f)) {
                    T(t.first, 17.sp, if (f) C.OnRed else C.Text, FontWeight.SemiBold)
                    T(t.second, 13.sp, if (f) C.OnRed.copy(alpha = 0.7f) else C.Muted)
                }
                T("›", 20.sp, if (f) C.OnRed else C.Muted)  // i18n-ignore
            }
        }
    }
    if (showSkip) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Silver.Border))
        Focusable(onClick = { Onboard.finish(); nav.root(Screen.Home) }, shape = Rnd(14.dp), normal = Color.Transparent, focused = C.Red,
            focusBorderColor = Color.Transparent, zoom = 1f, modifier = Modifier.fillMaxWidth().height(54.dp).border(1.dp, Silver.Border, Rnd(14.dp))) { f ->
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                T("Preskoči za sada", 16.sp, if (f) C.OnRed else C.Text, FontWeight.SemiBold)
                T("Playlistu možeš dodati kasnije u Postavke › Playliste.", 12.sp, if (f) C.OnRed.copy(alpha = 0.7f) else C.Muted)
            }
        }
    }
    LaunchedEffect(Unit) { first.tryFocus() }
}

/** Setup 01: the languages on the shared rotor; moving changes nothing, OK applies the language and continues. */
@Composable
private fun SetupLanguageRotor(onNext: () -> Unit) {
    val ctx = LocalContext.current
    val langs = remember { Langs.APP.sortedBy { when (it.code) { "en" -> 0; "de" -> 1; else -> 2 } } }
    var rev by remember { mutableIntStateOf(0) }
    key(rev) {
        Rotor(langs.map { l -> RotorItem(l.code, l.native, lead = { d -> androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(l.flag), null,
                Modifier.size(d * 1.2f, d * .8f).clip(Rnd(3.dp)), contentScale = androidx.compose.ui.layout.ContentScale.Crop) },
                check = l.code == Look.code) },
            Look.code, onSelect = {}, rowsWidth = .44f, title = SETUP_TITLE + " · 01 / 04",
            onActivate = { ri -> if (ri.id != Look.code) { setAppLang(ctx, ri.id); rev++ } else onNext() },
        ) { _ ->
            RotorInfo(null, tr("Dobrodošli u vaš media centar."), tr("Nova era zabave počinje ovdje."), tr("OK · izaberi jezik, OK još jednom · nastavi")) {
                PretorianLogo(Modifier.height(90.dp)) }
        }
    }
}

/** Setup 04: how to begin — Xtream, M3U, Stalker (and Skip on a first start) on the shared rotor. */
@Composable
private fun SetupSourceRotor(nav: Nav, showSkip: Boolean) {
    val items = listOfNotNull(
        RotorItem("0", "Xtream Codes", R.drawable.lc_server, chevron = true),
        RotorItem("1", tr("M3U playlista"), R.drawable.lc_list, chevron = true),
        RotorItem("2", "Stalker portal", R.drawable.lc_tv, chevron = true),
        if (showSkip) RotorItem("skip", tr("Preskoči za sada"), R.drawable.lc_chevron_right) else null,
    )
    val sub = mapOf("0" to tr("Server · korisničko ime · lozinka"), "1" to tr("Link playliste · EPG po želji"), "2" to tr("Adresa portala · MAC adresa"),
        "skip" to tr("Playlistu možeš dodati kasnije u Postavke › Playliste."))
    Rotor(items, "0", onSelect = {}, rowsWidth = .44f, title = SETUP_TITLE + " · 04 / 04",
        onActivate = { ri -> if (ri.id == "skip") { Onboard.finish(); nav.root(Screen.Home) } else Welcome.tab = ri.id.toInt() },
    ) { ri -> RotorInfo(ri.icon, if (ri.id == "skip") ri.label else tr("Kako želite početi?"), sub[ri.id], tr("OK · Otvori")) }
}

private const val SETUP_TITLE = "PRETORIAN"  // i18n-ignore

private fun Modifier.clip12(): Modifier = this.then(Modifier.background(Color(0x14FFFFFF), Rnd(12.dp)))

/** owner-approved first run (fr1–fr4, 30.12.2026): the shared frame — logo top left, four step dashes top right,
 *  the step on the left, a card on the right, the remote hint at the bottom. Drawn at the mockup proportions. */
@Composable
internal fun NdSetupFrame(step: Int, bg: Int, hint: String, left: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
                          right: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize()) {
        NdBackground(bg)
        NdMockScale {
            Column(Modifier.fillMaxSize().padding(start = 64.dp, top = 40.dp, end = 64.dp, bottom = 22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(SETUP_TITLE, 20.sp, Nd.Text, FontWeight.Bold, modifier = Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        repeat(4) { k -> Box(Modifier.width(30.dp).height(3.dp).clip(Rnd(2.dp)).background(if (k <= step) Color.White else Color(0x40FFFFFF))) }
                    }
                }
                Spacer(Modifier.height(56.dp))
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(80.dp)) {
                    Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp), content = left)
                    Column(Modifier.weight(1.05f), verticalArrangement = Arrangement.spacedBy(14.dp), content = right)
                }
                T(hint, 12.sp, Nd.Dim)
            }
        }
    }
}

/** a card of the right side (glass, caption in caps) */
@Composable
internal fun NdSetupCard(cap: String?, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(Rnd(14.dp)).background(Color(0x8C0E121A)).border(1.dp, Color(0x26FFFFFF), Rnd(14.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (cap != null) T(cap.uppercase(), 11.sp, Nd.Dim, FontWeight.SemiBold)
        content()
    }
}

/** a choice row of the left side: title, small line under it, an optional tag right */
@Composable
internal fun NdSetupChoice(title: String, sub: String?, tag: String? = null, lead: (@Composable () -> Unit)? = null, check: Boolean = false,
                           focusRequester: FocusRequester? = null, onFocus: (() -> Unit)? = null, onClick: () -> Unit) {
    Focusable(onClick = onClick, focusRequester = focusRequester, onFocus = onFocus, shape = Rnd(10.dp), zoom = 1f, normal = Color.Transparent,
        focused = Color(0x33FFFFFF), focusBorderColor = Color.White, modifier = Modifier.fillMaxWidth().height(if (sub != null) 62.dp else 50.dp)) { _ ->
        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            lead?.invoke()
            Column(Modifier.weight(1f)) {
                T(title, 17.sp, Nd.Text, FontWeight.SemiBold, maxLines = 1)
                if (sub != null) T(sub, 12.sp, Nd.Dim, maxLines = 1)
            }
            if (tag != null) T(tag, 12.sp, Nd.Soft)
            if (check) T("✓", 14.sp, Nd.Text)  // i18n-ignore
        }
    }
}

@Composable
internal fun NdSetupButton(text: String, focusRequester: FocusRequester? = null, primary: Boolean = true, onClick: () -> Unit) {
    Focusable(onClick = onClick, focusRequester = focusRequester, shape = Rnd(10.dp), zoom = 1f,
        normal = if (primary) Color(0xFF2FA36B) else Color(0x26FFFFFF), focused = if (primary) Color(0xFF38B97A) else Color(0x4DFFFFFF),
        focusBorderColor = Color.White, modifier = Modifier.height(48.dp)) { _ ->
        T(text, 16.sp, Nd.Text, FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center).padding(horizontal = 22.dp))
    }
}

/** what the phone sent on the "how to begin" step, so the form opens already filled */
object SetupPhone { var data: PhoneLink.Data? = null; var pickFile by mutableStateOf(false) }

@Composable
private fun NdOnboarding(nav: Nav, legalDone: Boolean, showSkip: Boolean) {
    val ctx = LocalContext.current
    var page by remember { mutableStateOf(if (legalDone) "source" else "legal") }
    var rev by remember { mutableIntStateOf(0) }
    BackHandler(enabled = page == "source" && !legalDone) { page = "legal" }
    key(rev, page) {
        when (page) {
            // fr1: the language list on the left (changes at once), the notice on the right
            "legal" -> {
                val langs = remember { Langs.APP }
                val ok = remember { FocusRequester() }
                val cur = remember { FocusRequester() }
                NdSetupFrame(0, R.drawable.nd_bg_onb_remote, tr("▲▼ jezik · ▶ napomena · OK dalje"), left = {
                    T(tr("Dobro došli"), 38.sp, Nd.Text, FontWeight.Bold)
                    T(tr("Izaberi jezik — mijenja se odmah."), 16.sp, Nd.Soft)
                    Spacer(Modifier.height(6.dp))
                    langs.forEach { l ->
                        NdSetupChoice(l.native, null, check = l.code == Look.code, focusRequester = if (l.code == Look.code) cur else null,
                            lead = { androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(l.flag), null,
                                Modifier.size(30.dp, 20.dp).clip(Rnd(3.dp)), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }) {
                            if (l.code != Look.code) { setAppLang(ctx, l.code); rev++ } else runCatching { ok.requestFocus() }
                        }
                    }
                    LaunchedEffect(Unit) { cur.tryFocus() }
                }, right = {
                    NdSetupCard(tr("Važno prije početka")) {
                        T(tr("PRETORIAN je samo plejer — ne sadrži nikakve kanale ni filmove."), 15.sp, Nd.Text, maxLines = 3)
                        T(tr("Koristi ga samo s legalnom IPTV pretplatom ili besplatnim, slobodnim kanalima. Autor ne podržava nelegalan sadržaj."), 15.sp, Nd.Text, maxLines = 4)
                        T(tr("Provjeri šta zakoni tvoje zemlje dozvoljavaju."), 15.sp, Nd.Text, maxLines = 2)
                        Spacer(Modifier.height(6.dp))
                        NdSetupButton("✓ " + tr("Razumijem, dalje"), ok) { Prefs.put("legal_ack_v", Onboard.LEGAL_VERSION.toLong()); page = "source" }
                    }
                })
            }
            // fr2: the kind of list on the left, the phone QR on the right (what the phone sends fills the form)
            else -> {
                var qrUrl by remember { mutableStateOf<String?>(null) }
                androidx.compose.runtime.DisposableEffect(Unit) {
                    qrUrl = PhoneLink.start { d -> SetupPhone.data = d; Welcome.tab = d.type }
                    onDispose { PhoneLink.stop() }
                }
                val qr = remember(qrUrl) { qrUrl?.let { PhoneLink.qr(it) }?.asImageBitmap() }
                val fr = remember { FocusRequester() }
                NdSetupFrame(1, R.drawable.nd_bg_onb_remote, tr("▲▼ izaberi · OK dalje · Nazad jezik"), left = {
                    T(tr("Dodaj svoju listu"), 38.sp, Nd.Text, FontWeight.Bold)
                    T(tr("Kako ti je provajder dao pristup?"), 16.sp, Nd.Soft)
                    Spacer(Modifier.height(6.dp))
                    NdSetupChoice("Xtream Codes", tr("server, korisničko ime i lozinka — najčešće"), tr("preporučeno"), focusRequester = fr) { Welcome.tab = 0 }
                    NdSetupChoice(tr("M3U link"), tr("jedan dugi link (http…m3u)")) { Welcome.tab = 1 }
                    NdSetupChoice(tr("M3U fajl"), tr("sa USB-a ili iz memorije boxa")) { SetupPhone.pickFile = true; Welcome.tab = 1 }
                    NdSetupChoice("Stalker portal", tr("portal adresa i MAC")) { Welcome.tab = 2 }
                    if (showSkip) NdSetupChoice(tr("Preskoči za sada"), tr("Playlistu možeš dodati kasnije u Postavke › Playliste.")) { Onboard.finish(); nav.root(Screen.Home) }
                    LaunchedEffect(Unit) { fr.tryFocus() }
                }, right = {
                    NdSetupCard(null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (qr != null) androidx.compose.foundation.Image(qr, null, Modifier.size(170.dp).clip(Rnd(10.dp)).background(Color.White).padding(6.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                T(tr("Lakše s telefona").uppercase(), 11.sp, Nd.Dim, FontWeight.SemiBold)
                                T(tr("Skeniraj kamerom telefona."), 15.sp, Nd.Text)
                                T(tr("Upiši podatke na telefonu i pritisni „Pošalji na TV“."), 15.sp, Nd.Text, maxLines = 3)
                                T(if (qr != null) tr("Telefon i TV moraju biti na istoj kućnoj mreži.") else tr("QR kod nije dostupan bez kućne mreže."), 12.sp, Nd.Dim, maxLines = 2)
                            }
                        }
                    }
                })
            }
        }
    }
}


/** owner-approved first run fr4: the playlist loads with a bar per part; TV can be watched as soon as the channels are in */
@Composable
fun NdFirstLoad() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(500); tick++ } }
    @Suppress("UNUSED_VARIABLE") val t = tick
    fun close() { Onboard.loading = false; Import.show = false }
    BackHandler { close() }
    LaunchedEffect(Import.finished, Import.parts) { if (Import.finished && Import.parts.none { it.state == 3 }) { kotlinx.coroutines.delay(1500); close() } }
    val pl = remember { Store.actives(ctx).firstOrNull() }
    val go = remember { FocusRequester() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        NdSetupFrame(3, R.drawable.nd_bg_onb_remote, tr("OK · kreni gledati"), left = {
            T(tr("Učitavam tvoju listu"), 38.sp, Nd.Text, FontWeight.Bold)
            val exp = pl?.exp?.toLongOrNull()?.takeIf { it > 0 }?.let { it * 1000 }
            T(listOfNotNull(Import.name ?: pl?.name, exp?.let {
                val d = ((it - System.currentTimeMillis()) / 86_400_000L).toInt()
                trf("ističe %s", java.text.SimpleDateFormat("dd.MM.yyyy", java.util.Locale.US).format(java.util.Date(it))) + " (" + trf("još %s dana", d) + ")"  // i18n-ignore
            }).joinToString(" · "), 16.sp, Nd.Soft)  // i18n-ignore
            Spacer(Modifier.height(8.dp))
            Import.parts.forEach { p ->
                Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Ico(p.icon, 18.dp, Nd.Text)
                        T(tr(p.label), 16.sp, Nd.Text, modifier = Modifier.weight(1f))
                        val n = "%,d".format(p.n).replace(',', ' ')  // i18n-ignore
                        T(when (p.state) { 0 -> tr("čeka…"); 2 -> n + " · " + tr("gotovo") + " ✓"; 3 -> tr("Nije dostupno")
                            else -> n + (if (p.pct >= 0) " · ${(p.pct * 100).toInt()} %" else "") }, 15.sp,  // i18n-ignore
                            if (p.state == 3) Nd.RedSoft else Nd.Text)
                    }
                    val f = when (p.state) { 2 -> 1f; 1 -> p.pct.coerceIn(0f, 1f); else -> 0f }
                    Box(Modifier.fillMaxWidth().height(8.dp).clip(Rnd(4.dp)).background(Color(0x26FFFFFF))) {
                        Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(Rnd(4.dp)).background(if (p.state == 2) Color(0xFF2FA36B) else Color(0xFF4F8EF7)))
                    }
                }
            }
            val tvReady = Import.parts.firstOrNull()?.state == 2
            T(if (tvReady) tr("Možeš već gledati TV — filmovi, serije i program se dovršavaju u pozadini.") else tr("Prvo se učitavaju TV kanali, to traje kratko."), 13.sp, Nd.Dim, maxLines = 2)
            Spacer(Modifier.height(6.dp))
            NdSetupButton("▶ " + tr("Kreni gledati TV"), go) { close() }
            LaunchedEffect(Unit) { go.tryFocus() }
        }, right = {
            NdSetupCard(tr("Dok čekaš")) {
                listOf(tr("Dugi OK na grupi ili kanalu: pomjeri, sakrij, zaključaj."), tr("Strelica dole u gledanju: isti kanal iz drugih izvora."),
                    tr("Dugi OK na posteru: Moja lista."), tr("Zvono gore desno: novi filmovi i epizode.")).forEach { T("• $it", 15.sp, Nd.Text, maxLines = 2) }  // i18n-ignore
            }
        })
    }
}
