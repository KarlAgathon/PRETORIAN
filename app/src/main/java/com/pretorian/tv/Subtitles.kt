package com.pretorian.tv

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Format
import kotlinx.coroutines.launch
import java.io.File
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

/** A built-in track of the stream, as found before playing. */
data class StreamTrack(val lang: String?, val label: String?, val title: String)

/**
 * Audio choice before playing: the stream is opened for a moment to read its real audio tracks.
 * With only one track there is nothing to choose, and the picker says so.
 */
@Composable
fun AudioPicker(url: String, current: String?, onDismiss: () -> Unit, onPick: (StreamTrack?) -> Unit) {
    val ctx = LocalContext.current
    var tracks by remember { mutableStateOf<List<Format>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(url) {
        val r = probeTracks(ctx, url)
        if (r == null) failed = true
        tracks = r?.first ?: emptyList()
    }
    // owner 30.11.: the audio tracks on the shared rotor, the right side explains the focused one
    val list = tracks
    val items = when {
        list == null -> listOf(RotorItem("x", tr("Provjeravam audio staze…")))
        failed -> listOf(RotorItem("x", tr("Staze se nisu mogle pročitati. Izaberi audio u plejeru: strelica dole › Audio.")))
        list.size <= 1 -> listOfNotNull(list.firstOrNull()?.let { f -> RotorItem("one", if (Nd.on) (iso2(f.language)?.let { langName(it) } ?: trackLabel(f, true)) else trackLabel(f, true),
            audioIcon(trackLabel(f, true)), check = true, value = if (Nd.on) chLabel(f.channelCount) else null) } ?: RotorItem("x", tr("Film ima samo jednu audio stazu")))
        else -> listOf(RotorItem("auto", tr("Automatski"), R.drawable.lc_sparkles, check = if (current == null) true else null, value = if (Nd.on) tr("Po tvom jeziku") else null)) +
            list.mapIndexed { i, f -> RotorItem("t:$i", if (Nd.on) (iso2(f.language)?.let { langName(it) } ?: trackLabel(f, true)) else trackLabel(f, true), audioIcon(trackLabel(f, true)),
                check = if (current == trackLabel(f, true)) true else null, value = if (Nd.on) chLabel(f.channelCount) else null) }
    }.let { l ->
        // owner 30.12.2026 (approved mockup audio_idea): AUDIO TRACK, then SOUND SETTINGS on the same screen
        if (!Nd.on) l else listOf(RotorItem("h:tr", tr("Audio staza"))) + l + RotorItem("h:set", tr("Podešavanje zvuka")) +
            listOfNotNull(if (Tech.audioDelay) RotorItem("adelay", tr("Pomak zvuka"), R.drawable.lc_clock, value = AudioDelay.label(AudioDelay.of(url))) else null,
                RotorItem("dolby", tr("Dolby na TV"), R.drawable.lc_volume, value = tr(if (Prefs.bool("audio_passthrough", false)) "Uključeno" else "Isključeno")))  // i18n-ignore
    }
    var shiftOpen by remember { mutableStateOf(false) }
    @Suppress("UNUSED_VARIABLE") val dRev = AudioDelay.rev
    if (shiftOpen) { NdAudioShift(url) { shiftOpen = false }; return }
    RotorSheet(onDismiss, bg = R.drawable.nd_bg_set_records) {
        androidx.compose.runtime.CompositionLocalProvider(LocalNdCaps provides Nd.on, LocalNdTop provides Nd.on) {
        Rotor(items, items.firstOrNull { it.check == true && it.id != "dolby" }?.id ?: items.first { !it.id.startsWith("h:") }.id, onSelect = {}, rowsWidth = if (Nd.on) .40f else .40f, title = tr("Audio staze"),  // i18n-ignore
            onActivate = { a ->
                when {
                    a.id == "auto" -> onPick(null)
                    a.id == "one" -> onDismiss()
                    a.id == "adelay" -> shiftOpen = true
                    a.id == "dolby" -> { Prefs.put("audio_passthrough", !Prefs.bool("audio_passthrough", false)); AudioDelay.rev++ }  // i18n-ignore
                    a.id.startsWith("t:") -> list?.getOrNull(a.id.removePrefix("t:").toInt())?.let { f -> onPick(StreamTrack(iso2(f.language), f.label, trackLabel(f, true))) }
                }
            },
        ) { a ->
            val f = if (a.id == "one") list?.firstOrNull() else a.id.removePrefix("t:").toIntOrNull()?.takeIf { a.id.startsWith("t:") }?.let { list?.getOrNull(it) }
            if (Nd.on && f != null) RotorInfo(R.drawable.lc_volume, a.label.uppercase(), trackLabel(f, true), null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { NdSpeakers(f.channelCount)
                    T(tr("Zeleno su zvučnici koje ova staza koristi."), 13.sp, Color(0xAAFFFFFF)) } }
            else if (Nd.on && a.id == "adelay") RotorInfo(R.drawable.lc_clock, a.label, tr("Kad zvuk kasni ili žuri za slikom. Pamti se za ovaj film ili kanal."), null) {
                NdDelayDrawing(AudioDelay.of(url)) }
            else if (Nd.on && a.id == DOLBY_ID) RotorInfo(R.drawable.lc_volume, a.label, tr("Šalje Dolby zvuk direktno na TV ili zvučnik. Ako neki kanali nemaju zvuk, ostavi isključeno."), null) {
                NdDolbyDrawing(Prefs.bool("audio_passthrough", false)) }  // i18n-ignore
            else MenuExplain(R.drawable.lc_volume, a.label,
                if (a.id == "auto") tr("Bira stazu po tvojim jezicima zvuka:") + " " + langList(Prefs.audioLangs) else tr("Zvuk filma na ovom jeziku i u ovom formatu."),
                active = a.check == true)
        }
        }
    }
}

/** "5.1", "2.0", "7.1" from the channel count */
internal fun chLabel(n: Int): String? = when { n <= 0 -> null; n == 1 -> "1.0"; n == 2 -> "2.0"; n == 6 -> "5.1"; n == 8 -> "7.1"; else -> "$n ch" }  // i18n-ignore

/** a small room with the speakers a track uses (green) */
@Composable
internal fun NdSpeakers(ch: Int) {
    val on: (String) -> Boolean = { s -> when (s) { "L", "R" -> ch >= 2 || ch <= 0; "C" -> ch >= 3 || ch == 1; "SUB" -> ch >= 6; else -> ch >= 5 } }  // i18n-ignore
    Box(Modifier.size(300.dp, 120.dp).clip(Rnd(12.dp)).background(Color(0x59000000)).border(1.dp, Color(0x26FFFFFF), Rnd(12.dp))) {
        Box(Modifier.align(Alignment.TopCenter).padding(top = 6.dp).size(80.dp, 6.dp).clip(Rnd(3.dp)).background(Color(0x80FFFFFF)))
        @Composable fun spk(l: String, x: androidx.compose.ui.unit.Dp, y: androidx.compose.ui.unit.Dp) = Box(Modifier.offset(x, y).size(32.dp).clip(Rnd(8.dp))
            .background(if (on(l)) Color(0x5934B27B) else Color(0x14FFFFFF)).border(1.dp, if (on(l)) Color(0xE634B27B) else Color(0x40FFFFFF), Rnd(8.dp)), contentAlignment = Alignment.Center) { T(l, 10.sp, Color.White, FontWeight.SemiBold) }
        spk("L", 40.dp, 18.dp); spk("C", 134.dp, 22.dp); spk("R", 228.dp, 18.dp); spk("LS", 20.dp, 78.dp); spk("SUB", 134.dp, 80.dp); spk("RS", 248.dp, 78.dp)  // i18n-ignore
    }
}

/** owner 30.12.2026 (approved mockup more_audioshift): every press adds its step; the total stays on the right */
@Composable
fun NdAudioShift(url: String, onBack: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val r = AudioDelay.rev
    val cur = AudioDelay.of(url)
    val items = listOf(RotorItem("z", tr("Vrati na nulu"), R.drawable.lc_rotate_ccw, check = if (cur == 0) true else null, value = "0 ms"),  // i18n-ignore
        RotorItem("h:e", tr("Zvuk kasni → ranije"))) + listOf(-50, -100, -200).map { RotorItem("s:$it", AudioDelay.label(it), R.drawable.lc_volume) } +
        RotorItem("h:l", tr("Zvuk žuri → kasnije")) + listOf(50, 100, 200).map { RotorItem("s:$it", AudioDelay.label(it), R.drawable.lc_volume) }
    androidx.activity.compose.BackHandler { onBack() }
    RotorSheet(onBack, bg = R.drawable.nd_bg_set_records) {
        androidx.compose.runtime.CompositionLocalProvider(LocalNdCaps provides true, LocalNdTop provides true) {
        Rotor(items, "s:-50", onSelect = {}, rowsWidth = .40f, title = tr("Pomak zvuka"), onLeft = { onBack(); true },
            onActivate = { a ->
                if (a.id == "z") AudioDelay.set(url, 0) else a.id.removePrefix("s:").toIntOrNull()?.let { AudioDelay.set(url, (cur + it).coerceIn(-2000, 2000)) }
                AudioDelay.use(url); AudioDelay.rev++
            }) { a ->
            RotorInfo(R.drawable.lc_volume, if (a.id == "z") a.label else (if ((a.id.removePrefix("s:").toIntOrNull() ?: 0) < 0) tr("Zvuk ranije") else tr("Zvuk kasnije")) + " · " + a.label,
                tr("Zvuk kasni za slikom (usta se pomjeraju prije glasa)? Pomjeri zvuk ranije. Svaki klik dodaje korak."), null) {
                Box(Modifier.clip(Rnd(8.dp)).background(Color(0x4034B27B)).border(1.dp, Color(0x9934B27B), Rnd(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                    T(tr("Sada ukupno") + ": " + AudioDelay.label(cur), 14.sp, Color.White, FontWeight.SemiBold) }
            }
        }
        }
    }
}

/**
 * Subtitle timing fix: shifts every time in an .srt / .vtt file. SYNC writes the whole file again and keeps it for this film,
 * a second SYNC later in the film stretches the times between the two points, so a subtitle that drifts stays right to the end.
 */
object SubSync {
    /** 3.0.2.2: the saved shift of the stream's own subtitle for one title (ms, later only); 0 = none */
    fun embedded(url: String?): Long = if (url == null) 0L else Prefs.long("emb_shift_" + url.hashCode(), 0L)  // i18n-ignore
    fun keepEmbedded(url: String, ms: Long) = Prefs.put("emb_shift_" + url.hashCode(), ms)  // i18n-ignore

    private val TIME = Regex("(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{3})")
    private fun ms(m: MatchResult) = m.groupValues.let { (it[1].toLong() * 3600 + it[2].toLong() * 60 + it[3].toLong()) * 1000 + it[4].toLong() }
    private fun fmt(t: Long, comma: Boolean): String {
        val v = t.coerceAtLeast(0)
        return String.format(java.util.Locale.US, "%02d:%02d:%02d%s%03d", v / 3_600_000, v / 60_000 % 60, v / 1000 % 60, if (comma) "," else ".", v % 1000)  // i18n-ignore
    }
    /** writes [src] shifted by [map] (old time → new time) into a new file next to it */
    private fun rewrite(src: File, map: (Long) -> Long): File {
        val text = src.readText()
        val out = text.lines().joinToString("\n") { line ->
            if (!line.contains("-->")) line else TIME.replace(line) { m -> fmt(map(ms(m)), m.value.contains(',')) }
        }
        val f = File(src.parentFile, src.nameWithoutExtension.substringBefore("_sync") + "_sync" + System.currentTimeMillis() % 100000 + "." + src.extension)
        f.writeText(out); return f
    }
    private fun key(url: String) = "subfix_" + url.hashCode()
    /** a fixed subtitle kept for this film or episode, or null */
    fun kept(url: String): String? = Prefs.str(key(url)).takeIf { it.isNotBlank() && File(it).exists() }
    /** shift by [offsetMs] (positive: the subtitle came too late, so it moves earlier) */
    fun shift(path: String, offsetMs: Long): File = rewrite(File(path)) { it - offsetMs }
    /** SYNC: keeps the fixed file for this film; the second SYNC at another point fixes the drift between the two */
    fun sync(url: String, path: String, atMs: Long, offsetMs: Long): File {
        val prevAt = Prefs.long(key(url) + "_at", -1L)
        val f = if (prevAt >= 0 && kotlin.math.abs(atMs - prevAt) > 5 * 60_000L) {
            // stretch: no change at the first point, the full correction at this point, in between and after in proportion
            rewrite(File(path)) { t -> t - offsetMs * (t - prevAt) / (atMs - prevAt) }
        } else rewrite(File(path)) { it - offsetMs }
        Prefs.put(key(url), f.path); Prefs.put(key(url) + "_at", atMs)
        return f
    }
    fun forget(url: String) { Prefs.remove(key(url), key(url) + "_at", "emb_shift_" + url.hashCode()) }  // i18n-ignore
}

/** FIX 8: the subtitle choice of each film / episode is kept ("f:<file>", "t:<language>" or "off") and comes back on resume. */
object SubMem {
    private fun key(url: String) = "submem_" + url.hashCode()
    fun get(url: String): String? = Prefs.str(key(url)).ifBlank { null }
    fun set(url: String, v: String) { Prefs.put(key(url), v) }
    /** the remembered file, when it is still on the box */
    fun file(v: String?): String? = v?.takeIf { it.startsWith("f:") }?.removePrefix("f:")?.takeIf { File(it).exists() }
}

/** FIX 7: the subtitle offset window, small at the bottom so the picture and the subtitle stay visible (live preview).
 *  ◀ ▶ 0,5 s (holding speeds up), quick steps ±1 / ±5 / ±10 s, range ±60 s; SYNC writes the whole file, Back closes without saving. */
@Composable
fun SubSyncDialog(name: String, onDismiss: () -> Unit, onPreview: (Long) -> Unit, onSync: (Long) -> Unit, onReset: () -> Unit) {
    var off by remember { mutableLongStateOf(0L) }
    val fr = remember { FocusRequester() }
    fun add(d: Long) { off = (off + d).coerceIn(-60_000L, 60_000L) }
    LaunchedEffect(off) { kotlinx.coroutines.delay(600); onPreview(off) }   // shows the change after a short pause, not on every press
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().padding(bottom = 36.dp), contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.widthIn(max = 820.dp).fillMaxWidth(0.8f).clip(Rnd(22.dp)).background(Color(0xE6101418)).border(1.dp, C.Line, Rnd(22.dp))
                .padding(horizontal = 22.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(tr("Pomak titla") + " · " + name, 14.sp, C.Soft, FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    T("◀ ▶ 0,5 s", 12.sp, C.Muted)  // i18n-ignore
                }
                // the value: ◀ ▶ change it by 0.5 s; holding goes faster
                Focusable(onClick = {}, shape = Rnd(14.dp), normal = C.Card, focused = Silver.Focus, zoom = 1f, focusRequester = fr,
                    modifier = Modifier.fillMaxWidth().height(64.dp).onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val rep = e.nativeKeyEvent.repeatCount
                        val stepMs = when { rep > 24 -> 2000L; rep > 8 -> 1000L; else -> 500L }
                        when (e.key) { Key.DirectionLeft -> { add(-stepMs); true }; Key.DirectionRight -> { add(stepMs); true }; else -> false }
                    }) { _ ->
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        T((if (off > 0) "+" else "") + String.format(java.util.Locale.US, "%.1f s", off / 1000.0).replace('.', ','), 26.sp, C.Text, FontWeight.ExtraBold)  // i18n-ignore
                        T(if (off > 0) trf("titl je kasnio %s s", String.format(java.util.Locale.US, "%.1f", off / 1000.0)) else if (off < 0) trf("titl je žurio %s s", String.format(java.util.Locale.US, "%.1f", -off / 1000.0)) else tr("bez pomaka"), 12.sp, C.Muted)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf(-10_000L to "−10 s", -5_000L to "−5 s", -1_000L to "−1 s", 1_000L to "+1 s", 5_000L to "+5 s", 10_000L to "+10 s").forEach { (d, l) ->  // i18n-ignore
                        Button(l, null) { add(d) }
                    }
                    Spacer(Modifier.weight(1f))
                    Button("SYNC", R.drawable.lc_check, primary = true) { onSync(off) }  // i18n-ignore
                    Button("Poništi", R.drawable.lc_rotate_ccw) { off = 0; onReset() }
                }
            }
        }
    }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); fr.tryFocus() }
}


