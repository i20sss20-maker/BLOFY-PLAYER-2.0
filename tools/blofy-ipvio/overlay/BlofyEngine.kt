package com.ipvio.stream

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cronet.CronetDataSource
import androidx.media3.datasource.cronet.CronetUtil
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.chromium.net.CronetEngine
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import kotlinx.coroutines.delay
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal object BlofyEnginePrefs {
    private fun prefs(c:Context)=c.applicationContext.getSharedPreferences("blofy_engine",Context.MODE_PRIVATE)
    fun engine(c:Context)=prefs(c).getInt("engine",0).coerceIn(0,3)
    fun network(c:Context)=prefs(c).getInt("network",0).coerceIn(0,3)
    fun setEngine(c:Context,v:Int){prefs(c).edit().putInt("engine",v.coerceIn(0,3)).apply()}
    fun setNetwork(c:Context,v:Int){prefs(c).edit().putInt("network",v.coerceIn(0,3)).apply()}
    fun vlcAllowed(req:PlayReq):Boolean{
        if(req.live||req.archive!=null||BlofyScopedPlayback.reserved(req.url))return false
        val u=req.url.toHttpUrlOrNull()?:return false
        return u.username.isEmpty()&&u.password.isEmpty()&&u.host!="blofyplayer.com"&&!u.host.endsWith(".blofyplayer.com")
    }
}

@androidx.media3.common.util.UnstableApi
internal object BlofyNetwork {
    private val executor by lazy{Executors.newFixedThreadPool(2)}
    private val ok by lazy{OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(15,TimeUnit.SECONDS)
        .followRedirects(true).followSslRedirects(false).retryOnConnectionFailure(false).build()}
    private var engine:CronetEngine?=null
    private var lastProbe=0L
    private fun cronet(ctx:Context):CronetEngine?=synchronized(this){
        engine?.let{return@synchronized it}
        val now=android.os.SystemClock.elapsedRealtime()
        if(lastProbe!=0L&&now-lastProbe<300_000L)return@synchronized null
        lastProbe=now
        runCatching{CronetUtil.buildCronetEngine(ctx.applicationContext)}.getOrNull().also{engine=it}
    }
    fun factory(ctx:Context,http:DefaultHttpDataSource.Factory):DataSource.Factory=DataSource.Factory{
        object:DataSource{
            private var current:DataSource?=null
            private val listeners=ArrayList<TransferListener>()
            override fun addTransferListener(l:TransferListener){listeners.add(l);current?.addTransferListener(l)}
            private fun openWith(factory:DataSource.Factory,s:DataSpec):Long{
                val d=factory.createDataSource()
                listeners.forEach(d::addTransferListener);current=d
                return try{d.open(s)}catch(e:Exception){runCatching{d.close()};current=null;throw e}
            }
            override fun open(s:DataSpec):Long{
                check(current==null)
                val fallback=DefaultDataSource.Factory(ctx,http)
                val raw=s.uri.toString()
                val u=raw.toHttpUrlOrNull()
                if(u==null||BlofyScopedPlayback.reserved(raw)||u.host=="blofyplayer.com"||u.host.endsWith(".blofyplayer.com"))return openWith(fallback,s)
                val mode=BlofyEnginePrefs.network(ctx)
                val preferred:HttpDataSource.Factory?=when(mode){
                    1->null
                    2->cronet(ctx)?.let{CronetDataSource.Factory(it,executor).setConnectionTimeoutMs(10_000).setReadTimeoutMs(15_000)}
                    3->OkHttpDataSource.Factory(ok)
                    // Auto never initializes a second networking engine on the first media open.
                    // Reuse the pooled HTTP client; explicit Cronet remains available in settings.
                    else->OkHttpDataSource.Factory(ok)
                }
                if(preferred==null)return openWith(fallback,s)
                return try{openWith(DefaultDataSource.Factory(ctx,preferred),s)}catch(e:IOException){
                    val causes=generateSequence<Throwable>(e){it.cause}.take(8)
                    if(causes.any{it is HttpDataSource.InvalidResponseCodeException||it is javax.net.ssl.SSLException||it is java.io.InterruptedIOException&&it !is java.net.SocketTimeoutException}||Thread.currentThread().isInterrupted)throw e
                    openWith(fallback,s)
                }
            }
            override fun read(b:ByteArray,o:Int,n:Int)=checkNotNull(current).read(b,o,n)
            override fun getUri():Uri?=current?.uri
            override fun getResponseHeaders():Map<String,List<String>> =current?.responseHeaders?:emptyMap()
            override fun close(){val d=current;current=null;d?.close()}
        }
    }
}
private fun bt(ar:String,en:String)=if(Lang.code()=="ar")ar else en

