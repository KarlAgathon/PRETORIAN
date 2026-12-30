package com.pretorian.tv

import androidx.compose.ui.graphics.Color

import androidx.compose.foundation.layout.height

import androidx.compose.foundation.layout.Spacer

import androidx.compose.foundation.layout.Column

import androidx.compose.foundation.background

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 3.0.2.3 (owner): every poster box must be full with the title's real poster. When the provider gives no picture,
 * a picture that does not load, or a landscape still from the show instead of a poster, the official poster is looked
 * up by the title (TMDB with the user's key, otherwise Cinemeta, no key) and used instead. Found posters are kept on
 * the box (also "none found" for a day), lookups run two at a time and never twice for the same title.
 */
object PosterFix {
    private const val PREF = "poster_fix"  // i18n-ignore
    private const val NONE = "-"  // i18n-ignore
    private val mem = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val gate = Semaphore(2)
    private val running = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<String?>>()
    @Volatile private var loaded = false

    private fun load() {
        if (loaded) return; loaded = true
        try { val o = JSONObject(DiskKv.read(DiskKv.file(PREF)) ?: "{}"); o.keys().forEach { k -> mem[k] = o.optString(k) } } catch (_: Exception) {}
    }
    @Volatile private var dirty = false
    /** written at most every 10 s (a page of 20 posters is one write, not 20) — a file in the cache, not the settings */
    private fun save() {
        if (dirty) return; dirty = true
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            kotlinx.coroutines.delay(10_000); dirty = false
            val o = JSONObject(); mem.entries.take(3000).forEach { o.put(it.key, it.value) }
            DiskKv.write(DiskKv.file(PREF), o.toString())
        }
    }
    private fun key(name: String, series: Boolean): String { val (t, y) = cleanTitle(name); return (if (series) "s|" else "m|") + FreeMeta.key(t) + "|" + (y ?: "") }

    /** the poster already found for this title, or null */
    fun known(name: String, series: Boolean): String? { load(); return mem[key(name, series)]?.takeIf { it != NONE && !it.startsWith(NONE) } }

    suspend fun find(name: String, series: Boolean): String? = withContext(Dispatchers.IO) {
        load()
        val k = key(name, series)
        mem[k]?.let { v ->
            if (!v.startsWith(NONE)) return@withContext v
            // "none found" is retried after a day (the title may have reached TMDB / Cinemeta meanwhile)
            val at = v.removePrefix(NONE).toLongOrNull() ?: 0L
            if (System.currentTimeMillis() - at < 86_400_000L) return@withContext null
        }
        val job = running.getOrPut(k) {
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).async {
                gate.withPermit {
                    val (t, y) = cleanTitle(name)
                    val url = try { Tmdb.posterByName(t, y, series) } catch (_: Exception) { null }
                        ?: try { FreeMeta.cinemetaPoster(t, y, series) } catch (_: Exception) { null }
                    mem[k] = url ?: (NONE + System.currentTimeMillis())
                    save()
                    url
                }
            }
        }
        try { job.await() } finally { running.remove(k) }
    }
}

/** The poster of one title: the provider's picture when it really is a poster, otherwise the official one from the internet. */
@Composable
fun SmartPoster(it: VItem, modifier: Modifier) {
    val ctx = LocalContext.current
    var url by remember(it.id, it.image) { mutableStateOf(PosterFix.known(it.name, it.series) ?: it.image) }
    var fixing by remember(it.id) { mutableStateOf(false) }
    var tried by remember(it.id) { mutableStateOf(url != it.image) }
    var failed by remember(it.id) { mutableStateOf(false) }
    // nothing from the provider at all: look it up straight away
    LaunchedEffect(it.id, it.image) { if (url.isNullOrBlank() && !tried) { tried = true; fixing = true; PosterFix.find(it.name, it.series)?.let { u -> url = u }; fixing = false } }
    Box(modifier) {
        val u = url
        if (!u.isNullOrBlank()) {
            val w = if (Perf.lite || Lean.posters) 200 else 300
            val req = remember(u, w) { coil.request.ImageRequest.Builder(ctx).data(u).size(w, w * 3 / 2).build() }
            AsyncImage(model = req, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(),
                onSuccess = { r ->
                    val d = r.result.drawable
                    // a still from the show (wider than tall) is not a poster
                    if (!tried && d.intrinsicWidth > 0 && d.intrinsicHeight > 0 && d.intrinsicWidth.toFloat() / d.intrinsicHeight > 0.85f) { tried = true; fixing = true }
                },
                onError = { if (!tried) { tried = true; fixing = true } else failed = true })
        }
        if (fixing) LaunchedEffect(Unit) { PosterFix.find(it.name, it.series)?.let { f -> url = f }; fixing = false }
        // owner 30.12.2026: no poster anywhere — a made poster (soft colours from the title, the kind and the name), never an empty box
        if ((url.isNullOrBlank() || failed) && !fixing) NdMadePoster(cleanTitle(it.name).first, it.series)
    }
}

/** 3.0.2.3 (speed): bigger caches live in small files in the app's cache folder, never in the settings file
 *  (Android rewrites the whole settings file on every change and keeps it all in memory) */
object DiskKv {
    fun file(name: String): java.io.File? = Repo.diskDir?.resolve("kv")?.also { it.mkdirs() }?.resolve(name.replace(Regex("[^A-Za-z0-9_.-]"), "_"))
    fun read(f: java.io.File?): String? = try { f?.takeIf { it.isFile }?.readText() } catch (_: Exception) { null }
    fun write(f: java.io.File?, text: String) { if (f == null) return
        try { val tmp = java.io.File(f.path + ".tmp"); tmp.writeText(text); tmp.renameTo(f) } catch (_: Exception) {} }
}


@Composable
private fun NdMadePoster(title: String, series: Boolean) {
    val pal = listOf(0xFF3A2F5B to 0xFF1B2A4A, 0xFF5B2F3A to 0xFF2A1B2E, 0xFF2F5B4E to 0xFF15302A, 0xFF5B4A2F to 0xFF2E2415, 0xFF2F4A5B to 0xFF14242F)
    val (a, b) = pal[(title.hashCode() and 0x7fffffff) % pal.size]
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(a), Color(b)))), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(12.dp)) {
            Ico(if (series) R.drawable.lc_layers else R.drawable.lc_film, 40.dp, Color.White.copy(alpha = .55f))
            Spacer(Modifier.height(12.dp))
            T(title, 16.sp, Color.White, FontWeight.SemiBold, maxLines = 4, align = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            T(tr(if (series) "Serija" else "Film").uppercase(), 11.sp, Color.White.copy(alpha = .6f))
        }
    }
}