/** owner 29.12.: surround gets the speaker, stereo/mono the headphones */
fun audioIcon(label: String): Int = if (label.contains("5.1") || label.contains("7.1") || label.contains("Atmos", true)) R.drawable.lc_volume else R.drawable.lc_headphones  // i18n-ignore


/** owner 30.12.2026: Dolby drawn — box → TV / speaker; on: the Dolby sound goes through as it is, off: the box turns it into normal sound */
@Composable
internal fun NdDolbyDrawing(on: Boolean) {
    val g = Color(0xFF34B27B); val dim = Color(0x66FFFFFF)
    @Composable fun box(t: String, s: String) = Column(Modifier.width(118.dp).clip(Rnd(10.dp)).background(Color(0x59000000)).border(1.dp, Color(0x40FFFFFF), Rnd(10.dp)).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) { T(t, 13.sp, Color.White, FontWeight.SemiBold, maxLines = 1); T(s, 11.sp, Color(0xAAFFFFFF), maxLines = 1) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            box(tr("Film"), "Dolby 5.1")  // i18n-ignore
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val tag = if (on) DOLBY_TAG else PCM_TAG
                T(tag, 11.sp, if (on) g else dim, FontWeight.SemiBold)
                Box(Modifier.width(56.dp).height(3.dp).clip(Rnd(2.dp)).background(if (on) g else dim))
            }
            box(tr("TV / zvučnik"), if (on) tr("dekodira sam") else tr("dobija stereo"))
        }
        T(if (on) tr("Uključeno: puni zvuk ide do zvučnika. Treba TV ili zvučnik koji zna Dolby.") else tr("Isključeno: kutija pretvara zvuk u običan stereo. Radi svuda."), 13.sp, Color(0xCCFFFFFF), maxLines = 3)
    }
}

