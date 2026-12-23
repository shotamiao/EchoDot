// Run after building the offline and live pages. The API path and settings
// schema keep their own version numbers independently of the package.
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';

const read=file=>readFileSync(new URL('../'+file,import.meta.url),'utf8');
const version=read('VERSION').trim();
const tag='v'+version;
const semver=version+'.0';
const win=semver+'.0';

test('native client metadata, resources and user agents match VERSION',()=>{
  assert.match(version,/^\d+\.\d+$/);
  const manifest=read('android/AndroidManifest.xml');
  assert(manifest.includes('android:versionName="'+version+'"'));
  assert(Number(manifest.match(/android:versionCode="(\d+)"/)[1])>=13);
  const rc=read('windows/app.rc');
  for(const field of ['FILEVERSION','PRODUCTVERSION'])assert(rc.includes(field+' '+win.replaceAll('.',',')));
  assert(!rc.includes('VS_FF_PRERELEASE'));
  assert(rc.includes('"FileVersion", "'+win+'\\0"'));
  assert(rc.includes('"ProductVersion", "'+version+'\\0"'));
  assert(read('windows/app.manifest').includes('version="'+win+'"'));
  for(const file of ['android/src/Beacon.java','windows/device.h'])assert(read(file).includes('"EchoDot/'+version+'"'),file);
  for(const file of ['windows/app.c','windows/app.rc','android/src/MainActivity.java'])
    assert(read(file).includes('EchoDot '+tag),file);
});

test('web pages, CLI, documentation and npm package versions agree',()=>{
  for(const file of ['life-sync/package.json','server/package.json','worker/package.json','worker/package-lock.json','preview/tests/package.json']) {
    const pkg=JSON.parse(read(file));
    assert.equal(pkg.version,semver,file);
    if(pkg.packages)assert.equal(pkg.packages[''].version,semver);
  }
  for(const file of ['README.md','BUILD.md','MULTI-DEVICE.md','preview/REFERENCE.md','server/README.md','worker/README.md',
      'web/demo.html','web/echodot.js','preview/index.html','preview/device-list.html','server/public/devices.html',
      'server/public/index.html','windows/Install.cmd','worker/Deploy.cmd','worker/setup.mjs']){
    assert(read(file).includes('EchoDot '+tag),file);
  }
});
