// Standalone offline preview. No live API, credentials or persistent storage.
const demo=true;
let sampleOnly;
async function rpc(op,...a){
  if(!sampleOnly){
    const entries=[],habits=[['1','晨间散步',shift(today(),-55),0],['2','晚间阅读',shift(today(),-23),0],['3','练习速写',shift(today(),-18),0]],marks=[],pins=[];
    for(let i=0;i<44;i++){
      const d=shift(today(),-i);
      if(i%5!==2)entries.push([uuid(),1,['傍晚的风刚刚好','小路尽头的花店','沿河骑行','整理书桌','山间夜雨'][i%5],'今天在河堤边坐了一会儿，远处有人在放风筝。',d,'']);
      if(i%3!==1)entries.push([uuid(),3,'整理上周拍的照片','选出喜欢的十张，周末洗出来。',d,'',i%4===0?0:1]);
      if(i%4===0)entries.push([uuid(),6,'去图书馆还书','',d,'15:30']);
      for(const [id,,since] of habits)if(d>=since&&(i+Number(id))%3!==2)marks.push([id,d]);
    }
    sampleOnly={entries,habits,marks,pins};
  }
  const {entries,habits,marks,pins}=sampleOnly;
  const between=d=>a[0]<=d&&d<=a[1];
  switch(op){
    case 'month':return range(...a).map(d=>{
      const row=entries.filter(x=>x[4]===d),n=k=>row.filter(x=>+x[1]===k).length;
      return [d,row.length,n(1),n(3),row.filter(x=>x[6]).length,n(6),n(2)];
    }).filter(r=>r[1]);
    case 'day':return entries.filter(x=>x[4]===a[0]).slice(a[1],a[1]+31).map(x=>[...x.slice(0,4),x[5],'',x[6]]);
    case 'notes':return entries.filter(x=>x[2].includes(a[0])).slice(a[1],a[1]+41).map(x=>[...x.slice(0,3),x[4]]);
    case 'entry':return entries.filter(x=>x[0]===a[0]).map(x=>[x[2],x[3],x[1],x[4]]);
    case 'habits':return habits;
    case 'ticks':return marks.filter(x=>between(x[1]));
    case 'check':marks.push(a.slice(1));break;
    case 'uncheck':sampleOnly.marks=marks.filter(x=>x.join()!==a.join());break;
    case 'archive':case 'restore':habits.find(x=>x[0]===a[0])[3]=Number(op==='archive');break;
    case 'insert':if(a[3]==='#ED10:habit')habits.push([a[0],a[2],a[4],0]);else entries.unshift(a);break;
    case 'batch':for(let i=0;i<a.length;i+=6)entries.unshift(a.slice(i,i+6));break;
    case 'pin':pins.push(a);break;
    case 'edit':pins.find(x=>x[0]===a[0])[1]=a[1];break;
    case 'unpin':sampleOnly.pins=pins.filter(x=>x[0]!==a[0]);break;
    case 'clear':pins.length=0;break;
    case 'memory':return pins;
    case 'public':return [];
    default:throw Error('离线预览不提供联网操作。');
  }
  return [];
}
