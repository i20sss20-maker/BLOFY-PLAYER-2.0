package tv.blofy.player.data.metadata

/** Normalize only known catalog quality and source prefixes, never part numbers or actual title text. */
internal object UniversalMetadataIdentity {
    data class Identity(val title: String, val year: Int)
    private val suffix = Regex("""\s*\((\d{4})\)\s*$""")
    private val catalogPrefix = Regex("""^(?:(?:4K|8K|UHD|FHD|HD|SD)(?:-(?:SC|NF))?|SC|NF)\s*[-:|]\s*""", RegexOption.IGNORE_CASE)
    // External Xtream/M3U providers often use explicit language and quality tags.
    // Only strip bounded, known tokens separated from the actual title.
    private val externalPrefix = Regex("""^(?:\[(?:AR|EN|FR|DE|ES|IT|TR|HI|RU|MULTI|DUB|4K|UHD|FHD|HD|SD|1080P|2160P)\]\s*|(?:AR|EN|FR|DE|ES|IT|TR|HI|RU|MULTI|DUB|1080P|2160P)\s+[-–—]\s+|(?:AR|EN|FR|DE|ES|IT|TR|HI|RU|MULTI|DUB|1080P|2160P)\s*[:|]\s+)""")
    private val externalSuffix = Regex("""\s+[\[(](?:4K|UHD|FHD|HD|SD|1080P|2160P|AR|EN|FR|DE|ES|IT|MULTI|DUB)[\])]$""")
    private fun cleanEdition(value: String): String {
        var current=value.trim()
        repeat(8) {
            val next=externalSuffix.replace(externalPrefix.replace(catalogPrefix.replace(current,""),""),"").trim()
            if(next==current || next.isBlank()) return current
            current=next
        }
        return current
    }
    private fun year(value: String?) = value?.trim()?.take(4)?.toIntOrNull()?.takeIf { it in 1888..2100 }
    fun build(name: String, catalogYear: String?, releaseDate: String?, detailDate: String?): Identity? {
        // Observed catalog label: Marble Hall Murders (2026) (GB).
        // Strip only an uppercase ISO country code immediately after a year.
        val raw = cleanEdition(name).replace(Regex("""(?<=\(\d{4}\))\s*\(([A-Z]{2})\)$""")) { match ->
            if (match.groupValues[1] in java.util.Locale.getISOCountries()) "" else match.value
        }
        val suffixYear = suffix.find(raw)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1888..2100 }
        val explicit = listOfNotNull(year(catalogYear), year(releaseDate), suffixYear).distinct()
        if (explicit.size > 1) return null
        val y = explicit.singleOrNull() ?: year(detailDate) ?: return null
        val title = cleanEdition(suffix.replace(raw, "")).take(200)
        if (title.isBlank() || title.contains("://")) return null
        return Identity(title,y)
    }
    /**
     * Series catalog years may describe the latest season rather than the premiere.
     * Use the explicit first-air date from series details when available, but never
     * override a conflicting year embedded in the title.
     */
    fun forContent(kind: String, name: String, catalogYear: String?, releaseDate: String?, detailDate: String?): Identity? {
        if (kind != "series") return build(name,catalogYear,releaseDate,detailDate)
        val premiere = year(detailDate)
        if (premiere != null) return build(name,null,null,premiere.toString())?.takeIf { it.year == premiere }
        return build(name,catalogYear,releaseDate,null)
    }

    fun sourceRating(raw: String?): String? = raw?.trim()?.replace(',', '.')?.toDoubleOrNull()
        ?.takeIf { it.isFinite() && it > 0 && it <= 10 }
        ?.let { "%.1f".format(java.util.Locale.US,it) }
}
