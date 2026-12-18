package com.ipvio.stream

import android.view.KeyEvent
import androidx.compose.runtime.*
import androidx.media3.common.Player
import kotlinx.coroutines.*
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Disposable debug APK only. A real HTTP socket on the emulator's loopback interface. */
private class QaLoopback(val bytes:ByteArray,val zero:Boolean) : java.io.Closeable {
    private val listener=ServerSocket(0,4,InetAddress.getByName("127.0.0.1"))
    val url="http://127.0.0.1:"+listener.localPort+"/offline-test.mp4"
    val count=AtomicInteger()
    val ranges=AtomicInteger()
    val chunks=AtomicInteger()
    val sent=AtomicInteger()
    @Volatile var stalledAt=0L
    @Volatile var stalledMs=0L
    @Volatile var rejected=false
    @Volatile var active:Socket?=null
    private val worker=thread(name="qa-loopback",isDaemon=true){
        while(!listener.isClosed){
            try{
                listener.accept().use{ socket->
                    active=socket
                    socket.soTimeout=4000
                    socket.tcpNoDelay=true
                    serve(socket)
                }
            }catch(_:java.io.IOException){
                // Media3 can close a request early to seek to a different offset.
            }catch(_:Exception){rejected=true}
            finally{active=null}
        }
    }
    private fun serve(s:Socket){
        val input=s.getInputStream().bufferedReader(Charsets.US_ASCII)
        val line=input.readLine()?:return
        val head=line.startsWith("HEAD /offline-test.mp4 ")
        if(!head&&!line.startsWith("GET /offline-test.mp4 ")){rejected=true;return}
        var range:String?=null
        while(true){
            val h=input.readLine()?:return
            if(h.isEmpty())break
            if(h.startsWith("Authorization:",true)||h.startsWith("Cookie:",true)){rejected=true;return}
            if(h.startsWith("Range:",true))range=h.substringAfter(':').trim()
        }
        val raw=range?.substringAfter("bytes=")
        val start=raw?.substringBefore('-')?.toIntOrNull()?:0
        val last=minOf(raw?.substringAfter('-')?.toIntOrNull()?:bytes.lastIndex,bytes.lastIndex)
        val out=s.getOutputStream()
        if(start !in 0..last){
            out.write(("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */"+bytes.size+
                "\r\nConnection: close\r\nContent-Length: 0\r\n\r\n").toByteArray())
            out.flush()
            return
        }
        val header=buildString{
            if(range==null)append("HTTP/1.1 200 OK\r\n")
            else{
                append("HTTP/1.1 206 Partial Content\r\n")
                append("Content-Range: bytes "+start+"-"+last+"/"+bytes.size+"\r\n")
            }
            append("Content-Length: "+(last-start+1)+"\r\n")
            append("Content-Type: video/mp4\r\nConnection: close\r\nAccept-Ranges: bytes\r\nCache-Control: no-store\r\n\r\n")
        }
        val first=!head&&count.incrementAndGet()==1
        if(first)Thread.sleep(330L)
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.flush()
        if(head)return
        if(start>0)ranges.incrementAndGet()
        var pos=start
        fun send(n:Int){
            out.write(bytes,pos,n)
            out.flush()
            pos+=n
            chunks.incrementAndGet()
            sent.addAndGet(n)
        }
        if(first){
            // Freeze the body after a real MP4 prefix, before Media3 can decode a frame.
            if(!zero)send(minOf(32,last-pos+1))
            stalledAt=playbackClockMs()
            Thread.sleep(if(zero)13500L else 2100L)
            stalledMs=playbackClockMs()-stalledAt
            if(zero)return
        }
        val piece=maxOf(64,(last-start+1)/26)
        while(pos<=last){
            send(minOf(piece,last-pos+1))
            if(pos<=last)Thread.sleep(42L)
        }
    }
    fun evidence()="HTTP_GET="+count.get()+" RANGE_RESUMES="+ranges.get()+" STALL_MS="+stalledMs+
        " CHUNKS="+chunks.get()+" SENT_BYTES="+sent.get()+" MOVIE_BYTES="+bytes.size
    override fun close(){
        runCatching{listener.close()}
        runCatching{active?.close()}
        worker.interrupt()
    }
}

