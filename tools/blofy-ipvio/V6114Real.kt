package com.ipvio.stream

import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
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
private class HevcLoopback(
    val movie:ByteArray,val width:Int,val height:Int
):java.io.Closeable{
    val guardedGets=AtomicInteger()
    val guardedRanges=AtomicInteger()
    val guardedBytes=AtomicInteger()
    val heads=AtomicInteger()
    private val listener=ServerSocket(0,4,InetAddress.getByName("127.0.0.1"))
    private val route="/qa.mp4"
    val url="http://127.0.0.1:"+listener.localPort+route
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
        val guarded=QaReal.vlcStarts>0
        if(head)heads.incrementAndGet() else{
            count.incrementAndGet()
            if(guarded){
                guardedGets.incrementAndGet()
                if(range!=null)guardedRanges.incrementAndGet()
            }
        }
        val mime="video/mp4"
        val bytes=movie
        val raw=range?.substringAfter("bytes=")
        val start=if(raw!=null&&raw.startsWith("-"))
            (bytes.size-(raw.drop(1).toIntOrNull()?:0)).coerceAtLeast(0)
            else raw?.substringBefore('-')?.toIntOrNull()?:0
        val last=if(raw!=null&&raw.startsWith("-"))bytes.lastIndex else minOf(raw?.substringAfter('-')?.toIntOrNull()?:bytes.lastIndex,bytes.lastIndex)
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
            append("ETag: \"qa-hevc-main10\"\r\n")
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
            if(guarded)guardedBytes.addAndGet(n)
        }
        while(pos<=last)send(minOf(65536,last-pos+1))
    }
    fun evidence()="SOURCE=HEVC_MAIN10 SIZE="+width+"x"+height+" FPS=24 AUDIO_SOURCE=AC3_5.1"+
        " HTTP_GET="+count.get()+" HEAD="+heads.get()+" RANGES="+ranges.get()+" SENT="+sent.get()+
        " FD_GET="+guardedGets.get()+" FD_RANGE="+guardedRanges.get()+" FD_SENT_BYTES="+guardedBytes.get()
    override fun close(){
        runCatching{listener.close()}
        io.shutdownNow()
        open.forEach{socket->runCatching{socket.close()}}
        worker.interrupt()
    }
}

