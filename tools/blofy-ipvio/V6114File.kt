package com.ipvio.stream

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.io.File
import java.io.FileDescriptor
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

// The whole debug app runs in an emulator without external network interfaces.
// Use a valid MP4 plus a legal free atom with reproducible, nonperiodic bytes.
// This makes bad offsets detectable even far beyond Media3's and FUSE's caches.
private const val FILE_SIZE = 8 * 1024 * 1024 + 389
private const val SEQUENTIAL = 512 * 1024 + 173
private const val REVOKED_OFFSET = 4 * 1024 * 1024 + 137

private fun fixtureBytes(c: MainActivity, mode: String): ByteArray {
    if (mode == "invalid") return ("<html><body>Not a movie</body></html>".repeat(4096)).toByteArray()
    val source = c.assets.open("offline-test.mp4").use { it.readBytes() }
    check(source.size in 512..(FILE_SIZE - 8))
    check(String(source, 4, 4, Charsets.US_ASCII) == "ftyp")
    val bytes = ByteArray(FILE_SIZE)
    java.util.Random(6114L).nextBytes(bytes)
    ByteBuffer.wrap(bytes).put(source).putInt(FILE_SIZE - source.size).put("free".toByteArray())
    return bytes
}

private class FileHttp(val mode: String, val bytes: ByteArray) : java.io.Closeable {
    private val listener = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    private val authority = "127.0.0.1:" + listener.localPort
    private val base = "http://$authority"
    val route = "$base/get.php?username=test&password=test&type=m3u_plus&output=ts"
    val url = "$base/movie/test/test/6114.mp4"
    val gets = AtomicInteger()
    val ranges = AtomicInteger()
    val sent = AtomicLong()
    val firstOffset = AtomicLong(-1)
    val maxOffset = AtomicLong(-1)
    @Volatile var rejected = false
    private val sockets = ConcurrentHashMap<Socket, Boolean>()
    val pending get() = sockets.size

    init {
        thread(name="qa-range-server", isDaemon=true) {
            while (!listener.isClosed) {
                try {
                    val client = listener.accept()
                    sockets[client] = true
                    thread(name="qa-range-reply", isDaemon=true) {
                        try {
                            client.use { serve(it) }
                        } catch (_: java.io.IOException) {
                            // A seek or close can interrupt an in-flight range.
                        } catch (_: Exception) {
                            rejected = true
                        } finally { sockets.remove(client) }
                    }
                } catch (_: java.io.IOException) {
                    if (!listener.isClosed) rejected = true
                }
            }
        }
    }

    private fun serve(s: Socket) {
        s.soTimeout = 4000
        val input = s.getInputStream().bufferedReader(Charsets.US_ASCII)
        val line = input.readLine() ?: return
        check(line.startsWith("GET /movie/test/test/6114.mp4 HTTP/1."))
        var range: String? = null
        var host = ""
        while (true) {
            val h = input.readLine() ?: return
            if (h.isEmpty()) break
            when (h.substringBefore(':').lowercase()) {
                "authorization", "cookie" -> error("Unexpected credentials")
                "host" -> host = h.substringAfter(':').trim()
                "range" -> range = h.substringAfter(':').trim()
            }
        }
        check(host == authority)
        val spec = range?.let { checkNotNull(Regex("""bytes=(\d+)-(\d*)""").matchEntire(it)) }
        val start = spec?.groupValues?.get(1)?.toInt() ?: 0
        val last = minOf(spec?.groupValues?.get(2)?.toIntOrNull() ?: bytes.lastIndex, bytes.lastIndex)
        val out = s.getOutputStream()
        check(gets.incrementAndGet() <= 128)
        firstOffset.compareAndSet(-1, start.toLong())
        maxOffset.updateAndGet { maxOf(it, start.toLong()) }
        if (start >= bytes.size) {
            out.write(("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */" + bytes.size +
                "\r\nConnection: close\r\nContent-Length: 0\r\n\r\n").toByteArray())
            out.flush()
            return
        }
        check(start in 0..last)
        if (start > 0) ranges.incrementAndGet()
        val header = buildString {
            if (spec == null) append("HTTP/1.1 200 OK\r\n") else {
                append("HTTP/1.1 206 Partial Content\r\n")
                // Keep a plausible 206 and body length, but lie about the total file size.
                val total = if (mode == "bad_range" && start > 0) bytes.size + 1 else bytes.size
                append("Content-Range: bytes $start-$last/$total\r\n")
            }
            // Even the error document claims to be MP4. Never rely on MIME alone.
            append("Content-Type: video/mp4\r\nAccept-Ranges: bytes\r\n")
            append("Content-Length: " + (last - start + 1) + "\r\n")
            append("Connection: close\r\nCache-Control: no-store\r\n\r\n")
        }
        out.write(header.toByteArray(Charsets.US_ASCII))
        var at = start
        while (at <= last) {
            val n = minOf(32768, last - at + 1)
            out.write(bytes, at, n)
            sent.addAndGet(n.toLong())
            at += n
        }
        out.flush()
    }

