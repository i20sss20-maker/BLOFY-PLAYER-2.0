package tv.blofy.player.core.playback

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import retrofit2.HttpException

/**
 * Final-stage recovery after Media3's own load-error policy has run.
 *
 * Terminal/authorization errors should never be retried on the same URL.
 * Brief network/server failures get one small, bounded backoff before the
 * player's existing configured-origin and alternate-format failovers.
 *
 * Keep this logic independent of URLs, credentials and Android device IDs.
 */
internal object PlaybackRecoveryPolicy {
    private const val BASE_NETWORK_DELAY_MS = 550L
    private const val BASE_SERVER_DELAY_MS = 900L
    private const val MAX_DELAY_MS = 2_000L
    private const val MAX_REPEATED_ERRORS_PER_WINDOW = 4
    const val ERROR_WINDOW_MS = 60_000L

    fun httpStatus(error: Throwable): Int? =
        generateSequence(error) { it.cause }.take(6).firstNotNullOfOrNull { cause ->
            when (cause) {
                is HttpDataSource.InvalidResponseCodeException -> cause.responseCode
                is HttpException -> cause.code()
                else -> null
            }
        }

    fun delayForSameUrlRetry(
        playbackErrorCode: Int,
        httpStatus: Int?,
        attempt: Int,
        recentFailures: Int
    ): Long? {
        if (attempt !in 0..1 || recentFailures > MAX_REPEATED_ERRORS_PER_WINDOW) return null
        // Never hammer missing episodes or 401/403 subscription errors.
        if (httpStatus != null) {
            // HTTP 408 is transient. A single bounded retry may recover a
            // channel without treating it like permanent 401/403/404 errors.
            if (httpStatus == 408) return BASE_NETWORK_DELAY_MS * (attempt + 1)
            if (httpStatus in 400..428 || httpStatus in 430..499) return null
            if (httpStatus == 429 || httpStatus in 500..599) {
                val base = if (httpStatus == 429) 1_500L else BASE_SERVER_DELAY_MS
                return (base * (attempt + 1)).coerceAtMost(MAX_DELAY_MS)
            }
            if (httpStatus in 200..399) return null
        }
        return when (playbackErrorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_TIMEOUT -> (BASE_NETWORK_DELAY_MS * (attempt + 1))
                .coerceAtMost(MAX_DELAY_MS)
            else -> null
        }
    }

    fun failureWindowCount(nowMs: Long, windowStartedAtMs: Long, current: Int): Pair<Long, Int> =
        if (windowStartedAtMs == 0L || nowMs < windowStartedAtMs ||
            nowMs - windowStartedAtMs >= ERROR_WINDOW_MS
        ) nowMs to 1 else windowStartedAtMs to (current + 1)
}


/**
 * A live TS HTTP response can terminate with HTTP 200 after sending valid video
 * instead of producing an ExoPlayer onPlayerError. Media3 reports STATE_ENDED;
 * unlike VOD this must not strand the viewer on a stopped picture.
 *
 * Reopen a previously stable channel (>=15s of playback) after a short delay.
 * If the upstream immediately closes repeatedly, back off and stop after
 * three attempts rather than hammer the source or exhaust a TV box.
 */
internal object LiveCleanEndRecoveryPolicy {
    const val STABLE_PLAYBACK_MS = 15_000L
    private const val MAX_QUICK_ENDS = 3

    data class Plan(val quickEnds: Int, val delayMs: Long)

    fun next(playbackElapsedMs: Long, previousQuickEnds: Int): Plan? {
        if (playbackElapsedMs >= STABLE_PLAYBACK_MS) {
            return Plan(quickEnds = 0, delayMs = 900L)
        }
        val quickEnds = previousQuickEnds.coerceAtLeast(0) + 1
        if (quickEnds > MAX_QUICK_ENDS) return null
        val backoff = when (quickEnds) {
            1 -> 900L
            2 -> 2_000L
            else -> 4_000L
        }
        return Plan(quickEnds = quickEnds, delayMs = backoff)
    }
}

/** Buffering and paused time must not count as successful live playback. */
internal class LiveActivePlaybackClock {
    private var accumulated=0L
    private var started:Long?=null
    fun reset() { accumulated=0; started=null }
    fun update(playing:Boolean,now:Long) {
        if(playing) {
            if(started==null) started=now
        } else {
            started?.let { accumulated+=(now-it).coerceAtLeast(0L) }
            started=null
        }
    }
    fun elapsed(now:Long):Long=accumulated+(started?.let { (now-it).coerceAtLeast(0L) }?:0L)
}

/** A transient zero after decoder failure must not erase the last known VOD position.
 * A real backward seek updates the checkpoint before recovery. */
internal object PlaybackPositionRecovery {
    fun choose(sampleMs:Long,checkpointMs:Long):Long = if(sampleMs>0L) sampleMs else checkpointMs.coerceAtLeast(0L)
}
