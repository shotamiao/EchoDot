import test from 'node:test';
import assert from 'node:assert/strict';
import {randomBytes,createHash} from 'node:crypto';
import {exchange,script} from '../life-sync/api/sync.mjs';
const id=()=>randomBytes(32).toString('hex');
const token=id(),vault=id(),op=id().slice(0,32),line=op+' '+id()+'00';
const headers={authorization:'Bearer '+token,'x-echo-vault':vault,'content-type':'text/plain'};
test('private protocol rejects unauthenticated, plaintext, oversized and malformed requests before storage',async()=>{
 for(const [h,b] of [[{},'0'],[headers,'0\nmy diary'],[headers,'0\n'+line+'\n'+line],[headers,'01'],[headers,'0\n'+op+' '+id()+'1'],[headers,'x'.repeat(1100000)]]){
  const r=await exchange(h,b,()=>assert.fail('must not contact storage'));assert(r[0]>=400);
 }
});
test('device verifier, cursor exchange and revocation',async()=>{
 const r=await exchange(headers,'0\n'+line,async cmd=>{
  assert.equal(cmd[0],'EVAL');assert.equal(cmd[1],script);assert(!JSON.stringify(cmd).includes(token));
  assert(cmd.includes(createHash('sha256').update(token).digest('hex')));
  return 'A 1';
 });
 assert.deepEqual(r,[200,'A 1']);
 assert.equal((await exchange(headers,'0',async()=> 'DENIED'))[0],403);
 assert.equal((await exchange(headers,'12',async()=> 'RESET'))[0],409);
});
