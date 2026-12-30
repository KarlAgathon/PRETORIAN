package com.pretorian.tv

import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* Shared pieces of the redesigned movie / series views and the player (spec 03 + 04):
 * exactly four icons — Subtitles, Audio, Playback, Picture — each opening one floating menu UPWARD. */

const val MI_SUBS = "subs"
const val MI_AUDIO = "audio"
const val MI_PLAYBACK = "playback"
const val MI_PICTURE = "picture"

/** Picture formats of films and series (approved: exactly these five), mapped to the player's resize modes. */
val PICTURE_MODES = listOf(0 to "Zadano", 6 to "Prilagodi", 5 to "Popuni", 4 to "Rastegni", 1 to "4:3")
val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
val SLEEP_MIN = listOf(0, 15, 30, 60, 90)

fun speedLabel(s: Float): String = (if (s == 1f) "1" else s.toString().trimEnd('0').trimEnd('.')) + "×"  // i18n-ignore

/** One of the four icons: a glass circle with the label under it; [menu] is its floating menu (shown while [open]). */
@Composable
fun MediaIcon(icon: Int, label: String, open: Boolean, fr: FocusRequester? = null, active: Boolean = false, onClick: () -> Unit, menu: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Focusable(onClick = onClick, focusRequester = fr, shape = androidx.compose.foundation.shape.CircleShape, normal = Color(0x8C142036),
            focused = Dawn.pill, borderColor = Color(0x29FFFFFF), zoom = 1.06f, modifier = Modifier.size(54.dp)) { _ ->
            Box(Modifier.align(Alignment.Center)) { Ico(icon, 24.dp, Color.White) }
            if (active) Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp).size(8.dp).clip(Pill).background(Color.White))
        }
        T(label, 12.sp, Silver.TextSoft)
        if (open) CompositionLocalProvider(LocalUpward provides true) { menu() }
    }
}

/** A small heading inside a floating menu. */
@Composable
fun MenuHead(t: String) {
    T(t, rotFont(.62f), Silver.TextSoft, FontWeight.SemiBold, modifier = Modifier.arcItem(dot = false).padding(start = ARC_ROW_START, top = 4.dp))
}

/** A row of a floating menu: the focus is the pill, the active choice has a ✓. OK applies at once (no Save / Cancel). */
@Composable
fun MenuRow(label: String, on: Boolean = false, sub: String? = null, fr: FocusRequester? = null, onClick: () -> Unit) {
    Focusable(onClick = onClick, focusRequester = fr, shape = Rnd(if (Nd.on) 10.dp else 3.dp), normal = Color.Transparent, focused = if (Nd.on) Nd.GlassFill else Color.Transparent, focusBorderColor = if (Nd.on) Nd.GlassBorder else Color.White, zoom = 1f,
        modifier = Modifier.arcItem().fillMaxWidth().heightIn(min = rotRowH())) { f ->
        Row(Modifier.fillMaxWidth().fillMaxHeight().padding(start = ARC_ROW_START, end = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                T(label, rotFont(), Color.White, if (f) FontWeight.Bold else if (on) FontWeight.SemiBold else FontWeight.Normal)
                if (sub != null) T(sub, rotFont(.66f), Silver.TextSoft)
            }
            if (on) Ico(R.drawable.lc_check, 22.dp, Color.White)
        }
    }
}

/** Playback menu of films and series (owner 30.11.): the shared rotor — Start over · SPEED · (series) · SLEEP TIMER as labels
 *  on the arc; on the right what the focused choice does. OK applies at once. */
