import {VodIndex} from './vod-index.mjs';
import {bounded,routes,verifyDevice,references,liveKey,listed,liveView} from './access.mjs';
const rules = /^[a-z0-9_]{1,128}:(channel|iptv|dedi|mediahosting|freeshot|managed)$/;
const response = (data, status = 200) => Response.json(data, {
  status, headers: {"cache-control": "no-store", "x-content-type-options": "nosniff"},
});

async function authorized(req, secret) {
  if (!secret) return false;
  const input = req.headers.get("authorization") || "";
  if (input.length > 128) return false;
  const bytes = new TextEncoder();
  const hash = value => crypto.subtle.digest("SHA-256", bytes.encode(value));
  const [a, b] = await Promise.all([hash(input), hash("Bearer " + secret)]);
  return crypto.subtle.timingSafeEqual(a, b);
}

const deviceToken = /^[A-Za-z0-9_-]{43}$/;
const deviceId = /^[a-f0-9]{64}$/;
const devicePaths = {
  "/v1/devices/request": "POST", "/v1/devices/status": "GET",
  "/v1/devices": "GET", "/v1/devices/decision": "POST",
};
const deviceBearer = req => {
  const auth = req.headers.get("authorization") || "";
  return auth.startsWith("Bearer ") && deviceToken.test(auth.slice(7)) ? auth.slice(7) : null;
};
async function deviceKey(token) {
  const hash = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(token)));
  return Array.from(hash, n => n.toString(16).padStart(2, "0")).join("");
}

async function deviceAuthorized(req, env) {
  const token = deviceBearer(req);
  if (!token) return false;
  const r = await env.CATALOG.getByName("devices").fetch("https://internal/v1/devices/check", {
    headers: {authorization: "Bearer " + token,'x-scope':new URL(req.url).pathname.startsWith('/v1/vod/')?'vod':'live'},
  });
  return r.ok;
}

export default {
  async fetch(req, env) {
    const path = new URL(req.url).pathname;
    if(path==='/v1/fixtures-index'){
      if(req.method!=='PUT'||!await authorized(req,env.WRITER_TOKEN))return response({},401);
      return env.CATALOG.getByName('fixtures').fetch(req);
    }
    if(path==='/v1/fixtures'){
      if(!['GET','PUT'].includes(req.method))return response({},405);
      if(req.method==='PUT'&&!await authorized(req,env.WRITER_TOKEN))return response({},401);
      return env.CATALOG.getByName('fixtures').fetch(req);
    }
    if(routes.has(path)){
      if(req.method!==(path==='/v2/catalog'?'GET':'POST'))return response({},405);
      const token=deviceBearer(req);
      if(!token)return response({},401);
      let body;
      try{body=await bounded(req);}catch{return response({},400);}
      const forward=(name,target,headers={})=>env.CATALOG.getByName(name).fetch('https://internal'+target,{
        method:req.method,headers:{'content-type':'application/json',...headers},body:req.method==='GET'?undefined:body});
      const auth=await forward('devices','/check-proof',{authorization:'Bearer '+token,'x-route':path,
        ...Object.fromEntries(['time','nonce','proof','enroll'].map(k=>['x-prippi-'+k,req.headers.get('x-prippi-'+k)||'']))});
      if(!auth.ok)return auth;
      if(path==='/v2/fixtures/source')return forward('fixtures',path);
      if(path==='/v2/play'){
        let job;
        try{job=JSON.parse(body);}catch{return response({},400);}
        if(job?.channel!=='-'){
          const check=await forward('live','/check-channel');
          if(!check.ok)return check;
        }
        return forward('play','/v1/play');
      }
      return forward(path.startsWith('/v2/vod/')?'vod':'live',path);
    }
    const vodMethod={'/v1/vod/lookup':'POST','/v1/vod/season':'POST','/v1/vod/poll':'GET','/v1/vod/publish':'POST'}[path];
    if(vodMethod) {
      if(req.method!==vodMethod)return response({},405);
      if(!await authorized(req,env.WRITER_TOKEN)){
        if(['/v1/vod/lookup','/v1/vod/season'].includes(path))await deviceAuthorized(req,env);
        return response({},401);
      }
      return env.CATALOG.getByName('vod').fetch(req);
    }
    if (Object.hasOwn(devicePaths, path)) {
      if (req.method !== devicePaths[path]) return response({}, 405);
      const admin = path === "/v1/devices" || path === "/v1/devices/decision";
      if (admin ? !await authorized(req, env.WRITER_TOKEN) : !deviceBearer(req))
        return response({}, 401);
      return env.CATALOG.getByName("devices").fetch(req);
    }
    const role = {"/v1/play": "client", "/v1/play/poll": "vm", "/v1/play/reply": "vm"}[path];
    if (role) {
      if (req.method !== (path.endsWith("/poll") ? "GET" : "POST")) return response({}, 405);
      if(role==="client"){
        await deviceAuthorized(req,env);
        return response({},401);
      }
      if (!await authorized(req, env.WRITER_TOKEN))
        return response({}, 401);
      return env.CATALOG.getByName("play").fetch(req);
    }
    if (path !== "/v1/catalog") return response({}, 404);
    if (!["GET", "PUT"].includes(req.method)) return response({}, 405);
    if (!await authorized(req, env.WRITER_TOKEN)){
      if(req.method==="GET")await deviceAuthorized(req,env);
      return response({},401);
    }
    return env.CATALOG.getByName("live").fetch(req);
  },
};

