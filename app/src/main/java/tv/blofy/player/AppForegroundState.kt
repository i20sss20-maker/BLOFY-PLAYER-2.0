package tv.blofy.player

import java.util.concurrent.atomic.AtomicInteger

/** Keeps long catalog maintenance out of the foreground subscriber experience. */
internal object AppForegroundState {
    private val started = AtomicInteger(0)
    val isForeground: Boolean get() = started.get() > 0
    internal fun onActivityStarted() { started.incrementAndGet() }
    internal fun onActivityStopped() { started.updateAndGet { (it - 1).coerceAtLeast(0) } }
    internal fun resetForTest() { started.set(0) }
}
