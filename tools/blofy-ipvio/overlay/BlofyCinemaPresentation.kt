package com.ipvio.stream

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect

/** Presentation-only changes. Never change catalog titles, IDs or playback URLs. */
internal object BlofyCinemaTitle {
    // Only known catalogue labels, separated from the title by an explicit
    // provider delimiter. Do not remove arbitrary words, numbers or years.
    private val tags=setOf("NF","SH","IS","SC","OSN","OSN+","AMZ","APTV","HBO","DSNP","DISNEY+",
        "NETFLIX","SHAHID","AMAZON","PRIME VIDEO","APPLE TV+","APPLE TV","VOD","MOV","SERIES",
        "4K","8K","UHD","FHD","HD","SD","2160P","4320P","1080P","HDR","HDR10","DV",
        "AR","EN","DE","FR","ES","IT","PT","RU","TR","HI","JP","JA","KO","KR","CN","ZH","NL","PL","SE","NO","DK","FI","US","UK",
        "MULTI","DUB","DUBBED","SUBS","ANM","ANIME","TOP","GR","IR","VIP","FEATURED","TRENDING","IN-TL","IN-TA","IN-HI","IN-ML","IN-KN","IN-TE")
    private val prefix=Regex("""^(\[[^\[\]]{1,32}\]\s*|([^:|–—]{1,40}?)(?:\s+[-–—]\s+|\s*[:|]\s+))""")
    fun clean(raw:String):String {
        var title=raw.trim()
        repeat(6){
            val m=prefix.find(title)?:return title.ifBlank{raw}
            val candidate=(m.groups[2]?.value?:m.value.trim().removePrefix("[").removeSuffix("]")).trim().uppercase(java.util.Locale.ROOT)
            val pieces=candidate.split(Regex("[-_]+")).map{it.trim()}
            if(candidate !in tags && !(pieces.size>1&&pieces.all{it in tags||it=="S"}&&pieces.any{it in tags}))return title.ifBlank{raw}
            // A bare IT: is also a genuine title (IT: Welcome to Derry).
            // Require an explicit bracket or provider delimiter for this ambiguous label.
            if(candidate=="IT" && !m.value.trimStart().startsWith("[") && m.value.trimEnd().endsWith(":"))return title
            val rest=title.substring(m.range.last+1).trim()
            if(rest.isBlank())return title.ifBlank{raw}
            title=rest
        }
        return title.ifBlank{raw}
    }
    fun display(item:Item):String=if(item.kind==Kind.LIVE)item.title else clean(item.title)
}

@Composable
internal fun BlofyPosterScores(item:Item,base:Meta?,modifier:Modifier=Modifier){
    if(item.kind==Kind.LIVE||CatPlaceholder.isPlaceholder(item))return
    val fetched by key(item.id,item.year,base?.tmdbId,base?.year,base?.checked,Lang.code()) {
        produceState(BlofyCentralServices.cachedPosterScores(item,base)) {
            launch {
                if(BlofyCentralServices.posterScores(item,base)==null){
                    delay(13_000L)
                    BlofyCentralServices.posterScores(item,base)
                }
            }
            BlofyCentralServices.observePosterScores(item,base).collect{value=it}
        }
    }
    val imdb=fetched?.imdb?:base?.takeIf{it.checked}?.imdbRating?.replace(',','.')?.toDoubleOrNull()?.takeIf{it.isFinite()&&it>0&&it<=10}
    val tmdb=fetched?.tmdb?:base?.takeIf{it.checked&&it.tmdbId>0}?.rating?.takeIf{it.isFinite()&&it>0&&it<=10}
    if(imdb==null&&tmdb==null)return
    Column(modifier,verticalArrangement=Arrangement.spacedBy(3.dp),horizontalAlignment=Alignment.End){
        imdb?.let{BlofyCinemaRating("IMDb",it,Color(0xFFF5C518),13)}
        tmdb?.let{BlofyCinemaRating("TMDB",it,Color(0xFF65D9C7),13)}
    }
}

