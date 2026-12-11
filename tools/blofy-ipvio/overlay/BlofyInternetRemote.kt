package com.ipvio.stream

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

internal object BlofyInternetRemote {
    var panel by mutableStateOf(false)
    var active by mutableStateOf(false)
        private set
    internal fun start(){if(BlofyCentralConnect.ENABLED){active=true;panel=true}}
    internal fun stop(){active=false;panel=false}
    private val rng=SecureRandom()
    fun handle():String=ByteArray(32).also(rng::nextBytes).joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
    internal fun visible(c:Context,item:Item):Boolean =
        !DemoMode.active&&!PlaylistStore.loading&&!CatPlaceholder.isPlaceholder(item)&&
            !PrivateCats.isPrivateId(item.id)&&PrivateCats.filter(listOf(item)).isNotEmpty()&&PlaylistStore.shownFilter()(item)
    internal fun search(c:Context,q:String):List<Item>{
        if(q.trim().length !in 2..80||DemoMode.active||PlaylistStore.loading)return emptyList()
        val all=PrivateCats.visible(PlaylistStore.channels)
        val idx=SearchCache.build(all)
        val (m0,s0,l)=idx.find(q)
        val db=SearchDb.find(c,q)
        val (m,s)=BlofySearchAliases.resolve(c,idx,q,db?.first?:m0,db?.second?:s0)
        // Keep the transmitted result set small and let each kind appear.
        return (m.asSequence().filter{visible(c,it)}.take(4).toList()+
            s.asSequence().filter{visible(c,it)}.take(4).toList()+
            l.asSequence().filter{visible(c,it)}.take(4).toList()).distinctBy{it.kind to it.id}.take(12)
    }
}

/** Hosted by the application content, not the QR overlay, so closing the
 * pairing dialog does not terminate an approved session. A profile or
 * catalogue change cancels the session. Never send media URLs to the phone. */
