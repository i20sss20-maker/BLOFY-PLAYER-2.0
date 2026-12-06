package tv.blofy.player.data.metadata
import org.junit.Assert.*
import org.junit.Test
class RatingDisplayTest {
    @Test fun brandsOnlyExplicitSources() {
        assertEquals("IMDb 9.3/10", RatingDisplay.badge("9.3", "imdb"))
        assertEquals("TMDB 8.7/10", RatingDisplay.badge("8.7", "tmdb"))
        assertEquals("★ 9.3/10", RatingDisplay.badge("9.3", null))
        assertNull(RatingDisplay.catalogOrigin("imdb", "0", null))
        assertNull(RatingDisplay.catalogOrigin("unknown", "9.3", null))
    }
    @Test fun normalizesAndRejectsInvalidRatings() {
        assertEquals("9.3", RatingDisplay.catalog("9.3", "2.0"))
        assertEquals("8.6", RatingDisplay.catalog(null, "4.3"))
        assertEquals("8.5", RatingDisplay.catalog("8,5", null))
        assertEquals("★ 9.3/10", RatingDisplay.badge("9.3"))
        listOf("0", "-1", "11", "NaN", "null", "").forEach { assertNull(RatingDisplay.badge(it)) }
    }
}
