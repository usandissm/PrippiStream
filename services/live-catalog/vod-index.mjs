import {references,vodKey,vodView} from './access.mjs';
const reply=(data,status=200)=>Response.json(data,{status,headers:{'cache-control':'no-store','x-content-type-options':'nosniff'}});
const hour=3600000;
export function identity(data, requireEpisode=false) {
  if(!data || !['movie','tv'].includes(data.type) || !/^[1-9][0-9]{0,9}$/.test(data.tmdb) ||
    typeof data.title!=='string' || data.title.trim().length<2 || data.title.length>140 || /[\x00-\x1f]/.test(data.title) ||
    !Number.isInteger(data.season) || data.season<0 || data.season>99 ||
    (data.type==='movie' ? data.season!==0 : data.season<1)) return null;
  const episode=data.episode??0;
  if(!Number.isInteger(episode) || episode<0 || episode>999 || (data.type==='movie' && episode!==0) ||
    (requireEpisode && data.type==='tv' && episode<1))return null;
  return {type:data.type,tmdb:data.tmdb,season:data.season,episode,title:data.title.trim()};
}
const key=i=>`${i.type}:${i.tmdb}:${i.season}`;

export function sourceId(magnet) {
  if(typeof magnet!=='string'||magnet.length>8192||/\s/.test(magnet)||!magnet.startsWith('magnet:?'))return null;
  const v1=new Set(),v2=new Set();
  for(const xt of new URLSearchParams(magnet.slice(8)).getAll('xt')) {
    if(/^urn:btih:[a-f0-9]{40}$/i.test(xt))v1.add(xt.slice(9).toLowerCase());
    else if(/^urn:btih:[a-z2-7]{32}$/i.test(xt)) {
      let bits=0,value=0,hex='';
      for(const c of xt.slice(9).toUpperCase()) {
        value=(value<<5)|'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'.indexOf(c);bits+=5;
        if(bits>=8){bits-=8;hex+=((value>>>bits)&255).toString(16).padStart(2,'0');value&=(1<<bits)-1;}
      }
      v1.add(hex);
    } else if(/^urn:btmh:1220[a-f0-9]{64}$/i.test(xt))v2.add(xt.slice(9).toLowerCase());
  }
  if(v1.size>1||v2.size>1)return null;
  return v1.size?'btih:'+[...v1][0]:v2.size?'btmh:'+[...v2][0]:null;
}

export function releases(input,id) {
  if(!Array.isArray(input) || input.length>200)return null;
  const out=[];
  for(const row of input) {
    if(!row || row.type!==id.type || row.tmdb!==id.tmdb || row.season!==id.season ||
      !Number.isInteger(row.episode) || row.episode<0 || row.episode>999 ||
      (row.type==='tv' ? row.episode<1 : row.episode!==0) ||
      ![1080,2160].includes(row.height) || row.verification!=='declared' ||
      typeof row.label!=='string' || row.label.length>500 || /[\x00-\x1f]/.test(row.label) ||
      typeof row.magnet!=='string' || row.magnet.length>8192 || /\s/.test(row.magnet) || !row.magnet.startsWith('magnet:?'))return null;
    const sid=sourceId(row.magnet);if(!sid)return null;
    out.push({type:row.type,tmdb:row.tmdb,season:row.season,episode:row.episode,height:row.height,
      label:row.label,magnet:row.magnet,source_id:sid,hevc:row.hevc===true,av1:row.av1===true,hdr:row.hdr===true,
      codec:['avc','hevc','av1'].includes(row.codec)?row.codec:'unknown',
      dolby_vision:row.dolby_vision===true,hdr10:row.hdr10===true,hdr10plus:row.hdr10plus===true,
      dynamic_range:['sdr','hdr','hdr10','hdr10plus','dolby_vision'].includes(row.dynamic_range)?row.dynamic_range:'unknown',
      file_mapping:row.file_mapping==='required'?'required':'runtime_exact',
      verification:'declared',availability:'unknown',decoded_height:null});
  }
  const unique=new Map();
  for(const row of out) {
    const k=`${row.source_id}:${row.season}:${row.episode}`,old=unique.get(k);
    unique.set(k,old&&old.height!==row.height?{...row,height:Math.min(old.height,row.height),metadata_conflict:true}:row);
  }
  return [...unique.values()];
}

