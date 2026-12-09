"""Apply premium additions on top of the pinned upstream, not a rebuilt UI."""
from pathlib import Path
import shutil,sys
root=Path(sys.argv[1]); src=root/"app/src/main/java/com/ipvio/stream"
shutil.copyfile(Path(__file__).parent/"overlay/BlofyPremium.kt",src/"BlofyPremium.kt")
def patch(name,old,new,count=1):
    p=src/name; s=p.read_text(); assert s.count(old)==count,(name,old,s.count(old));p.write_text(s.replace(old,new))
patch("MainActivity.kt","        General.init(this)\n","        General.init(this)\n        BlofyUiAudio.init(this)\n")
patch("MainActivity.kt","        return super.dispatchKeyEvent(event)\n","        val handled = super.dispatchKeyEvent(event)\n        BlofyUiAudio.onHandledKey(this, event, handled)\n        return handled\n")
patch("SettingsHub.kt","private fun GeneralPage(ctx: Context) {","private fun GeneralPage(ctx: Context) {\n    ToggleRow(if (Lang.code() == \"ar\") \"مؤثرات التنقل الصوتية\" else \"UI navigation sounds\", if (Lang.code() == \"ar\") \"نقرة خفيفة عند استخدام الريموت\" else \"Subtle remote navigation click\", BlofyUiAudio.enabled) { BlofyUiAudio.set(ctx, it) }")
patch("HomeLayout.kt",'    LayoutBlock("tiles", "Kacheln", "Live TV, Filme, Serien, Favoriten und Meine Liste"),','    LayoutBlock("tiles", "Kacheln", "Live TV, Filme, Serien, Favoriten und Meine Liste"),\n    LayoutBlock("blofy_studios", "Studios & platforms", "Netflix, Apple TV+, HBO, Disney+, Shahid, Marvel"),')
patch("HomeScreen.kt",'                                    "tiles" -> { item(key = "tiles") { QuickTiles(tiles) } }','                                    "tiles" -> { item(key = "tiles") { QuickTiles(tiles) } }\n                                    "blofy_studios" -> { item(key = "blofy_studios") { BlofyStudioRow(rowMovies, rowSeries, verP, noAdult, onBrowse) } }')
patch("BrowseScreen.kt","        Modifier.fillMaxSize().background(Bg)\n            .onPreviewKeyEvent","        Modifier.fillMaxSize().background(Bg).blofyStudioTint(req.title)\n            .onPreviewKeyEvent")
patch("PlayerScreen.kt","seriesItem: Item? = null, onBack: () -> Unit)","seriesItem: Item? = null, onXrayPerson: (PersonRef) -> Unit = {}, onBack: () -> Unit)")
patch("PlayerScreen.kt","    fun togglePlay() { if (player.isPlaying) player.pause() else player.play() }","    var blofyXrayOpen by remember(cur.itemId) { mutableStateOf(false) }\n    fun togglePlay() {\n        if (player.isPlaying) {\n            player.pause()\n            if (!cur.live && cur.archive == null) blofyXrayOpen = true\n        } else { blofyXrayOpen = false; player.play() }\n    }")
patch("PlayerScreen.kt","    BackHandler { handleBack() }","    BackHandler { handleBack() }\n    if (blofyXrayOpen) {\n        val xItem = remember(cur.itemId, seriesItem) { seriesItem ?: PlaylistStore.channels.firstOrNull { it.id == cur.itemId } }\n        BlofyXray(cur, xItem, { blofyXrayOpen = false }) { person -> blofyXrayOpen = false; onXrayPerson(person) }\n    }")
patch("MainActivity.kt","                    PlayerScreen(p, zap, liveAll, seriesItem) {","                    PlayerScreen(p, zap, liveAll, seriesItem, onXrayPerson = { person -> playing = null; pushTop(person) }) {")
# Verify the existing skip path stays in place.
epg=(src/"Epg.kt").read_text(); player=(src/"PlayerScreen.kt").read_text()
assert 'read("intro", SegLogic.INTRO' in epg and 'read("recap", SegLogic.RECAP' in epg and 'IntroDb.get(' in player
print("PREMIUM_PATCH=STAGED: muted UI clicks, provider category hubs, scoped tint, pause X-Ray, existing IntroDB preserved")
