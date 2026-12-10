"""Unify BLOFY subscription entry screens after the existing cinema source pipeline."""
from pathlib import Path
import re, sys
root=Path(sys.argv[1])
src=root/"app/src/main/java/com/ipvio/stream"
names=("AddPlaylistScreen.kt","BlofyNativeFeatures.kt","SettingsHub.kt")
files={name:(src/name).read_text(encoding="utf-8") for name in names}
def change(name,old,new,count=1):
    s=files[name]
    if s.count(old)!=count: raise RuntimeError(f"Entry anchor drift: {name}: {old[:100]} ({s.count(old)})")
    files[name]=s.replace(old,new)
a="AddPlaylistScreen.kt"
n="BlofyNativeFeatures.kt"
# Keep mobile dialog, use the same form inline on TV instead of a separate pop-up.
change(a,'    if (blofyCodeOpen) BlofyCodeDialog({ blofyCodeOpen = false }, onDone)\n','')
change(a,'    val tv = sc == SizeClass.TV\n','    val tv = sc == SizeClass.TV\n    var blofyCodeBusy by remember { mutableStateOf(false) }\n    if (!tv && blofyCodeOpen) BlofyCodeDialog({ blofyCodeOpen = false }, onDone)\n')
change(a,'if (back == AddPlaylistStepLogic.Back.TO_STEP_ONE) manual = false else','if (back == AddPlaylistStepLogic.Back.TO_STEP_ONE) { manual = false; blofyCodeOpen = false } else')
change(a,'{ blofyCodeOpen = true }\n                        BlofyEntryButton("Xtream"','{ blofyCodeOpen = true; stalker=false; blofyPhonePanel=false; manual=true }\n                        BlofyEntryButton("Xtream"')
change(a,'{ xtream=true;stalker=false;manual=true }','{ blofyCodeOpen=false;xtream=true;stalker=false;blofyPhonePanel=false;manual=true }')
change(a,'{ xtream=false;stalker=false;manual=true }','{ blofyCodeOpen=false;xtream=false;stalker=false;blofyPhonePanel=false;manual=true }')
change(a,'                            ModeTab("BLOFY", false, Modifier.weight(1f)){blofyCodeOpen=true}\n                            ModeTab("M3U-Link", !xtream && !stalker, Modifier.weight(1f).focusRequester(manualFocus)) { xtream = false; stalker = false }\n                            ModeTab("Xtream-Login", xtream && !stalker, Modifier.weight(1f)) { xtream = true; stalker = false }',
'''                            ModeTab("BLOFY", blofyCodeOpen, Modifier.weight(1f).then(if(blofyCodeOpen) Modifier.focusRequester(manualFocus) else Modifier)) { blofyCodeOpen=true; stalker=false }
                            ModeTab("Xtream", !blofyCodeOpen && xtream && !stalker, Modifier.weight(1f).then(if(!blofyCodeOpen && xtream) Modifier.focusRequester(manualFocus) else Modifier)) { if(!blofyCodeBusy){ blofyCodeOpen=false; xtream=true; stalker=false } }
                            ModeTab("M3U", !blofyCodeOpen && !xtream && !stalker, Modifier.weight(1f).then(if(!blofyCodeOpen && !xtream) Modifier.focusRequester(manualFocus) else Modifier)) { if(!blofyCodeBusy){ blofyCodeOpen=false; xtream=false; stalker=false } }''')
change(a,'                        if (stalker) {\n                            Field(portal,','                        if (blofyCodeOpen) {\n                            BlofyCodeForm({ blofyCodeOpen=false; manual=false },onDone,focusOnEntry=false,onBusyChange={ blofyCodeBusy=it })\n                        } else {\n                        if (stalker) {\n                            Field(portal,')
change(a,'                        if (tooBig && !PlaylistStore.loading) ListButton("Sprachen wählen", Modifier.fillMaxWidth(), center = true) { startLoad(true) }','                        if (tooBig && !PlaylistStore.loading) ListButton(entryText("اختيار اللغات","Choose languages"), Modifier.fillMaxWidth(), center = true) { startLoad(true) }\n                        }')
change(a,'ListButton("Zurück", Modifier.weight(1f), center = true) { manual = false }','ListButton(entryText("رجوع","Back"), Modifier.weight(1f), center = true) { manual = false; blofyCodeOpen=false }')
# Selected tab and D-pad focus are distinct: purple selected surface, luminous focus outline.
change(a,'    val sc by animateFloatAsState(if (f) focusScale(1.04f) else 1f, focusTween(), label = "modeTab")','    val sc by animateFloatAsState(if (f) focusScale(1.015f) else 1f, focusTween(), label = "modeTab")')
change(a,'    val ink = if (f) DS.FocusInk else Color.White\n    Row(\n        modifier.graphicsLayer { scaleX = sc; scaleY = sc }\n            .clip(shape).background(if (f) DS.FocusFill else DS.Overlay1)','    val ink = Color.White\n    Row(\n        modifier.graphicsLayer { scaleX = sc; scaleY = sc }\n            .clip(shape).background(if (selected) Color(0xFF6525A7) else Color(0xFF241B30))\n            .border(if(f) 2.dp else 1.dp,if(f) Color(0xFFD7B6FF) else if(selected) Color(0xFFB77CFF) else Color(0xFF3A2B4B),shape)')
change(a,'if (!selected) Color.Transparent else if (f) DS.FocusInk else Accent1','if (!selected) Color.Transparent else Color.White')
# Remove the bulky legal notice from both entry layouts, retain it in About.
s=files[a]
s,k=re.subn(r'(?m)^[ \t]*// Many new users ask which link to enter:[^\n]*\n[ \t]*Column\(\n(?:(?!\n[ \t]*// The padding sits).)*?Text\("BLOFY STREAM unterstützt autorisierte Abonnements und eigene Wiedergabelisten\. Verwende nur Quellen, für die du eine Berechtigung hast\.",\n[ \t]*color = Muted, fontSize = [^\n]+\)\n[ \t]*\}\n','',s,flags=re.S)
if k!=2: raise RuntimeError(f"Entry notice anchors: {k}")
files[a]=s
for old,new,count in [
    ('entryText("إضافة قائمة تشغيل","Connect a subscription")','entryText("تسجيل الدخول","Sign in")',3),
    ('"Xtream-Login", primary','"Xtream", primary',1),
    ('"M3U-Link", Modifier.focusRequester(startFocus)','"M3U", Modifier.focusRequester(startFocus)',1),
    ('"Server (z. B. http://server.tld:8080)"','entryText("عنوان السيرفر (https://example.com)","Server address (https://example.com)")',2),
    ('"Benutzername"','entryText("اسم المستخدم","Username")',2),
    ('"Passwort",','entryText("كلمة المرور","Password"),',2),
    ('"http://…/playlist.m3u"','entryText("رابط M3U","M3U playlist URL")',2),
    ('"Aus Zwischenablage einfügen"','entryText("لصق الرابط","Paste URL")',2),
    ('"Datei vom Gerät"','entryText("اختيار ملف من الجهاز","Choose a file")',2),
    ('if (PlaylistStore.loading) "Lade…" else "Hinzufügen"','if (PlaylistStore.loading) entryText("جاري الاتصال…","Connecting…") else entryText("دخول","Sign in")',2),
    ('if (advanced) "Einfach" else "Erweitert"','if (advanced) entryText("إخفاء الخيارات","Hide options") else entryText("خيارات متقدمة","Advanced options")',1),
    ('entryText("الدخول من الجوال","Connect with phone")','entryText("الربط المحلي من الجوال","Connect locally with phone")',3),
    ('"Weiter ohne Playlist"','entryText("تجربة الواجهة","Explore demo")',2),
]:
    change(a,old,new,count)
