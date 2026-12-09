package tv.blofy.player.core.playback

/** Recovery is only for an actively requested, unsuppressed buffering session. */
internal object VodBufferRecoveryAdmission {
    fun allowed(playRequested:Boolean,unsuppressed:Boolean,buffering:Boolean,hasError:Boolean):Boolean =
        playRequested && unsuppressed && buffering && !hasError
}
