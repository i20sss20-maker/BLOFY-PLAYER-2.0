package tv.blofy.player.data

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import tv.blofy.player.core.url.PlaylistUrlPolicy
import tv.blofy.player.data.local.CategoryEntity
import tv.blofy.player.data.local.ProviderEntity
import tv.blofy.player.data.local.StreamEntity
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Device-local M3U import. No BLOFY bearer, URL rewrite or portal call. */
internal object ExternalM3uCatalog {
    private const val MAX_BYTES = 16 * 1024 * 1024L
    private const val MAX_ITEMS = 100_000
    private val attribute = Regex("""([\w-]+)="([^"]*)"""")
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS).build()

    data class Catalog(val categories: List<CategoryEntity>, val streams: List<StreamEntity>)

    fun origin(raw: String): String {
        val url = requireNotNull(raw.toHttpUrlOrNull()) { "Invalid playlist URL" }
        require(PlaylistUrlPolicy.isValid(raw) && url.fragment == null) { "Invalid playlist URL" }
        return url.newBuilder().encodedPath("/").query(null).fragment(null).build().toString().trimEnd('/')
    }

    fun load(provider: ProviderEntity): Catalog {
        val raw = provider.password
        require(origin(raw) == provider.baseUrl) { "Playlist source changed" }
        var current = requireNotNull(raw.toHttpUrlOrNull())
        repeat(5) {
            client.newCall(Request.Builder().url(current)
                .header("Accept", "application/x-mpegURL, audio/x-mpegurl, text/plain, */*")
                .header("User-Agent", "VLC/3.0.16 LibVLC/3.0.16").build())
                .execute().use { response ->
                    if (response.code in setOf(301, 302, 303, 307, 308)) {
                        val next = response.header("Location")?.let(current::resolve)
                        check(next != null && permittedRedirect(current, next)) { "Playlist redirect not permitted" }
                        current = next
                    } else {
                        check(response.isSuccessful) { "Playlist HTTP ${response.code}" }
                        val body = checkNotNull(response.body) { "Empty playlist" }
                        check(body.contentLength() <= MAX_BYTES) { "Playlist too large" }
                        val source = body.source()
                        check(!source.request(MAX_BYTES + 1)) { "Playlist too large" }
                        return parse(provider.id, current.toString(), source.readUtf8())
                    }
                }
        }
        error("Too many playlist redirects")
    }

    internal fun permittedRedirect(from: HttpUrl, to: HttpUrl): Boolean =
        PlaylistUrlPolicy.isValid(to.toString()) && to.fragment == null &&
            from.host == to.host && (!from.isHttps || to.isHttps) &&
            (from.port == to.port || (!from.isHttps && to.isHttps && from.port == 80 && to.port == 443))

    fun parse(providerId: String, base: String, text: String): Catalog {
        require(text.length.toLong() <= MAX_BYTES) { "Playlist too large" }
        val root = requireNotNull(base.toHttpUrlOrNull())
        val lines = text.removePrefix("\uFEFF").lineSequence().dropWhile { it.isBlank() }.iterator()
        require(lines.hasNext() && lines.next().trim().let { it.equals("#EXTM3U", true) ||
            it.startsWith("#EXTM3U ", true) || it.startsWith("#EXTM3U\t", true) }) { "Invalid M3U catalog" }
        val categories = linkedMapOf<String, CategoryEntity>()
        val streams = linkedMapOf<String, StreamEntity>()
        var name: String? = null
        var attrs = emptyMap<String, String>()
        for (raw in lines) {
            val line = raw.trim()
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
            categories.getOrPut(categoryKey) { CategoryEntity(categoryKey, providerId, categoryId, kind, group, categories.size) }
            val id = digest(media)
            val key = "$providerId:$kind:$id"
            if (key in streams) continue
            check(streams.size < MAX_ITEMS) { "Playlist entry limit" }
            val logo = attrs["tvg-logo"]?.let(root::resolve)?.toString()?.takeIf { PlaylistUrlPolicy.isValid(it) }
            streams[key] = StreamEntity(key = key, providerId = providerId, remoteId = id,
                categoryId = categoryId, kind = kind, name = title, icon = logo, extension = ext,
                directSource = media, epgChannelId = attrs["tvg-id"]?.take(160),
                rating = if (kind == "movie") tv.blofy.player.data.metadata.RatingDisplay.catalog(
                    attrs["rating"], attrs["rating_5based"]) else null)
        }
        check(streams.isNotEmpty()) { "No playable playlist entries" }
        return Catalog(categories.values.toList(), streams.values.toList())
    }

    private fun digest(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .take(16).joinToString("") { "%02x".format(it) }
}
