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

    fun badge(raw: Any?): String? =
        score(raw)?.let { String.format(Locale.US, "★ %.1f/10", it) }
}
