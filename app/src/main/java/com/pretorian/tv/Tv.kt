@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package com.pretorian.tv

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A group in the TV list: a favourites list (pid null) or a group of one playlist. */
data class GroupRef(val pid: String?, val cat: Category) {
    val key get() = (pid ?: "fav") + "|" + cat.id
}

/** Last TV position, so Back from the player returns to the same group and channel. */
object TvMemory {
    var group: GroupRef? = null
    var channel = -1
    /** true while coming back from the player: focus goes back to the channel that was playing */
    var restore = false
    /** the channel confirmed with OK: it plays in the small picture until another one is confirmed */
    var preview: Channel? = null
    /** a menu shortcut (Recently watched, Favourites) opens TV on that group, not at the top */
    var openGroup = false
}

/** The small live preview: stopped before the real player starts, so the account never has two connections. */
object Preview {
    var player: ExoPlayer? = null
    /** 3.0.1.0 (audit): players this object already released; the preview box never touches them again */
    val released: MutableSet<ExoPlayer> = java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(java.util.WeakHashMap<ExoPlayer, Boolean>()))
    /** 3.0.0.4 (provider safety): fully closes the preview's connection, never just pauses it.
     *  Called before a fullscreen channel opens, so there is never a second connection open to the same provider. */
    fun stop() {
        val p = player; player = null
        p?.let { released.add(it) }
        DiagCollect.playerReleasing(p)
        try { p?.stop(); p?.clearMediaItems(); p?.release() } catch (_: Exception) {}
    }
}

/** Row heights from Settings › Appearance › Row size. */
/** Style of the channel lists (TV and the list in the player): 0 compact (default), 1 normal, 2 large.
 * The separate full-screen TV Guide/TiviMate mode is retired in BETA12. */
object ListStyle {
    val mode get() = Prefs.long("tv_density", 0).toInt().coerceIn(0, 2)
    val tivimate get() = false
    val sideRow get() = when (mode) { 1 -> 52.dp; 2 -> 62.dp; else -> 42.dp }
    /** how strong the colour of the picked channel / show is, in every theme (Settings › Appearance, 10–100 %, default 40) */
    val strength get() = Prefs.long("tv_focus_pct", 40).toInt().coerceIn(10, 100) / 100f
    /** text on the picked colour: the theme's dark text only when the colour is strong, otherwise normal text */
    val onPick get() = if (strength >= 0.65f) C.OnRed else C.Text
}

object Rows {
    val channel get() = when (Look.rowSize) { 0 -> 46.dp; 2 -> 60.dp; else -> 52.dp }
    val group get() = when (Look.rowSize) { 0 -> 36.dp; 2 -> 44.dp; else -> 40.dp }
    val font get() = when (Look.rowSize) { 0 -> 14.sp; 2 -> 16.sp; else -> 15.sp }
}

/** What the app rail shows: the guide hides it and opens it step by step. */
object Chrome {
    /** 0 hidden, 1 icons only, 2 icons with names, 3 normal */
    var rail by mutableIntStateOf(3)
    /** true while a screen drives the rail (TV guide) */
    var driven by mutableStateOf(false)
    /** true while the left menu has focus: screens then do not take the focus away (you browse the menu) */
    @Volatile var inRail = false
}

/** Runs [action] right away, or after the PIN when [locked] and not yet unlocked this session. */
class PinGate {
    var pending by mutableStateOf<Pair<String, () -> Unit>?>(null)
    fun run(key: String, locked: Boolean, action: () -> Unit) {
        if (!locked || Lock.isOpen(key) || !Lock.hasPin() || !Prefs.bool("pin_locked", true)) action() else pending = key to action
    }
}

@Composable
fun PinGateDialog(gate: PinGate) {
    val p = gate.pending ?: return
    PinDialog("Zaključano", "Unesi roditeljski PIN", onDismiss = { gate.pending = null }) { pin ->
        val err = Lock.check(pin)
        if (err == null) { Lock.unlocked.add(p.first); gate.pending = null; p.second() }
        err
    }
}

/** Two steps: new PIN, then the same PIN again. */
@Composable
fun PinSetupDialog(onDismiss: () -> Unit, onDone: () -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    key(first) {
        if (first == null) {
            PinDialog("Novi PIN", "Izaberi 4 cifre. Trebaće za napredni mod i zaključane kanale.", onDismiss) { pin -> first = pin; null }
        } else {
            PinDialog("Ponovi PIN", "Unesi isti PIN još jednom", onDismiss) { pin ->
                if (pin == first) { Lock.setPin(pin); onDone(); null } else { first = null; "PIN-ovi se ne poklapaju" }
            }
        }
    }
}

const val ALL_GROUP = "__all__"

/** Channels of a group: favourites, all channels, or a provider group with your changes. */
const val RECENT_GROUP = "__recent__"
const val CLEAR_ROW = "__clear_all__"

suspend fun channelsOf(ctx: android.content.Context, ref: GroupRef): List<Channel> {
    if (ref.cat.id == RECENT_GROUP) return Recent.list().map { it.ch }
    if (ref.pid == null) return Favs.all(ctx)
    val p = Store.byId(ctx, ref.pid) ?: return emptyList()
    val ovr = Ovr(ctx, p.id)
    return when {
        ref.cat.id == ALL_GROUP -> ovr.channels(ALL_GROUP, Repo.allChannels(p))
        ref.cat.id.startsWith("my_") -> ovr.channels(ref.cat.id, emptyList())
        else -> ovr.channels(ref.cat.id, Repo.channels(p, ref.cat.id))
    }
}

/** Rows of the group column: favourites lists, then every turned-on playlist (only the opened one unfolded). */
sealed class GRow {
    data class Group(val ref: GroupRef) : GRow()
    data class Header(val p: Playlist, val open: Boolean) : GRow()
    data class NewFav(val dummy: Int = 0) : GRow()
    data class NewGroup(val pid: String) : GRow()
    /** Sport: live matches and sports channels, the first row of TV (Sport has no entry of its own in the main menu) */
    data class Sport(val dummy: Int = 0) : GRow()
    /** spec 15: Catch Up as a special TV group, right under Recently watched */
    data class Catchup(val dummy: Int = 0) : GRow()
    /** search only the channels (owner) */
    data class Find(val dummy: Int = 0) : GRow()
    /** 3.0.2.3: What's on now (from the guide on the box) */
    data class Now(val dummy: Int = 0) : GRow()
    val id get() = when (this) { is Group -> "g:" + ref.key; is Header -> "h:" + p.id; is NewFav -> "nf"; is NewGroup -> "ng:$pid"; is Sport -> "sport"; is Catchup -> "catchup"; is Find -> "find"; is Now -> "now" }
}

internal fun groupFocusTarget(rows: List<GRow>, selected: GroupRef?, remembered: String? = null): String? {
    val groups = rows.filterIsInstance<GRow.Group>()
    // 3.0.0.3: the row that had the focus when the user went in comes back first
    remembered?.let { r -> groups.firstOrNull { it.id == r }?.let { return it.id } }
    return (groups.firstOrNull { it.ref.key == selected?.key } ?: groups.firstOrNull())?.id
}

suspend fun groupRows(ctx: android.content.Context): List<GRow> {
    val out = ArrayList<GRow>()
    // owner 30.12.2026: the TV list is ONLY Search, Recently watched, Favourites, then the provider's groups — nothing else
    // (Catch Up and "What's on now" are gone from this list)
    out.add(GRow.Find())
    out.add(GRow.Group(GroupRef(null, Category(RECENT_GROUP, tr("Nedavno gledano")))))
    out.add(GRow.Group(GroupRef(null, Category(FAV_PREFIX + Favs.mainId(ctx), tr("Favoriti")))))
    val pls = Store.actives(ctx)
    pls.forEachIndexed { _, p ->
        // several playlists: all folded until you open one (its groups are read only then)
        val open = pls.size == 1 || p.id in TvFold.open
        if (pls.size > 1) out.add(GRow.Header(p, open))
        if (open) {
            val ovr = Ovr(ctx, p.id)
            ovr.groups("live", Repo.liveGroups(p)).forEach { out.add(GRow.Group(GroupRef(p.id, it))) }
        }
    }
    return out
}

@Composable
fun TvScreen(nav: Nav) {
    val ctx = LocalContext.current
    if (Store.actives(ctx).isEmpty()) { NoPlaylist(nav); return }
    // BETA12: the full-screen TV Guide is retired. Always use the classic
    // category · channel · mini-player/EPG layout, regardless of legacy saved preferences.
    LaunchedEffect(Unit) {
        Prefs.put("tv_view", "list")
        if (Prefs.long("tv_density", 0) > 2) Prefs.put("tv_density", 2L)
    }
    TvList(nav)
}

