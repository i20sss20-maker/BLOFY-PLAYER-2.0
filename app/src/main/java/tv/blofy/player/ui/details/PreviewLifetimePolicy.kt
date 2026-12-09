package tv.blofy.player.ui.details

/** Bound automatic playback to protect TV resources; explicit playback is not time-limited. */
internal object PreviewLifetimePolicy {
    private const val AUTO_DURATION_MS = 25_000L
    fun autoFinished(manual:Boolean, startedAt:Long, now:Long):Boolean =
        !manual && startedAt>0L && now>=startedAt && now-startedAt>=AUTO_DURATION_MS
}
