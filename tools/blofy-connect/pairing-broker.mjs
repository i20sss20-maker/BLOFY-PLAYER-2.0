import { randomBytes, randomInt } from "node:crypto";

// Isolated staging state machine. Not a public HTTP service. Gateway must supply trusted client keys, enforce HTTPS, request limits, and authenticated TV ownership. Never log tokens or activation payloads. TV must use existing activation and playback authorization; this broker does not redeem or create subscriptions.

class PairingBroker {
  constructor({ now, token, pin, capacity = 500 }) {
    this.now=now; this.token=token; this.pin=pin; this.capacity=capacity;
    this.sessions=new Map(); this.codes=new Map(); this.qrs=new Map();
    this.phones=new Map(); this.limits=new Map();
  }
  fail(message){throw new Error(message)}
  remove(s){
    this.sessions.delete(s.owner);if(this.codes.get(s.code)===s)this.codes.delete(s.code);if(this.qrs.get(s.qr)===s)this.qrs.delete(s.qr);
    if(s.phone)this.phones.delete(s.phone);
    s.queue.length=0;s.results=[];s.approved=false;
  }
  sweep(){
    const t=this.now();
    for(const s of this.sessions.values())if(t>=s.until)this.remove(s);
    for(const [k,v] of this.limits)if(t>=v.until)this.limits.delete(k);
  }
  limit(k,max){
    this.sweep();
    let v=this.limits.get(k);
    if(!v){if(this.limits.size>=4096)this.fail("busy");v={n:0,until:this.now()+60000};this.limits.set(k,v)}
    if(++v.n>max)this.fail("rate_limited");
  }
  create(mode,clientKey){
    if(!["remote","activate","activate_v2"].includes(mode))this.fail("invalid_mode");
    this.limit("create:"+clientKey,6);
    if(this.sessions.size>=this.capacity)this.fail("busy");
    let code;for(let i=0;i<32;i++){const p=this.pin();if(!/^[0-9]{6}$/.test(p))this.fail("bad_rng");if(!this.codes.has(p)){code=p;break}}
    if(!code)this.fail("busy");
    const owner=this.token(),qr=this.token();
    const s={owner,qr,code,mode,clientKey,until:this.now()+300000,phone:null,phoneActor:null,approved:false,queue:[],seq:0,searchSeq:0,dispatchedSearch:0,results:[],resultsUntil:0,episodeParent:null,episodeSeason:null,inspection:null};
    this.sessions.set(owner,s);this.codes.set(code,s);this.qrs.set(qr,s);
    return {ownerToken:owner,qrToken:qr,pairingCode:code,expiresIn:300};
  }
  claim({code,qrToken},clientKey){
    this.limit("claim:"+clientKey,5);
    this.limit("claim-global",120);
    const s=typeof qrToken==="string"?this.qrs.get(qrToken):typeof code==="string"?this.codes.get(code):null;
    if(!s||s.phone)this.fail("pairing_unavailable");
    s.phone=this.token();s.phoneActor=clientKey;this.phones.set(s.phone,s);
    this.codes.delete(s.code);this.qrs.delete(s.qr);
    return {phoneToken:s.phone,status:"awaiting_tv_approval"};
  }
  owner(t){this.sweep();const s=this.sessions.get(t);if(!s)this.fail("invalid_session");return s}
  phone(t){this.sweep();const s=this.phones.get(t);if(!s)this.fail("invalid_session");return s}
  statusOwner(t){const s=this.owner(t);return {mode:s.mode,pending:!!s.phone&&!s.approved,approved:s.approved}}
  statusPhone(t){const s=this.phone(t);return {mode:s.mode,approved:s.approved}}
  approve(t,allow){
    const s=this.owner(t);if(!s.phone||s.approved)this.fail("no_pending_request");
    if(allow!==true){this.remove(s);return {approved:false}}
    s.approved=true;s.until=this.now()+(s.mode==="remote"?1800000:120000);return {approved:true};
  }
  revoke(t){this.remove(this.owner(t));return {revoked:true}}
  send(t,message){
    const s=this.phone(t);if(!s.approved)this.fail("approval_required");
    this.limit("phone:"+t,60);
    if(!message||typeof message!=="object"||Array.isArray(message))this.fail("invalid_command");
    let value;
    if(s.mode==="activate"||s.mode==="activate_v2"){
      if(s.seq!==0)this.fail("activation_already_submitted");
      if(message.type==="activation_code"&&typeof message.value==="string"&&/^(?:[0-9]{8,12}|[A-F0-9]{24}|BC-[A-Za-z0-9_-]{24})$/.test(message.value)){
        value=message.value;
      }else if(s.mode==="activate_v2"&&message.type==="external_draft"){
        if(typeof message.value!=="string"||Buffer.byteLength(message.value)>1800)this.fail("invalid_command");
        let d;try{d=JSON.parse(message.value)}catch{this.fail("invalid_command")}
        const clean=(v,max)=>typeof v==="string"&&v.length>0&&v.length<=max&&!/[\x00-\x1f\x7f]/.test(v);
        const address=(v,hostOnly)=>{
          if(!clean(v,hostOnly?512:1400))return false;
          try{const u=new URL(v);return ["http:","https:"].includes(u.protocol)&&!u.username&&!u.password&&!u.hash&&(!hostOnly||!u.search)&&u.hostname!=="blofyplayer.com"}catch{return false}
        };
        if(!d||Array.isArray(d)||typeof d!=="object")this.fail("invalid_command");
        if(d.kind==="xtream"&&Object.keys(d).length===4&&address(d.host,true)&&clean(d.user,256)&&clean(d.pass,256))
          value=JSON.stringify({kind:"xtream",host:d.host,user:d.user,pass:d.pass});
        else if(d.kind==="m3u"&&Object.keys(d).length===2&&address(d.url,false))
          value=JSON.stringify({kind:"m3u",url:d.url});
        else this.fail("invalid_command");
      }else this.fail("invalid_command");
    }else if(message.type==="search"){
      if(typeof message.value!=="string"||message.value.length>80||/[\x00-\x1f]/.test(message.value))this.fail("invalid_command");
      value=message.value;
    }else if(message.type==="inspect"){
      const row=this.now()<s.resultsUntil&&s.results.find(r=>r.handle===message.value&&r.kind==="series");
      if(!row||s.inspection)this.fail("invalid_command");
      value=message.value;
    }else if(message.type==="episodes"){
      if(typeof message.value!=="string"||!/^([a-f0-9]{64}):([0-9]{1,3}):([0-9]{1,4})$/.test(message.value))this.fail("invalid_command");
      const [handle,season,page]=message.value.split(":");
      const current=this.now()<s.resultsUntil&&s.results.find(r=>r.handle===handle&&r.kind==="series");
      const parent=current?{handle,seasons:current.seasons||[],until:s.resultsUntil}:s.episodeParent;
      const available=parent?.seasons.find(x=>x.number===Number(season));
      if(!parent||parent.handle!==handle||this.now()>=parent.until||!available||Number(page)*12>=available.count)this.fail("invalid_command");
      value=message.value;
      // Keep the originating series capability only while its result is live.
    }else if(message.type==="select"){
      if(typeof message.value!=="string"||this.now()>=s.resultsUntil||!s.results.some(r=>r.handle===message.value))this.fail("invalid_command");
      value=message.value;
    }else if(message.type==="control"){
      if(!["pause","resume","stop","volume_up","volume_down","next_channel","previous_channel","mute","seek_back","seek_forward"].includes(message.value))this.fail("invalid_command");
      value=message.value;
    }else this.fail("invalid_command");
    if(["search","episodes","inspect"].includes(message.type))s.queue=s.queue.filter(m=>!["search","episodes","inspect","select"].includes(m.type));
    if(s.queue.length>=8)this.fail("queue_full");
    const seq=++s.seq;
    if(message.type==="search"){s.inspection=null;s.episodeParent=null;s.episodeSeason=null;s.searchSeq=seq;s.results=[];s.resultsUntil=0;}
    if(message.type==="inspect"){
      s.inspection={handle:value,until:s.resultsUntil};
      s.episodeParent=null;s.episodeSeason=null;s.searchSeq=seq;s.results=[];s.resultsUntil=0;
    }
    if(message.type==="episodes"){
      s.inspection=null;
      const [handle,season]=value.split(":"),current=this.now()<s.resultsUntil&&s.results.find(r=>r.handle===handle&&r.kind==="series");
      if(current)s.episodeParent={handle,seasons:current.seasons||[],until:s.resultsUntil};
      s.episodeSeason=Number(season);
      s.searchSeq=seq;s.results=[];s.resultsUntil=0;
    }
    // Activation draft is one-shot, but must survive a temporarily stalled TV.
    // Retain it only within the existing approved session lifetime; remote commands keep 30s.
    const until=s.mode==="remote"?Math.min(s.until,this.now()+30000):s.until;
    s.queue.push({seq,type:message.type,value,until});return {accepted:true,seq};
  }
  take(t){
    const s=this.owner(t);if(!s.approved)this.fail("approval_required");
    while(s.queue.length){
      const m=s.queue.shift();if(this.now()>=m.until)continue;
      if(["search","episodes","inspect"].includes(m.type)){if(m.seq!==s.searchSeq)continue;s.dispatchedSearch=m.seq;}
      if(m.type==="select"&&(this.now()>=s.resultsUntil||!s.results.some(r=>r.handle===m.value)))continue;
      return {seq:m.seq,type:m.type,value:m.value};
    }
    return null;
  }
  publish(t,seq,rows){
    const s=this.owner(t);if(!s.approved||s.mode!=="remote")this.fail("approval_required");
    if(!Number.isSafeInteger(seq)||seq!==s.searchSeq||seq!==s.dispatchedSearch||!Array.isArray(rows)||rows.length>12)this.fail("invalid_results");
    const handles=new Set(),clean=[];
    for(const row of rows){
      if(!row||typeof row!=="object"||Array.isArray(row)||Object.keys(row).some(k=>!["handle","title","kind","year","poster","imdb","tmdb","overview","seasons","season","episode"].includes(k))||
          typeof row.handle!=="string"||!/^[a-f0-9]{64}$/.test(row.handle)||handles.has(row.handle)||
          typeof row.title!=="string"||!row.title.trim()||row.title.length>120||/[\x00-\x1f]/.test(row.title)||
          !["movie","series","live","episode"].includes(row.kind)||
          (row.kind==="episode"?(!s.episodeParent||this.now()>=s.episodeParent.until||row.season!==s.episodeSeason||!Number.isInteger(row.season)||row.season<0||row.season>999||!Number.isInteger(row.episode)||row.episode<1||row.episode>99999):row.season!=null||row.episode!=null)||
          (row.year!=null&&(!Number.isInteger(row.year)||row.year<1888||row.year>2100))||
          (["imdb","tmdb"].some(k=>row[k]!=null&&(typeof row[k]!=="number"||!Number.isFinite(row[k])||row[k]<=0||row[k]>10)))||
          (row.seasons!=null&&(row.kind!=="series"||!Array.isArray(row.seasons)||row.seasons.length>16||
            row.seasons.some(x=>!x||typeof x!=="object"||Array.isArray(x)||Object.keys(x).some(k=>!["number","count"].includes(k))||
              !Number.isInteger(x.number)||x.number<0||x.number>999||!Number.isInteger(x.count)||x.count<1||x.count>99999)||
            new Set(row.seasons.map(x=>x.number)).size!==row.seasons.length))||
          (row.overview!=null&&(typeof row.overview!=="string"||!row.overview.trim()||row.overview.length>360||/[\x00-\x1f]/.test(row.overview)||row.overview.includes("://")))||
          (row.poster!=null&&(typeof row.poster!=="string"||!/^https:\/\/image\.tmdb\.org\/t\/p\/(?:w92|w154|w185|w342|w500|w780|original)\/[A-Za-z0-9_-]{1,150}\.(?:jpg|jpeg|png|webp)$/.test(row.poster))))this.fail("invalid_results");
      handles.add(row.handle);
      clean.push({handle:row.handle,title:row.title,kind:row.kind,...(row.year==null?{}:{year:row.year}),...(row.poster==null?{}:{poster:row.poster}),...(row.imdb==null?{}:{imdb:row.imdb}),...(row.tmdb==null?{}:{tmdb:row.tmdb}),...(row.overview==null?{}:{overview:row.overview}),...(row.seasons==null?{}:{seasons:row.seasons.map(x=>({number:x.number,count:x.count}))}),...(row.kind==="episode"?{season:row.season,episode:row.episode}:{})});
    }
    if(s.inspection&&(this.now()>=s.inspection.until||clean.length>1||clean.some(row=>row.kind!=="series"||row.handle!==s.inspection.handle)))this.fail("invalid_results");
    if(s.episodeParent&&clean.some(row=>row.kind!=="episode"))this.fail("invalid_results");
    s.results=clean;s.resultsUntil=Math.min(s.inspection?.until??s.episodeParent?.until??Infinity,this.now()+120000);return {published:true,seq};
  }
  results(t){
    const s=this.phone(t);if(!s.approved||s.mode!=="remote")this.fail("approval_required");
    const ready=s.searchSeq>0&&this.now()<s.resultsUntil;
    return {seq:s.searchSeq,ready,items:ready?s.results:[]};
  }
}

export { PairingBroker };
export function createBroker(){return new PairingBroker({now:()=>Number(process.hrtime.bigint()/1000000n),token:()=>randomBytes(32).toString("hex"),pin:()=>String(randomInt(100000,1000000))});}
