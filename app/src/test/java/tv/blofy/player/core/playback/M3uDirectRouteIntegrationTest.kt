package tv.blofy.player.core.playback

import org.junit.Assert.*
import org.junit.Test
import tv.blofy.player.core.provider.ProviderProfile
import tv.blofy.player.data.ExternalM3uCatalog
import tv.blofy.player.data.local.ProviderEntity

class M3uDirectRouteIntegrationTest {
    @Test fun localM3uRouteNeverUsesConnectOrCodeMedia() {
        val source = "https://provider.example.com/list.m3u"
        val provider = ProviderEntity("local-m3u", "M3U", "https://provider.example.com", "", source, providerType = "m3u")
        val catalog = ExternalM3uCatalog.parse(provider.id, source, """
            #EXTM3U
            #EXTINF:-1,News
            https://cdn.example.com/live/index.m3u8?token=a%2Fb
            #EXTINF:-1,Film
            /movie/film.mkv
        """.trimIndent())
        val live = catalog.streams.first { it.kind == "live" }
        val movie = catalog.streams.first { it.kind == "movie" }
        val route = ContentUrlResolver.liveRoute(provider, ProviderProfile(provider.id), live)
        assertEquals("https://cdn.example.com/live/index.m3u8?token=a%2Fb", route.primaryUrl)
        assertNull(route.fallbackUrl)
        assertEquals(listOf(route.primaryUrl), ContentUrlResolver.recoveryUrls(live))
        assertEquals("https://provider.example.com/movie/film.mkv", ContentUrlResolver.movie(provider, movie))
        assertEquals(listOf(movie.directSource), ContentUrlResolver.recoveryUrls(movie))
    }
}
