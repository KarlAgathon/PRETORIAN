package com.pretorian.tv

import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream

data class Person(val name: String, val role: String, val photo: String?)
data class Meta(
    val title: String, val overview: String?, val overviewLang: String?, val poster: String?, val backdrop: String?,
    val year: String?, val runtime: String?, val genres: String?, val tmdbRating: Double?, val imdbRating: String?,
    val imdbId: String?, val trailerKey: String?, val people: List<Person>,
    val studio: String? = null, val tmdbId: Int = 0, val runtimeMin: Int = 0,
)

/** One episode as TMDB knows it, also the ones not out yet. */
data class TmdbEp(val season: Int, val num: Int, val name: String, val overview: String?, val air: String?, val still: String?, val runtime: Int,
                  /** owner 29.12.: up to three guest stars of the episode (TMDB), empty when the source gives none */
                  val guests: List<String> = emptyList(), val vote: Double = 0.0)

/** headers of a normal browser: some subtitle sites refuse unknown apps */
val BROWSER = mapOf("User-Agent" to "Mozilla/5.0 (Linux; Android 12; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36")  // i18n-ignore

/** Small HTTP helper with headers, JSON body and byte download. */
object Http {
    /** when the network's DNS does not know a host, ask Cloudflare or Google DNS over HTTPS */
    private fun dohLookup(host: String): List<java.net.InetAddress> {
        for (u in listOf("https://1.1.1.1/dns-query?name=$host&type=A", "https://8.8.8.8/resolve?name=$host&type=A")) {
            try {
                val c = URL(u).openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                c.setRequestProperty("Accept", "application/dns-json")
                val a = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optJSONArray("Answer") ?: continue
                val ips = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optInt("type") == 1 }
                    .mapNotNull { try { java.net.InetAddress.getByName(it.str("data")) } catch (e: Exception) { null } }
                if (ips.isNotEmpty()) return ips
            } catch (_: Exception) {}
        }
        return emptyList()
    }
    private val client by lazy {
        okhttp3.OkHttpClient.Builder()
            .dns(object : okhttp3.Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> =
                    try { okhttp3.Dns.SYSTEM.lookup(hostname) } catch (e: java.net.UnknownHostException) { dohLookup(hostname).ifEmpty { throw e } }
            })
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS).readTimeout(60, java.util.concurrent.TimeUnit.SECONDS).build()
    }
    private fun viaDoh(url: String, headers: Map<String, String>, body: String?): okhttp3.Response {
        val b = okhttp3.Request.Builder().url(url).header("User-Agent", "MediaCenter/${BuildInfo.VERSION}").header("Accept", "application/json")  // i18n-ignore
        headers.forEach { (k, v) -> b.header(k, v) }
        if (body != null) b.post(body.toRequestBody("application/json".toMediaTypeOrNull()))
        return client.newCall(b.build()).execute()
    }

    fun request(url: String, headers: Map<String, String> = emptyMap(), body: String? = null): String =
        try { requestPlain(url, headers, body) } catch (e: java.net.UnknownHostException) {
            viaDoh(url, headers, body).use { r ->
                val text = r.body?.string() ?: ""
                if (!r.isSuccessful) throw IOException("HTTP ${r.code} ${text.take(120)}")
                text
            }
        }

    private fun requestPlain(url: String, headers: Map<String, String>, body: String?): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "MediaCenter/${BuildInfo.VERSION}")  // i18n-ignore
        c.setRequestProperty("Accept", "application/json")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        try {
            if (body != null) {
                c.requestMethod = "POST"; c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val t0 = android.os.SystemClock.elapsedRealtime()
            val code = try { c.responseCode } catch (e: Throwable) { DiagII.httpDone(url, -1, android.os.SystemClock.elapsedRealtime() - t0, -1, 0, e); throw e }
            val ttfb = android.os.SystemClock.elapsedRealtime() - t0
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            DiagII.httpDone(url, code, android.os.SystemClock.elapsedRealtime() - t0, ttfb, text.length.toLong(), null)
            if (code !in 200..299) throw IOException("HTTP $code ${text.take(120)}")
            return text
        } finally { c.disconnect() }
    }

    fun bytes(url: String, max: Int = 50_000_000, ua: String? = null): ByteArray =
        try { bytesPlain(url, max, ua) } catch (e: java.net.UnknownHostException) {
            viaDoh(url, if (ua != null) mapOf("User-Agent" to ua) else emptyMap(), null).use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                r.body?.bytes() ?: ByteArray(0)
            }
        }

    private fun bytesPlain(url: String, max: Int, ua: String?): ByteArray {
        var cur = url
        repeat(6) {
            val c = URL(cur).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000; c.readTimeout = 60_000; c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", ua ?: "MediaCenter/${BuildInfo.VERSION}")  // i18n-ignore
            val t0 = android.os.SystemClock.elapsedRealtime(); var code = -1; var ttfb = -1L
            try {
                code = c.responseCode; ttfb = android.os.SystemClock.elapsedRealtime() - t0
                if (code in 300..399) { DiagII.redirect(cur); cur = URL(URL(cur), c.getHeaderField("Location") ?: throw IOException("redirect")).toString(); return@repeat }
                if (code !in 200..299) throw IOException("HTTP $code")
                val out = java.io.ByteArrayOutputStream()
                c.inputStream.use { input ->
                    val buf = ByteArray(32 * 1024)
                    while (true) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > max) throw IOException("Fajl je prevelik") }
                }
                DiagII.httpDone(cur, code, android.os.SystemClock.elapsedRealtime() - t0, ttfb, out.size().toLong(), null)
                return out.toByteArray()
            } catch (e: Throwable) {
                if (code !in 300..399) DiagII.httpDone(cur, code, android.os.SystemClock.elapsedRealtime() - t0, ttfb, 0, e)
                throw e
            } finally { c.disconnect() }
        }
        throw IOException("Previše preusmjeravanja")
    }
}

