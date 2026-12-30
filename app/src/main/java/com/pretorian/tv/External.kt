package com.pretorian.tv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap

/** An installed app that can open something (video player, file manager). */
data class AppChoice(val pkg: String, val label: String, val icon: android.graphics.drawable.Drawable?)

/** Video players on the box, and how each one wants a link. */
object ExtPlayer {
    /** time an external player was started, to notice when it closes right away */
    var launchedAt = 0L
    var lastUrl: String? = null

    var saved: String get() = Prefs.str("ext_player"); set(v) = Prefs.put("ext_player", v)
    /** movies and series always open in the external player */
    var always: Boolean get() = Prefs.bool("ext_always", false); set(v) = Prefs.put("ext_always", v)

    fun mime(url: String): String {
        val path = url.substringBefore('?').lowercase()
        return when {
            path.endsWith(".mkv") -> "video/x-matroska"
            path.endsWith(".mp4") || path.endsWith(".m4v") -> "video/mp4"
            path.endsWith(".ts") -> "video/mp2t"
            path.endsWith(".m3u8") -> "application/x-mpegURL"
            path.endsWith(".avi") -> "video/x-msvideo"
            path.endsWith(".webm") -> "video/webm"
            else -> "video/*"
        }
    }

    // owner 30.12.2026: only real video players — no gallery, file manager, browser or system stub
    private val PLAYERS = listOf("org.videolan", "com.mxtech.videoplayer", "com.brouken.player", "is.xyz.mpv", "org.xbmc.kodi", "net.gtvbox.videoplayer",  // i18n-ignore
        "com.archos.mediacenter", "com.bsplayer", "com.newin.nplayer", "org.courville.nova", "com.kmplayer", "video.player.videoplayer", "com.mxtech")  // i18n-ignore
    private val NOT = listOf("gallery", "galerie", "file", "manager", "stub", "photo", "browser", "chrome", "drive", "explorer", "launcher", "system", "share")  // i18n-ignore
    internal fun isVideoPlayer(a: AppChoice): Boolean {
        val p = a.pkg.lowercase(); val l = a.label.lowercase()
        if (PLAYERS.any { p.startsWith(it) }) return true
        if (NOT.any { p.contains(it) || l.contains(it) }) return false
        return listOf("player", "vlc", "kodi", "mpv", "vimu", "video").any { p.contains(it) || l.contains(it) }  // i18n-ignore
    }

    fun installed(ctx: Context): List<AppChoice> {
        val pm = ctx.packageManager
        val probe = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("http://example.com/v.mp4"), "video/*")
        @Suppress("DEPRECATION")
        val found = pm.queryIntentActivities(probe, 0).map { it.activityInfo.packageName }
        return found.distinct().filter { it != ctx.packageName }.mapNotNull { pkg ->
            try { val ai = pm.getApplicationInfo(pkg, 0); AppChoice(pkg, pm.getApplicationLabel(ai).toString(), pm.getApplicationIcon(pkg)) } catch (e: Exception) { null }
        }.filter { isVideoPlayer(it) }.sortedBy { if (it.pkg.startsWith("org.videolan")) 0 else 1 }
    }

    /** the intent each player understands: VLC, MX Player, Just Player, Kodi, mpv, others */
    fun intent(pkg: String, url: String, title: String, posMs: Long): Intent {
        val i = Intent(Intent.ACTION_VIEW).setPackage(pkg).setDataAndType(Uri.parse(url), mime(url))
        i.putExtra("title", title)
        when {
            pkg.startsWith("org.videolan.vlc") -> {
                i.setClassName(pkg, "org.videolan.vlc.gui.video.VideoPlayerActivity")
                i.putExtra("from_start", posMs <= 0); if (posMs > 0) i.putExtra("position", posMs)
            }
            pkg.startsWith("com.mxtech.videoplayer") -> { i.putExtra("position", posMs.toInt()); i.putExtra("return_result", true) }
            pkg == "com.brouken.player" -> i.putExtra("position", posMs.toInt())
        }
        return i
    }

    /** opens in the saved player; false when none is saved or it is gone */
    fun openSaved(ctx: Context, url: String, title: String, posMs: Long = 0): Boolean {
        val pkg = saved
        if (pkg.isBlank() || installed(ctx).none { it.pkg == pkg }) return false
        return launch(ctx, pkg, url, title, posMs)
    }

    fun launch(ctx: Context, pkg: String, url: String, title: String, posMs: Long): Boolean {
        return try {
            launchedAt = System.currentTimeMillis(); lastUrl = url
            ctx.startActivity(intent(pkg, url, title, posMs)); true
        } catch (e: Exception) {
            // VLC: some versions do not export the player screen, open it the usual way
            try { ctx.startActivity(Intent(Intent.ACTION_VIEW).setPackage(pkg).setDataAndType(Uri.parse(url), "video/*").putExtra("title", title)); true }
            catch (e2: Exception) { launchedAt = 0; Toast.makeText(ctx, tr("Player se ne može otvoriti"), Toast.LENGTH_LONG).show(); false }
        }
    }
}

@Composable
fun AppIcon(d: android.graphics.drawable.Drawable?) {
    val bmp = remember(d) { try { d?.toBitmap(96, 96)?.asImageBitmap() } catch (e: Exception) { null } }
    if (bmp != null) Image(BitmapPainter(bmp), contentDescription = null, modifier = Modifier.size(34.dp)) else Ico(R.drawable.lc_play, 22.dp)
}

