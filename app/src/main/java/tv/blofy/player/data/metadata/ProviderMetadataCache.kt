package tv.blofy.player.data.metadata

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.google.gson.Gson
import tv.blofy.player.ui.search.CastSearchPolicy

/**
 * Small persistent metadata store separate from the main catalog DB.
 * This avoids reopening or migrating the playback/catalog database while still making detail pages
 * fully local after the first provider preload. No credentials or playback URLs are stored here.
 */
object ProviderMetadataCache {
    private const val DB_NAME = "blofy-provider-metadata.db"
    private const val DB_VERSION = 3
    private const val TABLE = "content_metadata"
    private const val PEOPLE = "content_people_tokens"
    private val gson = Gson()
    @Volatile private var helper: Helper? = null

    fun read(context: Context, contentKey: String): ProviderMetadata.Metadata? {
        if (contentKey.isBlank()) return null
        val db = helper(context).readableDatabase
        db.query(TABLE, arrayOf("payload_json"), "content_key = ?", arrayOf(contentKey), null, null, null, "1").use { cursor ->
            if (!cursor.moveToFirst()) return null
            val raw = cursor.getString(0).orEmpty()
            if (raw.isBlank()) return null
            return runCatching { gson.fromJson(raw, ProviderMetadata.Metadata::class.java) }.getOrNull()
        }
    }