/** TMDB (posters, overview in the app language, cast, trailer) + OMDb (IMDb rating). */
object Tmdb {
    private const val IMG = "https://image.tmdb.org/t/p/"
    private val cache = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, Meta>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Meta>?) = size > 128
    })

    fun enabled() = Prefs.tmdbKey.isNotBlank()

    private fun get(path: String, query: String): JSONObject {
        val key = Prefs.tmdbKey
        val bearer = key.length > 40
        val url = "https://api.themoviedb.org/3$path?$query" + if (bearer) "" else "&api_key=${Net.enc(key)}"  // i18n-ignore
        return JSONObject(Http.request(url, if (bearer) mapOf("Authorization" to "Bearer $key") else emptyMap()))
    }

    /** One title of a TMDB list (now playing, a network's series, recommendations). */
    data class Hit(val id: Int, val title: String, val original: String, val year: String?, val poster: String? = null)

    /** A TMDB list, [pages] pages of 20; kept on the box for 12 hours so opening a category is fast and costs no request. */
    suspend fun list(path: String, query: String, pages: Int, tv: Boolean): List<Hit> = withContext(Dispatchers.IO) {
        if (!enabled()) return@withContext emptyList()
        val ck = "tmdbl_" + (path + "?" + query).hashCode()
        // 3.0.2.3 (speed): TMDB lists live in small cache files, not in the settings file
        val saved = DiskKv.read(DiskKv.file(ck)) ?: Prefs.str(ck)
        if (saved.isNotBlank()) try {
            val o = JSONObject(saved)
            if (System.currentTimeMillis() - o.optLong("at") < 12 * 3600_000L) {
                val a = o.getJSONArray("h")
                return@withContext (0 until a.length()).map { val x = a.getJSONObject(it); Hit(x.optInt("id"), x.str("t"), x.str("o"), x.str("y").orNullIfBlank(), x.str("p").orNullIfBlank()) }
            }
        } catch (_: Exception) {}
        val out = ArrayList<Hit>()
        for (pg in 1..pages) {
            val r = try { get(path, "$query&page=$pg") } catch (e: Exception) { if (pg == 1) throw e else break }
            val a = r.optJSONArray("results") ?: break
            for (i in 0 until a.length()) {
                val x = a.getJSONObject(i)
                out += Hit(x.optInt("id"), x.str(if (tv) "name" else "title"), x.str(if (tv) "original_name" else "original_title"),
                    x.str(if (tv) "first_air_date" else "release_date").take(4).orNullIfBlank(),
                    x.str("poster_path").orNullIfBlank()?.let { IMG + "w342" + it })
            }
            if (pg >= r.optInt("total_pages", 1)) break
        }
        val a = JSONArray(); out.forEach { a.put(JSONObject().put("id", it.id).put("t", it.title).put("o", it.original).put("y", it.year ?: "").put("p", it.poster ?: "")) }
        DiskKv.write(DiskKv.file(ck), JSONObject().put("at", System.currentTimeMillis()).put("h", a).toString())
        if (Prefs.str(ck).isNotEmpty()) Prefs.remove(ck)
        out
    }

    /** 3.0.2.3: the official poster of a title by name (and year), for a provider picture that is missing or not a poster */
    fun posterByName(title: String, year: String?, tv: Boolean): String? {
        if (!enabled()) return null
        val q = "query=" + Net.enc(title) + "&language=en-US" + (year?.let { (if (tv) "&first_air_date_year=" else "&year=") + it } ?: "")  // i18n-ignore
        val a = get(if (tv) "/search/tv" else "/search/movie", q).optJSONArray("results") ?: return null  // i18n-ignore
        val want = FreeMeta.key(title)
        val hits = (0 until minOf(a.length(), 8)).mapNotNull { a.optJSONObject(it) }.filter { it.str("poster_path").isNotBlank() }
        val best = hits.firstOrNull { FreeMeta.key(it.str(if (tv) "name" else "title")) == want || FreeMeta.key(it.str(if (tv) "original_name" else "original_title")) == want }
            ?: hits.firstOrNull().takeIf { hits.size == 1 }
        return best?.str("poster_path")?.let { IMG + "w342" + it }
    }

    /** films in cinemas now: German theatrical premiere within the last 60 days; re-releases of old films are left out
     *  (their first release anywhere must be within the last year) */
    suspend fun nowPlaying(): List<Hit> {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val now = System.currentTimeMillis(); val day = 86_400_000L
        val q = "language=en-US&region=DE&with_release_type=2%7C3&sort_by=popularity.desc" +
            "&release_date.gte=${f.format(java.util.Date(now - 60 * day))}&release_date.lte=${f.format(java.util.Date(now))}" +
            "&primary_release_date.gte=${f.format(java.util.Date(now - 365 * day))}"
        return list("/discover/movie", q, 3, tv = false)
    }
    /** series made by one network (its originals), most popular first */
    suspend fun network(ids: String): List<Hit> = list("/discover/tv", "language=en-US&sort_by=popularity.desc&with_networks=$ids", 5, tv = true)
    /** everything a service streams in this country (TMDB watch providers), also shows it did not make itself; US list when this country has none */
    suspend fun provider(ids: String): List<Hit> {
        if (ids.isBlank()) return emptyList()
        val cc = java.util.Locale.getDefault().country.ifBlank { "DE" }
        return list("/discover/tv", "language=en-US&sort_by=popularity.desc&watch_region=$cc&with_watch_providers=$ids", 5, tv = true)
            .ifEmpty { list("/discover/tv", "language=en-US&sort_by=popularity.desc&watch_region=US&with_watch_providers=$ids", 5, tv = true) }
    }
    /** 3.0.2.3: films a streaming service offers in this country (flat-rate), most popular first; US list when this country has none */
    suspend fun providerMovies(ids: String): List<Hit> {
        if (ids.isBlank()) return emptyList()
        val cc = java.util.Locale.getDefault().country.ifBlank { "DE" }
        val q = "language=en-US&sort_by=popularity.desc&with_watch_monetization_types=flatrate&with_watch_providers=$ids"  // i18n-ignore
        return list("/discover/movie", "$q&watch_region=$cc", 5, tv = false).ifEmpty { list("/discover/movie", "$q&watch_region=US", 5, tv = false) }  // i18n-ignore
    }
    /** 3.0.2.3: the best-rated titles (enough votes), optionally of one genre and a range of years */
    suspend fun topRated(tv: Boolean, minVote: Int, fromYear: Int?, toYear: Int?, genre: Int?): List<Hit> {
        val dateKey = if (tv) "first_air_date" else "primary_release_date"  // i18n-ignore
        var q = "language=en-US&sort_by=vote_average.desc&vote_count.gte=${if (tv) 250 else 600}&vote_average.gte=$minVote"  // i18n-ignore
        fromYear?.let { q += "&$dateKey.gte=$it-01-01" }; toYear?.let { q += "&$dateKey.lte=$it-12-31" }  // i18n-ignore
        genre?.let { q += "&with_genres=$it" }  // i18n-ignore
        return list(if (tv) "/discover/tv" else "/discover/movie", q, 5, tv)  // i18n-ignore
    }
    /** 3.0.2.3: recommendations for a series (like [similar] for films) */
    suspend fun similarTv(rawTitle: String): List<Hit> {
        val m = find(rawTitle, tv = true) ?: return emptyList()
        if (m.tmdbId <= 0) return emptyList()
        return list("/tv/${m.tmdbId}/recommendations", "language=en-US", 2, tv = true).ifEmpty { list("/tv/${m.tmdbId}/similar", "language=en-US", 1, tv = true) }  // i18n-ignore
    }
    /** 3.0.2.3: one film collection (Harry Potter, James Bond…) found by name, its films in release order; kept 7 days */
    suspend fun collection(name: String): List<Hit> = withContext(Dispatchers.IO) {
        if (!enabled()) return@withContext emptyList()
        val f = DiskKv.file("col_" + FreeMeta.key(name))  // i18n-ignore
        try { val o = JSONObject(DiskKv.read(f) ?: "{}"); if (System.currentTimeMillis() - o.optLong("at") < 7 * 86_400_000L) return@withContext hitsOf(o.getJSONArray("h")) } catch (_: Exception) {}
        val want = FreeMeta.key(name)
        val res = get("/search/collection", "query=" + Net.enc(name) + "&language=en-US").optJSONArray("results") ?: return@withContext emptyList()  // i18n-ignore
        val c = (0 until minOf(res.length(), 6)).mapNotNull { res.optJSONObject(it) }.firstOrNull { FreeMeta.key(it.str("name")).startsWith(want) } ?: return@withContext emptyList()
        val parts = get("/collection/" + c.optInt("id"), "language=en-US").optJSONArray("parts") ?: return@withContext emptyList()  // i18n-ignore
        val out = (0 until parts.length()).mapNotNull { parts.optJSONObject(it) }.filter { it.str("release_date").isNotBlank() }
            .sortedBy { it.str("release_date") }
            .map { x -> Hit(x.optInt("id"), x.str("title"), x.str("original_title"), x.str("release_date").take(4).orNullIfBlank(), x.str("poster_path").orNullIfBlank()?.let { IMG + "w342" + it }) }
        DiskKv.write(f, JSONObject().put("at", System.currentTimeMillis()).put("h", hitsJson(out)).toString())
        out
    }
    /** 3.0.2.3: series of a franchise — every name in [names] searched, only shows whose title contains that name; by first year */
    suspend fun franchiseTv(key: String, names: List<String>): List<Hit> = withContext(Dispatchers.IO) {
        if (!enabled()) return@withContext emptyList()
        val f = DiskKv.file("frtv_" + FreeMeta.key(key))  // i18n-ignore
        try { val o = JSONObject(DiskKv.read(f) ?: "{}"); if (System.currentTimeMillis() - o.optLong("at") < 7 * 86_400_000L) return@withContext hitsOf(o.getJSONArray("h")) } catch (_: Exception) {}
        val out = LinkedHashMap<Int, Hit>()
        names.forEach { n ->
            val a = try { get("/search/tv", "query=" + Net.enc(n) + "&language=en-US").optJSONArray("results") } catch (_: Exception) { null } ?: return@forEach  // i18n-ignore
            val w = FreeMeta.key(n)
            (0 until minOf(a.length(), 20)).mapNotNull { a.optJSONObject(it) }.filter { FreeMeta.key(it.str("name")).contains(w) && it.optInt("vote_count") >= 5 }.forEach { x ->
                out.putIfAbsent(x.optInt("id"), Hit(x.optInt("id"), x.str("name"), x.str("original_name"), x.str("first_air_date").take(4).orNullIfBlank(), x.str("poster_path").orNullIfBlank()?.let { IMG + "w342" + it }))
            }
        }
        val l = out.values.sortedBy { it.year ?: "9999" }
        DiskKv.write(f, JSONObject().put("at", System.currentTimeMillis()).put("h", hitsJson(l)).toString())
        l
    }
    /** 3.0.2.3: the films of one studio (Marvel Studios = 420) in release order */
    suspend fun companyMovies(id: Int): List<Hit> = list("/discover/movie", "language=en-US&sort_by=primary_release_date.asc&with_companies=$id&vote_count.gte=200", 4, tv = false)  // i18n-ignore
    private fun hitsJson(l: List<Hit>) = JSONArray().also { a -> l.forEach { a.put(JSONObject().put("id", it.id).put("t", it.title).put("o", it.original).put("y", it.year ?: "").put("p", it.poster ?: "")) } }
    private fun hitsOf(a: JSONArray) = (0 until a.length()).map { val x = a.getJSONObject(it); Hit(x.optInt("id"), x.str("t"), x.str("o"), x.str("y").orNullIfBlank(), x.str("p").orNullIfBlank()) }

    /** the network's own logo from TMDB (kept on the box); null when TMDB has none — then only the name is shown */
    suspend fun networkLogo(ids: String): String? = withContext(Dispatchers.IO) {
        val id = ids.substringBefore("%7C").substringBefore("|")
        val k = "netlogo_$id"
        val saved = Prefs.str(k, "")
        if (saved.isNotBlank()) return@withContext saved   // a failed try is not kept: it is asked again next time
        if (!enabled()) return@withContext null
        try {
            val lp = get("/network/$id", "").optString("logo_path", "")
            val u = if (lp.isNotBlank() && lp != "null") IMG + "w300" + lp else ""
            if (u.isNotBlank()) Prefs.put(k, u); u.ifBlank { null }
        } catch (_: Exception) { null }
    }
    /** the service's app logo from TMDB watch providers (always there for the big services); only a found logo is kept */
    suspend fun providerLogo(ids: String): String? = withContext(Dispatchers.IO) {
        val id = ids.substringBefore("%7C").substringBefore("|").toIntOrNull() ?: return@withContext null
        val k = "provlogo_$id"
        Prefs.str(k, "").ifBlank { null }?.let { return@withContext it }
        if (!enabled()) return@withContext null
        // 3.0.2.4: the US series list missed Paramount+, SkyShowtime and WOW — the series and film lists of every region
        // (no region = all of them), then the German ones, are asked until the service is found
        for ((path, q) in listOf(PV_TV to "", PV_MOVIE to "", PV_MOVIE to RG_DE, PV_TV to RG_US)) {
            val u = try {
                val a = get(path, q).optJSONArray("results") ?: continue
                var f: String? = null
                for (i in 0 until a.length()) { val x = a.getJSONObject(i); if (x.optInt("provider_id") == id) { val lp = x.optString("logo_path", ""); if (lp.isNotBlank() && lp != "null") f = IMG + "w300" + lp; break } }
                f
            } catch (_: Exception) { null }
            if (u != null) { Prefs.put(k, u); return@withContext u }
        }
        null
    }
    /** films like this one */
    suspend fun similar(rawTitle: String): List<Hit> {
        val m = find(rawTitle, tv = false) ?: return emptyList()
        if (m.tmdbId <= 0) return emptyList()
        return list("/movie/${m.tmdbId}/recommendations", "language=en-US", 2, tv = false).ifEmpty { list("/movie/${m.tmdbId}/similar", "language=en-US", 1, tv = false) }
    }

    /** test the key; returns null when OK */
    suspend fun test(): String? = withContext(Dispatchers.IO) {
        try { get("/configuration", ""); null } catch (e: Exception) { e.message ?: "Greška" }
    }

    suspend fun find(rawTitle: String, tv: Boolean): Meta? = withContext(Dispatchers.IO) {
        if (!enabled()) return@withContext null
        val ck = "${if (tv) "tv" else "mv"}|$rawTitle|${metaLanguage()}"
        cache[ck]?.let { return@withContext it }
        val (title, year) = cleanTitle(rawTitle)
        val lang = metaLanguage()
        val kind = if (tv) "tv" else "movie"
        var q = "query=${Net.enc(title)}&language=$lang"
        if (year != null) q += if (tv) "&first_air_date_year=$year" else "&year=$year"
        var results = get("/search/$kind", q).optJSONArray("results")
        if ((results == null || results.length() == 0) && year != null) results = get("/search/$kind", "query=${Net.enc(title)}&language=$lang").optJSONArray("results")
        val first = results?.optJSONObject(0) ?: return@withContext null
        val id = first.optInt("id")
        val d = get("/$kind/$id", "language=$lang&append_to_response=credits,videos,external_ids,watch/providers")
        var overview = d.str("overview").orNullIfBlank()
        var overviewLang: String? = lang
        if (overview == null && lang != "en") {
            overview = try { get("/$kind/$id", "language=en-US").str("overview").orNullIfBlank() } catch (e: Exception) { null }
            overviewLang = "en"
        }
        val people = ArrayList<Person>()
        d.optJSONObject("credits")?.let { cr ->
            val crew = cr.optJSONArray("crew") ?: JSONArray()
            for (i in 0 until crew.length()) {
                val p = crew.getJSONObject(i)
                if (p.str("job") == "Director" || (tv && p.str("job") == "Creator")) {
                    people.add(Person(p.str("name"), "Režija", p.str("profile_path").orNullIfBlank()?.let { IMG + "w185" + it })); break
                }
            }
            if (tv) d.optJSONArray("created_by")?.optJSONObject(0)?.let {
                if (people.isEmpty()) people.add(Person(it.str("name"), "Autor", it.str("profile_path").orNullIfBlank()?.let { p -> IMG + "w185" + p }))
            }
            val cast = cr.optJSONArray("cast") ?: JSONArray()
            for (i in 0 until minOf(cast.length(), 10)) {
                val p = cast.getJSONObject(i)
                people.add(Person(p.str("name"), p.str("character"), p.str("profile_path").orNullIfBlank()?.let { IMG + "w185" + it }))
            }
        }
        var trailer: String? = null
        d.optJSONObject("videos")?.optJSONArray("results")?.let { v ->
            for (i in 0 until v.length()) { val x = v.getJSONObject(i); if (x.str("site") == "YouTube" && x.str("type") == "Trailer") { trailer = x.str("key"); break } }
        }
        val imdbId = d.optJSONObject("external_ids")?.str("imdb_id")?.orNullIfBlank() ?: d.str("imdb_id").orNullIfBlank()
        val genres = d.optJSONArray("genres")?.let { g -> (0 until g.length()).joinToString(", ") { g.getJSONObject(it).str("name") } }?.orNullIfBlank()
        val runtime = if (tv) d.optJSONArray("episode_run_time")?.optInt(0)?.takeIf { it > 0 }?.let { "$it min/ep" }
                      else d.optInt("runtime").takeIf { it > 0 }?.let { "${it / 60}h ${it % 60}m" }
        // who made it: the TV network for a series, the studio for a film
        // where it streams: the network for a series; for a film the subscription service in this country, else a studio only when it is a streaming brand
        // where it streams in this country (subscription) first – for films and series alike; then the network or studio
        val res = d.optJSONObject("watch/providers")?.optJSONObject("results")
        val cc = java.util.Locale.getDefault().country.ifBlank { "DE" }
        val flat = (res?.optJSONObject(cc) ?: res?.optJSONObject("DE") ?: res?.optJSONObject("US"))?.optJSONArray("flatrate")
        val fromFlat = flat?.let { f -> (0 until f.length()).firstNotNullOfOrNull { Platforms.norm(f.getJSONObject(it).str("provider_name")) } }
        val studio = fromFlat ?: if (tv) (d.optJSONArray("networks")?.let { nw -> (0 until nw.length()).firstNotNullOfOrNull { Platforms.norm(nw.getJSONObject(it).str("name")) } }
                ?: d.optJSONArray("production_companies")?.let { pc -> (0 until pc.length()).firstNotNullOfOrNull { Platforms.norm(pc.getJSONObject(it).str("name")) } }
                ?: d.optJSONArray("networks")?.optJSONObject(0)?.str("name")?.orNullIfBlank())
            else d.optJSONArray("production_companies")?.let { pc -> (0 until pc.length()).firstNotNullOfOrNull { Platforms.norm(pc.getJSONObject(it).str("name")) } }
        val rtMin = if (tv) d.optJSONArray("episode_run_time")?.optInt(0) ?: 0 else d.optInt("runtime")
        val m = Meta(
            studio = studio, tmdbId = id, runtimeMin = rtMin,
            title = d.str(if (tv) "name" else "title").ifBlank { title },
            overview = overview, overviewLang = overviewLang,
            poster = d.str("poster_path").orNullIfBlank()?.let { IMG + "w780" + it },
            backdrop = d.str("backdrop_path").orNullIfBlank()?.let { IMG + "w1280" + it },
            year = d.str(if (tv) "first_air_date" else "release_date").take(4).orNullIfBlank(),
            runtime = runtime, genres = genres,
            tmdbRating = d.optDouble("vote_average").takeIf { !it.isNaN() && it > 0 },
            imdbRating = imdbId?.let { omdb(it) }, imdbId = imdbId, trailerKey = trailer, people = people,
        )
        cache[ck] = m
        m
    }

    private val seasonCache = HashMap<String, List<TmdbEp>>()

    /** All episodes of one season with their air dates; empty without a key or when nothing is found. */
    suspend fun season(tvId: Int, n: Int): List<TmdbEp> = withContext(Dispatchers.IO) {
        if (!enabled() || tvId <= 0) return@withContext emptyList()
        val ck = "$tvId|$n|${metaLanguage()}"
        seasonCache[ck]?.let { return@withContext it }
        val out = try {
            val a = get("/tv/$tvId/season/$n", "language=${metaLanguage()}").optJSONArray("episodes") ?: JSONArray()
            (0 until a.length()).map { i ->
                val e = a.getJSONObject(i)
                TmdbEp(n, e.optInt("episode_number"), e.str("name"), e.str("overview").orNullIfBlank(), e.str("air_date").orNullIfBlank(),
                    e.str("still_path").orNullIfBlank()?.let { IMG + "w780" + it }, e.optInt("runtime"),
                    e.optJSONArray("guest_stars")?.let { g -> (0 until minOf(3, g.length())).mapNotNull { k -> g.optJSONObject(k)?.str("name")?.ifBlank { null } } } ?: emptyList(),
                    e.optDouble("vote_average", 0.0))
            }
        } catch (e: Exception) { emptyList() }
        seasonCache[ck] = out
        out
    }

    /** Season numbers TMDB knows for a series (without the "specials" season 0). */
    suspend fun seasons(tvId: Int): List<Int> = withContext(Dispatchers.IO) {
        if (!enabled() || tvId <= 0) return@withContext emptyList()
        try {
            val a = get("/tv/$tvId", "language=${metaLanguage()}").optJSONArray("seasons") ?: JSONArray()
            (0 until a.length()).map { a.getJSONObject(it).optInt("season_number") }.filter { it > 0 }
        } catch (e: Exception) { emptyList() }
    }

    private fun omdb(imdbId: String): String? {
        val key = Prefs.omdbKey
        if (key.isBlank()) return null
        return try {
            JSONObject(Http.request("https://www.omdbapi.com/?apikey=${Net.enc(key)}&i=${Net.enc(imdbId)}")).str("imdbRating")
                .takeIf { it.isNotBlank() && it != "N/A" }
        } catch (e: Exception) { null }
    }
}

