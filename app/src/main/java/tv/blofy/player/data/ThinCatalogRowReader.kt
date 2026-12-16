package tv.blofy.player.data

import com.google.gson.Gson
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken

/**
 * Project a provider catalog row onto the fields the local catalog actually consumes.
 * Unknown fields are skipped at the streaming reader rather than expanded into
 * temporary nested maps/lists. Keep original identifiers, artwork, ratings,
 * dates and descriptive fields; detail screens and search keep their existing data.
 */
internal object ThinCatalogRowReader {
    private val fields = setOf(
        "category_id", "stream_id", "series_id", "name",
        "stream_icon", "cover", "cover_big", "movie_image", "poster_path",
        "direct_source", "epg_channel_id", "stream_type", "tv_archive", "tv_archive_duration",
        "backdrop_path", "backdrop", "backdrop_url", "container_extension",
        "added", "last_modified", "plot", "description", "genre",
        "releaseDate", "release_date", "year", "effective_rating", "rating",
        "rating_5based", "rating_origin", "tmdb_id", "tmdb", "tmdbId",
        "imdb_id", "imdb", "imdbId", "duration", "episode_run_time"
    )

    fun read(reader: JsonReader, gson: Gson): Map<String, Any?> {
        check(reader.peek() == JsonToken.BEGIN_OBJECT) { "Invalid catalog row" }
        val row = HashMap<String, Any?>(16)
        reader.beginObject()
        while (reader.hasNext()) {
            val key = reader.nextName()
            if (key !in fields) {
                reader.skipValue()
                continue
            }
            check(!row.containsKey(key)) { "Duplicate catalog field" }
            // Use the same Gson object adapter as the previous Map parser;
            // do not change numeric ID or rating normalization semantics.
            row[key] = gson.fromJson<Any?>(reader, Any::class.java)
        }
        reader.endObject()
        return row
    }
}
