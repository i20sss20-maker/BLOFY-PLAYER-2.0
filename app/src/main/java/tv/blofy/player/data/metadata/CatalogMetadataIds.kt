package tv.blofy.player.data.metadata

/** Provider identifiers are hints for public metadata, never playback or authorization IDs. */
internal object CatalogMetadataIds {
    fun tmdb(vararg values: Any?): Int? = values.mapNotNull { value ->
        val number = value?.toString()?.trim()?.toDoubleOrNull()
        number?.takeIf { it.isFinite() && it >= 1 && it <= Int.MAX_VALUE && it == it.toInt().toDouble() }?.toInt()
    }.distinct().singleOrNull()
    fun imdb(vararg values: Any?): String? = values.mapNotNull {
        it?.toString()?.trim()?.takeIf { s -> s.matches(Regex("tt[0-9]{7,12}")) }
    }.distinct().singleOrNull()
}