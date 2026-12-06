package tv.blofy.player.data
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test
class ExternalM3uCatalogCompatibilityTest {
    @Test fun acceptsCaseInsensitiveHeaderAndRelativeVodWithRating() {
        val text = "\uFEFF\n#extm3u\n#extinf:-1 group-title=\"Movies\" rating=\"8.7\",A Movie\n/movie/a.mp4"
        val row = ExternalM3uCatalog.parse("p", "https://example.com/list", text).streams.single()
        assertEquals("movie", row.kind)
        assertEquals("https://example.com/movie/a.mp4", row.directSource)
        assertEquals("8.7", row.rating)
    }
    @Test fun importsLargeCatalogInBoundedBatches() = kotlinx.coroutines.runBlocking {
        val input = sequence {
            yield("#EXTM3U")
            for (i in 0 until 100_100) {
                yield("#EXTINF:-1 group-title=\"Movies\",Movie $i")
                yield("https://example.com/movie/$i.mp4")
            }
        }.iterator()
        var count = 0
        var categoryCount = 0
        ExternalM3uCatalog.parseBatches("p", "https://example.com/list", {
            if (input.hasNext()) input.next() else null
        }) { batch ->
            assertTrue(batch.streams.size <= 256)
            count += batch.streams.size
            categoryCount += batch.categories.size
        }
        assertEquals(100_100, count)
        assertEquals(1, categoryCount)
    }

    @Test fun redirectPolicyKeepsOriginAndDisallowsDowngrade() {
        fun allowed(a: String,b: String) = ExternalM3uCatalog.permittedRedirect(a.toHttpUrl(), b.toHttpUrl())
        assertTrue(allowed("http://example.com/list","https://example.com/list"))
        assertTrue(allowed("https://example.com/list","https://example.com/new"))
        assertFalse(allowed("https://example.com/list","http://example.com/list"))
        assertFalse(allowed("https://example.com/list","https://other.com/list"))
        assertFalse(allowed("https://example.com/list","https://example.com:8443/list"))
    }
}
