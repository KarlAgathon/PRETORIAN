@file:OptIn(ExperimentalFoundationApi::class)

package com.pretorian.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.launch
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_medium, FontWeight.SemiBold),
    Font(R.font.inter_medium, FontWeight.Bold),
)

/** Text that never runs outside its box: it ends with "…" when too long. */
@Composable
fun T(
    text: String,
    size: TextUnit = 14.sp,
    color: Color = C.Text,
    weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    align: TextAlign? = null,
) {
    Text(
        text = tr(text),
        modifier = modifier,
        style = TextStyle(fontFamily = Inter, fontSize = size * (Tune.textSize / 100f), color = color, fontWeight = Tune.font(weight), lineHeight = size * (Tune.textSize / 100f) * 1.35f),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        textAlign = align,
    )
}

/** Remote-friendly focusable box: accent frame + slight zoom when focused. */
@Composable
fun Focusable(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    shape: Shape = Rnd(14.dp),
    normal: Color = Color.Transparent,
    focused: Color? = null,
    zoom: Float = 1.03f,
    focusRequester: FocusRequester? = null,
    onFocus: (() -> Unit)? = null,
    onMenu: (() -> Unit)? = null,
    focusBorderColor: Color? = null,
    borderColor: Color? = null,
    content: @Composable BoxScope.(Boolean) -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val isFocused by src.collectIsFocusedAsState()
    LaunchedEffect(isFocused) { if (isFocused) onFocus?.invoke() }
    // Lite: no zoom animation on focus (lighter for weak boxes)
    // Izgled › Animacije: "Isključeno" = no zoom on focus, "Suptilno" = a short fade-like zoom (default)
    val scale by animateFloatAsState(if (isFocused && LookOpts.motion) zoom else 1f,
        animationSpec = androidx.compose.animation.core.tween(if (LookOpts.motion) 150 else 0), label = "zoom")
    var m = modifier
    if (focusRequester != null) m = m.focusRequester(focusRequester)
    val long0 = onMenu ?: onLongClick
    // 3.0.2.5 (owner: "added to My list", then removed by itself): one hold of OK reached both the key handler below and
    // combinedClickable's own long click — a toggle ran twice. A long press now acts once per hold.
    val lastLong = remember { longArrayOf(0L) }
    val long: (() -> Unit)? = long0?.let { f -> { val t = android.os.SystemClock.uptimeMillis(); if (t - lastLong[0] > 900L) { lastLong[0] = t; f() } } }
    if (long != null) {
        val fired = remember { booleanArrayOf(false) }
        m = m.onPreviewKeyEvent { e ->
            val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
            when {
                e.key == Key.Menu && e.type == KeyEventType.KeyUp -> { long(); true }
                // a new press: forget a hold whose release went to the menu window
                ok && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0 -> { fired[0] = false; false }
                // holding OK sends repeated key-downs: open the options once
                ok && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount > 0 -> {
                    if (!fired[0]) { fired[0] = true; long() }
                    true
                }
                ok && e.type == KeyEventType.KeyUp && fired[0] -> { fired[0] = false; true }
                else -> false
            }
        }
    }
    Box(
        m.graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .background(if (isFocused) (focused ?: C.CardFocus) else normal)
            .border(if (isFocused && focused == Silver.Focus) 1.dp else 1.5.dp, if (isFocused && focused == Silver.Focus) Color(0xE6FFFFFF) else if (isFocused) (focusBorderColor ?: Color(0xE6FFFFFF)) else (borderColor ?: Color.Transparent), shape)
            .combinedClickable(interactionSource = src, indication = null, onClick = onClick, onLongClick = long),
        content = { content(isFocused) },
    )
}

/** A monochrome icon; [id] is a Lucide drawable. */
@Composable
fun Ico(id: Int, size: Dp = 22.dp, tint: Color = C.Text) {
    Icon(painterResource(id), contentDescription = null, modifier = Modifier.size(size), tint = tint)
}

/** [template] in the app language with its %s filled in: trf("Sezona %s", 2). */
fun trf(template: String, vararg args: Any?): String = try { String.format(tr(template), *args) } catch (e: Exception) { template }

@Composable
fun Chip(text: String, bg: Color = C.Card, fg: Color = C.Text, border: Color? = null) {
    var m = Modifier.clip(Pill).background(bg)
    if (border != null) m = m.border(1.5.dp, border, Pill)
    Box(m.padding(horizontal = 11.dp, vertical = 5.dp)) { T(text, 13.sp, fg, FontWeight.Medium) }
}

