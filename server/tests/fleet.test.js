import {test} from 'node:test';
import assert from 'node:assert/strict';
import {randomBytes} from 'node:crypto';
import {details, status, update} from '../lib/presence.js';

const token=()=>randomBytes(18).toString('base64url');
const list=[
  {id:'windows',platform:'windows',name:'书房电脑',tokenEnv:'WINDOWS_TOKEN'},
  {id:'phone-a',platform:'android',name:'主力手机',tokenEnv:'ANDROID_TOKEN'},
  {id:'phone-b',platform:'android',name:'备用手机',tokenEnv:'ECHODOT_SPARE_TOKEN'},
  {id:'travel',platform:'windows',name:'笔记本',tokenEnv:'ECHODOT_TRAVEL_TOKEN'}
];
const env={ECHODOT_DEVICES:JSON.stringify(list),KV_REST_API_URL:'https://example.upstash.io',KV_REST_API_TOKEN:'test-only',
  ...Object.fromEntries(list.map(d=>[d.tokenEnv,token()]))};
const at=1800000000000;
const get = new Request('https://unit.invalid/v1/devices');
function send(i,power,headset,body='',action='heartbeat',config=env){
  const headers={authorization:'Bearer '+env[list[i].tokenEnv],'content-type':'text/plain'};
  if(power!=null) headers['X-EchoDot-Power']=power;
  if(headset!=null) headers['X-EchoDot-Headset']=headset;
  return update(new Request('https://unit.invalid/v1/'+action+'?device=windows',{method:'POST',body,headers}),action,config);
}
function mock(t) {
  const db=new Map(), calls=[];
  let now=at;
  t.mock.method(Date,'now',()=>now);
  t.mock.method(globalThis,'fetch',async(url,opt)=>{
    const args=JSON.parse(opt.body);
    calls.push(args);
    if(args[0]==='MGET')return Response.json({result:args.slice(1).map(k=>db.get(k)??null)});
    assert.equal(args[0],'EVAL');
    assert.equal(args[2],8);
    const [state,,app,,power,,,,reading,time,lease,label]=args.slice(3);
    db.set(state,[at,time,lease?at:0,lease?time+lease:0,time,label?1:0].join(','));
    db.set(app,label||null);
    db.set(power,reading||null);
    return Response.json({result:1});
  });
  return {db,calls,advance:ms=>now+=ms};
}
const read=async(config=env)=> (await details(get,config)).json();

test('four independent devices, one key per installation, aggregate remains private',async t=>{
  const {calls,db}=mock(t);
  assert.equal((await send(1,'0;battery','connected','微信')).status,204);
  assert.equal((await send(2,'69;charging','0')).status,204);
  assert.equal((await send(0,'ac','100')).status,204);
  assert.equal((await send(3,'100;full')).status,204);
  const data=await read(), d=data.devices;
  assert.deepEqual(Object.keys(d),list.map(x=>x.id));
  assert.equal(d['phone-a'].app,'微信');
  assert.equal(d['phone-b'].app,null);
  assert.equal(d['phone-b'].name,'备用手机');
  assert.equal(d['phone-b'].platform,'android');
  assert.deepEqual(d['phone-b'].power,{percent:69,state:'charging'});
  assert.deepEqual(d['phone-a'].power,{percent:0,state:'battery'});
  assert.deepEqual(d['phone-a'].headset,{percent:null});
  assert.deepEqual(d['phone-b'].headset,{percent:0});
  assert.deepEqual(d.windows.power,{percent:null,state:'ac'});
  assert.deepEqual(d.windows.headset,{percent:100});
  assert.deepEqual(d.travel.power,{percent:100,state:'full'});
  assert.equal(d.travel.headset,null);
  assert.equal(d['phone-b'].expiresAt,at+900000);
  assert.equal(d.travel.expiresAt,at+150000);
  assert.equal(d['phone-b'].powerUntil,at+420000);
  for (const {tokenEnv} of list) {
    assert(!JSON.stringify([data,calls]).includes(env[tokenEnv]));
    assert(!JSON.stringify(data).includes(tokenEnv));
  }
  assert.deepEqual(await (await status(get,env)).json(),{online:true});
  assert(!JSON.stringify(calls.at(-1)).match(/power|app|ranges/));
  assert.equal(new Set([...db.keys()].filter(k=>k.endsWith(':state'))).size,4);
});

