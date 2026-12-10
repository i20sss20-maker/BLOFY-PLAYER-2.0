"""Account-scoped transport only. Do not change native renderers, decoder selection,
buffering, playlist loader, or production signing. Code activation remains gated
until the paid catalogue, identity migration, and device playback are certified."""
from pathlib import Path
import shutil
import sys
root=Path(sys.argv[1])
src=root/"app/src/main/java/com/ipvio/stream"
def patch(p,old,new,count=1):
    text=p.read_text()
    assert text.count(old)==count,(p.name,old,text.count(old))
    p.write_text(text.replace(old,new))
shutil.copyfile(Path(__file__).parent/"overlay/BlofyScopedPlayback.kt",src/"BlofyScopedPlayback.kt")
patch(root/"app/build.gradle.kts",'    implementation("androidx.media3:media3-exoplayer:1.11.1")',
    '    implementation("androidx.media3:media3-exoplayer:1.11.1")\n    implementation("androidx.media3:media3-datasource-okhttp:1.11.1")')
patch(src/"PlayerScreen.kt",
    'TapAwareDataSource.Factory(DownloadStore.playbackFactory(ctx, HostFailover.DataSourceWrapper.Factory(DefaultDataSource.Factory(ctx, http))))',
    'BlofyScopedPlayback.guard(ctx,DownloadStore.playbackFactory(ctx,BlofyScopedPlayback.network(ctx,HostFailover.DataSourceWrapper.Factory(DefaultDataSource.Factory(ctx,http)))))')
patch(src/"DownloadStore.kt",
    'DownloadManager(app, db, cache, DefaultDataSource.Factory(app, http), Executors.newFixedThreadPool(2))',
    'DownloadManager(app, db, cache, BlofyScopedPlayback.network(app, DefaultDataSource.Factory(app, http)), Executors.newFixedThreadPool(2))')
for name in ["LivePreview.kt","DualView.kt","MediaProbe.kt"]:
    patch(src/name,'HostFailover.DataSourceWrapper.Factory(DefaultDataSource.Factory(ctx, http))',
        'BlofyScopedPlayback.network(ctx,HostFailover.DataSourceWrapper.Factory(DefaultDataSource.Factory(ctx,http)))')
patch(src/"DetailScreen.kt",'fun openExternal(ctx: Context, url: String, title: String) {\n',
    '''fun openExternal(ctx: Context, url: String, title: String) {
    if(BlofyScopedPlayback.reserved(url)){
        AppToast.show(ctx,if(Lang.code()=="ar")"هذا المحتوى يعمل داخل BLOFY فقط." else "This content plays inside BLOFY only.",true)
        return
    }
''')
print("BLOFY_SECURE_MEDIA=STAGED_PLAYER_DOWNLOAD_PREVIEW_PROBE")