@Composable
fun Button(text: String, icon: Int? = null, primary: Boolean = false, modifier: Modifier = Modifier,
           focusRequester: FocusRequester? = null, outline: Color? = null, onClick: () -> Unit) {
    // after a click the page may be rebuilt: focus comes back to this same button, never jumps to another menu
    val id = "btn:" + (icon?.toString() ?: text)
    val fr = setFocusFr(id, focusRequester)
    Focusable(
        modifier = modifier.height(48.dp).then(if (outline != null) Modifier.border(2.dp, outline, Rnd(14.dp)) else Modifier),
        onClick = {
            SetFocus.last = id; SetFocus.pending = true; onClick()
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (SetFocus.last == id) SetFocus.pending = false }, 1500)
        },
        onFocus = { SetFocus.last = id },
        focusRequester = fr,
        normal = if (primary) C.Red else C.Card,
        focused = if (primary) C.Red else C.CardHi,
    ) { _ ->
        Row(Modifier.align(Alignment.Center).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            val fg = if (primary) C.OnRed else C.Text
            if (icon != null) Ico(icon, 18.dp, fg)
            T(text, 15.sp, fg, FontWeight.SemiBold)
        }
    }
}

sealed class Load<out V> {
    object Loading : Load<Nothing>()
    data class Ok<V>(val value: V) : Load<V>()
    data class Err(val message: String) : Load<Nothing>()
}

/** Loads in the background. With [keep], a reload keeps showing the old result until the new one is ready
 *  (no flashing list, focus stays where it was). */
@Composable
fun <V> load(vararg keys: Any?, keep: Boolean = false, block: suspend () -> V): State<Load<V>> =
    produceState<Load<V>>(Load.Loading, *keys) {
        if (!keep || value !is Load.Ok) value = Load.Loading
        value = try { Load.Ok(block()) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }   // the screen was left: not an error to show
        catch (e: Exception) { Load.Err(e.message ?: e.javaClass.simpleName) }
    }

/** Focus a requester whose item may still be composing: tries a few times. */
suspend fun FocusRequester.tryFocus(attempts: Int = 12): Boolean {
    if (Chrome.inRail) return false          // the left menu keeps the focus while you move through it
    repeat(attempts) { i ->
        try { requestFocus(); if (i > 0) DiagII.focusResult(true, i + 1); return true } catch (_: Exception) {}
        kotlinx.coroutines.delay(40)
    }
    DiagII.focusResult(false, attempts)
    return false
}

@Composable
fun Loading(text: String = "Učitavam…") {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = C.Red, strokeWidth = 3.dp, modifier = Modifier.size(40.dp))
        if (text.isNotEmpty()) T(text, 15.sp, C.Muted, modifier = Modifier.padding(top = 14.dp))
    }
}

@Composable
fun Message(title: String, text: String? = null) {
    Column(Modifier.fillMaxSize().padding(40.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        T(title, 20.sp, C.Text, FontWeight.SemiBold, align = TextAlign.Center, maxLines = 2)
        if (text != null) T(text, 15.sp, C.Muted, modifier = Modifier.padding(top = 8.dp).fillMaxWidth(), align = TextAlign.Center, maxLines = 4)
    }
}

@Composable
fun Dot(color: Color, size: Dp = 8.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

/* ------------------------------------------------------------------ dialogs */

/**
 * A centred card over a darkened screen; Back closes it.
 * The OK press that opened it (holding OK) is still going on when the card appears: its repeats and
 * its release are swallowed, so the card stays open and nothing inside gets clicked by accident.
 */
/** Inside one of the four media icons (Subtitles, Audio, Playback, Picture): a Popup becomes the floating menu
 *  that always opens UPWARD from its icon (redesign spec 03), scrolls inside and closes with Back. */
val LocalUpward = androidx.compose.runtime.compositionLocalOf { false }

private class UpwardPosition(private val gapPx: Int) : androidx.compose.ui.window.PopupPositionProvider {
    override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize,
                                   layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize): androidx.compose.ui.unit.IntOffset {
        val x = anchorBounds.left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val y = (anchorBounds.top - popupContentSize.height - gapPx).coerceAtLeast(0)
        return androidx.compose.ui.unit.IntOffset(x, y)
    }
}

@Composable
private fun FloatMenu(title: String, onDismiss: () -> Unit, width: Dp, content: @Composable ColumnScope.() -> Unit) {
    val dens = androidx.compose.ui.platform.LocalDensity.current
    val conf = androidx.compose.ui.platform.LocalConfiguration.current
    val pos = remember { UpwardPosition(with(dens) { 14.dp.roundToPx() }) }
    val fr = remember { FocusRequester() }
    androidx.compose.ui.window.Popup(popupPositionProvider = pos, onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true)) {
        val armed = remember { booleanArrayOf(false) }
        Column(
            Modifier.widthIn(min = 300.dp, max = width.coerceAtMost(460.dp)).clip(Rnd(18.dp)).background(Color(0xF0142036))
                .border(1.dp, Color(0x29FFFFFF), Rnd(18.dp)).heightIn(max = (conf.screenHeightDp * 0.62f).dp)
                .onPreviewKeyEvent { e ->
                    val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                    if (!ok || armed[0]) return@onPreviewKeyEvent false
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) { armed[0] = true; false } else true
                }
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (title.isNotBlank()) T(title, 16.sp, Color.White, FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp, bottom = 2.dp))
            Column(Modifier.focusRequester(fr).focusGroup().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
        }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(40); try { fr.requestFocus() } catch (_: Exception) {} }
    }
}

