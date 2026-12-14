package tv.own.owntv.core.parser

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import tv.own.owntv.core.database.dao.CategoryDao
import tv.own.owntv.core.database.dao.ChannelDao
import tv.own.owntv.core.database.dao.MovieDao
import tv.own.owntv.core.database.dao.SeriesDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.entity.CategoryEntity
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.model.SourceType
import java.io.IOException

/**
 * Stages a new paid catalogue using native normalized DAO insertions.
 * A caller must use an isolated staging database, not the active database.
 * No profile link, default source, resync job or activation is created here.
 * Deliberately test-tree only until protected playback and crash-safe
 * promotion of the staged catalogue are integrated.
 */
internal class BlofyNativeCatalogStaging(
    private val sources: SourceDao,
    private val categories: CategoryDao,
    private val channels: ChannelDao,
    private val movies: MovieDao,
    private val series: SeriesDao,
) {
    data class Prepared(val sourceId:Long,val liveRows:Long,val movieRows:Long,val seriesRows:Long)

    suspend fun prepare(bearer:String, label:String, checkAccount:suspend ()->Boolean):Prepared {
        require(label.isNotBlank() && label.length<=80 && label.none{it.isISOControl()})
        check(checkAccount()) {"Subscription unavailable"}
        val reader=BlofyProtectedCatalogReader(bearer)
        val draft=SourceEntity(name=label,type=SourceType.M3U,
            url=BlofyPaidRoutes.playlist(bearer).toString(),
            syncLive=false,syncMovies=false,syncSeries=false)
        val id=sources.insert(draft)
        require(id>0)
        val staged=draft.copy(id=id)
        var ready=false
        try {
            suspend fun categoryMap(action:BlofyPaidRoutes.Action,type:MediaType):Map<String,Long> {
                val rows=reader.categories(action)
                if(rows.size>20_000)throw IOException("Too many categories")
                val result=HashMap<String,Long>(rows.size)
                rows.chunked(300).forEachIndexed{batch,chunk->
                    val entities=chunk.mapIndexed{i,category->CategoryEntity(sourceId=id,mediaType=type,
                        name=category.name,remoteId=category.id,sortOrder=batch*300+i)}
                    val inserted=categories.insertAll(entities)
                    if(inserted.size!=chunk.size||inserted.any{it<=0})throw IOException("Category staging failed")
                    chunk.zip(inserted).forEach{(row,local)->result[row.id]=local}
                }
                return result
            }
            suspend fun <T> flush(buffer:MutableList<T>,insert:suspend(List<T>)->Unit) {
                if(buffer.isNotEmpty()){
                    insert(buffer.toList())
                    buffer.clear()
                }
            }
            val liveCategories=categoryMap(BlofyPaidRoutes.Action.LIVE_CATEGORIES,MediaType.LIVE)
            val liveBatch=ArrayList<ChannelEntity>(300)
            var liveOrder=0
            val liveCount=reader.streamLive(null){row->
                liveBatch.add(ChannelEntity(sourceId=id,categoryId=liveCategories[row.categoryId],
                    name=row.name,logoUrl=row.icon,streamUrl=BlofyPaidRoutes.scopedMedia(
                        BlofyPaidRoutes.Media.LIVE,row.streamId,"ts",bearer).toString(),
                    epgChannelId=row.epgChannelId,number=row.num,remoteId=row.streamId,
                    sortOrder=liveOrder++,catchup=false,catchupDays=0,directSource=null))
                if(liveBatch.size>=300)flush(liveBatch,channels::insertAll)
            }
            flush(liveBatch,channels::insertAll)
            if(liveCategories.isNotEmpty()&&liveCount==0L)throw IOException("Incomplete live catalogue")
            check(checkAccount()) {"Subscription unavailable"}

            val movieCategories=categoryMap(BlofyPaidRoutes.Action.MOVIE_CATEGORIES,MediaType.MOVIE)
            val movieBatch=ArrayList<MovieEntity>(300)
            var movieOrder=0
            val movieCount=reader.streamMovies(null){row->
                movieBatch.add(MovieEntity(sourceId=id,categoryId=movieCategories[row.categoryId],
                    name=row.name,posterUrl=row.icon,rating=row.rating,plot=row.plot,
                    streamUrl=BlofyPaidRoutes.scopedMedia(BlofyPaidRoutes.Media.MOVIE,
                        row.streamId,row.containerExt?:"mp4",bearer).toString(),
                    containerExt=row.containerExt,remoteId=row.streamId,addedAt=epochMs(row.added),sortOrder=movieOrder++))
                if(movieBatch.size>=300)flush(movieBatch,movies::insertAll)
            }
            flush(movieBatch,movies::insertAll)
            if(movieCategories.isNotEmpty()&&movieCount==0L)throw IOException("Incomplete movie catalogue")
            check(checkAccount()) {"Subscription unavailable"}

            val seriesCategories=categoryMap(BlofyPaidRoutes.Action.SERIES_CATEGORIES,MediaType.SERIES)
            val seriesBatch=ArrayList<SeriesEntity>(300)
            var seriesOrder=0
            val seriesCount=reader.streamSeries(null){row->
                seriesBatch.add(SeriesEntity(sourceId=id,categoryId=seriesCategories[row.categoryId],
                    name=row.name,posterUrl=row.cover,year=row.year,rating=row.rating,plot=row.plot,
                    remoteId=row.seriesId,addedAt=epochMs(row.added),sortOrder=seriesOrder++))
                if(seriesBatch.size>=300)flush(seriesBatch,series::insertSeries)
            }
            flush(seriesBatch,series::insertSeries)
            if(seriesCategories.isNotEmpty()&&seriesCount==0L)throw IOException("Incomplete series catalogue")
            if(liveCount+movieCount+seriesCount==0L)throw IOException("Empty catalogue")
            check(checkAccount()) {"Subscription unavailable"}
            // Count streamed accepted rows, not necessarily distinct database rows.
            ready=true
            return Prepared(id,liveCount,movieCount,seriesCount)
        }finally{
            if(!ready)withContext(NonCancellable){sources.delete(staged)}
        }
    }
    private fun epochMs(value:Long?):Long?=when(value){
        null->null
        in 1_000_000_000L..4_102_444_800L->value*1000L
        in 1_000_000_000_000L..4_102_444_800_000L->value
        else->null
    }
}
