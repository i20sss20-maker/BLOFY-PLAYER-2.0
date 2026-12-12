package com.ipvio.stream

import android.os.SystemClock
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/** First-party pairing transport. Pairing credentials are ephemeral and
 * distinct from the installation identity and subscription bearer. */
internal object BlofyCentralConnect {
    // Keep inactive until the public TLS gateway has passed its contract.
    const val ENABLED=false
    private const val ORIGIN="https://blofyplayer.com"
    private const val PREFIX="/api/connect/v2"
    private val hex=Regex("[a-f0-9]{64}")
    private val pin=Regex("[0-9]{6}")
    private val json="application/json; charset=utf-8".toMediaType()
    private val random=SecureRandom()
    private val http=OkHttpClient.Builder()
        .connectTimeout(5,TimeUnit.SECONDS).readTimeout(7,TimeUnit.SECONDS)
        .callTimeout(9,TimeUnit.SECONDS).followRedirects(false)
        .followSslRedirects(false).retryOnConnectionFailure(false).build()
    class Session internal constructor(
        internal val key:String,internal val owner:String,
        val code:String,val qr:String,val mode:String,val expiresAt:Long
    )
    class State(val pending:Boolean,val approved:Boolean)
    class Command(val seq:Long,val type:String,val value:String)
    private fun key():String=ByteArray(32).also(random::nextBytes).joinToString("") {
        (it.toInt() and 255).toString(16).padStart(2,'0')
    }
    private suspend fun post(path:String,key:String,body:JSONObject):JSONObject? =
        suspendCancellableCoroutine { cont ->
            if(!ENABLED||!hex.matches(key)||path !in setOf(
                "/tv/create","/tv/status","/tv/approve","/tv/take","/tv/results","/tv/revoke"
            )){cont.resumeWith(Result.success(null));return@suspendCancellableCoroutine}
            val req=Request.Builder().url(ORIGIN+PREFIX+path)
                .header("X-Blofy-Pairing-Key",key).header("Cache-Control","no-store")
                .header("Accept","application/json")
                .post(body.toString().toRequestBody(json)).build()
            val call=http.newCall(req)
            cont.invokeOnCancellation{call.cancel()}
            call.enqueue(object:Callback{
                override fun onFailure(call:Call,e:IOException){
                    if(cont.isActive)cont.resumeWith(Result.success(null))
                }
                override fun onResponse(call:Call,response:Response){
                    val result=runCatching{
                        response.use{r->
                            if(!r.isSuccessful)return@use null
                            val src=r.body?.source()?:return@use null
                            if(src.request(32769L))return@use null
                            JSONObject(src.readUtf8()).takeIf{it.optBoolean("ok")}
                        }
                    }.getOrNull()
                    if(cont.isActive)cont.resumeWith(Result.success(result))
                }
            })
        }
    suspend fun create(mode:String):Session? {
        if(mode!="remote"&&mode!="activate"&&mode!="activate_v2")return null
        val k=key()
        val o=post("/tv/create",k,JSONObject().put("mode",mode))?:return null
        val owner=o.optString("ownerToken");val qr=o.optString("qrToken")
        val code=o.optString("pairingCode");val ttl=o.optInt("expiresIn",0)
        if(!hex.matches(owner)||!hex.matches(qr)||!pin.matches(code)||ttl !in 1..300)return null
        return Session(k,owner,code,ORIGIN+"/connect/v2/#qr="+qr,mode,SystemClock.elapsedRealtime()+ttl*1000L)
    }
    private fun body(s:Session)=JSONObject().put("token",s.owner)
    suspend fun status(s:Session):State? {
        val o=post("/tv/status",s.key,body(s))?:return null
        if(o.optString("mode")!=s.mode||o.opt("pending") !is Boolean||o.opt("approved") !is Boolean)return null
        return State(o.optBoolean("pending"),o.optBoolean("approved"))
    }
    suspend fun approve(s:Session,allow:Boolean):Boolean {
        val o=post("/tv/approve",s.key,body(s).put("allow",allow))?:return false
        return o.opt("approved") is Boolean&&o.optBoolean("approved")==allow
    }
    suspend fun take(s:Session):Command? {
        val o=post("/tv/take",s.key,body(s))?.optJSONObject("command")?:return null
        val seq=o.optLong("seq");val type=o.optString("type");val value=o.optString("value")
        val maxBytes=when{
            s.mode=="activate_v2"&&type=="external_draft"->1800
            s.mode=="remote"&&type=="search"->320
            else->160
        }
        if(seq<=0||value.toByteArray(Charsets.UTF_8).size>maxBytes)return null
        if(type=="search"&&(value.length !in 2..80||value.any{it.code<32}))return null
        if(s.mode=="activate"&&type!="activation_code")return null
        if(s.mode=="activate_v2"&&type !in setOf("activation_code","external_draft"))return null
        if(s.mode=="remote"&&type !in setOf("search","select","control","episodes","inspect"))return null
        return Command(seq,type,value)
    }
    suspend fun publish(s:Session,seq:Long,items:org.json.JSONArray):Boolean=
        s.mode=="remote"&&post("/tv/results",s.key,body(s).put("seq",seq).put("items",items))?.optBoolean("published")==true
    suspend fun revoke(s:Session){
        post("/tv/revoke",s.key,body(s))
    }
}
