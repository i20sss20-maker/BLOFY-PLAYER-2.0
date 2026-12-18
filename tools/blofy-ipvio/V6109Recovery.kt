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
        " cooldown="+limited.get()+" retryMs="+recoveredMs+" injected="+transient.get()+" tapped="+touched+" displayed="+displayed+" violation="+violation
    override fun intercept(chain:okhttp3.Interceptor.Chain):okhttp3.Response{
        val r=chain.request()
        val builder=okhttp3.Response.Builder().request(r).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
        if(r.header("Authorization")!=null)violation=true
        if(r.url.host=="image.tmdb.org"){
            imageGets.incrementAndGet()
            val id=r.url.encodedPath.substringAfterLast("/QA").substringBefore(".png").toIntOrNull()
            if(id==50001&&transient.compareAndSet(0,1))throw java.net.SocketTimeoutException("fixture")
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
                    out.put(JSONObject().put("kind",w.getString("kind")).put("tmdbId",w.optInt("tmdbId")).put("index",idx)
                        .put("status","hit").put("ttlMs",300000).put("ratings",JSONObject("""{"imdb":8.1,"tmdb":8.2,"trakt":8.3,"rt_critics":91,"rt_audience":92}""")))
                }
                JSONObject().put("status","ready").put("items",out)
            }
            q.optString("action").isBlank() && q.optInt("tmdbId")>0 && q.optInt("tmdbId")==touched -> {
                val now=SystemClock.elapsedRealtime()
                val id=q.getInt("tmdbId")
                calls.incrementAndGet()
                if(limited.compareAndSet(0,1)){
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
internal fun V6109Recovery(c: MainActivity){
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
                probe.touched=row.tmdb
                chosen=row
            },{},{},all=state.req.items)
        }}?:BrandMark()
    }
    LaunchedEffect(Unit){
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
                            "https://image.tmdb.org/t/p/w500/QA"+id+".png","test-group",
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
                    withTimeout(17000L){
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
                                if(visible.isNotEmpty()&&visible.all{idx->probe.rendered.contains(offset+idx+1)}){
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
                withTimeout(35000L){while(probe.displayed!=target.tmdb)delay(100)}
                check(probe.recoveredMs>=5000L&&!probe.violation)
                pauseForHost("detail_"+label)
            }
            check(probe.limited.get()==1 && probe.calls.get()>=3 && probe.batches.get()>0 && distant>0)
            File(c.filesDir,"qa_pass").writeText("RECOVERY_PASS viewportCards="+visited+" boundaryChecks="+crossings+
                " focusDistant="+distant+" gridJumps=40 kinds=2 "+probe.stats())
            phaseFile.writeText("DONE")
        }catch(e:Exception){
            phaseFile.writeText("FAILED_"+phase+"_"+e.javaClass.simpleName+"_"+probe.stats())
        }
    }
}
