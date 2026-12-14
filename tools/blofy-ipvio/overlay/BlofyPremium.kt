package com.ipvio.stream

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private fun premiumText(ar: String, en: String) = if (Lang.code() == "ar") ar else en

/** Lightweight system click, no media focus request, no click on repeated keys or during playback. */
internal object BlofyUiAudio {
    var previewAudio by mutableStateOf(false)
        private set
    var autoXray by mutableStateOf(true)
        private set
    var enabled by mutableStateOf(true)
        private set
    private var last = 0L
    fun init(c: Context) {
        val p = c.getSharedPreferences("blofy_ui", Context.MODE_PRIVATE)
        enabled = p.getBoolean("click", true)
        previewAudio = p.getBoolean("preview_audio", false)
        autoXray = p.getBoolean("auto_xray", true)
    }
    fun setPreviewAudio(c: Context, value: Boolean) {
        previewAudio = value
        c.getSharedPreferences("blofy_ui", Context.MODE_PRIVATE).edit().putBoolean("preview_audio", value).apply()
    }
    fun setAutoXray(c: Context, value: Boolean) {
        autoXray = value
        c.getSharedPreferences("blofy_ui", Context.MODE_PRIVATE).edit().putBoolean("auto_xray", value).apply()
    }
    fun set(c: Context, value: Boolean) {
        enabled = value
        c.getSharedPreferences("blofy_ui", Context.MODE_PRIVATE).edit().putBoolean("click", value).apply()
    }
    fun onHandledKey(c: Context, e: KeyEvent, handled: Boolean) {
        if (!enabled || !handled || AppNav.playing || e.action != KeyEvent.ACTION_DOWN || e.repeatCount != 0) return
        val effect = when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> AudioManager.FX_FOCUS_NAVIGATION_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> AudioManager.FX_FOCUS_NAVIGATION_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> AudioManager.FX_FOCUS_NAVIGATION_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> AudioManager.FX_FOCUS_NAVIGATION_RIGHT
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> AudioManager.FX_KEY_CLICK
            else -> return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - last < 85) return
        last = now
        runCatching {
            if (android.provider.Settings.System.getInt(c.contentResolver, android.provider.Settings.System.SOUND_EFFECTS_ENABLED, 1) != 0)
                (c.getSystemService(Context.AUDIO_SERVICE) as AudioManager).playSoundEffect(effect, .12f)
        }
    }
}