data class SubResult(val provider: String, val lang: String, val release: String, val downloads: Int, val ref: String)

/** Online subtitles. Without any key: Podnapisi.net and OpenSubtitles.org. With old keys also OpenSubtitles.com and SubDL. */
object Subs {
    private var osToken: String? = null

    fun providers(): List<String> = buildList {
        add("Podnapisi"); add("OpenSubtitles.org")
        if (Prefs.osKey.isNotBlank()) add("OpenSubtitles")
        if (Prefs.subdlKey.isNotBlank()) add("SubDL")
    }

    /** 2-letter code to the 3-letter one OpenSubtitles.org uses */
    private val OS3 = mapOf("bs" to "bos", "hr" to "hrv", "sr" to "scc", "en" to "eng", "de" to "ger", "tr" to "tur", "it" to "ita",
        "bg" to "bul", "ro" to "rum", "ar" to "ara", "fr" to "fre", "es" to "spa", "sl" to "slv", "mk" to "mac", "ru" to "rus")

    /** the Podnapisi address that answered last (some networks resolve only one of them) */
    @Volatile private var podHost = "https://www.podnapisi.net"

    private fun legacyOs(title: String, year: String?, season: Int?, episode: Int?): List<SubResult> {
        // the server takes one language per request
        val out = ArrayList<SubResult>()
        var err: Exception? = null; var ok = false
        for (l3 in langs().mapNotNull { OS3[it] }.ifEmpty { listOf("eng") }.distinct().take(4)) {
            try { out += legacyOsOne(title, year, season, episode, l3); ok = true } catch (e: Exception) { err = e }
        }
        if (!ok) err?.let { throw it }
        return out
    }

