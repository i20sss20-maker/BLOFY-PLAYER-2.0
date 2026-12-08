package tv.blofy.player.data.metadata

/** Normalize only known catalog quality and source prefixes, never part numbers or actual title text. */
internal object UniversalMetadataIdentity {
    data class Identity(val title: String, val year: Int)
    private val suffix = Regex("""\s*(?:\((\d{4})\)|\[(\d{4})\])\s*$""")
    private val catalogPrefix = Regex("""^(?:(?:4K|8K|UHD|FHD|HD|SD)(?:-(?:SC|NF|OSN[+]|OSN|AMZ|APTV|HBO|DSNP|DISNEY[+]))?|SC|NF|OSN[+]|OSN|AMZ|APTV|HBO|DSNP|DISNEY[+])\s*[-:|]\s*""", RegexOption.IGNORE_CASE)
    // External Xtream/M3U providers often use explicit language and quality tags.
    // Only strip bounded, known tokens separated from the actual title.
    private val externalPrefix = Regex("""^(?:\[(?:AR|EN|FR|DE|ES|IT|TR|HI|RU|MULTI|DUB|4K|UHD|FHD|HD|SD|720P|1080P|2160P|4320P|8K)\]\s*|(?:AR|EN|FR|DE|ES|IT|TR|HI|RU|MULTI|DUB|1080P|2160P)\s+[-–—]\s+|(?:AR|EN|FR|DE|ES|IT|TR|HI|RU|MULTI|DUB|1080P|2160P)\s*[:|]\s+)""",RegexOption.IGNORE_CASE)
    private val externalSuffix = Regex("""\s+[\[(](?:4K|UHD|FHD|HD|SD|1080P|2160P|AR|EN|FR|DE|ES|IT|MULTI|DUB)[\])]$""",RegexOption.IGNORE_CASE)
    private val qualitySuffix = Regex("""\s+(?:[\[(](?:8K|4320P|2160P|1080P|720P|4K|UHD|FHD|HD|SD|HDR10[+]?|HDR|DOLBY VISION|DV|HEVC|H[.]?265|H[.]?264|AV1|WEB[- ]DL|BLURAY|REMASTERED|EXTENDED|DIRECTOR'S CUT)[\])]|[-|]\s*(?:8K|4320P|2160P|1080P|720P|4K|UHD|FHD|HD|SD|HDR10[+]?|HDR|HEVC|DOLBY VISION|DV|WEB[- ]DL|BLURAY))$""",RegexOption.IGNORE_CASE)
    // Strip merchandising tags ONLY when explicitly bracketed or separated.
    // Top Gun, Top Five and all numbered sequels remain literal titles.
    private val shelfPrefix=Regex("""^(?:\[(?:TOP(?:\s*(?:10|20|50|100|MOVIES|IMDB|TMDB))?|VIP|TRENDING|FEATURED|NEW|POPULAR|BEST|RECOMMENDED|أفلام\s+الأعلى\s+تقييمًا|الأعلى\s+تقييما|ترند)\]\s*|(?:TOP(?:\s*(?:10|20|50|100|MOVIES|IMDB|TMDB))?|VIP|TRENDING|FEATURED|NEW|POPULAR|BEST|RECOMMENDED|الأعلى\s+تقييما|ترند)\s*[-:|–—]\s+)""",RegexOption.IGNORE_CASE)
    // Explicit compound provider edition codes observed in the catalog.
    private val compoundPrefix=Regex("""^(?:AR-AS-S|4K-SH|GR|EL)\s*[-:|]\s+""",RegexOption.IGNORE_CASE)
    private fun cleanEdition(value: String): String {
        var current=value.trim()
        repeat(8) {
            val next=qualitySuffix.replace(externalSuffix.replace(externalPrefix.replace(catalogPrefix.replace(shelfPrefix.replace(compoundPrefix.replace(current,""),""),""),""),""),"").trim()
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
        val suffixYear = suffix.find(raw)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toIntOrNull()?.takeIf { it in 1888..2100 }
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
    private val seasonTag=Regex("""\s+(?:[\[(](?:SEASON\s+\d{1,3}|S\d{1,3}|الموسم\s+\d{1,3})[\])]|[-|]\s*(?:SEASON\s+\d{1,3}|S\d{1,3}|الموسم\s+\d{1,3}))(?=\s*(?:\(\d{4}\))?\s*$)""",RegexOption.IGNORE_CASE)
    private fun seriesTitle(name:String)=seasonTag.replace(cleanEdition(name),"").trim()
    fun forContent(kind: String, name: String, catalogYear: String?, releaseDate: String?, detailDate: String?): Identity? {
        if (kind != "series") return build(name,catalogYear,releaseDate,detailDate)
        val premiere = year(detailDate)
        val title=seriesTitle(name)
        if (premiere != null) return build(title,null,null,premiere.toString())?.takeIf { it.year == premiere }
        return build(title,catalogYear,releaseDate,null)
    }

    data class Lookup(val title: String,val year: Int?,val tmdbId: Int?,val imdbId: String?)
    fun forCatalog(kind: String,name: String,catalogYear: String?,releaseDate: String?,detailDate: String?,
                   tmdbId: Int?,imdbId: String?): Lookup? {
        if(kind !in setOf("movie","series")) return null
        val tmdb=CatalogMetadataIds.tmdb(tmdbId)
        val imdb=CatalogMetadataIds.imdb(imdbId)
        val exact=forContent(kind,name,catalogYear,releaseDate,detailDate)
        if(exact!=null) return Lookup(exact.title,exact.year,tmdb,imdb)
        if(tmdb==null && imdb==null) return null
        // An ID can recover a missing year, never a conflicting explicit year.
        val clean=if(kind=="series") seriesTitle(name) else cleanEdition(name)
        val raw=clean.replace(Regex("""(?<=\(\d{4}\))\s*\(([A-Z]{2})\)$""")) {
            if(it.groupValues[1] in java.util.Locale.getISOCountries()) "" else it.value
        }
        if(listOf(catalogYear,releaseDate,detailDate).any { year(it)!=null } || suffix.containsMatchIn(raw)) return null
        if(raw.isBlank() || raw.contains("://") || raw.length>200) return null
        return Lookup(raw,null,tmdb,imdb)
    }

    fun sourceRating(raw: String?): String? = raw?.trim()?.replace(',', '.')?.toDoubleOrNull()
        ?.takeIf { it.isFinite() && it > 0 && it <= 10 }
        ?.let { "%.1f".format(java.util.Locale.US,it) }
}
