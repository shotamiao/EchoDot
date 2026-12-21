import {test} from 'node:test';
import assert from 'node:assert/strict';
import {randomBytes} from 'node:crypto';
import {details,update,status,stats} from '../lib/presence.js';
import {DAY,snapshot} from '../lib/history.js';
import {aggregate,statsRead} from '../lib/statistics.js';
import {deviceList} from '../lib/devices.js';

const roster=deviceList();
const env={WINDOWS_TOKEN:randomBytes(18).toString('base64url'),ANDROID_TOKEN:randomBytes(18).toString('base64url'),
  ECHODOT_STATS_TOKEN:randomBytes(32).toString('base64url'),KV_REST_API_URL:'https://example.upstash.io',KV_REST_API_TOKEN:'test-only'};
const at=Date.parse('2026-03-02T00:00:00+08:00'), H=3600000;
function req(token,path='/v1/stats',method='GET',extra={}) {
  const headers=token?{authorization:'Bearer '+token,...extra}:extra;
  return new Request('https://unit.invalid'+path,{method,headers});
}
const send=(value,platform='windows',action='heartbeat',config=env,extra={})=>update(
  req(platform==='windows'?env.WINDOWS_TOKEN:env.ANDROID_TOKEN,'/v1/'+action,'POST',{'X-EchoDot-Details':value,...extra}),action,config);
function db(t) {
  const commands=[];
  let now=at;
  t.mock.method(Date,'now',()=>now);
  t.mock.method(globalThis,'fetch',async(_,options)=>{
    const cmd=JSON.parse(options.body);commands.push(cmd);
    return Response.json({result:cmd[0]==='EVAL'?1:cmd.slice(1).map(()=>null)});
  });
  return {commands,advance:delta=>now+=delta};
}
test('only the independent read-only credential can see statistics; no public query, crossover or writes',async t=>{
  const {commands}=db(t);
  assert.equal((await stats(req(env.ECHODOT_STATS_TOKEN),{...env,ECHODOT_STATS_TOKEN:''})).status,404);
  for(const key of [null,'short',env.WINDOWS_TOKEN,env.ANDROID_TOKEN,randomBytes(32).toString('base64url')])
    assert.equal((await stats(req(key),env)).status,401);
  assert.equal((await stats(req(env.ECHODOT_STATS_TOKEN,'/v1/stats?range=7'),env)).status,400);
  assert.equal((await stats(req(env.ECHODOT_STATS_TOKEN,'/v1/stats','POST'),env)).status,405);
  assert.equal((await stats(req(env.ECHODOT_STATS_TOKEN,'/v1/stats','GET',{'Sec-Fetch-Site':'cross-site'}),env)).status,403);
  assert.equal((await update(req(env.ECHODOT_STATS_TOKEN,'/v1/heartbeat','POST'),'heartbeat',env)).status,401);
  assert.equal(commands.length,0);
  const response=await stats(req(env.ECHODOT_STATS_TOKEN),env);
  assert.equal(response.status,200);
  assert.match(response.headers.get('cache-control'),/no-store/);
  assert.equal(response.headers.get('access-control-allow-origin'),null);
  assert.deepEqual(commands,[statsRead(roster)]);
  const body=await response.json();
  assert.equal(body.periods[7].days.length,7);
  assert(body.periods[30].days.every(v=>v===null));
  assert(!JSON.stringify(body).match(/session|interval|token|app|headset|sync|power|archive/i));
  await details(req(env.ECHODOT_STATS_TOKEN),env);await status(req(),env);
  for(const c of commands.slice(1))assert(!c.some(k=>/archive|period/.test(k)));
  assert(!JSON.stringify(commands).includes(env.ECHODOT_STATS_TOKEN));
});

