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
