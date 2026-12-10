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
        if(enabled&&item.kind!=Kind.LIVE&&!DemoMode.active){
            delay(650)
            value=BlofyCentralServices.detail(item,base)
        }
    }
    return details?.meta?:base
}
