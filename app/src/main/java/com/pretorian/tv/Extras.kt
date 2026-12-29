package com.pretorian.tv

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** "What's new": a few short points about this version, shown once after an update (and from About). */
object WhatsNew {
    val VERSION = BuildInfo.VERSION
    val POINTS = listOf(
        "NEW DAWN" to "Novi izgled je zadani. Stari NAVY SKY je u Postavke › Izgled › Dizajn.",
        "TV" to "Prvi OK pušta kanal u malom prozoru, drugi OK preko cijelog ekrana.",
        "Zaštita od zamrzavanja" to "Kanal koji stane sam se ponovo spoji ili prebaci na isti kanal iz drugog izvora.",
        "Backup" to "Vraćanje s telefona preko QR koda; PIN nikad ne ide u backup.",
        "Roditeljska kontrola" to "Noćna brava i zaključavanje grupa i kanala preko pretrage.",
        "Statistika" to "Sistem › Statistika korištenja: gledanje, promet i VPN.",
    )
    var show by mutableStateOf(false)
    /** the release notes packed in the app: (version heading, its points), newest first */
    fun notes(c: Context): List<Pair<String, List<String>>> = try {
        val txt = c.assets.open("RELEASE_NOTES.txt").bufferedReader().use { it.readText() }  // i18n-ignore
        val out = ArrayList<Pair<String, List<String>>>()
        var head: String? = null; val lines = ArrayList<String>()
        fun flush() { head?.let { out += it to lines.toList() }; lines.clear() }
        txt.lines().forEach { l ->
            val t = l.trim()
            when {
                t.isEmpty() -> {}
                t.startsWith("- ") -> lines += t.removePrefix("- ")
                else -> { flush(); head = t.replace("Media Center", "PRETORIAN") }  // i18n-ignore
            }
        }
        flush(); out
    } catch (_: Exception) { emptyList() }
    /** after an update (not on a brand new install, there is nothing "new" yet) */
    fun check(c: Context) {
        // never opens by itself any more: it is in About › What's new when you want it
        Prefs.put("whatsnew_seen", VERSION); return
    }
    @Suppress("unused") private fun checkOld(c: Context) {
        if (Prefs.str("whatsnew_seen") == VERSION) return
        if (!Prefs.bool("upd_whatsnew", true)) { Prefs.put("whatsnew_seen", VERSION); return }
        if (Prefs.str("whatsnew_seen").isNotEmpty() || Store.playlists(c).isNotEmpty()) show = true
        Prefs.put("whatsnew_seen", VERSION)
    }
}

@Composable
fun WhatsNewDialog() {
    if (!WhatsNew.show) return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // owner 30.11.: the real release notes of this and the earlier versions (packed into the app at build time), never an old fixed text
    val blocks = remember { WhatsNew.notes(ctx) }
    if (Nd.on) { NdWhatsNew(blocks) { WhatsNew.show = false }; return }
    TextSheet(tr("Šta je novo"), { WhatsNew.show = false }, R.drawable.lc_sparkles) {
        if (blocks.isEmpty()) T(trf("Verzija %s", WhatsNew.VERSION), 18.sp, Rot.Soft)
        blocks.take(12).forEachIndexed { i, (head, lines) ->
            TextSection(if (i == 0) R.drawable.lc_sparkle else R.drawable.lc_history, head, lines)
        }
    }
}

/** The new version asks once when PRETORIAN starts ("window at start"). */
@Composable
fun UpdateAskDialog(nav: Nav) {
    val u = Updater.available
    if (!UpdateAsk.show || u == null) return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Popup(trf("Nova verzija %s", u.name), onDismiss = { UpdateAsk.show = false }, width = 560.dp) {
        u.lines.forEach { l -> T("• $l", 14.sp, C.Text, maxLines = 2) }
        OptionRow("Instaliraj sada", R.drawable.lc_download, color = C.Amber) { UpdateAsk.show = false; scope.launch { Updater.install(ctx, u) } }
        OptionRow("Detalji u Ažuriranju", R.drawable.lc_settings) { UpdateAsk.show = false; SettingsNav.section = "update"; nav.root(Screen.Settings) }
        OptionRow("Kasnije", R.drawable.lc_clock) {
            UpdateAsk.show = false; Updater.snooze(listOf(1, 24, 72)[Prefs.str("upd_later", "0").toIntOrNull()?.coerceIn(0, 2) ?: 0])
        }
        OptionRow("Preskoči ovu verziju", R.drawable.lc_x) { UpdateAsk.show = false; Updater.skip(u) }
    }
}