/** owner 30.12.2026: the sound shift drawn — a picture strip and a sound strip; the sound strip moves by the shift */
@Composable
internal fun NdDelayDrawing(ms: Int) {
    val px = (ms.coerceIn(-1000, 1000) / 1000f * 60f)
    Column(Modifier.width(300.dp).clip(Rnd(10.dp)).background(Color(0x59000000)).border(1.dp, Color(0x26FFFFFF), Rnd(10.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T(tr("Slika"), 12.sp, Color(0xAAFFFFFF), modifier = Modifier.width(54.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { repeat(8) { Box(Modifier.size(22.dp, 16.dp).clip(Rnd(3.dp)).background(Color(0x5966A3FF))) } }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            T(tr("Zvuk"), 12.sp, Color(0xAAFFFFFF), modifier = Modifier.width(54.dp))
            Box(Modifier.width(200.dp).height(16.dp)) {
                Row(Modifier.offset(x = px.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    repeat(8) { i -> Box(Modifier.size(22.dp, (6 + (i * 5) % 11).dp).align(Alignment.CenterVertically).clip(Rnd(2.dp)).background(Color(0xCC34B27B))) } }
            }
        }
        T(when { ms == 0 -> tr("Zvuk i slika idu zajedno."); ms > 0 -> trf("Zvuk ide %s kasnije.", AudioDelay.label(ms)); else -> trf("Zvuk ide %s ranije.", AudioDelay.label(-ms)) }, 13.sp, Color.White)
    }
}

private const val DOLBY_TAG = "Dolby"  // i18n-ignore
private const val PCM_TAG = "PCM 2.0"  // i18n-ignore
private const val DOLBY_ID = "dolby"  // i18n-ignore
