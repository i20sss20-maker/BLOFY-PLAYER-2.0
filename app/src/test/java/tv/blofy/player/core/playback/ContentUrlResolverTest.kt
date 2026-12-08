package tv.blofy.player.core.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.blofy.player.BuildConfig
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
        ) + if(BuildConfig.CODE_ONLY_LOGIN) emptyList() else listOf("https://panel.example:8443/live/user/pass/7.m3u8"), route.fallbackUrls)
    }

    @Test fun canonicalLiveGetsAlternateFormatWithoutDuplicatePrimary() {
        val provider = ProviderEntity(id = "plain-routes", name = "provider", baseUrl = "https://panel.example", username = "u", password = "p")
        val stream = StreamEntity(key = "plain-routes:live:7", providerId = "plain-routes", remoteId = "7", categoryId = null, kind = "live", name = "Channel")
        assertEquals(if(BuildConfig.CODE_ONLY_LOGIN) emptyList<String>() else listOf("https://panel.example/live/u/p/7.m3u8"), ContentUrlResolver.liveRoute(provider, xtreamProfile, stream).fallbackUrls)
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
            if(BuildConfig.CODE_ONLY_LOGIN) null else "http://panel.example.com/live/user/pass/100.ts",
            ContentUrlResolver.liveFallback(provider, xtreamProfile, stream)
        )

        val legacyFallback = ContentUrlResolver.directFallback(stream)
        assertEquals(if(BuildConfig.CODE_ONLY_LOGIN) null else "http://panel.example.com/live/user/pass/100.ts", legacyFallback)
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
            if(BuildConfig.CODE_ONLY_LOGIN) null else "http://panel.example.com:8080/movie/user/pass/77.mkv",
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
        assertEquals(if(BuildConfig.CODE_ONLY_LOGIN) null else "https://panel.example.com/movie/user/pass/77.mkv", fallback)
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
            if(BuildConfig.CODE_ONLY_LOGIN) null else "https://example.com/live/user/pass/100.m3u8?token=test",
            ContentUrlResolver.alternateLiveFormat(
                "https://example.com/live/user/pass/100.ts?token=test",
                xtreamProfile
            )
        )
    }

    @Test
    fun retriesHlsAsTsWithoutChangingFragment() {
        assertEquals(
            if(BuildConfig.CODE_ONLY_LOGIN) null else "https://example.com/live/user/pass/100.ts#live",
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

    @Test fun protectedStreamRouteNeverExposesProviderCredentialsOrDirectSource() {
        if(!BuildConfig.CODE_ONLY_LOGIN) {
            assertFalse(ProviderProfile("fixture").allowVlcFallback)
            return
        }
        val provider=ProviderEntity(id="paid",name="fixture",baseUrl=tv.blofy.player.core.identity.StreamCodeSession.HOST,username="fixture-user",password="fixture-secret")
        val profile=ProviderProfile(provider.id,providerKind=ProviderKind.XTREAM)
        val item=StreamEntity("paid:live:100","paid","100",null,"live","fixture",directSource="https://untrusted.example/live/u/p/100.ts")
        val expected=tv.blofy.player.core.identity.StreamCodeSession.HOST+"/api/v1/stream/media/live/100.ts"
        val route=ContentUrlResolver.liveRoute(provider,profile,item)
        assertEquals(expected,route.primaryUrl)
        assertEquals(emptyList<String>(),route.fallbackUrls)
        assertNull(ContentUrlResolver.directFallback(provider,item))
        assertNull(ContentUrlResolver.alternateLiveFormat(expected,profile))
        assertEquals(listOf(expected),ContentUrlResolver.recoveryUrls(provider,profile,item))
    }

    @Test fun nativeExternalRoutesKeepExactProviderAndNeverRewriteForeignUrls() {
        val id="external-12345678-1234-1234-1234-123456789abc"
        val profile=ProviderProfile(id,providerKind=ProviderKind.XTREAM)
        val transport=tv.blofy.player.core.identity.NativeExternalMediaTransport
        val ts=transport.route(id,"live","100","ts")
        val hls=transport.route(id,"live","100","m3u8")
        if(BuildConfig.CODE_ONLY_LOGIN) {
            assertEquals(hls,ContentUrlResolver.alternateLiveFormat(ts,profile))
            assertEquals(ts,ContentUrlResolver.alternateLiveFormat(hls,profile))
            assertNull(ContentUrlResolver.alternateLiveFormat(ts+"?token=fixture",profile))
            assertNull(ContentUrlResolver.alternateLiveFormat(ts.replace("external-xtream.invalid","foreign.example"),profile))
            assertNull(ContentUrlResolver.alternateLiveFormat(ts,profile.copy(providerKey="external-aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee")))
        } else assertNull(ContentUrlResolver.alternateLiveFormat(ts,profile))
    }

    @Test
    fun automaticExternalFallbackIsDisabledByDefault() {
        assertFalse(ProviderProfile(providerKey = "provider-under-test").allowVlcFallback)
    }
}