export function validate(payload) {
  if (!payload || payload.version !== 1 || !payload.rules || Array.isArray(payload.rules) ||
      typeof payload.rules !== "object") return null;
  const pairs = Object.entries(payload.rules);
  if (pairs.length > 5000 || pairs.some(([key, value]) => !rules.test(key) || value !== false))
    return null;
  const channels = payload.channels ?? [];
  if (!Array.isArray(channels) || channels.length > 1500) return null;
  const clean = [];
  for (const row of channels) {
    if (!row || !/^[a-z0-9_]{1,128}$/.test(row.id) ||
        typeof row.title !== "string" || row.title.length > 128 || /https?:|plugin:/i.test(row.title) ||
        !["dedi", "freeshot", "mediahosting", "iptv", "managed"].includes(row.route) ||
        !/^[A-Za-z0-9_-]{1,128}$/.test(row.code) ||
        (["iptv", "managed"].includes(row.route) && row.code !== row.id) ||
        (row.route === "managed" && !/^disc_[a-f0-9]{64}$/.test(row.id)) ||
        !["sky", "sport"].includes(row.group))
      return null;
    clean.push({id: row.id, title: row.title, route: row.route, code: row.code, group: row.group});
  }
  const result = {version: 1, rules: Object.fromEntries(pairs), channels: clean};
  if (payload.resolvers !== undefined) {
    if (!payload.resolvers || typeof payload.resolvers !== 'object' || Array.isArray(payload.resolvers)) return null;
    const profiles = {};
    for (const [kind, config] of Object.entries(payload.resolvers)) {
      if (!['mediahosting','freeshot'].includes(kind) || !config || typeof config !== 'object') return null;
      const profile = {};
      for (const key of ['stream','player','referer','origin','user_agent']) {
        const value = config[key];
        if (value === undefined) continue;
        if (typeof value !== 'string' || value.length > 2048 || /[\r\n\0|\\]/.test(value)) return null;
        if (key !== 'user_agent') {
          let url;
          try { url = new URL(value.replaceAll('{code}','123').replaceAll('{token}','fixture')); } catch { return null; }
          if (url.protocol !== 'https:' || url.username || url.password || url.hash ||
              (url.port && url.port !== '443') || !url.hostname.includes('.') ||
              /^(?:\d+\.){3}\d+$/.test(url.hostname) || url.hostname.endsWith('.local')) return null;
        }
        if (/\{(?!code\}|token\})/.test(value)) return null;
        profile[key] = value;
      }
      if (!profile.stream || (kind === 'freeshot' && !profile.player)) return null;
      profiles[kind] = profile;
    }
    result.resolvers = profiles;
  }
  return result;
}

