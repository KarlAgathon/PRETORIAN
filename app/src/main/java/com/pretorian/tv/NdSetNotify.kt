package com.pretorian.tv

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * NEW DAWN Settings › Obavještenja i podsjetnici (approved set_notify): PODSJETNICI · OBAVJEŠTENJA. Only the existing
 * options; sport is never shown in the bell (it has its own menu), so no sport switch here.
 */

@Composable
fun NdNotifyPreview() {
    @Suppress("UNUSED_VARIABLE") val rr = Reminders.rev
    val up = Reminders.all().filter { it.start > System.currentTimeMillis() }.sortedBy { it.start }
    NdCard(tr("Podsjetnici")) {
        if (up.isEmpty()) NdEmpty(tr("Nema podsjetnika. U TV vodiču ili Sportu: OK na emisiji › Podsjeti me."))
        up.take(4).forEach { r -> NdKv(r.title, ndWhen(r.start)) }
    }
    NdCard(tr("Obavještenja")) {
        NdKv(tr("Obavještenja"), tr(if (Notes.master) "Uključeno" else "Isključeno"), tag = if (Notes.master) Nd.Green else Nd.Dim)
        NdKv(tr("Vrijeme bez ometanja"), if (Quiet.on) "${Quiet.from}:00 – ${Quiet.to}:00" else tr("Isključeno"))  // i18n-ignore
    }
}

@Composable
fun NdNotifyTab(tab: Int, ctl: NdSetCtl) {
    var rev by remember { mutableIntStateOf(0) }
    if (tab == 0) NdRemTab(ctl, rev) { rev++ } else NdNotesTab(rev) { rev++ }
}

/** "DANAS 20:45" red, "SUTRA 21:00" yellow, a later date green */
@Composable
private fun NdRemWhen(t: Long) {
    val d = ndDaysBetween(System.currentTimeMillis(), t)
    val hm = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(t))  // i18n-ignore
    when (d) {
        0 -> NdTag(trf("danas %s", hm).uppercase(), Nd.Red)
        1 -> NdTag(trf("sutra %s", hm).uppercase(), Nd.Yellow)
        else -> NdTag(java.text.SimpleDateFormat("dd.MM. HH:mm", java.util.Locale.getDefault()).format(java.util.Date(t)), Nd.Green)  // i18n-ignore
    }
}

private fun inStr(t: Long): String {
    val m = (t - System.currentTimeMillis()) / 60_000L
    return when { m < 0 -> tr("počelo"); m < 60 -> trf("za %s min", m); m < 48 * 60 -> trf("za %s h", m / 60); else -> trf("za %s dana", m / 1440) }
}