@Composable
fun Popup(title: String, onDismiss: () -> Unit, width: Dp = 560.dp, content: @Composable ColumnScope.() -> Unit) {
    if (LocalUpward.current) { FloatMenu(title, onDismiss, width, content); return }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val armed = remember { booleanArrayOf(false) }
        Box(
            Modifier.fillMaxSize()
                .onPreviewKeyEvent { e ->
                    val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                    if (!ok || armed[0]) return@onPreviewKeyEvent false
                    // a fresh press arms the card; leftovers of the press that opened it are dropped
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) { armed[0] = true; false } else true
                },
        ) {
            // ROTARY 2027 (owner 29.11.): every menu window is the same rotary sheet — navy surface, the arc,
            // the focused choice in the middle, the others fading; the title in small capitals top-right
            Box(Modifier.fillMaxSize().background(if (Nd.on) androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color(0x99000000), Color(0x99000000)))
                else androidx.compose.ui.graphics.Brush.linearGradient(listOf(Rot.Bg1.copy(alpha = .97f), Rot.Bg2.copy(alpha = .97f)))))
            val frame: @Composable () -> Unit = { RotaryFrame(title = tr(title), widthFraction = .60f) { pad ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
            } }
            // NEW DAWN (owner 29.12.): a hold-OK menu is a small glass card over the dimmed screen (the list stays visible
            // behind it), title on top, every choice with its icon — not a separate full-screen page
            if (Nd.on) NdSheetFrame {
                Column(Modifier.align(Alignment.Center).widthIn(min = 460.dp, max = 860.dp).fillMaxWidth(.66f).heightIn(max = 560.dp).ndPanel(18.dp).padding(14.dp)) {
                    NdCutText(title, 20f, Nd.Text, FontWeight.SemiBold, Modifier.padding(start = 12.dp, top = 4.dp, bottom = 10.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Nd.Line))
                    Spacer(Modifier.height(6.dp))
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
                }
            } else frame()
            @Suppress("UNUSED_VARIABLE") val w = width
        }
    }
}

/** A full-screen sheet that holds ONE shared vertical Rotor (arc corner to corner, fixed frame at half height) —
 *  for menus that are a single rotor with an information panel (ROTOR 12 Subtitles). */
@Composable
fun RotorSheet(onDismiss: () -> Unit, bg: Int? = null, content: @Composable BoxScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val armed = remember { booleanArrayOf(false) }
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                if (!ok || armed[0]) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) { armed[0] = true; false } else true
            }
            // owner 30.11.: opaque — nothing of the page behind shows through the menu
            .background(if (Nd.on) androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF080A10), Color(0xFF0B0E15)))
                else androidx.compose.ui.graphics.Brush.linearGradient(listOf(Rot.Bg1, Rot.Bg2)))) {
            // NEW DAWN (owner 29.12.): menus stand away from the TV's edges and are as big as the rest of the app
            // owner 29.12.: one soft dark layer over a matching photo, no second box behind the text
            if (Nd.on) {
                // owner 30.12.2026 (approved mockup more_v2): a lighter photo, coloured icon tiles, everything 20 % smaller
                if (bg != null) { NdBackground(bg); Box(Modifier.fillMaxSize().background(Color(0x26000000))) }
                androidx.compose.runtime.CompositionLocalProvider(LocalNdSidePlain provides true, LocalNdListScale provides .8f, LocalNdIconBadge provides true) { NdSheetFrame { content() } }
            } else content()
        }
    }
}

