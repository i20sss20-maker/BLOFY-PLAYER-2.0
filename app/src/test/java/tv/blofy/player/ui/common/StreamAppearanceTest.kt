package tv.blofy.player.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamAppearanceTest {
    @Test fun cinemaIsDefaultAndUnknownValuesAreSafe() {
        assertEquals(StreamAppearance.Mode.CINEMA,StreamAppearance.parse(null))
        assertEquals(StreamAppearance.Mode.CINEMA,StreamAppearance.parse("cinema"))
        assertEquals(StreamAppearance.Mode.CINEMA,StreamAppearance.parse("unknown"))
    }
    @Test fun alternateModesAreExplicit() {
        assertEquals(StreamAppearance.Mode.STREAM,StreamAppearance.parse("stream"))
        assertEquals(StreamAppearance.Mode.LITE,StreamAppearance.parse("lite"))
    }
}
