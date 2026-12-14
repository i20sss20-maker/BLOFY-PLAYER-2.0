package tv.own.owntv.core.parser

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Response
import org.json.JSONObject
import tv.own.owntv.core.database.entity.EpisodeEntity
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Isolated paid episode adapter: one selected series, no background library scan.
 * Native episode rows contain only the account-scoped URI, never the bearer.
 * Empty/malformed responses are rejected to preserve cached episodes.
 * NOT registered in the app until protected playback and account promotion pass.
 */
internal class BlofyProtectedEpisodes(private val bearer:String) {
    private val http=OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS)
        .readTimeout(30,TimeUnit.SECONDS).callTimeout(45,TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()

    suspend fun load(localSeriesId:Long,remoteSeriesId:String):List<EpisodeEntity> {
        require(localSeriesId>0)
        val request=BlofyPaidRoutes.catalog(BlofyPaidRoutes.Action.SERIES_INFO,bearer,remoteSeriesId)
        val body=suspendCancellableCoroutine<String>{cont->
            val call=http.newCall(request)
            cont.invokeOnCancellation{call.cancel()}
            call.enqueue(object:Callback{
                override fun onFailure(call:Call,e:IOException){
                    if(cont.isActive)cont.resumeWith(Result.failure(IOException("Episode request failed")))
                }
                override fun onResponse(call:Call,response:Response){
                    val result=runCatching{
                        response.use{r->
                            if(!r.isSuccessful)throw IOException("Episode HTTP "+r.code)
                            val source=r.body?.source()?:throw IOException("Missing episode list")
                            if(source.request(MAX_BYTES+1))throw IOException("Episode list too large")
                            source.readUtf8()
                        }
                    }
                    if(cont.isActive)cont.resumeWith(result)
                }
            })
        }
        return withContext(Dispatchers.Default){decode(body,localSeriesId,bearer)}
    }
    companion object {
        private const val MAX_BYTES=8L*1024*1024
        internal fun decode(body:String,localSeriesId:Long,bearer:String):List<EpisodeEntity>{
            require(localSeriesId>0&&body.toByteArray(Charsets.UTF_8).size<=MAX_BYTES)
            val root=JSONObject(body)
            val episodes=root.get("episodes")
            val out=ArrayList<EpisodeEntity>()
            val ids=HashSet<String>()
            val numbers=HashSet<Pair<Int,Int>>()
            fun array(rows:org.json.JSONArray,defaultSeason:Int?){
                for(i in 0 until rows.length()){
                    val row=rows.getJSONObject(i)
                    val id=row.optString("id")
                    require(id.matches(Regex("[0-9]{1,20}")))
                    val season=row.optString("season").toIntOrNull()?:defaultSeason?:1
                    val number=row.optString("episode_num").toIntOrNull()?.takeIf{it>0}?: (i+1)
                    require(season in 0..999&&number in 1..99999)
                    require(defaultSeason==null||season==defaultSeason)
                    require(ids.add(id)&&numbers.add(season to number))
                    require(out.size<20_000)
                    val ext=row.optString("container_extension").ifBlank{"mp4"}.trim().trimStart('.').lowercase(java.util.Locale.ROOT)
                    val url=BlofyPaidRoutes.scopedMedia(BlofyPaidRoutes.Media.SERIES,id,ext,bearer)
                    val name=row.optString("title").trim().take(2048)
                        .takeIf{it.isNotBlank()&&it.none{c->c.isISOControl()}&&!it.contains(bearer)}
                        ?:number.toString()
                    out.add(EpisodeEntity(seriesId=localSeriesId,seasonNumber=season,episodeNumber=number,
                        name=name,streamUrl=url.toString(),containerExt=ext,remoteId=id))
                }
            }
            when(episodes){
                is org.json.JSONArray->array(episodes,null)
                is JSONObject->{
                    val keys=episodes.keys().asSequence().toList()
                    require(keys.size<=1000)
                    for(key in keys){
                        val season=requireNotNull(key.toIntOrNull())
                        require(season in 0..999)
                        array(episodes.getJSONArray(key),season)
                    }
                }
                else->error("Invalid episode list")
            }
            require(out.isNotEmpty())
            return out.sortedWith(compareBy({it.seasonNumber},{it.episodeNumber}))
        }
    }
}
