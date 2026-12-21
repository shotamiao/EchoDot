// No cookie, URL parameter, local storage or automatic retry. Only a
// deliberate unlock can send one credential to the same-origin reader.
async function requestStatistics(key,signal) {
  if(window.top!==window || location.protocol!=='https:' || location.hash!=='#owner')throw Error('请通过 HTTPS 打开个人视图。');
  const res=await fetch('/v1/stats',{method:'GET',headers:{Authorization:'Bearer '+key},
    credentials:'omit',referrerPolicy:'no-referrer',cache:'no-store',redirect:'error',signal});
  if(res.status===401 || res.status===403)throw Error('统计密钥无效，请核对后重试。');
  if(res.status===404)throw Error('此服务尚未开启个人统计。');
  if(!res.ok)throw Error('统计暂时不可用。');
  return res.json();
}
