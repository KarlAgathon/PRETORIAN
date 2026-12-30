package com.pretorian.tv

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * NEW DAWN Settings › Izgled i jezik (approved set_lang / set_look): JEZIK · IZGLED · BRZINA. The language changes at
 * once; the design choice keeps NAVY SKY selectable (it is never removed); Lite only saves the box and hides nothing.
 */

@Composable
fun NdLookPreview() {
    NdCardRow {
        NdCard(tr("Jezik"), Modifier.weight(1f)) {
            NdBig(Langs.of(Look.code)?.native ?: "—", size = 22)
            T(tr("Opisi filmova i serija") + " · " + (if (Prefs.metaLang == "auto") tr("Kao aplikacija") else Langs.of(Prefs.metaLang)?.native ?: "—"), 13.sp, Nd.Dim)
        }
        NdCard(tr("Dizajn"), Modifier.weight(1f)) {
            NdBig(if (Nd.on) "NEW DAWN" else "NAVY SKY", size = 22)  // i18n-ignore
            T(trf("Veličina teksta %s %%", Tune.textSize), 13.sp, Nd.Dim)
        }
        NdCard(tr("Brzina"), Modifier.weight(1f)) {
            NdBig(Perf.score.toString() + " / 100", if (Perf.score >= 70) Nd.Green else Nd.Yellow, size = 22)
            T(trf("Sada radi: %s", if (Perf.lite) "Lite" else "Full"), 13.sp, Nd.Dim)  // i18n-ignore
        }
    }
}

@Composable
fun NdLookTab(tab: Int, ctl: NdSetCtl) {
    var rev by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_VARIABLE") val lr = LookOpts.rev
    when (tab) {
        0 -> NdLangTab(rev) { rev++ }
        1 -> NdDesignTab(rev) { rev++ }
        else -> NdSpeedTab(rev) { rev++ }
    }
    @Suppress("UNUSED_VARIABLE") val c = ctl
}

@Composable
private fun NdLangTab(rev: Int, changed: () -> Unit) {
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val r0 = rev
    var pick by remember { mutableStateOf<String?>(null) }
    val metaOpts = listOf("auto") + Langs.MEDIA.map { it.code }
    val metaNames = listOf(tr("Kao aplikacija")) + Langs.MEDIA.map { it.native }
    NdCardRow {
        NdCard(tr("Jezik aplikacije · mijenja se odmah"), Modifier.weight(1f), pad = 10.dp) {
            Langs.APP.forEach { l ->
                val on = l.code == Look.code
                NdRow(l.native, height = 42.dp, value = tr(l.name), valueColor = Nd.Dim,
                    lead = { Image(painterResource(l.flag), null, Modifier.size(30.dp, 20.dp).clip(Rnd(3.dp)), contentScale = ContentScale.Crop) },
                    trailing = { if (on) NdIcon(R.drawable.lc_circle_check, 20.dp, Nd.Green) }) { setAppLang(ctx, l.code); changed() }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            NdCard(tr("Opisi filmova i serija"), pad = 10.dp) {
                NdPick(tr("Jezik opisa"), metaNames[metaOpts.indexOf(Prefs.metaLang).coerceAtLeast(0)]) { pick = "meta" }
                NdSwitch(tr("Automatski prevedi opise"), AutoTranslate.on, tr("Opisi kojih nema na tvom jeziku prevode se automatski.")) { Prefs.put("auto_translate", it); changed() }
            }
            NdCard(tr("Format"), pad = 10.dp) {
                NdSwitch(tr("Sat"), LookOpts.clockOn) { LookOpts.set("clock_on", it) }
                NdPick(tr("Format sata"), listOf(tr("Automatski"), "24 h", "12 h")[LookOpts.clockFmt.coerceIn(0, 2)]) { pick = "clock" }  // i18n-ignore
                NdSwitch(tr("Datum"), LookOpts.dateOn) { LookOpts.set("date_on", it) }
            }
        }
    }
    when (pick) {
        "meta" -> NdChoice(tr("Jezik opisa"), metaNames, metaOpts.indexOf(Prefs.metaLang).coerceAtLeast(0), { pick = null }) { Prefs.metaLang = metaOpts[it]; pick = null; changed() }
        "clock" -> NdChoice(tr("Format sata"), listOf("Automatski", "24 h", "12 h"), LookOpts.clockFmt, { pick = null }) { LookOpts.set("clock_fmt", it); pick = null }  // i18n-ignore
    }
}

/** one design card: a soft colour sample, the name, a line */
@Composable
private fun NdDesignCard(name: String, line: String, colors: List<Color>, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Focusable(onClick = onClick, shape = Rnd(14.dp), zoom = 1f, normal = Color(0x14FFFFFF), focused = Color(0x33FFFFFF), focusBorderColor = Color.White,
        borderColor = if (on) Color.White.copy(alpha = .7f) else Color.White.copy(alpha = .15f), modifier = modifier) { _ ->
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().height(86.dp).clip(Rnd(10.dp)).background(Brush.linearGradient(colors)))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                T(name, 16.sp, Nd.Text, FontWeight.Bold)
                if (on) NdIcon(R.drawable.lc_check, 16.dp, Nd.Text)
            }
            T(line, 12.sp, Nd.Dim, maxLines = 2)
        }
    }
}

