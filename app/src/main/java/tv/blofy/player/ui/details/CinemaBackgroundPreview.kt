package tv.blofy.player.ui.details

import android.os.Handler
import android.os.Looper
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import tv.blofy.player.BuildConfig
import tv.blofy.player.R
import tv.blofy.player.core.playback.BlofyPlaybackSession
import tv.blofy.player.core.profile.ProfileStore
import tv.blofy.player.core.provider.ProviderProfile
import tv.blofy.player.data.CatalogPlaybackGate
import tv.blofy.player.data.metadata.CinemaPreviewSource
import tv.blofy.player.data.metadata.ProviderMetadata
import tv.blofy.player.data.metadata.UniversalMetadataClient

/** Plays approved clips behind details. Official YouTube links open in the YouTube player. */
@OptIn(markerClass = [UnstableApi::class])
internal class CinemaBackgroundPreview(
    private val activity: AppCompatActivity,
    private val target: FrameLayout?,
    private val lookupOfficialLink: Boolean = true,
    private val onChanged: (CinemaBackgroundPreview) -> Unit
) : DefaultLifecycleObserver {
    private val handler = Handler(Looper.getMainLooper())
    private val focusObserver = activity.window.decorView.viewTreeObserver
    private val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
        if (focused) schedule() else stop()
    }
    private val automatic = Runnable { play() }
    private val startupTimeout = Runnable { failClip() }
    private val durationLimit = Runnable { stop() }
    private var lookup: Job? = null
    private var officialLookup: Job? = null
    private var lookupGeneration = 0L
    private var identity: Pair<String, Int>? = null
    private val attempted = LinkedHashSet<Pair<String, Int>>()
    private var suspended = false
    private var disposed = false
    private var metadataTrailer: String? = null
    private var trailer: UniversalMetadataClient.CinemaPreview? = null
    private var clipFailed = false
    private var startupRetries = 0
    private var session: BlofyPlaybackSession? = null
    private var output: PlayerView? = null

    val officialUrl: String? get() = metadataTrailer ?: trailer?.youtubeId?.let { "https://www.youtube.com/watch?v=$it" }
    val hasClip: Boolean get() = target != null && !clipFailed && trailer?.clipUrl != null
    val isPlaying: Boolean get() = session != null
    var hasVideoFrame: Boolean = false
        private set

    init {
        activity.lifecycle.addObserver(this)
        if (target != null) focusObserver.addOnWindowFocusChangeListener(focusListener)
    }

    fun render(metadata: ProviderMetadata.Metadata?) {
        metadataTrailer = metadata?.trailerUrl?.takeIf(CinemaPreviewSource::officialLink)
        focusOn(metadata?.kind.orEmpty(), metadata?.takeIf { it.tmdbMatched }?.tmdbId)
    }

    fun focusOn(kind: String, tmdbId: Int?) {
        if (disposed) return
        val next = tmdbId?.takeIf { it > 0 && kind in setOf("movie", "series") }?.let { kind to it }
        if (BuildConfig.CODE_ONLY_LOGIN && next != identity) {
            lookup?.cancel()
            officialLookup?.cancel()
            lookupGeneration++
            stop()
            identity = next
            // A deliberate return to a title is a new viewing opportunity.
            // Keep the once-per-focus guard, not a once-per-Activity ban.
            next?.let(attempted::remove)
            trailer = null
            clipFailed = false
            startupRetries = 0
            if (next != null && !ProfileStore.isKids(activity)) {
                val generation = lookupGeneration
                lookup = activity.lifecycleScope.launch {
                    // Resolve the approved playable clip first. A slower official
                    // trailer lookup must never delay automatic clip playback.
                    if (!lookupOfficialLink) kotlinx.coroutines.delay(250L)
                    val result = kotlinx.coroutines.withTimeoutOrNull(6_000L) {
                        UniversalMetadataClient.fetchCinemaPreview(next.first, next.second, wantYouTube = false)
                    }
                    if (disposed || identity != next || generation != lookupGeneration) return@launch
                    trailer = result
                    onChanged(this@CinemaBackgroundPreview)
                    schedule()
                    if (lookupOfficialLink && metadataTrailer == null && result?.youtubeId == null) {
                        officialLookup = activity.lifecycleScope.launch {
                            val official = kotlinx.coroutines.withTimeoutOrNull(8_000L) {
                                UniversalMetadataClient.fetchCinemaPreview(next.first,next.second,wantYouTube=true)
                            }
                            if (disposed || identity != next || generation != lookupGeneration || official == null) return@launch
                            trailer = UniversalMetadataClient.CinemaPreview(
                                trailer?.clipUrl ?: official.clipUrl, official.youtubeId ?: trailer?.youtubeId)
                            onChanged(this@CinemaBackgroundPreview)
                            schedule()
                        }
                    }
                }
            }
        }
        onChanged(this)
    }

    private fun markAttempted() {
        identity?.let(attempted::add)
        if (attempted.size > 32) attempted.remove(attempted.first())
    }

    private fun schedule() {
        if (disposed) return
        handler.removeCallbacks(automatic)
        if (session == null && identity !in attempted && !suspended && hasClip && CinemaPreviewSettings.enabled(activity) &&
            activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && activity.hasWindowFocus()
        ) handler.postDelayed(automatic, 350L)
    }

    /** Returns false when the caller should open the official link instead. */
    fun toggle(): Boolean {
        if (isPlaying) {
            stop()
            return true
        }
        return play()
    }

    private fun play(): Boolean {
        if (disposed || session != null) return false
        handler.removeCallbacks(automatic)
        val container = target ?: return false
        val url = trailer?.clipUrl?.takeUnless { clipFailed } ?: return false
        if (suspended || ProfileStore.isKids(activity) || !container.isShown || !activity.hasWindowFocus() ||
            !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || CatalogPlaybackGate.isPlaying
        ) return false
        markAttempted()
        try {
            val view = activity.layoutInflater.inflate(R.layout.blofy_cinema_background_preview, container, false) as PlayerView
            view.alpha = 0f
            val profile = ProviderProfile(providerKey = "cinema-preview", allowCrossProtocolRedirects = false,
                allowHttpFallback = false)
            val playback = BlofyPlaybackSession(activity, profile, "preview",
                onTerminalError = { handler.post { if (session?.player === view.player) failClip() } }, previewOnly = true)
            CatalogPlaybackGate.playerStarted()
            session = playback
            output = view
            container.addView(view, FrameLayout.LayoutParams(-1, -1))
            view.player = playback.player
            val tracks = playback.player.trackSelectionParameters.buildUpon().setMaxVideoSize(1280, 720)
            if (tracks is androidx.media3.exoplayer.trackselection.DefaultTrackSelector.Parameters.Builder) {
                tracks.setExceedVideoConstraintsIfNecessary(false)
                tracks.setExceedRendererCapabilitiesIfNecessary(false)
            }
            playback.player.trackSelectionParameters = tracks.build()
            playback.player.volume = 0f
            var firstFrame = false
            fun showVideo(visible: Boolean) {
                view.alpha = if (visible) 1f else 0f
                playback.player.volume = if (visible) 1f else 0f
                hasVideoFrame = visible
                onChanged(this)
            }
            playback.player.addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    if (session !== playback || firstFrame) return
                    firstFrame = true
                    handler.removeCallbacks(startupTimeout)
                    handler.postDelayed(durationLimit, MAX_PLAYBACK_MS)
                    showVideo(true)
                }

                override fun onPlaybackStateChanged(state: Int) {
                    if (session !== playback) return
                    when (state) {
                        Player.STATE_BUFFERING -> if (firstFrame) {
                            showVideo(false)
                            handler.postDelayed(startupTimeout, STARTUP_TIMEOUT_MS)
                        }
                        Player.STATE_READY -> if (firstFrame) {
                            handler.removeCallbacks(startupTimeout)
                            showVideo(true)
                        }
                        Player.STATE_ENDED -> handler.post { if (session === playback) stop() }
                    }
                }
            })
            playback.play(url)
            handler.postDelayed(startupTimeout, STARTUP_TIMEOUT_MS)
            onChanged(this)
            return true
        } catch (failure: Exception) {
            android.util.Log.w("BlofyCinemaPreview", failure.javaClass.simpleName)
            failClip()
            return false
        }
    }

    private fun failClip() {
        // Retry one transient startup/stall failure for the focused title.
        // Never loop an unavailable clip or fetch an unapproved video source.
        if (!disposed && !suspended && identity != null && trailer?.clipUrl != null && startupRetries == 0) {
            startupRetries++
            identity?.let(attempted::remove)
            stop()
            schedule()
            return
        }
        clipFailed = true
        if (session != null) stop() else onChanged(this)
    }

    private fun stop() {
        handler.removeCallbacks(automatic)
        handler.removeCallbacks(startupTimeout)
        handler.removeCallbacks(durationLimit)
        val current = session ?: return
        session = null
        hasVideoFrame = false
        val view = output
        output = null
        try {
            current.release { view?.player = null }
        } catch (failure: Exception) {
            android.util.Log.w("BlofyCinemaPreview", failure.javaClass.simpleName)
        } finally {
            if (view != null) target?.removeView(view)
            CatalogPlaybackGate.playerStopped()
            onChanged(this)
        }
    }

    fun stopForPlayback() {
        suspended = true
        markAttempted()
        stop()
    }

    fun restoreAfterFailedNavigation() {
        suspended = false
        identity?.let(attempted::remove)
        schedule()
    }

    override fun onResume(owner: LifecycleOwner) {
        suspended = false
        schedule()
    }

    override fun onPause(owner: LifecycleOwner) {
        stop()
    }

    override fun onDestroy(owner: LifecycleOwner) = dispose()

    /** Compose content can leave the screen before its hosting Activity is destroyed. */
    fun dispose() {
        if (disposed) return
        disposed = true
        lookupGeneration++
        lookup?.cancel()
        officialLookup?.cancel()
        lookup = null
        officialLookup = null
        stop()
        handler.removeCallbacksAndMessages(null)
        if (focusObserver.isAlive) focusObserver.removeOnWindowFocusChangeListener(focusListener)
        activity.lifecycle.removeObserver(this)
    }

    private companion object {
        const val STARTUP_TIMEOUT_MS = 8_000L
        const val MAX_PLAYBACK_MS = 180_000L
    }
}
