package com.ipvio.stream

import android.content.Context
import android.os.SystemClock.elapsedRealtime
import android.util.Log
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import kotlinx.coroutines.*
import java.io.IOException

private const val TV_TAG = "BLOFY61-TV"
private const val MEDIA = "http://127.0.0.1:18762/"
private const val ROWS = 295049
private const val DB = 6100182

/** Staging and SQL reads use the app's actual Android SQLite path, isolated in the debug package. */
private suspend fun stageWhileReading(c: Context) = withContext(Dispatchers.IO) {
    val file = CatalogDb.file(c, DB)
    val generation = CatalogGeneration(listOf(file, Catalog.keysFile(c, DB)))
    fun build(count: Int, stage: Boolean): Long {
        val writer = checkNotNull(CatalogWriter.start(c, DB, dbMode = true))
        try {
            repeat(count) { n ->
                writer.sink(Item("qa$n", Kind.MOVIE, "QA Film $n", 1990 + n % 35,
                    MEDIA + "synthetic/$n.mp4", null, "QA ${n % 445}", lang="en", added=n.toLong()+1))
            }
            val parsed = ParsedPlaylist(emptyList(), emptyList(), counts=mapOf("en" to count),
                report=ParseReport(entries=count))
            check(writer.finish(parsed, emptySet(), emptyList(), all=true, stage=stage))
            return writer.stamp
        } finally {
            writer.abort()
        }
    }
    fun read(cat: Catalog, count: Int, offset: Int) {
        check(cat.count(Kind.MOVIE) == count && cat.categories(Kind.MOVIE).size == 445)
        val page = checkNotNull(cat.pageAt(Kind.MOVIE, null, CatalogLogic.Sort.TITLE, false, offset))
        check(page.rows.isNotEmpty() && page.rows.all { it.id.startsWith("qa") })
    }
    val seed = build(1024, false)
    val old = checkNotNull(Catalog.get(c, DB))
    read(old, 1024, 0)
    val rejected = build(2048, true)
    try {
        Catalog.replace(file) {
            generation.publish(rejected, 2) { throw IOException("synthetic rollback") }
        }
        error("rollback did not happen")
    } catch (e: IOException) {
        check(e.message == "synthetic rollback" && !generation.pending)
    }
    check(Catalog.get(c, DB)?.counts?.keysStamp == seed)
    val started = elapsedRealtime()
    val staged = async(Dispatchers.IO) { build(ROWS, true) }
    var pages = 0
    var maxPageMs = 0L
    while (!staged.isCompleted) {
        val start = elapsedRealtime()
        read(old, 1024, pages * 37 % 1000)
        maxPageMs = maxOf(maxPageMs, elapsedRealtime() - start)
        pages++
        delay(100)
    }
    val stamp = staged.await()
    check(pages > 0)
    Catalog.staged(CatalogDb.tmpFile(c, DB), stamp) { read(it, ROWS, ROWS - 30) }
    read(old, 1024, 0)
    Catalog.replace(file) {
        generation.publish(stamp, 2) {
            check(Catalog.get(c, DB)?.counts?.keysStamp == stamp)
        }
    }
    val published = checkNotNull(Catalog.get(c, DB))
    repeat(20) { read(published, ROWS, it * 14500) }
    Log.i(TV_TAG, "CATALOG rows=$ROWS oldPages=$pages maxOldPageMs=$maxPageMs newPages=20 rollback=ok elapsedMs=${elapsedRealtime()-started}")
}

