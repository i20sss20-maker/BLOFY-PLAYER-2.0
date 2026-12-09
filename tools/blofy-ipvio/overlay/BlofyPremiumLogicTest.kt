package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyPremiumLogicTest {
    @Test fun labelledStudioCategoriesOnly() {
        val netflix=BlofyStudioHubs.studios.first { it.name=="Netflix" }
        assertTrue(BlofyStudioHubs.matches(netflix,"AR - NETFLIX 4K"))
        assertFalse(BlofyStudioHubs.matches(netflix,"NotNetflix"))
        assertFalse(BlofyStudioHubs.matches(netflix,"Drama"))
        val disney=BlofyStudioHubs.studios.first { it.name=="Disney+" }
        assertTrue(BlofyStudioHubs.matches(disney,"Disney+ Originals"))
    }
    @Test fun unknownFinancialFactsAreNotPresentedAsZero() {
        assertNull(BlofyProductionFacts.positive(0))
        assertNull(BlofyProductionFacts.positive(-1))
        assertEquals(123L,BlofyProductionFacts.positive(123L))
    }
}