@Composable
internal fun BlofyEngineSettings(ctx:Context){
    var e by remember{mutableIntStateOf(BlofyEnginePrefs.engine(ctx))}
    var n by remember{mutableIntStateOf(BlofyEnginePrefs.network(ctx))}
    val engines=listOf("Auto","Media3","VLC","VLC Software")
    val transports=listOf("Auto","HTTP","Cronet","OkHttp")
    SelectRow(bt("محرك التشغيل","Playback engine"),engines[e],engines,e){e=it;BlofyEnginePrefs.setEngine(ctx,it)}
    SelectRow(bt("محرك الاتصال","Network transport"),transports[n],transports,n){n=it;BlofyEnginePrefs.setNetwork(ctx,it)}
    Text(bt("VLC للمحتوى الخارجي المسجل فقط. المحتوى المحمي يبقى في مسار BLOFY الآمن.","VLC is for external VOD only. Protected content stays on BLOFY secure playback."),color=Muted,fontSize=14.sp,raw=true)
}

@Composable
internal fun BlofyVlcScreen(req:PlayReq,software:Boolean,onNative:(PlayReq)->Unit,onBack:()->Unit,autoReturnToNative:Boolean=false){
    val ctx=LocalContext.current
    var view by remember{mutableStateOf<VLCVideoLayout?>(null)}
    var active by remember{mutableStateOf<MediaPlayer?>(null)}
    var ready by remember{mutableStateOf(false)}
    var failed by remember{mutableStateOf(false)}
    var playing by remember{mutableStateOf(false)}
    var position by remember{mutableLongStateOf(req.startMs.coerceAtLeast(0L))}
    var duration by remember{mutableLongStateOf(0L)}
    val focus=remember{FocusRequester()}
    BackHandler{onBack()}
    LaunchedEffect(Unit){runCatching{focus.requestFocus()}}
    DisposableEffect(Unit){AppNav.playing=true;LivePreviewHub.stopNow();onDispose{AppNav.playing=false}}
    KeepScreenOn("blofy-vlc",!failed)
    val lifecycle=remember(ctx){generateSequence<Context>(ctx){(it as? android.content.ContextWrapper)?.baseContext}.filterIsInstance<androidx.activity.ComponentActivity>().firstOrNull()?.lifecycle}
    DisposableEffect(lifecycle,active){
        var resume=false
        val observer=LifecycleEventObserver{_,event->
            val p=active
            if(p!=null)when(event){
                Lifecycle.Event.ON_PAUSE->{resume=p.isPlaying;runCatching{p.pause()}}
                Lifecycle.Event.ON_RESUME->{if(resume&&!failed)runCatching{p.play()};resume=false}
                else->Unit
            }
        }
        lifecycle?.addObserver(observer);onDispose{lifecycle?.removeObserver(observer)}
    }
    LaunchedEffect(view,req.url,software){
        val layout=view?:return@LaunchedEffect
        if(!BlofyEnginePrefs.vlcAllowed(req)){failed=true;return@LaunchedEffect}
        delay(200)
        var lib:LibVLC?=null
        var player:MediaPlayer?=null
        var alive=true
        val handler=Handler(Looper.getMainLooper())
        var resumePending=req.startMs>0L
        var observed=false
        fun save(){
            if(observed&&position>0L){
                EpProgress.put(ctx,req.itemId,req.season,req.episode,position,duration)
                WatchStore.save(ctx,Entry(req.itemId,req.title,req.url,position,duration,System.currentTimeMillis(),req.season,req.episode))
            }
        }
        try{
            val l=LibVLC(ctx.applicationContext,arrayListOf("--network-caching=2000"));lib=l
            val p=MediaPlayer(l);player=p
            p.attachViews(layout,null,true,false)
            p.setEventListener{event->
                val type=event.type
                handler.post{if(alive)when(type){
                    MediaPlayer.Event.Playing->{playing=true;ready=true}
                    MediaPlayer.Event.Paused->playing=false
                    MediaPlayer.Event.EncounteredError->{Diag.note("BLOFY VLC playback error");failed=true;playing=false}
                    MediaPlayer.Event.EndReached->{playing=false;onBack()}
                }}
            }
            val m=Media(l,Uri.parse(req.url))
            try{m.setHWDecoderEnabled(!software,false);p.media=m}finally{m.release()}
            active=p;p.play()
            val start=android.os.SystemClock.elapsedRealtime()
            var lastSave=start
            while(!failed){
                delay(500)
                if(resumePending&&p.isSeekable&&ready){p.time=req.startMs;resumePending=false}
                if(!resumePending&&ready&&p.time>=0L){position=p.time;observed=true}
                duration=p.length.coerceAtLeast(0L)
                val now=android.os.SystemClock.elapsedRealtime()
                if(now-lastSave>=5000L){save();lastSave=now}
                if(!ready&&now-start>=20_000L){Diag.note("BLOFY VLC start timeout");failed=true}
            }
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){Diag.note("BLOFY VLC failure: "+e.javaClass.simpleName);failed=true}
        catch(e:LinkageError){Diag.note("BLOFY VLC native library failure: "+e.javaClass.simpleName);failed=true}
        finally{
            alive=false;handler.removeCallbacksAndMessages(null)
            runCatching{save()};active=null
            player?.let{p->runCatching{p.setEventListener(null)};runCatching{p.stop()};runCatching{p.detachViews()};runCatching{p.release()}}
            lib?.let{runCatching{it.release()}}
        }
    }
    LaunchedEffect(failed,active,autoReturnToNative){
        if(failed&&active==null&&autoReturnToNative){
            Diag.note("BLOFY VLC failed; returning to Media3 once")
            onNative(req.copy(startMs=position))
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)){
        AndroidView(factory={c->VLCVideoLayout(c).also{view=it}},modifier=Modifier.fillMaxSize())
        if(!ready||failed)Text(if(failed)bt("تعذر التشغيل بمحرك VLC","VLC could not play this source")else bt("جاري تشغيل محرك التوافق…","Starting compatibility player…"),modifier=Modifier.align(Alignment.Center),color=Color.White,fontSize=20.sp,raw=true)
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha=.84f)).padding(16.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
            Text(if(software)"VLC · SW" else "VLC · Auto",color=Accent2,fontSize=15.sp,raw=true)
            FocusButton(if(playing)bt("إيقاف مؤقت","Pause")else bt("تشغيل","Play"),Modifier.focusRequester(focus),primary=true){active?.let{p->if(p.isPlaying)p.pause()else p.play()}}
            FocusButton("−10s"){active?.let{p->if(p.isSeekable)p.time=(p.time-10_000L).coerceAtLeast(0L)}}
            FocusButton("+10s"){active?.let{p->if(p.isSeekable)p.time=(p.time+10_000L).coerceAtMost(p.length.coerceAtLeast(0L))}}
            Text((position/1000).toString()+" / "+(duration/1000)+" s",color=Muted,fontSize=14.sp,raw=true)
            FocusButton("Media3"){onNative(req.copy(startMs=position))}
            FocusButton(bt("رجوع","Back")){onBack()}
        }
    }
}
