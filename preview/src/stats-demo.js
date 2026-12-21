// All past data is illustrative. Preserve the exact public timeline for
// the latest day, with different registration dates for new devices.
function demoStatistics(visible,source) {
  const day=86400000, hour=3600000;
  const now=source.asOf, today=Math.floor((now+8*hour)/day)*day-8*hour;
  const records=[],roster=[];
  for(const info of visible) {
    if(!info.history)continue;
    const device=source.devices[info.key];
    const index=['windows','android','laptop','spare'].indexOf(info.key);
    const platform=info.css==='phone'?'android':'windows';
    roster.push({id:info.key,name:info.name,platform});
    if(!device.trackedFrom){records.push(null,null);continue;}
    const age=device.trackedFrom>now-day?0:[30,27,16,9][index];
    const since=age?today-(age-1)*day:device.trackedFrom;
    const pairs=[];
    for(let i=age-1;i>0;i--) {
      const base=today-i*day, seed=(i*37+index*59)%101;
      if(seed%9===2)continue;
      const start=base+hour*(6+(seed%7));
      const stop=Math.min(now-day,start+(index>=2?1:3)*hour+seed*320000);
      if(stop>start)pairs.push([start,stop]);
    }
    pairs.push(...device.sessions);
    records.push([since,0,0].join(','),pairs.map(v=>v.join(',')+';').join(''));
  }
  return aggregate(records,now,roster);
}
