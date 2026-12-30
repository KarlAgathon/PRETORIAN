package com.pretorian.tv

import androidx.compose.foundation.verticalScroll

import androidx.compose.foundation.layout.heightIn

import androidx.compose.foundation.layout.BoxScope

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import java.util.Locale
import java.util.Date
import java.text.SimpleDateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope
import java.io.File
import androidx.media3.common.C as MC

@OptIn(UnstableApi::class)
fun buildPlayer(ctx: Context, preview: Boolean = false, diagKind: String? = null): ExoPlayer {
    val http = DefaultHttpDataSource.Factory()
        .setUserAgent(Net.UA)
        .setAllowCrossProtocolRedirects(true)
        // Phase E: Automatski = 15 s connect / 30 s read, or the chosen 10 / 20 / 30 s
        .setConnectTimeoutMs(PlayOpts.connectMs)
        .setReadTimeoutMs(PlayOpts.readMs)
    // sound: by default the box decodes Dolby (AC3/E-AC3) itself and sends plain sound over HDMI.
    // Sending Dolby "as it is" (passthrough) gives silence on many TVs and soundbars - that was why some channels had no sound.
    val passthrough = Prefs.bool("audio_passthrough", false)
    val renderers = object : DefaultRenderersFactory(ctx) {
        @Suppress("DEPRECATION")
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink? {
            val sink = if (passthrough) super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
            else androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .build()
            // Settings › Player › Sound delay: the picture follows a moved sound clock (not in the small preview)
            return if (sink != null && !preview && Tech.audioDelay) DelaySink(sink) else sink
        }
    }
        // FFmpeg (built in) only steps in when the box itself has no decoder for a sound (AC3, E-AC3, MP2, DTS)
        .setExtensionRendererMode(if (Tech.ffmpeg) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
        .setMediaCodecSelector(codecSelector())
        .setEnableDecoderFallback(true)
    val builder = ExoPlayer.Builder(ctx, renderers)
        .setMediaSourceFactory(DefaultMediaSourceFactory(ctx).setDataSourceFactory(DefaultDataSource.Factory(ctx, http)))
    // the small picture starts as soon as half a second is loaded
    // buffer from Settings › Player (automatic: from the box and the internet); it lives in the app's memory, so it is capped
    if (preview) builder.setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder()
        .setBufferDurationsMs(2_000, 15_000, 500, 1_000).setTargetBufferBytes(if (Perf.lite) 6 shl 20 else 12 shl 20).build())
    else {
        val mb = Buffer.mb
        val lc = androidx.media3.exoplayer.DefaultLoadControl.Builder().setTargetBufferBytes(mb shl 20).setPrioritizeTimeOverSizeThresholds(false)
        when {
            mb <= 32 -> lc.setBufferDurationsMs(15_000, 20_000, 1_500, 3_000)
            mb >= 96 -> lc.setBufferDurationsMs(30_000, 120_000, 3_000, 6_000)
            else -> {}
        }
        builder.setLoadControl(lc.build())
    }
    val player = builder.build()
    // 3.0.0.2: passive diagnostics only (formats, decoders, dropped frames, errors, release); playback is not touched
    try { player.addAnalyticsListener(DiagCollect.listener(preview, player)); DiagCollect.playerCreated(preview, player) } catch (_: Throwable) {}
    // 3.0.0.7 Diagnostics II: request lifecycle, QoE, buffer, decoder, audio and subtitle observations (playback untouched)
    try { player.addAnalyticsListener(DiagII.listener(player, preview, diagKind)) } catch (_: Throwable) {}
    val audio = Prefs.audioLangs.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toTypedArray()
    val b = player.trackSelectionParameters.buildUpon()
    if (!Prefs.bool("audio_default")) b.setPreferredAudioLanguages(*audio)
    if (Prefs.autoSubs) {
        val langs = Prefs.subLangs.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toTypedArray()
        b.setPreferredTextLanguages(*langs)
    } else if (Nd.on) {
        // owner 30.12.2026: the provider's own subtitle comes first — with no languages chosen the player takes only a track
        // the stream marks DEFAULT or FORCED (a stream without such a track stays without subtitles); one press on TITLOVI turns it off
        // owner 30.12.2026: the film's own subtitle in YOUR subtitle language first (Postavke › Titlovi), only then the one the
        // provider marks as default; a film with neither stays without subtitles
        val mine = Prefs.subLangs.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toTypedArray()
        b.setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, false).setPreferredTextLanguages(*mine).setSelectUndeterminedTextLanguage(false)
    } else {
        // subtitles stay off until you pick one (the audio choice never switches them on)
        b.setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, true)
    }
    player.trackSelectionParameters = b.build()
    return player
}

/** ISO 639-1 code ("bs") from what the stream says ("bos", "bs", "bs-BA", "scc"…). */
fun iso2(raw: String?): String? {
    val c = raw?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_') ?: return null
    if (c.isEmpty() || c == "und") return null
    if (c.length == 2) return c
    when (c) { "scc", "srp" -> return "sr"; "scr", "hrv" -> return "hr"; "bos" -> return "bs"; "ger", "deu" -> return "de"; "fre", "fra" -> return "fr" }
    return java.util.Locale.getISOLanguages().firstOrNull { l -> try { java.util.Locale(l).isO3Language == c } catch (e: Exception) { false } } ?: c
}

/** Audio and subtitle tracks of a stream, read before playing (opens the stream for a moment). */
@OptIn(UnstableApi::class)
suspend fun probeTracks(ctx: Context, link: String): Pair<List<androidx.media3.common.Format>, List<androidx.media3.common.Format>>? {
    val url = try { Stalker.resolve(ctx, link) } catch (e: Exception) { return null }
    val player = buildPlayer(ctx, diagKind = "track probe")  // i18n-ignore
    return try {
        kotlinx.coroutines.withTimeoutOrNull(20_000) {
            kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                val l = object : Player.Listener {
                    override fun onTracksChanged(tracks: Tracks) {
                        if (tracks.groups.isEmpty() || !cont.isActive) return
                        fun of(type: Int) = tracks.groups.filter { it.type == type }.flatMap { g -> (0 until g.length).map { g.getTrackFormat(it) } }
                        cont.resumeWith(Result.success(of(MC.TRACK_TYPE_AUDIO) to of(MC.TRACK_TYPE_TEXT)))
                    }
                    override fun onPlayerError(error: PlaybackException) { if (cont.isActive) cont.resumeWith(Result.success(null)) }
                }
                player.addListener(l)
                player.volume = 0f
                player.setMediaItem(MediaItem.fromUri(url)); player.prepare()
            }
        }
    } finally { DiagCollect.playerReleasing(player); player.release() }
}

fun trackLabel(f: androidx.media3.common.Format, audio: Boolean): String {
    val lang = iso2(f.language)?.let { Langs.label(it) } ?: tr("Nepoznat jezik")
    val extra = buildList {
        f.label?.takeIf { it.isNotBlank() }?.let { add(it) }
        if (audio && f.channelCount > 0) add(when (f.channelCount) { 1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> "${f.channelCount} ch" })
        f.sampleMimeType?.substringAfter('/')?.uppercase()?.let { add(it) }
    }.joinToString(" · ")
    return if (extra.isBlank()) lang else "$lang · $extra"
}

private fun qualityLabel(h: Int) = when {
    h >= 2000 -> "4K"; h >= 1000 -> "FHD"; h >= 700 -> "HD"; h > 0 -> "SD"; else -> "—"
}

data class TrackItem(val label: String, val group: Tracks.Group, val index: Int, val selected: Boolean)

@OptIn(UnstableApi::class)
private fun tracksOf(player: ExoPlayer, type: Int): List<TrackItem> {
    val out = ArrayList<TrackItem>()
    for (g in player.currentTracks.groups) {
        if (g.type != type) continue
        for (i in 0 until g.length) {
            // every track the stream has, also those the box can only just play (otherwise some languages went missing)
            if (!g.isTrackSupported(i, true)) continue
            out.add(TrackItem(trackLabel(g.getTrackFormat(i), type == MC.TRACK_TYPE_AUDIO), g, i, g.isTrackSelected(i)))
        }
    }
    return out
}

private fun httpCode(e: PlaybackException): Int? {
    var c: Throwable? = e.cause
    while (c != null) {
        if (c is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) return c.responseCode
        c = c.cause
    }
    return null
}

/** 3.0.0.8 (audit): Retry-After of an HTTP 429 in ms (seconds form only; a date form or nothing → null) */
private fun retryAfterMs(e: PlaybackException): Long? {
    var c: Throwable? = e.cause
    while (c != null) {
        if (c is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)
            return c.headerFields.entries.firstOrNull { it.key?.equals("Retry-After", true) == true }?.value?.firstOrNull()?.trim()?.toLongOrNull()?.takeIf { it >= 0 }?.coerceAtMost(600L)?.times(1000)  // i18n-ignore
        c = c.cause
    }
    return null
}

private inline fun <reified T : Throwable> causeOf(e: Throwable): Boolean {
    var c: Throwable? = e
    while (c != null) { if (c is T) return true; c = c.cause }
    return false
}

/** A clear message for a stream that does not play, in the app language. */
/** What the viewer reads when a stream fails: one short, calm sentence (the technical reason stays in the stream log). */
private fun errorText(e: PlaybackException, live: Boolean): String {
    val code = httpCode(e)
    try { StreamLog.add("error " + (code?.let { "HTTP $it" } ?: e.errorCodeName.removePrefix("ERROR_CODE_"))) } catch (_: Exception) {}  // i18n-ignore
    return when {
        causeOf<java.net.UnknownHostException>(e) && !Net.online() -> tr("Nema interneta")
        code == 458 || code == 429 || code == 509 -> tr("Provajder je odbio vezu (previše konekcija odjednom) · pokušaj ponovo za koji trenutak")
        live -> tr("Kanal trenutno nije dostupan")
        else -> tr("Video se trenutno ne može pustiti")
    }
}

/** Clear history (TV › Recently watched): the player's own last-channels list goes with it. */
fun clearPlayerChannelHistory() = PlayerChannelHistory.clear()

