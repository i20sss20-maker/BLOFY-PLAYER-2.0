package tv.blofy.player.core.text

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamFtsPrefixTest {
    @Test fun sqliteFts4PrefixStarRemainsInsideQuotedToken() {
        assertEquals("\"eur*\" AND \"trip*\"",ArabicSearchNormalizer.ftsQuery("eur trip"))
        assertEquals("\"اح*\"",ArabicSearchNormalizer.ftsQuery("أح"))
    }
}
