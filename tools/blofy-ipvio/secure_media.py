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
# The selected Media3 1.11.1 FFmpeg AAR requires API 26. Do not override its manifest.
# Android 8.0+ remains supported by minSdk, including the owner-required Android 9 TVs.
patch(root/"app/build.gradle.kts","        minSdk = 24","        minSdk = 26")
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
# The packaged preview has its own 1.5-second dwell and load control.
# Reduce only that preview's startup; retain one player and full-screen buffers.
patch(src/"LivePreview.kt","delay(BillboardLogic.LIVE_PREVIEW_DELAY_MS)","delay(minOf(BillboardLogic.LIVE_PREVIEW_DELAY_MS, 350L))",1)
patch(src/"LivePreview.kt",".setBufferDurationsMs(2_500, 8_000, 1_000, 1_500)",".setBufferDurationsMs(2_500, 8_000, 750, 1_500)",1)
print("BLOFY_PLAYBACK_STAGE_A=LIVE_VOD_BUFFERS,BOUNDED_RECOVERY,8K_RANK,NO_LOCAL_TIMESHIFT,SCOPED_TRANSPORT")

(root/"app/src/test/java/com/ipvio/stream/BlofyPlaybackRecoveryTest.kt").write_text("package com.ipvio.stream\n\nimport org.junit.Assert.*\nimport org.junit.Test\n\nclass BlofyPlaybackRecoveryTest {\n    @Test fun liveAndVodHaveBoundedBudgets(){\n        val r=BlofyPlaybackRecovery()\n        repeat(3){assertNotNull(r.admit(false))}\n        assertNull(r.admit(false))\n        r.reset()\n        repeat(6){assertNotNull(r.admit(true))}\n        assertNull(r.admit(true))\n    }\n    @Test fun pendingRecoveryCannotBeDuplicatedOrSurviveSourceChange(){\n        val r=BlofyPlaybackRecovery()\n        val ticket=r.admit(true)\n        r.pending=true\n        assertNull(r.admit(true))\n        r.reset()\n        assertFalse(r.pending)\n        assertNotEquals(ticket,r.generation)\n    }\n    @Test fun onlyContinuousPlayingResetsBudget(){\n        val r=BlofyPlaybackRecovery()\n        repeat(3){r.admit(false)}\n        r.playing(true,1000)\n        assertFalse(r.stable(60999))\n        r.playing(false,61000)\n        assertFalse(r.stable(120000))\n        assertNull(r.admit(false))\n        r.playing(true,121000)\n        assertTrue(r.stable(181000))\n        assertNotNull(r.admit(false))\n    }\n    @Test fun selectedQualityIsPreserved(){\n        assertEquals(5,QualityLogic.rank(\"8K\"))\n        assertNull(QualityLogic.sameQuality(listOf(\"8K\",\"4K\",\"FHD\"),0,setOf(0)))\n        assertEquals(1,QualityLogic.sameQuality(listOf(\"8K\",\"4320P\",\"4K\"),0,setOf(0)))\n        assertNull(QualityLogic.sameQuality(listOf(\"2K\",\"FHD\"),0,setOf(0)))\n    }\n}\n")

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
        BlofyVlcScreen(vlc,mode==3,{at->native=at;fallback=null},onBack,autoReturnToNative=mode>=2)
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