private object PlayerChannelHistory {
    private const val KEY = "player_channel_recent"
    var rev by androidx.compose.runtime.mutableIntStateOf(0)
    fun list(): List<Channel> = try {
        val a = org.json.JSONArray(Prefs.str(KEY, "[]"))
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val url = o.optString("url", "")
            if (url.isBlank()) return@mapNotNull null
            Channel(o.optString("id", ""), o.optInt("num", i + 1), o.optString("name", url),
                o.optString("logo", "").takeIf { it.isNotBlank() }, o.optString("group", ""), url,
                o.optString("epg", "").takeIf { it.isNotBlank() }, o.optString("pid", ""),
                o.optInt("archive", 0), o.optString("catchup", "").takeIf { it.isNotBlank() })
        }
    } catch (_: Exception) { emptyList() }
    fun add(ch: Channel) {
        val updated = (list().filterNot { it.url == ch.url }.let { listOf(ch) + it }).take(20)
        val a = org.json.JSONArray()
        updated.forEach { c -> a.put(org.json.JSONObject().put("id", c.id).put("num", c.num)
            .put("name", c.name).put("logo", c.logo ?: "").put("group", c.group).put("url", c.url)
            .put("epg", c.epg ?: "").put("pid", c.pid).put("archive", c.archive).put("catchup", c.catchup ?: "")) }
        Prefs.put(KEY, a.toString()); rev++
    }
    fun clear() { Prefs.put(KEY, "[]"); rev++ }
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(s: Screen.Player, nav: Nav) {
    // a match from Sport keeps its other channels only while this player is open
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { MatchWatch.clear() } }
    val ctx = LocalContext.current
    var items by remember { mutableStateOf(s.items) }
    val n = items.size
    var index by remember { mutableIntStateOf(s.index.coerceIn(0, (s.items.size - 1).coerceAtLeast(0))) }
    var showInfo by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retried by remember { mutableStateOf(false) }
    var retryToken by remember { mutableIntStateOf(0) }
    var loadStartedAt by remember { mutableLongStateOf(0L) }
    var firstFrameLogged by remember { mutableStateOf(false) }
    var resumeAsked by remember { mutableLongStateOf(0L) }
    var firstPicLogged by remember { mutableStateOf(false) }
    var bufferFrom by remember { mutableLongStateOf(0L) }
    var reconnect by remember { mutableIntStateOf(0) }          // live: attempt 1..3 of getting the stream back
    val backupTried = remember { HashSet<String>() }             // links already tried as backup for this channel
    var shiftFrom by remember { mutableLongStateOf(0L) }          // live: ◀◀ in the archive, 0 = live
    var gaveUp by remember { mutableStateOf(false) }              // 4 quiet tries did not bring the picture back
    var frozenMsg by remember { mutableStateOf(false) }
    /** NEW DAWN anti-freeze: the same channel from another source, offered in a card top right */
    var ndOffer by remember { mutableStateOf<NdOffer?>(null) }
    var filmAlt by remember { mutableStateOf<FilmAlt?>(null) }               // owner 30.12.2026: the same film from another source           // no backup either: say so and keep trying every 20 s
    var digits by remember { mutableStateOf("") }              // channel number typed on the remote
    var digitTick by remember { mutableIntStateOf(0) }
    var prevIndex by remember { mutableIntStateOf(-1) }
    var buffering by remember { mutableStateOf(true) }
    var favAsk by remember { mutableStateOf<Channel?>(null) }
    var okLong by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var skipPill by remember { mutableStateOf<String?>(null) }
    var creditsLeft10 by remember { mutableIntStateOf(10) }
    var duration by remember { mutableLongStateOf(0L) }
    var videoH by remember { mutableIntStateOf(0) }
    var videoW by remember { mutableIntStateOf(0) }
    var fps by remember { mutableStateOf(0f) }
    var bitrate by remember { mutableLongStateOf(0L) }
    var resUntil by remember { mutableLongStateOf(0L) }
    var channels by remember { mutableIntStateOf(0) }
    var nowNext by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    /** full screen only: other channels of your playlist that show this same programme (a match from Sport, the same match by the guide, or the same channel from another source) */
    var sameShow by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var sameReady by remember { mutableStateOf(false) }
    var liveDrop by remember { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) }   // menu, audio, subs, info, fav, ext
    var side by remember { mutableStateOf<String?>(null) }     // channels, groups, epg (live only)
    // the player owns the focus: a left menu that held it before must not block the lists here
    remember { Chrome.inRail = false; 0 }
    var sideGroup by remember { mutableStateOf<GroupRef?>(null) }
    var resume by remember { mutableStateOf<Progress?>(null) }
    var bar by remember { mutableStateOf(false) }   // button bar at the bottom
    var subFile by remember { mutableStateOf(s.items.getOrNull(index)?.subFile) }
    // owner 30.11.: the shift of the active subtitle file (ms, + later / − earlier) and the unshifted file it was made from
    var subShiftMs by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    var subBase by remember { mutableStateOf<String?>(null) }
    // 3.0.2.2 (owner): the stream's own subtitle can be shifted LATER without switching to an online file — its cues are
    // held back by the shift (by playback position, so pause and seek stay right); earlier (−) needs a subtitle file
    val emb = remember { EmbShift() }
    // picture format: 0 Auto, 1 4:3, 2 16:9, 3 Fit, 4 Stretch, 5 Original — remembered per channel
    var resize by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { if (!s.live) resize = s.items.getOrNull(s.index)?.fmt?.takeIf { it >= 0 } ?: Prefs.long("vod_fmt", 0).toInt() }
    // redesign (spec 03/04): the floating menu open in the film / series controls, a key tick for the 5 s auto-hide,
    // the Up Next choice (0 Play next, 1 Cancel autoplay) and a cancelled autoplay
    var vmenu by remember { mutableStateOf<String?>(null) }
    // live TV (spec 07): ONE overlay state — none, channel info, the six actions, or exactly one floating panel
    var lv by remember { mutableStateOf(LiveUi.NONE) }
    // one rotor = one focus target: every action id points at the same requester
    val liveFrs = remember { val one = FocusRequester(); (LiveUi.ACTIONS.map { it.first } + "pause").associateWith { one } }
    val panelFr = remember { FocusRequester() }
    var lastAct by remember { mutableStateOf("fav") }
    var clearAsk by remember { mutableStateOf(false) }
    var epgDirect by remember { mutableStateOf(false) }   // EPG opened with ▶ (Back → clean picture) or from the dock (Back → dock)
    var backArmed by remember { mutableStateOf(false) }
    var altFocused by remember { mutableStateOf(false) }   // the focus is in the SAME EVENT panel
    val altFr = remember { FocusRequester() }               // owner 30.11.: UP from the control bar enters the alternatives
    var altCount by remember { mutableStateOf(0) }
    var keyTick by remember { mutableIntStateOf(0) }
    var upSel by remember { mutableIntStateOf(0) }
    var autoCancel by remember { mutableStateOf(false) }
    val player = remember { Preview.stop(); buildPlayer(ctx) }
    val playerScope = rememberCoroutineScope()
    val mediaRequest = remember { PlaybackRequest() }
    val readyOnce = remember { booleanArrayOf(false) }   // the stream played since it was (re)loaded
    val applied = remember { booleanArrayOf(false) }
    val step = Prefs.seekStep * 1000L
    // films and series: own steps forward and back (Player settings), the live keys keep the general step
    val fwd = Prefs.long("skip_fwd", 10) * 1000L
    val bwd = Prefs.long("skip_back", 10) * 1000L
    val focus = remember { FocusRequester() }
    val item = items.getOrElse(index) { items.first() }
    // spec 16: Match Follow needs to know what is being watched (context filter, same-match check)
    LaunchedEffect(item.url) { PlayCtx.kind = if (s.live) "live" else if (item.season != null) "series" else "movie"; PlayCtx.chUrl = if (s.live) item.url else null }
    DisposableEffect(Unit) { DiagCollect.session("fullscreen", true); ChannelHealth.playerOn = true; PlayState.inPlayer = true; PlayState.update(s.live, true, Player.STATE_BUFFERING); onDispose { DiagCollect.session("fullscreen", false); PlayState.inPlayer = false; PlayState.active = false; ChannelHealth.playerOn = false; PlayCtx.kind = null; PlayCtx.chUrl = null } }
    val p = item.channel?.let { Store.byId(ctx, it.pid) } ?: Store.ownerOf(ctx, item.url) ?: Store.active(ctx)

    /** audio / built-in subtitle picked on the movie page, applied when the stream's tracks are known */
    fun applyChoices(item: PlayItem) {
        fun find(type: Int, lang: String?, label: String?): Pair<Tracks.Group, Int>? {
            for (g in player.currentTracks.groups) {
                if (g.type != type) continue
                for (i in 0 until g.length) {
                    val f = g.getTrackFormat(i)
                    if ((lang == null || iso2(f.language) == lang) && (label == null || f.label == label)) return g to i
                }
            }
            return null
        }
        val b = player.trackSelectionParameters.buildUpon()
        if (item.audioLang != null || item.audioLabel != null) find(MC.TRACK_TYPE_AUDIO, item.audioLang, item.audioLabel)?.let { (g, i) ->
            b.setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
        }
        if (subFile != null) { /* a subtitle file is loaded: keep it */ }
        else if (item.subOff) b.setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, true)
        else if (item.subLang != null || item.subLabel != null) find(MC.TRACK_TYPE_TEXT, item.subLang, item.subLabel)?.let { (g, i) ->
            b.setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, false).setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
        }
        player.trackSelectionParameters = b.build()
    }

    fun loadMedia(item: PlayItem, file: String?, at: Long, play: Boolean = true) {
        loadStartedAt = android.os.SystemClock.elapsedRealtime(); firstFrameLogged = false; firstPicLogged = false; resumeAsked = if (s.live) 0L else at
        // 3.0.0.7 Diagnostics II: what kind of playback this is (for the per-type statistics; nothing else changes)
        DiagII.fullType = when { shiftFrom != 0L || item.url.contains("timeshift", true) || item.url.contains("utc=", true) || item.url.contains("catchup", true) -> "catchup"  // i18n-ignore
            s.live -> "tv"; item.season != null -> "series"; else -> "movie" }  // i18n-ignore
        DiagII.subExternal = file != null
        val request = mediaRequest.begin()
        val selectedIndex = index
        // Stalker portal: the real address is asked for right before playing
        if (Stalker.isLink(item.url)) {
            playerScope.launch {
                try {
                    val resolved = Stalker.resolve(ctx, item.url)
                    if (mediaRequest.current(request) && index == selectedIndex) loadMedia(item.copy(url = resolved), file, at, play)
                }
                catch (e: Exception) { if (mediaRequest.current(request) && index == selectedIndex) error = e.message ?: tr("Portal nije dao link") }
            }
            return
        }
        val b = MediaItem.Builder().setUri(Net.udp(item.url))
        if (file != null) b.setSubtitleConfigurations(listOf(
            MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(File(file)))
                .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                .setLanguage(File(file).nameWithoutExtension.let { n -> n.substringAfterLast('.').takeIf { it.length in 2..3 && it != n } ?: n.substringAfterLast('_') })
                .setSelectionFlags(MC.SELECTION_FLAG_DEFAULT).build()))
        val tb = player.trackSelectionParameters.buildUpon()
        if (item.audioLang != null) tb.setPreferredAudioLanguages(item.audioLang)
        if (file != null) tb.setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, false)
        else if (item.subOff || (!Nd.on && !Prefs.autoSubs && item.subLang == null && item.subLabel == null)) tb.setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, true)
        player.trackSelectionParameters = tb.build()
        applied[0] = false
        readyOnce[0] = false
        player.setMediaItem(b.build(), at)
        player.prepare()
        player.playWhenReady = play
    }

    /** remembers where you are in a movie or episode (continue watching, watched marks) */
    fun saveProgress(done: Boolean = false, background: Boolean = false) {
        if (s.live) return
        val it = items.getOrNull(index) ?: return
        val dur = player.duration.takeIf { d -> d > 0 } ?: return
        val pos = if (done) dur else player.currentPosition
        // 3.0: a failed or just-reloaded stream reports 0 — never overwrite a real position with it
        val old = Watch.get(ctx, it.url)
        if (!done && pos < 5_000 && old != null && old.pos > 30_000 && !old.done) return
        if ((done || pos >= dur * 0.9) && Watch.get(ctx, it.url)?.watched != true) {
            if (it.season != null) Stats.episode(it.search ?: it.title, it.season) else Stats.film()
        }
        val current = Progress(it.url, it.title, it.logo, pos, dur, System.currentTimeMillis(), it.search.takeIf { _ -> it.season != null },
            it.season, it.episode, next = false, done = done || pos >= dur * 0.9, pid = p?.id ?: "")
        val next = if (current.done && it.season != null) items.getOrNull(index + 1)
            ?.takeIf { nx -> Watch.get(ctx, nx.url)?.watched != true }
            ?.let { nx -> Progress(nx.url, nx.title, nx.logo, 0, 0, System.currentTimeMillis() + 1, nx.search, nx.season, nx.episode, next = true, pid = p?.id ?: "") }
        else null
        Watch.save(ctx, current, next, background)
    }

    /** NEW DAWN "Od početka": the current programme from its start, through the provider's archive (only shown with archive) */
    fun liveFromStart(epg: List<EpgItem>?) {
        val cur = items.getOrNull(index) ?: return
        val ch = cur.channel ?: return
        val now = System.currentTimeMillis()
        val show = epg?.firstOrNull { it.start <= now && it.end > now }
        if (show == null || !Catchups.has(p, ch)) { Toast.makeText(ctx, tr("Ovaj kanal nema arhivu za premotavanje"), Toast.LENGTH_SHORT).show(); return }
        val u = Catchups.url(p, ch, EpgItem(show.title, null, show.start, now + 3 * 3600_000L)) ?: return
        shiftFrom = show.start
        loadMedia(cur.copy(url = u), null, 0L)
    }

    /** ◀◀ / ▶▶ on a live channel with archive: 5 minutes per press through the provider's archive; past "now" = live again */
    fun liveShift(dir: Int) {
        val cur = items.getOrNull(index) ?: return
        val ch = cur.channel ?: return
        if (!Tech.rewind || !Catchups.has(p, ch)) { Toast.makeText(ctx, tr("Ovaj kanal nema arhivu za premotavanje"), Toast.LENGTH_SHORT).show(); return }
        val now = System.currentTimeMillis()
        val base = if (shiftFrom > 0) shiftFrom + (player.currentPosition.coerceAtLeast(0)) else now
        val to = (base + dir * 5 * 60_000L).coerceAtLeast(now - ch.archive * 86_400_000L)
        if (to >= now - 30_000L) {
            shiftFrom = 0L; loadMedia(cur, null, 0L)
            Toast.makeText(ctx, tr("Uživo"), Toast.LENGTH_SHORT).show(); return
        }
        val u = Catchups.url(p, ch, EpgItem("", null, to, now + 3 * 3600_000L)) ?: return
        shiftFrom = to
        loadMedia(cur.copy(url = u), null, 0L)
        Toast.makeText(ctx, trf("◀◀ %s min iza uživo", ((now - to) / 60_000).toInt()), Toast.LENGTH_SHORT).show()
    }

    /** the quiet tries are used up: the same channel from elsewhere (backup stream), otherwise a clear message — never a silent freeze */
    fun giveUp(e: PlaybackException?, refused: Boolean = false) {
        val cur = items.getOrNull(index)
        fun fail() { if (e != null) error = errorText(e, s.live) else frozenMsg = true; if (s.live && !refused) ChannelHealth.mark(cur?.channel?.url ?: cur?.url, false) }
        // 3.0.0.8 (audit): after HTTP 458/429 the provider is refusing connections; a backup-stream search would open
        // further connections to that same provider (the report showed it running right after a 458), so it is skipped
        // and the channel is not marked as broken — the channel is fine, the provider is limiting
        if (refused) { fail(); return }
        if (s.live && (Tech.backup || MatchWatch.on(cur?.url)) && cur?.channel != null && shiftFrom == 0L) {
            val request = mediaRequest.begin()
            val selectedIndex = index
            backupTried += cur.url
            val tried = backupTried.toSet()
            playerScope.launch {
                // a match: first another of your channels that shows the same match, then the same channel from elsewhere
                val alt = (if (MatchWatch.on(cur.url)) MatchWatch.next(tried) else null) ?: if (!Tech.backup) null else try { StreamBackup.find(ctx, cur.channel, tried) } catch (_: Exception) { null }
                if (!mediaRequest.current(request) || index != selectedIndex || items.getOrNull(index) != cur) return@launch
                if (alt != null && Nd.on && !MatchWatch.on(cur.url)) {
                    // NEW DAWN (approved): a card top right — switch after 3 s (or only offer / only tell, by the setting)
                    backupTried += alt.url
                    if (Recover.ifFail == 2) { Toast.makeText(ctx, trf("Kanal ne radi · postoji drugi izvor: %s", alt.name), Toast.LENGTH_LONG).show(); fail() }
                    else ndOffer = NdOffer(cur, alt, Recover.ifFail == 0)
                } else if (alt != null) {
                    backupTried += alt.url
                    Toast.makeText(ctx, trf("Kanal ne radi · prebacujem na rezervni: %s", alt.name), Toast.LENGTH_LONG).show()
                    items = items.toMutableList().also { l -> l[index] = cur.copy(url = alt.url, channel = alt) }
                    reconnect = 0; gaveUp = false; frozenMsg = false
                    loadMedia(items[index], null, 0L)
                } else fail()
            }
        } else if (Nd.on && !s.live && !refused && cur != null && cur.season == null && p != null) {
            // owner 30.12.2026 (approved mockup stream cards): a film that stopped after the quiet tries — the same film (same title,
            // same year, same language tag first) from your own playlist; the old stream is already stopped, only one is ever open
            val request = mediaRequest.begin()
            val selectedIndex = index
            val pos = player.currentPosition.coerceAtLeast(cur.startAt ?: 0L)
            backupTried += cur.url
            val tried = backupTried.toSet()
            playerScope.launch {
                val alt = try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { FilmAlt.find(p.id, cur.title, tried) } } catch (_: Exception) { null }
                if (!mediaRequest.current(request) || index != selectedIndex || items.getOrNull(index) != cur) return@launch
                if (alt != null) { backupTried += alt.url; filmAlt = FilmAlt(cur, alt.url, alt.name, pos) } else fail()
            }
        } else fail()
    }

    DisposableEffect(Unit) {
        val l = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                DiagEvents.add("player", e.errorCodeName + ": " + (e.message ?: "") + " · " + (items.getOrNull(index)?.title ?: ""))  // i18n-ignore
                // 3.0.0.4 (provider safety): HTTP 458 means the provider already refused the connection (too many at once).
                // Retrying at once would only add to the count it is complaining about, so this never auto-retries on 458:
                // it stops here, cools this provider account for a minute, and tells the viewer plainly.
                // 3.0.0.8 (audit): HTTP 429 (too many requests) is treated the same way; its Retry-After is honoured (1–10 min)
                val refusedCode = httpCode(e)?.takeIf { it == 458 || it == 429 || it == 509 }
                if (refusedCode != null) {
                    val acct = ProbeGuard.account(items.getOrNull(index)?.channel?.url ?: items.getOrNull(index)?.url ?: "")
                    val coolMs = if (refusedCode == 429 || refusedCode == 509) (retryAfterMs(e) ?: 60_000L).coerceIn(60_000L, 600_000L) else 60_000L
                    ProbeGuard.cool(acct, coolMs, "HTTP $refusedCode")  // i18n-ignore
                    StreamLog.add(listOf(items.getOrNull(index)?.title ?: "", " · ", "HTTP $refusedCode · provajder odbio vezu").joinToString(""))  // i18n-ignore
                    reconnect = 0; giveUp(e, refused = true); return
                }
                // 3.0.2.4 (report 30.11.: one channel failed 3× with the same "container unsupported"): a stream format the box
                // cannot read does not get better by asking again — no repeat requests to the provider, straight to the
                // backup-stream search / message
                if (e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED) { reconnect = 0; giveUp(e); return }
                // automatic recovery: up to 3 quiet tries (live and films), keeping the position of a film
                if (Recover.on && reconnect < 4) { reconnect++; Stats.recovery(); StreamLog.event(if (reconnect == 1) "freeze" else "x", items.getOrNull(index)?.title ?: ""); StreamLog.event("try", items.getOrNull(index)?.title ?: ""); StreamLog.add(listOf(items.getOrNull(index)?.title ?: "", " · ", e.errorCodeName.removePrefix("ERROR_CODE_"), " · ", trf("spajam ponovo (%s/4)", reconnect)).joinToString("")); retryToken++ }  // i18n-ignore
                else if (!Recover.on && s.live && reconnect < 3) { reconnect++; retryToken++ }
                else if (!Recover.on && !s.live && !retried) { retried = true; retryToken++ }
                else { reconnect = 0; giveUp(e) }
            }
            override fun onPlaybackStateChanged(state: Int) {
                PlayState.update(s.live, player.playWhenReady, state)
                val kindNow = if (s.live) "tv" else if (items.getOrNull(index)?.season != null) "series" else "movie"  // i18n-ignore
                if (state == Player.STATE_BUFFERING && !buffering) bufferFrom = android.os.SystemClock.elapsedRealtime()
                if (state != Player.STATE_BUFFERING && buffering && bufferFrom > 0) { PerfLog.buffering(kindNow, android.os.SystemClock.elapsedRealtime() - bufferFrom, !readyOnce[0]); bufferFrom = 0 }
                if (state == Player.STATE_READY && !firstFrameLogged && loadStartedAt > 0) PerfLog.ready(kindNow, android.os.SystemClock.elapsedRealtime() - loadStartedAt, reconnect > 0)
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY && s.live) items.getOrNull(index)?.let { ChannelHealth.mark(it.channel?.url ?: it.url, true) }
                // 2.9.1: how long this channel / title took to start (for slow channels in the diagnostics)
                if (state == Player.STATE_READY && !firstFrameLogged && loadStartedAt > 0) { firstFrameLogged = true
                    DiagEvents.add("start", (if (s.live) "tv" else if (items.getOrNull(index)?.season != null) "series" else "movie") + " ready after ${android.os.SystemClock.elapsedRealtime() - loadStartedAt} ms" + (if (reconnect > 0) " (recovery $reconnect)" else "") + " · " + (items.getOrNull(index)?.title ?: ""))  // i18n-ignore
                    // 3.0: asked resume position vs where the player really is
                    if (resumeAsked > 0) { val got = player.currentPosition; if (kotlin.math.abs(got - resumeAsked) > 10_000) DiagEvents.add("resume", "asked ${resumeAsked / 1000} s, got ${got / 1000} s · " + (items.getOrNull(index)?.title ?: "")) }  // i18n-ignore
                }
                if (state == Player.STATE_READY) { if (reconnect > 0) StreamLog.event("ok", items.getOrNull(index)?.title ?: ""); if (reconnect > 0) StreamLog.add(listOf(items.getOrNull(index)?.title ?: "", " · ", tr("radi ponovo ✓")).joinToString("")); error = null; reconnect = 0; readyOnce[0] = true }  // i18n-ignore
                if (state == Player.STATE_ENDED && !s.live) {
                    // 3.0: only a real end counts as watched (and starts Auto Next); a stream that stopped early keeps its place
                    val d = player.duration; val at = player.currentPosition
                    if (d <= 0 || at >= d - 120_000 || at >= d * 0.95) { saveProgress(done = true); if (index < n - 1 && Prefs.bool("next_ep", true) && !autoCancel) index++ }
                    else { saveProgress(); DiagEvents.add("recover", "stream ended early at ${at / 1000} of ${d / 1000} s – not marked watched") }  // i18n-ignore
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying; PlayState.update(s.live, player.playWhenReady, player.playbackState) }
            // 3.0: first picture on screen, measured separately from READY
            override fun onRenderedFirstFrame() { if (!firstPicLogged && loadStartedAt > 0) { firstPicLogged = true; PerfLog.firstFrame(if (s.live) "tv" else if (items.getOrNull(index)?.season != null) "series" else "movie", android.os.SystemClock.elapsedRealtime() - loadStartedAt, reconnect > 0) } }  // i18n-ignore
            override fun onTracksChanged(tracks: Tracks) {
                // Phase E: subtitles "only for a foreign language": off when the audio is already in the subtitle language
                if (PlayOpts.subBehaviour == 1 && subFile == null && items.getOrNull(index)?.subOff != true) {
                    val audio = player.audioFormat?.language?.take(2)?.lowercase()
                    val want = Prefs.subLangs.split(',').map { it.trim() }.firstOrNull { it.isNotEmpty() }?.take(2)?.lowercase()
                    if (audio != null && want != null && audio == want && !player.trackSelectionParameters.disabledTrackTypes.contains(MC.TRACK_TYPE_TEXT))
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, true).build()
                }
                player.videoFormat?.let {
                    if (it.height != videoH) resUntil = System.currentTimeMillis() + 6000
                    videoH = it.height; videoW = it.width; fps = it.frameRate
                    // Settings › Player › Auto frame rate: the TV takes the video's refresh rate
                    if (it.frameRate > 1f) Afr.apply(ctx as? android.app.Activity, it.frameRate)
                }
                player.audioFormat?.let { channels = it.channelCount }
                if (!applied[0] && tracks.groups.isNotEmpty()) { applied[0] = true; applyChoices(items[index]) }
            }
        }
        val a = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onBandwidthEstimate(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
                bitrate = bitrateEstimate
                // data used for Diagnostics: the bytes loaded since the last estimate (works for live TV too)
                val it = items.getOrNull(index)
                if (totalBytesLoaded > 0) Stats.bytes(if (s.live) "tv" else if (it?.season != null) "ser" else "mov", totalBytesLoaded)
            }
        }
        player.addListener(l); player.addAnalyticsListener(a)
        // owner: no background play. Home / another app → the position is saved and playback stops at once;
        // back in the app: live TV starts again on the same channel, a film or episode waits paused where it was.
        val life = (ctx as? androidx.lifecycle.LifecycleOwner)?.lifecycle
        val lo = androidx.lifecycle.LifecycleEventObserver { _, e ->
            try {
                when (e) {
                    androidx.lifecycle.Lifecycle.Event.ON_STOP -> { saveProgress(); player.pause(); if (s.live) player.stop() }
                    androidx.lifecycle.Lifecycle.Event.ON_START -> if (s.live && player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) { player.prepare(); player.play() }
                    else -> {}
                }
            } catch (_: Exception) {}
        }
        life?.addObserver(lo)
        onDispose {
            life?.removeObserver(lo)
            mediaRequest.begin()
            saveProgress(); player.removeListener(l); player.removeAnalyticsListener(a); DiagCollect.playerReleasing(player); player.release()
            Afr.reset(ctx as? android.app.Activity); AudioDelay.us = 0L
            // leaving the player: big lists and pictures are let go at once (they come back from the disk when needed)
            if (Lean.trim) { Repo.trim(true); try { coil.Coil.imageLoader(ctx).memoryCache?.trimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) } catch (_: Exception) {} }
        }
    }

    var lastIndex by remember { mutableIntStateOf(-1) }
    LaunchedEffect(index, items) {
        if (lastIndex >= 0 && lastIndex != index) prevIndex = lastIndex
        lastIndex = index
        if (s.live) TvMemory.channel = index
        reconnect = 0
        if (s.live) items.getOrNull(index)?.channel?.let { c ->
            val g = TvMemory.group
            try { Recent.add(c, g?.pid, g?.cat?.id ?: c.group, g?.cat?.name ?: c.group) } catch (_: Exception) {}
            PlayerChannelHistory.add(c)
        }
        error = null; retried = false; showInfo = s.live; videoH = 0; autoCancel = false; upSel = 0
        if (s.live && lv == LiveUi.NONE && prevIndex >= 0) lv = LiveUi.INFO
        val cur0 = items[index]
        // FIX 8: the subtitle you chose last time for this film / episode (file, provider language or off)
        val mem = if (!s.live && cur0.subFile == null) SubMem.get(cur0.url) else null
        val cur = when {
            mem == "off" -> cur0.copy(subOff = true)
            mem?.startsWith("t:") == true -> cur0.copy(subLang = mem.removePrefix("t:").ifBlank { null })
            else -> cur0
        }
        AudioDelay.use(cur.url)   // sound delay kept for this channel / film
        // films and series only: the speed chosen on the movie / series view (never on live TV)
        if (!s.live && index == s.index) player.setPlaybackSpeed(cur.speed.coerceIn(0.5f, 2f))
        if (cur.channel?.url != items.getOrNull(prevIndex)?.channel?.url) backupTried.clear()
        shiftFrom = 0L
        // a subtitle fixed with SYNC earlier for this film comes back by itself
        subFile = cur.subFile ?: if (!s.live) (SubSync.kept(cur.url) ?: SubMem.file(mem)) else null
        val saved = if (!s.live) Watch.get(ctx, cur.url) else null
        val rm = Prefs.str("resume_mode", "0")
        if (cur.startAt != null) loadMedia(cur, subFile, cur.startAt)
        else if (saved != null && saved.started && cur.subFile == null && rm == "0") { resume = saved; loadMedia(cur, subFile, saved.pos, play = false) }
        else if (saved != null && saved.started && cur.subFile == null && rm == "1") loadMedia(cur, subFile, saved.pos)
        else loadMedia(cur, subFile, 0L)
        nowNext = emptyList()
        val ch = cur.channel
        // owner 30.12.2026 (real TV: DOWN sometimes found nothing or kept waiting): the same channel from every active playlist is
        // looked up at once (a local catalogue search, no stream is opened), then refined with the programme now on
        sameReady = false; sameShow = emptyList()
        if (s.live && ch != null && p != null) {
            sameShow = sameShowAll(ctx, p, ch, null); sameReady = true
            nowNext = Repo.nowNext(p, ch)
            nowNext.getOrNull(0)?.first?.let { t -> sameShow = sameShowAll(ctx, p, ch, t) }
        } else sameReady = true
    }
    LaunchedEffect(retryToken) {
        if (retryToken == 0) return@LaunchedEffect
        delay(if (Recover.on) when (reconnect) { 1 -> 300L; 2 -> 1500L; else -> 3000L }
              else if (s.live) when (reconnect) { 2 -> 5000L; 3 -> 10_000L; else -> 2000L } else 2000L)
        // 2.9.1: a film / episode always continues where it was – the position is taken BEFORE the stream is closed
        // (clearing the player first set it to 0, so the third try started the film from the beginning)
        val resumeAt = if (s.live) 0L else (player.currentPosition.takeIf { it > 0 } ?: position)
        // the last try is the hand trick: close the stream completely and open it again, like going to another channel and back
        if (Recover.on && reconnect >= 3) { try { player.stop(); player.clearMediaItems() } catch (_: Exception) {}; delay(400) }
        shiftFrom = 0L
        if (!s.live) DiagEvents.add("recover", "reconnect $reconnect, continuing at ${resumeAt / 1000} s")  // i18n-ignore
        PerfLog.playback(if (s.live) "tv" else if (items.getOrNull(index)?.season != null) "series" else "movie", "recovery", "attempt $reconnect")  // i18n-ignore
        loadMedia(items[index], subFile, resumeAt)
    }
    // the guide of this channel was moved: now / next in the info bar follow at once
    LaunchedEffect(EpgShift.rev) { val c = item.channel; if (EpgShift.rev > 0 && s.live && c != null && p != null) nowNext = try { Repo.nowNext(p, c) } catch (_: Exception) { nowNext } }
    LaunchedEffect(showInfo, index, playing, bar) { if (showInfo && !bar && (s.live || playing)) { delay(5000); showInfo = false } }
    LaunchedEffect(Unit) { while (true) { position = player.currentPosition; duration = player.duration.coerceAtLeast(0); delay(500) } }
    // time watched for Settings › Diagnostics
    LaunchedEffect(Unit) {
        while (true) {
            delay(10_000)
            if (player.isPlaying) { val it = items.getOrNull(index); Stats.watch(if (s.live) "tv" else if (it?.season != null) "ser" else "mov", 10_000, if (s.live) it?.title else null) }
            if (buffering && player.playWhenReady) Stats.stall(10_000)
        }
    }
    // a stream that freezes (no progress for a few seconds) is quietly connected again, like switching away and back
    // three signs of a frozen stream: the time stops, the picture stops (time still running) or no new data comes in
    LaunchedEffect(index) {
        var last = -1L; var lastFrames = -1; var lastBuf = -1L; var stuck = 0L; var why = ""
        while (true) {
            delay(500)
            if (!Recover.on || error != null || resume != null || !player.playWhenReady || !readyOnce[0]) { stuck = 0; last = -1; lastFrames = -1; continue }
            val pos = player.currentPosition
            val counters = player.videoDecoderCounters?.also { it.ensureUpdated() }
            val frames = counters?.renderedOutputBufferCount ?: -1
            val buf = player.bufferedPosition
            val state = player.playbackState
            val active = state == Player.STATE_BUFFERING || state == Player.STATE_READY
            val timeStuck = pos == last
            val picStuck = videoH > 0 && frames >= 0 && frames == lastFrames && state == Player.STATE_READY
            val dur = player.duration
            val dataStuck = buf == lastBuf && player.totalBufferedDuration < 800 && (dur <= 0 || buf < dur - 3000)
            if (active && (timeStuck || picStuck || dataStuck)) {
                stuck += 500; why = if (picStuck && !timeStuck) "slika stoji" else if (timeStuck) "vrijeme stoji" else "ne stižu podaci"
            } else {
                stuck = 0
                // the picture moves again: back to normal
                if ((gaveUp || frozenMsg) && pos != last && last >= 0) { gaveUp = false; frozenMsg = false; reconnect = 0 }
            }
            last = pos; lastFrames = frames; lastBuf = buf
            // a match from Sport: stuck 2 s → reconnect up to 2 times → another channel with the same match
            val match = MatchWatch.on(items.getOrNull(index)?.url)
            val waitMs = if (match) 2000L else Recover.waitMs
            val tries = if (match) 2 else 4
            if (stuck >= waitMs && reconnect < tries) {
                stuck = 0; reconnect++; Stats.recovery(); DiagEvents.add("stall", "picture stopped, recovery try $reconnect · " + (items.getOrNull(index)?.title ?: ""))  // i18n-ignore
                (items.getOrNull(index)?.title ?: "").let { t -> if (reconnect == 1) StreamLog.event("freeze", t); StreamLog.event("try", t) }
                StreamLog.add(listOf(items.getOrNull(index)?.title ?: "", " · ", tr(why), " · ", trf("spajam ponovo (%s/4)", reconnect)).joinToString(""))  // i18n-ignore
                retryToken++
            } else if (stuck >= waitMs && reconnect >= tries) {
                // 4 tries did not help: backup stream once, then a new try every 20 s with a message on screen
                if (!gaveUp) { gaveUp = true; stuck = 0; giveUp(null) }
                else if (stuck >= 20_000L) {
                    stuck = 0; frozenMsg = true
                    StreamLog.add(listOf(items.getOrNull(index)?.title ?: "", " · ", tr("pokušavam ponovo svakih 20 s")).joinToString(""))  // i18n-ignore
                    retryToken++
                }
            }
        }
    }
    LaunchedEffect(index) { gaveUp = false; frozenMsg = false; subBase = null; subShiftMs = 0L; emb.set(SubSync.embedded(s.items.getOrNull(index)?.url), 0L); if (!s.live) while (true) { delay(15_000); if (player.isPlaying) saveProgress(background = true) } }

    BackHandler(enabled = dialog != null || side != null || resume != null || bar || (skipPill == "credits" && !autoCancel) || (s.live && lv != LiveUi.NONE)) {
        when {
            s.live && lv != LiveUi.NONE && dialog == null && side == null -> lv = LiveUi.back(lv)
            skipPill == "credits" && !autoCancel -> { autoCancel = true; skipPill = null }
            resume != null -> { resume = null; player.seekTo(0); player.play() }
            dialog != null -> dialog = null
            bar -> { bar = false; showInfo = false }
            side == "channels" || side == "groups" -> { side = null; sideGroup = null }
            else -> { side = null; sideGroup = null }
        }
    }

    val subsUi: @Composable (() -> Unit) -> Unit = { done -> SubsPanel(item, tracksOf(player, MC.TRACK_TYPE_TEXT), subFile, online = !s.live, onDismiss = done,
            onShift = if (s.live) null else ({ if (subFile != null) dialog = "subsync" }), shiftOk = subFile != null,
            // owner 30.11.: Pomak titla (sync) — ±1…30 s added to the active subtitle file at once, "Vrati na zadano" back to the original
            shift = if (s.live) null else SubShift(if (subFile != null) subShiftMs else emb.ms, subFile != null || tracksOf(player, MC.TRACK_TYPE_TEXT).any { it.selected },
                earlierOk = subFile != null,
                apply = { d ->
                    val base = subBase ?: subFile
                    if (base == null) emb.set((emb.ms + d).coerceAtLeast(0L), player.currentPosition)
                    else {
                        subBase = base; subShiftMs += d
                        try {
                            val path = if (subShiftMs == 0L) base else SubSync.shift(base, -subShiftMs).path
                            subFile = path; SubMem.set(item.url, "f:$path"); loadMedia(item, path, player.currentPosition)
                        } catch (_: Exception) { Toast.makeText(ctx, tr("Ovaj titl se ne može uskladiti"), Toast.LENGTH_LONG).show() }
                    }
                },
                reset = { emb.set(0L, player.currentPosition); val base = subBase; if (base != null && subShiftMs != 0L) { subShiftMs = 0L; subFile = base; SubMem.set(item.url, "f:$base"); SubSync.forget(item.url); loadMedia(item, base, player.currentPosition) } },
                sync = {
                    val base = subBase ?: subFile
                    if (base == null) { if (emb.ms > 0) SubSync.keepEmbedded(item.url, emb.ms) }
                    else try {
                        val f = SubSync.sync(item.url, base, player.currentPosition, -subShiftMs)
                        subFile = f.path; subBase = f.path; subShiftMs = 0L; SubMem.set(item.url, "f:" + f.path); loadMedia(item, f.path, player.currentPosition)
                    } catch (_: Exception) { Toast.makeText(ctx, tr("Ovaj titl se ne može uskladiti"), Toast.LENGTH_LONG).show() }
                }),
            onOff = { if (!s.live) { SubMem.set(item.url, "off"); SubSync.forget(item.url) }; emb.set(0L, 0L); subFile = null; subBase = null; subShiftMs = 0L; player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, true).build(); done() },
            onTrack = { t ->
                // only one subtitle on screen: a downloaded file is taken out of the stream first, then the provider track is chosen
                val lang = try { t.group.getTrackFormat(t.index).language } catch (_: Exception) { null }
                if (!s.live) { SubMem.set(item.url, "t:" + (lang ?: "")); SubSync.forget(item.url) }
                subBase = null; subShiftMs = 0L; emb.set(0L, 0L)
                if (subFile != null) {
                    subFile = null
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(MC.TRACK_TYPE_TEXT)
                        .setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, false).setPreferredTextLanguage(lang).build()
                    loadMedia(item, null, player.currentPosition)
                } else player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index)).build()
                done()
            },
            onFile = { path ->
                if (!s.live) { SubMem.set(item.url, "f:$path"); SubSync.forget(item.url) }
                subFile = path; subBase = null; subShiftMs = 0L; emb.set(0L, 0L)
                // the downloaded file replaces the provider's subtitle (never both on screen)
                val code = java.io.File(path).name.removeSuffix(".srt").substringAfterLast('.').takeIf { it.length in 2..3 }
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(MC.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, false).setPreferredTextLanguage(code).build()
                loadMedia(item, path, player.currentPosition)
                done()
            }) }
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(focus)
            .onPreviewKeyEvent { e ->
                val okKey = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                // BUG 05 — Back first, here at the top of the player, before any panel or Compose's own focus logic can
                // swallow it (the floating panels keep the arrows inside, and Compose used Back to exit them and then
                // dropped it). One physical press = one step: armed on key-down, done on key-up, only for the top layer.
                if (s.live && (e.key == Key.Back || e.key == Key.Escape) && dialog == null && resume == null && !clearAsk &&
                    (lv != LiveUi.NONE || side == "channels" || side == "groups")) {
                    if (e.type == KeyEventType.KeyDown) { if (e.nativeKeyEvent.repeatCount == 0) backArmed = true }
                    else if (e.type == KeyEventType.KeyUp && backArmed) {
                        backArmed = false
                        when {
                            side != null -> { side = null; sideGroup = null }                                  // channel list → picture
                            lv == LiveUi.OPTIONS && altFocused -> { try { (liveFrs[lastAct] ?: liveFrs.values.firstOrNull())?.requestFocus() } catch (_: Exception) {} }              // SAME EVENT panel → dock
                            lv == LiveUi.EPG && epgDirect -> { lv = LiveUi.NONE; epgDirect = false }           // ▶ EPG → picture
                            else -> lv = LiveUi.back(lv)                                                         // sub → More → dock → picture
                        }
                    }
                    return@onPreviewKeyEvent true
                }
                // BUG 04 — live TV: short OK = pause / play (only where the stream really can), long OK = nothing at all;
                // the repeats and the release of a long press are swallowed, so nothing else ever gets them
                if (s.live && okKey && (lv == LiveUi.NONE || lv == LiveUi.INFO) && dialog == null && side == null && resume == null && !bar && error == null && digits.isEmpty() && favAsk == null) {
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) { okLong = false; keyTick++; return@onPreviewKeyEvent true }
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount > 0) { okLong = true; return@onPreviewKeyEvent true }
                    if (e.type == KeyEventType.KeyUp) {
                        if (!okLong) {
                            if (player.isCurrentMediaItemSeekable || Tech.livePause) {
                                if (player.isPlaying) player.pause() else player.play()
                            } else Toast.makeText(ctx, tr("Pauza nije dostupna za ovaj kanal"), Toast.LENGTH_SHORT).show()
                        }
                        okLong = false
                        return@onPreviewKeyEvent true
                    }
                }
                if (e.type == KeyEventType.KeyDown) keyTick++
                if (dialog != null || side != null || resume != null || bar || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                // an open action bar or panel gets the keys itself (nothing reaches the player underneath)
                if (s.live && lv == LiveUi.OPTIONS && altCount > 1 && !altFocused && e.key == Key.DirectionUp) { runCatching { altFr.requestFocus() }; return@onPreviewKeyEvent true }
                if (s.live && lv != LiveUi.NONE && lv != LiveUi.INFO) return@onPreviewKeyEvent false
                if (error != null && (e.key == Key.DirectionCenter || e.key == Key.Enter)) { error = null; retried = false; reconnect = 0; retryToken++; return@onPreviewKeyEvent true }
                // live: numbers on the remote pick a channel; 0 alone goes back to the previous channel
                val d = digitOf(e.key)
                if (s.live && d != null) {
                    if (digits.isEmpty() && d == 0) { if (prevIndex in 0 until n) index = prevIndex; return@onPreviewKeyEvent true }
                    if (digits.length < 4) { digits += d; digitTick++ }
                    return@onPreviewKeyEvent true
                }
                if (s.live && digits.isNotEmpty() && (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter)) {
                    val t = (digits.toIntOrNull() ?: 0) - 1; digits = ""
                    if (t !in items.indices) return@onPreviewKeyEvent true
                    if (t >= 0) index = t
                    return@onPreviewKeyEvent true
                }
                // series: OK on "Skip intro" / "Next episode" (the app remembers where they are in this series)
                val ser = if (item.season != null) item.search else null
                // Up Next (10 s): ◀ ▶ choose Play next / Cancel autoplay, OK does it, Back cancels
                if (ser != null && skipPill == "credits" && (e.key == Key.DirectionLeft || e.key == Key.DirectionRight)) { upSel = 1 - upSel; return@onPreviewKeyEvent true }
                if (ser != null && skipPill == "credits" && upSel == 1 && (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter)) {
                    autoCancel = true; skipPill = null; return@onPreviewKeyEvent true
                }
                if (ser != null && skipPill != null && (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter)) {
                    val pos = player.currentPosition; val dur = player.duration; val mem = SkipMem.of(ser)
                    if (skipPill == "recap") {
                        // to the start of the intro if it is known (the recap is right before it), else 60 s on – remembered for the series
                        val to = if (mem.introEnd > 0 && mem.introStart > pos + 5_000L) mem.introStart else pos + 60_000L
                        SkipMem.learnRecap(ser, to); player.seekTo(to)
                    } else if (skipPill == "intro") { if (mem.introEnd > 0) player.seekTo(mem.introEnd) }
                    else { if (dur > 0 && mem.creditsLeft == 0L) SkipMem.learnCredits(ser, dur - pos); saveProgress(done = true); if (index < n - 1) index++ }
                    skipPill = null
                    return@onPreviewKeyEvent true
                }
                // ⏭ near the end: from now on the next episode starts at this point of every episode of the series
                if (ser != null && e.key == Key.MediaNext && index < n - 1) {
                    val left = player.duration - player.currentPosition
                    if (left in 15_000L..600_000L) SkipMem.learnCredits(ser, left)
                    saveProgress(done = true); index++
                    return@onPreviewKeyEvent true
                }
                when (e.key) {
                    Key.Menu, Key.Info -> { dialog = "menu"; true }
                    Key.DirectionUp, Key.ChannelUp -> if (s.live && e.key == Key.ChannelUp) { index = (index - 1 + n) % n; true }
                        else if (s.live) { epgDirect = false; lv = LiveUi.OPTIONS; true } else { showInfo = true; true }
                    // ▼ opens the channel options (the bar); CH− changes the channel
                    Key.DirectionDown, Key.ChannelDown -> if (s.live && e.key == Key.ChannelDown) { index = (index + 1) % n; true }
                        else if (s.live) { epgDirect = false; lv = LiveUi.OPTIONS; true }
                        else { bar = true; showInfo = true; true }
                    // live with archive: ◀◀ goes 5 minutes back through the provider's archive, ▶▶ forward (back to live at the end)
                    Key.MediaRewind -> if (!s.live) { player.seekTo((player.currentPosition - step).coerceAtLeast(0)); showInfo = true; true }
                        else { liveShift(-1); true }
                    Key.MediaFastForward -> if (!s.live) { player.seekTo(player.currentPosition + step); showInfo = true; true }
                        else { liveShift(1); true }
                    Key.DirectionLeft -> if (!s.live) { player.seekTo((player.currentPosition - bwd).coerceAtLeast(0)); showInfo = true; true }
                        else { lv = LiveUi.NONE; side = "channels"; showInfo = false; true }
                    Key.DirectionRight -> if (!s.live) { player.seekTo(player.currentPosition + fwd); showInfo = true; true }
                        else { epgDirect = true; lv = LiveUi.EPG; true }
                    Key.MediaPause, Key.MediaPlay -> { if (!s.live || Tech.livePause) { if (e.key == Key.MediaPause) player.pause() else player.play() }; showInfo = true
                        if (!s.live && e.key == Key.MediaPause) bar = true; true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause -> {
                        if (s.live) {
                            if (e.key != Key.MediaPlayPause) { showInfo = true; bar = true }
                            else { if (Tech.livePause) { if (player.isPlaying) player.pause() else player.play() }; showInfo = true }
                        }
                        else if (e.key == Key.MediaPlayPause) { if (player.isPlaying) { player.pause(); bar = true } else player.play(); showInfo = true }
                        else { showInfo = true; bar = true }
                        true
                    }
                    else -> false
                }
            }
            .focusable()
            // phone / touch screen: a tap on the picture opens the controls (a second tap closes them), like OK on the remote
            .pointerInput(Unit) {
                detectTapGestures(onTap = {
                    if (dialog == null && side == null) {
                        if (bar) { bar = false; showInfo = false } else { showInfo = true; bar = true }
                    }
                })
            },
    ) {
        // the picture always stays full screen; the lists and the guide open over it (no black hole, no resizing of the picture)
        Box(Modifier.fillMaxSize()) {
            AndroidView(
                factory = { c ->
                    PlayerView(c).apply {
                        this.player = player
                        // after PlayerView's own listener: picture subtitles get the chosen size too
                        val pv = this
                        player.addListener(object : androidx.media3.common.Player.Listener {
                            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
                                // the stream's own subtitle with a shift: PlayerView has just shown the cues — take them off and show them later
                                if (emb.ms > 0 && subFile == null && pv.subtitleView != null) { pv.subtitleView?.setCues(emptyList()); emb.hold(player.currentPosition, cueGroup.cues, pv.subtitleView!!, player); return }
                                if (cueGroup.cues.any { it.bitmap != null }) pv.subtitleView?.setCues(scaleBitmapCues(cueGroup.cues))
                            }
                            override fun onPositionDiscontinuity(o: androidx.media3.common.Player.PositionInfo, n: androidx.media3.common.Player.PositionInfo, reason: Int) {
                                if (emb.ms > 0) { emb.clear(); pv.subtitleView?.setCues(emptyList()) }
                            }
                            // Phase H3: the screen stays on while playing or loading, not while paused (Android may sleep then)
                            override fun onEvents(p: androidx.media3.common.Player, events: androidx.media3.common.Player.Events) {
                                pv.keepScreenOn = p.playWhenReady && p.playbackState != androidx.media3.common.Player.STATE_ENDED && p.playbackState != androidx.media3.common.Player.STATE_IDLE
                            }
                        })
                        useController = false
                        keepScreenOn = true
                        isFocusable = false
                        descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                        setKeepContentOnPlayerReset(true)   // a silent reconnect keeps the last picture on screen
                        // subtitle size, font and look from the player settings
                        subtitleView?.let { applySubStyle(it) }
                    }
                },
                update = { v ->
                    @Suppress("UNUSED_VARIABLE") val sr = SubStyle.rev
                    v.subtitleView?.let { applySubStyle(it) }
                    // a list on the left or the guide on the right: the subtitles move into the free part of the picture (never cut)
                    if (Prefs.bool("sub_shift", true)) v.subtitleView?.let { sv ->
                        val dens = v.resources.displayMetrics.density
                        val l = if (side == "channels" || side == "groups") (v.width * 0.5f).toInt() else 0
                        val r = if (side == "epg") (v.width * 0.4f).toInt() else 0
                        if (sv.paddingLeft != l || sv.paddingRight != r) sv.setPadding(l, sv.paddingTop, r, sv.paddingBottom)
                    }
                    v.resizeMode = when (resize) {
                        3 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
                        4 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        5 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    } },
                modifier = when (resize) {
                    1 -> Modifier.fillMaxSize().wrapContentSize().aspectRatio(4f / 3f)
                    2 -> Modifier.fillMaxSize().wrapContentSize().aspectRatio(16f / 9f)
                    else -> Modifier.fillMaxSize()
                },
            )
        }

        if (buffering && error == null) Box(Modifier.align(Alignment.Center)) { Loading("") }

        // resolution in the top right corner
        val showRes = videoH > 0 && side == null && (Look.resBadge == 2 || (Look.resBadge == 1 && System.currentTimeMillis() < resUntil))
        LaunchedEffect(resUntil) { if (resUntil > 0) { delay(resUntil - System.currentTimeMillis() + 100); resUntil = resUntil } }
        if (showRes) Box(Modifier.align(Alignment.TopEnd).padding(24.dp).clip(Rnd(10.dp)).background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 6.dp)) {
            T("${qualityLabel(videoH)} · ${videoW}×$videoH" + (if (fps > 0) " · ${fps.toInt()} FPS" else ""), 14.sp, Color.White, FontWeight.SemiBold)
        }

        // channel number typed on the remote: shown top right, switches after 1.5 s
        LaunchedEffect(digitTick) {
            if (digits.isEmpty()) return@LaunchedEffect
            delay(1500)
            val t = ((digits.toIntOrNull() ?: 0) - 1).takeIf { it in items.indices } ?: -1   // 3.0.1.0: numbers = on-screen order
            if (t >= 0) index = t
            delay(if (t >= 0) 0 else 1200); digits = ""
        }
        if (digits.isNotEmpty()) {
            val m = items.getOrNull((digits.toIntOrNull() ?: 0) - 1)
            Row(Modifier.align(Alignment.TopEnd).padding(top = 36.dp, end = 44.dp).clip(Rnd(18.dp)).background(Color(0xE6141416))
                .border(1.dp, Color(0x1FFFFFFF), Rnd(18.dp)).padding(horizontal = 22.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                T(digits, 46.sp, Color.White, FontWeight.ExtraBold)
                Box(Modifier.width(1.dp).height(46.dp).background(Color(0x26FFFFFF)))
                if (m?.channel != null) {
                    ChannelLogo(m.channel, 42.dp)
                    Column { T(m.title, 17.sp, Color.White, FontWeight.Bold); T("OK odmah", 12.sp, C.Soft) }
                } else T(trf("Nema kanala %s", digits), 16.sp, C.Soft)
            }
        }
        // NEW DAWN: a quiet pill top right while the same channel reconnects (the last picture stays on screen)
        // owner 30.12.2026 (approved mockup stream cards): films and episodes show the same pill — the position is kept
        if (Nd.on && Recover.on && (Recover.showSteps || !s.live) && reconnect >= 1 && error == null && ndOffer == null) {
            Row(Modifier.align(Alignment.TopEnd).padding(top = 28.dp, end = 36.dp).ndPanel(20.dp).padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Nd.Yellow))
                T(if (s.live) trf("Slika stala · spajam ponovo %s/4", reconnect.coerceAtMost(4)) else trf("Spajam ponovo %s/4 · nastavlja od istog mjesta", reconnect.coerceAtMost(4)), 14.sp, Nd.Text)
            }
        }
        filmAlt?.let { o ->
            NdFilmSwitchCard(o, onNow = {
                filmAlt = null
                if (items.getOrNull(index) == o.cur) {
                    items = items.toMutableList().also { l -> l[index] = o.cur.copy(url = o.url) }
                    reconnect = 0; gaveUp = false; frozenMsg = false
                    loadMedia(items[index], null, o.pos)
                }
            }, onStay = { filmAlt = null; frozenMsg = true })
        }
        ndOffer?.let { o ->
            fun go() {
                ndOffer = null
                if (items.getOrNull(index) != o.cur) return
                items = items.toMutableList().also { l -> l[index] = o.cur.copy(url = o.alt.url, channel = o.alt) }
                reconnect = 0; gaveUp = false; frozenMsg = false
                loadMedia(items[index], null, 0L)
            }
            NdSwitchCard(o, onNow = { go() }, onMore = { ndOffer = null; lv = LiveUi.OPTIONS }, onStay = { ndOffer = null; frozenMsg = true })
        }
        // live stream dropped: trying again by itself
        if (!Nd.on && Recover.on && reconnect >= 3 && error == null) {
            Row(Modifier.align(Alignment.TopEnd).padding(24.dp).clip(Pill).background(Color(0xCC0E101A)).padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFFFFC53D)))
                T("Ponovo spajam…", 13.sp, Color.White, FontWeight.SemiBold)
            }
        }
        if (!Recover.on && reconnect > 0 && error == null && s.live) {
            Column(Modifier.align(Alignment.Center).clip(Rnd(22.dp)).background(Color(0xE6141416)).border(1.dp, Color(0x1FFFFFFF), Rnd(22.dp)).padding(horizontal = 30.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                T("Spajam ponovo…", 20.sp, Color.White, FontWeight.Bold)
                T(trf("Veza s kanalom %s je prekinuta", item.title), 13.sp, C.Soft, maxLines = 2)
                T(trf("Pokušaj %s od 3", reconnect), 13.sp, C.Soft)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..3).forEach { k -> Box(Modifier.width(28.dp).height(4.dp).clip(Pill).background(if (k <= reconnect) Color.White else Color(0x33FFFFFF))) }
                }
            }
        }
        // sleep timer: stops and goes home when the time is up
        LaunchedEffect(Sleep.until) {
            val u = Sleep.until; if (u <= 0) return@LaunchedEffect
            delay((u - System.currentTimeMillis()).coerceAtLeast(0))
            if (Sleep.until == u) { Sleep.until = 0; player.pause(); nav.root(Screen.Home) }
        }

        // daily watching limit (Settings › Simple mode and PIN): when the time is used up, the PIN is needed to go on today
        var limitPin by remember { mutableStateOf(false) }
        LaunchedEffect(playing) {
            while (playing) {
                delay(60_000L)
                if (WatchLimit.tick() && !limitPin) { player.pause(); limitPin = true }
            }
        }
        if (limitPin) PinDialog("Dnevno vrijeme je isteklo", tr("Unesi PIN za još gledanja danas"), onDismiss = { limitPin = false; nav.back() }) { pin ->
            val err = Lock.check(pin); if (err == null) { WatchLimit.allowToday(); limitPin = false; player.play() }; err
        }

        favAsk?.let { ch ->
            val lists = Favs.lists(ctx)
            val inFav = Favs.inAny(ctx, ch)
            Popup(if (inFav) trf("Ukloniti %s iz favorita?", ch.name) else trf("Dodati %s u favorite?", ch.name), { favAsk = null }) {
                OptionRow("Da", R.drawable.lc_check, color = C.Green) {
                    if (inFav) lists.forEach { l -> if (Favs.contains(l.id, ch)) Favs.toggle(l.id, ch) }
                    else (lists.firstOrNull() ?: Favs.addList(ctx, tr("Favoriti"))).let { Favs.toggle(it.id, ch) }
                    android.widget.Toast.makeText(ctx, tr(if (inFav) "Uklonjeno iz favorita" else "Dodano u favorite"), android.widget.Toast.LENGTH_SHORT).show()
                    favAsk = null
                }
                OptionRow("Ne", R.drawable.lc_x) { favAsk = null }
            }
        }

        // series: "Skip intro" and "Next episode" when the end credits start (times learned per series)
        LaunchedEffect(index, s.live) {
            skipPill = null; var autoDone = false; var autoRecap = false; var creditsAt = 0L
            val ser = (if (item.season != null) item.search else null) ?: return@LaunchedEffect
            if (s.live) return@LaunchedEffect
            while (true) {
                delay(500)
                val pos = player.currentPosition; val dur = player.duration
                val mem = SkipMem.of(ser)
                val mode = Prefs.long("skip_intro", 0).toInt()   // 0 button, 1 by itself, 2 off
                var pill: String? = null
                // "Previously on…" at the very start: learned per series; a series whose intro starts in the first 20 s has no recap
                val rMode = Prefs.long("skip_recap", 0).toInt()
                if (rMode != 2) {
                    if (mem.recapEnd > 0 && pos in 2_000L until mem.recapEnd - 1500) {
                        if (rMode == 1 && !autoRecap) { autoRecap = true; player.seekTo(mem.recapEnd) } else pill = "recap"
                    } else if (mem.recapEnd == 0L && pos in 3_000L..60_000L && !(mem.introEnd > 0 && mem.introStart < 20_000L)) pill = "recap"
                }
                if (mode != 2 && pill == null) {
                    if (mem.introEnd > 0 && pos >= mem.introStart && pos < mem.introEnd - 1500) {
                        if (mode == 1 && !autoDone) { autoDone = true; player.seekTo(mem.introEnd) } else pill = "intro"
                    }
                    // approved: no guessed intro length — Skip intro only with a valid saved marker
                }
                if (Prefs.bool("next_ep", true) && !autoCancel && index < n - 1 && dur > 120_000L) {
                    val thr = if (mem.creditsLeft > 0) mem.creditsLeft else 40_000L
                    if (dur - pos in 1..thr) { pill = "credits"; if (creditsAt == 0L) creditsAt = System.currentTimeMillis() }
                    else creditsAt = 0L
                    if (creditsAt > 0) { creditsLeft10 = (10 - ((System.currentTimeMillis() - creditsAt) / 1000).toInt()).coerceAtLeast(0); if (creditsLeft10 == 0) { saveProgress(done = true); index++; break } }
                }
                skipPill = pill
            }
        }
        // "Skip intro" / "Next episode in 10 s" in the lower right corner
        // Up Next (spec 04): 10 s card with Play next / Cancel autoplay; ◀ ▶ choose, OK does it, Back cancels
        if (skipPill == "credits" && !autoCancel) Box(Modifier.fillMaxSize().padding(end = 48.dp, bottom = 56.dp), contentAlignment = Alignment.BottomEnd) {
            val nx = items.getOrNull(index + 1)
            Column(Modifier.widthIn(max = 420.dp).clip(Rnd(18.dp)).background(Color(0xE6142036)).border(1.dp, Color(0x29FFFFFF), Rnd(18.dp)).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T(trf("Sljedeća epizoda za %s s", creditsLeft10), 13.sp, Silver.TextSoft, FontWeight.SemiBold)
                T(listOfNotNull(nx?.season?.let { sn -> nx.episode?.let { "S%02dE%02d".format(sn, it) } }, nx?.subtitle).joinToString(" — "), 17.sp, Color.White, FontWeight.Bold, maxLines = 2)  // i18n-ignore
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("Pusti sljedeću", "Otkaži automatsko").forEachIndexed { i, l ->
                        Box(Modifier.clip(Rnd(20.dp)).background(if (upSel == i) Color.White else Color(0x1FFFFFFF)).border(1.dp, if (upSel == i) Color.White else Color(0x33FFFFFF), Rnd(20.dp))
                            .padding(horizontal = 16.dp, vertical = 9.dp)) { T(l, 14.sp, if (upSel == i) Color(0xFF111113) else Color.White, FontWeight.SemiBold) }
                    }
                }
            }
        }
        skipPill?.takeIf { it != "credits" }?.let { k ->
            Box(Modifier.fillMaxSize().padding(end = 40.dp, bottom = 90.dp), contentAlignment = Alignment.BottomEnd) {
                Row(Modifier.clip(Pill).background(Color.White).padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    T(when (k) { "recap" -> tr("Preskoči prethodno"); "intro" -> tr("Preskoči uvod"); else -> trf("Sljedeća epizoda za %s s", creditsLeft10) }, 15.sp, Color(0xFF111113), FontWeight.Bold)
                    T("OK", 11.sp, C.Muted, FontWeight.Bold)  // i18n-ignore
                }
            }
        }
        // watching behind live through the archive: how far, in the corner
        if (s.live && shiftFrom > 0 && error == null) Box(Modifier.fillMaxSize().padding(top = 28.dp, end = 32.dp), contentAlignment = Alignment.TopEnd) {
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(shiftFrom) { while (true) { now = System.currentTimeMillis(); delay(30_000) } }
            val mins = ((now - (shiftFrom + player.currentPosition.coerceAtLeast(0))) / 60_000).toInt().coerceAtLeast(1)
            Row(Modifier.clip(Pill).background(Color(0xCC000000)).padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Ico(R.drawable.lc_rotate_ccw, 15.dp, Color.White)
                T(trf("−%s min iza uživo", mins), 14.sp, Color.White, FontWeight.SemiBold)
            }
        }
        // the stream sends no picture and no backup was found: say it plainly (a new try runs every 20 s)
        if (frozenMsg && error == null) Box(Modifier.fillMaxSize().padding(bottom = 70.dp), contentAlignment = Alignment.BottomCenter) {
            Row(Modifier.clip(Pill).background(Color(0xCC000000)).padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                T("Kanal trenutno ne šalje sliku · pokušavam ponovo…", 15.sp, Color.White, FontWeight.SemiBold)
            }
        }

        error?.let { msg ->
            Column(Modifier.align(Alignment.Center).clip(Rnd(20.dp)).background(Color(0xE6151A23)).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T(msg, 18.sp, Color.White, FontWeight.SemiBold, maxLines = 3)
                T(if (s.live) "OK pokušaj ponovo · ▲ ▼ drugi kanal · Nazad za izlaz" else "OK pokušaj ponovo · Meni › Eksterni player · Nazad za izlaz", 14.sp, C.Soft, maxLines = 2)
            }
        }

        // films and series (spec 03/04): video only while playing; OK or ▼ shows the controls without pausing,
        // PAUSE shows the paused overlay; the four icons open their menus upward; 5 s without a key hides it again
        if (!s.live && (showInfo || bar) && side == null && error == null) {
            LaunchedEffect(bar, keyTick, playing, vmenu) { if (playing && vmenu == null) { delay(5000); bar = false; showInfo = false } }
            val playFr = remember { FocusRequester() }
            LaunchedEffect(bar) { if (bar) { delay(60); playFr.tryFocus() } }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.40f to Color.Transparent, 1f to Color(0xE6000000))))
            if (!playing) Box(Modifier.fillMaxSize().background(Color(0x59000000)))
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 56.dp, end = 56.dp, bottom = 34.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (!playing) T("Pauzirano", 14.sp, Silver.TextSoft, FontWeight.SemiBold)
                        T(item.title, 28.sp, Color.White, FontWeight.Bold, maxLines = 1)
                        if (item.subtitle != null) T(item.subtitle, 16.sp, Color(0xFFDDE1E6), maxLines = 1)
                    }
                }
                // 3.0.0.6: with the controls open, ▲ from the buttons lands on the progress bar; ◀ ▶ there move it, ▼ goes back to the buttons
                var seekFocused by remember { mutableStateOf(false) }
                var seekSum by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
                if (Nd.on && seekFocused && seekSum != 0L) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    val m = kotlin.math.abs(seekSum) / 1000
                    Box(Modifier.clip(Rnd(10.dp)).background(Color(0xCC111318)).border(1.dp, Color(0x40FFFFFF), Rnd(10.dp)).padding(horizontal = 14.dp, vertical = 5.dp)) {
                        T((if (seekSum > 0) "»» +" else "«« −") + (if (m >= 60) trf("%s min", m / 60) else trf("%s s", m)) + "  ·  " + tr("OK pušta"), 16.sp, Color.White, FontWeight.SemiBold)  // i18n-ignore
                    }
                }
                if (duration > 0) Row(
                    (if (bar) Modifier
                        .onFocusChanged { seekFocused = it.isFocused }
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            // owner 30.12.2026 (approved mockup seek): holding ◀ ▶ goes faster — 10 s, 30 s, 1 min, 5 min, 10 min
                            val rc = e.nativeKeyEvent.repeatCount
                            val st = if (!Nd.on) 0L else when { rc < 6 -> 10_000L; rc < 16 -> 30_000L; rc < 30 -> 60_000L; rc < 50 -> 300_000L; else -> 600_000L }
                            if (rc == 0) seekSum = 0L
                            when (e.key) {
                                Key.DirectionLeft -> { val d = if (st > 0) st else bwd; seekSum -= d; player.seekTo((player.currentPosition - d).coerceAtLeast(0)); position = player.currentPosition; keyTick++; true }
                                Key.DirectionRight -> { val d = if (st > 0) st else fwd; seekSum += d; player.seekTo((player.currentPosition + d).coerceAtMost(player.duration.coerceAtLeast(0))); position = player.currentPosition; keyTick++; true }
                                else -> false
                            }
                        }
                        .focusable()
                    else Modifier).padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    T(fmt(position), if (seekFocused) 16.sp else 14.sp, Color.White, if (seekFocused) FontWeight.Bold else FontWeight.Normal)
                    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).height(18.dp), contentAlignment = Alignment.CenterStart) {
                        val f = (position.toFloat() / duration).coerceIn(0f, 1f)
                        Box(Modifier.fillMaxWidth().height(if (seekFocused) 8.dp else 4.dp).clip(Rnd(4.dp)).background(Color(0x40FFFFFF))) {
                            Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(Color.White))
                        }
                        // the knob shows only while the bar has the focus, sitting where the film is now
                        if (seekFocused) Box(Modifier.offset(x = (maxWidth - 18.dp) * f).size(18.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape).background(Color.White))
                    }
                    T("−" + fmt((duration - position).coerceAtLeast(0)), 14.sp, Silver.TextSoft)  // i18n-ignore
                }
                // 3.0.0.9 (owner): all seven circles on ONE line — the row is aligned at the top; the left group is 66 dp high
                // (the big play button) and the four icons start 6 dp lower, so every circle's centre sits at 33 dp; the labels
                // of the four icons hang below that line. Before, the row was aligned at the bottom and the labels lifted the icons.
                // ROTARY 2027 (owner 29.11., reference CH_OPT): the film / episode controls are the horizontal rotor —
                // back · pause · forward · subtitles · audio · playback · picture; Pause in the middle; every menu opens as a rotor
                if (bar) {
                    val subT = tracksOf(player, MC.TRACK_TYPE_TEXT)
                    val subsOn = subFile != null || (!player.trackSelectionParameters.disabledTrackTypes.contains(MC.TRACK_TYPE_TEXT) && subT.any { it.selected })
                    val subLang = subT.firstOrNull { it.selected }?.group?.getTrackFormat(subT.first { it.selected }.index)?.language?.let { iso2(it) ?: it }
                    val audT = tracksOf(player, MC.TRACK_TYPE_AUDIO)
                    val audLang = audT.firstOrNull { it.selected }?.let { t -> t.group.getTrackFormat(t.index).language }?.let { iso2(it) ?: it }
                    val vItems = listOf(
                        RotorItem("back", trf("−%s s", Prefs.long("skip_back", 10)), R.drawable.lc_rotate_ccw),  // i18n-ignore
                        RotorItem("pause", tr(if (playing) "Pauza" else "Pusti"), if (playing) R.drawable.lc_pause else R.drawable.lc_play),
                        RotorItem("fwd", trf("+%s s", Prefs.long("skip_fwd", 10)), R.drawable.lc_rotate_cw),  // i18n-ignore
                        RotorItem(MI_SUBS, tr("Titlovi"), R.drawable.lc_captions, badge = subsOn),
                        RotorItem(MI_AUDIO, tr("Audio"), R.drawable.lc_volume),
                        RotorItem(MI_PLAYBACK, tr("Reprodukcija"), R.drawable.lc_gauge2, badge = player.playbackParameters.speed != 1f || Sleep.until > 0),
                        RotorItem(MI_PICTURE, tr("Slika"), R.drawable.lc_rectangle_horizontal, badge = resize > 0),
                    ).let { all ->
                        // NEW DAWN bar (approved): −10 · Pauza · +10 · CC · Jezik i titlovi · Tajmer · Više
                        // owner 30.12.2026 (approved mockup player_bar): PAUZA · TITLOVI · AUDIO · TAJMER · VIŠE — no ±10 s (seek on the bar,
                        // UP); short OK on TITLOVI turns them on / off, holding OK opens the subtitles; the language as a flag badge
                        if (!Nd.on) all else listOf(
                            all[1],
                            RotorItem(MI_SUBS, tr("Titlovi"), R.drawable.lc_captions, badge = subsOn, flag = if (subsOn) subLang?.take(2) else null),
                            RotorItem(MI_AUDIO, tr("Audio"), R.drawable.lc_volume, flag = audLang?.take(2)),
                            RotorItem("vsleep", tr("Tajmer"), R.drawable.lc_moon, badge = Sleep.until > 0),
                            RotorItem("vmore", tr("Više"), R.drawable.lc_more_horizontal))
                    }
                    RotorBar(vItems, VodBarMem.sel ?: "pause", onSelect = { VodBarMem.sel = it.id }, focusRequester = playFr,
                        onLong = if (Nd.on) ({ a -> if (a.id == MI_SUBS) vmenu = "vsubdrop" }) else null,
                        onActivate = { a ->
                            when {
                                Nd.on && a.id == MI_SUBS && subFile == null && subT.isNotEmpty() -> {
                                    val off = player.trackSelectionParameters.disabledTrackTypes.contains(MC.TRACK_TYPE_TEXT) || subT.none { it.selected }
                                    val b = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, !off)
                                    if (off && subT.none { it.selected }) b.setOverrideForType(TrackSelectionOverride(subT[0].group.mediaTrackGroup, subT[0].index))
                                    player.trackSelectionParameters = b.build()
                                    val name = subLang?.let { langName(it) } ?: subT.firstOrNull()?.label ?: ""
                                    Toast.makeText(ctx, if (off) tr("Titlovi") + ": " + name + "  ·  " + tr("Drži OK za više") else tr("Titlovi isključeni"), Toast.LENGTH_SHORT).show()
                                }
                                Nd.on && a.id == MI_SUBS && subFile == null -> vmenu = "vsubdrop"
                                else -> when (a.id) {
                                "back" -> player.seekTo((player.currentPosition - bwd).coerceAtLeast(0))
                                "pause" -> if (player.isPlaying) player.pause() else player.play()
                                "fwd" -> player.seekTo(player.currentPosition + fwd)
                                "cc" -> {
                                    // CC: subtitles on / off in one press (the chosen language stays)
                                    val off = player.trackSelectionParameters.disabledTrackTypes.contains(MC.TRACK_TYPE_TEXT)
                                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, !off).build()
                                    Toast.makeText(ctx, tr(if (off) "Titlovi uključeni" else "Titlovi isključeni"), Toast.LENGTH_SHORT).show()
                                }
                                else -> vmenu = a.id
                            }
                            }
                        })
                    // owner 30.12.2026 (bar stuck after Audio): when a list closes, the focus goes back to the bar
                    LaunchedEffect(vmenu) { if (vmenu == null) { delay(80); playFr.tryFocus() } }
                    when (vmenu) {
                        MI_SUBS -> subsUi { vmenu = null }
                        // owner 30.12.2026 (approved mockup player_bar): holding OK on TITLOVI — a short list above the bar:
                        // Isključeno, up to five of the film's subtitles (your languages first), DRUGI TITLOVI › opens the full page
                        "vsubdrop" -> {
                            val off = player.trackSelectionParameters.disabledTrackTypes.contains(MC.TRACK_TYPE_TEXT) || (subFile == null && subT.none { it.selected })
                            val pref = Prefs.subLangs.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                            val ranked = subT.sortedBy { t -> val l = iso2(t.group.getTrackFormat(t.index).language); pref.indexOf(l).let { if (it < 0) 99 else it } }.take(5)
                            NdSubsDrop(ranked.map { t -> Triple(t.group.getTrackFormat(t.index), t.selected && !off, t) }, off = off,
                                onOff = { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, true).build(); vmenu = null },
                                onMore = { vmenu = MI_SUBS }, onDismiss = { vmenu = null }) { t ->
                                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, false)
                                    .setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index)).build()
                                vmenu = null
                            }
                        }
                        MI_AUDIO -> if (Nd.on) NdAudioDrop(tracksOf(player, MC.TRACK_TYPE_AUDIO).map { t -> Triple(t.group.getTrackFormat(t.index), t.selected, t) },
                            shift = if (Tech.audioDelay) AudioDelay.label(AudioDelay.of(item.url)) else null,
                            onShift = { vmenu = null; bar = false; dialog = "adelay" }, onDismiss = { vmenu = null }) { t ->
                                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index)).build()
                                vmenu = null }
                        else Popup("Audio", { vmenu = null }) {
                            val tracks = tracksOf(player, MC.TRACK_TYPE_AUDIO)
                            if (tracks.isEmpty()) MenuRow(tr("Nije dostupno")) {}
                            tracks.forEach { t -> MenuRow(t.label, on = t.selected) {
                                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index)).build()
                                vmenu = null } }
                        }
                        MI_PLAYBACK -> PlaybackMenu(player.playbackParameters.speed, { player.setPlaybackSpeed(it); vmenu = null },
                            onStartOver = { player.seekTo(0); player.play(); vmenu = null },
                            startOverLabel = if (item.season != null) "Pusti epizodu od početka" else "Pusti od početka", series = item.season != null,
                            remainMs = (player.duration - player.currentPosition).takeIf { player.duration > 0 }, onDismiss = { vmenu = null })
                        MI_PICTURE -> PictureMenu(resize, { resize = it; Prefs.put("vod_fmt", it.toLong()); vmenu = null }) { vmenu = null }
                        "vsleep" -> PlaybackMenu(player.playbackParameters.speed, { vmenu = null }, onStartOver = null, series = item.season != null, only = "sleep",
                            remainMs = (player.duration - player.currentPosition).takeIf { player.duration > 0 }, onDismiss = { vmenu = null })
                        "vspeed" -> PlaybackMenu(player.playbackParameters.speed, { player.setPlaybackSpeed(it); vmenu = null }, onStartOver = null, only = "speed",
                            remainMs = (player.duration - player.currentPosition).takeIf { player.duration > 0 }, onDismiss = { vmenu = null })
                        "vmore" -> if (Nd.on) NdVodMore(series = item.season != null, hasNext = item.season != null && index < items.lastIndex,
                            speed = player.playbackParameters.speed, resize = resize, audioShift = if (Tech.audioDelay) AudioDelay.label(AudioDelay.of(item.url)) else null,
                            onDismiss = { vmenu = null }) { id ->
                            when (id) {
                                "speed" -> vmenu = "vspeed"
                                "start" -> { player.seekTo(0); player.play(); vmenu = null }
                                "pic" -> vmenu = MI_PICTURE
                                "subset" -> vmenu = MI_SUBS
                                "adelay" -> { vmenu = null; bar = false; dialog = "adelay" }
                                "info" -> { vmenu = null; bar = false; dialog = "info" }
                                "ext" -> { vmenu = null; bar = false; player.pause(); saveProgress(); dialog = "ext" }
                                "next" -> { vmenu = null; saveProgress(); index++ }
                            }
                        } else Popup(tr("Više"), { vmenu = null }) {
                            MenuRow(tr("Audio")) { vmenu = MI_AUDIO }
                            MenuRow(tr("Reprodukcija")) { vmenu = MI_PLAYBACK }
                            MenuRow(tr("Slika")) { vmenu = MI_PICTURE }
                        }
                    }
                }
            }
        }
        // ---- live TV (spec 07): video only; short OK = info; long OK = six centred actions; panels centred and opening upward
        if (s.live && side == null && error == null && lv != LiveUi.NONE) {
            // 3.0.2.4 (B5: "Catch-up unavailable" on every channel): a channel opened from Favourites / Recent / the same-event
            // list can carry an old copy without the archive days — the playlist's own entry (or, failing that, a variant of the
            // same channel that has an archive) is looked up once
            val chR by androidx.compose.runtime.produceState(item.channel, item.url, p?.id) {
                val c0 = item.channel
                if (p != null && c0 != null && !Catchups.has(p, c0))
                    value = try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Catchups.resolve(p, c0) } } catch (_: Exception) { null } ?: c0
            }
            val ch = chR
            LaunchedEffect(lv, keyTick) {
                if (lv == LiveUi.INFO) { delay(5000); lv = LiveUi.NONE }
                else if (lv == LiveUi.OPTIONS) { delay(8000); lv = LiveUi.NONE }
            }
            val liveEpg by androidx.compose.runtime.produceState<List<EpgItem>?>(null, item.url, lv == LiveUi.INFO || lv == LiveUi.EPG || (Nd.on && lv == LiveUi.OPTIONS)) {
                value = if (p != null && ch != null) try { Repo.epg(p, ch, 24) } catch (_: Exception) { emptyList() } else emptyList()
            }
            val catchupOk = ch != null && Catchups.has(p, ch)
            fun playArchive(e: EpgItem) {
                val c = ch ?: return
                val u = Catchups.url(p, c, e) ?: run { Toast.makeText(ctx, tr("Arhiva nije dostupna"), Toast.LENGTH_SHORT).show(); return }
                lv = LiveUi.NONE
                CatchupHist.add(CatchupHist.E(u, e.title, c, e.start, e.end, System.currentTimeMillis()))
                // archive playback is its own (non-live) player; Back comes back to this channel
                val pr = Watch.get(ctx, u)?.takeIf { it.started && !it.watched }
                nav.push(Screen.Player(listOf(PlayItem(e.title, u, c.logo, c.name + " · " + e.times(), startAt = pr?.pos ?: 0L)), 0, live = false))
            }
            fun tune(c: Channel) {
                val i = items.indexOfFirst { it.url == c.url }
                if (i >= 0) index = i else { items = listOf(PlayItem(c.name, c.url, c.logo, c.num.toString(), c)) + items.filterNot { it.url == c.url }; index = 0 }
            }
            // SAME EVENT (spec 11): only with the dock open and only when the guide proves other channels carry this event
            // owner 30.12.2026: DOWN must always show the other sources — the same channel from every active playlist
            // (prepared as soon as the channel starts) first, then other channels the guide shows with the same event
            val evAlts by androidx.compose.runtime.produceState(emptyList<Channel>(), item.url, lv == LiveUi.OPTIONS) {
                value = if (lv == LiveUi.OPTIONS && ch != null) try { SameEvent.find(ctx, ch) } catch (_: Exception) { emptyList() } else emptyList()
            }
            val alts = remember(sameShow, evAlts) { (sameShow + evAlts).distinctBy { it.url }.let { if (it.size > 1) it else emptyList() } }
            if (lv == LiveUi.OPTIONS && alts.size > 1) Box(Modifier.fillMaxSize().onFocusChanged { altFocused = it.hasFocus }) {
                SameEventPanel(alts, item.url, altFr) { c -> lv = LiveUi.NONE; altFocused = false; tune(c) }
            } else {
                if (altFocused) altFocused = false
                if (lv == LiveUi.OPTIONS) Box(Modifier.fillMaxSize()) {
                    T(if (!sameReady) tr("Tražim iste kanale…") else tr("Nema drugih izvora za ovaj kanal"), 15.sp, C.Text, FontWeight.Bold,
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 28.dp, end = 36.dp).dawnGlass(14.dp).padding(horizontal = 16.dp, vertical = 10.dp))
                }
            }
            androidx.compose.runtime.SideEffect { altCount = if (lv == LiveUi.OPTIONS) alts.size else 0 }
            // MASTER DIRECTIVE 04–07 (owner 30.11.): EPG, Picture, History, More and every child of More are the SHARED vertical
            // rotor over the whole picture — arc corner to corner, fixed frame at half height, rows on the arc, fading by distance.
            // The bottom control bar is not touched (08): it is drawn after this, above it, unchanged.
            if (lv in LIVE_ROTOR_PAGES) key(lv) {
                // NEW DAWN (owner 29.12.): the panel ~50 % bigger, a soft dark fade behind the list on the left (no hard edge),
                // the description in the middle on a see-through card, and room for the button bar below
                val ndD = androidx.compose.ui.platform.LocalDensity.current
                // owner 29.12.: the EPG list a little more compact than the other panels
                val ndBig = remember(ndD, lv) { androidx.compose.ui.unit.Density(ndD.density * (if (!Nd.on) 1f else if (lv == LiveUi.EPG) 1.16f else 1.32f), ndD.fontScale) }
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides ndBig, LocalNdSideCard provides false, LocalNdSidePlain provides true, LocalNdLeaveDown provides Nd.on, LocalNdArrowFocus provides (Nd.on && lv == LiveUi.EPG)) {
                Box(Modifier.fillMaxSize()
                    // owner 29.12.: a dark "foil" over the whole picture (a little darker on the left), no boxes — the channel still shows through
                    .background(if (Nd.on) androidx.compose.ui.graphics.Brush.horizontalGradient(0f to Color(0xD9000000), .45f to Color(0xA6000000), 1f to Color(0x8C000000))
                        else androidx.compose.ui.graphics.Brush.horizontalGradient(0f to Rot.Bg1.copy(alpha = .90f), .38f to Rot.Bg1.copy(alpha = .72f), .62f to Color.Transparent))
                    .then(if (Nd.on) Modifier.padding(start = 10.dp, end = 24.dp, top = 22.dp, bottom = 80.dp)  /* the list ends above the bar, never under it */ else Modifier)
                    .then(if (Nd.on) Modifier else Modifier.trapFocus())) {   // NEW DAWN: DOWN from a panel reaches the bar
                    val nowT = System.currentTimeMillis()
                    val hm = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
                    val dm = remember { SimpleDateFormat("EEEE, d.M.", appLocale()) }  // i18n-ignore
                    fun info(t: String) = listOf(RotorItem("x", t))
                    when (lv) {
                        LiveUi.EPG -> {
                            val list = liveEpg.orEmpty().sortedBy { it.start }
                            val title = tr("EPG") + " — " + (ch?.name ?: item.title).uppercase()
                            if (list.isEmpty()) Rotor(info(tr(if (liveEpg == null) "Učitavam program…" else "Nema EPG podataka.")), "x", {}, {}, focusRequester = panelFr, title = title)
                            else {
                                val curI = list.indexOfFirst { it.start <= nowT && it.end > nowT }.takeIf { it >= 0 } ?: list.indexOfFirst { it.start > nowT }.coerceAtLeast(0)
                                fun canStart(e: EpgItem) = e.start <= nowT && catchupOk && ch != null && !expired(ch, e.start)
                                Rotor(list.mapIndexed { i, e -> RotorItem("e:$i", hm.format(Date(e.start)) + "–" + hm.format(Date(e.end)) + "   " + e.title) },  // i18n-ignore
                                    "e:$curI", onSelect = {}, rowsWidth = .42f, title = title, focusRequester = panelFr, scale = .8f,  // owner 30.11.: ~20 % smaller rows
                                    onActivate = { a -> list.getOrNull(a.id.removePrefix("e:").toInt())?.let { e -> if (canStart(e)) playArchive(e) } },
                                ) { a ->
                                    val e = list[a.id.removePrefix("e:").toInt()]
                                    Column(Modifier.fillMaxSize().padding(start = if (Nd.on) 70.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                                        // NOW only for the programme that really runs now — never for the focused one
                                        if (e.start <= nowT && e.end > nowT) T(tr("Sada").uppercase(), 13.sp, Color.White, FontWeight.Bold)
                                        // owner 29.12.: the name in one line, the time below it, then the description
                                        if (Nd.on) NdCutText(e.title, 19f, Color.White, FontWeight.SemiBold) else T(e.title, 26.sp, Color.White, FontWeight.SemiBold, maxLines = 2)
                                        T(hm.format(Date(e.start)) + " – " + hm.format(Date(e.end)) + "  ·  " + dm.format(Date(e.start)), 15.sp, Rot.Soft, maxLines = 1)  // i18n-ignore
                                        if (e.end > nowT && e.start <= nowT) Box(Modifier.fillMaxWidth(.8f).height(3.dp).clip(Rnd(2.dp)).background(Color(0x33FFFFFF))) {
                                            Box(Modifier.fillMaxWidth(((nowT - e.start).toFloat() / (e.end - e.start).coerceAtLeast(1)).coerceIn(0f, 1f)).fillMaxHeight().background(Nd.Red)) }
                                        else Box(Modifier.fillMaxWidth(.8f).height(1.dp).background(Color(0x33FFFFFF)))
                                        T(e.desc?.ifBlank { null } ?: tr("Opis nije dostupan."), if (Nd.on) 14.sp else 15.sp, Color(0xFFDDE1E6), maxLines = 8)
                                        if (canStart(e)) T(tr("OK · Gledaj od početka"), 13.sp, Rot.Soft)
                                    }
                                }
                            }
                        }
                        LiveUi.CATCHUP -> {
                            val arch by load(ch?.url) { if (p != null && ch != null) cuArchive(p, ch) else emptyList() }
                            LiveCatchupRotor(ch, p, ch?.name ?: item.title, arch, { e -> playArchive(e) }, panelFr)
                        }
                        LiveUi.PICTURE -> {
                            // owner 29.12.: while you move through the modes the real picture already changes (live preview);
                            // OK keeps it, Back puts the saved one back. Each mode has its own icon and a small drawing on the right.
                            val saved = remember { resize }
                            var kept by remember { mutableStateOf(false) }
                            androidx.compose.runtime.DisposableEffect(Unit) { onDispose { if (!kept && Nd.on) resize = saved } }
                            Rotor(PICTURE_MODES.map { (i, label) -> RotorItem("p:$i", tr(label), if (Nd.on) pictureIcon(i) else null, check = if (saved == i) true else null) },
                                "p:$saved", onSelect = { a -> if (Nd.on) resize = a.id.removePrefix("p:").toInt() }, rowsWidth = .36f, title = tr("Slika"), focusRequester = panelFr,
                                onActivate = { a -> val i = a.id.removePrefix("p:").toInt(); kept = true; resize = i; ch?.let { Prefs.put("fmt_v2_" + it.url.hashCode(), i.toLong()) }; PreviewFmt.rev++; lv = LiveUi.NONE }
                            ) { a -> if (Nd.on) PictureModeSide(a.id.removePrefix("p:").toIntOrNull() ?: 0) }
                        }
                        LiveUi.HISTORY -> {
                            val hist = Recent.list().map { it.ch }.distinctBy { it.url }.take(20)
                            if (hist.isEmpty()) Rotor(info(tr("Još nema gledanih kanala.")), "x", {}, {}, focusRequester = panelFr, title = tr("Historija – zadnjih 10 kanala"))
                            else Rotor(hist.mapIndexed { i, c -> RotorItem(c.url, "${i + 1}   " + c.name, lead = { d -> Box(Modifier.size(d * 1.4f, d * .9f)) { ChannelLogo(c.logo, c.name, fill = true) } }) } +  // i18n-ignore
                                    RotorItem("clear", tr("Obriši historiju"), R.drawable.lc_trash_2),
                                hist.firstOrNull { it.url == (ch?.url ?: item.url) }?.url ?: hist[0].url, onSelect = {}, rowsWidth = .36f,
                                title = tr("Historija – zadnjih 10 kanala"), focusRequester = panelFr,
                                onActivate = { a -> if (a.id == "clear") clearAsk = true else hist.firstOrNull { it.url == a.id }?.let { c -> lv = LiveUi.NONE; tune(c) } },
                            ) { a -> hist.firstOrNull { it.url == a.id }?.let { TvSideEpg(it) } }
                        }
                        LiveUi.MORE -> {
                            val auds = tracksOf(player, MC.TRACK_TYPE_AUDIO); val subs = tracksOf(player, MC.TRACK_TYPE_TEXT)
                            val subOff = player.trackSelectionParameters.disabledTrackTypes.contains(MC.TRACK_TYPE_TEXT) || subs.none { it.selected }
                            val chUrl = item.channel?.url ?: item.url
                            // owner 29.12.: "Follow match" only when a match is really on this channel now (by the score feed's
                            // channel, else both team names in the programme on now); a cooking channel never shows it
                            val nowTitleM = liveEpg?.firstOrNull { it.start <= System.currentTimeMillis() && it.end > System.currentTimeMillis() }?.title.orEmpty()
                            val match by androidx.compose.runtime.produceState<SportEvent?>(null, chUrl, nowTitleM) {
                                value = try {
                                    val evs = Sports.day(0); val t = Sports.norm(nowTitleM)
                                    evs.firstOrNull { e -> e.state != "post" && e.channels.any { it.url == chUrl } }
                                        ?: evs.firstOrNull { e -> e.state != "post" && e.home != null && e.away != null && t.isNotBlank() &&
                                            t.contains(Sports.norm(e.home.name).substringBefore(' ')) && t.contains(Sports.norm(e.away.name).substringBefore(' ')) }
                                } catch (_: Exception) { null }
                            }
                            val rows = listOfNotNull(
                                RotorItem("audio", tr("Audio"), R.drawable.lc_volume, value = if (auds.size > 1) auds.firstOrNull { it.selected }?.label?.substringBefore(" · ") else tr("Nema")),
                                RotorItem("subs", tr("Titlovi"), R.drawable.lc_captions, value = if (subs.isEmpty()) tr("Nema") else if (subOff) tr("Isključeno") else subTrackNames(subs).getOrNull(subs.indexOfFirst { it.selected })),
                                RotorItem("sleep", tr("Tajmer za spavanje"), R.drawable.lc_moon, value = if (Sleep.until > 0) trf("još %s min", ((Sleep.until - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)) else tr("Isključen")),
                                RotorItem("reload", tr("Ponovo učitaj kanal"), R.drawable.lc_refresh_cw),
                                RotorItem("broken", tr("Označi da kanal ne radi"), R.drawable.lc_alert_triangle),
                                RotorItem("check", tr("Provjeri ovaj kanal"), R.drawable.lc_wifi),
                                if (item.channel != null && p != null) RotorItem("epgmap", tr("Dodijeli EPG"), R.drawable.lc_calendar, value = EpgMap.of(p.id, chUrl)?.let { "✓" }) else null,
                                RotorItem("info", tr("Informacije o streamu"), R.drawable.lc_info),
                                if (Nd.on) RotorItem("picture", tr("Slika"), R.drawable.lc_monitor) else null,
                                if (Nd.on) RotorItem("history", tr("Historija"), R.drawable.lc_history) else null,
                                if (Nd.on && match != null) RotorItem("follow", tr("Prati utakmicu"), R.drawable.lc_trophy, value = match?.let { m -> listOfNotNull(m.home?.name, m.away?.name).joinToString(" – ") }) else null,
                            )
                            Rotor(rows, MoreMem.sel ?: "audio", onSelect = { MoreMem.sel = it.id }, rowsWidth = if (Nd.on) .50f else .42f, title = tr("Više"), focusRequester = panelFr,
                                onActivate = { a ->
                                    when (a.id) {
                                        "audio" -> if (auds.size > 1) lv = LiveUi.MORE_AUDIO
                                        "subs" -> if (subs.isNotEmpty()) lv = LiveUi.MORE_SUBS
                                        "sleep" -> lv = LiveUi.MORE_SLEEP
                                        "picture" -> lv = LiveUi.PICTURE
                                        "history" -> lv = LiveUi.HISTORY
                                        "follow" -> {
                                            lv = LiveUi.NONE
                                            // the match on this channel: by the channel the score feed lists, else by both team names
                                            // in the programme now on; only the public score feed is asked, nothing about you is sent
                                            val nowTitle = liveEpg?.firstOrNull { it.start <= System.currentTimeMillis() && it.end > System.currentTimeMillis() }?.title.orEmpty()
                                            playerScope.launch {
                                                val evs = try { Sports.day(0) } catch (_: Exception) { emptyList() }
                                                val t = Sports.norm(nowTitle)
                                                val ev = evs.firstOrNull { e -> e.state != "post" && e.channels.any { it.url == chUrl } }
                                                    ?: evs.firstOrNull { e -> e.state != "post" && e.home != null && e.away != null && t.isNotBlank() &&
                                                        t.contains(Sports.norm(e.home.name).substringBefore(' ')) && t.contains(Sports.norm(e.away.name).substringBefore(' ')) }
                                                if (ev == null) Toast.makeText(ctx, tr("Na ovom kanalu nije pronađena utakmica"), Toast.LENGTH_SHORT).show()
                                                else Toast.makeText(ctx, if (MatchFollow.toggle(ev.id)) trf("Pratim: %s", listOfNotNull(ev.home?.name, ev.away?.name).joinToString(" – ")) else tr("Praćenje isključeno"), Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        "reload" -> { lv = LiveUi.NONE; error = null; reconnect = 0; gaveUp = false; frozenMsg = false; loadMedia(items[index], subFile, 0L) }
                                        "broken" -> { ChannelHealth.mark(chUrl, false); lv = LiveUi.NONE; Toast.makeText(ctx, tr("Kanal označen: trenutno ne radi"), Toast.LENGTH_SHORT).show() }
                                        "check" -> {
                                            lv = LiveUi.NONE
                                            playerScope.launch {
                                                val res = withContext(Dispatchers.IO) { runCatching { ChannelHealth.check(chUrl) }.getOrDefault(ChannelHealth.Res.UNSURE) }
                                                when (res) {
                                                    ChannelHealth.Res.OK -> { ChannelHealth.probeResult(chUrl, true); Toast.makeText(ctx, tr("Kanal radi ✓"), Toast.LENGTH_SHORT).show() }
                                                    ChannelHealth.Res.LIMIT -> Toast.makeText(ctx, tr("Provajder trenutno ograničava provjere – pokušaj kasnije"), Toast.LENGTH_SHORT).show()
                                                    ChannelHealth.Res.NO_NET -> Toast.makeText(ctx, tr("Nema interneta"), Toast.LENGTH_SHORT).show()
                                                    else -> { ChannelHealth.probeResult(chUrl, false); Toast.makeText(ctx, tr("Kanal trenutno ne radi"), Toast.LENGTH_SHORT).show() }
                                                }
                                            }
                                        }
                                        "epgmap" -> { lv = LiveUi.NONE; dialog = "epgpick" }
                                        "info" -> lv = LiveUi.MORE_INFO
                                    }
                                })
                        }
                        LiveUi.MORE_SLEEP -> Rotor(listOf(RotorItem("0", tr("Isključen"), if (Nd.on) sleepIcon(0) else null, check = if (Sleep.until <= 0) true else null)) +
                                listOf(15, 30, 60, 90).map { m -> RotorItem("$m", trf("%s min", m), if (Nd.on) sleepIcon(m) else null) },
                            "0", onSelect = {}, rowsWidth = .36f, title = tr("Tajmer za spavanje"), focusRequester = panelFr,
                            onActivate = { a -> val m = a.id.toInt(); Sleep.until = if (m == 0) 0 else System.currentTimeMillis() + m * 60_000L; lv = LiveUi.MORE },
                            // owner 30.12.: like the film menu — a clock with the stop time and one sentence on the right
                            side = if (Nd.on) ({ a -> val m = a.id.toIntOrNull() ?: 0
                                val left = if (Sleep.until > 0) ((Sleep.until - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(1) else 0
                                val (h, b) = sleepText(m, left)
                                MenuExplain(sleepIcon(m), h, b, active = a.check == true, art = { SleepClock(m) }) }) else null)
                        LiveUi.MORE_AUDIO -> {
                            val auds = tracksOf(player, MC.TRACK_TYPE_AUDIO)
                            Rotor(auds.mapIndexed { k, t -> RotorItem("a:$k", t.label, if (Nd.on) R.drawable.lc_volume else null, check = if (t.selected) true else null) }.ifEmpty { info(tr("Nema")) },
                                "a:" + auds.indexOfFirst { it.selected }.coerceAtLeast(0), onSelect = {}, rowsWidth = .42f, title = tr("Audio"), focusRequester = panelFr,
                                onActivate = { a -> auds.getOrNull(a.id.removePrefix("a:").toIntOrNull() ?: -1)?.let { t ->
                                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index)).build()
                                    lv = LiveUi.MORE } })
                        }
                        LiveUi.MORE_SUBS -> {
                            val subs = tracksOf(player, MC.TRACK_TYPE_TEXT)
                            val off = player.trackSelectionParameters.disabledTrackTypes.contains(MC.TRACK_TYPE_TEXT) || subs.none { it.selected }
                            val names = subTrackNames(subs)
                            Rotor(listOf(RotorItem("off", tr("Isključeno"), check = if (off) true else null)) +
                                    names.mapIndexed { i, nm -> RotorItem("s:$i", nm, if (Nd.on) R.drawable.lc_captions else null, check = if (!off && subs[i].selected) true else null) },
                                if (off) "off" else "s:" + subs.indexOfFirst { it.selected }, onSelect = {}, rowsWidth = .42f, title = tr("Titlovi"), focusRequester = panelFr,
                                onActivate = { a ->
                                    if (a.id == "off") player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, true).build()
                                    else subs.getOrNull(a.id.removePrefix("s:").toInt())?.let { t ->
                                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, false)
                                            .setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index)).build()
                                    }
                                    lv = LiveUi.MORE
                                })
                        }
                        LiveUi.MORE_INFO -> {
                            val v = player.videoFormat; val a = player.audioFormat
                            val proto = when { item.url.contains(".m3u8") -> "HLS"; item.url.contains(".mpd") -> "DASH"; item.url.endsWith(".ts") || item.url.contains("/live/") -> "MPEG-TS"; else -> null }  // i18n-ignore
                            val rows = listOfNotNull(
                                tr("Kanal") to item.title,
                                v?.let { tr("Rezolucija") to "${it.width}×${it.height}" },
                                v?.sampleMimeType?.let { tr("Video kodek") to it.substringAfter('/').uppercase() },
                                v?.frameRate?.takeIf { it > 0 }?.let { "FPS" to kotlin.math.round(it).toInt().toString() },  // i18n-ignore
                                (v?.bitrate?.takeIf { it > 0 }?.toLong() ?: bitrate.takeIf { it > 0 })?.let { "Bitrate" to String.format(Locale.US, "%.1f Mbps", it / 1_000_000.0) },  // i18n-ignore
                                a?.sampleMimeType?.let { tr("Audio kodek") to it.substringAfter('/').uppercase() },
                                a?.channelCount?.takeIf { it > 0 }?.let { tr("Audio kanali") to (if (it >= 6) "5.1" else if (it == 1) "Mono" else "Stereo") },  // i18n-ignore
                                proto?.let { tr("Protokol") to it },
                                tr("Bafer") to trf("%s s", (player.totalBufferedDuration / 1000).coerceAtLeast(0)),
                                tr("Stanje") to tr(if (buffering) "Učitava se" else if (player.isPlaying) "Reprodukcija" else "Pauzirano"),
                            )
                            // owner 29.12.: each line its own icon (one "i" everywhere looked like a warning)
                            val icoOf = mapOf(tr("Kanal") to R.drawable.lc_tv, tr("Rezolucija") to R.drawable.lc_maximize, tr("Video kodek") to R.drawable.lc_file_video,
                                "FPS" to R.drawable.lc_gauge2, "Bitrate" to R.drawable.lc_bar_chart, tr("Audio kodek") to R.drawable.lc_volume,  // i18n-ignore
                                tr("Audio kanali") to R.drawable.lc_headphones, tr("Protokol") to R.drawable.lc_link, tr("Bafer") to R.drawable.lc_hard_drive, tr("Stanje") to R.drawable.lc_play)
                            Rotor(rows.mapIndexed { i, (k, v2) -> RotorItem("i:$i", k, if (Nd.on) icoOf[k] ?: R.drawable.lc_info else null, value = v2) }, "i:0", onSelect = {}, onActivate = {}, rowsWidth = if (Nd.on) .50f else .46f,
                                title = tr("Informacije o streamu"), focusRequester = panelFr)
                        }
                        else -> {}
                    }
                }
                }
            }
            if (lv == LiveUi.INFO) LiveInfoOverlay(item, index + 1, if (videoH > 0) qualityLabel(videoH) else null, liveEpg)
            else Column(Modifier.fillMaxSize().padding(bottom = if (Nd.on) 0.dp else 28.dp)   /* owner 29.12.: the bar sits on the very bottom, no light strip below */, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                key(lv) {
                    when (lv) {
                        else -> {}
                    }
                }
                if (lv != LiveUi.OPTIONS && !epgDirect) Spacer(Modifier.height(if (Nd.on) 4.dp else 14.dp))
                @Suppress("UNUSED_VARIABLE") val favRev = Favs.rev
                if (Nd.on && lv == LiveUi.OPTIONS) NdLiveInfo(item, if (videoH > 0) qualityLabel(videoH) else null, liveEpg, shiftFrom)
                val lSubT = tracksOf(player, MC.TRACK_TYPE_TEXT)
                val lSubsOn = !player.trackSelectionParameters.disabledTrackTypes.contains(MC.TRACK_TYPE_TEXT) && lSubT.any { it.selected }
                val lSubLang = lSubT.firstOrNull { it.selected }?.let { t -> t.group.getTrackFormat(t.index).language }?.let { iso2(it) ?: it }
                val lAudLang = tracksOf(player, MC.TRACK_TYPE_AUDIO).firstOrNull { it.selected }?.let { t -> t.group.getTrackFormat(t.index).language }?.let { iso2(it) ?: it }
                if (!(lv == LiveUi.EPG && epgDirect)) LiveActionBar(fav = ch != null && Favs.inAny(ctx, ch), catchupOk = catchupOk, frs = liveFrs, playing = playing, behind = shiftFrom > 0L,
                    band = !(Nd.on && lv in LIVE_ROTOR_PAGES), subsOn = lSubsOn, subFlag = lSubLang?.take(2), audFlag = lAudLang?.take(2), sleepOn = Sleep.until > 0) { id ->   // owner 29.12.: with a panel open the one foil is enough
                    lastAct = id
                    when (id) {
                        "pause" -> if (player.isPlaying) player.pause() else player.play()
                        "lsubs" -> liveDrop = "subs"
                        "laudio" -> liveDrop = "audio"
                        "start" -> { lv = LiveUi.NONE; liveFromStart(liveEpg) }
                        "live" -> { lv = LiveUi.NONE; shiftFrom = 0L; loadMedia(items[index], null, 0L) }
                        "fav" -> ch?.let { c -> Toast.makeText(ctx, tr(if (Favs.flip(ctx, c)) "Dodano u favorite" else "Uklonjeno iz favorita"), Toast.LENGTH_SHORT).show() }
                        LiveUi.CATCHUP -> if (!catchupOk) Toast.makeText(ctx, tr("Catch-Up nije dostupan za ovaj kanal"), Toast.LENGTH_SHORT).show() else lv = id
                        // owner 29.12.: the same button again while its panel is still open → back into the panel (no extra Back / left-right)
                        else -> { epgDirect = false; if (lv == id) playerScope.launch { delay(30); panelFr.tryFocus() } else lv = id }
                    }
                }
            }
        }
        // owner-approved live1: TITLOVI / AUDIO open the same short lists above the bar as in films; Back closes them in one press
        if (s.live && Nd.on && liveDrop != null) {
            val subT = tracksOf(player, MC.TRACK_TYPE_TEXT)
            if (liveDrop == "subs") {
                val off = player.trackSelectionParameters.disabledTrackTypes.contains(MC.TRACK_TYPE_TEXT) || subT.none { it.selected }
                val pref = Prefs.subLangs.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                val ranked = subT.sortedBy { t -> val l = iso2(t.group.getTrackFormat(t.index).language); pref.indexOf(l).let { if (it < 0) 99 else it } }.take(5)
                NdSubsDrop(ranked.map { t -> Triple(t.group.getTrackFormat(t.index), t.selected && !off, t) }, off = off,
                    onOff = { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, true).build(); liveDrop = null },
                    onMore = { liveDrop = null; lv = LiveUi.NONE; dialog = "subs" }, onDismiss = { liveDrop = null }) { t ->
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, false)
                        .setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index)).build()
                    liveDrop = null
                }
            } else NdAudioDrop(tracksOf(player, MC.TRACK_TYPE_AUDIO).map { t -> Triple(t.group.getTrackFormat(t.index), t.selected, t) },
                shift = if (Tech.audioDelay) AudioDelay.label(AudioDelay.of(item.url)) else null,
                onShift = { liveDrop = null; lv = LiveUi.NONE; dialog = "adelay" }, onDismiss = { liveDrop = null }) { t ->
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index)).build()
                liveDrop = null }
            LaunchedEffect(Unit) { lv = LiveUi.OPTIONS }
        }
        LaunchedEffect(liveDrop) { if (liveDrop == null && s.live && lv == LiveUi.OPTIONS) { delay(80); (liveFrs[lastAct] ?: liveFrs.values.firstOrNull())?.tryFocus() } }
        if (clearAsk) Popup(tr("Obrisati nedavno gledane kanale?"), { clearAsk = false }) {
            OptionRow("Odustani", R.drawable.lc_x) { clearAsk = false }
            OptionRow("Obriši sve", R.drawable.lc_trash_2, color = C.Danger) { Recent.clear(); PlayerChannelHistory.clear(); clearAsk = false }
        }
        if (s.live && showInfo && side == null && !LIVE_V2) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(if (Look.overlay == 1) Brush.verticalGradient(listOf(C.OverlayBar, C.OverlayBar)) else Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
                .padding(start = 48.dp, end = 48.dp, top = 70.dp, bottom = 34.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        if (s.live) ChannelLogo(item.logo, item.title)
                        Column(Modifier.weight(1f)) {
                            if (s.live) T("${item.subtitle ?: ""}  ·  ${index + 1}/$n", 14.sp, C.Soft)
                            T(item.title, 26.sp, Color.White, FontWeight.Bold)
                            if (!s.live && item.subtitle != null) T(item.subtitle, 15.sp, Color(0xFFD5DBE1))
                            nowNext.getOrNull(0)?.let { T(tr("Sada") + ": ${it.first}  ${it.second}", 15.sp, Color.White) }
                            nowNext.getOrNull(1)?.let { T(tr("Zatim") + ": ${it.first}  ${it.second}", 13.sp, C.Soft) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (videoH > 0) Badge(qualityLabel(videoH), Color(0x33FFFFFF), Color.White)
                            if (fps > 0) Badge("${fps.toInt()} FPS", Color(0x33FFFFFF), Color.White)
                            if (channels > 0) Badge(if (channels >= 6) "5.1" else "Stereo", Color(0x33FFFFFF), Color.White)
                            if (subFile != null) Badge(tr("TITL"), Color(0x6622C55E), Color.White)
                            if (s.live) { Dot(Color(0xFFFF3B41)); T("UŽIVO", 13.sp, Color(0xFFFF8A8E), FontWeight.Bold) }
                        }
                    }
                    if (!s.live && duration > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            T(fmt(position), 13.sp, Color.White)
                            Box(Modifier.weight(1f).height(5.dp).clip(Rnd(3.dp)).background(Color(0x40FFFFFF))) {
                                Box(Modifier.fillMaxWidth((position.toFloat() / duration).coerceIn(0f, 1f)).height(5.dp).background(C.Red))
                            }
                            T(fmt(duration), 13.sp, C.Soft)
                        }
                    }
                    val v = player.videoFormat; val a = player.audioFormat
                    if (v != null) T(listOfNotNull("${v.width}×${v.height}", v.sampleMimeType?.substringAfter('/')?.uppercase(), if (v.frameRate > 0) "${v.frameRate.toInt()} fps" else null,
                        a?.let { (it.sampleMimeType?.substringAfter('/')?.uppercase() ?: "") + " " + if (it.channelCount >= 6) "5.1" else "Stereo" }).joinToString(" · "), 12.sp, Color(0xFF9AA4B2))
                    if (bar && s.live) {
                        val ch = item.channel
                        @Suppress("UNUSED_VARIABLE") val favRev = Favs.rev
                        ChannelOptionsBar(favOn = ch != null && Favs.inAny(ctx, ch), playing = playing, onAction = { action ->
                            when (action) {
                                "pause" -> { if (player.isPlaying) player.pause() else player.play() }
                                "archive" -> {
                                    bar = false
                                    if (ch != null && Tech.rewind && Catchups.has(p, ch)) liveShift(-1)
                                    else Toast.makeText(ctx, tr("Ovaj kanal nema arhivu"), Toast.LENGTH_SHORT).show()
                                }
                                "more" -> { bar = false; dialog = "more" }
                                "favorites" -> ch?.let { c ->
                                    val lists = Favs.lists(ctx)
                                    val wasFavorite = Favs.inAny(ctx, c)
                                    if (wasFavorite) lists.forEach { l -> if (Favs.contains(l.id, c)) Favs.toggle(l.id, c) }
                                    else (lists.firstOrNull() ?: Favs.addList(ctx, tr("Favoriti"))).let { Favs.toggle(it.id, c) }
                                    Toast.makeText(ctx, tr(if (wasFavorite) "Uklonjeno iz favorita" else "Dodano u favorite"), Toast.LENGTH_SHORT).show()
                                }
                                "subs" -> { bar = false; dialog = "subs" }
                                "zoom" -> { bar = false; dialog = "zoom" }
                                "audio" -> { bar = false; dialog = "audio" }
                                "epg" -> { bar = false; side = "epg" }
                            }
                        })
                    } else if (bar) {
                        val subT = tracksOf(player, MC.TRACK_TYPE_TEXT)
                        val subsOn = subFile != null || (!player.trackSelectionParameters.disabledTrackTypes.contains(MC.TRACK_TYPE_TEXT) && subT.any { it.selected })
                        @Suppress("UNUSED_VARIABLE") val unused = subT.size + if (subsOn) 1 else 0
                        // films and series (approved): Play/Pause · back · forward · Subtitles · Audio · Format · Settings, icons only
                        VodBar7(playing) { action -> when (action) {
                            "pause" -> { if (player.isPlaying) player.pause() else player.play() }
                            "back" -> player.seekTo((player.currentPosition - bwd).coerceAtLeast(0))
                            "fwd" -> player.seekTo(player.currentPosition + fwd)
                            "subs" -> { bar = false; dialog = "subs" }
                            "audio" -> { bar = false; dialog = "audio" }
                            "format" -> { bar = false; dialog = "vfmt" }
                            "settings" -> { bar = false; dialog = "psettings" }
                        } }
                    }
                    else T(if (s.live) "▲ ▼ radnje · CH+ CH− kanal · ◀ lista kanala · ▶ EPG"
                      else trf("OK pauza · ◀ ▶ %s s · ▼ = dugmad (audio, titlovi, format slike)", Prefs.seekStep), 13.sp, C.Soft)
                }
            }
        }
        // upper right, only with the controls open: the other channels with this programme (PROVIDER: in your playlist, selectable)
        if (bar && s.live && sameShow.size > 1 && dialog == null && side == null) {
            Column(Modifier.align(Alignment.TopEnd).padding(top = 28.dp, end = 36.dp).width(400.dp).dawnGlass(16.dp).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                T(trf("Isti kanal · %s izvora", sameShow.size), 15.sp, C.Text, FontWeight.Bold, modifier = Modifier.padding(start = 6.dp, bottom = 2.dp))
                // owner 30.12.2026: every copy of the channel, scrollable; the list is ready in the background when the channel starts
                Column(Modifier.heightIn(max = 400.dp).then(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                sameShow.forEach { c ->
                    val cur = c.url == item.url
                    Focusable(onClick = { if (!cur) { items = listOf(PlayItem(c.name, c.url, c.logo, c.num.toString(), c)) + items.filterNot { it.url == c.url }; index = 0; bar = false } },
                        shape = Rnd(10.dp), normal = Color.Transparent, focused = Dawn.pill, focusBorderColor = Color.Transparent, zoom = 1f,
                        modifier = Modifier.fillMaxWidth().height(46.dp)) { f ->
                        Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ChannelLogo(c.logo, c.name)
                            T(c.name, 15.sp, if (f) Dawn.onPill else C.Text, maxLines = 1, modifier = Modifier.weight(1f))
                            qualityTag(c.name)?.let { q -> T(q, 12.sp, if (f) Dawn.onPill else C.Soft) }
                            if (cur) Ico(R.drawable.lc_check, 16.dp, if (f) Dawn.onPill else C.Text)
                        }
                    }
                }
                }
            }
        }
        if (!playing && !s.live && error == null && !buffering && resume == null) {
            Box(Modifier.align(Alignment.Center).size(84.dp).clip(Rnd(42.dp)).background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                Ico(R.drawable.lc_pause, 36.dp, Color.White)
            }
        }

        // ------------------------------------------------------------ live: channel list / groups on the left
        if (side == "channels" || side == "groups") SideLists(side!!, sideGroup, items, index, p,
            onGroups = { side = "groups" }, onClose = { side = null; sideGroup = null },
            onGroup = { g -> sideGroup = g; side = "channels" },
            onChannel = { list, i ->
                if (sideGroup != null) { items = list.map { c -> PlayItem(c.name, c.url, c.logo, "${c.num}", c) }; TvMemory.group = sideGroup }
                index = i; side = null; sideGroup = null
            },
            onBackToChannels = { side = null; sideGroup = null; nav.back() })
        // ------------------------------------------------------------ live: guide on the right, over the picture
        if (side == "epg") {
            val ch = item.channel
            Column(Modifier.align(Alignment.TopEnd).fillMaxWidth(0.4f).fillMaxHeight().background(C.Overlay).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ChannelLogo(item.logo, item.title)
                    T(item.title, 17.sp, C.Text, FontWeight.SemiBold, modifier = Modifier.weight(1f))
                }
                if (ch != null) OptionRow("Pomak vremena", R.drawable.lc_clock,
                    value = EpgShift.label(EpgShift.chMin(ch.url, ch.pid))) { dialog = "epgshift" }
                if (Hints.show()) T("◀ ili Nazad = slika preko cijelog ekrana · OK na emisiji = podsjeti me", 11.sp, C.Muted, maxLines = 2)
                val fr = remember { FocusRequester() }
                Box(Modifier.weight(1f).focusRequester(fr).onPreviewKeyEvent { e ->
                    if (e.key == Key.Back || e.key == Key.Escape) { if (e.type == KeyEventType.KeyUp) side = null; true }
                    else if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) { side = null; true } else false
                }) { if (ch != null) EpgList(ch, 24) }
                LaunchedEffect(Unit) { delay(150); fr.tryFocus() }
            }
        }
    }

    // ---------------------------------------------------------------- continue from where you stopped
    resume?.let { r ->
        Popup(item.title, onDismiss = { resume = null; player.play() }) {
            OptionRow(trf("Nastavi od %s", fmt(r.pos)), R.drawable.lc_play, sub = trf("od %s", fmt(r.dur))) { resume = null; player.seekTo(r.pos); player.play() }
            OptionRow("Od početka", R.drawable.lc_rotate_ccw) { resume = null; player.seekTo(0); player.play() }
            OptionRow("Ukloni nastavak", R.drawable.lc_x, sub = "Obriši zapamćenu poziciju za ovaj sadržaj") {
                Watch.remove(ctx, item.url)
                resume = null
                player.seekTo(0)
                player.play()
            }
        }
    }

    when (dialog) {
        "menu" -> Popup(item.title, onDismiss = { dialog = null }) {
            // Više: the rarer things, so the bar fits in one row
            OptionRow(if (Sleep.until > 0) trf("Tajmer: %s min", ((Sleep.until - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)) else tr("Tajmer za spavanje"), R.drawable.lc_moon) { dialog = "sleep" }
            OptionRow("Kvalitet i informacije", R.drawable.lc_info, value = if (videoH > 0) qualityLabel(videoH) else null) { dialog = "info" }
            if (s.live) item.channel?.let { c -> OptionRow("Pomak vremena", R.drawable.lc_clock, value = EpgShift.label(EpgShift.chMin(c.url, c.pid))) { dialog = "epgshift" } }
            OptionRow("Vanjski plejer", R.drawable.lc_external_link) { player.pause(); saveProgress(); dialog = "ext" }
            if (s.live) OptionRow("Arhiva", R.drawable.lc_history, sub = tr("emisije koje su prošle")) { dialog = null; nav.push(Screen.Catchup) }
            if (Tech.audioDelay) OptionRow("Pomak zvuka", R.drawable.lc_volume, sub = tr("ako zvuk kasni ili žuri"), value = AudioDelay.label(AudioDelay.of(item.url))) { dialog = "adelay" }
            if (tracksOf(player, MC.TRACK_TYPE_AUDIO).size > 1) OptionRow("Audio", R.drawable.lc_volume, value = tracksOf(player, MC.TRACK_TYPE_AUDIO).firstOrNull { it.selected }?.label ?: "—") { dialog = "audio" }
        }
        // Live › More: Subtitles · Audio Track · Sleep Timer · Stream Information · External Player · Time Shift (only what this stream has)
        // Live › Settings (gear, approved): only what works for this stream is shown
        "more" -> Popup(tr("Postavke"), onDismiss = { dialog = null }) {
            val subs = tracksOf(player, MC.TRACK_TYPE_TEXT); val auds = tracksOf(player, MC.TRACK_TYPE_AUDIO)
            OptionRow("Informacije o kanalu", R.drawable.lc_info, value = if (videoH > 0) qualityLabel(videoH) else null) { dialog = "info" }
            if (auds.size > 1) OptionRow("Audio", R.drawable.lc_volume, value = auds.firstOrNull { it.selected }?.label?.substringBefore(" · ") ?: "—") { dialog = "audio" }
            if (subs.isNotEmpty()) OptionRow("Titlovi", R.drawable.lc_captions) { dialog = "subs" }
            OptionRow(if (Sleep.until > 0) trf("Tajmer: %s min", ((Sleep.until - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)) else tr("Tajmer za spavanje"), R.drawable.lc_moon) { dialog = "sleep" }
            OptionRow("Vanjski plejer", R.drawable.lc_external_link) { player.pause(); saveProgress(); dialog = "ext" }
            val c = item.channel
            if (c != null && Catchups.has(p, c)) OptionRow("Pomak uživo", R.drawable.lc_rotate_ccw, sub = tr("5 minuta nazad kroz arhivu")) { dialog = null; liveShift(-1) }
            if (c != null) OptionRow("EPG postavke", R.drawable.lc_calendar_clock, value = EpgShift.label(EpgShift.chMin(c.url, c.pid))) { dialog = "epgshift" }
        }
        "fav" -> item.channel?.let { FavPicker(it) { dialog = null } }
        "epgpick" -> { val c = item.channel; if (c == null || p == null) dialog = null else GuidePick(p, c, onBack = { dialog = null }, onDone = { dialog = null }) }
        "epgshift" -> item.channel?.let { EpgShiftPopup(it) { dialog = null } }
        "zoom" -> Popup("Format", onDismiss = { dialog = null }) {
            // live Format (approved): only Auto, Fit, Zoom, Stretch
            VOD_FORMATS.forEach { (i, label) ->
                OptionRow(tr(label), R.drawable.lc_maximize, selected = resize == i) {
                    resize = i
                    item.channel?.let { Prefs.put("fmt_v2_" + it.url.hashCode(), resize.toLong()) }
                    dialog = null
                }
            }
        }
        "recent" -> {
            @Suppress("UNUSED_VARIABLE") val historyRev = PlayerChannelHistory.rev
            val history = PlayerChannelHistory.list()
            Popup(trf("Historija · %s/20", history.size), onDismiss = { dialog = null }, width = 700.dp) {
                if (history.isEmpty()) T(tr("Nema gledanih kanala."), 14.sp, C.Muted)
                history.forEach { c ->
                    OptionRow("${c.num}. ${c.name}", R.drawable.lc_history, sub = c.group.takeIf { it.isNotBlank() },
                        selected = c.url == item.url) {
                        items = listOf(PlayItem(c.name, c.url, c.logo, c.num.toString(), c)) + items.filterNot { it.url == c.url }
                        index = 0; dialog = null; side = null; bar = false
                    }
                }
                if (history.isNotEmpty()) OptionRow(tr("Obriši historiju"), R.drawable.lc_trash_2, color = C.Danger) { dialog = "recent_clear" }
            }
        }
        "recent_clear" -> Popup(tr("Obrisati historiju?"), onDismiss = { dialog = "recent" }) {
            T(tr("Lista posljednjih gledanih kanala bit će obrisana."), 13.sp, C.Muted)
            OptionRow(tr("Obriši historiju"), R.drawable.lc_trash_2, color = C.Danger) { PlayerChannelHistory.clear(); dialog = "recent" }
            OptionRow("Odustani", R.drawable.lc_x) { dialog = "recent" }
        }
        "adelay" -> AudioDelayPopup(item.url) { dialog = null }
        "ext" -> ExternalPicker(item.url, item.title, player.currentPosition, onDismiss = { dialog = null })
        "subsync" -> {
            val base = remember { subFile }
            if (base == null) dialog = null
            else SubSyncDialog(File(base).nameWithoutExtension.take(30),
                // Back closes without saving: the subtitle goes back to how it was
                onDismiss = { if (subFile != base) { subFile = base; loadMedia(item, base, player.currentPosition) }; dialog = null },
                onPreview = { off -> if (off != 0L) try { val f = SubSync.shift(base, off); subFile = f.path; loadMedia(item, f.path, player.currentPosition) } catch (_: Exception) {} },
                onSync = { off ->
                    try {
                        val f = SubSync.sync(item.url, base, player.currentPosition, off)
                        subFile = f.path; SubMem.set(item.url, "f:" + f.path); loadMedia(item, f.path, player.currentPosition)
                        Toast.makeText(ctx, tr("Titl usklađen i snimljen za ovaj film"), Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) { Toast.makeText(ctx, tr("Ovaj titl se ne može uskladiti"), Toast.LENGTH_LONG).show() }
                    dialog = null
                },
                onReset = { subFile = base; loadMedia(item, base, player.currentPosition) })
        }
        "vfmt" -> Popup("Format prikaza", onDismiss = { dialog = null }) {
            VOD_FORMATS.forEach { (i, label) -> OptionRow(label, R.drawable.lc_rectangle_horizontal, selected = resize == i) { resize = i; Prefs.put("vod_fmt", i.toLong()); dialog = null } }
        }
        "psettings" -> PlayerSettings(series = item.season != null, audio = tracksOf(player, MC.TRACK_TYPE_AUDIO).firstOrNull { it.selected }?.label?.substringBefore(" · "), resize = resize,
            onDismiss = { dialog = null }, onAudio = { dialog = "audio" }, onFormat = { dialog = "vfmt" },
            // time shift only in films and series (approved): subtitle delay (when a subtitle file is on) and audio delay
            onSubDelay = null,   // FIX 7: the subtitle offset lives in the Subtitles menu now
            onAudioDelay = if (Tech.audioDelay) ({ dialog = "adelay" }) else null,
            audioDelayLabel = AudioDelay.label(AudioDelay.of(item.url)))
        "audio" -> {
            val tracks = tracksOf(player, MC.TRACK_TYPE_AUDIO)
            Popup("Audio", onDismiss = { dialog = null }) {
                if (tracks.size <= 1) T("Film ima samo jednu audio stazu", 14.sp, C.Muted)
                tracks.forEach { t ->
                    OptionRow(t.label, R.drawable.lc_volume, selected = t.selected) {
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                            .setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index)).build()
                        dialog = null
                    }
                }
            }
        }
        // one Subtitles menu everywhere (approved): Provider on top, Online below (films/series only), language + version only
        "subs" -> subsUi { dialog = null }
        "sleep" -> Popup("Tajmer za spavanje", onDismiss = { dialog = null }) {
            T("Kad vrijeme istekne, gledanje stane i aplikacija se vrati na početnu.", 14.sp, C.Soft, maxLines = 3)
            OptionRow("Isključen", if (Sleep.until <= 0) R.drawable.lc_check else R.drawable.lc_moon, color = if (Sleep.until <= 0) C.Green else null) { Sleep.until = 0; dialog = null }
            listOf(15, 30, 60, 90).forEach { m ->
                OptionRow(trf("%s min", m), R.drawable.lc_moon) { Sleep.until = System.currentTimeMillis() + m * 60_000L; dialog = null }
            }
            nowNext.getOrNull(0)?.let { now ->
                val end = Regex("(\\d{1,2}):(\\d{2})").findAll(now.first).lastOrNull()
                if (end != null) OptionRow("Na kraju emisije", R.drawable.lc_moon, value = end.value) {
                    val c = java.util.Calendar.getInstance(); c.set(java.util.Calendar.HOUR_OF_DAY, end.groupValues[1].toInt()); c.set(java.util.Calendar.MINUTE, end.groupValues[2].toInt()); c.set(java.util.Calendar.SECOND, 0)
                    if (c.timeInMillis < System.currentTimeMillis()) c.add(java.util.Calendar.DAY_OF_MONTH, 1)
                    Sleep.until = c.timeInMillis; dialog = null
                }
            }
        }
        "info" -> Popup("Kvalitet i informacije", onDismiss = { dialog = null }) {
            val v = player.videoFormat; val a = player.audioFormat
            OptionRow("Slika", R.drawable.lc_monitor, value = if (v != null) "${qualityLabel(v.height)} · ${v.width}×${v.height}" + (if (v.frameRate > 0) " · ${v.frameRate.toInt()} FPS" else "") else "—") {}
            OptionRow("Video kodek", R.drawable.lc_file_video, value = v?.sampleMimeType?.substringAfter('/')?.uppercase() ?: "—") {}
            OptionRow("Zvuk", R.drawable.lc_volume, value = if (a != null) "${a.sampleMimeType?.substringAfter('/')?.uppercase() ?: ""} · ${if (a.channelCount >= 6) "5.1" else if (a.channelCount == 1) "Mono" else "Stereo"}" else "—") {}
            val br = v?.bitrate?.takeIf { it > 0 }?.toLong() ?: bitrate.takeIf { it > 0 }
            OptionRow("Bitrate", R.drawable.lc_gauge2, value = br?.let { String.format(Locale.US, "%.1f Mbps", it / 1_000_000.0) } ?: "—") {}
        }
    }

    LaunchedEffect(dialog, side, resume, bar, lv) {
        if (dialog == null && side == null && resume == null && !bar && (lv == LiveUi.NONE || lv == LiveUi.INFO)) focus.tryFocus()
        // a panel closed: the focus goes back to the icon that opened it
        if (s.live && lv == LiveUi.OPTIONS) { delay(40); (liveFrs[lastAct] ?: liveFrs.values.firstOrNull())?.tryFocus() }   // owner 29.12.: Timer (more_sleep) has no own key here — focus the bar anyway
    }
    LaunchedEffect(item.url) { resize = item.channel?.let { Prefs.long("fmt_v2_" + it.url.hashCode(), 0).toInt().coerceIn(0, 6) } ?: resize }
}

