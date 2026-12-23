import {createHash,createHmac,createPublicKey,randomBytes,timingSafeEqual,verify} from 'node:crypto';
import {access,log,redis} from './storage.mjs';
import {script} from './history.mjs';
export const cfgKey='{life8}:config9', roster='{life8}:devices9', serial='{life8}:counter9';
const keys=[access,log,cfgKey,roster,serial];
const sha=x=>createHash('sha256').update(x).digest('hex');
const token=()=>randomBytes(32).toString('hex');
const denied=[403,'denied'],bad=[400,'invalid'];
const day=86400000, lifetime=180*day;
const spki='3059301306072a8648ce3d020106082a8648ce3d03010703420004';
function publicKey(pub){
  if(!/^[0-9a-f]{128}$/.test(pub))throw Error();
  return createPublicKey({format:'der',type:'spki',key:Buffer.from(spki+pub,'hex')});
}
export function checkLogin(cfg,challenge,id,proof){
  const k=id==='web'||id==='remember'?cfg.web:cfg.auth;
  const expected=createHmac('sha256',Buffer.from(k,'hex')).update(challenge+' '+id).digest();
  return /^[0-9a-f]{64}$/.test(proof)&&timingSafeEqual(expected,Buffer.from(proof,'hex'));
}
export function verifyRequest(pub,meta,sig,body,now){
  if(!/^\d{10} [0-9a-f]{32}$/.test(meta)||Math.abs(Number(meta.slice(0,10))*1000-now)>300000||
     !/^(?:[a-f0-9]{2}){64,72}$/.test(sig))return false;
  try{
    return verify('sha256',Buffer.from('ED9 '+meta+'\n'+body),
      {key:publicKey(pub),dsaEncoding:sig.length===128?'ieee-p1363':'der'},Buffer.from(sig,'hex'));
  }catch{return false;}
}
export function devices(rows,now){
  const out=['ED9'];
  for(const row of rows){
    const [type,n,ts,power,charging]=row.split(' ');
    const age=Math.max(0,Math.floor((now-Number(ts))/1000));
    const online=ts!=='0'&&age<(type==='phone'||type==='tablet'?420:150);
    out.push([type,n,online?'online':'offline',online?power:'-',online?charging:'-',ts==='0'?'-':age].join(' '));
  }
  return out.join('\n');
}
export const register=String.raw`
if redis.call('GET',KEYS[3])~=ARGV[1] then return 0 end
local all=redis.call('HGETALL',KEYS[4])
for i=1,#all,2 do
 if tonumber(cjson.decode(all[i+1]).seen)<=tonumber(ARGV[2]) then redis.call('HDEL',KEYS[4],all[i]) end
end
if redis.call('HLEN',KEYS[4])>=32 then return 0 end
local n=redis.call('INCR',KEYS[5])
local row={pub=ARGV[3],kind=ARGV[4],n=n,seen=ARGV[5],scope=ARGV[7],ts='0',power='-',charge='-'}
redis.call('HSET',KEYS[4],ARGV[6],cjson.encode(row))
return n
`;
export const gate=String.raw`
local id=ARGV[1]
local raw=redis.call('HGET',KEYS[4],id)
if not raw then return 'DENIED' end
local row=cjson.decode(raw)
if row.pub~=ARGV[2] or tonumber(row.seen)<=tonumber(ARGV[3])-15552000000 then return 'DENIED' end
if not redis.call('SET',KEYS[6],'1','NX','EX',620) then return 'DENIED' end
local action=ARGV[4]
if action=='logout' then redis.call('HDEL',KEYS[4],id) return 'OK' end
row.seen=ARGV[3]
if action=='ping' then row.ts=row.seen row.power=ARGV[5] row.charge=ARGV[6] end
redis.call('HSET',KEYS[4],id,cjson.encode(row))
if action=='list' then return redis.call('HVALS',KEYS[4]) end
if action=='ping' then return 'OK' end
if action~='sync' or row.scope~='life' then return 'DENIED' end
local ARGV={unpack(ARGV,5)}
`+script.slice(script.indexOf('local n='));
function render(raw,now){
  return devices(raw.map(r=>JSON.parse(r)).filter(r=>r.seen>now-lifetime).sort((a,b)=>a.n-b.n)
    .map(r=>[r.kind,r.n,r.ts,r.power,r.charge].join(' ')),now);
}
export async function handle(headers,body,run=redis,now=Date.now()){
  if(typeof body!=='string'||!/^text\/plain(?:;|$)/i.test(headers['content-type']||'')||body.length>1060000)return bad;
  if(body==='hello'||body.startsWith('login ')||body==='web'||body==='exit'){
    const stored=await run(['GET',cfgKey]);if(!stored)return denied;
    const cfg=JSON.parse(stored);
    if(headers.origin&&headers.origin!==cfg.host)return denied;
    if(headers['sec-fetch-site']&&!['same-origin','none'].includes(headers['sec-fetch-site']))return denied;
    if(body==='web'||body==='exit'){
      const cookie=/(?:^|; *)__Host-ed9=([a-f0-9]{64})(?:;|$)/.exec(headers.cookie||'')?.[1];
      if(!cookie)return denied;
      const k='{life8}:web:'+sha(cookie);
      if(body==='exit'){await run(['DEL',k]);return [200,'OK','',0];}
      if(await run(['GET',k])!==cfg.salt)return denied;
      return [200,render(await run(['HVALS',roster]),now)];
    }
    if(body==='hello'){
      const ip=sha(headers['x-real-ip']||'local');
      const allowed=await run(['EVAL',"local n=redis.call('INCR',KEYS[1]) if n==1 then redis.call('EXPIRE',KEYS[1],300) end return n",1,'{life8}:rate:'+ip]);
      if(allowed>15)return [429,'wait'];
      const random=token();
      await run(['SET','{life8}:challenge:'+random,cfg.salt,'EX',120]);
      return [200,cfg.salt+' '+random];
    }
    const match=/^login ([0-9a-f]{64}) (web|remember|(?:phone|tablet|windows|desktop|laptop) [a-f0-9]{128}(?: view)?) ([0-9a-f]{64})$/.exec(body);
    if(!match)return bad;
    const [,challenge,id,proof]=match;
    if(await run(['GETDEL','{life8}:challenge:'+challenge])!==cfg.salt||!checkLogin(cfg,challenge,id,proof))return denied;
    if(id==='web'||id==='remember'){
      const session=token(),ttl=id==='remember'?2592000:43200;
      await run(['SET','{life8}:web:'+sha(session),cfg.salt,'EX',ttl]);
      return [200,'OK',session,id==='remember'?ttl:null];
    }
    const [type,pub,scope='life']=id.split(' ');
    try{publicKey(pub);}catch{return bad;}
    const device=sha(Buffer.from(pub,'hex'));
    const num=await run(['EVAL',register,5,...keys,stored,''+(now-lifetime),pub,type,''+now,device,scope]);
    return num?[200,device+' '+(scope==='view'?'-':cfg.box)+' '+cfg.vault]:[409,'check devices'];
  }
  const req=/^ED9 ([a-f0-9]{64}) (\d{10} [a-f0-9]{32}) ([a-f0-9]{128,144})$/.exec(headers.authorization||'');
  if(!req)return denied;
  const [,id,meta,sig]=req;
  const row=JSON.parse(await run(['HGET',roster,id])||'null');
  if(!row||!verifyRequest(row.pub,meta,sig,body,now))return denied;
  let args;
  if(body==='list'||body==='logout')args=[body];
  else if(/^ping (?:-|100|[1-9]?\d) [01-]$/.test(body))args=body.split(' ');
  else if(body.startsWith('sync\n')){
    const [cursor,...rows]=body.slice(5).split('\n');
    if(!/^(0|[1-9]\d{0,8})$/.test(cursor)||rows.length>8||
      rows.some(r=>r.length<97||r.length>131200||r.length%2===0||!/^[a-f0-9]{32} [a-f0-9]+$/.test(r))||
      new Set(rows.map(r=>r.slice(0,32))).size!==rows.length)return bad;
    args=['sync','-','-',cursor,...rows];
  }else return bad;
  const result=await run(['EVAL',gate,6,...keys,'{life8}:nonce:'+id+':'+meta.slice(11),id,row.pub,''+now,...args]);
  if(result==='DENIED')return denied;
  if(result==='RESET')return [409,'check storage'];
  return [200,body==='list'?render(result,now):result];
}
