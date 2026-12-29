package com.pretorian.tv

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.clip
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the player is doing, for the screensaver: it may never start during playback, loading or recovery. */
object PlayState {
    @Volatile var inPlayer = false
    @Volatile var active = false
    /** paused film or episode (the only playback state where the screensaver may start) */
    @Volatile var pausedVod = false
    fun update(live: Boolean, playWhenReady: Boolean, state: Int) {
        val idle = state == androidx.media3.common.Player.STATE_IDLE || state == androidx.media3.common.Player.STATE_ENDED
        active = playWhenReady && !idle
        pausedVod = !live && !playWhenReady && state == androidx.media3.common.Player.STATE_READY
    }
}

/* owner 30.11.2026: the app's own screensaver was removed (it could hang some boxes); the launcher / Android one is used. */

/**
 * Phase G – Sistem i održavanje › Pohrana i resetovanje: one shared "clear temporary data" and the three resets,
 * each confirmed with the focus on Odustani.
 */
object Maintenance {
    /** rebuildable data only: caches, images, the TMDB/metadata caches; never playlists, logins, favourites, PIN, progress, settings */
    fun clearTemp(ctx: Context): Boolean {
        if (Import.busy()) return false
        try { ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() } } catch (_: Throwable) {}
        try { coil.Coil.imageLoader(ctx).memoryCache?.clear() } catch (_: Throwable) {}
        try { Repo.clear() } catch (_: Throwable) {}
        DiagEvents.add("app", "temporary data cleared")  // i18n-ignore
        return true
    }
    /** directive S-14: checkpoint, ANALYZE and VACUUM of the catalogue — only when nothing plays or imports; returns the freed bytes or null */
    fun optimizeDb(ctx: Context): Long? {
        if (Import.busy() || Work.playing()) return null
        val d = CatalogDb.db() ?: return null
        val dir = ctx.getDatabasePath("catalog.db").parentFile  // i18n-ignore
        fun sz() = dir?.listFiles()?.filter { it.name.startsWith("catalog.db") }?.sumOf { it.length() } ?: 0L  // i18n-ignore
        val before = sz()
        return try {
            DiagII.timed("maintenance (optimize, by hand)") {  // i18n-ignore
                try { d.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() } } catch (_: Throwable) {}  // i18n-ignore
                d.execSQL("ANALYZE")  // i18n-ignore
                d.execSQL("VACUUM")  // i18n-ignore
            }
            Prefs.put("db_vacuum_at", System.currentTimeMillis())
            DiagEvents.add("app", "database optimized by hand")  // i18n-ignore
            (before - sz()).coerceAtLeast(0)
        } catch (_: Throwable) { null }
    }
    /** keys that are user data, not settings: they survive "Resetuj postavke" */
    private val KEEP = listOf("playlists", "pl_", "fav", "watch", "progress", "pin", "recent", "notes", "submem_", "epgoff_", "epg_off_v2", "diag_", "speed_", "wx_", "ch_", "pg_", "first_run", "lang", "rem")
    fun resetSettings() {
        val keys = Prefs.allKeys().filter { k -> KEEP.none { k.startsWith(it) } }
        keys.forEach { Prefs.remove(it) }
        DiagEvents.add("app", "settings reset (${keys.size} values)")  // i18n-ignore
    }
    /** everything: Android removes all app data and closes the app (no half-reset state is possible) */
    fun wipeAll(ctx: Context) {
        DiagEvents.add("app", "all app data deleted by the user"); DiagStore.flushNow()  // i18n-ignore
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).clearApplicationUserData()
    }
}