@Composable
internal fun V61TvSoak() {
    val c = LocalContext.current
    remember {
        check(BuildConfig.DEBUG && c.packageName == "tv.blofy.player.v2.stream.test")
        AppSettings.init(c); WatchStore.init(c); History.init(c); Library.init(c)
        QualityStore.init(c); PrivateCats.init(c); PlaybackPrefs.init(c); PlayerSync.init(c)
        AudioLevel.init(c); DeadLinks.init(c); ChannelLists.init(c); Reminders.init(c)
        true
    }
    var index by remember { mutableIntStateOf(0) }
    var exiting by remember { mutableStateOf(false) }
    var saved by remember { mutableLongStateOf(0L) }
    val id = index
    if (id == 3) {
        LaunchedEffect(Unit) { Log.i(TV_TAG, "DONE") }
        return
    }
    if (exiting) {
        LaunchedEffect(id) {
            withFrameNanos { }
            if (RemoteHub.player != null || AppNav.playing) {
                Log.e(TV_TAG, "FAIL id=$id reason=release")
                return@LaunchedEffect
            }
            if (id == 1) {
                WatchStore.reload(c)
                saved = WatchStore.entries.firstOrNull { it.itemId == "qa-recovery" }?.pos ?: 0L
                if (saved < 43000L || saved >= 70000L) {
                    Log.e(TV_TAG, "FAIL reason=progress savedMs=$saved")
                    return@LaunchedEffect
                }
                Log.i(TV_TAG, "CHECKPOINT savedMs=$saved")
            }
            index++
            exiting = false
        }
        return
    }
    key(id) {
        val kind = listOf("steady", "recovery", "resume")[id]
        val start = remember { elapsedRealtime() }
        val request = remember {
            val path = if (id == 0) "steady.mp4" else "recovery.m3u8"
            val item = if (id == 0) "qa-steady" else "qa-recovery"
            PlayReq("Local $kind", MEDIA + path, item, false, when (id) { 0 -> 0L; 1 -> 32000L; else -> saved })
        }
        PlayerScreen(request, emptyList(), emptyList()) { Log.e(TV_TAG, "FAIL unexpected_back") }
        LaunchedEffect(id) {
            val player = RemoteHub.player
            if (player == null) {
                Log.e(TV_TAG, "FAIL id=$id reason=no_player")
                return@LaunchedEffect
            }
            var frame = -1L
            var failures = 0
            var rebuffer = 0
            var firstPlaying = false
            val listener = object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    if (frame < 0) frame = elapsedRealtime() - start
                }
                override fun onPlayerError(error: PlaybackException) {
                    failures++
                    Log.i(TV_TAG, "ERROR id=$id afterFrame=${frame >= 0} code=${error.errorCode}")
                }
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_BUFFERING && firstPlaying) rebuffer++
                }
            }
            player.addListener(listener)
            try {
                withTimeout(30000L) {
                    while (frame < 0 || !player.isPlaying) delay(50)
                }
                firstPlaying = true
                val baseline = player.currentPosition
                check(baseline >= request.startMs - 1000L && baseline <= request.startMs + 3000L)
                val t0 = elapsedRealtime()
                var lastBeat = t0
                var lastProgress = t0
                var lastPos = baseline
                var maxGap = 0L
                var over500 = 0
                var nextLog = 30000L
                val work = if (id == 0) async { stageWhileReading(c.applicationContext) } else null
                while (true) {
                    delay(100)
                    val now = elapsedRealtime()
                    val gap = now - lastBeat
                    maxGap = maxOf(maxGap, gap)
                    if (gap > 500L) over500++
                    lastBeat = now
                    val pos = player.currentPosition
                    if (pos > lastPos) lastProgress = now
                    lastPos = pos
                    check(RemoteHub.player === player)
                    check(now - lastProgress < (if (id == 1) 20000L else 5000L))
                    check(now - t0 < (if (id == 0) 650000L else 60000L))
                    if (now-t0 >= nextLog) {
                        Log.i(TV_TAG, "BEAT id=$id elapsedMs=${now-t0} posMs=$pos maxGapMs=$maxGap over500=$over500")
                        nextLog += 30000L
                    }
                    if (id == 0 && now-t0 >= 600000L && pos-baseline >= 600000L) break
                    if (id == 1 && pos >= 44000L) break
                    if (id == 2 && pos - baseline >= 2200L) break
                }
                check(work == null || work.isCompleted)
                work?.await()
                Log.i(TV_TAG, "RESULT $kind frameMs=$frame elapsedMs=${elapsedRealtime()-t0} baselineMs=$baseline endMs=$lastPos maxHeartbeatMs=$maxGap over500=$over500 rebuffer=$rebuffer errors=$failures")
                if (id == 0) check(failures == 0 && rebuffer == 0 && over500 == 0)
                if (id == 1) check(failures <= 1)
                if (id == 2) check(failures == 0)
                Log.i(TV_TAG, "PASS $kind progressMs=${lastPos-baseline}")
                exiting = true
            } catch (e: Exception) {
                val line = e.stackTrace.firstOrNull { it.fileName == "V61TvSoak.kt" }?.lineNumber
                Log.e(TV_TAG, "FAIL id=$id type=${e.javaClass.simpleName} line=$line")
            } finally {
                player.removeListener(listener)
            }
        }
    }
}
