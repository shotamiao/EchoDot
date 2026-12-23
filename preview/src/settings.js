// Local preview controls. The saved object is an allowlist of preferences,
// separate from the device snapshot, image URLs, demo state and guest view.
function createPreviewSettings(types, onChange, onGuest) {
  'use strict';
  const $ = id => document.getElementById(id);
  const dialog = $('appearance');
  const sheet = document.querySelector('.sheet');
  const wallpaper = document.querySelector('.wallpaper');
  const updatePalette = createWallpaperPalette(wallpaper,$('color-info'));
  const key = 'EchoDot.preview.preferences.1';
  const media = matchMedia('(prefers-color-scheme: dark)');
  const defaults = () => ({
    version: 1, name: '小回', bio: '', range: 24, zone: 'beijing', seconds: true,
    order: 'windows', mode: 'details', rule: 'hide', blocked: '', allowed: '',
    scheme: 'system', palette: 'coast', transparency: 55, blur: 10,
    devices: Object.fromEntries(types.map(({key,css}) => [key,
      { name: '', offline: '', visible: true, app: true, seen: true, history: true, power:true, headset:true,
        ...Object.fromEntries(fieldsFor(css==='phone').map(([name])=>[name,true])) }]))
  });
  const check = valid => { if (!valid) throw new Error('Invalid settings'); };
  const valueOf = (obj, allowed) => {
    check(allowed.includes(obj));
    return obj;
  };
  const cleanText = text => text.replace(/[\u0000-\u0008\u000b-\u001f\u007f\u202a-\u202e\u2066-\u2069]/gu,'');
  function safeText(text, max, multiline = false) {
    check(typeof text === 'string' && text.length <= max && cleanText(text) === text);
    check(multiline || !text.includes('\n'));
    return text;
  }
  // The shareable theme format deliberately has a small, fixed field list.
  // Keep it separate when loading too, even if a file includes extra fields.
  function themeFields(raw) {
    check(Number.isInteger(raw.transparency) && raw.transparency >= 15 &&
          raw.transparency <= 85 && raw.transparency % 5 === 0);
    check(Number.isInteger(raw.blur) && raw.blur >= 0 && raw.blur <= 32);
    return {
      scheme:valueOf(raw.scheme,['system','light','dark']),
      palette:valueOf(raw.palette,['coast','pine','iris','wallpaper']),
      transparency:raw.transparency, blur:raw.blur
    };
  }
  function validate(raw) {
    const valid = defaults();
    check(raw?.version === 1 && raw.kind === undefined && raw.devices);
    valid.name = safeText(raw.name, 20).trim() || valid.name;
    valid.bio = safeText(raw.bio, 56).trim();
    valid.blocked = safeText(raw.blocked, 640, true);
    // Older preview exports only had a list of hidden apps.
    if (raw.rule !== undefined || raw.allowed !== undefined) {
      valid.rule = valueOf(raw.rule,['hide','only']);
      valid.allowed = safeText(raw.allowed, 640, true);
    }
    valid.range = valueOf(raw.range, [6,12,24]);
    if (raw.zone !== undefined) valid.zone = valueOf(raw.zone,['beijing','visitor','utc']);
    if (raw.seconds !== undefined) valid.seconds = valueOf(raw.seconds,[true,false]);
    valid.mode = valueOf(raw.mode, ['details','online','private']);
    Object.assign(valid,themeFields(raw));
    valid.order = valueOf(raw.order, ['windows','android']);
    for (const {key,extra} of types) {
      const d = raw.devices[key];
      if (extra && d===undefined) continue;
      check(d);
      valid.devices[key].name = safeText(d.name,16).trim();
      if (d.offline !== undefined) valid.devices[key].offline = safeText(d.offline,32).trim();
      for (const prop of ['visible','app','seen','history']) {
        valid.devices[key][prop] = valueOf(d[prop], [true,false]);
      }
      for (const prop of ['power','headset',...statusFields.map(([k])=>k)]) {
        if(!Object.hasOwn(valid.devices[key],prop))continue;
        if (d[prop]!==undefined) valid.devices[key][prop]=valueOf(d[prop],[true,false]);
      }
    }
    return valid;
  }
  const feedback = (id, message = '') => {
    $(id).textContent = message;
    $(id).hidden = !message;
  };
  let value = defaults();
  let remember = false;
  let stored = false;
  let guestScheme = null;
  const storageLabel = dialog.querySelector(':scope > .settings-heading .preview-only');
  function storageState(failed = false) {
    storageLabel.textContent = '本地预览' + (failed ? ' · 保存失败' : remember ? ' · 自动保存' : '');
    storageLabel.classList.toggle('failed',failed);
  }
  try {
    const saved = localStorage.getItem(key);
    if (saved !== null) {
      stored = true;
      value = validate(JSON.parse(saved));
      remember = true;
    }
  } catch {
    feedback('store-status','未能读取本机配置。已打开默认示例，仍可导入或导出配置。');
  }
  storageState();
  function save() {
    if (!remember) return;
    try {
      localStorage.setItem(key, JSON.stringify(value));
      stored = true;
      storageState();
      feedback('store-status','已保存在此浏览器。');
    } catch {
      // Never imply an older saved copy went away after a failed write.
      remember = $('remember').checked = stored;
      storageState(true);
      feedback('store-status',stored
        ? '浏览器无法保存更改，旧配置仍在。关闭记住设置可清除旧配置。'
        : '浏览器无法保存新设置，请使用导出配置。');
    }
  }
  function forget() {
    try {
      localStorage.removeItem(key);
      stored = false;
      storageState();
      feedback('store-status','已清除浏览器中记住的设置。');
      return true;
    } catch {
      feedback('store-status','此浏览器拒绝清除设置，请在浏览器中清除此页面的数据。');
      return false;
    }
  }
  const fields = [['app','当前应用'],['seen','最后在线'],['history','时间轴与时长'],['power','设备电量'],['headset','耳机状态']];
  for (const info of types) {
    // Only built-in demo device descriptors are used as markup. Edited names
    // are written as plain input values and text nodes throughout the preview.
    const id = info.key;
    const block = document.createElement('fieldset');
    if (info.extra) {
      block.dataset.extra='true';
      const label=document.createElement('label');
      const field=document.createElement('input');
      label.className='field';
      label.textContent=info.short+'离线时';
      field.id=id+'-offline';
      label.htmlFor=field.id;
      field.type='text';
      field.maxLength=32;
      field.autocomplete='off';
      field.placeholder='留空显示最后在线时间';
      label.dataset.extra=field.dataset.extra='true';
      $('offline-options').append(label,field);
    }
    block.className = 'device-editor ' + info.css;
    block.setAttribute('aria-label',info.name);
    block.innerHTML = '<div class="device-toggle"><svg class="icon" aria-hidden="true"><use href="#i-'+info.icon+'"/></svg>' +
      '<b>'+info.name+'</b><label class="toggle-row">展示<input id="'+id+'-visible" aria-label="展示'+info.name+'" type="checkbox"></label></div>' +
      '<input maxlength="16" aria-label="'+info.short+'别名" placeholder="别名（默认 '+info.name+'）" type="text" id="'+id+'-name" autocomplete="off">' +
      '<div class="device-options">'+fields.map(([prop,label])=>
        '<label><input type="checkbox" aria-label="'+info.short+label+'" id="'+id+'-'+prop+'">'+label+'</label>').join('')+'</div>';
    const extra=document.createElement('details');
    extra.id=id+'-extra';
    extra.className='extra-fields';
    extra.innerHTML='<summary>设备详情与提醒</summary><div class="device-options">'+
      fieldsFor(info.css==='phone').map(([prop,label])=>
        '<label><input type="checkbox" aria-label="'+info.short+label+'" id="'+id+'-'+prop+'">'+label+'</label>').join('')+'</div>';
    block.append(extra);
    $('device-editors').append(block);
  }

  function radio(name, checkedValue) {
    for (const button of dialog.querySelectorAll('input[name="'+name+'"]')) {
      button.checked = button.value === checkedValue;
    }
  }
  const selected = name => dialog.querySelector('input[name="'+name+'"]:checked').value;
  function fillForm() {
    $('profile-name').value = value.name;
    $('profile-bio').value = value.bio;
    $('default-range').value = String(value.range);
    $('display-zone').value = value.zone;
    $('show-seconds').checked = value.seconds;
    $('phone-first').checked = value.order === 'android';
    $('remember').checked = remember;
    $('blocked-apps').value = value.blocked;
    $('allowed-apps').value = value.allowed;
    $('transparency').value = value.transparency;
    $('frost').value = value.blur;
    radio('scheme',value.scheme);
    radio('palette',value.palette);
    radio('sharing',value.mode);
    radio('rule',value.rule);
    for (const {key} of types) {
      for (const [field, val] of Object.entries(value.devices[key])) {
        const el = $(key+'-'+field);
        if (el.type === 'text') el.value = val;
        else el.checked = val;
      }
    }
  }
  function readForm() {
    const updated = defaults();
    updated.name = $('profile-name').value;
    updated.bio = $('profile-bio').value;
    updated.blocked = $('blocked-apps').value;
    updated.allowed = $('allowed-apps').value;
    updated.range = Number($('default-range').value);
    updated.zone = $('display-zone').value;
    updated.seconds = $('show-seconds').checked;
    updated.transparency = $('transparency').valueAsNumber;
    updated.blur = $('frost').valueAsNumber;
    updated.scheme = selected('scheme');
    updated.palette = selected('palette');
    updated.mode = selected('sharing');
    updated.rule = selected('rule');
    updated.order = $('phone-first').checked ? 'android' : 'windows';
    for (const {key} of types) {
      for (const field of Object.keys(updated.devices[key])) {
        const el = $(key+'-'+field);
        // A disabled checkbox shows the effective state. Keep the user's
        // underlying preference when several switches are turned off in turn.
        updated.devices[key][field] = el.disabled ? value.devices[key][field]
          : el.type === 'text' ? el.value : el.checked;
      }
    }
    return validate(updated);
  }
  const rules = createAppRules(types,(field,next) => {
    const update = validate({...value,[field]:next});
    apply(update,true);
  });
  function setStyle() {
    const scheme = guestScheme ?? value.scheme;
    const dark = scheme === 'system' ? media.matches : scheme === 'dark';
    const root = document.documentElement;
    root.dataset.theme = dark ? 'dark' : 'light';
    root.dataset.palette = value.palette;
    updatePalette();
    const label = dark ? '切换到浅色模式' : '切换到深色模式';
    $('theme').title = label;
    $('theme').setAttribute('aria-label', label);
    $('theme').querySelector('use').setAttribute('href',dark ? '#i-day' : '#i-night');
    setGlass();
  }
  function setGlass() {
    const percent = value.transparency, blur = value.blur;
    sheet.style.setProperty('--opacity',(100 - percent) / 100);
    sheet.style.setProperty('--blur',blur + 'px');
    sheet.classList.toggle('clear',percent > 65 || blur < 4);
    sheet.style.setProperty('--clarity',Math.max(0, 1 - blur/6));
    $('transparency-value').value = percent + '%';
    $('frost-value').value = blur + ' px';
    $('transparency').setAttribute('aria-valuetext',percent + '%');
    $('frost').setAttribute('aria-valuetext',blur + ' 像素');
  }
  function syncDeviceFields() {
    $('privacy-override').hidden = value.mode === 'details';
    $('privacy-rule').textContent = value.mode === 'private' ? '已暂停展示状态' : '当前仅显示在线或离线';
    const custom = types.filter(d=>(!d.extra || $('scene').value==='fleet') && value.devices[d.key].offline).length;
    $('offline-count').textContent = custom ? custom+' 台已设置' : '默认';
    for (const {key} of types) {
      const device = value.devices[key];
      for (const [field] of [...fields,...statusFields]) {
        if(!Object.hasOwn(device,field))continue;
        const el = $(key+'-'+field);
        el.disabled = !device.visible || (field === 'history' && !device.seen);
        el.checked = !el.disabled && device[field];
      }
    }
  }
  function sync() {
    rules.update(value);
    document.title = value.name + '的状态 · EchoDot v0.10 多设备预览';
    document.querySelector('h1').textContent = value.name;
    $('bio').textContent = value.bio;
    $('bio').hidden = !value.bio;
    syncDeviceFields();
    setStyle();
  }
  function apply(next, refill = false, reason = 'data') {
    const prev = value;
    value = next;
    if (refill) fillForm();
    sync();
    save();
    if (value.range !== prev.range || reason === 'reset') onChange(value.range);
    else if (prev.zone !== value.zone || prev.seconds !== value.seconds) onChange(null,true);
    else if (reason === 'data') onChange();
  }
  media.addEventListener('change', () => { if ((guestScheme ?? value.scheme) === 'system') setStyle(); });
  $('theme').addEventListener('click', () => {
    const next = document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark';
    if (guestScheme !== null) {
      guestScheme = next;
      setStyle();
      return;
    }
    value.scheme = next;
    radio('scheme',value.scheme);
    setStyle();
    save();
  });
  function updateForm(e) {
    const el = e.target;
    if (el.type === 'file' || el.id === 'remember' || el.id === 'frame-zoom' || e.isComposing) return;
    if (el.type === 'range') {
      value[el.id === 'transparency' ? 'transparency' : 'blur'] = el.valueAsNumber;
      setGlass();
      return;
    }
    let message = '';
    if (el.type === 'text' || el.type === 'textarea') {
      const cleaned = cleanText(el.value);
      if (cleaned !== el.value) {
        el.value = cleaned;
        message = '已移除不支持的隐藏字符。';
      }
    }
    if (el.id === 'test-name') {
      rules.preview();
      feedback('form-status',message);
      return;
    }
    let next;
    try {
      next = readForm();
    } catch {
      fillForm();
      syncDeviceFields();
      feedback('form-status','无法应用该设置，已恢复原值。');
      return;
    }
    const scope = el.closest('[role=tabpanel]').id;
    const reason = ['panel-theme','panel-profile'].includes(scope) ? 'visual' : 'data';
    apply(next,false,reason);
    feedback('form-status',message);
  }
  dialog.addEventListener('input',updateForm);
  dialog.addEventListener('compositionend',updateForm);
  for (const range of dialog.querySelectorAll('#panel-theme input[type=range]')) range.addEventListener('change',save);
  $('remember').addEventListener('change', () => {
    remember = $('remember').checked;
    if (remember) save();
    else if (!forget()) remember = $('remember').checked = true;
  });
  const pictures = {};
  const framing = createFraming(dialog);
  function imagePicker(id, trigger, reset, error, targets) {
    let active = null;
    let request = 0;
    const input = $(id);
    const frame = framing.register(targets[0],targets[1],id==='avatar-file'?'avatar':'wallpaper');
    function change(url,img) {
      if (active) URL.revokeObjectURL(active);
      active = url;
      for (const node of targets) {
        node.style.backgroundImage = url ? 'url("'+url+'")' : '';
        node.classList.toggle('custom',Boolean(url));
      }
      frame(img);
      if (targets.includes(wallpaper)) updatePalette();
    }
    $(trigger).addEventListener('click', () => input.click());
    input.addEventListener('change', async () => {
      const file = input.files[0];
      if (!file) return;
      input.value = '';
      const ticket = ++request;
      feedback(error);
      const url = URL.createObjectURL(file);
      try {
        if (!input.accept.split(',').includes(file.type)) throw Error();
        const img = new Image();
        img.src = url;
        await img.decode();
        if (ticket !== request) URL.revokeObjectURL(url);
        else change(url,img);
      } catch {
        URL.revokeObjectURL(url);
        if (ticket === request) feedback(error,'无法打开图片，请试试 JPG、PNG、WebP 或 AVIF。');
      }
    });
    const clear = () => {
      request++;
      change(null);
      feedback(error);
    };
    $(reset).addEventListener('click',clear);
    return clear;
  }
  pictures.avatar = imagePicker('avatar-file','choose-avatar','reset-avatar','avatar-error',[$('edit-profile'),$('avatar-sample')]);
  pictures.wallpaper = imagePicker('wallpaper-file','choose-image','reset-image','picture-error',[wallpaper,$('wallpaper-sample')]);

  let importValue;
  let importRequest = 0;
  function dismissImport() {
    importRequest++;
    $('import-check').hidden = true;
    importValue = null;
  }
  function downloadConfig(filename,config) {
    const blob = new Blob([JSON.stringify(config,null,2)+'\n'],{type:'application/json'});
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.download = filename;
    link.href = url;
    link.click();
    setTimeout(() => URL.revokeObjectURL(url), 2000);
  }
  $('export-settings').addEventListener('click',()=>downloadConfig('EchoDot-settings.json',value));
  $('export-theme').addEventListener('click',()=>downloadConfig('EchoDot-theme.json',
    {version:1,kind:'theme',...themeFields(value)}));
  $('import-settings').addEventListener('click', () => $('config-file').click());
  $('config-file').addEventListener('change', async () => {
    const file = $('config-file').files[0];
    if (!file) return;
    $('config-file').value = '';
    dismissImport();
    $('confirm-reset').hidden = true;
    const ticket = importRequest;
    feedback('file-status');
    try {
      check(file.size <= 32768);
      const raw = JSON.parse(await file.text());
      if (ticket !== importRequest) return;
      check(raw?.version===1);
      if (raw.kind==='theme') {
        const theme = themeFields(raw);
        importValue = {theme};
        const palette = {coast:'海岸',pine:'松林',iris:'鸢尾',wallpaper:'从壁纸取色'}[theme.palette];
        const scheme = {system:'跟随系统',dark:'夜间',light:'日间'}[theme.scheme];
        $('import-summary').textContent = '仅更新外观。'+scheme+'，'+palette+'，透明度 '+theme.transparency+'%，模糊 '+theme.blur+' 像素。保留资料、图片和隐私设置。';
      } else {
        const candidate = validate(raw);
        importValue = {config:candidate};
        const label = {details:'按设备展示',online:'只展示在线或离线',private:'暂停展示'}[candidate.mode];
        const count = types.filter(({key,extra})=>(!extra || $('scene').value==='fleet') && candidate.devices[key].visible).length;
        const rule = candidate.rule === 'only' ? '只显示名单内的应用' : '隐藏名单内的应用';
        $('import-summary').textContent = '将使用「'+candidate.name+'」的完整配置，'+label+'，启用 '+count+' 台设备。'+rule+'。应用后会替换当前设置，保留本次选择的图片。';
      }
      $('import-check').hidden = false;
      $('cancel-import').focus({preventScroll:true});
      $('import-check').scrollIntoView({block:'nearest'});
    } catch {
      if (ticket === importRequest) feedback('file-status','无法读取此文件，请选择从 EchoDot 导出的有效配置。原设置已保留。');
    }
  });
  $('accept-import').addEventListener('click', () => {
    if (!importValue) return;
    const {theme,config} = importValue;
    if (theme) apply({...value,...theme},true,'visual');
    else apply(config,true,'reset');
    dismissImport();
    feedback('file-status',theme ? '已更新外观，其他设置保持不变。' : '已应用完整配置。');
    $('import-settings').focus();
  });
  $('cancel-import').addEventListener('click', () => { dismissImport(); $('import-settings').focus(); });
  $('reset-all').addEventListener('click', () => {
    dismissImport();
    feedback('file-status');
    $('confirm-reset').hidden = false;
    $('cancel-reset').focus({preventScroll:true});
    $('confirm-reset').scrollIntoView({block:'nearest'});
  });
  $('cancel-reset').addEventListener('click', () => {
    $('confirm-reset').hidden = true;
    $('reset-all').focus();
  });
  $('accept-reset').addEventListener('click', () => {
    if (stored && !forget()) return;
    remember = false;
    storageState();
    pictures.avatar();
    pictures.wallpaper();
    apply(defaults(),true,'reset');
    feedback('store-status','已重置，刷新后使用默认示例。');
    $('confirm-reset').hidden = true;
    $('reset-all').focus();
  });

  let currentTab = 'devices';
  $('offline-options').addEventListener('toggle',e=>{
    if (e.target.open) e.target.scrollIntoView({block:'nearest'});
  });
  const tabs = [...dialog.querySelectorAll('[role=tab]')];
  const panel = $('panel-body');
  new ResizeObserver(() => {
    const focused = document.activeElement;
    if (!dialog.open || !panel.contains(focused)) return;
    const item = focused.closest('#confirm-reset,#import-check') || focused;
    const target = item.offsetHeight <= panel.clientHeight ? item : focused;
    target.scrollIntoView({block:'nearest'});
  }).observe(panel);
  function showTab(name, focus = true) {
    currentTab = name;
    if (name !== 'privacy') rules.close();
    if (name !== 'devices') $('offline-options').open = false;
    for (const tab of tabs) {
      const selected = tab.id === 'tab-'+name;
      tab.setAttribute('aria-selected',String(selected));
      tab.tabIndex = selected ? 0 : -1;
      $(tab.getAttribute('aria-controls')).hidden = !selected;
    }
    $('panel-body').scrollTop = 0;
    $('defaults').hidden = name === 'local';
    if (name !== 'local') {
      dismissImport();
      $('confirm-reset').hidden = true;
    }
    if (focus) $('tab-'+name).focus({preventScroll:true});
  }
  for (const [i,tab] of tabs.entries()) {
    tab.addEventListener('click', () => showTab(tab.id.slice(4)));
    tab.addEventListener('keydown', e => {
      const dest = {ArrowRight:i+1,ArrowLeft:i-1,Home:0,End:tabs.length-1};
      if (!Object.hasOwn(dest,e.key)) return;
      e.preventDefault();
      showTab(tabs[(dest[e.key]+tabs.length)%tabs.length].id.slice(4));
    });
  }
  function open(tab) {
    fillForm();
    syncDeviceFields();
    showTab(tab,false);
    dialog.showModal();
    $('tab-'+tab).focus({preventScroll:true});
  }
  $('edit-profile').addEventListener('click', () => open('profile'));
  $('privacy-link').addEventListener('click', () => showTab('privacy'));
  $('manage').addEventListener('click', () => open('devices'));
  $('customize').addEventListener('click', () => open('theme'));
  $('done').addEventListener('click', () => dialog.close());
  $('close-settings').addEventListener('click', () => dialog.close());
  dialog.addEventListener('close', () => {
    framing.cancel();
    dismissImport();
    rules.close();
    $('offline-options').open = false;
    $('confirm-reset').hidden = true;
    feedback('form-status');
  });
  dialog.addEventListener('click',e => {
    if (e.target !== dialog) return;
    const r = dialog.getBoundingClientRect();
    if (e.clientX < r.left || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom) {
      if (!framing.cancel()) dialog.close();
    }
  });
  $('defaults').addEventListener('click', () => {
    const source = defaults();
    const update = {...value};
    const keys = {
      profile:['name','bio','range','zone','seconds'],devices:['order','devices'],privacy:['mode','rule','blocked','allowed'],
      theme:['scheme','palette','transparency','blur']
    }[currentTab];
    if (!keys) return;
    for (const field of keys) update[field] = source[field];
    if (currentTab === 'theme') pictures.wallpaper();
    if (currentTab === 'profile') pictures.avatar();
    apply(update,true,currentTab === 'theme' ? 'visual' : 'data');
    feedback('form-status');
  });
  function guest(enabled) {
    if (dialog.open) dialog.close();
    guestScheme = enabled ? value.scheme : null;
    setStyle();
    sheet.classList.toggle('guest',enabled);
    for (const el of [$('manage'),$('customize'),$('enter-guest'),document.querySelector('.switcher')]) el.hidden = enabled;
    $('exit-guest').hidden = !enabled;
    $('edit-profile').disabled = enabled;
    $('edit-profile').title = enabled ? '' : '编辑个人资料';
    $('edit-profile').setAttribute('aria-hidden',String(enabled));
    onGuest(enabled);
    (enabled ? $('theme') : $('manage')).focus({preventScroll:true});
    window.scrollTo(0,0);
  }
  $('guest-preview').addEventListener('click',()=>guest(true));
  $('enter-guest').addEventListener('click',()=>guest(true));
  if(location.protocol==='file:')$('exit-guest').addEventListener('click',()=>guest(false));
  else queueMicrotask(()=>{
    guest(true);
    $('exit-guest').hidden=true;
    dialog.remove();
  });
  fillForm();
  sync();
  return {
    get value() { return value; },
    sceneChanged(){ syncDeviceFields(); rules.update(value); },
    permits: rules.permits
  };
}