/** The group column, shared by the list and the guide. */
@Composable
fun GroupColumn(
    rows: Load<List<GRow>>, current: GroupRef?, focusKey: String, focusFr: FocusRequester, wrap: Wrap,
    state: androidx.compose.foundation.lazy.LazyListState, width: androidx.compose.ui.unit.Dp,
    title: String, sub: String?, onFocusGroup: (GroupRef) -> Unit, onOpen: (GroupRef) -> Unit, onMenu: (GroupRef) -> Unit,
    onHeader: (Playlist) -> Unit, onNewFav: () -> Unit, onNewGroup: (String) -> Unit, onFocusRow: (String) -> Unit,
    onSport: () -> Unit = {},
    onCatchup: () -> Unit = {},
    onFind: () -> Unit = {},
    extra: (@Composable () -> Unit)? = null, containVerticalFocus: Boolean = false, classicStyle: Boolean = false, fillWidth: Boolean = false,
) {
    val ctx = LocalContext.current
    val listForFocus = (rows as? Load.Ok)?.value ?: emptyList()
    Column((if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(width)).fillMaxHeight().padding(start = if (classicStyle) 8.dp else 14.dp, end = if (classicStyle) 6.dp else 10.dp, top = if (title.isEmpty() || classicStyle) 10.dp else 22.dp)) {
        // no title (TV guide): the groups start right under the top bar
        if (title.isNotEmpty()) T(title, if (classicStyle) 18.sp else 26.sp, C.Text, FontWeight.Bold, modifier = Modifier.padding(start = 8.dp, bottom = 2.dp))
        if (sub != null) T(sub, 12.sp, C.Muted, modifier = Modifier.padding(start = 8.dp, bottom = 8.dp))
        extra?.invoke()
        when (rows) {
            is Load.Loading -> Loading("Učitavam grupe…")
            is Load.Err -> Message("Greška", rows.message)
            is Load.Ok -> {
                val list = if (width <= 100.dp) {
                    rows.value.filterIsInstance<GRow.Group>().filter { it.ref.key == current?.key }.take(1)
                } else rows.value
                LazyColumn(
                    modifier = if (containVerticalFocus) Modifier.focusGroup() else Modifier,
                    state = state,
                    verticalArrangement = Arrangement.spacedBy(if (classicStyle) 3.dp else 4.dp),
                    contentPadding = PaddingValues(bottom = 16.dp, top = 1.dp),
                ) {
                    itemsIndexed(list, key = { _, r -> r.id }) { i, r ->
                        if (r is GRow.Group && r.ref.pid != null && list.getOrNull(i - 1).let { it !is GRow.Group || it.ref.pid == null })
                            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x33FFFFFF)))
                                T("GRUPE PROVAJDERA", 11.sp, C.Muted, FontWeight.SemiBold)
                            }
                        // Let Compose move focus naturally inside this focus group. Manual scroll/focus
                        // coroutines here used to race on DPAD key-repeat and made rows jump/flicker.
                        val m = Modifier.fillMaxWidth().padding(horizontal = if (classicStyle) 3.dp else 0.dp).height(if (classicStyle) 42.dp else Rows.group)
                            .then(if (containVerticalFocus) Modifier else Modifier.wrapKeys(i, list.size, wrap))
                        val fr = wrap.requester(i, if (r.id == focusKey) focusFr else null)
                        val rowModifier = if (containVerticalFocus && r.id == focusKey) m.focusRequester(focusFr) else m
                        when (r) {
                            is GRow.Group -> {
                                val g = r.ref
                                val selected = current?.key == g.key
                                val locked = g.pid?.let { Ovr(ctx, it).isLocked("live", g.cat.id) } ?: false
                                val shape = Rnd(12.dp)
                                Focusable(
                                    modifier = rowModifier.height(48.dp),
                                    shape = shape,
                                    onClick = { onOpen(g) },
                                    onFocus = { onFocusRow(r.id); onFocusGroup(g) },
                                    onMenu = if (g.pid == null || g.cat.id == ALL_GROUP) null else ({ onMenu(g) }),
                                    focusRequester = if (containVerticalFocus) null else fr,
                                    normal = Color.Transparent,
                                    focused = Dawn.pill,
                                    focusBorderColor = Color.Transparent,
                                    zoom = 1.0f,
                                ) { gf ->
                                    Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        val fg = if (gf) Dawn.onPill else C.Text
                                        Ico(when { g.pid == null && g.cat.id == RECENT_GROUP -> R.drawable.lc_history; g.pid == null -> R.drawable.lc_star; else -> R.drawable.lc_tv }, 18.dp, fg)
                                        T(g.cat.name, 18.sp, fg, if (gf) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, modifier = Modifier.weight(1f))
                                        Ico(R.drawable.lc_chevron_right, 16.dp, if (gf) fg else C.Muted)
                                        if (locked) Ico(R.drawable.lc_lock, 15.dp, C.Muted)
                                    }
                                }
                            }
                            is GRow.Header -> Focusable(modifier = rowModifier.height(if (classicStyle) 52.dp else Rows.group + 6.dp), onClick = { onHeader(r.p) },
                                onFocus = { onFocusRow(r.id) }, focusRequester = if (containVerticalFocus) null else fr, normal = C.Card, zoom = 1f) { _ ->
                                Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Ico(if (r.open) R.drawable.lc_chevron_down else R.drawable.lc_chevron_right, 16.dp, C.RedText)
                                    T(r.p.name, 15.sp, C.Text, FontWeight.Bold, modifier = Modifier.weight(1f))
                                    expiryText(r.p.exp)?.let { T(it.first, 11.sp, if (it.second > 0) C.Amber else C.Muted) }
                                }
                            }
                            is GRow.NewFav -> Focusable(modifier = rowModifier, onClick = onNewFav, onFocus = { onFocusRow(r.id) }, focusRequester = if (containVerticalFocus) null else fr,
                                normal = Color.Transparent, zoom = 1f) { _ ->
                                Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Ico(R.drawable.lc_plus, 15.dp, C.Muted); T("Nova lista favorita", 13.sp, C.Muted)
                                }
                            }
                            is GRow.Sport -> Focusable(modifier = rowModifier.height(48.dp), onClick = onSport, onFocus = { onFocusRow(r.id) },
                                focusRequester = if (containVerticalFocus) null else fr, shape = Rnd(12.dp), normal = Color.Transparent,
                                focused = Dawn.pill, focusBorderColor = Color.Transparent, zoom = 1f) { f ->
                                Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Ico(R.drawable.lc_trophy, 18.dp, if (f) Dawn.onPill else C.Text)
                                    T("Sport", 18.sp, if (f) Dawn.onPill else C.Text, if (f) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, modifier = Modifier.weight(1f))
                                }
                            }
                            is GRow.Find -> Focusable(modifier = rowModifier.height(48.dp), onClick = onFind, onFocus = { onFocusRow(r.id) },
                                focusRequester = if (containVerticalFocus) null else fr, shape = Rnd(12.dp), normal = Color.Transparent,
                                focused = Dawn.pill, focusBorderColor = Color.Transparent, zoom = 1f) { f ->
                                Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Ico(R.drawable.lc_search, 18.dp, if (f) Dawn.onPill else C.Text)
                                    T("Traži kanale", 18.sp, if (f) Dawn.onPill else C.Text, if (f) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, modifier = Modifier.weight(1f))
                                }
                            }
                            is GRow.Catchup -> Focusable(modifier = rowModifier.height(48.dp), onClick = onCatchup, onFocus = { onFocusRow(r.id) },
                                focusRequester = if (containVerticalFocus) null else fr, shape = Rnd(12.dp), normal = Color.Transparent,
                                focused = Dawn.pill, focusBorderColor = Color.Transparent, zoom = 1f) { f ->
                                Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Ico(R.drawable.lc_history, 18.dp, if (f) Dawn.onPill else C.Text)
                                    T("Catch Up", 18.sp, if (f) Dawn.onPill else C.Text, if (f) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, modifier = Modifier.weight(1f))
                                }
                            }
                            is GRow.Now -> {}
                            is GRow.NewGroup -> Focusable(modifier = rowModifier, onClick = { onNewGroup(r.pid) }, onFocus = { onFocusRow(r.id) }, focusRequester = if (containVerticalFocus) null else fr,
                                normal = Color.Transparent, zoom = 1f) { _ ->
                                Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Ico(R.drawable.lc_plus, 15.dp, C.Muted); T("Nova grupa", 13.sp, C.Muted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** State and dialogs the list and the guide share. */
class TvState {
    /** owner 30.11.: "Promijeni raspored" of a group, right on the rotor */
    val rearr = Rearrange()
    var rev by mutableIntStateOf(0)
    var group by mutableStateOf(TvMemory.group)
    var focusKey by mutableStateOf("")
    var refocus by mutableIntStateOf(0)
    var groupMenu by mutableStateOf<GroupRef?>(null)
    var newGroupFor by mutableStateOf<String?>(null)
    var newFav by mutableStateOf(false)
    var enter by mutableIntStateOf(0)
    val gate = PinGate()
    val focusFr = FocusRequester()
    val wrap = Wrap()
}

@Composable
fun TvDialogs(st: TvState, rows: Load<List<GRow>>) {
    val ctx = LocalContext.current
    st.groupMenu?.let { g ->
        if (g.pid == null) FavListOptions(g, onDismiss = { st.groupMenu = null; st.refocus++ }) { close -> st.rev++; if (close) { st.groupMenu = null; st.refocus++ } }
        else {
            val ovr = remember(g.pid) { Ovr(ctx, g.pid) }
            val current = (rows as? Load.Ok)?.value?.mapNotNull { (it as? GRow.Group)?.ref }?.filter { it.pid == g.pid && it.cat.id != ALL_GROUP }?.map { it.cat } ?: emptyList()
            GroupOptions("live", g.cat, ovr, current, onDismiss = { st.groupMenu = null; st.refocus++ },
                onRearrange = {
                    val ids = (rows as? Load.Ok)?.value?.filter { it is GRow.Group && it.ref.pid == g.pid && it.ref.cat.id != ALL_GROUP }.orEmpty()
                    val catOf = ids.associate { it.id to (it as GRow.Group).ref.cat.id }
                    st.groupMenu = null
                    st.rearr.start(GRow.Group(g).id, ids.map { it.id }) { order -> ovr.setGroupOrder("live", order.mapNotNull { catOf[it] }); st.rev++ }
                }) { close ->
                st.rev++
                if (close) { st.groupMenu = null; st.refocus++ }
            }
        }
    }
    st.newGroupFor?.let { pid ->
        TextDialog("Nova grupa", "Naziv (npr. Dokumentarni, Sport, Bosna)", onDismiss = { st.newGroupFor = null; st.refocus++ }) { name ->
            if (name.isNotBlank()) Ovr(ctx, pid).addGroup(name)
            st.newGroupFor = null; st.rev++; st.refocus++
        }
    }
    if (st.newFav) TextDialog("Nova lista favorita", "Naziv (npr. Moji, Supruga, Djeca, Sport)", onDismiss = { st.newFav = false; st.refocus++ }) { name ->
        if (name.isNotBlank()) Favs.addList(ctx, name)
        st.newFav = false; st.rev++; st.refocus++
    }
    PinGateDialog(st.gate)
}

/** Opens a group (after the PIN when locked). */
/** The channel shown in the small picture when the preview starts on OK. */
object PreviewSel { var ch by mutableStateOf<Channel?>(null) }
/** bumps when the preview's picture format changes */
object PreviewFmt { var rev by mutableIntStateOf(0) }

/** Hints on the screen (Settings › Appearance): 0 a few seconds, then they go · 1 always · 2 never. */
object Hints {
    val mode get() = Prefs.long("tv_hints", 0).toInt()
    val always get() = mode == 1
    /** when the hint line of a screen was first shown */
    var since by mutableStateOf(0L)
    @Composable fun show(key: Any? = Unit): Boolean {
        if (mode == 2) return false
        if (mode == 1) return true
        var vis by remember(key) { mutableStateOf(true) }
        LaunchedEffect(key) { vis = true; delay(6_000); vis = false }
        return vis
    }
}

/** Repeated text from some providers ("A. B. A. B.") shown once. */
fun cleanDesc(s: String?): String? {
    val t = s?.trim()?.ifBlank { null } ?: return null
    val head = t.take(40)
    val again = if (head.length >= 20) t.indexOf(head, 20) else -1
    return if (again > 0) t.substring(0, again).trim() else t
}

fun openGroup(ctx: android.content.Context, st: TvState, g: GroupRef) {
    val locked = g.pid?.let { Ovr(ctx, it).isLocked("live", g.cat.id) } ?: false
    st.gate.run("g:${g.key}", locked) { if (st.group?.key != g.key) TvMemory.channel = -1; st.group = g; TvMemory.group = g }
}

@Composable
private fun TvList(nav: Nav) {
    val ctx = LocalContext.current
    val st = remember { TvState() }
    val rows by load(st.rev, Favs.rev, Recent.rev, Parental.rev, keep = true) { groupRows(ctx) }
    val gState = rememberLazyListState()
    WrapEffect(st.wrap, gState)
    // groups never stop half cut at the top edge of the panel: after a scroll the list settles on a whole row
    val rowsNow = androidx.compose.runtime.rememberUpdatedState(rows)
    LaunchedEffect(gState) {
        androidx.compose.runtime.snapshotFlow { gState.isScrollInProgress }.collect { moving ->
            if (!moving && gState.firstVisibleItemScrollOffset > 0) {
                val first = gState.firstVisibleItemIndex
                val f = (rowsNow.value as? Load.Ok)?.value?.indexOfFirst { it.id == st.focusKey } ?: -1
                // 3.0.0.3: no focused row found → keep the position (never jump to the top)
                if (f >= 0) runCatching { gState.animateScrollToItem(if (f > first) first + 1 else first) }
            }
        }
    }
    val coming = remember { TvMemory.restore && TvMemory.group != null && TvMemory.channel >= 0 }
    // New Dawn opens TV on the groups (one level at a time); only the way back from the player lands in the channels
    var inChannels by remember { mutableStateOf(coming) }
    var focusedCh by remember { mutableStateOf<Channel?>(null) }
    LaunchedEffect(Unit) {
        if (!coming) {
            TvMemory.restore = false
            PreviewSel.ch = null
            Preview.stop()
            st.refocus++
        }
    }

    val focusScope = rememberCoroutineScope()
    fun backToGroups() {
        val groupRows = (rows as? Load.Ok)?.value.orEmpty()
        val target = groupFocusTarget(groupRows, st.group, st.focusKey.takeIf { it.startsWith("g:") }) ?: return
        st.focusKey = target
        inChannels = false
        Chrome.rail = 2
        st.refocus++
        // Scroll the target row into view before asking its FocusRequester for focus.
        focusScope.launch {
            val index = groupRows.indexOfFirst { it.id == target }
            if (index >= 0) runCatching { gState.scrollToItem(index) }
            delay(180)
            runCatching { st.focusFr.requestFocus() }
        }
    }
    // Group focus only moves the highlight. The channel list changes only after OK (onOpen).
    var enterTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(focusedCh) { val c = focusedCh ?: return@LaunchedEffect; delay(500); Dusk.set(c.logo, c.name) }
    // New Dawn: groups alone › channels alone with preview, now/next and options › full screen.
    // Back and ◀ go exactly one level out; at the groups they return to the menu (on TV).
    BackHandler(enabled = st.groupMenu == null && inChannels) {
        // Back in the options under the preview: first to the channel list, the next Back to the groups
        val toList = TvFocus.toList
        if (TvFocus.inDock && toList != null) toList() else { PreviewSel.ch = null; Preview.stop(); backToGroups() }
    }
    LaunchedEffect(inChannels, st.group?.key, TvFocus.inDock) {
        Dawn.crumb = if (inChannels) st.group?.cat?.name ?: "" else ""
        if (!inChannels) Dawn.pos = ""
        Dawn.hints = if (inChannels && TvFocus.inDock) listOf("◀▶" to "Opcije", "OK" to "Odaberi", "Back" to "Lista kanala")
            else if (inChannels) listOf("▲▼" to "Izaberi kanal", "OK" to "Gledaj", "Back" to "Grupe")
            else listOf("▲▼" to "Izaberi grupu", "OK" to "Otvori grupu", "Back" to "Meni")
    }
    DisposableEffect(Unit) { onDispose { Dawn.crumb = ""; Dawn.pos = ""; Dawn.hints = emptyList() } }
    // first time on the groups: the focus goes to the last opened group (or the first one)
    var placed by remember { mutableStateOf(false) }
    // 3.0.0.4: TV opened anew (Home, menu, another section) starts at the top ("Search channels");
    // coming back with Back (player, Catch Up, Sport, Search) keeps the group you were on
    val freshEntry = remember { val f = SectionEntry.take(Screen.Tv); val g = TvMemory.openGroup; TvMemory.openGroup = false; f && !coming && !g }
    LaunchedEffect(rows is Load.Ok, inChannels) {
        if (!inChannels && rows is Load.Ok && !placed) {
            placed = true
            if (!freshEntry) backToGroups() else {
                st.group = null; TvMemory.group = null; TvMemory.channel = -1
                // owner 30.11.: a fresh TV opens on the FIRST group of the provider (so the user sees there are channels);
                // Search, Sport, Catch Up, Favourites and Recently watched stay above it on the arc
                val firstProv = ((rows as? Load.Ok)?.value ?: emptyList()).firstOrNull { it is GRow.Group && it.ref.pid != null && it.ref.cat.id != ALL_GROUP }
                st.focusKey = firstProv?.id ?: "find"; Chrome.rail = 2; st.refocus++
                focusScope.launch { runCatching { gState.scrollToItem(0) }; delay(180); runCatching { st.focusFr.requestFocus() } }
            }
        }
    }
    if (!inChannels) {
        // ROTARY 2027: the TV groups are the shared rotor (search, sport, catch up, favourites, recently watched, provider groups)
        when (val r = rows) {
            is Load.Loading -> Loading("Učitavam grupe…")
            is Load.Err -> Message("Greška", r.message)
            is Load.Ok -> {
                val list = r.value
                fun openRow(x: GRow) {
                    when (x) {
                        is GRow.Group -> { focusedCh = null; openGroup(ctx, st, x.ref); enterTick++; inChannels = true }
                        is GRow.Header -> { TvFold.toggle(x.p.id); if (x.p.id in TvFold.open) Store.open(ctx, x.p.id); st.focusKey = "h:" + x.p.id; st.rev++; st.refocus++ }
                        is GRow.NewFav -> st.newFav = true
                        is GRow.NewGroup -> st.newGroupFor = x.pid
                        is GRow.Sport -> nav.push(Screen.Sports)
                        is GRow.Catchup -> { Preview.stop(); PreviewSel.ch = null; nav.push(Screen.Catchup) }
                        is GRow.Find -> { Preview.stop(); PreviewSel.ch = null; openScopedSearch(nav, "tv") }
                        is GRow.Now -> { Preview.stop(); PreviewSel.ch = null; nav.push(Screen.NowOn) }
                    }
                }
                // ROTOR 17: built once per list, one override parse per playlist (not one per group on every key press)
                val items = remember(list, st.rev) { val ovrs = HashMap<String, Ovr>(); list.map { x ->
                    when (x) {
                        is GRow.Group -> {
                            val g = x.ref
                            val locked = g.pid?.let { ovrs.getOrPut(it) { Ovr(ctx, it) }.isLocked("live", g.cat.id) } ?: false
                            RotorItem(x.id, if (Nd.on) ndGroupLabel(g.cat.name, max = 40) else g.cat.name, when { locked -> R.drawable.lc_lock; g.pid == null && g.cat.id == RECENT_GROUP -> R.drawable.lc_history; g.pid == null -> R.drawable.lc_star; else -> R.drawable.lc_tv }, chevron = true)
                        }
                        is GRow.Header -> RotorItem(x.id, x.p.name, if (x.open) R.drawable.lc_chevron_down else R.drawable.lc_chevron_right, value = expiryText(x.p.exp)?.first)
                        is GRow.NewFav -> RotorItem(x.id, tr("Nova lista favorita"), R.drawable.lc_plus)
                        is GRow.NewGroup -> RotorItem(x.id, tr("Nova grupa"), R.drawable.lc_plus)
                        is GRow.Sport -> RotorItem(x.id, tr("Sport"), R.drawable.lc_trophy, chevron = true)
                        is GRow.Catchup -> RotorItem(x.id, tr("Catch Up"), R.drawable.lc_history, chevron = true)
                        is GRow.Find -> RotorItem(x.id, tr("Traži kanale"), R.drawable.lc_search, chevron = true)
                        is GRow.Now -> RotorItem(x.id, tr("Šta je sada"), R.drawable.lc_clock, chevron = true)
                    }
                } }
                val byId = remember(list) { list.associateBy { it.id } }
                // owner 30.12.2026: Nedavno gledano can always be emptied — hold OK on the group (one channel: hold OK on the channel)
                var recentAsk by remember { mutableStateOf(false) }
                @Suppress("UNUSED_VARIABLE") val recentRev = Recent.rev
                if (recentAsk) NdActionMenu(tr("Obrisati Nedavno gledano?"), listOf(
                    NdAction(R.drawable.lc_x, tr("Odustani")) { recentAsk = false },
                    NdAction(R.drawable.lc_trash_2, tr("Obriši historiju")) { Recent.clear(); clearPlayerChannelHistory(); recentAsk = false; st.rev++ },
                ), focus = 0) { recentAsk = false }
                androidx.compose.runtime.CompositionLocalProvider(LocalNdCaps provides Nd.on) {
                Rotor(st.rearr.apply(items), st.rearr.id ?: st.focusKey.takeIf { k -> byId.containsKey(k) }, focusRequester = st.focusFr, modifier = st.rearr.keys(),
                    onSelect = { st.focusKey = it.id },
                    onActivate = { byId[it.id]?.let(::openRow) },
                    onLong = { ri -> (byId[ri.id] as? GRow.Group)?.ref?.let { g ->
                        if (g.pid == null && g.cat.id == RECENT_GROUP) { st.focusKey = ri.id; recentAsk = true }
                        else if (g.pid != null && g.cat.id != ALL_GROUP) { st.focusKey = ri.id; st.groupMenu = g } } },
                    onRight = { (byId[st.focusKey] as? GRow.Group)?.let { openRow(it); true } ?: false },
                    onLeft = { nav.back(); true },
                    rowsWidth = if (Nd.on) .48f else .44f, title = if (Nd.on) null else "PRETORIAN / TV",  // i18n-ignore
                ) { ri ->
                    val x = byId[ri.id]
                    val line = when (x) {
                        is GRow.Group -> if (x.ref.pid == null) null else Store.playlists(ctx).firstOrNull { it.id == x.ref.pid }?.name
                        is GRow.Find -> tr("Pronađi kanal po imenu")
                        is GRow.Now -> tr("Filmovi, serije, dokumentarni, sport ili vijesti koji su upravo u programu")
                        else -> null
                    }
                    RotorInfo(ri.icon, ri.label, line, tr("OK · Otvori"), center = Nd.on)
                }
                }
            }
        }
    } else {
        val g = st.group
        val chs by load(g?.key, Favs.rev, keep = true) { g?.let { channelsOf(ctx, it) } ?: emptyList() }
        var opts by remember { mutableStateOf<Channel?>(null) }
        LaunchedEffect(focusedCh, chs) {
            val list = (chs as? Load.Ok)?.value ?: return@LaunchedEffect
            val i = focusedCh?.let { c -> list.indexOfFirst { it.url == c.url } } ?: -1
            Dawn.pos = if (i >= 0) "${i + 1} / ${list.size}" else ""
        }
        // ROTARY 2027 (owner 29.11., Codex Rotor Beta layout): one full-screen channel rotor; on its right the preview,
        // the channel name with NOW / NEXT — options by long OK, full screen by the second OK
        Box(Modifier.fillMaxSize()) {
            if (g != null) key(g.key, st.rev) {
                androidx.compose.runtime.CompositionLocalProvider(LocalNdTop provides Nd.on) {
                ChannelList(g, nav, st.gate, rows, enterTick, onFocusCh = { focusedCh = it; ChannelHealth.focus(it.url) },
                    onBackToGroups = { PreviewSel.ch = null; Preview.stop(); backToGroups() }, onChanged = { st.rev++ }, focusOnStart = true,
                    side = { c ->
                        // ROTOR 02 (owner 30.11.): the channel name ONCE, on ONE line (15 characters, then it fades), under it the
                        // vertical programme schedule — no group label (the top bar has it), no second name, no hint
                        if (Nd.on) NdTvSide(c) else TvSideEpg(c)
                    })
                }
            }
        }
        opts?.let { ch ->
            val list = (chs as? Load.Ok)?.value.orEmpty()
            val groups = (rows as? Load.Ok)?.value?.mapNotNull { (it as? GRow.Group)?.ref }
                ?.filter { it.pid != null && it.pid == ch.pid.ifBlank { g?.pid } && it.cat.id != ALL_GROUP }?.map { it.cat } ?: emptyList()
            if (g != null) ChannelOptions(g, ch, list, groups, onDismiss = { opts = null }) { reload, close ->
                if (close) opts = null
                if (reload) st.rev++
            }
        }
    }
    TvDialogs(st, rows)
}

/** Rename, move, hide, lock or delete a group. Used by TV, movies, series and the group manager.
 *  [onChanged] gets true when the menu should close; moving keeps it open so you can move again. */
@Composable
fun GroupOptions(kind: String, g: Category, ovr: Ovr, current: List<Category>, onDismiss: () -> Unit,
                 onPick: (() -> Unit)? = null, onTop: (() -> Unit)? = null, onBottom: (() -> Unit)? = null, onPosition: (() -> Unit)? = null,
                 onRearrange: (() -> Unit)? = null,
                 onChanged: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    var rename by remember { mutableStateOf(false) }
    var setup by remember { mutableStateOf(false) }
    val custom = g.id.startsWith("my_")
    if (rename) { TextDialog("Preimenuj grupu", "Novi naziv", g.name, onDismiss = { rename = false }) { n -> if (n.isNotBlank()) ovr.renameGroup(kind, g.id, n); rename = false; onChanged(true) }; return }
    if (setup) { PinSetupDialog(onDismiss = { setup = false }) { ovr.toggleLocked(kind, g.id); setup = false; onChanged(true) }; return }
    val pos = current.indexOfFirst { it.id == g.id }
    var carry by remember { mutableStateOf(false) }
    fun placeAt(to: Int) {
        if (pos < 0) return
        val ids = current.map { it.id }.toMutableList(); ids.removeAt(pos); ids.add(to.coerceIn(0, ids.size), g.id); ovr.setGroupOrder(kind, ids)
    }
    if (carry) { MoveDialog(g.name, current.map { it.name }, pos, onDone = { to -> placeAt(to); carry = false; onChanged(true) }, onCancel = { carry = false }); return }
    val pick = onPick ?: if (pos >= 0) ({ carry = true }) else null
    // owner 30.12.2026: holding OK on a group in TV, Movies and Series gives the same menu as Settings › Grupe i kanali —
    // Pomjeri (the group shakes, ▲▼, OK leaves it), Sakrij, Zaključaj, Preimenuj, Obriši (own groups only, with a question)
    var delAsk by remember { mutableStateOf(false) }
    if (Nd.on) {
        if (delAsk) {
            NdActionMenu(trf("Obrisati grupu %s?", g.name), listOf(
                NdAction(R.drawable.lc_x, tr("Odustani")) { delAsk = false },
                NdAction(R.drawable.lc_trash_2, tr("Obriši")) { ovr.deleteGroup(g.id); delAsk = false; onChanged(true); Nd.say(tr("Obrisano")) },
            ), focus = 0) { delAsk = false }
            return
        }
        // the menu closes itself before an action runs: the options stay open only for an action that shows its own window next
        var closing by remember { mutableStateOf(false) }
        LaunchedEffect(closing) { if (closing) { androidx.compose.runtime.withFrameNanos { }; if (!rename && !setup && !delAsk && !carry) onDismiss(); closing = false } }
        if (closing) return
        val hidden = ovr.isHidden(kind, g.id); val lk = ovr.isLocked(kind, g.id)
        val move: (() -> Unit)? = if (pos >= 0 && current.size > 1) (onRearrange ?: pick) else null
        NdActionMenu(g.name, listOfNotNull(
            move?.let { m -> NdAction(R.drawable.lc_grip_vertical, tr("Pomjeri")) { m() } },
            NdAction(if (hidden) R.drawable.lc_eye else R.drawable.lc_eye_off, tr(if (hidden) "Prikaži" else "Sakrij")) { ovr.toggleHidden(kind, g.id); onChanged(true) },
            NdAction(if (lk) R.drawable.lc_lock_open else R.drawable.lc_lock, tr(if (lk) "Otključaj" else "Zaključaj PIN-om")) {
                if (!Lock.hasPin()) setup = true else { ovr.toggleLocked(kind, g.id); onChanged(true) } },
            NdAction(R.drawable.lc_pencil, tr("Preimenuj")) { rename = true },
            if (custom) NdAction(R.drawable.lc_trash_2, tr("Obriši")) { delAsk = true } else null,
        ), focus = 0, onDismiss = { closing = true })
        return
    }
    val top = onTop ?: if (pos >= 0) ({ placeAt(0); onChanged(true) }) else null
    val bottom = onBottom ?: if (pos >= 0) ({ placeAt(current.lastIndex); onChanged(true) }) else null
    Popup(g.name, onDismiss) {
        if (pos >= 0) T("${pos + 1} / ${current.size}", 13.sp, C.Muted)
        if (onRearrange != null && pos >= 0 && current.size > 1) {
            // owner 30.11.: one entry — the group then shivers on the rotor and is moved with the remote only
            OptionRow("Promijeni raspored", R.drawable.lc_hand_grab, sub = "▲▼ jedno mjesto · ◀ na vrh · ▶ na dno · OK sačuvaj") { onRearrange() }
        } else {
        pick?.let { OptionRow("Uzmi i pomjeri", R.drawable.lc_hand_grab, sub = "▲ ▼ pa OK (drži za brže)", color = C.Amber) { it() } }
        top?.let { OptionRow("Na sam vrh", R.drawable.lc_chevrons_up) { it() } }
        bottom?.let { OptionRow("Na sam kraj", R.drawable.lc_chevrons_down) { it() } }
        onPosition?.let { OptionRow("Na poziciju…", R.drawable.lc_hash) { it() } }
        OptionRow("Pomjeri gore", R.drawable.lc_arrow_up) {
            if (pos <= 0) Toast.makeText(ctx, tr("Grupa je već prva"), Toast.LENGTH_SHORT).show()
            else { ovr.moveGroup(kind, current, g.id, -1); onChanged(false) }
        }
        OptionRow("Pomjeri dolje", R.drawable.lc_arrow_down) {
            if (pos < 0 || pos >= current.lastIndex) Toast.makeText(ctx, tr("Grupa je već zadnja"), Toast.LENGTH_SHORT).show()
            else { ovr.moveGroup(kind, current, g.id, 1); onChanged(false) }
        }
        }
        OptionRow("Preimenuj", R.drawable.lc_pencil) { rename = true }
        OptionRow(if (ovr.isHidden(kind, g.id)) "Prikaži grupu" else if (custom) "Sakrij grupu" else "Sakrij / izbriši grupu", R.drawable.lc_eye_off) { ovr.toggleHidden(kind, g.id); onChanged(true) }
        OptionRow(if (ovr.isLocked(kind, g.id)) "Otključaj (ukloni PIN)" else "Zaključaj PIN-om (4 broja)", R.drawable.lc_lock,
            sub = "Za kanale koje djeca ne smiju gledati") {
            if (!Lock.hasPin()) setup = true else { ovr.toggleLocked(kind, g.id); onChanged(true) }
        }
        if (custom) OptionRow("Obriši grupu", R.drawable.lc_trash_2, color = C.Danger) { ovr.deleteGroup(g.id); onChanged(true) }
    }
}

/**
 * Carry one item (channel or group) to its place: ▲ ▼ move it (hold to go fast), OK puts it down, Back cancels.
 * Shows the neighbours around it so you see where it lands.
 */
@Composable
fun MoveDialog(name: String, names: List<String>, from: Int, onDone: (Int) -> Unit, onCancel: () -> Unit) {
    var at by remember { mutableIntStateOf(from.coerceAtLeast(0)) }
    val fr = remember { FocusRequester() }
    val order = remember(at) { names.toMutableList().also { if (from in it.indices) { val x = it.removeAt(from); it.add(at.coerceIn(0, it.size), x) } } }
    Popup(trf("Pomjeranje: %s", name), onCancel, width = 640.dp) {
        T("▲ ▼ pomjeraš (drži za brže) · OK spusti · Nazad odustani", 13.sp, C.Muted, maxLines = 2)
        Column(Modifier.fillMaxWidth().focusRequester(fr).focusable().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (e.key) {
                Key.DirectionUp -> { at = (at - 1).coerceAtLeast(0); true }
                Key.DirectionDown -> { at = (at + 1).coerceAtMost(names.lastIndex); true }
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { onDone(at); true }
                else -> false
            }
        }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (i in (at - 3)..(at + 3)) {
                val n = order.getOrNull(i)
                val me = i == at
                Row(Modifier.fillMaxWidth().height(40.dp).clip(Rnd(10.dp)).background(if (me) C.Amber.copy(alpha = 0.25f) else if (n != null) C.Card else Color.Transparent)
                    .then(if (me) Modifier.border(2.dp, C.Amber, Rnd(10.dp)) else Modifier).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (n != null) {
                        T("${i + 1}", 13.sp, C.Muted, modifier = Modifier.width(40.dp))
                        if (me) Ico(R.drawable.lc_hand_grab, 16.dp, C.Amber)
                        T(n, 15.sp, if (me) C.Text else C.Soft, if (me) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            T(trf("Pozicija %s od %s", at + 1, names.size), 14.sp, C.Amber, FontWeight.SemiBold)
        }
    }
    LaunchedEffect(Unit) { fr.tryFocus() }
}

/** Options of a favourites list. */
@Composable
private fun FavListOptions(g: GroupRef, onDismiss: () -> Unit, onChanged: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val id = favListId(g.cat.id)
    var rename by remember { mutableStateOf(false) }
    var del by remember { mutableStateOf(false) }
    val lists = Favs.lists(ctx)
    val pos = lists.indexOfFirst { it.id == id }
    if (rename) { TextDialog("Preimenuj listu", "Novi naziv", lists.getOrNull(pos)?.name ?: "", onDismiss = { rename = false }) { n -> if (n.isNotBlank()) Favs.renameList(ctx, id, n); rename = false; onChanged(true) }; return }
    if (del) {
        Popup("Obrisati listu?", onDismiss = { del = false }) {
            T("Kanali ostaju u playlisti, briše se samo ova lista favorita.", 14.sp, C.Soft, maxLines = 3)
            OptionRow("Da, obriši listu", R.drawable.lc_trash_2, color = C.Danger) { Favs.deleteList(ctx, id); del = false; onChanged(true) }
            OptionRow("Odustani", R.drawable.lc_x) { del = false }
        }
        return
    }
    Popup(g.cat.name, onDismiss) {
        if (pos >= 0) T("${pos + 1} / ${lists.size}", 13.sp, C.Muted)
        OptionRow("Pomjeri gore", R.drawable.lc_arrow_up) { if (pos > 0) { Favs.moveList(ctx, id, -1); onChanged(false) } }
        OptionRow("Pomjeri dolje", R.drawable.lc_arrow_down) { if (pos in 0 until lists.lastIndex) { Favs.moveList(ctx, id, 1); onChanged(false) } }
        OptionRow("Preimenuj", R.drawable.lc_pencil) { rename = true }
        if (lists.size > 1) OptionRow("Obriši listu", R.drawable.lc_trash_2, color = C.Danger) { del = true }
    }
}

fun playChannels(nav: Nav, list: List<Channel>, index: Int) {
    Preview.stop()
    nav.push(Screen.Player(list.map { PlayItem(it.name, it.url, it.logo, "${it.num}", it) }, index, live = true))
}

private const val MC_TV = "PRETORIAN / TV"  // i18n-ignore

@Composable
private fun ChannelList(g: GroupRef, nav: Nav, gate: PinGate, rows: Load<List<GRow>>, enterTick: Int = 0, onFocusCh: (Channel) -> Unit = {}, onBackToGroups: () -> Unit, onChanged: () -> Unit, focusOnStart: Boolean = false,
                        side: (@Composable (Channel?) -> Unit)? = null) {
    val ctx = LocalContext.current
    var listRev by remember { mutableIntStateOf(0) }
    val isFav = g.pid == null
    val state by load(g.key, listRev, Favs.rev, keep = true) { channelsOf(ctx, g) }
    var menu by remember { mutableStateOf<Channel?>(null) }
    var menuUrl by remember { mutableStateOf<String?>(null) }
    var favAsk by remember { mutableStateOf<Channel?>(null) }
    var clearAllAsk by remember { mutableStateOf(false) }
    val chRearr = remember { Rearrange() }
    var favMove by remember { mutableStateOf<Channel?>(null) }
    var lastUrl by remember { mutableStateOf<String?>(null) }
    /** after a channel left the list: the row that took its place gets the focus */
    var refocusAt by remember { mutableIntStateOf(-1) }
    // spec 09 — Favourites edit mode: long OK enters it, OK picks up / drops a channel, ▲▼ move it (saved at once), Back leaves
    var edit by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<String?>(null) }
    var lastMoveAt by remember { mutableStateOf(0L) }
    var recentAsk by remember { mutableStateOf<Channel?>(null) }
    var quickMenu by remember { mutableStateOf<Channel?>(null) }
    val favEditable = isFavGroup(g.cat.id)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.activity.compose.BackHandler(enabled = edit) { picked = null; edit = false; listRev++ }
    val cWrap = remember { Wrap() }
    val cState = rememberLazyListState()
    val chFr = remember { FocusRequester() }
    WrapEffect(cWrap, cState)
    val chRotorFr = remember { FocusRequester() }
    var rotSel by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().padding(start = 6.dp, end = 6.dp, top = 6.dp)) {
        when (val s = state) {
            is Load.Loading -> Loading("Učitavam kanale…")
            is Load.Err -> Message("Kanali se nisu učitali", s.message)
            is Load.Ok -> {
                // Favourites: a removed channel stays in place, dimmed, until you leave the list. Rows never vanish under the
                // focus — Compose 1.7 crashes ("Release should only be called once") when a focused / pinned row is removed.
                val raw = s.value
                val list = if (favEditable) rememberFrozen(g.key + "#" + enterTick, raw) else raw
                val gone = if (favEditable) list.filter { c -> raw.none { it.url == c.url } }.map { it.url }.toSet() else emptySet()
                fun focusAt(i: Int) { list.getOrNull(i)?.let { rotSel = it.url }; scope.launch { delay(40); chRotorFr.tryFocus() } }
                // 2.8.0: cached lamps show at once; the whole group is checked in the background, focused channel first
                DisposableEffect(g.key, raw.size) { ChannelHealth.schedule(raw); onDispose { ChannelHealth.leave() } }
                if (list.isEmpty()) {
                    if (g.cat.id == RECENT_GROUP) Message("Još nema gledanih kanala.", "Kanali koje gledaš pojavit će se ovdje · Back za grupe")
                    else Message(if (isFav) "Nema favorita" else "Grupa je prazna",
                        if (isFav) "Dodaj kanal u favorite preko opcija kanala · Back za grupe" else "Kanale možeš prebaciti ovamo preko opcija kanala")
                } else {
                    if (edit) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Ico(R.drawable.lc_hand_grab, 16.dp, Color.White)
                        T(if (picked == null) "Uređivanje · OK uzmi kanal · Back gotovo" else "▲▼ pomjeri · OK spusti", 13.sp, Color(0xFFDDE1E6))
                    }
                    // ROTARY 2027 (owner 29.11.): the channels are the shared rotor too — number, logo, name; the fixed selector in the middle
                    // ROTOR 17: the rows are built once per list (not on every key press). Before, every UP/DOWN rebuilt
                    // all rows and parsed the whole override JSON once PER CHANNEL on the UI thread (Ovr(...) per row).
                    val previewUrl = PreviewSel.ch?.url
                    val items = remember(list, gone, previewUrl, quickMenu, menuUrl) {
                      val ovrs = HashMap<String, Ovr>()
                      list.mapIndexed { i, ch ->
                        val pid = ch.pid.ifBlank { g.pid ?: Store.active(ctx)?.id ?: "" }
                        val locked = ovrs.getOrPut(pid) { Ovr(ctx, pid) }.isChLocked(ch)
                        RotorItem(ch.url, "%02d   ".format(i + 1) + ch.name + if (ch.url in gone) " · " + tr("Uklonjeno · dugi OK vrati") else "",  // i18n-ignore
                            lead = { d -> Box(if (Nd.on) Modifier.size(d * 1.4f, d * .9f) else Modifier.size(d), contentAlignment = Alignment.Center) { ChannelLogo(ch.logo, ch.name, fill = true) } },
                            value = listOfNotNull(qualityTag(ch.name), if (locked) "PIN" else null).joinToString(" ").ifBlank { null },  // i18n-ignore
                            badge = previewUrl == ch.url)
                      } + listOfNotNull(
                          // owner 30.11.: the last row of Recently watched / a favourites list empties the whole list (after a question)
                          when {
                              list.isEmpty() -> null
                              g.cat.id == RECENT_GROUP -> RotorItem(CLEAR_ROW, tr("Obriši listu"), R.drawable.lc_trash_2)
                              isFavGroup(g.cat.id) -> RotorItem(CLEAR_ROW, tr("Ukloni sve iz favorita"), R.drawable.lc_trash_2)
                              else -> null
                          })
                    }
                    LaunchedEffect(rotSel) { list.firstOrNull { it.url == rotSel }?.let { lastUrl = it.url; if (!edit) onFocusCh(it) } }
                    androidx.compose.runtime.CompositionLocalProvider(LocalNdSidePlain provides true) {
                    Rotor(chRearr.apply(items), chRearr.id ?: rotSel, focusRequester = chRotorFr, autoFocus = false, rowsWidth = if (side != null) (if (Nd.on) .43f else .34f) else .80f, round = true,
                        modifier = chRearr.keys(),
                        title = if (Nd.on) null else MC_TV + " / " + g.cat.name,   // owner 29.12.: the header already says it
                        onSelect = { ri -> rotSel = ri.id },
                        onActivate = { ri ->
                            if (ri.id == CLEAR_ROW) { clearAllAsk = true; return@Rotor }
                            val i = list.indexOfFirst { it.url == ri.id }; val ch = list.getOrNull(i) ?: return@Rotor
                            if (ch.url in gone) return@Rotor
                            if (edit) { if (list.size > 1) { menuUrl = ch.url; favMove = ch }; return@Rotor }
                            val ovr = Ovr(ctx, ch.pid.ifBlank { g.pid ?: Store.active(ctx)?.id ?: "" })
                            // NEW DAWN (approved): the first OK plays in the small window, moving never switches it, OK on the
                            // channel that already plays opens it full screen. One connection: the preview is closed before.
                            if (Nd.on && PreviewSel.ch?.url != ch.url) {
                                gate.run("c:${ch.url}", ovr.isChLocked(ch)) { PreviewSel.ch = ch; ovr.countWatch(ch) }
                                return@Rotor
                            }
                            gate.run("c:${ch.url}", ovr.isChLocked(ch)) {
                                if (!Nd.on) ovr.countWatch(ch)
                                TvMemory.channel = i; TvMemory.group = g
                                // owner reference (LISTA KANALA – FINAL): OK watches the channel full screen at once
                                TvMemory.restore = true
                                val live = list.filter { it.url !in gone }
                                playChannels(nav, live, live.indexOfFirst { it.url == ch.url }.coerceAtLeast(0))
                            }
                        },
                        onLong = { ri ->
                            val ch = list.firstOrNull { it.url == ri.id } ?: return@Rotor
                            if (favEditable && ch.url in gone) {
                                Favs.toggle(favListId(g.cat.id), ch)
                                android.widget.Toast.makeText(ctx, tr("Vraćeno u favorite"), android.widget.Toast.LENGTH_SHORT).show()
                            } else if (!edit) { menuUrl = ch.url; quickMenu = ch }
                        },
                        onLeft = { if (!edit) onBackToGroups(); true },
                        side = side?.let { sd -> { ri -> sd(list.firstOrNull { it.url == ri.id }) } },
                    )
                    }
                }
                // the options under the preview come back here explicitly: the channel in the preview, else the last row, else the first
                val dockScope = rememberCoroutineScope()
                DisposableEffect(list) {
                    val mine: () -> Unit = {
                        val i = list.indexOfFirst { it.url == PreviewSel.ch?.url }.takeIf { it >= 0 }
                            ?: list.indexOfFirst { it.url == lastUrl }.takeIf { it >= 0 } ?: 0
                        TvFocus.log("toList index=$i of ${list.size}")
                        if (list.isNotEmpty()) {
                            Chrome.inRail = false   // a stale "in the menu rail" mark must never block this
                            focusAt(i)
                            // second try if the first did not land (row not laid out yet)
                            dockScope.launch {
                                delay(300)
                                if (TvFocus.inDock) { TvFocus.log("retry focus $i"); Chrome.inRail = false; focusAt(i) }
                            }
                        }
                    }
                    TvFocus.toList = mine
                    onDispose { if (TvFocus.toList === mine) TvFocus.toList = null }
                }
                LaunchedEffect(list) {
                    if (TvMemory.group?.key == g.key && TvMemory.channel > list.lastIndex) TvMemory.channel = list.lastIndex.coerceAtLeast(0)
                    if (refocusAt >= 0 && list.isNotEmpty()) { val t = refocusAt.coerceIn(0, list.lastIndex); refocusAt = -1; focusAt(t) }
                    // back from the player: focus the channel that was playing (once)
                    if (TvMemory.restore && TvMemory.channel >= 0) { TvMemory.restore = false; focusAt(TvMemory.channel.coerceAtMost(list.lastIndex)) }
                }
                // New Dawn: the list appears only after OK on a group, so it takes the focus as soon as it is there
                LaunchedEffect(list.isNotEmpty()) { if (focusOnStart && list.isNotEmpty()) focusAt(TvMemory.channel.coerceIn(0, list.lastIndex)) }
                // OK on a group: the focus goes into its channels
                val enter0 = remember { enterTick }
                // the channels take focus only after OK on a group, never while the groups are being browsed
                LaunchedEffect(enterTick, list.isNotEmpty()) { if (enterTick != enter0 && list.isNotEmpty()) focusAt(TvMemory.channel.coerceIn(0, list.lastIndex)) }
                menu?.let { ch ->
                    val groups = (rows as? Load.Ok)?.value?.mapNotNull { (it as? GRow.Group)?.ref }
                        ?.filter { it.pid != null && it.pid == ch.pid.ifBlank { g.pid } && it.cat.id != ALL_GROUP }?.map { it.cat } ?: emptyList()
                    ChannelOptions(g, ch, list, groups, onDismiss = { menu = null }) { reload, close ->
                        listRev++
                        if (close) menu = null
                        if (reload) onChanged()
                    }
                }
                quickMenu?.let { ch ->
                    ChannelOptions(g, ch, list.filter { it.url !in gone }, emptyList(), onDismiss = { quickMenu = null }, quick = true,
                        onRearrange = if (g.cat.id == RECENT_GROUP) null else ({
                            val live = list.filter { it.url !in gone }
                            quickMenu = null
                            chRearr.start(ch.url, live.map { it.url }) { order ->
                                if (favEditable) Favs.setOrder(favListId(g.cat.id), order)
                                else Ovr(ctx, ch.pid.ifBlank { g.pid ?: Store.active(ctx)?.id ?: "" }).setChannelOrder(g.cat.id, order)
                                listRev++; onChanged()
                            }
                        }), ndExtra = if (g.cat.id == RECENT_GROUP) listOf(
                            NdAction(R.drawable.lc_x, tr("Ukloni iz historije")) { Recent.remove(ch.url); quickMenu = null; listRev++ },
                            NdAction(R.drawable.lc_trash_2, tr("Obriši historiju")) { Recent.clear(); clearPlayerChannelHistory(); quickMenu = null; onBackToGroups() },
                        ) else emptyList(), extra = {
                        if (g.cat.id == RECENT_GROUP) {
                            OptionRow("Ukloni iz historije", R.drawable.lc_x) { Recent.remove(ch.url); quickMenu = null; listRev++ }
                            OptionRow("Obriši historiju", R.drawable.lc_trash_2, color = C.Danger) { Recent.clear(); clearPlayerChannelHistory(); quickMenu = null; onBackToGroups() }
                        }
                    }) { reload, close ->
                        listRev++
                        if (close) quickMenu = null
                        if (reload) onChanged()
                    }
                }
                if (clearAllAsk) Popup(tr(if (g.cat.id == RECENT_GROUP) "Obrisati Nedavno gledano?" else "Ukloniti sve iz favorita?"), onDismiss = { clearAllAsk = false }) {
                    OptionRow("Odustani", R.drawable.lc_x) { clearAllAsk = false }
                    OptionRow(if (g.cat.id == RECENT_GROUP) "Obriši listu" else "Ukloni sve iz favorita", R.drawable.lc_trash_2, color = C.Danger) {
                        if (g.cat.id == RECENT_GROUP) { Recent.clear(); clearPlayerChannelHistory() } else Favs.clearList(favListId(g.cat.id))
                        clearAllAsk = false; listRev++; onBackToGroups()
                    }
                }
                favAsk?.let { ch ->
                    val inFavList = isFav || isFavGroup(g.cat.id)
                    Popup(ch.name, onDismiss = { favAsk = null }, width = 460.dp) {
                        if (favEditable) {
                            // inside a favourites list: no second question, the focus moves to the neighbour
                            OptionRow("Ukloni iz favorita", R.drawable.lc_star, color = C.Danger) {
                                val at = list.indexOfFirst { it.url == ch.url }
                                Favs.toggle(favListId(g.cat.id), ch)
                                android.widget.Toast.makeText(ctx, tr("Uklonjeno iz favorita"), android.widget.Toast.LENGTH_SHORT).show()
                                @Suppress("UNUSED_VARIABLE") val unusedAt = at
                                favAsk = null; listRev++
                            }
                            if (list.size > 1) OptionRow("Promijeni redoslijed", R.drawable.lc_hand_grab, sub = "OK uzmi · ▲ ▼ pomjeri · OK spusti") {
                                favAsk = null; favMove = ch  // 3.0.0.9: the same "Moving:" window as everywhere
                            }
                            return@Popup
                        }
                        if (inFavList && list.size > 1) OptionRow("Pomjeri", R.drawable.lc_hand_grab, sub = "▲ ▼ pa OK") { favAsk = null; favMove = ch }
                        T("Ukloniti kanal iz favorita?", 15.sp, C.Soft)
                        OptionRow("Da, ukloni", R.drawable.lc_star, color = C.Danger) {
                            Favs.lists(ctx).forEach { l -> if (Favs.contains(l.id, ch)) Favs.toggle(l.id, ch) }
                            android.widget.Toast.makeText(ctx, tr("Uklonjeno iz favorita"), android.widget.Toast.LENGTH_SHORT).show()
                            favAsk = null; listRev++
                        }
                        OptionRow("Ne", R.drawable.lc_x) { favAsk = null }
                    }
                }
                recentAsk?.let { ch ->
                    Popup(ch.name, onDismiss = { recentAsk = null }, width = 460.dp) {
                        OptionRow("Ukloni iz historije", R.drawable.lc_x) { Recent.remove(ch.url); recentAsk = null; listRev++ }
                        OptionRow("Obriši historiju", R.drawable.lc_trash_2, color = C.Danger) { Recent.clear(); clearPlayerChannelHistory(); recentAsk = null; onBackToGroups() }
                    }
                }
                favMove?.let { ch ->
                    val from = list.indexOfFirst { it.url == ch.url }
                    MoveDialog(ch.name, list.map { it.name }, from, onDone = { to ->
                        val id = if (isFavGroup(g.cat.id)) favListId(g.cat.id) else Favs.mainId(ctx)
                        val d = to - from
                        repeat(kotlin.math.abs(d)) { Favs.move(id, ch, if (d > 0) 1 else -1) }
                        favMove = null; listRev++
                    }, onCancel = { favMove = null })
                }
                // after the options close, the focus stays on that channel
                LaunchedEffect(menu, favAsk, favMove, quickMenu) { if (menu == null && favAsk == null && favMove == null && quickMenu == null && menuUrl != null) { delay(60); chRotorFr.tryFocus() } }
            }
        }
    }
}

/** One favourites list only (owner, 2.5.4): adding / removing happens at once, with a short note; no list to choose. */
@Composable
fun FavPicker(ch: Channel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(ch.url) {
        val added = Favs.flip(ctx, ch)
        Toast.makeText(ctx, tr(if (added) "Dodano u favorite" else "Uklonjeno iz favorita"), Toast.LENGTH_SHORT).show()
        onDismiss()
    }
}

/** Options of one channel: favourites, order, group, name, hide, lock. */
@Composable
fun ChannelOptions(g: GroupRef, ch: Channel, list: List<Channel>, groups: List<Category>,
                   onDismiss: () -> Unit, quick: Boolean = false, extra: (@Composable () -> Unit)? = null,
                   onRearrange: (() -> Unit)? = null, ndExtra: List<NdAction> = emptyList(),
                   onChanged: (reload: Boolean, close: Boolean) -> Unit) {
    val ctx = LocalContext.current
    val favId = if (g.pid == null) favListId(g.cat.id) else null
    // favourites keep no playlist id: their hide / lock / name belong to the active playlist
    val ovr = remember(ch.pid, g.pid) { Ovr(ctx, ch.pid.ifBlank { g.pid ?: Store.active(ctx)?.id ?: "" }) }
    var mode by remember { mutableStateOf("menu") }
    val pos = list.indexOfFirst { it.url == ch.url }
    // whole new order of the group (or favourites list) with this channel at [to]
    fun placeAt(to: Int) {
        if (pos < 0) return
        if (favId != null) { var cur = list.indexOfFirst { it.url == ch.url }; while (cur != to) { val d = if (to < cur) -1 else 1; Favs.move(favId, ch, d); cur += d } }
        else { val urls = list.map { it.url }.toMutableList(); urls.removeAt(pos); urls.add(to.coerceIn(0, urls.size), ch.url); ovr.setChannelOrder(g.cat.id, urls) }
    }
    when (mode) {
        "carry" -> {
            MoveDialog(ovr.chName(ch), list.map { it.name }, pos, onDone = { to -> placeAt(to); onChanged(true, true) }, onCancel = { mode = "menu" })
            return
        }
        "fav" -> { FavPicker(ch) { mode = "menu"; onChanged(false, false) }; return }
        "rename" -> { TextDialog("Preimenuj kanal", "Novi naziv", ch.name, onDismiss = { mode = "menu" }) { n ->
            if (n.isNotBlank()) { if (favId != null) Favs.rename(favId, ch, n) else ovr.renameChannel(ch, n) }; onChanged(true, true) }; return }
        "epgshift" -> { EpgShiftPopup(ch) { mode = "menu" }; return }
        "info" -> {
            Popup("Informacije o kanalu", onDismiss = { mode = "menu" }) {
                OptionRow("Naziv", R.drawable.lc_tv, value = ch.name) {}
                OptionRow("Grupa", R.drawable.lc_layers, value = g.cat.name) {}
                OptionRow("Playlista", R.drawable.lc_list, value = Store.byId(ctx, ch.pid.ifBlank { g.pid })?.name ?: "—") {}
                OptionRow("Broj", R.drawable.lc_list, value = "${ch.num}") {}
                OptionRow("EPG ID", R.drawable.lc_clock, value = ch.epg ?: tr("Nema")) {}
                OptionRow("Vrsta strima", R.drawable.lc_file_video, value = when {
                    ch.url.contains(".m3u8") -> "HLS (.m3u8)"; ch.url.contains(".ts") -> "MPEG-TS (.ts)"; else -> tr("Direktni strim") }) {}
                OptionRow("Kvalitet po nazivu", R.drawable.lc_monitor, value = qualityOf(ch.name) ?: tr("Nije naveden")) {}
                OptionRow("Server", R.drawable.lc_globe, value = try { java.net.URL(ch.url).host } catch (e: Exception) { "—" }) {}
                OptionRow("Zaključan", R.drawable.lc_lock, value = tr(if (ovr.isChLocked(ch)) "Da" else "Ne")) {}
            }
            return
        }
        "delete" -> {
            Popup("Izbrisati kanal?", onDismiss = { mode = "menu" }) {
                T(trf("Kanal \"%s\" nestaje iz liste. Vraćaš ga u Postavke › Grupe i kanali › Vrati sakrivene kanale.", ch.name), 14.sp, C.Soft, maxLines = 3)
                OptionRow("Da, izbriši iz liste", R.drawable.lc_trash_2, color = C.Danger) { if (!ovr.isChHidden(ch)) ovr.toggleChHidden(ch); onChanged(true, true) }
                OptionRow("Odustani", R.drawable.lc_x) { mode = "menu" }
            }
            return
        }
        "pin" -> { PinSetupDialog(onDismiss = { mode = "menu" }) { ovr.toggleChLocked(ch); onChanged(false, true) }; return }
        "newgroup" -> { TextDialog("Nova grupa", "Naziv nove grupe", onDismiss = { mode = "move" }) { n ->
            if (n.isNotBlank()) { val ng = ovr.addGroup(n); ovr.moveChannelTo(ch, ng.id) }; onChanged(true, true) }; return }
        "move" -> {
            Popup("Premjesti u grupu", onDismiss = { mode = "menu" }) {
                OptionRow("Nova grupa…", R.drawable.lc_plus) { mode = "newgroup" }
                groups.filter { it.id != g.cat.id }.forEach { target ->
                    OptionRow(target.name, R.drawable.lc_layers) {
                        ovr.moveChannelTo(ch, target.id)
                        Toast.makeText(ctx, trf("Premješteno u %s", target.name), Toast.LENGTH_SHORT).show()
                        onChanged(true, true)
                    }
                }
            }
            return
        }
    }
    // owner 30.12.2026: holding OK on a channel in TV gives the Settings menu (dark glass card): Pomjeri, Sakrij, Zaključaj,
    // Preimenuj, Favorit, Obriši (with a question); actions that open their own window keep this menu's state
    if (Nd.on && quick) {
        var closing by remember { mutableStateOf(false) }
        LaunchedEffect(closing) { if (closing) { androidx.compose.runtime.withFrameNanos { }; if (mode == "menu") onDismiss(); closing = false } }
        if (closing) return
        val inFav = if (favId != null) Favs.contains(favId, ch) else Favs.inAny(ctx, ch)
        val hid = ovr.isChHidden(ch); val lk = ovr.isChLocked(ch)
        val canMove = g.cat.id != ALL_GROUP && pos >= 0 && list.size > 1
        NdActionMenu(ovr.chName(ch), listOfNotNull(
            if (canMove) NdAction(R.drawable.lc_grip_vertical, tr("Pomjeri")) { if (onRearrange != null) onRearrange() else mode = "carry" } else null,
            NdAction(if (hid) R.drawable.lc_eye else R.drawable.lc_eye_off, tr(if (hid) "Prikaži" else "Sakrij")) { ovr.toggleChHidden(ch); Nd.say(tr("Spremljeno")); onChanged(true, true) },
            NdAction(if (lk) R.drawable.lc_lock_open else R.drawable.lc_lock, tr(if (lk) "Otključaj" else "Zaključaj PIN-om")) {
                if (!Lock.hasPin()) mode = "pin" else { ovr.toggleChLocked(ch); onChanged(true, true) } },
            NdAction(R.drawable.lc_pencil, tr("Preimenuj")) { mode = "rename" },
            NdAction(if (inFav) R.drawable.lc_star_filled else R.drawable.lc_star, tr(if (inFav) "Ukloni iz favorita" else "Dodaj u favorite")) {
                if (favId != null) Favs.toggle(favId, ch) else Favs.flip(ctx, ch)
                Nd.say(tr(if (inFav) "Uklonjeno iz favorita" else "Dodano u favorite")); onChanged(true, true) },
        ) + ndExtra + NdAction(R.drawable.lc_trash_2, tr("Obriši")) { mode = "delete" }, focus = 0, onDismiss = { closing = true })
        return
    }
    Popup(ch.name, onDismiss) {
        if (quick) {
            // 3.0.0.8: long OK on a channel, anywhere — the same menu in this order
            OptionRow(if (ovr.isChHidden(ch)) "Prikaži kanal" else "Sakrij kanal", R.drawable.lc_eye_off) {
                ovr.toggleChHidden(ch); Toast.makeText(ctx, tr("Spremljeno"), Toast.LENGTH_SHORT).show(); onChanged(true, true)
            }
            OptionRow(if (ovr.isChLocked(ch)) "Otključaj kanal" else "Zaključaj PIN-om (4 broja)", R.drawable.lc_lock) {
                if (!Lock.hasPin()) mode = "pin" else { ovr.toggleChLocked(ch); onChanged(true, true) }
            }
            OptionRow("Preimenuj kanal", R.drawable.lc_pencil) { mode = "rename" }
            if (g.cat.id != ALL_GROUP && pos >= 0 && list.size > 1) {
                // owner 30.11.: one entry — the channel then shivers on the rotor and is moved with the remote only
                if (onRearrange != null) OptionRow("Promijeni raspored", R.drawable.lc_hand_grab, sub = "▲▼ jedno mjesto · ◀ na vrh · ▶ na dno · OK sačuvaj") { onRearrange() }
                else {
                    OptionRow("Pomjeri", R.drawable.lc_hand_grab, sub = "▲ ▼ pa OK") { mode = "carry" }
                    OptionRow("Na sam vrh", R.drawable.lc_chevrons_up) { placeAt(0); onChanged(true, true) }
                    OptionRow("Na samo dno", R.drawable.lc_chevrons_down) { placeAt(list.lastIndex); onChanged(true, true) }
                }
            }
            val inFav = if (favId != null) Favs.contains(favId, ch) else Favs.inAny(ctx, ch)
            OptionRow(if (inFav) "Ukloni iz favorita" else "Dodaj u favorite", R.drawable.lc_star, color = if (inFav) C.Danger else C.Amber) {
                if (favId != null) Favs.toggle(favId, ch) else Favs.flip(ctx, ch)
                Toast.makeText(ctx, tr(if (inFav) "Uklonjeno iz favorita" else "Dodano u favorite"), Toast.LENGTH_SHORT).show()
                onChanged(true, true)
            }
            extra?.invoke()
            return@Popup
        }
        if (favId != null) {
            OptionRow("Ukloni iz ove liste", R.drawable.lc_star) {
                Favs.toggle(favId, ch); Toast.makeText(ctx, tr("Uklonjeno iz favorita"), Toast.LENGTH_SHORT).show(); onChanged(false, true)
            }
        } else OptionRow(if (Favs.inAny(ctx, ch)) "Ukloni iz favorita" else "Dodaj u favorite", R.drawable.lc_star, color = C.Amber) {
            val lists = Favs.lists(ctx)
            if (lists.size == 1 && !Favs.inAny(ctx, ch)) {
                Favs.toggle(lists[0].id, ch); Toast.makeText(ctx, tr("Dodano u favorite"), Toast.LENGTH_SHORT).show(); onChanged(false, true)
            } else mode = "fav"
        }
        if (g.cat.id != ALL_GROUP && pos >= 0) {
            OptionRow("Uzmi i pomjeri", R.drawable.lc_hand_grab, sub = "▲ ▼ voziš kanal (drži za brže), OK spušta", color = C.Amber) { mode = "carry" }
            OptionRow("Na sam vrh", R.drawable.lc_chevrons_up) { placeAt(0); onChanged(true, true) }
            OptionRow("Na samo dno", R.drawable.lc_chevrons_down) { placeAt(list.lastIndex); onChanged(true, true) }
            OptionRow("Pomjeri gore", R.drawable.lc_arrow_up) {
                if (favId != null) Favs.move(favId, ch, -1) else ovr.moveChannel(g.cat.id, list, ch, -1); onChanged(false, false)
            }
            OptionRow("Pomjeri dolje", R.drawable.lc_arrow_down) {
                if (favId != null) Favs.move(favId, ch, 1) else ovr.moveChannel(g.cat.id, list, ch, 1); onChanged(false, false)
            }
        }
        OptionRow("Preimenuj kanal", R.drawable.lc_pencil) { mode = "rename" }
        if (favId == null) {
            OptionRow("Premjesti u drugu grupu", R.drawable.lc_layers) { mode = "move" }
            OptionRow(if (ovr.isChHidden(ch)) "Prikaži kanal" else "Sakrij kanal", R.drawable.lc_eye_off) { ovr.toggleChHidden(ch); onChanged(true, true) }
            OptionRow(if (ovr.isChLocked(ch)) "Otključaj kanal" else "Zaključaj PIN-om (4 broja)", R.drawable.lc_lock) {
                if (!Lock.hasPin()) mode = "pin" else { ovr.toggleChLocked(ch); onChanged(false, true) }
            }
            OptionRow("Izbriši kanal", R.drawable.lc_trash_2, color = C.Danger) { mode = "delete" }
        }
        OptionRow("Pomak vremena", R.drawable.lc_clock, value = EpgShift.label(EpgShift.chMin(ch.url, ch.pid))) { mode = "epgshift" }
        OptionRow("Informacije o kanalu", R.drawable.lc_info) { mode = "info" }
    }
}

/** The guide of one channel runs early or late: move it by minutes or hours (kept for that channel). */
@Composable
fun EpgShiftPopup(ch: Channel, onDismiss: () -> Unit) {
    val cur = EpgShift.chMin(ch.url, ch.pid)
    Popup(tr("Pomak vremena") + " · " + ch.name, onDismiss) {
        // Phase D: the channel follows its playlist until you give it its own value (0 counts as its own)
        if (EpgShift.chOverride(ch.url) != null) OptionRow("Kao playlista", R.drawable.lc_list, value = EpgShift.label(EpgShift.plMin(ch.pid))) { EpgShift.setCh(ch.url, null); onDismiss() }
        listOf(0, 15, 30, 60, 120, 180, -15, -30, -60, -120, -180).forEach { m ->
            OptionRow(EpgShift.label(m), if (m == 0) R.drawable.lc_rotate_ccw else R.drawable.lc_clock, selected = m == cur, color = if (m == cur) C.Green else null) {
                EpgShift.setCh(ch.url, m); onDismiss()
            }
        }
    }
}

@Composable
fun ChannelLogo(url: String?, name: String, fill: Boolean = false) {
    val (w, h) = when (Look.rowSize) { 0 -> 50.dp to 30.dp; 2 -> 62.dp to 38.dp; else -> 56.dp to 34.dp }
    val src = rememberLogo(url, name, null)
    val clean = name.substringAfterLast('|').substringAfterLast(':').trim().ifBlank { name }
    val hue = (clean.hashCode() and 0x7fffffff) % 360
    val shown = src.url
    // owner 29.12.: NEW DAWN — the logo fills its box (the box is the whole slot of the row), clear and big
    Box((if (Nd.on && fill) Modifier.fillMaxSize() else Modifier.width(w).height(h)).clip(Rnd(8.dp))
        .background(if (shown != null) (if (C.IsLight) C.Text else Color(0xFF1C2230))
                    else Color.hsv(hue.toFloat(), 0.45f, if (C.IsLight) 0.85f else 0.38f)),
        contentAlignment = Alignment.Center) {
        if (shown != null) {
            AsyncImage(model = src.request, contentDescription = null, contentScale = ContentScale.Fit, onError = { src.failed(it.result.throwable) },
                modifier = Modifier.fillMaxSize().padding(if (Nd.on && fill) 1.dp else 4.dp))
        } else {
            val words = clean.split(' ', '-', '.').filter { it.isNotBlank() && it.first().isLetterOrDigit() }
            val initials = (if (words.size >= 2) words.take(3).joinToString("") { it.first().toString() } else clean.filter { it.isLetterOrDigit() }.take(3)).uppercase()
            T(initials, 12.sp, Color.White, FontWeight.Bold)
        }
    }
}

@Composable
fun NoPlaylist(nav: Nav) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val none = remember { Store.playlists(ctx).isEmpty() }
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        if (none) {
            Message("Nema playliste", "Dodaj Xtream Codes ili M3U playlistu")
            Button("Dodaj playlistu", R.drawable.lc_plus, primary = true, focusRequester = fr) { nav.push(Screen.AddPlaylist) }
        } else {
            // all playlists are switched off (Settings › Playlists)
            Message("Nijedna playlista nije aktivna", "Uključi playlistu u Postavke › Playliste")
            Button("Uključi playlistu", R.drawable.lc_list, primary = true, focusRequester = fr) { SettingsNav.section = "playlists"; nav.push(Screen.Settings) }
        }
    }
    LaunchedEffect(Unit) { fr.tryFocus() }
}