object VodBarMem { var sel: String? = null }

/** the redesigned live overlay (spec 07) replaces the old info box and option bar */
const val LIVE_V2 = true

/** Live TV: exactly six actions in one row (approved): Pause · Favorite · EPG · Format · Archive · Settings (gear). */
@Composable
private fun ChannelOptionsBar(favOn: Boolean, playing: Boolean, onAction: (String) -> Unit) {
    val first = remember { FocusRequester() }
    data class B(val id: String, val label: String, val icon: Int)
    val list = listOf(
        B("pause", if (playing) "Pauza" else "Pusti", if (playing) R.drawable.lc_pause else R.drawable.lc_play),
        B("favorites", "Favorit", R.drawable.lc_star),
        B("epg", "EPG", R.drawable.lc_calendar_clock),
        B("zoom", "Format", R.drawable.lc_maximize),
        B("archive", "Arhiva", R.drawable.lc_history),
        B("more", "Postavke", R.drawable.lc_settings),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        list.forEachIndexed { i, b ->
            val favorite = b.id == "favorites"
            Focusable(modifier = Modifier.weight(1f).height(58.dp), onClick = { onAction(b.id) },
                focusRequester = if (i == 0) first else null, normal = Color.Transparent,
                focused = Color.Transparent, focusBorderColor = Color.Transparent, shape = Rnd(12.dp), zoom = 1.0f) { focused ->
                // icons only, no box (approved): the selected icon gets a thin underline, no text
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Ico(b.icon, 26.dp, when {
                        favorite && favOn -> C.Amber
                        else -> C.Text
                    })
                    Box(Modifier.padding(top = 6.dp).width(28.dp).height(2.dp)
                        .background(if (focused) C.Text else Color.Transparent))
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(80); first.tryFocus() }
}
private val MATCH_TITLE = Regex("\\S.*\\s(-|–|vs\\.?)\\s.*\\S", RegexOption.IGNORE_CASE)

/**
 * Other channels of the playlist with the same programme now. Only when it is reliable: a match chosen in Sport,
 * a match title ("Real Madrid – Bayern") at the same start and end in the guide, or the same channel from another source.
 * A plain title like "News" on two channels is never treated as the same programme.
 */
suspend fun sameShowOf(p: Playlist, ch: Channel, title: String?): List<Channel> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    if (MatchWatch.on(ch.url)) return@withContext MatchWatch.alts
    val all = try { Repo.allChannels(p) } catch (e: Exception) { return@withContext emptyList() }
    val key = StreamBackup.key(ch.name)
    // owner 30.12.2026: every copy of the channel in the playlist (similar names too), the one that worked and the best quality first
    val same = if (key.length >= 2) all.filter { StreamBackup.similar(StreamBackup.key(it.name), key) }
        .sortedWith(compareBy({ if (ChannelHealth.of(it.url) == false) 1 else 0 }, { -qualityRank(it.name) })) else emptyList()
    val t = title?.trim().orEmpty()
    val byGuide = if (t.length >= 6 && MATCH_TITLE.matches(t)) {
        val now = System.currentTimeMillis()
        val srcs = listOf(GuideDb.srcOf(p)) + EpgSources.urls(p.id).map { GuideDb.srcOf(it) }
        val exact = Regex("^" + Regex.escape(t) + "$", RegexOption.IGNORE_CASE)
        val progs = srcs.flatMap { GuideDb.range(it, now, now + 1, null, exact) }
        val mine = progs.firstOrNull { it.channel.equals(ch.epg ?: "", true) }
        val ids = progs.filter { mine == null || (it.start == mine.start && it.end == mine.end) }.map { it.channel.lowercase() }.toSet()
        all.filter { it.epg?.lowercase() in ids }
    } else emptyList()
    // owner 30.12.2026 (HGTV in every country, "Arena Sport Premium 1" ~ "Arena Sport 1"): then the channels whose names begin
    // alike (at least 4 letters), the closest first — they stand lower in the list, it scrolls
    val loose = if (key.length >= 4) all.asSequence().map { it to commonStart(StreamBackup.key(it.name), key) }
        .filter { (c, n) -> n >= 4 && c.url != ch.url }.sortedWith(compareBy({ -it.second }, { -qualityRank(it.first.name) })).map { it.first }.take(20).toList() else emptyList()
    (listOf(ch) + same + byGuide + loose).distinctBy { it.url }.take(24).let { if (it.size > 1) it else emptyList() }
}

/** Formats for films and series (approved): Auto, Zoom, Fit, Stretch (index into [FORMATS]). */
val VOD_FORMATS = listOf(0 to "Automatski", 3 to "Prilagodi", 5 to "Zoom", 4 to "Rastegni")

/** The bottom bar of films and series: seven icons, no labels. */
@Composable
private fun VodBar7(playing: Boolean, onAction: (String) -> Unit) {
    val first = remember { FocusRequester() }
    val list = listOf(
        "pause" to (if (playing) R.drawable.lc_pause else R.drawable.lc_play), "back" to R.drawable.lc_rotate_ccw, "fwd" to R.drawable.lc_rotate_cw,
        "subs" to R.drawable.lc_message_square, "audio" to R.drawable.lc_headphones, "format" to R.drawable.lc_rectangle_horizontal, "settings" to R.drawable.lc_sliders_horizontal,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally)) {
        list.forEachIndexed { i, (id, icon) ->
            Focusable(onClick = { onAction(id) }, focusRequester = if (i == 0) first else null, normal = Color.Transparent, focused = Dawn.pill,
                focusBorderColor = Color.Transparent, shape = Rnd(14.dp), zoom = 1f, modifier = Modifier.width(88.dp).height(56.dp)) { f ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Ico(icon, 28.dp, if (f) Dawn.onPill else Color.White)
                    if (id == "back" || id == "fwd") T(Prefs.long(if (id == "back") "skip_back" else "skip_fwd", 10).toString(), 9.sp, if (f) Dawn.onPill else Color.White, FontWeight.Bold)  // i18n-ignore
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(80); first.tryFocus() }
}

/** Live: the channels of the group (Left again: the groups) over the picture. */
@Composable
private fun SideLists(mode: String, sideGroup: GroupRef?, items: List<PlayItem>, index: Int, p: Playlist?,
                      onGroups: () -> Unit, onClose: () -> Unit, onGroup: (GroupRef) -> Unit, onChannel: (List<Channel>, Int) -> Unit,
                      onBackToChannels: () -> Unit = {}) {
    val ctx = LocalContext.current
    val fr = remember { FocusRequester() }
    var has by remember { mutableStateOf(false) }
    // a slow list can come after the first focus try: keep trying for a few seconds until the panel holds the focus
    LaunchedEffect(mode) { repeat(30) { delay(200); if (!has) try { fr.requestFocus() } catch (_: Exception) {} } }
    // owner 30.11.: the channel list (and the groups) on the left of the player is the SAME rotor as everywhere —
    // arc, fixed frame in the middle, fading; logo, number and name; ◀ groups, ▶ / Back closes; the picture stays visible
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(.50f)
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(0f to Rot.Bg1.copy(alpha = .94f), .75f to Rot.Bg1.copy(alpha = .80f), 1f to Color.Transparent))
            .onFocusChanged { has = it.hasFocus }
            .onPreviewKeyEvent { e ->
                if (e.key == Key.Back || e.key == Key.Escape) {
                    if (e.type == KeyEventType.KeyUp) onClose()
                    return@onPreviewKeyEvent true
                }
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> { if (mode == "channels") onGroups(); true }
                    Key.DirectionRight -> { onClose(); true }
                    else -> false
                }
            }) {
            if (mode == "groups") {
                val rows by load(Favs.rev) { groupRows(ctx).mapNotNull { (it as? GRow.Group)?.ref } }
                when (val st = rows) {
                    is Load.Ok -> if (st.value.isNotEmpty()) {
                        val curKey = (sideGroup ?: TvMemory.group)?.key
                        Rotor(st.value.map { g -> RotorItem(g.key, g.cat.name, R.drawable.lc_tv, check = if (g.key == curKey) true else null) },
                            curKey?.takeIf { k -> st.value.any { it.key == k } } ?: st.value[0].key, onSelect = {}, rowsWidth = .90f,
                            title = tr("Grupe"), focusRequester = fr,
                            onActivate = { a -> st.value.firstOrNull { it.key == a.id }?.let(onGroup) })
                    }
                    else -> Loading("Učitavam grupe…")
                }
            } else {
                val list by load(sideGroup?.key) { sideGroup?.let { channelsOf(ctx, it) } ?: items.mapNotNull { it.channel } }
                when (val st = list) {
                    is Load.Ok -> if (st.value.isNotEmpty()) {
                        val cur = if (sideGroup == null) index else -1
                        val rows = remember(st.value, cur) { st.value.mapIndexed { i, c ->
                            RotorItem("$i|${c.url}", "%02d   ".format(i + 1) + c.name, value = qualityTag(c.name), badge = i == cur,  // i18n-ignore
                                lead = { d -> Box(Modifier.size(d * 1.4f, d * .9f)) { ChannelLogo(c.logo, c.name, fill = true) } })
                        } }
                        Rotor(rows, rows[cur.coerceIn(0, rows.lastIndex)].id, onSelect = {}, rowsWidth = .90f, round = true,
                            title = sideGroup?.cat?.name ?: TvMemory.group?.cat?.name ?: tr("Kanali"), focusRequester = fr,
                            onActivate = { a -> onChannel(st.value, a.id.substringBefore('|').toInt()) })
                    }
                    else -> Loading("Učitavam kanale…")
                }
            }
        }
    }
    LaunchedEffect(mode) { delay(120); fr.tryFocus() }
}

