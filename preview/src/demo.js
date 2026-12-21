// This data source is excluded from the live build.
function createPageSource() {
  'use strict';
  const $=id=>document.getElementById(id);
  const minute=60000;
  const devices = [
    {key:'windows',slot:'pc',css:'pc',icon:'pc',name:'Windows 电脑',short:'电脑'},
    {key:'android',slot:'phone',css:'phone',icon:'mobile',name:'Android 手机',short:'手机'},
    {key:'laptop',slot:'laptop',css:'pc',icon:'pc',name:'随身笔记本',short:'笔记本',extra:true},
    {key:'spare',slot:'spare',css:'phone',icon:'mobile',name:'备用手机',short:'备用手机',extra:true}
  ];
  if (location.hash==='#fleet') $('scene').value='fleet';

  const sampleTime = Date.UTC(2026, 5, 16, 12);
  // Fictional examples in the same shape as a detailed EchoDot snapshot.
  // No credentials, requests, real app activity, or local storage are involved.
  function sample(scene) {
    if (scene === 'error') return null;
    const now = sampleTime;
    const ago = n => now - n * minute;
    const fresh = scene === 'fresh';
    const fleet=scene==='fleet';
    const pc = ['windows', 'both', 'hidden', 'fresh','fleet'].includes(scene);
    const phone = ['android', 'both','fleet'].includes(scene);
    function device(online, last, ttl, label, pairs, tracked = 1440) {
      const expiresAt = online ? last + ttl * 1000 : null;
      const app = online && label ? label : null;
      return {online, lastSeen: last, trackedFrom: tracked === null ? null : ago(tracked),
        app, appUntil: app ? Math.min(last + 105_000, expiresAt) : null, expiresAt,
        sessions: pairs.map(([a, b]) => [ago(a), ago(b)])};
    }
    const shot={online: pc || phone, asOf: now, devices: {
      windows: device(pc, pc ? now - 18_000 : ago(58), 150, scene === 'hidden' ? null : 'Visual Studio Code',
        fresh ? [[22, 0]] : [[1440, 1360], [1290, 1195], [722, 521], [500, 488], [430, 285], [165, pc ? 0 : 58]],
        fresh ? 22 : 1440),
      android: fresh ? device(false, null, 900, null, [], null) :
        device(phone, phone ? now - 26_000 : ago(47), 900, '网易云音乐',
          [[1440, 1383], [1280, 1240], [1150, 1130], [760, 727], [685, 617],
           [527, 459], [374, 324], [252, 195], [138, phone ? 0 : 47]])
    }};
    if (fleet) {
      const d=shot.devices;
      d.laptop=device(false,ago(95),150,null,[[1010,930],[795,690],[455,409],[394,235],[188,95]]);
      d.spare=device(true,now-42000,900,'微信',[[1422,1390],[1250,1200],[955,935],[613,520],[447,401],[43,0]]);
      Object.assign(d.windows,{power:null,powerUntil:now+120000,lastSync:d.windows.lastSeen,
        details:{charge:'ac',uptime:253612,idle:326,screen:'on',locked:false}});
      Object.assign(d.android,{power:{percent:82,state:'unknown'},headset:{percent:63},powerUntil:now+360000,lastSync:d.android.lastSeen,
        details:{charge:'charging',fast:true,uptime:182188,screen:'on',locked:false,left:67,right:59,case:38}});
      Object.assign(d.spare,{power:{percent:16,state:'unknown'},headset:{percent:null},powerUntil:now+360000,lastSync:d.spare.lastSeen,
        details:{low:true,charge:'battery',uptime:505200,screen:'off',locked:true},app:null,appUntil:null});
      d.laptop.lastSync=d.laptop.lastSeen;
    } else if (scene==='android' || scene==='both') {
      Object.assign(shot.devices.android,{power:{percent:82,state:'charging'},headset:{percent:63},powerUntil:now+360000});
      if (pc) Object.assign(shot.devices.windows,{power:{percent:56,state:'battery'},powerUntil:now+120000});
    }
    return shot;
  }

  return {
    live:false,
    get scene(){return $('scene').value;},
    get roster(){return devices.filter(d=>!d.extra || this.scene==='fleet');},
    get snapshot(){return sample(this.scene);},
    get time(){return sampleTime;},
    configure(refresh){return createPreviewSettings(devices,refresh,()=>refresh(this.settings.value.range));},
    start(settings,changed){
      this.settings=settings;
      const reset=()=>{settings.sceneChanged();changed();};
      $('scene').addEventListener('change',reset);
      $('retry').addEventListener('click',()=>{
        $('scene').value='windows';
        reset();
        ($('scene').closest('label').hidden ? $('exit-guest') : $('scene')).focus();
      });
    }
  };
}