/** Settings › Groups and channels: order, names, hidden and locked groups for TV, movies and series. */
@Composable
fun GroupManager(nav: Nav) {
    BulkEditor(nav)
}

/** Small live picture of a channel; registers with [Preview] so the player can stop it first. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun PreviewBox(ch: Channel?, modifier: Modifier) {
    val ctx = LocalContext.current
    val player = remember { buildPlayer(ctx, preview = true) }
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var previewT0 by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    val curCh by androidx.compose.runtime.rememberUpdatedState(ch)
    // 3.0.0.9 (owner): the small picture could stop on some channels and stay frozen until opened full screen; it now has
    // its own watch: a stopped picture, an ended live stream or an error after it was playing → the SAME player reconnects
    // (still one connection), at most 3 times per channel; never after HTTP 458/429 (the provider is limiting)
    var realUrl by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var tries by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // 3.0.1.0 (audit): a generation number per channel start — a slow resolve or a reconnect of an older channel can never
    // put its stream into the box after you moved on; and nothing is done with a player that is already released
    val gen = remember { intArrayOf(0) }
    val disposed = remember { booleanArrayOf(false) }
    fun alive() = !disposed[0] && player !in Preview.released
    DisposableEffect(Unit) {
        Preview.player = player
        DiagCollect.session("preview", true)
        val l = object : androidx.media3.common.Player.Listener {
            override fun onRenderedFirstFrame() { if (!ready && previewT0 > 0) PerfLog.firstFrame("preview", android.os.SystemClock.elapsedRealtime() - previewT0, false); ready = true; ChannelHealth.mark(curCh?.url, true) }  // i18n-ignore
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                if (error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    // the live window moved on while the picture waited: jump to the live edge, no new connection logic
                    DiagEvents.add("recover", "preview behind live window, back to live · " + (curCh?.name ?: ""))  // i18n-ignore
                    try { player.seekToDefaultPosition(); player.prepare() } catch (_: Exception) {}
                    return
                }
                var c: Throwable? = error.cause; var code = 0
                while (c != null) { if (c is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) { code = c.responseCode; break }; c = c.cause }
                if (code == 458 || code == 429) {
                    // the provider is limiting: the same pause as the channel checks (one shared cooldown per account)
                    val u = realUrl ?: curCh?.url
                    if (u != null) try { ProbeGuard.cool(ProbeGuard.account(u), 10 * 60_000L, "preview HTTP $code") } catch (_: Throwable) {}  // i18n-ignore
                }
                if (ready && code != 458 && code != 429 && tries < 3) { retryTick++; return }
                failed = true; ready = false; ChannelHealth.mark(curCh?.url, false)
            }
            override fun onPlaybackStateChanged(state: Int) {
                // a live stream must not end; if it does while it was playing, reconnect
                if (state == androidx.media3.common.Player.STATE_ENDED && ready && tries < 3) retryTick++
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { ChannelHealth.previewOn = isPlaying || player.playbackState == androidx.media3.common.Player.STATE_BUFFERING }
        }
        player.addListener(l)
        // no background play: the preview stops when the app leaves the screen and starts again when it comes back
        val life = (ctx as? androidx.lifecycle.LifecycleOwner)?.lifecycle
        val lo = androidx.lifecycle.LifecycleEventObserver { _, e ->
            try {
                when (e) {
                    androidx.lifecycle.Lifecycle.Event.ON_STOP -> { player.pause(); player.stop() }
                    androidx.lifecycle.Lifecycle.Event.ON_START -> if (player.mediaItemCount > 0 && player.playbackState == androidx.media3.common.Player.STATE_IDLE) { player.prepare(); player.play() }
                    else -> {}
                }
            } catch (_: Exception) {}
        }
        life?.addObserver(lo)
        onDispose {
            disposed[0] = true; gen[0]++
            DiagCollect.session("preview", false); ChannelHealth.previewOn = false; life?.removeObserver(lo); player.removeListener(l)
            if (Preview.player === player) Preview.player = null
            // Preview.stop() may already have released this same instance (provider-safety handoff to fullscreen); a second release is harmless, never fatal
            DiagCollect.playerReleasing(player)
            try { player.release() } catch (_: Exception) {}
        }
    }
    LaunchedEffect(ch?.url) {
        ready = false; failed = false; realUrl = null; tries = 0
        val my = ++gen[0]
        val c = ch
        if (!alive()) return@LaunchedEffect
        if (c == null || (Ovr(ctx, c.pid).isChLocked(c) && !Lock.isOpen("c:${c.url}"))) { player.stop(); return@LaunchedEffect }
        player.stop()
        delay(250)   // while you move quickly over channels, only the one you stop on starts
        if (gen[0] != my || !alive()) return@LaunchedEffect
        Preview.player = player
        val real = try { Stalker.resolve(ctx, c.url) } catch (e: Exception) { if (gen[0] == my) failed = true; return@LaunchedEffect }
        if (gen[0] != my || curCh?.url != c.url || !alive()) { DiagCollect.inc("preview stale channel start prevented"); return@LaunchedEffect }  // i18n-ignore
        realUrl = real
        // 3.0: a probe never runs while the preview stream opens
        ChannelHealth.previewOn = true; previewT0 = android.os.SystemClock.elapsedRealtime(); DiagCollect.inc("preview channel starts")
        player.setMediaItem(androidx.media3.common.MediaItem.fromUri(real)); player.prepare(); player.playWhenReady = true
    }
    // reconnect of the small picture (asked by the error/ended listener or the stall watch below)
    LaunchedEffect(retryTick) {
        if (retryTick == 0) return@LaunchedEffect
        val real = realUrl ?: return@LaunchedEffect
        val c = curCh ?: return@LaunchedEffect
        val my = gen[0]
        if (!alive()) return@LaunchedEffect
        tries++
        DiagEvents.add("recover", "preview reconnect $tries/3 · " + c.name)  // i18n-ignore
        DiagCollect.inc("preview reconnects")  // i18n-ignore
        player.stop()
        delay(1500)
        if (gen[0] != my || curCh?.url != c.url || !alive()) return@LaunchedEffect
        player.setMediaItem(androidx.media3.common.MediaItem.fromUri(real)); player.prepare(); player.playWhenReady = true
    }
    // stall watch: only while the picture was shown and should be playing (the app on screen, not paused by Android)
    LaunchedEffect(ch?.url) {
        var last = -1L; var lastFrames = -1; var stuck = 0L; var good = 0L
        while (true) {
            delay(1000)
            if (!alive()) return@LaunchedEffect
            val state = player.playbackState
            val shouldPlay = ready && player.playWhenReady && (state == androidx.media3.common.Player.STATE_READY || state == androidx.media3.common.Player.STATE_BUFFERING)
            if (!shouldPlay) { stuck = 0; last = -1; lastFrames = -1; continue }
            val pos = player.currentPosition
            val frames = player.videoDecoderCounters?.renderedOutputBufferCount ?: -1
            val timeStuck = pos == last
            val picStuck = frames >= 0 && frames == lastFrames && state == androidx.media3.common.Player.STATE_READY
            stuck = if (last >= 0 && (timeStuck || picStuck)) stuck + 1000 else 0
            // after 2 minutes of normal play the reconnect budget is full again
            good = if (stuck == 0L) good + 1000 else 0
            if (good >= 120_000L && tries > 0) { tries = 0; good = 0 }
            last = pos; lastFrames = frames
            if (stuck >= 8000 && tries < 3) {
                stuck = 0; last = -1; lastFrames = -1
                DiagEvents.add("stall", "preview picture stopped · " + (ch?.name ?: ""))  // i18n-ignore
                retryTick++
            }
        }
    }
    Box(modifier.aspectRatio(16f / 9f).clip(Rnd(14.dp)).background(Color.Black)) {
        androidx.compose.ui.viewinterop.AndroidView(factory = { v ->
            androidx.media3.ui.PlayerView(v).apply {
                this.player = player; useController = false; isFocusable = false
                // a channel playing in the small picture keeps the TV awake (no Android screen saver either)
                keepScreenOn = true
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
        }, update = { v ->
            @Suppress("UNUSED_VARIABLE") val r = PreviewFmt.rev
            v.resizeMode = when (ch?.let { Prefs.long("fmt_v2_" + it.url.hashCode(), 0) }?.toInt() ?: 0) {
                3 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
                4 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                5 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                else -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
        }, modifier = Modifier.fillMaxSize())
        // until the picture is there: the channel logo and a small spinner, not a black box
        if (!ready && ch != null) Column(Modifier.fillMaxSize().background(C.Card), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
            ChannelLogo(ch.logo, ch.name)
            if (failed) T("Kanal trenutno ne radi", 12.sp, C.Muted)
            else androidx.compose.material3.CircularProgressIndicator(color = C.Red, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun EpgList(ch: Channel, limit: Int = 12, modifier: Modifier = Modifier, compact: Boolean = false) {
    val ctx = LocalContext.current
    // the list is not loaded again when a reminder changes: the focus stays on the show
    val st by load(ch.url, limit, EpgShift.rev) { Store.byId(ctx, ch.pid)?.let { Repo.epg(it, ch, limit) } ?: emptyList() }
    val remRev = Reminders.rev
    val sfRev = ShowFavs.rev
    val scopeSf = rememberCoroutineScope()
    when (val s = st) {
        is Load.Loading -> T("Učitavam program…", 13.sp, C.Muted)
        // no guide for this channel: nothing is shown (approved: missing EPG is never a warning)
        is Load.Err -> {}
        is Load.Ok -> if (s.value.isEmpty()) {
        } else {
            val nextStart = s.value.firstOrNull { it.start > System.currentTimeMillis() }?.start
            LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 8.dp)) {
            itemsIndexed(s.value, key = { _, e -> e.start }) { _, e ->
                val now = e.start <= System.currentTimeMillis() && e.end > System.currentTimeMillis()
                val next = e.start == nextStart
                val rem = remember(remRev) { Reminders.has(e.title, e.start) }
                Focusable(modifier = Modifier.fillMaxWidth().then(if (compact) Modifier.fillParentMaxHeight(1f / s.value.size.coerceAtLeast(1)) else Modifier), onClick = {
                    if (!now) {
                        val on = Reminders.toggle(Reminder("r${e.start}${e.title.hashCode()}", e.title, e.start, ch.url, ch.name, ch.logo, ch.pid, "tv"))
                        Toast.makeText(ctx, tr(if (on) "Podsjetnik postavljen" else "Podsjetnik uklonjen"), Toast.LENGTH_SHORT).show()
                    }
                }, onLongClick = {
                    // 3.0.2.4: long OK = remind me of every airing of this show on this channel
                    val on = ShowFavs.toggle(e.title, ch)
                    if (on) scopeSf.launch { try { ShowFavs.sync(ctx) } catch (_: Exception) {} }
                    Toast.makeText(ctx, tr(if (on) "Omiljena emisija: podsjetnik za svako emitovanje" else "Omiljena emisija uklonjena"), Toast.LENGTH_SHORT).show()
                }, normal = if (now) EpgLook.cell(C.CardFocus, true) else EpgLook.cell(C.Card), shape = Rnd(12.dp), zoom = 1.01f) { _ ->
                    Column(Modifier.fillMaxWidth().padding(if (compact) 8.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            T(e.times(), EpgLook.sp(if (compact) 11.sp else 12.sp), if (now) C.RedText else C.Muted, FontWeight.SemiBold)
                            if (now) Chip("SADA", C.Red, C.OnRed) else if (next) Chip("SLIJEDI", C.Card, C.Soft)
                            if (remember(sfRev) { ShowFavs.has(e.title, ch) }) Ico(R.drawable.lc_star_filled, 14.dp, C.Amber)
                            if (rem) { Ico(R.drawable.lc_bell, 14.dp, C.Amber); T("OK = ukloni podsjetnik", 11.sp, C.Amber) }
                            if (!now && !rem && Hints.always) T("OK = podsjeti me", 11.sp, C.Muted)
                        }
                        T(e.title, EpgLook.sp(if (compact) 13.sp else 18.sp), C.Text, FontWeight.SemiBold, maxLines = if (compact) 1 else 2)
                        if (now) {
                            Box(Modifier.fillMaxWidth().height(4.dp).clip(Rnd(2.dp)).background(C.CardHi)) {
                                Box(Modifier.fillMaxWidth(e.progress()).height(4.dp).background(C.Red))
                            }
                            if (!compact) cleanDesc(e.desc)?.let { T(it, 14.sp, C.Soft, maxLines = 5) }
                        } else if (!compact) cleanDesc(e.desc)?.let { T(it, 13.sp, C.Muted, maxLines = 4) }
                    }
                }
            }
        }
        }
    }
}

/** Red number badge. */
@Composable
fun Bell(count: Int) {
    if (count <= 0) return
    Box(Modifier.size(18.dp).clip(CircleShape).background(C.Danger), contentAlignment = Alignment.Center) {
        T(if (count > 99) "99" else "$count", 10.sp, Color.White, FontWeight.Bold)
    }
}

