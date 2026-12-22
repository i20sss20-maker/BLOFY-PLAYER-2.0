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
    val sock=remember { ServerSocket(19353,8,InetAddress.getByName("127.0.0.1")) }
    DisposableEffect(sock){
        val worker=thread(isDaemon=true){
            while(!sock.isClosed) {
                val s=runCatching{sock.accept()}.getOrNull()?:break
                runCatching { s.use {
                    it.soTimeout=5000
                    val input=it.getInputStream().bufferedReader()
                    val line=input.readLine().orEmpty()
                    if(line.startsWith("GET /") || line.startsWith("POST /"))
                        File(c.filesDir,"qa_seen").writeText("HTTP")
                    while(!input.readLine().isNullOrEmpty()){}
                    val body="#EXTM3U\n#EXTINF:-1 group-title=\"TV\",Local TV\nhttp://127.0.0.1:9876/live.ts\n"
                    it.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: audio/x-mpegurl\r\nContent-Length: "+body.length+"\r\nConnection: close\r\n\r\n"+body).toByteArray())
                }}
            }
        }
        onDispose { sock.close(); worker.interrupt() }
    }
    AddPlaylistScreen { File(c.filesDir,"qa_done").writeText("done") }
}
