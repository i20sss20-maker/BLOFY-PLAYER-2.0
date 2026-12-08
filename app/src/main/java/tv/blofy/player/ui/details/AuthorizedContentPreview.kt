package tv.blofy.player.ui.details

import android.os.Handler
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.blofy.player.core.playback.BlofyPlaybackSession
import tv.blofy.player.core.playback.ContentUrlResolver
import tv.blofy.player.core.profile.ProfileStore
import tv.blofy.player.core.provider.ProviderKind
import tv.blofy.player.core.provider.ProviderProfile
import tv.blofy.player.core.provider.TransportPreference
import tv.blofy.player.data.CatalogPlaybackGate
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.ProviderEntity

/** Short local preview, not a watch session. Never stores a resume position,
 * never downloads media and never uses an unverified external trailer URL.
 * All routes are resolved against the currently selected authorized provider.
 */
@OptIn(markerClass = [UnstableApi::class])
internal class AuthorizedContentPreview(
    private val activity: AppCompatActivity,
    private val box: FrameLayout,
    private val still: ImageView,
    private val handler: Handler,
    private val route: suspend () -> Route?,
    private val onEnded: () -> Unit
) {
    data class Route(val provider: ProviderEntity,val url: String,val kind: String)
    private var task: Job? = null
    private var session: BlofyPlaybackSession? = null
    private var output: PlayerView? = null
    private var registered = false
    private var generation = 0
    val active: Boolean get() = task?.isActive == true || session != null
    fun start(seconds: Int) {
        if(active || CatalogPlaybackGate.isPlaying || ProfileStore.isKids(activity)) return
        val token=++generation
        task=activity.lifecycleScope.launch {
            try {
                val target=route() ?: return@launch
                if(token!=generation || !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                    !activity.hasWindowFocus() || CatalogPlaybackGate.isPlaying) return@launch
                val provider=target.provider
                val profile=ProviderProfile(providerKey=provider.id,providerKind=ProviderKind.from(provider.providerType),
                    transport=if(provider.preferredTransport.equals("http",true)) TransportPreference.HTTP_FIRST else TransportPreference.CRONET_FIRST,
                    allowCrossProtocolRedirects=provider.allowCrossProtocolRedirects)
                val playerView=(activity.layoutInflater.inflate(tv.blofy.player.R.layout.blofy_cinema_background_preview,box,false) as PlayerView).apply {
                    alpha=0f;isClickable=false;isLongClickable=false
                    importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    useController=false; isFocusable=false; isFocusableInTouchMode=false
                    setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    resizeMode=androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    descendantFocusability=android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                }
                val playback=BlofyPlaybackSession(activity,profile,target.kind,
                    onTerminalError={ handler.post { if(token==generation) stop() } },previewOnly=true)
                session=playback; output=playerView
                CatalogPlaybackGate.playerStarted(); registered=true
                val parameters=playback.player.trackSelectionParameters
                val builder=parameters.buildUpon().setMaxVideoSize(1280,720)
                if(builder is androidx.media3.exoplayer.trackselection.DefaultTrackSelector.Parameters.Builder) {
                    builder.setExceedVideoConstraintsIfNecessary(false)
                    builder.setExceedRendererCapabilitiesIfNecessary(false)
                }
                playback.player.trackSelectionParameters=builder.build()
                playback.player.volume=0f
                playerView.player=playback.player
                box.addView(playerView,FrameLayout.LayoutParams(-1,-1))
                var rendered=false
                var firstFrameAt=0L
                var bufferingAt=0L
                playback.player.addListener(object:Player.Listener {
                    override fun onRenderedFirstFrame() {
                        if(token!=generation || session!==playback)return
                        rendered=true
                        if(firstFrameAt==0L)firstFrameAt=android.os.SystemClock.elapsedRealtime()
                        bufferingAt=0L
                        playerView.alpha=1f
                        still.visibility=View.INVISIBLE
                        playback.player.volume=1f
                    }
                    override fun onPlaybackStateChanged(playbackState:Int) {
                        if(token!=generation || session!==playback)return
                        if(playbackState==Player.STATE_BUFFERING) {
                            bufferingAt=android.os.SystemClock.elapsedRealtime()
                            playerView.alpha=0f
                            still.visibility=View.VISIBLE
                            playback.player.volume=0f
                            rendered=false
                        }
                        if(playbackState==Player.STATE_ENDED) handler.post { if(token==generation) stop() }
                    }
                })
                playback.play(target.url)
                val started=android.os.SystemClock.elapsedRealtime()
                val deadline=started+8_000L+seconds*1000L
                while(token==generation && android.os.SystemClock.elapsedRealtime()<deadline) {
                    val now=android.os.SystemClock.elapsedRealtime()
                    if(!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                        !activity.hasWindowFocus() ||
                        (firstFrameAt==0L && now-started>=8_000L) ||
                        (firstFrameAt!=0L && now-firstFrameAt>=seconds*1000L) ||
                        (firstFrameAt!=0L && bufferingAt!=0L && now-bufferingAt>=1500L) ||
                        (firstFrameAt!=0L && !rendered && playback.player.playbackState==Player.STATE_READY)) break
                    delay(200L)
                }
            } catch(cancelled:CancellationException) { throw cancelled }
            catch(_:Exception) { /* Preview never prevents full playback. */ }
            finally { if(token==generation) { task=null; release(); onEnded() } }
        }
    }
    fun stop() {
        generation++
        task?.cancel(); task=null
        release()
    }
    private fun release() {
        val old=session; session=null
        val view=output; output=null
        still.visibility=View.VISIBLE
        view?.alpha=0f
        try { old?.release { view?.player=null } }
        catch(_:Exception) { }
        finally {
            view?.let { box.removeView(it) }
            if(registered) { registered=false; CatalogPlaybackGate.playerStopped() }
            still.visibility=View.VISIBLE
        }
    }
    companion object {
        suspend fun resolve(activity:AppCompatActivity,providerId:String,key:String,episodeKey:String?=null):Route? {
            if(ProfileStore.isKids(activity))return null
            val dao=BlofyDatabase.get(activity.applicationContext).dao()
            if(dao.activeProviderId()!=providerId)return null
            val stream=dao.stream(key)?.takeIf { it.providerId==providerId && !it.locked } ?: return null
            if(stream.kind=="series" && episodeKey==null)return null
            val provider=DetailsConnection.resolve(activity,providerId) ?: return null
            if(dao.activeProviderId()!=provider.id)return null
            val current=dao.stream(key)?.takeIf { it.providerId==provider.id && !it.locked && it.kind==stream.kind } ?: return null
            return when(current.kind) {
                "movie" -> Route(provider,ContentUrlResolver.movie(provider,current),"movie")
                "series" -> {
                    val episode=episodeKey?.let { dao.episode(it) }
                        ?.takeIf { it.providerId==provider.id && it.seriesId==current.remoteId } ?: return null
                    Route(provider,ContentUrlResolver.episode(provider,episode),"episode")
                }
                else -> null
            }
        }
    }
}
