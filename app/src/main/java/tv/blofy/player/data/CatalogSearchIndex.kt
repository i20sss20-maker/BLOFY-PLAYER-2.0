package tv.blofy.player.data

import android.content.Context
import tv.blofy.player.data.local.BlofyDao

/** Index readiness is scoped to the committed catalog revision, not a permanent flag. */
object CatalogSearchIndex {
    private const val PREFS = "blofy_search_index"
    private const val READY_PREFIX = "v16_verified_epoch_"

    fun isReady(context: Context, providerId: String): Boolean {
        val epoch = CatalogSyncState.lastUpdatedAt(context,providerId)
        return epoch > 0L && context.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
            .getLong(READY_PREFIX+providerId,0L) == epoch
    }

    suspend fun ensureReady(context: Context, dao: BlofyDao, providerId: String) {
        val epoch = CatalogSyncState.lastUpdatedAt(context,providerId)
        check(epoch > 0L && CatalogSyncState.isReady(context,providerId)) { "Catalog not committed" }
        if (isReady(context,providerId)) return
        dao.verifyAndRepairSearchIndex(providerId)
        check(CatalogSyncState.lastUpdatedAt(context,providerId)==epoch) { "Catalog changed during index verification" }
        check(context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit()
            .putLong(READY_PREFIX+providerId,epoch).commit()) { "Unable to persist search readiness" }
    }
}
