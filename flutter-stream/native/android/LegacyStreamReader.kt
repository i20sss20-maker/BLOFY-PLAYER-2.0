package tv.blofy.player.v2.stream

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Read only. Never creates/replaces the old key or modifies legacy storage.
 * The isolated QA package must not access another application's private data. */
internal object LegacyStreamReader {
    private val provider = UUID.nameUUIDFromBytes("blofy-stream-code-provider-v1".toByteArray()).toString()
    private fun verifyPackage(context: Context) {
        check(context.packageName == "tv.blofy.player.v2.stream") { "Migration unavailable in isolated QA" }
    }
    fun session(context: Context): Map<String,Any?>? {
        if (context.packageName != "tv.blofy.player.v2.stream") return null
        val p=context.getSharedPreferences("blofy_stream_code_session",Context.MODE_PRIVATE)
        val install=p.getString("code_installation_key",null)
            ?.takeIf { it.matches(Regex("[a-f0-9]{64}")) }
        val encrypted=p.getString("encrypted_bearer",null)
        if (encrypted==null) return if(install==null) null else mapOf("installationKey" to install)
        check(p.getString("provider_id",null)==provider && install!=null) { "Legacy activation inconsistent" }
        val key=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
            .getKey("blofy-stream-app-access-v1",null) as? SecretKey
            ?: error("Legacy session key unavailable")
        val bytes=Base64.decode(encrypted,Base64.NO_WRAP)
        require(bytes.size>28)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,bytes.copyOfRange(0,12)))
        val token=String(cipher.doFinal(bytes.copyOfRange(12,bytes.size)),Charsets.UTF_8)
        check(token.matches(Regex("v1\\.[0-9a-f-]{36}\\.[A-Za-z0-9_-]{43}")))
        return mapOf("token" to token,"installationKey" to install)
    }

    fun statePage(context:Context, offset:Int):List<Map<String,Any>> {
        verifyPackage(context)
        require(offset>=0)
        val file=context.getDatabasePath("blofy-player-2.db")
        if(!file.isFile) return emptyList()
        // Read original tables directly without Room migrations, writes or destructive fallback.
        val sql="""
            SELECT 'favorite' AS type,s.kind,s.remoteId,0 AS positionMs,0 AS updatedAt
            FROM streams s WHERE s.providerId=? AND s.favorite=1
              AND s.kind IN ('live','movie','series')
            UNION ALL
            SELECT 'progress',w.kind,s.remoteId,
              CASE WHEN w.completed=1 THEN 0 ELSE w.positionMs END,w.updatedAt
            FROM watch_state w JOIN streams s ON s.key=w.contentKey
              AND s.providerId=w.providerId
            WHERE w.providerId=? AND w.kind='movie'
            UNION ALL
            SELECT 'progress','episode',e.remoteId,
              CASE WHEN w.completed=1 THEN 0 ELSE w.positionMs END,w.updatedAt
            FROM watch_state w JOIN episodes e ON e.key=w.contentKey
              AND e.providerId=w.providerId
            WHERE w.providerId=? AND w.kind='episode'
            ORDER BY type,kind,remoteId LIMIT 250 OFFSET ?
        """.trimIndent()
        return SQLiteDatabase.openDatabase(file.absolutePath,null,SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery(sql,arrayOf(provider,provider,provider,offset.toString())).use { c ->
                val rows=ArrayList<Map<String,Any>>()
                while(c.moveToNext()) {
                    val id=c.getString(2)
                    if(!id.matches(Regex("[0-9]{1,15}"))) continue
                    rows.add(mapOf("type" to c.getString(0),"kind" to c.getString(1),"id" to id,
                        "positionMs" to c.getLong(3).coerceAtLeast(0L),"updatedAt" to c.getLong(4)))
                }
                // Number scanned, not number accepted, determines paging.
                rows.add(mapOf("type" to "page","scanned" to c.count))
                rows
            }
        }
    }
}
