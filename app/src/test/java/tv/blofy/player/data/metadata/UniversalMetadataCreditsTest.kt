package tv.blofy.player.data.metadata

import org.junit.Assert.*
import org.junit.Test
import tv.blofy.player.ui.details.SourceRatingCards

class UniversalMetadataCreditsTest {
    private fun metadata(
        matched: Boolean = false,
        crew: List<ProviderMetadata.Credit> = emptyList(),
        cast: List<ProviderMetadata.Person> = emptyList()
    ) = ProviderMetadata.Metadata(
        kind="movie", title="4K-SC - Original title (1972)", overview=null,
        rating=8.689, releaseDate="1972-01-01", runtimeMinutes=null,
        genres=emptyList(), posterUrl=null, backdropUrl=null, logoUrl=null,
        cast=cast, crew=crew, tmdbMatched=matched
    )

    @Test fun matchedCentralCreditsReplaceIncorrectProviderCredits() {
        val base=metadata(crew=listOf(ProviderMetadata.Credit("Company","المخرج")))
        val real=ProviderMetadata.Credit("Verified director","Director")
        val person=ProviderMetadata.Person(123,"Actor","Character",null)
        val central=metadata(true,listOf(real),listOf(person))
        val merged=UniversalMetadataClient.overlay(base,central)
        assertEquals(listOf(real),merged.crew)
        assertEquals(listOf(person),merged.cast)
        assertEquals(base.title,merged.title)
        assertTrue(merged.tmdbMatched)
    }

    @Test fun emptyVerifiedCreditsNeverFallBackToMisclassifiedProviderFields() {
        val base=metadata(crew=listOf(ProviderMetadata.Credit("Producer","المخرج")))
        val merged=UniversalMetadataClient.overlay(base,metadata(true))
        assertTrue(merged.crew.isEmpty())
        assertTrue(merged.cast.isEmpty())
    }

    @Test fun independentRatingsAndActualVoteCounts() {
        val info=metadata(true).copy(imdbRating=9.2,imdbVotes=2150000L,tmdbRating=8.7,tmdbVotes=21500L)
        val ratings=SourceRatingCards.ratings(info)
        assertEquals(listOf("IMDb","TMDB"),ratings.map { it.source })
        assertEquals(listOf(2150000L,21500L),ratings.map { it.votes })
        assertTrue(SourceRatingCards.ratings(info.copy(imdbRating=0.0,tmdbRating=Double.NaN)).isEmpty())
    }
}
