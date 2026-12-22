package com.ipvio.stream

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
                val code=AppUpdate.currentCode(c)+(if(missing)0L else 1L)
                val body=if(line.contains("/d/blofy-stream")){
                    File(c.filesDir,"requested").writeText("OK")
                    "abc"
                }else """{"release":{"app":{"versionCode":$code,"versionName":"61.0.27","packageName":"tv.blofy.player.v2.stream","downloadUrl":"http://127.0.0.1:19353/d/blofy-stream","apkSizeBytes":3,"sha256":"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad","releaseNotes":"Test release"}}}"""
                it.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "+body.length+"\r\nConnection: close\r\n\r\n"+body).toByteArray())
            }}
        }}
        onDispose{sock.close();worker.interrupt()}
    }
    Box(Modifier.padding(80.dp)){BellButton({},{})}
    LaunchedEffect(Unit){
        delay(5500)
        val ok=BlofyBell.checked && !BlofyBell.failed && (BlofyBell.available==null)==missing
        File(c.filesDir,"qa_done").writeText(if(ok)"PASS" else "FAIL")
    }
}