/** "HRT 1 FHD" → "FHD": the quality written in the channel's name, or null. */
private val QUALITY_RX = Regex("\\b(4K|UHD|FHD|HD|SD)\\b", RegexOption.IGNORE_CASE)
fun qualityTag(name: String): String? = QUALITY_RX.find(name)?.value?.uppercase()


/** Keeps the rows of a list in place while it is open: rows that left the source stay (shown as removed), new rows
 *  are added, the order follows the source. A fresh [key] (leaving and opening the list again) starts clean. */
@Composable
fun rememberFrozen(key: String, raw: List<Channel>): List<Channel> {
    val holder = remember(key) { arrayOfNulls<List<Channel>>(1) }
    val prev = holder[0]
    val out = if (prev == null) raw else {
        val now = raw.toMutableList()
        val urls = raw.map { it.url }.toHashSet()
        prev.forEachIndexed { i, c -> if (c.url !in urls) now.add(i.coerceAtMost(now.size), c) }
        now
    }
    holder[0] = out
    return out
}


/** Focus between the channel list and the options under the preview (TV browser). */
object TvFocus {
    @Volatile var toList: (() -> Unit)? = null
    var inDock by mutableStateOf(false)
    /** focus is on the first icon of the options row (◀ there goes back to the list) */
    @Volatile var dockFirst = false
    /** adb logcat -s MCFocus : every key while the options row has focus, and every jump back to the list */
    fun log(msg: String) { try { android.util.Log.d("MCFocus", msg) } catch (_: Throwable) {} }

