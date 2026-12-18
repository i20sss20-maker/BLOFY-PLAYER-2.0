package com.ipvio.stream
import android.view.KeyEvent
import androidx.media3.common.Player

import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.*
import java.io.File
import org.json.JSONObject
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.MediaType.Companion.toMediaType
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal object HomeProbe6101{
    var movies=emptyList<Int>()
    var series=emptyList<Int>()
    var banner=emptyList<Int>()
    var hadLocal=false
    fun observe(m:List<Item>,s:List<Item>,b:List<Item>,pm:List<Item>,ps:List<Item>){
        if(m.isEmpty()&&s.isEmpty()&&b.isNotEmpty()&&pm.size==8&&ps.size==8)hadLocal=true
        movies=m.map{it.tmdb}
        series=s.map{it.tmdb}
        banner=b.map{it.tmdb}
    }
}

/** CI debug only. No customer data, links, credentials or network fixtures. */
@Composable
internal fun V6101Screens(c: MainActivity){
    val out=remember{File(c.filesDir,"qa_screen")}
    val next=remember{File(c.filesDir,"qa_next")}
    var page by remember{mutableIntStateOf(0)}

    remember {
        check(BuildConfig.DEBUG && c.packageName=="tv.blofy.player.v2.stream.test")
        General.setLang(c,"ar")
        AppSettings.init(c); WatchStore.init(c); History.init(c); Library.init(c)
        QualityStore.init(c); PrivateCats.init(c); PlaybackPrefs.init(c); PlayerSync.init(c)
        AudioLevel.init(c); DeadLinks.init(c); ChannelLists.init(c); Reminders.init(c)
        Look.motionChoice=2
        true
    }
    var grid by remember{mutableStateOf<BrowseState?>(null)}
    var status by remember{mutableStateOf("")}
    var detailRows by remember{mutableStateOf<List<Item>>(emptyList())}
    var playerEvidence by remember { mutableStateOf("") }
    when(page){
        5 -> QaPlayerProbe(c) { playerEvidence = it }
        4 -> androidx.compose.foundation.layout.Column(
            androidx.compose.ui.Modifier.fillMaxSize().background(Bg).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement=androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)){
            for(item in detailRows){
                Text(item.title,raw=true,color=androidx.compose.ui.graphics.Color.White)
                BlofyDetailHeaderFacts(item,null,null)
            }
        }
        0 -> BrandMark()
        3 -> grid?.let{state->key(state){BrowseScreen(state,rememberLazyGridState(),if(state.req.db?.kind==Kind.SERIES)2 else 1,{},{},{},all=state.req.items)}}
        1 -> HomeScreen(0,{},remember{List(11){androidx.compose.foundation.lazy.LazyListState()}},{},{},{_,_->},{},{},{})
        2 -> androidx.compose.foundation.layout.Column(
            androidx.compose.ui.Modifier.fillMaxSize().background(Bg).padding(30.dp),
            verticalArrangement=androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)){
                Text("فحص التقييمات على قائمة تجريبية",raw=true,color=androidx.compose.ui.graphics.Color.White)
                Text(status,raw=true,color=androidx.compose.ui.graphics.Color.White)
            }
    }
    LaunchedEffect(Unit){
        var phase="init"
        suspend fun ready(name:String){
            phase=name
            out.writeText(name)
            withTimeout(45000L){while(!next.exists())delay(100)}
            next.delete()
        }
        try{
            withTimeout(15000L){while(!BlofyLaunch.dismissed)delay(100)}
            val imported=M3uParser.parse("#EXTM3U\n#EXTINF:-1 group-title=\"Movies\" imdb-id=\"tt1234567\" tmdb-id=\"51\",TOP - Light House (2024) 4K\nhttps://example.invalid/movie/u/p/1.mp4\n").single()
            check(imported.tmdb==51&&imported.workImdb=="tt1234567"&&imported.tvgId==null)
            check(BlofyWorkReader.title("AR | Light House 2024 HEVC",null,false)==BlofyMetadataTitle.Identity("Light House",2024))
            check(BlofyWorkReader.title("الحكاية (٢٠٢٣) الموسم ٢ الحلقة ٣ HD",null,true)==BlofyMetadataTitle.Identity("الحكاية",2023))
            check(!BlofyWorkReader.accepts(JSONObject().put("status","hit").put("tmdb_id",52),"movie",2024,51,"tt1234567"))
            val probe=BlofyAccountWire.lookup(Kind.MOVIE,"1",listOf("9"))
            val response=JSONObject("""{"status":"ready","items":[{"gateway_id":"9","tmdb_id":"51","ratings":{"trakt":8.7,"rt_critics":0,"rt_audience":89}}]}""")
            val observed=checkNotNull(BlofyAccountWire.parse(probe,response))
            val counts=BlofyAccountWire.sample(response,observed)
            check(counts.sentExtras==3&&counts.acceptedExtras==3&&counts.matched==1)
            check(observed.single().scores.rtCritics==0.0)
            check(!BlofyRatingRecord.needsAccountField(observed.single().scores,4))
            check(BlofyRatingRecord.needsAccountField(observed.single().scores.copy(rtCritics=null),4))
            val q=QaPublicService
            q.bytes=c.assets.open("offline-test.mp4").use{it.readBytes()}
            check(!DemoMode.active)
            General.setHomeMin(c,3)
            General.setHomeSource(c,0)
            General.setHeroSec(c,12)
            General.setHomeClassic(c,false)
            General.setTrailerHome(c,true)
            BlofyUiAudio.setTrailerSound(c,true)
            val rows=buildList<Item>{
                for(kind in listOf(Kind.MOVIE,Kind.SERIES))for(n in 0..8){
                    val id=(if(kind==Kind.MOVIE)3000 else 4000)+n%8
                    val name=(if(kind==Kind.MOVIE)"فيلم تجريبي" else "مسلسل تجريبي")+" "+(n%8)+(if(n==8)" 4K" else "")
                    add(Item("external-$kind-$n",kind,name,2025,"https://example.invalid/view/secret/$id",null,"qa-group",tmdb=id))
                }
            }
            PlaylistStore.qaExternal(rows)
            clearHomeCache()
            check(PlaylistStore.channels.size==18&&!BlofyAccountRatings.selected())
            val h=HomeProbe6101
            page=1
            phase="unrated"
            withTimeout(16000L){while(!h.hadLocal)delay(80)}
            check(h.banner.size==h.banner.distinct().size)
            delay(450)
            ready("library")
            phase="ranked"
            q.release=true
            withTimeout(24000L){while(h.movies.size!=8||h.series.size!=8||h.banner.isEmpty())delay(125)}
            check(h.movies.distinct().size==8&&h.series.distinct().size==8)
            check(h.banner.distinct()==h.banner)
            check(h.movies.first()==3007&&h.series.first()==4007)
            check(q.batches.get()>0&&!q.unsafe)
            check(BlofyCentralServices.cachedPosterScores(rows[0],null)?.complete()==true)
            check(BlofyCentralServices.cachedPosterScores(rows[0],null)?.rtCritics==0.0)
            phase="preview"
            withTimeout(22000L){while(q.clips.get()==0)delay(150)}
            check(c.window.decorView.isHardwareAccelerated); run{
                withTimeout(18000L){while(!q.rendered||LivePreviewHub.player?.isPlaying!=true)delay(150)}
                val player=checkNotNull(LivePreviewHub.player)
                check(player.volume>0f)
                BlofyUiAudio.setTrailerSound(c,false)
                withTimeout(4000L){while(LivePreviewHub.player?.volume!=0f)delay(80)}
            }
            delay(800)
            ready("home")
            phase="toggle"
            General.setTrailerHome(c,false)
            withTimeout(6000L){while(LivePreviewHub.player!=null)delay(125)}
            val before=q.clips.get()
            delay(800)
            check(q.clips.get()==before)
            phase="sort"
            General.setHomeSource(c,3)
            withTimeout(16000L){while(h.movies.firstOrNull()!=3000||h.series.firstOrNull()!=4000)delay(150)}
            delay(600)
            ready("trakt")
            phase="check"
            val prior=q.batches.get()
            status=BlofyAccountRatings.checkConnection(true)
            check(q.batches.get()>prior&&!q.unsafe)
            check(listOf("12/12","IMDb 12","TMDB 12","Trakt 12","RT النقّاد 12","RT الجمهور 12").all{it in status})
            page=2
            delay(750)
            ready("check")
            phase="r17"
            val captured=org.json.JSONArray(File(c.filesDir,"r17.json").readText())
            val verified=mutableListOf<Item>()
            for(n in 0 until captured.length()){
                val sample=captured.getJSONObject(n)
                val id=sample.getInt("tmdbId")
                val kind=if(sample.getString("kind")=="movie")Kind.MOVIE else Kind.SERIES
                val remaining=sample.getLong("seen")+sample.getLong("ttlMs")-System.currentTimeMillis()
                if(remaining !in 10000L..300000L)continue
                val item=Item("captured-$n",kind,sample.getString("title"),sample.getInt("year"),
                    "https://example.invalid/view/secret/$id",null,"qa-group",tmdb=id)
                q.actual[sample.getString("kind")+":"+id]=sample.put("ttlMs",remaining)
                val checkRows=checkNotNull(BlofyCentralServices.libraryBatch(listOf(item)))
                val update=checkRows.single()
                val received=update.scores
                val wire=sample.getJSONObject("ratings")
                check(update.id==id&&received.trakt==wire.getDouble("trakt")&&
                    received.rtCritics==wire.getDouble("rt_critics")&&received.rtAudience==wire.getDouble("rt_audience"))
                BlofyLibraryIndex.rememberExternal(BlofyDetailOwner.capture(),checkRows)
                for(sort in 11..13)check(blofySourceScore(item,sort,scan=true)==BlofyRatingRecord.score(received,sort))
                verified.add(item)
            }
            detailRows=verified.ifEmpty{listOf(rows.first())}
            page=4
            delay(1300)
            ready("detail")
            phase="player"
            page=5
            withTimeout(43000L){while(playerEvidence.isEmpty())delay(80)}
            if(playerEvidence.startsWith("FAILED_")){out.writeText(playerEvidence);return@LaunchedEffect}
            check(playerEvidence.startsWith("PLAYER_FRAME_PASS=1 PLAYER_PAUSE_PASS=1 PLAYER_RESUME_PASS=1 PLAYER_RELEASE_PASS=1"))
            page=2
            phase="import"
            val table=withContext(Dispatchers.IO){
                val api=XtreamApi(okhttp3.OkHttpClient(),"fixture")
                val fields=api.flat(android.util.JsonReader(java.io.StringReader("""{"genres":["Drama",{"name":"أكشن"},12],"category_ids":[91,92]}""")))
                check(fields["category_ids"]=="91")
                val stream=api.flat(android.util.JsonReader(java.io.StringReader("""{"stream_id":"701","series_id":"902","name":"Local Example (2024)","tmdb":"51","imdb_id":"tt1234567","ratings":{"imdb":8.7,"tmdb":"8.1","trakt":8.4,"rt_critics":0,"rt_audience":"93%"},"genres":["Action"]}""")))
                val account=XtreamLogic.Acct("https://example.invalid","fixture","fixture")
                val mf=checkNotNull(XtreamLogic.movieEntry(account,stream,emptyMap()))
                val sf=XtreamLogic.lazyEntry(account,checkNotNull(XtreamLogic.seriesOf(stream,emptyMap())))
                val importedScores=M3uParser.parse("#EXTM3U\n"+mf+"\n"+sf+"\n")
                check(importedScores.map{it.kind}.toSet()==setOf(Kind.MOVIE,Kind.SERIES))
                for(item in importedScores){
                    val scores=checkNotNull(BlofyFeedScores.scores(item.feedScores))
                    check(scores.complete()&&scores.rtCritics==0.0&&scores.rtAudience==93.0&&scores.trakt==8.4)
                    check(BlofyWorkReader.feed(item.kind,BlofyWorkReader.encode(item))==item.feedScores)
                }
                val mask=BlofyGenreAliases.imported(fields)
                for(g in listOf("Action","Drama","Abenteuer"))check(BlofyGenreAliases.contains(mask,g))
                val writer=checkNotNull(CatalogWriter.start(c,610600,true))
                val playlist=buildString{
                    appendLine("#EXTM3U")
                    for(tv in listOf(false,true))for(n in 1..264){
                        val id=(if(tv)30000 else 20000)+n
                        val name=if(tv)"Series" else "Film"
                        val part=if(tv)" S01E01" else ""
                        val genre=if(n<=3||n%2==0)"Drama,Action" else "Drama"
                        appendLine("#EXTINF:-1 group-title=\"qa-group\" blofy-year=\"2025\" tmdb=\"$id\" genres=\"$genre\",$name work $n$part")
                        appendLine(if(tv)"https://example.invalid/series/test/secret/$id.xtser" else "https://example.invalid/movie/test/secret/$id.mp4")
                    }
                }
                val parsed=M3uParser.parseLines(playlist.lineSequence(),allLangs=true,sink=writer.sink)
                check(parsed.items.size==528)
                check(writer.finish(parsed,emptySet(),emptyList(),all=true))
                val db=checkNotNull(Catalog.get(c,610600))
                for(kind in listOf(Kind.MOVIE,Kind.SERIES)){
                    val groups=db.libraryParts(kind,null).toList()
                    check(groups.map{it.size}==listOf(240,24))
                    check(groups.flatten().count{BlofyGenreAliases.matches("Action",it,null)}==134)
                }
                parsed.items
            }
            PlaylistStore.qaDb(c,table.take(3))
            for(tv in listOf(false,true)){
                val kind=if(tv)Kind.SERIES else Kind.MOVIE
                val base=if(tv)30000 else 20000
                val label=if(tv)"series" else "movie"
                phase=label+"_partial"
                val priorItem=table.first{it.kind==kind&&it.tmdb==base+262}
                BlofyLibraryIndex.rememberExternal(BlofyDetailOwner.capture(),listOf(
                    BlofyLibraryIndex.Update(priorItem,base+262,BlofyCentralServices.PosterScores(6.6,8.1),0,900000L)))
                BlofyLibraryIndex.qaUnload()
                BlofyLibraryIndex.restore()
                val initial=checkNotNull(BlofyLibraryIndex.cached(priorItem))
                check(initial.imdb==6.6&&initial.tmdb==8.1&&BlofyRatingRecord.needsRefresh(initial))
                phase=label+"_begin"
                val sample=table.filter{it.kind==kind}.take(3)
                check(sample.size==3)
                val req=BrowseReq(if(tv)"جميع المسلسلات" else "جميع الأفلام",sample,db=BrowseDbReq(kind,null))
                val screen=BrowseState(req).apply{genre="Action"}
                grid=screen
                page=3
                phase=label+"_action"
                withTimeout(15000L){while(screen.lastList?.size!=134)delay(100)}
                check(screen.lastList is BrowsePaged)
                delay(600)
                ready(label+"Action")
                phase=label+"_fill"
                screen.minRi=4
                screen.sort=2
                screen.ratingSource=1
                withTimeout(49000L){while(screen.lastList?.size!=66||screen.lastList?.firstOrNull()?.tmdb!=base+264)delay(150)}
                check((1..264).all{q.covered.contains(base+it)})
                val joined=checkNotNull(BlofyLibraryIndex.cached(priorItem))
                check(joined.complete()&&joined.imdb==6.6&&joined.tmdb==8.1&&joined.trakt==7.0&&joined.rtAudience==96.0&&joined.rtCritics==83.0)
                delay(700)
                ready(label+"Best")
                phase=label+"_trakt"
                screen.genre=null
                screen.ratingSource=3
                screen.minRi=5
                withTimeout(20000L){while(screen.lastList?.size!=1||screen.lastList?.firstOrNull()?.tmdb!=base+263)delay(150)}
                screen.ratingSource=4
                withTimeout(20000L){while(screen.lastList?.size!=1||screen.lastList?.firstOrNull()?.tmdb!=base+261)delay(120)}
                screen.ratingSource=5
                withTimeout(20000L){while(screen.lastList?.size!=263||screen.lastList?.firstOrNull()?.tmdb!=base+260)delay(120)}
                screen.minRi=0
                screen.sort=0
                screen.ratingSource=0
                withTimeout(12000L){while(screen.lastList?.size!=264)delay(150)}
                page=2
                grid=null
                delay(800)
                phase=label+"_disk"
                val count=q.batches.get()
                BlofyLibraryIndex.qaUnload()
                BlofyLibraryIndex.restore()
                check(table.filter{it.kind==kind}.count{BlofyLibraryIndex.cached(it)?.complete()==true}==264)
                BlofyLibraryIndex.enrich(req,false,false){}
                check(q.batches.get()==count)
                check(!q.unsafe)
            }
            phase="large_db"
            val evidence=withContext(Dispatchers.IO){
                val movies=190000
                val shows=55000
                val writer=checkNotNull(CatalogWriter.start(c,610609,true))
                val action=BlofyGenreAliases.mask("Action")
                val drama=BlofyGenreAliases.mask("Drama")
                val common=BlofyFeedScores.pack(mapOf("ratings.trakt" to "7.2","ratings.rt_critics" to "0"))
                val high=BlofyFeedScores.pack(mapOf("ratings.trakt" to "9.9","ratings.rt_critics" to "100"))
                val parsed=M3uParser.parseLines(sequenceOf("#EXTM3U","#EXTINF:-1 group-title=\"Local\",Benchmark (2024)","https://example.invalid/movie/test/secret/3000000.mp4"),allLangs=true)
                for(k in listOf(Kind.MOVIE,Kind.SERIES)){
                    val total=if(k==Kind.MOVIE)movies else shows
                    val row=table.first{it.kind==k}
                    for(n in 1..total){
                        writer.sink(row.copy(id=k.name+n,title="Sample "+n,tmdb=1000000+n,
                            genreMask=if(n%2==0)action else drama,feedScores=if(n==total)high else common))
                    }
                }
                check(writer.finish(parsed,emptySet(),emptyList(),all=true))
                val db=checkNotNull(Catalog.get(c,610609))
                val timing=StringBuilder()
                for(k in listOf(Kind.MOVIE,Kind.SERIES)){
                    val total=if(k==Kind.MOVIE)movies else shows
                    val offset=if(k==Kind.MOVIE)0 else movies
                    val ids=IntArray(total){it+1+offset}
                    val pass=passOf(BrowseKey(11,0,"0-0","Action",null,0),true)
                    var first=-1L
                    var published=0
                    val start=android.os.SystemClock.elapsedRealtime()
                    val all=BrowseDb.runPass(db,ids,pass,k,0){done,max,preview->
                        check(max==total&&done<max)
                        if(preview!=null){
                            first=android.os.SystemClock.elapsedRealtime()-start
                            check(preview.size==250&&preview.at(0)?.tmdb==1000002)
                            published++
                        }
                    }
                    val elapsed=android.os.SystemClock.elapsedRealtime()-start
                    check(published==1&&first>=0&&first<=elapsed)
                    check(all.size==total/2&&all[0]==total+offset&&all[1]==offset+2)
                    timing.append(" ").append(k.name).append("_ROWS=").append(total)
                        .append("_ACTION=").append(all.size).append("_FIRST_MS=").append(first)
                        .append("_FULL_MS=").append(elapsed)
                }
                timing.toString()
            }
            File(c.filesDir,"qa_pass").writeText(q.info()+" "+playerEvidence+evidence+" HTTPS_REPLAY="+verified.joinToString("-"){it.kind.name}+" FEED_IMPORT_PASS=1 LARGE_TAIL_PASS=1 PUBLIC_KIND_ID_PASS=1 PARTIAL_RESTORED_PASS=1 "+" ACCOUNT_SAMPLE_PASS=1 READER_IDS_PASS=1 READER_AR_EN_PASS=1 CONFLICT_REJECTED=1 DB_CARDS=528 WINDOW=3 EACH_ACTION=134 EACH_IMDB8=66 LATE_TOP=264 TRAKT9=263 DISK_REPEAT_BATCHES=0")
            out.writeText("DONE")
        }catch(e:Exception){
            out.writeText("FAILED_"+phase+"_"+e.javaClass.simpleName+"_"+QaPublicService.info())
        }
    }
}

