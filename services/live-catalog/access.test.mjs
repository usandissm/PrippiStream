import {test} from 'node:test';
import assert from 'node:assert/strict';
import {generateKeyPairSync,sign,createHmac,randomBytes,createHash,timingSafeEqual} from 'node:crypto';
import worker,{LiveCatalog} from './worker.mjs';
crypto.subtle.timingSafeEqual??=(a,b)=>timingSafeEqual(Buffer.from(a),Buffer.from(b));
const hash=x=>createHash('sha256').update(x).digest('hex');
function setup(){
 const instances=new Map(), token='a'.repeat(43), id=hash(token);
 const env={WRITER_TOKEN:'w'.repeat(43),CATALOG:{getByName(name){
  if(!instances.has(name)){
   const db=new Map(), storage={get:async k=>structuredClone(db.get(k)),put:async(k,v)=>db.set(k,structuredClone(v)),
    transaction:async f=>f(storage),delete:async k=>db.delete(k),
    list:async({prefix})=>new Map([...db].filter(([k])=>k.startsWith(prefix)))};
   instances.set(name,new LiveCatalog({storage}));
  }
  return {fetch:(req,opts)=>instances.get(name).fetch(new Request(req,opts))};
 }}};
 const call=(path,data,headers={},key=token,method=data?'POST':'GET')=>worker.fetch(new Request('https://test.invalid'+path,
  {method,headers:{authorization:'Bearer '+key,...headers},body:data?JSON.stringify(data):undefined}),env);
 const admin=(path,data,method)=>call(path,data,{},env.WRITER_TOKEN,method);
 const decide=action=>admin('/v1/devices/decision',{id,action});
 const proof=(path,data,secret,nonce=randomBytes(16).toString('hex'),ts=Math.floor(Date.now()/1000))=>{
  const msg=[data?'POST':'GET',path,id,ts,nonce,hash(data?JSON.stringify(data):'')].join('\n');
  const sig=typeof secret==='string'?createHmac('sha256',Buffer.from(secret,'hex')).update(msg).digest('hex'):
    sign('sha256',Buffer.from(msg),secret).toString('hex');
  return {'x-prippi-time':String(ts),'x-prippi-nonce':nonce,'x-prippi-proof':sig};
 };
 return {call,admin,decide,proof};
}
for(const platform of ['android','kodi'])test(platform+': migration, replay, scopes and revocation',async()=>{
 const {call,admin,decide,proof}=setup();
 const path='/v2/catalog', pair=generateKeyPairSync('rsa',{modulusLength:2048});
 const secret=platform==='android'?pair.privateKey:randomBytes(32).toString('hex');
 const enroll=platform==='android'?'rsa:'+pair.publicKey.export({format:'der',type:'spki'}).toString('hex'):secret;
 const signed=(p,d)=>call(p,d,proof(p,d,secret));
 await call('/v1/devices/request',{label:'Test'});
 const payload={version:1,rules:{},channels:[{title:'Sky',id:'sky',route:'freeshot',group:'sky',code:'private_code'}]};
 await admin('/v1/catalog',payload,'PUT');
 assert.equal((await signed(path)).status,401);
 await decide('approve');
 assert.equal((await call('/v1/catalog')).status,401);
 assert.equal((await signed(path)).status,428);
 const h={...proof(path,null,secret),'x-prippi-enroll':enroll};
 const res=await call(path,null,h);assert.equal(res.status,200);
 const catalog=await res.json();assert.ok(!JSON.stringify(catalog).includes('private_code'));
 assert.equal((await call(path,null,h)).status,409);
 const audit=(await (await admin('/v1/devices')).json()).devices[0];
 assert.equal(audit.alert.reason,'replay');
 assert.equal(audit.alert.scope,'live');
 assert.equal(audit.protected,true);
 assert.ok(!JSON.stringify(audit).includes(h['x-prippi-proof']));
 assert.equal((await call('/v1/catalog')).status,401);
 assert.equal((await call('/v1/play',{})).status,401);
 assert.equal((await call('/v1/vod/season',{})).status,401);
 const other='9'.repeat(64);
 assert.equal((await call(path,null,{...proof(path,null,other),'x-prippi-enroll':other})).status,401);
 assert.equal((await signed(path)).status,200);
 const route='/v2/live/source',body={ref:catalog.channels[0].code,route:'freeshot'};
 assert.equal((await (await signed(route,body)).json()).code,'private_code');
 assert.equal((await call(route,{...body,route:'dedi'},proof(route,body,secret))).status,401);
 const updated=Math.floor(Date.now()/1000), source='/v2/fixtures/source';
 const row={id:'a:1',home:'A',away:'B',league:'Cup',start:new Date().toISOString(),state:'pre'};
 assert.equal((await admin('/v1/fixtures',{version:1,updated,events:[row]},'PUT')).status,200);
 const entries={'a:1':{expires:updated+90,checked:updated,status:'ready',sources:[{url:'https://example.test/private',kind:'hls'}]}};
 assert.equal((await admin('/v1/fixtures-index',{updated,entries},'PUT')).status,200);
 const view=await (await call('/v1/fixtures')).json();
 assert.equal(view.events[0].availability,'ready');
 assert.ok(!JSON.stringify(view).includes('private'));
 assert.equal((await signed(source,{id:'a:2'})).status,404);
 assert.deepEqual((await (await signed(source,{id:'a:1'})).json()).sources,entries['a:1'].sources);
 await decide('live-off');
 assert.equal((await signed(source,{id:'a:1'})).status,403);
 assert.equal((await signed(path)).status,403);
 const q={type:'movie',tmdb:'77',season:0,episode:0,title:'Fixture'};
 const magnet='magnet:?xt=urn:btih:'+'1'.repeat(40);
 const publish=()=>admin('/v1/vod/publish',{identity:q,status:'ok',releases:[{...q,magnet,height:1080,verification:'declared',label:'Fixture ITA 1080p'}]});
 await publish();
 const metadata=await (await signed('/v2/vod/season',q)).json();
 assert.ok(!/magnet|btih|source_id|label/.test(JSON.stringify(metadata)));
 const ref=metadata.releases[0].ref;
 await publish();
 assert.equal((await (await signed('/v2/vod/source',{...q,ref})).json()).magnet,magnet);
 assert.equal((await signed('/v2/vod/source',{...q,tmdb:'88',ref})).status,404);
 await decide('live-on');await decide('vod-off');
 assert.equal((await signed('/v2/vod/season',q)).status,403);
 assert.ok(!JSON.stringify(await (await admin('/v1/devices')).json()).includes(enroll));
 for(let n=0;n<31;n++)await signed(path);
 assert.equal((await signed(path)).status,429);
 await decide('revoke');assert.equal((await signed(path)).status,401);
});
