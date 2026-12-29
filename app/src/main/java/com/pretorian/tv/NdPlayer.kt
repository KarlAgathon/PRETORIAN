package com.pretorian.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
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