/** One choice inside a Popup or a settings page. */
@Composable
fun OptionRow(label: String, icon: Int? = null, sub: String? = null, value: String? = null, selected: Boolean = false,
              focusRequester: FocusRequester? = null, color: Color? = null, valueColor: Color? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    Focusable(
        modifier = Modifier.arcItem().fillMaxWidth().heightIn(min = rotRowH()),
        onClick = onClick,
        onMenu = onLong,
        focusRequester = focusRequester,
        // ROTARY 2027: one look — transparent rows, the navy selector with the silver line, silver-white text and icons
        shape = Rnd(if (Nd.on) 10.dp else 3.dp), normal = Color.Transparent, focused = if (Nd.on) Nd.GlassFill else Color.Transparent, focusBorderColor = if (Nd.on) Nd.GlassBorder else Color.White,
        zoom = 1f,
    ) { f ->
        @Suppress("UNUSED_VARIABLE") val unusedColor = color
        Row(Modifier.fillMaxWidth().padding(start = ARC_ROW_START, end = 16.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (icon != null) Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                Ico(icon, 20.dp, Rot.Text)
            }
            Column(Modifier.weight(1f)) {
                T(label, rotFont(), if (f) Color.White else Rot.Text, if (f) FontWeight.Bold else FontWeight.Medium)
                if (sub != null) T(sub, rotFont(.66f), C.Muted, maxLines = 2)
            }
            if (value != null) T(value, rotFont(.8f), valueColor ?: C.Soft, if (valueColor != null) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.widthIn(max = 260.dp))
            if (selected) Ico(R.drawable.lc_check, 18.dp, Color.White)
        }
    }
}

@Composable
fun ToggleRow(label: String, checked: Boolean, icon: Int? = null, sub: String? = null, onChange: (Boolean) -> Unit) {
    Focusable(modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp), onClick = { onChange(!checked) }, normal = C.Card, zoom = 1.01f) { _ ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (icon != null) Box(Modifier.size(34.dp).clip(Rnd(10.dp)).background(C.Card), contentAlignment = Alignment.Center) { Ico(icon, 18.dp) }
            Column(Modifier.weight(1f)) {
                T(label, 15.sp, C.Text, FontWeight.Medium)
                if (sub != null) T(sub, 12.sp, C.Muted, maxLines = 2)
            }
            Toggle(checked, height = 24.dp)
        }
    }
}

