import assert from 'node:assert/strict';
import {setTimeout as wait} from 'node:timers/promises';
import {attachHandoff} from '../bridge/handoff.mjs';
const dir='D:\\test',p={cwd:dir,threadId:'one',instanceId:'i'};
const calls=[],handlers=new Map();let needs=[],status='idle';
const a={cwd:dir,instanceId:'i',sessionId:'one',pendingApprovals:new Set(),inputQueue:[],backpressureRetries:new Set(),ready:Promise.resolve(),
  ensureInitialized:async()=>{},request:async method=>{
    calls.push(method);
    if(method==='thread/read')return {thread:{id:'one',cwd:dir,status:{type:status}}};
    if(method==='thread/unsubscribe')return {status:'unsubscribed'};
    if(method==='thread/loaded/list')return {data:[]};
    throw Error(method);
  }};
const s={deviceApproved:true,data:{viewingInstanceId:'i'},on:(event,fn)=>handlers.set(event,fn)};
const pool=new Map([['first',s]]);
attachHandoff(s,(_,evt,fn)=>handlers.set(evt,fn),[dir],id=>id==='i'?a:null,{snapshot:()=>({needs})},{sockets:{sockets:pool}},20);
const presence=foreground=>handlers.get('pocket:presence')({...p,foreground},ack=>assert.ok(ack.ok));
const release=async()=>{let result;await handlers.get('pocket:handoff')({...p,action:'release'},ack=>result=ack);return result};
s.deviceApproved=false;assert.equal((await release()).ok,false);s.deviceApproved=true;
presence(true);presence(false);presence(true);await wait(70);assert.deepEqual(calls,[]);
pool.set('another',{data:{viewingInstanceId:'i'}});presence(false);await wait(70);assert.deepEqual(calls,[]);pool.delete('another');
presence(true);needs=[{target:{threadId:'one'},state:'unknown'}];assert.equal((await release()).state,'busy');needs=[];
for(const key of ['busy','currentTurnId','pocketDispatchCount']){a[key]=1;assert.equal((await release()).state,'busy');a[key]=null;}
a.inputQueue.push({});assert.equal((await release()).state,'busy');a.inputQueue=[];
a.pendingApprovals.add(0);assert.equal((await release()).state,'busy');a.pendingApprovals.clear();assert.deepEqual(calls,[]);
status='active';assert.equal((await release()).state,'busy');status='idle';
a.busy=true;handlers.get('disconnect')();pool.clear();await wait(65);assert.deepEqual(calls,['thread/read']);
a.busy=false;await wait(460);assert.deepEqual(calls,['thread/read','thread/read','thread/unsubscribe','thread/loaded/list']);
console.log('PASS: quick return, second viewer, pending decision, queued/active work, disconnect then idle-only release');