test('Beijing calendar clips at midnight, includes today, merges overlap, and keeps device shares separate',()=>{
  const now=at+2*H;
  const raw=[
    [at-40*DAY,at-H,at+6*H].join(','),[at-7*DAY,at-6*DAY+H].join(',')+';'+[at-2*DAY,at-2*DAY+H].join(',')+';',
    [at-3*H,0,0].join(','),[at-3*H,at+H].join(',')+';'
  ];
  const {periods,today}=aggregate(raw,now,roster);
  assert.equal(today,'2026-03-02');
  const week=periods[7];
  assert.deepEqual(week.days,[H,0,0,0,H,3*H,2*H]);
  assert.equal(week.total,7*H);
  assert.equal(week.longest,5*H);
  assert.equal(week.devices[0].total,5*H);
  assert.equal(week.devices[1].total,4*H);
  assert.deepEqual(week.devices[1].days,[null,null,null,null,null,3*H,H]);
  assert.equal(periods[30].total,31*H);
  assert.equal(periods[30].longest,25*H);
  assert.equal(periods[30].days.length,30);
  assert.equal(periods[30].devices[0].days[0],0);
  assert.equal(aggregate([''+[at,at,at+5000],null,null,null],at,roster).periods[7].days.at(-1),0);
  assert.throws(()=>aggregate([raw[0],'1,2;private;',null,null],now,roster));
});

test('strict, independent realtime fields; no application, addresses or arbitrary text in detail headers',async t=>{
  const {commands}=db(t);
  for(const v of ['','v4;','v4;uptime=1;uptime=2','v4;screen=web','v4;locked=true','v4;idle=-1','v4;left=101','v4;case=00','v4;low=2','v4;sync=123','v4;headset=name','v4;charge=USB','v4;__proto__=1','v4;right=AA:BB','v4;uptime=99999999999','v4;fast=1,low=1'])
    assert.equal((await send(v)).status,400,v);
  assert.equal((await send('v4;idle=0','android')).status,400);
  assert.equal((await send('v4;left=10','android','offline')).status,400);
  assert.equal(commands.length,0);
  const v='v4;uptime=100;idle=0;screen=dim;locked=0;charge=charging;fast=1;low=1;left=0;right=100;case=48;sync=1';
  assert.equal((await send(v)).status,204);
  const stored=commands[0][3+commands[0][2]];
  const raw=[null,[at,at,at,at+150000,at,0,1].join(','),null,null,stored,...Array(5).fill(null)];
  const win=(ms,rs=roster)=>snapshot(raw,at+ms,true,rs).devices.windows;
  assert.deepEqual(win(1).details,{uptime:100,idle:0,screen:'dim',locked:false,charge:'charging',fast:true,low:true,left:0,right:100,case:48});
  assert.equal(win(1).lastSync,at);
  assert.equal(win(1).power,null);
  assert.equal(win(1).headset,null);
  assert.equal(win(150001).details,null);
  assert.equal(win(150001).lastSync,at);
  const deny=['uptime','screen','idle','locked','left','charge','sync'];
  const hidden=deviceList([{...roster[0],hideDetails:deny},roster[1]]);
  const gated=win(10,hidden);
  assert.deepEqual(gated.details,{right:100,case:48,fast:true,low:true});
  assert.equal(gated.lastSync,null);
  const config={...env,ECHODOT_DEVICES:JSON.stringify(hidden)};
  assert.equal((await send(v,'windows','heartbeat',config)).status,204);
  const filtered=commands.at(-1)[3+commands.at(-1)[2]];
  assert(!/uptime|screen|idle|locked|left|charge|sync/.test(filtered));
  assert.equal((await send('v4;sync=1','windows','offline')).status,204);
  assert.equal((await send('v4','windows','heartbeat',env,{'X-EchoDot-Power':'42;charging'})).status,204);
  assert(!commands.at(-1)[3+commands.at(-1)[2]].includes('charging'));
  assert.throws(()=>deviceList([{...roster[0],hideDetails:['wrong']}]));
  assert.throws(()=>deviceList([{...roster[0],trackStats:'yes'}]));
});

