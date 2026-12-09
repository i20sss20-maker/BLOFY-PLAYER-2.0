package tv.blofy.player.ui.home

import tv.blofy.player.data.local.StreamEntity

/** Editorial shelves only. Never collapse the source catalog or change playback IDs. */
internal object HomeEditorialPolicy {
    fun recentlyAdded(providerId: String, candidates: List<StreamEntity>, limit: Int = 20): List<StreamEntity> {
        if (providerId.isBlank() || limit <= 0) return emptyList()
        return candidates.asSequence()
            .filter { it.providerId == providerId && !it.locked && it.kind in setOf("movie", "series") }
            .filter { (it.addedAt ?: 0L) > 0L }
            .sortedWith(compareByDescending<StreamEntity> { it.addedAt ?: 0L }.thenBy { it.key })
            // Only a positive canonical TMDB identity is sufficient to group versions.
            // Different kinds never share an editorial identity.
            .distinctBy { item ->
                item.catalogTmdbId?.takeIf { it > 0 }?.let { "${item.kind}:tmdb:$it" } ?: "key:${item.key}"
            }
            .take(limit.coerceAtMost(24))
            .toList()
    }
}
