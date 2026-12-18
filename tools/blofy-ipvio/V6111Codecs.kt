package com.ipvio.stream

import androidx.media3.common.PlaybackException
import androidx.media3.common.C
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
    val live=mode=="live4005"
    val kind=if(live)"CHANNEL" else "FILM"
    private val route=if(live)"/channel.ts" else "/qa.mp4"
    val url="http://127.0.0.1:"+listener.localPort+route
    val segments=AtomicInteger()
    val count=AtomicInteger()
    val ranges=AtomicInteger()
    val chunks=AtomicInteger()
    val sent=AtomicInteger()
    @Volatile var rejected=false
    private val open=java.util.concurrent.ConcurrentHashMap.newKeySet<Socket>()
    // The second decoder can connect while the first closed socket finishes draining.
    private val io=java.util.concurrent.Executors.newFixedThreadPool(2)
    private val worker=thread(name="qa-loopback",isDaemon=true){
        while(!listener.isClosed){
            val socket=try{listener.accept()}catch(_:java.io.IOException){break}
            open.add(socket)
            try{
                io.execute{
                    try{
                        socket.use{
                            it.soTimeout=4000
                            it.tcpNoDelay=true
                            serve(it)
                        }
                    }catch(_:java.io.IOException){
                        // Media3 and VLC may stop reading a response on release or seek.
                    }catch(_:InterruptedException){
                        Thread.currentThread().interrupt()
                    }catch(_:Exception){rejected=true}
                    finally{open.remove(socket)}
                }
            }catch(_:java.util.concurrent.RejectedExecutionException){
                runCatching{socket.close()}
                break
            }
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
        if(!head)count.incrementAndGet()
        if(live){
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
        val piece=maxOf(64,(last-start+1)/32)
        while(pos<=last){
            send(minOf(piece,last-pos+1))
            if(pos<=last)Thread.sleep(12L)
        }
    }
    fun evidence()="CASE="+mode+" KIND="+kind+" HTTP_GET="+count.get()+" RANGES="+ranges.get()+
        " CHUNKS="+chunks.get()+" SENT_BYTES="+sent.get()+" SEGMENTS="+segments.get()
    override fun close(){
        runCatching{listener.close()}
        io.shutdownNow()
        open.forEach{socket->runCatching{socket.close()}}
        worker.interrupt()
    }
}

@Composable
internal fun V6111Codecs(c:MainActivity){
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
                val mode=listOf("control","film4005","live4005","audio").single{File(c.filesDir,"qa_case_"+it).exists()}
                val movie=c.assets.open(if(mode=="audio")"audio.mp4" else "codec.mp4").use{it.readBytes()}
                check(movie.size>512)
                val parts=if(mode!="live4005")emptyList() else List(15){i->
                    c.assets.open("seg"+i+".ts").use{it.readBytes()}.also{
                        check(it.size>=188&&it.size%188==0&&it[0].toInt()==0x47)
                    }
                }
                QaLoopback(movie,parts,mode)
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
        if(loop.live)PlayReq("اختبار البث",loop.url,"qa-channel-"+loop.mode,true,0L)
        else PlayReq("اختبار التشغيل",loop.url,"qa-film-"+loop.mode,false,0L)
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
        // Use the existing app trace, filtered by the exact attempt ID. Its frame
        // offset is written by the full-screen AnalyticsListener only after render.
        fun trace(id: String): Map<String, String> = BlofyHealth.report(c).lineSequence()
            .single { it.startsWith("id=$id "+loop.kind+" MEDIA3 ") }
            .split(' ').filter { '=' in it }
            .associate { it.substringBefore('=') to it.substringAfter('=') }
        try {
            BlofyUiAudio.setAutoXray(c, false)
            val evidence = withTimeout(35000L) {
                check(BlofyEnginePrefs.engine(c)==0)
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
                    healthy()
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
                phase="native"
                File(c.filesDir,"qa_playing").writeText("YES")
                while(p.currentPosition<firstAt+800L){healthy();delay(40)}
                val frame = trace(id).getValue("frameMs").toLong()
                check(frame>=0L && p.isPlaying)
                val at=p.currentPosition
                val force=loop.mode.endsWith("4005")
                var extra=""
                if(force){
                    phase="inject"
                    val error=PlaybackException("QA unsupported format",null,
                        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)
                    check(error.errorCode==4005)
                    QaDecoder.inject(error)
                    phase="switch"
                    while(QaDecoder.playingSince==0L){
                        check(!unexpectedlyClosed&&!QaDecoder.overlap)
                        delay(65)
                    }
                    check(QaDecoder.software&&RemoteHub.player==null&&QaDecoder.nativeReleased)
                    val prior=trace(id)
                    check(prior["cause"]=="DECODER"&&prior["code"]=="4005"&&prior.getValue("releasedMs").toLong()>=frame)
                    phase="software"
                    // A libVLC Playing event can precede the first video frame.
                    // Require motion on the real emulator surface in addition to VLC's media clock.
                    delay(1300)
                    File(c.filesDir,"qa_vlc").writeText("YES")
                    while(!File(c.filesDir,"qa_rgb").exists()||QaDecoder.samples<5||
                        (!loop.live&&QaDecoder.advance()<1400L)){
                        check(!unexpectedlyClosed&&RemoteHub.player==null&&!QaDecoder.overlap)
                        delay(90)
                    }
                    check(loop.count.get()>=2&&QaDecoder.vlcCount==1)
                    phase="vlc_release"
                    visible=false
                    while(AppNav.playing||!QaDecoder.vlcReleased)delay(40)
                    val report=BlofyHealth.report(c).lineSequence().single{it.contains(" "+loop.kind+" VLC_SW ")}
                    check("cause=NONE" in report&&"releasedMs=-1" !in report)
                    check(RemoteHub.player==null&&!QaDecoder.overlap)
                    extra=" INJECTED=4005 SOFTWARE_AUTO_PASS=1 MEDIA3_RELEASED_FIRST=1 VLC_SAMPLES="+QaDecoder.samples+
                        " VLC_DELTA_MS="+QaDecoder.advance()+" VLC_VOUT="+QaDecoder.voutSeen.get()+" RGB_PAIR=1 VLC_RELEASE_PASS=1"
                }else{
                    if(loop.mode=="audio"){
                        phase="audio"
                        val exo=p as androidx.media3.exoplayer.ExoPlayer
                        fun audioBuffers():Int{
                            val counters=exo.audioDecoderCounters?:return 0
                            counters.ensureUpdated()
                            return counters.renderedOutputBufferCount
                        }
                        while(audioBuffers()<1){healthy();delay(50)}
                        val originalBuffers=audioBuffers()
                        val previous=QaDecoder.selectedAudio(p)
                        check(previous.sampleMimeType?.startsWith("audio/")==true)
                        QaDecoder.inject(QaDecoder.audioFailure(previous))
                        while(QaDecoder.selectedAudioOrNull(p)?.let{it.language!=previous.language}!=true||
                            p.currentPosition<at+1500L||!p.isPlaying){healthy();delay(55)}
                        check(p.currentMediaItem?.mediaId == item.mediaId)
                        val current=QaDecoder.selectedAudio(p)
                        val switchedBuffers=audioBuffers()
                        while(audioBuffers()<=switchedBuffers){healthy();delay(50)}
                        extra=" INJECTED=4003 AUDIO_TRACK_CHANGED=1 SAME_MEDIA3_PASS=1"+
                            " FROM="+previous.language+" TO="+current.language+" FIRST_AUDIO_BUFFERS="+originalBuffers+
                            " SECOND_AUDIO_BUFFERS_DELTA="+(audioBuffers()-switchedBuffers)
                    }else{
                        phase="progress"
                        while(p.currentPosition<at+1900L){healthy();delay(40)}
                        extra=" H264_CONTROL_PASS=1"
                    }
                    healthy()
                    extra+=" ADVANCE_MS="+(p.currentPosition-at)
                    phase="native_release"
                    visible=false
                    while(RemoteHub.player!=null||AppNav.playing)delay(40)
                    check(QaDecoder.nativeReleased&&QaDecoder.vlcCount==0)
                    val finalTrace=trace(id)
                    check(finalTrace.getValue("releasedMs").toLong()>=frame)
                    if(loop.mode=="control")check(finalTrace["cause"]=="NONE")
                }
                check(!loop.rejected)
                "PLAYER_FRAME_PASS=1 PLAYER_RELEASE_PASS=1 PLAYER_SIZE=$dimensions PLAYER_FRAME_MS=$frame"+
                    " BUFFER_POLLS=$bufferPolls"+extra+" CODEC_PROBE_PASS=1"
            }
            onResult(evidence)
        } catch (e: Exception) {
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            visible = false
            onResult("FAILED_PLAYER_" + phase + "_" + e.javaClass.simpleName +
                " line=" + e.stackTrace.firstOrNull{it.fileName=="V6111Codecs.kt"}?.lineNumber+" "+QaDecoder.stats())
        } finally {
            BlofyUiAudio.setAutoXray(c, previousXray)
        }
    }
}

