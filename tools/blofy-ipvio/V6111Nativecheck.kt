package com.ipvio.stream

import androidx.media3.common.PlaybackException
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
private class QaLoopback(val movie:ByteArray,val mode:String,val audio:String) : java.io.Closeable {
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
        if(!head)count.incrementAndGet()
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
    fun evidence()="CASE="+mode+" SOURCE_AUDIO="+audio+" HTTP_GET="+count.get()+" RANGES="+ranges.get()+
        " CHUNKS="+chunks.get()+" SENT_BYTES="+sent.get()
    override fun close(){
        runCatching{listener.close()}
        io.shutdownNow()
        open.forEach{socket->runCatching{socket.close()}}
        worker.interrupt()
    }
}

@Composable
internal fun V6111Nativecheck(c:MainActivity){
    remember{
        check(BuildConfig.DEBUG&&c.packageName=="tv.blofy.player.v2.stream.test")
        General.setLang(c,"ar")
        AppSettings.init(c); WatchStore.init(c); History.init(c); Library.init(c)
        QualityStore.init(c); PrivateCats.init(c); PlaybackPrefs.init(c); PlayerSync.init(c)
        AudioLevel.init(c); DeadLinks.init(c); ChannelLists.init(c); Reminders.init(c)
        Look.motionChoice=2
        BlofyEnginePrefs.setEngine(c,1)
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
                val mode=listOf("native4005","hevc").single{File(c.filesDir,"qa_case_"+it).exists()}
                val audio=if(mode=="hevc"&&QaNative.ac3(c))"ac3" else "aac"
                val asset=if(mode=="hevc")"hevc-"+audio+".mp4" else "native.mp4"
                val movie=c.assets.open(asset).use{it.readBytes()}
                check(movie.size>512)
                QaLoopback(movie,mode,audio)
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
        PlayReq("فحص التشغيل",loop.url,"qa-"+loop.mode,false,if(loop.mode=="native4005")6100L else 0L)
    }
    var visible by remember { mutableStateOf(true) }
    var unexpectedlyClosed by remember { mutableStateOf(false) }
    if (visible) {
        PlayerScreen(req, emptyList(), emptyList(),onBack={unexpectedlyClosed=true})
    }
    LaunchedEffect(Unit) {
        var phase = "mount"
        val previousXray=BlofyUiAudio.autoXray
        fun trace(id:String)=BlofyHealth.report(c).lineSequence().single{it.startsWith("id=$id FILM MEDIA3 ")}
            .split(' ').filter{'=' in it}.associate{it.substringBefore('=') to it.substringAfter('=')}
        fun mediaId(p:Player):String{
            val item=checkNotNull(p.currentMediaItem)
            check(item.localConfiguration?.uri?.toString()==req.url)
            return item.mediaId.removePrefix("b61-").also{check(it.toLong()>0L)}
        }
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
        fun clean(){
            check(!unexpectedlyClosed&&QaNative.vlcCount==0&&!QaNative.overlap)
        }
        suspend fun ready(previous:Player?=null):ExoPlayer{
            while(true){
                clean()
                val p=RemoteHub.player as? ExoPlayer
                if(p!=null&&p!==previous&&AppNav.playing){
                    check(p.playerError==null&&p.playbackState!=Player.STATE_ENDED)
                    if(p.isPlaying&&p.videoSize.height>0&&c.hasWindowFocus()&&
                        video(p)>0&&audio(p)>0&&p.currentPosition>=100L)return p
                }
                delay(65L)
            }
        }
        try{
            BlofyUiAudio.setAutoXray(c,false)
            val result=withTimeout(35000L){
                check(BlofyEnginePrefs.engine(c)==1)
                phase="first_frame"
                val first=ready()
                val id=mediaId(first)
                val frame=trace(id).getValue("frameMs").toLong()
                check(frame>=0L&&QaNative.count==1&&QaNative.start==req.startMs)
                val firstAt=first.currentPosition
                val inject=loop.mode=="native4005"
                var extra=""
                val player=if(inject){
                    check(firstAt>=req.startMs-150L)
                    phase="checkpoint"
                    File(c.filesDir,"qa_initial").writeText("YES")
                    while(first.currentPosition<firstAt+1300L){clean();delay(55)}
                    val at=first.currentPosition
                    val started=playbackClockMs()
                    phase="inject"
                    QaNative.inject()
                    phase="replace"
                    val next=ready(first)
                    val nextId=mediaId(next)
                    val nextAt=next.currentPosition
                    check(id!=nextId&&QaNative.count==2&&QaNative.releases==1)
                    check(QaNative.opens==2&&QaNative.lastUrl==req.url)
                    check(kotlin.math.abs(QaNative.start-at)<=450L)
                    check(nextAt>=QaNative.start-250L&&nextAt<=QaNative.start+3500L)
                    val prior=trace(id)
                    check(prior["code"]=="4005"&&prior["cause"]=="DECODER"&&prior.getValue("releasedMs").toLong()>=frame)
                    check(trace(nextId).getValue("frameMs").toLong()>=0L)
                    extra=" INJECTED=4005 RESUME_PASS=1 AT_MS="+at+" START_MS="+QaNative.start+
                        " RECOVERED_AT_MS="+nextAt+" SWITCH_MS="+(playbackClockMs()-started)
                    next
                }else first
                val current=mediaId(player)
                val vf=checkNotNull(player.videoFormat)
                val af=checkNotNull(player.audioFormat)
                val width=player.videoSize.width
                val height=player.videoSize.height
                phase="codec"
                if(!inject){
                    check(width==1280&&height==720&&vf.sampleMimeType=="video/hevc")
                    check(af.channelCount==6)
                    check(af.sampleMimeType==(if(loop.audio=="ac3")"audio/ac3" else "audio/mp4a-latm"))
                }else check(vf.sampleMimeType=="video/avc")
                val origin=player.currentPosition
                val frames=video(player)
                val buffers=audio(player)
                phase="motion"
                File(c.filesDir,"qa_motion").writeText("YES")
                while(!File(c.filesDir,"qa_rgb").exists()||player.currentPosition<origin+1800L||
                    video(player)<=frames+2||audio(player)<=buffers){
                    clean()
                    check(player.playerError==null&&RemoteHub.player===player&&player.playbackState!=Player.STATE_ENDED)
                    delay(60)
                }
                val stats=" MEDIA3_MOTION_PASS=1 ADVANCE_MS="+(player.currentPosition-origin)+
                    " VIDEO_FRAMES_DELTA="+(video(player)-frames)+" AUDIO_BUFFERS_DELTA="+(audio(player)-buffers)+
                    " VIDEO="+vf.sampleMimeType+" AUDIO="+af.sampleMimeType+" CHANNELS="+af.channelCount+
                    " SIZE="+width+"x"+height+" VIDEO_DECODER="+QaNative.videoDecoder+" AUDIO_DECODER="+QaNative.audioDecoder+
                    " PLATFORM_SOFTWARE="+QaNative.software()
                if(inject){
                    // A second failure of the replacement must not open a third decoder.
                    phase="retry_limit"
                    QaNative.inject()
                    delay(1800L)
                    clean()
                    check(QaNative.count==2&&QaNative.opens==2&&QaNative.releases==1)
                    check(trace(current)["code"]=="4005")
                    extra+=" SECOND_4005_BOUNDED=1"
                }else check(trace(current)["cause"]=="NONE")
                phase="release"
                visible=false
                while(RemoteHub.player!=null||AppNav.playing)delay(40)
                clean()
                check(QaNative.releases==QaNative.count&&QaNative.active==null)
                check(trace(current).getValue("releasedMs").toLong()>=0L)
                check(!loop.rejected&&loop.count.get()>0&&loop.sent.get()>0)
                "PLAYER_FRAME_PASS=1 FIRST_FRAME_MS="+frame+extra+stats+" "+QaNative.stats()+
                    " PLAYER_RELEASE_PASS=1 NATIVE_CHECK_PASS=1"
            }
            onResult(result)
        }catch(e:Exception){
            if(e is CancellationException&&e !is TimeoutCancellationException)throw e
            visible=false
            onResult("FAILED_NATIVE_"+phase+"_"+e.javaClass.simpleName+" line="+
                e.stackTrace.firstOrNull{it.fileName=="V6111Nativecheck.kt"}?.lineNumber+" "+QaNative.stats())
        }finally{BlofyUiAudio.setAutoXray(c,previousXray)}
    }
}