internal object QaPublicService:okhttp3.Interceptor{
    val actual=java.util.concurrent.ConcurrentHashMap<String,JSONObject>()
    val covered=java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    @Volatile var unsafe=false
    @Volatile var release=false
    @Volatile var rendered=false
    @Volatile var bytes=byteArrayOf()
    val clips=java.util.concurrent.atomic.AtomicInteger()
    val gets=java.util.concurrent.atomic.AtomicInteger()
    val batches=java.util.concurrent.atomic.AtomicInteger()
    fun info()="covered="+covered.size+"_batches="+batches.get()+"_clips="+clips.get()+"_reads="+gets.get()+"_firstFrame="+rendered+"_unsafe="+unsafe+
        "_m="+HomeProbe6101.movies.joinToString("-")+"_s="+HomeProbe6101.series.joinToString("-")
    override fun intercept(chain:okhttp3.Interceptor.Chain):okhttp3.Response{
        val r=chain.request()
        val response=okhttp3.Response.Builder().request(r).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
        if(r.header("Authorization")!=null||r.url.host!="api.blofyplayer.com")unsafe=true
        if(r.url.encodedPath=="/media/cinema-previews/qa.mp4"){
            gets.incrementAndGet()
            return response.header("Content-Type","video/mp4").header("Content-Length",bytes.size.toString())
                .body(bytes.toResponseBody("video/mp4".toMediaType())).build()
        }
        val buf=okio.Buffer()
        r.body?.writeTo(buf)
        val raw=buf.readUtf8()
        if(listOf("secret","qa-group","external-","account_ratings","example.invalid","password").any{it in raw})unsafe=true
        val input=if(raw.isBlank())JSONObject()else JSONObject(raw)
        val output=when{
            r.url.encodedPath.endsWith("/config")->JSONObject("""{"enabled":true,"providers":{"tmdb":true,"imdb":true}}""")
            input.optString("action")=="poster_batch"->{
                batches.incrementAndGet()
                val src=input.getJSONArray("items")
                if(src.length() !in 1..12)unsafe=true
                val items=org.json.JSONArray()
                var until=android.os.SystemClock.elapsedRealtime()+18000
                while(!release&&android.os.SystemClock.elapsedRealtime()<until)Thread.sleep(50L)
                // Serve the database fixture in reverse order, with no indices.
                val byWork=(0 until src.length()).all{src.getJSONObject(it).optInt("tmdbId")>20000}
                for(slot in 0 until src.length()){
                    val i=if(byWork)src.length()-1-slot else slot
                    val w=src.getJSONObject(i)
                    val id=w.optInt("tmdbId")
                    val real=actual[w.getString("kind")+":"+id]
                    if(real!=null){
                        items.put(JSONObject(real.toString()).put("index",i))
                        continue
                    }
                    val ratings=JSONObject().put("imdb",7.3+(id%8)*.2).put("tmdb",8.1)
                        .put("trakt",9.2-(id%8)*.2).put("rt_critics",if(id==3000)0 else 83).put("rt_audience",96)
                    if(id>20000){
                        covered.add(id)
                        val n=id%10000
                        ratings.put("imdb",if(n==264)9.9 else if(n%4==0)8.4 else 6.6)
                        ratings.put("trakt",if(n==263)9.6 else 7.0)
                        if(n==261)ratings.put("rt_critics",98)
                        if(n==260)ratings.put("rt_audience",100)
                        if(n==259)ratings.put("rt_audience",0)
                    }
                    if(id%10000==262){
                        ratings.remove("imdb")
                        ratings.remove("tmdb")
                    }
                    items.put(JSONObject().apply{if(!byWork)put("index",i)}.put("status","hit").put("ttlMs",300000)
                        .put("kind",w.getString("kind")).put("tmdbId",id).put("ratings",ratings))
                }
                JSONObject().put("status","ready").put("items",items)
            }
            input.optString("action")=="cinemaPreview"->{
                clips.incrementAndGet()
                val d=JSONObject().put("kind",input.getString("kind")).put("tmdbId",input.getInt("tmdbId"))
                if(release)d.put("clipPath","/media/cinema-previews/qa.mp4")
                JSONObject().put("status","ready").put("source","blofy").put("data",d)
            }
            else->JSONObject().put("status","miss")
        }
        return response.header("Content-Type","application/json").body(output.toString().toResponseBody("application/json".toMediaType())).build()
    }
}

