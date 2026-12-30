import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import {createHistory,attach} from '../bridge/history.mjs';
const home=await fs.mkdtemp(path.resolve('../temp/pocket-test-'));
const id='00000001-0000-7000-8000-000000000000',tail='00000002-0000-7000-8000-000000000000';
const day=path.join(home,'sessions','2026','12','29'),cwd=path.join(home,'workspace');
const base=path.join(day,`rollout-2026-12-29T14-52-57-${id}.jsonl`),head=path.join(day,`rollout-2026-12-29T17-13-17-${id}_${tail}.jsonl`);
const row={cwd,rollout_path:head}; const history=createHistory(home,()=>row);
const url='data:image/png;base64,'+(await fs.readFile('../temp/pixel.png')).toString('base64');
const line=(type,payload)=>JSON.stringify({type,payload,timestamp:'2026-12-29T06:53:00.001Z'})+'\n';
const meta=history_base=>line('session_meta',{id,cwd,history_base});
const completed=item=>line('event_msg',{type:'item_completed',item,thread_id:id});
const answer=text=>completed({type:'AgentMessage',content:[{type:'Text',text}]});
const pair=line('response_item',{type:'message',role:'user',content:[{type:'input_text',text:'test'},{type:'input_image',image_url:url}]})+completed({type:'UserMessage',content:[{type:'text',text:'test'},{type:'local_image',path:'not-accessible.jpg'}]});
try {
 await fs.mkdir(day,{recursive:true}); await fs.mkdir(cwd); const preview=path.join(cwd,'preview.png');await fs.copyFile('../temp/pixel.png',preview);
 const data=meta()+pair+completed({type:'Reasoning',content:'hidden'})+completed({type:'CommandExecution',command:'example',aggregated_output:'hidden'});
 await fs.writeFile(base,data+answer('excluded'));
 await fs.writeFile(head,meta({thread_id:id,end_byte_offset:Buffer.byteLength(data)})+answer(`before ![x](${preview}) after ![external](${path.resolve('../temp/pixel.png')})`));
 const result=await history({threadId:id,cwd}); const encoded=JSON.stringify(result);
 assert(!/excluded|hidden|base64|not-accessible/.test(encoded));assert(encoded.includes('before')&&encoded.includes('after'));
 const images=result.rows.filter(r=>r[0]===4);assert.equal(images.length,2);
 for(const [,key] of images){assert.match(key,/^[a-f0-9]{64}$/);assert.equal((await history({threadId:id,cwd,image:key})).url,url)}
 assert.equal((await history({threadId:id,cwd,revision:result.revision})).unchanged,true);
 await assert.rejects(history({threadId:id,cwd:home}));await assert.rejects(history({threadId:id,cwd,image:preview}));
 await fs.appendFile(head,answer('new'));assert((await history({threadId:id,cwd,revision:result.revision})).rows.some(r=>r[1]==='new'));
 // Pagination is opt-in. Preserve whole user turns, bind every continuation to a revision.
 const req={threadId:id,cwd,paged:true};
 const checkId=crypto.randomUUID(),turn_id=crypto.randomUUID();
 await fs.appendFile(head,line('event_msg',{type:'item_completed',thread_id:id,turn_id,item:{type:'UserMessage',client_id:checkId,content:[{type:'text',text:'test'}]}}));
 const seen=await history({...req,checkId});assert.equal(seen.queueState,'seen');
 assert.equal((await history({...req,checkId:crypto.randomUUID()})).queueState,undefined);
 await fs.appendFile(head,line('event_msg',{type:'task_complete',turn_id:crypto.randomUUID()}));
 assert.equal((await history({...req,checkId})).queueState,'seen');
 await fs.appendFile(head,line('event_msg',{type:'task_complete',turn_id}));
 const end=await history({...req,checkId,revision:seen.revision});assert.ok(end.unchanged&&end.checkId===checkId&&end.queueState==='ended');
 assert.ok(!JSON.stringify(await history(req)).includes(checkId));
 for(let i=0;i<16;i++)await fs.appendFile(head,pair+answer('turn '+i));
 const full=await history({threadId:id,cwd}),first=await history(req);
 assert.equal(first.rows.filter(r=>r[0]===1).length,2);assert(first.before>0);
 assert.equal(first.total,full.rows.length);assert.equal(first.before+first.rows.length,first.total);
 assert((await history({...req,revision:first.revision})).unchanged);
 let next=first,all=first.rows;
 while(next.before){const end=next.before;next=await history({...req,revision:first.revision,before:end});assert.equal(next.before+next.rows.length,end);all=next.rows.concat(all)}
 assert.deepEqual(all,full.rows);
 for(const before of [-1,0,1.5,'5',full.rows.length+1])await assert.rejects(history({...req,before,revision:first.revision}));
 // A fork has no copied messages: its frozen prefix points to the parent's segment.
 const child='00000003-0000-7000-8000-000000000000',childFile=path.join(day,`rollout-2026-12-29T21-52-23-${child}.jsonl`);
 const childRow={cwd,rollout_path:childFile},childReq={...req,threadId:child};
 const entries=new Map([[id,row],[child,childRow]]),branches=createHistory(home,(_,key)=>entries.get(key));
 const parentHead=await fs.readFile(head,'utf8'),ordinal=(data+parentHead).split('\n').length-1;
 const snapshot={thread_id:tail,end_byte_offset:Buffer.byteLength(parentHead),end_ordinal_exclusive:ordinal};
 const forkMeta=(base=snapshot,source=id)=>line('session_meta',{id:child,cwd,forked_from_id:source,forked_from_ordinal_exclusive:ordinal,history_base:base});
 await fs.writeFile(childFile,forkMeta()+line('event_msg',{type:'thread_settings_applied'}));
 const inherited=await branches(childReq);
 assert.deepEqual(inherited,{...first,threadId:child});
 assert.deepEqual(await branches({...childReq,revision:first.revision,before:first.before}),
   {...await history({...req,revision:first.revision,before:first.before}),threadId:child});
 assert.equal((await branches({...childReq,image:images[0][1]})).url,url);
 await fs.appendFile(head,pair+answer('latest'));
 assert.deepEqual(await branches(childReq),inherited,'later parent messages stay outside the fork');
 await fs.appendFile(childFile,answer('wrong owner')+line('event_msg',{type:'item_completed',thread_id:child,item:{type:'AgentMessage',content:[{type:'Text',text:'child only'}]}}));
 const added=await branches({...childReq,known:inherited.total,revision:inherited.revision});
 assert.equal(added.appendAt,inherited.total);assert.deepEqual(added.rows,[[2,'child only']]);
 // A resumed fork may retain fork metadata on its own continuation segments.
 const continuation=path.join(day,`rollout-2026-12-29T21-55-35-${child}_00000004-0000-7000-8000-000000000000.jsonl`);
 const childData=await fs.readFile(childFile,'utf8');
 await fs.writeFile(continuation,forkMeta({thread_id:child,end_byte_offset:Buffer.byteLength(childData),end_ordinal_exclusive:ordinal+childData.split('\n').length-1}));
 entries.set(child,{cwd,rollout_path:continuation});
 assert.deepEqual(await branches({...childReq,known:inherited.total,revision:inherited.revision}),added);
 entries.set(child,childRow);
 entries.set(id,{...row,cwd:home});await assert.rejects(branches(childReq));entries.set(id,row);
 for(const invalid of [forkMeta(snapshot,child),forkMeta(snapshot,'../x'),forkMeta({...snapshot,end_ordinal_exclusive:ordinal+1}),
   forkMeta({...snapshot,end_byte_offset:Buffer.byteLength(parentHead+pair)}),forkMeta({...snapshot,end_byte_offset:snapshot.end_byte_offset-1})]){
   await fs.writeFile(childFile,invalid);await assert.rejects(branches(childReq));
 }
 console.log('PASS: fork snapshot, paging, images, parent isolation, child delta and invalid ancestry');
 const stale=await history({...req,revision:first.revision,before:first.before});assert(stale.stale&&!stale.rows);
 const delta=await history({...req,revision:first.revision,known:first.total});assert.equal(delta.appendAt,first.total);
 assert.deepEqual(full.rows.concat(delta.rows),(await history({threadId:id,cwd})).rows);
 assert.equal((await history({...req,revision:'wrong',known:first.total})).appendAt,undefined);
 await fs.appendFile(head,pair+answer('x'.repeat(98000))+answer('y'.repeat(87000)));
 const large=await history(req);assert(large.before>0&&large.rows.length===1);
 console.log('PASS: 2-turn head, backward paging, stale cursor, append, oversized turn, legacy compatibility');
 const socket={deviceApproved:false,data:{viewingInstanceId:'i'}};let handle,calls=0;
 attach(socket,(_,event,fn)=>{assert.equal(event,'pocket:history');handle=fn},[cwd],()=>({sessionId:id,cwd}),async()=>{calls++;return {rows:[]}});
 const ask=async p=>{let a;await handle(p,r=>a=r);return a};assert(!(await ask({threadId:id,cwd}))?.ok);assert.equal(calls,0);socket.deviceApproved=true;
 assert(!(await ask({threadId:tail,cwd}))?.ok);assert(!(await ask({threadId:id,cwd:home}))?.ok);assert.equal(calls,0);assert((await ask({threadId:id,cwd})).ok);
 // Large tool traces used to force a full thread:history transfer, blocking other ACKs.
 const big=crypto.randomUUID(),log=path.join(day,`rollout-2026-12-29T23-00-00-${big}.jsonl`);
 const bigReq={threadId:big,cwd,paged:true};
 const bigHistory=createHistory(home,(_,key)=>key===big?{cwd,rollout_path:log}:row);
 const trace=line('response_item',{type:'function_call_output',output:'z'.repeat(1024*1024)});
 await fs.writeFile(log,line('session_meta',{id:big,cwd}));
 for(let i=0;i<65;i++)await fs.appendFile(log,trace);
 const msg=(type,text)=>line('event_msg',{type:'item_completed',thread_id:big,item:{type,content:[{type:type==='UserMessage'?'text':'Text',text}]}});
 const prefix=msg('UserMessage','界').split('界')[0];
 const fill=524287-(((await fs.stat(log)).size+Buffer.byteLength(prefix))%524288);
 await fs.appendFile(log,' '.repeat(fill)+msg('UserMessage','界')+msg('AgentMessage','ok')+'{"type":');
 const [largePage,again,other]=await Promise.all([bigHistory(bigReq),bigHistory(bigReq),bigHistory(req)]);
 assert.deepEqual(largePage.rows,[[1,'界'],[2,'ok']]);assert.deepEqual(again,largePage);assert.equal(other.threadId,id);
 assert.equal((await bigHistory({...bigReq,revision:largePage.revision})).unchanged,true);
 await fs.appendFile(log,'"event_msg","payload":{"type":"task_complete"}}\n'+msg('AgentMessage','later'));
 const change=await bigHistory({...bigReq,known:2,revision:largePage.revision});
 assert.equal(change.appendAt,2);assert.deepEqual(change.rows,[[2,'later']]);
 await fs.truncate(log,513*1024*1024);
 attach(socket,(_,event,fn)=>{handle=fn},[cwd],()=>({sessionId:big,cwd}),bigHistory);
 const bounded=await ask(bigReq);assert.equal(bounded.ok,false);assert.equal(bounded.standardRequired,false);
 console.log('PASS: >64 MiB paged sync, concurrent reads, UTF-8 boundary, partial tail, delta and bounded refusal');
 // Replacing a README preview must never return the new file under an old image key.
 const original=images[1][1];await fs.appendFile(preview,Buffer.from([0]));
 await assert.rejects(history({...req,image:original}));
 const refreshed=await history({threadId:id,cwd});
 const changedKey=refreshed.rows.filter(r=>r[0]===4)[1][1];assert.notEqual(changedKey,original);
 assert.equal((await history({...req,image:images[0][1]})).url,url);
 assert.notEqual((await history({...req,image:changedKey})).url,url);
 await fs.unlink(preview);await assert.rejects(history({...req,image:changedKey}));
 console.log('PASS: replaced and deleted workspace previews, stable inline image key');
 await fs.appendFile(head,line('event_msg',{type:'thread_rolled_back'}));
 attach(socket,(_,event,fn)=>{handle=fn},[cwd],()=>({sessionId:id,cwd}),history);
 assert.equal((await ask(req)).standardRequired,true);assert.equal((await ask({...req,cwd:home})).standardRequired,false);
 console.log('PASS: split history, inline & workspace images, version checks, device/workspace/thread isolation');
} finally {if(path.dirname(home)===path.resolve('../temp')&&path.basename(home).startsWith('pocket-test-'))await fs.rm(home,{recursive:true,force:true})}
