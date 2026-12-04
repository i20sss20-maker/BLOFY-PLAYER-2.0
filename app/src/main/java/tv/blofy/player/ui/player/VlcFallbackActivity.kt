package tv.blofy.player.ui.player

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.os.SystemClock
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media as VlcMedia
import org.videolan.libvlc.MediaPlayer as VlcMediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import tv.blofy.player.BlofyApp
import tv.blofy.player.BuildConfig
import tv.blofy.player.core.playback.SecureVodEngineRelay
import tv.blofy.player.core.playback.MpvNativeBridge
import tv.blofy.player.R
import tv.blofy.player.data.ResumeWriteRequest
import tv.blofy.player.ui.common.BlofyTvDesign

/**
 * Narrow 4K/HEVC compatibility path.
 *
 * Media3 remains BLOFY's primary playback engine. This screen is entered only after Media3
 * exhausts its decoder compatibility retry for non-live UHD content. LibVLC first tries its
 * hardware path and, if that fails, performs one software-decoder attempt.
 */
class VlcFallbackActivity : AppCompatActivity() {
    private lateinit var videoLayout: VLCVideoLayout
    private lateinit var notice: TextView
    private lateinit var progress: TextView
    private lateinit var hint: TextView
    private lateinit var remoteControls: LinearLayout
    private lateinit var remotePlayPause: TextView
    private lateinit var rootFrame: FrameLayout

    private var libVlc: LibVLC? = null
    private var secureRelay: SecureVodEngineRelay? = null
    private var foreground = false
    private var player: VlcMediaPlayer? = null
    private var playbackUrl = ""
    private var title = ""
    private var contentKey = ""
    private var providerId = ""
    private var contentKind = ""
    private var resumeMs = 0L
    private var softwareAttempted = false
    private var resumeApplied = false
    private var started = false
    private var ended = false
    private lateinit var engineBadge: TextView
    private var mpv: MpvNativeBridge? = null
    private var mpvView: SurfaceView? = null
    private var mpvAttempted = false
    private var mpvLoaded = false
    private var mpvPaused = false
    private var mpvDeadline = 0L
    private var mpvGeneration = 0

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY

        playbackUrl = intent.getStringExtra(PlayerActivity.EXTRA_URL).orEmpty()
        title = intent.getStringExtra(PlayerActivity.EXTRA_TITLE).orEmpty()
        contentKey = intent.getStringExtra(PlayerActivity.EXTRA_CONTENT_KEY).orEmpty()
        providerId = intent.getStringExtra(PlayerActivity.EXTRA_PROVIDER_ID).orEmpty()
        contentKind = intent.getStringExtra(PlayerActivity.EXTRA_KIND).orEmpty()
        resumeMs = intent.getLongExtra(PlayerActivity.EXTRA_RESUME_MS, 0L).coerceAtLeast(0L)

