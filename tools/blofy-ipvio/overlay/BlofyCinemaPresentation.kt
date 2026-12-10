package com.ipvio.stream

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Presentation-only changes. Never change catalog titles, IDs or playback URLs. */
internal object BlofyCinemaTitle {
    // Only known catalogue labels, separated from the title by an explicit
    // provider delimiter. Do not remove arbitrary words, numbers or years.
    private val tags=setOf("NF","SH","IS","SC","OSN","OSN+","AMZ","APTV","HBO","DSNP","DISNEY+",
        "NETFLIX","SHAHID","AMAZON","PRIME VIDEO","APPLE TV+","APPLE TV","VOD","MOV","SERIES",
        "4K","8K","UHD","FHD","HD","SD","2160P","4320P","1080P","HDR","HDR10","DV",
        "AR","EN","DE","FR","ES","IT","PT","RU","TR","HI","JP","JA","KO","KR","CN","ZH","NL","PL","SE","NO","DK","FI","US","UK",
        "MULTI","DUB","DUBBED","SUBS","ANM","ANIME","TOP","GR","IR","VIP","FEATURED","TRENDING")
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
    val fetched by produceState<BlofyCentralServices.PosterScores?>(null,item.id,item.year,base?.tmdbId,base?.year,base?.checked,Lang.code()){
        value=null
        delay(450)
        value=BlofyCentralServices.posterScores(item,base)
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
    val details by produceState<BlofyCentralServices.Detail?>(null,item.id,item.year,base?.tmdbId,base?.year,Lang.code(),enabled){
        value=null
        if(enabled&&item.kind!=Kind.LIVE&&!DemoMode.active){
            delay(650)
            value=BlofyCentralServices.detail(item,base)
        }
    }
    return details?.meta?:base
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
    val entry by produceState<BlofyCentralServices.PosterScores?>(null,item.id,item.year,base?.tmdbId,base?.checked,Lang.code()){
        value=null
        delay(450)
        value=BlofyCentralServices.posterScores(item,base)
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
    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.CenterStart){
        if(!loaded||url==null) Text(raw=true,text=BlofyCinemaTitle.display(item),color=Tok.TextHi,
            fontSize=spx(size),lineHeight=spx(size+8),fontWeight=FontWeight.ExtraBold,
            maxLines=maxLines,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        if(url!=null) coil.compose.AsyncImage(model=url,contentDescription=BlofyCinemaTitle.display(item),
            modifier=Modifier.widthIn(max=dpx(360)).height(dpx(if(size>=68)96 else 76)),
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
