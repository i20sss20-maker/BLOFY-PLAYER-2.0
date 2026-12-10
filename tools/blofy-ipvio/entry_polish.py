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


# Phone linking remains local-only. Keep the QR payload untouched, and center all
# scan instructions so RTL never pushes the image to the edge of its card.
s=files[a]
start=s.index("private fun PhoneCardTv(")
end=s.index("private fun ModeTab(",start)
qr=s[start:end]
old='Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {'
assert qr.count(old)==1
qr=qr.replace(old,'Column(Modifier.fillMaxWidth(), horizontalAlignment=Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {')
old='Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {'
assert qr.count(old)==1
qr=qr.replace(old,'Column(Modifier.fillMaxWidth(), horizontalAlignment=Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {')
qr=qr.replace('QrImage(address, 180.dp)','QrImage(address, 180.dp)')
qr=qr.replace('Text("OK = groß", color = Muted, fontSize = DS.TextHint)','Text(entryText("اضغط OK للتكبير","Press OK to enlarge"), color = Muted, fontSize = DS.TextHint,raw=true)')
qr=qr.replace('Text("Einfacher mit dem Handy", color = Accent2, fontSize = DS.TextSection, fontWeight = FontWeight.Bold)','Text(entryText("ربط الجوال محليًا","Local phone pairing"), color = Accent2, fontSize = DS.TextSection, fontWeight = FontWeight.Bold,raw=true)')
qr=qr.replace('"Die Übertragung vom Handy ist gerade nicht verfügbar. Das Gerät muss mit dem WLAN verbunden sein."','entryText("اتصل بشبكة Wi-Fi خاصة لربط الجوال.","Connect to a private Wi-Fi network to pair your phone.")')
old='Text("Oder Adresse im Browser eintippen:", color = Muted, fontSize = DS.TextHint)'
assert qr.count(old)==1
qr=qr.replace(old,'Text(entryText("أو افتح العنوان في متصفح الجوال","Or open the address on your phone"), color = Muted, fontSize = DS.TextHint,raw=true)')
old='Text(address, color = Accent2, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, raw = true)\n                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {\n                        Text("Code", color = Muted, fontSize = DS.TextLead)\n                        Text(code, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 4.sp)\n                    }'
assert qr.count(old)==1
qr=qr.replace(old,'''CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr){
                        Text(address, color=Accent2,fontSize=19.sp,fontWeight=FontWeight.Bold,raw=true,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                    }
                    Text(entryText("رمز الربط","Pairing code"),color=Muted,fontSize=DS.TextHint,raw=true)
                    CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr){
                        Box(Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xFF261B36)).padding(horizontal=24.dp,vertical=8.dp)){
                            Text(code,color=Color.White,fontSize=30.sp,fontWeight=FontWeight.ExtraBold,letterSpacing=6.sp,raw=true)
                        }
                    }
                    if(address.startsWith("http://10.0.2.15:")) Text(entryText("عنوان المحاكي محلي وقد لا يصل إليه الجوال.","This emulator address may not be reachable from your phone."),color=DS.Warning,fontSize=14.sp,raw=true,textAlign=androidx.compose.ui.text.style.TextAlign.Center)''')
# The private-network warning must remain visible in the QR card.
qr=qr.replace('fontSize = DS.TextHint, lineHeight = 21.sp,raw=true)','fontSize = DS.TextHint, lineHeight = 21.sp,raw=true,textAlign=androidx.compose.ui.text.style.TextAlign.Center)')
files[a]=s[:start]+qr+s[end:]
# A single animation clock serves both the mark and the loading line.
# Read the animated state in the drawing/layer phases, not the whole form composition.
change(a,'    val phase=PlaylistStore.phase\n    Box(Modifier.fillMaxSize()','''    val phase=PlaylistStore.phase
    val animateEntry=Look.motion>0 && !DevicePerf.reduceVisuals
    val turn=remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(animateEntry) {
        if(animateEntry) {
            while(true) {
                turn.snapTo(0f)
                turn.animateTo(1f,androidx.compose.animation.core.tween(2400,easing=androidx.compose.animation.core.LinearEasing))
            }
        } else turn.snapTo(0f)
    }
    Box(Modifier.fillMaxSize()''')
