// Builds the single-file offline preview using only local sources.
import {readFileSync, writeFileSync, mkdirSync} from 'node:fs';
const tag='v'+readFileSync(new URL('../VERSION',import.meta.url),'utf8').trim();
if(!/^v\d+\.\d+$/.test(tag)) throw Error('Invalid release version.');
const read = file => readFileSync(new URL('./src/'+file,import.meta.url),'utf8').trim();
function wallpaper(name) {
  const bytes = readFileSync(new URL('./src/'+name+'.webp',import.meta.url));
  if (bytes.toString('ascii',8,12) !== 'WEBP') throw new Error('Expected a WebP wallpaper');
  return 'url("data:image/webp;base64,'+bytes.toString('base64')+'")';
}
const theme=read('theme.css')
    .replace('url(afternoon.webp)',()=>wallpaper('afternoon'))
    .replace('url(night.webp)',()=>wallpaper('night'));
const core=readFileSync(new URL('../server/lib/statistics.js',import.meta.url),'utf8')
  .split('// BEGIN AGGREGATE')[1].split('// END AGGREGATE')[0];
const aggregateDemo='function localMetrics(){const dayMs=86400000,offset=8*3600000;'+core+'\nreturn aggregate;}\nconst aggregate=localMetrics();';
const base=read('template.html').replace(/v\d+\.\d+ · 本地模拟/,tag+' · 本地模拟')
  .replace('    <!-- STATS -->',()=>read('statistics.html'))
  .replace('/* STYLE */',()=>theme+'\n'+read('settings.css')+'\n'+read('fleet.css')+'\n'+read('statistics.css'));
const html = base
  .replace('<!-- MANAGER -->',()=>read('settings.html'))
  .replace(/^[ \t]*<!-- PRIVATE ACCESS -->/m,'')
  .replace('/* PREVIEW */',()=>aggregateDemo+'\n'+['detail-fields.js','wallpaper.js','framing.js','rules.js','settings.js','demo.js','stats-demo.js','statistics.js','app.js'].map(read).join('\n'));
const outbound = [...html.matchAll(/\b(?:src|href)=["']([^"']*)/gi)]
  .map(m => m[1]).filter(value => !value.startsWith('#') && !value.startsWith('data:'));
if (outbound.length !== 1 || outbound[0] !== 'https://github.com/shotamiao/EchoDot' ||
    /\bfetch\s*\(|\b(?:XMLHttpRequest|WebSocket|sendBeacon|EventSource)\b|@import\b|url\(\s*["']?(?:https?:)?\/\//i.test(html)) {
  throw Error('Unexpected external dependency in the offline preview');
}
const output = html+'\n';
writeFileSync(new URL('./index.html',import.meta.url),output);
console.log('Standalone preview built, '+Buffer.byteLength(output)+' bytes.');

// Use the same allowlist in the local editor and the deployed service.
const validator=readFileSync(new URL('../server/lib/devices.js',import.meta.url),'utf8')
  .split('export function registry(')[0].replace(/^export /gm,'');
const editor=read('roster.html')
  .replace('/* STYLE */',()=>theme+'\n'+read('roster.css'))
  .replace('/* TOOL */',()=>validator+'\n'+read('detail-fields.js')+'\n'+read('roster.js'))+'\n';
if (!validator.includes('function deviceList(') || /\bfetch\s*\(|localStorage|env\[|\.token\b/.test(editor))
  throw Error('Unexpected data dependency in list editor');
writeFileSync(new URL('./device-list.html',import.meta.url),editor);

if (process.argv.includes('--fleet')) {
  const out=new URL('../release/'+tag+'/',import.meta.url);
  mkdirSync(out,{recursive:true});
  const demo=output.replace('value="fleet">','value="fleet" selected>');
  writeFileSync(new URL('EchoDot.html',out),demo);
  writeFileSync(new URL('DeviceList.html',out),editor);
}
if (process.argv.includes('--live')) {
  // Public client has a separate server-authorized editor. No demo data.
  const page=base.replace('<!-- MANAGER -->',()=>read('site.html'))
    .replace('</style>',()=>read('site.css')+'\n</style>')
    .replace('    <a href="https://github.com/',`    <button id="theme-open" aria-haspopup="dialog">我的主题</button>
    <button id="site-open" aria-haspopup="dialog" hidden><svg class="icon" aria-hidden="true"><use href="#i-manage"/></svg>网站管理</button>
    <a href="https://github.com/`)
    .replace('<!-- PRIVATE ACCESS -->',()=>read('access.html'))
    .replace("connect-src 'none'","connect-src 'self'")
    .replace(/<title>[^<]*<\/title>/,'<title>设备状态 · EchoDot '+tag+'</title>')
    .replace('<h1>小回</h1>','<h1>设备状态</h1>')
    .replace('<div class="sheet">','<div class="sheet guest">')
    .replace(/<button class="portrait" id="edit-profile"[^>]*>/,'<button class="portrait" id="edit-profile" disabled aria-hidden="true">')
    .replace(/<label class="switcher">[\s\S]*?<\/label>/,
      '<button id="reload" aria-label="刷新状态" title="刷新状态"><svg class="icon" aria-hidden="true"><use href="#i-refresh"/></svg></button>')
    .replace(/<button (?:id="(?:customize|manage)"|class="view-mode")[\s\S]*?<\/button>/g,'')
    .replace(/(?:模拟 · )?北京时间 20:00/g,'')
    .replace('恢复示例','重新获取')
    .replace('当前应用已隐藏','设备详情已隐藏')
    .replace('启用 JavaScript 后可预览本地模拟数据。','启用 JavaScript 后可查看设备状态。')
    .replace('<span>'+tag+' · 本地模拟</span>','<span>'+tag+' · 每 30 秒更新</span>')
    .replace('/* PREVIEW */',()=>['detail-fields.js','site.js','live.js','stats-access.js','statistics.js','app.js'].map(read).join('\n'))
    .replace(/^[ \t]+$/gm,'');
  if (/createPreviewSettings|localStorage|id="(?:manage|appearance|scene)"|网易云音乐|sampleTime|type="file"/.test(page)
      || !page.includes("connect-src 'self'") || !page.includes("fetch('/v1/devices'"))
    throw Error('Unexpected contents of live build');
  writeFileSync(new URL('../server/public/devices.html',import.meta.url),page+'\n');
  console.log('Glass status page with admin controls built in server/public/devices.html.');
}
