package tv.blofy.player

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppForegroundStateTest {
    @Before fun reset() = AppForegroundState.resetForTest()
    @After fun cleanup() = AppForegroundState.resetForTest()

    @Test fun backgroundMaintenanceIsBlockedWhileAnyActivityIsStarted() {
        assertFalse(AppForegroundState.isForeground)
        AppForegroundState.onActivityStarted()
        assertTrue(AppForegroundState.isForeground)
        AppForegroundState.onActivityStarted()
        AppForegroundState.onActivityStopped()
        assertTrue(AppForegroundState.isForeground)
        AppForegroundState.onActivityStopped()
        assertFalse(AppForegroundState.isForeground)
    }

    @Test fun duplicateStopNeverMakesCounterNegative() {
        AppForegroundState.onActivityStopped()
        assertFalse(AppForegroundState.isForeground)
        AppForegroundState.onActivityStarted()
        AppForegroundState.onActivityStopped()
        AppForegroundState.onActivityStopped()
        assertFalse(AppForegroundState.isForeground)
    }
}
