// Exercise both production implementations with the same time and network changes.
import {test,before} from 'node:test';
import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {mkdtempSync,mkdirSync,writeFileSync} from 'node:fs';
import {join} from 'node:path';
import {fileURLToPath} from 'node:url';
const base=fileURLToPath(new URL('../',import.meta.url));
mkdirSync(join(base,'.build'),{recursive:true});
const cwd=mkdtempSync(join(base,'.build','health-'));
const run=(cmd,args,input='')=>execFileSync(cmd,args,{cwd,input,encoding:'utf8',windowsHide:true,timeout:25000});
const day=86400,midnight=20000*day-8*3600;
before(()=>{
  writeFileSync(join(cwd,'main.c'),`#include "local-history.h"
#include <stdio.h>
int main(void){LocalBook b;localReset(&b);long long t,m;int state;while(scanf("%lld %lld %d",&t,&m,&state)==3){if(state==-2)localReset(&b);else localObserve(&b,t,m,state);}printf("%d",b.day);for(int i=0;i<30;i++)printf(" %d",b.seconds[i]);return 0;}`);
  run('gcc',['-std=c11','-Wall','-Werror','-I',join(base,'windows'),'main.c','-o','local.exe']);
  writeFileSync(join(cwd,'CheckLocal.java'),`package me.echodot.presence;
import java.io.*;
public class CheckLocal{public static void main(String[] args)throws Exception{OnlineBook b=new OnlineBook();BufferedReader r=new BufferedReader(new InputStreamReader(System.in));String s;while((s=r.readLine())!=null){String[] p=s.split(" ");int state=Integer.parseInt(p[2]);if(state==-2)b.reset();else b.observe(Long.parseLong(p[0]),Long.parseLong(p[1]),state);}System.out.print(b.day);for(int x:b.seconds)System.out.print(" "+x);}}`);
  run('javac',['-encoding','UTF-8','-d',cwd,join(base,'android/src/OnlineBook.java'),'CheckLocal.java']);
});
function compare(steps){
  const input=steps.map(s=>s.join(' ')).join('\n')+'\n';
  const c=run(join(cwd,'local.exe'),[],input);
  const java=run('java',['-cp',cwd,'me.echodot.presence.CheckLocal'],input);
  assert.equal(c.trim(),java.trim());
  return c.trim().split(/\s+/).map(Number);
}
test('split a connected session at midnight, stop when offline, keep an observed zero distinct from no data',()=>{
  const x=compare([[midnight-100,1,1],[midnight-40,61,1],[midnight+20,121,0],[midnight+400,501,0],[midnight+420,521,1],[midnight+430,531,1]]);
  assert.deepEqual(x.slice(0,4),[20000,30,100,-1]);
  assert.equal(x.length,31);
  assert.deepEqual(compare([[midnight,100,0]]).slice(0,3),[20000,0,-1]);
});
test('do not bridge application restarts, an unobserved gap, clock jumps or a paused collector',()=>{
  const x=compare([[midnight,1,1],[midnight+61,62,1],[midnight+900,901,1],[midnight+960,961,1],
    [midnight+1150,970,1],[midnight+1180,1000,-1],[midnight+1290,1110,1],[midnight+1400,1220,1],
    [midnight+1500,45,1],[midnight+1505,50,0]]);
  assert.equal(x[1],61+60+30+110+5);
  assert.equal(compare([[midnight,1,1],[midnight+120,121,1],[midnight+90,180,1],[midnight+135,225,1]])[1],135);
});
test('calendar rollovers retain the latest 30 days, expire old readings, and clear removes everything',()=>{
  const steps=[];
  for(let d=0;d<50;d++)steps.push([midnight+d*day,1+d*day,1],[midnight+d*day+d,1+d*day+d,0]);
  const v=compare(steps);
  assert.deepEqual(v.slice(1),Array.from({length:30},(_,i)=>49-i));
  assert.deepEqual(compare([...steps,[midnight+90*day,1+90*day,0]]).slice(1),[0,...Array(29).fill(-1)]);
  assert.deepEqual(compare([...steps,[0,0,-2]]),[0,...Array(30).fill(-1)]);
});
test('cross-platform daily totals agree on a long variable schedule and never invent network activity',()=>{
  const steps=[],expected=Array(30).fill(0);
  let t=0,state=0;
  for(let i=0;i<12000;i++){
    const dt=(i*29)%421+1;
    if(state===1)for(let k=t;k<t+dt;k++)expected[Math.floor(k/day)]++;
    t+=dt;state=(i%13<4)?0:1;
    steps.push([midnight+t,100+t,state]);
  }
  const last=Math.floor(t/day);
  assert.deepEqual(compare(steps).slice(1),expected.slice(0,last+1).reverse().concat(Array(29-last).fill(-1)));
});
