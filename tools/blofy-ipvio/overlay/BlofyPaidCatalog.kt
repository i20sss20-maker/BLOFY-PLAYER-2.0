package com.ipvio.stream

import okhttp3.OkHttpClient
import okhttp3.Request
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

    /** List rows are consumed one at a time, not stored in a huge JSON array.
     * Any truncated or non-array response fails the transaction. */
    suspend fun rows(action:BlofyPaidRoutes.Action,category:String?=null,
        checkCancelled:()->Unit={},consume:(Map<String,String>)->Unit):Long=withContext(Dispatchers.IO){
        require(action in setOf(BlofyPaidRoutes.Action.LIVE_CATEGORIES,
            BlofyPaidRoutes.Action.MOVIE_CATEGORIES,BlofyPaidRoutes.Action.SERIES_CATEGORIES,
            BlofyPaidRoutes.Action.LIVE,BlofyPaidRoutes.Action.MOVIES,BlofyPaidRoutes.Action.SERIES))
        client.newCall(request(action,category)).execute().use{r->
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
                            else -> j.skipValue()
                        }
                    }
                    j.endObject()
                    consume(row)
                    count++
                }
                j.endArray()
                if(j.peek()!=JsonToken.END_DOCUMENT)throw IOException("Trailing catalog content")
                count
            }
        }
    }
}
