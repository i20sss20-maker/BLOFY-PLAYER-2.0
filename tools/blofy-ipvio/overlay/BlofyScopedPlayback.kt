package com.ipvio.stream

import android.content.Context
import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Per-open authorization for protected media. External streams use the
 * unchanged native factory. The account check is also placed outside the
 * local download cache so a different account cannot open cached bytes. */
@androidx.media3.common.util.UnstableApi
internal object BlofyScopedPlayback {
    private val strict=OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS)
        .readTimeout(30,TimeUnit.SECONDS).followRedirects(false)
        .followSslRedirects(false).retryOnConnectionFailure(false).build()

    fun reserved(raw:String):Boolean=raw.toHttpUrlOrNull()?.let(BlofyPaidRoutes::isReserved)==true

    private fun checked(context:Context,uri:Uri):Pair<HttpUrl,String> {
        val url=uri.toString().toHttpUrlOrNull()?:throw IOException("Invalid protected media URL")
        val saved=BlofyDeviceIdentity.read(context) as? BlofyDeviceIdentity.Local.Saved
            ?:throw IOException("Subscription unavailable")
        if(!BlofyDeviceIdentity.isWithinLocalValidity(context))throw IOException("Subscription unavailable")
        val clean=BlofyPaidRoutes.cleanScopedMedia(url,saved.bearer)
            ?:throw IOException("Subscription does not match media")
        return clean to saved.bearer
    }
    /** Guard before cache access, including fully downloaded media. */
    fun guard(context:Context,inner:DataSource.Factory):DataSource.Factory =
        DataSource.Factory { Routed(context.applicationContext,inner,false) }
    /** Strict protected network route, normal factory for everything else. */
    fun network(context:Context,inner:DataSource.Factory):DataSource.Factory =
        DataSource.Factory { Routed(context.applicationContext,inner,true) }

    private class Routed(
        val context:Context,val normal:DataSource.Factory,val network:Boolean
    ):DataSource {
        private var active:DataSource?=null
        private val listeners=ArrayList<TransferListener>()
        override fun addTransferListener(transferListener:TransferListener){
            if(transferListener !in listeners){listeners.add(transferListener);active?.addTransferListener(transferListener)}
        }
        override fun open(dataSpec:DataSpec):Long {
            check(active==null)
            val protected=reserved(dataSpec.uri.toString())
            val auth=if(protected)checked(context,dataSpec.uri) else null
            val source:DataSource
            val spec:DataSpec
            if(auth!=null&&network){
                val (clean,bearer)=auth
                // Never let a fallback, redirect, or caller-provided authorization
                // header move the bearer to another URL.
                val client=strict.newBuilder().addInterceptor{chain->
                    val request=chain.request()
                    if(request.url!=clean||!BlofyPaidRoutes.isProtectedMedia(request.url))
                        throw IOException("Unexpected protected media destination")
                    chain.proceed(request.newBuilder().header("Authorization","Bearer "+bearer)
                        .header("Cache-Control","no-store").build())
                }.build()
                source=OkHttpDataSource.Factory(client).createDataSource()
                spec=dataSpec.withUri(Uri.parse(clean.toString()))
            }else{
                source=normal.createDataSource()
                spec=dataSpec
            }
            protectedUri=if(protected)dataSpec.uri else null
            active=source
            listeners.forEach(source::addTransferListener)
            return try{source.open(spec)}catch(e:Exception){
                try{source.close()}catch(_:Exception){}
                active=null
                protectedUri=null
                throw e
            }
        }
        override fun read(buffer:ByteArray,offset:Int,length:Int):Int =
            checkNotNull(active).read(buffer,offset,length)
        private var protectedUri:Uri?=null
        override fun getUri():Uri?=protectedUri?:active?.uri
        override fun getResponseHeaders():Map<String,List<String>> = active?.responseHeaders?:emptyMap()
        override fun close(){val old=active;active=null;protectedUri=null;old?.close()}
    }
}
