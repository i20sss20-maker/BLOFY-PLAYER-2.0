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
private class QaLoopback(val movie:ByteArray,val mode:String) : java.io.Closeable {
    private val listener=ServerSocket(0,4,InetAddress.getByName("127.0.0.1"))
    val live=false
    val kind=if(live)"CHANNEL" else "EPISODE"
    private val route=when(mode){
        "episode","retry"->"/episode.mp4"
        else->error("Bad case")
    }
    val url="http://127.0.0.1:"+listener.localPort+route
    val count=AtomicInteger()
    val ranges=AtomicInteger()
    val chunks=AtomicInteger()
    val sent=AtomicInteger()
    @Volatile var rejected=false
    @Volatile var firstDelay=-1L
    @Volatile var firstStatus=-1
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
            }catch(_:InterruptedException){break}
            catch(_:Exception){rejected=true}
            finally{active=null}
        }
    }
    private fun serve(s:Socket){
        val input=s.getInputStream().bufferedReader(Charsets.US_ASCII)
        val line=input.readLine()?:return
        val path=line.substringAfter(' ').substringBefore(' ').substringBefore('?')
        val head=line.startsWith("HEAD ")
        if((!head&&!line.startsWith("GET "))||path!=route){rejected=true;return}
        var range:String?=null
        while(true){
            val h=input.readLine()?:return
            if(h.isEmpty())break
            if(h.startsWith("Authorization:",true)||h.startsWith("Cookie:",true)){rejected=true;return}
            if(h.startsWith("Range:",true))range=h.substringAfter(':').trim()
        }
        val out=s.getOutputStream()
        val getNumber=if(!head)count.incrementAndGet() else 0
        val mime="video/mp4"
        val bytes=movie
        val raw=range?.substringAfter("bytes=")
        val start=raw?.substringBefore('-')?.toIntOrNull()?:0
        val last=minOf(raw?.substringAfter('-')?.toIntOrNull()?:bytes.lastIndex,bytes.lastIndex)
        if(start !in 0..last){
            out.write(("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */"+bytes.size+
                "\r\nConnection: close\r\nContent-Length: 0\r\n\r\n").toByteArray())
            out.flush()
            return
        }
        val header=buildString{
            if(start==0&&last==bytes.lastIndex)append("HTTP/1.1 200 OK\r\n")
            else{
                append("HTTP/1.1 206 Partial Content\r\n")
                append("Content-Range: bytes "+start+"-"+last+"/"+bytes.size+"\r\n")
            }
            append("Content-Length: "+(last-start+1)+"\r\n")
            append("Content-Type: $mime\r\nConnection: close\r\nAccept-Ranges: bytes\r\nCache-Control: no-store\r\n\r\n")
        }
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.flush()
        if(head)return
        if(getNumber==1){
            firstStatus=header.substringAfter("HTTP/1.1 ").take(3).toInt()
            val began=playbackClockMs()
            if(mode=="retry"){
                // Withhold the response body until the client ends its read.
                // The next GET is served immediately and from the exact same URL.
                s.soTimeout=35000
                try {
                    if(input.read()!=-1)rejected=true
                }catch(_:java.net.SocketTimeoutException){
                    rejected=true
                }catch(_:java.net.SocketException){
                    // The client may send a reset rather than a FIN.
                }finally{
                    firstDelay=playbackClockMs()-began
                }
                return
            }
            // Headers have been flushed. No payload is sent for thirteen seconds.
            Thread.sleep(13000L)
            firstDelay=playbackClockMs()-began
        }
        if(start>0)ranges.incrementAndGet()
        var pos=start
        fun send(n:Int){
            out.write(bytes,pos,n)
            out.flush()
            pos+=n
            chunks.incrementAndGet()
            sent.addAndGet(n)
        }
        val piece=maxOf(64,(last-start+1)/26)
        while(pos<=last){
            send(minOf(piece,last-pos+1))
            if(pos<=last)Thread.sleep(30L)
        }
    }
    fun evidence()="CASE="+mode+" KIND="+kind+" HTTP_GET="+count.get()+" RANGES="+ranges.get()+
        " FIRST_STATUS="+firstStatus+" FIRST_WAIT_MS="+firstDelay+
        " CHUNKS="+chunks.get()+" SENT_BYTES="+sent.get()
    override fun close(){
        runCatching{listener.close()}
        runCatching{active?.close()}
        worker.interrupt()
    }
}