/** Bounded on-focus request; the cache-only poster path does not request full metadata. */
@Composable
internal fun rememberBlofyHeroMeta(item:Item,base:Meta?,enabled:Boolean):Meta?{
    val ctx=LocalContext.current
    val resolved by key(item.id,item.year,base?.tmdbId,base?.year,Lang.code(),enabled) {
        produceState(BlofyCentralServices.cachedDetail(item,base)?.meta?:base) {
            if(enabled&&item.kind!=Kind.LIVE&&!DemoMode.active){
                val initial=BlofyCentralServices.cachedDetail(item,base)
                if(initial!=null){value=initial.meta;return@produceState}
                delay(120)
                val needsIdentity=item.kind==Kind.SERIES&&item.year==null&&item.tmdb<=0&&base?.year.isNullOrBlank()&&(base?.tmdbId?:0)<=0
                val identity=if(needsIdentity&&!PlaylistStore.loading&&!Mem.heapTight(.72)&&!AppNav.playing&&XtreamLogic.isLazy(item)){
                    // A focused legacy Xtream series may not yet have imported its year.
                    MetaRepo.providerMeta(ctx,item)?:base
                }else base
                if(identity!=null&&value==null)value=identity
                BlofyCentralServices.detail(item,identity)?.let{value=it.meta}
            }
        }
    }
    return resolved?:base
}

/** A category-sourced logo is shown only when the category matches one studio,
 * and only for the eight already bundled brand assets. No guessed affiliations. */
@Composable
internal fun BlofyPosterMarkers(item:Item,modifier:Modifier=Modifier){
    if(item.kind==Kind.LIVE||CatPlaceholder.isPlaceholder(item))return
    val studio=remember(item.group){
        BlofyStudioHubs.studios.filter{BlofyStudioHubs.matches(it,item.group)}.singleOrNull()
            ?.takeIf{it.name in setOf("Netflix","OSN+","Apple TV+","Prime Video","Shahid","HBO","Disney+","Marvel")}
    }
    val addedRecently=remember(item.added){
        val now=System.currentTimeMillis()/1000
        item.added>0&&item.added<=now&&now-item.added<=7*86400L
    }
    if(studio==null&&!addedRecently)return
    Column(modifier,verticalArrangement=Arrangement.spacedBy(4.dp)){
        if(studio!=null)BlofyStudioLogo(studio,Modifier.size(55.dp,25.dp),compact=true)
        if(addedRecently)Text("NEW",Modifier.background(Color(0xFF8729DE),RoundedCornerShape(5.dp))
            .padding(horizontal=5.dp,vertical=2.dp),color=Color.White,fontSize=spx(11),
            fontWeight=FontWeight.Bold,raw=true,maxLines=1)
    }
}


/** When a source has no artwork, reuse the same batch as the ratings.
 * Existing covers stay in place until the replacement is ready. */
@Composable
internal fun BlofyMissingPoster(item:Item,base:Meta?,modifier:Modifier=Modifier){
    if(item.kind==Kind.LIVE||CatPlaceholder.isPlaceholder(item)||!item.logo.isNullOrBlank()||base?.poster!=null)return
    val entry by key(item.id,item.year,base?.tmdbId,base?.checked,Lang.code()){
        produceState(BlofyCentralServices.cachedPosterScores(item,base)){
            launch { BlofyCentralServices.posterScores(item,base) }
            BlofyCentralServices.observePosterScores(item,base).collect{value=it}
        }
    }
    val url=entry?.artwork?.firstOrNull()?:return
    coil.compose.AsyncImage(url,BlofyCinemaTitle.display(item),modifier,
        contentScale=androidx.compose.ui.layout.ContentScale.Crop)
}


/** A quiet studio signature on the hero. A logo is displayed only for an
 * unambiguous existing provider category and an already bundled asset. */
