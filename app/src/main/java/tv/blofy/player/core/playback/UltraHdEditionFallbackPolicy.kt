package tv.blofy.player.core.playback

/** Conservative edition selection after an 8K hardware-decoder failure. */
internal object UltraHdEditionFallbackPolicy {
    /** Actual dimensions, not filename, establish the failed resolution. */
    fun resolutionRank(width: Int, height: Int): Int = when {
        width >= 7680 || height >= 4320 -> 8
        width >= 3840 || height >= 2160 -> 4
        width >= 2560 || height >= 1440 -> 3
        width >= 1920 || height >= 1080 -> 2
        width >= 1280 || height >= 720 -> 1
        else -> 0
    }

    fun eligibleEdition(name: String, failedRank: Int): Boolean =
        compatibleLowerResolutionRank(name) in 1 until failedRank

    /** Select only a genuinely advertised, supported lower video rendition.
     * Never pretend that a single fixed-resolution file can be downscaled by track selection. */
    fun lowerRendition(failedRank: Int, supportedRanks: List<Int>): Int? =
        supportedRanks.filter { it in 1 until failedRank }.maxOrNull()

    /**
     * Return a positive rank only when the edition name explicitly advertises a
     * resolution below 8K. Unknown labels are deliberately not guessed.
     */
    fun compatibleLowerResolutionRank(name: String): Int {
        val value = name.lowercase(java.util.Locale.ROOT)
            .replace('_', ' ')
            .replace('-', ' ')
        if (Regex("""(^|[^a-z0-9])(8k|4320p|4320)([^a-z0-9]|$)""").containsMatchIn(value)) return 0
        return when {
            Regex("""(^|[^a-z0-9])(4k|uhd|2160p|2160)([^a-z0-9]|$)""").containsMatchIn(value) -> 4
            Regex("""(^|[^a-z0-9])(1440p|1440)([^a-z0-9]|$)""").containsMatchIn(value) -> 3
            Regex("""(^|[^a-z0-9])(1080p|1080|fhd|full ?hd)([^a-z0-9]|$)""").containsMatchIn(value) -> 2
            Regex("""(^|[^a-z0-9])(720p|720)([^a-z0-9]|$)""").containsMatchIn(value) -> 1
            else -> 0
        }
    }
}