@Composable
fun PlaybackMenu(
    speed: Float, onSpeed: (Float) -> Unit, onStartOver: (() -> Unit)?, startOverLabel: String = "Pusti od početka",
    series: Boolean = false, remainMs: Long? = null, only: String? = null, onDismiss: () -> Unit,
) {
    val hm = androidx.compose.runtime.remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.GERMANY) }  // i18n-ignore
    fun at(ms: Long) = hm.format(java.util.Date(System.currentTimeMillis() + ms))
    val left = if (Sleep.until > 0) ((Sleep.until - System.currentTimeMillis()) / 60_000 + 1).toInt() else 0
    val auto = Prefs.bool("next_ep", true)
    val skip = Prefs.long("skip_intro", 0).toInt() != 2
    val items = buildList {
        // owner 30.12.2026 (approved mockup speed_idea): no "start over" here in NEW DAWN (it is on the film page),
        // every speed says what it means, every timer the clock time it stops at
        if (onStartOver != null && !Nd.on) add(RotorItem("start", tr(startOverLabel), R.drawable.lc_rotate_ccw))
        if (only != "sleep") add(RotorItem("h:speed", tr("Brzina").uppercase()))  // i18n-ignore
        if (only != "sleep") SPEEDS.forEach { sp -> add(RotorItem("sp:$sp", speedLabel(sp), if (Nd.on) R.drawable.lc_gauge2 else null, check = if (speed == sp) true else null,  // i18n-ignore
            value = if (Nd.on) tr(speedWord(sp)) else null)) }
        if (series && only == null) {
            add(RotorItem("h:series", tr("Serije").uppercase()))
            add(RotorItem("auto", tr("Automatski sljedeća epizoda"), if (Nd.on) R.drawable.lc_play else null, check = auto))
            add(RotorItem("skip", tr("Preskoči uvod"), if (Nd.on) R.drawable.lc_rotate_cw else null, check = skip))
        }
        if (only != "speed") add(RotorItem("h:sleep", tr("Tajmer za spavanje").uppercase()))  // i18n-ignore
        if (only != "speed") SLEEP_MIN.forEach { m ->  // i18n-ignore
            add(RotorItem("sl:$m", if (m == 0) tr("Isključen") else if (Nd.on) trf("Za %s min", m) else trf("%s min", m), if (Nd.on) sleepIcon(m) else null,
                check = if (m == 0 && Sleep.until <= 0) true else null, value = if (Nd.on && m > 0) at(m * 60_000L) else null))
            if (m == 0 && Nd.on && remainMs != null && remainMs > 60_000L)
                add(RotorItem("sl:end", tr(if (series) "Kad epizoda završi" else "Kad film završi"), R.drawable.lc_flag, value = at((remainMs / speed).toLong())))
        }
    }
    RotorSheet(onDismiss, bg = R.drawable.nd_bg_set_vhs) {
        androidx.compose.runtime.CompositionLocalProvider(LocalNdCaps provides Nd.on, LocalNdTop provides Nd.on) {
        Rotor(items, if (only == "sleep") (items.firstOrNull { it.check == true }?.id ?: "sl:0") else "sp:$speed", onSelect = {}, rowsWidth = if (Nd.on) .40f else .38f,  // i18n-ignore
            title = when (only) { "sleep" -> tr("Tajmer"); "speed" -> tr("Brzina"); else -> tr("Reprodukcija") },  // i18n-ignore
            onActivate = { a ->
                when {
                    a.id == "start" -> onStartOver?.invoke()
                    a.id.startsWith("sp:") -> onSpeed(a.id.removePrefix("sp:").toFloat())
                    a.id == "auto" -> { Prefs.put("next_ep", !auto); onDismiss() }
                    a.id == "skip" -> { Prefs.put("skip_intro", if (skip) 2L else 0L); onDismiss() }
                    a.id == "sl:end" -> { Sleep.until = System.currentTimeMillis() + ((remainMs ?: 0L) / speed).toLong(); onDismiss() }
                    a.id.startsWith("sl:") -> { val m = a.id.removePrefix("sl:").toInt(); Sleep.until = if (m == 0) 0 else System.currentTimeMillis() + m * 60_000L; onDismiss() }
                }
            },
        ) { a ->
            val (ic, head, body) = when {
                a.id == "start" -> Triple(R.drawable.lc_rotate_ccw, a.label, tr("Pušta naslov ispočetka, od prve sekunde."))
                a.id.startsWith("sp") -> Triple(R.drawable.lc_gauge2, tr("Brzina") + " " + (a.id.removePrefix("sp:").toFloatOrNull()?.let { speedLabel(it) } ?: ""),
                    tr("Ubrzava ili usporava reprodukciju. 1× je normalna brzina; zvuk zadržava visinu glasa."))
                a.id == "h:series" || a.id == "auto" || a.id == "skip" -> Triple(R.drawable.lc_play, a.label,
                    tr(if (a.id == "skip") "Kad epizoda ima označen uvod, preskače ga sama." else "Kad epizoda završi, sljedeća kreće sama."))
                else -> { val m = a.id.removePrefix("sl:").toIntOrNull() ?: 0
                    Triple(sleepIcon(m), if (m == 0) tr("Tajmer isključen") else trf("Zaustavi za %s min", m),
                        (if (left > 0) trf("Sada se zaustavlja za %s min.", left) + " " else "") + tr(when (m) {
                            0 -> "Film ili serija igra do kraja, ništa se ne gasi samo."
                            15 -> "Kratko: za kraj epizode prije spavanja."
                            30 -> "Pola sata: jedna epizoda serije."
                            60 -> "Sat vremena: dvije epizode ili pola filma."
                            else -> "Sat i po: otprilike cijeli film."
                        })) }
            }
            val sp = a.id.removePrefix("sp:").toFloatOrNull()
            val sl = a.id.removePrefix("sl:").toIntOrNull()?.takeIf { a.id.startsWith("sl:") }
            if (Nd.on && sp != null) {
                // owner 30.12.2026: a speedometer and what the speed does to the rest of the film
                val lines = remainMs?.takeIf { it > 60_000L }?.let { r -> listOf(
                    tr("Ostalo") + ": " + trf("%s min", (r / 60_000).toInt()) + " → " + trf("%s min", (r / sp / 60_000).toInt()),
                    tr("Završava u") + ": " + at((r / sp).toLong()) + (if (sp != 1f) " · " + trf("umjesto %s", at(r)) else "")) } ?: emptyList()
                RotorInfo(R.drawable.lc_gauge2, speedLabel(sp) + " · " + tr(speedWord(sp)), tr(speedLine(sp)), null) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { NdSpeedDial(sp); lines.forEach { T(it, 15.sp, Color.White) } } }
            } else if (Nd.on && a.id == "sl:end") RotorInfo(R.drawable.lc_flag, a.label, trf("Zaustavlja se kad završi, u %s.", a.value ?: ""), null)
            else MenuExplain(if (sp != null && Nd.on) speedIcon(sp) else ic, head, body, active = a.check == true,
                art = if (sp != null && Nd.on) ({ SpeedScale(sp) }) else if (sl != null && Nd.on) ({ SleepClock(sl) }) else null)
        }
        }
    }
}

