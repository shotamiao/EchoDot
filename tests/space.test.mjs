import test from 'node:test';
import assert from 'node:assert/strict';
import {generateKeyPairSync,sign,randomBytes,createHmac} from 'node:crypto';
import {makeConfig,generate,valid,derive} from '../life-sync/setup.mjs';
import {verifyRequest,checkLogin,devices} from '../life-sync/space.mjs';
const origin='https://unit.invalid',pass=generate(),key=randomBytes(32).toString('hex');
const cfg=makeConfig(origin,pass,key),pair=generateKeyPairSync('ec',{namedCurve:'prime256v1'});
const pub=pair.publicKey.export({type:'spki',format:'der'}).subarray(-64).toString('hex');
test('password setup, generator and one-time proof binding',()=>{
 for(const n of [24,32,48])for(let i=0;i<50;i++)assert.ok(valid(generate(n)));
 for(const p of ['abc','a'.repeat(32),'abcd'.repeat(8),'1234567890'.repeat(3)])assert.ok(!valid(p));
 const challenge=randomBytes(32).toString('hex'),id='phone '+pub;
 const k=derive(origin,pass,cfg.salt);
 const proof=createHmac('sha256',k.auth).update(challenge+' '+id).digest('hex');
 assert.ok(checkLogin(cfg,challenge,id,proof));
 assert.ok(!checkLogin(cfg,challenge,'tablet '+pub,proof));
 assert.ok(!checkLogin(cfg,'0'.repeat(64),id,proof));
 assert.ok(!JSON.stringify(cfg).includes(key)&&!JSON.stringify(cfg).includes(pass));
});
test('signed request binds method payload, time, device and nonce',()=>{
 const now=Date.now(),time=Math.floor(now/1000),nonce=randomBytes(16).toString('hex');
 const data='list',meta=time+' '+nonce;
 for(const dsaEncoding of ['der','ieee-p1363']){
 const sig=sign('sha256',Buffer.from('ED9 '+meta+'\n'+data),{key:pair.privateKey,dsaEncoding}).toString('hex');
 assert.ok(verifyRequest(pub,meta,sig,data,now));assert.ok(!verifyRequest(pub,meta,sig,'logout',now));
 assert.ok(!verifyRequest(pub,meta,sig,data,now+310000));
 }
});
test('same model devices have distinct names and stale power expires',()=>{
 const now=Date.now(),s=devices(['phone 1 '+now+' 80 1','phone 2 '+(now-500000)+' 91 0'],now);
 assert.match(s,/phone 1 online 80 1/);assert.match(s,/phone 2 offline - -/);
});
