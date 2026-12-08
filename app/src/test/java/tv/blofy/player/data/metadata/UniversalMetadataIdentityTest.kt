package tv.blofy.player.data.metadata

import org.junit.Assert.*
import org.junit.Test

class UniversalMetadataIdentityTest {
    @Test fun compoundCatalogEditionLabelsPreserveActualIdentity() {
        assertEquals(UniversalMetadataIdentity.Identity("Dream",2026),
            UniversalMetadataIdentity.forContent("series","AR-AS-S - Dream (2026)",null,null,null))
        assertEquals(UniversalMetadataIdentity.Identity("جريمة قلب",2026),
            UniversalMetadataIdentity.forContent("series","4K-SH - جريمة قلب (2026)",null,null,null))
        assertEquals("AR-AS-S Story",UniversalMetadataIdentity.build("AR-AS-S Story (2026)",null,null,null)?.title)
        assertNull(UniversalMetadataIdentity.build("4K-SH - Dream (2026)","2025",null,null))
    }

    @Test fun knownQualityPrefixRemovedButPartNumberPreserved() {
        assertEquals(UniversalMetadataIdentity.Identity("The Godfather",1972),
            UniversalMetadataIdentity.build("4K-SC - The Godfather (1972)",null,null,null))
        assertEquals(UniversalMetadataIdentity.Identity("The Godfather: Part II",1974),
            UniversalMetadataIdentity.build("The Godfather: Part II (1974)",null,null,null))
    }
    @Test fun observedNfPrefixIsRemovedOnlyForLookup() {
        assertEquals(UniversalMetadataIdentity.Identity("Higher Power",2018),
            UniversalMetadataIdentity.build("NF - Higher Power",null,null,"2018-05-11"))
        assertNull(UniversalMetadataIdentity.build("NF - Higher Power",null,null,null))
        assertEquals(UniversalMetadataIdentity.Identity("NF Story",2018),
            UniversalMetadataIdentity.build("NF Story (2018)",null,null,null))
    }
    @Test fun dateFallbackAndConflicts() {
        assertEquals(1977, UniversalMetadataIdentity.build("Close Encounters of the Third Kind","0",null,"1977-11-16")?.year)
        assertNull(UniversalMetadataIdentity.build("The Godfather (1972)","1974",null,null))
        assertNull(UniversalMetadataIdentity.build("https://example.invalid/movie", "1977",null,null))
    }
    @Test fun sourceRatingOnlyDisplaysValidNonzeroValue() {
        assertNull(UniversalMetadataIdentity.sourceRating("0"))
        assertNull(UniversalMetadataIdentity.sourceRating("NaN"))
        assertNull(UniversalMetadataIdentity.sourceRating("12"))
        assertEquals("8.7",UniversalMetadataIdentity.sourceRating("8.689"))
    }