# BLOFY intelligent playback, first source-only stage. No build or signing.
patch(src/"PlayerScreen.kt",".setLoadControl(Mem.loadControl(ctx))",".setLoadControl(Mem.loadControl(ctx, live=req.live))",1)
patch(src/"Mem.kt","fun loadControl(ctx: Context): DefaultLoadControl {\n        val p = BufferLogic.scale(bufferPlan(tier(ctx)), BufferLogic.level(AppSettings.bufferMode, AppSettings.bufferLearned))","fun loadControl(ctx: Context, live:Boolean=false): DefaultLoadControl {\n        val tier=tier(ctx)\n        val base=bufferPlan(tier)\n        if(live){ base[0]=if(tier==0) 6_000 else 9_000; base[1]=if(tier==0) 18_000 else 25_000; base[2]=1_000; base[3]=3_000 }\n        val p = BufferLogic.scale(base, BufferLogic.level(AppSettings.bufferMode, AppSettings.bufferLearned))",1)
patch(src/"PlaybackLogic.kt","fun rank(q: String?): Int = when (q) { \"4K\" -> 4; \"FHD\", \"2K\" -> 3; \"HD\" -> 2; else -> 1 }","fun rank(q: String?): Int = when (q?.trim()?.uppercase(java.util.Locale.ROOT)) { \"8K\", \"4320P\" -> 5; \"4K\", \"2160P\", \"UHD\" -> 4; \"FHD\", \"2K\", \"1080P\", \"1440P\" -> 3; \"HD\", \"720P\" -> 2; else -> 1 }",1)
patch(src/"PlayerScreen.kt","        triedUrls.add(cur.url)\n        val curI = alts.indexOfFirst { it.url == cur.url }.coerceAtLeast(0)","        triedUrls.add(cur.url)\n        val curI = alts.indexOfFirst { it.url == cur.url }\n        if(curI<0)return false",1)
patch(src/"PlayerScreen.kt","    var retries by remember { mutableIntStateOf(0) }","    var retries by remember { mutableIntStateOf(0) }\n    val blofyRecovery=remember { BlofyPlaybackRecovery() }",1)
patch(src/"PlayerScreen.kt","    // Phone search shows what is playing now (also after switching / next episode)","    fun recoverLater(delayMs:Long, live:Boolean, reopen:()->Unit):Boolean {\n        if(!foreground || !player.playWhenReady || blofyRecovery.pending)return false\n        val ticket=blofyRecovery.admit(live)?:return false\n        val request=cur\n        blofyRecovery.pending=true\n        h.postDelayed({\n            if(ticket==blofyRecovery.generation){\n                blofyRecovery.pending=false\n                if(cur==request && foreground && player.playWhenReady)reopen()\n            }\n        },delayMs)\n        return true\n    }\n\n    // Phone search shows what is playing now (also after switching / next episode)",1)
patch(src/"PlayerScreen.kt","if (player.playbackState == Player.STATE_BUFFERING && player.playWhenReady && !pError) {","if (foreground && player.playbackState == Player.STATE_BUFFERING && player.playWhenReady && !pError) {",1)
patch(src/"PlayerScreen.kt","                        wdTries++; bufSince = nowT\n                        msg = if (cur.live) \"Verbindung hängt – neuer Versuch ($wdTries)\" else \"Verbindung hängt – neuer Versuch ($wdTries/2)\"\n                        if (cur.live && cur.archive == null) LiveTimeshift.reconnect(player) else player.prepare()","                        bufSince=nowT\n                        if(recoverLater(300L,cur.live) {\n                            if(cur.live && cur.archive==null)LiveTimeshift.reconnect(player) else player.prepare()\n                        }){\n                            wdTries++\n                            msg=if(Lang.code()==\"ar\")\"جاري استعادة التشغيل…\" else \"Recovering playback…\"\n                        }else if(!blofyRecovery.pending){\n                            pError=true\n                            buffering=false\n                            msg=if(Lang.code()==\"ar\")\"تعذر استعادة البث. أعد المحاولة.\" else \"Playback recovery exhausted. Please retry.\"\n                        }",1)
patch(src/"PlayerScreen.kt","                    if (player.playbackState == Player.STATE_READY) wdTries = 0","                    if (player.playbackState == Player.STATE_READY && blofyRecovery.stable(android.os.SystemClock.elapsedRealtime())) { wdTries=0; retries=0 }",1)
patch(src/"PlayerScreen.kt","                pError = true\n                readySince = 0L","                if(blofyRecovery.pending)return\n                pError = true\n                readySince = 0L",1)
patch(src/"PlayerScreen.kt","                if (retries < (if (liveNow) 50 else 3) && !isPermanentHttp(status) && !decoder) {","                if (retries < (if (liveNow) 6 else 3) && !isPermanentHttp(status) && (status !in 400..499 || status==408) && !decoder && foreground && player.playWhenReady && blofyRecovery.available(liveNow)) {",1)
patch(src/"PlayerScreen.kt","                    h.postDelayed({ if (liveNow) LiveTimeshift.reconnect(player) else player.prepare() }, LiveRecoverLogic.retryDelayMs(liveNow, retries, e.errorCode))","                    recoverLater(LiveRecoverLogic.retryDelayMs(liveNow,retries,e.errorCode),liveNow) {\n                        if(liveNow)LiveTimeshift.reconnect(player) else player.prepare()\n                    }",1)
patch(src/"PlayerScreen.kt","                    msg = null; retries = 0; boomerFail = false","                    msg = null; boomerFail = false\n                    blofyRecovery.cancelPending()",1)
patch(src/"PlayerScreen.kt","                        h.postDelayed({ LiveTimeshift.reconnect(player) }, 800L)","                        if(!recoverLater(800L,true){LiveTimeshift.reconnect(player)} && !blofyRecovery.pending){\n                            buffering=false\n                            msg=if(Lang.code()==\"ar\")\"انتهى البث وتعذرت استعادته.\" else \"Live stream ended; recovery unavailable.\"\n                        }",1)
patch(src/"PlayerScreen.kt","            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }","            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying; blofyRecovery.playing(isPlaying,android.os.SystemClock.elapsedRealtime()) }",1)
patch(src/"PlayerScreen.kt","            h.removeCallbacksAndMessages(null)","            blofyRecovery.cancelPending()\n            h.removeCallbacksAndMessages(null)",1)
patch(src/"PlayerScreen.kt","                    resumeAfter = player.playWhenReady\n                    player.pause()","                    resumeAfter = player.playWhenReady\n                    blofyRecovery.cancelPending()\n                    player.pause()",1)
patch(src/"PlayerScreen.kt","                    if (player.playerError != null) {\n                        retries = 0\n                        msg = \"Verbindung wieder da – lade neu …\"\n                        if (cur.live) player.seekToDefaultPosition()\n                        player.prepare()\n                    }","                    if (player.playerError != null && foreground && player.playWhenReady) {\n                        recoverLater(500L,cur.live){\n                            if(cur.live)player.seekToDefaultPosition()\n                            player.prepare()\n                        }\n                    }",1)
patch(src/"PlayerScreen.kt","    LaunchedEffect(cur.url) {\n        readyOnce = false; stalls = emptyList()","    LaunchedEffect(cur.url,cur.itemId,cur.season,cur.episode) {\n        blofyRecovery.reset()\n        readyOnce = false; stalls = emptyList()",1)
patch(src/"PlayerScreen.kt","        liveEnds = 0; readySince = 0L","        liveEnds = 0; readySince = 0L; audioFallbacks=0",1)
patch(src/"PlayerScreen.kt","        if (cur.live && cur.archive == null && (LiveTimeshift.wanted(playUrl) || Recorder.isRecording(cur.itemId))) {","        if (cur.live && cur.archive == null && LiveTimeshift.wanted(playUrl)) {",1)
patch(src/"PlayerScreen.kt","                            val canRec = cur.archive == null && TapLogic.tappable(resolvedUrl.ifEmpty { cur.url })","                            val canRec = false // recording depends on the disabled local time-shift tap",1)
patch(src/"LiveTimeshift.kt","        timeshift = p.getBoolean(\"ts\", false)","        timeshift = false",1)
patch(src/"LiveTimeshift.kt","fun setTimeshift(c: Context, v: Boolean) { timeshift = v; save(c) }","fun setTimeshift(c: Context, v: Boolean) { timeshift = false; save(c) }",1)
patch(src/"LiveTimeshift.kt","fun wanted(url: String, forRecording: Boolean = false): Boolean = (LiveSettings.timeshift || forRecording) && TapLogic.tappable(url)","fun wanted(url: String, forRecording: Boolean = false): Boolean = false",1)
patch(src/"LiveSettingsUi.kt","    SectionTitle(\"Zurückspulen und Aufnehmen\")\n    ToggleRow(\n        \"Live TV zurückspulen\",\n        \"Speichert den laufenden Sender auf dem Gerät. Dann kannst du pausieren, ohne etwas zu verpassen, mit den Spultasten zurückspringen und mit „Zurück zu Live“ wieder aufholen. Gilt für normale Live-Streams (nicht HLS).\",\n        LiveSettings.timeshift\n    ) { LiveSettings.setTimeshift(ctx, it) }\n    val mbs = LiveSettings.BUFFER_MB\n    val mbLabels = mbs.map { if (it >= 1024) \"${it / 1024} GB\" else \"$it MB\" }\n    SelectRow(\"Puffergröße\", mbLabels[mbs.indexOf(LiveSettings.bufferMb).coerceAtLeast(0)], mbLabels, mbs.indexOf(LiveSettings.bufferMb).coerceAtLeast(0)) {\n        LiveSettings.setBufferMb(ctx, mbs[it])\n    }\n    Hint(\"Ungefähr: 512 MB reichen für 10–20 Minuten in HD. Der Puffer wird beim Schließen des Players gelöscht.\")\n    val dirs = remember { Recorder.dirs(ctx) }\n    val labels = dirs.mapIndexed { i, f -> Recorder.dirLabel(ctx, i, f) }\n    SelectRow(\"Speicherort für Aufnahmen\", labels.getOrElse(LiveSettings.recDir) { labels.first() }, labels, LiveSettings.recDir.coerceIn(0, labels.lastIndex)) {\n        LiveSettings.setRecDir(ctx, it)\n    }\n    val pads = listOf(0, 2, 3, 5, 10, 15)\n    SelectRow(\"Nachlauf nach Sendungsende\", \"${LiveSettings.recPad} min\", pads.map { \"$it min\" }, pads.indexOf(LiveSettings.recPad).coerceAtLeast(0)) {\n        LiveSettings.setRecPad(ctx, pads[it])\n    }\n    Hint(\"Aufnehmen: im Player bei einem Sender auf den roten Knopf. Die laufende Sendung wird bis zu ihrem Ende laut TV-Guide aufgenommen, beginnt sie schon im Puffer, auch von ihrem Anfang an. Schaust du währenddessen einen anderen Sender, braucht das eine zweite Verbindung zu deinem Anbieter. Aufnahmen liegen im App-Ordner und werden beim Deinstallieren der App gelöscht.\")\n","    Hint(if(Lang.code()==\"ar\")\"البث المباشر بدون تخزين زمني محلي. التسجيلات السابقة تبقى متاحة.\" else \"Live playback uses no local time shift. Existing recordings remain available.\")\n",1)
patch(src/"LivePreview.kt","    val run = active && resumed && !DevicePerf.reduceVisuals && !DemoMode.active && item.kind == Kind.LIVE","    val run = active && resumed && !AppNav.playing && !PlaylistStore.loading && !DevicePerf.reduceVisuals && !DemoMode.active && item.kind == Kind.LIVE",1)
(src/"BlofyPlaybackRecovery.kt").write_text("package com.ipvio.stream\n\n/** Shared retry budget for watchdog, network errors and clean live EOF. All calls on player looper. */\ninternal class BlofyPlaybackRecovery {\n    var generation=0L\n        private set\n    var pending=false\n    private var attempts=0\n    private var playingSince:Long?=null\n    fun available(live:Boolean)=attempts < (if(live)6 else 3)\n    fun admit(live:Boolean):Long? {\n        if(pending || !available(live))return null\n        attempts++\n        return generation\n    }\n    fun cancelPending(){generation++;pending=false}\n    fun reset(){cancelPending();attempts=0;playingSince=null}\n    fun playing(value:Boolean,now:Long){if(value){if(playingSince==null)playingSince=now}else playingSince=null}\n    fun stable(now:Long):Boolean{\n        val start=playingSince?:return false\n        if(now-start<60_000L)return false\n        attempts=0\n        return true\n    }\n}\n")
print("BLOFY_PLAYBACK_STAGE_A=LIVE_VOD_BUFFERS,BOUNDED_RECOVERY,8K_RANK,NO_LOCAL_TIMESHIFT,SCOPED_TRANSPORT")

