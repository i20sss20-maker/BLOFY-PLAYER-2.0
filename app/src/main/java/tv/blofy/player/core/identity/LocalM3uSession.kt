package tv.blofy.player.core.identity

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.blofy.player.BuildConfig
import tv.blofy.player.data.CatalogSyncState
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.ProviderEntity
import java.util.UUID

/** Independent local playlist selection. Never treats a playlist as a BLOFY subscription. */
internal object LocalM3uSession {
    private const val PREFS = "blofy_local_m3u_selection"
    private const val KEY = "provider_id"

    fun idFor(url: String): String = "m3u-" + UUID.nameUUIDFromBytes(url.toByteArray(Charsets.UTF_8))
    fun canSelect(context: Context): Boolean = BuildConfig.CODE_ONLY_LOGIN &&
        !StreamCodeSession.isClaimed(context) && !NativeExternalCatalogSession.hasStaged(context)

    fun matches(row: ProviderEntity?): Boolean = row != null &&
        row.id.startsWith("m3u-") && row.providerType.equals("m3u", true)

    fun hint(context: Context): String? = if (canSelect(context))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?.takeIf { it.startsWith("m3u-") } else null

    suspend fun activeId(context: Context): String? = withContext(Dispatchers.IO) {
        val id = hint(context) ?: return@withContext null
        val dao = BlofyDatabase.get(context.applicationContext).dao()
        id.takeIf {
            matches(dao.provider(id)) && dao.activeProviderId() == id &&
                CatalogSyncState.isReady(context, id) && dao.hasCatalog(id)
        }
    }

    suspend fun rememberCommitted(context: Context, providerId: String) = withContext(Dispatchers.IO) {
        check(canSelect(context))
        val dao = BlofyDatabase.get(context.applicationContext).dao()
        check(matches(dao.provider(providerId)) && dao.activeProviderId() == providerId &&
            CatalogSyncState.isReady(context, providerId) && dao.hasCatalog(providerId))
        check(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, providerId).commit())
    }

    suspend fun signOut(context: Context) = withContext(Dispatchers.IO) {
        val id = hint(context)
        check(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).commit())
        if (id != null) {
            val dao = BlofyDatabase.get(context.applicationContext).dao()
            if (matches(dao.provider(id))) dao.deactivateProvider(id)
        }
    }
}
