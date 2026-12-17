package tv.blofy.player.data.metadata

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import tv.blofy.player.BuildConfig
import tv.blofy.player.core.network.awaitResponse
import tv.blofy.player.core.network.BlofyActivationDns
import tv.blofy.player.data.local.StreamEntity
import java.util.concurrent.TimeUnit

/** Read-only metadata transport. Never accepts provider credentials or playback URLs. */
internal object UniversalMetadataClient {
    private val ENDPOINT = BuildConfig.ACTIVATION_BASE_URL.trimEnd('/') + "/api/metadata/v1/resolve"
    private val client = OkHttpClient.Builder()
        .dns(BlofyActivationDns)
        .connectTimeout(5, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()
    private val mediaType = "application/json; charset=utf-8".toMediaType()
    private val yearSuffix = Regex("""\s*\((\d{4})\)\s*$""")
    private fun trailerKey(o: JSONObject?): String? =
        text(o,"officialTrailerKey",32)?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
    private fun recommendedIds(o:JSONObject?): List<Int> {
        val rows=o?.optJSONArray("recommendedTmdbIds") ?: return emptyList()
        return (0 until minOf(rows.length(),40)).mapNotNull { rows.optInt(it).takeIf { id -> id>0 } }.distinct()
    }
    private fun rating(o: JSONObject?) = o?.optDouble("rating")?.takeIf { it.isFinite() && it > 0.0 && it <= 10.0 }
    private fun text(o: JSONObject?, key: String, max: Int = 500) =
        o?.optString(key)?.trim()?.take(max)?.takeIf { it.isNotBlank() && it != "null" }
    private fun image(o: JSONObject?, key: String) =
        text(o, key, 1000)?.takeIf { it.startsWith("https://") }
    private fun strings(o: JSONObject?, key: String): List<String> {
        val array = o?.optJSONArray(key) ?: return emptyList()
        return (0 until minOf(array.length(), 30)).mapNotNull { i ->
            array.optString(i).trim().take(100).takeIf(String::isNotBlank)
        }
    }
    private fun studios(o: JSONObject?, key: String): List<ProviderMetadata.Studio> {
        val array = o?.optJSONArray(key) ?: return emptyList()
        return (0 until minOf(array.length(),16)).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val name = text(item,"name",120) ?: return@mapNotNull null
            ProviderMetadata.Studio(name,image(item,"logoUrl"))
        }.distinctBy { it.name }
    }
    private fun rating10(o: JSONObject?, key: String): Double? = o?.optDouble(key)?.takeIf { it.isFinite() && it > 0.0 && it <= 10.0 }
    private fun percent(o: JSONObject?, key: String): Double? = o?.optDouble(key)?.takeIf { it.isFinite() && it in 0.0..100.0 }
    data class PosterRatings(val imdb: Double?,val tmdb: Double?,val artwork: List<String> = emptyList(), val trakt: Double? = null, val rtCritics: Double? = null, val rtAudience: Double? = null) {
        fun hasRating() = listOf(imdb,tmdb,trakt,rtCritics,rtAudience).any { it != null }
    }
    private data class RatingEntry(val value: PosterRatings?,val expires: Long)
    private val posterCache = object : LinkedHashMap<String,RatingEntry>(128,0.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String,RatingEntry>?) = size > 8192
    }
    // Public matched title metadata may be shared by the same movie/series in
    // multiple provider editions, but never across a different kind or year.
    private val editionPosterCache=object:LinkedHashMap<UniversalMetadataIdentity.Lookup,RatingEntry>(128,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<UniversalMetadataIdentity.Lookup,RatingEntry>?)=size>4096
    }
    private data class MatchedEntry(val metadata: ProviderMetadata.Metadata,val expires: Long)
    private val matchedCache = object : LinkedHashMap<UniversalMetadataIdentity.Lookup,MatchedEntry>(64,0.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<UniversalMetadataIdentity.Lookup,MatchedEntry>?) = size > 256
    }
    private fun matchKey(kind: String,identity: UniversalMetadataIdentity.Lookup) =
        identity.copy(title=kind+":"+identity.title.lowercase(java.util.Locale.ROOT).trim().replace(Regex("\\s+")," "))
    private fun posterSummary(m: ProviderMetadata.Metadata) = PosterRatings(m.imdbRating,m.tmdbRating,
        listOfNotNull(m.posterUrl,m.backdropUrl).mapNotNull(tv.blofy.player.data.remote.ExternalArtworkPolicy::safeUrl).distinct(),m.traktRatingPercent,m.rottenTomatoesCriticsPercent,m.rottenTomatoesAudiencePercent)
    private val resolveLocks=Array(32) { kotlinx.coroutines.sync.Mutex() }
    private val batchMutex = kotlinx.coroutines.sync.Mutex()
    private data class PendingPoster(val key: String,val kind: String,val identity: UniversalMetadataIdentity.Lookup,
        val reply: kotlinx.coroutines.CompletableDeferred<PosterRatings?>)
    private val pendingPosters = ArrayList<PendingPoster>()
    private val inFlightPosters = HashMap<String, kotlinx.coroutines.CompletableDeferred<PosterRatings?>>()
    private val batchMissAt = object : LinkedHashMap<String,Long>(128,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String,Long>?) = size>8192
    }
    private val batchScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob()+Dispatchers.IO)
    private var batchScheduled=false
    private val posterNetworkPace=kotlinx.coroutines.sync.Mutex()
    private var nextPosterNetworkAt=0L
    private var nextBatchAt=0L
    private suspend fun awaitBatchSlot() {
        val delay=nextBatchAt-android.os.SystemClock.elapsedRealtime()
        if(delay>0) kotlinx.coroutines.delay(delay)
        nextBatchAt=android.os.SystemClock.elapsedRealtime()+350L
    }
    private suspend fun awaitPosterNetworkSlot() {
        posterNetworkPace.lock()
        try {
            val wait=nextPosterNetworkAt-android.os.SystemClock.elapsedRealtime()
            if(wait>0) kotlinx.coroutines.delay(wait)
            nextPosterNetworkAt=android.os.SystemClock.elapsedRealtime()+2000L
        } finally { posterNetworkPace.unlock() }
    }
    private suspend fun batchPoster(stream: StreamEntity, identity: UniversalMetadataIdentity.Lookup): PosterRatings? {
        cachedPosterRatings(stream.key)?.let { return it }
        cachedEditionPoster(stream,identity)?.let { return it }
        if(tv.blofy.player.data.CatalogPlaybackGate.isPlaying)return null
        val reply = batchMutex.withLock {
            val old=inFlightPosters[stream.key]
            if(old!=null) return@withLock old
            if ((batchMissAt[stream.key] ?: 0L)>android.os.SystemClock.elapsedRealtime() ||
                pendingPosters.size>=64) return null
            val next=kotlinx.coroutines.CompletableDeferred<PosterRatings?>()
            inFlightPosters[stream.key]=next
            pendingPosters.add(PendingPoster(stream.key,stream.kind,identity,next))
            if(!batchScheduled) {
                batchScheduled=true
                batchScope.launch { drainPosterBatch() }
            }
            next
        }
        return reply.await()
    }
    private suspend fun drainPosterBatch() {
        try {
            kotlinx.coroutines.delay(150L)
            while(true) {
                val batch: List<PendingPoster>
                batchMutex.lock()
                try {
                    pendingPosters.removeAll { it.reply.isCancelled }
                    if(pendingPosters.isEmpty()) return
                    // Unicode titles may be long. Limit both item count and UTF-8 request size.
                    val chosen=ArrayList<PendingPoster>()
                    for(p in pendingPosters.take(12)) {
                        val candidate=chosen+p
                        if(batchBody(candidate).toByteArray(Charsets.UTF_8).size>4096) break
                        chosen.add(p)
                    }
                    if(chosen.isEmpty()) {
                        val dropped=pendingPosters.removeAt(0)
                        inFlightPosters.remove(dropped.key)
                        dropped.reply.complete(null)
                        continue
                    }
                    batch=chosen.toList()
                    pendingPosters.removeAll(batch.toSet())
                } finally { batchMutex.unlock() }
                try {
                    if(batch.any { !it.reply.isCancelled }) {
                        awaitBatchSlot()
                        if(batch.any { !it.reply.isCancelled }) requestPosterBatch(batch)
                    }
                } finally {
                    batchMutex.withLock {
                        batch.forEach {
                            if(cachedPosterRatings(it.key)==null) batchMissAt[it.key]=android.os.SystemClock.elapsedRealtime()+30_000L
                            inFlightPosters.remove(it.key)
                            it.reply.complete(null)
                        }
                    }
                }
            }
        } finally {
            batchMutex.lock()
            try {
                batchScheduled=false
                if(pendingPosters.isNotEmpty()) {
                    batchScheduled=true
                    batchScope.launch { drainPosterBatch() }
                }
            } finally { batchMutex.unlock() }
        }
    }
    private fun batchBody(batch: List<PendingPoster>): String =
        JSONObject().put("action","poster_batch").put("items",org.json.JSONArray().apply {
            batch.forEach { p -> put(JSONObject().put("kind",p.kind).put("title",p.identity.title)
                .put("year",p.identity.year).put("tmdbId",p.identity.tmdbId).put("imdbId",p.identity.imdbId).put("locale","ar")) }
        }).toString()

    private suspend fun requestPosterBatch(batch: List<PendingPoster>) {
        if(tv.blofy.player.data.CatalogPlaybackGate.isPlaying || !enabled()) return
        try {
            val request=Request.Builder().url(ENDPOINT).post(batchBody(batch).toRequestBody(mediaType))
                .header("Accept","application/json").build()
            client.newCall(request).awaitResponse().use { response ->
                val source=response.body?.source() ?: return
                if(!response.isSuccessful || source.request(32769L)) return
                val root=JSONObject(source.readUtf8())
                if(root.optString("status")!="ready") return
                val hits=root.optJSONArray("items") ?: return
                if(hits.length()!=batch.size) return
                val seen=HashSet<Int>()
                for(i in 0 until hits.length()) {
                    val hit=hits.optJSONObject(i) ?: return
                    if(hit.optInt("index",-1)!=i || !seen.add(i)) return
                }
                for(i in batch.indices) {
                    val hit=hits.getJSONObject(i)
                    if(hit.optString("status")!="hit") continue
                    val serverTtl=hit.optLong("ttlMs",0L)
                    if(serverTtl<=0L) continue
                    val result=PosterRatings(
                        hit.optDouble("imdb").takeIf { it.isFinite()&&it>0&&it<=10 },
                        hit.optDouble("tmdb").takeIf { it.isFinite()&&it>0&&it<=10 },
                        hit.optJSONArray("artwork")?.let { images ->
                            (0 until minOf(images.length(),2)).mapNotNull { index ->
                                images.optString(index).takeIf { it.length<=300 &&
                                    it.startsWith("https://image.tmdb.org/t/p/") }
                                    ?.let(tv.blofy.player.data.remote.ExternalArtworkPolicy::safeUrl)
                            }
                        }.orEmpty(), percent(hit,"traktRatingPercent") ?: rating10(hit,"trakt")?.times(10.0), percent(hit,"rottenTomatoesCriticsPercent") ?: percent(hit,"rt_critics"), percent(hit,"rottenTomatoesAudiencePercent") ?: percent(hit,"rt_audience")
                    )
                    if(!result.hasRating()&&result.artwork.isEmpty()) continue
                    // Server authorizes the remaining rating lifetime; never extend it.
                    // Artwork-bearing responses retain the existing short cache limit.
                    val ttl=MetadataPosterLifetime.bound(serverTtl,result.artwork.isNotEmpty())
                    rememberEditionPoster(batch[i].kind,batch[i].identity,result,ttl)
                    rememberPosterRatings(batch[i].key,result,ttl)
                    batch[i].reply.complete(cachedPosterRatings(batch[i].key) ?: result)
                }
            }
        } catch(cancelled: CancellationException) { throw cancelled }
        catch(_: Exception) { }
    }

    private val posterMutex = kotlinx.coroutines.sync.Mutex()
    fun cachedPosterRatings(key: String): PosterRatings? = synchronized(posterCache) {
        posterCache[key]?.takeIf { it.expires > android.os.SystemClock.elapsedRealtime() }?.value
    }
    // Only server-authorized, unexpired in-memory scores are exposed to cached filters.
    fun cachedRatingKeys(source: String, ascending: Boolean, minPercent: Double, maxPercent: Double): List<String> {
        val values = synchronized(posterCache) {
            val now = android.os.SystemClock.elapsedRealtime()
            posterCache.entries.mapNotNull { (key, entry) ->
                val value = entry.value ?: return@mapNotNull null
                if (entry.expires <= now) return@mapNotNull null
                val score = when(source) {
                    "trakt" -> value.trakt
                    "rtCritics" -> value.rtCritics
                    "rtAudience" -> value.rtAudience
                    else -> null
                } ?: return@mapNotNull null
                if (!score.isFinite() || score !in minPercent..maxPercent) null else key to score
            }
        }
        return values.sortedWith(compareBy<Pair<String,Double>> { if(ascending) it.second else -it.second }.thenBy { it.first }).map { it.first }
    }
    private fun rememberPosterRatings(key: String, value: PosterRatings?, ttl: Long) {
        if(ttl<=0)return
        synchronized(posterCache) {
            val now=android.os.SystemClock.elapsedRealtime()
            val old=posterCache[key]?.takeIf { it.expires>now }
            if(old?.value!=null && value==null)return@synchronized
            val previous=old?.value
            if(previous!=null && value!=null) {
                val retainImdb=value.imdb==null && previous.imdb!=null
                val retainTmdb=value.tmdb==null && previous.tmdb!=null
                val retainArt=value.artwork.isEmpty() && previous.artwork.isNotEmpty()
                val combined=PosterRatings(value.imdb?:previous.imdb,value.tmdb?:previous.tmdb,
                    value.artwork.ifEmpty { previous.artwork },value.trakt?:previous.trakt,value.rtCritics?:previous.rtCritics,value.rtAudience?:previous.rtAudience)
                val retainNew = (value.trakt==null && previous.trakt!=null) || (value.rtCritics==null && previous.rtCritics!=null) || (value.rtAudience==null && previous.rtAudience!=null)
                val expiry=if(retainImdb||retainTmdb||retainArt||retainNew) minOf(old!!.expires,now+ttl) else now+ttl
                posterCache[key]=RatingEntry(combined,expiry)
            } else posterCache[key]=RatingEntry(value,now+ttl)
        }
    }
    /** Only attached poster rows request metadata. A single paced lane shares the server
     * budget with details; no full catalog scans, no disk persistence of licensed scores. */
    private fun rememberEditionPoster(kind:String,identity:UniversalMetadataIdentity.Lookup,value:PosterRatings,ttl:Long) {
        if(ttl<=0)return
        synchronized(editionPosterCache) {
            val key=matchKey(kind,identity)
            val now=android.os.SystemClock.elapsedRealtime()
            val old=editionPosterCache[key]?.takeIf { it.expires>now }
            val previous=old?.value
            val merged=if(previous==null)value else PosterRatings(value.imdb?:previous.imdb,value.tmdb?:previous.tmdb,value.artwork.ifEmpty { previous.artwork },value.trakt?:previous.trakt,value.rtCritics?:previous.rtCritics,value.rtAudience?:previous.rtAudience)
            val keepsOld=previous!=null && (value.imdb==null && previous.imdb!=null || value.tmdb==null && previous.tmdb!=null || value.artwork.isEmpty() && previous.artwork.isNotEmpty() || value.trakt==null && previous.trakt!=null || value.rtCritics==null && previous.rtCritics!=null || value.rtAudience==null && previous.rtAudience!=null)
            editionPosterCache[key]=RatingEntry(merged,if(keepsOld)minOf(old!!.expires,now+ttl) else now+ttl)
        }
    }
    private fun cachedEditionPoster(stream:StreamEntity,identity:UniversalMetadataIdentity.Lookup):PosterRatings? {
        val entry=synchronized(editionPosterCache) { editionPosterCache[matchKey(stream.kind,identity)] } ?: return null
        val ttl=entry.expires-android.os.SystemClock.elapsedRealtime()
        val value=entry.value ?: return null
        if(ttl<=0)return null
        rememberPosterRatings(stream.key,value,ttl)
        return cachedPosterRatings(stream.key)
    }
    private fun cachedMatchedPoster(stream: StreamEntity, identity: UniversalMetadataIdentity.Lookup): PosterRatings? {
        cachedEditionPoster(stream,identity)?.let { return it }
        val entry = synchronized(matchedCache) { matchedCache[matchKey(stream.kind,identity)] } ?: return null
        val remaining = entry.expires - android.os.SystemClock.elapsedRealtime()
        if (remaining <= 0L) return null
        val summary = posterSummary(entry.metadata)
        if (!summary.hasRating() && summary.artwork.isEmpty()) return null
        rememberPosterRatings(stream.key,summary,remaining)
        return cachedPosterRatings(stream.key) ?: summary
    }
    /**
     * Strict local-only lookup for Home's 600 ms visibility poll.
     * Never enqueue a metadata batch or wait for the network here: posterNetwork
     * work is started separately by visiblePosterRatings after visibility/focus
     * and pacing checks. This prevents dozens of attached cards from creating
     * a request backlog when Home first renders or the user scrolls quickly.
     */
    suspend fun posterCacheOnly(stream:StreamEntity):PosterRatings? {
        if(!BuildConfig.CODE_ONLY_LOGIN || stream.kind !in setOf("movie","series"))return null
        cachedPosterRatings(stream.key)?.let { return it }
        val identity = lookupIdentity(stream,null) ?: return null
        return cachedMatchedPoster(stream,identity)
    }

    private suspend fun localDetail(stream:StreamEntity):ProviderMetadata.Metadata? = withContext(Dispatchers.IO) {
        tv.blofy.player.BlofyApp.contextOrNull()?.let { ProviderMetadataCache.read(it,stream.key) }
    }

    suspend fun posterRatings(stream: StreamEntity): PosterRatings? {
        if (!BuildConfig.CODE_ONLY_LOGIN || stream.kind !in setOf("movie","series")) return null
        cachedPosterRatings(stream.key)?.let { return it }
        val knownMiss = synchronized(posterCache) {
            posterCache[stream.key]?.let { it.value == null && it.expires > android.os.SystemClock.elapsedRealtime() } == true
        }
        if (knownMiss) return null
        val directIdentity=lookupIdentity(stream,null)
        val detail=if(directIdentity==null) kotlinx.coroutines.withTimeoutOrNull(1_500L) { localDetail(stream) } else null
        val identity=lookupIdentity(stream,detail) ?: return null
        return cachedMatchedPoster(stream,identity) ?: batchPoster(stream,identity)
    }
    // A process-wide, deliberately small admission budget. Visible cards must
    // not start a full catalog warmup or compete with active playback.
    private val visibleResolveBudget=java.util.ArrayDeque<Long>()
    private fun reserveVisibleResolve(now:Long):Boolean=synchronized(visibleResolveBudget) {
        while(visibleResolveBudget.isNotEmpty() && now-visibleResolveBudget.first>=600_000L) visibleResolveBudget.removeFirst()
        if(visibleResolveBudget.size>=24 || visibleResolveBudget.count { now-it<60_000L }>=12) false
        else { visibleResolveBudget.addLast(now);true }
    }
    suspend fun visiblePosterRatings(stream:StreamEntity,isVisible:()->Boolean):PosterRatings? {
        val known=posterRatings(stream)
        if(known?.imdb!=null && known.tmdb!=null)return known
        if(!BuildConfig.CODE_ONLY_LOGIN || !isVisible() || tv.blofy.player.data.CatalogPlaybackGate.isPlaying)return known
        return posterArtwork(stream,requireRatings=true,visibleOnly=true,stillVisible=isVisible) ?: known
    }

    private val artworkRetryAt=object:LinkedHashMap<String,Long>(128,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Long>?)=size>2048
    }
    /** A persisted rating-only hit must never prevent missing posters from recovering.
     * One shared paced lane; no extra request when the matched cache already has artwork. */
    suspend fun posterArtwork(stream:StreamEntity,requireRatings:Boolean=false,visibleOnly:Boolean=false,stillVisible:()->Boolean={true},requireArtwork:Boolean=!visibleOnly):PosterRatings? {
        fun complete(value:PosterRatings)=(!requireArtwork || value.artwork.isNotEmpty()) &&
            (!(requireRatings || visibleOnly) || value.imdb!=null && value.tmdb!=null)
        if(!BuildConfig.CODE_ONLY_LOGIN || stream.kind !in setOf("movie","series"))return null
        cachedPosterRatings(stream.key)?.takeIf(::complete)?.let { return it }
        posterMutex.lock()
        try {
            cachedPosterRatings(stream.key)?.takeIf(::complete)?.let { return it }
            val now=android.os.SystemClock.elapsedRealtime()
            if(visibleOnly && (!stillVisible() || tv.blofy.player.data.CatalogPlaybackGate.isPlaying))return cachedPosterRatings(stream.key)
            synchronized(artworkRetryAt) {
                if((artworkRetryAt[stream.key]?:0L)>now)return null
            }
            val directIdentity=lookupIdentity(stream,null)
            val detail=if(directIdentity==null) kotlinx.coroutines.withTimeoutOrNull(1_500L) { localDetail(stream) } else null
            val identity=lookupIdentity(stream,detail) ?: return null
            val local=synchronized(matchedCache) {
                matchedCache[matchKey(stream.kind,identity)]?.takeIf { it.expires>now }
            }
            if(local!=null) {
                val summary=posterSummary(local.metadata)
                if(complete(summary)) {
                    rememberPosterRatings(stream.key,summary,local.expires-now)
                    return cachedPosterRatings(stream.key)?:summary
                }
            }
            if(!enabled())return null
            if(visibleOnly && (!stillVisible() || tv.blofy.player.data.CatalogPlaybackGate.isPlaying ||
                !reserveVisibleResolve(android.os.SystemClock.elapsedRealtime())))return cachedPosterRatings(stream.key)
            awaitPosterNetworkSlot()
            if(visibleOnly && (!stillVisible() || tv.blofy.player.data.CatalogPlaybackGate.isPlaying))return cachedPosterRatings(stream.key)
            synchronized(artworkRetryAt) { artworkRetryAt[stream.key]=android.os.SystemClock.elapsedRealtime()+60_000L }
            val found=fetch(stream,detail,refreshIncomplete=true)?.let(::posterSummary)
            return cachedPosterRatings(stream.key)?:found
        } finally { posterMutex.unlock() }
    }

    private val configMutex = kotlinx.coroutines.sync.Mutex()
    @Volatile private var configUntil = 0L
    @Volatile private var providerAvailable = false
    @Volatile private var configConfirmed = false
    @Volatile private var tmdbAvailable = false

    /** A disabled provider is not a transient connection failure. */
    fun creditsMayBeAvailable(): Boolean =
        android.os.SystemClock.elapsedRealtime() >= configUntil || !configConfirmed || tmdbAvailable
    private suspend fun enabled(): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now < configUntil) return providerAvailable
        configMutex.lock()
        try {
            if (android.os.SystemClock.elapsedRealtime() < configUntil) return providerAvailable
            configConfirmed = false
            tmdbAvailable = false
            providerAvailable = try {
                val request = Request.Builder().url(ENDPOINT.substringBeforeLast('/') + "/config").get().build()
                client.newCall(request).awaitResponse().use { response ->
                    val source = response.body?.source()
                    if (!response.isSuccessful || source == null || source.request(8193L)) false
                    else {
                        val cfg = JSONObject(source.readUtf8())
                        val providers = cfg.optJSONObject("providers")
                        val active = cfg.optBoolean("enabled")
                        configConfirmed = cfg.has("enabled") && providers != null
                        tmdbAvailable = active && providers?.optBoolean("tmdb") == true
                        active && (tmdbAvailable || providers?.optBoolean("imdb") == true)
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { false }
            if (configConfirmed && !tmdbAvailable) {
                synchronized(cinemaPreviewCache) { cinemaPreviewCache.clear() }
            }
            if (MetadataConfigCachePolicy.shouldInvalidate(configConfirmed, providerAvailable)) {
                synchronized(posterCache) { posterCache.clear() }
                synchronized(matchedCache) { matchedCache.clear() }
                synchronized(editionPosterCache) { editionPosterCache.clear() }
                synchronized(seasonCache) { seasonCache.clear() }
            }
            configUntil = android.os.SystemClock.elapsedRealtime() + 30_000L
            return providerAvailable
        } finally { configMutex.unlock() }
    }

    data class Discovery(val kind: String, val title: String, val originalTitle: String?, val year: Int, val tmdbId: Int? = null)

    private data class DiscoveryEntry(val rows:List<Discovery>,val until:Long)
    private val discoveryCache=HashMap<String,DiscoveryEntry>()
    private val discoveryMutex=kotlinx.coroutines.sync.Mutex()
    suspend fun discover(kind:String,mode:String):List<Discovery> = discoveryMutex.withLock {
        if(!enabled() || !tmdbAvailable) {
            if(configConfirmed && !tmdbAvailable) discoveryCache.clear()
            return@withLock emptyList()
        }
        val key="$kind:$mode"
        val now=android.os.SystemClock.elapsedRealtime()
        discoveryCache[key]?.takeIf { it.until>now }?.let { return@withLock it.rows }
        val rows=discoverNetwork(kind,mode)
        if(rows.isNotEmpty()) discoveryCache[key]=DiscoveryEntry(rows,android.os.SystemClock.elapsedRealtime()+300_000L)
        rows
    }

    private suspend fun discoverNetwork(kind: String, mode: String): List<Discovery> = withContext(Dispatchers.IO) {
        if (kind !in setOf("movie","series") || mode !in setOf("daily","weekly","top_rated") || !enabled())
            return@withContext emptyList()
        try {
            val payload = JSONObject().put("action", "discover").put("kind",kind).put("mode",mode)
            val request = Request.Builder().url(ENDPOINT).post(payload.toString().toRequestBody(mediaType)).build()
            client.newCall(request).awaitResponse().use { response ->
                val source = response.body?.source()
                if (!response.isSuccessful || source == null || source.request(65537L)) return@withContext emptyList()
                val root = JSONObject(source.readUtf8())
                if (root.optString("status") != "ready" || root.optString("source") != "tmdb") return@withContext emptyList()
                val items = root.optJSONArray("items") ?: return@withContext emptyList()
                (0 until minOf(items.length(),20)).mapNotNull { index ->
                    val item = items.optJSONObject(index) ?: return@mapNotNull null
                    val title = text(item,"title",200) ?: return@mapNotNull null
                    val year = item.optInt("year").takeIf { it in 1888..2100 } ?: return@mapNotNull null
                    if (item.optString("kind") != kind) return@mapNotNull null
                    Discovery(kind,title,text(item,"originalTitle",200),year,item.optInt("tmdbId").takeIf { it>0 })
                }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { emptyList() }
    }

    fun lookupIdentity(stream: StreamEntity,detail: ProviderMetadata.Metadata?) =
        UniversalMetadataIdentity.forCatalog(stream.kind,stream.name,stream.year,stream.releaseDate,detail?.releaseDate,
            stream.catalogTmdbId,stream.catalogImdbId)

    fun cachedDetails(stream:StreamEntity,detail:ProviderMetadata.Metadata?=null):ProviderMetadata.Metadata? {
        val identity=lookupIdentity(stream,detail) ?: return null
        return synchronized(matchedCache) { matchedCache[matchKey(stream.kind,identity)] }
            ?.takeIf { it.expires>android.os.SystemClock.elapsedRealtime() }?.metadata
    }

    suspend fun fetch(stream: StreamEntity, detail: ProviderMetadata.Metadata? = null,refreshIncomplete:Boolean=false): ProviderMetadata.Metadata? = withContext(Dispatchers.IO) {
        if (stream.kind !in setOf("movie", "series")) return@withContext null
        val identity = lookupIdentity(stream,detail) ?: return@withContext null
        val title = identity.title
        val year = identity.year
        val key = matchKey(stream.kind,identity)
        val lock=resolveLocks[(key.hashCode() and Int.MAX_VALUE)%resolveLocks.size]
        lock.lock()
        try {
        // Another screen may already have resolved the same exact movie edition.
        // Check after acquisition, not before, to avoid duplicate central requests.
        synchronized(matchedCache) { matchedCache[key] }?.takeIf { it.expires > android.os.SystemClock.elapsedRealtime() &&
            (!refreshIncomplete || (it.metadata.imdbRating!=null && it.metadata.tmdbRating!=null && !it.metadata.posterUrl.isNullOrBlank())) }?.let {
            rememberPosterRatings(stream.key,posterSummary(it.metadata),it.expires-android.os.SystemClock.elapsedRealtime())
            return@withContext it.metadata
        }
        if (!enabled()) return@withContext null
        try {
            val body = JSONObject().put("kind", stream.kind).put("title", title).put("year", year).put("locale", "ar")
                .put("tmdbId",identity.tmdbId).put("imdbId",identity.imdbId)
            val request = Request.Builder().url(ENDPOINT).post(body.toString().toRequestBody(mediaType))
                .header("Accept", "application/json").build()
            client.newCall(request).awaitResponse().use { response ->
                if (!response.isSuccessful) return@withContext null
                val source = response.body?.source() ?: return@withContext null
                if (source.request(262145L)) return@withContext null
                val root = JSONObject(source.readUtf8())
                if (root.optString("status") != "matched") return@withContext null
                val results = root.optJSONObject("results") ?: return@withContext null
                val tmdb = results.optJSONObject("tmdb")?.takeIf { it.optInt("confidence") >= 95 }?.optJSONObject("metadata")
                val imdb = results.optJSONObject("imdb")?.takeIf { it.optInt("confidence") >= 95 }?.optJSONObject("metadata")
                val trakt = results.optJSONObject("trakt")?.takeIf { it.optInt("confidence") >= 95 }?.optJSONObject("metadata")
                val rt = results.optJSONObject("rottenTomatoes")?.takeIf { it.optInt("confidence") >= 95 }?.optJSONObject("metadata")
                if (tmdb == null && imdb == null && trakt == null && rt == null) return@withContext null
                val people = tmdb?.optJSONArray("cast")
                val cast = if (people == null) emptyList() else (0 until minOf(people.length(), 24)).mapNotNull { i ->
                    val person = people.optJSONObject(i) ?: return@mapNotNull null
                    val personName = text(person, "name", 120) ?: return@mapNotNull null
                    ProviderMetadata.Person(person.optInt("id", personName.hashCode()), personName, text(person,"character",120), image(person,"profileUrl"), person.optInt("id").takeIf { it > 0 })
                }
                val credits = tmdb?.optJSONArray("crew")
                val crew = if (credits == null) emptyList() else (0 until minOf(credits.length(), 16)).mapNotNull { i ->
                    val person = credits.optJSONObject(i) ?: return@mapNotNull null
                    val personName = text(person, "name", 120) ?: return@mapNotNull null
                    val job = text(person, "job", 80) ?: return@mapNotNull null
                    ProviderMetadata.Credit(personName, job, image(person,"profileUrl"),person.optInt("id").takeIf { it > 0 })
                }
                val tmdbTrailer=trailerKey(tmdb)
                val imdbTrailer=trailerKey(imdb)
                val officialTrailer=tmdbTrailer ?: imdbTrailer
                ProviderMetadata.Metadata(kind=stream.kind,title=title,overview=text(tmdb,"overview",5500),
                    rating=null, releaseDate=text(tmdb,"releaseDate",20),runtimeMinutes=tmdb?.optInt("runtimeMinutes")?.takeIf { it in 1..2000 },
                    genres=strings(tmdb,"genres"),countries=strings(tmdb,"countries").map { code ->
                        if(code.length == 2 && code.all(Char::isLetter)) java.util.Locale("",code.uppercase(java.util.Locale.ROOT)).getDisplayCountry(java.util.Locale.getDefault()) else code
                    },originalLanguage=text(tmdb,"originalLanguage",12),status=text(tmdb,"status",80),posterUrl=image(tmdb,"posterUrl"),backdropUrl=image(tmdb,"backdropUrl"),
                    logoUrl=image(tmdb,"logoUrl"),trailerUrl=officialTrailer?.let { "https://www.youtube.com/watch?v=$it" },cast=cast,crew=crew,imdbRating=rating(imdb),tmdbRating=rating(tmdb),
                    imdbVotes=imdb?.optLong("votes")?.takeIf { it>0 },tmdbVotes=tmdb?.optLong("votes")?.takeIf { it>0 },tmdbMatched=tmdb!=null,
                    studios=studios(tmdb,"studios"),networkLogos=studios(tmdb,"networkLogos"),
                    certification=text(tmdb,"certification",32),budgetUsd=tmdb?.optLong("budgetUsd")?.takeIf { it>0 },
                    revenueUsd=tmdb?.optLong("revenueUsd")?.takeIf { it>0 },collectionName=text(tmdb,"collectionName",160),
                    tmdbId=tmdb?.optInt("id")?.takeIf { it>0 },collectionId=tmdb?.optInt("collectionId")?.takeIf { it>0 },
                    trailerSource=if(tmdbTrailer!=null) "TMDB" else if(imdbTrailer!=null) "IMDb" else null,
                    awards=null,recommendedTmdbIds=recommendedIds(tmdb),
                     traktRatingPercent=percent(trakt,"ratingPercent") ?: rating(trakt)?.times(10.0),
                     rottenTomatoesCriticsPercent=percent(rt,"criticsPercent") ?: percent(trakt,"rt_critics"),
                     rottenTomatoesAudiencePercent=percent(rt,"audiencePercent") ?: percent(trakt,"rt_audience")).also {
                        val ttl = if(it.imdbRating != null && it.tmdbRating != null && !it.posterUrl.isNullOrBlank()) 300_000L else 45_000L
                        synchronized(matchedCache) { matchedCache[key] = MatchedEntry(it,android.os.SystemClock.elapsedRealtime()+ttl) }
                        rememberEditionPoster(stream.kind,identity,posterSummary(it),ttl)
                        rememberPosterRatings(stream.key,posterSummary(it),ttl)
                    }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
        } finally { lock.unlock() }
    }

    data class EpisodeInfo(val number: Int, val title: String?, val overview: String?, val stillUrl: String?,
        val rating: Double?, val runtimeMinutes: Int?, val airDate: String?)
    data class SeasonInfo(val number: Int, val posterUrl: String?, val name: String?, val episodes: Map<Int,EpisodeInfo>)
    data class PersonInfo(val name: String, val biography: String?, val birthday: String?, val placeOfBirth: String?, val profileUrl: String?)

    private suspend fun enrichment(payload: JSONObject,expectedSource:String="tmdb"): JSONObject? = withContext(Dispatchers.IO) {
        if (!BuildConfig.CODE_ONLY_LOGIN || !enabled() || !tmdbAvailable) return@withContext null
        try {
            val request = Request.Builder().url(ENDPOINT).post(payload.toString().toRequestBody(mediaType)).build()
            client.newCall(request).awaitResponse().use { response ->
                val source = response.body?.source() ?: return@withContext null
                if (!response.isSuccessful || source.request(262145L)) return@withContext null
                val body = JSONObject(source.readUtf8())
                if (body.optString("status") != "ready" || body.optString("source") != expectedSource) null
                else body.optJSONObject("data")
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
    }

    data class FootballMatch(val home:String,val away:String,val competition:String?,val startUtc:String,val status:String,val homeScore:Int?,val awayScore:Int?)
    data class FootballResults(val matches:List<FootballMatch>,val fetchedAt:String?,val stale:Boolean)
    suspend fun fetchFootballResults(): FootballResults? = withContext(Dispatchers.IO) {
        if (!BuildConfig.CODE_ONLY_LOGIN || !BuildConfig.INFINITY_REBUILD) return@withContext null
        try {
            val payload=JSONObject().put("action","footballResults")
            val request=Request.Builder().url(ENDPOINT).post(payload.toString().toRequestBody(mediaType)).build()
            client.newCall(request).awaitResponse().use { response ->
                val source=response.body?.source() ?: return@withContext null
                if(!response.isSuccessful || source.request(262145L)) return@withContext null
                val body=JSONObject(source.readUtf8())
                if(body.optString("status")!="ready" || body.optString("source")!="football-data.org")return@withContext null
                val data=body.optJSONObject("data") ?: return@withContext null
                val matches=data.optJSONArray("matches") ?: return@withContext null
                val status=data.optString("status")
                if(status !in listOf("ok","stale"))return@withContext null
                val items=(0 until minOf(matches.length(),150)).mapNotNull { index ->
                    val row=matches.optJSONObject(index) ?: return@mapNotNull null
                    val home=text(row,"home",120) ?: return@mapNotNull null
                    val away=text(row,"away",120) ?: return@mapNotNull null
                    val start=text(row,"startUtc",40) ?: return@mapNotNull null
                    val matchStatus=text(row,"status",30) ?: return@mapNotNull null
                    if(matchStatus !in listOf("SCHEDULED","TIMED","IN_PLAY","PAUSED","FINISHED","POSTPONED","SUSPENDED","CANCELLED","AWARDED")) return@mapNotNull null
                    fun score(key:String):Int? = if(row.isNull(key)) null else row.optInt(key,-1).takeIf{it>=0}
                    FootballMatch(home,away,text(row,"competition",120),start,matchStatus,score("homeScore"),score("awayScore"))
                }
                FootballResults(items,text(data,"fetchedAt",40),status=="stale")
            }
        } catch(c:CancellationException){throw c} catch(_:Exception){null}
    }

    data class TvmazeSeries(val title: String?, val status: String?, val premiered: String?,
        val ended: String?, val runtimeMinutes: Int?, val sourceUrl: String)
    private val tvmazeCache = object : LinkedHashMap<String, Pair<Long, TvmazeSeries>>(16,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, TvmazeSeries>>?) = size > 64
    }
    private val tvmazeLock = kotlinx.coroutines.sync.Mutex()

    suspend fun fetchTvmazeSeries(imdbId: String): TvmazeSeries? {
        if (!BuildConfig.INFINITY_REBUILD || !imdbId.matches(Regex("tt[0-9]{7,12}"))) return null
        return tvmazeLock.withLock {
            val now = android.os.SystemClock.elapsedRealtime()
            synchronized(tvmazeCache) { tvmazeCache[imdbId] }?.takeIf { it.first > now }?.let { return@withLock it.second }
            val data = enrichment(JSONObject().put("action","tvmazeSeries").put("imdbId",imdbId), "tvmaze")
                ?.takeIf { it.optString("imdbId") == imdbId } ?: return@withLock null
            val id = data.optInt("tvmazeId").takeIf { it > 0 } ?: return@withLock null
            val attribution = data.optJSONObject("attribution") ?: return@withLock null
            if (attribution.optString("name") != "TVmaze" || attribution.optString("license") != "CC BY-SA 4.0") return@withLock null
            val source = text(attribution,"url",500) ?: return@withLock null
            val uri = runCatching { java.net.URI(source) }.getOrNull() ?: return@withLock null
            if (uri.scheme != "https" || uri.host != "www.tvmaze.com" || uri.userInfo != null ||
                uri.port != -1 || !uri.path.startsWith("/shows/$id/")) return@withLock null
            val result = TvmazeSeries(text(data,"title",160),text(data,"status",80),
                text(data,"premiered",10),text(data,"ended",10),
                data.optInt("runtimeMinutes").takeIf { it in 1..600 },source)
            synchronized(tvmazeCache) { tvmazeCache[imdbId] = (android.os.SystemClock.elapsedRealtime()+3_600_000L) to result }
            result
        }
    }

    data class CinemaPreview(val clipUrl: String?, val youtubeId: String?)
    private data class CinemaPreviewEntry(val value: CinemaPreview, val expires: Long, val checkedYouTube: Boolean)
    private val cinemaPreviewCache = object : LinkedHashMap<Pair<String, Int>, CinemaPreviewEntry>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, Int>, CinemaPreviewEntry>?) = size > 64
    }
    private val cinemaPreviewLocks = Array(8) { kotlinx.coroutines.sync.Mutex() }

    suspend fun fetchCinemaPreview(kind: String, tmdbId: Int, wantYouTube: Boolean): CinemaPreview? {
        if (!BuildConfig.CODE_ONLY_LOGIN || kind !in setOf("movie", "series") || tmdbId <= 0 ||
            !enabled() || !tmdbAvailable) return null
        val identity = kind to tmdbId
        val lock = cinemaPreviewLocks[(identity.hashCode() and Int.MAX_VALUE) % cinemaPreviewLocks.size]
        return lock.withLock {
            val cached = synchronized(cinemaPreviewCache) { cinemaPreviewCache[identity] }
            if (cached != null && cached.expires > android.os.SystemClock.elapsedRealtime() &&
                (!wantYouTube || cached.value.youtubeId != null || cached.checkedYouTube)) return@withLock cached.value
            val data = enrichment(JSONObject().put("action", "cinemaPreview")
                .put("kind", kind).put("tmdbId", tmdbId).put("wantYouTube", wantYouTube), "blofy")
                ?.takeIf { it.optString("kind") == kind && it.optInt("tmdbId") == tmdbId }
            val clipUrl = CinemaPreviewSource.approvedClip(BuildConfig.ACTIVATION_BASE_URL, text(data, "clipPath", 200))
            val youtubeId = text(data, "youtubeId", 32)?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
            CinemaPreview(clipUrl, youtubeId).also {
                synchronized(cinemaPreviewCache) {
                    val lifetime = if (data == null) 45_000L else 300_000L
                    cinemaPreviewCache[identity] = CinemaPreviewEntry(it, android.os.SystemClock.elapsedRealtime() + lifetime, wantYouTube)
                }
            }
        }
    }

    suspend fun fetchAwards(kind: String, tmdbId: Int): List<ProviderMetadata.Award> {
        if (kind !in setOf("movie", "series") || tmdbId <= 0) return emptyList()
        val data = enrichment(JSONObject().put("action", "awards").put("kind", kind).put("tmdbId", tmdbId), "wikidata")
            ?.takeIf { it.optString("kind") == kind && it.optInt("tmdbId") == tmdbId } ?: return emptyList()
        val awards = data.optJSONArray("awards") ?: return emptyList()
        return (0 until minOf(awards.length(), 40)).mapNotNull { index ->
            val item = awards.optJSONObject(index) ?: return@mapNotNull null
            val name = text(item, "name", 160) ?: return@mapNotNull null
            val won = item.opt("won") as? Boolean ?: return@mapNotNull null
            ProviderMetadata.Award(name, text(item, "category", 120),
                item.optInt("year").takeIf { it in 1888..2100 }, won, "Wikidata")
        }.distinct()
    }

    private data class SeasonCacheEntry(val info:SeasonInfo,val expires:Long)
    private val seasonCache=object:LinkedHashMap<Pair<Int,Int>,SeasonCacheEntry>(16,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Pair<Int,Int>,SeasonCacheEntry>?)=size>32
    }
    private val seasonLocks=Array(8) { kotlinx.coroutines.sync.Mutex() }
    fun cachedSeason(tmdbId:Int,season:Int):SeasonInfo? = synchronized(seasonCache) {
        seasonCache[tmdbId to season]?.takeIf { it.expires>android.os.SystemClock.elapsedRealtime() }?.info
    }
    suspend fun fetchSeason(tmdbId:Int,season:Int):SeasonInfo? {
        if(tmdbId<=0 || season !in 0..500 || !enabled() || !tmdbAvailable)return null
        cachedSeason(tmdbId,season)?.let { return it }
        return seasonLocks[(tmdbId.hashCode() and Int.MAX_VALUE)%seasonLocks.size].withLock {
            cachedSeason(tmdbId,season)?.let { return@withLock it }
            fetchSeasonNetwork(tmdbId,season)?.also { found ->
                if(found.episodes.isNotEmpty()) synchronized(seasonCache) {
                    seasonCache[tmdbId to season]=SeasonCacheEntry(found,android.os.SystemClock.elapsedRealtime()+45_000L)
                }
            }
        }
    }
    private suspend fun fetchSeasonNetwork(tmdbId: Int, season: Int): SeasonInfo? {
        if (tmdbId <= 0 || season !in 0..500) return null
        val d = enrichment(JSONObject().put("action","season").put("tmdbId",tmdbId).put("season",season)) ?: return null
        if (d.optInt("tmdbId") != tmdbId || d.optInt("season",-1) != season) return null
        val episodes = d.optJSONArray("episodes")
        val items = if (episodes == null) emptyMap() else (0 until minOf(episodes.length(),200)).mapNotNull { i ->
            val e = episodes.optJSONObject(i) ?: return@mapNotNull null
            val number = e.optInt("episode").takeIf { it > 0 } ?: return@mapNotNull null
            number to EpisodeInfo(number,text(e,"title",200),text(e,"overview",700),image(e,"stillUrl"),
                rating(e),e.optInt("runtimeMinutes").takeIf { it in 1..2000 },text(e,"airDate",20))
        }.toMap()
        return SeasonInfo(season,image(d,"posterUrl"),text(d,"name",120),items)
    }

    data class CollectionPart(val id: Int,val title: String,val originalTitle: String?,val year: Int,val posterUrl: String?)
    data class CollectionInfo(val id: Int,val name: String?,val parts: List<CollectionPart>)
    suspend fun fetchCollection(id: Int): CollectionInfo? {
        if(id<=0)return null
        val data=enrichment(JSONObject().put("action","collection").put("tmdbId",id)) ?: return null
        if(data.optInt("id")!=id)return null
        val parts=data.optJSONArray("parts") ?: return null
        return CollectionInfo(id,text(data,"name",160),(0 until minOf(parts.length(),60)).mapNotNull { i ->
            val p=parts.optJSONObject(i) ?: return@mapNotNull null
            val partId=p.optInt("id").takeIf { it>0 } ?: return@mapNotNull null
            val title=text(p,"title",200) ?: return@mapNotNull null
            val year=p.optInt("year").takeIf { it in 1888..2100 } ?: return@mapNotNull null
            CollectionPart(partId,title,text(p,"originalTitle",200),year,image(p,"posterUrl"))
        }.distinctBy { it.id })
    }

    suspend fun fetchPerson(tmdbId: Int): PersonInfo? {
        if (tmdbId <= 0) return null
        val d = enrichment(JSONObject().put("action","person").put("tmdbId",tmdbId)) ?: return null
        if (d.optInt("id") != tmdbId) return null
        return PersonInfo(text(d,"name",120) ?: return null,text(d,"biography",5000),
            text(d,"birthday",20),text(d,"placeOfBirth",200),image(d,"profileUrl"))
    }

    /** Overlay is transient: server licensing can be changed without leaving persistent licensed fields behind. */
    fun overlay(base: ProviderMetadata.Metadata?, extra: ProviderMetadata.Metadata): ProviderMetadata.Metadata =
        extra.copy(title=base?.title?.takeIf(String::isNotBlank) ?: extra.title,overview=extra.overview ?: base?.overview,rating=base?.rating,
            releaseDate=extra.releaseDate ?: base?.releaseDate,runtimeMinutes=extra.runtimeMinutes ?: base?.runtimeMinutes,
            genres=extra.genres.ifEmpty { base?.genres.orEmpty() },posterUrl=extra.posterUrl ?: base?.posterUrl,
            backdropUrl=extra.backdropUrl ?: base?.backdropUrl,logoUrl=extra.logoUrl ?: base?.logoUrl,trailerUrl=extra.trailerUrl,
            imdbRating=extra.imdbRating ?: base?.imdbRating,tmdbRating=extra.tmdbRating ?: base?.tmdbRating,
             traktRatingPercent=extra.traktRatingPercent ?: base?.traktRatingPercent,
             rottenTomatoesCriticsPercent=extra.rottenTomatoesCriticsPercent ?: base?.rottenTomatoesCriticsPercent,
             rottenTomatoesAudiencePercent=extra.rottenTomatoesAudiencePercent ?: base?.rottenTomatoesAudiencePercent,
            imdbVotes=if(extra.imdbRating!=null) extra.imdbVotes else base?.imdbVotes,
            tmdbVotes=if(extra.tmdbRating!=null) extra.tmdbVotes else base?.tmdbVotes,
            cast=if(extra.tmdbMatched) extra.cast else base?.cast.orEmpty(),
            crew=if(extra.tmdbMatched) extra.crew else base?.crew.orEmpty(),
            countries=if(extra.tmdbMatched) extra.countries else base?.countries.orEmpty(),originalLanguage=extra.originalLanguage ?: base?.originalLanguage,status=extra.status ?: base?.status,networks=base?.networks.orEmpty())
}

/** A failed config request is not an authoritative provider shutdown. Keep only
 * already valid, unexpired cache entries; never extend a provider's licensed TTL. */
internal object MetadataConfigCachePolicy {
    fun shouldInvalidate(confirmed: Boolean, available: Boolean): Boolean = confirmed && !available
}

/** Only rating-only batch results may use the server-issued remaining 24h TTL. */
internal object MetadataPosterLifetime {
    fun bound(serverTtl:Long,hasArtwork:Boolean):Long =
        serverTtl.coerceIn(0L,if(hasArtwork) 300_000L else 86_400_000L)
}
