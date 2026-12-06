package tv.blofy.player.data.metadata

import java.util.Locale

/** Normalize ratings at the source boundary; never infer a brand from a numeric value. */
object RatingDisplay {
    fun score(raw: Any?, max: Double = 10.0): Double? =
        raw?.toString()?.trim()?.replace(',', '.')?.toDoubleOrNull()
            ?.takeIf { it.isFinite() && it > 0.0 && it <= max }
            ?.let { it * 10.0 / max }

    fun catalog(rating: Any?, fiveBased: Any?): String? =
        (score(rating) ?: score(fiveBased, 5.0))?.let { String.format(Locale.US, "%.1f", it) }

    fun origin(raw: Any?): String? = when (raw?.toString()?.trim()?.lowercase(Locale.ROOT)) {
        "imdb" -> "imdb"
        "tmdb" -> "tmdb"
        "provider" -> "provider"
        else -> null
    }

    fun sourceLabel(source: String?): String = when (origin(source)) {
        "imdb" -> "IMDb"
        "tmdb" -> "TMDB"
        else -> "★"
    }

    fun badge(raw: Any?, source: String? = null): String? =
        score(raw)?.let { String.format(Locale.US, "%s %.1f/10", sourceLabel(source), it) }

    // Explicit provenance is valid only alongside a usable score from the same response.
    fun catalogOrigin(raw: Any?, rating: Any?, fiveBased: Any?): String? =
        origin(raw)?.takeIf { catalog(rating, fiveBased) != null }
}
