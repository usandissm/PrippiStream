import {test} from 'node:test';
import assert from 'node:assert/strict';
import {timingSafeEqual} from 'node:crypto';
import worker, {LiveCatalog, validate} from './worker.mjs';

crypto.subtle.timingSafeEqual ??= (a,b) => timingSafeEqual(Buffer.from(a),Buffer.from(b));

function fixture() {
  const devices = new Map();
  const storage = {
    get: async key => devices.get(key),
    put: async (key,value) => devices.set(key,value),
    list: async () => new Map(devices),
    delete: async keys => keys.forEach(key => devices.delete(key)),
    transaction: async fn => fn(storage),
  };
  const pair = new LiveCatalog({storage});
  const env = {WRITER_TOKEN:'W'.repeat(43), CLIENT_TOKEN:'C'.repeat(43), PLAY_TOKEN:'P'.repeat(43),
    CATALOG:{getByName(name) {
      return {fetch(req, options) {
        if (name === 'devices' || name === 'fixtures') return pair.fetch(typeof req === 'string' ? new Request(req,options) : req);
        return Response.json({name});
      }};
    }}};
  const call = (path, token, data, method = data ? 'POST' : 'GET') => worker.fetch(
    new Request('https://example.test' + path, {
      method, headers:{authorization:'Bearer ' + token}, body:data ? JSON.stringify(data) : undefined
    }), env);
  return {call, env, devices};
}
test('fixtures: public metadata only, writer required', async () => {
  const {call,env}=fixture();
  const path='/v1/fixtures';
  const event={id:'a:1',home:'A',away:'B',league:'Cup',start:new Date().toISOString(),state:'pre'};
  const doc={version:1,updated:Math.floor(Date.now()/1000),events:[{...event,url:'secret'}]};
  assert.equal((await call(path,env.CLIENT_TOKEN,doc,'PUT')).status,401);
  assert.equal((await call(path,env.WRITER_TOKEN,doc,'PUT')).status,200);
  assert.deepEqual((await (await call(path,'')).json()).events,[event]);
});
const req = '/v1/devices/request';
const status = '/v1/devices/status';
const admin = '/v1/devices';
const decision = '/v1/devices/decision';
const catalog = '/v1/catalog';
const play = '/v1/play';

test('device cannot access playback or catalog until owner approval; revoke is immediate', async () => {
  const {call, env, devices} = fixture();
  const a = 'A'.repeat(43), b = 'B'.repeat(43);
  assert.equal((await call(req,a,{label:'Samsung Tablet'})).status,200);
  assert.equal((await (await call(status,a)).json()).state,'pending');
  assert.equal((await (await call(status,b)).json()).state,'not_requested');
  assert.equal((await call(catalog,a)).status,401);
  assert.equal((await call(play,a,{})).status,401);
  assert.equal((await call('/v1/vod/lookup',a,{})).status,401);
  assert.equal((await call('/v1/vod/season',a,{})).status,401);
  assert.equal((await call(admin,a)).status,401);
  const [record] = (await (await call(admin,env.WRITER_TOKEN)).json()).devices;
  assert.equal(record.label,'Samsung Tablet');
  assert.ok(!JSON.stringify([...devices]).includes(a));
  assert.equal((await call(decision,b,{id:record.id,action:'approve'})).status,401);
  assert.equal((await call(decision,env.WRITER_TOKEN,{id:record.id,action:'approve'})).status,200);
  assert.equal((await call(catalog,a)).status,401);
  assert.equal((await call(catalog,b)).status,401);
  assert.equal((await call(play,a,{})).status,401);
  assert.equal((await call('/v1/vod/lookup',a,{})).status,401);
  assert.equal((await call('/v1/vod/season',a,{})).status,401);
  assert.equal((await call('/v1/vod/poll',a)).status,401);
  assert.equal((await call('/v1/vod/publish',a,{})).status,401);
  assert.equal((await call('/v1/play/poll',a)).status,401);
  assert.equal((await call(catalog,a,{},'PUT')).status,401);
  assert.equal((await call(decision,env.WRITER_TOKEN,{id:record.id,action:'revoke'})).status,200);
  assert.equal((await call(catalog,a)).status,401);
  assert.equal((await call(play,a,{})).status,401);
  assert.equal((await call('/v1/vod/season',a,{})).status,401);
  assert.equal((await (await call(req,a,{label:'Samsung Tablet'})).json()).state,'revoked');
  assert.equal((await call(catalog,env.CLIENT_TOKEN)).status,401);
  assert.equal((await call(play,env.PLAY_TOKEN,{})).status,401);
});
test('internal lookups cannot be called by external clients and enrollment is rate limited', async () => {
  const {call} = fixture();
  for (const c of 'ABC') assert.equal((await call(req,c.repeat(43),{label:'Tablet'})).status,200);
  assert.equal((await call(req,'D'.repeat(43),{label:'Tablet'})).status,429);
  assert.equal((await call('/v1/devices/check','A'.repeat(43))).status,404);
  assert.equal((await call(req,'E'.repeat(43),{label:'https://example.test'})).status,400);
});

