package tv.blofy.player.data.metadata

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import tv.blofy.player.core.identity.StreamCodeSession
import tv.blofy.player.core.network.BlofyActivationDns
import tv.blofy.player.core.network.awaitResponse
import java.util.concurrent.TimeUnit

/**
 * Account-scoped V2 rating transport. The existing signed-in BLOFY session is the
 * only credential. No subscription codes, provider credentials, or client-side
 * entitlement lists. Never follow redirects or persist scores here.
 */
internal object GatewayRatingsClient {
    private const val BASE = "https://blofyplayer.com/api/metadata/v2/ratings/"
    private val client = OkHttpClient.Builder()
        .dns(BlofyActivationDns)
        .connectTimeout(4, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false)
        .build()
    private val mediaType = "application/json; charset=utf-8".toMediaType()
    private val idPattern = Regex("[1-9][0-9]{0,18}")
    private val revisionPattern = Regex("[a-f0-9]{64}")
    data class Entry(val gatewayId: String, val tmdbId: String, val imdb: Double?, val tmdb: Double?)
    data class Page(val items: List<Entry>, val revision: String, val nextAfter: String?)

    private fun score(obj: JSONObject, key: String): Double? =
        obj.optDouble(key).takeIf { it.isFinite() && it > 0.0 && it <= 10.0 }

    private suspend fun request(context: Context, bearer: String, action: String, body: JSONObject,
                                expectedScope: String, limit: Int): Page? = withContext(Dispatchers.IO) {
        if (!StreamCodeSession.isClaimed(context) || StreamCodeSession.token(context) != bearer) return@withContext null
        try {
            val req = Request.Builder().url(BASE + action)
                .header("Authorization", "Bearer " + bearer)
                .header("Accept", "application/json")
                .header("Cache-Control", "no-store")
                .post(body.toString().toRequestBody(mediaType)).build()
            client.newCall(req).awaitResponse().use { response ->
                if (!response.isSuccessful) return@withContext null
                val source = response.body?.source() ?: return@withContext null
                if (source.request(65537L)) return@withContext null
                val root = JSONObject(source.readUtf8())
                if (root.optString("scope") != expectedScope || root.optString("rating_state") != "trusted_reader") return@withContext null
                val rev = root.optString("coverage_revision")
                if (!revisionPattern.matches(rev)) return@withContext null
                val rows = root.optJSONArray("items") ?: return@withContext null
                if (rows.length() > limit) return@withContext null
                val seen = HashSet<String>()
                val out = ArrayList<Entry>()
                for (i in 0 until rows.length()) {
                    val row = rows.optJSONObject(i) ?: return@withContext null
                    val id = row.optString("gateway_id")
                    val tmdb = row.optString("tmdb_id")
                    val ratings = row.optJSONObject("ratings") ?: return@withContext null
                    if (!idPattern.matches(id) || !idPattern.matches(tmdb) || !seen.add(id)) return@withContext null
                    out.add(Entry(id, tmdb, score(ratings, "imdb"), score(ratings, "tmdb")))
                }
                val next = if (root.isNull("next_after")) null else root.optString("next_after")
                if (next != null && !idPattern.matches(next)) return@withContext null
                if (StreamCodeSession.token(context) != bearer) return@withContext null
                Page(out, rev, next)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
    }

    suspend fun top(context: Context, bearer: String, kind: String, source: String = "imdb",
                    limit: Int = 24): Page? {
        if (kind !in setOf("movie", "series") || source !in setOf("imdb", "tmdb") || limit !in 1..100) return null
        val page = request(context, bearer, "global-top",
            JSONObject().put("kind",kind).put("source",source).put("limit",limit),
            "account_global_indexed",limit) ?: return null
        val values = page.items.map { (if (source == "imdb") it.imdb else it.tmdb) ?: return null }
        if (page.nextAfter != null || values.zipWithNext().any { (a,b) -> a < b }) return null
        return page
    }

    suspend fun lookup(context: Context, bearer: String, kind: String, category: String, ids: List<String>): Page? {
        val unique = ids.distinct()
        if (kind !in setOf("movie","series") || !idPattern.matches(category) ||
            unique.size !in 1..100 || unique.any { !idPattern.matches(it) }) return null
        val page = request(context,bearer,"lookup",
            JSONObject().put("kind",kind).put("category",category)
                .put("gateway_ids",org.json.JSONArray(unique)), "account_category", unique.size) ?: return null
        return page.takeIf { it.nextAfter == null && it.items.all { row -> row.gatewayId in unique } }
    }

    suspend fun filtered(context: Context, bearer: String, kind: String, category: String,
                         source: String, minimum: Double, after: String? = null, limit: Int = 50): Page? {
        if (kind !in setOf("movie","series") || !idPattern.matches(category) ||
            source !in setOf("imdb","tmdb") || !minimum.isFinite() || minimum <= 0 || minimum > 10 ||
            limit !in 1..100 || (after != null && !idPattern.matches(after))) return null
        val body = JSONObject().put("kind",kind).put("category",category).put("source",source)
            .put("minimum",minimum).put("limit",limit)
        if (after != null) body.put("after",after)
        val page = request(context,bearer,"page",body,"account_category",limit) ?: return null
        return page.takeIf { p -> p.items.all {
            val value = if(source == "imdb") it.imdb else it.tmdb
            value != null && value >= minimum
        } }
    }
}
