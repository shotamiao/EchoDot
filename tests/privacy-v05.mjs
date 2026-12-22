import {test} from 'node:test';
import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {mkdtempSync,writeFileSync,mkdirSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
import {join} from 'node:path';
const base=fileURLToPath(new URL('../',import.meta.url));
mkdirSync(join(base,'.build'),{recursive:true});
const cwd=mkdtempSync(join(base,'.build','policy-'));
const run=(bin,args)=>execFileSync(bin,args,{cwd,encoding:'utf8',windowsHide:true,timeout:30000});
const cases=[
 ['Visual Studio Code','Code.exe',1,'','正在写代码'],['Chrome','chrome.exe',0,'','Chrome'],
 ['Chrome','chrome.exe',0,'Chrome=分类','正在浏览网页'],['新工具','app',1,'',''],
 ['微信','WeChat.exe',2,'微信=原名','微信'],['微信','WeChat.exe',0,'微信=隐藏',''],
 ['微信','WeChat.exe',1,'微信=隐身',null],['银行助手','app',0,'银行助手=原名',''],
 ['Other','Bitwarden.exe',0,'',''],['网易云音乐','a',0,'网易云音乐=正在放松','正在放松'],
 ['网易云音乐','a',0,'网易云音乐=hide\n网易云音乐=原名',''],['Other','app',3,'Other=原名',null],
 ['QQ','a',0,'QQ=正在访问 www.site.com',''],['Chrome','a',0,'bad',''],
 ['Firefox','a',1,'Firefox=隐藏',''],['浏览器','a',2,'',''],['密码管理器','safe',1,'密码管理器=隐身',null]
];
const q=x=>JSON.stringify(x);
test('Android and Windows agree on local privacy outcomes, malformed rules fail closed',()=>{
  writeFileSync(join(cwd,'Check.java'),`package me.echodot.presence;
class Check { public static void main(String[] args){
${cases.map(([name,id,mode,rules,expected],i)=>`if(!java.util.Objects.equals(AppPolicy.decide(${q(name)},${q(id)},${mode},${q(rules)}),${q(expected)}))throw new Error("case ${i}");`).join('\n')}
}}`);
  run('javac',['-encoding','UTF-8','-d','.',join(base,'android/src/AppPolicy.java'),join(base,'android/src/Beacon.java'),'Check.java']);
  run('java',['-cp','.','me.echodot.presence.Check']);
  writeFileSync(join(cwd,'check.c'),`#include "foreground.h"
#include "policy.h"
int main(void){WCHAR s[49];int hidden;
${cases.map(([name,id,mode,rules,expected],i)=>`wcscpy(s,L${q(name)}); hidden=policyDecide(s,L${q(id)},${mode},L${q(rules)});if(hidden!=${Number(expected===null)}||wcscmp(s,L${q(expected??'')}))return ${i+1};`).join('\n')}
return 0;}`);
  run('gcc',['-std=c11','-DUNICODE','-D_UNICODE','-finput-charset=UTF-8','-I'+join(base,'windows'),'check.c','-o','check.exe','-lversion','-luser32']);
  run(join(cwd,'check.exe'),[]);
  assert.equal(cases.length,17);
});
