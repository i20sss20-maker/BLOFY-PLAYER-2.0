package tv.blofy.player.core.identity

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tv.blofy.player.data.CatalogSyncState
import tv.blofy.player.data.InitialCatalogContinuation
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.ui.login.StartupEntryState

/** Each saved selection owns its own existing catalog. The legacy paid catalog has
 * a single fixed identity, so never let a second paid account overwrite it. */
internal object SavedStreamPlaylists {
    enum class Kind { PAID, EXTERNAL, M3U }
    data class Entry(val id:String,val kind:Kind,val name:String,val active:Boolean)
    private val gate=Mutex()
    fun hasParkedPaid(context:Context)=StreamCodeSession.hasParkedToken(context)
    fun hasSaved(context:Context)=hasParkedPaid(context) ||
        ExternalStreamConnectStore.parkedIds(context).isNotEmpty() || LocalM3uSession.savedIds(context).isNotEmpty()
    suspend fun list(context:Context):List<Entry> = withContext(Dispatchers.IO) {
        val dao=BlofyDatabase.get(context).dao()
        val active=dao.activeProviderId()
        val result=ArrayList<Entry>()
        val paid=StreamCodeSession.isClaimed(context)
        if(paid || hasParkedPaid(context)) {
            if(dao.provider(StreamCodeSession.providerId)!=null)
                result.add(Entry(StreamCodeSession.providerId,Kind.PAID,"BLOFY STREAM",paid && active==StreamCodeSession.providerId))
        }
        val ext=ExternalStreamConnectStore.loadStaged(context)
        val externalIds=(ExternalStreamConnectStore.parkedIds(context)+listOfNotNull(ext?.providerId)).distinct()
        externalIds.forEachIndexed { i,id ->
            val profile=if(ext?.providerId==id) ext else ExternalStreamConnectStore.parked(context,id)
            // Credentials are committed before the first import; a missing
            // provider row must not hide an otherwise recoverable saved account.
            if(profile!=null)
                result.add(Entry(id,Kind.EXTERNAL,"Xtream ${i+1}",id==active && ext?.providerId==id && !paid))
        }
        val m3u=LocalM3uSession.hint(context)
        (LocalM3uSession.savedIds(context)+listOfNotNull(m3u)).distinct().forEachIndexed { i,id ->
            val row=dao.provider(id)
            if(LocalM3uSession.matches(row))
                result.add(Entry(id,Kind.M3U,row?.name?.take(80)?.ifBlank { "M3U ${i+1}" } ?: "M3U ${i+1}",id==active && id==m3u))
        }
        result
    }
    private suspend fun parkCurrent(context:Context) {
        val dao=BlofyDatabase.get(context).dao()
        when {
            StreamCodeSession.isClaimed(context)->{
                check(StreamCodeSession.token(context)!=null)
                StreamCodeSession.park(context)
                dao.deactivateProvider(StreamCodeSession.providerId)
            }
            NativeExternalCatalogSession.hasStaged(context)->NativeExternalCatalogSession.park(context)
            LocalM3uSession.hint(context)!=null->LocalM3uSession.park(context)
        }
        dao.disableAllProviders()
        StartupEntryState.clear(context)
    }
    suspend fun beginAdd(context:Context)=gate.withLock {
        withContext(Dispatchers.IO+NonCancellable) { parkCurrent(context) }
    }
    private fun resumePendingSections(context:Context,id:String) {
        // Work scheduling is best effort: never undo a verified account switch
        // because WorkManager is temporarily unavailable.
        try { InitialCatalogContinuation.enqueue(context,id) }
        catch(error:Exception) {
            android.util.Log.w("BlofySavedPlaylists","continuation_schedule_failed:"+error.javaClass.simpleName)
        }
    }
    suspend fun readyForHome(context:Context,id:String):Boolean=withContext(Dispatchers.IO) {
        val dao=BlofyDatabase.get(context).dao()
        dao.activeProviderId()==id && CatalogSyncState.isReady(context,id) && dao.hasCatalog(id)
    }
    suspend fun select(context:Context,entry:Entry):Boolean=gate.withLock {
        withContext(Dispatchers.IO) {
            val dao=BlofyDatabase.get(context).dao()
            val current=list(context).firstOrNull { it.id==entry.id && it.kind==entry.kind } ?: return@withContext false
            val ready=CatalogSyncState.isReady(context,current.id) && dao.hasCatalog(current.id)
            // Paid and external libraries can resume via authenticated login.
            // Never select an incomplete M3U catalogue without its import flow.
            if(!ready && current.kind==Kind.M3U)return@withContext false
            if(current.kind==Kind.EXTERNAL && !NativeExternalCatalogSession.qaEnabled(context))return@withContext false
            if(current.active) {
                if(ready) resumePendingSections(context,current.id)
                return@withContext true
            }
            // A staged import may have failed before it was ever archived.
            // Resume the exact already-selected credential without parking it again.
            if(current.kind==Kind.EXTERNAL && !StreamCodeSession.isClaimed(context) &&
                ExternalStreamConnectStore.loadStaged(context)?.providerId==current.id &&
                dao.activeProviderId()==null) return@withContext true
            // Verify the target before parking a working subscription. A timeout
            // is not permission to switch to an unverified paid/external account.
            val allowed=when(current.kind) {
                Kind.PAID -> StreamCodeSession.parkedToken(context)?.let { StreamCodeClient.verifySession(it) }==true
                Kind.EXTERNAL -> ExternalStreamConnectStore.parked(context,current.id)?.let {
                    ExternalStreamConnectVerifier.verify(it.credentials).status==ExternalStreamConnectVerifier.Status.ACTIVE
                }==true
                Kind.M3U -> LocalM3uSession.matches(dao.provider(current.id)) && current.id in LocalM3uSession.savedIds(context)
            }
            if(!allowed)return@withContext false
            withContext(NonCancellable) {
                parkCurrent(context)
                try {
                    when(current.kind) {
                        Kind.PAID -> {
                            StreamCodeSession.restoreParked(context)
                            dao.activateExistingProvider(current.id)
                            StreamCodeSession.forgetParked(context)
                        }
                        Kind.EXTERNAL -> {
                            ExternalStreamConnectStore.restoreParked(context,current.id)
                            if(ready) {
                                dao.activateExistingProvider(current.id)
                                ExternalStreamConnectStore.forgetParked(context,current.id)
                            } else {
                                // Resume must import into a disabled provider. Keep the
                                // archived credential until the import is committed.
                                dao.deactivateProvider(current.id)
                            }
                        }
                        Kind.M3U -> LocalM3uSession.restoreParked(context,current.id)
                    }
                    if(current.kind==Kind.EXTERNAL && !ready) {
                        check(dao.activeProviderId()==null &&
                            ExternalStreamConnectStore.loadStaged(context)?.providerId==current.id)
                    } else check(dao.activeProviderId()==current.id)
                    if(ready) resumePendingSections(context,current.id)
                    true
                } catch(error:Exception) {
                    // Fail closed: archived sessions are still recoverable through
                    // the login's saved-playlists picker; never leave a mismatched
                    // credential and active provider combination.
                    runCatching { parkCurrent(context) }
                    dao.disableAllProviders()
                    StartupEntryState.clear(context)
                    throw error
                }
            }
        }
    }
}