/** Provider categories are authoritative. Names are normalized, not guessed from movie titles. */
internal object BlofyStudioHubs {
    data class Studio(val name: String, val tint: Long, val pattern: Regex)
    private fun alias(english: String, arabic: String = "") = Regex(
        "(?<![a-z0-9])(?:" + english + ")(?![a-z0-9])" +
            if (arabic.isBlank()) "" else "|(?<!\\p{L})(?:" + arabic + ")(?!\\p{L})",
        RegexOption.IGNORE_CASE
    )
    val studios = listOf(
        Studio("Netflix", 0xFFE50914, alias("netflix|net[ ._-]*flix", "نت[ ._-]*فلكس|نت[ ._-]*فليكس|نيتفليكس|נטפליקס")),
        Studio("OSN+", 0xFF7734D8, alias("osn(?:[ ._-]*plus|\\+)?", "او[ ._-]*اس[ ._-]*ان|اوسن")),
        Studio("Apple TV+", 0xFF8D99AF, alias("apple(?:[ ._-]*tv)?(?:\\+|[ ._-]*plus)?", "ابل(?:[ ._-]*تي[ ._-]*في)?")),
        Studio("Prime Video", 0xFF00A8E1, alias("amazon(?:e|[ ._-]*prime)?|prime[ ._-]*video|prime[ ._-]*amazon|amzn|(?:es[ ._-]+|germany[ ._-]+)prime", "امازون|برايم(?:[ ._-]*فيديو)?")),
        Studio("Shahid", 0xFF16B88A, alias("shahid(?:[ ._-]*vip)?", "شاهد")),
        Studio("HBO", 0xFF8054CC, alias("hbo(?:[ ._-]*max)?", "اتش[ ._-]*بي[ ._-]*او")),
        Studio("Disney+", 0xFF3078F4, alias("disney(?:\\+|[ ._-]*plus)?", "ديزني|דיסני")),
        Studio("Marvel", 0xFFCB263B, alias("marvel", "مارفل|مارڤل")),
        Studio("Paramount+", 0xFF2465E6, alias("paramount")),
        Studio("Discovery+", 0xFF2866B0, alias("discovery", "ديسكفري")),
        Studio("Watch IT", 0xFF217BDB, alias("watch[ ._-]*it", "واتش[ ._-]*ات")),
        Studio("TOD", 0xFF9145EB, alias("tod", "تود")),
        Studio("Viu", 0xFFF1B822, alias("viu", "فيو")),
        Studio("Crunchyroll", 0xFFED791F, alias("crunchyroll")),
        Studio("Hulu", 0xFF1DBE80, alias("hulu")),
        Studio("Viaplay", 0xFFE72C60, alias("viaplay")),
        Studio("SkyShowtime", 0xFF6678D9, alias("sky[ ._-]*showtime")),
        Studio("Showtime", 0xFFCA2334, alias("showtime")),
        Studio("DreamWorks", 0xFF639BE8, alias("dreamworks")),
        Studio("Studio Ghibli", 0xFF3AAAD0, alias("studio[ ._-]*ghibli")),
        Studio("Universal", 0xFF799FC9, alias("^universal$")),
        Studio("Nickelodeon", 0xFFF08221, alias("nickelodeon")),
        Studio("Star Wars", 0xFFC6A53C, alias("star[ ._-]*wars")),
        Studio("Adult Swim", 0xFF8491A4, alias("adult[ ._-]*swim")),
        Studio("FIFA+", 0xFF376DDE, alias("fifa\\+")),
        Studio("Videoland", 0xFFD83139, alias("videoland")),
        Studio("NPO+", 0xFFE78D25, alias("npo\\+")),
        Studio("Voyo", 0xFF8044C4, alias("voyo")),
        Studio("Globoplay", 0xFFED4862, alias("globoplay")),
        Studio("ViX", 0xFFF07832, alias("vix(?:[ ._-]*premium)?")),
        Studio("Movistar", 0xFF1A9CE7, alias("movistar")),
        Studio("Atresplayer / STARZ / RTVE", 0xFFB14C68, alias("atresplayer[ ._-]+starz[ ._-]+rtve")),
        Studio("Joyn", 0xFF27AA91, alias("joyn")),
        Studio("RTL+", 0xFF9D54CF, alias("rtl\\+")),
        Studio("ZDF", 0xFFEE8132, alias("zdf[ ._-]*mediathek")),
        Studio("FOX+", 0xFFC34A52, alias("fox\\+")),
        Studio("Sky", 0xFF507DE0, alias("^sky$")),
        Studio("TV2 Play", 0xFF358FE0, alias("tv2[ ._-]*play")),
        Studio("NRK", 0xFF5087B5, alias("nrk")),
        Studio("VGTV", 0xFFD14454, alias("vgtv")),
        Studio("MTV Katsomo", 0xFF558EB4, alias("mtv[ ._-]*katsomo")),
        Studio("Ruutu", 0xFF8762CD, alias("ruutu")),
        Studio("Yle Areena", 0xFF2EAAAE, alias("yle[ ._-]*areena")),
        Studio("TV4 Play", 0xFFCE3D4A, alias("tv4[ ._-]*play")),
        Studio("BluTV", 0xFF467DDA, alias("blutv")),
        Studio("Exxen", 0xFFF3C845, alias("exxen")),
        Studio("GAIN", 0xFFCA3869, alias("gain[ ._-]*orijinal")),
        Studio("tabii", 0xFF1BAFA7, alias("tabii")),
        Studio("ATV", 0xFFE99138, alias("turkish[ ._-]*atv")),
        Studio("Kanal D", 0xFF3D83D2, alias("kanal[ ._-]*d")),
        Studio("NOW", 0xFFCA405A, alias("turkish[ ._-]*now[ ._-]*tv")),
        Studio("Show TV", 0xFFB45DAC, alias("show[ ._-]*tv")),
        Studio("TV8", 0xFFCE4B48, alias("turkish[ ._-]*tv8")),
        Studio("Cinaf TV", 0xFF3CA882, alias("cinaf[ ._-]*tv")),
        Studio("Ibaka TV", 0xFFC06592, alias("ibaka[ ._-]*tv")),
        Studio("Iroko TV", 0xFF4A9DC9, alias("iroko[ ._-]*tv")),
        Studio("National Geographic", 0xFFCBAF39, alias("national[ ._-]*geographic", "ناشيونال[ ._-]*جيوغرافيك")),
        Studio("Al Jazeera", 0xFFC3A160, alias("al[ ._-]*jazeera", "الجزيرة[ ._-]*(?:360|الوثائقية)")),
        Studio("Al Mashhad", 0xFF3282C7, alias("al[ ._-]*mashhad", "برامج[ ._-]*المشهد")),
        Studio("Green TV", 0xFF39B183, alias("green[ ._-]*tv")),
        Studio("HUM TV", 0xFF457ACF, alias("hum[ ._-]*tv")),
        Studio("Kan Box", 0xFF397BBE, alias("kan[ ._-]*box")),
        Studio("Mako+", 0xFF8055CE, alias("mako[ ._-]*\\+")),
        Studio("FreeTV", 0xFF31A7BF, alias("free[ ._-]*tv")),
        Studio("MTV Studios", 0xFF9B8A51, alias("mtv[ ._-]*studios"))
    )
    fun normalized(group: String): String =
        java.text.Normalizer.normalize(group, java.text.Normalizer.Form.NFKC)
            .replace(Regex("[\\u064B-\\u065F\\u0670\\u0640]"), "")
            .replace(Regex("[أإآ]"), "ا")
            .replace(Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]"), "")
    fun matches(studio: Studio, group: String): Boolean {
        val name=normalized(group)
        if(studio.name=="Showtime" && Regex("sky[ ._-]*showtime",RegexOption.IGNORE_CASE).containsMatchIn(name)) return false
        return studio.pattern.containsMatchIn(name)
    }
    fun tint(title: String) = studios.firstOrNull { title == it.name || title.startsWith(it.name + " · ") }?.let { Color(it.tint) }
    data class Category(val kind: Kind, val name: String, val count: Int, val items: List<Item>, val db: Boolean)
    data class Hub(val studio: Studio, val categories: List<Category>) {
        val entries: Long get() = categories.sumOf { it.count.toLong() }
    }

