package tv.blofy.player.core.identity

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class ExternalHlsRoutesTest {
    private val root = "https://provider.example.com/live/user/password/index.m3u8?token=secret".toHttpUrl()

    @Test fun masterAndMediaUrisAreOpaqueAndStable() {
        val routes = ExternalHlsRoutes(root)
        val master = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="Arabic",URI="audio.m3u8?key=secret"
            #EXT-X-STREAM-INF:BANDWIDTH=8000000,RESOLUTION=3840x2160,AUDIO="a"
            high.m3u8
        """.trimIndent()
        val output = routes.rewrite(master,root)
        assertFalse(output.contains("secret"))
        assertFalse(output.contains("password"))
        assertTrue(output.contains("3840x2160"))
        assertEquals(output,routes.rewrite(master,root))
        assertTrue(output.lines().last().endsWith(".m3u8"))
        val media = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin?token=secret"
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:4,
            segment.ts
        """.trimIndent()
        val result = routes.rewrite(media,root)
        assertFalse(result.contains("secret"))
        assertFalse(result.contains("segment.ts"))
        assertTrue(result.contains("#EXTINF:4,"))
        assertTrue(result.lines().last().endsWith(".bin"))
        assertTrue(routes.target().hls)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsCrossOriginChild() {
        ExternalHlsRoutes(root).rewrite("#EXTM3U\n#EXTINF:4,\nhttps://other.example.com/segment.ts",root)
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsVariableRouting() {
        ExternalHlsRoutes(root).rewrite("#EXTM3U\n#EXT-X-DEFINE:NAME=\"x\",VALUE=\"url\"",root)
    }
}
