package com.ipvio.stream

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Existing BLOFY gateway contract, independently implemented from the previous
 * client's wire schema. Metadata uses the verified existing first-party service.
 * No keys, provider credentials or playback addresses are sent to metadata/AI.
 */
internal object BlofyCentralServices {
    private const val AI_ORIGIN = "https://api.blofyplayer.com"
    private const val METADATA_ORIGIN = "https://api.blofyplayer.com"
    // Existing first-party services only. AI is explicit and session-scoped;
    // no guest fallback from a paid account and no background prompt generation.
    const val ENABLED = true
    const val AI_ENABLED = true
    private val json = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder().connectTimeout(8,TimeUnit.SECONDS)
        .readTimeout(23,TimeUnit.SECONDS).callTimeout(26,TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
    private val metadataClient=client.newBuilder().connectTimeout(5,TimeUnit.SECONDS)
        .readTimeout(9,TimeUnit.SECONDS).callTimeout(12,TimeUnit.SECONDS).build()
    private val configLock=Mutex()
    private var metadataAllowed=false
    @Volatile private var mazeAllowed=false
    private var configUntil=0L
    private val awardsLock=Mutex()
    private val aiLock=Mutex()
    @Volatile private var rateLimitUntil=0L
    @Volatile private var metadataRetryUntil=0L
    data class Award(val name:String,val category:String?,val year:Int?,val won:Boolean)
    data class Translation(val title:String,val overview:String)
    private data class AwardEntry(val rows:List<Award>,val expires:Long)
    private val awardsCache=object:LinkedHashMap<String,AwardEntry>(16,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,AwardEntry>?)=size>64
    }
    private fun text(o:JSONObject,key:String,max:Int)=o.optString(key).trim().take(max).takeIf{it.isNotBlank()&&it!="null"}
    private fun validBearer(token:String?)=token?.matches(Regex("v1\\.[0-9a-f-]{36}\\.[A-Za-z0-9_-]{43}"))==true
    // Fail closed when the public configuration cannot confirm both existing licensed sources.
    private suspend fun metadataReady():Boolean=withContext(Dispatchers.IO) {
        configLock.withLock {
            val now=SystemClock.elapsedRealtime()
            if(now<configUntil)return@withLock metadataAllowed
            metadataAllowed=false
            mazeAllowed=false
            try {
                val req=Request.Builder().url(METADATA_ORIGIN+"/api/metadata/v1/config")
                    .header("Accept","application/json").header("Cache-Control","no-store").get().build()
                httpConfig(req)?.let { o ->
                    val p=o.optJSONObject("providers")
                    metadataAllowed=o.optBoolean("enabled") && p?.optBoolean("tmdb")==true && p?.optBoolean("imdb")==true
                    mazeAllowed=metadataAllowed && p?.optBoolean("tvmaze")==true
                }
            } catch(e:CancellationException){throw e}catch(_:Exception){}
            configUntil=SystemClock.elapsedRealtime()+if(metadataAllowed)45_000L else 15_000L
            metadataAllowed
        }
    }
    // Cancel the actual socket call when a viewer leaves the screen. No blocking
    // read survives a cancelled detail/season request or holds a metadata lock.
    private suspend fun readJson(http:OkHttpClient,req:Request,limit:Long,onStatus:(Response)->Unit={}):JSONObject? =
        suspendCancellableCoroutine { continuation ->
            val call=http.newCall(req)
            continuation.invokeOnCancellation{call.cancel()}
            call.enqueue(object:Callback{
                override fun onFailure(call:Call,e:IOException){
                    if(continuation.isActive)continuation.resumeWith(Result.success(null))
                }
                override fun onResponse(call:Call,response:Response){
                    val value=try{
                        response.use{r->
                            onStatus(r)
                            if(!continuation.isActive||!r.isSuccessful)return@use null
                            val src=r.body?.source()?:return@use null
                            if(src.request(limit+1))return@use null
                            JSONObject(src.readUtf8())
                        }
                    }catch(_:Exception){null}
                    if(continuation.isActive)continuation.resumeWith(Result.success(value))
                }
            })
        }
    private suspend fun httpConfig(req:Request):JSONObject?=readJson(metadataClient,req,16_384L)
    private suspend fun post(path:String,body:JSONObject,token:String?=null,pauseInspection:Boolean=false):JSONObject? = withContext(Dispatchers.IO) {
        val isMetadata=path=="/api/metadata/v1/resolve"
        if(isMetadata) {
            if(!ENABLED||(AppNav.playing&&!pauseInspection)||PlaylistStore.loading||SystemClock.elapsedRealtime()<metadataRetryUntil||!metadataReady()||token!=null)return@withContext null
        }else{
            if(!AI_ENABLED||AppNav.playing||PlaylistStore.loading)return@withContext null
            val guest=path in setOf("/api/ai/v1/guest/search/interpret","/api/ai/v1/guest/translate")
            val paid=path in setOf("/api/ai/v1/search/interpret","/api/ai/v1/translate")
            if((guest&&token!=null)||(paid&&!validBearer(token))||(!guest&&!paid))return@withContext null
        }
        if(token!=null&&!validBearer(token))return@withContext null
        try {
            val request=Request.Builder().url((if(isMetadata)METADATA_ORIGIN else AI_ORIGIN)+path)
                .header("Accept","application/json").header("Cache-Control","no-store")
                .apply{if(token!=null)header("Authorization","Bearer "+token)}
                .post(body.toString().toRequestBody(json)).build()
            val fetch:suspend ()->JSONObject?={
                readJson(if(isMetadata)metadataClient else client,request,262_144L){r->
                if(r.code==429 && isMetadata) {
                    metadataRetryUntil=SystemClock.elapsedRealtime()+(r.header("Retry-After")?.toLongOrNull()?:60).coerceIn(5,900)*1000
                }
                if(r.code==429 && path.startsWith("/api/ai/")) {
                    rateLimitUntil=SystemClock.elapsedRealtime()+(r.header("Retry-After")?.toLongOrNull()?:60).coerceIn(5,900)*1000
                }
                }
            }
            if(isMetadata) metadataSlots.withPermit {
                if((AppNav.playing&&!pauseInspection)||PlaylistStore.loading||SystemClock.elapsedRealtime()<metadataRetryUntil)null
                else fetch()
            } else fetch()
        }catch(e:CancellationException){throw e}catch(_:Exception){null}
    }
    suspend fun awards(meta:Meta):List<Award> {
        if(!ENABLED||!meta.checked||meta.tmdbId<=0)return emptyList()
        val kind=if(meta.isTv)"series" else "movie"
        val key=kind+":"+meta.tmdbId
        return awardsLock.withLock {
            awardsCache[key]?.takeIf{it.expires>SystemClock.elapsedRealtime()}?.let{return@withLock it.rows}
            val root=post("/api/metadata/v1/resolve",JSONObject().put("action","awards").put("kind",kind).put("tmdbId",meta.tmdbId).put("source","imdb"))?:return@withLock emptyList()
            if(root.optString("status")!="ready"||root.optString("source")!="imdb")return@withLock emptyList()
            val data=root.optJSONObject("data")?:return@withLock emptyList()
            if(data.optString("kind")!=kind||data.optInt("tmdbId")!=meta.tmdbId)return@withLock emptyList()
            val rows=data.optJSONArray("awards")?:return@withLock emptyList()
            val results=(0 until minOf(rows.length(),40)).mapNotNull{
                val row=rows.optJSONObject(it)?:return@mapNotNull null
                val name=text(row,"name",160)?:return@mapNotNull null
                val won=row.opt("won") as? Boolean?:return@mapNotNull null
                Award(name,text(row,"category",120),row.optInt("year").takeIf{it in 1888..2100},won)
            }.distinct()
            awardsCache[key]=AwardEntry(results,SystemClock.elapsedRealtime()+300_000)
            results
        }
    }
    /** Detail-only enrichment, independently adapted to IPVIO's Item/Meta types.
     * The gateway never receives provider IDs, playback URLs or credentials.
     * The native cache remains untouched; licensed response fields are transient. */
    data class PosterScores(val imdb:Double?,val tmdb:Double?,val artwork:List<String> = emptyList())
    private data class PosterIdentity(val kind:String,val name:String,val year:Int?,val tmdbId:Int?,val imdbId:String?,val locale:String){
        fun body()=JSONObject().put("kind",kind).put("title",name).put("year",year)
            .put("locale",locale).put("tmdbId",tmdbId).put("imdbId",imdbId)
    }
    private data class PosterEntry(val value:PosterScores?,val until:Long)
    private val posterLock=Any()
    private val posterUpdates=kotlinx.coroutines.flow.MutableStateFlow(0L)
    private fun posterChanged(){posterUpdates.value=posterUpdates.value+1L}
    private val posterCache=object:LinkedHashMap<PosterIdentity,PosterEntry>(128,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<PosterIdentity,PosterEntry>?)=size>2048
    }
    private val posterPending=LinkedHashMap<PosterIdentity,kotlinx.coroutines.CompletableDeferred<PosterScores?>>()
    private val posterScope=kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob()+Dispatchers.IO)
    private var workerRunning=false
    private val metadataSlots=kotlinx.coroutines.sync.Semaphore(2)
    fun trimTransientArtwork(){synchronized(posterLock){posterCache.clear();posterChanged()}}

    /** Visible cards only: coalesce into cache-only server batches, at most 12
     * identities per request and one request at a time. No bulk provider refresh. */
    private fun posterIdentity(item:Item,m:Meta?):PosterIdentity? {
        if(!ENABLED||item.kind==Kind.LIVE||CatPlaceholder.isPlaceholder(item)||DemoMode.active)return null
        val name=BlofyCinemaTitle.clean(item.title).trim().take(200)
        val known=m?.takeIf{it.checked&&it.isTv==(item.kind==Kind.SERIES)}
        val tmdb=known?.tmdbId?.takeIf{it>0}?:item.tmdb.takeIf{it>0}
        val imdb=known?.imdbId?.takeIf{it.matches(Regex("tt[0-9]{7,12}"))}
        val year=item.year?:known?.year?.take(4)?.toIntOrNull()
        if(name.isBlank()||name.contains("://")||(year!=null&&year !in 1888..2100)||
            (year==null&&tmdb==null&&imdb==null))return null
        return PosterIdentity(if(item.kind==Kind.SERIES)"series" else "movie",name,year,
            tmdb,imdb,if(Lang.code()=="ar")"ar" else "en")
    }
    fun cachedPosterScores(item:Item,m:Meta?):PosterScores? {
        val identity=posterIdentity(item,m)?:return null
        return synchronized(posterLock){posterCache[identity]?.takeIf{it.until>SystemClock.elapsedRealtime()}?.value}
    }
    fun observePosterScores(item:Item,m:Meta?)=posterUpdates.map{cachedPosterScores(item,m)}.distinctUntilChanged()
    suspend fun posterScores(item:Item,m:Meta?):PosterScores? {
        val identity=posterIdentity(item,m)?:return null
        val deferred=synchronized(posterLock){
            posterCache[identity]?.takeIf{it.until>SystemClock.elapsedRealtime()}?.let{return it.value}
            posterPending[identity]?:run{
                if(Mem.heapTight(.72)||AppNav.playing||PlaylistStore.loading||posterPending.size>=48)return null
                kotlinx.coroutines.CompletableDeferred<PosterScores?>().also{
                    posterPending[identity]=it
                    if(!workerRunning){
                        workerRunning=true
                        posterScope.launch{try{drainPosters()}catch(e:CancellationException){throw e}catch(_:Exception){
                            synchronized(posterLock){posterPending.values.forEach{it.complete(null)};posterPending.clear();workerRunning=false}
                        }}
                    }
                }
            }
        }
        return kotlinx.coroutines.withTimeoutOrNull(18_000L){deferred.await()}
    }
    private suspend fun drainPosters(){
        while(true){
            kotlinx.coroutines.delay(120)
            val batch=synchronized(posterLock){
                if(posterPending.isEmpty()){
                    workerRunning=false
                    return
                }
                posterPending.entries.take(if(DevicePerf.reduceVisuals)6 else 12).map{it.key to it.value}
            }
            val hits=HashMap<PosterIdentity,PosterEntry>()
            try{
                val body=JSONObject().put("action","poster_batch").put("items",org.json.JSONArray().apply{
                    batch.forEach{put(it.first.body())}
                })
                val root=if(Mem.heapTight(.75)||AppNav.playing||PlaylistStore.loading)null else post("/api/metadata/v1/resolve",body)
                val arr=root?.takeIf{it.optString("status")=="ready"}?.optJSONArray("items")
                if(arr!=null&&arr.length()==batch.size&&batch.indices.all{arr.optJSONObject(it)?.optInt("index",-1)==it}){
                    batch.indices.forEach{i->
                        val row=arr.getJSONObject(i)
                        val ttl=row.optLong("ttlMs",0).coerceIn(0L,86_400_000L)
                        fun rating(key:String)=row.optDouble(key).takeIf{it.isFinite()&&it>0&&it<=10}
                        if(row.optString("status")=="hit"&&ttl>0){
                            val images=row.optJSONArray("artwork")
                            val artwork=(0 until minOf(images?.length()?:0,2)).mapNotNull{n->
                                images?.optString(n)?.takeIf{it.length<=300&&it.matches(Regex("https://image\\.tmdb\\.org/t/p/[A-Za-z0-9_]+/[A-Za-z0-9_.-]+"))}
                            }.distinct()
                            val value=PosterScores(rating("imdb"),rating("tmdb"),artwork)
                            if(value.imdb!=null||value.tmdb!=null||artwork.isNotEmpty()){
                                val lifetime=if(artwork.isEmpty())ttl else ttl.coerceAtMost(300_000L)
                                hits[batch[i].first]=PosterEntry(value,SystemClock.elapsedRealtime()+lifetime)
                            }
                        }
                    }
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){}
            synchronized(posterLock){
                val now=SystemClock.elapsedRealtime()
                batch.forEach{(key,reply)->
                    val entry=hits[key]?:posterCache[key]?.takeIf{it.value!=null&&it.until>now}?:PosterEntry(null,now+12_000L)
                    posterCache[key]=entry
                    posterPending.remove(key)
                    reply.complete(entry.value)
                }
                posterChanged()
            }
        }
    }

    data class Detail(val meta:Meta,val imdbVotes:Long?,val tmdbVotes:Long?,val facts:BlofyProductionFacts.Facts,val series:SeriesFacts? = null,val credits:Credits? = null,val recommendedIds:List<Int> = emptyList())
    private val detailLocks=Array(8){Mutex()}
    private val detailCacheGuard=Any()
    private val detailCache=object:LinkedHashMap<String,Pair<Long,Detail>>(16,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Pair<Long,Detail>>?)=size>64
    }
    private fun score(o:JSONObject?)=o?.optDouble("rating")?.takeIf{it.isFinite()&&it>0&&it<=10}
    private fun votes(o:JSONObject?)=o?.optLong("votes")?.takeIf{it>0}
    private fun detailKey(item:Item,native:Meta?):String {
        val tv=item.kind==Kind.SERIES
        val known=native?.takeIf{it.checked&&it.isTv==tv&&it.tmdbId>0}
        return listOf(if(tv)"series" else "movie",BlofyCinemaTitle.clean(item.title).trim().take(200),
            item.year?:native?.year?.take(4)?.toIntOrNull(),known?.tmdbId?:item.tmdb.takeIf{it>0},
            known?.imdbId?.takeIf{it.matches(Regex("tt[0-9]{7,12}"))},if(Lang.code()=="ar")"ar" else "en").joinToString("|")
    }
    fun cachedDetail(item:Item,native:Meta?):Detail?=synchronized(detailCacheGuard){
        detailCache[detailKey(item,native)]?.takeIf{it.first>SystemClock.elapsedRealtime()}?.second
    }
    suspend fun detail(item:Item, native:Meta?,pauseInspection:Boolean=false):Detail? {
        if(!ENABLED||item.kind==Kind.LIVE||CatPlaceholder.isPlaceholder(item))return null
        val tv=item.kind==Kind.SERIES
        val name=BlofyCinemaTitle.clean(item.title).trim().take(200)
        val year=item.year?:native?.year?.take(4)?.toIntOrNull()
        val known=native?.takeIf{it.checked&&it.isTv==tv&&it.tmdbId>0}
        val trustedId=known?.tmdbId?:item.tmdb.takeIf{it>0}
        if(name.isBlank()||(year!=null&&year !in 1888..2100)||(year==null&&trustedId==null)||name.contains("://"))return null
        val knownImdb=known?.imdbId?.takeIf{it.matches(Regex("tt[0-9]{7,12}"))}
        val kind=if(tv)"series" else "movie"
        val locale=if(Lang.code()=="ar")"ar" else "en"
        val key=detailKey(item,native)
        return detailLocks[(key.hashCode() and Int.MAX_VALUE)%detailLocks.size].withLock {
            cachedDetail(item,native)?.let{return@withLock it}
            val body=JSONObject().put("kind",kind).put("title",name).put("year",year).put("locale",locale)
            trustedId?.let{body.put("tmdbId",it)}
            knownImdb?.let{body.put("imdbId",it)}
            val root=post("/api/metadata/v1/resolve",body,pauseInspection=pauseInspection)?:return@withLock null
            if(root.optString("status")!="matched")return@withLock null
            val results=root.optJSONObject("results")?:return@withLock null
            val t=results.optJSONObject("tmdb")?.takeIf{it.optInt("confidence")>=95}?.optJSONObject("metadata")?:return@withLock null
            val id=t.optInt("id").takeIf{it>0}?:return@withLock null
            if(trustedId!=null&&trustedId!=id)return@withLock null
            val release=text(t,"releaseDate",20)?.take(4)?.toIntOrNull()
            // Without an already verified native match, require exact year and gateway confidence.
            if(year!=null&&known==null&&release!=year)return@withLock null
            if(year==null&&trustedId!=id)return@withLock null
            val imdb=results.optJSONObject("imdb")?.takeIf{it.optInt("confidence")>=95}?.optJSONObject("metadata")
            fun names(o:JSONObject,k:String):List<String>{
                val a=o.optJSONArray(k)?:return emptyList()
                return (0 until minOf(a.length(),24)).mapNotNull{n->
                    when(val v=a.opt(n)){
                        is String -> v.trim().take(120).takeIf{it.isNotBlank()}
                        is JSONObject -> text(v,"name",120)
                        else -> null
                    }
                }.distinct()
            }
            fun brands(key:String):List<BlofyProductionFacts.Brand>{
                val rows=t.optJSONArray(key)?:return emptyList()
                return (0 until minOf(rows.length(),24)).mapNotNull{ i->
                    when(val row=rows.opt(i)){
                        is JSONObject -> text(row,"name",120)?.let{BlofyProductionFacts.Brand(it,tmdbImage(row,"logoUrl"))}
                        is String -> row.trim().take(120).takeIf{it.isNotBlank()}?.let{BlofyProductionFacts.Brand(it)}
                        else -> null
                    }
                }.distinctBy{it.name.lowercase(java.util.Locale.ROOT)}
            }
            fun people(key:String,roleKey:String):List<Person> {
                val arr=t.optJSONArray(key)?:return emptyList()
                return (0 until minOf(arr.length(),32)).mapNotNull{ index->
                    val p=arr.optJSONObject(index)?:return@mapNotNull null
                    val pid=p.optInt("id").takeIf{it>0}?:return@mapNotNull null
                    val label=text(p,"name",120)?:return@mapNotNull null
                    val role=text(p,roleKey,120)
                    if(key=="crew"&&role !in setOf("Director","Writer","Screenplay","Creator","Created By","Series Creator","Story","Executive Producer","Producer","Co-Producer","Novel","Original Story","Teleplay","Screenstory"))return@mapNotNull null
                    Person(pid,label,role,tmdbImage(p,"profileUrl"))
                }.distinctBy{it.id}
            }
            val cast=people("cast","character")
            val crew=people("crew","job")
            val credits=if(cast.isEmpty()&&crew.isEmpty())null else Credits(cast,crew,emptyList())
            fun trailer(o:JSONObject?):String? {
                if(o==null)return null
                val direct=text(o,"officialTrailerKey",32)
                if(direct?.matches(Regex("[A-Za-z0-9_-]{11}"))==true)return direct
                val u=runCatching{java.net.URI(text(o,"trailerUrl",500)?:return null)}.getOrNull()?:return null
                if(u.scheme!="https"||u.userInfo!=null||u.port!=-1)return null
                val k=when(u.host){
                    "www.youtube.com","youtube.com" -> if(u.path=="/watch")u.rawQuery?.split('&')?.firstOrNull{it.startsWith("v=")}?.substring(2) else null
                    "youtu.be" -> u.path.trim('/')
                    else -> null
                }
                return k?.takeIf{TrailerLogic.validKey(it)}
            }
            val ids=t.optJSONArray("recommendedTmdbIds")
            val recommendations=(0 until minOf(ids?.length()?:0,40)).mapNotNull{
                ids?.optInt(it)?.takeIf{v->v>0&&v!=id}
            }.distinct()
            val base=known?:Meta(id,tv,null,null,null,null,(release?:year)?.toString(),checked=true)
            val result=Detail(base.copy(
                poster=tmdbImage(t,"posterUrl")?:base.poster,
                blofyTitleLogo=tmdbImage(t,"logoUrl"),
                backdrop=tmdbImage(t,"backdropUrl")?:base.backdrop,
                overview=text(t,"overview",5500)?:base.overview,
                year=(release?:year)?.toString()?:base.year,
                rating=score(t)?:base.rating,
                imdbRating=score(imdb)?.toString()?:base.imdbRating,
                rtRating=null,
                votes=votes(t)?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()?:base.votes,
                runtime=t.optInt("runtimeMinutes").takeIf{it in 2..2000}?:base.runtime?.takeIf{it>1},
                genres=names(t,"genres").ifEmpty{base.genres},
                age=null,
                trailerKey=trailer(t)?:trailer(imdb)?:base.trailerKey,
                imdbId=knownImdb?:text(t,"imdbId",16)?.takeIf{it.matches(Regex("tt[0-9]{7,12}"))}
            ),votes(imdb),votes(t),BlofyProductionFacts.Facts(
                t.optLong("budgetUsd").takeIf{it>0},t.optLong("revenueUsd").takeIf{it>0},
                names(t,"studios"),names(t,"countries"),if(tv)null else t.optInt("collectionId").takeIf{it>0},
                companyBrands=brands("studios"),networkBrands=if(tv)brands("networkLogos") else emptyList()),
                if(tv) SeriesFacts(text(t,"status",80),
                    text(t,"releaseDate",10)?.takeIf{it.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))},
                    text(t,"lastAirDate",10)?.takeIf{it.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")) && text(t,"status",80) in setOf("Ended","Canceled","Cancelled")},
                    t.optInt("runtimeMinutes").takeIf{it in 1..600}) else null,credits,recommendations)
            synchronized(detailCacheGuard){
                val hit=(SystemClock.elapsedRealtime()+45_000L) to result
                detailCache[key]=hit
                detailCache[detailKey(item,result.meta)]=hit
            }
            posterIdentity(item,native)?.let{identity->
                synchronized(posterLock){
                    val old=posterCache[identity]?.takeIf{it.until>SystemClock.elapsedRealtime()}?.value
                    val scores=PosterScores(score(imdb)?:old?.imdb,score(t)?:old?.tmdb,listOfNotNull(result.meta.poster).ifEmpty{old?.artwork.orEmpty()})
                    if(scores.imdb!=null||scores.tmdb!=null||scores.artwork.isNotEmpty()){
                        posterCache[identity]=PosterEntry(scores,SystemClock.elapsedRealtime()+45_000L)
                        posterChanged()
                    }
                }
            }
            result
        }
    }

    // Independent requests may use the existing two-slot metadata budget.
    // A bounded striped lock still coalesces repeated opens of one identity.
    private val personLocks=Array(8){Mutex()}
    private val personCacheGuard=Any()
    private val personRetry=object:LinkedHashMap<Int,Long>(16,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Int,Long>?)=size>64
    }
    private val persons=object:LinkedHashMap<Pair<Int,String>,Pair<Long,PersonInfo>>(16,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Pair<Int,String>,Pair<Long,PersonInfo>>?)=size>64
    }
    suspend fun person(id:Int):PersonInfo? {
        if(!ENABLED||id<=0||DemoMode.active)return null
        val locale=if(Lang.code()=="ar")"ar" else "en"
        val key=id to locale
        return personLocks[(id and Int.MAX_VALUE)%personLocks.size].withLock{
            synchronized(personCacheGuard){
                persons[key]?.takeIf{it.first>SystemClock.elapsedRealtime()}?.let{return@withLock it.second}
                if((personRetry[id]?:0L)>SystemClock.elapsedRealtime())return@withLock null
            }
            if(AppNav.playing||PlaylistStore.loading)return@withLock null
            val root=post("/api/metadata/v1/resolve",JSONObject().put("action","person").put("tmdbId",id))
            if(root==null||root.optString("status")!="ready"){
                synchronized(personCacheGuard){personRetry[id]=SystemClock.elapsedRealtime()+5000L}
                return@withLock null
            }
            if(root.optString("status")!="ready"||root.optString("source")!="tmdb")return@withLock null
            val d=root.optJSONObject("data")?.takeIf{it.optInt("id")==id}?:return@withLock null
            val name=text(d,"name",120)?:return@withLock null
            // Optional verified server filmography. Old gateways still return
            // the profile alone; never infer credits from names or artwork.
            val films=d.optJSONArray("titles")
            val titles=(0 until minOf(films?.length()?:0,240)).mapNotNull{n->
                val row=films?.optJSONObject(n)?:return@mapNotNull null
                val mid=row.optInt("tmdbId").takeIf{it>0}?:return@mapNotNull null
                val tv=when(row.optString("kind")){"series"->true;"movie"->false;else->return@mapNotNull null}
                val title=text(row,"title",200)?:return@mapNotNull null
                val year=row.optInt("year").takeIf{it in 1888..2100}?.toString()
                Ref(mid,tv,title,text(row,"originalTitle",200),year,tmdbImage(row,"posterUrl"))
            }.distinctBy{it.isTv to it.tmdbId}
            PersonInfo(id,name,text(d,"biography",5000),tmdbImage(d,"profileUrl"),
                text(d,"birthday",20),text(d,"placeOfBirth",200),text(d,"department",80),titles).let{
                synchronized(personCacheGuard){
                    personRetry.remove(id)
                    // A biography-only reply is not a successful credits cache.
                    val previous=persons[key]?.second
                    val merged=if(previous!=null&&previous.titles.isNotEmpty())it.copy(titles=(it.titles+previous.titles).distinctBy{r->r.isTv to r.tmdbId}.take(240)) else it
                    persons[key]=(SystemClock.elapsedRealtime()+if(titles.isEmpty())10_000L else 300_000L) to merged
                    merged
                }
            }
        }
    }

    data class SeriesFacts(val status:String?,val premiered:String?,val ended:String?,val runtime:Int?)

    data class Season(val number:Int,val poster:String?,val name:String?,val episodes:Map<Int,EpMeta>)
    private val seasonLocks=Array(8){Mutex()}
    private val seasonCacheGuard=Any()
    private val seasonRetry=object:LinkedHashMap<Triple<Int,Int,String>,Long>(16,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Triple<Int,Int,String>,Long>?)=size>48
    }
    private val seasons=object:LinkedHashMap<Triple<Int,Int,String>,Pair<Long,Season>>(16,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Triple<Int,Int,String>,Pair<Long,Season>>?)=size>24
    }
    private fun tmdbImage(o:JSONObject,key:String):String? {
        val url=text(o,key,500)?:return null
        val u=runCatching { java.net.URI(url) }.getOrNull()?:return null
        return url.takeIf { u.scheme=="https" && u.host=="image.tmdb.org" && u.userInfo==null &&
            u.port==-1 && u.path.startsWith("/t/p/") && u.query==null && u.fragment==null }
    }
    suspend fun season(id:Int,number:Int,pauseInspection:Boolean=false):Season? {
        if(!ENABLED||id<=0||number !in 0..500)return null
        val locale=if(Lang.code()=="ar")"ar" else "en"
        val key=Triple(id,number,locale)
        return seasonLocks[(key.hashCode() and Int.MAX_VALUE)%seasonLocks.size].withLock {
            synchronized(seasonCacheGuard){
                seasons[key]?.takeIf{it.first>SystemClock.elapsedRealtime()}?.let{return@withLock it.second}
                if((seasonRetry[key]?:0L)>SystemClock.elapsedRealtime())return@withLock null
            }
            if((AppNav.playing&&!pauseInspection)||PlaylistStore.loading)return@withLock null
            val root=post("/api/metadata/v1/resolve",JSONObject().put("action","season").put("tmdbId",id).put("season",number),pauseInspection=pauseInspection)
            if(root==null||root.optString("status")!="ready"){
                synchronized(seasonCacheGuard){seasonRetry[key]=SystemClock.elapsedRealtime()+5000L}
                return@withLock null
            }
            if(root.optString("status")!="ready"||root.optString("source")!="tmdb")return@withLock null
            val d=root.optJSONObject("data")?.takeIf{it.optInt("tmdbId")==id&&it.optInt("season",-1)==number}?:return@withLock null
            val rows=d.optJSONArray("episodes")
            val episodes=(0 until minOf(rows?.length()?:0,200)).mapNotNull { index ->
                val e=rows?.optJSONObject(index)?:return@mapNotNull null
                val n=e.optInt("episode").takeIf{it>0}?:return@mapNotNull null
                n to EpMeta(n,text(e,"title",200),text(e,"overview",700),tmdbImage(e,"stillUrl"),
                    e.optDouble("rating").takeIf{it.isFinite()&&it>0.0&&it<=10.0},null,
                    e.optInt("runtimeMinutes").takeIf{it in 1..2000},text(e,"airDate",20))
            }.toMap()
            Season(number,tmdbImage(d,"posterUrl"),text(d,"name",120),episodes).also{
                synchronized(seasonCacheGuard){
                    if(episodes.isNotEmpty()){
                        seasonRetry.remove(key)
                        seasons[key]=(SystemClock.elapsedRealtime()+45_000L) to it
                    }else seasonRetry[key]=SystemClock.elapsedRealtime()+5000L
                }
            }
        }
    }

    // TVmaze is independently attributed. Never use its rating as TMDB or IMDb.
    data class MazeEpisode(val number:Int,val rating:Double?,val name:String?,val still:String?,val runtime:Int?,val air:String?)
    data class MazeSeason(val sourceUrl:String,val episodes:Map<Int,MazeEpisode>,val status:String?,val language:String?,val network:String?)
    private val mazeLock=Mutex()
    private val mazeMisses=object:LinkedHashMap<Pair<String,Int>,Long>(16,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Pair<String,Int>,Long>?)=size>64
    }
    private val mazeCache=object:LinkedHashMap<Pair<String,Int>,Pair<Long,MazeSeason>>(16,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Pair<String,Int>,Pair<Long,MazeSeason>>?)=size>32
    }
    private fun mazeUrl(o:JSONObject,key:String,host:String,prefix:String):String?{
        val v=text(o,key,500)?:return null
        val u=runCatching{java.net.URI(v)}.getOrNull()?:return null
        return v.takeIf{u.scheme=="https"&&u.host==host&&u.userInfo==null&&u.port==-1&&u.path.startsWith(prefix)&&u.query==null&&u.fragment==null}
    }
    suspend fun mazeSeason(imdb:String?,number:Int,pauseInspection:Boolean=false):MazeSeason?{
        if(imdb==null||!imdb.matches(Regex("tt[0-9]{7,12}"))||number !in 1..500)return null
        if(!ENABLED||PlaylistStore.loading||(AppNav.playing&&!pauseInspection)||Mem.heapTight(.75))return null
        // Do not probe an undeployed action on every series. Existing IMDb/TMDB are unaffected.
        if(!metadataReady()||!mazeAllowed)return null
        return mazeLock.withLock{
            val key=imdb to number
            mazeCache[key]?.takeIf{it.first>SystemClock.elapsedRealtime()}?.let{return@withLock it.second}
            if((mazeMisses[key]?:0L)>SystemClock.elapsedRealtime())return@withLock null
            mazeMisses[key]=SystemClock.elapsedRealtime()+120_000L
            val root=post("/api/metadata/v1/resolve",JSONObject().put("action","tvmazeSeason").put("imdbId",imdb).put("season",number),pauseInspection=pauseInspection)?:return@withLock null
            if(root.optString("status")!="ready"||root.optString("source")!="tvmaze")return@withLock null
            val d=root.optJSONObject("data")?.takeIf{it.optString("imdbId")==imdb&&it.optInt("season")==number}?:return@withLock null
            val id=d.optInt("tvmazeId").takeIf{it>0}?:return@withLock null
            val at=d.optJSONObject("attribution")?.takeIf{it.optString("name")=="TVmaze"&&it.optString("license")=="CC BY-SA 4.0"}?:return@withLock null
            val source=mazeUrl(at,"url","www.tvmaze.com","/shows/$id/")?:return@withLock null
            val rows=d.optJSONArray("episodes")?:return@withLock null
            val list=(0 until minOf(rows.length(),500)).mapNotNull{i->
                val e=rows.optJSONObject(i)?:return@mapNotNull null
                val n=e.optInt("episode").takeIf{it>0}?:return@mapNotNull null
                MazeEpisode(n,e.optDouble("rating").takeIf{it.isFinite()&&it>0&&it<=10},text(e,"title",200),
                    mazeUrl(e,"stillUrl","static.tvmaze.com","/uploads/images/"),
                    e.optInt("runtimeMinutes").takeIf{it in 1..2000},text(e,"airDate",10))
            }.groupBy{it.number}.filterValues{it.size==1}.mapValues{it.value.single()}
            MazeSeason(source,list,text(d,"status",80),text(d,"language",80),text(d,"network",120)).also{
                mazeMisses.remove(key)
                mazeCache[key]=(SystemClock.elapsedRealtime()+3_600_000L) to it
            }
        }
    }
    fun mergeMaze(base:EpMeta?,extra:MazeEpisode?,source:String?):EpMeta?{
        if(extra==null||source==null)return base
        if(base!=null&&base.num!=extra.number)return base
        val m=base?:EpMeta(extra.number,null,null,null,null,null,null,null)
        return m.copy(name=m.name?.takeIf{it.isNotBlank()}?:extra.name,still=m.still?.takeIf{it.isNotBlank()}?:extra.still,
            runtime=m.runtime?:extra.runtime,air=m.air?:extra.air,blofyMazeRating=extra.rating,blofyMazeSource=source,
            blofyMazeStill=extra.still)
    }

    data class Collection(val name: String?, val parts: List<Ref>)
    private val collectionLock=Mutex()
    private val collections=object:LinkedHashMap<Int,Pair<Long,Collection>>(16,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Int,Pair<Long,Collection>>?)=size>32
    }
    suspend fun collection(id:Int):Collection? {
        if(!ENABLED || id<=0)return null
        return collectionLock.withLock {
            collections[id]?.takeIf{it.first>SystemClock.elapsedRealtime()}?.let{return@withLock it.second}
            val root=post("/api/metadata/v1/resolve",JSONObject().put("action","collection").put("tmdbId",id))?:return@withLock null
            if(root.optString("status")!="ready"||root.optString("source")!="tmdb")return@withLock null
            val data=root.optJSONObject("data")?.takeIf{it.optInt("id")==id}?:return@withLock null
            val rows=data.optJSONArray("parts")?:return@withLock null
            val parts=(0 until minOf(rows.length(),60)).mapNotNull { index ->
                val p=rows.optJSONObject(index)?:return@mapNotNull null
                val partId=p.optInt("id").takeIf{it>0}?:return@mapNotNull null
                val name=text(p,"title",200)?:return@mapNotNull null
                val year=p.optInt("year").takeIf{it in 1888..2100}
                // Missing release dates do not invalidate a verified collection ID.
                Ref(partId,false,name,text(p,"originalTitle",200),year?.toString(),null)
            }.distinctBy{it.tmdbId}.sortedBy{it.year?:"9999"}
            Collection(text(data,"name",160),parts).also { collections[id]=(SystemClock.elapsedRealtime()+if(parts.size<2)10_000L else 300_000L) to it }
        }
    }
    /** Guest path only for external M3U/Xtream sessions; paid path requires a genuine activation bearer. */
    suspend fun ask(question:String,language:String,token:String?,external:Boolean):BlofyNativeBridge.Answer? {
        val q=question.trim().take(160)
        if(!AI_ENABLED||q.length<3||AppNav.playing||PlaylistStore.loading||(!external&&!validBearer(token)))return null
        return aiLock.withLock{
            if(SystemClock.elapsedRealtime()<rateLimitUntil)return@withLock null
            val path=if(external)"/api/ai/v1/guest/search/interpret" else "/api/ai/v1/search/interpret"
            val root=post(path,JSONObject().put("text",q).put("locale",if(language=="en")"en" else "ar"),if(external)null else token)?:return@withLock null
            if(!root.optBoolean("ok"))return@withLock null
            val arr=root.optJSONArray("suggestedTitles")
            val titles=if(arr==null)emptyList() else (0 until minOf(arr.length(),24)).mapNotNull{
                arr.optString(it).trim().takeIf{s->s.length in 3..105}
            }.distinct()
            BlofyNativeBridge.Answer(text(root,"reply",240).orEmpty(),titles)
        }
    }
    /** Explicit action only; never translate a whole catalogue or overwrite the source on error. */
    suspend fun translate(title:String,overview:String,token:String?,external:Boolean):Translation? {
        if(!AI_ENABLED||AppNav.playing||PlaylistStore.loading||(!external&&!validBearer(token)))return null
        val t=title.trim().take(250);val d=overview.trim().take(3500)
        if(t.isBlank()&&d.isBlank())return null
        return aiLock.withLock{
            if(SystemClock.elapsedRealtime()<rateLimitUntil)return@withLock null
            val path=if(external)"/api/ai/v1/guest/translate" else "/api/ai/v1/translate"
            val root=post(path,JSONObject().put("title",t).put("overview",d).put("locale","ar"),if(external)null else token)?:return@withLock null
            if(!root.optBoolean("ok"))return@withLock null
            val nt=text(root,"translatedTitle",250).orEmpty();val nd=text(root,"translatedOverview",5500).orEmpty()
            if(t.isNotBlank()&&nt.isBlank()||d.isNotBlank()&&nd.isBlank())null else Translation(nt,nd)
        }
    }
}
