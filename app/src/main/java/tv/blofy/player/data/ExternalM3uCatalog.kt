package tv.blofy.player.data

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.BufferedSource
import tv.blofy.player.core.url.PlaylistUrlPolicy
import tv.blofy.player.data.local.CategoryEntity
import tv.blofy.player.data.local.ProviderEntity
import tv.blofy.player.data.local.StreamEntity
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Device-local M3U import. No BLOFY bearer, URL rewrite or portal call. */
internal object ExternalM3uCatalog {
    private const val MAX_BYTES = 512 * 1024 * 1024L
    private const val MAX_ITEMS = 1_000_000
    private const val MAX_CATEGORIES = 20_000
    private const val MAX_LINE_BYTES = 8192L
    private const val BATCH_SIZE = 256
    private val attribute = Regex("""([\w-]+)="([^"]*)"""")
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.MINUTES).build()

    data class Catalog(val categories: List<CategoryEntity>, val streams: List<StreamEntity>)

    fun origin(raw: String): String {
        val url = requireNotNull(raw.toHttpUrlOrNull()) { "Invalid playlist URL" }
        require(PlaylistUrlPolicy.isValid(raw) && url.fragment == null) { "Invalid playlist URL" }
        return url.newBuilder().encodedPath("/").query(null).fragment(null).build().toString().trimEnd('/')
    }

    suspend fun loadBatches(
        provider: ProviderEntity,
        stagingId: String,
        onBatch: suspend (Catalog) -> Unit
    ) {
        val context = currentCoroutineContext()
        val raw = provider.password
        require(origin(raw) == provider.baseUrl) { "Playlist source changed" }
        var current = requireNotNull(raw.toHttpUrlOrNull())
        repeat(5) {
            context.ensureActive()
            client.newCall(Request.Builder().url(current)
                .header("Accept", "application/x-mpegURL, audio/x-mpegurl, text/plain, */*")
                .header("User-Agent", "VLC/3.0.16 LibVLC/3.0.16").build())
                .execute().use { response ->
                    if (response.code in setOf(301, 302, 303, 307, 308)) {
                        val next = response.header("Location")?.let(current::resolve)
                        check(next != null && permittedRedirect(current, next)) { "Playlist redirect not permitted" }
                        current = next
                    } else {
                        if (!response.isSuccessful) throw M3uHttpFailure(response.code)
                        val body = checkNotNull(response.body) { "Empty playlist" }
                        check(body.contentLength() <= MAX_BYTES) { "Playlist too large" }
                        val reader = BoundedLines(body.source())
                        parseBatches(stagingId, current.toString(), reader::next, onBatch)
                        return
                    }
                }
        }
        error("Too many playlist redirects")
    }

    internal fun permittedRedirect(from: HttpUrl, to: HttpUrl): Boolean =
        PlaylistUrlPolicy.isValid(to.toString()) && to.fragment == null &&
            from.host == to.host && (!from.isHttps || to.isHttps) &&
            (from.port == to.port || (!from.isHttps && to.isHttps && from.port == 80 && to.port == 443))

    // In-memory convenience for small fixtures; production imports use loadBatches.
    fun parse(providerId: String, base: String, text: String): Catalog = runBlocking {
        val lines = text.lineSequence().iterator()
        val categories = linkedMapOf<String, CategoryEntity>()
        val streams = linkedMapOf<String, StreamEntity>()
        parseBatches(providerId, base, { if (lines.hasNext()) lines.next() else null }) { batch ->
            batch.categories.forEach { categories[it.key] = it }
            batch.streams.forEach { streams[it.key] = it }
        }
        Catalog(categories.values.toList(), streams.values.toList())
    }

    private class BoundedLines(private val source: BufferedSource) {
        private var consumed = 0L
        fun next(): String? {
            val newline = source.indexOf(10.toByte(), 0L, MAX_LINE_BYTES + 2)
            val size = if (newline >= 0) newline + 1 else {
                check(!source.request(MAX_LINE_BYTES + 1)) { "Playlist line too long" }
                source.buffer.size
            }
            if (size == 0L) return null
            check(size <= MAX_LINE_BYTES + 2) { "Playlist line too long" }
            consumed += size
            check(consumed <= MAX_BYTES) { "Playlist too large" }
            return source.readUtf8Line()
        }
    }