async function body(req) {
  const reader=req.body?.getReader();if(!reader)throw Error('body');
  const chunks=[];let size=0;
  while(true){const {done,value}=await reader.read();if(done)break;
    size+=value.byteLength;if(size>110000){await reader.cancel();throw Error('size');}chunks.push(value);}
  const bytes=new Uint8Array(size);let offset=0;
  for(const chunk of chunks){bytes.set(chunk,offset);offset+=chunk.length;}
  return JSON.parse(new TextDecoder().decode(bytes));
}

/** Separate durable INSTANCE. No cookie, credentials, proxy or video API. */
export class VodIndex {
  constructor(ctx){this.store=ctx.storage;}
  async fetch(req) {
    const path=new URL(req.url).pathname,now=Date.now();
    if(path==='/v1/vod/poll') {
      return this.store.transaction(async tx=>{
        const jobs=await tx.list({prefix:'job:'});const ready=[];
        for(const [k,v] of jobs) {
          if(now-v.queued>86400000){await tx.delete(k);continue;}
          if((v.lease??0)>now)continue;
          await tx.put(k,{...v,lease:now+2*60*1000});ready.push(v.identity);
          if(ready.length>=3)break;
        }
        return reply({jobs:ready});
      });
    }
    let data;try{data=await body(req);}catch{return reply({},400);}
    if(path==='/v2/vod/season'||path==='/v2/vod/source'){
      const id=identity(data,path.endsWith('/source'));
      if(!id)return reply({},400);
      return this.store.transaction(async tx=>{
        const k='index:'+key(id), entry=await tx.get(k);
        if(entry?.releases.some(r=>!r.ref)){
          entry.releases=references(entry.releases,entry.releases,vodKey);
          await tx.put(k,entry);
        }
        const rows=entry?.releases??[];
        if(path.endsWith('/source')){
          const row=rows.find(r=>r.ref===data.ref && r.episode===id.episode);
          return row?reply({magnet:row.magnet}):reply({},404);
        }
        return reply({version:2,mode:'preventive',queued:false,last_success:entry?.last_success??null,
          releases:rows.map(vodView)});
      });
    }
    if(path==='/v1/vod/lookup'||path==='/v1/vod/season') {
      const id=identity(data,path!=='/v1/vod/season');if(!id)return reply({},400);
      return this.store.transaction(async tx=>{
        const old=await tx.get('index:'+key(id));
        // Playback only reads the preventive index. It must NEVER start a forum
        // search, enqueue work or refresh source pages on the user's behalf.
        return reply({version:1,status:old?.status??'not_indexed',queued:false,mode:'preventive',
          checked_at:old?.at??null,last_success:old?.last_success??null,
          releases:(old?.releases??[]).filter(r=>path==='/v1/vod/season'||id.type==='movie'||r.episode===id.episode)});
      });
    }
    if(path==='/v1/vod/publish') {
      const id=identity(data.identity);if(!id || !['ok','not_found','blocked','login_required','error','rate_limited'].includes(data.status))return reply({},400);
      const clean=releases(data.releases,id);if(!clean || JSON.stringify(clean).length>100000)return reply({},400);
      return this.store.transaction(async tx=>{
        const k='index:'+key(id),old=await tx.get(k);
        const success=data.status==='ok'||data.status==='not_found';
        await tx.put(k,{at:now,status:data.status,releases:success?references(clean,old?.releases,vodKey):old?.releases??[],
          last_success:success?now:old?.last_success??null});
        await tx.delete('job:'+key(id));
        return reply({ok:true,count:success?clean.length:old?.releases?.length??0});
      });
    }
    return reply({},404);
  }
}