@Composable
private fun NdRemTab(ctl: NdSetCtl, rev: Int, changed: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val r0 = rev
    @Suppress("UNUSED_VARIABLE") val rr = Reminders.rev
    var menu by remember { mutableStateOf<Reminder?>(null) }
    var pick by remember { mutableStateOf<String?>(null) }
    val now = System.currentTimeMillis()
    val all = remember(rev, Reminders.rev) { Reminders.all().sortedBy { it.start } }
    val up = all.filter { it.start > now - 3600_000L }
    val past = all.filter { it.start <= now - 3600_000L }
    NdCardRow {
        NdCard(tr("Moji podsjetnici · OK otvori · drži OK ukloni"), Modifier.weight(1.3f), pad = 10.dp) {
            if (up.isEmpty()) NdEmpty(tr("Nema podsjetnika. U TV vodiču ili Sportu: OK na emisiji › Podsjeti me."))
            up.forEach { r ->
                NdRow(r.title + (r.channelName?.let { " · $it" } ?: ""), height = 44.dp, lead = { NdRemWhen(r.start) }, value = inStr(r.start),  // i18n-ignore
                    onLong = { Reminders.remove(r.id); changed(); Nd.say(tr("Podsjetnik uklonjen")) { Reminders.add(r); changed() } }) { menu = r }
            }
            if (past.isNotEmpty()) NdBtn(trf("Obriši prošle (%s)", past.size), R.drawable.lc_trash_2) { past.forEach { Reminders.remove(it.id) }; changed() }
        }
        NdCard(tr("Kako podsjeća"), Modifier.weight(1f), pad = 10.dp) {
            T(tr("Podsjeti me").uppercase(), 12.sp, Nd.Dim, FontWeight.SemiBold, modifier = Modifier.padding(start = 14.dp))
            val offs = listOf(60 to "1 h prije", 30 to "30 min prije", 15 to "15 min prije", 5 to "5 min prije", 0 to "Na početku")
            val cur = Reminders.offsets()
            offs.forEach { (m, l) -> NdSwitch(tr(l), m in cur) { on -> Reminders.setOffsets((if (on) cur + m else cur - m).distinct()); changed() } }
            NdPick(tr("Šta da uradi"), tr(listOf("Prikaži obavijest", "Prebaci na kanal sam")[Reminders.action.coerceIn(0, 1)])) { pick = "act" }
            NdPick(tr("Obavještenje stoji"), "${Reminders.popupSec} s") { pick = "sec" }  // i18n-ignore
            NdSwitch(tr("Zvuk"), Prefs.bool("rem_sound", true)) { Prefs.put("rem_sound", it); changed() }
            NdPick(tr("Kad je aplikacija zatvorena"), tr(if (Reminders.wake) "Otvori aplikaciju" else "Ništa")) { pick = "wake" }
            NdPick(tr("Stari podsjetnici"), tr(listOf("Obriši nakon 1 dan", "Obriši nakon 7 dana", "Obriši odmah")[listOf(24, 168, 1).indexOf(Prefs.str("rem_keep", "24").toIntOrNull() ?: 24).coerceAtLeast(0)])) { pick = "keep" }
        }
    }
    when (pick) {
        "act" -> NdChoice(tr("Šta da uradi"), listOf("Prikaži obavijest", "Prebaci na kanal sam"), Reminders.action, { pick = null }) { Reminders.action = it; pick = null; changed() }
        "sec" -> NdChoice(tr("Obavještenje stoji"), listOf("10 s", "20 s", "30 s"), listOf(10, 20, 30).indexOf(Reminders.popupSec), { pick = null }) { Reminders.popupSec = listOf(10, 20, 30)[it]; pick = null; changed() }  // i18n-ignore
        "wake" -> NdChoice(tr("Kad je aplikacija zatvorena"), listOf("Otvori aplikaciju", "Ništa"), if (Reminders.wake) 0 else 1, { pick = null }) { Reminders.wake = it == 0; pick = null; changed() }
        "keep" -> NdChoice(tr("Stari podsjetnici"), listOf("Obriši nakon 1 dan", "Obriši nakon 7 dana", "Obriši odmah"),
            listOf(24, 168, 1).indexOf(Prefs.str("rem_keep", "24").toIntOrNull() ?: 24).coerceAtLeast(0), { pick = null }) { Prefs.put("rem_keep", listOf(24, 168, 1)[it].toString()); pick = null; changed() }
    }
    menu?.let { r ->
        NdActionMenu(r.title, listOfNotNull(
            if (r.channelUrl != null) NdAction(R.drawable.lc_play, tr("Gledaj kanal sada")) { playReminder(ctl.nav, r) } else null,
            NdAction(R.drawable.lc_arrow_up, tr("Pomjeri 5 min ranije")) { Reminders.remove(r.id); Reminders.add(r.copy(start = r.start - 5 * 60_000L)); changed() },
            NdAction(R.drawable.lc_arrow_down, tr("Pomjeri 5 min kasnije")) { Reminders.remove(r.id); Reminders.add(r.copy(start = r.start + 5 * 60_000L)); changed() },
            NdAction(R.drawable.lc_trash_2, tr("Ukloni")) { Reminders.remove(r.id); changed() },
        ), focus = 0) { menu = null }
    }
}

@Composable
private fun NdNotesTab(rev: Int, changed: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val r0 = rev
    var pick by remember { mutableStateOf<String?>(null) }
    val hours = (0..23).map { "$it:00" }  // i18n-ignore
    NdCardRow {
        NdCard(tr("Obavještenja (zvono)"), Modifier.weight(1.2f), pad = 10.dp) {
            NdSwitch(tr("Obavještenja"), Notes.master, tr("Glavni prekidač · tvoji izbori ispod ostaju sačuvani")) { Prefs.put("notes_master", it); changed() }
            Notes.KINDS.filter { it.first != "sport" }.forEach { (k, t) -> NdSwitch(tr(t), Prefs.bool("note_$k", true)) { Prefs.put("note_$k", it); changed() } }
        }
        NdCard(tr("Tiho"), Modifier.weight(1f), pad = 10.dp) {
            NdSwitch(tr("Vrijeme bez ometanja"), Quiet.on, tr("Zvonce ih i dalje bilježi")) { Prefs.put("quiet_on", it); changed() }
            if (Quiet.on) {
                NdPick(tr("Od"), hours[Quiet.from.coerceIn(0, 23)]) { pick = "from" }
                NdPick(tr("Do"), hours[Quiet.to.coerceIn(0, 23)]) { pick = "to" }
            }
            T(tr("Sport ide u svoj meni, nikad u zvono."), 12.sp, Nd.Dim, modifier = Modifier.padding(start = 14.dp, top = 6.dp))
        }
    }
    when (pick) {
        "from" -> NdChoice(tr("Od"), hours, Quiet.from, { pick = null }) { Prefs.put("quiet_from", it.toLong()); pick = null; changed() }
        "to" -> NdChoice(tr("Do"), hours, Quiet.to, { pick = null }) { Prefs.put("quiet_to", it.toLong()); pick = null; changed() }
    }
    @Suppress("UNUSED_VARIABLE") val a = Alignment.Center
}
