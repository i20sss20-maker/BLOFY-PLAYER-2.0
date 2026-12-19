package com.ipvio.stream

import android.os.SystemClock.elapsedRealtime
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import dev.jdtech.mpv.MPVLib
import java.io.File
import kotlinx.coroutines.*

/** Disposable debug probe. No intent, remote URL, playlist, user input or credentials. */
@Composable
internal fun MpvLab(c:MainActivity, loop:QaLoopback, done:(String)->Unit) {
    val start=remember { elapsedRealtime() }
    var output by remember { mutableStateOf<Surface?>(null) }
    var finished by remember { mutableStateOf(false) }
    if(finished) return
    AndroidView(modifier=Modifier.fillMaxSize(),factory={ ctx ->
        SurfaceView(ctx).apply {
            holder.addCallback(object:SurfaceHolder.Callback {
                override fun surfaceCreated(h:SurfaceHolder) { output=h.surface }
                override fun surfaceChanged(h:SurfaceHolder,f:Int,w:Int,height:Int) {}
                override fun surfaceDestroyed(h:SurfaceHolder) { output=null }
            })
        }
    })
    val surface=output ?: return
    LaunchedEffect(surface) {
        var phase="init"
        val result=try {
            check(BuildConfig.DEBUG && c.packageName=="tv.blofy.player.v2.stream.mpvlab")
            check(loop.url.matches(Regex("http://127[.]0[.]0[.]1:[0-9]+/movie[.]mp4")))
            val p=checkNotNull(MPVLib.create(c))
            try {
                for ((k,v) in mapOf("config" to "no","idle" to "yes","vo" to "gpu",
                    "gpu-context" to "android","hwdec" to "auto-safe","ao" to "audiotrack",
                    "osc" to "no","input-default-bindings" to "no","sub-auto" to "no",
                    "audio-file-auto" to "no","demuxer-max-bytes" to "16MiB",
                    "demuxer-max-back-bytes" to "4MiB","keep-open" to "yes")) {
                    if(p.setOptionString(k,v)<0) android.util.Log.w("BLOFY-DEC17","TRACE17=bad-option-"+k)
                }
                p.init()
                p.attachSurface(surface)
                try {
                    phase="play"
                    p.command(arrayOf("loadfile",loop.url,"replace"))
                    fun pos()=((p.getPropertyDouble("time-pos")?:0.0)*1000).toLong()
                    fun paused()=p.getPropertyBoolean("pause")==true
                    fun marker(name:String)=File(c.filesDir,"qa_"+name).writeText("YES")
                    withTimeout(26000L) {
                        while(pos()<350 || paused() || p.getPropertyBoolean("vo-configured")!=true ||
                            (p.getPropertyInt("width")?:0)==0) delay(40)
                        val started=elapsedRealtime()-start
                        val size="${p.getPropertyInt("width")}x${p.getPropertyInt("height")}"
                        val hw=p.getPropertyString("hwdec-current")
                        val audio=p.getPropertyString("current-ao")
                        val first=pos()
                        marker("playing")
                        phase="progress"
                        while(pos()<first+1350)delay(40)
                        val progression=pos()-first
                        phase="pause"
                        p.setPropertyBoolean("pause",true)
                        while(!paused())delay(30)
                        delay(350)
                        val at=pos()
                        marker("pause")
                        delay(1350)
                        val drift=kotlin.math.abs(pos()-at)
                        check(paused()&&drift<160)
                        phase="resume"
                        p.setPropertyBoolean("pause",false)
                        while(paused()||pos()<at+550)delay(35)
                        marker("resume")
                        while(paused()||pos()<at+2200)delay(35)
                        check(loop.count.get()>0 && loop.sent.get()>0 && !loop.rejected)
                        val drops=p.getPropertyInt("frame-drop-count")
                        val decoderDrops=p.getPropertyInt("decoder-frame-drop-count")
                        phase="release"
                        "PLAYER_FRAME_PASS=1 PLAYER_PROGRESS_PASS=1 PLAYER_PAUSE_PASS=1 PLAYER_RESUME_PASS=1"+
                        " PLAYER_SIZE=$size PAUSE_DRIFT_MS=$drift PROGRESS_MS=$progression STARTED_MS=$started"+
                        " HWDEC=$hw AO=$audio DROPS=$drops DECODER_DROPS=$decoderDrops HTTP_PLAYBACK_PASS=1"
                    }
                } finally {
                    p.setPropertyString("vo","null")
                    p.detachSurface()
                }
            } finally {
                p.destroy()
            } + " PLAYER_RELEASE_PASS=1"
        } catch(t:Throwable) {
            if(t is CancellationException && t !is TimeoutCancellationException) throw t
            "FAILED_PLAYER_"+phase+"_"+t.javaClass.simpleName+" line="+t.stackTrace.firstOrNull{it.fileName=="MpvLab.kt"}?.lineNumber
        }
        finished=true
        done(result)
    }
}