@Composable
fun StorageResetPage() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ask by remember { mutableStateOf<Int?>(null) }
    var rev by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    // directive S-14: the six approved entries; sizes are measured once in the background (and again after an action), never on focus
    val st by produceState<StorageInfo?>(null, rev) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { StorageInfo.measure(ctx) } }
    fun mb(b: Long) = if (b >= 1_073_741_824L) String.format(java.util.Locale.US, "%.1f GB", b / 1_073_741_824.0) else String.format(java.util.Locale.US, "%.0f MB", b / 1_048_576.0)  // i18n-ignore
    val items = listOf(
        RotorItem("over", tr("Pregled pohrane"), R.drawable.lc_hard_drive),
        RotorItem("temp", tr("Obriši privremene podatke"), R.drawable.lc_trash_2),
        RotorItem("art", tr("Obriši keš slika i postera"), R.drawable.lc_image),
        RotorItem("db", tr("Optimizuj bazu"), R.drawable.lc_refresh_cw),
        RotorItem("reset", tr("Resetuj postavke"), R.drawable.lc_rotate_ccw),  // i18n-ignore
        RotorItem("wipe", tr("Obriši sve podatke aplikacije"), R.drawable.lc_alert_triangle),
    )
    Rotor(items, StoreMem.sel ?: items[0].id, onSelect = { StoreMem.sel = it.id }, rowsWidth = .40f, title = tr("Pohrana i resetovanje"),
        onActivate = { ri -> if (!busy) when (ri.id) { "temp" -> ask = 1; "art" -> ask = 3; "db" -> ask = 4; "reset" -> ask = 0; "wipe" -> ask = 2 } }) { ri ->  // i18n-ignore
        val i = st
        when (ri.id) {
            "over" -> RotorInfo(ri.icon, ri.label, tr("Koliko mjesta ima uređaj i koliko zauzima PRETORIAN."), null) {
                if (i == null) T(tr("Mjerim…"), 16.sp, Rot.Soft)
                else androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (i.total > 0) {
                        Box(Modifier.width(320.dp).height(8.dp).clip(Pill).background(Color(0x33FFFFFF))) {
                            Box(Modifier.fillMaxWidth(((i.total - i.free).toFloat() / i.total).coerceIn(0f, 1f)).fillMaxHeight().background(Color(0xFF5EEAD4)))
                        }
                        StoreKv(tr("Slobodno"), mb(i.free) + " / " + mb(i.total))
                    }
                    StoreKv(tr("Baza (kanali, filmovi, EPG)"), mb(i.db))
                    StoreKv(tr("Slike i posteri"), mb(i.images))
                    StoreKv(tr("Privremeni podaci"), mb(i.temp))
                    StoreKv(tr("Ostalo (postavke, zapisi)"), mb(i.other))
                }
            }
            "temp" -> RotorInfo(ri.icon, ri.label, tr("Briše keš i privremene datoteke. Playliste, favoriti, PIN i postavke ostaju."), tr("OK · Obriši")) {
                i?.let { ChosenList(listOf(mb(it.temp + it.images))) } }
            "art" -> RotorInfo(ri.icon, ri.label, tr("Briše samo spremljene postere, logotipe i pozadine. Slike se ponovo učitaju kad zatrebaju, isti kvalitet; prvo listanje može biti sporije."), tr("OK · Obriši")) {
                i?.let { ChosenList(listOf(mb(it.images))) } }
            "db" -> RotorInfo(ri.icon, ri.label, tr("Sređuje bazu kanala, filmova i EPG-a i vraća oslobođeno mjesto. Ništa se ne briše. Radi samo kad se ništa ne gleda i ne učitava."), if (busy) tr("Radim…") else tr("OK · Optimizuj")) {
                i?.let { ChosenList(listOf(mb(it.db))) } }
            "reset" -> RotorInfo(ri.icon, ri.label, tr("Vraća postavke na zadane · playliste, favoriti, PIN i historija ostaju"), tr("OK · Resetuj"))  // i18n-ignore
            else -> RotorInfo(ri.icon, ri.label, tr("Sve se briše i aplikacija kreće od početnog podešavanja"), tr("OK · Obriši"))
        }
    }
    when (ask) {
        1 -> SetConfirm(tr("Obrisati privremene podatke?"), tr("Keš i slike se brišu i ponovo učitavaju po potrebi."), tr("Obriši"), onCancel = { ask = null }) {
            ask = null
            android.widget.Toast.makeText(ctx, tr(if (Maintenance.clearTemp(ctx)) "Privremeni podaci obrisani" else "Pričekaj da se završi učitavanje playliste"), android.widget.Toast.LENGTH_SHORT).show()
            rev++
        }
        3 -> SetConfirm(tr("Obrisati keš slika i postera?"), tr("Slike se ponovo učitaju kad zatrebaju."), tr("Obriši"), onCancel = { ask = null }) {
            ask = null
            try { coil.Coil.imageLoader(ctx).diskCache?.clear(); coil.Coil.imageLoader(ctx).memoryCache?.clear() } catch (_: Throwable) {}
            android.widget.Toast.makeText(ctx, tr("Obrisano"), android.widget.Toast.LENGTH_SHORT).show(); rev++
        }
        4 -> SetConfirm(tr("Optimizovati bazu?"), tr("Traje od nekoliko sekundi do minute. Ništa se ne briše."), tr("Optimizuj"), onCancel = { ask = null }) {
            ask = null; busy = true
            scope.launch {
                val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Maintenance.optimizeDb(ctx) }
                busy = false; rev++
                android.widget.Toast.makeText(ctx, if (r == null) tr("Sada nije moguće: nešto se gleda ili učitava. Pokušaj kasnije.") else trf("Baza optimizovana · oslobođeno %s", mb(r)), android.widget.Toast.LENGTH_LONG).show()
            }
        }
        0 -> SetConfirm(tr("Resetovati postavke?"), tr("Sve postavke se vraćaju na zadane. Playliste, prijave, favoriti, PIN i historija ostaju."), tr("Resetuj"), danger = true, onCancel = { ask = null }) {
            ask = null; Maintenance.resetSettings(); android.widget.Toast.makeText(ctx, tr("Postavke resetovane"), android.widget.Toast.LENGTH_SHORT).show()
        }
        2 -> SetConfirm(tr("Obrisati SVE podatke aplikacije?"), tr("Brišu se playliste, prijave, favoriti, PIN, historija, EPG i sve postavke. Aplikacija se zatvara i kreće od početka. Ovo se ne može vratiti."),
            tr("Obriši sve"), danger = true, onCancel = { ask = null }) { ask = null; Maintenance.wipeAll(ctx) }
    }
}