    fun evidence() = "CASE=$mode HTTP_GET=" + gets.get() + " NONZERO_RANGES=" + ranges.get() +
        " FIRST_OFFSET=" + firstOffset.get() + " MAX_OFFSET=" + maxOffset.get() +
        " HTTP_SENT=" + sent.get() + " REJECTED=$rejected PENDING=$pending"

    override fun close() {
        runCatching { listener.close() }
        sockets.keys.forEach { socket -> runCatching { socket.close() } }
    }
}

private class FileCheck(val c: MainActivity, val server: FileHttp) {
    private val req = PlayReq("QA movie", server.url, "qa-file-6114", false, 0L)
    private val trace = req.beginAttempt(BlofyDecoder.VLC_SW)
    var phase = "seed"
    private var checked = 0

    private fun exact(fd: FileDescriptor, offset: Int, length: Int) {
        val block = ByteArray(16397)
        var done = 0
        while (done < length) {
            val n = Os.read(fd, block, 0, minOf(block.size, length - done))
            check(n > 0)
            for (i in 0 until n) check(block[i] == server.bytes[offset + done + i])
            done += n
            checked += n
        }
    }

    private fun seek(fd: FileDescriptor, at: Int) {
        check(Os.lseek(fd, at.toLong(), OsConstants.SEEK_SET) == at.toLong())
    }

    private fun exercise(fd: FileDescriptor): String {
        phase = "sequential"
        check(Os.lseek(fd, 0L, OsConstants.SEEK_CUR) == 0L)
        exact(fd, 0, SEQUENTIAL)
        check(Os.lseek(fd, 0L, OsConstants.SEEK_CUR) == SEQUENTIAL.toLong())
        phase = "seek"
        // Alternate forwards and backwards, use unaligned starts and cross 128 KiB boundaries.
        val offsets = listOf(6 * 1024 * 1024 + 123, 1024 * 1024 - 53, 5 * 1024 * 1024 - 701, 29)
        for (offset in offsets) {
            seek(fd, offset)
            exact(fd, offset, 148337)
        }
        phase = "eof"
        check(Os.lseek(fd, -997L, OsConstants.SEEK_END) == FILE_SIZE - 997L)
        exact(fd, FILE_SIZE - 997, 997)
        check(Os.read(fd, ByteArray(32), 0, 32) == 0)
        seek(fd, 0)
        exact(fd, 0, 4097)
        check(server.ranges.get() >= 2 && server.maxOffset.get() >= 5L * 1024 * 1024)
        return "SEQUENTIAL=$SEQUENTIAL SEEKS=6 EXACT_BYTES=$checked EOF=1"
    }

    private suspend fun deny(proxy: BlofyMediaFile, fd: FileDescriptor): String {
        phase = "first-read"
        exact(fd, 0, 8193)
        // Settle any sequential read-ahead before taking the counters.
        delay(250)
        check(proxy.alive)
        val count = server.gets.get()
        val read = trace.bytes.get()
        check(read in 8193L until REVOKED_OFFSET.toLong())
        val revoked = server.mode == "revoke"
        if (revoked) withContext(Dispatchers.Main.immediate) { PlaylistStore.qa6114Revoke(c) }
        phase = if (revoked) "owner-revoked" else "bad-range"
        // A new uncached offset must fail at the descriptor, with no bytes
        // returned, and ownership loss must prevent even the HTTP request.
        val errno = try {
            seek(fd, REVOKED_OFFSET)
            Os.read(fd, ByteArray(4096), 0, 4096)
            error("Read did not fail")
        } catch (e: ErrnoException) { e.errno }
        check(errno in setOf(OsConstants.EACCES, OsConstants.EPERM, OsConstants.EIO))
        check(!proxy.alive && trace.bytes.get() == read)
        val extra = server.gets.get() - count
        check(extra == if (revoked) 0 else 1)
        return "EXACT_BYTES=$checked ERRNO=$errno EXTRA_GET=$extra EXTRA_READ=0 " +
            if (revoked) "REVOKED=1" else "BAD_RANGE_BLOCKED=1"
    }

