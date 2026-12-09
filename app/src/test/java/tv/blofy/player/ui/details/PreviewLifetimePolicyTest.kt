package tv.blofy.player.ui.details

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewLifetimePolicyTest {
    @Test fun automaticPreviewStopsWithoutLimitingExplicitPlayback() {
        assertFalse(PreviewLifetimePolicy.autoFinished(false,0L,90_000L))
        assertFalse(PreviewLifetimePolicy.autoFinished(false,100L,25_099L))
        assertTrue(PreviewLifetimePolicy.autoFinished(false,100L,25_100L))
        assertFalse(PreviewLifetimePolicy.autoFinished(true,100L,90_000L))
        assertFalse(PreviewLifetimePolicy.autoFinished(false,100L,99L))
    }
}