    /** Discover from category names, not every title. DB shelves page titles
     * when opened; the home row only needs category names and counts. */
    suspend fun discover(ctx: Context, all: List<Item>, noAdult: Boolean): List<Hub> {
        val job=currentCoroutineContext()
        val matchesByName=HashMap<String,List<Studio>>()
        fun studiosFor(name:String)=matchesByName.getOrPut(name){studios.filter{matches(it,name)}}
        val categories=ArrayList<Category>()
        if(PlaylistStore.dbKey!=null){
            val catalog=PlaylistStore.catalog(ctx)?:throw IllegalStateException("Studio category index not ready")
            for(kind in listOf(Kind.MOVIE,Kind.SERIES)){
                for((category,count) in DbCats.shown(ctx,catalog,kind)){
                    job.ensureActive()
                    val name=category.name
                    if(PrivateCats.isPrivate(kind,name)||(noAdult&&ParentalLogic.isAdult(name,"")))continue
                    if(studiosFor(name).isEmpty())continue
                    // Never copy the in-memory title window into every platform.
                    categories.add(Category(kind,name,count,emptyList(),true))
                }
            }
        }else{
            val groups=linkedMapOf<Pair<Kind,String>,MutableList<Item>>()
            for((n,item) in all.withIndex()){
                if(n%256==0)job.ensureActive()
                if(item.kind==Kind.LIVE||CatPlaceholder.isPlaceholder(item))continue
                if(noAdult&&ParentalLogic.isAdult(item.group,item.title))continue
                if(studiosFor(item.group).isEmpty())continue
                groups.getOrPut(item.kind to item.group){ArrayList()}.add(item)
            }
            for((group,items) in groups){
                job.ensureActive()
                if(PrivateCats.isPrivate(group.first,group.second))continue
                val visible=PrivateCats.filter(items).distinctBy{it.id}
                if(visible.isNotEmpty())categories.add(Category(group.first,group.second,visible.size,visible,false))
            }
        }
        job.ensureActive()
        return studios.mapNotNull{studio->
            val matching=categories.filter{studio in studiosFor(it.name)}
            if(matching.isEmpty())null else Hub(studio,matching)
        }
    }
}

