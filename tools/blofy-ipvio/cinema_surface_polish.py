"""Strict presentation-only patches after the untouched upstream core guard. No player, EPG, download or playlist logic changes."""
from pathlib import Path
import sys
src=Path(sys.argv[1])/"app/src/main/java/com/ipvio/stream"
def patch(name,old,new):
    p=src/name
    t=p.read_text()
    assert t.count(old)==1,(name,old,t.count(old))
    p.write_text(t.replace(old,new))
patch("LiveTab.kt","            .background(bgC)\n            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }\n            .menuKeys(onMenu = { menu = true }, onLong = { menu = true })","            .background(bgC)\n            .border(DS.Line,if(f)DS.FocusFill else DS.Hairline,shape)\n            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }\n            .menuKeys(onMenu = { menu = true }, onLong = { menu = true })")
patch("LiveTab.kt","Box(Modifier.fillMaxWidth().height(DS.ProgressHeight)) {\n                Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(ink.acc))","Box(Modifier.fillMaxWidth().height(DS.ProgressHeight).clip(RoundedCornerShape(DS.RadiusPillPercent)).background(ink.mid.copy(alpha=.18f))) {\n                Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(DS.RadiusPillPercent)).background(ink.acc))")
patch("LoadingOverlay.kt","val barW = 480.dp","val barW = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp - DS.PageX * 2).coerceIn(120.dp,480.dp)")
patch("LoadingOverlay.kt","BrandMark(Modifier.size(96.dp).rotate(if (moving) spin else 0f))","BrandMark(Modifier.size(96.dp))")
patch("LoadingOverlay.kt","Modifier.width(barW).height(4.dp).clip(RoundedCornerShape(DS.RadiusPillPercent))","Modifier.width(barW).height(8.dp).clip(RoundedCornerShape(DS.RadiusPillPercent))")
patch("DownloadUi.kt","                        Column(Modifier.width(420.dp)) {","                        Column(Modifier.weight(1f)) {")
patch("DownloadUi.kt","    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {\n        val playable = r.state == DownloadState.COMPLETED","    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(DS.RadiusCard)).background(Surf).border(DS.Line,DS.Hairline,RoundedCornerShape(DS.RadiusCard)).padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {\n        val playable = r.state == DownloadState.COMPLETED")
patch("DownloadUi.kt","        var titleMod = Modifier.width(420.dp)\n        if (focus != null) titleMod = titleMod.focusRequester(focus)\n        if (playable) titleMod = titleMod.clickable { onPlay?.invoke(r) }","        var titleFocused by remember(r.id){mutableStateOf(false)}\n        var titleMod = Modifier.fillMaxWidth().clip(RoundedCornerShape(DS.RadiusField))\n        if (focus != null) titleMod = titleMod.focusRequester(focus)\n        if (playable) titleMod = titleMod.background(if(titleFocused)DS.FocusFill else DS.Overlay1).onFocusChanged{titleFocused=it.isFocused}.clickable { onPlay?.invoke(r) }.padding(10.dp)")
patch("DownloadUi.kt","            Text(raw = true, text = r.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)","            Text(raw = true, text = r.title, color = if(titleFocused)DS.FocusInk else Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)")
patch("DownloadUi.kt","                Text(status + \"  ·  \" + SettingsLogic.fmtBytes(r.bytes), color = Muted, fontSize = 15.sp)","                Text(status + \"  ·  \" + SettingsLogic.fmtBytes(r.bytes), color = if(titleFocused)DS.FocusInk else if(r.missing||r.state==DownloadState.FAILED)DS.Error else if(r.state==DownloadState.COMPLETED)DS.Success else Accent2, fontSize = 15.sp)")
patch("DownloadUi.kt","        // Queue actions. Pause and resume are one button","        Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){\n        // Queue actions. Pause and resume are one button")
patch("DownloadUi.kt","        ConfirmPill(\"Löschen\") { DownloadStore.removeId(ctx, r.id) }\n    }\n}","        ConfirmPill(\"Löschen\") { DownloadStore.removeId(ctx, r.id) }\n        }\n    }\n}")
print("BLOFY_P03I=LIVE_CHANNEL_ROWS,LOADER_BRANDING,DOWNLOAD_CARD_FOCUS_AND_STATES")
