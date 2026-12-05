package tv.blofy.player.ui.player

import android.content.Intent
import tv.blofy.player.ui.common.ContentPresentation

import android.app.AlertDialog
import android.content.res.Configuration
import android.graphics.Color
import tv.blofy.player.ui.common.CinemaStyle
import tv.blofy.player.ui.common.BlofyTvDesign
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.appcompat.widget.AppCompatImageButton
import android.content.res.ColorStateList
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import tv.blofy.player.ui.settings.RuntimeSettings
import tv.blofy.player.core.playback.ArabicSubtitlePolicy
import tv.blofy.player.core.playback.ResumeCheckpoint
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import tv.blofy.player.core.security.ContentAccessActivity
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import tv.blofy.player.R
import tv.blofy.player.BlofyApp
import tv.blofy.player.BuildConfig
import tv.blofy.player.core.diagnostics.StreamConnectionDiagnostics
import tv.blofy.player.core.diagnostics.StreamAudioHealth
import tv.blofy.player.core.device.DeviceClass
import tv.blofy.player.core.playback.PlaybackResumeState
import tv.blofy.player.core.playback.BlofyPlaybackSession
import tv.blofy.player.core.playback.ContentUrlResolver
import tv.blofy.player.core.playback.SmartZappingCache
import tv.blofy.player.core.playback.SmartZappingCoordinator
import tv.blofy.player.core.provider.LiveFormat
import tv.blofy.player.core.provider.PlayerPreference
import tv.blofy.player.core.provider.ProviderKind
import tv.blofy.player.core.provider.ProviderProfile
import tv.blofy.player.core.provider.TransportPreference
import tv.blofy.player.core.remote.RemoteAction
import tv.blofy.player.core.remote.RemoteKeyRouter
import tv.blofy.player.data.ContentRepository
import tv.blofy.player.data.PlaylistManager
import tv.blofy.player.data.RecentChannelStore
import tv.blofy.player.data.ResumeWriteRequest
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.ProviderEntity
import tv.blofy.player.data.local.StreamEntity
import tv.blofy.player.data.remote.XtreamClient
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(markerClass = [UnstableApi::class])
open class PlayerActivity : ContentAccessActivity() {
    private lateinit var session: BlofyPlaybackSession
    private var sessionReleased = true
    private var suspendedPlayback: PlaybackResumeState? = null
    private var episodeNavigationJob: Job? = null
    private lateinit var playerView: PlayerView
    private lateinit var hud: LinearLayout
    private lateinit var hudOverlay: View
    private var touchPlaybackControls: LinearLayout? = null
    private var controlInsets = Insets.NONE
    private var seeking = false
    private val checkpoint = ResumeCheckpoint()
    private val subtitlePolicy = ArabicSubtitlePolicy()
    private var lastCheckpointAt = 0L
    private var defaultTextDisabled = false
    private var pendingNetworkRecovery = false
    private var disconnectedAtElapsedMs = 0L
    private var vlcFallbackLaunched = false
    private var lastStreamAudioHealth = ""
    private var arabicAudioSession: StreamArabicAudioSession? = null
    private lateinit var connectionNotice: TextView
    private lateinit var controlHint: TextView
    private var networkRegistered = false
    private val connectivity by lazy { getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager }
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) { runOnUiThread {
            if (!sessionReleased && !online()) {
                if (disconnectedAtElapsedMs == 0L) {
                    disconnectedAtElapsedMs = android.os.SystemClock.elapsedRealtime()
                }
                pendingNetworkRecovery = true
                saveResume()
                showConnectionNotice(getString(R.string.player_offline))
            }
        } }
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            if (PlayerNetworkPolicy.canAttempt(capabilities)) runOnUiThread {
                if (!sessionReleased && pendingNetworkRecovery) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    val offlineMs = if (disconnectedAtElapsedMs > 0L)
                        (now - disconnectedAtElapsedMs).coerceAtLeast(0L) else 0L
                    disconnectedAtElapsedMs = 0L
                    pendingNetworkRecovery = false
                    if (PlayerNetworkPolicy.shouldRetryAfterReconnect(
                            session.player.playerError != null,
                            session.player.playbackState, offlineMs
                        )) retryPlayback()
                    else if (::connectionNotice.isInitialized) connectionNotice.visibility = View.GONE
                }
            }
        }
    }
    private val isTv by lazy { DeviceClass.isTv(this) }
    private lateinit var titleView: TextView
    private lateinit var epgView: TextView
    private lateinit var channelNumberView: TextView
    private var commentaryButton: AppCompatImageButton? = null
    private var liveFormatInfo: TextView? = null
    private var commentaryCaption: TextView? = null
    private var liveDock: LinearLayout? = null
    private val optionalLiveCells = mutableListOf<View>()
    private var matchMode = false
    private lateinit var audioButton: AppCompatImageButton
    private lateinit var subtitleButton: AppCompatImageButton
    private lateinit var qualityButton: AppCompatImageButton
    private lateinit var favoriteButton: AppCompatImageButton
    private lateinit var playPauseButton: AppCompatImageButton

    private var progressBar: ProgressBar? = null
    private var positionView: TextView? = null
    private var durationView: TextView? = null
    private var epgJob: Job? = null
    private var epgRefreshJob: Job? = null
    private var zappingWarmJob: Job? = null
    private var zappingJob: Job? = null

    private var digitBuffer = ""
    private var digitGeneration = 0
    private var channelOverlayGeneration = 0
    private var autoNextTriggered = false
    private var pendingZapDelta = 0

    private val providerId by lazy { intent.getStringExtra(EXTRA_PROVIDER_ID).orEmpty() }
    private val kind by lazy { intent.getStringExtra(EXTRA_KIND).orEmpty() }
    // Live channel search can select a channel from a different category
    // without creating a second player. Read the current Intent identity.
    private val categoryId get() = intent.getStringExtra(EXTRA_CATEGORY_ID)
    private val seriesId by lazy { intent.getStringExtra(EXTRA_SERIES_ID).orEmpty() }
    private val dao by lazy { BlofyDatabase.get(applicationContext).dao() }
    private val zappingCoordinator by lazy { SmartZappingCoordinator(dao) }

    private var liveProvider: ProviderEntity? = null
    private var currentContentKey = ""
    private var currentStreamId = ""
    private var currentTitle = ""
    private var currentSeason = 0
    private var currentEpisode = 0

    private val hideHudRunnable = Runnable {
        if (::hud.isInitialized && !isFinishing && hud.visibility == View.VISIBLE) {
            if (BuildConfig.CODE_ONLY_LOGIN && kind == KIND_LIVE && !hasWindowFocus()) keepHudVisible()
            else hideHud()
        }
    }

    private val progressRunnable = object : Runnable {
        override fun run() {
            if (!::session.isInitialized || sessionReleased || isFinishing || kind == KIND_LIVE) return
            updateProgressUi()
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastCheckpointAt >= 5_000L) { saveResume(); lastCheckpointAt = now }
            hud.postDelayed(this, 500L)
        }
    }

    override fun onContentAccessDenied() {
        // No playback was authorized: return to the existing caller, without synthesizing a
        // details/episodes destination which would immediately ask for the cancelled PIN again.
        intent.putExtra(PlayerReturnNavigationLifecycle.EXTRA_RETURN_ALREADY_ROUTED, true)
        finish()
    }

    override fun onContentReady(savedInstanceState: Bundle?) {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        if (url.isBlank()) {
            finish()
            return
        }

        currentContentKey = savedInstanceState?.getString(EXTRA_CONTENT_KEY) ?: intent.getStringExtra(EXTRA_CONTENT_KEY).orEmpty()
        currentStreamId = savedInstanceState?.getString(EXTRA_STREAM_ID) ?: intent.getStringExtra(EXTRA_STREAM_ID).orEmpty()
        currentTitle = savedInstanceState?.getString(EXTRA_TITLE) ?: intent.getStringExtra(EXTRA_TITLE).orEmpty()
        currentSeason = savedInstanceState?.getInt(EXTRA_SEASON) ?: intent.getIntExtra(EXTRA_SEASON, 0)
        currentEpisode = savedInstanceState?.getInt(EXTRA_EPISODE) ?: intent.getIntExtra(EXTRA_EPISODE, 0)

        val initialPosition = savedInstanceState?.getLong(EXTRA_RESUME_MS) ?: intent.getLongExtra(EXTRA_RESUME_MS, 0L)
        checkpoint.reset(initialPosition)
        subtitlePolicy.manual = savedInstanceState?.getBoolean("subtitle_manual") ?: false
        subtitlePolicy.disabledAutomatically = savedInstanceState?.getBoolean("subtitle_auto_disabled") ?: false
        initializePlaybackSession()
        // Apply saved subtitle preference BEFORE the first media prepare.
        // Applying it only from onActivityCreated after playback starts can
        // make embedded MKV captions appear late on slower Android TV boxes.
        val subtitleSelection = session.player.trackSelectionParameters.buildUpon()
        when (RuntimeSettings.subtitleLanguage(this)) {
            RuntimeSettings.SubtitleLanguage.OFF ->
                subtitleSelection.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            RuntimeSettings.SubtitleLanguage.AUTO ->
                subtitleSelection.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setPreferredTextLanguage(null)
            RuntimeSettings.SubtitleLanguage.ARABIC_FIRST ->
                subtitleSelection.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setPreferredTextLanguage("ar")
        }
        if (BuildConfig.CODE_ONLY_LOGIN) {
            StreamAudioPreferences.preferred(this)?.let { language ->
                subtitleSelection.setPreferredAudioLanguage(language)
            }
        }
        session.player.trackSelectionParameters = subtitleSelection.build()
        defaultTextDisabled = session.player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        savedInstanceState?.getBundle("track_parameters")?.let {
            session.player.trackSelectionParameters = androidx.media3.common.TrackSelectionParameters.fromBundle(it)
        }

        buildPlayerUi()
        if (savedInstanceState != null && currentContentKey != intent.getStringExtra(EXTRA_CONTENT_KEY).orEmpty()) {
            // Persist identities, never credential-bearing stream URLs in saved state.
            lifecycleScope.launch {
                val provider = dao.provider(providerId) ?: run { finish(); return@launch }
                val episode = if (kind == KIND_EPISODE) dao.episode(currentContentKey) else null
                val stream = if (kind != KIND_EPISODE) dao.stream(currentContentKey) else null
                val restoredUrl = when {
                    episode != null -> ContentUrlResolver.episode(provider, episode)
                    stream != null && kind == KIND_LIVE -> ContentUrlResolver.live(provider, profileFromIntent(), stream)
                    stream != null -> ContentUrlResolver.movie(provider, stream)
                    else -> null
                }
                if (restoredUrl == null) { finish(); return@launch }
                val fallbacks = when {
                    episode != null -> ContentUrlResolver.recoveryUrls(provider, episode)
                    stream != null -> ContentUrlResolver.recoveryUrls(provider, profileFromIntent(), stream)
                    else -> emptyList()
                }
                val state = PlaybackResumeState(restoredUrl, initialPosition, savedInstanceState.getBoolean("play_when_ready", true),
                    fallbacks, session.player.trackSelectionParameters)
                if (sessionReleased) suspendedPlayback = state else {
                    session.play(state.url, state.positionMs, fallbackUrls = state.fallbackUrls)
                    session.player.playWhenReady = state.playWhenReady
                }
            }
        } else {
            session.play(url, initialPosition, fallbackUrl = intent.getStringExtra(EXTRA_FALLBACK_URL),
                fallbackUrls = intent.getStringArrayListExtra(EXTRA_FALLBACK_URLS).orEmpty())
            savedInstanceState?.let { session.player.playWhenReady = it.getBoolean("play_when_ready", true) }
        }
        updateTitle(currentTitle)
        refreshFavoriteState()
        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) && kind != KIND_LIVE) {
            hud.removeCallbacks(progressRunnable)
            hud.post(progressRunnable)
        }

        if (kind == KIND_LIVE) {
            RecentChannelStore.record(this, providerId, currentContentKey)
            primeSmartZapping()
            requestShortEpgRefresh()
            observeEpg()
        }
    }

    internal open fun createPlaybackSession(): BlofyPlaybackSession = BlofyPlaybackSession(
        context = this,
        profile = profileFromIntent(),
        contentKind = kind.ifBlank { "unknown" },
        onTerminalError = { failedUrl ->
            saveResume()
            pendingNetworkRecovery = !online()
            if (pendingNetworkRecovery && disconnectedAtElapsedMs == 0L) {
                disconnectedAtElapsedMs = android.os.SystemClock.elapsedRealtime()
            }
            val safeNativeFallback = !BuildConfig.CODE_ONLY_LOGIN ||
                tv.blofy.player.core.playback.SecureVodEngineRelay.eligible(failedUrl,kind)
            if (safeNativeFallback &&
                !pendingNetworkRecovery &&
                kind != KIND_LIVE &&
                session.usedUltraHdCompatibilityFallback()
            ) {
                // STREAM native fallback uses a session-bound loopback relay, never a raw bearer.
                launchVlcCompatibilityFallback(failedUrl)
            } else {
                val cause = session.player.playerError?.let(StreamConnectionDiagnostics::classify)
                val detail = if (BuildConfig.CODE_ONLY_LOGIN &&
                    cause != null && cause != StreamConnectionDiagnostics.Cause.OTHER)
                    StreamConnectionDiagnostics.guidance(this@PlayerActivity, cause)
                else getString(if (pendingNetworkRecovery) R.string.player_offline else R.string.player_retry_error)
                showConnectionNotice(detail)
            }
        }
    )

    private fun initializePlaybackSession() {
        session = createPlaybackSession()
        sessionReleased = false
        session.player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (sessionReleased) return
                if (playbackState == Player.STATE_READY && ::connectionNotice.isInitialized) {
                    connectionNotice.visibility = View.GONE
                }
                arabicAudioSession?.onPrimaryPlaybackChanged()
                if (playbackState == Player.STATE_READY) reportStreamAudioHealth()
                if (playbackState == Player.STATE_ENDED) saveResume()
                if (playbackState == Player.STATE_ENDED && kind == KIND_EPISODE && !autoNextTriggered) {
                    autoNextTriggered = true
                    playAdjacentEpisode(1, automatic = true)
                }
                if (kind != KIND_LIVE) {
                    updateProgressUi()
                }
                updatePlayPauseLabel()
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                updateLiveFormatInfo()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!sessionReleased) {
                    arabicAudioSession?.onPrimaryPlaybackChanged()
                    updatePlayPauseLabel()
                    if (!isPlaying) saveResume()
                }
            }
            override fun onTracksChanged(tracks: Tracks) {
                if (sessionReleased) return
                updateLiveFormatInfo()
                if (kind == KIND_LIVE) {
                    reportStreamAudioHealth()
                    return
                }
                val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                    .firstNotNullOfOrNull { group -> (0 until group.length).firstOrNull { group.isTrackSelected(it) }?.let { group.getTrackFormat(it).language } }
                val disabled = subtitlePolicy.textDisabled(audio) ?: return
                val desired = disabled || defaultTextDisabled
                if (session.player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT) != desired) {
                    session.player.trackSelectionParameters = session.player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, desired).build()
                }
            }
        })
    }

    // Diagnostic only: never retry a working video session just because
    // audio is missing, and never include the Xtream URL or code in logs.
    private fun reportStreamAudioHealth() {
        if (!ownsBlofyAudio() || kind != KIND_LIVE || sessionReleased ||
            arabicAudioSession?.isActive == true) return
        val status = StreamAudioHealth.inspect(
            session.player.currentTracks,
            session.player.volume,
            known = session.player.playbackState == Player.STATE_READY
        ).safeLogCode()
        if (status != lastStreamAudioHealth) {
            lastStreamAudioHealth = status
            android.util.Log.i("BLOFY_AUDIO_HEALTH", status)
        }
    }

    private fun restorePlaybackSession() {
        if (!sessionReleased || isFinishing) return
        val state = suspendedPlayback ?: return
        initializePlaybackSession()
        playerView.player = session.player
        session.player.trackSelectionParameters = state.trackSelectionParameters
        session.play(state.url, state.positionMs, fallbackUrls = state.fallbackUrls)
        session.player.playWhenReady = state.playWhenReady
        suspendedPlayback = null
    }

    private fun releasePlaybackSession() {
        if (!::session.isInitialized || sessionReleased) return
        saveResume()
        suspendedPlayback = session.resumeState()?.let { state ->
            if (kind != KIND_LIVE && state.positionMs <= 0L && session.player.playbackState != Player.STATE_READY)
                state.copy(positionMs = checkpoint.positionMs) else state
        }
        arabicAudioSession?.stop()
        arabicAudioSession = null
        sessionReleased = true
        episodeNavigationJob?.cancel()
        zappingJob?.cancel()
        pendingZapDelta = 0
        if (::hud.isInitialized) {
            hud.removeCallbacks(progressRunnable)
            hud.removeCallbacks(hideHudRunnable)
        }
        session.release { if (::playerView.isInitialized) playerView.player = null }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun controlSize(widthDp: Int): LinearLayout.LayoutParams {
        val narrow = !isTv && resources.configuration.screenWidthDp < 600
        return LinearLayout.LayoutParams(if (narrow) 0 else dp(if (widthDp == 100) 60 else 52), dp(52), if (narrow) 1f else 0f)
    }

    private fun buildPlayerUi() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        playerView = PlayerView(this).apply {
            useController = false
            player = session.player
            isFocusable = true
            isFocusableInTouchMode = true
            setShutterBackgroundColor(Color.BLACK)
        }
        root.addView(
            playerView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        if (!isTv) {
            root.addView(View(this).apply {
                contentDescription = getString(R.string.player_toggle_controls)
                isFocusable = false
                setOnClickListener {
                    if (hud.visibility == View.VISIBLE) hideHud() else showHudBriefly()
                }
            }, FrameLayout.LayoutParams(-1, -1))
        }

        channelNumberView = TextView(this).apply {
            textSize = 34f
            typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(24, 10, 24, 10)
            background = GradientDrawable().apply {
                cornerRadius = 18f
                setColor(Color.argb(225, 43, 18, 76))
                setStroke(2, PURPLE_SOFT)
            }
            visibility = View.GONE
        }
        root.addView(
            channelNumberView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                topMargin = 34
                marginEnd = 42
            }
        )

        hud = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(36), dp(30), dp(36), dp(18))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x00090B10, 0xCC090B10.toInt(), 0xFA090B10.toInt())
            )
            visibility = View.GONE
        }

        connectionNotice = TextView(this).apply {
            textSize = 13f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = GradientDrawable().apply { setColor(0xED17131F.toInt()); cornerRadius = dp(14).toFloat(); setStroke(dp(1), PURPLE_SOFT) }
            isFocusable = true; isClickable = true; visibility = View.GONE
            setOnClickListener { retryPlayback() }
            setOnFocusChangeListener { view, focused -> view.alpha = if (focused) 1f else .85f }
        }
        root.addView(connectionNotice, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(30); leftMargin = dp(24); rightMargin = dp(24)
        })

        val eyebrow = TextView(this).apply {
            text = when (kind) {
                KIND_LIVE -> "BLOFY LIVE"
                KIND_EPISODE -> "BLOFY SERIES"
                else -> "BLOFY CINEMA"
            }
            textSize = 9f
            typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
            setTextColor(PURPLE_SOFT)
            letterSpacing = .08f
            setPadding(0, 0, 0, 5)
        }
        hud.addView(eyebrow)

        titleView = TextView(this).apply {
            textSize = 17f
            typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, 0, 0, dp(6))
        }
        hud.addView(titleView)
        if (BuildConfig.CODE_ONLY_LOGIN) {
            liveFormatInfo = TextView(this).apply {
                BlofyTvDesign.applyCaption(this)
                setTextColor(BlofyTvDesign.PurpleSoft)
                textSize = 12f
                setPadding(0, 0, 0, dp(8))
                maxLines = 2
            }.also { hud.addView(it) }
        }

        epgView = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.rgb(214, 203, 228))
            setPadding(0, 0, 0, 16)
            visibility = if (kind == KIND_LIVE) View.VISIBLE else View.GONE
            background = if (kind == KIND_LIVE) {
                GradientDrawable().apply {
                    cornerRadius = 14f
                    setColor(0x4D281D39)
                    setStroke(1, 0x554F3868)
                }
            } else {
                null
            }
            if (kind == KIND_LIVE) setPadding(18, 12, 18, 12)
        }
        hud.addView(epgView)

        if (kind != KIND_LIVE) {
            val timeline = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                setPadding(0, dp(4), 0, dp(8))
            }
            positionView = TextView(this).apply {
                text = "00:00"
                textSize = 11f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                isSingleLine = true
                textDirection = View.TEXT_DIRECTION_LTR
            }
            durationView = TextView(this).apply {
                text = "00:00"
                textSize = 11f
                setTextColor(Color.rgb(190, 180, 205))
                gravity = Gravity.CENTER
                isSingleLine = true
                textDirection = View.TEXT_DIRECTION_LTR
            }
            progressBar = if (!isTv) SeekBar(this).apply {
                max = 1000
                contentDescription = getString(R.string.player_seek_position)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onStartTrackingTouch(seekBar: SeekBar) { seeking = true; keepHudVisible() }
                    override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) = Unit
                    override fun onStopTrackingTouch(seekBar: SeekBar) {
                        seeking = false
                        val duration = session.player.duration
                        if (duration > 0) session.player.seekTo(duration * seekBar.progress / seekBar.max)
                        showHudBriefly()
                    }
                })
            } else ProgressBar(
                this,
                null,
                android.R.attr.progressBarStyleHorizontal
            ).apply {
                max = 1000
                progress = 0
            }

            timeline.addView(positionView, LinearLayout.LayoutParams(dp(66), dp(26)))
            timeline.addView(
                progressBar,
                LinearLayout.LayoutParams(0, dp(if (isTv) 3 else 48), 1f).apply {
                    marginEnd = dp(10)
                    marginStart = dp(10)
                }
            )
            timeline.addView(durationView, LinearLayout.LayoutParams(dp(66), dp(26)))
            hud.addView(timeline)
        }

        controlHint = TextView(this).apply {
            textSize = 11f; setTextColor(PURPLE_SOFT); gravity = Gravity.CENTER
            // TV viewers also need a visible caption for icon-only controls.
            visibility = View.VISIBLE
            text = if (isTv && kind == KIND_LIVE) {
                if (streamUiLanguage().startsWith("ar", ignoreCase = true))
                    "MENU / ↑ أدوات المشغل   •   OK القنوات"
                else "MENU / UP Playback controls   •   OK Channels"
            } else ""
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        hud.addView(controlHint, LinearLayout.LayoutParams(-1, dp(22)))

        run {
            val playbackControls = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                // Seek follows the physical, left-to-right timeline in either app language.
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                clipChildren = false
            }

            val rewindButton = controlButton(R.drawable.player_back, getString(if (kind == KIND_LIVE) R.string.player_previous else R.string.player_seek_back)) {
                if (kind == KIND_LIVE) switchLive(-1) else seekBy(-10_000L)
                showHudBriefly()
            }
            playPauseButton = controlButton(R.drawable.player_pause, getString(R.string.player_pause)) {
                togglePlayPause()
            }.apply { tag = "blofy_play_pause" }
            val forwardButton = controlButton(R.drawable.player_forward, getString(if (kind == KIND_LIVE) R.string.player_next else R.string.player_seek_forward)) {
                if (kind == KIND_LIVE) switchLive(1) else seekBy(10_000L)
                showHudBriefly()
            }

            playbackControls.addView(
                rewindButton,
                controlSize(76).apply { marginEnd = dp(8) }
            )
            playbackControls.addView(
                playPauseButton,
                controlSize(100).apply { marginEnd = dp(8) }
            )
            playbackControls.addView(
                forwardButton,
                controlSize(76)
            )
            hud.addView(
                playbackControls,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            )
            if (!isTv) touchPlaybackControls = playbackControls

            val options = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutDirection = resources.configuration.layoutDirection
                clipChildren = false
            }

            audioButton = controlButton(R.drawable.player_audio, getString(R.string.player_audio)) {
                showTrackDialog(C.TRACK_TYPE_AUDIO)
            }
            subtitleButton = controlButton(R.drawable.player_subtitles, getString(R.string.player_subtitles)) {
                showTrackDialog(C.TRACK_TYPE_TEXT)
            }
            qualityButton = controlButton(R.drawable.player_quality, getString(R.string.player_quality)) {
                showVideoQualityDialog()
            }
            favoriteButton = controlButton(R.drawable.player_favorite, getString(R.string.player_favorite)) {
                toggleFavorite()
            }.apply {
                visibility = if (kind == KIND_EPISODE) View.GONE else View.VISIBLE
            }

            options.addView(
                audioButton,
                controlSize(88).apply { marginEnd = dp(8) }
            )
            options.addView(
                subtitleButton,
                controlSize(88).apply { marginEnd = dp(8) }
            )
            options.addView(
                qualityButton,
                controlSize(88).apply { marginEnd = dp(8) }
            )

            if (kind != KIND_EPISODE) {
                options.addView(
                    favoriteButton,
                    controlSize(88)
                )
            } else {
                options.addView(
                    controlButton(R.drawable.player_previous, getString(R.string.player_previous)) { playAdjacentEpisode(-1) },
                    controlSize(76).apply { marginEnd = dp(8) }
                )
                options.addView(
                    controlButton(R.drawable.player_next, getString(R.string.player_next)) { playAdjacentEpisode(1) },
                    controlSize(76)
                )
            }
            if (BuildConfig.CODE_ONLY_LOGIN && kind == KIND_LIVE) {
                hud.removeView(playbackControls)
                options.removeAllViews()
                playbackControls.removeAllViews()
                val arabic = streamUiLanguage().startsWith("ar", ignoreCase = true)
                fun label(ar: String, en: String) = if (arabic) ar else en
                val epg = controlButton(R.drawable.cinema_live, label("دليل البرامج", "Guide")) { showCurrentLiveEpg() }
                val channels = controlButton(R.drawable.cinema_live, label("القنوات", "Channels")) {
                    (window.callback as? LiveHudActions)?.openChannelsFromHud()
                }
                val search = controlButton(R.drawable.cinema_search, label("بحث", "Search")) {
                    (window.callback as? LiveHudActions)?.openSearchFromHud()
                }
                val more = controlButton(R.drawable.cinema_settings, label("المزيد", "More")) { showLiveMoreOptions() }
                val last = controlButton(R.drawable.player_previous, label("آخر قناة", "Last channel")) { returnToLastLiveChannel() }
                commentaryButton = if (ownsBlofyAudio()) controlButton(R.drawable.player_audio, label("المعلقين", "Commentary")) {
                    val router = window.callback as? LiveHudActions
                    if (router != null) router.openCommentaryFromHud() else showArabicAudioMenu()
                } else null
                val dock = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    layoutDirection = View.LAYOUT_DIRECTION_LTR
                    clipChildren = false
                    setPadding(dp(8), dp(7), dp(8), dp(7))
                    background = BlofyTvDesign.glassSurface(dp(18).toFloat())
                }
                liveDock = dock
                matchMode = getSharedPreferences("blofy_display", MODE_PRIVATE).getBoolean("match_mode", false)
                val controls = listOfNotNull(channels, commentaryButton, audioButton, playPauseButton, epg, last, favoriteButton, subtitleButton, qualityButton, search, more)
                val ordered = if (arabic) controls.reversed() else controls
                ordered.forEachIndexed { index, view ->
                    val width = liveDockCellWidth(ordered.size)
                    val cell = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        clipChildren = false
                    }
                    cell.addView(view, LinearLayout.LayoutParams(dp(48), dp(48)))
                    cell.addView(TextView(this).apply {
                        text = view.contentDescription
                        BlofyTvDesign.applyCaption(this)
                        textSize = 10f
                        gravity = Gravity.CENTER
                        maxLines = 2
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }.also { if (view === commentaryButton) commentaryCaption = it }, LinearLayout.LayoutParams(-1, dp(30)))
                    if (view === favoriteButton || view === subtitleButton || view === search || view === epg) optionalLiveCells += cell
                    dock.addView(cell, LinearLayout.LayoutParams(dp(width), -2).apply { marginEnd = dp(2) })
                    view.nextFocusLeftId = ordered[PlayerHudKeyPolicy.wrappedHorizontalIndex(index, ordered.size, -1)].id
                    view.nextFocusRightId = ordered[PlayerHudKeyPolicy.wrappedHorizontalIndex(index, ordered.size, 1)].id
                    view.nextFocusUpId = view.id
                    view.nextFocusDownId = view.id
                }
                applyMatchMode()
                hud.addView(CinemaStyle.actionStrip(this, dock).apply {
                    isHorizontalScrollBarEnabled = true
                    isFillViewport = false
                    descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
                    layoutDirection = if (arabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                }, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
            } else if (isTv) {
                hud.removeView(playbackControls)
                val previousEpisode = if (kind == KIND_EPISODE) options.getChildAt(3) else null
                val nextEpisode = if (kind == KIND_EPISODE) options.getChildAt(4) else null
                options.removeAllViews()
                playbackControls.removeAllViews()
                val dock = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                    layoutDirection = View.LAYOUT_DIRECTION_LTR
                    setPadding(dp(9), dp(8), dp(9), dp(8))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(23).toFloat(); setColor(0xD4111116.toInt())
                        setStroke(dp(1), 0x403F374D)
                    }
                }
                val controls = listOfNotNull(audioButton, subtitleButton, previousEpisode, rewindButton,
                    playPauseButton, forwardButton, nextEpisode, qualityButton,
                    favoriteButton.takeIf { kind != KIND_EPISODE })
                controls.forEachIndexed { index, view ->
                    dock.addView(view, controlSize(if (view === playPauseButton) 100 else 76).apply {
                        if (index < controls.lastIndex) marginEnd = dp(8)
                    })
                    view.nextFocusLeftId = controls[
                        PlayerHudKeyPolicy.wrappedHorizontalIndex(index, controls.size, -1)
                    ].id
                    view.nextFocusRightId = controls[
                        PlayerHudKeyPolicy.wrappedHorizontalIndex(index, controls.size, 1)
                    ].id
                    view.nextFocusUpId = playPauseButton.id
                    view.nextFocusDownId = playPauseButton.id
                }
                if (BuildConfig.CODE_ONLY_LOGIN) {
                    hud.addView(CinemaStyle.actionStrip(this, dock).apply {
                        isHorizontalScrollBarEnabled = true
                        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
                        layoutDirection = View.LAYOUT_DIRECTION_LTR
                    }, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
                } else hud.addView(dock, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
            } else {
                for (index in 0 until options.childCount) {
                    options.getChildAt(index).layoutParams = (options.getChildAt(index).layoutParams as LinearLayout.LayoutParams).apply {
                        width = dp(52)
                        weight = 0f
                    }
                }
                if (BuildConfig.CODE_ONLY_LOGIN) {
                    val captions = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutDirection = resources.configuration.layoutDirection
                        gravity = Gravity.CENTER
                    }
                    val buttons = (0 until options.childCount).map(options::getChildAt)
                    options.removeAllViews()
                    buttons.forEach { button ->
                        val cell = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            gravity = Gravity.CENTER
                        }
                        cell.addView(button, LinearLayout.LayoutParams(dp(48), dp(48)))
                        cell.addView(TextView(this).apply {
                            text = button.contentDescription
                            BlofyTvDesign.applyCaption(this)
                            textSize = 10f
                            gravity = Gravity.CENTER
                            maxLines = 2
                            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        }, LinearLayout.LayoutParams(-1, dp(30)))
                        captions.addView(cell, LinearLayout.LayoutParams(dp(76), -2))
                    }
                    hud.addView(CinemaStyle.actionStrip(this, captions).apply { isHorizontalScrollBarEnabled = true })
                } else hud.addView(CinemaStyle.actionStrip(this, options).apply { isHorizontalScrollBarEnabled = true })
            }
        }

        hudOverlay = if (isTv) hud else ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            addView(hud, FrameLayout.LayoutParams(-1, -2))
            visibility = View.GONE
        }
        root.addView(
            hudOverlay,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )
        setContentView(root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            controlInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            updateHudLayout()
            insets
        }
        updateHudLayout()
        enterFullscreen()
        playerView.requestFocus()
        if (kind != KIND_LIVE) hud.post(progressRunnable)
        if (!isTv) showHudBriefly()
    }

    private fun enterFullscreen() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun liveDockCellWidth(count: Int): Int {
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val safeInsets = ((controlInsets.left + controlInsets.right) / density).toInt()
        val available = resources.configuration.screenWidthDp - (if (isTv) 96 else 48) - safeInsets
        return if (isTv) (available / count.coerceAtLeast(1) - 2).coerceIn(60, 80) else 76
    }

    private fun updateHudLayout() {
        if (!::hud.isInitialized) return
        val horizontal = dp(if (isTv) 36 else 16)
        hud.setPadding(horizontal + controlInsets.left, dp(if (isTv) 30 else 12) + controlInsets.top,
            horizontal + controlInsets.right, dp(if (isTv) 18 else 12) + controlInsets.bottom)
        liveDock?.let { row ->
            val visibleCount = (0 until row.childCount).count { row.getChildAt(it).visibility == View.VISIBLE }
            val width = dp(liveDockCellWidth(visibleCount))
            for (index in 0 until row.childCount) {
                val cell = row.getChildAt(index)
                val params = cell.layoutParams
                if (params.width != width) {
                    params.width = width
                    cell.layoutParams = params
                }
            }
        }
        touchPlaybackControls?.let { row ->
            for (index in 0 until row.childCount) {
                row.getChildAt(index).layoutParams = controlSize(if (index == 1) 100 else 76).apply {
                    if (index < row.childCount - 1) marginEnd = dp(8)
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateHudLayout()
        ViewCompat.requestApplyInsets(window.decorView)
        enterFullscreen()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterFullscreen()
    }

    private fun controlButton(icon: Int, label: String, action: () -> Unit) = AppCompatImageButton(this).apply {
        id = View.generateViewId()
        setImageResource(icon); contentDescription = label
        androidx.appcompat.widget.TooltipCompat.setTooltipText(this, label)
        scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(13), dp(13), dp(13), dp(13))
        imageTintList = ColorStateList.valueOf(Color.WHITE)
        isFocusable = true; isFocusableInTouchMode = isTv
        minimumWidth = dp(48); minimumHeight = dp(48)
        fun surface(focused: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            if (BuildConfig.CODE_ONLY_LOGIN) {
                setColor(if (focused) 0xFF17656D.toInt() else 0xCC102C36.toInt())
                setStroke(dp(if (focused) 2 else 1), if (focused) BlofyTvDesign.FocusStroke else 0x664C8390)
            } else {
                setColor(if (focused) 0xFF744AC2.toInt() else if (icon == R.drawable.player_pause) 0xFF4E317C.toInt() else 0xB31B1A20.toInt())
                setStroke(dp(1), if (focused) 0xFFE2D0FF.toInt() else 0x404D455A)
            }
        }
        background = surface(false)
        setOnFocusChangeListener { view, focused ->
            view.background = surface(focused)
            if (focused) {
                controlHint.text = view.contentDescription
                keepHudVisible()
            } else if (!isTv && controlHint.text == view.contentDescription) {
                controlHint.text = ""
            }
        }
        setOnClickListener { keepHudVisible(); action() }
    }

    private fun togglePlayPause() {
        if (session.player.isPlaying) {
            session.player.pause()
        } else {
            session.player.play()
        }
        updatePlayPauseLabel()
        showHudBriefly()
    }

    private fun updatePlayPauseLabel() {
        if (!::playPauseButton.isInitialized) return
        playPauseButton.setImageResource(if (session.player.isPlaying) R.drawable.player_pause else R.drawable.player_play)
        playPauseButton.contentDescription = if (session.player.isPlaying) {
            getString(R.string.player_pause)
        } else {
            getString(R.string.player_play)
        }
        androidx.appcompat.widget.TooltipCompat.setTooltipText(playPauseButton, playPauseButton.contentDescription)
        if (!isTv && ::controlHint.isInitialized && playPauseButton.hasFocus()) controlHint.text = playPauseButton.contentDescription
    }

    private fun seekBy(deltaMs: Long) {
        if (sessionReleased || session.player.currentMediaItem == null) return
        if (!session.player.isCurrentMediaItemSeekable) {
            controlHint.text = if (streamUiLanguage().startsWith("ar", ignoreCase = true))
                "هذا المصدر لا يدعم التقديم والتأخير"
            else "Seeking is unavailable for this source"
            return
        }
        val duration = session.player.duration.takeIf { it > 0L }
        val target = (session.player.currentPosition + deltaMs).coerceAtLeast(0L)
        session.player.seekTo(if (duration != null) target.coerceAtMost(duration) else target)
        controlHint.text = (if (deltaMs >= 0L) "+" else "") + (deltaMs / 1_000L).toString() + "s"
    }

    private fun updateProgressUi() {
        if (kind == KIND_LIVE || !::session.isInitialized) return
        checkpoint.sample(session.player.currentPosition, session.player.duration,
            session.player.playbackState == Player.STATE_READY || session.player.playbackState == Player.STATE_ENDED)
        val position = checkpoint.positionMs
        val duration = checkpoint.durationMs
        positionView?.text = formatDuration(position)
        durationView?.text = formatDuration(duration)
        if (!seeking) progressBar?.progress = if (duration > 0L) {
            ((position * 1000L / duration).coerceIn(0L, 1000L)).toInt()
        } else {
            0
        }
    }

    private fun formatDuration(ms: Long): String {
        val total = ms / 1000L
        val h = total / 3600L
        val m = (total % 3600L) / 60L
        val s = total % 60L
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!contentReady) return super.dispatchKeyEvent(event)
        val routed = RemoteKeyRouter.route(event)
        if (event.action != KeyEvent.ACTION_DOWN) {
            return super.dispatchKeyEvent(event)
        }
        if (routed.action == RemoteAction.OK && ::connectionNotice.isInitialized && connectionNotice.hasFocus()) {
            connectionNotice.performClick()
            return true
        }
        if (hud.visibility == View.VISIBLE && routed.action in HUD_NAVIGATION_ACTIONS) {
            keepHudVisible()
            if (routed.action != RemoteAction.OK &&
                routed.action != RemoteAction.LEFT && routed.action != RemoteAction.RIGHT) {
                recoverHudFocusForNavigation()
            }
        }

        return when (routed.action) {
            RemoteAction.BACK -> {
                if (hud.visibility == View.VISIBLE) {
                    hideHud()
                } else {
                    finish()
                }
                true
            }

            RemoteAction.PLAY_PAUSE -> {
                if (kind != KIND_LIVE) {
                    togglePlayPause()
                } else if (session.player.isPlaying) {
                    session.player.pause()
                } else {
                    session.player.play()
                }
                true
            }

            RemoteAction.FAST_FORWARD -> {
                if (kind != KIND_LIVE) {
                    val step = PlayerHudKeyPolicy.seekStepMs(event.repeatCount)
                    if (step > 0L) { seekBy(step); showHudBriefly() }
                }
                true
            }

            RemoteAction.REWIND -> {
                if (kind != KIND_LIVE) {
                    val step = PlayerHudKeyPolicy.seekStepMs(event.repeatCount)
                    if (step > 0L) { seekBy(-step); showHudBriefly() }
                }
                true
            }

            RemoteAction.RIGHT, RemoteAction.LEFT -> {
                if (kind != KIND_LIVE && PlayerHudKeyPolicy.horizontalAction(
                        hud.visibility == View.VISIBLE,
                        actionableFocusedHudControl() != null
                    ) == HudHorizontalAction.SEEK
                ) {
                    val step = PlayerHudKeyPolicy.seekStepMs(event.repeatCount)
                    if (step > 0L) {
                        seekBy(if (routed.action == RemoteAction.RIGHT) step else -step)
                        showHudBriefly()
                    }
                    true
                } else {
                    // When OK focuses controls, arrows navigate the real dock buttons.
                    super.dispatchKeyEvent(event)
                }
            }

            RemoteAction.CHANNEL_NEXT -> {
                when (kind) {
                    KIND_LIVE -> switchLive(1)
                    KIND_EPISODE -> playAdjacentEpisode(1)
                    else -> return super.dispatchKeyEvent(event)
                }
                true
            }

            RemoteAction.CHANNEL_PREVIOUS -> {
                when (kind) {
                    KIND_LIVE -> switchLive(-1)
                    KIND_EPISODE -> playAdjacentEpisode(-1)
                    else -> return super.dispatchKeyEvent(event)
                }
                true
            }

            RemoteAction.DIGIT -> {
                if (kind == KIND_LIVE && routed.digit != null) {
                    handleChannelDigit(routed.digit)
                    true
                } else {
                    super.dispatchKeyEvent(event)
                }
            }

            RemoteAction.OK -> {
                if (event.repeatCount > 0) return true
                val focusedControl = actionableFocusedHudControl()
                when (
                    PlayerHudKeyPolicy.okAction(
                        hud.visibility == View.VISIBLE,
                        focusedControl != null
                    )
                ) {
                    HudOkAction.SHOW_HUD -> showHud()
                    HudOkAction.HIDE_HUD -> hideHud()
                    HudOkAction.CLICK_FOCUSED_CONTROL -> {
                        keepHudVisible()
                        focusedControl?.performClick()
                    }
                }
                true
            }

            else -> super.dispatchKeyEvent(event)
        }
    }

    private fun playAdjacentEpisode(delta: Int, automatic: Boolean = false) {
        if (kind != KIND_EPISODE || providerId.isBlank() || seriesId.isBlank()) {
            autoNextTriggered = false
            return
        }
        episodeNavigationJob?.cancel()
        episodeNavigationJob = lifecycleScope.launch {
            val provider = dao.provider(providerId) ?: run {
                autoNextTriggered = false
                return@launch
            }
            val items = dao.episodes(providerId, seriesId)
                .first()
                .sortedWith(compareBy({ it.season }, { it.episode }))
            val currentIndex = items.indexOfFirst { it.key == currentContentKey }
            val target = items.getOrNull(currentIndex + delta)
            if (target == null) {
                autoNextTriggered = false
                if (!automatic) {
                    Toast.makeText(
                        this@PlayerActivity,
                        if (delta > 0) "هذه آخر حلقة" else "هذه أول حلقة",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                return@launch
            }

            transitionEpisode(automatic, ::saveResume, ::markCurrentCompleted) {
                checkpoint.reset()
                subtitlePolicy.reset()
                session.player.trackSelectionParameters = session.player.trackSelectionParameters.buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, defaultTextDisabled)
                    .apply {
                        if (BuildConfig.CODE_ONLY_LOGIN) {
                            setPreferredAudioLanguage(StreamAudioPreferences.preferred(this@PlayerActivity))
                        }
                    }.build()
                currentContentKey = target.key
                currentTitle = target.title
                currentSeason = target.season
                currentEpisode = target.episode
                updateTitle("S${target.season} E${target.episode} • ${target.title}")
                session.play(
                    url = ContentUrlResolver.episode(provider, target),
                    resumeMs = 0L,
                    fallbackUrl = ContentUrlResolver.directFallback(target), fallbackUrls = ContentUrlResolver.recoveryUrls(target)
                )
            }
            autoNextTriggered = false
            showHudBriefly()
        }
    }

    private fun markCurrentCompleted() {
        if (currentContentKey.isBlank()) return
        val completedContentKey = currentContentKey
        val completedProviderId = providerId
        val completedDuration = session.player.duration.coerceAtLeast(0L)
        if (completedDuration > 0L) (application as BlofyApp).resumeStateWriter.enqueue(
            ResumeWriteRequest(completedContentKey, completedProviderId, KIND_EPISODE, completedDuration, completedDuration)
        )
    }

    private fun handleChannelDigit(digit: Int) {
        channelOverlayGeneration++
        if (digitBuffer.length >= 4) digitBuffer = ""
        digitBuffer += digit.toString()
        channelNumberView.text = digitBuffer
        channelNumberView.visibility = View.VISIBLE
        val generation = ++digitGeneration

        channelNumberView.postDelayed({
            if (generation != digitGeneration || isFinishing) {
                return@postDelayed
            }
            val number = digitBuffer.toIntOrNull()
            digitBuffer = ""
            channelNumberView.visibility = View.GONE
            if (number != null && number > 0) playChannelNumber(number)
        }, 900L)
    }

    private fun playChannelNumber(number: Int) {
        if (providerId.isBlank()) return

        val cached = SmartZappingCache.byNumber(providerId, categoryId, number)
        val provider = liveProvider
        if (cached != null && provider != null) {
            playLiveStream(provider, cached)
            return
        }

        lifecycleScope.launch {
            val resolvedProvider = liveProvider ?: dao.provider(providerId) ?: return@launch
            liveProvider = resolvedProvider
            val target = zappingCoordinator.channelNumber(
                providerId = providerId,
                categoryId = categoryId,
                number = number
            )
            if (target == null) {
                Toast.makeText(
                    this@PlayerActivity,
                    "رقم القناة غير موجود في هذه الفئة",
                    Toast.LENGTH_SHORT
                ).show()
                return@launch
            }
            playLiveStream(resolvedProvider, target)
        }
    }

    /**
     * Public only to the live Window.Callback router: MENU or UP/DOWN opens
     * playback controls with audio focused, without interrupting video.
     * The separate OK channel browser remains available while HUD is hidden.
     */
    internal fun showLiveAudioControls(): Boolean {
        if (!contentReady || kind != KIND_LIVE || sessionReleased ||
            isFinishing || isDestroyed || !::hud.isInitialized || !::audioButton.isInitialized)
            return false
        showHud()
        (commentaryButton ?: audioButton).requestFocus()
        return true
    }

    internal fun focusCommentaryHud() {
        if (sessionReleased || isFinishing || isDestroyed || kind != KIND_LIVE) return
        showHud()
        (commentaryButton ?: audioButton).requestFocus()
    }

    private fun returnToLastLiveChannel() {
        if (sessionReleased || kind != KIND_LIVE) return
        val previous = RecentChannelStore.keys(this, providerId).firstOrNull { it != currentContentKey }
        if (previous == null) {
            Toast.makeText(this, if (streamUiLanguage() == "ar") "لا توجد قناة سابقة" else "No previous channel", Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            val provider = dao.provider(providerId) ?: return@launch
            val target = dao.stream(previous) ?: return@launch
            if (!sessionReleased && !isFinishing && target.kind == KIND_LIVE &&
                target.providerId == providerId) playLiveStream(provider, target)
        }
    }

    private fun updateLiveFormatInfo() {
        if (!BuildConfig.CODE_ONLY_LOGIN || sessionReleased ||
            !::session.isInitialized) return
        val format = session.player.videoFormat
        val parts = mutableListOf<String>()
        if (format != null) {
            if (format.width > 0 && format.height > 0) {
                parts += "${format.width} × ${format.height}"
            }
            if (format.frameRate > 0f && format.frameRate.isFinite()) {
                parts += String.format(Locale.US, "%.1f fps", format.frameRate)
            }
            when (format.colorInfo?.colorTransfer) {
                C.COLOR_TRANSFER_ST2084 -> parts += "HDR (PQ)"
                C.COLOR_TRANSFER_HLG -> parts += "HDR (HLG)"
            }
            val bitrate = format.averageBitrate.takeIf { it > 0 }
            if (bitrate != null) {
                val value = String.format(Locale.US, "%.1f Mbps", bitrate / 1_000_000.0)
                parts += if (streamUiLanguage() == "ar") "معدل المصدر: $value" else "Source bitrate: $value"
            }
        }
        liveFormatInfo?.text = parts.joinToString("  •  ")
        liveFormatInfo?.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE
        val active = arabicAudioSession?.takeIf { it.isAudible }?.currentLabel
        commentaryCaption?.text = active ?: if (streamUiLanguage() == "ar") "المعلقين" else "Commentary"
    }

    private fun applyMatchMode() {
        val row = liveDock ?: return
        optionalLiveCells.forEach { it.visibility = if (matchMode) View.GONE else View.VISIBLE }
        val buttons = (0 until row.childCount).mapNotNull { index ->
            (row.getChildAt(index) as? LinearLayout)?.takeIf { it.visibility == View.VISIBLE }?.getChildAt(0)
        }
        buttons.forEachIndexed { index, view ->
            view.nextFocusLeftId = buttons[PlayerHudKeyPolicy.wrappedHorizontalIndex(index, buttons.size, -1)].id
            view.nextFocusRightId = buttons[PlayerHudKeyPolicy.wrappedHorizontalIndex(index, buttons.size, 1)].id
        }
        updateHudLayout()
    }

    private fun showLiveChannelProtection() {
        if (sessionReleased || currentContentKey.isBlank()) return
        val key = currentContentKey
        val english = streamUiLanguage() != "ar"
        fun label(ar: String, en: String) = if (english) en else ar
        if (!tv.blofy.player.core.security.ParentalGate.hasPin(this)) {
            AlertDialog.Builder(this)
                .setTitle(label("حماية القناة", "Channel protection"))
                .setMessage(label("اضبط رمز الحماية أولًا من الإعدادات.", "Set a parental PIN in settings first."))
                .setPositiveButton(label("حسنًا", "OK"), null).show()
            return
        }
        lifecycleScope.launch {
            val item = dao.stream(key) ?: return@launch
            if (isFinishing || sessionReleased || key != currentContentKey || item.providerId != providerId) return@launch
            tv.blofy.player.core.security.ParentalGate.requirePin(this@PlayerActivity) {
                lifecycleScope.launch {
                    if (isFinishing || sessionReleased || key != currentContentKey) return@launch
                    val latest = dao.stream(key) ?: return@launch
                    if (latest.providerId != providerId) return@launch
                    dao.setLockedByIdentity(providerId, KIND_LIVE, latest.remoteId, !latest.locked)
                    Toast.makeText(this@PlayerActivity,
                        if (latest.locked) label("تم إلغاء قفل القناة", "Channel unlocked")
                        else label("تم قفل القناة للمشاهدة التالية", "Channel locked for next playback"),
                        Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showLiveMoreOptions() {
        val english = !streamUiLanguage().startsWith("ar", ignoreCase = true)
        fun label(ar: String, en: String) = if (english) en else ar
        val labels = arrayOf(
            label("معلومات البث", "Stream information"),
            label("إعادة الاتصال", "Reconnect"),
            if (matchMode) label("إلغاء وضع المباريات", "Disable match mode") else label("وضع المباريات", "Match mode"),
            label("دليل البرامج", "Guide"),
            label("المفضلة", "Favorites"),
            label("الترجمة", "Subtitles"),
            label("بحث عن قناة", "Find a channel"),
            label("حماية القناة برمز PIN", "Channel PIN protection")
        )
        AlertDialog.Builder(this).setTitle(label("المزيد", "More"))
            .setItems(labels) { _, which ->
                if (!sessionReleased && !isFinishing) when (which) {
                    0 -> showCurrentLiveDiagnostics()
                    1 -> retryPlayback()
                    2 -> {
                        matchMode = !matchMode
                        getSharedPreferences("blofy_display", MODE_PRIVATE).edit().putBoolean("match_mode", matchMode).apply()
                        applyMatchMode()
                        keepHudVisible()
                    }
                    3 -> showCurrentLiveEpg()
                    4 -> toggleFavorite()
                    5 -> showTrackDialog(C.TRACK_TYPE_TEXT)
                    6 -> (window.callback as? LiveHudActions)?.openSearchFromHud()
                    7 -> showLiveChannelProtection()
                }
            }.show()
    }

    /** Actions from the unified vertical live-channel panel. Only STREAM uses this entrypoint.
     * A single player remains attached to the same video surface throughout.
     */
    /**
     * Filtered/recent/favorite channel rows must resolve by stable provider
     * identity, never by their temporary filtered list position.
     * This reuses the same session and the existing content-access checks.
     */
    internal fun selectLiveChannelFromPanel(stream: StreamEntity): Boolean {
        if (!BuildConfig.CODE_ONLY_LOGIN || !contentReady || kind != KIND_LIVE ||
            sessionReleased || isFinishing || isDestroyed ||
            stream.kind != KIND_LIVE || stream.providerId != providerId || stream.locked)
            return false
        lifecycleScope.launch {
            val provider = dao.provider(providerId) ?: return@launch
            if (!sessionReleased && !isFinishing) playLiveStream(provider, stream)
        }
        return true
    }

    internal fun openLivePanelAction(action: LiveChannelPanelAction): Boolean {
        if (!BuildConfig.CODE_ONLY_LOGIN || !contentReady || kind != KIND_LIVE ||
            sessionReleased || isFinishing || isDestroyed) return false
        when (action) {
            LiveChannelPanelAction.BLOFY_AUDIO -> showArabicAudioMenu()
            LiveChannelPanelAction.AUDIO_TRACKS -> showTrackDialog(C.TRACK_TYPE_AUDIO)
            LiveChannelPanelAction.SUBTITLES -> showTrackDialog(C.TRACK_TYPE_TEXT)
            LiveChannelPanelAction.VIDEO_QUALITY -> showVideoQualityDialog()
            LiveChannelPanelAction.FAVORITE -> toggleFavorite()
            LiveChannelPanelAction.EPG -> showCurrentLiveEpg()
            LiveChannelPanelAction.STREAM_INFO -> showCurrentLiveDiagnostics()
            LiveChannelPanelAction.RECONNECT -> retryPlayback()
            LiveChannelPanelAction.MORE -> return false // expanded inside attached panel
        }
        return true
    }

    /** EPG is read from the authorized provider's existing on-device cache. */
    private fun showCurrentLiveEpg() {
        val id = currentStreamId
        if (id.isBlank() || providerId.isBlank()) return
        val english = !streamUiLanguage().startsWith("ar")
        lifecycleScope.launch {
            val entries = kotlinx.coroutines.withContext(Dispatchers.IO) {
                runCatching { dao.epg(providerId, id, System.currentTimeMillis()).first() }
                    .getOrDefault(emptyList())
            }
            if (id != currentStreamId || isFinishing || isDestroyed) return@launch
            val now = System.currentTimeMillis()
            val current = entries.firstOrNull { now in it.startMs until it.endMs }
            val next = entries.firstOrNull { it.startMs > now && it !== current }
            val message = listOfNotNull(
                current?.let { (if (english) "Now: " else "الآن: ") +
                    "${time(it.startMs)}–${time(it.endMs)}  ${it.title}" },
                next?.let { (if (english) "Next: " else "التالي: ") +
                    "${time(it.startMs)}–${time(it.endMs)}  ${it.title}" }
            ).joinToString("\n\n").ifBlank {
                if (english) "No schedule is available for this channel."
                else "لا تتوفر بيانات برامج لهذه القناة حاليًا."
            }
            AlertDialog.Builder(this@PlayerActivity)
                .setTitle(if (english) "Programme guide" else "دليل برامج القناة")
                .setMessage(message)
                .setPositiveButton(if (english) "Close" else "إغلاق", null)
                .show()
        }
    }

    /**
     * Truthful playback diagnostics. Network link bandwidth is a device
     * estimate, NOT measured stream throughput. Never display source URLs.
     */
    private fun showCurrentLiveDiagnostics() {
        if (sessionReleased) return
        val english = !streamUiLanguage().startsWith("ar")
        val player = session.player
        val video = player.videoFormat
        val audio = player.audioFormat
        val size = if (video != null && video.width > 0 && video.height > 0)
            "${video.width} × ${video.height}" else "—"
        val audioHealth = StreamAudioHealth.inspect(
            player.currentTracks, player.volume, known = player.playbackState == Player.STATE_READY
        )
        val state = when (player.playbackState) {
            Player.STATE_READY -> if (english) "Playing / ready" else "جاهز للتشغيل"
            Player.STATE_BUFFERING -> if (english) "Buffering" else "جارٍ التخزين المؤقت"
            Player.STATE_IDLE -> if (english) "Idle" else "غير نشط"
            else -> if (english) "Ended" else "انتهى التشغيل"
        }
        val linkEstimate = runCatching {
            connectivity.getNetworkCapabilities(connectivity.activeNetwork)
                ?.linkDownstreamBandwidthKbps?.takeIf { it > 0 }
        }.getOrNull()
        val device = tv.blofy.player.core.device.StreamDeviceCompatibility.current(this)
        val profile = if (device.lowMemory) (if (english) "Constrained memory" else "ذاكرة محدودة")
            else (if (english) "Standard" else "قياسي")
        val technical = if (english) "\nDevice profile: $profile • Android API ${device.sdk}\nBuffer target: ${device.playerTargetBufferBytes / (1024 * 1024)} MiB\nBuffer range: ${device.playerMinBufferMs / 1000}–${device.playerMaxBufferMs / 1000}s\nPrimary engine: Media3"
            else "\nملف الجهاز: $profile • Android API ${device.sdk}\nهدف ذاكرة التخزين: ${device.playerTargetBufferBytes / (1024 * 1024)} MiB\nنطاق البفر: ${device.playerMinBufferMs / 1000}–${device.playerMaxBufferMs / 1000} ثانية\nالمحرك الأساسي: Media3"
        val report = if (english) {
            "Playback: $state\nResolution: $size\nVideo: ${video?.sampleMimeType ?: "Unknown"}" +
                "\nAudio: ${audio?.sampleMimeType ?: "Unknown"}" +
                "\nAudio tracks: ${audioHealth.available} (supported ${audioHealth.supported})" +
                "\nBuffered: ${player.totalBufferedDuration / 1000}s" +
                "\nNetwork link estimate: ${linkEstimate?.let { "${it / 1000.0} Mbps" } ?: "Unknown"}" +
                "\nThis is not measured stream speed."
        } else {
            "حالة التشغيل: $state\nالدقة: $size\nترميز الصورة: ${video?.sampleMimeType ?: "غير معروف"}" +
                "\nترميز الصوت: ${audio?.sampleMimeType ?: "غير معروف"}" +
                "\nمسارات الصوت: ${audioHealth.available} (المدعومة ${audioHealth.supported})" +
                "\nالمخزن مؤقتًا: ${player.totalBufferedDuration / 1000} ثانية" +
                "\nسرعة ارتباط الشبكة التقديرية: ${linkEstimate?.let { "${it / 1000.0} ميجابت/ث" } ?: "غير معروفة"}" +
                "\nليست قياسًا لسرعة بث القناة."
        }
        AlertDialog.Builder(this)
            .setTitle(if (english) "Stream information" else "معلومات البث")
            .setMessage(report + technical)
            .setPositiveButton(if (english) "Close" else "إغلاق", null)
            .show()
    }

    internal fun liveControlsVisible(): Boolean =
        contentReady && ::hud.isInitialized && hud.visibility == View.VISIBLE

    internal fun dismissLiveAudioControls() {
        if (liveControlsVisible()) hideHud()
    }

    private fun showHud() {
        keepHudVisible()
        hud.visibility = View.VISIBLE
        hudOverlay.visibility = View.VISIBLE
        if (kind != KIND_LIVE) updateProgressUi()
        updateLiveFormatInfo()
        playPauseButton.requestFocus()
    }

    private fun hideHud() {
        hud.removeCallbacks(hideHudRunnable)
        hud.visibility = View.GONE
        hudOverlay.visibility = View.GONE
        playerView.requestFocus()
    }

    private fun keepHudVisible() {
        if (::hud.isInitialized) {
            hud.removeCallbacks(hideHudRunnable)
            if (BuildConfig.CODE_ONLY_LOGIN && kind == KIND_LIVE) {
                hud.postDelayed(hideHudRunnable, 7_000L)
            }
        }
    }

    private fun actionableFocusedHudControl(): View? {
        val focused = currentFocus ?: return null
        if (!focused.isShown || !focused.isEnabled || !focused.isClickable) {
            return null
        }
        var current: View? = focused
        while (current != null) {
            if (current === hud) return focused
            current = current.parent as? View
        }
        return null
    }

    private fun recoverHudFocusForNavigation() {
        if (!isTv || hud.visibility != View.VISIBLE || actionableFocusedHudControl() != null) return
        if (::playPauseButton.isInitialized) playPauseButton.requestFocus()
    }

    private fun updateTitle(title: String) {
        titleView.text = if (title.isBlank()) "BLOFY PLAYER" else ContentPresentation.title(title, kind)
    }

    private fun primeSmartZapping() {
        if (providerId.isBlank() || kind != KIND_LIVE) return
        zappingWarmJob?.cancel()
        zappingWarmJob = lifecycleScope.launch {
            val provider = dao.provider(providerId) ?: return@launch
            liveProvider = provider
            zappingCoordinator.warm(providerId, categoryId)
            showCachedChannelPosition(currentStreamId)
        }
    }

    private fun switchLive(delta: Int) {
        if (providerId.isBlank() || currentStreamId.isBlank() || delta == 0) return

        val cached = SmartZappingCache.adjacent(
            providerId = providerId,
            categoryId = categoryId,
            currentRemoteId = currentStreamId,
            delta = delta
        )
        val provider = liveProvider
        if (cached != null && provider != null) {
            playLiveStream(provider, cached)
            return
        }

        pendingZapDelta += delta
        zappingJob?.cancel()
        zappingJob = lifecycleScope.launch {
            delay(ZAP_COALESCE_MS)
            val resolvedProvider = liveProvider ?: dao.provider(providerId) ?: run {
                pendingZapDelta = 0
                return@launch
            }
            liveProvider = resolvedProvider
            zappingCoordinator.warm(providerId, categoryId)

            val requestedDelta = pendingZapDelta
            pendingZapDelta = 0
            if (requestedDelta == 0) return@launch
            val target = zappingCoordinator.adjacent(
                providerId = providerId,
                categoryId = categoryId,
                currentRemoteId = currentStreamId,
                delta = requestedDelta
            ) ?: return@launch

            if (target.remoteId != currentStreamId) {
                playLiveStream(resolvedProvider, target)
            }
        }
    }

    private fun playLiveStream(provider: ProviderEntity, stream: StreamEntity) {
        contentAccess.requireAccess(provider.id, stream.key) {
            if (!sessionReleased) playAuthorizedLiveStream(provider, stream)
        }
    }

    private fun playAuthorizedLiveStream(provider: ProviderEntity, stream: StreamEntity) {
        if (
            stream.remoteId == currentStreamId &&
            stream.key == currentContentKey &&
            session.player.currentMediaItem != null
        ) {
            showCachedChannelPosition(stream.remoteId)
            showHudBriefly()
            return
        }

        // A new channel must never inherit the previous channel's audio URL.
        arabicAudioSession?.stop()
        arabicAudioSession = null
        liveFormatInfo?.visibility = View.GONE
        commentaryCaption?.text = if (streamUiLanguage() == "ar") "المعلقين" else "Commentary"
        val profile = providerProfile(provider)
        liveProvider = provider
        currentStreamId = stream.remoteId
        currentContentKey = stream.key
        currentTitle = stream.name
        // Keep return-to-browser, channel position and favorites coherent
        // when the user selects a result outside the original TV category.
        intent.putExtra(EXTRA_STREAM_ID, stream.remoteId)
        intent.putExtra(EXTRA_CONTENT_KEY, stream.key)
        intent.putExtra(EXTRA_CATEGORY_ID, stream.categoryId)

        RecentChannelStore.record(this, provider.id, stream.key)
        updateTitle(stream.name)
        showCachedChannelPosition(stream.remoteId)
        session.play(
            url = ContentUrlResolver.live(provider, profile, stream),
            fallbackUrl = ContentUrlResolver.directFallback(stream), fallbackUrls = ContentUrlResolver.recoveryUrls(stream)
        )
        refreshFavoriteState()
        requestShortEpgRefresh(provider, stream)
        observeEpg()
        if (hud.visibility != View.VISIBLE && !BuildConfig.CODE_ONLY_LOGIN) showHudBriefly()
    }

    private fun showCachedChannelPosition(remoteId: String) {
        val position = SmartZappingCache.position(
            providerId = providerId,
            categoryId = categoryId,
            currentRemoteId = remoteId
        ) ?: return

        val generation = ++channelOverlayGeneration
        digitGeneration++
        digitBuffer = ""
        channelNumberView.text = "${position.number}"
        channelNumberView.visibility = View.VISIBLE
        channelNumberView.postDelayed({
            if (
                generation == channelOverlayGeneration &&
                digitBuffer.isEmpty() &&
                !isFinishing
            ) {
                channelNumberView.visibility = View.GONE
            }
        }, 1100L)
    }

    private fun refreshFavoriteState() {
        if (
            currentContentKey.isBlank() ||
            !::favoriteButton.isInitialized ||
            kind == KIND_EPISODE
        ) {
            return
        }
        lifecycleScope.launch {
            val item = dao.stream(currentContentKey)
            favoriteButton.contentDescription = if (item?.favorite == true) {
                "★ " + getString(R.string.player_favorite)
            } else {
                getString(R.string.player_favorite)
            }
        }
    }

    private fun toggleFavorite() {
        if (currentContentKey.isBlank() || kind == KIND_EPISODE) return
        lifecycleScope.launch {
            val item = dao.stream(currentContentKey) ?: return@launch
            dao.setFavorite(currentContentKey, !item.favorite)
            favoriteButton.contentDescription = if (!item.favorite) {
                "★ " + getString(R.string.player_favorite)
            } else {
                getString(R.string.player_favorite)
            }
        }
    }

    private fun requestShortEpgRefresh(
        provider: ProviderEntity? = null,
        stream: StreamEntity? = null
    ) {
        if (providerId.isBlank() || currentStreamId.isBlank()) return

        val expectedStreamId = stream?.remoteId ?: currentStreamId
        val expectedContentKey = stream?.key ?: currentContentKey
        epgRefreshJob?.cancel()
        epgRefreshJob = lifecycleScope.launch {
            delay(EPG_REFRESH_DEBOUNCE_MS)
            if (expectedStreamId != currentStreamId || isFinishing) return@launch

            val resolvedProvider = provider ?: dao.provider(providerId) ?: return@launch
            if (resolvedProvider.providerType.equals("m3u", true)) return@launch
            val resolvedStream = stream
                ?: dao.stream(expectedContentKey)
                ?: return@launch
            runCatching {
                PlaylistManager(XtreamClient.api, dao)
                    .syncShortEpg(resolvedProvider, resolvedStream.remoteId)
            }
        }
    }

    private fun observeEpg() {
        if (providerId.isBlank() || currentStreamId.isBlank()) return
        val observedStreamId = currentStreamId
        epgJob?.cancel()
        epgJob = lifecycleScope.launch {
            dao.epg(providerId, observedStreamId, System.currentTimeMillis())
                .collect { items ->
                    if (observedStreamId != currentStreamId) return@collect
                    val now = System.currentTimeMillis()
                    val current = items.firstOrNull {
                        now in it.startMs until it.endMs
                    } ?: items.firstOrNull()
                    val next = current?.let { currentItem ->
                        items.firstOrNull { it.startMs >= currentItem.endMs }
                    }

                    epgView.text = buildString {
                        if (current != null) {
                            append("الآن  ")
                                .append(time(current.startMs))
                                .append("–")
                                .append(time(current.endMs))
                                .append("   ")
                                .append(current.title)
                        } else {
                            append("لا تتوفر معلومات البرنامج")
                        }
                        if (next != null) {
                            append("\nالتالي  ")
                                .append(time(next.startMs))
                                .append("   ")
                                .append(next.title)
                        }
                    }
                }
        }
    }

    private fun time(ms: Long): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

    private fun showHudBriefly() {
        if (BuildConfig.CODE_ONLY_LOGIN && kind == KIND_LIVE) {
            if (!isTv || hud.visibility == View.VISIBLE) {
                hud.visibility = View.VISIBLE
                hudOverlay.visibility = View.VISIBLE
                updateLiveFormatInfo()
                keepHudVisible()
            }
            return
        }
        keepHudVisible()
        hud.visibility = View.VISIBLE
        hudOverlay.visibility = View.VISIBLE
        if (kind != KIND_LIVE) {
            updateProgressUi()
        }
        updatePlayPauseLabel()
        // A transient seek overlay must not steal focus from the video.
        // OK deliberately focuses the dock; focused buttons keep their focus.
        hud.postDelayed(
            hideHudRunnable,
            if (kind == KIND_LIVE) 2200L else 3200L
        )
    }

    @Suppress("DEPRECATION")
    private fun streamUiLanguage(): String {
        val config = resources.configuration
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && config.locales.size() > 0) {
            config.locales[0].language
        } else {
            config.locale.language
        }
    }

    private fun showStreamAudioDiagnostic() {
        if (!BuildConfig.CODE_ONLY_LOGIN || sessionReleased) return
        val language = streamUiLanguage()
        val isArabic = language.startsWith("ar", ignoreCase = true)
        val result = StreamAudioHealth.inspect(
            session.player.currentTracks,
            session.player.volume,
            known = session.player.playbackState == Player.STATE_READY
        )
        val stats = if (isArabic) {
            "\n\nالمسارات: ${result.available} · مدعومة: ${result.supported} · محددة: ${result.selected}" +
                "\nالترميز: ${result.selectedMimeType ?: "غير معروف"}"
        } else {
            "\n\nTracks: ${result.available} · Supported: ${result.supported} · Selected: ${result.selected}" +
                "\nCodec: ${result.selectedMimeType ?: "Unknown"}"
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (isArabic) "حالة صوت القناة" else "Channel audio status")
            .setMessage(result.explanationFor(language) + stats)
            .setPositiveButton(if (isArabic) "حسنًا" else "OK", null)
        if (result.canOfferAudioAutoSelection(
                session.player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO)
            )) {
            // Opt-in, supported-track recovery only. No stream restart or codec forcing.
            dialog.setNeutralButton(
                if (isArabic) "تجربة الصوت التلقائي" else "Try automatic audio"
            ) { _, _ ->
                if (!sessionReleased) {
                    StreamAudioPreferences.save(applicationContext, null)
                    session.player.trackSelectionParameters =
                        session.player.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                            .setPreferredAudioLanguage(null)
                            .build()
                    Toast.makeText(
                        this,
                        if (isArabic) "تمت إعادة اختيار الصوت تلقائيًا" else "Automatic audio selection restored",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        dialog.show()
    }

    private fun showTrackDialog(trackType: Int) {
        if (sessionReleased || isFinishing || isDestroyed) return
        val mediaItem = session.player.currentMediaItem
        val groups = session.player.currentTracks.groups.filter {
            it.type == trackType && it.length > 0
        }
        val entries = mutableListOf<TrackEntry>()
        groups.forEach { group ->
            for (index in 0 until group.length) {
                if (group.isTrackSupported(index)) {
                    entries += TrackEntry(
                        group,
                        index,
                        trackLabel(group.getTrackFormat(index), trackType)
                    )
                }
            }
        }

        val isText = trackType == C.TRACK_TYPE_TEXT
        val isAudio = trackType == C.TRACK_TYPE_AUDIO
        val englishStreamUi = BuildConfig.CODE_ONLY_LOGIN && !streamUiLanguage().startsWith("ar", ignoreCase = true)
        val allowArabicSidecar = isAudio && ownsBlofyAudio() && kind == KIND_LIVE
        val labels = buildList {
            if (isText && entries.isNotEmpty()) add(if (englishStreamUi) "Subtitles off" else "إيقاف الترجمة")
            if (isAudio && entries.isNotEmpty()) add(if (englishStreamUi) "Automatic audio" else "الصوت التلقائي")
            addAll(entries.map { it.label })
        }
        if (labels.isEmpty()) {
            val dialog = AlertDialog.Builder(this)
                .setMessage(
                    if (isText) {
                        if (englishStreamUi) "No supported source subtitles detected yet" else "لم تظهر مسارات ترجمة مدعومة من المصدر حتى الآن"
                    } else if (BuildConfig.CODE_ONLY_LOGIN) {
                        if (englishStreamUi) "No additional audio available"
                        else "لا توجد أصوات إضافية متاحة"
                    } else {
                        "لا توجد مسارات صوت إضافية"
                    }
                )
                .setPositiveButton(if (englishStreamUi) "OK" else "حسنًا", null)
            if (isText) {
                dialog.setNeutralButton(if (englishStreamUi) "Check again" else "إعادة الفحص") { _, _ ->
                    if (!sessionReleased && session.player.currentMediaItem == mediaItem) showTrackDialog(trackType)
                }
            }
            // A channel with zero supported embedded audio still permits
            // curated Arabic sidecar audio from the BLOFY server.
            if (allowArabicSidecar) {
                dialog.setNegativeButton(if (englishStreamUi) "BLOFY Arabic audio" else "صوتيات BLOFY العربية") { _, _ ->
                    showArabicAudioMenu()
                }
            }
             dialog.show()
            return
        }

        AlertDialog.Builder(this)
            .setTitle(
                if (isText) {
                    if (englishStreamUi) "Subtitles" else "الترجمة"
                } else {
                    if (englishStreamUi) "Audio track" else "المسار الصوتي"
                }
            )
            .setItems(labels.toTypedArray()) { dialog, which ->
                if (sessionReleased || isFinishing || isDestroyed || session.player.currentMediaItem != mediaItem) {
                    dialog.dismiss()
                    return@setItems
                }
                val choice = AudioTrackChoicePolicy.choice(isAudio, isText, which, entries.size)
                if (choice == AudioTrackChoicePolicy.Choice.TRACK) {
                    val index = AudioTrackChoicePolicy.trackIndex(isAudio, isText, which, entries.size) ?: return@setItems
                    val selected = entries[index]
                    val stillAvailable = session.player.currentTracks.groups.any { group ->
                        group.type == trackType && group.mediaTrackGroup == selected.group.mediaTrackGroup &&
                            selected.index in 0 until group.length && group.isTrackSupported(selected.index)
                    }
                    if (!stillAvailable) {
                        dialog.dismiss()
                        showTrackDialog(trackType)
                        return@setItems
                    }
                }
                if (isText) subtitlePolicy.manual = true
                // Selecting embedded/original audio deactivates Arabic sidecar.
                if (isAudio) {
                    arabicAudioSession?.stop()
                    arabicAudioSession = null
                }
                when (choice) {
                    AudioTrackChoicePolicy.Choice.OFF -> {
                        session.player.trackSelectionParameters = session.player.trackSelectionParameters
                            .buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                    }
                    AudioTrackChoicePolicy.Choice.AUTO -> {
                        if (BuildConfig.CODE_ONLY_LOGIN && isAudio) {
                            StreamAudioPreferences.save(applicationContext, null)
                        }
                        // Restore Media3's supported-track auto selection. Do not
                        // restart the video, clear other track choices, or force
                        // unsupported AC3/EAC3/DTS on Android 9 devices.
                        session.player.trackSelectionParameters = session.player.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                            .setPreferredAudioLanguage(null)
                            .build()
                    }
                    AudioTrackChoicePolicy.Choice.TRACK -> {
                        val index = AudioTrackChoicePolicy.trackIndex(isAudio, isText, which, entries.size)
                            ?: return@setItems
                        val entry = entries[index]
                        if (BuildConfig.CODE_ONLY_LOGIN && isAudio) {
                            StreamAudioPreferences.save(
                                applicationContext, entry.group.getTrackFormat(entry.index).language)
                        }
                        val override = TrackSelectionOverride(entry.group.mediaTrackGroup, listOf(entry.index))
                        session.player.trackSelectionParameters = session.player.trackSelectionParameters
                            .buildUpon().setTrackTypeDisabled(trackType, false)
                            .setOverrideForType(override).build()
                    }
                    null -> Unit
                }
                dialog.dismiss()
            }
            .apply {
                 if (allowArabicSidecar) {
                    setNegativeButton(if (englishStreamUi) "BLOFY Arabic audio" else "صوتيات BLOFY العربية") { _, _ ->
                        showArabicAudioMenu()
                    }
                }
            }
            .show()
    }


    /** Arabic audio stays INSIDE the existing BLOFY STREAM player, with
     * no customer file import, Xtream host entry or separate admin page.
     * The server returns safe names and first-party media IDs only.
     */
    private fun ownsBlofyAudio(): Boolean = BuildConfig.CODE_ONLY_LOGIN &&
        providerId == tv.blofy.player.core.identity.StreamCodeSession.providerId

    private fun showArabicAudioMenu(chooseAnother: Boolean = false) {
        if (!ownsBlofyAudio() || kind != KIND_LIVE || sessionReleased ||
            currentStreamId.isBlank()) return
        val english = !streamUiLanguage().startsWith("ar", ignoreCase = true)
        if (arabicAudioSession?.isActive == true && !chooseAnother) {
            showArabicAudioControls()
            return
        }
        val channel = currentStreamId
        Toast.makeText(this,
            if (english) "Loading Arabic commentary..." else "جاري تحميل الصوتيات العربية...",
            Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val result = StreamArabicAudioCatalog.lookup(applicationContext, channel)
            if (sessionReleased || isFinishing || currentStreamId != channel) return@launch
            if (result.tracks.isEmpty()) {
                val message = when (result.failure) {
                    StreamArabicAudioCatalog.Failure.NO_ENDPOINT ->
                        if (english) "BLOFY's Arabic audio service has not been connected to this server (HTTP 404). The app and original channel audio are working; this requires a server-side audio catalog and a protected media route."
                        else "خدمة صوتيات BLOFY ما انربطت بالسيرفر بعد (404). التطبيق وصوت القناة الأصلي شغالين، لكن نحتاج تشغيل قائمة الصوتيات ومسار تشغيلها الآمن على السيرفر."
                    StreamArabicAudioCatalog.Failure.NOT_ACTIVATED,
                    StreamArabicAudioCatalog.Failure.UNAUTHORIZED ->
                        if (english) "This device's BLOFY STREAM session cannot access Arabic audio. Verify the activation code."
                        else "جلسة تفعيل BLOFY STREAM على هذا الجهاز غير مخوّلة للصوتيات. تحقق من التفعيل."
                    StreamArabicAudioCatalog.Failure.RATE_LIMITED ->
                        if (english) "Too many audio requests. Try again later."
                        else "طلبات الصوتيات كثيرة حاليًا. حاول مرة ثانية."
                    StreamArabicAudioCatalog.Failure.SERVICE,
                    StreamArabicAudioCatalog.Failure.NETWORK ->
                        if (english) "Cannot reach the Arabic audio service. The original channel audio remains available."
                        else "تعذر الوصول إلى سيرفر الصوتيات. صوت القناة الأصلي ما زال متاحًا."
                    else ->
                        if (english) "No Arabic commentary sources are configured for this channel. Original channel audio is unchanged."
                        else "لا توجد صوتيات عربية مربوطة بهذه القناة. صوت القناة الأصلي ما تغيّر."
                }
                AlertDialog.Builder(this@PlayerActivity)
                    .setTitle(if (english) "BLOFY Arabic audio" else "صوتيات BLOFY العربية")
                    .setMessage(message)
                    .setPositiveButton(if (english) "OK" else "حسنًا", null)
                    .show()
                return@launch
            }
            showArabicAudioGroups(result.tracks, english)
        }
    }

    /**
     * Single-click LIVE sidebar API. Anis tracks appear as direct buttons,
     * not nested file/group dialogs. The selected channel's main player
     * stays attached, and the sidecar uses the protected existing session.
     */
    internal suspend fun inlineArabicAudioTracks(): StreamArabicAudioCatalog.Lookup? {
        if (!ownsBlofyAudio() || kind != KIND_LIVE || sessionReleased ||
            isFinishing || currentStreamId.isBlank()) return null
        val channel = currentStreamId
        val response = StreamArabicAudioCatalog.lookup(applicationContext, channel)
        return if (!sessionReleased && !isFinishing && channel == currentStreamId)
            response else null
    }

    /** Display PLAYING only once the sidecar decoder actually emits audio. */
    internal fun currentInlineArabicTrackId(): String? =
        arabicAudioSession?.takeIf { it.isAudible }?.currentTrackId

    /** A previously successful local choice, not a live server-health claim. */
    internal fun lastConfirmedInlineArabicTrackId(): String? =
        StreamAudioPreferenceStore.read(this, currentStreamId)?.trackId

    internal fun returnInlineOriginalAudio() {
        if (kind != KIND_LIVE || sessionReleased) return
        arabicAudioSession?.stop()
        arabicAudioSession = null
        updateLiveFormatInfo()
    }

    internal fun inlineArabicDelaySeconds(): Int = inlineArabicDelayMillis() / 1000

    internal fun inlineArabicDelayMillis(): Int =
        arabicAudioSession?.takeIf { it.isActive }?.delayMillis ?: 0

    /** Inline remote-control sync keys: no second file/folder/dialog. */
    internal fun adjustInlineArabicSync(delta: Int): Int =
        adjustInlineArabicSyncMillis((delta.toLong() * 1000L).coerceIn(-30000L, 30000L).toInt()) / 1000

    internal fun adjustInlineArabicSyncMillis(delta: Int): Int {
        val controller = arabicAudioSession?.takeIf { it.isActive } ?: return 0
        if (delta == 0) controller.resetDelay()
        else controller.adjustDelayMillis(delta)
        controller.currentTrackId?.let { id ->
            StreamAudioPreferenceStore.saveMillis(this, currentStreamId, id, controller.delayMillis)
        }
        return controller.delayMillis
    }

    internal fun playInlineArabicAudio(
        choice: StreamArabicAudioCatalog.Track,
        onPlaybackState: (Boolean) -> Unit
    ): Boolean {
        if (!ownsBlofyAudio() || kind != KIND_LIVE || sessionReleased ||
            isFinishing || isDestroyed ||
            !StreamArabicAudioCatalog.trustedAudioUrl(choice.playbackUrl)) return false
        activateArabicTrack(choice,
            english = !streamUiLanguage().startsWith("ar", ignoreCase = true),
            showControls = false,
            onPlaybackState = onPlaybackState)
        return true
    }

    private fun showArabicAudioGroups(
        tracks: List<StreamArabicAudioCatalog.Track>, english: Boolean
    ) {
        if (sessionReleased || kind != KIND_LIVE || tracks.isEmpty()) return
        val grouped = tracks.groupBy { StreamArabicAudioCatalog.groupName(it, english) }
        val groups = grouped.keys.toList()
        val saved = StreamAudioPreferenceStore.read(this, currentStreamId)
        val lastChoice = tracks.firstOrNull { it.id == saved?.trackId }
        val resumeLabel = lastChoice?.let { track ->
            if (english) "Last used: " + track.label
            else "آخر صوتية: " + track.label
        }
        val labels = listOf(
            if (english) "Original channel audio" else "الصوت الأصلي للقناة"
        ) + listOfNotNull(resumeLabel) +
            groups.map { group -> group + " (" + (grouped[group]?.size ?: 0) + ")" }
        AlertDialog.Builder(this)
            .setTitle(if (english) "BLOFY audio library" else "مكتبة الصوتيات • BLOFY")
            .setItems(labels.toTypedArray()) { _, index ->
                if (index == 0) {
                    arabicAudioSession?.stop()
                    arabicAudioSession = null
                } else if (lastChoice != null && index == 1) {
                    activateArabicTrack(lastChoice, english)
                } else {
                    val selectedGroup = groups.getOrNull(index - 1 -
                        if (lastChoice != null) 1 else 0) ?: return@setItems
                    showArabicTracks(grouped[selectedGroup].orEmpty(), selectedGroup, english)
                }
            }
            .setNegativeButton(if (english) "Cancel" else "إلغاء", null)
            .show()
    }

    private fun showArabicTracks(
        tracks: List<StreamArabicAudioCatalog.Track>,
        title: String, english: Boolean
    ) {
        if (sessionReleased || kind != KIND_LIVE || tracks.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(tracks.map { it.label }.toTypedArray()) { _, index ->
                tracks.getOrNull(index)?.let { activateArabicTrack(it, english) }
            }
            .setNeutralButton(if (english) "Back to groups" else "رجوع للأقسام") { _, _ ->
                showArabicAudioMenu(chooseAnother = true)
            }
            .setNegativeButton(if (english) "Cancel" else "إلغاء", null)
            .show()
    }

    private fun activateArabicTrack(
        choice: StreamArabicAudioCatalog.Track, english: Boolean,
        showControls: Boolean = true,
        onPlaybackState: ((Boolean) -> Unit)? = null
    ) {
        if (!ownsBlofyAudio() || sessionReleased || kind != KIND_LIVE ||
            !StreamArabicAudioCatalog.trustedAudioUrl(choice.playbackUrl)) return
        val controller = StreamArabicAudioSession(
            this, session.player, profileFromIntent(),
            onFailure = { reason ->
                if (!isFinishing && !sessionReleased) {
                    val reasonText = when (reason) {
                        StreamArabicAudioSession.FailureReason.UNSUPPORTED_FORMAT ->
                            if (english) "This audio is not available. Try another."
                            else "هذا الصوت غير متاح الآن. جرّب معلقًا آخر."
                        StreamArabicAudioSession.FailureReason.SOURCE_UNAVAILABLE ->
                            if (english) "Commentary is unavailable right now."
                            else "التعليق غير متاح حاليًا."
                        StreamArabicAudioSession.FailureReason.ACCESS_DENIED ->
                            if (english) "This audio is not available right now."
                            else "هذا الصوت غير متاح الآن."
                        StreamArabicAudioSession.FailureReason.BUSY ->
                            if (english) "Please wait a moment and try again."
                            else "انتظر قليلًا ثم جرّب مجددًا."
                        StreamArabicAudioSession.FailureReason.TIMEOUT ->
                            if (english) "Commentary did not start in time."
                            else "انتهت مهلة تشغيل التعليق العربي."
                        StreamArabicAudioSession.FailureReason.ENDED ->
                            if (english) "This commentary broadcast has ended."
                            else "انتهى بث المعلق."
                        StreamArabicAudioSession.FailureReason.NETWORK ->
                            if (english) "Could not connect to this commentary source."
                            else "تعذر الاتصال بمصدر التعليق."
                    }
                    Toast.makeText(this, reasonText +
                        if (english) " Original audio restored." else " رجع صوت القناة الأصلي.",
                        Toast.LENGTH_LONG
                    ).show()
                    updateLiveFormatInfo()
                    onPlaybackState?.invoke(false)
                }
            },
            onStarted = {
                if (!isFinishing && !sessionReleased) {
                    // A mere click/loading state is not proof of playable audio.
                    // Store a preferred voice only after companion playback starts.
                    arabicAudioSession?.takeIf { it.currentTrackId == choice.id }?.let {
                        StreamAudioPreferenceStore.saveMillis(this, currentStreamId,
                            choice.id, it.delayMillis)
                    }
                    updateLiveFormatInfo()
                    onPlaybackState?.invoke(true)
                }
            }
        )
        val saved = StreamAudioPreferenceStore.read(this, currentStreamId)
        val preferred = if (saved?.trackId == choice.id)
            choice.copy(initialDelaySeconds = saved.delaySeconds) else choice
        arabicAudioSession?.stop()
        arabicAudioSession = controller
        controller.start(preferred, saved?.takeIf { it.trackId == choice.id }?.delayMillis)
        if (showControls) showArabicAudioControls()
    }

    private fun showArabicAudioControls() {
        val controller = arabicAudioSession?.takeIf { it.isActive } ?: return
        val english = !streamUiLanguage().startsWith("ar", ignoreCase = true)
        val label = TextView(this).apply {
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(18), dp(12), dp(18))
        }
        fun refresh() {
            label.text = (controller.currentLabel ?: "") + "\n" +
                if (english) "Audio delay: +${String.format(Locale.US, "%.1f", controller.delayMillis / 1000.0)}s (0–30s)"
                else "تأخير الصوت: +${String.format(Locale.US, "%.1f", controller.delayMillis / 1000.0)} ثانية (0–30)"
        }
        refresh()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun addAction(title: String, change: () -> Unit) {
            row.addView(android.widget.Button(this).apply {
                text = title
                isAllCaps = false
                setOnClickListener {
                    change()
                    controller.currentTrackId?.let { id ->
                        StreamAudioPreferenceStore.saveMillis(this@PlayerActivity,
                            currentStreamId, id, controller.delayMillis)
                    }
                    refresh()
                }
            }, LinearLayout.LayoutParams(0, dp(54), 1f))
        }
        addAction(if (english) "Advance −0.5s" else "تقديم −0.5ث") {
            controller.adjustDelayMillis(-500)
        }
        addAction(if (english) "Delay +0.5s" else "تأخير +0.5ث") {
            controller.adjustDelayMillis(500)
        }
        addAction(if (english) "Reset" else "تصفير") {
            controller.resetDelay()
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            addView(label)
            addView(row)
        }
        AlertDialog.Builder(this)
            .setTitle(if (english) "Arabic audio sync" else "مزامنة الصوت العربي")
            .setView(body)
            .setNegativeButton(if (english) "Change voice" else "تغيير الصوتية") { _, _ ->
                showArabicAudioMenu(chooseAnother = true)
            }
            .setNeutralButton(if (english) "Original audio" else "الصوت الأصلي") { _, _ ->
                arabicAudioSession?.stop()
                arabicAudioSession = null
            }
            .setPositiveButton(if (english) "Done" else "تم", null)
            .show()
    }

    private fun showVideoQualityDialog() {
        val entries = mutableListOf<TrackEntry>()
        session.player.currentTracks.groups
            .filter { it.type == C.TRACK_TYPE_VIDEO && it.length > 0 }
            .forEach { group ->
                for (index in 0 until group.length) {
                    if (group.isTrackSupported(index)) {
                        entries += TrackEntry(
                            group,
                            index,
                            videoLabel(group.getTrackFormat(index))
                        )
                    }
                }
            }

        if (entries.isEmpty()) {
            AlertDialog.Builder(this)
                .setMessage("لا توجد جودات فيديو متعددة")
                .setPositiveButton("حسنًا", null)
                .show()
            return
        }

        val labels = listOf("تلقائي (Auto)") + entries.map { it.label }
        AlertDialog.Builder(this)
            .setTitle("الجودة")
            .setItems(labels.toTypedArray()) { dialog, which ->
                val builder = session.player.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                if (which == 0) {
                    builder.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                } else {
                    val entry = entries[which - 1]
                    builder.setOverrideForType(
                        TrackSelectionOverride(
                            entry.group.mediaTrackGroup,
                            listOf(entry.index)
                        )
                    )
                }
                session.player.trackSelectionParameters = builder.build()
                dialog.dismiss()
            }
            .show()
    }

    private fun videoLabel(format: Format): String {
        val resolution = when {
            format.height >= 2160 -> "4K"
            format.height >= 1440 -> "1440p"
            format.height >= 1080 -> "1080p"
            format.height >= 720 -> "720p"
            format.height > 0 -> "${format.height}p"
            else -> "VIDEO"
        }
        val fps = if (format.frameRate > 0) {
            "${format.frameRate.toInt()}fps"
        } else {
            null
        }
        val bitrate = if (format.bitrate > 0) {
            "${format.bitrate / 1_000_000.0}Mbps"
        } else {
            null
        }
        return listOfNotNull(
            resolution,
            fps,
            bitrate,
            format.codecs
        ).joinToString(" • ")
    }

    private fun trackLabel(format: Format, type: Int): String {
        val language = format.language?.uppercase()
            ?: if (type == C.TRACK_TYPE_AUDIO) "AUDIO" else "SUB"
        val label = format.label?.takeIf { it.isNotBlank() }
        val codec = format.codecs?.takeIf { it.isNotBlank() }
        return listOfNotNull(label, language, codec)
            .distinct()
            .joinToString(" • ")
    }

    override fun onStart() {
        super.onStart()
        if (Build.VERSION.SDK_INT > 23) restorePlaybackSession()
    }

    override fun onResume() {
        if (Build.VERSION.SDK_INT <= 23) restorePlaybackSession()
        super.onResume()
        if (!networkRegistered) {
            runCatching { connectivity.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), networkCallback) }
                .onSuccess { networkRegistered = true }
        }
        enterFullscreen()
        if (::hud.isInitialized && !sessionReleased && kind != KIND_LIVE) {
            hud.removeCallbacks(progressRunnable)
            hud.post(progressRunnable)
        }
    }

    override fun onPause() {
        saveResume()
        // Back/finish must close before Android destroys the video surface. On API 23,
        // paused activities cannot retain scarce decoder resources either.
        if (isFinishing || Build.VERSION.SDK_INT <= 23) releasePlaybackSession()
        super.onPause()
    }

    override fun onStop() {
        if (networkRegistered) { runCatching { connectivity.unregisterNetworkCallback(networkCallback) }; networkRegistered = false }
        releasePlaybackSession()
        super.onStop()
    }

    override fun onDestroy() {
        digitGeneration++
        channelOverlayGeneration++
        epgJob?.cancel()
        epgRefreshJob?.cancel()
        zappingWarmJob?.cancel()
        zappingJob?.cancel()
        if (::hud.isInitialized) {
            hud.removeCallbacks(hideHudRunnable)
            hud.removeCallbacks(progressRunnable)
        }
        releasePlaybackSession()
        super.onDestroy()
    }

    private fun saveResume() {
        if (
            kind == KIND_LIVE ||
            currentContentKey.isBlank() ||
            providerId.isBlank() ||
            !::session.isInitialized || sessionReleased
        ) {
            return
        }
        if (!checkpoint.sample(session.player.currentPosition, session.player.duration,
                session.player.playbackState == Player.STATE_READY || session.player.playbackState == Player.STATE_ENDED)) return
        val position = checkpoint.positionMs
        val duration = checkpoint.durationMs
        persistResume(
            ResumeWriteRequest(
                contentKey = currentContentKey,
                providerId = providerId,
                kind = kind,
                positionMs = position,
                durationMs = duration
            )
        )
    }

    internal open fun persistResume(request: ResumeWriteRequest) {
        (application as BlofyApp).resumeStateWriter.enqueue(request)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (!contentReady) { super.onSaveInstanceState(outState); return }
        saveResume()
        val state = if (::session.isInitialized && !sessionReleased) session.resumeState() else suspendedPlayback
        if (state != null) {
            outState.putLong(EXTRA_RESUME_MS, maxOf(state.positionMs, if (state.positionMs <= 0L) checkpoint.positionMs else 0L))
            outState.putBoolean("play_when_ready", state.playWhenReady)
            outState.putBundle("track_parameters", state.trackSelectionParameters.toBundle())
        }
        outState.putBoolean("subtitle_manual", subtitlePolicy.manual)
        outState.putBoolean("subtitle_auto_disabled", subtitlePolicy.disabledAutomatically)
        outState.putString(EXTRA_CONTENT_KEY, currentContentKey)
        outState.putString(EXTRA_STREAM_ID, currentStreamId)
        outState.putString(EXTRA_TITLE, currentTitle)
        outState.putInt(EXTRA_SEASON, currentSeason)
        outState.putInt(EXTRA_EPISODE, currentEpisode)
        super.onSaveInstanceState(outState)
    }

    private fun online(): Boolean = PlayerNetworkPolicy.canAttempt(
        connectivity.getNetworkCapabilities(connectivity.activeNetwork)
    )

    private fun showConnectionNotice(message: String) {
        if (!::connectionNotice.isInitialized || isFinishing || sessionReleased) return
        connectionNotice.text = message
        connectionNotice.visibility = View.VISIBLE
        if (isTv && session.player.playerError != null) connectionNotice.requestFocus()
    }

    private fun launchVlcCompatibilityFallback(failedUrl: String) {
        if (vlcFallbackLaunched || isFinishing || failedUrl.isBlank() || sessionReleased) return
        vlcFallbackLaunched = true
        val resume = maxOf(
            checkpoint.positionMs,
            runCatching { session.player.currentPosition }.getOrDefault(0L).coerceAtLeast(0L)
        )
        // PlayerReturnNavigationLifecycle must not synthesize an extra details destination while
        // we replace this failed Media3 fullscreen Activity with the internal compatibility player.
        intent.putExtra(PlayerReturnNavigationLifecycle.EXTRA_RETURN_ALREADY_ROUTED, true)
        releasePlaybackSession()
        startActivity(Intent(this, VlcFallbackActivity::class.java).apply {
            putExtra(EXTRA_URL, failedUrl)
            putExtra(EXTRA_CONTENT_KEY, currentContentKey)
            putExtra(EXTRA_PROVIDER_ID, providerId)
            putExtra(EXTRA_KIND, kind)
            putExtra(EXTRA_TITLE, currentTitle)
            putExtra(EXTRA_RESUME_MS, resume)
            putExtra(EXTRA_SERIES_ID, seriesId)
            putExtra(EXTRA_SEASON, currentSeason)
            putExtra(EXTRA_EPISODE, currentEpisode)
        })
        finish()
    }

    private fun retryPlayback() {
        if (sessionReleased) return
        if (!online()) {
            if (disconnectedAtElapsedMs == 0L)
                disconnectedAtElapsedMs = android.os.SystemClock.elapsedRealtime()
            pendingNetworkRecovery = true
            showConnectionNotice(getString(R.string.player_offline))
            return
        }
        saveResume()
        val playWhenReady = session.player.playWhenReady
        session.retrySameUrl()
        if (kind != KIND_LIVE && checkpoint.positionMs > 0L) session.player.seekTo(checkpoint.positionMs)
        session.player.playWhenReady = playWhenReady
        showConnectionNotice(getString(R.string.player_reconnecting))
    }

    private fun profileFromIntent() = ProviderProfile(
        providerKey = providerId.ifBlank { "default" },
        liveFormat = if (
            intent.getStringExtra(EXTRA_LIVE_FORMAT) == "m3u8"
        ) {
            LiveFormat.HLS
        } else {
            LiveFormat.TS
        },
        transport = if (
            intent.getStringExtra(EXTRA_PREFERRED_TRANSPORT)
                .equals("http", true)
        ) {
            TransportPreference.HTTP_FIRST
        } else {
            TransportPreference.CRONET_FIRST
        },
        player = if (
            intent.getStringExtra(EXTRA_PREFERRED_ENGINE)
                .equals("vlc", true)
        ) {
            PlayerPreference.VLC
        } else {
            PlayerPreference.MEDIA3
        },
        allowCrossProtocolRedirects = intent.getBooleanExtra(
            EXTRA_ALLOW_CROSS_PROTOCOL_REDIRECTS,
            true
        ),
        providerKind = ProviderKind.from(
            intent.getStringExtra(EXTRA_PROVIDER_TYPE)
        )
    )

    private fun providerProfile(provider: ProviderEntity) = ProviderProfile(
        providerKey = provider.id,
        liveFormat = if (provider.liveFormat.equals("m3u8", true)) {
            LiveFormat.HLS
        } else {
            LiveFormat.TS
        },
        transport = if (
            provider.preferredTransport.equals("http", true)
        ) {
            TransportPreference.HTTP_FIRST
        } else {
            TransportPreference.CRONET_FIRST
        },
        player = if (provider.preferredEngine.equals("vlc", true)) {
            PlayerPreference.VLC
        } else {
            PlayerPreference.MEDIA3
        },
        allowCrossProtocolRedirects = provider.allowCrossProtocolRedirects,
        providerKind = ProviderKind.from(provider.providerType)
    )

    private data class TrackEntry(
        val group: Tracks.Group,
        val index: Int,
        val label: String
    )

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_CONTENT_KEY = "content_key"
        const val EXTRA_PROVIDER_ID = "provider_id"
        const val EXTRA_KIND = "kind"
        const val EXTRA_LIVE_FORMAT = "live_format"
        const val EXTRA_PROVIDER_TYPE = "provider_type"
        const val EXTRA_PREFERRED_TRANSPORT = "preferred_transport"
        const val EXTRA_PREFERRED_ENGINE = "preferred_engine"
        const val EXTRA_ALLOW_CROSS_PROTOCOL_REDIRECTS =
            "allow_cross_protocol_redirects"
        const val EXTRA_FALLBACK_URL = "fallback_url"
        const val EXTRA_FALLBACK_URLS = "fallback_urls"
        const val EXTRA_RESUME_MS = "resume_ms"
        const val EXTRA_STREAM_ID = "stream_id"
        const val EXTRA_CATEGORY_ID = "category_id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_SERIES_ID = "series_id"
        const val EXTRA_SEASON = "season"
        const val EXTRA_EPISODE = "episode"

        private const val KIND_LIVE = "live"
        private const val KIND_EPISODE = "episode"
        private const val EPG_REFRESH_DEBOUNCE_MS = 650L
        private const val ZAP_COALESCE_MS = 45L

        private val PURPLE = Color.rgb(111, 54, 218)
        private val PURPLE_SOFT = Color.rgb(196, 157, 255)
        private val HUD_NAVIGATION_ACTIONS = setOf(
            RemoteAction.OK,
            RemoteAction.UP,
            RemoteAction.DOWN,
            RemoteAction.LEFT,
            RemoteAction.RIGHT
        )
    }
}
