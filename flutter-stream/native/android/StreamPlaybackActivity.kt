package tv.blofy.player.v2.stream

import android.app.Activity
import android.content.Intent
import android.widget.Button
import android.widget.LinearLayout
import androidx.media3.common.C
import androidx.media3.ui.TrackSelectionDialogBuilder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.exoplayer.DefaultLoadControl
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

internal class StreamPlaybackRequest(val url: String, val token: String, val live: Boolean, val initialPositionMs: Long)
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
    private var lastPosition = -1L
    private var lastDuration = -1L
    private var completed = false
    private var hadReady = false
    private val handler = Handler(Looper.getMainLooper())
    private var readySince = 0L
    private var liveRecoveries = 0
    private var pendingRecovery = false

    private fun media(item: StreamPlaybackRequest): MediaItem =
        MediaItem.Builder().setUri(item.url).apply {
            if (item.live) setLiveConfiguration(MediaItem.LiveConfiguration.Builder()
                .setMinPlaybackSpeed(1f).setMaxPlaybackSpeed(1f).build())
        }.build()

    private fun recoverLive(p: ExoPlayer, item: StreamPlaybackRequest) {
        if (pendingRecovery || player !== p || !p.playWhenReady) return
        if (liveRecoveries >= 3) {
            Toast.makeText(this,"انقطع البث، أعد فتح القناة",Toast.LENGTH_SHORT).show()
            return
        }
        pendingRecovery = true
        liveRecoveries++
        handler.postDelayed({
            pendingRecovery = false
            if (player === p && p.playWhenReady && !isFinishing) {
                p.stop()
                p.setMediaItem(media(item))
                p.prepare()
                p.playWhenReady = true
            }
        }, liveRecoveries * 1000L)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        request = PendingPlayback.take()
        if (request == null) { finish(); return }
        resumeMs = request?.initialPositionMs ?: 0L
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view = PlayerView(this).apply { useController = true; setShowSubtitleButton(true) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(view,LinearLayout.LayoutParams(-1,0,1f))
        val bar = LinearLayout(this)
        fun addTrackButton(label: String, type: Int) {
            bar.addView(Button(this).apply {
                text = label
                setOnClickListener {
                    player?.let { p ->
                        if (p.currentTracks.groups.any { it.type == type }) {
                            TrackSelectionDialogBuilder(this@StreamPlaybackActivity,label,p,type).build().show()
                        } else Toast.makeText(this@StreamPlaybackActivity,"لا توجد مسارات متاحة",Toast.LENGTH_SHORT).show()
                    }
                }
            },LinearLayout.LayoutParams(0,-2,1f))
        }
        addTrackButton("الصوت / المعلق",C.TRACK_TYPE_AUDIO)
        addTrackButton("الترجمة",C.TRACK_TYPE_TEXT)
        root.addView(bar)
        setContentView(root)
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
            .followRedirects(item.token.isNotEmpty()).followSslRedirects(false)
            .addNetworkInterceptor { chain ->
                val current = chain.request()
                val next = current.newBuilder().removeHeader("Authorization")
                if (item.token.isNotEmpty() && trusted(chain.call().request().url) && trusted(current.url)) {
                    next.header("Authorization", "Bearer " + item.token)
                }
                chain.proceed(next.build())
            }.build()
        val dataSource = OkHttpDataSource.Factory(client)
        val lowMemory = (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).isLowRamDevice
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(if (item.live) 8000 else 15000,
                if (item.live) 25000 else 50000, 1500, 3000)
            .setTargetBufferBytes(if (lowMemory) 16*1024*1024 else 32*1024*1024)
            .build()
        val p = ExoPlayer.Builder(this, DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource)).build()
        player = p
        view.player = p
        view.requestFocus()
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (player !== p) return
                if (state == Player.STATE_READY) hadReady=true
                if (!item.live) {
                    if (state == Player.STATE_ENDED) completed=true
                    return
                }
                if (state == Player.STATE_READY) {
                    readySince = SystemClock.elapsedRealtime()
                } else if (state == Player.STATE_ENDED && p.playWhenReady) {
                    if (readySince > 0L && SystemClock.elapsedRealtime()-readySince >= 60000L) {
                        liveRecoveries=0
                    }
                    readySince=0L
                    recoverLive(p,item)
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                if (player !== p) return
                if (item.live && error.errorCode in setOf(
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                    PlaybackException.ERROR_CODE_IO_UNSPECIFIED)) {
                    recoverLive(p,item)
                } else if (!item.live && retries < 1 && error.errorCode in setOf(
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                    PlaybackException.ERROR_CODE_IO_UNSPECIFIED)) {
                    retries++
                    val position = if (item.live) 0L else p.currentPosition.coerceAtLeast(0L)
                    p.stop()
                    p.setMediaItem(media(item))
                    if (position > 0) p.seekTo(position)
                    p.prepare()
                    p.playWhenReady = true
                } else {
                    Toast.makeText(this@StreamPlaybackActivity,
                        "تعذر تشغيل المحتوى (" + error.errorCode + ")", Toast.LENGTH_LONG).show()
                }
            }
        })
        p.setMediaItem(media(item))
        if (!item.live && resumeMs > 0L) p.seekTo(resumeMs)
        p.prepare()
        p.playWhenReady = true
    }
    private fun captureProgress() {
        val p=player ?: return
        if (request?.live != false || !hadReady) return
        lastPosition=p.currentPosition.coerceAtLeast(0L)
        lastDuration=p.duration.takeIf { it > 0L } ?: -1L
    }
    override fun finish() {
        captureProgress()
        setResult(RESULT_OK,Intent().putExtra("positionMs",lastPosition)
            .putExtra("durationMs",lastDuration).putExtra("completed",completed))
        super.finish()
    }
    override fun onStop() {
        captureProgress()
        handler.removeCallbacksAndMessages(null)
        pendingRecovery=false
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