(root/"app/src/test/java/com/ipvio/stream/BlofyPlaybackRecoveryTest.kt").write_text("package com.ipvio.stream\n\nimport org.junit.Assert.*\nimport org.junit.Test\n\nclass BlofyPlaybackRecoveryTest {\n    @Test fun liveAndVodHaveBoundedBudgets(){\n        val r=BlofyPlaybackRecovery()\n        repeat(3){assertNotNull(r.admit(false))}\n        assertNull(r.admit(false))\n        r.reset()\n        repeat(6){assertNotNull(r.admit(true))}\n        assertNull(r.admit(true))\n    }\n    @Test fun pendingRecoveryCannotBeDuplicatedOrSurviveSourceChange(){\n        val r=BlofyPlaybackRecovery()\n        val ticket=r.admit(true)\n        r.pending=true\n        assertNull(r.admit(true))\n        r.reset()\n        assertFalse(r.pending)\n        assertNotEquals(ticket,r.generation)\n    }\n    @Test fun onlyContinuousPlayingResetsBudget(){\n        val r=BlofyPlaybackRecovery()\n        repeat(3){r.admit(false)}\n        r.playing(true,1000)\n        assertFalse(r.stable(60999))\n        r.playing(false,61000)\n        assertFalse(r.stable(120000))\n        assertNull(r.admit(false))\n        r.playing(true,121000)\n        assertTrue(r.stable(181000))\n        assertNotNull(r.admit(false))\n    }\n    @Test fun knownEightKCanFallBackToFourK(){\n        assertEquals(5,QualityLogic.rank(\"8K\"))\n        assertEquals(1,QualityLogic.fallback(listOf(\"8K\",\"4K\",\"FHD\"),0,setOf(0)))\n    }\n}\n")