/** The replacement may be allocated during composition. Measure when each becomes active
 * and when it opens media, independently of the UI's allocation order. */
internal object QaNative {
    var active:ExoPlayer?=null
    var listener:Player.Listener?=null
    var synthetic:PlaybackException?=null
    var count=0
    var opens=0
    var releases=0
    var vlcCount=0
    var start=-1L
    var lastUrl=""
    var overlap=false
    var videoDecoder="unknown"
    var audioDecoder="unknown"
    fun attach(p:ExoPlayer,l:Player.Listener){
        if(active!=null||count!=releases)overlap=true
        active=p
        count++
        listener=l
        videoDecoder="unknown"
        audioDecoder="unknown"
        p.addAnalyticsListener(object:AnalyticsListener{
            override fun onVideoDecoderInitialized(eventTime:AnalyticsListener.EventTime,decoderName:String,
                initializedTimestampMs:Long,initializationDurationMs:Long){
                if(active===p)videoDecoder=decoderName
            }
            override fun onAudioDecoderInitialized(eventTime:AnalyticsListener.EventTime,decoderName:String,
                initializedTimestampMs:Long,initializationDurationMs:Long){
                if(active===p)audioDecoder=decoderName
            }
        })
    }
    fun opened(p:ExoPlayer,url:String,offset:Long){
        if(p!==active||count!=releases+1)overlap=true
        opens++
        start=offset
        lastUrl=url
    }
    fun detach(p:ExoPlayer){
        if(active!==p)overlap=true
        active=null
        listener=null
        releases++
    }
    fun inject(){
        check(synthetic==null)
        val error=PlaybackException("QA unsupported format",null,PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)
        check(error.errorCode==4005)
        synthetic=error
        try{checkNotNull(listener).onPlayerError(error)}finally{synthetic=null}
    }
    fun software():String=runCatching{
        if(android.os.Build.VERSION.SDK_INT<29)"unknown"
        else android.media.MediaCodecList(android.media.MediaCodecList.ALL_CODECS).codecInfos
            .firstOrNull{!it.isEncoder&&it.name==videoDecoder}?.isSoftwareOnly?.toString()?:"unknown"
    }.getOrDefault("unknown")
    fun ac3(c:MainActivity):Boolean{
        val native=runCatching{
            android.media.MediaCodecList(android.media.MediaCodecList.ALL_CODECS).codecInfos.any{info->
                !info.isEncoder&&info.supportedTypes.any{it.equals("audio/ac3",true)}
            }
        }.getOrDefault(false)
        if(native)return true
        if(!SoftAudio.available(c))return false
        return runCatching{
            Class.forName("androidx.media3.decoder.ffmpeg.FfmpegLibrary")
                .getMethod("supportsFormat",String::class.java).invoke(null,"audio/ac3")==true
        }.getOrDefault(false)
    }
    fun stats()="PLAYERS="+count+" OPENS="+opens+" RELEASES="+releases+" ACTIVE_OVERLAP="+overlap+
        " VLC_COUNT="+vlcCount+" VIDEO_DECODER="+videoDecoder+" AUDIO_DECODER="+audioDecoder
}
