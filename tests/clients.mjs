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
const readings = [];
const details=[],peers=[],alerts=[];
const key = randomBytes(18).toString('base64url');
const service = createServer(async (req,res) => {
  const chunks = [];
  for await (const chunk of req) chunks.push(chunk);
  requests.push([req.method,req.url,Buffer.concat(chunks).toString('utf8')]);
  peers.push([req.headers['x-echodot-peer']??null,req.headers['x-echodot-away']??null]);
  details.push(req.headers['x-echodot-details']);
  readings.push([req.headers['x-echodot-power']??null,req.headers['x-echodot-headset']??null]);
  alerts.push(req.headers['x-echodot-alerts']??null);
  if(req.headers['x-echodot-alerts'])res.setHeader('X-EchoDot-Batteries','ED6;phone,0,0,616263');
  res.writeHead(req.headers.authorization === 'Bearer '+key ? 204 : 401).end();
});

before(async () => {
  await new Promise(resolve => service.listen(0,'127.0.0.1',resolve));
  save('device-test.h',read('windows/device.h')
    .replace('WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY','WINHTTP_ACCESS_TYPE_NO_PROXY')
    .replace('d->host,INTERNET_DEFAULT_HTTPS_PORT','L"127.0.0.1",testPort')
    .replace('WINHTTP_DEFAULT_ACCEPT_TYPES,WINHTTP_FLAG_SECURE','WINHTTP_DEFAULT_ACCEPT_TYPES,0'));
  save('foreground.h',read('windows/foreground.h'));
  save('power.h',read('windows/power.h'));
  save('sensors.h',read('windows/sensors.h'));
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
    if (wcscmp(argv[3],L"mapping")==0) {
        if (!isHeadset(0x0404) || !isHeadset(0x0418) || isHeadset(0x0414) || isHeadset(0x0500)) return 10;
        const WCHAR *addr=L"ABCDEF012345";
        if (!belongsTo(L"BTHENUM\\DEV_ABCDEF012345\\instance",addr) ||
           !belongsTo(L"BTHENUM\\{GUID}\\X&ABCDEF012345_C000",addr) ||
           belongsTo(L"BTHENUM\\DEV_FABCDEF012345\\instance",addr) ||
           belongsTo(L"BTHENUM\\DEV_ABCDEF0123456\\instance",addr) ||
           belongsTo(L"BTHENUM\\DEV_AAAAAA012345\\instance",addr)) return 11;
        const int cases[][3]={{1,128,255},{0,0,0},{1,8,37},{1,0,86},{1,0,100},{255,255,255},{255,255,42},{0,0,101}};
        const WCHAR *expect[]={L"ac",L"0;battery",L"37;charging",L"86;plugged",L"100;full",L"",L"42;unknown",L""};
        for (int k=0;k<8;k++) {
            SYSTEM_POWER_STATUS s={0};
            s.ACLineStatus=cases[k][0];s.BatteryFlag=cases[k][1];s.BatteryLifePercent=cases[k][2];
            Reading data={{0},HEADSET_NONE};
            mapPower(&s,&data);
            if(wcscmp(data.power,expect[k]))return 20+k;
        }
        SYSTEM_POWER_STATUS unknown={0};
        unknown.ACLineStatus=1; unknown.BatteryLifePercent=255; unknown.BatteryFlag=8;
        Reading sample={0};
        WCHAR fields[260];
        mapPower(&unknown,&sample);
        detailsHeader(fields,SHOW_CHARGE|SHOW_LOW,TRUE,&sample);
        if(sample.power[0] || !wcsstr(fields,L";charge=charging") || wcsstr(fields,L";low=1"))return 43;
        detailsHeader(fields,SHOW_LOW,TRUE,&sample);
        if(wcsstr(fields,L";charge="))return 44;
        if(partByCode(0x010d)!=0 || partByCode(0x010e)!=1 || partByCode(0x0110)!=-1 ||
           partByText("case")!=2 || partByText("Left Earbud")!=0 || partByText("speaker")!=-1 ||
           partByText("RIGHT")!=1 || partByText("unknown")!=-1) return 41;
        if(fastRate(44999) || !fastRate(45000) || fastRate(-1075)) return 42;
        Reading empty=sampleReading(FALSE,FALSE,0,-1,-1);
        if(empty.power[0] || empty.headset!=HEADSET_NONE) return 30;
        printf("passed");return 0;
    }
    if (!validKey(argv[2]) || validKey(L"bad")) return 2;
    testPort=_wtoi(argv[4]);
    wcscpy(d.key,argv[2]);
    int mode=_wtoi(argv[3]);
    if(mode==16 || mode==17){
        WCHAR reply[8192]={0};
        DWORD status=postWithAlerts(&d,mode==16,L"",NULL,L"test-alert",reply);
        if(wcscmp(reply,mode==16?L"ED6;phone,0,0,616263":L""))return 66;
        printf("%lu",status);return 0;
    }
    if(mode>=4) {
        SYSTEM_POWER_STATUS status={0};
        status.ACLineStatus=1; status.BatteryFlag=8; status.BatteryLifePercent=0;
        Reading data={0};
        mapPower(&status,&data);
        data.headset=76;
        d.sharePower=mode!=6; d.shareHeadset=mode!=7;
        if(mode==5){status.BatteryLifePercent=255;mapPower(&status,&data);data.headset=HEADSET_UNKNOWN;}
        if(mode==9){status.BatteryFlag=128;mapPower(&status,&data);data.headset=HEADSET_NONE;}
        if(mode>=10) {
            data.uptime=345600; data.idle=81; data.screen=0; data.locked=1; data.fast=TRUE;
            data.parts[0]=0;data.parts[1]=90;data.parts[2]=64;
            d.sharePower=FALSE;d.shareHeadset=FALSE;
            d.fields=mode==10?ALL_FIELDS:mode==11?(SHOW_RIGHT|SHOW_SCREEN):mode==12?SHOW_SYNC:0;
        }
        if(mode>=14){d.shareApp=TRUE;data.peer=TRUE;data.away=TRUE;}
        printf("%lu",postReading(&d,mode!=8 && mode!=12 && mode!=15,mode>=14?L"微信":L"",&data));
        return 0;
    }
    d.shareApp=mode!=2;
    WCHAR name[49]={0};
    productName(mode==3?L"C:\\private\\LockApp.exe":L"C:\\private\\WeChat.exe",name);
    if (validProduct(L"Article - Chrome") || validProduct(L"C:\\private\\file")) return 3;
    printf("%lu",postLabel(&d,mode!=0,name));
    return 0;
}
`);
  execFileSync('gcc',['-std=c11','-finput-charset=UTF-8','-municode','check.c','-o','check.exe',
    '-lwinhttp','-lcrypt32','-ladvapi32','-lversion','-luser32','-lsetupapi','-lbthprops','-lbluetoothapis'],opts);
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
        if (args[2].equals("mapping")) {
            Beacon.Reading data=new Beacon.Reading();
            for (int[] pair:new int[][]{{-1,100},{101,100},{0,0},{1,-1}}) {
                data.power(pair[0],pair[1],"charging");
                if(!data.summary().isEmpty()) throw new AssertionError();
            }
            data.power(10,100,"untrusted");
            if(!data.summary().isEmpty()) throw new AssertionError();
            data.fields=Beacon.CHARGE|Beacon.LOW;
            data.power(-1,0,"charging");
            if(!data.details(true).equals("v4;charge=charging"))throw new AssertionError("independent state");
            data.clearPower();
            if(!data.details(true).equals("v4"))throw new AssertionError("stale power");
            data.fields=Beacon.CHARGE;
            data.power(50,100,"charging");
            data.headset=0;
            if(!data.summary().equals("手机 50% 充电中 · 耳机 0%")) throw new AssertionError();
            data.clearPower();
            data.headset=Beacon.CONNECTED;
            if(!data.summary().equals("耳机已连接")) throw new AssertionError();
            if(Beacon.partByCode(0x010d)!=0 || Beacon.partByCode(0x010e)!=1 ||
               Beacon.partByCode(0x0110)!=-1 || Beacon.partByText("Charging Case")!=2 ||
               Beacon.partByText("Left bud")!=0 || Beacon.partByText("RIGHT")!=1 ||
               Beacon.partByText("mystery")!=-1)throw new AssertionError("Bluetooth part");
            if(Beacon.fastRate(-1000000,4000) || Beacon.fastRate(Integer.MIN_VALUE,4000) ||
               !Beacon.fastRate(4000000,4000) || Beacon.fastRate(800000,4000))throw new AssertionError("power");
            System.out.print("passed");return;
        }
        if (!Beacon.validKey(args[1]) || Beacon.validKey("short")) throw new AssertionError();
        port=args[3];
        int mode=Integer.parseInt(args[2]);
        if(mode==16 || mode==17){
            Beacon.Reading r=new Beacon.Reading();r.alertKey="test-alert";
            int status=Beacon.post(base,args[1],mode==16,"",r);
            if(mode==16?!"ED6;phone,0,0,616263".equals(r.batteries):r.batteries!=null)throw new AssertionError();
            System.out.print(status);return;
        }
        if(mode>=4) {
            Beacon.Reading data=new Beacon.Reading();
            if(mode!=6) data.power(mode==5 ? -1 : 0,100,"charging");
            if(mode!=7) data.headset=mode==5 ? Beacon.CONNECTED : 76;
            if(mode==9) { data.power(37,50,"battery"); data.headset=Beacon.ABSENT; }
            if(mode>=10) {
                data.uptime=345600;data.screen="off";data.locked=1;data.fast=true;
                data.parts[0]=0;data.parts[1]=90;data.parts[2]=64;
                data.sendPercent=false;data.headset=Beacon.ABSENT;
                data.fields=mode==10?Beacon.ALL:mode==11?(Beacon.RIGHT|Beacon.SCREEN):mode==12?Beacon.SYNC:0;
            }
            if(mode>=14){
                data.away=true;data.headset=76;data.peer=data.peerReport(true);data.headset=Beacon.ABSENT;
            }
            System.out.print(Beacon.post(base,args[1],mode!=8 && mode!=12 && mode!=15,mode>=14?"微信":"",data));
            return;
        }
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
    assert.deepEqual(readings.slice(count),Array(4).fill([null,null]));
  });
  test(device+' independently opts in, distinguishes missing and 0%, clears on pause', async()=>{
    const count=readings.length;
    for(const mode of ['4','5','6','7','8','9']) assert.equal(await run('status.unit.internal',mode),'204');
    assert.deepEqual(readings.slice(count),[
      ['0;unknown','76'],[null,'connected'],[null,'76'],['0;unknown',null],
      [null,null],[device==='Windows'?null:'74;unknown',null]
    ]);
    assert(requests.slice(count).every(r=>!r[2]));
  });
  test(device+' sends only the enabled v0.4 fields, preserves zero and drops telemetry on logout',async()=>{
    const count=details.length;
    for (let m=10;m<=13;m++)assert.equal(await run('status.unit.internal',String(m)),'204');
    const normalize=s=>s.split(';').sort();
    const all='v4;uptime=345600;locked=1;screen=off;charge=charging;fast=1;low=1;left=0;right=90;case=64;sync=1'+(device==='Windows'?';idle=81':'');
    assert.deepEqual(details.slice(count).map(normalize),[all,'v4;screen=off;right=90','v4;sync=1','v4'].map(normalize));
    assert.deepEqual(readings.slice(count),Array(4).fill([null,null]));
    assert(requests.slice(count).every(r=>!r[2]));
  });
  test(device+' isolates private power, suppresses labels when away and clears offline',async()=>{
    const count=peers.length;
    for(const mode of ['13','14','15'])assert.equal(await run('status.unit.internal',mode),'204');
    assert.deepEqual(peers.slice(count),[[null,null],['0,1,76,0,90,64,1','1'],[null,null]]);
    assert.deepEqual(details.slice(count),['v4','v4','v4']);
    assert.deepEqual(readings.slice(count),Array(3).fill([null,null]));
    assert.deepEqual(requests.slice(count),[['POST','/v1/heartbeat',''],['POST','/v1/heartbeat',''],['POST','/v1/offline','']]);
  });
  test(device+' only sends the alert credential with an opted-in heartbeat and reads the private reply',async()=>{
    const n=requests.length;
    for(const mode of ['1','16','17'])assert.equal(await run('status.unit.internal',mode),'204');
    assert.deepEqual(alerts.slice(n),[null,'test-alert',null]);
    assert.deepEqual(requests.slice(n+1),[['POST','/v1/heartbeat',''],['POST','/v1/offline','']]);
  });
  test(device+' maps boundary and unsupported hardware readings without network I/O',async()=>{
    const count=requests.length;
    assert.equal(await run('status.unit.internal','mapping'),'passed');
    assert.equal(requests.length,count);
  });
}

test('Windows native tabs, settings, chart and opt-in per-field controls',()=>{
  const [major,minor]=read('VERSION').trim().split('.').map(Number);
  const work={...opts,cwd:join(base,'windows')};
  execFileSync(process.execPath,['icon.mjs'],work);
  execFileSync('powershell.exe',['-NoProfile','-ExecutionPolicy','Bypass','-File','prepare-studio.ps1'],{...work,timeout:120000});
  execFileSync('windres',['-c','65001','-i','app.rc','-o',join(cwd,'controls.o')],work);
  execFileSync('gcc',['-std=c11','-Os','-municode','-DUNICODE','-D_UNICODE','-DECHODOT_PREVIEW',
    '-DTEST_NEXT_TAG="v'+major+'.'+(minor+1)+'"','-D_WIN32_WINNT=0x0A00','-isystem',join(base,'.build','wv','build','native','include'),'-finput-charset=UTF-8',join(base,'tests','windows-controls.c'),'controls.o',
    '-o','controls.exe','-lwinhttp','-lshell32','-lcrypt32','-ladvapi32','-lcomctl32','-lgdi32','-luser32',
    '-lversion','-lwtsapi32','-lsetupapi','-lbthprops','-lbluetoothapis','-lgdiplus','-ldwmapi','-lole32','-luuid','-lm','-lcomdlg32','-lbcrypt'],opts);
  assert.equal(execFileSync(join(cwd,'controls.exe'),[],opts).trim(),'passed');
});
