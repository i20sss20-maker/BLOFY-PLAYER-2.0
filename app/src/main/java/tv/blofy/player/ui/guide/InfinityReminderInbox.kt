package tv.blofy.player.ui.guide

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Private, bounded inbox of actual EPG reminders. Never stores source URLs or credentials. */
internal object InfinityReminderInbox {
    private const val PREFS = "blofy_infinity_reminders"
    private const val KEY = "entries"
    private const val LIMIT = 100
    private const val TTL_MS = 30L * 24 * 60 * 60 * 1000
    data class Entry(val id: Int, val owner: String, val profile: String, val stream: String,
        val channel: String, val title: String, val at: Long, val read: Boolean = false)

    private fun load(context: Context, now: Long): List<Entry> = runCatching {
        val rows = JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]"))
        buildList {
            for (i in 0 until minOf(rows.length(), LIMIT)) {
                val row = rows.optJSONObject(i) ?: continue
                val at = row.optLong("at")
                val owner = row.optString("owner")
                val profile = row.optString("profile")
                val stream = row.optString("stream")
                if (at !in (now - TTL_MS)..now || owner.isBlank() || profile.isBlank() || stream.isBlank()) continue
                add(Entry(row.optInt("id"),owner,profile,stream,row.optString("channel").take(160),
                    row.optString("title").take(300),at,row.optBoolean("read")))
            }
        }
    }.getOrDefault(emptyList())

    private fun save(context: Context, entries: List<Entry>) {
        val rows = JSONArray()
        entries.sortedByDescending { it.at }.take(LIMIT).forEach { entry ->
            rows.put(JSONObject().apply {
                put("id",entry.id); put("owner",entry.owner); put("profile",entry.profile); put("stream",entry.stream)
                put("channel",entry.channel); put("title",entry.title); put("at",entry.at); put("read",entry.read)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY,rows.toString()).apply()
    }

    @Synchronized fun record(context: Context, entry: Entry) {
        if (entry.owner.isBlank() || entry.profile.isBlank() || entry.stream.isBlank() || entry.title.isBlank()) return
        val current = load(context,System.currentTimeMillis())
        if (current.any { it.owner == entry.owner && it.profile == entry.profile && it.id == entry.id }) return
        save(context,listOf(entry.copy(channel=entry.channel.take(160),title=entry.title.take(300))) + current)
    }
    @Synchronized fun list(context: Context, owner: String, profile: String): List<Entry> =
        load(context,System.currentTimeMillis()).filter { it.owner == owner && it.profile == profile }
    @Synchronized fun markRead(context: Context, owner: String, profile: String, ids: Set<Int>) {
        save(context,load(context,System.currentTimeMillis()).map {
            if (it.owner == owner && it.profile == profile && it.id in ids) it.copy(read=true) else it
        })
    }
}
