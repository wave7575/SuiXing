import fs from 'node:fs';
import path from 'node:path';
import os from 'node:os';
import {randomBytes} from 'node:crypto';
import {encodeQr} from './codex-mobile/src/shared/qrcode.js';
import {selectPending} from './scripts/pending.mjs';

const root=import.meta.dirname;
const usage=`随行 · Windows / Node 24
  node suixing.mjs init https://pc.demo.ts.net <codex.exe绝对路径> <项目绝对路径> [其他项目...]
  node suixing.mjs start | pair | devices
  node suixing.mjs approve <8位设备码>
  node suixing.mjs queue <8位设备码> 2h|always
  node suixing.mjs queue off
  node suixing.mjs revoke <8位设备码>`;
const label='[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?';
const address=new RegExp(`^https://${label}[.]${label}[.]ts[.]net$`);
const fail=message=>{throw Error(message)};
const contains=(parent,child)=>{
  const rel=path.relative(parent,child);
  return !path.isAbsolute(rel)&&rel!=='..'&&!rel.startsWith('..'+path.sep);
};
function validate({origin,bin,dirs},state){
  if(typeof origin!=='string'||!address.test(origin)||origin.length+51>134)fail('需要完整的 HTTPS Tailscale 主机地址（无路径、端口或尾斜杠，最长 83 字符）。');
  if(typeof bin!=='string'||!path.isAbsolute(bin)||!bin.toLowerCase().endsWith('.exe')||!fs.statSync(bin).isFile())fail('请指定 codex.exe 的绝对路径。');
  if(!Array.isArray(dirs)||!dirs.length)fail('需要至少一个独立项目目录。');
  const home=os.homedir();
  const sensitive=[state,path.dirname(state),process.env.CODEX_HOME||path.join(home,'.codex')].map(p=>fs.existsSync(p)?fs.realpathSync(p):path.resolve(p));
  const projects=dirs.map(dir=>{
    if(!path.isAbsolute(dir)||!fs.statSync(dir).isDirectory())fail('项目必须是存在的绝对路径。');
    const real=fs.realpathSync(dir);
    if(real===path.parse(real).root||contains(real,home)||sensitive.some(p=>contains(real,p)||contains(p,real)))
      fail('请选择单独的项目，不要使用盘符根目录、用户目录、Codex 数据目录或随行安装目录。');
    return real;
  });
  return {origin,bin:fs.realpathSync(bin),dirs:[...new Set(projects)]};
}
export function configure(config,data){
  for(const file of ['.env','codex.config.json'])if(fs.existsSync(path.join(root,'codex-mobile',file)))fail('请勿混用上游网关配置。');
  Object.assign(process.env,{
    CODEX_DATA_DIR:data,HOST:'127.0.0.1',PORT:'32190',CODEX_BIN:config.bin,
    WORKDIRS:JSON.stringify(config.dirs),CODEX_ALLOWED_ORIGINS:config.origin,
    CODEX_TRUSTED_PROXY_IPS:'127.0.0.1',CODEX_ALLOW_INSECURE_REMOTE:'0',
    CODEX_APPROVAL_POLICY:'on-request',CODEX_SANDBOX:'workspace-write',
    CODEX_P3_EXPERIMENTAL:'0',CODEX_ALLOW_REMOTE_IMAGES:'0',CODEX_RPC_LOG:'0',
    // Enable authentication. The gateway reads the real enrollment value from its data directory.
    AUTH_TOKEN:randomBytes(32).toString('base64url')
  });
}
export function qrRows(origin,token){
  const {matrix,size}=encodeQr(`${origin}/?token=${token}`);
  const rows=[];
  // Two square modules per terminal cell; force a white quiet zone in either theme.
  for(let y=-4;y<size+4;y+=2){
    let row='';
    for(let x=-4;x<size+4;x++)row+=[' ','▀','▄','█'][(matrix[y]?.[x]?1:0)+(matrix[y+1]?.[x]?2:0)];
    rows.push(row);
  }
  return rows;
}
function showQR(origin,token){
  if(!process.stdout.isTTY)fail('请在私人交互终端运行 pair，不要重定向或录屏。');
  const rows=qrRows(origin,token);
  if(process.stdout.columns<=rows[0].length||process.stdout.rows<rows.length+5)
    fail('请放大终端窗口或缩小字号后重试。');
  console.log('仅扫描自己的配对码。核对手机上显示的地址：',origin);
  for(const row of rows)console.log('\x1b[30;107m'+row+'\x1b[0m');
  console.log('配对码是长期注册凭据，请勿分享。扫码后另开终端核对并批准。');
}
export async function run([cmd,...args],state=path.join(root,'.local')){
  if(!cmd||cmd==='help')return console.log(usage);
  const file=path.join(state,'config.json'),data=path.join(state,'data');
  const enrollment=path.join(data,'enrollment-token'),flag=path.join(data,'queue.flag');
  if(cmd==='init'){
    const [origin,bin,...dirs]=args;
    const config=validate({origin,bin,dirs},state);
    if(fs.existsSync(file)||fs.existsSync(data))fail('已有配置或配对数据，拒绝覆盖。');
    fs.mkdirSync(data,{recursive:true,mode:0o700});
    fs.writeFileSync(enrollment,randomBytes(32).toString('base64url'),{flag:'wx',mode:0o600});
    fs.writeFileSync(file,JSON.stringify(config,null,2),{flag:'wx',mode:0o600});
    return console.log('已生成本机配置。运行 node suixing.mjs start 启动。');
  }
  if(cmd==='queue'&&args.length===1&&args[0]==='off'){
    fs.rmSync(flag,{force:true});return console.log('已关闭后续排队。已提交的消息不会被取消。');
  }
  if(!fs.existsSync(file))fail('请先运行 init。');
  process.env.CODEX_DATA_DIR=data;
  if(cmd==='start'||cmd==='pair'){
    const config=validate(JSON.parse(fs.readFileSync(file,'utf8')),state);
    const token=fs.readFileSync(enrollment,'utf8').trim();
    if(!/^[a-zA-Z0-9_-]{43}$/.test(token))fail('配对配置不完整。');
    if(cmd==='pair')return showQR(config.origin,token);
    configure(config,data);
    if(process.env.CODEX_SERVER_NO_START==='1')fail('测试环境禁止启动正式服务。');
    const {boot}=await import('./native/bridge/loader.mjs');
    return boot();
  }
  const devices=await import('./codex-mobile/src/auth/devices.js');
  const trusted=devices.getTrustedDevices();
  if(cmd==='devices')return console.log('已批准设备（末八位）：',trusted.map(d=>d.deviceToken.slice(-8)).join(', ')||'无');
  const [code,period]=args;
  if(!/^[a-f0-9]{8}$/.test(code))fail(usage);
  if(cmd==='approve'&&args.length===1){
    const match=selectPending(devices.getPendingDevices(),code);
    if(!match||trusted.some(d=>d.deviceToken.endsWith(code))||!devices.approveDevice(match.deviceToken))fail('未批准。请核对设备码，确认请求唯一且未超过五分钟。');
    return console.log('已批准，请等待手机连接。');
  }
  if(cmd==='revoke'&&args.length===1){
    const matches=trusted.filter(d=>d.deviceToken.endsWith(code));
    if(matches.length!==1)fail('设备不存在或编号不唯一。');
    fs.rmSync(flag,{force:true});
    if(!devices.denyDevice(matches[0].deviceToken))fail('撤销失败，请停止服务。');
    return console.log('已撤销该设备并关闭排队。');
  }
  if(cmd==='queue'&&args.length===2&&['2h','always'].includes(period)){
    const {trustedGrant}=await import('./native/bridge/queue-policy.mjs');
    const grant=trustedGrant(code);
    if(!grant)fail('请核对已批准的设备码。');
    fs.writeFileSync(flag,(period==='2h'?`${Date.now()+7200000}:`:'')+grant,{mode:0o600});
    return console.log('桌面排队授权：',period==='2h'?'两小时':'长期（请主动撤销）');
  }
  fail(usage);
}
if(import.meta.main)run(process.argv.slice(2)).catch(err=>{
  console.error(err instanceof SyntaxError?'配置格式有误，请检查本机配置。':err.message);
  process.exitCode=1;
});
