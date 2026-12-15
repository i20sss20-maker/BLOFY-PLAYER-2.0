package tv.blofy.player.core.identity

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamCodeClientTest {
    @Test fun numericCodeAcceptsArabicAndPersianDigits() {
        assertEquals("12345678",StreamCodeClient.normalizeCode("١٢٣٤٥٦٧٨"))
        assertEquals("12345678",StreamCodeClient.normalizeCode("۱۲۳۴۵۶۷۸"))
        assertEquals("987654321",StreamCodeClient.normalizeCode("987-654-321"))
    }
    @Test fun shortAndInvalidCodesAreRejected() {
        assertEquals("",StreamCodeClient.normalizeCode("1234"))
        assertEquals("",StreamCodeClient.normalizeCode("1234567"))
        assertEquals("",StreamCodeClient.normalizeCode("1234567890123"))
        assertEquals("",StreamCodeClient.normalizeCode("ABCD1234"))
        assertEquals("00123456",StreamCodeClient.normalizeCode("00 123 456"))
    }
    @Test fun legacyCodesKeepParserCompatibility() {
        assertEquals("AB12AB12AB12AB12AB12AB12",
            StreamCodeClient.normalizeCode("ab12-ab12-ab12-ab12-ab12-ab12"))
    }

    @Test fun onlyAuthoritativeSessionResponsesCanRejectSavedSubscription() {
        val active = StreamCodeClient.decodeSessionStatus(200,
            """{"ok":true,"active":true,"daysRemaining":30,"expiresAt":123456789}""")
        assertEquals(StreamCodeClient.SessionStatus(true, 30, 123456789L), active)
        assertEquals(StreamCodeClient.SessionStatus(false),
            StreamCodeClient.decodeSessionStatus(401,
                """{"ok":false,"error":"stream_app_session_invalid"}"""))
        assertEquals(null, StreamCodeClient.decodeSessionStatus(403, """{"ok":false}"""))
        assertEquals(null, StreamCodeClient.decodeSessionStatus(401, "<html>gateway</html>"))
        assertEquals(null, StreamCodeClient.decodeSessionStatus(200, """{"ok":true}"""))
        assertEquals(null, StreamCodeClient.decodeSessionStatus(200, """{"ok":true,"active":"false"}"""))
        assertEquals(null, StreamCodeClient.decodeSessionStatus(503, """{"ok":false,"error":"stream_app_session_invalid"}"""))
    }

    @Test fun freshSessionRecoversAfterTransientGatewayFailures() = kotlinx.coroutines.runBlocking {
        val replies = listOf<Boolean?>(null, false, true).iterator()
        val pauses = mutableListOf<Long>()
        assertEquals(true, StreamCodeClient.confirmFreshSession({ replies.next() }, { pauses.add(it); Unit }))
        assertEquals(listOf(400L, 1200L), pauses)
    }

    @Test fun twoConsecutiveAuthoritativeDenialsStopWithoutThirdRequest() = kotlinx.coroutines.runBlocking {
        var calls = 0
        assertEquals(false, StreamCodeClient.confirmFreshSession({ calls++; false }, {}))
        assertEquals(2, calls)
    }

    @Test fun inconclusiveGatewayResultsNeverInvalidateSubscription() = kotlinx.coroutines.runBlocking {
        val replies = listOf<Boolean?>(false, null, false).iterator()
        assertEquals(null, StreamCodeClient.confirmFreshSession({ replies.next() }, {}))
    }

    @Test fun positiveSessionDoesNotWaitOrRepeat() = kotlinx.coroutines.runBlocking {
        var calls = 0
        assertEquals(true, StreamCodeClient.confirmFreshSession({ calls++; true }, { error("Unexpected delay") }))
        assertEquals(1, calls)
    }
}
