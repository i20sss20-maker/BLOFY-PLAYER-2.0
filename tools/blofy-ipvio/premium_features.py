"""Apply premium additions on top of the pinned upstream, not a rebuilt UI."""
from pathlib import Path
import shutil,sys
root=Path(sys.argv[1]); src=root/"app/src/main/java/com/ipvio/stream"
shutil.copyfile(Path(__file__).parent/"overlay/BlofyPremium.kt",src/"BlofyPremium.kt")
shutil.copyfile(Path(__file__).parent/"overlay/BlofyProductionFacts.kt",src/"BlofyProductionFacts.kt")
shutil.copyfile(Path(__file__).parent/"overlay/BlofyPremiumLogicTest.kt",root/"app/src/test/java/com/ipvio/stream/BlofyPremiumLogicTest.kt")
def patch(name,old,new,count=1):
    p=src/name; s=p.read_text(); assert s.count(old)==count,(name,old,s.count(old));p.write_text(s.replace(old,new))
patch("MainActivity.kt","        General.init(this)\n","        General.init(this)\n        BlofyUiAudio.init(this)\n")
patch("MainActivity.kt","        return super.dispatchKeyEvent(event)\n","        val handled = super.dispatchKeyEvent(event)\n        BlofyUiAudio.onHandledKey(this, event, handled)\n        return handled\n")
patch("SettingsHub.kt","private fun GeneralPage(ctx: Context) {","private fun GeneralPage(ctx: Context) {\n    ToggleRow(if (Lang.code() == \"ar\") \"مؤثرات التنقل الصوتية\" else \"UI navigation sounds\", if (Lang.code() == \"ar\") \"نقرة خفيفة عند استخدام الريموت\" else \"Subtle remote navigation click\", BlofyUiAudio.enabled) { BlofyUiAudio.set(ctx, it) }")
patch("HomeLayout.kt",'    LayoutBlock("tiles", "Kacheln", "Live TV, Filme, Serien, Favoriten und Meine Liste"),','    LayoutBlock("tiles", "Kacheln", "Live TV, Filme, Serien, Favoriten und Meine Liste"),\n    LayoutBlock("blofy_studios", "Studios & platforms", "Netflix, OSN+, Apple TV+, Prime Video, Shahid, HBO, Disney+, Marvel"),')
patch("HomeScreen.kt",'                                    "tiles" -> { item(key = "tiles") { QuickTiles(tiles) } }','                                    "tiles" -> { item(key = "tiles") { QuickTiles(tiles) } }\n                                    "blofy_studios" -> { item(key = "blofy_studios") { BlofyStudioRow(allRaw, verP, noAdult, onBrowse) } }')
patch("BrowseScreen.kt","        Modifier.fillMaxSize().background(Bg)\n            .onPreviewKeyEvent","        Modifier.fillMaxSize().background(Bg).blofyStudioTint(req.title)\n            .onPreviewKeyEvent")
patch("PlayerScreen.kt","seriesItem: Item? = null, onBack: () -> Unit)","seriesItem: Item? = null, onXrayPerson: (PersonRef) -> Unit = {}, onBack: () -> Unit)")
patch("PlayerScreen.kt","    fun togglePlay() { if (player.isPlaying) player.pause() else player.play() }","    var blofyXrayOpen by remember(cur.itemId) { mutableStateOf(false) }\n    fun togglePlay() {\n        if (player.isPlaying) {\n            player.pause()\n            if (!cur.live && cur.archive == null && BlofyUiAudio.autoXray) blofyXrayOpen = true\n        } else { blofyXrayOpen = false; player.play() }\n    }")
patch("PlayerScreen.kt","    BackHandler { handleBack() }","    BackHandler { handleBack() }\n    if (blofyXrayOpen) {\n        val xItem = remember(cur.itemId, seriesItem) { seriesItem ?: PlaylistStore.channels.firstOrNull { it.id == cur.itemId } }\n        BlofyXray(cur, xItem, { blofyXrayOpen = false }) { person -> blofyXrayOpen = false; onXrayPerson(person) }\n    }")
patch("MainActivity.kt","                    PlayerScreen(p, zap, liveAll, seriesItem) {","                    PlayerScreen(p, zap, liveAll, seriesItem, onXrayPerson = { person -> playing = null; pushTop(person) }) {")
# Verify the existing skip path stays in place.
epg=(src/"Epg.kt").read_text(); player=(src/"PlayerScreen.kt").read_text()
assert 'read("intro", SegLogic.INTRO' in epg and 'read("recap", SegLogic.RECAP' in epg and 'IntroDb.get(' in player
print("PREMIUM_PATCH=STAGED: muted UI clicks, provider category hubs, scoped tint, pause X-Ray, existing IntroDB preserved")

patch("SettingsHub.kt","private fun PlayerPage(ctx: Context) {","private fun PlayerPage(ctx: Context) {\n    ToggleRow(if (Lang.code() == \"ar\") \"عرض X-Ray عند الإيقاف المؤقت\" else \"X-Ray on pause\", null, BlofyUiAudio.autoXray) { BlofyUiAudio.setAutoXray(ctx, it) }")
patch("SettingsHub.kt","private fun LivePage(ctx: Context) {","private fun LivePage(ctx: Context) {\n    ToggleRow(if (Lang.code() == \"ar\") \"صوت معاينة القنوات\" else \"Live preview audio\", null, BlofyUiAudio.previewAudio) { BlofyUiAudio.setPreviewAudio(ctx, it) }")
patch("LivePreview.kt",".setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)",".setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !BlofyUiAudio.previewAudio)")
patch("LivePreview.kt","    val a by animateFloatAsState(if (shown && !failed)","    LaunchedEffect(player, shown, failed, BlofyUiAudio.previewAudio) {\n        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !BlofyUiAudio.previewAudio).build()\n        player.volume = if (shown && !failed && BlofyUiAudio.previewAudio) .35f else 0f\n    }\n    val a by animateFloatAsState(if (shown && !failed)")
patch("PlayerScreen.kt",'                        add(MenuEntry(11, "Technik-Info", if (techOn) "An" else "Aus", false))','                        add(MenuEntry(11, "Technik-Info", if (techOn) "An" else "Aus", false))\n                        if (!cur.live && cur.archive == null) add(MenuEntry(32, "BLOFY X-Ray", null, false))')
patch("PlayerScreen.kt","                                    31 -> openPanel(Panel.AVDELAY, Panel.MENU)","                                    31 -> openPanel(Panel.AVDELAY, Panel.MENU)\n                                    32 -> { player.pause(); panel = Panel.NONE; panelParent = Panel.NONE; blofyXrayOpen = true }")

shutil.copyfile(Path(__file__).parent/"overlay/BlofyCentralServices.kt",src/"BlofyCentralServices.kt")
shutil.copyfile(Path(__file__).parent/"overlay/BlofyAwardsSection.kt",src/"BlofyAwardsSection.kt")
patch("DetailScreen.kt","            credits?.let { c ->\n                if (c.cast.isNotEmpty())","            if (BlofyCentralServices.ENABLED && showActions) item(key = \"blofy_awards\") { BlofyAwardsSection(meta) }\n            credits?.let { c ->\n                if (c.cast.isNotEmpty())")
patch("BlofyPremium.kt",'                Text(premiumText("الممثلون","Cast"),','                BlofyAwardsSection(meta)\n                Text(premiumText("الممثلون","Cast"),')