# Stage B: optional compatibility engine and network transport. Source changes only.
patch(root/"app/build.gradle.kts",'    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1")','    implementation("io.put:media3-ffmpeg-decoder:1.11.1+2")\n    implementation("org.videolan.android:libvlc-all:3.7.6")\n    implementation("androidx.media3:media3-datasource-cronet:1.11.1")\n    implementation("com.google.android.gms:play-services-cronet:18.1.0")')
shutil.copyfile(Path(__file__).parent/"overlay/BlofyEngine.kt",src/"BlofyEngine.kt")
patch(src/"PlayerScreen.kt",'fun PlayerScreen(req: PlayReq, zapList: List<Item>, liveAll: List<Item>, seriesItem: Item? = null, onXrayPerson: (PersonRef) -> Unit = {}, onBack: () -> Unit) {','''fun PlayerScreen(req: PlayReq, zapList: List<Item>, liveAll: List<Item>, seriesItem: Item? = null, onXrayPerson: (PersonRef) -> Unit = {}, onBack: () -> Unit) {
    val ctx=LocalContext.current
    val mode=remember(req){BlofyEnginePrefs.engine(ctx)}
    var native by remember(req){mutableStateOf(req)}
    var fallback by remember(req){mutableStateOf(req.takeIf{mode>=2&&BlofyEnginePrefs.vlcAllowed(it)})}
    var usedVlc by remember(req){mutableStateOf(fallback!=null)}
    val vlc=fallback
    if(vlc!=null){
        BlofyVlcScreen(vlc,mode==3,{at->native=at;fallback=null},onBack)
    }else{
        androidx.compose.runtime.key(native){
            BlofyMedia3Screen(native,zapList,liveAll,seriesItem,onXrayPerson,{candidate->
                if(mode==0&&!usedVlc&&BlofyEnginePrefs.vlcAllowed(candidate)){
                    usedVlc=true;fallback=candidate;true
                }else false
            },onBack)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun BlofyMedia3Screen(req: PlayReq,zapList:List<Item>,liveAll:List<Item>,seriesItem:Item?,onXrayPerson:(PersonRef)->Unit,onCompatibility:(PlayReq)->Boolean,onBack:()->Unit) {''')