@Composable
internal fun V6114Real(c:MainActivity){
    remember{
        check(BuildConfig.DEBUG&&c.packageName=="tv.blofy.player.v2.stream.test")
        General.setLang(c,"ar")
        AppSettings.init(c); WatchStore.init(c); History.init(c); Library.init(c)
        QualityStore.init(c); PrivateCats.init(c); PlaybackPrefs.init(c); PlayerSync.init(c)
        AudioLevel.init(c); DeadLinks.init(c); ChannelLists.init(c); Reminders.init(c)
        Look.motionChoice=2
        BlofyEnginePrefs.setEngine(c,0)
        true
    }
    var server by remember{mutableStateOf<HevcLoopback?>(null)}
    var result by remember{mutableStateOf("")}
    val current=server
    if(current==null)BrandMark() else HevcProbe(c,current){result=it}
    LaunchedEffect(Unit){
        val file=File(c.filesDir,"qa_player")
        var service:HevcLoopback?=null
        try{
            withTimeout(18000L){while(!BlofyLaunch.dismissed||!c.hasWindowFocus())delay(100L)}
            val loop=withContext(Dispatchers.IO){
                val h=c.assets.open("qa-height.txt").bufferedReader().use{it.readText().trim().toInt()}
                check(h==720||h==2160)
                val movie=c.assets.open("hevc.mp4").use{it.readBytes()}
                check(movie.size>512)
                HevcLoopback(movie,if(h==720)1280 else 3840,h)
            }
            service=loop
            QaReal.expected=loop.url
            val stub=Item("qa-real-hevc",Kind.MOVIE,"Test HEVC",2025,loop.url,null,"QA")
            PlaylistStore.qa6114RealInstall(c,loop.url.substringBeforeLast('/')+"/list.m3u",stub)
            check(!BlofyAccountRatings.selected())
            server=loop
            withTimeout(64000L){while(result.isEmpty())delay(100L)}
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
private fun HevcProbe(c: MainActivity, loop: HevcLoopback, onResult: (String) -> Unit) {
    val req = remember {
        check(BuildConfig.DEBUG && c.packageName == "tv.blofy.player.v2.stream.test")
        PlayReq("فحص التشغيل",loop.url,"qa-real-hevc",false,0L)
    }
    var visible by remember { mutableStateOf(true) }
    var unexpectedlyClosed by remember { mutableStateOf(false) }
    if (visible) {
        PlayerScreen(req, emptyList(), emptyList(),onBack={unexpectedlyClosed=true})
    }
    LaunchedEffect(Unit) {
        var phase = "mount"
        val previousXray=BlofyUiAudio.autoXray
        fun video(p:ExoPlayer):Int{
            val counters=p.videoDecoderCounters?:return 0
            counters.ensureUpdated()
            return counters.renderedOutputBufferCount
        }
        fun audio(p:ExoPlayer):Int{
            val counters=p.audioDecoderCounters?:return 0
            counters.ensureUpdated()
            return counters.renderedOutputBufferCount
        }
        fun trace(id:String)=BlofyHealth.report(c).lineSequence().single{it.startsWith("id=$id FILM MEDIA3 ")}
            .split(' ').filter{'=' in it}.associate{it.substringBefore('=') to it.substringAfter('=')}
        fun clean(){
            check(!unexpectedlyClosed&&!QaReal.overlap&&!loop.rejected&&QaReal.vlcStarts<=1)
            check(!QaReal.vlcReleased&&QaReal.sameSource&&QaReal.count<=2)
        }
        fun requestMotion(key:String):File{
            File(c.filesDir,"qa_motion_"+key).writeText("YES")
            return File(c.filesDir,"qa_rgb_"+key)
        }
        try{
            BlofyUiAudio.setAutoXray(c,false)
            val result=withTimeout(55000L){
                check(BlofyEnginePrefs.engine(c)==0&&req.alts.isEmpty()&&req.startMs==0L)
                val begun=playbackClockMs()
                var evidence=""
                var winningId=""
                File(c.filesDir,"qa_initial").writeText("YES")
                // Observe the selected backend. Never ask the player to retry, switch or seek.
                while(evidence.isEmpty()){
                    phase="opening"
                    clean()
                    if(QaReal.vlcStarts>0){
                        phase="vlc_wait"
                        check(QaReal.software&&QaReal.current==null&&RemoteHub.player==null)
                        check(QaReal.count==QaReal.releases&&QaReal.count in 1..2)
                        check(QaReal.swAt>=QaReal.lastRelease&&QaReal.errors.isNotEmpty())
                        while(QaReal.vouts.get()<1||QaReal.samples<2||!QaReal.attached){
                            clean()
                            delay(80)
                        }
                        phase="vlc_motion"
                        val rgb=requestMotion("vlc")
                        val from=QaReal.last
                        while(!rgb.exists()||QaReal.last-from<2200L||QaReal.samples<5){
                            clean()
                            delay(80)
                        }
                        clean()
                        check(loop.guardedGets.get()>0&&loop.guardedBytes.get()>0&&QaReal.fdBytes.get()>0)
                        check(QaReal.vlcStarts==1&&QaReal.current==null&&RemoteHub.player==null)
                        evidence="BACKEND=VLC_SW ADVANCE_MS="+(QaReal.last-from)+
                            " PLAY_AT_MS="+(QaReal.playAt-begun)+" HANDOFF_AT_MS="+(QaReal.swAt-begun)
                        break
                    }
                    val a=QaReal.current
                    if(a==null||!a.frame||a.error!=0){delay(45);continue}
                    val player=a.p
                    if(player!==RemoteHub.player||!player.isPlaying||player.playerError!=null||
                        player.videoSize.width<=0||player.videoSize.height<=0||video(player)<=0||
                        player.currentPosition<150L||!c.hasWindowFocus()){
                        delay(45)
                        continue
                    }
                    phase="native_format"
                    val item=checkNotNull(player.currentMediaItem)
                    val id=item.mediaId.removePrefix("b61-")
                    check(item.localConfiguration?.uri?.toString()==req.url&&id.toLong()>0L)
                    val vf=checkNotNull(player.videoFormat)
                    check(vf.sampleMimeType=="video/hevc")
                    check(player.videoSize.width==loop.width&&player.videoSize.height==loop.height)
                    val origin=player.currentPosition
                    val frames=video(player)
                    val buffers=audio(player)
                    val frame=trace(id).getValue("frameMs").toLong()
                    check(frame>=0L)
                    phase="native_motion"
                    val rgb=requestMotion("native"+a.number)
                    // A late real codec error can still trigger automatic recovery. Only
                    // screenshots taken on the eventual winning player count as evidence.
                    while(QaReal.current===a&&a.error==0&&player.playerError==null){
                        clean()
                        check(RemoteHub.player===player&&player.playbackState!=Player.STATE_ENDED)
                        if(rgb.exists()&&player.isPlaying&&player.currentPosition>=origin+2200L&&video(player)>frames+2){
                            val af=player.audioFormat
                            val ad=audio(player)-buffers
                            evidence="BACKEND=MEDIA3 ADVANCE_MS="+(player.currentPosition-origin)+
                                " FIRST_FRAME_MS="+frame+" VIDEO_FRAMES_DELTA="+(video(player)-frames)+
                                " AUDIO_BUFFERS_DELTA="+ad+" AUDIO_ADVANCED="+(ad>0)+
                                " VIDEO="+vf.sampleMimeType+" CODECS="+QaReal.safe(vf.codecs)+
                                " AUDIO="+QaReal.safe(af?.sampleMimeType)+" CHANNELS="+(af?.channelCount?:-1)+
                                " DISPLAY_SIZE="+player.videoSize.width+"x"+player.videoSize.height+
                                " VIDEO_DECODER="+a.videoDecoder+" AUDIO_DECODER="+a.audioDecoder+
                                " PLATFORM_SOFTWARE="+a.platformSoftware()
                            winningId=id
                            break
                        }
                        delay(60)
                    }
                    if(evidence.isEmpty())delay(45)
                }
                clean()
                check(loop.count.get()>0&&loop.sent.get()>0&&QaReal.count>=1&&QaReal.opens==QaReal.count)
                check(QaReal.start==0L&&QaReal.sameSource)
                phase="release"
                visible=false
                while(AppNav.playing||RemoteHub.player!=null||QaReal.current!=null||
                    (QaReal.vlcStarts>0&&!QaReal.vlcReleased))delay(40)
                if(QaReal.vlcStarts>0){
                    phase="fd_release"
                    withTimeout(8000L){while(QaReal.fdReleased.get()<1)delay(45)}
                    val line=BlofyHealth.report(c).lineSequence().single{it.contains(" FILM VLC_SW ")}
                    check("cause=NONE" in line&&"releasedMs=-1" !in line&&"playingMs=-1" !in line)
                    check(winningId.isEmpty())
                }else{
                    phase="native_release"
                    val report=trace(winningId)
                    check(report["cause"]=="NONE"&&report.getValue("releasedMs").toLong()>=report.getValue("frameMs").toLong())
                }
                check(!unexpectedlyClosed&&!QaReal.overlap&&QaReal.releases==QaReal.count&&!loop.rejected)
                "REAL_MAIN10_PASS=1 AUTO=1 NO_ALTS=1 SAME_ASSET=1 NO_INJECTION=1 "+evidence+
                    " PLAYER_RELEASE_PASS=1 VIDEO_MOTION_PASS=1 WALL_MS="+(playbackClockMs()-begun)+" "+QaReal.stats()
            }
            onResult(result)
        }catch(e:Exception){
            if(e is CancellationException&&e !is TimeoutCancellationException)throw e
            visible=false
            val history=BlofyHealth.report(c).lineSequence().filter{it.startsWith("id=")&&it.contains(" FILM ")}
                .map{line->line.split(' ').filter{it.startsWith("code=")||it.startsWith("cause=")||
                    it.startsWith("frameMs=")||it.startsWith("playingMs=")}.joinToString(",")}.joinToString("|")
            onResult("FAILED_REAL_"+phase+"_"+e.javaClass.simpleName+" line="+
                e.stackTrace.firstOrNull{it.fileName=="V6114Real.kt"}?.lineNumber+" "+QaReal.stats()+" TRACE="+history)
        }finally{BlofyUiAudio.setAutoXray(c,previousXray)}
    }
}

/** Observer-only hooks. All HTTP responses and decoder callbacks are genuine. */
internal object QaReal {
    fun safe(s:String?)=s?.replace(Regex("[^a-zA-Z0-9_./+-]"),"_")?.take(80)?:"unknown"
    class Attempt(val p:ExoPlayer,val number:Int){
        var frame=false
        var error=0
        var videoDecoder="unknown"
        var audioDecoder="unknown"
        fun platformSoftware():String=runCatching{
            if(android.os.Build.VERSION.SDK_INT<29)"unknown"
            else android.media.MediaCodecList(android.media.MediaCodecList.ALL_CODECS).codecInfos
                .firstOrNull{!it.isEncoder&&it.name==videoDecoder}?.isSoftwareOnly?.toString()?:"unknown"
        }.getOrDefault("unknown")
    }
    var current:Attempt?=null
    @Volatile var vlcStarts=0
    @Volatile var vlcReleased=false
    var expected=""
    var count=0
    var opens=0
    var releases=0
    var overlap=false
    val errors=mutableListOf<String>()
    var lastRelease=0L
    var software=false
    var sameSource=true
    var start=-1L
    var swAt=0L
    var playAt=0L
    val vouts=AtomicInteger()
    val fdBytes=AtomicInteger()
    val fdReleased=AtomicInteger()
    var samples=0
    var first=-1L
    var last=-1L
    var attached=false
    fun advance()=if(first<0L)0L else last-first
    fun attach(p:ExoPlayer){
        if(current!=null||count!=releases||vlcStarts>0)overlap=true
        count++
        val a=Attempt(p,count)
        current=a
        p.addAnalyticsListener(object:AnalyticsListener{
            override fun onRenderedFirstFrame(eventTime:AnalyticsListener.EventTime,output:Any,renderTimeMs:Long){
                a.frame=true
            }
            override fun onVideoDecoderInitialized(eventTime:AnalyticsListener.EventTime,decoderName:String,
                initializedTimestampMs:Long,initializationDurationMs:Long){
                a.videoDecoder=safe(decoderName)
            }
            override fun onAudioDecoderInitialized(eventTime:AnalyticsListener.EventTime,decoderName:String,
                initializedTimestampMs:Long,initializationDurationMs:Long){
                a.audioDecoder=safe(decoderName)
            }
        })
    }
    fun opened(p:ExoPlayer,url:String,offset:Long){
        if(current?.p!==p||count!=releases+1||opens!=releases)overlap=true
        if(opens++==0)start=offset
        if(url!=expected)sameSource=false
    }
    fun observed(p:ExoPlayer,e:PlaybackException){
        val a=current
        if(a==null||p!==a.p||p.playerError!==e){overlap=true;return}
        a.error=e.errorCode
        val failure=e as? ExoPlaybackException
        errors.add("attempt"+a.number+":"+a.error+":"+safe(failure?.rendererFormat?.sampleMimeType)+
            ":atMs"+p.currentPosition+":frame"+a.frame+":"+safe(e.cause?.javaClass?.simpleName))
    }
    fun detach(p:ExoPlayer){
        if(current?.p!==p){overlap=true;return}
        lastRelease=playbackClockMs()
        current=null
        releases++
    }
    fun vlc(req:PlayReq,sw:Boolean){
        if(current!=null||count!=releases||RemoteHub.player!=null)overlap=true
        swAt=playbackClockMs()
        software=sw
        if(req.url!=expected||req.alts.isNotEmpty())sameSource=false
        vlcStarts++
    }
    fun sample(t:Long,playing:Boolean,view:Boolean){
        if(current!=null||RemoteHub.player!=null||count!=releases)overlap=true
        if(!playing||t<0L)return
        attached=attached||view
        if(samples++==0){first=t;playAt=playbackClockMs()}
        last=t
    }
    fun stats()="NATIVE_ATTEMPTS="+count+" NATIVE_RELEASES="+releases+" OPENS="+opens+
        " ACTIVE_OVERLAP="+overlap+" VLC_COUNT="+vlcStarts+" SOFTWARE="+software+" VOUT="+vouts.get()+
        " VIEW_ATTACHED="+attached+" SAMPLES="+samples+" VLC_DELTA_MS="+advance()+" VLC_RELEASED="+vlcReleased+
        " FD_READ_BYTES="+fdBytes.get()+" FD_RELEASES="+fdReleased.get()+
        " ERROR_COUNT="+errors.size+" ERRORS="+errors.joinToString(",").ifEmpty{"none"}
}
