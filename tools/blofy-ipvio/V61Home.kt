package com.ipvio.stream

import android.os.SystemClock.elapsedRealtime
import android.view.KeyEvent
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import java.io.File
import kotlinx.coroutines.*

/** CI debug only. The fixture and scores are synthetic, read by the actual home screen. */
private class ShelfProbe {
    var start = 0L
    var drawn = -1L
    var first: FocusRequester? = null
    var focus = -1
}

private val ActiveShelf = staticCompositionLocalOf<ShelfProbe?> { null }

@Composable
internal fun Modifier.monitorHomeCard(kind: Kind, index: Int, anchor: FocusRequester): Modifier {
    val probe = ActiveShelf.current ?: return this
    if (kind != Kind.MOVIE) return this
    var visible by remember { mutableStateOf(false) }
    return this.onGloballyPositioned {
        val bounds = it.boundsInWindow()
        visible = bounds.width > 10f && bounds.height > 10f
    }.onFocusChanged {
        if (it.isFocused) probe.focus = index else if (probe.focus == index) probe.focus = -1
    }.drawWithContent {
        drawContent()
        if (index == 0 && visible && size.width > 10 && size.height > 10) {
            probe.first = anchor
            if (probe.drawn < 0) probe.drawn = elapsedRealtime() - probe.start
        }
    }
}

@Composable
internal fun V61Home(activity: MainActivity) {
    var current by remember { mutableStateOf<ShelfProbe?>(null) }
    current?.let { trial ->
        key(trial) {
            val states = remember { List(11) { LazyListState(if (it == 0) 1 else 0) } }
            CompositionLocalProvider(ActiveShelf provides trial, LocalLayoutDirection provides LayoutDirection.Rtl) {
                HomeScreen(0, {}, states, {}, {}, { _, _ -> }, {}, {}, {})
            }
        }
    }
    LaunchedEffect(Unit) {
        val c = activity
        check(BuildConfig.DEBUG && c.packageName == "tv.blofy.player.v2.stream.test")
        val out = File(c.filesDir, "qa_home")
        val cache = File(c.filesDir, "qa_home.cache")
        val route = "file:///qa-home"
        fun keyPress(code: Int) {
            c.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            c.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        suspend fun awaitState(timeout: Long = 2_500L, check: () -> Boolean) = withTimeout(timeout) {
            while (!check()) withFrameNanos {}
        }
        var step = "setup"
        try {
            AppSettings.init(c); WatchStore.init(c); History.init(c); Library.init(c)
            QualityStore.init(c); PrivateCats.init(c); PlaybackPrefs.init(c); PlayerSync.init(c)
            AudioLevel.init(c); DeadLinks.init(c); ChannelLists.init(c); Reminders.init(c)
            DemoMode.enter()
            HomeFlags.heroDone = true
            withContext(Dispatchers.IO) {
                val rows = List(1200) { n ->
                    val kind = if (n % 2 == 0) Kind.MOVIE else Kind.SERIES
                    val item = Item("qa-$n", kind, "Sample $n", 2018, "", null, "Group", tmdb = n + 1)
                    if (n < 240) MetaRepo.memPut(item.mk, Meta(n + 1, kind == Kind.SERIES,
                        null, null, null, 9.9 - n / 100.0, "2018", checked = true))
                    item
                }
                cache.outputStream().buffered().use {
                    PlaylistCacheIO.write(it, route, rows, emptyList(), emptyMap())
                }
            }
            repeat(20) { sample ->
                step = "cache"
                clearHomeCache()
                PlaylistStore.clearDemo()
                val trial = ShelfProbe()
                trial.start = elapsedRealtime()
                val loaded = withContext(Dispatchers.IO) {
                    cache.inputStream().buffered().use {
                        checkNotNull(PlaylistCacheIO.read(it, route, emptySet())).items
                    }
                }
                check(loaded.size == 1200)
                PlaylistStore.showDemo(loaded)
                current = trial
                step = "draw"
                awaitState(10_000L) { trial.drawn >= 0 }
                var forward = -1L
                var reverse = -1L
                try {
                    step = "focus"
                    awaitState { trial.focus == 0 || runCatching { trial.first?.requestFocus() == true }.getOrDefault(false) }
                    awaitState { trial.focus == 0 }
                    delay(180)
                    step = "left"
                    val before = elapsedRealtime()
                    keyPress(KeyEvent.KEYCODE_DPAD_LEFT)
                    awaitState { trial.focus == 1 }
                    forward = elapsedRealtime() - before
                    delay(180)
                    step = "right"
                    val back = elapsedRealtime()
                    keyPress(KeyEvent.KEYCODE_DPAD_RIGHT)
                    awaitState { trial.focus == 0 }
                    reverse = elapsedRealtime() - back
                    delay(100)
                    if (trial.focus != 0) reverse = -1L
                } catch (_: TimeoutCancellationException) {
                    out.appendText("MISS $sample $step\n")
                }
                out.appendText("READING $sample ${trial.drawn} $forward $reverse\n")
                current = null
                repeat(3) { withFrameNanos {} }
            }
            out.appendText("DONE\n")
        } catch (e: Exception) {
            out.appendText("FAILED $step\n")
        }
    }
}
