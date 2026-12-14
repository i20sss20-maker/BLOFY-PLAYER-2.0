package tv.own.owntv.core.parser

import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Native paid BLOFY catalogue adapter for the pinned OwnTV Core.
 *
 * Build into Core alongside the reviewed BlofyPaidRoutes contract (same package).
 * The caller must provide a valid encrypted-store account session, and stage
 * native database writes until ALL requested sections finish successfully.
 * Never construct Xtream passwords, store a bearer in SourceEntity, expose
 * upstream direct_source URLs, or enable catch-up on a paid BLOFY source.
 *
 * This adapter is not registered with the running app. Native transaction,
 * account binding, media transport and original-install migration gates still apply.
 */
internal class BlofyProtectedCatalogReader(private val bearer: String) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.MINUTES)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    private fun String?.id(): String? =
        this?.trim()?.takeIf { it.matches(Regex("[0-9]{1,20}")) }

    private fun Map<String, String>.category(): String? =
        (get("category_id").id() ?: get("category_ids").id())

    private fun String?.label(): String? =
        this?.trim()?.takeIf { it.isNotEmpty() && it.length <= 2048 &&
            it.none { c -> c.code < 32 || c.code == 127 } }

    private fun String?.score(): Double? =
        this?.toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..10.0 }

    private fun String?.art(): String? {
        val value = this?.takeIf { it.length <= 4096 } ?: return null
        val uri = runCatching { java.net.URI(value) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null ||
            uri.fragment != null || uri.rawQuery != null || value.contains(bearer)) return null
        return value
    }

    private fun String?.epoch(): Long? = this?.toLongOrNull()?.takeIf { it > 0 }

    /**
     * Streaming JSON, bounded per row. Cancellation or malformed/truncated
     * responses abort the caller's import transaction. No partial success.
     */
    private suspend fun rows(
        action: BlofyPaidRoutes.Action,
        category: String? = null,
        consume: suspend (Map<String, String>) -> Unit,
    ): Long = withContext(Dispatchers.IO) {
        val ctx = currentCoroutineContext()
        val request = BlofyPaidRoutes.catalog(action, bearer, category = category)
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("BLOFY catalogue HTTP " + response.code)
            val body = response.body ?: throw IOException("Missing catalogue")
            JsonReader(body.charStream()).use { reader ->
                if (reader.peek() != JsonToken.BEGIN_ARRAY) throw IOException("Invalid catalogue")
                reader.beginArray()
                var count = 0L
                while (reader.hasNext()) {
                    ctx.ensureActive()
                    if (++count > 1_000_000L) throw IOException("Catalogue row limit")
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) throw IOException("Invalid catalogue row")
                    val row = LinkedHashMap<String, String>()
                    reader.beginObject()
                    var fields = 0
                    while (reader.hasNext()) {
                        ctx.ensureActive()
                        if (++fields > 512) throw IOException("Catalogue field limit")
                        val key = reader.nextName()
                        when (reader.peek()) {
                            JsonToken.STRING, JsonToken.NUMBER -> {
                                val value = reader.nextString()
                                if (key.length <= 80 && value.length <= 16384 && row.size < 128)
                                    row[key] = value
                            }
                            JsonToken.BEGIN_ARRAY -> {
                                if (key == "category_ids") {
                                    reader.beginArray()
                                    var first: String? = null
                                    while (reader.hasNext()) {
                                        ctx.ensureActive()
                                        if (first == null && reader.peek() in setOf(JsonToken.STRING, JsonToken.NUMBER))
                                            first = reader.nextString().id()
                                        else reader.skipValue()
                                    }
                                    reader.endArray()
                                    if (first != null) row[key] = first
                                } else reader.skipValue()
                            }
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    consume(row)
                }
                reader.endArray()
                if (reader.peek() != JsonToken.END_DOCUMENT) throw IOException("Trailing catalogue content")
                ctx.ensureActive()
                count
            }
        }
    }

    suspend fun categories(action: BlofyPaidRoutes.Action): List<XtCategory> {
        require(action in setOf(BlofyPaidRoutes.Action.LIVE_CATEGORIES,
            BlofyPaidRoutes.Action.MOVIE_CATEGORIES, BlofyPaidRoutes.Action.SERIES_CATEGORIES))
        val result = LinkedHashMap<String, XtCategory>()
        rows(action) { row ->
            val id = row["category_id"].id() ?: throw IOException("Invalid category identity")
            val name = row["category_name"].label() ?: throw IOException("Invalid category name")
            if (id !in result && result.size >= 100_000) throw IOException("Category limit")
            result[id] = XtCategory(id, name)
        }
        return result.values.toList()
    }

    suspend fun streamLive(category: String?, onItem: suspend (XtLiveStream) -> Unit): Long {
        var valid = 0L
        rows(BlofyPaidRoutes.Action.LIVE, category) { row ->
            val id = row["stream_id"].id() ?: throw IOException("Invalid stream identity")
            val name = row["name"].label() ?: throw IOException("Invalid item name")
            onItem(XtLiveStream(id, name, row["stream_icon"].art(), row["epg_channel_id"].label(),
                row.category(), row["num"]?.toIntOrNull(), archive = false,
                archiveDays = 0, directSource = null))
            valid++
        }
        return valid
    }

    suspend fun streamMovies(category: String?, onItem: suspend (XtVod) -> Unit): Long {
        var valid = 0L
        rows(BlofyPaidRoutes.Action.MOVIES, category) { row ->
            val id = row["stream_id"].id() ?: throw IOException("Invalid stream identity")
            val name = row["name"].label() ?: throw IOException("Invalid item name")
            val extension = row["container_extension"]?.trim()?.lowercase()?.trimStart('.') ?: "mp4"
            // Fail closed on an unsupported protected format, not an unverified fallback URL.
            if (runCatching { BlofyPaidRoutes.media(BlofyPaidRoutes.Media.MOVIE, id, extension) }.isFailure)
                throw IOException("Unsupported protected media format")
            onItem(XtVod(id, name, row["stream_icon"].art(), row["rating"].score(),
                row["plot"]?.take(4096), row.category(), extension, row["added"].epoch()))
            valid++
        }
        return valid
    }

    suspend fun streamSeries(category: String?, onItem: suspend (XtSeries) -> Unit): Long {
        var valid = 0L
        rows(BlofyPaidRoutes.Action.SERIES, category) { row ->
            val id = row["series_id"].id() ?: throw IOException("Invalid series identity")
            val name = row["name"].label() ?: throw IOException("Invalid item name")
            val year = (row["year"] ?: row["releaseDate"] ?: row["release_date"])
                ?.take(4)?.toIntOrNull()?.takeIf { it in 1888..2100 }
            onItem(XtSeries(id, name, row["cover"].art(), row["plot"]?.take(4096),
                row["rating"].score(), row.category(), year, row["added"].epoch(),
                row["last_modified"].epoch()))
            valid++
        }
        return valid
    }
}
