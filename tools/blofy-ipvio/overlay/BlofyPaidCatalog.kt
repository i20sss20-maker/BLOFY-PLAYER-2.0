package com.ipvio.stream

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Streaming authenticated catalog reader. A complete download must be staged
 * by the native database importer before it replaces the selected account.
 * No credentials, response bodies, or customer data are logged. */
internal class BlofyPaidCatalog(private val session:BlofyDeviceIdentity.Local.Saved) {
    private val client=OkHttpClient.Builder()
        .connectTimeout(15,TimeUnit.SECONDS).readTimeout(60,TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()

    class Rejected:IOException("Subscription unavailable")
    private fun request(action:BlofyPaidRoutes.Action,category:String?=null)=
        BlofyPaidRoutes.catalog(action,session.bearer,category=category)

    // Retry a transient gateway response only before a single row has been
    // consumed. Never retry a partial import or bypass authentication.
    private suspend fun openCatalog(request:Request, action:BlofyPaidRoutes.Action):okhttp3.Response {
        val first=client.newCall(request).execute()
        val response=if(first.code in setOf(408,502,503,504)){
            first.close()
            kotlinx.coroutines.delay(750L)
            client.newCall(request).execute()
        }else first
        if(response.code==401||response.code==403){
            // Only fixed action and HTTP status; no URL, token or account data.
            android.util.Log.w("BlofyCatalog", "CATALOG_AUTH action=${action.wire} http=${response.code}")
        }
        return response
    }

    /** List rows are consumed one at a time, not stored in a huge JSON array.
     * Any truncated or non-array response fails the transaction. */
    suspend fun rows(action:BlofyPaidRoutes.Action,category:String?=null,
        checkCancelled:()->Unit={},consume:(Map<String,String>)->Unit):Long=withContext(Dispatchers.IO){
        require(action in setOf(BlofyPaidRoutes.Action.LIVE_CATEGORIES,
            BlofyPaidRoutes.Action.MOVIE_CATEGORIES,BlofyPaidRoutes.Action.SERIES_CATEGORIES,
            BlofyPaidRoutes.Action.LIVE,BlofyPaidRoutes.Action.MOVIES,BlofyPaidRoutes.Action.SERIES))
        openCatalog(request(action,category),action).use{r->
            if(r.code==401||r.code==403)throw Rejected()
            if(!r.isSuccessful)throw IOException("Catalog HTTP "+r.code)
            val body=r.body?:throw IOException("Missing catalog")
            JsonReader(body.charStream()).use{j->
                if(j.peek()!=JsonToken.BEGIN_ARRAY)throw IOException("Invalid catalog")
                j.beginArray()
                var count=0L
                while(j.hasNext()){
                    checkCancelled()
                    if(j.peek()!=JsonToken.BEGIN_OBJECT)throw IOException("Invalid catalog entry")
                    val row=LinkedHashMap<String,String>()
                    j.beginObject()
                    while(j.hasNext()){
                        val key=j.nextName()
                        when(j.peek()){
                            JsonToken.STRING,JsonToken.NUMBER -> {
                                val value=j.nextString()
                                if(value.length<=16384&&key.length<=80&&row.size<128)row[key]=value
                            }
                            JsonToken.BOOLEAN -> {
                                val value=j.nextBoolean()
                                if(key.length<=80&&row.size<128)row[key]=value.toString()
                            }
                            JsonToken.BEGIN_ARRAY -> {
                                // Xtream providers may supply only category_ids.
                                if(key=="category_ids"){
                                    j.beginArray()
                                    var first:String?=null
                                    while(j.hasNext()){
                                        if(first==null&&j.peek() in setOf(JsonToken.STRING,JsonToken.NUMBER))
                                            first=j.nextString().takeIf{it.length<=20}
                                        else j.skipValue()
                                    }
                                    j.endArray()
                                    if(first!=null)row["category_ids"]=first
                                }else j.skipValue()
                            }
                            else -> j.skipValue()
                        }
                    }
                    j.endObject()
                    if(row["category_id"].isNullOrBlank())row["category_ids"]?.let{row["category_id"]=it}
                    consume(row)
                    count++
                }
                j.endArray()
                if(j.peek()!=JsonToken.END_DOCUMENT)throw IOException("Trailing catalog content")
                count
            }
        }
    }

    /** The original loader receives a streaming M3U, not a second in-memory
     * catalogue. No user/password emulation, bearer in URL, or catchup flags.
     * The caller must commit only after all three kinds succeed. */
    suspend fun writePlaylist(out:java.io.Writer,phase:(String)->Unit={},check:()->Unit={}):Long {
        out.write("#EXTM3U\n")
        var total=0L
        for((catAction,action,kind) in listOf(
            Triple(BlofyPaidRoutes.Action.LIVE_CATEGORIES,BlofyPaidRoutes.Action.LIVE,Kind.LIVE),
            Triple(BlofyPaidRoutes.Action.MOVIE_CATEGORIES,BlofyPaidRoutes.Action.MOVIES,Kind.MOVIE),
            Triple(BlofyPaidRoutes.Action.SERIES_CATEGORIES,BlofyPaidRoutes.Action.SERIES,Kind.SERIES))){
            check()
            phase(when(kind){
                Kind.LIVE->"Sender werden geladen …"
                Kind.MOVIE->"Filme werden geladen …"
                Kind.SERIES->"Serien werden geladen …"
            })
            val cats=LinkedHashMap<String,String>()
            rows(catAction,checkCancelled=check){row->
                val id=row["category_id"]?.trim()
                val label=row["category_name"]?.trim()
                if(id!=null&&id.matches(Regex("[0-9]{1,20}"))&&!label.isNullOrBlank())cats[id]=label
            }
            var written=0L
            rows(action,checkCancelled=check){row->
                val identifier=row[if(kind==Kind.SERIES)"series_id" else "stream_id"]?.trim()
                    ?.takeIf{it.matches(Regex("[0-9]{1,20}"))}?:return@rows
                var title=XtreamLogic.name(row["name"])
                if(title.isBlank())return@rows
                val year=(row["year"]?:row["releaseDate"]?:row["release_date"])?.take(4)
                    ?.toIntOrNull()?.takeIf{it in 1888..2100}
                if(kind!=Kind.LIVE&&year!=null&&!Regex("[\\[(](?:19|20)\\d{2}[\\])]").containsMatchIn(title))
                    title+=" ($year)"
                val url=when(kind){
                    Kind.LIVE->BlofyPaidRoutes.scopedMedia(BlofyPaidRoutes.Media.LIVE,identifier,"ts",session.bearer)
                    Kind.MOVIE->BlofyPaidRoutes.scopedMedia(BlofyPaidRoutes.Media.MOVIE,identifier,
                        row["container_extension"]?.trim()?.trimStart('.')?.takeIf{it.isNotBlank()}?:"mp4",session.bearer)
                    Kind.SERIES->BlofyPaidRoutes.seriesStub(identifier,session.bearer)
                }
                val cover=row[if(kind==Kind.SERIES)"cover" else "stream_icon"]
                val sb=StringBuilder("#EXTINF:-1")
                fun attr(key:String,value:String?){
                    val safe=XtreamLogic.attr(value)
                    if(safe.isNotEmpty())sb.append(" ").append(key).append("=\"").append(safe).append('"')
                }
                attr("group-title",cats[row["category_id"]?.trim()]?:"Sonstige")
                if(cover?.startsWith("https://")==true||cover?.startsWith("http://")==true)attr("tvg-logo",cover)
                if(kind==Kind.LIVE)attr("tvg-id",row["epg_channel_id"])
                if(kind!=Kind.LIVE){
                    attr("added",(row["added"]?:row["last_modified"])?.takeIf{it.length<=15&&it.all(Char::isDigit)})
                    attr("tmdb",(row["tmdb"]?:row["tmdb_id"])?.takeIf{it.toIntOrNull()?.let{v->v>0}==true})
                }
                sb.append(',').append(title)
                if(kind==Kind.SERIES)sb.append(" S01E01")
                sb.append('\n').append(url.toString()).append('\n')
                out.write(sb.toString())
                written++
            }
            if(cats.isNotEmpty()&&written==0L)throw IOException("Incomplete "+kind.name+" catalogue")
            total+=written
        }
        if(total==0L)throw IOException("Empty catalogue")
        out.flush()
        return total
    }

    /** Fetch only the selected series. Never try anonymous Xtream credentials
     * or treat a partially received response as a successful episode list. */
    suspend fun episodes(localStub:String):List<Episode> = withContext(Dispatchers.IO){
        val url=localStub.toHttpUrlOrNull()?:throw IOException("Invalid series identity")
        val sid=BlofyPaidRoutes.seriesId(url,session.bearer)?:throw Rejected()
        val request=BlofyPaidRoutes.catalog(BlofyPaidRoutes.Action.SERIES_INFO,session.bearer,sid)
        val out=ArrayList<Episode>()
        val seen=HashSet<Long>()
        openCatalog(request,BlofyPaidRoutes.Action.SERIES_INFO).use{response->
            if(response.code==401||response.code==403)throw Rejected()
            if(!response.isSuccessful)throw IOException("Series HTTP "+response.code)
            val body=response.body?:throw IOException("Missing series")
            JsonReader(body.charStream()).use{reader->
                var found=false
                fun array(defaultSeason:Int?){
                    reader.beginArray()
                    while(reader.hasNext()){
                        if(reader.peek()!=JsonToken.BEGIN_OBJECT)throw IOException("Invalid episode")
                        var id:String?=null
                        var season:Int?=null
                        var number:Int?=null
                        var ext:String?=null
                        reader.beginObject()
                        while(reader.hasNext()){
                            val k=reader.nextName()
                            if(k in setOf("id","season","episode_num","container_extension")&&
                                reader.peek() in setOf(JsonToken.STRING,JsonToken.NUMBER)){
                                val v=reader.nextString()
                                when(k){
                                    "id"->id=v
                                    "season"->season=v.toIntOrNull()
                                    "episode_num"->number=v.toIntOrNull()
                                    "container_extension"->ext=v
                                }
                            }else reader.skipValue()
                        }
                        reader.endObject()
                        val se=season?:defaultSeason?:1
                        val ep=number?:continue
                        val mediaId=id?.takeIf{it.matches(Regex("[0-9]{1,20}"))}?:continue
                        if(se !in 0..999||ep !in 0..9999)continue
                        if(seen.add((se.toLong() shl 32) or ep.toLong())){
                            if(out.size>=30_000)throw IOException("Series exceeds episode limit")
                            val media=BlofyPaidRoutes.scopedMedia(BlofyPaidRoutes.Media.SERIES,mediaId,
                                ext?.trim()?.trimStart('.')?.takeIf{it.isNotBlank()}?:"mp4",session.bearer)
                            out.add(Episode(se,ep,EpTitles.of(ep),media.toString()))
                        }
                    }
                    reader.endArray()
                }
                if(reader.peek()!=JsonToken.BEGIN_OBJECT)throw IOException("Invalid series response")
                reader.beginObject()
                while(reader.hasNext()){
                    if(reader.nextName()!="episodes"){reader.skipValue();continue}
                    if(found)throw IOException("Duplicate episode list")
                    found=true
                    when(reader.peek()){
                        JsonToken.BEGIN_OBJECT->{
                            reader.beginObject()
                            while(reader.hasNext()){
                                val se=reader.nextName().toIntOrNull()
                                if(reader.peek()!=JsonToken.BEGIN_ARRAY)throw IOException("Invalid season")
                                array(se)
                            }
                            reader.endObject()
                        }
                        JsonToken.BEGIN_ARRAY->array(null)
                        else->throw IOException("Invalid episode list")
                    }
                }
                reader.endObject()
                if(!found||reader.peek()!=JsonToken.END_DOCUMENT)throw IOException("Incomplete series response")
            }
        }
        out.sortedWith(compareBy({it.season},{it.num}))
    }
}
