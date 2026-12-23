(() => {
  'use strict';
  const $ = id => document.getElementById(id);
  const minute = 60_000;
  const hour = 60 * minute;
  const day = 24 * hour;
  const page=createPageSource();
  const live=page.live;
  const pad = n => String(n).padStart(2, '0');
  // Select a display convention only. Clip and measure sessions on the UTC
  // timeline so changing the clock cannot change the selected minute or totals.
  const shifted = t => {
    const zone = settings.value.zone;
    if (zone === 'visitor') return t - new Date(t).getTimezoneOffset() * minute;
    return zone === 'utc' ? t : t + 8 * hour;
  };
  const clock = (t, seconds = false) => {
    const date = new Date(shifted(t));
    return pad(date.getUTCHours()) + ':' + pad(date.getUTCMinutes()) +
      (seconds ? ':' + pad(date.getUTCSeconds()) : '');
  };
  const daysAgo = (t, now) => Math.floor(shifted(now)/day) - Math.floor(shifted(t)/day);
  const calendarDay = (t,now) => {
    if (daysAgo(t,now)<2) return daysAgo(t,now) ? '昨天 ' : '今天 ';
    const date=new Date(shifted(t));
    return date.getUTCFullYear()+'-'+pad(1+date.getUTCMonth())+'-'+pad(date.getUTCDate())+' ';
  };
  const dateTime = (t, now) => calendarDay(t,now) + clock(t);
  const elapsed = ms => {
    if (ms > 0 && ms < minute) return '不足 1 分钟';
    const minutes = Math.floor(ms / minute);
    if (minutes < 60) return minutes + ' 分钟';
    return Math.floor(minutes / 60) + ' 小时 ' + (minutes % 60) + ' 分';
  };
  const agoText = ms => {
    if (ms < minute) return '刚刚在线';
    if (ms < hour) return Math.floor(ms / minute) + ' 分钟前在线';
    if (ms >= day) return Math.floor(ms/day)+' 天前在线';
    return Math.floor(ms / hour) + ' 小时前在线';
  };


  function isOnline(device, now) {
    return device.online && (device.expiresAt == null || device.expiresAt > now);
  }
  function stateAt(device, t, now) {
    if (t === now && isOnline(device, now)) return '在线';
    if (device.trackedFrom == null || t < device.trackedFrom) return '暂无记录';
    if (t === now) return '离线';
    return device.sessions.some(([a, b]) => a <= t && t < b) ? '在线' : '离线';
  }
  function intervals(device, start, end) {
    if (device.trackedFrom == null) return [];
    return device.sessions
      .map(([a, b]) => [Math.max(a, start, device.trackedFrom), Math.min(b, end)])
      .filter(([a, b]) => b > a);
  }
  function create(tag, css, value) {
    const node = document.createElement(tag);
    if (css) node.className = css;
    if (value != null) node.textContent = value;
    return node;
  }
  function icon(id) {
    const ns = 'http://www.w3.org/2000/svg';
    const svg = document.createElementNS(ns, 'svg');
    const symbol = document.createElementNS(ns, 'use');
    svg.setAttribute('class', 'icon');
    svg.setAttribute('aria-hidden', 'true');
    symbol.setAttribute('href', '#i-' + id);
    svg.append(symbol);
    return svg;
  }

  let snapshot;
  let hours = 24;
  const slider = $('scrub');
  const needle = slider.querySelector('.needle');
  const maxMinutes = () => hours * 60;
  const windowStart = () => snapshot.asOf - hours * hour;
  const rangeButtons = [...document.querySelectorAll('[data-hours]')];
  let lanes = [];
  let changes = [];
  const highlights = [];

  function powerRow(d) {
    const row=create('div','power-row');
    const detail=d.details || {};
    const state=detail.charge || d.power?.state || 'unknown';
    if (d.power || detail.charge) {
      const percent=d.power?.percent;
      const item=create('span','power-value');
      const label={charging:'充电中',plugged:'已接电源',full:'已充满',ac:'外接电源',unknown:'',battery:detail.charge?'电池供电':''}[state];
      if (percent==null) {
        item.append(icon('plug'),label);
      } else {
        const battery=create('span','battery');
        battery.setAttribute('aria-hidden','true');
        battery.style.setProperty('--charge',percent+'%');
        if (state==='charging' || state==='full') battery.classList.add('charging');
        else if (detail.low) battery.classList.add('low');
        item.append(battery,create('strong','',percent+'%'));
        if (state==='charging') item.append(icon('bolt'));
        if (label) item.append(create('span','power-label',label));
        item.setAttribute('aria-label','设备电量 '+percent+'% '+(label || (state==='battery'?'电池供电':'')));
      }
      row.append(item);
    }
    if (detail.fast) {
      const hint=create('span','fast-note','快充（估算）');
      hint.title='根据电池实际充入的功率估算';
      row.append(hint);
    }
    if (detail.low)row.append(create('strong','low-note','低电量'));
    if (d.headset) {
      const item=create('span','audio-value');
      item.append(icon('headset'));
      if (d.headset.percent==null) {
        item.append('耳机已连接');
        item.title='耳机未提供电量';
      } else item.append('耳机 ',create('strong','',d.headset.percent+'%'));
      row.append(item);
    }
    return row;
  }

  const openCards=new Set();
  function hardware(info,d) {
    const detail=d.details??{};
    const fields=[];
    const duration=seconds=>{
      const days=Math.floor(seconds/86400),hours=Math.floor(seconds/3600)%24;
      return seconds<60?'不足 1 分钟':(days?days+' 天 ':'')+
        (hours?hours+' 小时 ':'')+Math.floor(seconds%3600/60)+' 分';
    };
    if(detail.uptime!=null)fields.push(['开机时长',duration(detail.uptime)]);
    if(detail.idle!=null)fields.push(['空闲时间',duration(detail.idle)]);
    const screen={on:'亮屏',off:'熄屏',dim:'暗屏'}[detail.screen];
    const lock=detail.locked==null?'':detail.locked?'已锁屏':'未锁屏';
    const parts=[['left','左耳'],['right','右耳'],['case','充电盒']].filter(([key])=>detail[key]!=null);
    if(!fields.length && !screen && !lock && !parts.length)return null;
    const wrap=create('details','telemetry');
    wrap.open=openCards.has(info.key);
    const summary=create('summary');
    summary.append(create('span','', '设备详情'),create('span','reading-brief',[screen,lock].filter(Boolean).join(' · ')),icon('down'));
    wrap.append(summary);
    const list=create('dl','detail-grid');
    for(const [label,text] of fields){
      const unit=create('div');
      unit.append(create('dt','',label),create('dd','',text));list.append(unit);
    }
    if(fields.length)wrap.append(list);
    if(parts.length) {
      const series=create('div','parts');
      for(const [key,label] of parts) {
        const part=create('div');
        const meter=create('span','part-level');
        meter.style.setProperty('--level',detail[key]+'%');
        meter.setAttribute('aria-hidden','true');
        part.append(create('span','',label),create('b','',detail[key]+'%'),meter);
        series.append(part);
      }
      wrap.append(series);
    }
    wrap.addEventListener('toggle',()=>{
      if(!wrap.isConnected)return;
      if(wrap.open)openCards.add(info.key);else openCards.delete(info.key);
    });
    if(!fields.length && !parts.length){
      const line=create('div','screen-status');
      line.append(create('span','','屏幕状态'),create('span','',[screen,lock].filter(Boolean).join(' · ')));
      return line;
    }
    return wrap;
  }

  function card(info) {
    const now = snapshot.asOf;
    const d = snapshot.devices[info.key];
    const state = live && !info.history && !isOnline(d,now) ? '离线' : stateAt(d, now, now);
    const online = state === '在线';
    const away=online && d.away;
    const app = online && !away && d.appUntil > now ? d.app : null;
    const article = create('article', info.css);
    article.id = live ? 'device-'+info.key : info.key;
    article.setAttribute('aria-label', info.name);
    const head = create('div', 'card-head');
    const badge = create('div', 'badge');
    badge.append(icon(info.icon));
    const title = create('h3', '', info.name);
    const description = create('p', 'activity');
    const glyph=app && (/(写代码|Visual Studio|PyCharm|Cursor)/i.test(app)?'code':
      /(音乐|Spotify)/i.test(app)?'headset':/(聊天|微信|Discord|QQ$)/i.test(app)?'chat':
      /(游戏|Steam|原神)/i.test(app)?'game':/创作|Photoshop/i.test(app)?'edit':'window');
    description.append(icon(away?'clock':glyph || (online?'hide':'off')));
    if(away)description.append('设备仍在线');
    else if (app) {
      description.append(app.startsWith('正在')?'':'正在使用 ', create('strong', '', app));
    } else if (online) {
      description.append(d.details?.locked || d.details?.screen==='off'?'应用名已隐藏':d.power || d.headset || d.details || d.lastSync ? '未分享应用名' : '仅分享在线状态');
    } else {
      description.append(state === '暂无记录' ? '等待首次连接' :
        info.offline || (d.lastSeen == null ? '当前未连接' : agoText(now - d.lastSeen)));
    }
    const status = create('span', 'state' + (online ? ' live' : ''), away?'暂离':state);
    head.append(badge, title, status, description);
    const facts = create('dl', 'facts');
    const addFact = (label, value, symbol) => {
      const group = create('div');
      const term = create('dt');
      term.append(icon(symbol), label);
      group.append(term, create('dd', '', value));
      facts.append(group);
    };
    const latest = d.sessions.at(-1);
    const length = latest ? (latest[0]===now-day?'至少 ':'')+elapsed(latest[1] - latest[0]) : online ? '刚刚连接' : '—';
    if (info.history) addFact(online ? '本次在线时长' : '上次在线时长', length, 'time');
    if (d.lastSync) addFact('最后同步',
      (daysAgo(d.lastSync,now)?calendarDay(d.lastSync,now):'')+clock(d.lastSync,settings.value.seconds),'clock');
    if (info.seen && (!online || d.lastSeen!=null) && !d.lastSync) addFact('最后在线', d.lastSeen == null ? '—' :
      (daysAgo(d.lastSeen, now) ? calendarDay(d.lastSeen,now) : '') + clock(d.lastSeen,settings.value.seconds), 'clock');
    article.append(head);
    if (online && (d.power || d.headset || d.details?.charge || d.details?.fast || d.details?.low))article.append(powerRow(d));
    if (online && d.details) {
      const more=hardware(info,d);
      if(more)article.append(more);
    }
    if (facts.childElementCount) article.append(facts);
    return article;
  }

  const axis = $('axis');
  const stamp = $('stamp');
  let ticks = [];
  let axisWidth = 0;
  let stampWidth = 0;
  // Cache bounds on layout changes. Moving the pointer only updates the labels
  // beneath the shared cursor, without measuring the text on every event.
  function placeStamp() {
    const x = position / maxMinutes() * axisWidth;
    const left = Math.max(0, Math.min(x - stampWidth / 2, axisWidth - stampWidth));
    stamp.style.left = left + 'px';
    for (const tick of ticks) {
      const covered = tick.end > left - 6 && tick.start < left + stampWidth + 6;
      tick.node.style.visibility = !stamp.hidden && covered ? 'hidden' : '';
    }
  }
  function drawAxis() {
    if (!snapshot || !lanes.length) return;
    axisWidth = axis.clientWidth;
    stampWidth = parseFloat(getComputedStyle(stamp).width);
    const count = axisWidth >= 545 ? 6 : axisWidth >= 320 && hours !== 6 ? 4 : 3;
    axis.replaceChildren();
    for (let i = 0; i <= count; i++) {
      const t = windowStart() + (hours * hour * i) / count;
      const prefix = !i && daysAgo(t, snapshot.asOf) ? '昨天 ' : '';
      const text = i === count ? '现在' : prefix + clock(t);
      const tick = create('span', '', text);
      tick.style.left = i * 100 / count + '%';
      axis.append(tick);
    }
    $('chart').style.setProperty('--tick', 100 / count + '%');
    const origin = axis.getBoundingClientRect().left;
    ticks = Array.from(axis.children, node => {
      const box = node.getBoundingClientRect();
      return {node, start: box.left - origin, end: box.right - origin};
    });
    placeStamp();
  }
  function periodList(info, rows, now) {
    const block = create('div', 'period-group ' + info.css);
    const heading = create('h3');
    heading.append(icon(info.icon), (info.alias || info.short) + '在线时段');
    block.append(heading);
    if (!rows.length) {
      const recorded = snapshot.devices[info.key].trackedFrom;
      const msg = recorded == null || recorded >= now ? '暂无记录' : '所选范围内没有在线时段';
      block.append(create('p', 'empty', msg));
      return block;
    }
    const list = create('ol');
    for (const [a, b] of rows.slice().reverse()) {
      const row = create('li', 'period-row');
      const start = daysAgo(a, now) ? '昨天 ' + clock(a) : clock(a);
      const finish = b === now && isOnline(snapshot.devices[info.key], now) ? '现在' :
        (daysAgo(a, now) && !daysAgo(b, now) ? '今天 ' : '') + clock(b);
      const button = create('button','period-link');
      const range = start + ' – ' + finish;
      button.title = '在时间轴上定位到' + dateTime(a, now);
      button.setAttribute('aria-label', (info.alias || info.short) + ' ' + range + '，' + elapsed(b-a) + '，定位到开始时间');
      button.append(create('span', '', range), create('span', '', elapsed(b - a)));
      button.addEventListener('click', () => {
        pin(Math.ceil((a - windowStart()) / minute));
        slider.focus({preventScroll:true});
        $('chart').scrollIntoView({block:'center', behavior:'instant'});
      });
      row.append(button);
      highlights.push({a,b,node:button,online:b === now && isOnline(snapshot.devices[info.key],now)});
      list.append(row);
    }
    block.append(list);
    return block;
  }
  // Sweep interval endpoints. A minute shared by 3+ devices counts once.
  function totals(groups, partial) {
    const events=groups.flat().flatMap(([a,b])=>[[a,1],[b,-1]]).sort((a,b)=>a[0]-b[0]);
    let any=0, both=0, active=0, prev=0;
    for (const [t,delta] of events) {
      if (active>0) any+=t-prev;
      if (active>=2) both+=t-prev;
      active+=delta;
      prev=t;
    }
    const box = create('div');
    box.id = 'totals';
    const completePair = lanes.filter(info=>snapshot.devices[info.key].trackedFrom!=null).length>=2;
    function add(label,id,result) {
      const line = create('div');
      const number = create('strong','',result);
      number.id = id;
      line.append(create('span','',label),number);
      box.append(line);
    }
    add('至少一台在线','total-any',elapsed(any));
    add(groups.length>2?'至少两台同时在线':'两台同时在线','total-both',completePair ? elapsed(both) : '暂无记录');
    const note = partial ? '只统计已记录的时间，未记录时段不计为离线。' : '重叠时段只算一次。点击下方时段可定位到开始时间。';
    box.append(create('p','',note));
    return box;
  }
  function drawGraph(minutesAgo = null) {
    const now = snapshot.asOf;
    const start = windowStart();
    const width = now - start;
    const percent = ms => (100 * ms / width) + '%';
    let missing = false;
    $('periods').replaceChildren();
    highlights.length = 0;
    const times = new Set();
    const groups = [];
    for (const info of lanes) {
      const d = snapshot.devices[info.key];
      const track = $(info.slot + '-track');
      track.replaceChildren();
      const tracked = Math.min(now, d.trackedFrom ?? now);
      if (tracked > start) {
        missing = true;
        const gap = create('i', 'unknown');
        gap.style.width = percent(tracked - start);
        track.append(gap);
      }
      const rows = intervals(d, start, now);
      groups.push(rows);
      const addChange = t => {
        if (t > start && t < now) times.add(Math.ceil((t-start)/minute));
      };
      addChange(tracked);
      let total = 0;
      for (const [a, b] of rows) {
        addChange(a);
        addChange(b);
        const bar = create('i', 'segment');
        highlights.push({a,b,node:bar,online:b === now && isOnline(d,now)});
        bar.style.left = percent(a - start);
        bar.style.width = percent(b - a);
        track.append(bar);
        total += b - a;
      }
      $(info.slot + '-duration').textContent = tracked === now ? '暂无记录' : elapsed(total);
      if (!$('periods').hidden) $('periods').append(periodList(info, rows, now));
    }
    if (!$('periods').hidden && groups.length >= 2) $('periods').prepend(totals(groups,missing));
    changes = [...times].sort((a,b)=>a-b);
    $('missing').hidden = !missing;
    drawAxis();
    slider.setAttribute('aria-valuemax', maxMinutes());
    if (minutesAgo != null && minutesAgo <= maxMinutes()) {
      pinned = true;
      inspect(maxMinutes() - minutesAgo);
    } else {
      resetPosition();
    }
  }

  // A mouse hover is transient. Clicking, tapping or using the keyboard pins a minute.
  let position = 0;
  let pinned = false;
  let dragging = null;
  let originX = 0;
  let originY = 0;
  function inspect(index, show = true) {
    if (!snapshot || !lanes.length) return;
    const max = maxMinutes();
    position = Math.max(0, Math.min(max, index));
    const now = snapshot.asOf;
    const t = windowStart() + position * minute;
    const at = dateTime(t, now);
    const states = lanes.map(info => {
      const state = stateAt(snapshot.devices[info.key], t, now);
      return {word: info.laneName + state, css: state === '在线' ? info.css : 'inactive'};
    });
    slider.setAttribute('aria-valuenow', position);
    slider.setAttribute('aria-valuetext', [at, ...states.map(s => s.word)].join(' · '));
    for (const item of highlights) {
      const active = show && (t === now ? item.online : item.a <= t && t < item.b);
      if (item.node.classList.contains('segment')) item.node.classList.toggle('pointed',active);
      else if (active) item.node.setAttribute('aria-current','time');
      else item.node.removeAttribute('aria-current');
    }
    $('jumps').hidden = !show || !pinned || changes.length === 0;
    if (!$('jumps').hidden) {
      $('earlier').disabled = changes[0] >= position;
      $('later').disabled = changes.at(-1) <= position;
      const here = changes.includes(position);
      $('change-label').textContent = here ? at : '跳到状态变化';
    }
    needle.hidden = !show;
    stamp.hidden = !show;
    stamp.textContent = show ? at : '';
    placeStamp();
    $('reading').hidden = !show;
    $('hint').hidden = show;
    $('reset').hidden = !show;
    if (show) {
      needle.style.left = position * 100 / max + '%';
      $('reading').replaceChildren(...states.map(s => create('span', s.css, s.word)));
    } else {
      $('reading').replaceChildren();
    }
  }
  function pin(index) {
    if (index == null || !snapshot) return;
    pinned = true;
    inspect(index);
  }
  $('earlier').addEventListener('click', () => pin(changes.findLast(t => t < position)));
  $('later').addEventListener('click', () => pin(changes.find(t => t > position)));
  function resetPosition() {
    dragging = null;
    pinned = false;
    inspect(maxMinutes(), false);
  }
  function locate(event) {
    const r = slider.getBoundingClientRect();
    const relative = Math.max(0, Math.min(1, (event.clientX - r.left) / r.width));
    const next = Math.round(maxMinutes() * relative);
    if (needle.hidden || next !== position) inspect(next);
  }
  slider.addEventListener('pointerdown', event => {
    if (event.button !== 0 || !event.isPrimary) return;
    dragging = event.pointerId;
    originX = event.clientX;
    originY = event.clientY;
    pinned = true;
    needle.hidden = true;
    slider.setPointerCapture(event.pointerId);
    locate(event);
  });
  // A rapid horizontal scrub can otherwise start a browser fling that consumes
  // the next tap. Keep vertical scrolling and two-finger zoom native.
  slider.addEventListener('touchmove', event => {
    if (dragging == null || event.touches.length !== 1 || !event.cancelable) return;
    const point = event.touches[0];
    const dx = Math.abs(point.clientX - originX);
    const dy = Math.abs(point.clientY - originY);
    if (dx > Math.max(4, dy)) event.preventDefault();
  }, {passive: false});
  slider.addEventListener('pointermove', event => {
    if (!snapshot || !event.isPrimary) return;
    if (dragging === event.pointerId || (!pinned && event.pointerType === 'mouse')) locate(event);
  });
  slider.addEventListener('pointerup', event => {
    if (dragging !== event.pointerId) return;
    locate(event);
    dragging = null;
  });
  slider.addEventListener('pointercancel', () => resetPosition());
  slider.addEventListener('pointerleave', () => { if (!pinned) resetPosition(); });
  slider.addEventListener('focus', () => {
    if (slider.matches(':focus-visible') && needle.hidden) inspect(position);
  });
  slider.addEventListener('keydown', event => {
    const step = event.shiftKey ? 60 : 1;
    const keys = {ArrowRight: step, ArrowUp: step, ArrowLeft: -step, ArrowDown: -step,
      PageUp: 60, PageDown: -60, Home: -maxMinutes(), End: maxMinutes()};
    if (event.key === 'Escape') {
      event.preventDefault();
      resetPosition();
    } else if (Object.hasOwn(keys, event.key)) {
      event.preventDefault();
      pinned = true;
      inspect(position + keys[event.key]);
    }
  });
  $('reset').addEventListener('click', () => {
    slider.focus({preventScroll: true});
    resetPosition();
  });

  function setExpanded(open) {
    $('expand').setAttribute('aria-expanded', String(open));
    $('expand').querySelector('span').textContent = open ? '收起时段' : '查看时段';
    $('periods').hidden = !open;
  }
  $('expand').addEventListener('click', () => {
    setExpanded($('periods').hidden);
    drawGraph(pinned ? maxMinutes() - position : null);
  });
  for (const button of rangeButtons) {
    button.addEventListener('click', () => {
      if (hours === Number(button.dataset.hours)) return;
      const minutesAgo = pinned ? maxMinutes() - position : null;
      hours = Number(button.dataset.hours);
      for (const b of rangeButtons) b.setAttribute('aria-pressed', String(b === button));
      drawGraph(minutesAgo);
    });
  }
  new ResizeObserver(drawAxis).observe(axis);

  const graph = $('chart');
  function makeLane(info) {
    const lane=create('div','lane '+info.css);
    const label=create('div','lane-name');
    label.title=info.laneName;
    label.append(icon(info.icon),create('span','',info.laneName));
    const track=create('div','track');
    track.id=info.slot+'-track';
    track.setAttribute('aria-hidden','true');
    const duration=create('span','duration');
    duration.id=info.slot+'-duration';
    lane.append(label,track,duration);
    return lane;
  }
  const filters=document.querySelector('.filters');
  let filter='all';
  const matches=(choice,info,source)=>choice==='all' || choice===info.css ||
      (choice==='online' && isOnline(source.devices[info.key],source.asOf));
  function renderFilters(visible,source) {
    const counts={};
    for (const [type,title] of Object.entries({all:'全部',pc:'电脑',phone:'手机',online:'在线'})) {
      const button=filters.querySelector('[data-filter="'+type+'"]');
      const count=counts[type]=visible.filter(d=>matches(type,d,source)).length;
      button.hidden=!count && (type==='pc'||type==='phone');
      button.replaceChildren(title,create('span','',count));
    }
    if (filter!=='online' && !counts[filter]) filter='all';
    for (const button of filters.querySelectorAll('button'))
      button.setAttribute('aria-pressed',String(button.dataset.filter===filter));
  }
  filters.addEventListener('click',event=>{
    const button=event.target.closest('button');
    if (!button || filter===button.dataset.filter) return;
    filter=button.dataset.filter;
    changeScene();
  });
  // Drop fields before building cards and charts, so hidden devices cannot
  // affect counts, relative timestamps, navigation, totals or accessible text.
  function visibleSnapshot(source, visible) {
    if (!source) return null;
    const output = {asOf:source.asOf,devices:{}};
    for (const info of visible) {
      const input = source.devices[info.key];
      const fresh=input.online && input.powerUntil>source.asOf;
      const details=fresh?publicFields(input.details,info.css==='phone',info):null;
      const app = !input.away && !input.details?.locked && input.details?.screen!=='off' && settings.permits(info.key,input.app) ? input.app : null;
      output.devices[info.key] = {
        online:input.online, away:fresh && input.away, expiresAt:input.expiresAt,
        lastSeen:info.seen && !(input.lastSync && input.online) ? input.lastSeen : null,
        lastSync:info.sync===false?null:input.lastSync,details,
        app, appUntil:app ? input.appUntil : null,
        power:info.power && fresh && input.power ? (info.charge===false ?
          input.power.percent==null?null:{percent:input.power.percent,state:'unknown'} : input.power) : null,
        headset:info.headset && input.powerUntil>source.asOf ? input.headset : null,
        trackedFrom:info.history ? input.trackedFrom :
          input.trackedFrom == null ? null : source.asOf,
        sessions:info.history ? input.sessions : []
      };
    }
    return output;
  }
  function clearGraph() {
    dragging = null;
    pinned = false;
    changes = [];
    highlights.length = 0;
    lanes = [];
    setExpanded(false);
    for (const id of ['periods','reading','axis']) $(id).replaceChildren();
    for (const node of graph.querySelectorAll('.lane')) node.remove();
    $('key-pc').hidden=$('key-phone').hidden=true;
    needle.replaceChildren();
    ticks = [];
    needle.hidden = stamp.hidden = $('reading').hidden = $('reset').hidden = $('jumps').hidden = true;
    $('change-label').textContent = '';
    stamp.textContent = '';
    slider.removeAttribute('aria-valuetext');
    slider.setAttribute('aria-label','查看在线状态');
    slider.setAttribute('aria-valuenow',0);
    $('timeline').hidden = true;
  }
  function changeScene(preserveSelection = false) {
    const config = settings.value;
    const selectedMinute = preserveSelection && pinned ? maxMinutes()-position : null;
    const expanded = preserveSelection && !$('periods').hidden;
    const zone = {beijing:'北京时间',visitor:'当地时间',utc:'UTC'}[config.zone];
    const {scene,roster,snapshot:sourceData}=page;
    const currentTime=page.time ? zone+' '+clock(page.time) : '';
    document.querySelector('.asof').textContent = currentTime;
    document.querySelector('.section-caption span').textContent = (live?'':'模拟 · ') + currentTime;
    document.body.classList.toggle('fleet-scene',scene==='fleet');
    const visible = roster.filter(d => live || config.devices[d.key].visible).map(d=>{
      const prefs = live ? d : config.devices[d.key];
      const name=prefs.name || d.name;
      const laneName=live || scene==='fleet' ? name : d.short;
      return {...d,...prefs,name,laneName,alias:prefs.name,history:prefs.seen && prefs.history};
    });
    if (config.order === 'android') visible.sort((a,b)=>Number(a.css==='pc')-Number(b.css==='pc'));
    const privateMode = config.mode === 'private' || (!live && !visible.length);
    const summaryOnly = config.mode === 'online';
    const source = privateMode ? null : sourceData;
    const count = live && source && summaryOnly ? Number(source.online) : source ? visible.filter(d=>isOnline(source.devices[d.key],source.asOf)).length : 0;
    const details = source && !summaryOnly;
    const multiple=Boolean(details && visible.length>2);
    document.querySelector('.sheet').classList.toggle('fleet',multiple);
    filters.hidden=!multiple;
    if (!multiple) filter='all';
    if (multiple) renderFilters(visible,source);
    else for (const button of filters.querySelectorAll('button')) button.replaceChildren();
    $('filter-empty').hidden=true;
    $('quiet').hidden = !(privateMode || (source && summaryOnly));
    $('quiet-text').textContent = privateMode ? '暂未公开设备状态' : summaryOnly ? '仅展示在线状态' : '';
    $('error').hidden = privateMode || Boolean(source);
    $('device-section').hidden = !details;
    $('devices').replaceChildren();
    clearGraph();
    const awaitingFirst = source && !count && visible.length>0 && visible.every(d=>(!live || d.history) && source.devices[d.key].trackedFrom == null);
    let summary;
    if (privateMode) summary = '状态未公开';
    else if (!source) summary = '状态未知';
    else if (awaitingFirst) summary = summaryOnly ? '状态未知' : '等待首次连接';
    else if (summaryOnly) summary = count ? '在线' : '离线';
    else summary = count ? count + ' 台设备在线' : '全部设备离线';
    $('overview').textContent = summary;
    $('edit-profile').classList.toggle('live', count > 0);
    $('edit-profile').querySelector('i').hidden = !source || awaitingFirst;
    document.querySelector('#quiet use').setAttribute('href',privateMode?'#i-hide':'#i-eye');
    const shown=details ? visible.filter(info=>matches(filter,info,source)) : [];
    snapshot = details ? visibleSnapshot(source,shown) : null;
    statistics.show(live ? Boolean(sourceData) : Boolean(details && !document.getElementById('enter-guest')?.hidden),visible,source);
    if (!snapshot) return;
    $('filter-empty').hidden=shown.length!==0;
    $('devices').append(...shown.map(card));
    lanes = shown.filter(d=>d.history);
    if (!lanes.length) return;
    $('timeline').hidden = false;
    graph.classList.toggle('single',lanes.length === 1);
    graph.classList.toggle('named',Boolean(live || scene==='fleet'));
    const seen=new Set();
    for (const info of lanes) {
      graph.insertBefore(makeLane(info),axis);
      const mark=create('i');
      mark.style.setProperty('--index',needle.childElementCount);
      needle.append(mark);
      if (seen.has(info.css)) continue;
      seen.add(info.css);
      const legend = $('key-'+info.css);
      legend.hidden = false;
      legend.parentElement.insertBefore(legend,document.querySelector('.key .gap'));
    }
    slider.setAttribute('aria-label',lanes.length===1 ? '查看'+lanes[0].laneName+'的在线状态'
      : '对照'+(lanes.length===2 ? '两' : lanes.length)+'台设备的在线状态');
    $('hint').lastChild.textContent = lanes.length === 1 ? '，查看在线记录' : '，查看当时状态';
    if (expanded) setExpanded(true);
    drawGraph(selectedMinute);
  }
  function refresh(range, preserveSelection = false) {
    if (range) {
      hours = range;
      for (const button of rangeButtons) button.setAttribute('aria-pressed', String(Number(button.dataset.hours) === range));
    }
    changeScene(preserveSelection);
  }
  const statistics=createStatistics(page);
  const settings=page.configure(refresh);
  page.start(settings,()=>{filter='all';changeScene();},()=>refresh(null,true));
  if (!live) refresh(settings.value.range);
})();
