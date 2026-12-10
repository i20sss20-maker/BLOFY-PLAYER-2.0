"""Insert only native UI entry points; no server activation in this preview."""
from pathlib import Path
import shutil,sys
root=Path(sys.argv[1]); overlay=Path(__file__).parent/"overlay"
src=root/"app/src/main/java/com/ipvio/stream"
tests=root/"app/src/test/java/com/ipvio/stream"
def patch(path,old,new,count=1):
    s=path.read_text()
    assert s.count(old)==count,(path,old,s.count(old))
    path.write_text(s.replace(old,new))
shutil.copyfile(overlay/"BlofyNativeFeatures.kt",src/"BlofyNativeFeatures.kt")
shutil.copyfile(overlay/"BlofyActivationTransport.kt",src/"BlofyActivationTransport.kt")
shutil.copyfile(overlay/"BlofyDeviceIdentity.kt",src/"BlofyDeviceIdentity.kt")
shutil.copyfile(overlay/"BlofyPaidRoutes.kt",src/"BlofyPaidRoutes.kt")
shutil.copyfile(overlay/"BlofyPaidCatalog.kt",src/"BlofyPaidCatalog.kt")
shutil.copyfile(overlay/"BlofyPaidRoutesTest.kt",tests/"BlofyPaidRoutesTest.kt")
shutil.copyfile(overlay/"BlofyCodeInputTest.kt",tests/"BlofyCodeInputTest.kt")
p=src/"AddPlaylistScreen.kt"
patch(p,"    val scope = rememberCoroutineScope()\n","    val scope = rememberCoroutineScope()\n    var blofyCodeOpen by remember { mutableStateOf(false) }\n    if (blofyCodeOpen) BlofyCodeDialog({ blofyCodeOpen = false }, onDone)\n")
patch(p,'                        ListButton("Manuell eingeben", Modifier.fillMaxWidth().focusRequester(hubFocus), primary = true) { manual = true }','                        ListButton("BLOFY", Modifier.fillMaxWidth()) { blofyCodeOpen = true }\n                        ListButton("Manuell eingeben", Modifier.fillMaxWidth().focusRequester(hubFocus), primary = true) { manual = true }')
patch(p,'                FocusButton("M3U-Link", Modifier.focusRequester(startFocus), primary = !xtream && !stalker, compact = true) { xtream = false; stalker = false }','                FocusButton("BLOFY", compact = true) { blofyCodeOpen = true }\n                FocusButton("M3U-Link", Modifier.focusRequester(startFocus), primary = !xtream && !stalker, compact = true) { xtream = false; stalker = false }')
p=src/"SearchScreen.kt"
anchor='                Text(Lang.tr("Suche"), color = Color.White, fontSize = skf(38), fontWeight = FontWeight.ExtraBold, raw = true)'
patch(p,anchor,'                var blofyAiOpen by remember { mutableStateOf(false) }\n                if (blofyAiOpen) BlofyAiDialog({ blofyAiOpen = false }) { SearchState.query = it }\n                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {\n                    '+anchor.strip()+'\n                    FocusButton("BLOFY AI", compact = true) { blofyAiOpen = true }\n                }')
patch(src/"MenuLogic.kt",'const val DEFAULT_HIDDEN = "4,6"','const val DEFAULT_HIDDEN = "4,6,10"')
print("NATIVE_FEATURES_STAGED=CODE_DIALOG,AI_DIALOG,LOCAL_SEARCH; SERVER_BINDING=OFF")
