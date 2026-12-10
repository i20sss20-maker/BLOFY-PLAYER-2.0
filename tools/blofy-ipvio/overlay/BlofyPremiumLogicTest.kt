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
    @Test fun bilingualProviderCategories() {
        fun match(name: String, category: String) = BlofyStudioHubs.matches(BlofyStudioHubs.studios.first { it.name==name },category)
        assertTrue(match("Netflix","عربي | نتفلكس 4K"))
        assertTrue(match("Netflix","نتفليكس"))
        assertTrue(match("OSN+","4K-OSN+"))
        assertTrue(match("Apple TV+","AR | APPLE"))
        assertTrue(match("Apple TV+","أبل تي في"))
        assertTrue(match("Prime Video","GR-PRIME AMAZON"))
        assertTrue(match("Prime Video","أمازون برايم"))
        assertTrue(match("Shahid","AR - شاهد VIP"))
        assertFalse(match("OSN+","BOSNIA"))
        assertFalse(match("Prime Video","Amazonian drama"))
    }
    @Test fun unknownFinancialFactsAreNotPresentedAsZero() {
        assertNull(BlofyProductionFacts.positive(0))
        assertNull(BlofyProductionFacts.positive(-1))
        assertEquals(123L,BlofyProductionFacts.positive(123L))
    }
}