    /**
     * Read a whole catalog page from one consistent local SQLite snapshot.
     * This read itself is entirely offline. A separate, bounded visible-card
     * prefetch may populate missing labels later without blocking first paint.
     * SQLite bind-argument chunks also support large in-process page restores.
     * Call from Dispatchers.IO, never on the UI thread.
     */
    fun readGenresForPage(context: Context, contentKeys: List<String>): Map<String, List<String>> {
        if (contentKeys.isEmpty()) return emptyMap()
        val uniqueKeys = contentKeys.asSequence().filter(String::isNotBlank).distinct().toList()
        if (uniqueKeys.isEmpty()) return emptyMap()
        val results = LinkedHashMap<String, List<String>>()
        val db = helper(context).readableDatabase
        for (keys in uniqueKeys.chunked(128)) {
            val binds = List(keys.size) { "?" }.joinToString(",")
            db.query(
                TABLE,
                arrayOf("content_key", "payload_json"),
                "content_key IN ($binds)",
                keys.toTypedArray(),
                null, null, null
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val key = cursor.getString(0) ?: continue
                    val raw = cursor.getString(1).orEmpty()
                    if (raw.isBlank()) continue
                    val genres = runCatching {
                        gson.fromJson(raw, ProviderMetadata.Metadata::class.java)?.genres.orEmpty()
                    }.getOrDefault(emptyList())
                        .filter { it.isNotBlank() }
                    if (genres.isNotEmpty()) results[key] = genres
                }
            }
        }
        return results
    }


    /**
     * Existing detail screens already persist provider poster/backdrop URLs.
     * The catalog grid must reuse them as fallback candidates; otherwise an
     * item with an empty list icon is permanently stuck on its placeholder even
     * after a successful provider-detail request. This is a batched LOCAL read.
     */
    fun readPageDecorations(context:Context,contentKeys:List<String>):Pair<Map<String,List<String>>,Map<String,List<String>>> {
        val genres=LinkedHashMap<String,List<String>>()
        val artwork=LinkedHashMap<String,List<String>>()
        val keys=contentKeys.asSequence().filter(String::isNotBlank).distinct().toList()
        if(keys.isEmpty())return genres to artwork
        val db=helper(context).readableDatabase
        for(chunk in keys.chunked(128)) {
            val binds=List(chunk.size) { "?" }.joinToString(",")
            db.query(TABLE,arrayOf("content_key","payload_json"),"content_key IN ($binds)",chunk.toTypedArray(),null,null,null).use { cursor ->
                while(cursor.moveToNext()) {
                    val key=cursor.getString(0) ?: continue
                    val value=runCatching { gson.fromJson(cursor.getString(1),ProviderMetadata.Metadata::class.java) }.getOrNull() ?: continue
                    val tags=value.genres.orEmpty().filter(String::isNotBlank)
                    if(tags.isNotEmpty())genres[key]=tags
                    val urls=listOfNotNull(value.posterUrl,value.backdropUrl).map(String::trim)
                        .filter { it.startsWith("https://",true)||it.startsWith("http://",true) }.distinct()
                    if(urls.isNotEmpty())artwork[key]=urls
                }
            }
        }
        return genres to artwork
    }

    fun readArtworkForPage(context: Context, contentKeys: List<String>): Map<String, List<String>> {
        if (contentKeys.isEmpty()) return emptyMap()
        val keys = contentKeys.asSequence().filter(String::isNotBlank).distinct().toList()
        if (keys.isEmpty()) return emptyMap()
        val results = LinkedHashMap<String, List<String>>()
        val db = helper(context).readableDatabase
        for (chunk in keys.chunked(128)) {
            val binds = List(chunk.size) { "?" }.joinToString(",")
            db.query(TABLE, arrayOf("content_key", "payload_json"),
                "content_key IN ($binds)", chunk.toTypedArray(),
                null, null, null).use { cursor ->
                while (cursor.moveToNext()) {
                    val key = cursor.getString(0) ?: continue
                    val metadata = runCatching {
                        gson.fromJson(cursor.getString(1), ProviderMetadata.Metadata::class.java)
                    }.getOrNull() ?: continue
                    val urls = listOfNotNull(metadata.posterUrl, metadata.backdropUrl)
                        .map(String::trim)
                        .filter { it.startsWith("https://", true) || it.startsWith("http://", true) }
                        .distinct()
                    if (urls.isNotEmpty()) results[key] = urls
                }
            }
        }
        return results
    }

    /**
     * Bounded, entirely offline lookup in saved provider cast/crew metadata.
     * Uses a bound literal token with instr(), never user-generated SQL/LIKE
     * wildcards. Caller MUST verify people names after decoding: overview,
     * title and other JSON fields are not actor-search evidence.
     *
     * Source providers do not always send cast in their catalog lists, so a
     * film/series not yet enriched will not be discovered here.
     */
    fun searchPeopleCandidates(
        context: Context,
        providerId: String,
        token: String,
        limit: Int = 96
    ): Map<String, ProviderMetadata.Metadata> {
        if (providerId.isBlank() || token.trim().length < 2) return emptyMap()
        val result = LinkedHashMap<String, ProviderMetadata.Metadata>()
        val db = helper(context).readableDatabase
        val normalized = CastSearchPolicy.normalize(token).take(48)
        // Newly fetched credits use an exact, indexed person-token lookup
        // (not a full JSON scan). Legacy pre-v3 metadata still has a safe
        // bounded compatibility fallback when the token table has no rows.
        val indexed = db.rawQuery(
            "SELECT m.content_key, m.payload_json FROM $TABLE m " +
                "INNER JOIN $PEOPLE p ON m.content_key = p.content_key " +
                "WHERE p.provider_id = ? AND p.token = ? " +
                "ORDER BY m.updated_at DESC LIMIT ?",
            arrayOf(providerId, normalized, limit.coerceIn(1, 128).toString())
        )
        indexed.use { cursor ->
            while (cursor.moveToNext()) {
                val key = cursor.getString(0) ?: continue
                if (!key.startsWith("$providerId:")) continue
                val metadata = runCatching {
                    gson.fromJson(cursor.getString(1), ProviderMetadata.Metadata::class.java)
                }.getOrNull() ?: continue
                result[key] = metadata
            }
        }
        if (result.isEmpty()) {
            // Read compatibility for v2 installations: existing metadata is
            // retained at migration and indexed on subsequent provider fetches.
            db.rawQuery(
                "SELECT content_key, payload_json FROM $TABLE WHERE provider_id = ? " +
                    "AND instr(lower(payload_json), lower(?)) > 0 ORDER BY updated_at DESC LIMIT ?",
                arrayOf(providerId, token.trim().take(48), limit.coerceIn(1,128).toString())
            ).use { cursor ->
                while(cursor.moveToNext()) {
                    val key=cursor.getString(0) ?: continue
                    val value=runCatching {
                        gson.fromJson(cursor.getString(1),ProviderMetadata.Metadata::class.java)
                    }.getOrNull() ?: continue
                    if (key.startsWith("$providerId:") && (value.cast.orEmpty().map { it.name } + value.crew.orEmpty().map { it.name })
                        .any { CastSearchPolicy.normalize(it).contains(normalized) }) {
                        result[key]=value
                    }
                }
            }
        }
        return result
    }

    fun contains(context: Context, contentKey: String): Boolean {
        if (contentKey.isBlank()) return false
        helper(context).readableDatabase.rawQuery(
            "SELECT 1 FROM $TABLE WHERE content_key = ? LIMIT 1",
            arrayOf(contentKey)
        ).use { return it.moveToFirst() }
    }

    fun write(context: Context, providerId: String, contentKey: String, metadata: ProviderMetadata.Metadata?) {
        if (providerId.isBlank() || contentKey.isBlank()) return
        val values = ContentValues().apply {
            put("content_key", contentKey)
            put("provider_id", providerId)
            put("payload_json", metadata?.let(gson::toJson).orEmpty())
            put("updated_at", System.currentTimeMillis())
        }
        val db=helper(context).writableDatabase
        db.beginTransactionNonExclusive()
        try {
            check(db.insertWithOnConflict(TABLE,null,values,SQLiteDatabase.CONFLICT_REPLACE)!=-1L) {
                "Unable to persist metadata"
            }
            db.delete(PEOPLE,"content_key = ?",arrayOf(contentKey))
            val tokens=(metadata?.cast.orEmpty().map { it.name } +
                metadata?.crew.orEmpty().map { it.name })
                .asSequence().map(CastSearchPolicy::normalize)
                .flatMap { it.split(" ").asSequence() }
                .filter { it.length in 2..48 }
                .distinct().take(120).toList()
            for(token in tokens) {
                db.insertWithOnConflict(PEOPLE,null,ContentValues().apply {
                    put("provider_id",providerId)
                    put("content_key",contentKey)
                    put("token",token)
                },SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.setTransactionSuccessful()
        } finally {db.endTransaction()}
    }

    fun writeEpisodeArtwork(context:Context,providerId:String,artwork:Map<String,List<String>>) {
        if(providerId.isBlank() || artwork.isEmpty())return
        val db=helper(context).writableDatabase
        val now=System.currentTimeMillis()
        db.beginTransactionNonExclusive()
        try {
            for((key,urls) in artwork.entries.take(4000)) {
                if(!key.startsWith("$providerId:episode:") || urls.isEmpty())continue
                val metadata=ProviderMetadata.Metadata(kind="episode",title="",overview=null,rating=null,
                    releaseDate=null,runtimeMinutes=null,genres=emptyList(),posterUrl=urls.firstOrNull(),
                    backdropUrl=urls.getOrNull(1),logoUrl=null,cast=emptyList(),crew=emptyList())
                db.insertWithOnConflict(TABLE,null,ContentValues().apply {
                    put("content_key",key);put("provider_id",providerId)
                    put("payload_json",gson.toJson(metadata));put("updated_at",now)
                },SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {db.endTransaction()}
    }

    fun count(context: Context, providerId: String): Int {
        helper(context).readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM $TABLE WHERE provider_id = ?",
            arrayOf(providerId)
        ).use { cursor -> return if (cursor.moveToFirst()) cursor.getInt(0) else 0 }
    }

    fun clearProvider(context: Context, providerId: String) {
        if (providerId.isBlank()) return
        helper(context).writableDatabase.delete(TABLE, "provider_id = ?", arrayOf(providerId))
        helper(context).writableDatabase.delete(PEOPLE, "provider_id = ?", arrayOf(providerId))
        helper(context).writableDatabase.delete("detail_fetches", "provider_id = ?", arrayOf(providerId))
    }

    fun lastDetailFetch(context: Context, contentKey: String): Long =
        helper(context).readableDatabase.rawQuery(
            "SELECT fetched_at FROM detail_fetches WHERE content_key = ?", arrayOf(contentKey)
        ).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    fun markDetailFetched(context: Context, contentKey: String, providerId: String) {
        helper(context).writableDatabase.insertWithOnConflict("detail_fetches", null, ContentValues().apply {
            put("content_key", contentKey)
            put("provider_id", providerId)
            put("fetched_at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun helper(context: Context): Helper = helper ?: synchronized(this) {
        helper ?: Helper(context.applicationContext).also { it.setWriteAheadLoggingEnabled(true); helper = it }
    }

    private class Helper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS $TABLE (" +
                    "content_key TEXT PRIMARY KEY NOT NULL," +
                    "provider_id TEXT NOT NULL," +
                    "payload_json TEXT NOT NULL," +
                    "updated_at INTEGER NOT NULL)"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS index_content_metadata_provider_id ON $TABLE(provider_id)")
            createFetchTable(db)
            createPeopleTable(db)
        }

        private fun createPeopleTable(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS $PEOPLE (" +
                "provider_id TEXT NOT NULL, content_key TEXT NOT NULL, token TEXT NOT NULL," +
                "PRIMARY KEY(provider_id, content_key, token))")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_people_search ON $PEOPLE(provider_id, token)")
        }

        private fun createFetchTable(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS detail_fetches (content_key TEXT PRIMARY KEY NOT NULL, provider_id TEXT NOT NULL, fetched_at INTEGER NOT NULL)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) createFetchTable(db)
            if (oldVersion < 3) createPeopleTable(db) // Never drop subscriber metadata
        }
    }
}