object StoreMem { var sel: String? = null }

@Composable
private fun StoreKv(k: String, v: String) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    T(k, 15.sp, Rot.Soft, modifier = Modifier.width(230.dp), maxLines = 1); T(v, 15.sp, Rot.Text, FontWeight.SemiBold, maxLines = 1)
}

/** directive S-14: real sizes — the device's space and the app's own parts, each counted once */
class StorageInfo(val total: Long, val free: Long, val db: Long, val images: Long, val temp: Long, val other: Long) {
    companion object {
        private fun size(f: java.io.File?): Long = try { f?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L } catch (_: Throwable) { 0L }
        fun measure(ctx: Context): StorageInfo {
            val dbDir = ctx.getDatabasePath("catalog.db").parentFile  // i18n-ignore
            val images = size(java.io.File(ctx.cacheDir, "images"))
            val cacheAll = size(ctx.cacheDir)
            val db = size(dbDir)
            val files = size(ctx.filesDir)
            val prefsDir = ctx.filesDir.parentFile?.let { java.io.File(it, "shared_prefs") }
            return StorageInfo(ctx.filesDir.totalSpace, ctx.filesDir.usableSpace, db, images, (cacheAll - images).coerceAtLeast(0), files + size(prefsDir))
        }
    }
}

/** Phase F – Vrijeme bez ometanja: a daily quiet window for non-essential pop-up notices (sport); the bell still records them. */
object Quiet {
    val on get() = Prefs.bool("quiet_on", false)
    val from get() = Prefs.long("quiet_from", 22).toInt()
    val to get() = Prefs.long("quiet_to", 7).toInt()
    fun now(): Boolean {
        if (!on) return false
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        return if (from <= to) h in from until to else h >= from || h < to
    }
}


