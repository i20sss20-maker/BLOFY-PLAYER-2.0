// Server-rendered, on-demand status page. No scripts, polling or admin actions.
const n=value=>Number.isSafeInteger(value)&&value>=0?new Intl.NumberFormat('ar-SA',{numberingSystem:'latn'}).format(value):'—';
const unit=(value,suffix)=>Number.isSafeInteger(value)&&value>=0?n(value)+' '+suffix:'—';
const fields=[
 ['القنوات النشطة','edge','activeFeeds'],['المشاهدون','edge','viewers'],
 ['قنوات قيد الإغلاق','edge','retiringFeeds'],['اتصالات المصدر النشطة','source','activeFeeds'],
 ['اتصالات المصدر قيد التحرير','source','pendingSourceReleaseSlots'],['المجموع المشغول من سعة المحرك','source','occupiedFeedSlots'],['الحد المحلي للقنوات','source','maxFeeds'],['اتصالات مرخصة محجوزة','source','reservedLicensedFeedSlots'],['إغلاق غير مؤكد في Edge','edge','unconfirmedOriginCleanup'],['أخطاء Origin','edge','originFailures'],
 ['متوسط بدء وصول البث','performance','firstMediaAverageMs','ms'],
 ['أقصى تأخر بدء البث','performance','firstMediaMaxMs','ms'],
 ['انتهاء مهلة بدء البث','performance','firstMediaTimeouts'],
 ['انتهاء مهلة وصول البيانات','performance','idleTimeouts'],
 ['ذروة المشاهدين','performance','peakViewers'],['البيانات المخزنة مؤقتًا','edge','bufferedBytes','B'],
 ['حجم البيانات الموزعة','performance','viewerBytesQueued','B']];
function card(id,data){
 const name=id==='hostbrr'?'HostBrr':'Linode';
 const state=!data?.reachable?'غير متاح للفحص':data.enabled?'V6 مفعّل':'V6 غير مفعّل';
 const transport=!data?.reachable||!data.enabled?'—':data.transport==='srt_pilot'?'SRT — تجريبي':data.transport==='local_pilot'?'SRT — محلي':'HTTPS';
 return '<section><h2 dir="ltr">'+name+'</h2><p class="state">'+state+'</p><p>النقل: '+transport+'</p><dl>'+
  fields.map(([label,group,key,suffix])=>'<div><dt>'+label+'</dt><dd dir="ltr">'+
   (suffix?unit(data?.reachable?data?.[group]?.[key]:null,suffix):n(data?.reachable?data?.[group]?.[key]:null))+'</dd></div>').join('')+'</dl></section>';
}
export function renderV6StatusPage(report={}){
 const timestamp=Number.isSafeInteger(report.observedAt)&&report.observedAt>=0&&report.observedAt<=8640000000000000?
  new Date(report.observedAt).toISOString():'—';
 return '<!doctype html><html lang="ar" dir="rtl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex,nofollow"><title>BLOFY V6 | المحركات</title>'+
 '<style>*{box-sizing:border-box}body{margin:0;background:#101923;color:#eaf0f6;font:16px system-ui,Tahoma,sans-serif;line-height:1.6}main{max-width:1100px;margin:auto;padding:24px}header{display:flex;gap:16px;align-items:center;justify-content:space-between;flex-wrap:wrap}h1{font-size:clamp(23px,4vw,34px);margin:0}a{color:#9dd9b4}nav{display:flex;gap:18px;flex-wrap:wrap}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,330px),1fr));gap:16px}section{background:#1a2937;border:1px solid #334758;border-radius:16px;padding:20px}h2{text-align:right;margin:0}.state{font-weight:700}dl{margin:0}dl div{display:flex;justify-content:space-between;gap:16px;padding:9px 0;border-bottom:1px solid #334758}dd{margin:0;font-variant-numeric:tabular-nums;font-weight:600}dt,small{color:#bccbd6}.note{background:#1a2937;padding:16px;border-radius:12px}a:focus-visible{outline:2px solid white}</style></head><body><main>'+
 '<header><h1>BLOFY ENGINE V6</h1><nav><a href="/admin/control-center/v6">تحديث الفحص</a><a href="/admin/control-center/health">حالة الخدمات</a><a href="/admin/control-center">إدارة STREAM</a></nav></header>'+
 '<p>فحص عند الطلب فقط · <small dir="ltr">'+timestamp+'</small></p><div class="grid">'+
 card('hostbrr',report.engines?.hostbrr)+card('linode',report.engines?.linode)+'</div>'+
 '<p class="note">القراءات محلية لكل محرك ولا تثبت سعة المزود أو تشغيل الفيديو على الأجهزة. الرمز — يعني أن القراءة غير متوفرة. لا تتضمن الصفحة أوامر تحويل أو تشغيل مراقبات تلقائية.</p></main></body></html>';
}
