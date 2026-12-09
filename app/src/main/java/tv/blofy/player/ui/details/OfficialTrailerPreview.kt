package tv.blofy.player.ui.details

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import tv.blofy.player.ui.catalog.ArtworkLoader
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.common.ContentScreenStyle
import tv.blofy.player.ui.common.StreamAppearance

/** Official embeddable trailer only. No raw video extraction, stream proxies, credentials,
 * ads suppression, hidden playback, or native JavaScript bridge. */
internal class OfficialTrailerPreview(
    private val activity:AppCompatActivity, private val host:LinearLayout,
    private val contentKey:String,
    private val inlineHero:Boolean=false,
    private val onAvailability:(Boolean)->Unit={},
    private val fallbackRoute:(suspend ()->AuthorizedContentPreview.Route?)?=null,
    private val backgroundTarget:FrameLayout?=null,
    private val backgroundStill:ImageView?=null,
    private val manualOnly:Boolean=false
):DefaultLifecycleObserver {
    private val ar=androidx.core.os.ConfigurationCompat.getLocales(activity.resources.configuration).get(0)?.language=="ar"
    private val prefs=activity.applicationContext.getSharedPreferences("blofy_trailer_preferences",Context.MODE_PRIVATE)
    private val handler=Handler(Looper.getMainLooper())
    private val lowRam=tv.blofy.player.core.device.StreamDeviceCompatibility.current(activity).lowMemory
    private val audioManager=activity.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
    private var audioHeld=false
    private val audioListener=android.media.AudioManager.OnAudioFocusChangeListener { change ->
        if(change<0) handler.post {
            // A lost audio focus must not restart a trailer over other media.
            playedVideo=key
            manualRequested=false
            releasePlayer()
        }
    }
    private val box=FrameLayout(activity)
    private val still=ImageView(activity).apply { scaleType=ImageView.ScaleType.CENTER_CROP }
    private var web:WebView?=null
    private var key:String?=null
    private var art:String?=null
    private var stopped=false
    private var playedVideo: String? = null
    private var firstRenderedAt=0L
    private var officialFailed=false
    private var nativeAttempted=false
    private var manualRequested=false
    private var officialStarted=false
    private var automaticStartedAt=0L
    private var retryAt=0L
    private var retries=0
    private var autoplayBlocked=false
    private var suspendedForPlayback=false
    private val nativePreview=fallbackRoute?.let { AuthorizedContentPreview(activity,backgroundTarget ?: box,backgroundStill ?: still,handler,it) {} }
    private val heading=TextView(activity).apply {
        text=if(ar) "المعاينة السينمائية" else "Cinema preview"
        textSize=14f;setTextColor(Color.WHITE);typeface=BlofyTvDesign.HeadingTypeface
    }
    private val opt=Button(activity).apply {
        ContentScreenStyle.styleAction(this,false)
        setOnClickListener { toggle() }
    }
    private val poll=object:Runnable {
        override fun run() {
            if(stopped || suspendedForPlayback || !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
            val visible=eligible()
            if(!visible) {
                if(web!=null) {
                    if(!inlineHero || !officialStarted) playedVideo=null
                    manualRequested=false;releasePlayer()
                }
                if(nativePreview?.active==true) nativePreview.stop()
            }
            if(web!=null && PreviewLifetimePolicy.autoFinished(manualRequested,automaticStartedAt,android.os.SystemClock.elapsedRealtime())) {
                manualRequested=false
                releasePlayer()
                heading.text=if(ar) "الإعلان الرسمي • YouTube" else "Official trailer · YouTube"
            }
            if(visible && (enabled() || manualRequested) && web==null && nativePreview?.active!=true) {
                val video=key
                if(video!=null && playedVideo!=video && !officialFailed && android.os.SystemClock.elapsedRealtime()>=retryAt && (backgroundTarget==null || manualRequested)) {
                    playedVideo=video
                    heading.text=if(ar) "الإعلان الرسمي • YouTube" else "Official trailer · YouTube"
                    startPlayer(video)
                } else if(!manualRequested && !nativeAttempted && nativePreview!=null && enabled() && (backgroundTarget!=null || video==null || officialFailed) &&
                    firstRenderedAt>0 && android.os.SystemClock.elapsedRealtime()-firstRenderedAt>=1800L &&
                    !tv.blofy.player.data.CatalogPlaybackGate.isPlaying) {
                    nativeAttempted=true
                    heading.text=if(ar) "معاينة من المحتوى • اشتراكك" else "Content preview · your subscription"
                    nativePreview.start(if(lowRam) 8 else 15)
                }
            }
            val waitingForTrailer = manualRequested || web!=null || nativePreview?.active==true ||
                (!nativeAttempted && nativePreview!=null && enabled()) ||
                (backgroundTarget==null && enabled() && key!=null && !officialFailed && playedVideo!=key)
            if(waitingForTrailer) handler.postDelayed(this,500L)
        }
    }
    init {
        host.orientation=LinearLayout.VERTICAL
        host.visibility=View.GONE
        val width=activity.resources.configuration.screenWidthDp
        val height=if(inlineHero) ((width*.45f-36)*9/16).toInt().coerceIn(200,240) else if(width>=600) 240 else 210
        heading.visibility=View.VISIBLE
        host.addView(heading,LinearLayout.LayoutParams(-1,-2))
        box.setBackgroundColor(Color.BLACK)
        box.addView(still,FrameLayout.LayoutParams(-1,-1))
        host.addView(box,LinearLayout.LayoutParams(-1,dp(height)))
        if(backgroundTarget!=null) box.visibility=View.GONE
        host.addView(opt,LinearLayout.LayoutParams(-2,-2))
        if(backgroundTarget!=null || manualOnly)opt.visibility=View.GONE
        updateLabel()
        activity.lifecycle.addObserver(this)
    }
    private fun wakePoll() {
        if(stopped)return
        handler.removeCallbacks(poll);handler.post(poll)
    }
    private fun dp(n:Int)=(n*activity.resources.displayMetrics.density).toInt()
    private fun enabled()=!manualOnly && prefs.getBoolean("automatic_official_preview",true)
    private fun updateLabel() {
        opt.text=if(enabled()) "Ⅱ" else "▶"
        opt.contentDescription=if(enabled()) {if(ar) "إيقاف المعاينة" else "Disable preview"}
            else {if(ar) "تشغيل المعاينة" else "Enable preview"}
    }
    private fun toggle() {
        if(enabled()) {
            prefs.edit().putBoolean("automatic_official_preview",false).apply()
            manualRequested=false;releasePlayer();nativePreview?.stop();updateLabel();return
        }
        AlertDialog.Builder(activity)
            .setTitle(if(ar) "المعاينة التلقائية" else "Automatic preview")
            .setMessage(if(ar) "تشغيل المعاينة بالصوت عند ظهور التفاصيل. عند غياب الإعلان تبقى صورة العمل. يستخدم مشغل YouTube الرسمي وقد يشارك بيانات تشغيل وجهاز مع YouTube. لا يرسل بيانات اشتراكك."
            else "Play a short preview with sound when visible. If no official trailer is available, the artwork remains visible. YouTube's official player may share device and playback data with YouTube. Subscription credentials are not sent.")
            .setPositiveButton(if(ar) "تفعيل" else "Enable") { _,_ ->
                prefs.edit().putBoolean("automatic_official_preview",true).apply();playedVideo=null;officialFailed=false;nativeAttempted=false;retries=0;retryAt=0L;updateLabel();wakePoll()
            }.setNegativeButton(android.R.string.cancel,null).show()
    }
    fun render(officialUrl:String?,artwork:String?) {
        val id=keyFromUrl(officialUrl) ?: key
        if(firstRenderedAt!=0L && id==key && art==artwork)return
        if(firstRenderedAt==0L)firstRenderedAt=android.os.SystemClock.elapsedRealtime()
        if(id!=key) {
            releasePlayer();playedVideo=null;officialFailed=false;retries=0;retryAt=0L
            if(backgroundTarget==null) { nativePreview?.stop();nativeAttempted=false }
        }
        key=id;art=artwork
        host.visibility=if((id!=null || nativePreview!=null) && StreamAppearance.cinema && (backgroundTarget==null || manualRequested) && (!manualOnly || manualRequested)) View.VISIBLE else View.GONE
        onAvailability(host.visibility==View.VISIBLE)
        if(host.visibility==View.VISIBLE && backgroundTarget==null) ArtworkLoader.load(still,artwork)
        else ArtworkLoader.cancel(still)
        wakePoll()
    }
    private fun eligible():Boolean {
        if((key==null && nativePreview==null) || !StreamAppearance.cinema ||
            !activity.hasWindowFocus() || (!enabled() && !manualRequested)) return false
        val target=if(backgroundTarget!=null && !manualRequested) backgroundTarget else box
        if(!target.isShown)return false
        if(target.width<dp(120) || target.height<dp(30))return false
        val visible=Rect()
        if(!target.getGlobalVisibleRect(visible))return false
        return visible.width().toLong()*visible.height()*2L>target.width.toLong()*target.height
    }
    fun playOfficialManually(url:String):Boolean {
        val video=keyFromUrl(url) ?: return false
        if(!StreamAppearance.cinema || (officialFailed && video==key)) return false
        releasePlayer();nativePreview?.stop()
        key=video;playedVideo=null;officialFailed=false;manualRequested=true;retries=0;retryAt=0L;suspendedForPlayback=false
        host.visibility=View.VISIBLE;box.visibility=View.VISIBLE;onAvailability(true)
        ArtworkLoader.load(still,art)
        host.post {
            if(!activity.isFinishing && !activity.isDestroyed)
                host.requestRectangleOnScreen(Rect(0,0,host.width,host.height),false)
            wakePoll()
        }
        return true
    }
    private fun startPlayer(id:String) {
        officialStarted=false
        automaticStartedAt=0L
        autoplayBlocked=false
        heading.text=if(ar) "جاري تحميل الإعلان الرسمي…" else "Loading official trailer…"
        try {
            @Suppress("DEPRECATION")
            val focus = audioManager?.requestAudioFocus(audioListener, android.media.AudioManager.STREAM_MUSIC,
                android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            if(focus != android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { retryPlayer();return }
            audioHeld=true
            val origin="https://"+activity.packageName.lowercase(java.util.Locale.ROOT)
            val player=WebView(activity)
            web=player
            player.settings.apply {
                javaScriptEnabled=true
                domStorageEnabled=true
                allowFileAccess=false
                allowContentAccess=false
                mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                mediaPlaybackRequiresUserGesture=false
                setSupportMultipleWindows(false)
            }
            player.setBackgroundColor(Color.BLACK)
            player.isFocusable=true
            player.isFocusableInTouchMode=true
            player.webViewClient=object:WebViewClient() {
                override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean {
                    if(!request.isForMainFrame)return false
                    val url=request.url
                    // Do not launch another app in response to automatic iframe navigation.
                    if(request.hasGesture() && url.scheme=="https" && url.host in setOf("www.youtube.com","youtube.com","youtu.be")) {
                        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW,url)) }
                    }
                    return true
                }
                override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError) {
                    if(request.isForMainFrame) handler.post { if(web===view) retryPlayer() }
                }
                override fun onRenderProcessGone(view:WebView,detail:android.webkit.RenderProcessGoneDetail):Boolean {
                    if(web===view) retryPlayer()
                    return true
                }
            }
            player.webChromeClient=object:WebChromeClient() {
                override fun onReceivedTitle(view:WebView,title:String?) {
                    if(web!==view) return
                    if(title=="blofy-preview-playing") {
                        officialStarted=true
                        if(automaticStartedAt==0L) automaticStartedAt=android.os.SystemClock.elapsedRealtime()
                        autoplayBlocked=false
                        retries=0
                        still.visibility=View.GONE
                        heading.text=if(ar) "الإعلان الرسمي • YouTube" else "Official trailer · YouTube"
                    } else if(title=="blofy-preview-ended") {
                        handler.post { if(web===view) { manualRequested=false;releasePlayer() } }
                    } else if(title=="blofy-preview-autoplay-blocked") {
                        // Keep the official controls available when the device blocks sound autoplay.
                        autoplayBlocked=true
                        heading.text=if(ar) "اضغط تشغيل الإعلان" else "Press play for trailer"
                    } else if(title?.startsWith("blofy-preview-unavailable")==true) handler.post {
                        if(web===view) {
                            android.util.Log.w("BlofyCinemaPreview",title.orEmpty())
                            val permanent=title.orEmpty().substringAfterLast('-') in setOf("100","101","150")
                            if(permanent) {
                                officialFailed=true;manualRequested=false;releasePlayer()
                                heading.text=if(ar) "الإعلان غير متاح هنا" else "Trailer unavailable here"
                            } else retryPlayer()
                        }
                    }
                }
            }
            box.addView(player,FrameLayout.LayoutParams(-1,-1))
            player.loadDataWithBaseURL(origin+"/",html(id,origin),"text/html","UTF-8",null)
            handler.postDelayed({
                if(web===player && !officialStarted && !autoplayBlocked) {
                    android.util.Log.w("BlofyCinemaPreview","official_start_timeout")
                    retryPlayer()
                }
            }, if(lowRam) 24_000L else 40_000L)
        } catch(_:Exception) { retryPlayer() }
    }
    private fun retryPlayer() {
        releasePlayer()
        playedVideo=null
        retries++
        if(retries>=3) {
            officialFailed=true
            manualRequested=false
            heading.text=if(ar) "تعذر تشغيل الإعلان • افتحه في YouTube" else "Trailer unavailable · Open in YouTube"
        } else {
            retryAt=android.os.SystemClock.elapsedRealtime()+if(retries==1) 4_000L else 12_000L
            heading.text=if(ar) "إعادة محاولة الإعلان…" else "Retrying trailer…"
        }
    }
    private fun releasePlayer() {
        val player=web;web=null
        automaticStartedAt=0L
        if(player!=null) {
            box.removeView(player)
            runCatching { player.onPause();player.stopLoading();player.destroy() }
        }
        if(audioHeld) {
            audioHeld=false
            @Suppress("DEPRECATION")
            audioManager?.abandonAudioFocus(audioListener)
        }
        still.visibility=View.VISIBLE
        if((backgroundTarget!=null || manualOnly) && !manualRequested) {box.visibility=View.GONE;host.visibility=View.GONE}
    }
    override fun onResume(owner:LifecycleOwner) {
        stopped=false;suspendedForPlayback=false
        // Returning to the same details screen does not replay an already-started automatic trailer.
        // Keep completed or failed automatic attempts for this exact content.
        // The explicit trailer action can still request playback again.
        if(playedVideo!=key && !officialFailed) { retries=0;retryAt=0L }
        handler.removeCallbacks(poll);handler.post(poll)
    }
    fun stopForPlayback() { suspendedForPlayback=true;handler.removeCallbacks(poll);manualRequested=false;playedVideo=key;nativeAttempted=true;releasePlayer();nativePreview?.stop() }
    fun restoreAfterFailedNavigation() {
        if(stopped || activity.isFinishing || activity.isDestroyed) return
        suspendedForPlayback=false
        // Do not launch automatically again merely because playback failed.
        wakePoll()
    }
    override fun onPause(owner:LifecycleOwner) {
        stopped=true;manualRequested=false;handler.removeCallbacks(poll);releasePlayer();nativePreview?.stop()
    }
    override fun onDestroy(owner:LifecycleOwner) {
        stopped=true;handler.removeCallbacks(poll);releasePlayer();nativePreview?.stop();ArtworkLoader.cancel(still)
        owner.lifecycle.removeObserver(this)
    }
    companion object {
        internal fun keyFromUrl(value:String?):String? =
            Regex("""https://www[.]youtube[.]com/watch[?]v=([A-Za-z0-9_-]{11})""")
                .matchEntire(value.orEmpty())?.groupValues?.get(1)
        private fun html(id:String,origin:String)="""
            <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
            <meta name="referrer" content="strict-origin-when-cross-origin"><title>BLOFY official trailer</title>
            <style>html,body,#player{margin:0;width:100%;height:100%;background:#000;overflow:hidden}</style>
            </head><body><div id="player"></div>
            <script src="https://www.youtube.com/iframe_api"></script><script>
            var player,started=false;
            function fail(e){document.title='blofy-preview-unavailable-'+((e&&e.data)||'blocked-or-timeout')}
            function onYouTubeIframeAPIReady(){
              player=new YT.Player('player',{width:'100%',height:'100%',videoId:'$id',
                playerVars:{playsinline:1,controls:1,loop:0,origin:'$origin'},
                events:{onReady:function(e){e.target.unMute();e.target.playVideo()},
                  onStateChange:function(e){
                    if(e.data===YT.PlayerState.PLAYING){
                      started=true;document.title='blofy-preview-playing';
                    } else if(e.data===YT.PlayerState.ENDED){
                      document.title='blofy-preview-ended';
                    }
                  },onError:fail,onAutoplayBlocked:function(){document.title='blofy-preview-autoplay-blocked'}}
              })
            }
            </script></body></html>
        """.trimIndent()
    }
}
