package tv.blofy.player.v2.stream

import android.app.Activity
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

internal class StreamPlaybackRequest(val url: String, val token: String, val live: Boolean)
internal object PendingPlayback {
    private var pending: StreamPlaybackRequest? = null
    @Synchronized fun set(value: StreamPlaybackRequest): Boolean {
        if (pending != null) return false
        pending = value
        return true
    }
    @Synchronized fun take(): StreamPlaybackRequest? = pending.also { pending = null }
}

@UnstableApi
class StreamPlaybackActivity : Activity() {
    private var request: StreamPlaybackRequest? = null
    private var player: ExoPlayer? = null
    private lateinit var view: PlayerView
    private var resumeMs = 0L
    private var retries = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        request = PendingPlayback.take()
        if (request == null) { finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view = PlayerView(this).apply { useController = true }
        setContentView(view)
    }
    private fun trusted(url: HttpUrl): Boolean =
        url.isHttps && url.host == "blofyplayer.com" && url.port == 443 &&
            url.encodedPath.startsWith("/api/v1/stream/media/") &&
            url.username.isEmpty() && url.password.isEmpty()

    override fun onStart() {
        super.onStart()
        val item = request ?: return
        // Only the authorized first-party media path gets the bearer. HTTPS
        // redirects may carry signed URLs, but never inherit the bearer.
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true).followSslRedirects(false)
            .addNetworkInterceptor { chain ->
                val current = chain.request()
                val next = current.newBuilder().removeHeader("Authorization")
                if (trusted(chain.call().request().url) && trusted(current.url)) {
                    next.header("Authorization", "Bearer " + item.token)
                }
                chain.proceed(next.build())
            }.build()
        val dataSource = OkHttpDataSource.Factory(client)
        val p = ExoPlayer.Builder(this, DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource)).build()
        player = p
        view.player = p
        view.requestFocus()
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (player !== p) return
                if (retries < 1 && error.errorCode in 2000..2999) {
                    retries++
                    val position = if (item.live) 0L else p.currentPosition.coerceAtLeast(0L)
                    p.stop()
                    p.setMediaItem(MediaItem.fromUri(item.url))
                    if (position > 0) p.seekTo(position)
                    p.prepare()
                    p.playWhenReady = true
                } else {
                    Toast.makeText(this@StreamPlaybackActivity,
                        "تعذر تشغيل المحتوى (" + error.errorCode + ")", Toast.LENGTH_LONG).show()
                }
            }
        })
        p.setMediaItem(MediaItem.fromUri(item.url))
        if (!item.live && resumeMs > 0L) p.seekTo(resumeMs)
        p.prepare()
        p.playWhenReady = true
    }
    override fun onStop() {
        player?.let {
            resumeMs = if (request?.live == true) 0L else it.currentPosition.coerceAtLeast(0L)
            view.player = null
            it.release()
        }
        player = null
        super.onStop()
    }
    override fun onDestroy() {
        request = null
        super.onDestroy()
    }
}
