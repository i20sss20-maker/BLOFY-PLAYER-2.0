package tv.blofy.player.core.update

import android.content.Context
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import tv.blofy.player.BuildConfig
import java.net.URI
import java.util.concurrent.TimeUnit

/** Reads public app release metadata from the dedicated update endpoint, with legacy health fallback. */
object AppReleaseRepository {
    data class Release(
        val versionCode: Int,
        val versionName: String,
        val minSupportedVersionCode: Int,
        val downloadUrl: String?,
        val releaseNotes: String?,
        val fetchedAt: Long = System.currentTimeMillis(),
        // Mandatory on the independent STREAM channel; optional on legacy PLAYER.
        val packageName: String? = null,
        val sha256: String? = null,
        val apkSizeBytes: Long? = null
    ) {
        fun updateAvailable(currentVersionCode: Int = BuildConfig.VERSION_CODE): Boolean =
            versionCode > currentVersionCode

        fun updateRequired(currentVersionCode: Int = BuildConfig.VERSION_CODE): Boolean =
            minSupportedVersionCode > currentVersionCode
    }

    private data class HealthResponse(
        val release: ServiceRelease? = null
    )

    private data class ServiceRelease(
        val app: RemoteAppRelease? = null
    )

    private data class RemoteAppRelease(
        val versionCode: Int = 0,
        val versionName: String? = null,
        val minSupportedVersionCode: Int = 0,
        val downloadUrl: String? = null,
        val releaseNotes: String? = null,
        val packageName: String? = null,
        val sha256: String? = null,
        val apkSizeBytes: Long? = null
    )

    private const val PREFS = "blofy_app_release"
    private const val KEY_CACHE = "release_json"
    private const val KEY_LAST_CHECK = "last_check"
    private const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L
    private const val MAX_STALE_CACHE_MS = 7L * 24L * 60L * 60L * 1000L
    private const val MAX_STREAM_APK_BYTES = 768L * 1024L * 1024L

    private val gson = Gson()
    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(7, TimeUnit.SECONDS)
        .build()

    suspend fun check(context: Context, force: Boolean = false): Release? =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val cached = cached(app)
            val now = System.currentTimeMillis()
            if (!force && cached != null && isFreshCache(cached, now)) {
                return@withContext cached
            }

            val base = BuildConfig.UPDATE_BASE_URL.trim().trimEnd('/')
            if (!isSafeBaseUrl(base)) return@withContext if (force) null else usableStaleCache(cached, now)

            val fetched = endpointCandidates(base)
                .asSequence()
                .mapNotNull { endpoint ->
                    runCatching {
                        val request = Request.Builder()
                            .url(endpoint)
                            .header("Accept", "application/json")
                            .header("Cache-Control", "no-cache")
                            .header(
                                "User-Agent",
                                "BLOFY-PLAYER/${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
                            )
                            .get()
                            .build()

                        client.newCall(request).execute().use { response ->
                            if (!response.isSuccessful) return@use null
                            val body = response.body?.string() ?: return@use null
                            val remote = gson.fromJson(body, HealthResponse::class.java)
                                .release
                                ?.app
                                ?: return@use null
                            validate(remote)
                        }
                    }.getOrNull()
                }
                .firstOrNull()

            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_LAST_CHECK, now)
                .apply()

            if (fetched != null) {
                writeCache(app, fetched)
                fetched
            } else {
                if (force) null else usableStaleCache(cached, now)
            }
        }

    fun cached(context: Context): Release? {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CACHE, null)
            ?: return null
        return runCatching { gson.fromJson(raw, Release::class.java) }
            .getOrNull()
            ?.takeIf(::isValidRelease)
    }

    fun lastCheckedAt(context: Context): Long =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_CHECK, 0L)
    internal fun endpointCandidates(base: String, stream: Boolean = BuildConfig.CODE_ONLY_LOGIN): List<String> {
        val normalized = base.trim().trimEnd('/')
        // STREAM never consumes the PLAYER release feed, including its legacy /health fallback.
        // Different app IDs require completely isolated release catalogs.
        return if (stream) listOf("$normalized/stream/release.json")
            else listOf("$normalized/release.json", "$normalized/health")
    }

    private fun validate(remote: RemoteAppRelease): Release? {
        val name = remote.versionName?.trim()?.takeIf {
            it.isNotEmpty() && it.length <= 64
        } ?: return null
        if (remote.versionCode <= 0) return null
        val packageName = remote.packageName?.trim()
        val digest = remote.sha256?.trim()?.lowercase()
        val size = remote.apkSizeBytes
        // STREAM has its own package identity. Never trust the PLAYER feed or
        // metadata missing the signed APK digest/size: sideloading the wrong
        // app would lose the subscriber's access and cannot install in place.
        if (BuildConfig.CODE_ONLY_LOGIN &&
            (packageName != BuildConfig.APPLICATION_ID ||
                digest?.matches(Regex("[a-f0-9]{64}")) != true ||
                size == null || size !in 1..MAX_STREAM_APK_BYTES)) return null

        val minimum = remote.minSupportedVersionCode
            .coerceAtLeast(1)
            .coerceAtMost(remote.versionCode)
        val url = remote.downloadUrl
            ?.trim()
            ?.takeIf(::isSafeDownloadUrl)
        val notes = remote.releaseNotes
            ?.replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]"), "")
            ?.trim()
            ?.takeIf(String::isNotEmpty)
            ?.take(600)

        return Release(
            versionCode = remote.versionCode,
            versionName = name,
            minSupportedVersionCode = minimum,
            downloadUrl = url,
            releaseNotes = notes,
            packageName = packageName,
            sha256 = digest,
            apkSizeBytes = size
        )
    }

    private fun writeCache(context: Context, release: Release) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CACHE, gson.toJson(release))
            .apply()
    }

    private fun isFreshCache(release: Release, now: Long): Boolean {
        val ttl = if (BuildConfig.CODE_ONLY_LOGIN) 15L * 60L * 1000L else CACHE_TTL_MS
        return now - release.fetchedAt in 0L..ttl
    }

    private fun usableStaleCache(cached: Release?, now: Long): Release? =
        cached?.takeIf { now - it.fetchedAt in 0L..MAX_STALE_CACHE_MS }

    private fun isValidRelease(release: Release): Boolean =
        release.versionCode > 0 &&
            release.versionName.isNotBlank() &&
            release.versionName.length <= 64 &&
            release.minSupportedVersionCode in 1..release.versionCode &&
            (release.downloadUrl == null || isSafeDownloadUrl(release.downloadUrl)) &&
            (!BuildConfig.CODE_ONLY_LOGIN ||
                (release.packageName == BuildConfig.APPLICATION_ID &&
                    release.sha256?.matches(Regex("[a-f0-9]{64}")) == true &&
                    release.apkSizeBytes?.let { it in 1..MAX_STREAM_APK_BYTES } == true))

    private fun isSafeBaseUrl(value: String): Boolean {
        if (value.isBlank()) return false
        return runCatching {
            val uri = URI(value)
            uri.scheme.equals("https", true) &&
                !uri.host.isNullOrBlank() &&
                uri.userInfo == null &&
                uri.query == null &&
                uri.fragment == null
        }.getOrDefault(false)
    }

    private fun isSafeDownloadUrl(value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.scheme.equals("https", true) &&
            !uri.host.isNullOrBlank() &&
            uri.userInfo == null
    }.getOrDefault(false)
}