patch(src/"PlaybackLogic.kt","    fun fallback(qs: List<String?>, current: Int, tried: Set<Int>, sameFirst: Boolean = false): Int? {","    // Recovery must never silently replace the chosen VOD edition with a lower quality.\n    fun sameQuality(qs:List<String?>,current:Int,tried:Set<Int>):Int? {\n        fun canonical(q:String?):String?=when(q?.trim()?.uppercase(java.util.Locale.ROOT)){\n            \"8K\",\"4320P\"->\"8K\"\n            \"4K\",\"2160P\",\"UHD\"->\"4K\"\n            \"2K\",\"1440P\",\"QHD\"->\"2K\"\n            \"FHD\",\"1080P\"->\"FHD\"\n            \"HD\",\"720P\"->\"HD\"\n            \"SD\",\"480P\"->\"SD\"\n            else->null\n        }\n        val chosen=canonical(qs.getOrNull(current))?:return null\n        return qs.indices.firstOrNull{it!=current&&it !in tried&&canonical(qs[it])==chosen}\n    }\n    fun fallback(qs: List<String?>, current: Int, tried: Set<Int>, sameFirst: Boolean = false): Int? {")
patch(src/"PlayerScreen.kt","        val ni = QualityLogic.fallback(alts.map { it.quality }, curI, tried, sameFirst) ?: return false\n        // 4K had to give way because of stutter/decoder: counts for the learned device limit (a dead link does not)\n        if (!sameFirst && QualityLogic.rank(alts[curI].quality) >= 4 && QualityLogic.rank(alts[ni].quality) < 4) PlaybackPrefs.note4kTrouble(ctx)","        val ni = QualityLogic.sameQuality(alts.map { it.quality },curI,tried) ?: return false")
patch(src/"SettingsExtra.kt","        \"Bei Störung automatisch wechseln\",\n        \"Ruckelt ein Titel mehrmals oder lässt er sich nicht abspielen, nimmt die App eine andere (kleinere) Quelle desselben Titels – an derselben Stelle.\",","        if(Lang.code()==\"ar\")\"استعادة التشغيل بنفس الجودة\" else \"Recover at the same quality\",\n        if(Lang.code()==\"ar\")\"يُحافظ على الجودة المختارة. تغيير الجودة يدوي فقط.\" else \"Keep the selected source quality. Change quality manually.\",")

print("BLOFY_VOD_QUALITY_LOCK=NO_AUTOMATIC_LOWER_EDITION_OR_RENDITION_RECOVERY")

# Preserve the user-selected edition even at initial playback or resume.
patch(src/"MainActivity.kt","                val chosen = alts.indexOfFirst { it.url == url }.coerceAtLeast(0)\n                val cap = PlaybackPrefs.cap(ctx)\n                val best = QualityLogic.order(alts.map { it.quality }, cap).first()\n                val rc = QualityLogic.rank(alts[chosen].quality)\n                // Quality chosen explicitly on the detail page takes precedence over the automatic mode\n                val vp = VariantPref.get(ctx, item.id)\n                // Explicitly chosen source (detail page, round 14) before explicitly chosen quality before automatic\n                val fixedSrc = vp.third?.let { l -> alts.indexOfFirst { it.label == l } }?.takeIf { it >= 0 }\n                val fixed = vp.first?.let { q -> alts.indexOfFirst { it.quality == q } }?.takeIf { it >= 0 }\n                if (fixedSrc != null && !DeadLinks.isDead(alts[fixedSrc].url)) {\n                    playUrl = alts[fixedSrc].url\n                } else if (fixed != null) {\n                    playUrl = alts[fixed].url\n                } else if (PlaybackPrefs.quality == QualityLogic.AUTO && rc > cap && QualityLogic.rank(alts[best].quality) <= cap) {\n                    playUrl = alts[best].url\n                    note = (alts[chosen].quality ?: \"Diese Qualität\") + \" passt nicht zu diesem Gerät – spiele \" + (alts[best].quality ?: \"SD\")\n                } else if (DeadLinks.isDead(url)) {\n                    // chosen source is known to be broken: take another one right away\n                    alts.indices.firstOrNull { it != chosen && !DeadLinks.isDead(alts[it].url) }?.let { playUrl = alts[it].url; note = \"Quelle gestört – spiele eine andere\" }\n                }","                // Preserve the exact URL selected by the viewer, including 4K/8K.\n                // Only equivalent, same-language quality is eligible for recovery.\n                val chosen=alts.indexOfFirst{it.url==url}\n                if(chosen>=0&&PlaybackPrefs.autoFallback&&DeadLinks.isDead(url)){\n                    val unavailable=alts.indices.filter{DeadLinks.isDead(alts[it].url)}.toSet()+chosen\n                    QualityLogic.sameQuality(alts.map{it.quality},chosen,unavailable)?.let{\n                        playUrl=alts[it].url\n                        note=if(Lang.code()==\"ar\")\"استعادة المصدر بنفس الجودة\" else \"Recovering at the same quality\"\n                    }\n                }")
patch(src/"PlaybackLogic.kt","HIGHEST -> 4","HIGHEST -> 5")