@Composable
internal fun BlofyHeroBrand(item:Item){
    val ar=Lang.code()=="ar"
    val studio=remember(item.group){
        BlofyStudioHubs.studios.filter{BlofyStudioHubs.matches(it,item.group)}.singleOrNull()
    }
    val type=when(item.kind){
        Kind.MOVIE->if(ar)"فيلم" else "MOVIE"
        Kind.SERIES->if(ar)"مسلسل" else "SERIES"
        Kind.LIVE->if(ar)"بث مباشر" else "LIVE"
    }
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Box(Modifier.width(3.dp).height(18.dp).background(Accent2,RoundedCornerShape(2.dp)))
        Text(type,color=Color.White,fontSize=spx(15),fontWeight=FontWeight.Bold,raw=true,maxLines=1)
        if(studio!=null){
            if(studio.name in setOf("Netflix","OSN+","Apple TV+","Prime Video","Shahid","HBO","Disney+","Marvel"))
                BlofyStudioLogo(studio,Modifier.size(80.dp,28.dp),compact=true)
            else Text(studio.name,color=Color(studio.tint),fontSize=spx(15),fontWeight=FontWeight.Bold,raw=true,maxLines=1)
        }else Text("BLOFY CINEMA",color=Accent2,fontSize=spx(15),fontWeight=FontWeight.Bold,raw=true)
        qualityOf(item)?.let{BlofyCinemaQuality(it)?.let{q->BlofyCinemaQualityTag(q)}}
    }
}


/** Same verified title artwork treatment for films and series, in the title slot.
 * Keep the readable title until the transparent artwork actually loads. */
