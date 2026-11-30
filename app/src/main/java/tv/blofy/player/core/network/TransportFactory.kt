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

    internal fun usePlaybackCache(contentKind: String): Boolean =
        contentKind != "live" && contentKind != "live_preview"

    fun create(context: Context, profile: ProviderProfile, contentKind: String = "unknown"): DataSource.Factory {
        val appContext = context.applicationContext
        val upstreamHttp: HttpDataSource.Factory =
            if (BuildConfig.CODE_ONLY_LOGIN) secureStreamHttp(appContext, profile.providerKey)
            else when (profile.transport) {
            TransportPreference.CRONET_FIRST -> createCronet(appContext, profile)?.let { cronet ->
                if (profile.allowHttpFallback) HttpOpenFallbackFactory(cronet, createHttp(profile)) else cronet
            } ?: createHttp(profile)
            TransportPreference.HTTP_FIRST -> createHttp(profile)
        }
        val upstream = DefaultDataSource.Factory(appContext, upstreamHttp)
        // Live URLs may be reused across sessions; cached bytes at the same
        // offset are not necessarily the current broadcast. Keep VOD cache
        // semantics unchanged, and keep all upstream authorization rules.
        return if (usePlaybackCache(contentKind)) PlaybackCache.readOnly(appContext, upstream) else upstream
    }

    private fun secureStreamHttp(context: Context, providerId: String): HttpDataSource.Factory {
        val device = StreamDeviceCompatibility.current(context)
        val client=OkHttpClient.Builder()
            .followRedirects(true).followSslRedirects(false)
            .connectTimeout(device.connectTimeoutSeconds,java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(device.readTimeoutSeconds,java.util.concurrent.TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                val request=chain.request()
                val trusted=providerId == StreamCodeSession.providerId &&
                    isCodeMediaRequest(chain.call().request().url) && isCodeMediaRequest(request.url)
                val next=request.newBuilder().removeHeader("Authorization")
                if (trusted) {
                    StreamCodeSession.authorization(context)?.let {
                        next.header("Authorization",it)
                    }
                }
                chain.proceed(next.build())
            }.build()
        return OkHttpDataSource.Factory(client).setUserAgent("BLOFY STREAM/${BuildConfig.VERSION_NAME}")
    }

    internal fun isCodeMediaRequest(url: okhttp3.HttpUrl): Boolean =
        url.scheme == "https" && url.host == "blofyplayer.com" && url.port == 443 &&
            url.username.isEmpty() && url.password.isEmpty() &&
            url.encodedPath.startsWith("/api/v1/stream/media/")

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
