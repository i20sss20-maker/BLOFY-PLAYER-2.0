package tv.blofy.player.ui.details

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import tv.blofy.player.R
import tv.blofy.player.data.PlaylistManager
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.EpisodeEntity
import tv.blofy.player.data.local.StreamEntity
import tv.blofy.player.data.local.WatchStateEntity
import tv.blofy.player.data.metadata.UniversalMetadataClient
import tv.blofy.player.ui.catalog.ArtworkLoader
import tv.blofy.player.ui.common.*

/** Playable provider episodes only. TMDB enriches the selected season, never creates
 * playback rows. The original episode/download screen remains available. */
internal class InlineEpisodeShelf(
    private val activity: AppCompatActivity,
    private val host: LinearLayout,
    private val series: StreamEntity,
    private val onPlay: (EpisodeEntity, Long) -> Unit,
    private val onOpenAll: () -> Unit
):DefaultLifecycleObserver {
    private val dao = BlofyDatabase.get(activity.applicationContext).dao()
    private val ar = androidx.core.os.ConfigurationCompat.getLocales(activity.resources.configuration).get(0)?.language=="ar"
    private val cardWidth = if(activity.resources.configuration.screenWidthDp>=600) 184 else 160
    private val tabs=LinearLayout(activity).apply { orientation=LinearLayout.HORIZONTAL }
    private val row=LinearLayout(activity).apply { orientation=LinearLayout.HORIZONTAL }
    private val scroll=HorizontalScrollView(activity).apply {
        isHorizontalScrollBarEnabled=false
        addView(row,FrameLayout.LayoutParams(-2,-2))
    }
    private val status=TextView(activity).apply { setTextColor(Color.LTGRAY); textSize=13f }
    private val nav=LinearLayout(activity).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.START }
    private val prev=button(if(ar) "السابق" else "Previous") { changePage(-1) }
    private val next=button(if(ar) "التالي" else "Next") { changePage(1) }
    private val reload=button(if(ar) "تحميل الحلقات" else "Load episodes") { refresh() }
    private var episodes=emptyList<EpisodeEntity>()
    private var states=emptyMap<String,WatchStateEntity>()
    private var season:Int?=null
    private var page=0
    private var tmdbId:Int?=null
    private var seriesArtwork:List<String?> = listOf(series.backdrop,series.icon)
    private var retrySeasonAt=0L
    private var providerArtwork=emptyMap<String,List<String>>()
    private var artworkRead:Job?=null
    private var request:Job?=null
    private var requestedSeason:Int?=null
    private var requestGeneration=0L
    private val retryEnrichment=Runnable { enrich() }
    private var loadJob:Job?=null
    private val metadata=linkedMapOf<Int,UniversalMetadataClient.SeasonInfo>()
    private data class Card(val episode:EpisodeEntity,val image:ImageView,val title:TextView,val description:TextView,val rating:TextView,val progress:ProgressBar)
    private val cards=ArrayList<Card>()
    private fun dp(n:Int)=(n*activity.resources.displayMetrics.density).toInt()
    private fun button(label:String, action:()->Unit)=Button(activity).apply {
        text=label; ContentScreenStyle.styleAction(this,false); setOnClickListener { action() }
    }
    init {
        host.orientation=LinearLayout.VERTICAL
        host.addView(TextView(activity).apply {
            text=activity.getString(R.string.details_seasons_episodes); textSize=21f
            setTextColor(Color.WHITE); typeface=BlofyTvDesign.HeadingTypeface
            setPadding(0,dp(12),0,dp(8))
        })
        host.addView(HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled=false
            addView(tabs,FrameLayout.LayoutParams(-2,-2))
        },LinearLayout.LayoutParams(-1,-2))
        host.addView(status,LinearLayout.LayoutParams(-1,-2))
        host.addView(scroll,LinearLayout.LayoutParams(-1,-2))
        nav.addView(prev);nav.addView(next);nav.addView(reload)
        nav.addView(button(if(ar) "جميع الحلقات والتنزيلات" else "All episodes & downloads",onOpenAll))
        host.addView(CinemaStyle.actionStrip(activity,nav),LinearLayout.LayoutParams(-1,-2))
    }
    fun start(initial:List<EpisodeEntity>,progress:Map<String,WatchStateEntity>) {
        states=progress; setEpisodes(initial)
        activity.lifecycleScope.launch {
            var firstSnapshot=true
            dao.episodes(series.providerId,series.remoteId).collect { updated ->
                if(updated!=episodes || firstSnapshot) {
                    states=dao.watchStatesForSeries(series.providerId,series.remoteId).associateBy { it.contentKey }
                    setEpisodes(updated)
                }
                if(firstSnapshot) {
                    firstSnapshot=false
                    // A slow local reader is not proof the catalog is empty.
                    if(updated.isEmpty()) refresh()
                }
            }
        }
        activity.lifecycle.addObserver(this)
    }
    fun focusFirst() {
        host.requestRectangleOnScreen(android.graphics.Rect(0,0,host.width,dp(180)),true)
        (tabs.getChildAt(0) ?: reload.takeIf { it.visibility==View.VISIBLE } ?: row.getChildAt(0))?.requestFocus()
    }
    fun updateArtwork(backdrop:String?,poster:String?) {
        val next=listOf(backdrop,poster,series.backdrop,series.icon).distinct()
        if(seriesArtwork!=next) {
            seriesArtwork=next
            applyMetadata(season?.let { metadata[it] })
        }
        refreshProviderArtwork()
    }
    fun updateIdentity(id:Int?) {
        if(id==tmdbId || (id==null && tmdbId!=null))return
        tmdbId=id; cancelEnrichment(); metadata.clear();retrySeasonAt=0L
        applyMetadata(null); enrich()
    }
    private fun setEpisodes(items:List<EpisodeEntity>) {
        val sorted=items.distinctBy { it.key }.sortedWith(compareBy<EpisodeEntity>{it.season}.thenBy{it.episode})
        if (sorted == episodes && tabs.childCount > 0) return
        val previousSeasons=episodes.map { it.season }.distinct()
        episodes=sorted
        val seasons=episodes.map { it.season }.distinct()
        if(season !in seasons){season=seasons.firstOrNull();page=0}
        if (previousSeasons != seasons || tabs.childCount == 0) rebuildTabs()
        render(); enrich()
    }
    private fun refresh() {
        if(loadJob?.isActive==true)return
        reload.isEnabled=false
        status.text=activity.getString(R.string.episodes_preparing)
        loadJob=activity.lifecycleScope.launch {
            try {
                val connected=DetailsConnection.resolve(activity,series.providerId) ?: return@launch
                withTimeoutOrNull(45_000L) {
                    withContext(Dispatchers.IO) {
                        tv.blofy.player.data.metadata.ProviderDetailsRepository.refresh(
                            activity.applicationContext,connected,series)
                        if(dao.episodeSnapshot(series.providerId,series.remoteId).isEmpty()) {
                            PlaylistManager.forProvider(activity.applicationContext,connected,dao,episodeRequest=true)
                                .syncSeriesEpisodes(connected,series.remoteId,preserveCachedRows=true)
                        }
                    }
                }
            } catch(cancelled:CancellationException){throw cancelled}
            catch(_:Exception){}
            finally {
                reload.isEnabled=true
                if(episodes.isEmpty()) status.text=if(ar) "الحلقات غير متاحة الآن، حاول التحديث." else "Episodes unavailable; retry loading."
            }
        }
    }
    private fun rebuildTabs() {
        tabs.removeAllViews()
        episodes.map { it.season }.distinct().forEach { n ->
            tabs.addView(button(activity.getString(R.string.episodes_season,n)) {
                if(season!=n){cancelEnrichment();season=n;page=0;updateTabColors();render();enrich()}
            }.apply { tag=n },LinearLayout.LayoutParams(-2,dp(48)).apply { marginEnd=dp(6) })
        }
        updateTabColors()
    }
    private fun updateTabColors() {
        for(i in 0 until tabs.childCount) {
            val b=tabs.getChildAt(i) as Button
            ContentScreenStyle.styleAction(b,b.tag==season)
        }
    }
    private fun selected()=episodes.filter { it.season==season }
    private fun changePage(delta:Int) {
        val max=((selected().size-1).coerceAtLeast(0))/12
        page=(page+delta).coerceIn(0,max);render();enrich()
    }
    private fun text(size:Float,lines:Int)=TextView(activity).apply {
        textSize=size;setTextColor(Color.WHITE);maxLines=lines
        ellipsize=android.text.TextUtils.TruncateAt.END
    }
    private fun render() {
        val focusedKey = row.findFocus()?.tag as? String
        cards.forEach { ArtworkLoader.cancel(it.image) };cards.clear();row.removeAllViews()
        val visible=selected()
        page=page.coerceIn(0,((visible.size-1).coerceAtLeast(0))/12)
        prev.isEnabled=page>0;next.isEnabled=(page+1)*12<visible.size
        reload.visibility=if(episodes.isEmpty()) View.VISIBLE else View.GONE
        status.text=if(visible.isEmpty()) activity.getString(R.string.episodes_preparing)
            else "${page*12+1}–${minOf((page+1)*12,visible.size)} / ${visible.size}"
        visible.drop(page*12).take(12).forEach { episode ->
            val state=states[episode.key]
            val tile=LinearLayout(activity).apply {
                orientation=LinearLayout.VERTICAL;setPadding(dp(5),dp(5),dp(5),dp(8))
                id=View.generateViewId();tag=episode.key;isFocusable=true;isClickable=true
                background=CinemaStyle.surface(activity,false,radiusDp=12)
                setOnFocusChangeListener { v,focused -> v.background=CinemaStyle.surface(activity,focused,radiusDp=12) }
                setOnClickListener { onPlay(episode,states[episode.key]?.takeUnless { it.completed }?.positionMs?:0L) }
            }
            val frame=FrameLayout(activity).apply {
                background=GradientDrawable().apply { cornerRadius=dp(8).toFloat();setColor(CinemaStyle.Surface) }
                clipToOutline=true
            }
            val image=ImageView(activity).apply { scaleType=ImageView.ScaleType.CENTER_CROP }
            frame.addView(image,FrameLayout.LayoutParams(-1,-1))
            frame.addView(text(26f,1).apply { text="▶";gravity=Gravity.CENTER },
                FrameLayout.LayoutParams(dp(48),dp(48),Gravity.CENTER))
            val score=text(12f,1).apply {
                setPadding(dp(6),dp(3),dp(6),dp(3));setBackgroundColor((CinemaStyle.Surface and 0x00FFFFFF) or 0xE0000000.toInt());visibility=View.GONE
            }
            frame.addView(score,FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.RIGHT))
            tile.addView(frame,LinearLayout.LayoutParams(-1,dp((cardWidth-10)*9/16)))
            val progress=ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal).apply {
                max=1000; progressTintList=ColorStateList.valueOf(CinemaStyle.Accent)
                this.progress=if(state!=null && state.durationMs>0)
                    (1000.0*state.positionMs/state.durationMs).toInt().coerceIn(0,1000) else 0
            }
            tile.addView(progress,LinearLayout.LayoutParams(-1,dp(4)))
            val title=text(13f,2)
            val description=text(11f,2).apply { setTextColor(CinemaStyle.Muted) }
            tile.addView(title,LinearLayout.LayoutParams(-1,dp(34)))
            tile.addView(description,LinearLayout.LayoutParams(-1,dp(38)))
            row.addView(tile,LinearLayout.LayoutParams(dp(cardWidth),-2).apply {marginEnd=dp(8)})
            cards.add(Card(episode,image,title,description,score,progress))
        }
        val rtl = row.layoutDirection == View.LAYOUT_DIRECTION_RTL
        for (index in 0 until row.childCount) {
            val tile = row.getChildAt(index)
            val before = row.getChildAt(index - 1)?.id ?: tile.id
            val after = row.getChildAt(index + 1)?.id ?: tile.id
            tile.nextFocusLeftId = if (rtl) after else before
            tile.nextFocusRightId = if (rtl) before else after
            tile.setOnKeyListener { _, keyCode, event ->
                if (keyCode != android.view.KeyEvent.KEYCODE_DPAD_LEFT && keyCode != android.view.KeyEvent.KEYCODE_DPAD_RIGHT) false
                else {
                    if (event.action == android.view.KeyEvent.ACTION_DOWN) {
                        val delta = if ((keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) != rtl) 1 else -1
                        row.getChildAt(index + delta)?.requestFocus()
                    }
                    true
                }
            }
        }
        applyMetadata(season?.let { metadata[it] })
        refreshProviderArtwork()
        scroll.post {
            val restore = focusedKey?.let { row.findViewWithTag<View>(it) }
            if (restore != null) restore.requestFocus()
            else if (!row.hasFocus()) scroll.scrollTo(if (rtl) (row.width - scroll.width).coerceAtLeast(0) else 0, 0)
        }
    }
    private fun refreshProviderArtwork() {
        artworkRead?.cancel()
        val keys=cards.map { it.episode.key }
        if(keys.isEmpty())return
        artworkRead=activity.lifecycleScope.launch {
            val found=withContext(Dispatchers.IO) {
                tv.blofy.player.data.metadata.ProviderMetadataCache.readArtworkForPage(activity.applicationContext,keys)
            }
            if(cards.map { it.episode.key }==keys && providerArtwork!=found) {
                providerArtwork=found
                applyMetadata(season?.let { metadata[it] })
            }
        }
    }
    private fun applyMetadata(info:UniversalMetadataClient.SeasonInfo?) {
        cards.forEach { c ->
            val e=info?.takeIf { it.number==c.episode.season }?.episodes?.get(c.episode.episode)
            c.title.text="${c.episode.episode}. ${e?.title?.takeIf { it.isNotBlank() } ?: c.episode.title}"
            c.description.text=e?.overview.orEmpty()
            val rating=e?.rating?.takeIf { it>0 && it<=10 }
            c.rating.visibility=if(rating==null) View.GONE else View.VISIBLE
            c.rating.text=rating?.let { String.format(java.util.Locale.US,"%.1f",it) }.orEmpty()
            if(rating!=null && !OfficialRatingLogo.attach(c.rating,"tmdb",compact=true)) c.rating.text="TMDB "+c.rating.text
            val artwork=(listOf(e?.stillUrl)+providerArtwork[c.episode.key].orEmpty()).filterNotNull().filter(String::isNotBlank).distinct()
            if(artwork.isEmpty()) { ArtworkLoader.cancel(c.image);c.image.setImageResource(R.drawable.blofy_logo) }
            else ArtworkLoader.load(c.image,artwork) {
                if(c.image.isAttachedToWindow)c.image.setImageResource(R.drawable.blofy_logo)
            }
        }
    }
    override fun onResume(owner:LifecycleOwner) {
        enrich()
        activity.lifecycleScope.launch {
            states=dao.watchStatesForSeries(series.providerId,series.remoteId).associateBy { it.contentKey }
            cards.forEach { c ->
                val state=states[c.episode.key]
                c.progress.progress=if(state!=null && state.durationMs>0)
                    (1000.0*state.positionMs/state.durationMs).toInt().coerceIn(0,1000) else 0
            }
        }
    }
    override fun onPause(owner:LifecycleOwner) {
        cancelEnrichment()
    }
    override fun onDestroy(owner:LifecycleOwner) {
        cancelEnrichment();loadJob?.cancel();artworkRead?.cancel()
        cards.forEach { ArtworkLoader.cancel(it.image) }
        owner.lifecycle.removeObserver(this)
    }
    private fun cancelEnrichment() {
        requestGeneration++
        request?.cancel()
        request=null
        requestedSeason=null
        host.removeCallbacks(retryEnrichment)
    }
    private fun enrich() {
        val id=tmdbId ?: return
        val selectedSeason=season ?: return
        if(!activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))return
        metadata[selectedSeason]?.let { if(it.episodes.isNotEmpty()) { applyMetadata(it);return } }
        if(request?.isActive==true && requestedSeason==selectedSeason)return
        if(requestedSeason==selectedSeason && android.os.SystemClock.elapsedRealtime()<retrySeasonAt)return
        cancelEnrichment()
        requestedSeason=selectedSeason
        val generation=requestGeneration
        request=activity.lifecycleScope.launch {
            val info=UniversalMetadataClient.cachedSeason(id,selectedSeason)
                ?: withTimeoutOrNull(12_000L) { UniversalMetadataClient.fetchSeason(id,selectedSeason) }
            if(generation!=requestGeneration || tmdbId!=id || season!=selectedSeason ||
                !activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))return@launch
            if(info==null || info.episodes.isEmpty()) {
                retrySeasonAt=android.os.SystemClock.elapsedRealtime()+30_000L
                host.removeCallbacks(retryEnrichment)
                host.postDelayed(retryEnrichment,30_500L)
                return@launch
            }
            retrySeasonAt=0L
            if(metadata.size>=8) metadata.remove(metadata.keys.first())
            metadata[selectedSeason]=info
            applyMetadata(info)
        }
    }
}
