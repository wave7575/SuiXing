import assert from 'node:assert/strict';
import {mock} from 'node:test';
import {attachHandoff} from '../bridge/handoff.mjs';
import {AppServerTransport} from '../../codex-mobile/src/agent/app-server-transport.js';
import {permits,trustedGrant} from '../bridge/queue-policy.mjs';
{
  const now=Date.now(),deviceToken='dev_'+crypto.randomUUID(),suffix=deviceToken.slice(-8);
  const device={deviceToken,approvedAt:now-1000};
  const other={...device,deviceToken:'dev_'+crypto.randomUUID().slice(0,-8)+suffix};
  const sock=d=>({deviceApproved:true,handshake:{auth:{deviceToken:d.deviceToken}}});
  const grant=trustedGrant(suffix,now,[device]);
  assert.match(grant,/^trusted-v1:[0-9a-f]{64}$/);
  assert.equal(trustedGrant(suffix,now,[]),null);
  assert.equal(trustedGrant(suffix,now,[device,other]),null);
  assert.equal(trustedGrant(suffix,now-2000,[device]),null);
  assert.equal(trustedGrant(suffix,now,[{deviceToken}]),null);
  assert.ok(permits(grant,sock(device),now+365*86400000,()=>[device]));
  assert.ok(!permits(grant,sock(other),now,()=>[device,other]));
  assert.ok(!permits(grant,sock(device),now,()=>[]));
  assert.ok(!permits(grant,sock(device),now,()=>[{...device,approvedAt:now}]));
  assert.ok(!permits(grant,{...sock(device),deviceApproved:false},now,()=>[device]));
  const temporary=`${now+7200000}:${grant}`;
  assert.ok(permits(temporary,sock(device),now,()=>[device]));
  assert.ok(!permits(temporary,sock(other),now,()=>[other]));
  assert.ok(!permits(temporary,sock(device),now+7200000,()=>[device]));
  assert.ok(!permits(temporary,sock(device),now,()=>[]));
  for(const bad of ['',`trusted-v1:${suffix}`,grant+'x',`${now}:${suffix}`,`${now+7200001}:${suffix}`,`${now+1}:${suffix}:extra`]){
    assert.ok(!permits(bad,sock(device),now,()=>[device]));
  }
  console.log('PASS: long-lived pairing, suffix collision, revocation, re-pair, expiry, malformed grants');
}
const threadId=crypto.randomUUID(),cwd='D:\\test',instanceId='A',p={threadId,cwd,instanceId};
const a={cwd,sessionId:threadId,instanceId,pendingApprovals:new Set(),inputQueue:[],backpressureRetries:new Set(),
 ensureInitialized:async()=>{},request:async()=>({thread:{id:threadId,cwd,status:{type:'notLoaded'}}}),
 ensureReady:async()=>{throw Error('already has an active writer')}};
const handlers=new Map(),s={deviceApproved:true,data:{viewingInstanceId:instanceId},on:(event,fn)=>handlers.set(event,fn)};
const sockets=new Map([['one',s]]);let enabled=false,mode='',writes=0;
attachHandoff(s,(_,key,fn)=>handlers.set(key,fn),[cwd],()=>a,{snapshot:()=>({needs:[]})},{sockets:{sockets}},15000,()=>enabled);
async function ask(event,args){let ack;await handlers.get('pocket:'+event)(args,x=>ack=x);assert.ok(ack);return ack;}
const ticket=async()=>(await ask('handoff',{...p,action:'acquire'})).queueTicket;
const draft=async()=>({...p,queueTicket:await ticket(),requestId:crypto.randomUUID(),text:'synthetic',confirmDesktop:true});
const send=q=>ask('queue',q);
const presence=foreground=>ask('presence',{...p,foreground});
await presence(true);assert.equal(await ticket(),undefined);enabled=true;
for(const patch of [{text:' '},{text:'a'.repeat(4001)},{confirmDesktop:false},{attachments:[]},{threadId:crypto.randomUUID()},{cwd:'D:\\other'},{requestId:'bad'}]){
 const q=await draft();assert.ok(q.queueTicket);assert.equal((await send({...q,...patch})).ok,false);
}
let q=await draft();enabled=false;assert.equal((await send(q)).state,'rejected');enabled=true;
q=await draft();await presence(false);await presence(true);assert.equal((await send(q)).ok,false);
q=await draft();s.deviceApproved=false;assert.equal((await send(q)).state,'rejected');s.deviceApproved=true;
q=await draft();a.busy=true;assert.equal((await send(q)).state,'rejected');a.busy=false;
q=await draft();sockets.set('other',{data:{viewingInstanceId:instanceId}});assert.equal((await send(q)).state,'rejected');sockets.delete('other');
q=await draft();await ticket();assert.equal((await send(q)).ok,false);
const proto=AppServerTransport.prototype;
mock.method(proto,'start',()=>{});mock.method(proto,'notify',()=>{});
mock.method(proto,'request',async(method,params)=>{
 switch(method){
 case 'initialize':assert.equal(params.capabilities.experimentalApi,true);return {};
 case 'thread/read':return {thread:{id:threadId,cwd:mode==='wrong'?'D:\\other':cwd,status:{type:'notLoaded'}}};
 case 'thread/queue/list':if(mode==='revoked')enabled=false;return {data:mode==='full'?[{}]:[],nextCursor:null};
 case 'thread/queue/add':writes++;if(mode==='timeout')throw Error('timeout');return {queuedSubmission:{id:crypto.randomUUID(),input:params.input,clientUserMessageId:mode==='bad'?crypto.randomUUID():params.clientUserMessageId}};
 default:throw Error('unexpected RPC');
 }
});
for(mode of ['wrong','full','revoked']){assert.equal((await send(await draft())).state,'rejected');enabled=true;assert.equal(writes,0);}
for(mode of ['bad','timeout','good']){
 q=await draft();const before=writes;
 const [ack,again]=await Promise.all([send(q),send(q)]);
 assert.equal(ack.state,mode==='good'?'queued':'unknown');assert.equal(ack.requestId,q.requestId);assert.ok(!JSON.stringify(ack).includes(q.text));
 assert.equal(again.ok,false);assert.equal(writes,before+1);assert.ok(!a.pocketMoving);
}
mock.restoreAll();console.log('PASS: desktop queue gates, one-use ticket, wrong target, concurrent replay, revocation, ambiguous write');
