import http from 'node:http';
import {attach} from '../bridge/history.mjs';
import {readFileSync} from 'node:fs';
import {Server} from '../../codex-mobile/node_modules/socket.io/dist/index.js';
import {spawn} from 'node:child_process';
const server=http.createServer((req,res)=>{
 if(req.url!='/auth/session'||req.method!=='POST'||req.headers['x-device-token']!=='dev_mock'||req.headers['x-auth-token']!=='testonly'){res.writeHead(401);res.end();return}
 res.writeHead(201,{'Set-Cookie':'mock=test; HttpOnly; Path=/'});res.end(JSON.stringify({deviceSecret:'mock-secret'}));
});
const io=new Server(server);
io.on('connection',s=>{
 if(s.handshake.auth.deviceToken!=='dev_mock'||s.handshake.headers.cookie!=='mock=test'||s.handshake.headers.origin!==`http://127.0.0.1:${server.address().port}`)return s.disconnect();
 s.deviceApproved=true;
 const ticket=crypto.randomUUID();let receipt;
 attach(s,(s,event,handle)=>s.on(event,handle),['mock'],()=>({sessionId:'a',cwd:'mock'}),async p=>{
   if(p.image)return {threadId:'a',image:p.image,url:'data:image/png;base64,'+readFileSync('../temp/pixel.png').toString('base64')};
   if(p.paged){
     const result={threadId:'a',revision:'b'.repeat(64),total:5};
     if(receipt&&p.checkId===receipt)return {...result,checkId:receipt,queueState:"ended",rows:[[1,"test-queue"]],before:4};
     if(p.before===3&&p.revision===result.revision)return {...result,before:0,rows:[[1,'一'],[2,'二'],[3,'三',1]]};
     if(p.revision===result.revision)return {...result,unchanged:true};
     if(p.known===4&&p.revision==='a'.repeat(64))return {...result,appendAt:4,rows:[[2,'五']]};
     return {...result,before:3,rows:[[1,'四'],[2,'五']]};
   }
   return {threadId:'a',revision:'r',...p.revision==='r'?{unchanged:true}:{rows:[[1,'你好'],[4,'a'.repeat(64)],[2,'hello']]}};
 });
 s.on('thread:select',(p,ack)=>ack({ok:p.threadId==='a'&&p.cwd==='mock',instanceId:'i1'}));
 let rejected=false;
 let attempts=0;
 s.on('pocket:handoff',(p,ack)=>{
   if(p.threadId!=='a'||p.instanceId!=='i1'||p.cwd!=='mock'||p.action!=='acquire'||Object.keys(p).length!==4)return ack({ok:false});
   if(++attempts===2)return; // simulate a lost ack, distinct from an active writer
   ack({...p,ok:true,...(attempts===1?{state:'held',queueTicket:ticket}:{state:'acquired'})});
 });
 s.on('pocket:queue',(p,ack)=>{
   if(receipt||p.threadId!=='a'||p.instanceId!=='i1'||p.cwd!=='mock'||p.queueTicket!==ticket||!p.requestId||p.confirmDesktop!==true||p.text!=='test-queue'||Object.keys(p).length!==7)return ack({ok:false});
   receipt=p.requestId;
   ack({ok:true,threadId:'a',instanceId:'i1',cwd:'mock',state:'queued',requestId:receipt});
 });
 s.on('user:message',(p,ack)=>{
   const {clientRequestId,text,instanceId,threadId}=p;
   const send=(type,payload)=>s.emit('agent:event',{type,instanceId,sessionId:threadId,payload});
   if(threadId!=='a'||instanceId!=='i1')return ack({ok:false});
   send('user_message',{clientRequestId,text});send('status',{busy:true,reason:'turn_started'});
   if(clientRequestId==='test-conflict'){
     rejected=true;send('error',{message:'turn/start 失败：thread a already has an active writer'});
     send('status',{busy:false,reason:'turn_start_failed'});
     return ack({ok:false,instanceId,threadId,errorCode:'turn_start_failed',error:'消息未被 Codex runtime 接受'});
   }
   const receipt={clientRequestId,state:'submitted',threadId};send('message_receipt',receipt);
   ack({ok:text==='test',threadId,instanceId,receipt});send('text_delta',{text:'world'});
 });
 s.on('session:fork',(p,ack)=>{
   if(!rejected||p.instanceId!=='i1'||p.threadId!=='a'||p.ephemeral!==false||Object.keys(p).length!==3)return ack({ok:false});
   ack({ok:true,cwd:'mock',sessionId:'b',threadId:'b',instanceId:'i2'});
 });
 s.on('thread:list',(p,ack)=>ack({ok:p.cwd==='mock'}));s.on('thread:history',(p,ack)=>ack({ok:true,thread:{turns:[{items:[{type:'agentMessage',text:'hello'}]}]}}));s.emit('agent:event',{type:'init',payload:{workDirs:['mock']}});
});
server.listen(0,'127.0.0.1',()=>{
 const child=spawn(process.argv[2],['-ea','-cp','tests/classes;tests/*;lib/*','org.suixing.pocket.Integration',String(server.address().port)],{stdio:'inherit',windowsHide:true,timeout:15000});
 child.on('exit',c=>{io.close();server.close();process.exitCode=c??1});
});
