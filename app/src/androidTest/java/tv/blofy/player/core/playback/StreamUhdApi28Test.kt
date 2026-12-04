package tv.blofy.player.core.playback

import android.graphics.SurfaceTexture
import android.media.MediaCodecList
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import tv.blofy.player.core.provider.ProviderProfile
import java.io.File

@RunWith(AndroidJUnit4::class)
@OptIn(markerClass = [UnstableApi::class])
class StreamUhdApi28Test {
    @Test fun originalPlayerRendersActualHevcUhdWhenDeviceAdvertisesSupport() {
        val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { !it.isEncoder && it.supportedTypes.any { t -> t.equals("video/hevc",true) } }
        val supported = decoders.filter {
            runCatching { it.getCapabilitiesForType("video/hevc").videoCapabilities
                .areSizeAndRateSupported(3840,2160,24.0) }.getOrDefault(false)
        }
        Log.i("BLOFY_UHD_QA","HEVC UHD capable decoders: " + supported.joinToString { it.name })
        assumeTrue("This device does not advertise 3840x2160 HEVC at 24 fps", supported.isNotEmpty())

        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val media = File(context.cacheDir,"stream-qa-uhd.mp4")
        instrumentation.context.assets.open("stream-qa-uhd.mp4").use { input ->
            media.outputStream().use { input.copyTo(it) }
        }
        var texture: SurfaceTexture? = null
        var surface: Surface? = null
        var session: BlofyPlaybackSession? = null
        var frame = false
        var failure: String? = null
        var actualWidth = 0
        var actualHeight = 0
        try {
            instrumentation.runOnMainSync {
                texture = SurfaceTexture(false)
                texture!!.setDefaultBufferSize(3840,2160)
                surface = Surface(texture!!)
                session = BlofyPlaybackSession(context,ProviderProfile("stream-local-uhd"),"movie")
                session!!.player.setVideoSurface(surface)
                session!!.player.addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() { frame = true }
                })
                session!!.play(media.toURI().toString())
            }
            val deadline = SystemClock.elapsedRealtime() + 30_000L
            var done = false
            while (!done && SystemClock.elapsedRealtime() < deadline) {
                instrumentation.runOnMainSync {
                    val player = session!!.player
                    failure = player.playerError?.errorCodeName
                    actualWidth = player.videoFormat?.width ?: 0
                    actualHeight = player.videoFormat?.height ?: 0
                    done = failure != null || (frame && actualWidth == 3840 && actualHeight == 2160)
                }
                if (!done) SystemClock.sleep(100)
            }
            assertNull(failure)
            assertTrue("No actual UHD frame: ${actualWidth}x${actualHeight}",frame && actualWidth==3840 && actualHeight==2160)
        } finally {
            instrumentation.runOnMainSync {
                session?.let { it.player.clearVideoSurface(); it.release() }
                surface?.release()
                texture?.release()
            }
            media.delete()
        }
    }
}
