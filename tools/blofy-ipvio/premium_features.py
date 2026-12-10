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
if not shutil.which("rsvg-convert"):
    subprocess.run(["sudo", "apt-get", "update"], check=True)
    subprocess.run(["sudo", "apt-get", "install", "-y", "librsvg2-bin"], check=True)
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
    subprocess.run(["rsvg-convert", "--keep-aspect-ratio", "--width", "480", "--height", "240", "--output", str(png), str(svg)], check=True)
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
        Text(studio.name, color=Color.White, fontSize=DS.TextLead, raw=true)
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
    private var identity: Triple<Int,Int?,Boolean>? = null
    private val vertical = mutableMapOf<Kind?,LazyListState>()
    private val horizontal = object : LinkedHashMap<Pair<Kind,String>,LazyListState>(16,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Kind,String>,LazyListState>?) = size > 96
    }
    fun resetIfChanged(account: Int, db: Int?, noAdult: Boolean) {
        val next=Triple(account,db,noAdult)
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
    val accountKey = System.identityHashCode(all)
    LaunchedEffect(accountKey,dbKey,noAdult) { memory.resetIfChanged(accountKey,dbKey,noAdult) }
    val studio = BlofyStudioHubs.studios.firstOrNull { it.name == studioName }
    val start = remember { FocusRequester() }
    var kind by memory.kind
    var retry by remember(studioName, dbKey) { mutableIntStateOf(0) }
    var hub by remember(studioName, all, dbKey, noAdult, retry) { mutableStateOf<BlofyStudioHubs.Hub?>(null) }
    var loaded by remember(studioName, all, dbKey, noAdult, retry) { mutableStateOf(false) }
    LaunchedEffect(studioName, all, dbKey, noAdult, retry) {
        try {
            hub = withContext(Dispatchers.IO) {
                BlofyStudioHubs.discover(ctx, all, noAdult).firstOrNull { it.studio.name == studioName }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { hub = null }
        loaded = true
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
        val visible = hub?.categories.orEmpty().filter { kind == null || it.kind == kind }
        if (!loaded) {
            Text(premiumText("جاري تحميل المكتبة…","Loading library…"),Modifier.padding(RowPadX),color=Muted,raw=true)
        } else if (hub == null) {
            FocusButton(premiumText("إعادة تحميل المكتبة","Reload library"),Modifier.padding(RowPadX),compact=true) { retry++ }
        } else if (visible.isEmpty()) {
            Text(premiumText("لا يوجد محتوى في هذا القسم","No content in this section"),Modifier.padding(RowPadX),color=Muted,raw=true)
        } else {
            key(kind, dbKey) {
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
    var loaded by remember(cat,dbKey,noAdult,retry) { mutableStateOf(!cat.db) }
    LaunchedEffect(cat,dbKey,noAdult,retry) {
        if (!cat.db) return@LaunchedEffect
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
    val memory=remember(cat,noAdult) {
        val shown=PlaylistStore.shownFilter()
        if(cat.db) emptyList() else PrivateCats.filter(cat.items.filter { !CatPlaceholder.isPlaceholder(it) &&
            shown(it) && (!noAdult || !ParentalLogic.isAdult(it.group,it.title)) })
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
    if(data.budget==null && data.revenue==null && data.studios.isEmpty() && data.countries.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal=RowPadX,vertical=10.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(premiumText("حقائق عن العمل","Production facts"),color=Color.White,
            fontSize=DS.TextSection,fontWeight=FontWeight.Bold,raw=true)
        data.budget?.let { Text(premiumText("ميزانية الإنتاج: ","Budget: ")+BlofyProductionFacts.money(it),color=Tok.TextMid,fontSize=DS.TextBody,raw=true) }
        data.revenue?.let { Text(premiumText("إيرادات شباك التذاكر: ","Box office: ")+BlofyProductionFacts.money(it),color=Tok.TextMid,fontSize=DS.TextBody,raw=true) }
        if(data.studios.isNotEmpty()) Text(premiumText("شركات الإنتاج: ","Production companies: ")+data.studios.joinToString(" · "),color=Tok.TextMid,fontSize=DS.TextBody,raw=true)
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
patch("DetailScreen.kt", '            if (BlofyCentralServices.ENABLED && showActions && !embedded && !DemoMode.active)\n                item(key = "blofy_awards") { BlofyAwardsSection(meta) }', '''            if (BlofyCentralServices.ENABLED && showActions && !embedded && !DemoMode.active && item.kind == Kind.MOVIE && meta?.checked == true)
                item(key = "blofy_collection") { BlofyCollectionSection(item,meta,all,onOpenItem,blofyCentralDetail?.facts?.collectionId) }
            if (BlofyCentralServices.ENABLED && showActions && !embedded && !DemoMode.active)
                item(key = "blofy_awards") { BlofyAwardsSection(meta) }''')
with (src/"BlofyPremium.kt").open("a") as out:
    out.write('''

@Composable
private fun BlofyCollectionSectionInternal(title: String, parts: List<Item>, current: Item, onOpen: (Item) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(title,Modifier.padding(horizontal=RowPadX),color=Color.White,fontSize=DS.TextSection,
            fontWeight=FontWeight.Bold,raw=true)
        Text(premiumText("الأجزاء المتوفرة في اشتراكك","Parts available in your subscription"),
            Modifier.padding(horizontal=RowPadX),color=Muted,fontSize=DS.TextHint,raw=true)
        LazyRow(contentPadding=PaddingValues(horizontal=RowPadX,vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            items(parts,key={it.id}) { i ->
                Column {
                    RowPosterCard(i,126.dp,Modifier,overlay=0) { if(i.id!=current.id) onOpen(i) }
                    if(i.id==current.id) Text(premiumText("الجزء الحالي","Current film"),color=Muted,fontSize=DS.TextHint,raw=true)
                }
            }
        }
    }
}

@Composable
internal fun BlofyCollectionSection(item: Item, meta: Meta?, all: List<Item>, onOpen: (Item) -> Unit, centralCollectionId: Int? = null) {
    if(!BlofyCentralServices.ENABLED || item.kind!=Kind.MOVIE || meta==null || !meta.checked || meta.isTv || meta.tmdbId<=0) return
    val dbKey=PlaylistStore.dbKey
    val locale=Lang.tmdb()
    val result by produceState<Pair<String,List<Item>>?>(null,item.id,meta.tmdbId,dbKey,all,locale,Parental.hideAdult,centralCollectionId) {
        value=null
        val collectionId=centralCollectionId ?: BlofyProductionFacts.get(meta)?.collectionId ?: return@produceState
        val collection=BlofyCentralServices.collection(collectionId) ?: return@produceState
        if(collection.parts.none { it.tmdbId==meta.tmdbId }) return@produceState
        val parts=withContext(Dispatchers.IO) {
            val shown=PlaylistStore.shownFilter()
            val db=DbMatch.lookup()
            val wanted=collection.parts.flatMap { listOfNotNull(it.title,it.alt) }.map(LibMatch::norm).toSet()
            val mem=if(db==null && dbKey==null) all.asSequence().filter { it.kind==Kind.MOVIE &&
                LibMatch.norm(it.title) in wanted }.groupBy { LibMatch.norm(it.title) } else emptyMap()
            val seen=HashSet<String>()
            collection.parts.mapNotNull { ref ->
                val candidate=if(ref.tmdbId==meta.tmdbId) item else LibMatch.findWith(ref) { _,n ->
                    val candidates=if(db!=null) db(false,n) else mem[n].orEmpty()
                    PrivateCats.filter(candidates.filter { i ->
                        val cached=MetaRepo.cached(i)
                        val verified=cached?.takeIf { it.checked && it.tmdbId>0 }
                        i.kind==Kind.MOVIE && shown(i) &&
                            (if(verified!=null) verified.tmdbId==ref.tmdbId
                             else if(i.tmdb>0) i.tmdb==ref.tmdbId
                             else i.year!=null && i.year==ref.year?.toIntOrNull())
                    })
                }
                candidate?.takeIf { shown(it) && seen.add(it.id) && PrivateCats.filter(listOf(it)).isNotEmpty() }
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
    val epMetas = epCache[metaSeason] ?: emptyList()''')
patch("DetailScreen.kt", "        return epMetas.firstOrNull { it.num == n } ?: if (g.offset > 0) epMetas.firstOrNull { it.num == ep.num } else null", '''        val local=epMetas.firstOrNull { it.num == n } ?: if (g.offset > 0) epMetas.firstOrNull { it.num == ep.num } else null
        val extra=blofySeason?.episodes?.get(n)
        if(extra==null) return local
        if(local==null) return extra
        // Never attach a central episode to a local fallback with different numbering.
        if(local.num!=n) return local
        return local.copy(name=local.name?:extra.name,overview=local.overview?:extra.overview,
            still=local.still?:extra.still,rating=local.rating?:extra.rating,
            runtime=local.runtime?:extra.runtime,air=local.air?:extra.air)''')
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
                if (item.kind == Kind.SERIES && meta?.checked == true)
                    item(key = "blofy_series_facts") { BlofySeriesFactsSection(meta) }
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
internal fun BlofySeriesFactsSection(meta:Meta?) {
    if(meta==null || !meta.checked || !meta.isTv) return
    val ctx=LocalContext.current
    val facts by produceState<BlofyCentralServices.SeriesFacts?>(null,meta.imdbId) {
        value=BlofyCentralServices.seriesFacts(meta)
    }
    val data=facts?:return
    val status=when(data.status) {
        "Running" -> premiumText("مستمر","Running")
        "Ended" -> premiumText("منتهٍ","Ended")
        "To Be Determined" -> premiumText("لم يُحدد","To be determined")
        "In Development" -> premiumText("قيد التطوير","In development")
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
        FocusButton("TVmaze · CC BY-SA 4.0",compact=true) {
            runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(data.source))) }
        }
    }
}
''')
print("BLOFY_CENTRAL_NATIVE_DETAILS=STAGED; SERIES_FACTS=STAGED; SERVICE_ENABLE_REQUIRED")
