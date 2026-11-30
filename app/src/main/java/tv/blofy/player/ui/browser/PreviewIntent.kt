package tv.blofy.player.ui.browser

/** Main-thread ownership for asynchronous preview selection and restoration. */
internal class PreviewIntent {
    private var generation = 0L
    private var foreground = false

    fun resume() {
        foreground = true
        invalidate()
    }

    fun pause() {
        foreground = false
        invalidate()
    }

    fun invalidate(): Long = ++generation
    fun snapshot(): Long = generation
    fun accepts(token: Long): Boolean = foreground && generation == token
}
