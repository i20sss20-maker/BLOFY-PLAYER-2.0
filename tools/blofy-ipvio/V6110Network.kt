package com.ipvio.stream

import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import android.os.SystemClock
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.io.File

// Disposable debug application on an empty emulator. No pass-through network requests.
internal object RecoveryProbe : okhttp3.Interceptor {
    const val COUNT = 1080
    val rendered = ConcurrentHashMap.newKeySet<Int>()
    val imageGets = AtomicInteger()
    val batches = AtomicInteger()
    val calls = AtomicInteger()
    val limited = AtomicInteger()
    val transient = AtomicInteger()
    val noImage = AtomicInteger()
    val hinted = AtomicInteger()
    val dropCount = AtomicInteger()
    val seriesReplies = AtomicInteger()
    val seriesAttempts = AtomicInteger()
    @Volatile var lastDroppedAt = 0L
    @Volatile var seriesDelay = 0L
    @Volatile var seriesOpenedMs = 0L
    @Volatile var movieOpenedMs = 0L
    @Volatile var tappedAt = 0L
    @Volatile var switchCount = 0
    @Volatile var beats = 0
    @Volatile var biggestBeat = 0L
    @Volatile var slowBeats = 0
    @Volatile var slowStarted = 0L
    @Volatile var slowLoaded = 0L
    @Volatile var switchAfterDrop = 0L
    fun painted(id:Int) {
        rendered.add(id)
        if(id==50002 && slowLoaded==0L && slowStarted>0)slowLoaded=SystemClock.elapsedRealtime()-slowStarted
    }
    fun expected(id:Int)=if(id==50003)noImage.get()>0 && !rendered.contains(id) else rendered.contains(id)
    @Volatile var retryAt = 0L
    @Volatile var recoveredMs = 0L
    @Volatile var touched = 0
    @Volatile var displayed = 0
    @Volatile var violation = false
    val poster by lazy {
        val b = android.graphics.Bitmap.createBitmap(112,168,android.graphics.Bitmap.Config.ARGB_8888)
        b.eraseColor(0xff2d647b.toInt())
        val canvas=android.graphics.Canvas(b)
        val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color=0xff88dbc6.toInt()
        canvas.drawCircle(56f,74f,32f,paint)
        val stream=java.io.ByteArrayOutputStream()
        b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,stream)
        b.recycle()
        stream.toByteArray()
    }
    fun stats()="rendered="+rendered.size+" gets="+imageGets.get()+" batches="+batches.get()+" details="+calls.get()+
        " cooldown="+limited.get()+" retryMs="+recoveredMs+" injected="+transient.get()+" tapped="+touched+" displayed="+displayed+" violation="+violation+
        " slowCoverMs="+slowLoaded+" slowRequests="+hinted.get()+" permanent404s="+noImage.get()+
        " dropped="+dropCount.get()+" switches="+switchCount+" switchMs="+switchAfterDrop+
        " seriesAttempts="+seriesAttempts.get()+" seriesResponses="+seriesReplies.get()+" seriesAfterDropMs="+seriesDelay+
        " movieOpenMs="+movieOpenedMs+" seriesOpenMs="+seriesOpenedMs+
        " mainHeartbeats="+beats+" mainMaxGapMs="+biggestBeat+" slowHeartbeats="+slowBeats
    override fun intercept(chain:okhttp3.Interceptor.Chain):okhttp3.Response{
        val r=chain.request()
        val builder=okhttp3.Response.Builder().request(r).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
        if(r.header("Authorization")!=null)violation=true
        if(r.url.host=="image.tmdb.org"){
            imageGets.incrementAndGet()
            val id=r.url.encodedPath.substringAfterLast("/QA").substringBefore(".png").toIntOrNull()
            if(id==50001&&transient.compareAndSet(0,1))throw java.net.SocketTimeoutException("fixture")
            if(id==50003){
                noImage.incrementAndGet()
                return builder.code(404).message("No image").body("".toResponseBody(null)).build()
            }
            if(id==50002)Thread.sleep(400L)
            return builder.header("Content-Type","image/png").header("Content-Length",poster.size.toString())
                .body(poster.toResponseBody("image/png".toMediaType())).build()
        }
        if(r.url.host!="api.blofyplayer.com")violation=true
        val buf=okio.Buffer()
        r.body?.writeTo(buf)
        val raw=buf.readUtf8()
        if("example.invalid" in raw||"secret" in raw||"fixture-private" in raw||"account_ratings" in raw)violation=true
        val q=if(raw.isEmpty())JSONObject() else JSONObject(raw)
        val reply=when {
            r.url.encodedPath.endsWith("/config")->JSONObject("""{"enabled":true,"providers":{"tmdb":true,"imdb":true}}""")
            q.optString("action")=="poster_batch"->{
                batches.incrementAndGet()
                val rows=q.getJSONArray("items")
                if(rows.length() !in 1..12)violation=true
                val out=org.json.JSONArray()
                for(idx in 0 until rows.length()){
                    val w=rows.getJSONObject(idx)
                    val row=JSONObject().put("kind",w.getString("kind")).put("tmdbId",w.optInt("tmdbId")).put("index",idx)
                        .put("status","hit").put("ttlMs",300000).put("ratings",JSONObject("""{"imdb":8.1,"tmdb":8.2,"trakt":8.3,"rt_critics":91,"rt_audience":92}"""))
                    if(w.optInt("tmdbId")==50002){
                        if(hinted.incrementAndGet()==1){
                            slowStarted=SystemClock.elapsedRealtime()
                            Thread.sleep(1250L)
                        }
                        row.put("artwork",org.json.JSONArray().put("https://image.tmdb.org/t/p/w500/QA50002.png"))
                    }
                    out.put(row)
                }
                JSONObject().put("status","ready").put("items",out)
            }
            q.optString("action").isBlank() && q.optInt("tmdbId")>0 && q.optInt("tmdbId")==touched -> {
                val now=SystemClock.elapsedRealtime()
                val id=q.getInt("tmdbId")
                calls.incrementAndGet()
                val series=q.optString("kind")=="series"
                if(series)seriesAttempts.incrementAndGet()
                if(series && dropCount.compareAndSet(0,1)){
                    lastDroppedAt=SystemClock.elapsedRealtime()
                    throw java.io.IOException("simulated disconnect")
                }
                if(series){
                    Thread.sleep(1450L)
                    if(!chain.call().isCanceled() && seriesReplies.incrementAndGet()==1)
                        seriesDelay=SystemClock.elapsedRealtime()-lastDroppedAt
                }
                if(!series&&limited.compareAndSet(0,1)){
                    retryAt=now
                    builder.code(429).message("Too Many Requests").header("Retry-After","5")
                    JSONObject().put("status","deferred")
                }else{
                    if(recoveredMs==0L)recoveredMs=now-retryAt
                    if(now-retryAt<5000L)violation=true
                    val metadata=JSONObject().put("id",id).put("kind",q.getString("kind")).put("releaseDate","2025-04-01")
                        .put("title",q.getString("title")).put("overview","Verified sample "+id).put("runtimeMinutes",96)
                    val result=JSONObject().put("tmdb",JSONObject().put("confidence",100).put("metadata",metadata))
                    JSONObject().put("status","matched").put("results",result).put("ttlMs",30000)
                }
            }
            else -> JSONObject().put("status","miss")
        }
        return builder.header("Content-Type","application/json").body(reply.toString().toResponseBody("application/json".toMediaType())).build()
    }
}

