package tv.blofy.player.core.playback

/**
 * Conservative full-screen live recovery signal: both the decoder's output
 * counter and the playback position have stopped, after observed frame progress.
 * READY alone, a flat TS clock alone, paused playback, and missing counters are
 * not sufficient. This is an in-process heuristic, not a decoded-content test.
 */
internal class LiveReadyFreezeGuard {
    private var lastCount: Int? = null
    private var lastPositionMs: Long? = null
    private var stalledSinceMs: Long? = null
    private var observedProgress = false
    private var lastSampleMs: Long? = null

    fun reset() {
        lastCount = null
        lastPositionMs = null
        stalledSinceMs = null
        observedProgress = false
        lastSampleMs = null
    }

    fun sample(nowMs: Long, active: Boolean, renderedCount: Int?, positionMs: Long): Boolean {
        if (!active || renderedCount == null || renderedCount < 0 || positionMs < 0) {
            reset()
            return false
        }
        val previous = lastCount
        val previousPosition = lastPositionMs
        val previousSample = lastSampleMs
        if (previous == null || previousPosition == null || previousSample == null ||
            renderedCount < previous || nowMs < previousSample || nowMs - previousSample > 8_000L ||
            positionMs < previousPosition
        ) {
            reset()
            lastCount = renderedCount
            lastPositionMs = positionMs
            lastSampleMs = nowMs
            return false
        }
        lastCount = renderedCount
        lastSampleMs = nowMs
        if (renderedCount > previous) {
            observedProgress = true
            lastPositionMs = positionMs
            stalledSinceMs = null
            return false
        }
        if (positionMs - previousPosition >= 250L) {
            lastPositionMs = positionMs
            stalledSinceMs = null
            return false
        }
        if (!observedProgress) return false
        val since = stalledSinceMs ?: nowMs.also { stalledSinceMs = it }
        return nowMs - since >= 20_000L
    }
}