/** Phase E: playback options with real effect (connection timeout, subtitle behaviour, reset of playback settings). */
object PlayOpts {
    val TIMEOUTS = listOf(0, 10, 20, 30)
    val timeout get() = Prefs.long("conn_timeout", 0).toInt()
    val connectMs get() = if (timeout == 0) 15_000 else timeout * 1000
    val readMs get() = if (timeout == 0) 30_000 else timeout * 2000
    /** 0 Uvijek, 1 Samo strani jezik, 2 Isključeno (stored through the existing auto_subs + sub_behav) */
    val subBehaviour get() = if (!Prefs.autoSubs) 2 else Prefs.long("sub_behav", 0).toInt().coerceIn(0, 1)
    fun setSubBehaviour(v: Int) { Prefs.autoSubs = v != 2; Prefs.put("sub_behav", if (v == 1) 1L else 0L) }
    /** only playback keys; playlists, EPG, favourites and history are not touched */
    private val KEYS = listOf("conn_timeout", "sub_behav", "auto_subs", "audio_passthrough", "buffer_mb", "recover_on", "recover_wait2", "recover_fail", "recover_best", "recover_steps", "sub_size", "sub_font", "sub_style", "skip_s", "tech_decoder", "afr_on", "ext_player")
    fun reset() { KEYS.forEach { Prefs.remove(it) }; DiagEvents.add("app", "playback settings reset") }  // i18n-ignore
}


/** Phase E – Izgled i jezik: darker background, text contrast, motion, clock format and date (all stored, all applied). */
object LookOpts {
    var rev by mutableIntStateOf(0)
    val darker get() = rev.let { Prefs.bool("bg_dark", false) }
    val highContrast get() = rev.let { Prefs.bool("text_contrast", false) }
    /** animations off also when Android's own "remove animations" is on */
    val motion get() = rev.let { Prefs.bool("motion_on", true) && sysMotion }
    @Volatile var sysMotion = true
    /** 0 Auto (like the device), 1 = 24 h, 2 = 12 h */
    val clockFmt get() = rev.let { Prefs.long("clock_fmt", 0).toInt() }
    val clockOn get() = rev.let { Prefs.bool("clock_on", true) }
    val dateOn get() = rev.let { Prefs.bool("date_on", true) }
    fun time(ctx: Context, d: Date): String {
        val h24 = when (clockFmt) { 1 -> true; 2 -> false; else -> android.text.format.DateFormat.is24HourFormat(ctx) }
        return SimpleDateFormat(if (h24) "HH:mm" else "h:mm a", Locale.getDefault()).format(d)  // i18n-ignore
    }
    fun set(k: String, v: Any) { when (v) { is Boolean -> Prefs.put(k, v); is Int -> Prefs.put(k, v.toLong()) }; rev++ }
    fun readSystem(ctx: Context) { sysMotion = try { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f } catch (_: Throwable) { true } }
}

/** Izgled › Prikaz: the five approved look options on one page */
@Composable
fun LookOptions() {
    @Suppress("UNUSED_VARIABLE") val r = LookOpts.rev
    SetSection("Prikaz")
    SetDrop("Pozadina", null, listOf(tr("Standardna"), tr("Tamnija")), if (LookOpts.darker) 1 else 0) { LookOpts.set("bg_dark", it == 1) }
    SetDrop("Kontrast teksta", null, listOf(tr("Standardni"), tr("Visok")), if (LookOpts.highContrast) 1 else 0) { LookOpts.set("text_contrast", it == 1) }
    SetDrop("Animacije", if (!LookOpts.sysMotion) "Isključene i u postavkama Androida" else null, listOf(tr("Isključeno"), tr("Suptilno")), if (Prefs.bool("motion_on", true)) 1 else 0) { LookOpts.set("motion_on", it == 1) }
    SetSwitch("Sat", null, LookOpts.clockOn) { LookOpts.set("clock_on", it) }
    SetDrop("Format sata", null, listOf(tr("Automatski"), "24 h", "12 h"), LookOpts.clockFmt) { LookOpts.set("clock_fmt", it) }  // i18n-ignore
    SetSwitch("Datum", null, LookOpts.dateOn) { LookOpts.set("date_on", it) }
}