/** owner 30.12.2026: what a speed means, in one word and one line */
fun speedWord(sp: Float): String = when { sp < 1f -> "Sporije"; sp == 1f -> "Normalno"; sp <= 1.25f -> "Malo brže"; sp < 2f -> "Brže"; else -> "Duplo" }
fun speedLine(sp: Float): String = when { sp < 1f -> "Film ide sporije, a glas zadržava normalnu visinu."; sp == 1f -> "Normalna brzina, kako je film snimljen."
    else -> "Film ide brže, a glas zadržava normalnu visinu." }

/** a half-circle speedometer from 0,75× to 2× with a needle and a green arc up to the chosen speed */
@Composable
internal fun NdSpeedDial(sp: Float) {
    androidx.compose.foundation.Canvas(Modifier.size(240.dp, 130.dp)) {
        val r = size.width * .40f; val c = androidx.compose.ui.geometry.Offset(size.width / 2, size.height * .92f)
        val tl = androidx.compose.ui.geometry.Offset(c.x - r, c.y - r); val sz = androidx.compose.ui.geometry.Size(r * 2, r * 2)
        val st = androidx.compose.ui.graphics.drawscope.Stroke(width = 14f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawArc(Color(0x33FFFFFF), 180f, 180f, false, tl, sz, style = st)
        val f = ((sp - .75f) / 1.25f).coerceIn(0f, 1f)
        drawArc(Color(0xFF34B27B), 180f, 180f * f, false, tl, sz, style = st)
        val a = Math.toRadians((180.0 + 180.0 * f))
        drawLine(Color.White, c, androidx.compose.ui.geometry.Offset(c.x + (r * .78f * Math.cos(a)).toFloat(), c.y + (r * .78f * Math.sin(a)).toFloat()), 8f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawCircle(Color.White, 12f, c)
    }
}

/** owner 29.12.: slower / normal / faster at a glance */
fun speedIcon(sp: Float): Int = when { sp < 1f -> R.drawable.lc_chevrons_down; sp == 1f -> R.drawable.lc_play; sp >= 2f -> R.drawable.lc_gauge2; else -> R.drawable.lc_chevrons_up }

/** owner 30.12.: modern, clearer sleep icons */
fun sleepIcon(m: Int): Int = when (m) { 0 -> R.drawable.lc_timer_off; 15 -> R.drawable.lc_timer; 30 -> R.drawable.lc_hourglass; 60 -> R.drawable.lc_moon; else -> R.drawable.lc_bed }

/** a ring that fills with the chosen time (of 90 min) and the clock time when playback stops */
@Composable
internal fun SleepClock(m: Int) {
    val end = androidx.compose.runtime.remember(m) { if (m == 0) null else java.text.SimpleDateFormat("HH:mm", java.util.Locale.GERMANY).format(java.util.Date(System.currentTimeMillis() + m * 60_000L)) }  // i18n-ignore
    Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val st = androidx.compose.ui.graphics.drawscope.Stroke(10.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawArc(Color.White.copy(alpha = .15f), 0f, 360f, false, style = st)
            if (m > 0) drawArc(Color.White, -90f, 360f * m / 90f, false, style = st)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Ico(sleepIcon(m), 34.dp, Color.White)
            T(if (end == null) tr("Isključen") else trf("do %s", end), 18.sp, Color.White, FontWeight.Bold)
        }
    }
}

/** a small scale of the five speeds with the focused one lit */
@Composable
private fun SpeedScale(sp: Float) {
    androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp), verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
        SPEEDS.forEachIndexed { i, s ->
            androidx.compose.foundation.layout.Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                androidx.compose.foundation.layout.Box(Modifier.width(if (Nd.on) 52.dp else 34.dp).height(((14 + i * 9) * (if (Nd.on) 1.5f else 1f)).dp).clip(Rnd(4.dp))
                    .background(if (s <= sp) Color.White else Color.White.copy(alpha = .18f)))
                androidx.compose.foundation.layout.Spacer(Modifier.height(4.dp))
                T(speedLabel(s), if (Nd.on) 15.sp else 12.sp, if (s == sp) Color.White else Color.White.copy(alpha = .55f))
            }
        }
    }
}

