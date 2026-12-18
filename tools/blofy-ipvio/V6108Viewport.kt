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
internal object ViewportProbe : okhttp3.Interceptor {
    const val COUNT = 1080
    val rendered = ConcurrentHashMap.newKeySet<Int>()
    val imageGets = AtomicInteger()
    val batches = AtomicInteger()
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
    fun stats()="imagesDecoded="+rendered.size+" gets="+imageGets.get()+" batches="+batches.get()+" violation="+violation
    override fun intercept(chain:okhttp3.Interceptor.Chain):okhttp3.Response{
        val r=chain.request()
        val builder=okhttp3.Response.Builder().request(r).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
        if(r.header("Authorization")!=null)violation=true
        if(r.url.host=="image.tmdb.org"){
            imageGets.incrementAndGet()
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
            else -> JSONObject().put("status","miss")
        }
        return builder.header("Content-Type","application/json").body(reply.toString().toResponseBody("application/json".toMediaType())).build()
    }
}

@Composable
internal fun V6108Viewport(c: MainActivity){
    val probe=ViewportProbe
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
    val grid=rememberLazyGridState()
    browse?.let{state->key(state){
        BrowseScreen(state,grid,if(state.req.db?.kind==Kind.SERIES)2 else 1,{},{},{},all=state.req.items)
    }}?:BrandMark()
    LaunchedEffect(Unit){
        var phase="start"
        var visited=0
        var pending=0
        var loaded=0
        var withoutImage=0
        var blockedWindows=0
        var restoredWindows=0
        var readyWindows=0
        val evidence=StringBuilder()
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
                    for(n in 1..ViewportProbe.COUNT){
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
                withTimeout(20000L){while(screen.lastList?.size!=ViewportProbe.COUNT||grid.layoutInfo.totalItemsCount!=ViewportProbe.COUNT)delay(90)}
                val paged=screen.lastList as BrowsePaged
                suspend fun observe(target:Int){
                    phase=label+"_viewport_"+target
                    withTimeout(10000L){
                        while(grid.layoutInfo.visibleItemsInfo.none{it.index==target})delay(75)
                    }
                    // Classify each settled viewport from what was really bound.
                    // A stale page is different from a decoded card missing artwork.
                    fun indices():List<Int>{
                        val layout=grid.layoutInfo
                        return layout.visibleItemsInfo.filter{
                            it.offset.y+it.size.height/2 in layout.viewportStartOffset until layout.viewportEndOffset
                        }.map{it.index}
                    }
                    val started=SystemClock.elapsedRealtime()
                    val until=started+if(target==0)17000L else 5000L
                    val initiallyBlocked=indices().any{paged.at(it)==null}
                    while(SystemClock.elapsedRealtime()<until){
                        val rows=indices()
                        if(rows.isNotEmpty()&&rows.all{
                            paged.at(it)?.tmdb==offset+it+1&&probe.rendered.contains(offset+it+1)
                        })break
                        delay(80)
                    }
                    val seen=indices()
                    check(seen.isNotEmpty() && grid.layoutInfo.visibleItemsInfo.any{it.index==target})
                    check(!paged.broken&&screen.lastList===paged)
                    val missing=seen.count{paged.at(it)==null}
                    val decoded=seen.count{paged.at(it)?.tmdb==offset+it+1&&probe.rendered.contains(offset+it+1)}
                    check(seen.all{paged.at(it)==null||paged.at(it)?.tmdb==offset+it+1})
                    if(target==0)check(decoded>0)
                    else {
                        visited+=seen.size
                        pending+=missing
                        loaded+=decoded
                        withoutImage+=seen.size-missing-decoded
                        if(missing>0)blockedWindows++ else {
                            readyWindows++
                            if(initiallyBlocked)restoredWindows++
                        }
                    }
                    evidence.append("VIEWPORT kind="+label+" target="+target+" focus="+screen.focused+
                        " visible="+seen.size+" missingRows="+missing+" decoded="+decoded+
                        " initiallyBlocked="+(if(initiallyBlocked)1 else 0)+
                        " waitedMs="+(SystemClock.elapsedRealtime()-started)+"\n")
                }
                grid.scrollToItem(0)
                observe(0)
                if(kind==Kind.MOVIE)pauseForHost("initial")
                for(stop in listOf(296,536,776,1016)){
                    for(idx in listOf(stop,48,stop,stop-120,stop)){
                        grid.scrollToItem(idx)
                        withFrameNanos{}
                    }
                    observe(stop)
                }
                pauseForHost("end_"+label)
            }
            check(!probe.violation&&readyWindows+blockedWindows==8&&visited>0)
            check(visited==pending+loaded+withoutImage)
            File(c.filesDir,"qa_pass").writeText(evidence.toString()+"CONTROL_OBSERVED gridJumps=40 kinds=2 visible="+visited+
                " missingRows="+pending+" rendered="+loaded+" boundWithoutArtwork="+withoutImage+
                " blockedWindows="+blockedWindows+" readyWindows="+readyWindows+" recoveredWindows="+restoredWindows+" "+probe.stats())
            phaseFile.writeText("DONE")
        }catch(e:Exception){
            phaseFile.writeText("FAILED_"+phase+"_"+e.javaClass.simpleName+"_"+probe.stats())
        }
    }
}