@Composable
private fun NdDesignTab(rev: Int, changed: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val r0 = rev
    var pick by remember { mutableStateOf<String?>(null) }
    var resetAsk by remember { mutableStateOf(false) }
    NdCardRow {
        NdCard(tr("Dizajn"), Modifier.weight(1.1f), pad = 12.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NdDesignCard("NEW DAWN", tr("fotografije, staklo, liste lijevo"), listOf(Color(0xFF2A3140), Color(0xFF6B4E33)), Nd.on, Modifier.weight(1f)) { if (!Nd.on) Nd.set("nd") }  // i18n-ignore
                NdDesignCard("NAVY SKY", tr("rotor, tamnoplava"), listOf(Color(0xFF14306E), Color(0xFF2B5BC0)), !Nd.on, Modifier.weight(1f)) { if (Nd.on) Nd.set("navy") }  // i18n-ignore
            }
            T(tr("Veličina teksta · pregled").uppercase(), 12.sp, Nd.Dim, FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                (90..120 step 5).forEach { v ->
                    val on = Tune.textSize == v
                    Focusable(onClick = { Tune.textSize = v; Tune.save(); changed() }, shape = Rnd(10.dp), zoom = 1f, normal = Color(0x14FFFFFF), focused = Color(0x33FFFFFF),
                        focusBorderColor = Color.White, borderColor = if (on) Color.White.copy(alpha = .7f) else Color.White.copy(alpha = .15f), modifier = Modifier.height(44.dp)) { _ ->
                        // the label itself is drawn in that size (Tune applies on top of it, so the sample is honest)
                        androidx.compose.material3.Text("$v %", fontSize = (14f * v / 100f).sp, color = Nd.Text, fontFamily = Inter,
                            modifier = Modifier.align(Alignment.Center).padding(horizontal = 12.dp))
                    }
                }
            }
        }
        NdCard(tr("Prikaz"), Modifier.weight(1f), pad = 10.dp) {
            NdPick(tr("Pozadina"), tr(if (LookOpts.darker) "Tamnija" else "Standardna")) { LookOpts.set("bg_dark", !LookOpts.darker) }
            NdPick(tr("Kontrast teksta"), tr(if (LookOpts.highContrast) "Visok" else "Standardni")) { LookOpts.set("text_contrast", !LookOpts.highContrast) }
            NdPick(tr("Animacije"), tr(if (Prefs.bool("motion_on", true)) "Suptilno" else "Isključeno")) { LookOpts.set("motion_on", !Prefs.bool("motion_on", true)) }
            if (!LookOpts.sysMotion) T(tr("Isključene i u postavkama Androida"), 12.sp, Nd.Dim, modifier = Modifier.padding(start = 14.dp))
        }
    }
    NdCard(tr("Vrati"), pad = 12.dp) {
        T(tr("Izgled na početno — playliste i lozinke ostaju."), 13.sp, Nd.Soft)
        NdBtn(tr("Početni izgled"), R.drawable.lc_rotate_ccw) { resetAsk = true }
    }
    if (resetAsk) NdActionMenu(tr("Početni izgled"), listOf(
        NdAction(R.drawable.lc_x, tr("Odustani")) { resetAsk = false },
        NdAction(R.drawable.lc_rotate_ccw, tr("Vrati zadano")) {
            Tune.reset(); Prefs.remove("bg_dark", "text_contrast", "motion_on", "clock_on", "clock_fmt", "date_on"); LookOpts.rev++; resetAsk = false; changed(); Nd.say(tr("Vraćeno na zadano")) },
    ), focus = 0) { resetAsk = false }
    @Suppress("UNUSED_VARIABLE") val p = pick
}

@Composable
private fun NdSpeedTab(rev: Int, changed: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val r0 = rev
    var pick by remember { mutableStateOf(false) }
    val ramStr = String.format(java.util.Locale.US, "%.1f GB RAM", Perf.ramGb)  // i18n-ignore
    NdCardRow {
        NdCard(tr("Brzina · slabiji box"), Modifier.weight(1f), pad = 10.dp) {
            NdPick(tr("Način rada"), tr(Perf.MODES[Perf.mode.coerceIn(0, Perf.MODES.lastIndex)])) { pick = true }
            T(tr("Lite štedi memoriju i procesor na slabijim uređajima. Izgled i funkcije ostaju isti."), 13.sp, Nd.Soft, maxLines = 3, modifier = Modifier.padding(start = 14.dp))
            T(trf("Sada radi: %s", if (Perf.lite) "Lite" else "Full") + " · " + ramStr, 13.sp, Nd.Dim, modifier = Modifier.padding(start = 14.dp))  // i18n-ignore
        }
        NdCard(tr("Ocjena uređaja"), Modifier.weight(1f), focusable = true) {
            NdBig(Perf.score.toString() + " / 100", if (Perf.score >= 70) Nd.Green else Nd.Yellow, size = 34)
            Perf.parts.take(6).forEach { (k, v) ->
                val (a, b) = v.split('/').let { (it.getOrNull(0)?.toFloatOrNull() ?: 0f) to (it.getOrNull(1)?.toFloatOrNull() ?: 1f) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    T(k, 14.sp, Nd.Text, maxLines = 1, modifier = Modifier.width(140.dp))
                    NdBar(a / b, if (a / b < .6f) Nd.Yellow else Nd.Green, Modifier.weight(1f))
                    T(v, 13.sp, Nd.Soft)
                }
            }
        }
    }
    if (pick) NdChoice(tr("Način rada"), Perf.MODES, Perf.mode, { pick = false }) { Perf.set(it); pick = false; changed() }
}
