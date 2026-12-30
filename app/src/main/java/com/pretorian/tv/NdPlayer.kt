package com.pretorian.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** the same channel from another source, found after the quiet reconnects did not help */
data class NdOffer(val cur: PlayItem, val alt: Channel, val auto: Boolean)

/**
 * NEW DAWN anti-freeze card, top right (approved): "Kanal stao" · the other source with its quality · with [NdOffer.auto]
 * a 3 s countdown, then it switches by itself. Odmah switches now, Druge opcije opens the alternatives, Ostani (or Back)
 * keeps this channel (it keeps trying every 20 s). Focus starts on Odmah.
 */
@Composable
fun BoxScope.NdSwitchCard(o: NdOffer, onNow: () -> Unit, onMore: () -> Unit, onStay: () -> Unit) {
    androidx.activity.compose.BackHandler { onStay() }
    var left by remember(o) { mutableIntStateOf(3) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(o) { fr.tryFocus() }
    if (o.auto) LaunchedEffect(o) { while (left > 0) { delay(1000); left-- }; onNow() }
    Column(Modifier.align(Alignment.TopEnd).padding(top = 28.dp, end = 36.dp).width(430.dp).ndPanel(16.dp).padding(16.dp)) {
        T("Kanal stao", 20.sp, Nd.Text, FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        T(trf("Isti kanal iz drugog izvora: %s", o.alt.name), 15.sp, Nd.Soft, maxLines = 2)
        qualityTag(o.alt.name)?.let { T(it, 13.sp, Nd.Dim) }
        if (o.auto) T(trf("Prebacujem za %s s", left), 14.sp, Nd.Yellow, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f)) { NdRow(tr("Odmah"), height = 42.dp, focusRequester = fr, onClick = onNow) }
            Box(Modifier.weight(1.4f)) { NdRow(tr("Druge opcije"), height = 42.dp, onClick = onMore) }
            Box(Modifier.weight(1f)) { NdRow(tr("Ostani"), height = 42.dp, onClick = onStay) }
        }
    }
}

/** NEW DAWN live bar, above the buttons: logo, name, ● UŽIVO (or "N min iza uživo"), quality, the show with its progress, Zatim */
@Composable
fun NdLiveInfo(item: PlayItem, quality: String?, epg: List<EpgItem>?, shiftFrom: Long) {
    var now by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    val cur = epg?.firstOrNull { it.start <= now && it.end > now }
    val next = epg?.firstOrNull { it.start > now }
    val hm = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()) }
    // owner 29.12.: the bar sits at the very bottom on a dark band, so the white letters stay readable on bright pictures
    Row(Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0xA6000000), Color(0xBF000000))))   // owner 29.12.: lighter, and it runs on under the buttons
        .padding(start = 58.dp, end = 58.dp, top = 40.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        item.channel?.let { ChannelLogo(it, 64.dp) }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                T(item.title, 22.sp, Nd.Text, FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                if (shiftFrom > 0L) T(trf("%s min iza uživo", ((now - shiftFrom) / 60_000).coerceAtLeast(1)), 14.sp, Nd.Yellow)
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Nd.Red)); Spacer(Modifier.width(6.dp))
                    T("UŽIVO", 14.sp, Nd.Text, FontWeight.SemiBold)
                }
                quality?.let { Box(Modifier.border(1.dp, Nd.Line, Rnd(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp)) { T(it, 12.sp, Nd.Soft) } }
            }
            if (cur != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                    T(hm.format(java.util.Date(cur.start)) + " – " + hm.format(java.util.Date(cur.end)), 17.sp, Nd.Soft)  // i18n-ignore
                    T(cur.title, 17.sp, Nd.Text, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                }
                Box(Modifier.padding(top = 6.dp).width(420.dp).height(3.dp).clip(Rnd(2.dp)).background(Color(0x33FFFFFF))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(cur.progress(now)).background(Nd.Red))
                }
            } else T("Nema EPG-a za ovaj kanal", 15.sp, Nd.Dim)
            // owner-approved live1: the next three shows on one line
            val nexts = epg?.filter { it.start > now }?.take(3).orEmpty()
            if (next != null) T(trf("Zatim %s", nexts.joinToString("  ·  ") { hm.format(java.util.Date(it.start)) + "  " + it.title }), 15.sp, Nd.Soft, maxLines = 1, modifier = Modifier.padding(top = 6.dp))  // i18n-ignore
        }
    }
}