private fun fmt(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** Daily watching limit: minutes counted per day; at the limit the PIN unlocks the rest of that day. */
object WatchLimit {
    private fun today() = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())  // i18n-ignore
    val limitMin get() = Prefs.str("watch_limit", "0").toIntOrNull() ?: 0
    /** adds one minute; true when the limit has just been reached */
    fun tick(): Boolean {
        val d = today()
        if (Prefs.str("watch_day") != d) { Prefs.put("watch_day", d); Prefs.put("watch_min", 0L); Prefs.put("watch_ok", "") }
        val used = Prefs.long("watch_min") + 1; Prefs.put("watch_min", used)
        val night = Lock.hasPin() && NightLock.blocked()
        return night || (limitMin > 0 && Lock.hasPin() && used >= limitMin && Prefs.str("watch_ok") != d)
    }
    /** minutes watched today (Settings › Roditeljska kontrola shows it) */
    fun usedToday(): Long = if (Prefs.str("watch_day") == today()) Prefs.long("watch_min") else 0L
    fun allowToday() { Prefs.put("watch_ok", today()); NightLock.allowTonight() }
    /** "+30 min": the limit for today moves 30 minutes on (after the PIN) */
    fun plus30() { Prefs.put("watch_min", (usedToday() - 30).coerceAtLeast(0)) }
}

