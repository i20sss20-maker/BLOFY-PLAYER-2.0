package tv.blofy.player.core.playback

import org.junit.Assert.*
import org.junit.Test

class SecureVodEngineRelayTest {
    @Test fun permitsOnlyTrustedProgressiveVod() {
        val root = "https://blofyplayer.com/api/v1/stream/media/"
        assertTrue(SecureVodEngineRelay.eligible(root+"movie/123.mkv","movie"))
        assertTrue(SecureVodEngineRelay.eligible(root+"series/123.mp4","episode"))
        assertFalse(SecureVodEngineRelay.eligible(root+"live/123.ts","live"))
        assertFalse(SecureVodEngineRelay.eligible(root+"movie/123.m3u8","movie"))
        assertFalse(SecureVodEngineRelay.eligible("https://other.example.com/api/v1/stream/media/movie/123.mp4","movie"))
        assertFalse(SecureVodEngineRelay.eligible("https://blofyplayer.com/other/movie.mp4","movie"))
        assertFalse(SecureVodEngineRelay.eligible("https://user:pass@blofyplayer.com/api/v1/stream/media/movie/123.mp4","movie"))
    }

    @Test fun permitsSingleBoundedByteRangeOnly() {
        for (value in listOf("bytes=0-","bytes=123-456","bytes=-4096"))
            assertTrue(value,SecureVodEngineRelay.validRange(value))
        for (value in listOf("bytes=1-2,3-4","bytes=-","bytes=1234567890123456-","other=1-2"))
            assertFalse(value,SecureVodEngineRelay.validRange(value))
        assertTrue(SecureVodEngineRelay.validContentRange("bytes 1-99/100"))
        assertFalse(SecureVodEngineRelay.validContentRange("bytes 1-99/abc"))
        assertFalse(SecureVodEngineRelay.validContentRange(null))
    }
}
