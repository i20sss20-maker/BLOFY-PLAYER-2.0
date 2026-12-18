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
private class HevcLoopback(
    val movie:ByteArray,val code:Int,val width:Int,val height:Int
):java.io.Closeable{
    val codec by lazy{
        // ISO/IEC 14496-15 HEVC configuration record in this generated fast-start file.
        val off=(4 until minOf(65536,movie.size-20)).first{n->
            movie[n].toInt()==104&&movie[n+1].toInt()==118&&movie[n+2].toInt()==99&&movie[n+3].toInt()==67
        }+4
        val data=java.nio.ByteBuffer.wrap(movie)
        check(movie[off].toInt()==1&&(movie[off+1].toInt() and 31)==2)
        val compat=Integer.reverse(data.getInt(off+2)).toUInt().toString(16)
        val level=movie[off+12].toInt() and 255
        val constraints=(off+6..off+11).map{movie[it].toInt() and 255}.dropLastWhile{it==0}
        "hvc1.2."+compat+".L"+level+constraints.joinToString(""){"."+it.toString(16).uppercase().padStart(2,'0')}
    }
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
        val attempt=QaHevc.current
        val guarded=QaHevc.vlcStarts>0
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
        if(!guarded&&attempt!=null&&!attempt.targetRan){
            // Let each primary attempt enter real HTTP buffering without a sample race.
            // Defer the moov box so an emulator's own codec list cannot preempt the chosen fault.
            val prefix=minOf(32,last+1)-pos
            if(prefix>0)send(prefix)
            if(start==0&&pos>=32)attempt.started=true
            if(pos<=last){
                if(!attempt.gate.await(12L,java.util.concurrent.TimeUnit.SECONDS)){
                    rejected=true
                    return
                }
                Thread.sleep(140L)
            }
        }
        while(pos<=last)send(minOf(65536,last-pos+1))
    }
    fun evidence()="CASE="+code+" SOURCE=HEVC_MAIN10 SIZE="+width+"x"+height+
        " CODEC="+codec+" AUDIO=AC3_5.1 HTTP_GET="+count.get()+" HEAD="+heads.get()+" RANGES="+ranges.get()+
        " FD_GET="+guardedGets.get()+" FD_RANGE="+guardedRanges.get()+" FD_SENT_BYTES="+guardedBytes.get()
    override fun close(){
        runCatching{listener.close()}
        io.shutdownNow()
        open.forEach{socket->runCatching{socket.close()}}
        worker.interrupt()
    }
}

