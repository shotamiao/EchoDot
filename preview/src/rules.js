// The preview and the rule checker use the same decision for an app name.
// The trial field stays outside the saved settings and the simulated devices.
function createAppRules(devices, changeList) {
  'use strict';
  const $ = id => document.getElementById(id);
  const split = /[\n,，;；、]/u;
  const normalize = word => word.normalize('NFKC').trim().toLowerCase();
  const trial = $('test-name');
  const action = $('change-list');
  const panel = $('rule-test');
  const trigger = $('test-rule');
  const note = '按设备在线时的规则检查，试填内容不会自动保存。';
  let prefs;
  let names;
  let only;
  let field;

  function decision(key, app) {
    if (prefs.mode === 'private') return '已暂停展示状态';
    if (prefs.mode === 'online') return '仅显示在线或离线';
    if (!prefs.devices[key].visible) return '设备已隐藏';
    if (!prefs.devices[key].app) return '已关闭当前应用';
    if (!app || !normalize(app)) return '未提供应用名';
    if (names.has(normalize(app)) !== only) return only ? '不在允许名单中' : '在隐藏名单中';
    return '';
  }
  function update(next) {
    prefs = next;
    only = prefs.rule === 'only';
    field = only ? 'allowed' : 'blocked';
    names = new Set(prefs[field].split(split).map(normalize).filter(Boolean));
    $('blocked-apps').hidden = only;
    $('allowed-apps').hidden = !only;
    const help = only ? (names.size ? '只公开列出的应用名。' : '名单为空，所有应用名均隐藏。') : '名单中的应用名会被隐藏。';
    $('app-rule-help').textContent = help + '所有设备共用，按完整名称匹配，忽略英文大小写。';
    if (!panel.hidden) preview();
  }
  function proposal() {
    const name = trial.value.trim();
    if (!name) return {message: note};
    if (split.test(name)) return {message:'一次只能检查一个完整应用名，请去掉分隔符。'};
    const exists = names.has(normalize(name));
    const next = exists
      ? prefs[field].split(split).filter(x=>normalize(x) && normalize(x)!==normalize(name)).map(x=>x.trim()).join('\n')
      : [prefs[field].trimEnd(),name].filter(Boolean).join('\n');
    const limit = $(only ? 'allowed-apps' : 'blocked-apps').maxLength;
    return {next,exists,message: next.length>limit ? '已达到名单长度上限，请先精简名单。' : ''};
  }
  function preview() {
    const {message,exists} = proposal();
    const title = only ? '允许名单' : '隐藏名单';
    const results = $('test-results');
    results.replaceChildren();
    $('test-note').textContent = message || note;
    action.textContent = (exists ? '移出' : '加入') + title;
    action.disabled = Boolean(message);
    if (!trial.value.trim() || split.test(trial.value)) return;
    for (const item of devices) {
      if (item.extra && $('scene').value!=='fleet') continue;
      const reason = decision(item.key, trial.value);
      const row = document.createElement('div');
      row.id = 'check-'+item.key;
      const label = document.createElement('b');
      label.textContent = prefs.devices[item.key].name || item.name;
      const verdict = document.createElement('span');
      verdict.className = reason ? 'withheld' : 'shared';
      verdict.textContent = reason ? '隐藏 · '+reason : '显示 · '+(only ? '在允许名单中' : '不在隐藏名单中');
      row.append(label,verdict);
      results.append(row);
    }
  }
  function toggle(open, focus = true) {
    panel.hidden = !open;
    trigger.setAttribute('aria-expanded',String(open));
    trigger.querySelector('span').textContent = open ? '收起测试' : '测试应用名';
    trial.value = '';
    preview();
    if (focus) {
      const target = open ? trial : trigger;
      target.focus({preventScroll:true});
      const viewport = $('panel-body');
      if (open && panel.offsetHeight + 43 <= viewport.clientHeight) viewport.scrollTop = viewport.scrollHeight;
      else target.scrollIntoView({block:'nearest'});
    }
  }
  trigger.addEventListener('click', () => toggle(panel.hidden));
  $('close-test').addEventListener('click',()=>toggle(false));
  action.addEventListener('click',()=>{
    const {next,message} = proposal();
    if (!message) changeList(field,next);
  });
  return {
    update, preview, close:()=>toggle(false,false),
    permits:(key,app)=>decision(key,app)===''
  };
}
