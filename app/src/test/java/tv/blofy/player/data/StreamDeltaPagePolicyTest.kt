package tv.blofy.player.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamDeltaPagePolicyTest {
    @Test fun validPagesAdvanceOrComplete() {
        assertTrue(StreamDeltaPagePolicy.accepts(0L,120L,false,120))
        assertTrue(StreamDeltaPagePolicy.accepts(120L,null,true,0))
    }
    @Test fun malformedPagesNeverReachRoom() {
        assertFalse(StreamDeltaPagePolicy.accepts(120L,120L,false,120))
        assertFalse(StreamDeltaPagePolicy.accepts(120L,119L,false,1))
        assertFalse(StreamDeltaPagePolicy.accepts(0L,null,false,120))
        assertFalse(StreamDeltaPagePolicy.accepts(0L,120L,false,0))
        assertFalse(StreamDeltaPagePolicy.accepts(0L,null,true,121))
    }
}
