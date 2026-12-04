package tv.blofy.player.core.identity

import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Per-playback opaque HLS route table. No credentials in Media3 URLs or errors. */
internal class ExternalHlsRoutes(private val root: HttpUrl) {
    private data class Route(val actual: HttpUrl, val manifest: Boolean)
    private val routes = linkedMapOf<HttpUrl, Route>()
    private val reverse = mutableMapOf<Route, HttpUrl>()
    private val prefix = "/__blofy_hls__/" + java.util.UUID.randomUUID().toString()
    val entry = register(root, true)

    @Synchronized private fun register(actual: HttpUrl, manifest: Boolean): HttpUrl {
        require(ExternalM3uCatalog.safeUrl(actual.toString()) != null &&
            actual.scheme == root.scheme && actual.host == root.host && actual.port == root.port) {
            "HLS child origin denied"
        }
        val route = Route(actual, manifest)
        reverse[route]?.let { return it }
        check(routes.size < 32768) { "HLS route capacity reached" }
        val opaque = root.newBuilder().encodedPath(prefix + "/" + routes.size +
            if (manifest) ".m3u8" else ".bin").query(null).build()
        routes[opaque] = route
        reverse[route] = opaque
        return opaque
    }

    @Synchronized private fun resolve(opaque: HttpUrl): Route? = routes[opaque]

    private fun child(base: HttpUrl, raw: String, manifest: Boolean): String {
        require(!raw.contains("{") && !raw.contains("}")) { "HLS variable URI unsupported" }
        val actual = base.resolve(raw) ?: error("HLS child route invalid")
        return register(actual, manifest || actual.encodedPath.endsWith(".m3u8",true)).toString()
    }

    internal fun rewrite(text: String, base: HttpUrl): String {
        require(text.trimStart().startsWith("#EXTM3U"))
        val uriAttr = Regex("""(?<![A-Z0-9-])URI="([^"]+)"""")
        var nextManifest = false
        return text.lineSequence().map { raw ->
            val line = raw.trim()
            when {
                line.isEmpty() -> ""
                line.startsWith("#EXT-X-DEFINE") || line.startsWith("#EXT-X-CONTENT-STEERING") ->
                    error("Unsupported HLS routing feature")
                line.startsWith("#EXT-X-STREAM-INF:") -> { nextManifest = true; line }
                line.startsWith("#") -> {
                    val isManifest = line.startsWith("#EXT-X-MEDIA:") ||
                        line.startsWith("#EXT-X-I-FRAME-STREAM-INF:") ||
                        line.startsWith("#EXT-X-RENDITION-REPORT:")
                    uriAttr.replace(line) { match ->
                        "URI=\"" + child(base, match.groupValues[1], isManifest) + "\""
                    }.also { rewritten ->
                        // Fail closed for malformed or unquoted URI attributes.
                        if (line.contains("URI=") && !uriAttr.containsMatchIn(line))
                            error("Unsupported HLS URI attribute")
                    }
                }
                else -> child(base, line, nextManifest).also { nextManifest = false }
            }
        }.joinToString("\n")
    }

    fun target(): ExternalStreamConnectCatalog.PlaybackTarget {
        val client = ExternalStreamConnectVerifier.directClient.newBuilder()
            .readTimeout(25,TimeUnit.SECONDS).callTimeout(0,TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request()
                val route = resolve(request.url) ?: throw IOException("HLS route denied")
                val upstream = request.newBuilder().url(route.actual)
                    .removeHeader("Authorization").removeHeader("Cookie")
                if (route.manifest) upstream.removeHeader("Range")
                val response = try { chain.proceed(upstream.build()) }
                    catch (_: IOException) { throw IOException("HLS transport failed") }
                if (!response.isSuccessful) {
                    response.close()
                    response.newBuilder().request(request).headers(okhttp3.Headers.Builder().build())
                        .body(ByteArray(0).toResponseBody(null)).build()
                } else if (route.manifest) {
                    try {
                        val source = response.body?.source() ?: error("Missing HLS manifest")
                        source.request(2L * 1024 * 1024 + 1)
                        check(source.buffer.size <= 2L * 1024 * 1024)
                        val rewritten = rewrite(source.readUtf8(), route.actual)
                        response.newBuilder().request(request)
                            .removeHeader("Content-Length").removeHeader("Content-Encoding")
                            .removeHeader("Content-Range")
                            .header("Content-Type","application/vnd.apple.mpegurl")
                            .body(rewritten.toResponseBody("application/vnd.apple.mpegurl".toMediaType())).build()
                    } catch (_: Exception) { throw IOException("HLS manifest rejected") }
                    finally { response.close() }
                } else response.newBuilder().request(request).build()
            }.build()
        return ExternalStreamConnectCatalog.PlaybackTarget(entry.toString(),client,true)
    }
}
