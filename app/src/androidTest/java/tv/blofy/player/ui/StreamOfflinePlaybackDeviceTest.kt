package tv.blofy.player.ui

import android.graphics.SurfaceTexture
import android.net.Uri
import android.view.Surface
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import tv.blofy.player.BuildConfig
import tv.blofy.player.core.network.TransportFactory
import tv.blofy.player.core.playback.createPlaybackPlayerWithTransport
import tv.blofy.player.core.provider.ProviderProfile
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class StreamOfflinePlaybackDeviceTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val context=instrumentation.targetContext

    @Test fun mp4TsAndHlsRenderThroughActualStreamPlayer() {
        assertTrue(BuildConfig.CODE_ONLY_LOGIN)
        assertTrue(context.packageName.endsWith(".stream.qa"))
        val dir=File(context.cacheDir,"offline-playback-qa").apply { mkdirs() }
        try {
            val assets=instrumentation.context.assets
            val names=checkNotNull(assets.list("playback_qa"))
            assertTrue(names.toList().containsAll(listOf("fixture.mp4","fixture.ts","fixture.m3u8")))
            for(name in names) assets.open("playback_qa/$name").use { input ->
                File(dir,name).outputStream().use { input.copyTo(it) }
            }
            for(name in listOf("fixture.mp4","fixture.ts","fixture.m3u8")) {
                val file=File(dir,name)
                assertTrue(file.length()>0L)
                val ready=CountDownLatch(1)
                val frame=CountDownLatch(1)
                val error=AtomicReference<String?>(null)
                var player:ExoPlayer?=null
                var texture:SurfaceTexture?=null
                var surface:Surface?=null
                try {
                    instrumentation.runOnMainSync {
                        texture=SurfaceTexture(false).apply { setDefaultBufferSize(320,180) }
                        surface=Surface(texture!!)
                        player=createPlaybackPlayerWithTransport(context,TransportFactory.create(context,ProviderProfile("offline-qa")))
                        player!!.setVideoSurface(surface!!)
                        player!!.volume=0f
                        player!!.addListener(object:Player.Listener {
                            override fun onPlaybackStateChanged(state:Int) { if(state==Player.STATE_READY)ready.countDown() }
                            override fun onRenderedFirstFrame() { frame.countDown() }
                            override fun onPlayerError(e:PlaybackException) {
                                error.set(e.errorCodeName)
                                ready.countDown()
                                frame.countDown()
                            }
                        })
                        val item=MediaItem.Builder().setUri(Uri.fromFile(file))
                        if(name.endsWith(".m3u8"))item.setMimeType(MimeTypes.APPLICATION_M3U8)
                        player!!.setMediaItem(item.build())
                        player!!.prepare()
                        player!!.playWhenReady=true
                    }
                    assertTrue("$name did not reach READY",ready.await(45,TimeUnit.SECONDS))
                    assertTrue("$name did not render a frame",frame.await(45,TimeUnit.SECONDS))
                    assertNull("$name decoder or playback error",error.get())
                } finally {
                    instrumentation.runOnMainSync {
                        try { player?.release() } finally { surface?.release();texture?.release() }
                    }
                }
            }
        } finally { dir.deleteRecursively() }
    }
}
