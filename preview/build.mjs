// Builds the single-file offline preview using only local sources.
import {readFileSync, writeFileSync} from 'node:fs';
const read = file => readFileSync(new URL('./src/'+file,import.meta.url),'utf8').trim();
function wallpaper(name) {
  const bytes = readFileSync(new URL('./src/'+name+'.webp',import.meta.url));
  if (bytes.toString('ascii',8,12) !== 'WEBP') throw new Error('Expected a WebP wallpaper');
  return 'url("data:image/webp;base64,'+bytes.toString('base64')+'")';
}
const html = read('template.html')
  .replace('<!-- MANAGER -->',()=>read('settings.html'))
  .replace('/* STYLE */',()=>read('theme.css')
    .replace('url(afternoon.webp)',()=>wallpaper('afternoon'))
    .replace('url(night.webp)',()=>wallpaper('night')) + '\n' + read('settings.css'))
  .replace('/* PREVIEW */',()=>['wallpaper.js','framing.js','rules.js','settings.js','app.js'].map(read).join('\n'));
const outbound = [...html.matchAll(/\b(?:src|href)=["']([^"']*)/gi)]
  .map(m => m[1]).filter(value => !value.startsWith('#') && !value.startsWith('data:'));
if (outbound.length !== 1 || outbound[0] !== 'https://github.com/shotamiao/EchoDot' ||
    /\bfetch\s*\(|\b(?:XMLHttpRequest|WebSocket|sendBeacon|EventSource)\b|@import\b|url\(\s*["']?(?:https?:)?\/\//i.test(html)) {
  throw Error('Unexpected external dependency in the offline preview');
}
const output = html+'\n';
writeFileSync(new URL('./index.html',import.meta.url),output);
console.log('Standalone preview built, '+Buffer.byteLength(output)+' bytes.');
