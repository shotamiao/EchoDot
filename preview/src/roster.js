(()=>{
  'use strict';
  const $=id=>document.getElementById(id);
  const media=matchMedia('(prefers-color-scheme:dark)');
  const theme=()=>document.documentElement.dataset.theme=media.matches?'dark':'light';
  media.addEventListener('change',theme);
  theme();
  let list=deviceList(), pending=null, loadId=0;
  const used=new Set();
  function markUsed() {
    for(const entry of list) {used.add(entry.id);used.add(entry.tokenEnv);}
  }
  function cancel() {
    loadId++;
    pending=null;
    $('confirm-load').hidden=$('cancel-load').hidden=true;
    $('result').textContent='';
  }
  function sync() {
    cancel();
    let valid=true;
    const rows=$('entries').children;
    list.forEach((entry,index)=>{
      const input=rows[index].querySelector('.alias');
      try {
        deviceList([entry]);
        input.setAttribute('aria-invalid','false');
      } catch {
        valid=false;
        input.setAttribute('aria-invalid','true');
      }
    });
    $('copy').disabled=$('download').disabled=!valid;
    $('json').value=valid ? JSON.stringify(deviceList(list)) : '';
    if(!valid) $('result').textContent='请检查标出的别名。用中文、字母或数字开头，最长 24 个字符。';
    else if(new Set(list.map(d=>d.name)).size!==list.length) $('result').textContent='存在同名设备，建议分别起名以便辨认。';
  }
  function render(focus) {
    const entries=$('entries');
    entries.replaceChildren();
    markUsed();
    $('add-phone').disabled=$('add-pc').disabled=list.length>=32;
    $('count').textContent=list.length+' 台设备';
    list.forEach((entry,index)=>{
      const mobile=entry.platform==='android';
      const row=$('line').content.firstElementChild.cloneNode(true);
      const q=s=>row.querySelector('.'+s);
      const name=(mobile?'手机':'电脑')+' '+entry.id;
      row.classList.add(mobile?'phone':'pc');
      row.querySelector('.who b').textContent=mobile?'Android':'Windows';
      row.querySelector('.who span').textContent=entry.id;
      row.querySelector('code').textContent=entry.tokenEnv;
      const alias=q('alias');
      alias.value=entry.name;
      alias.setAttribute('aria-label',name+' 公开别名');
      alias.oninput=()=>{entry.name=alias.value.trim();sync();};
      for(const [field,prop] of [['power','sharePower'],['headset','shareHeadset']]){
        const input=q(field);
        input.checked=entry[prop];
        input.setAttribute('aria-label',name+' '+input.parentNode.textContent);
        input.onchange=()=>{entry[prop]=input.checked;showPolicy();sync();};
      }
      const panel=q('detail-options');
      function showPolicy(){
        for(const el of panel.querySelectorAll('input')){
          const field=el.dataset.field;
          el.disabled=!entry.shareHeadset && ['left','right','case'].includes(field);
          el.checked=field==='trackStats'?entry.trackStats!==false:!el.disabled && !entry.hideDetails?.includes(field);
        }
      }
      for(const [field,caption] of [...fieldsFor(mobile),['app','应用名或分类'],['away','暂离状态'],['peer','允许私有互联读数'],['trackStats','计入个人统计（仅自己可见）']]){
        const label=document.createElement('label');
        const box=document.createElement('input');
        box.type='checkbox';box.dataset.field=field;
        box.setAttribute('aria-label',name+' '+caption);
        box.onchange=()=>{
          if(field==='trackStats')entry.trackStats=box.checked;
          else {
            const keys=new Set(entry.hideDetails);
            if(box.checked)keys.delete(field);else keys.add(field);
            entry.hideDetails=[...keys];
          }
          sync();
        };
        label.append(box,caption);panel.append(label);
      }
      showPolicy();
      for(const [selector,step,label] of [['move-up',-1,'上移'],['move-down',1,'下移']]){
        const move=q(selector);
        move.setAttribute('aria-label',label+name);
        move.disabled=!list[index+step];
        move.onclick=()=>{
          list[index]=list[index+step];
          list[index+step]=entry;
          render(index+step);
        };
      }
      const remove=q('remove-device');
      remove.disabled=list.length===1;
      remove.setAttribute('aria-label','移除'+name);
      remove.onclick=()=>{
        list.splice(index,1);
        render(Math.min(index,list.length-1));
      };
      entries.append(row);
    });
    sync();
    if(focus!=null) entries.children[focus].querySelector('.alias').focus();
  }
  function add(platform) {
    if(list.length>=32)return;
    const phone=platform==='android';
    const number=list.filter(d=>d.platform===platform).length+1;
    const base=phone?'phone':'pc';
    let i=number;
    while(used.has(base+'-'+i)||used.has('ECHODOT_'+base.toUpperCase()+'_'+i+'_TOKEN')) i++;
    list.push({id:base+'-'+i,platform,name:(phone?'手机 ':'电脑 ')+i,
      tokenEnv:'ECHODOT_'+base.toUpperCase()+'_'+i+'_TOKEN',sharePower:true,shareHeadset:true});
    render(list.length-1);
    $('entries').lastElementChild.querySelector('.alias').select();
  }
  $('add-phone').onclick=()=>add('android');
  $('add-pc').onclick=()=>add('windows');
  $('copy').onclick=async()=>{
    try {
      await navigator.clipboard.writeText($('json').value);
      $('result').textContent='已复制清单，可粘贴到 ECHODOT_DEVICES。';
    } catch {
      $('json').select();
      $('result').textContent='已选中清单，请使用系统复制操作。';
    }
  };
  $('download').onclick=()=>{
    const text=JSON.stringify(deviceList(list),null,2);
    const url=URL.createObjectURL(new Blob([text+'\n'],{type:'application/json'}));
    const link=document.createElement('a');
    link.href=url;
    link.download='EchoDot-devices.json';
    link.click();
    setTimeout(()=>URL.revokeObjectURL(url),1000);
  };
  $('import').onclick=()=>$('load-list').click();
  $('load-list').onchange=async event=>{
    const file=event.target.files[0];
    if(!file)return;
    event.target.value='';
    cancel();
    const ticket=loadId;
    try {
      if(file.size>32768)throw Error();
      const next=deviceList(JSON.parse(await file.text()));
      if(ticket!==loadId)return;
      pending=next;
      $('result').textContent='将使用 '+next.length+' 台设备的清单替换当前内容。';
      $('confirm-load').hidden=$('cancel-load').hidden=false;
      $('cancel-load').focus();
    } catch {
      if(ticket===loadId)$('result').textContent='无法导入。请使用有效的设备清单 JSON，原有清单已保留。';
    }
  };
  $('confirm-load').onclick=()=>{if(pending){list=pending;render();}};
  $('cancel-load').onclick=cancel;
  render();
})();
