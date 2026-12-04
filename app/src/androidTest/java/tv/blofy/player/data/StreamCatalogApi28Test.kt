package tv.blofy.player.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import tv.blofy.player.core.text.ArabicSearchNormalizer
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.ProviderEntity
import tv.blofy.player.data.local.StreamEntity
import tv.blofy.player.data.local.WatchStateEntity

@RunWith(AndroidJUnit4::class)
class StreamCatalogApi28Test {
    @Test fun deltaAddsUpdatesDeletesAndKeepsWatchStateAndSearch() = runBlocking(Dispatchers.IO) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, BlofyDatabase::class.java).build()
        try {
            val dao = db.dao()
            val id = "stream-api28-fixture"
            val p = ProviderEntity(id, "QA", "https://example.test", "", "")
            dao.upsertProviderStored(p)
            val first = StreamEntity("$id:movie:1", id, "1", null, "movie", "Euro Trip", favorite = true)
            val removed = StreamEntity("$id:movie:2", id, "2", null, "movie", "Old Film")
            val watch = WatchStateEntity(first.key, id, "movie", 45_000L, 90_000L)
            dao.applyChangedCatalogRows(listOf(first, removed))
            dao.saveWatchState(watch)
            assertEquals(listOf(first.key), dao.searchStreamsFts(id, ArabicSearchNormalizer.ftsQuery("eur tr")).map { it.key })
            val changed = checkNotNull(StreamCatalogDeltaParser.item(id, "movie",
                mapOf("stream_id" to 1, "name" to "Euro Trip Updated"), first))
            val added = checkNotNull(StreamCatalogDeltaParser.item(id, "series",
                mapOf("series_id" to 3, "name" to "أحمد ٢٠٢٦")))
            dao.applyChangedCatalogRows(listOf(changed, added))
            dao.removeCatalogRowsByKeys(listOf(removed.key))
            assertEquals(2, dao.streamCountForProvider(id))
            assertTrue(dao.stream(first.key)!!.favorite)
            assertEquals(watch, dao.watchState(first.key))
            assertNull(dao.stream(removed.key))
            assertEquals(listOf(changed.key), dao.searchStreamsFts(id, ArabicSearchNormalizer.ftsQuery("eur upd")).map { it.key })
            assertEquals(listOf(added.key), dao.searchStreamsFts(id, ArabicSearchNormalizer.ftsQuery("أح ۲۰۲۶")).map { it.key })
            assertTrue(dao.searchStreamsFts(id, ArabicSearchNormalizer.ftsQuery("old")).isEmpty())
        } finally { db.close() }
    }
}
