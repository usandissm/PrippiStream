import {test} from 'node:test';
import assert from 'node:assert/strict';
import {VodIndex,identity,releases,sourceId} from './vod-index.mjs';
const id={type:'tv',tmdb:'123',title:'Example',season:2,episode:3};
const row={...id,height:1080,label:'Example.S02E03.1080p.ITA',magnet:'magnet:?xt=urn:btih:'+'a'.repeat(40),verification:'declared'};
function fixture(){
 const records=new Map();const storage={
  get:async k=>records.get(k),put:async(k,v)=>records.set(k,structuredClone(v)),
  delete:async k=>records.delete(k),
  list:async({prefix})=>new Map([...records].filter(([k])=>k.startsWith(prefix))),
  transaction:async fn=>fn(storage)};
 const call=async(path,data)=>{
  // Each call uses a fresh object, like eviction/restart; all jobs are durable.
  const r=await new VodIndex({storage}).fetch(new Request('https://private.test/v1/vod/'+path,
   {method:data?'POST':'GET',body:data?JSON.stringify(data):undefined}));
  return [r.status,await r.json()];
 };
 return {call,records};
}
test('exact identity and strict metadata-only schema',()=>{
 assert.deepEqual(identity(id,true),id);
 assert.equal(identity({...id,tmdb:'https://private.test'},true),null);
 assert.equal(identity({...id,episode:0},true),null);
 assert.equal(releases([{...row,tmdb:'456'}],id),null);
 assert.equal(releases([{...row,verification:'playable'}],id),null);
 assert.equal(releases([{...row,magnet:'https://private.test/file'}],id),null);
 assert.equal(releases([{...row,cookie:'secret',account_password:'secret'}],id)[0].cookie,undefined);
});
test('playback lookup is strictly read-only, including missing and stale titles',async()=>{
 const {call,records}=fixture();
 let result=(await call('lookup',id))[1];
 assert.equal(result.queued,false);assert.equal(result.status,'not_indexed');assert.equal(records.size,0);
 await call('publish',{identity:id,status:'ok',releases:[row]});
 records.get('index:tv:123:2').at=0;
 const before=JSON.stringify([...records]);
 result=(await call('lookup',id))[1];
 assert.equal(result.queued,false);assert.equal(result.mode,'preventive');
 assert.equal(JSON.stringify([...records]),before);
});
test('legacy leases, exact episodes and failure preservation remain supported',async()=>{
 const {call,records}=fixture();
 records.set('job:tv:123:2',{identity:id,queued:Date.now(),lease:0});
 const poll=(await call('poll'))[1];assert.equal(poll.jobs.length,1);
 assert.equal((await call('poll'))[1].jobs.length,0);
 assert.equal((await call('publish',{identity:id,status:'ok',releases:[row,{...row,episode:4}]}))[0],200);
 let result=(await call('lookup',id))[1];
 assert.equal(result.queued,false);assert.equal(result.releases.length,1);assert.equal(result.releases[0].episode,3);
 assert.equal((await call('lookup',{...id,episode:4}))[1].releases[0].episode,4);
 await call('publish',{identity:id,status:'blocked',releases:[]});
 result=(await call('lookup',id))[1];assert.equal(result.status,'blocked');assert.equal(result.releases.length,1);
 assert.ok(result.last_success);
});
test('foreign identity and unsafe source cannot be published',async()=>{
 const {call}=fixture();
 assert.equal((await call('publish',{identity:id,status:'ok',releases:[{...row,season:1}]}))[0],400);
 assert.equal((await call('publish',{identity:id,status:'ok',releases:[{...row,magnet:'magnet:?xt=urn:btih:bad'}]}))[0],400);
});
test('canonical infohash ignores trackers and base32 aliases but rejects conflicting hashes',()=>{
 const hex='magnet:?xt=urn:btih:'+'0'.repeat(40),b32='magnet:?dn=Title&xt=urn:btih:'+'A'.repeat(32)+'&tr=https%3A%2F%2Ftracker.invalid';
 assert.equal(sourceId(hex),sourceId(b32));assert.equal(sourceId(hex),'btih:'+'0'.repeat(40));
 assert.equal(sourceId(hex+'&xt=urn:btih:'+'b'.repeat(40)),null);
 const rows=releases([{...row,magnet:hex},{...row,magnet:b32}],id);
 assert.equal(rows.length,1);
});
test('declarations never become availability or decoded proof and HDR variants are distinct',()=>{
 const clean=releases([{...row,codec:'hevc',dolby_vision:true,dynamic_range:'dolby_vision',availability:'online',decoded_height:2160}],id)[0];
 assert.equal(clean.codec,'hevc');assert.equal(clean.dynamic_range,'dolby_vision');assert.equal(clean.dolby_vision,true);
 assert.equal(clean.availability,'unknown');assert.equal(clean.decoded_height,null);assert.equal(clean.verification,'declared');
});
test('season prefetch is read-only and returns only the exact identity/season',async()=>{
 const {call,records}=fixture();
 await call('publish',{identity:id,status:'ok',releases:[row,{...row,episode:4}]});
 const before=JSON.stringify([...records]);
 const [status,data]=await call('season',{...id,episode:0});
 assert.equal(status,200);assert.equal(data.queued,false);assert.equal(data.mode,'preventive');
 assert.deepEqual(data.releases.map(r=>r.episode),[3,4]);
 assert.equal((await call('season',{...id,season:3,episode:0}))[1].releases.length,0);
 assert.equal(JSON.stringify([...records]),before);
});
