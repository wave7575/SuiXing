// Read-only projection. No caller-supplied filenames, URLs, commands or remote fetches.
import fs from 'node:fs/promises';
import path from 'node:path';
import {homedir} from 'node:os';
import {DatabaseSync} from 'node:sqlite';
import {createHash} from 'node:crypto';
const uuid=/^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/;
const sha=s=>createHash('sha256').update(s).digest('hex');
const plain=p=>path.normalize(p.replace(/^\\\\\?\\/,''));
const equal=(a,b)=>plain(a).toLowerCase()===plain(b).toLowerCase();
class StandardHistoryRequired extends Error {}
const check=b=>{if(!b)throw Error('history unavailable')};
const inside=(root,file)=>{const rel=path.relative(root,file);return rel&&!rel.startsWith('..')&&!path.isAbsolute(rel)};
const picture=/^data:image\/(?:png|jpeg|gif|webp);base64,/i;
const maxImage=6*1024*1024;
function lookup(home,id){
 const db=new DatabaseSync(path.join(home,'state_5.sqlite'),{readOnly:true});
 try{return db.prepare('SELECT cwd,rollout_path FROM threads WHERE id=? AND archived=0').get(id)}finally{db.close()}
}
async function parentFile(root,dir,id,segment){
 check(uuid.test(segment));const stamp=new Date(parseInt(segment.replaceAll('-','').slice(0,12),16));
 const other=path.join(root,String(stamp.getFullYear()),String(stamp.getMonth()+1).padStart(2,'0'),String(stamp.getDate()).padStart(2,'0'));
 const suffix=`-${id}${segment===id?'':'_'+segment}.jsonl`;
 for(const folder of new Set([dir,other])){
   const matches=(await fs.readdir(folder)).filter(n=>n.startsWith('rollout-')&&n.endsWith(suffix));
   if(matches.length===1)return path.join(folder,matches[0]);
 }throw Error('missing history segment');
}
async function segments(home,id,cwd,head,resolve){
 let owner=id,ordinal;const ancestry=new Set([id]);
 const root=await fs.realpath(path.join(home,'sessions'));let file=plain(head),end,total=0;const files=[],seen=new Set();
 while(file){
   check(inside(root,file)&&!seen.has(file)&&files.length<32);seen.add(file);
   check(/^\d{4}[\\/]\d\d[\\/]\d\d[\\/]rollout-[\dT-]+-[a-f0-9-]+(?:_[a-f0-9-]+)?\.jsonl$/.test(path.relative(root,file)));
   const name=path.basename(file),firstSegment=name.endsWith(`-${owner}.jsonl`);
   const suffix=name.split('_').at(-1).slice(0,-6);
   check(firstSegment||uuid.test(suffix)&&name.endsWith(`-${owner}_${suffix}.jsonl`));
   check(equal(await fs.realpath(file),file));
   const stat=await fs.stat(file);const length=end??stat.size; total+=length;
   check(stat.isFile()&&Number.isSafeInteger(length)&&length>0&&length<=stat.size);
   check(total<=512*1024*1024); // A size limit must never request a much larger, unpaged download.
   const fd=await fs.open(file,'r');let first;
   try{     for(const limit of [65536,1048576]){
       const buf=Buffer.alloc(Math.min(length,limit));const {bytesRead}=await fd.read(buf,0,buf.length,0);const stop=buf.indexOf(10);
       if(stop>0&&stop<bytesRead){first=JSON.parse(buf.toString('utf8',0,stop));break}
     }check(first);}finally{await fd.close()}
   const meta=first.payload;check(first.type==='session_meta'&&meta.id===owner&&equal(meta.cwd,cwd));
   files.unshift({file,length,mtime:stat.mtimeMs,owner,ordinal});const base=meta.history_base;if(!base)break;
   // Only a fork's initial segment may cross an owner boundary. Later segments
   // can repeat fork metadata but refer back to the same branch first.
   if(firstSegment&&meta.forked_from_id!=null){
     const parent=meta.forked_from_id;
     check(typeof parent==='string'&&uuid.test(parent)&&!ancestry.has(parent));
     const row=resolve(home,parent);check(row&&equal(row.cwd,cwd));
     check(Number.isSafeInteger(meta.forked_from_ordinal_exclusive)&&meta.forked_from_ordinal_exclusive===base.end_ordinal_exclusive);
     ancestry.add(parent);owner=parent;
   }
   ordinal=base.end_ordinal_exclusive;
   if(ordinal!==undefined)check(Number.isSafeInteger(ordinal)&&ordinal>0);
   end=base.end_byte_offset;check(Number.isSafeInteger(end));file=await parentFile(root,path.dirname(file),owner,base.thread_id);
 }return files;
}
async function preview(cwd,raw){
 // Only local image references emitted in assistant messages inside this exact workspace.
 if(!/^[A-Za-z]:[\\/]/.test(raw)||raw.slice(2).includes(':')||!(/\.(?:png|jpe?g|gif|webp)$/i.test(raw)))return;
 const file=path.resolve(raw);if(!inside(cwd,file)||path.relative(cwd,file).split(path.sep).some(x=>x.startsWith('.')))return;
 if(!equal(await fs.realpath(file),file)||!inside(await fs.realpath(cwd),file))return;
 const st=await fs.stat(file);if(!st.isFile()||st.nlink!==1||!st.size||st.size>maxImage)return;
 return {file,stamp:`${st.size}:${st.mtimeMs}:${st.ino}`};
}
async function readPicture(cwd,source){
 if(typeof source==='string')return source;
 const now=await preview(cwd,source.file);check(now?.stamp===source.stamp);
 const b=await fs.readFile(now.file);check(b.length<=maxImage);
 const h=b.toString('hex',0,12);const type=h.startsWith('89504e470d0a1a0a')?'png':h.startsWith('ffd8ff')?'jpeg':h.startsWith('47494638')?'gif':h.startsWith('52494646')&&h.endsWith('57454250')?'webp':null;
 check(type);return `data:image/${type};base64,${b.toString('base64')}`;
}
// Stream only the verified snapshot prefix. Split on bytes so UTF-8 and fork offsets
// survive chunk boundaries. Ignore a live partial last record, never a truncated fork.
async function* records(file,length,ordinal){
 const fd=await fs.open(file,'r');
 try{
   const chunk=Buffer.allocUnsafe(512*1024),parts=[];let offset=0,pending=0;
   while(offset<length){
     const {bytesRead:n}=await fd.read(chunk,0,Math.min(chunk.length,length-offset),offset);
     check(n>0);offset+=n;
     let start=0;
     while(start<n){
       const end=chunk.subarray(0,n).indexOf(10,start);
       const part=chunk.subarray(start,end<0?n:end);
       pending+=part.length;check(pending<=32*1024*1024);
       if(end<0){parts.push(Buffer.from(part));break}
       const line=parts.length?Buffer.concat([...parts,part],pending):part;
       parts.length=0;pending=0;start=end+1;
       yield line.toString('utf8');
     }
   }
   if(ordinal!==undefined)check(pending===0);
 }finally{await fd.close()}
}
async function project(files,cwd){
 const receipts=new Map(),ends=new Map(),target=files.at(-1).owner;
 const rows=[],turns=new Set(),images=new Map();let candidate,bytes=0;
 function push(k,text){if(!text)return;bytes+=text.length;check(bytes<2000000&&rows.length<20000);rows.push([k,text])}
 function image(value){
   if(!value||typeof value==='string'&&(!picture.test(value)||value.length>8*1024*1024)){push(5,'图片不存在、太大或不在工作区内');return}
   const key=sha(typeof value==='string'?value:JSON.stringify(value));images.set(key,value);push(4,key);
 }
 function tool(label){const last=rows.at(-1);if(last?.[0]===3){last[2]++;if(last[1].length<1200)last[1]+='\n'+label}else rows.push([3,label,1])}
 async function reply(text){
   let from=0;
   for(const m of text.matchAll(/!\[[^\]\n]{0,200}\]\(([^\n)]{1,1024})\)/g)){
     if(!/^[A-Za-z]:[\\/]/.test(m[1]))continue;
     push(2,text.slice(from,m.index).trim());from=m.index+m[0].length;
     image(await preview(cwd,m[1]).catch(()=>null));
   }push(2,text.slice(from).trim());
 }
 let lineCount=0;
 for(const {file,length,owner,ordinal} of files){
   for await(const line of records(file,length,ordinal)){
     lineCount++;if(!line.trim())continue;
     const {type,payload:p,timestamp}=JSON.parse(line);
     if(type==='response_item'&&p.type==='message'&&p.role==='user'){
       const parts=p.content??[];candidate={time:Date.parse(timestamp),text:parts.find(x=>x.type==='input_text')?.text,images:parts.filter(x=>x.type==='input_image').map(x=>x.image_url)};
     }
     if(type!=='event_msg')continue;
     if(['thread_rolled_back','user_message'].includes(p.type))throw new StandardHistoryRequired(); // legacy/rollback: use standard history instead
     // Match on the actual client and turn IDs, never message text or row position.
     if(owner===target&&typeof p.turn_id==='string'&&p.turn_id&&(!p.thread_id||p.thread_id===owner)){
       if(p.type==='task_complete'||p.type==='turn_aborted')ends.set(p.turn_id,p.type==='task_complete'?'ended':'aborted');
       if(p.type==='item_completed'&&p.thread_id===owner&&p.item?.type==='UserMessage'&&uuid.test(p.item.client_id))receipts.set(p.item.client_id,p.turn_id);
     }
     if(p.type!=='item_completed'||p.thread_id!==owner)continue;
     const item=p.item;
     switch(item.type){
       case 'UserMessage':{
         turns.add(rows.length);
         const parts=item.content??[],text=parts.find(b=>b.type==='text')?.text;
         const paired=candidate&&text===candidate.text&&Math.abs(Date.parse(timestamp)-candidate.time)<2000&&parts.filter(b=>['image','local_image'].includes(b.type)).length===candidate.images.length;
         let i=0;
         for(const part of parts){
           if(part.type==='text'){
             let t=part.text.trim();if(t.startsWith('# Files mentioned')&&t.includes('## My request:'))t=t.slice(t.indexOf('## My request:')+14).trim();
             push(1,t);
           }else if(['image','local_image'].includes(part.type)){image(part.image_url||part.url||(paired&&candidate.images[i]));i++}
           else if(['mention','skill'].includes(part.type))push(1,'@'+part.name);
         }candidate=null;break;
       }
       case 'AgentMessage':for(const c of item.content??[])if(c.type==='Text')await reply(c.text);break;
       case 'CommandExecution':tool('终端 · '+String(item.status||'完成').slice(0,50));break;
       case 'FileChange':tool('修改文件');break;
       case 'ImageView':tool('查看图片');break;
       case 'McpToolCall':tool(String(item.tool||'工具').slice(0,120));break;
       case 'WebSearch':tool('搜索 · '+String(item.query||'').slice(0,120));break;
     }
   }
   // A snapshot must end on the recorded complete line, not a later parent turn.
   if(ordinal!==undefined)check(lineCount===ordinal);
 }
 if(!rows.some(r=>r[0]===1||r[0]===2))throw new StandardHistoryRequired();
 return {rows,turns,images,receipts,ends,revision:sha(JSON.stringify(rows))};
}
// Coordinates are absolute row offsets in one immutable revision. A page never
// includes image bodies. Prefer complete turns, but bound oversized turns by row.
function windowOf(entry,id,revision,before,known){
 const {rows,turns}=entry,total=rows.length;
 const result={threadId:id,revision:entry.revision,total};
 const older=before!==undefined;
 if(older){
   check(Number.isSafeInteger(before)&&before>0&&typeof revision==='string');
   if(revision!==entry.revision)return {...result,stale:true};
   check(before<=total);
 }else if(revision===entry.revision)return {...result,unchanged:true};
 const end=older?before:total;let start=end,bytes=0,count=0;
 while(start){
   const size=Buffer.byteLength(JSON.stringify(rows[start-1]))+1;
   if(start<end && bytes+size>(older?98304:49152))break;
   bytes+=size;start--;
   if(turns.has(start)&&++count>=(older?8:2))break;
 }
 // Only send a delta if the whole previous prefix is identical. Never mix edits,
 // rollbacks, or a different snapshot with a cached tail.
 if(!older&&Number.isSafeInteger(known)&&known>0&&known<total&&known>=start&&
    typeof revision==='string'&&revision.length===64&&sha(JSON.stringify(rows.slice(0,known)))===revision){
   return {...result,appendAt:known,rows:rows.slice(known)};
 }
 return {...result,before:start,rows:rows.slice(start,end)};
}
export function createHistory(home=process.env.CODEX_HOME||path.join(homedir(),'.codex'),resolve=lookup){
 const cache=new Map(),pending=new Map();let active=0;
 async function load(key,stamp,files,cwd){
   const current=pending.get(key);
   if(current?.stamp===stamp)return current.promise;
   const job={stamp,promise:project(files,cwd).then(content=>{
     // Count retained data, not discarded tool output or old message envelopes.
     let size=2*JSON.stringify(content.rows).length;
     for(const image of content.images.values())size+=typeof image==='string'?image.length:2048;
     const entry={...content,stamp,when:Date.now(),size};
     if(pending.get(key)===job){
       cache.delete(key);cache.set(key,entry);
       let used=0;for(const [k,v] of [...cache].reverse()){
         if(Date.now()-v.when>60000||used+v.size>64*1024*1024)cache.delete(k);
         else used+=v.size;
       }
     }
     return entry;
   })};
   pending.set(key,job);
   try{return await job.promise}finally{if(pending.get(key)===job)pending.delete(key)}
 }
 return async function history({threadId:id,cwd,image,revision,paged,before,known,checkId}){
   check(typeof id==='string'&&uuid.test(id)&&typeof cwd==='string'&&active<4);active++;
   try{
     const row=resolve(home,id);check(row&&equal(row.cwd,cwd));const key=id+'\0'+cwd;
     let entry=cache.get(key);const files=await segments(home,id,cwd,row.rollout_path,resolve);
     const stamp=sha(JSON.stringify(files));
     // An image fetch still validates the session snapshot and the source file.
     // The 60 s metadata refresh is for history, not for re-reading the same bytes.
     if(!entry||entry.stamp!==stamp||(image===undefined&&Date.now()-entry.when>60000)){
       entry=await load(key,stamp,files,cwd);
     }
     if(image!==undefined){
       check(typeof image==='string'&&entry.images.has(image));
       const source=entry.images.get(image);
       try{return {threadId:id,image,url:await readPicture(cwd,source)}}
       catch(err){
         // A regenerated preview needs a fresh row key on the next history sync.
         // Never serve a replacement file under an obsolete reference.
         if(cache.get(key)===entry&&typeof source!=='string')cache.delete(key);
         throw err;
       }
     }
     if(paged===true){
       const result=windowOf(entry,id,revision,before,known);
       if(before===undefined&&typeof checkId==='string'&&uuid.test(checkId)&&entry.receipts.has(checkId)){
         result.checkId=checkId;result.queueState=entry.ends.get(entry.receipts.get(checkId))??'seen';
       }
       return result;
     }
     return {threadId:id,revision:entry.revision,...(revision===entry.revision?{unchanged:true}:{rows:entry.rows})};
   }finally{active--}
 };
}
const read=createHistory();
export function attach(socket,on,workDirs,route,history=read){
 on(socket,'pocket:history',async (p,ack)=>{
   if(typeof ack!=='function')return;
   const allowed=()=>{const agent=route(socket.data.viewingInstanceId);return socket.deviceApproved===true&&workDirs.includes(p?.cwd)&&agent&&agent.cwd===p.cwd&&agent.sessionId===p.threadId};
   try{
     check(allowed());const at=performance.now();const data=await history(p);check(allowed());
     const timing=p.paged===true?{serverMs:Math.round(performance.now()-at),rowBytes:data.rows?Buffer.byteLength(JSON.stringify(data.rows)):0}:{};
     ack({ok:true,...data,...timing});
   }
   catch(err){ack({ok:false,error:'history unavailable',standardRequired:err instanceof StandardHistoryRequired&&!!allowed()})}
 });
}
