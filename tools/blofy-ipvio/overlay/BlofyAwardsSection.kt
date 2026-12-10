package com.ipvio.stream

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun BlofyAwardsSection(meta:Meta?) {
    if(!BlofyCentralServices.ENABLED||meta==null||!meta.checked||meta.tmdbId<=0)return
    val rows by produceState(emptyList<BlofyCentralServices.Award>(),meta.tmdbId,meta.isTv) {
        value=BlofyCentralServices.awards(meta)
    }
    if(rows.isEmpty())return
    val ar=Lang.code()=="ar"
    Column(Modifier.fillMaxWidth().padding(top=12.dp,bottom=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text(if(ar)"الجوائز والترشيحات" else "Awards & nominations",color=Color.White,fontSize=DS.TextSection,fontWeight=FontWeight.Bold,raw=true)
        Text((if(ar)"فوز: " else "Wins: ")+rows.count{it.won}+"  ·  "+(if(ar)"ترشيحات: " else "Nominations: ")+rows.count{!it.won},color=Accent2,fontSize=DS.TextLead,raw=true)
        for(award in rows.take(40)){
            Text(listOfNotNull(if(award.won)if(ar)"فاز" else "Won" else if(ar)"مرشح" else "Nominated",award.name,award.category,award.year?.toString()).joinToString(" · "),
                color=Tok.TextMid,fontSize=DS.TextBody,raw=true)
        }
        Text("Wikidata",color=Muted,fontSize=DS.TextHint,raw=true)
    }
}
