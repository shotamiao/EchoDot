import {randomBytes,createHash,pbkdf2,timingSafeEqual} from 'node:crypto';
import {promisify} from 'node:util';
import {registry} from '../lib/devices.js';
import {redis} from '../lib/presence.js';
import {editor,prepare,siteKey} from '../lib/site.js';

const derive=promisify(pbkdf2);
const ttl=1200, cookie='__Host-ed-admin';
const digest=s=>createHash('sha256').update(s).digest('hex');
const headers={'Cache-Control':'private, no-store','Cross-Origin-Resource-Policy':'same-origin',
  'X-Content-Type-Options':'nosniff'};
const reply=(status,data=null,token)=>Response.json(data,{status,headers:{...headers,
  ...(token===undefined?{}:{'Set-Cookie':cookie+'='+token+'; Path=/; HttpOnly; Secure; SameSite=Strict; Max-Age='+(token?ttl:0)})}});
export async function makeHash(password,salt=randomBytes(16).toString('hex')){
  const key=await derive(password,Buffer.from(salt,'hex'),600000,32,'sha256');
  return 'v1:'+salt+':'+key.toString('hex');
}
async function body(request){
  if(Number(request.headers.get('content-length'))>65536)throw Error();
  const reader=request.body.getReader(),chunks=[];
  let n=0;
  for(;;){
    const {value,done}=await reader.read();
    if(done)break;
    n+=value.length;
    if(n>65536){await reader.cancel();throw Error();}
    chunks.push(value);
  }
  const data=JSON.parse(Buffer.concat(chunks).toString('utf8'));
  if(!data || Array.isArray(data)||typeof data!=='object')throw Error();
  return data;
}
// Bound both per-client and site-wide work before starting the password KDF.
const limit="local n=redis.call('INCR',KEYS[1]); if n==1 then redis.call('EXPIRE',KEYS[1],600) end; return n";
const save="if not redis.call('GET',KEYS[1]) then return -1 end; "+
  "if (redis.call('GET',KEYS[2]) or '')~=ARGV[1] then return 0 end; "+
  "redis.call('SET',KEYS[2],ARGV[2]); return 1";
export async function admin(request,env=process.env){
  const url=new URL(request.url),h=request.headers;
  if(request.method!=='POST')return reply(405);
  if(url.protocol!=='https:'||url.search ||h.get('origin')!==url.origin||
     h.get('x-echodot-admin')!=='1'||(h.has('sec-fetch-site')&&h.get('sec-fetch-site')!=='same-origin')||
     h.get('content-type')?.split(';')[0].trim().toLowerCase()!=='application/json')return reply(403);
  const hash=env.ECHODOT_ADMIN_HASH;
  if(!/^v1:[0-9a-f]{32}:[0-9a-f]{64}$/.test(hash))return reply(404);
  let input;
  try{input=await body(request);}catch{return reply(400);}
  const {action,password,settings,revision}=input;
  const key=id=>'echodot:v9:session:'+digest(url.origin+'|'+hash+'|'+id);
  const db=(...args)=>redis(args,env);
  const token=h.get('cookie')?.split(/;\s*/).find(v=>v.startsWith(cookie+'='))?.slice(cookie.length+1);
  const sid=/^[A-Za-z0-9_-]{43}$/.test(token)?key(token):null;
  try{
    if(action==='logout'){
      if(sid)await db('DEL',sid);
      return reply(200,null,'');
    }
    if(action==='login'){
      if(typeof password!=='string'||password.length>256||!password.length)return reply(400);
      const ip=h.get('x-vercel-forwarded-for')?.split(',')[0].trim()||'local';
      for(const [bucket,cap] of [[digest(ip),5],['all',50]]){
        const n=await db('EVAL',limit,1,'echodot:v9:attempt:'+bucket);
        if(!Number.isInteger(n)||n<1)throw Error();
        if(n>cap)return reply(429);
      }
      const candidate=await makeHash(password,hash.split(':')[1]);
      if(!timingSafeEqual(Buffer.from(candidate),Buffer.from(hash)))return reply(401);
      const view=editor(await db('GET',siteKey),registry(env));
      const id=randomBytes(32).toString('base64url'),expires=Date.now()+ttl*1000;
      if(sid)await db('DEL',sid);
      if(await db('SET',key(id),String(expires),'EX',ttl)!=='OK')throw Error();
      return reply(200,{...view,remaining:ttl},id);
    }
    if(!['read','save'].includes(action))return reply(400);
    if(!sid)return reply(401);
    const [expiry,raw]=await db('MGET',sid,siteKey);
    const remaining=Math.floor((Number(expiry)-Date.now())/1000);
    if(!Number.isSafeInteger(remaining)||remaining<=0)return reply(401,null,'');
    const roster=registry(env),view=editor(raw,roster);
    if(action==='read')return reply(200,{...view,remaining});
    if(revision!==view.revision)return reply(409);
    try{prepare(settings,roster,env);}catch{return reply(400);}
    const next=JSON.stringify({settings,revision:revision+1});
    const result=await db('EVAL',save,2,sid,siteKey,raw??'',next);
    if(result===-1)return reply(401,null,'');
    if(result===0)return reply(409);
    if(result!==1)throw Error();
    return reply(200,{...editor(next,roster),remaining});
  }catch{return reply(503);}
}
export default {fetch:request=>admin(request)};