patch(src/"PlayerScreen.kt",'BlofyScopedPlayback.network(ctx,HostFailover.DataSourceWrapper.Factory(DefaultDataSource.Factory(ctx,http)))','BlofyScopedPlayback.network(ctx,HostFailover.DataSourceWrapper.Factory(BlofyNetwork.factory(ctx,http)))')
patch(src/"PlayerScreen.kt",'                    if (switchSource(if (decoder) "Format nicht abspielbar" else "Quelle gestört", sameFirst = !decoder)) { pError = false; msg = null }','''                    if (switchSource(if (decoder) "Format nicht abspielbar" else "Quelle gestört", sameFirst = !decoder)) { pError = false; msg = null }
                    else if(decoder && foreground && onCompatibility(cur.copy(startMs=player.currentPosition.takeIf{it>0L}?:cur.startMs))) { saveProgress(); player.stop(); return }''')
patch(src/"SettingsHub.kt",'    val steps = listOf(5, 10, 15, 30, 60)','    BlofyEngineSettings(ctx)\n    val steps = listOf(5, 10, 15, 30, 60)')
patch(src/"SoftAudio.kt",'            val c = Class.forName("androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer")','''            val lib=Class.forName("androidx.media3.decoder.ffmpeg.FfmpegLibrary")
            check(lib.getMethod("isAvailable").invoke(null)==true)
            val c = Class.forName("androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer")''')