/** NEW DAWN night lock (approved): between the chosen hours watching asks for the PIN (once per night). */
object NightLock {
    val OPTIONS = listOf("Isključeno", "22:00 – 06:00", "21:00 – 07:00", "23:00 – 06:00", "20:00 – 07:00")  // i18n-ignore
    private val HOURS = listOf(0 to 0, 22 to 6, 21 to 7, 23 to 6, 20 to 7)
    val choice get() = Prefs.long("night_lock", 0).toInt().coerceIn(0, OPTIONS.lastIndex)
    fun inNight(hour: Int, c: Int = choice): Boolean {
        if (c == 0) return false
        val (from, to) = HOURS[c]
        return hour >= from || hour < to
    }
    /** the night is named by the evening it started on */
    private fun nightKey(): String {
        val cal = java.util.Calendar.getInstance()
        if (cal.get(java.util.Calendar.HOUR_OF_DAY) < 12) cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
        return java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(cal.time)  // i18n-ignore
    }
    fun blocked(): Boolean = inNight(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) && Prefs.str("night_ok") != nightKey()
    fun allowTonight() = Prefs.put("night_ok", nightKey())
}

/** Sleep timer of the player (survives switching channels). */
object Sleep { var until by mutableLongStateOf(0L) }

private fun digitOf(k: Key): Int? = when (k) {
    Key.Zero, Key.NumPad0 -> 0; Key.One, Key.NumPad1 -> 1; Key.Two, Key.NumPad2 -> 2; Key.Three, Key.NumPad3 -> 3; Key.Four, Key.NumPad4 -> 4
    Key.Five, Key.NumPad5 -> 5; Key.Six, Key.NumPad6 -> 6; Key.Seven, Key.NumPad7 -> 7; Key.Eight, Key.NumPad8 -> 8; Key.Nine, Key.NumPad9 -> 9
    else -> null
}