    private fun legacyOsOne(title: String, year: String?, season: Int?, episode: Int?, l3: String): List<SubResult> {
        val parts = ArrayList<String>()
        if (episode != null) parts += "episode-$episode"
        parts += "query-" + Net.enc(title.lowercase()).replace("+", "%20")
        if (season != null) parts += "season-$season"
        parts += "sublanguageid-$l3"
        val text = Http.request("https://rest.opensubtitles.org/search/" + parts.joinToString("/"),
            mapOf("X-User-Agent" to "TemporaryUserAgent", "User-Agent" to "TemporaryUserAgent"))
        val a = org.json.JSONArray(text)
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            if (year != null && season == null && o.str("MovieYear").isNotBlank() && o.str("MovieYear") != year) return@mapNotNull null
            SubResult("OpenSubtitles.org", o.str("ISO639").ifBlank { o.str("SubLanguageID").take(2) }.lowercase(),
                o.str("MovieReleaseName").ifBlank { o.str("SubFileName") }, o.str("SubDownloadsCnt").toIntOrNull() ?: 0, o.str("SubDownloadLink"))
        }
    }

    /** 3.0.2.2 (report 14:17: 18 DNS failures in 11 min): when no Podnapisi address resolves on this network, it is skipped for 30 min */
    @Volatile private var podDeadUntil = 0L

    private fun podnapisi(title: String, year: String?, season: Int?, episode: Int?, page: Int = 1): List<SubResult> {
        val out = ArrayList<SubResult>()
        if (System.currentTimeMillis() < podDeadUntil) return out
        var lastError: Exception? = null; var answered = false
        fun ask(q: String): org.json.JSONArray? {
            if (System.currentTimeMillis() < podDeadUntil) return null
            var dns = 0; val hosts = listOf(podHost, "https://podnapisi.net", "https://www.podnapisi.net").distinct()
            for (host in hosts) {
                try {
                    val o = JSONObject(Http.request("$host/subtitles/search/advanced?$q", BROWSER))
                    answered = true; podHost = host; return o.optJSONArray("data")
                } catch (e: Exception) { lastError = e; if (e is java.net.UnknownHostException || e.cause is java.net.UnknownHostException) dns++ }
            }
            if (dns == hosts.size) podDeadUntil = System.currentTimeMillis() + 30 * 60_000L
            return null
        }
        for (lang in langs().ifEmpty { listOf("en") }.take(4)) {
            var q = "keywords=${Net.enc(title)}&language=$lang" + (if (page > 1) "&page=$page" else "")
            if (season != null) q += "&seasons=$season"
            if (episode != null) q += "&episodes=$episode"
            // with the year first; when that finds nothing, again without the year and type
            val data = (if (year != null && season == null) ask("$q&year=$year")?.takeIf { it.length() > 0 } else null) ?: ask(q) ?: continue
            for (i in 0 until data.length()) {
                val s = data.optJSONObject(i) ?: continue
                val rel = s.optJSONArray("releases")?.let { r -> (0 until r.length()).joinToString(" ") { r.optString(it) } }?.ifBlank { null }
                    ?: s.optJSONObject("movie")?.str("title") ?: title
                val dl = s.optJSONObject("stats")?.optInt("downloads") ?: s.optInt("downloads")
                out += SubResult("Podnapisi", s.str("language").take(2).lowercase().ifBlank { lang }, rel, dl, s.str("id"))
            }
        }
        if (!answered) lastError?.let { throw it }
        return out
    }

    /** how well a subtitle's release name fits the file you play (more shared words = better) */
    private fun fit(release: String, wanted: String): Int {
        fun words(s: String) = s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }.toSet()
        val a = words(release); val b = words(wanted)
        return a.intersect(b).size
    }

    private fun langs() = Prefs.subLangs.split(',').map { it.trim().lowercase() }.filter { it.length == 2 }

    suspend fun search(rawTitle: String, season: Int? = null, episode: Int? = null): List<SubResult> = withContext(Dispatchers.IO) {
        // by the film's real name and year (TMDB), not by the provider's file name; the cleaned name only when TMDB does not know it
        val (t0, y0) = cleanTitle(rawTitle)
        val known = try { Tmdb.find(rawTitle, tv = season != null) } catch (e: Exception) { null }
        val title = known?.title?.ifBlank { null } ?: t0
        val year = known?.year?.take(4)?.takeIf { it.length == 4 } ?: y0
        val out = ArrayList<SubResult>()
        val errors = ArrayList<String>()
        try { out += podnapisi(title, year, season, episode) } catch (e: Exception) { errors += "Podnapisi: ${e.message}" }
        try { out += legacyOs(title, year, season, episode) } catch (e: Exception) { errors += "OpenSubtitles.org: ${e.message}" }
        if (Prefs.osKey.isNotBlank()) try { out += openSubs(title, year, season, episode) } catch (e: Exception) { errors += "OpenSubtitles: ${e.message}" }
        if (Prefs.subdlKey.isNotBlank()) try { out += subdl(title, year, season, episode) } catch (e: Exception) { errors += "SubDL: ${e.message}" }
        // nothing found and a source failed: say why, instead of "no subtitles"
        if (out.isEmpty() && errors.isNotEmpty()) throw IOException(errors.joinToString("\n"))
        val order = langs()
        // your languages first; inside a language the release that fits the file best, then the most downloaded
        out.distinctBy { it.provider + it.ref }
            .sortedWith(compareBy({ order.indexOf(it.lang).let { i -> if (i < 0) 99 else i } }, { -fit(it.release, rawTitle) }, { -it.downloads }))
    }

    /** owner 30.11. (MORE): the next page of the sources that page (Podnapisi; OpenSubtitles.com with a key) */
    suspend fun searchPage(rawTitle: String, season: Int?, episode: Int?, page: Int): List<SubResult> = withContext(Dispatchers.IO) {
        val (t0, y0) = cleanTitle(rawTitle)
        val known = try { Tmdb.find(rawTitle, tv = season != null) } catch (e: Exception) { null }
        val title = known?.title?.ifBlank { null } ?: t0
        val year = known?.year?.take(4)?.takeIf { it.length == 4 } ?: y0
        val out = ArrayList<SubResult>()
        try { out += podnapisi(title, year, season, episode, page) } catch (_: Exception) {}
        if (Prefs.osKey.isNotBlank()) try { out += openSubs(title, year, season, episode, page) } catch (_: Exception) {}
        out
    }

    private fun osHeaders(): Map<String, String> = buildMap {
        put("Api-Key", Prefs.osKey)
        osToken?.let { put("Authorization", "Bearer $it") }
    }

    private fun openSubs(title: String, year: String?, season: Int?, episode: Int?, page: Int = 1): List<SubResult> {
        var q = "query=${Net.enc(title.lowercase())}&languages=${langs().joinToString(",")}" + (if (page > 1) "&page=$page" else "")
        if (season != null) q += "&season_number=$season"
        if (episode != null) q += "&episode_number=$episode"
        if (year != null && season == null) q += "&year=$year"
        val data = JSONObject(Http.request("https://api.opensubtitles.com/api/v1/subtitles?$q", osHeaders())).optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).mapNotNull { i ->
            val a = data.getJSONObject(i).optJSONObject("attributes") ?: return@mapNotNull null
            val file = a.optJSONArray("files")?.optJSONObject(0) ?: return@mapNotNull null
            SubResult("OpenSubtitles", a.str("language").take(2).lowercase(), a.str("release").ifBlank { file.str("file_name") },
                a.optInt("download_count"), file.optLong("file_id").toString())
        }
    }

    private fun subdl(title: String, year: String?, season: Int?, episode: Int?): List<SubResult> {
        var q = "api_key=${Net.enc(Prefs.subdlKey)}&film_name=${Net.enc(title)}&languages=${langs().joinToString(",") { it.uppercase() }}&subs_per_page=30"  // i18n-ignore
        if (season != null) q += "&type=tv&season_number=$season" else q += "&type=movie"
        if (episode != null) q += "&episode_number=$episode"
        if (year != null && season == null) q += "&year=$year"
        val o = JSONObject(Http.request("https://api.subdl.com/api/v1/subtitles?$q"))
        val a = o.optJSONArray("subtitles") ?: return emptyList()
        return (0 until a.length()).map { i ->
            val s = a.getJSONObject(i)
            val lang = s.str("language").ifBlank { s.str("lang") }.take(2).lowercase()
            // SubDL does not give a download count: unknown (-1), ranked after the known ones, never shown as "0"
            SubResult("SubDL", lang, s.str("release_name").ifBlank { s.str("name") }, -1, s.str("url"))
        }
    }

    /** downloads the subtitle and returns a UTF-8 .srt file in the cache */
    suspend fun download(ctx: Context, r: SubResult): File = withContext(Dispatchers.IO) {
        // 3.0.0.7 Diagnostics II: how long the chosen subtitle took and whether it worked (provider name only, never the text or the link)
        val t0 = android.os.SystemClock.elapsedRealtime()
        try { downloadInner(ctx, r).also { DiagII.subtitleLoad(r.provider, android.os.SystemClock.elapsedRealtime() - t0, null) } }
        catch (e: Throwable) { DiagII.subtitleLoad(r.provider, android.os.SystemClock.elapsedRealtime() - t0, e); throw e }
    }
    private fun downloadInner(ctx: Context, r: SubResult): File {
        val bytes = when (r.provider) {
            "OpenSubtitles" -> {
                if (osToken == null && Prefs.osUser.isNotBlank()) {
                    osToken = try {
                        JSONObject(Http.request("https://api.opensubtitles.com/api/v1/login", mapOf("Api-Key" to Prefs.osKey),
                            JSONObject().put("username", Prefs.osUser).put("password", Prefs.osPass).toString())).str("token").orNullIfBlank()
                    } catch (e: Exception) { null }
                }
                val d = JSONObject(Http.request("https://api.opensubtitles.com/api/v1/download", osHeaders(),
                    JSONObject().put("file_id", r.ref.toLong()).toString()))
                val link = d.str("link").orNullIfBlank() ?: throw IOException(d.str("message").ifBlank { "Dnevni limit preuzimanja je potrošen" })
                Http.bytes(link)
            }
            "OpenSubtitles.org" -> {
                val gz = Http.bytes(r.ref, ua = "TemporaryUserAgent")
                try { java.util.zip.GZIPInputStream(ByteArrayInputStream(gz)).use { it.readBytes() } } catch (e: Exception) { gz }
            }
            "Podnapisi" -> {
                val zip = Http.bytes("$podHost/subtitles/${r.ref}/download", ua = BROWSER["User-Agent"])
                unzipFirstSrt(zip) ?: throw IOException("U arhivi nema .srt titla")
            }
            else -> {
                val zip = Http.bytes("https://dl.subdl.com" + r.ref)
                unzipFirstSrt(zip) ?: throw IOException("U arhivi nema .srt titla")
            }
        }
        return saveSrt(ctx, bytes, r.lang)
    }

    suspend fun fromUrl(ctx: Context, url: String): File = withContext(Dispatchers.IO) {
        val b = Http.bytes(url.trim())
        saveSrt(ctx, if (url.lowercase().endsWith(".zip")) unzipFirstSrt(b) ?: throw IOException("U arhivi nema .srt") else b, "xx")
    }

    fun fromBytes(ctx: Context, b: ByteArray): File = saveSrt(ctx, b, "xx")

    private fun unzipFirstSrt(zip: ByteArray): ByteArray? {
        ZipInputStream(ByteArrayInputStream(zip)).use { z ->
            while (true) {
                val e = z.nextEntry ?: return null
                if (!e.isDirectory && e.name.lowercase().endsWith(".srt")) return z.readBytes()
            }
        }
    }

    /** Balkan subtitles are often Windows-1250: convert to UTF-8 so č, ć, š, ž, đ show correctly. */
    private fun saveSrt(ctx: Context, b: ByteArray, lang: String): File {
        val text = try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString()
        } catch (e: CharacterCodingException) {
            DiagCollect.inc("subtitle files not valid UTF-8 (read as Windows-1250)")
            String(b, Charset.forName("windows-1250"))
        }
        val dir = File(ctx.cacheDir, "subs").apply { mkdirs() }
        val f = File(dir, "sub_${System.currentTimeMillis()}_$lang.srt")
        f.writeText(text.removePrefix("﻿"), Charsets.UTF_8)
        return f
    }

    fun langName(code: String) = when (code) {
        "bs" -> "Bosanski"; "hr" -> "Hrvatski"; "sr" -> "Srpski"; "en" -> "Engleski"; "de" -> "Njemački"
        "sl" -> "Slovenski"; "mk" -> "Makedonski"; "tr" -> "Turski"; "it" -> "Italijanski"; "ro" -> "Rumunski"
        "bg" -> "Bugarski"; "ar" -> "Arapski"; "fr" -> "Francuski"; "es" -> "Španski"; "ru" -> "Ruski"
        else -> code.uppercase()
    }
}

