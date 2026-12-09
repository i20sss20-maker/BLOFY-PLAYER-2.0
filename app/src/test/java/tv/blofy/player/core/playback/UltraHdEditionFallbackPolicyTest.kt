package tv.blofy.player.core.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class UltraHdEditionFallbackPolicyTest {
    @Test fun actualDimensionsDistinguish4kAnd8k() {
        assertEquals(8, UltraHdEditionFallbackPolicy.resolutionRank(7680, 3200))
        assertEquals(4, UltraHdEditionFallbackPolicy.resolutionRank(3840, 1600))
        assertEquals(2, UltraHdEditionFallbackPolicy.resolutionRank(1920, 1080))
        assertEquals(0, UltraHdEditionFallbackPolicy.resolutionRank(-1, -1))
    }

    @Test fun fixedResolutionVideoDoesNotPretendToHaveLowerRendition() {
        assertEquals(null, UltraHdEditionFallbackPolicy.lowerRendition(8, listOf(8)))
        assertEquals(null, UltraHdEditionFallbackPolicy.lowerRendition(4, listOf(4, 8)))
        assertEquals(4, UltraHdEditionFallbackPolicy.lowerRendition(8, listOf(8, 4, 2)))
        assertEquals(2, UltraHdEditionFallbackPolicy.lowerRendition(4, listOf(4, 2)))
    }

    @Test fun failed4kEditionNeverFallsBackToAnother4kOr8k() {
        assertFalse(UltraHdEditionFallbackPolicy.eligibleEdition("Movie 4K", 4))
        assertFalse(UltraHdEditionFallbackPolicy.eligibleEdition("Movie 8K", 4))
        assertTrue(UltraHdEditionFallbackPolicy.eligibleEdition("Movie 1080p", 4))
        assertTrue(UltraHdEditionFallbackPolicy.eligibleEdition("Movie 4K", 8))
    }

    @Test fun explicitlyLabeledLowerResolutionEditionsAreRankedSafely() {
        assertEquals(4, UltraHdEditionFallbackPolicy.compatibleLowerResolutionRank("Movie 4K UHD"))
        assertEquals(4, UltraHdEditionFallbackPolicy.compatibleLowerResolutionRank("Movie.2160p"))
        assertEquals(3, UltraHdEditionFallbackPolicy.compatibleLowerResolutionRank("Movie 1440p"))
        assertEquals(2, UltraHdEditionFallbackPolicy.compatibleLowerResolutionRank("Movie FHD 1080p"))
        assertEquals(1, UltraHdEditionFallbackPolicy.compatibleLowerResolutionRank("Movie 720p"))
    }

    @Test fun unknownOrEightKLabelsAreNeverChosenAsCompatibilityFallback() {
        listOf("Movie 8K", "Movie 4320p", "Movie Remux", "Movie HEVC", "Movie 10bit", "Movie").forEach {
            assertEquals(0, UltraHdEditionFallbackPolicy.compatibleLowerResolutionRank(it))
        }
    }

    @Test fun thePolicyPrefersFourKOverLowerResolutions() {
        val editions = listOf("Movie 720p", "Movie 1080p", "Movie 4K")
        val selected = editions.maxBy { UltraHdEditionFallbackPolicy.compatibleLowerResolutionRank(it) }
        assertTrue(selected.contains("4K"))
        assertFalse(selected.contains("8K"))
    }
}