/** Where the intro and the end credits are, learned per series (the first time you skip them). */
object SkipMem {
    data class Mem(val introStart: Long, val introEnd: Long, val creditsLeft: Long, val recapEnd: Long = 0L)
    private fun key(series: String) = "skip_" + series.lowercase().hashCode()
    fun of(series: String): Mem {
        val p = Prefs.str(key(series)).split(',').map { it.toLongOrNull() ?: 0L }
        return Mem(p.getOrElse(0) { 0L }, p.getOrElse(1) { 0L }, p.getOrElse(2) { 0L }, p.getOrElse(3) { 0L })
    }
    private fun save(series: String, m: Mem) = Prefs.put(key(series), listOf(m.introStart, m.introEnd, m.creditsLeft, m.recapEnd).joinToString(","))
    fun learnIntro(series: String, start: Long, end: Long) = save(series, of(series).copy(introStart = (start - 2000).coerceAtLeast(0), introEnd = end))
    /** "Previously on…": where the recap ends (= where the episode really starts) */
    fun learnRecap(series: String, end: Long) = save(series, of(series).copy(recapEnd = end))
    fun learnCredits(series: String, left: Long) = save(series, of(series).copy(creditsLeft = left))
    fun forget(series: String) = Prefs.put(key(series), "")
}

