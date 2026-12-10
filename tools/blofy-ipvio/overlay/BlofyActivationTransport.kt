package com.ipvio.stream

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Native wire adapter. Not installed until the protected catalogue, media
 * transport and original installation identity have been integrated.
 * Never put a bearer or device key into a playlist URL or log. */
internal object BlofyActivationTransport {
    private const val ORIGIN="https://blofyplayer.com"
    private val http=OkHttpClient.Builder()
        .connectTimeout(15,TimeUnit.SECONDS).readTimeout(30,TimeUnit.SECONDS)
        .callTimeout(40,TimeUnit.SECONDS).followRedirects(false)
        .followSslRedirects(false).retryOnConnectionFailure(false).build()
    private val json="application/json; charset=utf-8".toMediaType()
    private val bearerPattern=Regex("v1\\.[0-9a-f-]{36}\\.[A-Za-z0-9_-]{43}")
    sealed interface Redeemed {
        class Paid(val bearer:String,val activated:Long,val expires:Long):Redeemed
        class External(val origin:String,val username:String,val password:String):Redeemed
    }
    sealed interface Status {
        class Active(val days:Int?,val expires:Long?):Status
        object Inactive:Status
        object Unavailable:Status
    }
    internal fun decode(root:JSONObject):Redeemed {
        require(root.optBoolean("ok"))
        return when(root.optString("type")){
            "blofy_stream" -> {
                require(!root.has("credentials") && root.optString("tokenType")=="Bearer")
                val token=root.optString("accessToken")
                val a=root.getJSONObject("account")
                val start=a.optLong("activatedAt")
                val end=a.optLong("expiresAt")
                require(bearerPattern.matches(token)&&start>0&&end>start)
                Redeemed.Paid(token,start,end)
            }
            "external_xtream" -> {
                require(!root.has("accessToken")&&!root.has("account")&&root.opt("providerVerified")==false)
                val d=root.getJSONObject("credentials")
                val host=d.optString("host").trim().trimEnd('/')
                val uri=java.net.URI(host)
                require(uri.scheme in listOf("https","http") && !uri.host.isNullOrBlank() &&
                    uri.userInfo==null && uri.query==null && uri.fragment==null)
                val user=d.optString("username");val password=d.optString("password")
                require(user.length in 1..256&&password.length in 1..256&&
                    (user+password).none{it.code<32||it.code==127})
                Redeemed.External(host,user,password)
            }
            else -> error("Invalid activation response")
        }
    }
    /** A single explicitly requested redemption; no speculative request or automatic retry.
     * deviceKey must come from the persistent original installation identity. */
    suspend fun redeem(code:String,deviceKey:String):Redeemed=withContext(Dispatchers.IO){
        require(BlofyCodeInput.normalize(code)==code && deviceKey.matches(Regex("[a-f0-9]{64}")))
        val body=JSONObject().put("code",code).put("deviceKey",deviceKey)
        val req=Request.Builder().url("$ORIGIN/api/v1/stream/app/unified-redeem")
            .header("Accept","application/json").header("Cache-Control","no-store")
            .post(body.toString().toRequestBody(json)).build()
        http.newCall(req).execute().use { r ->
            check(r.isSuccessful){"Activation unavailable (HTTP "+r.code+")"}
            val src=r.body?.source()?:error("Empty activation response")
            check(!src.request(8193L)){"Oversized activation response"}
            decode(JSONObject(src.readUtf8()))
        }
    }
    suspend fun status(token:String):Status=withContext(Dispatchers.IO){
        if(!bearerPattern.matches(token))return@withContext Status.Inactive
        try{
            val req=Request.Builder().url("$ORIGIN/api/v1/stream/app/session")
                .header("Authorization","Bearer "+token).header("Cache-Control","no-store")
                .header("Accept","application/json").get().build()
            http.newCall(req).execute().use { r ->
                if(r.code==401||r.code==403)return@withContext Status.Inactive
                if(!r.isSuccessful)return@withContext Status.Unavailable
                val src=r.body?.source()?:return@withContext Status.Unavailable
                if(src.request(8193L))return@withContext Status.Unavailable
                val d=JSONObject(src.readUtf8())
                if(!d.optBoolean("ok")||!d.optBoolean("active"))Status.Inactive
                else Status.Active(d.optInt("daysRemaining",-1).takeIf{it>=0},d.optLong("expiresAt").takeIf{it>0})
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){Status.Unavailable}
    }
}
