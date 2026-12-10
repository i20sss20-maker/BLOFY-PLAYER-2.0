package com.ipvio.stream

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The verified Wikidata records, not synthetic awards. The horizontal
 * shelves avoid a 40-row wall of text while retaining every returned record. */
@Composable
internal fun BlofyAwardsSection(meta:Meta?) {
    if(!BlofyCentralServices.ENABLED||meta==null||!meta.checked||meta.tmdbId<=0||DemoMode.active)return
    val rows by produceState(emptyList<BlofyCentralServices.Award>(),meta.tmdbId,meta.isTv) {
        value=emptyList()
        value=BlofyCentralServices.awards(meta)
    }
    if(rows.isEmpty())return
    val ar=Lang.code()=="ar"
    val gold=Color(0xFFF5C518)
    val silver=Color(0xFFC5B7F2)
    val ordered=remember(rows){rows.sortedWith(compareByDescending<BlofyCentralServices.Award>{it.won}.thenByDescending{it.year?:0})}
    Column(Modifier.fillMaxWidth().padding(vertical=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Text(if(ar)"الجوائز والترشيحات" else "Awards & nominations",color=Color.White,fontSize=DS.TextSection,fontWeight=FontWeight.Bold,raw=true)
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            AwardCount(if(ar)"فوز" else "Wins",rows.count{it.won},gold,Modifier.weight(1f))
            AwardCount(if(ar)"ترشيحات" else "Nominations",rows.count{!it.won},silver,Modifier.weight(1f))
        }
        // The groups are small and bounded by the actual service contract.
        // Use a regular column of compact cards: no hidden/unreachable records.
        ordered.chunked(2).forEach{pair->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                for(award in pair){
                    val tint=if(award.won)gold else silver
                    val shape=RoundedCornerShape(12.dp)
                    Column(Modifier.weight(1f).heightIn(min=86.dp).background(
                        Brush.verticalGradient(listOf(tint.copy(alpha=.12f),Surf)),shape)
                        .border(1.dp,tint.copy(alpha=.3f),shape).padding(12.dp),
                        verticalArrangement=Arrangement.spacedBy(4.dp)){
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            AppIcon(if(award.won)AIcon.Star else AIcon.Sparkle,tint,size=18.dp)
                            Text(if(award.won){if(ar)"فائز" else "Winner"}else{if(ar)"مرشح" else "Nominee"},
                                color=tint,fontSize=DS.TextHint,fontWeight=FontWeight.Bold,raw=true)
                            award.year?.let{Text(it.toString(),color=Muted,fontSize=DS.TextHint,raw=true)}
                        }
                        Text(award.name,color=Color.White,fontSize=DS.TextBody,fontWeight=FontWeight.SemiBold,raw=true,maxLines=2,overflow=TextOverflow.Ellipsis)
                        award.category?.let{Text(it,color=Tok.TextMid,fontSize=DS.TextHint,raw=true,maxLines=2,overflow=TextOverflow.Ellipsis)}
                    }
                }
                if(pair.size==1)Spacer(Modifier.weight(1f))
            }
        }
        Text("Wikidata",color=Muted,fontSize=DS.TextHint,raw=true)
    }
}
@Composable
private fun AwardCount(label:String,count:Int,tint:Color,modifier:Modifier){
    val shape=RoundedCornerShape(12.dp)
    Row(modifier.background(tint.copy(alpha=.10f),shape).border(1.dp,tint.copy(alpha=.30f),shape).padding(12.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
        Text(count.toString(),color=tint,fontSize=DS.TextSection,fontWeight=FontWeight.ExtraBold,raw=true)
        Text(label,color=Color.White,fontSize=DS.TextLead,raw=true)
    }
}
