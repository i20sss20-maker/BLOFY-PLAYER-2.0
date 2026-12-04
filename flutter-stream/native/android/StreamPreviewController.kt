package tv.blofy.player.v2.stream

import android.content.Context
import android.graphics.Color
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import io.flutter.plugin.common.StandardMessageCodec
import io.flutter.plugin.platform.PlatformView
import io.flutter.plugin.platform.PlatformViewFactory
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** One preview at most, isolated from fullscreen playback. No background retry. */
@UnstableApi
internal class StreamPreviewController {
    private var texture: TextureView? = null
    private var player: ExoPlayer? = null
    private var client: OkHttpClient? = null

    fun factory() = object : PlatformViewFactory(StandardMessageCodec.INSTANCE) {
        override fun create(context: Context, viewId: Int, args: Any?): PlatformView {
            stop()
            val surface = TextureView(context)
            val root = FrameLayout(context).apply {
                setBackgroundColor(Color.BLACK)
                addView(surface, FrameLayout.LayoutParams(-1,-1))
                isFocusable = false
            }
            texture = surface
            return object : PlatformView {
                override fun getView(): View = root
                override fun dispose() {
                    if(texture === surface) {
                        stop()
                        texture = null
                    }
                }
            }
        }
    }

    fun start(id:String, token:String, audible:Boolean): Boolean {
        val surface=texture ?: return false
        if(!id.matches(Regex("[0-9]{1,15}")) ||
            !token.matches(Regex("v1\\.[0-9a-f-]{36}\\.[A-Za-z0-9_-]{43}")))return false
        stop()
        return try {
            val c=OkHttpClient.Builder()
                .connectTimeout(12,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS)
                .followRedirects(false).followSslRedirects(false)
                .addInterceptor { chain ->
                    val r=chain.request()
                    val u=r.url
                    if(!u.isHttps || u.host!="blofyplayer.com" || u.port!=443 ||
                        u.encodedPath!="/api/v1/stream/media/live/$id.ts"){
                        throw java.io.IOException("Untrusted preview request")
                    }
                    chain.proceed(r.newBuilder().header("Authorization","Bearer $token").build())
                }.build()
            client=c
            val context=surface.context
            val p=ExoPlayer.Builder(context,DefaultRenderersFactory(context).setEnableDecoderFallback(true)
                    .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
                .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(4000,12000,1200,2000)
                    .setTargetBufferBytes(8*1024*1024).build())
                .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(c)))
                .build()
            player=p
            p.setVideoTextureView(surface)
            p.volume=if(audible)1f else 0f
            p.addListener(object:Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    if(player===p)stop()
                }
                override fun onPlaybackStateChanged(state:Int) {
                    if(player===p && state==Player.STATE_ENDED)stop()
                }
            })
            p.setMediaItem(MediaItem.fromUri("https://blofyplayer.com/api/v1/stream/media/live/$id.ts"))
            p.prepare()
            p.playWhenReady=true
            true
        }catch(_:Exception){stop();false}
    }
    fun audible(value:Boolean){player?.volume=if(value)1f else 0f}
    fun stop(){
        val old=player
        player=null
        runCatching { old?.release() }
        client?.dispatcher?.cancelAll()
        client?.connectionPool?.evictAll()
        client=null
    }
}
