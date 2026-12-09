package tv.blofy.player.core.playback

/** Conservative edition selection after an 8K hardware-decoder failure. */
internal object UltraHdEditionFallbackPolicy {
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
