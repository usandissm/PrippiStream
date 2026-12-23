// Per-installation proof. Only the initial TLS enrollment carries the second key.
// Existing approvals remain authoritative; revocation is checked on every request.
const enc = new TextEncoder();
const hex = bytes => Array.from(new Uint8Array(bytes), x=>x.toString(16).padStart(2,'0')).join('');
const raw = s => Uint8Array.from(s.match(/../g), v=>parseInt(v,16));
const deny = status => Response.json({}, {status,headers:{'cache-control':'no-store'}});
export const routes = new Set(['/v2/catalog','/v2/live/source','/v2/play','/v2/vod/season','/v2/vod/source']);
routes.add('/v2/fixtures/source');
export async function bounded(req, limit=8192) {
  if(req.method==='GET')return '';
  const reader=req.body?.getReader();
  if(!reader)throw Error('missing body');
  const bytes=new Uint8Array(limit);
  let pos=0;
  for(;;){
    const {value,done}=await reader.read();
    if(done)break;
    if(pos+value.length>limit){await reader.cancel();throw Error('too large');}
    bytes.set(value,pos);pos+=value.length;
  }
  return new TextDecoder('utf8',{fatal:true}).decode(bytes.subarray(0,pos));
}
export async function verifyDevice(store,id,req,path,body,now=Date.now()){
  const name='device:'+id, previous=await store.get(name);
  if(previous?.state!=='approved')return deny(401);
  const incident=async(reason,status)=>{
    // One bounded, private summary per device. No headers, addresses, media or raw tokens.
    if(now-(previous.alert?.at||0)>60000)await store.transaction(async tx=>{
      const row=await tx.get(name);
      if(row?.state!=='approved'||now-(row.alert?.at||0)<=60000)return;
      const count=now-(row.alert?.at||0)<7*86400000?(row.alert?.windows||0)+1:1;
      await tx.put(name,{...row,alert:{reason,at:now,windows:count,scope:path.startsWith('/v2/vod/')?'vod':'live'}});
    });
    return deny(status);
  };
  const ts=req.headers.get('x-prippi-time'), nonce=req.headers.get('x-prippi-nonce'),
    proof=req.headers.get('x-prippi-proof'), enroll=req.headers.get('x-prippi-enroll');
  if(!/^\d{10}$/.test(ts)||Math.abs(now-Number(ts)*1000)>90000)return incident('clock',412);
  if(!/^[a-f0-9]{32}$/.test(nonce)||!/^([a-f0-9]{64}|[a-f0-9]{512})$/.test(proof))return deny(401);
  const secret=previous.proofKey||enroll;
  if(!secret)return deny(428);
  const rsa=secret.startsWith('rsa:');
  if(!(rsa?/^rsa:[a-f0-9]{588}$/:/^[a-f0-9]{64}$/).test(secret))return deny(401);
  const algorithm=rsa?{name:'RSASSA-PKCS1-v1_5',hash:'SHA-256'}:{name:'HMAC',hash:'SHA-256'};
  let key;
  try{key=await crypto.subtle.importKey(rsa?'spki':'raw',raw(rsa?secret.slice(4):secret),algorithm,false,['verify']);}
  catch{return deny(401);}
  if(rsa&&key.algorithm.modulusLength!==2048)return deny(401);
  const digest=hex(await crypto.subtle.digest('SHA-256',enc.encode(body)));
  const message=[req.method,path,id,ts,nonce,digest].join('\n');
  if(!await crypto.subtle.verify(algorithm.name,key,raw(proof),enc.encode(message)))
    return incident(previous.proofKey?'wrong-key':'invalid',401);
  const scope=path.startsWith('/v2/vod/')?'vod':'live';
  const bucket=path.endsWith('/source')||path==='/v2/play'?'play':scope;
  const result=await store.transaction(async tx=>{
    const row=await tx.get(name);
    if(row?.state!=='approved'||(row.proofKey && row.proofKey!==secret)||
       (!row.proofKey && !enroll))return deny(401);
    if(row[scope]===false)return deny(403);
    const stateKey='usage:'+id;
    const state=await tx.get(stateKey) || {seen:{},counts:{}};
    if(state.seen[nonce])return deny(409);
    for(const n of Object.keys(state.seen))if(state.seen[n]<now)delete state.seen[n];
    const rate=state.counts[bucket]??={since:now,n:0};
    if(now-rate.since>=60000){rate.n=0;rate.since=now;}
    if(++rate.n>({play:60,live:30,vod:180})[bucket]){
      if(!row.limitedAt||now-row.limitedAt>60000)await tx.put(name,{...row,limitedAt:now});
      return deny(429);
    }
    state.seen[nonce]=Number(ts)*1000+90001;
    await tx.put(stateKey,state);
    if(!row.proofKey || now-(row.lastSeen||0)>60000)
      await tx.put(name,{...row,proofKey:secret,lastSeen:now});
    return new Response(null,{status:204});
  });
  return result.status===409?incident('replay',409):result;
}

// Random references survive refreshes of the same upstream record. Never derive
// a public reference from a torrent hash or a channel code.
export function references(rows,old=[],identity){
  const ids=new Map(old.filter(r=>r.ref).map(r=>[identity(r),r.ref]));
  return rows.map(r=>({...r,ref:ids.get(identity(r))||crypto.randomUUID().replaceAll('-','')}));
}
export const liveKey=r=>[r.route,r.id,r.code].join(':');
export const vodKey=r=>[r.episode,r.source_id].join(':');
export function listed(row,rules){
  return rules[row.id+':channel']!==false && rules[row.id+':'+row.route]!==false;
}
export function liveView(catalog){
  const channels=catalog.channels.filter(r=>listed(r,catalog.rules)).map(({route,id,title,group,ref})=>{
    const opaque=['managed','iptv'].includes(route)?id:'ref_'+ref;
    return {id:opaque,route,title,group,code:opaque};
  });
  return {version:1,channels,rules:{},updated:catalog.updated};
}
export function vodView(r){
  const {type,tmdb,episode,season,height,codec,hevc,av1,hdr,dolby_vision,hdr10plus,dynamic_range,ref}=r;
  return {type,tmdb,episode,season,height,codec,hevc,av1,hdr,dolby_vision,hdr10plus,dynamic_range,ref};
}
