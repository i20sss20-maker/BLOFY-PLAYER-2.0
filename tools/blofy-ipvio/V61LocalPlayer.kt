package com.ipvio.stream

import android.os.SystemClock.elapsedRealtime
import android.util.Log
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import kotlinx.coroutines.delay

/** Copied only into the disposable CI debug build. Never accepts caller URLs. */
@Composable
internal fun V61LocalPlayer() {
    val c = LocalContext.current
    remember {
        check(BuildConfig.DEBUG && c.packageName == "tv.blofy.player.v2.stream.test")
        AppSettings.init(c); WatchStore.init(c); History.init(c); Library.init(c)
        QualityStore.init(c); PrivateCats.init(c); PlaybackPrefs.init(c); PlayerSync.init(c)
        AudioLevel.init(c); DeadLinks.init(c); ChannelLists.init(c); Reminders.init(c)
        true
    }
    val cases = remember {
        List(20) { listOf("live", "movie", "episode") }.flatten() + listOf("delayed", "denied")
    }
    var index by remember { mutableIntStateOf(0) }
    var exiting by remember { mutableStateOf(false) }
    val tag = "BLOFY61-TEST"
    if (index == cases.size) {
        LaunchedEffect(Unit) { Log.i(tag, "DONE") }
        return
    }
    val id = index
    val kind = cases[id]
    if (exiting) {
        LaunchedEffect(id) {
            withFrameNanos { }
            if (RemoteHub.player != null || AppNav.playing) {
                Log.e(tag, "FAIL id=$id reason=release")
                return@LaunchedEffect
            }
            Log.i(tag, "RELEASE id=$id")
            index++
            exiting = false
        }
        return
    }
    key(id) {
        val start = remember { elapsedRealtime() }
        val request = remember {
            val path = if (kind == "live") "live-$id.m3u8" else "$kind-$id.mp4"
            val ep = if (kind == "episode") 1 else 0
            val resume = when (kind) { "movie" -> 2000L; "episode" -> 4000L; else -> 0L }
            PlayReq("Local $kind", "http://127.0.0.1:18761/$path", "offline-qa-$id",
                kind == "live", resume, season = ep, episode = ep)
        }
        var ready by remember { mutableStateOf(false) }
        PlayerScreen(request, emptyList(), emptyList()) {
            if (ready && index == id) exiting = true
        }
        LaunchedEffect(id) {
            val player = RemoteHub.player
            if (player == null) {
                Log.e(tag, "FAIL id=$id reason=no_player")
                return@LaunchedEffect
            }
            var frame = -1L
            var status = 0
            var failed = false
            val listener = object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    if (frame < 0) frame = elapsedRealtime() - start
                }
                override fun onPlayerError(error: PlaybackException) {
                    failed = true
                    status = generateSequence<Throwable>(error) { it.cause }.take(12)
                        .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                        .firstOrNull()?.responseCode ?: 0
                }
            }
            player.addListener(listener)
            try {
                // ExoPlayer currentPosition is relative to a sliding HLS window.
                val window = Timeline.Window()
                fun positionMs():Long {
                    val relative = player.currentPosition
                    val timeline = player.currentTimeline
                    if (kind != "live" || timeline.isEmpty) return relative
                    return relative + timeline.getWindow(player.currentMediaItemIndex, window).positionInFirstPeriodMs
                }
                var baseline = -1L
                while (elapsedRealtime() - start < 20_000L && !failed && RemoteHub.player === player) {
                    if (frame >= 0 && player.isPlaying) {
                        if (baseline < 0) baseline = positionMs()
                        if (positionMs() - baseline >= 350L) break
                    }
                    delay(40)
                }
                val ok = if (kind == "denied") {
                    delay(2500)
                    failed && status == 403 && frame < 0
                } else {
                    !failed && frame >= 0 && baseline >= request.startMs - 100L && baseline >= 0 &&
                        player.isPlaying && positionMs() - baseline >= 350L
                }
                if (!ok || RemoteHub.player !== player) {
                    Log.e(tag, "MISS id=$id kind=$kind frame=$frame status=$status baseline=$baseline now=${positionMs()} relative=${player.currentPosition} state=${player.playbackState} ready=${player.playWhenReady} playing=${player.isPlaying} suppress=${player.playbackSuppressionReason}")
                    exiting = true
                    return@LaunchedEffect
                }
                ready = true
                Log.i(tag, "PASS id=$id kind=$kind frame=$frame status=$status")
                // Real Android BACK events drive the first live → movie → episode sequence.
                if (id >= 3) exiting = true
            } finally {
                player.removeListener(listener)
            }
        }
    }
}