/** Only compiled in a disposable debug build. Never call a fallback directly. */
internal object QaDecoder {
    var listener:Player.Listener?=null
    var synthetic:PlaybackException?=null
    @Volatile var nativeReleased=false
    @Volatile var vlcReleased=false
    @Volatile var overlap=false
    val voutSeen=AtomicInteger()
    var software=false
    var vlcCount=0
    var playingSince=0L
    var samples=0
    private var first=-1L
    private var last=-1L
    fun advance()=if(first<0L)0L else last-first
    fun inject(failure:PlaybackException){
        check(synthetic==null)
        synthetic=failure
        try{checkNotNull(listener).onPlayerError(failure)}
        finally{synthetic=null}
    }
    fun vlcStart(sw:Boolean){
        if(!nativeReleased||RemoteHub.player!=null)overlap=true
        vlcCount++
        software=sw
    }
    fun sample(position:Long,playing:Boolean){
        if(RemoteHub.player!=null||!nativeReleased)overlap=true
        if(!playing)return
        samples++
        if(playingSince==0L)playingSince=playbackClockMs()
        if(position>=0L){
            if(first<0L)first=position
            last=position
        }
    }
    fun selectedAudioOrNull(p:Player):androidx.media3.common.Format?{
        for(group in p.currentTracks.groups)if(group.type==C.TRACK_TYPE_AUDIO){
            for(i in 0 until group.length)if(group.isTrackSelected(i))return group.getTrackFormat(i)
        }
        return null
    }
    fun selectedAudio(p:Player)=checkNotNull(selectedAudioOrNull(p))
    fun audioFailure(format:androidx.media3.common.Format):PlaybackException {
        val error=androidx.media3.exoplayer.ExoPlaybackException.createForRenderer(
            IllegalArgumentException("QA simulated audio renderer"),"QA audio",1,format,
            C.FORMAT_HANDLED,false,PlaybackException.ERROR_CODE_DECODING_FAILED)
        check(error.errorCode==4003&&error.rendererFormat==format)
        return error
    }
    fun stats()="NATIVE_RELEASE="+nativeReleased+" SW="+software+" VLC_COUNT="+vlcCount+
        " OVERLAP="+overlap+" VLC_SAMPLES="+samples+" VLC_DELTA_MS="+advance()+" VLC_RELEASE="+vlcReleased
}