    /** Called by MainActivity before Compose sees the key, so no focus rule inside Compose can swallow it. */
    fun onKey(e: android.view.KeyEvent): Boolean {
        if (!inDock) return false
        val go = toList
        log("key code=${e.keyCode} action=${e.action} first=$dockFirst hasList=${go != null}")
        if (go == null) return false
        val back = e.keyCode == android.view.KeyEvent.KEYCODE_BACK || e.keyCode == android.view.KeyEvent.KEYCODE_ESCAPE
        val left = e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT && dockFirst
        if (!back && !left) return false
        val fire = if (back) e.action == android.view.KeyEvent.ACTION_UP else e.action == android.view.KeyEvent.ACTION_DOWN
        if (fire) { log("to list (" + (if (back) "Back" else "Left") + ")"); go() }
        return true
    }
}


/** The right panel of the TV channel list: one-line channel title (fades after 15 characters) and the vertical EPG. */
@Composable
fun TvSideEpg(ch: Channel?) {
    val ctx = LocalContext.current
    // owner 29.12.: one font size (programme rows ~25 % bigger, the channel name only a little bigger), further right
    Column(Modifier.fillMaxSize().padding(start = if (Nd.on) 40.dp else 0.dp), verticalArrangement = Arrangement.Center) {
        if (ch == null) return@Column
        FadeTitle(ch.name, if (Nd.on) 22.sp else 30.sp)
        Spacer(Modifier.height(18.dp))
        val st by load(ch.url, EpgShift.rev) { Store.byId(ctx, ch.pid)?.let { Repo.epg(it, ch, 8) } ?: emptyList() }
        val now = System.currentTimeMillis()
        val list = (st as? Load.Ok)?.value.orEmpty().filter { it.end > now }.sortedBy { it.start }.take(5)
        if (list.isEmpty()) {
            T(if (st is Load.Loading) tr("Učitavam program…") else tr("EPG nije dostupan"), 15.sp, Rot.Soft)
            return@Column
        }
        val hm = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()) }
        list.forEachIndexed { i, e ->
            val cur = e.start <= now
            Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(hm.format(java.util.Date(e.start)) + " – " + hm.format(java.util.Date(e.end)), if (Nd.on) 20.sp else 16.sp,  // i18n-ignore
                        if (cur) Color.White else Rot.Soft, if (cur) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.width(140.dp), maxLines = 1)
                    T(e.title, if (Nd.on) 20.sp else 17.sp, if (cur) Color.White else Rot.Text.copy(alpha = .8f), if (cur) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1,
                        modifier = Modifier.weight(1f))
                }
                if (cur) Box(Modifier.padding(top = 7.dp).fillMaxWidth().height(3.dp).background(Color(0x33FFFFFF))) {
                    Box(Modifier.fillMaxWidth(e.progress(now)).fillMaxHeight().background(Color.White))
                }
            }
            if (i < list.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x22FFFFFF)))
        }
    }
}

