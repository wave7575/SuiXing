import assert from 'node:assert/strict';
import {mock} from 'node:test';
import {boot,withPocket} from '../bridge/loader.mjs';
import fs from 'node:fs';import path from 'node:path';
const temp=fs.mkdtempSync(path.resolve('../temp/phone-bridge-test-'));
process.env.CODEX_SERVER_NO_START='1';process.env.CODEX_BIN=path.join(temp,'not-a-cli');process.env.CODEX_DATA_DIR=temp;
process.env.WORK_DIR=temp;process.env.CODEX_RPC_LOG='0';
let gw;
try{
 const original='unknown gateway';
 for(const file of ['server.js','src/agent/agent-appserver.js']){
   assert.equal(withPocket(new URL('../../codex-mobile/'+file,import.meta.url).href,original),original);
 }
 // Exercise the actual gateway routes and runtime, with an in-memory socket and fake RPC transport.
 const {Server}=await import('../../codex-mobile/node_modules/socket.io/dist/index.js');
 const {AppServerTransport}=await import('../../codex-mobile/src/agent/app-server-transport.js');
 const connections=[],handlers=new Map(),calls=[];
 const on=Server.prototype.on;
 mock.method(Server.prototype,'on',function(event,fn){
   if(event==='connection')connections.push(fn);
   return on.call(this,event,fn);
 });
 let loaded=false,reading=null,wrongDir=false,partial=false;let transport;const answers=[];
 mock.method(AppServerTransport.prototype,'start',function(){transport=this;return this.child??={};});
 mock.method(AppServerTransport.prototype,'respond',(id,result)=>{answers.push({id,result});return true});
 mock.method(AppServerTransport.prototype,'notify',()=>{});
 mock.method(AppServerTransport.prototype,'request',async(method,params)=>{
   calls.push({method,params});
   if(method==='initialize')return {};
   if(method==='thread/read'){
     if(reading)await reading;
     return {thread:{id:params.threadId,cwd:wrongDir?'D:\\wrong':temp,status:{type:loaded?'idle':'notLoaded'}}};
   }
   if(method==='thread/resume' && params.threadId==='free'){loaded=true;return {thread:{id:'free'}};}
   if(method==='thread/unsubscribe'){loaded=false;return {status:'unsubscribed'};}
   if(method==='thread/loaded/list')return {data:[],nextCursor:partial?'more':null};
   if(method==='thread/resume' && params.threadId==='source')throw Error('thread source already has an active writer');
   if(method==='thread/fork' && params.threadId==='unavailable')throw Error('history unavailable');
   if(method==='thread/fork' && params.threadId==='source')return {thread:{id:'branch'}};
   if(method==='thread/resume' && params.threadId==='branch')return {thread:{id:'branch'}};
   if(method==='turn/start' && params.threadId==='branch')return {turn:{id:'turn-1'}};
   if(method==='thread/list'&&params.archived===true)return {data:[{id:'branch',name:'手机分支',cwd:temp}]};
   if(['turn/interrupt','thread/name/set','thread/archive','thread/unarchive'].includes(method)&&params.threadId==='branch')return {};
   throw Error('unexpected RPC: '+method);
 });
 gw=await boot();
 const socket={id:'test',deviceApproved:true,data:{},handshake:{address:'127.0.0.1',auth:{deviceToken:'test-only-device'}},
   on:(key,fn)=>handlers.set(key,fn),join(){},leave(){},emit(key,event){if(event.type==='init')this.versions=event.payload.versions}};
 for(const connect of connections)connect(socket);
 const ask=async(event,payload)=>{
   let result;await handlers.get(event)(payload,r=>{result=r});assert.ok(result,event);return result;
 };
 // A reconnect may leave a cached conflict banner, with a newly selected runtime.
 const missing=await ask('thread:select',{threadId:'unavailable',cwd:temp});
 const denied=await ask('session:fork',{threadId:missing.threadId,instanceId:missing.instanceId});
 assert.equal(denied.ok,false);assert.match(denied.error,/history unavailable/);
 assert.equal(socket.data.viewingInstanceId,missing.instanceId);
 assert.deepEqual(calls.map(c=>c.method),['initialize','thread/fork']);
 calls.length=0;
 const selected=await ask('thread:select',{threadId:'source',cwd:temp});
 assert.ok(selected.ok);assert.equal(selected.cwd,temp);
 const source={threadId:'source',instanceId:selected.instanceId};
 const lock={...source,cwd:temp,action:'acquire'};
 assert.equal(socket.versions.pocketHandoff,1);
 assert.equal((await ask('pocket:handoff',{...lock,threadId:'wrong'})).ok,false);
 assert.equal((await ask('pocket:handoff',{...lock,cwd:'wrong'})).ok,false);
 assert.equal((await ask('pocket:handoff',{...lock,instanceId:'wrong'})).ok,false);
 assert.equal(calls.length,0);
 assert.equal((await ask('pocket:handoff',lock)).state,'held');
 assert.deepEqual(calls.map(c=>c.method),['thread/read','thread/resume']);
 assert.equal(calls.at(-1).params.excludeTurns,true);calls.length=0;
 const rejected=await ask('user:message',{...source,text:'draft',clientRequestId:'test-1'});
 assert.equal(rejected.ok,false);assert.equal(rejected.errorCode,'turn_start_failed');
 assert.deepEqual(calls.map(c=>c.method),['thread/resume']);
 calls.length=0;
 assert.equal((await ask('session:fork',{...source,threadId:'stale'})).ok,false);
 assert.equal(calls.length,0);
 const branch=await ask('session:fork',{...source,ephemeral:false});
 assert.deepEqual(calls.map(c=>c.method),['thread/fork'],'fork should never resume a locked parent or send the draft');
 assert.equal(calls[0].params.threadId,'source');assert.equal(calls[0].params.cwd,temp);
 assert.equal(calls[0].params.ephemeral,false);assert.ok(calls[0].params.approvalPolicy && calls[0].params.sandbox);
 assert.ok(branch.ok);assert.equal(branch.threadId,'branch');assert.equal(branch.cwd,temp);
 assert.notEqual(branch.instanceId,source.instanceId);assert.equal(socket.data.viewingInstanceId,branch.instanceId);
 const sent=await ask('user:message',{threadId:branch.threadId,instanceId:branch.instanceId,text:'draft',clientRequestId:'test-2'});
 assert.equal(sent.receipt?.state,'submitted');
 assert.deepEqual(calls.slice(1).map(c=>[c.method,c.params.threadId]),[['thread/resume','branch'],['turn/start','branch']]);
 assert.equal((await ask('thread:select',source)).instanceId,source.instanceId);
 const target={instanceId:branch.instanceId,threadId:'branch',turnId:'turn-1'};
 transport.onMessage({id:0,method:'item/commandExecution/requestApproval',params:{...target,itemId:'item-1',command:'echo test',cwd:temp,availableDecisions:['accept','decline','cancel']}});
 const snapshot=await ask('needs-you:snapshot',{});assert.equal(snapshot.needs.length,1);
 const need=snapshot.needs[0];assert.equal(need.target.requestId,0);assert.equal(need.payload.command,'echo test');
 assert.equal((await ask('thread:select',{cwd:temp,threadId:'branch'})).instanceId,target.instanceId);
 assert.equal((await ask('pocket:handoff',{...target,action:'release',cwd:temp})).state,'busy');
 assert.ok(!calls.some(c=>c.method==='thread/unsubscribe'));
 const deny={...target,needId:need.needId,itemId:'item-1',approvalId:0,decision:'decline'};
 assert.equal((await ask('user:approval',{...deny,threadId:'source'})).ok,false);
 assert.equal(answers.length,0);const ack=await ask('user:approval',deny);assert.equal(ack.ok,true);assert.equal(ack.needId,need.needId);
 assert.deepEqual(answers,[{id:0,result:{decision:'decline'}}]);
 assert.equal((await ask('needs-you:snapshot',{})).needs.length,0);
 assert.equal((await ask('user:interrupt',{...target,turnId:'old'})).ok,false);
 assert.equal((await ask('user:interrupt',target)).ok,true);
 assert.deepEqual(calls.at(-1),{method:'turn/interrupt',params:{threadId:'branch',turnId:'turn-1'}});
 const page={threadId:'branch',cwd:temp};
 assert.equal((await ask('thread:rename',{...page,name:'手机分支'})).name,'手机分支');
 assert.equal((await ask('thread:archive',page)).threadId,'branch');
 const archived=await ask('thread:list',{cwd:temp,archived:true,limit:60});assert.equal(archived.threads[0].archived,true);
 assert.equal((await ask('thread:unarchive',page)).threadId,'branch');
 assert.deepEqual(calls.slice(-4).map(c=>c.method),['thread/name/set','thread/archive','thread/list','thread/unarchive']);
 console.log('PASS: reconnect to approval, reject wrong target, decline #0, scoped interrupt, rename, archive and restore via mocked transport');
 const free=await ask('thread:select',{cwd:temp,threadId:'free'});
 const msg={instanceId:free.instanceId,threadId:'free',cwd:temp};
 const move=async action=>(await ask('pocket:handoff',{...msg,action})).state;
 assert.ok((await ask('pocket:presence',{...msg,foreground:true})).ok);
 calls.length=0;wrongDir=true;assert.equal(await move('acquire'),'invalid');wrongDir=false;
 assert.deepEqual(calls.map(c=>c.method),['thread/read']);calls.length=0;
 assert.equal(await move('acquire'),'acquired');assert.equal(await move('acquire'),'acquired');
 assert.deepEqual(calls.map(c=>c.method),['thread/read','thread/resume','thread/read']);
 let unblock;reading=new Promise(resolve=>{unblock=resolve});const inProgress=move('release');
 assert.equal(await move('acquire'),'busy');
 const guarded=await ask('user:message',{...msg,text:'stay local',clientRequestId:'guard-test'});
 assert.equal(guarded.errorCode,'handoff_busy');unblock();reading=null;
 assert.equal(await inProgress,'released');assert.equal(await move('release'),'notHeld');
 assert.equal(await move('acquire'),'acquired');partial=true;assert.equal(await move('release'),'unknown');partial=false;
 assert.equal(await move('acquire'),'acquired');
 assert.equal(calls.filter(c=>c.method==='thread/resume').length,3);assert.ok(!calls.some(c=>c.method==='turn/start'));
 reading=new Promise(resolve=>{unblock=resolve});const late=move('release');
 await ask('thread:select',{cwd:temp,threadId:'source'});unblock();reading=null;
 assert.equal(await late,undefined);assert.equal(loaded,true);
 console.log('PASS: handoff identity, writer conflict, idle release, blocked concurrent send, resume reset, stale switch and pagination');
 assert.equal(gw.pocketVersion,3);assert.equal(socket.versions.pocketFork,1);assert.equal(socket.versions.pocketForkHistory,1);
 console.log('PASS: locked parent -> explicit fork -> manual branch send. No listener or real Codex started.');
}finally{
 gw?.stopServer();mock.restoreAll();
 if(path.dirname(temp)===path.resolve('../temp')&&path.basename(temp).startsWith('phone-bridge-test-'))fs.rmSync(temp,{recursive:true,force:true});
}