    suspend fun run(): String {
        withContext(Dispatchers.Main.immediate) {
            PlaylistStore.qa6114Install(c, server.route, Item(req.itemId, Kind.MOVIE, req.title, null, req.url, null, "QA"))
        }
        phase = "eligible"
        check(BlofyMediaFile.eligible(req, false))
        check(!BlofyMediaFile.eligible(req.copy(live = true), false))
        check(!BlofyMediaFile.eligible(req, true))
        check(!BlofyMediaFile.eligible(req.copy(url = req.url.removeSuffix("mp4") + "m3u8"), false))
        phase = "open"
        val file = BlofyMediaFile.open(c, req, trace, false)
        val proof = if (server.mode == "invalid") {
            file?.close()
            check(file == null)
            "INVALID_REJECTED=1"
        } else {
            val proxy = checkNotNull(file)
            val fd = proxy.descriptor
            val proof = try {
                phase = "stat"
                check(fd.valid() && proxy.alive && Os.fstat(fd).st_size == FILE_SIZE.toLong())
                if (server.mode == "seek") exercise(fd) else deny(proxy, fd)
            } finally {
                proxy.close()
                proxy.close()
            }
            phase = "close"
            withTimeout(5000L) { while (fd.valid()) delay(40) }
            check(!proxy.alive)
            proof + " FD_SIZE=$FILE_SIZE CLOSED=1"
        }
        phase = "cleanup"
        withTimeout(5000L) { while (server.pending != 0) delay(40) }
        check(!server.rejected && server.gets.get() > 0 && server.firstOffset.get() == 0L)
        check(server.sent.get() > 0 && trace.bytes.get() > 0)
        trace.released()
        val observed = trace.report()
        check("cause=NONE" in observed && "openMs=-1" !in observed && "byteMs=-1" !in observed)
        return "FILE_CHECK_PASS=1 ELIGIBILITY=1 $proof GUARDED_BYTES=" + trace.bytes.get()
    }
}

@Composable
internal fun V6114File(c: MainActivity) {
    remember {
        check(BuildConfig.DEBUG && c.packageName == "tv.blofy.player.v2.stream.test")
        General.setLang(c, "ar")
        AppSettings.init(c); WatchStore.init(c); History.init(c); Library.init(c)
        QualityStore.init(c); PrivateCats.init(c); PlaybackPrefs.init(c); PlayerSync.init(c)
        AudioLevel.init(c); DeadLinks.init(c); ChannelLists.init(c); Reminders.init(c)
        Look.motionChoice = 2
        true
    }
    BrandMark()
    LaunchedEffect(Unit) {
        var loop: FileHttp? = null
        var probe: FileCheck? = null
        val report = try {
            withTimeout(18000L) { while (!BlofyLaunch.dismissed || !c.hasWindowFocus()) delay(100) }
            withTimeout(45000L) {
                withContext(Dispatchers.IO) {
                    val mode = listOf("seek", "revoke", "invalid", "bad_range").single { File(c.filesDir, "qa_case_"+it).exists() }
                    val fixture = FileHttp(mode, fixtureBytes(c, mode))
                    loop = fixture
                    val test = FileCheck(c, fixture)
                    probe = test
                    test.run()
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            "FAILED_FILE_" + probe?.phase + "_" + e.javaClass.simpleName +
                " line=" + e.stackTrace.firstOrNull { it.fileName == "V6114File.kt" }?.lineNumber +
                " errno=" + (e as? ErrnoException)?.errno
        } finally { loop?.close() }
        val pending = File(c.filesDir, "qa_pending")
        pending.writeText(report + " " + loop?.evidence())
        check(pending.renameTo(File(c.filesDir, "qa_player")))
    }
}
