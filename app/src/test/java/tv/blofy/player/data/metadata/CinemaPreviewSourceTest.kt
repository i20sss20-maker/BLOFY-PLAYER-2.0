package tv.blofy.player.data.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaPreviewSourceTest {
    @Test fun approvedClipUsesOnlyTheConfiguredHttpsOrigin() {
        val origin = "https://api.blofyplayer.com"
        val path = "/media/cinema-previews/clip_123.mp4"
        assertEquals(origin + path, CinemaPreviewSource.approvedClip(origin, path))
        assertNull(CinemaPreviewSource.approvedClip("http://api.blofyplayer.com", path))
        assertNull(CinemaPreviewSource.approvedClip("https://user@api.blofyplayer.com", path))
        for (forbidden in listOf("https://example.com/file.mp4", "//example.com/file.mp4",
            "/media/cinema-previews/../file.mp4", "/media/cinema-previews/%2e%2e.mp4",
            "/media/cinema-previews/file.mp4?key=123", "/media/cinema-previews/file.html")) {
            assertNull(CinemaPreviewSource.approvedClip(origin, forbidden))
        }
    }

    @Test fun officialLinkAcceptsOnlyAnExactYouTubeWatchUrl() {
        assertTrue(CinemaPreviewSource.officialLink("https://www.youtube.com/watch?v=EJJedP2_7_k"))
        assertFalse(CinemaPreviewSource.officialLink("https://www.youtube.com.example.com/watch?v=EJJedP2_7_k"))
    }
}
