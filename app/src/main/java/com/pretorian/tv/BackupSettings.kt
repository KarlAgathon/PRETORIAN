package com.pretorian.tv

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.background

internal val BACKUP_PARTS = listOf("Playliste i lozinke", "EPG izvori", "Grupe i kanali (redoslijed, sakriveno, imena)", "Profili i PIN-ovi", "Favoriti",
    "Odgledano i „Nastavi gledanje”", "Podsjetnici", "Izgled (tema, boja, veličina)", "Jezik, titlovi i zvuk", "Sport (sportovi, takmičenja)", "AI ključevi")

@Composable
internal fun BackupSettings() {
    val ctx = LocalContext.current
    var step by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf<String?>(null) }
    var rev by remember { mutableIntStateOf(0) }
    var reset by remember { mutableStateOf(false) }
    val parts = csv("backup_parts", (0 until 10).joinToString(",")).mapNotNull { it.toIntOrNull() }.toSet()
    fun restoreNow(pass: String?) {
        try { Backup.restore(ctx, text ?: return, pass); Toast.makeText(ctx, tr("Sve je vraćeno. Aplikacija se ponovo pokreće."), Toast.LENGTH_LONG).show()
            (ctx as? android.app.Activity)?.recreate()
        } catch (e: Exception) { Toast.makeText(ctx, e.message ?: tr("Vraćanje nije uspjelo"), Toast.LENGTH_LONG).show() }
        step = null
    }
    val found = remember(rev) { try { Backup.found(ctx) } catch (_: Exception) { emptyList() } }
    var done by remember { mutableStateOf<String?>(null) }
    var adv by remember { mutableStateOf(false) }
    var copy by remember { mutableStateOf<Backup.Found?>(null) }
    var delAsk by remember { mutableStateOf<Backup.Found?>(null) }
    var freezeAsk by remember { mutableStateOf(false) }
    val df = java.text.SimpleDateFormat("EEE, dd.MM.yy · HH:mm", appLocale())  // i18n-ignore
    fun dateStr(t: Long) = if (t <= 0) tr("Datum nepoznat") else df.format(java.util.Date(t))
    key(rev) {
        // owner 30.11.: only names on the arc; the selected copy's date, kind and place stand on the right; OK opens Vrati / Obriši
        SetPage("Backup i vraćanje") {
            val usbIn = Backup.usbDirs().isNotEmpty()
            val usb = Prefs.str("backup_where", "0") == "2" && usbIn
            var passDlg by remember { mutableStateOf(false) }
            SetRow("Sačuvaj sve sada", done ?: tr("Jedan klik: kopija svih postavki i lista se sprema na box."), arrow = "") {
                done = try { trf("✓ Spremljeno u %s", Backup.saveNow(ctx, usb, parts)) } catch (e: Exception) { e.message ?: tr("Nije uspjelo") }
                rev++
            }
            SetRow("Zamrzni ovu kopiju", tr("Ručna kopija kad je sve podešeno kako treba. Automatske kopije je nikad ne brišu; mijenja je samo novo zamrzavanje."),
                found.firstOrNull { it.frozen }?.let { dateStr(it.at) } ?: tr("Nema"), arrow = "") { freezeAsk = true }
            found.take(8).forEach { f ->
                val kind = when { f.frozen -> tr("Zamrznuta kopija"); f.auto -> tr("Automatska kopija"); else -> tr("Ručna kopija") }
                val kb = String.format("%.0f KB", f.size / 1024.0)  // i18n-ignore
                SetRow(dateStr(f.at), kind + " · " + tr(if (f.frozen || f.auto) "na boxu" else f.where) + " · " + kb, kind, arrow = "") { copy = f }
            }
            SetDrop("Automatska kopija", tr("Pravi se sama; čuvaju se zadnje 3 (najstarija se briše). Zamrznuta kopija ostaje."),
                listOf("Isključeno", "Dnevno", "Svakih 7 dana"),
                if (!Prefs.bool("backup_auto", true)) 0 else if (Prefs.bool("backup_daily")) 1 else 2) {
                Prefs.put("backup_auto", it != 0); Prefs.put("backup_daily", it == 1); rev++
            }
            SetRow("Napredno", tr("Lozinka, gdje se sprema, šta uključiti, drugi fajl, reset"), arrow = "") { adv = !adv }
            if (adv) {
                SetRow("Lozinka za kopije", if (Backup.pass.isBlank()) tr("nema: lozinke playlista su u fajlu čitljive") else tr("kopije u Download i na USB-u su zaključane"),
                    tr(if (Backup.pass.isBlank()) "Nema" else "Postavljena")) { passDlg = true }
                SetDrop("Gdje", if (usbIn) null else "USB se pojavi kad ga priključiš", if (usbIn) listOf("Download/MediaCenter", "USB") else listOf("Download/MediaCenter"),
                    if (usb) 1 else 0) { Prefs.put("backup_where", if (it == 1) "2" else "0"); rev++ }
                if (usb && !FileAccess.hasAll(ctx)) SetRow("Dozvoli pristup fajlovima", tr("Za USB aplikacija treba dozvolu za fajlove."), arrow = "") {
                    FileAccess.allFilesIntent(ctx)?.let { i -> try { ctx.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {} } }
                SetMulti("Šta uključiti", tr("AI ključevi su po defaultu isključeni, zbog sigurnosti"), BACKUP_PARTS, parts,
                    note = tr("AI ključevi su po defaultu isključeni, zbog sigurnosti")) { s -> Prefs.put("backup_parts", s.sorted().joinToString(",")); rev++ }
                SetRow("Vrati iz drugog fajla…", ".json s USB-a ili diska", arrow = "") { step = "pick" }
                SetRow("Vrati s telefona (QR)", tr("Telefon: Izaberi fajl (radi i Google Drive) › Pošalji na TV"), arrow = "") { step = "phone" }
                SetRow("Vrati aplikaciju na početak", "briše sve: playliste, profile, postavke", arrow = "") { reset = true }
            }
            if (passDlg) TextDialog("Lozinka za kopije", "Lozinka (prazno = bez lozinke)", onDismiss = { passDlg = false }) { v -> Prefs.put("backup_pass", v.trim()); passDlg = false; rev++ }
        }
    }
    copy?.let { f ->
        Popup(dateStr(f.at), { copy = null; SetFocus.tick++ }) {
            OptionRow("Vrati", R.drawable.lc_rotate_ccw) {
                copy = null
                text = try { f.read() } catch (_: Exception) { null }
                if (text == null || Backup.summary(text!!) == null) Toast.makeText(ctx, tr("Fajl nije backup ove aplikacije"), Toast.LENGTH_LONG).show() else step = "preview"
            }
            if (f.delete != null) OptionRow("Obriši", R.drawable.lc_trash_2, color = C.Danger) { copy = null; delAsk = f }
            OptionRow("Odustani", R.drawable.lc_x) { copy = null; SetFocus.tick++ }
        }
    }
    delAsk?.let { f ->
        SetConfirm(tr("Obrisati ovu kopiju?"), dateStr(f.at) + if (f.frozen) " · " + tr("Zamrznuta kopija") else "", tr("Obriši"), danger = true,
            onCancel = { delAsk = null; SetFocus.tick++ }) {
            val ok = try { f.delete?.invoke() == true } catch (_: Exception) { false }
            if (f.frozen && ok) Prefs.put("backup_frozen_at", 0L)
            Toast.makeText(ctx, tr(if (ok) "Obrisano" else "Nije uspjelo"), Toast.LENGTH_SHORT).show()
            delAsk = null; rev++
        }
    }
    if (freezeAsk) SetConfirm(tr("Zamrznuti trenutne postavke?"),
        if (found.any { it.frozen }) tr("Prethodna zamrznuta kopija se zamjenjuje ovom.") else tr("Ova kopija se nikad ne briše automatski."),
        tr("Zamrzni"), onCancel = { freezeAsk = false; SetFocus.tick++ }) {
        val ok = try { Backup.freeze(ctx, parts); true } catch (_: Exception) { false }
        Toast.makeText(ctx, tr(if (ok) "Zamrznuta kopija je spremljena" else "Nije uspjelo"), Toast.LENGTH_SHORT).show()
        freezeAsk = false; rev++
    }
    when (step) {
        "phone" -> PhoneRestore(onDismiss = { step = null }) { t ->
            if (Backup.summary(t) == null) { Toast.makeText(ctx, tr("Fajl nije backup ove aplikacije"), Toast.LENGTH_LONG).show(); step = null } else { text = t; step = "preview" }
        }
        "pick" -> FilePicker("Izaberi backup", setOf("json"), onDismiss = { step = null }) { bytes, _ ->
            val t = String(bytes)
            if (Backup.summary(t) == null) { Toast.makeText(ctx, tr("Fajl nije backup ove aplikacije"), Toast.LENGTH_LONG).show(); step = null } else { text = t; step = "preview" }
        }
        "preview" -> {
            val sm = text?.let { Backup.summary(it) }
            if (sm == null) step = null
            else Popup("Vratiti sve iz backupa?", onDismiss = { step = null }) {
                T(trf("Datum: %s · playlista: %s · lista favorita: %s", sm.date, sm.playlists, sm.favLists), 14.sp, C.Soft, maxLines = 2)
                T("Trenutne postavke će biti zamijenjene.", 13.sp, C.Amber)
                OptionRow("Vrati sve", R.drawable.lc_rotate_ccw, color = C.Danger) { if (sm.encrypted) step = "rpass" else restoreNow(null) }
                OptionRow("Odustani", R.drawable.lc_x) { step = null }
            }
        }
        "rpass" -> TextDialog("Lozinka backupa", "Lozinka", onDismiss = { step = null }) { v -> restoreNow(v) }
        else -> {}
    }
    if (reset) Popup("Vratiti aplikaciju na početak?", { reset = false }) {
        T("Briše sve: playliste, profile, favorite, gledano i postavke. Ne može se poništiti.", 14.sp, C.Amber, maxLines = 3)
        OptionRow("Da, obriši sve", R.drawable.lc_trash_2, color = C.Danger) {
            reset = false
            try { (ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).clearApplicationUserData() } catch (_: Exception) {}
        }
        OptionRow("Odustani", R.drawable.lc_x) { reset = false }
    }
}

/** NEW DAWN: restore from the phone — a QR code on the TV, the phone sends one backup file over the home network */
@Composable
internal fun PhoneRestore(onDismiss: () -> Unit, onFile: (String) -> Unit) {
    var url by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        url = PhoneLink.startUpload { onFile(it) }
        onDispose { PhoneLink.stop() }
    }
    val qr = remember(url) { url?.let { PhoneLink.qr(it) }?.asImageBitmap() }
    Popup("Vrati s telefona", onDismiss = onDismiss) {
        if (qr == null) T("Box nije na kućnoj mreži (Wi-Fi ili kabl). Spoji ga pa pokušaj ponovo.", 15.sp, C.Soft, maxLines = 3)
        else {
            androidx.compose.foundation.Image(qr, null, Modifier.size(220.dp).background(androidx.compose.ui.graphics.Color.White).padding(6.dp))
            T("1. Skeniraj QR kod telefonom  2. Izaberi fajl  3. Pošalji na TV", 15.sp, C.Soft, maxLines = 3)
            T("Telefon i box moraju biti na istoj mreži. Podaci ne izlaze iz kuće.", 13.sp, C.Muted, maxLines = 2)
        }
        OptionRow("Zatvori", R.drawable.lc_x) { onDismiss() }
    }
}
