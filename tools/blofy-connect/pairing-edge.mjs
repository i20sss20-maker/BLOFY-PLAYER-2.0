// Public-edge adapter contract. The trusted TLS reverse proxy must strip all
// incoming X-Blofy-Edge-* headers and inject its own secret and client key.
// TV pairing credentials are fresh per pairing, not subscription credentials
// or proof of a licensed account. The existing TV account gate remains final.
export function makeEdge({origin,edgeSecret,brokerSecret,equal,digest,random,limit,route}){
  if(!/^https:\/\/[a-z0-9.-]+$/.test(origin)||edgeSecret?.length<48||brokerSecret?.length<48||edgeSecret===brokerSecret)throw Error("edge_configuration_required");
  const fail=(status,error)=>({status,body:{ok:false,error}});
  const valid=t=>typeof t==="string"&&/^[a-f0-9]{64}$/.test(t);
  return function edge({method,path,headers,body}){
    if(!equal(headers["x-blofy-edge-secret"],edgeSecret))return fail(403,"edge_required");
    const client=headers["x-blofy-edge-client"];
    if(!client||typeof client!=="string"||client.length>128||!/^[A-Za-z0-9:._-]+$/.test(client))return fail(403,"client_identity_required");
    if(method!=="POST")return fail(405,"method_not_allowed");
    const prefix="/api/connect/v2";
    if(!path.startsWith(prefix+"/"))return fail(404,"not_found");
    const p=path.slice(prefix.length);
    const isTv=p.startsWith("/tv/"),isPhone=p.startsWith("/phone/");
    if(!isTv&&!isPhone)return fail(404,"not_found");
    if(!String(headers["content-type"]||"").startsWith("application/json"))return fail(415,"json_required");
    let actor,setCookie;
    try{
      limit("edge-ip:"+digest(client),360);
      if(p==="/tv/create"||p==="/phone/claim")limit("edge-entry:"+digest(client),15);
      if(isTv){
        const key=headers["x-blofy-pairing-key"];
        if(!valid(key))return fail(401,"pairing_key_required");
        actor=digest("tv:"+key);
      }else{
        if(headers.origin!==origin||headers["x-blofy-connect-client"]!=="1")return fail(403,"origin_required");
        const raw=String(headers.cookie||"").split(";").map(s=>s.trim()).find(s=>s.startsWith("__Secure-blofy_pair="))?.slice("__Secure-blofy_pair=".length)||"";
        const [id,sig]=raw.split(".");
        let phoneId=id;
        if(!valid(id)||!valid(sig)||!equal(sig,digest("cookie:"+id))){
          if(p!=="/phone/claim")return fail(401,"phone_identity_required");
          phoneId=random();
          if(!valid(phoneId))return fail(500,"internal_error");
          setCookie="__Secure-blofy_pair="+phoneId+"."+digest("cookie:"+phoneId)+"; Path=/api/connect/v2/phone/; Secure; HttpOnly; SameSite=Strict; Max-Age=3600";
        }
        actor=digest("phone:"+phoneId);
      }
      const r=route({method:"POST",path:p,body,headers:{"x-blofy-gateway-secret":brokerSecret,"x-blofy-verified-actor":actor,"x-blofy-verified-role":isTv?"tv":"phone"}});
      return {...r,...(setCookie?{setCookie}:{})};
    }catch(e){return fail(e?.message==="rate_limited"?429:503,"unavailable")}
  };
}
