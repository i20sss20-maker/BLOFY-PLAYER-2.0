import { createServer } from "node:http";
import { timingSafeEqual } from "node:crypto";
import { createBroker } from "./pairing-broker.mjs";
import { makeRouter } from "./pairing-router.mjs";

// Internal service only. Do not change the bind address or expose a public
// port. Gateway integration must authenticate TV installs, issue stable
// rate-limit identities, strip untrusted headers, and enforce HTTPS.
const secret=process.env.BLOFY_CONNECT_GATEWAY_SECRET;
const equal=(a,b)=>{
  if(typeof a!=="string"||typeof b!=="string"||a.length!==b.length)return false;
  const x=Buffer.from(a),y=Buffer.from(b);
  return x.length===y.length&&timingSafeEqual(x,y);
};
const broker=createBroker();
const route=makeRouter(broker,secret,equal);
const server=createServer(async(req,res)=>{
  const reply=(status,body)=>{
    if(res.destroyed)return;
    res.writeHead(status,{"Content-Type":"application/json; charset=utf-8","Cache-Control":"no-store","X-Content-Type-Options":"nosniff","Referrer-Policy":"no-referrer","Content-Security-Policy":"default-src 'none'","Connection":"close"});
    res.end(JSON.stringify(body));
  };
  if(!equal(req.headers["x-blofy-gateway-secret"],secret)){
    reply(403,{ok:false,error:"gateway_required"});return;
  }
  if(req.method!=="POST"||!String(req.headers["content-type"]||"").startsWith("application/json")){
    reply(400,{ok:false,error:"json_post_required"});return;
  }
  if(req.url.includes("?")||req.url.length>100){reply(400,{ok:false,error:"invalid_path"});return}
  try{
    const chunks=[];let size=0;
    for await(const chunk of req){
      size+=chunk.length;
      if(size>(req.url==='/tv/results'?16384:4096)){reply(413,{ok:false,error:"payload_too_large"});return}
      chunks.push(chunk);
    }
    const body=JSON.parse(Buffer.concat(chunks).toString("utf8"));
    const r=route({method:req.method,path:req.url,headers:req.headers,body});
    reply(r.status,r.body);
  }catch{reply(400,{ok:false,error:"invalid_request"})}
});
server.maxConnections=64;server.requestTimeout=5000;server.headersTimeout=3000;server.keepAliveTimeout=1000;
const port=Number(process.env.BLOFY_CONNECT_INTERNAL_PORT||18592);
if(!Number.isInteger(port)||port<1024||port>65535)throw Error("invalid_port");
server.listen(port,"127.0.0.1");
const sweep=setInterval(()=>broker.sweep(),5000);sweep.unref();
for(const signal of ["SIGINT","SIGTERM"])process.on(signal,()=>{clearInterval(sweep);server.close(()=>process.exit(0));});
