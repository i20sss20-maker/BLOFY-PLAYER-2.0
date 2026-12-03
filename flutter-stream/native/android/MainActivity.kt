package tv.blofy.player.v2.stream

import android.content.Intent
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {
    private var vlcResult: MethodChannel.Result? = null
    private val vlcRequestCode = 5701

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == vlcRequestCode) {
            val result = vlcResult
            vlcResult = null
            PendingVlc.take()
            result?.success(resultCode == RESULT_OK)
        }
    }
    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "blofy/stream57/playback")
            .setMethodCallHandler { call, result ->
                if (call.method == "openVlc") {
                    val url = call.argument<String>("url").orEmpty()
                    if (!url.matches(Regex("http://127\\.0\\.0\\.1:[0-9]{1,5}/[a-f0-9]{64}/video")) ||
                        vlcResult != null || !PendingVlc.set(url)) {
                        result.error("invalid_vlc", "Invalid or busy VLC session", null)
                        return@setMethodCallHandler
                    }
                    vlcResult = result
                    try {
                        startActivityForResult(Intent(this, StreamVlcActivity::class.java), vlcRequestCode)
                    } catch (_: Exception) {
                        PendingVlc.take()
                        vlcResult = null
                        result.error("vlc_open_failed", "Unable to open VLC", null)
                    }
                    return@setMethodCallHandler
                }
                if (call.method != "open") {
                    result.notImplemented()
                    return@setMethodCallHandler
                }
                val id = call.argument<String>("id").orEmpty()
                val kind = call.argument<String>("kind").orEmpty()
                val ext = call.argument<String>("extension").orEmpty()
                val token = call.argument<String>("token").orEmpty()
                if (!id.matches(Regex("[0-9]{1,15}")) ||
                    kind !in setOf("live", "movie", "series") ||
                    !ext.matches(Regex("[a-zA-Z0-9]{1,8}")) ||
                    !token.matches(Regex("v1\\.[0-9a-f-]{36}\\.[A-Za-z0-9_-]{43}"))) {
                    result.error("invalid_media", "Invalid media request", null)
                    return@setMethodCallHandler
                }
                val request = StreamPlaybackRequest(
                    "https://blofyplayer.com/api/v1/stream/media/$kind/$id.$ext",
                    token, kind == "live")
                if (!PendingPlayback.set(request)) {
                    result.error("busy", "Playback already opening", null)
                    return@setMethodCallHandler
                }
                try {
                    startActivity(Intent(this, StreamPlaybackActivity::class.java))
                    result.success(null)
                } catch (_: Exception) {
                    PendingPlayback.take()
                    result.error("open_failed", "Unable to open playback", null)
                }
            }
    }
}