patch(src/"PlayerScreen.kt","        val tried = alts.indices.filter { alts[it].url in triedUrls }.toSet()","        val chosenLanguage=alts[curI].lang\n        val tried=alts.indices.filter{alts[it].url in triedUrls || alts[it].lang!=chosenLanguage}.toSet()")
patch(root/"app/src/test/java/com/ipvio/stream/PlaybackLogicTest.kt","assertEquals(4, QualityLogic.cap(QualityLogic.HIGHEST, 2))","assertEquals(5, QualityLogic.cap(QualityLogic.HIGHEST, 2))")

# Failed download initialization must not leave the offline cache locked. Never remove cached files.
patch(src/"DownloadStore.kt","        val m = DownloadManager(app, db, cache, BlofyScopedPlayback.network(app, DefaultDataSource.Factory(app, http)), Executors.newFixedThreadPool(2))","        val executor=Executors.newFixedThreadPool(2)\n        val m=try{\n            DownloadManager(app,db,cache,BlofyScopedPlayback.network(app,DefaultDataSource.Factory(app,http)),executor)\n        }catch(e:Exception){\n            // A failed manager must not leave the directory locked on subsequent attempts.\n            executor.shutdownNow()\n            runCatching{cache.release()}\n            store=null\n            throw e\n        }")

# Keep Media3's disk-low requirement even when Wi-Fi-only is disabled.
patch(src/"DownloadStore.kt",
    'Requirements(if (wifi) Requirements.NETWORK_UNMETERED else Requirements.NETWORK)',
    'Requirements((if (wifi) Requirements.NETWORK_UNMETERED else Requirements.NETWORK) or Requirements.DEVICE_STORAGE_NOT_LOW)')

# Migration must include nested SimpleCache span directories. Never overwrite
# an existing target or remove originals before durable preference commit.
patch(src/"DownloadStore.kt",'''        val files = from.listFiles()?.filter { it.isFile } ?: emptyList()
        val size = files.sumOf { it.length() }
        if (!DownloadMoveLogic.hasRoom(size, base.usableSpace)) return@withContext DownloadMoveLogic.MSG_ROOM
        val copies = mutableListOf<File>()
        try {
            // Engine stopped first: the cache index is written and nothing writes into the folder during the copy
            app.stopService(Intent(app, VodDownloadService::class.java))
            release()
            to.mkdirs()
            for (f in files) {
                val t = File(to, f.name)
                copies.add(t)
                f.copyTo(t, overwrite = true)
                if (t.length() != f.length()) throw java.io.IOException("copy size differs")
            }
        } catch (e: Exception) {
            copies.forEach { runCatching { it.delete() } }
            return@withContext DownloadMoveLogic.MSG_FAILED
        }
        prefs(app).edit().putString(baseKey(), base.absolutePath).commit()
        files.forEach { runCatching { it.delete() } }
        null''','''        val selectedKey=baseKey()
        if(to.exists()||!from.isDirectory||baseDirs(app).none{it.absolutePath==base.absolutePath})
            return@withContext DownloadMoveLogic.MSG_FAILED
        var created=false
        var committed=false
        var pointerAttempted=false
        try {
            withContext(Dispatchers.Main.immediate){
                app.stopService(Intent(app,VodDownloadService::class.java))
                release()
            }
            if(selectedKey!=baseKey()||AppNav.playing) return@withContext DownloadMoveLogic.MSG_FAILED
            val files=from.walkTopDown().onFail{_,e->throw e}.filter{it.isFile}.toList()
            val size=files.sumOf{it.length()}
            if(!DownloadMoveLogic.hasRoom(size,base.usableSpace)) return@withContext DownloadMoveLogic.MSG_ROOM
            // mkdir, not mkdirs: refuse to touch a target that appeared concurrently.
            if(!to.mkdir()) return@withContext DownloadMoveLogic.MSG_FAILED
            created=true
            for(f in files){
                val t=File(to,f.relativeTo(from).path)
                check(t.canonicalPath.startsWith(to.canonicalPath+File.separator))
                check(t.parentFile?.let{it.isDirectory||it.mkdirs()}==true)
                f.copyTo(t,overwrite=false)
                check(t.length()==f.length())
            }
            if(selectedKey!=baseKey()||AppNav.playing||manager!=null)
                return@withContext DownloadMoveLogic.MSG_FAILED
            pointerAttempted=true
            committed=prefs(app).edit().putString(selectedKey,base.absolutePath).commit()
            if(!committed) return@withContext DownloadMoveLogic.MSG_FAILED
            // Preserve source until the durable pointer selects the complete new tree.
            files.forEach{runCatching{it.delete()}}
            from.walkBottomUp().filter{it.isDirectory}.forEach{runCatching{it.delete()}}
            null
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){DownloadMoveLogic.MSG_FAILED}
        finally{
            // A failed commit can still update in-memory preferences. Keep both
            // trees if the pointer write was attempted but durability is uncertain.
            if(created&&!committed&&!pointerAttempted)runCatching{to.deleteRecursively()}
        }''')
