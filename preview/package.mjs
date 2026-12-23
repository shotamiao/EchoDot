// Assemble only reviewed files. Never traverse the workspace, release
// directory, private signing folder, browser preferences or local variables.
import {execFileSync} from 'node:child_process';
import {createHash} from 'node:crypto';
import {mkdirSync, mkdtempSync, readFileSync, writeFileSync} from 'node:fs';
import {dirname,join} from 'node:path';
import {fileURLToPath} from 'node:url';

const root=fileURLToPath(new URL('../',import.meta.url));
const tag='v'+readFileSync(join(root,'VERSION'),'utf8').trim();
if(!/^v\d+\.\d+$/.test(tag)) throw Error('Invalid release version.');
const dir=join(root,'release',tag);
const read=file=>readFileSync(join(dir,file));
const source=file=>readFileSync(join(root,file));
const save=(file,content)=>{
  mkdirSync(dirname(join(dir,file)),{recursive:true});
  writeFileSync(join(dir,file),content);
};
const hash=bytes=>createHash('sha256').update(bytes).digest('hex');
const desktop=read('EchoDot.exe');
// The APK may compress its binary XML. Read just that entry via the JDK
// which is already required to build and assemble the distribution.
mkdirSync(join(root,'.build'),{recursive:true});
const check=mkdtempSync(join(root,'.build','verify-manifest-'));
execFileSync('jar',['--extract','--file',join(dir,'EchoDot.apk'),'AndroidManifest.xml'],
  {cwd:check,windowsHide:true});
const mobile=readFileSync(join(check,'AndroidManifest.xml'));
if(!desktop.includes(Buffer.from('EchoDotPresencePreview','utf16le')) ||
   !mobile.includes(Buffer.from('me.echodot.presence.preview','utf16le')))
  throw Error('Both clients must be isolated -Preview builds.');
for (const client of [desktop,mobile]) {
  if (!client.includes(Buffer.from('EchoDot '+tag,'utf16le')))
    throw Error('Rebuild both clients with the current VERSION before packaging.');
}
const live=source('server/public/devices.html');
if (JSON.parse(source('server/package.json')).version!==tag.slice(1)+'.0' ||
    ![live,read('EchoDot.html'),read('DeviceList.html'),source('MULTI-DEVICE.md')].every(data=>data.includes('EchoDot '+tag)))
  throw Error('Mismatched page, documentation or service version.');
if(!live.includes("fetch('/v1/devices'") || live.includes('localStorage') ||
   !read('EchoDot.html').includes('value="fleet" selected>') ||
   !read('DeviceList.html').equals(source('preview/device-list.html')))
  throw Error('Rebuild the pages with --live --fleet first.');
const files=[
  'package.json','vercel.json','.vercelignore','admin-password.mjs','api/admin.js','lib/site.js','README.md',
  'api/peers.js','api/devices.js','api/stats.js','api/heartbeat.js','api/offline.js','api/status.js',
  'lib/peers.js','lib/devices.js','lib/history.js','lib/statistics.js','lib/power.js','lib/presence.js'
];
for(const path of files) save('server/'+path,source('server/'+path));
save('server/public/index.html',live);
files.push('public/index.html');
save('LICENSE',source('LICENSE'));
save('WebView2-LICENSE.txt',source('windows/WebView2-LICENSE.txt'));
const guide=source('MULTI-DEVICE.md').toString().split('\n')
  .filter(line=>!line.startsWith('从源码构建时')).join('\n')
  .replace('(preview/index.html#fleet)','(EchoDot.html)')
  .replace('(preview/device-list.html)','(DeviceList.html)')
  .replace('| EchoDot.exe |','| [EchoDot.exe](EchoDot.exe) |')
  .replace('| EchoDot.apk |','| [EchoDot.apk](EchoDot.apk) |');
save('README.md',guide);
const manifest=['README.md','LICENSE','WebView2-LICENSE.txt','Studio-preview.html','EchoDot.exe','EchoDot.apk','EchoDot.html','DeviceList.html',
    ...files.map(name=>'server/'+name)];
save('SHA256SUMS.txt',manifest.map(file=>hash(read(file))+'  '+file+'\n').join(''));
function archive(name,folder,entries) {
  const path=join(root,'release',name+'.zip');
  const run=args=>execFileSync('jar',args,{cwd:folder,windowsHide:true,encoding:'utf8'});
  run(['--create','--no-manifest','--file',path,...entries]);
  const actual=run(['--list','--file',path]).trim().split(/\r?\n/);
  if(actual.length!==entries.length || entries.some(file=>!actual.includes(file))) throw Error('Archive verification failed');
  console.log(name+'.zip',actual.length,'files',hash(readFileSync(path)));
}
archive('EchoDot-'+tag,dir,[...manifest,'SHA256SUMS.txt']);
archive('EchoDot-'+tag+'-server',join(dir,'server'),files);