@Composable
internal fun BlofyInternetRemoteHost(onSelect:(Item)->Unit,onEpisode:(Item,Episode)->Unit){
    if(!BlofyCentralConnect.ENABLED||!BlofyInternetRemote.active)return
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val select by rememberUpdatedState(onSelect)
    val playEpisode by rememberUpdatedState(onEpisode)
    val profile=Profiles.active
    val db=PlaylistStore.dbKey
    val url=PlaylistStore.shownUrl
    val privacy=PrivateCats.version
    val adultHidden=Parental.hideAdult
    var session by remember{mutableStateOf<BlofyCentralConnect.Session?>(null)}
    var pending by remember{mutableStateOf(false)}
    var approved by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    var status by remember{mutableStateOf("")}
    fun tr(ar:String,en:String)=if(Lang.code()=="ar")ar else en
    fun valid()=BlofyInternetRemote.active&&Profiles.active==profile&&PlaylistStore.dbKey==db&&
        PlaylistStore.shownUrl==url&&url!=null&&!DemoMode.active&&PrivateCats.version==privacy&&Parental.hideAdult==adultHidden
    LaunchedEffect(Unit){
        var owned:BlofyCentralConnect.Session?=null
        val handles=LinkedHashMap<String,Item>()
        val episodeHandles=LinkedHashMap<String,Pair<Item,Episode>>()
        try{
            if(!valid()){BlofyInternetRemote.stop();return@LaunchedEffect}
            status=tr("جاري إنشاء رمز الربط…","Creating pairing code…")
            val s=BlofyCentralConnect.create("remote")
            if(s==null){status=tr("الربط عبر الإنترنت غير متاح.","Internet pairing unavailable.");return@LaunchedEffect}
            owned=s;session=s
            status=tr("امسح الباركود أو أدخل الرقم من الجوال.","Scan the QR or enter the code on your phone.")
            var deadline=s.expiresAt
            var failures=0
            var last=0L
            while(valid()&&SystemClock.elapsedRealtime()<deadline){
                val state=BlofyCentralConnect.status(s)
                if(state==null){
                    if(++failures>=8)break
                    status=tr("جاري إعادة الاتصال…","Reconnecting…")
                    delay((2500L*failures).coerceAtMost(15_000L))
                    continue
                }
                else{
                    if(failures>0&&approved)status=tr("متصل بالجوال.","Phone connected.")
                    failures=0;pending=state.pending
                    if(state.approved&&!approved){
                        approved=true;deadline=SystemClock.elapsedRealtime()+1800000L
                        status=tr("متصل بالجوال.","Phone connected.")
                    }
                    if(state.approved&&valid()&&!PlaylistStore.loading){
                        val cmd=BlofyCentralConnect.take(s)
                        if(cmd!=null&&cmd.seq>last&&valid()){
                            last=cmd.seq
                            when(cmd.type){
                                "search"->{
                                    handles.clear();episodeHandles.clear()
                                    val items=withContext(BgWork.io){BlofyInternetRemote.search(ctx,cmd.value)}
                                    if(valid()){
                                        val rows=JSONArray()
                                        items.forEach{item->
                                            if(BlofyInternetRemote.visible(ctx,item)){
                                                val h=BlofyInternetRemote.handle()
                                                handles[h]=item
                                                val k=when(item.kind){Kind.MOVIE->"movie";Kind.SERIES->"series";Kind.LIVE->"live"}
                                                val row=JSONObject().put("handle",h).put("title",item.title.take(120)).put("kind",k)
                                                item.year?.takeIf{it in 1888..2100}?.let{row.put("year",it)}
                                                // Cache-only: never contact a metadata provider from the remote loop.
                                                if(item.kind!=Kind.LIVE){
                                                    val m=MetaRepo.cached(item)
                                                    val scores=BlofyCentralServices.cachedPosterScores(item,m)
                                                    val detail=BlofyCentralServices.cachedDetail(item,m)?.meta
                                                    val summary=detail?.overview?.replace(Regex("[\\p{Cc}]")," ")?.trim()?.take(360)
                                                    if(!summary.isNullOrBlank()&&!summary.contains("://"))row.put("overview",summary)
                                                    scores?.imdb?.takeIf{it.isFinite()&&it>0&&it<=10}?.let{row.put("imdb",it)}
                                                    scores?.tmdb?.takeIf{it.isFinite()&&it>0&&it<=10}?.let{row.put("tmdb",it)}
                                                    val poster=(scores?.artwork.orEmpty()+listOfNotNull(m?.poster,item.logo))
                                                        .firstOrNull{it.matches(Regex("https://image[.]tmdb[.]org/t/p/(w92|w154|w185|w342|w500|w780|original)/[A-Za-z0-9_-]{1,150}[.](jpg|jpeg|png|webp)"))}
                                                    if(poster!=null)row.put("poster",poster)
                                                }
                                                if(item.kind==Kind.SERIES&&LazySeries.loaded(item)){
                                                    // Only completed local records; no provider calls
                                                    // or large episode scans on the UI thread.
                                                    val seasons=withContext(BgWork.io){
                                                        val counts=java.util.TreeMap<Int,Int>()
                                                        val seen=HashSet<Pair<Int,Int>>()
                                                        val episodes=LazySeries.full(item).episodes
                                                        if(episodes.size>20000)return@withContext JSONArray()
                                                        for((index,ep) in episodes.withIndex()){
                                                            if(index%128==0)kotlinx.coroutines.yield()
                                                            if(ep.season in 0..999&&ep.num in 1..99999&&seen.add(ep.season to ep.num))
                                                                counts[ep.season]=(counts[ep.season]?:0)+1
                                                        }
                                                        JSONArray().apply{
                                                            counts.entries.take(16).forEach{(number,count)->
                                                                put(JSONObject().put("number",number).put("count",count))
                                                            }
                                                        }
                                                    }
                                                    if(seasons.length()>0)row.put("seasons",seasons)
                                                }
                                                if(valid()&&BlofyInternetRemote.visible(ctx,item))rows.put(row)
                                                else handles.remove(h)
                                            }
                                        }
                                        // Older gateways do not accept poster fields. Retry only the
                                        // result publication, never a playback or activation command.
                                        if(valid()&&!PlaylistStore.loading&&!BlofyCentralConnect.publish(s,cmd.seq,rows)&&valid()){
                                            var hadPoster=false
                                            for(i in 0 until rows.length()){
                                                val row=rows.optJSONObject(i)?:continue
                                                for(key in listOf("poster","imdb","tmdb","overview","seasons"))if(row.has(key)){row.remove(key);hadPoster=true}
                                            }
                                            if(hadPoster)BlofyCentralConnect.publish(s,cmd.seq,rows)
                                        }
                                    }
                                }
                                "inspect"->{
                                    episodeHandles.clear()
                                    val item=handles[cmd.value]
                                    val rows=JSONArray()
                                    // Explicit phone request only. Do not consume a
                                    // provider connection while a viewer is watching.
                                    if(item!=null&&item.kind==Kind.SERIES&&valid()&&
                                        BlofyInternetRemote.visible(ctx,item)&&!AppNav.playing&&!Mem.heapTight(.70)){
                                        val full=try{
                                            withTimeoutOrNull(25000L){withContext(BgWork.io){LazySeries.load(ctx,item)}}
                                        }catch(e:CancellationException){throw e}catch(_:Exception){null}
                                        if(full!=null&&valid()&&!AppNav.playing&&BlofyInternetRemote.visible(ctx,item)){
                                            val seasons=withContext(BgWork.io){
                                                val eps=full.episodes
                                                val counts=java.util.TreeMap<Int,MutableSet<Int>>()
                                                if(eps.size<=20000&&!LazySeries.isStub(full)){
                                                    for((index,ep) in eps.withIndex()){
                                                        if(index%128==0)kotlinx.coroutines.yield()
                                                        if(ep.season in 0..999&&ep.num in 1..99999)
                                                            counts.getOrPut(ep.season){HashSet()}.add(ep.num)
                                                    }
                                                }
                                                JSONArray().apply{
                                                    counts.entries.take(16).forEach{(number,episodes)->
                                                        put(JSONObject().put("number",number).put("count",episodes.size))
                                                    }
                                                }
                                            }
                                            if(valid()&&BlofyInternetRemote.visible(ctx,item)&&seasons.length()>0){
                                                handles[cmd.value]=full
                                                val title=item.title.replace(Regex("[\\p{Cc}]")," ").trim().take(120)
                                                val row=JSONObject().put("handle",cmd.value).put("kind","series")
                                                    .put("title",title.ifBlank{"Series"}).put("seasons",seasons)
                                                item.year?.takeIf{it in 1888..2100}?.let{row.put("year",it)}
                                                rows.put(row)
                                            }
                                        }
                                    }
                                    if(valid())BlofyCentralConnect.publish(s,cmd.seq,rows)
                                }
                                "episodes"->{
                                    episodeHandles.clear()
                                    val parts=cmd.value.split(":")
                                    val item=parts.getOrNull(0)?.let{handles[it]}
                                    val season=parts.getOrNull(1)?.toIntOrNull()
                                    val page=parts.getOrNull(2)?.toIntOrNull()
                                    if(item!=null&&item.kind==Kind.SERIES&&season!=null&&season in 0..999&&page!=null&&page in 0..8333&&valid()&&BlofyInternetRemote.visible(ctx,item)){
                                        val episodes=withContext(BgWork.io){
                                            val all=LazySeries.full(item).episodes
                                            if(all.size>20000||!LazySeries.loaded(item))emptyList()
                                            else all.asSequence().filter{it.season==season&&it.num in 1..99999}
                                                .distinctBy{it.num}.sortedBy{it.num}.drop(page*12).take(12).toList()
                                        }
                                        if(valid()&&BlofyInternetRemote.visible(ctx,item)){
                                            val rows=JSONArray()
                                            for(ep in episodes){
                                                val h=BlofyInternetRemote.handle()
                                                episodeHandles[h]=item to ep
                                                val label=ep.title.replace(Regex("[\\p{Cc}]")," ").trim().take(120)
                                                rows.put(JSONObject().put("handle",h).put("kind","episode")
                                                    .put("title",label.takeIf{it.isNotBlank()&&!it.contains("://")}?:("S"+ep.season+" E"+ep.num))
                                                    .put("season",ep.season).put("episode",ep.num))
                                            }
                                            BlofyCentralConnect.publish(s,cmd.seq,rows)
                                        }
                                    }
                                }
                                "select"->{
                                    val episode=episodeHandles[cmd.value]
                                    if(episode!=null&&valid()&&BlofyInternetRemote.visible(ctx,episode.first)){
                                        BlofyInternetRemote.panel=false
                                        playEpisode(episode.first,episode.second)
                                    }
                                    val item=handles[cmd.value]
                                    if(episode==null&&item!=null&&valid()&&BlofyInternetRemote.visible(ctx,item)){
                                        // The existing onOpen path retains authorization and series detail navigation.
                                        BlofyInternetRemote.panel=false
                                        select(item)
                                    }
                                }
                                "control"->{
                                    when(cmd.value){
                                        "pause"->RemoteHub.player?.playWhenReady=false
                                        "resume"->RemoteHub.player?.playWhenReady=true
                                        "stop"->RemoteHub.blofyInternetStop()
                                        "seek_back","seek_forward"->RemoteHub.player?.let{p->
                                            if(p.isCurrentMediaItemSeekable&&!p.isCurrentMediaItemLive){
                                                val delta=if(cmd.value=="seek_back")-10_000L else 10_000L
                                                val target=(p.currentPosition+delta).coerceAtLeast(0L)
                                                p.seekTo(if(p.duration>0)target.coerceAtMost(p.duration) else target)
                                            }
                                        }
                                        "volume_up","volume_down","mute"->{
                                            val am=ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                                            am?.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                                                when(cmd.value){"volume_up"->AudioManager.ADJUST_RAISE;"volume_down"->AudioManager.ADJUST_LOWER;else->AudioManager.ADJUST_TOGGLE_MUTE},AudioManager.FLAG_SHOW_UI)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                delay(2500)
            }
            BlofyInternetRemote.stop()
        }catch(e:CancellationException){throw e}
        catch(_:Exception){BlofyInternetRemote.stop()}
        finally{
            handles.clear();episodeHandles.clear()
            owned?.let{s->withContext(NonCancellable){withTimeoutOrNull(3500){BlofyCentralConnect.revoke(s)}}}
        }
    }
    LaunchedEffect(profile,db,url,privacy,adultHidden){if(!valid())BlofyInternetRemote.stop()}
    if(BlofyInternetRemote.panel){
        Dialog(onDismissRequest={if(!busy){if(approved)BlofyInternetRemote.panel=false else BlofyInternetRemote.stop()}},
            properties=DialogProperties(usePlatformDefaultWidth=false)){
            Column(Modifier.widthIn(max=580.dp).fillMaxWidth(.9f).heightIn(max=620.dp)
                .background(Surf,RoundedCornerShape(DS.RadiusPanel)).verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("BLOFY CONNECT",color=Color.White,fontSize=DS.TextSection,raw=true)
                session?.let{s->
                    if(!approved){
                        QrImage(s.qr,180.dp)
                        Text(s.code,color=Accent2,fontSize=DS.TextSection,raw=true)
                        Text("blofyplayer.com/connect/v2/",color=Muted,fontSize=DS.TextHint,raw=true)
                        if(pending){
                            ListButton(tr("السماح بالربط","Approve connection"),Modifier.fillMaxWidth(),primary=true,center=true){
                                if(!busy){busy=true;scope.launch{try{
                                    if(!BlofyCentralConnect.approve(s,true))status=tr("تعذرت الموافقة.","Approval failed.")
                                }finally{busy=false}}}
                            }
                        }
                    }
                }
                Text(status,color=Muted,fontSize=DS.TextBody,raw=true)
                if(approved)ListButton(tr("إخفاء النافذة","Hide window"),Modifier.fillMaxWidth(),center=true){BlofyInternetRemote.panel=false}
                ListButton(tr("فصل الجوال","Disconnect"),Modifier.fillMaxWidth(),center=true){if(!busy)BlofyInternetRemote.stop()}
            }
        }
    }
}
