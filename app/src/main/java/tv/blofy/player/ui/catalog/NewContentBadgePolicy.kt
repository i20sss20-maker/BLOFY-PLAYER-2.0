package tv.blofy.player.ui.catalog

/** "NEW" means recently added/updated in the subscription catalog, not a guessed release year. */
internal object NewContentBadgePolicy {
    private const val WINDOW_MS = 7L * 24 * 60 * 60 * 1000

    fun show(kind: String, addedAt: Long?, nowMs: Long): Boolean {
        if (kind != "movie" && kind != "series") return false
        val timestamp = addedAt ?: return false
        // Xtream typically sends seconds; some gateways send milliseconds.
        val millis = when (timestamp) {
            in 946684800L..9999999999L -> timestamp * 1000L
            in 946684800000L..9999999999999L -> timestamp
            else -> return false
        }
        return millis <= nowMs && nowMs - millis < WINDOW_MS
    }
}