test('pending requests survive a closed dashboard and long delays until owner decision', async () => {
  const {call,env,devices}=fixture();
  const token='Q'.repeat(43);
  assert.equal((await call(req,token,{label:'Offline owner test'})).status,200);
  const [key,record]=[...devices].find(([key])=>key.startsWith('device:'));
  // Simulate a request sent a month ago while no admin browser was connected.
  const requestedAt=Date.now()-31*86400000;
  devices.set(key,{...record,at:requestedAt});
  assert.equal((await (await call(status,token)).json()).state,'pending');
  assert.equal((await call(catalog,token)).status,401);
  const rows=(await (await call(admin,env.WRITER_TOKEN)).json()).devices;
  assert.equal(rows.length,1);
  assert.equal(rows[0].at,requestedAt);
  // Repeated client requests keep the original queue item/date rather than renew it.
  assert.equal((await (await call(req,token,{label:'Offline owner test'})).json()).state,'pending');
  assert.equal(devices.get(key).at,requestedAt);
  // New requests must not prune pending entries left by an absent owner.
  assert.equal((await call(req,'R'.repeat(43),{label:'Another tablet'})).status,200);
  assert.equal(devices.get(key).state,'pending');
  assert.equal((await call(decision,env.WRITER_TOKEN,{id:key.slice(7),action:'approve'})).status,200);
  assert.equal((await call(catalog,token)).status,401);
  assert.equal(devices.get(key).state,'approved');
});

test('owner can reject old pending requests and admission limits still count them', async () => {
  const {call,env,devices}=fixture();
  for(const c of 'JKL') {
    assert.equal((await call(req,c.repeat(43),{label:'Pending test'})).status,200);
  }
  for(const [key,value] of devices) {
    if(key.startsWith('device:'))devices.set(key,{...value,at:Date.now()-86400000});
  }
  assert.equal((await call(req,'M'.repeat(43),{label:'Fourth same network'})).status,429);
  const first=(await (await call(admin,env.WRITER_TOKEN)).json()).devices[0];
  assert.equal((await call(decision,env.WRITER_TOKEN,{id:first.id,action:'revoke'})).status,200);
  assert.equal((await call(req,'M'.repeat(43),{label:'Fourth same network'})).status,200);
});

test('managed discoveries publish an opaque id, not the address', () => {
  const id = 'disc_' + 'a'.repeat(64);
  const row = {id, title:'Example', route:'managed', code:id, group:'sky'};
  const payload = {version:1, rules:{}, channels:[{...row, url:'https://private.test/live.m3u8'}]};
  assert.deepEqual(validate(payload), {version:1,rules:{},channels:[row]});
  assert.equal(validate({...payload,channels:[{...row,code:'https://private.test/live.m3u8'}]}), null);
  assert.equal(validate({...payload,channels:[{...row,id:'ordinary',code:'ordinary'}]}), null);
});

test('declarative profiles allow endpoint rotation but not code or unsafe headers', () => {
  const base={version:1,rules:{},channels:[]};
  const profile={stream:'https://media.example.test/stream/{code}/index.m3u8',referer:'https://player.example.test/'};
  assert.equal(validate({...base,resolvers:{mediahosting:profile}}).resolvers.mediahosting.stream,profile.stream);
  assert.equal(validate({...base,resolvers:{mediahosting:{...profile,stream:'http://127.0.0.1/private'}}}),null);
  assert.equal(validate({...base,resolvers:{mediahosting:{...profile,user_agent:'x\r\nAuthorization: secret'}}}),null);
  assert.equal(validate({...base,resolvers:{javascript:profile}}),null);
});