test('screen off or lock clears a stale app before storage, even when the field itself is hidden',async t=>{
  const {commands}=db(t);
  const config={...env,ECHODOT_DEVICES:JSON.stringify([{...roster[0],hideDetails:['screen','locked'],shareHeadset:false,trackStats:false}])};
  for(const state of ['screen=off','locked=1','screen=on;locked=0']){
    const headers={authorization:'Bearer '+env.WINDOWS_TOKEN,'content-type':'text/plain',
      'X-EchoDot-Details':'v4;'+state+';left=29;right=15;case=99','X-EchoDot-Headset':'70'};
    const r=await update(new Request('https://unit.invalid/v1/heartbeat',{method:'POST',headers,body:'Editor'}),'heartbeat',config);
    assert.equal(r.status,204);
    const args=commands.at(-1).slice(3+commands.at(-1)[2]);
    assert.equal(args[0],'');
    assert.equal(args[3],state.endsWith('=0')?'Editor':'');
    assert.equal(args.at(-1),0);
  }
  const res=await stats(req(env.ECHODOT_STATS_TOKEN),config);
  assert.equal((await res.json()).periods[30].devices.length,0);
  assert.equal(commands.length,3);
  assert.throws(()=>deviceList([{...roster[0],tokenEnv:'ECHODOT_STATS_TOKEN'}]));
});

test('overlapping, out-of-order, paused and midnight sessions agree with an independent minute grid',()=>{
  let seed=75631;
  const next=n=>{seed=seed*16807%2147483647;return Math.floor(n*seed/2147483647);};
  const minute=60000,origin=at-29*DAY,now=at+13*H,limit=(now-origin)/minute;
  for(let round=0;round<15;round++){
    const raw=[],union=new Uint8Array(limit),grids=[];
    for(let i=0;i<roster.length;i++){
      const bits=new Uint8Array(limit),intervals=[];
      for(let j=0;j<75;j++){
        const a=next(limit+2*1440)-1440,b=a+next(1440)+1;
        intervals.push([origin+minute*a,origin+minute*b].join(','));
        for(let k=Math.max(0,a);k<Math.min(limit,b);k++)union[k]=bits[k]=1;
      }
      raw.push([origin-2*DAY,0,0].join(','),intervals.join(';')+';');
      grids.push(bits);
    }
    const {periods}=aggregate(raw,now,roster);
    for(const n of [7,30]){
      const period=periods[n];
      for(const [i,grid] of [union,...grids].entries()){
        let length=0,best=0;
        const days=new Array(n).fill(0),from=(30-n)*1440;
        for(let k=from;k<limit;k++){
          length=grid[k]?length+minute:0;
          best=Math.max(best,length);
          days[Math.floor((k-from)/1440)]+=grid[k]*minute;
        }
        const row=i===0?period:period.devices[i-1];
        assert.deepEqual(row.days,days);
        assert.equal(row.longest,best);
        assert.equal(row.total,days.reduce((a,b)=>a+b));
      }
    }
  }
});

test('private sync hides a running heartbeat from public last-seen and lease timestamps',()=>{
  const start=at-2*H, now=at+50000;
  function shot(sync,stamp,device=roster[0],screen='on'){
    const d=[device];
    const raw=[null,[start,stamp,start,stamp+150000,stamp,1,sync].join(','),null,'Editor',stamp+'|25;unknown||v4;screen='+screen];
    return snapshot(raw,now,true,d).devices.windows;
  }
  const a=shot(2,at+1313),b=shot(2,at+9832);
  assert.equal(a.lastSync,null);
  assert.equal(a.lastSeen,null);
  assert.equal(a.app,'Editor');
  assert.deepEqual(a,b);
  assert.equal(a.online,true);
  assert(a.expiresAt>=now+30000 && a.appUntil>now && a.powerUntil>now);
  assert.equal(shot(1,at+1313).lastSync,at+1313);
  assert.deepEqual(shot(1,at+1313,{...roster[0],hideDetails:['sync']}),a);
  assert.equal(shot(2,at+1313,roster[0],'off').app,null);
  assert.equal(shot(2,at-99999).online,true);
  assert.equal(shot(2,at-100000).online,false);
});
