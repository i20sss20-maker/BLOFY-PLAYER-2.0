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
    private val prefixes=Regex("^(?:(?:NF|SH|IS|OSN\\+?|NETFLIX|SHAHID|AMAZON|PRIME VIDEO|APPLE TV\\+?|DISNEY\\+?|4K|8K|FHD|UHD|HDR)\\s*[-:|–]\\s*)",RegexOption.IGNORE_CASE)
    fun clean(raw:String):String {
        var value=raw.trim()
        repeat(4){
            val next=prefixes.replaceFirst(value,"").trim()
            if(next.isNotEmpty())value=next
        }
        return value.ifBlank{raw}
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
    val imdb=fetched?.imdb?:base?.imdbRating?.replace(',','.')?.toDoubleOrNull()?.takeIf{it.isFinite()&&it>0&&it<=10}
    val tmdb=fetched?.tmdb?:base?.takeIf{it.tmdbId>0}?.rating?.takeIf{it.isFinite()&&it>0&&it<=10}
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