@Composable
internal fun BlofyArtworkTitle(item:Item,meta:Meta?,size:Int,maxLines:Int=2){
    val url=meta?.takeIf{it.checked&&it.isTv==(item.kind==Kind.SERIES)}?.blofyTitleLogo
    var loaded by remember(item.id,url){mutableStateOf(false)}
    val titleH=dpx(if(size>=68)112 else 86)
    Box(Modifier.fillMaxWidth().height(titleH),contentAlignment=Alignment.CenterStart){
        if(!loaded||url==null) Text(raw=true,text=BlofyCinemaTitle.display(item),color=Tok.TextHi,
            fontSize=spx(size),lineHeight=spx(size+8),fontWeight=FontWeight.ExtraBold,
            maxLines=maxLines,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        if(url!=null) coil.compose.AsyncImage(model=url,contentDescription=BlofyCinemaTitle.display(item),
            modifier=Modifier.widthIn(max=dpx(420)).height(titleH).alpha(if(loaded)1f else 0f),
            contentScale=androidx.compose.ui.layout.ContentScale.Fit,
            alignment=Alignment.CenterStart,
            onSuccess={loaded=true},onError={loaded=false})
    }
}

/** Alternate kinds rather than allowing a movie-heavy catalogue to consume all hero slots. */
internal fun blofyCinemaFeatured(movies:List<Item>,series:List<Item>,limit:Int=6):List<Item>{
    val m=movies.asSequence().filter{it.kind==Kind.MOVIE&&!CatPlaceholder.isPlaceholder(it)}.distinctBy{it.id}.take(limit).toList()
    val s=series.asSequence().filter{it.kind==Kind.SERIES&&!CatPlaceholder.isPlaceholder(it)}.distinctBy{it.id}.take(limit).toList()
    return buildList { for(i in 0 until limit){m.getOrNull(i)?.let{add(it)};s.getOrNull(i)?.let{add(it)}} }.take(limit)
}


/** Wrap the complete detail facts and give each source its own vote counter.
 * No fictitious zero values, no age label and no provider-derived score
 * presented as a verified IMDb or TMDB score. */
@Composable
internal fun BlofyDetailHeaderFacts(item:Item,meta:Meta?,detail:BlofyCentralServices.Detail?){
    val ar=Lang.code()=="ar"
    fun label(a:String,e:String)=if(ar)a else e
    val m=detail?.meta?:meta
    val verified=m?.takeIf{it.checked&&it.isTv==(item.kind==Kind.SERIES)}
    val countries=detail?.facts?.countries.orEmpty().ifEmpty{verified?.countries.orEmpty()}.map{country->
        if(country.length==2&&country.all{it.isLetter()})java.util.Locale("",country.uppercase(java.util.Locale.ROOT)).getDisplayCountry(Lang.locale()) else country
    }.distinct()
    val facts=buildList<String>{
        add(if(item.kind==Kind.SERIES)label("مسلسل","Series") else label("فيلم","Movie"))
        qualityOf(item)?.let{BlofyCinemaQuality(it)}?.let{add(it)}
        (m?.year?:item.year?.toString())?.takeIf{it.isNotBlank()}?.let{add(it)}
        val minutes=detail?.series?.runtime?:m?.runtime
        minutes?.takeIf{it>1}?.let{add(if(ar)"$it دقيقة" else "$it min")}
        m?.genres.orEmpty().filter{it.isNotBlank()}.take(3).takeIf{it.isNotEmpty()}?.let{add(it.joinToString(" / "))}
        if(countries.isNotEmpty())add(label("الدولة: ","Country: ")+countries.take(3).joinToString(" / "))
        if(item.kind==Kind.SERIES){
            val count=seriesCountText(item)
            if(count.isNotBlank())add(count)
            val status=when(detail?.series?.status){
                "Returning Series","Running"->label("مستمر","Returning")
                "Ended"->label("منتهٍ","Ended")
                "Canceled","Cancelled"->label("ملغى","Canceled")
                "In Production"->label("قيد الإنتاج","In production")
                "Planned"->label("مخطط له","Planned")
                else->null
            }
            status?.let{add(it)}
            detail?.series?.premiered?.let{add(label("بداية العرض: ","Premiered: ")+it)}
            detail?.series?.ended?.let{add(label("نهاية العرض: ","Ended: ")+it)}
        }
        if(detail!=null&&detail.facts.studios.isNotEmpty())
            add(label("الإنتاج: ","Production: ")+detail.facts.studios.take(2).joinToString(" / "))
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text(facts.distinct().joinToString("  •  "),color=Tok.TextMid,fontSize=spx(16),lineHeight=spx(25),raw=true)
        val imdb=verified?.imdbRating?.replace(',','.')?.toDoubleOrNull()?.takeIf{it.isFinite()&&it>0&&it<=10}
        val tmdb=verified?.rating?.takeIf{it.isFinite()&&it>0&&it<=10}
        if(imdb!=null||tmdb!=null)Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            if(imdb!=null)BlofyHeaderRating("IMDb",imdb,detail?.imdbVotes,Color(0xFFF5C518))
            if(tmdb!=null)BlofyHeaderRating("TMDB",tmdb,detail?.tmdbVotes,Color(0xFF65D9C7))
        }
    }
}

@Composable
private fun BlofyHeaderRating(source:String,value:Double,votes:Long?,tint:Color){
    Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){
        BlofyCinemaRating(source,value,tint,23)
        votes?.takeIf{it>0}?.let{
            Text(java.text.NumberFormat.getIntegerInstance(Lang.locale()).format(it)+
                if(Lang.code()=="ar")" صوت" else " votes",color=Muted,fontSize=spx(13),raw=true)
        }
    }
}


/** Icon-only detail action, preserving existing callbacks and focus restoration.
 * The caption is visible on focus without changing the row width. */
