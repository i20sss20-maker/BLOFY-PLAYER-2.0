package tv.blofy.player.ui

import android.text.Spanned
import android.text.style.BackgroundColorSpan
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.CategoryEntity
import tv.blofy.player.data.local.StreamEntity
import tv.blofy.player.data.local.WatchStateEntity
import tv.blofy.player.ui.common.RatingBadgeStyle

@RunWith(AndroidJUnit4::class)
class StreamRatingsM3uDeviceTest {
    @Test fun stagedImportPreservesIdentityFavoritesHistoryAndRanksRealScores() = runBlocking(Dispatchers.IO) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, BlofyDatabase::class.java).build()
        try {
            val dao = db.dao()
            fun row(p: String, id: String, rating: String, favorite: Boolean = false) =
                StreamEntity("$p:movie:$id", p, id, "c", "movie", "Movie $id",
                    rating = rating, favorite = favorite, ratingOrigin = "imdb")
            val old = row("account", "1", "7.0", true)
            dao.upsertStreams(listOf(old))
            dao.upsertCategories(listOf(CategoryEntity("account:movie:c", "account", "c", "movie", "Movies")))
            dao.saveWatchState(WatchStateEntity(old.key, "account", "movie", 1000, 5000))
            dao.upsertCategories(listOf(CategoryEntity("stage:movie:c", "stage", "c", "movie", "Movies")))
            dao.applyChangedCatalogRows(listOf(row("stage","1","9.3"), row("stage","2","8.7"), row("stage","3","4.9")))
            assertEquals("7.0", dao.stream(old.key)?.rating)
            dao.promoteM3uImport("stage", "account")
            assertEquals(0, dao.streamCountForProvider("stage"))
            assertEquals(3, dao.streamCountForProvider("account"))
            assertEquals(true, dao.stream(old.key)?.favorite)
            assertEquals(1000L, dao.watchState(old.key)?.positionMs)
            assertEquals(5000L, dao.watchState(old.key)?.durationMs)
            assertEquals("imdb", dao.stream(old.key)?.ratingOrigin)
            assertEquals(listOf("9.3", "8.7"), dao.highestRated("account", "movie", 100).map { it.rating })
        } finally { db.close() }
    }

    @Test fun onlyKnownRatingSourceGetsStyledWordmark() {
        val branded = RatingBadgeStyle.render("IMDb 9.3/10") as Spanned
        assertEquals(1, branded.getSpans(0, branded.length, BackgroundColorSpan::class.java).size)
        val unknown = RatingBadgeStyle.render("★ 9.3/10") as Spanned
        assertEquals(0, unknown.getSpans(0, unknown.length, BackgroundColorSpan::class.java).size)
    }
}
