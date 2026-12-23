import {readFileSync,writeFileSync,mkdirSync} from 'node:fs';
import {paths,i,brand,field,hw} from './art.mjs';
const url=f=>new URL(f,import.meta.url),get=f=>readFileSync(url(f),'utf8');
const picture=readFileSync(url('../../android/res/drawable-nodpi/echo_suzu.png')).toString('base64');
const iconTemplates=Object.keys(paths).map(n=>`<template id="i-${n}">${i(n)}</template>`).join('');
const html=`<!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'none';script-src 'unsafe-inline';style-src 'unsafe-inline';img-src data:;base-uri 'none';form-action 'none';connect-src 'none'">
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>${get('base.css')}\n${get('controls.css')}\n${get('../../studio/connections.css')}</style></head>
<body class="win dash">
${iconTemplates}<template id="pc">${hw(false)}</template>
<template id="avatar"><img src="data:image/png;base64,${picture}" alt="小铃"></template>
<div class="shell"><div class="rail">${brand}<nav></nav><div class="space"></div><button class="theme"></button><div class="user"><b>${i('lock',17)}</b><div>本机空间<small id="sync"></small></div></div></div>
<main id="home"><div class="welcome">${field()}<div><span id="date"></span><h1 id="hello"></h1><p id="summary"></p></div><button id="quick" class="action">${i('pen',17)}快速记录</button></div>
<div class="grid"><div class="left">
<section><div class="title"><h2>今日待办</h2><div class="progress grow"><span><u></u></span><b id="count"></b></div><button id="new" class="add">${i('plus',18)}新建待办</button></div><div id="tasks"></div><button id="older" hidden></button></section>
<section><div class="title"><h2 class="grow">今日日程</h2><button id="newEvent">添加日程</button><button data-route="journal">查看日历</button></div><div id="agenda"></div></section>
<section><div class="title"><h2 class="grow">今天的记录</h2><button data-route="life">全部记录</button></div><div id="notesToday"></div></section>
</div><div class="right">
<section><div class="title"><h2 class="grow">我的设备</h2><button data-route="devices">设备详情 ${i('arrow',15)}</button></div><div id="device"></div><div id="fleet"></div><div class="fleet-tools"><button id="fleetOpen" class="link">多设备同步</button><button data-route="peers" class="sync">旧版互联</button></div></section>
<section><div class="title"><h2 class="grow">联网时长</h2><small>近 7 天</small></div><div id="chart"></div><small class="note">仅统计本机联网时间，按北京时间分日。缺失用「—」表示。</small></section>
</div></div></main>
<main id="companion" hidden></main></div>
<dialog aria-labelledby="modalTitle"></dialog><div id="notice" role="status" hidden></div>
<script>'use strict';
${get('../../studio/host.js').replace('if(!job)return;', "if(!job)return; if(status==='part'){receivePart(id,lines[0]);return;}")}
${get('today.js')}
${get('fleet.js')}
${get('../../studio/connections.js')}
${get('../../studio/model-profiles.js')}
${get('life-assistant.js')}
${get('companion.js')}
startHome();
</script></body></html>`;
if(/innerHTML|fetch\(|eval\(|阿澄/.test(html)||Buffer.byteLength(html)>1500000)throw Error('Unexpected dashboard content');
mkdirSync(url('../../.build/'),{recursive:true});
writeFileSync(url('../../.build/dashboard.html'),html);
