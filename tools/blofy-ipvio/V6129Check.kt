package com.ipvio.stream

import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.media3.common.Player
import kotlinx.coroutines.*
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

@Composable
internal fun V6110Livecheck(c:MainActivity){
    remember{
        check(BuildConfig.DEBUG&&c.packageName=="tv.blofy.player.v2.stream.test")
        General.setLang(c,"ar")
        AppSettings.init(c); WatchStore.init(c); History.init(c); Library.init(c)
        QualityStore.init(c); PrivateCats.init(c); PlaybackPrefs.init(c); PlayerSync.init(c)
        AudioLevel.init(c); DeadLinks.init(c); ChannelLists.init(c); Reminders.init(c)
        Look.motionChoice=2
        BlofyCentralServices.initializeRatingRetention(c)
        true
    }
    if(remember{File(c.filesDir,"qa_case_browse").exists()}){
        val data=remember{
            val scores=BlofyFeedScores.pack(mapOf("imdb_rating" to "7.1","tmdb_rating" to "7.3","trakt_rating" to "7.8","rt_critics" to "77","rt_audience" to "88"))
            val best=BlofyFeedScores.pack(mapOf("imdb_rating" to "9.7"))
            List(1500){i->Item("id"+i,Kind.SERIES,"Local Show "+i,2001,"",null,"Shows",episodes=listOf(Episode(1,1,"Ep","http://127.0.0.1:19353/"+i+".mp4")),tmdb=i+1,added=System.currentTimeMillis()/1000L-1800,genreMask=BlofyGenreAliases.mask(if(i>=430)"Action" else "Drama"),feedScores=if(i==1499)best else scores)}
        }
        var built by remember{mutableStateOf(false)}
        LaunchedEffect(data){
            withContext(Dispatchers.IO){
                val writer=checkNotNull(CatalogWriter.start(c,2876,true))
                data.forEach{writer.sink(it)}
                check(writer.finish(ParsedPlaylist(emptyList(),emptyList()),emptySet(),emptyList(),pref=LangVersions.pref()))
            }
            PlaylistStore.qaDb(c)
            built=true
        }
        if(!built)return
        val window=remember{data.take(120)}
        val state=remember{BrowseState(BrowseReq("المسلسلات",window,db=BrowseDbReq(Kind.SERIES,null))).apply{sort=0;genre="Action";addedDays=7}}
        val grid=androidx.compose.foundation.lazy.grid.rememberLazyGridState()
        var show by remember{mutableStateOf(true)}
        if(show)BrowseScreen(state,grid,1,{},{},{},data)
        LaunchedEffect(Unit){
            val t=android.os.SystemClock.elapsedRealtime()
            withTimeoutOrNull(11000L){while(state.lastList==null)delay(25L)}
            val elapsed=android.os.SystemClock.elapsedRealtime()-t
            val first=state.lastList
            val result=withContext(Dispatchers.Default){
                BlofyLibraryIndex.restore()
                BlofyLocal28.shelf(Kind.SERIES,window,true,0,3){}
            }
            repeat(25){n->
                state.focused=n%5
                BlofyCentralServices.qaFacetTick()
                BlofyCentralServices.accountChanged()
                delay(240)
                check(state.lastList===first)
            }
            state.focused=2
            delay(900)
            show=false
            delay(350)
            show=true
            delay(6500)
            val ok=first is BrowsePaged&&first.size==1070&&state.lastList===first&&state.focused==2&&result.firstOrNull()?.id=="id1499"
            File(c.filesDir,"qa_done").writeText("BROWSE_TEST paged="+(first is BrowsePaged)+" ms="+elapsed+" size="+first?.size+" stable="+(state.lastList===first)+" focus="+state.focused+" winner="+result.firstOrNull()?.id+" "+if(ok)"PASS" else "FAIL")
        }
        return
    }
    val missing=remember { File(c.filesDir,"qa_case_missing").exists() }
    val resolved=remember{AtomicInteger(0)}
    val posts=remember{AtomicInteger(0)}
    val sock=remember{ServerSocket(19353,8,InetAddress.getByName("127.0.0.1"))}
    DisposableEffect(sock){
        val worker=thread(isDaemon=true){while(!sock.isClosed){
            val s=runCatching{sock.accept()}.getOrNull()?:break
            runCatching { s.use{
                it.soTimeout=5000
                val input=it.getInputStream().bufferedReader()
                val line=input.readLine().orEmpty()
                var size=0
                while(true){
                    val header=input.readLine().orEmpty()
                    if(header.isEmpty())break
                    if(header.startsWith("Content-Length:",true))size=header.substringAfter(":").trim().toInt()
                }
                val data=CharArray(size);if(size>0)input.read(data);val q=String(data)
                val body=when{
                    line.contains("/config")->"""{"enabled":true,"providers":{"tmdb":true,"imdb":true}}"""
                    q.contains("poster_batch")->{
                        posts.incrementAndGet()
                        if(resolved.get()>0&&q.contains("278"))"""{"status":"ready","items":[{"index":0,"kind":"movie","tmdbId":278,"status":"hit","ttlMs":300000,"ratings":{"trakt":8.5,"rt_critics":77,"rt_audience":92},"imdb":8.5,"tmdb":8.213}]}"""
                        else if(missing)"""{"status":"ready","items":[{"index":0,"status":"miss"}]}"""
                        else """{"status":"ready","items":[{"index":0,"kind":"movie","tmdbId":278,"status":"hit","ttlMs":300000,"imdb":8.5,"tmdb":8.213}]}"""
                    }
                    else -> {resolved.incrementAndGet();"""{"status":"matched","results":{"tmdb":{"confidence":95,"metadata":{"id":278,"kind":"movie","title":"The Shawshank Redemption","releaseDate":"1994-01-01","overview":"Local test overview","rating":8.1,"credits":{"cast":[{"id":16,"name":"Test Actor"}]}}}}}"""}
                }
                it.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "+body.length+"\r\nConnection: close\r\n\r\n"+body).toByteArray())
            }}
        }}
        onDispose{sock.close();worker.interrupt()}
    }
    val item=remember{Item("qa",Kind.MOVIE,"The Shawshank Redemption",1994,"http://127.0.0.1:19353/x.mp4",null,"Movies",tmdb=if(missing)0 else 278)}
    androidx.compose.foundation.layout.Box(Modifier.padding(80.dp)){BlofyPosterScores(item,null,horizontal=true)}
    LaunchedEffect(Unit){
        delay(9000)
        val scores=BlofyCentralServices.cachedPosterScores(item,null)
        val warm=File(c.filesDir,"qa_case_warm").exists()
        val ok=scores?.complete()==true&&(if(warm)resolved.get()==0&&posts.get()==0 else resolved.get()==1&&posts.get()==2)
        File(c.filesDir,"qa_done").writeText(if(ok)"PASS" else "fields="+BlofyPoster27.count(scores)+" resolve="+resolved.get()+" posts="+posts.get()+" stats="+BlofyRatingStats.summary(false))
    }
}