    @Test fun seriesPremiereWinsOverLatestSeasonYearButNotTitleConflict() {
        assertEquals(UniversalMetadataIdentity.Identity("Breaking Bad",2008),
            UniversalMetadataIdentity.forContent("series","Breaking Bad","2013",null,"2008-01-20"))
        assertEquals(2008,UniversalMetadataIdentity.forContent("series","NF - Breaking Bad",null,null,"2008-01-20")?.year)
        assertNull(UniversalMetadataIdentity.forContent("series","Breaking Bad (2013)",null,null,"2008-01-20"))
        assertNull(UniversalMetadataIdentity.forContent("movie","Film (2013)","2008",null,"2013-01-20"))
    }
    @Test fun observedCountrySuffixAfterYearDoesNotBreakSeriesMatch() {
        assertEquals(UniversalMetadataIdentity.Identity("Marble Hall Murders",2026),
            UniversalMetadataIdentity.forContent("series","Marble Hall Murders (2026) (GB)",null,null,null))
        assertEquals(UniversalMetadataIdentity.Identity("NF Story",2026),
            UniversalMetadataIdentity.forContent("series","NF Story (2026)",null,null,null))
    }
    @Test fun qualityAndNetflixEditionShareTitleButDifferentPartsStaySeparate() {
        val original = UniversalMetadataIdentity.build("John Wick: Chapter 4 (2023)",null,null,null)
        assertEquals(UniversalMetadataIdentity.Identity("John Wick: Chapter 4",2023),original)
        assertEquals(original,UniversalMetadataIdentity.build("4K-NF - John Wick: Chapter 4 (2023)",null,null,null))
        assertEquals(original,UniversalMetadataIdentity.build("NF - John Wick: Chapter 4 (2023)",null,null,null))
        assertNotEquals(original,UniversalMetadataIdentity.build("John Wick: Chapter 3 (2019)",null,null,null))
    }
    @Test fun externalXtreamAndM3uEditionsShareExactMetadataIdentity() {
        val expected=UniversalMetadataIdentity.Identity("John Wick: Chapter 4",2023)
        assertEquals(expected,UniversalMetadataIdentity.build("[AR] 4K-NF - John Wick: Chapter 4 (2023) [2160P]",null,null,null))
        assertEquals(expected,UniversalMetadataIdentity.build("EN | John Wick: Chapter 4 [FHD] (2023)",null,null,null))
        assertNull(UniversalMetadataIdentity.build("[AR] John Wick: Chapter 4 [4K]",null,null,null))
        assertNull(UniversalMetadataIdentity.build("EN - John Wick: Chapter 4 (2023) [HD]","2019",null,null))
        assertEquals("AR Story",UniversalMetadataIdentity.build("AR Story (2023)",null,null,null)?.title)
    }
    @Test fun idHintsAreBoundToKindAndRejectConflictingEvidence() {
        assertEquals(123,CatalogMetadataIds.tmdb(123.0,"123"))
        assertNull(CatalogMetadataIds.tmdb(123,124))
        assertNull(CatalogMetadataIds.tmdb(123.5))
        assertEquals("tt1234567",CatalogMetadataIds.imdb("tt1234567"))
        assertNull(CatalogMetadataIds.imdb("1234567"))
        val missingYear=UniversalMetadataIdentity.forCatalog("movie","[AR] Cinema Test",null,null,null,123,null)
        assertEquals(UniversalMetadataIdentity.Lookup("Cinema Test",null,123,null),missingYear)
        assertNull(UniversalMetadataIdentity.forCatalog("movie","Cinema Test (2018)","2019",null,null,123,null))
        assertNull(UniversalMetadataIdentity.forCatalog("live","Cinema Test",null,null,null,123,null))
    }
    @Test fun topShelfAndQualityEditionsMatchButRealTopTitlesAndPartsStayLiteral() {
        val expected=UniversalMetadataIdentity.Identity("John Wick: Chapter 4",2023)
        assertEquals(expected,UniversalMetadataIdentity.build("TOP 100 - 8K-NF - John Wick: Chapter 4 (2023) [4320P]",null,null,null))
        assertEquals(expected,UniversalMetadataIdentity.build("[TOP IMDb] John Wick: Chapter 4 (2023) - HDR",null,null,null))
        assertEquals(expected,UniversalMetadataIdentity.build("[VIP] [8K] John Wick: Chapter 4 (2023)",null,null,null))
        assertEquals("Top Gun",UniversalMetadataIdentity.build("Top Gun (1986)",null,null,null)?.title)
        assertEquals("Top Five",UniversalMetadataIdentity.build("Top Five (2014)",null,null,null)?.title)
        assertNull(UniversalMetadataIdentity.build("TOP - John Wick: Chapter 4 (2023)","2019",null,null))
        assertNotEquals(expected,UniversalMetadataIdentity.build("TOP - John Wick: Chapter 3 (2019)",null,null,null))
    }
    @Test fun markedSeasonEditionsMatchSeriesButKeepActualTitleAndYearConflicts() {
        val expected=UniversalMetadataIdentity.Identity("Breaking Bad",2008)
        assertEquals(expected,UniversalMetadataIdentity.forContent("series","TOP - NF - Breaking Bad [Season 3] (2008)",null,null,null))
        assertEquals(expected,UniversalMetadataIdentity.forContent("series","Breaking Bad - S03","2010",null,"2008-01-20"))
        assertNull(UniversalMetadataIdentity.forContent("series","Breaking Bad [S03] (2010)",null,null,"2008-01-20"))
        assertEquals("The Last Season",UniversalMetadataIdentity.forContent("series","The Last Season (2023)",null,null,null)?.title)
    }
    @Test fun bracketedYearsAndLowercaseEditionTagsPreserveExactIdentity() {
        val expected=UniversalMetadataIdentity.Identity("The Godfather: Part II",1974)
        assertEquals(expected,UniversalMetadataIdentity.build("[ar] 4K-SC - The Godfather: Part II [1974] [fhd]",null,null,null))
        assertNull(UniversalMetadataIdentity.build("The Godfather: Part II [1974]","1972",null,null))
        assertEquals("AR Story",UniversalMetadataIdentity.build("AR Story [2023]",null,null,null)?.title)
    }
    @Test fun auditedCatalogEditionCodesPreserveExactNamesYearsAndParts() {
        assertEquals("Clayface",UniversalMetadataIdentity.build("4K-TOP - Clayface (2026)",null,null,null)?.title)
        assertEquals("The Afterparty",UniversalMetadataIdentity.forContent("series","4K-A+ - The Afterparty (2022) (US)",null,null,null)?.title)
        assertEquals("Novocaine",UniversalMetadataIdentity.build("AR-SUBS - Novocaine (2025)",null,null,null)?.title)
        assertEquals("Heavy Trip",UniversalMetadataIdentity.forCatalog("movie","NL - Heavy Trip",null,null,null,460048,null)?.title)
        assertEquals("The Godfather: Part II",UniversalMetadataIdentity.build("4K-DE-DV - The Godfather: Part II (1974)",null,null,null)?.title)
        assertEquals("007 - Dr. No",UniversalMetadataIdentity.build("007 - Dr. No (1962)",null,null,null)?.title)
        assertEquals("REBEL MOON - Part One",UniversalMetadataIdentity.build("REBEL MOON - Part One (2023)",null,null,null)?.title)
        assertEquals("The Dark Knight Rises",UniversalMetadataIdentity.build("4K-OSN+ -The Dark Knight Rises (2012)",null,null,null)?.title)
        assertNull(UniversalMetadataIdentity.forCatalog("movie","AR-SUBS - Novocaine (2025)","2001",null,null,1195506,null))
    }
    @Test fun observedGreekSeriesLabelsMatchTheSameSeriesBeforeOpeningDetails() {
        assertEquals(UniversalMetadataIdentity.Identity("Breaking Bad",2008),
            UniversalMetadataIdentity.forContent("series","GR - Breaking Bad","2008",null,null))
        assertEquals(UniversalMetadataIdentity.Identity("Reacher",2022),
            UniversalMetadataIdentity.forContent("series","GR - Reacher (2022)",null,null,null))
        assertEquals("GR Story",UniversalMetadataIdentity.build("GR Story (2022)",null,null,null)?.title)
        assertNull(UniversalMetadataIdentity.forContent("series","GR - Reacher (2022)","2023",null,null))
    }
    @Test fun osnSeriesIdentityMatchesWithoutSourcePrefix() {
        assertEquals(UniversalMetadataIdentity.Identity("And Just Like That...",2021),
            UniversalMetadataIdentity.forContent("series","4K-OSN+ - And Just Like That... (2021)",null,null,null))
    }
}

class MetadataConfigCachePolicyTest {
    @Test fun transientConfigFailureDoesNotEraseValidCache() {
        assertFalse(MetadataConfigCachePolicy.shouldInvalidate(false,false))
    }
    @Test fun explicitProviderShutdownInvalidatesCache() {
        assertTrue(MetadataConfigCachePolicy.shouldInvalidate(true,false))
        assertFalse(MetadataConfigCachePolicy.shouldInvalidate(true,true))
    }
}

class MetadataPosterLifetimeTest {
    @Test fun ratingOnlyUsesRemainingServerLifetime() {
        assertEquals(83_416_826L,MetadataPosterLifetime.bound(83_416_826L,false))
        assertEquals(86_400_000L,MetadataPosterLifetime.bound(Long.MAX_VALUE,false))
        assertEquals(0L,MetadataPosterLifetime.bound(-1L,false))
    }
    @Test fun artworkLifetimeIsNotExtended() {
        assertEquals(300_000L,MetadataPosterLifetime.bound(83_416_826L,true))
        assertEquals(12_000L,MetadataPosterLifetime.bound(12_000L,true))
    }
}
