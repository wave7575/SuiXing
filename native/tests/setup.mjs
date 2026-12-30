import assert from 'node:assert/strict';
import {mkdtempSync,mkdirSync,rmSync,existsSync,readFileSync} from 'node:fs';
import {join,resolve} from 'node:path';
import {once} from 'node:events';
import {boot} from '../bridge/loader.mjs';
import {spawnSync} from 'node:child_process';
import {configure,run,qrRows} from '../../suixing.mjs';
import {encodeQr} from '../../codex-mobile/src/shared/qrcode.js';
import {encodePng} from '../../codex-mobile/src/shared/png.js';
import {selectPending} from '../../scripts/pending.mjs';

const tmp=mkdtempSync(resolve('../temp/setup-test-'));
const workspace=join(tmp,'示例, project');
const origin='https://pc.demo.ts.net';
const init=['init',origin,process.execPath,workspace];
const cli=(...args)=>run(args,join(tmp,'app','state'));
let gateway;
try {
  mkdirSync(workspace);
  for(const bad of ['http://pc.demo.ts.net',origin+'/path',origin+'@example.org','https://example.org'])
    await assert.rejects(cli('init',bad,process.execPath,workspace));
  await assert.rejects(cli('init',origin,process.execPath,tmp));
  await cli(...init);
  await assert.rejects(cli(...init));
  const data=join(tmp,'app','state','data');
  const config=JSON.parse(readFileSync(join(tmp,'app','state','config.json')));
  const token=readFileSync(join(data,'enrollment-token'),'utf8');
  assert.equal(token.length,43);
  assert.ok(!JSON.stringify(config).includes(token));
  const png=encodePng(encodeQr(origin+'/?token='+token).matrix);
  assert.equal(png.subarray(1,4).toString(),'PNG');
  // Feed the terminal's half-block output (including the quiet zone) into Android's decoder.
  for(const host of [origin,'https://'+'p'.repeat(60)+'.demo.ts.net']){
    const result=spawnSync(process.argv[2],['-ea','-cp','tests/classes;tests/*;lib/*','org.suixing.pocket.QrTest'],{
      input:[host,token,...qrRows(host,token)].join('\n'),encoding:'utf8',windowsHide:true,timeout:10000});
    assert.equal(result.status,0,result.stderr||'Could not decode terminal QR');
  }
  console.log('PASS: terminal QR -> ZXing -> mobile pairing parser');
  process.env.HOST='0.0.0.0';
  configure(config,data);
  const devices=await import('../../codex-mobile/src/auth/devices.js');
  const id='dev_'+crypto.randomUUID(), code=id.slice(-8);
  const item={deviceToken:id,ts:Date.now()};
  assert.equal(selectPending([item,item],code),null);
  assert.equal(selectPending([item],code,item.ts+300001),null);
  await assert.rejects(cli('approve',code));
  devices.addPendingDevice(id,{});
  await cli('approve',code);
  await assert.rejects(cli('approve',code));
  const {queueAllowed}=await import('../bridge/queue.mjs');
  const allowed=()=>queueAllowed({deviceApproved:true,handshake:{auth:{deviceToken:id}}});
  assert.ok(!allowed());
  await cli('queue',code,'2h');assert.ok(allowed());
  await cli('queue','off');assert.ok(!allowed());
  await cli('queue',code,'always');assert.ok(allowed());
  await cli('revoke',code);assert.ok(!allowed());
  assert.ok(!existsSync(join(data,'queue.flag')));
  // Only a disposable HTTP listener, no agent or real credentials.
  // Run production preflight against only node.exe --version, never the real CLI.
  assert.equal(process.env.CODEX_BIN,process.execPath);
  delete process.env.CODEX_SERVER_NO_START; process.env.PORT='0';
  gateway=await boot();
  const server=gateway.pocketHttpServer;
  if(!server.listening)await once(server,'listening');
  assert.equal(server.address().address,'127.0.0.1');
  const url=`http://127.0.0.1:${server.address().port}/auth/session`;
  const headers={'x-device-token':id,'Origin':origin,'x-auth-token':token};
  const post=async h=>{const res=await fetch(url,{method:'POST',headers:h});await res.text();return res.status};
  assert.equal(await post(headers),426);
  assert.equal(await post({...headers,'x-forwarded-proto':'https'}),201);
  console.log('PASS: isolated CLI setup, QR, approval, queue grants, revoke, loopback & proxy smoke test');
} finally {
  if(gateway)await new Promise(resolve=>gateway.stopServer(resolve));
  rmSync(tmp,{recursive:true,force:true});
}
