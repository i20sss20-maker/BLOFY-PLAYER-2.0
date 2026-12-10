package com.ipvio.stream

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Existing BLOFY gateway contract, independently implemented from the previous
 * client's wire schema. Preview deliberately does not enable the connection.
 * No keys, provider credentials or playback addresses are sent to metadata/AI.
 */
internal object BlofyCentralServices {
    private const val ORIGIN = "https://blofyplayer.com"
    // Production integration must enable only after session/catalog migration and owner approval.
    const val ENABLED = false
    private val json = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder().connectTimeout(8,TimeUnit.SECONDS)
        .readTimeout(23,TimeUnit.SECONDS).callTimeout(26,TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
    private val awardsLock=Mutex()
    private val aiLock=Mutex()
    private var rateLimitUntil=0L
    data class Award(val name:String,val category:String?,val year:Int?,val won:Boolean)
    data class Translation(val title:String,val overview:String)
    private data class AwardEntry(val rows:List<Award>,val expires:Long)
    private val awardsCache=object:LinkedHashMap<String,AwardEntry>(16,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,AwardEntry>?)=size>64
    }
    private fun text(o:JSONObject,key:String,max:Int)=o.optString(key).trim().take(max).takeIf{it.isNotBlank()&&it!="null"}
    private fun validBearer(token:String?)=token?.matches(Regex("v1\\.[0-9a-f-]{36}\\.[A-Za-z0-9_-]{43}"))==true
    private suspend fun post(path:String,body:JSONObject,token:String?=null):JSONObject? = withContext(Dispatchers.IO) {
        if(!ENABLED) return@withContext null
        if(token!=null&&!validBearer(token))return@withContext null
        try {
            val request=Request.Builder().url(ORIGIN+path)
                .header("Accept","application/json").header("Cache-Control","no-store")
                .apply{if(token!=null)header("Authorization","Bearer "+token)}
                .post(body.toString().toRequestBody(json)).build()
            client.newCall(request).execute().use { r ->
                if(r.code==429 && path.startsWith("/api/ai/")) {
                    rateLimitUntil=SystemClock.elapsedRealtime()+(r.header("Retry-After")?.toLongOrNull()?:60).coerceIn(5,900)*1000
                }
                if(!r.isSuccessful)return@withContext null
                val source=r.body?.source()?:return@withContext null
                if(source.request(262145L))return@withContext null
                JSONObject(source.readUtf8())
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){null}
    }
    suspend fun awards(meta:Meta):List<Award> {
        if(!ENABLED||!meta.checked||meta.tmdbId<=0)return emptyList()
        val kind=if(meta.isTv)"series" else "movie"
        val key=kind+":"+meta.tmdbId
        return awardsLock.withLock {
            awardsCache[key]?.takeIf{it.expires>SystemClock.elapsedRealtime()}?.let{return@withLock it.rows}
            val root=post("/api/metadata/v1/resolve",JSONObject().put("action","awards").put("kind",kind).put("tmdbId",meta.tmdbId))?:return@withLock emptyList()
            if(root.optString("status")!="ready"||root.optString("source")!="wikidata")return@withLock emptyList()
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
    data class Season(val number:Int,val poster:String?,val name:String?,val episodes:Map<Int,EpMeta>)
    private val seasonLock=Mutex()
    private val seasons=object:LinkedHashMap<Pair<Int,Int>,Pair<Long,Season>>(16,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Pair<Int,Int>,Pair<Long,Season>>?)=size>24
    }
    private fun tmdbImage(o:JSONObject,key:String):String? {
        val url=text(o,key,500)?:return null
        val u=runCatching { java.net.URI(url) }.getOrNull()?:return null
        return url.takeIf { u.scheme=="https" && u.host=="image.tmdb.org" && u.userInfo==null &&
            u.port==-1 && u.path.startsWith("/t/p/") && u.query==null && u.fragment==null }
    }
    suspend fun season(id:Int,number:Int):Season? {
        if(!ENABLED||id<=0||number !in 0..500)return null
        val key=id to number
        return seasonLock.withLock {
            seasons[key]?.takeIf{it.first>SystemClock.elapsedRealtime()}?.let{return@withLock it.second}
            val root=post("/api/metadata/v1/resolve",JSONObject().put("action","season").put("tmdbId",id).put("season",number))?:return@withLock null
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
                if(episodes.isNotEmpty())seasons[key]=(SystemClock.elapsedRealtime()+45_000L) to it
            }
        }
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
                val year=p.optInt("year").takeIf{it in 1888..2100}?:return@mapNotNull null
                // Cards use the matched local item's artwork, not arbitrary remote URLs.
                Ref(partId,false,name,text(p,"originalTitle",200),year.toString(),null)
            }.distinctBy{it.tmdbId}.sortedBy{it.year}
            Collection(text(data,"name",160),parts).also { collections[id]=(SystemClock.elapsedRealtime()+300_000L) to it }
        }
    }
    /** Guest path only for external M3U/Xtream sessions; paid path requires a genuine activation bearer. */
    suspend fun ask(question:String,language:String,token:String?,external:Boolean):BlofyNativeBridge.Answer? {
        val q=question.trim().take(160)
        if(!ENABLED||q.length<3||(!external&&!validBearer(token)))return null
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
        if(!ENABLED||(!external&&!validBearer(token)))return null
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