/**
 * Translates movie and series texts (plot, genres) into the description language, without any key.
 * The provider usually sends English; the result is kept in memory and on disk.
 */
object AutoTranslate {
    private val mem = java.util.concurrent.ConcurrentHashMap<String, String>()
    var dir: java.io.File? = null
    private val file get() = dir?.let { java.io.File(it, "translations.json") }
    @Volatile private var loaded = false

    val on get() = Prefs.bool("auto_translate", true)

    private fun load() {
        if (loaded) return
        loaded = true
        try { file?.takeIf { it.exists() }?.let { val o = JSONObject(it.readText()); o.keys().forEach { k -> mem[k] = o.getString(k) } } } catch (_: Exception) {}
    }
    private fun save() {
        try {
            val keys = mem.keys.toList().takeLast(800)
            val o = JSONObject(); keys.forEach { o.put(it, mem[it]) }
            file?.writeText(o.toString())
        } catch (_: Exception) {}
    }

    suspend fun text(s: String?, to: String = metaLanguage()): String? = withContext(Dispatchers.IO) {
        if (s.isNullOrBlank() || !on) return@withContext s
        load()
        val tl = to.substringBefore('-').lowercase()
        val key = tl + "|" + s.hashCode() + "|" + s.length
        mem[key]?.let { return@withContext it }
        try {
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$tl&dt=t&q=" + Net.enc(s.take(4500))  // i18n-ignore
            val a = org.json.JSONArray(Http.request(url))
            val src = a.optString(2)
            val out = if (src == tl) s else {
                val parts = a.optJSONArray(0) ?: return@withContext s
                (0 until parts.length()).joinToString("") { parts.optJSONArray(it)?.optString(0) ?: "" }.trim().ifBlank { s }
            }
            mem[key] = out; save(); out
        } catch (e: Exception) { s }
    }
}

