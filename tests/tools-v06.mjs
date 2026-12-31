import {test} from 'node:test';
import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {mkdtempSync,writeFileSync,existsSync,readFileSync,mkdirSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
import {join} from 'node:path';
const base=fileURLToPath(new URL('../',import.meta.url));
const currentVersion=readFileSync(join(base,'VERSION'),'utf8').trim();
const [major,minor]=currentVersion.split('.').map(Number);
const nextVersion=major+'.'+(minor+1);
mkdirSync(join(base,'.build'),{recursive:true});
const cwd=mkdtempSync(join(base,'.build','portable-'));
const run=(file,args)=>execFileSync(file,args,{cwd,windowsHide:true,encoding:'utf8',timeout:30000});
test('portable rules, battery hysteresis and stable version checks agree on both clients',()=>{
  for(const name of ['windows/portable.h','android/src/Portable.java'])assert(existsSync(join(base,name)),name);
  writeFileSync(join(cwd,'test.c'),String.raw`
#include "portable.h"
#include <stdio.h>
int main(){
    Portable p={0};
    if(!decodeSettings(L"EchoDot/6|2|30|1\n微信=隐藏\nSteam=分类",&p) || p.theme!=2 || p.range!=30 || p.mode!=1)return 1;
    WCHAR text[2200];encodeSettings(&p,text);
    if(wcscmp(text,L"EchoDot/6|2|30|1\n微信=隐藏\nSteam=分类"))return 2;
    if(decodeSettings(L"EchoDot/6|1|30|1\nsecret=value",&p) || decodeSettings(L"EchoDot/6|9|30|0\n",&p))return 3;
    int levels[]={20,19,21,20,25,0,95,100,99,100,94,100};
    int state=0;
    for(int i=0;i<12;i++)printf("%d",batteryEvent(&state,levels[i],0));
    state=0;if(batteryEvent(&state,13,1) || batteryEvent(&state,-1,0) || batteryEvent(&state,60,2)!=2)return 4;
    if(!newer("v${nextVersion}") || newer("v${currentVersion}") || newer("v${currentVersion}-rc") || newer("v1.2/evil") || newer("v0.5"))return 5;
    return 0;
}
`);
  writeFileSync(join(cwd,'Test.java'),String.raw`
package me.echodot.presence;
class Test {
    public static void main(String[] args){
        String source="EchoDot/6|2|30|1\n微信=隐藏\nSteam=分类";
        Portable p=Portable.decode(source);
        if(p==null || !p.encode().equals(source) || p.theme!=2 || p.range!=30 || p.mode!=1)throw new AssertionError();
        if(Portable.decode("EchoDot/6|9|30|0\n")!=null || Portable.decode("EchoDot/6|1|30|1\nsecret=value")!=null)throw new AssertionError();
        int[] state={0};
        for(int n:new int[]{20,19,21,20,25,0,95,100,99,100,94,100})System.out.print(Portable.event(state,n,0));
        state[0]=0;
        if(Portable.event(state,13,1)!=0 || Portable.event(state,-1,0)!=0 || Portable.event(state,60,2)!=2)throw new AssertionError();
        if(!Portable.newer("v${nextVersion}") || Portable.newer("v${currentVersion}") || Portable.newer("v${currentVersion}-rc") || Portable.newer("v1.2/evil") || Portable.newer("v0.5"))throw new AssertionError();
    }
}
`);
  run('gcc',['-std=c11','-DUNICODE','-D_UNICODE','-finput-charset=UTF-8','-I',join(base,'windows'),'test.c','-o','test.exe','-luser32','-lversion']);
  run('javac',['-encoding','UTF-8','-d','.',...['Portable','AppPolicy','Beacon'].map(n=>join(base,'android/src',n+'.java')),'Test.java']);
  for(const output of [run(join(cwd,'test.exe'),[]),run('java',['-cp','.','me.echodot.presence.Test'])])assert.equal(output,'100001020002');
});
test('Android widget and Windows floating surface have dedicated native entry points',()=>{
  const read=name=>readFileSync(join(base,name),'utf8');
  assert.match(read('android/AndroidManifest.xml'),/android.appwidget.action.APPWIDGET_UPDATE/);
  assert.match(read('windows/app.c'),/ID_FLOAT/);
});

test('launcher and embedded EXE use the shared 256px portrait, including small tray sizes',()=>{
  run(process.execPath,[join(base,'windows','icon.mjs')]);
  const ico=readFileSync(join(base,'.build/logo.ico'));
  const sizes=new Map();
  for(let i=0;i<ico.readUInt16LE(4);i++){
    const p=6+16*i,start=ico.readUInt32LE(p+12),length=ico.readUInt32LE(p+8);
    sizes.set(ico[p]||256,ico.subarray(start,start+length));
  }
  for(const n of [16,24,32,48,256])assert(sizes.has(n),'missing icon size '+n);
  const manifest=readFileSync(join(base,'android/AndroidManifest.xml'),'utf8');
  assert.ok(manifest.includes('android:roundIcon="@drawable/echo_suzu"'));
  assert.ok(readFileSync(join(base,'android/res/layout/echodot_widget.xml'),'utf8').includes('@drawable/echo_suzu'));
  assert.ok(readFileSync(join(base,'android/src/AppPortrait.java'),'utf8').includes('FACES={R.drawable.echo_suzu,'));
  assert.deepEqual(sizes.get(256),readFileSync(join(base,'android/res/drawable-nodpi/echo_suzu.png')));
  assert.match(readFileSync(join(base,'android/AndroidManifest.xml'),'utf8'),/android:icon="@drawable\/echo_suzu"/);
});

test('four optional portraits are small and shared by both native clients',()=>{
  const resources=readFileSync(join(base,'windows/app.rc'),'utf8');
  const app=readFileSync(join(base,'android/src/AppPortrait.java'),'utf8');
  const seen=new Set();
  for(const name of ['fox','bunny','night','cat']){
    const file='echo_'+name;
    const png=readFileSync(join(base,'android/res/drawable-nodpi',file+'.png'));
    assert.ok(png.length<65536);
    assert.equal(png.readUInt32BE(16),name==='cat'?256:192);
    assert.equal(png.readUInt32BE(20),name==='cat'?256:192);
    assert.ok(resources.includes(file+'.png'));
    assert.ok(app.includes('R.drawable.'+file));
    seen.add(png.toString('base64'));
  }
  assert.equal(seen.size,4);
});