/** Row of choices, the chosen one filled. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.clip(Rnd(14.dp)).background(C.Card).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { i, label ->
            Focusable(onClick = { onSelect(i) }, normal = if (i == selected) C.Red else Color.Transparent,
                focused = if (i == selected) C.Red else C.CardHi, shape = Rnd(11.dp), zoom = 1f,
                modifier = Modifier.height(40.dp)) { _ ->
                T(label, 14.sp, if (i == selected) C.OnRed else C.Soft, FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 16.dp))
            }
        }
    }
}

@Composable
fun Field(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    type: KeyboardType = KeyboardType.Text, password: Boolean = false, onDone: (() -> Unit)? = null,
) {
    // directive 1.4 (global keyboard rule): focus alone never opens the keyboard — only OK does; the first Back closes only the
    // keyboard (the text and the focus stay), the next Back works as usual; the keyboard is not reopened when focus comes back
    val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    var editing by remember { mutableStateOf(false) }
    val imeVisible = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    LaunchedEffect(imeVisible) { if (!imeVisible && editing) editing = false }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(tr(label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        readOnly = !editing,
        modifier = modifier.onFocusChanged { if (!it.isFocused && editing) { editing = false; kb?.hide() } }.onPreviewKeyEvent { e ->
            val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
            when {
                ok && !editing -> { if (e.type == KeyEventType.KeyUp) { editing = true; kb?.show() }; true }
                (e.key == Key.Back || e.key == Key.Escape) && editing && imeVisible -> { if (e.type == KeyEventType.KeyUp) { kb?.hide(); editing = false }; true }
                else -> false
            }
        },
        textStyle = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = C.Text),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else type,
            imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        // owner 30.12.: NEW DAWN fields are slim dark glass with a white edge and a search sign, like the approved search
        leadingIcon = if (Nd.on && label.startsWith("Traži")) ({ Ico(R.drawable.lc_search, 20.dp, Color.White) }) else null,  // i18n-ignore
        shape = Rnd(if (Nd.on) 10.dp else 12.dp),
        colors = if (Nd.on) OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Color.White, unfocusedBorderColor = Color.White.copy(alpha = .3f),
            focusedLabelColor = Color.White, unfocusedLabelColor = Color.White.copy(alpha = .6f), cursorColor = Color.White,
            focusedTextColor = Color.White, unfocusedTextColor = Color.White,
            focusedContainerColor = Color(0x59000000), unfocusedContainerColor = Color(0x40000000),
        ) else OutlinedTextFieldDefaults.colors(
            focusedBorderColor = C.Red, unfocusedBorderColor = C.Line,
            focusedLabelColor = C.RedText, unfocusedLabelColor = C.Muted, cursorColor = C.Red,
            focusedTextColor = C.Text, unfocusedTextColor = C.Text,
        ),
    )
}

/** Ask for one line of text (rename, link…). */
@Composable
fun TextDialog(title: String, label: String, initial: String = "", onDismiss: () -> Unit, onChange: ((String) -> Unit)? = null, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    val fr = remember { FocusRequester() }
    Popup(title, onDismiss) {
        // onChange: live search, results follow every letter behind the window
        Field(label, v, { v = it; onChange?.invoke(it) }, Modifier.fillMaxWidth().focusRequester(fr), onDone = { onOk(v.trim()) })
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button("Spremi", R.drawable.lc_check, primary = true) { onOk(v.trim()) }
            Button("Odustani", R.drawable.lc_x) { onDismiss() }
        }
    }
    LaunchedEffect(Unit) { try { fr.requestFocus() } catch (_: Exception) {} }
}

/**
 * 4-digit PIN with an on-screen keypad (Google TV remotes have no number keys).
 * [onPin] returns an error text, or null when the PIN was accepted.
 */
@Composable
fun PinDialog(title: String, text: String? = null, onDismiss: () -> Unit, onPin: (String) -> String?) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    fun press(k: String) {
        when (k) {
            "⌫" -> pin = pin.dropLast(1)
            else -> if (pin.length < 4) pin += k
        }
        if (pin.length == 4) { error = onPin(pin); if (error != null) pin = "" }
    }
    Popup(title, onDismiss, width = 520.dp) {
        if (text != null) T(text, 15.sp, C.Soft, maxLines = 4)
        Row(Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val d = when (e.key) {
                Key.Zero, Key.NumPad0 -> "0"; Key.One, Key.NumPad1 -> "1"; Key.Two, Key.NumPad2 -> "2"
                Key.Three, Key.NumPad3 -> "3"; Key.Four, Key.NumPad4 -> "4"; Key.Five, Key.NumPad5 -> "5"
                Key.Six, Key.NumPad6 -> "6"; Key.Seven, Key.NumPad7 -> "7"; Key.Eight, Key.NumPad8 -> "8"
                Key.Nine, Key.NumPad9 -> "9"; else -> null
            }
            if (d != null) { press(d); true } else false
        }, horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
            repeat(4) { i ->
                Box(Modifier.size(54.dp, 62.dp).clip(Rnd(14.dp)).background(C.Card)
                    .border(2.dp, if (i == pin.length) C.Red else C.Line, Rnd(14.dp)), contentAlignment = Alignment.Center) {
                    if (i < pin.length) T("●", 24.sp, C.Text)
                }
            }
        }
        error?.let { T(it, 14.sp, C.Danger, maxLines = 2, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center) }
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "✕")
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            keys.chunked(3).forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEachIndexed { c, k ->
                        Focusable(onClick = { if (k == "✕") onDismiss() else press(k) },
                            focusRequester = if (r == 0 && c == 0) first else null,
                            normal = C.Card, focused = C.CardHi, modifier = Modifier.size(84.dp, 52.dp), zoom = 1.04f) { _ ->
                            T(k, 20.sp, C.Text, FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center))
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { try { first.requestFocus() } catch (_: Exception) {} }
}

/* ------------------------------------------------------------------ wrap-around lists */