@Composable
internal fun V6117Slow(c:MainActivity){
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
                val mode=listOf("episode","retry").single{File(c.filesDir,"qa_case_"+it).exists()}
                QaLoopback(movie,mode)
            }
            service=loop
            server=loop
            withTimeout(56000L){while(result.isEmpty())delay(100L)}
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
        if(loop.live)PlayReq("اختبار البث",loop.url,"qa-channel-"+loop.mode,true,0L)
        else PlayReq("اختبار الحلقة",loop.url,"qa-episode",false,0L,season=1,episode=1)
    }
    var visible by remember { mutableStateOf(true) }
    var unexpectedlyClosed by remember { mutableStateOf(false) }
    if (visible) {
        val channels=remember(req){
            if(loop.live)listOf(Item(req.itemId,Kind.LIVE,req.title,null,req.url,null,"QA")) else emptyList()
        }
        PlayerScreen(req, channels, channels, onBack = { unexpectedlyClosed = true })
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
            .single { it.startsWith("id=$id "+loop.kind+" MEDIA3 ") }
            .split(' ').filter { '=' in it }
            .associate { it.substringBefore('=') to it.substringAfter('=') }
        try {
            BlofyUiAudio.setAutoXray(c, false)
            val evidence = withTimeout(50000L) {
                while (RemoteHub.player == null || !AppNav.playing) delay(30)
                val p = checkNotNull(RemoteHub.player)
                fun healthy() {
                    check(RemoteHub.player === p && !unexpectedlyClosed && p.playerError == null)
                    check(p.playbackState != Player.STATE_ENDED)
                }
                var bufferPolls=0
                phase = "play"
                while (!p.isPlaying || p.currentPosition < 180L || p.videoSize.width <= 0 ||
                    p.videoSize.height <= 0 || !c.hasWindowFocus()) {
                    check(RemoteHub.player===p&&!unexpectedlyClosed)
                    if(loop.mode=="episode" && loop.count.get()>1)error("Premature retry")
                    if(p.playbackState==Player.STATE_BUFFERING)bufferPolls++
                    delay(35)
                }
                healthy()
                val item = checkNotNull(p.currentMediaItem)
                check(item.localConfiguration?.uri?.toString() == req.url)
                val id = item.mediaId.removePrefix("b61-")
                check(id.toLong() > 0L)
                val dimensions = p.videoSize.width.toString() + "x" + p.videoSize.height
                check(loop.count.get()>0&&loop.sent.get()>0&&!loop.rejected)
                val firstAt=p.currentPosition
                phase="progress"
                File(c.filesDir,"qa_playing").writeText("YES")
                while(p.currentPosition<firstAt+(if(loop.live)3600L else 800L)){healthy();delay(40)}
                val progress=p.currentPosition-firstAt
                var pauseInfo=""
                run {
                    phase = "pause"
                    key(KeyEvent.KEYCODE_MEDIA_PAUSE)
                    while (p.isPlaying || p.playWhenReady) { healthy(); delay(30) }
                    delay(350)
                    val at = p.currentPosition
                    File(c.filesDir,"qa_pause").writeText("YES")
                    delay(1350)
                    healthy()
                    check(!p.playWhenReady && !p.isPlaying && kotlin.math.abs(p.currentPosition - at) < 160L)
                    phase = "resume"
                    key(KeyEvent.KEYCODE_MEDIA_PLAY)
                    while (!p.isPlaying || p.currentPosition < at + 1450L) { healthy(); delay(35) }
                    pauseInfo=" PLAYER_PAUSE_PASS=1 PLAYER_RESUME_PASS=1 PAUSED_AT_MS="+at+
                        " RESUMED_DELTA_MS="+(p.currentPosition-at)
                }
                healthy()
                check(p.currentMediaItem?.mediaId == item.mediaId)
                phase = "frame"
                val frame = trace(id).getValue("frameMs").toLong()
                check(frame >= 0L)
                phase = "release"
                visible = false
                while (RemoteHub.player != null || AppNav.playing) delay(40)
                val finalTrace = trace(id)
                check(finalTrace.getValue("releasedMs").toLong() >= frame)
                check(!loop.rejected)
                check(loop.firstStatus==200)
                if(loop.mode=="episode"){
                    check(finalTrace["cause"]=="NONE"&&finalTrace["retries"]=="0")
                    check(loop.count.get()==1&&loop.firstDelay>=12999L)
                }else{
                    check(loop.count.get()==2&&loop.firstDelay>=14000L)
                }
                val opened=finalTrace.getValue("openMs").toLong()
                val response=finalTrace.getValue("responseMs").toLong()
                val firstByte=finalTrace.getValue("byteMs").toLong()
                check(opened>=0L&&response>=opened&&firstByte>=response&&frame>=firstByte)
                if(loop.mode=="episode")check(firstByte-response>=12000L)
                "PLAYER_FRAME_PASS=1 PLAYER_PROGRESS_PASS=1 PLAYER_RELEASE_PASS=1"+pauseInfo+
                    " PLAYER_SIZE=$dimensions PLAYER_FRAME_MS=$frame PLAYER_OPEN_MS=$opened HTTP_RESPONSE_MS=$response"+
                    " FIRST_BYTE_MS=$firstByte BUFFER_POLLS=$bufferPolls PROGRESS_MS=$progress"+
                    " RELEASE_MS="+finalTrace.getValue("releasedMs")+" RECOVERIES="+finalTrace["retries"]+
                    " CAUSE="+finalTrace["cause"]+" HTTP_PLAYBACK_PASS=1"
            }
            onResult(evidence)
        } catch (e: Exception) {
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            visible = false
            val report=BlofyHealth.report(c).lineSequence().lastOrNull{it.contains(" EPISODE MEDIA3 ")}?:"no_trace"
            android.util.Log.i("BLOFY-SLOW","TRACE17="+report)
            onResult("FAILED_PLAYER_" + phase + "_" + e.javaClass.simpleName +
                " line=" + e.stackTrace.firstOrNull{it.fileName=="V6117Slow.kt"}?.lineNumber)
        } finally {
            BlofyUiAudio.setAutoXray(c, previousXray)
        }
    }
}