/** Choose the external player, once or always. */
@Composable
fun ExternalPicker(url: String, title: String, posMs: Long, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val apps = remember { ExtPlayer.installed(ctx) }
    var always by remember { mutableIntStateOf(0) }
    if (Nd.on) { NdExternalPicker(apps, url, title, posMs, onDismiss); return }
    Popup("Otvori u playeru", onDismiss) {
        if (apps.isEmpty()) { T("Nema instaliranog eksternog playera. Instaliraj VLC iz Google Play prodavnice.", 14.sp, C.Soft, maxLines = 3); return@Popup }
        Segmented(listOf("Samo jednom", "Uvijek"), always) { always = it }
        apps.forEach { a ->
            androidx.compose.foundation.layout.Box {
                Focusable(modifier = Modifier.fillMaxWidth().height(60.dp), onClick = {
                    if (always == 1) { ExtPlayer.saved = a.pkg; Toast.makeText(ctx, trf("Uvijek: %s", a.label), Toast.LENGTH_SHORT).show() }
                    onDismiss()
                    ExtPlayer.launch(ctx, a.pkg, url, title, posMs)
                }, normal = C.Card, zoom = 1.01f) { _ ->
                    Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        AppIcon(a.icon)
                        T(a.label, 16.sp, C.Text, FontWeight.Medium, modifier = Modifier.weight(1f))
                        if (ExtPlayer.saved == a.pkg) T("Uvijek", 12.sp, C.RedText)
                    }
                }
            }
        }
    }
}

/** Opens [url] in the saved external player, or asks which one. Returns true when it opened right away. */
fun openExternalOrAsk(ctx: Context, url: String, title: String, posMs: Long, ask: () -> Unit): Boolean =
    if (ExtPlayer.openSaved(ctx, url, title, posMs)) true else { ask(); false }


/**
 * owner 30.12.2026 (photo from the TV + "like a menu, on the left"): Drugi plejer is the same list as every other menu —
 * INTERNI PLEJER first, then only the video players; the one that opens by default has the green ✓.
 * OK on a player opens the film there from the same point (and, with "Zapamti izbor" on, makes it the default);
 * OK on the internal player makes it the default again and stays here.
 */
@Composable
private fun NdExternalPicker(apps: List<AppChoice>, url: String, title: String, posMs: Long, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var remember0 by remember { androidx.compose.runtime.mutableStateOf(true) }
    var saved by remember { androidx.compose.runtime.mutableStateOf(ExtPlayer.saved) }
    val mmss = MMSS.format(posMs / 60_000, posMs / 1000 % 60)
    val at = if (posMs > 0) trf("Nastavlja od %s", mmss) else tr("Od početka")
    val items = buildList {
        add(RotorItem("h:pl", tr("Plejer")))
        add(RotorItem("int", tr("Interni plejer"), R.drawable.lc_play, check = if (saved.isBlank() || apps.none { it.pkg == saved }) true else null))
        apps.forEach { a -> add(RotorItem("p:" + a.pkg, a.label, lead = { d -> androidx.compose.foundation.layout.Box(Modifier.size(d * .8f), contentAlignment = Alignment.Center) { AppIcon(a.icon) } },
            check = if (saved == a.pkg) true else null)) }
        add(RotorItem("h:set", tr("Podešavanje")))
        add(RotorItem("rem", tr("Zapamti izbor"), R.drawable.lc_check, value = tr(if (remember0) "Uključeno" else "Isključeno")))
    }
    RotorSheet(onDismiss, bg = R.drawable.nd_bg_set_vhs) {
        androidx.compose.runtime.CompositionLocalProvider(LocalNdCaps provides true, LocalNdTop provides true) {
            Rotor(items, items.firstOrNull { it.check == true }?.id ?: "int", onSelect = {}, rowsWidth = .40f, title = tr("Drugi plejer"),
                onActivate = { a ->
                    when {
                        a.id == "rem" -> remember0 = !remember0
                        a.id == "int" -> { ExtPlayer.saved = ""; saved = ""; onDismiss() }
                        a.id.startsWith("p:") -> {
                            apps.firstOrNull { "p:" + it.pkg == a.id }?.let { app ->
                            if (remember0) { ExtPlayer.saved = app.pkg; saved = app.pkg; Toast.makeText(ctx, trf("Uvijek: %s", app.label), Toast.LENGTH_SHORT).show() }
                            onDismiss()
                            ExtPlayer.launch(ctx, app.pkg, url, title, posMs)
                            }
                        }
                    }
                }) { a ->
                when {
                    a.id == "int" -> RotorInfo(R.drawable.lc_play, a.label, tr("Ugrađeni plejer Media Centera: titlovi, audio, tajmer i sve iz ovog menija."), null)
                    a.id == "rem" -> RotorInfo(R.drawable.lc_check, a.label, tr("Uključeno: plejer koji izabereš postaje zadani (zeleni ✓), filmovi i serije se odmah otvaraju u njemu."), null)
                    else -> RotorInfo(R.drawable.lc_external_link, a.label, at + " · " + title, null)
                }
            }
        }
    }
}

private const val MMSS = "%d:%02d"  // i18n-ignore
