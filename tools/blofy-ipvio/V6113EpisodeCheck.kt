package com.ipvio.stream

import androidx.compose.runtime.*
import androidx.media3.common.Player
import kotlinx.coroutines.*
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** In-memory provider in a disposable debug APK. One cold series lookup must
 * precede a single media 404, then one uncached lookup for that same series. */
private class EpisodeFixture(private val bytes: ByteArray, val mode: String) : java.io.Closeable {
    private val listener = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    private val authority = "127.0.0.1:" + listener.localPort
    private val base = "http://$authority"
    val route = "$base/get.php?username=test&password=test&type=m3u_plus&output=ts"
    val placeholder = "$base/series/test/test/1234.xtser"
    val stale = "$base/series/test/test/98.mp4"
    val fresh = "$base/series/test/test/99.mp4"
    val changed = mode == "changed"
    val api = AtomicInteger()
    val refresh = AtomicInteger()
    val staleGets = AtomicInteger()
    val newGets = AtomicInteger()
    val sent = AtomicInteger()
    @Volatile var rejected = false
    @Volatile private var active: Socket? = null
    private val worker = thread(name="qa-episode", isDaemon=true) {
        while (!listener.isClosed) {
            try {
                listener.accept().use { socket ->
                    active = socket
                    socket.soTimeout = 4000
                    socket.tcpNoDelay = true
                    serve(socket)
                }
            } catch (_: java.io.IOException) {
                // The player can cancel a range read during release.
            } catch (_: Exception) {
                rejected = true
            } finally { active = null }
        }
    }

    private fun serve(s: Socket) {
        val input = s.getInputStream().bufferedReader(Charsets.US_ASCII)
        val line = input.readLine() ?: return
        check(line.startsWith("GET "))
        val target = line.substringAfter(' ').substringBefore(' ')
        var range: String? = null
        var host = ""
        var cache = ""
        while (true) {
            val h = input.readLine() ?: return
            if (h.isEmpty()) break
            when (h.substringBefore(':').lowercase()) {
                "authorization", "cookie" -> error("Unexpected credentials")
                "host" -> host = h.substringAfter(':').trim()
                "range" -> range = h.substringAfter(':').trim()
                "cache-control" -> cache = h.substringAfter(':').trim()
            }
        }
        check(host == authority)
        val out = s.getOutputStream()
        fun reply(code: String, mime: String, size: Int, extra: String = "") {
            out.write(("HTTP/1.1 $code\r\nContent-Type: $mime\r\nContent-Length: $size\r\n" +
                extra + "Connection: close\r\nCache-Control: no-store\r\n\r\n").toByteArray(Charsets.US_ASCII))
        }
        when (target) {
            "/player_api.php?username=test&password=test&action=get_series_info&series_id=1234" -> {
                val n = api.incrementAndGet()
                check(n in 1..2 && staleGets.get() == n - 1 && newGets.get() == 0)
                if (n == 2) {
                    check(cache.contains("no-cache") && cache.contains("no-store"))
                    refresh.incrementAndGet()
                }
                val row = if (changed && n == 2) 99 else 98
                val json = """{"episodes":{"1":[{"id":"$row","season":1,"episode_num":2,"container_extension":"mp4","title":"Episode 2"}]}}"""
                val body = json.toByteArray()
                reply("200 OK", "application/json", body.size)
                out.write(body)
            }
            "/series/test/test/98.mp4" -> {
                check(staleGets.incrementAndGet() == 1 && api.get() == 1)
                reply("404 Not Found", "text/plain", 0)
            }
            "/series/test/test/99.mp4" -> {
                newGets.incrementAndGet()
                check(changed && refresh.get() == 1)
                val raw = range?.substringAfter("bytes=")
                val start = raw?.substringBefore('-')?.toIntOrNull() ?: 0
                val last = minOf(raw?.substringAfter('-')?.toIntOrNull() ?: bytes.lastIndex, bytes.lastIndex)
                check(start in 0..last)
                val extra = "Accept-Ranges: bytes\r\n" + if (range == null) ""
                    else "Content-Range: bytes $start-$last/" + bytes.size + "\r\n"
                reply(if (range == null) "200 OK" else "206 Partial Content", "video/mp4", last-start+1, extra)
                out.write(bytes, start, last-start+1)
                sent.addAndGet(last-start+1)
            }
            else -> error("Unrecognized route")
        }
        out.flush()
    }

    fun evidence() = "CASE=$mode API_GET=" + api.get() + " REFRESH_COUNT=" + refresh.get() +
        " STALE_GET=" + staleGets.get() + " NEW_GET=" + newGets.get() + " SENT_BYTES=" + sent.get() +
        " REJECTED=$rejected"

