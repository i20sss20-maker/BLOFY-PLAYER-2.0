package tv.blofy.player.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tv.blofy.player.BuildConfig
import tv.blofy.player.core.identity.ExternalStreamConnectStore
import tv.blofy.player.core.identity.StreamCodeSession
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.preparation.CatalogLoadPersistence
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import android.os.SystemClock

/** Exit foreground sync only after a fully validated nonempty section. */
internal class FirstCatalogSectionReady : CancellationException("First catalog section committed")

/** Continue only missing sections, off-screen, without replacing completed rows. */
internal object InitialCatalogContinuation {
    private const val PREFS="blofy_initial_catalog_continuation_v1"
    private fun prefs(context:Context)=context.applicationContext.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
    private fun scope(context:Context,id:String):String? {
        val value=if(id==StreamCodeSession.providerId) StreamCodeSession.token(context)
            else ExternalStreamConnectStore.loadStaged(context)?.takeIf { it.providerId==id }?.let {
                it.credentials.host.toString()+"\n"+it.credentials.username+"\n"+it.credentials.password
            }
        return value?.let { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { b -> "%02x".format(b) } }
    }
    fun pending(context:Context,id:String):Boolean =
        prefs(context).getStringSet("remaining:"+id,emptySet()).orEmpty().isNotEmpty()
    fun matches(context:Context,id:String):Boolean =
        runCatching { scope(context,id)?.let { it==prefs(context).getString("scope:"+id,null) }==true }.getOrDefault(false)
    fun remaining(context:Context,id:String):Set<String> =
        prefs(context).getStringSet("remaining:"+id,emptySet()).orEmpty().toSet()
    fun save(context:Context,id:String,completed:Set<String>) {
        val owner=checkNotNull(scope(context,id)) { "Import authorization unavailable" }
        check(prefs(context).edit().putString("scope:"+id,owner)
            .putStringSet("remaining:"+id,FirstImportCheckpoint.sections.toSet()-completed).commit())
    }
    fun attempt(context:Context,id:String,kind:String):Int {
        val p=prefs(context);val key="attempt:"+id+":"+kind
        val previous=p.getInt(key,0)
        check(p.edit().putInt(key,(previous+1).coerceAtMost(5)).commit())
        return previous
    }
    fun done(context:Context,id:String,kind:String) {
        check(prefs(context).edit().putStringSet("remaining:"+id,remaining(context,id)-kind).remove("attempt:"+id+":"+kind).commit())
    }
    fun clear(context:Context,id:String) {
        val edit=prefs(context).edit().remove("scope:"+id).remove("remaining:"+id)
        FirstImportCheckpoint.sections.forEach { edit.remove("attempt:"+id+":"+it) };edit.apply()
    }
    fun enqueue(context:Context,id:String) {
        if(!BuildConfig.CODE_ONLY_LOGIN || !pending(context,id))return
        val work=OneTimeWorkRequestBuilder<InitialCatalogContinuationWorker>()
            .setInputData(workDataOf("provider_id" to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresStorageNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            "blofy-initial-continuation:"+id,ExistingWorkPolicy.KEEP,work)
    }
}

class InitialCatalogContinuationWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params) {
    override suspend fun doWork():Result=withContext(Dispatchers.IO) {
        val app=applicationContext
        val id=inputData.getString("provider_id") ?: return@withContext Result.failure()
        if(!InitialCatalogContinuation.pending(app,id))return@withContext Result.success()
        if(!InitialCatalogContinuation.matches(app,id))return@withContext Result.success()
        // The first section intentionally opens Home early. Blocking this worker
        // whenever Home is visible leaves the remaining sections absent until
        // the viewer exits the app. Permit one staged section at a time while
        // browsing, but still yield to actual playback (including live preview).
        if(CatalogPlaybackGate.isPlaying)
            return@withContext Result.retry()
        try {
            CatalogLoadPersistence.withProviderLock(id) {
                val started=SystemClock.elapsedRealtime()
                val dao=BlofyDatabase.get(app).dao()
                val provider=dao.provider(id) ?: return@withProviderLock Result.success()
                if(!CatalogSyncState.isReady(app,id) || dao.activeProviderId()!=id)
                    return@withProviderLock Result.success()
                for(kind in FirstImportCheckpoint.sections.filter { it in InitialCatalogContinuation.remaining(app,id) }) {
                    if(!InitialCatalogContinuation.matches(app,id)||dao.activeProviderId()!=id)return@withProviderLock Result.success()
                    if(CatalogPlaybackGate.isPlaying || SystemClock.elapsedRealtime()-started>6*60_000L)return@withProviderLock Result.retry()
                    // A crash after the atomic publication but before recording the checkpoint
                    // must not cause a completed section to be overwritten.
                    if(dao.catalogCountAll(id,kind)>0) {
                        InitialCatalogContinuation.done(app,id,kind)
                        continue
                    }
                    val stageId="initial-"+UUID.nameUUIDFromBytes((id+":"+kind).toByteArray()).toString()
                    val staged=provider.copy(id=stageId,enabled=false)
                    dao.discardStagedCatalog(stageId)
                    dao.upsertProvider(staged)
                    try {
                        val external=ExternalStreamConnectStore.loadStaged(app)?.takeIf { it.providerId==id }
                        val manager=if(external!=null) PlaylistManager.forExternal(external.credentials,dao)
                            else PlaylistManager.forProvider(app,provider,dao)
                        suspend fun progress(percent:Int) {
                            if(CatalogPlaybackGate.isPlaying)throw PlaybackInProgressException()
                        }
                        suspend fun fetch(segmented:Boolean):Int=when(kind) {
                            "live" -> manager.syncLive(staged,recoverByCategory=segmented,onProgress=::progress)
                            "movie" -> manager.syncVod(staged,recoverByCategory=segmented,onProgress=::progress)
                            else -> manager.syncSeries(staged,recoverByCategory=segmented,onProgress=::progress)
                        }
                        val attempt=InitialCatalogContinuation.attempt(app,id,kind)
                        val finished=withTimeoutOrNull((8*60_000L-(SystemClock.elapsedRealtime()-started)).coerceIn(1L,6*60_000L)) {
                            try { fetch(attempt%2==1) }
                            catch(c:CancellationException){throw c}
                            catch(e:Exception) {
                                if(attempt%2==0 && CatalogSectionRetry.isRecoverableForSegmentation(e)) fetch(true) else throw e
                            }
                        } ?: continue
                        if(CatalogPlaybackGate.isPlaying)return@withProviderLock Result.retry()
                        if(!InitialCatalogContinuation.matches(app,id))return@withProviderLock Result.success()
                        dao.publishInitialCatalogSection(stageId,provider,kind) {
                            InitialCatalogContinuation.matches(app,id) && !CatalogPlaybackGate.isPlaying
                        }
                        InitialCatalogContinuation.done(app,id,kind)
                        CatalogSyncState.markCatalogCommitted(app,id)
                    } catch(c:CancellationException) { throw c }
                    catch(e:Exception) {
                        android.util.Log.w("BlofyCatalogContinuation","section_pending:"+kind+":"+e.javaClass.simpleName)
                    } finally {
                        withContext(NonCancellable) { dao.discardStagedCatalog(stageId) }
                    }
                    // WorkManager's ordinary time budget is bounded. Continue the next
                    // section on the next run, not in an unbounded foreground loop.
                }
                if(InitialCatalogContinuation.pending(app,id))return@withProviderLock Result.retry()
                InitialCatalogContinuation.clear(app,id)
                Result.success()
            }
        } catch(_:PlaybackInProgressException) { Result.retry() }
        catch(c:CancellationException){throw c}
        catch(_:Exception){Result.retry()}
    }
}
