package tv.blofy.player.core.playback

import androidx.media3.common.PlaybackException
import org.junit.Assert.*
import org.junit.Test

class PlaybackRecoveryPolicyTest {
    @Test fun livePlaybackNeverReadsStaleCachedMediaButVodPolicyStaysUnchanged() {
        val kinds = listOf("live", "live_preview")
        kinds.forEach { assertFalse(tv.blofy.player.core.network.TransportFactory.usePlaybackCache(it)) }
        listOf("movie", "episode", "unknown").forEach {
            assertTrue(tv.blofy.player.core.network.TransportFactory.usePlaybackCache(it))
        }
    }

    @Test fun permanentMissingEpisodeAndInvalidAccountAreNeverRetriedOnSameUrl() {
        for (status in listOf(400, 401, 403, 404, 410, 416, 422)) {
            assertNull(PlaybackRecoveryPolicy.delayForSameUrlRetry(
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,status,0,1))
        }
    }

    @Test fun overloadedSourceWaitsBrieflyBeforeOneRetryInsteadOfInstantReconnect() {
        assertEquals(900L,PlaybackRecoveryPolicy.delayForSameUrlRetry(
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,502,0,1))
        assertEquals(1500L,PlaybackRecoveryPolicy.delayForSameUrlRetry(
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,429,0,1))
        assertEquals(550L,PlaybackRecoveryPolicy.delayForSameUrlRetry(
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,408,0,1))
        assertNull(PlaybackRecoveryPolicy.delayForSameUrlRetry(
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,408,2,1))
        assertEquals(550L,PlaybackRecoveryPolicy.delayForSameUrlRetry(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,null,0,1))
        assertEquals(550L,PlaybackRecoveryPolicy.delayForSameUrlRetry(
            PlaybackException.ERROR_CODE_TIMEOUT,null,0,1))
    }

    @Test fun decoderAndUnsupportedFormatDoNotTriggerRepeatedNetworkRetries() {
        assertNull(PlaybackRecoveryPolicy.delayForSameUrlRetry(
            PlaybackException.ERROR_CODE_DECODING_FAILED,null,0,1))
        assertNull(PlaybackRecoveryPolicy.delayForSameUrlRetry(
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,200,0,1))
    }

    @Test fun repeatedIntermittentFailuresAreLimitedEvenIfFirstFramesSucceeded() {
        assertNull(PlaybackRecoveryPolicy.delayForSameUrlRetry(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,null,0,5))
        assertNull(PlaybackRecoveryPolicy.delayForSameUrlRetry(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,null,2,1))
        assertEquals(5000L to 1,PlaybackRecoveryPolicy.failureWindowCount(5000,0,0))
        assertEquals(5000L to 4,PlaybackRecoveryPolicy.failureWindowCount(5400,5000,3))
        assertEquals(65_000L to 1,PlaybackRecoveryPolicy.failureWindowCount(65_000,5000,4))
        assertEquals(42L to 1,PlaybackRecoveryPolicy.failureWindowCount(42,5000,4))
    }

    @Test fun previewIntentRejectsDelayedSelectionAfterNewFocusAndCategoryChange() {
        val intent = tv.blofy.player.ui.browser.PreviewIntent()
        intent.resume()
        val initial = intent.snapshot()
        val first = intent.invalidate()
        val latest = intent.invalidate()
        assertFalse(intent.accepts(initial))
        assertFalse(intent.accepts(first))
        assertTrue(intent.accepts(latest))
        intent.invalidate()
        assertFalse(intent.accepts(latest))
    }

    @Test fun previewIntentRejectsOldRequestsAfterPauseAndResume() {
        val intent = tv.blofy.player.ui.browser.PreviewIntent()
        assertFalse(intent.accepts(intent.snapshot()))
        intent.resume()
        val pending = intent.invalidate()
        intent.pause()
        assertFalse(intent.accepts(pending))
        assertFalse(intent.accepts(intent.snapshot()))
        intent.resume()
        assertFalse(intent.accepts(pending))
        assertTrue(intent.accepts(intent.snapshot()))
    }

    @Test fun sourceSelectionNeverTreatsCodeAsExternal() {
        val selection = tv.blofy.player.core.identity.StreamSourceSelection
        assertNull(selection.externalId(null, "code"))
        assertNull(selection.externalId("", "code"))
        assertNull(selection.externalId("code", "code"))
        assertEquals("external", selection.externalId("external", "code"))
    }

    @Test fun explicitHlsVodDoesNotDependOnLiveFormatPreference() {
        val ts = tv.blofy.player.core.provider.LiveFormat.TS
        val hls = tv.blofy.player.core.provider.LiveFormat.HLS
        assertTrue(PlaybackMediaTypePolicy.shouldHintHls("movie", ts, "https://source.example/movie/index.m3u8?token=fixture"))
        assertTrue(PlaybackMediaTypePolicy.shouldHintHls("episode", ts, "https://source.example/series/index.M3U8"))
        assertFalse(PlaybackMediaTypePolicy.shouldHintHls("movie", hls, "https://source.example/movie/7.mp4"))
        assertFalse(PlaybackMediaTypePolicy.shouldHintHls("movie", hls, "https://source.example/movie/7"))
        assertFalse(PlaybackMediaTypePolicy.shouldHintHls("live", hls, "https://source.example/live/7.ts"))
        assertTrue(PlaybackMediaTypePolicy.shouldHintHls("live", hls, "https://source.example/live/7"))
    }
}
