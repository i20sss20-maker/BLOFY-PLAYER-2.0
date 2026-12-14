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
patch("PlayerScreen.kt","    BackHandler { handleBack() }","    BackHandler { handleBack() }\n    if (blofyXrayOpen) {\n        val xId=cur.itemId\n        val xItem by produceState<Item?>(null,xId,seriesItem,PlaylistStore.dbKey) {\n            value=seriesItem?.takeIf { it.id==xId } ?: PlaylistStore.channels.firstOrNull { it.id==xId }\n            if(value==null && PlaylistStore.dbKey!=null) value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { DbMatch.byId(xId) }\n        }\n        BlofyXray(cur, xItem, { blofyXrayOpen = false }) { person -> blofyXrayOpen = false; onXrayPerson(person) }\n    }")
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


# Studio wordmarks are built into the APK. No logo URL is requested by a TV.
# The source bundle retains the original SVGs, origin URLs and the downloaded hashes.
import hashlib, json, subprocess, time, urllib.request, urllib.parse, xml.etree.ElementTree as ET
logo_sources = [
    ("netflix", "Netflix 2015 logo.svg", "1d3f5d21a4252e6bee31360b15a6e3659edd58be"),
    ("osn", "OSN+ purple.svg", None),
    ("apple", "Apple TV Plus Logo.svg", "15156b3ef18d33361fa789beb0b2d858c5d38234"),
    ("prime", "Amazon Prime Video logo (2024).svg", "10f0537fef900ab880c4fb8ef16e239c55a41d3a"),
    ("shahid", "Mbc Shahid logo.svg", "0c6db1d84ff5909c44c6e8e5397cf2b7459fc098"),
    ("hbo", "HBO logo.svg", "56ee640db1c85246e61d9b5568a26bb08716afe6"),
    ("disney", "Disney+ 2024 (Print).svg", "f8ec6f6a79d3974154a955d3b96a2c97d73ff2e1"),
    ("marvel", "Marvel Studios 2016 logo.svg", None),
]
# Windows uses the upstream portable resvg release, with a pinned archive digest.
# No administrator access, package manager, or global PATH modification is needed.
import os, platform, io, zipfile, tempfile
rsvg = shutil.which("rsvg-convert")
resvg = None
if not rsvg and os.name == "nt":
    arch = platform.machine().lower()
    assets = {
        "amd64": ("x86_64", "a8cf69ee6452141d1014db2474de27bdcbcc7c2c3f0985c30006282bce580762"),
        "x86_64": ("x86_64", "a8cf69ee6452141d1014db2474de27bdcbcc7c2c3f0985c30006282bce580762"),
        "arm64": ("aarch64", "78814927982412274e0f26367a29c7e725cdf2c8c7da67dfb969bc8208172a41"),
        "aarch64": ("aarch64", "78814927982412274e0f26367a29c7e725cdf2c8c7da67dfb969bc8208172a41"),
    }
    if arch not in assets:
        raise RuntimeError("Unsupported Windows architecture for portable SVG renderer: "+arch)
    asset, expected = assets[arch]
    release = "https://github.com/linebender/resvg/releases/download/v0.51.0/resvg-win-"+asset+".zip"
    with urllib.request.urlopen(urllib.request.Request(release, headers={"User-Agent":"BLOFYBuild/1.0"}), timeout=60) as response:
        archive = response.read(8*1024*1024+1)
    if len(archive)>8*1024*1024 or hashlib.sha256(archive).hexdigest()!=expected:
        raise RuntimeError("Portable resvg archive digest mismatch")
    renderer_dir = tempfile.TemporaryDirectory(prefix="blofy-resvg-")
    with zipfile.ZipFile(io.BytesIO(archive)) as z:
        entries = [i for i in z.infolist() if i.filename.replace(chr(92),"/").split("/")[-1].lower()=="resvg.exe" and not i.is_dir()]
        if len(entries)!=1 or entries[0].file_size>16*1024*1024:
            raise RuntimeError("Unexpected portable resvg archive structure")
        resvg = str(Path(renderer_dir.name)/"resvg.exe")
        Path(resvg).write_bytes(z.read(entries[0]))
    subprocess.run([resvg,"--version"],check=True,timeout=15)
elif not rsvg:
    if sys.platform!="linux" or not shutil.which("apt-get") or not shutil.which("sudo"):
        raise RuntimeError("Install rsvg-convert on this build host")
    subprocess.run(["sudo", "apt-get", "update"], check=True)
    subprocess.run(["sudo", "apt-get", "install", "-y", "librsvg2-bin"], check=True)
    rsvg = shutil.which("rsvg-convert")
    if not rsvg:
        raise RuntimeError("rsvg-convert installation failed")
originals = root / "blofy-studio-logo-sources"
originals.mkdir(exist_ok=True)
drawables = root / "app/src/main/res/drawable-nodpi"
drawables.mkdir(parents=True, exist_ok=True)
manifest = []
for key, title, expected_sha1 in logo_sources:
    filename = title.replace(" ", "_")
    digest = hashlib.md5(filename.encode("utf-8")).hexdigest()
    url = "https://upload.wikimedia.org/wikipedia/commons/" + digest[0] + "/" + digest[:2] + "/" + urllib.parse.quote(filename, safe="")
    req = urllib.request.Request(url, headers={"User-Agent": "BLOFYStudioAssetBuild/1.0 (https://github.com/i20sss20-maker/BLOFY-PLAYER-2.0)"})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(req, timeout=25) as response:
                if urllib.parse.urlsplit(response.geturl()).hostname != "upload.wikimedia.org":
                    raise ValueError("Unexpected asset host")
                raw = response.read(512 * 1024 + 1)
            if len(raw) > 512 * 1024:
                raise ValueError("Oversized logo")
            sha1 = hashlib.sha1(raw).hexdigest()
            if expected_sha1 and sha1 != expected_sha1:
                raise ValueError("Studio logo source changed: " + key)
            if ET.fromstring(raw).tag != "{http://www.w3.org/2000/svg}svg":
                raise ValueError("Invalid SVG: " + key)
            break
        except Exception:
            if attempt == 2:
                raise
            time.sleep(2 ** attempt)
    svg = originals / (key + ".svg")
    svg.write_bytes(raw)
    png = drawables / ("blofy_studio_" + key + ".png")
    if resvg:
        subprocess.run([resvg, "--width", "480", "--height", "240", str(svg), str(png)], check=True, timeout=30)
    else:
        subprocess.run([rsvg, "--keep-aspect-ratio", "--width", "480", "--height", "240", "--output", str(png), str(svg)], check=True, timeout=30)
    if not png.read_bytes().startswith(b"\x89PNG\r\n\x1a\n"):
        raise ValueError("Invalid rendered studio logo: " + key)
    manifest.append({"key": key, "source": url, "description": "https://commons.wikimedia.org/wiki/File:" + urllib.parse.quote(filename, safe=""), "sha256": hashlib.sha256(raw).hexdigest(), "reviewed_sha1": expected_sha1})
