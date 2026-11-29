import {readFileSync,writeFileSync} from 'node:fs';
const transform=(html,css,app,profile)=>{
function one(s,a,b){if(s.split(a).length!==2)throw Error("Unexpected source "+a);return s.replace(a,b)}
html=one(html,'<html lang="ar" dir="rtl">','<html lang="ar" dir="rtl" data-blofy-device="tv" data-blofy-input="remote" data-blofy-edition="smart-tv">');
html=one(html,'BLOFY STREAM — Web','BLOFY STREAM — Smart TV');
html=one(html,'<p>جار التحقق من الاشتراك…</p>','<p id="smart-boot-status">جار التحقق من الاشتراك…</p><button type="button" class="btn" id="smart-boot-retry" hidden>إعادة المحاولة</button>');
html=html.replace(/2026\.11\.28\.56\.0\.3/g,'2026.11.30.smart.1');
css+='\n/* Smart TV entry: independent of CSS Grid, CSS variables and viewport units. */\nhtml[data-blofy-edition="smart-tv"],html[data-blofy-edition="smart-tv"] body{height:100%;margin:0;background:#080e15;color:#f5f7fa}\nhtml[data-blofy-edition="smart-tv"] #app{height:100%}\nhtml[data-blofy-edition="smart-tv"] .login-screen{display:table;table-layout:fixed;width:100%;height:100%;min-height:100%;padding:0;background:#080e15}\nhtml[data-blofy-edition="smart-tv"] .login-screen:before{content:"";display:table-cell;width:0;vertical-align:middle}\nhtml[data-blofy-edition="smart-tv"] .login-screen{display:-webkit-flex;display:flex;-webkit-align-items:center;align-items:center;-webkit-justify-content:center;justify-content:center}\nhtml[data-blofy-edition="smart-tv"] .login-panel{margin:auto;width:540px;max-width:90%;box-sizing:border-box;background:#142330;color:#fff;padding:28px;text-align:center;border:1px solid #31767a}\nhtml[data-blofy-edition="smart-tv"] .login-panel p{color:#e1f0f2;font-size:18px}\nhtml[data-blofy-edition="smart-tv"] .login-brand{color:#54ded0}\nhtml[data-blofy-edition="smart-tv"] .login-brand small{color:#e1f0f2}\nhtml[data-blofy-edition="smart-tv"] [hidden]{display:none!important}\n';
app=one(app,"var family=deviceExperience(navigator.userAgent,navigator.maxTouchPoints,coarse);","var family='tv';");
app=one(app,"xhr.withCredentials=true;xhr.timeout=mediaStop?6500:40000;","xhr.withCredentials=true;xhr.timeout=mediaStop?6500:(S.route==='boot'&&endpoint==='/api/session')?12000:40000;");
app=one(app,"if(attempt<3){setTimeout(function(){if(S.route==='boot'&&!S.userVerified)bootSession(attempt+1)},[1000,2500,5000][attempt]);return}","if(attempt<1){setTimeout(function(){if(S.route==='boot'&&!S.userVerified)bootSession(attempt+1)},1000);return}");
app=one(app,"افتح tv.blofyplayer.com في متصفح التلفزيون","افتح smart.blofyplayer.com في متصفح التلفزيون");
app=one(app,"if('serviceWorker' in navigator&&window.isSecureContext){","if(document.documentElement.getAttribute('data-blofy-edition')!=='smart-tv'&&'serviceWorker' in navigator&&window.isSecureContext){");
profile+='\n/* Independent ES5 boot watchdog: never modifies an authenticated session. */\n(function(){if(typeof document==="undefined"||document.documentElement.getAttribute("data-blofy-edition")!=="smart-tv")return;var retry=document.getElementById("smart-boot-retry");if(retry)retry.onclick=function(){window.location.reload()};window.setTimeout(function(){var status=document.getElementById("smart-boot-status"),button=document.getElementById("smart-boot-retry");if(!status||!button)return;status.textContent="تعذر بدء الواجهة أو الاتصال. اشتراكك لم يتغير." ;button.hidden=false;button.removeAttribute("hidden");try{button.focus()}catch(e){}},30000)})();\n';

// TVs cannot use the OPFS offline library reliably. Keep the main UI parseable
// without async/await, even on browsers without native generator support.
function replaceSection(start,end,replacement){
 const a=app.indexOf(start),b=app.indexOf(end,a+start.length);
 if(a<0||b<0||app.indexOf(start,a+start.length)!==-1)throw Error('Unexpected offline section '+start);
 app=app.slice(0,a)+replacement+'\n'+app.slice(b);
}
replaceSection('function offlineSupported(){','function offlineRows(','function offlineSupported(){return false}');
replaceSection('async function offlineFolder(','function offlineMessage(','function offlineFolder(){throw Error("unsupported")}');
replaceSection('function drawOfflineDownloads(','function offlineOnlyScreen(','function drawOfflineDownloads(){closeOfflineVideo();var root=document.getElementById("offline-library");if(root)root.textContent="التنزيل دون إنترنت غير متاح على نسخة التلفزيون."}');
replaceSection('async function saveOfflineDownload(','function downloadsScreen(','function saveOfflineDownload(){offlineMessage("التنزيل دون إنترنت غير متاح على نسخة التلفزيون.")}');
replaceSection('function downloadsScreen(){','function requestWebDownload(','function downloadsScreen(){shell("التنزيلات",\'<div class="empty-state">التنزيل دون إنترنت متاح على نسخة الجوال المدعومة، وليس التلفزيون.</div>\');restoreView("downloads")}');
if(/\basync\s+function\b/.test(app))throw Error('Unsupported async syntax remains in Smart TV shell');
return {html,css,app,profile};
};
const files=['index.html','styles.css','app.js','profile-transfer.js'];
const result=transform(...files.map(f=>readFileSync(f,'utf8')));
[ result.html,result.css,result.app,result.profile ].forEach((s,i)=>writeFileSync(files[i],s));
