package tv.blofy.player.v2.stream

import android.content.Intent
import android.content.pm.PackageManager
import com.journeyapps.barcodescanner.IntentIntegrator
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

@androidx.media3.common.util.UnstableApi
class MainActivity : FlutterActivity() {
    private val preview=StreamPreviewController()
    override fun onPause(){
        preview.stop()
        super.onPause()
    }
    override fun onDestroy(){
        preview.stop()
        super.onDestroy()
    }
    private var scanResult: MethodChannel.Result? = null
    private var mediaResult: MethodChannel.Result? = null
    private val mediaRequestCode = 5702
    private var vlcResult: MethodChannel.Result? = null
    private val vlcRequestCode = 5701

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val scanned=IntentIntegrator.parseActivityResult(requestCode,resultCode,data)
        if(scanned!=null){
            val result=scanResult
            scanResult=null
            result?.success(scanned.contents?.takeIf { it.length<=256 })
            return
        }
        if (requestCode == mediaRequestCode) {
            val result = mediaResult
            mediaResult = null
            PendingPlayback.take()
            result?.success(mapOf(
                "positionMs" to (data?.getLongExtra("positionMs", -1L) ?: -1L),
                "durationMs" to (data?.getLongExtra("durationMs", -1L) ?: -1L),
                "completed" to (data?.getBooleanExtra("completed", false) ?: false)
            ))
        }
        if (requestCode == vlcRequestCode) {
            val result = vlcResult
            vlcResult = null
            PendingVlc.take()
            result?.success(mapOf(
                "positionMs" to (data?.getLongExtra("positionMs", -1L) ?: -1L),
                "durationMs" to (data?.getLongExtra("durationMs", -1L) ?: -1L),
                "completed" to (data?.getBooleanExtra("completed", false) ?: false),
                "fallback" to (data?.getBooleanExtra("fallback", false) ?: false)
            ))
        }
    }
    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        flutterEngine.platformViewsController.registry.registerViewFactory("blofy/stream57/previewView",preview.factory())
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger,"blofy/stream57/preview")
            .setMethodCallHandler { call,result ->
                when(call.method){
                    "start" -> result.success(mediaResult==null && vlcResult==null && scanResult==null &&
                        preview.start(call.argument<String>("id").orEmpty(),call.argument<String>("token").orEmpty(),
                            call.argument<Boolean>("audible")==true))
                    "stop" -> {preview.stop();result.success(null)}
                    "audible" -> {preview.audible(call.argument<Boolean>("value")==true);result.success(null)}
                    else -> result.notImplemented()
                }
            }
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger,"blofy/stream57/scan")
            .setMethodCallHandler { call,result ->
                when(call.method){
                    "available" -> result.success(packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY))
                    "scan" -> {
                        if(scanResult!=null || !packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)){
                            result.error("camera_unavailable","Camera unavailable",null)
                        }else{
                            scanResult=result
                            try{
                                IntentIntegrator(this).setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
                                    .setPrompt("امسح رمز الاشتراك").setBeepEnabled(false)
                                    .setOrientationLocked(false).initiateScan()
                            }catch(_:Exception){
                                scanResult=null
                                result.error("scan_failed","Cannot open scanner",null)
                            }
                        }
                    }
                    else -> result.notImplemented()
                }
            }
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger,"blofy/stream57/storage")
            .setMethodCallHandler { call,result ->
                if(call.method=="freeBytes") {
                    result.success(android.os.StatFs(filesDir.absolutePath).availableBytes)
                } else result.notImplemented()
            }
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger,"blofy/stream57/legacy")
            .setMethodCallHandler { call,result ->
                if (call.method !in setOf("session","statePage")) {
                    result.notImplemented()
                    return@setMethodCallHandler
                }
                Thread {
                    try {
                        val value=if(call.method=="session") LegacyStreamReader.session(applicationContext)
                        else LegacyStreamReader.statePage(applicationContext,call.argument<Int>("offset") ?: 0)
                        runOnUiThread { result.success(value) }
                    } catch (_:Exception) {
                        runOnUiThread { result.error("migration_failed","Legacy data could not be read safely",null) }
                    }
                }.start()
            }
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "blofy/stream57/playback")
            .setMethodCallHandler { call, result ->
                preview.stop()
                if (call.method == "openVlc") {
                    val url = call.argument<String>("url").orEmpty()
                    if (!url.matches(Regex("http://127\\.0\\.0\\.1:[0-9]{1,5}/[a-f0-9]{64}/video")) ||
                        mediaResult != null || vlcResult != null || !PendingVlc.set(VlcRequest(url,
                            (call.argument<Number>("resumeMs")?.toLong() ?: 0L).coerceAtLeast(0L)))) {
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
                if (call.method == "openExternal") {
                    val raw=call.argument<String>("url").orEmpty()
                    val uri=android.net.Uri.parse(raw)
                    if(raw.length>8192 || uri.scheme!="https" || uri.host.isNullOrBlank() ||
                        uri.userInfo!=null || uri.fragment!=null || mediaResult!=null || vlcResult!=null ||
                        !PendingPlayback.set(StreamPlaybackRequest(raw,"",call.argument<Boolean>("live")==true,
                            (call.argument<Number>("resumeMs")?.toLong() ?: 0L).coerceAtLeast(0L)))) {
                        result.error("invalid_external","Invalid or busy external source",null)
                        return@setMethodCallHandler
                    }
                    try {
                        mediaResult=result
                        startActivityForResult(Intent(this,StreamPlaybackActivity::class.java),mediaRequestCode)
                    } catch (_:Exception) {
                        PendingPlayback.take()
                        mediaResult=null
                        result.error("open_failed","Unable to open playback",null)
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
                    token, kind == "live", (call.argument<Number>("resumeMs")?.toLong() ?: 0L).coerceAtLeast(0L))
                if (mediaResult != null || vlcResult != null || !PendingPlayback.set(request)) {
                    result.error("busy", "Playback already opening", null)
                    return@setMethodCallHandler
                }
                try {
                    mediaResult = result
                    startActivityForResult(Intent(this, StreamPlaybackActivity::class.java), mediaRequestCode)
                } catch (_: Exception) {
                    PendingPlayback.take()
                    mediaResult = null
                    result.error("open_failed", "Unable to open playback", null)
                }
            }
    }
}
