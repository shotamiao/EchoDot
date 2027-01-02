import {test} from 'node:test';
import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {readFileSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
const cwd=fileURLToPath(new URL('../',import.meta.url));
test('offline life storage, today, tree constraints, reminder, export and atomic restore',()=>{
  execFileSync('python',['-B','tests/life_sql.py'],{cwd,encoding:'utf8'});
});
test('private entry points and no device or network integration',()=>{
  const read=f=>readFileSync(new URL('../'+f,import.meta.url),'utf8');
  for(const file of ['windows/life.h','windows/life-store.h','android/src/LifeActivity.java','android/src/LifeStore.java','android/src/LifeReminder.java']){
    assert.doesNotMatch(read(file),/WinHttp|java\.net|https?:|SharedPreferences.*"device"|sendSignal\(|System\.out|Log\.[deiw]\(/);
  }
  const manifest=read('android/AndroidManifest.xml');
  assert.doesNotMatch(manifest,/\.(Life|Journal)Activity"/);
  assert.match(manifest,/\.MainActivity" android:exported="true" android:launchMode="singleTop"/);
  assert.match(read('android/src/MainActivity.java'),/class MainActivity extends LifeActivity/);
  assert.match(read('android/src/LifeActivity.java'),/abstract class LifeActivity extends PrivateActivity/);
  assert.match(read('android/AndroidManifest.xml'),/\.LifeReminder" android:exported="false"/);
  assert.match(read('android/src/LifeStore.java'),/getNoBackupFilesDir/);
  assert.match(read('android/src/LifeActivity.java'),/FLAG_SECURE/);
  assert.match(read('windows/app.c'),/case ID_LIFE:/);
});