    internal suspend fun parseBatches(
        providerId: String, base: String, nextLine: () -> String?, onBatch: suspend (Catalog) -> Unit
    ) {
        val context = currentCoroutineContext()
        val root = requireNotNull(base.toHttpUrlOrNull())
        var header: String?
        do {
            context.ensureActive()
            header = nextLine()?.removePrefix("\uFEFF")?.trim()
        } while (header != null && header.isBlank())
        require(header != null && (header.equals("#EXTM3U", true) ||
            header.startsWith("#EXTM3U ", true) || header.startsWith("#EXTM3U\t", true))) { "Invalid M3U catalog" }
        val categories = linkedMapOf<String, CategoryEntity>()
        val newCategories = mutableListOf<CategoryEntity>()
        val streams = linkedMapOf<String, StreamEntity>()
        var processed = 0
        suspend fun flush() {
            if (streams.isEmpty() && newCategories.isEmpty()) return
            onBatch(Catalog(newCategories.toList(), streams.values.toList()))
            streams.clear()
            newCategories.clear()
        }
        var name: String? = null
        var attrs = emptyMap<String, String>()
        while (true) {
            context.ensureActive()
            val line = nextLine()?.trim() ?: break
            if (line.startsWith("#EXT-X-", true)) error("HLS manifest is not a catalog")
            if (line.length > 8192) { name = null; continue }
            if (line.startsWith("#EXTINF:", true)) {
                var quoted = false
                val comma = line.indices.firstOrNull { index ->
                    if (line[index] == '"') quoted = !quoted
                    line[index] == ',' && !quoted
                } ?: -1
                name = if (comma >= 0) line.substring(comma + 1).trim().take(240).ifBlank { null } else null
                attrs = if (comma >= 0) attribute.findAll(line.substring(0, comma))
                    .associate { it.groupValues[1].lowercase() to it.groupValues[2].take(512) } else emptyMap()
                continue
            }
            if (line.isBlank()) continue
            if (line.startsWith("#")) {
                if (line.startsWith("#EXTVLCOPT", true) || line.startsWith("#KODIPROP", true) || line.startsWith("#EXTHTTP", true)) name = null
                continue
            }
            val title = name ?: continue
            name = null
            val url = root.resolve(line) ?: continue
            val media = url.toString()
            if (!PlaylistUrlPolicy.isValid(media) || url.fragment != null || (root.isHttps && !url.isHttps)) continue
            val ext = url.encodedPath.substringAfterLast('.', "").lowercase().takeIf { it in setOf("mp4","mkv","avi","mov","ts","m3u8","webm","m4v") }
            // M3U has no guaranteed series hierarchy. Play standalone VOD entries as VOD.
            val kind = if (url.pathSegments.any { it.equals("movie", true) || it.equals("series", true) } ||
                ext in setOf("mp4","mkv","avi","mov","webm","m4v")) "movie" else "live"
            val group = attrs["group-title"].orEmpty().trim().take(120).ifBlank { if (kind == "live") "Live" else "VOD" }
            val categoryId = digest("$kind|$group")
            val categoryKey = "$providerId:$kind:$categoryId"
            categories.getOrPut(categoryKey) {
                check(categories.size < MAX_CATEGORIES) { "Playlist category limit" }
                CategoryEntity(categoryKey, providerId, categoryId, kind, group, categories.size).also(newCategories::add)
            }
            val id = digest(media)
            val key = "$providerId:$kind:$id"
            check(++processed <= MAX_ITEMS) { "Playlist entry limit" }
            if (key in streams) continue
            val logo = attrs["tvg-logo"]?.let(root::resolve)?.toString()?.takeIf { PlaylistUrlPolicy.isValid(it) }
            streams[key] = StreamEntity(key = key, providerId = providerId, remoteId = id,
                categoryId = categoryId, kind = kind, name = title, icon = logo, extension = ext,
                directSource = media, epgChannelId = attrs["tvg-id"]?.take(160),
                rating = if (kind == "movie") tv.blofy.player.data.metadata.RatingDisplay.catalog(
                    attrs["rating"], attrs["rating_5based"]) else null,
                ratingOrigin = if (kind == "movie") tv.blofy.player.data.metadata.RatingDisplay.catalogOrigin(
                    attrs["rating-origin"] ?: attrs["rating_origin"], attrs["rating"], attrs["rating_5based"]) else null,
                catalogTmdbId = if(kind=="movie") tv.blofy.player.data.metadata.CatalogMetadataIds.tmdb(attrs["tmdb-id"],attrs["tmdb_id"],attrs["tmdb"]) else null,
                catalogImdbId = if(kind=="movie") tv.blofy.player.data.metadata.CatalogMetadataIds.imdb(attrs["imdb-id"],attrs["imdb_id"],attrs["imdb"]) else null)
            if (streams.size >= BATCH_SIZE) flush()
        }
        check(name == null) { "Incomplete playlist entry" }
        check(processed > 0) { "No playable playlist entries" }
        flush()
    }

    private fun digest(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .take(16).joinToString("") { "%02x".format(it) }
}
