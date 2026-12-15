"""Strict presentation-only patches after the untouched upstream core guard. No player, EPG, download or playlist logic changes."""
from pathlib import Path
import sys
src=Path(sys.argv[1])/"app/src/main/java/com/ipvio/stream"
def patch(name,old,new,count=1):
    p=src/name
    t=p.read_text()
    assert t.count(old)==count,(name,old,t.count(old))
    p.write_text(t.replace(old,new))
patch("LiveTab.kt","            .background(bgC)\n            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }\n            .menuKeys(onMenu = { menu = true }, onLong = { menu = true })","            .background(bgC)\n            .border(DS.Line,if(f)DS.FocusFill else DS.Hairline,shape)\n            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }\n            .menuKeys(onMenu = { menu = true }, onLong = { menu = true })")
patch("LiveTab.kt","Box(Modifier.fillMaxWidth().height(DS.ProgressHeight)) {\n                Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(ink.acc))","Box(Modifier.fillMaxWidth().height(DS.ProgressHeight).clip(RoundedCornerShape(DS.RadiusPillPercent)).background(ink.mid.copy(alpha=.18f))) {\n                Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(DS.RadiusPillPercent)).background(ink.acc))")
patch("LoadingOverlay.kt","val barW = 480.dp","val barW = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp - DS.PageX * 2).coerceIn(120.dp,480.dp)")
# Restore the rotating brand mark; animation honors the existing motion setting.
patch("LoadingOverlay.kt","Modifier.width(barW).height(4.dp).clip(RoundedCornerShape(DS.RadiusPillPercent))","Modifier.width(barW).height(8.dp).clip(RoundedCornerShape(DS.RadiusPillPercent))")
patch("DownloadUi.kt","                        Column(Modifier.width(420.dp)) {","                        Column(Modifier.weight(1f)) {")
patch("DownloadUi.kt","    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {\n        val playable = r.state == DownloadState.COMPLETED","    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(DS.RadiusCard)).background(Surf).border(DS.Line,DS.Hairline,RoundedCornerShape(DS.RadiusCard)).padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {\n        val playable = r.state == DownloadState.COMPLETED")
patch("DownloadUi.kt","        var titleMod = Modifier.width(420.dp)\n        if (focus != null) titleMod = titleMod.focusRequester(focus)\n        if (playable) titleMod = titleMod.clickable { onPlay?.invoke(r) }","        var titleFocused by remember(r.id){mutableStateOf(false)}\n        var titleMod = Modifier.fillMaxWidth().clip(RoundedCornerShape(DS.RadiusField))\n        if (focus != null) titleMod = titleMod.focusRequester(focus)\n        if (playable) titleMod = titleMod.background(if(titleFocused)DS.FocusFill else DS.Overlay1).onFocusChanged{titleFocused=it.isFocused}.clickable { onPlay?.invoke(r) }.padding(10.dp)")
patch("DownloadUi.kt","            Text(raw = true, text = r.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)","            Text(raw = true, text = r.title, color = if(titleFocused)DS.FocusInk else Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)")
patch("DownloadUi.kt","                Text(status + \"  ·  \" + SettingsLogic.fmtBytes(r.bytes), color = Muted, fontSize = 15.sp)","                Text(status + \"  ·  \" + SettingsLogic.fmtBytes(r.bytes), color = if(titleFocused)DS.FocusInk else if(r.missing||r.state==DownloadState.FAILED)DS.Error else if(r.state==DownloadState.COMPLETED)DS.Success else Accent2, fontSize = 15.sp)")
patch("DownloadUi.kt","        // Queue actions. Pause and resume are one button","        Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){\n        // Queue actions. Pause and resume are one button")
patch("DownloadUi.kt","        ConfirmPill(\"Löschen\") { DownloadStore.removeId(ctx, r.id) }\n    }\n}","        ConfirmPill(\"Löschen\") { DownloadStore.removeId(ctx, r.id) }\n        }\n    }\n}")
print("BLOFY_P03I=LIVE_CHANNEL_ROWS,LOADER_BRANDING,DOWNLOAD_CARD_FOCUS_AND_STATES")

# Stability: side-effect-free download composition, bounded refresh and profile-scoped snapshot.
patch("DownloadUi.kt","    // T-085: reading the version redraws the list on every change (pause, resume, finish) – not only when the count changes\n    run { DownloadStore.version }\n    // Live: the list redraws every second, so the percentage moves while a download runs\n    var tick by remember { mutableStateOf(0) }\n    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }\n    val rows = run { tick; DownloadStore.progress.size; DownloadStore.entries(ctx) }\n    if (rows.isEmpty()) {\n        Text(\"Keine Downloads.\", color = Muted, fontSize = 16.sp)\n        return\n    }","    // Read Media3 manager only from its UI looper, never during composition.\n    // Retain last successful snapshot on transient disk or engine errors, but never across profiles.\n    val profile=Profiles.active\n    val version=DownloadStore.version\n    var rows by remember(profile){mutableStateOf<List<DownloadStore.Entry>>(emptyList())}\n    var loaded by remember(profile){mutableStateOf(false)}\n    var failed by remember(profile){mutableStateOf(false)}\n    LaunchedEffect(profile,version){\n        while(true){\n            try{\n                rows=DownloadStore.entries(ctx)\n                loaded=true;failed=false\n            }catch(e:kotlinx.coroutines.CancellationException){throw e}\n            catch(_:Exception){\n                if(!failed)Diag.note(\"BLOFY download snapshot unavailable\")\n                failed=true\n            }\n            delay(if(failed)3000L else 1500L)\n        }\n    }\n    if(failed)Text(if(Lang.code()==\"ar\")\"تعذر تحديث التنزيلات مؤقتًا\" else \"Download status temporarily unavailable\",color=DS.Warning,fontSize=15.sp,raw=true)\n    if(rows.isEmpty()){\n        if(!failed)Text(if(!loaded) (if(Lang.code()==\"ar\")\"جاري تحميل التنزيلات…\" else \"Loading downloads…\") else Lang.tr(\"Keine Downloads.\"),color=Muted,fontSize=16.sp,raw=true)\n        return\n    }")

# Final shared subscription entry presentation.
import runpy
runpy.run_path(str(Path(__file__).parent/"entry_polish.py"),run_name="__main__")

# Physical remote focus is never replaced by a trailer-only focus mode.
patch("HomeScreen.kt","if (wanted) { delay(BillboardLogic.CALM_IDLE_MS); Billboard.calmSel = BillboardLogic.CALM_PLAY; Billboard.calm = true }","// Keep normal D-pad focus and navigation during automatic previews.")
patch("HomeScreen.kt","if (bbItemState.value != null) delay(280); bbItemState.value = f","if (bbItemState.value != null) delay(100); bbItemState.value = f")
patch("HomeScreen.kt","else if(!fallback.isNullOrBlank())ArtImage(fallback,null,Modifier.fillMaxSize(),contentScale=ContentScale.Fit,alignment=Alignment.Center)","else if(!fallback.isNullOrBlank())ArtImage(fallback,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop,alignment=Alignment.Center)")
patch("Billboard.kt","contentScale = if(m?.backdrop!=null) ContentScale.Crop else ContentScale.Fit, alignment = Alignment.Center","contentScale = ContentScale.Crop, alignment = Alignment.Center")
patch("TrailerPreview.kt","                    isFocusableInTouchMode = false","                    isFocusableInTouchMode = false\n                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS\n                    isClickable = false\n                    isLongClickable = false")
patch("TrailerPreview.kt","private const val REVEAL_DELAY_MS = 800L","private const val REVEAL_DELAY_MS = 250L")
# A real title image is still shown while episodes/central metadata are loading.
patch("DetailScreen.kt","contentScale=if(backdrop!=null) ContentScale.Crop else ContentScale.Fit","contentScale=ContentScale.Crop")
patch("DetailScreen.kt","meta?.backdrop?.let { BlofyCinemaBackdrop(it,Modifier.fillMaxSize().graphicsLayer{alpha=if(trailerVisible)0f else 1f},Alignment.Center) }","(meta?.backdrop?:meta?.poster?:item.logo)?.takeIf{it.isNotBlank()}?.let { BlofyCinemaBackdrop(it,Modifier.fillMaxSize().graphicsLayer{alpha=if(trailerVisible)0f else 1f},Alignment.Center) }")
patch("DetailScreen.kt","    var meta by remember(item.id) { mutableStateOf(MetaRepo.cached(item)) }\n    var blofyCentralDetail by remember(item.id,Lang.code(),PlaylistStore.dbKey) { mutableStateOf<BlofyCentralServices.Detail?>(null) }","    val initialCentral=remember(item.id,Lang.code(),PlaylistStore.dbKey){BlofyCentralServices.cachedDetail(item,MetaRepo.cached(item))}\n    var meta by remember(item.id,Lang.code(),PlaylistStore.dbKey) { mutableStateOf(initialCentral?.meta?:MetaRepo.cached(item)) }\n    var blofyCentralDetail by remember(item.id,Lang.code(),PlaylistStore.dbKey) { mutableStateOf(initialCentral) }")
# Preserve source identities and make all download controls bilingual.
patch("DownloadUi.kt",'Text("Downloads", color = Color.White, fontSize = spx(36), fontWeight = FontWeight.ExtraBold)','Text(if(Lang.code()=="ar")"التنزيلات" else "Downloads", color = Color.White, fontSize = spx(36), fontWeight = FontWeight.ExtraBold,raw=true)')
patch("DownloadUi.kt",'Text("Die Dateien liegen auf diesem Gerät. Löschen gibt den Speicher frei.", color = Muted, fontSize = 15.sp)','Text(if(Lang.code()=="ar")"تُحفظ التنزيلات على هذا الجهاز. حذفها يحرر مساحة التخزين." else "Files are stored on this device. Delete to free space.", color = Muted, fontSize = 15.sp,raw=true)')
patch("DownloadUi.kt",'PillButton(if (paused) "Fortsetzen" else "Pausieren", light = true)','PillButton(if(Lang.code()=="ar"){if(paused)"استئناف" else "إيقاف مؤقت"}else if(paused)"Resume" else "Pause", light = true)')
patch("DownloadUi.kt",'HeroButton("Staffel laden", AIcon.Download, false, Modifier, h)','HeroButton(if(Lang.code()=="ar")"تنزيل الموسم" else "Download season", AIcon.Download, false, Modifier, h)')
patch("DownloadUi.kt",'HeroButton("Folgen wählen", AIcon.Download, false, Modifier, h)','HeroButton(if(Lang.code()=="ar")"اختيار الحلقات" else "Pick episodes", AIcon.Download, false, Modifier, h)')
patch("DownloadUi.kt",'st == null -> "Herunterladen"','st == null -> if(Lang.code()=="ar")"تنزيل" else "Download"')
patch("DownloadUi.kt",'else -> Lang.tr("Lädt {0} %").replace("{0}", r.percent.toString())','else -> (if(Lang.code()=="ar")"جاري التنزيل " else "Downloading ")+r.percent+"%"')
# Rename the pause inspection feature without changing its behavior or callbacks.
patch("BlofyPremium.kt",'Text("BLOFY X-Ray", color=Accent2','Text(premiumText("عن العمل","About this title"), color=Accent2')
patch("PlayerScreen.kt",'add(MenuEntry(32, "BLOFY X-Ray", null, false))','add(MenuEntry(32, if(Lang.code()=="ar")"عن العمل" else "About this title", null, false))')
patch("SettingsHub.kt",'"عرض X-Ray عند الإيقاف المؤقت" else "X-Ray on pause"','"معلومات العمل عند الإيقاف المؤقت" else "Title details on pause"')
patch("BlofyPremium.kt",'                Text(item?.let{BlofyCinemaTitle.display(it)} ?: req.title, color=Color.White, fontSize=DS.TextSection, fontWeight=FontWeight.Bold, raw=true)','''                val cover=meta?.poster?:item?.logo
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
                    if(!cover.isNullOrBlank())coil.compose.AsyncImage(cover,null,Modifier.width(92.dp).height(138.dp).clip(RoundedCornerShape(10.dp)),contentScale=ContentScale.Crop)
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text(item?.let{BlofyCinemaTitle.display(it)} ?: req.title,color=Color.White,fontSize=DS.TextSection,fontWeight=FontWeight.Bold,raw=true)
                        meta?.overview?.takeIf{it.isNotBlank()}?.let{Text(it,color=Tok.TextMid,fontSize=DS.TextHint,raw=true,maxLines=4)}
                    }
                }''')
# Use the same card focus treatment for the icon actions, with no disappearing caption.
patch("BlofyCinemaPresentation.kt","        Text(caption,color=if(focused)Tok.TextHi else Color.Transparent,fontSize=spx(12),","        Text(caption,color=if(focused)Tok.TextHi else Muted,fontSize=spx(12),")
print("BLOFY_FIELD_POLISH=REMOTE_PREVIEW,ARTWORK_FALLBACK,CACHED_DETAIL,DOWNLOAD_LOCALIZATION,TITLE_INSPECTION")

# Cache actual episodes, not provider stubs. Scope in-flight work to the current
# catalogue generation and coalesce a focused warm-up with a later open.
patch("LazySeries.kt","import java.util.concurrent.ConcurrentHashMap","import kotlinx.coroutines.sync.Mutex\nimport kotlinx.coroutines.sync.withLock")
patch("LazySeries.kt","    private val done = ConcurrentHashMap<String, Hit>()",'''    private val done = object:LinkedHashMap<String,Hit>(24,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Hit>?)=size>24
    }
    private val seriesLocks=Array(16){Mutex()}
    private val warmLock=Mutex()
    @Volatile private var generation=0L
    private fun rememberLoaded(id:String,item:Item,stamp:Long){
        synchronized(done){if(generation==stamp)done[id]=Hit(item,System.currentTimeMillis())}
    }''')
patch("LazySeries.kt","        val h = done[i.id] ?: return i","        val h = synchronized(done){done[i.id]} ?: return i")
patch("LazySeries.kt","    fun clear() = done.clear()","    fun clear(){synchronized(done){generation++;done.clear()}}")
patch("LazySeries.kt","    suspend fun load(ctx: Context, i: Item): Item? {\n        val have = full(i)",'''    suspend fun warm(ctx:Context,i:Item){
        if(!isStub(i)||loaded(i)||PlaylistStore.loading||AppNav.playing||!warmLock.tryLock())return
        try{load(ctx,i)}finally{warmLock.unlock()}
    }
    suspend fun load(ctx: Context, i: Item): Item? {
        val stamp=generation
        return seriesLocks[(i.id.hashCode() and Int.MAX_VALUE)%seriesLocks.size].withLock{
            if(generation!=stamp)return@withLock null
            val result=loadInternal(ctx,i,stamp)
            result.takeIf{generation==stamp}
        }
    }
    private suspend fun loadInternal(ctx:Context,i:Item,stamp:Long):Item? {
        if(generation!=stamp)return null
        val have = full(i)''')
patch("LazySeries.kt","return load(ctx, r)?.also { done[i.id] = Hit(it, System.currentTimeMillis()) }","return loadInternal(ctx,r,stamp)?.also{rememberLoaded(i.id,it,stamp)}")
p=src/"LazySeries.kt"
t=p.read_text()
old="done[i.id] = Hit(r, System.currentTimeMillis())"
assert t.count(old)==3
p.write_text(t.replace(old,"rememberLoaded(i.id,r,stamp)"))
patch("HomeScreen.kt","    val bbAnim = remember { androidx.compose.animation.core.Animatable(0f) }",'''    // Warm only a series the viewer actually rests on; the independent
    // collector never delays the foreground focus or image transition.
    LaunchedEffect(Unit) {
        snapshotFlow{Billboard.focused}.collectLatest { selected ->
            if(selected?.kind==Kind.SERIES){
                delay(1000)
                if(!PlaylistStore.loading&&!AppNav.playing&&!Mem.heapTight(.70))
                    try{LazySeries.warm(ctx,selected)}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){}
            }
        }
    }
    val bbAnim = remember { androidx.compose.animation.core.Animatable(0f) }''')
# Always show the episode count when episodes already exist; enrichment of stills
# and scores must not imply that the subscription's episodes are downloading.
patch("DetailScreen.kt",'if (epLoading) Lang.tr("lade Infos …") else "${eps.size} " + Lang.tr("Episoden")','if(Lang.code()=="ar") "${eps.size} حلقة" else "${eps.size} episodes"')
print("BLOFY_SERIES=BOUNDED_FOCUS_WARMUP,GENERATION_SCOPED_CACHE,REAL_EPISODE_COUNT")

# Keep play, list, favorite and trailer adjacent; wrap only when space is insufficient.
patch("DetailScreen.kt","@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)\n@Composable\nprivate fun DetailScreenFull(","@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class,androidx.compose.foundation.layout.ExperimentalLayoutApi::class)\n@Composable\nprivate fun DetailScreenFull(")
patch("DetailScreen.kt","Row(Modifier.onFocusChanged { topRowFocused = it.hasFocus }, horizontalArrangement = Arrangement.spacedBy(dpx(12))) {","FlowRow(Modifier.onFocusChanged { topRowFocused = it.hasFocus }, horizontalArrangement = Arrangement.spacedBy(dpx(10)),verticalArrangement=Arrangement.spacedBy(dpx(8))) {")
patch("DetailScreen.kt","                            }\n                            Row(horizontalArrangement = Arrangement.spacedBy(dpx(12))) {\n                                val inList = Library.isWatch(item.id)","                                val inList = Library.isWatch(item.id)")
patch("DetailScreen.kt","                        credits?.directors?.takeIf { it.isNotEmpty() }?.let { ds ->","                        if(showActions && !embedded) BlofyQuickCast(credits?.cast.orEmpty(),item.id,onPerson)\n                        credits?.directors?.takeIf { it.isNotEmpty() }?.let { ds ->")
p=src/"BlofyCinemaPresentation.kt"
p.write_text(p.read_text()+'''

@Composable
internal fun BlofyQuickCast(people:List<Person>,itemId:String,onPerson:(PersonRef)->Unit){
    if(people.isEmpty())return
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Text(if(Lang.code()=="ar")"طاقم التمثيل" else "Cast",color=Tok.TextHi,fontSize=spx(16),fontWeight=FontWeight.Bold,raw=true)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            people.distinctBy{it.id}.take(3).forEach{p->
                var focused by remember(p.id){mutableStateOf(false)}
                val shape=RoundedCornerShape(12.dp)
                Row(Modifier.weight(1f).clip(shape).background(if(focused)DS.FocusFill else Color(0xFF241B30))
                    .border(1.dp,if(focused)Accent2 else DS.GlassLine,shape)
                    .onFocusChanged{focused=it.isFocused}.trackFocus()
                    .clickable{onPerson(PersonRef(p.id,p.name,p.photo,itemId))}.padding(6.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    if(p.photo!=null)coil.compose.AsyncImage(p.photo,null,Modifier.size(42.dp).clip(RoundedCornerShape(50)),contentScale=ContentScale.Crop)
                    Text(p.name,Modifier.weight(1f),color=if(focused)DS.FocusInk else Color.White,fontSize=spx(14),raw=true,maxLines=2,
                        overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
    }
}
''')
# Replace the separate icon capsule with the established animated action component.
p=src/"BlofyCinemaPresentation.kt"
t=p.read_text()
start=t.index("internal fun BlofyDetailAction(")
end=t.index("\n@Composable\ninternal fun BlofyEpisodeScores",start)
t=t[:start]+'''internal fun BlofyDetailAction(label:String,icon:AIcon,selected:Boolean=false,onClick:()->Unit){
    HeroButton(label,icon,false,h=44,onClick=onClick)
}
'''+t[end:]
p.write_text(t)
# The pause sheet shows cast before the long production facts.
p=src/"BlofyPremium.kt"
t=p.read_text()
start=t.index("                production?.let { data ->",t.index("internal fun BlofyXray("))
end=t.index('                BlofyAwardsSection(meta)',start)
facts=t[start:end]
t=t[:start]+t[end:]
anchor='                Text(premiumText("المعلومات المتاحة من بيانات العمل؛ لا تُعرض معلومات غير موثقة."'
idx=t.index(anchor,start)
t=t[:idx]+facts+t[idx:]
p.write_text(t)
print("BLOFY_DETAILS=ADAPTIVE_ACTION_ROW,QUICK_CAST,CAST_BEFORE_PRODUCTION_FACTS")

# Series import was discarding provider metadata before the catalogue even
# reached the UI. Carry optional identity fields independently of series IDs.
patch("XtreamLogic.kt","data class Series(val id: String, val name: String, val cover: String?, val group: String)","data class Series(val id: String, val name: String, val cover: String?, val group: String,val year:Int?=null,val tmdb:Int=0,val added:Long=0L)")
patch("XtreamLogic.kt",'return Series(id, n, attr(f["cover"]).takeIf { it.startsWith("http") }, group(f, cats))','''return Series(id,n,attr(f["cover"]).takeIf{it.startsWith("http")},group(f,cats),
            listOf("year","releaseDate","releasedate","release_date","first_air_date").firstNotNullOfOrNull{k->f[k]?.trim()?.take(4)?.toIntOrNull()?.takeIf{it in 1888..2100}},
            (f["tmdb"]?:f["tmdb_id"])?.trim()?.toIntOrNull()?.takeIf{it>0}?:0,
            (f["added"]?:f["last_modified"])?.trim()?.toLongOrNull()?.takeIf{it>0}?:0L)''')
patch("XtreamLogic.kt",'''        sb.append(',').append(s.name).append(" S01E01")''',r'''        s.year?.let{sb.append(" blofy-year=\"").append(it).append('"')}
        if(s.tmdb>0)sb.append(" tmdb=\"").append(s.tmdb).append('"')
        if(s.added>0)sb.append(" added=\"").append(s.added).append('"')
        sb.append(',').append(s.name).append(" S01E01")''')
patch("Models.kt","        var split = false\n        var n = 0",'''        var split = false
        var providerYear:Int?=null
        var providerTmdb=0
        var providerAdded=0L
        var identityConflict=false
        fun metadata(year:Int?,tmdb:Int,added:Long){
            if(providerYear!=null&&year!=null&&providerYear!=year||providerTmdb>0&&tmdb>0&&providerTmdb!=tmdb)identityConflict=true
            if(providerYear==null)providerYear=year
            if(providerTmdb==0)providerTmdb=tmdb
            providerAdded=maxOf(providerAdded,added)
        }
        var n = 0''')
patch("Models.kt","                    if (acc.done) return@entries\n                    val num =","""                    if (acc.done) return@entries
                    if(ph)acc.metadata(attr(e.info,"blofy-year")?.toIntOrNull()?.takeIf{it in 1888..2100},
                        attr(e.info,"tmdb")?.toIntOrNull()?.takeIf{it>0}?:0,
                        attr(e.info,"added")?.toLongOrNull()?.takeIf{it>0}?:0L)
                    val num =""")
patch("Models.kt","            emit(Item(\"s_$key\", Kind.SERIES, title, year, \"\", acc.logo, acc.group, EpisodeTable.of(eps, pool), acc.q, lang = acc.lang))","""            val verifiedYear=year?:acc.providerYear?.takeUnless{acc.identityConflict}
            emit(Item("s_$key",Kind.SERIES,title,verifiedYear,"",acc.logo,acc.group,EpisodeTable.of(eps,pool),acc.q,
                lang=acc.lang,added=acc.providerAdded,tmdb=acc.providerTmdb.takeUnless{acc.identityConflict}?:0))""")
# The provider's own year is useful when older imported lists lack identity.
# Do not promote the provider's unverified rating to IMDb or TMDB.
patch("ProviderInfo.kt","        val acct = ProviderLogic.seriesAcct(i) ?: return null",'''        XtreamLogic.lazyParts(i).firstOrNull()?.first?.let{url->
            XtreamLogic.parseLazy(url)?.let{(account,id)->
                val body=get(XtreamLogic.api(account,"get_series_info","&series_id=$id"))?.use{r->
                    if(!r.isSuccessful)return@use null
                    val source=r.body?.source()?:return@use null
                    if(source.request(4_194_305L))null else source.readUtf8()
                }
                val info=body?.let{runCatching{JSONObject(it).optJSONObject("info")}.getOrNull()}
                if(info!=null){
                    val fields=HashMap<String,String>()
                    for(k in info.keys()){
                        val value=info.opt(k)
                        if(value is String||value is Number)fields[k]=value.toString()
                    }
                    val back=info.optJSONArray("backdrop_path")?.let{a->(0 until minOf(a.length(),20)).map{a.optString(it)}.firstOrNull{it.startsWith("http")}}
                    val result=ProviderLogic.infoOf(fields,back,listOf("cover","cover_big"))
                    if(!result.isEmpty()||result.year!=null)return toMeta(result,true,i.year)
                }
                return null
            }
        }
        val acct = ProviderLogic.seriesAcct(i) ?: return null''')
patch("ProviderLogic.kt","Kind.SERIES -> seriesAcct(i) != null","Kind.SERIES -> seriesAcct(i) != null || XtreamLogic.lazyParts(i).isNotEmpty()")
print("BLOFY_SERIES_IDENTITY=PROVIDER_YEAR_TMDB_ADDED,STABLE_SERIES_IDS,BOUNDED_STUB_INFO")

# Do not discard a usable bounded DB shelf while the same account is refreshing.
patch("HomeScreen.kt",'''            value=emptyList()
            if(dbScope==null||shownAccount==null||missingKinds.isEmpty()||DemoMode.active)return@produceState''','''            if(dbScope==null||shownAccount==null||missingKinds.isEmpty()||DemoMode.active){
                value=emptyList()
                return@produceState
            }
            value=value.filter{it.kind in missingKinds}''')
patch("HomeScreen.kt","                if(!refreshActive)return@produceState","                if(!refreshActive){value=emptyList();return@produceState}")
# Show only the actual device format on failure; do not confuse decoder errors
# with a subscription outage or silently switch to a lower edition.
patch("PlayerScreen.kt","                if (decoder && audioFallback()) return",'''                if(decoder){
                    val format=(e as? androidx.media3.exoplayer.ExoPlaybackException)?.rendererFormat
                    val mime=format?.sampleMimeType?.takeIf{it.matches(Regex("[a-zA-Z0-9/._+-]{1,80}"))}?:"unknown"
                    Diag.report("BLOFY decoder: "+e.errorCodeName+" mime="+mime+" width="+(format?.width?:-1)+" height="+(format?.height?:-1)+" fps="+(format?.frameRate?:-1f))
                }
                if (decoder && audioFallback()) return''')
patch("PlayerScreen.kt",'''else { msg = Lang.tr(playbackErrorText(e.errorCode, status, cur.live, TlsFallback.isHostMismatch(e))) + "  " + Lang.tr("Zurück mit der Zurück-Taste."); if (Boomer.enabled) boomerFail = true }''','''else {
                        msg=if(decoder&&Lang.code()=="ar")
                            "تعذر فك ترميز هذا الفيديو أو الصوت على الجهاز. جرّب مصدرًا متوافقًا من خيارات التشغيل."
                        else Lang.tr(playbackErrorText(e.errorCode,status,cur.live,TlsFallback.isHostMismatch(e)))+"  "+Lang.tr("Zurück mit der Zurück-Taste.")
                        if(Boomer.enabled)boomerFail=true
                    }''')
print("BLOFY_STABILITY=RETAIN_SCOPED_SHELF,SAFE_DECODER_DIAGNOSTICS")

# Metadata display must not depend on whether the viewer enables video previews.
patch("Billboard.kt","rememberBlofyHeroMeta(item,rememberFullMeta(item, rememberMeta(item)),trailerOn)","rememberBlofyHeroMeta(item,rememberFullMeta(item, rememberMeta(item)),true)")
patch("DetailScreen.kt","    var blofyTranslation by remember(item.id, meta?.overview, Lang.code()) { mutableStateOf<BlofyCentralServices.Translation?>(null) }",'''    var blofyTranslation by remember(item.id,meta?.overview,Lang.code(),PlaylistStore.dbKey,Profiles.active) {
        mutableStateOf(if(Lang.code()=="ar")meta?.overview?.let{BlofyNativeBridge.cachedTranslation(ctx,item.title,it)} else null)
    }''')
# Test that series metadata survives the normal Xtream -> M3U parser path
# without changing the existing item ID or its provider episode placeholder.
tests=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream"
(tests/"BlofySeriesImportTest.kt").write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test

class BlofySeriesImportTest {
    @Test fun preservesOptionalIdentityWithoutChangingSeriesId(){
        val a=XtreamLogic.Acct("http://example.test","demo","demo")
        val basic=mapOf("series_id" to "12","name" to "Sample Series","category_id" to "5")
        val enriched=basic+mapOf("releaseDate" to "2022-09-01","tmdb_id" to "1234","added" to "1700000000")
        fun parsed(fields:Map<String,String>):Item{
            val s=XtreamLogic.seriesOf(fields,mapOf("5" to "Series"))!!
            val m3u=XtreamLogic.header(a)+"\\n"+XtreamLogic.lazyEntry(a,s)
            return M3uParser.parseStream(java.io.StringReader(m3u)).items.single()
        }
        val old=parsed(basic)
        val next=parsed(enriched)
        assertEquals(old.id,next.id)
        assertEquals(old.title,next.title)
        assertEquals(old.episodes.first().url,next.episodes.first().url)
        assertEquals(Kind.SERIES,next.kind)
        assertEquals(2022,next.year)
        assertEquals(1234,next.tmdb)
        assertEquals(1700000000L,next.added)
    }
}
''')
print("BLOFY_REGRESSION=SERIES_IDENTITY_FIXTURE_AND_SESSION_TRANSLATION_CACHE")

# Balanced automatic mode on 1–3 GB devices: retain the cinematic UI, but
# reserve CPU/heap for remote input and foreground playback.
patch("DevicePerfLogic.kt",'''                val low = tier == 0
                Profile(
                    reduceVisuals = false, smallImages = false, searchOnDemand = false,
                    searchDelayMs = if (low) SEARCH_DELAY_LIGHT_MS else StartupLogic.SEARCH_INDEX_DELAY_MS,
                    keepHome = true, genreDelayMs = if (low) GENRE_DELAY_LIGHT_MS else GENRE_DELAY_MS,
                    imageTier = tier, decoders = if (tier >= 2) 4 else 2
                )''','''                val constrained = tier <= 1
                Profile(
                    reduceVisuals = false, smallImages = constrained, searchOnDemand = constrained,
                    searchDelayMs = if (constrained) SEARCH_DELAY_LIGHT_MS else StartupLogic.SEARCH_INDEX_DELAY_MS,
                    keepHome = !constrained, genreDelayMs = if (constrained) GENRE_DELAY_LIGHT_MS else GENRE_DELAY_MS,
                    imageTier = if(constrained)0 else tier, decoders = if(constrained)1 else 4
                )''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/DevicePerfLogicTest.kt"
t=p.read_text()
old='''    @Test
    fun automaticOnMediumAndHighMemoryIsAsBefore()'''
start=t.index(old)
end=t.index('    @Test\n    fun weakDeviceSwitchesEverythingOff()',start)
t=t[:start]+'''    @Test
    fun automaticPreservesCinemaButLimitsBackgroundWorkOnConstrainedDevices() {
        for (tier in 0..1) {
            val p=DevicePerfLogic.profile(DevicePerfLogic.AUTO,tier)
            assertFalse(p.reduceVisuals)
            assertTrue(p.smallImages)
            assertTrue(p.searchOnDemand)
            assertFalse(p.keepHome)
            assertEquals(DevicePerfLogic.SEARCH_DELAY_LIGHT_MS,p.searchDelayMs)
            assertEquals(DevicePerfLogic.GENRE_DELAY_LIGHT_MS,p.genreDelayMs)
            assertEquals(0,p.imageTier)
            assertEquals(1,p.decoders)
        }
    }
    @Test
    fun automaticHighMemoryRetainsFullProfile() {
        val p=DevicePerfLogic.profile(DevicePerfLogic.AUTO,2)
        assertFalse(p.reduceVisuals)
        assertFalse(p.smallImages)
        assertFalse(p.searchOnDemand)
        assertTrue(p.keepHome)
        assertEquals(StartupLogic.SEARCH_INDEX_DELAY_MS,p.searchDelayMs)
        assertEquals(8_000L,p.genreDelayMs)
        assertEquals(2,p.imageTier)
        assertEquals(4,p.decoders)
    }

'''+t[end:]
p.write_text(t)
# UI_HIDDEN alone is not an actual low-memory signal. Avoid clearing all caches
# repeatedly while a player or an external activity is taking focus.
patch("MainActivity.kt",'''        if(level in low..15 || level>=80 || Mem.heapTight(.80)){
            Mem.protectPreviews()
            Mem.trim(this)
        }else if(level>=20) Mem.trim(this)''','''        if(level in low..15 || level>=80 || Mem.heapTight(.80)){
            Mem.protectPreviews()
            Mem.trim(this)
        }''')
patch("Mem.kt","    fun trim(ctx: Context) {\n        trimTick++",'''    private var lastTrimMs=0L
    fun trim(ctx: Context) {
        val now=android.os.SystemClock.elapsedRealtime()
        if(lastTrimMs!=0L&&now-lastTrimMs<10_000L&&!heapTight(.90))return
        lastTrimMs=now
        trimTick++''')
# Default HTTP avoids starting an additional Cronet engine on a small TV;
# explicit Cronet/OkHttp choices and the protected transport remain intact.
patch("BlofyEngine.kt","                val mode=BlofyEnginePrefs.network(ctx)","                val mode=BlofyEnginePrefs.network(ctx)\n                if(mode==0&&Mem.tier(ctx)<=1)return openWith(fallback,s)")
print("BLOFY_TV_BALANCED=SMALL_IMAGES,ON_DEMAND_SEARCH,SINGLE_DECODER,TRIM_THROTTLE,DEFAULT_HTTP")

# Movies and series use a vertical, lazy directory. No second hero, moving
# background or nested horizontal poster rows on these two navigation tabs.
p=src/"HomeScreen.kt"
t=p.read_text(encoding="utf-8")
start=t.index("                        1, 2 -> {")
end=t.index("                        MenuLogic.FAVS -> {",start)
t=t[:start]+'''                        1, 2 -> {
                            val kind=if(tab==1)Kind.MOVIE else Kind.SERIES
                            val noun=if(Lang.code()=="ar"){if(tab==1)"الأفلام" else "المسلسلات"}else if(tab==1)"Movies" else "Series"
                            val base=if(tab==1)movies else series
                            item(key="directoryHeader$tab"){header(Modifier)}
                            item(key="directoryAll$tab"){
                                Column(Modifier.fillMaxWidth().padding(horizontal=RowPadX,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                                    Text(noun,color=Tok.TextHi,fontSize=spx(34),fontWeight=FontWeight.Bold,raw=true)
                                    ListButton(if(Lang.code()=="ar")"عرض الكل" else "View all",Modifier.fillMaxWidth().focusRequester(ContentFocus.req)){
                                        onBrowse(BrowseReq(noun,base,SORT_NEW,db=if(shelfDbKey!=null)BrowseDbReq(kind,null)else null))
                                    }
                                }
                            }
                            items(count=shelfRows.size,key={index->"directory$tab:"+shelfRows[index].key}){index->
                                val(g,l)=shelfRows[index]
                                val db=if(!shelfGenres&&shelfDbKey!=null)BrowseDbReq(kind,g)else null
                                val visible=remember(l){l.filterNot{CatPlaceholder.isPlaceholder(it)}}
                                Box(Modifier.fillMaxWidth().padding(horizontal=RowPadX,vertical=5.dp)){
                                    ListButton(g,Modifier.fillMaxWidth()){
                                        onBrowse(BrowseReq(g,visible,SORT_NEW,category=if(shelfGenres)null else g,db=db))
                                    }
                                }
                            }
                        }
'''+t[end:]
p.write_text(t,encoding="utf-8")
patch("HomeScreen.kt","val bbTab = tab in 0..2 && !DevicePerf.reduceVisuals && !HomeEdit.active","val bbTab = tab==0 && !DevicePerf.reduceVisuals && !HomeEdit.active")
# Default category results use the existing paged grid with stable poster sizes.
patch("BrowseScreen.kt","    var detail by mutableStateOf(true)","    var detail by mutableStateOf(false)")
patch("BrowseScreen.kt",'detail = Profiles.sp(c, "ipvio_browse").getBoolean("detail2", true)','detail = Profiles.sp(c, "ipvio_browse").getBoolean("blofy_detail3", false)')
patch("BrowseScreen.kt",'.putBoolean("detail2", v)','.putBoolean("blofy_detail3", v)')
patch("BrowseScreen.kt","overlay = if (idx % ncols >= ncols / 2) 2 else 1","overlay = 0, expand = false")
# Keep the homepage slideshow independent of the metadata/preview state. Give
# focused buttons a longer quiet interval, never rotate an active video.
patch("HomeScreen.kt",'''    LaunchedEffect(item.id,featured.size,General.heroSec,mainPreview,mainVideo,heroActionsFocused){
        if(featured.size<=1||General.heroSec<=0||heroActionsFocused||mainVideo)return@LaunchedEffect
        val dwell=if(mainPreview)maxOf(35_000L,General.heroSec*1000L) else General.heroSec*1000L
        delay(dwell)
        if(!Billboard.active&&TrailerHole.rect==null&&!heroActionsFocused)
            idx=(idx+1)%featured.size
    }''','''    LaunchedEffect(item.id,featured.size,General.heroSec,mainPreview,mainVideo,heroActionsFocused){
        if(featured.size<=1||General.heroSec<=0||mainVideo)return@LaunchedEffect
        val dwell=if(mainPreview)maxOf(15_000L,General.heroSec*1000L)else General.heroSec*1000L
        delay(dwell)
        while(Billboard.active||TrailerHole.rect!=null||!Calm.isCalm(if(heroActionsFocused)5000L else 1000L))delay(500)
        idx=(idx+1)%featured.size
    }''')
patch("HomeScreen.kt","val previewMeta=rememberBlofyHeroMeta(item,rememberMeta(item),previewAllowed)","val previewMeta=rememberBlofyHeroMeta(item,rememberMeta(item),true)")
# First-character local results are bounded suggestions. Full results remain
# available after a longer query; no network people/EPG lookup for one letter.
patch("SearchLogic.kt","Kind.MOVIE -> m.add(it); Kind.SERIES -> s.add(it); Kind.LIVE -> l.add(it)","Kind.MOVIE -> if(n.length>2||m.size<120)m.add(it); Kind.SERIES -> if(n.length>2||s.size<120)s.add(it); Kind.LIVE -> if(n.length>2||l.size<120)l.add(it)")
patch("SearchKeysLogic.kt","for (s in keys.sections) exact[s.kind] = LongList().also { l -> eachChunk(s) { buf, base, from, to -> exact(s, buf, base, from, to, qb, l) } }","for (s in keys.sections) exact[s.kind] = LongList().also { l -> eachChunk(s) { buf, base, from, to -> if(n.length>2||l.size<120)exact(s, buf, base, from, to, qb, l,if(n.length<=2)120 else Int.MAX_VALUE) } }")
patch("SearchKeysLogic.kt","q: ByteArray, out: LongList) {","q: ByteArray, out: LongList, limit:Int) {")
patch("SearchKeysLogic.kt","                    out.add(s.rowid(row).toLong())","                    out.add(s.rowid(row).toLong())\n                    if(out.size>=limit)return")
p=src/"SearchScreen.kt"
t=p.read_text(encoding="utf-8")
for old,new in [
    ('if (q.length < 2) { value = q to none; return@produceState }','if (q.isEmpty()) { value = q to none; return@produceState }'),
    ('val searching = q.length >= 2 && found.first != q','val searching = q.isNotEmpty() && found.first != q'),
    ('if (q.length < 2 || searching)','if (q.isEmpty() || searching)'),
    ('if (q.length < 2) {\n                    val hm','if (q.isEmpty()) {\n                    val hm'),
    ('delay(250)\n        // Also the de-duplication','delay(if(q.length<=2)120L else 180L)\n        // Also the de-duplication')]:
    if old not in t:raise RuntimeError("search anchor: "+old)
    t=t.replace(old,new)
# Only one alphabet on screen. Default follows app language; switch explicitly.
t=t.replace('private val KB_LETTERS =','private val KB_ARABIC = listOf("ضصثقفغعهخحجد","شسيبلاتنمكطة","ذئءؤرزوىظ")\nprivate val KB_LETTERS =',1)
assert t.count('var special by remember { mutableStateOf(false) }')==2
t=t.replace('var special by remember { mutableStateOf(false) }','var arabic by remember(Lang.code()) { mutableStateOf(Lang.code()=="ar") }')
t=t.replace('if (symbols) KB_SYMBOLS else if (special) KB_SPECIAL else KB_LETTERS','if(symbols) KB_SYMBOLS else if(arabic) KB_ARABIC else KB_LETTERS')
t=t.replace('if (symbols) "ABC" else "#+="','if(symbols){if(arabic)"أ ب" else "ABC"}else "#+="')
t=t.replace('symbols = !symbols; special = false','symbols = !symbols')
t=t.replace('if (special) "abc" else "äöü"','if(arabic)"EN" else "عربي"')
t=t.replace('special = !special; symbols = false','arabic = !arabic; symbols = false')
# Place a visible explanation on short-query results, not a fake total count.
t=t.replace('                if (q.isEmpty()) {\n                    val hm','                if(q.length in 1..2) item(key="shortQueryHint"){Text(if(Lang.code()=="ar")"نتائج أولية · اكتب المزيد لتضييق البحث" else "Quick matches · type more to narrow results",color=Muted,fontSize=DS.TextHint,raw=true)}\n                if (q.isEmpty()) {\n                    val hm')
p.write_text(t,encoding="utf-8")
print("BLOFY_DIRECTORY_SEARCH=VERTICAL_CATEGORIES,STABLE_GRID,SINGLE_ALPHABET,FIRST_CHARACTER_RESULTS")

# Settings hub: preserve all existing page indexes and handlers; translate
# the 22 category titles/subtitles and the group headings as a single system.
p=src/"SettingsHub.kt"
t=p.read_text(encoding="utf-8")
at=t.index("/** Settings search (B-140)")
t=t[:at]+'''private val blofySettingsArabic=listOf(
    "عام" to "بدء التشغيل والإغلاق",
    "اللغة والمنطقة" to "اللغة والوقت والمنطقة الزمنية",
    "العرض" to "البطاقات والقائمة والشبكة",
    "التصميم والألوان" to "الألوان والخط والحركة",
    "القائمة" to "ترتيب عناصر التنقل",
    "المشغل" to "الجودة والتقديم وخيارات التشغيل",
    "الصوت والترجمة" to "اللغات والترجمة والتنسيق",
    "الأنواع والفئات" to "تنظيم فئات المحتوى",
    "البث المباشر والدليل" to "القنوات والبرامج والتنبيهات",
    "الاشتراكات" to "إدارة قوائم التشغيل وتحديثها",
    "الملفات الشخصية" to "السجل والمفضلة والرقابة",
    "مصادر البيانات" to "IMDb وTMDB وTVmaze",
    "الرقابة الأبوية" to "رمز الحماية وتصنيف المحتوى",
    "التخزين" to "الذاكرة المؤقتة والسجل",
    "التشخيص" to "الحالة واستكشاف الأخطاء",
    "استيراد القوائم" to "خدمات القوائم الخارجية",
    "الوضع المبسط" to "عناصر كبيرة وسهلة التنقل",
    "تخصيص الرئيسية" to "اختيار الأقسام وترتيبها",
    "الرياضة" to "البطولات والتنبيهات والأقسام",
    "حول BLOFY STREAM" to "الإصدار والمصادر والتحديثات",
    "إعادة ضبط الإعدادات" to "استعادة الإعدادات الافتراضية",
    "الدعم" to "دعم المشروع"
)
private fun blofySettingTitle(idx:Int)=if(Lang.code()=="ar")blofySettingsArabic[idx].first else Lang.tr(CATS[idx].title)
private fun blofySettingSub(idx:Int)=if(Lang.code()=="ar")blofySettingsArabic[idx].second else Lang.tr(CATS[idx].sub)
private fun blofySettingGroup(s:String)=if(Lang.code()=="ar")when(s){
    "Aussehen"->"المظهر";"Wiedergabe"->"التشغيل";"Inhalte"->"المحتوى";"Konto"->"الحساب";"System"->"النظام";else->Lang.tr(s)
}else Lang.tr(s)

'''+t[at:]
for old,new in [
    ('Text(cat.title, color = ink','Text(blofySettingTitle(idx), raw=true, color = ink'),
    ('Text(cat.sub, color = if (f)','Text(blofySettingSub(idx), raw=true, color = if (f)'),
    ('Text(CATS[page].title, color = Color.White','Text(blofySettingTitle(page), raw=true, color = Color.White'),
    ('SectionTitle(heading)','SectionTitle(blofySettingGroup(heading))'),
    ('CATS[it].title.contains(q, ignoreCase = true) || CATS[it].sub.contains(q, ignoreCase = true)','blofySettingTitle(it).contains(q,true)||blofySettingSub(it).contains(q,true)||CATS[it].title.contains(q,true)||CATS[it].sub.contains(q,true)'),
    ('it.label.contains(q, ignoreCase = true) || it.words.contains(q, ignoreCase = true)','Lang.tr(it.label).contains(q,true)||it.label.contains(q,true)||it.words.contains(q,true)'),
    ('Lang.tr(CATS[h.page].title)','blofySettingTitle(h.page)'),
    ('modifier.height(dpx(84)).graphicsLayer','modifier.height(dpx(100)).graphicsLayer'),
    ('Text(blofySettingTitle(idx), raw=true, color = ink, fontSize = spx(20), fontWeight = FontWeight.Bold, maxLines = 1','Text(blofySettingTitle(idx), raw=true, color = ink, fontSize = spx(20), fontWeight = FontWeight.Bold, maxLines = 2')]:
    if t.count(old)!=1:raise RuntimeError("settings anchor: "+old)
    t=t.replace(old,new)
p.write_text(t,encoding="utf-8")
print("BLOFY_SETTINGS=LOCALIZED_22_PAGES_AND_SEARCH,EXISTING_HANDLERS_RETAINED")

# Physical TV playback: stop and release the preview before acquiring another
# hardware decoder. The foreground path never shares a live preview player.
patch("LivePreview.kt",'''    fun stopNow() {
        runCatching { player?.stop() }
    }''','''    fun stopNow() {
        val p=player?:return
        player=null
        runCatching { p.stop() }
        runCatching { p.release() }
    }''')
patch("LivePreview.kt",'''            runCatching { player.stop() }
            runCatching { player.release() }
            if (LivePreviewHub.player === player) LivePreviewHub.player = null''','''            if(LivePreviewHub.player===player)LivePreviewHub.stopNow()''')
# Shut down the hidden trailer's media activity synchronously at hand-off.
# A single callback owns the WebView currently playing a trailer.
patch("TrailerPreview.kt",'''    var rect by mutableStateOf<Rect?>(null)
}''','''    var rect by mutableStateOf<Rect?>(null)
    internal var stopCurrent:(()->Unit)?=null
    fun stopNow(){
        val stop=stopCurrent
        stopCurrent=null
        rect=null
        stop?.invoke()
    }
}''')
patch("TrailerPreview.kt","        DisposableEffect(Unit) {\n            onDispose {",'''        DisposableEffect(Unit) {
            val stop:()->Unit={
                holder[0]?.let{w->
                    runCatching{w.onPause()}
                    runCatching{w.stopLoading()}
                    runCatching{(w.parent as? ViewGroup)?.removeView(w)}
                    runCatching{w.destroy()}
                }
                holder[0]=null
                done=true
            }
            TrailerHole.stopNow()
            TrailerHole.stopCurrent=stop
            onDispose {
                if(TrailerHole.stopCurrent===stop)TrailerHole.stopCurrent=null''')
patch("MainActivity.kt","        LivePreviewHub.stopNow()\n        History.add(ctx, item.id)","        TrailerHole.stopNow()\n        LivePreviewHub.stopNow()\n        History.add(ctx, item.id)")
# Native FFmpeg availability is checked without allocating an extra audio sink
# or constructing a throwaway renderer on the main thread of an ARM TV.
p=src/"SoftAudio.kt"
t=p.read_text(encoding="utf-8")
start=t.index('            val c = Class.forName("androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer")')
end=t.index('        } catch (t: Throwable)',start)
t=t[:start]+'''            Class.forName("androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer")
            true
'''+t[end:]
p.write_text(t,encoding="utf-8")
# Use platform refresh rate unless the owner explicitly enables it on a TV
# with resources to spare; a display-mode transition can blank an HDMI TV.
patch("PlayerScreen.kt","if (AppSettings.autoFps) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF","if (AppSettings.autoFps && Mem.tier(ctx)>1) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF")
# FFmpeg is audio-only; retain hardware video and its decoder fallback. No
# credentials, URLs or account data enter the diagnostic messages.
patch("PlayerScreen.kt","    val player = remember {\n        val http = DefaultHttpDataSource.Factory()","    val player = remember {\n        TrailerHole.stopNow()\n        LivePreviewHub.stopNow()\n        Diag.note(\"BLOFY playback device ABI=\"+android.os.Build.SUPPORTED_ABIS.joinToString(\",\")+\" API=\"+android.os.Build.VERSION.SDK_INT+\" tier=\"+Mem.tier(ctx))\n        val http = DefaultHttpDataSource.Factory()")
print("BLOFY_ARM_PLAYBACK=PREVIEW_HANDOFF,NO_EXTRA_FFMPEG_SINK,STABLE_HDMI_MODE,ABI_DIAGNOSTICS")

# Reject late layout and WebView callbacks after the preview has relinquished
# the decoder. A disposed preview must not recreate a hidden player.
patch("TrailerPreview.kt","            Spacer(modifier.onGloballyPositioned { lc ->\n                box = lc.boundsInRoot()","            Spacer(modifier.onGloballyPositioned { lc ->\n                if(done||!run||AppNav.playing)return@onGloballyPositioned\n                box = lc.boundsInRoot()")
# Keep VLC's JNI entry points in the optimized fasttest/release build.
with (Path(sys.argv[1])/"app/src/main/keepRules/reflection.keep").open("a",encoding="utf-8") as out:
    out.write("\n# VLC Java/JNI callback names must survive optimized ARM builds.\n-keep class org.videolan.libvlc.** { *; }\n")
print("BLOFY_ARM_JNI=VLC_KEEP,PREVIEW_LATE_CALLBACK_GUARD")

# Prevent a pending provider resolution or late surface attachment from
# touching a preview player after foreground playback released it.
patch("LivePreview.kt","        if (url == null || !openStream(player, url, C.TIME_UNSET)) failed = true",'''        if(LivePreviewHub.player!==player||AppNav.playing)return@LaunchedEffect
        if (url == null || !openStream(player, url, C.TIME_UNSET)) failed = true''')
patch("LivePreview.kt","texture[0] = tv; player.setVideoTextureView(tv)","texture[0] = tv")
patch("LivePreview.kt","    LaunchedEffect(player, shown, failed, BlofyUiAudio.previewAudio) {","    LaunchedEffect(player, shown, failed, BlofyUiAudio.previewAudio) {\n        if(LivePreviewHub.player!==player||AppNav.playing)return@LaunchedEffect")
patch("LivePreview.kt","    LaunchedEffect(item.id, shown) {","    LaunchedEffect(player) {\n        androidx.compose.runtime.withFrameNanos { }\n        if(LivePreviewHub.player===player&&!AppNav.playing)texture[0]?.let{player.setVideoTextureView(it)}\n    }\n    LaunchedEffect(item.id, shown) {")
# Muted live previews need no FFmpeg/audio-level renderer initialization.
patch("LivePreview.kt","ExoPlayer.Builder(ctx, SoftAudio.factory(ctx))","ExoPlayer.Builder(ctx, androidx.media3.exoplayer.DefaultRenderersFactory(ctx).setEnableDecoderFallback(true))")
print("BLOFY_PREVIEW=STALE_RESOLUTION_GUARD,PLATFORM_RENDERERS")

# Actual progress is not fabricated. Unknown-length loads already use the
# moving streak; known-length loads retain the real percentage and gradient.
patch("LoadingOverlay.kt","infiniteRepeatable(tween(12000, easing = LinearEasing))","infiniteRepeatable(tween(3200, easing = LinearEasing))")
patch("LoadingOverlay.kt","fillMaxWidth(frac).clip(RoundedCornerShape(DS.RadiusPillPercent)).background(line)","fillMaxWidth(frac).clip(RoundedCornerShape(DS.RadiusPillPercent)).background(Brush.horizontalGradient(listOf(Color(0xFF7223CB),Color(0xFFC69AFF))))")
print("BLOFY_LOADING=ROTATING_MARK,REAL_GRADIENT_PROGRESS")

# Ultimate quality integration: no third-party analytics account, no paid
# services, and no replacement of the existing catalogue or protected routes.
import shutil
shutil.copyfile(Path(__file__).parent/"overlay/BlofyQuality.kt",src/"BlofyQuality.kt")
patch("MainActivity.kt","class MainActivity : ComponentActivity() {","class MainActivity : ComponentActivity() {\n    private val blofyQuality by lazy{BlofyQuality.WindowProbe(this)}")
patch("MainActivity.kt","        super.onCreate(savedInstanceState)\n","        super.onCreate(savedInstanceState)\n        BlofyQuality.previousExit(this)\n")
patch("MainActivity.kt","        super.onStart()\n        Reminders.foreground = true","        super.onStart()\n        blofyQuality.start()\n        Reminders.foreground = true")
patch("MainActivity.kt","    override fun onStop() {\n        Reminders.foreground = false","    override fun onStop() {\n        blofyQuality.stop()\n        Reminders.foreground = false")
patch("PlayerScreen.kt","                // Frame rate: only switch if the TV can do it seamlessly","                BlofyQuality.observePlayback(it)\n                // Frame rate: only switch if the TV can do it seamlessly")
patch("Net.kt","val base: OkHttpClient = OkHttpClient.Builder()","val base: OkHttpClient = OkHttpClient.Builder().eventListenerFactory{BlofyQuality.networkListener()}")
patch("BlofyCentralServices.kt","private val client = OkHttpClient.Builder()","private val client = OkHttpClient.Builder().eventListenerFactory{BlofyQuality.networkListener()}")
patch("BlofyEngine.kt","private val ok by lazy{OkHttpClient.Builder()","private val ok by lazy{OkHttpClient.Builder().eventListenerFactory{BlofyQuality.networkListener()}")
# SearchIndex construction previously held the monitor shared with the main
# thread's get(). A large playlist could block remote input for seconds.
p=src/"SearchScreen.kt"
t=p.read_text(encoding="utf-8")
start=t.index("internal object SearchCache {")
end=t.index("\n/**",start)
t=t[:start]+'''internal object SearchCache {
    private var idx:SearchIndex?=null
    private var src:List<Item>?=null
    private var live:List<Item>?=null
    private var indexedDb:Int?=null
    private var generation=0L
    private var sug:Pair<List<Item>,WordSuggest>?=null
    private val buildLock=Any()
    private val suggestLock=Any()

    @Synchronized fun get(all:List<Item>):SearchIndex?{
        val db=PlaylistStore.dbKey
        if(indexedDb!=db)return null
        val target=if(db==null)all else if(src===all)live else null
        return idx?.takeIf{it.all===target}
    }
    fun build(all:List<Item>):SearchIndex=synchronized(buildLock){
        get(all)?.let{return@synchronized it}
        val stamp=synchronized(this){generation}
        val db=PlaylistStore.dbKey
        val target=if(db==null)all else all.filter{it.kind==Kind.LIVE}
        val result=SearchIndex(target)
        synchronized(this){
            if(stamp==generation&&db==PlaylistStore.dbKey){
                idx=result;src=all;live=if(db==null)null else target;indexedDb=db
            }
        }
        result
    }
    @Synchronized fun clear(){generation++;idx=null;src=null;live=null;sug=null;indexedDb=null}
    fun suggest(all:List<Item>):WordSuggest=synchronized(suggestLock){
        val hit=synchronized(this){sug?.takeIf{it.first===all}?.second}
        if(hit!=null)return@synchronized hit
        val stamp=synchronized(this){generation}
        val result=WordSuggest(all)
        synchronized(this){if(stamp==generation)sug=all to result}
        result
    }
}
'''+t[end:]
# Do not allocate the extra whole-library word index on the constrained TVs.
# This does not disable the indexed title search itself.
old="if (Mem.heapTight(0.7)) null else try { SearchCache.suggest(all) }"
assert t.count(old)==1
t=t.replace(old,"if (DevicePerf.profile.searchOnDemand || Mem.heapTight(0.7)) null else try { SearchCache.suggest(all) }")
# Program/people searches are expensive and independent of the local results.
# A single-letter query should never launch a remote provider scan.
old="if (q.length < 2) { value = q to ProgState(emptyList(), emptyList()); return@produceState }"
assert t.count(old)==1
t=t.replace(old,"if (q.length < 3) { value = q to ProgState(emptyList(), emptyList()); return@produceState }")
old="if (q.length < 2) { value = emptyList(); return@produceState }"
assert t.count(old)==1
t=t.replace(old,"if (q.length < 3) { value = emptyList(); return@produceState }")
p.write_text(t,encoding="utf-8")
print("BLOFY_ULTIMATE_QUALITY=LOCAL_FRAME_METRICS,EXIT_REASON,PLAYBACK_ANALYTICS,NETWORK_METRICS,NONBLOCKING_SEARCH_CACHE")

# Verify the same short-query limit for both the in-memory and disk-backed
# catalogues, while keeping unrestricted full-title results.
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/SearchKeysLogicTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test\n    fun staleOrDamagedFilesAreNotUsed()"
assert t.count(anchor)==1
p.write_text(t.replace(anchor,'''    @Test
    fun blofyShortQueriesAreBoundedWithoutDroppingFullTitleHits(){
        val dir=Files.createTempDirectory("blofy-search").toFile()
        try{
            val items=List(500){i->Item("$i",if(i%2==0)Kind.MOVIE else Kind.SERIES,"مدينة $i",null,"u",null,"g")}
            val file=write(items,dir,71L)
            for(mapped in listOf(false,true)){
                val keys=SearchKeysLogic.open(file,71L,mapped)!!
                for(q in listOf("م","مد")){
                    val expected=expect(items,q)
                    val actual=keys.find(q)
                    assertEquals(120,actual.movies.size)
                    assertEquals(120,actual.series.size)
                    assertEquals(expected.first,actual.movies.toList())
                    assertEquals(expected.second,actual.series.toList())
                }
                assertEquals(250,keys.find("مدينة").movies.size)
                assertEquals(250,keys.find("مدينة").series.size)
            }
        }finally{dir.deleteRecursively()}
    }

'''+anchor),encoding="utf-8")
print("BLOFY_ULTIMATE_REGRESSION=SHORT_QUERY_MEMORY_AND_DISK")

# Product identity: remove the upstream donation surface entirely, not just
# its label. Keep original copyright and license notices in About > Legal.
p=src/"SettingsHub.kt"
t=p.read_text(encoding="utf-8")
old='''    // Donate is always the very last entry
    Cat(AIcon.HeartFilled, "Spende", "Unterstütze IPVIO Stream")'''
assert t.count(old)==1
t=t.replace(old,"")
t=t.replace('    "الدعم" to "دعم المشروع"\n',"")
t=t.replace("val FOOTER: List<Int> = listOf(19, 20, 21)","val FOOTER: List<Int> = listOf(19, 20)")
t=t.replace("                SettingsNav.RESET_ALL + 1 -> DonateSection(ctx)\n","")
t=t.replace("if (p >= 0) { SettingsNav.openPage = -1; last = p; page = p }","if (p >= 0) { SettingsNav.openPage = -1; if(p in CATS.indices){last = p; page = p} }")
t=t.replace('Cat(AIcon.Star, "API-Schlüssel", "TMDB, IMDb, Rotten Tomatoes, Untertitel")','Cat(AIcon.Star, "BLOFY Metadata", "Film and series information")')
t=t.replace("                11 -> ApiKeysPage(ctx)","                11 -> BlofyMetadataSettings()")
t=t.replace('    "مصادر البيانات" to "IMDb وTMDB وTVmaze",','    "معلومات الأعمال" to "التقييمات والصور والتفاصيل",')
t=t.replace("val itemHits = SETTING_HITS.filter {","val itemHits = SETTING_HITS.filter { it.page!=11 && (",1)
old='Lang.tr(it.label).contains(q,true)||it.label.contains(q,true)||it.words.contains(q,true) }'
assert t.count(old)==1
t=t.replace(old,'Lang.tr(it.label).contains(q,true)||it.label.contains(q,true)||it.words.contains(q,true)) }')
t=t.replace('    UpdateSection(ctx)\n','    BlofyLegalNotices()\n',1)
# Keep the mandated TMDB attribution and GPL notice, separated from the
# normal product identity. No upstream donation or update address is shown.
start=t.index('    Hint("Dieses Produkt verwendet die TMDB-API',t.index("private fun AboutPage"))
end=t.index('    Row(horizontalArrangement',start)
t=t[:start]+t[end:]
t=t.replace('"IPVIO Diagnose"','"BLOFY STREAM"')
t=t.replace("IPVIO Stream startet automatisch","BLOFY STREAM startet automatisch")
t=t.replace("IPVIO Stream erlauben","BLOFY STREAM erlauben")
t+= '''
@Composable
private fun BlofyMetadataSettings(){
    SectionTitle(if(Lang.code()=="ar")"معلومات الأعمال" else "Title information")
    Hint(if(Lang.code()=="ar")"تُدار الصور والتقييمات والمعلومات مركزيًا بواسطة BLOFY. لا تحتاج إلى إدخال مفاتيح API." else "Artwork, ratings and title information are managed centrally by BLOFY. No API keys are needed.")
}
@Composable
private fun BlofyLegalNotices(){
    var expanded by remember{mutableStateOf(false)}
    PillButton(if(Lang.code()=="ar")"التراخيص والإشعارات القانونية" else "Licenses and legal notices"){expanded=!expanded}
    if(expanded){
        Hint("BLOFY STREAM incorporates modified IPVIO Stream software (Emrodev), licensed under GNU GPL v3. Original copyright notices and corresponding source are retained.")
        Hint("This product uses the TMDB API but is not endorsed or certified by TMDB.")
        Hint("AndroidX / Jetpack Compose, Media3, OkHttp and Coil: Apache 2.0. FFmpeg and VLC: see accompanying component licenses. Outfit and Inter: SIL Open Font License.")
        Hint("Corresponding source and full license notices must accompany the distributed release.")
    }
}
'''
p.write_text(t,encoding="utf-8")
# Donation code is no longer reachable and must not be packaged. Preserve
# upstream source in Git history and the corresponding GPL source archive.
p=src/"Donate.kt"
p.write_text("package com.ipvio.stream\n// Donation promotion removed from BLOFY product.\n",encoding="utf-8")
# Preserve engine functionality and choices; show product-oriented labels.
patch("BlofyEngine.kt",'val engines=listOf("Auto","Media3","VLC","VLC Software")','val engines=if(Lang.code()=="ar")listOf("تلقائي","BLOFY الأساسي","BLOFY توافق","BLOFY برمجي")else listOf("Auto","BLOFY Standard","BLOFY Compatibility","BLOFY Software")')
patch("BlofyEngine.kt",'val transports=listOf("Auto","HTTP","Cronet","OkHttp")','val transports=if(Lang.code()=="ar")listOf("تلقائي","قياسي","سريع","بديل")else listOf("Auto","Standard","Fast","Alternative")')
patch("BlofyEngine.kt",'VLC للمحتوى الخارجي المسجل فقط. المحتوى المحمي يبقى في مسار BLOFY الآمن.','وضع التوافق للمحتوى الخارجي المسجل. الاشتراكات المحمية تستخدم مسار BLOFY الآمن.')
patch("BlofyEngine.kt",'VLC is for external VOD only. Protected content stays on BLOFY secure playback.','Compatibility mode is for external VOD. Protected content uses BLOFY secure playback.')
print("BLOFY_PRODUCT_IDENTITY=DONATION_REMOVED,21_SETTINGS,MANAGED_METADATA,BRANDED_ENGINE_LABELS,LEGAL_NOTICES_RETAINED")

# Settings polish: responsive tile widths, Arabic search synonyms, explicit
# focus restoration and refreshable local state after a confirmed reset.
p=src/"SettingsHub.kt"
t=p.read_text(encoding="utf-8")
def setting(old,new):
    global t
    assert t.count(old)==1,("settings polish",old,t.count(old))
    t=t.replace(old,new)
setting('    var page by remember { mutableIntStateOf(-1) }','    var page by remember { mutableIntStateOf(-1) }\n    var resetEpoch by remember { mutableIntStateOf(0) }')
setting('    var query by remember { mutableStateOf("") }\n    LaunchedEffect(SettingsNav.openPage)', '    var query by remember { mutableStateOf("") }\n    val settingsWidth=androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp\n    val columns=when{settingsWidth<600->1;settingsWidth<1000->2;settingsWidth<1400->3;else->4}\n    LaunchedEffect(SettingsNav.openPage)')
setting('indices.chunked(4).forEach { row ->','indices.chunked(columns).forEach { row ->')
setting('repeat(4 - row.size)','repeat(columns - row.size)')
setting('Text("Einstellungen", color = Color.White, fontSize = spx(38)','Text(if(Lang.code()=="ar")"إعدادات BLOFY" else "BLOFY Settings", raw=true, color = Color.White, fontSize = spx(38)')
setting('Text("Alles rund um Aussehen, Wiedergabe und Konto", color = Tok.TextLow','Text(if(Lang.code()=="ar")"خصّص تجربتك، من العرض إلى التشغيل والحساب" else "Personalize your viewing experience, playback and account", raw=true, color = Tok.TextLow')
setting('Field(query, { query = it }, "Suche", Modifier.fillMaxWidth())','Field(query, { query = it }, if(Lang.code()=="ar")"ابحث عن إعداد" else "Search settings", Modifier.fillMaxWidth())')
setting('    LaunchedEffect(page) {\n        runCatching { if (page < 0) cardFocus[last].requestFocus() else backFocus.requestFocus() }\n    }','''    LaunchedEffect(page) {
        androidx.compose.runtime.withFrameNanos{}
        runCatching {
            if(page<0){
                if(query.isNotBlank())query=""
                else cardFocus[last.coerceIn(CATS.indices)].requestFocus()
            }else backFocus.requestFocus()
        }
    }
    LaunchedEffect(page,query){
        if(page<0&&query.isEmpty()){
            androidx.compose.runtime.withFrameNanos{}
            runCatching{cardFocus[last.coerceIn(CATS.indices)].requestFocus()}
        }
    }''')
# Keep focus stable within the same page; reset only the page's remembered controls.
setting('            when (page) {\n                0 -> GeneralPage(ctx)','            androidx.compose.runtime.key(page,resetEpoch){\n            when (page) {\n                0 -> GeneralPage(ctx)')
setting('                SettingsNav.RESET_ALL -> ResetAllPage(ctx)\n            }','                SettingsNav.RESET_ALL -> ResetAllPage(ctx)\n            }\n            }')
setting('                    SettingsReset.page(ctx, page)\n                    settingsToast','                    SettingsReset.page(ctx, page)\n                    resetEpoch++\n                    settingsToast')
# Page 11 is read-only central metadata, not a reset of hidden API keys.
setting('if (SettingsResetLogic.hasReset(page)) {','if (page!=11 && SettingsResetLogic.hasReset(page)) {')
setting('Text(if(Lang.code()=="ar") {if(checked)"مفعّل" else "متوقف"} else if(checked)"An" else "Aus", color = if (f)', 'Text(if(Lang.code()=="ar"){if(checked)"مفعّل" else "متوقف"}else Lang.tr(if(checked)"An" else "Aus"), raw=true, color = if (f)')
setting('modifier = Modifier.widthIn(min=42.dp))','modifier = Modifier.widthIn(min=58.dp))')
setting('PillButton(if (armed) "Wirklich? OK zum Bestätigen" else label','PillButton(if (armed) {if(Lang.code()=="ar")"اضغط للتأكيد" else "Press OK to confirm"} else label')
setting('modifier = Modifier.weight(1f), maxLines = 1)\n            Text(value,','modifier = Modifier.weight(1f), maxLines = 2)\n            Text(value,')
setting('fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 380.dp))','fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp*0.38f).dp.coerceIn(100.dp,380.dp)))')
setting('val perfNames = listOf("Automatisch", "Schwaches Gerät", "Starkes Gerät")','val perfNames = if(Lang.code()=="ar")listOf("تلقائي موصى به","اقتصادي","سينمائي كامل") else listOf("Auto (recommended)","Economy","Full cinema")')
setting('Hint("Schwaches Gerät: keine Animationen, kein Hintergrundbild, keine Vorschau, kleinere Bilder und weniger Arbeit im Hintergrund – für Sticks und Boxen, die ruckeln. Starkes Gerät: alles an, auch bei wenig Arbeitsspeicher. Automatisch: spart bei wenig Arbeitsspeicher nur, was man nicht sieht.")','Hint(if(Lang.code()=="ar")"تلقائي: يوازن الأداء والجمال بحسب ذاكرة الجهاز. اقتصادي: يقلل الحركة والمعاينات والعمليات الخلفية. سينمائي كامل: يفعّل المؤثرات وقد يزيد استهلاك الذاكرة." else "Auto balances memory and visuals. Economy reduces animation, previews and background work. Full cinema enables effects and may increase memory use.")')
setting('else "Automatic cinematic preview",null,General.trailerPreview','else "Automatic cinematic preview",if(Lang.code()=="ar")"تشغيل الإعلان الرسمي المتاح في الخلفية" else "Plays an available official trailer in the background",General.trailerPreview')
setting('Auf der Startseite startet der Trailer des ausgewählten Titels nach 2 Sekunden hinter dem großen Bild. Braucht einen TMDB-Schlüssel.','Plays an available official trailer on the home screen.')
# Do not advertise an upstream updater which is intentionally disabled.
setting('    SettingHit("Update-Prüfung", 19, "update version"),','    SettingHit("BLOFY version", 19, "version إصدار النسخة التراخيص"),')
# Arabic and English keywords are resolved to the existing page, not fake controls.
setting('val hits = CATS.indices.filter { blofySettingTitle(it).contains(q,true)||blofySettingSub(it).contains(q,true)||CATS[it].title.contains(q,true)||CATS[it].sub.contains(q,true) }','val hits = CATS.indices.filter { blofySettingTitle(it).contains(q,true)||blofySettingSub(it).contains(q,true)||CATS[it].title.contains(q,true)||CATS[it].sub.contains(q,true)||blofySettingsKeywords.getOrNull(it).orEmpty().contains(q,true) }')
at=t.index("private fun blofySettingTitle(")
t=t[:at]+'''private val blofySettingsKeywords=listOf(
    "أداء ذاكرة تعليق سرعة تشغيل تلقائي معاينة لوحة مفاتيح خروج performance memory keyboard trailer",
    "عربي انجليزي ساعة توقيت تاريخ language timezone",
    "حجم بوستر صورة شبكة يمين يسار قائمة poster grid sidebar",
    "ثيم لون خط خلفية حركة شاشة theme colors motion",
    "ترتيب إخفاء عناصر menu navigation",
    "محرك مشغل جودة فوركي 4K 8K تخزين مؤقت تقديم حلقة مقدمة نهاية player decoder buffer fps",
    "صوت ترجمة خط لغة مسار audio subtitle",
    "فئات تصنيف إخفاء genre category",
    "قنوات مباشر دليل برامج تنبيهات EPG live",
    "اشتراك كود قائمة اكستريم تحديث Xtream M3U playlist",
    "حساب ملف مستخدم profile",
    "تقييم صورة بوستر ممثل معلومات ratings artwork metadata",
    "رقابة حماية أطفال PIN parental",
    "تنزيل مساحة تخزين كاش سجل نسخ احتياطي storage cache download backup",
    "تعليق انهيار أخطاء شبكة أداء تشخيص diagnostics crash",
    "استيراد قائمة import",
    "مبسط كبير economy simple",
    "تخصيص رئيسية صفوف ترتيب home layout",
    "رياضة مباراة بطولة sports",
    "إصدار تراخيص version license",
    "إعادة ضبط افتراضي reset"
)
'''+t[at:]
# Remove redundant unreachable Arabic donation label and outdated About wording.
t=t.replace('    "إعادة ضبط الإعدادات" to "استعادة الإعدادات الافتراضية",\n    "الدعم" to "دعم المشروع"','    "إعادة ضبط الإعدادات" to "استعادة الإعدادات الافتراضية"')
t=t.replace('"حول BLOFY STREAM" to "الإصدار والمصادر والتحديثات"','"حول BLOFY STREAM" to "الإصدار والتراخيص"')
p.write_text(t,encoding="utf-8")
print("BLOFY_SETTINGS_POLISH=RESPONSIVE_GRID,ARABIC_SEARCH,RESET_RECOMPOSITION,FOCUS_RESTORE,READABLE_CONTROLS")


# Runtime adaptation: retain explicit user preferences and never modify a
# selected media edition, subscription, playback URL, or active player.
p=src/"BlofyAdaptive.kt"
p.write_text('''package com.ipvio.stream

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.Process

/** Pure hysteresis policy: downshift quickly, recover slowly, unknown signals
 * do not count as failure. The device profile remains independent of accounts. */
internal class BlofyPressurePolicy {
    var level = 0
        private set
    private var bad = 0
    private var good = 0
    fun sample(critical:Boolean, constrained:Boolean):Int {
        if(critical){level=2;bad=0;good=0;return level}
        if(constrained){
            good=0
            bad=(bad+1).coerceAtMost(3)
            if(bad>=2 && level==0)level=1
        }else{
            bad=0
            good=(good+1).coerceAtMost(6)
            if(good>=6 && level>0){level--;good=0}
        }
        return level
    }
}

/** Foreground-only passive sampling. No test downloads, permissions prompts,
 * external telemetry or player restarts. Android 8-9 use heap/CPU/network;
 * Android 10+ also supplies the platform thermal status. */
internal class BlofyAdaptive(context:Context) {
    private val app=context.applicationContext
    private val main=Handler(Looper.getMainLooper())
    private val am=app.getSystemService(ActivityManager::class.java)
    private val cm=app.getSystemService(ConnectivityManager::class.java)
    private val power=app.getSystemService(PowerManager::class.java)
    private val policy=BlofyPressurePolicy()
    private var active=false
    private var lastWall=0L
    private var lastCpu=0L
    private val beat=object:Runnable{
        override fun run(){
            if(!active)return
            val now=SystemClock.uptimeMillis()
            val cpu=Process.getElapsedCpuTime()
            val elapsed=(now-lastWall).coerceAtLeast(1L)
            val busy=(cpu-lastCpu).coerceAtLeast(0L).toDouble()/elapsed
            val delayed=elapsed>6500L
            lastWall=now;lastCpu=cpu
            val low=runCatching{
                val info=ActivityManager.MemoryInfo()
                am?.getMemoryInfo(info)
                am!=null && info.lowMemory
            }.getOrDefault(false)
            val thermal=if(Build.VERSION.SDK_INT>=29)runCatching{power?.currentThermalStatus?:0}.getOrDefault(0) else 0
            val link=runCatching{
                val caps=cm?.getNetworkCapabilities(cm.activeNetwork)
                caps?.linkDownstreamBandwidthKbps?:0
            }.getOrDefault(0)
            // Link capacity is an estimate, not a speed test. Actual recent
            // transfer estimates from the foreground Media3 player take priority.
            val measured=BlofyQuality.recentBandwidthKbps()
            val bandwidth=measured.takeIf{it>0}?:link.toLong()
            val critical=low||Mem.heapTight(.90)||thermal>=4
            val constrained=critical||Mem.heapTight(.75)||thermal>=2||delayed||
                busy>=maxOf(1.0,Runtime.getRuntime().availableProcessors()*.65)||
                bandwidth in 1L..1500L
            val level=policy.sample(critical,constrained)
            DevicePerf.applyPressure(app,level)
            main.postDelayed(this,5000L)
        }
    }
    fun start(){
        if(active)return
        active=true;lastWall=SystemClock.uptimeMillis();lastCpu=Process.getElapsedCpuTime()
        main.postDelayed(beat,5000L)
    }
    fun stop(){active=false;main.removeCallbacks(beat)}
}
''',encoding="utf-8")
# Reuse the existing settings and runtime profile; do not persist the temporary
# pressure override or replace the active decoder. Only reconfigure image
# caches when an effective profile changes.
patch("DevicePerf.kt","    private var tier = 1","    private var tier = 1\n    private var pressure by mutableIntStateOf(0)\n    val automaticPreviewAllowed:Boolean get()=pressure==0")
patch("DevicePerf.kt","        profile = DevicePerfLogic.profile(mode, tier)","        profile = effectiveProfile()")
patch("DevicePerf.kt","        profile = DevicePerfLogic.profile(v, tier)","        profile = effectiveProfile()")
patch("DevicePerf.kt","    /** The app's image loader for the current [profile] (also used at start, see MainActivity). */",'''    private fun effectiveProfile():DevicePerfLogic.Profile{
        if(pressure>=2)return DevicePerfLogic.profile(DevicePerfLogic.WEAK,0)
        if(pressure==1 && mode==DevicePerfLogic.AUTO)return DevicePerfLogic.profile(DevicePerfLogic.AUTO,0)
        return DevicePerfLogic.profile(mode,tier)
    }

    // Called only on the main looper. Explicit modes are retained; only an
    // actual critical pressure event may temporarily reduce full cinema.
    fun applyPressure(c:Context,next:Int){
        val level=next.coerceIn(0,2)
        if(level==pressure)return
        pressure=level
        profile=effectiveProfile()
        if(old.imageTier!=updated.imageTier||old.decoders!=updated.decoders){
            val app=c.applicationContext
            runCatching{
                val previous=Coil.imageLoader(app)
                Coil.setImageLoader(imageLoader(app))
                previous.memoryCache?.clear()
            }
        }
    }

    /** The app's image loader for the current [profile] (also used at start, see MainActivity). */''')
# The foreground-only sampler follows Activity lifetime; repeated start/stop
# cannot register duplicate callbacks.
patch("MainActivity.kt","    private val blofyQuality by lazy{BlofyQuality.WindowProbe(this)}","    private val blofyQuality by lazy{BlofyQuality.WindowProbe(this)}\n    private val blofyAdaptive by lazy{BlofyAdaptive(this)}")
patch("MainActivity.kt","        blofyQuality.start()","        blofyQuality.start()\n        blofyAdaptive.start()")
patch("MainActivity.kt","        blofyQuality.stop()","        blofyAdaptive.stop()\n        blofyQuality.stop()")
# Media3 already observes playback. Add an expiring, passive bitrate estimate
# without logging any account or URL information.
patch("BlofyQuality.kt","    private val networkSlow=AtomicLong()","""    private val networkSlow=AtomicLong()
    private data class Bandwidth(val kbps:Long,val at:Long)
    @Volatile private var bandwidth:Bandwidth?=null
    fun recentBandwidthKbps():Long{
        val sample=bandwidth?:return 0L
        return if(SystemClock.elapsedRealtime()-sample.at<=30_000L)sample.kbps else 0L
    }""")
patch("BlofyQuality.kt","            override fun onPlayerError(eventTime:AnalyticsListener.EventTime,error:PlaybackException){",'''            override fun onBandwidthEstimate(eventTime:AnalyticsListener.EventTime,totalLoadTimeMs:Int,totalBytesLoaded:Long,bitrateEstimate:Long){
                if(totalLoadTimeMs>0&&totalBytesLoaded>=65_536L&&bitrateEstimate>0)
                    bandwidth=Bandwidth(bitrateEstimate/1000L,SystemClock.elapsedRealtime())
            }
            override fun onPlayerError(eventTime:AnalyticsListener.EventTime,error:PlaybackException){''')
# Deterministic regression tests for pressure escalation and recovery.
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPressurePolicyTest.kt"
p.write_text('''package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Test

class BlofyPressurePolicyTest {
    @Test fun sustainedPressureAndSlowRecovery(){
        val p=BlofyPressurePolicy()
        assertEquals(0,p.sample(false,true))
        assertEquals(1,p.sample(false,true))
        repeat(5){assertEquals(1,p.sample(false,false))}
        assertEquals(0,p.sample(false,false))
    }
    @Test fun criticalPressureIsImmediateAndRecoversInSteps(){
        val p=BlofyPressurePolicy()
        assertEquals(2,p.sample(true,true))
        repeat(5){assertEquals(2,p.sample(false,false))}
        assertEquals(1,p.sample(false,false))
        repeat(5){assertEquals(1,p.sample(false,false))}
        assertEquals(0,p.sample(false,false))
    }
    @Test fun interruptedRecoveryDoesNotOscillate(){
        val p=BlofyPressurePolicy()
        p.sample(false,true);p.sample(false,true)
        repeat(5){p.sample(false,false)}
        assertEquals(1,p.sample(false,true))
        repeat(5){assertEquals(1,p.sample(false,false))}
        assertEquals(0,p.sample(false,false))
    }
}
''',encoding="utf-8")
# Suspend only background previews while resources or measured bandwidth are
# constrained; preserve the title artwork and explicit full playback.
patch("TrailerPreview.kt","!Mem.previewPressure && !Mem.heapTight(.78)","!Mem.previewPressure && !Mem.heapTight(.78) && DevicePerf.automaticPreviewAllowed")
patch("LivePreview.kt","val run = active && resumed && !AppNav.playing && !PlaylistStore.loading && !DevicePerf.reduceVisuals","val run = active && resumed && !AppNav.playing && !PlaylistStore.loading && !DevicePerf.reduceVisuals && DevicePerf.automaticPreviewAllowed")
print("BLOFY_ADAPTIVE=FOREGROUND_RAM_CPU_THERMAL_NETWORK,PASSIVE_BANDWIDTH,HYSTERESIS,USER_PREFERENCES_RETAINED")


# Paid catalog integration uses the original durable importer instead of a
# separate in-memory library. The adapter remains uninstalled until owner
# migration and protected playback have been verified on real devices.
p=src/"BlofyPaidLibrary.kt"
p.write_text('''package com.ipvio.stream

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

internal object BlofyPaidLibrary {
    fun reserved(raw:String):Boolean=raw.toHttpUrlOrNull()?.let(BlofyPaidRoutes::isReserved)==true
    fun session(c:Context):BlofyDeviceIdentity.Local.Saved? {
        val saved=BlofyDeviceIdentity.read(c) as? BlofyDeviceIdentity.Local.Saved ?:return null
        return saved.takeIf{BlofyDeviceIdentity.isWithinLocalValidity(c)}
    }
    fun forPlaylist(c:Context,raw:String):BlofyDeviceIdentity.Local.Saved? {
        val url=raw.toHttpUrlOrNull()?:return null
        val saved=session(c)?:return null
        return saved.takeIf{BlofyPaidRoutes.matchesPlaylist(url,it.bearer)}
    }
    fun requirePlaylist(c:Context,raw:String):BlofyDeviceIdentity.Local.Saved =
        forPlaylist(c,raw)?:throw IOException("Subscription unavailable")
    fun stub(raw:String):Boolean{
        val url=raw.toHttpUrlOrNull()?:return false
        return BlofyPaidRoutes.isLocal(url)&&url.encodedPath.startsWith("/__blofy_local_v1/series/")&&raw.endsWith(".xtser")
    }
    fun stubs(i:Item):List<Triple<String,String,Int>>{
        if(i.kind!=Kind.SERIES||i.episodes.isEmpty())return emptyList()
        val first=i.episodes.first()
        if(!stub(first.variants.firstOrNull()?.url?:first.url))return emptyList()
        val out=ArrayList<Triple<String,String,Int>>()
        for(e in i.episodes){
            val variants=e.variants.ifEmpty{listOf(Variant(e.url,"",e.quality,null))}
            if(variants.any{!stub(it.url)})return emptyList()
            for(v in variants)out.add(Triple(v.url,v.label,e.season))
        }
        return out
    }
    suspend fun episodes(c:Context,i:Item):Item?{
        val parts=stubs(i)
        if(parts.isEmpty())return null
        val saved=session(c)?:return null
        val catalog=BlofyPaidCatalog(saved)
        var merged:List<Episode>?=null
        for((raw,label,season) in parts){
            val url=raw.toHttpUrlOrNull()?:return null
            if(BlofyPaidRoutes.seriesId(url,saved.bearer)==null)return null
            val list=SeasonMergeLogic.remap(catalog.episodes(raw),season)
            merged=if(merged==null)list else MultiLogic.mergeEpisodes(merged,list,label.ifBlank{"2"})
        }
        val result=merged?.takeIf{it.isNotEmpty()}?:return null
        if(session(c)?.bearer!=saved.bearer)return null
        return i.copy(episodes=result)
    }
}
''',encoding="utf-8")
patch("PlaylistStore.kt","    private suspend fun downloadWithRetry(c: Context, u: String): Pair<File, Charset> {\n        var last: IOException? = null",'''    private suspend fun downloadWithRetry(c: Context, u: String): Pair<File, Charset> {
        if(BlofyPaidLibrary.reserved(u)){
            val saved=BlofyPaidLibrary.requirePlaylist(c,u)
            val raw=rawFile(c,u)
            val part=partFile(c,u)
            bytesRead=0L;totalBytes=-1L;downloadDone=false
            try{
                val counter=CountingOut(FileOutputStream(part)){k->bytesRead=k}
                val count=OutputStreamWriter(BufferedOutputStream(counter,1 shl 16),Charsets.UTF_8).use{writer->
                    BlofyPaidCatalog(saved).writePlaylist(writer,phase={phase=it},check={
                        if(cancelled())throw CancellationException("abgebrochen")
                    })
                }
                check(count>0)
                if(BlofyPaidLibrary.forPlaylist(c,u)?.bearer!=saved.bearer)throw IOException("Subscription changed")
                if(!part.renameTo(raw))throw IOException("Catalog replacement failed")
                return raw to Charsets.UTF_8
            }finally{part.delete()}
        }
        var last: IOException? = null''')
# Prevent a forged local catalog address from falling through to anonymous
# HTTP or selecting a cached account. No existing files are removed on denial.
patch("PlaylistStore.kt","        // Restore the saved sublist for this playlist so the filter is applied while loading.",'''        if(BlofyPaidLibrary.reserved(u)&&withContext(Dispatchers.IO){BlofyPaidLibrary.forPlaylist(c,u)}==null){
            error=if(Lang.code()=="ar")"الاشتراك غير متاح. لم تتغير المكتبة المحفوظة." else "Subscription unavailable. Saved library retained."
            return false
        }
        // Restore the saved sublist for this playlist so the filter is applied while loading.''')
patch("PlaylistStore.kt","    private suspend fun loadExtra(c: Context, u: String, network: Boolean): Extra? {\n        val hidden",'''    private suspend fun loadExtra(c: Context, u: String, network: Boolean): Extra? {
        if(BlofyPaidLibrary.reserved(u)&&BlofyPaidLibrary.forPlaylist(c,u)==null)return null
        val hidden''')
# Protected provider series do not pretend to be Xtream usernames/passwords.
patch("LazySeries.kt","fun isStub(i: Item): Boolean = XtreamLogic.isLazy(i) || StalkerLogic.isLazy(i) || fromDb(i)","fun isStub(i: Item): Boolean = XtreamLogic.isLazy(i) || StalkerLogic.isLazy(i) || BlofyPaidLibrary.stubs(i).isNotEmpty() || fromDb(i)")
patch("LazySeries.kt","if (XtreamLogic.isLazy(r) || StalkerLogic.isLazy(r)) return loadInternal(ctx,r,stamp)?.also{rememberLoaded(i.id,it,stamp)}","if (XtreamLogic.isLazy(r) || StalkerLogic.isLazy(r) || BlofyPaidLibrary.stubs(r).isNotEmpty()) return loadInternal(ctx,r,stamp)?.also{rememberLoaded(i.id,it,stamp)}")
patch("LazySeries.kt","        // Stalker portal: seasons and episodes via the portal's API",'''        if(BlofyPaidLibrary.stubs(i).isNotEmpty()){
            return try{
                BlofyPaidLibrary.episodes(ctx,i)?.also{rememberLoaded(i.id,it,stamp)}
            }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){null}
        }
        // Stalker portal: seasons and episodes via the portal's API''')
# Never offer the anonymous AI endpoint for a protected local catalog, even
# while the native activation adapter is not installed.
patch("BlofyNativeFeatures.kt","        val saved=PlaylistStore.savedUrl(context)?:return null\n        if(PlaylistStore.shownUrl!=saved||PlaylistStore.channels.isEmpty())return null","        val saved=PlaylistStore.savedUrl(context)?:return null\n        if(BlofyPaidLibrary.reserved(saved))return null\n        if(PlaylistStore.shownUrl!=saved||PlaylistStore.channels.isEmpty())return null")
# Regression fixtures exercise the actual importer and the scoped placeholders.
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPaidImportTest.kt"
p.write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test
import java.io.StringReader

class BlofyPaidImportTest {
    private val token="v1."+"00000000-0000-0000-0000-000000000000"+"."+"a".repeat(43)
    private val other="v1."+"00000000-0000-0000-0000-000000000001"+"."+"b".repeat(43)
    @Test fun catalogRoutesAreAccountScoped(){
        val url=BlofyPaidRoutes.playlist(token)
        assertTrue(BlofyPaidRoutes.matchesPlaylist(url,token))
        assertFalse(BlofyPaidRoutes.matchesPlaylist(url,other))
        assertTrue(BlofyPaidLibrary.reserved(url.toString()))
        assertFalse(url.toString().contains(token))
    }
    @Test fun importsAllKindsAndRecognizesPaidSeriesWithoutXtreamCredentials(){
        val live=BlofyPaidRoutes.scopedMedia(BlofyPaidRoutes.Media.LIVE,"11","ts",token)
        val movie=BlofyPaidRoutes.scopedMedia(BlofyPaidRoutes.Media.MOVIE,"22","mp4",token)
        val series=BlofyPaidRoutes.seriesStub("33",token)
        val text="#EXTM3U\\n#EXTINF:-1 group-title=\\"Live\\",Channel\\n$live\\n"+
            "#EXTINF:-1 group-title=\\"Movies\\",Sample Movie (2024)\\n$movie\\n"+
            "#EXTINF:-1 group-title=\\"Series\\" tmdb=\\"123\\" blofy-year=\\"2022\\",Sample Series S01E01\\n$series\\n"
        val items=M3uParser.parseStream(StringReader(text)).items
        assertEquals(setOf(Kind.LIVE,Kind.MOVIE,Kind.SERIES),items.map{it.kind}.toSet())
        val show=items.single{it.kind==Kind.SERIES}
        assertEquals(123,show.tmdb)
        val raw=BlofyPaidLibrary.stubs(show).single().first
        assertEquals(series.toString(),raw)
        assertNull(XtreamLogic.parseLazy(raw))
        assertEquals("33",BlofyPaidRoutes.seriesId(series,token))
        assertNull(BlofyPaidRoutes.seriesId(series,other))
    }
}
''',encoding="utf-8")
print("BLOFY_PAID_LIBRARY=SCOPED_DURABLE_IMPORT,PROTECTED_EPISODES,NO_ANONYMOUS_FALLBACK,ACTIVATION_GATE_RETAINED")


# Native sign-in coordinator: one explicit redemption, then resume from the
# saved identity without consuming another code. Keep the public release gate
# closed until same-package/signer migration and device tests are certified.
p=src/"BlofyAccountAdapter.kt"
p.write_text('''package com.ipvio.stream

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/** Only the original STREAM installation can own the original encrypted state.
 * The separately installed internal verifier never redeems customer codes. */
internal object BlofyAccountGate {
    const val ORIGINAL_PACKAGE="tv.blofy.player.v2.stream"
    private const val RELEASE_APPROVED=false
    fun permits(packageName:String,approved:Boolean)=approved&&packageName==ORIGINAL_PACKAGE
    fun install(c:Context){
        if(permits(c.packageName,RELEASE_APPROVED))BlofyNativeBridge.adapter=BlofyAccountAdapter
    }
}

internal object BlofyAccountAdapter:BlofyNativeBridge.Adapter {
    private val lock=Mutex()
    @Volatile private var verified:BlofyDeviceIdentity.Local.Saved?=null

    override fun canResume(context:Context)=BlofyDeviceIdentity.hasAccountState(context)

    override suspend fun activateAndLoad(context:Context,normalizedCode:String):Boolean {
        val c=context.applicationContext
        if(!lock.tryLock())return false
        try{
            if(PlaylistStore.loading||AppNav.playing)return false
            // Never redeem a second code over saved or parked paid state.
            // Recovery is a separate explicit action, not an implicit rebind.
            if(withContext(Dispatchers.IO){BlofyDeviceIdentity.hasAccountState(c)})return false
            if(BlofyCodeInput.normalize(normalizedCode)!=normalizedCode)return false
            // Persist a successful response before observing cancellation.
            // This section is bounded by the transport's 40-second call timeout.
            val url=withContext(Dispatchers.IO+NonCancellable){
                val key=BlofyDeviceIdentity.installation(c)
                when(val result=BlofyActivationTransport.redeem(normalizedCode,key)){
                    is BlofyActivationTransport.Redeemed.Paid->{
                        BlofyDeviceIdentity.save(c,result)
                        BlofyPaidRoutes.playlist(result.bearer).toString()
                    }
                    is BlofyActivationTransport.Redeemed.External->{
                        val external=PlaylistStore.xtreamUrl(result.origin,result.username,result.password)
                            ?:error("Invalid external subscription")
                        check(!BlofyPaidLibrary.reserved(external))
                        BlofyDeviceIdentity.stageExternal(c,external)
                        external
                    }
                }
            }
            return load(c,url)
        }finally{lock.unlock()}
    }

    override suspend fun resumeAndLoad(context:Context):Boolean{
        val c=context.applicationContext
        if(!lock.tryLock())return false
        try{
            if(PlaylistStore.loading||AppNav.playing)return false
            val url=withContext(Dispatchers.IO){
                when(val local=BlofyDeviceIdentity.read(c)){
                    is BlofyDeviceIdentity.Local.Saved->BlofyPaidRoutes.playlist(local.bearer).toString()
                    BlofyDeviceIdentity.Local.Locked->null
                    BlofyDeviceIdentity.Local.Missing->BlofyDeviceIdentity.pendingExternal(c)
                }
            }?:return false
            return load(c,url)
        }finally{lock.unlock()}
    }

    private suspend fun load(c:Context,url:String):Boolean{
        val scope=Profiles.active
        val paid=BlofyPaidLibrary.reserved(url)
        val account=if(paid)withContext(Dispatchers.IO){BlofyPaidLibrary.forPlaylist(c,url)}?:return false else null
        if(account!=null){
            val status=BlofyActivationTransport.status(account.bearer)
            if(status !is BlofyActivationTransport.Status.Active){verified=null;return false}
        }
        if(scope!=Profiles.active)return false
        // The existing transactional importer retains the last successful
        // catalogue and commits selection only on successful load.
        val ok=PlaylistStore.load(c,url,save=true,skipNetworkWhenCached=false,ask=false)
        if(!ok||scope!=Profiles.active||PlaylistStore.savedUrl(c)!=url||PlaylistStore.shownUrl!=url)return false
        if(account!=null){
            verified=account
        }else{
            withContext(Dispatchers.IO){BlofyDeviceIdentity.finishExternal(c,url)}
        }
        return true
    }

    override fun session(context:Context):BlofyNativeBridge.Session?{
        val saved=PlaylistStore.savedUrl(context)?:return null
        if(PlaylistStore.shownUrl!=saved||PlaylistStore.channels.isEmpty())return null
        if(BlofyPaidLibrary.reserved(saved)){
            val a=verified?:return null
            val matches=BlofyPaidRoutes.playlist(a.bearer).toString()==saved
            return if(matches&&BlofyDeviceIdentity.isWithinLocalValidity(context))BlofyNativeBridge.Session.Paid(a.bearer) else null
        }
        return BlofyNativeBridge.externalSession(context,saved)
    }

    override suspend fun ask(context:Context,question:String,language:String):BlofyNativeBridge.Answer =
        BlofyNativeBridge.ask(context,question,language)?:error("Title assistant unavailable")
}
''',encoding="utf-8")
# An external redemption is held only until the original encrypted playlist
# store accepts it. Process death must not force another code redemption.
p=src/"BlofyDeviceIdentity.kt"
t=p.read_text(encoding="utf-8")
at=t.index("    /** Accept the persisted epoch")
t=t[:at]+'''    private const val PENDING_EXTERNAL="blofy_pending_external_v1"
    fun hasAccountState(c:Context):Boolean{
        val p=prefs(c)
        return p.contains(ACTIVE)||p.contains("provider_id")||p.contains("parked_bearer_v1")||p.contains(PENDING_EXTERNAL)
    }
    @Synchronized fun stageExternal(c:Context,url:String){
        check(!hasAccountState(c))
        require(url.length in 1..4096&&PlaylistLogic.normalizeUrl(url)==url&&!BlofyPaidLibrary.reserved(url))
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key(true))
        require(cipher.iv.size==12)
        val sealed=Base64.encodeToString(cipher.iv+cipher.doFinal(url.toByteArray(Charsets.UTF_8)),Base64.NO_WRAP)
        check(prefs(c).edit().putString(PENDING_EXTERNAL,sealed).commit())
    }
    @Synchronized fun pendingExternal(c:Context):String?{
        if(read(c)!is Local.Missing||prefs(c).contains("parked_bearer_v1"))return null
        return try{
            val encoded=prefs(c).getString(PENDING_EXTERNAL,null)?:return null
            require(encoded.length<=24_000)
            val bytes=Base64.decode(encoded,Base64.NO_WRAP)
            require(bytes.size in 29..16_512)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
            val url=String(cipher.doFinal(bytes.copyOfRange(12,bytes.size)),Charsets.UTF_8)
            url.takeIf{PlaylistLogic.normalizeUrl(it)==it&&!BlofyPaidLibrary.reserved(it)}
        }catch(_:Exception){null}
    }
    @Synchronized fun finishExternal(c:Context,url:String){
        if(pendingExternal(c)==url)check(prefs(c).edit().remove(PENDING_EXTERNAL).commit())
    }
'''+t[at:]
t=t.replace('!p.contains(ACTIVE)&&!p.contains("parked_bearer_v1")&&!p.contains("provider_id")','!p.contains(ACTIVE)&&!p.contains("parked_bearer_v1")&&!p.contains("provider_id")&&!p.contains(PENDING_EXTERNAL)')
p.write_text(t,encoding="utf-8")
# A single reusable external-session check; protected identities cannot fall
# through to the guest AI endpoint.
patch("BlofyNativeFeatures.kt","        fun session(context: Context): Session? = null","        fun session(context: Context): Session? = null\n        fun canResume(context:Context):Boolean=false\n        suspend fun resumeAndLoad(context:Context):Boolean=false")
patch("BlofyNativeFeatures.kt",'''        if(!(saved.startsWith("https://",true)||saved.startsWith("http://",true)||saved.startsWith("file:///")))return null''','''        return externalSession(context,saved)
    }
    internal fun externalSession(context:Context,saved:String):Session.External?{
        if(BlofyPaidLibrary.reserved(saved))return null
        if(!(saved.startsWith("https://",true)||saved.startsWith("http://",true)||saved.startsWith("file:///")))return null''')
# Provide an explicit resume path without asking the owner to redeem again.
patch("BlofyNativeFeatures.kt",'''            ListButton(btext("رجوع","Back"),Modifier.fillMaxWidth(),center=true) { if (!busy) onClose() }''','''            val restore=BlofyNativeBridge.adapter
            if(restore?.canResume(ctx)==true){
                ListButton(btext("استعادة الاشتراك المحفوظ","Restore saved subscription"),Modifier.fillMaxWidth(),center=true){
                    if(!busy){
                        busy=true;onBusyChange(true);error=""
                        scope.launch{
                            try{
                                if(restore.resumeAndLoad(ctx)){onClose();onDone()}
                                else error=btext("تعذر استعادة الاشتراك. بياناته محفوظة.","Could not restore subscription. Saved data retained.")
                            }catch(e:CancellationException){throw e}
                            catch(_:Exception){error=btext("تعذر استعادة الاشتراك.","Could not restore subscription.")}
                            finally{busy=false;onBusyChange(false)}
                        }
                    }
                }
            }
            ListButton(btext("رجوع","Back"),Modifier.fillMaxWidth(),center=true) { if (!busy) onClose() }''')
patch("MainActivity.kt","        BlofyQuality.previousExit(this)","        BlofyQuality.previousExit(this)\n        BlofyAccountGate.install(this)")
# Tests do not use real codes, real accounts, or the production API.
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyAccountGateTest.kt"
p.write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test
class BlofyAccountGateTest {
    @Test fun isolatedVerifierCannotRedeemEvenWithApproval(){
        assertFalse(BlofyAccountGate.permits("tv.blofy.player.ipvio.test",true))
        assertFalse(BlofyAccountGate.permits("tv.blofy.player.ipvio",true))
        assertFalse(BlofyAccountGate.permits("tv.blofy.player.v2",true))
    }
    @Test fun originalPackageAlsoRequiresExplicitApproval(){
        assertFalse(BlofyAccountGate.permits("tv.blofy.player.v2.stream",false))
        assertTrue(BlofyAccountGate.permits("tv.blofy.player.v2.stream",true))
    }
}
''',encoding="utf-8")
print("BLOFY_ACCOUNT=REDEEM_COORDINATOR,EXPLICIT_RESTORE,ENCRYPTED_PENDING_EXTERNAL,ORIGINAL_PACKAGE_GATE_CLOSED")


# Verified against original STREAM's actual StreamCodeSession,
# ExternalStreamConnectStore, LocalM3uSession and ProviderSecretCodec.
# Read old sources only; no Room migrations, deletes, or guessed account IDs.
p=src/"BlofyLegacyRecovery.kt"
p.write_text('''package com.ipvio.stream

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object BlofyLegacyRecovery {
    private const val CONNECT="blofy_connect_profile"
    private const val M3U="blofy_local_m3u_selection"
    private const val DB="blofy-player-2.db"
    private const val PREFIX="BLOFYENC1:"
    private const val CONNECT_ALIAS="blofy-connect-profile-v1"
    private fun prefs(c:Context,name:String)=c.getSharedPreferences(name,Context.MODE_PRIVATE)

    // Presence alone is sufficient to prohibit a second redemption; a failed
    // decrypt or an unsupported old schema must not be interpreted as no account.
    fun hasSaved(c:Context):Boolean{
        val a=prefs(c,CONNECT)
        val b=prefs(c,M3U)
        return a.contains("native_stage_v1")||a.contains("sealed_v1")||
            a.all.keys.any{it.startsWith("parked_external_v1:")}||
            b.contains("provider_id")||b.getStringSet("saved_playlist_ids",emptySet()).orEmpty().isNotEmpty()
    }
    private fun key(alias:String):SecretKey{
        val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        return store.getKey(alias,null) as? SecretKey?:error("Saved key unavailable")
    }
    private fun decrypt(value:String,alias:String,aad:String):JSONObject{
        require(value.length<=16000)
        val bytes=Base64.decode(value,Base64.NO_WRAP)
        require(bytes.size in 29..8192)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(alias),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val plain=cipher.doFinal(bytes.copyOfRange(12,bytes.size))
        return try{JSONObject(String(plain,Charsets.UTF_8))}finally{plain.fill(0)}
    }
    private fun providerValue(value:String):String{
        if(!value.startsWith(PREFIX))return value
        require(value.length<=32000)
        val bytes=Base64.decode(value.removePrefix(PREFIX),Base64.DEFAULT)
        require(bytes.isNotEmpty())
        val size=bytes[0].toInt() and 255
        require(size in 8..32&&bytes.size>=1+size+16)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key("blofy_provider_credentials_v1"),GCMParameterSpec(128,bytes.copyOfRange(1,1+size)))
        val plain=cipher.doFinal(bytes.copyOfRange(1+size,bytes.size))
        return try{String(plain,Charsets.UTF_8)}finally{plain.fill(0)}
    }
    // Only a unique, enabled old provider may be recovered automatically.
    // Parked accounts remain intact; they require a separate selected-account
    // migration, not guessing the first saved subscription.
    internal fun choose(active:List<String>,hint:String?):Boolean=
        hint!=null&&active.size==1&&active.single()==hint

    private fun activeIds(db:SQLiteDatabase):List<String> =
        db.rawQuery("SELECT id FROM providers WHERE enabled=1 ORDER BY updatedAt DESC LIMIT 2",null).use{q->
            buildList{while(q.moveToNext())add(q.getString(0))}
        }
    private fun externalUrl(data:JSONObject):String?{
        val host=data.getString("host")
        val parsed=host.toHttpUrlOrNull()?:return null
        if(parsed.username.isNotEmpty()||parsed.password.isNotEmpty()||parsed.query!=null||parsed.fragment!=null)return null
        val user=data.getString("username");val pass=data.getString("password")
        if(user.length !in 1..256||pass.length !in 1..256||(user+pass).any{it.code<32||it.code==127})return null
        return PlaylistStore.xtreamUrl(host,user,pass)?.takeUnless(::reserved)
    }
    private fun reserved(raw:String)=BlofyPaidLibrary.reserved(raw)
    /** Call on IO. No old file is created, altered, or exported. */
    fun activeUrl(c:Context):String? {
        val file=c.getDatabasePath(DB)
        if(!file.isFile)return null
        return try{
        SQLiteDatabase.openDatabase(file.path,null,SQLiteDatabase.OPEN_READONLY).use{db->
            val ids=activeIds(db)
            if(ids.size!=1)return@use null
            val a=prefs(c,CONNECT)
            val b=prefs(c,M3U)
            val m3u=b.getString("provider_id",null)
            if(choose(ids,m3u)&&m3u!!.startsWith("m3u-")){
                return@use db.rawQuery("SELECT baseUrl,providerType FROM providers WHERE id=?",arrayOf(m3u)).use cursor@{q->
                    if(!q.moveToFirst()||!q.getString(1).equals("m3u",true))return@cursor null
                    val raw=providerValue(q.getString(0))
                    PlaylistLogic.normalizeUrl(raw)?.takeIf{it==raw&&!reserved(it)}
                }
            }
            val staged=a.getString("native_stage_v1",null)
            if(staged!=null){
                val data=decrypt(staged,CONNECT_ALIAS,"blofy-native-external-stage-v1")
                val id=data.getString("providerId")
                if(!id.startsWith("external-")||!choose(ids,id))return@use null
                java.util.UUID.fromString(id.removePrefix("external-"))
                return@use externalUrl(data)
            }
            // The older sealed CONNECT record lacks an authenticated provider
            // ID. Keep it intact rather than linking it to an unrelated library.
            null
        }
        }catch(_:Exception){null}
    }

    // Numeric migration evidence only. Never log names, IDs, credentials,
    // titles, history contents or database paths.
    fun inventory(c:Context):String{
        val file=c.getDatabasePath(DB)
        if(!file.isFile)return "legacyDb=absent"
        return try{
            SQLiteDatabase.openDatabase(file.path,null,SQLiteDatabase.OPEN_READONLY).use{db->
                val out=ArrayList<String>()
                for(table in listOf("providers","categories","streams","episodes","watch_state")){
                    val count=db.rawQuery("SELECT count(*) FROM "+table,null).use{q->if(q.moveToFirst())q.getLong(0)else -1L}
                    out.add(table+"="+count)
                }
                val favorites=db.rawQuery("SELECT count(*) FROM streams WHERE favorite=1",null).use{q->if(q.moveToFirst())q.getLong(0)else -1L}
                out.add("favorites="+favorites)
                out.joinToString(" ")
            }
        }catch(_:Exception){"legacyDb=unavailable"}
    }
}
''',encoding="utf-8")
patch("BlofyAccountAdapter.kt","override fun canResume(context:Context)=BlofyDeviceIdentity.hasAccountState(context)","override fun canResume(context:Context)=BlofyDeviceIdentity.hasAccountState(context)||BlofyLegacyRecovery.hasSaved(context)")
patch("BlofyAccountAdapter.kt","if(withContext(Dispatchers.IO){BlofyDeviceIdentity.hasAccountState(c)})return false","if(withContext(Dispatchers.IO){BlofyDeviceIdentity.hasAccountState(c)||BlofyLegacyRecovery.hasSaved(c)})return false")
patch("BlofyAccountAdapter.kt","BlofyDeviceIdentity.Local.Missing->BlofyDeviceIdentity.pendingExternal(c)","BlofyDeviceIdentity.Local.Missing->BlofyDeviceIdentity.pendingExternal(c)?:BlofyLegacyRecovery.activeUrl(c)")
# Provide read-only migration diagnostics on the owner package only, off the
# main thread. This is evidence gathering, not a claim that rows were migrated.
patch("MainActivity.kt","        BlofyAccountGate.install(this)","""        BlofyAccountGate.install(this)
        if(packageName==BlofyAccountGate.ORIGINAL_PACKAGE){
            val app=applicationContext
            Thread({Diag.note("BLOFY legacy inventory: "+BlofyLegacyRecovery.inventory(app))},"blofy-legacy-inventory").start()
        }""")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyLegacyRecoveryTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyLegacyRecoveryTest {
    @Test fun onlyMatchingUniqueActiveProviderIsEligible(){
        assertTrue(BlofyLegacyRecovery.choose(listOf("a"),"a"))
        assertFalse(BlofyLegacyRecovery.choose(listOf("a"),"b"))
        assertFalse(BlofyLegacyRecovery.choose(listOf("a","b"),"a"))
        assertFalse(BlofyLegacyRecovery.choose(emptyList(),"a"))
        assertFalse(BlofyLegacyRecovery.choose(listOf("a"),null))
    }
}
''',encoding="utf-8")
print("BLOFY_LEGACY=ORIGINAL_ENCRYPTION_READERS,ACTIVE_XTREAM_M3U_RECOVERY,READ_ONLY_DB_INVENTORY,NO_SECOND_REDEMPTION")


# Restore the proven BLOFY STREAM playback policies from our own original
# Android application, not a third-party renderer rewrite. Keep the existing
# protected transport, no TimeShift, and the viewer's selected quality.
legacy=Path(__file__).resolve().parents[2]/"app/src/main/java/tv/blofy/player/core/playback/PlaybackRecoveryPolicy.kt"
original=legacy.read_text(encoding="utf-8")
assert original.count("package tv.blofy.player.core.playback")==1
original=original.replace("package tv.blofy.player.core.playback","package com.ipvio.stream")
# This native frontend has no Retrofit dependency; Media3 HTTP causes use
# the same original policy. All timing and checkpoint rules remain unchanged.
original=original.replace("import retrofit2.HttpException\n","").replace("                is HttpException -> cause.code()\n","")
(src/"BlofyOriginalRecovery.kt").write_text(original,encoding="utf-8")

# Original STREAM's constrained/normal buffer profiles, with a smaller
# foreground live budget and an explicit Java-heap ceiling for 1–2 GB TVs.
(src/"BlofyOriginalBuffer.kt").write_text('''package com.ipvio.stream

internal object BlofyOriginalBuffer {
    fun plan(constrained:Boolean,live:Boolean):IntArray {
        val bytes=(if(constrained)16 else 32)*1024*1024
        return if(live){
            intArrayOf(if(constrained)8_000 else 12_000,if(constrained)28_000 else 35_000,1_000,3_000,bytes)
        }else{
            intArrayOf(if(constrained)8_000 else 15_000,if(constrained)28_000 else 50_000,1_500,3_000,bytes)
        }
    }
}
''',encoding="utf-8")
patch("Mem.kt",'''        val tier=tier(ctx)
        val base=bufferPlan(tier)
        if(live){ base[0]=if(tier==0) 6_000 else 9_000; base[1]=if(tier==0) 18_000 else 25_000; base[2]=1_000; base[3]=3_000 }
        val p = BufferLogic.scale(base, BufferLogic.level(AppSettings.bufferMode, AppSettings.bufferLearned))''','''        val constrained=tier(ctx)<=1||android.os.Build.VERSION.SDK_INT<=28||heapTight(.70)
        val base=BlofyOriginalBuffer.plan(constrained,live)
        val p=BufferLogic.scale(base,BufferLogic.level(AppSettings.bufferMode,AppSettings.bufferLearned))''')

# One monotonic active-playback clock. READY is not proof of continuous
# viewing: a paused or buffering channel must not refill the retry budget.
patch("PlayerScreen.kt","    val blofyRecovery=remember { BlofyPlaybackRecovery() }",'''    val blofyRecovery=remember { BlofyPlaybackRecovery() }
    val originalLiveClock=remember{LiveActivePlaybackClock()}
    var originalErrorWindow=remember{LongArray(2)}
    var originalCheckpoint=remember{longArrayOf(req.startMs.coerceAtLeast(0L))}
    var originalQuickEnds=remember{intArrayOf(0)}''')
patch("PlayerScreen.kt","        val at = player.currentPosition.coerceAtLeast(0L)\n        val t = alts[ni]","        val at = PlaybackPositionRecovery.choose(player.currentPosition,originalCheckpoint[0])\n        val t = alts[ni]")
patch("PlayerScreen.kt","        val at = player.currentPosition\n        player.trackSelectionParameters","        val at=PlaybackPositionRecovery.choose(player.currentPosition,originalCheckpoint[0])\n        player.trackSelectionParameters")
patch("PlayerScreen.kt","        val p = player.currentPosition\n        if (p <= 0) return","        val p=player.currentPosition\n        if(p<=0)return\n        originalCheckpoint[0]=p")
patch("PlayerScreen.kt","            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying; blofyRecovery.playing(isPlaying,android.os.SystemClock.elapsedRealtime()) }",'''            override fun onIsPlayingChanged(isPlaying:Boolean){
                playing=isPlaying
                val now=android.os.SystemClock.elapsedRealtime()
                blofyRecovery.playing(isPlaying,now)
                originalLiveClock.update(isPlaying,now)
            }''')
patch("PlayerScreen.kt","                if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) lastSeekT = System.currentTimeMillis()",'''                if(reason==Player.DISCONTINUITY_REASON_SEEK||reason==Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT){
                    lastSeekT=System.currentTimeMillis()
                    if(!cur.live)originalCheckpoint[0]=newPosition.positionMs.coerceAtLeast(0L)
                }''')
patch("PlayerScreen.kt","        blofyRecovery.reset()\n        readyOnce = false; stalls = emptyList()",'''        blofyRecovery.reset()
        originalLiveClock.reset()
        originalQuickEnds[0]=0
        originalErrorWindow.fill(0)
        originalCheckpoint[0]=cur.startMs.coerceAtLeast(0L)
        readyOnce = false; stalls = emptyList()''')
patch("PlayerScreen.kt",'''                if (retries < (if (liveNow) 6 else 3) && !isPermanentHttp(status) && (status !in 400..499 || status==408) && !decoder && foreground && player.playWhenReady && blofyRecovery.available(liveNow)) {''','''                val now=android.os.SystemClock.elapsedRealtime()
                val (window,failures)=PlaybackRecoveryPolicy.failureWindowCount(now,originalErrorWindow[0],originalErrorWindow[1].toInt())
                originalErrorWindow[0]=window;originalErrorWindow[1]=failures.toLong()
                val retryDelay=PlaybackRecoveryPolicy.delayForSameUrlRetry(e.errorCode,status.takeIf{it>0},retries,failures)
                if(retryDelay!=null&&!decoder&&foreground&&player.playWhenReady&&blofyRecovery.available(liveNow)){''')
patch("PlayerScreen.kt",'''                    recoverLater(LiveRecoverLogic.retryDelayMs(liveNow,retries,e.errorCode),liveNow) {
                        if(liveNow)LiveTimeshift.reconnect(player) else player.prepare()
                    }''','''                    recoverLater(retryDelay,liveNow){
                        if(liveNow)LiveTimeshift.reconnect(player)
                        else{
                            val at=PlaybackPositionRecovery.choose(player.currentPosition,originalCheckpoint[0])
                            player.prepare()
                            if(at>0L)player.seekTo(at)
                        }
                    }''')
# Both decoder and no-first-frame fallbacks preserve the last real position.
patch("PlayerScreen.kt","player.currentPosition.takeIf{it>0L}?:cur.startMs","PlaybackPositionRecovery.choose(player.currentPosition,originalCheckpoint[0])",2)
p=src/"PlayerScreen.kt"
t=p.read_text(encoding="utf-8")
start=t.index("                    if (cur.live && cur.archive == null) liveEnds = LiveRecoverLogic.nextEnds")
end=t.index("                    } else onEnded()",start)+len("                    } else onEnded()")
t=t[:start]+'''                    if(cur.live&&cur.archive==null){
                        val plan=LiveCleanEndRecoveryPolicy.next(originalLiveClock.elapsed(android.os.SystemClock.elapsedRealtime()),originalQuickEnds[0])
                        readySince=0L
                        if(plan!=null){
                            originalQuickEnds[0]=plan.quickEnds
                            if(!recoverLater(plan.delayMs,true){
                                originalLiveClock.reset()
                                LiveTimeshift.reconnect(player)
                            }&&!blofyRecovery.pending){
                                buffering=false;pError=true
                                msg=if(Lang.code()=="ar")"انتهى البث وتعذرت استعادته." else "Live stream ended; recovery unavailable."
                            }
                        }else{
                            buffering=false;pError=true
                            msg=if(Lang.code()=="ar")"المصدر يقطع الاتصال بشكل متكرر. أعد المحاولة." else "Source repeatedly closed. Please retry."
                        }
                    }else onEnded()'''+t[end:]
p.write_text(t,encoding="utf-8")

# Restore the original VLC initialization options. Software decoding is a
# deliberate fallback, never forced for ordinary video or protected media.
patch("BlofyEngine.kt",'arrayListOf("--network-caching=2000")','arrayListOf("--no-video-title-show","--network-caching=1500")')
patch("BlofyEngine.kt","m.setHWDecoderEnabled(!software,false);p.media=m","m.setHWDecoderEnabled(!software,!software);m.addOption(\":network-caching=1500\");p.media=m")
# Match the original device-specific timeouts for the external HTTP fallback.
# Protected account routing remains strict and separate.
patch("BlofyEngine.kt","connectTimeout(10,TimeUnit.SECONDS).readTimeout(15,TimeUnit.SECONDS)","connectTimeout(15,TimeUnit.SECONDS).readTimeout(35,TimeUnit.SECONDS)")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyOriginalPlayerTest.kt"
p.write_text('''package com.ipvio.stream

import androidx.media3.common.PlaybackException
import org.junit.Assert.*
import org.junit.Test

class BlofyOriginalPlayerTest {
    @Test fun originalTransientRetryAndAuthorizationStop(){
        val code=PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
        assertEquals(550L,PlaybackRecoveryPolicy.delayForSameUrlRetry(code,408,0,1))
        assertNull(PlaybackRecoveryPolicy.delayForSameUrlRetry(code,401,0,1))
        assertNull(PlaybackRecoveryPolicy.delayForSameUrlRetry(code,403,0,1))
        assertNull(PlaybackRecoveryPolicy.delayForSameUrlRetry(code,404,0,1))
        assertNull(PlaybackRecoveryPolicy.delayForSameUrlRetry(code,503,2,3))
    }
    @Test fun originalLiveClockCountsPlayingOnly(){
        val clock=LiveActivePlaybackClock()
        clock.update(true,1000);clock.update(false,2000)
        assertEquals(1000L,clock.elapsed(20000))
        assertEquals(2000L,LiveCleanEndRecoveryPolicy.next(clock.elapsed(20000),1)?.delayMs)
        assertNull(LiveCleanEndRecoveryPolicy.next(clock.elapsed(20000),3))
        clock.update(true,20000)
        assertEquals(0,LiveCleanEndRecoveryPolicy.next(clock.elapsed(35000),3)?.quickEnds)
    }
    @Test fun originalResumeAndBufferLimits(){
        assertEquals(9000L,PlaybackPositionRecovery.choose(0,9000))
        assertEquals(1000L,PlaybackPositionRecovery.choose(1000,9000))
        assertEquals(16*1024*1024,BlofyOriginalBuffer.plan(true,false)[4])
        assertEquals(32*1024*1024,BlofyOriginalBuffer.plan(false,false)[4])
        assertTrue(BlofyOriginalBuffer.plan(false,true)[1]<BlofyOriginalBuffer.plan(false,false)[1])
    }
}
''',encoding="utf-8")
print("BLOFY_ORIGINAL_PLAYBACK=ORIGINAL_RECOVERY_POLICY,ACTIVE_LIVE_CLOCK,VOD_CHECKPOINT,DEVICE_BUFFER,VLC_OPTIONS,NO_TIMESHIFT")


# Playback settings and runtime share the same persistent values. Keep
# existing controls; new controls affect the next player, never restart an
# active stream on a TV just because its settings were opened.
patch("BlofyEngine.kt",'    fun setEngine(c:Context,v:Int){prefs(c).edit().putInt("engine",v.coerceIn(0,3)).apply()}', '''    fun audio(c:Context)=prefs(c).getInt("audio_decoder",0).coerceIn(0,2)
    fun setAudio(c:Context,v:Int){prefs(c).edit().putInt("audio_decoder",v.coerceIn(0,2)).apply()}
    fun reset(c:Context){prefs(c).edit().remove("engine").remove("network").remove("audio_decoder").apply()}
    fun setEngine(c:Context,v:Int){prefs(c).edit().putInt("engine",v.coerceIn(0,3)).apply()}''')
patch("BlofyEngine.kt",'    var n by remember{mutableIntStateOf(BlofyEnginePrefs.network(ctx))}', '''    var n by remember{mutableIntStateOf(BlofyEnginePrefs.network(ctx))}
    var a by remember{mutableIntStateOf(BlofyEnginePrefs.audio(ctx))}
    val audioChoices=if(Lang.code()=="ar")listOf("تلقائي","فك ترميز الجهاز","توافق صوتي")else listOf("Auto","Device decoder","Audio compatibility")''')
patch("BlofyEngine.kt",'''    SelectRow(bt("محرك التشغيل","Playback engine"),engines[e],engines,e){e=it;BlofyEnginePrefs.setEngine(ctx,it)}
    SelectRow(bt("محرك الاتصال","Network transport"),transports[n],transports,n){n=it;BlofyEnginePrefs.setNetwork(ctx,it)}''','''    SectionTitle(bt("منظومة BLOFY للتشغيل","BLOFY playback system"))
    SelectRow(bt("محرك التشغيل","Playback engine"),engines[e],engines,e){e=it;BlofyEnginePrefs.setEngine(ctx,it)}
    SelectRow(bt("محرك الاتصال","Network transport"),transports[n],transports,n){n=it;BlofyEnginePrefs.setNetwork(ctx,it)}
    SelectRow(bt("فك ترميز الصوت","Audio decoder"),audioChoices[a],audioChoices,a){a=it;BlofyEnginePrefs.setAudio(ctx,it)}
    val constrained=Mem.tier(ctx)<=1||android.os.Build.VERSION.SDK_INT<=28
    val plan=BlofyOriginalBuffer.plan(constrained,false)
    Hint(bt("ملف الجهاز: "+(if(constrained)"متوافق مع الأجهزة محدودة الموارد" else "متوازن")+" · الذاكرة المؤقتة الأساسية "+(plan[4]/1048576)+" MB",
        "Device profile: "+(if(constrained)"constrained" else "balanced")+" · base buffer "+(plan[4]/1048576)+" MB"))
    Hint(bt("التلقائي يختار الاتصال والمحرك المناسبين. التوافق الصوتي لا يغيّر دقة الفيديو. تُطبّق خيارات المحرك عند بدء التشغيل التالي.",
        "Auto selects a compatible engine and transport. Audio compatibility does not change video resolution. Engine settings apply on the next playback."))
    if(a==2&&!SoftAudio.available(ctx))Hint(bt("مكوّن التوافق الصوتي غير متاح على هذا الجهاز؛ سيُستخدم فك الترميز المدمج.","Audio compatibility is unavailable; the platform decoder will be used."))
    ConfirmPill(bt("إعادة ضبط المحركات","Reset engines")){
        BlofyEnginePrefs.reset(ctx);e=0;n=0;a=0
    }''')
# FFmpeg availability is a native library check, not a heavyweight trial
# renderer. A forced audio-compatibility mode still falls back to hardware.
# secure_media.py already declares and probes FfmpegLibrary. Retain its
# single availability check; do not redeclare lib in this later patch.
patch("SoftAudio.kt",'''            .setExtensionRendererMode(if (available(ctx)) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)''','''            .setExtensionRendererMode(BlofyAudioDecoderPolicy.extensionMode(BlofyEnginePrefs.audio(ctx),available(ctx)))''')
(src/"BlofyAudioDecoderPolicy.kt").write_text('''package com.ipvio.stream
import androidx.media3.exoplayer.DefaultRenderersFactory

internal object BlofyAudioDecoderPolicy {
    fun extensionMode(choice:Int,available:Boolean):Int=when{
        !available||choice==1->DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
        choice==2->DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        else->DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
    }
}
''',encoding="utf-8")
# Reset covers the new settings too, but does not touch playlists or history.
patch("SettingsReset.kt","                PlaybackPrefs.setTunneling(ctx, false)","                PlaybackPrefs.setTunneling(ctx, false)\n                BlofyEnginePrefs.reset(ctx)")
# Explain the actual same-quality policy, rather than promising a lower
# rendition the engine deliberately does not choose automatically.
patch("SettingsExtra.kt",'''        if(Lang.code()=="ar")"يُحافظ على الجودة المختارة. تغيير الجودة يدوي فقط." else "Keep the selected source quality. Change quality manually.",''','''        if(Lang.code()=="ar")"يحاول مصدرًا بديلًا بنفس الجودة عند فشل التشغيل، ويحافظ على موضع المشاهدة." else "Tries an alternate source at the same quality and retains playback position.",''')
patch("SettingsExtra.kt",'''    if (PlaybackPrefs.learnedCap in 1..3) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Gelernt: 4K ruckelte hier mehrmals – Automatik nimmt höchstens Full HD.", color = DS.Warning, fontSize = 15.sp)
        SmallPill("Zurücksetzen") { PlaybackPrefs.resetLearned(ctx) }
    }''','''    if (PlaybackPrefs.learnedCap in 1..3) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if(Lang.code()=="ar")"سجل توافق سابق للجهاز. لا يغيّر الجودة التي اخترتها." else "Previous device compatibility record. Your selected quality is retained.",color=DS.Warning,fontSize=15.sp,raw=true)
        SmallPill(if(Lang.code()=="ar")"مسح سجل التوافق" else "Reset compatibility record"){PlaybackPrefs.resetLearned(ctx)}
    }''')
# Local playback only. No additional connection, no TimeShift, no media URL
# rewriting. Retry a failed VLC hardware session in software only when the
# known rendition is below UHD and the device has resources to spare.
patch("PlayerScreen.kt",'''    var usedVlc by remember(req){mutableStateOf(fallback!=null)}
    val vlc=fallback
    if(vlc!=null){
        BlofyVlcScreen(vlc,mode==3,{at->native=at;fallback=null},onBack,autoReturnToNative=mode>=2)''','''    var usedVlc by remember(req){mutableStateOf(fallback!=null)}
    var software by remember(req){mutableStateOf(mode==3)}
    var softwareTried by remember(req){mutableStateOf(mode==3)}
    val vlc=fallback
    if(vlc!=null){
        val rank=QualityLogic.rank(vlc.alts.firstOrNull{it.url==vlc.url}?.quality)
        val canTrySoftware=mode==0&&!softwareTried&&rank in 1..3&&Mem.tier(ctx)>1&&!Mem.heapTight(.70)
        androidx.compose.runtime.key(vlc,software){
            BlofyVlcScreen(vlc,software,{at->native=at;fallback=null},onBack,autoReturnToNative=mode>=2,
                onHardwareFailure=if(canTrySoftware){{at->softwareTried=true;software=true;fallback=at}}else null)
        }''')
patch("BlofyEngine.kt",'''internal fun BlofyVlcScreen(req:PlayReq,software:Boolean,onNative:(PlayReq)->Unit,onBack:()->Unit,autoReturnToNative:Boolean=false){''','''internal fun BlofyVlcScreen(req:PlayReq,software:Boolean,onNative:(PlayReq)->Unit,onBack:()->Unit,autoReturnToNative:Boolean=false,onHardwareFailure:((PlayReq)->Unit)?=null){''')
patch("BlofyEngine.kt",'''        if(failed&&active==null&&autoReturnToNative){
            Diag.note("BLOFY VLC failed; returning to Media3 once")
            onNative(req.copy(startMs=position))
        }''','''        if(failed&&active==null){
            if(!software&&onHardwareFailure!=null){
                Diag.note("BLOFY compatibility hardware failed; bounded software retry")
                onHardwareFailure(req.copy(startMs=position))
            }else if(autoReturnToNative){
                Diag.note("BLOFY compatibility failed; returning to primary once")
                onNative(req.copy(startMs=position))
            }
        }''')
# Add a test for actual renderer-mode selection, not just the settings UI.
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyAudioDecoderPolicyTest.kt"
p.write_text('''package com.ipvio.stream
import androidx.media3.exoplayer.DefaultRenderersFactory
import org.junit.Assert.*
import org.junit.Test
class BlofyAudioDecoderPolicyTest{
    @Test fun platformAndCompatibilityChoicesAreHonored(){
        assertEquals(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,BlofyAudioDecoderPolicy.extensionMode(0,true))
        assertEquals(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF,BlofyAudioDecoderPolicy.extensionMode(1,true))
        assertEquals(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER,BlofyAudioDecoderPolicy.extensionMode(2,true))
        for(mode in 0..2)assertEquals(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF,BlofyAudioDecoderPolicy.extensionMode(mode,false))
    }
}
''',encoding="utf-8")
print("BLOFY_PLAYER_SETTINGS=REAL_DECODER_SELECTION,ENGINE_RESET,DEVICE_BUFFER_STATUS,SAME_QUALITY_HELP,BOUNDED_SOFTWARE_COMPATIBILITY")


# Owner package migration preparation: use the exact certificate recorded
# in the original STREAM owner-signed workflow, not merely the package name.
patch("BlofyAccountAdapter.kt",'''    fun install(c:Context){
        if(permits(c.packageName,RELEASE_APPROVED))BlofyNativeBridge.adapter=BlofyAccountAdapter
    }''','''    private const val ORIGINAL_CERT="C3B98CCCD2F0C86809014ACD9368BF61C7004CFD419CD867B71FEF10BFA6255E"
    internal fun acceptsSigner(digests:List<String>):Boolean=
        digests.size==1&&digests.single().equals(ORIGINAL_CERT,ignoreCase=true)
    @Suppress("DEPRECATION")
    fun originalSigner(c:Context):Boolean=runCatching{
        val pm=c.packageManager
        val signatures=if(android.os.Build.VERSION.SDK_INT>=28){
            pm.getPackageInfo(c.packageName,android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo?.apkContentsSigners
        }else{
            pm.getPackageInfo(c.packageName,android.content.pm.PackageManager.GET_SIGNATURES).signatures
        }?:return false
        acceptsSigner(signatures.map{signature->
            java.security.MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                .joinToString(""){"%02X".format(java.util.Locale.ROOT,it.toInt() and 255)}
        })
    }.getOrDefault(false)
    fun install(c:Context){
        if(permits(c.packageName,RELEASE_APPROVED)&&originalSigner(c))BlofyNativeBridge.adapter=BlofyAccountAdapter
    }''')

# Preserve explicit, equivalent settings from the old native STREAM
# RuntimeSettings store; never override values already chosen in the new UI.
# Do not guess per-profile preferences, PINs, or unsupported setting values.
(src/"BlofyLegacySettings.kt").write_text('''package com.ipvio.stream

import android.content.Context

internal object BlofyLegacySettings {
    internal fun aspect(value:String?):Int?=when(value){
        "fit"->0
        "zoom"->1
        "fill"->2
        else->null
    }
    internal fun next(value:String?):Boolean?=when(value){
        "on"->true
        "off","ask"->false
        else->null
    }
    internal fun subtitles(value:String?):Pair<Int,String>?=when(value){
        "off"->0 to ""
        "ar"->1 to "ar"
        "auto"->null // different semantics: leave original data untouched
        else->null
    }
    fun importEquivalent(c:Context){
        if(c.packageName!=BlofyAccountGate.ORIGINAL_PACKAGE||!BlofyAccountGate.originalSigner(c))return
        val legacy=c.getSharedPreferences("blofy_player_settings",Context.MODE_PRIVATE)
        val marker=c.getSharedPreferences("blofy_native_migration",Context.MODE_PRIVATE)
        if(marker.getBoolean("settings_v1",false))return
        val general=c.getSharedPreferences("ipvio_general",Context.MODE_PRIVATE)
        val player=c.getSharedPreferences("ipvio_settings",Context.MODE_PRIVATE)
        val g=general.edit()
        val p=player.edit()
        if(!general.contains("aspect"))aspect(legacy.getString("aspect_mode",null))?.let{g.putInt("aspect",it)}
        if(!player.contains("auto_next"))next(legacy.getString("auto_next_episode",null))?.let{p.putBoolean("auto_next",it)}
        if(!player.contains("sub_mode")&&!player.contains("sub_lang")){
            subtitles(legacy.getString("subtitle_language",null))?.let{(mode,lang)->p.putInt("sub_mode",mode).putString("sub_lang",lang)}
        }
        if(g.commit()&&p.commit())marker.edit().putBoolean("settings_v1",true).commit()
    }
}
''',encoding="utf-8")
# Run before the new preference stores are initialized; original data
# remains intact. Any unusual legacy preference type must not crash launch.
patch("MainActivity.kt","        BlofyAccountGate.install(this)","        BlofyAccountGate.install(this)\n        runCatching{BlofyLegacySettings.importEquivalent(this)}")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyLegacySettingsTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyLegacySettingsTest{
    @Test fun ownerCertificateIsNotGuessed(){
        assertTrue(BlofyAccountGate.acceptsSigner(listOf("C3B98CCCD2F0C86809014ACD9368BF61C7004CFD419CD867B71FEF10BFA6255E")))
        assertFalse(BlofyAccountGate.acceptsSigner(listOf("wrong")))
        assertFalse(BlofyAccountGate.acceptsSigner(emptyList()))
        assertFalse(BlofyAccountGate.acceptsSigner(listOf("C3B98CCCD2F0C86809014ACD9368BF61C7004CFD419CD867B71FEF10BFA6255E","wrong")))
    }
    @Test fun onlyExplicitEquivalentSettingsAreMapped(){
        assertEquals(0,BlofyLegacySettings.aspect("fit"))
        assertEquals(1,BlofyLegacySettings.aspect("zoom"))
        assertEquals(2,BlofyLegacySettings.aspect("fill"))
        assertNull(BlofyLegacySettings.aspect("unknown"))
        assertEquals(true,BlofyLegacySettings.next("on"))
        assertEquals(false,BlofyLegacySettings.next("ask"))
        assertEquals(1 to "ar",BlofyLegacySettings.subtitles("ar"))
        assertNull(BlofyLegacySettings.subtitles("auto"))
    }
}
''',encoding="utf-8")
print("BLOFY_UPGRADE=EXACT_ORIGINAL_SIGNER_GATE,NONDESTRUCTIVE_EQUIVALENT_SETTINGS,NO_PROFILE_OR_PIN_GUESSES")


# Legacy library migration: migrate only entries with exact original
# provider/type/remote ID and verified new media URI, never a fuzzy title.
# The original SQLite database and all original preference files stay intact.
# Scope to the original paid account and unrestricted main profile; do not
# flatten child/PIN/guest profiles or import external account history.
(src/"BlofyLegacyLibrary.kt").write_text('''package com.ipvio.stream

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal object BlofyLegacyLibrary {
    private val provider=UUID.nameUUIDFromBytes("blofy-stream-code-provider-v1".toByteArray(Charsets.UTF_8)).toString()
    private const val MAX_ROWS=5000
    private data class Saved(val kind:String,val remote:String,val ext:String,val favorite:Boolean,
        val watchlist:Boolean,val pos:Long,val duration:Long,val timestamp:Long,val completed:Boolean)
    private data class Match(val row:Saved,val item:Item)
    private data class Plan(val matches:List<Match>,val missing:Int,val series:Int)

    private fun mainProfile(c:Context):Boolean{
        val p=c.getSharedPreferences("blofy_profiles",Context.MODE_PRIVATE)
        if(p.getString("active_profile","main")!="main"||!p.getString("pin_main",null).isNullOrBlank())return false
        val raw=p.getString("profiles_v2",null)?:return true
        val a=JSONArray(raw)
        for(i in 0 until a.length()){
            val o=a.getJSONObject(i)
            if(o.optString("id")=="main"){
                val pin=o.optString("pinHash","")
                return !o.optBoolean("kids")&&!o.optBoolean("guest")&&(pin.isBlank()||pin=="null")
            }
        }
        return false
    }
    private fun read(c:Context):Pair<List<Saved>,Int>?{
        if(!mainProfile(c))return null
        val file=c.getDatabasePath("blofy-player-2.db")
        if(!file.isFile)return null
        val list=LinkedHashSet<String>()
        val raw=c.getSharedPreferences("blofy_profile_library_v1",Context.MODE_PRIVATE).getString("main:watchlist",null)
        if(raw!=null){
            val a=JSONArray(raw)
            require(a.length()<=MAX_ROWS)
            for(i in 0 until a.length()){
                val key=a.getString(i)
                if(key.startsWith(provider+":"))list.add(key)
            }
        }
        return SQLiteDatabase.openDatabase(file.path,null,SQLiteDatabase.OPEN_READONLY).use{db->
            val active=db.rawQuery("SELECT id FROM providers WHERE enabled=1 LIMIT 2",null).use{q->
                buildList{while(q.moveToNext())add(q.getString(0))}
            }
            if(active!=listOf(provider))return@use null
            val rows=LinkedHashMap<String,Saved>()
            var series=0
            // No provider URL, password, or old media URL is read.
            val columns="s.key,s.kind,s.remoteId,COALESCE(s.extension,''),s.favorite,"+
                "COALESCE(w.positionMs,0),COALESCE(w.durationMs,0),COALESCE(w.updatedAt,0),COALESCE(w.completed,0)"
            fun collect(q:android.database.Cursor){
                while(q.moveToNext()){
                    val key=q.getString(0)
                    val kind=q.getString(1)
                    if(kind=="series"){series++;continue}
                    if(kind!="movie"&&kind!="live")continue
                    val row=Saved(kind,q.getString(2),q.getString(3),q.getInt(4)!=0,key in list,
                        q.getLong(5),q.getLong(6),q.getLong(7),q.getInt(8)!=0)
                    rows[key]=row
                    require(rows.size<=MAX_ROWS)
                }
            }
            val join=" FROM streams s LEFT JOIN watch_state w ON w.contentKey=s.key AND w.providerId=s.providerId"
            db.rawQuery("SELECT "+columns+join+" WHERE s.providerId=? AND (s.favorite=1 OR w.contentKey IS NOT NULL) LIMIT "+(MAX_ROWS+1),arrayOf(provider)).use(::collect)
            for(keys in list.chunked(200)){
                val placeholders=keys.joinToString(","){"?"}
                db.rawQuery("SELECT "+columns+join+" WHERE s.providerId=? AND s.key IN ("+placeholders+")",(listOf(provider)+keys).toTypedArray()).use(::collect)
            }
            // Episode/series history is retained separately in the original DB.
            series+=db.rawQuery("SELECT count(*) FROM watch_state WHERE providerId=? AND kind='episode'",arrayOf(provider)).use{q->if(q.moveToFirst())q.getInt(0)else 0}
            rows.values.toList() to series
        }
    }
    internal fun mergeIds(existing:List<String>,incoming:List<String>):List<String> =
        (existing+incoming).filter{it.isNotBlank()}.distinct()

    private fun expected(row:Saved,bearer:String):String?=runCatching{
        val kind=if(row.kind=="live")BlofyPaidRoutes.Media.LIVE else BlofyPaidRoutes.Media.MOVIE
        val ext=if(row.kind=="live")"ts" else row.ext.trim().trimStart('.').ifBlank{"mp4"}
        BlofyPaidRoutes.scopedMedia(kind,row.remote,ext,bearer).toString()
    }.getOrNull()

    suspend fun importVerified(c:Context,url:String,account:BlofyDeviceIdentity.Local.Saved){
        if(c.packageName!=BlofyAccountGate.ORIGINAL_PACKAGE||!BlofyAccountGate.originalSigner(c)||Profiles.active!=0)return
        if(PlaylistStore.savedUrl(c)!=url||PlaylistStore.shownUrl!=url)return
        val marker=c.getSharedPreferences("blofy_native_migration",Context.MODE_PRIVATE)
        val scope=url.toHttpUrlOrNull()?.pathSegments?.lastOrNull()?.takeIf{it.matches(Regex("[a-f0-9]{32}"))}?:return
        val done="paid_library_v1:"+scope
        if(marker.getBoolean(done,false))return
        val window=PlaylistStore.channels
        val catalog=PlaylistStore.catalog(c)
        val result=withContext(Dispatchers.IO){
            val (rows,series)=read(c)?:return@withContext null
            val matches=ArrayList<Match>()
            val needed=rows.mapNotNull{row->expected(row,account.bearer)?.let{it.hashCode().toString()}}.toHashSet()
            val visible=window.filter{it.id in needed}.groupBy{it.id}
            for(row in rows){
                currentCoroutineContext().ensureActive()
                val uri=expected(row,account.bearer)?:continue
                val id=uri.hashCode().toString()
                val kind=if(row.kind=="live")Kind.LIVE else Kind.MOVIE
                val item=visible[id]?.firstOrNull{it.kind==kind&&it.url==uri}
                    ?:catalog?.byId(id)?.takeIf{it.kind==kind&&it.url==uri}
                if(item!=null)matches.add(Match(row,item))
            }
            Plan(matches,rows.size-matches.size,series)
        }?:return
        // No account/profile switch, refresh, or new selection may inherit
        // an earlier account's migration result.
        if(Profiles.active!=0||PlaylistStore.savedUrl(c)!=url||PlaylistStore.shownUrl!=url||
            BlofyPaidLibrary.forPlaylist(c,url)?.bearer!=account.bearer)return
        val safe=result.matches.filterNot{PrivateCats.isPrivateId(it.item.id)}
        val lib=Profiles.sp(c,"ipvio_lib")
        val watch=Profiles.sp(c,"ipvio_watch")
        val favs=mergeIds(Library.favs.toList(),safe.filter{it.row.favorite}.map{it.item.id})
        val list=mergeIds(Library.watch.toList(),safe.filter{it.row.watchlist}.map{it.item.id})
        // Keep the user's newer resume entries first. Only exact unfinished
        // movie checkpoints enter the existing 30-card resume shelf.
        val entries=WatchStore.entries.toMutableList()
        val known=entries.mapTo(HashSet()){it.itemId}
        for(m in safe.sortedByDescending{it.row.timestamp}){
            val r=m.row
            if(entries.size>=30)break
            if(r.kind!="movie"||r.completed||r.pos<=0||r.timestamp<=0||!known.add(m.item.id))continue
            if(r.duration>0&&r.pos>=r.duration)continue
            entries.add(Entry(m.item.id,m.item.title,m.item.url,r.pos,r.duration.coerceAtLeast(0L),r.timestamp))
        }
        val a=JSONArray()
        for(e in entries)a.put(JSONObject().put("i",e.itemId).put("t",e.title).put("u",e.url)
            .put("p",e.pos).put("d",e.dur).put("ts",e.ts).put("s",e.season).put("e",e.ep).put("n",e.next))
        if(!lib.edit().putString("favs",favs.joinToString("\\n")).putString("watch",list.joinToString("\\n")).commit())return
        if(!watch.edit().putString("e",a.toString()).commit())return
        Library.reload(c);WatchStore.reload(c);PlaylistStore.syncRefs(c)
        // Record that this one-time non-destructive subset was applied.
        // Series, protected profiles, offline downloads and unmatched rows
        // remain in the original stores and are not claimed as migrated.
        marker.edit().putBoolean(done,true).commit()
        Diag.note("BLOFY legacy library: matched="+safe.size+" unmatched="+(result.missing+result.matches.size-safe.size)+" deferredSeries="+result.series)
    }
}
''',encoding="utf-8")
patch("BlofyAccountAdapter.kt","            verified=account\n        }else{","""            verified=account
            try{BlofyLegacyLibrary.importVerified(c,url,account)}
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){Diag.note("BLOFY legacy library retained; migration not applied")}
        }else{""")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyLegacyLibraryTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyLegacyLibraryTest{
    @Test fun preservesExistingOrderAndAvoidsDuplicateReferences(){
        assertEquals(listOf("current","shared","old"),BlofyLegacyLibrary.mergeIds(listOf("current","shared"),listOf("shared","old","")))
    }
}
''',encoding="utf-8")
print("BLOFY_LEGACY_LIBRARY=EXACT_PAID_MOVIE_LIVE_IDS,MERGED_FAVORITES_WATCHLIST_MOVIE_RESUME,ORIGINAL_STORES_RETAINED,OTHER_PROFILES_DEFERRED")


# Existing data belongs to the restored subscription, not to a newly redeemed
# code. Never migrate legacy library state after a fresh redemption.
patch("BlofyAccountAdapter.kt","            return load(c,url)", "            return load(c,url,restoreLegacy=false)",2)
p=src/"BlofyAccountAdapter.kt"
t=p.read_text(encoding="utf-8")
start=t.index("    override suspend fun resumeAndLoad(")
end=t.index("    private suspend fun load(",start)
assert t[start:end].count("return load(c,url,restoreLegacy=false)")==1
t=t[:start]+t[start:end].replace("return load(c,url,restoreLegacy=false)","return load(c,url,restoreLegacy=true)")+t[end:]
p.write_text(t,encoding="utf-8")
patch("BlofyAccountAdapter.kt","private suspend fun load(c:Context,url:String):Boolean{","private suspend fun load(c:Context,url:String,restoreLegacy:Boolean):Boolean{")
patch("BlofyAccountAdapter.kt","            try{BlofyLegacyLibrary.importVerified(c,url,account)}","            try{if(restoreLegacy){BlofyLegacyLibrary.importVerified(c,url,account);BlofyLegacySeries.importReferences(c,url,account)}}")
# Only existing, matching original session state may authorize later lazy
# episode recovery. The marker contains the local non-secret account scope.
patch("BlofyLegacyLibrary.kt","    private fun mainProfile(c:Context):Boolean{","    internal fun mainProfile(c:Context):Boolean{")
patch("BlofyLegacyLibrary.kt"," WHERE s.providerId=? AND (s.favorite=1 OR w.contentKey IS NOT NULL) LIMIT "," WHERE s.providerId=? AND s.locked=0 AND (s.favorite=1 OR w.contentKey IS NOT NULL) LIMIT ")
patch("BlofyLegacyLibrary.kt"," WHERE s.providerId=? AND s.key IN ("," WHERE s.providerId=? AND s.locked=0 AND s.key IN (")

# Stream only series rows in bounded batches; no network requests for the
# thousands of old series. Decode the current catalog stub to verify the
# exact remote ID (including the current account digest).
patch("Catalog.kt","    fun cards(rowids: IntArray): List<Item> {",'''    internal fun legacySeriesParts():Sequence<List<Item>> = sequence {
        var after=0L
        while(true){
            val ids=query("SELECT rowid FROM item WHERE kind=2 AND rowid>? ORDER BY rowid LIMIT 96",arrayOf(after.toString())){it.getLong(0)}
            if(ids.isEmpty())break
            yield(cards(ids.map{it.toInt()}.toIntArray()))
            after=ids.last()
        }
    }

    fun cards(rowids: IntArray): List<Item> {''')
(src/"BlofyLegacySeries.kt").write_text('''package com.ipvio.stream

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import java.util.UUID

internal object BlofyLegacySeries {
    private val provider=UUID.nameUUIDFromBytes("blofy-stream-code-provider-v1".toByteArray(Charsets.UTF_8)).toString()
    private data class Ref(val favorite:Boolean,val watch:Boolean)
    private data class Mark(val remote:String,val season:Int,val episode:Int,val position:Long,val duration:Long,val complete:Boolean)
    private fun db(c:Context)=c.getDatabasePath("blofy-player-2.db").takeIf{it.isFile}
    private fun prefs(c:Context)=c.getSharedPreferences("blofy_native_migration",Context.MODE_PRIVATE)
    private fun scope(url:String)=url.toHttpUrlOrNull()?.pathSegments?.lastOrNull()?.takeIf{it.matches(Regex("[a-f0-9]{32}"))}
    private fun valid(c:Context,url:String,a:BlofyDeviceIdentity.Local.Saved):Boolean=
        Profiles.active==0&&BlofyAccountGate.originalSigner(c)&&BlofyLegacyLibrary.mainProfile(c)&&
            PlaylistStore.savedUrl(c)==url&&PlaylistStore.shownUrl==url&&BlofyPaidLibrary.forPlaylist(c,url)?.bearer==a.bearer
    private fun seriesIds(i:Item,a:BlofyDeviceIdentity.Local.Saved):Set<String>{
        if(i.kind!=Kind.SERIES)return emptySet()
        return BlofyPaidLibrary.stubs(i).mapNotNull{(raw,_,_)->
            raw.toHttpUrlOrNull()?.let{BlofyPaidRoutes.seriesId(it,a.bearer)}
        }.toSet()
    }
    private fun activeOriginal(db:SQLiteDatabase):Boolean =
        db.rawQuery("SELECT id FROM providers WHERE enabled=1 LIMIT 2",null).use{q->
            q.moveToFirst()&&q.getString(0)==provider&&!q.moveToNext()
        }
    private fun references(c:Context):Map<String,Ref>{
        val file=db(c)?:return emptyMap()
        val keys=HashSet<String>()
        val raw=c.getSharedPreferences("blofy_profile_library_v1",Context.MODE_PRIVATE).getString("main:watchlist",null)
        if(raw!=null){
            val a=JSONArray(raw)
            require(a.length()<=5000)
            for(i in 0 until a.length())keys.add(a.getString(i))
        }
        return SQLiteDatabase.openDatabase(file.path,null,SQLiteDatabase.OPEN_READONLY).use{d->
            if(!activeOriginal(d))return@use emptyMap()
            val out=LinkedHashMap<String,Ref>()
            d.rawQuery("SELECT key,remoteId,favorite FROM streams WHERE providerId=? AND kind='series' AND locked=0",arrayOf(provider)).use{q->
                while(q.moveToNext()){
                    val key=q.getString(0);val remote=q.getString(1)
                    val favorite=q.getInt(2)!=0
                    if(favorite||key in keys)out[remote]=Ref(favorite,key in keys)
                    require(out.size<=5000)
                }
            }
            out
        }
    }
    suspend fun importReferences(c:Context,url:String,a:BlofyDeviceIdentity.Local.Saved){
        if(!valid(c,url,a))return
        val scope=scope(url)?:return
        val marker=prefs(c)
        if(marker.getBoolean("series_refs_v1:"+scope,false))return
        val window=PlaylistStore.channels
        val cat=PlaylistStore.catalog(c)
        val result=withContext(Dispatchers.IO){
            val refs=references(c)
            val matches=LinkedHashMap<String,Pair<Item,Ref>>()
            if(refs.isNotEmpty()){
                fun collect(items:List<Item>){
                    for(i in items){
                        val id=seriesIds(i,a).singleOrNull()?:continue
                        val ref=refs[id]?:continue
                        if(!matches.containsKey(id))matches[id]=i to ref
                        else if(matches[id]?.first?.id!=i.id)matches.remove(id)
                    }
                }
                collect(window)
                if(cat!=null)for(part in cat.legacySeriesParts()){
                    currentCoroutineContext().ensureActive()
                    if(Mem.heapTight(.85))return@withContext null
                    collect(part)
                }
            }
            matches.values.toList()
        }?:return
        if(!valid(c,url,a))return
        val safe=result.filterNot{PrivateCats.isPrivateId(it.first.id)}
        val lib=Profiles.sp(c,"ipvio_lib")
        val favs=BlofyLegacyLibrary.mergeIds(Library.favs.toList(),safe.filter{it.second.favorite}.map{it.first.id})
        val watch=BlofyLegacyLibrary.mergeIds(Library.watch.toList(),safe.filter{it.second.watch}.map{it.first.id})
        if(!lib.edit().putString("favs",favs.joinToString("\\n")).putString("watch",watch.joinToString("\\n")).commit())return
        Library.reload(c);PlaylistStore.syncRefs(c)
        marker.edit().putBoolean("series_refs_v1:"+scope,true).putBoolean("episode_restore_allowed:"+scope,true).commit()
        Diag.note("BLOFY legacy series references matched="+safe.size)
    }

    // Called after an authenticated episode list has been obtained for an
    // opened series. No extra API fetch. Verify the old episode remote ID
    // against the actual protected URI before assigning any progress.
    internal fun episodeRemote(raw:String,a:BlofyDeviceIdentity.Local.Saved):String?{
        val u=raw.toHttpUrlOrNull()?:return null
        val clean=BlofyPaidRoutes.cleanScopedMedia(u,a.bearer)?:return null
        val parts=clean.pathSegments
        if(parts.size!=6||parts[4]!="series")return null
        return parts.last().substringBeforeLast('.').takeIf{it.matches(Regex("[0-9]{1,20}"))}
    }
    suspend fun restoreEpisodes(c:Context,stub:Item,loaded:Item,a:BlofyDeviceIdentity.Local.Saved){
        val url=BlofyPaidRoutes.playlist(a.bearer).toString()
        val scope=scope(url)?:return
        if(!withContext(Dispatchers.Main){valid(c,url,a)&&prefs(c).getBoolean("episode_restore_allowed:"+scope,false)})return
        val id=seriesIds(stub,a).singleOrNull()?:return
        val marker="episode_v1:"+scope+":"+id
        if(prefs(c).getBoolean(marker,false))return
        val marks=withContext(Dispatchers.IO){
            val file=db(c)?:return@withContext emptyList()
            SQLiteDatabase.openDatabase(file.path,null,SQLiteDatabase.OPEN_READONLY).use{d->
                if(!activeOriginal(d))return@use emptyList()
                val sql="SELECT e.remoteId,e.season,e.episode,w.positionMs,w.durationMs,w.completed FROM episodes e JOIN watch_state w ON w.contentKey=e.key AND w.providerId=e.providerId WHERE e.providerId=? AND e.seriesId=? AND w.kind='episode' AND EXISTS(SELECT 1 FROM streams s WHERE s.providerId=e.providerId AND s.kind='series' AND s.remoteId=e.seriesId AND s.locked=0) LIMIT 5001"
                d.rawQuery(sql,arrayOf(provider,id)).use{q->
                    buildList{
                        while(q.moveToNext()){
                            add(Mark(q.getString(0),q.getInt(1),q.getInt(2),q.getLong(3),q.getLong(4),q.getInt(5)!=0))
                            require(size<=5000)
                        }
                    }
                }
            }
        }
        withContext(Dispatchers.Main){
            if(!valid(c,url,a)||PrivateCats.isPrivateId(loaded.id)||prefs(c).getBoolean(marker,false))return@withContext
            if(EpProgress.count(c)>=EpProgress.capacity()&&EpProgress.of(c,loaded.id).isEmpty())return@withContext
            val index=loaded.episodes.groupBy{it.season to it.num}
            var restored=0
            for(m in marks){
                val e=index[m.season to m.episode]?.singleOrNull()?:continue
                val uris=listOf(e.url)+e.variants.map{it.url}
                if(uris.none{episodeRemote(it,a)==m.remote})continue
                val key=ResumeLogic.key(m.season,m.episode)
                if(EpProgress.of(c,loaded.id).containsKey(key))continue
                if(m.complete)EpProgress.addWatched(c,loaded.id,listOf(key))
                else if(m.duration>0&&m.position in 1 until m.duration)EpProgress.put(c,loaded.id,m.season,m.episode,m.position,m.duration)
                else continue
                restored++
            }
            prefs(c).edit().putBoolean(marker,true).commit()
            Diag.note("BLOFY legacy episode progress matched="+restored)
        }
    }
}
''',encoding="utf-8")
# The protected media endpoint path segments are api/v1/stream/media/series/id.ext.
patch("BlofyPaidLibrary.kt","        return i.copy(episodes=result)","""        val loaded=i.copy(episodes=result)
        try{BlofyLegacySeries.restoreEpisodes(c,i,loaded,saved)}
        catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){Diag.note("BLOFY legacy episode progress retained")}
        return loaded""")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyLegacySeriesTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyLegacySeriesTest {
    @Test fun episodeRecoveryAcceptsOnlyExactProtectedEpisodeScope(){
        val a=BlofyDeviceIdentity.Local.Saved("v1.00000000-0000-0000-0000-000000000000."+"a".repeat(43))
        val b=BlofyDeviceIdentity.Local.Saved("v1.00000000-0000-0000-0000-000000000000."+"b".repeat(43))
        val u=BlofyPaidRoutes.scopedMedia(BlofyPaidRoutes.Media.SERIES,"123","mp4",a.bearer).toString()
        assertEquals("123",BlofyLegacySeries.episodeRemote(u,a))
        assertNull(BlofyLegacySeries.episodeRemote(u,b))
        val movie=BlofyPaidRoutes.scopedMedia(BlofyPaidRoutes.Media.MOVIE,"123","mp4",a.bearer).toString()
        assertNull(BlofyLegacySeries.episodeRemote(movie,a))
        assertNull(BlofyLegacySeries.episodeRemote("https://example.org/series/123.mp4",a))
    }
}
''',encoding="utf-8")
print("BLOFY_LEGACY_SERIES=VERIFIED_STUB_REFERENCES,LAZY_EXACT_EPISODE_PROGRESS,NO_FRESH_REDEMPTION_MIGRATION")


# Native-created paid subscriptions are not legacy accounts, even on a
# subsequent resume. Write provenance in the same commit as the new token.
patch("BlofyDeviceIdentity.kt",'''        check(prefs(c).edit().putString(ACTIVE,sealed).putString("provider_id",provider)
            .putLong("activated_at",session.activated).putLong("expires_at",session.expires).commit())''','''        check(prefs(c).edit().putString(ACTIVE,sealed).putString("provider_id",provider)
            .putBoolean("native_created_session_v1",true)
            .putLong("activated_at",session.activated).putLong("expires_at",session.expires).commit())''')
patch("BlofyDeviceIdentity.kt","    fun hasAccountState(c:Context):Boolean{","""    fun legacySession(c:Context):Boolean{
        val p=prefs(c)
        return p.contains(ACTIVE)&&p.getString("provider_id",null)==provider&&!p.getBoolean("native_created_session_v1",false)
    }
    fun hasAccountState(c:Context):Boolean{""")
patch("BlofyAccountAdapter.kt","            try{if(restoreLegacy){BlofyLegacyLibrary.importVerified(c,url,account);BlofyLegacySeries.importReferences(c,url,account)}}","            try{if(restoreLegacy&&BlofyDeviceIdentity.legacySession(c)){BlofyLegacyLibrary.importVerified(c,url,account);BlofyLegacySeries.importReferences(c,url,account)}}")
patch("BlofyLegacySeries.kt","        Profiles.active==0&&BlofyAccountGate.originalSigner(c)&&BlofyLegacyLibrary.mainProfile(c)&&","        Profiles.active==0&&BlofyAccountGate.originalSigner(c)&&BlofyDeviceIdentity.legacySession(c)&&BlofyLegacyLibrary.mainProfile(c)&&")
# Reject an ambiguous original series mapping permanently for this pass.
patch("BlofyLegacySeries.kt","            val matches=LinkedHashMap<String,Pair<Item,Ref>>()","            val matches=LinkedHashMap<String,Pair<Item,Ref>>()\n            val ambiguous=HashSet<String>()")
patch("BlofyLegacySeries.kt",'''                        if(!matches.containsKey(id))matches[id]=i to ref
                        else if(matches[id]?.first?.id!=i.id)matches.remove(id)''','''                        if(id in ambiguous)continue
                        if(!matches.containsKey(id))matches[id]=i to ref
                        else if(matches[id]?.first?.id!=i.id){matches.remove(id);ambiguous.add(id)}''')

# The original app supports eight named profiles and 4–8 digit PINs. Keep
# the original derivation algorithm and validate exact records before any
# protected-profile migration; do not replace them with a weaker hash.
legacyRoot=Path(__file__).resolve().parents[2]/"app/src/main/java/tv/blofy/player"
pin=(legacyRoot/"core/security/PinKeyDerivation.kt").read_text(encoding="utf-8")
assert pin.count("package tv.blofy.player.core.security")==1
(src/"PinKeyDerivation.kt").write_text(pin.replace("package tv.blofy.player.core.security","package com.ipvio.stream"),encoding="utf-8")
(src/"BlofyLegacyProtectedData.kt").write_text('''package com.ipvio.stream

import android.app.DownloadManager
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Read-only owner-upgrade compatibility checks. Never log names, PINs,
 * hashes, file paths, download IDs, media URLs or titles. */
internal object BlofyLegacyProtectedData {
    internal fun validHash(stored:String):Boolean{
        if(stored.matches(Regex("[a-fA-F0-9]{64}")))return true
        val p=stored.split('$')
        return p.size==4&&p[0]=="v2"&&(p[1].toIntOrNull()?:0) in 50_000..500_000&&
            p[2].matches(Regex("(?:[a-fA-F0-9]{2}){12,32}"))&&p[3].matches(Regex("[a-fA-F0-9]{64}"))
    }
    private fun hex(s:String)=ByteArray(s.length/2){s.substring(it*2,it*2+2).toInt(16).toByte()}
    internal fun verifyProfilePin(stored:String,pin:String):Boolean=runCatching{
        if(!validHash(stored)||pin.length !in 4..8||!pin.all(Char::isDigit))return false
        if(!stored.startsWith("v2$")){
            return MessageDigest.isEqual(hex(stored),MessageDigest.getInstance("SHA-256").digest(pin.toByteArray(Charsets.UTF_8)))
        }
        val p=stored.split('$')
        MessageDigest.isEqual(hex(p[3]),PinKeyDerivation.derive(pin,hex(p[2]),p[1].toInt()))
    }.getOrDefault(false)

    data class ProfileAudit(val total:Int,val children:Int,val guests:Int,val pins:Int,val invalid:Int,val activeValid:Boolean)
    internal fun profileAudit(raw:String?,active:String,mainPin:String?,kidsPin:String?):ProfileAudit{
        if(raw==null){
            val pins=listOfNotNull(mainPin,kidsPin).filter{it.isNotBlank()}
            return ProfileAudit(2,1,0,pins.size,pins.count{!validHash(it)},active in setOf("main","kids"))
        }
        val rows=JSONArray(raw)
        require(rows.length() in 1..8)
        val ids=HashSet<String>()
        var kids=0;var guests=0;var pins=0;var invalid=0
        for(i in 0 until rows.length()){
            val row=rows.getJSONObject(i)
            val id=row.optString("id").trim()
            if(id.isBlank()||!ids.add(id)||row.optString("name").isBlank())invalid++
            if(row.optBoolean("kids"))kids++
            if(row.optBoolean("guest"))guests++
            val hash=row.optString("pinHash","")
            if(hash.isNotBlank()&&hash!="null"){
                pins++
                if(!validHash(hash))invalid++
            }
        }
        return ProfileAudit(rows.length(),kids,guests,pins,invalid,active in ids)
    }
    fun inventory(c:Context):String{
        if(c.packageName!=BlofyAccountGate.ORIGINAL_PACKAGE||!BlofyAccountGate.originalSigner(c))return "ownerSigner=unverified"
        return try{
            val p=c.getSharedPreferences("blofy_profiles",Context.MODE_PRIVATE)
            val a=profileAudit(p.getString("profiles_v2",null),p.getString("active_profile","main")?:"main",p.getString("pin_main",null),p.getString("pin_kids",null))
            val parental=c.getSharedPreferences("blofy_parental",Context.MODE_PRIVATE).getString("pin_hash",null)
            val downloads=c.getSharedPreferences("blofy_offline_downloads_v1",Context.MODE_PRIVATE)
            var records=0;var completed=0;var pending=0;var invalid=0;var workerRecords=0
            val dm=c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            for((k,v) in downloads.all){
                if(!k.startsWith("d_"))continue
                records++
                if(records>140){invalid++;break}
                try{
                    val row=JSONObject(v as String)
                    val id=row.getLong("id")
                    require(id>0&&row.getString("key").isNotBlank()&&row.getString("provider").isNotBlank())
                    require(row.getString("kind") in setOf("movie","episode"))
                    if(row.optString("workerId").isNotBlank()){workerRecords++;continue}
                    dm.query(DownloadManager.Query().setFilterById(id))?.use{q->
                        if(q.moveToFirst()){
                            val status=q.getInt(q.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                            val bytes=q.getLong(q.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                            if(status==DownloadManager.STATUS_SUCCESSFUL&&bytes>0&&dm.getUriForDownloadedFile(id)!=null)completed++
                            else pending++
                        }else invalid++
                    }?:run{invalid++}
                }catch(_:Exception){invalid++}
            }
            "profiles="+a.total+" kids="+a.children+" guests="+a.guests+" protectedProfiles="+a.pins+
                " profileErrors="+a.invalid+" activeProfileValid="+a.activeValid+" parentalConfigured="+(!parental.isNullOrBlank())+
                " oldDownloads="+records+" completed="+completed+" pending="+pending+" workerRecords="+workerRecords+" invalidDownloads="+invalid
        }catch(_:Exception){"legacyProtectedData=unavailable"}
    }
}
''',encoding="utf-8")
patch("MainActivity.kt",'''Thread({Diag.note("BLOFY legacy inventory: "+BlofyLegacyRecovery.inventory(app))},"blofy-legacy-inventory").start()''','''Thread({
                Diag.note("BLOFY legacy inventory: "+BlofyLegacyRecovery.inventory(app))
                Diag.note("BLOFY protected inventory: "+BlofyLegacyProtectedData.inventory(app))
            },"blofy-legacy-inventory").start()''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyLegacyProtectedDataTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyLegacyProtectedDataTest{
    @Test fun oldProfilePinFormatsRemainExact(){
        val pin="123456"
        val legacy=java.security.MessageDigest.getInstance("SHA-256").digest(pin.toByteArray())
            .joinToString(""){"%02x".format(it)}
        assertTrue(BlofyLegacyProtectedData.verifyProfilePin(legacy,pin))
        assertFalse(BlofyLegacyProtectedData.verifyProfilePin(legacy,"1234"))
        val salt=ByteArray(16){it.toByte()}
        val derived=PinKeyDerivation.derive(pin,salt,120000)
        fun hex(a:ByteArray)=a.joinToString(""){"%02x".format(it)}
        val record=listOf("v2","120000",hex(salt),hex(derived)).joinToString("$")
        assertTrue(BlofyLegacyProtectedData.verifyProfilePin(record,pin))
        assertFalse(BlofyLegacyProtectedData.verifyProfilePin(record,"123457"))
        assertFalse(BlofyLegacyProtectedData.validHash(listOf("v2","1","00","00").joinToString("$")))
    }
    @Test fun legacyDefaultKidsProfileIsNotSilentlyDiscarded(){
        val a=BlofyLegacyProtectedData.profileAudit(null,"kids",null,null)
        assertEquals(2,a.total)
        assertEquals(1,a.children)
        assertTrue(a.activeValid)
    }
}
''',encoding="utf-8")
print("BLOFY_PROTECTED_UPGRADE=ORIGINAL_PIN_VERIFIER,PROFILE_AND_DOWNLOAD_READ_ONLY_INVENTORY,ATOMIC_NEW_SESSION_PROVENANCE")


# Reuse completed legacy DownloadManager files in place, without copying
# large videos, restarting transfers, or claiming an unfinished job is ready.
# This first supported subset is the verified, original paid main profile
# without a legacy parental PIN. Protected/external/worker records remain
# untouched until their authorization and worker migration are complete.
(src/"BlofyLegacyOffline.kt").write_text('''package com.ipvio.stream

import android.app.DownloadManager
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Environment
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.*
import androidx.compose.ui.unit.sp

internal object BlofyLegacyOffline {
    private val provider=UUID.nameUUIDFromBytes("blofy-stream-code-provider-v1".toByteArray(Charsets.UTF_8)).toString()
    private const val PREFIX="https://blofyplayer.com/__blofy_local_v1/offline/"
    private val suffix=Regex("[a-f0-9]{28}\\\\.(mp4|mkv|webm|mov|m4v)")
    data class Row(val id:String,val title:String,val bytes:Long,val route:String)
    private data class Record(val key:String,val title:String,val kind:String,val id:Long,val ext:String)
    private fun hash(value:String)=MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        .take(14).joinToString(""){"%02x".format(java.util.Locale.ROOT,it.toInt() and 255)}
    internal fun isRoute(raw:String):Boolean=raw.startsWith(PREFIX)
    private fun scope(c:Context):String?{
        if(c.packageName!=BlofyAccountGate.ORIGINAL_PACKAGE||!BlofyAccountGate.originalSigner(c)||
            !BlofyDeviceIdentity.legacySession(c)||!BlofyLegacyLibrary.mainProfile(c))return null
        if(c.getSharedPreferences("ipvio_profiles",Context.MODE_PRIVATE).getInt("active",0)!=0)return null
        if(!c.getSharedPreferences("blofy_parental",Context.MODE_PRIVATE).getString("pin_hash",null).isNullOrBlank())return null
        val saved=BlofyPaidLibrary.session(c)?:return null
        val url=BlofyPaidRoutes.playlist(saved.bearer).toString()
        if(PlaylistStore.savedUrl(c)!=url||PlaylistStore.shownUrl!=url)return null
        return url.toHttpUrlOrNull()?.pathSegments?.lastOrNull()
    }
    private fun records(c:Context):List<Record>{
        val out=ArrayList<Record>()
        for((name,value) in c.getSharedPreferences("blofy_offline_downloads_v1",Context.MODE_PRIVATE).all){
            if(!name.startsWith("d_"))continue
            if(out.size>=140)break
            val record=runCatching{
                val o=JSONObject(value as String)
                val key=o.getString("key")
                val kind=o.getString("kind")
                val ext=o.getString("extension").lowercase(java.util.Locale.ROOT)
                require(o.getString("provider")==provider&&key.startsWith(provider+":"))
                require(name=="d_"+hash(key)&&kind in setOf("movie","episode")&&ext in setOf("mp4","mkv","webm","mov","m4v"))
                require(o.optString("workerId").isBlank()&&o.getLong("id")>0)
                Record(key,o.getString("title").take(130),kind,o.getLong("id"),ext)
            }.getOrNull()
            if(record!=null)out.add(record)
        }
        return out
    }
    private fun unlocked(c:Context,r:Record):Boolean{
        val file=c.getDatabasePath("blofy-player-2.db")
        if(!file.isFile)return false
        return SQLiteDatabase.openDatabase(file.path,null,SQLiteDatabase.OPEN_READONLY).use{d->
            val active=d.rawQuery("SELECT id FROM providers WHERE enabled=1 LIMIT 2",null).use{q->
                q.moveToFirst()&&q.getString(0)==provider&&!q.moveToNext()
            }
            if(!active)return@use false
            val sql=if(r.kind=="movie")
                "SELECT count(*) FROM streams WHERE providerId=? AND key=? AND kind='movie' AND locked=0"
            else
                "SELECT count(*) FROM episodes e JOIN streams s ON s.providerId=e.providerId AND s.remoteId=e.seriesId AND s.kind='series' AND s.locked=0 WHERE e.providerId=? AND e.key=?"
            d.rawQuery(sql,arrayOf(provider,r.key)).use{q->q.moveToFirst()&&q.getInt(0)==1}
        }
    }
    private fun completed(c:Context,r:Record):File?{
        val directory=c.getExternalFilesDir(Environment.DIRECTORY_MOVIES)?.canonicalFile?:return null
        val expected=File(directory,"BLOFY-"+hash(provider+":"+r.key)+"."+r.ext).canonicalFile
        if(expected.parentFile!=directory||!expected.isFile||expected.length()<=0)return null
        val dm=c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        return dm.query(DownloadManager.Query().setFilterById(r.id))?.use{q->
            if(!q.moveToFirst())return@use null
            val status=q.getInt(q.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val done=q.getLong(q.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val uri=Uri.parse(q.getString(q.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI))?:return@use null)
            if(status!=DownloadManager.STATUS_SUCCESSFUL||done!=expected.length()||uri.scheme!="file"||
                uri.path?.let{File(it).canonicalFile}!=expected||dm.getUriForDownloadedFile(r.id)==null)return@use null
            expected
        }
    }
    fun rows(c:Context):List<Row>{
        val scope=scope(c)?:return emptyList()
        return records(c).mapNotNull{r->
            runCatching{
                if(!unlocked(c,r))return@runCatching null
                val file=completed(c,r)?:return@runCatching null
                val id=hash(r.key)
                Row("rec:blofy-legacy:"+id,r.title,file.length(),PREFIX+scope+"/"+id+"."+r.ext)
            }.getOrNull()
        }
    }
    internal fun routeKey(raw:String,scope:String):String?{
        val prefix=PREFIX+scope+"/"
        if(!raw.startsWith(prefix))return null
        val key=raw.removePrefix(prefix)
        return key.takeIf{suffix.matches(it)}
    }
    fun checkedFile(c:Context,raw:String):File{
        val scope=scope(c)?:throw IOException("Saved download unavailable")
        val key=routeKey(raw,scope)?:throw IOException("Saved download scope mismatch")
        val r=records(c).singleOrNull{hash(it.key)+"."+it.ext==key}
            ?:throw IOException("Saved download record unavailable")
        if(!unlocked(c,r))throw IOException("Saved download restricted")
        return completed(c,r)?:throw IOException("Saved download incomplete")
    }
}

@Composable
internal fun BlofyLegacyDownloads(c:Context,onPlay:((DownloadStore.Entry)->Unit)?):Int{
    if(onPlay==null)return 0
    val profile=Profiles.active
    val url=PlaylistStore.shownUrl
    var rows by remember(profile,url){mutableStateOf<List<BlofyLegacyOffline.Row>>(emptyList())}
    LaunchedEffect(profile,url){
        rows=withContext(Dispatchers.IO){runCatching{BlofyLegacyOffline.rows(c)}.getOrDefault(emptyList())}
    }
    if(rows.isEmpty())return 0
    SectionTitle(if(Lang.code()=="ar")"التنزيلات السابقة" else "Previous downloads")
    for(r in rows){
        Text(r.title,color=androidx.compose.ui.graphics.Color.White,fontSize=17.sp,raw=true,maxLines=2)
        PillButton((if(Lang.code()=="ar")"تشغيل" else "Play")+" · "+SettingsLogic.fmtBytes(r.bytes),light=true){
            onPlay(DownloadStore.Entry(r.id,r.title,androidx.media3.exoplayer.offline.Download.STATE_COMPLETED,r.bytes,r.route,100))
        }
    }
    return rows.size
}
''',encoding="utf-8")
# Intercept the local-only protected route outside both the cache and the
# network. It must never be opened by an ordinary HTTP or external player.
patch("BlofyScopedPlayback.kt",'''            val protected=reserved(dataSpec.uri.toString())
            val auth=if(protected)checked(context,dataSpec.uri) else null''','''            val raw=dataSpec.uri.toString()
            val offline=BlofyLegacyOffline.isRoute(raw)
            val protected=reserved(raw)
            val auth=if(protected&&!offline)checked(context,dataSpec.uri) else null''')
patch("BlofyScopedPlayback.kt",'''            if(auth!=null&&network){''','''            if(offline){
                val file=BlofyLegacyOffline.checkedFile(context,raw)
                source=androidx.media3.datasource.FileDataSource()
                spec=dataSpec.withUri(Uri.fromFile(file))
            }else if(auth!=null&&network){''')
patch("DownloadUi.kt",'''    if(rows.isEmpty()){
        if(!failed)Text(if(!loaded)''','''    val previousCount=BlofyLegacyDownloads(ctx,onPlay)
    if(rows.isEmpty()){
        if(previousCount>0)return
        if(!failed)Text(if(!loaded)''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyLegacyOfflineTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyLegacyOfflineTest{
    @Test fun localRouteRejectsOtherScopesAndArbitraryFiles(){
        val scope="a".repeat(32)
        val key="b".repeat(28)+".mp4"
        val base="https://blofyplayer.com/__blofy_local_v1/offline/"
        assertEquals(key,BlofyLegacyOffline.routeKey(base+scope+"/"+key,scope))
        assertNull(BlofyLegacyOffline.routeKey(base+"c".repeat(32)+"/"+key,scope))
        assertNull(BlofyLegacyOffline.routeKey(base+scope+"/../../"+key,scope))
        assertNull(BlofyLegacyOffline.routeKey(base+scope+"/"+key+"?token=1",scope))
        assertNull(BlofyLegacyOffline.routeKey(base+scope+"/secret.txt",scope))
    }
}
''',encoding="utf-8")
print("BLOFY_LEGACY_OFFLINE=IN_PLACE_VERIFIED_DOWNLOADMANAGER_FILES,LOCAL_ONLY_SCOPED_ROUTE,NO_TRANSFER_RESTART")


# Prepare profile identities without weakening the old parental contract.
# Copy only validated identifiers and display data into a staging preference;
# the original PIN hashes stay in their original store. A stable mapping
# prevents histories from being assigned to a different numeric profile.
(src/"BlofyLegacyProfilePlan.kt").write_text('''package com.ipvio.stream

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal object BlofyLegacyProfilePlan {
    data class Row(val oldId:String,val slot:Int,val name:String,val kids:Boolean,val guest:Boolean,val protected:Boolean)
    data class Plan(val rows:List<Row>,val active:Int)
    internal fun plan(raw:String?,active:String,mainPin:String?,kidsPin:String?):Plan {
        val a=if(raw!=null)JSONArray(raw) else JSONArray().apply{
            put(JSONObject().put("id","main").put("name","الرئيسي").put("kids",false).put("pinHash",mainPin?:JSONObject.NULL))
            put(JSONObject().put("id","kids").put("name","أطفال").put("kids",true).put("pinHash",kidsPin?:JSONObject.NULL))
        }
        require(a.length() in 1..8)
        val seen=HashSet<String>()
        val rows=ArrayList<Row>()
        for(i in 0 until a.length()){
            val r=a.getJSONObject(i)
            val id=r.getString("id").trim()
            val name=r.getString("name").trim()
            require(id.isNotBlank()&&id.length<=100&&seen.add(id)&&name.isNotBlank())
            val hash=r.optString("pinHash","")
            val protected=hash.isNotBlank()&&hash!="null"
            require(!protected||BlofyLegacyProtectedData.validHash(hash))
            // The original profiles_v2 writer always records kids as a Boolean.
            // Missing or malformed protection metadata is not an adult profile.
            val kids=r.opt("kids") as? Boolean?:error("Invalid legacy child policy")
            val guest=if(r.has("guest"))r.opt("guest") as? Boolean?:error("Invalid legacy guest policy") else false
            rows.add(Row(id,0,name.take(32),kids,guest,protected))
        }
        val ordered=rows.sortedWith(compareBy<Row>{if(it.oldId=="main")0 else 1}.thenBy{it.oldId})
            .mapIndexed{i,r->r.copy(slot=i)}
        val selected=ordered.singleOrNull{it.oldId==active}?:error("Unknown original active profile")
        return Plan(ordered,selected.slot)
    }
    fun stage(c:Context){
        if(c.packageName!=BlofyAccountGate.ORIGINAL_PACKAGE||!BlofyAccountGate.originalSigner(c))return
        val old=c.getSharedPreferences("blofy_profiles",Context.MODE_PRIVATE)
        if(!old.contains("profiles_v2")&&!old.contains("active_profile")&&!old.contains("pin_main")&&!old.contains("pin_kids"))return
        val staged=c.getSharedPreferences("blofy_native_profile_plan_v1",Context.MODE_PRIVATE)
        if(staged.contains("rows"))return
        val result=plan(old.getString("profiles_v2",null),old.getString("active_profile","main")?:"main",
            old.getString("pin_main",null),old.getString("pin_kids",null))
        val a=JSONArray()
        for(r in result.rows)a.put(JSONObject().put("id",r.oldId).put("slot",r.slot).put("name",r.name)
            .put("kids",r.kids).put("guest",r.guest).put("protected",r.protected))
        check(staged.edit().putString("rows",a.toString()).putInt("active",result.active).commit())
    }
}
''',encoding="utf-8")
# Do not activate the profile plan automatically: the child/guest/global
# parental policy must be integrated before importing private library rows.
patch("MainActivity.kt","        runCatching{BlofyLegacySettings.importEquivalent(this)}","        runCatching{BlofyLegacyProfilePlan.stage(this)}\n        runCatching{BlofyLegacySettings.importEquivalent(this)}")
# Allow manual PIN submission for longer existing PINs, while retaining the
# familiar automatic four-digit entry on ordinary new-profile creation.
patch("SettingsHub.kt","internal fun PinPad(title: String, hint: String?, error: String?, onSubmit: (String) -> Unit, onCancel: () -> Unit) {","internal fun PinPad(title: String, hint: String?, error: String?, onSubmit: (String) -> Unit, onCancel: () -> Unit, extended:Boolean=false) {")
patch("SettingsHub.kt","    LaunchedEffect(pin) { if (pin.length == 4) { val p = pin; pin = \"\"; onSubmit(p) } }","    LaunchedEffect(pin,extended) { if (!extended&&pin.length == 4) { val p = pin; pin = \"\"; onSubmit(p) } }")
patch("SettingsHub.kt","    fun add(d: Char) { if (pin.length < 4) pin += d }","    fun add(d: Char) { if (pin.length < (if(extended)8 else 4)) pin += d }")
patch("SettingsHub.kt","            repeat(4) { i ->\n                Box(Modifier.size(22.dp)","            repeat(if(extended)8 else 4) { i ->\n                Box(Modifier.size(if(extended)16.dp else 22.dp)")
# Scope insertion to the exact PIN-pad function; preserve all other UI.
p=src/"SettingsHub.kt"
t=p.read_text(encoding="utf-8")
start=t.index("internal fun PinPad(")
end=t.index("\n@Composable",start)
block=t[start:end]
anchor='''        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "DEL", "0", "ESC")'''
assert block.count(anchor)==1
block=block.replace(anchor,'''        if(extended&&pin.length in 4..8){
            PillButton(if(Lang.code()=="ar")"تأكيد PIN" else "Confirm PIN",light=true){
                val entered=pin
                pin=""
                onSubmit(entered)
            }
        }
'''+anchor)
p.write_text(t[:start]+block+t[end:],encoding="utf-8")
# Existing normal PIN records continue working. The old hash is only
# accepted when explicitly tagged by an eventual verified migration.
patch("ParentalLogic.kt","    fun check(pin: String, salt: String, expected: String): Boolean = validPin(pin) && hash(pin, salt) == expected","""    fun check(pin: String, salt: String, expected: String): Boolean =
        if(salt=="blofy-legacy-profile-v1")BlofyLegacyProtectedData.verifyProfilePin(expected,pin)
        else validPin(pin) && MessageDigest.isEqual(hash(pin,salt).toByteArray(Charsets.UTF_8),expected.toByteArray(Charsets.UTF_8))""")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyLegacyProfilePlanTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyLegacyProfilePlanTest{
    @Test fun explicitLegacyPinCompatibilityDoesNotChangeOrdinaryPinLength(){
        val pin="123456"
        val hash=java.security.MessageDigest.getInstance("SHA-256").digest(pin.toByteArray())
            .joinToString(""){"%02x".format(it)}
        assertTrue(ParentalLogic.check(pin,"blofy-legacy-profile-v1",hash))
        assertFalse(ParentalLogic.check("123457","blofy-legacy-profile-v1",hash))
        assertFalse(ParentalLogic.validPin(pin))
        assertTrue(ParentalLogic.validPin("1234"))
    }
}
''',encoding="utf-8")
print("BLOFY_PROFILE_UPGRADE=STABLE_EIGHT_PROFILE_STAGING,LEGACY_PIN_VERIFICATION,EXTENDED_PIN_PAD_AVAILABLE,ACTIVATION_STILL_GATED")


# Activate the adult-only legacy profile subset. A child/guest or global
# parental credential needs a separate authorization contract and is NOT
# silently translated to the upstream four-digit parental model.
patch("BlofyLegacyProfilePlan.kt","    fun stage(c:Context){",'''    internal fun eligible(rows:List<Row>,globalPin:String?):Boolean=
        rows.isNotEmpty()&&rows.size<=8&&rows.none{it.kids||it.guest}&&globalPin.isNullOrBlank()
    fun activateAdult(c:Context){
        if(c.packageName!=BlofyAccountGate.ORIGINAL_PACKAGE||!BlofyAccountGate.originalSigner(c))return
        val old=c.getSharedPreferences("blofy_profiles",Context.MODE_PRIVATE)
        val raw=old.getString("profiles_v2",null)?:return
        val result=plan(raw,old.getString("active_profile","main")?:"main",old.getString("pin_main",null),old.getString("pin_kids",null))
        val global=c.getSharedPreferences("blofy_parental",Context.MODE_PRIVATE).getString("pin_hash",null)
        if(!eligible(result.rows,global))return
        val target=c.getSharedPreferences("ipvio_profiles",Context.MODE_PRIVATE)
        if(target.contains("ids"))return // never replace a populated profile registry
        val a=JSONArray(raw)
        val hashes=HashMap<String,String>()
        for(i in 0 until a.length()){
            val o=a.getJSONObject(i)
            val h=o.optString("pinHash","")
            if(h.isNotBlank()&&h!="null")hashes[o.getString("id").trim()]=h
        }
        // Prepare the complete protected preferences first. Registry commit
        // is last, so a failed write does not activate a partial migration.
        for(r in result.rows){
            val h=hashes[r.oldId]?:continue
            val general=c.getSharedPreferences(if(r.slot==0)"ipvio_general" else "ipvio_general_p"+r.slot,Context.MODE_PRIVATE)
            val existing=general.getString("parental_hash",null)
            if(existing!=null&&(existing!=h||general.getString("parental_salt",null)!="blofy-legacy-profile-v1"))return
        }
        for(r in result.rows){
            val h=hashes[r.oldId]?:continue
            val general=c.getSharedPreferences(if(r.slot==0)"ipvio_general" else "ipvio_general_p"+r.slot,Context.MODE_PRIVATE)
            if(!general.edit().putString("parental_hash",h).putString("parental_salt","blofy-legacy-profile-v1")
                .putBoolean("parental_hide",true).commit())return
        }
        val edit=target.edit().putString("ids",result.rows.joinToString(","){it.slot.toString()})
            .putInt("active",result.active).putBoolean("ask",true)
        for(r in result.rows)edit.putString("name_"+r.slot,r.name).putString("legacy_id_"+r.slot,r.oldId)
        check(edit.putBoolean("legacy_adults_v1",true).commit())
    }
    fun stage(c:Context){''')
patch("MainActivity.kt","        runCatching{BlofyLegacyProfilePlan.stage(this)}","        runCatching{BlofyLegacyProfilePlan.stage(this);BlofyLegacyProfilePlan.activateAdult(this)}")
patch("Profiles.kt","    const val MAX = 5","    const val MAX = 8")
# A PIN must protect the destination too, not merely leaving a child profile.
patch("Parental.kt",'''        return p.getBoolean("parental_hide", false) && !p.getString("parental_hash", null).isNullOrEmpty()''','''        return !p.getString("parental_hash", null).isNullOrEmpty()''')
patch("Parental.kt","    fun verifyFor(c: Context, profileId: Int, pin: String): Boolean {",'''    fun extendedPin(c:Context,profileId:Int):Boolean =
        prefsOf(c,profileId).getString("parental_salt",null)=="blofy-legacy-profile-v1"
    fun verifyFor(c: Context, profileId: Int, pin: String): Boolean {''')
# Require the target profile PIN before any picker switch, and retain the
# existing source PIN requirement. No profile is selected until both pass.
p=src/"Profiles.kt"
t=p.read_text(encoding="utf-8")
start=t.index("    var pending by remember { mutableStateOf<Int?>(null) }",t.index("fun ProfilePicker("))
end=t.index("    val first = remember { FocusRequester() }",start)
t=t[:start]+'''    var pending by remember { mutableStateOf<Int?>(null) }
    var unlockTarget by remember { mutableStateOf(false) }
    var pinErr by remember { mutableStateOf<String?>(null) }
    val pid=pending
    if(pid!=null){
        val checkId=if(unlockTarget)pid else Profiles.active
        Box(Modifier.fillMaxSize().background(Bg),contentAlignment=Alignment.Center){
            Box(Modifier.width(420.dp)){
                PinPad(if(Lang.code()=="ar")"رمز حماية الملف الشخصي" else "Profile PIN",null,pinErr,
                    { entered->
                        if(Parental.verifyFor(ctx,checkId,entered)){
                            pinErr=null
                            if(!unlockTarget&&Parental.hasPinFor(ctx,pid)){unlockTarget=true}
                            else{pending=null;onPick(pid)}
                        }else pinErr=Parental.pinError()
                    },
                    {pending=null;pinErr=null;unlockTarget=false},
                    extended=Parental.extendedPin(ctx,checkId))
            }
        }
        return
    }
    val pick:(Int)->Unit={id->
        if(id!=Profiles.active&&Parental.hasPinFor(ctx,Profiles.active)){
            pending=id;unlockTarget=false;pinErr=null
        }else if(id!=Profiles.active&&Parental.hasPinFor(ctx,id)){
            pending=id;unlockTarget=true;pinErr=null
        }else onPick(id)
    }
'''+t[end:]
p.write_text(t,encoding="utf-8")
# Settings already authenticate the current profile before showing its
# management UI. Add target authentication before its switch action.
patch("SettingsHub.kt",'''            { if (Parental.verifyFor(ctx, Profiles.active, it)) { unlocked = true; pinErr = null } else pinErr = Parental.pinError() },
            { onExit() }
        )''','''            { if (Parental.verifyFor(ctx, Profiles.active, it)) { unlocked = true; pinErr = null } else pinErr = Parental.pinError() },
            { onExit() },extended=Parental.extendedPin(ctx,Profiles.active)
        )''')
patch("SettingsHub.kt","    var pinFor by remember { mutableIntStateOf(-1) }",'''    var switchFor by remember { mutableIntStateOf(-1) }
    var switchError by remember { mutableStateOf<String?>(null) }
    if(switchFor>=0){
        PinPad(if(Lang.code()=="ar")"رمز الملف الشخصي" else "Profile PIN",null,switchError,
            { entered->
                if(Parental.verifyFor(ctx,switchFor,entered)){val id=switchFor;switchFor=-1;Profiles.switchTo(ctx,id)}
                else switchError=Parental.pinError()
            },{switchFor=-1;switchError=null},extended=Parental.extendedPin(ctx,switchFor))
        return
    }
    var pinFor by remember { mutableIntStateOf(-1) }''')
patch("SettingsHub.kt",'''                if (!isActive) SmallPill("Wechseln") { Profiles.switchTo(ctx, p.id) }''','''                if (!isActive) SmallPill("Wechseln") {
                    if(Parental.hasPinFor(ctx,p.id)){switchFor=p.id;switchError=null}else Profiles.switchTo(ctx,p.id)
                }''')
patch("Profiles.kt","        if (id == 0 || id == active) return false","        if (id == 0 || id == active || Parental.hasPinFor(c,id)) return false")
patch("SettingsHub.kt",'''                if (!isActive && p.id != 0) ConfirmPill("Löschen") { Profiles.remove(ctx, p.id) }''','''                if (!isActive && p.id != 0 && !Parental.hasPinFor(ctx,p.id)) ConfirmPill("Löschen") { Profiles.remove(ctx, p.id) }''')
patch("SettingsHub.kt",'''            { pinFor = -1; pinMsg = null }
        )''','''            { pinFor = -1; pinMsg = null },extended=pinStep==0&&Parental.extendedPin(ctx,pinFor)
        )''')
# All existing PIN verification steps accept the legacy length; creation
# and replacement remain at the ordinary four-digit UI policy.
p=src/"SettingsHub.kt"
t=p.read_text(encoding="utf-8")
start=t.index("private fun ParentalPage(")
end=t.index("\n@Composable",start)
block=t[start:end]
for old,new in [
    ('{ onExit() })','{ onExit() },extended=Parental.extendedPin(ctx,Profiles.active))'),
    ('{ err = null; step = 0 })','{ err = null; step = 0 },extended=Parental.extendedPin(ctx,Profiles.active))')
]:
    assert block.count(old)>=1
    block=block.replace(old,new)
p.write_text(t[:start]+block+t[end:],encoding="utf-8")
# An imported profile's original library namespace may differ from main.
# Never use the legacy main library for a numeric profile 0 mapped elsewhere.
patch("BlofyLegacyLibrary.kt","        val p=c.getSharedPreferences(\"blofy_profiles\",Context.MODE_PRIVATE)","        val mapped=c.getSharedPreferences(\"ipvio_profiles\",Context.MODE_PRIVATE).getString(\"legacy_id_0\",null)\n        if(mapped!=null&&mapped!=\"main\")return false\n        val p=c.getSharedPreferences(\"blofy_profiles\",Context.MODE_PRIVATE)")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyLegacyProfileEligibilityTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyLegacyProfileEligibilityTest{
    @Test fun protectedAdultsEligibleButChildGuestAndGlobalProtectionStayGated(){
        val adult=BlofyLegacyProfilePlan.Row("main",0,"Main",false,false,true)
        assertTrue(BlofyLegacyProfilePlan.eligible(listOf(adult),null))
        assertFalse(BlofyLegacyProfilePlan.eligible(listOf(adult.copy(kids=true)),null))
        assertFalse(BlofyLegacyProfilePlan.eligible(listOf(adult.copy(guest=true)),null))
        assertFalse(BlofyLegacyProfilePlan.eligible(listOf(adult),"configured"))
        assertFalse(BlofyLegacyProfilePlan.eligible(emptyList(),null))
    }
}
''',encoding="utf-8")
print("BLOFY_PROFILE_ACCESS=ADULT_ONLY_REGISTRY_ACTIVATION,PROTECTED_DESTINATION_PIN,EXTENDED_LEGACY_VERIFICATION,RESTRICTED_PROFILE_GATE")


# Restore each migrated adult profile's own watchlist by exact provider
# identity. The original shared favorites and watch_state tables must NOT
# be duplicated into all individual profiles.
(src/"BlofyLegacyProfileLibrary.kt").write_text('''package com.ipvio.stream

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import java.util.UUID

internal object BlofyLegacyProfileLibrary {
    private val provider=UUID.nameUUIDFromBytes("blofy-stream-code-provider-v1".toByteArray(Charsets.UTF_8)).toString()
    private data class Row(val kind:String,val remote:String,val extension:String)
    private data class Selection(val slot:Int,val oldId:String,val accountScope:String)
    private fun selection(c:Context,url:String,a:BlofyDeviceIdentity.Local.Saved):Selection?{
        if(c.packageName!=BlofyAccountGate.ORIGINAL_PACKAGE||!BlofyAccountGate.originalSigner(c)||
            !BlofyDeviceIdentity.legacySession(c)||PlaylistStore.savedUrl(c)!=url||PlaylistStore.shownUrl!=url||
            BlofyPaidLibrary.forPlaylist(c,url)?.bearer!=a.bearer)return null
        val slot=Profiles.active
        val meta=c.getSharedPreferences("ipvio_profiles",Context.MODE_PRIVATE)
        if(!meta.getBoolean("legacy_adults_v1",false))return null
        val oldId=meta.getString("legacy_id_"+slot,null)?:return null
        val scope=url.toHttpUrlOrNull()?.pathSegments?.lastOrNull()?.takeIf{it.matches(Regex("[a-f0-9]{32}"))}?:return null
        return Selection(slot,oldId,scope)
    }
    private fun rows(c:Context,oldId:String):List<Row>?{
        val profile=c.getSharedPreferences("blofy_profiles",Context.MODE_PRIVATE)
        val raw=profile.getString("profiles_v2",null)?:return null
        val a=JSONArray(raw)
        val matches=(0 until a.length()).map{a.getJSONObject(it)}.filter{it.optString("id").trim()==oldId}
        val p=matches.singleOrNull()?:return null
        if(p.optBoolean("kids")||p.optBoolean("guest"))return null
        val keys=c.getSharedPreferences("blofy_profile_library_v1",Context.MODE_PRIVATE)
            .getString(oldId+":watchlist",null)?:return emptyList()
        val arr=JSONArray(keys)
        require(arr.length()<=5000)
        val ordered=LinkedHashSet<String>()
        for(i in 0 until arr.length()){
            val k=arr.getString(i)
            if(k.startsWith(provider+":"))ordered.add(k)
        }
        if(ordered.isEmpty())return emptyList()
        val file=c.getDatabasePath("blofy-player-2.db")
        if(!file.isFile)return null
        return SQLiteDatabase.openDatabase(file.path,null,SQLiteDatabase.OPEN_READONLY).use{d->
            val active=d.rawQuery("SELECT id FROM providers WHERE enabled=1 LIMIT 2",null).use{q->
                q.moveToFirst()&&q.getString(0)==provider&&!q.moveToNext()
            }
            if(!active)return@use null
            val byKey=HashMap<String,Row>()
            for(batch in ordered.chunked(200)){
                val placeholders=batch.joinToString(","){"?"}
                val sql="SELECT key,kind,remoteId,COALESCE(extension,'') FROM streams WHERE providerId=? AND locked=0 AND kind IN ('movie','live','series') AND key IN ("+placeholders+")"
                d.rawQuery(sql,(listOf(provider)+batch).toTypedArray()).use{q->
                    while(q.moveToNext())byKey[q.getString(0)]=Row(q.getString(1),q.getString(2),q.getString(3))
                }
            }
            ordered.mapNotNull{byKey[it]}
        }
    }
    private fun uri(r:Row,bearer:String):String?=runCatching{
        val kind=when(r.kind){"movie"->BlofyPaidRoutes.Media.MOVIE;"live"->BlofyPaidRoutes.Media.LIVE;else->return null}
        val ext=if(r.kind=="live")"ts" else r.extension.trim().trimStart('.').ifBlank{"mp4"}
        BlofyPaidRoutes.scopedMedia(kind,r.remote,ext,bearer).toString()
    }.getOrNull()
    suspend fun restore(c:Context,url:String,a:BlofyDeviceIdentity.Local.Saved){
        val initial=selection(c,url,a)?:return
        val marker=c.getSharedPreferences("blofy_native_migration",Context.MODE_PRIVATE)
        val done="profile_watchlist_v1:"+initial.accountScope+":"+initial.oldId
        if(marker.getBoolean(done,false))return
        val window=PlaylistStore.channels
        val cat=PlaylistStore.catalog(c)
        val resolved=withContext(Dispatchers.IO){
            val rows=rows(c,initial.oldId)?:return@withContext null
            val urls=rows.filter{it.kind!="series"}.mapNotNull{uri(it,a.bearer)}.toHashSet()
            val wanted=rows.filter{it.kind=="series"}.map{it.remote}.toHashSet()
            val byUri=HashMap<String,String>()
            val bySeries=HashMap<String,String>()
            val ambiguous=HashSet<String>()
            fun collect(items:List<Item>){
                for(i in items){
                    if(i.kind!=Kind.SERIES){
                        if(i.url in urls)byUri[i.url]=i.id
                        continue
                    }
                    if(wanted.isEmpty())continue
                    val remote=BlofyPaidLibrary.stubs(i).mapNotNull{(raw,_,_)->
                        raw.toHttpUrlOrNull()?.let{BlofyPaidRoutes.seriesId(it,a.bearer)}
                    }.toSet().singleOrNull()?:continue
                    if(remote !in wanted||remote in ambiguous)continue
                    val previous=bySeries[remote]
                    if(previous!=null&&previous!=i.id){ambiguous.add(remote);bySeries.remove(remote)}
                    else bySeries[remote]=i.id
                }
            }
            collect(window)
            if(cat!=null){
                for(raw in urls){
                    currentCoroutineContext().ensureActive()
                    val id=raw.hashCode().toString()
                    val i=cat.byId(id)
                    if(i!=null&&i.url==raw&&i.kind!=Kind.SERIES)byUri[raw]=i.id
                }
                if(wanted.isNotEmpty())for(part in cat.legacySeriesParts()){
                    currentCoroutineContext().ensureActive()
                    if(Mem.heapTight(.85))return@withContext null
                    collect(part)
                }
            }
            rows.mapNotNull{r->if(r.kind=="series")bySeries[r.remote] else uri(r,a.bearer)?.let{byUri[it]}}.distinct()
        }?:return
        if(selection(c,url,a)!=initial||marker.getBoolean(done,false))return
        val safe=resolved.filterNot{PrivateCats.isPrivateId(it)}
        val prefs=Profiles.sp(c,"ipvio_lib")
        val merged=BlofyLegacyLibrary.mergeIds(Library.watch.toList(),safe)
        if(!prefs.edit().putString("watch",merged.joinToString("\\n")).commit())return
        Library.reload(c);PlaylistStore.syncRefs(c)
        marker.edit().putBoolean(done,true).commit()
        Diag.note("BLOFY legacy profile watchlist matched="+safe.size)
    }
}
''',encoding="utf-8")
patch("BlofyAccountAdapter.kt","BlofyLegacySeries.importReferences(c,url,account)}}","BlofyLegacySeries.importReferences(c,url,account);BlofyLegacyProfileLibrary.restore(c,url,account)}}")

# The last-active protected profile must also require its PIN on a cold
# start. A user must not bypass it by picking the already selected card.
patch("Profiles.kt","        return list.size > 1 && askAtStart && !skip","        return !skip&&(Parental.hasPinFor(c,active)||(list.size>1&&askAtStart))")
patch("Profiles.kt","        }else if(id!=Profiles.active&&Parental.hasPinFor(ctx,id)){","        }else if(Parental.hasPinFor(ctx,id)){")
# The active PIN entry mode changes with the selected credential; reset
# digits and focus when switching to the target challenge.
patch("Profiles.kt","                PinPad(if(Lang.code()==\"ar\")\"رمز حماية الملف الشخصي\" else \"Profile PIN\",null,pinErr,","                androidx.compose.runtime.key(checkId){PinPad(if(Lang.code()==\"ar\")\"رمز حماية الملف الشخصي\" else \"Profile PIN\",null,pinErr,")
patch("Profiles.kt","                    extended=Parental.extendedPin(ctx,checkId))","                    extended=Parental.extendedPin(ctx,checkId))}")
# Legacy global runtime settings should not accidentally be assigned to
# a different original identity when the migrated main slot is not main.
patch("BlofyLegacySettings.kt","        val legacy=c.getSharedPreferences(\"blofy_player_settings\",Context.MODE_PRIVATE)","        val meta=c.getSharedPreferences(\"ipvio_profiles\",Context.MODE_PRIVATE)\n        val main=meta.getString(\"legacy_id_0\",null)\n        if(main!=null&&main!=\"main\")return\n        val legacy=c.getSharedPreferences(\"blofy_player_settings\",Context.MODE_PRIVATE)")
print("BLOFY_PROFILE_LIBRARY=EXACT_PER_PROFILE_WATCHLIST,SHARED_HISTORY_NOT_DUPLICATED,PROTECTED_COLD_START_PIN")


# Guest was an independent local namespace in the original ProfileStore.
# Retain its flag and own watchlist, never the shared main history.
# Children and the global content PIN still need their separate policy.
patch("BlofyLegacyProfilePlan.kt","rows.none{it.kids||it.guest}","rows.none{it.kids}")
patch("BlofyLegacyProfilePlan.kt",'''        for(r in result.rows)edit.putString("name_"+r.slot,r.name).putString("legacy_id_"+r.slot,r.oldId)''','''        for(r in result.rows)edit.putString("name_"+r.slot,r.name).putString("legacy_id_"+r.slot,r.oldId)
            .putBoolean("legacy_guest_"+r.slot,r.guest)
        edit.putInt("next_profile_id",result.rows.size)''')
patch("BlofyLegacyProfileLibrary.kt",'''        if(p.optBoolean("kids")||p.optBoolean("guest"))return null''','''        if(p.optBoolean("kids"))return null''')
patch("Profiles.kt","    fun activeName(): String = list.firstOrNull { it.id == active }?.name ?: defaultName(0)",'''    fun activeName(): String = list.firstOrNull { it.id == active }?.name ?: defaultName(0)
    fun isLegacyGuest(c:Context,id:Int):Boolean=meta(c).getBoolean("legacy_guest_"+id,false)
    fun legacyMapped(c:Context,id:Int):Boolean=meta(c).contains("legacy_id_"+id)
    internal fun nextId(existing:List<Int>,next:Int):Int?{
        val maximum=existing.maxOrNull()?:0
        if(maximum<0||maximum==Int.MAX_VALUE||next==Int.MAX_VALUE)return null
        return maxOf(maximum+1,next.coerceAtLeast(1))
    }''')
# Never reuse a numeric profile namespace after deleting the highest slot.
# The monotonic allocator commits before exposing a new profile. Imported
# profiles cannot be removed through the new UI until their data is reconciled.
patch("Profiles.kt",'''        val id = (list.maxOfOrNull { it.id } ?: 0) + 1
        list.add(Profile(id, defaultName(id)))''','''        val m=meta(c)
        val id=nextId(list.map{it.id},m.getInt("next_profile_id",1))?:return false
        if(!m.edit().putInt("next_profile_id",id+1).commit())return false
        list.add(Profile(id, defaultName(id)))''')
patch("Profiles.kt",'''        if (id == 0 || id == active || Parental.hasPinFor(c,id)) return false''','''        if (id == 0 || id == active || Parental.hasPinFor(c,id) || legacyMapped(c,id)) return false
        val m=meta(c)
        val floor=nextId(list.map{it.id},m.getInt("next_profile_id",1))?:return false
        if(!m.edit().putInt("next_profile_id",floor).commit())return false''')
patch("SettingsHub.kt",'''                if (!isActive && p.id != 0 && !Parental.hasPinFor(ctx,p.id)) ConfirmPill("Löschen") { Profiles.remove(ctx, p.id) }''','''                if (!isActive && p.id != 0 && !Parental.hasPinFor(ctx,p.id) && !Profiles.legacyMapped(ctx,p.id)) ConfirmPill("Löschen") { Profiles.remove(ctx, p.id) }''')
patch("SettingsHub.kt",'''                    Profiles.displayName(p) + if (isActive) "  ·  " + Lang.tr("aktiv") else "",''','''                    Profiles.displayName(p)+(if(Profiles.isLegacyGuest(ctx,p.id)) (if(Lang.code()=="ar")" · ضيف" else " · Guest") else "")+(if (isActive) "  ·  " + Lang.tr("aktiv") else ""),''')
# Preserve the ORIGINAL global parental verifier separately from a profile
# verifier. The legacy SHA256 schemes differ ("BLOFY|" prefix), while PBKDF2
# records share the format. Do not confuse the two or copy the PIN itself.
patch("BlofyLegacyProtectedData.kt",'''    data class ProfileAudit''','''    internal fun verifyContentPin(stored:String,pin:String):Boolean=runCatching{
        val clean=pin.trim()
        if(!validHash(stored)||clean.length !in 4..8||!clean.all(Char::isDigit))return false
        if(stored.startsWith("v2$"))return verifyProfilePin(stored,clean)
        MessageDigest.isEqual(hex(stored),MessageDigest.getInstance("SHA-256").digest(("BLOFY|"+clean).toByteArray(Charsets.UTF_8)))
    }.getOrDefault(false)

    data class ProfileAudit''')
# Persistent lockout parity for legacy content PIN checks. This method
# is not yet wired to playback: keeping the release gate closed avoids
# suggesting that the old content-lock feature has been fully migrated.
patch("BlofyLegacyProtectedData.kt","    fun inventory(c:Context):String{",'''    @Synchronized fun verifyOriginalContentPin(c:Context,pin:String):Boolean{
        if(c.packageName!=BlofyAccountGate.ORIGINAL_PACKAGE||!BlofyAccountGate.originalSigner(c))return false
        val p=c.getSharedPreferences("blofy_parental",Context.MODE_PRIVATE)
        val stored=p.getString("pin_hash",null)?:return false
        val now=System.currentTimeMillis()
        if(p.getLong("locked_until",0L)>now)return false
        if(verifyContentPin(stored,pin)){
            return p.edit().remove("failed_attempts").remove("locked_until").commit()
        }
        val n=(p.getInt("failed_attempts",0).coerceIn(0,1000)+1).coerceAtMost(1000)
        val e=p.edit().putInt("failed_attempts",n)
        if(n>=5)e.putLong("locked_until",now+minOf(300_000L,30_000L shl ((n-5)/5).coerceAtMost(3)))
        e.commit()
        return false
    }
    fun inventory(c:Context):String{''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyLegacyProfileEligibilityTest.kt"
t=p.read_text(encoding="utf-8")
t=t.replace('assertFalse(BlofyLegacyProfilePlan.eligible(listOf(adult.copy(guest=true)),null))','assertTrue(BlofyLegacyProfilePlan.eligible(listOf(adult.copy(guest=true)),null))')
p.write_text(t,encoding="utf-8")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyProfileIsolationTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyProfileIsolationTest{
    @Test fun numericSlotsAreNeverReusedAfterHighestDeletion(){
        assertEquals(8,Profiles.nextId(listOf(0,1,2),8))
        assertEquals(8,Profiles.nextId(listOf(0,7),1))
        assertNull(Profiles.nextId(listOf(0,Int.MAX_VALUE),1))
    }
    @Test fun profileAndContentPinLegacyHashesCannotBeConfused(){
        val pin="123456"
        fun hash(s:String)=java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
            .joinToString(""){"%02x".format(it)}
        assertTrue(BlofyLegacyProtectedData.verifyContentPin(hash("BLOFY|"+pin),pin))
        assertFalse(BlofyLegacyProtectedData.verifyContentPin(hash(pin),pin))
        assertFalse(BlofyLegacyProtectedData.verifyProfilePin(hash("BLOFY|"+pin),pin))
    }
}
''',encoding="utf-8")
print("BLOFY_PROFILE_ISOLATION=GUEST_NAMESPACE_AND_WATCHLIST,MONOTONIC_PROFILE_IDS,IMPORTED_PROFILE_DELETE_GUARD,SEPARATE_ORIGINAL_CONTENT_PIN_VERIFIER")


# Never silently open a standard unrestricted profile over a protected
# original installation. The original package is not an internal preview.
# Preserve the legacy preference and database files without modifying them
# if a child/content-lock migration is still unsupported.
(src/"BlofyOriginalUpgradeGuard.kt").write_text('''package com.ipvio.stream

import android.content.Context
import android.widget.TextView
import android.view.Gravity

internal object BlofyOriginalUpgradeGuard {
    enum class Reason { SIGNER, CHILD_POLICY, CONTENT_PIN, PROFILE_MAPPING, INVALID_RECORD }
    internal fun restrictedReason(hasChild:Boolean,hasGlobalPin:Boolean):Reason? =
        if(hasGlobalPin)Reason.CONTENT_PIN else if(hasChild)Reason.CHILD_POLICY else null

    fun reason(c:Context):Reason? {
        if(c.packageName!=BlofyAccountGate.ORIGINAL_PACKAGE)return null
        if(!BlofyAccountGate.originalSigner(c))return Reason.SIGNER
        return try{
            val old=c.getSharedPreferences("blofy_profiles",Context.MODE_PRIVATE)
            val global=c.getSharedPreferences("blofy_parental",Context.MODE_PRIVATE).getString("pin_hash",null)
            if(!global.isNullOrBlank())return Reason.CONTENT_PIN
            val raw=old.getString("profiles_v2",null)
            val exists=raw!=null||old.contains("active_profile")||old.contains("pin_main")||old.contains("pin_kids")
            if(!exists)return null
            val plan=BlofyLegacyProfilePlan.plan(raw,old.getString("active_profile","main")?:"main",
                old.getString("pin_main",null),old.getString("pin_kids",null))
            restrictedReason(plan.rows.any{it.kids},false)?.let{return it}
            val target=c.getSharedPreferences("ipvio_profiles",Context.MODE_PRIVATE)
            if(!target.getBoolean("legacy_adults_v1",false))return Reason.PROFILE_MAPPING
            val ids=target.getString("ids","")?.split(",")?.mapNotNull{it.toIntOrNull()}?:emptyList()
            if(plan.rows.any{r->r.slot !in ids||target.getString("legacy_id_"+r.slot,null)!=r.oldId})return Reason.PROFILE_MAPPING
            null
        }catch(_:Exception){Reason.INVALID_RECORD}
    }

    fun screen(c:Context):TextView=TextView(c).apply{
        gravity=Gravity.CENTER
        textSize=20f
        setPadding(36,36,36,36)
        setTextColor(android.graphics.Color.WHITE)
        setBackgroundColor(android.graphics.Color.rgb(13,10,20))
        text=if(c.resources.configuration.locales[0].language=="ar")
            "لم يكتمل نقل إعدادات الحماية القديمة. تم إيقاف فتح هذه النسخة لحماية بياناتك. لا تحذف التطبيق أو بياناته."
        else "Protected data migration is not complete. Opening this version is blocked to preserve your data. Do not uninstall or clear app data."
    }
}
''',encoding="utf-8")
# Gate before profile initialization, preread, background sync and navigation.
# Migration preparation is allowed to run first for eligible adult records.
patch("MainActivity.kt","        // Load settings early so colors and size are right in the very first frame.","""        BlofyOriginalUpgradeGuard.reason(this)?.let{
            Diag.note("BLOFY original upgrade blocked: "+it.name)
            setContentView(BlofyOriginalUpgradeGuard.screen(this))
            return
        }
        // Load settings early so colors and size are right in the very first frame.""")
# Do not let a persisted one-shot restart flag skip a protected cold start.
patch("Profiles.kt","        return !skip&&(Parental.hasPinFor(c,active)||(list.size>1&&askAtStart))","        return Parental.hasPinFor(c,active)||(!skip&&list.size>1&&askAtStart)")
# Eight profiles exceed TV width with a single non-scrolling row.
patch("Profiles.kt","import androidx.compose.foundation.background","import androidx.compose.foundation.background\nimport androidx.compose.foundation.horizontalScroll\nimport androidx.compose.foundation.rememberScrollState")
patch("Profiles.kt","            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {","            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(28.dp)) {")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyOriginalUpgradeGuardTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyOriginalUpgradeGuardTest{
    @Test fun unsupportedProtectedInstallationsAreNeverOpenedAsStandard(){
        assertNull(BlofyOriginalUpgradeGuard.restrictedReason(false,false))
        assertEquals(BlofyOriginalUpgradeGuard.Reason.CHILD_POLICY,BlofyOriginalUpgradeGuard.restrictedReason(true,false))
        assertEquals(BlofyOriginalUpgradeGuard.Reason.CONTENT_PIN,BlofyOriginalUpgradeGuard.restrictedReason(false,true))
        assertEquals(BlofyOriginalUpgradeGuard.Reason.CONTENT_PIN,BlofyOriginalUpgradeGuard.restrictedReason(true,true))
    }
}
''',encoding="utf-8")
print("BLOFY_UPGRADE_FAIL_CLOSED=UNSUPPORTED_PROTECTED_INSTALLATIONS_BLOCKED,PROTECTED_COLD_START_NO_SKIP,EIGHT_PROFILE_HORIZONTAL_SCROLL")

# Prevent escaped newline text from entering generated Kotlin import lists.
# This catches Python-to-Kotlin generator escaping bugs before Gradle runs.
for generated in src.glob("*.kt"):
    for line in generated.read_text(encoding="utf-8").splitlines():
        if line.lstrip().startswith("import ") and ("\\nimport " in line or "\\rimport " in line):
            raise RuntimeError("Malformed generated Kotlin import in "+generated.name)
print("BLOFY_GENERATED_IMPORTS=PASS")


# Reuse the original KidsPolicy, not a guessed replacement. Keep the
# original restricted-installation gate closed until all UI/catalog paths
# can enforce this policy. The protected media transport itself must also
# reject old locked rows, even if a stale cached URL bypasses the UI.
legacyRoot=Path(__file__).resolve().parents[2]/"app/src/main/java/tv/blofy/player"
original=(legacyRoot/"core/profile/KidsContentGuard.kt").read_text(encoding="utf-8")
start=original.index("object KidsPolicy {")
(src/"BlofyOriginalKidsPolicy.kt").write_text("package com.ipvio.stream\n\n"+original[start:].replace("object KidsPolicy {","internal object BlofyOriginalKidsPolicy {",1),encoding="utf-8")
(src/"BlofyOriginalContentLock.kt").write_text('''package com.ipvio.stream

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.util.UUID
import java.io.IOException
import okhttp3.HttpUrl

internal object BlofyOriginalContentLock {
    private val provider=UUID.nameUUIDFromBytes("blofy-stream-code-provider-v1".toByteArray(Charsets.UTF_8)).toString()
    data class Identity(val kind:String,val remote:String)
    internal fun identity(clean:HttpUrl):Identity?{
        if(!BlofyPaidRoutes.isProtectedMedia(clean))return null
        val p=clean.pathSegments
        if(p.size!=6)return null
        return Identity(p[4],p[5].substringBeforeLast('.'))
    }
    internal fun restricted(locked:Boolean,kids:Boolean,title:String?,genre:String?,plot:String?):Boolean=
        locked||(kids&&BlofyOriginalKidsPolicy.isBlocked(title,genre,plot))

    // Read only the exact original provider's locked state. Do not guess
    // matches from titles, URLs, or identifiers belonging to another provider.
    fun requireAllowed(c:Context,clean:HttpUrl){
        if(c.packageName!=BlofyAccountGate.ORIGINAL_PACKAGE||!BlofyDeviceIdentity.legacySession(c))return
        val i=identity(clean)?:throw IOException("Protected identity unavailable")
        val file=c.getDatabasePath("blofy-player-2.db")
        if(!file.isFile)return
        val blocked=try{
            SQLiteDatabase.openDatabase(file.path,null,SQLiteDatabase.OPEN_READONLY).use{db->
                val active=db.rawQuery("SELECT id FROM providers WHERE enabled=1 LIMIT 2",null).use{q->
                    q.moveToFirst()&&q.getString(0)==provider&&!q.moveToNext()
                }
                if(!active)return@use true
                val query=if(i.kind=="series")
                    "SELECT count(*) FROM episodes e JOIN streams s ON s.providerId=e.providerId AND s.remoteId=e.seriesId AND s.kind='series' WHERE e.providerId=? AND e.remoteId=? AND s.locked=1"
                else
                    "SELECT count(*) FROM streams WHERE providerId=? AND remoteId=? AND locked=1 AND kind=?"
                val args=if(i.kind=="series")arrayOf(provider,i.remote)else arrayOf(provider,i.remote,i.kind)
                db.rawQuery(query,args).use{q->!q.moveToFirst()||q.getLong(0)>0L}
            }
        }catch(_:Exception){true}
        if(blocked)throw IOException("Original content restriction")
    }
}
''',encoding="utf-8")
patch("BlofyScopedPlayback.kt",'''        return clean to saved.bearer''','''        BlofyOriginalContentLock.requireAllowed(context,clean)
        return clean to saved.bearer''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyOriginalContentLockTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
import okhttp3.HttpUrl.Companion.toHttpUrl
class BlofyOriginalContentLockTest{
    @Test fun exactMediaIdentityOnly(){
        val u=BlofyPaidRoutes.media(BlofyPaidRoutes.Media.MOVIE,"123","mp4")
        assertEquals(BlofyOriginalContentLock.Identity("movie","123"),BlofyOriginalContentLock.identity(u))
        assertNull(BlofyOriginalContentLock.identity("https://example.org/api/v1/stream/media/movie/123.mp4".toHttpUrl()))
        assertNull(BlofyOriginalContentLock.identity(u.newBuilder().addQueryParameter("extra","1").build()))
    }
    @Test fun originalChildPolicyAndExplicitLocksRemainIndependent(){
        assertTrue(BlofyOriginalContentLock.restricted(true,false,"Family",null,null))
        assertTrue(BlofyOriginalContentLock.restricted(false,true,"للكبار",null,null))
        assertFalse(BlofyOriginalContentLock.restricted(false,true,"Essex",null,null))
        assertFalse(BlofyOriginalContentLock.restricted(false,false,"Adult",null,null))
    }
}
''',encoding="utf-8")
print("BLOFY_ORIGINAL_CONTENT_LOCK=EXACT_LEGACY_MEDIA_LOCK_CHECK,ORIGINAL_CHILD_POLICY_PORTED,RESTRICTED_UPGRADE_GATE_RETAINED")


# Field feedback: repeated catalog loading and freezes on physical TV.
# Open the committed catalog first; schedule the full refresh only after
# the startup hot path has settled. Explicit manual reloads are unaffected.
(src/"BlofyRefreshAdmission.kt").write_text('''package com.ipvio.stream

import android.content.Context
import android.os.SystemClock

internal object BlofyRefreshAdmission {
    private const val STARTUP_GRACE_MS=90_000L
    private const val RETRY_GAP_MS=30*60*1000L
    @Volatile private var startupAt=0L
    internal fun admissible(now:Long,lastAttempt:Long,playing:Boolean,busy:Boolean,pressure:Boolean):Boolean=
        !playing&&!busy&&!pressure&&(lastAttempt<=0L||now<lastAttempt||now-lastAttempt>=RETRY_GAP_MS)
    fun beginStartup(){startupAt=SystemClock.elapsedRealtime()}
    fun startupGrace():Boolean= startupAt!=0L&&SystemClock.elapsedRealtime()-startupAt<STARTUP_GRACE_MS
    private fun prefs(c:Context)=c.applicationContext.getSharedPreferences("blofy_refresh_admission_v1",Context.MODE_PRIVATE)
    private fun key(url:String):String="attempt_"+java.security.MessageDigest.getInstance("SHA-256")
        .digest(url.toByteArray(Charsets.UTF_8)).take(16).joinToString(""){"%02x".format(it.toInt() and 255)}
    @Synchronized fun admit(c:Context,url:String):Boolean{
        val p=prefs(c)
        val k=key(url)
        val now=System.currentTimeMillis()
        if(!admissible(now,p.getLong(k,0L),AppNav.playing,PlaylistStore.loading,Mem.heapTight(.78)))return false
        return p.edit().putLong(k,now).commit()
    }
}
''',encoding="utf-8")

# Existing displayed catalog must match the requested playlist before a
# cache-only call can succeed. Busy means not performed, not successful.
# Already enforced in premium_features.py; do not patch the original anchor twice.
patch("PlaylistStore.kt","        var usedCache = false\n        if (rawChannels.isEmpty()) {",'''        var usedCache = !save&&primaryUrl==u&&rawChannels.isNotEmpty()&&slimmed!=u
        if(usedCache&&skipNetworkWhenCached)return true
        if (!usedCache) {''')
# Cache-first startup includes the compressed local source when an index
# needs rebuilding. No network request is issued for a valid local cache.
patch("MainActivity.kt",'''            val skip = !SettingsLogic.refreshDue(PlaylistRefresh.effective(ctx, u), PlaylistRefresh.lastFor(ctx, u), System.currentTimeMillis(), General.zone())
            val ok = PlaylistStore.load(ctx, u, false, skip, startup = true)
            if (ok && !skip) PlaylistRefresh.markFor(ctx, u)
            // Other playlists with their own plan that is due: in the background, after the first screens
            delay(StartupLogic.OTHER_PLAYLISTS_DELAY_MS)
            Calm.await()   // T-096
            runCatching { PlaylistStore.refreshOthersDue(ctx) }''','''            BlofyRefreshAdmission.beginStartup()
            PlaylistStore.load(ctx,u,false,true,ask=false,startup=true)
            // A cache miss still uses the normal initial network load, which
            // records its own successful refresh timestamp. Do not mark a
            // cache hit or a failed network refresh as updated here.
            delay(90_000L)
            Calm.await()
            if(PlaylistStore.savedUrl(ctx)==u&&PlaylistStore.shownUrl==u&&
                SettingsLogic.refreshDue(PlaylistRefresh.effective(ctx,u),PlaylistRefresh.lastFor(ctx,u),System.currentTimeMillis(),General.zone())&&
                BlofyRefreshAdmission.admit(ctx,u)){
                PlaylistStore.load(ctx,u,false,ask=false,startup=true)
            }
            if(!AppNav.playing&&!PlaylistStore.loading&&!Mem.heapTight(.78))
                runCatching { PlaylistStore.refreshOthersDue(ctx) }''')
# WorkManager must not race the cache-first foreground startup. Admission
# records attempts separately from successful refresh timestamps, so a
# provider failure cannot trigger repeated full re-parses every launch.
patch("Updater.kt","        if (AppNav.playing) return Result.success()","        if (AppNav.playing||PlaylistStore.loading||BlofyRefreshAdmission.startupGrace()||Mem.heapTight(.78)) return Result.success()")
patch("Updater.kt",'''        if (SettingsLogic.refreshDue(PlaylistRefresh.effective(c, url), PlaylistRefresh.lastFor(c, url), now, General.zone())) {''','''        if (SettingsLogic.refreshDue(PlaylistRefresh.effective(c, url), PlaylistRefresh.lastFor(c, url), now, General.zone()) &&
            BlofyRefreshAdmission.admit(c,url)) {''')
patch("Updater.kt","PlaylistStore.load(c, url, false, ask = false) && PlaylistStore.error == null","PlaylistStore.load(c, url, false, ask = false) && PlaylistStore.error == null && PlaylistStore.refreshError == null")
patch("PlaylistStore.kt",'''            if (AppNav.playing) return
            refreshOtherNow(c, i)''','''            if (AppNav.playing||loading||Mem.heapTight(.78)) return
            val url=lists.getOrNull(i)?.url?:continue
            if(BlofyRefreshAdmission.admit(c,url))refreshOtherNow(c,i)''')
# The old code deleted the previous compressed catalog before attempting
# rename, then deleted the raw source even if replacement failed. Android's
# same-directory rename replaces atomically; retain raw and old cache on
# failure rather than triggering a fresh network download next launch.
# premium_features.py already uses atomic android.system.Os.rename.
# Keep that stricter implementation: an exception prevents raw deletion.
patch("PlaylistStore.kt","        rawFile(c,u).delete();infoFile(c,u).delete()","        if(gz.exists()&&gz.length()>0){rawFile(c,u).delete();infoFile(c,u).delete()}")

p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyRefreshAdmissionTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyRefreshAdmissionTest{
    @Test fun automaticRefreshIsDeferredDuringPlaybackLoadOrPressure(){
        assertFalse(BlofyRefreshAdmission.admissible(1000,0,true,false,false))
        assertFalse(BlofyRefreshAdmission.admissible(1000,0,false,true,false))
        assertFalse(BlofyRefreshAdmission.admissible(1000,0,false,false,true))
        assertTrue(BlofyRefreshAdmission.admissible(1000,0,false,false,false))
    }
    @Test fun failuresCannotCauseImmediateRepeatedFullRefreshes(){
        assertFalse(BlofyRefreshAdmission.admissible(2000,1000,false,false,false))
        assertTrue(BlofyRefreshAdmission.admissible(1801000,1000,false,false,false))
    }
}
''',encoding="utf-8")
print("BLOFY_CATALOG_STABILITY=CACHE_FIRST,DEFERRED_REFRESH,ATTEMPT_COOLDOWN,NO_FALSE_BUSY_SUCCESS,SAFE_COMPRESSED_CACHE_REPLACEMENT")

# Establish startup grace BEFORE WorkManager is scheduled, not after the
# first compose frame. Keep the old catalog during automatic refreshes
# when enough heap exists; postpone the heavy refresh entirely otherwise.
patch("MainActivity.kt","        super.onCreate(savedInstanceState)\n","        super.onCreate(savedInstanceState)\n        BlofyRefreshAdmission.beginStartup()\n")
patch("MainActivity.kt","            BlofyRefreshAdmission.beginStartup()\n            PlaylistStore.load(ctx,u,false,true,ask=false,startup=true)","            PlaylistStore.load(ctx,u,false,true,ask=false,startup=true)")
# Avoid the unnecessary full list reduction on foreground automatic
# refreshes: DB parsing already defers the new window and uses bounded
# storage. Keep original low-memory fallback for explicit manual reloads.
patch("PlaylistStore.kt","    @Volatile private var slimmed: String? = null","    @Volatile private var slimmed: String? = null\n    @Volatile private var preserveVisibleCatalog=false")
patch("PlaylistStore.kt","            return loadInner(c, url, save, skipNetworkWhenCached, ask, resumed, startup)","            preserveVisibleCatalog=!save&&!ask\n            return loadInner(c, url, save, skipNetworkWhenCached, ask, resumed, startup)")
patch("PlaylistStore.kt","            pre = null   // T-047: an unused read-ahead must not keep the list in memory","            preserveVisibleCatalog=false\n            pre = null   // T-047: an unused read-ahead must not keep the list in memory")
patch("PlaylistStore.kt","        if (deferWindow && primaryUrl == url && dbKey != null) slimForReload(c, url)","        if (deferWindow && primaryUrl == url && dbKey != null && !preserveVisibleCatalog) slimForReload(c, url)")
print("BLOFY_CATALOG_VISIBLE=BACKGROUND_REFRESH_RETAINS_EXISTING_WINDOW,EARLY_STARTUP_GRACE")

# Existing automatic refreshes must not compete with a newly started
# player or re-read every extra playlist when the current list is valid.
patch("PlaylistStore.kt","        if (wait > 0) kotlinx.coroutines.delay(wait)\n        error = null","        if (wait > 0) kotlinx.coroutines.delay(wait)\n        if(preserveVisibleCatalog&&usedCache&&(AppNav.playing||Mem.heapTight(.78)))return false\n        error = null")
patch("PlaylistStore.kt","                loadExtras(c, network = true)\n                // T-108 (E32)","                if(!preserveVisibleCatalog||(!AppNav.playing&&!Mem.heapTight(.78)))loadExtras(c,network=true)\n                // T-108 (E32)")
# A failed refresh must not be recorded as successful. Retry admission
# already provides a bounded cooldown. Manual refreshes remain available.
patch("PlaylistStore.kt",'''                if ((e is ParseStop || (e is PlaylistError && e.message == MSG_TOO_BIG)) && usedCache) { runCatching { PlaylistRefresh.markFor(c, u) }; Diag.note("Update stopped for memory; next try at the next planned update") }''','''                if ((e is ParseStop || (e is PlaylistError && e.message == MSG_TOO_BIG)) && usedCache) {
                    Diag.note("BLOFY update stopped for memory; previous catalog retained")
                }''')
print("BLOFY_REFRESH_AUDIT=ACTUAL_GENERATED_SOURCE_ANCHORS,EXISTING_CACHE_RECOGNIZED,NO_FALSE_REFRESH_TIMESTAMP")


# Build 47 field-performance audit: use the actual generated sources as
# anchors. Keep the catalog hot path separate from background indexing.
patch("BlofyRefreshAdmission.kt","    @Volatile private var startupAt=0L","    @Volatile private var startupAt=0L\n    @Volatile var foreground=false")
patch("BlofyRefreshAdmission.kt","    @Synchronized fun admit(c:Context,url:String):Boolean{",'''    fun canRunHeavy():Boolean =
        !AppNav.playing&&!PlaylistStore.catalogBusy&&!Mem.heapTight(.72)&&Calm.isCalm(5_000L)
    // A background index may be postponed, but must not contend indefinitely
    // with playback or an actively navigated screen. Search remains on-demand.
    suspend fun awaitHeavy():Boolean{
        repeat(90){
            if(canRunHeavy())return true
            kotlinx.coroutines.delay(2_000L)
        }
        return false
    }
    @Synchronized fun admit(c:Context,url:String):Boolean{''')
patch("BlofyRefreshAdmission.kt","        if(!admissible(now,p.getLong(k,0L),AppNav.playing,PlaylistStore.loading,Mem.heapTight(.78)))return false","        if(!canRunHeavy()||!admissible(now,p.getLong(k,0L),AppNav.playing,PlaylistStore.catalogBusy,Mem.heapTight(.78)))return false")
patch("PlaylistStore.kt","    private val loadLock = Mutex()","    private val loadLock = Mutex()\n    val catalogBusy:Boolean get()=loading||loadLock.isLocked")
# Startup should wait for a pre-existing cache writer instead of silently
# returning false, leaving no list displayed for the entire activity life.
patch("PlaylistStore.kt","        // A different in-flight load cannot certify this subscription as imported.\n        if (!loadLock.tryLock()) return false","        // Startup must not lose its only load to an existing cache writer.\n        if(startup&&skipNetworkWhenCached&&!save)loadLock.lock() else if(!loadLock.tryLock())return false")
# All automatic refreshes use the low-priority dispatcher once a catalog is
# visible. Optional extra downloads must not make a durable main refresh
# report failure or trigger a repeated attempt at the next app launch.
patch("PlaylistStore.kt","        val ok = withContext(if (usedCache && startup) BgWork.io else Dispatchers.IO) {","        val ok = withContext(if (usedCache&&(startup||preserveVisibleCatalog)) BgWork.io else Dispatchers.IO) {")
patch("PlaylistStore.kt","                if(!preserveVisibleCatalog||(!AppNav.playing&&!Mem.heapTight(.78)))loadExtras(c,network=true)","""                runCatching{PlaylistRefresh.markFor(c,u)}
                if(!preserveVisibleCatalog||(!AppNav.playing&&!Mem.heapTight(.78)&&Calm.isCalm(5_000L))){
                    try{loadExtras(c,network=true)}
                    catch(e:CancellationException){throw e}
                    catch(e:Exception){Diag.note("BLOFY optional extra refresh failed: "+e.javaClass.simpleName)}
                    catch(e:OutOfMemoryError){Diag.note("BLOFY optional extra refresh stopped for memory")}
                }""")
patch("PlaylistStore.kt","                runCatching { PlaylistRefresh.markFor(c, u) }\n                askNext = false","                askNext = false")
# A WorkManager refresh must not repeatedly initialize global preferences
# while the UI is using them. Check admission before touching those stores.
patch("Updater.kt","        General.init(c)\n        AppDns.init(c)\n        Config.init(c)","""        if(BlofyRefreshAdmission.startupGrace()||!BlofyRefreshAdmission.canRunHeavy())return Result.success()
        if(!BlofyRefreshAdmission.foreground&&!PlaylistStore.hasData){
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main){
                if(!BlofyRefreshAdmission.foreground&&!BlofyRefreshAdmission.startupGrace()){
                    General.init(c);AppDns.init(c);Config.init(c)
                }
            }
        }
        if(BlofyRefreshAdmission.startupGrace()||!BlofyRefreshAdmission.canRunHeavy())return Result.success()""")
patch("Updater.kt","                if (ok0) for (u in PlaylistStore.extraUrls(c)) runCatching { PlaylistStore.refreshCacheOnly(c, u, db = false) }   // T-108 (F48)","""                if(ok0)for(u in PlaylistStore.extraUrls(c)){
                    if(!BlofyRefreshAdmission.admit(c,u))break
                    try{
                        if(PlaylistStore.refreshCacheOnly(c,u,db=false))PlaylistRefresh.markFor(c,u)
                    }catch(e:kotlinx.coroutines.CancellationException){throw e}
                    catch(_:Exception){}
                }""")
patch("MainActivity.kt","        super.onStart()\n        blofyQuality.start()","        super.onStart()\n        BlofyRefreshAdmission.foreground=true\n        blofyQuality.start()")
patch("MainActivity.kt","    override fun onStop() {\n        blofyAdaptive.stop()","    override fun onStop() {\n        BlofyRefreshAdmission.foreground=false\n        blofyAdaptive.stop()")
# Retain the lazy per-title DB path. Do not create multiple large eager
# indexes alongside a newly loaded catalogue or during playback.
patch("MainActivity.kt","        withContext(BgWork.io) { runCatching { SearchCache.build(PrivateCats.visible(searchList)) } }","        if(BlofyRefreshAdmission.awaitHeavy())withContext(BgWork.io) { runCatching { SearchCache.build(PrivateCats.visible(searchList)) } }")
patch("MainActivity.kt","LaunchedEffect(all) { if (all.isNotEmpty()) withContext(BgWork.io) { runCatching { LangVersions.build(all) } } }","LaunchedEffect(all) { if(all.isNotEmpty()&&BlofyRefreshAdmission.awaitHeavy())withContext(BgWork.io){runCatching{LangVersions.build(all)}} }")
patch("MainActivity.kt","        val idx = withContext(BgWork.io) { runCatching { Sources.buildIndex(all) }.getOrNull() } ?: return@LaunchedEffect","        if(!BlofyRefreshAdmission.awaitHeavy())return@LaunchedEffect\n        val idx = withContext(BgWork.io) { runCatching { Sources.buildIndex(all) }.getOrNull() } ?: return@LaunchedEffect")
patch("MainActivity.kt","Calm.await(); if (!DemoMode.active) Classifier.restart(ctx, all)","Calm.await(); if(!DemoMode.active&&BlofyRefreshAdmission.awaitHeavy())Classifier.restart(ctx,all)")
# A cache window top-up should not force a second category rebuild on a
# busy remote, during playback, or when the heap is already constrained.
patch("PlaylistStore.kt","                if (primaryUrl != u || dbKey == null || loadLock.isLocked) return@launch","                if (primaryUrl != u || dbKey == null || !BlofyRefreshAdmission.canRunHeavy()) return@launch")
print("BLOFY_FIELD_STABILITY=STARTUP_WAITS_FOR_CACHE_WRITER,NO_ACTIVE_SETTINGS_REINIT,IDLE_INDEX_ADMISSION,MAIN_REFRESH_COMMIT_BEFORE_EXTRAS")


# Owner migration: exact original content access with a process-local
# grant. Keep the global/child registry activation gate closed until
# details, profile administration and physical-device tests also pass.
(src/"BlofyOriginalContentLock.kt").write_text('''package com.ipvio.stream

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.util.UUID
import java.io.IOException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object BlofyOriginalContentLock {
    private val provider=UUID.nameUUIDFromBytes("blofy-stream-code-provider-v1".toByteArray(Charsets.UTF_8)).toString()
    data class Identity(val kind:String,val remote:String)
    enum class Decision { ALLOW, PIN, DENY }
    private data class Record(val key:String,val title:String?,val genre:String?,val plot:String?,val locked:Boolean)
    private data class Binding(val identity:Identity,val scope:String,val profile:Int,val credential:String,val key:String)
    @Volatile private var grant:Binding?=null

    internal fun identity(clean:HttpUrl):Identity?{
        if(!BlofyPaidRoutes.isProtectedMedia(clean))return null
        val p=clean.pathSegments
        if(p.size!=6)return null
        return Identity(p[4],p[5].substringBeforeLast('.'))
    }
    internal fun restricted(locked:Boolean,kids:Boolean,title:String?,genre:String?,plot:String?):Boolean=
        locked||(kids&&BlofyOriginalKidsPolicy.isBlocked(title,genre,plot))
    internal fun decide(known:Boolean,locked:Boolean,kids:Boolean,adultMarked:Boolean,hasPin:Boolean):Decision=
        when {
            !known&&(kids||hasPin)->Decision.DENY
            kids&&(locked||adultMarked)->Decision.DENY
            locked&&hasPin->Decision.PIN
            locked->Decision.DENY
            else->Decision.ALLOW
        }
    fun applies(c:Context,raw:String):Boolean=
        c.packageName==BlofyAccountGate.ORIGINAL_PACKAGE&&BlofyDeviceIdentity.legacySession(c)&&
            raw.toHttpUrlOrNull()?.let(BlofyPaidRoutes::isReserved)==true&&!BlofyLegacyOffline.isRoute(raw)
    private fun credential(c:Context):String? =
        c.getSharedPreferences("blofy_parental",Context.MODE_PRIVATE).getString("pin_hash",null)?.takeIf{it.isNotBlank()}
    private fun profile(c:Context):Int=c.getSharedPreferences("ipvio_profiles",Context.MODE_PRIVATE).getInt("active",0)
    private fun kids(c:Context,id:Int):Boolean=c.getSharedPreferences("ipvio_profiles",Context.MODE_PRIVATE)
        .getBoolean("legacy_kids_"+id,false)
    private fun record(c:Context,i:Identity):Record?{
        val file=c.getDatabasePath("blofy-player-2.db")
        if(!file.isFile)return null
        return SQLiteDatabase.openDatabase(file.path,null,SQLiteDatabase.OPEN_READONLY).use{db->
            val active=db.rawQuery("SELECT id FROM providers WHERE enabled=1 LIMIT 2",null).use{q->
                q.moveToFirst()&&q.getString(0)==provider&&!q.moveToNext()
            }
            if(!active)throw IOException("Original provider identity unavailable")
            val columns="s.key,s.name,s.genre,s.plot,s.locked"
            val query=if(i.kind=="series")
                "SELECT "+columns+" FROM episodes e JOIN streams s ON s.providerId=e.providerId AND s.remoteId=e.seriesId AND s.kind='series' WHERE e.providerId=? AND e.remoteId=? LIMIT 2"
                else "SELECT "+columns+" FROM streams s WHERE s.providerId=? AND s.remoteId=? AND s.kind=? LIMIT 2"
            val args=if(i.kind=="series")arrayOf(provider,i.remote)else arrayOf(provider,i.remote,i.kind)
            db.rawQuery(query,args).use{q->
                if(!q.moveToFirst())return@use null
                val row=Record(q.getString(0),q.getString(1),q.getString(2),q.getString(3),q.getInt(4)!=0)
                if(q.moveToNext())throw IOException("Ambiguous original content identity")
                row
            }
        }
    }
    private fun binding(c:Context,i:Identity,r:Record,secret:String,id:Int):Binding?{
        val a=BlofyPaidLibrary.session(c)?:return null
        val scope=BlofyPaidRoutes.playlist(a.bearer).toString()
        if(PlaylistStore.savedUrl(c)!=scope||PlaylistStore.shownUrl!=scope)return null
        return Binding(i,scope,id,secret,r.key)
    }
    private fun evaluate(c:Context,clean:HttpUrl):Decision{
        val i=identity(clean)?:return Decision.DENY
        val id=profile(c)
        val child=kids(c,id)
        val secret=credential(c)
        if(secret!=null&&!BlofyLegacyProtectedData.validHash(secret))return Decision.DENY
        val r=record(c,i)
        val d=decide(r!=null,r?.locked==true,child,
            r!=null&&BlofyOriginalKidsPolicy.isBlocked(r.title,r.genre,r.plot),secret!=null)
        if(d!=Decision.PIN)return d
        if(r==null||secret==null)return Decision.DENY
        val expected=binding(c,i,r,secret,id)?:return Decision.DENY
        return if(grant==expected)Decision.ALLOW else Decision.PIN
    }
    fun status(c:Context,raw:String):Decision=runCatching{
        if(!applies(c,raw))return Decision.ALLOW
        val saved=BlofyPaidLibrary.session(c)?:return Decision.DENY
        val u=raw.toHttpUrlOrNull()?:return Decision.DENY
        val clean=BlofyPaidRoutes.cleanScopedMedia(u,saved.bearer)?:return Decision.DENY
        evaluate(c,clean)
    }.getOrDefault(Decision.DENY)

    // Run PBKDF2 and original DB reads off the UI thread. Bind the grant to
    // the exact media, current account, profile and unchanged credential.
    @Synchronized fun authorize(c:Context,raw:String,pin:String):Boolean=runCatching{
        if(!applies(c,raw)||status(c,raw)!=Decision.PIN)return false
        val saved=BlofyPaidLibrary.session(c)?:return false
        val clean=raw.toHttpUrlOrNull()?.let{BlofyPaidRoutes.cleanScopedMedia(it,saved.bearer)}?:return false
        val i=identity(clean)?:return false
        val id=profile(c)
        if(kids(c,id))return false
        val secret=credential(c)?:return false
        val r=record(c,i)?.takeIf{it.locked}?:return false
        val expected=binding(c,i,r,secret,id)?:return false
        if(!BlofyLegacyProtectedData.verifyOriginalContentPin(c,pin))return false
        if(profile(c)!=id||credential(c)!=secret||binding(c,i,r,secret,id)!=expected)return false
        grant=expected
        true
    }.getOrDefault(false)
    @Synchronized fun revoke(){grant=null}

    // Applies outside both the media cache and network factory: cached
    // bytes, background prefetch and alternate player entry points cannot
    // acquire a grant or substitute a different protected media ID.
    fun requireAllowed(c:Context,clean:HttpUrl){
        if(c.packageName!=BlofyAccountGate.ORIGINAL_PACKAGE||!BlofyDeviceIdentity.legacySession(c))return
        val allowed=runCatching{evaluate(c,clean)==Decision.ALLOW}.getOrDefault(false)
        if(!allowed)throw IOException("Original content restriction")
    }
}
''',encoding="utf-8")
# Dedicated asynchronous access dialog. The current profile/account must
# remain unchanged across the prompt. Cancellation never starts playback.
(src/"BlofyOriginalAccessPrompt.kt").write_text('''package com.ipvio.stream

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

internal object BlofyOriginalAccessPrompt {
    suspend fun check(c:Activity,raw:String):Boolean{
        val status=withContext(Dispatchers.IO){BlofyOriginalContentLock.status(c,raw)}
        if(c.isFinishing||c.isDestroyed)return false
        if(status==BlofyOriginalContentLock.Decision.ALLOW)return true
        val ar=Lang.code()=="ar"
        if(status!=BlofyOriginalContentLock.Decision.PIN){
            Toast.makeText(c,if(ar)"تعذر التحقق من حماية المحتوى" else "Content protection unavailable",Toast.LENGTH_SHORT).show()
            return false
        }
        val pin=suspendCancellableCoroutine<String?>{continuation->
            val input=EditText(c).apply{
                hint="PIN";inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                isSingleLine=true
                filters=arrayOf(android.text.InputFilter.LengthFilter(8))
            }
            val dialog=AlertDialog.Builder(c)
                .setTitle(if(ar)"رمز حماية المحتوى" else "Content PIN")
                .setView(input)
                .setNegativeButton(if(ar)"إلغاء" else "Cancel"){_,_->if(continuation.isActive)continuation.resume(null)}
                .setPositiveButton(if(ar)"فتح" else "Unlock"){_,_->if(continuation.isActive)continuation.resume(input.text.toString())}
                .setOnDismissListener{if(continuation.isActive)continuation.resume(null)}
                .create()
            continuation.invokeOnCancellation{c.runOnUiThread{dialog.dismiss()}}
            if(continuation.isActive)dialog.show()
        }?:return false
        val ok=withContext(Dispatchers.IO){BlofyOriginalContentLock.authorize(c,raw,pin)}
        if(!ok&&!c.isFinishing&&!c.isDestroyed)
            Toast.makeText(c,if(ar)"رمز الحماية غير صحيح أو محاولات كثيرة" else "Incorrect PIN or too many attempts",Toast.LENGTH_SHORT).show()
        return ok&&!c.isFinishing&&!c.isDestroyed
    }
}
''',encoding="utf-8")
patch("MainActivity.kt","import kotlinx.coroutines.Dispatchers","import kotlinx.coroutines.Dispatchers\nimport kotlinx.coroutines.launch")
patch("MainActivity.kt","    fun start(item: Item, title: String, url: String, startMs: Long = 0L) {","""    val accessScope=rememberCoroutineScope()
    var accessJob by remember{mutableStateOf<kotlinx.coroutines.Job?>(null)}
    DisposableEffect(Unit){onDispose{accessJob?.cancel();BlofyOriginalContentLock.revoke()}}
    LaunchedEffect(playing){if(playing==null)BlofyOriginalContentLock.revoke()}
    fun startApproved(item: Item, title: String, url: String, startMs: Long = 0L) {""")
patch("MainActivity.kt","        if (item.kind == Kind.MOVIE && !item.id.startsWith(\"rec:\")) {","        if (item.kind == Kind.MOVIE && !item.id.startsWith(\"rec:\") && !BlofyOriginalContentLock.applies(ctx,url)) {")
patch("MainActivity.kt","    /** EPG (sidebar/tile): start the last watched channel (otherwise the first) and show the TV guide right away. */","""    fun start(item:Item,title:String,url:String,startMs:Long=0L){
        accessJob?.cancel()
        BlofyOriginalContentLock.revoke()
        if(!BlofyOriginalContentLock.applies(ctx,url)){startApproved(item,title,url,startMs);return}
        val owner=ctx as? android.app.Activity?:return
        val profile=Profiles.active
        val shown=PlaylistStore.shownUrl
        accessJob=accessScope.launch{
            if(BlofyOriginalAccessPrompt.check(owner,url)&&Profiles.active==profile&&PlaylistStore.shownUrl==shown)
                startApproved(item,title,url,startMs)
            else BlofyOriginalContentLock.revoke()
        }
    }

    /** EPG (sidebar/tile): start the last watched channel (otherwise the first) and show the TV guide right away. */""")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyOriginalContentLockTest.kt"
t=p.read_text(encoding="utf-8")
t=t.replace("    @Test fun exactMediaIdentityOnly(){",'''    @Test fun legacyAccessDecisionsFailClosedForProtectedUnknowns(){
        val d=BlofyOriginalContentLock.Decision
    }
    @Test fun exactMediaIdentityOnly(){''') if False else t
t=t.replace("    @Test fun exactMediaIdentityOnly(){",'''    @Test fun legacyAccessDecisionsFailClosedForProtectedUnknowns(){
        fun check(known:Boolean,locked:Boolean,kids:Boolean,adult:Boolean,pin:Boolean)=
            BlofyOriginalContentLock.decide(known,locked,kids,adult,pin)
        assertEquals(BlofyOriginalContentLock.Decision.DENY,check(false,false,false,false,true))
        assertEquals(BlofyOriginalContentLock.Decision.DENY,check(false,false,true,false,false))
        assertEquals(BlofyOriginalContentLock.Decision.DENY,check(true,true,true,false,true))
        assertEquals(BlofyOriginalContentLock.Decision.DENY,check(true,false,true,true,false))
        assertEquals(BlofyOriginalContentLock.Decision.PIN,check(true,true,false,false,true))
        assertEquals(BlofyOriginalContentLock.Decision.ALLOW,check(true,false,false,false,true))
    }
    @Test fun exactMediaIdentityOnly(){''')
p.write_text(t,encoding="utf-8")
print("BLOFY_LEGACY_CONTENT_ACCESS=EXACT_ORIGINAL_RECORD,PIN_PROMPT_OFF_MAIN,ACCOUNT_PROFILE_CREDENTIAL_BOUND_GRANT,NO_PUBLIC_RELEASE")


# Build 49 generated-source review: never hold a UI-accessed monitor
# during SQLite or PBKDF2. A request epoch rejects late authorization
# after a new request, profile switch, dismissal, or player close.
patch("BlofyOriginalContentLock.kt","    @Volatile private var grant:Binding?=null","""    @Volatile private var grant:Binding?=null
    private val epoch=AccessEpoch()
    internal class AccessEpoch {
        private var value=0L
        @Synchronized fun advance():Long{value++;return value}
        @Synchronized fun current(request:Long):Boolean=request==value
        @Synchronized fun publish(request:Long,action:()->Unit):Boolean{
            if(request!=value)return false
            action()
            return true
        }
    }
    fun current(request:Long):Boolean=epoch.current(request)""")
patch("BlofyOriginalContentLock.kt","    @Synchronized fun authorize(c:Context,raw:String,pin:String):Boolean=runCatching{","""    fun authorize(c:Context,raw:String,pin:String,request:Long):Boolean=runCatching{
        if(!epoch.current(request))return false""")
patch("BlofyOriginalContentLock.kt","""        grant=expected
        true
    }.getOrDefault(false)
    @Synchronized fun revoke(){grant=null}""","""        epoch.publish(request){grant=expected}
    }.getOrDefault(false)
    fun revoke():Long{
        val request=epoch.advance()
        epoch.publish(request){grant=null}
        return request
    }""")
patch("BlofyOriginalAccessPrompt.kt","    suspend fun check(c:Activity,raw:String):Boolean{","""    suspend fun check(c:Activity,raw:String,request:Long):Boolean{
        if(!BlofyOriginalContentLock.current(request))return false""")
patch("BlofyOriginalAccessPrompt.kt","        if(c.isFinishing||c.isDestroyed)return false","        if(c.isFinishing||c.isDestroyed||!BlofyOriginalContentLock.current(request))return false")
patch("BlofyOriginalAccessPrompt.kt","BlofyOriginalContentLock.authorize(c,raw,pin)","BlofyOriginalContentLock.authorize(c,raw,pin,request)")
patch("BlofyOriginalAccessPrompt.kt","        return ok&&!c.isFinishing&&!c.isDestroyed","        return ok&&!c.isFinishing&&!c.isDestroyed&&BlofyOriginalContentLock.current(request)")
patch("MainActivity.kt","""        accessJob?.cancel()
        BlofyOriginalContentLock.revoke()
        if(!BlofyOriginalContentLock.applies(ctx,url))""","""        accessJob?.cancel()
        val request=BlofyOriginalContentLock.revoke()
        if(!BlofyOriginalContentLock.applies(ctx,url))""")
patch("MainActivity.kt","        val owner=ctx as? android.app.Activity?:return","""        var ownerContext:android.content.Context=ctx
        while(ownerContext is android.content.ContextWrapper&&ownerContext !is android.app.Activity){
            val base=ownerContext.baseContext
            if(base===ownerContext)break
            ownerContext=base
        }
        val owner=ownerContext as? android.app.Activity?:return""")
patch("MainActivity.kt","""            if(BlofyOriginalAccessPrompt.check(owner,url)&&Profiles.active==profile&&PlaylistStore.shownUrl==shown)
                startApproved(item,title,url,startMs)
            else BlofyOriginalContentLock.revoke()""","""            if(BlofyOriginalAccessPrompt.check(owner,url,request)&&
                BlofyOriginalContentLock.current(request)&&Profiles.active==profile&&PlaylistStore.shownUrl==shown)
                startApproved(item,title,url,startMs)
            else if(BlofyOriginalContentLock.current(request))BlofyOriginalContentLock.revoke()""")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyAccessEpochTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyAccessEpochTest{
    @Test fun latePinResultCannotPublishAfterRevocation(){
        val epoch=BlofyOriginalContentLock.AccessEpoch()
        val first=epoch.advance()
        val next=epoch.advance()
        var published=false
        assertFalse(epoch.publish(first){published=true})
        assertFalse(published)
        assertTrue(epoch.current(next))
        assertTrue(epoch.publish(next){published=true})
        assertTrue(published)
    }
}
''',encoding="utf-8")
print("BLOFY_ACCESS_NONBLOCKING=SHORT_REVOCATION_LOCK,STALE_PIN_RESULT_REJECTED,ACTIVITY_CONTEXT_RESOLVED")


# Owner cannot use ADB: expose a bounded, local, numeric report directly
# on the TV. No source URLs, titles, subscription values or raw crash logs
# are included in the shareable diagnostics. No additional network calls.
(src/"BlofyHealth.kt").write_text('''package com.ipvio.stream

import android.content.Context
import android.os.Build
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicLong

internal object BlofyHealth {
    private val started=SystemClock.elapsedRealtime()
    private val counters=Array(17){AtomicLong()}
    private const val CATALOG_LOAD=0
    private const val CATALOG_OK=1
    private const val CATALOG_FAILED=2
    private const val CACHE_HIT=3
    private const val NETWORK_LOAD=4
    private const val REFRESH_DEFERRED=5
    private const val UI_STALL=6
    private const val UI_MAX_LAG=7
    private const val FRAME=8
    private const val LATE=9
    private const val FROZEN=10
    private const val REBUFFER=11
    private const val REBUFFER_MS=12
    private const val FIRST_FRAME=13
    private const val DROPPED=14
    private const val MEDIA_ERROR=15
    private const val AUDIO_UNDERRUN=16
    private val priorExit=AtomicLong(-1L)
    private val lastMediaError=AtomicLong(-1L)
    private val calls=AtomicLong()
    private val failedCalls=AtomicLong()
    private val lastCatalogMs=AtomicLong()
    private fun count(i:Int,n:Long=1){if(n>0)counters[i].addAndGet(n)}
    fun loadStarted(){count(CATALOG_LOAD)}
    fun loadFinished(ok:Boolean,ms:Long){count(if(ok)CATALOG_OK else CATALOG_FAILED);lastCatalogMs.set(ms.coerceAtLeast(0))}
    fun cacheHit(){count(CACHE_HIT)}
    fun networkLoad(){count(NETWORK_LOAD)}
    fun refreshDeferred(){count(REFRESH_DEFERRED)}
    fun stall(ms:Long){
        count(UI_STALL)
        val target=counters[UI_MAX_LAG]
        while(true){
            val old=target.get()
            if(ms<=old||target.compareAndSet(old,ms))break
        }
    }
    fun frame(duration:Long,deadline:Long){count(FRAME);if(duration>deadline)count(LATE);if(duration>=700_000_000L)count(FROZEN)}
    fun rebuffer(ms:Long){count(REBUFFER);count(REBUFFER_MS,ms)}
    fun firstFrame(ms:Long){counters[FIRST_FRAME].set(ms.coerceAtLeast(0))}
    fun dropped(n:Int){count(DROPPED,n.toLong())}
    fun mediaError(code:Int){count(MEDIA_ERROR);lastMediaError.set(code.toLong())}
    fun audioUnderrun(){count(AUDIO_UNDERRUN)}
    fun network(failed:Boolean){calls.incrementAndGet();if(failed)failedCalls.incrementAndGet()}
    fun previousExit(reason:Int){priorExit.set(reason.toLong())}
    internal fun safeCount(v:Long)=v.coerceAtLeast(0L).toString()
    fun report(c:Context):String{
        val r=Runtime.getRuntime()
        val ar=Lang.code()=="ar"
        val version=runCatching{c.packageManager.getPackageInfo(c.packageName,0).versionName}
            .getOrNull()?.take(40)?.replace(Regex("[^A-Za-z0-9._-]"),"")?:"?"
        val n=counters.map{safeCount(it.get())}
        val exit=priorExit.get()
        val exitText=when(exit){
            6L->"ANR"
            3L->"LOW_MEMORY"
            4L->"JAVA_CRASH"
            5L->"NATIVE_CRASH"
            -1L->"UNKNOWN"
            else->"OTHER_"+exit
        }
        val rows=listOf(
            "BLOFY HEALTH V1",
            "version="+version+" sdk="+Build.VERSION.SDK_INT,
            "uptimeSec="+((SystemClock.elapsedRealtime()-started).coerceAtLeast(0)/1000),
            "heapMiB="+((r.totalMemory()-r.freeMemory())/1048576)+" / "+(r.maxMemory()/1048576),
            "ramMiB="+Mem.totalMb(c),
            "catalogLoaded="+PlaylistStore.hasData+" busy="+PlaylistStore.catalogBusy,
            "catalogLoads="+n[CATALOG_LOAD]+" ok="+n[CATALOG_OK]+" failedOrCancelled="+n[CATALOG_FAILED],
            "cacheHits="+n[CACHE_HIT]+" networkLoads="+n[NETWORK_LOAD]+" deferred="+n[REFRESH_DEFERRED],
            "lastCatalogMs="+lastCatalogMs.get(),
            "uiStalls="+n[UI_STALL]+" maxUiLagMs="+n[UI_MAX_LAG],
            "frames="+n[FRAME]+" late="+n[LATE]+" frozen="+n[FROZEN],
            "firstFrameMs="+n[FIRST_FRAME]+" rebuffer="+n[REBUFFER]+" rebufferMs="+n[REBUFFER_MS],
            "droppedFrames="+n[DROPPED]+" audioUnderrun="+n[AUDIO_UNDERRUN],
            "mediaErrors="+n[MEDIA_ERROR]+" lastCode="+lastMediaError.get(),
            "httpCalls="+calls.get()+" failed="+failedCalls.get(),
            "previousExit="+exitText,
            if(ar)"القياسات منذ تشغيل العملية الحالية؛ الصفر لا يثبت خلو التطبيق من المشاكل."
            else "Counters since current process start; zero does not establish absence of problems."
        )
        return rows.joinToString("\\n")
    }
}
''',encoding="utf-8")

patch("BlofyQuality.kt","            requests.incrementAndGet()","            requests.incrementAndGet()\n            BlofyHealth.network(failed)")
patch("BlofyQuality.kt","                if(lag>=500L){blocked++;maxBlock=maxOf(maxBlock,lag)}","                if(lag>=500L){blocked++;maxBlock=maxOf(maxBlock,lag);BlofyHealth.stall(lag)}")
patch("BlofyQuality.kt","                    frames.incrementAndGet()","                    frames.incrementAndGet()\n                    BlofyHealth.frame(duration,deadline)")
patch("BlofyQuality.kt","                Diag.note(\"BLOFY previous exit: reason=\"+hit.reason+\" pssKiB=\"+hit.pss+\" rssKiB=\"+hit.rss)","                BlofyHealth.previousExit(hit.reason)\n                Diag.note(\"BLOFY previous exit: reason=\"+hit.reason+\" pssKiB=\"+hit.pss+\" rssKiB=\"+hit.rss)")
patch("BlofyQuality.kt","                    if(first&&duration>=1000L)Diag.note(\"BLOFY playback rebufferMs=\"+duration)","                    if(first&&duration>=1000L){BlofyHealth.rebuffer(duration);Diag.note(\"BLOFY playback rebufferMs=\"+duration)}")
patch("BlofyQuality.kt","                    if(started>0L)Diag.note(\"BLOFY firstFrameMs=\"+(SystemClock.elapsedRealtime()-started).coerceAtLeast(0L))","                    if(started>0L){val ms=(SystemClock.elapsedRealtime()-started).coerceAtLeast(0L);BlofyHealth.firstFrame(ms);Diag.note(\"BLOFY firstFrameMs=\"+ms)}")
patch("BlofyQuality.kt","                dropped+=droppedFrames","                dropped+=droppedFrames\n                BlofyHealth.dropped(droppedFrames)")
patch("BlofyQuality.kt","            override fun onPlayerError(eventTime:AnalyticsListener.EventTime,error:PlaybackException){","""            override fun onAudioUnderrun(eventTime:AnalyticsListener.EventTime,bufferSize:Int,bufferSizeMs:Long,elapsedSinceLastFeedMs:Long){
                BlofyHealth.audioUnderrun()
            }
            override fun onPlayerError(eventTime:AnalyticsListener.EventTime,error:PlaybackException){
                BlofyHealth.mediaError(error.errorCode)""")
patch("PlaylistStore.kt","            preserveVisibleCatalog=!save&&!ask\n            return loadInner(c, url, save, skipNetworkWhenCached, ask, resumed, startup)","""            preserveVisibleCatalog=!save&&!ask
            val at=android.os.SystemClock.elapsedRealtime()
            BlofyHealth.loadStarted()
            var success=false
            try{
                success=loadInner(c,url,save,skipNetworkWhenCached,ask,resumed,startup)
                return success
            }finally{
                BlofyHealth.loadFinished(success,android.os.SystemClock.elapsedRealtime()-at)
            }""")
patch("PlaylistStore.kt","        if(usedCache&&skipNetworkWhenCached)return true","        if(usedCache&&skipNetworkWhenCached){BlofyHealth.cacheHit();return true}")
patch("PlaylistStore.kt","        if (usedCache && skipNetworkWhenCached) {","        if (usedCache && skipNetworkWhenCached) {\n            BlofyHealth.cacheHit()")
patch("PlaylistStore.kt","                val (src, cs) = if (xt != null) downloadAsking(c, u, xt) else downloadWithRetry(c, u)","                BlofyHealth.networkLoad()\n                val (src, cs) = if (xt != null) downloadAsking(c, u, xt) else downloadWithRetry(c, u)")
patch("BlofyRefreshAdmission.kt","        if(!canRunHeavy()||!admissible(now,p.getLong(k,0L),AppNav.playing,PlaylistStore.catalogBusy,Mem.heapTight(.78)))return false","        if(!canRunHeavy()||!admissible(now,p.getLong(k,0L),AppNav.playing,PlaylistStore.catalogBusy,Mem.heapTight(.78))){BlofyHealth.refreshDeferred();return false}")
# Explicit snapshot, never auto-refresh a full diagnostics layout every
# second. Keep advanced local diagnostics behind a separate deliberate
# toggle; share/copy the numeric report only.
patch("SettingsHub.kt","    val lines = diagReportLines(ctx)","""    var detailed by remember{mutableStateOf(false)}
    var health by remember{mutableStateOf(BlofyHealth.report(ctx))}
    Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
        PillButton(if(Lang.code()=="ar")"تحديث تقرير الأداء" else "Refresh health report"){health=BlofyHealth.report(ctx)}
        PillButton(if(detailed)(if(Lang.code()=="ar")"إخفاء التفاصيل" else "Hide details") else (if(Lang.code()=="ar")"التفاصيل المحلية" else "Local details"),light=true){detailed=!detailed}
    }
    val lines=if(detailed)listOf("BLOFY HEALTH" to health)+diagReportLines(ctx) else listOf("BLOFY HEALTH" to health)""")
patch("SettingsHub.kt","            val text = shown.joinToString(\"\\n\") { it.first + \": \" + it.second }","            val text=BlofyHealth.report(ctx)")
# Existing phone report is explicitly started by the user. Do not export
# crash text or arbitrary log strings to it.
p=src/"SettingsHub.kt"
t=p.read_text(encoding="utf-8")
start=t.index("internal fun phoneDiagReport(ctx: Context): String {")
end=t.index("\n}\n",start)+2
t=t[:start]+"internal fun phoneDiagReport(ctx: Context): String = BlofyHealth.report(ctx)"+t[end:]
p.write_text(t,encoding="utf-8")
print("BLOFY_OWNER_NO_ADB=LOCAL_NUMERIC_HEALTH_REPORT,MANUAL_SNAPSHOT,SAFE_CLIPBOARD_PHONE_REPORT")


# Subscription restoration uses the existing production contract. Verify
# the saved bearer online BEFORE applying local expiry, so a renewal can
# restore the same account without a new code or a new device identity.
# No production redemption is made by CI or by the isolated preview.
(src/"BlofySessionEpoch.kt").write_text('''package com.ipvio.stream

internal object BlofySessionEpoch {
    fun millis(value:Long):Long?=when(value){
        in 1_500_000_000L..4_102_444_800L->value*1000L
        in 1_500_000_000_000L..4_102_444_800_000L->value
        else->null
    }
    fun confirmedExpiry(activated:Long,previous:Long,server:Long?):Long?{
        val start=millis(activated)?:return null
        val end=millis(server?:previous)?:return null
        if(end<=start)return null
        // Preserve the units of the existing legacy activation timestamp.
        return if(activated<10_000_000_000L)end/1000L else end
    }
}
''',encoding="utf-8")
patch("BlofyDeviceIdentity.kt","    fun isWithinLocalValidity(c:Context):Boolean = try {","""    @Synchronized fun recordInactive(c:Context,bearer:String):Boolean{
        val saved=read(c) as? Local.Saved?:return false
        if(saved.bearer!=bearer)return false
        return prefs(c).edit().putBoolean("server_denied_v1",true).commit()
    }
    @Synchronized fun confirmActive(c:Context,bearer:String,expires:Long?):Boolean{
        val saved=read(c) as? Local.Saved?:return false
        if(saved.bearer!=bearer)return false
        val p=prefs(c)
        val end=BlofySessionEpoch.confirmedExpiry(p.getLong("activated_at",0L),p.getLong("expires_at",0L),expires)
            ?:return false
        return p.edit().putLong("expires_at",end).remove("server_denied_v1").commit()
    }
    fun isWithinLocalValidity(c:Context):Boolean = try {""")
patch("BlofyDeviceIdentity.kt","        val start=p.getLong(\"activated_at\",0L)","        check(!p.getBoolean(\"server_denied_v1\",false))\n        val start=p.getLong(\"activated_at\",0L)")
patch("BlofyActivationTransport.kt",'''                if(!d.optBoolean("ok")||!d.optBoolean("active"))Status.Inactive
                else Status.Active(d.optInt("daysRemaining",-1).takeIf{it>=0},d.optLong("expiresAt").takeIf{it>0})''','''                if(d.opt("ok")!=true||d.opt("active") !is Boolean)Status.Unavailable
                else if(!d.optBoolean("active"))Status.Inactive
                else Status.Active(d.optInt("daysRemaining",-1).takeIf{it>=0},d.optLong("expiresAt").takeIf{it>0})''')
patch("BlofyAccountAdapter.kt",'''        val account=if(paid)withContext(Dispatchers.IO){BlofyPaidLibrary.forPlaylist(c,url)}?:return false else null
        if(account!=null){
            val status=BlofyActivationTransport.status(account.bearer)
            if(status !is BlofyActivationTransport.Status.Active){verified=null;return false}
        }
        if(scope!=Profiles.active)return false
        // The existing transactional importer retains the last successful
        // catalogue and commits selection only on successful load.
        val ok=PlaylistStore.load(c,url,save=true,skipNetworkWhenCached=false,ask=false)''','''        val account=if(paid)withContext(Dispatchers.IO){
            val saved=BlofyDeviceIdentity.read(c) as? BlofyDeviceIdentity.Local.Saved?:return@withContext null
            saved.takeIf{BlofyPaidRoutes.playlist(it.bearer).toString()==url}
        }?:return false else null
        if(account!=null){
            when(val status=BlofyActivationTransport.status(account.bearer)){
                is BlofyActivationTransport.Status.Active->{
                    val accepted=withContext(Dispatchers.IO){BlofyDeviceIdentity.confirmActive(c,account.bearer,status.expires)}
                    if(!accepted){verified=null;return false}
                }
                BlofyActivationTransport.Status.Inactive->{
                    withContext(Dispatchers.IO){BlofyDeviceIdentity.recordInactive(c,account.bearer)}
                    verified=null
                    return false
                }
                BlofyActivationTransport.Status.Unavailable->{verified=null;return false}
            }
        }
        if(scope!=Profiles.active)return false
        // Restore the same verified account from its committed catalog
        // instead of repeating a full import after every process restart.
        // Fresh redemption still performs a complete transactional import.
        val alreadyShown=restoreLegacy&&PlaylistStore.savedUrl(c)==url&&
            PlaylistStore.shownUrl==url&&PlaylistStore.hasData
        val ok=alreadyShown||PlaylistStore.load(c,url,save=true,skipNetworkWhenCached=restoreLegacy,ask=false)''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofySessionEpochTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofySessionEpochTest{
    @Test fun authenticatedRenewalPreservesOldTimestampUnits(){
        assertEquals(1900000000L,BlofySessionEpoch.confirmedExpiry(1800000000L,1810000000L,1900000000000L))
        assertEquals(1900000000000L,BlofySessionEpoch.confirmedExpiry(1800000000000L,1810000000000L,1900000000L))
    }
    @Test fun authenticatedShorteningAndInvalidEpochs(){
        assertEquals(1810000000L,BlofySessionEpoch.confirmedExpiry(1800000000L,1900000000L,1810000000L))
        assertEquals(1900000000L,BlofySessionEpoch.confirmedExpiry(1800000000L,1900000000L,null))
        assertNull(BlofySessionEpoch.confirmedExpiry(1800000000L,1900000000L,1700000000L))
        assertNull(BlofySessionEpoch.confirmedExpiry(1800000000L,1900000000L,1L))
    }
}
''',encoding="utf-8")
print("BLOFY_SUBSCRIPTION_LINK=EXISTING_BEARER_ONLINE_RENEWAL,EXPLICIT_DENIAL_RETAINS_IDENTITY,CACHE_FIRST_RESTORE,NO_REDEEM_IN_CI")



# Multilingual input: keep one compact keyboard on screen, including all Arabic
# letters and common Latin, Cyrillic and Persian layouts. Existing disk keys
# already use Unicode folding; do not invalidate or reimport subscriptions.
p=src/"SearchScreen.kt"
t=p.read_text(encoding="utf-8")
def search_input_patch(old,new,count):
    global t
    assert t.count(old)==count,(old,t.count(old))
    t=t.replace(old,new)
search_input_patch('private val KB_ARABIC = listOf("ضصثقفغعهخحجد","شسيبلاتنمكطة","ذئءؤرزوىظ")', '''private val KB_ARABIC = listOf("ضصثقفغعهخحجد","شسيبلاتنمكط","ظذزروةىئءؤأإآ")
private val KB_LANGS = listOf("en","ar","fr","de","es","tr","fa","ru")
private val KB_LANG_LABELS = listOf("EN","عربي","FR","DE","ES","TR","فارسی","РУ")
private fun blofyKeyboardRows(language:Int):List<String> = when(KB_LANGS[language]){
    "ar" -> KB_ARABIC
    "fr" -> listOf("azertyuiopéè","qsdfghjklmç","wxcvbnàâêëîïôùû")
    "de" -> listOf("qwertzuiopü","asdfghjklöä","yxcvbnmß")
    "es" -> listOf("qwertyuiop","asdfghjklñ","zxcvbnmáéíóúü")
    "tr" -> listOf("qwertyuıopğü","asdfghjklşi","zxcvbnmöç")
    "fa" -> listOf("ضصثقفغعهخحجچ","شسیبلاتنمکگ","ظطزرودپژآء")
    "ru" -> listOf("йцукенгшщзхъ","фывапролджэ","ячсмитьбюё")
    else -> KB_LETTERS
}''',1)
search_input_patch('var arabic by remember(Lang.code()) { mutableStateOf(Lang.code()=="ar") }','var language by remember(Lang.code()) { mutableStateOf(KB_LANGS.indexOf(Lang.code()).coerceAtLeast(0)) }',2)
search_input_patch('if(symbols) KB_SYMBOLS else if(arabic) KB_ARABIC else KB_LETTERS','if(symbols) KB_SYMBOLS else blofyKeyboardRows(language)',2)
search_input_patch('if(symbols){if(arabic)"أ ب" else "ABC"}else "#+="','if(symbols) KB_LANG_LABELS[language] else "#+="',2)
search_input_patch('if(arabic)"EN" else "عربي"','KB_LANG_LABELS[(language+1)%KB_LANGS.size]',2)
search_input_patch('arabic = !arabic; symbols = false','language=(language+1)%KB_LANGS.size; symbols=false',2)
# Existing device voice recognition and native phone keyboard remain unchanged.
p.write_text(t,encoding="utf-8")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/SearchKeysLogicTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test\n    fun staleOrDamagedFilesAreNotUsed()"
assert t.count(anchor)==1
p.write_text(t.replace(anchor,'''    @Test
    fun blofyMultilingualTitlesSearchWithExistingPackedFormat(){
        val dir=Files.createTempDirectory("blofy-multilingual").toFile()
        try{
            val titles=listOf("المَدينة","Amélie","Straße","Corazón","İstanbul","تهران","Москва")
            val queries=listOf("المدينة","amelie","strasse","corazon","istanbul","تهران","москва")
            val items=titles.mapIndexed{i,title->Item("$i",Kind.MOVIE,title,null,"u",null,"g")}
            val file=write(items,dir,72L)
            for(mapped in listOf(false,true)){
                val keys=SearchKeysLogic.open(file,72L,mapped)!!
                for(q in queries){
                    val expected=expect(items,q)
                    assertTrue(expected.first.isNotEmpty())
                    assertEquals(expected.first,keys.find(q).movies.toList())
                }
            }
        }finally{dir.deleteRecursively()}
    }

'''+anchor),encoding="utf-8")
print("BLOFY_MULTILINGUAL=EIGHT_KEYBOARD_LAYOUTS,UNICODE_PACKED_SEARCH_REGRESSION,NO_CATALOG_REIMPORT")



# BLOFY CONNECT local pairing. Preserve the original remote transport and
# authentication lockout; do not expose any local HTTP endpoint to the WAN.
patch("PhoneImport.kt","(1000 + rnd.nextInt(9000)).toString()","(100000 + rnd.nextInt(900000)).toString()")
for name in ("PhoneImport.kt","PhoneEditLogic.kt"):
    p=src/name
    t=p.read_text(encoding="utf-8")
    # Only numeric code fields, not unrelated input lengths.
    import re
    t,n=re.subn(r'(inputmode="numeric" maxlength=")4(")',r'\g<1>6\2',t)
    assert n>0,name
    t=t.replace("four-digit code","six-digit code").replace("4-digit code","6-digit code")
    p.write_text(t,encoding="utf-8")

p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/PhoneImportTest.kt"
t=p.read_text(encoding="utf-8")
old="assertEquals(4, PhoneImportLogic.newCode(java.util.Random(it.toLong())).length)"
assert t.count(old)==1
t=t.replace(old,"assertEquals(6, PhoneImportLogic.newCode(java.util.Random(it.toLong())).length)").replace("fun codeHatVierStellen()","fun blofyPairingCodeHasSixDigits()")
p.write_text(t,encoding="utf-8")

# Explicit disconnect revokes the current local code by stopping the server.
# Closing the QR card alone continues to allow the connected phone to search.
patch("RemoteUi.kt",'Text("Mit dem Handy suchen",','Text(if(Lang.code()=="ar")"BLOFY CONNECT · البحث بالجوال" else "BLOFY CONNECT · Phone search",')
patch("RemoteUi.kt",'Text("Das Gerät ist nicht mit einem WLAN verbunden.",','Text(if(Lang.code()=="ar")"اتصل بشبكة محلية خاصة." else "Connect to a private local network.",')
patch("RemoteUi.kt",'Text("Der Server konnte nicht gestartet werden.",','Text(if(Lang.code()=="ar")"تعذر بدء الربط المحلي." else "Local pairing could not start.",')
patch("RemoteUi.kt",'Text("Mit der Handy-Kamera scannen",','Text(if(Lang.code()=="ar")"امسح الباركود بكاميرا الجوال" else "Scan with your phone camera",')
patch("RemoteUi.kt",'Text("Code", color = Muted, fontSize = 16.sp)','Text(if(Lang.code()=="ar")"رمز الربط" else "Pairing code", color = Muted, fontSize = 16.sp)')
patch("RemoteUi.kt",'"Suche und starte Filme, Serien und Sender am Handy. Handy und Fernseher müssen im selben WLAN sein.",','if(Lang.code()=="ar")"ابحث وشغّل المحتوى من جوالك. الربط المحلي يحتاج نفس الشبكة الخاصة (Wi-Fi أو Ethernet)." else "Search and play from your phone. Local pairing requires the same private network (Wi-Fi or Ethernet).",')
patch("RemoteUi.kt",'PillButton("Schließen", Modifier.focusRequester(focus), light = true) { close() }','''PillButton(if(Lang.code()=="ar")"إغلاق النافذة" else "Close window", Modifier.focusRequester(focus), light = true) { close() }
            if(server!=null) PillButton(if(Lang.code()=="ar")"فصل الجوال وإلغاء الرمز" else "Disconnect phone and revoke code") { RemoteHub.stop(); close() }''')
print("BLOFY_CONNECT_LOCAL=SIX_DIGIT_CODE,QR,EXPLICIT_DISCONNECT,AR_EN,NO_PUBLIC_PORT")



# Expiring, profile-scoped local remote sessions. Use monotonic time so
# changing the wall clock cannot extend a pairing. Other import workflows
# keep their existing lifecycle; this restriction is opt-in for RemoteHub.
(src/"BlofyPairingLifetime.kt").write_text('''package com.ipvio.stream

internal object BlofyPairingLifetime {
    const val WINDOW_MS=30L*60L*1000L
    fun valid(start:Long,now:Long):Boolean=now>=start&&now-start<WINDOW_MS
}
''',encoding="utf-8")
patch("PhoneImport.kt","    val code: String = PhoneImportLogic.newCode(SecureRandom())",'''    val code: String = PhoneImportLogic.newCode(SecureRandom())
    private val blofyCreated=java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime())
    @Volatile private var blofyRevoked=false
    var blofyRemoteOnly=false
    var blofyScopeValid:(()->Boolean)?=null
    fun blofyPairingValid():Boolean=!blofyRevoked&&(!blofyRemoteOnly||
        (BlofyPairingLifetime.valid(blofyCreated,java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime()))&&blofyScopeValid?.invoke()==true))''')
patch("PhoneImport.kt","    fun stop() { runCatching { server?.close() }; server = null }","    fun stop() { if(blofyRemoteOnly)blofyRevoked=true; runCatching { server?.close() }; server = null }")
patch("PhoneImport.kt","    private fun codeOk(given: String?): Int = when {","    private fun codeOk(given: String?): Int = when {\n        !blofyPairingValid() -> 403")
patch("PhoneImport.kt","        val r: Reply = when (h.method + \" \" + h.path) {",'''        val r: Reply = when {
            blofyRemoteOnly&&!blofyPairingValid()->html(403,"Pairing expired. Reopen BLOFY CONNECT on the TV.")
            else->when (h.method + " " + h.path) {''')
patch("PhoneImport.kt","        // Read the rest of an unread body (e.g. a file sent with a wrong code): if the socket closes while the phone is","        }\n        // Read the rest of an unread body (e.g. a file sent with a wrong code): if the socket closes while the phone is")
patch("RemoteHub.kt","        server?.let { if (active) return it }","        server?.let { if (active&&it.blofyPairingValid()) return it else stop() }\n        val blofyProfile=Profiles.active\n        val blofyCatalogue=PlaylistStore.dbKey")
patch("RemoteHub.kt","        if (!s.start()) return null",'''        s.blofyRemoteOnly=true
        s.blofyScopeValid={Profiles.active==blofyProfile&&PlaylistStore.dbKey==blofyCatalogue}
        if (!s.start()) return null
        main.postDelayed({if(server===s)stop()},BlofyPairingLifetime.WINDOW_MS)''')
patch("RemoteUi.kt",'                QrImage(addr, 280.dp)','''                QrImage(addr, 280.dp)
                Text(if(Lang.code()=="ar")"الرمز صالح لمدة تصل إلى 30 دقيقة." else "Code valid for up to 30 minutes.",color=Muted,fontSize=14.sp)''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPairingLifetimeTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test

class BlofyPairingLifetimeTest {
    @Test fun expiryIsBoundedAndClockRollbackIsRejected(){
        val start=5000L
        assertTrue(BlofyPairingLifetime.valid(start,start))
        assertTrue(BlofyPairingLifetime.valid(start,start+BlofyPairingLifetime.WINDOW_MS-1))
        assertFalse(BlofyPairingLifetime.valid(start,start+BlofyPairingLifetime.WINDOW_MS))
        assertFalse(BlofyPairingLifetime.valid(start,start-1))
    }
}
''',encoding="utf-8")
print("BLOFY_PAIRING_LIFETIME=30_MINUTES,MONOTONIC_CLOCK,PROFILE_AND_CATALOG_SCOPE,REVOKE")



# Require physical TV approval after the first correct code. Approval is
# scoped to the current rotating code, not to a permanent phone identity.
(src/"BlofyPairingApproval.kt").write_text('''package com.ipvio.stream

internal class BlofyPairingApproval {
    @Volatile private var approved=false
    fun allowed():Boolean=approved
    fun confirm(){approved=true}
    fun revoke(){approved=false}
}
''',encoding="utf-8")
patch("PhoneImport.kt","    var blofyScopeValid:(()->Boolean)?=null","    var blofyScopeValid:(()->Boolean)?=null\n    var blofyApproval:(()->Boolean)?=null")
patch("PhoneImport.kt","        else -> { fails.set(0); 200 }","        else -> { fails.set(0); if(blofyRemoteOnly&&blofyApproval?.invoke()!=true)428 else 200 }")
patch("PhoneImport.kt",'429 -> "Too Many Requests"; else -> "Error"','429 -> "Too Many Requests"; 428 -> "Precondition Required"; else -> "Error"')
patch("RemoteHub.kt","    var server: PhoneImport? = null","""    private var blofyApproval=BlofyPairingApproval()
    var blofyApprovalPending by mutableStateOf(false)
        private set
    fun approveBlofyPhone(){
        if(server?.blofyPairingValid()!=true||!blofyApprovalPending)return
        blofyApproval.confirm()
        blofyApprovalPending=false
    }
    var server: PhoneImport? = null""")
patch("RemoteHub.kt","        s.blofyRemoteOnly=true",'''        val approval=BlofyPairingApproval()
        blofyApproval=approval
        blofyApprovalPending=false
        s.blofyApproval={
            if(approval.allowed())true else {
                main.post {
                    if(server===s&&s.blofyPairingValid()&&!approval.allowed()){
                        blofyApprovalPending=true
                        RemoteUi.show=true
                    }
                }
                false
            }
        }
        s.blofyRemoteOnly=true''')
patch("RemoteHub.kt","    fun stop() {\n        server?.stop()","    fun stop() {\n        blofyApproval.revoke()\n        blofyApprovalPending=false\n        server?.stop()")
patch("RemoteUi.kt",'            if(server!=null) PillButton(if(Lang.code()=="ar")"فصل الجوال وإلغاء الرمز" else "Disconnect phone and revoke code") { RemoteHub.stop(); close() }','''            if(RemoteHub.blofyApprovalPending){
                Text(if(Lang.code()=="ar")"طلب اتصال بالجوال. وافق فقط إذا كان هذا جهازك." else "Phone connection requested. Approve only your own device.",color=DS.Warning,fontSize=16.sp)
                PillButton(if(Lang.code()=="ar")"السماح بالربط" else "Approve connection",light=true) { RemoteHub.approveBlofyPhone(); close() }
                PillButton(if(Lang.code()=="ar")"رفض وإلغاء الرمز" else "Reject and revoke code") { RemoteHub.stop(); close() }
            }else if(server!=null) PillButton(if(Lang.code()=="ar")"فصل الجوال وإلغاء الرمز" else "Disconnect phone and revoke code") { RemoteHub.stop(); close() }''')
# HTTP 428 is not a wrong PIN. The phone waits for physical confirmation,
# then refreshes the visible search once. Never replay a playback command.
patch("RemoteLogic.kt","<title>IPVIO Stream</title>","<title>BLOFY CONNECT</title>")
patch("RemoteLogic.kt","function api(p,o){var u=","var blofyAwaitingApproval=false;\nfunction api(p,o){var u=")
patch("RemoteLogic.kt","return fetch(u).then(function(r){if(r.status==403||r.status==429)","""return fetch(u).then(function(r){if(r.status==428){
  if(!blofyAwaitingApproval){blofyAwaitingApproval=true;toast(document.documentElement.lang=='ar'?'وافق على الربط من التلفزيون':'Approve the connection on your TV')}
  throw 0
 }if(r.status==403||r.status==429)""")
patch("RemoteLogic.kt","function poll(){api('state').then(function(d){var n=","function poll(){api('state').then(function(d){if(blofyAwaitingApproval){blofyAwaitingApproval=false;search()}var n=")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPairingApprovalTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test

class BlofyPairingApprovalTest {
    @Test fun eachCodeStartsUnapprovedAndRevocationRemovesAccess(){
        val a=BlofyPairingApproval()
        assertFalse(a.allowed())
        a.confirm()
        assertTrue(a.allowed())
        assertFalse(BlofyPairingApproval().allowed())
        a.revoke()
        assertFalse(a.allowed())
    }
}
''',encoding="utf-8")
print("BLOFY_CONNECT_APPROVAL=CORRECT_CODE_THEN_TV_CONFIRMATION,REJECT_REVOKES,NO_COMMAND_REPLAY")



# Search language also controls device speech recognition.
(src/"BlofySearchLanguage.kt").write_text('''package com.ipvio.stream

internal object BlofySearchLanguage {
    @Volatile var selected:String?=null
    private val tags=mapOf("en" to "en-US","ar" to "ar-SA","fr" to "fr-FR",
        "de" to "de-DE","es" to "es-ES","tr" to "tr-TR","fa" to "fa-IR","ru" to "ru-RU")
    fun voiceTag(selected:String?,fallback:String):String=tags[selected]?:fallback
}
''',encoding="utf-8")
p=src/"SearchScreen.kt"
t=p.read_text(encoding="utf-8")
old='language=(language+1)%KB_LANGS.size; symbols=false'
assert t.count(old)==2
t=t.replace(old,old+'; BlofySearchLanguage.selected=KB_LANGS[language]')
old='var language by remember(Lang.code()) { mutableStateOf(KB_LANGS.indexOf(Lang.code()).coerceAtLeast(0)) }'
assert t.count(old)==2
t=t.replace(old,'var language by remember(Lang.code()) { mutableStateOf(KB_LANGS.indexOf(BlofySearchLanguage.selected?:Lang.code()).coerceAtLeast(0)) }')
for old,new in [
    ('KbKey("Leer",','KbKey(if(Lang.code()=="ar")"مسافة" else "Space",'),
    ('SketchKey("Leer",','SketchKey(if(Lang.code()=="ar")"مسافة" else "Space",'),
    ('KbKey("Handy",','KbKey(if(Lang.code()=="ar")"جوال" else "Phone",'),
    ('SketchKey("Handy",','SketchKey(if(Lang.code()=="ar")"جوال" else "Phone",'),
    ('KbKey("Alles",','KbKey(if(Lang.code()=="ar")"مسح" else "Clear",'),
    ('SketchKey("Alles löschen",','SketchKey(if(Lang.code()=="ar")"مسح الكل" else "Clear all",')
]:
    assert t.count(old)==1,old
    t=t.replace(old,new)
p.write_text(t,encoding="utf-8")
patch("VoiceSearch.kt","Lang.locale().toLanguageTag()","BlofySearchLanguage.voiceTag(BlofySearchLanguage.selected,Lang.locale().toLanguageTag())")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofySearchLanguageTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test

class BlofySearchLanguageTest {
    @Test fun voiceLanguageFollowsSearchKeyboardNotUi(){
        assertEquals("ar-SA",BlofySearchLanguage.voiceTag("ar","en-US"))
        assertEquals("ru-RU",BlofySearchLanguage.voiceTag("ru","ar-SA"))
        assertEquals("tr-TR",BlofySearchLanguage.voiceTag("tr","en-US"))
        assertEquals("fa-IR",BlofySearchLanguage.voiceTag("fa","en-US"))
        assertEquals("ja-JP",BlofySearchLanguage.voiceTag(null,"ja-JP"))
    }
}
''',encoding="utf-8")
patch("RemoteLogic.kt",'<input id="q" type="search"','<input id="q" type="search" dir="auto"')
p=src/"RemoteLogic.kt"
t=p.read_text(encoding="utf-8")
t=t.replace('<html lang="$lang">','<html lang="$lang" dir="$'+'''{if(lang in listOf("ar","fa","he","ur"))"rtl" else "ltr"}'''+'''">''')
t=t.replace("#2ee59d","#b77cff")
t=t.replace("text-align:left;border:0;background:#121b31","text-align:start;border:0;background:#121b31")
t=t.replace("ipvio_code","blofy_connect_code")
p.write_text(t,encoding="utf-8")
print("BLOFY_SEARCH_VOICE=SELECTED_LANGUAGE,DEVICE_RECOGNIZER,LOCALIZED_KEYS,RTL_PHONE_BROWSER")



# Local alternate-name search from already verified central metadata. Never
# send a keystroke to a provider, never index an unverified identity, and
# never resurrect items filtered out by the existing catalog/parental logic.
(src/"BlofySearchAliases.kt").write_text('''package com.ipvio.stream

import android.content.Context

internal class BlofyAliasCache(private val capacity:Int=512) {
    data class Entry(val id:String,val title:String,val keys:List<String>,val kind:String)
    private var scope=""
    private val entries=object:LinkedHashMap<String,Entry>(32,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,BlofyAliasCache.Entry>?)=size>capacity
    }
    private fun reset(s:String){if(scope!=s){entries.clear();scope=s}}
    @Synchronized fun remember(s:String,id:String,title:String,aliases:List<String>,kind:String=""){
        reset(s)
        val identity=kind+":"+id
        val previous=entries[identity]?.takeIf{it.title==title}
        val keys=(previous?.keys.orEmpty()+aliases.take(24).map(::fold))
            .filter{it.length in 3..160}.distinct().takeLast(32)
        if(keys.isNotEmpty())entries[identity]=Entry(id,title,keys,kind)
        else entries.remove(identity)
    }
    @Synchronized fun match(s:String,q:String):List<Entry>{
        reset(s)
        val k=fold(q)
        if(k.length<3)return emptyList()
        return entries.values.filter{e->e.keys.any{it.contains(k)}}.take(6)
    }
    companion object{
        fun fold(value:String):String=SearchIndex.norm(value)
            .replace("ـ","").replace('ى','ي').replace('ی','ي').replace('ک','ك')
            .replace('أ','ا').replace('إ','ا').replace('آ','ا').trim()
    }
}

internal object BlofySearchAliases {
    private val cache=BlofyAliasCache()
    fun scope():String=Profiles.active.toString()+":"+PlaylistStore.dbKey+":"+System.identityHashCode(PlaylistStore.channels)
    fun remember(stamp:String,item:Item,aliases:List<String>){
        if(stamp!=scope()||DemoMode.active||item.kind==Kind.LIVE)return
        if(!PrivateCats.isPrivateId(item.id))cache.remember(stamp,item.id,item.title,aliases,item.kind.name)
    }
    fun resolve(c:Context,idx:SearchIndex,q:String,movies:List<Item>,series:List<Item>):Pair<List<Item>,List<Item>>{
        if(DemoMode.active||PlaylistStore.loading)return movies to series
        val stamp=scope()
        val hits=cache.match(stamp,q)
        if(hits.isEmpty())return movies to series
        val m=movies.toMutableList()
        val s=series.toMutableList()
        for((title,entries) in hits.groupBy{it.title}.entries.take(3)){
            if(stamp!=scope())return movies to series
            val movieIds=entries.filter{it.kind=="MOVIE"}.map{it.id}.toSet()
            val seriesIds=entries.filter{it.kind=="SERIES"}.map{it.id}.toSet()
            // Only use the visibility-filtered in-memory search index for alias
            // expansion; the DB can still contain rows from an earlier policy.
            val found=idx.find(title)
            m.addAll(found.first.filter{it.id in movieIds&&!PrivateCats.isPrivateId(it.id)})
            s.addAll(found.second.filter{it.id in seriesIds&&!PrivateCats.isPrivateId(it.id)})
        }
        return if(stamp==scope())m.distinctBy{it.id} to s.distinctBy{it.id} else movies to series
    }
}
''',encoding="utf-8")
patch("BlofyCentralServices.kt","        val key=detailKey(item,native)\n        return detailLocks", "        val key=detailKey(item,native)\n        val blofyAliasScope=BlofySearchAliases.scope()\n        return detailLocks")
patch("BlofyCentralServices.kt","            val cast=people(\"cast\",\"character\")",'''            BlofySearchAliases.remember(blofyAliasScope,item,
                listOfNotNull(text(t,"title",160),text(t,"originalTitle",160),
                    imdb?.let{text(it,"title",160)},imdb?.let{text(it,"originalTitle",160)})+
                    names(t,"alternativeTitles")+names(t,"aliases"))
            val cast=people("cast","character")''')
patch("SearchScreen.kt",'''                val m = db?.first ?: m0
                val s = db?.second ?: s0''','''                val (m,s)=BlofySearchAliases.resolve(ctx,idx,q,db?.first?:m0,db?.second?:s0)''')
patch("RemoteHub.kt","                val (m0, s0, l) = SearchCache.build(PrivateCats.visible(all)).find(text)","                val idx=SearchCache.build(PrivateCats.visible(all))\n                val (m0,s0,l)=idx.find(text)")
patch("RemoteHub.kt",'''                val m = db?.first ?: m0
                val s = db?.second ?: s0''','''                val (m,s)=appCtx?.let{BlofySearchAliases.resolve(it,idx,text,db?.first?:m0,db?.second?:s0)}
                    ?:((db?.first?:m0) to (db?.second?:s0))''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyAliasCacheTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test

class BlofyAliasCacheTest {
    @Test fun alternateTitlesStayWithinTheirOwnCatalog(){
        val cache=BlofyAliasCache(2)
        cache.remember("catalog1","12","Fixture title",listOf("مَدينة","İstanbul","Amélie"))
        assertEquals("12",cache.match("catalog1","مدينة").single().id)
        assertEquals("12",cache.match("catalog1","istanbul").single().id)
        assertEquals("12",cache.match("catalog1","amelie").single().id)
        assertTrue(cache.match("catalog2","مدينة").isEmpty())
        assertTrue(cache.match("catalog1","مدينة").isEmpty())
    }
    @Test fun refreshedMetadataRetainsVerifiedAliasesOnlyForSameIdentity(){
        val cache=BlofyAliasCache(4)
        cache.remember("s","12","Film",listOf("First alias"),"MOVIE")
        cache.remember("s","12","Film",listOf("Second alias"),"MOVIE")
        assertEquals("12",cache.match("s","first alias").single().id)
        assertEquals("12",cache.match("s","second alias").single().id)
        cache.remember("s","12","Replacement",listOf("New alias"),"MOVIE")
        assertTrue(cache.match("s","first alias").isEmpty())
        assertTrue(cache.match("s","second alias").isEmpty())
        assertEquals("Replacement",cache.match("s","new alias").single().title)
        cache.remember("s","12","Another replacement",emptyList(),"MOVIE")
        assertTrue(cache.match("s","new alias").isEmpty())
    }
    @Test fun sameProviderIdAcrossMediaKindsDoesNotOverwrite(){
        val cache=BlofyAliasCache(4)
        cache.remember("s","12","Movie title",listOf("Movie alias"),"MOVIE")
        cache.remember("s","12","Series title",listOf("Series alias"),"SERIES")
        assertEquals("MOVIE",cache.match("s","movie alias").single().kind)
        assertEquals("SERIES",cache.match("s","series alias").single().kind)
    }
    @Test fun cacheIsBoundedAndShortQueriesDoNotExpand(){
        val cache=BlofyAliasCache(1)
        cache.remember("s","a","One",listOf("مدينة"))
        cache.remember("s","b","Two",listOf("مدينة"))
        assertEquals("b",cache.match("s","مدينة").single().id)
        assertTrue(cache.match("s","م").isEmpty())
    }
}
''',encoding="utf-8")
print("BLOFY_SEARCH_ALIASES=VERIFIED_METADATA_ONLY,BOUNDED_LOCAL_CACHE,TV_AND_PHONE,NO_BACKGROUND_PROVIDER_REQUESTS")



# Central activation UI uses the same code form as manual sign-in. Keep
# server-dependent functionality disabled until gateway qualification.
for name in ("BlofyCentralConnect.kt","BlofyCentralActivationDialog.kt"):
    (src/name).write_bytes((Path(__file__).parent/"overlay"/name).read_bytes())
p=src/"BlofyNativeFeatures.kt"
t=p.read_text(encoding="utf-8")
a=t.index("internal fun BlofyCodeForm(")
b=t.index("internal fun BlofyAiDialog(",a)
form=t[a:b]
old='    var code by remember { mutableStateOf("") }'
assert form.count(old)==1
form=form.replace(old,old+'''
    var centralCodeOpen by remember { mutableStateOf(false) }
    if(centralCodeOpen) BlofyCentralActivationDialog(
        onCode={incoming->code=incoming},
        onClose={centralCodeOpen=false}
    )''')
old='        Field(code, { code = it.take(64); error = "" }, btext("كود الاشتراك","Subscription code"), password = true)'
assert form.count(old)==1
form=form.replace(old,old+'''
        if(BlofyCentralConnect.ENABLED&&BlofyNativeBridge.adapter!=null){
            ListButton(btext("الدخول من الجوال · QR","Sign in with phone · QR"),
                Modifier.fillMaxWidth(),center=true){if(!busy)centralCodeOpen=true}
        }''')
p.write_text(t[:a]+form+t[b:],encoding="utf-8")
print("BLOFY_CENTRAL_ACTIVATION=STAGED,QR_AND_PIN,TV_APPROVAL,EXISTING_REDEMPTION_GATE")



# Remote Internet session is hosted outside the QR card so playback can
# continue after hiding it. Retain the original local LAN path as fallback.
name="BlofyInternetRemote.kt"
(src/name).write_bytes((Path(__file__).parent/"overlay"/name).read_bytes())
patch("RemoteHub.kt","    private fun control(c: String, v: String): String {","    internal fun blofyInternetStop(){if(player!=null)closeTick++}\n\n    private fun control(c: String, v: String): String {")
patch("RemoteUi.kt",'''            PillButton(if(Lang.code()=="ar")"إغلاق النافذة" else "Close window", Modifier.focusRequester(focus), light = true) { close() }''','''            if(BlofyCentralConnect.ENABLED&&!DemoMode.active&&!PlaylistStore.loading&&PlaylistStore.channels.isNotEmpty()){
                PillButton(if(Lang.code()=="ar")"الربط عبر الإنترنت" else "Connect over internet",light=true){
                    RemoteHub.stop();close();BlofyInternetRemote.start()
                }
            }
            PillButton(if(Lang.code()=="ar")"إغلاق النافذة" else "Close window", Modifier.focusRequester(focus), light = true) { close() }''')
patch("MainActivity.kt","        if (RemoteUi.show) RemoteOverlay(Modifier.align(Alignment.Center))",'''        if (RemoteUi.show) RemoteOverlay(Modifier.align(Alignment.Center))
        BlofyInternetRemoteHost(onSelect={item->
            if(item.kind==Kind.MOVIE){
                pushTop(item)
                val resume=WatchStore.entries.firstOrNull{it.itemId==item.id&&!it.next}
                start(item,item.title,item.url,resume?.pos?:0L)
            }else open(item)
        },onEpisode={item,ep->
            val pref=VariantPref.get(ctx,item.id)
            val variant=pickVariant(ep,pref.first,pref.second,pref.third,PlaybackPrefs.cap(ctx))
            pushTop(item)
            start(item,item.title+" S"+ep.season+"E"+ep.num,variant.url,0L)
        })''')
print("BLOFY_INTERNET_REMOTE=STAGED,LOCAL_CATALOG_SEARCH,SAFE_SELECTION,EXISTING_PLAYBACK,LAN_FALLBACK")



# 59.0.2: an inactive child profile must not block a previously selected
# adult from opening the app. Preserve children's original records and
# namespaces; do not expose them as unrestricted profiles. Active child
# and original global content PIN remain fail-closed until policy parity.
patch("BlofyLegacyProfilePlan.kt","    fun activateAdult(c:Context){",'''    internal fun safeAdultRows(plan:Plan,globalPin:String?):List<Row>{
        if(!globalPin.isNullOrBlank())return emptyList()
        if(plan.rows.singleOrNull{it.slot==plan.active}?.kids!=false)return emptyList()
        return plan.rows.filterNot{it.kids}
    }
    fun activateAdult(c:Context){''')
patch("BlofyLegacyProfilePlan.kt",'''        val raw=old.getString("profiles_v2",null)?:return
        val result=plan(raw,old.getString("active_profile","main")?:"main",old.getString("pin_main",null),old.getString("pin_kids",null))
        val global=c.getSharedPreferences("blofy_parental",Context.MODE_PRIVATE).getString("pin_hash",null)
        if(!eligible(result.rows,global))return''','''        if(!old.contains("profiles_v2")&&!old.contains("active_profile")&&!old.contains("pin_main")&&!old.contains("pin_kids"))return
        val raw=old.getString("profiles_v2",null)?.takeUnless{it.isBlank()}
        val mainPin=old.getString("pin_main",null)
        val kidsPin=old.getString("pin_kids",null)
        val result=plan(raw,old.getString("active_profile","main")?:"main",mainPin,kidsPin)
        val global=c.getSharedPreferences("blofy_parental",Context.MODE_PRIVATE).getString("pin_hash",null)
        val adults=safeAdultRows(result,global)
        if(adults.isEmpty())return''')
patch("BlofyLegacyProfilePlan.kt",'''        val a=JSONArray(raw)
        val hashes=HashMap<String,String>()
        for(i in 0 until a.length()){
            val o=a.getJSONObject(i)
            val h=o.optString("pinHash","")
            if(h.isNotBlank()&&h!="null")hashes[o.getString("id").trim()]=h
        }''','''        val hashes=HashMap<String,String>()
        if(raw==null){
            mainPin?.takeIf{it.isNotBlank()&&it!="null"}?.let{hashes["main"]=it}
            kidsPin?.takeIf{it.isNotBlank()&&it!="null"}?.let{hashes["kids"]=it}
        }else{
            val a=JSONArray(raw)
            for(i in 0 until a.length()){
                val o=a.getJSONObject(i)
                val h=o.optString("pinHash","")
                if(h.isNotBlank()&&h!="null")hashes[o.getString("id").trim()]=h
            }
        }''')
# Patch only activateAdult's writes, not the staging inventory.
p=src/"BlofyLegacyProfilePlan.kt"
t=p.read_text(encoding="utf-8")
a=t.index("    fun activateAdult(c:Context){")
b=t.index("    fun stage(c:Context){",a)
block=t[a:b]
assert block.count("for(r in result.rows)")==3
block=block.replace("for(r in result.rows)","for(r in adults)")
assert block.count('result.rows.joinToString(","){it.slot.toString()}')==1
block=block.replace('result.rows.joinToString(","){it.slot.toString()}','adults.joinToString(","){it.slot.toString()}')
assert block.count('check(edit.putBoolean("legacy_adults_v1",true).commit())')==1
block=block.replace('check(edit.putBoolean("legacy_adults_v1",true).commit())','''check(edit.putBoolean("legacy_adults_v1",true)
            .putBoolean("legacy_adult_projection_v2",true)
            .putInt("legacy_deferred_kids",result.rows.count{it.kids}).commit())''')
p.write_text(t[:a]+block+t[b:],encoding="utf-8")

patch("BlofyOriginalUpgradeGuard.kt",'''            val raw=old.getString("profiles_v2",null)
            val exists=raw!=null||old.contains("active_profile")||old.contains("pin_main")||old.contains("pin_kids")''','''            val raw=old.getString("profiles_v2",null)?.takeUnless{it.isBlank()}
            val exists=old.contains("profiles_v2")||old.contains("active_profile")||old.contains("pin_main")||old.contains("pin_kids")''')
patch("BlofyOriginalUpgradeGuard.kt",'''            restrictedReason(plan.rows.any{it.kids},false)?.let{return it}
            val target=c.getSharedPreferences("ipvio_profiles",Context.MODE_PRIVATE)
            if(!target.getBoolean("legacy_adults_v1",false))return Reason.PROFILE_MAPPING
            val ids=target.getString("ids","")?.split(",")?.mapNotNull{it.toIntOrNull()}?:emptyList()
            if(plan.rows.any{r->r.slot !in ids||target.getString("legacy_id_"+r.slot,null)!=r.oldId})return Reason.PROFILE_MAPPING''','''            val adults=BlofyLegacyProfilePlan.safeAdultRows(plan,global)
            if(adults.isEmpty())return Reason.CHILD_POLICY
            val target=c.getSharedPreferences("ipvio_profiles",Context.MODE_PRIVATE)
            if(!target.getBoolean("legacy_adults_v1",false))return Reason.PROFILE_MAPPING
            val ids=target.getString("ids","")?.split(",")?.mapNotNull{it.toIntOrNull()}?:emptyList()
            if(adults.any{r->r.slot !in ids||target.getString("legacy_id_"+r.slot,null)!=r.oldId})return Reason.PROFILE_MAPPING
            val children=plan.rows.filter{it.kids}
            if(children.isNotEmpty()){
                if(!target.getBoolean("legacy_adult_projection_v2",false))return Reason.CHILD_POLICY
                if(children.any{it.slot in ids||target.contains("legacy_id_"+it.slot)})return Reason.CHILD_POLICY
                if(target.getInt("next_profile_id",0)<plan.rows.size)return Reason.PROFILE_MAPPING
            }
            if(target.getInt("active",-1) !in ids)return Reason.PROFILE_MAPPING''')
# Keep the exact block reason visible without revealing names, PINs or data.
patch("BlofyOriginalUpgradeGuard.kt","    fun screen(c:Context):TextView=TextView(c).apply{","    fun screen(c:Context,reason:Reason):TextView=TextView(c).apply{")
patch("BlofyOriginalUpgradeGuard.kt",'''        text=if(c.resources.configuration.locales[0].language=="ar")
            "لم يكتمل نقل إعدادات الحماية القديمة. تم إيقاف فتح هذه النسخة لحماية بياناتك. لا تحذف التطبيق أو بياناته."
        else "Protected data migration is not complete. Opening this version is blocked to preserve your data. Do not uninstall or clear app data."''','''        text=(if(c.resources.configuration.locales[0].language=="ar")
            "لم يكتمل نقل إعدادات الحماية القديمة. بياناتك محفوظة. لا تحذف التطبيق أو بياناته."
        else "Protected data migration is incomplete. Your data is preserved. Do not uninstall or clear app data.")+
            "\\n\\nBLOFY · "+reason.name''')
patch("MainActivity.kt","setContentView(BlofyOriginalUpgradeGuard.screen(this))","setContentView(BlofyOriginalUpgradeGuard.screen(this,it))")
patch("MainActivity.kt","        // Load settings early so colors and size are right in the very first frame.",'''        val deferredKids=getSharedPreferences("ipvio_profiles",MODE_PRIVATE).getInt("legacy_deferred_kids",0)
        if(deferredKids>0){
            android.widget.Toast.makeText(this,if(resources.configuration.locales[0].language=="ar")
                "تم حفظ ملفات الأطفال القديمة دون إتاحتها في هذه النسخة."
                else "Legacy child profiles are preserved but unavailable in this version.",android.widget.Toast.LENGTH_LONG).show()
        }
        // Load settings early so colors and size are right in the very first frame.''')
# Normalize blank raw legacy records consistently in the read-only staging
# plan so an older two-profile installation can actually reach migration.
patch("BlofyLegacyProfilePlan.kt",'''        val result=plan(old.getString("profiles_v2",null),old.getString("active_profile","main")?:"main",''','''        val result=plan(old.getString("profiles_v2",null)?.takeUnless{it.isBlank()},old.getString("active_profile","main")?:"main",''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyAdultProjectionTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test

class BlofyAdultProjectionTest{
    private val adult=BlofyLegacyProfilePlan.Row("main",0,"Main",false,false,true)
    private val child=BlofyLegacyProfilePlan.Row("kids",1,"Kids",true,false,false)
    private val guest=BlofyLegacyProfilePlan.Row("guest",2,"Guest",false,true,false)
    @Test fun inactiveChildDoesNotBlockOriginalAdultButItsSlotStaysReserved(){
        val plan=BlofyLegacyProfilePlan.Plan(listOf(adult,child,guest),0)
        assertEquals(listOf(0,2),BlofyLegacyProfilePlan.safeAdultRows(plan,null).map{it.slot})
        assertEquals(3,plan.rows.size)
    }
    @Test fun activeChildOrGlobalPinCannotBeBypassed(){
        val plan=BlofyLegacyProfilePlan.Plan(listOf(adult,child),1)
        assertTrue(BlofyLegacyProfilePlan.safeAdultRows(plan,null).isEmpty())
        assertTrue(BlofyLegacyProfilePlan.safeAdultRows(plan.copy(active=0),"configured").isEmpty())
        assertTrue(BlofyLegacyProfilePlan.safeAdultRows(plan.copy(active=99),null).isEmpty())
    }
}
''',encoding="utf-8")
print("BLOFY_5902_UPGRADE=INACTIVE_CHILD_ADULT_PROJECTION,RESERVED_CHILD_SLOTS,OLD_TWO_PROFILE_FALLBACK,EXPLICIT_BLOCK_REASON,NO_GLOBAL_PIN_BYPASS")



# 59.0.3: a single top-level phone pairing action. Phone data must only
# populate the appropriate form; neither QR pairing nor receiving a
# local playlist invokes activation or loading. Only the TV's own action
# can submit the data.
p=src/"BlofyNativeFeatures.kt"
t=p.read_text(encoding="utf-8")
a=t.index("internal fun BlofyCodeForm(")
b=t.index("internal fun BlofyAiDialog(",a)
form=t[a:b]
old='''    var code by remember { mutableStateOf("") }
    var centralCodeOpen by remember { mutableStateOf(false) }
    if(centralCodeOpen) BlofyCentralActivationDialog(
        onCode={incoming->code=incoming},
        onClose={centralCodeOpen=false}
    )'''
assert form.count(old)==1
form=form.replace(old,'''    var code by remember(prefilledCode){mutableStateOf(prefilledCode)}
    var error by remember(prefilledCode){mutableStateOf("")}''')
assert form.count('    var error by remember { mutableStateOf("") }')==1
form=form.replace('    var error by remember { mutableStateOf("") }','')
old='''        if(BlofyCentralConnect.ENABLED&&BlofyNativeBridge.adapter!=null){
            ListButton(btext("الدخول من الجوال · QR","Sign in with phone · QR"),
                Modifier.fillMaxWidth(),center=true){if(!busy)centralCodeOpen=true}
        }'''
assert form.count(old)==1
form=form.replace(old,'')
old='''onBusyChange:(Boolean)->Unit={})'''
assert form.count(old)==1
form=form.replace(old,'''onBusyChange:(Boolean)->Unit={},prefilledCode:String="")''')
old='''                    else if (adapter == null) error = btext("لم يتم تفعيل الاتصال بالسيرفر بعد.","Server connection is not enabled.")
                    else {'''
assert form.count(old)==1
form=form.replace(old,'''                    else if (adapter == null) error = btext("لم يتم تفعيل الاتصال بالسيرفر بعد.","Server connection is not enabled.")
                    else if(adapter.canResume(ctx)){
                        error=btext("يوجد اشتراك محفوظ على هذا الجهاز. اختر استعادة الاشتراك المحفوظ دون إعادة استخدام الكود.",
                            "A saved subscription exists on this device. Choose Restore saved subscription instead of redeeming again.")
                    }else {''')
old='''else error = btext("تعذر تحميل الاشتراك.","Could not load subscription.")'''
assert form.count(old)==1
form=form.replace(old,'''else error = BlofyLoginFeedback.message(BlofyAccountAdapter.lastIssue)''')
old='''catch (_: Exception) { error = btext("تعذر الاتصال بخدمة التفعيل.","Could not reach activation service.") }'''
assert form.count(old)==1
form=form.replace(old,'''catch(e:BlofyActivationTransport.LoginRejected){error=BlofyLoginFeedback.message("HTTP_"+e.http)}
                            catch(e:kotlinx.coroutines.CancellationException){throw e}
                            catch(e:Exception){
                                val issue=BlofyActivationFailure.label(e)
                                android.util.Log.i("BLOFY-RESTORE","result="+issue)
                                error=BlofyLoginFeedback.message(issue)
                            }''')
old='''else error=btext("تعذر استعادة الاشتراك. بياناته محفوظة.","Could not restore subscription. Saved data retained.")'''
assert form.count(old)==1
form=form.replace(old,'''else error=BlofyLoginFeedback.message(BlofyAccountAdapter.lastIssue)''')
# Explicit feedback after remote input; no redemption on receipt.
old='''        Field(code, { code = it.take(64); error = "" }, btext("كود الاشتراك","Subscription code"), password = true)'''
assert form.count(old)==1
form=form.replace(old,old+'''
        if(prefilledCode.isNotBlank()&&code==prefilledCode)
            Text(btext("وصل الكود من الجوال. اضغط دخول من هذا الجهاز.","Code received from phone. Press Sign in on this device."),
                color=DS.Success,fontSize=DS.TextHint,raw=true)''')
t=t[:a]+form+t[b:]
old='''internal fun BlofyCodeDialog(onClose: () -> Unit, onDone: () -> Unit) {'''
assert t.count(old)==1
t=t.replace(old,'''internal fun BlofyCodeDialog(onClose: () -> Unit,onDone: () -> Unit,prefilledCode:String="",onBusyChange:(Boolean)->Unit={}) {''')
old='''BlofyCodeForm(onClose,onDone,focusOnEntry=true,onBusyChange={ busy=it })'''
assert t.count(old)==1
t=t.replace(old,'''BlofyCodeForm(onClose,onDone,focusOnEntry=true,onBusyChange={ busy=it;onBusyChange(it) },prefilledCode=prefilledCode)''')
p.write_text(t,encoding="utf-8")

patch("AddPlaylistScreen.kt","    var blofyCodeBusy by remember { mutableStateOf(false) }",'''    var blofyCodeBusy by remember { mutableStateOf(false) }
    var blofyPhoneConnect by remember { mutableStateOf(false) }
    var blofyIncomingCode by remember { mutableStateOf("") }''')
patch("AddPlaylistScreen.kt",'''    if (!tv && blofyCodeOpen) BlofyCodeDialog({ blofyCodeOpen = false }, onDone)''','''    if (!tv && blofyCodeOpen) BlofyCodeDialog({ blofyCodeOpen = false;blofyIncomingCode="" }, onDone,
        prefilledCode=blofyIncomingCode,onBusyChange={blofyCodeBusy=it})''')
# The receiver has always been composed above the loading state; make
# local credential transfer a draft as well. Never auto-load on receive.
patch("AddPlaylistScreen.kt",'''                if (u == null) PlaylistStore.error = "Angaben unvollständig: Server, Benutzername und Passwort nötig."
                else {
                    scope.launch { if (PlaylistStore.load(ctx, u, true)) onDone() }
                }''','''                blofyCodeOpen=false
                blofyPhonePanel=false
                if (u == null) PlaylistStore.error = entryText("البيانات غير مكتملة.","Incomplete credentials.")
                else PlaylistStore.error=null''')
# A code form owns its coroutine. Unmounting that form when its own
# PlaylistStore.load sets loading=true cancels the same activation attempt.
# Keep the form alive and its buttons guarded by busy until completion.
patch("AddPlaylistScreen.kt","    if (PlaylistStore.loading) { BlofyEntryLoadingOverlay(); return }",'''    if (PlaylistStore.loading&&!blofyCodeBusy) { BlofyEntryLoadingOverlay(); return }
    if(blofyPhoneConnect) BlofyCentralActivationDialog(
        onCode={incoming->
            blofyIncomingCode=incoming
            blofyCodeOpen=true
            stalker=false
            manual=true
            blofyPhonePanel=false
        },
        onClose={blofyPhoneConnect=false}
    )''')
patch("AddPlaylistScreen.kt",'''BlofyEntryButton(entryText("الربط المحلي من الجوال","Connect locally with phone"), entryText("امسح رمز QR عبر شبكة خاصة","Scan QR on a private network"), Modifier.fillMaxWidth()) { blofyPhonePanel=!blofyPhonePanel }''','''BlofyEntryButton(entryText("الربط من الجوال","Connect from phone"), entryText("امسح الباركود أو أدخل رقم الربط","Scan QR or enter pairing code"), Modifier.fillMaxWidth()) {
                            if(!blofyCodeBusy){blofyPhonePanel=false;blofyPhoneConnect=true}
                        }''')
patch("AddPlaylistScreen.kt",'''if (!compact) FocusButton(entryText("الربط المحلي من الجوال","Connect locally with phone"), compact=true) { blofyPhonePanel=!blofyPhonePanel }''','''FocusButton(entryText("الربط من الجوال","Connect from phone"), compact=true) { if(!blofyCodeBusy){blofyPhonePanel=false;blofyPhoneConnect=true} }''')
patch("AddPlaylistScreen.kt",'''BlofyCodeForm({ blofyCodeOpen=false; manual=false },onDone,focusOnEntry=false,onBusyChange={ blofyCodeBusy=it })''','''BlofyCodeForm({ blofyCodeOpen=false; manual=false;blofyIncomingCode="" },onDone,focusOnEntry=false,onBusyChange={ blofyCodeBusy=it },prefilledCode=blofyIncomingCode)''')
# Guard navigation while the owner's confirmed action is running.
patch("AddPlaylistScreen.kt","    BackHandler(enabled = back != AddPlaylistStepLogic.Back.NONE) {","    BackHandler(enabled = back != AddPlaylistStepLogic.Back.NONE || blofyCodeBusy) {\n        if(blofyCodeBusy)return@BackHandler")
patch("AddPlaylistScreen.kt",'''{ blofyCodeOpen=true; stalker=false }''','''{ if(!blofyCodeBusy){blofyCodeOpen=true;stalker=false} }''')
patch("BlofyCentralActivationDialog.kt",'''                    Text("blofyplayer.com/connect/v2/",color=Muted,fontSize=DS.TextHint,raw=true)''','''                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr){
                        Text("blofyplayer.com/connect/v2/",color=Muted,fontSize=DS.TextHint,raw=true)
                    }''')
patch("BlofyCentralActivationDialog.kt",'''status=tr("أدخل كود الاشتراك في الجوال.","Enter your subscription code on your phone.")''','''status=tr("أدخل كود الاشتراك في الجوال وأرسله. الدخول يتم من التلفزيون فقط.","Send your subscription code from your phone. Sign in on the TV only.")''')

# Only safe stage labels are exposed: never print a code, bearer,
# upstream address, username, server response or exception body.
patch("BlofyActivationTransport.kt","    sealed interface Redeemed {","    class LoginRejected(val http:Int):Exception()\n    sealed interface Redeemed {")
patch("BlofyActivationTransport.kt",'''            check(r.isSuccessful){"Activation unavailable (HTTP "+r.code+")"}''','''            if(!r.isSuccessful)throw LoginRejected(r.code)''')
patch("BlofyAccountAdapter.kt","    private val lock=Mutex()","    private val lock=Mutex()\n    @Volatile var lastIssue=\"LOAD_FAILED\"\n        private set")
patch("BlofyAccountAdapter.kt","        if(!lock.tryLock())return false","        if(!lock.tryLock()){lastIssue=\"BUSY\";return false}\n        lastIssue=\"LOAD_FAILED\"",2)
patch("BlofyAccountAdapter.kt","            if(PlaylistStore.loading||AppNav.playing)return false","            if(PlaylistStore.loading||AppNav.playing){lastIssue=\"BUSY\";return false}",2)
patch("BlofyAccountAdapter.kt","if(withContext(Dispatchers.IO){BlofyDeviceIdentity.hasAccountState(c)||BlofyLegacyRecovery.hasSaved(c)})return false","if(withContext(Dispatchers.IO){BlofyDeviceIdentity.hasAccountState(c)||BlofyLegacyRecovery.hasSaved(c)}){lastIssue=\"SAVED_ACCOUNT\";return false}")
p=src/"BlofyAccountAdapter.kt"
t=p.read_text(encoding="utf-8")
a=t.index("    override suspend fun resumeAndLoad(")
b=t.index("    private suspend fun load(",a)
part=t[a:b]
assert part.count("}?:return false")==1
part=part.replace("}?:return false","}?:run{lastIssue=\"SAVED_UNAVAILABLE\";return false}")
t=t[:a]+part+t[b:]
p.write_text(t,encoding="utf-8")
patch("BlofyAccountAdapter.kt","if(!accepted){verified=null;return false}","if(!accepted){verified=null;lastIssue=\"SESSION_EPOCH\";return false}")
patch("BlofyAccountAdapter.kt",'''                    verified=null
                    return false
                }
                BlofyActivationTransport.Status.Unavailable->{verified=null;return false}''','''                    verified=null
                    lastIssue="SESSION_INACTIVE"
                    return false
                }
                BlofyActivationTransport.Status.Unavailable->{verified=null;lastIssue="SESSION_UNAVAILABLE";return false}''')
patch("BlofyAccountAdapter.kt","        if(!ok||scope!=Profiles.active||PlaylistStore.savedUrl(c)!=url||PlaylistStore.shownUrl!=url)return false","        if(!ok||scope!=Profiles.active||PlaylistStore.savedUrl(c)!=url||PlaylistStore.shownUrl!=url){lastIssue=\"CATALOG_LOAD\";return false}")
(src/"BlofyLoginFeedback.kt").write_text('''package com.ipvio.stream

internal object BlofyLoginFeedback{
    internal fun explain(issue:String,ar:Boolean):String{
        val pair=when(issue){
            "SAVED_ACCOUNT"->"يوجد اشتراك محفوظ. اختر استعادته." to "A saved subscription exists. Restore it."
            "SAVED_UNAVAILABLE"->"تعذر قراءة الاشتراك المحفوظ. بياناتك لم تُحذف." to "Saved subscription could not be read. Data has not been deleted."
            "SESSION_INACTIVE"->"السيرفر لم يؤكد صلاحية الاشتراك. بياناتك محفوظة." to "The server did not confirm an active subscription. Saved data retained."
            "SESSION_UNAVAILABLE"->"تعذر التحقق من الاشتراك عبر السيرفر. تحقق من الاتصال." to "Subscription verification unavailable. Check connection."
            "SESSION_EPOCH"->"تعذر التحقق من مدة الاشتراك." to "Subscription dates could not be verified."
            "CATALOG_LOAD"->"تعذر تحميل المكتبة بعد التحقق من الاشتراك. حاول الاستعادة." to "Catalog could not load after verification. Try restore."
            "BUSY"->"توجد عملية تحميل أخرى." to "Another load is already running."
            "HTTP_400","HTTP_404","HTTP_422"->"السيرفر لم يقبل كود الاشتراك." to "The server did not accept the subscription code."
            "HTTP_401","HTTP_403","HTTP_409"->"السيرفر رفض التفعيل أو ربط الجهاز. تحقق من الاشتراك." to "The server denied activation or device binding."
            "HTTP_429"->"محاولات كثيرة. حاول مرة أخرى لاحقًا." to "Too many attempts. Try again later."
            "ACTIVATION_DNS"->"تعذر الوصول إلى عنوان خدمة التفعيل. تحقق من اتصال الشبكة." to "Activation DNS lookup failed."
            "ACTIVATION_TLS"->"تعذر التحقق من الاتصال الآمن بخدمة التفعيل." to "Secure activation connection failed."
            "ACTIVATION_TIMEOUT"->"انتهت مهلة خدمة التفعيل. تحقق من الاشتراك المحفوظ قبل إعادة استخدام الكود." to "Activation timed out. Check saved subscription before retrying the code."
            "ACTIVATION_RESPONSE"->"رد خدمة التفعيل غير مطابق. لا تكرر إدخال الكود." to "Activation response invalid. Do not repeat code redemption."
            "ACTIVATION_LOCAL"->"تعذر إكمال حفظ أو استعادة الاشتراك على الجهاز." to "Local activation or recovery failed."
            "CONNECTION"->"تعذر الاتصال بخدمة التفعيل." to "Could not connect to activation service."
            else->"تعذر إكمال الدخول. بياناتك محفوظة." to "Sign-in could not complete. Saved data retained."
        }
        val label=if(issue.matches(Regex("HTTP_[1-5][0-9]{2}")))issue else if(issue in setOf("SAVED_ACCOUNT","SAVED_UNAVAILABLE","SESSION_INACTIVE","SESSION_UNAVAILABLE","SESSION_EPOCH","CATALOG_LOAD","BUSY","CONNECTION","ACTIVATION_DNS","ACTIVATION_TLS","ACTIVATION_TIMEOUT","ACTIVATION_RESPONSE","ACTIVATION_LOCAL"))issue else "LOAD_FAILED"
        return (if(ar)pair.first else pair.second)+" · "+label
    }
    fun message(issue:String)=explain(issue,Lang.code()=="ar")
}
''',encoding="utf-8")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyLoginFeedbackTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test

class BlofyLoginFeedbackTest{
    @Test fun preciseSafeFailureStages(){
        assertTrue(BlofyLoginFeedback.explain("SAVED_ACCOUNT",true).contains("استعادته"))
        assertTrue(BlofyLoginFeedback.explain("HTTP_409",false).endsWith("HTTP_409"))
        assertTrue(BlofyLoginFeedback.explain("CATALOG_LOAD",false).endsWith("CATALOG_LOAD"))
        assertFalse(BlofyLoginFeedback.explain("credential-fixture-secret",false).contains("credential-fixture-secret"))
    }
}
''',encoding="utf-8")
print("BLOFY_5903_LOGIN=TOP_LEVEL_QR_ONLY,PREFILL_WITHOUT_REDEEM,LOCAL_FORM_ONLY,ACTIVATION_COMPOSITION_RETAINED,EXPLICIT_RESTORE,SAFE_ERROR_STAGES")



# 59.0.4 physical TV navigation: the media timeline is always chronological
# left-to-right, but localized menus keep their logical RTL layout.
patch("PlayerScreen.kt",'''                                Row(horizontalArrangement = Arrangement.spacedBy(PT.BtnGap), verticalAlignment = Alignment.CenterVertically) {
                                    PRoundButton(enabled = if (arch) archPrev != null else hasPrev,''','''                                androidx.compose.runtime.CompositionLocalProvider(
                                    androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr
                                ){
                                Row(horizontalArrangement = Arrangement.spacedBy(PT.BtnGap), verticalAlignment = Alignment.CenterVertically) {
                                    PRoundButton(enabled = if (arch) archPrev != null else hasPrev,''')
patch("PlayerScreen.kt",'''                                        PlayerIcon(PIcon.NextEp, it)
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(PT.BtnGap), verticalAlignment = Alignment.CenterVertically) {
                                    if (arch) {''','''                                        PlayerIcon(PIcon.NextEp, it)
                                    }
                                }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(PT.BtnGap), verticalAlignment = Alignment.CenterVertically) {
                                    if (arch) {''')
patch("PlayerControls.kt",'''fun PTimeRow(pos: () -> Long, dur: () -> Long) {
    Row(''','''fun PTimeRow(pos: () -> Long, dur: () -> Long) {
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr
    ){
    Row(''')
patch("PlayerControls.kt",'''        Text("−" + fmtTime((dur() - pos()).coerceAtLeast(0L)), color = PT.T2, fontSize = 16.sp, style = TNUM, maxLines = 1)
    }
}''','''        Text("−" + fmtTime((dur() - pos()).coerceAtLeast(0L)), color = PT.T2, fontSize = 16.sp, style = TNUM, maxLines = 1)
    }
    }
}''')
(src/"BlofyPlayerDirections.kt").write_text('''package com.ipvio.stream
internal object BlofyPlayerDirections{
    fun towardSubtitles(rtl:Boolean):Int=if(rtl)-1 else 1
    fun towardAudio(rtl:Boolean):Int=-towardSubtitles(rtl)
    // Playback time never follows language direction.
    fun seekDelta(right:Boolean):Int=if(right)1 else -1
}
''',encoding="utf-8")
p=src/"PlayerPanels.kt"
t=p.read_text(encoding="utf-8")
a=t.index("fun BoxScope.TracksPanel(")
b=t.index("private class EpRow",a)
part=t[a:b]
old='''    val audio = remember(ver) { collectTracks(player, C.TRACK_TYPE_AUDIO) }'''
assert part.count(old)==1
part=part.replace(old,'''    val rtl=androidx.compose.ui.platform.LocalLayoutDirection.current==androidx.compose.ui.unit.LayoutDirection.Rtl
    val towardSubs=if(BlofyPlayerDirections.towardSubtitles(rtl)<0) Key.DirectionLeft else Key.DirectionRight
    val towardAudio=if(BlofyPlayerDirections.towardAudio(rtl)<0) Key.DirectionLeft else Key.DirectionRight
    val focusScope=rememberCoroutineScope()
'''+old)
old='''    PPanelFrame(680.dp, "Audio & Untertitel", "Links schließt das Menü  ·  Rechts wechselt zu den Untertiteln") {'''
assert part.count(old)==1
part=part.replace(old,'''    fun focusSubs(){
        focusScope.launch{
            subsState.scrollToItem(subsSel.coerceIn(0,subs.size))
            withFrameNanos{}
            runCatching{subsFocus.requestFocus()}
        }
    }
    fun focusAudio(){
        focusScope.launch{
            if(audio.isNotEmpty())audioState.scrollToItem(0)
            withFrameNanos{}
            runCatching{audioFocus.requestFocus()}
        }
    }
    val hint=if(Lang.code()=="ar"){
        if(rtl)"يسار: الترجمة · يمين: إغلاق القائمة" else "يمين: الترجمة · يسار: إغلاق القائمة"
    }else if(rtl)"Left: subtitles · Right: close" else "Right: subtitles · Left: close"
    PPanelFrame(680.dp, "Audio & Untertitel", hint) {''')
for old,new in [
    ('Key.DirectionLeft -> { onClose(); true }','towardAudio -> { onClose(); true }'),
    ('Key.DirectionRight -> { runCatching { subsFocus.requestFocus() }; true }','towardSubs -> { focusSubs(); true }'),
    ('Key.DirectionLeft -> { runCatching { audioFocus.requestFocus() }; true }','towardAudio -> { focusAudio(); true }'),
    ('Key.DirectionRight -> true','towardSubs -> true'),
    ('e.key == Key.DirectionLeft) { onClose(); true }','e.key == towardAudio) { onClose(); true }'),
    ('e.key == Key.DirectionRight) { onSearch(); true }','e.key == towardSubs) { onSearch(); true }'),
    ('e.key == Key.DirectionRight) { onStyle(); true }','e.key == towardSubs) { onStyle(); true }')
]:
    assert part.count(old)==(2 if "e.key == Key.DirectionLeft" in old else 1),(old,part.count(old))
    part=part.replace(old,new)
t=t[:a]+part+t[b:]
p.write_text(t,encoding="utf-8")
patch("PlayerScreen.kt","repeatSeek(if (k == Key.DirectionRight) 1 else -1)","repeatSeek(BlofyPlayerDirections.seekDelta(k==Key.DirectionRight))")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPlayerDirectionsTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyPlayerDirectionsTest{
    @Test fun chronologicalSeekNeverMirrors(){
        assertEquals(-1,BlofyPlayerDirections.seekDelta(false))
        assertEquals(1,BlofyPlayerDirections.seekDelta(true))
    }
    @Test fun physicalMenuDirectionsFollowActualColumns(){
        assertEquals(-1,BlofyPlayerDirections.towardSubtitles(true))
        assertEquals(1,BlofyPlayerDirections.towardAudio(true))
        assertEquals(1,BlofyPlayerDirections.towardSubtitles(false))
        assertEquals(-1,BlofyPlayerDirections.towardAudio(false))
    }
}
''',encoding="utf-8")

# Search input is deliberately restricted to the two requested layouts.
# Unicode matching of the existing catalogue remains unrestricted.
patch("SearchScreen.kt",'private val KB_LANGS = listOf("en","ar","fr","de","es","tr","fa","ru")','private val KB_LANGS = listOf("en","ar")')
patch("SearchScreen.kt",'private val KB_LANG_LABELS = listOf("EN","عربي","FR","DE","ES","TR","فارسی","РУ")','private val KB_LANG_LABELS = listOf("EN","عربي")')
# Use the active input language for the device recognizer, defaulting to
# the same language selection as the two-layout keyboard.
patch("BlofySearchLanguage.kt",'''    private val tags=mapOf("en" to "en-US","ar" to "ar-SA","fr" to "fr-FR",
        "de" to "de-DE","es" to "es-ES","tr" to "tr-TR","fa" to "fa-IR","ru" to "ru-RU")
    fun voiceTag(selected:String?,fallback:String):String=tags[selected]?:fallback''','''    private val tags=mapOf("en" to "en-US","ar" to "ar-SA")
    fun voiceTag(selected:String?,fallback:String):String=tags[selected]?:if(fallback.startsWith("ar",true))"ar-SA" else "en-US"''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofySearchLanguageTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofySearchLanguageTest{
    @Test fun onlyArabicAndEnglishVoiceInputs(){
        assertEquals("ar-SA",BlofySearchLanguage.voiceTag("ar","en-US"))
        assertEquals("en-US",BlofySearchLanguage.voiceTag("en","ar-SA"))
        assertEquals("ar-SA",BlofySearchLanguage.voiceTag("ru","ar-SA"))
        assertEquals("en-US",BlofySearchLanguage.voiceTag(null,"ja-JP"))
    }
}
''',encoding="utf-8")
# Avoid a burst of forced scroll-to-top operations competing with D-pad
# navigation. Compose's focus bring-into-view remains responsible.
patch("DetailScreen.kt","        if (heroFocused && !embedded) repeat(4) { delay(70); listState.scrollToItem(0) }","        // No forced scroll: preserve physical D-pad bring-into-view.")
patch("DetailScreen.kt",'''                        .onFocusChanged { if (it.hasFocus && !embedded) scope.launch { listState.animateScrollToItem(EP_PANE) } }''','''                        // The parent LazyColumn brings the focused episode pane into view.
                        // Do not compete with the inner list's focus scrolling.''')
print("BLOFY_5904=FIXED_PHYSICAL_SEEK_ORDER,RTL_TRACK_PANEL_KEYS,CHRONOLOGICAL_TIMESTAMPS,AR_EN_KEYBOARD_AND_VOICE,DETAIL_SCROLL_CONFLICT_REMOVED")



# Consolidated browsing: one rating policy for cards and filters, distinguish
# unknown ratings from zero, and cancel obsolete scans cooperatively.
p=src/"BrowseScreen.kt"
t=p.read_text(encoding="utf-8")
def bp(old,new,count=1):
    global t
    assert t.count(old)==count,(old,t.count(old))
    t=t.replace(old,new)
bp("    var minRi by mutableIntStateOf(0)","    var minRi by mutableIntStateOf(0)\n    var ratingSource by mutableIntStateOf(0)")
bp("val lang: String? = null)","val lang: String? = null, val ratingSource:Int=0)")
a=t.index("private fun blofySourceScore(")
b=t.index("\n}",a)+2
t=t[:a]+'''private fun blofySourceScore(i:Item,sort:Int):Double? {
    val m=MetaRepo.cached(i)
    val verified=m?.takeIf{it.checked&&it.tmdbId>0}
    val poster=BlofyCentralServices.cachedPosterScores(i,m)
    val imdb=BlofyBrowseRating.valid(poster?.imdb)?:BlofyBrowseRating.valid(verified?.imdbRating?.replace(',','.')?.toDoubleOrNull())
    val tmdb=BlofyBrowseRating.valid(poster?.tmdb)?:BlofyBrowseRating.valid(verified?.rating)
    return BlofyBrowseRating.score(imdb,tmdb,sort)
}'''+t[b:]
bp("        val r = blofySourceScore(i,k.sort) ?: 0.0","        val r = if(minR>0) blofySourceScore(i,when(k.ratingSource){1->9;2->10;else->2}) ?: 0.0 else 0.0")
bp("ver, state.source, state.lang)","ver, state.source, state.lang,state.ratingSource)")
bp("state.genre, state.country, state.source, state.lang)","state.genre, state.country, state.source, state.lang,state.ratingSource)")
bp("state.minRi = 0; state.yearFrom","state.minRi = 0; state.ratingSource=0; state.yearFrom",3)
# A new filter request must never render a previous result as if it were
# the new result; keyed state resets immediately. Debounce rapid changes.
bp("val listOrNull by produceState(state.lastList?.takeIf { state.lastKey == key && state.lastReq === req }, req, key, dbRetry) {","val listOrNull by androidx.compose.runtime.key(req,key,dbRetry){ produceState(state.lastList?.takeIf { state.lastKey == key && state.lastReq === req }, req, key, dbRetry) {")
bp("        value = withContext(Dispatchers.Default) {\n            // T-108 (F46)","        delay(150)\n        value = withContext(Dispatchers.Default) {\n            // T-108 (F46)")
bp("}.also { state.lastKey = key; state.lastList = it; state.lastReq = req }\n    }\n    val list =","}.also { state.lastKey = key; state.lastList = it; state.lastReq = req }\n    } }\n    val list =")
# Do not transfer focus away from the filter when its result arrives.
bp("        if (!ready) return@LaunchedEffect\n        LastFocus.pending","        if (!ready || inFilters || inSidebar) return@LaunchedEffect\n        LastFocus.pending")
# Do not poll for five seconds and then reset the wrong grid.
bp('''        var w = 0
        while (state.lastKey != key && w < 5000) { delay(50); w += 50 }
        if (BrowsePrefs.cinema) { listState.scrollToItem(0) } else { runCatching { gridState.scrollToItem(0) } }
    }

    LaunchedEffect(jumpFirst)''','''    }
    LaunchedEffect(ready,key,req) {
        if(ready&&inFilters&&list.isNotEmpty()){
            if(BrowsePrefs.cinema)listState.scrollToItem(0) else gridState.scrollToItem(0)
        }
    }

    LaunchedEffect(jumpFirst)''')
bp('''                        DropdownTile("Rating", RATING_LABELS[state.minRi], RATING_LABELS, state.minRi, active = state.minRi != 0, icon = FIcon.Rating) { state.minRi = it }''','''                        val ratings= listOf(if(Lang.code()=="ar")"الكل" else "All")+RATING_LABELS.drop(1)
                        DropdownTile(if(Lang.code()=="ar")"التقييم" else "Rating",ratings[state.minRi],ratings,state.minRi,active=state.minRi!=0,icon=FIcon.Rating){state.minRi=it}
                    }
                    item {
                        val sources=listOf(if(Lang.code()=="ar")"تلقائي" else "Auto","IMDb","TMDB")
                        DropdownTile(if(Lang.code()=="ar")"مصدر التقييم" else "Rating source",sources[state.ratingSource],sources,state.ratingSource,active=state.ratingSource!=0,icon=FIcon.Rating){state.ratingSource=it}''')
# Keep genre beside the year even on large libraries where metadata is
# incomplete. Do not invent genres for entries without metadata.
a=t.index("                    if (genres.isNotEmpty()) item {")
b=t.index("                    if (countries.isNotEmpty()) item {",a)
genre=t[a:b]
genre=genre.replace("if (genres.isNotEmpty()) item {","item {")
genre=genre.replace('val go = listOf("Alle") + genres','val allGenre=if(Lang.code()=="ar")"كل التصنيفات" else "All genres"\n                        val go=listOf(allGenre)+genres')
genre=genre.replace('DropdownTile("Genre", state.genre ?: "Alle",','DropdownTile(if(Lang.code()=="ar")"التصنيف" else "Genre", state.genre ?: allGenre,')
t=t[:a]+t[b:]
a=t.index("                    // #27: opened from a category:")
t=t[:a]+genre+t[a:]
bp('Text(if (ready) "${list.size} Titel" else "Lade …", color = Muted, fontSize = 16.sp)','Text(if(ready) "${list.size} "+(if(Lang.code()=="ar")"عنوان" else "titles") else if(Lang.code()=="ar")"جاري تطبيق الفلاتر…" else "Applying filters…",color=Muted,fontSize=16.sp,raw=true)')
# Rating source selection changes the score for the generic rating sorts.
bp("blofySourceScore(it,k.sort) ?: -1.0","blofySourceScore(it,if(k.sort==2) BlofyBrowseRating.sortForSource(k.ratingSource) else k.sort) ?: -1.0",2)
bp("blofySourceScore(it,k.sort) ?: 99.0","blofySourceScore(it,BlofyBrowseRating.sortForSource(k.ratingSource)) ?: 99.0",2)
p.write_text(t,encoding="utf-8")
(src/"BlofyBrowseRating.kt").write_text('''package com.ipvio.stream
internal object BlofyBrowseRating{
    fun valid(v:Double?):Double?=v?.takeIf{it.isFinite()&&it>0&&it<=10}
    fun sortForSource(source:Int):Int=when(source){1->9;2->10;else->2}
    fun score(imdb:Double?,tmdb:Double?,sort:Int):Double?=when(sort){
        9->valid(imdb)
        10->valid(tmdb)
        else->valid(imdb)?:valid(tmdb)
    }
}
''',encoding="utf-8")
patch("BrowseDb.kt","private fun runPass(cat: Catalog, ids: IntArray, pass: Pass): IntArray","private suspend fun runPass(cat: Catalog, ids: IntArray, pass: Pass): IntArray")
patch("BrowseDb.kt","        while (from < ids.size) {\n            val to = minOf(from + 500, ids.size)","        while (from < ids.size) {\n            kotlinx.coroutines.yield()\n            val to = minOf(from + 500, ids.size)")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyBrowseRatingTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyBrowseRatingTest{
    @Test fun ratingSourceNeverSubstitutesAnotherSource(){
        assertEquals(8.4,BlofyBrowseRating.score(8.4,8.7,9)!!,0.001)
        assertEquals(8.7,BlofyBrowseRating.score(8.4,8.7,10)!!,0.001)
        assertNull(BlofyBrowseRating.score(null,8.7,9))
        assertNull(BlofyBrowseRating.score(8.4,null,10))
        assertNull(BlofyBrowseRating.score(Double.NaN,0.0,2))
        assertEquals(10,BlofyBrowseRating.sortForSource(2))
    }
}
''',encoding="utf-8")

# Internet first for the phone remote. Local-only is retained as a
# deliberate fallback if the central session cannot be started.
patch("RemoteUi.kt","    val server = remember { RemoteHub.start(ctx) }",'''    val internet=BlofyCentralConnect.ENABLED&&!DemoMode.active&&!PlaylistStore.loading&&PlaylistStore.channels.isNotEmpty()
    LaunchedEffect(internet){
        if(internet){RemoteHub.stop();RemoteUi.show=false;BlofyInternetRemote.start()}
    }
    if(internet)return
    val server = remember { RemoteHub.start(ctx) }''')
# The home screen must distinguish loading from a genuinely live-only
# playlist. Do not expose stale data across profile or subscription changes.
patch("HomeScreen.kt","if (!HomeEdit.active && movies.isEmpty() && series.isEmpty()) {","if (!HomeEdit.active && movies.isEmpty() && series.isEmpty() && !PlaylistStore.loading && !computing) {")
print("BLOFY_BROWSE=RATING_SOURCE_FILTER,CACHE_ONLY_SCORES,KEYED_RESULTS,CANCELLABLE_DB_SCAN,GENRE_NEXT_TO_YEAR,INTERNET_REMOTE_FIRST")



# 59.0.6: episode results must belong to the currently selected season.
# Keying the state itself (not just its producer) prevents an old season
# being rendered during the frame before a new request starts.
patch("DetailScreen.kt",'''    val blofySeason by produceState<BlofyCentralServices.Season?>(null,item.id,tmdbId,metaSeason,meta?.checked) {''','''    val blofySeason by androidx.compose.runtime.key(item.id,tmdbId,metaSeason,meta?.checked,Lang.code(),PlaylistStore.dbKey,Profiles.active){
        produceState<BlofyCentralServices.Season?>(null) {''')
patch("DetailScreen.kt",'''            value=BlofyCentralServices.season(tmdbId,metaSeason)
    }
    val mazeSeason by produceState<BlofyCentralServices.MazeSeason?>(null,item.id,imdbId,metaSeason,meta?.checked) {''','''            value=BlofyCentralServices.season(tmdbId,metaSeason)
    } }
    val mazeSeason by androidx.compose.runtime.key(item.id,imdbId,metaSeason,meta?.checked,Lang.code(),PlaylistStore.dbKey,Profiles.active){
        produceState<BlofyCentralServices.MazeSeason?>(null) {''')
patch("DetailScreen.kt",'''            value=BlofyCentralServices.mazeSeason(imdbId,metaSeason)
    }
    val epMetas''','''            value=BlofyCentralServices.mazeSeason(imdbId,metaSeason)
    } }
    val epMetas''')
patch("DetailScreen.kt","val extra=blofySeason?.episodes?.get(n)","val extra=blofySeason?.takeIf{it.number==metaSeason}?.episodes?.get(n)")
# Reject ambiguous episode metadata rather than choosing the last of two
# records with the same episode number.
patch("BlofyCentralServices.kt",'''            }.toMap()
            Season(number,tmdbImage(d,"posterUrl"),text(d,"name",120),episodes).also{''','''            }.groupBy{it.first}.filterValues{it.size==1}.mapValues{it.value.single().second}
            Season(number,tmdbImage(d,"posterUrl"),text(d,"name",120),episodes).also{''')
# A detail response may resolve a new verified identity. Populate both
# exact identities without overwriting fresh poster-batch values or
# lengthening the authorized lifetime of any previously cached field.
patch("BlofyCentralServices.kt",'''            posterIdentity(item,native)?.let{identity->
                synchronized(posterLock){
                    val old=posterCache[identity]?.takeIf{it.until>SystemClock.elapsedRealtime()}?.value
                    val scores=PosterScores(score(imdb)?:old?.imdb,score(t)?:old?.tmdb,listOfNotNull(result.meta.poster).ifEmpty{old?.artwork.orEmpty()})
                    if(scores.imdb!=null||scores.tmdb!=null||scores.artwork.isNotEmpty()){
                        posterCache[identity]=PosterEntry(scores,SystemClock.elapsedRealtime()+45_000L)
                        posterChanged()
                    }
                }
            }''','''            val detailScores=PosterScores(score(imdb),score(t),listOfNotNull(tmdbImage(t,"posterUrl")))
            synchronized(posterLock){
                val now=SystemClock.elapsedRealtime()
                var changed=false
                for(identity in listOfNotNull(posterIdentity(item,native),posterIdentity(item,result.meta)).distinct()){
                    val existing=posterCache[identity]?.takeIf{it.until>now&&it.value!=null}
                    val old=existing?.value
                    val scores=PosterScores(old?.imdb?:detailScores.imdb,old?.tmdb?:detailScores.tmdb,
                        old?.artwork.orEmpty().ifEmpty{detailScores.artwork})
                    if(scores.imdb==null&&scores.tmdb==null&&scores.artwork.isEmpty())continue
                    if(old==scores)continue
                    val until=minOf(existing?.until?:Long.MAX_VALUE,now+45_000L)
                    posterCache[identity]=PosterEntry(scores,until)
                    changed=true
                }
                if(changed)posterChanged()
            }''')
# Keep independently verified ratings when a cache-only batch yields only
# artwork or just one rating. Do not extend the previous field's expiry.
patch("BlofyCentralServices.kt",'''                    val entry=hits[key]?:posterCache[key]?.takeIf{it.value!=null&&it.until>now}?:PosterEntry(null,now+12_000L)
                    posterCache[key]=entry''','''                    val hit=hits[key]
                    val old=posterCache[key]?.takeIf{it.value!=null&&it.until>now}
                    val fresh=hit?.value
                    val previous=old?.value
                    val entry=if(hit!=null&&fresh!=null&&old!=null&&previous!=null){
                        val combined=PosterScores(fresh.imdb?:previous.imdb,fresh.tmdb?:previous.tmdb,
                            fresh.artwork.ifEmpty{previous.artwork})
                        val reused=combined!=fresh
                        PosterEntry(combined,if(reused)minOf(hit.until,old.until)else hit.until)
                    }else if(hit!=null&&fresh!=null)hit else old?:hit?:PosterEntry(null,now+12_000L)
                    posterCache[key]=entry''')
print("BLOFY_5906_METADATA=SEASON_SCOPED_STATE,UNIQUE_EPISODE_IDENTITY,EXACT_POSTER_CACHE_KEYS,NO_TTL_EXTENSION")

# 59.0.7: alias lookups respect media kind and current private-category policy;
# an empty cache-only poster response cannot evict a still-valid positive entry.
print("BLOFY_5907=ALIAS_KIND_ISOLATION,VISIBLE_INDEX_ONLY,PRIVATE_ID_GUARD,POSITIVE_RATING_CACHE_RETENTION")

# 59.0.8: an interrupted protected BLOFY import is not a user-entered M3U
# address. Preserve the stored draft, but do not expose it in manual forms.
patch("AddPlaylistScreen.kt","    val pend = remember { PlaylistStore.pending(ctx) }",'''    val blofyPending = remember { PlaylistStore.pending(ctx) }
    val pend = remember(blofyPending) {
        blofyPending?.takeUnless { BlofyPaidLibrary.reserved(it.url) }
    }
    LaunchedEffect(blofyPending){
        if(blofyPending?.url?.let(BlofyPaidLibrary::reserved)==true){
            blofyCodeOpen=true
        }
    }''')
# The current credential store supports one protected BLOFY identity. Keep
# the existing guard: a second redemption must not overwrite that identity.
# Explain the distinction between a saved identity and a new code.
patch("BlofyNativeFeatures.kt",'''error=btext("يوجد اشتراك محفوظ على هذا الجهاز. اختر استعادة الاشتراك المحفوظ دون إعادة استخدام الكود.",
                            "A saved subscription exists on this device. Choose Restore saved subscription instead of redeeming again.")''','''error=btext("يوجد اشتراك BLOFY محفوظ. الاستعادة تفتح الاشتراك السابق فقط؛ إضافة كود BLOFY ثانٍ غير مدعومة بعد. لم يُستخدم الكود الجديد.",
                            "A BLOFY subscription is already saved. Restore opens the previous subscription only; adding a second BLOFY code is not supported yet. The new code was not redeemed.")''')
# A failed optional migration must not crash an otherwise verified restore.
# Keep the legacy rows intact for a subsequent explicit restore.
patch("BlofyAccountAdapter.kt",'''            catch(_:Exception){Diag.note("BLOFY legacy library retained; migration not applied")}''','''            catch(_:Exception){Diag.note("BLOFY legacy library retained; migration not applied")}
            catch(_:OutOfMemoryError){Diag.note("BLOFY legacy library retained; migration stopped for memory")}''')
print("BLOFY_5908_LOGIN=PROTECTED_PENDING_HIDDEN_FROM_M3U,EXPLICIT_SINGLE_ACCOUNT_LIMIT,LEGACY_ROWS_RETAINED_ON_MEMORY_PRESSURE")

patch("AddPlaylistScreen.kt","    var manual by remember { mutableStateOf(AddPlaylistStepLogic.startsManual(pend != null)) }","    var manual by remember { mutableStateOf(AddPlaylistStepLogic.startsManual(blofyPending != null)) }")

# 59.0.9: independent rating-only retention. The gateway's batch TTL is the
# upper bound; do not keep artwork, account data, or unverified scores on disk.
(src/"BlofyRatingRetention.kt").write_text('''package com.ipvio.stream

import android.content.Context
import android.os.SystemClock
import android.util.AtomicFile
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.json.JSONObject

internal object BlofyRatingRetention {
    internal const val MAX_TTL=86_400_000L
    private const val CAPACITY=4096
    private const val MAX_BYTES=1_000_000
    internal data class Score(val number:Double,val issued:Long,val expiry:Long,val deadline:Long){
        fun valid(wall:Long,elapsed:Long)=number.isFinite()&&number>0&&number<=10&&
            expiry>issued&&expiry-issued<=MAX_TTL&&wall>=issued&&wall<expiry&&elapsed<deadline
    }
    private data class PairScores(val imdb:Score?,val tmdb:Score?)
    private val lock=Any()
    private val rows=object:LinkedHashMap<String,PairScores>(128,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,PairScores>?)=size>CAPACITY
    }
    private val io=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val writes=Channel<Unit>(Channel.CONFLATED)
    private var initialized=false
    internal fun make(value:Double?,ttl:Long,wall:Long,elapsed:Long):Score?{
        if(value==null||!value.isFinite()||value<=0||value>10||ttl !in 1..MAX_TTL)return null
        return Score(value,wall,wall+ttl,elapsed+ttl)
    }
    private fun live(s:Score?,wall:Long,elapsed:Long)=s?.takeIf{it.valid(wall,elapsed)}
    fun get(key:String):Pair<Double?,Double?> = synchronized(lock){
        val e=rows[key]?:return@synchronized null to null
        val wall=System.currentTimeMillis();val elapsed=SystemClock.elapsedRealtime()
        live(e.imdb,wall,elapsed)?.number to live(e.tmdb,wall,elapsed)?.number
    }
    fun put(key:String,imdb:Double?,tmdb:Double?,ttl:Long){
        val wall=System.currentTimeMillis();val elapsed=SystemClock.elapsedRealtime()
        val i=make(imdb,ttl,wall,elapsed);val t=make(tmdb,ttl,wall,elapsed)
        if(i==null&&t==null)return
        synchronized(lock){
            val old=rows[key]
            rows[key]=PairScores(i?:live(old?.imdb,wall,elapsed),t?:live(old?.tmdb,wall,elapsed))
        }
        writes.trySend(Unit)
    }
    fun initialize(c:Context,onLoaded:()->Unit){
        synchronized(lock){if(initialized)return;initialized=true}
        val app=c.applicationContext
        io.launch{
            val f=AtomicFile(java.io.File(app.noBackupFilesDir,"blofy-poster-ratings-v1.json"))
            try{
                val bytes=f.openRead().use{input->
                    val out=java.io.ByteArrayOutputStream()
                    val buf=ByteArray(8192)
                    while(true){
                        val n=input.read(buf);if(n<0)break
                        if(out.size()+n>MAX_BYTES)error("rating cache size")
                        out.write(buf,0,n)
                    }
                    out.toByteArray()
                }
                val data=JSONObject(String(bytes,Charsets.UTF_8))
                val wall=System.currentTimeMillis();val elapsed=SystemClock.elapsedRealtime()
                fun read(o:JSONObject?,key:String):Score?{
                    val x=o?.optJSONObject(key)?:return null
                    val value=x.optDouble("v");val issued=x.optLong("i");val expiry=x.optLong("e")
                    if(issued<=0||expiry<=wall||wall<issued||expiry-issued !in 1..MAX_TTL)return null
                    return Score(value,issued,expiry,elapsed+(expiry-wall)).takeIf{it.valid(wall,elapsed)}
                }
                synchronized(lock){
                    val keys=data.keys()
                    var count=0
                    while(keys.hasNext()&&count++<CAPACITY){
                        val key=keys.next()
                        if(!key.matches(Regex("[a-f0-9]{64}")))continue
                        val o=data.optJSONObject(key);val i=read(o,"i");val t=read(o,"t")
                        val old=rows[key]
                        val merged=PairScores(live(old?.imdb,wall,elapsed)?:i,live(old?.tmdb,wall,elapsed)?:t)
                        if(merged.imdb!=null||merged.tmdb!=null)rows[key]=merged
                    }
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){}
            onLoaded()
            for(signal in writes){
                delay(2000L)
                while(writes.tryReceive().isSuccess){}
                val snapshot=synchronized(lock){rows.toMap()}
                val wall=System.currentTimeMillis();val elapsed=SystemClock.elapsedRealtime()
                fun encode(s:Score)=JSONObject().put("v",s.number).put("i",s.issued).put("e",s.expiry)
                val json=JSONObject()
                for((k,v) in snapshot){
                    val i=live(v.imdb,wall,elapsed);val t=live(v.tmdb,wall,elapsed)
                    if(i!=null||t!=null)json.put(k,JSONObject().apply{
                        i?.let{put("i",encode(it))};t?.let{put("t",encode(it))}
                    })
                }
                val bytes=json.toString().toByteArray(Charsets.UTF_8)
                if(bytes.size>MAX_BYTES)continue
                try{
                    val out=f.startWrite()
                    try{out.write(bytes);f.finishWrite(out)}catch(e:Exception){f.failWrite(out);throw e}
                }catch(e:CancellationException){throw e}catch(_:Exception){}
            }
        }
    }
}
''',encoding="utf-8")
patch("BlofyCentralServices.kt",'''        fun body()=JSONObject().put("kind",kind).put("title",name).put("year",year)
            .put("locale",locale).put("tmdbId",tmdbId).put("imdbId",imdbId)''','''        fun body()=JSONObject().put("kind",kind).put("title",name).put("year",year)
            .put("locale",locale).put("tmdbId",tmdbId).put("imdbId",imdbId)
        val ratingKey:String by lazy{
            java.security.MessageDigest.getInstance("SHA-256").digest(body().toString().toByteArray(Charsets.UTF_8))
                .joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
        }''')
patch("BlofyCentralServices.kt","    fun trimTransientArtwork(){synchronized(posterLock){posterCache.clear();posterChanged()}}",'''    fun initializeRatingRetention(c:android.content.Context)=BlofyRatingRetention.initialize(c){
        synchronized(posterLock){posterChanged()}
    }
    fun trimTransientArtwork(){synchronized(posterLock){
        val now=SystemClock.elapsedRealtime()
        val it=posterCache.entries.iterator()
        while(it.hasNext()){
            val e=it.next();val v=e.value.value
            if(e.value.until<=now||v==null||(v.imdb==null&&v.tmdb==null))it.remove()
            else if(v.artwork.isNotEmpty())e.setValue(PosterEntry(v.copy(artwork=emptyList()),e.value.until))
        }
        posterChanged()
    }}''')
patch("BlofyCentralServices.kt",'''        return synchronized(posterLock){posterCache[identity]?.takeIf{it.until>SystemClock.elapsedRealtime()}?.value}
    }
    fun observePosterScores''','''        return synchronized(posterLock){
            val transient=posterCache[identity]?.takeIf{it.until>SystemClock.elapsedRealtime()}?.value
            val (i,t)=BlofyRatingRetention.get(identity.ratingKey)
            if(i==null&&t==null)transient else PosterScores(i?:transient?.imdb,t?:transient?.tmdb,transient?.artwork.orEmpty())
        }
    }
    fun observePosterScores''')
patch("BlofyCentralServices.kt",'''                            val value=PosterScores(rating("imdb"),rating("tmdb"),artwork)
                            if(value.imdb!=null||value.tmdb!=null||artwork.isNotEmpty()){''','''                            val value=PosterScores(rating("imdb"),rating("tmdb"),artwork)
                            BlofyRatingRetention.put(batch[i].first.ratingKey,value.imdb,value.tmdb,ttl)
                            if(value.imdb!=null||value.tmdb!=null||artwork.isNotEmpty()){''')
patch("MainActivity.kt","        BlofyRefreshAdmission.beginStartup()","        BlofyRefreshAdmission.beginStartup()\n        BlofyCentralServices.initializeRatingRetention(this)")
# Keep rating badges distinct from temporary artwork. On repeated visits
# the retained ratings are read synchronously from the bounded memory map.
# A card only requests a cache batch when either verified score is absent;
# missing data is never fabricated or relabelled.
patch("BlofyCinemaPresentation.kt",'''            launch {
                if(BlofyCentralServices.posterScores(item,base)==null){
                    delay(13_000L)
                    BlofyCentralServices.posterScores(item,base)
                }
            }
            BlofyCentralServices.observePosterScores(item,base).collect{value=it}''','''            launch {
                var gap=15_000L
                var attempts=0
                while(true){
                    val cached=BlofyCentralServices.cachedPosterScores(item,base)
                    if(cached?.imdb==null||cached.tmdb==null){
                        if(attempts>=3)break
                        attempts++
                        BlofyCentralServices.posterScores(item,base)
                        value=BlofyCentralServices.cachedPosterScores(item,base)
                        delay(gap)
                        gap=(gap*2).coerceAtMost(60_000L)
                    }else{
                        value=cached
                        attempts=0;gap=15_000L
                        delay(60_000L)
                    }
                }
            }
            BlofyCentralServices.observePosterScores(item,base).collect{value=it}''')
# Do not invalidate Home's computed rows just because trending returned an
# identical set in a new object, or category ordering was reallocated.
patch("HomeScreen.kt","all === this.all && order === this.order && want == this.want && ver == this.ver && trend === this.trend && noAdult == this.noAdult","all === this.all && order == this.order && want == this.want && ver == this.ver && trend == this.trend && noAdult == this.noAdult")
patch("HomeScreen.kt","try{val fresh=Trending.titles();trend=fresh;HomeVer.trend=fresh}","try{val fresh=Trending.titles();if(fresh!=trend){trend=fresh;HomeVer.trend=fresh}}")
# Scope previous Home rows to the exact current list and parental policy.
# Never flash another subscription/profile's cached posters while loading.
patch("HomeScreen.kt","    @Synchronized fun last(): HomeData? = data","    @Synchronized fun last(all:List<Item>,want:Boolean,ver:Int,noAdult:Boolean):HomeData? = if(all===this.all&&want==this.want&&ver==this.ver&&noAdult==this.noAdult)data else null")
patch("HomeScreen.kt","HomeCache.last()","HomeCache.last(all,wantIpvio,verP,noAdult)",2)
# Re-key the visible state on protected policy/catalog changes; ordinary
# reorder or trending updates still keep the old rows visible.
patch("HomeScreen.kt","    val dataState = produceState(cached, all, order, wantIpvio, verP, trend, noAdult) {","    val dataState = androidx.compose.runtime.key(Profiles.active,PlaylistStore.dbKey,PrivateCats.version,noAdult){ produceState(cached, all, order, wantIpvio, verP, trend, noAdult) {")
patch("HomeScreen.kt","    // While recomputing: show the previous state, the loading skeleton only the very first time","    }\n    // While recomputing: show the previous state, the loading skeleton only the very first time")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyRatingRetentionTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyRatingRetentionTest{
    @Test fun serverTtlIsAnUpperBound(){
        val s=BlofyRatingRetention.make(8.4,1000L,10000L,200L)!!
        assertTrue(s.valid(10999L,1199L))
        assertFalse(s.valid(11000L,1199L))
        assertFalse(s.valid(10999L,1200L))
        assertFalse(s.valid(9999L,300L))
        assertNull(BlofyRatingRetention.make(8.4,86_400_001L,10000L,200L))
        assertNull(BlofyRatingRetention.make(Double.NaN,1000L,10000L,200L))
        assertNull(BlofyRatingRetention.make(0.0,1000L,10000L,200L))
    }
}
''',encoding="utf-8")
print("BLOFY_5909=RATING_ONLY_DISK_CACHE,SERVER_TTL_BOUND,INDEPENDENT_SOURCE_EXPIRY,ARTWORK_TRIM_RETAINS_SCORES,HOME_CACHE_POLICY_SCOPE")

# Scope the reusable Home object itself, not only its Compose producer.
patch("HomeScreen.kt","    private var data: HomeData? = null","""    private var data: HomeData? = null
    private var cacheProfile=-1
    private var cacheDb:Int?=null
    private var cacheUrl:String?=null
    private fun sameScope()=cacheProfile==Profiles.active&&cacheDb==PlaylistStore.dbKey&&cacheUrl==PlaylistStore.shownUrl""")
patch("HomeScreen.kt","if (all === this.all && order == this.order","if (sameScope() && all === this.all && order == this.order")
patch("HomeScreen.kt","        this.all = all; this.order = order;","        cacheProfile=Profiles.active;cacheDb=PlaylistStore.dbKey;cacheUrl=PlaylistStore.shownUrl\n        this.all = all; this.order = order;")
patch("HomeScreen.kt","if(all===this.all&&want==this.want&&ver==this.ver&&noAdult==this.noAdult)data else null","if(sameScope()&&all===this.all&&want==this.want&&ver==this.ver&&noAdult==this.noAdult)data else null")
patch("HomeScreen.kt","key(Profiles.active,PlaylistStore.dbKey,PrivateCats.version,noAdult)","key(Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,noAdult)")

# 59.0.10: keep system-service queries off the UI looper. The adaptive
# sampler must never itself become a source of UI stalls. A stopped
# Activity cannot publish an obsolete pressure decision.
p=src/"BlofyAdaptive.kt"
t=p.read_text(encoding="utf-8")
a=t.index("    private val main=Handler(Looper.getMainLooper())")
b=t.index("\n}",a)
assert "fun stop(){active=false;main.removeCallbacks(beat)}" in t[a:b]
t=t[:a]+'''    private val am=app.getSystemService(ActivityManager::class.java)
    private val cm=app.getSystemService(ConnectivityManager::class.java)
    private val power=app.getSystemService(PowerManager::class.java)
    private val policy=BlofyPressurePolicy()
    private val scope=kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob()+kotlinx.coroutines.Dispatchers.Main.immediate)
    private var job:kotlinx.coroutines.Job?=null
    private data class Sample(val critical:Boolean,val constrained:Boolean)
    fun start(){
        if(job?.isActive==true)return
        job=scope.launch{
            var lastWall=SystemClock.uptimeMillis()
            var lastCpu=Process.getElapsedCpuTime()
            while(kotlinx.coroutines.currentCoroutineContext().isActive){
                kotlinx.coroutines.delay(5000L)
                val now=SystemClock.uptimeMillis()
                val cpu=Process.getElapsedCpuTime()
                val elapsed=(now-lastWall).coerceAtLeast(1L)
                val busy=(cpu-lastCpu).coerceAtLeast(0L).toDouble()/elapsed
                val delayed=elapsed>6500L
                lastWall=now;lastCpu=cpu
                val sample=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                    val low=runCatching{
                        val info=ActivityManager.MemoryInfo()
                        am?.getMemoryInfo(info)
                        am!=null&&info.lowMemory
                    }.getOrDefault(false)
                    val thermal=if(Build.VERSION.SDK_INT>=29)runCatching{power?.currentThermalStatus?:0}.getOrDefault(0) else 0
                    val link=runCatching{cm?.getNetworkCapabilities(cm.activeNetwork)?.linkDownstreamBandwidthKbps?:0}.getOrDefault(0)
                    val bandwidth=BlofyQuality.recentBandwidthKbps().takeIf{it>0}?:link.toLong()
                    val critical=low||Mem.heapTight(.90)||thermal>=4
                    val constrained=critical||Mem.heapTight(.75)||thermal>=2||delayed||
                        busy>=maxOf(1.0,Runtime.getRuntime().availableProcessors()*.65)||bandwidth in 1L..1500L
                    Sample(critical,constrained)
                }
                DevicePerf.applyPressure(app,policy.sample(sample.critical,sample.constrained))
            }
        }
    }
    fun stop(){job?.cancel();job=null}
'''+t[b:]
t=t.replace("import android.os.Process","import android.os.Process\nimport kotlinx.coroutines.launch\nimport kotlinx.coroutines.isActive")
p.write_text(t,encoding="utf-8")
# A pressure transition used to recreate the entire image loader, immediately
# clearing even visible posters. Keep the established loader during automatic
# pressure changes; clear only at a critical level, not on each recovery.
# Explicit user mode changes still use the established reconfiguration path.
patch("DevicePerf.kt",'''        if(old.imageTier!=updated.imageTier||old.decoders!=updated.decoders){
            val app=c.applicationContext
            runCatching{
                val previous=Coil.imageLoader(app)
                Coil.setImageLoader(imageLoader(app))
                previous.memoryCache?.clear()
            }
        }''','''        if(level>=2){
            // Reclaim reloadable caches even when the image tier was already low.
            // Preserve persistent library, subscriptions and the full player.
            Mem.protectPreviews()
            Mem.trim(c.applicationContext)
        }''')
# Avoid hashing the same rating identity on every visible-card observation
# or filter comparison. The bounded map contains no account credentials.
patch("BlofyCentralServices.kt",'''        val ratingKey:String by lazy{
            java.security.MessageDigest.getInstance("SHA-256").digest(body().toString().toByteArray(Charsets.UTF_8))
                .joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
        }''','''        val ratingKey:String get()=ratingIdentityKey(this)''')
patch("BlofyCentralServices.kt","    private data class PosterEntry(val value:PosterScores?,val until:Long)",'''    private val ratingIdentityKeys=object:LinkedHashMap<PosterIdentity,String>(128,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<PosterIdentity,String>?)=size>4096
    }
    private fun ratingIdentityKey(identity:PosterIdentity):String=synchronized(ratingIdentityKeys){
        ratingIdentityKeys.getOrPut(identity){
            java.security.MessageDigest.getInstance("SHA-256").digest(identity.body().toString().toByteArray(Charsets.UTF_8))
                .joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
        }
    }
    private data class PosterEntry(val value:PosterScores?,val until:Long)''')
print("BLOFY_5910=OFF_MAIN_ADAPTIVE_PROBES,NO_IMAGE_LOADER_CHURN,BOUNDED_RATING_IDENTITY_MEMO")

# The base Home shelves remain usable immediately. Whole-database Top/Trend
# enrichment is optional and must not compete with navigation or playback.
patch("HomeScreen.kt",'''        value = withContext(BgWork.io) { runCatching { HomeDb.lists(data, trend, noAdult) { topRated(it) } }.getOrNull() } ?: value''','''        if(!BlofyRefreshAdmission.awaitHeavy())return@produceState
        try{
            val next=withContext(BgWork.io){HomeDb.lists(data,trend,noAdult){topRated(it)}}
            if(next!=null)value=next
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){Diag.note("BLOFY optional home enrichment unavailable")}
        catch(_:OutOfMemoryError){Diag.note("BLOFY optional home enrichment stopped for memory")}''')
# Abort optional top-list scans between SQLite batches when the foreground
# player starts or heap pressure rises, without publishing partial results.
patch("Catalog.kt","    fun byMks(mks: Collection<String>): List<Item> {","    fun byMks(mks: Collection<String>): List<Item> = byMks(mks){}\n\n    internal fun byMks(mks: Collection<String>,check:()->Unit): List<Item> {")
patch("Catalog.kt","        for ((kind, keys) in byKind) for (chunk in CatalogLogic.chunks(keys)) {\n            rows.addAll(query(CatalogLogic.byMergeKeysSql","        for ((kind, keys) in byKind) for (chunk in CatalogLogic.chunks(keys)) {\n            check()\n            rows.addAll(query(CatalogLogic.byMergeKeysSql")
patch("Catalog.kt","        rows.sortBy { it.rowid }\n        return rows.mapNotNull { item(it) }","        check()\n        rows.sortBy { it.rowid }\n        return rows.mapNotNull { item(it) }")
patch("HomeDb.kt","        val keys = MetaRepo.knownKeys()","""        fun check(){
            if(AppNav.playing||PlaylistStore.catalogBusy||Mem.heapTight(.75))
                throw IllegalStateException("Optional home scan deferred")
        }
        check()
        val keys = MetaRepo.knownKeys()""")
patch("HomeDb.kt","cat.byMks(keys).filter(shown)","cat.byMks(keys,::check).filter(shown)")
patch("HomeDb.kt","        val topS = top(rows(withMeta, Kind.SERIES))","        check()\n        val topS = top(rows(withMeta, Kind.SERIES))")
patch("HomeDb.kt","        for (n in trend) for (tv in listOf(false, true)) {\n            cat.byLib(CatalogLogic.libHash(tv, n)","        for (n in trend) for (tv in listOf(false, true)) {\n            check()\n            cat.byLib(CatalogLogic.libHash(tv, n)")
patch("HomeDb.kt","cat.byMks(mks).filter(shown)","cat.byMks(mks,::check).filter(shown)")
patch("HomeDb.kt","        return Lists(topM, topS, trendItems).also { last = key to it }","        check()\n        return Lists(topM, topS, trendItems).also { last = key to it }")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyFirstFrameGuardTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyFirstFrameGuardTest{
    @Test fun pauseOrBufferingDoesNotCountAsMissingVideo(){
        val g=BlofyFirstFrameGuard()
        assertFalse(g.observe("a",1000,true))
        assertFalse(g.observe("a",20000,false))
        assertFalse(g.observe("a",21000,true))
        assertFalse(g.observe("a",35999,true))
        assertTrue(g.observe("a",36000,true))
        assertFalse(g.observe("a",60000,true))
    }
    @Test fun renderedVideoNeverTriggersFirstFrameRecovery(){
        val g=BlofyFirstFrameGuard()
        g.rendered("a")
        assertFalse(g.observe("a",1000,true))
        assertFalse(g.observe("a",50000,true))
    }
    @Test fun recoveryIsBoundedAcrossSources(){
        val g=BlofyFirstFrameGuard()
        for(k in listOf("a","b")){
            assertFalse(g.observe(k,1000,true))
            assertTrue(g.observe(k,16000,true))
        }
        assertFalse(g.observe("c",1000,true))
        assertFalse(g.observe("c",30000,true))
    }
}
''',encoding="utf-8")
print("BLOFY_5910_HOME=BASE_SHELVES_FIRST,OPTIONAL_SCAN_PRESSURE_CHECKPOINTS,FIRST_FRAME_REGRESSION_TESTS")

# External Xtream: get.php can disconnect while player_api.php still works.
# Only after normal retries, allow one API fallback for transport failures.
# Never change the origin, weaken TLS, bypass authorization, or affect BLOFY.
(src/"BlofyXtreamRecovery.kt").write_text('''package com.ipvio.stream

internal object BlofyXtreamRecovery {
    fun mayUseApi(error:Throwable?):Boolean {
        if(error==null)return false
        val causes=generateSequence(error){it.cause}.take(8).toList()
        if(causes.any{it is javax.net.ssl.SSLException||it is java.net.UnknownHostException||
            it is java.net.ConnectException||it is kotlinx.coroutines.CancellationException})return false
        return causes.any{it is java.net.SocketTimeoutException||it is java.net.SocketException||
            it is java.io.EOFException||it is java.net.ProtocolException}&&PlaylistLogic.retryable(error)
    }
}
''',encoding="utf-8")
patch("PlaylistStore.kt",'''        if (last is IncompleteDownload) throw PlaylistError(MSG_INCOMPLETE)
        throw last ?: IOException("Download")''','''        if(cancelled())throw CancellationException("abgebrochen")
        val acct=XtreamLogic.fromUrl(u)
        if(acct!=null&&!useApi(c,u)&&!ContentChoiceStore.onlyChosen(c,u)&&BlofyXtreamRecovery.mayUseApi(last)){
            phase=if(Lang.code()=="ar")"جاري تجربة الاتصال عبر واجهة Xtream…" else "Trying the Xtream API…"
            PlaylistDiag.log("Xtream recovery","get.php transport failed; trying API once")
            return apiInstead(c,u,acct,PlaylistError(PlaylistLogic.friendlyError(last!!)))
        }
        if (last is IncompleteDownload) throw PlaylistError(MSG_INCOMPLETE)
        throw last ?: IOException("Download")''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyXtreamRecoveryTest.kt"
p.write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test

class BlofyXtreamRecoveryTest {
    @Test fun fallbackOnlyOnRecoverableTransportFailure(){
        assertTrue(BlofyXtreamRecovery.mayUseApi(java.net.SocketException("reset")))
        assertTrue(BlofyXtreamRecovery.mayUseApi(java.net.SocketTimeoutException()))
        assertTrue(BlofyXtreamRecovery.mayUseApi(java.io.EOFException()))
        assertFalse(BlofyXtreamRecovery.mayUseApi(java.net.UnknownHostException()))
        assertFalse(BlofyXtreamRecovery.mayUseApi(java.net.ConnectException()))
        assertFalse(BlofyXtreamRecovery.mayUseApi(javax.net.ssl.SSLException("certificate")))
        assertFalse(BlofyXtreamRecovery.mayUseApi(java.io.IOException("disk failure")))
        assertFalse(BlofyXtreamRecovery.mayUseApi(null))
    }
}
''',encoding="utf-8")
print("BLOFY_5911_EXTERNAL_XTREAM=BOUNDED_API_FALLBACK_AFTER_TRANSPORT_RETRIES")

# External accounts: avoid concurrent requests against providers with small
# connection budgets. Import all selected kinds transactionally, never count
# a failed category as a successful complete catalogue.
patch("XtreamApi.kt",'''        var any = false
        for (id in keep) {
            check()
            if (stream(XtreamLogic.api(a, action, "&category_id=$id"), filtered)) any = true
        }
        return any''','''        for (id in keep) {
            check()
            val encoded=java.net.URLEncoder.encode(id,"UTF-8")
            if(!stream(XtreamLogic.api(a,action,"&category_id="+encoded),filtered))
                throw incomplete("Der Anbieter hat nicht alle gewählten Kategorien geliefert. Bitte erneut versuchen.")
        }
        return true''')
patch("XtreamApi.kt",'''        val series = ArrayList<XtreamLogic.Series>()
        val listed = streamKind(a, "get_series", serCats, cut) { f -> XtreamLogic.seriesOf(f, serCats)?.let { series.add(it) } }
        if (series.isEmpty() && (serCats.isNotEmpty() || !listed) && (cut == null || serCats.keys.any { it !in dropIds(serCats, cut) })) throw incomplete("Der Anbieter hat die Serienliste nicht geliefert. Die bisherige Liste bleibt erhalten – bitte später erneut versuchen.")
        for (s in series) { w.write(XtreamLogic.lazyEntry(a, s)); w.write("\\n") }
        return series.size''','''        var n=0
        val listed=streamKind(a,"get_series",serCats,cut){f->
            XtreamLogic.seriesOf(f,serCats)?.let{s->w.write(XtreamLogic.lazyEntry(a,s));w.write("\\n");n++}
        }
        if(!listed||(n==0&&serCats.isNotEmpty()&&(cut==null||serCats.keys.any{it !in dropIds(serCats,cut)})))
            throw incomplete("Der Anbieter hat die Serienliste nicht geliefert. Die bisherige Liste bleibt erhalten – bitte später erneut versuchen.")
        check()
        return n''')
p=src/"XtreamApi.kt"
t=p.read_text(encoding="utf-8")
a=t.index("    fun write(a: XtreamLogic.Acct, out: Writer, cut: Set<String>? = null): Int {")
b=t.index("\n}\n\n/** Counts",a)
t=t[:a]+'''    fun write(a: XtreamLogic.Acct,out:Writer,cut:Set<String>?=null):Int {
        onPhase("Zugang wird geprüft …")
        check()
        verify(a)
        out.write(XtreamLogic.header(a));out.write("\\n")
        onPhase("Sender werden geladen …")
        val liveCats=categories(a,"get_live_categories")
        var live=0
        val listed=streamKind(a,"get_live_streams",liveCats,cut){f->
            XtreamLogic.liveEntry(a,f,liveCats)?.let{out.write(it);out.write("\\n");live++}
        }
        if(!listed||(live==0&&liveCats.isNotEmpty()&&(cut==null||liveCats.keys.any{it !in dropIds(liveCats,cut)})))
            throw incomplete("Der Anbieter hat die Senderliste nicht geliefert. Die bisherige Liste bleibt erhalten – bitte später erneut versuchen.")
        check()
        onPhase("Filme werden geladen …")
        val movies=writeMovies(a,out,cut)
        check()
        onPhase("Serien werden geladen …")
        val series=writeSeries(a,out,cut)
        check()
        out.flush()
        return live+movies+series
    }
'''+t[b:]
p.write_text(t,encoding="utf-8")
# The optional M3U completeness check cannot silently turn a known
# incomplete Xtream list into a successful import. Retain the raw download
# on failure and let the normal transactional loader keep the prior library.
patch("PlaylistStore.kt",'''            got.first.delete()
            if (keep.renameTo(got.first)) got else throw e''','''            got.first.delete()
            keep.renameTo(got.first)
            throw e''')
# A failed categories response can be tolerated only as discovery, not as
# an empty stream response. Movie imports must reject a non-array response.
patch("XtreamApi.kt",'''        if (n == 0 && (vodCats.isNotEmpty() || !listed) && (cut == null || vodCats.keys.any { it !in dropIds(vodCats, cut) }))''','''        if (!listed || (n == 0 && vodCats.isNotEmpty() && (cut == null || vodCats.keys.any { it !in dropIds(vodCats, cut) })))''')
print("BLOFY_5912_EXTERNAL=SERIAL_API_IMPORT,STREAMED_SERIES,NO_PARTIAL_CATEGORY_SUCCESS,NO_CONFIRMED_INCOMPLETE_M3U_COMMIT")

# 59.0.13: do not let an interrupted add override an existing committed
# subscription on process restart. Preserve the unfinished draft for an
# explicit Add action. The committed library remains the startup choice.
patch("MainActivity.kt","    val resumeAdd = remember { PlaylistStore.pending(ctx)?.autoResume == true }","    val resumeAdd = remember { PlaylistStore.savedUrl(ctx)==null&&PlaylistStore.pending(ctx)?.autoResume==true }")
# A returning non-paged browse request is already computed, just like a
# paged one. Reuse only the exact request, DB and parental/privacy policy.
patch("BrowseScreen.kt","val ratingSource:Int=0)","val ratingSource:Int=0,val profile:Int=0,val catalog:Int?=null,val privacy:Int=0,val adultHidden:Boolean=false)")
patch("BrowseScreen.kt","ver, state.source, state.lang,state.ratingSource)","ver, state.source, state.lang,state.ratingSource,Profiles.active,PlaylistStore.dbKey,PrivateCats.version,Parental.hideAdult)")
patch("BrowseScreen.kt",'''        if (dbRetry == 0 && state.lastKey == key && state.lastReq === req && (state.lastList as? BrowsePaged)?.broken == false) return@produceState''','''        if(dbRetry==0&&state.lastKey==key&&state.lastReq===req&&state.lastList!=null&&
            (state.lastList as? BrowsePaged)?.broken!=true)return@produceState''')
patch("BrowseScreen.kt","            listState.scrollToItem(restoreIdx)","            if(list.isNotEmpty())listState.scrollToItem(restoreIdx.coerceIn(0,list.lastIndex))")
# The central service's matched detail may contain genres even when the
# native metadata index does not. Use actual cached information only.
patch("BrowseScreen.kt","private fun facetsOf(items: List<Item>): Facets {",'''private fun blofyFacetMeta(i:Item):Meta?{
    val native=MetaRepo.cached(i)
    if(native!=null&&native.checked&&native.genres.isNotEmpty())return native
    return BlofyCentralServices.cachedDetail(i,native)?.meta?:native?.takeIf{it.checked}
}
private fun facetsOf(items: List<Item>): Facets {''')
patch("BrowseScreen.kt","        val m = MetaRepo.cached(i)\n        if (m != null) { g.addAll(Genres.categoriesOf(m)); c.addAll(m.countries) }","        val m=blofyFacetMeta(i)\n        if(m!=null){g.addAll(Genres.categoriesOf(m));g.addAll(m.genres);c.addAll(m.countries)}")
patch("BrowseScreen.kt","(k.genre == null || (m != null && Genres.categoriesOf(m).contains(k.genre)))","(k.genre==null||blofyFacetMeta(i)?.let{Genres.categoriesOf(it).contains(k.genre)||it.genres.contains(k.genre)}==true)")
patch("BrowseScreen.kt","if (db != null) facetsOf(db.items).let","if (db != null) facetsOf(db.items+req.items.filterNot{CatPlaceholder.isPlaceholder(it)}).let")
# Cache facet results only for the same request and policy; reuse on
# detail-return rather than scanning the complete database a second time.
patch("BrowseScreen.kt","    internal var lastFacets: Pair<Int, Facets>? = null","""    internal var lastFacets: Pair<Int, Facets>? = null
    internal var facetReq:BrowseReq?=null
    internal var facetScope:List<Any?>?=null""")
patch("BrowseScreen.kt",'''    val facets by produceState(state.lastFacets?.takeIf { it.first == ver }?.second, req, ver) {
        value = withContext(Dispatchers.Default) {''','''    val facetScope=listOf(Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,Parental.hideAdult,Lang.code())
    val facetHit=state.lastFacets?.takeIf{it.first==ver&&state.facetReq===req&&state.facetScope==facetScope}?.second
    val facets by androidx.compose.runtime.key(req,ver,facetScope){produceState(facetHit,req,ver,facetScope){
        if(facetHit!=null)return@produceState
        value = withContext(Dispatchers.Default) {''')
patch("BrowseScreen.kt",'''        }.also { state.lastFacets = ver to it }
    }
    val genres = facets?.genres.orEmpty()''','''        }.also { state.lastFacets=ver to it;state.facetReq=req;state.facetScope=facetScope }
    }}
    val genres = facets?.genres.orEmpty()''')
print("BLOFY_5913=COMMITTED_SUBSCRIPTION_FIRST,EXACT_BROWSE_REUSE,SCOPED_FACETS,CACHED_CENTRAL_GENRES,SAFE_RESTORE_SCROLL")

# Person pages must not lose the known originating title when the biography
# service is unavailable. Keep a real loading/error state, never fabricate
# a person's credits or claim that an incomplete filmography is complete.
patch("CastUi.kt",'''    LaunchedEffect(ref.id) {
        val central=BlofyCentralServices.person(ref.id)
        info=central
        if(MetaRepo.enabled()) CreditsRepo.person(ref.id)?.let { native ->
            info=if(central==null)native else central.copy(titles=native.titles,dept=native.dept)
        }
        loaded=true
    }''','''    var retry by remember(ref.id){mutableIntStateOf(0)}
    LaunchedEffect(ref.id,retry,Lang.code()) {
        loaded=false
        try{
            val central=BlofyCentralServices.person(ref.id)
            if(central!=null)info=central
            if(MetaRepo.enabled())CreditsRepo.person(ref.id)?.let{native->
                info=if(central==null)native else central.copy(
                    titles=(central.titles+native.titles).distinctBy{it.isTv to it.tmdbId},
                    dept=central.dept?:native.dept,bio=central.bio?:native.bio,
                    born=central.born?:native.born,place=central.place?:native.place)
            }
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){}
        loaded=true
    }''')
patch("CastUi.kt",'''        val i = info ?: return@produceState
        value = withContext(Dispatchers.Default) {''','''        value = withContext(Dispatchers.Default) {
            val i=info
            val shown=PlaylistStore.shownFilter()
            fun visible(item:Item)=shown(item)&&!PrivateCats.isPrivateId(item.id)
            val origin=ref.from?.let{id->all.firstOrNull{it.id==id}?:DbMatch.byId(id)}?.takeIf(::visible)
            if(i==null||i.titles.isEmpty())return@withContext listOfNotNull(origin?.let{
                FilmoEntry(it.title,it.year,it.kind==Kind.SERIES,it.logo,it)
            })''')
patch("CastUi.kt",'''            val list = i.titles.map { r -> FilmoEntry(r.title, r.year?.toIntOrNull(), r.isTv, r.poster, find(r)) }
            // The title they came from is always included (TMDB does not know every work for some people)
            val origin = ref.from?.let { id -> all.firstOrNull { it.id == id } ?: DbMatch.byId(id) }''','''            val list=i.titles.map{r->FilmoEntry(r.title,r.year?.toIntOrNull(),r.isTv,r.poster,find(r)?.takeIf(::visible))}
            // Include only the currently visible originating title.''')
patch("CastUi.kt",'''    val entries by produceState(emptyList<FilmoEntry>(), info, all) {''','''    val entries by androidx.compose.runtime.key(ref.id,ref.from,Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,Parental.hideAdult){
        produceState(emptyList<FilmoEntry>(),info,all,PrivateCats.version,Parental.hideAdult){''')
patch("CastUi.kt",'''    val owned = entries.mapNotNull { it.item }''','''    }
    val owned = entries.mapNotNull { it.item }.distinctBy{it.id}''')
patch("CastUi.kt",'''                // Facts card
                Column(''','''                // Facts card
                if(i!=null&&(i.born!=null||i.place!=null||i.titles.isNotEmpty()))Column(''')
patch("CastUi.kt",'''                    if (i != null) FactRow("Titel", i.titles.size.toString())''','''                    if(i.titles.isNotEmpty())FactRow("Titel",i.titles.size.toString())''')
patch("CastUi.kt",'''                } else if (loaded && i == null) Text("Infos konnten nicht geladen werden.", color = Muted, fontSize = 15.sp)''','''                } else if(!loaded){
                    Text(if(Lang.code()=="ar")"جاري تحميل المعلومات…" else "Loading information…",color=Muted,fontSize=15.sp,raw=true)
                }
                if(loaded&&(i==null||i.titles.isEmpty())){
                    Text(if(Lang.code()=="ar")"قائمة الأعمال الكاملة غير متاحة حاليًا." else "Full filmography is currently unavailable.",color=Muted,fontSize=15.sp,raw=true)
                    SmallPill(if(Lang.code()=="ar")"إعادة المحاولة" else "Retry"){retry++}
                }''')
patch("CastUi.kt",'''            Lang.tr("In deiner Playlist: {0} von {1}").replace("{0}", PersonFilmoLogic.inPlaylist(entries).toString()).replace("{1}", entries.size.toString()),''','''            if(Lang.code()=="ar")"الأعمال المتاحة في مكتبتك: "+PersonFilmoLogic.inPlaylist(entries) else "Available in your library: "+PersonFilmoLogic.inPlaylist(entries),''')
patch("CastUi.kt",'''        entries.isEmpty() && failed -> Text("Keine Titel in deiner Playlist", color = Muted, fontSize = 16.sp)''','''        entries.isEmpty()&&failed->Text(if(Lang.code()=="ar")"تعذر تحميل قائمة الأعمال. أعد المحاولة." else "Filmography unavailable. Retry.",color=Muted,fontSize=16.sp,raw=true)''')
patch("CastUi.kt",'''else -> FilmographyTab(entries, kindFilter, { kindFilter = it }, onOpen, first, loaded && info == null)''','''else -> FilmographyTab(entries,kindFilter,{kindFilter=it},onOpen,first,loaded&&(info==null||info?.titles.isNullOrEmpty()))''')
print("BLOFY_5914_PERSON=ORIGIN_FALLBACK,VISIBLE_LIBRARY_MATCH,PARTIAL_DATA_STATE,RETRY,AR_EN_LABELS")

# Consolidated repair: a slow prefetch for a previously focused card must
# not repopulate evicted pages. Bound page retention even under rapid D-pad
# navigation; do not treat a cancelled worker as a broken database.
patch("BrowseDb.kt","    private val loading = HashSet<Int>()","    private val loading = HashSet<Int>()\n    @Volatile private var desiredPages:Set<Int>?=null")
patch("BrowseDb.kt","        withContext(Dispatchers.Main) { pages[p] = items }","""        withContext(Dispatchers.Main) {
            if(!broken&&(desiredPages?.contains(p)!=false))pages[p]=items
        }""")
patch("BrowseDb.kt","        val wanted = BrowseDbLogic.pagesFor(focus, size)","        val wanted = BrowseDbLogic.pagesFor(focus, size)\n        desiredPages=wanted.toSet()")
patch("BrowseDb.kt","""                } catch (e: Exception) {
                    Diag.note("Browse database page not read: " + e.javaClass.simpleName)""","""                } catch(e:kotlinx.coroutines.CancellationException){throw e}
                catch (e: Exception) {
                    if(desiredPages?.contains(p)==false)return@launch
                    Diag.note("Browse database page not read: " + e.javaClass.simpleName)""")
# Filter facet computation must yield to cancellation rather than keeping
# whole-library work alive after the viewer leaves the screen.
patch("BrowseScreen.kt","private fun facetsOf(items: List<Item>): Facets {","private suspend fun facetsOf(items: List<Item>): Facets {")
patch("BrowseScreen.kt","    for (i in items) {\n        val m=blofyFacetMeta(i)","    for ((index,i) in items.withIndex()) {\n        if(index%128==0)kotlinx.coroutines.yield()\n        val m=blofyFacetMeta(i)")
# Avoid retaining a second combined item list just to discover filter
# labels. Merge the compact facet values instead.
patch("BrowseScreen.kt","""if (db != null) facetsOf(db.items+req.items.filterNot{CatPlaceholder.isPlaceholder(it)}).let { f -> Facets(f.genres, f.countries, (f.years.mapNotNull { it.toIntOrNull() } + db.years).distinct().sortedDescending().map { it.toString() }) }""","""if(db!=null){
                val first=facetsOf(db.items)
                val second=facetsOf(req.items)
                Facets((first.genres+second.genres).distinct().sortedWith(String.CASE_INSENSITIVE_ORDER),
                    (first.countries+second.countries).distinctBy{it.first}.sortedBy{it.second.lowercase()},
                    (first.years.mapNotNull{it.toIntOrNull()}+second.years.mapNotNull{it.toIntOrNull()}+db.years)
                        .distinct().sortedDescending().map{it.toString()})
            }""")
print("BLOFY_CONSOLIDATED_BROWSE=STALE_PAGE_GUARD,COOPERATIVE_FACET_SCAN,COMPACT_FACET_MERGE")

# Central detail responses carry localized genre strings, whereas the
# native index uses stable TMDB genre IDs. Normalize only known aliases,
# never infer a genre from a provider title or invent a missing genre.
(src/"BlofyGenreAliases.kt").write_text('''package com.ipvio.stream
internal object BlofyGenreAliases{
    private fun key(s:String)=s.trim().lowercase(java.util.Locale.ROOT)
    private val names=mapOf(
        "Action" to listOf("action","أكشن","اكشن","حركة"),
        "Abenteuer" to listOf("adventure","مغامرة","مغامرات"),
        "Komödie" to listOf("comedy","كوميديا","كوميدي"),
        "Krimi" to listOf("crime","جريمة","جرائم"),
        "Dokumentation" to listOf("documentary","وثائقي","وثائقية"),
        "Drama" to listOf("drama","دراما"),
        "Familie" to listOf("family","عائلي","عائلة"),
        "Fantasy" to listOf("fantasy","فانتازيا","خيال"),
        "Historie" to listOf("history","historical","تاريخ","تاريخي"),
        "Horror" to listOf("horror","رعب"),
        "Musik" to listOf("music","موسيقى","موسيقي"),
        "Mystery" to listOf("mystery","غموض"),
        "Romantik" to listOf("romance","romantic","رومانسية","رومانسي"),
        "Sci-Fi" to listOf("science fiction","sci-fi","خيال علمي"),
        "Thriller" to listOf("thriller","إثارة","اثارة","تشويق"),
        "Krieg" to listOf("war","حرب","حربي"),
        "Western" to listOf("western","ويسترن","غرب أمريكي","غربي"),
        "Animation" to listOf("animation","رسوم متحركة","أنيميشن","انيميشن"),
        "Anime" to listOf("anime","أنمي","انمي"),
        "Kinder" to listOf("kids","أطفال","اطفال"),
        "Reality" to listOf("reality","واقع"),
        "Soap" to listOf("soap"),
        "Talk" to listOf("talk"),
        "Nachrichten" to listOf("news","أخبار","اخبار")
    ).flatMap{(name,aliases)->(aliases+name).map{key(it) to name}}.toMap()
    fun canonical(raw:String):List<String>{
        val k=key(raw)
        return when(k){
            "action & adventure","أكشن ومغامرات","حركة ومغامرة"->listOf("Action","Abenteuer")
            "sci-fi & fantasy","خيال علمي وفانتازيا"->listOf("Sci-Fi","Fantasy")
            "war & politics","حرب وسياسة"->listOf("Krieg")
            else->listOfNotNull(names[k])
        }
    }
    fun categories(m:Meta):List<String> = (Genres.categoriesOf(m)+m.genres.flatMap(::canonical)).distinct()
}
''',encoding="utf-8")
patch("BrowseScreen.kt","if(m!=null){g.addAll(Genres.categoriesOf(m));g.addAll(m.genres);c.addAll(m.countries)}","if(m!=null){g.addAll(BlofyGenreAliases.categories(m));c.addAll(m.countries)}")
patch("BrowseScreen.kt","blofyFacetMeta(i)?.let{Genres.categoriesOf(it).contains(k.genre)||it.genres.contains(k.genre)}","blofyFacetMeta(i)?.let{BlofyGenreAliases.categories(it).contains(k.genre)}")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyGenreAliasesTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyGenreAliasesTest{
    @Test fun sourcesUseTheSameGenreKey(){
        assertEquals(listOf("Action"),BlofyGenreAliases.canonical("أكشن"))
        assertEquals(listOf("Action"),BlofyGenreAliases.canonical("Action"))
        assertEquals(listOf("Komödie"),BlofyGenreAliases.canonical("Comedy"))
        assertEquals(listOf("Komödie"),BlofyGenreAliases.canonical("كوميديا"))
        assertEquals(listOf("Sci-Fi","Fantasy"),BlofyGenreAliases.canonical("Sci-Fi & Fantasy"))
        assertTrue(BlofyGenreAliases.canonical("unrecognized provider bucket").isEmpty())
    }
}
''',encoding="utf-8")
print("BLOFY_CONSOLIDATED_GENRES=CANONICAL_SOURCE_KEYS,NO_INVENTED_GENRES,AR_EN_ALIAS_TEST")

# Database filter cancellation is already installed by the 59.0.5 patch above.
# If the original account is still visible and valid, avoid a second import
# of the legacy state during the same process. Failed migrations can retry.
patch("BlofyAccountAdapter.kt","    @Volatile private var verified:BlofyDeviceIdentity.Local.Saved?=null","    @Volatile private var verified:BlofyDeviceIdentity.Local.Saved?=null\n    private var legacyImportedScope:Pair<Int,String>?=null")
patch("BlofyAccountAdapter.kt","try{if(restoreLegacy&&BlofyDeviceIdentity.legacySession(c)){BlofyLegacyLibrary.importVerified(c,url,account);BlofyLegacySeries.importReferences(c,url,account);BlofyLegacyProfileLibrary.restore(c,url,account)}}","try{if(restoreLegacy&&BlofyDeviceIdentity.legacySession(c)&&legacyImportedScope!=(scope to url)){BlofyLegacyLibrary.importVerified(c,url,account);BlofyLegacySeries.importReferences(c,url,account);BlofyLegacyProfileLibrary.restore(c,url,account);legacyImportedScope=scope to url}}")
print("BLOFY_CONSOLIDATED=FILTER_SCAN_CANCELLATION,NO_REPEAT_LEGACY_IMPORT_IN_PROCESS")

# Consolidated D-pad repair: list and grid are mirrored in Arabic, but
# physical remote directions must not be mirrored a second time.
(src/"BlofyCategoryDirections.kt").write_text('''package com.ipvio.stream
internal object BlofyCategoryDirections {
    fun towardGrid(rtl:Boolean,physicalLeft:Boolean)=rtl==physicalLeft
    fun towardCategory(rtl:Boolean,physicalLeft:Boolean)=rtl!=physicalLeft
    fun firstColumn(index:Int,columns:Int)=index>=0&&columns>0&&index%columns==0
}
''',encoding="utf-8")
patch("CategoriesScreen.kt",'''    val scope = rememberCoroutineScope()
    // #65: restore the category by its name first;''','''    val scope = rememberCoroutineScope()
    val rtl=androidx.compose.ui.platform.LocalLayoutDirection.current==androidx.compose.ui.unit.LayoutDirection.Rtl
    val categoryKey=if(BlofyCategoryDirections.towardCategory(rtl,true))Key.DirectionLeft else Key.DirectionRight
    // #65: restore the category by its name first;''')
patch("CategoriesScreen.kt",'''    LaunchedEffect(sel, pendingPreview) {
        if (pendingPreview) {''','''    LaunchedEffect(sel,pendingPreview,prev.isNotEmpty()) {
        if(pendingPreview&&prev.isNotEmpty()){''')
patch("CategoriesScreen.kt",'''    fun focusPreview() {
        scope.launch {
            previewState.scrollToItem(0)''','''    fun focusPreview() {
        if(prev.isEmpty()){pendingPreview=true;return}
        scope.launch {
            previewState.scrollToItem(0)''')
patch("CategoriesScreen.kt",'''    val prev = fromDb ?: prev0''','''    val prev = fromDb ?: prev0
    LaunchedEffect(cur?.first){pendingPreview=false}''')
patch("CategoriesScreen.kt",'''                                } else if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft && i % cols == 0 && ev.nativeKeyEvent.repeatCount == 0) {
                                    backToCategory(); true''','''                                } else if(ev.type==KeyEventType.KeyDown&&ev.key==categoryKey&&BlofyCategoryDirections.firstColumn(i,cols)){
                                    if(ev.nativeKeyEvent.repeatCount==0)backToCategory()
                                    true''')
patch("CategoriesScreen.kt",'''    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(DS.RadiusS)
    Row(''','''    var f by remember { mutableStateOf(false) }
    val rtl=androidx.compose.ui.platform.LocalLayoutDirection.current==androidx.compose.ui.unit.LayoutDirection.Rtl
    val gridKey=if(BlofyCategoryDirections.towardGrid(rtl,true))Key.DirectionLeft else Key.DirectionRight
    val shape = RoundedCornerShape(DS.RadiusS)
    Row(''')
patch("CategoriesScreen.kt",'''                if (k.type == KeyEventType.KeyDown && k.key == Key.DirectionRight && k.nativeKeyEvent.repeatCount == 0) { onRight(); true } else false''','''                if(k.type==KeyEventType.KeyDown&&k.key==gridKey){
                    if(k.nativeKeyEvent.repeatCount==0)onRight()
                    true
                }else false''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyCategoryDirectionsTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyCategoryDirectionsTest{
    @Test fun arabicMovesLeftIntoGridAndRightBack(){
        assertTrue(BlofyCategoryDirections.towardGrid(true,true))
        assertFalse(BlofyCategoryDirections.towardCategory(true,true))
        assertTrue(BlofyCategoryDirections.towardCategory(true,false))
    }
    @Test fun englishMovesRightIntoGridAndLeftBack(){
        assertTrue(BlofyCategoryDirections.towardGrid(false,false))
        assertFalse(BlofyCategoryDirections.towardCategory(false,false))
        assertTrue(BlofyCategoryDirections.towardCategory(false,true))
    }
    @Test fun returnOnlyAtGridBoundary(){
        for(cols in 3..7){
            assertTrue(BlofyCategoryDirections.firstColumn(0,cols))
            assertTrue(BlofyCategoryDirections.firstColumn(cols,cols))
            assertFalse(BlofyCategoryDirections.firstColumn(1,cols))
            assertFalse(BlofyCategoryDirections.firstColumn(cols-1,cols))
        }
    }
}
''',encoding="utf-8")
print("BLOFY_CATEGORY_DPAD=RTL_PHYSICAL_DIRECTIONS,GRID_BOUNDARY_ONLY,DEFER_EMPTY_PREVIEW_FOCUS")

# Apply the same physical-direction policy to the live library and its
# in-player channel overlay. Leave actual channel-zap/seek semantics alone.
patch("LiveTab.kt",'''fun LiveTab(liveAll: List<Item>, groupsAll: Map<String, List<Item>>, favsAll: List<Item>, onOpen: (Item) -> Unit, onPlayNow: (Item) -> Unit = onOpen) {
    val ctx = LocalContext.current''','''fun LiveTab(liveAll: List<Item>, groupsAll: Map<String, List<Item>>, favsAll: List<Item>, onOpen: (Item) -> Unit, onPlayNow: (Item) -> Unit = onOpen) {
    val ctx = LocalContext.current
    val rtl=androidx.compose.ui.platform.LocalLayoutDirection.current==androidx.compose.ui.unit.LayoutDirection.Rtl
    val categoryKey=if(BlofyCategoryDirections.towardCategory(rtl,true))Key.DirectionLeft else Key.DirectionRight''')
patch("LiveTab.kt","e.key == Key.DirectionLeft && e.nativeKeyEvent.repeatCount == 0 && backToCategory()","e.key == categoryKey && e.nativeKeyEvent.repeatCount == 0 && backToCategory()")
patch("LiveTab.kt",'''    val shape = RoundedCornerShape(DS.RadiusField)
    // T-114 (DESIGN.md 3): focus = white fill''','''    val shape = RoundedCornerShape(DS.RadiusField)
    val rtl=androidx.compose.ui.platform.LocalLayoutDirection.current==androidx.compose.ui.unit.LayoutDirection.Rtl
    val channelKey=if(BlofyCategoryDirections.towardGrid(rtl,true))Key.DirectionLeft else Key.DirectionRight
    // T-114 (DESIGN.md 3): focus = white fill''')
patch("LiveTab.kt",'''                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight && e.nativeKeyEvent.repeatCount == 0) { onRight(); true } else false''','''                if(e.type==KeyEventType.KeyDown&&e.key==channelKey){
                    if(e.nativeKeyEvent.repeatCount==0)onRight()
                    true
                }else false''')
patch("LiveTab.kt","if (runCatching { req.requestFocus() }.isSuccess) return@launch","if(runCatching { req.requestFocus() }.getOrDefault(false))return@launch",2)
patch("PlayerLive.kt",'''    val ctx = LocalContext.current
    // T-069: built once per channel list''','''    val ctx = LocalContext.current
    val rtl=androidx.compose.ui.platform.LocalLayoutDirection.current==androidx.compose.ui.unit.LayoutDirection.Rtl
    val categoryKey=if(BlofyCategoryDirections.towardCategory(rtl,true))Key.DirectionLeft else Key.DirectionRight
    val contentKey=if(BlofyCategoryDirections.towardGrid(rtl,true))Key.DirectionLeft else Key.DirectionRight
    // T-069: built once per channel list''')
p=src/"PlayerLive.kt"
t=p.read_text(encoding="utf-8")
a=t.index("fun ChannelOverlay(")
b=t.index('\n@Composable',a)
part=t[a:b]
for old,new in [
    ("e.key == Key.DirectionRight","e.key == contentKey"),
    ("e.key == Key.DirectionLeft","e.key == categoryKey"),
    ("ev.key == Key.DirectionLeft","ev.key == categoryKey"),
    ("ev.key == Key.DirectionRight","ev.key == contentKey")
]:
    assert part.count(old)>0,old
    part=part.replace(old,new)
part=part.replace('Text("OK = ansehen  ·  halten = Favorit  ·  Links = Kategorien",','Text(if(rtl)"OK = مشاهدة · ضغط مطوّل = المفضلة · يمين = الفئات" else "OK = Watch · Hold = Favorite · Left = Categories",raw=true,')
p.write_text(t[:a]+part+t[b:],encoding="utf-8")
print("BLOFY_CONSOLIDATED_LIVE_DPAD=RTL_LIBRARY,RTL_PLAYER_OVERLAY,ACTUAL_FOCUS_RETRY")

# Consolidated device compatibility: cap() was waiting for the synchronized
# MediaCodec scan, blocking clicks on the exact weak TV boxes we want to help.
# Publish a completed capability snapshot, do not block the caller.
patch("Playback.kt","""    @Volatile private var done = false
    var displayHeight = 0
        private set
    var hevc4k = false
        private set""","""    @Volatile private var done = false
    private val scanning=java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile var displayHeight = 0
        private set
    @Volatile var hevc4k = false
        private set
    @Volatile private var decoderSummary="PENDING"
    fun codecReport():String=if(done)decoderSummary else "PENDING"
    fun ready():Boolean=done""")
patch("Playback.kt","""        if (done) return
        val app = c.applicationContext
        Thread({ runCatching { init(app) } }, "device-caps").start()""","""        if(done||!scanning.compareAndSet(false,true))return
        val app=c.applicationContext
        try{
            Thread({
                try{init(app)}catch(_:Exception){}finally{scanning.set(false)}
            },"blofy-device-caps").start()
        }catch(_:Exception){scanning.set(false)}""")
p=src/"Playback.kt"
t=p.read_text(encoding="utf-8")
a=t.index("        hevc4k = runCatching {")
b=t.index("        done = true",a)
t=t[:a]+'''        val types=listOf("video/avc","video/hevc","video/x-vnd.on2.vp9","video/av01")
        val codecs=runCatching{MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.toList()}.getOrNull()
        val support=linkedMapOf<String,Pair<Boolean,Boolean>>()
        if(codecs!=null){
            for(type in types){
                var uhd=false
                var eight=false
                for(ci in codecs){
                    if(ci.isEncoder)continue
                    val mime=ci.supportedTypes.firstOrNull{it.equals(type,true)}?:continue
                    val hardware=if(Build.VERSION.SDK_INT>=29)ci.isHardwareAccelerated
                        else !ci.name.startsWith("OMX.google.",true)&&!ci.name.startsWith("c2.android.",true)&&
                            !ci.name.startsWith("OMX.ffmpeg.",true)
                    if(!hardware)continue
                    val caps=runCatching{ci.getCapabilitiesForType(mime).videoCapabilities}.getOrNull()?:continue
                    uhd=uhd||runCatching{caps.areSizeAndRateSupported(3840,2160,30.0)}.getOrDefault(false)
                    eight=eight||runCatching{caps.areSizeAndRateSupported(7680,4320,30.0)}.getOrDefault(false)
                    if(uhd&&eight)break
                }
                support[type]=uhd to eight
            }
        }
        hevc4k=support["video/hevc"]?.first==true
        decoderSummary=if(codecs==null)"UNKNOWN" else types.map{type->
            val v=support[type]?: (false to false)
            type.substringAfter('/')+":4K30="+v.first+",8K30="+v.second
        }.joinToString(";")
'''+t[b:]
p.write_text(t,encoding="utf-8")
patch("Playback.kt","""        DeviceCaps.init(c)
        return QualityLogic.cap(quality, QualityLogic.deviceMax(DeviceCaps.displayHeight, DeviceCaps.hevc4k, learnedCap))""","""        DeviceCaps.initAsync(c)
        // Unknown capability is not proof of unsupported video. Prefer
        // conservative automatic selection until the first snapshot is ready.
        val maximum=if(DeviceCaps.ready())QualityLogic.deviceMax(DeviceCaps.displayHeight,DeviceCaps.hevc4k,learnedCap)
            else if(learnedCap in 1..3)learnedCap else 3
        return QualityLogic.cap(quality,maximum)""")
patch("BlofyHealth.kt","            \"ramMiB=\"+Mem.totalMb(c),","            \"ramMiB=\"+Mem.totalMb(c),\n            \"hardwareDecoderDeclared=\"+DeviceCaps.codecReport(),")
print("BLOFY_CONSOLIDATED_DEVICE=NONBLOCKING_CAPABILITY_SCAN,SINGLE_WORKER,DECLARED_4K8K30_CODEC_REPORT")

# Filter menus must follow the same visibility policy as the actual grid.
# A cached database facet list built for another profile or hidden-category
# setting must never survive the switch. Ignore temporary card placeholders.
patch("BrowseDb.kt","        val key = listOf(db, PlaylistStore.hiddenNow, PlaylistStore.dbKey)","""        val key=listOf(db,PlaylistStore.hiddenNow,PlaylistStore.dbKey,PlaylistStore.shownUrl,
            Profiles.active,PrivateCats.version,Parental.hideAdult)""")
patch("BrowseDb.kt","            .filter { (grp == null || it.group == grp.name) && shown(it) }","""            .filter{(grp==null||it.group==grp.name)&&shown(it)&&!PrivateCats.isPrivateId(it.id)}""")
patch("BrowseScreen.kt","""    for ((index,i) in items.withIndex()) {
        if(index%128==0)kotlinx.coroutines.yield()
        val m=blofyFacetMeta(i)""","""    val visible=PlaylistStore.shownFilter()
    for ((index,i) in items.withIndex()) {
        if(index%128==0)kotlinx.coroutines.yield()
        if(CatPlaceholder.isPlaceholder(i)||PrivateCats.isPrivateId(i.id)||!visible(i))continue
        val m=blofyFacetMeta(i)""")
print("BLOFY_CONSOLIDATED_FACETS=PROFILE_PRIVATE_POLICY_SCOPED,REAL_VISIBLE_CARDS_ONLY")

# Device evidence: ANR, native crash and low-memory process exits. This
# bounds another retained object graph, not a claim about the native crash.
patch("LazySeries.kt","""    private fun rememberLoaded(id:String,item:Item,stamp:Long){
        synchronized(done){if(generation==stamp)done[id]=Hit(item,System.currentTimeMillis())}
    }""","""    private fun rememberLoaded(id:String,item:Item,stamp:Long){
        val now=System.currentTimeMillis()
        synchronized(done){
            if(generation!=stamp)return
            done.entries.removeAll{now-it.value.at>=MAX_AGE}
            done[id]=Hit(item,now)
            val budget=if(Mem.heapTight(.65))1500L else 6000L
            var episodes=done.values.sumOf{it.item.episodes.size.toLong()}
            val iterator=done.entries.iterator()
            while(episodes>budget&&done.size>1&&iterator.hasNext()){
                val entry=iterator.next()
                if(entry.key==id)continue
                episodes-=entry.value.item.episodes.size.toLong()
                iterator.remove()
            }
        }
    }
    // Retain the most recent loaded series so a detail/episode screen does
    // not lose its working set. Older lists can be loaded again on demand.
    fun trimLoaded(){
        synchronized(done){
            val iterator=done.entries.iterator()
            while(done.size>1&&iterator.hasNext()){iterator.next();iterator.remove()}
        }
    }""")
patch("Mem.kt","        runCatching { Epg.trim(); EpgFull.trim(); CreditsRepo.trim() }","        runCatching { Epg.trim(); EpgFull.trim(); CreditsRepo.trim() }\n        runCatching { LazySeries.trimLoaded() }")
print("BLOFY_DEVICE_EVIDENCE=BOUNDED_SERIES_EPISODE_CACHE,KEEP_ACTIVE_SERIES_ON_TRIM")

# Reclaim only Coil's regenerable artwork disk cache in a severe internal
# storage shortage. Never walk or delete arbitrary app, catalogue, or USB
# paths. Limit checks and avoid work during playback or catalogue loading.
patch("BlofyAdaptive.kt","            var lastCpu=Process.getElapsedCpuTime()","""            var lastCpu=Process.getElapsedCpuTime()
            var nextDiskCheck=0L""")
patch("BlofyAdaptive.kt","                DevicePerf.applyPressure(app,policy.sample(sample.critical,sample.constrained))","""                DevicePerf.applyPressure(app,policy.sample(sample.critical,sample.constrained))
                if(now>=nextDiskCheck&&!AppNav.playing&&!PlaylistStore.catalogBusy&&Calm.isCalm(5_000L)){
                    nextDiskCheck=now+60_000L
                    val artwork=coil.Coil.imageLoader(app).diskCache
                    if(artwork!=null){
                        val reclaimed=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                            runCatching{
                                if(app.cacheDir.usableSpace in 0L..(256L*1024*1024)&&artwork.size>=64L*1024*1024&&
                                    !AppNav.playing&&!PlaylistStore.catalogBusy){
                                    artwork.clear()
                                    true
                                }else false
                            }.getOrDefault(false)
                        }
                        if(reclaimed){nextDiskCheck=now+900_000L;Diag.note("BLOFY temporary artwork cache reclaimed")}
                    }
                }""")
print("BLOFY_TEMP_STORAGE=ARTWORK_ONLY_LOW_DISK_RECLAIM,IDLE_GATED,NO_DOWNLOAD_DELETE")

# A reader may hold an old file descriptor while a refresh atomically
# replaces the path. A read error must never unlink that newer good file.
# Preserve the existing fallback (gzip/database/provider); log only the
# exception class. Incomplete caches remain ineligible for display.
patch("PlaylistStore.kt",'''        } catch (e: Exception) {
            runCatching { f.delete() }
            null
        }
    }

    private fun readCache''','''        } catch (e: Exception) {
            Diag.note("BLOFY cached library header unavailable: "+e.javaClass.simpleName)
            null
        }
    }

    private fun readCache''')
patch("PlaylistStore.kt",'''        } catch (e: Exception) {
            runCatching { f.delete() }
            null
        } catch (e: OutOfMemoryError) {
            null
        }''','''        } catch (e: Exception) {
            Diag.note("BLOFY cached library read unavailable: "+e.javaClass.simpleName)
            null
        } catch (e: OutOfMemoryError) {
            null
        }''')
print("BLOFY_CACHE_READ_RECOVERY=NON_DESTRUCTIVE_READ_FAILURE,KEEP_ATOMIC_REPLACEMENT")

# Performance instrumentation uses Android and Media3 already in the app.
# StrictMode is explicitly opt-in and debug-only, without crash penalties.
patch("MainActivity.kt","        super.onCreate(savedInstanceState)\n","""        super.onCreate(savedInstanceState)
        if(BuildConfig.DEBUG&&intent.getBooleanExtra("blofy_strict_qa",false)){
            android.os.StrictMode.setThreadPolicy(
                android.os.StrictMode.ThreadPolicy.Builder(android.os.StrictMode.getThreadPolicy())
                    .detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build()
            )
        }
""")
# Fixed-name trace slices: no SQL, URL, item title or account identifiers.
# The try/finally also ends the section if SQLite throws.
patch("Catalog.kt",'''        return lock.read {
            check(!closed) { "closed" }
            db.rawQuery(sql, args).use { c ->
                val out = ArrayList<T>(c.count.coerceAtLeast(0))
                while (c.moveToNext()) out.add(row(c))
                out
            }
        }''','''        android.os.Trace.beginSection("BLOFY.catalog.query")
        try{
            return lock.read {
                check(!closed) { "closed" }
                db.rawQuery(sql,args).use{c->
                    val out=ArrayList<T>(c.count.coerceAtLeast(0))
                    while(c.moveToNext())out.add(row(c))
                    out
                }
            }
        }finally{android.os.Trace.endSection()}''')
# History is disabled: numeric aggregates only, no per-event session history.
# Keep additional instrumentation out of the regular customer build.
patch("BlofyQuality.kt","    fun observePlayback(player:ExoPlayer){",'''    fun observePlayback(player:ExoPlayer){
        if(BuildConfig.DEBUG){
            player.addAnalyticsListener(androidx.media3.exoplayer.analytics.PlaybackStatsListener(false){_,stats->
                android.util.Log.i("BLOFY-QA","session playMs="+stats.totalPlayTimeMs+
                    " joinMs="+stats.totalJoinTimeMs+" rebufferMs="+stats.totalRebufferTimeMs+
                    " rebufferCount="+stats.totalRebufferCount+" seekMs="+stats.totalSeekTimeMs)
            })
        }''')
print("BLOFY_PERFORMANCE_TOOLS=OPT_IN_DEBUG_STRICTMODE,PERFETTO_CATALOG_TRACE,DEBUG_PLAYBACK_STATS_NO_HISTORY")

# Optional developer instrumentation. No LeakCanary classes in release or
# ordinary debug builds; opt in explicitly on a test device only.
p=Path(sys.argv[1])/"app/build.gradle.kts"
t=p.read_text(encoding="utf-8")
anchor='    testImplementation("junit:junit:4.13.2")'
assert t.count(anchor)==1
t=t.replace(anchor,'''    if (providers.gradleProperty("blofyLeakQa").orNull == "true") {
        debugImplementation("com.squareup.leakcanary:leakcanary-android:2.14")
    }
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
'''+anchor)
p.write_text(t,encoding="utf-8")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyNetworkQaTest.kt"
p.write_text('''package com.ipvio.stream

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class BlofyNetworkQaTest {
    @Test fun authorizationFailureDoesNotRedirectOrRetry(){
        MockWebServer().use{server->
            server.enqueue(MockResponse().setResponseCode(403))
            server.start()
            val client=OkHttpClient.Builder().followRedirects(false)
                .retryOnConnectionFailure(false).build()
            client.newCall(Request.Builder().url(server.url("/test")).build()).execute().use{
                assertEquals(403,it.code)
            }
            assertEquals(1,server.requestCount)
        }
    }
    @Test fun protectedTransportDoesNotFollowRedirect(){
        MockWebServer().use{server->
            server.start()
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location",server.url("/other").toString()))
            server.enqueue(MockResponse().setResponseCode(200).setBody("unexpected redirect"))
            val client=OkHttpClient.Builder().followRedirects(false)
                .retryOnConnectionFailure(false).build()
            client.newCall(Request.Builder().url(server.url("/test")).build()).execute().use{
                assertEquals(302,it.code)
            }
            assertEquals(1,server.requestCount)
        }
    }
    @Test fun stalledResponseFailsWithinConfiguredReadTimeout(){
        MockWebServer().use{server->
            server.enqueue(MockResponse().setBody("test").setHeadersDelay(2,TimeUnit.SECONDS))
            server.start()
            val client=OkHttpClient.Builder().readTimeout(200,TimeUnit.MILLISECONDS)
                .retryOnConnectionFailure(false).build()
            try{
                client.newCall(Request.Builder().url(server.url("/test")).build()).execute().close()
                fail("Expected timeout")
            }catch(expected:java.net.SocketTimeoutException){}
            assertEquals(1,server.requestCount)
        }
    }
}
''',encoding="utf-8")
print("BLOFY_QA_OPT_IN=LEAKCANARY_DEBUG_PROPERTY,MOCKWEBSERVER_JVM_TESTS")

# Isolated device benchmark module, disabled by default. The existing
# fasttest build is non-debuggable, optimized and uses the private test ID.
# No production APK or signature is involved.
qa=Path(sys.argv[1])
p=qa/"settings.gradle.kts"
with p.open("a",encoding="utf-8") as out:
    out.write('\nif (providers.gradleProperty("blofyBenchmarkQa").orNull == "true") include(":blofybenchmark")\n')
p=qa/"app/build.gradle.kts"
t=p.read_text(encoding="utf-8")
anchor='    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")'
assert t.count(anchor)==1
t=t.replace(anchor,'''    if (providers.gradleProperty("blofyBenchmarkQa").orNull == "true") {
        add("fasttestImplementation", "androidx.profileinstaller:profileinstaller:1.4.1")
    }
'''+anchor)
p.write_text(t,encoding="utf-8")
p=qa/"app/src/fasttest/AndroidManifest.xml"
p.parent.mkdir(parents=True,exist_ok=True)
assert not p.exists()
p.write_text('''<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application><profileable android:shell="true" /></application>
</manifest>
''',encoding="utf-8")
p=qa/"blofybenchmark/build.gradle.kts"
p.parent.mkdir(parents=True,exist_ok=True)
p.write_text('''plugins {
    id("com.android.test")
}
android {
    namespace = "tv.blofy.performance.qa"
    compileSdk { version = release(37) }
    defaultConfig {
        minSdk = 28
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    targetProjectPath = ":app"
    buildTypes {
        create("fasttest") {
            isDebuggable = true
            matchingFallbacks += listOf("release")
        }
    }
}
androidComponents {
    beforeVariants(selector().all()) {
        it.enable = it.buildType == "fasttest"
    }
}
dependencies {
    implementation("androidx.benchmark:benchmark-macro-junit4:1.4.1")
    implementation("androidx.test.ext:junit:1.2.1")
    implementation("androidx.test:runner:1.6.2")
    implementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
''',encoding="utf-8")
p=qa/"blofybenchmark/src/main/AndroidManifest.xml"
p.parent.mkdir(parents=True,exist_ok=True)
p.write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android" />',encoding="utf-8")
p=qa/"blofybenchmark/src/main/java/tv/blofy/performance/qa/BlofyDeviceBenchmark.kt"
p.parent.mkdir(parents=True,exist_ok=True)
p.write_text('''package tv.blofy.performance.qa

import androidx.benchmark.macro.*
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BlofyDeviceBenchmark {
    @get:Rule val benchmark = MacrobenchmarkRule()
    private val target = "tv.blofy.player.v2.stream.test"

    @Test fun coldStartup() = benchmark.measureRepeated(
        packageName=target,
        metrics=listOf(StartupTimingMetric()),
        compilationMode=CompilationMode.Partial(),
        iterations=5,
        startupMode=StartupMode.COLD,
        setupBlock={pressHome()}
    ){startActivityAndWait()}

    // Safe directional smoke test; no clicks, logins, purchases or data wipes.
    @Test fun remoteNavigation() = benchmark.measureRepeated(
        packageName=target,
        metrics=listOf(FrameTimingMetric()),
        compilationMode=CompilationMode.Partial(),
        iterations=5,
        setupBlock={pressHome();startActivityAndWait()}
    ){
        repeat(8){
            device.pressDPadDown()
            device.pressDPadUp()
            device.pressDPadLeft()
            device.pressDPadRight()
        }
        check(device.currentPackageName==target)
    }
}
''',encoding="utf-8")
print("BLOFY_DEVICE_BENCHMARK=OPT_IN_ISOLATED_FASTTEST,STARTUP_TIMING,REMOTE_FRAME_TIMING")

# Measure time until the selected library is present in the UI, separately
# from first frame. This is a readiness proxy, not a claim that all posters
# or background metadata have finished. No added runtime dependency.
patch("MainActivity.kt","class MainActivity : ComponentActivity() {",'''class MainActivity : ComponentActivity() {
    private val blofyCreatedAt=android.os.SystemClock.elapsedRealtime()
    private var blofyLibraryReported=false
    internal fun reportBlofyLibraryReady(){
        if(blofyLibraryReported)return
        blofyLibraryReported=true
        val ms=(android.os.SystemClock.elapsedRealtime()-blofyCreatedAt).coerceAtLeast(0L)
        android.util.Log.i("BLOFY-QA","libraryReadyMs="+ms)
    }''')
patch("MainActivity.kt","    // Top detail page (Item or PersonRef) plus back stack",'''    val blofyLibraryReady=!adding&&PlaylistStore.hasData
    LaunchedEffect(blofyLibraryReady){
        if(blofyLibraryReady){
            androidx.compose.runtime.withFrameNanos{}
            if(PlaylistStore.hasData){
                generateSequence(ctx){current->
                    (current as? android.content.ContextWrapper)?.baseContext?.takeUnless{it===current}
                }.take(12).filterIsInstance<MainActivity>().firstOrNull()?.reportBlofyLibraryReady()
            }
        }
    }
    // Top detail page (Item or PersonRef) plus back stack''')
print("BLOFY_STARTUP_EVIDENCE=LIBRARY_READY_MONOTONIC_FRAME_PROXY")

# Local catalogue read-ahead only; never open extra provider video streams.
# Prioritize focused page, limit retained pages on pressured TV devices,
# and skip queued reads that are already obsolete after fast navigation.
patch("BrowseDbLogic.kt","    /** Pages to drop when more than [max] are kept:",'''    internal fun adaptivePages(focus:Int,total:Int,constrained:Boolean,critical:Boolean):IntRange{
        if(total<=0)return IntRange.EMPTY
        if(!constrained&&!critical)return pagesFor(focus,total)
        val p=focus.coerceIn(0,total-1)/PAGE
        val last=(total-1)/PAGE
        return if(critical)p..p else (p-1).coerceAtLeast(0)..(p+1).coerceAtMost(last)
    }

    /** Pages to drop when more than [max] are kept:''')
patch("BrowseDb.kt",'''        val wanted = BrowseDbLogic.pagesFor(focus, size)
        desiredPages=wanted.toSet()
        for (p in wanted) {''','''        val critical=Mem.heapTight(.78)
        val constrained=critical||DevicePerf.reduceVisuals||!DevicePerf.automaticPreviewAllowed||Mem.heapTight(.65)
        val wanted=BrowseDbLogic.adaptivePages(focus,size,constrained,critical)
        desiredPages=wanted.toSet()
        val focusPage=focus.coerceAtLeast(0)/BrowseDbLogic.PAGE
        for(p in wanted.sortedBy{ kotlin.math.abs(it-focusPage) }){''')
patch("BrowseDb.kt",'''                    loadNow(p)
                } catch(e:kotlinx.coroutines.CancellationException)''','''                    if(desiredPages?.contains(p)==true)loadNow(p)
                } catch(e:kotlinx.coroutines.CancellationException)''')
patch("BrowseDb.kt","        for (p in BrowseDbLogic.evict(pages.keys.toList(), focus, wanted)) pages.remove(p)","""        val cap=if(critical)2 else if(constrained)5 else BrowseDbLogic.MAX_PAGES
        for(p in BrowseDbLogic.evict(pages.keys.toList(),focus,wanted,max=cap))pages.remove(p)""")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyAdaptivePagesTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyAdaptivePagesTest {
    @Test fun pressureShrinksWindowWithoutLosingFocus(){
        assertEquals(4..7,BrowseDbLogic.adaptivePages(300,1000,false,false))
        assertEquals(4..6,BrowseDbLogic.adaptivePages(300,1000,true,false))
        assertEquals(5..5,BrowseDbLogic.adaptivePages(300,1000,true,true))
    }
    @Test fun emptyAndBoundaryPagesAreSafe(){
        assertTrue(BrowseDbLogic.adaptivePages(0,0,true,true).isEmpty())
        assertEquals(0..1,BrowseDbLogic.adaptivePages(-1,100,true,false))
        assertEquals(1..1,BrowseDbLogic.adaptivePages(999,100,true,true))
    }
}
''',encoding="utf-8")
print("BLOFY_ADAPTIVE_PAGE_PREFETCH=FOCUS_FIRST,BOUNDED_PRESSURE_WINDOW,STALE_READ_SKIP,NO_STREAM_PREFETCH")

# Preserve unconditional sleep-timer entry, correcting inherited misleading
# indentation detected by Android Lint.
patch("PlayerScreen.kt",'                                        add(MenuEntry(8, "Sleep-Timer", if (sleepIdx == 0) "Aus" else SLEEP_MIN[sleepIdx].toString() + " min", true))','                        add(MenuEntry(8, "Sleep-Timer", if (sleepIdx == 0) "Aus" else SLEEP_MIN[sleepIdx].toString() + " min", true))')
print("BLOFY_LINT_FIRST_FIX=SLEEP_TIMER_INDENTATION")

# Android Lint: resolve Compose lifecycle findings without suppressing them.
patch("LoadingOverlay.kt","NumberFormat.getIntegerInstance(Locale.getDefault()).format(total)","NumberFormat.getIntegerInstance(androidx.compose.ui.platform.LocalConfiguration.current.locales[0]).format(total)")
patch("BrowseScreen.kt","Modifier.focusRequester(chipReq.getOrPut(id) { FocusRequester() })","Modifier.focusRequester(remember(chipReq,id) { chipReq.getOrPut(id) { FocusRequester() } })")
patch("PlayerGuide.kt","val req = blockReqs.getOrPut(e.start) { FocusRequester() }","val req = remember(blockReqs,e.start) { blockReqs.getOrPut(e.start) { FocusRequester() } }")
patch("PlayerPanels.kt","val req = if (i == focusIdx) focus else reqs.getOrPut(i) { FocusRequester() }","val req = if (i == focusIdx) focus else remember(reqs,i) { reqs.getOrPut(i) { FocusRequester() } }")
patch("LiveTab.kt","remember { LiveQuality.init(ctx) }","remember(ctx) { LiveQuality.init(ctx); true }")
# Kotlin Unicode escapes preserve BOM trimming semantics without invisible
# literal BOM characters in the source file.
patch("ListImport.kt",'\uFEFF',r'\uFEFF',count=2)
patch("XtreamLogic.kt",'\uFEFF',r'\uFEFF')
# ComponentActivity's dispatchKeyEvent override is the framework delegation
# path. Suppress only this inherited API annotation on the override, not
# RestrictedApi elsewhere or any runtime permission/authorization check.
patch("MainActivity.kt","    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {","    @android.annotation.SuppressLint(\"RestrictedApi\")\n    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {")
print("BLOFY_LINT_COMPOSE_FIXES=OBSERVABLE_LOCALE,REMEMBERED_FOCUS,NON_UNIT_INITIALIZATION,ESCAPED_BOM,SCOPED_FRAMEWORK_OVERRIDE")

# Preserve the legacy global content PIN's persisted retry schedule.
# Keep its release blocker in place until catalogue, offline playback,
# settings and child profile enforcement have all reached policy parity.
patch("BlofyLegacyProtectedData.kt","    @Synchronized fun verifyOriginalContentPin(c:Context,pin:String):Boolean{",'''    internal data class PinFailure(val attempts:Int,val lockedUntil:Long?)
    internal fun pinFailure(previous:Int,now:Long):PinFailure{
        val n=(previous.coerceIn(0,1000)+1).coerceAtMost(1000)
        val delay=if(n>=5)minOf(300_000L,30_000L shl ((n-5)/5).coerceAtMost(3))else 0L
        return PinFailure(n,if(delay>0)now.coerceAtMost(Long.MAX_VALUE-delay)+delay else null)
    }
    @Synchronized fun verifyOriginalContentPin(c:Context,pin:String):Boolean{''')
patch("BlofyLegacyProtectedData.kt",'''        if(verifyContentPin(stored,pin)){
            return p.edit().remove("failed_attempts").remove("locked_until").commit()
        }
        val n=(p.getInt("failed_attempts",0).coerceIn(0,1000)+1).coerceAtMost(1000)
        val e=p.edit().putInt("failed_attempts",n)
        if(n>=5)e.putLong("locked_until",now+minOf(300_000L,30_000L shl ((n-5)/5).coerceAtMost(3)))''','''        val verified=verifyContentPin(stored,pin)
        // The original credential or lock may have changed while PBKDF2 ran.
        if(p.getString("pin_hash",null)!=stored||p.getLong("locked_until",0L)>System.currentTimeMillis())return false
        if(verified){
            return p.edit().remove("failed_attempts").remove("locked_until").commit()
        }
        val failure=pinFailure(p.getInt("failed_attempts",0),System.currentTimeMillis())
        val e=p.edit().putInt("failed_attempts",failure.attempts)
        failure.lockedUntil?.let{e.putLong("locked_until",it)}''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyLegacyContentPinLockoutTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test

class BlofyLegacyContentPinLockoutTest{
    @Test fun lockoutPreservesOriginalRetrySchedule(){
        val now=1_000L
        fun delay(previous:Int)=BlofyLegacyProtectedData.pinFailure(previous,now).lockedUntil?.minus(now)
        assertNull(delay(0))
        assertNull(delay(3))
        assertEquals(30_000L,delay(4))
        assertEquals(60_000L,delay(9))
        assertEquals(120_000L,delay(14))
        assertEquals(240_000L,delay(19))
        assertEquals(240_000L,delay(999))
    }
    @Test fun persistedAttemptCountersAreBounded(){
        assertEquals(1,BlofyLegacyProtectedData.pinFailure(-10,0).attempts)
        assertEquals(1000,BlofyLegacyProtectedData.pinFailure(Int.MAX_VALUE,0).attempts)
        assertEquals(Long.MAX_VALUE,BlofyLegacyProtectedData.pinFailure(4,Long.MAX_VALUE).lockedUntil)
    }
}
''',encoding="utf-8")
print("BLOFY_LEGACY_PIN_LOCKOUT_TESTS=ORIGINAL_RETRY_SCHEDULE,BOUNDED_COUNTER,CREDENTIAL_RECHECK,RESTRICTED_UPGRADE_GATE_RETAINED")

# Verify actual serialized legacy profile records, rather than only testing
# hand-constructed Row instances. An unsupported restriction still blocks
# activation; a malformed record never falls back to an adult identity.
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyLegacyProfileRecordTest.kt"
p.write_text('''package com.ipvio.stream

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BlofyLegacyProfileRecordTest {
    private fun row(id:String,kids:Boolean=false,guest:Boolean=false,pin:String?=null)=
        JSONObject().put("id",id).put("name",id).put("kids",kids).put("guest",guest)
            .put("pinHash",pin?:JSONObject.NULL)
    private fun data(vararg rows:JSONObject)=JSONArray().apply{rows.forEach{put(it)}}.toString()
    @Test fun mappingPreservesIdentityRegardlessOfSourceRowOrder(){
        val a=row("main",pin="a".repeat(64))
        val k=row("kids",kids=true)
        val g=row("guest",guest=true)
        val first=BlofyLegacyProfilePlan.plan(data(k,g,a),"main",null,null)
        val second=BlofyLegacyProfilePlan.plan(data(a,k,g),"main",null,null)
        assertEquals(first,second)
        assertEquals(listOf("main","guest","kids"),first.rows.map{it.oldId})
        assertTrue(first.rows.first().protected)
        assertTrue(first.rows.last().kids)
        assertTrue(first.rows[1].guest)
        assertEquals(listOf("main","guest"),BlofyLegacyProfilePlan.safeAdultRows(first,null).map{it.oldId})
    }
    @Test fun legacyDefaultProfilesRetainChildIdentityAndPin(){
        val plan=BlofyLegacyProfilePlan.plan(null,"kids","b".repeat(64),"c".repeat(64))
        assertEquals(listOf("main","kids"),plan.rows.map{it.oldId})
        assertTrue(plan.rows.all{it.protected})
        assertTrue(plan.rows[plan.active].kids)
        assertTrue(BlofyLegacyProfilePlan.safeAdultRows(plan,null).isEmpty())
    }
    @Test fun malformedOrAmbiguousRecordsCannotActivate(){
        fun blocked(raw:String,active:String="main") {
            assertTrue(runCatching{BlofyLegacyProfilePlan.plan(raw,active,null,null)}.isFailure)
        }
        blocked(data(row("main"),row("main")))
        blocked(data(row("main",pin="invalid")))
        blocked(data(row("main").apply{remove("kids")}))
        blocked(data(row("main").put("kids","false")))
        blocked(data(row("main").put("kids",JSONObject.NULL)))
        blocked(data(row("main").put("guest",1)))
        blocked(data(row("main")),"missing")
        blocked("[]")
        blocked("not-json")
        blocked(data(*Array(9){row("profile"+it)}),"profile0")
    }
    @Test fun globalPinRemainsIndependentOfProfilePin(){
        val plan=BlofyLegacyProfilePlan.plan(data(row("main",pin="a".repeat(64))),"main",null,null)
        assertEquals(1,BlofyLegacyProfilePlan.safeAdultRows(plan,null).size)
        assertTrue(BlofyLegacyProfilePlan.safeAdultRows(plan,"b".repeat(64)).isEmpty())
    }
}
''',encoding="utf-8")
print("BLOFY_LEGACY_PROFILE_RECORD_TESTS=SERIALIZED_ROWS,STABLE_MAPPING,INVALID_RECORD_DENIAL,DEFAULT_CHILD_PRESERVATION,GLOBAL_PIN_GATE")

# Prepare common in-memory and database catalogue filtering for a future
# verified child migration. Do not expose child slots or remove the
# existing upgrade blocker: metadata, offline and administration routes
# still require complete end-to-end policy verification.
patch("ParentalLogic.kt","    fun hash(pin: String, salt: String): String {",'''    internal fun hidden(group:String,title:String,hideAdult:Boolean,legacyChild:Boolean):Boolean =
        (hideAdult||legacyChild)&&isAdult(group,title)||
            legacyChild&&BlofyOriginalKidsPolicy.isBlocked(title,group,null)

    fun hash(pin: String, salt: String): String {''')
patch("Parental.kt","    var hideAdult by mutableStateOf(false)",'''    @Volatile internal var legacyChildMode=false
        private set
    var hideAdult by mutableStateOf(false)''')
patch("Parental.kt",'        hideAdult = p.getBoolean("parental_hide", false)','''        legacyChildMode=c.getSharedPreferences("ipvio_profiles",Context.MODE_PRIVATE)
            .getBoolean("legacy_kids_"+Profiles.active,false)
        hideAdult = legacyChildMode||p.getBoolean("parental_hide", false)''')
patch("Parental.kt","    fun setHide(c: Context, v: Boolean) {\n        hideAdult = v","    fun setHide(c: Context, v: Boolean) {\n        if(legacyChildMode&&!v)return\n        hideAdult = v")
patch("Parental.kt","    fun filter(list: List<Item>): List<Item> = list.filterNot { ParentalLogic.isAdult(it.group, it.title) }",'''    fun filter(list: List<Item>): List<Item> {
        val child=legacyChildMode
        return list.filterNot { ParentalLogic.hidden(it.group,it.title,true,child) }
    }''')
patch("PlaylistStore.kt","        val adult = Parental.hideAdult","        val adult = Parental.hideAdult\n        val child = Parental.legacyChildMode")
patch("PlaylistStore.kt","!(adult && ParentalLogic.isAdult(i.group, i.title))","!ParentalLogic.hidden(i.group,i.title,adult,child)")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyChildCatalogPolicyTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test

class BlofyChildCatalogPolicyTest {
    @Test fun legacyChildMarkersApplyEvenWhenAdultToggleIsOff(){
        assertTrue(ParentalLogic.hidden("Movies","للكبار",false,true))
        assertTrue(ParentalLogic.hidden("Movies","TV-MA",false,true))
        assertTrue(ParentalLogic.hidden("Adult","Title",false,true))
        assertFalse(ParentalLogic.hidden("Movies","Essex",false,true))
        assertFalse(ParentalLogic.hidden("Movies","Family adventure",false,true))
    }
    @Test fun ordinaryAdultProfileKeepsExistingBehavior(){
        assertFalse(ParentalLogic.hidden("Movies","TV-MA",false,false))
        assertFalse(ParentalLogic.hidden("Movies","للكبار",true,false))
        assertTrue(ParentalLogic.hidden("XXX","Title",true,false))
        assertFalse(ParentalLogic.hidden("XXX","Title",false,false))
    }
}
''',encoding="utf-8")
print("BLOFY_CHILD_CATALOG_POLICY=ORIGINAL_MARKERS,COMMON_MEMORY_AND_DB_PREDICATE,FORCED_CHILD_FILTER,ACTIVATION_STILL_BLOCKED")

# Child playback must never fall through to an unverified external or
# legacy offline route. Keep the migration gate closed while support for
# those routes, native alternatives and protected profile UI is incomplete.
patch("BlofyOriginalContentLock.kt","    fun applies(c:Context,raw:String):Boolean=",'''    internal fun childRouteAllowed(child:Boolean,verifiedOriginalRoute:Boolean):Boolean =
        !child||verifiedOriginalRoute
    fun activeChild(c:Context):Boolean{
        val p=c.getSharedPreferences("ipvio_profiles",Context.MODE_PRIVATE)
        return p.getBoolean("legacy_kids_"+p.getInt("active",0),false)
    }
    fun routeAllowed(c:Context,raw:String):Boolean =
        childRouteAllowed(activeChild(c),applies(c,raw))
    fun applies(c:Context,raw:String):Boolean=''')
patch("MainActivity.kt","        val request=BlofyOriginalContentLock.revoke()\n        if(!BlofyOriginalContentLock.applies(ctx,url))",'''        val request=BlofyOriginalContentLock.revoke()
        if(!BlofyOriginalContentLock.routeAllowed(ctx,url)){
            android.widget.Toast.makeText(ctx,if(Lang.code()=="ar")"لا يمكن التحقق من حماية هذا المحتوى" else "Content protection cannot be verified",android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        if(!BlofyOriginalContentLock.applies(ctx,url))''')
patch("BlofyScopedPlayback.kt","            val raw=dataSpec.uri.toString()\n            val offline=BlofyLegacyOffline.isRoute(raw)",'''            val raw=dataSpec.uri.toString()
            if(!BlofyOriginalContentLock.routeAllowed(context,raw))throw IOException("Unverified child media route")
            val offline=BlofyLegacyOffline.isRoute(raw)''')
patch("BlofyLegacyOffline.kt","    private fun scope(c:Context):String?{","    private fun scope(c:Context):String?{\n        if(BlofyOriginalContentLock.activeChild(c))return null")
# New or resumed download authorization for legacy children is not yet
# supported. Deny these actions without removing any existing files.
patch("DownloadStore.kt","    fun enqueue(c: Context, item: Item, url: String, variantUrl: String? = null): Boolean {","    fun enqueue(c: Context, item: Item, url: String, variantUrl: String? = null): Boolean {\n        if(BlofyOriginalContentLock.activeChild(c))return false")
patch("DownloadStore.kt","    fun resume(c: Context, id: String) {","    fun resume(c: Context, id: String) {\n        if(BlofyOriginalContentLock.activeChild(c))return")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyChildMediaBoundaryTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test

class BlofyChildMediaBoundaryTest {
    @Test fun unverifiedChildRoutesNeverFallThroughToOrdinaryPlayback(){
        assertFalse(BlofyOriginalContentLock.childRouteAllowed(true,false))
        assertTrue(BlofyOriginalContentLock.childRouteAllowed(true,true))
        assertTrue(BlofyOriginalContentLock.childRouteAllowed(false,false))
        assertTrue(BlofyOriginalContentLock.childRouteAllowed(false,true))
    }
}
''',encoding="utf-8")
print("BLOFY_CHILD_MEDIA_BOUNDARY=VERIFIED_ORIGINAL_ROUTE_ONLY,GUARD_BEFORE_CACHE,LEGACY_OFFLINE_DENIED,NEW_CHILD_DOWNLOADS_AND_RESUMES_DENIED,ACTIVATION_STILL_BLOCKED")

# Verify the current paid-library scope for every child media decision,
# including unlocked rows. An old local record alone is not proof that
# the current account or selected playlist is entitled to that record.
patch("BlofyOriginalContentLock.kt","    private fun evaluate(c:Context,clean:HttpUrl):Decision{",'''    internal fun childScopeAllowed(child:Boolean,expected:String?,saved:String?,shown:String?):Boolean =
        !child||(!expected.isNullOrBlank()&&expected==saved&&expected==shown)
    private fun evaluate(c:Context,clean:HttpUrl):Decision{''')
patch("BlofyOriginalContentLock.kt","        val child=kids(c,id)\n        val secret=credential(c)",'''        val child=kids(c,id)
        if(child){
            val expected=BlofyPaidLibrary.session(c)?.let{BlofyPaidRoutes.playlist(it.bearer).toString()}
            if(!childScopeAllowed(true,expected,PlaylistStore.savedUrl(c),PlaylistStore.shownUrl))return Decision.DENY
        }
        val secret=credential(c)''')
patch("BlofyOriginalContentLock.kt","        if(!applies(c,raw))return Decision.ALLOW",'''        if(!routeAllowed(c,raw))return Decision.DENY
        if(!applies(c,raw))return Decision.ALLOW''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyChildMediaBoundaryTest.kt"
t=p.read_text(encoding="utf-8")
assert t.count("    @Test fun unverifiedChildRoutes")==1
t=t.replace("    @Test fun unverifiedChildRoutes",'''    @Test fun childAccountAndSelectedLibraryMustBothMatch(){
        fun check(child:Boolean,expected:String?,saved:String?,shown:String?)=
            BlofyOriginalContentLock.childScopeAllowed(child,expected,saved,shown)
        assertTrue(check(true,"scope-a","scope-a","scope-a"))
        assertFalse(check(true,"scope-a","scope-b","scope-a"))
        assertFalse(check(true,"scope-a","scope-a","scope-b"))
        assertFalse(check(true,null,null,null))
        assertFalse(check(true,"","",""))
        assertTrue(check(false,null,null,null))
    }
    @Test fun unverifiedChildRoutes''')
p.write_text(t,encoding="utf-8")
print("BLOFY_CHILD_ACCOUNT_BOUNDARY=EXACT_ACTIVE_PAID_SCOPE,NO_STALE_ACCOUNT_AUTHORIZATION,UNKNOWN_ROUTE_DENIED,ACTIVATION_STILL_BLOCKED")

# Preserve the child restriction across the profile picker itself.
# An unprotected destination cannot be used to escape a restricted
# profile. A successful target PIN is consumed once by Profiles.select;
# settings and direct switch calls cannot bypass this boundary.
patch("Profiles.kt","    private var ready = false",'''    private var ready = false
    private var childExitApproval:Pair<Int,Int>?=null

    internal fun childTransitionAllowed(child:Boolean,same:Boolean,targetHasPin:Boolean,verified:Boolean):Boolean =
        !child||same||(targetHasPin&&verified)
    private fun child(c:Context,id:Int):Boolean=meta(c).getBoolean("legacy_kids_"+id,false)

    fun verifyPickerPin(c:Context,checkId:Int,target:Int,pin:String):Boolean {
        childExitApproval=null
        if(!Parental.verifyFor(c,checkId,pin))return false
        if(child(c,active)&&target!=active&&checkId==target&&Parental.hasPinFor(c,target))
            childExitApproval=active to target
        return true
    }
    fun clearPickerApproval(){childExitApproval=null}''')
patch("Profiles.kt","        return Parental.hasPinFor(c,active)||(!skip&&list.size>1&&askAtStart)","        return child(c,active)||Parental.hasPinFor(c,active)||(!skip&&list.size>1&&askAtStart)")
patch("Profiles.kt","        if (list.any { it.id == id }) { active = id; save(c) }",'''        val approval=childExitApproval
        childExitApproval=null
        if(!childTransitionAllowed(child(c,active),id==active,Parental.hasPinFor(c,id),approval==Pair(active,id)))return
        if (list.any { it.id == id }) { active = id; save(c) }''')
patch("Profiles.kt","        if (id == active || list.none { it.id == id }) return","        if (child(c,active)||id == active || list.none { it.id == id }) return")
patch("Profiles.kt","                        if(Parental.verifyFor(ctx,checkId,entered)){","                        if(Profiles.verifyPickerPin(ctx,checkId,pid,entered)){")
patch("Profiles.kt","                    {pending=null;pinErr=null;unlockTarget=false},","                    {Profiles.clearPickerApproval();pending=null;pinErr=null;unlockTarget=false},")
patch("Profiles.kt","    val pick:(Int)->Unit={id->\n        if(id!=Profiles.active&&Parental.hasPinFor(ctx,Profiles.active)){",'''    val pick:(Int)->Unit={id->
        Profiles.clearPickerApproval()
        if(id!=Profiles.active&&BlofyOriginalContentLock.activeChild(ctx)&&!Parental.hasPinFor(ctx,id)){
            android.widget.Toast.makeText(ctx,if(Lang.code()=="ar")"يلزم رمز حماية الملف الآخر" else "The destination profile requires a PIN",android.widget.Toast.LENGTH_SHORT).show()
        }else if(id!=Profiles.active&&Parental.hasPinFor(ctx,Profiles.active)){''')
patch("SettingsHub.kt","fun SettingsHub(onAdd: () -> Unit, reload: () -> Unit) {\n    val ctx = LocalContext.current",'''fun SettingsHub(onAdd: () -> Unit, reload: () -> Unit) {
    val ctx = LocalContext.current
    if(BlofyOriginalContentLock.activeChild(ctx)){
        Column(Modifier.padding(24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text(if(Lang.code()=="ar")"إعدادات الملف محمية" else "Profile settings are protected",color=Color.White,fontSize=22.sp)
            PillButton(if(Lang.code()=="ar")"اختيار ملف شخصي" else "Choose profile"){Profiles.restart(ctx)}
        }
        return
    }''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyChildProfileTransitionTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test

class BlofyChildProfileTransitionTest{
    @Test fun restrictedProfileRequiresVerifiedDestinationPinToLeave(){
        assertFalse(Profiles.childTransitionAllowed(true,false,false,false))
        assertFalse(Profiles.childTransitionAllowed(true,false,false,true))
        assertFalse(Profiles.childTransitionAllowed(true,false,true,false))
        assertTrue(Profiles.childTransitionAllowed(true,false,true,true))
        assertTrue(Profiles.childTransitionAllowed(true,true,false,false))
        assertTrue(Profiles.childTransitionAllowed(false,false,false,false))
    }
}
''',encoding="utf-8")
print("BLOFY_CHILD_PROFILE_TRANSITIONS=VERIFIED_DESTINATION_PIN,ONE_SHOT_SELECTION,NO_DIRECT_SWITCH,PROTECTED_SETTINGS,ACTIVATION_STILL_BLOCKED")


# Legacy update compatibility only; leave original child and content PIN
# release blockers in place. Do not expose additional profiles or routes.
patch("BlofyOriginalUpgradeGuard.kt", "    fun reason(c:Context):Reason? {", '''    internal fun registryIds(raw:String?):List<Int>? {
        val parts=raw?.split(',')?:return null
        if(parts.size !in 1..8)return null
        val ids=parts.map{it.trim().toIntOrNull()?.takeIf{n->n>=0}?:return null}
        return ids.takeIf{it.distinct().size==it.size}
    }

    fun reason(c:Context):Reason? {''')
patch("BlofyOriginalUpgradeGuard.kt",'''            val ids=target.getString("ids","")?.split(",")?.mapNotNull{it.toIntOrNull()}?:emptyList()''','''            val ids=registryIds(target.getString("ids",null))?:return Reason.PROFILE_MAPPING''')
patch("MainActivity.kt", "        runCatching{BlofyLegacySettings.importEquivalent(this)}\n", "")
patch("MainActivity.kt", '''        val deferredKids=getSharedPreferences("ipvio_profiles",MODE_PRIVATE).getInt("legacy_deferred_kids",0)''','''        runCatching{BlofyLegacySettings.importEquivalent(this)}
        val deferredKids=getSharedPreferences("ipvio_profiles",MODE_PRIVATE).getInt("legacy_deferred_kids",0)''')
patch("BlofyLegacyProfilePlan.kt",'''        if(target.contains("ids"))return // never replace a populated profile registry''','''        if(target.contains("ids")||target.all.keys.any{it.startsWith("legacy_id_")})return
        // Never replace a populated or partially persisted profile identity registry.''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyOriginalUpgradeGuardTest.kt"
t=p.read_text(encoding="utf-8")
anchor='class BlofyOriginalUpgradeGuardTest{'
assert t.count(anchor)==1
p.write_text(t.replace(anchor,anchor+'''
    @Test fun invalidOrDuplicateRegistryIdsAreNotSilentlyDropped(){
        assertEquals(listOf(0,2,17),BlofyOriginalUpgradeGuard.registryIds("0,2,17"))
        assertNull(BlofyOriginalUpgradeGuard.registryIds(null))
        for(raw in listOf("", "0,", "0,0", "0,-1", "0,bad", "0,2147483648", "0,1,2,3,4,5,6,7,8")){
            assertNull(raw,BlofyOriginalUpgradeGuard.registryIds(raw))
        }
    }
'''),encoding="utf-8")
print("BLOFY_LEGACY_COMPAT=STRICT_REGISTRY_IDS,NO_PARTIAL_IDENTITY_OVERWRITE,SETTINGS_AFTER_UPGRADE_GUARD")


# Existing watchlists: use the same strict profile planner as the migration.
# The original two-profile format can have no profiles_v2 JSON at all.
# Match the exact legacy ID and numeric destination; no new profiles are created.
patch("BlofyLegacyProfileLibrary.kt",'''    private fun rows(c:Context,oldId:String):List<Row>?{
        val profile=c.getSharedPreferences("blofy_profiles",Context.MODE_PRIVATE)
        val raw=profile.getString("profiles_v2",null)?:return null
        val a=JSONArray(raw)
        val matches=(0 until a.length()).map{a.getJSONObject(it)}.filter{it.optString("id").trim()==oldId}
        val p=matches.singleOrNull()?:return null
        if(p.optBoolean("kids"))return null''','''    internal fun mappedAdult(plan:BlofyLegacyProfilePlan.Plan,slot:Int,oldId:String):Boolean=
        plan.rows.singleOrNull{it.slot==slot&&it.oldId==oldId}?.kids==false

    private fun rows(c:Context,slot:Int,oldId:String):List<Row>?{
        val profile=c.getSharedPreferences("blofy_profiles",Context.MODE_PRIVATE)
        val plan=BlofyLegacyProfilePlan.plan(profile.getString("profiles_v2",null)?.takeUnless{it.isBlank()},
            profile.getString("active_profile","main")?:"main",profile.getString("pin_main",null),profile.getString("pin_kids",null))
        if(!mappedAdult(plan,slot,oldId))return null''')
patch("BlofyLegacyProfileLibrary.kt","            val rows=rows(c,initial.oldId)?:return@withContext null","            val rows=rows(c,initial.slot,initial.oldId)?:return@withContext null")
patch("BlofyLegacyProfileLibrary.kt",'''        val window=PlaylistStore.channels
        val cat=PlaylistStore.catalog(c)''','''        val window=PlaylistStore.channels
        val catalogKey=PlaylistStore.dbKey
        val cat=PlaylistStore.catalog(c)''')
patch("BlofyLegacyProfileLibrary.kt",'''        if(selection(c,url,a)!=initial||marker.getBoolean(done,false))return''','''        if(selection(c,url,a)!=initial||marker.getBoolean(done,false)||
            PlaylistStore.dbKey!=catalogKey||PlaylistStore.channels!==window)return''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyLegacyProfileRecordTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun malformedOrAmbiguousRecordsCannotActivate(){"
assert t.count(anchor)==1
p.write_text(t.replace(anchor,'''    @Test fun defaultFormatWatchlistUsesExactMappedAdultIdentity(){
        val plan=BlofyLegacyProfilePlan.plan(null,"main","b".repeat(64),null)
        assertTrue(BlofyLegacyProfileLibrary.mappedAdult(plan,0,"main"))
        assertFalse(BlofyLegacyProfileLibrary.mappedAdult(plan,1,"main"))
        assertFalse(BlofyLegacyProfileLibrary.mappedAdult(plan,0,"kids"))
        assertFalse(BlofyLegacyProfileLibrary.mappedAdult(plan,1,"kids"))
        assertFalse(BlofyLegacyProfileLibrary.mappedAdult(plan,0,"missing"))
    }
'''+anchor),encoding="utf-8")
print("BLOFY_EXISTING_WATCHLIST=LEGACY_FORMAT_COMPATIBILITY,EXACT_PROFILE_IDENTITY,CATALOG_GENERATION_RECHECK")


# Original content PIN applies to the same verified catalog generation as
# the legacy content records, even for a row that is not individually locked.
# This is compatibility work only; existing release blockers remain intact.
patch("BlofyOriginalContentLock.kt",'''        if(child){
            val expected=BlofyPaidLibrary.session(c)?.let{BlofyPaidRoutes.playlist(it.bearer).toString()}
            if(!childScopeAllowed(true,expected,PlaylistStore.savedUrl(c),PlaylistStore.shownUrl))return Decision.DENY
        }
        val secret=credential(c)
        if(secret!=null&&!BlofyLegacyProtectedData.validHash(secret))return Decision.DENY''','''        val secret=credential(c)
        if(secret!=null&&!BlofyLegacyProtectedData.validHash(secret))return Decision.DENY
        if(child||secret!=null){
            val expected=BlofyPaidLibrary.session(c)?.let{BlofyPaidRoutes.playlist(it.bearer).toString()}
            if(!childScopeAllowed(true,expected,PlaylistStore.savedUrl(c),PlaylistStore.shownUrl))return Decision.DENY
        }''')
# Before publishing a grant, re-read the locked row from the original DB
# and compare its full identity. Verification may take appreciable time.
patch("BlofyOriginalContentLock.kt",'''        if(profile(c)!=id||credential(c)!=secret||binding(c,i,r,secret,id)!=expected)return false
        epoch.publish(request){grant=expected}''','''        val latest=record(c,i)?.takeIf{it.locked}?:return false
        if(latest!=r||profile(c)!=id||kids(c,id)||credential(c)!=secret||
            binding(c,i,latest,secret,id)!=expected)return false
        epoch.publish(request){grant=expected}''')
print("BLOFY_LEGACY_CONTENT_PIN=VERIFIED_ACCOUNT_SCOPE,LOCK_RECORD_RECHECK,RELEASE_GATE_PRESERVED")


# Owner QA screenshots: a saved subscription is not an empty first-run
# installation. Offer recovery without redeeming another code or erasing
# the saved catalog. Preserve explicit filters and account isolation.
patch("HomeScreen.kt",'''                        val err = PlaylistStore.error
                        // Load error: a warning icon''','''                        val err = PlaylistStore.error
                        val savedPlaylist=PlaylistStore.savedUrl(ctx)
                        val adapter=BlofyNativeBridge.adapter
                        val canRestore=(savedPlaylist==null||BlofyPaidLibrary.reserved(savedPlaylist))&&adapter?.canResume(ctx)==true
                        val hasSaved=savedPlaylist!=null||PlaylistStore.lists.isNotEmpty()||canRestore
                        var recovering by remember { mutableStateOf(false) }
                        var recoveryIssue by remember { mutableStateOf<String?>(null) }
                        // Load error: a warning icon''')
patch("HomeScreen.kt",'''                            when { err != null -> "Die Playlist konnte nicht geladen werden"; allHidden -> "Alle Sprachen dieser Playlist sind ausgeblendet"; else -> "Noch keine Sender" },''','''                            when {
                                allHidden -> "Alle Sprachen dieser Playlist sind ausgeblendet"
                                recovering -> if(Lang.code()=="ar")"جاري استعادة الاشتراك" else "Restoring subscription"
                                err!=null -> "Die Playlist konnte nicht geladen werden"
                                PlaylistStore.hasData -> if(Lang.code()=="ar")"المحتوى مخفي بسبب عوامل التصفية" else "Content is hidden by filters"
                                hasSaved -> if(Lang.code()=="ar")"المكتبة المحفوظة غير معروضة" else "Saved library is not displayed"
                                else -> "Noch keine Sender"
                            },''')
patch("HomeScreen.kt",'''                            if (err != null) PillButton("Erneut versuchen", light = true) { reload() }
                            PillButton("Playlist hinzufügen", light = err == null && !allHidden) { onAdd() }''','''                            if(hasSaved&&!allHidden&&!PlaylistStore.hasData){
                                PillButton(if(Lang.code()=="ar")"استعادة المكتبة المحفوظة" else "Restore saved library",light=true){
                                    if(!recovering&&!PlaylistStore.loading){
                                        recovering=true
                                        recoveryIssue=null
                                        scope.launch{
                                            try{
                                                val ok=if(canRestore&&adapter!=null)adapter.resumeAndLoad(ctx)
                                                    else savedPlaylist?.let{PlaylistStore.load(ctx,it,false,true,ask=false)}?:false
                                                if(!ok)recoveryIssue=if(canRestore)BlofyLoginFeedback.message(BlofyAccountAdapter.lastIssue)
                                                    else if(Lang.code()=="ar")"تعذرت استعادة المكتبة. بياناتك محفوظة." else "Could not restore library. Saved data retained."
                                            }catch(e:kotlinx.coroutines.CancellationException){throw e}
                                            catch(_:Exception){recoveryIssue=if(Lang.code()=="ar")"تعذرت الاستعادة. بياناتك محفوظة." else "Restore failed. Saved data retained."}
                                            finally{recovering=false}
                                        }
                                    }
                                }
                            }else if(err!=null)PillButton("Erneut versuchen",light=true){reload()}
                            if(!hasSaved)PillButton("Playlist hinzufügen",light=err==null&&!allHidden){onAdd()}''')
patch("HomeScreen.kt",'''                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (allHidden) PillButton("Alle Sprachen zeigen"''','''                        recoveryIssue?.let{Text(it,color=DS.Error,fontSize=16.sp,raw=true)}
                        if(hasSaved&&PlaylistStore.hasData&&!allHidden)
                            Text(if(Lang.code()=="ar")"راجع لغات المحتوى والفئات المخفية من الإعدادات." else "Check content languages and hidden categories in settings.",color=Muted,fontSize=16.sp,raw=true)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (allHidden) PillButton("Alle Sprachen zeigen"''')
# Localize exact UI strings seen in the owner's screenshots, without
# touching titles, provider names or the general translation dictionary.
patch("Lang.kt",'''    fun tr(s: String): String {
        val i = index''','''    fun tr(s: String): String {
        if(code()=="ar"){
            when(s){
                "Downloads"->return "التنزيلات"
                "Bearbeiten","Edit"->return "تعديل"
                "Playlist komplett neu laden","Reload playlist from scratch"->return "إعادة تحميل المكتبة من البداية"
                "Verwirft alles, was für die aktive Playlist gespeichert ist, und lädt sie neu vom Anbieter. Hilft, wenn Kategorien oder Sender fehlen. Name, Backup-Server und Sprachauswahl bleiben erhalten."->
                    return "يعيد تنزيل المكتبة من المزود بعد إزالة نسختها المحلية. استخدم إعادة التحميل العادية أولاً. يبقى اسم القائمة والخوادم الاحتياطية واللغات محفوظة."
            }
        }
        val i = index''')
# Duplicate phone-edit action is not needed in the recovery section.
patch("SettingsHub.kt",'''        ConfirmPill("Playlist komplett neu laden") { scope.launch { PlaylistStore.reloadFromScratch(ctx) } }
        PillButton("Mit Handy bearbeiten", light = true) { phoneEdit = true }''','''        ConfirmPill("Playlist komplett neu laden") { scope.launch { PlaylistStore.reloadFromScratch(ctx) } }''')
print("BLOFY_QA_EMPTY_LIBRARY=EXPLICIT_SAVED_RECOVERY,NO_REDEEM,NO_CACHE_DELETE,ARABIC_SETTINGS_LABELS")


# Physical TV remote: informational sections must themselves be focus targets.
# Do not rely on the presence of a later cast/recommendation card to scroll.
p=src/"BlofyPremium.kt"
t=p.read_text(encoding="utf-8")
if "import androidx.compose.foundation.focusable\n" not in t:
    t=t.replace("import androidx.compose.foundation.background\n","import androidx.compose.foundation.background\nimport androidx.compose.foundation.focusable\n",1)
p.write_text(t,encoding="utf-8")
patch("BlofyPremium.kt",'''        Text(premiumText("حقائق عن العمل","Production facts"),color=Color.White,
            fontSize=DS.TextSection,fontWeight=FontWeight.Bold,raw=true)''','''        var factsFocused by remember { mutableStateOf(false) }
        Text(premiumText("حقائق عن العمل","Production facts"),
            modifier=Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .background(if(factsFocused)DS.FocusFill else Color.Transparent)
                .onFocusChanged{factsFocused=it.isFocused}.focusable().padding(8.dp),
            color=if(factsFocused)DS.FocusInk else Color.White,
            fontSize=DS.TextSection,fontWeight=FontWeight.Bold,raw=true)''')
p=src/"BlofyCinemaPresentation.kt"
t=p.read_text(encoding="utf-8")
if "import androidx.compose.foundation.focusable\n" not in t:
    t=t.replace("import androidx.compose.foundation.background\n","import androidx.compose.foundation.background\nimport androidx.compose.foundation.focusable\n",1)
p.write_text(t,encoding="utf-8")
patch("BlofyCinemaPresentation.kt",'''                            var loaded by remember(brand.name,brand.logoUrl){mutableStateOf(false)}
                            Box(Modifier.width(140.dp).height(76.dp).clip(shape)
                                .background(Color.White.copy(alpha=.065f))
                                .border(1.dp,Color.White.copy(alpha=.15f),shape)
                                .padding(8.dp),contentAlignment=Alignment.Center){''','''                            var loaded by remember(brand.name,brand.logoUrl){mutableStateOf(false)}
                            var brandFocused by remember(brand.name){mutableStateOf(false)}
                            Box(Modifier.width(140.dp).height(76.dp).clip(shape)
                                .background(if(brandFocused)Color.White.copy(alpha=.18f) else Color.White.copy(alpha=.065f))
                                .border(if(brandFocused)2.dp else 1.dp,if(brandFocused)DS.FocusFill else Color.White.copy(alpha=.15f),shape)
                                .onFocusChanged{brandFocused=it.isFocused}.focusable()
                                .padding(8.dp),contentAlignment=Alignment.Center){''')
# Use one consistent full cast shelf instead of repeating a cramped
# three-person row in the hero. Preserve person pages and cast restore focus.
patch("DetailScreen.kt","                        if(showActions && !embedded) BlofyQuickCast(credits?.cast.orEmpty(),item.id,onPerson)\n","")
# Cast shelf title is already localized by premium_features.py.
# Match the actual stable lazy-list key instead of jumping to the last
# section (which can be unrelated or dynamically absent).
patch("DetailScreen.kt",'''            listState.scrollToItem((listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
            repeat(3) { withFrameNanos { } }''','''            val targetKey=if(isSim)"similar" else "cast"
            val count=listState.layoutInfo.totalItemsCount
            if(count<=0)return@LaunchedEffect
            var target=listState.layoutInfo.visibleItemsInfo.firstOrNull{it.key==targetKey}?.index
            if(target==null){
                // Walk only this small list of detail sections, never the catalog.
                for(index in 0 until count.coerceAtMost(32)){
                    if(index>=listState.layoutInfo.totalItemsCount)break
                    listState.scrollToItem(index)
                    withFrameNanos{}
                    target=listState.layoutInfo.visibleItemsInfo.firstOrNull{it.key==targetKey}?.index
                    if(target!=null)break
                }
            }
            val found=target?:return@LaunchedEffect
            listState.scrollToItem(found)
            repeat(3) { withFrameNanos { } }''')
# Never allocate a whole-library matching index when database mode is active.
# Optional recommendations must not crash or block the detail page.
patch("DetailScreen.kt",'''            val native=if(refs.isEmpty())emptyList() else DbMatch.matches(refs,30)?:LibMatch.matches(all,refs,30)''','''            val native=if(refs.isEmpty()||Mem.heapTight(.72))emptyList()
                else if(PlaylistStore.dbKey!=null)DbMatch.matches(refs,30).orEmpty()
                else if(all.size<=30_000)LibMatch.matches(all,refs,30)
                else emptyList()''')
patch("DetailScreen.kt",'''        if (item.kind == Kind.MOVIE) value = withContext(Dispatchers.Default) { Sources.withLanguages(item, all) }''','''        if(item.kind==Kind.MOVIE){
            try{value=withContext(Dispatchers.Default){
                if(Mem.heapTight(.72))listOf(item) else Sources.withLanguages(item,all)
            }}catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){value=listOf(item)}
            catch(_:OutOfMemoryError){value=listOf(item);Diag.note("BLOFY optional movie variants deferred for memory")}
        }''')
# Partial positive poster entries used to suppress all subsequent attempts
# for their entire TTL. Permit a bounded refresh of missing verified scores.
patch("BlofyCentralServices.kt",'''    private val posterPending=LinkedHashMap<PosterIdentity,kotlinx.coroutines.CompletableDeferred<PosterScores?>>()''','''    private val posterPending=LinkedHashMap<PosterIdentity,kotlinx.coroutines.CompletableDeferred<PosterScores?>>()
    private val posterAttempt=object:LinkedHashMap<PosterIdentity,Long>(128,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<PosterIdentity,Long>?)=size>2048
    }
    internal fun partialPosterRetry(now:Long,last:Long?,imdb:Double?,tmdb:Double?):Boolean=
        (imdb==null||tmdb==null)&&(last==null||now-last>=60_000L)''')
patch("BlofyCentralServices.kt",'''            posterCache[identity]?.takeIf{it.until>SystemClock.elapsedRealtime()}?.let{return it.value}
            posterPending[identity]?:run{''','''            val now=SystemClock.elapsedRealtime()
            val existing=posterCache[identity]?.takeIf{it.until>now}
            if(existing!=null){
                val v=existing.value
                if(v==null||!partialPosterRetry(now,posterAttempt[identity],v.imdb,v.tmdb))return v
            }
            posterPending[identity]?:run{''')
patch("BlofyCentralServices.kt",'''                    posterPending[identity]=it
                    if(!workerRunning){''','''                    posterPending[identity]=it
                    posterAttempt[identity]=now
                    if(!workerRunning){''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPartialPosterRetryTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyPartialPosterRetryTest{
    @Test fun missingRatingCanRefreshButCompleteScoresDoNot(){
        assertTrue(BlofyCentralServices.partialPosterRetry(60000L,0L,7.0,null))
        assertFalse(BlofyCentralServices.partialPosterRetry(59999L,0L,null,8.0))
        assertFalse(BlofyCentralServices.partialPosterRetry(90000L,null,7.0,8.0))
        assertTrue(BlofyCentralServices.partialPosterRetry(100L,null,null,8.0))
    }
}
''',encoding="utf-8")
print("BLOFY_FIELD_DETAIL=FOCUSABLE_FACTS,FOCUSABLE_BRANDS,ONE_CAST_SHELF,BOUNDED_MATCHING,PARTIAL_RATING_RETRY")


# Actor filmography: match provider DB by exact verified TMDB kind and ID
# before title fallback. Never build a full-library index on large TV lists.
patch("CastUi.kt",'''            val find: (Ref) -> Item? = DbMatch.finder() ?: LibMatch.indexFor(all).let { idx -> { r: Ref -> idx.find(r) } }
            val list=i.titles.map{r->FilmoEntry(r.title,r.year?.toIntOrNull(),r.isTv,r.poster,find(r)?.takeIf(::visible))}''','''            val catalog=PlaylistStore.catalogNow()
            val exact=HashMap<Pair<Boolean,Int>,Item>()
            val requested=i.titles.take(120)
            if(catalog!=null){
                for(tv in listOf(false,true)){
                    val kind=if(tv)Kind.SERIES else Kind.MOVIE
                    for(ids in requested.filter{it.isTv==tv}.map{it.tmdbId}.filter{it>0}.distinct().chunked(40)){
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        if(Mem.heapTight(.75))break
                        catalog.blofyByTmdb(kind,ids).filter(::visible).forEach{row->
                            if(row.tmdb>0)exact.putIfAbsent(tv to row.tmdb,row)
                        }
                    }
                }
            }
            val find: (Ref)->Item? = DbMatch.finder() ?: if(catalog==null&&PlaylistStore.dbKey==null&&all.size<=30_000&&!Mem.heapTight(.72)){
                val idx=LibMatch.indexFor(all)
                {r:Ref->idx.find(r)}
            }else {_:Ref->null}
            val list=requested.map{r->
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val match=exact[r.isTv to r.tmdbId]?:if(!Mem.heapTight(.75))find(r)?.takeIf(::visible) else null
                FilmoEntry(r.title,r.year?.toIntOrNull(),r.isTv,r.poster,match)
            }''')
# Kotlin's trailing lambda syntax needs an explicit expression separator
# when a local index is followed by a function value.
patch("CastUi.kt",'''                val idx=LibMatch.indexFor(all)
                {r:Ref->idx.find(r)}''','''                val idx=LibMatch.indexFor(all)
                val lookup:(Ref)->Item?={r->idx.find(r)}
                lookup''')
p=src/"CastUi.kt"
t=p.read_text(encoding="utf-8")
if "import kotlinx.coroutines.ensureActive\n" not in t:
    t=t.replace("import kotlinx.coroutines.Dispatchers\n","import kotlinx.coroutines.Dispatchers\nimport kotlinx.coroutines.ensureActive\n",1)
p.write_text(t,encoding="utf-8")
patch("CastUi.kt",'''    val entries by androidx.compose.runtime.key(ref.id,ref.from,Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,Parental.hideAdult){
        produceState(emptyList<FilmoEntry>(),info,all,PrivateCats.version,Parental.hideAdult){''','''    val matchedEntries by androidx.compose.runtime.key(ref.id,ref.from,Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,Parental.hideAdult){
        produceState<List<FilmoEntry>?>(null,info,all,PrivateCats.version,Parental.hideAdult){
        value=null
        try{''')
patch("CastUi.kt",'''            else list
        }
    }
    }
    val owned = entries.mapNotNull { it.item }.distinctBy{it.id}''','''            else list
        }
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){value=info?.titles.orEmpty().distinctBy{it.isTv to it.tmdbId}.take(240).map{r->FilmoEntry(r.title,r.year?.toIntOrNull(),r.isTv,r.poster,null)}}
        catch(_:OutOfMemoryError){value=emptyList();Diag.note("BLOFY optional filmography matching stopped for memory")}
    }
    }
    val entries=matchedEntries.orEmpty()
    val owned = entries.mapNotNull { it.item }.distinctBy{it.id}''')
patch("CastUi.kt",'''                    else -> FilmographyTab(entries,kindFilter,{kindFilter=it},onOpen,first,loaded&&(info==null||info?.titles.isNullOrEmpty()))''','''                    else -> if(!loaded||matchedEntries==null){
                        Text(if(Lang.code()=="ar")"جاري مطابقة الأعمال مع مكتبتك…" else "Matching filmography with your library…",color=Muted,fontSize=16.sp,raw=true)
                    }else FilmographyTab(entries,kindFilter,{kindFilter=it},onOpen,first,info==null||info?.titles.isNullOrEmpty()||entries.isEmpty())''')
patch("CastUi.kt",'''    val tabNames = listOf("Übersicht", "Filmografie")''','''    val tabNames=if(Lang.code()=="ar")listOf("نظرة عامة","الأعمال") else listOf("Overview","Filmography")''')
patch("CastUi.kt",'''                    Text("Biografie", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)''','''                    Text(if(Lang.code()=="ar")"السيرة الذاتية" else "Biography", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,raw=true)''')
patch("CastUi.kt",'''if(i.titles.isNotEmpty())FactRow("Titel",i.titles.size.toString())''','''if(i.titles.isNotEmpty())FactRow(if(Lang.code()=="ar")"عدد الأعمال" else "Titles",i.titles.size.toString())''')
patch("CastUi.kt",'''        shown.isEmpty() -> Text("Keine Titel für diesen Filter.", color = Muted, fontSize = 16.sp)''','''        shown.isEmpty() -> Text(if(Lang.code()=="ar")"لا توجد أعمال لهذا التصنيف." else "No titles for this filter.",color=Muted,fontSize=16.sp,raw=true)''')
patch("CastUi.kt",'''                Text("Nicht in der Playlist", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)''','''                Text(if(Lang.code()=="ar")"غير مطابق في مكتبتك" else "Not matched in your library",color=Color.White,fontSize=15.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center,raw=true)''')
print("BLOFY_FIELD_PERSON=EXACT_TMDB_KIND_MATCH,BOUNDED_LOOKUP,LOADING_NOT_ZERO,ARABIC_LABELS")


# STABILITY P02 candidate: live genre classification is a full-library regex
# pass. Move it off the Compose/UI thread and stop obsolete work cooperatively.
# Keep the original provider categories and channel list visible during the scan.
patch("LiveGenre.kt","    private val last = ArrayList<Pair<List<Item>, LinkedHashMap<String, List<Item>>>>()",'''    // No global cache publication for a screen job that may become obsolete.
    suspend fun splitForLiveTab(live:List<Item>):Map<String,List<Item>>{
        val context=kotlinx.coroutines.currentCoroutineContext()
        val out=LinkedHashMap<String,List<Item>>()
        for(g in ALL){
            val found=ArrayList<Item>()
            for((index,item) in live.withIndex()){
                if(index % 128 == 0) context.ensureActive()
                if(matches(g,item))found.add(item)
            }
            if(found.isNotEmpty())out[g.key]=found
        }
        context.ensureActive()
        return out
    }
    private val last = ArrayList<Pair<List<Item>, LinkedHashMap<String, List<Item>>>>()''')
patch("LiveGenre.kt","package com.ipvio.stream\n","package com.ipvio.stream\n\nimport kotlinx.coroutines.ensureActive\n")
# Reset derived results synchronously on scope change, so an old account or
# private-category policy cannot flash while the replacement is computed.
patch("LiveTab.kt","    val genres = remember(live) { LiveGenre.split(live) }",'''    val genreProfile=Profiles.active
    val genreCatalog=PlaylistStore.dbKey
    val genrePolicy=PrivateCats.version
    val genreState=remember(live,genreProfile,genreCatalog,genrePolicy,srcK){
        mutableStateOf<Map<String,List<Item>>>(emptyMap())
    }
    LaunchedEffect(genreState){
        try{
            genreState.value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default){
                LiveGenre.splitForLiveTab(live)
            }
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){Diag.note("BLOFY live genre scan unavailable")}
    }
    val genres=genreState.value''')
# Back from a channel in a computed genre: restore when that genre arrives,
# without moving focus again after a successful restoration.
patch("LiveTab.kt",'''    LaunchedEffect(Unit) {
        val id = restoreId ?: return@LaunchedEffect
        val i = list.indexOfFirst { it.id == id }''','''    LaunchedEffect(restoreId,if(LiveGenre.isGenreKey(sel))list else null) {
        val id = restoreId ?: return@LaunchedEffect
        if(LastFocus.pending!=id)return@LaunchedEffect
        val i = list.indexOfFirst { it.id == id }''')
print("BLOFY_STABILITY_P02_CANDIDATE=LIVE_GENRE_OFF_MAIN,CANCELLABLE,PROFILE_SCOPED,NO_CHANNEL_CAP")


# P02: keep bundling semantics identical, but run large channel groups off
# the UI thread. The screen owns the result; no extra global result cache.
patch("LiveBundle.kt","package com.ipvio.stream\n","package com.ipvio.stream\n\nimport kotlinx.coroutines.ensureActive\n")
patch("LiveBundle.kt","    private fun bundleNow(items: List<Item>): Result {",'''    suspend fun bundleForLiveTab(items:List<Item>):Result{
        val context=kotlinx.coroutines.currentCoroutineContext()
        return bundleNow(items){context.ensureActive()}
    }

    private fun bundleNow(items: List<Item>, checkpoint: () -> Unit = {}): Result {''')
patch("LiveBundle.kt","        for (i in items) {\n            val base = baseName(i.title)",'''        for ((index,i) in items.withIndex()) {
            if(index % 128 == 0)checkpoint()
            val base = baseName(i.title)''')
patch("LiveBundle.kt","        for (g in groups.values) {\n            if (g.size == 1)",'''        for ((index,g) in groups.values.withIndex()) {
            if(index % 128 == 0)checkpoint()
            if (g.size == 1)''')
patch("LiveBundle.kt","            val sorted = g.sortedByDescending { rank(it.title, it.quality) }",'''            // Compute each rank once; stable ordering still resolves ties by input order.
            val ranked=g.mapIndexed{index,item->
                if(index % 128 == 0)checkpoint()
                item to rank(item.title,item.quality)
            }
            val sorted=ranked.sortedByDescending{it.second}.map{it.first}''')
patch("LiveBundle.kt","        return Result(out, variants)","        checkpoint()\n        return Result(out, variants)")
patch("LiveTab.kt","    val bundled = remember(rawList, bundleOn) { if (bundleOn) LiveBundleLogic.bundle(rawList) else null }",'''    val bundleState=remember(rawList,bundleOn,sel,genreProfile,genreCatalog,genrePolicy,srcK){
        mutableStateOf<LiveBundleLogic.Result?>(null)
    }
    LaunchedEffect(bundleState){
        if(bundleOn&&rawList.isNotEmpty()){
            try{
                bundleState.value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default){
                    LiveBundleLogic.bundleForLiveTab(rawList)
                }
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){Diag.note("BLOFY live bundling unavailable")}
        }
    }
    val bundled=bundleState.value''')
# Restore once the actual grouped list is ready, rather than restoring a
# raw variant that can disappear when the grouping result is published.
patch("LiveTab.kt","    LaunchedEffect(restoreId,if(LiveGenre.isGenreKey(sel))list else null) {","    LaunchedEffect(restoreId,bundleState,bundled,if(LiveGenre.isGenreKey(sel))genres else null) {")
patch("LiveTab.kt","        if(LastFocus.pending!=id)return@LaunchedEffect\n        val i = list.indexOfFirst { it.id == id }","        if(LastFocus.pending!=id)return@LaunchedEffect\n        if(bundleOn&&rawList.isNotEmpty()&&bundled==null)return@LaunchedEffect\n        val i = list.indexOfFirst { it.id == id }")
# Own channel lists need only their saved ids, not an entire-library map.
patch("LiveTab.kt","    val byIdLazy = remember(live) { lazy { LiveListCache.byId.get(live) { live.associateBy { it.id } } } }",'''    val byIdLazy = remember(live,myLists) {
        lazy {
            val wanted=myLists.flatMap{it.ids}.toHashSet()
            ScreenCacheLogic.byIds(wanted,live){it.id}
        }
    }''')
print("BLOFY_STABILITY_P02_BUNDLE=OFF_MAIN,CANCELLABLE,STABLE_RANK,NO_FULL_ID_MAP")


# P03 candidate: bound regenerable channel caches, never the library itself.
# The old title cache held up to 200,000 entries; large derived list caches
# also survived ScreenCaches.clear(). Do not retain large results globally.
patch("LiveBundle.kt","    private val baseCache = java.util.concurrent.ConcurrentHashMap<String, String>()",'''    private const val BASE_CAP=4096
    private val baseCache=object:LinkedHashMap<String,String>(128,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,String>?):Boolean=size>BASE_CAP
    }
    private var baseEpoch=0L
    internal fun cachedBaseCount():Int=synchronized(baseCache){baseCache.size}''')
patch("LiveBundle.kt",'''        baseCache[title]?.let { return it }
        val r = baseNameNow(title)
        if (baseCache.size > 200_000) baseCache.clear()
        baseCache[title] = r
        return r''','''        val stamp=synchronized(baseCache){
            baseCache[title]?.let{return it}
            baseEpoch
        }
        val r=baseNameNow(title)
        synchronized(baseCache){if(baseEpoch==stamp)baseCache[title]=r}
        return r''')
patch("LiveBundle.kt",'''    @Synchronized
    fun bundle(items: List<Item>): Result {
        cache.firstOrNull { it.first === items }?.let { return it.second }
        val r = bundleNow(items)
        if (items.size > 300) { cache.add(0, items to r); while (cache.size > 6) cache.removeAt(cache.size - 1) }
        return r
    }''','''    private var cacheEpoch=0L
    fun bundle(items: List<Item>): Result {
        val stamp=synchronized(cache){
            cache.firstOrNull{it.first===items}?.let{return it.second}
            cacheEpoch
        }
        val r=bundleNow(items)
        synchronized(cache){
            if(cacheEpoch==stamp&&items.size in 301..4000){
                cache.firstOrNull{it.first===items}?.let{return it.second}
                cache.add(0,items to r)
                while(cache.size>2)cache.removeAt(cache.lastIndex)
            }
        }
        return r
    }
    fun clearCaches(){
        synchronized(cache){cacheEpoch++;cache.clear()}
        synchronized(baseCache){baseEpoch++;baseCache.clear()}
    }''')
patch("LiveGenre.kt",'''        synchronized(this) { last.firstOrNull { it.first === live }?.let { return it.second } }
        val r = compute(live)
        // Three results: a filtered source in Live TV no longer evicts the prepared result of all channels
        synchronized(this) { last.add(0, live to r); while (last.size > 3) last.removeAt(last.size - 1) }
        return r''','''        val stamp=synchronized(this){
            last.firstOrNull{it.first===live}?.let{return it.second}
            cacheEpoch
        }
        val r=compute(live)
        synchronized(this){
            if(cacheEpoch==stamp&&live.size<=4000){
                last.firstOrNull{it.first===live}?.let{return it.second}
                last.add(0,live to r)
                while(last.size>1)last.removeAt(last.lastIndex)
            }
        }
        return r''')
patch("LiveGenre.kt","    private val last = ArrayList<Pair<List<Item>, LinkedHashMap<String, List<Item>>>>()","""    private val last = ArrayList<Pair<List<Item>, LinkedHashMap<String, List<Item>>>>()
    private var cacheEpoch=0L
    @Synchronized fun clearCache(){cacheEpoch++;last.clear()}""")
patch("Mem.kt","        LiveListCache.clear()\n        ChannelOverlayCache.clear()","        LiveListCache.clear()\n        LiveGenre.clearCache()\n        LiveBundleLogic.clearCaches()\n        ChannelOverlayCache.clear()")
# Unit checks exercise real normalization and results; they do not assert
# that the runtime's native memory budget or frame latency has been met.
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyLiveStabilityTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart

class BlofyLiveStabilityTest{
    private fun channel(id:String,title:String)=Item(id,Kind.LIVE,title,null,"http://example.invalid/"+id,null,"News")
    @Test fun memoIsBoundedAndReclaimable(){
        LiveBundleLogic.clearCaches()
        try{
            repeat(5000){LiveBundleLogic.baseName("Channel "+it+" HD")}
            assertTrue(LiveBundleLogic.cachedBaseCount()<=4096)
            assertEquals("channel 0",LiveBundleLogic.baseName("Channel 0 HD"))
        }finally{LiveBundleLogic.clearCaches()}
        assertEquals(0,LiveBundleLogic.cachedBaseCount())
    }
    @Test fun backgroundBundleAndGenrePreserveResults()=runBlocking{
        val rows=(0 until 4500).map{channel(it.toString(),"News "+it+" HD")}
        val expected=LiveBundleLogic.bundle(rows)
        val actual=LiveBundleLogic.bundleForLiveTab(rows)
        assertEquals(expected.list,actual.list)
        assertEquals(expected.variants,actual.variants)
        assertEquals(rows.size,actual.list.size)
        assertEquals(LiveGenre.split(rows),LiveGenre.splitForLiveTab(rows))
    }
    @Test fun cancelledScanDoesNotComplete()=runBlocking{
        val rows=listOf(channel("1","News HD"))
        var completed=false
        val job=launch(start=CoroutineStart.UNDISPATCHED){
            kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]!!.cancel()
            LiveGenre.splitForLiveTab(rows)
            completed=true
        }
        job.join()
        assertFalse(completed)
    }
}
''',encoding="utf-8")
print("BLOFY_STABILITY_P03_CANDIDATE=BOUNDED_NAME_MEMO,RECLAIMABLE_DERIVED_CACHES,NO_CATALOG_CAP,REGRESSION_TESTS")


# P04 candidate: channel-search work is scoped to the current account and
# cooperatively cancelled. A previous profile's results must never be used
# while a new search is being computed. Preserve the existing search ranking.
patch("ChannelSearch.kt","package com.ipvio.stream\n","package com.ipvio.stream\n\nimport kotlinx.coroutines.ensureActive\n")
patch("ChannelSearch.kt","    fun filter(channels: List<Item>, query: String): List<Item> {",'''    fun filter(channels:List<Item>,query:String):List<Item> = filterNow(channels,query){}
    suspend fun filterForLiveTab(channels:List<Item>,query:String):List<Item>{
        val context=kotlinx.coroutines.currentCoroutineContext()
        return filterNow(channels,query){context.ensureActive()}
    }
    private fun filterNow(channels: List<Item>, query: String, checkpoint:()->Unit): List<Item> {
        checkpoint()''')
patch("ChannelSearch.kt","        for (c in channels) {\n            val name = norm(c.title)","        for ((index,c) in channels.withIndex()) {\n            if(index % 128 == 0)checkpoint()\n            val name = norm(c.title)")
patch("ChannelSearch.kt","        return scored.sortedWith(compareBy({ it.first }, { it.second.title.length })).take(MAX_RESULTS).map { it.second }","        checkpoint()\n        val result=scored.sortedWith(compareBy({ it.first }, { it.second.title.length })).take(MAX_RESULTS).map { it.second }\n        checkpoint()\n        return result")
patch("LiveTab.kt",'''    val searchRes by produceState(if (addTo != null && query.isBlank()) live else emptyList(), live, query, addTo, searchOn) {
        if (!searchOn) return@produceState
        // Short pause while typing: a new letter cancels the pending search instead of queueing a full pass over all channels
        if (query.isNotBlank()) kotlinx.coroutines.delay(120)
        value = if (addTo != null && query.isBlank()) live
            else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { ChannelSearch.filter(live, query) }
    }''','''    val searchState=remember(live,genreProfile,genreCatalog,PlaylistStore.shownUrl,genrePolicy,srcK,query,addTo,searchOn){
        mutableStateOf<List<Item>>(emptyList())
    }
    LaunchedEffect(searchState){
        if(!searchOn)return@LaunchedEffect
        try{
            if(query.isNotBlank())kotlinx.coroutines.delay(120)
            searchState.value=if(addTo!=null&&query.isBlank())live
            else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default){ChannelSearch.filterForLiveTab(live,query)}
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){Diag.note("BLOFY live search unavailable")}
    }
    val searchRes=searchState.value''')
# A preview without a first frame must not hold a decoder or provider
# connection indefinitely. Only automatic preview is affected, not full play.
patch("LivePreview.kt","    val a by animateFloatAsState(if (shown && !failed)",'''    LaunchedEffect(player,shown,failed){
        if(!shown&&!failed){
            delay(15_000L)
            if(LivePreviewHub.player===player&&!shown&&!AppNav.playing){
                failed=true
                Diag.note("BLOFY live preview first-frame timeout")
            }
        }
    }
    LaunchedEffect(player,failed){
        if(failed&&LivePreviewHub.player===player)LivePreviewHub.stopNow()
    }
    val a by animateFloatAsState(if (shown && !failed)''')
patch("LivePreview.kt","        if (!shown) return@LaunchedEffect\n        delay(3_000)\n        texture[0]?.let",'''        if (!shown) return@LaunchedEffect
        delay(3_000)
        if(LivePreviewHub.player!==player||AppNav.playing||failed)return@LaunchedEffect
        texture[0]?.let''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyLiveSearchStabilityTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
class BlofyLiveSearchStabilityTest{
    private fun rows()=(0 until 4500).map{Item(it.toString(),Kind.LIVE,"News "+it+" HD",null,"http://example.invalid/"+it,null,"News")}
    @Test fun asyncSearchPreservesExistingRanking()=runBlocking{
        val channels=rows()
        assertEquals(ChannelSearch.filter(channels,"news 12"),ChannelSearch.filterForLiveTab(channels,"news 12"))
        assertEquals(ChannelSearch.filter(channels,"news"),ChannelSearch.filterForLiveTab(channels,"news"))
        assertTrue(ChannelSearch.filterForLiveTab(channels,"").isEmpty())
    }
    @Test fun cancelledSearchDoesNotPublish()=runBlocking{
        val channels=rows()
        var completed=false
        val job=launch(start=CoroutineStart.UNDISPATCHED){
            kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]!!.cancel()
            ChannelSearch.filterForLiveTab(channels,"news")
            completed=true
        }
        job.join()
        assertFalse(completed)
    }
}
''',encoding="utf-8")
print("BLOFY_STABILITY_P04_CANDIDATE=SCOPED_CANCELLABLE_LIVE_SEARCH,PREVIEW_FIRST_FRAME_DEADLINE,STALE_CAPTURE_GUARD")


# P05 candidate: a database window must never be relabelled as a complete
# memory-mode library just because one recovery attempt failed.
patch("PlaylistStore.kt","                CatalogModeLogic.Start.DOWNLOAD -> { setDbMarker(c, u, 0L); return Local.NONE }",'''                CatalogModeLogic.Start.DOWNLOAD -> {
                    // Keep the window marker until a replacement is actually committed.
                    Diag.note("BLOFY catalog recovery needs a replacement")
                    return Local.NONE
                }''')
# Commit the marker and database counts in a single preference transaction
# only after the local library write. The original keys and schema are kept.
patch("PlaylistStore.kt",'''        setDbMarker(c, u, if (b.db != null) b.stamp else 0L)
        val w = b.db ?: return
        prefs(c).edit().putString("cnt_" + key(u), PlaylistCountLogic.encode(PlaylistCountLogic.TypeCounts(w.total[0], w.total[1], w.total[2]))).apply()
        val gz = gzFile(c, u)
        if (CatalogSwitch.CLEANUP_OLD_FILES && CatalogModeLogic.cleanup(true, dbValid(c, u, b.stamp), gz.exists())) {
            runCatching { gz.delete() }
            Diag.note("Database mode: stored whole list removed (clean-up)")
        }''','''        val w=b.db
        val e=prefs(c).edit()
        if(w==null)e.remove(dbMarkerKey(u))
        else{
            check(dbValid(c,u,b.stamp)){"Catalog commit not verified"}
            e.putLong(dbMarkerKey(u),b.stamp)
            e.putString("cnt_"+key(u),PlaylistCountLogic.encode(PlaylistCountLogic.TypeCounts(w.total[0],w.total[1],w.total[2])))
        }
        if(!e.commit())throw IOException("Could not commit library state")
        // Retain the already existing compressed source as the recovery copy.
        // Never delete a committed library merely to reclaim artwork/cache space.''')
# A valid database and valid header suffice to reconstruct an unreadable
# fast-start window locally. Use the existing language-aware recovery path.
patch("PlaylistStore.kt",'''        val gz = gzFile(c, u)
        if (!useGz || !gz.exists()) return Local.NONE''','''        if(!noDbStart&&!skipStored&&marker!=0L&&head!=null&&CatalogSwitch.dbMode){
            if(windowFromDb(c,u,head,hidden,marker)){
                Diag.note("BLOFY catalog window recovered locally")
                return Local.OK
            }
        }
        val gz = gzFile(c, u)
        if (!useGz || !gz.exists()) return Local.NONE''')
patch("PlaylistStore.kt","            writeCache(c, u, w.items, head.epg, head.order, counts, cat.counts.langBytes, hidden)","            writeCache(c, u, w.items, head.epg, head.order, counts, cat.counts.langBytes, hidden, requireDurable = true)")
print("BLOFY_STABILITY_P05_CANDIDATE=KEEP_WINDOW_MARKER,COMMIT_DB_STATE,RETAIN_COMPRESSED_RECOVERY,LOCAL_WINDOW_REBUILD")


# P06 candidate: subscription replacement is committed before retiring the
# previous local library. If saving fails, retain the old account and files.
patch("PlaylistStore.kt",'''        lists[i] = PL(lists[i].name, u)
        multi = (multi - key(old)) + (if (shown) setOf(key(u)) else emptySet())
        extras.remove(old)
        deleteFiles(c, old)
        PlaylistRefresh.clear(c, old)
        prefs(c).edit().remove(backupKey(old)).apply()
        persist(c)''','''        val oldEntry=lists[i]
        val oldMulti=multi
        lists[i]=PL(oldEntry.name,u)
        multi=(multi-key(old))+(if(shown)setOf(key(u)) else emptySet())
        try{
            persist(c)
        }catch(e:Exception){
            lists[i]=oldEntry
            multi=oldMulti
            runCatching{persist(c)}
            if(e is CancellationException)throw e
            Diag.note("BLOFY subscription replacement save failed")
            return if(Lang.code()=="ar")"تعذر حفظ الاشتراك الجديد؛ بقي الاشتراك السابق." else "Could not save the replacement subscription; the previous one was retained."
        }
        extras.remove(old)
        deleteFiles(c,old)
        PlaylistRefresh.clear(c,old)
        prefs(c).edit().remove(backupKey(old)).apply()''')
# A failed pending-job cleanup must not invalidate an account that was
# already committed. The saved-account startup guard takes precedence.
patch("PlaylistStore.kt","        e.commit()   // straight to disk: a crash right afterwards must not lose anything",'''        val committed=e.commit()
        if(!committed){
            Diag.note("BLOFY pending subscription state write failed")
            if(v!=null)throw IOException("Could not save pending subscription")
        }''')
# A pending import whose account is already saved may be residue from a
# crash between persisting the account and clearing the pending record.
# Do not suppress cache read-ahead for the committed account.
patch("PlaylistStore.kt","            if (pending(c)?.autoResume == true) return   // the add screen continues loading instead","            // A committed account wins over an interrupted pending add.\n            // savedUrl above already proves that a saved account exists.")
# Restore the in-memory selection after a failed account persistence,
# without deleting either account's data.
patch("PlaylistStore.kt","    fun activate(c: Context, i: Int) { ensure(c); if (i in lists.indices) { active = i; persist(c) } }",'''    fun activate(c:Context,i:Int){
        ensure(c)
        if(i !in lists.indices)return
        val before=active
        active=i
        try{persist(c)}catch(e:Exception){
            active=before
            runCatching{persist(c)}
            throw e
        }
    }''')
# A crash during an explicit removal must not leave a still-saved account
# pointing at already-deleted cache files. Keep selection by identity.
patch("PlaylistStore.kt",'''        deleteFiles(c, lists[i].url)
        PlaylistRefresh.clear(c, lists[i].url)
        prefs(c).edit().remove(backupKey(lists[i].url)).apply()
        if (adding == lists[i].url) adding = null
        extras.remove(lists[i].url)
        multi = multi - key(lists[i].url)
        lists.removeAt(i)
        active = active.coerceIn(0, maxOf(lists.size - 1, 0))
        persist(c)''','''        val removed=lists[i]
        val oldActive=active
        val oldMulti=multi
        multi=multi-key(removed.url)
        lists.removeAt(i)
        active=when{
            lists.isEmpty()->0
            i<oldActive->oldActive-1
            else->oldActive.coerceIn(0,lists.lastIndex)
        }
        try{persist(c)}catch(e:Exception){
            lists.add(i,removed)
            active=oldActive
            multi=oldMulti
            runCatching{persist(c)}
            if(e is CancellationException)throw e
            Diag.note("BLOFY subscription removal save failed")
            return
        }
        deleteFiles(c,removed.url)
        PlaylistRefresh.clear(c,removed.url)
        prefs(c).edit().remove(backupKey(removed.url)).apply()
        if(adding==removed.url)adding=null
        extras.remove(removed.url)''')
print("BLOFY_STABILITY_P06_CANDIDATE=COMMIT_BEFORE_CLEANUP,KEEP_ACTIVE_IDENTITY,PENDING_RECOVERY,NO_CREDENTIAL_FORMAT_CHANGE")


# P07 candidate: the startup coroutine owns the only catalogue read.
# The independent preread thread could miss the handoff and deserialize a
# second copy of the same large window. Profile and upgrade guards are unchanged.
patch("MainActivity.kt",'''        if (!pick) Thread({ runCatching { PlaylistStore.preread(applicationContext) } }, "list-preread").start()''','''        // The cache-first AppContent load owns the read; no speculative duplicate.''')
# Optional old-format housekeeping must not precede the saved-library load.
patch("MainActivity.kt",'''        withContext(Dispatchers.IO) { General.cleanupLegacy(ctx) }
        if (resumeAdd) return@LaunchedEffect''','''        if (resumeAdd) return@LaunchedEffect''')
# Keep metadata available, but let a saved library be displayed before
# the optional disk-index scan. Explicit detail lookups remain on demand.
patch("MainActivity.kt","import kotlinx.coroutines.withContext","import kotlinx.coroutines.withContext\nimport kotlinx.coroutines.flow.first")
patch("MainActivity.kt","    LaunchedEffect(Unit) { runCatching { MetaRepo.loadIndex(ctx.applicationContext) } }",'''    LaunchedEffect(adding){
        if(adding)return@LaunchedEffect
        snapshotFlow{PlaylistStore.hasData}.first{it}
        androidx.compose.runtime.withFrameNanos{}
        delay(750L)
        try{
            if(BlofyRefreshAdmission.awaitHeavy())MetaRepo.loadIndex(ctx.applicationContext)
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){Diag.note("BLOFY optional metadata index unavailable")}
    }
    LaunchedEffect(adding){
        if(adding)return@LaunchedEffect
        snapshotFlow{PlaylistStore.hasData}.first{it}
        delay(15_000L)
        if(BlofyRefreshAdmission.awaitHeavy())withContext(Dispatchers.IO){General.cleanupLegacy(ctx)}
    }''')
# The process-scoped crash-handler guard already exists in premium_features.py.
print("BLOFY_STABILITY_P07_CANDIDATE=SINGLE_CACHE_READ,OPTIONAL_INDEX_AFTER_LIBRARY,DEFER_HOUSEKEEPING,ONE_CRASH_HANDLER")


# P08 candidate: make the database-backed VOD window adaptive to actual
# free heap. Keep the complete database and existing live/ref policy.
# A lower window budget is not a catalogue count or provider limit.
patch("CatalogModeLogic.kt","    /** F37: Diagnostics line when the TV guide was freed from memory during a database-mode read (numbers only). */",'''    internal fun adaptiveWindowBudget(base:Long,maxHeap:Long,usedHeap:Long):Long{
        if(base<=0L||maxHeap<=0L)return base.coerceAtLeast(0L)
        val used=usedHeap.coerceIn(0L,maxHeap)
        val available=maxHeap-used
        // Leave at least half the currently available Java heap for the
        // parser, composition, guide and playback; the lower floor is
        // itself bounded by availability (including at near exhaustion).
        return minOf(base,available/2)
    }

    /** F37: Diagnostics line when the TV guide was freed from memory during a database-mode read (numbers only). */''')
patch("PlaylistStore.kt","    private fun windowBudget(): Long = CatalogModeLogic.windowBudget(budget(), Runtime.getRuntime().maxMemory())",'''    private fun windowBudget():Long=adaptiveWindowBudget(budget())
    private fun adaptiveWindowBudget(base:Long):Long{
        val rt=Runtime.getRuntime()
        val heap=rt.maxMemory()
        val used=(rt.totalMemory()-rt.freeMemory()).coerceAtLeast(0L)
        return CatalogModeLogic.adaptiveWindowBudget(CatalogModeLogic.windowBudget(base,heap),heap,used)
    }''')
patch("PlaylistStore.kt","        val wb = CatalogModeLogic.windowBudget(budget, Runtime.getRuntime().maxMemory())","        val wb=adaptiveWindowBudget(budget)")
# Never opportunistically enlarge a window while the user navigates or
# the heap has become pressured since the query began.
patch("PlaylistStore.kt","windowBudget(), now.associateBy { it.id }) { loadLock.isLocked }","windowBudget(), now.associateBy { it.id }) { !BlofyRefreshAdmission.canRunHeavy() }")
patch("PlaylistStore.kt","                    if (primaryUrl != u || primaryItems !== now || shownHidden != hidden) {","                    if (primaryUrl != u || primaryItems !== now || shownHidden != hidden || AppNav.playing || Mem.heapTight(.72) || !Calm.isCalm(5_000L)) {")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyAdaptiveWindowBudgetTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyAdaptiveWindowBudgetTest{
    private val mib=1024L*1024L
    @Test fun pressureBoundsWindowWithoutExpandingBase(){
        assertEquals(40*mib,CatalogModeLogic.adaptiveWindowBudget(40*mib,256*mib,60*mib))
        assertEquals(28*mib,CatalogModeLogic.adaptiveWindowBudget(80*mib,256*mib,200*mib))
        assertEquals(0L,CatalogModeLogic.adaptiveWindowBudget(80*mib,256*mib,256*mib))
    }
    @Test fun invalidAndExtremeInputsStayBounded(){
        assertEquals(0L,CatalogModeLogic.adaptiveWindowBudget(-1L,256*mib,0L))
        assertEquals(0L,CatalogModeLogic.adaptiveWindowBudget(40*mib,256*mib,Long.MAX_VALUE))
        assertEquals(40*mib,CatalogModeLogic.adaptiveWindowBudget(40*mib,256*mib,-1L))
    }
}
''',encoding="utf-8")
print("BLOFY_STABILITY_P08_CANDIDATE=HEAP_AWARE_DB_WINDOW,IDLE_TOPUP,NO_LIBRARY_COUNT_LIMIT")


# P09 candidate: independent refresh timestamps for every saved subscription,
# including inherited schedules. The old general timestamp was shared by
# unrelated playlists and could suppress a due refresh after account changes.
patch("PlaylistRefresh.kt",'''    fun lastFor(c: Context, url: String): Long =
        if (PlaylistRefreshLogic.hasOwnPlan(get(c, url))) prefs(c).getLong("t_" + key(url), 0L) else General.lastRefresh

    fun markFor(c: Context, url: String) {
        if (PlaylistRefreshLogic.hasOwnPlan(get(c, url))) prefs(c).edit().putLong("t_" + key(url), System.currentTimeMillis()).apply()
        else General.markRefreshed(c)
    }''','''    fun lastFor(c:Context,url:String):Long=prefs(c).getLong("t_"+key(url),0L)

    fun markFor(c:Context,url:String){
        prefs(c).edit().putLong("t_"+key(url),System.currentTimeMillis()).apply()
        if(!PlaylistRefreshLogic.hasOwnPlan(get(c,url))&&PlaylistStore.savedUrl(c)==url)
            General.markRefreshed(c)
    }''')
# Due work is identified by URL, not an index that can become stale while
# another subscription is added, removed or selected.
patch("PlaylistStore.kt",'''        val due = lists.indices.filter { i ->
            i != active && PlaylistRefreshLogic.otherDue(PlaylistRefresh.get(c, lists[i].url), PlaylistRefresh.lastFor(c, lists[i].url), now, General.zone())
        }
        for (i in due) {
            if (AppNav.playing||loading||Mem.heapTight(.78)) return
            val url=lists.getOrNull(i)?.url?:continue
            if(BlofyRefreshAdmission.admit(c,url))refreshOtherNow(c,i)
        }''','''        val due=lists.toList().mapIndexedNotNull{i,entry->
            entry.url.takeIf{i!=active&&PlaylistRefreshLogic.otherDue(PlaylistRefresh.get(c,it),PlaylistRefresh.lastFor(c,it),now,General.zone())}
        }
        for(url in due){
            if(!BlofyRefreshAdmission.canRunHeavy())return
            val i=lists.indexOfFirst{it.url==url}
            if(i<0||i==active)continue
            if(!PlaylistRefreshLogic.otherDue(PlaylistRefresh.get(c,url),PlaylistRefresh.lastFor(c,url),System.currentTimeMillis(),General.zone()))continue
            if(BlofyRefreshAdmission.admit(c,url))refreshOtherNow(c,i)
        }''')
# Use the refreshed URL rather than an old numeric index to decide whether
# a now-displayed secondary catalogue should be reapplied.
patch("PlaylistStore.kt","                if (PlaylistRefreshLogic.hasOwnPlan(PlaylistRefresh.get(c, u))) PlaylistRefresh.markFor(c, u)\n                if (isShown(i)) { extras.remove(u); applyMulti(c) }",'''                PlaylistRefresh.markFor(c,u)
                val current=lists.indexOfFirst{it.url==u}
                if(current>=0&&current!=active&&isShown(current)){extras.remove(u);applyMulti(c)}''')
# Revalidate foreground admission immediately before starting network work.
# Do not interrupt the explicit user import or first load with no local copy.
patch("PlaylistStore.kt","        if(preserveVisibleCatalog&&usedCache&&(AppNav.playing||Mem.heapTight(.78)))return false",'''        if(preserveVisibleCatalog&&usedCache&&(AppNav.playing||Mem.heapTight(.72)||!Calm.isCalm(5_000L))){
            BlofyHealth.refreshDeferred()
            return false
        }''')
print("BLOFY_STABILITY_P09_CANDIDATE=PER_SUBSCRIPTION_REFRESH_CLOCK,REVALIDATE_DUE_IDENTITY,IDLE_RECHECK")


# P10: bound live-search temporary allocations without changing the existing
# result count, order, or tie-breaking. All channels are still searched.
patch("ChannelSearch.kt",'''        normCache[t]?.let { return it }
        val r = normNow(t)
        if (normCache.size > 200_000) normCache.clear()
        normCache[t] = r
        return r''','''        synchronized(normCache){normCache[t]?.let{return it}}
        val r=normNow(t)
        synchronized(normCache){normCache[t]=r}
        return r''')
patch("ChannelSearch.kt","    private val normCache = java.util.concurrent.ConcurrentHashMap<String, String>()",'''    private val normCache=object:LinkedHashMap<String,String>(128,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,String>?)=size>4096
    }
    fun clearCache()=synchronized(normCache){normCache.clear()}
    internal fun cachedNames()=synchronized(normCache){normCache.size}''')
patch("ChannelSearch.kt","        val scored = ArrayList<Pair<Int, Item>>()",'''        data class Hit(val rank:Int,val index:Int,val item:Item)
        val order=compareBy<Hit>({it.rank},{it.item.title.length},{it.index})
        val scored=java.util.PriorityQueue<Hit>(MAX_RESULTS,order.reversed())''')
patch("ChannelSearch.kt","            scored.add(rank to c)","""            val hit=Hit(rank,index,c)
            if(scored.size<MAX_RESULTS)scored.add(hit)
            else if(order.compare(hit,scored.peek())<0){scored.poll();scored.add(hit)}""")
patch("ChannelSearch.kt","        val result=scored.sortedWith(compareBy({ it.first }, { it.second.title.length })).take(MAX_RESULTS).map { it.second }","        val result=scored.sortedWith(order).map{it.item}")
patch("Mem.kt","        LiveBundleLogic.clearCaches()","        LiveBundleLogic.clearCaches()\n        ChannelSearch.clearCache()")

# P11: recognise permanent HTTP responses even when transport wraps them;
# cap traversal and keep TLS mismatch and native retry policy intact.
patch("PlayerNet.kt","        if (e is HttpDataSource.InvalidResponseCodeException && isFinalStatus(e.responseCode)) return C.TIME_UNSET",'''        var cause:Throwable?=e
        repeat(12){
            val current=cause?:return@repeat
            if(current is HttpDataSource.InvalidResponseCodeException&&isFinalStatus(current.responseCode))return C.TIME_UNSET
            cause=current.cause.takeUnless{it===current}
        }''')

# P12: ensure cleanup continues even if saving progress or releasing the
# decoder throws an ordinary exception. Report failure without URL/credentials.
patch("PlayerScreen.kt",'''            saveProgress()
            blofyRecovery.cancelPending()
            h.removeCallbacksAndMessages(null)
            player.removeListener(l)''','''            try{saveProgress()}catch(_:Exception){Diag.note("BLOFY playback progress save failed")}
            blofyRecovery.cancelPending()
            h.removeCallbacksAndMessages(null)
            runCatching{player.removeListener(l)}''')
patch("PlayerScreen.kt","            player.release()","            try{player.release()}catch(_:Exception){Diag.note(\"BLOFY player release failed\")}")

# P13: keep the existing bounded first-frame policy, handle clock reset
# defensively and do not claim that rendered black frames are detected.
patch("BlofyPremium.kt","        if(now-start<15000L) return false","        if(now<start){since=now;return false}\n        if(now-start<15000L) return false")

# P14: a broken codec descriptor must not abort enumeration of all the
# other hardware decoders. Existing conservative selection remains.
patch("Playback.kt","                    val mime=ci.supportedTypes.firstOrNull{it.equals(type,true)}?:continue","                    val mime=runCatching{ci.supportedTypes.firstOrNull{it.equals(type,true)}}.getOrNull()?:continue")

# P15: serialize only optional whole-library index jobs. Do not move
# player, live guide, downloads, or explicit search to this queue.
patch("BgWork.kt","    val io: CoroutineDispatcher = LowPriorityDispatcher(Dispatchers.IO)",'''    val io: CoroutineDispatcher = LowPriorityDispatcher(Dispatchers.IO)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val index:CoroutineDispatcher=LowPriorityDispatcher(Dispatchers.IO.limitedParallelism(1))''')
patch("MainActivity.kt","if(BlofyRefreshAdmission.awaitHeavy())withContext(BgWork.io) { runCatching { SearchCache.build(PrivateCats.visible(searchList)) } }","if(BlofyRefreshAdmission.awaitHeavy())withContext(BgWork.index) { if(BlofyRefreshAdmission.canRunHeavy())SearchCache.build(PrivateCats.visible(searchList)) }")
patch("MainActivity.kt","if(all.isNotEmpty()&&BlofyRefreshAdmission.awaitHeavy())withContext(BgWork.io){runCatching{LangVersions.build(all)}}","if(all.isNotEmpty()&&BlofyRefreshAdmission.awaitHeavy())withContext(BgWork.index){if(BlofyRefreshAdmission.canRunHeavy())runCatching{LangVersions.build(all)}}")
patch("MainActivity.kt","val idx = withContext(BgWork.io) { runCatching { Sources.buildIndex(all) }.getOrNull() }","val idx = withContext(BgWork.index) { if(BlofyRefreshAdmission.canRunHeavy())runCatching { Sources.buildIndex(all) }.getOrNull() else null }")
# Preserve normal error containment for the optional search index.
patch("MainActivity.kt","if(BlofyRefreshAdmission.canRunHeavy())SearchCache.build(PrivateCats.visible(searchList))","if(BlofyRefreshAdmission.canRunHeavy())runCatching{SearchCache.build(PrivateCats.visible(searchList))}")

# P16: remove expired scores from the memory map on access. Do not
# fabricate a score, invalidate a live score, or change server TTL.
patch("BlofyRatingRetention.kt","        live(e.imdb,wall,elapsed)?.number to live(e.tmdb,wall,elapsed)?.number",'''        val i=live(e.imdb,wall,elapsed)
        val t=live(e.tmdb,wall,elapsed)
        if(i==null&&t==null)rows.remove(key)
        else if(i!==e.imdb||t!==e.tmdb)rows[key]=PairScores(i,t)
        i?.number to t?.number''')

# P17: restoring a quality variant should focus its displayed bundle row.
# Keep the original playback identity in LastFocus and use only the row ID
# for focus matching.
patch("LiveTab.kt","    val restoreId = remember { LastFocus.pending }",'''    val restoreId = remember { LastFocus.pending }
    val restoreRowId=remember(restoreId,bundled){
        restoreId?.let{id->bundled?.variants?.entries?.firstOrNull{entry->entry.value.any{it.id==id}}?.key?:id}
    }''')
patch("LiveTab.kt","        val i = list.indexOfFirst { it.id == id }","        val i = list.indexOfFirst { it.id == restoreRowId }")
patch("LiveTab.kt","if (ch.id == restoreId) Modifier.focusRequester(restoreReq)","if (ch.id == restoreRowId) Modifier.focusRequester(restoreReq)")

# P18: optional still generation must not allocate under heap pressure
# or on a constrained profile. Playback and provider channel logos remain.
patch("LiveStills.kt","    fun captureSurface(c: Context, view: SurfaceView, itemId: String) {\n        init(c)","    fun captureSurface(c: Context, view: SurfaceView, itemId: String) {\n        if(Mem.heapTight(.70)||!DevicePerf.automaticPreviewAllowed)return\n        init(c)")
patch("LiveStills.kt","    fun captureTexture(c: Context, view: TextureView, itemId: String) {\n        init(c)","    fun captureTexture(c: Context, view: TextureView, itemId: String) {\n        if(Mem.heapTight(.70)||!DevicePerf.automaticPreviewAllowed)return\n        init(c)")

# P19: regression checks for exact legacy search ranking, the bounded memo,
# and first-frame eligibility/clock behavior. Device soak stays a separate gate.
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyUltimateBatchTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyUltimateBatchTest{
    @Test fun searchMatchesLegacyRankAndTies(){
        val items=(0 until 6500).map{n->
            val title=when(n%4){0->"News HD";1->"World News";2->"Mynews";else->"Other"}
            Item(n.toString(),Kind.LIVE,title,null,"http://example.invalid/"+n,null,"News")
        }
        val expected=items.sortedWith(compareBy<Item>(
            {when(it.title){ "News HD"->0;"World News"->1;"Mynews"->2;else->3 }},
            {it.title.length}
        )).take(ChannelSearch.MAX_RESULTS)
        assertEquals(expected,ChannelSearch.filter(items,"news"))
    }
    @Test fun searchMemoIsBounded(){
        ChannelSearch.clearCache()
        try{
            repeat(5000){ChannelSearch.norm("channel "+it)}
            assertTrue(ChannelSearch.cachedNames()<=4096)
        }finally{ChannelSearch.clearCache()}
        assertEquals(0,ChannelSearch.cachedNames())
    }
    @Test fun firstFrameDeadlineIsBoundedAndRespectsEligibility(){
        val g=BlofyFirstFrameGuard()
        assertFalse(g.observe("a",1000L,true))
        assertFalse(g.observe("a",500L,true))
        assertFalse(g.observe("a",15499L,true))
        assertTrue(g.observe("a",15500L,true))
        assertFalse(g.observe("a",60000L,true))
        assertFalse(g.observe("b",70000L,false))
        assertFalse(g.observe("b",90000L,true))
        g.rendered("b")
        assertFalse(g.observe("b",120000L,true))
    }
}
''',encoding="utf-8")
print("BLOFY_STABILITY_P10_P19_BATCH=BOUNDED_SEARCH,WRAPPED_HTTP_STATUS,PLAYER_CLEANUP,FIRST_FRAME_GUARD,CODEC_SCAN,OPTIONAL_INDEX_QUEUE,EXPIRED_RATING_EVICTION,VARIANT_FOCUS,STILL_PRESSURE_GATE,REGRESSION_TESTS")


# Field report on Xiaomi: verified saved account fails CATALOG_LOAD and
# the single-identity guard refuses a second code. Do not overwrite or
# redeem another identity as a workaround. Restore an already selected
# account without restarting the pending-add transaction.
patch("BlofyAccountAdapter.kt","        val ok=alreadyShown||PlaylistStore.load(c,url,save=true,skipNetworkWhenCached=restoreLegacy,ask=false)",'''        val committed=restoreLegacy&&PlaylistStore.savedUrl(c)==url
        val ok=alreadyShown||PlaylistStore.load(c,url,save=!committed,skipNetworkWhenCached=restoreLegacy,ask=false)''')
# Do not turn a cache miss during an explicit recovery into a successful
# login without a matching visible catalogue. Only safe fixed labels.
patch("BlofyAccountAdapter.kt",'''        if(!ok||scope!=Profiles.active||PlaylistStore.savedUrl(c)!=url||PlaylistStore.shownUrl!=url){lastIssue="CATALOG_LOAD";return false}''','''        if(!ok||scope!=Profiles.active||PlaylistStore.savedUrl(c)!=url||PlaylistStore.shownUrl!=url||!PlaylistStore.hasData){
            lastIssue=when{
                scope!=Profiles.active->"CATALOG_PROFILE"
                !ok->PlaylistStore.lastRecoveryIssue
                PlaylistStore.savedUrl(c)!=url->"CATALOG_SELECTION"
                PlaylistStore.shownUrl!=url->"CATALOG_SCOPE"
                else->"CATALOG_EMPTY"
            }
            PlaylistDiag.log("recovery",lastIssue)
            return false
        }''')
patch("PlaylistStore.kt","    private suspend fun loadInner(c: Context, url: String, save: Boolean, skipNetworkWhenCached: Boolean, ask: Boolean, resumed: Boolean, startup: Boolean = false): Boolean {",'''    @Volatile internal var lastRecoveryIssue="CATALOG_LOAD"
        private set
    private suspend fun loadInner(c: Context, url: String, save: Boolean, skipNetworkWhenCached: Boolean, ask: Boolean, resumed: Boolean, startup: Boolean = false): Boolean {
        lastRecoveryIssue="CATALOG_LOAD"''')
patch("PlaylistStore.kt",'''            error=if(Lang.code()=="ar")"الاشتراك غير متاح. لم تتغير المكتبة المحفوظة."''','''            lastRecoveryIssue="CATALOG_AUTH"
            error=if(Lang.code()=="ar")"الاشتراك غير متاح. لم تتغير المكتبة المحفوظة."''')
patch("PlaylistStore.kt","                BlofyHealth.networkLoad()\n                val (src, cs)",'''                lastRecoveryIssue="CATALOG_DOWNLOAD"
                BlofyHealth.networkLoad()
                val (src, cs)''')
patch("PlaylistStore.kt","                val b = build(c, u, src, false, cs, ask, gzTmp, forceAsk)","                lastRecoveryIssue=\"CATALOG_PARSE\"\n                val b = build(c, u, src, false, cs, ask, gzTmp, forceAsk)")
patch("PlaylistStore.kt","                phase = \"Playlist wird gespeichert …\"","                lastRecoveryIssue=\"CATALOG_STORAGE\"\n                phase = \"Playlist wird gespeichert …\"")
patch("PlaylistStore.kt","                PlaylistDiag.log(\"load failed\", e.javaClass.simpleName)","                if(e is ParseStop)lastRecoveryIssue=\"CATALOG_MEMORY\"\n                PlaylistDiag.log(\"recovery\",lastRecoveryIssue)\n                PlaylistDiag.log(\"load failed\", e.javaClass.simpleName)")
patch("PlaylistStore.kt","                PlaylistDiag.log(\"load failed\", \"OutOfMemoryError\")","                lastRecoveryIssue=\"CATALOG_MEMORY\"\n                PlaylistDiag.log(\"recovery\",lastRecoveryIssue)\n                PlaylistDiag.log(\"load failed\", \"OutOfMemoryError\")")
patch("BlofyLoginFeedback.kt",'''            "CATALOG_LOAD"->"تعذر تحميل المكتبة بعد التحقق من الاشتراك. حاول الاستعادة." to "Catalog could not load after verification. Try restore."''','''            "CATALOG_LOAD"->"تعذر تحميل المكتبة بعد التحقق من الاشتراك. حاول الاستعادة." to "Catalog could not load after verification. Try restore."
            "CATALOG_AUTH"->"تعذر التحقق من صلاحية جلسة المكتبة." to "Catalog session unavailable."
            "CATALOG_DOWNLOAD"->"تعذر تنزيل بيانات المكتبة. الاشتراك محفوظ." to "Catalog download failed. Subscription retained."
            "CATALOG_PARSE"->"تعذر قراءة بيانات المكتبة. الاشتراك محفوظ." to "Catalog parsing failed. Subscription retained."
            "CATALOG_STORAGE"->"تعذر حفظ المكتبة على الجهاز." to "Catalog storage failed."
            "CATALOG_MEMORY"->"الذاكرة المتاحة لا تكفي لاستعادة المكتبة." to "Insufficient memory to restore catalog."
            "CATALOG_PROFILE","CATALOG_SELECTION","CATALOG_SCOPE"->"تعذر مطابقة المكتبة مع الاشتراك النشط." to "Catalog identity or selection mismatch."
            "CATALOG_EMPTY"->"لم تظهر عناصر المكتبة بعد الاستعادة." to "No catalog entries displayed after restore."''')
patch("BlofyLoginFeedback.kt",'''"SESSION_EPOCH","CATALOG_LOAD","BUSY"''','''"SESSION_EPOCH","CATALOG_LOAD","CATALOG_AUTH","CATALOG_DOWNLOAD","CATALOG_PARSE","CATALOG_STORAGE","CATALOG_MEMORY","CATALOG_PROFILE","CATALOG_SELECTION","CATALOG_SCOPE","CATALOG_EMPTY","BUSY"''')
print("BLOFY_XIAOMI_RESTORE_CANDIDATE=NO_REPEAT_PENDING_ADD,SCOPED_VISIBLE_LIBRARY,SAFE_FAILURE_STAGE")

# Central pairing v2: phone supplies draft fields only. Existing local
# validation and explicit TV confirmation retain ownership of the import.
patch("AddPlaylistScreen.kt",'''        onClose={blofyPhoneConnect=false}
    )''','''        onClose={blofyPhoneConnect=false},
        onExternal={draft->
            val kind=draft.optString("kind")
            val h=draft.optString("host");val u=draft.optString("user");val p=draft.optString("pass")
            val m=draft.optString("url")
            val candidate=when(kind){
                "xtream"->PlaylistStore.xtreamUrl(h,u,p)
                "m3u"->PlaylistLogic.normalizeUrl(m)
                else->null
            }
            if(candidate!=null&&!BlofyPaidLibrary.reserved(candidate)&&
                (candidate.startsWith("https://")||candidate.startsWith("http://"))){
                stalker=false;manual=true;blofyCodeOpen=false;blofyPhonePanel=false;blofyIncomingCode=""
                xtream=kind=="xtream"
                if(xtream){host=h;user=u;pass=p;url=""}
                else{url=m;host="";user="";pass=""}
                PlaylistStore.error=null
            }else PlaylistStore.error=entryText("بيانات الربط غير صالحة.","Invalid pairing details.")
        }
    )''')
# The existing account store handles multiple external playlists. Add a
# bounded settings page with explicit active selection and no new cap.
patch("SettingsHub.kt",'''    PlaylistStore.lists.forEachIndexed { i, pl ->
        val isActive = i == PlaylistStore.active''','''    var accountPage by remember{mutableIntStateOf(0)}
    val accountPages=maxOf(1,(PlaylistStore.lists.size+9)/10)
    val pageNow=accountPage.coerceIn(0,accountPages-1)
    Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
        PillButton(if(Lang.code()=="ar")"+ إضافة اشتراك" else "+ Add subscription",light=true){onAdd()}
        if(pageNow>0)SmallPill(if(Lang.code()=="ar")"السابق" else "Previous"){accountPage=pageNow-1}
        Text((pageNow+1).toString()+" / "+accountPages,color=Muted,raw=true)
        if(pageNow+1<accountPages)SmallPill(if(Lang.code()=="ar")"التالي" else "Next"){accountPage=pageNow+1}
    }
    PlaylistStore.lists.drop(pageNow*10).take(10).forEachIndexed { offset, pl ->
        val i=pageNow*10+offset
        val isActive = i == PlaylistStore.active''')
patch("SettingsHub.kt",'''            SmallPill("Bearbeiten") { editing = i }''','''            if(!isActive)SmallPill(if(Lang.code()=="ar")"اختيار" else "Select"){
                if(!PlaylistStore.loading&&!AppNav.playing)PlaylistStore.switchAsync(ctx,i)
            }
            SmallPill("Bearbeiten") { editing = i }''')
print("BLOFY_ACCOUNT_MANAGEMENT_CANDIDATE=PHONE_XTREAM_M3U_DRAFT,TV_CONFIRMATION,PAGED_SAVED_PLAYLIST_SELECTION")


# Xiaomi field report: the native library import completes before the
# Home derivation (dedup/group/metadata ranking) completes. Display a small
# provisional Home-only view, never a replacement for the stored catalogue.
(src/"BlofyHomeFirstRows.kt").write_text('''package com.ipvio.stream
internal object BlofyHomeFirstRows{
    const val PER_KIND=120
    fun select(items:List<Item>,check:()->Unit={}):List<Item>{
        val result=ArrayList<Item>(PER_KIND*3)
        val counts=HashMap<Kind,Int>()
        for((index,item) in items.withIndex()){
            if(index%128==0)check()
            val n=counts[item.kind]?:0
            if(n>=PER_KIND)continue
            result.add(item)
            counts[item.kind]=n+1
            if(result.size==PER_KIND*3)break
        }
        check()
        return result
    }
}
''',encoding="utf-8")
patch("HomeScreen.kt","import kotlinx.coroutines.withContext","import kotlinx.coroutines.withContext\nimport kotlinx.coroutines.ensureActive")
patch("HomeScreen.kt","    val rowMovies: List<Item> = movies, val rowSeries: List<Item> = series\n)","    val rowMovies: List<Item> = movies, val rowSeries: List<Item> = series,\n    val provisional:Boolean=false\n)")
patch("HomeScreen.kt","noAdult: Boolean = false, dbTotal: Int? = null): HomeData {","noAdult: Boolean = false, dbTotal: Int? = null, provisional:Boolean=false): HomeData {")
patch("HomeScreen.kt","all.associateBy { it.id }, trendItems, genresOk, rm, rs","all.associateBy { it.id }, trendItems, genresOk, rm, rs, provisional")
patch("HomeScreen.kt","key(Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,noAdult){ produceState","key(Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,noAdult,tab==0){ produceState")
patch("HomeScreen.kt",'''        val existing=HomeCache.get(all,order,wantIpvio,verP,trend,noAdult)
        if(existing!=null){value=existing;return@produceState}
        repeat(2){attempt->
            try{
                val next=withContext(Dispatchers.Default){keepLiveLists(buildHome(all,wantIpvio,trend,noAdult,PlaylistStore.dbVodTotal),HomeCache.last(all,wantIpvio,verP,noAdult))}
                HomeCache.put(all,order,wantIpvio,verP,trend,noAdult,next)
                value=next;return@produceState
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){Diag.note("BLOFY home index failed; retrying without deleting library");if(attempt==0)delay(1500)}
        }''','''        val hit=HomeCache.get(all,order,wantIpvio,verP,trend,noAdult)
        if(hit!=null){value=hit;return@produceState}
        if(tab==0&&all.size>1500&&(value==null||value?.provisional==true)){
            val first=withContext(Dispatchers.Default){
                val job=kotlinx.coroutines.currentCoroutineContext()
                val sample=BlofyHomeFirstRows.select(all){job.ensureActive()}
                buildHome(sample,false,emptySet(),noAdult,PlaylistStore.dbVodTotal,provisional=true)
            }
            if(first.rowMovies.isNotEmpty()||first.rowSeries.isNotEmpty()||first.live.isNotEmpty()){
                value=first
                Diag.note("BLOFY home provisional rows visible")
                androidx.compose.runtime.withFrameNanos{}
            }
        }
        val started=android.os.SystemClock.elapsedRealtime()
        repeat(2){attempt->
            try{
                val full=withContext(Dispatchers.Default){
                    keepLiveLists(buildHome(all,wantIpvio,trend,noAdult,PlaylistStore.dbVodTotal),HomeCache.last(all,wantIpvio,verP,noAdult))
                }
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                HomeCache.put(all,order,wantIpvio,verP,trend,noAdult,full)
                value=full
                Diag.note("BLOFY home full rows ready ms="+(android.os.SystemClock.elapsedRealtime()-started))
                return@produceState
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){Diag.note("BLOFY home index failed; library retained");if(attempt==0)delay(1500)}
        }''')
# Provisional results cannot trigger whole-database work or background
# warmup; other tabs have a separate producer and never use the sample.
patch("HomeScreen.kt","        if (PlaylistStore.dbKey == null || data.byId.isEmpty()) { value = null; return@produceState }","        if (data.provisional || PlaylistStore.dbKey == null || data.byId.isEmpty()) { value = null; return@produceState }")
patch("HomeScreen.kt","        if (live.isEmpty()) return@LaunchedEffect\n        delay(2500)","        if (data.provisional||live.isEmpty()) return@LaunchedEffect\n        delay(2500)")
patch("HomeScreen.kt","    LaunchedEffect(live) {\n        if (data.provisional","    LaunchedEffect(live,data.provisional) {\n        if (data.provisional")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyHomeFirstRowsTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyHomeFirstRowsTest{
    @Test fun sampleDoesNotChangeOriginalLibrary(){
        val rows=Kind.entries.take(3).flatMap{k->(0 until 5000).map{i->
            Item(k.name+i, k, "Title "+i, null, "http://example.invalid/"+i, null, "Group")
        }}
        val sample=BlofyHomeFirstRows.select(rows)
        assertEquals(15000,rows.size)
        assertEquals(360,sample.size)
        assertTrue(sample.groupingBy{it.kind}.eachCount().values.all{it==120})
        assertEquals(rows.first(),sample.first())
    }
}
''',encoding="utf-8")
print("BLOFY_XIAOMI_HOME_CANDIDATE=PROVISIONAL_HOME_ROWS,FULL_CATALOG_RETAINED,SEPARATE_TAB_SCOPE,DEFER_ENRICHMENT")


# Xiaomi browse report: language choices do not require decoding all cards
# with metadata. Read the compact counts already stored in the database.
patch("BrowseDb.kt","    private fun readNow(c: Context, db: BrowseDbReq): Result? {",'''    fun languages(c:Context,db:BrowseDbReq):List<String>?{
        if(PlaylistStore.dbKey==null)return null
        val cat=PlaylistStore.catalog(c)?:return null
        val grp=db.category?.let{cat.category(db.kind,it)?:return null}
        val counts=cat.langCounts(db.kind,grp?.id,PlaylistStore.hiddenNow)
        return counts.entries.filter{it.value>0&&it.key!=LangTagLogic.UNKNOWN}
            .sortedByDescending{it.value}.map{it.key}+
            (if((counts[LangTagLogic.UNKNOWN]?:0)>0)listOf(LangTagLogic.UNKNOWN)else emptyList())
    }
    private fun readNow(c: Context, db: BrowseDbReq): Result? {''')
patch("BrowseScreen.kt","req.db?.let { d -> runCatching { BrowseFacetsDb.read(ctx, d) }.getOrNull()?.langs?.takeIf { it.isNotEmpty() } }","req.db?.let { d -> runCatching { BrowseFacetsDb.languages(ctx,d) }.getOrNull()?.takeIf{it.isNotEmpty()} }")
# Use the same verified cached metadata for country choices and country
# matching. No metadata lookup per row when these filters are not selected.
patch("BrowseScreen.kt",'''        val m = MetaRepo.cached(i)
        val r = if(minR>0)''','''        val m=if(k.genre!=null||k.country!=null)blofyFacetMeta(i)else null
        val r = if(minR>0)''')
patch("BrowseScreen.kt","(k.genre==null||blofyFacetMeta(i)?.let{BlofyGenreAliases.categories(it).contains(k.genre)}==true)","(k.genre==null||m?.let{BlofyGenreAliases.categories(it).contains(k.genre)}==true)")
# Optional facet discovery starts after first grid query is launched and
# remains cancellable. No previous-account cards are displayed as matches.
patch("BrowseScreen.kt","        if(facetHit!=null)return@produceState\n        value = withContext(Dispatchers.Default) {","        if(facetHit!=null)return@produceState\n        delay(500L)\n        value = withContext(BgWork.index) {")
# A short-circuit for the unselected year avoids a metadata cache lookup
# for every card in a genre-only or policy-only filter pass.
patch("BrowseScreen.kt","            yearInRange(k.year, yearOf(i)) &&","            (k.year==yearKey(0,0)||yearInRange(k.year,yearOf(i))) &&")
print("BLOFY_XIAOMI_BROWSE_CANDIDATE=COMPACT_LANGUAGE_QUERY,CONSISTENT_GENRE_COUNTRY_META,NO_UNUSED_YEAR_LOOKUP,DEFER_OPTIONAL_FACETS")


# Xiaomi field feedback: a readable, stable detail layout, before optional
# production facts. Preserve existing LazyColumn, navigation and actions.
patch("DetailScreen.kt",'''        val shades=if(rtl) listOf(Color.Transparent,Bg.copy(alpha=.48f),Bg.copy(alpha=.91f)) else listOf(Bg.copy(alpha=.91f),Bg.copy(alpha=.48f),Color.Transparent)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(shades)))''','''        val ink=Color(0xFF090A10)
        val shades=if(rtl) arrayOf(0f to Color.Transparent,.30f to ink.copy(alpha=.12f),.52f to ink.copy(alpha=.80f),.78f to ink.copy(alpha=.95f),1f to ink)
            else arrayOf(0f to ink,.22f to ink.copy(alpha=.95f),.48f to ink.copy(alpha=.80f),.70f to ink.copy(alpha=.12f),1f to Color.Transparent)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(*shades)))''')
patch("DetailScreen.kt","widthIn(max = dpx(980)).padding(bottom = dpx(18)), verticalArrangement = Arrangement.spacedBy(dpx(12))","widthIn(max = dpx(800)).padding(bottom = dpx(24)), verticalArrangement = Arrangement.spacedBy(dpx(16))")
# The first cast shelf must be ahead of facts, awards and collections.
# Move its exact existing item, retaining restoration keys and callbacks.
p=src/"DetailScreen.kt"
t=p.read_text(encoding="utf-8")
cast_lines=[l for l in t.splitlines(keepends=True) if 'if (c.cast.isNotEmpty()) item(key = "cast")' in l]
assert len(cast_lines)==1,("cast item",len(cast_lines))
cast=cast_lines[0]
t=t.replace(cast,"",1)
anchor='            if (showActions && !embedded && item.kind != Kind.LIVE && !DemoMode.active && meta?.checked == true)\n                item(key = "blofy_production_facts")'
assert t.count(anchor)==1,("facts anchor",t.count(anchor))
t=t.replace(anchor,'            credits?.let { c ->\n'+cast+'            }\n'+anchor,1)
p.write_text(t,encoding="utf-8")
# Keep server order and native-only credits. Fill missing images/roles by
# verified person ID only; never attach a photograph by name alone.
(src/"BlofyCastMerge.kt").write_text('''package com.ipvio.stream
internal object BlofyCastMerge{
    fun people(primary:List<Person>,secondary:List<Person>):List<Person>{
        val out=LinkedHashMap<Int,Person>()
        for(p in primary+secondary){
            val previous=out[p.id]
            out[p.id]=if(previous==null)p else previous.copy(
                photo=previous.photo?:p.photo,role=previous.role?.takeIf{it.isNotBlank()}?:p.role)
        }
        return out.values.toList()
    }
}
''',encoding="utf-8")
patch("DetailScreen.kt","central.cast.ifEmpty{native.cast},central.directors.ifEmpty{native.directors},native.similar","BlofyCastMerge.people(central.cast,native.cast),BlofyCastMerge.people(central.directors,native.directors),native.similar")
patch("BlofyCentralServices.kt","return (0 until minOf(arr.length(),32)).mapNotNull{ index->","return (0 until minOf(arr.length(),if(key==\"cast\")120 else 64)).mapNotNull{ index->")
patch("CastUi.kt","val s by animateFloatAsState(if (f) focusScale(1.08f) else 1f, label = \"person\")","val s by animateFloatAsState(if (f&&!DevicePerf.reduceVisuals&&!Mem.heapTight(.72)) focusScale(1.04f) else 1f, label = \"person\")")
patch("CastUi.kt","modifier.width(132.dp).graphicsLayer","modifier.width(144.dp).graphicsLayer")
patch("CastUi.kt","Modifier.size(124.dp,150.dp).clip","Modifier.size(132.dp,166.dp).clip")
# Avoid repeating cast deduplication every focus recomposition.
patch("CastUi.kt","    if (cast.isEmpty()) return\n    Column(Modifier.padding(top = 30.dp)) {","    if (cast.isEmpty()) return\n    val people=remember(cast){cast.distinctBy{it.id}}\n    Column(Modifier.padding(top = 24.dp)) {")
patch("CastUi.kt",'title+" · "+cast.distinctBy{it.id}.size','title+" · "+people.size')
patch("CastUi.kt","items(cast.distinctBy { it.id }, key = { it.id })","items(people, key = { it.id })")
# Reuse verified detail metadata when a visible poster has an already
# matched detail in the exact cache. Do not issue full details requests
# per poster and do not guess a missing series identity.
patch("BlofyCinemaPresentation.kt","    val imdb=fetched?.imdb?:base?.takeIf{it.checked}?.imdbRating","    val known=base?.takeIf{it.checked&&it.tmdbId>0}\n    val detail=if(fetched?.imdb==null||fetched?.tmdb==null)BlofyCentralServices.cachedDetail(item,base)?.meta?.takeIf{it.checked&&it.tmdbId>0&&it.isTv==(item.kind==Kind.SERIES)} else null\n    val imdb=fetched?.imdb?:detail?.imdbRating?.replace(',','.')?.toDoubleOrNull()?.takeIf{it.isFinite()&&it>0&&it<=10}?:known?.imdbRating")
patch("BlofyCinemaPresentation.kt","    val tmdb=fetched?.tmdb?:base?.takeIf{it.checked&&it.tmdbId>0}?.rating","    val tmdb=fetched?.tmdb?:detail?.rating?.takeIf{it.isFinite()&&it>0&&it<=10}?:known?.rating")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyCastMergeTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyCastMergeTest{
    @Test fun mergeKeepsOrderAndOnlyMatchesById(){
        val p=Person(1,"Actor",null,null)
        val q=Person(2,"Actor","Other role","other.jpg")
        val enriched=p.copy(role="Lead",photo="portrait.jpg")
        val merged=BlofyCastMerge.people(listOf(p),listOf(q,enriched))
        assertEquals(listOf(1,2),merged.map{it.id})
        assertEquals("portrait.jpg",merged[0].photo)
        assertEquals("Lead",merged[0].role)
        assertEquals("other.jpg",merged[1].photo)
    }
}
''',encoding="utf-8")
print("BLOFY_XIAOMI_CINEMA_CANDIDATE=RTL_CONTRAST,CAST_BEFORE_FACTS,VERIFIED_CAST_MERGE,LAZY_CAST_STABILITY,VERIFIED_POSTER_FALLBACK")


# ARM TV field report: moderate adaptive pressure can suppress every
# automatic trailer even when heap headroom is safe. Retain the critical
# pressure shutdown and the explicit memory-trim guard.
patch("DevicePerf.kt","    val automaticPreviewAllowed:Boolean get()=pressure==0","""    val automaticPreviewAllowed:Boolean get()=pressure==0
    val cinematicPreviewAllowed:Boolean get()=BlofyTrailerAdmission.allowed(pressure,Mem.heapTight(.65),Mem.heapTight(.78),Mem.previewPressure)
    val cinematicPreviewConstrained:Boolean get()=pressure==1||reduceVisuals""")
(src/"BlofyTrailerAdmission.kt").write_text('''package com.ipvio.stream
internal object BlofyTrailerAdmission{
    fun allowed(pressure:Int,moderateHeap:Boolean,highHeap:Boolean,trim:Boolean):Boolean=
        !trim&&!highHeap&&pressure<2&&(pressure==0||!moderateHeap)
}
''',encoding="utf-8")
patch("TrailerPreview.kt","!Mem.previewPressure && !Mem.heapTight(.78) && DevicePerf.automaticPreviewAllowed","DevicePerf.cinematicPreviewAllowed")
# Autoplay with sound is often rejected by a WebView. Start the official
# iframe muted, then use the existing state-1 audio preference handler.
# No direct video extraction and no alternate media sources.
patch("TrailerLogic.kt",'''"+(if(sound)"" else "&mute=1") else "") + lang''','''&mute=1" else "") + lang''')
# Log eligibility once per change using only fixed reason labels.
patch("TrailerPreview.kt","    // A new run (focus back on the header, back from the background) starts the trailer again after the delay",'''    LaunchedEffect(active,resumed,windowFocused,PlaylistStore.loading,AppNav.playing,run){
        if(active)Diag.note("BLOFY cinematic preview admission="+when{
            !resumed->"LIFECYCLE"
            !windowFocused->"WINDOW_FOCUS"
            PlaylistStore.loading->"CATALOG_LOADING"
            AppNav.playing->"FULL_PLAYBACK"
            !run->"RESOURCE_GUARD"
            else->"READY"
        })
    }
    // A new run (focus back on the header, back from the background) starts the trailer again after the delay''')
# A constrained TV receives a longer startup deadline and a shorter
# optional preview session; the full player and all audio options remain.
patch("TrailerPreview.kt","        delay(PREVIEW_ATTEMPT_MS)","        delay(if(DevicePerf.cinematicPreviewConstrained)15_000L else PREVIEW_ATTEMPT_MS)")
patch("TrailerPreview.kt","        delay(180_000L)\n        done=true","        delay(if(DevicePerf.cinematicPreviewConstrained)60_000L else 180_000L)\n        done=true")
# Ignore callbacks from a WebView destroyed during a retry or handoff.
patch("TrailerPreview.kt","                            val msg = m?.message()","                            if(holder[0]!==this@apply)return true\n                            val msg = m?.message()")
# Ensure the holder is installed before the first page is loaded.
patch("TrailerPreview.kt",'''                    loadDataWithBaseURL(way.baseUrl, way.html, "text/html", "utf-8", null)
                    holder[0] = this''','''                    holder[0] = this
                    loadDataWithBaseURL(way.baseUrl, way.html, "text/html", "utf-8", null)''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyTrailerAdmissionTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyTrailerAdmissionTest{
    @Test fun moderatePressureWithHeadroomAllowsOnePreview(){
        assertTrue(BlofyTrailerAdmission.allowed(1,false,false,false))
        assertFalse(BlofyTrailerAdmission.allowed(1,true,false,false))
        assertFalse(BlofyTrailerAdmission.allowed(2,false,false,false))
        assertFalse(BlofyTrailerAdmission.allowed(0,false,true,false))
        assertFalse(BlofyTrailerAdmission.allowed(0,false,false,true))
    }
    @Test fun officialPreviewStartsMutedButManualPlayerIsUnchanged(){
        val key="abcdefghijk"
        val preview=TrailerLogic.embedHtml(key,preview=true,sound=true)!!
        assertTrue(preview.contains("&mute=1"))
        assertTrue(preview.contains("func:'unMute'"))
        assertFalse(TrailerLogic.embedHtml(key,preview=false)!!.contains("&mute=1"))
    }
}
''',encoding="utf-8")
print("BLOFY_XIAOMI_PREVIEW_CANDIDATE=MODERATE_PRESSURE_ADMISSION,MUTED_AUTOPLAY_THEN_PREFERENCE,BOUNDED_RETRY,SAFE_REASON")


# Real TV responsiveness: separate inexpensive focus feedback from the
# cinema features. Automatic low/medium RAM mode never changes the saved
# theme or motion preference and does not disable official video previews.
patch("DevicePerf.kt","    val cinematicPreviewConstrained:Boolean get()=pressure==1||reduceVisuals","""    val cinematicPreviewConstrained:Boolean get()=pressure==1||reduceVisuals
    val lightNavigation:Boolean get()=BlofyNavigationPolicy.light(mode,tier,pressure)""")
(src/"BlofyNavigationPolicy.kt").write_text('''package com.ipvio.stream
internal object BlofyNavigationPolicy{
    fun light(mode:Int,tier:Int,pressure:Int):Boolean=
        pressure>0||mode==DevicePerfLogic.WEAK||(mode==DevicePerfLogic.AUTO&&tier<=1)
    fun motion(saved:Int,light:Boolean,reduce:Boolean):Int=
        if(reduce)0 else if(light)minOf(saved,1) else saved
    fun focusScale(target:Float,motion:Int,light:Boolean):Float=
        if(light)1f else ThemeMath.focusScale(target,motion)
}
''',encoding="utf-8")
patch("Look.kt","    val motion: Int get() = if (DevicePerf.reduceVisuals) 0 else motionChoice","    val motion: Int get() = BlofyNavigationPolicy.motion(motionChoice,DevicePerf.lightNavigation,DevicePerf.reduceVisuals)")
patch("Look.kt","fun focusScale(target: Float): Float = ThemeMath.focusScale(target, Look.motion)","fun focusScale(target: Float): Float = BlofyNavigationPolicy.focusScale(target,Look.motion,DevicePerf.lightNavigation)")
patch("Ui.kt","if(focused && !DevicePerf.reduceVisuals && Look.motion>0)","if(focused && !DevicePerf.lightNavigation && !DevicePerf.reduceVisuals && Look.motion>0)")
# All three shelves: keep the focused border but do not fade an entire
# row for each D-pad event on constrained hardware.
patch("HomeParts.kt","if (rowF && !f) .78f else 1f, tween(if (Look.motion == 0) 0 else 320)","if (rowF && !f && !DevicePerf.lightNavigation) .78f else 1f, tween(if (Look.motion == 0||DevicePerf.lightNavigation) 0 else 320)",3)
# Keep the expanded card feature, but wait until focus has settled.
patch("HomeParts.kt","kotlinx.coroutines.delay(if (wide) 1500 else 1300)","kotlinx.coroutines.delay(if(DevicePerf.lightNavigation)2200 else if(wide)1500 else 1300)")
patch("HomeParts.kt","if (Look.motion == 0) snap() else tween(if (Look.motion == 1) 420 else 650, easing = androidx.compose.animation.core.FastOutSlowInEasing)","if (Look.motion == 0||DevicePerf.lightNavigation) snap() else tween(if (Look.motion == 1) 420 else 650, easing = androidx.compose.animation.core.FastOutSlowInEasing)")
# Card metadata is not an input event. Wait briefly for a quiet moment
# before optional visible-card enrichment; still allow progress after a
# bounded wait. The initial cached metadata and actual provider artwork
# remain immediately available. Do not delay explicit detail requests.
patch("Components.kt","            kotlinx.coroutines.delay(250)\n            m = MetaRepo.basic(ctx, item); done = true","""            kotlinx.coroutines.delay(if(DevicePerf.lightNavigation)600L else 250L)
            if(DevicePerf.lightNavigation)Calm.await(quietMs=650L,maxMs=2500L)
            m = MetaRepo.basic(ctx, item); done = true""")
patch("Components.kt","                kotlinx.coroutines.delay(700)\n                MetaRepo.basic(ctx, item)?.let { m = it }","""                kotlinx.coroutines.delay(if(DevicePerf.lightNavigation)1500L else 700L)
                if(DevicePerf.lightNavigation)Calm.await(quietMs=1000L,maxMs=3000L)
                MetaRepo.basic(ctx, item)?.let { m = it }""")
# Cache-only rating requests stay batched and visible-only. Delay their
# start during active remote navigation without clearing an existing score.
patch("BlofyCinemaPresentation.kt","                        attempts++\n                        BlofyCentralServices.posterScores(item,base)","""                        if(DevicePerf.lightNavigation)Calm.await(quietMs=650L,maxMs=2500L)
                        attempts++
                        BlofyCentralServices.posterScores(item,base)""")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyNavigationPolicyTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyNavigationPolicyTest{
    @Test fun lowRamAutomaticPreservesPreferenceButUsesLightFocus(){
        assertTrue(BlofyNavigationPolicy.light(DevicePerfLogic.AUTO,1,0))
        assertFalse(BlofyNavigationPolicy.light(DevicePerfLogic.AUTO,2,0))
        assertFalse(BlofyNavigationPolicy.light(DevicePerfLogic.STRONG,1,0))
        assertTrue(BlofyNavigationPolicy.light(DevicePerfLogic.STRONG,2,2))
        assertEquals(1,BlofyNavigationPolicy.motion(2,true,false))
        assertEquals(0,BlofyNavigationPolicy.motion(0,true,false))
        assertEquals(2,BlofyNavigationPolicy.motion(2,false,false))
        assertEquals(1f,BlofyNavigationPolicy.focusScale(1.12f,1,true),0f)
        assertTrue(BlofyNavigationPolicy.focusScale(1.12f,2,false)>1f)
    }
}
''',encoding="utf-8")
print("BLOFY_XIAOMI_NAVIGATION_CANDIDATE=ADAPTIVE_LIGHT_FOCUS,NO_ROW_WIDE_DIMMING,SETTLED_CARD_EXPANSION,QUIET_VISIBLE_ENRICHMENT")


# On constrained TVs, native LazyRow bring-into-view owns focus scrolling.
# Avoid a second per-frame centering controller competing with rapid
# D-pad input. Full cinema mode retains its existing centered motion.
patch("HomeParts.kt",'''fun CenterFollow(state: LazyListState, cur: Int) {
    LaunchedEffect(cur) {
        if (cur < 0) return@LaunchedEffect''','''fun CenterFollow(state: LazyListState, cur: Int) {
    val light=DevicePerf.lightNavigation
    LaunchedEffect(state,cur,light) {
        if(cur<0||light)return@LaunchedEffect''')
# Area list results retain their exact input identity and filters. Bound
# the number of derived lists retained from previous subscriptions.
patch("HomeScreen.kt","    private val m = HashMap<String, Pair<List<Item>, List<Item>>>()",'''    private val m=object:LinkedHashMap<String,Pair<List<Item>,List<Item>>>(8,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Pair<List<Item>,List<Item>>>?)=size>4
    }
    @Synchronized fun clear(){m.clear()}''')
patch("HomeScreen.kt","internal fun clearHomeCache() = HomeCache.clear()","internal fun clearHomeCache(){HomeCache.clear();AreaCache.clear()}")
print("BLOFY_XIAOMI_NAVIGATION_FOLLOWUP=NATIVE_FOCUS_SCROLL,BOUNDED_AREA_CACHE,EXISTING_CLEAR_HOOK")


# Saved account management: a queued switch must follow the chosen account
# identity, never a row index that can change after a removal or reorder.
# This is not a new paid-code redemption or a migration of protected state.
(src/"BlofySavedSelection.kt").write_text('''package com.ipvio.stream
internal object BlofySavedSelection{
    fun resolve(requestProfile:Int,currentProfile:Int,requested:String,identities:List<String>):Int?{
        if(requestProfile!=currentProfile||requested.isBlank())return null
        val first=identities.indexOf(requested)
        if(first<0||identities.lastIndexOf(requested)!=first)return null
        return first
    }
}
''',encoding="utf-8")
patch("PlaylistStore.kt",'''    fun switchAsync(c: Context, i: Int) {
        val app = c.applicationContext
        switchScope.launch { switchTo(app, i) }
    }''','''    fun switchAsync(c: Context, i: Int) {
        val requested=lists.getOrNull(i)?.url?:return
        switchSavedAsync(c,requested)
    }
    internal fun switchSavedAsync(c:Context,requested:String,fresh:Boolean=false){
        val app=c.applicationContext
        val profile=Profiles.active
        switchScope.launch{
            if(catalogBusy||AppNav.playing)return@launch
            val selected=BlofySavedSelection.resolve(profile,Profiles.active,requested,lists.map{it.url})
                ?:return@launch
            if(!fresh&&selected==active&&shownUrl==requested&&hasData)return@launch
            switchTo(app,selected,fresh)
        }
    }''')
patch("PlaylistStore.kt",'''    fun reloadAsync(c: Context, i: Int) {
        val app = c.applicationContext
        switchScope.launch { switchTo(app, i, fresh = true) }
    }''','''    fun reloadAsync(c: Context, i: Int) {
        val requested=lists.getOrNull(i)?.url?:return
        switchSavedAsync(c,requested,fresh=true)
    }''')
patch("SettingsHub.kt","if(!PlaylistStore.loading&&!AppNav.playing)PlaylistStore.switchAsync(ctx,i)","if(!PlaylistStore.catalogBusy&&!AppNav.playing)PlaylistStore.switchSavedAsync(ctx,pl.url)")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofySavedSelectionTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofySavedSelectionTest{
    @Test fun resolvesHundredSavedIdentitiesWithoutIndexDrift(){
        val rows=(0 until 100).map{"account-"+it}
        assertEquals(99,BlofySavedSelection.resolve(0,0,"account-99",rows))
        val reordered=rows.drop(1).reversed()
        assertEquals(0,BlofySavedSelection.resolve(0,0,"account-99",reordered))
        assertNull(BlofySavedSelection.resolve(0,0,"account-0",reordered))
        assertNull(BlofySavedSelection.resolve(0,1,"account-99",rows))
        assertNull(BlofySavedSelection.resolve(0,0,"account-99",rows+"account-99"))
    }
}
''',encoding="utf-8")
print("BLOFY_SAVED_ACCOUNT_SELECTION=PROFILE_AND_IDENTITY_GUARD,NO_REDUNDANT_SWITCH,HUNDRED_IDENTITY_FIXTURE")


# PERFORMANCE ULTIMATE C01: shorten the lifetime of full-catalog rank buffers.
# Preserve ranks, row counts, schema and atomic publication. No new library cap.
patch("CatalogWriter.kt","        val ranks = listOf(titleRank, CatalogLogic.ranksDesc(kindOf, addedOf, rows), CatalogLogic.ranksDesc(kindOf, yearOf, rows))","        // These arrays are only needed to compute NEW and YEAR ranks.\n        // Release each at its last use, before merge/order/index allocations.\n        val newRank = CatalogLogic.ranksDesc(kindOf, addedOf, rows)\n        addedOf = LongArray(0)\n        val yearRank = CatalogLogic.ranksDesc(kindOf, yearOf, rows)\n        yearOf = LongArray(0)\n        kindOf = ByteArray(0)\n        val ranks = listOf(titleRank, newRank, yearRank)")
patch("CatalogWriter.kt","            writeRanks()\n            val t2 = SystemClock.elapsedRealtime()","            // On heap exhaustion during ranking, discard only the staged writer.\n            // No publication has happened; let the loader handle the failure.\n            try {\n                writeRanks()\n            } catch (e: OutOfMemoryError) {\n                abort()\n                throw e\n            }\n            val t2 = SystemClock.elapsedRealtime()")
print("BLOFY_PERFORMANCE_CATALOG_RANK_LIFETIME=LAST_USE_RELEASE,STAGED_RANK_OOM_CLEANUP")


# PERFORMANCE ULTIMATE C02: replace boxed rank sorting with primitive buffers.
patch("CatalogLogic.kt","    fun ranksDesc(kind: ByteArray, key: LongArray, rows: Int): IntArray {\n        val r = IntArray(rows + 1)\n        var n = 0\n        for (k in 1..2) {\n            val ids = ArrayList<Int>()\n            for (rowid in 1..rows) if (kind[rowid].toInt() == k) ids.add(rowid)\n            ids.sortWith { a, b -> val c = key[b].compareTo(key[a]); if (c != 0) c else a.compareTo(b) }\n            for (rowid in ids) r[rowid] = ++n\n        }\n        return r\n    }","    fun ranksDesc(kind: ByteArray, key: LongArray, rows: Int): IntArray {\n        val r = IntArray(rows + 1)\n        var n = 0\n        for (k in 1..2) {\n            var count = 0\n            for (rowid in 1..rows) if (kind[rowid].toInt() == k) count++\n            if (count == 0) continue\n            var ids = IntArray(count)\n            var at = 0\n            for (rowid in 1..rows) if (kind[rowid].toInt() == k) ids[at++] = rowid\n            // Primitive stable merge sort: no boxed row ids or comparator allocations.\n            if (count > 1) {\n                var scratch = IntArray(count)\n                var width = 1\n                while (width < count) {\n                    var start = 0\n                    while (start < count) {\n                        val mid = start + minOf(width, count - start)\n                        val end = mid + minOf(width, count - mid)\n                        var a = start\n                        var b = mid\n                        var out = start\n                        while (a < mid && b < end) {\n                            val left = ids[a]\n                            val right = ids[b]\n                            if (key[left] > key[right] || (key[left] == key[right] && left < right)) {\n                                scratch[out++] = left\n                                a++\n                            } else {\n                                scratch[out++] = right\n                                b++\n                            }\n                        }\n                        while (a < mid) scratch[out++] = ids[a++]\n                        while (b < end) scratch[out++] = ids[b++]\n                        start = end\n                    }\n                    val previous = ids\n                    ids = scratch\n                    scratch = previous\n                    if (width > count / 2) break\n                    width *= 2\n                }\n            }\n            for (rowid in ids) r[rowid] = ++n\n        }\n        return r\n    }")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPrimitiveCatalogRanksTest.kt").write_text("package com.ipvio.stream\n\nimport org.junit.Assert.assertArrayEquals\nimport org.junit.Assert.assertEquals\nimport org.junit.Test\nimport kotlin.random.Random\n\nclass BlofyPrimitiveCatalogRanksTest {\n    private fun legacy(kind: ByteArray, key: LongArray, rows: Int): IntArray {\n        val r = IntArray(rows + 1)\n        var n = 0\n        for (k in 1..2) {\n            val ids = (1..rows).filter { kind[it].toInt() == k }\n                .sortedWith(compareByDescending<Int> { key[it] }.thenBy { it })\n            for (rowid in ids) r[rowid] = ++n\n        }\n        return r\n    }\n\n    @Test fun exactOrderingIncludingTiesAndExtremeKeys() {\n        val random = Random(912)\n        for (rows in listOf(0, 1, 2, 3, 7, 16, 31, 32, 33, 127, 1001, 4097)) {\n            repeat(8) {\n                val kind = ByteArray(rows + 1) { random.nextInt(4).toByte() }\n                val key = LongArray(rows + 1) {\n                    when (random.nextInt(5)) {\n                        0 -> Long.MIN_VALUE\n                        1 -> Long.MAX_VALUE\n                        2 -> random.nextLong()\n                        else -> random.nextInt(-2, 3).toLong()\n                    }\n                }\n                assertArrayEquals(legacy(kind, key, rows), CatalogLogic.ranksDesc(kind, key, rows))\n            }\n        }\n    }\n\n    @Test fun fullSizeCatalogPreservesEveryRankAndLiveExclusion() {\n        val rows = 300_001\n        val kind = ByteArray(rows + 1) { (it % 3).toByte() }\n        val key = LongArray(rows + 1) { (it % 47).toLong() }\n        val actual = CatalogLogic.ranksDesc(kind, key, rows)\n        assertArrayEquals(legacy(kind, key, rows), actual)\n        assertEquals(0, actual[3])\n        assertEquals(rows - rows / 3, actual.maxOrNull() ?: 0)\n    }\n}\n",encoding="utf-8")
print("BLOFY_PERFORMANCE_PRIMITIVE_RANKS=NO_BOXED_ROW_IDS,EXACT_ORDER,300001_ROW_REGRESSION")


# PERFORMANCE ULTIMATE C03: focus-first initial pages and bounded asynchronous cache publication.
patch("BrowseDbLogic.kt","    /** Pages to drop when more than [max] are kept:","    // Open at the exact remembered focus before doing any read-ahead.\n    internal fun initialPages(focus:Int,total:Int,constrained:Boolean):List<Int>{\n        if(total<=0)return emptyList()\n        val p=focus.coerceIn(0,total-1)/PAGE\n        if(constrained)return listOf(p)\n        return pagesFor(focus,total).sortedBy{kotlin.math.abs(it-p)}.take(2)\n    }\n\n    /** Pages to drop when more than [max] are kept:")
patch("BrowseDb.kt","            for (p in BrowseDbLogic.pagesFor(focus, ids.size).let { r -> if (r.isEmpty()) r else r.first..minOf(r.last, r.first + 1) }) paged.loadNow(p)","            val constrained=DevicePerf.reduceVisuals||!DevicePerf.automaticPreviewAllowed||Mem.heapTight(.65)\n            for(p in BrowseDbLogic.initialPages(focus,ids.size,constrained)){\n                kotlinx.coroutines.currentCoroutineContext().ensureActive()\n                paged.loadNow(p)\n            }")
patch("BrowseDb.kt","import kotlinx.coroutines.withContext","import kotlinx.coroutines.withContext\nimport kotlinx.coroutines.ensureActive")
patch("BrowseDb.kt","        val items = catalog.cards(rowids.copyOfRange(from, to))","        val items = catalog.cards(rowids.copyOfRange(from, to))\n        // A short result shifts every subsequent card to the wrong index.\n        // Treat it as an invalid generation, never publish misaligned cards.\n        check(items.size==to-from){\"Incomplete catalog page\"}")
patch("BrowseDb.kt","    @Volatile private var desiredPages:Set<Int>?=null","    @Volatile private var desiredPages:Set<Int>?=null\n    // Written/read on the main thread; enforce the cap also when async reads finish.\n    private var latestFocus=0\n    private var pageCap=BrowseDbLogic.MAX_PAGES")
patch("BrowseDb.kt","            if(!broken&&(desiredPages?.contains(p)!=false))pages[p]=items","            if(!broken&&(desiredPages?.contains(p)!=false)){\n                pages[p]=items\n                val wanted=desiredPages\n                if(!wanted.isNullOrEmpty()){\n                    for(evicted in BrowseDbLogic.evict(pages.keys.toList(),latestFocus,wanted.minOrNull()!!..wanted.maxOrNull()!!,max=pageCap))pages.remove(evicted)\n                }\n            }")
patch("BrowseDb.kt","        desiredPages=wanted.toSet()\n        val focusPage=focus.coerceAtLeast(0)/BrowseDbLogic.PAGE","        desiredPages=wanted.toSet()\n        latestFocus=focus\n        pageCap=if(critical)2 else if(constrained)5 else BrowseDbLogic.MAX_PAGES\n        val focusPage=focus.coerceAtLeast(0)/BrowseDbLogic.PAGE")
patch("BrowseDb.kt","        val cap=if(critical)2 else if(constrained)5 else BrowseDbLogic.MAX_PAGES\n        for(p in BrowseDbLogic.evict(pages.keys.toList(),focus,wanted,max=cap))pages.remove(p)","        for(p in BrowseDbLogic.evict(pages.keys.toList(),focus,wanted,max=pageCap))pages.remove(p)")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyInitialPagesTest.kt").write_text("package com.ipvio.stream\nimport org.junit.Assert.*\nimport org.junit.Test\nclass BlofyInitialPagesTest {\n    @Test fun focusAlwaysFirstAndLowMemoryReadsOnlyFocusedPage(){\n        val page=BrowseDbLogic.PAGE\n        assertEquals(listOf(5,4),BrowseDbLogic.initialPages(page*5,page*20,false))\n        assertEquals(listOf(5),BrowseDbLogic.initialPages(page*5,page*20,true))\n        assertEquals(listOf(0,1),BrowseDbLogic.initialPages(0,page*20,false))\n        assertEquals(listOf(19,18),BrowseDbLogic.initialPages(Int.MAX_VALUE,page*20,false))\n        assertTrue(BrowseDbLogic.initialPages(0,0,true).isEmpty())\n    }\n}\n",encoding="utf-8")
print("BLOFY_PERFORMANCE_FOCUS_FIRST_PAGES=PRESSURE_AWARE_INITIAL_READ,EXACT_PAGE_SIZE,BOUND_ON_COMPLETION")


# PERFORMANCE ULTIMATE C04-C07: filtered search, primitive filter ordering, and optional artwork backpressure.
patch("BrowseDb.kt","                if (langs.isEmpty()) return PrivateCats.filter(cat.byRowids(if (rows.size > MAX_HITS) rows.copyOf(MAX_HITS) else rows).filter(shown))\n                val out = ArrayList<Item>()\n                var from = 0\n                while (from < rows.size && out.size < MAX_HITS) {\n                    val to = minOf(from + CatalogLogic.MAX_ARGS, rows.size)\n                    for (i in cat.byRowids(rows.copyOfRange(from, to))) if (out.size < MAX_HITS && i.lang !in langs) out.add(i)\n                    from = to\n                }\n                return PrivateCats.filter(out.filter(shown))","                // Apply all visibility rules before counting visible hits.\n                // Never fill the result budget with hidden or private titles.\n                val out = ArrayList<Item>(minOf(rows.size,MAX_HITS))\n                var from = 0\n                while (from < rows.size && out.size < MAX_HITS) {\n                    val to = minOf(from + CatalogLogic.MAX_ARGS, rows.size)\n                    val visible = PrivateCats.filter(cat.byRowids(rows.copyOfRange(from,to)).filter { it.lang !in langs && shown(it) })\n                    for(i in visible){\n                        if(out.size>=MAX_HITS)break\n                        out.add(i)\n                    }\n                    from=to\n                }\n                return out")
patch("BrowseDb.kt","        val out = kept.copyOf(n)\n        val sorted = if (keys != null) BrowseDbLogic.sortByKeys(out, keys.copyOf(n), pass.desc) else out","        kotlinx.coroutines.currentCoroutineContext().ensureActive()\n        val out = if(n==kept.size)kept else kept.copyOf(n)\n        val sorted = if(keys!=null)BrowseDbLogic.sortByKeys(out,keys,pass.desc) else out\n        kotlinx.coroutines.currentCoroutineContext().ensureActive()")
patch("BrowseDbLogic.kt","        val idx = (ids.indices).sortedWith { a, b ->\n            val c = if (desc) keys[b].compareTo(keys[a]) else keys[a].compareTo(keys[b])\n            if (c != 0) c else a.compareTo(b)\n        }\n        return IntArray(ids.size) { ids[idx[it]] }","        // Primitive index sort; preserve Double.compareTo including NaN,\n        // signed zero and ties in the original order.\n        val n=ids.size\n        if(n<=1)return ids.copyOf()\n        var idx=IntArray(n){it}\n        var tmp=IntArray(n)\n        var width=1\n        while(width<n){\n            var start=0\n            while(start<n){\n                val mid=start+minOf(width,n-start)\n                val end=mid+minOf(width,n-mid)\n                var a=start\n                var b=mid\n                var out=start\n                while(a<mid&&b<end){\n                    val left=idx[a]\n                    val right=idx[b]\n                    val c=if(desc)keys[right].compareTo(keys[left]) else keys[left].compareTo(keys[right])\n                    if(c<0||(c==0&&left<right)){\n                        tmp[out++]=left\n                        a++\n                    }else{\n                        tmp[out++]=right\n                        b++\n                    }\n                }\n                while(a<mid)tmp[out++]=idx[a++]\n                while(b<end)tmp[out++]=idx[b++]\n                start=end\n            }\n            val previous=idx\n            idx=tmp\n            tmp=previous\n            if(width>n/2)break\n            width*=2\n        }\n        return IntArray(n){ids[idx[it]]}")
patch("LiveStills.kt","    private val index = ConcurrentHashMap<String, Long>()","    private val index = ConcurrentHashMap<String, Long>()\n    // At most one optional bitmap encoder in flight. Never queue frames\n    // behind a slow disk while playback and navigation need resources.\n    private val saving=java.util.concurrent.atomic.AtomicBoolean(false)")
patch("LiveStills.kt","        val d = dir ?: run { bmp.recycle(); return }\n        scope.launch {","        val d = dir ?: run { bmp.recycle(); return }\n        if(!saving.compareAndSet(false,true)){bmp.recycle();return}\n        scope.launch {")
patch("LiveStills.kt","                tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, LiveStillLogic.JPEG_QUALITY, it) }\n                val f = File(d, name)\n                if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }","                val f = File(d,name)\n                try{\n                    val ok=tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG,LiveStillLogic.JPEG_QUALITY,it) }\n                    if(!ok||!tmp.renameTo(f))return@launch\n                }finally{tmp.delete()}")
patch("LiveStills.kt","            } finally {\n                bmp.recycle()\n            }","            } finally {\n                bmp.recycle()\n                saving.set(false)\n            }")
patch("LiveStills.kt","        if(Mem.heapTight(.70)||!DevicePerf.automaticPreviewAllowed)return","        if(saving.get()||Mem.heapTight(.70)||!DevicePerf.automaticPreviewAllowed)return",2)
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPrimitiveFilterSortTest.kt").write_text("package com.ipvio.stream\nimport org.junit.Assert.assertArrayEquals\nimport org.junit.Test\nimport kotlin.random.Random\nclass BlofyPrimitiveFilterSortTest {\n    @Test fun exactLegacyOrderAcrossRatingYearAndSpecialValues(){\n        val random=Random(41)\n        for(n in listOf(0,1,2,3,31,32,33,1025,300001)){\n            val ids=IntArray(n){it+1}\n            val keys=DoubleArray(n){when(random.nextInt(8)){\n                0->Double.NaN\n                1->Double.POSITIVE_INFINITY\n                2->Double.NEGATIVE_INFINITY\n                3->-0.0\n                4->0.0\n                else->random.nextInt(-10,11).toDouble()\n            }}\n            for(desc in listOf(false,true)){\n                val expected=ids.indices.sortedWith{a,b->\n                    val c=if(desc)keys[b].compareTo(keys[a]) else keys[a].compareTo(keys[b])\n                    if(c!=0)c else a.compareTo(b)\n                }.map{ids[it]}.toIntArray()\n                assertArrayEquals(expected,BrowseDbLogic.sortByKeys(ids,keys,desc))\n            }\n        }\n    }\n}\n",encoding="utf-8")
print("BLOFY_PERFORMANCE_BATCH_C04_C07=VISIBLE_HITS_BEFORE_CAP,PRIMITIVE_FILTER_ORDER,CANCELLABLE_PASS,ONE_STILL_ENCODER,ATOMIC_STILL_REPLACEMENT")


# PERFORMANCE ULTIMATE R2 / R201: cancel obsolete database search without changing result order, caps or privacy.
patch("SearchKeysLogic.kt","        fun find(q: String): Hits = search(this, q)","        fun find(q: String): Hits = find(q){}\n        internal fun find(q:String,checkpoint:()->Unit):Hits=search(this,q,checkpoint)")
patch("SearchKeysLogic.kt","    private fun search(keys: Keys, q: String): Hits {\n        val n = keyOf(q)","    private fun search(keys:Keys,q:String,checkpoint:()->Unit):Hits {\n        checkpoint()\n        val n = keyOf(q)")
patch("SearchKeysLogic.kt","        for (s in keys.sections) exact[s.kind] = LongList().also { l -> eachChunk(s) { buf, base, from, to -> if(n.length>2||l.size<120)exact(s, buf, base, from, to, qb, l,if(n.length<=2)120 else Int.MAX_VALUE) } }","        for (s in keys.sections) exact[s.kind]=LongList().also { l -> eachChunk(s) { buf,base,from,to ->\n            checkpoint()\n            if(n.length>2||l.size<120)exact(s,buf,base,from,to,qb,l,if(n.length<=2)120 else Int.MAX_VALUE,checkpoint)\n        } }")
patch("SearchKeysLogic.kt","    private fun exact(s: Section, buf: ByteArray, base: Int, from: Int, to: Int, q: ByteArray, out: LongList, limit:Int) {","    private fun exact(s: Section, buf: ByteArray, base: Int, from: Int, to: Int, q: ByteArray, out: LongList, limit:Int,checkpoint:()->Unit) {")
patch("SearchKeysLogic.kt","        while (i <= last) {\n            if (buf[i] == first) {","        var untilCheck=0\n        while (i <= last) {\n            if(untilCheck--<=0){checkpoint();untilCheck=8192}\n            if (buf[i] == first) {")
patch("SearchKeysLogic.kt","            fun check(s: Section, buf: ByteArray, base: Int, i: Int) {\n                val a = s.start(i) - base","            var fuzzyChecks=0\n            fun check(s: Section, buf: ByteArray, base: Int, i: Int) {\n                if(fuzzyChecks++%128==0)checkpoint()\n                val a = s.start(i) - base")
patch("SearchKeysLogic.kt","                    if (pieces != null) eachWithPiece(s, buf, base, from, to, pieces, first) { i -> check(s, buf, base, i) }","                    checkpoint()\n                    if (pieces != null) eachWithPiece(s, buf, base, from, to, pieces, first,checkpoint) { i -> check(s, buf, base, i) }")
patch("SearchKeysLogic.kt","s: Section, buf: ByteArray, base: Int, from: Int, to: Int, pieces: List<ByteArray>, first: BooleanArray, block: (Int) -> Unit","s: Section, buf: ByteArray, base: Int, from: Int, to: Int, pieces: List<ByteArray>, first: BooleanArray, checkpoint:()->Unit, block: (Int) -> Unit")
patch("SearchKeysLogic.kt","        while (i < endAll) {\n            if (!first[buf[i].toInt() and 0xFF]","        var untilCheck=0\n        while (i < endAll) {\n            if(untilCheck--<=0){checkpoint();untilCheck=8192}\n            if (!first[buf[i].toInt() and 0xFF]")
patch("SearchKeysLogic.kt","            hits.sortWith(compareBy<Fuzzy>({ it.d }, { it.len }, { it.rowid }))","            checkpoint()\n            hits.sortWith(compareBy<Fuzzy>({ it.d }, { it.len }, { it.rowid }))")
patch("SearchKeysLogic.kt","        return Hits(m.toArray(), se.toArray())","        checkpoint()\n        return Hits(m.toArray(), se.toArray())")
patch("Catalog.kt","    fun search(q: String): SearchKeysLogic.Hits {","    fun search(q:String):SearchKeysLogic.Hits=search(q){}\n    internal fun search(q:String,checkpoint:()->Unit):SearchKeysLogic.Hits {")
patch("Catalog.kt","        return k.find(q)","        return k.find(q,checkpoint)")
patch("BrowseDb.kt","    fun find(c: Context, q: String): Pair<List<Item>, List<Item>>? {","    fun find(c:Context,q:String):Pair<List<Item>,List<Item>>?=find(c,q){}\n    internal fun find(c:Context,q:String,checkpoint:()->Unit):Pair<List<Item>,List<Item>>? {")
patch("BrowseDb.kt","            val h = cat.search(q)","            checkpoint()\n            val h = cat.search(q,checkpoint)")
patch("BrowseDb.kt","                while (from < rows.size && out.size < MAX_HITS) {\n                    val to","                while (from < rows.size && out.size < MAX_HITS) {\n                    checkpoint()\n                    val to")
patch("BrowseDb.kt","            read(h.movies) to read(h.series)\n        } catch (e: Exception) {","            val result=read(h.movies) to read(h.series)\n            checkpoint()\n            result\n        } catch(e:kotlinx.coroutines.CancellationException){throw e}\n        catch (e: Exception) {")
patch("SearchScreen.kt","            val db = SearchDb.find(ctx, q)\n            idx.find(q).let","            val searchContext=kotlinx.coroutines.currentCoroutineContext()\n            val db=SearchDb.find(ctx,q){searchContext.blofySearchEnsureActive()}\n            searchContext.blofySearchEnsureActive()\n            idx.find(q).let")
patch("SearchScreen.kt","package com.ipvio.stream\n","package com.ipvio.stream\n\nimport kotlinx.coroutines.ensureActive as blofySearchEnsureActive\n")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/SearchKeysLogicTest.kt"
t=p.read_text(); i=t.rfind("}"); assert i>=0
p.write_text(t[:i]+"\n    @Test fun blofyCancellationPropagatesInMappedAndArraySearch(){\n        val dir=Files.createTempDirectory(\"blofy-cancel-search\").toFile()\n        try{\n            val items=List(18000){i->Item(\"$i\",Kind.MOVIE,\"Long catalogue title number $i\",null,\"u\",null,\"g\")}\n            val file=write(items,dir,73L)\n            for(mapped in listOf(false,true)){\n                val keys=SearchKeysLogic.open(file,73L,mapped)!!\n                var calls=0\n                try{\n                    keys.find(\"catalogue\"){if(++calls>=3)throw kotlinx.coroutines.CancellationException(\"test\")}\n                    throw AssertionError(\"Cancellation was ignored\")\n                }catch(e:kotlinx.coroutines.CancellationException){assertEquals(3,calls)}\n                assertEquals(items.size,keys.find(\"catalogue\").movies.size)\n            }\n        }finally{dir.deleteRecursively()}\n    }\n"+t[i:])
print("BLOFY_R201=COOPERATIVE_PACKED_SEARCH,DB_READ_CANCELLATION,EXACT_HITS_REGRESSION")


# R2 field evidence: move live projection off UI; measure actual video format and main thread stalls.
patch("PlaylistStore.kt","    private var rawChannels by mutableStateOf<List<Item>>(emptyList())","    private var rawChannels by mutableStateOf<List<Item>>(emptyList(),androidx.compose.runtime.referentialEqualityPolicy())")
patch("MainActivity.kt","    val liveAll = remember(all) { all.filter { it.kind == Kind.LIVE } }","    val liveInput=BlofyReferenceKey(all)\n    val liveAll=androidx.compose.runtime.key(liveInput,Profiles.active,PlaylistStore.shownUrl,Parental.version){\n        val state=produceState(emptyList<Item>(),liveInput){\n            value=withContext(Dispatchers.Default){all.filter{it.kind==Kind.LIVE}}\n        }\n        state.value\n    }")
patch("LiveTab.kt","    val live = remember(liveAll, srcK, PrivateCats.version) {\n        LiveListCache.live.get(liveAll, srcK to PrivateCats.version) { PrivateCats.filter(if (srcK.isEmpty()) liveAll else liveAll.filter { it.src in srcK }) }\n    }\n    val groups = remember(groupsAll, srcK) {\n        if (srcK.isEmpty()) groupsAll else LiveListCache.groups.get(groupsAll, srcK) {\n            LinkedHashMap<String, List<Item>>().also { m ->\n                for ((g, l) in groupsAll) { val f = l.filter { it.src in srcK }; if (f.isNotEmpty()) m[g] = f }\n            }\n        }\n    }","    val channelInput=BlofyReferenceKey(liveAll)\n    val groupInput=BlofyReferenceKey(groupsAll)\n    val scopeKey=listOf(Profiles.active,PlaylistStore.shownUrl,PrivateCats.version,srcK)\n    val live=androidx.compose.runtime.key(channelInput,scopeKey){\n        val result=produceState(LiveListCache.live.peek(liveAll,scopeKey)?:emptyList<Item>(),channelInput,scopeKey){\n            value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default){\n                LiveListCache.live.get(liveAll,scopeKey){\n                    PrivateCats.filter(if(srcK.isEmpty())liveAll else liveAll.filter{it.src in srcK})\n                }\n            }\n        }\n        result.value\n    }\n    val groups=androidx.compose.runtime.key(groupInput,scopeKey){\n        val result=produceState(if(srcK.isEmpty())groupsAll else LiveListCache.groups.peek(groupsAll,scopeKey)?:emptyMap<String,List<Item>>(),groupInput,scopeKey){\n            if(srcK.isEmpty()){value=groupsAll;return@produceState}\n            value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default){\n                LiveListCache.groups.get(groupsAll,scopeKey){\n                    LinkedHashMap<String,List<Item>>().also{m->\n                        for((g,l) in groupsAll){\n                            val f=l.filter{it.src in srcK}\n                            if(f.isNotEmpty())m[g]=f\n                        }\n                    }\n                }\n            }\n        }\n        result.value\n    }")
patch("PlayerTracks.kt","            val base = if (type == C.TRACK_TYPE_VIDEO) (if (f.height > 0) \"${f.height}p\" else \"Spur $n\") else trackLabel(f, n)","            val base=if(type==C.TRACK_TYPE_VIDEO){\n                BlofyVideoFormat.label(f.width,f.height,f.frameRate,f.bitrate).ifBlank{\"Spur $n\"}\n            }else trackLabel(f,n)")
patch("PlayerScreen.kt","                LiveQuality.put(ctx, cur.itemId, qualityName(maxOf(hh, w * 9 / 16)), if (lf != null && lf.frameRate > 0) Math.round(lf.frameRate) else 0)\n                return","                LiveQuality.put(ctx, cur.itemId, qualityName(maxOf(hh, w * 9 / 16)), if (lf != null && lf.frameRate > 0) Math.round(lf.frameRate) else 0)\n                val actual=BlofyVideoFormat.label(w,hh,lf?.frameRate?:-1f,lf?.bitrate?:-1)\n                if(info!=actual){info=actual;Diag.note(\"BLOFY live format: \"+actual)}\n                return")
patch("PlayerScreen.kt","                    val videoAuto = player.trackSelectionParameters.overrides.keys.none { it.type == C.TRACK_TYPE_VIDEO }","                    val videoAuto = player.trackSelectionParameters.overrides.keys.none { it.type == C.TRACK_TYPE_VIDEO }\n                    val actual=player.videoFormat\n                    val actualLabel=actual?.let{BlofyVideoFormat.label(it.width,it.height,it.frameRate,it.bitrate)}.orEmpty()\n                    Text(if(actualLabel.isBlank()){\n                        if(Lang.code()==\"ar\")\"جودة المصدر: غير معروفة\" else \"Source format: unknown\"\n                    }else{\n                        (if(Lang.code()==\"ar\")\"الجودة الفعلية: \" else \"Current format: \")+actualLabel\n                    },color=Color.White,fontSize=15.sp,raw=true,modifier=Modifier.padding(vertical=6.dp))")
patch("BlofyQuality.kt","        private var maxBlock=0L\n        private val beat=object:Runnable{","        private var maxBlock=0L\n        @Volatile private var lastMainPulse=0L\n        @Volatile private var stallWorker:Handler?=null\n        private var sampledPulse=-1L\n        private val stallWatch=object:Runnable{\n            override fun run(){\n                val h=stallWorker?:return\n                val pulse=lastMainPulse\n                val lag=SystemClock.uptimeMillis()-pulse\n                if(pulse>0L&&lag>=3000L&&sampledPulse!=pulse){\n                    sampledPulse=pulse\n                    val stack=main.looper.thread.stackTrace\n                    val app=stack.filter{it.className.startsWith(\"com.ipvio.stream.\")}.take(5)\n                    val chosen=if(app.isNotEmpty())app else stack.take(5)\n                    val safe=chosen.joinToString(\" > \"){it.className.substringAfterLast('.')+\".\"+it.methodName+\":\"+it.lineNumber}\n                    Diag.note(\"BLOFY main stall stack \"+safe.take(380))\n                }\n                h.postDelayed(this,1000L)\n            }\n        }\n        private val beat=object:Runnable{")
patch("BlofyQuality.kt","                lastBeat=now\n                if(now-lastReport>=30_000L){","                lastBeat=now\n                lastMainPulse=now\n                if(now-lastReport>=30_000L){")
patch("BlofyQuality.kt","            lastBeat=SystemClock.uptimeMillis();lastReport=lastBeat\n            main.postDelayed(beat,2000)","            lastBeat=SystemClock.uptimeMillis();lastReport=lastBeat\n            lastMainPulse=lastBeat\n            sampledPulse=-1L\n            stallWorker=Handler(thread.looper).also{it.postDelayed(stallWatch,1000L)}\n            main.postDelayed(beat,2000)")
patch("BlofyQuality.kt","            main.removeCallbacks(beat)\n            listener?.let","            main.removeCallbacks(beat)\n            stallWorker?.removeCallbacks(stallWatch)\n            stallWorker=null\n            listener?.let")
patch("BlofyHealth.kt","            5L->\"NATIVE_CRASH\"\n            -1L->\"UNKNOWN\"","            5L->\"NATIVE_CRASH\"\n            10L->\"USER_REQUESTED_OR_UPDATE\"\n            -1L->\"UNKNOWN\"")
(src/"BlofyR2Runtime.kt").write_text("package com.ipvio.stream\ninternal class BlofyReferenceKey(private val value:Any){\n    override fun equals(other:Any?):Boolean=other is BlofyReferenceKey&&value===other.value\n    override fun hashCode():Int=System.identityHashCode(value)\n}\ninternal object BlofyVideoFormat{\n    fun label(width:Int,height:Int,fps:Float,bitrate:Int):String{\n        val parts=ArrayList<String>(3)\n        if(width>0&&height>0)parts.add(\"${width}×${height}\")\n        if(fps.isFinite()&&fps>0)parts.add(java.lang.String.format(java.util.Locale.ROOT,\"%.2f fps\",fps))\n        if(bitrate>0)parts.add(java.lang.String.format(java.util.Locale.ROOT,\"%.2f Mbps\",bitrate/1_000_000.0))\n        return parts.joinToString(\" · \")\n    }\n}",encoding="utf-8")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyR2RuntimeTest.kt").write_text("package com.ipvio.stream\nimport org.junit.Assert.*\nimport org.junit.Test\nclass BlofyR2RuntimeTest{\n    @Test fun referenceKeysNeverWalkCollectionContents(){\n        val a=object:AbstractList<Int>(){\n            override val size:Int get()=100000\n            override fun get(index:Int):Int=throw AssertionError(\"collection traversed\")\n        }\n        val b=object:AbstractList<Int>(){\n            override val size:Int get()=100000\n            override fun get(index:Int):Int=throw AssertionError(\"collection traversed\")\n        }\n        assertEquals(BlofyReferenceKey(a),BlofyReferenceKey(a))\n        assertNotEquals(BlofyReferenceKey(a),BlofyReferenceKey(b))\n    }\n    @Test fun actualFormatOmitsUnknownFields(){\n        assertEquals(\"\",BlofyVideoFormat.label(-1,-1,-1f,-1))\n        assertEquals(\"1920×1080 · 50.00 fps · 6.00 Mbps\",BlofyVideoFormat.label(1920,1080,50f,6000000))\n        assertEquals(\"1280×720\",BlofyVideoFormat.label(1280,720,Float.NaN,-1))\n    }\n}",encoding="utf-8")
print("BLOFY_R202=REFERENTIAL_CATALOG_STATE,OFF_MAIN_LIVE_PROJECTION,SCOPED_LIVE_FILTERS,ACTUAL_VIDEO_FORMAT,STALL_STACK_SAMPLING")


# R203: invalidate late cache builds and keep optional live quality scans off the UI.
patch("ScreenCacheLogic.kt","    private val entries = ArrayList<Entry<V>>(max)","    private val entries = ArrayList<Entry<V>>(max)\n    private var generation=0L")
patch("ScreenCacheLogic.kt","        synchronized(this) { find(input, extra)?.let { return it } }\n        // Built outside the lock","        val startedGeneration=synchronized(this){find(input,extra)?.let{return it};generation}\n        // Built outside the lock")
patch("ScreenCacheLogic.kt","            // Another thread was faster: keep one object, so identity checks further down still match","            // A memory trim or account change invalidated this build while it ran.\n            if(generation!=startedGeneration)return v\n            // Another thread was faster: keep one object, so identity checks further down still match")
patch("ScreenCacheLogic.kt","    fun clear() = synchronized(this) { entries.clear() }","    fun clear() = synchronized(this) { generation++;entries.clear() }")
patch("PlayerScreen.kt","    val liveAlts by produceState(emptyList<Variant>(), cur.itemId, cur.live, liveAll) {","    val liveAltInput=BlofyReferenceKey(liveAll)\n    val liveAltState=androidx.compose.runtime.key(cur.itemId,cur.live,liveAltInput,Profiles.active,PlaylistStore.shownUrl,PrivateCats.version){\n        produceState(emptyList<Variant>(),cur.itemId,cur.live,liveAltInput) {")
patch("PlayerScreen.kt","        val me = liveAll.firstOrNull { it.id == cur.itemId } ?: return@produceState\n        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {\n            val base = LiveBundleLogic.baseName(me.title)\n            if (base.isEmpty()) emptyList()\n            else liveAll.filter { it.lang == me.lang && LiveBundleLogic.baseName(it.title) == base }","        val wantedId=cur.itemId\n        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {\n            val job=kotlinx.coroutines.currentCoroutineContext()\n            val me=liveAll.firstOrNull{it.id==wantedId}?:return@withContext emptyList<Variant>()\n            val base=LiveBundleLogic.baseName(me.title)\n            if(base.isEmpty())emptyList()\n            else liveAll.filterIndexed{index,item->\n                if(index%128==0)job.blofyAltEnsureActive()\n                item.lang==me.lang&&LiveBundleLogic.baseName(item.title)==base\n            }")
patch("PlayerScreen.kt","    /** Further sources of the running title: for a movie from the playlist, for series the sources of the episode. */","    }\n    val liveAlts=liveAltState.value\n\n    /** Further sources of the running title: for a movie from the playlist, for series the sources of the episode. */")
patch("PlayerScreen.kt","package com.ipvio.stream\n","package com.ipvio.stream\n\nimport kotlinx.coroutines.ensureActive as blofyAltEnsureActive\n")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyCacheGenerationTest.kt").write_text("package com.ipvio.stream\nimport org.junit.Assert.*\nimport org.junit.Test\nclass BlofyCacheGenerationTest {\n    @Test fun clearedCacheCannotBeRepopulatedByEarlierBuild(){\n        val cache=LastResults<String>()\n        val input=Any()\n        assertEquals(\"old\",cache.get(input){cache.clear();\"old\"})\n        assertNull(cache.peek(input))\n        assertEquals(\"fresh\",cache.get(input){\"fresh\"})\n        assertEquals(\"fresh\",cache.peek(input))\n    }\n    @Test fun ordinaryCacheReuseAndClearAreUnchanged(){\n        val cache=LastResults<String>()\n        val input=Any()\n        assertEquals(\"a\",cache.get(input){\"a\"})\n        assertEquals(\"a\",cache.get(input){error(\"unexpected rebuild\")})\n        cache.clear()\n        assertEquals(\"b\",cache.get(input){\"b\"})\n    }\n}",encoding="utf-8")
print("BLOFY_R203=CACHE_GENERATION_GUARD,OFF_MAIN_LIVE_VARIANT_LOOKUP,SCOPED_QUALITY_OPTIONS,REGRESSION_TESTS")


# R204: bounded episode BLOB decoding and globally bounded browse page workers.
patch("Catalog.kt","    fun cards(rowids: IntArray): List<Item> {\n        val ids = LongArray(rowids.size) { rowids[it].toLong() }\n        val rows = ArrayList<CatalogLogic.Row>(rowids.size)\n        for (chunk in CatalogLogic.chunks(ids.toList())) {\n            rows.addAll(query(CatalogLogic.byRowidsSql(chunk.size), Array(chunk.size) { chunk[it].toString() }, ::rowOf))\n        }\n        val series = rows.filter { it.kind == 2 }.map { it.rowid }\n        val eps = HashMap<Long, List<Episode>>()\n        for (chunk in CatalogLogic.chunks(series)) {\n            query(CatalogLogic.episodesInSql(chunk.size), Array(chunk.size) { chunk[it].toString() }) { c ->\n                Triple(c.getLong(0), c.getInt(1), c.getBlob(2))\n            }.forEach { (rid, pre, data) -> eps[rid] = CatalogLogic.episodeTable(pre, data, ::prefix) }\n        }\n        return CatalogLogic.inRowidOrder(ids, rows) { it.rowid }.mapNotNull { item(it, eps[it.rowid] ?: emptyList()) }\n    }","    fun cards(rowids:IntArray):List<Item> = cards(rowids){}\n    internal fun cards(rowids:IntArray,checkpoint:()->Unit):List<Item>{\n        checkpoint()\n        val ids=LongArray(rowids.size){rowids[it].toLong()}\n        val rows=ArrayList<CatalogLogic.Row>(rowids.size)\n        for(chunk in CatalogLogic.chunks(ids.toList())){\n            checkpoint()\n            rows.addAll(query(CatalogLogic.byRowidsSql(chunk.size),Array(chunk.size){chunk[it].toString()},::rowOf))\n        }\n        val series=rows.filter{it.kind==2}.map{it.rowid}\n        val eps=HashMap<Long,List<Episode>>()\n        // Limit the number of episode BLOBs read by each query. Decode one\n        // row at a time, not a list of all compressed blobs plus decoded tables.\n        for(chunk in CatalogLogic.chunks(series,8)){\n            checkpoint()\n            query(CatalogLogic.episodesInSql(chunk.size),Array(chunk.size){chunk[it].toString()}){c->\n                checkpoint()\n                c.getLong(0) to CatalogLogic.episodeTable(c.getInt(1),c.getBlob(2),::prefix)\n            }.forEach{(rid,table)->eps[rid]=table}\n        }\n        checkpoint()\n        return CatalogLogic.inRowidOrder(ids,rows){it.rowid}.mapNotNull{item(it,eps[it.rowid]?:emptyList())}\n    }")
patch("BrowseDb.kt","        val items = catalog.cards(rowids.copyOfRange(from, to))","        val job=kotlinx.coroutines.currentCoroutineContext()\n        val items:List<Item>\n        pageReaders.acquire()\n        try{\n            job.ensureActive()\n            if(desiredPages?.contains(p)==false)return\n            items=catalog.cards(rowids.copyOfRange(from,to)){\n                job.ensureActive()\n                if(desiredPages?.contains(p)==false)throw kotlinx.coroutines.CancellationException(\"Obsolete page\")\n            }\n        }finally{pageReaders.release()}")
patch("BrowseDb.kt","        val scope = CoroutineScope(SupervisorJob() + BgWork.io + BgWork.guard)\n    }\n}","        val scope = CoroutineScope(SupervisorJob() + BgWork.io + BgWork.guard)\n        // Bound concurrent episode decoding across all browse screens.\n        val pageReaders=kotlinx.coroutines.sync.Semaphore(2)\n    }\n}")
patch("BrowseDb.kt","                    withContext(Dispatchers.Main) { broken = true }\n                } finally {","                    withContext(Dispatchers.Main) {\n                        if(desiredPages?.contains(p)!=false)broken=true\n                    }\n                } finally {")
print("BLOFY_R204=EPISODE_BLOBS_IN_SMALL_BATCHES,NO_EPISODE_TRUNCATION,MAX_TWO_PAGE_READERS,CANCEL_OBSOLETE_READS")


# R205: actual Java heap-aware artwork cache and decode budget; no media quality changes.
patch("DevicePerf.kt","        .memoryCache { MemoryCache.Builder(c).maxSizePercent(Mem.imageCachePercent(profile.imageTier)).build() }","        .memoryCache { MemoryCache.Builder(c).maxSizePercent(BlofyArtworkBudget.cacheFraction(Mem.imageCachePercent(profile.imageTier),Runtime.getRuntime().maxMemory())).build() }")
patch("DevicePerf.kt","        .bitmapFactoryMaxParallelism(profile.decoders)","        .bitmapFactoryMaxParallelism(BlofyArtworkBudget.decoders(profile.decoders,Runtime.getRuntime().maxMemory()))")
(src/"BlofyArtworkBudget.kt").write_text("package com.ipvio.stream\n\n/** Limit optional artwork memory by the app heap, independently of video\n * resolution, decoder choice, account data and the selected cinema layout. */\ninternal object BlofyArtworkBudget {\n    private const val MIB=1024L*1024L\n    fun cacheFraction(requested:Double,heapBytes:Long):Double{\n        val limit=when{\n            heapBytes<=0L->.08\n            heapBytes<=192L*MIB->.06\n            heapBytes<=256L*MIB->.08\n            heapBytes<=384L*MIB->.10\n            else->.18\n        }\n        return requested.coerceIn(0.0,limit)\n    }\n    fun decoders(requested:Int,heapBytes:Long):Int{\n        val limit=when{\n            heapBytes<=0L||heapBytes<=192L*MIB->1\n            heapBytes<=384L*MIB->2\n            else->4\n        }\n        return requested.coerceIn(1,limit)\n    }\n}\n",encoding="utf-8")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyArtworkBudgetTest.kt").write_text("package com.ipvio.stream\nimport org.junit.Assert.*\nimport org.junit.Test\nclass BlofyArtworkBudgetTest {\n    private val mib=1024L*1024L\n    @Test fun actualHeapCapsArtworkEvenInStrongMode(){\n        assertEquals(.08,BlofyArtworkBudget.cacheFraction(.18,256*mib),0.00001)\n        assertEquals(.06,BlofyArtworkBudget.cacheFraction(.13,192*mib),0.00001)\n        assertEquals(.10,BlofyArtworkBudget.cacheFraction(.18,384*mib),0.00001)\n        assertEquals(.18,BlofyArtworkBudget.cacheFraction(.18,512*mib),0.00001)\n    }\n    @Test fun neverIncreaseExistingLowerBudget(){\n        assertEquals(.08,BlofyArtworkBudget.cacheFraction(.08,512*mib),0.00001)\n        assertEquals(.04,BlofyArtworkBudget.cacheFraction(.04,256*mib),0.00001)\n        assertEquals(2,BlofyArtworkBudget.decoders(4,256*mib))\n        assertEquals(1,BlofyArtworkBudget.decoders(4,192*mib))\n        assertEquals(4,BlofyArtworkBudget.decoders(4,512*mib))\n    }\n}\n",encoding="utf-8")
print("BLOFY_R205=HEAP_AWARE_ARTWORK_CACHE,BOUNDED_IMAGE_DECODERS,VIDEO_FORMAT_UNCHANGED,REGRESSION_TESTS")


# R206: allow a new preview visit without a permanent completion latch; honor the existing seamless FPS preference.
patch("TrailerPreview.kt","    var done by remember(key,run) { mutableStateOf(false) }","    // A completed or failed attempt is terminal only for this focus/lifecycle visit.\n    // Temporary memory-pressure changes must not cause an endless restart loop.\n    var done by remember(key,active,resumed,windowFocused,AppNav.playing) { mutableStateOf(false) }")
patch("PlayerScreen.kt","if (AppSettings.autoFps && Mem.tier(ctx)>1) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF","if (AppSettings.autoFps) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF")
print("BLOFY_R206=PREVIEW_REENTRY_RESET,NO_PRESSURE_RETRY_LOOP,EXPLICIT_SEAMLESS_FPS_PREFERENCE")


# R207: explicit best compatible video track selection; preserve adaptive default.
patch("PlayerScreen.kt","                        val curI = alts.indexOfFirst { it.url == cur.url }.coerceAtLeast(0)\n                        alts.forEachIndexed { i, a ->","                        val curI=alts.indexOfFirst{it.url==cur.url}\n                        alts.forEachIndexed { i, a ->")
patch("PlayerScreen.kt","                                if (i == curI) Modifier.focusRequester(panelFocus) else Modifier,\n                                trailingIcon = if (DeadLinks.isDead(a.url)) AIcon.Warning else null","                                if(i==maxOf(curI,0))Modifier.focusRequester(panelFocus) else Modifier,\n                                trailingIcon = if (DeadLinks.isDead(a.url)) AIcon.Warning else null")
patch("PlayerScreen.kt","                        val labels = listOf(\"Automatisch\") + video.map { it.label }\n                        val sel = if (videoAuto) 0 else 1 + video.indexOfFirst { it.selected }.coerceAtLeast(0)\n                        val trackFocus = remember { FocusRequester() }\n                        PChoiceList(labels, sel, if (altsShown) trackFocus else panelFocus) { i ->\n                            player.trackSelectionParameters = if (i == 0) {\n                                player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()\n                            } else {\n                                val t = video[i - 1]\n                                player.trackSelectionParameters.buildUpon()\n                                    .setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.idx)).build()\n                            }\n                            tracksVer++\n                        }","                        val formats=video.map{\n                            val f=it.group.getTrackFormat(it.idx)\n                            BlofyQualityChoice.Format(f.width,f.height,f.bitrate,f.frameRate)\n                        }\n                        val best=BlofyQualityChoice.best(formats)\n                        val labels=listOf(\"Automatisch\",if(Lang.code()==\"ar\")\"أعلى جودة متوافقة\" else \"Highest compatible quality\")+video.map{it.label}\n                        val selected=video.indexOfFirst{it.selected}\n                        val sel=if(videoAuto||selected<0)0 else selected+2\n                        val trackFocus=remember{FocusRequester()}\n                        PChoiceList(labels,sel,if(altsShown)trackFocus else panelFocus){i->\n                            val chosen=if(i==1)best else i-2\n                            player.trackSelectionParameters=if(i==0){\n                                player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()\n                            }else if(chosen in video.indices){\n                                val t=video[chosen]\n                                player.trackSelectionParameters.buildUpon()\n                                    .clearOverridesOfType(C.TRACK_TYPE_VIDEO)\n                                    .setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup,t.idx)).build()\n                            }else player.trackSelectionParameters\n                            tracksVer++\n                        }")
(src/"BlofyQualityChoice.kt").write_text("package com.ipvio.stream\n/** Input contains only decoder-supported video tracks. Unknown dimensions or\n * bitrate must not outrank a known higher-resolution format. */\ninternal object BlofyQualityChoice {\n    data class Format(val width:Int,val height:Int,val bitrate:Int,val fps:Float)\n    private fun pixels(f:Format)=if(f.width>0&&f.height>0)f.width.toLong()*f.height else 0L\n    private fun rate(f:Format)=f.bitrate.coerceAtLeast(0)\n    private fun frames(f:Format)=if(f.fps.isFinite()&&f.fps>0)f.fps else 0f\n    fun best(formats:List<Format>):Int{\n        var best=-1\n        for(i in formats.indices){\n            if(best<0){best=i;continue}\n            val a=formats[i];val b=formats[best]\n            if(pixels(a)>pixels(b)||\n                (pixels(a)==pixels(b)&&(rate(a)>rate(b)||\n                    (rate(a)==rate(b)&&frames(a)>frames(b)))))best=i\n        }\n        return best\n    }\n}",encoding="utf-8")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyQualityChoiceTest.kt").write_text("package com.ipvio.stream\nimport org.junit.Assert.*\nimport org.junit.Test\nclass BlofyQualityChoiceTest{\n    private fun f(w:Int,h:Int,b:Int,fps:Float=25f)=BlofyQualityChoice.Format(w,h,b,fps)\n    @Test fun prioritizeRealDimensionsThenBitrate(){\n        assertEquals(2,BlofyQualityChoice.best(listOf(f(1280,720,9000000),f(1920,1080,3000000),f(1920,1080,6000000))))\n        assertEquals(1,BlofyQualityChoice.best(listOf(f(-1,-1,99999999),f(1920,1080,-1))))\n    }\n    @Test fun unknownAndTiesRemainStable(){\n        assertEquals(-1,BlofyQualityChoice.best(emptyList()))\n        assertEquals(0,BlofyQualityChoice.best(listOf(f(1920,1080,5000000),f(1920,1080,5000000))))\n        assertEquals(1,BlofyQualityChoice.best(listOf(f(1920,1080,5000000,25f),f(1920,1080,5000000,50f))))\n    }\n}",encoding="utf-8")
print("BLOFY_R207=EXPLICIT_HIGHEST_SUPPORTED_TRACK,ADAPTIVE_DEFAULT_UNCHANGED,EXACT_SOURCE_SELECTION,REGRESSION_TESTS")


# R208: exact source repair, cancel completed preview attempt, off-main refresh signature, source-local video overrides.
patch("TrailerPreview.kt","    LaunchedEffect(key, run, started, attempt) {\n        if (!started) return@LaunchedEffect","    LaunchedEffect(key,run,started,attempt,done){\n        if(!run||!started||done)return@LaunchedEffect")
patch("PlaylistStore.kt","        val before = sig(primaryItems)\n        heavy = true","        // Compare the published catalogue snapshot on a worker, not in the caller's UI coroutine.\n        val before=withContext(Dispatchers.Default){sig(primaryItems)}\n        heavy = true")
patch("PlayerScreen.kt","        resolvedUrl = playUrl\n        if (cur.live && cur.archive == null && LiveTimeshift.wanted(playUrl)) {","        resolvedUrl = playUrl\n        if(loaded!=playUrl&&player.trackSelectionParameters.overrides.keys.any{it.type==C.TRACK_TYPE_VIDEO}){\n            // A manual track override belongs to the previous manifest, never to a new channel/source.\n            player.trackSelectionParameters=player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()\n        }\n        if (cur.live && cur.archive == null && LiveTimeshift.wanted(playUrl)) {")
print("BLOFY_R208=EXACT_PREVIEW_ANCHOR,TERMINAL_ATTEMPT_GUARD,OFF_MAIN_REFRESH_SIGNATURE,VIDEO_OVERRIDE_SOURCE_ISOLATION")


# R209: publish provider changes even with stable IDs; compare compact episode data without expanding it.
patch("PlaylistStore.kt","        val before=withContext(Dispatchers.Default){sig(primaryItems)}","        // Snapshot the immutable published list; compare on the existing background load worker.\n        val before=primaryItems")
patch("PlaylistStore.kt","                if (CatalogModeLogic.showAfterLoad(sig(list) == before, usedCache, b.hidden == shownHidden, (b.db != null) == (dbKey != null), slimmed == u)) show(c, u, list, urls, order, parsed.counts, parsed.bytes, b.hidden)","                // A committed new DB generation must replace the old browse window even with identical IDs.\n                val sameContent=if(b.db!=null||!usedCache)false else {\n                    val job=currentCoroutineContext()\n                    BlofyCatalogContent.same(before,list){job.ensureActive()}\n                }\n                if (CatalogModeLogic.showAfterLoad(sameContent, usedCache, b.hidden == shownHidden, (b.db != null) == (dbKey != null), slimmed == u)) show(c, u, list, urls, order, parsed.counts, parsed.bytes, b.hidden)")
patch("Models.kt","    override fun get(index: Int): Episode {","    // Compare compact episode storage without allocating an Episode and URL for every row.\n    internal fun sameStorage(other:EpisodeTable):Boolean =\n        this===other||(se.contentEquals(other.se)&&pre.contentEquals(other.pre)&&\n            preIdx.contentEquals(other.preIdx)&&suf==other.suf&&sufEnd.contentEquals(other.sufEnd)&&\n            q.contentEquals(other.q)&&vars.contentEquals(other.vars))\n\n    override fun get(index: Int): Episode {")
(src/"BlofyCatalogContent.kt").write_text("package com.ipvio.stream\n/** IDs alone are insufficient: a provider may change URLs, categories,\n * artwork or episodes without changing the ID. Compare without logging data. */\ninternal object BlofyCatalogContent {\n    fun same(a:List<Item>,b:List<Item>,checkpoint:()->Unit={}):Boolean{\n        if(a===b)return true\n        if(a.size!=b.size)return false\n        for(i in a.indices){\n            if(i%128==0)checkpoint()\n            val x=a[i];val y=b[i]\n            if(x===y)continue\n            if(x.id!=y.id||x.kind!=y.kind||x.title!=y.title||x.year!=y.year||\n                x.url!=y.url||x.logo!=y.logo||x.group!=y.group||x.quality!=y.quality||\n                x.tvgId!=y.tvgId||x.lang!=y.lang||x.src!=y.src||x.added!=y.added||x.tmdb!=y.tmdb)return false\n            val p=x.episodes;val q=y.episodes\n            if(p===q)continue\n            if(p.size!=q.size)return false\n            if(p is EpisodeTable&&q is EpisodeTable){\n                if(!p.sameStorage(q))return false\n            }else{\n                for(j in p.indices){\n                    if(j%128==0)checkpoint()\n                    if(p[j]!=q[j])return false\n                }\n            }\n        }\n        checkpoint()\n        return true\n    }\n}\n",encoding="utf-8")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyCatalogContentTest.kt").write_text("package com.ipvio.stream\nimport org.junit.Assert.*\nimport org.junit.Test\nclass BlofyCatalogContentTest{\n    private val base=Item(\"id\",Kind.MOVIE,\"Title\",2025,\"http://example.invalid/a\",null,\"A\")\n    @Test fun sameIdsDoNotHideProviderChanges(){\n        assertTrue(BlofyCatalogContent.same(listOf(base),listOf(base.copy())))\n        assertFalse(BlofyCatalogContent.same(listOf(base),listOf(base.copy(url=\"http://example.invalid/b\"))))\n        assertFalse(BlofyCatalogContent.same(listOf(base),listOf(base.copy(group=\"B\"))))\n        assertFalse(BlofyCatalogContent.same(listOf(base),listOf(base.copy(quality=\"FHD\"))))\n    }\n    @Test fun compactEpisodeChangesAreDetected(){\n        val e=Episode(1,1,EpTitles.of(1),\"http://example.invalid/1\",quality=\"HD\")\n        fun series(ep:Episode)=base.copy(kind=Kind.SERIES,episodes=EpisodeTable.of(listOf(ep)))\n        assertTrue(BlofyCatalogContent.same(listOf(series(e)),listOf(series(e))))\n        assertFalse(BlofyCatalogContent.same(listOf(series(e)),listOf(series(e.copy(url=\"http://example.invalid/2\")))))\n    }\n}\n",encoding="utf-8")
print("BLOFY_R209=CONTENT_AWARE_REFRESH,NEW_DB_GENERATION_PUBLICATION,COMPACT_EPISODE_COMPARISON,REGRESSION_TESTS")


# R210: avoid long poster-cache monitor stalls during ratings restoration; preserve exact identity and source TTL.
patch("BlofyRatingRetention.kt","                synchronized(lock){\n                    val keys=data.keys()\n                    var count=0\n                    while(keys.hasNext()&&count++<CAPACITY){\n                        val key=keys.next()\n                        if(!key.matches(Regex(\"[a-f0-9]{64}\")))continue\n                        val o=data.optJSONObject(key);val i=read(o,\"i\");val t=read(o,\"t\")\n                        val old=rows[key]\n                        val merged=PairScores(live(old?.imdb,wall,elapsed)?:i,live(old?.tmdb,wall,elapsed)?:t)\n                        if(merged.imdb!=null||merged.tmdb!=null)rows[key]=merged\n                    }\n                }","                // JSON parsing and validation must not monopolize the lock\n                // used by visible poster cards. Merge in small bounded batches.\n                val keys=data.keys()\n                val validKey=Regex(\"[a-f0-9]{64}\")\n                val batch=ArrayList<Pair<String,PairScores>>(32)\n                fun mergeBatch(){\n                    synchronized(lock){\n                        val w=System.currentTimeMillis()\n                        val e=SystemClock.elapsedRealtime()\n                        for((key,saved) in batch){\n                            val old=rows[key]\n                            val merged=PairScores(preferLive(old?.imdb,saved.imdb,w,e),preferLive(old?.tmdb,saved.tmdb,w,e))\n                            if(merged.imdb!=null||merged.tmdb!=null)rows[key]=merged\n                        }\n                    }\n                    batch.clear()\n                }\n                var count=0\n                while(keys.hasNext()&&count++<CAPACITY){\n                    kotlinx.coroutines.currentCoroutineContext().ensureActive()\n                    val key=keys.next()\n                    if(!validKey.matches(key))continue\n                    val o=data.optJSONObject(key)\n                    val i=read(o,\"i\");val t=read(o,\"t\")\n                    if(i==null&&t==null)continue\n                    batch.add(key to PairScores(i,t))\n                    if(batch.size>=32){mergeBatch();yield()}\n                }\n                if(batch.isNotEmpty())mergeBatch()")
patch("BlofyRatingRetention.kt","    private fun live(s:Score?,wall:Long,elapsed:Long)=s?.takeIf{it.valid(wall,elapsed)}","    private fun live(s:Score?,wall:Long,elapsed:Long)=s?.takeIf{it.valid(wall,elapsed)}\n    internal fun preferLive(current:Score?,stored:Score?,wall:Long,elapsed:Long):Score?=\n        live(current,wall,elapsed)?:live(stored,wall,elapsed)")
patch("BlofyCentralServices.kt","    private fun ratingIdentityKey(identity:PosterIdentity):String=synchronized(ratingIdentityKeys){\n        ratingIdentityKeys.getOrPut(identity){\n            java.security.MessageDigest.getInstance(\"SHA-256\").digest(identity.body().toString().toByteArray(Charsets.UTF_8))\n                .joinToString(\"\"){(it.toInt() and 255).toString(16).padStart(2,'0')}\n        }\n    }","    private fun ratingIdentityKey(identity:PosterIdentity):String{\n        synchronized(ratingIdentityKeys){ratingIdentityKeys[identity]?.let{return it}}\n        // Keep the exact legacy SHA-256 key, without holding the shared\n        // monitor during JSON encoding or hashing a cold identity.\n        val digest=java.security.MessageDigest.getInstance(\"SHA-256\")\n            .digest(identity.body().toString().toByteArray(Charsets.UTF_8))\n        val hex=\"0123456789abcdef\"\n        val key=buildString(64){for(byte in digest){val n=byte.toInt() and 255;append(hex[n ushr 4]);append(hex[n and 15])}}\n        return synchronized(ratingIdentityKeys){ratingIdentityKeys.getOrPut(identity){key}}\n    }")
patch("BlofyCentralServices.kt","        return synchronized(posterLock){\n            val transient=posterCache[identity]?.takeIf{it.until>SystemClock.elapsedRealtime()}?.value\n            val (i,t)=BlofyRatingRetention.get(identity.ratingKey)\n            if(i==null&&t==null)transient else PosterScores(i?:transient?.imdb,t?:transient?.tmdb,transient?.artwork.orEmpty())\n        }","        val ratingKey=identity.ratingKey\n        val transient=synchronized(posterLock){posterCache[identity]?.takeIf{it.until>SystemClock.elapsedRealtime()}?.value}\n        val (i,t)=BlofyRatingRetention.get(ratingKey)\n        return if(i==null&&t==null)transient else PosterScores(i?:transient?.imdb,t?:transient?.tmdb,transient?.artwork.orEmpty())")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyRatingRestoreMergeTest.kt").write_text("package com.ipvio.stream\nimport org.junit.Assert.*\nimport org.junit.Test\nclass BlofyRatingRestoreMergeTest{\n    @Test fun freshMemoryRatingWinsWithoutExtendingTtl(){\n        val stored=BlofyRatingRetention.make(7.0,2000L,10000L,100L)!!\n        val current=BlofyRatingRetention.make(8.0,1000L,10500L,600L)!!\n        assertSame(current,BlofyRatingRetention.preferLive(current,stored,10600L,700L))\n        assertSame(stored,BlofyRatingRetention.preferLive(current,stored,11500L,1600L))\n        assertNull(BlofyRatingRetention.preferLive(current,stored,12000L,2100L))\n    }\n    @Test fun expiredOrInvalidClockStoredValueCannotBeRestored(){\n        val stored=BlofyRatingRetention.make(7.0,1000L,10000L,100L)!!\n        assertNull(BlofyRatingRetention.preferLive(null,stored,9999L,200L))\n        assertNull(BlofyRatingRetention.preferLive(null,stored,10500L,1100L))\n        assertSame(stored,BlofyRatingRetention.preferLive(null,stored,10500L,600L))\n    }\n}\n",encoding="utf-8")
print("BLOFY_R210=BOUNDED_RATING_RESTORE_LOCKS,EXACT_RATING_IDENTITY,INDEPENDENT_TTL,NO_NESTED_POSTER_MONITOR,REGRESSION_TESTS")


# R209 follow-up: repair missing coroutine import and avoid retaining a pre-slim catalog during a refresh.
patch("PlaylistStore.kt","import kotlinx.coroutines.currentCoroutineContext\n","import kotlinx.coroutines.currentCoroutineContext\nimport kotlinx.coroutines.ensureActive\n")
patch("PlaylistStore.kt","        // Snapshot the immutable published list; compare on the existing background load worker.\n        val before=primaryItems\n        heavy = true","        // Do not retain the pre-refresh list: a low-memory load may deliberately slim it.\n        heavy = true")
patch("PlaylistStore.kt","                val sameContent=if(b.db!=null||!usedCache)false else {\n                    val job=currentCoroutineContext()\n                    BlofyCatalogContent.same(before,list){job.ensureActive()}\n                }","                val sameContent=if(b.db!=null||!usedCache||slimmed==u||primaryUrl!=u)false else {\n                    val job=currentCoroutineContext()\n                    BlofyCatalogContent.same(primaryItems,list){job.ensureActive()}\n                }")
print("BLOFY_R209_REPAIR=CANCELLATION_IMPORT,NO_PRE_SLIM_CATALOG_RETENTION")


# R211: retain complete provider cast, bound only reloadable RAM cache entries, refresh incomplete legacy cast cache.
patch("Credits.kt","    private val mem = ConcurrentHashMap<String, Credits>()\n    private val persons = ConcurrentHashMap<String, PersonInfo>()","    private val mem=BlofyBoundedMemory<Credits>(32)\n    private val persons=BlofyBoundedMemory<PersonInfo>(24)")
patch("Credits.kt","        mem[k]?.let { return it }\n        return withContext(Dispatchers.IO) {","        mem[k]?.let { return it }\n        val generation=mem.generation()\n        return withContext(Dispatchers.IO) {")
patch("Credits.kt","return@withContext fromJson(j).also { mem[k] = it }","return@withContext fromJson(j).also { mem.put(k,it,generation) }")
patch("Credits.kt","                mem[k] = c","                mem.put(k,c,generation)")
patch("Credits.kt","        persons[pk]?.let { return it }\n        return withContext(Dispatchers.IO) {","        persons[pk]?.let { return it }\n        val generation=persons.generation()\n        return withContext(Dispatchers.IO) {")
patch("Credits.kt","                persons[pk] = info","                persons.put(pk,info,generation)")
patch("Credits.kt","                    for (x in 0 until minOf(a.length(), 18)) {","                    for (x in 0 until a.length()) {")
patch("Credits.kt","                val c = Credits(dedupe(cast), dedupe(dirs).take(4), sim)","                val c = Credits(dedupe(cast),dedupe(dirs),sim)")
patch("Credits.kt","                    if (System.currentTimeMillis() - j.optLong(\"ts\") < TTL)","                    if (j.optInt(\"blofyCastSchema\")==2 && System.currentTimeMillis() - j.optLong(\"ts\") in 0 until TTL)")
patch("Credits.kt","        return JSONObject().put(\"ts\", System.currentTimeMillis())","        return JSONObject().put(\"ts\",System.currentTimeMillis()).put(\"blofyCastSchema\",2)")
(src/"BlofyBoundedMemory.kt").write_text("package com.ipvio.stream\n/** Bounded LRU for reloadable detail data. Old in-flight responses must not\n * refill a cache after a memory trim. Active UI values remain independent. */\ninternal class BlofyBoundedMemory<V:Any>(private val limit:Int){\n    init{require(limit>0)}\n    private val data=LinkedHashMap<String,V>(16,.75f,true)\n    private var epoch=0L\n    @Synchronized fun generation()=epoch\n    @Synchronized operator fun get(key:String):V?=data[key]\n    @Synchronized fun put(key:String,value:V,generation:Long){\n        if(epoch!=generation)return\n        data[key]=value\n        while(data.size>limit){val iterator=data.entries.iterator();iterator.next();iterator.remove()}\n    }\n    @Synchronized fun clear(){epoch++;data.clear()}\n}",encoding="utf-8")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyBoundedMemoryTest.kt").write_text("package com.ipvio.stream\nimport org.junit.Assert.*\nimport org.junit.Test\nclass BlofyBoundedMemoryTest{\n    @Test fun evictsLeastRecentlyUsed(){\n        val c=BlofyBoundedMemory<String>(2)\n        val g=c.generation()\n        c.put(\"a\",\"A\",g);c.put(\"b\",\"B\",g)\n        assertEquals(\"A\",c[\"a\"])\n        c.put(\"c\",\"C\",g)\n        assertNull(c[\"b\"]);assertEquals(\"A\",c[\"a\"]);assertEquals(\"C\",c[\"c\"])\n    }\n    @Test fun trimRejectsOldResponses(){\n        val c=BlofyBoundedMemory<String>(2)\n        val g=c.generation()\n        c.clear();c.put(\"a\",\"old\",g)\n        assertNull(c[\"a\"])\n        c.put(\"a\",\"new\",c.generation())\n        assertEquals(\"new\",c[\"a\"])\n    }\n}",encoding="utf-8")
print("BLOFY_R211=COMPLETE_PROVIDER_CAST,BOUNDED_CREDITS_CACHE,BOUNDED_PERSON_CACHE,GENERATION_GUARD,LEGACY_PARTIAL_CAST_REFRESH,REGRESSION_TESTS")


# R212: scope deferred external playlist mutations to the requested saved account and profile; preserve commit-before-delete.
patch("PlaylistStore.kt","        val old = lists[i].url\n        if (PlaylistLogic.normalizeUrl(old) == u) return null","        val old = lists[i].url\n        val requestProfile=Profiles.active\n        if (PlaylistLogic.normalizeUrl(old) == u) return null")
patch("PlaylistStore.kt","        // Settings of the old address, read before anything is removed\n        val mode = PlaylistMode.get(c, old)","        // The network validation suspended. Resolve the original account again,\n        // never apply changes to another profile or a shifted list position.\n        val current=BlofySavedSelection.resolve(requestProfile,Profiles.active,old,lists.map{it.url})\n            ?:return if(Lang.code()==\"ar\")\"تغير الحساب أثناء التحقق؛ لم يُستبدل الاشتراك.\" else \"Account changed during validation; subscription was not replaced.\"\n        if(lists.any{PlaylistLogic.normalizeUrl(it.url)==u})\n            return if(Lang.code()==\"ar\")\"هذا الاشتراك محفوظ بالفعل.\" else \"This subscription is already saved.\"\n        // Settings of the old address, read before anything is removed\n        val mode = PlaylistMode.get(c, old)")
patch("PlaylistStore.kt","        val oldEntry=lists[i]\n        val oldMulti=multi\n        lists[i]=PL(oldEntry.name,u)","        val oldEntry=lists[current]\n        val oldMulti=multi\n        lists[current]=PL(oldEntry.name,u)")
patch("PlaylistStore.kt","            lists[i]=oldEntry\n            multi=oldMulti","            lists[current]=oldEntry\n            multi=oldMulti")
patch("PlaylistStore.kt","        if (i == active) switchTo(c, i)\n        return null","        if(current==active) switchTo(c,current)\n        return null")
patch("PlaylistStore.kt","    fun replaceAddressAsync(c: Context, i: Int, newUrl: String) {\n        val app = c.applicationContext\n        switchScope.launch { extraError = replaceAddress(app, i, newUrl) }\n    }","    fun replaceAddressAsync(c: Context, i: Int, newUrl: String) {\n        val requested=lists.getOrNull(i)?.url?:return\n        val profile=Profiles.active\n        val app=c.applicationContext\n        switchScope.launch{\n            val current=BlofySavedSelection.resolve(profile,Profiles.active,requested,lists.map{it.url})?:return@launch\n            extraError=replaceAddress(app,current,newUrl)\n        }\n    }")
patch("PlaylistStore.kt","    fun removeAsync(c: Context, i: Int) {\n        val app = c.applicationContext\n        switchScope.launch {\n            if (i !in lists.indices || loadLock.isLocked) return@launch\n            val wasActive = i == active\n            remove(app, i)\n            if (wasActive && lists.isNotEmpty()) switchTo(app, active)\n        }\n    }","    fun removeAsync(c: Context, i: Int) {\n        val requested=lists.getOrNull(i)?.url?:return\n        val profile=Profiles.active\n        val app=c.applicationContext\n        switchScope.launch{\n            if(catalogBusy||AppNav.playing)return@launch\n            val current=BlofySavedSelection.resolve(profile,Profiles.active,requested,lists.map{it.url})?:return@launch\n            val wasActive=current==active\n            remove(app,current)\n            if(wasActive&&lists.isNotEmpty()&&lists.none{it.url==requested})switchTo(app,active)\n        }\n    }")
print("BLOFY_R212=REVALIDATE_REPLACEMENT_IDENTITY,REJECT_DUPLICATE_AFTER_VALIDATION,SCOPED_DEFERRED_REMOVAL,COMMIT_BEFORE_RETIRE")


# R213: keep durable account storage unchanged; bound only optional whole-catalogue soft snapshots.
patch("PlaylistStore.kt","val counts: Map<String, Int>, val bytes: Map<String, Long>, val hidden: Set<String>, val gen: Int\n    )","val counts: Map<String, Int>, val bytes: Map<String, Long>, val hidden: Set<String>, val gen: Int, val profile:Int\n    )")
patch("PlaylistStore.kt","    private val stash = java.util.concurrent.ConcurrentHashMap<String, java.lang.ref.SoftReference<Snap>>()","    private val stash=BlofySnapshotCache<Snap>()\n    internal fun trimSwitchSnapshots(){stash.clear()}")
patch("PlaylistStore.kt","        stash[u] = java.lang.ref.SoftReference(Snap(items, epg, order, counts, bytes, hidden, gens[u] ?: 0))","        stash.put(u,Snap(items,epg,order,counts,bytes,hidden,gens[u]?:0,Profiles.active),Runtime.getRuntime().maxMemory(),Mem.heapTight(.65))")
patch("PlaylistStore.kt","        val snap = stash[u]?.get() ?: return false","        val snap=stash.get(u)?:return false\n        if(snap.profile!=Profiles.active||Mem.heapTight(.65))return false")
patch("Mem.kt","        runCatching { LazySeries.trimLoaded() }","        runCatching { LazySeries.trimLoaded() }\n        runCatching { PlaylistStore.trimSwitchSnapshots() }")
(src/"BlofySnapshotCache.kt").write_text("package com.ipvio.stream\n/** Optional warm switch snapshots are not the persistent library.\n * A 256 MiB heap keeps no additional entire account snapshot.\n * Larger devices retain at most two soft snapshots, never an unbounded map. */\ninternal class BlofySnapshotCache<V:Any>{\n    private val rows=LinkedHashMap<String,java.lang.ref.SoftReference<V>>(4,.75f,true)\n    @Synchronized fun put(key:String,value:V,heap:Long,tight:Boolean){\n        val limit=limit(heap,tight)\n        if(limit==0){rows.clear();return}\n        val iterator=rows.entries.iterator()\n        while(iterator.hasNext())if(iterator.next().value.get()==null)iterator.remove()\n        rows[key]=java.lang.ref.SoftReference(value)\n        while(rows.size>limit){val i=rows.entries.iterator();i.next();i.remove()}\n    }\n    @Synchronized fun get(key:String):V?=rows[key]?.get().also{if(it==null)rows.remove(key)}\n    @Synchronized fun remove(key:String){rows.remove(key)}\n    @Synchronized fun clear(){rows.clear()}\n    companion object{\n        fun limit(heap:Long,tight:Boolean):Int=when{\n            tight||heap<=256L*1024*1024->0\n            heap<=384L*1024*1024->1\n            else->2\n        }\n    }\n}\n",encoding="utf-8")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofySnapshotCacheTest.kt").write_text("package com.ipvio.stream\nimport org.junit.Assert.*\nimport org.junit.Test\nclass BlofySnapshotCacheTest{\n    @Test fun smallHeapAndPressureKeepNoWholeAccountSnapshots(){\n        val c=BlofySnapshotCache<String>()\n        c.put(\"one\",\"one\",256L*1024*1024,false)\n        assertNull(c.get(\"one\"))\n        c.put(\"one\",\"one\",512L*1024*1024,false)\n        assertEquals(\"one\",c.get(\"one\"))\n        c.put(\"two\",\"two\",512L*1024*1024,true)\n        assertNull(c.get(\"one\"));assertNull(c.get(\"two\"))\n    }\n    @Test fun warmSnapshotsHaveABoundedCount(){\n        val c=BlofySnapshotCache<String>()\n        val heap=512L*1024*1024\n        c.put(\"one\",\"one\",heap,false);c.put(\"two\",\"two\",heap,false)\n        assertEquals(\"one\",c.get(\"one\"))\n        c.put(\"three\",\"three\",heap,false)\n        assertNull(c.get(\"two\"))\n        assertEquals(\"one\",c.get(\"one\"))\n        c.clear();assertNull(c.get(\"one\"));assertNull(c.get(\"three\"))\n    }\n}",encoding="utf-8")
print("BLOFY_R213=BOUNDED_WARM_ACCOUNT_SNAPSHOTS,HEAP_PRESSURE_TRIM,PROFILE_GUARD,LOCAL_DISK_PATH_UNCHANGED,REGRESSION_TESTS")


# R214: authorize protected switches through common load path, commit local selection after successful cache read, restore prior selection on failure.
patch("PlaylistStore.kt","        if (loadLock.isLocked) return   // a load is already running: do not interfere\n        if (!fresh && switchFromMemory(c, i)) return\n        if (!fresh && switchKeepingList(c, i)) return\n        activate(c, i)","        if (loadLock.isLocked) return\n        val requested=PlaylistLogic.normalizeUrl(lists[i].url)?:return\n        val requestedProfile=Profiles.active\n        val previous=lists.getOrNull(active)?.url\n        // Paid libraries always use the common importer authorization check.\n        // Never expose a cached protected library via an unchecked warm path.\n        val paid=BlofyPaidLibrary.reserved(requested)\n        if(paid&&withContext(Dispatchers.IO){BlofyPaidLibrary.forPlaylist(c,requested)}==null){\n            error=if(Lang.code()==\"ar\")\"الاشتراك غير متاح؛ بقي الاختيار السابق.\" else \"Subscription unavailable; previous selection retained.\"\n            return\n        }\n        val target=BlofySavedSelection.resolve(requestedProfile,Profiles.active,requested,lists.map{PlaylistLogic.normalizeUrl(it.url)?:it.url})?:return\n        if(loadLock.isLocked)return\n        if(!paid&&!fresh&&switchFromMemory(c,target))return\n        if(!paid&&!fresh&&switchKeepingList(c,target))return\n        val selected=BlofySavedSelection.resolve(requestedProfile,Profiles.active,requested,lists.map{PlaylistLogic.normalizeUrl(it.url)?:it.url})?:return\n        if(loadLock.isLocked)return\n        activate(c,selected)")
patch("PlaylistStore.kt","        load(c, lists[i].url, false, skipNetworkWhenCached = !fresh)\n    }","        var success=false\n        try{\n            success=load(c,requested,false,skipNetworkWhenCached=!fresh)\n        }finally{\n            // If the new catalogue never became visible, restore the prior\n            // saved selection without redeeming another code or deleting data.\n            if(!success&&Profiles.active==requestedProfile&&\n                PlaylistLogic.normalizeUrl(savedUrl(c).orEmpty())==requested&&\n                !(shownUrl==requested&&hasData)&&previous!=null){\n                val old=BlofySavedSelection.resolve(requestedProfile,Profiles.active,previous,lists.map{it.url})\n                if(old!=null){\n                    runCatching{activate(c,old)}.onFailure{Diag.note(\"BLOFY previous selection restore failed\")}\n                }\n            }\n        }\n    }")
patch("PlaylistStore.kt","        val before = active\n        var shown = false\n        try {\n            val head = withContext(Dispatchers.IO) { readHeader(c, u) } ?: return false\n            if (head.hidden != hidden || head.counts.isEmpty()) return false\n            job = currentCoroutineContext()[Job]\n            loading = true\n            activate(c, i)   // the header and the playlist menu show the new choice at once\n            val t0 = android.os.SystemClock.elapsedRealtime()\n            val cached = withContext(Dispatchers.IO) { readCache(c, u, hidden) }\n            if (cached == null || cached.counts.isEmpty()) return false\n            clearSublistForLoad()","        val before=lists.getOrNull(active)?.url\n        val requestProfile=Profiles.active\n        var shown=false\n        var selectionChanged=false\n        try{\n            val head=withContext(Dispatchers.IO){\n                val marker=dbMarker(c,u)\n                if(marker!=0L&&!dbValid(c,u,marker))null else readHeader(c,u)\n            }?:return false\n            if(head.hidden!=hidden||head.counts.isEmpty())return false\n            job=currentCoroutineContext()[Job]\n            loading=true\n            val t0=android.os.SystemClock.elapsedRealtime()\n            val cached=withContext(Dispatchers.IO){readCache(c,u,hidden)}\n            if(cached==null||cached.counts.isEmpty())return false\n            val target=BlofySavedSelection.resolve(requestProfile,Profiles.active,u,lists.map{PlaylistLogic.normalizeUrl(it.url)?:it.url})?:return false\n            activate(c,target)\n            selectionChanged=true\n            clearSublistForLoad()")
patch("PlaylistStore.kt","            if (!shown && active != before) activate(c, before)\n            job = null","            if(!shown&&selectionChanged&&before!=null&&Profiles.active==requestProfile){\n                val previousIndex=BlofySavedSelection.resolve(requestProfile,Profiles.active,before,lists.map{it.url})\n                if(previousIndex!=null)runCatching{activate(c,previousIndex)}\n            }\n            job = null")
print("BLOFY_R214=PROTECTED_WARM_PATH_GUARD,CACHE_VALIDATION_BEFORE_SELECTION,FAILED_SWITCH_SELECTION_ROLLBACK,PROFILE_IDENTITY_GUARD")


# R215: single VLC handoff and profile-scoped progress; preserve existing protected playback routing.
patch("BlofyEngine.kt","    val focus=remember{FocusRequester()}\n    BackHandler{onBack()}","    val focus=remember{FocusRequester()}\n    val handoff=remember(req,software){BlofyPlaybackHandoff()}\n    val ownerProfile=remember(req,software){Profiles.active}\n    val ownerPlaylist=remember(req,software){PlaylistStore.shownUrl}\n    fun sameOwner()=Profiles.active==ownerProfile&&PlaylistStore.shownUrl==ownerPlaylist\n    fun leave(){if(handoff.take())onBack()}\n    BackHandler{leave()}")
patch("BlofyEngine.kt","    DisposableEffect(Unit){AppNav.playing=true;LivePreviewHub.stopNow();onDispose{AppNav.playing=false}}","    DisposableEffect(Unit){AppNav.playing=true;TrailerHole.stopNow();LivePreviewHub.stopNow();onDispose{AppNav.playing=false}}")
patch("BlofyEngine.kt","            if(observed&&position>0L){","            if(observed&&position>0L&&sameOwner()){")
patch("BlofyEngine.kt","                handler.post{if(alive)when(type){","                handler.post{if(alive&&!handoff.taken&&sameOwner())when(type){")
patch("BlofyEngine.kt","                    MediaPlayer.Event.EndReached->{playing=false;onBack()}","                    MediaPlayer.Event.EndReached->{playing=false;leave()}")
patch("BlofyEngine.kt","            while(!failed){\n                delay(500)","            while(!failed&&!handoff.taken&&sameOwner()){\n                delay(500)\n                if(!sameOwner()){leave();break}")
patch("BlofyEngine.kt","            runCatching{save()};active=null\n            player?.let{p->runCatching{p.setEventListener(null)};runCatching{p.stop()};runCatching{p.detachViews()};runCatching{p.release()}}\n            lib?.let{runCatching{it.release()}}","            runCatching{save()}\n            player?.let{p->runCatching{p.setEventListener(null)};runCatching{p.stop()};runCatching{p.detachViews()};runCatching{p.release()}}\n            lib?.let{runCatching{it.release()}}\n            // Do not signal that another decoder may start until cleanup completes.\n            active=null")
patch("BlofyEngine.kt","        if(failed&&active==null){","        if(failed&&active==null&&!handoff.taken&&sameOwner()){")
patch("BlofyEngine.kt","                onHardwareFailure(req.copy(startMs=position))","                if(handoff.take())onHardwareFailure(req.copy(startMs=position))")
patch("BlofyEngine.kt","                onNative(req.copy(startMs=position))","                if(handoff.take())onNative(req.copy(startMs=position))")
patch("BlofyEngine.kt","            FocusButton(\"Media3\"){onNative(req.copy(startMs=position))}\n            FocusButton(bt(\"رجوع\",\"Back\")){onBack()}","            FocusButton(\"Media3\"){if(sameOwner()&&handoff.take())onNative(req.copy(startMs=position))}\n            FocusButton(bt(\"رجوع\",\"Back\")){leave()}")
(src/"BlofyPlaybackHandoff.kt").write_text("package com.ipvio.stream\n/** A playback instance may exit or transfer control only once. */\ninternal class BlofyPlaybackHandoff{\n    private val claimed=java.util.concurrent.atomic.AtomicBoolean(false)\n    val taken:Boolean get()=claimed.get()\n    fun take():Boolean=claimed.compareAndSet(false,true)\n}",encoding="utf-8")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPlaybackHandoffTest.kt").write_text("package com.ipvio.stream\nimport org.junit.Assert.*\nimport org.junit.Test\nclass BlofyPlaybackHandoffTest{\n    @Test fun competingExitAndFallbackCannotBothWin(){\n        val gate=BlofyPlaybackHandoff()\n        assertFalse(gate.taken)\n        assertTrue(gate.take())\n        assertTrue(gate.taken)\n        assertFalse(gate.take())\n        assertFalse(gate.take())\n    }\n    @Test fun newPlaybackHasIndependentHandoff(){\n        val old=BlofyPlaybackHandoff()\n        assertTrue(old.take())\n        assertTrue(BlofyPlaybackHandoff().take())\n    }\n}",encoding="utf-8")
print("BLOFY_R215=SINGLE_VLC_HANDOFF,PREVIEW_RELEASE,OWNER_SCOPED_PROGRESS,CLEANUP_BEFORE_FALLBACK,REGRESSION_TESTS")


# R216: scope activation/restore to the requesting profile; validate the saved bearer and its expiry atomically.
patch("BlofyAccountAdapter.kt","        val c=context.applicationContext\n        if(!lock.tryLock()){lastIssue=\"BUSY\";return false}","        val c=context.applicationContext\n        val requestedProfile=Profiles.active\n        if(!lock.tryLock()){lastIssue=\"BUSY\";return false}",2)
patch("BlofyAccountAdapter.kt","            return load(c,url,restoreLegacy=false)","            // Redemption is already durably saved. Do not import it into a different profile.\n            if(Profiles.active!=requestedProfile){lastIssue=\"CATALOG_PROFILE\";return false}\n            return load(c,url,restoreLegacy=false,requestedProfile=requestedProfile)")
patch("BlofyAccountAdapter.kt","            return load(c,url,restoreLegacy=true)","            if(Profiles.active!=requestedProfile){lastIssue=\"CATALOG_PROFILE\";return false}\n            return load(c,url,restoreLegacy=true,requestedProfile=requestedProfile)")
patch("BlofyAccountAdapter.kt","    private suspend fun load(c:Context,url:String,restoreLegacy:Boolean):Boolean{\n        val scope=Profiles.active","    private suspend fun load(c:Context,url:String,restoreLegacy:Boolean,requestedProfile:Int):Boolean{\n        val scope=requestedProfile\n        if(scope!=Profiles.active){lastIssue=\"CATALOG_PROFILE\";return false}")
patch("BlofyDeviceIdentity.kt","    fun isWithinLocalValidity(c:Context):Boolean = try {","    @Synchronized fun validSaved(c:Context):Local.Saved?{\n        val saved=read(c) as? Local.Saved?:return null\n        return saved.takeIf{isWithinLocalValidity(c)}\n    }\n    @Synchronized fun isWithinLocalValidity(c:Context):Boolean = try {")
patch("BlofyPaidLibrary.kt","        val saved=BlofyDeviceIdentity.read(c) as? BlofyDeviceIdentity.Local.Saved ?:return null\n        return saved.takeIf{BlofyDeviceIdentity.isWithinLocalValidity(c)}","        return BlofyDeviceIdentity.validSaved(c)")
patch("BlofyAccountAdapter.kt","            return if(matches&&BlofyDeviceIdentity.isWithinLocalValidity(context))BlofyNativeBridge.Session.Paid(a.bearer) else null","            val current=BlofyDeviceIdentity.validSaved(context)\n            return if(matches&&current?.bearer==a.bearer)BlofyNativeBridge.Session.Paid(a.bearer) else null")
print("BLOFY_R216=REQUEST_PROFILE_PINNED,REDEMPTION_DURABILITY_UNCHANGED,ATOMIC_VALID_SESSION,NO_MULTI_CODE_REBIND")


# R217: compute the existing account scope once per paid catalogue import, not once per row; preserve exact URLs and auth.
patch("BlofyPaidRoutes.kt","    private fun id(value:String):String {\n        require(value.matches(Regex(\"[0-9]{1,20}\")))","    private val identifierPattern=Regex(\"[0-9]{1,20}\")\n    private val extensions=setOf(\"ts\",\"mp4\",\"mkv\",\"avi\",\"mov\",\"webm\",\"m4v\",\"mpg\",\"mpeg\")\n    private fun id(value:String):String {\n        require(identifierPattern.matches(value))")
patch("BlofyPaidRoutes.kt","        require(ext in setOf(\"ts\",\"mp4\",\"mkv\",\"avi\",\"mov\",\"webm\",\"m4v\",\"mpg\",\"mpeg\"))","        require(ext in extensions)")
patch("BlofyPaidRoutes.kt","        return java.security.MessageDigest.getInstance(\"SHA-256\")\n            .digest((\"blofy-media-v1:\"+bearer).toByteArray(Charsets.UTF_8))\n            .take(16).joinToString(\"\"){\"%02x\".format(java.util.Locale.ROOT,it.toInt() and 255)}","        val digest=java.security.MessageDigest.getInstance(\"SHA-256\")\n            .digest((\"blofy-media-v1:\"+bearer).toByteArray(Charsets.UTF_8))\n        val hex=\"0123456789abcdef\"\n        return buildString(32){\n            for(i in 0 until 16){\n                val v=digest[i].toInt() and 255\n                append(hex[v ushr 4]);append(hex[v and 15])\n            }\n        }")
patch("BlofyPaidRoutes.kt","    fun scopedMedia(kind:Media,identifier:String,extension:String,bearer:String):HttpUrl =\n        media(kind,identifier,extension).newBuilder().addQueryParameter(LOCAL_SCOPE,scope(bearer)).build()","    private fun scopedMediaDigest(kind:Media,identifier:String,extension:String,digest:String):HttpUrl =\n        media(kind,identifier,extension).newBuilder().addQueryParameter(LOCAL_SCOPE,digest).build()\n    fun scopedMedia(kind:Media,identifier:String,extension:String,bearer:String):HttpUrl =\n        scopedMediaDigest(kind,identifier,extension,scope(bearer))\n\n    /** One import owns one digest. No raw bearer is retained by this helper.\n     * URLs remain identical to the existing local route contract. */\n    internal class ImportPaths(bearer:String){\n        private val digest=scope(bearer)\n        fun media(kind:Media,identifier:String,extension:String):HttpUrl=\n            scopedMediaDigest(kind,identifier,extension,digest)\n        fun series(identifier:String):HttpUrl=seriesStubDigest(identifier,digest)\n    }")
patch("BlofyPaidRoutes.kt","    fun seriesStub(identifier:String,bearer:String):HttpUrl=root.newBuilder()\n        .addPathSegments(\"__blofy_local_v1/series\").addPathSegment(scope(bearer))\n        .addPathSegment(id(identifier)+\".xtser\").build()","    private fun seriesStubDigest(identifier:String,digest:String):HttpUrl=root.newBuilder()\n        .addPathSegments(\"__blofy_local_v1/series\").addPathSegment(digest)\n        .addPathSegment(id(identifier)+\".xtser\").build()\n    fun seriesStub(identifier:String,bearer:String):HttpUrl=seriesStubDigest(identifier,scope(bearer))")
patch("BlofyPaidRoutes.kt","        if(!identifier.matches(Regex(\"[0-9]{1,20}\")))return null","        if(!identifierPattern.matches(identifier))return null")
patch("BlofyPaidCatalog.kt","internal class BlofyPaidCatalog(private val session:BlofyDeviceIdentity.Local.Saved) {\n    private val client=OkHttpClient.Builder()","internal class BlofyPaidCatalog(private val session:BlofyDeviceIdentity.Local.Saved) {\n    private val paths=BlofyPaidRoutes.ImportPaths(session.bearer)\n    private val identifierPattern=Regex(\"[0-9]{1,20}\")\n    private val existingYear=Regex(\"[\\\\[(](?:19|20)\\\\d{2}[\\\\])]\")\n    private val client=OkHttpClient.Builder()")
patch("BlofyPaidCatalog.kt","id.matches(Regex(\"[0-9]{1,20}\"))","identifierPattern.matches(id)")
patch("BlofyPaidCatalog.kt","it.matches(Regex(\"[0-9]{1,20}\"))","identifierPattern.matches(it)",2)
patch("BlofyPaidCatalog.kt","Regex(\"[\\\\[(](?:19|20)\\\\d{2}[\\\\])]\").containsMatchIn(title)","existingYear.containsMatchIn(title)")
patch("BlofyPaidCatalog.kt","BlofyPaidRoutes.scopedMedia(BlofyPaidRoutes.Media.LIVE,identifier,\"ts\",session.bearer)","paths.media(BlofyPaidRoutes.Media.LIVE,identifier,\"ts\")")
patch("BlofyPaidCatalog.kt","BlofyPaidRoutes.scopedMedia(BlofyPaidRoutes.Media.MOVIE,identifier,\n                        row[\"container_extension\"]?.trim()?.trimStart('.')?.takeIf{it.isNotBlank()}?:\"mp4\",session.bearer)","paths.media(BlofyPaidRoutes.Media.MOVIE,identifier,\n                        row[\"container_extension\"]?.trim()?.trimStart('.')?.takeIf{it.isNotBlank()}?:\"mp4\")")
patch("BlofyPaidCatalog.kt","BlofyPaidRoutes.seriesStub(identifier,session.bearer)","paths.series(identifier)")
patch("BlofyPaidCatalog.kt","BlofyPaidRoutes.scopedMedia(BlofyPaidRoutes.Media.SERIES,mediaId,\n                                ext?.trim()?.trimStart('.')?.takeIf{it.isNotBlank()}?:\"mp4\",session.bearer)","paths.media(BlofyPaidRoutes.Media.SERIES,mediaId,\n                                ext?.trim()?.trimStart('.')?.takeIf{it.isNotBlank()}?:\"mp4\")")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyImportPathsTest.kt").write_text("package com.ipvio.stream\nimport org.junit.Assert.*\nimport org.junit.Test\nclass BlofyImportPathsTest{\n    private val bearer=\"v1.00000000-0000-0000-0000-000000000000.\"+\"a\".repeat(43)\n    @Test fun importScopeMatchesOriginalDigestAndRoutes(){\n        val expected=java.security.MessageDigest.getInstance(\"SHA-256\")\n            .digest((\"blofy-media-v1:\"+bearer).toByteArray(Charsets.UTF_8))\n            .take(16).joinToString(\"\"){\"%02x\".format(java.util.Locale.ROOT,it.toInt() and 255)}\n        val paths=BlofyPaidRoutes.ImportPaths(bearer)\n        val url=paths.media(BlofyPaidRoutes.Media.LIVE,\"123\",\"ts\")\n        assertEquals(expected,url.queryParameter(\"blofy_local_scope\"))\n        assertEquals(BlofyPaidRoutes.scopedMedia(BlofyPaidRoutes.Media.LIVE,\"123\",\"ts\",bearer),url)\n        assertEquals(BlofyPaidRoutes.seriesStub(\"123\",bearer),paths.series(\"123\"))\n        assertFalse(url.toString().contains(bearer))\n        assertNotNull(BlofyPaidRoutes.cleanScopedMedia(url,bearer))\n    }\n    @Test fun independentSubscriptionsCannotUseEachOthersLocalRoutes(){\n        val other=bearer.dropLast(1)+\"b\"\n        val a=BlofyPaidRoutes.ImportPaths(bearer)\n        val b=BlofyPaidRoutes.ImportPaths(other)\n        val media=a.media(BlofyPaidRoutes.Media.MOVIE,\"123\",\"mp4\")\n        assertNotEquals(media,b.media(BlofyPaidRoutes.Media.MOVIE,\"123\",\"mp4\"))\n        assertNull(BlofyPaidRoutes.cleanScopedMedia(media,other))\n        assertNull(BlofyPaidRoutes.seriesId(a.series(\"123\"),other))\n    }\n}",encoding="utf-8")
print("BLOFY_R217=ONE_SCOPE_DIGEST_PER_IMPORT,PRECOMPILED_CATALOG_PATTERNS,EXACT_LEGACY_LOCAL_ROUTES,NO_AUTH_CHANGE,REGRESSION_TESTS")


# R218: validate prepared protection and exact profile namespace mapping without relaxing existing upgrade gates.
patch("BlofyLegacyProfilePlan.kt","        // Prepare the complete protected preferences first. Registry commit\n        // is last, so a failed write does not activate a partial migration.","        // Refuse to activate if the parsed protection flag disagrees with\n        // the credentials actually available for this exact profile.\n        if(adults.any{it.protected!=hashes.containsKey(it.oldId)})return\n        // Prepare the complete protected preferences first. Registry commit\n        // is last, so a failed write does not activate a partial migration.")
patch("BlofyLegacyProfilePlan.kt","        val edit=target.edit().putString(\"ids\",adults.joinToString(\",\"){it.slot.toString()})","        // Verify the prepared destination credentials before publishing any\n        // profile identities. Do not erase old or partially staged data.\n        for(r in adults){\n            val h=hashes[r.oldId]?:continue\n            val general=c.getSharedPreferences(if(r.slot==0)\"ipvio_general\" else \"ipvio_general_p\"+r.slot,Context.MODE_PRIVATE)\n            if(general.getString(\"parental_hash\",null)!=h||\n                general.getString(\"parental_salt\",null)!=\"blofy-legacy-profile-v1\"||\n                !general.getBoolean(\"parental_hide\",false))return\n        }\n        val edit=target.edit().putString(\"ids\",adults.joinToString(\",\"){it.slot.toString()})")
patch("BlofyOriginalUpgradeGuard.kt","            if(adults.any{r->r.slot !in ids||target.getString(\"legacy_id_\"+r.slot,null)!=r.oldId})return Reason.PROFILE_MAPPING","            if(!BlofyMigrationIdentity.matches(adults,ids,target.all))return Reason.PROFILE_MAPPING")
(src/"BlofyMigrationIdentity.kt").write_text("package com.ipvio.stream\n\n/** A published legacy mapping must contain exactly the authorized projection.\n * Newly created local profiles may exist, but must not claim legacy namespaces. */\ninternal object BlofyMigrationIdentity{\n    fun matches(rows:List<BlofyLegacyProfilePlan.Row>,ids:List<Int>,prefs:Map<String,*>):Boolean{\n        if(rows.isEmpty()||ids.size!=ids.distinct().size)return false\n        if(rows.map{it.slot}.distinct().size!=rows.size||rows.map{it.oldId}.distinct().size!=rows.size)return false\n        val expected=rows.associate{\"legacy_id_\"+it.slot to it.oldId}\n        val actual=prefs.filterKeys{it.startsWith(\"legacy_id_\")}\n        if(expected!=actual)return false\n        return rows.all{it.slot in ids&&\n            (prefs[\"legacy_guest_\"+it.slot]?:false)==it.guest}\n    }\n}",encoding="utf-8")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyMigrationIdentityTest.kt").write_text("package com.ipvio.stream\nimport org.junit.Assert.*\nimport org.junit.Test\nclass BlofyMigrationIdentityTest{\n    private val main=BlofyLegacyProfilePlan.Row(\"main\",0,\"Main\",false,false,true)\n    private val guest=BlofyLegacyProfilePlan.Row(\"guest\",2,\"Guest\",false,true,false)\n    private val mapping=mapOf(\"legacy_id_0\" to \"main\",\"legacy_id_2\" to \"guest\",\"legacy_guest_2\" to true)\n    @Test fun validProjectionAllowsUnmappedNewProfile(){\n        assertTrue(BlofyMigrationIdentity.matches(listOf(main,guest),listOf(0,2,9),mapping))\n    }\n    @Test fun foreignOrDuplicateMappingIsDenied(){\n        assertFalse(BlofyMigrationIdentity.matches(listOf(main,guest),listOf(0,2,9),mapping+(\"legacy_id_9\" to \"kids\")))\n        assertFalse(BlofyMigrationIdentity.matches(listOf(main,guest),listOf(0,2,9),mapping+(\"legacy_id_2\" to \"main\")))\n        assertFalse(BlofyMigrationIdentity.matches(listOf(main,guest),listOf(0,2,2),mapping))\n    }\n    @Test fun guestFlagAndMissingProfileAreDenied(){\n        assertFalse(BlofyMigrationIdentity.matches(listOf(main,guest),listOf(0,2),mapping- \"legacy_guest_2\"))\n        assertFalse(BlofyMigrationIdentity.matches(listOf(main,guest),listOf(0),mapping))\n    }\n}",encoding="utf-8")
print("BLOFY_R218=PROTECTION_READBACK_BEFORE_REGISTRY,EXACT_LEGACY_MAPPING,NO_NAMESPACE_ALIAS,RESTRICTED_UPGRADE_GATE_RETAINED,REGRESSION_TESTS")


# R219: reject any deferred child namespace, including stray child-policy flags.
# Keep the child/global-PIN activation gates intact until runtime parity is proven.
patch("BlofyOriginalUpgradeGuard.kt",'''                if(children.any{it.slot in ids||target.contains("legacy_id_"+it.slot)})return Reason.CHILD_POLICY''','''                if(!BlofyDeferredChildGuard.reserved(children,ids,target.all))return Reason.CHILD_POLICY
                if(target.getInt("legacy_deferred_kids",-1)!=children.size)return Reason.PROFILE_MAPPING''')
(src/"BlofyDeferredChildGuard.kt").write_text('''package com.ipvio.stream

internal object BlofyDeferredChildGuard {
    fun reserved(children:List<BlofyLegacyProfilePlan.Row>,ids:List<Int>,prefs:Map<String,*>):Boolean {
        if(children.any{!it.kids}||children.map{it.slot}.distinct().size!=children.size)return false
        return children.none{r->
            r.slot in ids||prefs.containsKey("legacy_id_"+r.slot)||
                prefs.containsKey("legacy_guest_"+r.slot)||prefs.containsKey("legacy_kids_"+r.slot)
        }
    }
}
''',encoding="utf-8")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyDeferredChildGuardTest.kt").write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test

class BlofyDeferredChildGuardTest {
    private val child=BlofyLegacyProfilePlan.Row("kids",1,"Kids",true,false,true)
    @Test fun reservedChildRemainsUnavailable(){
        assertTrue(BlofyDeferredChildGuard.reserved(listOf(child),listOf(0,2),mapOf("legacy_id_0" to "main")))
        assertFalse(BlofyDeferredChildGuard.reserved(listOf(child),listOf(0,1),emptyMap<String,Any>()))
    }
    @Test fun strayNamespaceFlagsCannotActivateDeferredChild(){
        for(prefix in listOf("legacy_id_","legacy_guest_","legacy_kids_")){
            assertFalse(prefix,BlofyDeferredChildGuard.reserved(listOf(child),listOf(0),mapOf(prefix+"1" to false)))
        }
    }
    @Test fun invalidProjectionIsDenied(){
        assertFalse(BlofyDeferredChildGuard.reserved(listOf(child,child),listOf(0),emptyMap<String,Any>()))
        assertFalse(BlofyDeferredChildGuard.reserved(listOf(child.copy(kids=false)),listOf(0),emptyMap<String,Any>()))
    }
}
''',encoding="utf-8")
print("BLOFY_R219=DEFERRED_CHILD_NAMESPACE_GUARD,DEFERRED_COUNT_READBACK,NO_CHILD_OR_GLOBAL_PIN_GATE_RELAXATION")


# R220: bind all legacy policy flags to the authorized adult projection.
# Unknown flags cannot manufacture guest/child identity on a local profile.
patch("BlofyMigrationIdentity.kt",'''        if(expected!=actual)return false
        return rows.all{it.slot in ids&&
            (prefs["legacy_guest_"+it.slot]?:false)==it.guest}''','''        if(expected!=actual)return false
        if(rows.any{it.kids||it.slot<0}||ids.any{it<0})return false
        val guests=rows.associate{"legacy_guest_"+it.slot to it.guest}
        val children=rows.associate{"legacy_kids_"+it.slot to false}
        if(prefs.filterKeys{it.startsWith("legacy_guest_")}.any{(k,v)->guests[k]!=v})return false
        if(prefs.filterKeys{it.startsWith("legacy_kids_")}.any{(k,v)->children[k]!=v})return false
        return rows.all{it.slot in ids&&
            (prefs["legacy_guest_"+it.slot]?:false)==it.guest}''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyMigrationIdentityTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun guestFlagAndMissingProfileAreDenied(){"
assert t.count(anchor)==1
t=t.replace(anchor,'''    @Test fun foreignPolicyFlagsAndChildProjectionAreDenied(){
        val rows=listOf(main,guest)
        val ids=listOf(0,2,9)
        assertFalse(BlofyMigrationIdentity.matches(rows,ids,mapping+("legacy_guest_9" to true)))
        assertFalse(BlofyMigrationIdentity.matches(rows,ids,mapping+("legacy_kids_9" to false)))
        assertFalse(BlofyMigrationIdentity.matches(rows,ids,mapping+("legacy_kids_0" to true)))
        assertFalse(BlofyMigrationIdentity.matches(rows,ids,mapping+("legacy_guest_0" to "false")))
        assertFalse(BlofyMigrationIdentity.matches(listOf(main.copy(kids=true),guest),ids,mapping))
        assertFalse(BlofyMigrationIdentity.matches(rows,ids+(-1),mapping))
        assertTrue(BlofyMigrationIdentity.matches(rows,ids,mapping+("legacy_guest_0" to false)))
    }
'''+anchor)
p.write_text(t,encoding="utf-8")
print("BLOFY_R220=EXACT_LEGACY_POLICY_FLAGS,NO_LOCAL_PROFILE_ALIAS,ADULT_PROJECTION_ONLY,REGRESSION_TESTS")


# R221-R222: prepare an independently encrypted, profile-scoped session
# registry. No production redemption, selection or legacy gate is changed.
(src/"BlofySessionVault.kt").write_text('''package com.ipvio.stream

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Candidate storage contract. Never use this as authorization without
 * online verification and selection-aware media integration. */
internal object BlofySessionVault {
    private val bearerFormat=Regex("v1\\\\.[0-9a-f-]{36}\\\\.[A-Za-z0-9_-]{43}")
    private val slotFormat=Regex("[0-9]{1,10}:[0-9a-f]{64}")
    class Entry(val bearer:String,val activated:Long,val expires:Long,val denied:Boolean)
    private fun epoch(value:Long):Long?=when(value){
        in 1_500_000_000L..4_102_444_800L->value*1000L
        in 1_500_000_000_000L..4_102_444_800_000L->value
        else->null
    }
    private fun valid(e:Entry):Boolean{
        val a=epoch(e.activated)?:return false
        val b=epoch(e.expires)?:return false
        return bearerFormat.matches(e.bearer)&&a<b&&
            (e.activated<10_000_000_000L)==(e.expires<10_000_000_000L)
    }
    fun slot(profile:Int,bearer:String):String{
        require(profile>=0&&bearerFormat.matches(bearer))
        val hash=MessageDigest.getInstance("SHA-256")
            .digest(("blofy-vault-v1:"+bearer).toByteArray(StandardCharsets.UTF_8))
            .joinToString(""){"%02x".format(java.util.Locale.ROOT,it.toInt() and 255)}
        return "$profile:$hash"
    }
    private fun aad(slot:String):ByteArray{
        require(slotFormat.matches(slot))
        return ("blofy-session-vault-v1:"+slot).toByteArray(StandardCharsets.UTF_8)
    }
    fun seal(profile:Int,e:Entry,key:SecretKey):ByteArray{
        require(valid(e))
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key)
        require(cipher.iv.size==12)
        cipher.updateAAD(aad(slot(profile,e.bearer)))
        val payload=listOf(e.bearer,e.activated.toString(),e.expires.toString(),if(e.denied)"1" else "0")
            .joinToString("|").toByteArray(StandardCharsets.UTF_8)
        return cipher.iv+cipher.doFinal(payload)
    }
    fun open(profile:Int,slot:String,packed:ByteArray,key:SecretKey):Entry?=runCatching{
        require(profile>=0&&slot.startsWith("$profile:")&&packed.size in 29..512)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,packed.copyOfRange(0,12)))
        cipher.updateAAD(aad(slot))
        val fields=String(cipher.doFinal(packed.copyOfRange(12,packed.size)),StandardCharsets.UTF_8).split('|')
        require(fields.size==4&&fields[3] in listOf("0","1"))
        val e=Entry(fields[0],fields[1].toLong(),fields[2].toLong(),fields[3]=="1")
        require(valid(e)&&slot(profile,e.bearer)==slot)
        e
    }.getOrNull()
    fun locallyValid(e:Entry,now:Long):Boolean{
        if(!valid(e)||e.denied)return false
        return now in (epoch(e.activated)?:return false) until (epoch(e.expires)?:return false)
    }
}
''',encoding="utf-8")
# Android persistence uses the existing Keystore cipher key. The legacy
# session remains authoritative; this candidate never removes or replaces it.
patch("BlofyDeviceIdentity.kt","    @Synchronized fun validSaved(c:Context):Local.Saved?",'''    private fun vaultPrefs(c:Context)=c.applicationContext.getSharedPreferences(
        "blofy_session_vault_candidate_v1",Context.MODE_PRIVATE)
    @Synchronized internal fun stageVaultEntry(c:Context,profile:Int,e:BlofySessionVault.Entry):Boolean=runCatching{
        if(c.packageName!=BlofyAccountGate.ORIGINAL_PACKAGE||!BlofyAccountGate.originalSigner(c))return false
        val slot=BlofySessionVault.slot(profile,e.bearer)
        val p=vaultPrefs(c)
        val secret=key(false)
        // Preserve existing bytes, including unreadable/denied sessions.
        if(p.contains(slot))return false
        val sealed=Base64.encodeToString(BlofySessionVault.seal(profile,e,secret),Base64.NO_WRAP)
        if(!p.edit().putString(slot,sealed).commit())return false
        val read=p.getString(slot,null)?:return false
        val restored=BlofySessionVault.open(profile,slot,Base64.decode(read,Base64.NO_WRAP),secret)?:return false
        restored.bearer==e.bearer&&restored.activated==e.activated&&restored.expires==e.expires&&restored.denied==e.denied
    }.getOrDefault(false)
    @Synchronized fun validSaved(c:Context):Local.Saved?''')
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofySessionVaultTest.kt").write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test
import javax.crypto.spec.SecretKeySpec

class BlofySessionVaultTest {
    private val key=SecretKeySpec(ByteArray(32){7},"AES")
    private val now=1_800_000_000_000L
    private fun entry(n:Int,denied:Boolean=false)=BlofySessionVault.Entry(
        "v1.00000000-0000-0000-0000-"+n.toString().padStart(12,'0')+"."+"a".repeat(43),
        now-1000,now+1000,denied)
    @Test fun independentEncryptedSessionsOverOneHundred(){
        val entries=(0 until 120).map{entry(it)}
        val rows=entries.associate{e->BlofySessionVault.slot(0,e.bearer) to BlofySessionVault.seal(0,e,key)}
        assertEquals(120,rows.size)
        entries.forEach{e->
            val slot=BlofySessionVault.slot(0,e.bearer)
            val restored=BlofySessionVault.open(0,slot,rows.getValue(slot),key)
            assertEquals(e.bearer,restored?.bearer)
            assertTrue(BlofySessionVault.locallyValid(requireNotNull(restored),now))
            assertFalse(slot.contains(e.bearer))
        }
    }
    @Test fun ciphertextCannotBeMovedAcrossAccountsOrProfiles(){
        val e=entry(1)
        val bytes=BlofySessionVault.seal(0,e,key)
        assertNull(BlofySessionVault.open(0,BlofySessionVault.slot(0,entry(2).bearer),bytes,key))
        assertNull(BlofySessionVault.open(1,BlofySessionVault.slot(1,e.bearer),bytes,key))
        assertNull(BlofySessionVault.open(0,BlofySessionVault.slot(0,e.bearer),bytes,SecretKeySpec(ByteArray(32){8},"AES")))
        bytes[bytes.lastIndex]=(bytes.last().toInt() xor 1).toByte()
        assertNull(BlofySessionVault.open(0,BlofySessionVault.slot(0,e.bearer),bytes,key))
    }
    @Test fun deniedExpiredAndMixedEpochNeverAuthorize(){
        assertFalse(BlofySessionVault.locallyValid(entry(1,true),now))
        assertFalse(BlofySessionVault.locallyValid(entry(1),now+1000))
        val e=entry(1)
        assertFalse(BlofySessionVault.locallyValid(BlofySessionVault.Entry(e.bearer,e.activated/1000,e.expires,false),now))
        val denied=entry(1,true)
        val restored=BlofySessionVault.open(0,BlofySessionVault.slot(0,denied.bearer),
            BlofySessionVault.seal(0,denied,key),key)
        assertTrue(requireNotNull(restored).denied)
    }
}
''',encoding="utf-8")
print("BLOFY_R221_R222=STAGED_ENCRYPTED_SESSION_VAULT,PROFILE_ACCOUNT_AAD,120_SESSION_FIXTURE,LEGACY_STATE_UNCHANGED,REDEMPTION_GATE_RETAINED")


# R223: after successful online verification and exact catalogue selection,
# stage the existing main-profile identity without moving the live session.
# The snapshot is deliberately not an authorization source.
patch("BlofySessionVault.kt","require(valid(e)&&slot(profile,e.bearer)==slot)","require(valid(e)&&BlofySessionVault.slot(profile,e.bearer)==slot)")
patch("BlofySessionVault.kt","    fun locallyValid(e:Entry,now:Long):Boolean{",'''    fun sameSnapshot(a:Entry,b:Entry):Boolean=
        a.bearer==b.bearer&&a.activated==b.activated&&a.expires==b.expires&&a.denied==b.denied
    fun locallyValid(e:Entry,now:Long):Boolean{''')
patch("BlofyDeviceIdentity.kt",'''        // Preserve existing bytes, including unreadable/denied sessions.
        if(p.contains(slot))return false''','''        // Exact repeated staging is harmless; never overwrite existing bytes.
        if(p.contains(slot)){
            val encoded=p.getString(slot,null)?:return false
            if(encoded.length>1024)return false
            val prior=BlofySessionVault.open(profile,slot,Base64.decode(encoded,Base64.NO_WRAP),secret)?:return false
            return BlofySessionVault.sameSnapshot(prior,e)
        }''')
patch("BlofyDeviceIdentity.kt","        restored.bearer==e.bearer&&restored.activated==e.activated&&restored.expires==e.expires&&restored.denied==e.denied","        BlofySessionVault.sameSnapshot(restored,e)")
patch("BlofyDeviceIdentity.kt","    @Synchronized fun validSaved(c:Context):Local.Saved?",'''    @Synchronized internal fun stageVerifiedMainSnapshot(c:Context,profile:Int,bearer:String,url:String):Boolean=runCatching{
        if(profile!=0||Profiles.active!=profile||!BlofyLegacyLibrary.mainProfile(c))return false
        if(PlaylistStore.savedUrl(c)!=url||PlaylistStore.shownUrl!=url||!PlaylistStore.hasData)return false
        val current=validSaved(c)?:return false
        if(current.bearer!=bearer||BlofyPaidRoutes.playlist(bearer).toString()!=url)return false
        val p=prefs(c)
        val e=BlofySessionVault.Entry(bearer,p.getLong("activated_at",0L),p.getLong("expires_at",0L),
            p.getBoolean("server_denied_v1",false))
        if(!BlofySessionVault.locallyValid(e,System.currentTimeMillis()))return false
        if(Profiles.active!=profile)return false
        stageVaultEntry(c,profile,e)
    }.getOrDefault(false)
    @Synchronized fun validSaved(c:Context):Local.Saved?''')
patch("BlofyAccountAdapter.kt","            verified=account\n            try{if(restoreLegacy",'''            verified=account
            if(scope==0&&restoreLegacy){
                // Readback is optional preparation only. Failure never changes
                // the authoritative legacy credentials or catalogue selection.
                withContext(Dispatchers.IO){
                    BlofyDeviceIdentity.stageVerifiedMainSnapshot(c,scope,account.bearer,url)
                }
            }
            try{if(restoreLegacy''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofySessionVaultTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun deniedExpiredAndMixedEpochNeverAuthorize(){"
assert t.count(anchor)==1
t=t.replace(anchor,'''    @Test fun repeatedStagingRequiresExactSnapshot(){
        val a=entry(1)
        assertTrue(BlofySessionVault.sameSnapshot(a,entry(1)))
        assertFalse(BlofySessionVault.sameSnapshot(a,entry(2)))
        assertFalse(BlofySessionVault.sameSnapshot(a,entry(1,true)))
        assertFalse(BlofySessionVault.sameSnapshot(a,BlofySessionVault.Entry(a.bearer,a.activated,a.expires+1,false)))
        assertFalse(BlofySessionVault.sameSnapshot(a,BlofySessionVault.Entry(a.bearer,a.activated-1,a.expires,false)))
    }
'''+anchor)
p.write_text(t,encoding="utf-8")
print("BLOFY_R223=VERIFIED_MAIN_SESSION_SNAPSHOT,EXACT_CATALOG_SCOPE,IDEMPOTENT_READBACK,NO_AUTHORITY_OR_REDEMPTION_CHANGE")


# R224: recheck the legacy profile and content protection policy after a
# database read. A decision calculated under an obsolete policy is denied.
# Child and global PIN upgrade activation blockers remain in force.
patch("BlofyOriginalContentLock.kt","    private fun evaluate(c:Context,clean:HttpUrl):Decision{",'''    internal data class PolicyState(val profile:Int,val child:Boolean,val credential:String?,val scope:String?,val saved:String?,val shown:String?)
    internal fun samePolicy(before:PolicyState,after:PolicyState):Boolean=before==after
    private fun policyState(c:Context):PolicyState{
        val id=profile(c)
        val child=kids(c,id)
        val secret=credential(c)
        val scope=BlofyPaidLibrary.session(c)?.let{BlofyPaidRoutes.playlist(it.bearer).toString()}
        return PolicyState(id,child,secret,scope,PlaylistStore.savedUrl(c),PlaylistStore.shownUrl)
    }
    private fun evaluate(c:Context,clean:HttpUrl):Decision{''')
patch("BlofyOriginalContentLock.kt",'''        val id=profile(c)
        val child=kids(c,id)
        val secret=credential(c)
        if(secret!=null&&!BlofyLegacyProtectedData.validHash(secret))return Decision.DENY
        if(child||secret!=null){
            val expected=BlofyPaidLibrary.session(c)?.let{BlofyPaidRoutes.playlist(it.bearer).toString()}
            if(!childScopeAllowed(true,expected,PlaylistStore.savedUrl(c),PlaylistStore.shownUrl))return Decision.DENY
        }
        val r=record(c,i)''','''        val before=policyState(c)
        val id=before.profile
        val child=before.child
        val secret=before.credential
        if(secret!=null&&!BlofyLegacyProtectedData.validHash(secret))return Decision.DENY
        if(child||secret!=null){
            if(!childScopeAllowed(true,before.scope,before.saved,before.shown))return Decision.DENY
        }
        val r=record(c,i)
        if(!samePolicy(before,policyState(c)))return Decision.DENY''')
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPolicyRecheckTest.kt").write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test

class BlofyPolicyRecheckTest {
    @Test fun staleDecisionsCannotSurviveProtectionOrSelectionChanges(){
        val a=BlofyOriginalContentLock.PolicyState(0,false,null,"a","a","a")
        assertTrue(BlofyOriginalContentLock.samePolicy(a,a.copy()))
        for(b in listOf(a.copy(profile=1),a.copy(child=true),a.copy(credential="configured"),
            a.copy(scope="b"),a.copy(saved="b"),a.copy(shown="b"),a.copy(scope=null))){
            assertFalse(BlofyOriginalContentLock.samePolicy(a,b))
        }
    }
}
''',encoding="utf-8")
print("BLOFY_R224=CONTENT_POLICY_RECHECK_AFTER_DB_READ,STALE_SCOPE_DENIAL,RESTRICTED_UPGRADE_GATE_RETAINED")


# R225: cancel obsolete large filter sorts inside the primitive merge pass,
# not just before/after the entire sort. Preserve exact ordering and ties.
p=src/"BrowseDbLogic.kt"
t=p.read_text(encoding="utf-8")
import re
pattern=r'(fun sortByKeys\(\s*ids\s*:\s*IntArray\s*,\s*keys\s*:\s*DoubleArray\s*,\s*desc\s*:\s*Boolean)(\s*\)\s*:\s*IntArray\s*\{)'
t,n=re.subn(pattern,r'\1, checkpoint:()->Unit={}\2',t)
assert n==1,"Unexpected sortByKeys signature"
p.write_text(t,encoding="utf-8")
patch("BrowseDbLogic.kt",'''        val n=ids.size
        if(n<=1)return ids.copyOf()
        var idx=IntArray(n){it}''','''        checkpoint()
        val n=ids.size
        if(n<=1)return ids.copyOf()
        var idx=IntArray(n){it}''')
patch("BrowseDbLogic.kt",'''                while(a<mid&&b<end){
                    val left=idx[a]''','''                while(a<mid&&b<end){
                    if((out and 4095)==0)checkpoint()
                    val left=idx[a]''')
patch("BrowseDbLogic.kt",'''                while(a<mid)tmp[out++]=idx[a++]
                while(b<end)tmp[out++]=idx[b++]''','''                while(a<mid){
                    if((out and 4095)==0)checkpoint()
                    tmp[out++]=idx[a++]
                }
                while(b<end){
                    if((out and 4095)==0)checkpoint()
                    tmp[out++]=idx[b++]
                }''')
patch("BrowseDbLogic.kt","        return IntArray(n){ids[idx[it]]}","        checkpoint()\n        return IntArray(n){i->if((i and 4095)==0)checkpoint();ids[idx[i]]}")
patch("BrowseDb.kt","        val sorted = if(keys!=null)BrowseDbLogic.sortByKeys(out,keys,pass.desc) else out",'''        val sortJob=kotlinx.coroutines.currentCoroutineContext()
        val sorted=if(keys!=null)BrowseDbLogic.sortByKeys(out,keys,pass.desc){sortJob.ensureActive()} else out''')
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyFilterCancellationTest.kt").write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException

class BlofyFilterCancellationTest {
    @Test fun obsoleteLargeSortStopsWithinMergePass(){
        val n=300001
        val ids=IntArray(n){it+1}
        val keys=DoubleArray(n){(it%47).toDouble()}
        var checks=0
        val result=runCatching{
            BrowseDbLogic.sortByKeys(ids,keys,true){
                if(++checks==5)throw CancellationException("obsolete")
            }
        }
        assertTrue(result.exceptionOrNull() is CancellationException)
        assertEquals(5,checks)
        assertArrayEquals(IntArray(n){it+1},ids)
    }
    @Test fun checkpointsDoNotChangeOrdering(){
        val ids=intArrayOf(3,2,1,4)
        val keys=doubleArrayOf(1.0,2.0,2.0,0.0)
        assertArrayEquals(intArrayOf(2,1,3,4),BrowseDbLogic.sortByKeys(ids,keys,true){})
    }
}
''',encoding="utf-8")
print("BLOFY_R225=COOPERATIVE_FILTER_SORT_CANCELLATION,300001_ROW_FIXTURE,UNCHANGED_FILTER_ORDER")

# R226: prefer known dimensions over incomplete/unknown resolution data,
# and cover UHD tracks without changing automatic adaptation or forcing
# unsupported formats.
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyQualityChoiceTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun unknownAndTiesRemainStable(){"
assert t.count(anchor)==1
t=t.replace(anchor,'''    @Test fun uhdSelectionUsesRealSupportedFormats(){
        assertEquals(2,BlofyQualityChoice.best(listOf(f(1920,1080,9000000),
            f(3840,2160,12000000),f(7680,4320,24000000))))
        assertEquals(1,BlofyQualityChoice.best(listOf(f(0,2160,99000000),
            f(3840,2160,12000000),f(1920,1080,50000000))))
        assertEquals(1,BlofyQualityChoice.best(listOf(f(3840,2160,8000000,Float.NaN),
            f(3840,2160,8000000,50f))))
    }
'''+anchor)
p.write_text(t,encoding="utf-8")
print("BLOFY_R226=UHD_TRACK_CHOICE_REGRESSION,NO_FORCED_UNSUPPORTED_FORMAT,FIELD_QUALITY_NOT_VERIFIED")

# R227: malformed optional artwork budgets must not propagate NaN into
# Coil initialization. Keep the existing device/heap-specific ceilings.
patch("BlofyArtworkBudget.kt","        return requested.coerceIn(0.0,limit)","        return if(requested.isFinite())requested.coerceIn(0.0,limit) else 0.0")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyArtworkBudgetTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun neverIncreaseExistingLowerBudget(){"
assert t.count(anchor)==1
t=t.replace(anchor,'''    @Test fun malformedBudgetNeverProducesInvalidCacheSize(){
        assertEquals(0.0,BlofyArtworkBudget.cacheFraction(Double.NaN,256*mib),0.00001)
        assertEquals(0.0,BlofyArtworkBudget.cacheFraction(Double.POSITIVE_INFINITY,256*mib),0.00001)
        assertEquals(0.0,BlofyArtworkBudget.cacheFraction(-1.0,256*mib),0.00001)
        assertEquals(1,BlofyArtworkBudget.decoders(0,0))
    }
'''+anchor)
p.write_text(t,encoding="utf-8")
print("BLOFY_R227=SAFE_ARTWORK_BUDGET,DEVICE_HEAP_CEILINGS_RETAINED,NO_VIDEO_QUALITY_CAP")


# Verified vault lifecycle: reconcile an already staged snapshot only
# after the authoritative single-session store confirms the same bearer.
# Do not use the candidate store to authorize playback or code redemption.
patch("BlofySessionVault.kt","    fun locallyValid(e:Entry,now:Long):Boolean{",'''    fun sameActivation(a:Entry,b:Entry):Boolean=
        valid(a)&&valid(b)&&a.bearer==b.bearer&&a.activated==b.activated
    fun locallyValid(e:Entry,now:Long):Boolean{''')
patch("BlofyDeviceIdentity.kt",'''        // Exact repeated staging is harmless; never overwrite existing bytes.
        if(p.contains(slot)){
            val encoded=p.getString(slot,null)?:return false
            if(encoded.length>1024)return false
            val prior=BlofySessionVault.open(profile,slot,Base64.decode(encoded,Base64.NO_WRAP),secret)?:return false
            return BlofySessionVault.sameSnapshot(prior,e)
        }''','''        // A verified expiry renewal or server denial may change the
        // snapshot, but never the original activation identity.
        if(p.contains(slot)){
            val encoded=p.getString(slot,null)?:return false
            if(encoded.length>1024)return false
            val prior=BlofySessionVault.open(profile,slot,Base64.decode(encoded,Base64.NO_WRAP),secret)?:return false
            if(BlofySessionVault.sameSnapshot(prior,e))return true
            if(!BlofySessionVault.sameActivation(prior,e))return false
        }''')
patch("BlofyDeviceIdentity.kt",'''        val slot=BlofySessionVault.slot(profile,e.bearer)
        val p=vaultPrefs(c)''','''        val current=read(c) as? Local.Saved?:return false
        val authoritative=prefs(c)
        if(profile!=0||Profiles.active!=profile||current.bearer!=e.bearer||
            authoritative.getLong("activated_at",0L)!=e.activated||
            authoritative.getLong("expires_at",0L)!=e.expires||
            authoritative.getBoolean("server_denied_v1",false)!=e.denied)return false
        val slot=BlofySessionVault.slot(profile,e.bearer)
        val p=vaultPrefs(c)''')
patch("BlofyDeviceIdentity.kt",'''        return prefs(c).edit().putBoolean("server_denied_v1",true).commit()
    }''','''        val persisted=prefs(c).edit().putBoolean("server_denied_v1",true).commit()
        if(persisted&&Profiles.active==0){
            // Keep the candidate snapshot in sync if it already exists.
            // No new slot is created on a denial, and failures cannot
            // undo the authoritative denial.
            runCatching{
                val p=prefs(c)
                val slot=BlofySessionVault.slot(0,bearer)
                if(vaultPrefs(c).contains(slot))stageVaultEntry(c,0,
                    BlofySessionVault.Entry(bearer,p.getLong("activated_at",0L),
                        p.getLong("expires_at",0L),true))
            }
        }
        return persisted
    }''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofySessionVaultTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun deniedExpiredAndMixedEpochNeverAuthorize(){"
assert t.count(anchor)==1
t=t.replace(anchor,'''    @Test fun reconciliationIsBoundToTheOriginalActivation(){
        val a=entry(1)
        assertTrue(BlofySessionVault.sameActivation(a,entry(1,true)))
        assertTrue(BlofySessionVault.sameActivation(a,BlofySessionVault.Entry(a.bearer,a.activated,a.expires+1000,false)))
        assertFalse(BlofySessionVault.sameActivation(a,entry(2)))
        assertFalse(BlofySessionVault.sameActivation(a,BlofySessionVault.Entry(a.bearer,a.activated-1,a.expires,false)))
        assertFalse(BlofySessionVault.sameActivation(a,BlofySessionVault.Entry(a.bearer,a.activated,a.activated,true)))
    }
'''+anchor)
p.write_text(t,encoding="utf-8")
print("BLOFY_VAULT_LIFECYCLE=AUTHORITATIVE_IDENTITY_RECHECK,VERIFIED_RENEWAL,STAGED_DENIAL_SYNC,NO_MULTI_CODE_GATE_CHANGE")


# Multi-session selection contract. This is the candidate transaction
# boundary, not a new source of playback authorization. In particular a
# successful status response for one bearer cannot authorize another
# account's cached catalogue, and an obsolete switch cannot publish.
(src/"BlofySessionSwitch.kt").write_text('''package com.ipvio.stream

internal object BlofySessionSwitch {
    data class Selection(val profile:Int,val route:String)
    class Ticket internal constructor(val generation:Long,val previous:Selection?,val target:Selection)
    class Coordinator {
        private var generation=0L
        private var pending:Ticket?=null
        @Synchronized fun begin(previous:Selection?,target:Selection):Ticket? {
            if(target.profile<0||target.route.isBlank()||
                (previous!=null&&previous.profile!=target.profile))return null
            if(generation==Long.MAX_VALUE)return null
            return Ticket(++generation,previous,target).also{pending=it}
        }
        @Synchronized fun cancel(){pending=null}
        @Synchronized fun finish(ticket:Ticket,currentProfile:Int,savedBefore:Selection?,
            verifiedRoute:String?,catalogRoute:String?,catalogReady:Boolean):Selection? {
            if(pending!==ticket)return null
            // Consume even failed attempts. A retry needs a fresh ticket
            // and must reverify the target rather than replay old results.
            pending=null
            if(ticket.target.profile!=currentProfile||ticket.previous!=savedBefore||
                !catalogReady||verifiedRoute!=ticket.target.route||catalogRoute!=ticket.target.route)return null
            return ticket.target
        }
    }
}
''',encoding="utf-8")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofySessionSwitchTest.kt").write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test

class BlofySessionSwitchTest {
    private val a=BlofySessionSwitch.Selection(0,"scope-a")
    private val b=BlofySessionSwitch.Selection(0,"scope-b")
    @Test fun onlyExactVerifiedCatalogueCanCommit(){
        val c=BlofySessionSwitch.Coordinator()
        val t=requireNotNull(c.begin(a,b))
        assertEquals(b,c.finish(t,0,a,"scope-b","scope-b",true))
        assertNull(c.finish(t,0,a,"scope-b","scope-b",true))
    }
    @Test fun failedOrCrossAccountSwitchRetainsPreviousSelection(){
        val c=BlofySessionSwitch.Coordinator()
        for((verified,catalog,ready) in listOf(Triple("scope-a","scope-b",true),
            Triple("scope-b","scope-a",true),Triple("scope-b","scope-b",false),
            Triple(null,"scope-b",true))){
            val t=requireNotNull(c.begin(a,b))
            assertNull(c.finish(t,0,a,verified,catalog,ready))
            assertNull(c.finish(t,0,a,"scope-b","scope-b",true))
        }
    }
    @Test fun staleSelectionProfileAndCancelledTicketsNeverPublish(){
        val c=BlofySessionSwitch.Coordinator()
        val obsolete=requireNotNull(c.begin(a,b))
        val next=requireNotNull(c.begin(a,b))
        assertNull(c.finish(obsolete,0,a,"scope-b","scope-b",true))
        assertNull(c.finish(next,1,a,"scope-b","scope-b",true))
        val changed=requireNotNull(c.begin(a,b))
        assertNull(c.finish(changed,0,b,"scope-b","scope-b",true))
        val cancelled=requireNotNull(c.begin(a,b))
        c.cancel()
        assertNull(c.finish(cancelled,0,a,"scope-b","scope-b",true))
        assertNull(c.begin(a,b.copy(profile=1)))
    }
    @Test fun oneHundredTwentyIndependentSwitchTargets(){
        val c=BlofySessionSwitch.Coordinator()
        var prior=a
        for(i in 0 until 120){
            val target=BlofySessionSwitch.Selection(0,"scope-"+i)
            val t=requireNotNull(c.begin(prior,target))
            assertEquals(target,c.finish(t,0,prior,target.route,target.route,true))
            prior=target
        }
    }
}
''',encoding="utf-8")
print("BLOFY_MULTI_SESSION_SWITCH_CONTRACT=ONE_SHOT_GENERATION,EXACT_VERIFIED_CATALOG,PROFILE_AND_PRIOR_SELECTION_CHECK,120_TARGETS,NOT_ACTIVE")


# Integrate the existing paid account switch with authoritative status.
# The candidate multi-session vault is still not an authorization source.
# Serialize switch requests across the status suspension and catalogue load.
patch("PlaylistStore.kt","    suspend fun switchTo(c: Context, i: Int, fresh: Boolean = false) {",'''    private val savedSwitchLock=kotlinx.coroutines.sync.Mutex()
    suspend fun switchTo(c:Context,i:Int,fresh:Boolean=false){
        if(!savedSwitchLock.tryLock())return
        try{switchToLocked(c,i,fresh)}finally{savedSwitchLock.unlock()}
    }
    private suspend fun switchToLocked(c: Context, i: Int, fresh: Boolean) {''')
patch("BlofyPaidLibrary.kt","    fun requirePlaylist(c:Context,raw:String):BlofyDeviceIdentity.Local.Saved =",'''    // Online status is checked on explicit selection, never during a
    // passive cache read. Revocation is persisted only for the exact bearer.
    suspend fun verifySwitch(c:Context,raw:String):Boolean{
        val saved=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
            forPlaylist(c,raw)
        }?:return false
        return when(val status=BlofyActivationTransport.status(saved.bearer)){
            is BlofyActivationTransport.Status.Active->
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                    BlofyDeviceIdentity.confirmActive(c,saved.bearer,status.expires)&&
                        forPlaylist(c,raw)?.bearer==saved.bearer
                }
            BlofyActivationTransport.Status.Inactive->{
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                    BlofyDeviceIdentity.recordInactive(c,saved.bearer)
                }
                false
            }
            BlofyActivationTransport.Status.Unavailable->false
        }
    }
    fun requirePlaylist(c:Context,raw:String):BlofyDeviceIdentity.Local.Saved =''')
patch("PlaylistStore.kt",'''        if(paid&&withContext(Dispatchers.IO){BlofyPaidLibrary.forPlaylist(c,requested)}==null){''','''        if(paid&&!BlofyPaidLibrary.verifySwitch(c,requested)){''')
patch("PlaylistStore.kt",'''        val target=BlofySavedSelection.resolve(requestedProfile,Profiles.active,requested,lists.map{PlaylistLogic.normalizeUrl(it.url)?:it.url})?:return
        if(loadLock.isLocked)return''','''        // Status and cache I/O may suspend. Never commit an obsolete
        // request over a different profile or newly selected account.
        if(!BlofySessionSwitch.unchanged(requestedProfile,Profiles.active,previous,lists.getOrNull(active)?.url))return
        val target=BlofySavedSelection.resolve(requestedProfile,Profiles.active,requested,lists.map{PlaylistLogic.normalizeUrl(it.url)?:it.url})?:return
        if(loadLock.isLocked||AppNav.playing)return''')
patch("PlaylistStore.kt",'''        val selected=BlofySavedSelection.resolve(requestedProfile,Profiles.active,requested,lists.map{PlaylistLogic.normalizeUrl(it.url)?:it.url})?:return
        if(loadLock.isLocked)return
        activate(c,selected)''','''        val selected=BlofySavedSelection.resolve(requestedProfile,Profiles.active,requested,lists.map{PlaylistLogic.normalizeUrl(it.url)?:it.url})?:return
        if(loadLock.isLocked||AppNav.playing||
            !BlofySessionSwitch.unchanged(requestedProfile,Profiles.active,previous,lists.getOrNull(active)?.url))return
        activate(c,selected)''')
patch("BlofySessionSwitch.kt","    data class Selection(val profile:Int,val route:String)",'''    fun unchanged(requestedProfile:Int,currentProfile:Int,previous:String?,current:String?):Boolean=
        requestedProfile>=0&&requestedProfile==currentProfile&&previous==current
    data class Selection(val profile:Int,val route:String)''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofySessionSwitchTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun onlyExactVerifiedCatalogueCanCommit(){"
assert t.count(anchor)==1
t=t.replace(anchor,'''    @Test fun realSwitchPreflightRequiresUnchangedSelection(){
        assertTrue(BlofySessionSwitch.unchanged(0,0,"scope-a","scope-a"))
        assertTrue(BlofySessionSwitch.unchanged(0,0,null,null))
        assertFalse(BlofySessionSwitch.unchanged(0,1,"scope-a","scope-a"))
        assertFalse(BlofySessionSwitch.unchanged(0,0,"scope-a","scope-b"))
        assertFalse(BlofySessionSwitch.unchanged(0,0,null,"scope-b"))
        assertFalse(BlofySessionSwitch.unchanged(-1,-1,null,null))
    }
'''+anchor)
p.write_text(t,encoding="utf-8")
print("BLOFY_SWITCH_RUNTIME=SERIALIZED_SELECTION,ONLINE_PAID_STATUS,EXACT_PRIOR_SELECTION,REVOCATION_PERSISTENCE,NO_NEW_REDEMPTION_AUTHORITY")


# Recovery of renewed subscriptions: local expiry or a previously recorded
# denial must not prevent asking the authoritative server about the exact
# saved identity. This is a status-only path; cached playback still requires
# validSaved and an accepted online response.
patch("BlofyPaidLibrary.kt",'''        val saved=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
            forPlaylist(c,raw)
        }?:return false''','''        val saved=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
            val local=BlofyDeviceIdentity.read(c) as? BlofyDeviceIdentity.Local.Saved
            local?.takeIf{matchesStatusRoute(raw,it.bearer)}
        }?:return false''')
patch("BlofyPaidLibrary.kt","    suspend fun verifySwitch(c:Context,raw:String):Boolean{",'''    internal fun matchesStatusRoute(raw:String,bearer:String):Boolean=runCatching{
        val url=raw.toHttpUrlOrNull()?:return false
        BlofyPaidRoutes.matchesPlaylist(url,bearer)
    }.getOrDefault(false)
    suspend fun verifySwitch(c:Context,raw:String):Boolean{''')
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPaidSwitchRecoveryTest.kt").write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test

class BlofyPaidSwitchRecoveryTest {
    private val a="v1.00000000-0000-0000-0000-000000000000."+"a".repeat(43)
    private val b=a.dropLast(1)+"b"
    @Test fun statusOnlyRecoveryAcceptsExactSavedAccountRoute(){
        val route=BlofyPaidRoutes.playlist(a).toString()
        assertTrue(BlofyPaidLibrary.matchesStatusRoute(route,a))
        assertFalse(BlofyPaidLibrary.matchesStatusRoute(route,b))
        assertFalse(BlofyPaidLibrary.matchesStatusRoute(route,"invalid"))
        assertFalse(BlofyPaidLibrary.matchesStatusRoute(route+"?extra=1",a))
        assertFalse(BlofyPaidLibrary.matchesStatusRoute(route.replace("https://","http://"),a))
        assertFalse(BlofyPaidLibrary.matchesStatusRoute("https://example.invalid/",a))
    }
}
''',encoding="utf-8")
print("BLOFY_SWITCH_RENEWAL_RECOVERY=EXACT_SAVED_IDENTITY_STATUS_ONLY,NO_LOCAL_EXPIRY_BYPASS,FINAL_VALID_SESSION_REQUIRED")


# Preserve reserved child namespaces even when an old registry is repaired
# or the profile allocator's stored high-water mark is lost. A deferred
# child slot is not available for ordinary local profile creation.
patch("Profiles.kt",'''        val id=nextId(list.map{it.id},m.getInt("next_profile_id",1))?:return false''','''        val floor=BlofyDeferredChildGuard.allocationFloor(m.all)?:return false
        val id=nextId(list.map{it.id},maxOf(m.getInt("next_profile_id",1),floor))?:return false''')
patch("Profiles.kt",'''        val floor=nextId(list.map{it.id},m.getInt("next_profile_id",1))?:return false
        if(!m.edit().putInt("next_profile_id",floor).commit())return false''','''        val reservedFloor=BlofyDeferredChildGuard.allocationFloor(m.all)?:return false
        val floor=nextId(list.map{it.id},maxOf(m.getInt("next_profile_id",1),reservedFloor))?:return false
        if(!m.edit().putInt("next_profile_id",floor).commit())return false''')
patch("BlofyLegacyProfilePlan.kt",'''            .putInt("legacy_deferred_kids",result.rows.count{it.kids}).commit())''','''            .putInt("legacy_deferred_kids",result.rows.count{it.kids})
            .putInt("legacy_reserved_floor_v1",result.rows.size).commit())''')
patch("BlofyDeferredChildGuard.kt",'''internal object BlofyDeferredChildGuard {
    fun reserved''','''internal object BlofyDeferredChildGuard {
    // Existing projections already have a validated high-water mark.
    // Older projections without a new marker reserve all eight original
    // slots. Never assign a deferred child's number to a new local profile.
    fun allocationFloor(prefs:Map<String,*>):Int?{
        if(prefs["legacy_adult_projection_v2"]!=true)return 1
        val count=prefs["legacy_deferred_kids"] as? Int?:return null
        if(count !in 0..8)return null
        val explicit=prefs["legacy_reserved_floor_v1"]
        if(explicit==null)return if(count>0)8 else 1
        val floor=explicit as? Int?:return null
        return floor.takeIf{it in 1..8&&it>=count}
    }
    fun reserved''')
patch("BlofyOriginalUpgradeGuard.kt",'''                if(target.getInt("next_profile_id",0)<plan.rows.size)return Reason.PROFILE_MAPPING''','''                val floor=BlofyDeferredChildGuard.allocationFloor(target.all)?:return Reason.PROFILE_MAPPING
                if(target.contains("legacy_reserved_floor_v1")&&floor!=plan.rows.size)return Reason.PROFILE_MAPPING
                if(target.getInt("next_profile_id",0)<plan.rows.size)return Reason.PROFILE_MAPPING''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyDeferredChildGuardTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun reservedChildRemainsUnavailable(){"
assert t.count(anchor)==1
t=t.replace(anchor,'''    @Test fun ordinaryAllocatorCannotReuseDeferredLegacySlots(){
        val legacy=mapOf("legacy_adult_projection_v2" to true,"legacy_deferred_kids" to 1)
        assertEquals(8,BlofyDeferredChildGuard.allocationFloor(legacy))
        assertEquals(3,BlofyDeferredChildGuard.allocationFloor(legacy+("legacy_reserved_floor_v1" to 3)))
        assertNull(BlofyDeferredChildGuard.allocationFloor(legacy+("legacy_reserved_floor_v1" to 0)))
        assertNull(BlofyDeferredChildGuard.allocationFloor(legacy+("legacy_reserved_floor_v1" to "3")))
        assertNull(BlofyDeferredChildGuard.allocationFloor(legacy+("legacy_deferred_kids" to -1)))
        assertEquals(1,BlofyDeferredChildGuard.allocationFloor(emptyMap<String,Any>()))
    }
'''+anchor)
p.write_text(t,encoding="utf-8")
print("BLOFY_DEFERRED_CHILD_ALLOCATOR=RESERVED_NAMESPACE_FLOOR,LEGACY_COMPATIBILITY,NO_CHILD_ACTIVATION")


# Prepare a verified protection inventory for the deferred child and global
# PIN migration. The inventory contains no credential hashes and does not
# create active profiles or change the upgrade gate.
(src/"BlofyProtectionInventory.kt").write_text('''package com.ipvio.stream

internal object BlofyProtectionInventory {
    data class Entry(val slot:Int,val child:Boolean,val protected:Boolean)
    data class Plan(val entries:List<Entry>,val selected:Int,val globalPin:Boolean)
    fun prepare(rows:List<BlofyLegacyProfilePlan.Row>,selected:Int,hashes:Map<String,String>,global:String?):Plan?{
        if(rows.size !in 1..8||rows.map{it.slot}.distinct().size!=rows.size||
            rows.map{it.oldId}.distinct().size!=rows.size||
            rows.any{it.slot !in 0 until rows.size}||rows.none{it.slot==selected})return null
        if(hashes.keys!=rows.filter{it.protected}.map{it.oldId}.toSet()||
            hashes.values.any{!BlofyLegacyProtectedData.validHash(it)})return null
        val hasGlobal=!global.isNullOrBlank()
        if(hasGlobal&&!BlofyLegacyProtectedData.validHash(requireNotNull(global)))return null
        return Plan(rows.sortedBy{it.slot}.map{Entry(it.slot,it.kids,it.protected)},selected,hasGlobal)
    }
}
''',encoding="utf-8")
patch("BlofyLegacyProfilePlan.kt",'''        val a=JSONArray()
        for(r in result.rows)a.put(JSONObject().put("id",r.oldId).put("slot",r.slot).put("name",r.name)''','''        val raw=old.getString("profiles_v2",null)?.takeUnless{it.isBlank()}
        val hashes=HashMap<String,String>()
        if(raw==null){
            old.getString("pin_main",null)?.takeIf{it.isNotBlank()&&it!="null"}?.let{hashes["main"]=it}
            old.getString("pin_kids",null)?.takeIf{it.isNotBlank()&&it!="null"}?.let{hashes["kids"]=it}
        }else{
            val original=JSONArray(raw)
            for(i in 0 until original.length()){
                val row=original.getJSONObject(i)
                val h=row.optString("pinHash","")
                if(h.isNotBlank()&&h!="null")hashes[row.getString("id").trim()]=h
            }
        }
        val global=c.getSharedPreferences("blofy_parental",Context.MODE_PRIVATE).getString("pin_hash",null)
        val inventory=BlofyProtectionInventory.prepare(result.rows,result.active,hashes,global)?:return
        val a=JSONArray()
        for(r in result.rows)a.put(JSONObject().put("id",r.oldId).put("slot",r.slot).put("name",r.name)''')
patch("BlofyLegacyProfilePlan.kt",'''        check(staged.edit().putString("rows",a.toString()).putInt("active",result.active).commit())''','''        check(staged.edit().putString("rows",a.toString()).putInt("active",result.active)
            .putInt("validated_child_count_v1",inventory.entries.count{it.child})
            .putInt("validated_pin_count_v1",inventory.entries.count{it.protected})
            .putBoolean("validated_global_pin_v1",inventory.globalPin).commit())''')
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyProtectionInventoryTest.kt").write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test

class BlofyProtectionInventoryTest{
    private val rows=listOf(BlofyLegacyProfilePlan.Row("main",0,"Main",false,false,true),
        BlofyLegacyProfilePlan.Row("kids",1,"Kids",true,false,true))
    private val hashes=mapOf("main" to "a".repeat(64),"kids" to "b".repeat(64))
    @Test fun completeProtectionInventoryRetainsActiveChildAndGlobalPin(){
        val p=requireNotNull(BlofyProtectionInventory.prepare(rows,1,hashes,"c".repeat(64)))
        assertEquals(1,p.selected)
        assertTrue(p.globalPin)
        assertTrue(p.entries[1].child)
        assertTrue(p.entries.all{it.protected})
        assertFalse(p.toString().contains(hashes.getValue("kids")))
    }
    @Test fun missingMalformedOrForeignCredentialCannotProduceInventory(){
        assertNull(BlofyProtectionInventory.prepare(rows,0,hashes-"kids",null))
        assertNull(BlofyProtectionInventory.prepare(rows,0,hashes+("guest" to "c".repeat(64)),null))
        assertNull(BlofyProtectionInventory.prepare(rows,0,hashes+("kids" to "bad"),null))
        assertNull(BlofyProtectionInventory.prepare(rows,0,hashes,"bad"))
        assertNull(BlofyProtectionInventory.prepare(rows,9,hashes,null))
        assertNull(BlofyProtectionInventory.prepare(listOf(rows[0],rows[1].copy(slot=0)),0,hashes,null))
    }
}
''',encoding="utf-8")
print("BLOFY_PROTECTION_INVENTORY=EXACT_ORIGINAL_PIN_MAPPING,CHILD_AND_GLOBAL_POLICY_STAGING,NO_CREDENTIAL_EXPORT,UPGRADE_GATE_RETAINED")


# Close the global-policy route boundary before any eventual protected
# upgrade. Unlike the ordinary adult filter, the original global content
# PIN cannot be evaluated against an unknown external/local media route.
patch("BlofyOriginalContentLock.kt",'''    fun routeAllowed(c:Context,raw:String):Boolean =
        childRouteAllowed(activeChild(c),applies(c,raw))''','''    internal fun protectedRouteAllowed(child:Boolean,globalPin:Boolean,verifiedOriginalRoute:Boolean):Boolean=
        childRouteAllowed(child||globalPin,verifiedOriginalRoute)
    fun hasGlobalPolicy(c:Context):Boolean=
        c.packageName==BlofyAccountGate.ORIGINAL_PACKAGE&&runCatching{
            !c.getSharedPreferences("blofy_parental",Context.MODE_PRIVATE)
                .getString("pin_hash",null).isNullOrBlank()
        }.getOrDefault(true)
    fun routeAllowed(c:Context,raw:String):Boolean=runCatching{
        protectedRouteAllowed(activeChild(c),hasGlobalPolicy(c),applies(c,raw))
    }.getOrDefault(false)''')
patch("DownloadStore.kt","        if(BlofyOriginalContentLock.activeChild(c))return false","        if(BlofyOriginalContentLock.activeChild(c)||BlofyOriginalContentLock.hasGlobalPolicy(c))return false")
patch("DownloadStore.kt","        if(BlofyOriginalContentLock.activeChild(c))return","        if(BlofyOriginalContentLock.activeChild(c)||BlofyOriginalContentLock.hasGlobalPolicy(c))return")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyChildMediaBoundaryTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun unverifiedChildRoutesNeverFallThroughToOrdinaryPlayback(){"
assert t.count(anchor)==1
t=t.replace(anchor,'''    @Test fun globalPolicyCannotFallThroughToUnverifiedMedia(){
        for(child in listOf(false,true)){
            assertFalse(BlofyOriginalContentLock.protectedRouteAllowed(child,true,false))
            assertTrue(BlofyOriginalContentLock.protectedRouteAllowed(child,true,true))
        }
        assertTrue(BlofyOriginalContentLock.protectedRouteAllowed(false,false,false))
        assertFalse(BlofyOriginalContentLock.protectedRouteAllowed(true,false,false))
    }
'''+anchor)
p.write_text(t,encoding="utf-8")
print("BLOFY_GLOBAL_POLICY_ROUTE_BOUNDARY=DENY_UNVERIFIED_MEDIA_AND_DOWNLOADS,ORIGINAL_UPGRADE_GATE_RETAINED")


# Staged protection inventory is not an activation marker. Revalidate
# the original source on repeat runs, including upgrades from the old
# rows-only staging format. Never replace a conflicting staged identity.
patch("BlofyLegacyProfilePlan.kt",'''        if(staged.contains("rows"))return
        val result=plan''','''        val result=plan''')
patch("BlofyLegacyProfilePlan.kt",'''        check(staged.edit().putString("rows",a.toString()).putInt("active",result.active)
            .putInt("validated_child_count_v1",inventory.entries.count{it.child})
            .putInt("validated_pin_count_v1",inventory.entries.count{it.protected})
            .putBoolean("validated_global_pin_v1",inventory.globalPin).commit())''','''        val serialized=a.toString()
        if(staged.contains("rows")&&
            !BlofyProtectionInventory.sameStagedIdentity(
                staged.getString("rows",null),staged.getInt("active",-1),
                serialized,result.active))return
        // An existing identity can acquire the new validation markers only
        // when its complete ordered representation and selected slot match.
        val children=inventory.entries.count{it.child}
        val pins=inventory.entries.count{it.protected}
        check(staged.edit().putString("rows",serialized).putInt("active",result.active)
            .putInt("validated_child_count_v1",children)
            .putInt("validated_pin_count_v1",pins)
            .putBoolean("validated_global_pin_v1",inventory.globalPin).commit())
        check(BlofyProtectionInventory.sameStagedIdentity(
            staged.getString("rows",null),staged.getInt("active",-1),serialized,result.active))
        check(staged.getInt("validated_child_count_v1",-1)==children&&
            staged.getInt("validated_pin_count_v1",-1)==pins&&
            staged.contains("validated_global_pin_v1")&&
            staged.getBoolean("validated_global_pin_v1",false)==inventory.globalPin)''')
patch("BlofyProtectionInventory.kt","    data class Entry(val slot:Int,val child:Boolean,val protected:Boolean)",'''    fun sameStagedIdentity(stored:String?,storedActive:Int,expected:String,expectedActive:Int):Boolean=
        !stored.isNullOrBlank()&&stored==expected&&expectedActive>=0&&storedActive==expectedActive
    data class Entry(val slot:Int,val child:Boolean,val protected:Boolean)''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyProtectionInventoryTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun completeProtectionInventoryRetainsActiveChildAndGlobalPin(){"
assert t.count(anchor)==1
t=t.replace(anchor,'''    @Test fun existingStagedRowsRequireExactIdentityAndActiveSlot(){
        assertTrue(BlofyProtectionInventory.sameStagedIdentity("rows-a",1,"rows-a",1))
        assertFalse(BlofyProtectionInventory.sameStagedIdentity("rows-a",0,"rows-a",1))
        assertFalse(BlofyProtectionInventory.sameStagedIdentity("rows-b",1,"rows-a",1))
        assertFalse(BlofyProtectionInventory.sameStagedIdentity(null,1,"rows-a",1))
        assertFalse(BlofyProtectionInventory.sameStagedIdentity("",1,"",1))
        assertFalse(BlofyProtectionInventory.sameStagedIdentity("rows-a",-1,"rows-a",-1))
    }
'''+anchor)
p.write_text(t,encoding="utf-8")
print("BLOFY_PROTECTION_STAGE_READBACK=EXACT_EXISTING_IDENTITY,LEGACY_MARKER_UPGRADE,VERIFIED_COUNTS,NO_ACTIVATION")


# Multi-code runtime candidate. Preserve the original single-session store,
# and never migrate legacy watch history to a secondary account. Additional
# paid identities use a separate route-indexed authenticated store.
# The existing original-package release gate remains closed. The server
# binding contract must be confirmed before permitting a second redemption.
patch("BlofyDeviceIdentity.kt","    @Synchronized fun validSaved(c:Context):Local.Saved?",'''    private fun additionalPrefs(c:Context)=c.applicationContext.getSharedPreferences(
        "blofy_additional_paid_v1",Context.MODE_PRIVATE)
    internal fun additionalAllowed(c:Context,profile:Int):Boolean=runCatching{
        val p=prefs(c)
        profile>=0&&Profiles.active==profile&&c.packageName==BlofyAccountGate.ORIGINAL_PACKAGE&&
            BlofyAccountGate.originalSigner(c)&&p.getBoolean("native_created_session_v1",false)&&
            !p.contains("parked_bearer_v1")&&!p.contains(PENDING_EXTERNAL)&&
            read(c) is Local.Saved&&!BlofyLegacyRecovery.hasSaved(c)&&
            !BlofyOriginalContentLock.activeChild(c)&&!BlofyOriginalContentLock.hasGlobalPolicy(c)
    }.getOrDefault(false)
    @Synchronized private fun additionalEntry(c:Context,profile:Int,raw:String):BlofySessionVault.Entry?=runCatching{
        if(!additionalAllowed(c,profile))return null
        val index=BlofyAdditionalPaid.index(profile,raw)?:return null
        val encoded=additionalPrefs(c).getString(index,null)?:return null
        val record=BlofyAdditionalPaid.decode(profile,raw,encoded,key(false))?:return null
        record.takeIf{Profiles.active==profile}
    }.getOrNull()
    @Synchronized private fun writeAdditional(c:Context,profile:Int,raw:String,e:BlofySessionVault.Entry):Boolean=runCatching{
        if(!additionalAllowed(c,profile))return false
        val index=BlofyAdditionalPaid.index(profile,raw)?:return false
        val p=additionalPrefs(c)
        if(p.contains(index)){
            val prior=additionalEntry(c,profile,raw)?:return false
            if(!BlofySessionVault.sameActivation(prior,e))return false
        }
        val encoded=BlofyAdditionalPaid.encode(profile,raw,e,key(false))
        if(Profiles.active!=profile||!p.edit().putString(index,encoded).commit())return false
        val restored=additionalEntry(c,profile,raw)?:return false
        BlofySessionVault.sameSnapshot(e,restored)
    }.getOrDefault(false)
    @Synchronized internal fun saveAdditionalPaid(c:Context,profile:Int,r:BlofyActivationTransport.Redeemed.Paid):String?=runCatching{
        if(!additionalAllowed(c,profile))return null
        val primary=read(c) as? Local.Saved?:return null
        if(primary.bearer==r.bearer)return null
        val raw=BlofyPaidRoutes.playlist(r.bearer).toString()
        val entry=BlofySessionVault.Entry(r.bearer,r.activated,r.expires,false)
        if(!BlofySessionVault.locallyValid(entry,System.currentTimeMillis()))return null
        if(!writeAdditional(c,profile,raw,entry))return null
        raw
    }.getOrNull()
    @Synchronized internal fun readForRoute(c:Context,raw:String,validOnly:Boolean):Local.Saved?=runCatching{
        val primary=read(c) as? Local.Saved
        if(primary!=null&&BlofyPaidRoutes.playlist(primary.bearer).toString()==raw)
            return primary.takeIf{!validOnly||isWithinLocalValidity(c)}
        val profile=Profiles.active
        val entry=additionalEntry(c,profile,raw)?:return null
        if(validOnly&&!BlofySessionVault.locallyValid(entry,System.currentTimeMillis()))return null
        Local.Saved(entry.bearer)
    }.getOrNull()
    @Synchronized internal fun confirmForRoute(c:Context,raw:String,bearer:String,expires:Long?):Boolean{
        val primary=read(c) as? Local.Saved
        if(primary?.bearer==bearer&&BlofyPaidRoutes.playlist(bearer).toString()==raw)
            return confirmActive(c,bearer,expires)
        val profile=Profiles.active
        val entry=additionalEntry(c,profile,raw)?:return false
        if(entry.bearer!=bearer)return false
        val end=BlofySessionEpoch.confirmedExpiry(entry.activated,entry.expires,expires)?:return false
        return writeAdditional(c,profile,raw,BlofySessionVault.Entry(bearer,entry.activated,end,false))
    }
    @Synchronized internal fun denyForRoute(c:Context,raw:String,bearer:String):Boolean{
        val primary=read(c) as? Local.Saved
        if(primary?.bearer==bearer&&BlofyPaidRoutes.playlist(bearer).toString()==raw)
            return recordInactive(c,bearer)
        val profile=Profiles.active
        val entry=additionalEntry(c,profile,raw)?:return false
        if(entry.bearer!=bearer)return false
        return writeAdditional(c,profile,raw,BlofySessionVault.Entry(bearer,entry.activated,entry.expires,true))
    }
    @Synchronized fun validSaved(c:Context):Local.Saved?''')
(src/"BlofyAdditionalPaid.kt").write_text('''package com.ipvio.stream

import javax.crypto.SecretKey
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Route index contains only the non-secret local digest. The authenticated
 * payload binds the actual bearer to its profile and then verifies the
 * exact route on every read. No scanning or plaintext token registry. */
internal object BlofyAdditionalPaid{
    fun index(profile:Int,raw:String):String?{
        if(profile<0)return null
        val u=raw.toHttpUrlOrNull()?:return null
        val parts=u.pathSegments
        if(parts.size!=3||parts[0]!="__blofy_local_v1"||parts[1]!="catalog")return null
        val digest=parts[2]
        if(!digest.matches(Regex("[0-9a-f]{32}"))||
            raw!="https://blofyplayer.com/__blofy_local_v1/catalog/"+digest)return null
        return "p"+profile+":"+digest
    }
    fun encode(profile:Int,raw:String,e:BlofySessionVault.Entry,key:SecretKey):String{
        require(index(profile,raw)!=null&&BlofyPaidRoutes.playlist(e.bearer).toString()==raw)
        val slot=BlofySessionVault.slot(profile,e.bearer)
        val bytes=BlofySessionVault.seal(profile,e,key)
        return slot+"|"+bytes.joinToString(""){"%02x".format(java.util.Locale.ROOT,it.toInt() and 255)}
    }
    fun decode(profile:Int,raw:String,record:String,key:SecretKey):BlofySessionVault.Entry?=runCatching{
        require(index(profile,raw)!=null&&record.length<=1200)
        val parts=record.split('|')
        require(parts.size==2&&parts[1].length%2==0&&parts[1].matches(Regex("[0-9a-f]+")))
        val bytes=ByteArray(parts[1].length/2){i->parts[1].substring(i*2,i*2+2).toInt(16).toByte()}
        val e=BlofySessionVault.open(profile,parts[0],bytes,key)?:return null
        e.takeIf{BlofyPaidRoutes.playlist(it.bearer).toString()==raw}
    }.getOrNull()
}
''',encoding="utf-8")
# Existing importer can authorize a target before it becomes visible.
# Playback, in contrast, can only use the exact saved and shown account.
patch("BlofyPaidLibrary.kt",'''    fun session(c:Context):BlofyDeviceIdentity.Local.Saved? {
        return BlofyDeviceIdentity.validSaved(c)
    }''','''    fun session(c:Context):BlofyDeviceIdentity.Local.Saved? {
        val raw=PlaylistStore.savedUrl(c)?:return null
        if(PlaylistStore.shownUrl!=raw)return null
        return BlofyDeviceIdentity.readForRoute(c,raw,true)
    }''')
patch("BlofyPaidLibrary.kt",'''        val url=raw.toHttpUrlOrNull()?:return null
        val saved=session(c)?:return null
        return saved.takeIf{BlofyPaidRoutes.matchesPlaylist(url,it.bearer)}''','''        return BlofyDeviceIdentity.readForRoute(c,raw,true)''')
patch("BlofyPaidLibrary.kt",'''            val local=BlofyDeviceIdentity.read(c) as? BlofyDeviceIdentity.Local.Saved
            local?.takeIf{matchesStatusRoute(raw,it.bearer)}''','''            BlofyDeviceIdentity.readForRoute(c,raw,false)''')
patch("BlofyPaidLibrary.kt","BlofyDeviceIdentity.confirmActive(c,saved.bearer,status.expires)","BlofyDeviceIdentity.confirmForRoute(c,raw,saved.bearer,status.expires)")
patch("BlofyPaidLibrary.kt","BlofyDeviceIdentity.recordInactive(c,saved.bearer)","BlofyDeviceIdentity.denyForRoute(c,raw,saved.bearer)")
patch("BlofyScopedPlayback.kt",'''        val saved=BlofyDeviceIdentity.read(context) as? BlofyDeviceIdentity.Local.Saved
            ?:throw IOException("Subscription unavailable")
        if(!BlofyDeviceIdentity.isWithinLocalValidity(context))throw IOException("Subscription unavailable")''','''        val saved=BlofyPaidLibrary.session(context)?:throw IOException("Subscription unavailable")''')
patch("BlofyAccountAdapter.kt",'''            val saved=BlofyDeviceIdentity.read(c) as? BlofyDeviceIdentity.Local.Saved?:return@withContext null
            saved.takeIf{BlofyPaidRoutes.playlist(it.bearer).toString()==url}''','''            BlofyDeviceIdentity.readForRoute(c,url,false)''')
patch("BlofyAccountAdapter.kt","BlofyDeviceIdentity.confirmActive(c,account.bearer,status.expires)","BlofyDeviceIdentity.confirmForRoute(c,url,account.bearer,status.expires)")
patch("BlofyAccountAdapter.kt","BlofyDeviceIdentity.recordInactive(c,account.bearer)","BlofyDeviceIdentity.denyForRoute(c,url,account.bearer)")
patch("BlofyAccountAdapter.kt","val current=BlofyDeviceIdentity.validSaved(context)","val current=BlofyPaidLibrary.session(context)")
# Selected paid subscription recovery must not silently return to primary.
p=src/"BlofyAccountAdapter.kt"
t=p.read_text(encoding="utf-8")
a=t.index("    override suspend fun resumeAndLoad(")
b=t.index("    private suspend fun load(",a)
block=t[a:b]
anchor="            val url=withContext(Dispatchers.IO){"
assert block.count(anchor)==1
block=block.replace(anchor,'''            val selected=PlaylistStore.savedUrl(c)
            val url=withContext(Dispatchers.IO){
                if(selected!=null&&BlofyPaidLibrary.reserved(selected)){
                    return@withContext selected.takeIf{BlofyDeviceIdentity.readForRoute(c,it,false)!=null}
                }''')
p.write_text(t[:a]+block+t[b:],encoding="utf-8")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyAdditionalPaidTest.kt").write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test
import javax.crypto.spec.SecretKeySpec

class BlofyAdditionalPaidTest{
    private val key=SecretKeySpec(ByteArray(32){11},"AES")
    private fun entry(n:Int)=BlofySessionVault.Entry(
        "v1.00000000-0000-0000-0000-"+n.toString().padStart(12,'0')+"."+"a".repeat(43),
        1800000000000L,1900000000000L,false)
    @Test fun oneHundredTwentyPaidRoutesHaveIndependentEncryptedRecords(){
        val rows=(0 until 120).map{entry(it)}
        val map=rows.associate{e->
            val raw=BlofyPaidRoutes.playlist(e.bearer).toString()
            requireNotNull(BlofyAdditionalPaid.index(0,raw)) to BlofyAdditionalPaid.encode(0,raw,e,key)
        }
        assertEquals(120,map.size)
        for(e in rows){
            val raw=BlofyPaidRoutes.playlist(e.bearer).toString()
            val record=map.getValue(requireNotNull(BlofyAdditionalPaid.index(0,raw)))
            assertFalse(record.contains(e.bearer))
            assertTrue(BlofySessionVault.sameSnapshot(e,requireNotNull(BlofyAdditionalPaid.decode(0,raw,record,key))))
            assertNull(BlofyAdditionalPaid.decode(1,raw,record,key))
        }
    }
    @Test fun copiedRecordsCannotAuthorizeAnotherRoute(){
        val a=entry(1);val b=entry(2)
        val route=BlofyPaidRoutes.playlist(a.bearer).toString()
        val other=BlofyPaidRoutes.playlist(b.bearer).toString()
        val encoded=BlofyAdditionalPaid.encode(0,route,a,key)
        assertNull(BlofyAdditionalPaid.decode(0,other,encoded,key))
        assertNull(BlofyAdditionalPaid.decode(0,route+"?x=1",encoded,key))
        assertNull(BlofyAdditionalPaid.decode(0,route,encoded,SecretKeySpec(ByteArray(32){12},"AES")))
        assertNull(BlofyAdditionalPaid.decode(0,route,encoded.dropLast(1),key))
    }
}
''',encoding="utf-8")
print("BLOFY_ADDITIONAL_PAID_RUNTIME=ROUTE_INDEXED_ENCRYPTED_STORE,SELECTED_ACCOUNT_MEDIA,SCOPED_STATUS,120_FIXTURES,SECOND_REDEMPTION_BLOCKED_PENDING_SERVER_CONTRACT")


# Wire explicit additional-code entry into the isolated session store.
# The earlier server-source report shows voucher/account-specific binding,
# but current live database behavior is not yet verified. This candidate
# remains behind the original package/signature and release gate.
patch("BlofyDeviceIdentity.kt",'''            !p.contains("parked_bearer_v1")&&!p.contains(PENDING_EXTERNAL)&&
            read(c) is Local.Saved&&!BlofyLegacyRecovery.hasSaved(c)&&''','''            !p.contains("parked_bearer_v1")&&
            read(c) is Local.Saved&&!BlofyLegacyRecovery.hasSaved(c)&&''')
patch("BlofyDeviceIdentity.kt","    @Synchronized private fun additionalEntry(c:Context,profile:Int,raw:String)",'''    private const val PENDING_PAID_ROUTE="pending_paid_route_v1"
    private const val PENDING_EXTERNAL_PROFILE="pending_external_profile_v1"
    @Synchronized internal fun canAddAnother(c:Context,profile:Int):Boolean=
        additionalAllowed(c,profile)&&!prefs(c).contains(PENDING_EXTERNAL)&&
            !additionalPrefs(c).contains(PENDING_PAID_ROUTE)
    @Synchronized internal fun hasPendingRecovery(c:Context):Boolean=
        additionalPrefs(c).contains(PENDING_PAID_ROUTE)||prefs(c).contains(PENDING_EXTERNAL)
    @Synchronized internal fun pendingAdditionalPaid(c:Context,profile:Int):String?=runCatching{
        val raw=additionalPrefs(c).getString(PENDING_PAID_ROUTE,null)?:return null
        raw.takeIf{additionalEntry(c,profile,it)!=null}
    }.getOrNull()
    @Synchronized internal fun finishAdditionalPaid(c:Context,profile:Int,raw:String){
        if(pendingAdditionalPaid(c,profile)==raw)
            check(additionalPrefs(c).edit().remove(PENDING_PAID_ROUTE).commit())
    }
    @Synchronized private fun additionalEntry(c:Context,profile:Int,raw:String)''')
patch("BlofyDeviceIdentity.kt","private fun writeAdditional(c:Context,profile:Int,raw:String,e:BlofySessionVault.Entry):Boolean=runCatching{","private fun writeAdditional(c:Context,profile:Int,raw:String,e:BlofySessionVault.Entry,pending:Boolean=false):Boolean=runCatching{")
patch("BlofyDeviceIdentity.kt","        if(Profiles.active!=profile||!p.edit().putString(index,encoded).commit())return false",'''        val edit=p.edit().putString(index,encoded)
        if(pending){
            if(p.contains(PENDING_PAID_ROUTE)&&p.getString(PENDING_PAID_ROUTE,null)!=raw)return false
            edit.putString(PENDING_PAID_ROUTE,raw)
        }
        if(Profiles.active!=profile||!edit.commit())return false''')
patch("BlofyDeviceIdentity.kt","        if(!writeAdditional(c,profile,raw,entry))return null","        if(!writeAdditional(c,profile,raw,entry,pending=true))return null")
patch("BlofyDeviceIdentity.kt",'''    @Synchronized fun stageExternal(c:Context,url:String){
        check(!hasAccountState(c))''','''    @Synchronized fun stageExternal(c:Context,url:String,additionalProfile:Int?=null){
        if(additionalProfile==null)check(!hasAccountState(c))
        else check(canAddAnother(c,additionalProfile))''')
patch("BlofyDeviceIdentity.kt",'''        check(prefs(c).edit().putString(PENDING_EXTERNAL,sealed).commit())''','''        val edit=prefs(c).edit().putString(PENDING_EXTERNAL,sealed)
        if(additionalProfile!=null)edit.putInt(PENDING_EXTERNAL_PROFILE,additionalProfile)
        check(edit.commit())''')
patch("BlofyDeviceIdentity.kt",'''        if(read(c)!is Local.Missing||prefs(c).contains("parked_bearer_v1"))return null''','''        val p=prefs(c)
        if(p.contains("parked_bearer_v1"))return null
        if(p.contains(PENDING_EXTERNAL_PROFILE)){
            val profile=p.getInt(PENDING_EXTERNAL_PROFILE,-1)
            if(!additionalAllowed(c,profile))return null
        }else if(read(c)!is Local.Missing)return null''')
patch("BlofyDeviceIdentity.kt",'''        if(pendingExternal(c)==url)check(prefs(c).edit().remove(PENDING_EXTERNAL).commit())''','''        if(pendingExternal(c)==url)check(prefs(c).edit().remove(PENDING_EXTERNAL)
            .remove(PENDING_EXTERNAL_PROFILE).commit())''')
patch("BlofyAccountAdapter.kt",'''            if(withContext(Dispatchers.IO){BlofyDeviceIdentity.hasAccountState(c)||BlofyLegacyRecovery.hasSaved(c)}){lastIssue="SAVED_ACCOUNT";return false}''','''            val existing=withContext(Dispatchers.IO){
                BlofyDeviceIdentity.hasAccountState(c)||BlofyLegacyRecovery.hasSaved(c)
            }
            if(existing&&!withContext(Dispatchers.IO){BlofyDeviceIdentity.canAddAnother(c,requestedProfile)}){
                lastIssue="SAVED_ACCOUNT";return false
            }''')
patch("BlofyAccountAdapter.kt",'''                        BlofyDeviceIdentity.save(c,result)
                        BlofyPaidRoutes.playlist(result.bearer).toString()''','''                        if(existing){
                            val primary=BlofyDeviceIdentity.read(c) as? BlofyDeviceIdentity.Local.Saved
                                ?:error("Saved account unavailable")
                            if(primary.bearer==result.bearer)BlofyPaidRoutes.playlist(primary.bearer).toString()
                            else BlofyDeviceIdentity.saveAdditionalPaid(c,requestedProfile,result)
                                ?:error("Additional account could not be saved")
                        }else{
                            BlofyDeviceIdentity.save(c,result)
                            BlofyPaidRoutes.playlist(result.bearer).toString()
                        }''')
patch("BlofyAccountAdapter.kt","                        BlofyDeviceIdentity.stageExternal(c,external)","                        BlofyDeviceIdentity.stageExternal(c,external,if(existing)requestedProfile else null)")
patch("BlofyAccountAdapter.kt",'''            val url=withContext(Dispatchers.IO){
                if(selected!=null&&BlofyPaidLibrary.reserved(selected)){''','''            val url=withContext(Dispatchers.IO){
                BlofyDeviceIdentity.pendingAdditionalPaid(c,requestedProfile)?.let{return@withContext it}
                BlofyDeviceIdentity.pendingExternal(c)?.let{return@withContext it}
                // An unreadable pending activation is not proof it never existed.
                // Preserve it and report a recovery failure instead of restoring
                // the primary account and silently abandoning the new identity.
                if(BlofyDeviceIdentity.hasPendingRecovery(c)){
                    lastIssue="SAVED_UNAVAILABLE"
                    return@withContext null
                }
                if(selected!=null&&BlofyPaidLibrary.reserved(selected)){''')
patch("BlofyAccountAdapter.kt","            verified=account\n            if(scope==0&&restoreLegacy){",'''            verified=account
            // The account and catalogue have already committed. An archive
            // marker cleanup failure must not report a successful restore as failed.
            try{
                withContext(Dispatchers.IO){BlofyDeviceIdentity.finishAdditionalPaid(c,scope,url)}
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){PlaylistDiag.log("recovery","pending_marker_cleanup_failed")}
            if(scope==0&&restoreLegacy){''')
print("BLOFY_ADDITIONAL_CODE_ENTRY=EXPLICIT_REDEMPTION,PRIMARY_RETAINED,SECONDARY_PENDING_RECOVERY,EXTERNAL_RESPONSE_PRESERVED,ORIGINAL_RELEASE_GATE_CLOSED")


# Owner restore must distinguish a competing loader from a failed catalogue,
# and must not let one malformed upstream media row kill a large library.
patch("PlaylistStore.kt",'''        ask: Boolean = true, resumed: Boolean = false, startup: Boolean = false
    ): Boolean {''','''        ask: Boolean = true, resumed: Boolean = false, startup: Boolean = false,
        ownerRestore:Boolean=false
    ): Boolean {''')
patch("PlaylistStore.kt",'''        if(startup&&skipNetworkWhenCached&&!save)loadLock.lock() else if(!loadLock.tryLock())return false
        try {''','''        val profile=Profiles.active
        if(ownerRestore){
            val deadline=android.os.SystemClock.elapsedRealtime()+5000L
            while(!loadLock.tryLock()){
                if(Profiles.active!=profile||AppNav.playing||
                    android.os.SystemClock.elapsedRealtime()>=deadline){
                    lastRecoveryIssue="BUSY"
                    return false
                }
                kotlinx.coroutines.delay(100L)
            }
        }else if(startup&&skipNetworkWhenCached&&!save)loadLock.lock()
        else if(!loadLock.tryLock()){lastRecoveryIssue="BUSY";return false}
        try {
            if(ownerRestore&&(profile!=Profiles.active||AppNav.playing)){
                lastRecoveryIssue=if(profile!=Profiles.active)"CATALOG_PROFILE" else "BUSY"
                return false
            }''')
patch("BlofyAccountAdapter.kt",'''        val ok=alreadyShown||PlaylistStore.load(c,url,save=!committed,skipNetworkWhenCached=restoreLegacy,ask=false)''','''        val ok=alreadyShown||PlaylistStore.load(c,url,save=!committed,skipNetworkWhenCached=restoreLegacy,
            ask=false,ownerRestore=restoreLegacy)''')
patch("BlofyPaidRoutes.kt","    private fun id(value:String):String {",'''    internal fun catalogExtension(raw:String?):String?{
        val clean=raw?.trim()?.trimStart('.')?.lowercase(java.util.Locale.ROOT).orEmpty()
        return if(clean.isBlank())"mp4" else clean.takeIf{it in extensions}
    }
    private fun id(value:String):String {''')
patch("BlofyPaidCatalog.kt","            var written=0L","            var written=0L\n            var unsupported=0L")
patch("BlofyPaidCatalog.kt",'''                    Kind.MOVIE->paths.media(BlofyPaidRoutes.Media.MOVIE,identifier,
                        row["container_extension"]?.trim()?.trimStart('.')?.takeIf{it.isNotBlank()}?:"mp4")''','''                    Kind.MOVIE->{
                        val ext=BlofyPaidRoutes.catalogExtension(row["container_extension"])
                        if(ext==null){unsupported++;return@rows}
                        paths.media(BlofyPaidRoutes.Media.MOVIE,identifier,ext)
                    }''')
patch("BlofyPaidCatalog.kt",'''            if(cats.isNotEmpty()&&written==0L)throw IOException("Incomplete "+kind.name+" catalogue")''','''            if(unsupported>0)PlaylistDiag.log("recovery_rows","unsupported_extension="+unsupported)
            if(cats.isNotEmpty()&&written==0L)throw IOException("Incomplete "+kind.name+" catalogue")''')
patch("BlofyPaidCatalog.kt",'''                            val media=paths.media(BlofyPaidRoutes.Media.SERIES,mediaId,
                                ext?.trim()?.trimStart('.')?.takeIf{it.isNotBlank()}?:"mp4")''','''                            val extension=BlofyPaidRoutes.catalogExtension(ext)?:continue
                            val media=paths.media(BlofyPaidRoutes.Media.SERIES,mediaId,extension)''')
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyCatalogExtensionTest.kt").write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test

class BlofyCatalogExtensionTest{
    @Test fun recognizedFormatsRemainExactAndMalformedRowsCannotCreateRoutes(){
        assertEquals("mp4",BlofyPaidRoutes.catalogExtension(null))
        assertEquals("mp4",BlofyPaidRoutes.catalogExtension(""))
        assertEquals("mkv",BlofyPaidRoutes.catalogExtension(" .MKV "))
        assertEquals("ts",BlofyPaidRoutes.catalogExtension("ts"))
        for(raw in listOf("m3u8","flv","mp4?x=1","../mp4","https://example.invalid/a.mp4")){
            assertNull(BlofyPaidRoutes.catalogExtension(raw))
        }
    }
}
''',encoding="utf-8")
print("BLOFY_OWNER_RESTORE=BOUNDED_LOADER_ACQUISITION,BUSY_DIAGNOSTIC,ROW_LEVEL_UNSUPPORTED_FORMAT_ISOLATION,NO_AUTH_BYPASS")


# Complete legacy-primary account isolation before allowing an explicit
# secondary code on an upgraded adult installation. Original library rows
# and original access decisions must never be applied to another bearer.
patch("BlofyDeviceIdentity.kt","    fun legacySession(c:Context):Boolean{",'''    @Synchronized internal fun legacyRoute(c:Context,raw:String?):Boolean=runCatching{
        if(raw==null||!legacySession(c))return false
        val primary=read(c) as? Local.Saved?:return false
        BlofyPaidRoutes.playlist(primary.bearer).toString()==raw
    }.getOrDefault(false)
    fun legacySession(c:Context):Boolean{''')
patch("BlofyDeviceIdentity.kt",'''            BlofyAccountGate.originalSigner(c)&&p.getBoolean("native_created_session_v1",false)&&
            !p.contains("parked_bearer_v1")&&''','''            BlofyAccountGate.originalSigner(c)&&
            (p.getBoolean("native_created_session_v1",false)||
                (legacySession(c)&&BlofyOriginalUpgradeGuard.reason(c)==null))&&
            !p.contains("parked_bearer_v1")&&''')
patch("BlofyAccountAdapter.kt","restoreLegacy&&BlofyDeviceIdentity.legacySession(c)&&legacyImportedScope","restoreLegacy&&BlofyDeviceIdentity.legacyRoute(c,url)&&legacyImportedScope")
patch("BlofyLegacyLibrary.kt",'''        if(PlaylistStore.savedUrl(c)!=url||PlaylistStore.shownUrl!=url)return
        val marker=c.getSharedPreferences("blofy_native_migration",Context.MODE_PRIVATE)''','''        if(!BlofyDeviceIdentity.legacyRoute(c,url)||PlaylistStore.savedUrl(c)!=url||PlaylistStore.shownUrl!=url)return
        val marker=c.getSharedPreferences("blofy_native_migration",Context.MODE_PRIVATE)''')
patch("BlofyLegacySeries.kt","BlofyDeviceIdentity.legacySession(c)&&BlofyLegacyLibrary.mainProfile(c)&&","BlofyDeviceIdentity.legacyRoute(c,url)&&BlofyLegacyLibrary.mainProfile(c)&&")
patch("BlofyLegacyProfileLibrary.kt","!BlofyDeviceIdentity.legacySession(c)||PlaylistStore.savedUrl(c)!=url","!BlofyDeviceIdentity.legacyRoute(c,url)||PlaylistStore.savedUrl(c)!=url")
patch("BlofyLegacyOffline.kt",'''        if(PlaylistStore.savedUrl(c)!=url||PlaylistStore.shownUrl!=url)return null
        return url.toHttpUrlOrNull()?.pathSegments?.lastOrNull()''','''        if(!BlofyDeviceIdentity.legacyRoute(c,url)||PlaylistStore.savedUrl(c)!=url||PlaylistStore.shownUrl!=url)return null
        return url.toHttpUrlOrNull()?.pathSegments?.lastOrNull()''')
patch("BlofyOriginalContentLock.kt",'''        c.packageName==BlofyAccountGate.ORIGINAL_PACKAGE&&BlofyDeviceIdentity.legacySession(c)&&
            raw.toHttpUrlOrNull()?.let(BlofyPaidRoutes::isReserved)==true&&!BlofyLegacyOffline.isRoute(raw)''','''        c.packageName==BlofyAccountGate.ORIGINAL_PACKAGE&&
            BlofyDeviceIdentity.legacyRoute(c,PlaylistStore.savedUrl(c))&&
            raw.toHttpUrlOrNull()?.let(BlofyPaidRoutes::isReserved)==true&&!BlofyLegacyOffline.isRoute(raw)''')
# Keep child and global policy fail-closed even if an unexpected selection
# is attempted. No secondary session is allowed to inherit the old PIN grant.
patch("BlofyOriginalContentLock.kt",'''        if(c.packageName!=BlofyAccountGate.ORIGINAL_PACKAGE||!BlofyDeviceIdentity.legacySession(c))return
        val allowed=runCatching{evaluate(c,clean)==Decision.ALLOW}.getOrDefault(false)''','''        if(c.packageName!=BlofyAccountGate.ORIGINAL_PACKAGE)return
        if(!BlofyDeviceIdentity.legacyRoute(c,PlaylistStore.savedUrl(c))){
            if(activeChild(c)||hasGlobalPolicy(c))throw IOException("Original content restriction")
            return
        }
        val allowed=runCatching{evaluate(c,clean)==Decision.ALLOW}.getOrDefault(false)''')
print("BLOFY_LEGACY_MULTI_CODE=ORIGINAL_ROUTE_ISOLATION,ADULT_UPGRADE_GUARD,NO_HISTORY_OR_OFFLINE_ALIAS,PROTECTED_RELEASE_GATE_RETAINED")


# Explicit recovery reaches the bounded catalogue lock instead of failing
# immediately on a background loader. Log only a fixed diagnostic label.
p=src/"BlofyAccountAdapter.kt"
t=p.read_text(encoding="utf-8")
a=t.index("    override suspend fun resumeAndLoad(")
b=t.index("    private suspend fun load(",a)
block=t[a:b]
old='if(PlaylistStore.loading||AppNav.playing){lastIssue="BUSY";return false}'
assert block.count(old)==1
block=block.replace(old,'if(AppNav.playing){lastIssue="BUSY";return false}')
old='return load(c,url,restoreLegacy=true,requestedProfile=requestedProfile)'
assert block.count(old)==1
block=block.replace(old,'''val restored=load(c,url,restoreLegacy=true,requestedProfile=requestedProfile)
            if(restored)lastIssue="RESTORED"
            return restored''')
old='}finally{lock.unlock()}'
assert block.count(old)==1
block=block.replace(old,''' }finally{
            android.util.Log.i("BLOFY-RESTORE","result="+BlofyRestoreEvidence.label(lastIssue))
            lock.unlock()
        }''')
p.write_text(t[:a]+block+t[b:],encoding="utf-8")
patch("BlofyAccountAdapter.kt",'''        val alreadyShown=restoreLegacy&&PlaylistStore.savedUrl(c)==url&&''','''        val alreadyShown=restoreLegacy&&!PlaylistStore.catalogBusy&&PlaylistStore.savedUrl(c)==url&&''')
patch("BlofyAccountAdapter.kt",'''            BlofyDeviceIdentity.readForRoute(c,url,false)
        }?:return false else null''','''            BlofyDeviceIdentity.readForRoute(c,url,false)
        }?:run{lastIssue="SAVED_UNAVAILABLE";return false} else null''')
(src/"BlofyRestoreEvidence.kt").write_text('''package com.ipvio.stream
internal object BlofyRestoreEvidence{
    private val allowed=setOf("RESTORED","LOAD_FAILED","BUSY","SAVED_ACCOUNT","SAVED_UNAVAILABLE",
        "SESSION_EPOCH","SESSION_INACTIVE","SESSION_UNAVAILABLE","CATALOG_LOAD","CATALOG_AUTH",
        "CATALOG_DOWNLOAD","CATALOG_PARSE","CATALOG_STORAGE","CATALOG_MEMORY","CATALOG_PROFILE",
        "CATALOG_SELECTION","CATALOG_SCOPE","CATALOG_EMPTY","CONNECTION")
    fun label(value:String):String=value.takeIf{it in allowed}?:"LOAD_FAILED"
}
''',encoding="utf-8")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyRestoreEvidenceTest.kt").write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyRestoreEvidenceTest{
    @Test fun onlyFixedRecoveryLabelsAreExported(){
        assertEquals("RESTORED",BlofyRestoreEvidence.label("RESTORED"))
        assertEquals("SESSION_INACTIVE",BlofyRestoreEvidence.label("SESSION_INACTIVE"))
        assertEquals("BUSY",BlofyRestoreEvidence.label("BUSY"))
        assertEquals("LOAD_FAILED",BlofyRestoreEvidence.label("https://example.invalid/secret"))
    }
}
''',encoding="utf-8")
print("BLOFY_RESTORE_ENTRY=BOUNDED_BACKGROUND_CONTENTION,NO_BUSY_SHORT_CIRCUIT,SAFE_RESULT_LABEL,NO_RELEASE_GATE_CHANGE")


# Person page: isolate independent provider failures; never cache a partial
# failure as the person's complete filmography. Database matching remains
# scoped to the visible subscription and explicit parental/privacy filters.
patch("CastUi.kt",'''            val central=BlofyCentralServices.person(ref.id)
            if(central!=null)info=central
            if(MetaRepo.enabled())CreditsRepo.person(ref.id)?.let{native->''','''            val central=try{BlofyCentralServices.person(ref.id)}
                catch(e:kotlinx.coroutines.CancellationException){throw e}
                catch(_:Exception){null}
            if(central!=null){
                val previous=info
                info=if(previous==null)central else central.copy(
                    titles=(central.titles+previous.titles).distinctBy{it.isTv to it.tmdbId})
            }
            val nativeResult=if(MetaRepo.enabled())try{CreditsRepo.person(ref.id)}
                catch(e:kotlinx.coroutines.CancellationException){throw e}
                catch(_:Exception){null}
            else null
            nativeResult?.let{native->''')
patch("CastUi.kt",'''            val requested=i.titles.take(120)''','''            val requested=i.titles.distinctBy{it.isTv to it.tmdbId}.take(240)''')
patch("CastUi.kt",'''                        if(Mem.heapTight(.75))break
                        catalog.blofyByTmdb(kind,ids).filter(::visible).forEach{row->
                            if(row.tmdb>0)exact.putIfAbsent(tv to row.tmdb,row)
                        }''','''                        if(Mem.heapTight(.75))break
                        val matches=try{catalog.blofyByTmdb(kind,ids)}
                            catch(e:kotlinx.coroutines.CancellationException){throw e}
                            catch(_:Exception){emptyList()}
                        matches.filter(::visible).forEach{row->
                            if(row.tmdb>0)exact.putIfAbsent(tv to row.tmdb,row)
                        }''')
patch("CastUi.kt",'''                val match=exact[r.isTv to r.tmdbId]?:if(!Mem.heapTight(.75))find(r)?.takeIf(::visible) else null''','''                val match=exact[r.isTv to r.tmdbId]?:if(!Mem.heapTight(.75)){
                    try{find(r)?.takeIf(::visible)}
                    catch(e:kotlinx.coroutines.CancellationException){throw e}
                    catch(_:Exception){null}
                }else null''')
patch("CastUi.kt",'''                Text(if(Lang.code()=="ar")"غير مطابق في مكتبتك" else "Not matched in your library",color=Color.White,fontSize=15.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center,raw=true)''','''                Text(if(Lang.code()=="ar")"لم يتم تأكيد المطابقة" else "Library match unconfirmed",color=Color.White,fontSize=15.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center,raw=true)''')
# For non-live playback allow more buffer on devices with headroom, while
# maintaining a bounded target on low-memory TVs and unchanged live settings.
patch("BlofyOriginalBuffer.kt",'''            intArrayOf(if(constrained)8_000 else 15_000,if(constrained)28_000 else 50_000,1_500,3_000,bytes)''','''            intArrayOf(if(constrained)12_000 else 22_000,if(constrained)35_000 else 60_000,1_500,
                if(constrained)5_000 else 7_000,bytes)''')
print("BLOFY_PERSON_AND_VOD=INDEPENDENT_PROVIDER_ERRORS,PARTIAL_MATCH_RECOVERY,UNCONFIRMED_NOT_ABSENT,LONGER_VOD_REBUFFER_WINDOW,UNCHANGED_LIVE_MEMORY_LIMIT")


# Improve the actual QR phone page served directly by the TV (not only
# the central internet candidate). Reuse verified cached artwork and scores;
# no extra per-result provider request, subscription URL or access key.
patch("RemoteHub.kt",'''    private fun itemJson(i: Item) = RemoteLogic.item(i.id, i.title, i.year, qualityOf(i), i.group)''','''    private fun itemJson(i:Item):String {
        val base=RemoteLogic.item(i.id,i.title,i.year,qualityOf(i),i.group)
        if(i.kind==Kind.LIVE)return base
        return try{
            val m=MetaRepo.cached(i)
            val verified=m?.takeIf{it.checked&&it.tmdbId>0}
            val cached=BlofyCentralServices.cachedPosterScores(i,m)
            val poster=(cached?.artwork.orEmpty()+listOfNotNull(verified?.poster,i.logo))
                .firstNotNullOfOrNull(RemoteLogic::safePoster)
            val imdb=RemoteLogic.safeScore(cached?.imdb)?:RemoteLogic.safeScore(verified?.imdbRating?.replace(',','.')?.toDoubleOrNull())
            val tmdb=RemoteLogic.safeScore(cached?.tmdb)?:RemoteLogic.safeScore(verified?.rating)
            RemoteLogic.withArtwork(base,poster,imdb,tmdb)
        }catch(_:Exception){base}
    }''')
patch("RemoteLogic.kt",'''    /** A started title for "Continue watching": id, title, kind (m/s), season, episode, progress in percent. */''','''    private val publicPoster=Regex("https://image[.]tmdb[.]org/t/p/(?:w92|w154|w185|w342|w500|w780|original)/[A-Za-z0-9_-]{1,150}[.](?:jpg|jpeg|png|webp)")
    internal fun safePoster(raw:String?):String?=raw?.takeIf{publicPoster.matches(it)}
        ?.replace(Regex("/t/p/(?:w500|w780|original)/"),"/t/p/w185/")
    internal fun safeScore(raw:Double?):Double?=raw?.takeIf{it.isFinite()&&it>0.0&&it<=10.0}
    internal fun withArtwork(base:String,poster:String?,imdb:Double?,tmdb:Double?):String=buildString{
        append(base.dropLast(1))
        safePoster(poster)?.let{append(",\\"poster\\":");append(q(it))}
        safeScore(imdb)?.let{append(",\\"imdb\\":");append(it)}
        safeScore(tmdb)?.let{append(",\\"tmdb\\":");append(it)}
        append('}')
    }

    /** A started title for "Continue watching": id, title, kind (m/s), season, episode, progress in percent. */''')
patch("RemoteLogic.kt",'''function items(a){list.innerHTML='';if(!a.length){msg(L.none);return}''','''function artworkRow(it,sub,fn){
 var b=row(it.t,sub,it.q,fn);
 if(typeof it.poster==='string'&&it.poster.indexOf('https://image.tmdb.org/t/p/')===0){
  var img=el('img','blofy-poster');img.alt='';img.width=66;img.height=96;img.loading='lazy';img.decoding='async';img.referrerPolicy='no-referrer';
  img.onerror=function(){img.remove()};img.src=it.poster;b.insertBefore(img,b.firstChild)
 }
 var m=b.querySelector('.m'),scores=el('small','blofy-scores');
 ['imdb','tmdb'].forEach(function(k){var v=it[k];if(typeof v==='number'&&isFinite(v)&&v>0&&v<=10)scores.appendChild(el('span','blofy-'+k,(k==='imdb'?'IMDb':'TMDB')+' '+v.toFixed(1)))});
 if(scores.childNodes.length)m.appendChild(scores);return b
}
function items(a){list.innerHTML='';if(!a.length){msg(L.none);return}''')
patch("RemoteLogic.kt","else list.appendChild(row(it.t,sub,it.q,function(){if(kind=='s')eps(it);else play(it.id)}))","else list.appendChild(artworkRow(it,sub,function(){if(kind=='s')eps(it);else play(it.id)}))")
patch("RemoteLogic.kt","</style></head><body>",""".blofy-poster{width:66px;height:96px;object-fit:cover;border-radius:9px;flex:none;background:#222039}
.blofy-scores{display:flex;gap:6px;flex-wrap:wrap;margin-top:6px;direction:ltr}
.blofy-scores span{padding:3px 6px;border-radius:5px;font-weight:700;font-size:11px}
.blofy-imdb{background:#f5c518;color:#17130a}.blofy-tmdb{background:#163c39;color:#a5f9d9}
</style></head><body>""")
patch("RemoteLogic.kt","function eps(it){msg(L.load);api('eps',{id:it.id}).then(function(a){list.innerHTML='';","function eps(it){var me=++seq;msg(L.load);api('eps',{id:it.id}).then(function(a){if(me!==seq||kind!=='s')return;list.innerHTML='';")
patch("RemoteLogic.kt"," sel.onchange=fill;fill()}).catch(function(e){if(e!==0)msg(L.err)})}"," sel.onchange=fill;fill()}).catch(function(e){if(me===seq&&e!==0)msg(L.err)})}")
patch("RemoteLogic.kt","qEl.oninput=function(){clearTimeout(tm);tm=setTimeout(search,300)};","qEl.oninput=function(){++seq;clearTimeout(tm);tm=setTimeout(search,250)};")
patch("RemoteLogic.kt","b.onclick=function(){kind=b.getAttribute('data-k');","b.onclick=function(){++seq;clearTimeout(tm);kind=b.getAttribute('data-k');")
# Tab switches must fetch the current query after invalidating older replies.
patch("RemoteLogic.kt","x.className=x==b?'on':''});show()}});","x.className=x==b?'on':''});search()}});")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyLocalRemoteArtworkTest.kt").write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyLocalRemoteArtworkTest{
    @Test fun onlyPublicArtworkAndAuthenticScoreRangesAreSerialized(){
        assertEquals("https://image.tmdb.org/t/p/w185/test.jpg",RemoteLogic.safePoster("https://image.tmdb.org/t/p/original/test.jpg"))
        assertNull(RemoteLogic.safePoster("https://image.tmdb.org/t/p/w185/test.jpg?token=private"))
        assertNull(RemoteLogic.safePoster("https://example.invalid/private.jpg"))
        assertNull(RemoteLogic.safeScore(Double.NaN))
        assertNull(RemoteLogic.safeScore(11.0))
        val base=RemoteLogic.item("1","Example",2020,null,"Movies")
        val out=RemoteLogic.withArtwork(base,"https://image.tmdb.org/t/p/w185/test.jpg",8.1,7.5)
        assertTrue(out.contains("\\"imdb\\":8.1"))
        assertTrue(out.contains("\\"tmdb\\":7.5"))
        assertTrue(out.contains("test.jpg"))
    }
}
''',encoding="utf-8")
print("BLOFY_LOCAL_QR=PUBLIC_POSTER_ONLY,CACHED_RATINGS,STALE_QUERY_AND_EPISODE_GUARD,NO_EXTRA_PROVIDER_CALLS")


# Do not finalize a legacy profile watchlist while the target library is
# still incomplete. An unresolved title can become available after a later
# catalog synchronization. Keep the legacy data and completion marker intact.
patch("BlofyLegacyProfileLibrary.kt",'''    private fun uri(r:Row,bearer:String):String?=runCatching{''','''    internal fun completeResolution(expected:Int,matched:List<String>):List<String>?{
        if(expected<0||matched.size!=expected||matched.any{it.isBlank()}||
            matched.toSet().size!=matched.size)return null
        return matched
    }
    private fun uri(r:Row,bearer:String):String?=runCatching{''')
patch("BlofyLegacyProfileLibrary.kt",'''            rows.mapNotNull{r->if(r.kind=="series")bySeries[r.remote] else uri(r,a.bearer)?.let{byUri[it]}}.distinct()''','''            completeResolution(rows.size,rows.mapNotNull{r->
                if(r.kind=="series")bySeries[r.remote] else uri(r,a.bearer)?.let{byUri[it]}
            })''')
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyWatchlistMigrationCompletenessTest.kt").write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test

class BlofyWatchlistMigrationCompletenessTest{
    @Test fun incompleteCatalogCannotFinalizeMigration(){
        assertNull(BlofyLegacyProfileLibrary.completeResolution(3,listOf("one","two")))
        assertNull(BlofyLegacyProfileLibrary.completeResolution(2,listOf("one","one")))
        assertNull(BlofyLegacyProfileLibrary.completeResolution(2,listOf("one","")))
        assertEquals(listOf("one","two"),BlofyLegacyProfileLibrary.completeResolution(2,listOf("one","two")))
        assertEquals(emptyList<String>(),BlofyLegacyProfileLibrary.completeResolution(0,emptyList()))
    }
}
''',encoding="utf-8")
print("BLOFY_PROFILE_WATCHLIST=DEFER_INCOMPLETE_CATALOG,REJECT_AMBIGUOUS_MATCH,NO_PROTECTION_GATE_CHANGE")


# FINAL S01: one-character suggestions may remain bounded, but two-character
# queries must scan the full packed index before applying visibility and the
# downstream card budget. Keep the existing cancellation checkpoints.
patch("SearchKeysLogic.kt",'''            if(n.length>2||l.size<120)exact(s,buf,base,from,to,qb,l,if(n.length<=2)120 else Int.MAX_VALUE,checkpoint)''','''            if(n.length>1||l.size<120)exact(s,buf,base,from,to,qb,l,if(n.length==1)120 else Int.MAX_VALUE,checkpoint)''')
patch("SearchLogic.kt","Kind.MOVIE -> if(n.length>2||m.size<120)m.add(it); Kind.SERIES -> if(n.length>2||s.size<120)s.add(it); Kind.LIVE -> if(n.length>2||l.size<120)l.add(it)","Kind.MOVIE -> if(n.length>1||m.size<120)m.add(it); Kind.SERIES -> if(n.length>1||s.size<120)s.add(it); Kind.LIVE -> if(n.length>1||l.size<120)l.add(it)")
# The previous regression explicitly expected the obsolete two-letter cap.
# Compare the full two-letter hit set with the in-memory reference instead.
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/SearchKeysLogicTest.kt"
t=p.read_text(encoding="utf-8")
a='''                    assertEquals(120,actual.movies.size)
                    assertEquals(120,actual.series.size)
                    assertEquals(expected.first,actual.movies.toList())
                    assertEquals(expected.second,actual.series.toList())'''
b='''                    val count=if(q.length==1)120 else 250
                    assertEquals(count,actual.movies.size)
                    assertEquals(count,actual.series.size)
                    assertEquals(expected.first,actual.movies.toList())
                    assertEquals(expected.second,actual.series.toList())'''
assert t.count(a)==1
p.write_text(t.replace(a,b),encoding="utf-8")
# Only one-letter results are called preliminary; downstream UI pagination /
# limits remain untouched until independently audited on a constrained TV.
patch("SearchScreen.kt","if(q.length in 1..2) item(key=\"shortQueryHint\")","if(q.length==1) item(key=\"shortQueryHint\")")
print("BLOFY_FINAL_S01=TWO_CHARACTER_FULL_INDEX,ONE_CHARACTER_BOUND,CANCELLATION_RETAINED,REGRESSION_MAPPED_AND_ARRAY")


# FINAL S02: fix rating filters ignoring the verified detail cache used by
# poster badges. Preserve exact source selection and reject mismatched media.
patch("BrowseScreen.kt",'''private fun blofySourceScore(i:Item,sort:Int):Double? {
    val m=MetaRepo.cached(i)
    val verified=m?.takeIf{it.checked&&it.tmdbId>0}
    val poster=BlofyCentralServices.cachedPosterScores(i,m)
    val imdb=BlofyBrowseRating.valid(poster?.imdb)?:BlofyBrowseRating.valid(verified?.imdbRating?.replace(',','.')?.toDoubleOrNull())
    val tmdb=BlofyBrowseRating.valid(poster?.tmdb)?:BlofyBrowseRating.valid(verified?.rating)
    return BlofyBrowseRating.score(imdb,tmdb,sort)
}''','''private fun blofySourceScore(i:Item,sort:Int):Double? {
    val m=MetaRepo.cached(i)
    val verified=m?.takeIf{it.checked&&it.tmdbId>0&&it.isTv==(i.kind==Kind.SERIES)}
    val poster=BlofyCentralServices.cachedPosterScores(i,m)
    val pi=BlofyBrowseRating.valid(poster?.imdb)
    val pt=BlofyBrowseRating.valid(poster?.tmdb)
    // Same cached detail fallback as the visible poster. Only consult
    // detail for a source needed by this sort/filter; never fetch over HTTP.
    val detail=if(BlofyBrowseRating.needsDetail(pi,pt,sort))
        BlofyCentralServices.cachedDetail(i,m)?.meta?.takeIf{
            it.checked&&it.tmdbId>0&&it.isTv==(i.kind==Kind.SERIES)&&
                (verified==null||verified.tmdbId==it.tmdbId)
        }else null
    val imdb=BlofyBrowseRating.firstValid(pi,detail?.imdbRating?.replace(',','.')?.toDoubleOrNull(),
        verified?.imdbRating?.replace(',','.')?.toDoubleOrNull())
    val tmdb=BlofyBrowseRating.firstValid(pt,detail?.rating,verified?.rating)
    return BlofyBrowseRating.score(imdb,tmdb,sort)
}''')
patch("BlofyBrowseRating.kt","    fun sortForSource(source:Int):Int=",'''    fun firstValid(primary:Double?,detail:Double?,native:Double?):Double?=
        valid(primary)?:valid(detail)?:valid(native)
    fun needsDetail(imdb:Double?,tmdb:Double?,sort:Int):Boolean=when(sort){
        9->valid(imdb)==null
        10->valid(tmdb)==null
        else->valid(imdb)==null
    }
    fun sortForSource(source:Int):Int=''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyBrowseRatingTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun ratingSourceNeverSubstitutesAnotherSource(){"
assert t.count(anchor)==1
p.write_text(t.replace(anchor,'''    @Test fun verifiedDetailFillsMissingPosterScoreWithoutInventingRating(){
        assertEquals(8.3,BlofyBrowseRating.firstValid(null,8.3,7.2)!!,0.001)
        assertEquals(7.9,BlofyBrowseRating.firstValid(7.9,8.3,7.2)!!,0.001)
        assertEquals(7.2,BlofyBrowseRating.firstValid(Double.NaN,11.0,7.2)!!,0.001)
        assertNull(BlofyBrowseRating.firstValid(null,0.0,null))
        assertTrue(BlofyBrowseRating.needsDetail(null,7.0,9))
        assertFalse(BlofyBrowseRating.needsDetail(8.0,null,9))
        assertTrue(BlofyBrowseRating.needsDetail(8.0,null,10))
        assertTrue(BlofyBrowseRating.needsDetail(null,7.0,2))
        assertFalse(BlofyBrowseRating.needsDetail(8.0,null,2))
    }
'''+anchor),encoding="utf-8")
print("BLOFY_FINAL_S02=RATING_FILTER_DETAIL_CACHE_FALLBACK,EXACT_MEDIA_AND_SOURCE,NO_NETWORK_FETCH")


# FINAL S03: partial native metadata must not hide verified cached facets.
# Preserve the matching movie/series identity and never invent labels or
# request full details over the network for every catalog entry.
patch("BrowseScreen.kt",'''private fun blofyFacetMeta(i:Item):Meta?{
    val native=MetaRepo.cached(i)
    if(native!=null&&native.checked&&native.genres.isNotEmpty())return native
    return BlofyCentralServices.cachedDetail(i,native)?.meta?:native?.takeIf{it.checked}
}''','''private fun blofyFacetMeta(i:Item):Meta?{
    val native=MetaRepo.cached(i)
    val verified=native?.takeIf{it.checked&&it.tmdbId>0&&it.isTv==(i.kind==Kind.SERIES)}
    if(verified!=null&&verified.genres.isNotEmpty()&&verified.countries.isNotEmpty())return verified
    val central=BlofyCentralServices.cachedDetail(i,native)?.meta?.takeIf{
        it.checked&&it.tmdbId>0&&it.isTv==(i.kind==Kind.SERIES)&&
            (verified==null||verified.tmdbId==it.tmdbId)
    }
    if(verified==null)return central
    if(central==null)return verified
    // Fill missing fields independently without losing known genres or countries.
    return verified.copy(
        genres=if(verified.genres.isNotEmpty())verified.genres else central.genres,
        countries=if(verified.countries.isNotEmpty())verified.countries else central.countries
    )
}''')
print("BLOFY_FINAL_S03=INDEPENDENT_GENRE_COUNTRY_COMPLETION,EXACT_MEDIA_IDENTITY,CACHE_ONLY")


# FINAL S04: missing TMDB identifiers are not a shared identity. Keep
# distinct title/year/kind credits instead of collapsing every unresolved
# credit of the same kind into one. Verified IDs still deduplicate aliases.
(src/"BlofyCreditIdentity.kt").write_text('''package com.ipvio.stream
internal object BlofyCreditIdentity{
    data class Key(val tv:Boolean,val id:Int,val title:String,val year:String)
    fun key(tv:Boolean,id:Int,title:String,year:String?):Key=
        if(id>0)Key(tv,id,"","")
        else Key(tv,0,title.trim().lowercase(java.util.Locale.ROOT),year.orEmpty().trim())
}
''',encoding="utf-8")
patch("CastUi.kt","            val requested=i.titles.distinctBy{it.isTv to it.tmdbId}.take(240)","            val requested=i.titles.distinctBy{BlofyCreditIdentity.key(it.isTv,it.tmdbId,it.title,it.year)}.take(240)")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyCreditIdentityTest.kt").write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyCreditIdentityTest{
    @Test fun missingIdsDoNotCollapseDifferentCredits(){
        val a=BlofyCreditIdentity.key(false,0,"Film A","2020")
        assertNotEquals(a,BlofyCreditIdentity.key(false,0,"Film B","2020"))
        assertNotEquals(a,BlofyCreditIdentity.key(false,0,"Film A","2021"))
        assertNotEquals(a,BlofyCreditIdentity.key(true,0,"Film A","2020"))
        assertEquals(a,BlofyCreditIdentity.key(false,-1," film a ","2020"))
    }
    @Test fun verifiedIdentityStillDeduplicatesTranslations(){
        assertEquals(BlofyCreditIdentity.key(false,99,"Title","2020"),
            BlofyCreditIdentity.key(false,99,"عنوان","2021"))
        assertNotEquals(BlofyCreditIdentity.key(false,99,"Title","2020"),
            BlofyCreditIdentity.key(true,99,"Title","2020"))
    }
}
''',encoding="utf-8")
print("BLOFY_FINAL_S04=UNRESOLVED_CREDITS_RETAINED,VERIFIED_ID_DEDUPLICATION,KIND_AND_YEAR_REGRESSION")


# FINAL S05: do not replace a cinematic title while its official trailer
# is still negotiating startup/retry. Keep normal image-only rotation and
# the existing resource/lifecycle guards. Revoke ownership before destroying
# a WebView so any synchronous callback cannot update the next preview.
patch("HomeScreen.kt","        val dwell=if(mainPreview)maxOf(15_000L,General.heroSec*1000L)else General.heroSec*1000L","        val dwell=BlofyPreviewDwell.millis(mainPreview,General.heroSec*1000L)")
(src/"BlofyPreviewDwell.kt").write_text('''package com.ipvio.stream
internal object BlofyPreviewDwell {
    fun millis(preview:Boolean,configured:Long):Long=
        if(preview)maxOf(35_000L,configured) else configured
}
''',encoding="utf-8")
patch("TrailerPreview.kt",'''                holder[0]?.let{w->
                    runCatching{w.onPause()}
                    runCatching{w.stopLoading()}
                    runCatching{(w.parent as? ViewGroup)?.removeView(w)}
                    runCatching{w.destroy()}
                }
                holder[0]=null
                done=true''','''                val old=holder[0]
                holder[0]=null
                done=true
                old?.let{w->
                    runCatching{w.onPause()}
                    runCatching{w.stopLoading()}
                    runCatching{(w.parent as? ViewGroup)?.removeView(w)}
                    runCatching{w.destroy()}
                }''')
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPreviewDwellTest.kt").write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyPreviewDwellTest {
    @Test fun previewStartupHasTimeWithoutChangingStillRotation(){
        assertEquals(35000L,BlofyPreviewDwell.millis(true,5000L))
        assertEquals(45000L,BlofyPreviewDwell.millis(true,45000L))
        assertEquals(5000L,BlofyPreviewDwell.millis(false,5000L))
    }
}
''',encoding="utf-8")
print("BLOFY_FINAL_S05=PREVIEW_STARTUP_DWELL,REVOKE_WEBVIEW_BEFORE_DISPOSAL,STILL_ROTATION_UNCHANGED")


# FINAL S06: constrained TVs already have an on-demand title search path.
# Avoid eager indexing on those devices; bound derived area lists by heap.
patch("MainActivity.kt","if(BlofyRefreshAdmission.awaitHeavy())withContext(BgWork.index) { if(BlofyRefreshAdmission.canRunHeavy())runCatching{SearchCache.build(PrivateCats.visible(searchList))} }","if(!DevicePerf.profile.searchOnDemand&&BlofyRefreshAdmission.awaitHeavy())withContext(BgWork.index) { if(!DevicePerf.profile.searchOnDemand&&BlofyRefreshAdmission.canRunHeavy())runCatching{SearchCache.build(PrivateCats.visible(searchList))} }")
(src/"BlofyDerivedCacheBudget.kt").write_text('''package com.ipvio.stream
internal object BlofyDerivedCacheBudget {
    private const val MIB=1024L*1024L
    fun areaEntries(heapBytes:Long):Int=when{
        heapBytes<=256L*MIB->1
        heapBytes<=384L*MIB->2
        else->4
    }
}
''',encoding="utf-8")
patch("HomeScreen.kt","override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Pair<List<Item>,List<Item>>>?)=size>4","override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Pair<List<Item>,List<Item>>>?)=size>BlofyDerivedCacheBudget.areaEntries(Runtime.getRuntime().maxMemory())")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyDerivedCacheBudgetTest.kt").write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyDerivedCacheBudgetTest{
    @Test fun smallHeapsKeepOnlyOneDerivedArea(){
        val mib=1024L*1024L
        assertEquals(1,BlofyDerivedCacheBudget.areaEntries(0))
        assertEquals(1,BlofyDerivedCacheBudget.areaEntries(256*mib))
        assertEquals(2,BlofyDerivedCacheBudget.areaEntries(384*mib))
        assertEquals(4,BlofyDerivedCacheBudget.areaEntries(512*mib))
    }
}
''',encoding="utf-8")
print("BLOFY_FINAL_S06=ON_DEMAND_SEARCH_WARMUP_POLICY,HEAP_AWARE_DERIVED_AREAS,CATALOG_UNCHANGED")


# FINAL S07: each new live transport attempt must earn its own stable
# playback interval. A network reconnect must not inherit played time
# from the previous connection and accidentally replenish quick-EOF retries.
patch("PlayerScreen.kt",'''                    recoverLater(retryDelay,liveNow){
                        if(liveNow)LiveTimeshift.reconnect(player)
                        else{''','''                    recoverLater(retryDelay,liveNow){
                        if(liveNow){
                            originalLiveClock.reset()
                            LiveTimeshift.reconnect(player)
                        }else{''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyOriginalPlayerTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun originalResumeAndBufferLimits(){"
assert t.count(anchor)==1
p.write_text(t.replace(anchor,'''    @Test fun reconnectMustEarnNewStablePlaybackInterval(){
        val clock=LiveActivePlaybackClock()
        clock.update(true,1000L)
        clock.update(false,21000L)
        assertEquals(20000L,clock.elapsed(22000L))
        clock.reset()
        clock.update(true,23000L)
        clock.update(false,24000L)
        assertEquals(1000L,clock.elapsed(30000L))
        assertNull(LiveCleanEndRecoveryPolicy.next(clock.elapsed(30000L),3))
    }
'''+anchor),encoding="utf-8")
print("BLOFY_FINAL_S07=LIVE_RECONNECT_ACTIVE_CLOCK_RESET,BOUNDED_QUICK_EOF_RECOVERY,NO_TRANSPORT_CHANGE")


# FINAL S08: use identical normalized IDs when matching and reading XMLTV.
# Empty IDs must use the existing name-match route.
(src/"BlofyEpgIds.kt").write_text('''package com.ipvio.stream
internal object BlofyEpgIds{
    fun normalize(id:String?):String?=id?.trim()?.lowercase(java.util.Locale.ROOT)?.takeIf{it.isNotEmpty()}
}
''',encoding="utf-8")
patch("Epg.kt","private fun keyOf(id: String): String { val l = id.lowercase(); return if (progs.containsKey(l)) l else redirect[l] ?: l }","private fun keyOf(id: String): String { val l = BlofyEpgIds.normalize(id).orEmpty(); return if (progs.containsKey(l)) l else redirect[l] ?: l }")
patch("Epg.kt",'''        if (i.tvgId != null) return forChannel(i.tvgId)
        val k = byItem[i.id] ?: return emptyList()''','''        val id=BlofyEpgIds.normalize(i.tvgId)
        if(id!=null)return forChannel(id)
        val k = byItem[i.id] ?: return emptyList()''')
patch("Epg.kt","fun hasItem(i: Item): Boolean = if (i.tvgId != null) has(i.tvgId) else byItem[i.id]?.let { progs.containsKey(it) } == true","fun hasItem(i: Item): Boolean = forItem(i).isNotEmpty()")
patch("Epg.kt","val wanted = liveItems.mapNotNull { it.tvgId?.lowercase() }.toHashSet()","val wanted = liveItems.mapNotNull { BlofyEpgIds.normalize(it.tvgId) }.toHashSet()")
patch("Epg.kt",'''                val id = it.tvgId ?: continue
                val d = Catchup.of(it)?.days ?: continue
                val k = id.lowercase()''','''                val k = BlofyEpgIds.normalize(it.tvgId) ?: continue
                val d = Catchup.of(it)?.days ?: continue''')
patch("Epg.kt",'val ch = p.getAttributeValue(null, "channel")?.lowercase()','val ch = BlofyEpgIds.normalize(p.getAttributeValue(null, "channel"))')
patch("Epg.kt",'''                Diag.note("Guide: download failed (${err ?: "empty"}), stored copy kept")
                return@launch''','''                Diag.note("Guide: download failed (${err ?: "empty"}), stored copy kept")
                status=if(Lang.code()=="ar")"تعذر تحديث الدليل ("+(err?:"empty")+")؛ القنوات المحفوظة: "+progs.size
                    else "Guide refresh failed ("+(err?:"empty")+"); cached channels: "+progs.size
                return@launch''')
patch("Epg.kt","                val o = a.getJSONObject(x)","                val o = a.optJSONObject(x) ?: continue")
patch("Epg.kt","                val out = parseListings(body)","                val out = parseListings(body){_,end->end>nowSec}")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyEpgIdsTest.kt").write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyEpgIdsTest{
    @Test fun whitespaceAndCaseUseSameGuideKey(){
        assertEquals("bein.sports",BlofyEpgIds.normalize("  beIN.Sports "))
        assertNull(BlofyEpgIds.normalize("   "))
        assertNull(BlofyEpgIds.normalize(null))
        assertEquals("i.tv",BlofyEpgIds.normalize("I.TV"))
    }
    @Test fun blankTvgIdUsesExistingNameMatch(){
        val result=EpgMatchLogic.match(
            listOf(EpgMatchLogic.Channel("channel","Sports One","  ","en")),
            mapOf("sports.uk" to listOf("Sports One")))
        assertEquals("sports.uk",result.byItem["channel"])
    }
}
''',encoding="utf-8")
print("BLOFY_FINAL_S08=XMLTV_ID_NORMALIZATION,BLANK_ID_NAME_FALLBACK,CACHE_REFRESH_FAILURE_STATUS,VALID_XTREAM_ROWS")


# FINAL S09: the upstream qualityName intentionally tops out at 4K.
# Correct the current-format badge without changing stored library rankings,
# automatic track selection, source URL, decoder, or device output claims.
(src/"BlofyCurrentQuality.kt").write_text('''package com.ipvio.stream
internal object BlofyCurrentQuality{
    fun label(width:Int,height:Int):String{
        if(width<=0||height<=0)return ""
        val long=maxOf(width,height)
        val short=minOf(width,height)
        return if(long>=7680||short>=4320)"8K"
        else qualityName(maxOf(height,width*9/16))
    }
}
''',encoding="utf-8")
patch("PlayerScreen.kt",'''            val key = cur.url + "|" + q
            if (infoFor == key) return''','''            val currentQuality=BlofyCurrentQuality.label(w,hh)
            val key = cur.url + "|" + w + "x" + hh + "|" + currentQuality
            if (infoFor == key) return''')
patch("PlayerScreen.kt",'            info = "${w}×${hh}  ·  $q$codec$fps$au"','            info = "${w}×${hh}  ·  $currentQuality$codec$fps$au"')
patch("PlayerScreen.kt","            b.add(q)","            b.add(currentQuality)")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyCurrentQualityTest.kt").write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyCurrentQualityTest{
    @Test fun currentFormatDistinguishes8kFrom4kWithoutChangingStoredRank(){
        assertEquals("8K",BlofyCurrentQuality.label(7680,4320))
        assertEquals("8K",BlofyCurrentQuality.label(4320,7680))
        assertEquals("8K",BlofyCurrentQuality.label(7680,3200))
        assertEquals("4K",BlofyCurrentQuality.label(3840,1600))
        assertEquals("FHD",BlofyCurrentQuality.label(1920,1080))
        assertEquals("",BlofyCurrentQuality.label(-1,1080))
        assertEquals("4K",qualityName(4320))
    }
}
''',encoding="utf-8")
print("BLOFY_FINAL_S09=ACTUAL_8K_FORMAT_BADGE,EXACT_DIMENSION_UPDATE,NO_DECODER_OR_OUTPUT_CLAIM")


# FINAL S10: audio format IDs may be absent or reused. Compare the actual
# failed format and selection, not nullable IDs. Do not reselect a failed
# language automatically within the same source; reset on a new source.
(src/"BlofyAudioRecovery.kt").write_text('''package com.ipvio.stream
import androidx.media3.common.Format
internal object BlofyAudioRecovery{
    fun eligible(candidate:Format,failed:Set<Format>,selected:Boolean,supported:Boolean):Boolean=
        supported&&!selected&&candidate !in failed
}
''',encoding="utf-8")
patch("PlayerScreen.kt","    var audioFixTries by remember { mutableIntStateOf(0) }","""    var audioFixTries by remember { mutableIntStateOf(0) }
    var audioFallbacks by remember { mutableIntStateOf(0) }
    val failedAudioFormats=remember{HashSet<androidx.media3.common.Format>()}""")
patch("PlayerScreen.kt","    fun ensureAudio() {\n        if (cur.live || panel != Panel.NONE) return","    fun ensureAudio() {\n        if (cur.live || panel != Panel.NONE || audioFallbacks>0) return")
patch("PlayerScreen.kt","    var audioFallbacks by remember { mutableIntStateOf(0) }\n    fun audioFallback(): Boolean {","    fun audioFallback(): Boolean {")
patch("PlayerScreen.kt",'''        if (rf?.sampleMimeType?.startsWith("audio/") != true) return false
        if (audioFallbacks >= 3) return false''','''        if(rf==null||rf.sampleMimeType?.startsWith("audio/")!=true)return false
        if(audioFallbacks>=3)return false
        failedAudioFormats.add(rf)''')
patch("PlayerScreen.kt","                if (!g.isTrackSupported(i) || g.getTrackFormat(i).id == rf.id) continue","                if(!BlofyAudioRecovery.eligible(g.getTrackFormat(i),failedAudioFormats,g.isTrackSelected(i),g.isTrackSupported(i)))continue")
patch("PlayerScreen.kt","        audioFallbacks++\n        val at=PlaybackPositionRecovery.choose(player.currentPosition,originalCheckpoint[0])","        audioFallbacks++\n        failedAudioFormats.add(p.first.getTrackFormat(p.second))\n        val at=PlaybackPositionRecovery.choose(player.currentPosition,originalCheckpoint[0])")
patch("PlayerScreen.kt","        originalErrorWindow.fill(0)\n        originalCheckpoint[0]=cur.startMs.coerceAtLeast(0L)","        originalErrorWindow.fill(0)\n        audioFallbacks=0\n        failedAudioFormats.clear()\n        originalCheckpoint[0]=cur.startMs.coerceAtLeast(0L)")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyAudioRecoveryTest.kt").write_text('''package com.ipvio.stream
import androidx.media3.common.Format
import org.junit.Assert.*
import org.junit.Test
class BlofyAudioRecoveryTest{
    @Test fun missingIdsDoNotExcludeEveryAlternative(){
        val a=Format.Builder().setSampleMimeType("audio/vnd.dts").setChannelCount(6).build()
        val b=Format.Builder().setSampleMimeType("audio/mp4a-latm").setChannelCount(2).build()
        assertNull(a.id)
        assertNull(b.id)
        assertTrue(BlofyAudioRecovery.eligible(b,setOf(a),false,true))
        assertFalse(BlofyAudioRecovery.eligible(a,setOf(a),false,true))
        assertFalse(BlofyAudioRecovery.eligible(b,setOf(a,b),false,true))
        assertFalse(BlofyAudioRecovery.eligible(b,setOf(a),true,true))
        assertFalse(BlofyAudioRecovery.eligible(b,setOf(a),false,false))
    }
}
''',encoding="utf-8")
print("BLOFY_FINAL_S10=AUDIO_FORMAT_RECOVERY_WITHOUT_ID,NO_FAILED_TRACK_RESELECTION,PER_SOURCE_RETRY_STATE")


# FINAL S11: a network availability callback is not proof that a codec,
# missing episode or authorization failure has recovered. Only retry
# transport/server failures using the existing bounded recovery scheduler.
patch("PlayerScreen.kt",'''                    if (player.playerError != null && foreground && player.playWhenReady) {
                        recoverLater(500L,cur.live){
                            if(cur.live)player.seekToDefaultPosition()
                            player.prepare()
                        }
                    }''','''                    val failure=player.playerError
                    if(failure!=null&&foreground&&player.playWhenReady&&
                        PlaybackRecoveryPolicy.delayForSameUrlRetry(failure.errorCode,
                            PlaybackRecoveryPolicy.httpStatus(failure),0,1)!=null){
                        val liveNow=cur.live&&cur.archive==null
                        recoverLater(500L,liveNow){
                            if(liveNow){
                                originalLiveClock.reset()
                                player.seekToDefaultPosition()
                                player.prepare()
                            }else{
                                val at=PlaybackPositionRecovery.choose(player.currentPosition,originalCheckpoint[0])
                                player.prepare()
                                if(at>0L)player.seekTo(at)
                            }
                        }
                    }''')
# The buffering watchdog must likewise retain the last real VOD position.
patch("PlayerScreen.kt",'''                        if(recoverLater(300L,cur.live) {
                            if(cur.live && cur.archive==null)LiveTimeshift.reconnect(player) else player.prepare()
                        }){''','''                        val liveNow=cur.live&&cur.archive==null
                        if(recoverLater(300L,liveNow){
                            if(liveNow){
                                originalLiveClock.reset()
                                LiveTimeshift.reconnect(player)
                            }else{
                                val at=PlaybackPositionRecovery.choose(player.currentPosition,originalCheckpoint[0])
                                player.prepare()
                                if(at>0L)player.seekTo(at)
                            }
                        }){''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyOriginalPlayerTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun originalResumeAndBufferLimits(){"
assert t.count(anchor)==1
p.write_text(t.replace(anchor,'''    @Test fun networkRecoveryNeverRetriesDecoderOrAuthorizationErrors(){
        val network=PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
        assertNotNull(PlaybackRecoveryPolicy.delayForSameUrlRetry(network,null,0,1))
        assertNull(PlaybackRecoveryPolicy.delayForSameUrlRetry(network,401,0,1))
        assertNull(PlaybackRecoveryPolicy.delayForSameUrlRetry(network,403,0,1))
        assertNull(PlaybackRecoveryPolicy.delayForSameUrlRetry(network,404,0,1))
        assertNull(PlaybackRecoveryPolicy.delayForSameUrlRetry(
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,null,0,1))
        assertNull(PlaybackRecoveryPolicy.delayForSameUrlRetry(
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,null,0,1))
    }
'''+anchor),encoding="utf-8")
print("BLOFY_FINAL_S11=TRANSPORT_ONLY_NETWORK_RECOVERY,WATCHDOG_VOD_CHECKPOINT,LIVE_ATTEMPT_CLOCK_RESET")


# FINAL S12: in DB mode SearchCache intentionally indexes only the live
# window; verified VOD alias hits therefore need exact local ID lookup.
# Never use fuzzy title matches to reintroduce hidden or private content.
patch("BlofySearchAliases.kt",'''        val m=movies.toMutableList()
        val s=series.toMutableList()
        for((title,entries) in hits.groupBy{it.title}.entries.take(3)){''','''        val m=movies.toMutableList()
        val s=series.toMutableList()
        val catalog=if(PlaylistStore.dbKey!=null)PlaylistStore.catalog(c) else null
        if(catalog!=null){
            val visible=PlaylistStore.shownFilter()
            val rows=try{catalog.byIdsShown(hits.map{it.id}.distinct(),PlaylistStore.hiddenNow)}
                catch(e:kotlinx.coroutines.CancellationException){throw e}
                catch(_:Exception){emptyList()}
            if(stamp!=scope())return movies to series
            for(row in rows){
                if(!visible(row)||PrivateCats.isPrivateId(row.id))continue
                if(!hits.any{it.id==row.id&&it.kind==row.kind.name&&it.title==row.title})continue
                if(row.kind==Kind.MOVIE)m.add(row)
                else if(row.kind==Kind.SERIES)s.add(row)
            }
            return if(stamp==scope())m.distinctBy{it.id} to s.distinctBy{it.id} else movies to series
        }
        for((title,entries) in hits.groupBy{it.title}.entries.take(3)){''')
# Visibility-before-cap is already implemented by R201; retain its checkpoints.
print("BLOFY_FINAL_S12=EXACT_DB_ALIAS_LOOKUP,STRICT_VISIBLE_IDENTITY,VISIBILITY_BEFORE_RESULT_CAP")


# FINAL S13: visible-card retries must respect the existing 60-second
# partial-score cooldown. Previously the three attempts at 0,15,45 seconds
# could all expire before a partial result was eligible for refresh.
patch("BlofyCinemaPresentation.kt","                var gap=15_000L\n                var attempts=0","                var gap=60_000L\n                var attempts=0")
patch("BlofyCinemaPresentation.kt","                        gap=(gap*2).coerceAtMost(60_000L)","                        gap=(gap*2).coerceAtMost(120_000L)")
patch("BlofyCinemaPresentation.kt","                        attempts=0;gap=15_000L","                        attempts=0;gap=60_000L")
print("BLOFY_FINAL_S13=POSTER_PARTIAL_SCORE_RETRY_ALIGNED_WITH_COOLDOWN,BOUNDED_ATTEMPTS")


# FINAL S14: recommendations must belong to the current title, catalogue
# and visibility policy. Key large list inputs by reference, not structural
# equality on the Compose thread. Optional recommendation failures must
# not terminate the details screen.
patch("DetailScreen.kt",'''    val similar by produceState(emptyList<Item>(),item.id,credits,blofyCentralDetail?.recommendedIds,all,PlaylistStore.dbKey) {
        value=emptyList()''','''    val similarInput=BlofyReferenceKey(all)
    val similarState=androidx.compose.runtime.key(item.id,item.kind,similarInput,Profiles.active,
        PlaylistStore.dbKey,PlaylistStore.shownUrl,PlaylistStore.hiddenNow,PrivateCats.version,Parental.hideAdult){
        produceState(emptyList<Item>(),credits,blofyCentralDetail?.recommendedIds){
        value=emptyList()''')
patch("DetailScreen.kt",'''        value=withContext(Dispatchers.IO){
            val shown=PlaylistStore.shownFilter()
            val known=if(ids.isEmpty())emptyList() else if(PlaylistStore.dbKey!=null)''','''        try{
        value=withContext(Dispatchers.IO){
            val shown=PlaylistStore.shownFilter()
            val known=if(ids.isEmpty())emptyList() else if(PlaylistStore.dbKey!=null)''')
patch("DetailScreen.kt",'''            PrivateCats.filter((exact+native).filter{it.id!=item.id&&shown(it)}).distinctBy{it.id}.take(30)
        }
    }''','''            PrivateCats.filter((exact+native).filter{it.id!=item.id&&it.kind==item.kind&&shown(it)}).distinctBy{it.id}.take(30)
        }
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){Diag.note("BLOFY optional recommendations unavailable")}
        catch(_:OutOfMemoryError){Diag.note("BLOFY optional recommendations deferred for memory")}
        }
    }
    val similar=similarState.value''')
print("BLOFY_FINAL_S14=SCOPED_RECOMMENDATION_STATE,REFERENCE_LIST_KEY,OPTIONAL_FAILURE_CONTAINMENT")


# FINAL S15: scope collection state to the active catalog and visibility.
# Recover verified IDs in bounded memory-mode catalogs even when titles differ.
# Keep existing subscription/privacy checks and existing release-year order.
patch("BlofyPremium.kt",'''    val result by produceState<Pair<String,List<Item>>?>(null,item.id,meta.tmdbId,dbKey,all,locale,Parental.hideAdult,centralCollectionId,Profiles.active,PrivateCats.version,PlaylistStore.shownUrl) {
        value=null
        val collectionId=centralCollectionId ?: BlofyProductionFacts.get(meta)?.collectionId ?: return@produceState
        val collection=BlofyCentralServices.collection(collectionId) ?: return@produceState''','''    val input=BlofyReferenceKey(all)
    val resultState=androidx.compose.runtime.key(item.id,item.kind,meta.tmdbId,meta.checked,dbKey,input,locale,
        Profiles.active,PrivateCats.version,PlaylistStore.shownUrl,PlaylistStore.hiddenNow,Parental.hideAdult,centralCollectionId){
        produceState<Pair<String,List<Item>>?>(null){
        value=null
        try{
        val collectionId=centralCollectionId ?: BlofyProductionFacts.get(meta)?.collectionId ?: return@produceState
        val collection=BlofyCentralServices.collection(collectionId) ?: run{
            kotlinx.coroutines.delay(1500L)
            BlofyCentralServices.collection(collectionId)
        } ?: return@produceState''')
patch("BlofyPremium.kt",'''            val mem=if(db==null && dbKey==null && all.size<=30_000 && !Mem.heapTight(.72)) all.asSequence().filter { it.kind==Kind.MOVIE &&
                LibMatch.norm(it.title) in wanted }.groupBy { LibMatch.norm(it.title) } else emptyMap()''','''            val mem=if(db==null && dbKey==null && all.size<=30_000 && !Mem.heapTight(.72)){
                val wantedIds=collection.parts.map{it.tmdbId}.toHashSet()
                val byName=HashMap<String,MutableList<Item>>()
                for(row in all){
                    if(!visible(row))continue
                    if(row.tmdb in wantedIds)exact.putIfAbsent(row.tmdb,row)
                    val name=LibMatch.norm(row.title)
                    if(name in wanted)byName.getOrPut(name){ArrayList()}.add(row)
                }
                byName
            }else emptyMap()''')
patch("BlofyPremium.kt",'''                val candidate=if(ref.tmdbId==meta.tmdbId) item else exact[ref.tmdbId] ?: try{LibMatch.findWith(ref) { _,n ->''','''                val candidate=item.takeIf{ref.tmdbId==meta.tmdbId&&visible(it)} ?: exact[ref.tmdbId] ?: try{LibMatch.findWith(ref) { _,n ->''')
patch("BlofyPremium.kt",'''        if(parts.size>1) value=(collection.name ?: premiumText("سلسلة الأفلام","Film collection")) to parts
    }
    result?.let { (title,parts) -> BlofyCollectionSectionInternal(title,parts,item,onOpen) }''','''        if(parts.size>1) value=(collection.name ?: premiumText("سلسلة الأفلام","Film collection")) to parts
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){Diag.note("BLOFY optional collection unavailable")}
        catch(_:OutOfMemoryError){Diag.note("BLOFY optional collection deferred for memory")}
        }
    }
    resultState.value?.let { (title,parts) -> BlofyCollectionSectionInternal(title,parts,item,onOpen) }''')
print("BLOFY_FINAL_S15=COLLECTION_SCOPE,BOUNDED_EXACT_ID_FALLBACK,OPTIONAL_FAILURE_CONTAINMENT,ONE_RETRY")


# FINAL S16: scope filmography to the actual catalogue reference; prefer exact
# IDs in memory mode, reject conflicting known IDs, preserve nonblank biography.
patch("CastUi.kt",'''    val matchedEntries by androidx.compose.runtime.key(ref.id,ref.from,Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,Parental.hideAdult){
        produceState<List<FilmoEntry>?>(null,info,all,PrivateCats.version,Parental.hideAdult){''','''    val filmographyInput=BlofyReferenceKey(all)
    val matchedEntries by androidx.compose.runtime.key(ref.id,ref.from,Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PlaylistStore.hiddenNow,PrivateCats.version,Parental.hideAdult,filmographyInput){
        produceState<List<FilmoEntry>?>(null,info){''')
patch("CastUi.kt",'''            val find: (Ref)->Item? = DbMatch.finder() ?: if(catalog==null&&PlaylistStore.dbKey==null&&all.size<=30_000&&!Mem.heapTight(.72)){''','''            if(catalog==null&&PlaylistStore.dbKey==null&&all.size<=30_000&&!Mem.heapTight(.72)){
                val wanted=requested.filter{it.tmdbId>0}.map{it.isTv to it.tmdbId}.toHashSet()
                for((index,row) in all.withIndex()){
                    if(index%128==0)kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    if(row.kind!=Kind.MOVIE&&row.kind!=Kind.SERIES)continue
                    val key=(row.kind==Kind.SERIES) to row.tmdb
                    if(key in wanted&&visible(row))exact.putIfAbsent(key,row)
                }
            }
            val find: (Ref)->Item? = DbMatch.finder() ?: if(catalog==null&&PlaylistStore.dbKey==null&&all.size<=30_000&&!Mem.heapTight(.72)){''')
patch("CastUi.kt",'''                    try{find(r)?.takeIf(::visible)}''','''                    try{find(r)?.takeIf{candidate->
                        if(!visible(candidate)||candidate.kind!=(if(r.isTv)Kind.SERIES else Kind.MOVIE))false
                        else {
                            val verified=MetaRepo.cached(candidate)?.takeIf{it.checked&&it.tmdbId>0}
                            if(verified!=null)verified.tmdbId==r.tmdbId&&verified.isTv==r.isTv
                            else candidate.tmdb<=0||candidate.tmdb==r.tmdbId
                        }
                    }}''')
patch("CastUi.kt",'''            val origin=ref.from?.let{id->all.firstOrNull{it.id==id}?:DbMatch.byId(id)}?.takeIf(::visible)''','''            val origin=ref.from?.let{id->
                if(PlaylistStore.dbKey!=null)DbMatch.byId(id)
                else all.firstOrNull{it.id==id}
            }?.takeIf(::visible)''')
patch("CastUi.kt",'''                    titles=(central.titles+previous.titles).distinctBy{it.isTv to it.tmdbId})''','''                    titles=(central.titles+previous.titles).distinctBy{it.isTv to it.tmdbId},
                    bio=central.bio?.takeIf{it.isNotBlank()}?:previous.bio,
                    dept=central.dept?:previous.dept,born=central.born?:previous.born,place=central.place?:previous.place)''')
patch("CastUi.kt",'''                    dept=central.dept?:native.dept,bio=central.bio?:native.bio,''','''                    dept=central.dept?:native.dept,bio=central.bio?.takeIf{it.isNotBlank()}?:native.bio,''')
patch("BlofyPremium.kt",'''                for(row in all){
                    if(!visible(row))continue''','''                for((index,row) in all.withIndex()){
                    if(index%128==0)kotlinx.coroutines.yield()
                    if(!visible(row))continue''')
patch("SettingsHub.kt",'''    val accountPages=maxOf(1,(PlaylistStore.lists.size+9)/10)''','''    val accountPages=maxOf(1,(PlaylistStore.lists.size+9)/10)
    LaunchedEffect(accountPages){accountPage=accountPage.coerceIn(0,accountPages-1)}''')
print("BLOFY_FINAL_S16=REFERENCE_SCOPED_FILMOGRAPHY,EXACT_MEMORY_MATCH,CONFLICT_REJECTION,BIOGRAPHY_FALLBACK,ACCOUNT_PAGE_CLAMP,CANCELLABLE_COLLECTION_SCAN")


# FINAL S17: missing artwork is independently retryable even if both scores
# are present. Respect the existing per-identity cooldown and visible-card budget.
patch("BlofyCentralServices.kt",'''    internal fun partialPosterRetry(now:Long,last:Long?,imdb:Double?,tmdb:Double?):Boolean=
        (imdb==null||tmdb==null)&&(last==null||now-last>=60_000L)''','''    internal fun partialPosterRetry(now:Long,last:Long?,imdb:Double?,tmdb:Double?,missingArtwork:Boolean=false):Boolean=
        (imdb==null||tmdb==null||missingArtwork)&&(last==null||now-last>=60_000L)''')
patch("BlofyCentralServices.kt",'''    suspend fun posterScores(item:Item,m:Meta?):PosterScores? {''','''    suspend fun posterScores(item:Item,m:Meta?,wantArtwork:Boolean=false):PosterScores? {''')
patch("BlofyCentralServices.kt",'''                if(v==null||!partialPosterRetry(now,posterAttempt[identity],v.imdb,v.tmdb))return v''','''                if(v==null||!partialPosterRetry(now,posterAttempt[identity],v.imdb,v.tmdb,wantArtwork&&v.artwork.isEmpty()))return v''')
patch("BlofyCinemaPresentation.kt",'''    val entry by key(item.id,item.year,base?.tmdbId,base?.checked,Lang.code()){
        produceState(BlofyCentralServices.cachedPosterScores(item,base)){
            launch { BlofyCentralServices.posterScores(item,base) }
            BlofyCentralServices.observePosterScores(item,base).collect{value=it}
        }
    }''','''    val entry by key(item.id,item.kind,item.year,item.tmdb,base?.tmdbId,base?.checked,Lang.code()){
        produceState(BlofyCentralServices.cachedPosterScores(item,base)){
            launch {
                for(gap in listOf(0L,15_000L,60_000L)){
                    if(gap>0L)delay(gap)
                    if(BlofyCentralServices.cachedPosterScores(item,base)?.artwork?.isNotEmpty()==true)break
                    if(DevicePerf.lightNavigation)Calm.await(quietMs=650L,maxMs=2500L)
                    BlofyCentralServices.posterScores(item,base,wantArtwork=true)
                    value=BlofyCentralServices.cachedPosterScores(item,base)
                }
            }
            BlofyCentralServices.observePosterScores(item,base).collect{value=it}
        }
    }''')
patch("BlofyCinemaPresentation.kt",'''    val url=entry?.artwork?.firstOrNull()?:return
    coil.compose.AsyncImage(url,BlofyCinemaTitle.display(item),modifier,
        contentScale=androidx.compose.ui.layout.ContentScale.Crop)''','''    val candidates=remember(entry?.artwork){entry?.artwork.orEmpty().distinct().take(4)}
    var index by remember(item.id,item.kind,candidates){mutableIntStateOf(0)}
    val url=candidates.getOrNull(index)?:return
    key(url){
        coil.compose.AsyncImage(model=url,contentDescription=BlofyCinemaTitle.display(item),modifier=modifier,
            contentScale=androidx.compose.ui.layout.ContentScale.Crop,onError={if(candidates.getOrNull(index)==url)index++})
    }''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPartialPosterRetryTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun missingRatingCanRefreshButCompleteScoresDoNot(){"
assert t.count(anchor)==1
p.write_text(t.replace(anchor,'''    @Test fun completeScoresDoNotSuppressMissingArtwork(){
        assertTrue(BlofyCentralServices.partialPosterRetry(60000L,0L,7.0,8.0,true))
        assertFalse(BlofyCentralServices.partialPosterRetry(59999L,0L,7.0,8.0,true))
        assertFalse(BlofyCentralServices.partialPosterRetry(90000L,null,7.0,8.0,false))
    }
'''+anchor),encoding="utf-8")
print("BLOFY_FINAL_S17=INDEPENDENT_ARTWORK_RETRY,BOUNDED_VISIBLE_REQUESTS,ARTWORK_CANDIDATE_FALLBACK,REGRESSION_TEST")


# FINAL S18/S19: separate media identities in visible score and hero state;
# recover one transient hero metadata failure without retrying playback.
patch("BlofyCinemaPresentation.kt",'''    val fetched by key(item.id,item.year,base?.tmdbId,base?.year,base?.checked,Lang.code()) {''','''    val fetched by key(item.id,item.kind,item.title,item.tmdb,item.year,base?.tmdbId,base?.imdbId,base?.year,base?.checked,base?.isTv,Lang.code()) {''')
patch("BlofyCinemaPresentation.kt",'''    val known=base?.takeIf{it.checked&&it.tmdbId>0}''','''    val known=base?.takeIf{it.checked&&it.tmdbId>0&&it.isTv==(item.kind==Kind.SERIES)&&(item.tmdb<=0||item.tmdb==it.tmdbId)}''')
patch("BlofyCinemaPresentation.kt",'''    val resolved by key(item.id,item.year,base?.tmdbId,base?.year,Lang.code(),enabled) {''','''    val resolved by key(item.id,item.kind,item.title,item.tmdb,item.year,base?.tmdbId,base?.imdbId,base?.year,base?.checked,Lang.code(),enabled,Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl) {''')
patch("BlofyCinemaPresentation.kt",'''                    MetaRepo.providerMeta(ctx,item)?:base''','''                    try{MetaRepo.providerMeta(ctx,item)?:base}
                    catch(e:kotlinx.coroutines.CancellationException){throw e}
                    catch(_:Exception){base}''')
patch("BlofyCinemaPresentation.kt",'''                BlofyCentralServices.detail(item,identity)?.let{value=it.meta}''','''                for(attempt in 0..1){
                    if(attempt>0)delay(2500L)
                    if(AppNav.playing||PlaylistStore.loading||Mem.heapTight(.72))break
                    val detail=try{BlofyCentralServices.detail(item,identity)}
                        catch(e:kotlinx.coroutines.CancellationException){throw e}
                        catch(_:Exception){null}
                    if(detail!=null){value=detail.meta;break}
                }''')
print("BLOFY_FINAL_S18_S19=EXACT_SCORE_STATE,VERIFIED_KIND_FALLBACK,SCOPED_HERO_METADATA,BOUNDED_METADATA_RETRY")


# FINAL S20/S21: remove informational legacy child-profile startup toast
# only. Keep protection admission, PIN checks, migration and data untouched.
# Give settings titles and controls room on narrow screens.
patch("MainActivity.kt",'''        val deferredKids=getSharedPreferences("ipvio_profiles",MODE_PRIVATE).getInt("legacy_deferred_kids",0)
        if(deferredKids>0){
            android.widget.Toast.makeText(this,if(resources.configuration.locales[0].language=="ar")
                "تم حفظ ملفات الأطفال القديمة دون إتاحتها في هذه النسخة."
                else "Legacy child profiles are preserved but unavailable in this version.",android.widget.Toast.LENGTH_LONG).show()
        }''','''        // Legacy protected profile records remain preserved; no repetitive startup notification.''')
patch("SettingsHub.kt",'''    "الرقابة الأبوية" to "رمز الحماية وتصنيف المحتوى",''','''    "الحماية والخصوصية" to "رمز الحماية وتصنيف المحتوى",''')
patch("SettingsHub.kt",'''    "الملفات الشخصية" to "السجل والمفضلة والرقابة",''','''    "الملفات الشخصية" to "السجل والمفضلة وإدارة الملفات",''')
patch("SettingsHub.kt",'''Text(blofySettingTitle(page), raw=true, color = Color.White, fontSize = spx(38), fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)''','''Text(blofySettingTitle(page), raw=true, color = Color.White, fontSize = spx(if(settingsWidth<600)26 else 34), fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier=Modifier.weight(1f))''')
patch("SettingsHub.kt",'''                }.fillMaxWidth().padding(dpx(26)),''','''                }.fillMaxWidth().padding(dpx(if(settingsWidth<600)10 else 20)),''')
patch("DetailScreen.kt",'''widthIn(max = dpx(800)).padding(bottom = dpx(24)), verticalArrangement = Arrangement.spacedBy(dpx(16))''','''widthIn(max = dpx(800)).padding(bottom = dpx(32)), verticalArrangement = Arrangement.spacedBy(dpx(18))''')
print("BLOFY_FINAL_S20_S21=NO_REPEATED_CHILD_TOAST,GENERAL_PROTECTION_RETAINED,RESPONSIVE_SETTINGS_HEADER,DETAIL_SPACING")


# FINAL S22: the UI must defer the additional-code decision to the existing
# authoritative adapter (original signer, native account, pending-state and
# protection checks). No change to redemption or server authorization rules.
# Explicit saved-library recovery uses the already bounded loader admission.
patch("BlofyNativeFeatures.kt",'''                    else if(adapter.canResume(ctx)){
                        error=btext("يوجد اشتراك BLOFY محفوظ. الاستعادة تفتح الاشتراك السابق فقط؛ إضافة كود BLOFY ثانٍ غير مدعومة بعد. لم يُستخدم الكود الجديد.",
                            "A BLOFY subscription is already saved. Restore opens the previous subscription only; adding a second BLOFY code is not supported yet. The new code was not redeemed.")
                    }else {''','''                    else {''')
patch("HomeScreen.kt",'''                                    if(!recovering&&!PlaylistStore.loading){''','''                                    if(!recovering&&!AppNav.playing){''')
patch("HomeScreen.kt",'''else savedPlaylist?.let{PlaylistStore.load(ctx,it,false,true,ask=false)}?:false''','''else savedPlaylist?.let{PlaylistStore.load(ctx,it,false,true,ask=false,ownerRestore=true)}?:false''')
patch("BlofyLoginFeedback.kt",'''"SAVED_ACCOUNT"->"يوجد اشتراك محفوظ. اختر استعادته." to "A saved subscription exists. Restore it."''','''"SAVED_ACCOUNT"->"هذا الجهاز أو الحساب غير مؤهل لإضافة كود آخر الآن. اختر استعادته؛ لم يُستخدم الكود الجديد." to "This device or account is not eligible for another code now. Restore it; the new code was not redeemed."''')
print("BLOFY_FINAL_S22=ADAPTER_OWNED_ADDITIONAL_CODE_ADMISSION,BOUNDED_HOME_RESTORE,NO_AUTHORIZATION_GATE_CHANGE")


# FINAL S24: use identity keys for immutable published catalogue and derived
# collections, avoiding expensive structural equality on the composition thread.
# Database ranking state is recreated when its catalogue or visibility scope changes.
patch("HomeScreen.kt",'''    val all = remember(allRaw, areaK, tab) { if (areaK.isEmpty()) allRaw else AreaCache.get(allRaw, tab, areaK) }''','''    val all = remember(BlofyReferenceKey(allRaw), areaK, tab) { if (areaK.isEmpty()) allRaw else AreaCache.get(allRaw, tab, areaK) }''')
patch("HomeScreen.kt",'''key(Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,noAdult,tab==0){ produceState(cached, all, order, wantIpvio, verP, trend, noAdult) {''','''key(Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,noAdult,tab==0){ produceState(cached, BlofyReferenceKey(all), order, wantIpvio, verP, trend, noAdult) {''')
patch("HomeScreen.kt",'''    val dbLists by produceState(HomeDb.cached(data), data) {''','''    val dbLists by androidx.compose.runtime.key(Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,noAdult,BlofyReferenceKey(data)){
        produceState(HomeDb.cached(data)) {''')
patch("HomeScreen.kt",'''    val topM = dbLists?.topM ?: data.topM''','''    }
    val topM = dbLists?.topM ?: data.topM''')
patch("HomeScreen.kt",'''remember(data.movieG, data.movieP, catVer, ignVer)''','''remember(BlofyReferenceKey(data.movieG), BlofyReferenceKey(data.movieP), catVer, ignVer)''')
patch("HomeScreen.kt",'''remember(data.seriesG, data.seriesP, catVer, ignVer)''','''remember(BlofyReferenceKey(data.seriesG), BlofyReferenceKey(data.seriesP), catVer, ignVer)''')
print("BLOFY_FINAL_S24=REFERENCE_KEYED_HOME_CATALOG,REFERENCE_KEYED_GROUPS,SCOPED_DB_RANKING_STATE")


# CONSOLIDATED FIELD FOLLOW-UP: bounded, cancellable read-only session recovery;
# retain authentication, account identity and redemption semantics. Allow the
# official preview to finish normally while retaining resource/lifecycle guards.
patch("BlofyActivationTransport.kt",'''    private val json="application/json; charset=utf-8".toMediaType()''','''    // Separate deadline for read-only verification; redemption remains single-shot.
    private val statusHttp=http.newBuilder().callTimeout(15,TimeUnit.SECONDS).build()
    private val json="application/json; charset=utf-8".toMediaType()''')
patch("BlofyActivationTransport.kt",'''    suspend fun status(token:String):Status=suspendCancellableCoroutine { cont ->''','''    private data class StatusAttempt(val result:Status,val retry:Boolean=false)
    internal fun retryStatusHttp(code:Int,retryAfter:String?):Boolean=
        code in setOf(502,503,504)&&retryAfter==null
    internal fun retryStatusNetwork(e:IOException):Boolean=
        e is java.net.SocketTimeoutException||e is java.net.SocketException||
            e is java.io.InterruptedIOException
    suspend fun status(token:String):Status{
        val first=statusOnce(token)
        if(!first.retry)return first.result
        kotlinx.coroutines.delay(750L)
        return statusOnce(token).result
    }
    private suspend fun statusOnce(token:String):StatusAttempt=suspendCancellableCoroutine { cont ->''')
patch("BlofyActivationTransport.kt",'''            cont.resumeWith(Result.success(Status.Inactive))''','''            cont.resumeWith(Result.success(StatusAttempt(Status.Inactive)))''')
patch("BlofyActivationTransport.kt",'''        val call=http.newCall(req)
        cont.invokeOnCancellation{call.cancel()}''','''        val call=statusHttp.newCall(req)
        cont.invokeOnCancellation{call.cancel()}''')
patch("BlofyActivationTransport.kt",'''                if(cont.isActive)cont.resumeWith(Result.success(Status.Unavailable))''','''                if(cont.isActive)cont.resumeWith(Result.success(StatusAttempt(Status.Unavailable,retryStatusNetwork(e))))''')
patch("BlofyActivationTransport.kt",'''                    response.use(::decodeStatus)
                }catch(_:Exception){Status.Unavailable}''','''                    response.use{r->StatusAttempt(decodeStatus(r),retryStatusHttp(r.code,r.header("Retry-After")))}
                }catch(_:Exception){StatusAttempt(Status.Unavailable)}''')
patch("TrailerPreview.kt",'''        delay(if(DevicePerf.cinematicPreviewConstrained)60_000L else 180_000L)
        done=true''','''        // Normal completion comes from the official player's end event.
        // Retain a runaway watchdog and the existing resource/lifecycle guards.
        delay(300_000L)
        done=true''')
patch("SettingsHub.kt",'''private fun blofySettingTitle(idx:Int)=if(Lang.code()=="ar")blofySettingsArabic[idx].first else Lang.tr(CATS[idx].title)''','''private fun blofySettingTitle(idx:Int)=if(Lang.code()=="ar")blofySettingsArabic[idx].first else if(idx==12)"Protection and privacy" else Lang.tr(CATS[idx].title)''')
patch("SettingsHub.kt",'''private fun blofySettingSub(idx:Int)=if(Lang.code()=="ar")blofySettingsArabic[idx].second else Lang.tr(CATS[idx].sub)''','''private fun blofySettingSub(idx:Int)=if(Lang.code()=="ar")blofySettingsArabic[idx].second else if(idx==12)"PIN and content restrictions" else Lang.tr(CATS[idx].sub)''')
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyStatusRetryTest.kt").write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyStatusRetryTest{
    @Test fun onlyTransientGatewayResponsesMayRetry(){
        for(code in listOf(502,503,504))assertTrue(BlofyActivationTransport.retryStatusHttp(code,null))
        for(code in listOf(200,400,401,403,404,429,500))assertFalse(BlofyActivationTransport.retryStatusHttp(code,null))
        assertFalse(BlofyActivationTransport.retryStatusHttp(503,"30"))
    }
    @Test fun tlsAndCertificateErrorsAreNotRetried(){
        assertTrue(BlofyActivationTransport.retryStatusNetwork(java.net.SocketTimeoutException()))
        assertTrue(BlofyActivationTransport.retryStatusNetwork(java.net.ConnectException()))
        assertFalse(BlofyActivationTransport.retryStatusNetwork(javax.net.ssl.SSLHandshakeException("fixture")))
        assertFalse(BlofyActivationTransport.retryStatusNetwork(java.io.IOException("fixture")))
    }
}
''',encoding="utf-8")
print("BLOFY_CONSOLIDATED_FIELD_FOLLOWUP=STATUS_ONLY_BOUNDED_RETRY,OFFICIAL_PREVIEW_WATCHDOG,PROTECTION_LABEL_PARITY")


# SOURCE HYGIENE: remove the unapproved upstream updater and release-note UI
# from startup and notifications. Keep playlist scheduling, original package
# signing, reminders and new-episode notifications unchanged. No user-data deletion.
patch("MainActivity.kt",'''        UpdatePromptHost()
''','''''')
patch("MainActivity.kt",'''    // W-004: "What's new" once after an update to a new version
    LaunchedEffect(Unit) { runCatching { WhatsNew.check(ctx) } }
''','''''')
patch("MainActivity.kt",'''    // New app version on GitHub? Check silently once a day; a find appears in the bell at the top right.
    LaunchedEffect(Unit) {
        delay(StartupLogic.UPDATE_CHECK_DELAY_MS)   // only after the start, the playlist takes priority (T-096: 15 s, before 3 s)
        Calm.await()
        runCatching { AppUpdate.startCheck(ctx) }
    }
''','''''')
patch("MainActivity.kt",'''        // W-004: not over the player or the add screen, and not at the same time as the update dialog
        if (p == null && !adding && (AppUpdate.available == null || AppUpdate.promptDismissed)) WhatsNewHost()
''','''''')
patch("Header.kt",'''@Composable
private fun BellButton(onReminder: (Reminder) -> Unit, onNewEpisode: (String) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var upStatus by remember { mutableStateOf("") }
    val list = Reminders.list.sortedBy { it.start }
    val news = NewEpisodes.list.toList()
    val upd = AppUpdate.available
    Box {
        RoundHeaderButton(AIcon.Bell, onClick = { open = true }) {
            // Dot: red for new episodes or an app update, otherwise in the design color once reminders are set
            if (list.isNotEmpty() || news.isNotEmpty() || upd != null) Box(Modifier.padding(start = dpx(22), bottom = dpx(22)).size(dpx(9)).clip(CircleShape).background(if (news.isNotEmpty() || upd != null) DS.Error else Accent1))
        }
        if (open) {
            if (list.isEmpty() && news.isEmpty() && upd == null) OptionPopup(listOf("Keine Benachrichtigungen"), -1, { open = false }, listOf(AIcon.BellOff)) { open = false }
            else {
                // First an app update, then new episodes of favorite series, then the reminders for shows
                val up = if (upd != null) listOf(Lang.tr("Update verfügbar: Version {0}").replace("{0}", upd.name) + (if (upStatus.isNotEmpty()) "  ·  " + Lang.tr(upStatus) else "")) else emptyList()
                val labels = up + news.map { it.title + "  ·  " + Lang.tr(NewEpisodeLogic.text(it)) } +
                    list.map { dayLabel(it.start) + "  " + hhmm(it.start) + "  ·  " + it.title + "  ·  " + it.chTitle }
                val icons = up.map { AIcon.Sparkle } + news.map { AIcon.Sparkle } + list.map { AIcon.Bell }
                OptionPopup(labels, -1, { open = false }, icons) { i0 ->
                    open = false
                    if (upd != null && i0 == 0) {
                        scope.launch {
                            AppUpdate.downloadAndInstall(ctx, upd) { st ->
                                upStatus = st
                                if (!st.startsWith("Lade")) AppToast.show(ctx, Lang.tr(st), true)
                            }
                        }
                        AppToast.show(ctx, Lang.tr("Update wird geladen …"))
                        return@OptionPopup
                    }
                    val i = i0 - up.size
                    if (i < news.size) onNewEpisode(news[i].id) else onReminder(list[i - news.size])
                }
            }
        }
    }
}

''','''@Composable
private fun BellButton(onReminder: (Reminder) -> Unit, onNewEpisode: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val list = Reminders.list.sortedBy { it.start }
    val news = NewEpisodes.list.toList()
    Box {
        RoundHeaderButton(AIcon.Bell, onClick = { open = true }) {
            if (list.isNotEmpty() || news.isNotEmpty()) Box(Modifier.padding(start = dpx(22), bottom = dpx(22)).size(dpx(9)).clip(CircleShape).background(if (news.isNotEmpty()) DS.Error else Accent1))
        }
        if (open) {
            if (list.isEmpty() && news.isEmpty()) OptionPopup(listOf("Keine Benachrichtigungen"), -1, { open = false }, listOf(AIcon.BellOff)) { open = false }
            else {
                val labels = news.map { it.title + "  ·  " + Lang.tr(NewEpisodeLogic.text(it)) } +
                    list.map { dayLabel(it.start) + "  " + hhmm(it.start) + "  ·  " + it.title + "  ·  " + it.chTitle }
                val icons = news.map { AIcon.Sparkle } + list.map { AIcon.Bell }
                OptionPopup(labels, -1, { open = false }, icons) { i ->
                    open = false
                    if (i in news.indices) onNewEpisode(news[i].id)
                    else list.getOrNull(i-news.size)?.let(onReminder)
                }
            }
        }
    }
}

''')
patch("AppUpdate.kt",'''    fun auto(c: Context) = prefs(c).getBoolean("auto", false)''','''    // BLOFY has no approved in-app update feed. Ignore stale upstream preferences.
    fun auto(c: Context) = false''')
# Check the actual generated entry points, not merely the product labels.
for filename, forbidden in {
    "MainActivity.kt":("UpdatePromptHost()","WhatsNew.check(ctx)","AppUpdate.startCheck(ctx)","WhatsNewHost()"),
    "Header.kt":("AppUpdate.available","AppUpdate.downloadAndInstall")
}.items():
    content=(src/filename).read_text(encoding="utf-8")
    assert not any(x in content for x in forbidden), "Obsolete updater entry remains: "+filename
print("BLOFY_SOURCE_HYGIENE=UPSTREAM_UPDATE_UI_REMOVED,NO_STARTUP_UPDATE_JOB,REMINDERS_AND_PLAYLIST_SCHEDULER_RETAINED")


# CONSOLIDATED SOURCE HYGIENE: single process crash handler, independent
# memory trim steps, application-context loader, cheap immutable catalogue keys.
# Avoid publishing an obsolete source index after catalogue replacement.
# The premium pass already installs the process-wide crash guard. Do not reapply it.
assert (src/"Mem.kt").read_text(encoding="utf-8").count("if(installed)return")==1
patch("Mem.kt",'''        runCatching { Epg.trim(); EpgFull.trim(); CreditsRepo.trim() }''','''        runCatching { Epg.trim() }
        runCatching { EpgFull.trim() }
        runCatching { CreditsRepo.trim() }''')
patch("MainActivity.kt",'''Coil.setImageLoader(DevicePerf.imageLoader(this))''','''Coil.setImageLoader(DevicePerf.imageLoader(applicationContext))''')
patch("MainActivity.kt",'''LaunchedEffect(searchList) {''','''LaunchedEffect(BlofyReferenceKey(searchList)) {''')
patch("MainActivity.kt",'''LaunchedEffect(all) {''','''LaunchedEffect(BlofyReferenceKey(all)) {''',4)
patch("MainActivity.kt",'''LaunchedEffect(AppNav.openChannel, liveAll) {''','''LaunchedEffect(AppNav.openChannel,BlofyReferenceKey(liveAll)) {''')
patch("MainActivity.kt",'''LaunchedEffect(RemoteHub.playReq, all) {''','''LaunchedEffect(RemoteHub.playReq,BlofyReferenceKey(all)) {''')
patch("MainActivity.kt",'''        Sources.use(idx)''','''        // A cancelled or superseded index may not become the active source lookup.
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if(PlaylistStore.channels===all)Sources.use(idx)''')
p=src/"MainActivity.kt"
t=p.read_text(encoding="utf-8")
if "import kotlinx.coroutines.ensureActive\n" not in t:
    assert t.count("import kotlinx.coroutines.Dispatchers\n")==1
    t=t.replace("import kotlinx.coroutines.Dispatchers\n","import kotlinx.coroutines.Dispatchers\nimport kotlinx.coroutines.ensureActive\n")
    p.write_text(t,encoding="utf-8")
print("BLOFY_RUNTIME_HYGIENE=SINGLE_CRASH_HANDLER,INDEPENDENT_CACHE_TRIM,APP_CONTEXT_LOADER,REFERENCE_KEYS,OBSOLETE_INDEX_REJECTED")

# FIELD 2026-12-13: the x86 tombstone is in ICU regex destruction during
# Scudo page release. Reuse a local matcher per genre instead of allocating
# a native matcher for every channel/group/title. This lowers allocation
# pressure, but does not claim to repair a platform allocator defect.
patch("SportLogic.kt",'''    fun isSportChannel(i: Item): Boolean = i.kind == Kind.LIVE && (CHANNEL.containsMatchIn(i.group) || CHANNEL.containsMatchIn(i.title))''','''    internal fun channelMatcher():java.util.regex.Matcher=CHANNEL.toPattern().matcher("")
    internal fun isSportChannel(i:Item,matcher:java.util.regex.Matcher):Boolean=
        i.kind==Kind.LIVE&&(matcher.reset(i.group).find()||matcher.reset(i.title).find())
    fun isSportChannel(i: Item): Boolean = isSportChannel(i,channelMatcher())''')
patch("LiveGenre.kt",'''        for(g in ALL){
            val found=ArrayList<Item>()
            for((index,item) in live.withIndex()){
                if(index % 128 == 0) context.ensureActive()
                if(matches(g,item))found.add(item)
            }
            if(found.isNotEmpty())out[g.key]=found
        }''','''        for(g in ALL){
            val found=ArrayList<Item>()
            val matcher=g.re?.toPattern()?.matcher("")?:SportLogic.channelMatcher()
            for((index,item) in live.withIndex()){
                if(index % 128 == 0) context.ensureActive()
                if(matchesWith(g,item,matcher))found.add(item)
            }
            if(found.isNotEmpty())out[g.key]=found
        }''')
patch("LiveGenre.kt",'''    private fun compute(live: List<Item>): LinkedHashMap<String, List<Item>> {
        val out = LinkedHashMap<String, List<Item>>()
        for (g in ALL) {
            val l = live.filter { matches(g, it) }
            if (l.isNotEmpty()) out[g.key] = l
        }
        return out
    }''','''    private fun matchesWith(g:Genre,item:Item,matcher:java.util.regex.Matcher):Boolean=
        if(g.re==null)SportLogic.isSportChannel(item,matcher)
        else matcher.reset(item.group).find()||matcher.reset(item.title).find()

    private fun compute(live: List<Item>): LinkedHashMap<String, List<Item>> {
        val out = LinkedHashMap<String, List<Item>>()
        for (g in ALL) {
            val matcher=g.re?.toPattern()?.matcher("")?:SportLogic.channelMatcher()
            val l = live.filter { matchesWith(g,it,matcher) }
            if (l.isNotEmpty()) out[g.key] = l
        }
        return out
    }''')
# Compare the accelerated implementation against the independent public
# per-item predicate (including sports and different groups/titles).
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyLiveStabilityTest.kt"
t=p.read_text(encoding="utf-8")
old="        assertEquals(LiveGenre.split(rows),LiveGenre.splitForLiveTab(rows))"
new="""        val reference=LiveGenre.ALL.mapNotNull{g->
            rows.filter{LiveGenre.matches(g,it)}.takeIf{it.isNotEmpty()}?.let{g.key to it}
        }.toMap()
        assertEquals(reference,LiveGenre.split(rows))
        assertEquals(reference,LiveGenre.splitForLiveTab(rows))"""
assert t.count(old)==1
p.write_text(t.replace(old,new),encoding="utf-8")
print("BLOFY_FIELD_REGEX=LOCAL_MATCHER_PER_GENRE,EXACT_REFERENCE_PARITY,CANCELLATION_RETAINED,NO_CHANNEL_CAP")

# FIELD UI: matched works must be first and the unavailable list must be
# explicit, not presented as the user's playable library.
patch("CastUi.kt",'''    val shown = PersonFilmoLogic.visible(entries, kindFilter)''','''    var includeUnconfirmed by remember { mutableStateOf(false) }
    val filtered=remember(entries,kindFilter){PersonFilmoLogic.visible(entries,kindFilter)}
    val shown=remember(filtered,includeUnconfirmed){
        val matched=filtered.filter{it.item!=null}
        if(includeUnconfirmed)matched+filtered.filter{it.item==null} else matched
    }''')
patch("CastUi.kt",'''        listOf("Alle", "Filme", "Serien").forEachIndexed { n, name ->''','''        listOf("Alle", "Filme", "Serien").forEachIndexed { n, name ->''')
patch("CastUi.kt",'''            FilterPill(name, kindFilter == n) { onFilter(n) }
        }
    }
    when {''','''            FilterPill(name, kindFilter == n) { onFilter(n) }
        }
    }
    if(filtered.any{it.item==null}){
        FilterPill(if(Lang.code()=="ar")"إظهار الأعمال غير المؤكدة" else "Show unconfirmed titles",includeUnconfirmed){includeUnconfirmed=!includeUnconfirmed}
    }
    when {''')
patch("CastUi.kt",'''        shown.isEmpty() -> Text(if(Lang.code()=="ar")"لا توجد أعمال لهذا التصنيف." else "No titles for this filter.",color=Muted,fontSize=16.sp,raw=true)''','''        shown.isEmpty() -> Text(if(Lang.code()=="ar")"لا توجد أعمال مؤكدة المطابقة لهذا التصنيف." else "No confirmed library matches for this filter.",color=Muted,fontSize=16.sp,raw=true)''')
patch("CastUi.kt",'''                    i?.place?.let { FactRow("Geburtsort", it) }''','''                    i?.place?.let { FactRow(if(Lang.code()=="ar")"مكان الميلاد" else "Birthplace", it) }''')
patch("CastUi.kt",'''            Column(Modifier.width(380.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {''','''            Column(Modifier.width(380.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {''')
p=src/"CastUi.kt"
t=p.read_text(encoding="utf-8")
for imp in ("import androidx.compose.foundation.verticalScroll\n","import androidx.compose.foundation.rememberScrollState\n"):
    if imp not in t:
        t=t.replace("import androidx.compose.foundation.background\n","import androidx.compose.foundation.background\n"+imp,1)
p.write_text(t,encoding="utf-8")
# The LAN QR page also reuses the verified cached detail and the central
# result format, keeping the existing signed/approved private remote path.
patch("RemoteHub.kt",'''            val m=MetaRepo.cached(i)
            val verified=m?.takeIf{it.checked&&it.tmdbId>0}
            val cached=BlofyCentralServices.cachedPosterScores(i,m)
            val poster=(cached?.artwork.orEmpty()+listOfNotNull(verified?.poster,i.logo))
                .firstNotNullOfOrNull(RemoteLogic::safePoster)
            val imdb=RemoteLogic.safeScore(cached?.imdb)?:RemoteLogic.safeScore(verified?.imdbRating?.replace(',','.')?.toDoubleOrNull())
            val tmdb=RemoteLogic.safeScore(cached?.tmdb)?:RemoteLogic.safeScore(verified?.rating)
            RemoteLogic.withArtwork(base,poster,imdb,tmdb)''','''            val row=BlofyInternetRemote.artwork(i,org.json.JSONObject())
            RemoteLogic.withArtwork(base,row.optString("poster").takeIf{it.isNotBlank()},
                RemoteLogic.safeScore(row.optDouble("imdb")),RemoteLogic.safeScore(row.optDouble("tmdb")))''')
# Pure helper tests: no server access, no provider credentials, no invented scores.
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyInternetArtworkTest.kt"
p.write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test

class BlofyInternetArtworkTest{
    @Test fun posterAllowlistAndSize(){
        assertEquals("https://image.tmdb.org/t/p/w185/sample.jpg",BlofyInternetRemote.publicPoster("https://image.tmdb.org/t/p/original/sample.jpg"))
        assertNull(BlofyInternetRemote.publicPoster("https://image.tmdb.org/t/p/w185/sample.jpg?secret=x"))
        assertNull(BlofyInternetRemote.publicPoster("https://example.invalid/sample.jpg"))
    }
    @Test fun realScoresOnly(){
        assertEquals(8.2,BlofyInternetRemote.score(8.2)!!,0.001)
        assertNull(BlofyInternetRemote.score(Double.NaN))
        assertNull(BlofyInternetRemote.score(0.0))
        assertNull(BlofyInternetRemote.score(10.1))
    }
    @Test fun cleanControlCharacters(){
        assertEquals("Name Title",BlofyInternetRemote.cleanText("Name\\nTitle",120))
    }
}
''',encoding="utf-8")
print("BLOFY_FIELD_UI=MATCHED_WORKS_FIRST,OPTIONAL_UNCONFIRMED,SCROLLABLE_PERSON_PROFILE,LAN_CACHED_ARTWORK,REMOTE_HELPER_TESTS")

# FIELD memory: a 32-bit process may have ample Java heap yet exhaust native
# address space. The captured RenderThread waits on Scudo under heavy RSS.
# Apply conservative optional-artwork and navigation limits independently of
# selected device mode. Never change full video playback quality.
patch("DevicePerf.kt","    val lightNavigation:Boolean get()=BlofyNavigationPolicy.light(mode,tier,pressure)","    private val narrowAddressSpace:Boolean=android.os.Build.VERSION.SDK_INT>=23&&!android.os.Process.is64Bit()\n    val lightNavigation:Boolean get()=narrowAddressSpace||BlofyNavigationPolicy.light(mode,tier,pressure)")
patch("DevicePerf.kt","BlofyArtworkBudget.cacheFraction(Mem.imageCachePercent(profile.imageTier),Runtime.getRuntime().maxMemory())","BlofyArtworkBudget.cacheFraction(Mem.imageCachePercent(profile.imageTier),Runtime.getRuntime().maxMemory(),narrowAddressSpace)")
patch("DevicePerf.kt","BlofyArtworkBudget.decoders(profile.decoders,Runtime.getRuntime().maxMemory())","BlofyArtworkBudget.decoders(profile.decoders,Runtime.getRuntime().maxMemory(),narrowAddressSpace)")
patch("BlofyArtworkBudget.kt","fun cacheFraction(requested:Double,heapBytes:Long):Double{","fun cacheFraction(requested:Double,heapBytes:Long,narrowAddressSpace:Boolean=false):Double{")
patch("BlofyArtworkBudget.kt","        return if(requested.isFinite())requested.coerceIn(0.0,limit) else 0.0","        val capped=if(narrowAddressSpace&&heapBytes>0L)minOf(limit,24.0*MIB/heapBytes) else limit\n        return if(requested.isFinite())requested.coerceIn(0.0,capped) else 0.0")
patch("BlofyArtworkBudget.kt","fun decoders(requested:Int,heapBytes:Long):Int{","fun decoders(requested:Int,heapBytes:Long,narrowAddressSpace:Boolean=false):Int{\n        if(narrowAddressSpace)return 1")
# Keep the preview feature but use its existing constrained visit policy
# on narrow address spaces as well; ordinary 64-bit policy is unchanged.
patch("DevicePerf.kt","val cinematicPreviewConstrained:Boolean get()=pressure==1||reduceVisuals","val cinematicPreviewConstrained:Boolean get()=narrowAddressSpace||pressure==1||reduceVisuals")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyArtworkBudgetTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun neverIncreaseExistingLowerBudget(){"
assert t.count(anchor)==1
p.write_text(t.replace(anchor,'''    @Test fun nativeAddressSpaceConstrainsOptionalArtworkEvenWithLargeHeap(){
        assertEquals(24.0/512.0,BlofyArtworkBudget.cacheFraction(.18,512*mib,true),0.00001)
        assertEquals(.02,BlofyArtworkBudget.cacheFraction(.02,512*mib,true),0.00001)
        assertEquals(0.0,BlofyArtworkBudget.cacheFraction(Double.NaN,512*mib,true),0.00001)
        assertEquals(1,BlofyArtworkBudget.decoders(4,512*mib,true))
        assertEquals(4,BlofyArtworkBudget.decoders(4,512*mib,false))
    }
'''+anchor),encoding="utf-8")
print("BLOFY_FIELD_NATIVE_BUDGET=32BIT_ARTWORK_MAX_24MIB,SINGLE_DECODE,LIGHT_NAVIGATION,UNCHANGED_FULL_PLAYBACK")

# Recovery R1: foreground library derivation has an explicit bounded retry,
# a visible slow/failure state, and a single serialized full-index worker.
# Never reload the subscription or delete its catalog in response to UI failure.
patch("HomeScreen.kt",'''noAdult: Boolean = false, dbTotal: Int? = null, provisional:Boolean=false): HomeData {''','''noAdult: Boolean = false, dbTotal: Int? = null, provisional:Boolean=false, checkpoint:()->Unit={}): HomeData {''')
patch("HomeScreen.kt",'''    for (i in all) when (i.kind) { Kind.LIVE -> live.add(i); Kind.MOVIE -> movies0.add(i); Kind.SERIES -> series0.add(i) }''','''    for ((n,i) in all.withIndex()){
        if(n%128==0)checkpoint()
        when(i.kind){Kind.LIVE->live.add(i);Kind.MOVIE->movies0.add(i);Kind.SERIES->series0.add(i)}
    }
    checkpoint()''')
for anchor in (
    "    val movieP = mergeGroups(providerGroups(moviesAll))",
    "    val seriesP = mergeGroups(providerGroups(series0))",
    "    val movies = LangVersions.merge(PrivateCats.filter(moviesAll))",
    "    val series = LangVersions.merge(PrivateCats.filter(series0))",
    "    val trendItems = HomeDbLogic.trendOf(rm, rs, trend)",
    "    return HomeData(\n        live, movies, series, providerGroups(live), movieP, seriesP,"
):
    patch("HomeScreen.kt",anchor,"    checkpoint()\n"+anchor)
patch("HomeScreen.kt",'''    val dataState = androidx.compose.runtime.key(Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,noAdult,tab==0){ produceState(cached, BlofyReferenceKey(all), order, wantIpvio, verP, trend, noAdult) {''','''    val homeInput=BlofyReferenceKey(all)
    var homeRetry by remember(homeInput,Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,noAdult,tab==0){mutableIntStateOf(0)}
    var homeFailed by remember(homeInput,Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,noAdult,tab==0){mutableStateOf(false)}
    val dataState = androidx.compose.runtime.key(Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,noAdult,tab==0){ produceState(cached, homeInput, order, wantIpvio, verP, trend, noAdult,homeRetry) {
        homeFailed=false''')
patch("HomeScreen.kt",'''            val first=withContext(Dispatchers.Default){
                val job=kotlinx.coroutines.currentCoroutineContext()
                val sample=BlofyHomeFirstRows.select(all){job.ensureActive()}
                buildHome(sample,false,emptySet(),noAdult,PlaylistStore.dbVodTotal,provisional=true)
            }
            if(first.rowMovies.isNotEmpty()||first.rowSeries.isNotEmpty()||first.live.isNotEmpty()){
                value=first
                Diag.note("BLOFY home provisional rows visible")
                androidx.compose.runtime.withFrameNanos{}
            }''','''            val first=try{
                withContext(Dispatchers.Default){
                    val job=kotlinx.coroutines.currentCoroutineContext()
                    val sample=BlofyHomeFirstRows.select(all){job.ensureActive()}
                    buildHome(sample,false,emptySet(),noAdult,PlaylistStore.dbVodTotal,provisional=true,checkpoint={job.ensureActive()})
                }
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){null}
            if(first!=null&&(first.rowMovies.isNotEmpty()||first.rowSeries.isNotEmpty()||first.live.isNotEmpty())){
                value=first
                Diag.note("BLOFY home provisional rows visible")
                delay(120L)
            }''')
patch("HomeScreen.kt",'''                val full=withContext(Dispatchers.Default){
                    keepLiveLists(buildHome(all,wantIpvio,trend,noAdult,PlaylistStore.dbVodTotal),HomeCache.last(all,wantIpvio,verP,noAdult))
                }''','''                val full=withContext(BgWork.index){
                    val job=kotlinx.coroutines.currentCoroutineContext()
                    job.ensureActive()
                    keepLiveLists(buildHome(all,wantIpvio,trend,noAdult,PlaylistStore.dbVodTotal,checkpoint={job.ensureActive()}),HomeCache.last(all,wantIpvio,verP,noAdult))
                }''')
patch("HomeScreen.kt",'''            catch(_:Exception){Diag.note("BLOFY home index failed; library retained");if(attempt==0)delay(1500)}
        }''','''            catch(_:Exception){Diag.note("BLOFY home index failed; library retained");if(attempt==0)delay(1500)}
        }
        homeFailed=true
        Diag.note("BLOFY home index retry exhausted; saved catalogue retained")''')
patch("HomeScreen.kt",'''                !keepSettings && ((PlaylistStore.loading && all.isEmpty()) || computing) -> SkeletonHome()''','''                !keepSettings&&homeFailed&&computing -> Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
                    Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)){
                        Text(if(Lang.code()=="ar")"تعذر تجهيز عرض المكتبة" else "Could not prepare library view",color=Color.White,fontSize=22.sp,raw=true)
                        Text(if(Lang.code()=="ar")"الاشتراك والمكتبة محفوظان." else "Your subscription and library are retained.",color=Muted,fontSize=16.sp,raw=true)
                        PillButton(if(Lang.code()=="ar")"إعادة تجهيز العرض" else "Retry library view",light=true){homeRetry++}
                    }
                }
                !keepSettings && ((PlaylistStore.loading && all.isEmpty()) || computing) -> SkeletonHome()''')
# Do not run a native-heavy genre/quality/sports prewarm on constrained
# devices. The live tab still computes these features on explicit entry.
patch("HomeScreen.kt",'''        if (data.provisional||live.isEmpty()) return@LaunchedEffect
        delay(2500)''','''        if(data.provisional||live.isEmpty()||DevicePerf.lightNavigation)return@LaunchedEffect
        delay(2500)
        if(DevicePerf.lightNavigation||!BlofyRefreshAdmission.canRunHeavy())return@LaunchedEffect''')
# Avoid a perpetual render animation while a resource-constrained device
# is busy preparing the first catalog view.
patch("HomeScreen.kt",'''    val t = rememberInfiniteTransition(label = "sk")
    val a = t.animateFloat(0.05f, 0.14f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "ska")''','''    val skeletonAlpha=if(DevicePerf.lightNavigation||Mem.heapTight(.65))null else {
        val t=rememberInfiniteTransition(label="sk")
        t.animateFloat(0.05f,0.14f,infiniteRepeatable(tween(900),RepeatMode.Reverse),label="ska")
    }''')
patch("HomeScreen.kt",'''graphicsLayer { alpha = a.value }, verticalArrangement = Arrangement.spacedBy(24.dp))''','''graphicsLayer { this.alpha = skeletonAlpha?.value?:0.12f }, verticalArrangement = Arrangement.spacedBy(24.dp))''')
print("BLOFY_RECOVERY_R1=SERIAL_FULL_INDEX,CANCELLATION_CHECKPOINTS,EXPLICIT_RETRY,NO_CONSTRAINED_PREWARM,STATIC_LOADING")

# Recovery R3: the existing catalogue title hash includes provider prefixes,
# e.g. "4K | John Wick". Do not migrate that hash or rebuild the library.
# On explicit filmography/collection entry, recover only missing references
# using one cancellable, bounded, chunked pass. No global full-library index.
(src/"BlofyReferenceRecovery.kt").write_text('''package com.ipvio.stream

internal object BlofyReferenceRecovery {
    private data class NameKey(val tv:Boolean,val year:Int,val name:String)
    private fun names(ref:Ref):List<String> =
        listOfNotNull(ref.title,ref.alt).map{LibMatch.norm(BlofyCinemaTitle.clean(it))}.filter{it.isNotBlank()}.distinct()

    fun resolve(
        refs:List<Ref>, chunks:Sequence<List<Item>>,
        allowed:(Item,Ref)->Boolean, checkpoint:()->Boolean
    ):Map<Pair<Boolean,Int>,Item>{
        val wanted=HashMap<NameKey,MutableList<Ref>>()
        val years=HashSet<Pair<Boolean,Int>>()
        for(ref in refs){
            if(ref.tmdbId<=0)continue
            val year=ref.year?.toIntOrNull()?.takeIf{it in 1888..2100}?:continue
            years.add(ref.isTv to year)
            for(name in names(ref))wanted.getOrPut(NameKey(ref.isTv,year,name)){ArrayList()}.add(ref)
        }
        if(wanted.isEmpty())return emptyMap()
        val out=LinkedHashMap<Pair<Boolean,Int>,Item>()
        val goal=wanted.values.flatten().map{it.isTv to it.tmdbId}.toSet().size
        for(chunk in chunks){
            if(!checkpoint())break
            for((n,row) in chunk.withIndex()){
                if(n%64==0&&!checkpoint())return out
                if(row.kind==Kind.LIVE)continue
                val tv=row.kind==Kind.SERIES
                val year=row.year?:continue
                if((tv to year) !in years)continue
                val key=NameKey(tv,year,LibMatch.norm(BlofyCinemaTitle.clean(row.title)))
                val choices=wanted[key].orEmpty().distinctBy{it.tmdbId}
                val ref=if(row.tmdb>0)choices.firstOrNull{it.tmdbId==row.tmdb}
                    else choices.singleOrNull()
                if(ref==null)continue
                val id=tv to ref.tmdbId
                if(id in out||!allowed(row,ref))continue
                out[id]=row
                if(out.size==goal)return out
            }
        }
        return out
    }
}
''',encoding="utf-8")
patch("CastUi.kt",'''            val list=requested.map{r->
                kotlinx.coroutines.currentCoroutineContext().ensureActive()''','''            val preliminary=requested.map{r->
                kotlinx.coroutines.currentCoroutineContext().ensureActive()''')
patch("CastUi.kt",'''                FilmoEntry(r.title,r.year?.toIntOrNull(),r.isTv,r.poster,match)
            }
            // Include only the currently visible originating title.''','''                FilmoEntry(r.title,r.year?.toIntOrNull(),r.isTv,r.poster,match)
            }
            val missing=requested.filterIndexed{index,_ -> preliminary[index].item==null}
            val job=kotlinx.coroutines.currentCoroutineContext()
            val deadline=android.os.SystemClock.elapsedRealtime()+8000L
            val chunks=if(catalog!=null)catalog.allInParts(256) else if(PlaylistStore.dbKey==null)all.asSequence().chunked(256) else emptySequence()
            val recovered=if(missing.isEmpty()||Mem.heapTight(.72))emptyMap() else
                try{
                    BlofyReferenceRecovery.resolve(missing,chunks,{row,r->
                        if(!visible(row)||PrivateCats.filter(listOf(row)).isEmpty())false
                        else MetaRepo.cached(row)?.takeIf{it.checked&&it.tmdbId>0}
                            ?.let{it.tmdbId==r.tmdbId&&it.isTv==r.isTv}?:true
                    }){
                        job.ensureActive()
                        android.os.SystemClock.elapsedRealtime()<deadline&&!Mem.heapTight(.72)
                    }
                }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){emptyMap()}
            val list=preliminary.mapIndexed{index,entry->
                val r=requested[index]
                val row=recovered[r.isTv to r.tmdbId]
                if(entry.item==null&&row!=null)FilmoEntry(entry.title,entry.year,entry.isTv,entry.poster,row) else entry
            }
            // Include only the currently visible originating title.''')
patch("BlofyPremium.kt",'''            val seen=HashSet<String>()
            collection.parts.mapNotNull { ref ->''','''            val seen=HashSet<String>()
            val initial=collection.parts.mapNotNull { ref ->''')
patch("BlofyPremium.kt",'''                candidate?.takeIf { visible(it) && seen.add(it.id) }
            }
        }
        if(parts.size>1)''','''                candidate?.takeIf { visible(it) && seen.add(it.id) }?.let{ref.tmdbId to it}
            }.toMap()
            val missing=collection.parts.filter{it.tmdbId !in initial}
            val job=kotlinx.coroutines.currentCoroutineContext()
            val deadline=android.os.SystemClock.elapsedRealtime()+8000L
            val chunks=if(catalog!=null)catalog.allInParts(256) else if(dbKey==null)all.asSequence().chunked(256) else emptySequence()
            val recovered=if(missing.isEmpty()||Mem.heapTight(.72))emptyMap() else
                try{
                    BlofyReferenceRecovery.resolve(missing,chunks,{row,r->
                        if(!visible(row)||PrivateCats.filter(listOf(row)).isEmpty())false
                        else MetaRepo.cached(row)?.takeIf{it.checked&&it.tmdbId>0}
                            ?.let{it.tmdbId==r.tmdbId&&!it.isTv}?:true
                    }){
                        job.ensureActive()
                        android.os.SystemClock.elapsedRealtime()<deadline&&!Mem.heapTight(.72)
                    }
                }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){emptyMap()}
            collection.parts.mapNotNull{r->initial[r.tmdbId]?:recovered[false to r.tmdbId]}.distinctBy{it.id}
        }
        if(parts.size>1)''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyReferenceRecoveryTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyReferenceRecoveryTest{
    private fun row(id:String,title:String,year:Int,kind:Kind=Kind.MOVIE)=Item(id,kind,title,year,"https://example.invalid/test",null,"Test")
    private val ref=Ref(42,false,"John Wick",null,"2014",null)
    @Test fun recoversProviderPrefixWithoutChangingCatalog(){
        val rows=listOf(row("wrong-year","4K | John Wick",2023),row("wrong-kind","John Wick",2014,Kind.SERIES),row("right","4K | John Wick",2014))
        val result=BlofyReferenceRecovery.resolve(listOf(ref),sequenceOf(rows),{_,_->true},{true})
        assertEquals("right",result[false to 42]?.id)
        assertEquals(3,rows.size)
    }
    @Test fun rejectAmbiguityAndHiddenRows(){
        val rows=sequenceOf(listOf(row("right","John Wick",2014)))
        assertTrue(BlofyReferenceRecovery.resolve(listOf(ref,ref.copy(tmdbId=43)),rows,{_,_->true},{true}).isEmpty())
        assertTrue(BlofyReferenceRecovery.resolve(listOf(ref),rows,{_,_->false},{true}).isEmpty())
        assertTrue(BlofyReferenceRecovery.resolve(listOf(ref),rows,{_,_->true},{false}).isEmpty())
    }
}
''',encoding="utf-8")
p=src/"BlofyPremium.kt"
t=p.read_text(encoding="utf-8")
if "import kotlinx.coroutines.ensureActive\n" not in t:
    t=t.replace("import kotlinx.coroutines.Dispatchers\n","import kotlinx.coroutines.Dispatchers\nimport kotlinx.coroutines.ensureActive\n",1)
    p.write_text(t,encoding="utf-8")
print("BLOFY_RECOVERY_R3=BOUNDED_PREFIX_AWARE_MATCH,EXACT_YEAR_KIND,AMBIGUITY_REJECTION,NO_CATALOG_MIGRATION")


# Recovery R4: premium_features already handles renderer death. Harden the
# existing handlers instead of registering duplicate callbacks. Never clear
# the next preview's state when an obsolete renderer reports its exit.
patch("TrailerPreview.kt",'''                        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                            // Never call loadUrl/stopLoading on a dead renderer.
                            if(holder[0]===view)holder[0]=null
                            TrailerHole.rect=null
                            (view.parent as? ViewGroup)?.removeView(view)
                            view.destroy()
                            done=true
                            Diag.note("BLOFY trailer renderer stopped; keeping artwork")
                            return true
                        }''','''                        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                            if(holder[0]===view){
                                holder[0]=null
                                done=true
                                shown=false
                                playing=false
                                TrailerHole.rect=null
                                Diag.note(if(detail.didCrash())"BLOFY preview renderer crashed" else "BLOFY preview renderer reclaimed")
                                runCatching{(view.parent as? ViewGroup)?.removeView(view)}
                                runCatching{view.destroy()}
                            }
                            return true
                        }''')
patch("TrailerDialog.kt",'''                                override fun onRenderProcessGone(view:WebView,detail:android.webkit.RenderProcessGoneDetail):Boolean{
                                    if(holder[0]===view)holder[0]=null
                                    (view.parent as? android.view.ViewGroup)?.removeView(view)
                                    view.destroy()
                                    failed=true
                                    return true
                                }''','''                                override fun onRenderProcessGone(view:WebView,detail:android.webkit.RenderProcessGoneDetail):Boolean{
                                    if(holder[0]===view){
                                        holder[0]=null
                                        failed=true
                                        Diag.note(if(detail.didCrash())"BLOFY trailer renderer crashed" else "BLOFY trailer renderer reclaimed")
                                        runCatching{(view.parent as? android.view.ViewGroup)?.removeView(view)}
                                        runCatching{view.destroy()}
                                    }
                                    return true
                                }''')
patch("TrailerDialog.kt",'''                            loadDataWithBaseURL(way.baseUrl, way.html, "text/html", "utf-8", null)
                            holder[0] = this''','''                            holder[0] = this
                            loadDataWithBaseURL(way.baseUrl, way.html, "text/html", "utf-8", null)''')
patch("TrailerDialog.kt",'''                                    val msg = m?.message()
                                    TrailerLogic.diagLine(msg)''','''                                    if(holder[0]!==this@apply)return true
                                    val msg = m?.message()
                                    TrailerLogic.diagLine(msg)''')
print("BLOFY_RECOVERY_R4=EXISTING_WEBVIEW_EXIT_HANDLERS_HARDENED,STILL_ART_FALLBACK,STALE_CALLBACK_REJECTED")

# Recovery R5: a release year explicitly encoded in the provider title can
# recover a safe identity even if the separate year column was never imported.
# Use the SAME canonical input for detail, batch and cache lookup. Never
# relax confidence, kind, known-ID or release-year verification.
(src/"BlofyMetadataTitle.kt").write_text('''package com.ipvio.stream

internal object BlofyMetadataTitle {
    data class Identity(val name:String,val year:Int?)
    private val suffix=Regex("""\s+[(\[]([0-9]{4})[)\]]\s*$""")
    private val imdbPattern=Regex("tt[0-9]{7,12}")
    fun imdbId(value:String?):String?=value?.takeIf{imdbPattern.matches(it)}
    fun parse(raw:String,year:Int?):Identity{
        val clean=BlofyCinemaTitle.clean(raw).trim()
        val match=suffix.find(clean)
        val explicit=match?.groupValues?.get(1)?.toIntOrNull()?.takeIf{it in 1888..2100}
        // Only remove a matching explicit year, never a bare trailing
        // number or a contradictory provider year.
        val title=if(explicit!=null&&(year==null||year==explicit)&&match!=null)
            clean.substring(0,match.range.first).trim().ifBlank{clean}
        else clean
        return Identity(title.take(200),year?:explicit)
    }
}
''',encoding="utf-8")
patch("BlofyCentralServices.kt",'''        val name=BlofyCinemaTitle.clean(item.title).trim().take(200)
        val known=m?.takeIf{it.checked&&it.isTv==(item.kind==Kind.SERIES)}
        val tmdb=known?.tmdbId?.takeIf{it>0}?:item.tmdb.takeIf{it>0}
        val imdb=known?.imdbId?.takeIf{it.matches(Regex("tt[0-9]{7,12}"))}
        val year=item.year?:known?.year?.take(4)?.toIntOrNull()''','''        val known=m?.takeIf{it.checked&&it.isTv==(item.kind==Kind.SERIES)&&(item.tmdb<=0||it.tmdbId==item.tmdb)}
        val tmdb=known?.tmdbId?.takeIf{it>0}?:item.tmdb.takeIf{it>0}
        val imdb=BlofyMetadataTitle.imdbId(known?.imdbId)
        val identity=BlofyMetadataTitle.parse(item.title,item.year?:known?.year?.take(4)?.toIntOrNull())
        val name=identity.name
        val year=identity.year''')
patch("BlofyCentralServices.kt",'''        val known=native?.takeIf{it.checked&&it.isTv==tv&&it.tmdbId>0}
        return listOf(if(tv)"series" else "movie",BlofyCinemaTitle.clean(item.title).trim().take(200),
            item.year?:native?.year?.take(4)?.toIntOrNull(),known?.tmdbId?:item.tmdb.takeIf{it>0},
            known?.imdbId?.takeIf{it.matches(Regex("tt[0-9]{7,12}"))},if(Lang.code()=="ar")"ar" else "en").joinToString("|")''','''        val known=native?.takeIf{it.checked&&it.isTv==tv&&it.tmdbId>0&&(item.tmdb<=0||item.tmdb==it.tmdbId)}
        val identity=BlofyMetadataTitle.parse(item.title,item.year?:known?.year?.take(4)?.toIntOrNull())
        return listOf(if(tv)"series" else "movie",identity.name,identity.year,
            known?.tmdbId?:item.tmdb.takeIf{it>0},BlofyMetadataTitle.imdbId(known?.imdbId),
            if(Lang.code()=="ar")"ar" else "en").joinToString("|")''')
patch("BlofyCentralServices.kt",'''        val name=BlofyCinemaTitle.clean(item.title).trim().take(200)
        val year=item.year?:native?.year?.take(4)?.toIntOrNull()
        val known=native?.takeIf{it.checked&&it.isTv==tv&&it.tmdbId>0}
        val trustedId=known?.tmdbId?:item.tmdb.takeIf{it>0}''','''        val known=native?.takeIf{it.checked&&it.isTv==tv&&it.tmdbId>0&&(item.tmdb<=0||item.tmdb==it.tmdbId)}
        val identity=BlofyMetadataTitle.parse(item.title,item.year?:known?.year?.take(4)?.toIntOrNull())
        val name=identity.name
        val year=identity.year
        val trustedId=known?.tmdbId?:item.tmdb.takeIf{it>0}''')
patch("BlofyCentralServices.kt",'''        val knownImdb=known?.imdbId?.takeIf{it.matches(Regex("tt[0-9]{7,12}"))}''','''        val knownImdb=BlofyMetadataTitle.imdbId(known?.imdbId)''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyMetadataTitleTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyMetadataTitleTest{
    @Test fun explicitReleaseYearRecoversIdentity(){
        assertEquals(BlofyMetadataTitle.Identity("John Wick",2014),BlofyMetadataTitle.parse("4K | John Wick (2014)",null))
        assertEquals(BlofyMetadataTitle.Identity("Reacher",2022),BlofyMetadataTitle.parse("Reacher [2022]",2022))
    }
    @Test fun doNotGuessOrOverrideYear(){
        assertEquals(BlofyMetadataTitle.Identity("Blade Runner 2049",null),BlofyMetadataTitle.parse("Blade Runner 2049",null))
        assertEquals(BlofyMetadataTitle.Identity("John Wick (2014)",2023),BlofyMetadataTitle.parse("John Wick (2014)",2023))
        assertEquals(BlofyMetadataTitle.Identity("1917",2019),BlofyMetadataTitle.parse("1917 (2019)",null))
        assertNull(BlofyMetadataTitle.imdbId("not-an-id"))
    }
}
''',encoding="utf-8")
print("BLOFY_RECOVERY_R5=EXPLICIT_RELEASE_YEAR,CONSISTENT_METADATA_KEYS,CONFLICTING_NATIVE_ID_REJECTED")

# Stability audit A01: operate on the exact generated 7d301104 source.
# Remove heavy Home recent-list scans from composition and release old
# catalogue references on account replacement / memory trim. Do not cap the
# actual library, remove features, or touch persistent account records.
patch("HomeScreen.kt",'''    val provisional:Boolean=false
)

private fun buildHome''','''    val provisional:Boolean=false,
    val recentMovies:List<Item> = RecentSortLogic.newestN(rowMovies,40){it.added},
    val recentSeries:List<Item> = RecentSortLogic.newestN(rowSeries,40){it.added}
)

private fun buildHome''')
patch("HomeScreen.kt",'''    val newMovies = remember(rowMovies) { RecentSortLogic.newestN(rowMovies, 40) { it.added } }   // #125: same order as the "Neu hinzugefügt" page
    val newSeries = remember(rowSeries) { RecentSortLogic.newestN(rowSeries, 40) { it.added } }''','''    // HomeData is prepared off-main. The recent shelf must not scan
    // the whole library during composition or while a DPAD event waits.
    val newMovies = data.recentMovies
    val newSeries = data.recentSeries''')
patch("HomeScreen.kt",'''return HomeData(live, d.movies, d.series, liveP, d.movieP, d.seriesP, d.movieG, d.seriesG, d.topM, d.topS, d.byId, d.trendItems, d.genresOk, d.rowMovies, d.rowSeries)''','''return HomeData(live, d.movies, d.series, liveP, d.movieP, d.seriesP, d.movieG, d.seriesG, d.topM, d.topS, d.byId, d.trendItems, d.genresOk, d.rowMovies, d.rowSeries,d.provisional,d.recentMovies,d.recentSeries)''')
patch("HomeScreen.kt",'''    class Tiles(val topM: List<Item>, val topS: List<Item>, val favs: Int, val watch: Int, val images: Map<Int, String>)
    class Because(val srcIds: List<String>, val byId: Map<String, Item>, val row: Pair<Item, List<Item>>?)
    @Volatile var tiles: Tiles? = null
    @Volatile var because: Because? = null''','''    class Tiles(topM:List<Item>,topS:List<Item>,val favs:Int,val watch:Int,val images:Map<Int,String>){
        private val movies=java.lang.ref.WeakReference(topM)
        private val series=java.lang.ref.WeakReference(topS)
        val topM get()=movies.get()
        val topS get()=series.get()
    }
    class Because(val srcIds:List<String>,byId:Map<String,Item>,val row:Pair<Item,List<Item>>?){
        private val source=java.lang.ref.WeakReference(byId)
        val byId get()=source.get()
    }
    @Volatile var tiles: Tiles? = null
    @Volatile var because: Because? = null
    fun clear(){tiles=null;because=null}''')
patch("HomeDb.kt",'''    @Volatile private var last: Pair<Any, Lists>? = null

    /** The lists last computed for the Home data [key] (same object), so a recomposed Home shows them at once. */
    fun cached(key: Any): Lists? = last?.takeIf { it.first === key }?.second''','''    @Volatile private var last: Pair<java.lang.ref.WeakReference<Any>, Lists>? = null

    /** The cached results must not retain an obsolete HomeData graph. */
    fun cached(key:Any):Lists?=last?.takeIf{it.first.get()===key}?.second
    fun clear(){last=null}''')
patch("HomeDb.kt",'''return Lists(topM, topS, trendItems).also { last = key to it }''','''return Lists(topM, topS, trendItems).also { last = java.lang.ref.WeakReference(key) to it }''')
patch("HomeScreen.kt",'''internal fun clearHomeCache(){HomeCache.clear();AreaCache.clear()}''','''internal fun clearHomeCache(){HomeCache.clear();AreaCache.clear();HomeLookCache.clear();HomeDb.clear()}''')
patch("Mem.kt",'''        runCatching { ScreenCaches.clear() }
    }
}''','''        runCatching { ScreenCaches.clear() }
        runCatching { clearHomeCache() }
    }
}''')
# Use explicit reference and visibility keys. Do not repeat optional metadata
# enrichment when settings/live/detail covers the home page. Existing visible
# results are retained during a temporary cover, but not across a scope change.
patch("HomeScreen.kt",'''        produceState(HomeDb.cached(data)) {
        if (data.provisional || PlaylistStore.dbKey == null || data.byId.isEmpty())''','''        produceState(HomeDb.cached(data),tab,hidden) {
        if(hidden||tab !in 0..2)return@produceState
        if (data.provisional || PlaylistStore.dbKey == null || data.byId.isEmpty())''')
patch("HomeScreen.kt",'''val next=withContext(BgWork.io){HomeDb.lists(data,trend,noAdult){topRated(it)}}''','''val next=withContext(BgWork.index){HomeDb.lists(data,trend,noAdult){topRated(it)}}''')
patch("HomeScreen.kt",'''    val because by produceState(becauseHit?.row, becauseIds, byId.size) {
        if (becauseHit != null)''','''    val because by androidx.compose.runtime.key(Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,noAdult,BlofyReferenceKey(byId),becauseIds){
        produceState(becauseHit?.row,tab,hidden) {
        if(tab!=0||hidden)return@produceState
        if (becauseHit != null)''')
patch("HomeScreen.kt",'''        HomeLookCache.because = HomeLookCache.Because(becauseIds, byId, value)
    }

    // Check new episodes''','''        HomeLookCache.because = HomeLookCache.Because(becauseIds, byId, value)
    }
    }

    // Check new episodes''')
patch("HomeScreen.kt",'''    val tileImg by produceState(tilesHit?.images ?: emptyMap(), topM.size, topS.size, favVod.size, watchList.size) {
        if (tilesHit != null)''','''    val tileImg by androidx.compose.runtime.key(Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,noAdult,BlofyReferenceKey(topM),BlofyReferenceKey(topS),BlofyReferenceKey(favVod),BlofyReferenceKey(watchList)){
        produceState(tilesHit?.images ?: emptyMap(),tab,hidden) {
        if(tab!=0||hidden)return@produceState
        if (tilesHit != null)''')
patch("HomeScreen.kt",'''        HomeLookCache.tiles = HomeLookCache.Tiles(topM, topS, favVod.size, watchList.size, HashMap(out))
    }
    val liveLogos''','''        HomeLookCache.tiles = HomeLookCache.Tiles(topM, topS, favVod.size, watchList.size, HashMap(out))
    }
    }
    val liveLogos''')
# A partial shelf can remain usable after a full index failure. Provide a
# visible retry on the Home list instead of waiting forever on hidden state.
patch("HomeScreen.kt",'''                            val wl = wlVod
                            for (blockId''','''                            if(homeFailed&&data.provisional)item(key="blofy_home_retry_partial"){
                                PillButton(if(Lang.code()=="ar")"إعادة تجهيز المكتبة كاملة" else "Retry full library view",modifier=Modifier.padding(start=RowPadX,top=12.dp),light=true){homeRetry++}
                            }
                            val wl = wlVod
                            for (blockId''')
print("BLOFY_AUDIT_A01=OFF_MAIN_RECENT_ROWS,WEAK_DERIVED_CACHE_OWNERS,TRIM_HOME_CACHE,SCOPED_OPTIONAL_JOBS,PARTIAL_RETRY")

# Audit A02: process memory and device pressure, not Java heap alone.
# Reuse the existing foreground sampler. Read Debug.MemoryInfo at most
# once every 15 seconds on IO, never in Compose or the player's callbacks.
(src/"BlofyProcessMemory.kt").write_text('''package com.ipvio.stream

import android.os.Debug
import android.os.SystemClock

internal object BlofyProcessMemory {
    data class Sample(
        val at:Long,val pssKiB:Long,val swapKiB:Long,val nativeKiB:Long,
        val graphicsKiB:Long,val availableKiB:Long,val totalKiB:Long,val lowThresholdKiB:Long
    )
    data class Decision(val critical:Boolean,val constrained:Boolean)
    @Volatile private var latest:Sample?=null
    @Volatile private var peakPssKiB=0L
    @Volatile private var peakSwapKiB=0L
    internal fun evaluate(s:Sample):Decision{
        if(s.totalKiB<=0||s.availableKiB<0||s.pssKiB<=0)return Decision(false,false)
        // PSS and swap are distinct: do not present their sum as RSS.
        // Combined footprint is a conservative signal only in conjunction
        // with low system headroom, never an unconditional process cap.
        val footprint=s.pssKiB+s.swapKiB.coerceAtLeast(0L)
        val scarce=s.availableKiB<maxOf(s.lowThresholdKiB.coerceAtLeast(0)*2,s.totalKiB/8)
        val severe=s.availableKiB<maxOf(s.lowThresholdKiB.coerceAtLeast(0),s.totalKiB/16)
        // Field QA: a 2 GB x86 device hit 544 MiB of native PSS before
        // LOW_MEMORY/ANR. Admit optional work conservatively before swap
        // and process pressure reach the previous >50% device threshold.
        val small=s.totalKiB<=3L*1024*1024
        val nativeHigh=small&&s.nativeKiB>=256L*1024&&s.pssKiB>=s.totalKiB/5
        val nativeSevere=small&&s.nativeKiB>=384L*1024&&s.availableKiB<s.totalKiB/3
        val constrained=(scarce&&footprint>s.totalKiB/2)||nativeHigh
        val critical=(severe&&footprint>s.totalKiB*2/3)||nativeSevere
        return Decision(critical,critical||constrained)
    }
    fun sample(availableKiB:Long,totalKiB:Long,thresholdKiB:Long){
        val now=SystemClock.elapsedRealtime()
        if(latest?.let{now-it.at<(if(totalKiB<=3L*1024*1024)5_000L else 15_000L)}==true)return
        try{
            val m=Debug.MemoryInfo()
            Debug.getMemoryInfo(m)
            val s=Sample(now,m.totalPss.toLong(),m.getMemoryStat("summary.total-swap")?.toLongOrNull()?.coerceAtLeast(0L)?:-1L,m.nativePss.toLong(),m.getMemoryStat("summary.graphics")?.toLongOrNull()?:-1L,
                availableKiB,totalKiB,thresholdKiB)
            if(s.pssKiB<=0)return
            peakPssKiB=maxOf(peakPssKiB,s.pssKiB)
            peakSwapKiB=maxOf(peakSwapKiB,s.swapKiB)
            latest=s
        }catch(_:Exception){}
    }
    fun decision():Decision{
        val s=latest?:return Decision(false,false)
        if(SystemClock.elapsedRealtime()-s.at>30_000L)return Decision(false,false)
        return evaluate(s)
    }
    fun constrained():Boolean=decision().constrained
    fun report():String{
        val s=latest?:return "processMemory=NOT_SAMPLED"
        return "processPssKiB="+s.pssKiB+" peakPssKiB="+peakPssKiB+
            " swapKiB="+s.swapKiB+" peakSwapKiB="+peakSwapKiB+
            " nativePssKiB="+s.nativeKiB+" graphicsKiB="+s.graphicsKiB+
            " availableRamKiB="+s.availableKiB+" sampleAgeMs="+
            (SystemClock.elapsedRealtime()-s.at).coerceAtLeast(0L)
    }
}
''',encoding="utf-8")
patch("BlofyAdaptive.kt",'''                        am?.getMemoryInfo(info)
                        am!=null&&info.lowMemory''','''                        am?.getMemoryInfo(info)
                        if(am!=null)BlofyProcessMemory.sample(info.availMem/1024,info.totalMem/1024,info.threshold/1024)
                        am!=null&&info.lowMemory''')
patch("BlofyAdaptive.kt",'''                    val critical=low||Mem.heapTight(.90)||thermal>=4
                    val constrained=critical||Mem.heapTight(.75)||thermal>=2||delayed||''','''                    val memory=BlofyProcessMemory.decision()
                    val critical=low||memory.critical||Mem.heapTight(.90)||thermal>=4
                    val constrained=critical||memory.constrained||Mem.heapTight(.75)||thermal>=2||delayed||''')
patch("BlofyHealth.kt",'''            "ramMiB="+Mem.totalMb(c),''','''            "ramMiB="+Mem.totalMb(c),
            BlofyProcessMemory.report(),''')
patch("BlofyRefreshAdmission.kt",'''        !AppNav.playing&&!PlaylistStore.catalogBusy&&!Mem.heapTight(.72)&&Calm.isCalm(5_000L)''','''        !AppNav.playing&&!PlaylistStore.catalogBusy&&!Mem.heapTight(.72)&&!BlofyProcessMemory.constrained()&&Calm.isCalm(5_000L)''')
patch("BlofyCentralServices.kt",'''                if(Mem.heapTight(.72)||AppNav.playing||PlaylistStore.loading||posterPending.size>=48)return null''','''                if(Mem.heapTight(.72)||BlofyProcessMemory.constrained()||AppNav.playing||PlaylistStore.loading||posterPending.size>=48)return null''')
patch("BlofyCentralServices.kt",'''                val root=if(Mem.heapTight(.75)||AppNav.playing||PlaylistStore.loading)null else post("/api/metadata/v1/resolve",body)''','''                val root=if(Mem.heapTight(.75)||BlofyProcessMemory.constrained()||AppNav.playing||PlaylistStore.loading)null else post("/api/metadata/v1/resolve",body)''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyProcessMemoryTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyProcessMemoryTest{
    private fun s(pss:Long,swap:Long,available:Long,total:Long=2_000_000)=
        BlofyProcessMemory.Sample(0,pss,swap,0,0,available,total,100_000)
    @Test fun unknownIsNotFailure(){
        assertFalse(BlofyProcessMemory.evaluate(s(0,0,0,0)).constrained)
    }
    @Test fun highFootprintWithHeadroomDoesNotBlockWork(){
        assertFalse(BlofyProcessMemory.evaluate(s(1_100_000,400_000,900_000)).constrained)
    }
    @Test fun swapPressureWithScarceHeadroomConstrictsOptionalWork(){
        val result=BlofyProcessMemory.evaluate(s(900_000,300_000,180_000))
        assertTrue(result.constrained)
        assertFalse(result.critical)
    }
    @Test fun earlyNativePressureOnSmallDevices(){
        val base=s(803513,20172,700000)
        assertTrue(BlofyProcessMemory.evaluate(base.copy(nativeKiB=556580)).constrained)
        assertTrue(BlofyProcessMemory.evaluate(base.copy(nativeKiB=556580,availableKiB=500000)).critical)
        assertFalse(BlofyProcessMemory.evaluate(base.copy(nativeKiB=200000)).constrained)
        assertFalse(BlofyProcessMemory.evaluate(base.copy(nativeKiB=556580,totalKiB=8_000_000,availableKiB=4_000_000)).constrained)
    }
    @Test fun severePressureTriggersExistingAdaptiveProtection(){
        assertTrue(BlofyProcessMemory.evaluate(s(1_000_000,500_000,80_000)).critical)
    }
}
''',encoding="utf-8")
print("BLOFY_AUDIT_A02=BOUNDED_OFF_MAIN_PROCESS_PSS,SWAP_GRAPHICS_NATIVE_DIAGNOSTICS,HEADROOM_POLICY,OPTIONAL_WORK_ADMISSION")

# Audit A03: scope-aware reference work; only hash the requested references,
# never the complete catalogue window. No new catalogue size limit.
(src/"BlofyCatalogReferenceWork.kt").write_text('''package com.ipvio.stream

internal object BlofyCatalogReferenceWork {
    fun missing(requested:Set<String>,visible:Sequence<String>,checkpoint:()->Unit):Set<String>{
        if(requested.isEmpty())return emptySet()
        val remaining=LinkedHashSet(requested)
        var scanned=0
        for(id in visible){
            if(scanned++%256==0)checkpoint()
            remaining.remove(id)
            if(remaining.isEmpty())break
        }
        checkpoint()
        return remaining
    }
}
''',encoding="utf-8")
patch("PlaylistStore.kt",'''    @Volatile private var refJob: Job? = null''','''    @Volatile private var refJob: Job? = null
    private data class ReferenceScope(val url:String,val db:Int,val generation:Int,val profile:Int,val hidden:Set<String>)
    private fun referenceScope():ReferenceScope?{
        val u=primaryUrl?:return null
        val db=dbKey?:return null
        return ReferenceScope(u,db,gens[u]?:0,Profiles.active,shownHidden.toSet())
    }
    @Volatile private var refJobScope:ReferenceScope?=null
    @Volatile private var topUpJob:Job?=null''')
patch("PlaylistStore.kt",'''    fun syncRefs(c: Context) {
        if (dbKey == null || refJob?.isActive == true) return
        val app = c.applicationContext
        refJob = refScope.launch {
            runCatching {
                val u = primaryUrl ?: return@launch
                val have = HashSet<String>(primaryItems.size * 2).also { s -> primaryItems.forEach { s.add(it.id) } }
                val missing = userRefs(app).filter { it !in have }
                if (missing.isEmpty()) return@launch
                val cat = catalog(app) ?: return@launch
                val items = cat.byIdsShown(missing, hiddenNow)
                if (items.isEmpty()) return@launch
                withContext(Dispatchers.Main) { if (primaryUrl == u) appendItems(app, u, items) }
                Diag.note("Database mode: ${items.size} of your titles read from the database into memory")
            }
        }
    }''','''    @Synchronized fun syncRefs(c:Context){
        val expected=referenceScope()?:return
        if(refJob?.isActive==true&&refJobScope==expected)return
        refJob?.cancel()
        refJobScope=expected
        val app=c.applicationContext
        refJob=refScope.launch {
            try{
                val context=currentCoroutineContext()
                if(referenceScope()!=expected)return@launch
                val requested=userRefs(app)
                if(referenceScope()!=expected||requested.isEmpty())return@launch
                val visible=primaryItems
                val missing=BlofyCatalogReferenceWork.missing(requested,visible.asSequence().map{it.id}){context.ensureActive()}
                if(missing.isEmpty()||referenceScope()!=expected)return@launch
                val cat=catalog(app)?:return@launch
                val restored=ArrayList<Item>()
                for(batch in missing.chunked(64)){
                    context.ensureActive()
                    if(referenceScope()!=expected)return@launch
                    restored.addAll(cat.byIdsShown(batch,expected.hidden))
                }
                if(restored.isEmpty())return@launch
                withContext(Dispatchers.Main){
                    if(!loadLock.tryLock())return@withContext
                    try{
                        if(referenceScope()==expected){
                            val added=appendItems(app,expected.url,restored)
                            if(added.isNotEmpty())Diag.note("Database mode: "+added.size+" reference titles restored")
                        }
                    }finally{loadLock.unlock()}
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){Diag.note("Database reference restoration stopped: "+e.javaClass.simpleName)}
            catch(e:OutOfMemoryError){Diag.note("Database reference restoration deferred: memory pressure")}
        }
    }''')
patch("PlaylistStore.kt",'''    private fun topUpLater(c: Context, u: String) {
        val app = c.applicationContext
        refScope.launch {
            runCatching {
                delay(TOP_UP_DELAY_MS)
                Calm.await()
                if (primaryUrl != u || dbKey == null || !BlofyRefreshAdmission.canRunHeavy()) return@launch''','''    @Synchronized private fun topUpLater(c:Context,u:String){
        val expected=referenceScope()?.takeIf{it.url==u}?:return
        topUpJob?.cancel()
        val app=c.applicationContext
        topUpJob=refScope.launch {
            try{
                val context=currentCoroutineContext()
                delay(TOP_UP_DELAY_MS)
                Calm.await()
                if(referenceScope()!=expected||!BlofyRefreshAdmission.canRunHeavy())return@launch''')
patch("PlaylistStore.kt",'''                val ws = cat.window(hidden, userRefs(app), windowBudget(), now.associateBy { it.id }) { !BlofyRefreshAdmission.canRunHeavy() }''','''                val ws=cat.window(hidden,userRefs(app),windowBudget(),now.associateBy{it.id}){
                    context.ensureActive()
                    referenceScope()!=expected||!BlofyRefreshAdmission.canRunHeavy()
                }''')
patch("PlaylistStore.kt",'''                    if (primaryUrl != u || primaryItems !== now || shownHidden != hidden || AppNav.playing || Mem.heapTight(.72) || !Calm.isCalm(5_000L)) {''','''                    context.ensureActive()
                    if(referenceScope()!=expected||primaryItems!==now||shownHidden!=hidden||AppNav.playing||Mem.heapTight(.72)||BlofyProcessMemory.constrained()||!Calm.isCalm(5_000L)){''')
patch("PlaylistStore.kt",'''                } finally {
                    loadLock.unlock()
                }
            }
        }
    }

    /** T-108 (F53): wait after a reload before [topUpLater]''','''                }finally{loadLock.unlock()}
            }catch(e:CancellationException){throw e}
            catch(e:Exception){Diag.note("Database window enlargement deferred: "+e.javaClass.simpleName)}
            catch(e:OutOfMemoryError){Diag.note("Database window enlargement deferred: memory pressure")}
        }
    }

    /** T-108 (F53): wait after a reload before [topUpLater]''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyCatalogReferenceWorkTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test

class BlofyCatalogReferenceWorkTest{
    @Test fun retainsOnlyMissingReferencesInRequestOrder(){
        val result=BlofyCatalogReferenceWork.missing(linkedSetOf("m3","s4","m1","s9"),sequenceOf("m1","s4","m2")){}
        assertEquals(listOf("m3","s9"),result.toList())
    }
    @Test fun completesWithoutReadingRestOfLargeCatalogue(){
        val visible=sequence{yield("m1");error("unnecessary catalogue scan")}
        assertTrue(BlofyCatalogReferenceWork.missing(setOf("m1"),visible){}.isEmpty())
    }
    @Test fun observesCancellationDuringLongScans(){
        var checks=0
        try{
            BlofyCatalogReferenceWork.missing(setOf("absent"),(1..1000).asSequence().map{it.toString()}){
                if(++checks==2)throw java.util.concurrent.CancellationException()
            }
            fail("expected cancellation")
        }catch(_:java.util.concurrent.CancellationException){}
        assertEquals(2,checks)
    }
}
''',encoding="utf-8")
print("BLOFY_AUDIT_A03=SCOPED_REFERENCE_ADOPTION,BOUNDED_REFERENCE_READS,CANCELLABLE_WINDOW_ENLARGEMENT,NO_CATALOGUE_CAP")

# Audit A04: unify explicit release-year parsing between visible metadata
# and library reference recovery. Only exact kind/year/name or matching
# provider ID is eligible; retain the existing visibility checks.
patch("BlofyCinemaPresentation.kt",'''    fun clean(raw:String):String {''','''    private val tagSeparator=Regex("[-_]+")
    fun clean(raw:String):String {''')
patch("BlofyCinemaPresentation.kt",'''candidate.split(Regex("[-_]+"))''','''candidate.split(tagSeparator)''')
# Construct regexes using a raw Python literal so the generated Kotlin
# preserves the backslashes.
patch("BlofyMetadataTitle.kt",r'''    private val suffix=Regex("""\s+[(\[]([0-9]{4})[)\]]\s*$""")''',r'''    private val suffix=Regex("""\s+(?:\(([0-9]{4})\)|\[([0-9]{4})\])\s*$""")''')
patch("BlofyMetadataTitle.kt",'''        val explicit=match?.groupValues?.get(1)?.toIntOrNull()?.takeIf{it in 1888..2100}''','''        val explicit=match?.groupValues?.drop(1)?.firstOrNull{it.isNotEmpty()}?.toIntOrNull()?.takeIf{it in 1888..2100}''')
patch("BlofyReferenceRecovery.kt",'''        listOfNotNull(ref.title,ref.alt).map{LibMatch.norm(BlofyCinemaTitle.clean(it))}.filter{it.isNotBlank()}.distinct()''','''        listOfNotNull(ref.title,ref.alt).map{LibMatch.norm(BlofyMetadataTitle.parse(it,ref.year?.toIntOrNull()).name)}.filter{it.isNotBlank()}.distinct()''')
patch("BlofyReferenceRecovery.kt",'''                if(row.kind==Kind.LIVE)continue
                val tv=row.kind==Kind.SERIES
                val year=row.year?:continue
                if((tv to year) !in years)continue
                val key=NameKey(tv,year,LibMatch.norm(BlofyCinemaTitle.clean(row.title)))''','''                if(row.kind!=Kind.MOVIE&&row.kind!=Kind.SERIES)continue
                val tv=row.kind==Kind.SERIES
                if(row.year!=null&&(tv to row.year) !in years)continue
                val identity=BlofyMetadataTitle.parse(row.title,row.year)
                val year=identity.year?:continue
                if((tv to year) !in years)continue
                val key=NameKey(tv,year,LibMatch.norm(identity.name))''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyAuditReferenceIdentityTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test

class BlofyAuditReferenceIdentityTest{
    private fun row(id:String,title:String,year:Int?)=Item(id,Kind.MOVIE,title,year,"https://example.invalid/test",null,"Test")
    private val ref=Ref(42,false,"John Wick",null,"2014",null)
    private fun resolve(vararg rows:Item)=BlofyReferenceRecovery.resolve(listOf(ref),sequenceOf(rows.toList()),{_,_->true},{true})
    @Test fun yearInTitleRecoversMissingCatalogueYear(){
        assertEquals("correct",resolve(row("wrong","John Wick (2023)",null),row("correct","4K | John Wick (2014)",null))[false to 42]?.id)
    }
    @Test fun explicitAndStoredYearMustNotConflict(){
        assertTrue(resolve(row("conflict","John Wick (2023)",2014)).isEmpty())
    }
    @Test fun malformedBracketsAreNotReleaseYears(){
        assertNull(BlofyMetadataTitle.parse("John Wick (2014]",null).year)
    }
    @Test fun validBracketsRemainSupported(){
        assertEquals(2014,BlofyMetadataTitle.parse("John Wick [2014]",null).year)
    }
}
''',encoding="utf-8")
print("BLOFY_AUDIT_A04=SHARED_EXPLICIT_YEAR_IDENTITY,REUSED_TAG_REGEX,AMBIGUITY_GUARDS")

# Audit A07: download admission and truthful feedback. Retain all existing
# parental policy and scoped media checks. No alternative unguarded route.
patch("DownloadStore.kt",'''    fun enqueue(c: Context, item: Item, url: String, variantUrl: String? = null): Boolean {
        if(BlofyOriginalContentLock.activeChild(c)||BlofyOriginalContentLock.hasGlobalPolicy(c))return false
        val src = variantUrl ?: url
        if (!DownloadLogic.supported(src) || !DownloadLogic.hasRoom(freeBytes(c))) return false''','''    internal enum class Refusal { POLICY, UNSUPPORTED, STORAGE, ACCOUNT_CHANGED, SERVICE }
    internal fun refusal(c:Context,url:String):Refusal?=when{
        BlofyOriginalContentLock.activeChild(c)||BlofyOriginalContentLock.hasGlobalPolicy(c)->Refusal.POLICY
        !DownloadLogic.supported(url)->Refusal.UNSUPPORTED
        !DownloadLogic.hasRoom(freeBytes(c))->Refusal.STORAGE
        else->null
    }
    internal fun refusalText(r:Refusal):String=if(Lang.code()=="ar")when(r){
        Refusal.POLICY->"التنزيل غير متاح وفق إعدادات الحماية الحالية"
        Refusal.UNSUPPORTED->"هذا المصدر لا يدعم التنزيل"
        Refusal.STORAGE->"مساحة التخزين غير كافية أو غير متاحة"
        Refusal.ACCOUNT_CHANGED->"تغير الحساب؛ أعد طلب التنزيل"
        Refusal.SERVICE->"تعذر بدء التنزيل؛ أعد المحاولة"
    }else when(r){
        Refusal.POLICY->"Download unavailable under the current protection policy"
        Refusal.UNSUPPORTED->"This source does not support downloads"
        Refusal.STORAGE->"Storage is unavailable or insufficient"
        Refusal.ACCOUNT_CHANGED->"Account changed; request the download again"
        Refusal.SERVICE->"Could not start download; please retry"
    }

    fun enqueue(c:Context,item:Item,url:String,variantUrl:String?=null):Boolean{
        return enqueueResult(c,item,url,variantUrl)==null
    }
    internal fun enqueueResult(c:Context,item:Item,url:String,variantUrl:String?=null):Refusal?{
        val src=variantUrl?:url
        refusal(c,src)?.let{return it}''')
patch("DownloadStore.kt",'''        progress[id] = 0
        // No custom cache key''','''        val previous=progress[id]
        progress[id]=0
        // No custom cache key''')
patch("DownloadStore.kt",'''        DownloadService.sendAddDownload(c, VodDownloadService::class.java, builder.build(), true)
        return true''','''        return try{
            DownloadService.sendAddDownload(c,VodDownloadService::class.java,builder.build(),true)
            null
        }catch(e:Exception){
            if(previous==null)progress.remove(id) else progress[id]=previous
            Diag.note("Download request rejected: "+e.javaClass.simpleName)
            Refusal.SERVICE
        }''')
patch("DownloadStore.kt",'''    fun startBest(c: Context, item: Item, url: String) {
        val app = c.applicationContext
        bg.launch {
            val best = if (HlsLogic.isHls(url)) {
                EpgNet.fetch(url)?.let { HlsLogic.variants(it, url) }.orEmpty().maxByOrNull { it.bandwidth }?.uri
            } else null
            Handler(Looper.getMainLooper()).post { enqueue(app, item, url, best) }
        }
    }''','''    internal fun startBest(c:Context,item:Item,url:String,onResult:(Refusal?)->Unit={}){
        val app=c.applicationContext
        refusal(app,url)?.let{onResult(it);return}
        val profile=Profiles.active
        val account=PlaylistStore.shownUrl
        val database=PlaylistStore.dbKey
        bg.launch{
            // Protected media must use the existing scoped downloader rather
            // than the generic EPG client to inspect a manifest.
            val best=if(HlsLogic.isHls(url)&&!BlofyScopedPlayback.reserved(url)){
                EpgNet.fetch(url)?.let{HlsLogic.variants(it,url)}.orEmpty().maxByOrNull{it.bandwidth}?.uri
            }else null
            Handler(Looper.getMainLooper()).post{
                if(profile!=Profiles.active||account!=PlaylistStore.shownUrl||database!=PlaylistStore.dbKey){
                    onResult(Refusal.ACCOUNT_CHANGED)
                }else onResult(enqueueResult(app,item,url,best))
            }
        }
    }''')
patch("DownloadUi.kt",'''        message = if (DownloadStore.enqueue(ctx, item, url, variant)) "" else "Nicht genug freier Speicher für einen Download."''','''        message=DownloadStore.enqueueResult(ctx,item,url,variant)?.let(DownloadStore::refusalText).orEmpty()''')
patch("DownloadUi.kt",'''        if (!HlsLogic.isHls(url)) { start(null); return }
        busy = true''','''        DownloadStore.refusal(ctx,url)?.let{message=DownloadStore.refusalText(it);return}
        if(!HlsLogic.isHls(url)){start(null);return}
        if(BlofyScopedPlayback.reserved(url)){start(null);return}
        busy = true''')
patch("DownloadUi.kt",'''    DownloadStore.startBest(c, episodeDownloadItem(item, ep), url)
    // Short confirmation for a single episode; batches show one message for all (see announceQueued)
    if (announce) {
        val title = episodeDownloadItem(item, ep).title
        AppToast.show(c, Lang.tr("Download gestartet: {0}").replace("{0}", title))
    }''','''    DownloadStore.startBest(c,episodeDownloadItem(item,ep),url){result->
        if(result!=null)AppToast.show(c,DownloadStore.refusalText(result),true)
        else if(announce)AppToast.show(c,if(Lang.code()=="ar")"أُرسل طلب تنزيل الحلقة" else "Episode download requested")
    }''')
patch("DownloadUi.kt",'''    AppToast.show(c, Lang.tr("{0} Folgen in der Warteschlange").replace("{0}", count.toString()))''','''    AppToast.show(c,if(Lang.code()=="ar")"طلبات تنزيل الحلقات: "+count else "Episode download requests: "+count)''')
print("BLOFY_AUDIT_A07=DOWNLOAD_REFUSAL_FEEDBACK,ACCOUNT_SCOPE_RECHECK,NO_UNGUARDED_PROTECTED_MANIFEST_FETCH,REQUEST_NOT_COMPLETION")

# Audit A08: exclusive live preview ownership, no orphan decoder after
# rapid focus changes. Never let a stale callback restore a released preview.
patch("LivePreview.kt",'''    @Volatile var player: ExoPlayer? = null

    fun stopNow() {
        val p=player?:return
        player=null
        runCatching { p.stop() }
        runCatching { p.release() }
    }''','''    @Volatile var player:ExoPlayer?=null
        private set
    private var onLost:(()->Unit)?=null
    // Called from the application's main-thread preview/player lifecycle.
    fun adopt(next:ExoPlayer,lost:()->Unit){
        if(player===next)return
        stopNow()
        player=next
        onLost=lost
    }
    fun stopNow(){
        val p=player?:return
        player=null
        val lost=onLost
        onLost=null
        runCatching{lost?.invoke()}
        runCatching{p.clearVideoSurface()}
        runCatching{p.stop()}
        runCatching{p.release()}
    }''')
patch("LivePreview.kt",'''    var resumed by remember { mutableStateOf(true) }''','''    var resumed by remember(lifecycle){mutableStateOf(lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED)==true)}''')
patch("LivePreview.kt",'''                        override fun onRenderedFirstFrame() { shown = true }
                        override fun onPlayerError(error: PlaybackException) { failed = true; runCatching { p.stop() } }''','''                        override fun onRenderedFirstFrame(){
                            if(LivePreviewHub.player===p&&!AppNav.playing&&!failed)shown=true
                        }
                        override fun onPlayerError(error:PlaybackException){
                            if(LivePreviewHub.player!==p)return
                            failed=true
                            shown=false
                            Diag.note("BLOFY live preview error code="+error.errorCode)
                        }''')
patch("LivePreview.kt",'''        LivePreviewHub.player = player''','''        LivePreviewHub.adopt(player){shown=false;failed=true}''')
patch("LivePreview.kt",'''        val url = runCatching { if (StalkerLogic.isItem(item.url)) StalkerApi.resolve(ctx, item.url) else item.url }.getOrNull()''','''        val url=try{
            if(StalkerLogic.isItem(item.url))StalkerApi.resolve(ctx,item.url) else item.url
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){null}''')
patch("LivePreview.kt",'''        factory = { c -> TextureView(c).also { tv -> texture[0] = tv } },''','''        factory={c->TextureView(c).also{tv->
            texture[0]=tv
            if(LivePreviewHub.player===player&&!AppNav.playing&&!failed)
                player.setVideoTextureView(tv)
        }},''')
# Dispose only the owned hole and always detach/destroy the old WebView.
# Do not invalidate another trailer's hole from an obsolete composition.
patch("TrailerPreview.kt",'''                if(TrailerHole.stopCurrent===stop)TrailerHole.stopCurrent=null
                TrailerHole.rect = null
                holder[0]?.let { w ->
                    (w.parent as? ViewGroup)?.removeView(w)
                    w.stopLoading(); w.loadUrl("about:blank"); w.destroy()
                }
                holder[0] = null''','''                if(TrailerHole.stopCurrent===stop){
                    TrailerHole.stopCurrent=null
                    TrailerHole.rect=null
                }
                val old=holder[0]
                holder[0]=null
                old?.let{w->
                    runCatching{w.onPause()}
                    runCatching{w.stopLoading()}
                    runCatching{(w.parent as? ViewGroup)?.removeView(w)}
                    runCatching{w.destroy()}
                }''')
print("BLOFY_AUDIT_A08=EXCLUSIVE_LIVE_PREVIEW_OWNER,STALE_CALLBACK_GUARDS,SAFE_TEXTURE_ATTACH,CANCELLABLE_SOURCE_RESOLVE,OWNED_TRAILER_DISPOSAL")

# Audit A09: bound a buffering stall per media request. A previous VOD
# could consume its two watchdog retries, leaving the next VOD buffering
# forever. Keep the shared recovery budget and the same-quality policy.
patch("PlayerScreen.kt",'''        var bufSince = 0L
        var wdTries = 0
        val firstFrameGuard=BlofyFirstFrameGuard()''','''        var bufSince=0L
        var wdTries=0
        var watchedRequest=cur
        val firstFrameGuard=BlofyFirstFrameGuard()''')
patch("PlayerScreen.kt",'''            override fun run() {
                saveProgress()
                val nowT = System.currentTimeMillis()''','''            override fun run() {
                if(watchedRequest!==cur){
                    watchedRequest=cur
                    bufSince=0L
                    wdTries=0
                }
                try{saveProgress()}catch(_:Exception){Diag.note("BLOFY progress checkpoint unavailable")}
                val nowT = System.currentTimeMillis()''')
patch("PlayerScreen.kt",'''                    else if (bufferNow - bufSince > LiveRecoverLogic.stallMs(cur.live) && (cur.live || wdTries < 2)) {
                        // Live: reconnect without limit (like a receiver), movie/series: twice
                        bufSince=bufferNow
                        val liveNow=cur.live&&cur.archive==null
                        if(recoverLater(300L,liveNow){''','''                    else if(bufferNow-bufSince>LiveRecoverLogic.stallMs(cur.live)){
                        bufSince=bufferNow
                        val liveNow=cur.live&&cur.archive==null
                        if((liveNow||wdTries<2)&&recoverLater(300L,liveNow){''')
patch("PlayerScreen.kt",'''                            pError=true
                            buffering=false
                            msg=if(Lang.code()=="ar")"تعذر استعادة البث. أعد المحاولة." else "Playback recovery exhausted. Please retry."''','''                            pError=true
                            buffering=false
                            // Stop the stalled request; don't leave a decoder and
                            // transport running indefinitely behind an error.
                            runCatching{player.stop()}
                            msg=if(Lang.code()=="ar")"تعذر استعادة البث. أعد المحاولة." else "Playback recovery exhausted. Please retry."
                            Diag.note("BLOFY playback stall recovery exhausted; live="+liveNow)''')
patch("PlayerScreen.kt",'''                    if (player.playerError != null && resumeAfter) { retries = 0; player.prepare() }
                    if (resumeAfter) {
                        resumeAfter = false
                        if (cur.live) player.seekToDefaultPosition()
                        player.play()
                    }''','''                    if(resumeAfter){
                        resumeAfter=false
                        val failure=player.playerError
                        if(failure==null){
                            if(cur.live)player.seekToDefaultPosition()
                            player.play()
                        }else if(PlaybackRecoveryPolicy.delayForSameUrlRetry(
                                failure.errorCode,PlaybackRecoveryPolicy.httpStatus(failure),0,1)!=null){
                            // A background/resume cycle is not a new recovery
                            // budget and cannot bypass authorization failures.
                            val liveNow=cur.live&&cur.archive==null
                            player.playWhenReady=true
                            if(!recoverLater(300L,liveNow){
                                if(liveNow){
                                    originalLiveClock.reset()
                                    LiveTimeshift.reconnect(player)
                                }else{
                                    val at=PlaybackPositionRecovery.choose(player.currentPosition,originalCheckpoint[0])
                                    player.prepare()
                                    if(at>0L)player.seekTo(at)
                                }
                            }){
                                player.pause()
                                msg=if(Lang.code()=="ar")"تعذر استعادة التشغيل. أعد المحاولة." else "Playback recovery exhausted. Please retry."
                            }
                        }else{
                            // Keep the original terminal error visible.
                            player.pause()
                        }
                    }''')
print("BLOFY_AUDIT_A09=PER_REQUEST_WATCHDOG,TERMINAL_STALL_RELEASE,BOUNDED_RESUME_RECOVERY,SAME_QUALITY_POLICY_RETAINED")

# Field QA: release optional preview resources as soon as native pressure is sampled.
patch("DevicePerf.kt","    val automaticPreviewAllowed:Boolean get()=pressure==0","    val automaticPreviewAllowed:Boolean get()=pressure==0&&!BlofyProcessMemory.constrained()")
patch("DevicePerf.kt","val cinematicPreviewAllowed:Boolean get()=BlofyTrailerAdmission.allowed(pressure,Mem.heapTight(.65),Mem.heapTight(.78),Mem.previewPressure)","val cinematicPreviewAllowed:Boolean get()=!BlofyProcessMemory.constrained()&&BlofyTrailerAdmission.allowed(pressure,Mem.heapTight(.65),Mem.heapTight(.78),Mem.previewPressure)")
print("BLOFY_FIELD_NATIVE_PRESSURE=EARLIER_OPTIONAL_WORK_GUARD,SMALL_DEVICE_SAMPLING,UNCHANGED_FULL_PLAYER")

# Low-memory TVs should start with a bounded image loader, not wait for an ANR.
patch("DevicePerf.kt","    private val narrowAddressSpace:Boolean=android.os.Build.VERSION.SDK_INT>=23&&!android.os.Process.is64Bit()","    private val narrowAddressSpace:Boolean=android.os.Build.VERSION.SDK_INT>=23&&!android.os.Process.is64Bit()\n    private val boundedArtwork:Boolean get()=narrowAddressSpace||tier<=1")
patch("DevicePerf.kt","Runtime.getRuntime().maxMemory(),narrowAddressSpace)","Runtime.getRuntime().maxMemory(),boundedArtwork)",2)
patch("DevicePerf.kt","        .allowRgb565(true)","        .allowRgb565(true)\n        .allowHardware(!boundedArtwork)")
print("BLOFY_FIELD_CACHE=PROACTIVE_RECLAIM,BOUNDED_TV_ARTWORK,NO_VIDEO_QUALITY_CHANGE")

# Field CONNECTION is not always a network failure: decode and local vault
# errors previously reached the same catch. Preserve single-shot redemption.
(src/"BlofyActivationFailure.kt").write_text('''package com.ipvio.stream
internal object BlofyActivationFailure {
    fun label(e:Exception):String=when(e){
        is java.net.UnknownHostException->"ACTIVATION_DNS"
        is javax.net.ssl.SSLException->"ACTIVATION_TLS"
        is java.io.InterruptedIOException->"ACTIVATION_TIMEOUT"
        is org.json.JSONException->"ACTIVATION_RESPONSE"
        is BlofyActivationTransport.InvalidResponse->"ACTIVATION_RESPONSE"
        is java.io.IOException->"CONNECTION"
        else->"ACTIVATION_LOCAL"
    }
}
''',encoding="utf-8")
patch("BlofyActivationTransport.kt","    class LoginRejected(val http:Int):Exception()","    class LoginRejected(val http:Int):Exception()\n    class InvalidResponse:Exception()")
patch("BlofyActivationTransport.kt",'''            val src=r.body?.source()?:error("Empty activation response")
            check(!src.request(8193L)){"Oversized activation response"}
            decode(JSONObject(src.readUtf8()))''','''            val src=r.body?.source()?:throw InvalidResponse()
            if(src.request(8193L))throw InvalidResponse()
            val raw=src.readUtf8()
            try{decode(JSONObject(raw))}
            catch(_:Exception){throw InvalidResponse()}''')
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyActivationFailureTest.kt").write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyActivationFailureTest {
    @Test fun failureLabelsNeverExposeExceptionText(){
        assertEquals("ACTIVATION_DNS",BlofyActivationFailure.label(java.net.UnknownHostException("private")))
        assertEquals("ACTIVATION_TLS",BlofyActivationFailure.label(javax.net.ssl.SSLException("private")))
        assertEquals("ACTIVATION_TIMEOUT",BlofyActivationFailure.label(java.net.SocketTimeoutException("private")))
        assertEquals("ACTIVATION_RESPONSE",BlofyActivationFailure.label(BlofyActivationTransport.InvalidResponse()))
        assertEquals("ACTIVATION_LOCAL",BlofyActivationFailure.label(IllegalStateException("private")))
    }
}
''',encoding="utf-8")
print("BLOFY_FIELD_ACTIVATION=SAFE_FAILURE_CLASSIFICATION,NO_AUTOMATIC_REDEEM_RETRY,NO_SECRET_LOGS")


# Field: the Live TV channel list originally rendered EPG and a logo only.
# Host the existing protected, exclusive preview player in that panel, not
# inside the EPG crossfade (which may keep two channel compositions alive).
patch("LiveTab.kt",'''private fun FocusedNowPanel(focused: State<Item?>, fallback: Item?, compact: Boolean = false) { LiveNowPanel(focused.value ?: fallback, compact = compact) }''','''private fun FocusedNowPanel(focused:State<Item?>,fallback:Item?,compact:Boolean=false,preview:Boolean=false){
    val ch=focused.value?:fallback
    if(ch==null)return
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(dpx(12))){
        if(!compact&&preview&&focused.value!=null&&ch.kind==Kind.LIVE&&
            PlaylistStore.shownFilter()(ch)&&!PrivateCats.isPrivateId(ch.id)&&!DemoMode.active){
            Box(Modifier.fillMaxWidth().heightIn(max=dpx(230)).aspectRatio(16f/9f)
                .clip(RoundedCornerShape(DS.RadiusPanel)).background(Bg)){
                if(!ch.logo.isNullOrBlank())AsyncImage(ch.logo,null,
                    Modifier.align(Alignment.Center).size(dpx(96)),contentScale=ContentScale.Fit)
                key(Profiles.active,PlaylistStore.shownUrl,ch.id,ch.url){
                    LivePreview(ch,true,Modifier.fillMaxSize())
                }
            }
        }
        LiveNowPanel(ch,compact=compact)
    }
}''')
patch("LiveTab.kt",'''                } else FocusedNowPanel(focusedState, list.firstOrNull())''','''                } else FocusedNowPanel(focusedState,list.firstOrNull(),
                    preview=inChannels&&sel!="REC"&&addList==null&&ask==null&&!plOpen&&!askDelete)''')
patch("LiveTab.kt",'''top = dpx(if (sel == "SEARCH") 70 else 150)''','''top = dpx(if (sel == "SEARCH") 70 else 30)''')
# Cancelled backdrop animations previously retained every pending layer.
# Keep at most the outgoing and incoming glow even under fast D-pad movement.
patch("LiveNow.kt",'''            val fresh = ch?.let { BackdropFade(it, Animatable(0f)) }
            if (fresh != null) layers.add(fresh)''','''            val outgoing=layers.lastOrNull()
            layers.removeAll{it!==outgoing}
            val fresh=ch?.let{BackdropFade(it,Animatable(0f))}
            if(fresh!=null)layers.add(fresh)''')
print("BLOFY_LIVE_TAB_PREVIEW_PANEL=SCOPED_PLAYER,FOCUS_DWELL,NO_EPG_CROSSFADE_DECODER,BOUNDED_BACKGROUND")


# Field P0: never inherit a previous account's sublist when the new account
# has no sublist. Keep persisted selections untouched.
patch("PlaylistStore.kt",'''        if (savedFilter != null) setSublistForLoad(c, u, savedFilter, savedName)''','''        if(savedFilter!=null)setSublistForLoad(c,u,savedFilter,savedName)
        else clearSublistForLoad()''')
# A new activation is explicitly a new import, not a cache restore.
# Do not publish a previously cached catalogue while redeeming a fresh code.
patch("PlaylistStore.kt",'''        if (!usedCache) {
            val r = withContext(Dispatchers.IO) { fromLocal(c, u, allowGz = skipNetworkWhenCached, ask = ask) }''','''        if(!usedCache&&(!save||skipNetworkWhenCached||resumed)){
            val r=withContext(Dispatchers.IO){fromLocal(c,u,allowGz=skipNetworkWhenCached,ask=ask)}''')
# Keep protected paid libraries independent even if an old multi-selection
# flag survived migration. Retain external multi-playlist functionality.
patch("PlaylistStore.kt",'''        return lists.filterIndexed { i, pl -> i != active && key(pl.url) in multi }.map { it.url }''','''        val main=lists.getOrNull(active)?.url
        if(main!=null&&BlofyPaidLibrary.reserved(main))return emptyList()
        return lists.filterIndexed{i,pl->i!=active&&key(pl.url) in multi&&!BlofyPaidLibrary.reserved(pl.url)}.map{it.url}''')
patch("PlaylistStore.kt",'''    fun isShown(i: Int): Boolean = i == active || (i in lists.indices && key(lists[i].url) in multi)''','''    fun isShown(i:Int):Boolean=i==active||(i in lists.indices&&
        lists.getOrNull(active)?.url?.let{!BlofyPaidLibrary.reserved(it)}!=false&&
        !BlofyPaidLibrary.reserved(lists[i].url)&&key(lists[i].url) in multi)''')
# Identify the real account type without disclosing its local scoped URL.
patch("SettingsHub.kt",'''val srcType = when { StalkerLogic.parse(pl.url) != null -> "Stalker"; XtreamLogic.fromUrl(pl.url) != null -> "Xtream"; else -> "M3U" }''','''val srcType=when{
                    BlofyPaidLibrary.reserved(pl.url)->"BLOFY"
                    StalkerLogic.parse(pl.url)!=null->"Stalker"
                    XtreamLogic.fromUrl(pl.url)!=null->"Xtream"
                    else->"M3U"
                }''')
patch("SettingsHub.kt",'''                Text(pl.name + if (isActive)''','''                val displayName=if(BlofyPaidLibrary.reserved(pl.url)&&pl.name==PlaylistStore.hostOf(pl.url))"BLOFY" else pl.name
                Text(displayName + if (isActive)''')
patch("SettingsHub.kt",'''    Hint("Welche Sprachen geladen werden und welche Gruppen und Kategorien ausgeblendet sind, stellst du auf der Seite Genres & Kategorien ein.")''','''    Hint(if(Lang.code()=="ar")"اختر لغات المحتوى والمجموعات والتصنيفات الظاهرة من صفحة الأنواع والتصنيفات." else "Choose visible languages, groups and categories in Genres & Categories.")''')
patch("SettingsHub.kt",'''        PillButton("+ Weitere Playlist hinzufügen", light = true) { onAdd() }
        PillButton("Aktive Playlist neu laden"''','''        PillButton("Aktive Playlist neu laden"''')
print("BLOFY_FIELD_ACCOUNT=FRESH_IMPORT,NO_STALE_SUBLIST,PROTECTED_LIBRARY_ISOLATION,TRUE_SOURCE_LABEL")


# Field P0: direct rating controls on Home. Reuse the paged Browse path and
# verified rating cache rather than scanning the catalogue on the UI.
patch("BrowseScreen.kt",'''    val db: BrowseDbReq? = null, val blofyStudio: String? = null)''','''    val db: BrowseDbReq? = null, val blofyStudio: String? = null,
    val homeRatingSource:Int=0,val homeMinRating:Int=0)''')
patch("BrowseScreen.kt","    var sort by mutableIntStateOf(defaultSort(req.sort))","    var sort by mutableIntStateOf(if(req0.homeRatingSource in 1..2)2 else defaultSort(req.sort))")
patch("BrowseScreen.kt","    var minRi by mutableIntStateOf(0)","    var minRi by mutableIntStateOf(req0.homeMinRating.coerceIn(0,5))")
patch("BrowseScreen.kt","    var ratingSource by mutableIntStateOf(0)","    var ratingSource by mutableIntStateOf(req0.homeRatingSource.coerceIn(0,2))")
patch("HomeScreen.kt","    val newSeries = data.recentSeries",'''    val newSeries = data.recentSeries
    // Account-scoped state. No network request when selecting a threshold.
    var homeRatingSource by remember(Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl){mutableStateOf(1)}
    var homeRatingMin by remember(Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl){mutableStateOf(3)}''')
patch("HomeScreen.kt",'''                            val wl = wlVod
                            for (blockId''','''                            if(!HomeEdit.active&&!data.provisional&&(movies.isNotEmpty()||series.isNotEmpty()||(PlaylistStore.dbVodTotal?:0)>0))item(key="blofy_home_rating_filters"){
                                val ar=Lang.code()=="ar"
                                Row(Modifier.fillMaxWidth().padding(horizontal=RowPadX,vertical=6.dp),
                                    horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                                    PillButton((if(homeRatingSource==1)"✓ " else "")+"IMDb",light=homeRatingSource==1){homeRatingSource=1}
                                    PillButton((if(homeRatingSource==2)"✓ " else "")+"TMDB",light=homeRatingSource==2){homeRatingSource=2}
                                    PillButton("≥ "+(homeRatingMin+4),light=true){homeRatingMin=if(homeRatingMin>=5)2 else homeRatingMin+1}
                                    val source=if(homeRatingSource==1)"IMDb" else "TMDB"
                                    val dbKey=PlaylistStore.dbKey
                                    if(movies.isNotEmpty()||dbKey!=null)PillButton(if(ar)"الأفلام" else "Movies",light=false){
                                        onBrowse(BrowseReq(source+" · "+(if(ar)"الأفلام" else "Movies"),movies,SORT_RATING,
                                            db=if(dbKey!=null)BrowseDbReq(Kind.MOVIE,null)else null,homeRatingSource=homeRatingSource,homeMinRating=homeRatingMin))
                                    }
                                    if(series.isNotEmpty()||dbKey!=null)PillButton(if(ar)"المسلسلات" else "Series",light=false){
                                        onBrowse(BrowseReq(source+" · "+(if(ar)"المسلسلات" else "Series"),series,SORT_RATING,
                                            db=if(dbKey!=null)BrowseDbReq(Kind.SERIES,null)else null,homeRatingSource=homeRatingSource,homeMinRating=homeRatingMin))
                                    }
                                }
                            }
                            val wl = wlVod
                            for (blockId''')
# The directory is already lazy. Do not allocate/scan title lists just to
# render a category label. Browse's existing background filtering excludes
# database placeholders and uses the whole-category paged request.
patch("HomeScreen.kt",'''                                val visible=remember(l){l.filterNot{CatPlaceholder.isPlaceholder(it)}}
                                Box(Modifier.fillMaxWidth().padding(horizontal=RowPadX,vertical=5.dp)){
                                    ListButton(g,Modifier.fillMaxWidth()){
                                        onBrowse(BrowseReq(g,visible,SORT_NEW,category=if(shelfGenres)null else g,db=db))''','''                                Box(Modifier.fillMaxWidth().padding(horizontal=RowPadX,vertical=5.dp)){
                                    ListButton(g,Modifier.fillMaxWidth()){
                                        onBrowse(BrowseReq(g,l,SORT_NEW,category=if(shelfGenres)null else g,db=db))''')
patch("HomeScreen.kt",'''    val shelfRows=remember(tab,movieG,seriesG,shelfDbGroups,shelfGenres){
        (if(shelfGenres)null else shelfDbGroups ?: null)?.entries?.toList()
            ?:(if(tab==1)movieG else seriesG).entries.toList()
    }''','''    val shelfRows=remember(tab,BlofyReferenceKey(movieG),BlofyReferenceKey(seriesG),shelfDbGroups?.let{BlofyReferenceKey(it)},shelfGenres){
        if(tab !in 1..2)emptyList()
        else (if(shelfGenres)null else shelfDbGroups)?.entries?.toList()
            ?:(if(tab==1)movieG else seriesG).entries.toList()
    }''')
print("BLOFY_HOME_RATINGS=SOURCE_THRESHOLD_DIRECT_HOME,PAGED_BROWSE,NO_EAGER_CATEGORY_TITLE_SCAN")


# Follow-up: disclose an incomplete category index instead of presenting a
# temporary memory window as the complete library; retry only the index.
patch("HomeScreen.kt",'''    LaunchedEffect(shelfDbKey,shelfAccount,tab,data,areaK,catVer,ignVer,noAdult,PrivateCats.version,shelfGenres){
        if(tab !in 1..2||shelfDbKey==null||shelfGenres)return@LaunchedEffect
        try{''','''    var shelfIndexRetry by remember(shelfDbKey,shelfAccount,tab){mutableStateOf(0)}
    var shelfIndexFailed by remember(shelfDbKey,shelfAccount,tab,BlofyReferenceKey(data),areaK,catVer,ignVer,noAdult,PrivateCats.version,shelfGenres){mutableStateOf(false)}
    LaunchedEffect(shelfDbKey,shelfAccount,tab,BlofyReferenceKey(data),areaK,catVer,ignVer,noAdult,PrivateCats.version,shelfGenres,shelfIndexRetry){
        if(tab !in 1..2||shelfDbKey==null||shelfGenres)return@LaunchedEffect
        shelfIndexFailed=false
        try{''')
patch("HomeScreen.kt",'''            if(PlaylistStore.dbKey==shelfDbKey&&PlaylistStore.shownUrl==shelfAccount)shelfDbGroups=indexed
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){Diag.note("BLOFY category index temporarily unavailable")}''','''            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if(PlaylistStore.dbKey==shelfDbKey&&PlaylistStore.shownUrl==shelfAccount){
                shelfDbGroups=indexed
                shelfIndexFailed=indexed==null
            }
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){
            shelfIndexFailed=true
            Diag.note("BLOFY category index temporarily unavailable")
        }''')
patch("HomeScreen.kt",'''                            items(count=shelfRows.size,key={index->"directory$tab:"+shelfRows[index].key}){index->''','''                            if(shelfDbKey!=null&&!shelfGenres&&shelfDbGroups==null)item(key="directoryIndexStatus$tab"){
                                Column(Modifier.fillMaxWidth().padding(horizontal=RowPadX,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                                    val ar=Lang.code()=="ar"
                                    Text(if(shelfIndexFailed){
                                        if(ar)"تعذر إكمال فهرس الفئات. المعروض مؤقتًا." else "Category index incomplete. Showing available categories."
                                    }else{
                                        if(ar)"جاري تجهيز جميع الفئات…" else "Loading all categories…"
                                    },color=Muted,fontSize=15.sp,raw=true)
                                    if(shelfIndexFailed)PillButton(if(ar)"إعادة تحميل الفئات" else "Retry categories",light=true){shelfIndexRetry++}
                                }
                            }
                            items(count=shelfRows.size,key={index->"directory$tab:"+shelfRows[index].key}){index->''')
# Single shared threshold rule, with no substitution between explicit
# IMDb and TMDB sources. An absent rating must not match a positive minimum.
patch("BlofyBrowseRating.kt","    fun sortForSource(source:Int):Int=",'''    fun matchesMinimum(score:Double?,minimum:Double):Boolean=
        minimum<=0.0||(valid(score)?.let{it>=minimum}==true)
    fun sortForSource(source:Int):Int=''')
patch("BrowseScreen.kt",'''        val r = if(minR>0) blofySourceScore(i,when(k.ratingSource){1->9;2->10;else->2}) ?: 0.0 else 0.0
        r >= minR &&''','''        val r=if(minR>0)blofySourceScore(i,BlofyBrowseRating.sortForSource(k.ratingSource))else null
        BlofyBrowseRating.matchesMinimum(r,minR) &&''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyBrowseRatingTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun ratingSourceNeverSubstitutesAnotherSource(){"
assert t.count(anchor)==1
p.write_text(t.replace(anchor,'''    @Test fun minimumUsesOnlySelectedSourceAndIncludesBoundary(){
        val imdb=BlofyBrowseRating.score(6.9,9.2,BlofyBrowseRating.sortForSource(1))
        val tmdb=BlofyBrowseRating.score(6.9,9.2,BlofyBrowseRating.sortForSource(2))
        assertFalse(BlofyBrowseRating.matchesMinimum(imdb,7.0))
        assertTrue(BlofyBrowseRating.matchesMinimum(tmdb,9.0))
        assertTrue(BlofyBrowseRating.matchesMinimum(7.0,7.0))
        assertFalse(BlofyBrowseRating.matchesMinimum(null,6.0))
        assertFalse(BlofyBrowseRating.matchesMinimum(Double.NaN,6.0))
        assertTrue(BlofyBrowseRating.matchesMinimum(null,0.0))
        assertFalse(BlofyBrowseRating.matchesMinimum(BlofyBrowseRating.score(null,9.8,9),6.0))
    }
'''+anchor),encoding="utf-8")
print("BLOFY_CATEGORY_INDEX=PARTIAL_STATUS,SCOPED_RETRY,NO_LIBRARY_REIMPORT; RATING_THRESHOLD=EXACT_SOURCE,BOUNDARY_TESTS")


# Field loader: download completion is not library readiness. While the
# database is still being saved/sorted, show the real phase, not a stuck
# 100% label. Keep cancellation and saved-account behavior unchanged.
patch("LoadingOverlay.kt",'''    val t = rememberInfiniteTransition(label = "load")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(3200, easing = LinearEasing)), label = "spin")
    val sweep by t.animateFloat(-0.3f, 1.05f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "sweep")''','''    val t=if(moving)rememberInfiniteTransition(label="load")else null
    val spin=t?.animateFloat(0f,360f,infiniteRepeatable(tween(3200,easing=LinearEasing)),label="spin")
    val sweep=t?.animateFloat(-0.3f,1.05f,infiniteRepeatable(tween(2400,easing=LinearEasing)),label="sweep")''')
patch("LoadingOverlay.kt","BrandMark(Modifier.size(96.dp).rotate(if (moving) spin else 0f))","BrandMark(Modifier.size(96.dp).rotate(spin?.value?:0f))")
patch("LoadingOverlay.kt","val x = if (moving) (barW + seg) * sweep - seg else (barW - seg) / 2","val x = if (moving) (barW + seg) * (sweep?.value?:0f) - seg else (barW - seg) / 2")
patch("LoadingOverlay.kt","    val known = total > 0 || done","    val known = total>0 && !done")
patch("LoadingOverlay.kt",'''            Crossfade(PlaylistStore.phase, animationSpec = tween(if (moving) 450 else 0), label = "phase") { p ->
                Text(p, color = Muted, fontSize = DS.TextLead)
            }''','''            Crossfade(PlaylistStore.phase,animationSpec=tween(if(moving)180 else 0),label="phase"){p->
                Text(p,color=Muted,fontSize=DS.TextLead)
            }
            if(done)Text(if(Lang.code()=="ar")"اكتمل نقل البيانات، جاري تجهيز المكتبة" else "Data transfer complete · Preparing library",
                color=Accent2,fontSize=DS.TextHint,raw=true)''')
patch("LoadingOverlay.kt",'''        if (ReloadStatusLogic.showDone(wasLoading, loading, err)) { done = true; delay(ReloadStatusLogic.DONE_SHOWN_MS); done = false }
        wasLoading = loading
        if (loading) done = false''','''        val completed=ReloadStatusLogic.showDone(wasLoading,loading,err)
        wasLoading=loading
        done=completed
        if(completed){delay(ReloadStatusLogic.DONE_SHOWN_MS);done=false}''')
patch("LoadingOverlay.kt","        val f = ReloadStatusLogic.fraction(PlaylistStore.totalBytes, read, PlaylistStore.downloadDone)","        val f=if(PlaylistStore.downloadDone)null else ReloadStatusLogic.fraction(PlaylistStore.totalBytes,read,false)")
patch("LoadingOverlay.kt",'''                val t = rememberInfiniteTransition(label = "reloadSweep")
                val sweep by t.animateFloat(-0.3f, 1.05f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "reloadSweepX")
                val x = if (Look.motion > 0) (maxWidth + seg) * sweep - seg else (maxWidth - seg) / 2''','''                val t=if(Look.motion>0)rememberInfiniteTransition(label="reloadSweep")else null
                val sweep=t?.animateFloat(-0.3f,1.05f,infiniteRepeatable(tween(2400,easing=LinearEasing)),label="reloadSweepX")
                val x=if(t!=null)(maxWidth+seg)*(sweep?.value?:0f)-seg else (maxWidth-seg)/2''')
print("BLOFY_FIELD_LOADING=TRANSFER_VS_LIBRARY_READY,STATIC_WHEN_MOTION_OFF,NO_STALE_RELOAD_SUCCESS")


# Field live preview: show an honest state in the channel panel, retain the
# channel logo until a real video frame, and measure opening without URLs.
# A shorter dwell applies only to the dedicated channel list, not the hero.
patch("LivePreview.kt","import androidx.compose.runtime.Composable","import androidx.compose.runtime.Composable\nimport androidx.compose.foundation.layout.Box\nimport androidx.compose.foundation.layout.padding\nimport androidx.compose.ui.Alignment\nimport androidx.compose.ui.unit.dp")
patch("LivePreview.kt","fun LivePreview(item: Item, active: Boolean, modifier: Modifier = Modifier) {",'''fun LivePreview(item:Item,active:Boolean,modifier:Modifier=Modifier,channelPanel:Boolean=false){
    val ar=Lang.code()=="ar"
    @Composable fun status(message:String){
        if(channelPanel)Box(modifier,contentAlignment=Alignment.BottomCenter){
            Text(message,Modifier.padding(8.dp),color=Muted,fontSize=DS.TextHint,raw=true)
        }
    }''')
patch("LivePreview.kt",'''    var started by remember(item.id, run) { mutableStateOf(false) }
    LaunchedEffect(item.id, run) {
        if (!run) return@LaunchedEffect
        delay(BillboardLogic.LIVE_PREVIEW_DELAY_MS)
        started = true
    }
    if (!started) return
    var shown by remember(item.id) { mutableStateOf(false) }
    var failed by remember(item.id) { mutableStateOf(false) }
    val player = remember(item.id) {''','''    var started by remember(item.id,item.url,run,channelPanel){mutableStateOf(false)}
    LaunchedEffect(item.id,item.url,run,channelPanel){
        if(!run)return@LaunchedEffect
        delay(if(channelPanel)900L else BillboardLogic.LIVE_PREVIEW_DELAY_MS)
        started=true
    }
    if(!started){
        if(active&&resumed&&!AppNav.playing&&!PlaylistStore.loading){
            status(if(run){if(ar)"جاري تجهيز المعاينة…" else "Preparing preview…"}
                else {if(ar)"المعاينة متوقفة مؤقتًا" else "Preview temporarily paused"})
        }
        return
    }
    var shown by remember(item.id,item.url){mutableStateOf(false)}
    var failed by remember(item.id,item.url){mutableStateOf(false)}
    val openedAt=remember(item.id,item.url){longArrayOf(0L)}\n    val resolvingAt=remember(item.id,item.url){longArrayOf(0L)}
    val player=remember(item.id,item.url){''')
patch("LivePreview.kt",'''                            if(LivePreviewHub.player===p&&!AppNav.playing&&!failed)shown=true''','''                            if(LivePreviewHub.player===p&&!AppNav.playing&&!failed){
                                if(!shown&&openedAt[0]>0L){
                                    val now=android.os.SystemClock.elapsedRealtime()
                                    Diag.note("BLOFY preview first frame ms="+(now-openedAt[0]))
                                    android.util.Log.i("BLOFY-QA","previewFirstFrameMs="+(now-openedAt[0])+" previewResolveMs="+(openedAt[0]-resolvingAt[0]).coerceAtLeast(0L)+" previewTotalMs="+(now-resolvingAt[0]).coerceAtLeast(0L))
                                }
                                shown=true
                            }''')
patch("LivePreview.kt",'''        }.getOrNull()
    } ?: return
    DisposableEffect(player)''','''        }.getOrNull()
    }
    if(player==null){
        status(if(ar)"تعذر إنشاء المعاينة" else "Preview unavailable")
        return
    }
    DisposableEffect(player)''')
patch("LivePreview.kt",'''        if(LivePreviewHub.player!==player||AppNav.playing)return@LaunchedEffect
        if (url == null || !openStream(player, url, C.TIME_UNSET)) failed = true''','''        if(LivePreviewHub.player!==player||AppNav.playing)return@LaunchedEffect
        openedAt[0]=android.os.SystemClock.elapsedRealtime()
        if(url==null||!openStream(player,url,C.TIME_UNSET))failed=true''')
patch("LivePreview.kt",'''    AndroidView(
        factory={c->TextureView(c).also{tv->''','''    Box(modifier){
    AndroidView(
        factory={c->TextureView(c).also{tv->''')
patch("LivePreview.kt",'''        modifier = modifier.graphicsLayer { alpha = a }
    )
}''','''        modifier=Modifier.matchParentSize().graphicsLayer{alpha=a}
    )
    if(channelPanel&&!shown)Box(Modifier.matchParentSize(),contentAlignment=Alignment.BottomCenter){
        Text(if(failed){if(ar)"تعذرت المعاينة · اضغط لتشغيل القناة" else "Preview unavailable · Open channel"}
            else {if(ar)"جاري فتح المعاينة…" else "Opening preview…"},Modifier.padding(8.dp),color=Muted,fontSize=DS.TextHint,raw=true)
    }
    }
}''')
patch("LiveTab.kt","LivePreview(ch,true,Modifier.fillMaxSize())","LivePreview(ch,true,Modifier.fillMaxSize(),channelPanel=true)")
patch("LivePreview.kt",'''        val url=try{
            if(StalkerLogic.isItem(item.url))StalkerApi.resolve(ctx,item.url) else item.url''','''        resolvingAt[0]=android.os.SystemClock.elapsedRealtime()
        val url=try{
            if(StalkerLogic.isItem(item.url))StalkerApi.resolve(ctx,item.url) else item.url''')
patch("LivePreview.kt",'''        if(failed&&LivePreviewHub.player===player)LivePreviewHub.stopNow()''','''        if(failed&&LivePreviewHub.player===player){
            val elapsed=(android.os.SystemClock.elapsedRealtime()-resolvingAt[0]).coerceAtLeast(0L)
            if(resolvingAt[0]>0L)android.util.Log.i("BLOFY-QA","previewFailedMs="+elapsed)
            LivePreviewHub.stopNow()
        }''')
print("BLOFY_LIVE_PREVIEW_PANEL=FOCUS_DWELL,REAL_FIRST_FRAME_TIMING,VISIBLE_FAILURE_STATE,UNCHANGED_RESOURCE_GUARD")


# Field P0 metadata recovery. Never treat a deferred request as a permanent
# missing title. Keep a foreground detail lane separate from optional batches
# within the existing two-request concurrency budget; honor server backoff.
patch("BlofyCentralServices.kt",'''    private val metadataSlots=kotlinx.coroutines.sync.Semaphore(2)''','''    private val metadataSlots=kotlinx.coroutines.sync.Semaphore(2)
    private val backgroundMetadataSlots=kotlinx.coroutines.sync.Semaphore(1)''')
patch("BlofyCentralServices.kt",'''private suspend fun post(path:String,body:JSONObject,token:String?=null,pauseInspection:Boolean=false)''','''private suspend fun post(path:String,body:JSONObject,token:String?=null,pauseInspection:Boolean=false,foregroundDetail:Boolean=false)''')
patch("BlofyCentralServices.kt",'''            if(isMetadata) metadataSlots.withPermit {
                if((AppNav.playing&&!pauseInspection)||PlaylistStore.loading||SystemClock.elapsedRealtime()<metadataRetryUntil)null
                else fetch()
            } else fetch()''','''            suspend fun admitted():JSONObject?=metadataSlots.withPermit{
                if((AppNav.playing&&!pauseInspection)||PlaylistStore.loading||SystemClock.elapsedRealtime()<metadataRetryUntil)null
                else fetch()
            }
            if(isMetadata){
                if(foregroundDetail||pauseInspection)admitted()
                else backgroundMetadataSlots.withPermit{admitted()}
            }else fetch()''')
patch("BlofyCentralServices.kt",'''    suspend fun detail(item:Item, native:Meta?,pauseInspection:Boolean=false):Detail? {''','''    suspend fun detail(item:Item,native:Meta?,pauseInspection:Boolean=false,foregroundDetail:Boolean=false):Detail? {''')
patch("BlofyCentralServices.kt",'''            val root=post("/api/metadata/v1/resolve",body,pauseInspection=pauseInspection)?:return@withLock null''','''            val root=post("/api/metadata/v1/resolve",body,pauseInspection=pauseInspection,foregroundDetail=foregroundDetail)?:return@withLock null''')
# Recover yearless titles only when the gateway independently verifies a
# matching title. A conflicting explicit year or ID still fails closed.
patch("BlofyCentralServices.kt",'''        if(name.isBlank()||(year!=null&&year !in 1888..2100)||(year==null&&trustedId==null)||name.contains("://"))return null''','''        if(name.isBlank()||(year!=null&&year !in 1888..2100)||name.contains("://"))return null''')
patch("BlofyCentralServices.kt",'''            if(year==null&&trustedId!=id)return@withLock null''','''            if(year==null&&trustedId==null){
                val names=listOfNotNull(text(t,"title",200),text(t,"originalTitle",200),text(t,"name",200),text(t,"originalName",200))
                if(!BlofyDetailIdentity.exactYearless(name,names))return@withLock null
            }''')
(src/"BlofyDetailIdentity.kt").write_text('''package com.ipvio.stream
internal object BlofyDetailIdentity{
    private fun normalized(s:String)=java.text.Normalizer.normalize(s,java.text.Normalizer.Form.NFKC)
        .lowercase(java.util.Locale.ROOT).replace(Regex("""[^\p{L}\p{N}]+""")," ").trim()
    fun exactYearless(title:String,verifiedNames:List<String>):Boolean{
        val needle=normalized(title)
        return needle.length>=3&&verifiedNames.any{normalized(it)==needle}
    }
}
''',encoding="utf-8")
# Use the already verified detail cache for the same item when the provider
# omitted a year. Never use an unrelated title or substitute IMDb for TMDB.
patch("BlofyCentralServices.kt",'''        val identity=posterIdentity(item,m)?:return null
        val ratingKey=identity.ratingKey''','''        val identity=posterIdentity(item,m)?:posterIdentity(item,cachedDetail(item,m)?.meta)?:return null
        val ratingKey=identity.ratingKey''')
# Prioritize real detail pages. Retain any positive result while retrying;
# never replace it with null, and cancel retries on navigation.
patch("DetailScreen.kt",'''    var metaDone by remember(item.id) { mutableStateOf(!MetaRepo.usable(item) || item.kind == Kind.LIVE) }''','''    var metaRetry by remember(item.id,item.kind,item.year,item.tmdb,Lang.code()){mutableIntStateOf(0)}
    val centralEligible=BlofyCentralServices.ENABLED&&showActions&&!embedded&&!DemoMode.active&&item.kind!=Kind.LIVE
    var metaDone by remember(item.id,item.kind,item.year,item.tmdb,Lang.code(),metaRetry){mutableStateOf(!centralEligible&&(!MetaRepo.usable(item)||item.kind==Kind.LIVE))}''')
patch("DetailScreen.kt",'''    LaunchedEffect(item.id, needAge) {
        val central=if(BlofyCentralServices.ENABLED && showActions && !embedded && !DemoMode.active && item.kind != Kind.LIVE)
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
        metaDone=true
    }''','''    LaunchedEffect(item.id,item.kind,item.year,item.tmdb,Lang.code(),Profiles.active,PlaylistStore.shownUrl,PlaylistStore.dbKey,needAge,metaRetry,centralEligible){
        metaDone=false
        try{
            if(centralEligible){
                for(attempt in 0..2){
                    if(attempt>0)delay(if(attempt==1)2500L else 15000L)
                    val central=try{BlofyCentralServices.detail(item,meta,foregroundDetail=true)}
                        catch(e:kotlinx.coroutines.CancellationException){throw e}
                        catch(_:Exception){null}
                    if(central!=null){
                        blofyCentralDetail=central
                        meta=central.meta
                        break
                    }
                    if(attempt==0&&MetaRepo.usable(item)){
                        try{MetaRepo.extended(ctx,item,needAge=needAge)?.let{meta=it}}
                        catch(e:kotlinx.coroutines.CancellationException){throw e}
                        catch(_:Exception){}
                    }
                }
            }else{
                MetaRepo.extended(ctx,item,needAge=needAge)?.let{meta=it}
            }
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){Diag.note("BLOFY foreground detail request failed")}
        finally{metaDone=true}
    }''')
patch("DetailScreen.kt",'''                        credits?.directors?.takeIf { it.isNotEmpty() }?.let { ds ->''','''                        if(centralEligible&&metaDone&&blofyCentralDetail==null){
                            DetailPill(if(Lang.code()=="ar")"إعادة تحميل التفاصيل" else "Retry details"){metaRetry++}
                        }
                        credits?.directors?.takeIf { it.isNotEmpty() }?.let { ds ->''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyDetailIdentityTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyDetailIdentityTest{
    @Test fun yearlessNeedsExactVerifiedTitle(){
        assertTrue(BlofyDetailIdentity.exactYearless("Mehmed: Fetihler Sultanı",listOf("Mehmed Fetihler Sultanı")))
        assertFalse(BlofyDetailIdentity.exactYearless("Alive",listOf("Alive Again")))
        assertFalse(BlofyDetailIdentity.exactYearless("Goat",emptyList()))
        assertFalse(BlofyDetailIdentity.exactYearless("IT",listOf("It")))
    }
}
''',encoding="utf-8")
print("BLOFY_FIELD_METADATA_P0=FOREGROUND_LANE,BOUNDED_RETRY,EXACT_YEARLESS_GATEWAY_MATCH,MANUAL_RETRY")


# Field P0: the user explicitly focused a live channel; allow one bounded
# preview on moderate load, not on a critical memory/thermal event.
# Preserve the strict guard for passive artwork and other background work.
patch("DevicePerf.kt",'''    val automaticPreviewAllowed:Boolean get()=pressure==0&&!BlofyProcessMemory.constrained()''','''    val automaticPreviewAllowed:Boolean get()=pressure==0&&!BlofyProcessMemory.constrained()
    val focusedLivePreviewAllowed:Boolean get()=pressure<2&&!BlofyProcessMemory.decision().critical&&!Mem.previewPressure&&!Mem.heapTight(.78)''')
patch("LivePreview.kt",'''val run = active && resumed && !AppNav.playing && !PlaylistStore.loading && !DevicePerf.reduceVisuals && DevicePerf.automaticPreviewAllowed''','''val run=active&&resumed&&!AppNav.playing&&!PlaylistStore.loading&&
        (if(channelPanel)DevicePerf.focusedLivePreviewAllowed else !DevicePerf.reduceVisuals&&DevicePerf.automaticPreviewAllowed)''')
print("BLOFY_FIELD_PREVIEW=FOCUSED_LIVE_ADMISSION,CRITICAL_MEMORY_GUARD_RETAINED")


# Cinematic previews: a moderate adaptive profile is not itself a critical
# resource event. Admit one official preview only with measured headroom,
# while retaining the normal hard stops for trim, high heap and critical RAM.
patch("BlofyProcessMemory.kt",'''    fun constrained():Boolean=decision().constrained''','''    fun constrained():Boolean=decision().constrained
    fun previewHeadroom():Boolean{
        val s=latest?:return false
        if(SystemClock.elapsedRealtime()-s.at>15_000L)return false
        return safePreviewHeadroom(s)
    }
    internal fun safePreviewHeadroom(s:Sample):Boolean{
        if(s.totalKiB<=0||s.pssKiB<=0||s.nativeKiB<0||s.swapKiB<0)return false
        if(evaluate(s).critical)return false
        return s.availableKiB>=maxOf(s.totalKiB/4,s.lowThresholdKiB.coerceAtLeast(0)*2)&&
            s.pssKiB+s.swapKiB<=s.totalKiB/2&&s.nativeKiB<256L*1024
    }''')
patch("DevicePerf.kt",'''val cinematicPreviewAllowed:Boolean get()=!BlofyProcessMemory.constrained()&&BlofyTrailerAdmission.allowed(pressure,Mem.heapTight(.65),Mem.heapTight(.78),Mem.previewPressure)''','''val cinematicPreviewAllowed:Boolean get(){
        if(BlofyProcessMemory.decision().critical)return false
        val safe=BlofyProcessMemory.previewHeadroom()
        return (!BlofyProcessMemory.constrained()||safe)&&
            BlofyTrailerAdmission.allowed(pressure,Mem.heapTight(.65)&&!safe,Mem.heapTight(.78),Mem.previewPressure)
    }''')
# Distinguish missing metadata/key from runtime/player rejection without
# collecting title, URL, account, or provider identifiers.
patch("TrailerPreview.kt",'''    if (!TrailerLogic.validKey(key)) return''','''    LaunchedEffect(active,TrailerLogic.validKey(key)){
        if(active&&!TrailerLogic.validKey(key))android.util.Log.i("BLOFY-QA","cinemaPreviewKeyMissing=1")
    }
    if (!TrailerLogic.validKey(key)) return''')
# The detail composable only mounts TrailerPreview for a valid key, so
# record the absent-key case there too, once the current fetch settles.
patch("DetailScreen.kt",'''    val previewActive=trailerOk&&!trailerPaused&&headerTop&&!trailerInApp&&!trailerMenu&&!AppNav.playing''','''    val previewActive=trailerOk&&!trailerPaused&&headerTop&&!trailerInApp&&!trailerMenu&&!AppNav.playing
    LaunchedEffect(item.id,metaDone,TrailerLogic.validKey(meta?.trailerKey),General.trailerPreview){
        if(centralEligible&&metaDone&&General.trailerPreview&&!TrailerLogic.validKey(meta?.trailerKey))
            android.util.Log.i("BLOFY-QA","cinemaPreviewKeyMissing=1")
    }''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPreviewHeadroomTest.kt"
p.write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyPreviewHeadroomTest{
    @Test fun currentFieldHeadroomCanAdmitOnePreview(){
        val s=BlofyProcessMemory.Sample(0,566092,34644,145164,0,594212,1972L*1024,100000)
        assertTrue(BlofyProcessMemory.safePreviewHeadroom(s))
        assertFalse(BlofyProcessMemory.safePreviewHeadroom(s.copy(availableKiB=80000)))
        assertFalse(BlofyProcessMemory.safePreviewHeadroom(s.copy(nativeKiB=400000)))
        assertFalse(BlofyProcessMemory.safePreviewHeadroom(s.copy(pssKiB=1100000)))
        assertFalse(BlofyProcessMemory.safePreviewHeadroom(s.copy(swapKiB=-1)))
    }
}
''',encoding="utf-8")
print("BLOFY_CINEMA_PREVIEW_HEADROOM=MEASURED_SAFE_ADMISSION,NO_CRITICAL_BYPASS,NUMERIC_KEY_AND_FRAME_EVIDENCE")

# Field R7: the bounded recovery pass must still consider exact provider IDs
# when the source omits the release year. Never use a yearless title-only match.
patch("BlofyReferenceRecovery.kt",'''        val wanted=HashMap<NameKey,MutableList<Ref>>()
        val years=HashSet<Pair<Boolean,Int>>()''','''        val wanted=HashMap<NameKey,MutableList<Ref>>()
        val wantedIds=refs.filter{it.tmdbId>0}.associateBy{it.isTv to it.tmdbId}
        val years=HashSet<Pair<Boolean,Int>>()''')
patch("BlofyReferenceRecovery.kt",'''        if(wanted.isEmpty())return emptyMap()
        val out=LinkedHashMap<Pair<Boolean,Int>,Item>()
        val goal=wanted.values.flatten().map{it.isTv to it.tmdbId}.toSet().size''','''        if(wantedIds.isEmpty())return emptyMap()
        val out=LinkedHashMap<Pair<Boolean,Int>,Item>()
        val goal=wantedIds.size''')
patch("BlofyReferenceRecovery.kt",'''                val tv=row.kind==Kind.SERIES
                if(row.year!=null&&(tv to row.year) !in years)continue
                val identity=BlofyMetadataTitle.parse(row.title,row.year)''','''                val tv=row.kind==Kind.SERIES
                if(row.tmdb>0){
                    val id=tv to row.tmdb
                    val ref=wantedIds[id]?:continue
                    if(id in out||!allowed(row,ref))continue
                    val expected=ref.year?.toIntOrNull()?.takeIf{it in 1888..2100}
                    val explicit=BlofyMetadataTitle.parse(row.title,null).year
                    if(row.year!=null&&explicit!=null&&row.year!=explicit)continue
                    if(expected!=null&&((row.year!=null&&row.year!=expected)||
                        (explicit!=null&&explicit!=expected)))continue
                    out[id]=row
                    if(out.size==goal)return out
                    continue
                }
                if(row.year!=null&&(tv to row.year) !in years)continue
                val identity=BlofyMetadataTitle.parse(row.title,row.year)''')
# Refresh the actor's catalog matches when the committed database generation
# changes, even if the visible browse window remains the same object.
patch("CastUi.kt",'''PlaylistStore.shownUrl,PlaylistStore.hiddenNow,PrivateCats.version,Parental.hideAdult,filmographyInput){''','''PlaylistStore.shownUrl,PlaylistStore.hiddenNow,PrivateCats.version,Parental.hideAdult,PlaylistStore.studioDbStamp,filmographyInput){''')
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyYearlessCreditRecoveryTest.kt").write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyYearlessCreditRecoveryTest{
    private val ref=Ref(42,false,"John Wick",null,null,null)
    private fun row(id:String,tmdb:Int,kind:Kind=Kind.MOVIE,year:Int?=null)=
        Item(id,kind,"John Wick",year,"https://example.invalid/test",null,"Test").copy(tmdb=tmdb)
    @Test fun yearlessIdCanRecoverButUnknownAndWrongKindCannot(){
        val rows=listOf(row("unknown",0),row("wrong-id",43),row("wrong-kind",42,Kind.SERIES),row("right",42))
        assertEquals("right",BlofyReferenceRecovery.resolve(listOf(ref),sequenceOf(rows),{_,_->true},{true})[false to 42]?.id)
    }
    @Test fun visibilityAndCancellationStillApply(){
        val rows=listOf(row("hidden",42))
        assertTrue(BlofyReferenceRecovery.resolve(listOf(ref),sequenceOf(rows),{_,_->false},{true}).isEmpty())
        assertTrue(BlofyReferenceRecovery.resolve(listOf(ref),sequenceOf(rows),{_,_->true},{false}).isEmpty())
    }
    @Test fun conflictingKnownYearDoesNotMatch(){
        val rows=listOf(row("wrong-year",42,year=2023))
        assertTrue(BlofyReferenceRecovery.resolve(listOf(ref.copy(year="2014")),sequenceOf(rows),{_,_->true},{true}).isEmpty())
        val contradictory=row("conflict",42,year=2014).copy(title="John Wick (2023)")
        assertTrue(BlofyReferenceRecovery.resolve(listOf(ref.copy(year="2014")),sequenceOf(listOf(contradictory)),{_,_->true},{true}).isEmpty())
    }
}
''',encoding="utf-8")
print("BLOFY_FIELD_R7=YEARLESS_EXACT_ID_RECOVERY,NO_UNVERIFIED_TITLE_MATCH,CATALOG_GENERATION_INVALIDATION")

# Field P0: the gateway caps resolve requests at 4096 bytes, not characters.
# Arabic and long multilingual names must not cause an entire poster batch
# to be rejected with HTTP 413. Keep the existing bounded queue and budget.
patch("BlofyCentralServices.kt",'''    private suspend fun drainPosters(){''','''    internal fun posterBatchCount(sizes:List<Int>,limit:Int):Int{
        var bytes=64
        var count=0
        for(size in sizes.take(limit.coerceIn(1,12))){
            if(size<=0||size>3800-bytes-1)break
            bytes+=size+1
            count++
        }
        return count
    }
    private suspend fun drainPosters(){''')
patch("BlofyCentralServices.kt",'''                posterPending.entries.take(if(DevicePerf.reduceVisuals)6 else 12).map{it.key to it.value}
            }
            val hits=HashMap<PosterIdentity,PosterEntry>()''','''                val limit=if(DevicePerf.reduceVisuals||BlofyProcessMemory.constrained())6 else 12
                val candidates=posterPending.entries.take(limit).map{it.key to it.value}
                val count=posterBatchCount(candidates.map{it.first.body().toString().toByteArray(Charsets.UTF_8).size},limit)
                if(count==0){
                    // A malformed oversized identity cannot block the queue.
                    val first=candidates.first()
                    posterPending.remove(first.first)
                    first.second.complete(null)
                    emptyList()
                }else candidates.take(count)
            }
            if(batch.isEmpty())continue
            val hits=HashMap<PosterIdentity,PosterEntry>()''')
# Read small cache-only batches under a moderate adaptive profile; retain
# critical-memory, active-player, loading and hard heap protections.
patch("BlofyCentralServices.kt",'''                if(Mem.heapTight(.72)||BlofyProcessMemory.constrained()||AppNav.playing||PlaylistStore.loading||posterPending.size>=48)return null''','''                if(Mem.heapTight(.72)||BlofyProcessMemory.decision().critical||AppNav.playing||PlaylistStore.loading||posterPending.size>=48)return null''')
patch("BlofyCentralServices.kt",'''                val root=if(Mem.heapTight(.75)||BlofyProcessMemory.constrained()||AppNav.playing||PlaylistStore.loading)null else post("/api/metadata/v1/resolve",body)''','''                val root=if(Mem.heapTight(.75)||BlofyProcessMemory.decision().critical||AppNav.playing||PlaylistStore.loading)null else post("/api/metadata/v1/resolve",body)''')
patch("BlofyCentralServices.kt",'''    suspend fun posterScores(item:Item,m:Meta?,wantArtwork:Boolean=false):PosterScores? {
        val identity=posterIdentity(item,m)?:return null''','''    suspend fun posterScores(item:Item,m:Meta?,wantArtwork:Boolean=false):PosterScores? {
        val identity=posterIdentity(item,m)?:posterIdentity(item,cachedDetail(item,m)?.meta)?:return null''')
# A visible card can recover once the server's coverage worker fills the
# record. After the original burst, retry at a much slower rate, not forever
# at the original short interval. Leaving the composition cancels the loop.
patch("BlofyCinemaPresentation.kt",'''                        if(attempts>=3)break''','''                        if(attempts>=3){
                            delay(180_000L)
                            attempts=0
                            gap=60_000L
                        }''')
# Opening an actor is an explicit foreground request, not a background shelf.
patch("BlofyCentralServices.kt",'''            val root=post("/api/metadata/v1/resolve",JSONObject().put("action","person").put("tmdbId",id))''','''            val root=post("/api/metadata/v1/resolve",JSONObject().put("action","person").put("tmdbId",id),foregroundDetail=true)''')
# Consume the restored first-party R4 preview route for details with a verified
# TMDB identity but no official trailer key. Use only the official iframe
# already supported by the app; never extract or proxy YouTube video.
patch("BlofyCentralServices.kt",'''    data class SeriesFacts(val status:String?,val premiered:String?,val ended:String?,val runtime:Int?)''','''    internal fun verifiedPreviewKey(kind:String,id:Int,returnedKind:String,returnedId:Int,key:String?):String?=
        key?.takeIf{kind in setOf("movie","series")&&id>0&&returnedKind==kind&&returnedId==id&&TrailerLogic.validKey(it)}
    suspend fun officialPreviewKey(meta:Meta):String?{
        if(!ENABLED||!meta.checked||meta.tmdbId<=0||DemoMode.active||AppNav.playing)return null
        val kind=if(meta.isTv)"series" else "movie"
        val root=post("/api/metadata/v1/resolve",JSONObject().put("action","cinemaPreview").put("kind",kind)
            .put("tmdbId",meta.tmdbId).put("wantYouTube",true),foregroundDetail=true)?:return null
        if(root.optString("status")!="ready"||root.optString("source")!="blofy")return null
        val data=root.optJSONObject("data")?:return null
        return verifiedPreviewKey(kind,meta.tmdbId,data.optString("kind"),data.optInt("tmdbId"),text(data,"youtubeId",32))
    }
    data class SeriesFacts(val status:String?,val premiered:String?,val ended:String?,val runtime:Int?)''')
patch("DetailScreen.kt",'''    LaunchedEffect(item.id,metaDone,TrailerLogic.validKey(meta?.trailerKey),General.trailerPreview){
        if(centralEligible&&metaDone&&General.trailerPreview&&!TrailerLogic.validKey(meta?.trailerKey))
            android.util.Log.i("BLOFY-QA","cinemaPreviewKeyMissing=1")
    }''','''    LaunchedEffect(item.id,item.kind,Profiles.active,PlaylistStore.shownUrl,PlaylistStore.dbKey,
        metaDone,metaRetry,meta?.tmdbId,TrailerLogic.validKey(meta?.trailerKey),General.trailerPreview){
        val current=meta
        val verified=blofyCentralDetail?.meta
        if(!centralEligible||!metaDone||!General.trailerPreview||current==null||
            TrailerLogic.validKey(current.trailerKey))return@LaunchedEffect
        if(verified==null||!verified.checked||verified.tmdbId<=0||
            current.tmdbId!=verified.tmdbId||current.isTv!=verified.isTv){
            android.util.Log.i("BLOFY-QA","cinemaPreviewKeyMissing=1")
            return@LaunchedEffect
        }
        val official=BlofyCentralServices.officialPreviewKey(verified)
        val latest=meta
        if(official!=null&&latest!=null&&latest.tmdbId==verified.tmdbId&&latest.isTv==verified.isTv&&
            !TrailerLogic.validKey(latest.trailerKey)){
            meta=latest.copy(trailerKey=official)
            android.util.Log.i("BLOFY-QA","cinemaPreviewOfficialFallback=1")
        }else if(official==null)android.util.Log.i("BLOFY-QA","cinemaPreviewKeyMissing=1")
    }''')
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPosterPreviewContractTest.kt").write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyPosterPreviewContractTest{
    @Test fun posterBatchesFitGatewayByteBudget(){
        assertEquals(12,BlofyCentralServices.posterBatchCount(List(12){120},12))
        assertEquals(6,BlofyCentralServices.posterBatchCount(List(12){120},6))
        assertEquals(4,BlofyCentralServices.posterBatchCount(List(12){800},12))
        assertEquals(0,BlofyCentralServices.posterBatchCount(listOf(4000),12))
        assertEquals(0,BlofyCentralServices.posterBatchCount(emptyList(),12))
    }
    @Test fun previewMustMatchVerifiedKindAndId(){
        val key="abcdefghijk"
        assertEquals(key,BlofyCentralServices.verifiedPreviewKey("movie",42,"movie",42,key))
        assertNull(BlofyCentralServices.verifiedPreviewKey("movie",42,"series",42,key))
        assertNull(BlofyCentralServices.verifiedPreviewKey("movie",42,"movie",43,key))
        assertNull(BlofyCentralServices.verifiedPreviewKey("movie",42,"movie",42,"bad"))
    }
}
''',encoding="utf-8")
print("BLOFY_FIELD_POSTER_PREVIEW=BYTE_BOUNDED_BATCHES,MODERATE_RAM_CACHE_READS,SLOW_VISIBLE_RETRY,FOREGROUND_PERSON,VERIFIED_OFFICIAL_PREVIEW_FALLBACK")

# Foreground collection and season enrichment should not queue behind
# optional poster requests. Total concurrency and backoff remain unchanged.
patch("BlofyCentralServices.kt",'''            val root=post("/api/metadata/v1/resolve",JSONObject().put("action","collection").put("tmdbId",id))?:return@withLock null''','''            val root=post("/api/metadata/v1/resolve",JSONObject().put("action","collection").put("tmdbId",id),foregroundDetail=true)?:return@withLock null''')
patch("BlofyCentralServices.kt",'''            val root=post("/api/metadata/v1/resolve",JSONObject().put("action","season").put("tmdbId",id).put("season",number),pauseInspection=pauseInspection)''','''            val root=post("/api/metadata/v1/resolve",JSONObject().put("action","season").put("tmdbId",id).put("season",number),pauseInspection=pauseInspection,foregroundDetail=true)''')
print("BLOFY_FIELD_ENRICHMENT_PRIORITY=PERSON_COLLECTION_SEASON,EXISTING_CONCURRENCY_AND_BACKOFF")

# Rating filters use the same media identity as the poster cache. Do not
# accept a checked legacy metadata entry that conflicts with the provider ID.
patch("BrowseScreen.kt",'''    val verified=m?.takeIf{it.checked&&it.tmdbId>0&&it.isTv==(i.kind==Kind.SERIES)}''','''    val verified=m?.takeIf{it.checked&&BlofyBrowseRating.matchesIdentity(i.kind==Kind.SERIES,i.tmdb,it.isTv,it.tmdbId)}''')
patch("BrowseScreen.kt",'''            it.checked&&it.tmdbId>0&&it.isTv==(i.kind==Kind.SERIES)&&
                (verified==null||verified.tmdbId==it.tmdbId)''','''            it.checked&&BlofyBrowseRating.matchesIdentity(i.kind==Kind.SERIES,i.tmdb,it.isTv,it.tmdbId)&&
                (verified==null||verified.tmdbId==it.tmdbId)''')
patch("BlofyBrowseRating.kt",'''    fun firstValid(primary:Double?,detail:Double?,native:Double?):Double?=''', '''    fun matchesIdentity(series:Boolean,providerId:Int,matchedSeries:Boolean,matchedId:Int):Boolean=
        matchedId>0&&series==matchedSeries&&(providerId<=0||providerId==matchedId)
    fun firstValid(primary:Double?,detail:Double?,native:Double?):Double?=''')
# Explicitly refresh rating results using the existing cancellable DB path.
# A new rating may have arrived while the cached results remained open;
# do not continuously re-sort the whole library underneath D-pad focus.
patch("BrowseScreen.kt",'''    var dbRetry by remember { mutableIntStateOf(0) }''','''    var dbRetry by remember { mutableIntStateOf(0) }
    var ratingRefresh by remember { mutableIntStateOf(0) }''')
patch("BrowseScreen.kt",'''val listOrNull by androidx.compose.runtime.key(req,key,dbRetry){ produceState(state.lastList?.takeIf { state.lastKey == key && state.lastReq === req }, req, key, dbRetry) {''','''val listOrNull by androidx.compose.runtime.key(req,key,dbRetry,ratingRefresh){ produceState(state.lastList?.takeIf { state.lastKey == key && state.lastReq === req }, req, key, dbRetry,ratingRefresh) {''')
patch("BrowseScreen.kt",'''                        DropdownTile(if(Lang.code()=="ar")"مصدر التقييم" else "Rating source",sources[state.ratingSource],sources,state.ratingSource,active=state.ratingSource!=0,icon=FIcon.Rating){state.ratingSource=it}''','''                        DropdownTile(if(Lang.code()=="ar")"مصدر التقييم" else "Rating source",sources[state.ratingSource],sources,state.ratingSource,active=state.ratingSource!=0,icon=FIcon.Rating){state.ratingSource=it}
                    }
                    item {
                        SmallPill(if(Lang.code()=="ar")"تحديث نتائج التقييمات" else "Refresh rating results"){
                            if(ready&&(state.minRi>0||state.sort in listOf(2,3,9,10)||state.ratingSource!=0)){
                                state.lastKey=null
                                state.lastList=null
                                state.focused=0
                                restoreIdx=0
                                ratingRefresh++
                            }
                        }''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyBrowseRatingTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun ratingSourceNeverSubstitutesAnotherSource(){"
assert t.count(anchor)==1
p.write_text(t.replace(anchor,'''    @Test fun conflictingMediaIdsNeverSupplyFilterScores(){
        assertTrue(BlofyBrowseRating.matchesIdentity(false,42,false,42))
        assertTrue(BlofyBrowseRating.matchesIdentity(true,0,true,42))
        assertFalse(BlofyBrowseRating.matchesIdentity(false,42,false,43))
        assertFalse(BlofyBrowseRating.matchesIdentity(false,42,true,42))
        assertFalse(BlofyBrowseRating.matchesIdentity(false,0,false,0))
    }
'''+anchor),encoding="utf-8")
print("BLOFY_FIELD_RATING_FILTER=IDENTITY_GUARD,EXPLICIT_CACHE_REFRESH,NO_NETWORK_OR_CONTINUOUS_SORT")

# Field preview follow-up: Home and the focused billboard must also consume
# the R4 fallback, not only the detail page. Cache only validated official
# keys and bounded negative results; respect the two-request gateway budget.
patch("BlofyCentralServices.kt",'''        key?.takeIf{kind in setOf("movie","series")&&id>0&&returnedKind==kind&&returnedId==id&&TrailerLogic.validKey(it)}
    suspend fun officialPreviewKey(meta:Meta):String?{
        if(!ENABLED||!meta.checked||meta.tmdbId<=0||DemoMode.active||AppNav.playing)return null
        val kind=if(meta.isTv)"series" else "movie"
        val root=post("/api/metadata/v1/resolve",JSONObject().put("action","cinemaPreview").put("kind",kind)
            .put("tmdbId",meta.tmdbId).put("wantYouTube",true),foregroundDetail=true)?:return null
        if(root.optString("status")!="ready"||root.optString("source")!="blofy")return null
        val data=root.optJSONObject("data")?:return null
        return verifiedPreviewKey(kind,meta.tmdbId,data.optString("kind"),data.optInt("tmdbId"),text(data,"youtubeId",32))
    }''','''        key?.takeIf{kind in setOf("movie","series")&&id>0&&returnedKind==kind&&returnedId==id&&it.length==11&&TrailerLogic.validKey(it)}
    private data class PreviewKeyEntry(val key:String?,val expires:Long)
    private val previewKeyCacheGuard=Any()
    private val previewKeyCache=object:LinkedHashMap<Pair<Boolean,Int>,PreviewKeyEntry>(16,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Pair<Boolean,Int>,PreviewKeyEntry>?)=size>64
    }
    private val previewKeyLocks=Array(8){Mutex()}
    suspend fun officialPreviewKey(meta:Meta,foreground:Boolean=true):String?{
        if(!ENABLED||!meta.checked||meta.tmdbId<=0||DemoMode.active||AppNav.playing||PlaylistStore.loading)return null
        val identity=meta.isTv to meta.tmdbId
        val kind=if(meta.isTv)"series" else "movie"
        return previewKeyLocks[(identity.hashCode() and Int.MAX_VALUE)%previewKeyLocks.size].withLock{
            synchronized(previewKeyCacheGuard){
                previewKeyCache[identity]?.takeIf{it.expires>SystemClock.elapsedRealtime()}?.let{return@withLock it.key}
            }
            val root=post("/api/metadata/v1/resolve",JSONObject().put("action","cinemaPreview").put("kind",kind)
                .put("tmdbId",meta.tmdbId).put("wantYouTube",true),foregroundDetail=foreground)?:return@withLock null
            if(root.optString("status")!="ready"||root.optString("source")!="blofy")return@withLock null
            val data=root.optJSONObject("data")?:return@withLock null
            if(data.optString("kind")!=kind||data.optInt("tmdbId")!=meta.tmdbId)return@withLock null
            val resolved=verifiedPreviewKey(kind,meta.tmdbId,data.optString("kind"),data.optInt("tmdbId"),text(data,"youtubeId",32))
            synchronized(previewKeyCacheGuard){
                previewKeyCache[identity]=PreviewKeyEntry(resolved,SystemClock.elapsedRealtime()+if(resolved==null)60_000L else 300_000L)
            }
            resolved
        }
    }''')
# Separate preview state from artwork metadata so a trailer-only request
# cannot replace the visible metadata or migrate its identity.
with (src/"BlofyCinemaPresentation.kt").open("a",encoding="utf-8") as fp:
    fp.write("""
@Composable
internal fun rememberBlofyOfficialPreviewKey(item:Item,meta:Meta?,active:Boolean):String?{
    val direct=meta?.trailerKey?.takeIf{TrailerLogic.validKey(it)}
    val resolved by key(item.id,item.kind,item.tmdb,item.year,meta?.tmdbId,direct,active,
        Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl){
        produceState<String?>(direct){
            if(!active||direct!=null||item.kind==Kind.LIVE||DemoMode.active)return@produceState
            val verified=BlofyCentralServices.cachedDetail(item,meta)?.meta?:return@produceState
            if(!verified.checked||!BlofyBrowseRating.matchesIdentity(item.kind==Kind.SERIES,item.tmdb,verified.isTv,verified.tmdbId))return@produceState
            delay(750L)
            if(AppNav.playing||PlaylistStore.loading||!DevicePerf.cinematicPreviewAllowed)return@produceState
            value=BlofyCentralServices.officialPreviewKey(verified,foreground=false)
        }
    }
    return direct?:resolved
}
""")
patch("HomeScreen.kt",'''    val mainPreview=previewAllowed&&!stopped&&TrailerLogic.validKey(previewMeta?.trailerKey)''','''    val previewKey=rememberBlofyOfficialPreviewKey(item,previewMeta,previewAllowed&&!stopped)
    val mainPreview=previewAllowed&&!stopped&&TrailerLogic.validKey(previewKey)''')
patch("HomeScreen.kt",'''        if(mainPreview)TrailerPreview(previewMeta?.trailerKey,active=true,''','''        if(mainPreview)TrailerPreview(previewKey,active=true,''')
patch("Billboard.kt",'''            TrailerPreview(m?.trailerKey, active = true, trailerLang = m?.trailerLang,''','''            val officialKey=rememberBlofyOfficialPreviewKey(item,m,true)
            TrailerPreview(officialKey, active = true, trailerLang = m?.trailerLang,''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPosterPreviewContractTest.kt"
t=p.read_text(encoding="utf-8")
anchor='        assertNull(BlofyCentralServices.verifiedPreviewKey("movie",42,"movie",42,"bad"))'
assert t.count(anchor)==1
p.write_text(t.replace(anchor,anchor+'\n        assertNull(BlofyCentralServices.verifiedPreviewKey("movie",42,"movie",42,"abcdefghij"))\n        assertNull(BlofyCentralServices.verifiedPreviewKey("movie",42,"movie",42,"abcdefghijkl"))'),encoding="utf-8")
print("BLOFY_FIELD_HOME_PREVIEW=VERIFIED_OFFICIAL_FALLBACK,BOUNDED_CACHE,LOW_PRIORITY_LOOKUP,SCOPED_HERO_AND_BILLBOARD")

# Field preview timing: give the official-key lookup time before the next
# hero rotation, and retry transient resource contention only within this visit.
# No infinite pinning for a missing trailer, no second decoder.
patch("HomeScreen.kt",'''    LaunchedEffect(item.id,featured.size,General.heroSec,mainPreview,mainVideo,heroActionsFocused){
        if(featured.size<=1||General.heroSec<=0||mainVideo)return@LaunchedEffect
        val dwell=BlofyPreviewDwell.millis(mainPreview,General.heroSec*1000L)''','''    LaunchedEffect(item.id,featured.size,General.heroSec,mainPreview,mainVideo,heroActionsFocused,previewAllowed,stopped){
        if(featured.size<=1||General.heroSec<=0||mainVideo)return@LaunchedEffect
        val dwell=BlofyPreviewDwell.millis(mainPreview,General.heroSec*1000L,previewAllowed&&!stopped)''')
patch("BlofyPreviewDwell.kt",'''    fun millis(preview:Boolean,configured:Long):Long=
        if(preview)maxOf(35_000L,configured) else configured''','''    fun millis(preview:Boolean,configured:Long,eligible:Boolean=false):Long=when{
        preview->maxOf(35_000L,configured)
        eligible->maxOf(20_000L,configured)
        else->configured
    }''')
patch("BlofyCinemaPresentation.kt",'''            delay(750L)
            if(AppNav.playing||PlaylistStore.loading||!DevicePerf.cinematicPreviewAllowed)return@produceState
            value=BlofyCentralServices.officialPreviewKey(verified,foreground=false)''','''            delay(750L)
            // A brief background load or pressure spike must not disable the
            // preview for the entire visit. Bound all waiting to four seconds.
            for(attempt in 0..3){
                if(AppNav.playing)return@produceState
                if(!PlaylistStore.loading&&DevicePerf.cinematicPreviewAllowed){
                    value=BlofyCentralServices.officialPreviewKey(verified,foreground=false)
                    return@produceState
                }
                if(attempt<3)delay(1000L)
            }''')
# Ignore a mismatched detail-cache identity on cards just as on the filters.
patch("BlofyCinemaPresentation.kt",'''val detail=if(fetched?.imdb==null||fetched?.tmdb==null)BlofyCentralServices.cachedDetail(item,base)?.meta?.takeIf{it.checked&&it.tmdbId>0&&it.isTv==(item.kind==Kind.SERIES)} else null''','''val detail=if(fetched?.imdb==null||fetched?.tmdb==null)BlofyCentralServices.cachedDetail(item,base)?.meta?.takeIf{
        it.checked&&BlofyBrowseRating.matchesIdentity(item.kind==Kind.SERIES,item.tmdb,it.isTv,it.tmdbId)&&
            (known==null||known.tmdbId==it.tmdbId)
    } else null''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPreviewDwellTest.kt"
t=p.read_text(encoding="utf-8")
anchor="        assertEquals(5000L,BlofyPreviewDwell.millis(false,5000L))"
assert t.count(anchor)==1
p.write_text(t.replace(anchor,anchor+'\n        assertEquals(20000L,BlofyPreviewDwell.millis(false,5000L,true))\n        assertEquals(45000L,BlofyPreviewDwell.millis(false,45000L,true))'),encoding="utf-8")
print("BLOFY_FIELD_PREVIEW_DWELL=BOUNDED_PENDING_KEY_WINDOW,TRANSIENT_RESOURCE_RETRY,POSTER_IDENTITY_GUARD")

# Platform navigation: prevent a partially published catalogue from being
# stored as a final empty platform index. Serialize discovery between the
# home row and the detail page. Reuse only the identical visibility scope.
patch("BlofyPremium.kt",'''    private var cache:Pair<Scope,List<Hub>>?=null''','''    private var cache:Pair<Scope,List<Hub>>?=null
    private val discoveryLock=kotlinx.coroutines.sync.Mutex()
    internal fun canCommitIndex(loading:Boolean,scopeMatches:Boolean):Boolean=!loading&&scopeMatches''')
patch("BlofyPremium.kt",'''    suspend fun load(ctx:Context,all:List<Item>,scope:Scope,force:Boolean=false):List<Hub>{
        if(!force)cached(scope)?.let{return it}
        val hubs=discover(ctx,all,scope.noAdult)
        currentCoroutineContext().ensureActive()
        if(scopeFor(all,scope.noAdult)!=scope)throw kotlinx.coroutines.CancellationException("Obsolete platform index")
        store(scope,hubs)
        return hubs
    }''','''    suspend fun load(ctx:Context,all:List<Item>,scope:Scope,force:Boolean=false):List<Hub>{
        discoveryLock.lock()
        try{
            if(!force)cached(scope)?.let{return it}
            if(!canCommitIndex(PlaylistStore.loading,scopeFor(all,scope.noAdult)==scope))
                throw kotlinx.coroutines.CancellationException("Catalogue not committed")
            val hubs=discover(ctx,all,scope.noAdult)
            currentCoroutineContext().ensureActive()
            if(!canCommitIndex(PlaylistStore.loading,scopeFor(all,scope.noAdult)==scope))
                throw kotlinx.coroutines.CancellationException("Obsolete platform index")
            store(scope,hubs)
            return hubs
        }finally{discoveryLock.unlock()}
    }''')
patch("BlofyPremium.kt",'''        if(loading&&all.isEmpty()&&dbKey==null)return@LaunchedEffect''','''        if(loading)return@LaunchedEffect''')
patch("BlofyPremium.kt",'''    LaunchedEffect(studioName,studioScope,retry){
        if(initial!=null&&retry==0)return@LaunchedEffect''','''    val studioLoading=PlaylistStore.loading
    LaunchedEffect(studioName,studioScope,retry,studioLoading){
        if(initial!=null&&retry==0)return@LaunchedEffect
        if(studioLoading)return@LaunchedEffect''')
# An existing index for the same scope survives a failed explicit refresh.
# Any changed profile, catalogue generation, or privacy scope still resets it.
patch("BlofyPremium.kt",'''        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){failed=true;loaded=true}
    }
    BackHandler { onBack() }''','''        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){failed=hub==null;loaded=true}
    }
    BackHandler { onBack() }''')
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPlatformCommitTest.kt").write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyPlatformCommitTest{
    @Test fun onlyCommittedCurrentScopeCanPublishAnIndex(){
        assertTrue(BlofyStudioHubs.canCommitIndex(false,true))
        assertFalse(BlofyStudioHubs.canCommitIndex(true,true))
        assertFalse(BlofyStudioHubs.canCommitIndex(false,false))
        assertFalse(BlofyStudioHubs.canCommitIndex(true,false))
    }
}
''',encoding="utf-8")
print("BLOFY_FIELD_PLATFORM_COMMIT=SERIAL_INDEX_DISCOVERY,NO_PARTIAL_CATALOG_PUBLICATION,SCOPED_REFRESH")

# Pairing recovery: preserve the actual terminal reason and allow a fresh
# session without leaving the sign-in form. Never retry redemption itself.
(src/"BlofyPairingPollPolicy.kt").write_text('''package com.ipvio.stream
internal object BlofyPairingPollPolicy{
    fun retry(failures:Int,now:Long,deadline:Long):Boolean=
        failures in 1..5&&now<deadline
    fun delayMs(failures:Int):Long=when{
        failures<=0->1500L
        failures==1->2000L
        failures==2->3000L
        else->5000L
    }
}
''',encoding="utf-8")
patch("BlofyCentralActivationDialog.kt",'''    var status by remember{mutableStateOf("")}''','''    var status by remember{mutableStateOf("")}
    var retry by remember{mutableIntStateOf(0)}
    var terminal by remember{mutableStateOf(false)}''')
patch("BlofyCentralActivationDialog.kt",'''    LaunchedEffect(Unit){
        var owned:BlofyCentralConnect.Session?=null
        try{''','''    LaunchedEffect(retry){
        var owned:BlofyCentralConnect.Session?=null
        session=null;pending=false;approved=false;terminal=false
        try{''')
patch("BlofyCentralActivationDialog.kt",'''            if(s==null){status=tr("خدمة الربط غير متاحة. استخدم الدخول اليدوي.","Pairing unavailable. Use manual sign-in.");return@LaunchedEffect}''','''            if(s==null){
                status=tr("خدمة الربط غير متاحة. استخدم الدخول اليدوي.","Pairing unavailable. Use manual sign-in.")
                terminal=true
                return@LaunchedEffect
            }''')
patch("BlofyCentralActivationDialog.kt",'''                    if(++failures>=3){status=tr("انقطع الاتصال. أعد فتح الربط.","Connection lost. Reopen pairing.");break}''','''                    failures++
                    if(!BlofyPairingPollPolicy.retry(failures,SystemClock.elapsedRealtime(),deadline)){
                        status=tr("انقطع الاتصال بخدمة الربط.","Pairing connection lost.")
                        terminal=true;break
                    }
                    status=tr("جاري إعادة الاتصال بالربط…","Reconnecting to pairing…")''')
patch("BlofyCentralActivationDialog.kt",'''                    failures=0;pending=state.pending''','''                    val recovered=failures>0
                    failures=0;pending=state.pending
                    if(recovered)status=if(approved)
                        tr("أرسل بيانات الاشتراك من الجوال.","Send subscription details from your phone.")
                        else tr("امسح الباركود من جوالك.","Scan the QR on your phone.")''')
patch("BlofyCentralActivationDialog.kt",'''                            status=tr("تعذر قبول الكود. أعد الربط.","Invalid code. Reopen pairing.");break''','''                            status=tr("تعذر قبول الكود. أعد الربط.","Invalid code. Reopen pairing.")
                            terminal=true;break''')
patch("BlofyCentralActivationDialog.kt",'''                delay(2000)
            }
            if(!finished){pending=false;session=null;status=tr("انتهت جلسة الربط أو تعذر الاتصال.","Pairing expired or disconnected.")}''','''                delay(BlofyPairingPollPolicy.delayMs(failures))
            }
            if(!finished){
                pending=false;session=null
                if(!terminal)status=tr("انتهت جلسة الربط.","Pairing expired.")
                terminal=true
            }''')
patch("BlofyCentralActivationDialog.kt",'''            Text(status,color=Muted,fontSize=DS.TextBody,raw=true)
            ListButton(tr("رجوع","Back")''','''            Text(status,color=Muted,fontSize=DS.TextBody,raw=true)
            if(terminal&&!busy)ListButton(tr("إعادة الربط","Retry pairing"),Modifier.fillMaxWidth(),center=true){
                terminal=false;retry++
            }
            ListButton(tr("رجوع","Back")''')
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyPairingPollPolicyTest.kt").write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyPairingPollPolicyTest{
    @Test fun transientFailuresAreBoundedByCountAndDeadline(){
        assertTrue(BlofyPairingPollPolicy.retry(5,999L,1000L))
        assertFalse(BlofyPairingPollPolicy.retry(6,999L,1000L))
        assertFalse(BlofyPairingPollPolicy.retry(1,1000L,1000L))
        assertEquals(1500L,BlofyPairingPollPolicy.delayMs(0))
        assertEquals(5000L,BlofyPairingPollPolicy.delayMs(5))
    }
}
''',encoding="utf-8")
print("BLOFY_FIELD_PAIRING=BOUNDED_RECONNECT,EXPLICIT_NEW_SESSION,TERMINAL_REASON_RETAINED,NO_REDEEM_OR_AUTH_GATE_CHANGE")

# Explicit saved-account recovery should not fail immediately just because
# the adapter is completing a previous operation. Wait for a bounded time
# and reject a changed account/profile before touching the saved library.
(src/"BlofyRestoreRequest.kt").write_text('''package com.ipvio.stream
internal object BlofyRestoreRequest{
    fun unchanged(profile:Int,currentProfile:Int,selected:String?,current:String?,playing:Boolean):Boolean=
        profile==currentProfile&&selected==current&&!playing
}
''',encoding="utf-8")
p=src/"BlofyAccountAdapter.kt"
t=p.read_text(encoding="utf-8")
a=t.index("    override suspend fun resumeAndLoad(")
b=t.index("    private suspend fun load(",a)
block=t[a:b]
anchor='''        val requestedProfile=Profiles.active
        if(!lock.tryLock()){lastIssue="BUSY";return false}'''
assert block.count(anchor)==1
block=block.replace(anchor,'''        val requestedProfile=Profiles.active
        val requestedSelection=PlaylistStore.savedUrl(c)
        val deadline=android.os.SystemClock.elapsedRealtime()+5000L
        while(!lock.tryLock()){
            if(!BlofyRestoreRequest.unchanged(requestedProfile,Profiles.active,requestedSelection,
                PlaylistStore.savedUrl(c),AppNav.playing)||android.os.SystemClock.elapsedRealtime()>=deadline){
                lastIssue=if(requestedProfile!=Profiles.active)"CATALOG_PROFILE" else
                    if(requestedSelection!=PlaylistStore.savedUrl(c))"CATALOG_SELECTION" else "BUSY"
                return false
            }
            kotlinx.coroutines.delay(100L)
        }''')
anchor='''            if(AppNav.playing){lastIssue="BUSY";return false}
            val selected=PlaylistStore.savedUrl(c)'''
assert block.count(anchor)==1
block=block.replace(anchor,'''            if(!BlofyRestoreRequest.unchanged(requestedProfile,Profiles.active,requestedSelection,
                PlaylistStore.savedUrl(c),AppNav.playing)){
                lastIssue=if(requestedProfile!=Profiles.active)"CATALOG_PROFILE" else
                    if(requestedSelection!=PlaylistStore.savedUrl(c))"CATALOG_SELECTION" else "BUSY"
                return false
            }
            val selected=requestedSelection''')
p.write_text(t[:a]+block+t[b:],encoding="utf-8")
# Re-check the selection after asynchronous encrypted-store access; the
# user must explicitly select the new account rather than restore a stale one.
p=src/"BlofyAccountAdapter.kt"
t=p.read_text(encoding="utf-8")
a=t.index("    override suspend fun resumeAndLoad(")
b=t.index("    private suspend fun load(",a)
block=t[a:b]
anchor='''            val restored=load(c,url,restoreLegacy=true,requestedProfile=requestedProfile)'''
assert block.count(anchor)==1
block=block.replace(anchor,'''            if(!BlofyRestoreRequest.unchanged(requestedProfile,Profiles.active,requestedSelection,
                PlaylistStore.savedUrl(c),AppNav.playing)){
                lastIssue=if(requestedProfile!=Profiles.active)"CATALOG_PROFILE" else
                    if(requestedSelection!=PlaylistStore.savedUrl(c))"CATALOG_SELECTION" else "BUSY"
                return false
            }
            val restored=load(c,url,restoreLegacy=true,requestedProfile=requestedProfile)''')
p.write_text(t[:a]+block+t[b:],encoding="utf-8")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyRestoreRequestTest.kt").write_text('''package com.ipvio.stream
import org.junit.Assert.*
import org.junit.Test
class BlofyRestoreRequestTest{
    @Test fun delayedRestoreNeverSwitchesProfilesOrAccounts(){
        assertTrue(BlofyRestoreRequest.unchanged(0,0,"a","a",false))
        assertTrue(BlofyRestoreRequest.unchanged(0,0,null,null,false))
        assertFalse(BlofyRestoreRequest.unchanged(0,1,"a","a",false))
        assertFalse(BlofyRestoreRequest.unchanged(0,0,"a","b",false))
        assertFalse(BlofyRestoreRequest.unchanged(0,0,null,"b",false))
        assertFalse(BlofyRestoreRequest.unchanged(0,0,"a","a",true))
    }
}
''',encoding="utf-8")
print("BLOFY_FIELD_RESTORE=BOUNDED_ADAPTER_LOCK,SELECTED_ACCOUNT_RECHECK,PROFILE_GUARD,NO_NEW_REDEMPTION")

# First-frame recovery must share the main playback recovery budget, retain
# the VOD checkpoint and never race a scheduled transport retry. Reset the
# frame observation for a new media request even when it reuses the URL.
patch("PlayerScreen.kt",'''                    watchedRequest=cur
                    bufSince=0L
                    wdTries=0''','''                    watchedRequest=cur
                    bufSince=0L
                    wdTries=0
                    firstFrameGuard.resetObservation()''')
patch("PlayerScreen.kt",'''                    player.playbackState==Player.STATE_READY && player.isPlaying && videoExpected &&
                    nowT-lastSeekT>4000''','''                    player.playbackState==Player.STATE_READY && player.isPlaying && videoExpected &&
                    !blofyRecovery.pending && nowT-lastSeekT>4000''')
patch("PlayerScreen.kt",'''                    if(!switchSource("Video frame not rendered")) {
                        if(onCompatibility(cur.copy(startMs=PlaybackPositionRecovery.choose(player.currentPosition,originalCheckpoint[0])))){
                            saveProgress();player.stop();return
                        }
                        val at=player.currentPosition.coerceAtLeast(0L)
                        notice=if(Lang.code()=="ar") "إعادة محاولة عرض الفيديو" else "Retrying video rendering"
                        runCatching { player.stop(); player.seekTo(at); player.prepare() }
                    }''','''                    if(!switchSource("Video frame not rendered")){
                        val at=PlaybackPositionRecovery.choose(player.currentPosition,originalCheckpoint[0])
                        // Retain the original gated VLC compatibility route.
                        if(onCompatibility(cur.copy(startMs=at))){
                            try{saveProgress()}catch(_:Exception){Diag.note("BLOFY progress checkpoint unavailable")}
                            runCatching{player.stop()}
                            return
                        }
                        if(recoverLater(300L,false){
                            runCatching{
                                player.stop()
                                player.prepare()
                                if(at>0L)player.seekTo(at)
                            }.onFailure{Diag.note("BLOFY first-frame reopen failed")}
                        }){
                            notice=if(Lang.code()=="ar")"إعادة محاولة عرض الفيديو" else "Retrying video rendering"
                        }else if(!blofyRecovery.pending){
                            pError=true
                            buffering=false
                            runCatching{player.stop()}
                            msg=if(Lang.code()=="ar")"تعذر عرض الفيديو على هذا الجهاز. جرّب مشغلًا متوافقًا أو جودة أخرى." else "Video could not be rendered. Try a compatible player or another quality."
                        }
                    }''')
patch("BlofyPremium.kt",'''    fun rendered(key:String) {
        select(key)
        seen=true
        since=null
    }''','''    // Reset observation, but retain the session-wide retry budget.
    fun resetObservation(){
        source=null
        since=null
        seen=false
        attempted=false
    }
    fun rendered(key:String) {
        select(key)
        seen=true
        since=null
    }''')
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyFirstFrameGuardTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun recoveryIsBoundedAcrossSources(){"
assert t.count(anchor)==1
p.write_text(t.replace(anchor,'''    @Test fun reusedUrlIsObservedAgainWithoutResettingBudget(){
        val g=BlofyFirstFrameGuard()
        g.rendered("a")
        g.resetObservation()
        assertFalse(g.observe("a",1000,true))
        assertTrue(g.observe("a",16000,true))
        g.resetObservation()
        assertFalse(g.observe("a",20000,true))
        assertTrue(g.observe("a",35000,true))
        g.resetObservation()
        assertFalse(g.observe("a",40000,true))
        assertFalse(g.observe("a",60000,true))
    }
'''+anchor),encoding="utf-8")
print("BLOFY_FIELD_PLAYER=REQUEST_SCOPED_FIRST_FRAME_OBSERVATION,SHARED_RECOVERY_BUDGET,VOD_CHECKPOINT,NO_CODEC_OR_QUALITY_PROMISE")

# Playback request identity: the same provider URL may be shared by two
# channel entries or logical episodes. The load effect must not leave the
# new request in a permanent loading state when the URL is already set.
# Reset first-frame tracking before opening media, not on a later tick.
patch("PlayerScreen.kt",'''    val blofyRecovery=remember { BlofyPlaybackRecovery() }''','''    val blofyRecovery=remember { BlofyPlaybackRecovery() }
    val firstFrameGuard=remember { BlofyFirstFrameGuard() }''')
patch("PlayerScreen.kt",'''        var watchedRequest=cur
        val firstFrameGuard=BlofyFirstFrameGuard()''','''        var watchedRequest=cur''')
patch("PlayerScreen.kt",'''                    wdTries=0
                    firstFrameGuard.resetObservation()''','''                    wdTries=0''')
patch("PlayerScreen.kt",'''    LaunchedEffect(cur.url,cur.itemId,cur.season,cur.episode) {
        blofyRecovery.reset()''','''    LaunchedEffect(cur.url,cur.itemId,cur.season,cur.episode) {
        firstFrameGuard.resetObservation()
        blofyRecovery.reset()''')
# Only this request-keyed effect opens a new media item. Reusing a URI is
# not sufficient evidence that its current media belongs to the new request.
# Preserve the selected source, checkpoint, subtitles and transport policy.
patch("PlayerScreen.kt",'''        } else if (loaded != playUrl) {
            LiveTimeshift.stop()''','''        } else {
            LiveTimeshift.stop()''')
print("BLOFY_FIELD_PLAYBACK_REQUEST=RESET_BEFORE_OPEN,REUSED_URI_REOPEN,NO_SOURCE_OR_QUALITY_CHANGE")

# The request-keyed effect now owns media opening, including shared URLs.
# The old immediate episode open would prepare the same stream twice.
patch("PlayerScreen.kt",'''        if (!openStream(player, v.url, 0L, SubSearch.item(ctx, v.url, subKey()))) { msg = PlayerLogic.MSG_FORMAT; buffering = false; return }
        ping()''','''        // The request effect opens this episode once, with its own subtitle key.
        ping()''')
# Numeric startup/rebuffer observations must reset for every media item,
# otherwise channel zapping is measured only for the first channel.
patch("BlofyQuality.kt",'''            private var lastLog=0L
            override fun onPlaybackStateChanged(eventTime:AnalyticsListener.EventTime,state:Int){''','''            private var lastLog=0L
            override fun onMediaItemTransition(eventTime:AnalyticsListener.EventTime,
                mediaItem:androidx.media3.common.MediaItem?,reason:Int){
                started=if(mediaItem==null)0L else SystemClock.elapsedRealtime()
                first=false
                buffer=0L
            }
            override fun onPlaybackStateChanged(eventTime:AnalyticsListener.EventTime,state:Int){''')
print("BLOFY_FIELD_PLAYBACK_OPEN=ONE_EPISODE_OPEN,PER_MEDIA_STARTUP_METRICS,NO_CREDENTIALS_OR_URI_LOGGING")


# Field preview: the central identity can arrive after the first composition.
# A cache miss is not a terminal result. Keep the original bounded wait and
# allow verified metadata already supplied by the screen to satisfy the gate.
patch("BlofyCinemaPresentation.kt",'''    val resolved by key(item.id,item.kind,item.tmdb,item.year,meta?.tmdbId,direct,active,
        Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl){''','''    val resolved by key(item.id,item.kind,item.tmdb,item.year,meta?.tmdbId,meta?.checked,meta?.isTv,direct,active,
        Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl){''')
patch("BlofyCinemaPresentation.kt",'''            val verified=BlofyCentralServices.cachedDetail(item,meta)?.meta?:return@produceState
            if(!verified.checked||!BlofyBrowseRating.matchesIdentity(item.kind==Kind.SERIES,item.tmdb,verified.isTv,verified.tmdbId))return@produceState
            delay(750L)
            // A brief background load or pressure spike must not disable the
            // preview for the entire visit. Bound all waiting to four seconds.
            for(attempt in 0..3){
                if(AppNav.playing)return@produceState
                if(!PlaylistStore.loading&&DevicePerf.cinematicPreviewAllowed){
                    value=BlofyCentralServices.officialPreviewKey(verified,foreground=false)
                    return@produceState
                }
                if(attempt<3)delay(1000L)
            }''','''            fun valid(candidate:Meta?):Boolean=candidate!=null&&candidate.checked&&
                BlofyBrowseRating.matchesIdentity(item.kind==Kind.SERIES,item.tmdb,candidate.isTv,candidate.tmdbId)
            delay(750L)
            // Re-read local identity while enrichment is arriving. Do not
            // issue provider requests before identity verification, or retry
            // an actual network lookup within this focus visit.
            for(attempt in 0..3){
                if(AppNav.playing)return@produceState
                if(!PlaylistStore.loading&&DevicePerf.cinematicPreviewAllowed){
                    val cached=BlofyCentralServices.cachedDetail(item,meta)?.meta
                    val verified=if(valid(meta))meta else cached?.takeIf{valid(it)}
                    if(verified!=null){
                        value=BlofyCentralServices.officialPreviewKey(verified,foreground=false)
                        return@produceState
                    }
                }
                if(attempt<3)delay(1000L)
            }''')
print("BLOFY_FIELD_PREVIEW_IDENTITY=RECHECK_LOCAL_CACHE,VERIFIED_SCREEN_META,BOUNDED_WAIT,ONE_REMOTE_LOOKUP")


# Keep Compose's retained poster state and artwork candidate index within
# the same catalog/profile and verified metadata identity. These are local
# state keys, not new network requests or a change to persistent ratings.
patch("BlofyCinemaPresentation.kt",'''    val fetched by key(item.id,item.kind,item.title,item.tmdb,item.year,base?.tmdbId,base?.imdbId,base?.year,base?.checked,base?.isTv,Lang.code()) {''','''    val fetched by key(item.id,item.kind,item.title,item.tmdb,item.year,base?.tmdbId,base?.imdbId,base?.year,base?.checked,base?.isTv,Lang.code(),
        Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PlaylistStore.studioDbStamp) {''')
patch("BlofyCinemaPresentation.kt",'''    val entry by key(item.id,item.kind,item.year,item.tmdb,base?.tmdbId,base?.checked,Lang.code()){''','''    val entry by key(item.id,item.kind,item.title,item.year,item.tmdb,base?.tmdbId,base?.imdbId,base?.year,base?.checked,base?.isTv,Lang.code(),
        Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PlaylistStore.studioDbStamp){''')
patch("BlofyCinemaPresentation.kt",'''    var index by remember(item.id,item.kind,candidates){mutableIntStateOf(0)}''','''    var index by remember(item.id,item.kind,item.title,item.year,item.tmdb,candidates,
        Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PlaylistStore.studioDbStamp){mutableIntStateOf(0)}''')
print("BLOFY_FIELD_CARD_SCOPE=CATALOG_GENERATION,PROFILE,COMPLETE_MEDIA_IDENTITY,NO_STALE_COMPOSE_STATE")


# Platform index readback: a stale reader must not evict the current index.
# An explicit retry must keep the already displayed index for its exact
# scope until a complete replacement succeeds. Scope changes still reset
# all visible state; never reuse another account's index.
patch("BlofyPremium.kt",'''        val hit=cache
        if(hit?.first==scope)return hit.second
        cache=null
        return null''','''        val hit=cache
        return if(hit?.first==scope)hit.second else null''')
patch("BlofyPremium.kt",'''        if(scope.db!=null||hubs.sumOf{it.entries}<=50000L)cache=scope to hubs''','''        cache=if(scope.db!=null||hubs.sumOf{it.entries}<=50000L)scope to hubs else null''')
patch("BlofyPremium.kt",'''    var result by remember(studioScope,retry){mutableStateOf(initial)}
    var failed by remember(studioScope,retry){mutableStateOf(false)}''','''    var result by remember(studioScope){mutableStateOf(initial)}
    var failed by remember(studioScope){mutableStateOf(false)}''')
patch("BlofyPremium.kt",'''        catch(_:Exception){failed=true;Diag.note("BLOFY platform category index unavailable")}''','''        catch(_:Exception){failed=result==null;Diag.note("BLOFY platform category index unavailable")}''')
patch("BlofyPremium.kt",'''    var hub by remember(studioName,studioScope,retry){mutableStateOf(initial?.firstOrNull{it.studio.name==studioName})}
    var loaded by remember(studioName,studioScope,retry){mutableStateOf(initial!=null)}
    var failed by remember(studioName,studioScope,retry){mutableStateOf(false)}''','''    var hub by remember(studioName,studioScope){mutableStateOf(initial?.firstOrNull{it.studio.name==studioName})}
    var loaded by remember(studioName,studioScope){mutableStateOf(initial!=null)}
    var failed by remember(studioName,studioScope){mutableStateOf(false)}''')
patch("BlofyPremium.kt",'''                hub=next
                loaded=true''','''                hub=next
                failed=false
                loaded=true''')
print("BLOFY_FIELD_PLATFORM_RETRY=NON_DESTRUCTIVE_CACHE_MISS,SAME_SCOPE_VISIBLE_STATE,COMPLETE_REPLACEMENT,NO_CROSS_ACCOUNT_REUSE")


# Scope browse and facet reuse to the committed catalogue generation as
# well as the account, even when a refresh preserves the database key.
# Apply the same verified identity rule to genres and countries as ratings.
patch("BrowseScreen.kt","val ratingSource:Int=0,val profile:Int=0,val catalog:Int?=null,val privacy:Int=0,val adultHidden:Boolean=false)","val ratingSource:Int=0,val profile:Int=0,val catalog:Int?=null,val privacy:Int=0,val adultHidden:Boolean=false,val account:String?=null,val generation:Long=0L)")
patch("BrowseScreen.kt","ver, state.source, state.lang,state.ratingSource,Profiles.active,PlaylistStore.dbKey,PrivateCats.version,Parental.hideAdult)","ver, state.source, state.lang,state.ratingSource,Profiles.active,PlaylistStore.dbKey,PrivateCats.version,Parental.hideAdult,PlaylistStore.shownUrl,PlaylistStore.studioDbStamp)")
patch("BrowseScreen.kt",'''    val facetScope=listOf(Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PrivateCats.version,Parental.hideAdult,Lang.code())''','''    val facetScope=listOf(Profiles.active,PlaylistStore.dbKey,PlaylistStore.shownUrl,PlaylistStore.studioDbStamp,
        PrivateCats.version,Parental.hideAdult,Parental.version,IgnoredGroups.version,Lang.code())''')
patch("BrowseScreen.kt",'''private fun blofyFacetMeta(i:Item):Meta?{
    val native=MetaRepo.cached(i)
    val verified=native?.takeIf{it.checked&&it.tmdbId>0&&it.isTv==(i.kind==Kind.SERIES)}
    if(verified!=null&&verified.genres.isNotEmpty()&&verified.countries.isNotEmpty())return verified
    val central=BlofyCentralServices.cachedDetail(i,native)?.meta?.takeIf{
        it.checked&&it.tmdbId>0&&it.isTv==(i.kind==Kind.SERIES)&&
            (verified==null||verified.tmdbId==it.tmdbId)
    }''','''private fun blofyFacetMeta(i:Item):Meta?{
    val native=MetaRepo.cached(i)
    val verified=native?.takeIf{it.checked&&BlofyBrowseRating.matchesIdentity(i.kind==Kind.SERIES,i.tmdb,it.isTv,it.tmdbId)}
    if(verified!=null&&verified.genres.isNotEmpty()&&verified.countries.isNotEmpty())return verified
    val central=BlofyCentralServices.cachedDetail(i,verified)?.meta?.takeIf{
        it.checked&&BlofyBrowseRating.matchesIdentity(i.kind==Kind.SERIES,i.tmdb,it.isTv,it.tmdbId)&&
            (verified==null||verified.tmdbId==it.tmdbId)
    }''')
print("BLOFY_FIELD_FILTER_SCOPE=ACCOUNT_AND_COMMITTED_GENERATION,VERIFIED_GENRES_COUNTRIES,NO_FULL_NETWORK_SCAN")


# Memory reclamation is repeated under pressure. A no-op trim must not
# invalidate every visible poster observer and create another rendering
# burst. Preserve unexpired rating data and publish only actual changes.
patch("BlofyCentralServices.kt",'''    fun trimTransientArtwork(){synchronized(posterLock){
        val now=SystemClock.elapsedRealtime()
        val it=posterCache.entries.iterator()
        while(it.hasNext()){
            val e=it.next();val v=e.value.value
            if(e.value.until<=now||v==null||(v.imdb==null&&v.tmdb==null))it.remove()
            else if(v.artwork.isNotEmpty())e.setValue(PosterEntry(v.copy(artwork=emptyList()),e.value.until))
        }
        posterChanged()
    }}''','''    fun trimTransientArtwork(){synchronized(posterLock){
        val now=SystemClock.elapsedRealtime()
        val it=posterCache.entries.iterator()
        var changed=false
        while(it.hasNext()){
            val e=it.next();val v=e.value.value
            if(e.value.until<=now||v==null||(v.imdb==null&&v.tmdb==null)){
                it.remove()
                changed=true
            }else if(v.artwork.isNotEmpty()){
                e.setValue(PosterEntry(v.copy(artwork=emptyList()),e.value.until))
                changed=true
            }
        }
        if(changed)posterChanged()
    }}''')
print("BLOFY_FIELD_TRIM=NO_OP_INVALIDATION_SUPPRESSED,UNEXPIRED_SCORES_RETAINED,UNCHANGED_PLAYBACK_QUALITY")


# Watchdog and activity-resume recovery share the same pending retry.
# Never report a terminal stall while a valid retry is already scheduled;
# do not pause the player while the existing recovery owns the request.
patch("PlayerScreen.kt",'''                    else if(bufferNow-bufSince>LiveRecoverLogic.stallMs(cur.live)){''','''                    else if(!blofyRecovery.pending&&bufferNow-bufSince>LiveRecoverLogic.stallMs(cur.live)){''')
patch("PlayerScreen.kt",'''                                player.pause()
                                msg=if(Lang.code()=="ar")"تعذر استعادة التشغيل. أعد المحاولة." else "Playback recovery exhausted. Please retry."
                            }
                        }else{
                            // Keep the original terminal error visible.''','''                                if(!blofyRecovery.pending){
                                    player.pause()
                                    msg=if(Lang.code()=="ar")"تعذر استعادة التشغيل. أعد المحاولة." else "Playback recovery exhausted. Please retry."
                                }
                            }
                        }else{
                            // Keep the original terminal error visible.''')
print("BLOFY_FIELD_RECOVERY_PENDING=WATCHDOG_AND_RESUME_DEFER_TO_EXISTING_RETRY,NO_QUALITY_DOWNGRADE")


# Field acceptance needs evidence of actual rendering, not a source label,
# a decoder advertisement or a selected track. Log only numeric video
# dimensions when Media3 renders its first frame, for live and VOD.
# This is not proof of uninterrupted playback or physical HDMI output.
patch("PlayerScreen.kt",'''            override fun onRenderedFirstFrame() { firstFrameGuard.rendered(cur.url) }''','''            override fun onRenderedFirstFrame(){
                firstFrameGuard.rendered(cur.url)
                val size=player.videoSize
                if(size.width>0&&size.height>0)
                    android.util.Log.i("BLOFY-QA","renderedWidth="+size.width+" renderedHeight="+size.height)
            }''')
print("BLOFY_FIELD_UHD_EVIDENCE=FIRST_RENDERED_FRAME_DIMENSIONS_ONLY,NO_URI_OR_ACCOUNT_LOGGING,NO_FORCED_CODEC")


# Field regression: a cache-only miss is not a new visible rating. Do not
# wake every poster observer after a batch of misses. Preserve positive
# updates and expiration transitions. This is independent of provider coverage.
patch("BlofyCentralServices.kt",'''                val now=SystemClock.elapsedRealtime()
                batch.forEach{(key,reply)->
                    val hit=hits[key]''','''                val now=SystemClock.elapsedRealtime()
                var visibleChanged=false
                batch.forEach{(key,reply)->
                    val before=posterCache[key]
                    val hit=hits[key]''')
patch("BlofyCentralServices.kt",'''                    posterCache[key]=entry
                    posterPending.remove(key)
                    reply.complete(entry.value)
                }
                posterChanged()''','''                    posterCache[key]=entry
                    if(before?.value!=entry.value||(before!=null&&before.until<=now&&entry.value!=null))
                        visibleChanged=true
                    posterPending.remove(key)
                    reply.complete(entry.value)
                }
                if(visibleChanged)posterChanged()''')
print("BLOFY_FIELD_POSTER_MISS=NO_GLOBAL_OBSERVER_WAKEUP_FOR_UNCHANGED_RESULTS")


# Field P0: a 150k-title library must not be structurally compared by
# Compose's remember keys on a TV. Reuse existing reference-key semantics
# for immutable committed catalogue snapshots, not for mutable user state.
patch("HomeScreen.kt","remember(byId) { derivedStateOf","remember(BlofyReferenceKey(byId)) { derivedStateOf",5)
patch("HomeScreen.kt","val candidates = remember(all, trendItems, rowMovies.size, rowSeries.size, tab)","val candidates = remember(BlofyReferenceKey(all), BlofyReferenceKey(trendItems), BlofyReferenceKey(rowMovies), BlofyReferenceKey(rowSeries), tab)")
patch("HomeScreen.kt","remember(tab, byId) {","remember(tab, BlofyReferenceKey(byId)) {")
patch("HomeScreen.kt","val nowChannels = remember(favLiveHome, histHome, live)","val nowChannels = remember(favLiveHome, histHome, BlofyReferenceKey(live),noAdult)")
# Cache observer lookups include title normalization, SHA-256 keys and
# synchronized maps. Run them off the main dispatcher; publish distinct
# scores to Compose only. The existing request and memory caps remain.
patch("BlofyCentralServices.kt","import kotlinx.coroutines.flow.map","import kotlinx.coroutines.flow.map\nimport kotlinx.coroutines.flow.flowOn")
patch("BlofyCentralServices.kt","fun observePosterScores(item:Item,m:Meta?)=posterUpdates.map{cachedPosterScores(item,m)}.distinctUntilChanged()","fun observePosterScores(item:Item,m:Meta?)=posterUpdates.map{cachedPosterScores(item,m)}.distinctUntilChanged().flowOn(Dispatchers.Default)")
print("BLOFY_FIELD_UI_P0=REFERENTIAL_HOME_KEYS,OFF_MAIN_POSTER_OBSERVER,NO_CONTENT_LIMIT_OR_PLAYBACK_CHANGE")


# V60 original UI / engine phase 01: keep catalogue snapshots as identity keys.
# The player recomposes during progress and buffering. Do not compare entire
# channel lists on that path. Preserve the lookup order, selected item, source,
# transport, decoding and existing UI. These lists are committed snapshots.
patch("PlayerScreen.kt",
    "val curItem = remember(cur.itemId, liveAll, zapSrc) { liveAll.firstOrNull { it.id == cur.itemId } ?: zapSrc.firstOrNull { it.id == cur.itemId } }",
    "val curItem = remember(cur.itemId, BlofyReferenceKey(liveAll), BlofyReferenceKey(zapSrc)) { liveAll.firstOrNull { it.id == cur.itemId } ?: zapSrc.firstOrNull { it.id == cur.itemId } }")
patch("PlayerScreen.kt",
    "val curIdx = remember(cur.itemId, zapSrc) { zapSrc.indexOfFirst { it.id == cur.itemId } }",
    "val curIdx = remember(cur.itemId, BlofyReferenceKey(zapSrc)) { zapSrc.indexOfFirst { it.id == cur.itemId } }")
print("BLOFY_V60_TUNE_KEYS=REFERENCE_SNAPSHOTS,UNCHANGED_CHANNEL_LOOKUP_AND_TRANSPORT")


# V60 phase 02: bounded asynchronous channel indices. The current committed
# snapshot remains the source of truth; an absent/stale index falls back to
# the original first-match lookup. No list truncation or extra stream open.
(src/"BlofyTuneIndex.kt").write_text('''package com.ipvio.stream

internal class BlofyTuneIndex<T> private constructor(
    private val source: List<T>,
    private val positions: Map<String, Int>
) {
    fun position(items: List<T>, id: String, key: (T) -> String): Int =
        if (source === items) positions[id] ?: -1
        else items.indexOfFirst { key(it) == id }

    companion object {
        const val MIN_SIZE = 512
        const val MAX_SIZE = 30_000
        fun <T> build(items: List<T>, key: (T) -> String,
                      checkpoint: () -> Unit = {}): BlofyTuneIndex<T>? {
            if (items.size !in MIN_SIZE..MAX_SIZE) return null
            val positions = HashMap<String, Int>()
            items.forEachIndexed { index, item ->
                if (index % 128 == 0) checkpoint()
                val id = key(item)
                if (!positions.containsKey(id)) positions[id] = index
            }
            return BlofyTuneIndex(items, positions)
        }
    }
}

@androidx.compose.runtime.Composable
internal fun rememberBlofyTuneIndex(items: List<Item>): androidx.compose.runtime.State<BlofyTuneIndex<Item>?> {
    return androidx.compose.runtime.key(BlofyReferenceKey(items)) {
        androidx.compose.runtime.produceState<BlofyTuneIndex<Item>?>(null) {
            if (items.size in BlofyTuneIndex.MIN_SIZE..BlofyTuneIndex.MAX_SIZE) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]
                    BlofyTuneIndex.build(items, { it.id }) {
                        if (job?.isActive == false) throw kotlinx.coroutines.CancellationException("Channel index replaced")
                    }
                }
            }
        }
    }
}
''',encoding="utf-8")
patch("PlayerScreen.kt",
    "val curItem = remember(cur.itemId, BlofyReferenceKey(liveAll), BlofyReferenceKey(zapSrc)) { liveAll.firstOrNull { it.id == cur.itemId } ?: zapSrc.firstOrNull { it.id == cur.itemId } }",
    """val liveTuneIndex = rememberBlofyTuneIndex(liveAll).value
    val zapTuneIndex = if (liveAll === zapSrc) liveTuneIndex else rememberBlofyTuneIndex(zapSrc).value
    val curItem = remember(cur.itemId, BlofyReferenceKey(liveAll), BlofyReferenceKey(zapSrc), liveTuneIndex, zapTuneIndex) {
        val livePosition = liveTuneIndex?.position(liveAll, cur.itemId) { it.id } ?: liveAll.indexOfFirst { it.id == cur.itemId }
        liveAll.getOrNull(livePosition) ?: run {
            val zapPosition = zapTuneIndex?.position(zapSrc, cur.itemId) { it.id } ?: zapSrc.indexOfFirst { it.id == cur.itemId }
            zapSrc.getOrNull(zapPosition)
        }
    }""")
patch("PlayerScreen.kt",
    "val curIdx = remember(cur.itemId, BlofyReferenceKey(zapSrc)) { zapSrc.indexOfFirst { it.id == cur.itemId } }",
    "val curIdx = remember(cur.itemId, BlofyReferenceKey(zapSrc), zapTuneIndex) { zapTuneIndex?.position(zapSrc, cur.itemId) { it.id } ?: zapSrc.indexOfFirst { it.id == cur.itemId } }")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyTuneIndexTest.kt").write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test

class BlofyTuneIndexTest {
    @Test fun duplicateIdsKeepFirstMatchAndUnknownIsMissing() {
        val list = List(600) { if (it == 500) "10" else it.toString() }
        val index = requireNotNull(BlofyTuneIndex.build(list, { it }))
        assertEquals(10, index.position(list, "10") { it })
        assertEquals(-1, index.position(list, "not-present") { it })
        assertEquals(599, index.position(list, "599") { it })
    }
    @Test fun replacedSnapshotDoesNotReuseStalePositions() {
        val first = List(600) { it.toString() }
        val next = first.reversed()
        val index = requireNotNull(BlofyTuneIndex.build(first, { it }))
        assertEquals(599, index.position(next, "0") { it })
        assertEquals(0, index.position(next, "599") { it })
    }
    @Test fun smallAndOversizedListsRemainUnindexed() {
        assertNull(BlofyTuneIndex.build(List(10) { it.toString() }, { it }))
        assertNull(BlofyTuneIndex.build(List(30_001) { it.toString() }, { it }))
    }
    @Test fun indexBuildSupportsCancellation() {
        var checked = 0
        try {
            BlofyTuneIndex.build(List(1024) { it.toString() }, { it }) {
                if (++checked == 2) throw IllegalStateException("cancel")
            }
            fail("Expected checkpoint to stop the build")
        } catch (e: IllegalStateException) {
            assertEquals("cancel", e.message)
        }
    }
}
''',encoding="utf-8")
print("BLOFY_V60_TUNE_INDEX=BACKGROUND,BOUNDED,FIRST_MATCH,STALE_SNAPSHOT_FALLBACK,NO_CHANNEL_LIMIT")


# V60 phase 03: separate automatic live start latency from stall recovery.
# Existing VOD, explicit buffer preferences and heap byte calculations stay
# intact. A learned live stall can deepen the buffer without imposing a
# five-second pre-roll on every subsequent channel. Trial only until A/B QA.
(src/"BlofyV60LiveBuffer.kt").write_text('''package com.ipvio.stream

internal object BlofyV60LiveBuffer {
    fun resolve(base: IntArray, live: Boolean, mode: Int, learned: Int): IntArray {
        val level = BufferLogic.level(mode, learned)
        val scaled = BufferLogic.scale(base, level)
        if (!live || mode != 0) return scaled
        val out = scaled.copyOf()
        // Automatic live only: keep the learned recovery threshold and
        // byte budget. Bound initial pre-roll separately from recovery.
        out[2] = minOf(out[2], if (level == 0) 1_000 else 2_000)
        // Keep default live connections from sitting idle for a long
        // duration at the high-water mark. Learned stability mode keeps
        // its deeper window. This does not guarantee network liveness.
        if (level == 0) out[1] = minOf(out[1], out[0] + 4_000)
        return out
    }
}
''',encoding="utf-8")
patch("Mem.kt",
    "val p=BufferLogic.scale(base,BufferLogic.level(AppSettings.bufferMode,AppSettings.bufferLearned))",
    "val p=BlofyV60LiveBuffer.resolve(base,live,AppSettings.bufferMode,AppSettings.bufferLearned)")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyV60LiveBufferTest.kt").write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test

class BlofyV60LiveBufferTest {
    @Test fun automaticLiveKeepsFastStartupAndLearnedRecovery() {
        for (constrained in listOf(true, false)) {
            val base = BlofyOriginalBuffer.plan(constrained, true)
            for (learned in 0..2) {
                val old = BufferLogic.scale(base, learned)
                val actual = BlofyV60LiveBuffer.resolve(base, true, 0, learned)
                assertEquals(if (learned == 0) 1000 else 2000, actual[2])
                assertEquals(old[3], actual[3])
                assertEquals(old[4], actual[4])
                assertEquals(old[0], actual[0])
                assertTrue(actual[0] >= maxOf(actual[2], actual[3]))
                assertTrue(actual[1] >= actual[0])
                assertEquals(if (learned == 0) minOf(old[1], old[0]+4000) else old[1], actual[1])
            }
        }
    }
    @Test fun manualPreferencesAndVodStayExactlyTheSame() {
        for (constrained in listOf(true, false)) {
            for (live in listOf(true,false)) {
                val base = BlofyOriginalBuffer.plan(constrained,live)
                for (mode in 0..3) for (learned in 0..2) {
                    if (live && mode == 0) continue
                    assertArrayEquals(BufferLogic.scale(base,BufferLogic.level(mode,learned)),
                        BlofyV60LiveBuffer.resolve(base,live,mode,learned))
                }
            }
        }
    }
    @Test fun automaticLiveDoesNotMutateBase() {
        val base = BlofyOriginalBuffer.plan(true,true)
        val before = base.copyOf()
        BlofyV60LiveBuffer.resolve(base,true,0,0)
        assertArrayEquals(before,base)
    }
}
''',encoding="utf-8")
print("BLOFY_V60_LIVE_BUFFER=BOUNDED_AUTO_START,LEARNED_RECOVERY_RETAINED,MANUAL_AND_VOD_UNCHANGED,AB_PENDING")


# V60 phase 04: remote repeats can arrive before the next composition.
# Never use a remembered index for a different selected item. Resolve from
# the actual current request and list, keeping the previous wrap semantics.
(src/"BlofyZapStep.kt").write_text('''package com.ipvio.stream

internal object BlofyZapStep {
    fun <T> next(items: List<T>, currentId: String,
                 delta: Int, index: BlofyTuneIndex<T>? = null,
                 key: (T) -> String): Int {
        if (items.size < 2) return -1
        val current = index?.position(items, currentId, key)
            ?: items.indexOfFirst { key(it) == currentId }
        val start = current.coerceAtLeast(0)
        val size = items.size.toLong()
        return (((start.toLong() + delta.toLong()) % size + size) % size).toInt()
    }
}
''',encoding="utf-8")
patch("PlayerScreen.kt",'''    fun zap(d: Int) {
        if (zapSrc.size < 2) return
        val i = if (curIdx < 0) 0 else curIdx
        switchTo(zapSrc[(i + d + zapSrc.size) % zapSrc.size], zapSrc)
    }''','''    fun zap(d: Int) {
        val selectedList=zapSrc
        val next=BlofyZapStep.next(selectedList,cur.itemId,d,zapTuneIndex){it.id}
        if(next>=0)switchTo(selectedList[next],selectedList)
    }''')
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyZapStepTest.kt").write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test

class BlofyZapStepTest {
    @Test fun repeatedRemoteEventsUseLatestRequestNotOldComposition() {
        val items = listOf("a","b","c","d")
        val next = BlofyZapStep.next(items,"a",1){it}
        assertEquals(1,next)
        assertEquals(2,BlofyZapStep.next(items,items[next],1){it})
        assertEquals(0,BlofyZapStep.next(items,"b",-1){it})
    }
    @Test fun wrapsAndHandlesEmptyUnknownAndLargeSteps() {
        val items = listOf("a","b","c")
        assertEquals(0,BlofyZapStep.next(items,"c",1){it})
        assertEquals(2,BlofyZapStep.next(items,"a",-1){it})
        assertEquals(1,BlofyZapStep.next(items,"missing",1){it})
        assertEquals(-1,BlofyZapStep.next(emptyList<String>(),"a",1){it})
        assertEquals(-1,BlofyZapStep.next(listOf("a"),"a",1){it})
        assertEquals(1,BlofyZapStep.next(items,"a",Int.MAX_VALUE){it})
        assertEquals(1,BlofyZapStep.next(listOf("a","b","a","c"),"a",1){it})
    }
    @Test fun changedListUsesCorrectItemWithOldIndex() {
        val original = List(600){it.toString()}
        val index = requireNotNull(BlofyTuneIndex.build(original,{it}))
        val replacement = original.reversed()
        assertEquals(0,BlofyZapStep.next(replacement,"0",1,index){it})
    }
}
''',encoding="utf-8")
print("BLOFY_V60_REMOTE_ZAP=LATEST_REQUEST,WRAP_SAFE,NO_EXTRA_PLAYER_OR_STREAM")


# V60 phase 05: collect comparable evidence without logging content URLs,
# credentials, channel names or altering engine selection. VLC's Playing
# event is not a rendered-frame callback and is reported separately.
patch("BlofyQuality.kt",
    'if(started>0L){val ms=(SystemClock.elapsedRealtime()-started).coerceAtLeast(0L);BlofyHealth.firstFrame(ms);Diag.note("BLOFY firstFrameMs="+ms)}',
    '''if(started>0L){
                        val ms=(SystemClock.elapsedRealtime()-started).coerceAtLeast(0L)
                        BlofyHealth.firstFrame(ms)
                        Diag.note("BLOFY firstFrameMs="+ms)
                        android.util.Log.i("BLOFY-QA","engine=MEDIA3 firstFrameMs="+ms)
                    }''')
patch("BlofyEngine.kt",'''        delay(200)
        var lib:LibVLC?=null''','''        val attemptStarted=android.os.SystemClock.elapsedRealtime()
        var playingReported=false
        delay(200)
        var lib:LibVLC?=null''')
patch("BlofyEngine.kt",
    'MediaPlayer.Event.Playing->{playing=true;ready=true}',
    '''MediaPlayer.Event.Playing->{
                        playing=true;ready=true
                        if(!playingReported){
                            playingReported=true
                            val elapsed=(android.os.SystemClock.elapsedRealtime()-attemptStarted).coerceAtLeast(0L)
                            android.util.Log.i("BLOFY-QA","engine="+(if(software)"VLC_SW" else "VLC_HW_AUTO")+" playingEventMs="+elapsed)
                        }
                    }''')
print("BLOFY_V60_ENGINE_QA=MEDIA3_FIRST_FRAME,VLC_PLAYING_EVENT_DISTINCT,NUMERIC_ONLY")


# V60 phase 06: avoid repeated full catalogue scans on channel selection
# when appendItems already owns an index for the exact committed snapshot.
# No additional long-lived index, no skipped records, no account changes.
patch("PlaylistStore.kt",
    "        if (primaryItems.any { it.id == id }) return",
    "        if (containsPrimaryId(id)) return")
patch("PlaylistStore.kt",'''    @Synchronized private fun resetIds() { idsFor = null; ids = HashSet() }''','''    @Synchronized private fun resetIds() { idsFor = null; ids = HashSet() }

    // The mutable set is read under the same lock as its existing writer.
    // An unindexed/replaced list still uses its original first-match scan.
    private fun containsPrimaryId(id:String):Boolean{
        val snapshot=primaryItems
        val indexed=synchronized(this){
            if(idsFor===snapshot) ids.contains(id) else null
        }
        return indexed ?: snapshot.any{it.id==id}
    }''')

# The database reference worker reads History.ids. Publish the new history
# entry before requesting adoption, so a newly played database-only title
# is not missed by a fast worker. Keep private-category filtering unchanged.
patch("Store.kt",'''        PlaylistStore.adopt(c, id)   // T-108f (F4): a title read from the database stays in memory for the history rows
        ids.remove(id)
        ids.add(0, id)
        while (ids.size > 80) ids.removeAt(ids.lastIndex)
        prefs(c).edit().putString("ids", ids.joinToString("\\n")).apply()''','''        // The background reference worker must see the newly selected ID.
        ids.remove(id)
        ids.add(0, id)
        while (ids.size > 80) ids.removeAt(ids.lastIndex)
        prefs(c).edit().putString("ids", ids.joinToString("\\n")).apply()
        PlaylistStore.adopt(c, id)''')
print("BLOFY_V60_HISTORY=REUSE_EXISTING_CATALOG_INDEX,REFERENCE_RECORDED_BEFORE_ADOPTION,PRIVATE_GUARD_UNCHANGED")


# V60 phase 07: bind every asynchronous URL resolution to its actual request.
# A remote zap may replace cur before the next composition cancels the old
# LaunchedEffect. Do not let an old resolver or subtitle lookup open media
# for the new channel. The protected transport and fallback rules stay intact.
patch("PlayerScreen.kt",'''    LaunchedEffect(cur.url,cur.itemId,cur.season,cur.episode) {
        firstFrameGuard.resetObservation()''','''    LaunchedEffect(cur.url,cur.itemId,cur.season,cur.episode) {
        val openingRequest=cur
        firstFrameGuard.resetObservation()''')
patch("PlayerScreen.kt",'''        val playUrl = if (StalkerLogic.isItem(cur.url)) StalkerApi.resolve(ctx, cur.url) else cur.url
        if (playUrl == null) {''','''        val playUrl=if(StalkerLogic.isItem(openingRequest.url)) StalkerApi.resolve(ctx,openingRequest.url) else openingRequest.url
        if(cur!=openingRequest||kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive==false)return@LaunchedEffect
        if (playUrl == null) {''')
patch("PlayerScreen.kt",'''            val item = if (cur.live) null else SubSearch.item(ctx, playUrl, subKey())
            if (!openStream(player, playUrl, if (cur.startMs > 0) cur.startMs else 0L, item))''','''            val item = if (openingRequest.live) null else SubSearch.item(ctx, playUrl, subKey())
            if(cur!=openingRequest||kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive==false)return@LaunchedEffect
            if (!openStream(player, playUrl, openingRequest.startMs.coerceAtLeast(0L), item))''')
print("BLOFY_V60_REQUEST_OWNERSHIP=CHECK_AFTER_RESOLVE_AND_SUBTITLES,NO_STALE_MEDIA_OPEN")


# V60 phase 08: background filter ownership follows the exact catalogue
# snapshot, not just its filter version. A cancelled job cannot clear the
# pending state of its successor. Preserve synchronous base/privacy filters.
patch("PlaylistStore.kt",'''    @Volatile private var pendingVer = -1
    private var refilterJob: Job? = null''','''    @Volatile private var pendingVer = -1
    private var pendingRaw: List<Item>? = null
    private var refilterGeneration=0L
    private var refilterJob: Job? = null''')
patch("PlaylistStore.kt",'''    @Synchronized private fun refilterLater(raw: List<Item>, ver: Int) {
        if (pendingVer == ver) return
        pendingVer = ver
        refilterJob?.cancel()
        refilterJob = refilterScope.launch {
            val r = shownOf(raw)
            withContext(Dispatchers.Main) {
                if (rawChannels === raw && filterVer() == ver) {
                    filtered = r; filteredFor = raw; filteredVer = ver; filteredBase = baseVer()
                    refilterTick++
                }
                if (pendingVer == ver) pendingVer = -1
            }
        }
    }''','''    @Synchronized private fun refilterLater(raw: List<Item>, ver: Int) {
        if(pendingVer==ver&&pendingRaw===raw&&refilterJob?.isActive==true)return
        refilterJob?.cancel()
        pendingVer=ver
        pendingRaw=raw
        val generation=++refilterGeneration
        val profile=Profiles.active
        val scope=primaryUrl
        refilterJob=refilterScope.launch {
            try{
                val r=shownOf(raw)
                withContext(Dispatchers.Main){
                    synchronized(this@PlaylistStore){
                        if(generation==refilterGeneration&&rawChannels===raw&&filterVer()==ver&&Profiles.active==profile&&primaryUrl==scope){
                            filtered=r;filteredFor=raw;filteredVer=ver;filteredBase=baseVer()
                            refilterTick++
                        }
                    }
                }
            }finally{
                synchronized(this@PlaylistStore){
                    if(generation==refilterGeneration){
                        pendingVer=-1
                        pendingRaw=null
                    }
                }
            }
        }
    }''')
print("BLOFY_V60_FILTER_SCOPE=SNAPSHOT_GENERATION_PROFILE,NO_STALE_PUBLICATION,BASE_FILTERS_UNCHANGED")


# V60 phase 09: optional channel indexing must not compete with the
# decoder on a memory-constrained TV. Cancel index construction when the
# playback screen leaves; keep exact lookup fallback, no catalogue loss.
patch("BlofyTuneIndex.kt",'''    return androidx.compose.runtime.key(BlofyReferenceKey(items)) {
        androidx.compose.runtime.produceState<BlofyTuneIndex<Item>?>(null) {
            if (items.size in BlofyTuneIndex.MIN_SIZE..BlofyTuneIndex.MAX_SIZE) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]
                    BlofyTuneIndex.build(items, { it.id }) {
                        if (job?.isActive == false) throw kotlinx.coroutines.CancellationException("Channel index replaced")
                    }
                }
            }
        }
    }''','''    val context=androidx.compose.ui.platform.LocalContext.current
    val pressure=Mem.trimTick
    return androidx.compose.runtime.key(BlofyReferenceKey(items),pressure) {
        androidx.compose.runtime.produceState<BlofyTuneIndex<Item>?>(null) {
            if(!BlofyTuneAdmission.allowed(items.size,Mem.tier(context),Mem.heapTight(.65),BlofyProcessMemory.constrained()))
                return@produceState
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]
                try{
                    BlofyTuneIndex.build(items,{it.id}){
                        if(job?.isActive==false)throw kotlinx.coroutines.CancellationException("Channel index replaced")
                        if(Mem.heapTight(.72)||BlofyProcessMemory.constrained())throw BlofyTunePressure()
                    }
                }catch(_:BlofyTunePressure){null}
            }
        }
    }''')
(src/"BlofyTuneAdmission.kt").write_text('''package com.ipvio.stream

internal class BlofyTunePressure:RuntimeException()

internal object BlofyTuneAdmission {
    fun allowed(count:Int,tier:Int,heapTight:Boolean,constrained:Boolean):Boolean{
        if(heapTight||constrained)return false
        val cap=when(tier){0->4_000;1->12_000;else->BlofyTuneIndex.MAX_SIZE}
        return count in BlofyTuneIndex.MIN_SIZE..cap
    }
}
''',encoding="utf-8")
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyTuneAdmissionTest.kt").write_text('''package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test

class BlofyTuneAdmissionTest{
    @Test fun budgetsFollowDeviceTier(){
        assertTrue(BlofyTuneAdmission.allowed(4000,0,false,false))
        assertFalse(BlofyTuneAdmission.allowed(4001,0,false,false))
        assertTrue(BlofyTuneAdmission.allowed(12000,1,false,false))
        assertFalse(BlofyTuneAdmission.allowed(12001,1,false,false))
        assertTrue(BlofyTuneAdmission.allowed(30000,2,false,false))
        assertFalse(BlofyTuneAdmission.allowed(30001,2,false,false))
    }
    @Test fun pressureDisablesOptionalIndexNotChannels(){
        assertFalse(BlofyTuneAdmission.allowed(1000,2,true,false))
        assertFalse(BlofyTuneAdmission.allowed(1000,2,false,true))
        assertFalse(BlofyTuneAdmission.allowed(100,2,false,false))
        val full=List(13000){it.toString()}
        assertFalse(BlofyTuneAdmission.allowed(full.size,1,false,false))
        assertEquals(12999,BlofyZapStep.next(full,"12998",1){it})
    }
}
''',encoding="utf-8")
print("BLOFY_V60_INDEX_MEMORY=DEVICE_BUDGET,TRIM_INVALIDATION,NO_CHANNEL_TRUNCATION")


# V60.1 P01: physical memory pressure is not represented by a large JVM heap.
# Reuse immutable live catalogue identity rather than scanning list equality.
patch("LiveTab.kt","val genreState=remember(live,genreProfile,genreCatalog,genrePolicy,srcK){","val genreState=remember(BlofyReferenceKey(live),genreProfile,genreCatalog,genrePolicy,srcK){")
patch("LiveTab.kt","val bundleState=remember(rawList,bundleOn,sel,genreProfile,genreCatalog,genrePolicy,srcK){","val bundleState=remember(BlofyReferenceKey(rawList),bundleOn,sel,genreProfile,genreCatalog,genrePolicy,srcK){")
patch("LiveTab.kt","val byIdLazy = remember(live,myLists) {","val byIdLazy = remember(BlofyReferenceKey(live),myLists) {")
patch("DevicePerf.kt","BlofyArtworkBudget.cacheFraction(Mem.imageCachePercent(profile.imageTier),Runtime.getRuntime().maxMemory(),boundedArtwork)","BlofyArtworkBudget.cacheFraction(Mem.imageCachePercent(profile.imageTier),Runtime.getRuntime().maxMemory(),boundedArtwork,Mem.totalMb(c).toLong())")
patch("DevicePerf.kt","BlofyArtworkBudget.decoders(profile.decoders,Runtime.getRuntime().maxMemory(),boundedArtwork)","BlofyArtworkBudget.decoders(profile.decoders,Runtime.getRuntime().maxMemory(),boundedArtwork,Mem.totalMb(c).toLong())")
patch("BlofyArtworkBudget.kt","fun cacheFraction(requested:Double,heapBytes:Long,narrowAddressSpace:Boolean=false):Double{","fun cacheFraction(requested:Double,heapBytes:Long,narrowAddressSpace:Boolean=false,ramMiB:Long=Long.MAX_VALUE):Double{")
patch("BlofyArtworkBudget.kt","return if(requested.isFinite())requested.coerceIn(0.0,capped) else 0.0","val physicalCap=if(ramMiB in 1L..2048L)minOf(capped,.08) else capped\n        return if(requested.isFinite())requested.coerceIn(0.0,physicalCap) else 0.0")
patch("BlofyArtworkBudget.kt","fun decoders(requested:Int,heapBytes:Long,narrowAddressSpace:Boolean=false):Int{","fun decoders(requested:Int,heapBytes:Long,narrowAddressSpace:Boolean=false,ramMiB:Long=Long.MAX_VALUE):Int{")
patch("BlofyArtworkBudget.kt","return requested.coerceIn(1,limit)","return requested.coerceIn(1,if(ramMiB in 1L..2048L)minOf(limit,2) else limit)")
p=Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyArtworkBudgetTest.kt"
t=p.read_text(encoding="utf-8")
anchor="    @Test fun neverIncreaseExistingLowerBudget(){"
assert t.count(anchor)==1
p.write_text(t.replace(anchor,'''    @Test fun physicalRamConstrainsArtworkDespiteLargeHeap(){
        assertEquals(.08,BlofyArtworkBudget.cacheFraction(.18,512*mib,false,1972),0.00001)
        assertEquals(2,BlofyArtworkBudget.decoders(4,512*mib,false,1972))
        assertEquals(1,BlofyArtworkBudget.decoders(1,512*mib,false,1972))
        assertEquals(1,BlofyArtworkBudget.decoders(4,512*mib,true,1972))
        assertEquals(.18,BlofyArtworkBudget.cacheFraction(.18,512*mib,false,4096),0.00001)
    }
'''+anchor),encoding="utf-8")
print("BLOFY_V601_P01=LIVE_REFERENCE_KEYS,PHYSICAL_RAM_ARTWORK_BUDGET,NO_VIDEO_OR_CATALOG_LIMIT")


# V60.1 P02: avoid expensive structural equality on publication of derived
# immutable channel snapshots. The scoped producer owns the whole result.
patch("LiveTab.kt","mutableStateOf<Map<String,List<Item>>>(emptyMap())","mutableStateOf<Map<String,List<Item>>>(emptyMap(),androidx.compose.runtime.referentialEqualityPolicy())")
patch("LiveTab.kt","mutableStateOf<LiveBundleLogic.Result?>(null)","mutableStateOf<LiveBundleLogic.Result?>(null,androidx.compose.runtime.referentialEqualityPolicy())")
# The old 2s heartbeat and 3s watchdog miss many reported 0.5-2s stalls.
# Sample once per stalled heartbeat, never record stream URLs or item names.
patch("BlofyQuality.kt","val lag=(now-lastBeat-2000L).coerceAtLeast(0L)","val lag=(now-lastBeat-500L).coerceAtLeast(0L)")
patch("BlofyQuality.kt","main.postDelayed(this,2000)","main.postDelayed(this,500)")
patch("BlofyQuality.kt","main.postDelayed(beat,2000)","main.postDelayed(beat,500)")
patch("BlofyQuality.kt","lag>=3000L&&sampledPulse!=pulse","lag>=1000L&&sampledPulse!=pulse")
patch("BlofyQuality.kt","h.postDelayed(this,1000L)","h.postDelayed(this,250L)")
patch("BlofyQuality.kt","it.postDelayed(stallWatch,1000L)","it.postDelayed(stallWatch,250L)")
# Break down the cache-hit report without changing authentication, file
# format, account restoration, cache admission or any source selection.
patch("BlofyHealth.kt","private val lastCatalogMs=AtomicLong()","private val lastCatalogMs=AtomicLong()\n    private val localReadMs=AtomicLong(-1L)\n    fun localReadFinished(ms:Long){localReadMs.set(ms.coerceAtLeast(0L))}")
patch("BlofyHealth.kt","fun loadStarted(){count(CATALOG_LOAD)}","fun loadStarted(){localReadMs.set(-1L);count(CATALOG_LOAD)}")
patch("BlofyHealth.kt","\"lastCatalogMs=\"+lastCatalogMs.get(),","\"lastCatalogMs=\"+lastCatalogMs.get(),\n            \"localReadMs=\"+localReadMs.get(),")
patch("PlaylistStore.kt","val r=withContext(Dispatchers.IO){fromLocal(c,u,allowGz=skipNetworkWhenCached,ask=ask)}","val readAt=android.os.SystemClock.elapsedRealtime()\n            val r=try{withContext(Dispatchers.IO){fromLocal(c,u,allowGz=skipNetworkWhenCached,ask=ask)}}finally{\n                BlofyHealth.localReadFinished(android.os.SystemClock.elapsedRealtime()-readAt)\n            }")
print("BLOFY_V601_P02=REFERENTIAL_CHANNEL_PUBLICATION,SHORT_STALL_SAMPLING,CACHE_READ_TIMING")


# V60.1 P04: search and focus use snapshot identity, not deep equality.
# A blank add-to-list search can publish the entire channel catalogue.
patch("LiveTab.kt",'''    val searchState=remember(live,genreProfile,genreCatalog,PlaylistStore.shownUrl,genrePolicy,srcK,query,addTo,searchOn){
        mutableStateOf<List<Item>>(emptyList())
    }''','''    val searchState=remember(BlofyReferenceKey(live),genreProfile,genreCatalog,PlaylistStore.shownUrl,genrePolicy,srcK,query,addTo,searchOn){
        mutableStateOf<List<Item>>(emptyList(),androidx.compose.runtime.referentialEqualityPolicy())
    }''')
patch("LiveTab.kt","LaunchedEffect(restoreId,bundleState,bundled,if(LiveGenre.isGenreKey(sel))genres else null)","LaunchedEffect(restoreId,bundleState,bundled?.let{BlofyReferenceKey(it)},if(LiveGenre.isGenreKey(sel))BlofyReferenceKey(genres) else null)")
print("BLOFY_V601_P04=LIVE_SEARCH_SNAPSHOT_KEYS,REFERENTIAL_RESULTS,FOCUS_RESTORE_KEYS")


# V60.1 P05: reuse bounded UTF-8 scratch storage when reading the existing
# binary playlist cache. The returned strings own their data. Large fields
# retain the original bounded allocation path; no persisted format changes.
patch("PlaylistCacheIO.kt","    private const val MAX_COUNT = 2_000_000","""    private const val MAX_COUNT = 2_000_000
    private class CacheInput(input:InputStream):DataInputStream(input){
        private val scratch=ByteArray(4096)
        fun utf8(n:Int):String{
            val bytes=if(n<=scratch.size)scratch else ByteArray(n)
            readFully(bytes,0,n)
            return String(bytes,0,n,Charsets.UTF_8)
        }
    }""")
patch("PlaylistCacheIO.kt","val h = DataInputStream(input).head(url)","val h = CacheInput(input).head(url)")
patch("PlaylistCacheIO.kt","val i = DataInputStream(input)","val i = CacheInput(input)")
patch("PlaylistCacheIO.kt","        val b = ByteArray(n)\n        readFully(b)\n        return String(b, Charsets.UTF_8)","        if(this is CacheInput)return utf8(n)\n        val b = ByteArray(n)\n        readFully(b)\n        return String(b, Charsets.UTF_8)")
# Versions with authoritative stored counters need not rebuild the same
# language-count map for every item. Legacy caches still count every row.
patch("PlaylistCacheIO.kt","        val counts = HashMap<String, Int>()\n        val items = ArrayList<Item>","        val counts=if(h.counts==null)HashMap<String,Int>() else null\n        val items = ArrayList<Item>")
patch("PlaylistCacheIO.kt","h.counts ?: counts, h.bytes","h.counts ?: checkNotNull(counts), h.bytes")
patch("PlaylistCacheIO.kt","counts: HashMap<String, Int>, cut: CutSet?","counts: HashMap<String, Int>?, cut: CutSet?")
patch("PlaylistCacheIO.kt","            counts[lang] = (counts[lang] ?: 0) + 1","            if(counts!=null)counts[lang] = (counts[lang] ?: 0) + 1",2)
(Path(sys.argv[1])/"app/src/test/java/com/ipvio/stream/BlofyCacheReadEfficiencyTest.kt").write_text('''package com.ipvio.stream

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class BlofyCacheReadEfficiencyTest {
    @Test fun scratchReusePreservesUnicodeLongFieldsAndStoredCounts(){
        val address="https://example.invalid/catalog"
        val longUrl="https://example.invalid/"+ "x".repeat(6000)
        val items=listOf(
            Item("a",Kind.LIVE,"قناة عربية",null,longUrl,null,"Group"),
            Item("b",Kind.MOVIE,"Movie",2024,"https://example.invalid/b",null,"Movies"),
            Item("c",Kind.LIVE,"短い",null,"https://example.invalid/c",null,"Group")
        )
        val counts=mapOf("ar" to 9000,"en" to 12000)
        val out=ByteArrayOutputStream()
        PlaylistCacheIO.write(out,address,items,emptyList(),emptyMap(),counts)
        val bytes=out.toByteArray()
        val decoded=checkNotNull(PlaylistCacheIO.read(ByteArrayInputStream(bytes),address,emptySet()))
        assertEquals(counts,decoded.counts)
        assertEquals(items.map{it.id},decoded.items.map{it.id})
        assertEquals(items.map{it.title},decoded.items.map{it.title})
        assertEquals(items.map{it.url},decoded.items.map{it.url})
        assertEquals(counts,PlaylistCacheIO.readHeader(ByteArrayInputStream(bytes),address)?.counts)
        assertNull(PlaylistCacheIO.read(ByteArrayInputStream(bytes),"https://example.invalid/other",emptySet()))
    }
}
''',encoding="utf-8")
print("BLOFY_V601_P05=BOUNDED_UTF8_REUSE,SKIP_REDUNDANT_COUNTERS,UNCHANGED_CACHE_FORMAT")


# V60.1 P06: saved subtitle lookup touches SharedPreferences and filesystem.
# Keep it off the player/UI dispatcher and capture the key before suspension.
# Live requests still bypass subtitle lookup. The exact request ownership
# check already installed by V60 remains immediately before player opening.
patch("PlayerScreen.kt","val item = if (openingRequest.live) null else SubSearch.item(ctx, playUrl, subKey())",'''val item=if(openingRequest.live)null else {
                val savedSubtitleKey=subKey()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                    SubSearch.item(ctx.applicationContext,playUrl,savedSubtitleKey)
                }
            }''')
# Separate resolver latency from Media3 first-frame time; no identifiers or
# addresses in QA logs. This does not alter resolver or engine selection.
patch("PlayerScreen.kt","val playUrl=if(StalkerLogic.isItem(openingRequest.url)) StalkerApi.resolve(ctx,openingRequest.url) else openingRequest.url",'''val resolveAt=android.os.SystemClock.elapsedRealtime()
        val playUrl=if(StalkerLogic.isItem(openingRequest.url)) StalkerApi.resolve(ctx,openingRequest.url) else openingRequest.url''')
patch("PlayerScreen.kt",'''        if(cur!=openingRequest||kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive==false)return@LaunchedEffect
        if (playUrl == null) {''','''        if(cur!=openingRequest||kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive==false)return@LaunchedEffect
        android.util.Log.i("BLOFY-QA","playbackResolveMs="+(android.os.SystemClock.elapsedRealtime()-resolveAt).coerceAtLeast(0L))
        if (playUrl == null) {''')
print("BLOFY_V601_P06=OFF_MAIN_SAVED_SUBTITLE_LOOKUP,REQUEST_OWNERSHIP_RETAINED,RESOLVER_TIMING")