    override fun close() {
        runCatching { listener.close() }
        runCatching { active?.close() }
        worker.interrupt()
    }
}

// Set only by a SideEffect alongside the rendered retry label in the disposable debug copy.
internal var qa6113TerminalShown = false

private class EpisodeScenario(val loop: EpisodeFixture, val owner: BlofyDetailOwner, val stub: Item, val loaded: Item)

@Composable
internal fun V6113EpisodeCheck(c: MainActivity) {
    remember {
        check(BuildConfig.DEBUG && c.packageName == "tv.blofy.player.v2.stream.test")
        General.setLang(c,"ar")
        AppSettings.init(c); WatchStore.init(c); History.init(c); Library.init(c)
        QualityStore.init(c); PrivateCats.init(c); PlaybackPrefs.init(c); PlayerSync.init(c)
        AudioLevel.init(c); DeadLinks.init(c); ChannelLists.init(c); Reminders.init(c)
        Look.motionChoice = 2
        true
    }
    var scenario by remember { mutableStateOf<EpisodeScenario?>(null) }
    var result by remember { mutableStateOf("") }
    val current = scenario
    if (current == null) BrandMark() else EpisodeProbe(c, current) { result = it }
    LaunchedEffect(Unit) {
        val file = File(c.filesDir, "qa_player")
        var service: EpisodeFixture? = null
        try {
            withTimeout(18000L) { while (!BlofyLaunch.dismissed || !c.hasWindowFocus()) delay(100) }
            val loop = withContext(Dispatchers.IO) {
                val movie = c.assets.open("offline-test.mp4").use { it.readBytes() }
                check(movie.size > 512)
                val mode = listOf("changed","unchanged").single { File(c.filesDir, "qa_case_"+it).exists() }
                EpisodeFixture(movie, mode)
            }
            service = loop
            val stub = Item("qa-series-1234", Kind.SERIES, "QA Series", null, "", null, "QA",
                episodes = listOf(Episode(1, 1, "Episode 1", loop.placeholder)))
            PlaylistStore.qa6113Install(c, loop.route, stub)
            val owner = BlofyDetailOwner.capture()
            check(!LazySeries.loaded(stub) && !PlaylistStore.catalogBusy && owner.current())
            val loaded = checkNotNull(withTimeout(12000L) { LazySeries.load(c,stub) })
            val episode = loaded.episodes.single()
            check(episode.url == loop.stale && episode.season == 1 && episode.num == 2)
            check(LazySeries.full(stub) === loaded && loop.api.get() == 1 && loop.staleGets.get() == 0)
            scenario = EpisodeScenario(loop,owner,stub,loaded)
            withTimeout(43000L) { while (result.isEmpty()) delay(100) }
            file.writeText(result + " " + loop.evidence())
        } catch (e: Exception) {
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            file.writeText("FAILED_FIXTURE_" + e.javaClass.simpleName +
                " line=" + e.stackTrace.firstOrNull { it.fileName == "V6113EpisodeCheck.kt" }?.lineNumber +
                " " + service?.evidence())
        } finally { service?.close() }
    }
}