/** Up on the first item jumps to the last one, Down on the last item jumps to the first. */
class Wrap {
    var target by mutableStateOf(-1)
    val fr = FocusRequester()
    fun requester(i: Int, default: FocusRequester? = null): FocusRequester? = if (i == target) fr else default
}

fun Modifier.wrapKeys(i: Int, n: Int, w: Wrap): Modifier = this.onPreviewKeyEvent { e ->
    if (e.type != KeyEventType.KeyDown || n < 2) return@onPreviewKeyEvent false
    when {
        e.key == Key.DirectionUp && i == 0 -> { w.target = n - 1; true }
        e.key == Key.DirectionDown && i == n - 1 -> { w.target = 0; true }
        else -> false
    }
}

@Composable
fun WrapEffect(w: Wrap, state: androidx.compose.foundation.lazy.LazyListState) {
    LaunchedEffect(w.target) {
        val t = w.target
        if (t < 0) return@LaunchedEffect
        state.scrollToItem(t)
        kotlinx.coroutines.delay(80)
        if (!Chrome.inRail) try { w.fr.requestFocus() } catch (_: Exception) {}
        w.target = -1
    }
}

/** The one on/off switch of the whole app: green with a white knob = on, grey = off; [height] follows the row it sits in. */
@Composable
fun Toggle(on: Boolean, focused: Boolean = false, height: androidx.compose.ui.unit.Dp = 22.dp) {
    val pos by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, label = "toggle")
    val w = height * 1.8f; val knob = height - 6.dp
    val track = androidx.compose.ui.graphics.lerp(if (C.IsLight) Color(0xFFC7C7CC) else Color(0xFF5C5C61), Color(0xFF22C55E), pos)
    Box(Modifier.width(w).height(height).clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).background(track)
        .then(if (focused) Modifier.border(1.5.dp, Color(0x55000000), androidx.compose.foundation.shape.RoundedCornerShape(50)) else Modifier)) {
        Box(Modifier.padding(start = 3.dp + (w - knob - 6.dp) * pos).align(Alignment.CenterStart).size(knob)
            .shadow(2.dp, CircleShape).clip(CircleShape).background(Color.White))
    }
}


/**
 * owner 30.11.: every text window (What's new, Privacy, Licences, Help, logs) — centred on the screen, readable size,
 * ▲▼ scroll smoothly to the end, OK or Back closes. Nothing is cut, nothing hangs on the arc.
 */
@Composable
fun TextSheet(title: String, onDismiss: () -> Unit, icon: Int? = null, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val sc = androidx.compose.foundation.rememberScrollState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val fr = remember { FocusRequester() }
    RotorSheet(onDismiss) {
        CompositionLocalProvider(LocalArcFrame provides null) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                val mh = maxHeight
                val step = with(androidx.compose.ui.platform.LocalDensity.current) { (mh * .35f).toPx() }
                Column(Modifier.align(Alignment.TopCenter).fillMaxWidth(.62f).fillMaxSize()
                    .focusRequester(fr)
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent (e.key == Key.DirectionCenter || e.key == Key.Enter)
                        when (e.key) {
                            Key.DirectionDown -> { scope.launch { sc.animateScrollBy(step) }; true }
                            Key.DirectionUp -> { scope.launch { sc.animateScrollBy(-step) }; true }
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { onDismiss(); true }
                            Key.DirectionLeft, Key.DirectionRight -> true
                            else -> false
                        }
                    }.focusable()) {
                    Spacer(Modifier.height(mh * .08f))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        icon?.let { Ico(it, 40.dp, Rot.Text) }
                        T(title, 34.sp, Rot.Text, FontWeight.Bold, maxLines = 2)
                    }
                    Spacer(Modifier.height(20.dp))
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(sc), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
                    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        if (sc.maxValue > 0) T("▲ ▼  " + tr("listaj"), 14.sp, Rot.Soft)  // i18n-ignore
                        val okClose = "OK · " + tr("Zatvori")  // i18n-ignore
                        T(okClose, 14.sp, Rot.Soft)
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); fr.tryFocus() }
}

/** one section of a text window: icon, a bold heading and its lines */
@Composable
fun TextSection(icon: Int?, head: String, lines: List<String>) {
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { icon?.let { Ico(it, 30.dp, Rot.Text) } }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            T(head, 22.sp, Rot.Text, FontWeight.SemiBold, maxLines = 2)
            lines.forEach { T(it, 18.sp, Rot.Soft, maxLines = 6) }
        }
    }
}
