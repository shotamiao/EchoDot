import {spawn} from 'node:child_process';
import {createInterface} from 'node:readline';
import assert from 'node:assert/strict';
import {randomBytes,createHmac,generateKeyPairSync,sign} from 'node:crypto';
import {handle,cfgKey} from '../life-sync/space.mjs';
import {access,log} from '../life-sync/storage.mjs';
import {roster} from '../life-sync/space.mjs';
import {makeConfig,configure} from '../life-sync/setup.mjs';
const children=[];
function proc(name,args){
  const p=spawn(name,args,{windowsHide:true,stdio:['pipe','pipe','inherit']});
  children.push(p);
  const lines=createInterface({input:p.stdout})[Symbol.asyncIterator]();
  return {read:async()=>{const r=await lines.next();if(r.done)throw Error('closed: '+name+' '+p.exitCode);return r.value;},
    send:line=>p.stdin.write(line+'\n')};
}
try{
  const store=proc('python',['-B','tests/space-redis.py']);
  const run=async args=>{store.send(JSON.stringify(args));return JSON.parse(await store.read());};
  const cfg=makeConfig('https://unit.invalid','Test!private9.Zebra_37+only',randomBytes(32).toString('hex'));
  const setup=(mode,v=cfg.vault)=>run(['EVAL',configure,4,access,log,cfgKey,roster,mode,v,JSON.stringify(cfg)]);
  assert.equal(await setup('init'),1);
  assert.equal(await setup('init'),0);
  assert.equal(await setup('password','wrong'),0);
  const request=(body,authorization,headers={},ms)=>handle({'content-type':'text/plain',authorization,...headers},body,run,ms);
  const win=proc('.build/space-client.exe',[]),android=proc('java',['-cp','.build/wire-java','me.echodot.presence.SpaceClient']);
  async function login(p){
    assert.equal(await p.read(),'hello');
    p.send((await request('hello'))[1]);
    const msg=await p.read(),r=await request(msg);
    assert.equal(r[0],200);p.send(r[1]);
    assert.equal((await request(msg))[0],403);
  }
  await login(win);await login(android);
  const proof=await win.read(),cipher=await win.read();
  const body='sync\n0\n'+'1'.repeat(32)+' '+cipher;
  assert.deepEqual(await request(body,proof),[200,'A 1']);
  assert.equal((await request(body,proof))[0],403);
  assert.equal((await request('ping 70 1',await win.read()))[0],200);
  const result=await request('sync\n0',await android.read());
  assert.equal(result[0],200);assert.match(result[1],/^P 1\n/);
  android.send(result[1].split(' ').at(-1));
  const rows=await request('list',await android.read());
  assert.match(rows[1],/desktop 1 online 70 1/);assert.match(rows[1],/phone 2 offline/);
  assert.equal((await request('logout',await android.read()))[0],200);
  assert.equal((await request('list',await android.read()))[0],403);
  const random=(await request('hello'))[1].split(' ')[1];
  const web=await request('login '+random+' web '+createHmac('sha256',Buffer.from(cfg.web,'hex')).update(random+' web').digest('hex'));
  const headers={cookie:'__Host-ed9='+web[2],origin:cfg.host};
  assert.equal(web[0],200);
  assert.match((await request('web',null,headers))[1],/desktop 1 online/);
  assert.equal((await request('web',null,{...headers,origin:'https://wrong.invalid'}))[0],403);
  assert.equal((await request('sync\n0',null,headers))[0],403);
  await request('exit',null,headers);assert.equal((await request('web',null,headers))[0],403);
  const pair=generateKeyPairSync('ec',{namedCurve:'prime256v1'});
  const pub=pair.publicKey.export({type:'spki',format:'der'}).subarray(-64).toString('hex');
  const token=async()=> (await request('hello'))[1].split(' ')[1];
  const wrong=await token();
  assert.equal((await request('login '+wrong+' phone '+pub+' '+randomBytes(32).toString('hex')))[0],403);
  const challenge=await token(),msg=challenge+' phone '+pub+' view';
  const proof9=createHmac('sha256',Buffer.from(cfg.auth,'hex')).update(msg).digest('hex');
  const now=Date.now();
  const session=await request('login '+msg+' '+proof9,undefined,{},now);
  assert.equal(session[0],200);assert.equal(session[1].split(' ')[1],'-');
  const send=async(body,days)=>{
    const t=now+days*86400000,meta=Math.floor(t/1000)+' '+randomBytes(16).toString('hex');
    const sig=sign('sha256',Buffer.from('ED9 '+meta+'\n'+body),{key:pair.privateKey,dsaEncoding:'ieee-p1363'}).toString('hex');
    return (await request(body,'ED9 '+session[1].split(' ')[0]+' '+meta+' '+sig,{},t))[0];
  };
  assert.equal(await send('sync\n0',0),403);
  assert.equal(await send('list',179),200);
  assert.equal(await send('list',358),200);
  assert.equal(await send('list',538),403);
  assert.equal(await setup('password'),1);assert.equal(await run(['HLEN',roster]),0);
  assert.equal(await run(['LLEN',log]),1);
  console.log('View-only isolation, rejected password, 179-day renewal and 180-day expiry OK');
  console.log('Windows + Android password authentication, device signatures, Lua sync/decrypt, replay, logout and web isolation OK');
}finally{for(const p of children)p.kill();}
