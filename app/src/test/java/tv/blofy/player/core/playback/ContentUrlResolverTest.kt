package tv.blofy.player.core.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.blofy.player.core.provider.ProviderKind
import tv.blofy.player.core.provider.ProviderProfile
import tv.blofy.player.data.local.ProviderEntity
import tv.blofy.player.data.local.StreamEntity

class ContentUrlResolverTest {
    @Test fun tokenizedHiddenHostHasOriginCanonicalAndAlternateRoutes() {
        val provider = ProviderEntity(id = "routes", name = "provider", baseUrl = "https://panel.example:8443", username = "user", password = "pass")
        val stream = StreamEntity(key = "routes:live:7", providerId = "routes", remoteId = "7", categoryId = null,
            kind = "live", name = "Channel", directSource = "https://cdn.example/tokenized/play?token=a%2Fb&edge=4")
        val route = ContentUrlResolver.liveRoute(provider, xtreamProfile, stream)
        assertEquals("https://cdn.example/tokenized/play?token=a%2Fb&edge=4", route.primaryUrl)
        assertEquals(listOf(
            "https://panel.example:8443/tokenized/play?token=a%2Fb&edge=4",
            "https://panel.example:8443/live/user/pass/7.ts",
            "https://panel.example:8443/live/user/pass/7.m3u8",
        ), route.fallbackUrls)
    }

    @Test fun canonicalLiveGetsAlternateFormatWithoutDuplicatePrimary() {
        val provider = ProviderEntity(id = "plain-routes", name = "provider", baseUrl = "https://panel.example", username = "u", password = "p")
        val stream = StreamEntity(key = "plain-routes:live:7", providerId = "plain-routes", remoteId = "7", categoryId = null, kind = "live", name = "Channel")
        assertEquals(listOf("https://panel.example/live/u/p/7.m3u8"), ContentUrlResolver.liveRoute(provider, xtreamProfile, stream).fallbackUrls)
    }

    private val xtreamProfile = ProviderProfile(
        providerKey = "xtream-under-test",
        providerKind = ProviderKind.XTREAM
    )

    @Test
    fun hiddenPublicDirectSourceIsPrimaryPlaybackRouteWithCanonicalXtreamFallback() {
        val provider = ProviderEntity(
            id = "p1",
            name = "provider",
            baseUrl = "http://panel.example.com",
            username = "user",
            password = "pass"
        )
        val stream = StreamEntity(
            key = "p1:live:100",
            providerId = "p1",
            remoteId = "100",
            categoryId = null,
            kind = "live",
            name = "channel",
            directSource = "http://cf.tstor8k.xyz/live/user/pass/100.ts"
        )

        val primary = ContentUrlResolver.live(provider, xtreamProfile, stream)
        assertEquals("http://cf.tstor8k.xyz/live/user/pass/100.ts", primary)
        assertEquals(
            "http://panel.example.com/live/user/pass/100.ts",
            ContentUrlResolver.liveFallback(provider, xtreamProfile, stream)
        )

        val legacyFallback = ContentUrlResolver.directFallback(stream)
        assertEquals("http://panel.example.com/live/user/pass/100.ts", legacyFallback)
        assertNotEquals(primary, legacyFallback)
    }

    @Test
    fun hiddenHostFallbackUsesCanonicalXtreamBeforeProviderOriginPathRewrite() {
        val provider = ProviderEntity(
            id = "hidden-path",
            name = "provider",
            baseUrl = "http://panel.example.com:8080",
            username = "user",
            password = "pass"
        )
        val stream = StreamEntity(
            key = "hidden-path:movie:77",
            providerId = "hidden-path",
            remoteId = "77",
            categoryId = null,
            kind = "movie",
            name = "movie",
            extension = "mkv",
            directSource = "http://cf.tstor8k.xyz:9090/tokenized/media/77?token=abc&edge=4"
        )

        assertEquals(
            "http://cf.tstor8k.xyz:9090/tokenized/media/77?token=abc&edge=4",
            ContentUrlResolver.movie(provider, stream)
        )
        assertEquals(
            "http://panel.example.com:8080/movie/user/pass/77.mkv",
            ContentUrlResolver.movieFallback(provider, stream)
        )
    }

    @Test
    fun movieProviderAwareCompatibilityFallbackIsDistinct() {
        val provider = ProviderEntity(
            id = "movie-provider",
            name = "provider",
            baseUrl = "https://panel.example.com",
            username = "user",
            password = "pass"
        )
        val stream = StreamEntity(
            key = "movie-provider:movie:77",
            providerId = "movie-provider",
            remoteId = "77",
            categoryId = null,
            kind = "movie",
            name = "movie",
            extension = "mkv",
            directSource = "https://cdn.example.net/movie/user/pass/77.mkv"
        )

        val primary = ContentUrlResolver.movie(provider, stream)
        val fallback = ContentUrlResolver.directFallback(provider, stream)
        assertEquals("https://cdn.example.net/movie/user/pass/77.mkv", primary)
        assertEquals("https://panel.example.com/movie/user/pass/77.mkv", fallback)
        assertNotEquals(primary, fallback)
    }

