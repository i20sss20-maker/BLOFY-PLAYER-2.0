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
        Studio("Netflix", 0xFFE50914, alias("netflix|net[ ._-]*flix","نت[ ._-]*فلكس|نت[ ._-]*فليكس|نيتفليكس")),
        Studio("OSN+", 0xFF7734D8, alias("osn(?:[ ._-]*plus|\\+)?","او[ ._-]*اس[ ._-]*ان|اوسن")),
        Studio("Apple TV+", 0xFF8D99AF, alias("apple(?:[ ._-]*tv)?(?:\\+|[ ._-]*plus)?","ابل(?:[ ._-]*تي[ ._-]*في)?")),
        Studio("Prime Video", 0xFF00A8E1, alias("amazon(?:[ ._-]*prime)?|prime[ ._-]*video|prime[ ._-]*amazon|amzn","امازون|برايم(?:[ ._-]*فيديو)?")),
        Studio("Shahid", 0xFF16B88A, alias("shahid(?:[ ._-]*vip)?","شاهد")),
        Studio("HBO", 0xFF8054CC, alias("hbo(?:[ ._-]*max)?","اتش[ ._-]*بي[ ._-]*او")),
        Studio("Disney+", 0xFF3078F4, alias("disney(?:\\+|[ ._-]*plus)?","ديزني")),
        Studio("Marvel", 0xFFCB263B, alias("marvel","مارفل|مارڤل"))
    )
    fun normalized(group: String): String =
        java.text.Normalizer.normalize(group, java.text.Normalizer.Form.NFKC)
            .replace(Regex("[\\u064B-\\u065F\\u0670\\u0640]"), "")
            .replace(Regex("[أإآ]"), "ا")
            .replace(Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]"), "")
    fun matches(studio: Studio, group: String) = studio.pattern.containsMatchIn(normalized(group))
    fun tint(title: String) = studios.firstOrNull { title == it.name || title.startsWith(it.name + " · ") }?.let { Color(it.tint) }
    data class Category(val kind: Kind, val name: String, val count: Int, val items: List<Item>, val db: Boolean)
    data class Hub(val studio: Studio, val categories: List<Category>) {
        val entries: Long get() = categories.sumOf { it.count.toLong() }
    }

    /** Use the full category index when SQLite mode retains only a window of titles in RAM. */
    fun discover(ctx: Context, all: List<Item>, noAdult: Boolean): List<Hub> {
        val groups = linkedMapOf<Pair<Kind,String>,MutableList<Item>>()
        for (item in all) {
            if (item.kind == Kind.LIVE || CatPlaceholder.isPlaceholder(item)) continue
            if (noAdult && ParentalLogic.isAdult(item.group,item.title)) continue
            if (studios.none { matches(it,item.group) }) continue
            groups.getOrPut(item.kind to item.group) { ArrayList() }.add(item)
        }
        val categories = ArrayList<Category>()
        if (PlaylistStore.dbKey != null) {
            val catalog = PlaylistStore.catalog(ctx) ?: return emptyList()
            for (kind in listOf(Kind.MOVIE,Kind.SERIES)) {
                for ((category,count) in DbCats.shown(ctx,catalog,kind)) {
                    val name=category.name
                    if (PrivateCats.isPrivate(kind,name) || (noAdult && ParentalLogic.isAdult(name,""))) continue
                    if (studios.none { matches(it,name) }) continue
                    val visible = PrivateCats.filter(groups[kind to name].orEmpty()).distinctBy { it.id }
                    categories.add(Category(kind,name,count,visible.ifEmpty { listOf(CatPlaceholder.of(kind,name)) },true))
                }
            }
        } else {
            for ((key,items) in groups) {
                if (PrivateCats.isPrivate(key.first,key.second)) continue
                val visible=PrivateCats.filter(items).distinctBy { it.id }
                if (visible.isNotEmpty()) categories.add(Category(key.first,key.second,visible.size,visible,false))
            }
        }
        return studios.mapNotNull { studio ->
            val matching=categories.filter { matches(studio,it.name) }
            if (matching.isEmpty()) null else Hub(studio,matching)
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

@Composable
internal fun BlofyStudioRow(all: List<Item>, version: Int, noAdult: Boolean, onBrowse: (BrowseReq) -> Unit) {
    val ctx=LocalContext.current
    val dbKey=PlaylistStore.dbKey
    val hubs by produceState(emptyList<BlofyStudioHubs.Hub>(), all, version, noAdult,dbKey) {
        value=withContext(Dispatchers.Default) { BlofyStudioHubs.discover(ctx,all,noAdult) }
    }
    var selected by remember(all,version,dbKey) { mutableStateOf<BlofyStudioHubs.Hub?>(null) }
    selected?.let { BlofyStudioCategories(it,{selected=null},onBrowse) }
    if(hubs.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(premiumText("المنصات والاستوديوهات","Studios & platforms"),Modifier.padding(start=RowPadX),color=Color.White,fontSize=DS.TextSection,fontWeight=FontWeight.Bold,raw=true)
        LazyRow(contentPadding=PaddingValues(horizontal=RowPadX,vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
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
    LaunchedEffect(req.itemId) {
        if (item != null) {
            meta = MetaRepo.extended(ctx, item) ?: meta
            credits = meta?.let { CreditsRepo.credits(ctx, it) }
            production = meta?.let { BlofyProductionFacts.get(it) }
        }
        finished = true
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
                Text(item?.title ?: req.title, color=Color.White, fontSize=DS.TextSection, fontWeight=FontWeight.Bold, raw=true)
                meta?.imdbRating?.let { Text("IMDb  $it / 10", color=DS.ImdbYellow, fontSize=DS.TextLead, raw=true) }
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
