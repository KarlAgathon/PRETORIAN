package com.pretorian.tv

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One row of a two-column browser (Movies / Series categories, Catch-Up channels). */
class BrowseRow(
    val id: String, val title: String, val icon: Int? = null, val ch: Channel? = null,
    val count: String? = null, val badge: String? = null, val gapBefore: Boolean = false,
    val onLong: (() -> Unit)? = null, val direct: Boolean = false, val open: () -> Unit,
)

/**
 * The shared two-column browser (spec 13, reused by Catch-Up in spec 15):
 * left individual rows, right the information of the focused row.
 * ▲▼ only change the right side; OK on a row opens it (since 3.0.0.9 there is no second step through a button;
 * `button`/`buttonIcon` are kept for the callers but no longer shown). Opening is guarded against repeats.
 */
/** 3.0.0.4: the focused row of each two-column browser, by row id (not by index), so Back returns to the same row. */
private val focusedRowId = HashMap<String, String>()

object TwoColMemory {
    /** a fresh visit: forget the remembered rows of this browser memory, so it starts at the top */
    fun forget(mem: HashMap<String, Int>) { val p = System.identityHashCode(mem).toString() + "|"; focusedRowId.keys.removeAll { it.startsWith(p) } }
}

@Composable
fun TwoColBrowser(
    rows: List<BrowseRow>, mem: HashMap<String, Int>, key: String, button: String, buttonIcon: Int,
    panel: @Composable ColumnScope.(BrowseRow) -> Unit,
    art: Int? = null,
    /** owner 30.11.: with no remembered row the rotor opens here (the provider's first category) */
    defaultId: String? = null,
    /** owner 30.11.: "Promijeni raspored" of a category right on the rotor */
    rearrange: Rearrange? = null,
) {
    if (rows.isEmpty()) return
    val rk = System.identityHashCode(mem).toString() + "|" + key
    val wanted = focusedRowId[rk]
    val found = rows.indexOfFirst { it.id == wanted }
    // a list that is still loading is shorter: the row is found by id once it is complete, never clamped to another row
    val start = if (found >= 0) found else if (wanted == null) (mem[key] ?: rows.indexOfFirst { it.id == defaultId }.takeIf { it >= 0 } ?: 0).coerceIn(0, rows.size - 1) else 0
    var sel by remember(key) { mutableStateOf(start) }
    var lastOpen by remember { mutableStateOf(0L) }
    fun openNow(r: BrowseRow) {
        val now = System.currentTimeMillis()
        if (now - lastOpen > 1200) { lastOpen = now; mem[key] = rows.indexOf(r).coerceAtLeast(0); focusedRowId[rk] = r.id; r.open() }
    }
    // ROTARY 2027: the categories are the shared rotor; the right side describes the centred one
    val items = remember(rows) {
        rows.map { r ->
            // owner 30.12. (NEW DAWN, like TV): only the name and the arrow in the row; counts stand on the right side
            RotorItem(r.id, tr(r.title), icon = if (r.ch == null) r.icon else null, value = if (Nd.on) null else listOfNotNull(r.badge, r.count).joinToString("  ").ifBlank { null },
                chevron = Nd.on || (r.count == null && r.badge == null),
                lead = r.ch?.let { c -> @Composable { d: androidx.compose.ui.unit.Dp -> Box(Modifier.size(d * 1.25f, d)) { ChannelLogo(c.logo, c.name) } } })
        }
    }
    val byId = remember(rows) { rows.associateBy { it.id } }
    Rotor(rearrange?.apply(items) ?: items, rearrange?.id ?: rows[start].id, modifier = rearrange?.keys() ?: Modifier,
        onSelect = { ri -> val i = rows.indexOfFirst { it.id == ri.id }; if (i >= 0) { sel = i; mem[key] = i; focusedRowId[rk] = ri.id } },
        onActivate = { ri -> val r = byId[ri.id] ?: return@Rotor; if (r.direct) { mem[key] = rows.indexOf(r); focusedRowId[rk] = r.id; r.open() } else openNow(r) },
        onLong = { ri -> byId[ri.id]?.onLong?.invoke() },
        rowsWidth = if (Nd.on) .48f else .40f,
    ) { ri ->
        val r = byId[ri.id] ?: rows[0]
        Column(Modifier.fillMaxSize()) {
            panel(r)
            // ROTARY 2027 rule design: no decorative artwork beside the rotor (the `art` parameter is kept for the callers)
        }
    }
}

/** The usual right-hand information block: small label, big name, a fact line, a short description. */
@Composable
fun BrowsePanelText(label: String, name: String, facts: String?, desc: String?) {
    if (Nd.on) {
        // owner 29.12.: the name and the facts each on ONE line; what does not fit is cut with "."
        T(label, 13.sp, Nd.Dim, FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        NdCutText(name, 34f, Nd.Text, FontWeight.SemiBold)
        if (!facts.isNullOrBlank()) { Spacer(Modifier.height(8.dp)); NdCutText(facts, 16f, Nd.Soft) }
        if (!desc.isNullOrBlank()) { Spacer(Modifier.height(12.dp)); T(desc, 16.sp, Nd.Soft, maxLines = 3) }
        return
    }
    T(label, 13.sp, Color(0xFF9AA3AF), FontWeight.SemiBold)
    Spacer(Modifier.height(8.dp))
    T(name, 34.sp, Color.White, FontWeight.Bold, maxLines = 2)
    if (!facts.isNullOrBlank()) { Spacer(Modifier.height(8.dp)); T(facts, 16.sp, Color(0xFFC9CED6)) }
    if (!desc.isNullOrBlank()) { Spacer(Modifier.height(12.dp)); T(desc, 16.sp, Color(0xFFB0B8C4), maxLines = 3) }
}