change(a,'            BrandMark(Modifier.size(76.dp))\n            BrandWordmark(Modifier.height(31.dp))','''            Box(Modifier.size(104.dp),contentAlignment=Alignment.Center){
                Box(Modifier.fillMaxSize().graphicsLayer { rotationZ=if(animateEntry)turn.value*360f else 0f }
                    .drawBehind {
                        val stroke=2.5.dp.toPx()
                        val inset=stroke/2
                        val diameter=(size.minDimension-stroke).coerceAtLeast(0f)
                        drawArc(Brush.sweepGradient(listOf(Color.Transparent,Color(0xFF8E38E6),Color(0xFFE4C6FF),Color.Transparent)),
                            startAngle=0f,sweepAngle=320f,useCenter=false,
                            topLeft=androidx.compose.ui.geometry.Offset(inset,inset),
                            size=androidx.compose.ui.geometry.Size(diameter,diameter),
                            style=androidx.compose.ui.graphics.drawscope.Stroke(stroke,cap=androidx.compose.ui.graphics.StrokeCap.Round))
                    })
                BrandMark(Modifier.size(80.dp).graphicsLayer { rotationZ=if(animateEntry)turn.value*360f else 0f })
            }
            BrandWordmark(Modifier.height(31.dp))''')
change(a,'''            if(known) {
                CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                    Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(50)).background(Color(0xFF30233E))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(Brush.horizontalGradient(listOf(Color(0xFF8545DA),Color(0xFFCE9DFF)))))
                    }
                }
                Text(entryText("تنزيل البيانات","Downloading data")+" · "+(progress*100).toInt()+"%",color=Accent2,fontSize=16.sp,raw=true)
            } else {
                Text(if(downloaded) entryText("جاري معالجة البيانات وحفظها…","Processing and saving data…")
                    else entryText("جاري التحميل · الحجم غير محدد","Loading · total size unavailable"),
                    color=Accent2,fontSize=16.sp,raw=true)
            }
            if(read>0L) Text(String.format(java.util.Locale.ROOT,"%.1f MB",read/1048576.0),color=Color(0xFFB8ACC9),fontSize=15.sp,raw=true)''','''            CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                Box(Modifier.fillMaxWidth(.86f).height(7.dp).clip(RoundedCornerShape(50))
                    .background(Color(0xFF30233E)).drawBehind {
                        val width=size.width
                        val h=size.height
                        if(known) {
                            val filled=width*frac.coerceIn(0f,1f)
                            if(filled>0f) drawRect(Brush.horizontalGradient(listOf(Color(0xFF7723D9),Color(0xFFCE9DFF)),0f,filled),size=androidx.compose.ui.geometry.Size(filled,h))
                            if(animateEntry && filled>0f) {
                                val beam=filled*.30f
                                val x=(filled+beam)*turn.value-beam
                                drawRect(Brush.horizontalGradient(listOf(Color.Transparent,Color(0x99FFFFFF),Color.Transparent),x,x+beam),
                                    topLeft=androidx.compose.ui.geometry.Offset(x.coerceAtLeast(0f),0f),
                                    size=androidx.compose.ui.geometry.Size((minOf(filled,x+beam)-x.coerceAtLeast(0f)).coerceAtLeast(0f),h))
                            }
                        } else {
                            val beam=width*.28f
                            val x=if(animateEntry)(width+beam)*turn.value-beam else (width-beam)/2
                            drawRect(Brush.horizontalGradient(listOf(Color.Transparent,Color(0xFF943CED),Color(0xFFE3BFFF),Color.Transparent),x,x+beam),
                                topLeft=androidx.compose.ui.geometry.Offset(x.coerceAtLeast(0f),0f),
                                size=androidx.compose.ui.geometry.Size((minOf(width,x+beam)-x.coerceAtLeast(0f)).coerceAtLeast(0f),h))
                        }
                    })
                if(known) Text((progress*100).toInt().toString()+"%",color=Accent2,fontSize=20.sp,fontWeight=FontWeight.Bold,raw=true)
                if(read>0L) Text(String.format(java.util.Locale.ROOT,"%.1f MB",read/1048576.0),color=Color(0xFFB8ACC9),fontSize=15.sp,raw=true)
            }
            if(!known && downloaded) Text(entryText("معالجة البيانات وحفظها…","Processing and saving data…"),color=Accent2,fontSize=16.sp,raw=true)''')

for name,s in files.items():
    (src/name).write_text(s,encoding="utf-8")
print("BLOFY_ENTRY_POLISH=PASS")