/** shows [s] at once and swaps in the translation when it arrives */
@androidx.compose.runtime.Composable
fun translated(s: String?): String? {
    val lang = metaLanguage()
    return androidx.compose.runtime.produceState(s, s, lang) { value = AutoTranslate.text(s, lang) }.value
}


/** Streaming brands: names as they show up in TMDB and provider category names, mapped to one short label. */
object Platforms {
    private val brands = listOf(  // i18n-ignore
        "netflix" to "Netflix", "hbo max" to "HBO Max", "max" to "Max", "hbo" to "HBO", "disney" to "Disney+", "amazon" to "Prime Video",
        "prime video" to "Prime Video", "apple tv" to "Apple TV+", "hulu" to "Hulu", "paramount" to "Paramount+", "peacock" to "Peacock",
        "amc" to "AMC", "showtime" to "Showtime", "starz" to "Starz", "skyshowtime" to "SkyShowtime", "sky" to "Sky", "crunchyroll" to "Crunchyroll",
        "fx" to "FX", "bbc" to "BBC", "itv" to "ITV", "channel 4" to "Channel 4", "zdf" to "ZDF", "ard" to "ARD", "rtl" to "RTL+", "joyn" to "Joyn",
        "canal+" to "Canal+", "the cw" to "The CW", "nbc" to "NBC", "cbs" to "CBS", "abc" to "ABC", "fox" to "FOX", "wow" to "WOW", "magenta" to "MagentaTV",
    )
    /** A known brand in [name] (whole words), or null. */
    fun norm(name: String?): String? {
        val n = " " + (name ?: return null).lowercase().replace(Regex("[^a-z0-9+ ]"), " ") + " "
        return brands.firstOrNull { (k, _) -> n.contains(" $k ") || (k.endsWith("+") && n.contains(" $k")) }?.second
    }
    fun color(label: String): Long = when (label) {
        "Netflix" -> 0xFFE50914; "HBO", "HBO Max", "Max" -> 0xFF5B2BE0; "Disney+" -> 0xFF113CCF; "Prime Video" -> 0xFF00A8E1
        "Apple TV+" -> 0xFF1C1C1E; "Hulu" -> 0xFF1CE783; "Paramount+" -> 0xFF0064FF; "AMC" -> 0xFF2A2A2A; else -> 0xFF3A3F4B
    }
}