# Use one code form implementation for TV and the mobile dialog, retaining the activation gate.
change(n,'internal fun BlofyCodeDialog(onClose: () -> Unit, onDone: () -> Unit) {\n    val ctx','''internal fun BlofyCodeDialog(onClose: () -> Unit, onDone: () -> Unit) {
    var busy by remember { mutableStateOf(false) }
    BlofyNativeDialog(btext("الدخول بكود BLOFY","BLOFY code sign-in"), { if(!busy) onClose() }) {
        BlofyCodeForm(onClose,onDone,focusOnEntry=true,onBusyChange={ busy=it })
    }
}

@Composable
internal fun BlofyCodeForm(onClose: () -> Unit,onDone: () -> Unit,focusOnEntry:Boolean,onBusyChange:(Boolean)->Unit={}) {
    val ctx''')
change(n,'''    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    BlofyNativeDialog(btext("الدخول بكود BLOFY","BLOFY code sign-in"), { if (!busy) onClose() }) {
        Text(btext("أدخل كود اشتراكك الحالي. لن يتم إنشاء اشتراك جديد.","Enter your existing subscription code."), color = Muted, fontSize = DS.TextBody, raw = true)''','''    LaunchedEffect(focusOnEntry) { if(focusOnEntry) runCatching { first.requestFocus() } }
    BackHandler(enabled=busy) { }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text(btext("أدخل كود اشتراكك","Enter your subscription code"), color = Muted, fontSize = DS.TextBody, raw = true)''')
# BackHandler imported explicitly only if absent.
if "import androidx.activity.compose.BackHandler\n" not in files[n]:
    change(n,"package com.ipvio.stream\n","package com.ipvio.stream\n\nimport androidx.activity.compose.BackHandler\n")
change(n,'الربط غير مفعّل في نسخة معاينة التصميم.','خدمة الدخول بالكود غير مفعّلة في هذه النسخة التجريبية.')
change(n,'Service connection is disabled in this design preview.','Code sign-in is unavailable in this preview build.')
change(n,'''        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FocusButton(if (busy) btext("جاري التفعيل…","Activating…") else btext("دخول","Sign in"), Modifier.focusRequester(first), primary = true) {''','''        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            ListButton(if (busy) btext("جاري التفعيل…","Activating…") else btext("دخول","Sign in"), Modifier.fillMaxWidth().focusRequester(first), primary = true,center=true) {''')
change(n,'            FocusButton(btext("رجوع","Back")) { if (!busy) onClose() }','            ListButton(btext("رجوع","Back"),Modifier.fillMaxWidth(),center=true) { if (!busy) onClose() }')
change("SettingsHub.kt",'Hint("IPVIO Stream ist ein Player und liefert selbst keine Inhalte. Nutze nur Quellen, für die du eine Berechtigung hast.")','Hint(if(Lang.code()=="ar") "يدعم BLOFY STREAM الاشتراكات وقوائم التشغيل المصرح بها. استخدم فقط المصادر التي تملك حق الوصول إليها." else "BLOFY STREAM supports authorized subscriptions and playlists. Only use sources you have permission to access.")')

# Busy state belongs to the same activation attempt; prevent switching forms mid-request.
start=files[n].index("internal fun BlofyCodeForm(")
end=files[n].index("internal fun BlofyAiDialog(",start)
body=files[n][start:end]
assert body.count("busy = true")==1 and body.count("finally { busy = false }")==1
body=body.replace("busy = true","busy = true; onBusyChange(true)").replace("finally { busy = false }","finally { busy = false; onBusyChange(false) }")
files[n]=files[n][:start]+body+files[n][end:]

for name,s in files.items():
    (src/name).write_text(s,encoding="utf-8")
print("BLOFY_ENTRY_POLISH=PASS")
