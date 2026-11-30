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
    var ask by remember { mutableStateOf<Int?>(null) }
    val cacheMb by produceState<Long?>(null) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ctx.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() } / 1_048_576 } }
    SetPage("Pohrana i resetovanje", trf("Slobodno: %s MB", ctx.filesDir.usableSpace / 1_048_576)) {
        SetRow("Obriši privremene podatke", "Keš, slike i privremene datoteke · playliste, favoriti, PIN i postavke ostaju", value = cacheMb?.let { "$it MB" }) { ask = 1 }  // i18n-ignore
        SetRow("Resetuj postavke", "Vraća postavke na zadane · playliste, favoriti, PIN i historija ostaju") { ask = 0 }
        SetRow("Obriši sve podatke aplikacije", "Sve se briše i aplikacija kreće od početnog podešavanja") { ask = 2 }
    }
    when (ask) {
        1 -> SetConfirm(tr("Obrisati privremene podatke?"), tr("Keš i slike se brišu i ponovo učitavaju po potrebi."), tr("Obriši"), onCancel = { ask = null }) {
            ask = null
            android.widget.Toast.makeText(ctx, tr(if (Maintenance.clearTemp(ctx)) "Privremeni podaci obrisani" else "Pričekaj da se završi učitavanje playliste"), android.widget.Toast.LENGTH_SHORT).show()
        }
        0 -> SetConfirm(tr("Resetovati postavke?"), tr("Sve postavke se vraćaju na zadane. Playliste, prijave, favoriti, PIN i historija ostaju."), tr("Resetuj"), danger = true, onCancel = { ask = null }) {
            ask = null; Maintenance.resetSettings(); android.widget.Toast.makeText(ctx, tr("Postavke resetovane"), android.widget.Toast.LENGTH_SHORT).show()
        }
        2 -> SetConfirm(tr("Obrisati SVE podatke aplikacije?"), tr("Brišu se playliste, prijave, favoriti, PIN, historija, EPG i sve postavke. Aplikacija se zatvara i kreće od početka. Ovo se ne može vratiti."),
            tr("Obriši sve"), danger = true, onCancel = { ask = null }) { ask = null; Maintenance.wipeAll(ctx) }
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
    private val KEYS = listOf("conn_timeout", "sub_behav", "auto_subs", "audio_passthrough", "buffer_mb", "recover_on", "recover_wait2", "sub_size", "sub_font", "sub_style", "skip_s", "tech_decoder", "afr_on", "ext_player")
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
