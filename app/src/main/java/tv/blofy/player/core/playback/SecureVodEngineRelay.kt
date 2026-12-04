package tv.blofy.player.core.playback

import android.content.Context
import fi.iki.elonen.NanoHTTPD
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import tv.blofy.player.core.identity.StreamCodeSession
import tv.blofy.player.core.network.StreamMediaOriginPolicy
import java.io.FilterInputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Single-item, session-bound VOD bridge for in-process native engines (VLC/MPV).
 * No bearer, original media URI, provider credentials or redirects reach the engine.
 * Loopback only, unguessable path, bounded concurrency, no disk cache.
 */
internal class SecureVodEngineRelay private constructor(
    context: Context, private val source: String
) : NanoHTTPD("127.0.0.1", 0), AutoCloseable {
    private val app = context.applicationContext
    private val authorization = requireNotNull(StreamCodeSession.authorization(app))
    private val route = "/" + UUID.randomUUID().toString() + UUID.randomUUID().toString() + "/video"
    private val closed = AtomicBoolean(false)
    private val calls = ConcurrentHashMap.newKeySet<Call>()
    private val slots = java.util.concurrent.Semaphore(4)
    private val client = OkHttpClient.Builder()
        .proxy(java.net.Proxy.NO_PROXY)
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(10,TimeUnit.SECONDS).readTimeout(25,TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).build()

    val engineUrl: String get() = "http://127.0.0.1:" + listeningPort + route
    private fun current(): Boolean = !closed.get() && StreamCodeSession.authorization(app) == authorization
    private fun failure(code: Int): Response =
        newFixedLengthResponse(Response.Status.lookup(code) ?: Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "")

    override fun serve(session: IHTTPSession): Response {
        if (session.uri != route || !current()) return failure(404)
        if (session.method != Method.GET && session.method != Method.HEAD) return failure(405)
        val range = session.headers["range"]
        if (range != null && !validRange(range)) return failure(416)
        if (!slots.tryAcquire()) return failure(503)
        val call = client.newCall(Request.Builder().url(source)
            .header("Authorization",authorization)
            .header("Accept-Encoding","identity").header("Cache-Control","no-store")
            .apply {
                if (range != null) header("Range",range)
                if (session.method == Method.HEAD) head()
            }.build())
        calls.add(call)
        if (!current()) {
            call.cancel(); calls.remove(call); slots.release(); return failure(404)
        }
        var handedOff = false
        var upstream: okhttp3.Response? = null
        try {
            val response = call.execute()
            upstream = response
            val code = response.code
            if (code == 416) return failure(416).apply {
                response.header("Content-Range")?.takeIf { it.matches(Regex("bytes \\*/[0-9]+")) }
                    ?.let { addHeader("Content-Range",it) }
            }
            if (code != 200 && code != 206) return failure(if (code == 401 || code == 403) 403 else 502)
            if (response.header("Content-Encoding")?.equals("identity",true) == false) return failure(502)
            val contentRange = response.header("Content-Range")
            if (code == 206 && !matchesRequestedRange(range,contentRange)) return failure(502)
            if (range != null && code == 200 && range != "bytes=0-") return failure(502)
            val mime = response.header("Content-Type")?.substringBefore(';')?.trim()
                ?: "application/octet-stream"
            if (mime.contains("mpegurl",true) || mime.contains("html",true) ||
                mime.contains("json",true) || mime.contains("dash+xml",true)) return failure(502)
            val body = response.body ?: return failure(502)
            val length = response.header("Content-Length")?.toLongOrNull()?.takeIf { it >= 0 }
                ?: body.contentLength()
            val status = Response.Status.lookup(code) ?: return failure(502)
            if (code == 206) {
                val parsed = parseContentRange(contentRange) ?: return failure(502)
                if (length >= 0 && length != parsed.end - parsed.start + 1) return failure(502)
            }
            if (session.method == Method.HEAD) {
                // NanoHTTPD suppresses the response body for HEAD; keep the correct advertised size.
                return newFixedLengthResponse(status,mime,java.io.ByteArrayInputStream(ByteArray(0)),length.coerceAtLeast(0)).apply {
                    contentRange?.let { addHeader("Content-Range",it) }
                    addHeader("Accept-Ranges","bytes")
                    addHeader("Cache-Control","no-store")
                }
            }
            val stream = object : FilterInputStream(body.byteStream()) {
                private val released = AtomicBoolean(false)
                private var lastCheck = 0L
                private fun checkSession() {
                    val now = System.nanoTime()
                    if (closed.get() || now-lastCheck >= 1_000_000_000L) {
                        lastCheck = now
                        if (!current()) { close(); throw IOException("VOD session ended") }
                    }
                }
                override fun read(): Int { checkSession(); return super.read() }
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    checkSession(); return super.read(b,off,len)
                }
                override fun close() {
                    if (released.compareAndSet(false,true)) {
                        try { response.close() } finally { calls.remove(call); slots.release() }
                    }
                }
            }
            val local = if (length >= 0) newFixedLengthResponse(status,mime,stream,length)
                else newChunkedResponse(status,mime,stream)
            contentRange?.let { local.addHeader("Content-Range",it) }
            local.addHeader("Accept-Ranges","bytes")
            local.addHeader("Cache-Control","no-store")
            handedOff = true
            return local
        } catch (_: Exception) {
            return failure(502)
        } finally {
            if (!handedOff) {
                upstream?.close()
                calls.remove(call)
                slots.release()
            }
        }
    }

    override fun close() {
        if (closed.compareAndSet(false,true)) {
            calls.forEach { it.cancel() }
            stop()
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }
    }

    companion object {
        internal fun eligible(raw: String, kind: String): Boolean {
            if (kind !in setOf("movie","episode","series","vod")) return false
            val url = raw.toHttpUrlOrNull() ?: return false
            return StreamMediaOriginPolicy.trusted(url) && url.fragment == null && url.query == null &&
                url.encodedPath.matches(Regex("/api/v1/stream/media/(movie|series)/[0-9]{1,15}\\.(mp4|mkv|avi|mov|webm|m4v|ts|mpg|mpeg)", RegexOption.IGNORE_CASE))
        }
        private val requestPattern = Regex("bytes=([0-9]{0,15})-([0-9]{0,15})")
        private val responsePattern = Regex("bytes ([0-9]{1,15})-([0-9]{1,15})/([0-9]{1,15}|\\*)")
        private data class ContentRange(val start: Long,val end: Long,val total: Long?)
        private fun parseContentRange(value: String?): ContentRange? {
            val m = value?.let { responsePattern.matchEntire(it) } ?: return null
            val start = m.groupValues[1].toLong()
            val end = m.groupValues[2].toLong()
            val total = m.groupValues[3].toLongOrNull()
            if (end < start || (total != null && end >= total)) return null
            return ContentRange(start,end,total)
        }
        internal fun validRange(value: String): Boolean {
            if (value.length > 48) return false
            val m = requestPattern.matchEntire(value) ?: return false
            val start = m.groupValues[1].toLongOrNull()
            val end = m.groupValues[2].toLongOrNull()
            return if (start == null) end != null && end > 0 else end == null || end >= start
        }
        internal fun validContentRange(value: String?): Boolean = parseContentRange(value) != null
        internal fun matchesRequestedRange(request: String?, response: String?): Boolean {
            if (request == null || !validRange(request)) return false
            val actual = parseContentRange(response) ?: return false
            val m = requestPattern.matchEntire(request) ?: return false
            val start = m.groupValues[1].toLongOrNull()
            val end = m.groupValues[2].toLongOrNull()
            if (start != null) {
                val requestedEnd = end?.let { wanted -> actual.total?.let { minOf(wanted,it-1) } ?: wanted }
                return actual.start == start && (requestedEnd == null || actual.end == requestedEnd) &&
                    (end != null || actual.total == null || actual.end == actual.total-1)
            }
            val total = actual.total ?: return false
            return end != null && actual.start == maxOf(0,total-end) && actual.end == total-1
        }

        fun start(context: Context, source: String, kind: String): SecureVodEngineRelay {
            require(eligible(source,kind))
            val relay = SecureVodEngineRelay(context,source)
            try { relay.start(5000,true); return relay }
            catch (error: Exception) { relay.close(); throw IOException("Local VOD bridge unavailable") }
        }
    }
}
