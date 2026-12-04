package tv.blofy.player.core.text

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamFtsPrefixTest {
    @Test fun normalizedBarePrefixesUseImplicitAndAcrossFts4Versions() {
        assertEquals("eur* trip*", ArabicSearchNormalizer.ftsQuery("eur trip"))
        assertEquals("اح*", ArabicSearchNormalizer.ftsQuery("أح"))
        assertEquals("euro* or* trip*", ArabicSearchNormalizer.ftsQuery("Euro OR \"Trip\""))
        assertEquals("اح* 2026*", ArabicSearchNormalizer.ftsQuery("أح ۲۰۲۶"))
    }
}