@Composable
internal fun V6114Hevc(c:MainActivity){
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
                val code=listOf(4001,4003).single{File(c.filesDir,"qa_case_"+it).exists()}
                val h=c.assets.open("qa-height.txt").bufferedReader().use{it.readText().trim().toInt()}
                check(h==720||h==2160)
                val movie=c.assets.open("hevc.mp4").use{it.readBytes()}
                check(movie.size>512)
                HevcLoopback(movie,code,if(h==720)1280 else 3840,h)
            }
            service=loop
            QaHevc.expected=loop.url
            val stub=Item("qa-"+loop.code,Kind.MOVIE,"Test HEVC",2025,loop.url,null,"QA")
            PlaylistStore.qa6114Install(c,loop.url.substringBeforeLast('/')+"/list.m3u",stub)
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
        PlayReq("فحص التشغيل",loop.url,"qa-"+loop.code,false,0L)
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
        fun clean(){
            check(!unexpectedlyClosed&&!QaHevc.overlap&&!loop.rejected&&QaHevc.vlcStarts<=1)
            check(!QaHevc.vlcReleased)
        }
        try{
            BlofyUiAudio.setAutoXray(c,false)
            val result=withTimeout(55000L){
                check(BlofyEnginePrefs.engine(c)==0&&req.alts.isEmpty()&&req.startMs==0L)
                val attempts=mutableListOf<String>()
                val begun=playbackClockMs()
                while(QaHevc.vlcStarts==0){
                    phase="opening"
                    clean()
                    val a=QaHevc.current
                    if(a==null||!a.started||a.targetRan){delay(40L);continue}
                    check(a.number==attempts.size+1&&a.number in 1..2)
                    val player=a.p
                    check(RemoteHub.player===player&&player.playWhenReady&&a.url==req.url&&a.position==0L)
                    val item=checkNotNull(player.currentMediaItem)
                    val id=item.mediaId.removePrefix("b61-")
                    check(item.localConfiguration?.uri?.toString()==req.url&&id.toLong()>0L&&id !in attempts)
                    phase="buffering_"+a.number
                    File(c.filesDir,"qa_initial").writeText("YES")
                    delay(650L)
                    check(player.playerError==null&&player.playbackState==Player.STATE_BUFFERING)
                    check(!player.isPlaying&&player.currentPosition==0L&&!a.frame)
                    val pre=trace(id)
                    check(pre["frameMs"]=="-1"&&pre["playingMs"]=="-1"&&pre.getValue("byteMs").toLong()>=0L)
                    val format=androidx.media3.common.Format.Builder()
                        .setSampleMimeType("video/hevc").setWidth(loop.width).setHeight(loop.height)
                        .setCodecs(loop.codec)
                        .setFrameRate(15f).build()
                    phase="fault_"+a.number
                    a.fail(loop.code,format)
                    withTimeout(10000L){
                        while(a.releasedAt==0L){check(!QaHevc.overlap&&!unexpectedlyClosed);delay(45L)}
                    }
                    check(a.targetRan&&a.genuine&&a.error==loop.code&&a.callbacks==1&&a.errorAt==0L&&!a.frame)
                    val failed=trace(id)
                    check(failed["code"]==loop.code.toString()&&failed["cause"]=="DECODER")
                    check(failed["decoderTrack"]=="VIDEO"&&failed["afterFrame"]=="false")
                    check(failed["frameMs"]=="-1"&&failed["playingMs"]=="-1"&&failed.getValue("releasedMs").toLong()>=0L)
                    attempts.add(id)
                    android.util.Log.i("HEVC-QA","attempt="+a.number+" listener="+a.error+" atMs="+a.errorAt+
                        " releaseMs="+(a.releasedAt-a.observedAt))
                }
                phase="software"
                clean()
                check(attempts.size in 1..2&&attempts.size==QaHevc.count&&QaHevc.count==QaHevc.releases)
                check(QaHevc.genuineCallbacks==attempts.size&&QaHevc.software&&QaHevc.sameSource&&QaHevc.start==0L)
                check(QaHevc.current==null&&RemoteHub.player==null&&QaHevc.swAt>=QaHevc.lastRelease)
                phase="vout"
                while(QaHevc.vouts.get()<1||QaHevc.samples<2||!QaHevc.attached){
                    clean()
                    delay(80)
                }
                phase="motion"
                File(c.filesDir,"qa_motion").writeText("YES")
                while(!File(c.filesDir,"qa_rgb").exists()||QaHevc.advance()<2200L||QaHevc.samples<5){
                    clean()
                    delay(90)
                }
                clean()
                check(loop.guardedGets.get()>0&&loop.guardedBytes.get()>0&&QaHevc.fdBytes.get()>0)
                check(QaHevc.vlcStarts==1&&QaHevc.current==null&&RemoteHub.player==null)
                phase="release"
                visible=false
                while(AppNav.playing||!QaHevc.vlcReleased)delay(40)
                phase="fd_release"
                withTimeout(8000L){while(QaHevc.fdReleased.get()<1)delay(45)}
                check(RemoteHub.player==null&&!QaHevc.overlap&&QaHevc.vlcStarts==1)
                val report=BlofyHealth.report(c).lineSequence().single{it.contains(" FILM VLC_SW ")}
                check("cause=NONE" in report&&"releasedMs=-1" !in report&&"playingMs=-1" !in report)
                "HEVC_MAIN10_PASS=1 AUTO=1 NO_ALTS=1 INJECTED="+loop.code+" NATIVE_IDS="+attempts.joinToString(",")+
                    " BEFORE_FRAME=1 ERROR_AT_MS=0 SAME_ASSET=1 VLC_RELEASE_PASS=1 VIDEO_MOTION_PASS=1"+
                    " LAST_FAULT_TO_SW_MS="+(QaHevc.swAt-QaHevc.lastFault)+
                    " LAST_FAULT_TO_PLAY_MS="+(QaHevc.playAt-QaHevc.lastFault)+" WALL_MS="+(playbackClockMs()-begun)+
                    " "+QaHevc.stats()
            }
            onResult(result)
        }catch(e:Exception){
            if(e is CancellationException&&e !is TimeoutCancellationException)throw e
            visible=false
            onResult("FAILED_HEVC_"+phase+"_"+e.javaClass.simpleName+" line="+
                e.stackTrace.firstOrNull{it.fileName=="V6114Hevc.kt"}?.lineNumber+" "+QaHevc.stats())
        }finally{BlofyUiAudio.setAutoXray(c,previousXray)}
    }
}