@Composable
private fun EpisodeProbe(c: MainActivity, scenario: EpisodeScenario, onResult: (String) -> Unit) {
    val loop = scenario.loop
    val loaded = scenario.loaded
    val req = remember {
        PlayReq(loaded.title + " S1E2",loaded.episodes.single().url,loaded.id,false,0L,season=1,episode=2)
    }
    var visible by remember { mutableStateOf(true) }
    var unexpectedlyClosed by remember { mutableStateOf(false) }
    if (visible) PlayerScreen(req, emptyList(), emptyList(), seriesItem=loaded, onBack={ unexpectedlyClosed = true })
    LaunchedEffect(Unit) {
        var phase = "mount"
        val previousXray = BlofyUiAudio.autoXray
        fun traces() = BlofyHealth.report(c).lineSequence().filter { it.startsWith("id=") }
            .map { line ->
                check(line.contains(" EPISODE MEDIA3 "))
                line.split(' ').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
            }.toList()
        try {
            BlofyUiAudio.setAutoXray(c, false)
            val evidence = withTimeout(35000L) {
                while (RemoteHub.player == null || !AppNav.playing) delay(30)
                val p = checkNotNull(RemoteHub.player)
                fun active() {
                    check(RemoteHub.player === p && AppNav.playing && !unexpectedlyClosed && !loop.rejected)
                    check(scenario.owner.current() && PlaylistStore.savedUrl(c) == loop.route)
                }
                phase = "refresh"
                while (loop.refresh.get() < 1) { active(); delay(35) }
                var progress = 0L
                var stable = 0L
                var size = "none"
                if (loop.changed) {
                    phase = "play"
                    while (!p.isPlaying || p.currentPosition < 180L || p.videoSize.width <= 0 ||
                        p.videoSize.height <= 0 || !c.hasWindowFocus()) { active(); delay(35) }
                    check(p.currentMediaItem?.localConfiguration?.uri?.toString() == loop.fresh)
                    size = p.videoSize.width.toString() + "x" + p.videoSize.height
                    val at = p.currentPosition
                    File(c.filesDir, "qa_playing").writeText("YES")
                    phase = "progress"
                    while (p.currentPosition < at + 800L) {
                        active()
                        check(p.playerError == null && p.playbackState != Player.STATE_ENDED)
                        delay(40)
                    }
                    progress = p.currentPosition - at
                    check(!qa6113TerminalShown && p.isPlaying && p.playerError == null)
                    check(loop.newGets.get() > 0 && loop.sent.get() > 512)
                } else {
                    phase = "terminal"
                    while (!qa6113TerminalShown) { active(); delay(40) }
                    File(c.filesDir, "qa_terminal").writeText("YES")
                    val at = playbackClockMs()
                    do {
                        active()
                        check(PlaybackRecoveryPolicy.httpStatus(checkNotNull(p.playerError)) == 404)
                        check(!p.isPlaying && p.currentMediaItem?.localConfiguration?.uri?.toString() == loop.stale)
                        check(loop.newGets.get() == 0 && loop.sent.get() == 0)
                        delay(100)
                        stable = playbackClockMs() - at
                    } while (stable < 4500L)
                }
                active()
                phase = "cache"
                val cached = LazySeries.full(scenario.stub).episodes.single()
                check(cached.season == 1 && cached.num == 2)
                check(cached.url == if (loop.changed) loop.fresh else loop.stale)
                val id = checkNotNull(p.currentMediaItem).mediaId.removePrefix("b61-")
                check(id.toLong() > 0L)
                phase = "release"
                visible = false
                while (RemoteHub.player != null || AppNav.playing) delay(40)
                check(!unexpectedlyClosed && !loop.rejected && loop.api.get() == 2 &&
                    loop.staleGets.get() == 1 && loop.refresh.get() == 1)
                phase = "trace"
                val attempts = traces()
                check(attempts.size == if (loop.changed) 2 else 1)
                val first = attempts.first()
                val last = attempts.last()
                check(first["http"] == "404" && first["cause"] == "HTTP" && first["afterFrame"] == "false")
                check(first["frameMs"] == "-1" && first["retries"] == if (loop.changed) "1" else "0")
                val error = first.getValue("errorMs").toLong()
                check(error >= 0L && first.getValue("closeMs").toLong() >= error)
                check(last["id"] == id)
                val frame = last.getValue("frameMs").toLong()
                val release = last.getValue("releasedMs").toLong()
                check(release >= if (loop.changed) frame else error)
                if (loop.changed) {
                    check(last.getValue("id").toLong() > first.getValue("id").toLong())
                    check(last["cause"] == "NONE" && last["retries"] == "0")
                    val opened = last.getValue("openMs").toLong()
                    val response = last.getValue("responseMs").toLong()
                    val firstByte = last.getValue("byteMs").toLong()
                    check(opened >= 0L && response >= opened && firstByte >= response && frame >= firstByte)
                }
                "EPISODE_CHECK_PASS=1 PLAYER_RELEASE_PASS=1 HTTP_404=1 ERROR_MS=$error" +
                    " MEDIA3_ATTEMPTS=" + attempts.size + " CACHE=" + (if (loop.changed) 99 else 98) +
                    " FRAME_MS=$frame PLAYER_SIZE=$size PROGRESS_MS=$progress TERMINAL_MS=$stable RELEASE_MS=$release"
            }
            onResult(evidence)
        } catch (e: Exception) {
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            visible = false
            val summary = runCatching { traces().joinToString(",") { it["cause"] + "/" + it["http"] } }.getOrNull()
            onResult("FAILED_PLAYER_" + phase + "_" + e.javaClass.simpleName +
                " line=" + e.stackTrace.firstOrNull { it.fileName == "V6113EpisodeCheck.kt" }?.lineNumber +
                " faults=" + summary)
        } finally { BlofyUiAudio.setAutoXray(c, previousXray) }
    }
}
