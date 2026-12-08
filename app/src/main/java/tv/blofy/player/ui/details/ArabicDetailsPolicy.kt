package tv.blofy.player.ui.details

/**
 * Localizes display text only; content keys, provider metadata, search records
 * and playback routes remain unchanged. Arabic supplied by the source always
 * wins over an unrelated English metadata title/plot.
 */
internal object ArabicDetailsPolicy {
    fun hasArabic(text: String?): Boolean = text.orEmpty().any { char ->
        char in '\u0600'..'\u06FF' || char in '\u0750'..'\u077F' || char in '\u08A0'..'\u08FF'
    }

    fun needsTranslation(text: String?): Boolean =
        !text.isNullOrBlank() && !hasArabic(text) && Regex("[A-Za-z]{3,}").containsMatchIn(text)

    fun preferredTitle(streamTitle: String, providerTitle: String?, arabic: Boolean): String {
        if (arabic) {
            if (hasArabic(streamTitle)) return streamTitle
            if (hasArabic(providerTitle)) return providerTitle.orEmpty()
        }
        return providerTitle?.takeIf(String::isNotBlank) ?: streamTitle
    }

    private fun localizedParagraphs(value:String?,arabic:Boolean):String? {
        val raw=value?.takeIf { it.isNotBlank() } ?: return null
        val lines=raw.lines().map(String::trim).filter(String::isNotBlank)
        val ar=lines.filter { hasArabic(it) }
        val en=lines.filter { !hasArabic(it) && Regex("[A-Za-z]{3,}").containsMatchIn(it) }
        // Only separate explicitly bilingual multiline provider descriptions.
        // Preserve English names within Arabic sentences and single-language plots.
        if(ar.isEmpty() || en.isEmpty())return raw
        return (if(arabic) ar else en).joinToString("\n")
    }

    fun preferredOverview(sourcePlot: String?, providerOverview: String?, arabic: Boolean): String? {
        if (arabic) {
            if (hasArabic(providerOverview)) return localizedParagraphs(providerOverview,true)
            if (hasArabic(sourcePlot)) return localizedParagraphs(sourcePlot,true)
        }
        return localizedParagraphs(providerOverview,arabic) ?: localizedParagraphs(sourcePlot,arabic)
    }
}
