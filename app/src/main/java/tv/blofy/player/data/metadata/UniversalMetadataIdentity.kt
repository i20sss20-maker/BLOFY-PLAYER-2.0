package tv.blofy.player.data.metadata

/** Normalize only known catalog quality and source prefixes, never part numbers or actual title text. */
internal object UniversalMetadataIdentity {
    data class Identity(val title: String, val year: Int)
    private val suffix = Regex("""\s*\((\d{4})\)\s*$""")
    private val catalogPrefix = Regex("""^(?:(?:4K|8K|UHD|FHD|HD|SD)(?:-SC)?|SC|NF)\s*[-:|]\s*""", RegexOption.IGNORE_CASE)
    private fun year(value: String?) = value?.trim()?.take(4)?.toIntOrNull()?.takeIf { it in 1888..2100 }
    fun build(name: String, catalogYear: String?, releaseDate: String?, detailDate: String?): Identity? {
        val raw = name.trim()
        val suffixYear = suffix.find(raw)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1888..2100 }
        val explicit = listOfNotNull(year(catalogYear), year(releaseDate), suffixYear).distinct()
        if (explicit.size > 1) return null
        val y = explicit.singleOrNull() ?: year(detailDate) ?: return null
        val title = catalogPrefix.replace(suffix.replace(raw, ""), "").trim().take(200)
        if (title.isBlank() || title.contains("://")) return null
        return Identity(title,y)
    }
    fun sourceRating(raw: String?): String? = raw?.trim()?.replace(',', '.')?.toDoubleOrNull()
        ?.takeIf { it.isFinite() && it > 0 && it <= 10 }
        ?.let { "%.1f".format(java.util.Locale.US,it) }
}