        if (playbackUrl.isBlank()) {
            finish()
            return
        }
        buildUi()
    }

    override fun onStart() {
        super.onStart()
        foreground = true
        if (!started && playbackUrl.isNotBlank()) {
            softwareAttempted = false
            mpvAttempted = false
            startVlc(hardware = true)
        }
    }

    override fun onStop() {
        foreground = false
        mainHandler.removeCallbacksAndMessages(null)
        if (!ended) saveResume()
        releaseMpv()
        secureRelay?.close(); secureRelay = null
        releasePlayer()
        super.onStop()
    }

    override fun onDestroy() {
        foreground = false
        mainHandler.removeCallbacksAndMessages(null)
        releaseMpv()
        secureRelay?.close(); secureRelay = null
        releasePlayer()
        runCatching { libVlc?.release() }
        libVlc = null
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BUTTON_A -> {
                if (event.repeatCount == 0) {
                    if (focusedVlcButton()) currentFocus?.performClick() else togglePlayback()
                }
                true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_SPACE -> { if (event.repeatCount == 0) togglePlayback(); true }
            KeyEvent.KEYCODE_DPAD_UP -> {
                remotePlayPause.requestFocus()
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                rootFrame.requestFocus()
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (focusedVlcButton()) super.dispatchKeyEvent(event)
                else { seekBy(if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 10_000L else -10_000L); true }
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-10_000L); true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(10_000L); true }
            KeyEvent.KEYCODE_BACK -> {
                finish()
                true
            }
            else -> super.dispatchKeyEvent(event)
        }
    }

    private fun focusedVlcButton(): Boolean =
        ::remoteControls.isInitialized && currentFocus?.parent === remoteControls

    private fun buildUi() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            isFocusable = true
            isFocusableInTouchMode = true
        }

        rootFrame = root
        videoLayout = VLCVideoLayout(this)
        root.addView(videoLayout, FrameLayout.LayoutParams(-1, -1))

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22), dp(15), dp(22), dp(15))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xD708060D.toInt(), 0x7208060D, 0x0008060D)
            )
        }
        top.addView(TextView(this).apply {
            text = title.ifBlank { getString(R.string.player_4k_compatibility_title) }
            textSize = 17f
            typeface = BlofyTvDesign.HeadingTypeface
            setTextColor(Color.WHITE)
            maxLines = 1
        }, LinearLayout.LayoutParams(0, -2, 1f))
        engineBadge = TextView(this).apply {
            text = "4K · VLC"
            textSize = 11f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(0xFFF0DDFF.toInt())
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(0xB3321C49.toInt())
                setStroke(dp(1), 0xFFB98AEF.toInt())
            }
        }
        top.addView(engineBadge)
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        notice = TextView(this).apply {
            text = getString(R.string.player_4k_compatibility_starting)
            textSize = 13f
            typeface = BlofyTvDesign.MediumTypeface
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(11), dp(18), dp(11))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(0xE324172F.toInt())
                setStroke(dp(1), 0xFFB98AEF.toInt())
            }
        }
        root.addView(notice, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(74)
        })

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(14), dp(20), dp(14))
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(0xE508060D.toInt(), 0x8A08060D.toInt(), 0x0008060D)
            )
        }
        progress = TextView(this).apply {
            text = "00:00 / --:--"
            textSize = 13f
            typeface = BlofyTvDesign.MediumTypeface
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        hint = TextView(this).apply {
            text = getString(R.string.player_4k_compatibility_controls)
            textSize = 11.5f
            typeface = BlofyTvDesign.MediumTypeface
            setTextColor(BlofyTvDesign.TextSecondary)
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
        }
        remoteControls = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, dp(6))
        }
        val backButton = vlcControl("−10s") { seekBy(-10_000L) }
        remotePlayPause = vlcControl("▶ / ❚❚") { togglePlayback() }
        val forwardButton = vlcControl("+10s") { seekBy(10_000L) }
        val buttons = listOf(backButton, remotePlayPause, forwardButton)
        buttons.forEachIndexed { index, button ->
            remoteControls.addView(button, LinearLayout.LayoutParams(dp(98), dp(48)).apply {
                if (index < buttons.lastIndex) marginEnd = dp(10)
            })
            button.nextFocusLeftId = buttons[(index + buttons.size - 1) % buttons.size].id
            button.nextFocusRightId = buttons[(index + 1) % buttons.size].id
        }
        bottom.addView(progress)
        bottom.addView(remoteControls)
        bottom.addView(hint)
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        setContentView(root)
        root.requestFocus()
    }

    private fun vlcControl(label: String, onClick: () -> Unit) = TextView(this).apply {
        id = View.generateViewId()
        text = label
        textSize = 16f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        isFocusable = true
        isClickable = true
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(0xC42C1A42.toInt())
            setStroke(dp(1), 0xFFB98AEF.toInt())
        }
        setOnFocusChangeListener { view, focused ->
            view.alpha = if (focused) 1f else 0.7f
            if (focused) this@VlcFallbackActivity.hint.text = view.contentDescription
        }
        contentDescription = label
        setOnClickListener { onClick() }
    }

    private fun ensureLibVlc(): LibVLC {
        libVlc?.let { return it }
        return LibVLC(applicationContext, arrayListOf(
            "--no-video-title-show",
            "--network-caching=1500"
        )).also { libVlc = it }
    }

    private fun startVlc(hardware: Boolean) {
        if (!foreground || isFinishing || playbackUrl.isBlank()) return
        releasePlayer()
        engineBadge.text = "4K · VLC"
        videoLayout.visibility = View.VISIBLE
        val engineUrl = if (BuildConfig.CODE_ONLY_LOGIN) {
            val relay = secureRelay ?: runCatching {
                SecureVodEngineRelay.start(applicationContext,playbackUrl,contentKind)
            }.getOrNull()?.also { secureRelay = it }
            if (relay == null) { showTerminalFailure(); return }
            relay.engineUrl
        } else playbackUrl
        resumeApplied = false

        val vlc = runCatching { ensureLibVlc() }.getOrElse { startMpvOrFail(); return }
        val next = runCatching { VlcMediaPlayer(vlc) }.getOrElse { startMpvOrFail(); return }
        player = next
        started = true

        runCatching { next.attachViews(videoLayout, null, true, false) }
            .onFailure {
                startMpvOrFail()
                return
            }

        next.setEventListener { event ->
            when (event.type) {
                VlcMediaPlayer.Event.Playing -> runOnUiThread {
                    if (player !== next || !foreground || isFinishing) return@runOnUiThread
                    if (!resumeApplied && resumeMs > 0L) {
                        runCatching { next.setTime(resumeMs) }
                        resumeApplied = true
                    }
                    notice.visibility = View.GONE
                    updateProgress()
                }
                VlcMediaPlayer.Event.TimeChanged,
                VlcMediaPlayer.Event.LengthChanged -> runOnUiThread {
                    if (player === next && foreground && !isFinishing) updateProgress()
                }
                VlcMediaPlayer.Event.Paused -> runOnUiThread {
                    if (player !== next || !foreground || isFinishing) return@runOnUiThread
                    notice.text = getString(R.string.player_4k_compatibility_paused)
                    notice.visibility = View.VISIBLE
                }
                VlcMediaPlayer.Event.EndReached -> runOnUiThread {
                    if (player !== next || !foreground || isFinishing) return@runOnUiThread
                    ended = true
                    saveResume(completed = true)
                    finish()
                }
                VlcMediaPlayer.Event.EncounteredError -> runOnUiThread {
                    if (player !== next || !foreground || isFinishing) return@runOnUiThread
                    if (player === next && foreground && !softwareAttempted && !isFinishing) {
                        resumeMs = maxOf(resumeMs, runCatching { next.time }.getOrDefault(0L).coerceAtLeast(0L))
                        softwareAttempted = true
                        notice.text = getString(R.string.player_4k_compatibility_software)
                        notice.visibility = View.VISIBLE
                        mainHandler.post { if (foreground && !isFinishing && player === next) startVlc(hardware = false) }
                    } else {
                        resumeMs = maxOf(resumeMs, runCatching { next.time }.getOrDefault(0L))
                        startMpvOrFail()
                    }
                }
            }
        }

        val media = VlcMedia(vlc, Uri.parse(engineUrl)).apply {
            setHWDecoderEnabled(hardware, hardware)
            addOption(":network-caching=1500")
            addOption(":http-user-agent=BLOFY PLAYER/2.0")
        }
        next.media = media
        media.release()
        notice.text = getString(
            if (hardware) R.string.player_4k_compatibility_starting
            else R.string.player_4k_compatibility_software
        )
        notice.visibility = View.VISIBLE
        runCatching { next.play() }.onFailure { startMpvOrFail() }
    }

    // Last-resort native fallback, restricted to authenticated single-file VOD.
    // Never give MPV the original URL or authorization, and never enable it for live/HLS.
    private fun startMpvOrFail() {
        secureRelay?.close(); secureRelay = null
        releasePlayer()
        if (!foreground || isFinishing || mpvAttempted || !BuildConfig.CODE_ONLY_LOGIN ||
            !BuildConfig.MPV_EXTENSION_BUNDLED || !SecureVodEngineRelay.eligible(playbackUrl, contentKind)) {
            showTerminalFailure()
            return
        }
        mpvAttempted = true
        mpvLoaded = false
        mpvPaused = false
        val relay = runCatching {
            SecureVodEngineRelay.start(applicationContext, playbackUrl, contentKind)
        }.getOrNull()
        if (relay == null) { showTerminalFailure(); return }
        secureRelay = relay
        val engine = MpvNativeBridge.createOrNull()
        if (engine == null) { releaseMpv(); showTerminalFailure(); return }
        mpv = engine
        started = true
        val generation = ++mpvGeneration
        val surface = SurfaceView(this)
        mpvView = surface
        videoLayout.visibility = View.GONE
        engineBadge.text = "4K · MPV"
        notice.text = getString(R.string.player_4k_compatibility_starting)
        notice.visibility = View.VISIBLE
        mpvDeadline = SystemClock.elapsedRealtime() + 25_000L
        fun current() = foreground && !isFinishing && mpv === engine && mpvGeneration == generation
        mainHandler.postDelayed({
            if (current() && !mpvLoaded) { releaseMpv(); showTerminalFailure() }
        }, 25_000L)
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            private var opened = false
            override fun surfaceCreated(holder: SurfaceHolder) {
                if (!current() || opened) return
                opened = true
                if (!engine.open(applicationContext, holder.surface, relay.engineUrl, true) { result ->
                    mainHandler.post {
                        if (current()) {
                            if (result != 0) { releaseMpv(); showTerminalFailure() }
                            else pollMpv(engine, generation)
                        }
                    }
                }) { releaseMpv(); showTerminalFailure() }
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                if (current()) { releaseMpv(); showTerminalFailure() }
            }
        })
        rootFrame.addView(surface, 1, FrameLayout.LayoutParams(-1, -1))
    }

    private fun pollMpv(engine: MpvNativeBridge, generation: Int) {
        if (!foreground || isFinishing || mpv !== engine || generation != mpvGeneration) return
        if (!engine.poll { event, position ->
            mainHandler.post {
                if (!foreground || isFinishing || mpv !== engine || generation != mpvGeneration) return@post
                when {
                    event < 0 || (!mpvLoaded && SystemClock.elapsedRealtime() >= mpvDeadline) -> {
                        releaseMpv(); showTerminalFailure(); return@post
                    }
                    event == 2 -> {
                        ended = true
                        if (position >= 0) resumeMs = position
                        saveResume(completed = true)
                        releaseMpv()
                        finish()
                        return@post
                    }
                    event == 1 && !mpvLoaded -> {
                        mpvLoaded = true
                        if (resumeMs > 0L) engine.seek(resumeMs)
                        notice.visibility = View.GONE
                    }
                    mpvLoaded && position >= 0L -> {
                        resumeMs = position
                        progress.text = "${formatTime(position)} / --:--"
                    }
                }
                mainHandler.postDelayed({ pollMpv(engine, generation) }, 250L)
            }
        }) { releaseMpv(); showTerminalFailure() }
    }

    private fun releaseMpv() {
        val engine = mpv
        val surface = mpvView
        if (engine == null && surface == null && !mpvAttempted) return
        ++mpvGeneration
        mpv = null
        mpvView = null
        mpvLoaded = false
        mpvPaused = false
        secureRelay?.close(); secureRelay = null
        // Close transport before the native player. Remove the view only once
        // the native worker releases its Surface global reference.
        if (engine != null) engine.closeWhenReleased {
            mainHandler.post { surface?.let { (it.parent as? FrameLayout)?.removeView(it) } }
        } else surface?.let { (it.parent as? FrameLayout)?.removeView(it) }
        started = false
    }

    private fun togglePlayback() {
        mpv?.let { active ->
            if (!mpvLoaded) return
            val paused = !mpvPaused
            if (active.pause(paused)) {
                mpvPaused = paused
                notice.text = getString(R.string.player_4k_compatibility_paused)
                notice.visibility = if (paused) View.VISIBLE else View.GONE
            }
            return
        }
        val active = player ?: return
        if (active.isPlaying) {
            active.pause()
        } else {
            active.play()
            notice.visibility = View.GONE
        }
    }

    private fun seekBy(deltaMs: Long) {
        mpv?.let { active ->
            if (mpvLoaded) active.seek((resumeMs + deltaMs).coerceAtLeast(0L))
            return
        }
        val active = player ?: return
        if (!active.isSeekable) {
            hint.text = if (java.util.Locale.getDefault().language == "ar")
                "هذا الملف لا يدعم التقديم والتأخير"
            else "Seeking is not available for this file"
            return
        }
        val length = runCatching { active.length }.getOrDefault(0L).coerceAtLeast(0L)
        val current = runCatching { active.time }.getOrDefault(0L).coerceAtLeast(0L)
        val target = (current + deltaMs).coerceAtLeast(0L).let { if (length > 0L) it.coerceAtMost(length) else it }
        runCatching { active.setTime(target) }
        resumeMs = target
        updateProgress()
    }

    private fun updateProgress() {
        val active = player ?: return
        val position = runCatching { active.time }.getOrDefault(resumeMs).coerceAtLeast(0L)
        val duration = runCatching { active.length }.getOrDefault(0L).coerceAtLeast(0L)
        resumeMs = position
        progress.text = "${formatTime(position)} / ${if (duration > 0L) formatTime(duration) else "--:--"}"
    }

    private fun saveResume(completed: Boolean = false) {
        if (contentKind == "live" || contentKey.isBlank() || providerId.isBlank()) return
        val active = player
        val duration = runCatching { active?.length ?: 0L }.getOrDefault(0L).coerceAtLeast(0L)
        val sampled = runCatching { active?.time ?: resumeMs }.getOrDefault(resumeMs).coerceAtLeast(0L)
        val position = if (completed && duration > 0L) duration else maxOf(resumeMs, sampled)
        resumeMs = position
        (application as? BlofyApp)?.resumeStateWriter?.enqueue(
            ResumeWriteRequest(
                contentKey = contentKey,
                providerId = providerId,
                kind = contentKind,
                positionMs = position,
                durationMs = duration
            )
        )
    }

    private fun releasePlayer() {
        val active = player ?: run {
            started = false
            return
        }
        player = null
        started = false
        runCatching { active.stop() }
        runCatching { active.detachViews() }
        runCatching { active.release() }
    }

    private fun showTerminalFailure() {
        notice.text = if (mpvAttempted) {
            if (java.util.Locale.getDefault().language == "ar") "تعذر التشغيل بمحركات التوافق"
            else "Compatibility engines could not play this file"
        } else getString(R.string.player_4k_compatibility_failed_vlc)
        notice.visibility = View.VISIBLE
        progress.text = getString(R.string.player_4k_compatibility_back)
    }

    private fun formatTime(ms: Long): String {
        val total = (ms.coerceAtLeast(0L) / 1000L)
        val hours = total / 3600L
        val minutes = (total % 3600L) / 60L
        val seconds = total % 60L
        return if (hours > 0L) "%d:%02d:%02d".format(hours, minutes, seconds)
        else "%02d:%02d".format(minutes, seconds)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