/**
 * Descriptions without any key, when neither the provider nor TMDB has one:
 * TVmaze for series and episodes, Wikipedia for films (and series TVmaze doesn't know). Kept in memory.
 */
object FreeMeta {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val NONE = "\u0000"
    private fun strip(html: String) = html.replace(Regex("<[^>]+>"), "").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").trim()
    private fun words(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").split(' ').filter { it.length > 2 }.toSet()
    /** the found name must really be this title (most of its words) */
    /** a title reduced to letters and digits, for comparing names between sources */
    fun key(t: String): String = java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9]+"), "")

    /** 3.0.2.3: the poster from Cinemeta (no key) when TMDB has no key or no poster; only for the same name (and year, if known) */
    fun cinemetaPoster(title: String, year: String?, series: Boolean): String? {
        val kind = if (series) "series" else "movie"  // i18n-ignore
        val a = JSONObject(Http.request("https://v3-cinemeta.strem.io/catalog/$kind/top/search=" + Net.enc(title) + ".json")).optJSONArray("metas") ?: return null  // i18n-ignore
        val want = key(title); val y = year?.toIntOrNull()
        val hits = (0 until minOf(a.length(), 8)).mapNotNull { a.optJSONObject(it) }
            .filter { key(it.str("name")) == want && it.str("poster").startsWith("https://") }
            .filter { h -> y == null || (yearOf(h.str("releaseInfo"))?.let { kotlin.math.abs(it - y) <= (if (series) 2 else 1) } ?: true) }
        return hits.firstOrNull()?.str("poster")
    }

    private fun same(a: String, b: String): Boolean { val wa = words(a); val wb = words(b); return wa.isNotEmpty() && wa.count { it in wb } * 3 >= wa.size * 2 }

    private suspend fun memo(key: String, f: () -> String?): String? = withContext(Dispatchers.IO) {
        cache[key]?.let { return@withContext it.takeIf { v -> v != NONE } }
        val v = try { f() } catch (e: Exception) { return@withContext null }
        cache[key] = v ?: NONE; v
    }

    private fun tvmazeShow(title: String): JSONObject? {
        val o = JSONObject(Http.request("https://api.tvmaze.com/singlesearch/shows?q=" + Net.enc(title)))  // i18n-ignore
        return o.takeIf { same(title, it.str("name")) }
    }

    private fun wiki(title: String, year: String?, kind: String): String? {
        for (lang in listOf("en")) {
            val q = Net.enc("$title ${year ?: ""} $kind".trim())
            val s = JSONObject(Http.request("https://$lang.wikipedia.org/w/api.php?action=query&list=search&format=json&srlimit=3&srsearch=$q"))  // i18n-ignore
            val hits = s.optJSONObject("query")?.optJSONArray("search") ?: continue
            for (i in 0 until hits.length()) {
                val page = hits.optJSONObject(i)?.str("title") ?: continue
                if (!same(title, page)) continue
                val sum = JSONObject(Http.request("https://$lang.wikipedia.org/api/rest_v1/page/summary/" + Net.enc(page.replace(' ', '_'))))  // i18n-ignore
                if (sum.str("type") == "disambiguation") continue
                sum.str("extract").takeIf { it.length > 40 }?.let { return it }
            }
        }
        return null
    }

    /** what the free sources give for a film or series */
    data class Free(val plot: String?, val cast: String?, val director: String?, val genre: String?, val year: String?, val runtime: String?)
    private val freeCache = java.util.concurrent.ConcurrentHashMap<String, Free>()

    /** surnames of a "A B, C D" list, lower case (to compare cast/director between sources) */
    private fun names(s: String?): Set<String> = s?.split(',', ';')?.mapNotNull { it.trim().split(' ').lastOrNull()?.lowercase()?.takeIf { n -> n.length > 2 } }?.toSet() ?: emptySet()
    private fun yearOf(s: String?) = s?.let { Regex("(19|20)\\d{2}").find(it)?.value?.toIntOrNull() }

