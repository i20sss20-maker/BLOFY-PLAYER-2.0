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
private class QaLoopback(val movie:ByteArray,val parts:List<ByteArray>,val mode:String) : java.io.Closeable {
    private val listener=ServerSocket(0,4,InetAddress.getByName("127.0.0.1"))
    val live=false
    val hls=mode=="hls"
    val kind="FILM"
    private val route=when(mode){
        "avc8","hevc8","hevc10","hevc8uhd","hevc10uhd"->"/movie.mp4"
        "ts"->"/channel.ts"
        "hls"->"/channel.m3u8"
        else->error("Bad case")
    }
    val url="http://127.0.0.1:"+listener.localPort+route
    val manifests=AtomicInteger()
    val segments=AtomicInteger()
    @Volatile var available=0
    private var epoch=0L
    val count=AtomicInteger()
    val ranges=AtomicInteger()
    val chunks=AtomicInteger()
    val sent=AtomicInteger()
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
        val part=if(hls&&path.startsWith("/seg")&&path.endsWith(".ts"))
            path.removePrefix("/seg").removeSuffix(".ts").toIntOrNull() else null
        if((!head&&!line.startsWith("GET "))||(path!=route&&(part==null||part !in parts.indices))){rejected=true;return}
        var range:String?=null
        while(true){
            val h=input.readLine()?:return
            if(h.isEmpty())break
            if(h.startsWith("Authorization:",true)||h.startsWith("Cookie:",true)){rejected=true;return}
            if(h.startsWith("Range:",true))range=h.substringAfter(':').trim()
        }
        val out=s.getOutputStream()
        if(!head)count.incrementAndGet()
        if(mode=="ts"){
            // Connection-delimited response. Feed aligned TS packets without a known total size.
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\nConnection: close\r\n"+
                "Cache-Control: no-store\r\n\r\n").toByteArray(Charsets.US_ASCII))
            out.flush()
            if(head)return
            for(chunk in parts){
                val stride=188*maxOf(1,(chunk.size/188+15)/16)
                var pos=0
                while(pos<chunk.size){
                    val n=minOf(stride,chunk.size-pos)
                    out.write(chunk,pos,n)
                    out.flush()
                    chunks.incrementAndGet()
                    sent.addAndGet(n)
                    pos+=n
                    Thread.sleep(95L)
                }
                segments.incrementAndGet()
            }
            return
        }
        val mime=when{
            !hls->"video/mp4"
            part!=null->"video/mp2t"
            else->"application/vnd.apple.mpegurl"
        }
        val bytes=when{
            !hls->movie
            part!=null->{
                if(!head)segments.incrementAndGet()
                parts[part]
            }
            else->{
                if(!head)manifests.incrementAndGet()
                val now=playbackClockMs()
                if(epoch==0L)epoch=now
                available=minOf(parts.size,5+((now-epoch)/2000L).toInt())
                // Growing live EVENT manifest, never include ENDLIST.
                buildString{
                    append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n")
                    append("#EXT-X-PLAYLIST-TYPE:EVENT\n#EXT-X-MEDIA-SEQUENCE:0\n")
                    repeat(available){i->append("#EXTINF:2.000,\nseg"+i+".ts\n")}
                }.toByteArray(Charsets.US_ASCII)
            }
        }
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
            if(range==null)append("HTTP/1.1 200 OK\r\n")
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
        if(start>0)ranges.incrementAndGet()
        var pos=start
        fun send(n:Int){
            out.write(bytes,pos,n)
            out.flush()
            pos+=n
            chunks.incrementAndGet()
            sent.addAndGet(n)
        }
        val piece=if(hls)bytes.size else maxOf(64,(last-start+1)/26)
        while(pos<=last){
            send(minOf(piece,last-pos+1))
            if(pos<=last)Thread.sleep(30L)
        }
    }
    fun evidence()="CASE="+mode+" KIND="+kind+" HTTP_GET="+count.get()+" RANGES="+ranges.get()+
        " CHUNKS="+chunks.get()+" SENT_BYTES="+sent.get()+" SEGMENTS="+segments.get()+
        " MANIFESTS="+manifests.get()+" HLS_PUBLISHED="+available
    override fun close(){
        runCatching{listener.close()}
        runCatching{active?.close()}
        worker.interrupt()
    }
}