test('offline, changed opt-ins and expiry remove readings independently from app and history',async t=>{
  const {advance}=mock(t);
  for(const i of [1,2]) assert.equal((await send(i,'42;plugged','36','Firefox')).status,204);
  advance(1000);
  assert.equal((await send(1,null,null,'','offline')).status,204);
  let d=(await read()).devices;
  assert.equal(d['phone-a'].power,null);
  assert.equal(d['phone-a'].headset,null);
  assert.equal(d['phone-b'].power.percent,42);
  advance(106000);
  d=(await read()).devices;
  assert.equal(d['phone-b'].app,null);
  assert.equal(d['phone-b'].headset.percent,36);
  advance(313000);
  d=(await read()).devices;
  assert(d['phone-b'].online);
  assert.equal(d['phone-b'].power,null);
  assert.equal(d['phone-b'].headset,null);
  assert.equal(d['phone-b'].powerUntil,null);
  assert.equal((await send(2,'20;unknown')).status,204);
  d=(await read()).devices;
  assert.equal(d['phone-b'].power.percent,20);
  assert.equal(d['phone-b'].headset,null);
  assert.equal((await send(2)).status,204);
  assert.equal((await read()).devices['phone-b'].power,null);
});

test('strict telemetry input, no addresses, device labels, extra fields or invalid percentages',async t=>{
  const {calls}=mock(t);
  for(const value of ['101;charging','33.5;battery','15','00;full','-1;battery','on;charging','80;charging;name','ac','80;music','','3;full']) {
    assert.equal((await send(1,value)).status,400,value);
  }
  for(const value of ['-1','100.0','101','01','left:50','00:11:22:33:44:55','EarPods','connected, 20','']){
    assert.equal((await send(1,null,value)).status,400,value);
  }
  assert.equal((await send(2,'33;battery',null,'','offline')).status,400);
  assert.equal((await send(2,null,'77','','offline')).status,400);
  assert.equal(calls.length,0);
});

test('an invalid registry fails closed, no token fallback or access to storage',async t=>{
  const {calls}=mock(t);
  for(const config of [
    {ECHODOT_DEVICES:'{'},{ECHODOT_DEVICES:''},{ECHODOT_DEVICES:'[]'},
    {ECHODOT_SPARE_TOKEN:env.ANDROID_TOKEN},{ECHODOT_SPARE_TOKEN:undefined},
    {ECHODOT_DEVICES:JSON.stringify([{...list[0],name:env.WINDOWS_TOKEN}])},
    ...[{id:'windows'},{id:'constructor'},{id:'__proto__'},{id:'a:b'},{name:'<script>'},{platform:'watch'},
      {tokenEnv:'KV_REST_API_TOKEN'},{token:'wrong'},{sharePower:'no'}].map(extra=>({
        ECHODOT_DEVICES:JSON.stringify([list[0],{...list[1],...extra}])
      }))
  ]){
    const bad={...env,...config};
    assert.equal((await send(1,null,null,'','heartbeat',bad)).status,503);
    assert.equal((await details(get,bad)).status,503);
    assert.equal((await status(get,bad)).status,503);
  }
  assert.equal(calls.length,0);
});

test('server privacy switches suppress both new writes and previously shared readings',async t=>{
  const {calls,db}=mock(t);
  const config={...env,ECHODOT_DEVICES:JSON.stringify([{...list[1],sharePower:false,shareHeadset:false}])};
  assert.equal((await send(1,'45;charging','92')).status,204);
  const item=(await read(config)).devices['phone-a'];
  assert.equal(item.headset,null);
  assert.equal(item.power,null);
  assert.equal(item.powerUntil,null);
  assert.equal((await send(0,'ac',null,'','heartbeat',config)).status,401);
  assert.equal((await send(1,'45;charging','92','','heartbeat',config)).status,204);
  assert(!JSON.stringify(calls.at(-1)).includes('45;charging'));
  const key=[...db.keys()].find(k=>k.endsWith(':power'));
  assert.equal(db.get(key),null);
  db.set(key,(at-1)+'|49;battery|99');
  assert.equal((await read()).devices['phone-a'].headset,null);
  db.set(key,at+'|42;charging|public text');
  assert.equal((await read()).devices['phone-a'].power,null);
});
