import {readFileSync,writeFileSync,mkdirSync} from 'node:fs';
const get=file=>readFileSync(new URL(file,import.meta.url),'utf8').trim();
const version=get('../VERSION');
if(!/^\d+\.\d+$/.test(version))throw Error('Invalid VERSION');
const suzu=readFileSync(new URL('../android/res/drawable-nodpi/echo_suzu.png',import.meta.url)).toString('base64');
const page=(demo)=>`<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; base-uri 'none'; form-action 'none'; frame-src 'none'; connect-src 'none'">
<title>小铃手帐 · EchoDot v${version}</title>
<style>${get('style.css')}\n${get('connections.css')}\n${get('mobile-chat.css')}</style></head><body>
<div id="layout"><nav><div class="brand"><img alt="" src="data:image/png;base64,${suzu}"><strong>小铃手帐</strong></div><div id="pages"></div><button id="back">返回生活空间</button></nav>
<main><header><button id="up" aria-label="返回生活空间"></button><h1></h1><div id="tools"></div></header><div id="view"></div></main></div>
<div id="shade" hidden><section role="dialog" aria-modal="true" aria-labelledby="panel-title"><div id="panel-header"><h2 id="panel-title"></h2><button id="dismiss" aria-label="关闭"></button></div><div id="panel"></div></section></div>
<div id="toast" hidden role="status"></div>
<script>'use strict';
${get(demo?'sample.js':'host.js')}
${get('journal.js')}
${get('connections.js')}
${get('model-profiles.js')}
${get('escape-string-regexp.js')}
${get('conversation-style.js')}
${get('thread-context.js')}
${get('care.js')}
${get('memory-rules.js')}
${get('memory-exchange.js')}
${get('memory-center.js')}
${get('companion.js')}
${get('model-usage.js')}
${get('life-assistant.js')}
${get('mobile-chat.js')}
${get('assistant.js')}
start();</script></body></html>`;
const live=page(false);
if(/sampleOnly|fetch\(|innerHTML|eval\(/.test(live))throw Error('Embedded studio must stay local.');
writeFileSync(new URL('../android/res/raw/studio.html',import.meta.url),live);
const dir=new URL('../release/v'+version+'/',import.meta.url);
mkdirSync(dir,{recursive:true});writeFileSync(new URL('Studio-preview.html',dir),page(true));