export class LiveCatalog {
  constructor(ctx) {
    this.ctx = ctx;
    this.pending = new Map();
    this.queued = [];
    this.poller = null;
  }
  async devices(req, path) {
    const now = Date.now();
    const store = this.ctx.storage;
    const adminList = path === "/v1/devices";
    const decision = path === "/v1/devices/decision";
    const token = adminList || decision ? null : deviceBearer(req);
    if (!adminList && !decision && !token) return response({}, 401);
    const id = token ? await deviceKey(token) : null;
    const publicRecord = (id, value) => ({id, label:value.label, state:value.state, at:value.at,
      protected:!!value.proofKey,lastSeen:value.lastSeen||0,limitedAt:value.limitedAt||0,
      alert:now-(value.alert?.at||0)<7*86400000?value.alert:null,
      legacyAt:value.legacyAt||0,live:value.live!==false,vod:value.vod!==false});
    if (path === "/v1/devices/check" || path === "/v1/devices/status") {
      const value = await store.get("device:" + id);
      if(path.endsWith('/check')&&value?.state==='approved'&&value.proofKey&&now-(value.legacyAt||0)>60000){
        await store.transaction(async tx=>{
          const row=await tx.get('device:'+id);
          if(row?.proofKey&&row.state==='approved')await tx.put('device:'+id,{...row,legacyAt:now});
        });
      }
      // Requests are durably queued until the owner decides, not until a browser
      // session/short pairing window expires. Pending never grants playback.
      const state = value ? value.state : "not_requested";
      return path.endsWith("/check") ? response({}, state === "approved" && !value.proofKey && value[req.headers.get("x-scope")]!==false ? 200 : 401)
        : response({state, hint: id.slice(-6).toUpperCase()});
    }
    if (adminList) {
      const rows = await store.list({prefix:"device:"});
      return response({devices:[...rows]
        .map(([k,v]) => publicRecord(k.slice(7), v))});
    }
    const reader = req.body?.getReader();
    if (!reader) return response({}, 400);
    if (Number(req.headers.get("content-length")) > 1024) return response({}, 413);
    const decoder = new TextDecoder();
    let size = 0, raw = "";
    while (true) {
      const {done, value} = await reader.read();
      if (done) break;
      if ((size += value.byteLength) > 1024) { await reader.cancel(); return response({}, 413); }
      raw += decoder.decode(value, {stream:true});
    }
    let data;
    try { data = JSON.parse(raw + decoder.decode()); } catch (_) { return response({}, 400); }
    if (!data || typeof data !== "object") return response({}, 400);
    if (decision) {
      if (typeof data.id !== "string" || !deviceId.test(data.id) ||
          !["approve","revoke","live-on","live-off","vod-on","vod-off","reset-proof"].includes(data.action))return response({},400);
      const key = "device:" + data.id;
      return store.transaction(async tx => {
        const value = await tx.get(key);
        if (!value || (data.action === "approve" && value.state !== "pending"))
          return response({}, 409);
        if(!['approve','revoke'].includes(data.action)){
          if(value.state!=='approved')return response({},409);
          if(data.action==='reset-proof'){
            delete value.proofKey;
            await tx.delete('usage:'+data.id);
          }else{
            const [scope,mode]=data.action.split('-');
            value[scope]=mode==='on';
          }
          await tx.put(key,value);
          return response({ok:true});
        }
        await tx.put(key, {...value, state:data.action === "approve" ? "approved" : "revoked",
          ...(data.action === "revoke" ? {revokedAt:now} : {})});
        return response({ok:true});
      });
    }
    if (typeof data.label !== "string" || !/^[\p{L}\p{N} ._()-]{1,60}$/u.test(data.label))
      return response({}, 400);
    const source = await deviceKey("pairing-source:" + (req.headers.get("cf-connecting-ip") || "unknown"));
    return store.transaction(async tx => {
      const key = "device:" + id;
      const rows = await tx.list({prefix:"device:"});
      const existing = rows.get(key);
      if (existing)
        return response({state:existing.state, hint:id.slice(-6).toUpperCase()});
      let pending = 0, retained = 0, pendingFromSource = 0;
      const expired = [];
      for (const [k,v] of rows) {
        if (v.state === "revoked" && now - (v.revokedAt ?? v.at) >= 30 * 86400000) expired.push(k);
        else {
          retained++;
          if (v.state === "pending") {
            pending++;
            if (v.source === source) pendingFromSource++;
          }
        }
      }
      for (let i = 0; i < expired.length; i += 64) await tx.delete(expired.slice(i,i+64));
      if (pending >= 20 || pendingFromSource >= 3 || retained >= 100) return response({}, 429);
      const proofKey=req.headers.get('x-prippi-enroll')||'';
      if(proofKey&&!/^(rsa:[0-9a-f]{588}|[0-9a-f]{64})$/.test(proofKey))return response({},400);
      await tx.put(key, {label:data.label, state:"pending", at:now, source,...(proofKey?{proofKey}:{})});
      return response({state:"pending", hint:id.slice(-6).toUpperCase()});
    });
  }
  async play(req, path) {
    if (path === "/v1/play/poll") {
      while (this.queued.length) {
        const job = this.queued.shift();
        if (this.pending.has(job.id)) return response(job);
      }
      if (this.poller) return response({}, 409);
      return new Promise(resolve => {
        const wake = job => {
          clearTimeout(timer);
          this.poller = null;
          resolve(job ? response(job) : new Response(null, {status: 204}));
        };
        const timer = setTimeout(() => wake(null), 20000);
        this.poller = wake;
      });
    }
    if (!Number.isFinite(Number(req.headers.get("content-length"))) ||
        Number(req.headers.get("content-length")) > 8192) return response({}, 413);
    const raw = await req.text();
    if (raw.length > 8192) return response({}, 413);
    let data;
    try { data = JSON.parse(raw); } catch (_) { return response({}, 400); }
    if (!data || typeof data !== "object") return response({}, 400);
    if (path === "/v1/play/reply") {
      const done = this.pending.get(data.id);
      if (!done) return response({}, 410);
      if (data.status === "ok") {
        if (typeof data.url !== "string" || data.url.length > 4096 ||
            !/^https?:\/\/[^\s|\\]+$/.test(data.url) ||
            !/^[0-9a-f]{64}$/.test(data.slot) || !/^[\w-]{32}$/.test(data.lease))
          return response({}, 400);
        done(response({url: data.url, slot: data.slot, lease: data.lease}));
      } else {
        done(response({status: data.status === "not_listed" ? "not_listed" : "unavailable"},
                      data.status === "not_listed" ? 409 : 503));
      }
      return new Response(null, {status: 204});
    }
    const {channel, rejected = [], release = null} = data;
    if (typeof channel !== "string" || !(channel === "-" || /^[a-z0-9_]{1,128}$/.test(channel)) ||
        !Array.isArray(rejected) || rejected.length > 26 ||
        rejected.some(x => typeof x !== "string" || !/^[0-9a-f]{64}$/.test(x)) ||
        (release !== null && (typeof release !== "string" || !/^[\w-]{32}$/.test(release))))
      return response({}, 400);
    if (this.pending.size >= 8) return response({}, 429);
    const id = crypto.randomUUID();
    return new Promise(resolve => {
      this.pending.set(id, result => {
        clearTimeout(timer);
        this.pending.delete(id);
        this.queued = this.queued.filter(x => x.id !== id);
        resolve(result);
      });
      const timer = setTimeout(() => this.pending.get(id)?.(response({}, 504)), 11000);
      const job = {id, channel, rejected, release};
      if (this.poller) this.poller(job);
      else this.queued.push(job);
    });
  }
  async fetch(req) {
    const path = new URL(req.url).pathname;
    if(path==='/v1/fixtures-index'){
      let payload;
      try{payload=JSON.parse(await bounded(req,2097152));}catch{return response({},400);}
      const now=Date.now()/1000;
      if(!Number.isInteger(payload?.updated)||Math.abs(now-payload.updated)>150||!payload.entries)return response({},400);
      const fixtures=await this.ctx.storage.get('fixtures');
      if(!fixtures)return response({},409);
      const meta={};
      const writes=[];
      for(const row of fixtures.events){
        const entry=payload.entries[row.id];
        if(!entry||entry.expires<=now)continue;
        const {status,expires,checked,sources}=entry;
        if(!Number.isInteger(expires)||!Number.isInteger(checked)||checked>now+10||expires>checked+2000||
          !['ready','missing','unknown'].includes(status)||!Array.isArray(sources)||sources.length>64||
          sources.some(s=>!['web','hls'].includes(s?.kind)||typeof s.url!=='string'||!/^https?:\/\//i.test(s.url))||
          JSON.stringify(sources).length>60000)return response({},400);
        meta[row.id]={status,expires,checked};
        writes.push(['event:'+row.id,{expires,sources}]);
      }
      await this.ctx.storage.transaction(async tx=>{
        const old=await tx.get('source-meta')||{};
        for(const id of Object.keys(old))if(!Object.hasOwn(meta,id))await tx.delete('event:'+id);
        for(const [key,value] of writes)await tx.put(key,value);
        await tx.put('source-meta',meta);
      });
      return response({ok:true});
    }
    if(path==='/v2/fixtures/source'){
      let id;
      try{id=JSON.parse(await bounded(req)).id;}catch{return response({},400);}
      if(typeof id!=='string'||!/^[-a-z0-9._:]{1,80}$/i.test(id))return response({},400);
      const fixtures=await this.ctx.storage.get('fixtures');
      if(!fixtures?.events.some(e=>e.id===id))return response({},404);
      const entry=await this.ctx.storage.get('event:'+id);
      return entry&&entry.expires>Date.now()/1000?response(entry):response({},404);
    }
    if(path==='/v1/fixtures'){
      if(req.method==='GET'){
        const data=await this.ctx.storage.get('fixtures');
        const meta=await this.ctx.storage.get('source-meta');
        if(data&&meta)return response({...data,events:data.events.map(row=>{
          const m=meta[row.id];
          return m&&m.expires>Date.now()/1000?{...row,availability:m.status,expires:m.expires}:row;
        })});
        return data?response(data):response({},404);
      }
      let incoming;
      try{incoming=JSON.parse(await bounded(req,262144));}catch{return response({},400);}
      if(incoming?.version!==1||!Number.isInteger(incoming.updated)||
         Math.abs(Date.now()/1000-incoming.updated)>900||
         !Array.isArray(incoming.events)||incoming.events.length>1000)return response({},400);
      const events=[];
      for(const row of incoming.events){
        if(!row||typeof row.id!=='string'||!/^[-a-z0-9._:]{1,80}$/i.test(row.id)||!['pre','in'].includes(row.state)||
           !['home','away','league'].every(k=>typeof row[k]==='string'&&row[k].length>0&&row[k].length<=120&&!/[\x00-\x1f]|https?:|magnet:/i.test(row[k]))||
           typeof row.start!=='string'||!Number.isFinite(Date.parse(row.start))||
           Math.abs(Date.now()-Date.parse(row.start))>4*86400000)return response({},400);
        const {id,home,away,league,start,state}=row;
        events.push({id,home,away,league,start:new Date(start).toISOString(),state});
      }
      await this.ctx.storage.put('fixtures',{version:1,updated:incoming.updated,events});
      return response({ok:true});
    }
    if(path==='/check-proof'){
      const token=deviceBearer(req), route=req.headers.get('x-route');
      if(!token||!routes.has(route))return response({},401);
      return verifyDevice(this.ctx.storage,await deviceKey(token),req,route,await bounded(req));
    }
    if(path.startsWith('/v1/vod/')||path.startsWith('/v2/vod/'))return new VodIndex(this.ctx).fetch(req);
    if(path==='/v2/catalog'||path==='/v2/live/source'||path==='/check-channel'){
      const catalog=await this.ctx.storage.transaction(async tx=>{
        const c=await tx.get('catalog');
        if(c?.channels.some(r=>!r.ref)){
          c.channels=references(c.channels,c.channels,liveKey);
          await tx.put('catalog',c);
        }
        return c;
      });
      if(!catalog)return response({},404);
      if(path==='/v2/catalog')return response(liveView(catalog));
      let q;
      try{q=await req.json();}catch{return response({},400);}
      if(path==='/check-channel')return catalog.channels.some(r=>['managed','iptv'].includes(r.route)&&r.id===q?.channel&&listed(r,catalog.rules))
        ?response({ok:true}):response({status:'not_listed'},409);
      const row=catalog.channels.find(r=>'ref_'+r.ref===q?.ref&&r.route===q?.route&&listed(r,catalog.rules));
      if(!row||!['dedi','freeshot','mediahosting'].includes(row.route))return response({},404);
      return response({code:row.code,profile:catalog.resolvers?.[row.route]??null});
    }
    if (path.startsWith("/v1/devices")) return this.devices(req, path);
    if (path.startsWith("/v1/play")) return this.play(req, path);
    if (req.method === "GET") {
      const catalog = await this.ctx.storage.get("catalog");
      return catalog ? response(catalog) : response({}, 404);
    }
    if (Number(req.headers.get("content-length")) > 524288) return response({}, 413);
    const reader = req.body?.getReader();
    if (!reader) return response({}, 400);
    const decoder = new TextDecoder();
    let length = 0, body = "";
    while (true) {
      const {value, done} = await reader.read();
      if (done) break;
      length += value.byteLength;
      if (length > 524288) { await reader.cancel(); return response({}, 413); }
      body += decoder.decode(value, {stream: true});
    }
    let payload;
    try { payload = validate(JSON.parse(body + decoder.decode())); }
    catch (_) { return response({}, 400); }
    if (!payload) return response({}, 400);
    await this.ctx.storage.transaction(async tx=>{
      const old=await tx.get('catalog');
      payload.channels=references(payload.channels,old?.channels,liveKey);
      await tx.put("catalog", {...payload, updated: new Date().toISOString()});
    });
    return response({ok: true});
  }
}