print("BLOFY_STORAGE=LOW_DISK_REQUIREMENT,NESTED_CACHE_MOVE,NO_DESTINATION_OVERWRITE,DURABLE_POINTER_BEFORE_DELETE")

# Never assume a failed manager inspection means there are no active transfers.
patch(src/"DownloadStore.kt",'''            manager(app).currentDownloads.count { it.state == Download.STATE_DOWNLOADING || it.state == Download.STATE_QUEUED }
        }.getOrDefault(0)''','''            withContext(Dispatchers.Main.immediate){
                manager(app).currentDownloads.count { it.state == Download.STATE_DOWNLOADING || it.state == Download.STATE_QUEUED || it.state == Download.STATE_RESTARTING || it.state == Download.STATE_REMOVING }
            }
        }.getOrElse{if(it is kotlinx.coroutines.CancellationException)throw it;return@withContext DownloadMoveLogic.MSG_FAILED}''')
# Also enforce the selected download volume's existing free-space floor on
# explicit resume, not just on the first enqueue. System disk-low requirements
# alone cannot describe the capacity of a removable volume.
patch(src/"DownloadStore.kt",'''    fun resume(c: Context, id: String) =
        DownloadService.sendSetStopReason(c, VodDownloadService::class.java, id, Download.STOP_REASON_NONE, false)''','''    fun resume(c: Context, id: String) {
        if(!DownloadLogic.hasRoom(freeBytes(c))){
            AppToast.show(c,if(Lang.code()=="ar")"مساحة التخزين غير كافية لاستئناف التنزيل." else "Not enough storage to resume download.",true)
            return
        }
        DownloadService.sendSetStopReason(c,VodDownloadService::class.java,id,Download.STOP_REASON_NONE,false)
    }''')
print("BLOFY_STORAGE_RESUME=SELECTED_VOLUME_FLOOR,FAIL_CLOSED_MOVE_INSPECTION")

# The manager is created on the application looper. Moving is rare, but
# releasing it from the IO dispatcher can fail and leave the cache locked.
# Propagate release failure so the copy never proceeds against a live cache.
patch(src/"DownloadStore.kt",'''        runCatching { manager?.release() }
        runCatching { store?.release() }
        manager = null
        store = null''','''        manager?.release()
        manager = null
        store?.release()
        store = null''')
print("BLOFY_STORAGE_MOVE_LOOPER=MAIN_MANAGER_INSPECTION_AND_RELEASE,IO_FILE_COPY")

# Sample the exact volume opened by SimpleCache, not a newly selected fallback.
# The IO probe never initializes a cache or touches existing download bytes.
patch(src/"DownloadStore.kt","    private var store: SimpleCache? = null",'''    private var store: SimpleCache? = null
    private var volumeWatch:kotlinx.coroutines.Job?=null
    private const val STORAGE_STOP_REASON=2''')
patch(src/"DownloadStore.kt","        manager?.release()\n        manager = null",'''        volumeWatch?.cancel();volumeWatch=null
        manager?.release()
        manager = null''')
patch(src/"DownloadStore.kt","        manager = m\n        bg.launch { cleanup(app) }",'''        manager = m
        volumeWatch?.cancel()
        volumeWatch=bg.launch{
            while(true){
                kotlinx.coroutines.delay(5_000L)
                val active=withContext(Dispatchers.Main.immediate){
                    manager===m&&m.currentDownloads.any{
                        it.state==Download.STATE_DOWNLOADING||it.state==Download.STATE_QUEUED
                    }
                }
                if(!active)continue
                val free=runCatching{if(dir.isDirectory)dir.usableSpace else 0L}.getOrDefault(0L)
                if(!DownloadLogic.hasRoom(free)){
                    withContext(Dispatchers.Main.immediate){
                        if(manager===m){
                            m.currentDownloads.filter{
                                it.state==Download.STATE_DOWNLOADING||it.state==Download.STATE_QUEUED
                            }.forEach{m.setStopReason(it.request.id,STORAGE_STOP_REASON)}
                        }
                    }
                }
            }
        }
        bg.launch { cleanup(app) }''')
