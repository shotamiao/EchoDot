// Run once for a completed feature, in the same commit. Never builds, tags or publishes.
import {readFileSync, writeFileSync, lstatSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
import {execFileSync} from 'node:child_process';

const root=new URL('../',import.meta.url);
const [name,...notes]=process.argv.slice(2);
const checking=name==='--check';
function check(ok,message){if(!ok)throw Error(message);}
function file(path){return new URL(path,root);}
function read(path){
  check(lstatSync(file(path)).isFile(),path+' must be a regular file');
  const s=readFileSync(file(path),'utf8');
  check(!s.includes('\uFFFD'),path+' must be UTF-8');
  return s;
}
const head=path=>execFileSync('git',['show','HEAD:'+path],{cwd:fileURLToPath(root),encoding:'utf8',windowsHide:true});
const versionPattern=/^(0|[1-9]\d{0,3})\.(0|[1-9]\d{0,3})$/;
const version=read('VERSION').trim();
check(versionPattern.test(version),'Expected a two-part VERSION');
const log=read('CHANGELOG.md');
const currentEntry=log.match(/^## v([0-9.]+) · (.+)$/m);
check(currentEntry?.[1]===version,'CHANGELOG and VERSION disagree');
const codeOf=s=>Number(s.match(/android:versionCode="(\d+)"/)?.[1]);
const code=codeOf(read('android/AndroidManifest.xml'));
check(Number.isSafeInteger(code)&&code>=1&&code<2100000000,'Invalid Android versionCode');
let advance=!checking;
if(!checking){
  check(name&&name.trim()===name&&name.length<=100&&notes.length&&[name,...notes].every(x=>
    x.trim()&&x.length<=500&&!/[\x00-\x1f\x7f]/.test(x)),'Supply one feature name followed by one or more short descriptions');
  const previous=head('VERSION').trim(),oldCode=codeOf(head('android/AndroidManifest.xml'));
  check(versionPattern.test(previous)&&Number.isInteger(oldCode),'Missing committed version');
  const [major,minor]=previous.split('.').map(Number);
  const again=currentEntry[2]===name;
  if(version===previous){
    check(oldCode===code,'Android build number changed independently');
    if(again)advance=false;
  }else{
    check(again&&version===major+'.'+(minor+1)&&code===oldCode+1,
      'Commit the current feature before starting the next version');
    advance=false;
  }
  if(again){
    const entry=log.split(/^## /m)[1];
    check(notes.every(n=>entry.split(/\r?\n/).includes('- '+n)),'Update the existing changelog entry for corrections');
  }
}
const [major,minor]=version.split('.').map(Number);
const nextMinor=minor+Number(advance),next=major+'.'+nextMinor;
check(versionPattern.test(next),'Minor version exceeds the updater limit');
const changes=new Map();
function rewrite(path,transform){
  const before=read(path),after=transform(before);
  if(before!==after)changes.set(path,{before,after});
}
function swap(path,...pairs){
  rewrite(path,text=>{
    for(const [from,to,expected] of pairs){
      const found=text.split(from).length-1;
      check(found>0&&(expected===undefined||expected===found),'Version marker missing or ambiguous in '+path+' ('+from+')');
      text=text.replaceAll(from,to);
    }
    return text;
  });
}
const tag='v'+version,nextTag='v'+next;
const product=['EchoDot '+tag,'EchoDot '+nextTag];
const agent=['EchoDot/'+version,'EchoDot/'+next];
const windows=[version+'.0.0',next+'.0.0'];
const native=windows.map(x=>x.replaceAll('.',','));
swap('android/AndroidManifest.xml',
  ['android:versionName="'+version+'"','android:versionName="'+next+'"',1],
  ['android:versionCode="'+code+'"','android:versionCode="'+(code+Number(advance))+'"',1]);
swap('android/src/Portable.java',['VERSION_MAJOR='+major+',VERSION_MINOR='+minor,'VERSION_MAJOR='+major+',VERSION_MINOR='+nextMinor,1]);
swap('windows/portable.h',['versionMajor='+major+',versionMinor='+minor,'versionMajor='+major+',versionMinor='+nextMinor,1]);
swap('windows/app.rc',product,windows,[...native,2],['"ProductVersion", "'+version+'\\0"','"ProductVersion", "'+next+'\\0"',1]);
swap('windows/app.manifest',windows);
swap('windows/life-wire.h',['EchoDot-Life/'+version,'EchoDot-Life/'+next]);
for(const path of ['android/src/Beacon.java','android/src/PeerReader.java','windows/device.h','windows/peers.h','windows/studio-data.h'])swap(path,agent);
for(const path of ['android/src/MainActivity.java','windows/updates.h','preview/index.html','server/public/devices.html'])
  swap(path,[tag,nextTag]);
for(const path of ['windows/app.c','windows/glass.h','windows/Install.cmd','BUILD.md','CLIENTS.md','MULTI-DEVICE.md',
  'android/res/raw/studio.html','life-sync/README.md','life-sync/public/index.html',
  'preview/REFERENCE.md','preview/src/template.html','preview/src/settings.js','preview/src/roster.html','preview/device-list.html',
  'server/README.md','server/public/index.html','server/public/example.html','web/demo.html','web/echodot.js',
  'worker/README.md','worker/Deploy.cmd','worker/setup.mjs'])swap(path,product);
swap('README.md',['## 当前开发版 · '+product[0],'## 当前开发版 · '+product[1],1]);
for(const path of ['worker/package.json','worker/package-lock.json','preview/tests/package.json','server/package.json','life-sync/package.json']){
  rewrite(path,s=>{
    const pkg=JSON.parse(s);
    check(pkg.version===version+'.0'&&(!pkg.packages||pkg.packages[''].version===pkg.version),'Package mismatch in '+path);
    let remaining=pkg.packages?2:1;
    const result=s.replace(/("version"\s*:\s*")([\d.]+)"/g,(entry,prefix,old)=>{
      if(remaining===0)return entry;
      check(old===pkg.version,'Unexpected package order in '+path);
      remaining--;
      return prefix+next+'.0"';
    });
    check(remaining===0,'Missing root package metadata in '+path);
    return result;
  });
}
if(advance){
  const newline=log.includes('\r\n')?'\r\n':'\n';
  const entry=['## '+nextTag+' · '+name,'',...notes.map(n=>'- '+n),'',''].join(newline);
  rewrite('CHANGELOG.md',s=>s.slice(0,currentEntry.index)+entry+s.slice(currentEntry.index));
  swap('VERSION',[version,next,1]);
}
// Validate all targets first. Restore only bytes written by this invocation on a partial failure.
const written=[];
try{
  for(const [path,{before,after}] of changes){
    check(read(path)===before,path+' changed during version preparation');
    writeFileSync(file(path),after);
    written.push(path);
  }
}catch(error){
  for(const path of written.reverse()){
    const {before,after}=changes.get(path);
    if(read(path)===after)writeFileSync(file(path),before);
  }
  throw error;
}
console.log(JSON.stringify({version:next,androidCode:code+Number(advance),files:[...changes.keys()]}));
