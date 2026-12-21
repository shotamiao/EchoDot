// These labels and keys are shared by the offline roster, demo and live view.
const statusFields=[
  ['uptime','开机时长'],['screen','屏幕亮灭'],['locked','锁屏状态'],
  ['idle','空闲时间'],['sync','最后同步'],['charge','充电状态'],
  ['fast','快充估算'],['low','低电量提示'],['left','左耳电量'],['right','右耳电量'],['case','充电盒电量']
];
const fieldsFor=mobile=>statusFields.filter(([k])=>k!=='idle'||!mobile);
function publicFields(source,mobile,settings) {
  const clean={};
  if(!source || typeof source!=='object')return null;
  for(const [key] of fieldsFor(mobile)) {
    if(settings[key]===false)continue;
    const value=source[key];
    if(key==='charge' && ['full','charging','battery','plugged',...(mobile?[]:['ac'])].includes(value) ||
       key==='screen' && ['off','on','dim'].includes(value) ||
       key==='locked' && typeof value==='boolean' ||
       ['fast','low'].includes(key) && value===true ||
       ['uptime','idle','left','right','case'].includes(key) &&
        Number.isInteger(value) && value>=0 && value<=(['idle','uptime'].includes(key)?999999999:100))clean[key]=value;
  }
  return Object.keys(clean).length?clean:null;
}
