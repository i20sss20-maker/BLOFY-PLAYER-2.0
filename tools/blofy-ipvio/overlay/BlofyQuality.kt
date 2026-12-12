package com.ipvio.stream

import android.app.Activity
import android.app.ActivityManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import okhttp3.Call
import okhttp3.EventListener
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/** All counters are local, numeric, bounded, and contain no URLs, account data,
 * titles, tokens, stack traces, or external analytics destinations. */
@UnstableApi
internal object BlofyQuality {
    private val requests=AtomicLong()
    private val failures=AtomicLong()
    private val networkMs=AtomicLong()
    private val networkSlow=AtomicLong()

    fun networkListener():EventListener=object:EventListener(){
        private var start=0L
        override fun callStart(call:Call){start=SystemClock.elapsedRealtime()}
        private fun finished(failed:Boolean){
            val ms=(SystemClock.elapsedRealtime()-start).coerceAtLeast(0L)
            requests.incrementAndGet()
            networkMs.addAndGet(ms)
            if(ms>=3000L)networkSlow.incrementAndGet()
            if(failed)failures.incrementAndGet()
        }
        override fun callEnd(call:Call){finished(false)}
        override fun callFailed(call:Call,ioe:IOException){finished(true)}
    }
    private fun networkLine():String{
        val n=requests.getAndSet(0)
        val f=failures.getAndSet(0)
        val ms=networkMs.getAndSet(0)
        val slow=networkSlow.getAndSet(0)
        return "net="+n+" failed="+f+" meanMs="+(if(n>0)ms/n else 0)+" slow="+slow
    }

    /** Collect completed frames on a dedicated low-priority handler, never
     * generate artificial animation frames. Stop on activity background. */
    class WindowProbe(private val activity:Activity){
        private var worker:HandlerThread?=null
        private var listener:Window.OnFrameMetricsAvailableListener?=null
        private val main=Handler(Looper.getMainLooper())
        private val frames=AtomicLong()
        private val slow=AtomicLong()
        private val frozen=AtomicLong()
        private val missing=AtomicLong()
        private var lastBeat=0L
        private var lastReport=0L
        private var blocked=0L
        private var maxBlock=0L
        private val beat=object:Runnable{
            override fun run(){
                if(worker==null)return
                val now=SystemClock.uptimeMillis()
                val lag=(now-lastBeat-2000L).coerceAtLeast(0L)
                if(lag>=500L){blocked++;maxBlock=maxOf(maxBlock,lag)}
                lastBeat=now
                if(now-lastReport>=30_000L){
                    report()
                    lastReport=now
                }
                main.postDelayed(this,2000)
            }
        }
        private fun report(){
            val n=frames.getAndSet(0)
            val j=slow.getAndSet(0)
            val f=frozen.getAndSet(0)
            val d=missing.getAndSet(0)
            val r=Runtime.getRuntime()
            val heap=(r.totalMemory()-r.freeMemory())/(1024*1024)
            Diag.note("BLOFY Q: frames="+n+" late="+j+" frozen="+f+" missed="+d+" stalls="+blocked+" maxLagMs="+maxBlock+" heapMiB="+heap+" "+networkLine())
            blocked=0;maxBlock=0
        }
        fun start(){
            if(worker!=null)return
            val thread=HandlerThread("blofy-frame-metrics",android.os.Process.THREAD_PRIORITY_BACKGROUND)
            thread.start()
            worker=thread
            @Suppress("DEPRECATION")
            val hz=activity.windowManager.defaultDisplay.refreshRate.coerceAtLeast(30f)
            val budget=(1_000_000_000.0/hz).toLong()
            val cb=Window.OnFrameMetricsAvailableListener{_,m,dropped->
                val duration=m.getMetric(FrameMetrics.TOTAL_DURATION)
                val deadline=if(Build.VERSION.SDK_INT>=31)m.getMetric(FrameMetrics.DEADLINE).takeIf{it>0}?:budget else budget
                if(duration>=0){
                    frames.incrementAndGet()
                    if(duration>deadline)slow.incrementAndGet()
                    if(duration>=700_000_000L)frozen.incrementAndGet()
                }
                missing.addAndGet(dropped.toLong())
            }
            try{
                activity.window.addOnFrameMetricsAvailableListener(cb,Handler(thread.looper))
                listener=cb
            }catch(_:Exception){Diag.note("BLOFY Q: frame metrics unavailable")}
            lastBeat=SystemClock.uptimeMillis();lastReport=lastBeat
            main.postDelayed(beat,2000)
        }
        fun stop(){
            val thread=worker?:return
            worker=null
            main.removeCallbacks(beat)
            listener?.let{runCatching{activity.window.removeOnFrameMetricsAvailableListener(it)}}
            listener=null
            thread.quitSafely()
            report()
        }
    }

    fun previousExit(activity:Activity){
        if(Build.VERSION.SDK_INT<30)return
        val app=activity.applicationContext
        Thread({
            runCatching{
                val am=app.getSystemService(ActivityManager::class.java)?:return@runCatching
                val exits=am.getHistoricalProcessExitReasons(app.packageName,0,3)
                val hit=exits.firstOrNull()?:return@runCatching
                Diag.note("BLOFY previous exit: reason="+hit.reason+" pssKiB="+hit.pss+" rssKiB="+hit.rss)
                // The health indicator uses only the newest exit; history is diagnostic only.
                for(record in exits){
                    Diag.note("BLOFY exit history: reason="+record.reason+" pssKiB="+record.pss+" rssKiB="+record.rss+
                        " timestampMs="+record.timestamp+" status="+record.status+" importance="+record.importance)
                }
            }
        },"blofy-exit-reason").start()
    }

    /** Installed before prepare, measuring the actual selected media; no
     * source string is recorded. First-frame and buffer metrics are distinct. */
    fun observePlayback(player:ExoPlayer){
        player.addAnalyticsListener(object:AnalyticsListener{
            private var started=0L
            private var first=false
            private var buffer=0L
            private var dropped=0L
            private var lastLog=0L
            override fun onPlaybackStateChanged(eventTime:AnalyticsListener.EventTime,state:Int){
                val now=SystemClock.elapsedRealtime()
                if(state==Player.STATE_BUFFERING){
                    if(started==0L)started=now
                    if(buffer==0L)buffer=now
                }else if(buffer!=0L){
                    val duration=(now-buffer).coerceAtLeast(0)
                    if(first&&duration>=1000L)Diag.note("BLOFY playback rebufferMs="+duration)
                    buffer=0L
                }
            }
            override fun onRenderedFirstFrame(eventTime:AnalyticsListener.EventTime,output:Any,renderTimeMs:Long){
                if(!first){
                    first=true
                    if(started>0L)Diag.note("BLOFY firstFrameMs="+(SystemClock.elapsedRealtime()-started).coerceAtLeast(0L))
                }
            }
            override fun onDroppedVideoFrames(eventTime:AnalyticsListener.EventTime,droppedFrames:Int,elapsedMs:Long){
                dropped+=droppedFrames
                val now=SystemClock.elapsedRealtime()
                if(now-lastLog>=30_000L&&dropped>0){
                    Diag.note("BLOFY droppedVideoFrames="+dropped)
                    dropped=0;lastLog=now
                }
            }
            override fun onPlayerError(eventTime:AnalyticsListener.EventTime,error:PlaybackException){
                Diag.note("BLOFY media error code="+error.errorCode)
            }
        })
    }
}