@Composable
internal fun BlofyDetailAction(label:String,icon:AIcon,selected:Boolean=false,onClick:()->Unit){
    var focused by remember{mutableStateOf(false)}
    val shape=RoundedCornerShape(50)
    val caption=Lang.tr(label)
    Column(Modifier.width(dpx(84)),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(4.dp)){
        Box(Modifier.size(dpx(68),dpx(48)).clip(shape)
            .background(if(focused)DS.FocusFill else Color.Black.copy(alpha=.38f))
            .border(1.dp,if(focused)DS.FocusFill else if(selected)Accent2 else DS.GlassLine,shape)
            .onFocusChanged{focused=it.isFocused}.trackFocus()
            .semantics{contentDescription=caption}
            .clickable(onClick=onClick),contentAlignment=Alignment.Center){
            AppIcon(icon,if(focused)DS.FocusInk else if(selected)Accent2 else Color.White,size=dpx(25))
        }
        Text(caption,color=if(focused)Tok.TextHi else Color.Transparent,fontSize=spx(12),
            raw=true,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

@Composable
internal fun BlofyEpisodeScores(em:EpMeta?,modifier:Modifier=Modifier){
    val tmdb=em?.rating?.takeIf{it.isFinite()&&it>0&&it<=10}
    val maze=em?.blofyMazeRating?.takeIf{it.isFinite()&&it>0&&it<=10}
    if(tmdb==null&&maze==null)return
    Column(modifier.clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha=.78f)).padding(3.dp),
        verticalArrangement=Arrangement.spacedBy(3.dp)){
        if(tmdb!=null)BlofyCinemaRating("TMDB",tmdb,Color(0xFF65D9C7),14)
        if(maze!=null)BlofyCinemaRating("TVmaze",maze,Color(0xFF90CFC9),12)
    }
}


/** Production companies and actual broadcaster/network identities are distinct
 * from home category hubs. Only the matched TMDB payload supplies logos. */
@Composable
internal fun BlofyProductionBrands(data:BlofyProductionFacts.Facts){
    val ar=Lang.code()=="ar"
    val companies=(data.companyBrands+data.studios.map{BlofyProductionFacts.Brand(it)})
        .distinctBy{it.name.lowercase(java.util.Locale.ROOT)}
    BlofyBrandShelf(if(ar)"شركات الإنتاج" else "Production companies",companies)
    BlofyBrandShelf(if(ar)"شبكات العرض" else "Networks",data.networkBrands)
}

@Composable
private fun BlofyBrandShelf(title:String,brands:List<BlofyProductionFacts.Brand>){
    if(brands.isEmpty())return
    Column(Modifier.fillMaxWidth().padding(top=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Text(title,color=Color.White,fontSize=DS.TextSection,fontWeight=FontWeight.Bold,raw=true)
        BoxWithConstraints(Modifier.fillMaxWidth()){
            val columns=(maxWidth.value/150f).toInt().coerceIn(1,8)
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                brands.chunked(columns).forEach{line->
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        line.forEach{brand->
                            val shape=RoundedCornerShape(12.dp)
                            var loaded by remember(brand.name,brand.logoUrl){mutableStateOf(false)}
                            Box(Modifier.width(140.dp).height(76.dp).clip(shape)
                                .background(Color.White.copy(alpha=.065f))
                                .border(1.dp,Color.White.copy(alpha=.15f),shape)
                                .padding(8.dp),contentAlignment=Alignment.Center){
                                if(!loaded||brand.logoUrl==null)
                                    Text(brand.name,color=Color.White,fontSize=spx(14),raw=true,
                                        maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                if(brand.logoUrl!=null)
                                    coil.compose.AsyncImage(model=brand.logoUrl,contentDescription=brand.name,
                                        modifier=Modifier.fillMaxWidth().height(52.dp).background(Color.White,RoundedCornerShape(6.dp))
                                            .then(if(loaded)Modifier else Modifier.alpha(0f)),
                                        contentScale=androidx.compose.ui.layout.ContentScale.Fit,
                                        onSuccess={loaded=true},onError={loaded=false})
                            }
                        }
                    }
                }
            }
        }
    }
}


/** Keep the real still whenever it loads; label a season/title fallback so it
 * can never be mistaken for the episode's own artwork. */
@Composable
internal fun BlofyEpisodeArt(still:String?,fallback:String?,episode:Int,mazeStill:String?=null){
    var failed by remember(still,mazeStill,fallback){mutableStateOf(emptySet<String>())}
    val exact=still?.takeIf{it.isNotBlank()&&it !in failed}
    val maze=mazeStill?.takeIf{it.isNotBlank()&&it !in failed}
    val art=exact?:maze?:fallback?.takeIf{it.isNotBlank()&&it !in failed}
    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
        if(art!=null){
            coil.compose.AsyncImage(model=art,contentDescription=null,modifier=Modifier.fillMaxSize(),
                contentScale=ContentScale.Crop,onError={failed=failed+art})
            if(art==mazeStill || (exact==null&&maze==null))
                Text(if(art==mazeStill)"TVmaze" else if(Lang.code()=="ar")"صورة العمل · $episode" else "Title artwork · E$episode",
                    modifier=Modifier.align(Alignment.BottomStart).padding(5.dp).clip(RoundedCornerShape(5.dp))
                        .background(Color.Black.copy(alpha=.75f)).padding(horizontal=6.dp,vertical=3.dp),
                    color=Color.White,fontSize=spx(12),raw=true,maxLines=1)
        }else Text("E$episode",color=Color.White,fontSize=spx(26),fontWeight=FontWeight.ExtraBold,raw=true)
    }
}