/** Observer-only instrumentation, apart from the controlled playback-thread renderer failure. */
internal object QaHevc {
    class Attempt(val p:ExoPlayer,val number:Int){
        val gate=java.util.concurrent.CountDownLatch(1)
        @Volatile var started=false
        @Volatile var targetRan=false
        var url=""
        var position=-1L
        var frame=false
        var callbacks=0
        var error=0
        var errorAt=-1L
        var observedAt=0L
        var releasedAt=0L
        var genuine=false
        fun fail(code:Int,format:androidx.media3.common.Format){
            check(p===RemoteHub.player&&!targetRan&&code in listOf(4001,4003))
            p.createMessage { _,_ ->
                val fault=ExoPlaybackException.createForRenderer(
                    IllegalStateException("QA simulated HEVC decoder failure"),"QA HEVC",0,
                    format,C.FORMAT_HANDLED,false,code)
                targetRan=true
                gate.countDown()
                throw fault
            }.send()
        }
    }
    @Volatile var current:Attempt?=null
    @Volatile var vlcStarts=0
    @Volatile var vlcReleased=false
    var expected=""
    var count=0
    var releases=0
    var overlap=false
    var genuineCallbacks=0
    var lastFault=0L
    var lastRelease=0L
    var software=false
    var sameSource=false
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
        })
    }
    fun opened(p:ExoPlayer,url:String,offset:Long){
        val a=current
        if(a==null||p!==a.p||count!=releases+1||a.url.isNotEmpty()){overlap=true;return}
        a.url=url
        a.position=offset
    }
    fun observed(p:ExoPlayer,e:PlaybackException){
        val a=current
        if(a==null||p!==a.p){overlap=true;return}
        a.callbacks++
        a.error=e.errorCode
        a.errorAt=p.currentPosition
        a.observedAt=playbackClockMs()
        lastFault=a.observedAt
        val failure=e as? ExoPlaybackException
        a.genuine=a.targetRan&&p.playerError===e&&failure?.type==ExoPlaybackException.TYPE_RENDERER&&
            failure?.rendererFormat?.sampleMimeType=="video/hevc"&&!p.isPlaying
        if(a.genuine)genuineCallbacks++
    }
    fun detach(p:ExoPlayer){
        val a=current
        if(a==null||p!==a.p){overlap=true;return}
        a.releasedAt=playbackClockMs()
        lastRelease=a.releasedAt
        current=null
        releases++
    }
    fun vlc(req:PlayReq,sw:Boolean){
        if(current!=null||count!=releases||RemoteHub.player!=null)overlap=true
        swAt=playbackClockMs()
        software=sw
        sameSource=req.url==expected&&req.alts.isEmpty()
        start=req.startMs
        vlcStarts++
    }
    fun sample(t:Long,playing:Boolean,view:Boolean){
        if(current!=null||RemoteHub.player!=null||count!=releases)overlap=true
        if(!playing||t<0L)return
        attached=attached||view
        if(samples++==0){first=t;playAt=playbackClockMs()}
        last=t
    }
    fun stats()="NATIVE_ATTEMPTS="+count+" NATIVE_RELEASES="+releases+" GENUINE_CALLBACKS="+genuineCallbacks+
        " ACTIVE_OVERLAP="+overlap+" VLC_COUNT="+vlcStarts+" SOFTWARE="+software+" VOUT="+vouts.get()+
        " VIEW_ATTACHED="+attached+" SAMPLES="+samples+" VLC_DELTA_MS="+advance()+" VLC_RELEASED="+vlcReleased+
        " FD_READ_BYTES="+fdBytes.get()+" FD_RELEASES="+fdReleased.get()
}
