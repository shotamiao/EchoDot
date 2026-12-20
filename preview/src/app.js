(() => {
  'use strict';
  const $ = id => document.getElementById(id);
  const minute = 60_000;
  const hour = 60 * minute;
  const day = 24 * hour;
  const devices = [
    {key: 'windows', css: 'pc', icon: 'pc', name: 'Windows 电脑', short: '电脑'},
    {key: 'android', css: 'phone', icon: 'mobile', name: 'Android 手机', short: '手机'}
  ];
  const pad = n => String(n).padStart(2, '0');
  // Select a display convention only. Clip and measure sessions on the UTC
  // timeline so changing the clock cannot change the selected minute or totals.
  const sampleTime = Date.UTC(2026, 5, 16, 12);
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
  const dateTime = (t, now) => (daysAgo(t, now) ? '昨天 ' : '今天 ') + clock(t);
  const elapsed = ms => {
    if (ms > 0 && ms < minute) return '不足 1 分钟';
    const minutes = Math.floor(ms / minute);
    if (minutes < 60) return minutes + ' 分钟';
    return Math.floor(minutes / 60) + ' 小时 ' + (minutes % 60) + ' 分';
  };
  const agoText = ms => {
    if (ms < minute) return '刚刚在线';
    if (ms < hour) return Math.floor(ms / minute) + ' 分钟前在线';
    return Math.floor(ms / hour) + ' 小时前在线';
  };

  // Fictional examples in the same shape as a detailed EchoDot v0.1 snapshot.
  // No credentials, requests, real app activity, or local storage are involved.
  function sample(scene) {
    if (scene === 'error') return null;
    const now = sampleTime;
    const ago = n => now - n * minute;
    const fresh = scene === 'fresh';
    const pc = ['windows', 'both', 'hidden', 'fresh'].includes(scene);
    const phone = ['android', 'both'].includes(scene);
    function device(online, last, ttl, label, pairs, tracked = 1440) {
      const expiresAt = online ? last + ttl * 1000 : null;
      const app = online && label ? label : null;
      return {online, lastSeen: last, trackedFrom: tracked === null ? null : ago(tracked),
        app, appUntil: app ? Math.min(last + 105_000, expiresAt) : null, expiresAt,
        sessions: pairs.map(([a, b]) => [ago(a), ago(b)])};
    }
    return {online: pc || phone, asOf: now, devices: {
      windows: device(pc, pc ? now - 18_000 : ago(58), 150, scene === 'hidden' ? null : 'Visual Studio Code',
        fresh ? [[22, 0]] : [[1440, 1360], [1290, 1195], [722, 521], [500, 488], [430, 285], [165, pc ? 0 : 58]],
        fresh ? 22 : 1440),
      android: fresh ? device(false, null, 900, null, [], null) :
        device(phone, phone ? now - 26_000 : ago(47), 900, '网易云音乐',
          [[1440, 1383], [1280, 1240], [1150, 1130], [760, 727], [685, 617],
           [527, 459], [374, 324], [252, 195], [138, phone ? 0 : 47]])
    }};
  }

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

  function card(info) {
    const now = snapshot.asOf;
    const d = snapshot.devices[info.key];
    const state = stateAt(d, now, now);
    const online = state === '在线';
    const app = online && d.appUntil > now ? d.app : null;
    const article = create('article', info.css);
    article.id = info.key;
    article.setAttribute('aria-label', info.name);
    const head = create('div', 'card-head');
    const badge = create('div', 'badge');
    badge.append(icon(info.icon));
    const title = create('h3', '', info.name);
    const description = create('p', 'activity');
    description.append(icon(app ? 'window' : online ? 'hide' : 'off'));
    if (app) {
      description.append('正在使用 ', create('strong', '', app));
    } else if (online) {
      description.append('仅分享在线状态');
    } else {
      description.append(state === '暂无记录' ? '等待首次连接' :
        info.offline || (d.lastSeen == null ? '当前未连接' : agoText(now - d.lastSeen)));
    }
    const status = create('span', 'state' + (online ? ' live' : ''), state);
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
    const length = latest ? elapsed(latest[1] - latest[0]) : online ? '刚刚连接' : '—';
    if (info.history) addFact(online ? '本次在线时长' : '上次在线时长', length, 'time');
    if (info.seen) addFact('最后在线', d.lastSeen == null ? '—' :
      (daysAgo(d.lastSeen, now) ? '昨天 ' : '') + clock(d.lastSeen,settings.value.seconds), 'clock');
    article.append(head);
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
  // Each device already has sorted, non-overlapping ranges. Sweep both lists
  // in one pass to calculate the amount of time covered by both.
  function totals(groups, partial) {
    const [left,right] = groups;
    let i = 0, j = 0, both = 0;
    while (i < left.length && j < right.length) {
      const [a,b] = left[i], [c,d] = right[j];
      both += Math.max(0,Math.min(b,d)-Math.max(a,c));
      if (b < d) i++;
      else j++;
    }
    const sum = groups.flat().reduce((n,[a,b])=>n+b-a,0);
    const box = create('div');
    box.id = 'totals';
    const completePair = lanes.every(info => snapshot.devices[info.key].trackedFrom != null);
    function add(label,id,result) {
      const line = create('div');
      const number = create('strong','',result);
      number.id = id;
      line.append(create('span','',label),number);
      box.append(line);
    }
    add('至少一台在线','total-any',elapsed(sum-both));
    add('两台同时在线','total-both',completePair ? elapsed(both) : '暂无记录');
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
      const track = $(info.css + '-track');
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
      $(info.css + '-duration').textContent = tracked === now ? '暂无记录' : elapsed(total);
      if (!$('periods').hidden) $('periods').append(periodList(info, rows, now));
    }
    if (!$('periods').hidden && groups.length === 2) $('periods').prepend(totals(groups,missing));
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
      return {word: info.short + state, css: state === '在线' ? info.css : 'inactive'};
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
  const laneNodes = new Map(devices.map(info=>[info.key,$(info.css+'-track').closest('.lane')]));
  // Drop fields before building cards and charts, so hidden devices cannot
  // affect counts, relative timestamps, navigation, totals or accessible text.
  function visibleSnapshot(source, visible) {
    if (!source) return null;
    const output = {asOf:source.asOf,devices:{}};
    for (const info of visible) {
      const input = source.devices[info.key];
      const app = settings.permits(info.key,input.app) ? input.app : null;
      output.devices[info.key] = {
        online:input.online, expiresAt:input.expiresAt,
        lastSeen:info.seen ? input.lastSeen : null,
        app, appUntil:app ? input.appUntil : null,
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
    for (const info of devices) {
      const lane = laneNodes.get(info.key);
      lane.querySelector('.track').replaceChildren();
      lane.querySelector('.duration').textContent = '';
      lane.remove();
      $('key-'+info.css).hidden = true;
    }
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
    const currentTime = zone + ' ' + clock(sampleTime);
    document.querySelector('.asof').textContent = currentTime;
    document.querySelector('.section-caption span').textContent = '模拟 · ' + currentTime;
    const visible = devices.filter(d => config.devices[d.key].visible).map(d=>{
      const prefs = config.devices[d.key];
      return {...d,...prefs,name:prefs.name || d.name,alias:prefs.name,history:prefs.seen && prefs.history};
    });
    if (config.order === 'android') visible.reverse();
    const privateMode = config.mode === 'private' || !visible.length;
    const summaryOnly = config.mode === 'online';
    const source = privateMode ? null : sample($('scene').value);
    const count = source ? visible.filter(d=>isOnline(source.devices[d.key],source.asOf)).length : 0;
    const details = source && !summaryOnly;
    $('quiet').hidden = !(privateMode || (source && summaryOnly));
    $('quiet-text').textContent = privateMode ? '暂未公开设备状态' : summaryOnly ? '仅展示在线状态' : '';
    $('error').hidden = privateMode || Boolean(source);
    $('device-section').hidden = !details;
    $('devices').replaceChildren();
    clearGraph();
    const awaitingFirst = source && !count && visible.every(d=>source.devices[d.key].trackedFrom == null);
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
    snapshot = details ? visibleSnapshot(source,visible) : null;
    if (!snapshot) return;
    $('devices').append(...visible.map(card));
    lanes = visible.filter(d=>d.history);
    if (!lanes.length) return;
    $('timeline').hidden = false;
    graph.classList.toggle('single',lanes.length === 1);
    for (const info of lanes) {
      graph.insertBefore(laneNodes.get(info.key),axis);
      const legend = $('key-'+info.css);
      legend.hidden = false;
      legend.parentElement.insertBefore(legend,document.querySelector('.key .gap'));
    }
    slider.setAttribute('aria-label',lanes.length === 1 ? '查看'+lanes[0].short+'的在线状态' : '对照两台设备的在线状态');
    $('hint').lastChild.textContent = lanes.length === 1 ? '，查看在线记录' : '，查看当时状态';
    if (expanded) setExpanded(true);
    drawGraph(selectedMinute);
  }
  $('scene').addEventListener('change', () => changeScene());
  $('retry').addEventListener('click', () => {
    $('scene').value = 'windows';
    changeScene();
    ($('scene').closest('label').hidden ? $('exit-guest') : $('scene')).focus();
  });
  function refresh(range, preserveSelection = false) {
    if (range) {
      hours = range;
      for (const button of rangeButtons) button.setAttribute('aria-pressed', String(Number(button.dataset.hours) === range));
    }
    changeScene(preserveSelection);
  }
  const settings = createPreviewSettings(devices,refresh,()=>refresh(settings.value.range));
  refresh(settings.value.range);
})();