/** Subtle artwork-derived illumination, without a second HTTP/image request.
 * Sample only the existing decoded bitmap, never run this in light/weak mode.
 * The existing artwork and title contrast remain the authoritative layers. */
@Composable
internal fun BlofyCinemaBackdrop(url:String,modifier:Modifier=Modifier,alignment:Alignment=Alignment.Center){
    if(DemoMode.active||DevicePerf.reduceVisuals||Look.motion==0||DevicePerf.profile.imageTier<2||Mem.previewPressure||Mem.heapTight(.70)){
        ArtImage(url,null,modifier,contentScale=ContentScale.Crop,alignment=alignment)
        return
    }
    val ctx=LocalContext.current
    val request=remember(ctx,url){coil.request.ImageRequest.Builder(ctx).data(url).allowHardware(false).build()}
    var tint by remember(url){mutableStateOf<Color?>(null)}
    Box(modifier){
        coil.compose.AsyncImage(model=request,contentDescription=null,modifier=Modifier.fillMaxSize(),
            contentScale=ContentScale.Crop,alignment=alignment,
            onSuccess={state->
                val bitmap=(state.result.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
                tint=bitmap?.let{blofySampleArtwork(it)}
            },onError={tint=null})
        tint?.let{c->
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                Color.Transparent,Color.Transparent,c.copy(alpha=.12f),c.copy(alpha=.32f)))))
        }
    }
}

private fun blofySampleArtwork(bitmap:android.graphics.Bitmap):Color?=runCatching{
    if(bitmap.isRecycled||bitmap.width<2||bitmap.height<2)return@runCatching null
    var rs=0.0;var gs=0.0;var bs=0.0;var total=0.0
    // 49 samples from the existing artwork, no resized bitmap allocation.
    for(y in 1..7)for(x in 1..7){
        val p=bitmap.getPixel((bitmap.width-1)*x/8,(bitmap.height-1)*y/8)
        val r=android.graphics.Color.red(p);val g=android.graphics.Color.green(p);val b=android.graphics.Color.blue(p)
        val max=maxOf(r,g,b);val min=minOf(r,g,b)
        if(max<30||min>225||android.graphics.Color.alpha(p)<128)continue
        val weight=(max-min+12).toDouble()
        rs+=r*weight;gs+=g*weight;bs+=b*weight;total+=weight
    }
    if(total<=0.0)null else Color((rs/total/255.0).toFloat(),(gs/total/255.0).toFloat(),(bs/total/255.0).toFloat())
}.getOrNull()