/** One line only, fixed size: the name runs the full width of the panel (to the end of the EPG lines); only a name that
 *  does not fit fades out over its last stretch, right at the line's end (owner 30.11.) — never wraps, no "…". */
@Composable
fun FadeTitle(text: String, fs: androidx.compose.ui.unit.TextUnit) {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val style = androidx.compose.ui.text.TextStyle(fontFamily = Inter, fontSize = fs, fontWeight = FontWeight.SemiBold, color = Color.White)
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val dens = androidx.compose.ui.platform.LocalDensity.current
        val maxPx = with(dens) { maxWidth.toPx() }
        val fullPx = remember(text, fs) { measurer.measure(text, style, maxLines = 1, softWrap = false).size.width.toFloat() }
        val fades = fullPx > maxPx
        androidx.compose.material3.Text(text, style = style, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = text }
                .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    if (fades) drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(.86f to Color.Black, 1f to Color.Transparent,
                        startX = 0f, endX = size.width), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                })
    }
}

/** NEW DAWN group names (approved): UPPERCASE, a long name is cut at about 14 characters with "." */
fun ndGroupLabel(name: String, max: Int = 16): String {   // owner 29.12.: "RECENTLY WATCHED" (16) is the longest that stays whole
    val u = name.trim().uppercase()
    return if (u.length <= max) u else u.take(max - 1).trimEnd() + "."
}

