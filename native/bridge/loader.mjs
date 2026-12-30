// Narrow add-on for the pinned companion gateway. Leave upstream files untouched.
import {registerHooks} from 'node:module';
import {createHash} from 'node:crypto';
const entry=new URL('../../codex-mobile/server.js',import.meta.url).href;
const runtime=new URL('../../codex-mobile/src/agent/agent-appserver.js',import.meta.url).href;
const handoff=new URL('./handoff.mjs',import.meta.url).href;
const extension=new URL('./history.mjs',import.meta.url).href;
const digest=source=>createHash('sha256').update(source).digest('hex');
export function withPocket(url,source){
 if(url===runtime && digest(source)==='6b88b82bb7e218a879fc37837aff6fb139ab1687010cb2a6ebed64ea3fe7ccfd'){
   // Fork needs the RPC connection, not write access to the parent. Keep the original
   // target checks, sandbox, approval policy and normal send/resume path intact.
   const text=Buffer.from(source).toString('utf8');
   const patched=text.replace(/(async forkThread\(options = \{\}\) \{\s*)await this.ensureReady\(\);/,
     '$1await this.ensureInitialized();')
     .replace('ensureReady() {',`ensureReady() {
       if(this.pocketMoving==='release')return Promise.reject(new Error('随行正在归还会话'));`)
     .replace("const resumed = await this.request('thread/resume', resumeParams);",`const moving=this.pocketMoving==='acquire';
        if(moving)resumeParams.excludeTurns=true;
        const resumed = await this.request('thread/resume', resumeParams, moving?{timeoutMs:8500,maxBackpressureRetries:0}:{});
        if(moving && resumed?.thread?.id!==this.sessionId)throw Error('Unexpected thread');`);
   return patched===text?source:patched+'\nexport const pocketForkVersion=1;\n';
 }
 if(url!==entry||digest(source)!=='b0e72c79cf7bf2f498365bb0b966f16c91ca8bda14aa42596f4bb6a32dbae7b7')return source;
 const text=Buffer.from(source).toString('utf8');
 // Foreground mode: Enter must never approve whichever device arrived last.
 const patched=text.replace('if (shouldStartServer && process.stdin.isTTY) {','if (false) {')
   .replace(/        console\.log\(`   设备 ID:[\s\S]*?\n        console\.log\('===/,
     "        console.log('请核对手机设备码，另开终端运行 node suixing.mjs approve <设备码>');\n        console.log('===")
   .replaceAll('设备 ${deviceToken}', '设备 …${deviceToken.slice(-8)}')
   .replace(/  if \(AUTH_TOKEN\) console\.log\(`   AUTH_TOKEN:[^\n]+\n  else console\.log\(`   AUTH_TOKEN:[^\n]+/, "  console.log('   配对：请另开终端运行 node suixing.mjs pair');")
   .replace('const AUTH_TOKEN = CFG.AUTH_TOKEN;', 'const AUTH_TOKEN = CFG.AUTH_TOKEN; delete process.env.AUTH_TOKEN;')
   .replace('appServerHost = new AppServerHost({',`appServerHost = new AppServerHost({
      ...(versions.pocketHandoff?{spawnImpl:phoneSpawn}:{}),`)
   .replace(/(      if \(\s+receiptClaim\?\.kind === 'owner'\s+&& !messageReceiptLedger\.bindRuntime)/,`      if(ai.pocketMoving)return {ok:false,errorCode:'handoff_busy',error:'正在接续或归还会话，消息未发送'};
      ai.pocketDispatchCount=(ai.pocketDispatchCount||0)+1;
      try{
$1`)
   .replace(/(      return result;)(\s+\}\)\(\);\s+let result;)/,`$1
      }finally{ai.pocketDispatchCount--}$2`);
 if(!patched.includes('node suixing.mjs approve')||!patched.includes('ai.pocketDispatchCount--')||!patched.includes('if(ai.pocketMoving)')||!patched.includes('spawnImpl:phoneSpawn'))throw Error('Unexpected gateway layout');
 return patched+`\nimport {attach as attachPocketHistory} from ${JSON.stringify(extension)};
 import * as pocketRuntime from ${JSON.stringify(runtime)};
 export const pocketHttpServer=httpServer;
 export const pocketVersion=3;versions.pocket=pocketVersion;
 versions.pocketFork=pocketRuntime.pocketForkVersion??0;
 versions.pocketForkHistory=1;
 import {attachHandoff,phoneSpawn} from ${JSON.stringify(handoff)};
 if(versions.pocketFork===1&&(!shouldStartServer||versions.codex==='codex-cli 0.163.0-alpha.11.2')){
   versions.pocketHandoff=1;
   io.on('connection',socket=>attachHandoff(socket,on,shouldStartServer?workDirs:[WORK_DIR],routeInstance,needsYouRegistry,io));
 }
 io.on('connection',socket=>attachPocketHistory(socket,on,workDirs,routeInstance));\n`;
}
export async function boot(){
 const hook=registerHooks({load(url,context,next){const r=next(url,context);if(url!==entry&&url!==runtime)return r;
   const source=withPocket(url,r.source);
   if(source===r.source)throw Error('Gateway source mismatch. Restore the pinned files with LF line endings.');
   return {...r,source}}});
 try{return await import(entry)}finally{hook.deregister()}
}
