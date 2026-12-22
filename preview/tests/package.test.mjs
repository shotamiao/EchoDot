// Optional local round trip. Uses the packaged Vercel entry points and page,
// short-lived in-memory keys, Lua 5.1, and a browser with all network blocked.
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {randomBytes,createHash} from 'node:crypto';
import {mkdtempSync,readFileSync} from 'node:fs';
import {join} from 'node:path';
import {fileURLToPath,pathToFileURL} from 'node:url';
import {launch} from './browser.mjs';

const root=fileURLToPath(new URL('../../',import.meta.url));
const read=path=>readFileSync(path);
const tag='v'+read(join(root,'VERSION')).toString().trim();
const hash=bytes=>createHash('sha256').update(bytes).digest('hex');
const py=(args,opts={})=>execFileSync('python',args,{encoding:'utf8',windowsHide:true,...opts});

test('local archives pass inventory, byte comparison, actual API and glass page round trip',async t=>{
  const folder=mkdtempSync(join(root,'.build','unpack-'));
  const extract=(name,target,count)=>py(['-c',"import sys,zipfile,pathlib\nwith zipfile.ZipFile(sys.argv[1]) as archive:\n    assert len(archive.namelist()) == int(sys.argv[3])\n    assert archive.testzip() is None\n    for path in archive.namelist():\n        assert not pathlib.Path(path).is_absolute() and '..' not in pathlib.Path(path).parts and ':' not in path\n    archive.extractall(sys.argv[2])",
    join(root,'release',name+'.zip'),join(folder,target),String(count)]);
  extract('EchoDot-'+tag,'full',23);
  extract('EchoDot-'+tag+'-server','live',16);
  const from=(part,file)=>read(join(folder,part,file));
  assert(from('full','EchoDot.exe').includes(Buffer.from('EchoDot '+tag,'utf16le')));
  const manifest=py(['-c',"import zipfile,sys\nwith zipfile.ZipFile(sys.argv[1]) as apk:\n    assert apk.testzip() is None\n    print(apk.read('AndroidManifest.xml').hex())",
    join(folder,'full','EchoDot.apk')]);
  assert(Buffer.from(manifest.trim(),'hex').includes(Buffer.from('EchoDot '+tag,'utf16le')));
  for(const name of ['README.md','EchoDot.html','DeviceList.html','server/public/index.html'])
    assert(from('full',name).includes('EchoDot '+tag),name+' must match VERSION');
  assert.equal(JSON.parse(from('live','package.json')).version,tag.slice(1)+'.0');
  const files=from('full','SHA256SUMS.txt').toString().trim().split(/\r?\n/);
  assert.equal(files.length,22);
  const domains=new Set();
  for(const row of files){
    const [digest,file]=row.split('  ');
    const bytes=from('full',file);
    assert.equal(hash(bytes),digest);
    assert.equal(hash(read(join(root,'release',tag,file))),digest);
    if(file.startsWith('server/')) assert(from('live',file.slice(7)).equals(bytes));
    assert.doesNotMatch(file,/\.local|\.p12|\.key|\.env|\.vars|\.pem|node_modules|settings\.json/i);
    if(!file.endsWith('.exe')&&!file.endsWith('.apk')){
      const text=bytes.toString();
      assert.doesNotMatch(text,/-----BEGIN [A-Z ]*PRIVATE KEY-----|github_pat_[A-Za-z_0-9]{25}|ghp_[A-Za-z0-9]{20}|[\\/]Users[\\/]|https?:\/\/[^/\s]+\.(vercel\.app|workers\.dev)|\b(?:WINDOWS_TOKEN|ANDROID_TOKEN)\s*=\s*["']?[A-Za-z0-9_-]{24}/i);
      for(const match of text.matchAll(/https?:\/\/([A-Za-z0-9.-]+)/g))domains.add(match[1]);
    }
  }
  console.log('Verified 22 hashes and both archives. Text URL hosts:',[...domains].join(', '));
  const browser=await launch();
  t.after(()=>browser.close());
  const page=await browser.newPage({viewport:{width:1280,height:935},serviceWorkers:'block'});
  page.setDefaultTimeout(5000);
  const errors=[];
  page.on('pageerror',err=>errors.push(err.message));
  await page.route(/^https?:/,r=>{errors.push('external request');return r.abort();});
  await page.goto(pathToFileURL(join(folder,'full','EchoDot.html')).href);
  assert.equal(await page.locator('article').count(),4);
  await page.goto(pathToFileURL(join(folder,'full','DeviceList.html')).href);
  await page.locator('#add-phone').click();
  await page.locator('#add-pc').click();
  await page.locator('.alias').nth(2).fill('备用手机');
  const config=await page.locator('#json').inputValue();
  const roster=JSON.parse(config);
  assert.equal(roster.length,4);
  const env={ECHODOT_DEVICES:config,ECHODOT_STATS_TOKEN:randomBytes(32).toString('base64url'),KV_REST_API_URL:'https://example.upstash.io',KV_REST_API_TOKEN:'test-only'};
  for(const entry of roster) env[entry.tokenEnv]=randomBytes(18).toString('base64url');
  const previous={};
  for(const [key,value] of Object.entries(env)){
    previous[key]=process.env[key];
    process.env[key]=value;
  }
  t.after(()=>{
    for (const [key,value] of Object.entries(previous)){
      if (value===undefined)delete process.env[key];else process.env[key]=value;
    }
  });
  const commands=[];
  t.mock.method(globalThis,'fetch',async(url,init)=>{
    assert.equal(url.hostname,'example.upstash.io');
    const command=JSON.parse(init.body);
    commands.push(command);
    const output=py([join(root,'server','tests','redis-memory.py')],{input:JSON.stringify(commands)});
    const result=JSON.parse(output).at(-1);
    return Response.json({result});
  });
  const apis={};
  for(const name of ['heartbeat','offline','status','devices','stats','peers']){
    const path=pathToFileURL(join(folder,'live','api',name+'.js')).href;
    apis[name]=(await import(path)).default;
  }
  const origin='https://unit.invalid';
  const request=(name,init)=>apis[name].fetch(new Request(origin+'/v1/'+name,init));
  async function post(index,app=null,power=null,headset=null,fields=null) {
    const headers={authorization:'Bearer '+env[roster[index].tokenEnv],'content-type':'text/plain'};
    if(power)headers['X-EchoDot-Power']=power;
    if(headset)headers['X-EchoDot-Headset']=headset;
    if(fields)headers['X-EchoDot-Details']=fields;
    const res=await request(app===null?'offline':'heartbeat',{headers,method:'POST',body:app||''});
    assert.equal(res.status,204);
  }
  await post(0,'Editor','ac');
  await post(1,'音乐','84;unknown','32','v4;uptime=8600;screen=on;locked=0;sync=1;left=0;right=51;case=33;charge=charging;fast=1');
  await post(2,'微信','0;battery','connected');
  await post(3,'','55;plugged');
  assert.deepEqual(await (await request('status')).json(),{online:true});
  assert.equal((await request('stats',{headers:{authorization:'Bearer '+env[roster[1].tokenEnv]}})).status,401);
  let reads=0;
  await page.route(origin+'/**',async r=>{
    const path=new URL(r.request().url()).pathname;
    if(path==='/')return r.fulfill({contentType:'text/html; charset=utf-8',body:from('live','public/index.html')});
    if(path==='/v1/stats'){
      reads++;
      assert.equal(r.request().url(),origin+'/v1/stats');
      const res=await request('stats',{headers:{authorization:r.request().headers().authorization}});
      assert.equal(res.status,200);
      const payload=await res.text();
      assert.doesNotMatch(payload,/sessions|app|Editor|音乐|微信|charge|headset|lastSync|details|power/i);
      assert(!payload.includes(env.ECHODOT_STATS_TOKEN));
      return r.fulfill({contentType:'application/json',body:payload});
    }
    assert(!r.request().headers().authorization);
    if(path!=='/v1/devices')return r.abort();
    const payload=await (await request('devices')).text();
    assert.doesNotMatch(payload,/periods|archive|longest/);
    assert(!payload.includes(env.ECHODOT_STATS_TOKEN));
    assert(!roster.some(entry=>payload.includes(entry.tokenEnv)||payload.includes(env[entry.tokenEnv])));
    return r.fulfill({contentType:'application/json',body:payload});
  });
  await page.goto(origin);
  const spare=page.locator('#device-'+roster[2].id);
  await spare.waitFor();
  assert.match(await page.locator('#overview').innerText(),/4 台设备在线/);
  assert.match(await spare.innerText(),/微信.*0%.*耳机已连接/s);
  assert.match(await page.locator('#device-android').innerText(),/音乐.*84%.*32%/s);
  const card=page.locator('#device-android');
  await card.locator('.telemetry summary').click();
  const text=await card.innerText();
  for(const field of ['开机','亮屏','未锁屏','最后同步','左耳','0%','右耳','51%','充电盒','33%','快充'])
    assert(text.includes(field),field);
  assert.equal(reads,0);
  assert(await page.locator('#statistics').isHidden());
  await page.goto(origin+'/#owner');
  await page.locator('#stats-toggle').click();
  assert.equal(reads,0);
  await page.locator('#stats-key').fill(env.ECHODOT_STATS_TOKEN);
  await page.locator('#stats-load').click();
  await page.locator('.daily-bar').first().waitFor();
  assert.equal(reads,1);
  assert.equal(await page.locator('.daily-bar').count(),7);
  assert.equal(await page.locator('.heat-day').count(),30);
  assert.equal(await page.locator('.share-device').count(),4);
  assert.equal(await page.locator('.daily-bar').first().getAttribute('title').then(s=>s.includes('暂无记录')),true);
  await page.locator('[data-days="30"]').click();
  assert.equal(await page.locator('.daily-bar').count(),30);
  await page.locator('#stats-lock').click();
  assert.equal(await page.locator('.heat-day').count(),0);
  await page.goto(origin+'/#public');
  assert(await page.locator('#statistics').isHidden());
  await post(2);
  await post(1,'','85;charging');
  await page.locator('#reload').click();
  await spare.locator('.state:not(.live)').waitFor();
  assert.match(await page.locator('#overview').innerText(),/3 台设备在线/);
  assert.doesNotMatch(await spare.innerText(),/微信|0%|耳机/);
  assert.match(await page.locator('#device-android').innerText(),/85%/);
  assert.doesNotMatch(await page.locator('#device-android').innerText(),/音乐|耳机/);
  assert.equal(await card.locator('.telemetry').count(),0);
  assert.doesNotMatch(await card.innerText(),/快充|最后同步|左耳/);
  assert.equal(reads,1);
  assert.equal(await page.locator('.lane').count(),4);
  for(const i of [0,1,3])await post(i);
  assert.deepEqual(await (await request('status')).json(),{online:false});
  await page.locator('#reload').click();
  await page.locator('#overview').filter({hasText:'全部设备离线'}).waitFor();
  assert.equal(await page.locator('.power-row').count(),0);
  assert.deepEqual(errors,[]);
});