/** After 3 crashes in 10 minutes: a safe start, going back to an older version, or trying again. */
@Composable
fun CrashGuardDialog(nav: Nav) {
    val quick = remember { CrashGuard.quick() }
    var open by remember { mutableStateOf(CrashGuard.tooMany() || quick) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // 5 crashes right at start: a safe start happens by itself so this question can be shown at all
    LaunchedEffect(Unit) { if (quick) { try { ctx.cacheDir.deleteRecursively() } catch (_: Exception) {}; Perf.set(1); Repo.clear() } }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(30_000); CrashGuard.clearQuick(); kotlinx.coroutines.delay(90_000); CrashGuard.clear() }   // quiet minutes: all fine again
    if (!open) return
    Popup("Aplikacija se ruši", onDismiss = { open = false; CrashGuard.clear(); CrashGuard.clearQuick() }, width = 600.dp) {
        T(if (quick) trf("Verzija %s se 5 puta srušila odmah pri pokretanju. Siguran start je već urađen. Vratiti zadnju Stable verziju?", BuildInfo.VERSION)
          else trf("Verzija %s se srušila više puta zaredom. Šta želiš?", BuildInfo.VERSION), 14.sp, C.Soft, maxLines = 4)
        OptionRow("Siguran start", R.drawable.lc_shield_check, sub = tr("briše keš i uključuje Lite"), color = C.Green) {
            try { ctx.cacheDir.deleteRecursively() } catch (_: Exception) {}
            Perf.set(1); Repo.clear(); CrashGuard.clear(); open = false
        }
        OptionRow("Vrati prethodnu stabilnu verziju", R.drawable.lc_rotate_ccw, sub = tr("backup i stara verzija u Download/MediaCenter")) {
            CrashGuard.clear(); open = false; SettingsNav.section = "update"; nav.root(Screen.Settings)
        }
        OptionRow("Pokušaj ponovo", R.drawable.lc_x) { CrashGuard.clear(); open = false }
    }
}

/** a fitting icon for a release-notes section by the words in its heading */
private fun noteIcon(head: String, first: Boolean): Int {
    val h = head.lowercase()
    return when {
        listOf("logo", "kanal", "channel", "tv").any { it in h } -> R.drawable.lc_tv  // i18n-ignore
        listOf("titl", "subtit").any { it in h } -> R.drawable.lc_captions  // i18n-ignore
        listOf("film", "serij", "series", "movie", "epizod").any { it in h } -> R.drawable.lc_film  // i18n-ignore
        listOf("sport", "utakm", "match").any { it in h } -> R.drawable.lc_trophy  // i18n-ignore
        listOf("ažur", "update", "stable").any { it in h } -> R.drawable.lc_cloud_download  // i18n-ignore
        listOf("dawn", "dizajn", "design", "proporc", "izgled", "look").any { it in h } -> R.drawable.lc_palette  // i18n-ignore
        listOf("search", "pretrag").any { it in h } -> R.drawable.lc_search  // i18n-ignore
        listOf("diagnost", "dijagnost", "log", "stabil").any { it in h } -> R.drawable.lc_shield_check  // i18n-ignore
        first -> R.drawable.lc_sparkles
        else -> R.drawable.lc_history
    }
}

/** owner 30.12.: What's new over almost the whole screen — the title and the keys on top, every version as its own card
 *  with an icon, two cards side by side, ▲▼ scrolls, OK or Back closes */