# The manager replays completed rows on initialization; do not rewrite the
# same entire preference list or reorder completed records on each restart.
patch(src/"DownloadStore.kt",'''        runCatching { prefs(c).edit().putString(doneKey(), DoneListLogic.encode(DoneListLogic.add(doneList(c), item))).apply() }''','''        runCatching {
            val existing=doneList(c)
            if(existing.count{it.id==item.id}!=1||existing.none{it==item})
                prefs(c).edit().putString(doneKey(),DoneListLogic.encode(DoneListLogic.add(existing,item))).apply()
        }''')
print("BLOFY_VOLUME_WATCH=EXACT_CACHE_VOLUME,PAUSE_LOW_SPACE_NO_DELETE,DEDUP_COMPLETED_WRITES")

# Requeue failed downloads in place; removing the request first destroys
# previously cached bytes and races against the delayed re-add.
patch(src/"DownloadStore.kt",'''        DownloadService.sendRemoveDownload(c, VodDownloadService::class.java, id, false)
        Handler(Looper.getMainLooper()).postDelayed({
            DownloadService.sendAddDownload(c, VodDownloadService::class.java, request, true)
        }, 500L)''','''        if(!DownloadLogic.hasRoom(freeBytes(c))){
            AppToast.show(c,if(Lang.code()=="ar")"مساحة التخزين غير كافية لإعادة التنزيل." else "Not enough storage to retry download.",true)
            return
        }
        DownloadService.sendAddDownload(c,VodDownloadService::class.java,request,true)''')
# Release the selected source on an unsuccessful open, and clear references
# even if the source itself reports an exception during close.
patch(src/"DownloadStore.kt",'''        current = d
        return d.open(dataSpec)''','''        current=d
        return try{d.open(dataSpec)}catch(e:Exception){
            current=null
            runCatching{d.close()}
            throw e
        }''')
patch(src/"DownloadStore.kt",'''        current?.close()
        current = null''','''        val d=current
        current=null
        d?.close()''')
print("BLOFY_STORAGE_RETRY=REQUEUE_WITHOUT_REMOVE,NO_IDLE_VOLUME_IO,FAILED_OPEN_CLEANUP")

# Connectivity callbacks can arrive after unregister (or already be queued).
# Do not touch a released player or schedule recovery for a closed screen.
patch(src/"PlayerScreen.kt",'''        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                h.post {
                    if (player.playerError != null && foreground && player.playWhenReady) {''','''        val networkActive=java.util.concurrent.atomic.AtomicBoolean(true)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if(!networkActive.get())return
                h.post {
                    if(!networkActive.get())return@post
                    if (player.playerError != null && foreground && player.playWhenReady) {''')
patch(src/"PlayerScreen.kt",'''        onDispose { if (ok) runCatching { cm?.unregisterNetworkCallback(cb) } }''','''        onDispose {
            networkActive.set(false)
            if(ok)runCatching{cm?.unregisterNetworkCallback(cb)}
        }''')
# Buffer watchdogs must use the monotonic clock, not wall time which can
# jump after standby or NTP correction. Keep seek timing on its original
# wall clock until all seek producers have migrated.
patch(src/"PlayerScreen.kt",'''                if (foreground && player.playbackState == Player.STATE_BUFFERING && player.playWhenReady && !pError) {
                    if (bufSince == 0L) bufSince = nowT
                    else if (nowT - bufSince > LiveRecoverLogic.stallMs(cur.live)''','''                val bufferNow=android.os.SystemClock.elapsedRealtime()
                if (foreground && player.playbackState == Player.STATE_BUFFERING && player.playWhenReady && !pError) {
                    if (bufSince == 0L) bufSince = bufferNow
                    else if (bufferNow - bufSince > LiveRecoverLogic.stallMs(cur.live)''')
patch(src/"PlayerScreen.kt","                        bufSince=nowT","                        bufSince=bufferNow")
print("BLOFY_PLAYER_CALLBACK_LIFETIME=IGNORE_LATE_NETWORK_CALLBACKS,MONOTONIC_BUFFER_WATCHDOG")