internal fun Modifier.blofyStudioTint(title: String): Modifier {
    val color = BlofyStudioHubs.tint(title) ?: return this
    return background(Brush.verticalGradient(listOf(color.copy(alpha = .22f), Color.Transparent, Color.Transparent)))
}

@Composable
private fun BlofyStudioCategories(hub: BlofyStudioHubs.Hub, onClose: () -> Unit, onBrowse: (BrowseReq) -> Unit) {
    val focus = remember { FocusRequester() }
    Dialog(onDismissRequest=onClose, properties=DialogProperties(usePlatformDefaultWidth=false)) {
        val shape=RoundedCornerShape(DS.RadiusPanel)
        Column(Modifier.widthIn(max=740.dp).fillMaxWidth(.9f).heightIn(max=590.dp)
            .clip(shape).background(Bg).background(Brush.verticalGradient(listOf(Color(hub.studio.tint).copy(alpha=.24f),Color.Transparent)))
            .verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(hub.studio.name, color=Color.White, fontSize=DS.TextSection, fontWeight=FontWeight.Bold, raw=true)
            Text(premiumText("اختر قسمًا من اشتراكك","Choose a category from your subscription"), color=Muted, fontSize=DS.TextBody, raw=true)
            FocusButton(premiumText("رجوع","Back"), Modifier.focusRequester(focus), compact=true, onClick=onClose)
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            for (kind in listOf(Kind.MOVIE,Kind.SERIES)) {
                val categories=hub.categories.filter { it.kind==kind }
                if (categories.isEmpty()) continue
                Text(if(kind==Kind.MOVIE) premiumText("الأفلام","Movies") else premiumText("المسلسلات","Series"), color=Color.White,fontSize=DS.TextLead,raw=true)
                categories.forEach { cat ->
                    ListButton(cat.name + " · " + cat.count, Modifier.fillMaxWidth()) {
                        onClose()
                        onBrowse(BrowseReq(hub.studio.name + " · " + cat.name, cat.items,
                            db=if(cat.db) BrowseDbReq(cat.kind,cat.name) else null))
                    }
                }
            }
        }
    }
}

private class BlofyStudioListKey(private val value:List<Item>){
    override fun equals(other:Any?)=other is BlofyStudioListKey&&other.value===value
    override fun hashCode()=System.identityHashCode(value)
}

