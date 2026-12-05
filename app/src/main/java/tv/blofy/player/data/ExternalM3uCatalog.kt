package tv.blofy.player.data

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
    private const val MAX_BYTES = 64 * 1024 * 1024L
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
        var target = requireNotNull(raw.toHttpUrlOrNull())
        repeat(4) {
            client.newCall(Request.Builder().url(target).header("Accept", "application/x-mpegURL, audio/x-mpegurl, text/plain, */*").build())
                .execute().use { response ->
                    if (response.code in setOf(301, 302, 303, 307, 308)) {
                        val next = response.header("Location")?.let(target::resolve)
                        check(next != null && PlaylistUrlPolicy.isValid(next.toString()) &&
                            next.host == target.host && next.fragment == null &&
                            (!target.isHttps || next.isHttps) &&
                            (next.port == target.port || !target.isHttps && next.isHttps && next.port == 443)) { "Unsafe playlist redirect" }
                        target = next
                        return@repeat
                    }
                    check(response.isSuccessful) { "Playlist request failed: HTTP ${response.code}" }
                    val body = checkNotNull(response.body) { "Empty playlist" }
                    check(body.contentLength() <= MAX_BYTES) { "Playlist too large" }
                    val source = body.source()
                    var consumed = 0L
                    val lines = sequence {
                        while (!source.exhausted()) {
                            val end = source.indexOf(10.toByte(), 0L, 16_385L)
                            val line = if (end >= 0) source.readUtf8LineStrict(16_384L) else {
                                check(!source.request(16_385L)) { "Playlist line too long" }
                                source.readUtf8()
                            }
                            consumed += line.toByteArray(Charsets.UTF_8).size + 2L
                            check(consumed <= MAX_BYTES) { "Playlist too large" }
                            yield(line)
                        }
                    }.iterator()
                    return parseLines(provider.id, target.toString(), lines)
                }
        }
        error("Too many playlist redirects")
    }

    fun parse(providerId: String, base: String, text: String): Catalog {
        require(text.toByteArray(Charsets.UTF_8).size.toLong() <= MAX_BYTES) { "Playlist too large" }
        return parseLines(providerId, base, text.lineSequence().iterator())
    }

    private fun parseLines(providerId: String, base: String, lines: Iterator<String>): Catalog {
        val root = requireNotNull(base.toHttpUrlOrNull())
        val header = lines.asSequence().firstOrNull { it.isNotBlank() }?.trim()?.removePrefix("\uFEFF").orEmpty()
        require(header.equals("#EXTM3U", true) || header.startsWith("#EXTM3U ", true) || header.startsWith("#EXTM3U\t", true)) { "Invalid M3U catalog" }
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
                directSource = media, epgChannelId = attrs["tvg-id"]?.take(160))
        }
        check(streams.isNotEmpty()) { "No playable playlist entries" }
        return Catalog(categories.values.toList(), streams.values.toList())
    }

    private fun digest(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .take(16).joinToString("") { "%02x".format(it) }
}