/** Disposable debug APK only. Mount the app's player and feed it the bundled movie. */
@Composable
internal fun QaPlayerProbe(c: MainActivity, onResult: (String) -> Unit) {
    val req = remember {
        check(BuildConfig.DEBUG && c.packageName == "tv.blofy.player.v2.stream.test")
        PlayReq("اختبار التشغيل", "asset:///offline-test.mp4", "qa-local-movie", false, 0L)
    }
    var visible by remember { mutableStateOf(true) }
    var unexpectedlyClosed by remember { mutableStateOf(false) }
    if (visible) {
        PlayerScreen(req, emptyList(), emptyList(), onBack = { unexpectedlyClosed = true })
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
            .single { it.startsWith("id=$id FILM MEDIA3 ") }
            .split(' ').filter { '=' in it }
            .associate { it.substringBefore('=') to it.substringAfter('=') }
        try {
            BlofyUiAudio.setAutoXray(c, false)
            val evidence = withTimeout(35000L) {
                while (RemoteHub.player == null || !AppNav.playing) delay(30)
                val p = checkNotNull(RemoteHub.player)
                fun healthy() {
                    check(RemoteHub.player === p && !unexpectedlyClosed && p.playerError == null)
                    check(p.playbackState != Player.STATE_ENDED)
                }
                phase = "play"
                while (!p.isPlaying || p.currentPosition < 180L || p.videoSize.width <= 0 ||
                    p.videoSize.height <= 0 || !c.hasWindowFocus()) {
                    healthy()
                    delay(35)
                }
                healthy()
                val item = checkNotNull(p.currentMediaItem)
                check(item.localConfiguration?.uri?.toString() == req.url)
                val id = item.mediaId.removePrefix("b61-")
                check(id.toLong() > 0L)
                val dimensions = p.videoSize.width.toString() + "x" + p.videoSize.height
                phase = "pause"
                key(KeyEvent.KEYCODE_MEDIA_PAUSE)
                while (p.isPlaying || p.playWhenReady) { healthy(); delay(30) }
                delay(150)
                val at = p.currentPosition
                delay(300)
                healthy()
                check(!p.playWhenReady && !p.isPlaying && kotlin.math.abs(p.currentPosition - at) < 50L)
                phase = "frame"
                val frame = trace(id).getValue("frameMs").toLong()
                check(frame >= 0L)
                phase = "resume"
                key(KeyEvent.KEYCODE_MEDIA_PLAY)
                while (!p.isPlaying || p.currentPosition < at + 150L) { healthy(); delay(35) }
                healthy()
                check(p.currentMediaItem?.mediaId == item.mediaId)
                phase = "release"
                visible = false
                while (RemoteHub.player != null || AppNav.playing) delay(40)
                val finalTrace = trace(id)
                check(finalTrace.getValue("releasedMs").toLong() >= frame)
                check(finalTrace["cause"] == "NONE")
                "PLAYER_FRAME_PASS=1 PLAYER_PAUSE_PASS=1 PLAYER_RESUME_PASS=1 PLAYER_RELEASE_PASS=1" +
                    " PLAYER_SIZE=$dimensions PLAYER_FRAME_MS=$frame"
            }
            onResult(evidence)
        } catch (e: Exception) {
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            visible = false
            onResult("FAILED_PLAYER_" + phase + "_" + e.javaClass.simpleName)
        } finally {
            BlofyUiAudio.setAutoXray(c, previousXray)
        }
    }
}