@Composable
internal fun V6110Network(c: MainActivity){
    val probe=RecoveryProbe
    remember{
        check(BuildConfig.DEBUG && c.packageName=="tv.blofy.player.v2.stream.test")
        General.setLang(c,"ar")
        AppSettings.init(c); WatchStore.init(c); History.init(c); Library.init(c)
        QualityStore.init(c); PrivateCats.init(c); PlaybackPrefs.init(c); PlayerSync.init(c)
        AudioLevel.init(c); DeadLinks.init(c); ChannelLists.init(c); Reminders.init(c)
        Look.motionChoice=2
        General.setLibrarySync(c,false); General.setTrailerHome(c,false); General.setTrailerPreview(c,false)
        General.setPerRow(c,8); General.setCardView(c,1,0); BrowsePrefs.set(c,false)
        true
    }
    val tvTarget=remember{c.packageManager.hasSystemFeature("android.software.leanback")}
    val phaseFile=remember{File(c.filesDir,"qa_screen")}
    val next=remember{File(c.filesDir,"qa_next")}
    var browse by remember{mutableStateOf<BrowseState?>(null)}
    var chosen by remember{mutableStateOf<Item?>(null)}
    val grid=rememberLazyGridState()
    val selected=chosen
    if(selected!=null){
        DetailScreen(selected,listOf(selected),{_,_,_->},{},{},{})
    }else{
        browse?.let{state->key(state){
            BrowseScreen(state,grid,if(state.req.db?.kind==Kind.SERIES)2 else 1,{row->
                probe.tappedAt=SystemClock.elapsedRealtime()
                probe.touched=row.tmdb
                File(c.filesDir,"qa_tap_"+row.kind.name).writeText(row.tmdb.toString())
                chosen=row
            },{},{},all=state.req.items)
        }}?:BrandMark()
    }
    LaunchedEffect(Unit){
        val began=SystemClock.elapsedRealtime()
        val heartbeat=launch(Dispatchers.Main.immediate){
            var prev=SystemClock.uptimeMillis()
            while(isActive){
                delay(250L)
                val now=SystemClock.uptimeMillis()
                probe.biggestBeat=maxOf(probe.biggestBeat,now-prev)
                if(probe.slowStarted>0L&&probe.slowLoaded==0L)probe.slowBeats++
                prev=now
                probe.beats++
            }
        }
        var phase="start"
        var visited=0
        var crossings=0
        var distant=0
        suspend fun pauseForHost(step:String){
            phase=step
            phaseFile.writeText(step)
            withTimeout(48000L){while(!next.exists())delay(75)}
            next.delete()
        }
        try{
            withTimeout(18000L){while(!BlofyLaunch.dismissed)delay(100)}
            check(!DemoMode.active)
            phase="seed"
            val seeds=withContext(Dispatchers.IO){
                val writer=checkNotNull(CatalogWriter.start(c,610900,true))
                val head=ArrayList<Item>()
                for(kind in listOf(Kind.MOVIE,Kind.SERIES)){
                    val tv=kind==Kind.SERIES
                    for(n in 1..RecoveryProbe.COUNT){
                        val id=(if(tv)60000 else 50000)+n
                        val address="https://example.invalid/fixture-private/"+id+".mp4"
                        val row=Item("fixture-"+id,kind,"Sample Work "+id,2025,address,
                            if(id==50002)null else "https://image.tmdb.org/t/p/w500/QA"+id+".png","test-group",
                            episodes=if(tv)listOf(Episode(1,1,"Episode",address))else emptyList(),tmdb=id)
                        writer.sink(row)
                        if(n<=3)head.add(row)
                    }
                }
                check(writer.finish(ParsedPlaylist(head,emptyList()),emptySet(),emptyList(),all=true))
                checkNotNull(Catalog.get(c,610900))
                head
            }
            PlaylistStore.qaInstall(c,seeds)
            check(!PlaylistStore.loading && !BlofyAccountRatings.selected())
            for(kind in listOf(Kind.MOVIE,Kind.SERIES)){
                val label=kind.name
                val offset=if(kind==Kind.SERIES)60000 else 50000
                val req=BrowseReq(label,seeds.filter{it.kind==kind},sort=8,db=BrowseDbReq(kind,null))
                val screen=BrowseState(req).apply{sort=8}
                phase=label+"_open"
                browse=screen
                chosen=null
                withTimeout(20000L){while(screen.lastList?.size!=RecoveryProbe.COUNT||grid.layoutInfo.totalItemsCount!=RecoveryProbe.COUNT)delay(90)}
                val paged=screen.lastList as BrowsePaged
                suspend fun settled(target:Int){
                    phase=label+"_viewport_"+target
                    withTimeout(28000L){
                        while(true){
                            check(!paged.broken)
                            val layout=grid.layoutInfo
                            val indices=layout.visibleItemsInfo.filter{
                                it.offset.y<layout.viewportEndOffset&&it.offset.y+it.size.height>layout.viewportStartOffset
                            }.map{it.index}
                            if(target in indices&&indices.all{paged.at(it)?.tmdb==offset+it+1}){
                                val visible=indices.filter{idx->
                                    val row=layout.visibleItemsInfo.first{it.index==idx}
                                    row.offset.y+row.size.height/2 in layout.viewportStartOffset until layout.viewportEndOffset
                                }
                                if(visible.isNotEmpty()&&visible.all{idx->probe.expected(offset+idx+1)}){
                                    visited+=indices.size
                                    if(indices.first()/60!=indices.last()/60)crossings++
                                    if(kotlin.math.abs(screen.focused-target)>180)distant++
                                    break
                                }
                            }
                            delay(75)
                        }
                    }
                }
                grid.scrollToItem(0)
                settled(0)
                if(kind==Kind.MOVIE){
                    withTimeout(12000L){while(!probe.rendered.contains(50001))delay(80)}
                    check(probe.transient.get()==1)
                    withTimeout(16000L){while(!probe.expected(50002)||!probe.expected(50003))delay(100L)}
                    check(probe.slowLoaded>=1500L&&probe.slowBeats>0&&probe.hinted.get()>0)
                    pauseForHost("initial")
                }
                for(stop in listOf(296,536,776,1016)){
                    for(idx in listOf(stop,48,stop,stop-120,stop)){
                        grid.scrollToItem(idx)
                        withFrameNanos{}
                    }
                    settled(stop)
                }
                check(screen.lastList===paged)
                pauseForHost("tap_"+label)
                phase=label+"_tap"
                withTimeout(9000L){while(chosen==null)delay(80)}
                val target=checkNotNull(chosen)
                check(target.kind==kind&&target.tmdb in offset+1010..offset+1080)
                phase=label+"_detail"
                withTimeout(38000L){
                    if(tvTarget&&kind==Kind.SERIES){
                        while(probe.lastDroppedAt==0L)delay(25L)
                        delay(350L)
                        val generation=BlofyConnectivity.generation.value
                        BlofyConnectivity.reconnected()
                        check(BlofyConnectivity.generation.value>generation)
                        probe.switchAfterDrop=SystemClock.elapsedRealtime()-probe.lastDroppedAt
                        probe.switchCount++
                    }
                    while(probe.displayed!=target.tmdb)delay(80)
                }
                val elapsed=SystemClock.elapsedRealtime()-probe.tappedAt
                check(elapsed in 1L..39000L)
                if(kind==Kind.SERIES) probe.seriesOpenedMs=elapsed else probe.movieOpenedMs=elapsed
                check(probe.recoveredMs>=5000L&&!probe.violation)
                pauseForHost("detail_"+label)
            }
            check(probe.limited.get()==1 && probe.calls.get()>=3 && probe.batches.get()>0 && distant>0)
            check(probe.dropCount.get()==1&&probe.seriesDelay>=1400L&&probe.seriesReplies.get()>=1)
            check(probe.switchCount==(if(tvTarget)1 else 0))
            check(probe.beats>0&&probe.biggestBeat<60000L)
            check(!probe.rendered.contains(50003)&&probe.noImage.get()>0)
            File(c.filesDir,"qa_pass").writeText("RECOVERY_PASS viewportCards="+visited+" boundaryChecks="+crossings+
                " focusDistant="+distant+" gridJumps=40 kinds=2 "+probe.stats()+
                " elapsedMs="+(SystemClock.elapsedRealtime()-began)+" tv="+tvTarget+" NETWORK_RECOVERY_PASS")
            phaseFile.writeText("DONE")
        }catch(e:Exception){
            phaseFile.writeText("FAILED_"+phase+"_"+e.javaClass.simpleName+"_"+probe.stats())
        }finally{
            heartbeat.cancel()
        }
    }
}