with (root/"BLOFY-NOTICE.md").open("a") as out:
    out.write("\\nPlayback dependencies: Media3 1.11.1, io.put FFmpeg decoder 1.11.1+2 (Apache-2.0/LGPL-2.1-or-later), VideoLAN LibVLC 3.7.6 (LGPL-2.1-or-later), Cronet via Google Play Services. Include corresponding licenses and sources before distribution.\\n")
print("BLOFY_PLAYBACK_STAGE_B=VLC_EXTERNAL_VOD,CRONET_OPTIONAL,OKHTTP_HTTP_FALLBACK,FFMPEG_ALIGNED")

# Recover no-first-frame VOD through the same gated compatibility route.
patch(src/"PlayerScreen.kt",'                    if(!switchSource("Video frame not rendered")) {','''                    if(!switchSource("Video frame not rendered")) {
                        if(onCompatibility(cur.copy(startMs=player.currentPosition.takeIf{it>0L}?:cur.startMs))){
                            saveProgress();player.stop();return
                        }''')

# Only select a real, device-supported lower rendition in the same Media3 stream.
# A fixed 8K file cannot be converted to 4K by changing track parameters.
patch(src/"PlayerScreen.kt",'    var audioFallbacks by remember { mutableIntStateOf(0) }','''    var audioFallbacks by remember { mutableIntStateOf(0) }
    var videoFallbackUsed by remember { mutableStateOf(false) }
    fun lowerVideoTrack(error:PlaybackException):Boolean {
        if(videoFallbackUsed||cur.live||!PlaybackPrefs.autoFallback)return false
        val format=(error as? androidx.media3.exoplayer.ExoPlaybackException)?.rendererFormat?:player.videoFormat?:return false
        if(format.sampleMimeType?.startsWith("video/")!=true||format.width<=0||format.height<=0)return false
        val oldPixels=format.width.toLong()*format.height
        val candidate=player.currentTracks.groups.filter{it.type==C.TRACK_TYPE_VIDEO}
            .flatMap{group->(0 until group.length).mapNotNull{idx->
                val f=group.getTrackFormat(idx)
                if(group.isTrackSupported(idx)&&f.width>0&&f.height>0&&f.width.toLong()*f.height<oldPixels)
                    Triple(group,idx,f.width.toLong()*f.height)
                else null
            }}.maxByOrNull{it.third}?:return false
        videoFallbackUsed=true
        val at=player.currentPosition.takeIf{it>0L}?:cur.startMs.coerceAtLeast(0L)
        player.trackSelectionParameters=player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(candidate.first.mediaTrackGroup,candidate.second)).build()
        player.seekTo(at);player.prepare();pError=false
        notice=if(Lang.code()=="ar")"تم اختيار مسار فيديو أقل ومتوافق مع الجهاز" else "Selected a supported lower video rendition"
        return true
    }''')
patch(src/"PlayerScreen.kt",'                if (decoder && audioFallback()) return','                if (decoder && audioFallback()) return\n                if (decoder && foreground && player.playWhenReady && lowerVideoTrack(e)) return')
patch(src/"PlayerScreen.kt",'        blofyRecovery.reset()\n        readyOnce = false; stalls = emptyList()','''        blofyRecovery.reset()
        if(videoFallbackUsed){
            player.trackSelectionParameters=player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
            videoFallbackUsed=false
        }
        readyOnce = false; stalls = emptyList()''')
