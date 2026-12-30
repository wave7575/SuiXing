import {createHash} from 'node:crypto';
import {getTrustedDevices} from '../../codex-mobile/src/auth/devices.js';

const deviceId=/^dev_[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/;
function pin({deviceToken,approvedAt}){
  if(typeof deviceToken!=='string'||!deviceId.test(deviceToken)||!Number.isSafeInteger(approvedAt)||approvedAt<=0)return null;
  const digest=createHash('sha256').update(`suixing-queue-v1:${deviceToken}:${approvedAt}`).digest('hex');
  return `trusted-v1:${digest}`;
}

// Only the local settings tool resolves the short display ID. Never transfer a
// grant to another device with the same suffix or a later pairing.
export function trustedGrant(suffix,latest=Date.now(),devices=getTrustedDevices()){
  if(typeof suffix!=='string'||!/^[a-f0-9]{8}$/.test(suffix))return null;
  const matches=devices.filter(d=>d.deviceToken?.endsWith(suffix));
  if(matches.length!==1||!(matches[0].approvedAt<=latest))return null;
  return pin(matches[0]);
}

export function permits(flag,socket,now=Date.now(),lookup=getTrustedDevices){
  const device=socket?.handshake?.auth?.deviceToken;
  if(socket?.deviceApproved!==true||typeof device!=='string'||!deviceId.test(device))return false;
  const parts=/^(?:(\d{13}):)?(trusted-v1:[0-9a-f]{64})$/.exec(flag);
  if(!parts)return false;
  if(parts[1] && !(Number(parts[1])>now && Number(parts[1])<=now+7200000))return false;
  const record=lookup().find(d=>d.deviceToken===device);
  return !!record && pin(record)===parts[2];
}
