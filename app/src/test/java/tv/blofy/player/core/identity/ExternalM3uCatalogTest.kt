package tv.blofy.player.core.identity

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class ExternalM3uCatalogTest {
    @Test fun parsesNamedEntriesAndSkipsInsecureRoutes() {
        val base = "https://provider.example.com/list.m3u?token=secret".toHttpUrl()
        val items = ExternalM3uCatalog.parse("""
            #EXTM3U
            #EXTINF:-1 group-title="News, World",News HD
            /live/user/pass/1.ts
            #EXTINF:-1,Movie
            https://provider.example.com/movie/user/pass/2.mkv
            #EXTINF:-1,Unsafe
            http://provider.example.com/3.ts
        """.trimIndent(), base)
        assertEquals(listOf("News HD","Movie"),items.map { it.title })
        assertFalse(items[0].movie)
        assertTrue(items[1].movie)
    }

    @Test fun rejectsLocalAndEmbeddedCredentials() {
        assertNull(ExternalM3uCatalog.safeUrl("https://127.0.0.1/a"))
        assertNull(ExternalM3uCatalog.safeUrl("https://user:pass@provider.example.com/a"))
        assertNull(ExternalM3uCatalog.safeUrl("http://provider.example.com/a"))
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsHlsManifestAsCatalog() {
        ExternalM3uCatalog.parse("#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:4,\na.ts",
            "https://provider.example.com/list.m3u8".toHttpUrl())
    }
}
