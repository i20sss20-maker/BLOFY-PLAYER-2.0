package tv.blofy.player.ui.catalog

/** A read cannot erase an already committed page without a newer catalog epoch.
 * Initial empty categories and genuinely committed removals remain representable. */
internal object CatalogPageCommitPolicy {
    fun keepPrevious(hadSamePage: Boolean, replacementEmpty: Boolean, displayedEpoch: Long, readEpoch: Long): Boolean =
        hadSamePage && replacementEmpty && readEpoch <= displayedEpoch
}
