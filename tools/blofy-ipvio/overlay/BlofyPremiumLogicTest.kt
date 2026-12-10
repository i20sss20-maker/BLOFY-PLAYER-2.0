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
    @Test fun firstFrameGuardRespectsPauseAndFrameArrival() {
        val guard=BlofyFirstFrameGuard()
        assertFalse(guard.observe("a",0,true))
        assertFalse(guard.observe("a",10000,false))
        assertFalse(guard.observe("a",20000,true))
        guard.rendered("a")
        assertFalse(guard.observe("a",60000,true))
    }
    @Test fun firstFrameGuardBoundsRecoveryAcrossSources() {
        val guard=BlofyFirstFrameGuard()
        assertFalse(guard.observe("a",0,true))
        assertTrue(guard.observe("a",15000,true))
        assertFalse(guard.observe("a",50000,true))
        assertFalse(guard.observe("b",60000,true))
        assertTrue(guard.observe("b",75000,true))
        assertFalse(guard.observe("c",80000,true))
        assertFalse(guard.observe("c",100000,true))
    }
    @Test fun UHDQualityBadgeOnlyUsesKnownLabels() {
        assertEquals("4K",BlofyCinemaQuality("2160p"))
        assertEquals("8K",BlofyCinemaQuality("4320p"))
        assertNull(BlofyCinemaQuality("unknown"))
        assertNull(BlofyCinemaQuality("720p"))
    }
    @Test fun discoveredPlatformAliasesAndCombinedGroups() {
        fun match(name:String,category:String)=BlofyStudioHubs.matches(BlofyStudioHubs.studios.first{it.name==name},category)
        assertTrue(match("Prime Video","GERMANY PRIME"))
        assertTrue(match("Prime Video","FR - AMAZONE"))
        assertTrue(match("Paramount+","GERMANY PARAMOUNT+ & MTV STUDIOS"))
        assertTrue(match("Watch IT","مسلسلات واتش ات الأصلية"))
        assertTrue(match("TOD","مسلسلات تود الاصلية"))
        assertTrue(match("Viu","مسلسلات فيو الأصلية"))
        assertTrue(match("Discovery+","ديسكفري + مدبلج"))
        assertTrue(match("SkyShowtime","NETHERLANDS SKY SHOWTIME"))
        assertFalse(match("Showtime","NETHERLANDS SKY SHOWTIME"))
        assertTrue(match("Atresplayer / STARZ / RTVE","ESPAÑA ATRESPLAYER - STARZ - RTVE"))
        assertFalse(match("Netflix","EN - NEW RELEASE"))
        assertEquals(65,BlofyStudioHubs.studios.map{it.name}.distinct().size)
    }
}