@Composable
private fun NdWhatsNew(blocks: List<Pair<String, List<String>>>, onDismiss: () -> Unit) {
    val sc = androidx.compose.foundation.rememberScrollState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { fr.tryFocus() }
    RotorSheet(onDismiss, bg = R.drawable.nd_bg_set_glass) {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().focusRequester(fr)
            .onPreviewKeyEvent { e ->
                if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent (e.key == androidx.compose.ui.input.key.Key.DirectionCenter || e.key == androidx.compose.ui.input.key.Key.Enter)
                when (e.key) {
                    androidx.compose.ui.input.key.Key.DirectionDown -> { scope.launch { sc.animateScrollBy(260f) }; true }
                    androidx.compose.ui.input.key.Key.DirectionUp -> { scope.launch { sc.animateScrollBy(-260f) }; true }
                    androidx.compose.ui.input.key.Key.DirectionCenter, androidx.compose.ui.input.key.Key.Enter, androidx.compose.ui.input.key.Key.NumPadEnter -> { onDismiss(); true }
                    androidx.compose.ui.input.key.Key.DirectionLeft, androidx.compose.ui.input.key.Key.DirectionRight -> true
                    else -> false
                }
            }.focusable().padding(horizontal = 16.dp, vertical = 6.dp)) {
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Ico(R.drawable.lc_sparkles, 34.dp, Color.White)
                androidx.compose.foundation.layout.Spacer(Modifier.width(14.dp))
                androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                    T(tr("Šta je novo"), 30.sp, Color.White, FontWeight.Bold)
                    T(trf("Instalirana verzija: %s", BuildInfo.VERSION), 15.sp, Nd.Dim)
                }
                listOf("▲▼" to tr("listaj"), "OK" to tr("Zatvori"), "↩" to tr("Nazad")).forEach { (k, l) ->  // i18n-ignore
                    androidx.compose.foundation.layout.Row(Modifier.padding(start = 10.dp).clip(Rnd(8.dp)).background(Color(0x33FFFFFF)).padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) { T(k, 15.sp, Color.White, FontWeight.Bold); androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp)); T(l, 15.sp, Color.White) }
                }
            }
            androidx.compose.foundation.layout.Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = .25f)))
            androidx.compose.foundation.layout.Spacer(Modifier.height(14.dp))
            androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(sc), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                if (blocks.isEmpty()) T(trf("Verzija %s", WhatsNew.VERSION), 18.sp, Color.White)
                blocks.take(12).chunked(2).forEachIndexed { r, pair ->
                    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Max), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                        pair.forEachIndexed { c, (head, lines) ->
                            val first = r == 0 && c == 0
                            androidx.compose.foundation.layout.Row(Modifier.weight(1f).fillMaxHeight().clip(Rnd(16.dp))
                                .background(if (first) Color(0x40FFFFFF) else Color(0x40000000))
                                .border(1.dp, Color.White.copy(alpha = if (first) .5f else .14f), Rnd(16.dp)).padding(18.dp)) {
                                Box(Modifier.size(52.dp).clip(Rnd(12.dp)).background(Color(0x26FFFFFF)), contentAlignment = Alignment.Center) { Ico(noteIcon(head, first), 28.dp, Color.White) }
                                androidx.compose.foundation.layout.Spacer(Modifier.width(16.dp))
                                androidx.compose.foundation.layout.Column(Modifier.weight(1f), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                                    if (first) T(tr("Najnovije"), 13.sp, Color.White, FontWeight.Bold)
                                    T(head, 20.sp, Color.White, FontWeight.Bold, maxLines = 2)
                                    lines.forEach { l -> androidx.compose.foundation.layout.Row { T("•", 16.sp, Color.White, FontWeight.Bold); androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp)); T(l, 16.sp, Color(0xFFDDE1E6)) } }  // i18n-ignore
                                }
                            }
                        }
                        if (pair.size == 1) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                    }
                }
                androidx.compose.foundation.layout.Spacer(Modifier.height(20.dp))
            }
        }
    }
}

/** owner 30.12.: when a new version comes out, a small card shows bottom right for a few seconds, over whatever is on
 *  (also a film), once per version; it never takes the focus, so nothing that is being watched is interrupted */
@Composable
fun UpdateCornerNote() {
    val u = Updater.available ?: return
    var show by remember(u.name) { mutableStateOf(Prefs.str("upd_note_seen") != u.name) }
    LaunchedEffect(u.name) { if (show) { Prefs.put("upd_note_seen", u.name); delay(6_000); show = false } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
        androidx.compose.animation.AnimatedVisibility(show,
            enter = androidx.compose.animation.slideInHorizontally { it } + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.slideOutHorizontally { it } + androidx.compose.animation.fadeOut()) {
            Row(Modifier.padding(end = 28.dp, bottom = 28.dp).widthIn(max = 460.dp).clip(Rnd(16.dp)).background(Color(0xE6141B28))
                .border(1.dp, Color.White.copy(alpha = .35f), Rnd(16.dp)).padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(Rnd(12.dp)).background(Color(0xFF34B27B)), contentAlignment = Alignment.Center) { Ico(R.drawable.lc_cloud_download, 26.dp, Color.White) }
                Spacer(Modifier.width(14.dp))
                Column {
                    T(trf("Nova verzija %s", u.name), 19.sp, Color.White, FontWeight.Bold, maxLines = 1)
                    T(tr("Postavke › Sistem › Ažuriranje · jedan OK instalira"), 15.sp, Color(0xFFCFD5DE), maxLines = 2)
                }
            }
        }
    }
}
