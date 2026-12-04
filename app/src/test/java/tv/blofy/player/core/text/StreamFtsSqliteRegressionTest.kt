package tv.blofy.player.core.text

import android.database.sqlite.SQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class StreamFtsSqliteRegressionTest {
    @Test fun partialArabicAndEnglishSearchUsesRealFts4() {
        val db = SQLiteDatabase.create(null)
        try {
            db.execSQL("CREATE VIRTUAL TABLE catalog USING fts4(title, tokenize=unicode61)")
            for (title in listOf("Euro Trip", "أحمد ٢٠٢٦", "Other film")) {
                db.execSQL("INSERT INTO catalog(title) VALUES (?)",
                    arrayOf(ArabicSearchNormalizer.normalize(title)))
            }
            fun count(q: String): Int = db.rawQuery(
                "SELECT COUNT(*) FROM catalog WHERE catalog MATCH ?",
                arrayOf(ArabicSearchNormalizer.ftsQuery(q))
            ).use { it.moveToFirst(); it.getInt(0) }
            assertEquals(1, count("eur tr"))
            assertEquals(1, count("اح"))
            assertEquals(1, count("أح ۲۰۲۶"))
            assertEquals(0, count("missing"))
        } finally { db.close() }
    }
}
