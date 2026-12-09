package tv.blofy.player.core.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class UltraHdEditionFallbackPolicyTest {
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
