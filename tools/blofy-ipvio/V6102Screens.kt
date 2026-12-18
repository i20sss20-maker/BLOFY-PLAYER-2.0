package com.ipvio.stream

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
    var status by remember{mutableStateOf("")}
    when(page){
        0 -> BrandMark()
        1 -> HomeScreen(0,{},remember{List(11){androidx.compose.foundation.lazy.LazyListState()}},{},{},{_,_->},{},{},{})
        2 -> androidx.compose.foundation.layout.Column(
            androidx.compose.ui.Modifier.fillMaxSize().background(Bg).padding(30.dp),
            verticalArrangement=androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)){
                Text("فحص التقييمات على قائمة تجريبية",raw=true)
                Text(status,raw=true)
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
            phase="preview"
            withTimeout(22000L){while(q.clips.get()==0)delay(150)}
            if(c.window.decorView.isHardwareAccelerated){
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
            File(c.filesDir,"qa_pass").writeText(q.info())
            out.writeText("DONE")
        }catch(e:Exception){
            out.writeText("FAILED_"+phase+"_"+e.javaClass.simpleName+"_"+QaPublicService.info())
        }
    }
}

internal object QaPublicService:okhttp3.Interceptor{
    @Volatile var unsafe=false
    @Volatile var release=false
    @Volatile var rendered=false
    @Volatile var bytes=byteArrayOf()
    val clips=java.util.concurrent.atomic.AtomicInteger()
    val gets=java.util.concurrent.atomic.AtomicInteger()
    val batches=java.util.concurrent.atomic.AtomicInteger()
    fun info()="batches="+batches.get()+"_clips="+clips.get()+"_reads="+gets.get()+"_firstFrame="+rendered+"_unsafe="+unsafe+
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
                for(i in 0 until src.length()){
                    val w=src.getJSONObject(i)
                    val id=w.optInt("tmdbId")
                    val ratings=JSONObject().put("imdb",7.3+(id%8)*.2).put("tmdb",8.1)
                        .put("trakt",9.2-(id%8)*.2).put("rt_critics",83).put("rt_audience",96)
                    items.put(JSONObject().put("index",i).put("status","hit").put("ttlMs",900000)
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
