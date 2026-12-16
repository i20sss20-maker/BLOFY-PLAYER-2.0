package tv.blofy.player.core.playback

import android.content.Context
import android.os.Handler
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import tv.blofy.player.core.diagnostics.PlaybackDiagnostics
import tv.blofy.player.core.diagnostics.PlaybackDiagnosticsUploader
import tv.blofy.player.core.diagnostics.PlaybackMetric
import tv.blofy.player.core.diagnostics.PlaybackFailureDetails
import tv.blofy.player.BuildConfig
import tv.blofy.player.core.device.StreamDeviceCompatibility
import tv.blofy.player.core.network.TransportFactory
import tv.blofy.player.core.provider.ProviderProfile

@OptIn(markerClass = [UnstableApi::class])
class BlofyPlaybackSession(
    context: Context,
    private val profile: ProviderProfile,
    private val contentKind: String = "unknown",
    private val playerFactory: (Context, ProviderProfile) -> ExoPlayer = { ctx, cfg ->
        createPlaybackPlayerWithTransport(ctx, TransportFactory.create(ctx, cfg),
            livePreview = contentKind in setOf("live_preview", "preview"))
    },
    private val onTerminalError: ((String) -> Unit)? = null,
    private val previewOnly:Boolean=false
) {
    private var closing = false
    private var vodDroppedFrames=0L
    private var vodAudioUnderruns=0L
    private var vodHealthLastLog=0L
    private var vodHealthActive=false

    private fun reportVodRenderHealth(force:Boolean=false){
        if(!vodHealthActive)return
        val now=SystemClock.elapsedRealtime()
        if(!force&&now-vodHealthLastLog<10_000L)return
        vodHealthLastLog=now
        if(vodDroppedFrames==0L&&vodAudioUnderruns==0L&&!force)return
        android.util.Log.i("BLOFY_VOD_HEALTH","render droppedFrames="+vodDroppedFrames+" audioUnderruns="+vodAudioUnderruns)
    }
    private var resumeFallbackUrls: List<String> = emptyList()
    private var metric: PlaybackMetric? = null
    private var firstFrameRecorded = false
    private var currentAttemptRenderedFrame = false
    private val liveActivePlayback = LiveActivePlaybackClock()
    private var playStartedAtMs = 0L
    private var automaticRetries = 0
    // Cap repeated reconnects even if a stream briefly renders a first frame
    // between disconnects. Reset only when switching content or after 60 sec.
    private var repeatedPlayerErrors = 0
    private var playerErrorWindowStartMs = 0L
    private var alternateLiveFormatAttempted = false
    private var ultraHdCompatibilityFallbackAttempted = false
    private var failedVideoRank = 0
    private var lastKnownVideoRank = 0
    private var compatibilityTrackParameters: androidx.media3.common.TrackSelectionParameters? = null
    private var lastObservedLivePositionMs = Long.MIN_VALUE
    private var liveStallStartedAtMs = 0L
    private var lastLiveStallRecoveryAtMs = 0L
    private var liveStallRecoveries = 0
    private var noFirstFrameRecoveries = 0
    private var readyWithoutFrameSinceMs: Long? = null
    // HTTP 200 live relays can close cleanly after ~1 minute; this reaches
    // STATE_ENDED without onPlayerError. Track bounded same-channel recovery.
    private var liveQuickEnds = 0
    private var liveEndRecoveryPending = false
    private var liveTerminalReported = false
    private var liveRecoveryGeneration = 0
    private var seekRecoveryGeneration = 0
    private var vodBufferGeneration = 0
    private var vodBufferRecoveries = 0
    private var lastGoodVodPosition = 0L
    private var vodStartupRecoveries=0
    private var vodStartupSince=0L
    private var vodStartupTerminal=false
    private var vodTerminalReported=false
    private val fallbackState = PlaybackFallbackState()
    private val retryHandler = Handler(context.mainLooper)
    private val appContext = context.applicationContext

    private val liveStallWatchdog = object : Runnable {
        override fun run() {
            if (closing || !contentKind.isLiveContent()) return
            checkLiveStall()
            retryHandler.removeCallbacks(this)
            if (!closing && !liveTerminalReported) retryHandler.postDelayed(this, LIVE_STALL_WATCHDOG_INTERVAL_MS)
        }
    }

    private val vodStartupWatchdog=object:Runnable {
        override fun run() {
            if(closing || previewOnly || contentKind !in setOf("movie","episode","vod","series"))return
            checkVodStartup()
            if(!closing && !vodStartupTerminal && !currentAttemptRenderedFrame) {
                retryHandler.removeCallbacks(this)
                retryHandler.postDelayed(this,2_000L)
            }
        }
    }

    val player: ExoPlayer = playerFactory(appContext, profile)
        .apply {
            setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true
            )
            addAnalyticsListener(object: androidx.media3.exoplayer.analytics.AnalyticsListener {
                override fun onDroppedVideoFrames(eventTime:androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,droppedFrames:Int,elapsedMs:Long){
                    if(closing||!vodHealthActive||!firstFrameRecorded||!playWhenReady)return
                    vodDroppedFrames=(vodDroppedFrames+droppedFrames.coerceAtLeast(0)).coerceAtMost(1_000_000L)
                    reportVodRenderHealth()
                }
                override fun onAudioUnderrun(eventTime:androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,bufferSize:Int,bufferSizeMs:Long,elapsedSinceLastFeedMs:Long){
                    if(closing||!vodHealthActive||!firstFrameRecorded||!playWhenReady)return
                    vodAudioUnderruns=(vodAudioUnderruns+1).coerceAtMost(1_000_000L)
                    reportVodRenderHealth()
                }
            })
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (closing) return
                    if (playbackState == Player.STATE_BUFFERING) {
                        metric?.let { metric = PlaybackDiagnostics.buffering(it) }
                        if (!previewOnly && !contentKind.isLiveContent() && firstFrameRecorded && playerError==null) {
                            lastGoodVodPosition=PlaybackPositionRecovery.choose(currentPosition,lastGoodVodPosition)
                            scheduleVodBufferRecovery(this@apply)
                        }
                    } else vodBufferGeneration++
                    if (contentKind.isLiveContent() && playbackState != Player.STATE_READY) readyWithoutFrameSinceMs = null
                    if (playbackState == Player.STATE_READY) {
                        metric?.let { metric = PlaybackDiagnostics.ready(it) }
                        resetLiveStallTimer(keepPosition = true)
                        if (!contentKind.isLiveContent()) seekRecoveryGeneration++
                    }
                    if(playbackState==Player.STATE_ENDED && contentKind.isLiveContent()) scheduleLiveEndRecovery(this@apply)
                    else if(!previewOnly && playbackState==Player.STATE_ENDED && contentKind in setOf("movie","episode","vod","series") && !hasCompletedVod()) scheduleUnexpectedVodEnd(this@apply)
                }

                override fun onIsPlayingChanged(isPlaying:Boolean) {
                    if(!closing && contentKind.isLiveContent()) liveActivePlayback.update(isPlaying,SystemClock.elapsedRealtime())
                }

                override fun onPlayWhenReadyChanged(playWhenReady:Boolean,reason:Int) {
                    if(closing || previewOnly)return
                    if(!playWhenReady) {
                        readyWithoutFrameSinceMs = null
                        vodBufferGeneration++
                        seekRecoveryGeneration++
                        return
                    }
                    if(contentKind.isLiveContent()) {
                        if(playbackState==Player.STATE_ENDED) scheduleLiveEndRecovery(this@apply)
                    } else if(firstFrameRecorded && playbackState==Player.STATE_BUFFERING && playerError==null) {
                        // A paused buffering session may resume without a new BUFFERING callback.
                        scheduleVodBufferRecovery(this@apply)
                    } else if(playbackState==Player.STATE_ENDED && !hasCompletedVod()) {
                        scheduleUnexpectedVodEnd(this@apply)
                    }
                }

                override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason:Int) {
                    if(closing || previewOnly)return
                    if(playbackSuppressionReason!=Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                        readyWithoutFrameSinceMs = null
                        vodBufferGeneration++
                        seekRecoveryGeneration++
                    } else if(playWhenReady && !contentKind.isLiveContent() && firstFrameRecorded &&
                        playbackState==Player.STATE_BUFFERING && playerError==null) {
                        scheduleVodBufferRecovery(this@apply)
                    } else if(playWhenReady && contentKind.isLiveContent() && playbackState==Player.STATE_ENDED) {
                        scheduleLiveEndRecovery(this@apply)
                    }
                }

                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int
                ) {
                    if (closing) return
                    if (reason == Player.DISCONTINUITY_REASON_SEEK && !contentKind.isLiveContent()) {
                        lastGoodVodPosition=newPosition.positionMs.coerceAtLeast(0L)
                        scheduleSeekRecovery(lastGoodVodPosition)
                    }
                }

                override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                    val formats = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
                    val selected = formats.flatMap { group -> (0 until group.length).filter { group.isTrackSelected(it) }.map { group.getTrackFormat(it) } }
                    val rank = selected.maxOfOrNull { UltraHdEditionFallbackPolicy.resolutionRank(it.width, it.height) } ?: 0
                    if (rank > 0) lastKnownVideoRank = rank
                    if (BuildConfig.INFINITY_REBUILD) {
                        val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                            .firstNotNullOfOrNull { group -> (0 until group.length).firstOrNull { group.isTrackSelected(it) }?.let { group.getTrackFormat(it) } }
                        val video = selected.firstOrNull()
                        // Local diagnostics: technical fields only, never titles, URLs or credentials.
                        android.util.Log.d("BlofyCodec", "video=${video?.sampleMimeType} ${video?.width}x${video?.height} audio=${audio?.sampleMimeType} channels=${audio?.channelCount} sampleRate=${audio?.sampleRate}")
                    }
                }

                override fun onRenderedFirstFrame() {
                    if (closing) return
                    automaticRetries = 0
                    currentAttemptRenderedFrame = true
                    readyWithoutFrameSinceMs = null
                    failedVideoRank = 0
                    vodStartupSince=0L
                    retryHandler.removeCallbacks(vodStartupWatchdog)
                    if (!firstFrameRecorded) {
                        metric?.let {
                            val updated = PlaybackDiagnostics.firstFrame(it)
                            metric = updated
                            PlaybackDiagnosticsUploader.enqueue(appContext, updated)
                        }
                        val currentUrl = currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
                        if (currentUrl.isNotBlank() && playStartedAtMs > 0L) {
                            PlaybackIntelligence.recordSuccess(
                                appContext,
                                profile.providerKey,
                                contentKind,
                                currentUrl,
                                (SystemClock.elapsedRealtime() - playStartedAtMs).coerceAtLeast(0L)
                            )
                        }
                        firstFrameRecorded = true
                    }
                    resetLiveStallTimer(keepPosition = true)
                }

                override fun onPlayerError(error: PlaybackException) {
                    // Never attribute a surface-release error to the source.
                    if (closing || liveTerminalReported || vodTerminalReported) return
                    metric?.let {
                        val details = PlaybackFailureDetails.describe(error,
                            phase = if (closing) "release" else "playback",
                            videoFormat = videoFormat)
                        val updated = PlaybackDiagnostics.error(it, error.errorCodeName, details)
                        metric = updated
                        PlaybackDiagnosticsUploader.enqueue(appContext, updated)
                    }
                    if(previewOnly) {
                        val failed=currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
                        if(failed.isNotBlank())retryHandler.post { if(!closing)onTerminalError?.invoke(failed) }
                        return
                    }
                    if (!contentKind.isLiveContent() &&
                        PlaybackFailureDetails.isUltraHdDecoderFailure(error, videoFormat)) {
                        val format = (error as? androidx.media3.exoplayer.ExoPlaybackException)?.rendererFormat ?: videoFormat
                        val rank = format?.let { UltraHdEditionFallbackPolicy.resolutionRank(it.width, it.height) } ?: lastKnownVideoRank
                        if (rank >= 3) {
                            val generation = liveRecoveryGeneration
                            val failedItem = currentMediaItem
                            retryHandler.post {
                                if (!closing && generation == liveRecoveryGeneration &&
                                    player.currentMediaItem == failedItem && player.playerError != null) {
                                    if (!tryLowerVideoRendition(rank)) reportVideoFailure(rank)
                                }
                            }
                            return
                        }
                    }
                    val failedUrl = currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
                    if (failedUrl.isNotBlank()) {
                        PlaybackIntelligence.recordFailure(appContext, profile.providerKey, contentKind, failedUrl)
                    }
                    val now = SystemClock.elapsedRealtime()
                    val (windowStart, failures) = PlaybackRecoveryPolicy.failureWindowCount(
                        now, playerErrorWindowStartMs, repeatedPlayerErrors
                    )
                    playerErrorWindowStartMs = windowStart
                    repeatedPlayerErrors = failures
                    val delay = PlaybackRecoveryPolicy.delayForSameUrlRetry(
                        error.errorCode, PlaybackRecoveryPolicy.httpStatus(error),
                        automaticRetries, repeatedPlayerErrors
                    )
                    val generation = liveRecoveryGeneration
                    val failedItem = currentMediaItem
                    if (automaticRetries < MAX_AUTOMATIC_RETRIES && delay != null) {
                        automaticRetries++
                        retryHandler.postDelayed({
                            // A manual retry, channel change, or successful recovery invalidates
                            // the old error. Never interrupt the newly working player.
                            if (!closing && generation == liveRecoveryGeneration &&
                                player.currentMediaItem == failedItem && player.playerError != null)
                                retrySameUrl()
                        }, delay)
                    } else if (failedUrl.isNotBlank()) {
                        retryHandler.post {
                            if (closing || generation != liveRecoveryGeneration ||
                                player.currentMediaItem != failedItem || player.playerError == null) return@post
                            // A configured provider-origin fallback exists specifically to escape an
                            // unreachable direct/hidden host. Try that route before changing .ts/.m3u8
                            // on the same failed origin; otherwise a dead hidden hostname costs another
                            // full timeout before the reachable provider is even attempted.
                            if (BuildConfig.CODE_ONLY_LOGIN && PlaybackRecoveryPolicy.httpStatus(error) in setOf(401,403)) {
                                if(contentKind.isLiveContent()) reportLiveTerminal(failedUrl) else reportVodTerminal(failedUrl)
                                return@post
                            }
                            val configuredFallback = fallbackState.nextConfiguredUrl()
                            if (configuredFallback != null) {
                                fallbackState.markConfiguredUrlAttempted(configuredFallback)
                                playInternalFallback(configuredFallback)
                                return@post
                            }
                            val alternateUrl = if (!alternateLiveFormatAttempted && contentKind.isLiveContent()) {
                                ContentUrlResolver.alternateLiveFormat(failedUrl, profile)
                            } else {
                                null
                            }
                            if (alternateUrl != null && !fallbackState.wasAttempted(alternateUrl)) {
                                alternateLiveFormatAttempted = true
                                playInternalFallback(alternateUrl)
                            } else {
                                if (contentKind.isLiveContent()) reportLiveTerminal(failedUrl)
                                else reportVodTerminal(failedUrl)
                            }
                        }
                    }
                }
            })
        }

    fun play(url: String, resumeMs: Long = 0L, fallbackUrl: String? = null, fallbackUrls: List<String> = emptyList()) {
        if (closing) return
        reportVodRenderHealth(force=true)
        vodDroppedFrames=0L
        vodAudioUnderruns=0L
        vodHealthLastLog=0L
        vodHealthActive=!previewOnly&&contentKind in setOf("movie","episode","vod","series")
        retryHandler.removeCallbacksAndMessages(null)
        seekRecoveryGeneration++
        vodBufferGeneration++
        vodBufferRecoveries=0
        vodStartupRecoveries=0
        vodStartupTerminal=false
        vodTerminalReported=false
        vodStartupSince=0L
        lastGoodVodPosition=resumeMs.coerceAtLeast(0L)
        liveRecoveryGeneration++
        liveQuickEnds = 0
        liveEndRecoveryPending = false
        liveTerminalReported = false
        compatibilityTrackParameters?.let {
            player.trackSelectionParameters = it
            compatibilityTrackParameters = null
        }
        automaticRetries = 0
        repeatedPlayerErrors = 0
        playerErrorWindowStartMs = 0L
        alternateLiveFormatAttempted = false
        ultraHdCompatibilityFallbackAttempted = false
        failedVideoRank = 0
        lastKnownVideoRank = 0
        liveStallRecoveries = 0
        noFirstFrameRecoveries = 0
        lastLiveStallRecoveryAtMs = 0L
        resetLiveStallTimer(keepPosition = false)
        val preferredUrl = PlaybackIntelligence.preferredUrl(appContext, profile, contentKind, url)
        resumeFallbackUrls = (listOf(url) + fallbackUrls + listOfNotNull(fallbackUrl)).distinct()
        fallbackState.begin(preferredUrl, fallbackUrl, listOf(url) + fallbackUrls)
        firstFrameRecorded = false
        currentAttemptRenderedFrame = false
        readyWithoutFrameSinceMs = null
        liveActivePlayback.reset()
        playStartedAtMs = SystemClock.elapsedRealtime()
        metric = PlaybackDiagnostics.begin(profile.providerKey, contentKind, preferredUrl)
        val item = mediaItem(preferredUrl)
        player.setMediaItem(item)
        player.prepare()
        if (resumeMs > 0L) player.seekTo(resumeMs)
        player.playWhenReady = true
        if (contentKind.isLiveContent()) retryHandler.postDelayed(liveStallWatchdog, LIVE_STALL_WATCHDOG_INTERVAL_MS)
        else armVodStartupWatchdog()
    }

    fun retryManually(resumePositionMs: Long? = null) {
        if(closing) return
        vodTerminalReported=false
        vodStartupTerminal=false
        vodStartupRecoveries=0
        vodBufferRecoveries=0
        repeatedPlayerErrors=0
        playerErrorWindowStartMs=0L
        automaticRetries=0
        retrySameUrl(resumePositionMs)
    }

    fun retrySameUrl(resumePositionMs: Long? = null) {
        if (closing) return
        val item = player.currentMediaItem ?: return
        // Invalidate any delayed clean-EOF retry when a manual or error-driven
        // retry has already restarted this item.
        liveRecoveryGeneration++
        liveEndRecoveryPending = false
        if (liveTerminalReported) {
            liveTerminalReported = false
            liveQuickEnds = 0
            liveStallRecoveries = 0
            noFirstFrameRecoveries = 0
            lastLiveStallRecoveryAtMs = 0L
            automaticRetries = 0
        }
        // A stalled seek may report zero or the old position until buffering recovers.
        val position = if(contentKind.isLiveContent()) 0L else resumePositionMs?.coerceAtLeast(0L)
            ?: PlaybackPositionRecovery.choose(player.currentPosition,lastGoodVodPosition)
        seekRecoveryGeneration++
        vodBufferGeneration++
        resetLiveStallTimer(keepPosition = false)
        currentAttemptRenderedFrame = false
        readyWithoutFrameSinceMs = null
        liveActivePlayback.reset()
        playStartedAtMs = SystemClock.elapsedRealtime()
        metric?.let { metric = PlaybackDiagnostics.recovered(it) }
        player.stop()
        player.setMediaItem(item)
        player.prepare()
        if (!contentKind.isLiveContent() && position > 0L) player.seekTo(position)
        player.playWhenReady = true
        if(!contentKind.isLiveContent()) armVodStartupWatchdog()
        else {
            retryHandler.removeCallbacks(liveStallWatchdog)
            retryHandler.postDelayed(liveStallWatchdog,LIVE_STALL_WATCHDOG_INTERVAL_MS)
        }
    }

    private fun scheduleLiveEndRecovery(p:ExoPlayer) {
        if(closing || !p.playWhenReady || p.playbackSuppressionReason!=Player.PLAYBACK_SUPPRESSION_REASON_NONE ||
            p.currentMediaItem==null || liveEndRecoveryPending || liveTerminalReported) return
        val plan=LiveCleanEndRecoveryPolicy.next(liveActivePlayback.elapsed(SystemClock.elapsedRealtime()),liveQuickEnds)
        if(plan==null) {
            val failedUrl=p.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
            val alternate = fallbackState.nextConfiguredUrl()
                ?: ContentUrlResolver.alternateLiveFormat(failedUrl,profile)?.takeUnless(fallbackState::wasAttempted)
            if (alternate != null) playInternalFallback(alternate)
            else reportLiveTerminal(failedUrl)
            return
        }
        liveEndRecoveryPending=true
        val generation=liveRecoveryGeneration
        val item=p.currentMediaItem
        retryHandler.postDelayed({
            if(!closing && generation==liveRecoveryGeneration && p.currentMediaItem==item) {
                liveEndRecoveryPending=false
                if(p.playWhenReady && p.playbackSuppressionReason==Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                    p.playbackState==Player.STATE_ENDED) {
                    liveQuickEnds=plan.quickEnds
                    retrySameUrl()
                }
            }
        },plan.delayMs)
    }

    fun hasCompletedVod():Boolean {
        if(contentKind.isLiveContent() || player.playbackState!=Player.STATE_ENDED)return false
        val duration=player.duration
        val position=player.currentPosition
        // Some sources finish before any media is decoded. Do not treat this
        // as successful completion or immediately advance to the next episode.
        val hasVideo=player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
        if(!currentAttemptRenderedFrame && (hasVideo || position<=0L))return false
        return duration==C.TIME_UNSET || duration<=0L ||
            duration-position<=maxOf(3_000L,(duration/100).coerceAtMost(15_000L))
    }

    private fun scheduleUnexpectedVodEnd(p:ExoPlayer) {
        val generation=liveRecoveryGeneration
        val item=p.currentMediaItem ?: return
        retryHandler.post {
            if(closing || generation!=liveRecoveryGeneration || p.currentMediaItem!=item ||
                p.playbackState!=Player.STATE_ENDED || !p.playWhenReady ||
                p.playbackSuppressionReason!=Player.PLAYBACK_SUPPRESSION_REASON_NONE || hasCompletedVod())return@post
            if(vodStartupRecoveries<2) {
                vodStartupRecoveries++
                val alternate=fallbackState.nextConfiguredUrl()
                if(alternate!=null) {
                    fallbackState.markConfiguredUrlAttempted(alternate)
                    playInternalFallback(alternate)
                } else retrySameUrl(p.currentPosition.coerceAtLeast(lastGoodVodPosition))
            } else {
                metric?.let {
                    val updated=PlaybackDiagnostics.error(it,"VOD_EARLY_EOF","phase=playback;reason=premature_end")
                    metric=updated
                    PlaybackDiagnosticsUploader.enqueue(appContext,updated)
                }
                p.pause()
                item.localConfiguration?.uri?.toString()?.let(::reportVodTerminal)
            }
        }
    }

    private fun armVodStartupWatchdog() {
        if(closing || vodTerminalReported || contentKind !in setOf("movie","episode","vod","series"))return
        retryHandler.removeCallbacks(vodStartupWatchdog)
        vodStartupSince=0L
        vodStartupTerminal=false
        retryHandler.postDelayed(vodStartupWatchdog,2_000L)
    }

    private fun checkVodStartup() {
        if(closing || vodStartupTerminal || currentAttemptRenderedFrame)return
        val p=player
        if(p.currentMediaItem==null || !p.playWhenReady || p.playerError!=null ||
            p.playbackSuppressionReason!=Player.PLAYBACK_SUPPRESSION_REASON_NONE ||
            p.playbackState !in setOf(Player.STATE_BUFFERING,Player.STATE_READY)) {
            vodStartupSince=0L
            return
        }
        // Distinguish real audio-only content from a video whose decoder/track selection failed.
        val videoGroups = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
        if (p.playbackState == Player.STATE_READY && videoGroups.isEmpty() && lastKnownVideoRank == 0) {
            vodStartupSince = 0L
            return
        }
        val now=SystemClock.elapsedRealtime()
        if(vodStartupSince==0L) { vodStartupSince=now;return }
        val timeout=if(p.playbackState==Player.STATE_READY) 12_000L else 25_000L
        if(now-vodStartupSince<timeout)return
        val url=p.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
        if (p.playbackState == Player.STATE_READY) {
            val rank = p.videoFormat?.let { UltraHdEditionFallbackPolicy.resolutionRank(it.width, it.height) }
                ?.takeIf { it > 0 } ?: lastKnownVideoRank.takeIf { it > 0 } ?: videoGroups.maxOfOrNull { group ->
                    (0 until group.length).maxOf { index ->
                        val format = group.getTrackFormat(index)
                        UltraHdEditionFallbackPolicy.resolutionRank(format.width, format.height)
                    }
                } ?: 0
            if (rank >= 3) {
                if (!tryLowerVideoRendition(rank)) reportVideoFailure(rank)
                return
            }
        }
        if(vodStartupRecoveries>=2) {
            vodStartupTerminal=true
            android.util.Log.w("BlofyVodRecovery","startup_recovery_exhausted")
            metric?.let {
                val updated=PlaybackDiagnostics.error(it,"VOD_STARTUP_TIMEOUT",
                    "phase=startup;reason=no_frame_or_buffer_timeout")
                metric=updated
                PlaybackDiagnosticsUploader.enqueue(appContext,updated)
            }
            p.pause()
            reportVodTerminal(url)
            return
        }
        vodStartupRecoveries++
        android.util.Log.w("BlofyVodRecovery",if(p.playbackState==Player.STATE_READY) "no_video_frame" else "startup_buffer_timeout")
        val alternate=fallbackState.nextConfiguredUrl()
        if(alternate!=null) {
            fallbackState.markConfiguredUrlAttempted(alternate)
            playInternalFallback(alternate)
        } else {
            retrySameUrl(p.currentPosition.coerceAtLeast(lastGoodVodPosition))
        }
    }

    private fun tryLowerVideoRendition(rank: Int): Boolean {
        if (ultraHdCompatibilityFallbackAttempted) return false
        val supported = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { group ->
            (0 until group.length).filter { group.isTrackSupported(it) }.map { index ->
                val format = group.getTrackFormat(index)
                UltraHdEditionFallbackPolicy.resolutionRank(format.width, format.height)
            }
        }
        val lower = UltraHdEditionFallbackPolicy.lowerRendition(rank, supported) ?: return false
        val (width, height) = when (lower) {
            4 -> 3840 to 2160
            3 -> 2560 to 1440
            2 -> 1920 to 1080
            else -> 1280 to 720
        }
        ultraHdCompatibilityFallbackAttempted = true
        failedVideoRank = rank
        compatibilityTrackParameters = player.trackSelectionParameters
        val builder = player.trackSelectionParameters.buildUpon().setMaxVideoSize(width, height)
        if (builder is androidx.media3.exoplayer.trackselection.DefaultTrackSelector.Parameters.Builder) {
            builder.setExceedVideoConstraintsIfNecessary(false)
            builder.setExceedRendererCapabilitiesIfNecessary(false)
        }
        player.trackSelectionParameters = builder.build()
        retrySameUrl(lastGoodVodPosition)
        return true
    }

    private fun reportVideoFailure(rank: Int) {
        failedVideoRank = rank
        vodStartupTerminal = true
        metric?.let {
            val updated = PlaybackDiagnostics.error(it, "UHD_VIDEO_UNAVAILABLE",
                "phase=startup;reason=decoder_or_missing_frame;resolution_rank=$rank")
            metric = updated
            PlaybackDiagnosticsUploader.enqueue(appContext, updated)
        }
        player.pause()
        reportVodTerminal(player.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty())
    }

    fun failedUltraHdRank(): Int = failedVideoRank

    private fun scheduleVodBufferRecovery(p:ExoPlayer) {
        if(closing || vodTerminalReported || !VodBufferRecoveryAdmission.allowed(
                p.playWhenReady,p.playbackSuppressionReason==Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                p.playbackState==Player.STATE_BUFFERING,p.playerError!=null)) return
        val generation=++vodBufferGeneration
        val item=p.currentMediaItem ?: return
        retryHandler.postDelayed({
            if(closing || generation!=vodBufferGeneration || contentKind.isLiveContent() ||
                p.currentMediaItem!=item || vodTerminalReported || !VodBufferRecoveryAdmission.allowed(
                    p.playWhenReady,p.playbackSuppressionReason==Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                    p.playbackState==Player.STATE_BUFFERING,p.playerError!=null)) return@postDelayed
            if(vodBufferRecoveries>=2) {
                reportVodTerminal(item.localConfiguration?.uri?.toString().orEmpty())
                return@postDelayed
            }
            vodBufferRecoveries++
            val alternate=fallbackState.nextConfiguredUrl()
            if(alternate!=null) {
                fallbackState.markConfiguredUrlAttempted(alternate)
                playInternalFallback(alternate)
            } else retrySameUrl(p.currentPosition.coerceAtLeast(lastGoodVodPosition))
        },18_000L)
    }

    private fun scheduleSeekRecovery(targetMs: Long) {
        val generation = ++seekRecoveryGeneration
        retryHandler.postDelayed({
            if (closing || generation != seekRecoveryGeneration || contentKind.isLiveContent()) return@postDelayed
            if (player.currentMediaItem == null || !player.playWhenReady ||
                player.playbackSuppressionReason!=Player.PLAYBACK_SUPPRESSION_REASON_NONE) return@postDelayed
            if (player.playbackState == Player.STATE_BUFFERING) {
                automaticRetries = 0
                retrySameUrl(targetMs)
            }
        }, SEEK_STALL_RECOVERY_MS)
    }

    private fun reportVodTerminal(url:String) {
        if(closing || vodTerminalReported || url.isBlank()) return
        vodTerminalReported=true
        vodStartupTerminal=true
        vodBufferGeneration++
        seekRecoveryGeneration++
        retryHandler.removeCallbacks(vodStartupWatchdog)
        onTerminalError?.invoke(url)
    }

    private fun reportLiveTerminal(url: String) {
        if (closing || liveTerminalReported || url.isBlank()) return
        liveTerminalReported = true
        onTerminalError?.invoke(url)
    }

    private fun checkLiveStall() {
        if (closing || liveTerminalReported) return
        if (!contentKind.isLiveContent() || player.currentMediaItem == null || !player.playWhenReady) {
            readyWithoutFrameSinceMs = null
            resetLiveStallTimer(keepPosition = false)
            return
        }
        if (player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
            readyWithoutFrameSinceMs = null
            resetLiveStallTimer(keepPosition = false)
            return
        }

        val now = SystemClock.elapsedRealtime()
        val position = player.currentPosition.coerceAtLeast(0L)

        // READY alone does not prove that a video frame reached the screen.
        // Some Android TV decoders accept TS bytes yet show only a black surface.
        // Never recycle an audio-only channel, a paused session or a healthy
        // stream that has rendered even one frame. Cap recovery per channel.
        val hasVideoTrack = player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
        val readyWithoutFrame = player.playbackState == Player.STATE_READY &&
            player.playerError == null && !currentAttemptRenderedFrame && hasVideoTrack
        if (!readyWithoutFrame) readyWithoutFrameSinceMs = null
        else if (readyWithoutFrameSinceMs == null) readyWithoutFrameSinceMs = now
        val readyElapsed = readyWithoutFrameSinceMs?.let { (now-it).coerceAtLeast(0L) } ?: 0L
        if (readyWithoutFrame && readyElapsed >= LIVE_FIRST_FRAME_TIMEOUT_MS) {
            if (noFirstFrameRecoveries >= MAX_NO_FIRST_FRAME_RECOVERIES) {
                reportLiveTerminal(player.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty())
                return
            }
            noFirstFrameRecoveries++
            readyWithoutFrameSinceMs = null
            metric?.let {
                val updated = PlaybackDiagnostics.error(it,"LIVE_FIRST_FRAME_TIMEOUT","phase=startup;reason=ready_without_video")
                metric = updated
                PlaybackDiagnosticsUploader.enqueue(appContext,updated)
            }
            // Reattach the existing decoder once before switching to an
            // already authorized alternative route. No concurrent stream.
            val route = if (noFirstFrameRecoveries > 1) fallbackState.nextConfiguredUrl() else null
            if (route != null) {
                fallbackState.markConfiguredUrlAttempted(route)
                playInternalFallback(route)
            } else retrySameUrl()
            return
        }

        // Some healthy live TS/HLS streams expose a flat or non-monotonic
        // currentPosition. READY is healthy playback and must never trigger
        // a timed recycle of the fullscreen session.
        if (player.playbackState != Player.STATE_BUFFERING) {
            resetLiveStallTimer(keepPosition = true)
            lastObservedLivePositionMs = position
            return
        }

        if (lastObservedLivePositionMs == Long.MIN_VALUE) {
            lastObservedLivePositionMs = position
            liveStallStartedAtMs = now
            return
        }
        if (liveStallStartedAtMs == 0L) liveStallStartedAtMs = now

        val stalledForMs = now - liveStallStartedAtMs
        val recoveryCooldownPassed = lastLiveStallRecoveryAtMs == 0L || now - lastLiveStallRecoveryAtMs >= LIVE_STALL_RECOVERY_COOLDOWN_MS
        if (stalledForMs >= LIVE_STALL_RECOVERY_THRESHOLD_MS &&
            recoveryCooldownPassed &&
            liveStallRecoveries < MAX_LIVE_STALL_RECOVERIES_PER_ITEM
        ) {
            liveStallRecoveries++
            lastLiveStallRecoveryAtMs = now
            val configuredFallback = fallbackState.nextConfiguredUrl()
            if (configuredFallback != null) {
                // A hidden/public-looking provider alias can hang in buffering without producing
                // onPlayerError. Reuse the already configured provider-origin fallback here rather
                // than retrying the same dead origin and leaving the TV on a black screen.
                fallbackState.markConfiguredUrlAttempted(configuredFallback)
                playInternalFallback(configuredFallback)
            } else {
                retrySameUrl()
            }
        } else if (stalledForMs >= LIVE_STALL_RECOVERY_THRESHOLD_MS && liveStallRecoveries >= MAX_LIVE_STALL_RECOVERIES_PER_ITEM) {
            reportLiveTerminal(player.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty())
        }
    }

    private fun resetLiveStallTimer(keepPosition: Boolean) {
        liveStallStartedAtMs = 0L
        if (!keepPosition) lastObservedLivePositionMs = Long.MIN_VALUE
    }

    private fun playInternalFallback(url: String) {
        if (closing) return
        liveRecoveryGeneration++
        liveEndRecoveryPending = false
        liveTerminalReported = false
        liveQuickEnds = 0
        liveActivePlayback.reset()
        fallbackState.markUrlAttempted(url)
        automaticRetries = MAX_AUTOMATIC_RETRIES
        // A new route needs its own stall window, not the old host's one-minute cooldown.
        lastLiveStallRecoveryAtMs = 0L
        firstFrameRecorded = false
        currentAttemptRenderedFrame=false
        readyWithoutFrameSinceMs = null
        playStartedAtMs = SystemClock.elapsedRealtime()
        resetLiveStallTimer(keepPosition = false)
        metric?.let { PlaybackDiagnostics.finish(it) }
        metric = PlaybackDiagnostics.recovered(
            PlaybackDiagnostics.begin(profile.providerKey, contentKind, url)
        )
        val resume = if (contentKind.isLiveContent()) 0L else PlaybackPositionRecovery.choose(player.currentPosition,lastGoodVodPosition)
        prepareFallbackItem(player, mediaItem(url), contentKind.isLiveContent(), resume)
        if(!contentKind.isLiveContent()) armVodStartupWatchdog()
    }

    private fun mediaItem(url: String): MediaItem = MediaItem.Builder()
        .setUri(url)
        .apply {
            if (PlaybackMediaTypePolicy.shouldHintHls(contentKind, profile.liveFormat, url)) {
                setMimeType(MimeTypes.APPLICATION_M3U8)
            }
        }
        .build()

    fun isStarted(): Boolean = !closing && player.playbackState == Player.STATE_READY && player.playWhenReady

    fun usedUltraHdCompatibilityFallback(): Boolean = ultraHdCompatibilityFallbackAttempted

    /** In-memory state only: stream URLs must never be persisted to diagnostics or saved bundles. */
    fun resumeState(): PlaybackResumeState? {
        if (closing) return null
        val url = player.currentMediaItem?.localConfiguration?.uri?.toString() ?: return null
        return PlaybackResumeState(url,
            if (contentKind.isLiveContent()) 0L else player.currentPosition.coerceAtLeast(0L),
            player.playWhenReady, resumeFallbackUrls, player.trackSelectionParameters)
    }

    fun release(detachOutput: () -> Unit = {}) {
        if (closing) return
        reportVodRenderHealth(force=true)
        vodHealthActive=false
        closing = true
        liveRecoveryGeneration++
        liveEndRecoveryPending = false
        metric?.let { current ->
            val completed = PlaybackDiagnostics.finish(current)
            metric = completed
            // An opted-in final snapshot records interruptions that occur
            // after first frame, without continuously uploading while watching.
            if (completed.firstFrameElapsedMs != null &&
                (completed.rebufferCount > 0 || completed.recoveryCount > 0)) {
                PlaybackDiagnosticsUploader.enqueue(appContext, completed)
            }
        }
        seekRecoveryGeneration++
        vodBufferGeneration++
        retryHandler.removeCallbacksAndMessages(null)
        try {
            // release() removes Media3's surface callbacks. Clearing PlayerView afterwards
            // avoids a separate, blocking surface-detach timeout on a stalled decoder.
            player.release()
        } finally {
            try { detachOutput() }
            finally { retryHandler.removeCallbacksAndMessages(null) }
        }
    }

    private companion object {
        const val MAX_AUTOMATIC_RETRIES = 1
        const val SEEK_STALL_RECOVERY_MS = 8_000L
        const val LIVE_STALL_WATCHDOG_INTERVAL_MS = 2_000L
        const val LIVE_FIRST_FRAME_TIMEOUT_MS = 8_000L
        const val MAX_NO_FIRST_FRAME_RECOVERIES = 2
        const val LIVE_STALL_RECOVERY_THRESHOLD_MS = 12_000L
        const val LIVE_STALL_RECOVERY_COOLDOWN_MS = 60_000L
        const val MAX_LIVE_STALL_RECOVERIES_PER_ITEM = 3
    }

    private fun String.isLiveContent(): Boolean = this == "live" || this == "live_preview"
}

