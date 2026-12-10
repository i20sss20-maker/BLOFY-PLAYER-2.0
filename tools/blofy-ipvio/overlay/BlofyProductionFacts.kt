package com.ipvio.stream

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

/** On-demand, attributed TMDB facts for a matched title. No credentials or stream addresses are sent. */
internal object BlofyProductionFacts {
    data class Brand(val name:String,val logoUrl:String?=null)
    data class Facts(val budget: Long?, val revenue: Long?, val studios: List<String>, val countries: List<String>, val collectionId: Int? = null,
        val companyBrands:List<Brand> = emptyList(),val networkBrands:List<Brand> = emptyList())
    private data class Entry(val facts: Facts, val expires: Long)
    private val cache = object : LinkedHashMap<String,Entry>(16,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String,Entry>?) = size > 48
    }
    private val client = OkHttpClient.Builder()
        .callTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()
    fun positive(value: Long): Long? = value.takeIf { it > 0 }
    fun money(value: Long): String = java.text.NumberFormat.getCurrencyInstance(Locale.US).apply {
        maximumFractionDigits = 0
    }.format(value)
    private fun names(o: JSONObject, field: String): List<String> {
        val rows = o.optJSONArray(field) ?: return emptyList()
        return (0 until minOf(rows.length(),16)).mapNotNull {
            rows.optJSONObject(it)?.optString("name")?.trim()?.take(120)?.takeIf { n -> n.isNotEmpty() && n != "null" }
        }.distinct()
    }
    suspend fun get(meta: Meta): Facts? {
        val apiKey = Config.TMDB_KEY
        if (apiKey.isBlank() || meta.tmdbId <= 0 || !meta.checked) return null
        val type = if (meta.isTv) "tv" else "movie"
        val lang = Lang.tmdb()
        val key = type + "/" + meta.tmdbId + "/" + lang
        synchronized(cache) { cache[key]?.takeIf { it.expires > SystemClock.elapsedRealtime() }?.let { return it.facts } }
        return withContext(Dispatchers.IO) {
            try {
                val url = ("https://api.themoviedb.org/3/" + type + "/" + meta.tmdbId).toHttpUrl().newBuilder()
                    .addQueryParameter("api_key",apiKey).addQueryParameter("language",lang).build()
                client.newCall(Request.Builder().url(url).header("Accept","application/json").build()).execute().use { r ->
                    if (!r.isSuccessful) return@withContext null
                    val source = r.body?.source() ?: return@withContext null
                    if (source.request(262145L)) return@withContext null
                    val o = JSONObject(source.readUtf8())
                    if (o.optInt("id") != meta.tmdbId) return@withContext null
                    val result = Facts(positive(o.optLong("budget")),positive(o.optLong("revenue")),
                        names(o,"production_companies"), names(o,"production_countries"),
                        if (meta.isTv) null else o.optJSONObject("belongs_to_collection")?.optInt("id")?.takeIf { it > 0 })
                    synchronized(cache) { cache[key] = Entry(result,SystemClock.elapsedRealtime()+900_000L) }
                    result
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
        }
    }
}
