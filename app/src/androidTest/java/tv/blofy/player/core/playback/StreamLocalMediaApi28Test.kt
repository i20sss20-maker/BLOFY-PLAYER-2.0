package tv.blofy.player.core.playback

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import tv.blofy.player.core.provider.ProviderProfile
import java.io.File

@RunWith(AndroidJUnit4::class)
@OptIn(markerClass = [UnstableApi::class])
class StreamLocalMediaApi28Test {
    @Test fun originalMedia3CoreOpensAndSeeksMovieAndEpisode() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val media = File(context.cacheDir, "stream-qa-fixture.mp4")
        instrumentation.context.assets.open("stream-qa-fixture.mp4").use { input ->
            media.outputStream().use { input.copyTo(it) }
        }
        try {
            for (kind in listOf("movie", "episode")) {
                lateinit var session: BlofyPlaybackSession
                instrumentation.runOnMainSync {
                    session = BlofyPlaybackSession(context, ProviderProfile("stream-local-api28"), kind)
                    session.play(media.toURI().toString(), resumeMs = 3_000L)
                }
                try {
                    var ready = false
                    var failure: String? = null
                    val deadline = SystemClock.elapsedRealtime() + 20_000L
                    while (!ready && failure == null && SystemClock.elapsedRealtime() < deadline) {
                        instrumentation.runOnMainSync {
                            val player = session.player
                            failure = player.playerError?.errorCodeName
                            ready = player.playbackState == Player.STATE_READY && player.currentPosition >= 2_500L
                        }
                        if (!ready) SystemClock.sleep(100)
                    }
                    assertNull(failure)
                    assertTrue("$kind did not reach READY at saved position", ready)
                    instrumentation.runOnMainSync { session.player.seekTo(6_000L) }
                    var seeked = false
                    val seekDeadline = SystemClock.elapsedRealtime() + 10_000L
                    while (!seeked && SystemClock.elapsedRealtime() < seekDeadline) {
                        instrumentation.runOnMainSync {
                            seeked = session.player.playbackState == Player.STATE_READY && session.player.currentPosition >= 5_500L
                        }
                        if (!seeked) SystemClock.sleep(100)
                    }
                    assertTrue("$kind seek did not recover", seeked)
                } finally { instrumentation.runOnMainSync { session.release() } }
            }
        } finally { media.delete() }
    }
}