@OptIn(markerClass = [UnstableApi::class])
private fun createPlaybackPlayer(context: Context, profile: ProviderProfile): ExoPlayer =
    createPlaybackPlayerWithTransport(context, TransportFactory.create(context, profile))

/** Use the same renderers, FFmpeg preference and device-aware buffer policy for an
 * isolated external provider transport without first-party authorization or caching. */
@OptIn(markerClass = [UnstableApi::class])
internal fun createPlaybackPlayerWithTransport(
    context: Context,
    transport: androidx.media3.datasource.DataSource.Factory,
    livePreview: Boolean = false
): ExoPlayer {
    val device = StreamDeviceCompatibility.current(context)
    val builder = ExoPlayer.Builder(context)
        .setRenderersFactory(
            DefaultRenderersFactory(context)
                .setEnableDecoderFallback(true)
                .setExtensionRendererMode(
                    // Prefer the platform's supported renderer in Infinity. Keep the
                    // licensed FFmpeg extension available for unsupported audio formats
                    // rather than forcing software decoding of every common audio track.
                    if (BuildConfig.INFINITY_REBUILD || (BuildConfig.CODE_ONLY_LOGIN && (device.lowMemory || livePreview))) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                    else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                )
        )
        .setMediaSourceFactory(DefaultMediaSourceFactory(transport))
    if (BuildConfig.CODE_ONLY_LOGIN) {
        builder.setLoadControl(DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                if (livePreview) 5_000 else device.playerMinBufferMs,
                if (livePreview) 15_000 else device.playerMaxBufferMs,
                if (livePreview) 750 else 1_500,
                if (livePreview) 2_000 else 3_000
            )
            .setTargetBufferBytes(if (livePreview) 12 * 1024 * 1024 else device.playerTargetBufferBytes)
            .build())
    }
    return builder.build()
}

@OptIn(markerClass = [UnstableApi::class])
internal fun prepareFallbackItem(player: Player, item: MediaItem, live: Boolean, checkpointMs:Long?=null) {
    val resumeMs = if (live) 0L else (checkpointMs ?: player.currentPosition).coerceAtLeast(0L)
    player.stop()
    player.setMediaItem(item)
    player.prepare()
    if (resumeMs > 0L) player.seekTo(resumeMs)
    player.playWhenReady = true
}
