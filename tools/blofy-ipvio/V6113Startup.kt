package com.ipvio.stream

import androidx.media3.common.C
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
private class StartupLoopback(val movie:ByteArray,val mode:String,val audio:String) : java.io.Closeable {
    // Locate the first real sample payload. Require a fast-start MP4 with its
    // track table before the data; serve that table even on the first attempt.
    private fun payloadOffset():Int{
        val buffer=java.nio.ByteBuffer.wrap(movie)
        var cursor=0
        var hasMoov=false
        while(cursor<=movie.size-8){
            val size=buffer.getInt(cursor)
            check(size in 8..(movie.size-cursor))
            when(buffer.getInt(cursor+4)){
                0x6d6f6f76 -> hasMoov=true
                0x6d646174 -> { check(hasMoov);return cursor+8 }
            }
            cursor+=size
        }
        error("Missing media payload")
    }
    val headerSize=payloadOffset()
    @Volatile var headerSent=false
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
        if(!QaStartup.targetRan){
            val headerBytes=minOf(headerSize,last+1)-pos
            if(headerBytes>0)send(headerBytes)
            if(start==0&&pos>=headerSize)headerSent=true
            if(pos<=last){
                // No sample can reach the decoder before the playback-thread error.
                if(!QaStartup.gate.await(10L,java.util.concurrent.TimeUnit.SECONDS)){
                    rejected=true
                    return
                }
                Thread.sleep(140L)
            }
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
internal fun V6113Startup(c:MainActivity){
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
    var server by remember{mutableStateOf<StartupLoopback?>(null)}
    var result by remember{mutableStateOf("")}
    val current=server
    if(current==null)BrandMark() else StartupProbe(c,current){result=it}
    LaunchedEffect(Unit){
        val file=File(c.filesDir,"qa_player")
        var service:StartupLoopback?=null
        try{
            withTimeout(18000L){while(!BlofyLaunch.dismissed||!c.hasWindowFocus())delay(100L)}
            val loop=withContext(Dispatchers.IO){
                val mode=listOf("video","audio").single{File(c.filesDir,"qa_case_"+it).exists()}
                val audio="aac"
                val movie=c.assets.open("native.mp4").use{it.readBytes()}
                check(movie.size>512)
                StartupLoopback(movie,mode,audio)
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
private fun StartupProbe(c: MainActivity, loop: StartupLoopback, onResult: (String) -> Unit) {
    val req = remember {
        check(BuildConfig.DEBUG && c.packageName == "tv.blofy.player.v2.stream.test")
        PlayReq("فحص التشغيل",loop.url,"qa-"+loop.mode,false,0L)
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
            check(!unexpectedlyClosed&&QaStartup.vlcCount==0&&!QaStartup.overlap)
        }
        suspend fun ready(previous:Player?=null):ExoPlayer{
            while(true){
                clean()
                val p=RemoteHub.player as? ExoPlayer
                if(p!=null&&p!==previous&&AppNav.playing){
                    check(p.playerError==null&&p.playbackState!=Player.STATE_ENDED)
                    if(p.isPlaying&&p.videoSize.height>0&&c.hasWindowFocus()&&
                        video(p)>0&&audio(p)>0&&QaStartup.renderedAt>0L&&p.currentPosition>=100L)return p
                }
                delay(65L)
            }
        }
        try{
            BlofyUiAudio.setAutoXray(c,false)
            val result=withTimeout(35000L){
                check(BlofyEnginePrefs.engine(c)==0)
                phase="headers"
                while(!loop.headerSent||RemoteHub.player==null||!AppNav.playing){
                    clean()
                    delay(35)
                }
                val first=checkNotNull(RemoteHub.player as? ExoPlayer)
                check(QaStartup.active===first&&QaStartup.count==1&&QaStartup.opens==1)
                check(QaStartup.start==0L&&QaStartup.lastUrl==req.url)
                val id=mediaId(first)
                val audioFault=loop.mode=="audio"
                val mime=if(audioFault)"audio/mp4a-latm" else "video/avc"
                val track=if(audioFault)"AUDIO" else "VIDEO"
                val trackType=if(audioFault)C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_VIDEO
                fun trackFormat():androidx.media3.common.Format?{
                    for(group in first.currentTracks.groups){
                        if(group.type!=trackType)continue
                        for(i in 0 until group.length){
                            val f=group.getTrackFormat(i)
                            if(f.sampleMimeType==mime)return f
                        }
                    }
                    return null
                }
                File(c.filesDir,"qa_initial").writeText("YES")
                // Some extractors do not publish a selected format until the first
                // sample arrives. The fixture's validated format is then sufficient.
                val until=playbackClockMs()+1100L
                while(playbackClockMs()<until){
                    clean()
                    check(first.playerError==null&&first===RemoteHub.player)
                    delay(45L)
                }
                val fromTracks=trackFormat()
                val format=fromTracks?:androidx.media3.common.Format.Builder().setSampleMimeType(mime).apply{
                    if(audioFault){setChannelCount(2);setSampleRate(48000)}
                    else{setWidth(480);setHeight(270);setFrameRate(24f)}
                }.build()
                phase="preframe"
                val pre=trace(id)
                check(pre.getValue("frameMs")=="-1"&&pre.getValue("playingMs")=="-1")
                check(pre.getValue("byteMs").toLong()>=0L)
                check(QaStartup.renderedAt==0L&&video(first)==0&&audio(first)==0)
                check(first.playWhenReady&&!first.isPlaying&&first.playbackState==Player.STATE_BUFFERING)
                check(first.currentPosition==0L)
                phase="send_failure"
                QaStartup.failOnPlaybackThread(first,format,audioFault)
                phase="listener"
                withTimeout(6000L){
                    while(QaStartup.observedAt==0L){clean();delay(30)}
                }
                check(QaStartup.errorCode==4003&&QaStartup.errors==1&&QaStartup.genuine)
                check(QaStartup.errorMediaId=="b61-"+id&&QaStartup.errorMime==mime)
                check(QaStartup.errorPosition==0L&&QaStartup.beforeFrame)
                phase="replacement"
                val player=ready(first)
                val current=mediaId(player)
                val returnedAt=playbackClockMs()
                val nextAt=player.currentPosition
                check(current!=id&&QaStartup.count==2&&QaStartup.releases==1)
                check(QaStartup.opens==2&&QaStartup.lastUrl==req.url&&QaStartup.active===player)
                check(QaStartup.firstReleasedAt>=QaStartup.observedAt&&QaStartup.openedAt>=QaStartup.firstReleasedAt)
                check(QaStartup.renderedAt>=QaStartup.openedAt)
                check(QaStartup.start==0L&&nextAt in 100L..3500L)
                val prior=trace(id)
                val nextTrace=trace(current)
                check(prior["code"]=="4003"&&prior["cause"]=="DECODER"&&prior["afterFrame"]=="false")
                check(prior["frameMs"]=="-1"&&prior["playingMs"]=="-1"&&prior["decoderTrack"]==track)
                check(prior["retries"]=="1"&&prior.getValue("releasedMs").toLong()>=0L)
                val frame=nextTrace.getValue("frameMs").toLong()
                check(frame>=0L&&nextTrace["cause"]=="NONE"&&nextTrace["retries"]=="0")
                var extra=" INJECTED=4003 LISTENER_4003_PASS=1 STARTUP_RECOVERED=1 SAME_ASSET=1"+
                    " ERROR_TRACK="+track+" ERROR_MIME="+mime+" FROM_TRACKS="+(fromTracks!=null)+
                    " FIRST_ATTEMPT="+id+" SECOND_ATTEMPT="+current+" HEADER_BYTES="+loop.headerSize+
                    " FIRST_FRAME_MS=-1 FIRST_PLAYING_MS=-1 ERROR_POSITION_MS="+QaStartup.errorPosition+
                    " REOPEN_AT_MS="+QaStartup.start+" RECOVERED_POSITION_MS="+nextAt+
                    " INJECT_TO_CALLBACK_MS="+(QaStartup.observedAt-QaStartup.sentAt)+
                    " CALLBACK_TO_RELEASE_MS="+(QaStartup.firstReleasedAt-QaStartup.observedAt)+
                    " CALLBACK_TO_REOPEN_MS="+(QaStartup.openedAt-QaStartup.observedAt)+
                    " CALLBACK_TO_FRAME_MS="+(QaStartup.renderedAt-QaStartup.observedAt)+
                    " CALLBACK_TO_PLAY_MS="+(returnedAt-QaStartup.observedAt)
                val vf=checkNotNull(player.videoFormat)
                val af=checkNotNull(player.audioFormat)
                val width=player.videoSize.width
                val height=player.videoSize.height
                phase="codec"
                check(vf.sampleMimeType=="video/avc"&&af.sampleMimeType=="audio/mp4a-latm")
                check(af.channelCount==2&&width==480&&height==270)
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
                    " SIZE="+width+"x"+height+" VIDEO_DECODER="+QaStartup.videoDecoder+" AUDIO_DECODER="+QaStartup.audioDecoder+
                    " PLATFORM_SOFTWARE="+QaStartup.software()
                check(trace(current)["cause"]=="NONE"&&player.isPlaying)
                check(QaStartup.errors==1)
                check(QaStartup.count==2&&QaStartup.opens==QaStartup.count)
                phase="release"
                visible=false
                while(RemoteHub.player!=null||AppNav.playing)delay(40)
                clean()
                check(QaStartup.releases==QaStartup.count&&QaStartup.active==null)
                val finalTrace=trace(current)
                val released=finalTrace.getValue("releasedMs").toLong()
                check(finalTrace["cause"]=="NONE"&&released>=finalTrace.getValue("frameMs").toLong())
                check(QaStartup.errors==1)
                extra+=" FINAL_ATTEMPT="+current+" FINAL_RELEASE_MS="+released
                check(!loop.rejected&&loop.count.get()>=2&&loop.sent.get()>loop.headerSize)
                "PLAYER_FRAME_PASS=1 SECOND_FRAME_MS="+frame+extra+stats+" "+QaStartup.stats()+
                    " PLAYER_RELEASE_PASS=1 STARTUP_CHECK_PASS=1"
            }
            onResult(result)
        }catch(e:Exception){
            if(e is CancellationException&&e !is TimeoutCancellationException)throw e
            visible=false
            onResult("FAILED_STARTUP_"+phase+"_"+e.javaClass.simpleName+" line="+
                e.stackTrace.firstOrNull{it.fileName=="V6113Startup.kt"}?.lineNumber+" "+QaStartup.stats()+
                    " ERROR_MIME="+QaStartup.errorMime+" OPEN_AT_MS="+QaStartup.start)
        }finally{BlofyUiAudio.setAutoXray(c,previousXray)}
    }
}

/** The replacement may be allocated during composition. Measure when each becomes active
 * and when it opens media, independently of the UI's allocation order. */
internal object QaStartup {
    var active:ExoPlayer?=null
    var sentAt=0L
    var observedAt=0L
    var firstReleasedAt=0L
    var openedAt=0L
    var renderedAt=0L
    var errors=0
    var errorCode=0
    var errorMediaId=""
    var errorMime=""
    var genuine=false
    val gate=java.util.concurrent.CountDownLatch(1)
    var errorPosition=-1L
    var beforeFrame=false
    @Volatile var targetRan=false
    // Deliver an ExoPlaybackException via Media3's playback thread. No direct
    // onPlayerError call, error-identity bypass, player stop or recovery trigger.
    fun failOnPlaybackThread(p:ExoPlayer,format:androidx.media3.common.Format,audio:Boolean){
        check(p===active&&count==1&&sentAt==0L&&p.playerError==null&&p.playWhenReady&&!p.isPlaying)
        check(PlaybackException.ERROR_CODE_DECODING_FAILED==4003)
        sentAt=playbackClockMs()
        p.createMessage { _,_ ->
            val fault=ExoPlaybackException.createForRenderer(
                IllegalStateException("QA startup renderer error"),
                if(audio)"QA audio" else "QA video",if(audio)1 else 0,
                format,C.FORMAT_HANDLED,false,PlaybackException.ERROR_CODE_DECODING_FAILED)
            targetRan=true
            gate.countDown()
            throw fault
        }.send()
    }
    fun observed(p:ExoPlayer,e:PlaybackException){
        errors++
        if(errors!=1)return
        observedAt=playbackClockMs()
        errorCode=e.errorCode
        errorPosition=p.currentPosition
        beforeFrame=renderedAt==0L&&!p.isPlaying
        errorMediaId=p.currentMediaItem?.mediaId.orEmpty()
        val failure=e as? ExoPlaybackException
        errorMime=failure?.rendererFormat?.sampleMimeType.orEmpty()
        genuine=targetRan&&active===p&&p.playerError===e&&failure?.type==ExoPlaybackException.TYPE_RENDERER
    }
    var count=0
    var opens=0
    var releases=0
    var vlcCount=0
    var start=-1L
    var lastUrl=""
    var overlap=false
    var videoDecoder="unknown"
    var audioDecoder="unknown"
    fun attach(p:ExoPlayer){
        if(active!=null||count!=releases)overlap=true
        active=p
        count++
        renderedAt=0L
        videoDecoder="unknown"
        audioDecoder="unknown"
        p.addAnalyticsListener(object:AnalyticsListener{
            override fun onRenderedFirstFrame(eventTime:AnalyticsListener.EventTime,output:Any,renderTimeMs:Long){
                if(active===p&&renderedAt==0L)renderedAt=playbackClockMs()
            }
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
        openedAt=playbackClockMs()
        start=offset
        lastUrl=url
    }
    fun detach(p:ExoPlayer){
        if(active!==p)overlap=true
        active=null
        if(releases==0)firstReleasedAt=playbackClockMs()
        releases++
    }
    fun software():String=runCatching{
        if(android.os.Build.VERSION.SDK_INT<29)"unknown"
        else android.media.MediaCodecList(android.media.MediaCodecList.ALL_CODECS).codecInfos
            .firstOrNull{!it.isEncoder&&it.name==videoDecoder}?.isSoftwareOnly?.toString()?:"unknown"
    }.getOrDefault("unknown")
    fun stats()="PLAYERS="+count+" OPENS="+opens+" RELEASES="+releases+" ACTIVE_OVERLAP="+overlap+
        " VLC_COUNT="+vlcCount+" ERROR_COUNT="+errors+" CALLBACK_CODE="+errorCode+
        " BEFORE_FRAME="+beforeFrame+" ERROR_AT_MS="+errorPosition+
        " GENUINE_CALLBACK="+genuine+" TARGET_RAN="+targetRan+" VIDEO_DECODER="+videoDecoder+" AUDIO_DECODER="+audioDecoder
}
