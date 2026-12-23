// Only theme choices can enter browser storage. Admin state lives in the open dialog.
function siteControls(refresh) {
  const $=id=>document.getElementById(id);
  const box=$('site-dialog'), login=$('site-login'), edit=$('site-edit'), tabs=$('site-tabs');
  const message=$('site-message'),pass=$('site-password'),actions=$('site-actions');
  const choices={scheme:{system:'系统',light:'浅色',dark:'深色'},palette:{coast:'海岸',pine:'松林',iris:'鸢尾'}};
  const media=matchMedia('(prefers-color-scheme: dark)');
  const local={},defaults={scheme:'system',palette:'coast'};
  const node=(tag,txt,parent)=>{
    const el=document.createElement(tag);
    if(txt)el.textContent=txt;
    if(parent)parent.append(el);
    return el;
  };
  const button=(text,parent,click)=>{
    const b=node('button',text,parent);
    b.type='button';b.onclick=click;
    return b;
  };
  function apply(){
    const scheme=local.scheme||defaults.scheme;
    const dark=scheme==='system'?media.matches:scheme==='dark';
    const root=document.documentElement;
    root.dataset.theme=dark?'dark':'light';
    root.dataset.palette=local.palette||defaults.palette;
    const toggle=$('theme');
    toggle.title=dark?'切换到浅色模式':'切换到深色模式';
    toggle.setAttribute('aria-label',toggle.title);
    toggle.querySelector('use').setAttribute('href',dark?'#i-day':'#i-night');
    for(const key of Object.keys(choices))for(const b of $('guest-'+key).children)
      b.setAttribute('aria-pressed',b.value===(local[key]||defaults[key]));
  }
  function change(key,value){
    local[key]=value;
    try{
      const name='EchoDot.theme.'+key;
      if(value)sessionStorage.setItem(name,value);else sessionStorage.removeItem(name);
    }catch{}
    apply();
  }
  for(const [key,opts] of Object.entries(choices)){
    try{
      const value=sessionStorage.getItem('EchoDot.theme.'+key);
      if(Object.hasOwn(opts,value))local[key]=value;
    }catch{}
    for(const [id,label] of Object.entries(opts))button(label,$('guest-'+key),()=>change(key,id)).value=id;
  }
  $('theme').onclick=()=>change('scheme',document.documentElement.dataset.theme==='dark'?'light':'dark');
  media.addEventListener('change',apply);
  $('theme-open').onclick=()=>$('guest-theme').showModal();
  $('guest-reset').onclick=()=>{change('scheme',null);change('palette',null);};
  for(const b of document.querySelectorAll('.site-box [data-close]'))b.onclick=()=>b.closest('dialog').close();
  apply();

  let view,expiry,operation;
  function clear(){
    clearTimeout(expiry);
    view=null;
    pass.value='';
    login.hidden=edit.hidden=tabs.hidden=actions.hidden=true;
    edit.replaceChildren();tabs.replaceChildren();
    box.classList.remove('editing');
    $('site-access').textContent='需验证身份';
    message.textContent='';
  }
  function locked(reason){
    clear();
    login.hidden=false;
    message.textContent=reason;
    if(box.open)pass.focus();
  }
  function field(parent,label,obj,key,max,values){
    const wrap=node('label',label,parent);
    const el=node(values?'select':key==='blocked'?'textarea':'input','',wrap);
    if(values)for(const [id,name] of Object.entries(values))el.add(new Option(name,id));
    else el.maxLength=max;
    el.name=key;
    el.autocomplete='off';
    el.value=key==='blocked'?obj[key].join('\n'):obj[key];
    el.oninput=()=>{obj[key]=key==='blocked'?el.value.split(/[\n,，]/).map(s=>s.trim()).filter(Boolean):el.value.trim();};
    return el;
  }
  function render(index){
    const s=view.settings;
    edit.replaceChildren();
    edit.scrollTop=0;
    for(const [i,b] of [...tabs.children].entries())b.setAttribute('aria-pressed',i===index);
    const note=text=>node('p',text,edit);
    if(index===0){
      field(edit,'公开名称',s,'title',32);
      field(edit,'签名',s,'bio',120);
      field(edit,'时间显示',s,'zone',0,{beijing:'北京时间',visitor:'访客当地时间',utc:'UTC'});
      field(edit,'设备顺序',s,'order',0,{default:'默认顺序',android:'手机优先'});
      note('名称和签名始终公开。请勿填写密码、密钥或私人信息。');
    }else if(index===1){
      note(s.mode==='details'?'只展示已勾选且设备允许公开的字段。':
        '当前不展示设备卡片。可在「隐私」中切换到分设备展示。');
      for(const device of view.list){
        const d=s.devices[device.id],section=node('div','',edit);
        section.className='site-device';
        const h=node('h3',device.name,section);
        const marks=new Map();
        function toggle(parent,key,label){
          const line=node('label',label,parent);
          const input=node('input');
          input.type='checkbox'; input.name=device.id+'-'+key;
          input.onchange=()=>{d[key]=input.checked;sync();};
          line.prepend(input);marks.set(key,input);
        }
        function sync(){
          for(const [k,input] of marks){
            const off=(k!=='visible'&&!d.visible)||(k==='history'&&!d.seen)||
              (['left','right','case'].includes(k)&&!d.headset)||device.disabled.includes(k);
            input.disabled=off;input.checked=!off&&d[k];
          }
        }
        toggle(h,'visible','展示');
        const alias=field(section,'公开别名',d,'alias',24);
        alias.name=device.id+'-alias';
        alias.placeholder=device.name;
        const row=node('div','',section);
        row.className='site-options';
        for(const [k,label] of Object.entries({app:'当前应用',seen:'最后在线',history:'时间轴与时长',power:'设备电量',headset:'耳机状态',away:'暂离状态'}))
          toggle(row,k,label);
        const group=node('details','',section);
        node('summary','设备详情与提醒',group);
        const more=node('div','',group);
        more.className='site-options';
        for(const [k,label] of fieldsFor(device.platform==='android'))toggle(more,k,label);
        sync();
      }
    }else if(index===2){
      field(edit,'访客可见范围',s,'mode',0,{private:'暂停公开设备状态',online:'仅显示是否在线',details:'分设备展示'});
      note('在线汇总只统计已勾选展示的设备。没有选中设备时暂停公开。');
      field(edit,'隐藏这些应用名',s,'blocked',6208);
      note('每行一个完整名称，最多 64 个。名单仅管理员可见。');
      note('管理权限不含私人统计、设备上报或生活空间。');
    }else{
      field(edit,'默认明暗',s,'scheme',0,choices.scheme);
      field(edit,'默认配色',s,'palette',0,choices.palette);
      note('访客可以在「我的主题」中覆盖默认值，选择只对自己的标签页生效。');
    }
  }
  function unlocked(data){
    clear();view=data;
    edit.hidden=tabs.hidden=actions.hidden=false;
    box.classList.add('editing');
    $('site-access').textContent='管理员 · 限时登录';
    ['主页','设备','隐私','外观'].forEach((text,i)=>button(text,tabs,()=>render(i)));
    render(0);
    if(!data.revision)message.textContent='首次设置请先在「设备」勾选展示，再到「隐私」选择公开范围。';
    expiry=setTimeout(()=>locked('登录已过期，请重新验证。'),data.remaining*1000);
  }
  async function send(action){
    if(operation||window.top!==window||location.protocol!=='https:')return;
    const controller=operation=new AbortController();
    const timeout=setTimeout(()=>controller.abort(),12000);
    const payload={action};
    if(action==='login'){payload.password=pass.value;pass.value='';}
    if(action==='save')Object.assign(payload,{revision:view.revision,settings:view.settings});
    message.textContent=action==='save'?'正在保存…':'正在验证…';
    for(const el of [login,actions,tabs,edit])el.inert=true;
    try{
      const res=await fetch('/v1/admin',{method:'POST',cache:'no-store',credentials:'same-origin',
        redirect:'error',referrerPolicy:'no-referrer',signal:controller.signal,
        headers:{'Content-Type':'application/json','X-EchoDot-Admin':'1'},body:JSON.stringify(payload)});
      const data=await res.json();
      if(controller!==operation||!box.open)return;
      if(res.status===401)return locked(action==='read'?'':action==='login'?'密码错误，请重试。':'登录已过期，请重新验证。');
      if(res.status===404){clear();message.textContent='站点尚未配置管理员密码，管理功能已关闭。';return;}
      if(res.status===429)return locked('尝试次数过多，请 10 分钟后重试。');
      if(res.status===409){message.textContent='设置已被更新。请关闭并重新打开管理面板，核对后再保存。';return;}
      if(res.status===400){message.textContent='请检查公开名称、别名和应用名单。请勿包含尖括号或密钥。';return;}
      if(!res.ok)throw Error();
      if(action==='logout'){clear();box.close();return;}
      if(action==='save'){
        if(!view)return;
        view.revision=data.revision;
        message.textContent='已保存。其他访客将在下次刷新时看到更改。';
        refresh();
      }else unlocked(data);
    }catch{
      if(controller===operation){
        if(action==='logout')clear();
        message.textContent=action==='logout'?'未能确认退出，请重试或清除此站点的 Cookie。':'服务暂时不可用，请稍后重试。';
      }
    }finally{
      clearTimeout(timeout);
      if(controller===operation){
        operation=null;
        for(const el of [login,actions,tabs,edit])el.inert=false;
        if(!login.hidden&&box.open)pass.focus();
      }
    }
  }
  const open=$('site-open');
  open.hidden=location.protocol!=='https:'||window.top!==window;
  open.onclick=()=>{if(!open.hidden){clear();box.showModal();send('read');}};
  login.onsubmit=e=>{e.preventDefault();send('login');};
  $('site-save').onclick=()=>send('save');
  $('site-logout').onclick=()=>send('logout');
  box.onclose=()=>{operation?.abort();operation=null;clear();};
  if(open.hidden){box.remove();open.remove();}
  else window.addEventListener('pagehide',()=>{box.close();clear();});
  return site=>{
    for(const [key,opts] of Object.entries(choices))
      defaults[key]=Object.hasOwn(opts,site[key])?site[key]:Object.keys(opts)[0];
    apply();
  };
}