    @Test
    fun canonicalRouteHasNoDuplicateConfiguredFallbackWhenDirectSourceMissing() {
        val provider = ProviderEntity(
            id = "p1",
            name = "provider",
            baseUrl = "http://panel.example.com",
            username = "user",
            password = "pass"
        )
        val stream = StreamEntity(
            key = "p1:live:100",
            providerId = "p1",
            remoteId = "100",
            categoryId = null,
            kind = "live",
            name = "channel"
        )
        assertEquals(
            "http://panel.example.com/live/user/pass/100.ts",
            ContentUrlResolver.live(provider, xtreamProfile, stream)
        )
        assertNull(ContentUrlResolver.liveFallback(provider, xtreamProfile, stream))
        assertNull(ContentUrlResolver.directFallback(stream))
    }

    @Test
    fun retriesTsAsHlsWithoutChangingQuery() {
        assertEquals(
            "https://example.com/live/user/pass/100.m3u8?token=test",
            ContentUrlResolver.alternateLiveFormat(
                "https://example.com/live/user/pass/100.ts?token=test",
                xtreamProfile
            )
        )
    }

    @Test
    fun retriesHlsAsTsWithoutChangingFragment() {
        assertEquals(
            "https://example.com/live/user/pass/100.ts#live",
            ContentUrlResolver.alternateLiveFormat(
                "https://example.com/live/user/pass/100.M3U8#live",
                xtreamProfile
            )
        )
    }

    @Test
    fun ignoresNonLiveSuffix() {
        assertNull(ContentUrlResolver.alternateLiveFormat("https://example.com/movie/100.mp4", xtreamProfile))
    }

    @Test
    fun ignoresNonXtreamLivePathForXtreamProvider() {
        assertNull(
            ContentUrlResolver.alternateLiveFormat(
                "https://cdn.example.com/channels/100.ts",
                xtreamProfile
            )
        )
    }

    @Test
    fun automaticExternalFallbackIsDisabledByDefault() {
        assertFalse(ProviderProfile(providerKey = "provider-under-test").allowVlcFallback)
    }

    @Test fun externalProviderRecoveryNeverUsesBlofyCodeMedia() {
        val provider = ProviderEntity(id = "external-qa", name = "External", baseUrl = "https://panel.example.com:8443", username = "u", password = "p")
        val stream = StreamEntity(key = "external-qa:live:7", providerId = provider.id, remoteId = "7", categoryId = null, kind = "live", name = "Channel")
        val route = ContentUrlResolver.liveRoute(provider, xtreamProfile, stream)
        assertEquals("https://panel.example.com:8443/live/u/p/7.ts", route.primaryUrl)
        val recovery = ContentUrlResolver.recoveryUrls(stream)
        assertFalse(recovery.isEmpty())
        assertFalse(recovery.any { it.contains("blofyplayer.com") })
        assertEquals("https://panel.example.com:8443/live/u/p/7.m3u8", ContentUrlResolver.alternateLiveFormat(route.primaryUrl, xtreamProfile))
    }

    @Test fun contextFreeExternalRecoveryPreservesExplicitSource() {
        val stream = StreamEntity(key = "external-unregistered:live:42", providerId = "external-unregistered", remoteId = "42", categoryId = null, kind = "live", name = "Channel", directSource = "https://media.example.com/channel.m3u8")
        assertEquals(listOf(stream.directSource), ContentUrlResolver.recoveryUrls(stream))
    }

    @Test fun codeBearerOnlyTargetsExactFirstPartyCatalogWithoutXtreamCredentials() {
        val accepted = okhttp3.HttpUrl.Builder().scheme("https").host("blofyplayer.com")
            .addPathSegment("player_api.php").addQueryParameter("action", "get_live_streams").build()
        val client = tv.blofy.player.data.remote.XtreamClient
        org.junit.Assert.assertTrue(client.isCodeCatalogRequest(accepted))
        assertFalse(client.isCodeCatalogRequest(accepted.newBuilder().host("external.example.com").build()))
        assertFalse(client.isCodeCatalogRequest(accepted.newBuilder().port(8443).build()))
        assertFalse(client.isCodeCatalogRequest(accepted.newBuilder().scheme("http").port(80).build()))
        assertFalse(client.isCodeCatalogRequest(accepted.newBuilder().addQueryParameter("username", "external").build()))
        assertFalse(client.isCodeCatalogRequest(accepted.newBuilder().addQueryParameter("password", "external").build()))
        assertFalse(client.isCodeCatalogRequest(accepted.newBuilder().username("external").build()))
    }
}