@Composable
internal fun V6110Playback(c:MainActivity){
    remember{
        check(BuildConfig.DEBUG&&c.packageName=="tv.blofy.player.v2.stream.test")
        General.setLang(c,"ar")
        AppSettings.init(c); WatchStore.init(c); History.init(c); Library.init(c)
        QualityStore.init(c); PrivateCats.init(c); PlaybackPrefs.init(c); PlayerSync.init(c)
        AudioLevel.init(c); DeadLinks.init(c); ChannelLists.init(c); Reminders.init(c)
        Look.motionChoice=2
        true
    }
    var server by remember{mutableStateOf<QaLoopback?>(null)}
    var result by remember{mutableStateOf("")}
    val current=server
    if(current==null)BrandMark() else QaPlayerProbe(c,current){result=it}
    LaunchedEffect(Unit){
        val file=File(c.filesDir,"qa_player")
        var service:QaLoopback?=null
        try{
            withTimeout(18000L){while(!BlofyLaunch.dismissed||!c.hasWindowFocus())delay(100L)}
            val loop=withContext(Dispatchers.IO){
                val movie=c.assets.open("offline-test.mp4").use{it.readBytes()}
                check(movie.size>512)
                QaLoopback(movie,File(c.filesDir,"qa_nodata").exists())
            }
            service=loop
            server=loop
            withTimeout(43000L){while(result.isEmpty())delay(100L)}
            file.writeText(result+" "+loop.evidence())
        }catch(e:Exception){
            if(e is CancellationException&&e !is TimeoutCancellationException)throw e
            file.writeText("FAILED_FIXTURE_"+e.javaClass.simpleName)
        }finally{
            service?.close()
        }
    }
}