/** Player › More › Sound delay: the picture waits for a late sound (or catches up with an early one); kept per channel / film. */
@Composable
fun AudioDelayPopup(url: String, onDismiss: () -> Unit) {
    if (Nd.on) { NdAudioShift(url, onDismiss); return }
    val cur = AudioDelay.of(url)
    Popup(tr("Pomak zvuka"), onDismiss) {
        T("+ = zvuk kasni za slikom · − = zvuk žuri", 12.sp, C.Muted, maxLines = 2)
        listOf(0, 50, 100, 150, 200, 300, 400, 500, 750, 1000, -50, -100, -150, -200, -300, -500).forEach { ms ->
            OptionRow(AudioDelay.label(ms), if (ms == 0) R.drawable.lc_rotate_ccw else R.drawable.lc_volume, selected = ms == cur, color = if (ms == cur) C.Green else null) {
                AudioDelay.set(url, ms); onDismiss()
            }
        }
    }
}

internal class PlaybackRequest {
    private var generation = 0L
    fun begin(): Long = ++generation
    fun current(request: Long) = request == generation
}


/**
 * owner 30.12.2026 (approved mockup more_panel): VIŠE as one list in sections — REPRODUKCIJA (Brzina, Od početka),
 * SLIKA I TITL (Slika, Titlovi), ZVUK (Pomak zvuka), DRUGO (Kvalitet i informacije, Drugi plejer); series add SLJEDEĆA EPIZODA
 */
