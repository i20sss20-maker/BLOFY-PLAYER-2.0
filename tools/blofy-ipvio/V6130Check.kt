package com.ipvio.stream

import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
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

    val sock=remember{ServerSocket(19353,8,InetAddress.getByName("127.0.0.1"))}
    val n=remember{AtomicInteger()}
    DisposableEffect(sock){
        thread(isDaemon=true){
            val bytes=c.assets.open("qa30.ts").use{it.readBytes()}
            while(!sock.isClosed){
                val s=runCatching{sock.accept()}.getOrNull()?:break
                runCatching{s.use{
                    it.soTimeout=3000
                    val r=it.getInputStream().bufferedReader()
                    while(!r.readLine().isNullOrEmpty()){}
                    n.incrementAndGet()
                    val out=it.getOutputStream()
                    out.write("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\nConnection: close\r\nContent-Length: ${bytes.size}\r\n\r\n".toByteArray())
                    out.write(bytes);out.flush()
                }}
            }
        }
        onDispose{sock.close()}
    }
    val saved=remember{PL("Saved","http://127.0.0.1:19353/test.m3u")}
    val existing=remember{Item("owned",Kind.LIVE,"Existing",null,"http://127.0.0.1:19353/original.ts",null,"Group")}
    val trial=remember{
        check(DemoMode.enter(c))
        check(PlaylistStore.channels.size==22)
        DemoMode.exit()
        PlaylistStore.lists.add(saved)
        PlaylistStore.showDemo(listOf(existing))
        ZapContext.list=listOf(existing)
        ZapContext.key="Group"
        LastFocus.pending="owned"
        Trial30().also{check(it.open(c))}
    }
    val rows=trial.rows
    check(PlaylistStore.channels.single()===existing&&PlaylistStore.lists.single()==saved)

    val logos=remember{rows.count{row->c.assets.open(row.logo!!.removePrefix("file:///android_asset/")).use{android.graphics.BitmapFactory.decodeStream(it)!=null}}}
    var index by remember{mutableIntStateOf(0)}
    if(index<2)androidx.compose.runtime.CompositionLocalProvider(LocalTrial30 provides rows){LivePreview(rows[index],true,Modifier.fillMaxSize(),channelPanel=true)}
    else if(index==2)TrialChannels30(trial,{},{})
    else if(index==4)DemoLanding30(onLive={},header={m->HeaderBar(m,{},{},{})})
    else if(index==5)DemoOffer30{}
    LaunchedEffect(Unit){
        val frames=File(c.filesDir,"preview_ok")
        repeat(2){i->
            withTimeoutOrNull(17000L){while(!frames.readTextSafe().contains(rows[i].id+"\n"))delay(150)}
            index++
        }
        delay(2500)
        val played=rows.take(2).all{frames.readTextSafe().contains(it.id+"\n")}
        val count=n.get()
        val valid=rows.size==22&&logos==22&&played&&count>=2&&rows.all{trial.permits(it)}&&!trial.permits(existing)&&!DemoMode.active
        index=3
        delay(400)
        trial.close()
        val clean=PlaylistStore.channels.single()===existing&&PlaylistStore.lists.single()==saved&&!trial.permits(rows.first())&&ZapContext.list.single()===existing&&ZapContext.key=="Group"&&LastFocus.pending=="owned"
        check(trial.open(c))
        trial.close()
        check(DemoCatalog30.films.all{m->listOf(m.poster,m.backdrop).all{asset->c.assets.open("cinema30/$asset.jpg").use{android.graphics.BitmapFactory.decodeStream(it)!=null}}})
        check(!trial.showLive)
        java.io.File(c.filesDir,"preview_events").writeText("")
        index=4
        delay(5500)
        File(c.filesDir,"film_ready").writeText("ok")
        withTimeout(45000){while(!File(c.filesDir,"offer_now").exists())delay(200)}
        index=5
        delay(3000)
        val events=File(c.filesDir,"preview_events").readLines()
        val countOK=DemoCatalog30.films.all{m->listOf(true,false).all{d->events.any{it.startsWith(m.trailer+" "+d+" ")}}}
        val released=TrailerHole.rect==null&&TrailerHole.stopCurrent==null
        File(c.filesDir,"qa_done").writeText("SUBSCRIBER cinema="+countOK+" events="+events.size+" released="+released+" rows="+rows.size+" logos="+logos+" frames="+played+" requests="+count+" exit="+clean+" "+if(valid&&clean&&countOK&&released)"PASS" else "FAIL")
    }
}
private fun File.readTextSafe()=if(exists())readText() else ""
