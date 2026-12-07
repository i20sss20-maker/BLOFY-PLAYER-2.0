package tv.blofy.player.ui.catalog

import org.junit.Assert.*
import org.junit.Test

class NewContentBadgePolicyTest {
    private val now = 1796660000000L
    private val day = 86400000L
    @Test fun recentMovieSeconds() = assertTrue(NewContentBadgePolicy.show("movie",(now-day)/1000,now))
    @Test fun recentSeriesMilliseconds() = assertTrue(NewContentBadgePolicy.show("series",now-day,now))
    @Test fun expired() = assertFalse(NewContentBadgePolicy.show("movie",now-7*day,now))
    @Test fun missingAndInvalid() {
        assertFalse(NewContentBadgePolicy.show("movie",null,now))
        assertFalse(NewContentBadgePolicy.show("series",0L,now))
        assertFalse(NewContentBadgePolicy.show("movie",now+day,now))
        assertFalse(NewContentBadgePolicy.show("live",now-day,now))
        assertFalse(NewContentBadgePolicy.show("movie",Long.MAX_VALUE,now))
    }
}
