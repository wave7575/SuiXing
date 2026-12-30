// Separate, short-lived connection: no experimental capability on the ordinary gateway.
import {spawn} from 'node:child_process';
import {readFileSync} from 'node:fs';
import {permits} from './queue-policy.mjs';
import {AppServerTransport} from '../../codex-mobile/src/agent/app-server-transport.js';
import {dataFile} from '../../codex-mobile/src/shared/data-dir.js';
const uuid=/^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/;
export function queueAllowed(socket){
  try{
    return permits(readFileSync(dataFile('queue.flag'),'utf8').trim(),socket);
  }catch{return false;}
}
export function validQueue(p){
  return p.confirmDesktop===true&&typeof p.requestId==='string'&&uuid.test(p.requestId)&&
    typeof p.threadId==='string'&&uuid.test(p.threadId)&&typeof p.text==='string'&&p.text.length<=4000&&
    !!p.text.trim()&&!p.text.includes('\0')&&!('attachments' in p);
}
function queueSpawn(bin,args,opts){return spawn(bin,args,{...opts,windowsHide:true});}
export async function submitQueue(a,p,valid,dir){
  const t=new AppServerTransport({codexBin:a.codexBin,cwd:a.cwd,spawnImpl:queueSpawn});
  const rpc=(method,params)=>t.request(method,params,{timeoutMs:5000});
  let attempted=false;
  try{
    t.start();
    await rpc('initialize',{clientInfo:{name:'suixing_queue',version:'1.0'},capabilities:{experimentalApi:true}});
    t.notify('initialized',{});
    const {threadId,text,requestId}=p;
    const {thread}=await rpc('thread/read',{threadId,includeTurns:false});
    if(!valid()||thread?.id!==threadId||!dir(thread.cwd)||dir(thread.cwd)!==dir(a.cwd)||thread.status?.type!=='notLoaded')return 'rejected';
    const list=await rpc('thread/queue/list',{threadId,limit:1});
    if(!valid()||!Array.isArray(list?.data)||list.data.length||list.nextCursor!=null)return 'rejected';
    // Never resume the thread or retry an ambiguous write. Do not forward queue contents.
    attempted=true;
    const {queuedSubmission:q}=await rpc('thread/queue/add',{threadId,clientUserMessageId:requestId,input:[{type:'text',text}]});
    return typeof q?.id==='string'&&uuid.test(q.id)&&q.clientUserMessageId===requestId&&q.input?.length===1&&
      q.input[0].type==='text'&&q.input[0].text===text?'queued':'unknown';
  }catch{return attempted?'unknown':'rejected';}
  finally{
    if(t.child){
      const timer=setTimeout(()=>t.dispose(),2500);timer.unref();
      t.child.once('close',()=>{clearTimeout(timer);t.dispose()});t.child.stdin.end();
    }else t.dispose();
  }
}