/** The right-hand explanation of a menu choice: an outline icon, its name, what it does; "Aktivno" only for the applied one. */
@Composable
fun MenuExplain(icon: Int?, head: String, body: String, active: Boolean = false, art: (@Composable () -> Unit)? = null) {
    if (Nd.on) {
        // owner 30.12.: the explanation stands on the right side, in the middle of the height, a little away from the edge
        Box(Modifier.fillMaxSize().padding(end = 12.dp), contentAlignment = Alignment.TopEnd) {
            Column(Modifier.fillMaxWidth(.82f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { if (art != null) art() else if (icon != null) Ico(icon, 72.dp, Color.White) }
                NdCutText(head, 21f, Color.White, FontWeight.Bold)
                T(body, 14.sp, Color(0xFFDDE1E6), maxLines = 7)
                if (active) Row(verticalAlignment = Alignment.CenterVertically) { Ico(R.drawable.lc_circle_check, 18.dp, Color.White); androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp)); T(tr("Aktivno"), 15.sp, Color.White, FontWeight.SemiBold) }
            }
        }
        return
    }
    Column(Modifier.fillMaxWidth(.86f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
        if (art != null) art() else if (icon != null) Ico(icon, 56.dp, Color.White)
        T(head, rotFont(1.25f), Color.White, FontWeight.SemiBold, maxLines = 2)
        T(body, rotFont(.78f), Color(0xFFDDE1E6), maxLines = 7)
        if (active) T(tr("Aktivno"), rotFont(.62f), Color.White, FontWeight.SemiBold)
    }
}

/** Picture (owner 30.11. sketch): the shared rotor on the left; on the right a small drawing of how the picture sits on the
 *  screen in the focused mode, its name and one or two sentences. */
