package tv.blofy.player.core.network

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cronet.CronetDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.OkHttpClient
import tv.blofy.player.BuildConfig
import tv.blofy.player.core.identity.StreamCodeSession
import tv.blofy.player.core.identity.NativeExternalMediaTransport
import tv.blofy.player.core.device.StreamDeviceCompatibility
import org.chromium.net.CronetEngine
import tv.blofy.player.core.provider.ProviderProfile
import tv.blofy.player.core.provider.TransportPreference
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

@OptIn(markerClass = [UnstableApi::class])
object TransportFactory {
    private val cronetExecutor: ExecutorService by lazy { Executors.newCachedThreadPool() }
    @Volatile private var cronetEngine: CronetEngine? = null
    @Volatile private var secureClient: OkHttpClient? = null

    fun create(context: Context, profile: ProviderProfile): DataSource.Factory {
        val appContext = context.applicationContext
        // Never send external media through BLOFY bearer transport or its disk cache.
        if (BuildConfig.CODE_ONLY_LOGIN && NativeExternalMediaTransport.isExternal(profile.providerKey)) {
            val http = OkHttpDataSource.Factory(NativeExternalMediaTransport.client(appContext, profile.providerKey))
                .setUserAgent("BLOFY STREAM/${BuildConfig.VERSION_NAME}")
            return DefaultDataSource.Factory(appContext,http)
        }
        val upstreamHttp: HttpDataSource.Factory =
            if (BuildConfig.CODE_ONLY_LOGIN) secureStreamHttp(appContext)
            else when (profile.transport) {
            TransportPreference.CRONET_FIRST -> createCronet(appContext, profile)?.let { cronet ->
                if (profile.allowHttpFallback) HttpOpenFallbackFactory(cronet, createHttp(profile)) else cronet
            } ?: createHttp(profile)
            TransportPreference.HTTP_FIRST -> createHttp(profile)
        }
        val upstream = DefaultDataSource.Factory(appContext, upstreamHttp)
        // Account media is authenticated on every open. A shared URI-keyed disk
        // cache cannot prove entitlement and its initialization adds startup IO.
        // Keep the existing read-only cache for the legacy non-account edition.
        return if (BuildConfig.CODE_ONLY_LOGIN) upstream else PlaybackCache.readOnly(appContext, upstream)
    }

    private fun secureStreamHttp(context: Context): HttpDataSource.Factory {
        val client=secureClient ?: synchronized(this) {
            secureClient ?: buildSecureClient(context.applicationContext).also { secureClient=it }
        }
        return OkHttpDataSource.Factory(client).setUserAgent("BLOFY STREAM/${BuildConfig.VERSION_NAME}")
    }

    private fun buildSecureClient(context:Context):OkHttpClient {
        val device = StreamDeviceCompatibility.current(context)
        return OkHttpClient.Builder()
            .dns(BlofyActivationDns)
            .connectionPool(okhttp3.ConnectionPool(if (device.lowMemory) 3 else 5, 2, java.util.concurrent.TimeUnit.MINUTES))
            .followRedirects(true).followSslRedirects(false)
            .connectTimeout(device.connectTimeoutSeconds,java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(device.readTimeoutSeconds,java.util.concurrent.TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                val request=chain.request()
                val url=request.url
                val trusted=url.scheme=="https" && url.host=="blofyplayer.com" && url.port==443 &&
                    url.encodedPath.startsWith("/api/v1/stream/media/")
                val next=request.newBuilder().removeHeader("Authorization")
                if (trusted) {
                    StreamCodeSession.authorization(context)?.let {
                        next.header("Authorization",it)
                    }
                }
                chain.proceed(next.build())
            }.build()
    }

    private fun createCronet(context: Context, profile: ProviderProfile): HttpDataSource.Factory? {
        return runCatching {
            val engine = getCronetEngine(context)
            val factory: CronetDataSource.Factory = CronetDataSource.Factory(engine, cronetExecutor)
                .setUserAgent("BLOFY PLAYER/2.0")
                .setConnectionTimeoutMs(profile.connectTimeoutMs)
                .setReadTimeoutMs(profile.readTimeoutMs)
            factory.setDefaultRequestProperties(profile.headers)
            factory
        }.getOrNull()
    }

    private fun getCronetEngine(context: Context): CronetEngine =
        cronetEngine ?: synchronized(this) {
            cronetEngine ?: CronetEngine.Builder(context.applicationContext)
                .enableHttp2(true)
                .enableQuic(true)
                .build()
                .also { cronetEngine = it }
        }

    private fun createHttp(profile: ProviderProfile): HttpDataSource.Factory =
        DefaultHttpDataSource.Factory()
            .setUserAgent("BLOFY PLAYER/2.0")
            .setConnectTimeoutMs(profile.connectTimeoutMs)
            .setReadTimeoutMs(profile.readTimeoutMs)
            .setAllowCrossProtocolRedirects(profile.allowCrossProtocolRedirects)
            .setDefaultRequestProperties(profile.headers)
}
