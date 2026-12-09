package tv.blofy.player.data.metadata

import java.net.URI

internal object CinemaPreviewSource {
    private val clipPath = Regex("/media/cinema-previews/[A-Za-z0-9][A-Za-z0-9_-]{0,127}[.]mp4")
    private val watchUrl = Regex("https://www[.]youtube[.]com/watch[?]v=[A-Za-z0-9_-]{11}")

    fun approvedClip(origin: String, path: String?): String? {
        if (path == null || !clipPath.matches(path)) return null
        val host = runCatching { URI(origin) }.getOrNull() ?: return null
        if (host.scheme != "https" || host.host == null || host.userInfo != null) return null
        return URI("https", host.authority, path, null, null).toString()
    }

    fun officialLink(url: String): Boolean = watchUrl.matches(url)
}