@Composable
private fun QaPlayerProbe(c: MainActivity, loop: QaLoopback, onResult: (String) -> Unit) {
    val req = remember {
        check(BuildConfig.DEBUG && c.packageName == "tv.blofy.player.v2.stream.test")
        PlayReq("اختبار التشغيل", loop.url, "qa-local-movie", false, 0L)
    }
    var visible by remember { mutableStateOf(true) }
    var unexpectedlyClosed by remember { mutableStateOf(false) }
    if (visible) {
        PlayerScreen(req, emptyList(), emptyList(), onBack = { unexpectedlyClosed = true })
    }
    LaunchedEffect(Unit) {
        var phase = "mount"
        val previousXray = BlofyUiAudio.autoXray
        fun key(code: Int) {
            val handled = c.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            c.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            check(handled)
        }
        // Use the existing app trace, filtered by the exact attempt ID. Its frame
        // offset is written by the full-screen AnalyticsListener only after render.
        fun trace(id: String): Map<String, String> = BlofyHealth.report(c).lineSequence()
            .single { it.startsWith("id=$id FILM MEDIA3 ") }
            .split(' ').filter { '=' in it }
            .associate { it.substringBefore('=') to it.substringAfter('=') }
        try {
            BlofyUiAudio.setAutoXray(c, false)
            val evidence = withTimeout(35000L) {
                while (RemoteHub.player == null || !AppNav.playing) delay(30)
                val p = checkNotNull(RemoteHub.player)
                fun healthy() {
                    check(RemoteHub.player === p && !unexpectedlyClosed && (loop.zero||p.playerError == null))
                    check(p.playbackState != Player.STATE_ENDED)
                }
                var bufferPolls=0
                var livePolls=0
                phase = "play"
                while (!p.isPlaying || p.currentPosition < 180L || p.videoSize.width <= 0 ||
                    p.videoSize.height <= 0 || !c.hasWindowFocus()) {
                    healthy()
                    if(loop.stalledAt>0L&&loop.stalledMs==0L){
                        if(livePolls==0)File(c.filesDir,"qa_buffer").writeText("YES")
                        livePolls++
                        if(p.playbackState==Player.STATE_BUFFERING)bufferPolls++
                    }
                    delay(35)
                }
                healthy()
                val item = checkNotNull(p.currentMediaItem)
                check(item.localConfiguration?.uri?.toString() == req.url)
                val id = item.mediaId.removePrefix("b61-")
                check(id.toLong() > 0L)
                val dimensions = p.videoSize.width.toString() + "x" + p.videoSize.height
                check(loop.count.get()>0&&loop.stalledMs>=2000L&&loop.chunks.get()>2&&!loop.rejected)
                check(livePolls>0&&bufferPolls>0)
                val firstAt=p.currentPosition
                while(p.currentPosition<firstAt+800L){healthy();delay(40)}
                phase = "pause"
                key(KeyEvent.KEYCODE_MEDIA_PAUSE)
                while (p.isPlaying || p.playWhenReady) { healthy(); delay(30) }
                delay(150)
                val at = p.currentPosition
                File(c.filesDir,"qa_pause").writeText("YES")
                delay(1350)
                healthy()
                check(!p.playWhenReady && !p.isPlaying && kotlin.math.abs(p.currentPosition - at) < 50L)
                phase = "frame"
                val frame = trace(id).getValue("frameMs").toLong()
                check(frame >= 0L)
                phase = "resume"
                key(KeyEvent.KEYCODE_MEDIA_PLAY)
                while (!p.isPlaying || p.currentPosition < at + 1450L) { healthy(); delay(35) }
                healthy()
                check(p.currentMediaItem?.mediaId == item.mediaId)
                val moved=p.currentPosition-at
                phase = "release"
                visible = false
                while (RemoteHub.player != null || AppNav.playing) delay(40)
                val finalTrace = trace(id)
                check(finalTrace.getValue("releasedMs").toLong() >= frame)
                if(loop.zero){
                    check(loop.count.get()>=2 && finalTrace.getValue("retries").toInt()>=1)
                }else check(finalTrace["cause"] == "NONE")
                val opened=finalTrace.getValue("openMs").toLong()
                val response=finalTrace.getValue("responseMs").toLong()
                val firstByte=finalTrace.getValue("byteMs").toLong()
                check(opened>=0L&&response>=opened&&firstByte>=response&&frame>=firstByte)
                check(frame>=2000L&&!loop.rejected)
                "PLAYER_FRAME_PASS=1 PLAYER_PAUSE_PASS=1 PLAYER_RESUME_PASS=1 PLAYER_RELEASE_PASS=1" +
                    " PLAYER_SIZE=$dimensions PLAYER_FRAME_MS=$frame PLAYER_OPEN_MS=$opened HTTP_RESPONSE_MS=$response"+
                    " FIRST_BYTE_MS=$firstByte BUFFER_POLLS=$bufferPolls MAIN_ACTIVE_POLLS=$livePolls"+
                    " PAUSED_AT_MS=$at RESUMED_DELTA_MS=$moved RELEASE_MS="+finalTrace.getValue("releasedMs")+
                    " ZERO_FIRST_REQUEST="+loop.zero+" RECOVERIES="+finalTrace["retries"]+" CAUSE="+finalTrace["cause"]+
                    " HTTP_PLAYBACK_PASS=1"
            }
            onResult(evidence)
        } catch (e: Exception) {
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            visible = false
            onResult("FAILED_PLAYER_" + phase + "_" + e.javaClass.simpleName +
                " line=" + e.stackTrace.firstOrNull{it.fileName=="V6110Playback.kt"}?.lineNumber)
        } finally {
            BlofyUiAudio.setAutoXray(c, previousXray)
        }
    }
}
