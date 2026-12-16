package tv.blofy.player.ui.catalog

import androidx.sqlite.db.SimpleSQLiteQuery

/** Bounded catalog reads. Sort and release period are independent. */
internal object CatalogSortPolicy {
    enum class Mode {
        SOURCE, NEWEST, RATING, YEAR;
        fun next(): Mode = entries[(ordinal + 1) % entries.size]
    }

    enum class Period(val first: Int?, val last: Int?) {
        ALL(null,null), FROM_2020(2020,2099), YEARS_2010(2010,2019),
        YEARS_2000(2000,2009), BEFORE_2000(1870,1999);
        fun next(): Period = entries[(ordinal + 1) % entries.size]
    }

    // Require an actual four-digit year, not an integer prefix of malformed text.
    // A malformed explicit year must not suppress a valid releaseDate fallback.
    private val yearText = "TRIM(s.year)"
    private val dateYear = "SUBSTR(TRIM(s.releaseDate),1,4)"
    private fun validYear(expr: String) =
        "(LENGTH($expr)=4 AND $expr NOT GLOB '*[^0-9]*' AND CAST($expr AS INTEGER) BETWEEN 1870 AND 2099)"
    private val releaseYear = "CASE WHEN ${validYear(yearText)} THEN CAST($yearText AS INTEGER) " +
        "WHEN ${validYear(dateYear)} THEN CAST($dateYear AS INTEGER) ELSE NULL END"

    private fun where(providerId: String,kind: String,categoryId: String?,period: Period): Pair<String,MutableList<Any>> {
        require(kind in setOf("movie","series"))
        val args=mutableListOf<Any>(providerId,kind)
        val sql=buildString {
            append(" FROM streams s WHERE s.providerId = ? AND s.kind = ?")
            if (categoryId != null) { append(" AND s.categoryId = ?"); args.add(categoryId) }
            if (period.first != null && period.last != null) {
                append(" AND ($releaseYear) BETWEEN ? AND ?")
                args.add(period.first); args.add(period.last)
            }
        }
        return sql to args
    }

    fun query(providerId: String,kind: String,categoryId: String?,mode: Mode,offset: Int,limit: Int,
              period: Period = Period.ALL): SimpleSQLiteQuery {
        require(mode != Mode.SOURCE || period != Period.ALL) { "Unfiltered SOURCE uses indexed keyset DAO query" }
        val order = when (mode) {
            Mode.NEWEST -> "COALESCE(s.addedAt, 0) DESC, s.rowid ASC"
            Mode.RATING -> "CASE WHEN REPLACE(TRIM(s.rating), ',', '.') NOT GLOB '*[^0-9.]*' AND CAST(REPLACE(s.rating, ',', '.') AS REAL) BETWEEN 0.01 AND 10.0 THEN CAST(REPLACE(s.rating, ',', '.') AS REAL) ELSE 0 END DESC, s.rowid ASC"
            Mode.YEAR -> "($releaseYear) DESC, s.rowid ASC"
            Mode.SOURCE -> "s.rowid ASC"
        }
        val (where,args)=where(providerId,kind,categoryId,period)
        args.add(limit.coerceIn(1,128));args.add(offset.coerceAtLeast(0))
        return SimpleSQLiteQuery("SELECT s.*$where ORDER BY $order LIMIT ? OFFSET ?",args.toTypedArray())
    }

    fun count(providerId: String,kind: String,categoryId: String?,period: Period): SimpleSQLiteQuery {
        val (where,args)=where(providerId,kind,categoryId,period)
        return SimpleSQLiteQuery("SELECT COUNT(*)$where",args.toTypedArray())
    }
}
