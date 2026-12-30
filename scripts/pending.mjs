export function selectPending(list,code,now=Date.now()) {
  if(!/^[a-f0-9]{8}$/i.test(code)) return null;
  const matches=list.filter(d=>d.deviceToken.endsWith(code.toLowerCase()) && Number.isFinite(d.ts) && d.ts<=now && d.ts>=now-300000);
  return matches.length===1 ? matches[0] : null;
}