@Composable
fun PictureMenu(current: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    RotorSheet(onDismiss, bg = R.drawable.nd_bg_set_tablet) {
        androidx.compose.runtime.CompositionLocalProvider(LocalNdCaps provides Nd.on, LocalNdTop provides Nd.on) {
        // owner 30.12.2026 (approved mockup pic_idea): every mode says in two words what it does; on the right the
        // way it looks now next to the way it will look
        Rotor(listOf(RotorItem("h:pic", tr("Slika"))).takeIf { Nd.on }.orEmpty() + PICTURE_MODES.map { (i, label) -> RotorItem("p:$i", tr(label), if (Nd.on) pictureIcon(i) else null, check = if (current == i) true else null,
                value = if (Nd.on) tr(PICTURE_WORD[i] ?: "") else null) },
            "p:$current", onSelect = {}, rowsWidth = .36f, title = tr("Slika"),
            onActivate = { a -> onPick(a.id.removePrefix("p:").toInt()) },
        ) { a ->
            val m = a.id.removePrefix("p:").toIntOrNull() ?: current
            if (Nd.on) RotorInfo(R.drawable.lc_rectangle_horizontal, a.label + " · " + tr(PICTURE_WORD[m] ?: ""), tr(PICTURE_DESC[m] ?: ""), null) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { PictureDrawing(current); T(tr(PICTURE_MODES.firstOrNull { it.first == current }?.second ?: "").uppercase(), 13.sp, Color(0xCCFFFFFF), modifier = Modifier.padding(top = 6.dp)) }
                    T("→", 22.sp, Color.White)  // i18n-ignore
                    Column(Modifier.weight(1f)) { PictureDrawing(m); T(a.label.uppercase(), 13.sp, Color.White, FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp)) }
                }
            }
            else MenuExplain(null, a.label, tr(PICTURE_DESC[m] ?: ""), active = m == current, art = { PictureModeArt(m) })
        }
        }
    }
}

/** owner 30.12.2026: the two words beside each picture mode */
val PICTURE_WORD = mapOf(0 to "Kako šalje", 6 to "Cijela slika", 5 to "Bez traka", 4 to "Razvučeno", 1 to "Stari format")

val PICTURE_DESC = mapOf(
    0 to "Slika onako kako je šalje izvor.",
    6 to "Cijela slika na ekranu; gore/dolje ili sa strane mogu ostati crne trake.",
    5 to "Slika popunjava cijeli ekran, bez crnih traka. Rubovi slike mogu biti malo odrezani.",
    4 to "Slika se razvlači preko cijelog ekrana; likovi mogu izgledati širi ili uži.",
    1 to "Stari format 4:3 u sredini ekrana, crne trake sa strane.",
)

/** A small drawing: the TV screen (solid frame) and where the picture lies in it (filled) for the mode. */
@Composable
fun PictureModeArt(mode: Int) {
    androidx.compose.foundation.Canvas(Modifier.width(260.dp).height(160.dp)) {
        val sw = size.width * .78f; val sh = sw * 9f / 16f
        val sx = (size.width - sw) / 2; val sy = (size.height - sh) / 2
        val pic = Color(0x8C5A7FC8)
        val (pw, ph) = when (mode) {
            6 -> sw * .82f to sh                      // fit: bars at the sides
            5 -> sw * 1.12f to sh * 1.12f             // fill: crosses the edges
            4 -> sw to sh                             // stretch: exactly the screen
            1 -> sh * 4f / 3f to sh                   // 4:3
            else -> sw * .94f to sh * .94f            // default
        }
        drawRect(pic, androidx.compose.ui.geometry.Offset(sx + (sw - pw) / 2, sy + (sh - ph) / 2), androidx.compose.ui.geometry.Size(pw, ph))
        drawRect(Color.White, androidx.compose.ui.geometry.Offset(sx, sy), androidx.compose.ui.geometry.Size(sw, sh),
            style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
    }
}

/** Short subtitle language name for the online versions: "Eng ver.1", "Deu ver.1", "Bos ver.1" … */
fun subShort(code: String): String = when (code.lowercase()) {
    "en" -> "Eng"; "de" -> "Deu"; "bs" -> "Bos"; "hr" -> "Hrv"; "sr" -> "Srp"; "sl" -> "Slv"; "mk" -> "Mkd"; "bg" -> "Bul"
    "ro" -> "Ron"; "tr" -> "Tur"; "it" -> "Ita"; "ar" -> "Ara"; "ru" -> "Rus"; "fr" -> "Fra"; "es" -> "Spa"; "nl" -> "Nld"; "pl" -> "Pol"; "hu" -> "Hun"
    else -> code.replaceFirstChar { it.uppercase() }
}  // i18n-ignore


/** owner 29.12.: one icon per picture mode, so the list says what each one does */
fun pictureIcon(mode: Int): Int = when (mode) {
    0 -> R.drawable.lc_monitor              // default
    6 -> R.drawable.lc_rectangle_horizontal // fit: whole picture, bars if needed
    5 -> R.drawable.lc_maximize             // fill: no bars, edges cut
    4 -> R.drawable.lc_move_vertical        // stretch
    else -> R.drawable.lc_square            // 4:3
}

/** right side of the Picture menu: a small TV with how the picture will sit in it, and one plain sentence */
@androidx.compose.runtime.Composable
fun PictureModeSide(mode: Int) {
    // owner 29.12.: the drawing at the right edge, the sentence right under it in the same width
    androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize(), horizontalAlignment = androidx.compose.ui.Alignment.End,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Top) {
    // owner 29.12.: smaller, inside the height of the list on the left; text never cut
    androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxWidth(.66f)) {
        PictureDrawing(mode)
        androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(10.dp))
        T(tr(when (mode) {
            0 -> "Kako šalje kanal."
            6 -> "Cijela slika se vidi, gore i dolje mogu biti crne trake."
            5 -> "Bez crnih traka, rubovi slike se malo odsijeku."
            4 -> "Slika se razvuče preko cijelog ekrana, ljudi mogu izgledati širi."
            else -> "Stari format 4:3, sa crnim trakama lijevo i desno."
        }), 16.sp, androidx.compose.ui.graphics.Color.White, maxLines = 3)
        androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(6.dp))
        T(tr("Slika se već mijenja dok biraš · OK zadrži · Nazad vrati"), 13.sp, androidx.compose.ui.graphics.Color.White.copy(alpha = .7f), maxLines = 2)
    }
    }
}