/** NEW DAWN right side of the channel list: the small window (after the first OK), the focused channel's name with its
 *  quality, and its programme — at most three rows; without EPG one calm line. Focus never loads a stream. */
@Composable
fun NdTvSide(ch: Channel?) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        val playing = PreviewSel.ch
        // owner 29.12.: a slightly smaller window, so the programme below has room for several shows
        // owner 29.12.: the window sits at the right edge, the programme stays readable below it
        // owner 30.12.: the window a bit to the right and a bit smaller, so three programme lines always fit under it
        // owner 30.12.2026 (photo from the TV): four programme lines, down to the level of the last channels — the window a touch smaller
        Box(Modifier.align(Alignment.End).fillMaxWidth(.84f).aspectRatio(16f / 9f).ndGlass(false, 12.dp).background(Color(0x99000000)), contentAlignment = Alignment.Center) {
            if (playing != null) PreviewBox(playing, Modifier.fillMaxSize().clip(Rnd(12.dp)))
            else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                NdIcon(R.drawable.lc_play, 44.dp, Nd.Soft)
                Spacer(Modifier.height(8.dp))
                T("OK pušta kanal ovdje", 15.sp, Nd.Dim)
            }
            if (playing != null) Row(Modifier.align(Alignment.TopStart).padding(10.dp).clip(Rnd(6.dp)).background(Color(0x99000000)).padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(Nd.Red)); Spacer(Modifier.width(6.dp))
                T(tr("UŽIVO") + " · " + playing.name, 12.sp, Nd.Text, maxLines = 1)
            }
        }
        if (ch == null) return@Column
        // owner 29.12.: no channel name here (the list shows it) — the programme starts right under the window
        Spacer(Modifier.height(8.dp))
        val st by load(ch.url, EpgShift.rev) { Store.byId(ctx, ch.pid)?.let { Repo.epg(it, ch, 16) } ?: emptyList() }
        val now = System.currentTimeMillis()
        // owner 29.12.: now and the next two or three shows, not only one
        // owner 29.12.: never a cut programme line — only as many shows as fit below the window (at most four)
        val all = (st as? Load.Ok)?.value.orEmpty().filter { it.end > now }.sortedBy { it.start }.take(5)
        val hm = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()) }
        // owner 30.12.: always three lines of the same size; a missing show is a soft grey "no EPG" line, never an empty space
        // owner 30.12.2026: never a cut line — only as many programme rows as fit in the space under the window
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.align(Alignment.End).fillMaxWidth(.84f).weight(1f)) {
        // every row has a fixed height (30 dp, the running show 8 dp more for its bar), so the count is exact and nothing is cut
        val fit = ((maxHeight.value - 8f) / 28f).toInt().coerceIn(1, 5)   // owner 30.12.2026: now + at least three next
        Column {
        val list = all.take(fit)   // owner 30.12.: the current show and the ones after it, as many as fit
        Column {
        list.forEach { e ->
            val cur = e.start <= now
            Column(Modifier.fillMaxWidth().height(if (cur) 36.dp else 28.dp), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(hm.format(java.util.Date(e.start)), 16.sp, if (cur) Nd.Text else Nd.Dim, modifier = Modifier.width(64.dp))
                    T(e.title, 17.sp, if (cur) Nd.Text else Nd.Soft, if (cur) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, modifier = Modifier.weight(1f))
                }
                if (cur) Box(Modifier.padding(top = 4.dp, start = 64.dp).fillMaxWidth().height(3.dp).clip(Rnd(2.dp)).background(Color(0x33FFFFFF))) {
                    Box(Modifier.fillMaxWidth(e.progress(now)).fillMaxHeight().background(Nd.Red))
                }
            }
        }
        repeat(fit - list.size) {
            Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
                T("--:--", 16.sp, Color.White.copy(alpha = .3f), modifier = Modifier.width(64.dp))  // i18n-ignore
                T(if (st is Load.Loading) tr("Učitavam program…") else tr("Nema EPG-a za ovaj kanal"), 17.sp, Color.White.copy(alpha = .35f), maxLines = 1, modifier = Modifier.weight(1f))
            }
        }
        }
        }
        }
    }
}
