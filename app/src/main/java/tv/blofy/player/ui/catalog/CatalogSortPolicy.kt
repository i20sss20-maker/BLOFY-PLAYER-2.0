package tv.blofy.player.ui.catalog

import androidx.sqlite.db.SimpleSQLiteQuery

/**
 * Whitelisted sort modes for optional movie/series catalog pages. Defaults to
 * the original provider rowid order so Android 9 boxes do not pay the cost
 * of a 24,000-row sort unless the viewer explicitly chooses one.
 *
 * All provider and category values are SQLite parameters, never SQL text.
 */
internal object CatalogSortPolicy {
    enum class Mode {
        SOURCE, NEWEST, RATING, YEAR, RATING_ASC, IMDB_DESC, IMDB_ASC, TMDB_DESC, TMDB_ASC, TRAKT_DESC, TRAKT_ASC, RT_CRITICS_DESC, RT_CRITICS_ASC, RT_AUDIENCE_DESC, RT_AUDIENCE_ASC;
        val cachedSource: String? get() = when(this) {
            TRAKT_DESC, TRAKT_ASC -> "trakt"
            RT_CRITICS_DESC, RT_CRITICS_ASC -> "rtCritics"
            RT_AUDIENCE_DESC, RT_AUDIENCE_ASC -> "rtAudience"
            else -> null
        }
        val ascending get() = name.endsWith("_ASC")
        val sourceFilter: String? get() = when(this) {
            IMDB_DESC, IMDB_ASC -> "imdb"
            TMDB_DESC, TMDB_ASC -> "tmdb"
            else -> null
        }
        fun next(): Mode = entries[(ordinal + 1) % entries.size]
    }

    fun query(
        providerId: String,
        kind: String,
        categoryId: String?,
        mode: Mode,
        offset: Int,
        limit: Int,
        minRating: Double = 0.0,
        maxRating: Double = 10.0
    ): SimpleSQLiteQuery {
        require(kind == "movie" || kind == "series") { "Not a film or series catalog" }
        require(minRating in 0.0..10.0 && maxRating in minRating..10.0)
        require(mode.cachedSource == null)
        require(mode != Mode.SOURCE) { "SOURCE uses the indexed keyset DAO query" }
        val score = "CASE WHEN REPLACE(TRIM(s.rating), ',', '.') NOT GLOB '*[^0-9.]*' AND CAST(REPLACE(s.rating, ',', '.') AS REAL) BETWEEN 0.01 AND 10.0 THEN CAST(REPLACE(s.rating, ',', '.') AS REAL) ELSE NULL END"
        val order = when (mode) {
            Mode.NEWEST -> "COALESCE(s.addedAt, 0) DESC, s.rowid ASC"
            Mode.RATING, Mode.IMDB_DESC, Mode.TMDB_DESC -> "$score DESC, s.rowid ASC"
            Mode.RATING_ASC, Mode.IMDB_ASC, Mode.TMDB_ASC -> "($score IS NULL) ASC, $score ASC, s.rowid ASC"
            Mode.YEAR -> "CAST(COALESCE(NULLIF(s.year, ''), SUBSTR(s.releaseDate,1,4), '0') AS INTEGER) DESC, s.rowid ASC"
            else -> error("Unreachable")
        }
        val ranged = mode.sourceFilter != null && (minRating > 0.0 || maxRating < 10.0)
        val query = buildString {
            append("SELECT s.* FROM streams s WHERE s.providerId = ? AND s.kind = ?")
            if (categoryId != null) append(" AND s.categoryId = ?")
            if (mode.sourceFilter != null) append(" AND s.ratingOrigin = ? AND ($score) IS NOT NULL")
            if (ranged) append(" AND ($score) BETWEEN ? AND ?")
            append(" ORDER BY $order LIMIT ? OFFSET ?")
        }
        val args = mutableListOf<Any>(providerId, kind)
        if (categoryId != null) args.add(categoryId)
        mode.sourceFilter?.let { args.add(it) }
        if (ranged) { args.add(minRating); args.add(maxRating) }
        args.add(limit.coerceIn(1, 128))
        args.add(offset.coerceAtLeast(0))
        return SimpleSQLiteQuery(query, args.toTypedArray())
    }
}