@Composable
internal fun NdVodMore(series: Boolean, hasNext: Boolean, speed: Float, resize: Int, audioShift: String?, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val items = buildList {
        if (hasNext) { add(RotorItem("h:ep", tr("Epizode"))); add(RotorItem("next", tr("Sljedeća epizoda"), R.drawable.lc_play)) }
        add(RotorItem("h:play", tr("Reprodukcija")))
        add(RotorItem("speed", tr("Brzina"), R.drawable.lc_gauge2, value = speedLabel(speed)))
        add(RotorItem("start", tr(if (series) "Epizoda od početka" else "Od početka"), R.drawable.lc_rotate_ccw))
        add(RotorItem("h:pic", tr("Slika i titl")))
        add(RotorItem("pic", tr("Slika"), R.drawable.lc_rectangle_horizontal, value = PICTURE_WORD[resize]?.let { tr(it) }))
        add(RotorItem("subset", tr("Titlovi"), R.drawable.lc_captions, value = tr("Veličina, pomak")))
        if (audioShift != null) { add(RotorItem("h:snd", tr("Zvuk"))); add(RotorItem("adelay", tr("Pomak zvuka"), R.drawable.lc_clock, value = audioShift)) }
        add(RotorItem("h:oth", tr("Drugo")))
        add(RotorItem("info", tr("Kvalitet i informacije"), R.drawable.lc_info))
        add(RotorItem("ext", tr("Drugi plejer"), R.drawable.lc_external_link))
    }
    RotorSheet(onDismiss, bg = R.drawable.nd_bg_set_vhs) {
        androidx.compose.runtime.CompositionLocalProvider(LocalNdCaps provides true, LocalNdTop provides true) {
            Rotor(items, if (hasNext) "next" else "speed", onSelect = {}, rowsWidth = .40f, title = tr("Više"), onActivate = { onPick(it.id) }) { a ->
                RotorInfo(a.icon ?: R.drawable.lc_more_horizontal, a.label, when (a.id) {
                    "next" -> tr("Pusti sljedeću epizodu odmah.")
                    "speed" -> tr("Brže ili sporije gledanje, glas ostaje normalan.")
                    "start" -> tr("Vrati na početak i pusti.")
                    "pic" -> tr("Kako slika stane na ekran.")
                    "subset" -> tr("Jezik, veličina i pomak titla.")
                    "adelay" -> tr("Kad zvuk kasni ili žuri za slikom. Pamti se za ovaj film ili kanal.")
                    "info" -> tr("Kvalitet slike, zvuk i veza.")
                    else -> tr("Otvori u drugom plejeru, od istog mjesta.")
                }, null)
            }
        }
    }
}


/** "AAC", "Dolby Digital" … from the stream's audio format */
internal fun codecName(mime: String?): String? = when (mime) {  // i18n-ignore
    "audio/mp4a-latm" -> "AAC"; "audio/ac3" -> "Dolby Digital"; "audio/eac3", "audio/eac3-joc" -> "Dolby Digital Plus"; "audio/true-hd" -> "Dolby TrueHD"  // i18n-ignore
    "audio/vnd.dts", "audio/vnd.dts.hd" -> "DTS"; "audio/mpeg" -> "MP3"; "audio/opus" -> "Opus"; "audio/vorbis" -> "Vorbis"; "audio/flac" -> "FLAC"  // i18n-ignore
    else -> null  // i18n-ignore
}

/**
 * owner 30.12.2026 (photo from the TV: the old Audio box was too big and bare): a small list above the bar — the language
 * with its flag, under it Stereo / Surround, 2.0 / 5.1 and the sound type; the chosen one has a ✓; Pomak zvuka at the bottom
 */
@Composable
internal fun <T> NdAudioDrop(tracks: List<Triple<androidx.media3.common.Format, Boolean, T>>, shift: String?, onShift: () -> Unit, onDismiss: () -> Unit, onPick: (T) -> Unit) {
        val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); fr.tryFocus() }
    val sel = tracks.indexOfFirst { it.second }.coerceAtLeast(0)
    NdDropDialog(onDismiss) {
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp).width(400.dp).ndPanel(14.dp).padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NdCutText(tr("Audio staza").uppercase(), 13f, Nd.Dim, FontWeight.SemiBold, Modifier.padding(start = 8.dp, bottom = 4.dp), spacing = .1f)
            if (tracks.isEmpty()) T(tr("Nije dostupno"), 15.sp, Nd.Dim, modifier = Modifier.padding(8.dp))
            tracks.forEachIndexed { i, (f, on, t) ->
                val code = iso2(f.language)
                val surround = f.channelCount >= 6
                val sub = listOfNotNull(tr(if (surround) "Surround" else if (f.channelCount == 1) "Mono" else "Stereo"), chLabel(f.channelCount), codecName(f.sampleMimeType)).joinToString(" · ")  // i18n-ignore
                NdRow(code?.let { langName(it) } ?: f.label ?: trf("Staza %s", i + 1), sub = sub, height = 46.dp, focusRequester = if (i == sel) fr else null,
                    lead = { NdLangBadge(code ?: "?") },
                    trailing = { if (on) Ico(R.drawable.lc_check, 20.dp, Color(0xFF34B27B)) }) { onPick(t) }
            }
            if (shift != null) {
                Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(Color(0x1FFFFFFF)))
                NdRow(tr("Pomak zvuka"), icon = R.drawable.lc_clock, value = shift, height = 44.dp, focusRequester = if (tracks.isEmpty()) fr else null) { onShift() }
            }
        }
    }
}


/** the short subtitles list above the bar (hold OK on TITLOVI) */
@Composable
internal fun <T> NdSubsDrop(tracks: List<Triple<androidx.media3.common.Format, Boolean, T>>, off: Boolean, onOff: () -> Unit, onMore: () -> Unit, onDismiss: () -> Unit, onPick: (T) -> Unit) {
        val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); fr.tryFocus() }
    val sel = tracks.indexOfFirst { it.second }
    NdDropDialog(onDismiss) {
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp).width(400.dp).ndPanel(14.dp).padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NdCutText(tr("Titlovi").uppercase(), 13f, Nd.Dim, FontWeight.SemiBold, Modifier.padding(start = 8.dp, bottom = 4.dp), spacing = .1f)
            NdRow(tr("Isključeno"), icon = R.drawable.lc_x, height = 44.dp, focusRequester = if (sel < 0) fr else null,
                trailing = { if (off) Ico(R.drawable.lc_check, 20.dp, Color(0xFF34B27B)) }) { onOff() }
            tracks.forEachIndexed { i, (f, on, t) ->
                val code = iso2(f.language)
                val sub = listOfNotNull(tr("Iz filma"), f.label?.takeIf { it.isNotBlank() && !it.equals(code?.let { c -> langName(c) }, true) },
                    if ((f.selectionFlags and androidx.media3.common.C.SELECTION_FLAG_FORCED) != 0) tr("Prisilni") else null).joinToString(" · ")
                NdRow(code?.let { langName(it) } ?: f.label ?: trf("Titl %s", i + 1), sub = sub, height = 46.dp, focusRequester = if (i == sel) fr else null,
                    lead = { NdLangBadge(code ?: "?") }, trailing = { if (on) Ico(R.drawable.lc_check, 20.dp, Color(0xFF34B27B)) }) { onPick(t) }
            }
            Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(Color(0x1FFFFFFF)))
            NdRow(tr("Drugi titlovi"), icon = R.drawable.lc_captions, sub = tr("Online, veličina i pomak"), chevron = true, height = 52.dp) { onMore() }
        }
    }
}


/** the same film from another source of the playlist; [pos] where it stopped */
data class FilmAlt(val cur: PlayItem, val url: String, val name: String, val pos: Long) {
    class Hit(val url: String, val name: String)
    companion object {
        /** same clean title, same year when both have one; the same language tag (EN|, [BS] …) first, then the better quality */
        fun find(pl: String, title: String, tried: Set<String>): Hit? {
            val (t, year) = cleanTitle(title)
            val key = CatalogDb.titleKey(title)
            if (t.isBlank() || key.isBlank()) return null
            val tag = Regex("^\\s*[|\\[(]?([A-Z]{2,4})[|\\])\\s-]").find(title)?.groupValues?.getOrNull(1)
            return CatalogDb.byTitles(pl, "vod", listOf(key)).asSequence()  // i18n-ignore
                .filter { it.u.isNotBlank() && it.u !in tried }
                .filter { r -> val y = cleanTitle(r.n).second; year == null || y == null || y == year }
                .sortedByDescending { r -> (if (tag != null && r.n.trimStart().drop(if (r.n.trimStart().startsWith("|") || r.n.trimStart().startsWith("[")) 1 else 0).startsWith(tag)) 4 else 0) +
                    (if (Regex("4K|UHD|2160", RegexOption.IGNORE_CASE).containsMatchIn(r.n)) 2 else if (Regex("FHD|1080", RegexOption.IGNORE_CASE).containsMatchIn(r.n)) 1 else 0) }  // i18n-ignore
                .firstOrNull()?.let { Hit(it.u, it.n) }
        }
    }
}

/** owner 30.12.2026 (approved mockup): PREBACUJEM NA DRUGI IZVOR — 3 s, then by itself; OK now, Back stays */
@Composable
fun BoxScope.NdFilmSwitchCard(o: FilmAlt, onNow: () -> Unit, onStay: () -> Unit) {
    androidx.activity.compose.BackHandler { onStay() }
    var left by remember(o) { androidx.compose.runtime.mutableIntStateOf(3) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(o) { fr.tryFocus() }
    LaunchedEffect(o) { while (left > 0) { delay(1000); left-- }; onNow() }
    Column(Modifier.align(Alignment.TopEnd).padding(top = 28.dp, end = 36.dp).width(440.dp).ndPanel(16.dp).padding(16.dp)) {
        T(tr("Prebacujem na drugi izvor").uppercase(), 15.sp, Nd.Yellow, FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        T(trf("Isti film iz tvoje liste: %s", o.name), 15.sp, Nd.Soft, maxLines = 2)
        val mmss = FILM_MMSS.format(o.pos / 60_000, o.pos / 1000 % 60)
        T(trf("Nastavlja od %s", mmss) + "  ·  " + trf("Za %s s", left), 14.sp, Nd.Text, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f)) { NdRow(tr("Odmah"), height = 42.dp, focusRequester = fr, onClick = onNow) }
            Box(Modifier.weight(1f)) { NdRow(tr("Ostani"), height = 42.dp, onClick = onStay) }
        }
    }
}

private const val FILM_MMSS = "%d:%02d"  // i18n-ignore


/**
 * owner 30.12.2026 (photo: the controls jumped up and Back needed two presses): the short lists above the bar open in their
 * own see-through window — the bar stays where it is, one Back closes the list, the OK that opened it is not taken twice
 */
@Composable
internal fun NdDropDialog(onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = androidx.compose.ui.platform.LocalView.current
        androidx.compose.runtime.SideEffect { (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.setDimAmount(0f) }
        val armed = remember { booleanArrayOf(false) }
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
            if (!ok || armed[0]) return@onPreviewKeyEvent false
            if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) { armed[0] = true; false } else true
        }) { androidx.compose.runtime.CompositionLocalProvider(LocalNdListScale provides .8f) { content() } }
    }
}

private fun commonStart(a: String, b: String): Int { var i = 0; while (i < a.length && i < b.length && a[i] == b[i]) i++; return i }


/** the same channel in every active playlist: its own playlist first, then the others; no stream is opened */
suspend fun sameShowAll(ctx: android.content.Context, p: Playlist, ch: Channel, title: String?): List<Channel> {
    val pls = listOf(p) + Store.actives(ctx).filter { it.id != p.id }
    val out = ArrayList<Channel>()
    for (pl in pls) { try { out += sameShowOf(pl, ch, title) } catch (_: Exception) {} }
    return (listOf(ch) + out).distinctBy { it.url }.take(24).let { if (it.size > 1) it else emptyList() }
}
