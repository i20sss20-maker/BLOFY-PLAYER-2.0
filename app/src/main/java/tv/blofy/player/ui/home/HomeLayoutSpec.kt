package tv.blofy.player.ui.home

/** Uses the current window so a tablet in split screen receives the compact layout. */
internal data class HomeLayoutSpec(val width: Int, val height: Int, val remote: Boolean, val cinematicIconRail: Boolean = false) {
    val compact = !remote && width < 600
    val gutter = if (compact) 16 else if (remote) 20 else 18
    val compactIconRail = remote && cinematicIconRail
    val railWidth = if (compactIconRail) 76 else if (remote) 150 else 136
    val railRowHeight = if (remote) (if (height <= 600) 44 else 48) else 48
    val posterWidth = when {
        compact -> ((width - gutter * 2 - 28) / 2.5f).toInt().coerceIn(104, 148)
        remote -> ((width - gutter * 2 - railWidth - 22 - 10) / 5 - 12).coerceAtLeast(88)
        width < 1000 -> 122
        else -> 140
    }
    val continueCardWidth = (posterWidth * 2).coerceAtLeast(216).coerceAtMost((width - gutter * 2).coerceAtLeast(216))
    val continueArtworkHeight = continueCardWidth * 9 / 16
    val continueCardHeight = continueArtworkHeight + 60
    val heroHeight = when {
        compact -> (height * .56f).toInt().coerceIn(340, 430)
        remote && height <= 600 -> 224
        else -> 274
    }
    val actionHeight = if (remote) 34 else 48
}