@Composable
internal fun BlofyStudioRow(all: List<Item>, version: Int, noAdult: Boolean, onBrowse: (BrowseReq) -> Unit) {
    val ctx=LocalContext.current
    val dbKey=PlaylistStore.dbKey
    val account=PlaylistStore.shownUrl
    val profile=Profiles.active
    val listKey=BlofyStudioListKey(all)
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
    }
    val hubs=result.orEmpty()
    var selected by remember(all,version,dbKey) { mutableStateOf<BlofyStudioHubs.Hub?>(null) }
    selected?.let { BlofyStudioCategories(it,{selected=null},onBrowse) }
    Column(Modifier.fillMaxWidth().padding(top=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(premiumText("المنصات والاستوديوهات","Studios & platforms"),Modifier.padding(start=RowPadX),color=Color.White,fontSize=DS.TextSection,fontWeight=FontWeight.Bold,raw=true)
        if(hubs.isEmpty()){
            Column(Modifier.fillMaxWidth().padding(horizontal=RowPadX,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                val message=when{
                    failed->premiumText("تعذر تحميل المنصات","Could not load platforms")
                    result==null||loading->premiumText("جاري تجهيز المنصات…","Loading platforms…")
                    else->premiumText("لا توجد فئات منصات مطابقة في الاشتراك الحالي","No matching platform categories in this subscription")
                }
                Text(message,color=Muted,fontSize=DS.TextBody,raw=true)
                if(failed||(result!=null&&!loading))PillButton(premiumText("إعادة تحميل المنصات","Retry platforms"),light=true){retry++}
            }
        }else LazyRow(contentPadding=PaddingValues(horizontal=RowPadX,vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            items(hubs,key={it.studio.name}) { hub ->
                val studio=hub.studio
                var focused by remember { mutableStateOf(false) }
                val scale by animateFloatAsState(if(focused) focusScale(1.04f) else 1f,label="studio")
                val tint=Color(studio.tint)
                val shape=RoundedCornerShape(DS.RadiusCard)
                Column(Modifier.width(182.dp).height(92.dp).graphicsLayer { scaleX=scale;scaleY=scale }
                    .clip(shape).background(Brush.verticalGradient(listOf(tint.copy(alpha=.32f),Surf)))
                    .border(if(focused) DS.PictureFocusBorder else DS.Line,if(focused) DS.FocusFill else DS.Hairline,shape)
                    .onFocusChanged { focused=it.isFocused }.clickable { selected=hub }.padding(14.dp),
                    verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(studio.name,color=Color.White,fontSize=20.sp,fontWeight=FontWeight.ExtraBold,raw=true)
                    Text(hub.categories.size.toString() + " " + premiumText("فئة","categories"),color=Tok.TextMid,fontSize=DS.TextHint,raw=true)
                }
            }
        }
    }
}

/** Pause sheet uses the existing metadata/cast cache; unavailable data is not fabricated. */
@Composable
internal fun BlofyXray(req: PlayReq, item: Item?, onDismiss: () -> Unit, onPerson: (PersonRef) -> Unit) {
    val ctx = LocalContext.current
    val first = remember { FocusRequester() }
    var meta by remember(req.itemId) { mutableStateOf<Meta?>(item?.let(MetaRepo::cached)) }
    var credits by remember(req.itemId) { mutableStateOf<Credits?>(null) }
    var finished by remember(req.itemId) { mutableStateOf(false) }
    var production by remember(req.itemId) { mutableStateOf<BlofyProductionFacts.Facts?>(null) }
    var episodeMeta by remember(req.itemId,req.season,req.episode){mutableStateOf<EpMeta?>(null)}
    LaunchedEffect(req.itemId,req.season,req.episode,item?.id,Lang.code()) {
        finished=false
        try{
            if(item!=null){
                val base=MetaRepo.cached(item)
                meta=base
                val central=BlofyCentralServices.detail(item,base,pauseInspection=true)
                if(central!=null){
                    meta=central.meta
                    credits=central.credits
                    production=central.facts
                    // Only exact provider season/episode numbering. Do not guess anime offsets.
                    if(item.kind==Kind.SERIES&&req.season>0&&req.episode>0)
                        {
                            val baseEpisode=BlofyCentralServices.season(central.meta.tmdbId,req.season,pauseInspection=true)?.episodes?.get(req.episode)
                            episodeMeta=baseEpisode
                            val maze=BlofyCentralServices.mazeSeason(central.meta.imdbId,req.season,pauseInspection=true)
                            episodeMeta=BlofyCentralServices.mergeMaze(baseEpisode,maze?.episodes?.get(req.episode),maze?.sourceUrl)
                        }
                }else{
                    meta=MetaRepo.extended(ctx,item)?:base
                    credits=meta?.let{CreditsRepo.credits(ctx,it)}
                }
            }
        }finally{finished=true}
    }
    Dialog(onDismissRequest=onDismiss, properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Box(Modifier.fillMaxSize(), contentAlignment=Alignment.CenterEnd) {
            Column(Modifier.widthIn(max=460.dp).fillMaxWidth(.86f).fillMaxHeight(.92f)
                .clip(RoundedCornerShape(DS.RadiusPanel)).background(Bg.copy(alpha=.96f))
                .verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceBetween, verticalAlignment=Alignment.CenterVertically) {
                    Text("BLOFY X-Ray", color=Accent2, fontSize=DS.TextSection, fontWeight=FontWeight.Bold, raw=true)
                    FocusButton(premiumText("إغلاق","Close"), Modifier.focusRequester(first), compact=true, onClick=onDismiss)
                }
                LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
                Text(item?.let{BlofyCinemaTitle.display(it)} ?: req.title, color=Color.White, fontSize=DS.TextSection, fontWeight=FontWeight.Bold, raw=true)
                meta?.takeIf{it.checked}?.let{m->
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        m.imdbRating?.replace(',','.')?.toDoubleOrNull()?.takeIf{it.isFinite()&&it>0&&it<=10}?.let{BlofyCinemaRating("IMDb",it,Color(0xFFF5C518),18)}
                        m.rating?.takeIf{it.isFinite()&&it>0&&it<=10}?.let{BlofyCinemaRating("TMDB",it,Color(0xFF65D9C7),18)}
                    }
                }
                if(req.season>0&&req.episode>0){
                    Text(premiumText("الموسم ","Season ")+req.season+" · "+premiumText("الحلقة ","Episode ")+req.episode,color=Tok.TextMid,fontSize=DS.TextBody,raw=true)
                    episodeMeta?.name?.let{Text(it,color=Color.White,fontSize=DS.TextBody,raw=true)}
                    BlofyEpisodeScores(episodeMeta)
                }
                val facts = listOfNotNull(meta?.year, meta?.runtime?.let { "$it " + premiumText("دقيقة","min") }, meta?.genres?.joinToString(" · ")?.takeIf { it.isNotBlank() })
                if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), color=Tok.TextMid, fontSize=DS.TextBody, raw=true)
                credits?.directors?.takeIf { it.isNotEmpty() }?.let { Text(premiumText("الإخراج: ","Directed by: ") + it.joinToString(", ") { p -> p.name }, color=Tok.TextMid, fontSize=DS.TextBody, raw=true) }
                production?.let { data ->
                    Text(premiumText("حقائق الإنتاج","Production facts"), color=Color.White, fontSize=DS.TextLead, fontWeight=FontWeight.Bold, raw=true)
                    data.budget?.let { Text(premiumText("الميزانية: ","Budget: ") + BlofyProductionFacts.money(it), color=Tok.TextMid, fontSize=DS.TextBody, raw=true) }
                    data.revenue?.let { Text(premiumText("الإيرادات: ","Revenue: ") + BlofyProductionFacts.money(it), color=Tok.TextMid, fontSize=DS.TextBody, raw=true) }
                    if (data.studios.isNotEmpty()) Text(premiumText("الإنتاج: ","Production: ") + data.studios.joinToString(" · "), color=Tok.TextMid, fontSize=DS.TextBody, raw=true)
                    if (data.countries.isNotEmpty()) Text(premiumText("بلدان الإنتاج: ","Production countries: ") + data.countries.joinToString(" · "), color=Tok.TextMid, fontSize=DS.TextBody, raw=true)
                    Text("TMDB", color=Muted, fontSize=DS.TextHint, raw=true)
                }
                Text(premiumText("الممثلون","Cast"), color=Color.White, fontSize=DS.TextLead, fontWeight=FontWeight.Bold, raw=true)
                val cast = credits?.cast.orEmpty()
                if (cast.isEmpty()) Text(if (!finished) premiumText("جاري تحميل البيانات…","Loading…") else premiumText("بيانات الممثلين غير متاحة لهذا العنوان.","Cast data unavailable for this title."), color=Muted, fontSize=DS.TextHint, raw=true)
                cast.chunked(2).forEach { row ->
                    Row(horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                        row.forEach { person -> PersonCard(person, onClick={ onPerson(PersonRef(person.id, person.name, person.photo, item?.id)) }) }
                    }
                }
                Text(premiumText("المعلومات المتاحة من بيانات العمل؛ لا تُعرض معلومات غير موثقة.","Facts are sourced from available title metadata."), color=Muted, fontSize=DS.TextHint, raw=true)
            }
        }
    }
}