    /**
     * Cinemeta (Stremio's open film/series catalog, IMDb data, no key): search by name, then the full card (story, cast, director).
     * Several titles with the same name (e.g. a 2025 thriller and a 2026 documentary "Tuner"): the year and the cast the
     * provider gives decide; when it cannot be told which one it is, nothing is shown rather than another film's story.
     */
    private fun cinemeta(title: String, year: String?, kind: String, cast: String? = null, director: String? = null): Free? {
        val base = "https://v3-cinemeta.strem.io"  // i18n-ignore
        val a = JSONObject(Http.request("$base/catalog/$kind/top/search=" + Net.enc(title) + ".json")).optJSONArray("metas") ?: return null  // i18n-ignore
        var hits = (0 until minOf(a.length(), 8)).mapNotNull { a.optJSONObject(it) }.filter { same(title, it.str("name")) }
        if (hits.isEmpty()) return null
        val y = year?.toIntOrNull()
        if (y != null) {
            // the year must fit (a series' year is its first season, so a little more room there)
            val near = hits.filter { h -> yearOf(h.str("releaseInfo"))?.let { kotlin.math.abs(it - y) <= (if (kind == "series") 2 else 1) } ?: false }
            if (near.isEmpty()) return null
            hits = near.sortedBy { h -> kotlin.math.abs((yearOf(h.str("releaseInfo")) ?: 0) - y) }
        }
        fun full(h: JSONObject): JSONObject {
            val id = h.str("imdb_id").ifBlank { h.str("id") }
            return if (id.isBlank()) h else try { JSONObject(Http.request("$base/meta/$kind/$id.json")).optJSONObject("meta") ?: h } catch (e: Exception) { h }  // i18n-ignore
        }
        fun list(m: JSONObject, k: String, n: Int) = m.optJSONArray(k)?.let { x -> (0 until x.length()).map { x.optString(it) }.filter { it.isNotBlank() }.take(n).joinToString(", ") }?.ifBlank { null }
        val want = names(cast) + names(director)
        val m: JSONObject = if (want.isNotEmpty()) {
            // the provider knows the cast: the card whose cast or director matches
            hits.take(3).map { full(it) }.firstOrNull { m -> (names(list(m, "cast", 12)) + names(list(m, "director", 3))).any { it in want } } ?: run {
                // nobody matches: only trust a single, year-checked candidate
                if (hits.size == 1 && y != null) full(hits[0]) else return null
            }
        } else {
            val exact = hits.filter { it.str("name").equals(title, true) }
            val years = exact.mapNotNull { yearOf(it.str("releaseInfo")) }.toSet()
            // same name, different years, nothing to tell them apart: better no story than a wrong one
            if (y == null && years.size > 1) return null
            full(hits[0])
        }
        return Free(
            plot = m.str("description").takeIf { it.length > 40 },
            cast = list(m, "cast", 6), director = list(m, "director", 2), genre = list(m, "genres", 3) ?: list(m, "genre", 3),
            year = m.str("releaseInfo").ifBlank { m.str("year") }.take(4).ifBlank { null },
            runtime = m.str("runtime").ifBlank { null },
        )
    }
    private fun <T> safe(f: () -> T?): T? = try { f() } catch (e: Exception) { null }
    /** the first [n] sentences */
    private fun sentences(t: String, n: Int) = Regex("(?<=[.!?])\\s+").split(t.trim()).take(n).joinToString(" ")

    /** a Wikipedia text belongs to the same film: it names its year (±1) or its director */
    private fun fits(text: String, year: String?, director: String?): Boolean {
        val y = year?.toIntOrNull()
        val ys = Regex("\\b(19|20)\\d{2}\\b").findAll(text.take(300)).mapNotNull { it.value.toIntOrNull() }.toList()
        val byYear = y != null && ys.any { kotlin.math.abs(it - y) <= 1 }
        val byDir = names(director).any { text.lowercase().contains(it) }
        if (y != null && ys.isNotEmpty() && !byYear && !byDir) return false
        return byYear || byDir
    }

    /** story (Cinemeta, a couple of sentences more from Wikipedia when short), cast, director, genre.
     *  [year], [cast], [director] from the provider, when it has them, to pick the right one of several films with that name */
    suspend fun movieFull(raw: String, year: String? = null, cast: String? = null, director: String? = null): Free? = withContext(Dispatchers.IO) {
        val (t, y0) = cleanTitle(raw); val y = y0 ?: year?.take(4)?.takeIf { it.length == 4 }
        val k = "M|$t|$y|${names(cast).sorted().take(3)}"
        freeCache[k]?.let { return@withContext it }
        val c = safe { cinemeta(t, y, "movie", cast, director) }
        val yy = c?.year ?: y; val dd = c?.director ?: director
        val w = if ((c?.plot?.length ?: 0) < 320 && (yy != null || dd != null)) safe { wiki(t, yy, "film") }?.takeIf { fits(it, yy, dd) } else null  // i18n-ignore
        val plot = listOfNotNull(c?.plot, w?.let { sentences(it, if (c?.plot == null) 5 else 2) }).joinToString(" ").ifBlank { null }
        val out = (c ?: Free(null, null, null, null, null, null)).copy(plot = plot)
        if (plot != null || out.cast != null) freeCache[k] = out
        out.takeIf { plot != null || it.cast != null }
    }
    suspend fun movie(raw: String): String? = movieFull(raw)?.plot
    suspend fun seriesFull(raw: String): Free? = withContext(Dispatchers.IO) {
        val (t, y) = cleanTitle(raw); val k = "S|$t"
        freeCache[k]?.let { return@withContext it }
        val c = safe { cinemeta(t, y, "series") }
        // TVmaze only when it is the same show (its first year fits the one Cinemeta found)
        val tv = if ((c?.plot?.length ?: 0) < 200) safe { tvmazeShow(t)?.takeIf { o ->
            val cy = (c?.year ?: y)?.toIntOrNull(); val ty = yearOf(o.str("premiered"))
            cy == null || ty == null || kotlin.math.abs(cy - ty) <= 1
        }?.str("summary")?.let(::strip)?.ifBlank { null } } else null
        val plot = (if ((tv?.length ?: 0) > (c?.plot?.length ?: 0)) tv else c?.plot)
            ?: (c?.year ?: y)?.let { yy -> safe { wiki(t, yy, "TV series") }?.takeIf { fits(it, yy, c?.director) } }  // i18n-ignore
        val out = (c ?: Free(null, null, null, null, null, null)).copy(plot = plot)
        if (plot != null || out.cast != null) freeCache[k] = out
        out.takeIf { plot != null || it.cast != null }
    }
    suspend fun series(raw: String): String? = seriesFull(raw)?.plot
    suspend fun episode(raw: String, season: Int, num: Int): String? { val (t, _) = cleanTitle(raw)
        return memo("e|$t|$season|$num") {
            val id = tvmazeShow(t)?.optInt("id") ?: return@memo null
            strip(JSONObject(Http.request("https://api.tvmaze.com/shows/$id/episodebynumber?season=$season&number=$num")).str("summary")).ifBlank { null }  // i18n-ignore
        }
    }
}

private const val PV_TV = "/watch/providers/tv"  // i18n-ignore
private const val PV_MOVIE = "/watch/providers/movie"  // i18n-ignore
private const val RG_DE = "watch_region=DE"  // i18n-ignore
private const val RG_US = "watch_region=US"  // i18n-ignore
