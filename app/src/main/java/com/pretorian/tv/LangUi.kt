package com.pretorian.tv

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun Flag(res: Int, w: Int = 36) {
    Image(painterResource(res), contentDescription = null, modifier = Modifier.size(w.dp, (w * 2 / 3).dp).clip(Rnd(4.dp)))
}

/** One language row: flag, own name, name in the app language. */
@Composable
private fun LangRow(l: Lang?, title: String, sub: String?, badge: String?, selected: Boolean, fr: FocusRequester?, onClick: () -> Unit) {
    Focusable(modifier = Modifier.fillMaxWidth().height(58.dp), onClick = onClick, focusRequester = fr,
        normal = if (selected) C.CardFocus else C.Card, zoom = 1.01f) { _ ->
        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (l != null) Flag(l.flag) else Box(Modifier.size(36.dp, 24.dp).clip(Rnd(4.dp)).background(C.CardHi),
                contentAlignment = Alignment.Center) { Ico(R.drawable.lc_globe, 16.dp, C.Soft) }
            Column(Modifier.weight(1f)) {
                T(title, 16.sp, C.Text, FontWeight.SemiBold)
                if (sub != null) T(sub, 12.sp, C.Muted)
            }
            if (badge != null) Box(Modifier.size(28.dp).clip(CircleShape).background(C.Red), contentAlignment = Alignment.Center) {
                T(badge, 13.sp, C.OnRed, FontWeight.Bold)
            }
            else if (selected) Ico(R.drawable.lc_check, 20.dp, C.Red)
        }
    }
}

/** owner 30.11. (directive S-08): the display order of language lists — English, Bosnian, German, Croatian, Serbian (both scripts), then the rest */
fun langDisplayOrder(langs: List<Lang>): List<Lang> {
    val top = listOf("en", "bs", "de", "hr")
    return langs.sortedWith(compareBy({ l -> top.indexOf(l.code).let { if (it >= 0) it else if (l.code.startsWith("sr")) 4 else 5 } }, { l -> if (l.code.startsWith("sr")) l.code.length else 0 }))
}

/** Pick languages on the rotor (owner 30.11.): flag + name on the arc, the language, its state and its place on the right.
 *  [single]: exactly one language (audio default) — OK chooses it, never none or several. Back keeps what was clicked. */
@Composable
fun LangOrderPicker(title: String, current: List<String>, langs: List<Lang> = Langs.MEDIA, single: Boolean = false, onDismiss: () -> Unit, onSave: (List<String>) -> Unit) {
    val chosen = remember { mutableStateListOf<String>().also { it.addAll(if (single) current.take(1).ifEmpty { listOf("en") } else current) } }
    val leave = { if (chosen.isNotEmpty() && chosen.toList() != current) onSave(chosen.toList()) else onDismiss() }
    val ordered = remember(langs) { langDisplayOrder(langs) }
    val items = ordered.map { l ->
        RotorItem("l:" + l.code, l.native, lead = { d -> Flag(l.flag, (d.value * 1.1f).toInt()) }, check = if (l.code in chosen) true else null)
    } + RotorItem(LANG_DONE, tr("Gotovo"), R.drawable.lc_check)
    RotorSheet(leave) {
        Rotor(items, items.firstOrNull { it.check == true }?.id ?: items.first().id, onSelect = {}, rowsWidth = .36f, title = tr(title),
            onActivate = { ri ->
                if (ri.id == LANG_DONE) { if (chosen.isNotEmpty()) onSave(chosen.toList()) else onDismiss(); return@Rotor }
                val c = ri.id.removePrefix("l:")
                if (single) { chosen.clear(); chosen.add(c) }
                else if (c in chosen) chosen.remove(c) else chosen.add(c)
            }) { ri ->
            if (ri.id == LANG_DONE) RotorInfo(R.drawable.lc_check, ri.label, tr("Sprema izbor i vraća nazad (Nazad također sprema)."))
            else {
                val l = ordered.first { "l:" + it.code == ri.id }
                val pos = chosen.indexOf(l.code)
                Column(Modifier.fillMaxSize().padding(start = 12.dp, end = 24.dp), verticalArrangement = Arrangement.Center) {
                    Flag(l.flag, 120)
                    androidx.compose.foundation.layout.Spacer(Modifier.height(16.dp))
                    T(l.native, 30.sp, Rot.Text, FontWeight.SemiBold, maxLines = 1)
                    T(Langs.label(l.code), 17.sp, Rot.Soft, maxLines = 1)
                    androidx.compose.foundation.layout.Spacer(Modifier.height(10.dp))
                    T(tr(if (single) "Zadani jezik zvuka. Ako ga film ili kanal nema, svira zvuk providera." else "Titlovi na ovom jeziku se biraju sami, prvi izabrani ima prednost."), 16.sp, Rot.Soft, maxLines = 3)
                    androidx.compose.foundation.layout.Spacer(Modifier.height(16.dp))
                    ChosenList(listOf(when {
                        pos < 0 -> tr("Nije izabran") + " · " + tr("OK · Izaberi")
                        single -> "✓ " + tr("Izabran")  // i18n-ignore
                        else -> "✓ " + trf("Izabran · %s. po redu", pos + 1)  // i18n-ignore
                    }))
                }
            }
        }
    }
}

private const val LANG_DONE = "done"  // i18n-ignore
