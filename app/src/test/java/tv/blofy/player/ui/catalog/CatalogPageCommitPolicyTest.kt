package tv.blofy.player.ui.catalog

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogPageCommitPolicyTest {
    @Test fun emptyReadCannotEraseCommittedSameCategory() {
        assertTrue(CatalogPageCommitPolicy.keepPrevious(true, true, 100L, 100L))
        assertTrue(CatalogPageCommitPolicy.keepPrevious(true, true, 100L, 99L))
        assertFalse(CatalogPageCommitPolicy.keepPrevious(true, false, 100L, 100L))
        assertFalse(CatalogPageCommitPolicy.keepPrevious(false, true, 100L, 100L))
        assertFalse(CatalogPageCommitPolicy.keepPrevious(true, true, 100L, 101L))
    }
}
