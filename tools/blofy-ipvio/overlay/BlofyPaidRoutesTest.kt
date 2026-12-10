package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyPaidRoutesTest {
    private val token="v1."+"00000000-0000-0000-0000-000000000000"+"."+"a".repeat(43)
    @Test fun catalogBearerNeverAppearsInUrl() {
        val request=BlofyPaidRoutes.catalog(BlofyPaidRoutes.Action.SERIES_INFO,token,"1234")
        assertEquals("Bearer "+token,request.header("Authorization"))
        assertEquals("blofyplayer.com",request.url.host)
        assertEquals("1234",request.url.queryParameter("series_id"))
        assertNull(request.url.queryParameter("username"))
        assertNull(request.url.queryParameter("password"))
        assertFalse(request.url.toString().contains(token))
    }
    @Test fun onlyExactProtectedMediaIsRecognized() {
        val valid=BlofyPaidRoutes.media(BlofyPaidRoutes.Media.MOVIE,"123","mp4")
        assertTrue(BlofyPaidRoutes.isProtectedMedia(valid))
        assertFalse(BlofyPaidRoutes.isProtectedMedia(valid.newBuilder().host("example.com").build()))
        assertFalse(BlofyPaidRoutes.isProtectedMedia(valid.newBuilder().scheme("http").build()))
        assertFalse(BlofyPaidRoutes.isProtectedMedia(valid.newBuilder().port(8443).build()))
        assertFalse(BlofyPaidRoutes.isProtectedMedia(valid.newBuilder().addQueryParameter("token","test").build()))
    }
    @Test fun unsafeExtensionsFailClosed() {
        assertTrue(runCatching { BlofyPaidRoutes.media(BlofyPaidRoutes.Media.LIVE,"1","m3u8") }.isFailure)
        assertTrue(runCatching { BlofyPaidRoutes.media(BlofyPaidRoutes.Media.MOVIE,"../1","mp4") }.isFailure)
    }
    @Test fun scopedMediaCanOnlyBeOpenedByItsOwnAccount() {
        val other="v1."+"00000000-0000-0000-0000-000000000001"+"."+"b".repeat(43)
        val scoped=BlofyPaidRoutes.scopedMedia(BlofyPaidRoutes.Media.SERIES,"123","mkv",token)
        assertTrue(BlofyPaidRoutes.isReserved(scoped))
        assertFalse(scoped.toString().contains(token))
        assertNull(BlofyPaidRoutes.cleanScopedMedia(scoped,other))
        assertEquals(BlofyPaidRoutes.media(BlofyPaidRoutes.Media.SERIES,"123","mkv"),
            BlofyPaidRoutes.cleanScopedMedia(scoped,token))
        assertNull(BlofyPaidRoutes.cleanScopedMedia(scoped.newBuilder().host("example.com").build(),token))
        assertNull(BlofyPaidRoutes.cleanScopedMedia(scoped.newBuilder().addQueryParameter("extra","x").build(),token))
        assertNull(BlofyPaidRoutes.cleanScopedMedia(scoped.newBuilder().fragment("x").build(),token))
        assertNull(BlofyPaidRoutes.cleanScopedMedia(scoped.newBuilder().addQueryParameter("blofy_local_scope","other").build(),token))
    }
}
