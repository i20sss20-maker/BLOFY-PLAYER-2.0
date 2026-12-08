package tv.blofy.player.data.metadata

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tv.blofy.player.data.local.ProviderEntity
import tv.blofy.player.data.local.StreamEntity

/**
 * Refreshes metadata for opened details or a small visible-poster warm-up.
 * Per-title cache/locks and the 12-hour freshness window prevent duplicate
 * network calls. The catalog caller separately bounds overall concurrency.
 */
internal object ProviderDetailsRepository {
    data class Result(val metadata: ProviderMetadata.Metadata?, val failed: Boolean = false)
    private val locks = Array(16) { Mutex() }
    private const val FRESH_FOR_MS = 12 * 60 * 60 * 1000L

    suspend fun freshLocal(context:Context,stream:StreamEntity):Result? {
        val cached=ProviderMetadataCache.read(context,stream.key) ?: return null
        val age=System.currentTimeMillis()-ProviderMetadataCache.lastDetailFetch(context,stream.key)
        if(age !in 0 until FRESH_FOR_MS)return null
        if(stream.kind=="series") {
            if(cached.releaseDate.isNullOrBlank() && UniversalMetadataIdentity.forContent(
                    stream.kind,stream.name,stream.year,stream.releaseDate,null)==null && age>=60_000L)return null
            val dao=tv.blofy.player.data.local.BlofyDatabase.get(context.applicationContext).dao()
            if(dao.episodeSnapshot(stream.providerId,stream.remoteId).isEmpty())return null
        }
        return Result(cached)
    }

    suspend fun refresh(context: Context, provider: ProviderEntity, stream: StreamEntity, force: Boolean = false): Result {
        if (!provider.providerType.equals("xtream", true) || stream.remoteId.isBlank())
            return Result(ProviderMetadataCache.read(context, stream.key))
        return locks[(stream.key.hashCode() and Int.MAX_VALUE) % locks.size].withLock {
            val cached = ProviderMetadataCache.read(context, stream.key)
            val age = System.currentTimeMillis() - ProviderMetadataCache.lastDetailFetch(context, stream.key)
            if (!force && age in 0 until FRESH_FOR_MS) freshLocal(context,stream)?.let { return@withLock it }
            try {
                val fetched = if (stream.kind == "series") XtreamMetadataFallback.fetchSeries(provider, stream)
                    else XtreamMetadataFallback.fetchMovie(provider, stream)
                // An absent response is not a successful refresh. In particular,
                // do not stamp an old partial cache as fresh for another 12 hours.
                if(fetched==null) return@withLock Result(cached,failed=true)
                // A partial provider response must not discard useful cached cast or story.
                val merged = fetched?.let {
                    it.copy(overview = it.overview?.takeIf(String::isNotBlank) ?: cached?.overview,
                        cast = XtreamMetadataFallback.mergePeople(it.cast + cached?.cast.orEmpty()),
                        crew = it.crew.ifEmpty { cached?.crew.orEmpty() },
                        rating = it.rating ?: cached?.rating,
                        posterUrl = it.posterUrl ?: cached?.posterUrl,
                        backdropUrl = it.backdropUrl ?: cached?.backdropUrl,
                        logoUrl = it.logoUrl ?: cached?.logoUrl,
                        trailerUrl = it.trailerUrl ?: cached?.trailerUrl,
                        releaseDate = it.releaseDate ?: cached?.releaseDate,
                        runtimeMinutes = it.runtimeMinutes ?: cached?.runtimeMinutes,
                        genres = it.genres.ifEmpty { cached?.genres.orEmpty() },
                        countries = it.countries.ifEmpty { cached?.countries.orEmpty() },
                        networks = it.networks.ifEmpty { cached?.networks.orEmpty() },
                        originalLanguage = it.originalLanguage ?: cached?.originalLanguage,
                        status = it.status ?: cached?.status)
                } ?: cached
                ProviderMetadataCache.write(context, provider.id, stream.key, merged)
                ProviderMetadataCache.markDetailFetched(context, stream.key, provider.id)
                Result(merged)
            } catch (_: TimeoutCancellationException) {
                Result(cached, failed = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Result(cached, failed = true)
            }
        }
    }
}
