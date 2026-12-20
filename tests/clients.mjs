// Run from Windows with MinGW-w64, Node.js and a JDK. Only the compiled
// test copies talk to HTTP on loopback. No installation or device settings.
import {test, before, after} from 'node:test';
import assert from 'node:assert/strict';
import {createServer} from 'node:http';
import {execFile, execFileSync} from 'node:child_process';
import {readFileSync, writeFileSync, mkdirSync, mkdtempSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
import {promisify} from 'node:util';
import {join} from 'node:path';
import {randomBytes} from 'node:crypto';

const base = fileURLToPath(new URL('../', import.meta.url));
const build = join(base,'.build');
mkdirSync(build,{recursive:true});
const cwd = mkdtempSync(join(build,'clients-'));
const read = path => readFileSync(join(base,path),'utf8');
const save = (file,text) => writeFileSync(join(cwd,file),text);
const opts = {cwd, windowsHide:true, encoding:'utf8', timeout:25000};
const requests = [];
const key = randomBytes(18).toString('base64url');
const service = createServer(async (req,res) => {
  const chunks = [];
  for await (const chunk of req) chunks.push(chunk);
  requests.push([req.method,req.url,Buffer.concat(chunks).toString('utf8')]);
  res.writeHead(req.headers.authorization === 'Bearer '+key ? 204 : 401).end();
});

before(async () => {
  await new Promise(resolve => service.listen(0,'127.0.0.1',resolve));
  save('device-test.h',read('windows/device.h')
    .replace('WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY','WINHTTP_ACCESS_TYPE_NO_PROXY')
    .replace('d->host,INTERNET_DEFAULT_HTTPS_PORT','L"127.0.0.1",testPort')
    .replace('WINHTTP_DEFAULT_ACCEPT_TYPES,WINHTTP_FLAG_SECURE','WINHTTP_DEFAULT_ACCEPT_TYPES,0'));
  save('foreground.h',read('windows/foreground.h'));
  save('check.c',String.raw`
#include <stdio.h>
static int testPort;
#include "device-test.h"
#include "foreground.h"
int wmain(int argc, wchar_t **argv) {
    if (argc!=5) return 1;
    Device d={0};
    if (!parseHost(argv[1],d.host)) { printf("blocked"); return 0; }
    if (wcscmp(argv[3], L"parse")==0) { printf("accepted"); return 0; }
    if (!validKey(argv[2]) || validKey(L"bad")) return 2;
    testPort=_wtoi(argv[4]);
    wcscpy(d.key,argv[2]);
    int mode=_wtoi(argv[3]);
    d.shareApp=mode!=2;
    WCHAR name[49]={0};
    productName(mode==3?L"C:\\private\\LockApp.exe":L"C:\\private\\WeChat.exe",name);
    if (validProduct(L"Article - Chrome") || validProduct(L"C:\\private\\file")) return 3;
    printf("%lu",postLabel(&d,mode!=0,name));
    return 0;
}
`);
  execFileSync('gcc',['-std=c11','-finput-charset=UTF-8','-municode','check.c','-o','check.exe',
    '-lwinhttp','-lcrypt32','-ladvapi32','-lversion','-luser32'],opts);
  save('Beacon.java',read('android/src/Beacon.java')
    .replace('javax.net.ssl.HttpsURLConnection','java.net.HttpURLConnection')
    .replaceAll('HttpsURLConnection','HttpURLConnection')
    .replace('new URL(base +','new URL("http://127.0.0.1:" + Check.port +'));
  save('Check.java',String.raw`
package me.echodot.presence;
public class Check {
    static String port;
    public static void main(String[] args) {
        String base=Beacon.normalize(args[0]);
        if (base.isEmpty()) { System.out.print("blocked"); return; }
        if (args[2].equals("parse")) { System.out.print("accepted"); return; }
        if (!Beacon.validKey(args[1]) || Beacon.validKey("short")) throw new AssertionError();
        port=args[3];
        String name=args[2].equals("2") ? "" : args[2].equals("3") ? "Private - Chrome" : "微信";
        System.out.print(Beacon.post(base,args[1],!args[2].equals("0"),name));
    }
}
`);
  execFileSync('javac',['--release','8','-Xlint:-options','-encoding','UTF-8','-d','.','Beacon.java','Check.java'],opts);
});
after(() => service.close());
for (const [device,program,args] of [
  ['Windows',join(cwd,'check.exe'),[]],['Android','java',['-cp','.','me.echodot.presence.Check']]
]) {
  async function run(host,mode='parse') {
    const {stdout} = await promisify(execFile)(program,
      [...args,host,key,mode,String(service.address().port)],opts);
    return stdout.trim();
  }
  test(device+' blocks blank, insecure and documentation addresses before sending', async () => {
    const count=requests.length;
    for(const host of ['https://status.example.com','STATUS.Example.COM/','example.com','https://example.org',
      'a.example.net','demo.invalid','example.test','','http://unit.internal','https://unit.internal/token',
      'https://name@unit.internal','https://unit.internal:443','https://unit.internal?key=x']) {
      assert.equal(await run(host),'blocked',host);
    }
    assert.equal(requests.length,count);
  });
  test(device+' accepts an operator address and sends only the selected application label', async () => {
    const host='https://status.unit.internal/';
    assert.equal(await run(host),'accepted');
    assert.equal(await run('status.unit.internal'),'accepted');
    const count=requests.length;
    for(const mode of ['1','2','3','0']) assert.equal(await run(host,mode),'204');
    assert.deepEqual(requests.slice(count),[
      ['POST','/v1/heartbeat','微信'],['POST','/v1/heartbeat',''],
      ['POST','/v1/heartbeat',''],['POST','/v1/offline','']
    ]);
  });
}