/** owner 29.12.: a dark picture with a white outline and a sign for what the mode does (live player and films alike) */
@Composable
fun PictureDrawing(mode: Int) {
        androidx.compose.foundation.layout.BoxWithConstraints(androidx.compose.ui.Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            .clip(Rnd(10.dp)).background(androidx.compose.ui.graphics.Color.Black).border(1.dp, androidx.compose.ui.graphics.Color.White.copy(alpha = .5f), Rnd(10.dp)),
            contentAlignment = androidx.compose.ui.Alignment.Center) {
            // the "film": a 2.35:1 picture for fit/fill/stretch, 4:3 for 4:3
            // a dark picture with a white outline and an arrow sign for what the mode does (not a bright block)
            val pic = androidx.compose.ui.graphics.Brush.linearGradient(listOf(androidx.compose.ui.graphics.Color(0xFF2A3140), androidx.compose.ui.graphics.Color(0xFF3B4456)))
            val m = when (mode) {
                6, 0 -> androidx.compose.ui.Modifier.fillMaxWidth().aspectRatio(2.35f)
                5 -> androidx.compose.ui.Modifier.fillMaxSize()
                4 -> androidx.compose.ui.Modifier.fillMaxSize()
                else -> androidx.compose.ui.Modifier.fillMaxHeight().aspectRatio(4f / 3f)
            }
            androidx.compose.foundation.layout.Box(m.background(pic).border(1.5.dp, androidx.compose.ui.graphics.Color.White.copy(alpha = .8f)), contentAlignment = androidx.compose.ui.Alignment.Center) {
                androidx.compose.foundation.layout.Box(if (mode == 4) androidx.compose.ui.Modifier.rotate(90f) else androidx.compose.ui.Modifier) {
                    Ico(when (mode) { 5 -> R.drawable.lc_maximize; 4 -> R.drawable.lc_move_vertical; 1 -> R.drawable.lc_square; 6 -> R.drawable.lc_rectangle_horizontal; else -> R.drawable.lc_monitor },
                        32.dp, androidx.compose.ui.graphics.Color.White) }
            }
            if (mode == 5) T(tr("rubovi se odsijeku"), 13.sp, androidx.compose.ui.graphics.Color.White, modifier = androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(6.dp))
        }
}

/** owner 30.12.: the same name and sentence for a sleep time in the film menu and in the live player */
fun sleepText(m: Int, left: Int): Pair<String, String> =
    (if (m == 0) tr("Tajmer isključen") else trf("Zaustavi za %s min", m)) to
        ((if (left > 0) trf("Sada se zaustavlja za %s min.", left) + " " else "") + tr(when (m) {
            0 -> "Film ili serija igra do kraja, ništa se ne gasi samo."
            15 -> "Kratko: za kraj epizode prije spavanja."
            30 -> "Pola sata: jedna epizoda serije."
            60 -> "Sat vremena: dvije epizode ili pola filma."
            else -> "Sat i po: otprilike cijeli film."
        }))
