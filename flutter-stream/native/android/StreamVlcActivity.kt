package tv.blofy.player.v2.stream

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

internal object PendingVlc {
    private var value: String? = null
    @Synchronized fun set(url: String): Boolean {
        if (value != null) return false
        value = url
        return true
    }
    @Synchronized fun take(): String? = value.also { value = null }
}

/** QA progressive VOD only. The bearer never enters VLC, Intent or logs. */
class StreamVlcActivity : Activity() {
    private var url: String? = null
    private var lib: LibVLC? = null
    private var player: MediaPlayer? = null
    private lateinit var video: VLCVideoLayout
    private var resume = 0L
    private var software = false
    private var started = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        url = PendingVlc.take()
        if (url == null) { setResult(RESULT_OK); finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        video = VLCVideoLayout(this)
        root.addView(video, LinearLayout.LayoutParams(-1,0,1f))
        val buttons = LinearLayout(this)
        fun button(label: String, action: () -> Unit) {
            buttons.addView(Button(this).apply { text=label; setOnClickListener { action() } },
                LinearLayout.LayoutParams(0,-2,1f))
        }
        button("−10s") { seek(-10000L) }
        button("▶ / ❚❚") { player?.let { if (it.isPlaying) it.pause() else it.play() } }
        button("+10s") { seek(10000L) }
        button("Media3") { setResult(RESULT_OK); finish() }
        root.addView(buttons)
        setContentView(root)
        buttons.getChildAt(1).requestFocus()
    }

    private fun seek(delta: Long) {
        player?.let { if (it.isSeekable) it.setTime((it.time+delta).coerceAtLeast(0L)) }
    }

    override fun onStart() {
        super.onStart()
        if (url != null) start()
    }

    private fun start() {
        val target=url ?: return
        releasePlayer()
        try {
            val engine=LibVLC(applicationContext,arrayListOf("--no-video-title-show","--network-caching=2500"))
            lib=engine
            val p=MediaPlayer(engine)
            player=p
            started=false
            p.attachViews(video,null,true,false)
            p.setEventListener { e ->
                runOnUiThread {
                    if (player !== p || isFinishing) return@runOnUiThread
                    when(e.type) {
                        MediaPlayer.Event.Playing -> if (!started) {
                            started=true
                            if (resume>0L && p.isSeekable) p.setTime(resume)
                        }
                        MediaPlayer.Event.EndReached -> finish()
                        MediaPlayer.Event.EncounteredError -> {
                            if (!software) {
                                resume=p.time.coerceAtLeast(0L)
                                software=true
                                video.post { if (!isFinishing && player === p) start() }
                            } else {
                                Toast.makeText(this,"تعذر تشغيل VLC، الانتقال إلى Media3",Toast.LENGTH_SHORT).show()
                                setResult(RESULT_OK)
                                finish()
                            }
                        }
                    }
                }
            }
            val media=Media(engine,Uri.parse(target))
            try {
                media.setHWDecoderEnabled(!software,!software)
                media.addOption(":network-caching=2500")
                p.media=media
            } finally { media.release() }
            p.play()
        } catch (_: Exception) {
            setResult(RESULT_OK)
            finish()
        }
    }

    private fun releasePlayer() {
        val p=player
        player=null
        if (p!=null) {
            runCatching { p.setEventListener(null) }
            runCatching { p.stop() }
            runCatching { p.detachViews() }
            runCatching { p.release() }
        }
        runCatching { lib?.release() }
        lib=null
    }

    override fun onStop() {
        player?.let { resume=it.time.coerceAtLeast(0L) }
        releasePlayer()
        super.onStop()
    }
    override fun onDestroy() {
        releasePlayer()
        url=null
        super.onDestroy()
    }
}
