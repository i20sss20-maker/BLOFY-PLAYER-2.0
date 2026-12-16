package tv.blofy.player.core.playback

import tv.blofy.player.data.local.BlofyDao
import tv.blofy.player.data.local.StreamEntity

/** Small categories use RAM; large categories retain full numbering in SQLite.
 * No network requests or extra player sessions are opened here. */
class SmartZappingCoordinator(private val dao: BlofyDao) {
    suspend fun warm(providerId: String, categoryId: String?) {
        if (providerId.isBlank() || SmartZappingCache.isFresh(providerId, categoryId)) return
        val items = dao.liveNavigationPage(providerId,categoryId,0,SmartZappingCache.MAX_CHANNELS_PER_CATEGORY+1)
        if (items.size <= SmartZappingCache.MAX_CHANNELS_PER_CATEGORY) SmartZappingCache.put(providerId,categoryId,items)
    }

    private suspend fun total(providerId: String, categoryId: String?): Int =
        if (categoryId == null) dao.catalogCountAll(providerId,"live")
        else dao.catalogCountInCategory(providerId,"live",categoryId)

    private suspend fun index(providerId: String, categoryId: String?, remoteId: String): Int? {
        val item = dao.streamByIdentity(providerId,"live",remoteId) ?: return null
        if (categoryId != null && item.categoryId != categoryId) return null
        val rowId = dao.streamRowId(item.key) ?: return null
        return dao.liveNavigationBefore(providerId,categoryId,item.name,rowId)
    }

    suspend fun position(providerId: String, categoryId: String?, currentRemoteId: String): SmartZappingCache.Position? {
        SmartZappingCache.position(providerId,categoryId,currentRemoteId)?.let { return it }
        val i = index(providerId,categoryId,currentRemoteId) ?: return null
        val count = total(providerId,categoryId)
        return if (i in 0 until count) SmartZappingCache.Position(i+1,count) else null
    }

    suspend fun adjacent(providerId: String, categoryId: String?, currentRemoteId: String, delta: Int): StreamEntity? {
        SmartZappingCache.adjacent(providerId,categoryId,currentRemoteId,delta)?.let { return it }
        val count = total(providerId,categoryId)
        if (count <= 0) return null
        val current = index(providerId,categoryId,currentRemoteId) ?: return null
        if (current !in 0 until count) return null
        val target = Math.floorMod(current.toLong()+delta.toLong(),count.toLong()).toInt()
        return dao.liveNavigationPage(providerId,categoryId,target,1).firstOrNull()
    }

    suspend fun channelNumber(providerId: String, categoryId: String?, number: Int): StreamEntity? {
        if (number <= 0) return null
        SmartZappingCache.byNumber(providerId,categoryId,number)?.let { return it }
        return dao.liveNavigationPage(providerId,categoryId,number-1,1).firstOrNull()
    }

    suspend fun window(providerId: String, categoryId: String?, currentRemoteId: String): SmartZappingCache.Window {
        if (SmartZappingCache.isFresh(providerId,categoryId)) return SmartZappingCache.window(providerId,categoryId,currentRemoteId)
        val count = total(providerId,categoryId)
        val i = index(providerId,categoryId,currentRemoteId)
        if (count <= 0 || i == null || i !in 0 until count) return SmartZappingCache.Window(null,null,null)
        suspend fun at(n: Int) = dao.liveNavigationPage(providerId,categoryId,n,1).firstOrNull()
        return SmartZappingCache.Window(at(Math.floorMod(i-1,count)),at(i),at(Math.floorMod(i+1,count)))
    }
}
