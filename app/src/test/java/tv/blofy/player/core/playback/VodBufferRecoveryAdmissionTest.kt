package tv.blofy.player.core.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VodBufferRecoveryAdmissionTest {
    @Test fun retriesOnlyActiveBufferingAndNeverPausedOrSuppressed() {
        assertTrue(VodBufferRecoveryAdmission.allowed(true,true,true,false))
        assertFalse(VodBufferRecoveryAdmission.allowed(false,true,true,false))
        assertFalse(VodBufferRecoveryAdmission.allowed(true,false,true,false))
        assertFalse(VodBufferRecoveryAdmission.allowed(true,true,false,false))
        assertFalse(VodBufferRecoveryAdmission.allowed(true,true,true,true))
    }
}
