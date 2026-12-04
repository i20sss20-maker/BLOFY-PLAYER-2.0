package tv.blofy.player.core.identity

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import tv.blofy.player.core.network.awaitResponse
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Direct, user-supplied extended M3U lists. No credentials in item labels or player URIs. */
object ExternalM3uCatalog {
    class Entry(val title: String, val url: HttpUrl, val movie: Boolean)
    private const val MAX_BYTES = 8L * 1024 * 1024
    private const val MAX_ITEMS = 20000
    private val metadata = ExternalStreamConnectVerifier.directClient.newBuilder()
        .readTimeout(40, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).build()

    fun safeUrl(raw: String): HttpUrl? {
        val u = raw.trim().toHttpUrlOrNull() ?: return null
        if (u.username.isNotEmpty() || u.password.isNotEmpty() || u.fragment != null) return null
        val origin = u.newBuilder().encodedPath("/").query(null).build()
        return if (ExternalStreamConnectClient.parseHost(origin.toString()) != null) u else null
    }

    internal fun parse(text: String, base: HttpUrl): List<Entry> {
        val lines = text.removePrefix("\uFEFF").lineSequence().iterator()
        require(lines.hasNext() && lines.next().trim().startsWith("#EXTM3U")) { "Invalid playlist" }
        val result = mutableListOf<Entry>()
        var title: String? = null
        while (lines.hasNext()) {
            val line = lines.next().trim()
            if (line.startsWith("#EXT-X-")) error("HLS manifest is not a catalog")
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                var quoted = false
                var separator = -1
                for (i in line.indices) {
                    if (line[i] == '"') quoted = !quoted
                    if (line[i] == ',' && !quoted) { separator = i; break }
                }
                title = if (separator < 0) null else line.substring(separator + 1)
                    .filter { it.code >= 32 && it.code != 127 }.trim().take(160).ifBlank { "بدون عنوان" }
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                val name = title
                title = null
                if (name == null) continue
                val url = base.resolve(line)?.let { safeUrl(it.toString()) } ?: continue
                val ext = url.pathSegments.lastOrNull()?.substringAfterLast('.')?.lowercase()
                val movie = url.pathSegments.firstOrNull() == "movie" || ext in setOf("mp4","mkv","avi","mov","webm","m4v")
                check(result.size < MAX_ITEMS) { "Playlist exceeds QA limit" }
                result.add(Entry(name, url, movie))
            }
        }
        require(result.isNotEmpty()) { "No playable entries" }
        return result
    }

    suspend fun load(url: HttpUrl): List<Entry> = withContext(Dispatchers.IO) {
        require(safeUrl(url.toString()) != null)
        val request = Request.Builder().url(url).header("Cache-Control","no-store").build()
        metadata.newCall(request).awaitResponse().use { response ->
            check(response.isSuccessful) { "Playlist unavailable" }
            val source = response.body?.source() ?: error("Missing playlist")
            source.request(MAX_BYTES + 1)
            check(source.buffer.size <= MAX_BYTES) { "Playlist exceeds QA limit" }
            parse(source.readUtf8(), url)
        }
    }

    // Progressive TS/VOD only until a credential-safe HLS child-route adapter is integrated.
    fun playback(entry: Entry): ExternalStreamConnectCatalog.PlaybackTarget {
        require(!entry.url.encodedPath.endsWith(".m3u8", ignoreCase = true)) { "HLS not yet supported" }
        val actual = requireNotNull(safeUrl(entry.url.toString()))
        val opaque = actual.newBuilder().encodedPath("/__blofy_m3u_media__").query(null).build()
        val client = ExternalStreamConnectVerifier.directClient.newBuilder()
            .readTimeout(25,TimeUnit.SECONDS).callTimeout(0,TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request()
                if (request.url != opaque) throw IOException("M3U media route denied")
                val response = try {
                    chain.proceed(request.newBuilder().url(actual).removeHeader("Authorization").removeHeader("Cookie").build())
                } catch (_: IOException) { throw IOException("M3U media connection failed") }
                if (!response.isSuccessful) {
                    response.close()
                    response.newBuilder().request(request).headers(okhttp3.Headers.Builder().build())
                        .body(ByteArray(0).toResponseBody(null)).build()
                } else response.newBuilder().request(request).build()
            }.build()
        return ExternalStreamConnectCatalog.PlaybackTarget(opaque.toString(), client)
    }
}
