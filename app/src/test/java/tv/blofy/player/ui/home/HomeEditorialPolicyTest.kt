package tv.blofy.player.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.blofy.player.data.local.StreamEntity

class HomeEditorialPolicyTest {
    private fun item(key: String, added: Long?, id: Int? = null, provider: String = "p",
                     kind: String = "movie", locked: Boolean = false) =
        StreamEntity(key, provider, key, null, kind, "Same title", addedAt = added,
            catalogTmdbId = id, locked = locked)

    @Test fun latestUsesRealDatesAndExactIdentityWithoutCrossAccountOrLockedContent() {
        val rows = listOf(item("old", 10, 12), item("new", 20, 12),
            item("unknown", null), item("external", 100, provider = "other"),
            item("locked", 90, locked = true), item("series", 30, 12, kind = "series"),
            item("live", 50, kind = "live"), item("noid1", 8), item("noid2", 7))
        assertEquals(listOf("series", "new", "noid1", "noid2"),
            HomeEditorialPolicy.recentlyAdded("p", rows).map { it.key })
        assertEquals(listOf("series"), HomeEditorialPolicy.recentlyAdded("p", rows, 1).map { it.key })
        assertEquals(emptyList<StreamEntity>(), HomeEditorialPolicy.recentlyAdded("", rows))
    }
}
