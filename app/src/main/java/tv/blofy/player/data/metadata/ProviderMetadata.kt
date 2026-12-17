package tv.blofy.player.data.metadata

/** Metadata models populated only from the active provider/server. */
object ProviderMetadata {
    data class Person(val id: Int, val name: String, val character: String?, val profileUrl: String?, val tmdbId: Int? = null)
    data class Credit(val name: String, val job: String, val profileUrl: String? = null, val tmdbId: Int? = null)
    data class Award(val name: String, val category: String?, val year: Int?, val won: Boolean, val source: String)
    data class Studio(val name: String, val logoUrl: String?)
    data class Metadata(
        val kind: String, val title: String, val overview: String?, val rating: Double?, val releaseDate: String?,
        val runtimeMinutes: Int?, val genres: List<String>, val posterUrl: String?, val backdropUrl: String?,
        val logoUrl: String?, val trailerUrl: String? = null, val cast: List<Person>, val crew: List<Credit>,
        val countries: List<String> = emptyList(), val originalLanguage: String? = null, val status: String? = null,
        val networks: List<String> = emptyList(),
        val imdbRating: Double? = null, val tmdbRating: Double? = null,
        val imdbVotes: Long? = null, val tmdbVotes: Long? = null,
        val tmdbMatched: Boolean = false,
        val studios: List<Studio> = emptyList(),
        val networkLogos: List<Studio> = emptyList(),
        val certification: String? = null,
        val budgetUsd: Long? = null,
        val revenueUsd: Long? = null,
        val collectionName: String? = null,
        val tmdbId: Int? = null,
        val collectionId: Int? = null,
        val trailerSource: String? = null,
        val awards: List<Award>? = null,
        val recommendedTmdbIds: List<Int>? = null,
        val traktRatingPercent: Double? = null,
        val rottenTomatoesCriticsPercent: Double? = null,
        val rottenTomatoesAudiencePercent: Double? = null
    )
}