@Composable
internal fun V6117Codecs(c:MainActivity){
    remember{
        check(BuildConfig.DEBUG&&c.packageName=="tv.blofy.player.v2.stream.test")
        General.setLang(c,"ar")
        BlofyEnginePrefs.setEngine(c,1)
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
                val mode=listOf("avc8","hevc8","hevc10","hevc8uhd","hevc10uhd").single{File(c.filesDir,"qa_case_"+it).exists()}
                val movie=c.assets.open(mode+".mp4").use{it.readBytes()}
                check(movie.size>512)
                val parts=emptyList<ByteArray>()
                QaLoopback(movie,parts,mode)
            }
            service=loop
            server=loop
            withTimeout(65000L){while(result.isEmpty())delay(100L)}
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
        else PlayReq("اختبار فيلم",loop.url,"qa-film-"+loop.mode,false,0L)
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
        val t0 = android.os.SystemClock.elapsedRealtime()
        var playerCount = 0
        var previousPlayer:Player? = null
        var seenError = "NONE"
        fun diag() = Diag.history.map { it.second }.filter {
            it.startsWith("BLOFY HEVC") || it.startsWith("BLOFY decoder:")
        }.takeLast(4).joinToString(" / ").take(400)
        try {
            BlofyUiAudio.setAutoXray(c, false)
            val evidence = withTimeout(55000L) {
                var bufferPolls=0
                phase = "play"
                // A failed MediaCodec instance is released before retrying the
                // same item in Media3. Neither report that first failure as a
                // final result nor count buffering/audio as a decoded frame.
                var started:Player?=null
                while (started==null) {
                    check(!unexpectedlyClosed)
                    val active=RemoteHub.player
                    if(active!=null && AppNav.playing) {
                        if(previousPlayer!==active){
                            playerCount++
                            previousPlayer=active
                            check(playerCount<=2)
                        }
                        val error=active.playerError
                        if(error!=null) seenError=error.errorCodeName
                        if(active.playbackState==Player.STATE_BUFFERING)bufferPolls++
                        if(error==null && active.isPlaying && active.currentPosition>=350L &&
                                active.videoSize.width>0 && active.videoSize.height>0 && c.hasWindowFocus()) {
                            val candidate=active.currentMediaItem?.mediaId?.removePrefix("b61-")
                            if(candidate!=null && candidate.toLongOrNull()!=null &&
                                  trace(candidate)["frameMs"]?.toLongOrNull()?.let{it>=0}==true) {
                                started=active
                                break
                            }
                        }
                    }
                    delay(40)
                }
                val startedAt=android.os.SystemClock.elapsedRealtime()-t0
                val p=checkNotNull(started)
                fun healthy() {
                    check(RemoteHub.player === p && !unexpectedlyClosed && p.playerError == null)
                    check(p.playbackState != Player.STATE_ENDED)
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
                while(p.currentPosition<firstAt+(if(loop.live)3600L else 1350L)){healthy();delay(40)}
                val progress=p.currentPosition-firstAt
                var pauseInfo=""
                if(loop.live){
                    check(loop.chunks.get()>1)
                    if(loop.hls){
                        check(p.isCurrentMediaItemLive)
                        withTimeout(8000L){
                            while(loop.manifests.get()<2||loop.available<6||loop.segments.get()<2){healthy();delay(75)}
                        }
                    }
                }else{
                    phase = "pause"
                    key(KeyEvent.KEYCODE_MEDIA_PAUSE)
                    while (p.isPlaying || p.playWhenReady) { healthy(); delay(30) }
                    delay(350)
                    val at = p.currentPosition
                    File(c.filesDir,"qa_pause").writeText("YES")
                    delay(1350)
                    healthy()
                    val drift=kotlin.math.abs(p.currentPosition-at)
                    check(!p.playWhenReady && !p.isPlaying && drift < 160L)
                    phase = "resume"
                    key(KeyEvent.KEYCODE_MEDIA_PLAY)
                    while (!p.isPlaying || p.currentPosition < at + 550L) { healthy(); delay(35) }
                    File(c.filesDir,"qa_resume").writeText("YES")
                    while (!p.isPlaying || p.currentPosition < at + 2200L) { healthy(); delay(35) }
                    pauseInfo=" PLAYER_PAUSE_PASS=1 PLAYER_RESUME_PASS=1 PAUSED_AT_MS="+at+" PAUSE_DRIFT_MS="+drift+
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
                check(finalTrace["cause"]=="NONE"&&!loop.rejected)
                val opened=finalTrace.getValue("openMs").toLong()
                val response=finalTrace.getValue("responseMs").toLong()
                val firstByte=finalTrace.getValue("byteMs").toLong()
                check(opened>=0L&&response>=opened&&firstByte>=response&&frame>=firstByte)
                "PLAYER_FRAME_PASS=1 PLAYER_PROGRESS_PASS=1 PLAYER_RELEASE_PASS=1"+pauseInfo+
                    " PLAYER_SIZE=$dimensions PLAYER_FRAME_MS=$frame PLAYER_OPEN_MS=$opened HTTP_RESPONSE_MS=$response"+
                    " FIRST_BYTE_MS=$firstByte BUFFER_POLLS=$bufferPolls PROGRESS_MS=$progress"+
                    " RELEASE_MS="+finalTrace.getValue("releasedMs")+" RECOVERIES="+finalTrace["retries"]+
                    " CAUSE="+finalTrace["cause"]+" HTTP_PLAYBACK_PASS=1"+
                    " PLAYERS="+playerCount+" FIRST_ERROR="+seenError+" STARTED_MS="+startedAt
            }
            android.util.Log.i("BLOFY-DEC17","TRACE17="+diag())
            onResult(evidence)
        } catch (e: Exception) {
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            android.util.Log.i("BLOFY-DEC17","TRACE17="+diag()+" PLAYERS="+playerCount+" FIRST_ERROR="+seenError)
            visible = false
            delay(200)
            val reason=Diag.history.lastOrNull{it.second.startsWith("BLOFY decoder:")}?.second?:"no_decoder_event"
            onResult("FAILED_PLAYER_" + phase + "_" + e.javaClass.simpleName +
                " line=" + e.stackTrace.firstOrNull{it.fileName=="V6117Codecs.kt"}?.lineNumber+" "+reason)
        } finally {
            BlofyUiAudio.setAutoXray(c, previousXray)
        }
    }
}
