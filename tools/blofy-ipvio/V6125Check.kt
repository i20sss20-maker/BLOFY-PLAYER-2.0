package com.ipvio.stream

import android.view.KeyEvent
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
        true
    }
    val missing=remember { File(c.filesDir,"qa_case_missing").exists() }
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
                if(size>0)input.read(CharArray(size))
                val body=when{
                    line.contains("/config")->"""{"enabled":true,"providers":{"tmdb":true,"imdb":true}}"""
                    line.contains("get_series_info")-> if(missing)"""{"episodes":{}}""" else """{"episodes":{"2":{"9":{"episode_id":"17","episode_number":3,"container_extension":"mkv"}}}}"""
                    else -> """{"status":"matched","results":{"tmdb":{"confidence":100,"metadata":{"id":231,"kind":"series","title":"Test Show","releaseDate":"2020-01-01","overview":"Local test overview","rating":8.1,"credits":{"cast":[{"id":16,"name":"Test Actor"}]}}}}}"""
                }
                it.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "+body.length+"\r\nConnection: close\r\n\r\n"+body).toByteArray())
            }}
        }}
        onDispose{sock.close();worker.interrupt()}
    }
    val item=remember{val url="http://127.0.0.1:19353/series/sample/dummy/101.xtser";Item("qa",Kind.SERIES,"Test Show",2020,"",null,"Shows",listOf(Episode(1,1,"Ep",url,emptyList(),null)),tmdb=231)}
    DetailScreen(item,listOf(item),{_,_,_->},{},{},{})
    LaunchedEffect(Unit){
        delay(8500)
        val loaded=LazySeries.full(item)
        val details=BlofyCentralServices.cachedDetail(item,null)
        val actor=details?.credits?.cast?.firstOrNull()?.id==16
        val eps=if(missing)LazySeries.isStub(loaded) else loaded.episodes.any{it.season==2&&it.num==3&&it.url.endsWith("/17.mkv")}
        File(c.filesDir,"qa_done").writeText(if(actor&&eps)"PASS" else "actor="+actor+" eps="+eps)
    }
}
