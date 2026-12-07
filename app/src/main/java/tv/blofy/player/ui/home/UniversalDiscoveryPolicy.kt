package tv.blofy.player.ui.home

import tv.blofy.player.data.metadata.UniversalMetadataClient
import tv.blofy.player.data.local.StreamEntity
import java.text.Normalizer
import java.util.Locale

/** Only show a ranked title if it uniquely exists in the active subscription. */
internal object UniversalDiscoveryPolicy {
    private val suffix = Regex("""\s*\((\d{4})\)\s*$""")
    private val punctuation = Regex("""[\p{P}\p{S}\s]+""")
    private fun normalize(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace(punctuation," ").trim()

    fun match(entry: UniversalMetadataClient.Discovery, rows: List<StreamEntity>, providerId: String): StreamEntity? {
        val titles = listOfNotNull(entry.title,entry.originalTitle).map(::normalize).filter(String::isNotEmpty).toSet()
        return rows.filter { row ->
            val name = row.name.trim()
            val year = row.year?.take(4)?.toIntOrNull() ?: row.releaseDate?.take(4)?.toIntOrNull()
                ?: suffix.find(name)?.groupValues?.get(1)?.toIntOrNull()
            row.providerId == providerId && row.kind == entry.kind &&
                year == entry.year && normalize(name.replace(suffix,"")) in titles
        }.distinctBy { it.key }.singleOrNull()
    }
}
