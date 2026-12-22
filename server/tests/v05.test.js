import {test} from 'node:test';
import assert from 'node:assert/strict';
import {randomBytes} from 'node:crypto';
import {peers,update,stats} from '../lib/presence.js';
import {registry} from '../lib/devices.js';
import {snapshot,readCommand} from '../lib/history.js';
const token=n=>randomBytes(n).toString('base64url');
const env={WINDOWS_TOKEN:token(18),ANDROID_TOKEN:token(18),ECHODOT_STATS_TOKEN:token(32),ECHODOT_PEER_TOKEN:token(32),
  KV_REST_API_URL:'https://example.upstash.io',KV_REST_API_TOKEN:'test-only'};
const at=1800000000000;
function req(key,options={},suffix=''){
  return new Request('https://unit.invalid/v1/peers'+suffix,{...options,headers:{Authorization:'Bearer '+key,...options.headers}});
}
function mock(t,data=[]){
  t.mock.method(Date,'now',()=>at);
  const cmds=[];
  t.mock.method(globalThis,'fetch',async(_,o)=>{
    let c=JSON.parse(o.body);cmds.push(c);return Response.json({result:c[0]==='EVAL'?1:data});
  });return cmds;
}
test('peer token is read-only, separate from stats, device and database credentials',async t=>{
  const commands=mock(t);
  for(const k of [env.WINDOWS_TOKEN,env.ECHODOT_STATS_TOKEN,'bad'])assert.equal((await peers(req(k),env)).status,401);
  const k=env.ECHODOT_PEER_TOKEN;
  assert.equal((await peers(req(k,{method:'POST'}),env)).status,405);
  assert.equal((await peers(req(k,{},'?token=x'),env)).status,400);
  assert.equal((await peers(req(k,{headers:{origin:'https://viewer.invalid'}}),env)).status,403);
  assert.equal((await peers(req(k),{...env,ECHODOT_PEER_TOKEN:undefined})).status,404);
  assert.equal((await peers(req(k),{...env,ECHODOT_STATS_TOKEN:k})).status,404);
  assert.equal((await stats(req(k),env)).status,401);
  assert.equal((await stats(req(k),{...env,ECHODOT_STATS_TOKEN:k})).status,404);
  assert.equal((await update(req(k,{method:'POST'}),'heartbeat',env)).status,401);
  assert.equal(commands.length,0);
});
test('peer power stays out of public records, away clears names, private snapshots expire',async t=>{
  const data=[at+'|86,1,0,84,90,70,1',null],cmds=mock(t,data);
  const post=(headers,config=env)=>update(req(env.WINDOWS_TOKEN,{method:'POST',headers,body:'Chrome'}),'heartbeat',config);
  for(const value of ['Chrome','101,1,0,0,0,0,0','1,1,0,0,0,0,0,0','0,0,0,0,0,0,2'])
    assert.equal((await post({'X-EchoDot-Peer':value})).status,400);
  assert.equal((await post({'X-EchoDot-Away':'2'})).status,400);
  assert.equal(cmds.length,0);
  assert.equal((await post({'X-EchoDot-Peer':'86,1,0,84,90,70,1','X-EchoDot-Away':'1'})).status,204);
  const args=cmds[0].slice(3+cmds[0][2]);assert.equal(args[3],'');assert.equal(args[0],at+'|||v4;away=1');
  assert(!readCommand(true).join(' ').includes('peer'));
  const state=[at,at,at,at+150000,at,1,2].join(',');
  const roster=registry(env);
  const d=snapshot([null,state,null,'Chrome',args[0]],at+1000,true,[roster[0]]).devices.windows;
  assert(d.online && d.details.away);assert(!d.app && !d.power && !d.headset);
  const get=()=>peers(req(env.ECHODOT_PEER_TOKEN),env);
  const r=await get();assert.equal(r.status,200);assert.equal(r.headers.get('cache-control'),'no-store');
  const body=await r.text();assert.match(body,/86%/);assert.match(body,/左 84%/);assert.match(body,/暂离/);
  assert(!body.includes('Chrome') && !body.includes(env.WINDOWS_TOKEN));
  assert(cmds.at(-1).slice(1).every(k=>k.includes('peer')));
  data[0]=(at-151000)+'|86,1,0,84,90,70,1';assert(!(await (await get()).text()).includes('86%'));
  data[0]=at+'|private label';assert(!(await (await get()).text()).includes('private label'));
  const limited={...env,ECHODOT_DEVICES:JSON.stringify([{id:'windows',platform:'windows',name:'电脑',tokenEnv:'WINDOWS_TOKEN',hideDetails:['app','away','peer']}])};
  await post({'X-EchoDot-Peer':'86,1,0,84,90,70,1','X-EchoDot-Away':'1'},limited);
  const values=cmds.at(-1).slice(3+cmds.at(-1)[2]);
  assert(!values.join('').match(/Chrome|86,1|away/));
});

test('v0.6 private battery readings ride authenticated heartbeats, excluding self and stale reports',async t=>{
  const rows=[at+'|0,0,55,20,30,70,0'];
  const cmds=mock(t,rows);
  const reqFor=k=>req(env.WINDOWS_TOKEN,{method:'POST',headers:{'X-EchoDot-Alerts':k}});
  const key=env.ECHODOT_PEER_TOKEN;
  assert.equal((await update(reqFor('bad'),'heartbeat',env)).headers.get('x-echodot-batteries'),null);
  assert.equal((await update(reqFor(key),'offline',env)).headers.get('x-echodot-batteries'),null);
  assert.equal(cmds.length,2);
  const response=await update(reqFor(key),'heartbeat',env);
  assert.equal(response.status,204);
  assert.equal(response.headers.get('x-echodot-batteries'),'ED6;android,0,0,'+Buffer.from('Android 手机').toString('hex'));
  assert.deepEqual(cmds.at(-1),['MGET','echodot:v5:peer:android']);
  assert(!JSON.stringify(cmds).includes(key));
  assert.equal(response.headers.get('cache-control'),'no-store');
  for(const value of [(at-420000)+'|0,0,55,20,30,70,0',at+'|-,1,50,50,50,50,1',null]){
    rows[0]=value;
    assert.equal((await update(reqFor(key),'heartbeat',env)).headers.get('x-echodot-batteries'),'ED6');
  }
  assert.equal((await update(reqFor(key),'heartbeat',{...env,ECHODOT_PEER_TOKEN:undefined})).headers.get('x-echodot-batteries'),null);
});
