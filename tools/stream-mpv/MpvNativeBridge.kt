package tv.blofy.player.core.playback

import android.content.Context
import android.view.Surface
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Isolated integration candidate. The eventual app owner must close the
 * secure relay first, then release the engine before destroying its surface.
 * All native commands execute on one worker, never on the UI thread.
 */
internal class MpvNativeBridge private constructor() : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor()
    private val closing = AtomicBoolean(false)

    private external fun nativeOpen(context: Context, surface: Surface, url: String, hardware: Boolean): Int
    private external fun nativePause(paused: Boolean): Int
    private external fun nativeSeek(position: Long): Int
    private external fun nativePosition(): Long
    private external fun nativeEvent(): Int
    private external fun nativeClose()

    private fun submit(task: () -> Unit): Boolean = synchronized(this) {
        if (closing.get()) return@synchronized false
        worker.execute { if (!closing.get()) task() }
        true
    }

    fun open(context: Context, surface: Surface, relayUrl: String,
        hardware: Boolean, result: (Int) -> Unit): Boolean {
        val app = context.applicationContext
        return submit {
            val value = if (!surface.isValid) -1 else
                runCatching { nativeOpen(app,surface,relayUrl,hardware) }.getOrDefault(-1)
            result(value)
        }
    }

    fun pause(paused: Boolean): Boolean = submit { nativePause(paused) }
    fun seek(positionMs: Long): Boolean = submit { if (positionMs >= 0) nativeSeek(positionMs) }
    fun poll(result: (event: Int, positionMs: Long) -> Unit): Boolean =
        submit { result(nativeEvent(),nativePosition()) }

    /** Called only after the owning relay has been closed to unblock reads. */
    fun closeWhenReleased(done: () -> Unit) = synchronized(this) {
        if (!closing.compareAndSet(false,true)) return@synchronized
        worker.execute {
            try { nativeClose() } finally {
                active.set(false)
                done()
            }
        }
        worker.shutdown()
    }

    override fun close() = closeWhenReleased {}

    companion object {
        private val active = AtomicBoolean(false)
        private val loaded by lazy {
            runCatching { System.loadLibrary("blofy_mpv_bridge"); true }.getOrDefault(false)
        }

        fun createOrNull(): MpvNativeBridge? {
            if (!loaded || !active.compareAndSet(false,true)) return null
            return try { MpvNativeBridge() }
            catch (_: Exception) { active.set(false); null }
        }
    }
}
