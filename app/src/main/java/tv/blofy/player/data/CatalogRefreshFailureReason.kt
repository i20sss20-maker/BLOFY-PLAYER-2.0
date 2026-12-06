package tv.blofy.player.data

import com.google.gson.JsonParseException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import retrofit2.HttpException

internal class M3uHttpFailure(val status: Int) : IOException("Playlist HTTP $status")

/** Stable, privacy-safe failure categories for catalog refresh. Never show URLs or credentials. */
internal object CatalogRefreshFailureReason {
    private fun httpCode(status: Int): String = when (status) {
        401, 403 -> "AUTH"
        404 -> "SOURCE_NOT_FOUND"
        408 -> "TIMEOUT"
        429 -> "RATE_LIMIT"
        in 500..599 -> "SERVER"
        else -> "BAD_RESPONSE"
    }

    fun code(failure: Throwable): String {
        var current: Throwable? = failure
        repeat(8) {
            val error = current ?: return "LOCAL"
            when (error) {
                is M3uHttpFailure -> return httpCode(error.status)
                is HttpException -> return httpCode(error.code())
                is SocketTimeoutException -> return "TIMEOUT"
                is UnknownHostException -> return "DNS"
                is SSLException -> return "TLS"
                is JsonParseException -> {
                    current = error.cause
                    if (current == null || current === error) return "BAD_RESPONSE"
                    return@repeat
                }
                is IllegalStateException -> return when {
                    error.message.orEmpty().contains("category filter", ignoreCase = true) -> "FILTER_UNSUPPORTED"
                    error.message.orEmpty().contains("incomplete", ignoreCase = true) -> "INCOMPLETE"
                    error.message in setOf("Playlist too large", "Playlist entry limit", "Playlist category limit", "Playlist line too long") -> "PLAYLIST_LIMIT"
                    error.message in setOf("Playlist redirect not permitted", "Too many playlist redirects") -> "PLAYLIST_REDIRECT"
                    error.message in setOf("No playable playlist entries", "Empty playlist", "Empty M3U catalog", "HLS manifest is not a catalog") -> "BAD_RESPONSE"
                    else -> "LOCAL"
                }
                is IllegalArgumentException -> return if (error.message in setOf("Invalid M3U catalog", "Invalid playlist URL")) "BAD_RESPONSE" else "LOCAL"
                is IOException -> return "NETWORK"
                else -> {
                    current = error.cause
                    if (current == null || current === error) return "LOCAL"
                }
            }
        }
        return "LOCAL"
    }
}