(originals / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
with (root / "BLOFY-NOTICE.md").open("a") as notice:
    notice.write("\nStudio logos identify existing subscription categories only. Marks belong to their respective owners; no affiliation or endorsement is implied. Sources and hashes are recorded in blofy-studio-logo-sources/manifest.json. Trademark permissions must be confirmed before public distribution.\n")

patch("BlofyPremium.kt", "import androidx.compose.foundation.background", "import androidx.compose.foundation.Image\nimport androidx.compose.ui.res.painterResource\nimport androidx.compose.ui.layout.ContentScale\nimport androidx.compose.foundation.background")
patch("BlofyPremium.kt", "@Composable\nprivate fun BlofyStudioCategories", '''@Composable
private fun BlofyStudioLogo(studio: BlofyStudioHubs.Studio, modifier: Modifier = Modifier) {
    val logo = when (studio.name) {
        "Netflix" -> R.drawable.blofy_studio_netflix
        "OSN+" -> R.drawable.blofy_studio_osn
        "Apple TV+" -> R.drawable.blofy_studio_apple
        "Prime Video" -> R.drawable.blofy_studio_prime
        "Shahid" -> R.drawable.blofy_studio_shahid
        "HBO" -> R.drawable.blofy_studio_hbo
        "Disney+" -> R.drawable.blofy_studio_disney
        "Marvel" -> R.drawable.blofy_studio_marvel
        else -> null
    }
    if (logo == null) {
        // No fabricated brand mark: a readable text tile until the official asset is approved.
        Box(modifier.clip(RoundedCornerShape(10.dp)).background(Surf)
            .border(1.dp,Color(studio.tint).copy(alpha=.55f),RoundedCornerShape(10.dp))
            .padding(horizontal=8.dp,vertical=4.dp),contentAlignment=Alignment.Center) {
            Text(studio.name,color=Color.White,fontSize=16.sp,fontWeight=FontWeight.Bold,
                maxLines=2,raw=true)
        }
        return
    }
    val light = studio.name in setOf("Apple TV+", "HBO", "Disney+", "Shahid", "OSN+")
    Box(modifier.clip(RoundedCornerShape(10.dp))
        .background(if (light) Color(0xFFF5F5F7) else Color(0xFF101018))
        .padding(horizontal=12.dp, vertical=7.dp), contentAlignment=Alignment.Center) {
        Image(painter=painterResource(logo), contentDescription=studio.name,
            modifier=Modifier.fillMaxSize(), contentScale=ContentScale.Fit)
    }
}

@Composable
private fun BlofyStudioCategories''')
patch("BlofyPremium.kt", '            Text(hub.studio.name, color=Color.White, fontSize=DS.TextSection, fontWeight=FontWeight.Bold, raw=true)', '''            BlofyStudioLogo(hub.studio, Modifier.width(200.dp).height(76.dp))
            Text(hub.studio.name, color=Color.White, fontSize=DS.TextSection, fontWeight=FontWeight.Bold, raw=true)
            Text(hub.entries.toString() + " " + premiumText("عنوانًا", "titles"), color=Tok.TextMid, fontSize=DS.TextBody, raw=true)''')
patch("BlofyPremium.kt", "remember(all,version,dbKey) { mutableStateOf<BlofyStudioHubs.Hub?>(null) }", "remember(all,version,dbKey,noAdult) { mutableStateOf<BlofyStudioHubs.Hub?>(null) }")
patch("BlofyPremium.kt", "Modifier.width(182.dp).height(92.dp)", "Modifier.width(192.dp).height(126.dp)")
patch("BlofyPremium.kt", '                    Text(studio.name,color=Color.White,fontSize=20.sp,fontWeight=FontWeight.ExtraBold,raw=true)\n                    Text(hub.categories.size.toString() + " " + premiumText("فئة","categories"),color=Tok.TextMid,fontSize=DS.TextHint,raw=true)', '''                    BlofyStudioLogo(studio, Modifier.fillMaxWidth().height(58.dp))
                    Spacer(Modifier.height(6.dp))
                    Text(hub.categories.size.toString() + " " + premiumText("فئة","categories") + " · " + hub.entries + " " + premiumText("عنوانًا","titles"),color=Tok.TextMid,fontSize=DS.TextHint,raw=true)''')
print("BLOFY_STUDIO_LOGOS=8_BUNDLED_WITH_SOURCE_MANIFEST")


# A studio opens as a real catalogue destination, not a category-picker dialog.
patch("BrowseScreen.kt", "class BrowseState(req0: BrowseReq) {", "class BrowseState(req0: BrowseReq) {\n    internal val blofyStudioMemory = BlofyStudioMemory()")
patch("BrowseScreen.kt", "    val db: BrowseDbReq? = null)", "    val db: BrowseDbReq? = null, val blofyStudio: String? = null)")
patch("BrowseScreen.kt", "    BrowsePrefs.init(ctx)\n    val req = state.req", """    val studio = state.req.blofyStudio
    if (studio != null) {
        BlofyStudioPage(studio, state.blofyStudioMemory, all, onOpen, onBack)
        return
    }
    BrowsePrefs.init(ctx)
    val req = state.req""")
patch("BlofyPremium.kt", "    var selected by remember(all,version,dbKey,noAdult) { mutableStateOf<BlofyStudioHubs.Hub?>(null) }\n    selected?.let { BlofyStudioCategories(it,{selected=null},onBrowse) }\n", "")
patch("BlofyPremium.kt", ".onFocusChanged { focused=it.isFocused }.clickable { selected=hub }.padding(14.dp)", ".onFocusChanged { focused=it.isFocused }.clickable { onBrowse(BrowseReq(studio.name, emptyList(), blofyStudio=studio.name)) }.padding(14.dp)")
patch("BlofyPremium.kt", "import androidx.compose.foundation.lazy.LazyRow", """import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import kotlinx.coroutines.flow.collect
import androidx.compose.foundation.lazy.LazyRow""")
with (src/"BlofyPremium.kt").open("a") as out:
    out.write('''

/** Keep only scroll coordinates and selected tab in the existing navigation state.
 * Never retain catalogue cards, tokens or a previous subscription's row positions. */
internal class BlofyStudioMemory {
    val kind = mutableStateOf<Kind?>(null)
    private data class Scope(val profile:Int,val account:String?,val db:Int?,val noAdult:Boolean,val privacy:Int,val ignored:Int)
    private var identity:Scope?=null
    private val vertical = mutableMapOf<Kind?,LazyListState>()
    private val horizontal = object : LinkedHashMap<Pair<Kind,String>,LazyListState>(16,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Kind,String>,LazyListState>?) = size > 96
    }
    fun resetIfChanged(profile:Int,account:String?,db:Int?,noAdult:Boolean,privacy:Int,ignored:Int) {
        val next=Scope(profile,account,db,noAdult,privacy,ignored)
        if(identity != next) {
            identity=next
            kind.value=null
            vertical.clear()
            horizontal.clear()
        }
    }
    fun vertical(kind: Kind?) = vertical.getOrPut(kind) { LazyListState() }
    fun horizontal(cat: BlofyStudioHubs.Category) = horizontal.getOrPut(cat.kind to cat.name) { LazyListState() }
}

/** A dedicated subscription-scoped studio page. Every matching movie/series category is
 * represented as a complete horizontally scrollable shelf, not a sampled list.
 * SQLite mode opens one shelf only as it becomes visible, with the existing bounded
 * page cache; a read failure offers retry instead of silently using a partial window.
 */
@Composable
internal fun BlofyStudioPage(studioName: String, memory: BlofyStudioMemory, all: List<Item>, onOpen: (Item) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val dbKey = PlaylistStore.dbKey
    val noAdult = Parental.hideAdult
    val account=PlaylistStore.shownUrl
    val profile=Profiles.active
    val privacy=PrivateCats.version
    val ignored=IgnoredGroups.version
    val studioScope=BlofyStudioHubs.scopeFor(all,noAdult)
    LaunchedEffect(profile,account,dbKey,noAdult,privacy,ignored) { memory.resetIfChanged(profile,account,dbKey,noAdult,privacy,ignored) }
    val studio = BlofyStudioHubs.studios.firstOrNull { it.name == studioName }
    val start = remember { FocusRequester() }
    var kind by memory.kind
    var retry by remember(studioName,profile,account,dbKey){mutableIntStateOf(0)}
    val initial=remember(studioScope,retry){BlofyStudioHubs.cached(studioScope)}
    var hub by remember(studioName,studioScope,retry){mutableStateOf(initial?.firstOrNull{it.studio.name==studioName})}
    var loaded by remember(studioName,studioScope,retry){mutableStateOf(initial!=null)}
    var failed by remember(studioName,studioScope,retry){mutableStateOf(false)}
    LaunchedEffect(studioName,studioScope,retry){
        if(initial!=null&&retry==0)return@LaunchedEffect
        try{
            val next=withContext(if(dbKey!=null)Dispatchers.IO else Dispatchers.Default){
                BlofyStudioHubs.load(ctx,all,studioScope,retry>0).firstOrNull{it.studio.name==studioName}
            }
            currentCoroutineContext().ensureActive()
            if(BlofyStudioHubs.scopeFor(all,noAdult)==studioScope){
                hub=next
                loaded=true
            }
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){failed=true;loaded=true}
    }
    BackHandler { onBack() }
    LaunchedEffect(studioName) { runCatching { start.requestFocus() } }
    val tint = studio?.let { Color(it.tint) } ?: Color.White
    Column(Modifier.fillMaxSize().background(Bg)
        .background(Brush.verticalGradient(listOf(tint.copy(alpha=.25f),Color.Transparent,Color.Transparent)))
        .padding(top=14.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal=RowPadX), verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            FocusButton(premiumText("رجوع","Back"), Modifier.focusRequester(start), compact=true, onClick=onBack)
            if (studio != null) BlofyStudioLogo(studio, Modifier.width(160.dp).height(58.dp))
            Column {
                Text(studioName,color=Color.White,fontSize=DS.TextSection,fontWeight=FontWeight.Bold,raw=true)
                Text(premiumText("مكتبة اشتراكك","Your subscription library"),color=Tok.TextMid,fontSize=DS.TextBody,raw=true)
            }
        }
        Row(Modifier.padding(horizontal=RowPadX),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            FocusButton(premiumText("الكل","All"),primary=kind==null,compact=true) { kind=null }
            FocusButton(premiumText("الأفلام","Movies"),primary=kind==Kind.MOVIE,compact=true) { kind=Kind.MOVIE }
            FocusButton(premiumText("المسلسلات","Series"),primary=kind==Kind.SERIES,compact=true) { kind=Kind.SERIES }
        }
        val selectedKind=kind
        val visible=remember(hub,selectedKind){hub?.categories.orEmpty().filter{selectedKind==null||it.kind==selectedKind}}
        if (!loaded) {
            Text(premiumText("جاري تحميل المكتبة…","Loading library…"),Modifier.padding(RowPadX),color=Muted,raw=true)
        } else if(failed) {
            Text(premiumText("تعذر تحميل المنصة","Could not load platform"),Modifier.padding(RowPadX),color=Muted,raw=true)
            FocusButton(premiumText("إعادة تحميل المنصة","Retry platform"),Modifier.padding(RowPadX),compact=true){retry++}
        } else if (visible.isEmpty()) {
            Text(premiumText("لا يوجد محتوى في هذا القسم","No content in this section"),Modifier.padding(RowPadX),color=Muted,raw=true)
        } else {
            key(kind,profile,account,dbKey,privacy,ignored,noAdult) {
                LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=memory.vertical(kind),verticalArrangement=Arrangement.spacedBy(12.dp),
                    contentPadding=PaddingValues(bottom=24.dp)) {
                    items(visible,key={it.kind.name+"|"+it.name}) { cat ->
                        BlofyStudioShelf(cat,noAdult,dbKey,memory.horizontal(cat),onOpen)
                    }
                }
            }
        }
    }
}

@Composable
private fun BlofyStudioShelf(cat: BlofyStudioHubs.Category, noAdult: Boolean, dbKey: Int?, rowState: androidx.compose.foundation.lazy.LazyListState, onOpen: (Item) -> Unit) {
    val ctx=LocalContext.current
    var retry by remember(cat.kind,cat.name,dbKey,noAdult) { mutableIntStateOf(0) }
    var paged by remember(cat,dbKey,noAdult,retry) { mutableStateOf<BrowsePaged?>(null) }
    var loaded by remember(cat,dbKey,noAdult,retry){mutableStateOf(false)}
    var memory by remember(cat,dbKey,noAdult,retry){mutableStateOf<List<Item>>(emptyList())}
    LaunchedEffect(cat,dbKey,noAdult,retry){
        if(!cat.db){
            memory=withContext(Dispatchers.Default){
                val shown=PlaylistStore.shownFilter()
                PrivateCats.filter(cat.items.filter{!CatPlaceholder.isPlaceholder(it)&&shown(it)&&(!noAdult||!ParentalLogic.isAdult(it.group,it.title))})
            }
            loaded=true
            return@LaunchedEffect
        }
        paged=withContext(Dispatchers.IO) {
            val shown=PlaylistStore.shownFilter()
            BrowseDb.open(ctx,BrowseDbReq(cat.kind,cat.name),0,
                BrowseDbLogic.Want(sort=0,ratingFilter=false,yearFilter=false,genre=false,country=false,
                    lang=false,source=false,severalPlaylists=PlaylistStore.sourceNames.size>1,
                    sublist=PlaylistStore.sublistOn,stalker=StalkerMore.added.isNotEmpty(),
                    hideAdult=true,hideBroken=DeadLinks.hide,ignored=!IgnoredGroups.isEmpty,privateWhole=true),
                rowState.firstVisibleItemIndex, { emptyList() },
                pass={ BrowseDb.Pass({ i -> shown(i) && (!noAdult || !ParentalLogic.isAdult(i.group,i.title)) &&
                    PrivateCats.filter(listOf(i)).isNotEmpty() && i.kind==cat.kind && i.group==cat.name },null,false) })
        }
        loaded=true
    }
    val p=paged
    LaunchedEffect(p,rowState) {
        if(p!=null) snapshotFlow { rowState.firstVisibleItemIndex }.collect { p.want(it) }
    }
     Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
        Text((if(cat.kind==Kind.MOVIE) premiumText("أفلام","Movies") else premiumText("مسلسلات","Series"))+
            " · "+cat.name,Modifier.padding(horizontal=RowPadX),color=Color.White,
            fontSize=DS.TextLead,fontWeight=FontWeight.Bold,raw=true)
        if(!loaded) {
            Text(premiumText("جاري التحميل…","Loading…"),Modifier.padding(RowPadX),color=Muted,raw=true)
        } else if(cat.db && (p==null || p.broken)) {
            FocusButton(premiumText("إعادة محاولة تحميل القسم","Retry category"),Modifier.padding(horizontal=RowPadX),compact=true) { retry++ }
        } else {
            val size=p?.size ?: memory.size
            if(size==0) {
                Text(premiumText("لا يوجد محتوى ظاهر","No visible titles"),Modifier.padding(horizontal=RowPadX),color=Muted,raw=true)
            } else LazyRow(state=rowState,contentPadding=PaddingValues(horizontal=RowPadX,vertical=8.dp),
                horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                items(count=size,key={idx -> idx}) { idx ->
                    val i=if(p!=null) p.at(idx) else memory.getOrNull(idx)
                    if(i==null) {
                        Box(Modifier.width(126.dp).height(195.dp).background(Surf,RoundedCornerShape(DS.RadiusCard)))
                    } else {
                        RowPosterCard(i,126.dp,Modifier,overlay=0) { onOpen(i) }
                    }
                }
            }
        }
    }
}
''')
print("BLOFY_STUDIO_DESTINATION=FULL_PAGE_ALL_MOVIES_AND_SERIES; DB_SHELVES=BOUNDED_PAGED")


# Verified production facts in the full movie/series details, never guessed trivia.
patch("DetailScreen.kt", '            if (BlofyCentralServices.ENABLED && showActions) item(key = "blofy_awards") { BlofyAwardsSection(meta) }', '''            if (showActions && !embedded && item.kind != Kind.LIVE && !DemoMode.active && meta?.checked == true)
                item(key = "blofy_production_facts") { BlofyProductionSection(meta,blofyCentralDetail?.facts) }
            if (BlofyCentralServices.ENABLED && showActions && !embedded && !DemoMode.active)
                item(key = "blofy_awards") { BlofyAwardsSection(meta) }''')
with (src/"BlofyPremium.kt").open("a") as out:
    out.write('''

/** Sourced title facts, distinct from editorial trivia. Missing fields stay hidden. */
@Composable
internal fun BlofyProductionSection(meta: Meta?, central: BlofyProductionFacts.Facts? = null) {
    if(meta==null || !meta.checked || meta.tmdbId<=0) return
    val locale=Lang.tmdb()
    val facts by produceState<BlofyProductionFacts.Facts?>(central,meta.tmdbId,meta.isTv,locale,central) {
        value=central ?: BlofyProductionFacts.get(meta)
    }
    val data=facts ?: return
    if(data.budget==null && data.revenue==null && data.studios.isEmpty() && data.countries.isEmpty() && data.companyBrands.isEmpty() && data.networkBrands.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal=RowPadX,vertical=10.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(premiumText("حقائق عن العمل","Production facts"),color=Color.White,
            fontSize=DS.TextSection,fontWeight=FontWeight.Bold,raw=true)
        data.budget?.let { Text(premiumText("ميزانية الإنتاج: ","Budget: ")+BlofyProductionFacts.money(it),color=Tok.TextMid,fontSize=DS.TextBody,raw=true) }
        data.revenue?.let { Text(premiumText("إيرادات شباك التذاكر: ","Box office: ")+BlofyProductionFacts.money(it),color=Tok.TextMid,fontSize=DS.TextBody,raw=true) }
        BlofyProductionBrands(data)
        if(data.countries.isNotEmpty()) Text(premiumText("بلدان الإنتاج: ","Production countries: ")+data.countries.joinToString(" · "),color=Tok.TextMid,fontSize=DS.TextBody,raw=true)
        Text("TMDB",color=Muted,fontSize=DS.TextHint,raw=true)
    }
}
''')
print("BLOFY_VERIFIED_FACTS=STAGED; EDITORIAL_TRIVIA=SOURCE_REQUIRED")


# Translation is explicitly requested, and never replaces original provider data.
patch("DetailScreen.kt", "    var descExpanded by remember(item.id) { mutableStateOf(false) }", '''    var descExpanded by remember(item.id) { mutableStateOf(false) }
    var blofyTranslation by remember(item.id, meta?.overview, Lang.code()) { mutableStateOf<BlofyCentralServices.Translation?>(null) }
    var blofyTranslationBusy by remember(item.id, meta?.overview, Lang.code()) { mutableStateOf(false) }
    var blofyTranslationError by remember(item.id, meta?.overview, Lang.code()) { mutableStateOf(false) }
    val blofyTranslationScope = rememberCoroutineScope()''')
patch("DetailScreen.kt", '                            text = meta?.overview ?: if (MetaRepo.usable(item))', '                            text = blofyTranslation?.overview ?: meta?.overview ?: if (MetaRepo.usable(item))')
patch("DetailScreen.kt", "meta?.overview?.length ?: 0", "(blofyTranslation?.overview ?: meta?.overview)?.length ?: 0", 3)
patch("DetailScreen.kt", '                            DetailPill(if (descExpanded) "Weniger" else "Mehr lesen", Modifier.onFocusChanged { topMoreFocused = it.isFocused }, trailing = if (descExpanded) AIcon.Up else AIcon.Down) { descExpanded = !descExpanded }\n                        }', '''                            DetailPill(if (descExpanded) "Weniger" else "Mehr lesen", Modifier.onFocusChanged { topMoreFocused = it.isFocused }, trailing = if (descExpanded) AIcon.Up else AIcon.Down) { descExpanded = !descExpanded }
                        }
                        val sourceOverview=meta?.overview
                        if (BlofyCentralServices.ENABLED && BlofyNativeBridge.adapter != null && showActions &&
                            !embedded && !DemoMode.active && Lang.code()=="ar" && !sourceOverview.isNullOrBlank()) {
                            DetailPill(if (blofyTranslationBusy) "جاري الترجمة…" else if (blofyTranslation!=null) "عرض النص الأصلي" else "ترجمة الوصف إلى العربية") {
                                if (!blofyTranslationBusy) {
                                    if (blofyTranslation!=null) blofyTranslation=null
                                    else {
                                        blofyTranslationBusy=true
                                        blofyTranslationError=false
                                        blofyTranslationScope.launch {
                                            try {
                                                blofyTranslation=BlofyNativeBridge.translate(ctx,item.title,sourceOverview)
                                                blofyTranslationError=blofyTranslation==null
                                            } finally { blofyTranslationBusy=false }
                                        }
                                    }
                                }
                            }
                            if (blofyTranslationError) Text("الترجمة غير متاحة الآن",color=Muted,fontSize=DS.TextHint,raw=true)
                        }''')
print("BLOFY_TRANSLATION=STAGED_EXPLICIT_AND_SESSION_SCOPED")


# Use the same poster cards and navigation as existing similar titles. No extra player,
# external playback links or invented parts; the current subscription remains authoritative.
patch("DetailScreen.kt", '            if (BlofyCentralServices.ENABLED && showActions && !embedded && !DemoMode.active)\n                item(key = "blofy_awards") { BlofyAwardsSection(meta) }', '''            if (BlofyCentralServices.ENABLED && showActions && !embedded && !DemoMode.active)
                item(key = "blofy_awards") { BlofyAwardsSection(meta) }''')
with (src/"BlofyPremium.kt").open("a") as out:
    out.write('''

@Composable
private fun BlofyCollectionSectionInternal(title: String, parts: List<Item>, current: Item, onOpen: (Item) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(premiumText("أجزاء السلسلة","Collection parts")+" · "+parts.size,Modifier.padding(horizontal=RowPadX),color=Color.White,fontSize=DS.TextSection,
            fontWeight=FontWeight.Bold,raw=true)
        Text(title+" · "+premiumText("متوفرة في اشتراكك","Available in your subscription"),
            Modifier.padding(horizontal=RowPadX),color=Muted,fontSize=DS.TextHint,raw=true)
        LazyRow(contentPadding=PaddingValues(horizontal=RowPadX,vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            items(parts,key={it.id}) { i ->
                Column {
                    RowPosterCard(i,126.dp,Modifier,overlay=0) { if(i.id!=current.id) onOpen(i) }
                    Text(if(i.id==current.id)premiumText("الجزء الحالي","Current film") else i.year?.toString().orEmpty(),color=Muted,fontSize=DS.TextHint,raw=true,maxLines=1)
                }
            }
        }
    }
}

@Composable
internal fun BlofyCollectionSection(item: Item, meta: Meta?, all: List<Item>, onOpen: (Item) -> Unit, centralCollectionId: Int? = null) {
    if(!BlofyCentralServices.ENABLED || item.kind!=Kind.MOVIE || meta==null || meta.isTv || meta.tmdbId<=0 || (!meta.checked && centralCollectionId==null)) return
    val dbKey=PlaylistStore.dbKey
    val locale=Lang.tmdb()
    val result by produceState<Pair<String,List<Item>>?>(null,item.id,meta.tmdbId,dbKey,all,locale,Parental.hideAdult,centralCollectionId,Profiles.active,PrivateCats.version,PlaylistStore.shownUrl) {
        value=null
        val collectionId=centralCollectionId ?: BlofyProductionFacts.get(meta)?.collectionId ?: return@produceState
        val collection=BlofyCentralServices.collection(collectionId) ?: return@produceState
        if(collection.parts.none { it.tmdbId==meta.tmdbId }) return@produceState
        val parts=withContext(Dispatchers.IO) {
            val shown=PlaylistStore.shownFilter()
            fun visible(i:Item)=i.kind==Kind.MOVIE && shown(i) && !PrivateCats.isPrivateId(i.id) && (!Parental.hideAdult || !ParentalLogic.isAdult(i.group,i.title))
            val exact=HashMap<Int,Item>()
            val catalog=PlaylistStore.catalogNow()
            if(catalog!=null){
                for(ids in collection.parts.map{it.tmdbId}.distinct().chunked(40)){
                    val matches=try{catalog.blofyByTmdb(Kind.MOVIE,ids)}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){emptyList()}
                    matches.filter(::visible).forEach{row->if(row.tmdb>0)exact.putIfAbsent(row.tmdb,row)}
                }
            }
            val db=DbMatch.lookup()
            val wanted=collection.parts.flatMap { listOfNotNull(it.title,it.alt) }.map(LibMatch::norm).toSet()
            val mem=if(db==null && dbKey==null && all.size<=30_000 && !Mem.heapTight(.72)) all.asSequence().filter { it.kind==Kind.MOVIE &&
                LibMatch.norm(it.title) in wanted }.groupBy { LibMatch.norm(it.title) } else emptyMap()
            val seen=HashSet<String>()
            collection.parts.mapNotNull { ref ->
                val candidate=if(ref.tmdbId==meta.tmdbId) item else exact[ref.tmdbId] ?: try{LibMatch.findWith(ref) { _,n ->
                    val candidates=if(db!=null) db(false,n) else mem[n].orEmpty()
                    PrivateCats.filter(candidates.filter { i ->
                        val cached=MetaRepo.cached(i)
                        val verified=cached?.takeIf { it.checked && it.tmdbId>0 }
                        i.kind==Kind.MOVIE && shown(i) &&
                            (if(verified!=null) verified.tmdbId==ref.tmdbId
                             else if(i.tmdb>0) i.tmdb==ref.tmdbId
                             else i.year!=null && i.year==ref.year?.toIntOrNull())
                    })
                }}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){null}
                candidate?.takeIf { visible(it) && seen.add(it.id) }
            }
        }
        if(parts.size>1) value=(collection.name ?: premiumText("سلسلة الأفلام","Film collection")) to parts
    }
    result?.let { (title,parts) -> BlofyCollectionSectionInternal(title,parts,item,onOpen) }
}
''')
print("BLOFY_COLLECTIONS=STAGED_MATCHED_SUBSCRIPTION_PARTS; CENTRAL_ENABLE_REQUIRED")


# Central season enrichment complements, rather than replaces, native episode
# numbering and IMDb data. Only load the selected season, never every season at once.
patch("DetailScreen.kt", "    val epMetas = epCache[metaSeason] ?: emptyList()", '''    val blofySeason by produceState<BlofyCentralServices.Season?>(null,item.id,tmdbId,metaSeason,meta?.checked) {
        value=null
        if(BlofyCentralServices.ENABLED && !DemoMode.active && showActions && !embedded &&
            item.kind==Kind.SERIES && isTv && meta?.checked==true && tmdbId!=null && tmdbId>0 && metaSeason>=0)
            value=BlofyCentralServices.season(tmdbId,metaSeason)
    }
    val mazeSeason by produceState<BlofyCentralServices.MazeSeason?>(null,item.id,imdbId,metaSeason,meta?.checked) {
        value=null
        if(BlofyCentralServices.ENABLED && !DemoMode.active && showActions && !embedded && item.kind==Kind.SERIES && isTv && meta?.checked==true && metaSeason>0)
            value=BlofyCentralServices.mazeSeason(imdbId,metaSeason)
    }
    val epMetas = epCache[metaSeason] ?: emptyList()''')
patch("DetailScreen.kt", "        return epMetas.firstOrNull { it.num == n } ?: if (g.offset > 0) epMetas.firstOrNull { it.num == ep.num } else null", '''        val local=epMetas.firstOrNull { it.num == n }
        val extra=blofySeason?.episodes?.get(n)
        val merged=if(extra==null)local else if(local==null||local.num!=n)extra else
            local.copy(name=extra.name?.takeIf{it.isNotBlank()}?:local.name,
            overview=extra.overview?.takeIf{it.isNotBlank()}?:local.overview,
            still=extra.still?.takeIf{it.isNotBlank()}?:local.still,
            rating=extra.rating?:local.rating,imdb=extra.imdb?:local.imdb,
            runtime=extra.runtime?:local.runtime,air=extra.air?:local.air)
        // An offset/re-grouped provider season is not proof of TVmaze numbering.
        // Keep TMDB's mapped data in that case, without attaching another episode's score.
        val mazeExact=ep.season==metaSeason && ep.num==n
        return if(mazeExact)BlofyCentralServices.mergeMaze(merged,mazeSeason?.episodes?.get(n),mazeSeason?.sourceUrl) else merged''')
patch("DetailScreen.kt", '                            if (item.episodes.size > EpisodeLogic.LONG) DetailPill("Zu Folge springen", icon = AIcon.Down) { jumpOpen = !jumpOpen }', '''                            blofySeason?.poster?.let { art ->
                                AsyncImage(art,null,Modifier.width(dpx(30)).height(dpx(44)).clip(RoundedCornerShape(4.dp)),
                                    contentScale=ContentScale.Crop)
                            }
                            if (item.episodes.size > EpisodeLogic.LONG) DetailPill("Zu Folge springen", icon = AIcon.Down) { jumpOpen = !jumpOpen }''')
print("BLOFY_SEASON_ENRICHMENT=STAGED_SELECTED_SEASON_NATIVE_EPISODE_MAPPING")


# Native detail enrichment only, never another full-screen layout. Preserve the
# provider's item and existing playback actions; do not persist central licensed fields.
patch("DetailScreen.kt", "    var meta by remember(item.id) { mutableStateOf(MetaRepo.cached(item)) }", '''    var meta by remember(item.id) { mutableStateOf(MetaRepo.cached(item)) }
    var blofyCentralDetail by remember(item.id,Lang.code(),PlaylistStore.dbKey) { mutableStateOf<BlofyCentralServices.Detail?>(null) }''')
patch("DetailScreen.kt", '''        MetaRepo.extended(ctx, item, needAge = needAge)?.let { meta = it }
        metaDone = true
    }''', '''        MetaRepo.extended(ctx, item, needAge = needAge)?.let { meta = it }
        metaDone = true
        if(BlofyCentralServices.ENABLED && showActions && !embedded && !DemoMode.active && item.kind != Kind.LIVE) {
            val central=BlofyCentralServices.detail(item,meta)
            if(central!=null) {
                blofyCentralDetail=central
                meta=central.meta
            }
        }
    }''')
patch("DetailScreen.kt", '            if (BlofyCentralServices.ENABLED && showActions && !embedded && !DemoMode.active)\n                item(key = "blofy_awards") { BlofyAwardsSection(meta) }', '''            if (BlofyCentralServices.ENABLED && showActions && !embedded && !DemoMode.active && item.kind != Kind.LIVE) {
                if (blofyCentralDetail != null)
                    item(key = "blofy_rating_sources") { BlofyRatingSources(blofyCentralDetail) }
                if (item.kind == Kind.SERIES && blofyCentralDetail?.series != null)
                    item(key = "blofy_series_facts") { BlofySeriesFactsSection(blofyCentralDetail?.series) }
            }
            if (BlofyCentralServices.ENABLED && showActions && !embedded && !DemoMode.active)
                item(key = "blofy_awards") { BlofyAwardsSection(meta) }''')
with (src/"BlofyPremium.kt").open("a") as out:
    out.write('''

/** Compact source-labelled vote counts; no artificial scores or placeholder zeroes. */
@Composable
internal fun BlofyRatingSources(detail: BlofyCentralServices.Detail?) {
    if(detail==null || (detail.imdbVotes==null && detail.tmdbVotes==null)) return
    val fmt=java.text.NumberFormat.getIntegerInstance(Lang.locale())
    Row(Modifier.fillMaxWidth().padding(horizontal=RowPadX,vertical=6.dp),
        horizontalArrangement=Arrangement.spacedBy(16.dp)) {
        detail.imdbVotes?.let {
            Text("IMDb · "+fmt.format(it)+" "+premiumText("صوت","votes"),
                color=Color(0xFFF5C518),fontSize=DS.TextHint,raw=true)
        }
        detail.tmdbVotes?.let {
            Text("TMDB · "+fmt.format(it)+" "+premiumText("صوت","votes"),
                color=Color(0xFF64D8D1),fontSize=DS.TextHint,raw=true)
        }
    }
}

@Composable
internal fun BlofySeriesFactsSection(data:BlofyCentralServices.SeriesFacts?) {
    if(data==null) return
    val status=when(data.status) {
        "Returning Series", "Running" -> premiumText("مستمر","Returning series")
        "Ended" -> premiumText("منتهٍ","Ended")
        "To Be Determined" -> premiumText("لم يُحدد","To be determined")
        "In Development" -> premiumText("قيد التطوير","In development")
        "Canceled", "Cancelled" -> premiumText("ملغى","Canceled")
        "Planned" -> premiumText("مخطط له","Planned")
        "In Production" -> premiumText("قيد الإنتاج","In production")
        "Pilot" -> premiumText("حلقة تجريبية","Pilot")
        else -> null
    }
    if(status==null && data.premiered==null && data.ended==null && data.runtime==null) return
    Column(Modifier.fillMaxWidth().padding(horizontal=RowPadX,vertical=8.dp),
        verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(premiumText("معلومات المسلسل","Series information"),color=Color.White,
            fontSize=DS.TextSection,fontWeight=FontWeight.Bold,raw=true)
        status?.let { Text(premiumText("الحالة: ","Status: ")+it,color=Tok.TextMid,fontSize=DS.TextBody,raw=true) }
        data.premiered?.let { Text(premiumText("بداية العرض: ","Premiered: ")+it,color=Tok.TextMid,fontSize=DS.TextBody,raw=true) }
        data.ended?.let { Text(premiumText("نهاية العرض: ","Ended: ")+it,color=Tok.TextMid,fontSize=DS.TextBody,raw=true) }
        data.runtime?.let { Text(premiumText("مدة الحلقة المعتادة: ","Typical episode runtime: ")+it+" "+premiumText("دقيقة","min"),color=Tok.TextMid,fontSize=DS.TextBody,raw=true) }
        Text("TMDB",color=Muted,fontSize=DS.TextHint,raw=true)
    }
}
''')
print("BLOFY_CENTRAL_NATIVE_DETAILS=STAGED; SERIES_FACTS=STAGED; SERVICE_ENABLE_REQUIRED")


# Cinema polish uses existing layout, focus, image and quality state. No new provider calls.
patch("HomeParts.kt", "fun ScoreRow(m: Meta, sp: Int) {\n    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(sp * 0.6f))) {\n        m.imdbRating?.let {\n            Text(raw = true, text = \"IMDb $it\", color = Color.Black, fontSize = spx(sp * 0.9f), fontWeight = FontWeight.ExtraBold, maxLines = 1,\n                modifier = Modifier.clip(RoundedCornerShape(DS.RadiusBadge)).background(DS.ImdbYellow).padding(horizontal = dpx(sp * 0.5f), vertical = dpx(sp * 0.12f)))\n        }\n        m.rtRating?.let {\n            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(sp * 0.3f))) {\n                AppIcon(AIcon.Tomato, DS.TomatoRed, size = dpx(sp * 1.1f))\n                Text(raw = true, text = it, color = Color.White, fontSize = spx(sp), fontWeight = FontWeight.Bold, maxLines = 1)\n            }\n        }\n        if (m.imdbRating == null && m.rtRating == null) m.rating?.let { r ->\n            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(sp * 0.3f))) {\n                AppIcon(AIcon.Star, Accent1, size = dpx(sp * 1.1f))\n                Text(raw = true, text = String.format(\"%.1f\", r), color = Accent1, fontSize = spx(sp), fontWeight = FontWeight.SemiBold)\n            }\n        }\n    }\n}", "fun ScoreRow(m: Meta, sp: Int) {\n    val imdb = m.imdbRating?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 && it <= 10 }\n    val rating = m.rating?.takeIf { it.isFinite() && it > 0 && it <= 10 }\n    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(sp * 0.5f))) {\n        imdb?.let { BlofyCinemaRating(\"IMDb\", it, Color(0xFFF5C518), sp) }\n        // Positive TMDB identity distinguishes native TMDB metadata from a generic provider score.\n        if (m.tmdbId > 0) rating?.let { BlofyCinemaRating(\"TMDB\", it, Color(0xFF65D9C7), sp) }\n        else if (imdb == null) rating?.let { r ->\n            Text(raw=true,text=\"★ \"+String.format(java.util.Locale.ROOT,\"%.1f\",r),color=Tok.TextMid,\n                fontSize=spx(sp),fontWeight=FontWeight.SemiBold,maxLines=1)\n        }\n    }\n}")
patch("HomeParts.kt", "        if (item.kind == Kind.SERIES && NewEpisodes.list.any { it.id == item.id }) Box(Modifier.align(Alignment.TopStart).padding(dpx(8))) { Badge(\"Neue Folge\", fg = Accent2, icon = AIcon.Sparkle) }\n        // 17c: darkening as a simple surface on top (cheaper than transparency of the whole card)", '''        if (item.kind == Kind.SERIES && NewEpisodes.list.any { it.id == item.id }) Box(Modifier.align(Alignment.TopStart).padding(dpx(8))) { Badge("Neue Folge", fg = Accent2, icon = AIcon.Sparkle) }
        // Premium quality marker: no new probing and no animation while scrolling.
        if (item.kind != Kind.LIVE && p < .12f && !DevicePerf.reduceVisuals) {
            val q=BlofyCinemaQuality(item.quality ?: QualityStore.get(item.id))
            if(q!=null) Box(Modifier.align(Alignment.TopEnd).padding(dpx(7))) { BlofyCinemaQualityTag(q) }
        }
        // 17c: darkening as a simple surface on top (cheaper than transparency of the whole card)''')
patch("BlofyPremium.kt", '                    .clip(shape).background(Brush.verticalGradient(listOf(tint.copy(alpha=.32f),Surf)))', '''                    .clip(shape).background(Brush.linearGradient(listOf(tint.copy(alpha=if(focused) .42f else .23f),Surf,Bg)))''')
patch("DetailScreen.kt", '                            Kicker(kindLabel(item.kind), raw = false)\n                            qualityOf(item)?.let { PreviewQualityBadge(it) }', '''                            Kicker(kindLabel(item.kind), raw = false)
                            qualityOf(item)?.let { PreviewQualityBadge(it) }
                            if(showActions && !embedded && !DemoMode.active && item.kind != Kind.LIVE)
                                BlofyCinemaEdition(meta?.checked == true)''')
with (src/"BlofyPremium.kt").open("a") as out:
    out.write('''

/** Compact dual-source score treatment shared by home, detail and previews. */
@Composable
internal fun BlofyCinemaRating(source:String,score:Double,tint:Color,size:Int) {
    val shape=RoundedCornerShape(DS.RadiusBadge)
    Row(Modifier.clip(shape).background(Color.Black.copy(alpha=.68f))
        .border(1.dp,tint.copy(alpha=.52f),shape).padding(horizontal=dpx(size*.44f),vertical=dpx(size*.17f)),
        horizontalArrangement=Arrangement.spacedBy(dpx(size*.34f)),verticalAlignment=Alignment.CenterVertically) {
        Text(source,color=tint,fontSize=spx(size*.80f),fontWeight=FontWeight.ExtraBold,maxLines=1,raw=true)
        Text(String.format(java.util.Locale.ROOT,"%.1f",score),color=Color.White,
            fontSize=spx(size*.95f),fontWeight=FontWeight.Bold,maxLines=1,raw=true)
    }
}

/** A source quality label, not a claim that the device has decoded the resolution. */
internal fun BlofyCinemaQuality(raw:String?):String? {
    val q=raw?.trim()?.uppercase(java.util.Locale.ROOT)?:return null
    return when {
        q in setOf("8K","4320P","UHD 8K","8K UHD") -> "8K"
        q in setOf("4K","2160P","UHD","UHD 4K","4K UHD") -> "4K"
        else -> null
    }
}
@Composable
internal fun BlofyCinemaQualityTag(quality:String) {
    val shape=RoundedCornerShape(5.dp)
    Box(Modifier.clip(shape).background(Color(0xDD10101A))
        .border(1.dp,Color(0xFFBD9DF5).copy(alpha=.7f),shape)
        .padding(horizontal=7.dp,vertical=3.dp)) {
        Text(quality,color=Color(0xFFF4E8FF),fontSize=11.sp,fontWeight=FontWeight.Bold,raw=true)
    }
}

/** Understated brand treatment; no separate hero, animation loop or decorative overlay. */
@Composable
internal fun BlofyCinemaEdition(verified:Boolean) {
    if(!verified || DevicePerf.reduceVisuals) return
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFFB18AF5)))
        Text("BLOFY CINEMA",color=Color(0xFFD8C3FA),fontSize=DS.TextHint,
            fontWeight=FontWeight.SemiBold,raw=true)
    }
}
''')
print("BLOFY_CINEMA_POLISH=DUAL_RATINGS_QUALITY_MARKERS_BRAND_STUDIO_LIGHT; NO_NEW_PROVIDER_CALLS")


# Source-only hardening: the X-Ray lookup may resolve after the dialog opens.
# X-Ray effect now lives in overlay/BlofyPremium.kt; keyed by title, season and episode.
# SQLite studio discovery now lives directly in the overlay; it never copies the title window.
# The visible row may change when the source/filter is changed; only reuse matching navigation coordinates.

patch("BlofyPremium.kt", "                        RowPosterCard(i,126.dp,Modifier,overlay=0) { onOpen(i) }", "                        RowPosterCard(i,126.dp,Modifier.onFocusChanged { focus -> if(focus.isFocused) p?.want(idx) },overlay=0,expand=false) { onOpen(i) }")
# Prevent overlapping cards in collection shelves too.
patch("BlofyPremium.kt", "                    RowPosterCard(i,126.dp,Modifier,overlay=0) { if(i.id!=current.id) onOpen(i) }", "                    RowPosterCard(i,126.dp,Modifier,overlay=0,expand=false) { if(i.id!=current.id) onOpen(i) }")
print("BLOFY_NATIVE_HARDENING=DB_XRAY_RELOAD_BOUNDED_STUDIO_SHELVES")


# VOD first-frame watchdog: only a selected video track that is actually playing,
# never live, audio-only, paused, background, buffering or an ordinary seek.
patch("PlayerScreen.kt", "        var wdTries = 0\n        val tick = object : Runnable {", '''        var wdTries = 0
        val firstFrameGuard=BlofyFirstFrameGuard()
        val tick = object : Runnable {''')
patch("PlayerScreen.kt", "                val nowT = System.currentTimeMillis()\n                if (player.playbackState == Player.STATE_BUFFERING", '''                val nowT = System.currentTimeMillis()
                val videoExpected=player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
                val eligible=!cur.live && cur.archive==null && foreground && !pError &&
                    player.playbackState==Player.STATE_READY && player.isPlaying && videoExpected &&
                    nowT-lastSeekT>4000
                if(firstFrameGuard.observe(cur.url,android.os.SystemClock.elapsedRealtime(),eligible)) {
                    // Keep the native fallback and resume position. Never mark the URL dead
                    // solely because the decoder has not rendered a first frame.
                    if(!switchSource("Video frame not rendered")) {
                        val at=player.currentPosition.coerceAtLeast(0L)
                        notice=if(Lang.code()=="ar") "إعادة محاولة عرض الفيديو" else "Retrying video rendering"
                        runCatching { player.stop(); player.seekTo(at); player.prepare() }
                    }
                }
                if (player.playbackState == Player.STATE_BUFFERING''')
patch("PlayerScreen.kt", "        val l = object : Player.Listener {\n            override fun onPlayerError(e: PlaybackException) {", '''        val l = object : Player.Listener {
            override fun onRenderedFirstFrame() { firstFrameGuard.rendered(cur.url) }
            override fun onPlayerError(e: PlaybackException) {''')
with (src/"BlofyPremium.kt").open("a") as out:
    out.write('''

/** One bounded first-frame recovery per source, at most two per player session.
 * A rendered black frame is not detectable here; this guard detects no frame at all.
 * Call only from the player application looper. */
internal class BlofyFirstFrameGuard {
    private var source:String?=null
    private var since:Long?=null
    private var seen=false
    private var attempted=false
    private var total=0
    private fun select(key:String) {
        if(source!=key) {
            source=key
            since=null
            seen=false
            attempted=false
        }
    }
    fun rendered(key:String) {
        select(key)
        seen=true
        since=null
    }
    fun observe(key:String,now:Long,eligible:Boolean):Boolean {
        select(key)
        if(seen||attempted||total>=2||!eligible) {
            since=null
            return false
        }
        val start=since
        if(start==null) { since=now; return false }
        if(now-start<15000L) return false
        attempted=true
        total++
        since=null
        return true
    }
}
''')
print("BLOFY_VOD_FIRST_FRAME_GUARD=STAGED_BOUNDED_NATIVE_RECOVERY")

# CINEMATIC EXPERIENCE: preserve the tested catalogue loader and all playback engines.
shutil.copyfile(Path(__file__).parent/"overlay/BlofyCinemaPresentation.kt",src/"BlofyCinemaPresentation.kt")
shutil.copyfile(Path(__file__).parent/"overlay/BlofyCinemaTitleTest.kt",root/"app/src/test/java/com/ipvio/stream/BlofyCinemaTitleTest.kt")
patch("MatchLogic.kt",'var t = title.trim().replace(COUNTRY_END, "").ifEmpty { title.trim() }','var t = BlofyCinemaTitle.clean(title).replace(COUNTRY_END, "").ifEmpty { title.trim() }')
# Only presentation strings change; original IDs, titles, categories and provider URLs are retained.
patch("HomeScreen.kt","text = c.title, color = Tok.TextHi","text = BlofyCinemaTitle.display(c), color = Tok.TextHi")
patch("Billboard.kt","text = c.title, color = Tok.TextHi","text = BlofyCinemaTitle.display(c), color = Tok.TextHi",2)
patch("DetailScreen.kt","text = item.title, color = Tok.TextHi","text = BlofyCinemaTitle.display(item), color = Tok.TextHi")
patch("Components.kt","text = item.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = titleLines","text = BlofyCinemaTitle.display(item), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = titleLines")
patch("HomeParts.kt","    m?.age?.let { parts.add(it to true) }\n","")
patch("HomeParts.kt","else m?.runtime?.takeIf { it > 0 }?.let { parts.add","else m?.runtime?.takeIf { it > 1 }?.let { parts.add")
patch("HomeParts.kt","if (!dots && m != null && (m.imdbRating != null || m.rtRating != null || m.rating != null))","if (m != null && (m.imdbRating != null || m.rating != null))")
# Poster badges render above the dim layer, so ratings stay readable on unfocused posters.
def in_function(name,start,end,old,new,count=1):
    p=src/name; s=p.read_text(); a=s.index(start); b=s.index(end,a+len(start))
    block=s[a:b]; assert block.count(old)==count,(name,start,old,block.count(old))
    p.write_text(s[:a]+block.replace(old,new)+s[b:])
dim_line='        Box(Modifier.fillMaxSize().drawBehind { val d = 1f - dimA; if (d > 0.01f) drawRect(Color.Black.copy(alpha = d)) })'
in_function("HomeParts.kt","fun PosterTile(","fun LandscapeCard(",dim_line,dim_line+'\n        BlofyPosterScores(item,m,Modifier.align(Alignment.BottomEnd).padding(dpx(7)))')
in_function("HomeParts.kt","fun RowPosterCard(","private fun PosterInfo(",dim_line,dim_line+'\n        BlofyPosterScores(item,m,Modifier.align(Alignment.BottomEnd).padding(dpx(7)))')
patch("Components.kt",'''            m?.rating?.let {
                Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
                    RatingBadge(it)
                }
            }''','''            BlofyPosterScores(item,m,Modifier.align(Alignment.BottomEnd).padding(7.dp))''')
# Hero requests are debounced and shared by the central detail cache, never by bulk catalogue.
patch("HomeScreen.kt","val m = rememberFullMeta(c, rememberMeta(c))","val m = rememberBlofyHeroMeta(c,rememberFullMeta(c, rememberMeta(c)),true)")
patch("Billboard.kt","val m = rememberFullMeta(c, rememberMeta(c))","val m = rememberBlofyHeroMeta(c,rememberFullMeta(c, rememberMeta(c)),true)")
patch("Billboard.kt","val m = rememberFullMeta(item, rememberMeta(item))","val m = rememberBlofyHeroMeta(item,rememberFullMeta(item, rememberMeta(item)),trailerOn)")
# A poster fallback must never be stretched/cropped to a huge close-up.
patch("Billboard.kt","contentScale = ContentScale.Crop, alignment = if (cinema) Alignment.Center else Alignment.TopEnd","contentScale = if(m?.backdrop!=null) ContentScale.Crop else ContentScale.Fit, alignment = Alignment.Center")
# Correct title-side contrast in both RTL and LTR, without changing remote navigation.
patch("Billboard.kt","        // Optional extra darkening (search): white text stays readable on bright scene images","""        if(item!=null && item.kind!=Kind.LIVE && !hole) {
            val rtl=androidx.compose.ui.platform.LocalLayoutDirection.current==androidx.compose.ui.unit.LayoutDirection.Rtl
            val colors=if(rtl) listOf(Color.Transparent,Bg.copy(alpha=.72f)) else listOf(Bg.copy(alpha=.72f),Color.Transparent)
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(colors)))
        }
        // Optional extra darkening (search): white text stays readable on bright scene images""")
# Detail metadata: prioritize central service rather than blocking on native provider keys.
patch("DetailScreen.kt","val needAge = !embedded || showActions","val needAge = false")
patch("DetailScreen.kt",'''        MetaRepo.extended(ctx, item, needAge = needAge)?.let { meta = it }
        metaDone = true
        if(BlofyCentralServices.ENABLED && showActions && !embedded && !DemoMode.active && item.kind != Kind.LIVE) {
            val central=BlofyCentralServices.detail(item,meta)
            if(central!=null) {
                blofyCentralDetail=central
                meta=central.meta
            }
        }''','''        val central=if(BlofyCentralServices.ENABLED && showActions && !embedded && !DemoMode.active && item.kind != Kind.LIVE)
            BlofyCentralServices.detail(item,meta) else null
        if(central!=null){
            blofyCentralDetail=central
            meta=central.meta
        }else{
            MetaRepo.extended(ctx,item,needAge=needAge)?.let { meta=it }
            if(BlofyCentralServices.ENABLED && showActions && !embedded && !DemoMode.active && item.kind != Kind.LIVE){
                BlofyCentralServices.detail(item,meta)?.let{blofyCentralDetail=it;meta=it.meta}
            }
        }
        metaDone=true''')
patch("DetailScreen.kt",'''    val credits by produceState<Credits?>(null, meta?.tmdbId) {
        val m = meta
        value = if (m != null && m.tmdbId > 0) CreditsRepo.credits(ctx, m) else null
    }''','''    val credits by produceState<Credits?>(null,meta?.tmdbId,blofyCentralDetail?.credits) {
        val central=blofyCentralDetail?.credits
        value=central
        val m=meta
        val native=if(m!=null&&m.tmdbId>0&&MetaRepo.enabled()) CreditsRepo.credits(ctx,m) else null
        if(native!=null)value=if(central==null)native else Credits(
            central.cast.ifEmpty{native.cast},central.directors.ifEmpty{native.directors},native.similar)
    }''')
patch("DetailScreen.kt","modifier = Modifier.align(Alignment.Center).fillMaxWidth(0.8f).aspectRatio(16f / 9f)","modifier = Modifier.align(Alignment.Center).fillMaxSize().aspectRatio(16f / 9f)")
patch("DetailScreen.kt","contentScale = ContentScale.Crop, alignment = Alignment.TopEnd) }","contentScale = ContentScale.Crop, alignment = Alignment.Center) }")
patch("DetailScreen.kt","        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Bg, 0.3f to Bg.copy(alpha = .92f), 0.55f to Bg.copy(alpha = .5f), 0.8f to Color.Transparent)))","""        val rtl=androidx.compose.ui.platform.LocalLayoutDirection.current==androidx.compose.ui.unit.LayoutDirection.Rtl
        val shades=if(rtl) listOf(Color.Transparent,Bg.copy(alpha=.48f),Bg.copy(alpha=.91f)) else listOf(Bg.copy(alpha=.91f),Bg.copy(alpha=.48f),Color.Transparent)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(shades)))""")
patch("DetailScreen.kt","                                HeroButton(\"Trailer\", AIcon.Play, false, Modifier, bh) {","                                if(TrailerLogic.validKey(meta?.trailerKey)) HeroButton(\"Trailer\", AIcon.Play, false, Modifier, bh) {")
# Preserve both library data sets for now, without displaying a duplicated watchlist action.

# Add the crew row using the same native person navigation and focused restore ID.
patch("DetailScreen.kt",'''            if (credits == null && (meta?.tmdbId ?: 0) > 0 && CreditsRepo.lastError != null) item(key = "cerr") {''','''            credits?.directors?.takeIf{it.isNotEmpty()}?.let{crew->
                val ar=Lang.code()=="ar"
                val directors=crew.filter{it.role=="Director"}
                val writers=crew.filter{it.role!="Director"}
                if(directors.isNotEmpty())item(key="blofy_directors"){
                    CastRow(directors,title=if(ar)"الإخراج" else "Directors"){p->
                        DetailFocus.last[item.id]="c:"+p.id
                        onPerson(PersonRef(p.id,p.name,p.photo,item.id))
                    }
                }
                if(writers.isNotEmpty())item(key="blofy_creators"){
                    CastRow(writers,title=if(ar)"الكتابة وصُنّاع العمل" else "Writers & creators"){p->
                        DetailFocus.last[item.id]="c:"+p.id
                        onPerson(PersonRef(p.id,p.name,p.photo,item.id))
                    }
                }
            }
            if (credits == null && (meta?.tmdbId ?: 0) > 0 && CreditsRepo.lastError != null) item(key = "cerr") {''')
patch("CastUi.kt","modifier.width(116.dp).graphicsLayer","modifier.width(132.dp).graphicsLayer")
patch("CastUi.kt","Modifier.size(104.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Surf2, Surf)))\n                .border(3.dp, if (f) DS.FocusFill else Color.Transparent, CircleShape)","Modifier.size(124.dp,150.dp).clip(RoundedCornerShape(DS.RadiusCard)).background(Brush.linearGradient(listOf(Surf2, Surf)))\n                .border(2.dp, if (f) Accent2 else Color.White.copy(alpha=.12f), RoundedCornerShape(DS.RadiusCard))")
patch("CastUi.kt","restoreId: Int? = null, restoreReq: FocusRequester? = null, onPerson: (Person) -> Unit","restoreId: Int? = null, restoreReq: FocusRequester? = null, title:String = if(Lang.code()==\"ar\")\"طاقم التمثيل\" else \"Cast\", onPerson: (Person) -> Unit")
patch("CastUi.kt",'Text("Besetzung", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)','Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold,raw=true)')
patch("CastUi.kt","LaunchedEffect(ref.id) { info = CreditsRepo.person(ref.id); loaded = true }","""LaunchedEffect(ref.id) {
        val central=BlofyCentralServices.person(ref.id)
        info=central
        if(MetaRepo.enabled()) CreditsRepo.person(ref.id)?.let { native ->
            info=if(central==null)native else central.copy(titles=native.titles,dept=native.dept)
        }
        loaded=true
    }""")
print("BLOFY_CINEMATIC=DUAL_POSTER_SCORES,CENTRAL_CREDITS,CLEAN_TITLES,RTL_CONTRAST,FULL_TRAILER,PERSON_DETAILS")

# Additional visual polish; do not alter playlist import, storage or stream engines.
patch("BlofyPremium.kt","private fun BlofyStudioLogo(studio: BlofyStudioHubs.Studio, modifier: Modifier = Modifier)","internal fun BlofyStudioLogo(studio: BlofyStudioHubs.Studio, modifier: Modifier = Modifier, compact:Boolean=false)")
patch("BlofyPremium.kt",".padding(horizontal=12.dp, vertical=7.dp), contentAlignment=Alignment.Center)",".padding(horizontal=if(compact) 3.dp else 12.dp, vertical=if(compact) 2.dp else 7.dp), contentAlignment=Alignment.Center)")
patch("HomeParts.kt","BlofyPosterScores(item,m,Modifier.align(Alignment.BottomEnd).padding(dpx(7)))","BlofyPosterScores(item,m,Modifier.align(Alignment.BottomEnd).padding(dpx(7)))\n        if(!DeadLinks.isDead(item.url)) BlofyPosterMarkers(item,Modifier.align(Alignment.TopStart).padding(dpx(7)))",2)
patch("Components.kt","BlofyPosterScores(item,m,Modifier.align(Alignment.BottomEnd).padding(7.dp))","BlofyPosterScores(item,m,Modifier.align(Alignment.BottomEnd).padding(7.dp))\n            if(!kindBadge && !DeadLinks.isDead(item.url)) BlofyPosterMarkers(item,Modifier.align(Alignment.TopStart).padding(7.dp))")
patch("Ui.kt","import androidx.compose.ui.draw.rotate","import androidx.compose.ui.draw.rotate\nimport androidx.compose.ui.draw.shadow")
patch("Ui.kt","fun Modifier.focusGlow(focused: Boolean, shape: androidx.compose.ui.graphics.Shape): Modifier = this","""fun Modifier.focusGlow(focused: Boolean, shape: androidx.compose.ui.graphics.Shape): Modifier =
    if(focused && !DevicePerf.reduceVisuals && Look.motion>0)
        this.shadow(8.dp,shape,clip=false,ambientColor=Accent2,spotColor=Accent2)
    else this""")
patch("HomeScreen.kt","val m = rememberMeta(c)\n            // 17c: calm picture","val m = rememberBlofyHeroMeta(c,rememberMeta(c),true)\n            // 17c: calm picture")
patch("Billboard.kt","val m = rememberMeta(it0)\n                // Full-screen picture","val m = rememberBlofyHeroMeta(it0,rememberMeta(it0),true)\n                // Full-screen picture")
patch("Header.kt",'java.text.SimpleDateFormat(if (h24) "HH:mm" else "h:mm a", java.util.Locale.getDefault())','java.text.SimpleDateFormat(if (h24) "HH:mm" else "h:mm a", Lang.locale())')
patch("Header.kt",'java.text.SimpleDateFormat("EEE, d. MMM", java.util.Locale.getDefault())','java.text.SimpleDateFormat(if(Lang.code()=="ar") "EEE، d MMM" else "EEE, d. MMM", Lang.locale())')
# Let the system's Arabic sans fallback render Arabic text; preserve explicit
# user font choices. A dedicated bundled Arabic font needs a licensed asset.
patch("Lang.kt","    val merged = style.merge(\n","""    val shown=if(raw)text else Lang.tr(text)
    val arabic=shown.any{it in '\\u0600'..'\\u06ff'||it in '\\u0750'..'\\u077f'||it in '\\u08a0'..'\\u08ff'}
    val defaultFamily=if(arabic && General.fontIdx in 0..1) FontFamily.SansSerif else General.fontFamily()
    val merged = style.merge(
""")
patch("Lang.kt","if (style.fontFamily == null) General.fontFamily() else null","if (style.fontFamily == null) defaultFamily else null")
patch("Lang.kt","text = if (raw) text else Lang.tr(text), modifier = modifier","text = shown, modifier = modifier")
# Keep the user on a cinematic title screen while real episodes are fetched.
patch("DetailScreen.kt",'''        Box(Modifier.fillMaxSize().background(Bg), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (!failed) {
                    Spinner(Accent2, Modifier.size(48.dp))
                    Text("Folgen werden geladen …", color = Muted, fontSize = 18.sp)''','''        val loadingMeta=rememberBlofyHeroMeta(item,rememberMeta(item),true)
        Box(Modifier.fillMaxSize().background(Bg), contentAlignment = Alignment.Center) {
            val backdrop=loadingMeta?.backdrop
            val cover=backdrop?:loadingMeta?.poster?:item.logo
            if(cover!=null) AsyncImage(cover,null,Modifier.fillMaxSize(),contentScale=if(backdrop!=null) ContentScale.Crop else ContentScale.Fit)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Bg.copy(alpha=.45f),Bg.copy(alpha=.9f),Bg))))
            Column(Modifier.padding(32.dp),horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (!failed) {
                    Text(BlofyCinemaTitle.display(item),color=Color.White,fontSize=spx(52),fontWeight=FontWeight.ExtraBold,raw=true,maxLines=2)
                    HeroMetaLine(item,loadingMeta)
                    Spinner(Accent2, Modifier.size(40.dp))
                    Text(if(Lang.code()=="ar")"جارٍ تجهيز المواسم والحلقات…" else "Preparing seasons and episodes…", color = Muted, fontSize = 18.sp,raw=true)''')
# Compact media facts; the full track list remains available in the player.
patch("MediaProbe.kt",'''    val text = MediaProbeLogic.line(i, { langLabel(it) }, Lang.tr("Ton"), Lang.tr("Untertitel"))''','''    val audioLabel=if(Lang.code()=="ar")"مسارات الصوت" else "Audio tracks"
    val subtitleLabel=if(Lang.code()=="ar")"الترجمات" else "Subtitles"
    val text=(listOfNotNull(i.quality,i.videoCodec)+i.hdr+
        listOfNotNull(i.audio.size.takeIf{it>0}?.let{"$audioLabel: $it"},
            i.subtitles.size.takeIf{it>0}?.let{"$subtitleLabel: $it"})).joinToString(" · ")''')
# Dedicated trailer audio setting, distinct from live channel previews.
patch("BlofyPremium.kt","    var previewAudio by mutableStateOf(false)","    var trailerSound by mutableStateOf(true)\n        private set\n    var previewAudio by mutableStateOf(false)")
patch("BlofyPremium.kt",'        previewAudio = p.getBoolean("preview_audio", false)','        previewAudio = p.getBoolean("preview_audio", false)\n        trailerSound = p.getBoolean("trailer_sound", true)')
patch("BlofyPremium.kt","    fun setPreviewAudio(c: Context, value: Boolean) {",'''    fun setTrailerSound(c:Context,value:Boolean){
        trailerSound=value
        c.getSharedPreferences("blofy_ui",Context.MODE_PRIVATE).edit().putBoolean("trailer_sound",value).apply()
    }
    fun setPreviewAudio(c: Context, value: Boolean) {''')
patch("SettingsHub.kt",'    ToggleRow("Trailer automatisch abspielen", "Auf der Detailseite startet der Trailer nach 2 Sekunden hinter dem Titel, solange die Knöpfe oben ausgewählt sind. Braucht einen TMDB-Schlüssel.", General.trailerPreview) { General.setTrailerPreview(ctx, it) }','''    ToggleRow(if(Lang.code()=="ar")"المعاينة السينمائية التلقائية" else "Automatic cinematic preview",null,General.trailerPreview){General.setTrailerPreview(ctx,it)}
    ToggleRow(if(Lang.code()=="ar")"صوت المعاينة السينمائية" else "Cinematic preview audio",null,BlofyUiAudio.trailerSound){BlofyUiAudio.setTrailerSound(ctx,it)}''')
patch("TrailerPreview.kt","var done by remember(key) { mutableStateOf(false) }","var done by remember(key,run) { mutableStateOf(false) }")
patch("TrailerLogic.kt",'fun attempt(n: Int, key: String?, preview: Boolean = false, lang: String = ""): Attempt?','fun attempt(n: Int, key: String?, preview: Boolean = false, lang: String = "", sound:Boolean=true): Attempt?')
patch("TrailerLogic.kt","preview, lang)?.let { Attempt","preview, lang, sound)?.let { Attempt",3)
patch("TrailerLogic.kt",'fun embedHtml(key: String?, host: String = NOCOOKIE, origin: String = host, preview: Boolean = false, lang: String = ""): String?','fun embedHtml(key: String?, host: String = NOCOOKIE, origin: String = host, preview: Boolean = false, lang: String = "", sound:Boolean=true): String?')
patch("TrailerLogic.kt",'        val extra = (if (preview) "&controls=0&disablekb=1&fs=0&iv_load_policy=3&modestbranding=1" else "") + lang','''        val extra = (if (preview) "&controls=0&disablekb=1&fs=0&iv_load_policy=3&modestbranding=1"+(if(sound)"" else "&mute=1") else "") + lang
        val script=if(preview) DIAG_SCRIPT.replace("func:'unMute'","func:'"+(if(sound)"unMute" else "mute")+"'").replace("args:[100]","args:[45]") else DIAG_SCRIPT''')
patch("TrailerLogic.kt",'<script>$DIAG_SCRIPT</script>','<script>$script</script>')
patch("TrailerPreview.kt",'lang = TrailerLogic.langParams(ui, TrailerLogic.wantCaptions(trailerLang, ui)))','lang = TrailerLogic.langParams(ui, TrailerLogic.wantCaptions(trailerLang, ui)),sound=BlofyUiAudio.trailerSound)')
# Recreate the isolated WebView if its audio preference changes.
patch("TrailerPreview.kt","androidx.compose.runtime.key(attempt) {","androidx.compose.runtime.key(attempt,BlofyUiAudio.trailerSound) {")
print("BLOFY_CINEMATIC_POLISH=NEW_MARKERS,EXISTING_BRAND_ASSETS,LOW_DEVICE_GLOW,ARABIC_FALLBACK,EPISODE_LOADING,TRAILER_SOUND")

# Verified original BLOFY recommendation contract: only exact IDs already in
# the selected catalogue. One bounded background query, no external search.
patch("Catalog.kt", "    /** Episodes of the series with [id] as [EpisodeTable]; empty when it has none. */", '''    internal fun blofyByTmdb(kind:Kind, ids:List<Int>):List<Item> {
        val wanted=ids.filter{it>0}.distinct().take(40)
        if(wanted.isEmpty()||kind==Kind.LIVE)return emptyList()
        val args=(listOf(CatalogLogic.kindCode(kind).toString())+wanted.map{it.toString()}).toTypedArray()
        val sql="SELECT "+CatalogLogic.COLS+" FROM item WHERE kind=? AND tmdb IN ("+
            wanted.joinToString(","){"?"}+") ORDER BY rowid LIMIT 1600"
        return query(sql,args,::rowOf).mapNotNull{item(it)}
    }

    /** Episodes of the series with [id] as [EpisodeTable]; empty when it has none. */''')
patch("DetailScreen.kt",'''    val similar by produceState(emptyList<Item>(), credits, all) {
        val c = credits ?: return@produceState
        // T-108 (E20): database mode: matched against the whole database
        value = withContext(Dispatchers.Default) { (DbMatch.matches(c.similar, 30) ?: LibMatch.matches(all, c.similar, 30)).filter { s -> s.id != item.id } }
    }''','''    val similar by produceState(emptyList<Item>(),item.id,credits,blofyCentralDetail?.recommendedIds,all,PlaylistStore.dbKey) {
        value=emptyList()
        val ids=blofyCentralDetail?.recommendedIds.orEmpty()
        val refs=credits?.similar.orEmpty()
        if(ids.isEmpty()&&refs.isEmpty())return@produceState
        value=withContext(Dispatchers.IO){
            val shown=PlaylistStore.shownFilter()
            val known=if(ids.isEmpty())emptyList() else if(PlaylistStore.dbKey!=null)
                PlaylistStore.catalogNow()?.blofyByTmdb(item.kind,ids).orEmpty()
            else all.filter{it.kind==item.kind&&it.tmdb in ids}
            val visible=PrivateCats.filter(known.filter(shown)).groupBy{it.tmdb}
            val exact=ids.mapNotNull{visible[it]?.firstOrNull()}
            val native=if(refs.isEmpty())emptyList() else DbMatch.matches(refs,30)?:LibMatch.matches(all,refs,30)
            PrivateCats.filter((exact+native).filter{it.id!=item.id&&shown(it)}).distinctBy{it.id}.take(30)
        }
    }''')
print("BLOFY_CINEMA_RECOMMENDATIONS=EXACT_LOCAL_TMDB_IDENTITIES")

# Preserve the original BLOFY foreground and bounded-preview lifecycle.
patch("TrailerPreview.kt",'''    var resumed by remember { mutableStateOf(true) }
    val lifecycle = activity?.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, ev ->''','''    val lifecycle = activity?.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED)==true) }
    var windowFocused by remember(activity) { mutableStateOf(activity?.hasWindowFocus()==true) }
    DisposableEffect(activity) {
        val tree=activity?.window?.decorView?.viewTreeObserver
        val listener=android.view.ViewTreeObserver.OnWindowFocusChangeListener { focus -> windowFocused=focus }
        tree?.addOnWindowFocusChangeListener(listener)
        windowFocused=activity?.hasWindowFocus()==true
        onDispose { if(tree?.isAlive==true)tree.removeOnWindowFocusChangeListener(listener) }
    }
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, ev ->''')
patch("TrailerPreview.kt","    val run = active && resumed","    val run = active && resumed && windowFocused && !DevicePerf.reduceVisuals")
patch("TrailerPreview.kt",'''    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        delay(REVEAL_DELAY_MS)
        shown = true
    }''','''    LaunchedEffect(playing,run) {
        if (!playing||!run) return@LaunchedEffect
        delay(REVEAL_DELAY_MS)
        shown=true
        // Do not keep a preview decoder or WebView alive indefinitely.
        delay(180_000L)
        done=true
    }''')
print("BLOFY_PREVIEW_LIFECYCLE=FOREGROUND_ONLY,BOUNDED_DURATION,LOW_DEVICE_GUARD")

# Preserve native login forms, remove the QR panel from primary navigation and
# expose it only by explicit request. Keep legacy transfer/import functionality.
patch("AddPlaylistScreen.kt","    var phoneHelp by remember { mutableStateOf<PhoneHelp?>(null) }","    var phoneHelp by remember { mutableStateOf<PhoneHelp?>(null) }\n    var blofyPhonePanel by remember { mutableStateOf(false) }")
patch("AddPlaylistScreen.kt",'''                        ListButton("BLOFY", Modifier.fillMaxWidth()) { blofyCodeOpen = true }
                        ListButton("Manuell eingeben", Modifier.fillMaxWidth().focusRequester(hubFocus), primary = true) { manual = true }''','''                        ListButton(if(Lang.code()=="ar")"كود BLOFY" else "BLOFY code", Modifier.fillMaxWidth()) { blofyCodeOpen = true }
                        ListButton("Xtream", Modifier.fillMaxWidth().focusRequester(hubFocus), primary = true) { xtream=true;stalker=false;manual=true }
                        ListButton("M3U", Modifier.fillMaxWidth()) { xtream=false;stalker=false;manual=true }
                        ListButton(if(Lang.code()=="ar")"طرق أخرى" else "More options",Modifier.fillMaxWidth()) { manual=true;stalker=true;xtream=false }
                        ListButton(if(Lang.code()=="ar")"الاستيراد من الجوال (اختياري)" else "Phone import (optional)", Modifier.fillMaxWidth()) { blofyPhonePanel=!blofyPhonePanel }''')
patch("AddPlaylistScreen.kt",'''                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ModeTab("M3U-Link", !xtream && !stalker, Modifier.weight(1f).focusRequester(manualFocus))''','''                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ModeTab("BLOFY", false, Modifier.weight(1f)){blofyCodeOpen=true}
                            ModeTab("M3U-Link", !xtream && !stalker, Modifier.weight(1f).focusRequester(manualFocus))''')
patch("AddPlaylistScreen.kt","                PhoneCardTv(Modifier.weight(0.85f).padding(vertical = 12.dp), phoneAddress, receiver.code)",'''                if(blofyPhonePanel) PhoneCardTv(Modifier.weight(0.85f).padding(vertical=12.dp),phoneAddress,receiver.code)
                else Column(Modifier.weight(.85f).fillMaxHeight().padding(18.dp),
                    verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally){
                    BrandMark(Modifier.size(104.dp))
                    Spacer(Modifier.height(18.dp))
                    BrandWordmark(Modifier.height(34.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(if(Lang.code()=="ar")"عالمك السينمائي" else "Your cinematic world",color=Accent2,
                        fontSize=DS.TextSection,fontWeight=FontWeight.Bold,raw=true)
                    Text(if(Lang.code()=="ar")"اختر طريقة تسجيل الدخول المناسبة لاشتراكك" else "Choose how to connect your subscription",
                        color=Muted,fontSize=DS.TextLead,raw=true,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                }''')
# Keep upstream license and third-party credits; change product-facing labels
# only. Never rewrite protocol user-agents or third-party identifiers.
patch("AddPlaylistScreen.kt","IPVIO Stream ist nur ein Abspielgerät. Die App liefert selbst keine Sender, Filme, Serien und keine Playlist. Den Link oder die Zugangsdaten bekommst du von deinem IPTV-Anbieter oder aus deiner eigenen Quelle. Wir können dir keinen Link nennen.",
    "BLOFY STREAM unterstützt autorisierte Abonnements und eigene Wiedergabelisten. Verwende nur Quellen, für die du eine Berechtigung hast.",2)
patch("AddPlaylistScreen.kt","Schon ein anderes Gerät mit IPVIO Stream? Spiele die Sicherung ein: Playlists, Zugangsdaten, Verlauf, Favoriten und Einstellungen sind danach sofort da.","BLOFY STREAM: Spiele eine kompatible Sicherung ein, um deine gespeicherten Einstellungen zu übernehmen.")
patch("SettingsHub.kt",'Cat(AIcon.Info, "Über IPVIO Stream", "Version, Quellen, Updates")','Cat(AIcon.Info, if(Lang.code()=="ar")"حول BLOFY STREAM" else "About BLOFY STREAM", "Version, Quellen, Updates")')
patch("SettingsHub.kt",'Text("IPVIO Stream · Version " + appVersion(ctx)','Text("BLOFY STREAM · Version " + appVersion(ctx)')
# Keep the upstream progress sweep and fade exactly as they are, but the
# official wordmark/emblem must never appear upside down.
# Explain the real available data rather than suggesting the user must buy a key.
patch("DetailScreen.kt",'"Tipp: Unter Einstellungen > API-Schlüssel einen eigenen TMDB-Schlüssel eintragen, dann erscheinen hier Beschreibung, Cover und Bewertungen."','if(Lang.code()=="ar")"بيانات هذا العمل غير متوفرة حاليًا." else "Details are not available for this title yet."')
print("BLOFY_ENTRY_POLISH=EXPLICIT_CODE_XTREAM_M3U,OPTIONAL_PHONE_IMPORT,UPRIGHT_LOGO,LTR_PROGRESS")

# Central AI is available only for an already loaded subscription, without
# exposing its URL or password. Translation is requested explicitly if Arabic
# TMDB metadata is missing; never spend the shared model quota for each card.
patch("DetailScreen.kt","BlofyCentralServices.ENABLED && BlofyNativeBridge.adapter != null && showActions &&","BlofyCentralServices.AI_ENABLED && BlofyNativeBridge.activeSession(ctx)!=null && showActions &&")
# Both scores independently displayed for episodes (do not suppress TMDB when IMDb exists).
patch("DetailScreen.kt",'''                em?.imdb?.let { Badge("IMDb $it", DS.ImdbYellow, Color.Black) }
                if (em?.imdb == null) em?.rating?.let { RatingBadge(it, DS.Overlay2) }''','''                em?.imdb?.replace(',','.')?.toDoubleOrNull()?.takeIf{it.isFinite()&&it>0&&it<=10}
                    ?.let{BlofyCinemaRating("IMDb",it,Color(0xFFF5C518),13)}
                em?.rating?.takeIf{it.isFinite()&&it>0&&it<=10}
                    ?.let{BlofyCinemaRating("TMDB",it,Color(0xFF65D9C7),13)}''')
print("BLOFY_CINEMA_AI_AND_EPISODES=ACTIVE_EXTERNAL_SESSION,EXPLICIT_TRANSLATION,DUAL_EPISODE_SCORES")

# Preserve an ambiguous real title through the legacy language-prefix matcher.
patch("MatchLogic.kt","        repeat(2) {\n            val m = LEAD.find(t) ?: return@repeat","        if(t.startsWith(\"IT:\",ignoreCase=true))return t\n        repeat(2) {\n            val m = LEAD.find(t) ?: return@repeat")

# The tested upstream intentionally slims the RAM window during large refreshes.
# Do not change the importer or retain a second huge catalogue in RAM. Keep
# navigation available and distinguish temporary indexing from an empty source.
patch("HomeScreen.kt",'''                            if (movies.isEmpty() && series.isEmpty()) {
                                item { EmptyHint("Diese Playlist enthält keine Filme oder Serien. Live TV findest du links.") }
                                item { EmptyHint(CONTENT_MODE_HINT.format("Filme oder Serien", "Nur Live TV")) }
                            }''','''                            if (!HomeEdit.active && movies.isEmpty() && series.isEmpty()) {
                                if(PlaylistStore.loading || (PlaylistStore.dbVodTotal?:0)>0) {
                                    item(key="blofy_vod_pending"){EmptyHint(if(Lang.code()=="ar")"جارٍ تجهيز مكتبة الأفلام والمسلسلات… يمكنك متابعة البث المباشر." else "Preparing the movie and series library. Live TV remains available.")}
                                } else {
                                    item { EmptyHint("Diese Playlist enthält keine Filme oder Serien. Live TV findest du links.") }
                                    item { EmptyHint(CONTENT_MODE_HINT.format("Filme oder Serien", "Nur Live TV")) }
                                }
                            }''')
patch("HomeScreen.kt",'''                            if (base.isEmpty()) {
                                item { EmptyHint("Keine $noun in dieser Playlist") }
                                item { EmptyHint(CONTENT_MODE_HINT.format(if (isM) "Filme" else "Serien", "Nur Live TV")) }
                            }''','''                            if (base.isEmpty()) {
                                if(PlaylistStore.loading) {
                                    item(key="blofy_pending$tab"){EmptyHint(if(Lang.code()=="ar")"جارٍ تجهيز المحتوى، المكتبة المحفوظة لا تُحذف بسبب انقطاع الاتصال." else "Preparing content. A connection loss does not delete the saved library.")}
                                } else if((PlaylistStore.dbVodTotal?:0)>0) {
                                    item(key="blofy_db_hint$tab"){EmptyHint(if(Lang.code()=="ar")"افتح كل المحتوى أو الفئات لعرض المكتبة المخزنة. تحقق من الفلاتر إذا لم يظهر هذا القسم." else "Open All or Categories to browse the saved library. Check filters if this section is missing.")}
                                } else {
                                    item { EmptyHint("Keine $noun in dieser Playlist") }
                                    item { EmptyHint(CONTENT_MODE_HINT.format(if (isM) "Filme" else "Serien", "Nur Live TV")) }
                                }
                            }''')
# In edit mode, compose lightweight reorder controls, not the full hero,
# images, video previews, and every shelf after each order change.
patch("HomeScreen.kt",'if (ready.isNotEmpty() && HomeLayout.shown("hero")) item(key = "hero")','if (!HomeEdit.active && ready.isNotEmpty() && HomeLayout.shown("hero")) item(key = "hero")')
patch("HomeScreen.kt",'''                                if (editing) item(key = "eb$blockId") { HomeEditBar(ctx, blockId) }
                                if (!HomeLayout.shown(blockId)) continue''','''                                if (editing) {
                                    item(key = "eb$blockId") { HomeEditBar(ctx, blockId) }
                                    continue
                                }
                                if (!HomeLayout.shown(blockId)) continue''')
patch("HomeScreen.kt",'"Bearbeiten: Über jeder Reihe kannst du sie verschieben oder ausblenden."','if(Lang.code()=="ar")"رتّب الأقسام وأظهر أو أخفِ ما تريده، ثم اختر تم." else "Reorder, show or hide sections, then select Done."')
print("BLOFY_HOME_STABILITY=REFRESH_AWARE_EMPTY_STATES,LIGHTWEIGHT_CUSTOMIZATION")

# Cinema defaults, not a forced reset of existing user preferences.
# Put resume, studio portals and recently added films/series above the
# secondary rows; retain every existing customization control.
patch("HomeLayout.kt",'''object HomeLayout : BlockLayout("ipvio_homelayout", HOME_BLOCKS, setOf("favch", "hist"))''','''private val BLOFY_HOME_ORDER=listOf("hero","resume","blofy_studios","chnow","newm","news","trend","topm","tops","because","mg","sg","wl","favch","histlive","hist","tiles")
object HomeLayout : BlockLayout("ipvio_homelayout",
    HOME_BLOCKS.sortedBy{BLOFY_HOME_ORDER.indexOf(it.id).takeIf{n->n>=0}?:Int.MAX_VALUE},
    setOf("favch","hist"))''')
# Respect explicit row ordering instead of silently forcing Live TV ahead of it.
patch("BillboardLogic.kt",'''        val t = order.indexOf("tiles")
        val c = order.indexOf("chnow")
        val moved = if (t >= 0 && c > t) order.toMutableList().also { it[t] = "chnow"; it[c] = "tiles" } else order
        return moved.filter { it != "tiles" }''','''        return order.filter { it != "tiles" }''')
# A thumbnail is a fallback, not a full landscape image. Draw a real gradient
# and the title beneath art so a slow/failed image request never gives a blank box.
patch("HomeParts.kt","        if (img == null && st.done) ArtPlaceholder(item, Modifier.fillMaxSize())",
    "        ArtPlaceholder(item, Modifier.fillMaxSize())\n        BlofyMissingPoster(item,m,Modifier.fillMaxSize())",2)
patch("HomeParts.kt","        st.done -> item.logo\n        else -> null","        else -> item.logo",1)
patch("HomeParts.kt","            st.done -> item.logo\n            else -> null","            else -> item.logo",1)
patch("Components.kt","            if ((!live && (st.done || img != null)) || (live && img == null && st.done)) ArtPlaceholder(item, Modifier.fillMaxSize())",
    "            if (!live || img==null) ArtPlaceholder(item,Modifier.fillMaxSize())\n            BlofyMissingPoster(item,m,Modifier.fillMaxSize())")
# Disable all background billboard work while editing; keep keyboard/remote controls alive.
patch("HomeScreen.kt","val bbTab = tab in 0..2 && !DevicePerf.reduceVisuals","val bbTab = tab in 0..2 && !DevicePerf.reduceVisuals && !HomeEdit.active")
patch("HomeScreen.kt","val bbOnState = remember(tab) {","val bbOnState = remember(tab,bbTab) {")
patch("HomeScreen.kt","trailerOn = General.trailerHome && full && !Billboard.trailerStopped,","trailerOn = General.trailerHome && full && !hidden && !HomeEdit.active && !AppNav.playing && !Billboard.trailerStopped,")
# Use real artwork as soon as available on the slideshow, not an empty screen.
patch("HomeScreen.kt","                m?.backdrop?.let { ArtImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopEnd) }",'''                val backdrop=m?.backdrop
                val fallback=m?.poster?:c.logo
                if(backdrop!=null)ArtImage(backdrop,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop,alignment=Alignment.Center)
                else if(!fallback.isNullOrBlank())ArtImage(fallback,null,Modifier.fillMaxSize(),contentScale=ContentScale.Fit,alignment=Alignment.Center)
                else ArtPlaceholder(c,Modifier.fillMaxSize(),showTitle=false)''')
patch("HomeScreen.kt","text = item.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,",
    "text = BlofyCinemaTitle.display(item), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,")
print("BLOFY_VISUAL_STABILITY=RESPECTED_HOME_ORDER,REAL_ART_FALLBACK,NO_PREVIEW_DURING_CUSTOMIZATION")

# Main slideshow preview: only while the viewer is at its watch/info actions.
# It uses the existing WebView trailer path; no new playback engine or stream.
patch("HomeScreen.kt","Hero(ready.toList(), heroH, true, onOpen, onPlayNow, header, { heroScroll(states[0]) })",
    "Hero(ready.toList(), heroH, true, onOpen, onPlayNow, header, { heroScroll(states[0]) }, !hidden && !inSidebar && !HomeEdit.active)")
patch("HomeScreen.kt","Hero(ready.toList(), heroH, false, onOpen, onPlayNow, header, { heroScroll(states[tab]) })",
    "Hero(ready.toList(), heroH, false, onOpen, onPlayNow, header, { heroScroll(states[tab]) }, !hidden && !inSidebar)")
patch("HomeScreen.kt","header: @Composable (Modifier) -> Unit, scrollY: () -> Int = { 0 }, onFocusTop: () -> Unit",
    "header: @Composable (Modifier) -> Unit, scrollY: () -> Int = { 0 }, allowTrailer:Boolean=false, onFocusTop: () -> Unit")
patch("HomeScreen.kt",'''    var idx by remember { mutableIntStateOf(0) }
    LaunchedEffect(featured.size, General.heroSec) {
        while (featured.size > 1 && General.heroSec > 0) { delay(General.heroSec * 1000L); if (!Billboard.active) idx = (idx + 1) % featured.size }
    }
    val item = featured[idx.coerceIn(0, featured.lastIndex)]''','''    var idx by remember { mutableIntStateOf(0) }
    var heroActionsFocused by remember { mutableStateOf(false) }
    LaunchedEffect(featured.size, General.heroSec) {
        while (featured.size > 1 && General.heroSec > 0) {
            delay(General.heroSec * 1000L)
            if (!Billboard.active && !heroActionsFocused && TrailerHole.rect==null) idx = (idx + 1) % featured.size
        }
    }
    val item = featured[idx.coerceIn(0, featured.lastIndex)]
    val previewAllowed=allowTrailer&&heroActionsFocused&&!Billboard.active&&General.trailerHome&&!DemoMode.active&&!DevicePerf.reduceVisuals&&!AppNav.playing
    val previewMeta=rememberBlofyHeroMeta(item,rememberMeta(item),previewAllowed)
    var stopped by remember(item.id,heroActionsFocused){mutableStateOf(false)}
    val mainPreview=previewAllowed&&!stopped&&TrailerLogic.validKey(previewMeta?.trailerKey)
    val mainVideo=mainPreview&&TrailerHole.rect!=null
    androidx.activity.compose.BackHandler(enabled=mainVideo){stopped=true}''')
patch("HomeScreen.kt",'''    Box(Modifier.fillMaxWidth().height(heroH).graphicsLayer { alpha = if (TrailerHole.rect != null) 0f else 1f }.background(Bg).clipToBounds().onFocusChanged { if (it.hasFocus) Billboard.cardFocus = false }) {''','''    Box(Modifier.fillMaxWidth().height(heroH).graphicsLayer { alpha=if(Billboard.active&&TrailerHole.rect!=null)0f else 1f }.holeBackground(Bg).clipToBounds().onFocusChanged { if (it.hasFocus) Billboard.cardFocus = false }) {''')
patch("HomeScreen.kt",'''                translationY = if (Look.motion == 0) 0f else scrollY() * 0.4f
            }) {''','''                translationY = if (Look.motion == 0) 0f else scrollY() * 0.4f
                alpha=if(mainVideo)0f else 1f
            }) {''')
patch("HomeScreen.kt","        // Gradients: left and bottom into the background, subtle at the top behind the header; plus a soft vignette",
'''        if(mainPreview)TrailerPreview(previewMeta?.trailerKey,active=true,
            modifier=Modifier.fillMaxSize(),trailerLang=previewMeta?.trailerLang)
        // Gradients: left and bottom into the background, subtle at the top behind the header; plus a soft vignette''')
patch("HomeScreen.kt","Modifier.padding(top = dpx(if (home) 12 else 8)).onFocusChanged { if (it.hasFocus) onFocusTop() }",
    "Modifier.padding(top = dpx(if (home) 12 else 8)).onFocusChanged { heroActionsFocused=it.hasFocus; if (it.hasFocus) onFocusTop() }")
# Keep existing user's reduced-motion choice and external playback behavior.
print("BLOFY_HERO_PREVIEW=FOCUS_SCOPED,EXISTING_TRAILER_PATH,STABLE_SELECTED_TITLE")

# Retain a small usable VOD shelf from the existing on-disk catalogue when
# the importer intentionally slims its RAM window. Do not reload, duplicate
# the database, download again, or keep a second full catalogue in memory.
patch("HomeScreen.kt","    val allRaw = PlaylistStore.channels",'''    val visibleWindow=PlaylistStore.channels
    val dbScope=PlaylistStore.dbKey
    val shownAccount=PlaylistStore.shownUrl
    val refreshActive=PlaylistStore.loading
    val missingKinds=remember(visibleWindow,dbScope,shownAccount,PlaylistMode.version){
        if(dbScope==null||shownAccount==null||PlaylistMode.get(ctx,shownAccount)==PlaylistMode.LIVE_ONLY)emptyList() else listOf(Kind.MOVIE,Kind.SERIES).filter{kind->
            visibleWindow.asSequence().filter{it.kind==kind}.take(32).count()<32
        }
    }
    val supplemental by key(dbScope,shownAccount,Profiles.active,Parental.version,IgnoredGroups.version,PrivateCats.version,DeadLinks.version,PlaylistMode.version) {
        produceState(emptyList<Item>(),missingKinds,refreshActive,visibleWindow){
            value=emptyList()
            if(dbScope==null||shownAccount==null||missingKinds.isEmpty()||DemoMode.active)return@produceState
            val allowed=PlaylistStore.shownFilter()
            repeat(3){attempt->
                val extra=try{withContext(BgWork.io){
                    val cat=PlaylistStore.catalogNow()?:return@withContext emptyList()
                    val cut=ContentChoiceStore.get(ctx,shownAccount)?.let{CutSet(it)}
                    val hidden=PlaylistStore.hiddenNow
                    val out=ArrayList<Item>(96)
                    for(kind in missingKinds){
                        var after:Long?=null
                        val shelf=ArrayList<Item>(48)
                        var more=true
                        repeat(3){
                            if(shelf.size<48&&more){
                                val page=cat.page(kind,null,CatalogLogic.Sort.NEW,false,after)
                                shelf.addAll(PrivateCats.filter(page.rows.filter{
                                    allowed(it)&&!LangTagLogic.hides(hidden,it.lang,it.kind)&&cut?.contains(it.group)!=true
                                }).take(48-shelf.size))
                                after=page.last
                                more=page.more&&after!=null
                            }
                        }
                        out.addAll(shelf)
                    }
                    out.distinctBy{it.id}
                }}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){emptyList()}
                if(PlaylistStore.dbKey!=dbScope||PlaylistStore.shownUrl!=shownAccount)return@produceState
                if(extra.isNotEmpty()){value=extra;return@produceState}
                if(!refreshActive)return@produceState
                if(attempt<2)delay(900)
            }
        }
    }
    val allRaw=remember(visibleWindow,supplemental){
        if(supplemental.isEmpty())visibleWindow
        else {
            val ids=supplemental.mapTo(HashSet()){it.id}
            visibleWindow.forEach{ids.remove(it.id)}
            visibleWindow+supplemental.filter{it.id in ids}
        }
    }''')
# Keep tests synchronized with the change to user-controlled ordering.
p=root/"app/src/test/java/com/ipvio/stream/BillboardLogicTest.kt"
test=p.read_text()
assert test.count('assertEquals(listOf("hero", "chnow", "resume", "newm"), BillboardLogic.homeOrder(order, classic = false))')==1
test=test.replace('fun newHomeHasNoTilesAndLiveRowUnderTheBigPicture()', 'fun newHomeHidesTilesAndRespectsCustomOrder()').replace(
    'assertEquals(listOf("hero", "chnow", "resume", "newm"), BillboardLogic.homeOrder(order, classic = false))',
    'assertEquals(listOf("hero", "resume", "chnow", "newm"), BillboardLogic.homeOrder(order, classic = false))')
p.write_text(test)
print("BLOFY_LIBRARY_FALLBACK=BOUNDED_EXISTING_DB_READS,NO_IMPORTER_CHANGE")

# Durability repair: do not unlink a good cache before replacing it.
# Keep the original native importer and file format. Only commit and recovery change.
patch("PlaylistStore.kt",'''        counts: Map<String, Int>, bytes: Map<String, Long>, hidden: Set<String>
    ) {
        bumpGen(url)''','''        counts: Map<String, Int>, bytes: Map<String, Long>, hidden: Set<String>,
        requireDurable:Boolean=false
    ) {
        bumpGen(url)''')
patch("PlaylistStore.kt",'''                BufferedOutputStream(FileOutputStream(t), 1 shl 16).use { PlaylistCacheIO.write(it, url, list, epg, order, counts, bytes, hidden) }''','''                FileOutputStream(t).use { stream ->
                    BufferedOutputStream(stream,1 shl 16).use { buffer ->
                        PlaylistCacheIO.write(buffer,url,list,epg,order,counts,bytes,hidden)
                        buffer.flush()
                        stream.fd.sync()
                    }
                }''')
patch("PlaylistStore.kt",'''            f.delete()
            t.renameTo(f)
            SpeedLog.since("S7", "stored list written", t0, list.size)   // T-108b
        } catch (e: Exception) {
        }
    }''','''            // Same directory, same filesystem: atomic replacement, no gap with missing cache.
            android.system.Os.rename(t.absolutePath,f.absolutePath)
            SpeedLog.since("S7", "stored list written", t0, list.size)
        } catch (e: Exception) {
            Diag.note("BLOFY stored library write failed: "+e.javaClass.simpleName)
            if(requireDurable)throw java.io.IOException("Could not save library",e)
        }
    }''')
patch("PlaylistStore.kt",'''        if (gzTmp.exists() && gzTmp.length() > 0) { gz.delete(); gzTmp.renameTo(gz) }
        rawFile(c, u).delete(); infoFile(c, u).delete()''','''        // A missing or empty compressed candidate is not a committed backup.
        // Preserve the raw source and its resume information in that case.
        if(!gzTmp.isFile||gzTmp.length()==0L)return
        java.io.RandomAccessFile(gzTmp,"rw").use{it.fd.sync()}
        android.system.Os.rename(gzTmp.absolutePath,gz.absolutePath)
        rawFile(c,u).delete();infoFile(c,u).delete()''')
patch("PlaylistStore.kt",'''                writeCache(c, u, parsed.items, urls, order, parsed.counts, parsed.bytes, b.hidden)
                saveTypeCounts''','''                writeCache(c,u,parsed.items,urls,order,parsed.counts,parsed.bytes,b.hidden,requireDurable=true)
                saveTypeCounts''')
# Adopt a successfully written subscription before scheduling EPG, artwork or
# extra-playlist work. A process death in optional work must not force new login.
patch("PlaylistStore.kt",'''                afterStore(c, u, b)   // T-108f: mode marker, real type counts, clean-up (after the whole list is in place)
                val list = parsed.items''','''                afterStore(c,u,b)
                if(save)finishSave(c,u)
                val list=parsed.items''')
patch("PlaylistStore.kt",'''                loadExtras(c, network = true)
                if (save) finishSave(c, u)''','''                loadExtras(c, network = true)''')
# Do not advance past the initial saved account until the preference write
# has completed; encrypted format and existing account names stay intact.
patch("PlaylistStore.kt",'''        else e.putString("lists", a.toString()).remove("lists_enc")
        e.apply()
    }''','''        else e.putString("lists",a.toString()).remove("lists_enc")
        check(e.commit()){ "Could not persist playlist settings" }
    }''')
# Prevent redundant decrypt/key generation from racing across background workers.
patch("Secrets.kt","    private fun key(): SecretKey? = try {","    @Synchronized private fun key(): SecretKey? = try {")
# WebView renderer death otherwise can terminate the host Android process.
# A broken official trailer must return to the still image, not to sign-in.
patch("TrailerPreview.kt",'''                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading''','''                    webViewClient = object : WebViewClient() {
                        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                            // Never call loadUrl/stopLoading on a dead renderer.
                            if(holder[0]===view)holder[0]=null
                            TrailerHole.rect=null
                            (view.parent as? ViewGroup)?.removeView(view)
                            view.destroy()
                            done=true
                            Diag.note("BLOFY trailer renderer stopped; keeping artwork")
                            return true
                        }
                        override fun shouldOverrideUrlLoading''')
# Keep the full-screen official trailer under the content, with a readable
# gradient over the title side. No other video is started as a substitute.
patch("DetailScreen.kt","val previewActive = trailerOk && !trailerPaused && (if (touchInput) headerTop else heroFocused)",
    "val previewActive=trailerOk&&!trailerPaused&&headerTop&&!AppNav.playing")
patch("DetailScreen.kt",'''        // T-080: no dark gradients while the trailer plays, so the picture is seen as it is
        if (!trailerVisible) {''','''        // Maintain readable title-side contrast over still art and moving video.
        if(trailerVisible){
            val rtl=androidx.compose.ui.platform.LocalLayoutDirection.current==androidx.compose.ui.unit.LayoutDirection.Rtl
            val shades=if(rtl)listOf(Color.Transparent,Bg.copy(alpha=.15f),Bg.copy(alpha=.83f))
                else listOf(Bg.copy(alpha=.83f),Bg.copy(alpha=.15f),Color.Transparent)
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(shades)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent,Color.Transparent,Bg.copy(alpha=.90f)))))
        }
        if (!trailerVisible) {''')
patch("DetailScreen.kt",'''!embedded && !DemoMode.active && Lang.code()=="ar" && !sourceOverview.isNullOrBlank()) {''','''!embedded && !DemoMode.active && Lang.code()=="ar" && !sourceOverview.isNullOrBlank() &&
                            (blofyTranslation!=null || sourceOverview.count{it in '\\u0600'..'\\u06ff'} < sourceOverview.count{it.isLetter()}/3)) {''')
print("BLOFY_RECOVERY=ATOMIC_CACHE_REPLACE,DURABLE_SUBSCRIPTION,TRAILER_RENDERER_RECOVERY")

# Keep focus and the action row in place when the preview starts.
# The trailer is a moving backdrop, not a separate screen.
patch("DetailScreen.kt",'''                                if (trailerVisible) HeroButton(if (trailerPaused) "Trailer weiter" else "Trailer stoppen", if (trailerPaused) AIcon.Play else AIcon.Close, false, Modifier, bh) { trailerPaused = !trailerPaused }
''','')
patch("DetailScreen.kt","if (!trailerVisible) Row(horizontalArrangement = Arrangement.spacedBy(dpx(12))) {","Row(horizontalArrangement = Arrangement.spacedBy(dpx(12))) {",2)
patch("DetailScreen.kt",'''                                if (trailerOk) HeroButton(if (trailerPaused) "Trailer weiter" else "Trailer stoppen", if (trailerPaused) AIcon.Play else AIcon.Close, false, Modifier, bh) { trailerPaused = !trailerPaused }
                                if(TrailerLogic.validKey(meta?.trailerKey)) HeroButton("Trailer", AIcon.Play, false, Modifier, bh) {
                                    // T-032: with the automatic trailer on, YouTube opens at once; otherwise the user chooses (T-080)
                                    if (General.trailerPreview) openTrailer(ctx, meta?.trailerKey, item.title) else trailerMenu = true
                                }''','''                                if (trailerOk) HeroButton(
                                    if(Lang.code()=="ar") { if(trailerPaused)"المعاينة" else "إيقاف المعاينة" }
                                    else if(trailerPaused)"Preview" else "Stop preview",
                                    if(trailerPaused) AIcon.Play else AIcon.Close,false,Modifier,bh){trailerPaused=!trailerPaused}
                                else if(TrailerLogic.validKey(meta?.trailerKey)) HeroButton("Trailer",AIcon.Play,false,Modifier,bh){trailerMenu=true}''')
patch("DetailScreen.kt",'DetailPill(if (showOptions) "Optionen ausblenden" else "Wiedergabe-Optionen")',
    'DetailPill(if(Lang.code()=="ar") { if(showOptions)"إخفاء خيارات التشغيل" else "خيارات التشغيل" } else if(showOptions)"Hide playback options" else "Playback options")')
# Preview must wait until the initial library is ready; honor the actual
# user's trailer switch even on an emulator when a single preview is safe.
patch("TrailerPreview.kt","val run = active && resumed && windowFocused && !DevicePerf.reduceVisuals",
    "val run = active && resumed && windowFocused && !PlaylistStore.loading && !AppNav.playing")
print("BLOFY_DETAIL_STABILITY=STABLE_ACTIONS,ONE_INLINE_PREVIEW_CONTROL,ARABIC_PLAYBACK_OPTIONS")

# Manual viewing and automatic cinematic background are separate actions.
# The manual dialog opens only on a user click; close it before handing
# control to an external YouTube application.
patch("DetailScreen.kt","val previewActive=trailerOk&&!trailerPaused&&headerTop&&!AppNav.playing",
    "val previewActive=trailerOk&&!trailerPaused&&headerTop&&!trailerInApp&&!trailerMenu&&!AppNav.playing")
patch("DetailScreen.kt",'''                                if (trailerOk) HeroButton(
                                    if(Lang.code()=="ar") { if(trailerPaused)"المعاينة" else "إيقاف المعاينة" }
                                    else if(trailerPaused)"Preview" else "Stop preview",
                                    if(trailerPaused) AIcon.Play else AIcon.Close,false,Modifier,bh){trailerPaused=!trailerPaused}
                                else if(TrailerLogic.validKey(meta?.trailerKey)) HeroButton("Trailer",AIcon.Play,false,Modifier,bh){trailerMenu=true}''','''                                if(TrailerLogic.validKey(meta?.trailerKey)) HeroButton(
                                    if(Lang.code()=="ar")"المقطع الدعائي" else "Trailer",
                                    AIcon.Play,false,Modifier,bh){trailerInApp=true}''')
# Keep the manual trailer composed independently of whether the background
# happens to be visible. The existing dialog is otherwise unchanged.
patch("TrailerDialog.kt",'''                if (attempt + 1 < TrailerLogic.ATTEMPTS) attempt++ else { Diag.report("Trailer: no way played, opening outside"); external() }''','''                if(attempt+1<TrailerLogic.ATTEMPTS)attempt++ else {
                    Diag.report("Trailer: no embed available")
                    failed=true
                }''')
patch("TrailerDialog.kt","    var attempt by remember(key) { mutableStateOf(0) }","    var attempt by remember(key) { mutableStateOf(0) }\n    var failed by remember(key){mutableStateOf(false)}")
patch("TrailerDialog.kt","                if (way != null) AndroidView(","                if (way != null && !failed) AndroidView(")
patch("TrailerDialog.kt","                                    if (TrailerLogic.isVideoBlocked(TrailerLogic.playerError(msg))) external()",
    "                                    if (TrailerLogic.isVideoBlocked(TrailerLogic.playerError(msg))) failed=true")
patch("TrailerDialog.kt",'''                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading''','''                            webViewClient = object : WebViewClient() {
                                override fun onRenderProcessGone(view:WebView,detail:android.webkit.RenderProcessGoneDetail):Boolean{
                                    if(holder[0]===view)holder[0]=null
                                    (view.parent as? android.view.ViewGroup)?.removeView(view)
                                    view.destroy()
                                    failed=true
                                    return true
                                }
                                override fun shouldOverrideUrlLoading''')
patch("TrailerDialog.kt",'''            PillButton(Lang.tr("Im YouTube öffnen"), modifier = Modifier.align(Alignment.TopEnd).padding(24.dp).focusRequester(buttonFocus), light = true) { onOpenExternal() }''','''            if(failed)Text(
                if(Lang.code()=="ar")"تعذر عرض الإعلان داخل التطبيق. يمكنك فتحه في YouTube." else "This trailer cannot be played here. You can open it in YouTube.",
                modifier=Modifier.align(Alignment.Center).padding(48.dp),color=Color.White,fontSize=DS.TextLead,raw=true)
            PillButton(Lang.tr("Im YouTube öffnen"), modifier = Modifier.align(Alignment.TopEnd).padding(24.dp).focusRequester(buttonFocus), light = true) { external() }''')
# Keep the renderer's lifecycle tied to the visible manual embed.
patch("TrailerDialog.kt","            androidx.compose.runtime.key(attempt) {","            androidx.compose.runtime.key(attempt,failed) {")
# Automatic featured preview: the hero itself is the background, and it
# should not require the viewer to land on a particular button first.
# While a card is focused the existing Billboard owns the preview instead.
patch("HomeScreen.kt","val previewAllowed=allowTrailer&&heroActionsFocused&&!Billboard.active&&General.trailerHome&&!DemoMode.active&&!DevicePerf.reduceVisuals&&!AppNav.playing",
    "val previewAllowed=allowTrailer&&!Billboard.active&&General.trailerHome&&!DemoMode.active&&!AppNav.playing&&!PlaylistStore.loading&&scrollY()<48")
# RTL contrast on the featured banner, with a less aggressive bottom fade.
patch("HomeScreen.kt",'''        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Bg, 0.28f to Bg.copy(alpha = .9f), 0.5f to Bg.copy(alpha = .45f), 0.72f to Color.Transparent)))''','''        val rtl=androidx.compose.ui.platform.LocalLayoutDirection.current==androidx.compose.ui.unit.LayoutDirection.Rtl
        val shades=if(rtl)listOf(Color.Transparent,Color.Transparent,Bg.copy(alpha=.47f),Bg.copy(alpha=.92f))
            else listOf(Bg.copy(alpha=.92f),Bg.copy(alpha=.47f),Color.Transparent,Color.Transparent)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(shades)))''')
print("BLOFY_CINEMA_TRAILER=MANUAL_DIALOG_EXPLICIT_EXTERNAL,AUTOMATIC_BACKGROUND,RTL_HERO")

# Preserve the featured title until its trailer has had a genuine chance
# to start. A missing or blocked official trailer must never pin the slideshow.
patch("HomeScreen.kt",'''    LaunchedEffect(featured.size, General.heroSec) {
        while (featured.size > 1 && General.heroSec > 0) {
            delay(General.heroSec * 1000L)
            if (!Billboard.active && !heroActionsFocused && TrailerHole.rect==null) idx = (idx + 1) % featured.size
        }
    }''','')
patch("HomeScreen.kt",'''    val mainVideo=mainPreview&&TrailerHole.rect!=null
    androidx.activity.compose.BackHandler(enabled=mainVideo){stopped=true}''','''    val mainVideo=mainPreview&&TrailerHole.rect!=null
    LaunchedEffect(item.id,featured.size,General.heroSec,mainPreview,mainVideo,heroActionsFocused){
        if(featured.size<=1||General.heroSec<=0||heroActionsFocused||mainVideo)return@LaunchedEffect
        val dwell=if(mainPreview)maxOf(35_000L,General.heroSec*1000L) else General.heroSec*1000L
        delay(dwell)
        if(!Billboard.active&&TrailerHole.rect==null&&!heroActionsFocused)
            idx=(idx+1)%featured.size
    }
    androidx.activity.compose.BackHandler(enabled=mainVideo){stopped=true}''')
# When a preview ends or fails, notify its owner so the main slideshow can
# rotate and the still background stays in place. No change to video engines.
patch("TrailerPreview.kt","fun TrailerPreview(key: String?, active: Boolean, modifier: Modifier = Modifier, trailerLang: String? = null) {",
    "fun TrailerPreview(key: String?, active: Boolean, modifier: Modifier = Modifier, trailerLang: String? = null, onFinished:()->Unit={}) {")
patch("TrailerPreview.kt","    if (!run || !started || done) return",
    "    val finishCallback=androidx.compose.runtime.rememberUpdatedState(onFinished)\n    LaunchedEffect(done){if(done)finishCallback.value()}\n    if (!run || !started || done) return")
patch("HomeScreen.kt","modifier=Modifier.fillMaxSize(),trailerLang=previewMeta?.trailerLang)",
    "modifier=Modifier.fillMaxSize(),trailerLang=previewMeta?.trailerLang,onFinished={stopped=true})")
# Stable disclosure for manual playback; the external action is always explicit.
patch("TrailerDialog.kt","LaunchedEffect(key, attempt) {\n            delay(ATTEMPT_MS)",
    "LaunchedEffect(key,attempt,failed) {\n            if(failed)return@LaunchedEffect\n            delay(ATTEMPT_MS)")
print("BLOFY_TRAILER_DWELL=BOUNDED_STARTUP,STILL_IMAGE_FALLBACK,NO_FORCED_EXTERNAL_LAUNCH")

# Premium identity and cleaner TV typography on the main slideshow.
patch("HomeScreen.kt",'''                    // Only the picture quality: the filter above already says movie or series
                    qualityOf(c)?.let { Kicker(it.uppercase()) }''','''                    BlofyHeroBrand(c)''')
patch("HomeScreen.kt","val hsz = if (big) BillboardLogic.titleSp(c.title.length) else if (home) 80 else 72",
    "val hsz=if(big)BillboardLogic.titleSp(BlofyCinemaTitle.display(c).length).coerceAtMost(72) else if(home)76 else 68")
patch("HomeScreen.kt","maxLines = if (big) 1 else 2, overflow = TextOverflow.Ellipsis",
    "maxLines=2,overflow=TextOverflow.Ellipsis")
# Keep the primary action reachable while the background is playing, and
# do not shrink the interactive target merely to achieve a compact visual.
print("BLOFY_HERO_IDENTITY=STUDIO_SIGNATURE,CONTENT_TYPE,QUALITY,CLEAN_TITLE")


# Phase 01A: owner-approved entry and initial loading polish. No importer or playback changes.
patch("AddPlaylistScreen.kt","                        ListButton(if(Lang.code()==\"ar\")\"كود BLOFY\" else \"BLOFY code\", Modifier.fillMaxWidth()) { blofyCodeOpen = true }\n                        ListButton(\"Xtream\", Modifier.fillMaxWidth().focusRequester(hubFocus), primary = true) { xtream=true;stalker=false;manual=true }\n                        ListButton(\"M3U\", Modifier.fillMaxWidth()) { xtream=false;stalker=false;manual=true }\n                        ListButton(if(Lang.code()==\"ar\")\"طرق أخرى\" else \"More options\",Modifier.fillMaxWidth()) { manual=true;stalker=true;xtream=false }\n                        ListButton(if(Lang.code()==\"ar\")\"الاستيراد من الجوال (اختياري)\" else \"Phone import (optional)\", Modifier.fillMaxWidth()) { blofyPhonePanel=!blofyPhonePanel }\n                        ListButton(\"Sicherung von anderem Gerät einspielen\", Modifier.fillMaxWidth()) {\n                            try { pickBackup.launch(arrayOf(\"*/*\")) }\n                            catch (e: Exception) { needPhone(PhoneHelp.BACKUP) }\n                        }","                        BlofyEntryButton(\"BLOFY\", entryText(\"الدخول بالكود\",\"Enter your code\"), Modifier.fillMaxWidth().focusRequester(hubFocus)) { blofyCodeOpen = true }\n                        BlofyEntryButton(\"Xtream\", entryText(\"السيرفر · المستخدم · كلمة المرور\",\"Server · username · password\"), Modifier.fillMaxWidth()) { xtream=true;stalker=false;manual=true }\n                        BlofyEntryButton(\"M3U\", entryText(\"رابط أو ملف قائمة تشغيل\",\"Playlist URL or file\"), Modifier.fillMaxWidth()) { xtream=false;stalker=false;manual=true }\n                        BlofyEntryButton(entryText(\"الدخول من الجوال\",\"Connect with phone\"), entryText(\"امسح رمز QR عبر شبكة خاصة\",\"Scan QR on a private network\"), Modifier.fillMaxWidth()) { blofyPhonePanel=!blofyPhonePanel }",1)
patch("AddPlaylistScreen.kt","                            ModeTab(\"Stalker-Portal\", stalker, Modifier.weight(1f)) { stalker = true; xtream = false }\n","",1)
patch("AddPlaylistScreen.kt","                FocusButton(\"Stalker-Portal\", primary = stalker, compact = true) { stalker = true; xtream = false }\n","",1)
patch("AddPlaylistScreen.kt","            // Second device? Take everything over in one step\n            Text(\"BLOFY STREAM: Spiele eine kompatible Sicherung ein, um deine gespeicherten Einstellungen zu übernehmen.\", color = Muted, fontSize = 15.sp, lineHeight = 16.sp)\n            Row(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {\n                FocusButton(\"Sicherung von anderem Gerät einspielen\", compact = true) {\n                    try { pickBackup.launch(arrayOf(\"*/*\")) }\n                    catch (e: Exception) { PlaylistStore.error = \"Auf diesem Gerät gibt es keine Dateiauswahl. Spiele die Sicherung über die Handy-Seite rechts ein.\" }\n                }\n            }","            if (!compact) FocusButton(entryText(\"الدخول من الجوال\",\"Connect with phone\"), compact=true) { blofyPhonePanel=!blofyPhonePanel }",1)
patch("AddPlaylistScreen.kt","        if (!compact) PhoneCard(Modifier.weight(1f), if (serving && ip != null) \"http://\" + ip + \":\" + receiver.port else null, receiver.code)","        if (!compact && blofyPhonePanel) PhoneCard(Modifier.weight(1f), if (serving && ip != null) \"http://\" + ip + \":\" + receiver.port else null, receiver.code)",1)
patch("AddPlaylistScreen.kt","    DisposableEffect(Unit) {\n        // Round 20: upload a playlist file","    DisposableEffect(blofyPhonePanel, phoneHelp) {\n        // Round 20: upload a playlist file",1)
patch("AddPlaylistScreen.kt","        serving = receiver.start()\n        onDispose { receiver.stop() }","        serving = (blofyPhonePanel || phoneHelp != null) && receiver.start()\n        onDispose { receiver.stop() }",1)
patch("AddPlaylistScreen.kt","            if (phoneAddress == null) PlaylistStore.error = \"Die Übertragung vom Handy ist gerade nicht verfügbar. Das Gerät muss mit dem WLAN verbunden sein.\"\n            else phoneHelp = kind","            if (ip == null) PlaylistStore.error = entryText(\"اتصل بشبكة خاصة أولاً.\",\"Connect to a private network first.\")\n            else { blofyPhonePanel=true; phoneHelp=kind }",1)
patch("AddPlaylistScreen.kt","    if (PlaylistStore.loading) { PlaylistLoadingOverlay(); return }","    if (PlaylistStore.loading) { BlofyEntryLoadingOverlay(); return }",1)
patch("AddPlaylistScreen.kt",".background(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.35f)), radius = 1400f))",".background(Brush.radialGradient(listOf(Color(0xFF20132F), Color(0xFF09070E)), radius = 1400f))",2)
patch("AddPlaylistScreen.kt","Text(\"Playlist hinzufügen\", color = Color.White, fontSize = DS.TextSection, fontWeight = FontWeight.Bold)","Text(entryText(\"إضافة قائمة تشغيل\",\"Connect a subscription\"), color = Color.White, fontSize = DS.TextSection, fontWeight = FontWeight.Bold, raw=true)",2)
patch("AddPlaylistScreen.kt","Text(\"Playlist hinzufügen\", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 14.dp))","Text(entryText(\"إضافة قائمة تشغيل\",\"Connect a subscription\"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 14.dp),raw=true)",1)
patch("AddPlaylistScreen.kt","Text(\"Einfacher mit dem Handy\", color = Accent2, fontSize = DS.TextSection, fontWeight = FontWeight.Bold)","Text(entryText(\"الدخول من الجوال\",\"Connect with phone\"), color = Accent2, fontSize = DS.TextSection, fontWeight = FontWeight.Bold,raw=true)",1)
patch("AddPlaylistScreen.kt","QrImage(address, 150.dp)","QrImage(address, 180.dp)",2)
patch("AddPlaylistScreen.kt","Text(\"Handy mit demselben WLAN verbinden wie dieses Gerät.\", color = Muted, fontSize = DS.TextHint, lineHeight = 21.sp)","Text(entryText(\"استخدم شبكة Wi-Fi خاصة موثوقة؛ الاتصال المحلي غير مشفّر.\",\"Use a trusted private Wi-Fi network; local transfer is not encrypted.\"), color = Muted, fontSize = DS.TextHint, lineHeight = 21.sp,raw=true)",1)
patch("AddPlaylistScreen.kt","Text(\"Wartet auf das Handy …\", color = Color.White, fontSize = DS.TextLead, fontWeight = FontWeight.SemiBold)","Text(entryText(\"بانتظار الجوال…\",\"Waiting for your phone…\"), color = Color.White, fontSize = DS.TextLead, fontWeight = FontWeight.SemiBold,raw=true)",1)
p=src/"AddPlaylistScreen.kt"
p.write_text(p.read_text()+"\n\nprivate fun entryText(ar: String, en: String): String = if (Lang.code()==\"ar\") ar else en\n\n@Composable\nprivate fun BlofyEntryButton(title:String, subtitle:String, modifier:Modifier=Modifier, onClick:()->Unit) {\n    var focused by remember { mutableStateOf(false) }\n    val shape=RoundedCornerShape(18.dp)\n    val scale by animateFloatAsState(if(focused) focusScale(1.025f) else 1f,focusTween(),label=\"entryFocus\")\n    Row(modifier.graphicsLayer { scaleX=scale;scaleY=scale }\n        .clip(shape)\n        .background(Brush.horizontalGradient(if(focused) listOf(Color(0xFFF0E7FF),Color(0xFFD8C0FA)) else listOf(Color(0xFF20182C),Color(0xFF14111C))))\n        .border(if(focused) 2.dp else 1.dp,if(focused) Color(0xFFB77CFF) else Color(0xFF352840),shape)\n        .onFocusChanged { focused=it.isFocused }.clickable(onClick=onClick)\n        .heightIn(min=64.dp).padding(horizontal=20.dp,vertical=9.dp),\n        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {\n        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {\n            Text(title,color=if(focused) Color(0xFF20132F) else Color.White,fontSize=19.sp,fontWeight=FontWeight.Bold,raw=true,maxLines=1)\n            Text(subtitle,color=if(focused) Color(0xFF503867) else Color(0xFFB8ACC9),fontSize=13.sp,raw=true,maxLines=1)\n        }\n        Text(if(Lang.code()==\"ar\") \"‹\" else \"›\",color=if(focused) Color(0xFF6C279F) else Accent2,fontSize=25.sp,raw=true)\n    }\n}\n\n@Composable\nprivate fun BlofyEntryLoadingOverlay() {\n    if(PlaylistStore.langAsk!=null || PlaylistStore.contentAsk!=null) { PlaylistLoadingOverlay(); return }\n    val read=PlaylistStore.bytesRead.coerceAtLeast(0L)\n    val total=PlaylistStore.totalBytes\n    val downloaded=PlaylistStore.downloadDone\n    val known=total>0L && !downloaded\n    val progress=if(known) (read.toDouble()/total.toDouble()).coerceIn(0.0,0.99).toFloat() else 0f\n    val frac by animateFloatAsState(progress,if(Look.motion>0) androidx.compose.animation.core.tween(300) else androidx.compose.animation.core.snap(),label=\"entryDownload\")\n    var lastBack by remember { mutableLongStateOf(0L) }\n    var hint by remember { mutableStateOf(false) }\n    BackHandler {\n        val now=android.os.SystemClock.elapsedRealtime()\n        if(lastBack>0L && now-lastBack<3000L) PlaylistStore.cancel()\n        else { lastBack=now;hint=true }\n    }\n    LaunchedEffect(lastBack){ if(lastBack>0L){delay(3000);hint=false} }\n    val focus=remember { FocusRequester() }\n    LaunchedEffect(Unit){runCatching { focus.requestFocus() }}\n    val phase=PlaylistStore.phase\n    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF231333),Color(0xFF09070E)),radius=1300f))\n        .focusRequester(focus).focusable().padding(24.dp),contentAlignment=Alignment.Center) {\n        Column(Modifier.widthIn(max=600.dp).fillMaxWidth().verticalScroll(rememberScrollState())\n            .clip(RoundedCornerShape(26.dp)).background(Color(0xFF14101E))\n            .border(1.dp,Color(0xFF362644),RoundedCornerShape(26.dp)).padding(28.dp),\n            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)) {\n            BrandMark(Modifier.size(76.dp))\n            BrandWordmark(Modifier.height(31.dp))\n            Text(entryText(\"جاري تجهيز مكتبتك\",\"Preparing your library\"),color=Color.White,fontSize=26.sp,fontWeight=FontWeight.Bold,raw=true)\n            Text(if(phase.isBlank()) entryText(\"جاري الاتصال…\",\"Connecting…\") else Lang.tr(phase),\n                color=Color(0xFFC7BAD8),fontSize=16.sp,raw=true,textAlign=androidx.compose.ui.text.style.TextAlign.Center)\n            if(known) {\n                CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {\n                    Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(50)).background(Color(0xFF30233E))) {\n                        Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(Brush.horizontalGradient(listOf(Color(0xFF8545DA),Color(0xFFCE9DFF)))))\n                    }\n                }\n                Text(entryText(\"تنزيل البيانات\",\"Downloading data\")+\" · \"+(progress*100).toInt()+\"%\",color=Accent2,fontSize=16.sp,raw=true)\n            } else {\n                Text(if(downloaded) entryText(\"جاري معالجة البيانات وحفظها…\",\"Processing and saving data…\")\n                    else entryText(\"جاري التحميل · الحجم غير محدد\",\"Loading · total size unavailable\"),\n                    color=Accent2,fontSize=16.sp,raw=true)\n            }\n            if(read>0L) Text(String.format(java.util.Locale.ROOT,\"%.1f MB\",read/1048576.0),color=Color(0xFFB8ACC9),fontSize=15.sp,raw=true)\n            Text(if(hint) entryText(\"اضغط رجوع مرة أخرى للإلغاء\",\"Press Back again to cancel\")\n                else entryText(\"لا تغلق التطبيق حتى يكتمل تجهيز المكتبة\",\"Keep the app open until the library is ready\"),\n                color=if(hint) Accent2 else Muted,fontSize=14.sp,raw=true,textAlign=androidx.compose.ui.text.style.TextAlign.Center)\n        }\n    }\n}\n")
print("BLOFY_FINAL_P01A=ENTRY_LOADING_UI,LOCAL_QR_OPT_IN,REAL_DOWNLOAD_PROGRESS")


# Phase 02A: library durability, concurrent-load correctness, retired OMDb source.
patch("PlaylistStore.kt","        if (!loadLock.tryLock()) return rawChannels.isNotEmpty()","        // A different in-flight load cannot certify this subscription as imported.\n        if (!loadLock.tryLock()) return false",1)
patch("PlaylistStore.kt","writeCache(c, u, b.parsed.items, epgFor(u, b.parsed.epgUrls), fetchOrder(u), b.parsed.counts, b.parsed.bytes, b.hidden)","writeCache(c, u, b.parsed.items, epgFor(u, b.parsed.epgUrls), fetchOrder(u), b.parsed.counts, b.parsed.bytes, b.hidden, requireDurable = true)",1)
patch("PlaylistStore.kt","writeCache(c, u, p.items, epg, order, p.counts, p.bytes, b.hidden)","writeCache(c, u, p.items, epg, order, p.counts, p.bytes, b.hidden, requireDurable = true)",2)
patch("PlaylistStore.kt","        val files = listOf(cacheFile(c, u), gzFile(c, u), rawFile(c, u), partFile(c, u), infoFile(c, u))\n        bumpGen(u)\n        withContext(Dispatchers.IO) { (files + files.map { tmp(it) }).forEach { runCatching { it.delete() } } }\n        prefs(c).edit().remove(apiKey(u)).apply()\n        PlaylistDiag.log(\"reload from scratch\", \"stored files deleted\")\n        refreshError = null\n        primaryItems = emptyList()\n        setItems(emptyList())\n        return load(c, u, save = false)","        // Revalidate online without removing the last usable library.\n        // The existing loader owns retries, temporary files and replacement.\n        refreshError = null\n        return load(c, u, save = false)",1)
patch("Config.kt","@Volatile var OMDB_KEY: String = clean(BuildConfig.OMDB_KEY)","@Volatile var OMDB_KEY: String = \"\"",1)
patch("Config.kt","        val o = clean(p.getString(\"omdb\", \"\").orEmpty())\n","",1)
patch("Config.kt","        if (o.isNotEmpty()) { OMDB_KEY = o; omdbOwn = true }","        OMDB_KEY = \"\"; omdbOwn = false",1)
patch("Config.kt","val t = clean(tmdb); val o = clean(omdb)","val t = clean(tmdb)",1)
patch("Config.kt","prefs(c).edit().putString(\"tmdb\", t).putString(\"omdb\", o).apply()","prefs(c).edit().putString(\"tmdb\", t).remove(\"omdb\").apply()",1)
patch("Config.kt","OMDB_KEY = o.ifEmpty { clean(BuildConfig.OMDB_KEY) }; omdbOwn = o.isNotEmpty()","OMDB_KEY = \"\"; omdbOwn = false",1)
patch("Config.kt","fun ownOmdb(c: Context): String = clean(prefs(c).getString(\"omdb\", \"\").orEmpty())","fun ownOmdb(c: Context): String = \"\"",1)
patch("SettingsHub.kt","    SettingHit(\"OMDb (IMDb, Rotten Tomatoes)\", 11, \"imdb rotten api\"),\n","",1)
patch("SettingsHub.kt","    SectionTitle(\"OMDb (IMDb- und Rotten-Tomatoes-Wertung)\")\n    Field(omdb, { omdb = it; omdbStatus = \"\" }, \"OMDb API-Schlüssel\")\n    Hint(\"Kostenlos unter omdbapi.com > API Key (FREE). Danach den Aktivierungslink in der E-Mail anklicken, sonst funktioniert der Schlüssel nicht. Geht auch ohne TMDB-Schlüssel.\")\n    if (omdbStatus.isNotBlank()) Text(omdbStatus, color = if (omdbStatus == \"Schlüssel gültig\") Accent2 else DS.Warning, fontSize = 16.sp)","    Hint(if(Lang.code()==\"ar\") \"التقييمات والبيانات من خدمة BLOFY المركزية: IMDb وTMDB.\" else \"Ratings and metadata: BLOFY central IMDb and TMDB service.\")",1)
patch("SettingsHub.kt","                omdbStatus = if (omdb.isEmpty()) \"\" else KeyCheck.omdb(omdb) ?: \"Schlüssel gültig\"","                omdbStatus = \"\"",1)
patch("SettingsHub.kt","Wertungen: OMDb. Intro-Zeiten: TheIntroDB.","Wertungen: BLOFY IMDb und TMDB. Intro-Zeiten: TheIntroDB.",1)
print("BLOFY_FINAL_P02A=NON_DESTRUCTIVE_RELOAD,DURABLE_CACHE,NO_OMDB_KEY")


# Phase 03A: cinema-only home, artwork titles, equal film/series treatment.
patch("Meta.kt","    val trailerLang: String? = null\n) {","    val trailerLang: String? = null,\n    val blofyTitleLogo: String? = null\n) {",1)
patch("HomeLayout.kt","private val BLOFY_HOME_ORDER=listOf(\"hero\",\"resume\",\"blofy_studios\",\"chnow\",\"newm\",\"news\",\"trend\",\"topm\",\"tops\",\"because\",\"mg\",\"sg\",\"wl\",\"favch\",\"histlive\",\"hist\",\"tiles\")","private val BLOFY_HOME_ORDER=listOf(\"hero\",\"resume\",\"blofy_studios\",\"newm\",\"news\",\"trend\",\"topm\",\"tops\",\"because\",\"mg\",\"sg\",\"wl\",\"hist\")",1)
patch("HomeLayout.kt","HOME_BLOCKS.sortedBy{BLOFY_HOME_ORDER.indexOf(it.id).takeIf{n->n>=0}?:Int.MAX_VALUE},\n    setOf(\"favch\",\"hist\"))","HOME_BLOCKS.filter{it.id in BLOFY_HOME_ORDER}.sortedBy{BLOFY_HOME_ORDER.indexOf(it.id)},\n    emptySet())",1)
patch("BillboardLogic.kt","        if (classic) return order\n        return order.filter { it != \"tiles\" }","        return order.filterNot { it in setOf(\"tiles\",\"favch\",\"chnow\",\"histlive\",\"clock\") }",1)
patch("BillboardLogic.kt","fun liveInPreview(classic: Boolean): Boolean = !classic","fun liveInPreview(classic: Boolean): Boolean = false",1)
patch("HomeScreen.kt","            else -> (trendItems.take(8) + rowMovies.takeLast(25).reversed() + rowSeries.takeLast(15).reversed())","            else -> blofyCinemaFeatured(trendItems.filter{it.kind==Kind.MOVIE}+rowMovies.takeLast(30).reversed(),trendItems.filter{it.kind==Kind.SERIES}+rowSeries.takeLast(30).reversed())",1)
patch("HomeScreen.kt","        ready.clear()\n        for (c in candidates) {\n            // Without a TMDB key the info comes straight from the provider (Xtream); before, the slideshow stayed empty then\n            val m = MetaRepo.basic(ctx, c) ?: MetaRepo.providerMeta(ctx, c)\n            if (m?.backdrop != null) ready.add(c)\n            if (ready.size >= 6) break\n        }\n        HeroCache.byTab[tab] = ids to ready.toList()","        // Show real library titles immediately; enrich the artwork on demand.\n        val selected=candidates.filter{it.kind!=Kind.LIVE&&!CatPlaceholder.isPlaceholder(it)}.take(6)\n        if(ready.toList()!=selected){ready.clear();ready.addAll(selected)}\n        HeroCache.byTab[tab] = ids to selected",1)
patch("HomeScreen.kt","val resumeList = remember(resumeAll, noAdult) { if (!noAdult) resumeAll else resumeAll.filterNot { ParentalLogic.isAdult(it.second.group, it.second.title) } }","val resumeList = remember(resumeAll, noAdult) { resumeAll.filter { (_,i)->i.kind!=Kind.LIVE&&(!noAdult||!ParentalLogic.isAdult(i.group,i.title)) } }",1)
patch("HomeScreen.kt","liveOn = full && !hidden, calmFade = calm","liveOn = false, calmFade = calm",1)
patch("HomeScreen.kt","                    Text(\n                        raw = true, text = BlofyCinemaTitle.display(c), color = Tok.TextHi, fontSize = spx(hsz), lineHeight = spx(if (big) BillboardLogic.titleLineSp(hsz) else hsz),\n                        fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.5).sp, maxLines=2,overflow=TextOverflow.Ellipsis\n                    )","                    BlofyArtworkTitle(c,m,hsz)",1)
patch("Billboard.kt","            Text(\n                raw = true, text = BlofyCinemaTitle.display(c), color = Tok.TextHi, fontSize = spx(tsz), lineHeight = spx(BillboardLogic.titleLineSp(tsz, classic)),\n                fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.5).sp, maxLines = 1, overflow = TextOverflow.Ellipsis\n            )","            BlofyArtworkTitle(c,m,tsz,maxLines=2)",1)
patch("DetailScreen.kt","                        if (!trailerVisible) Text(raw = true, text = BlofyCinemaTitle.display(item), color = Tok.TextHi, fontSize = spx(84), lineHeight = spx(84), fontWeight = FontWeight.ExtraBold,\n                            letterSpacing = (-1.5).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)","                        BlofyArtworkTitle(item,meta,68)",1)
patch("DetailScreen.kt","                        if (!trailerVisible) HeroMetaLine(item, meta, dots = false)","                        HeroMetaLine(item, meta, dots = false)",1)
patch("DetailScreen.kt","                                HeroButton(\"Extern\", AIcon.External, false, Modifier, bh) { playUrl?.let { openExternal(ctx, it, item.title) } }\n","",1)
patch("DetailScreen.kt","val trailerVisible = TrailerHole.rect != null","val trailerVisible = previewActive && TrailerHole.rect != null",1)
patch("HomeScreen.kt","if (home) HeroButton(\"Mehr Infos\", AIcon.Info, false, Modifier.focusRequester(HeroFocus.second), h = h) { onOpen(item) }","if (home || item.kind==Kind.SERIES) HeroButton(\"Mehr Infos\", AIcon.Info, false, Modifier.focusRequester(HeroFocus.second), h = h) { onOpen(item) }",1)
patch("HomeScreen.kt","HeroButton(\"Jetzt ansehen\", AIcon.Play, true, Modifier.focusRequester(ContentFocus.req), h) { onPlay(item) }","HeroButton(if(item.kind==Kind.SERIES) (if(Lang.code()==\"ar\")\"المواسم والحلقات\" else \"Seasons & episodes\") else \"Jetzt ansehen\", AIcon.Play, true, Modifier.focusRequester(ContentFocus.req), h) { if(item.kind==Kind.SERIES)onOpen(item) else onPlay(item) }",1)

p=root/"app/src/test/java/com/ipvio/stream/BillboardLogicTest.kt"
test=p.read_text()
test=test.replace('assertEquals(listOf("hero", "resume", "chnow", "newm"), BillboardLogic.homeOrder(order, classic = false))','assertEquals(listOf("hero", "resume", "newm"), BillboardLogic.homeOrder(order, classic = false))')
p.write_text(test)
print("BLOFY_P03A=VOD_ONLY_HOME,BALANCED_HERO,VERIFIED_TITLE_ART,NO_EXTERNAL_VOD_ACTION")

# Phase 03B: use the expanded header for both kinds; ratings/vote counts stay together.
patch("DetailScreen.kt","                        HeroMetaLine(item, meta, dots = false)","                        BlofyDetailHeaderFacts(item,meta,blofyCentralDetail)")
patch("DetailScreen.kt",'''                if (blofyCentralDetail != null)
                    item(key = "blofy_rating_sources") { BlofyRatingSources(blofyCentralDetail) }
''','')
print("BLOFY_P03B=TITLE_ARTWORK,WRAPPED_HEADER_FACTS,INLINE_VOTE_COUNTS")


# Phase 03C: selectively borrow the old app's visual details without replacing layouts.
patch("DetailScreen.kt","HeroButton(if (inList) \"In Meiner Liste\" else \"Meine Liste\", if (inList) AIcon.Check else AIcon.Plus, false, Modifier, bh) { Library.toggleWatch(ctx, item.id) }","BlofyDetailAction(if(Lang.code()==\"ar\")\"قائمتي\" else \"My list\",if(inList)AIcon.Check else AIcon.Plus,inList){Library.toggleWatch(ctx,item.id)}")
patch("DetailScreen.kt","HeroButton(if (fav) \"Favorit\" else \"Zu Favoriten\", if (fav) AIcon.HeartFilled else AIcon.Heart, false, Modifier, bh) { Library.toggleFav(ctx, item.id) }","BlofyDetailAction(if(Lang.code()==\"ar\")\"المفضلة\" else \"Favorite\",if(fav)AIcon.HeartFilled else AIcon.Heart,fav){Library.toggleFav(ctx,item.id)}")
patch("DetailScreen.kt","                                if(TrailerLogic.validKey(meta?.trailerKey)) HeroButton(\n                                    if(Lang.code()==\"ar\")\"المقطع الدعائي\" else \"Trailer\",\n                                    AIcon.Play,false,Modifier,bh){trailerInApp=true}","                                if(TrailerLogic.validKey(meta?.trailerKey)) BlofyDetailAction(\n                                    if(Lang.code()==\"ar\")\"الإعلان\" else \"Trailer\",AIcon.Play){trailerInApp=true}")
patch("DetailScreen.kt","                em?.imdb?.replace(',','.')?.toDoubleOrNull()?.takeIf{it.isFinite()&&it>0&&it<=10}\n                    ?.let{BlofyCinemaRating(\"IMDb\",it,Color(0xFFF5C518),13)}\n                em?.rating?.takeIf{it.isFinite()&&it>0&&it<=10}\n                    ?.let{BlofyCinemaRating(\"TMDB\",it,Color(0xFF65D9C7),13)}","")
patch("DetailScreen.kt","            // Selected: round play button in the middle","            BlofyEpisodeScores(em,Modifier.align(Alignment.TopStart).padding(dpx(6)))\n            // Selected: round play button in the middle")
patch("DetailScreen.kt","Modifier.width(dpx(300)).height(dpx(169)).clip(RoundedCornerShape(DS.RadiusCard))","Modifier.width(dpx(240)).height(dpx(135)).clip(RoundedCornerShape(DS.RadiusCard))")
patch("DetailScreen.kt","fontSize = spx(if (f) 26 else 24), fontWeight = FontWeight.Bold","fontSize = spx(if (f) 22 else 20), fontWeight = FontWeight.Bold")
patch("CastUi.kt","Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold,raw=true)","Text(title+\" · \"+cast.distinctBy{it.id}.size, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold,raw=true)")
print("BLOFY_P03C=COMPACT_DETAIL_ACTIONS,EPISODE_ART_SCORES,CAST_COUNTS")

# Phase 03D: preserve current UI, add separate production/network shelves and readable crew roles.
patch("CastUi.kt","p.role?.let { Text(raw = true, text = it, color = Muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }","p.role?.let { Text(raw = true, text = if(Lang.code()!=\"ar\")it else when(it){\"Director\"->\"مخرج\";\"Creator\",\"Created By\",\"Series Creator\"->\"مبتكر العمل\";\"Writer\",\"Screenplay\",\"Teleplay\"->\"كاتب\";\"Producer\",\"Co-Producer\"->\"منتج\";\"Executive Producer\"->\"منتج تنفيذي\";\"Story\",\"Original Story\",\"Screenstory\"->\"القصة\";\"Novel\"->\"الرواية\";else->it}, color = Muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }")
print("BLOFY_P03D=COMPANY_NETWORK_ARTWORK,SEPARATE_CREATOR_DIRECTOR_ROWS,LOCALIZED_ROLES")

# Phase 03E: collections directly after the movie header, before cast.
patch("DetailScreen.kt","            credits?.let { c ->","            if (BlofyCentralServices.ENABLED && showActions && !embedded && !DemoMode.active && item.kind == Kind.MOVIE && (meta?.checked == true || blofyCentralDetail?.facts?.collectionId != null))\n                item(key = \"blofy_collection\") { BlofyCollectionSection(item,meta,all,onOpenItem,blofyCentralDetail?.facts?.collectionId) }\n            credits?.let { c ->")
print("BLOFY_P03E=COLLECTION_BEFORE_CAST,AVAILABLE_PART_COUNT,CURRENT_PART,PARENTAL_FILTER")


# Phase 03F: separate verified rating-source sorts in both memory and paged database.
patch("BrowseScreen.kt","internal val SORTS = listOf(\"Neu hinzugefügt\", \"Beliebtheit\", \"Rating: beste zuerst\", \"Rating: schwächste zuerst\", \"Jahr: neueste zuerst\", \"Jahr: älteste zuerst\", \"A–Z\", \"Z–A\", \"Playlist\")","internal val SORTS = listOf(\"Neu hinzugefügt\", \"Beliebtheit\", \"Rating: beste zuerst\", \"Rating: schwächste zuerst\", \"Jahr: neueste zuerst\", \"Jahr: älteste zuerst\", \"A–Z\", \"Z–A\", \"Playlist\", \"IMDb\", \"TMDB\")\nprivate fun blofySortLabels():List<String> = when(Lang.code()){\n    \"ar\" -> listOf(\"المضاف حديثًا\",\"الأكثر تصويتًا · TMDB\",\"الأعلى تقييمًا\",\"الأقل تقييمًا\",\"الأحدث إصدارًا\",\"الأقدم إصدارًا\",\"A–Z\",\"Z–A\",\"ترتيب الاشتراك\",\"الأعلى IMDb\",\"الأعلى TMDB\")\n    \"en\" -> listOf(\"Recently added\",\"Most votes · TMDB\",\"Highest rated\",\"Lowest rated\",\"Newest release\",\"Oldest release\",\"A–Z\",\"Z–A\",\"Playlist order\",\"Highest IMDb\",\"Highest TMDB\")\n    else -> SORTS\n}\nprivate fun blofySourceScore(i:Item,sort:Int):Double? {\n    val m=MetaRepo.cached(i)?.takeIf{it.checked&&it.tmdbId>0}?:return null\n    val score=when(sort){\n        9->m.imdbRating?.replace(',','.')?.toDoubleOrNull()\n        10->m.rating\n        else->m.imdbRating?.replace(',','.')?.toDoubleOrNull()?.takeIf{it.isFinite()&&it>0&&it<=10}?:m.rating\n    }\n    return score?.takeIf{it.isFinite()&&it>0&&it<=10}\n}")
patch("BrowseScreen.kt","        val r = m?.score() ?: 0.0","        val r = blofySourceScore(i,k.sort) ?: 0.0")
patch("BrowseScreen.kt","        2 -> f.sortedByCached(true) { MetaRepo.cached(it)?.score() ?: -1.0 }\n        3 -> f.sortedByCached(false) { MetaRepo.cached(it)?.score() ?: 99.0 }","        2,9,10 -> f.sortedByCached(true) { blofySourceScore(it,k.sort) ?: -1.0 }\n        3 -> f.sortedByCached(false) { blofySourceScore(it,k.sort) ?: 99.0 }")
patch("BrowseScreen.kt","        2 -> BrowseDb.Pass(all, { MetaRepo.cached(it)?.score() ?: -1.0 }, true)\n        3 -> BrowseDb.Pass(all, { MetaRepo.cached(it)?.score() ?: 99.0 }, false)","        2,9,10 -> BrowseDb.Pass(all, { blofySourceScore(it,k.sort) ?: -1.0 }, true)\n        3 -> BrowseDb.Pass(all, { blofySourceScore(it,k.sort) ?: 99.0 }, false)")
patch("BrowseScreen.kt","    Locale.Builder().setRegion(code).build().getDisplayCountry(Lang.locale()).ifBlank { code }","    if(code.length==2&&code.all{it.isLetter()})runCatching{Locale.Builder().setRegion(code.uppercase(Locale.ROOT)).build().getDisplayCountry(Lang.locale())}.getOrDefault(code).ifBlank{code} else code")
patch("BrowseScreen.kt","                        DropdownTile(\"Sortierung\", SORTS[state.sort], SORTS, state.sort,","                        val sortLabels=blofySortLabels()\n                        DropdownTile(if(Lang.code()==\"ar\")\"الترتيب\" else \"Sortierung\", sortLabels[state.sort], sortLabels, state.sort,")
print("BLOFY_P03F=IMDB_TMDB_SORTS,MIN_RATING_SOURCE_MATCH,LOCALIZED_SORT_LABELS")

# X-Ray remote keys and exact episode identity, including a normal ungrouped season.
patch("DetailScreen.kt","        val g = group ?: return null\n        if (g.tmdbSeason < 0) return null\n        val n = EpisodeLogic.tmdbNum(g, ep.num)","        val g=group\n        if(g!=null&&g.tmdbSeason<0)return null\n        if(g==null&&ep.season!=metaSeason)return null\n        val n=if(g==null)ep.num else EpisodeLogic.tmdbNum(g,ep.num)")
patch("PlayerScreen.kt","k == Key.MediaPause -> { player.pause(); true }","k == Key.MediaPause -> { player.pause(); if(!cur.live&&cur.archive==null&&BlofyUiAudio.autoXray)blofyXrayOpen=true; true }")
patch("PlayerScreen.kt","k == Key.MediaPlay -> { player.play(); true }","k == Key.MediaPlay -> { blofyXrayOpen=false; player.play(); true }")

# Episode artwork fallback and per-episode engine alternative isolation.
patch("DetailScreen.kt","private fun EpisodeRow(ep: Episode, em: EpMeta?, v: Variant, prog: ResumeLogic.EpPos?, modifier: Modifier, onFocus: () -> Unit, onToggleSeen: () -> Unit, dlState: Int? = null, onMenu: (() -> Unit)? = null, onClick: () -> Unit) {","private fun EpisodeRow(ep: Episode, em: EpMeta?, v: Variant, prog: ResumeLogic.EpPos?, modifier: Modifier, onFocus: () -> Unit, onToggleSeen: () -> Unit, dlState: Int? = null, onMenu: (() -> Unit)? = null, fallbackArt:String?=null, onClick: () -> Unit) {")
patch("DetailScreen.kt","                                    , dlState = DownloadStore.progress[DownloadLogic.keyFor(episodeDownloadItem(item, ep))],","                                    , fallbackArt=blofySeason?.poster?:meta?.backdrop?:meta?.poster, dlState = DownloadStore.progress[DownloadLogic.keyFor(episodeDownloadItem(item, ep))],")
patch("DetailScreen.kt","            if (em?.still != null) AsyncImage(em.still, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)\n            else Text(\"E${ep.num}\", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)","            BlofyEpisodeArt(em?.still,fallbackArt,ep.num,em?.blofyMazeStill)")
patch("PlayerScreen.kt","    LaunchedEffect(cur.itemId) {\n        triedUrls.clear()\n        applyTrackPrefs()\n    }","    LaunchedEffect(cur.itemId,cur.season,cur.episode) {\n        triedUrls.clear()\n        applyTrackPrefs()\n    }")
patch("PlayerScreen.kt","        cur = PlayReq(si.title + \" S\" + ep.season + \"E\" + ep.num, v.url, si.id, false, 0L, cur.tmdbId, ep.season, ep.num)","        triedUrls.clear()\n        cur = PlayReq(si.title + \" S\" + ep.season + \"E\" + ep.num, v.url, si.id, false, 0L, cur.tmdbId, ep.season, ep.num,alts=ep.variants.distinctBy{it.url})")

# Phase 03G: unified BLOFY Cinema tokens, preserve user scale choices and low-memory motion policy.
patch("Ui.kt","val RadiusCard = 6.dp","val RadiusCard = 12.dp")
patch("Ui.kt","val RadiusField = 12.dp","val RadiusField = 16.dp")
patch("Ui.kt","val RadiusPanel = 22.dp","val RadiusPanel = 24.dp")
patch("Ui.kt","val RadiusBadge = 6.dp","val RadiusBadge = 8.dp")
patch("Ui.kt","val PictureFocusBorder = 4.dp","val PictureFocusBorder = 3.dp")
patch("Ui.kt","val FocusFill = Color.White","val FocusFill = Color(0xFFE9D8FF)")
patch("Ui.kt","val FocusInk = Color(0xFF0B0F19)","val FocusInk = Color(0xFF1A1029)")
patch("Ui.kt","val ProgressHeight = 3.dp","val ProgressHeight = 4.dp")
patch("Ui.kt","val TextMid = Color(0xFFD3D7E2)","val TextMid = Color(0xFFE0D9EB)")
patch("Ui.kt","val TextLow = Color(0xFFA0A6B8)","val TextLow = Color(0xFFB7AFC5)")
patch("Ui.kt","val Muted = Color(0xFFA0A6B8)","val Muted = Color(0xFFB7AFC5)")
patch("Ui.kt","val TileMovies = TileTone(Color(0xFF1E3A8A), Color(0xFF0F1B45), Color(0xFF60A5FA))","val TileMovies = TileTone(Color(0xFF442477), Color(0xFF1E1233), Color(0xFFD5B5FF))")
patch("Ui.kt","val TileSeries = TileTone(Color(0xFF4C1D95), Color(0xFF22104A), Color(0xFFC084FC))","val TileSeries = TileTone(Color(0xFF38245D), Color(0xFF191025), Color(0xFFE1C8FF))")
patch("Look.kt","BgPreset(\"IPVIO Navy\", BRAND_NAVY, 0x151B2A, 0x1F2739)","BgPreset(\"BLOFY Cinema\", 0x08070D, 0x14111E, 0x1E192B)")
patch("Look.kt","ReadyDesign(\"Nachteule\", 0, 0)","ReadyDesign(\"BLOFY Cinema\", 0, DEFAULT_BG)")
patch("ThemeMath.kt","const val FOCUS_SCALE_MAX = 1.04f","const val FOCUS_SCALE_MAX = 1.06f")
patch("ThemeMath.kt","const val FOCUS_MS = 160","const val FOCUS_MS = 180")
patch("HomeParts.kt","focusScale(1.04f) else 1f, focusTween(), label = \"ptile\"","focusScale(1.06f) else 1f, focusTween(), label = \"ptile\"")
patch("HomeParts.kt","focusScale(1.04f) else 1f, focusTween(), label = \"land\"","focusScale(1.06f) else 1f, focusTween(), label = \"land\"")
print("BLOFY_P03G=UNIFIED_CINEMA_TOKENS,SOFT_CORNERS,LAVENDER_FOCUS,BOUNDED_MOTION")

# Update the pure design regression expectations for the new bounded motion policy.
p=root/"app/src/test/java/com/ipvio/stream/CoreLogicTest.kt"
t=p.read_text()
assert t.count("assertEquals(1.016f, ThemeMath.focusScale(1.08f, 1), 0.0001f)")==1
t=t.replace("assertEquals(1.016f, ThemeMath.focusScale(1.08f, 1), 0.0001f)","assertEquals(1.024f, ThemeMath.focusScale(1.08f, 1), 0.0001f)")
assert t.count("assertEquals(1.04f, ThemeMath.focusScale(1.08f, 2), 0f)")==1
t=t.replace("assertEquals(1.04f, ThemeMath.focusScale(1.08f, 2), 0f)","assertEquals(1.06f, ThemeMath.focusScale(1.08f, 2), 0f)")
assert t.count("assertEquals(1.04f, ThemeMath.focusScale(1.18f, 2), 0f)")==1
t=t.replace("assertEquals(1.04f, ThemeMath.focusScale(1.18f, 2), 0f)","assertEquals(1.06f, ThemeMath.focusScale(1.18f, 2), 0f)")
assert t.count("assertEquals(160, ThemeMath.FOCUS_MS)")==1
t=t.replace("assertEquals(160, ThemeMath.FOCUS_MS)","assertEquals(180, ThemeMath.FOCUS_MS)")
p.write_text(t)

# Phase 03H: shared primary controls, player buttons, settings and filter focus.
patch("Ui.kt","if (focused) ButtonColors(DS.FocusFill, DS.FocusInk, DS.FocusFill) else ButtonColors(DS.Overlay3, Color.White, DS.GlassLine)","if (focused) ButtonColors(DS.FocusFill, DS.FocusInk, DS.FocusFill) else if(primary) ButtonColors(Accent1,OnAccent,Accent2.copy(alpha=.65f)) else ButtonColors(DS.Overlay2,Color.White,DS.GlassLine)",1)
patch("Ui.kt",".border(DS.Line, if (f) Color.White else DS.GlassLine, shape)",".border(if(f) DS.Border else DS.Line, if (f) DS.FocusFill else DS.GlassLine, shape)",1)
patch("Ui.kt","val RowFocus: Color get() = lerp(Look.surf, Color.White, 0.08f)","val RowFocus: Color get() = lerp(Look.surf, Accent2, 0.16f)",1)
patch("PlayerControls.kt","animationSpec = tween(140), label = \"pbtn\"","animationSpec = focusTween(), label = \"pbtn\"",1)
patch("PlayerControls.kt",".background(if (f) Color.White else PT.BtnBg)",".background(if (f) DS.FocusFill else PT.BtnBg)\n            .border(DS.Line,if(f)DS.FocusFill else DS.GlassLine,CircleShape)",1)
patch("PlayerControls.kt","else if (f) PT.Ink else Color.White","else if (f) DS.FocusInk else Color.White",1)
patch("PlayerControls.kt","animationSpec = tween(120), label = \"skip\"","animationSpec = focusTween(), label = \"skip\"",1)
patch("SettingsHub.kt","AppIcon(cat.icon, if (f) DS.FocusInk else if (danger) DS.Error else Accent1, size = dpx(28))","AppIcon(cat.icon, if (f) DS.FocusInk else if (danger) DS.Error else Accent2, size = dpx(28))",1)
patch("SettingsHub.kt","Text(if (checked) \"An\" else \"Aus\", color = if (f) DS.FocusInk else if (checked) Accent2 else Muted, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(30.dp))","Text(if(Lang.code()==\"ar\") {if(checked)\"مفعّل\" else \"متوقف\"} else if(checked)\"An\" else \"Aus\", color = if (f) DS.FocusInk else if (checked) Accent2 else Muted, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.widthIn(min=42.dp))",1)
patch("Dropdown.kt","focusScale(1.06f) else 1f, label = \"fp\"","focusScale(1.06f) else 1f, focusTween(), label = \"fp\"",1)
patch("Dropdown.kt","focusScale(1.05f) else 1f, label = \"ft\"","focusScale(1.05f) else 1f, focusTween(), label = \"ft\"",1)
patch("Dropdown.kt","else if (active) Color.White.copy(alpha = 0.7f)","else if (active) Accent2.copy(alpha = 0.85f)",2)
print("BLOFY_P03H=PRIMARY_ACTIONS,PLAYER_CONTROLS,SETTINGS,ACTIVE_FILTERS")

# Phase 03J: adaptive panels, artwork lighting, stable card slots, physical RTL focus.
patch("HomeScreen.kt","if(backdrop!=null)ArtImage(backdrop,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop,alignment=Alignment.Center)","if(backdrop!=null)BlofyCinemaBackdrop(backdrop,Modifier.fillMaxSize(),Alignment.Center)")
patch("HomeScreen.kt","Crossfade(item, animationSpec = tween(1100), label = \"heroBg\")","Crossfade(item, animationSpec = tween(if(Look.motion==0)0 else 380), label = \"heroBg\")")
patch("HomeScreen.kt","Crossfade(item, animationSpec = tween(500), label = \"heroText\")","Crossfade(item, animationSpec = tween(if(Look.motion==0)0 else 220), label = \"heroText\")")
patch("DetailScreen.kt","meta?.backdrop?.let { AsyncImage(it, null, Modifier.fillMaxSize().graphicsLayer { alpha = if (TrailerHole.rect != null && !embedded) 0f else 1f }, contentScale = ContentScale.Crop, alignment = Alignment.Center) }","meta?.backdrop?.let { BlofyCinemaBackdrop(it,Modifier.fillMaxSize().graphicsLayer{alpha=if(trailerVisible)0f else 1f},Alignment.Center) }")
patch("DetailScreen.kt","    val group = groups.getOrNull(gi)","    val group = groups.getOrNull(gi)\n    val episodeRtl=androidx.compose.ui.platform.LocalLayoutDirection.current==androidx.compose.ui.unit.LayoutDirection.Rtl\n    val episodeBackKey=if(episodeRtl)Key.DirectionRight else Key.DirectionLeft\n    val episodeNextKey=if(episodeRtl)Key.DirectionLeft else Key.DirectionRight")
patch("DetailScreen.kt","Key.DirectionLeft -> { if (ev.nativeKeyEvent.repeatCount == 0) { if (groups.size > 1 && gi > 0) switchGroup(-1) else focusActiveSeason() }; true }","episodeBackKey -> { if (ev.nativeKeyEvent.repeatCount == 0) { if (groups.size > 1 && gi > 0) switchGroup(-1) else focusActiveSeason() }; true }")
patch("DetailScreen.kt","Key.DirectionRight -> { if (ev.nativeKeyEvent.repeatCount == 0) switchGroup(1); true }","episodeNextKey -> { if (ev.nativeKeyEvent.repeatCount == 0) switchGroup(1); true }")
patch("DetailScreen.kt","private fun SeasonEntry(season: Int, selected: Boolean, count: Int, seen: Int, modifier: Modifier, onRight: () -> Unit) {","private fun SeasonEntry(season: Int, selected: Boolean, count: Int, seen: Int, modifier: Modifier, onRight: () -> Unit) {\n    val nextKey=if(androidx.compose.ui.platform.LocalLayoutDirection.current==androidx.compose.ui.unit.LayoutDirection.Rtl)Key.DirectionLeft else Key.DirectionRight")
patch("DetailScreen.kt","ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionRight) { if (ev.nativeKeyEvent.repeatCount == 0) onRight(); true }","ev.type == KeyEventType.KeyDown && ev.key == nextKey) { if (ev.nativeKeyEvent.repeatCount == 0) onRight(); true }")
patch("PlayerTheme.kt","val PanelBg = Color(0xF2111320)","val PanelBg get() = Tok.GlassStrong")
patch("PlayerTheme.kt","val PanelBorder = DS.Overlay1","val PanelBorder get() = Accent2.copy(alpha=.25f)")
patch("PlayerTheme.kt","val PanelRadius = 24.dp","val PanelRadius = DS.RadiusPanel")
patch("PlayerTheme.kt","val T2 = Color(0xFFB8BDCC)","val T2 = Tok.TextMid")
patch("PlayerControls.kt",".width(width).heightIn(max = maxH)",".width(width.coerceAtMost((LocalConfiguration.current.screenWidthDp.dp-PT.MarginY*2).coerceAtLeast(160.dp))).heightIn(max = maxH)")
patch("PlayerControls.kt",".background(if (f) Color.White else if (tinted) DS.Overlay1 else Color.Transparent)",".background(if (f) DS.FocusFill else if (selected) Accent1.copy(alpha=.18f) else if (tinted) DS.Overlay1 else Color.Transparent)")
patch("PlayerControls.kt","    PPanelFrame(\n        width, title, hint,","    val rtl=androidx.compose.ui.platform.LocalLayoutDirection.current==androidx.compose.ui.unit.LayoutDirection.Rtl\n    val backKey=if(rtl)Key.DirectionRight else Key.DirectionLeft\n    val nextKey=if(rtl)Key.DirectionLeft else Key.DirectionRight\n    PPanelFrame(\n        width, title, hint,")
patch("PlayerControls.kt","e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) { if (leftBack) onClose(); true }","e.type == KeyEventType.KeyDown && e.key == backKey) { if (leftBack) onClose(); true }")
patch("PlayerControls.kt",".onKeyEvent { e -> e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight },",".onKeyEvent { e -> e.type == KeyEventType.KeyDown && e.key == nextKey },")
patch("PlayerControls.kt","    val shape = RoundedCornerShape(DS.RadiusS)\n    Row(\n        modifier.fillMaxWidth().height(PT.RowHeight)","    val shape = RoundedCornerShape(DS.RadiusS)\n    val nextKey=if(androidx.compose.ui.platform.LocalLayoutDirection.current==androidx.compose.ui.unit.LayoutDirection.Rtl)Key.DirectionLeft else Key.DirectionRight\n    Row(\n        modifier.fillMaxWidth().height(PT.RowHeight)")
patch("PlayerControls.kt","e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) { onClick(); true }","e.type == KeyEventType.KeyDown && e.key == nextKey) { onClick(); true }")
patch("HomeParts.kt","val wide = General.previewStyle == 1","val wide = General.previewStyle == 1 && overlay != 0")
patch("HomeParts.kt","val canOpen = expand && !DevicePerf.reduceVisuals","val canOpen = expand && !DevicePerf.reduceVisuals && Look.motion>0")
patch("AddPlaylistScreen.kt","            Row(horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.CenterVertically) {\n                QrImage(address, 440.dp)\n                Column(Modifier.width(420.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {\n                    Text(\"Mit der Handy-Kamera scannen\", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)\n                    Text(body, color = Muted, fontSize = 18.sp, lineHeight = 26.sp)\n                    if (extra != null) Text(extra, color = Muted, fontSize = 16.sp)\n                    Text(\"Oder Adresse im Browser eintippen:\", color = Muted, fontSize = 16.sp)\n                    Text(address, color = Accent2, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, raw = true)\n                    Text(\"Code: $code\", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, raw = true)\n                    Text(\"Zurück oder OK schließt das Bild.\", color = Muted, fontSize = 15.sp)\n                }\n            }","            BoxWithConstraints(Modifier.fillMaxSize().padding(20.dp),contentAlignment=Alignment.Center) {\n                val wide=maxWidth>=760.dp\n                val qrSize=(minOf(maxWidth*(if(wide).47f else .78f),maxHeight*(if(wide).9f else .48f))).coerceIn(100.dp,380.dp)\n                val details:@Composable ()->Unit={\n                    Column(Modifier.widthIn(max=420.dp).fillMaxWidth().clip(RoundedCornerShape(DS.RadiusPanel)).background(Surf).padding(18.dp),\n                        verticalArrangement=Arrangement.spacedBy(10.dp)) {\n                        Text(entryText(\"امسح رمز الدخول\",\"Scan to connect\"),color=Tok.TextHi,fontSize=DS.TextSection,fontWeight=FontWeight.Bold,raw=true)\n                        Text(body,color=Muted,fontSize=16.sp,lineHeight=22.sp)\n                        if(extra!=null)Text(extra,color=Muted,fontSize=15.sp)\n                        Text(entryText(\"أو أدخل العنوان في المتصفح\",\"Or enter the address in your browser\"),color=Muted,fontSize=15.sp,raw=true)\n                        CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr){\n                            Text(address,color=Accent2,fontSize=18.sp,fontWeight=FontWeight.Bold,raw=true)\n                            Text(\"Code: $code\",color=Color.White,fontSize=20.sp,fontWeight=FontWeight.Bold,raw=true)\n                        }\n                        Text(entryText(\"رجوع للإغلاق\",\"Back to close\"),color=Muted,fontSize=14.sp,raw=true)\n                    }\n                }\n                if(wide)Row(horizontalArrangement=Arrangement.spacedBy(20.dp),verticalAlignment=Alignment.CenterVertically){\n                    QrImage(address,qrSize)\n                    Box(Modifier.widthIn(max=420.dp).weight(1f)){details()}\n                }else Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally,\n                    verticalArrangement=Arrangement.spacedBy(14.dp)){\n                    QrImage(address,qrSize)\n                    details()\n                }\n            }")
print("BLOFY_P03J=ARTWORK_AMBIENT,RTL_PANELS,STABLE_CARD_SLOTS,RESPONSIVE_CONTROLS")

patch("HomeParts.kt","if (rowF && !f) 0.5f else 1f","if (rowF && !f) .78f else 1f",3)

# Phase 03L: independent TVmaze episode data; central gateway remains the only API origin.
patch("Meta.kt","    val rating: Double?, val imdb: String?, val runtime: Int?, val air: String?\n)","    val rating: Double?, val imdb: String?, val runtime: Int?, val air: String?,\n    val blofyMazeRating:Double?=null,val blofyMazeSource:String?=null,val blofyMazeStill:String?=null\n)")

# Attribution only in source credits, never a competing playback button.
patch("DetailScreen.kt","            credits?.let { c ->","            mazeSeason?.let{maze->\n                item(key=\"blofy_tvmaze_attribution\"){\n                    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){\n                        Text(if(Lang.code()==\"ar\")\"بيانات إضافية للمسلسل · TVmaze\" else \"Supplemental series data · TVmaze\",\n                            color=Tok.TextMid,fontSize=DS.TextHint,raw=true)\n                        maze.status?.let{Text((if(Lang.code()==\"ar\")\"الحالة: \" else \"Status: \")+it,color=Muted,fontSize=DS.TextHint,raw=true)}\n                        maze.language?.let{Text((if(Lang.code()==\"ar\")\"اللغة: \" else \"Language: \")+it,color=Muted,fontSize=DS.TextHint,raw=true)}\n                        maze.network?.let{Text((if(Lang.code()==\"ar\")\"شبكة العرض: \" else \"Network: \")+it,color=Muted,fontSize=DS.TextHint,raw=true)}\n                        FocusButton(\"TVmaze · CC BY-SA 4.0\",compact=true){\n                            runCatching{ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(maze.sourceUrl)))}\n                        }\n                    }\n                }\n            }\n            credits?.let { c ->")

# Stability pass: safe transient memory eviction, idempotent crash capture, recoverable home indexing.
patch("Mem.kt","        runCatching { MetaRepo.trim() }","        runCatching { MetaRepo.trim() }\n        runCatching { BlofyCentralServices.trimTransientArtwork() }")
patch("Mem.kt","    private const val PREFS = \"ipvio_crash\"\n\n    fun install(ctx: Context) {","    private const val PREFS = \"ipvio_crash\"\n    private var installed=false\n\n    @Synchronized fun install(ctx: Context) {\n        if(installed)return\n        installed=true")
patch("HomeScreen.kt","    LaunchedEffect(all.isNotEmpty()) { if (all.isNotEmpty()) { trend = Trending.titles(); HomeVer.trend = trend } }","    LaunchedEffect(all.isNotEmpty()) { if(all.isNotEmpty()){\n        try{val fresh=Trending.titles();trend=fresh;HomeVer.trend=fresh}\n        catch(e:kotlinx.coroutines.CancellationException){throw e}\n        catch(_:Exception){Diag.note(\"BLOFY trending unavailable; retaining previous data\")}\n    }}")
patch("HomeScreen.kt","        value = HomeCache.get(all, order, wantIpvio, verP, trend, noAdult)\n            ?: withContext(Dispatchers.Default) { keepLiveLists(buildHome(all, wantIpvio, trend, noAdult, PlaylistStore.dbVodTotal), HomeCache.last()) }.also { HomeCache.put(all, order, wantIpvio, verP, trend, noAdult, it) }","        val existing=HomeCache.get(all,order,wantIpvio,verP,trend,noAdult)\n        if(existing!=null){value=existing;return@produceState}\n        repeat(2){attempt->\n            try{\n                val next=withContext(Dispatchers.Default){keepLiveLists(buildHome(all,wantIpvio,trend,noAdult,PlaylistStore.dbVodTotal),HomeCache.last())}\n                HomeCache.put(all,order,wantIpvio,verP,trend,noAdult,next)\n                value=next;return@produceState\n            }catch(e:kotlinx.coroutines.CancellationException){throw e}\n            catch(_:Exception){Diag.note(\"BLOFY home index failed; retrying without deleting library\");if(attempt==0)delay(1500)}\n        }")
patch("HomeScreen.kt","        if (live.isEmpty()) return@LaunchedEffect\n        delay(2500)","        if (live.isEmpty()) return@LaunchedEffect\n        delay(2500)\n        if(DevicePerf.reduceVisuals||Mem.heapTight(.70)||PlaylistStore.loading||AppNav.playing)return@LaunchedEffect")
patch("BrowseScreen.kt","SORTS[state.sort]) { state.sort = req.sort }","blofySortLabels().getOrElse(state.sort){blofySortLabels().first()}) { state.sort = defaultSort(req.sort) }")
patch("BrowseScreen.kt","sortLabels[state.sort], sortLabels, state.sort,","sortLabels.getOrElse(state.sort){sortLabels.first()}, sortLabels, state.sort.coerceIn(sortLabels.indices),")

# Diagnose system-recorded process exits on supported Android versions.
patch("MainActivity.kt","        CrashLog.install(this)","        CrashLog.install(this)\n        // Android records process deaths even when the Java crash handler cannot run.\n        // Read only reason codes, never traces, descriptions, URLs or account data.\n        if(android.os.Build.VERSION.SDK_INT>=30){\n            val app=applicationContext\n            Thread({\n                runCatching{\n                    val am=app.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager\n                    val last=am.getHistoricalProcessExitReasons(app.packageName,0,8)\n                        .firstOrNull{it.processName==app.packageName}\n                    if(last!=null){\n                        val reason=when(last.reason){\n                            android.app.ApplicationExitInfo.REASON_ANR->\"ANR\"\n                            android.app.ApplicationExitInfo.REASON_LOW_MEMORY->\"LOW_MEMORY\"\n                            android.app.ApplicationExitInfo.REASON_CRASH->\"JAVA_CRASH\"\n                            android.app.ApplicationExitInfo.REASON_CRASH_NATIVE->\"NATIVE_CRASH\"\n                            else->null\n                        }\n                        if(reason!=null){\n                            val sp=app.getSharedPreferences(\"ipvio_crash\",android.content.Context.MODE_PRIVATE)\n                            if(last.timestamp>sp.getLong(\"exit_at\",0L)){\n                                sp.edit().putLong(\"exit_at\",last.timestamp).apply()\n                                Diag.note(\"BLOFY previous process exit: \"+reason)\n                            }\n                        }\n                    }\n                }\n            },\"blofy-exit-reason\").apply{isDaemon=true}.start()\n        }")

# Temporary memory pressure protection: never delete subscriptions or downgrade playback quality.
patch("Mem.kt","    /** On memory shortage: empty everything that can be reloaded. */","    // Temporary protection for automatic video previews only; playback and library remain available.\n    var previewPressure by androidx.compose.runtime.mutableStateOf(false)\n        private set\n    private val pressureHandler by lazy{android.os.Handler(android.os.Looper.getMainLooper())}\n    private val releasePressure=object:Runnable{override fun run(){\n        if(heapTight(.70))pressureHandler.postDelayed(this,30_000L) else previewPressure=false\n    }}\n    fun protectPreviews(){\n        previewPressure=true\n        pressureHandler.removeCallbacks(releasePressure)\n        pressureHandler.postDelayed(releasePressure,30_000L)\n    }\n    /** On memory shortage: empty everything that can be reloaded. */")
patch("MainActivity.kt","        if (level >= low) Mem.trim(this)","        if(level in low..15 || level>=80 || Mem.heapTight(.80)){\n            Mem.protectPreviews()\n            Mem.trim(this)\n        }else if(level>=20) Mem.trim(this)")
patch("MainActivity.kt","        super.onLowMemory()\n        Mem.trim(this)","        super.onLowMemory()\n        Mem.protectPreviews()\n        Mem.trim(this)")
patch("TrailerPreview.kt","val run = active && resumed && windowFocused && !PlaylistStore.loading && !AppNav.playing","val run = active && resumed && windowFocused && !PlaylistStore.loading && !AppNav.playing && !Mem.previewPressure && !Mem.heapTight(.78)")

# Closeout: unlimited category navigation, lazy DB index and bounded row state.
patch("HomeScreen.kt","    val seriesG = remember(data.seriesG, data.seriesP, catVer, ignVer) { orderedGroups(data.seriesG, data.seriesP, CatOrder.SERIES, Kind.SERIES) }","    val seriesG = remember(data.seriesG, data.seriesP, catVer, ignVer) { orderedGroups(data.seriesG, data.seriesP, CatOrder.SERIES, Kind.SERIES) }\n    // Dedicated movie/series tabs must not stop at the in-memory catalog window.\n    // Load only the category index, never all titles or posters in the background.\n    val shelfDbKey=PlaylistStore.dbKey\n    val shelfAccount=PlaylistStore.shownUrl\n    val shelfKind=if(tab==1)Kind.MOVIE else Kind.SERIES\n    val shelfGenres=wantIpvio&&data.genresOk\n    var shelfDbGroups by remember(shelfDbKey,shelfAccount,tab,data,areaK,catVer,ignVer,noAdult,PrivateCats.version,shelfGenres){\n        mutableStateOf<Map<String,List<Item>>?>(null)\n    }\n    LaunchedEffect(shelfDbKey,shelfAccount,tab,data,areaK,catVer,ignVer,noAdult,PrivateCats.version,shelfGenres){\n        if(tab !in 1..2||shelfDbKey==null||shelfGenres)return@LaunchedEffect\n        try{\n            val window=if(tab==1)data.movieP else data.seriesP\n            val indexed=withContext(BgWork.io){\n                dbProvider(ctx,shelfKind,window)?.first?.filterKeys{g->\n                    !PrivateCats.isPrivate(shelfKind,g)&&\n                        (!(noAdult||PrivateCats.parental)||!ParentalLogic.isAdult(g,\"\"))\n                }?.mapValues{(_,list)->PrivateCats.filter(list).filterNot{noAdult&&ParentalLogic.isAdult(it.group,it.title)}}\n            }\n            if(PlaylistStore.dbKey==shelfDbKey&&PlaylistStore.shownUrl==shelfAccount)shelfDbGroups=indexed\n        }catch(e:kotlinx.coroutines.CancellationException){throw e}\n        catch(_:Exception){Diag.note(\"BLOFY category index temporarily unavailable\")}\n    }\n    val shelfRows=remember(tab,movieG,seriesG,shelfDbGroups,shelfGenres){\n        (if(shelfGenres)null else shelfDbGroups ?: null)?.entries?.toList()\n            ?:(if(tab==1)movieG else seriesG).entries.toList()\n    }")
patch("HomeScreen.kt","                            groups.entries.take(12).forEach { (g, l) -> item(key = \"G$tab$g\") { ItemsRow(g, l, cardW, onOpen) { onBrowse(BrowseReq(g, l, SORT_NEW)) } } }\n                            if (groups.size > 12) item { EmptyHint(\"Weitere Kategorien findest du unter „Kategorien“ oben.\") }","                            // One lazy item per category, no arbitrary 12-category limit.\n                            items(count=shelfRows.size,key={index->\"G$tab:\"+shelfRows[index].key}){index->\n                                val (g,l)=shelfRows[index]\n                                val db=if(!shelfGenres&&shelfDbKey!=null)BrowseDbReq(kind,g) else null\n                                val visible=remember(l){l.filterNot{CatPlaceholder.isPlaceholder(it)}}\n                                val openCategory={\n                                    onBrowse(BrowseReq(g,visible,SORT_NEW,category=if(shelfGenres)null else g,db=db))\n                                }\n                                if(visible.isNotEmpty()){\n                                    ItemsRow(g,visible,cardW,onOpen,onAll=openCategory)\n                                }else if(db!=null){\n                                    Column(Modifier.fillMaxWidth().padding(horizontal=RowPadX,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){\n                                        Text(g,color=Tok.TextHi,fontSize=DS.TextSection,raw=true,maxLines=2)\n                                        FocusButton(if(Lang.code()==\"ar\")\"عرض الفئة\" else \"Open category\",onClick=openCategory)\n                                    }\n                                }\n                            }")
patch("Nav.kt","    private val m = HashMap<String, LazyListState>()\n    fun get(k: String): LazyListState = m.getOrPut(k) { LazyListState() }","    // Keep recent horizontal scroll positions without retaining every visited shelf forever.\n    private val m = object:LinkedHashMap<String,LazyListState>(32,.75f,true){\n        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,LazyListState>?)=size>160\n    }\n    fun get(k: String): LazyListState = m.getOrPut(k) { LazyListState() }")
patch("HomeParts.kt","    CenterFollow(state, cur)\n    val shownList = remember(list) { list.take(60) }","    val shownList = remember(list) { list.take(60) }")
patch("HomeParts.kt","        var rowFocused by remember { mutableStateOf(false) }\n        Box(Modifier.onFocusChanged { rowFocused = it.hasFocus }) {","        var rowFocused by remember { mutableStateOf(false) }\n        CenterFollow(state,if(rowFocused)cur else -1)\n        Box(Modifier.onFocusChanged { rowFocused = it.hasFocus }) {")

# Closeout: preserve cinema-only home in both layouts and stable technical numbers
# under all device locales. Keep the assertions, update only intentional UX changes.
def closeout_patch(path,old,new):
    s=path.read_text(encoding="utf-8")
    assert s.count(old)==1,(str(path),old,s.count(old))
    path.write_text(s.replace(old,new),encoding="utf-8")
tests=root/"app/src/test/java/com/ipvio/stream"
closeout_patch(tests/"BillboardLogicTest.kt",'assertTrue(BillboardLogic.liveInPreview(false))','assertFalse(BillboardLogic.liveInPreview(false))')
closeout_patch(tests/"BillboardLogicTest.kt",'assertEquals(order, BillboardLogic.homeOrder(order, classic = true))','assertEquals(listOf("hero", "resume", "newm"), BillboardLogic.homeOrder(order, classic = true))')
closeout_patch(tests/"BillboardLogicTest.kt",'assertEquals(listOf("hero", "chnow"), BillboardLogic.homeOrder(listOf("hero", "chnow", "tiles"), false))','assertEquals(listOf("hero"), BillboardLogic.homeOrder(listOf("hero", "chnow", "tiles"), false))\n        assertEquals(listOf("hero", "newm"), BillboardLogic.homeOrder(listOf("hero", "favch", "histlive", "clock", "newm"), true))')
closeout_patch(tests/"CoreLogicTest.kt",'assertEquals(0x0B0F19, Look.BGS[0].bg)','assertEquals(0x08070D, Look.BGS[0].bg)')
closeout_patch(src/"RemoteLogic.kt",'String.format("%d:%02d:%02d", h, m, r) else String.format("%d:%02d", m, r)','String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, r) else String.format(java.util.Locale.ROOT, "%d:%02d", m, r)')
closeout_patch(src/"Round17Logic.kt",'"%.1f Mbit/s".format(bps / 1_000_000.0)','"%.1f Mbit/s".format(java.util.Locale.ROOT, bps / 1_000_000.0)')
closeout_patch(src/"Round17Logic.kt",'"%.3f".format(f)','"%.3f".format(java.util.Locale.ROOT, f)')
closeout_patch(src/"Round17Logic.kt",'"%.1f s".format(ms.coerceAtLeast(0L) / 1000.0)','"%.1f s".format(java.util.Locale.ROOT, ms.coerceAtLeast(0L) / 1000.0)')
closeout_patch(src/"SubSearchLogic.kt",'"%d.%dk".format(n / 1000, n % 1000 / 100)','"%d.%dk".format(java.util.Locale.ROOT, n / 1000, n % 1000 / 100)')
closeout_patch(src/"SubSearchLogic.kt",'"%d.%dM".format(n / 1_000_000, n % 1_000_000 / 100_000)','"%d.%dM".format(java.util.Locale.ROOT, n / 1_000_000, n % 1_000_000 / 100_000)')
print("BLOFY_CLOSEOUT=HOME_RULES_PALETTE_LOCALE")


# Field P0: the LazyColumn disposes the platforms row on navigation/scroll.
# Keep a small, account-scoped index outside the composition. In DB mode
# the catalog marker (not Classifier.version or the VOD window identity)
# invalidates the index. No metadata fetch or full catalog scan on return.
patch("PlaylistStore.kt","    @Volatile var dbVodTotal: Int? = null\n        private set","    @Volatile var dbVodTotal: Int? = null\n        private set\n    internal var studioDbStamp by mutableStateOf(0L)\n        private set")
patch("PlaylistStore.kt","        dbVodTotal = if (dbKey == null) null else typeCounts(c, u)?.let { it.movies + it.series }","        studioDbStamp=if(dbKey==null)0L else dbMarker(c,u)\n        dbVodTotal = if (dbKey == null) null else typeCounts(c, u)?.let { it.movies + it.series }")
patch("BlofyPremium.kt",'''    /** Discover from category names, not every title. DB shelves page titles''','''    data class Scope(val profile:Int,val account:String?,val db:Int?,val stamp:Long,
        val memory:Any?,val hidden:Set<String>,val noAdult:Boolean,val parental:Int,
        val privacy:Int,val ignored:Int,val order:Int,val broken:Int)
    fun scopeFor(all:List<Item>,noAdult:Boolean):Scope{
        val db=PlaylistStore.dbKey
        return Scope(Profiles.active,PlaylistStore.shownUrl,db,
            if(db==null)0L else PlaylistStore.studioDbStamp,
            if(db==null)BlofyStudioListKey(all)else null,
            PlaylistStore.hiddenNow.toSet(),noAdult||Parental.hideAdult,Parental.version,
            PrivateCats.version,IgnoredGroups.version,CatOrder.version,
            if(DeadLinks.hide)DeadLinks.version+1 else 0)
    }
    private var cache:Pair<Scope,List<Hub>>?=null
    @Synchronized fun cached(scope:Scope):List<Hub>?{
        val hit=cache
        if(hit?.first==scope)return hit.second
        cache=null
        return null
    }
    @Synchronized private fun store(scope:Scope,hubs:List<Hub>){
        // DB entries contain category metadata only. A memory-mode index
        // may hold title references: bound retention and never cache two accounts.
        if(scope.db!=null||hubs.sumOf{it.entries}<=50000L)cache=scope to hubs
    }
    suspend fun load(ctx:Context,all:List<Item>,scope:Scope,force:Boolean=false):List<Hub>{
        if(!force)cached(scope)?.let{return it}
        val hubs=discover(ctx,all,scope.noAdult)
        currentCoroutineContext().ensureActive()
        if(scopeFor(all,scope.noAdult)!=scope)throw kotlinx.coroutines.CancellationException("Obsolete platform index")
        store(scope,hubs)
        return hubs
    }

    /** Discover from category names, not every title. DB shelves page titles''')
patch("BlofyPremium.kt",'''                for((category,count) in DbCats.shown(ctx,catalog,kind)){
                    job.ensureActive()
                    val name=category.name
                    if(PrivateCats.isPrivate(kind,name)||(noAdult&&ParentalLogic.isAdult(name,"")))continue
                    if(studiosFor(name).isEmpty())continue
                    // Never copy the in-memory title window into every platform.
                    categories.add(Category(kind,name,count,emptyList(),true))
                }''','''                val hidden=PlaylistStore.hiddenNow
                val order=PlaylistStore.catOrder
                val counts=CatCounts.get(catalog,kind)
                // Match platform names BEFORE counting. Do not start CatCounts
                // full-VOD prefetch just to render this small navigation row.
                val matched=catalog.categories(kind).filter{category->
                    job.ensureActive()
                    val name=category.name
                    studiosFor(name).isNotEmpty()&&!PrivateCats.isPrivate(kind,name)&&
                        !(noAdult&&ParentalLogic.isAdult(name,""))&&
                        (IgnoredGroups.isEmpty||IgnoredGroups.filter(listOf(CatPlaceholder.of(kind,name))).isNotEmpty())
                }
                for(category in if(order.isEmpty())matched else matched.sortedBy{order[it.name]?:1000000}){
                    job.ensureActive()
                    val count=counts?.get(category.id)?:catalog.count(category,hidden)
                    if(count>0)categories.add(Category(kind,category.name,count,emptyList(),true))
                }''')
patch("BlofyPremium.kt",'''    val listKey=BlofyStudioListKey(all)
    val privateVersion=PrivateCats.version
    val ignoredVersion=IgnoredGroups.version
    val loading=PlaylistStore.loading
    var retry by remember(account,profile,dbKey){mutableIntStateOf(0)}
    var result by remember(account,profile,dbKey,listKey,version,noAdult,privateVersion,ignoredVersion,retry,loading){
        mutableStateOf<List<BlofyStudioHubs.Hub>?>(null)
    }
    var failed by remember(account,profile,dbKey,listKey,version,noAdult,privateVersion,ignoredVersion,retry,loading){mutableStateOf(false)}
    LaunchedEffect(account,profile,dbKey,listKey,version,noAdult,privateVersion,ignoredVersion,retry,loading){
        if(loading&&all.isEmpty()&&dbKey==null)return@LaunchedEffect
        try{
            val next=withContext(if(dbKey!=null)Dispatchers.IO else Dispatchers.Default){
                BlofyStudioHubs.discover(ctx,all,noAdult)
            }
            currentCoroutineContext().ensureActive()
            if(PlaylistStore.shownUrl==account&&Profiles.active==profile&&PlaylistStore.dbKey==dbKey)result=next
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){failed=true;Diag.note("BLOFY platform category index unavailable")}
    }''','''    val studioScope=BlofyStudioHubs.scopeFor(all,noAdult)
    val loading=PlaylistStore.loading
    var retry by remember(studioScope){mutableIntStateOf(0)}
    val initial=remember(studioScope,retry){BlofyStudioHubs.cached(studioScope)}
    var result by remember(studioScope,retry){mutableStateOf(initial)}
    var failed by remember(studioScope,retry){mutableStateOf(false)}
    LaunchedEffect(studioScope,retry,loading){
        if(initial!=null&&retry==0)return@LaunchedEffect
        if(loading&&all.isEmpty()&&dbKey==null)return@LaunchedEffect
        try{
            val next=withContext(if(dbKey!=null)Dispatchers.IO else Dispatchers.Default){
                BlofyStudioHubs.load(ctx,all,studioScope,retry>0)
            }
            currentCoroutineContext().ensureActive()
            if(BlofyStudioHubs.scopeFor(all,noAdult)==studioScope){result=next;failed=false}
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){failed=true;Diag.note("BLOFY platform category index unavailable")}
    }''')
print("BLOFY_PLATFORM_RETURN=SHARED_SESSION_INDEX,CATALOG_STAMP,NO_CLASSIFIER_INVALIDATION,NO_FULL_COUNT_PREFETCH")
