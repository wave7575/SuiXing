// Only the companion's own app-server connection can be unsubscribed here.
import {randomUUID} from 'node:crypto';
import {queueAllowed,submitQueue,validQueue} from './queue.mjs';
import {spawn} from 'node:child_process';
import {win32 as paths} from 'node:path';
import {setTimeout as pause} from 'node:timers/promises';
export function phoneSpawn(bin,args,options){
  if(args.length===1 && args[0]==='app-server')args=[...args,'-c','thread_unload_delay_secs=2'];
  return spawn(bin,args,options);
}
const dir=s=>typeof s==='string'&&paths.isAbsolute(s)?paths.resolve(s.replace(/^\\\\\?\\/,'')).toLowerCase():null;
const options={timeoutMs:4000,maxBackpressureRetries:0};
function idle(a,registry){
  const needs=registry.snapshot().needs;
  return !a.disposed && !a.busy && !a.currentTurnId && !a.pocketDispatchCount &&
    a.pendingApprovals.size===0 && a.inputQueue.length===0 && a.backpressureRetries.size===0 &&
    Array.isArray(needs) && needs.every(n=>n.target && (n.target.threadId||n.target.instanceId) &&
      n.target.threadId!==a.sessionId && n.target.instanceId!==a.instanceId);
}
// Recheck after each potentially slow read. notLoaded describes this process only.
async function move(a,action,registry,valid){
  if(a.pocketMoving || !valid() || !idle(a,registry))return 'busy';
  a.pocketMoving=action;
  try{
    const threadId=a.sessionId;
    await a.ensureInitialized();
    if(!valid()||!idle(a,registry))return 'busy';
    const {thread}=await a.request('thread/read',{threadId,includeTurns:false},options);
    if(!valid()||!idle(a,registry))return 'busy';
    if(thread?.id!==threadId||!dir(thread.cwd)||dir(thread.cwd)!==dir(a.cwd))return 'invalid';
    const state=thread.status?.type;
    if(state==='notLoaded')a.ready=null;
    else if(state!=='idle')return 'busy';
    if(action==='acquire'){
      await a.ensureReady();
      return valid()&&idle(a,registry)?'acquired':'unknown';
    }
    if(state==='notLoaded')return 'notHeld';
    // No evidence the selected runtime owns this subscription: never guess or force.
    if(!a.ready)return 'unknown';
    // Even if the reply is lost, the next send must resume and check ownership again.
    a.ready=null;
    const result=await a.request('thread/unsubscribe',{threadId},options);
    if(result?.status!=='unsubscribed')return 'unknown';
    const deadline=Date.now()+5500;
    do{
      await pause(350);
      if(a.disposed||a.busy||a.ready)return 'unknown';
      const page=await a.request('thread/loaded/list',{},options);
      if(!Array.isArray(page?.data)||page.nextCursor!=null||!page.data.every(id=>typeof id==='string'))return 'unknown';
      if(!page.data.includes(threadId))return 'released';
    }while(Date.now()<deadline);
    return 'unknown';
  }catch(err){
    return action==='acquire'&&/already has an active writer/i.test(err?.message)?'held':'unknown';
  }finally{a.pocketMoving=null;}
}
export function attachHandoff(socket,on,dirs,route,registry,io,grace=15000,enabled=queueAllowed,enqueue=submitQueue){
  const matches=(a,p)=>!!a && !a.disposed && route(p.instanceId)===a && a.instanceId===p.instanceId &&
    typeof p.threadId==='string' && !!p.threadId && a.sessionId===p.threadId && a.cwd===p.cwd && dirs.includes(p.cwd);
  const selected=(a,p)=>socket.deviceApproved===true && socket.connected!==false && matches(a,p) && socket.data.viewingInstanceId===p.instanceId;
  const viewed=(a,except)=>{
    for(const s of io.sockets.sockets.values()){
      if(s!==except && s.data.viewingInstanceId===a.instanceId && s.data.pocketAway!==a.instanceId)return true;
    }
    return false;
  };
  // Schedule only for a view explicitly registered by the native app. Never interrupt a turn.
  let current=null,grant=null;
  function leave(){
    grant=null;
    const view=current;if(!view)return;
    current=null;
    const {a,p}=view;socket.data.pocketAway=p.instanceId;
    clearTimeout(a.pocketTimer);
    const valid=()=>matches(a,p)&&!viewed(a);
    function schedule(remaining){
      a.pocketTimer=setTimeout(async()=>{
        try{
          if(!valid())return;
          if(!a.ready&&!a.pocketMoving&&!a.pocketDispatchCount&&!a.busy)return;
          const result=await move(a,'release',registry,valid);
          if(result==='busy'&&remaining>0&&valid())schedule(remaining-1);
        }catch{/* Unknown state: leave ownership alone. */}
      },grace);a.pocketTimer.unref();
    }
    schedule(40);
  }
  socket.on('disconnect',leave);
  on(socket,'pocket:presence',(p,ack)=>{
    const a=route(p?.instanceId);
    if(!selected(a,p)||typeof p.foreground!=='boolean')return ack?.({ok:false});
    if(current?.a!==a)leave();
    current={a,p:{threadId:p.threadId,instanceId:p.instanceId,cwd:p.cwd}};
    socket.data.pocketAway=null;clearTimeout(a.pocketTimer);
    if(!p.foreground)leave();
    ack?.({ok:true});
  });
  on(socket,'pocket:handoff',async(p,ack)=>{
    grant=null;
    if(typeof ack!=='function')return;
    const a=route(p?.instanceId);
    if(!selected(a,p)||!['acquire','release'].includes(p.action))return ack({ok:false});
    const {threadId,instanceId,cwd,action}=p;
    const valid=()=>selected(a,p)&&socket.data.pocketAway!==instanceId&&!viewed(a,socket);
    let state='unknown';
    try{state=await move(a,action,registry,valid);}catch{}
    if(!selected(a,p))return ack({ok:false});
    const result={ok:true,threadId,instanceId,cwd,action,state};
    if(state==='held'&&current?.a===a&&valid()&&idle(a,registry)){
      if(enabled(socket)){
        result.queueTicket=randomUUID();
        grant={a,threadId,instanceId,cwd,ticket:result.queueTicket,expires:Date.now()+120000};
      }else result.queueDisabled=true;
    }
    ack(result);
  });
  // A ticket is proof of one recent conflict, not permission to switch targets or retry.
  on(socket,'pocket:queue',async(p,ack)=>{
    if(typeof ack!=='function')return;
    const g=grant;
    if(!g||p?.queueTicket!==g.ticket)return ack({ok:false});
    grant=null;
    const {a,threadId,instanceId,cwd}=g, requestId=p.requestId;
    if(!validQueue(p)||threadId!==p.threadId||instanceId!==p.instanceId||cwd!==p.cwd)return ack({ok:false});
    const respond=state=>ack({ok:true,threadId,instanceId,cwd,requestId,state});
    const view=current;
    const valid=()=>current===view&&view?.a===a&&Date.now()<g.expires&&selected(a,g)&&!viewed(a,socket)&&
      socket.data.pocketAway!==instanceId&&idle(a,registry)&&!a.ready&&enabled(socket);
    if(a.pocketMoving||!valid())return respond('rejected');
    a.pocketMoving='queue';
    let state='unknown';
    try{state=await enqueue(a,p,valid,dir);}catch{}finally{a.pocketMoving=null;}
    respond(state);
  });
}
