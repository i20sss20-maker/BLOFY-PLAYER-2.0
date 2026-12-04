package tv.blofy.player.data

import com.google.gson.JsonSyntaxException
import java.io.EOFException
import java.io.IOException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class CatalogSectionRetryTest {
    private fun http(code: Int) = HttpException(Response.error<Unit>(code, "unavailable".toResponseBody()))

    @Test fun transientFailuresRecoverWithinTheSameAttempt() = runBlocking {
        for (error in listOf(http(503), http(429), IOException("socket closed"), JsonSyntaxException(EOFException()),
            JsonSyntaxException(JsonSyntaxException(EOFException())))) {
            var calls = 0
            val retries = mutableListOf<Int>()
            val result = CatalogSectionRetry.run(onRetry = { retries += it }, pause = {}) {
                if (++calls == 1) throw error
                "complete"
            }
            assertEquals("complete", result)
            assertEquals(2, calls)
            assertEquals(listOf(2), retries)
        }
    }

    @Test fun permanentErrorsDoNotLoopOrBecomeSuccess() = runBlocking {
        for (error in listOf(http(401), http(403), http(404), SSLHandshakeException("certificate"), IllegalStateException("incomplete catalog"))) {
            var calls = 0
            val failure = runCatching { CatalogSectionRetry.run(pause = {}) { calls++; throw error } }.exceptionOrNull()
            assertSame(error, failure)
            assertEquals(1, calls)
        }
    }

    @Test fun exhaustedTransientFailureIsReportedAfterThreeAttempts() = runBlocking {
        var calls = 0
        val waits = mutableListOf<Long>()
        val error = http(502)
        val failure = runCatching { CatalogSectionRetry.run(pause = { waits += it }) { calls++; throw error } }.exceptionOrNull()
        assertSame(error, failure)
        assertEquals(3, calls)
        assertEquals(listOf(1_000L, 3_000L), waits)
    }

    @Test fun detectsTruncatedCatalogTransportWithoutTreatingOtherErrorsAsRecoverable() {
        assertTrue(CatalogSectionRetry.isTruncatedBody(IOException("unexpected end of stream on secret URL")))
        assertTrue(CatalogSectionRetry.isTruncatedBody(IOException("Connection reset by peer")))
        assertTrue(CatalogSectionRetry.isTruncatedBody(IOException("Broken pipe")))
        assertTrue(CatalogSectionRetry.isTruncatedBody(IOException("Socket closed")))
        assertTrue(CatalogSectionRetry.isTruncatedBody(JsonSyntaxException(IOException("Connection reset"))))
        assertTrue(CatalogSectionRetry.isTruncatedBody(JsonSyntaxException(EOFException("End of input"))))
        assertFalse(CatalogSectionRetry.isTruncatedBody(http(403)))
        assertFalse(CatalogSectionRetry.isTruncatedBody(IllegalStateException("incomplete catalog")))
        assertFalse(CatalogSectionRetry.isTruncatedBody(SSLHandshakeException("bad certificate")))
    }

    @Test fun socketTimeoutAtNinetyPercentCanTryVerifiedCategorySplit() {
        assertTrue(CatalogSectionRetry.isRecoverableForSegmentation(
            java.net.SocketTimeoutException("timeout during get_series")))
        assertTrue(CatalogSectionRetry.isRecoverableForSegmentation(
            JsonSyntaxException(java.net.SocketTimeoutException("read timed out"))))
        assertTrue(CatalogSectionRetry.isRecoverableForSegmentation(
            IOException("unexpected end of stream")))
        assertFalse(CatalogSectionRetry.isRecoverableForSegmentation(http(401)))
        assertFalse(CatalogSectionRetry.isRecoverableForSegmentation(http(403)))
        assertFalse(CatalogSectionRetry.isRecoverableForSegmentation(
            SSLHandshakeException("untrusted certificate")))
        assertFalse(CatalogSectionRetry.isRecoverableForSegmentation(
            IllegalStateException("database write failed")))
    }

    @Test fun firstPartyGatewayErrorsCanUseVerifiedCategoryRecovery() {
        for (status in listOf(502, 503, 504)) {
            assertTrue(CatalogSectionRetry.canSplitCatalog(http(status), true))
            assertFalse(CatalogSectionRetry.canSplitCatalog(http(status), false))
        }
        for (status in listOf(400, 401, 403, 404, 429)) {
            assertFalse(CatalogSectionRetry.canSplitCatalog(http(status), true))
        }
        assertFalse(CatalogSectionRetry.canSplitCatalog(SSLHandshakeException("untrusted certificate"), true))
        assertFalse(CatalogSectionRetry.canSplitCatalog(IllegalStateException("database write failed"), true))
    }

    private fun codePage(items: List<Any?>, next: Any?, complete: Boolean): Map<String, Any?> =
        mapOf("ok" to true, "kind" to "movie", "part" to "items", "revision" to 7.0,
            "items" to items, "nextCursor" to next, "complete" to complete)

    @Test fun codeRecoveryAcceptsOnlyBoundedAdvancingPages() {
        val first = CodeCatalogPagePolicy.validate(codePage(listOf(mapOf("stream_id" to 11.0)), 12.0, false),
            "movie", 7, 10)
        assertEquals(12L, first.next)
        assertEquals(1, first.rows.size)
        val hidden = CodeCatalogPagePolicy.validate(codePage(emptyList(), 20.0, false), "movie", 7, 12)
        assertTrue(hidden.rows.isEmpty())
        assertEquals(20L, hidden.next)
        assertTrue(CodeCatalogPagePolicy.validate(codePage(emptyList(), null, true), "movie", 7, 20).complete)
    }

    @Test fun codeRecoveryRejectsWrongRevisionDuplicateRowsAndCursorLoops() {
        val invalid = listOf(
            codePage(emptyList(), 10.0, false),
            codePage(emptyList(), 11.0, true),
            codePage(listOf(mapOf("stream_id" to 11), mapOf("stream_id" to 11)), 12, false),
            codePage(listOf(mapOf("stream_id" to 13)), 12, false),
            codePage(List(121) { mapOf("stream_id" to it + 11) }, 200, false),
            codePage(emptyList(), null, true) + ("revision" to 8),
            codePage(emptyList(), null, true) + ("kind" to "series")
        )
        invalid.forEach { page ->
            assertTrue(runCatching { CodeCatalogPagePolicy.validate(page, "movie", 7, 10) }.isFailure)
        }
    }

    @Test fun onlyExhaustedSectionCanRecoverAndReportSuccess() = runBlocking {
        var fullAttempts = 0
        var fallbackCalls = 0
        val result = runXtreamSections(
            sections = listOf(suspend { fullAttempts++; throw EOFException("truncated response") }),
            onExhausted = { index, error ->
                assertEquals(0, index)
                assertTrue(error is EOFException)
                fallbackCalls++
                true
            }
        )
        assertEquals(CatalogSectionRetry.MAX_ATTEMPTS, fullAttempts)
        assertEquals(1, fallbackCalls)
        assertEquals(1, result.successCount)
        assertEquals(0, result.failureCount)
    }

    @Test fun oneSuccessfulSectionDoesNotHideAnotherSectionsAuthorizationFailure() = runBlocking {
        val result = runXtreamSections(listOf(
            suspend { },
            suspend { throw http(401) }
        ))
        assertEquals(1, result.successCount)
        assertEquals(1, result.failureCount)
        assertEquals("AUTH", result.failureCode)
    }

    @Test fun cancellationDuringBackoffStopsWithoutAnotherRequest() = runBlocking {
        var calls = 0
        val failure = runCatching {
            withTimeout(100) {
                CatalogSectionRetry.run(pause = { awaitCancellation() }) { calls++; throw IOException("offline") }
            }
        }.exceptionOrNull()
        assertTrue(failure is CancellationException)
        assertEquals(1, calls)
    }
}
