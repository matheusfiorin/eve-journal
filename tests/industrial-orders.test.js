import test from 'node:test';
import assert from 'node:assert/strict';
import {mkdtemp,readFile,writeFile,readdir,rm} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import {join,resolve,dirname,basename} from 'node:path';
import {createHash} from 'node:crypto';
import {spawnSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';
import {collectIndustrialOrders,OrderCollectionError} from '../scripts/lib/industrial-orders.mjs';
import {quoteIndustrialOrders} from '../industrial-market.js';

// All HTTP interactions are injected synthetic responses; no live API, real pilot or actual current prices.
const BASE=Date.parse('2026-12-02T21:00:00Z'),selection={regionId:10000001,typeId:34,orderType:'all'},digest=bytes=>createHash('sha256').update(bytes).digest('hex');
const order=(id=1,extra={})=>({order_id:id,type_id:34,location_id:60000001,system_id:30000001,volume_total:100,volume_remain:100,min_volume:1,
  price:2,is_buy_order:false,duration:90,issued:'2026-12-01T21:00:00Z',range:'station',...extra});
const headers=(time=BASE,extra={})=>({'content-type':'application/json','cache-control':'public','date':new Date(time).toUTCString(),
  'last-modified':new Date(time-1000).toUTCString(),'expires':new Date(time+300000).toUTCString(),etag:'"synthetic-body"',
  'x-pages':'1','x-compatibility-date':'2020-01-01',...extra});
const response=(rows=[order()],extra={},time=BASE,status=200)=>new Response(status===304?null:typeof rows==='string'?rows:JSON.stringify(rows),{status,headers:headers(time,extra)});
const codes=result=>result.report.issues.map(issue=>issue.code);
async function fixture(t){
  const root=await mkdtemp(join(tmpdir(),'eve-industrial-orders-test-'));let time=BASE;
  t.after(async()=>{const target=resolve(root);assert.equal(dirname(target),resolve(tmpdir()));assert.ok(basename(target).startsWith('eve-industrial-orders-test-'));await rm(target,{recursive:true,force:true});});
  return {root,now:()=>new Date(time),set:ms=>time=ms,run:(fetchImpl,extra={})=>collectIndustrialOrders({cacheDir:root,selection,now:()=>new Date(time),fetchImpl,
    limits:{intervalMs:0,...extra.limits},...extra,...(extra.limits?{limits:{intervalMs:0,...extra.limits}}:{})})};
}
const pointer=async root=>join(root,'books',(await readdir(join(root,'books'))).find(name=>name.endsWith('.json')));
const current=async root=>readFile(await pointer(root));
const rejects=(fn,code)=>assert.rejects(fn,error=>error instanceof OrderCollectionError&&error.code===code);

test('complete pages become a hashed, native-schema-validated packet with public GET-only query identities',async t=>{
  const f=await fixture(t),calls=[];
  const result=await f.run(async(url,options)=>{calls.push({url,options});return response([order(calls.length)],{'x-pages':'2',etag:'"page-'+calls.length+'"'});});
  assert.equal(result.status,'collected');assert.equal(result.report.requests,2);assert.equal(result.packet.pages.length,2);
  assert.deepEqual(result.packet.pages.map(page=>page.query.page),[1,2]);
  for(const {url,options} of calls){
    const parsed=new URL(url);assert.equal(parsed.origin,'https://esi.evetech.net');assert.equal(parsed.pathname,'/markets/10000001/orders');
    assert.equal(parsed.searchParams.get('type_id'),'34');assert.equal(parsed.searchParams.get('order_type'),'all');
    assert.equal(options.method,'GET');assert.equal(options.redirect,'manual');assert.equal(options.credentials,'omit');
    assert.equal(options.headers['X-Compatibility-Date'],'2026-11-19');assert.equal(options.headers['X-Tenant'],'tranquility');
    assert.equal(options.headers.Authorization,undefined);assert.equal(options.headers.Cookie,undefined);assert.equal(options.body,undefined);
  }
  const manifest=JSON.parse(await current(f.root));assert.equal(manifest.contractSha256.length,64);
  for(const page of result.packet.pages){const raw=await readFile(join(f.root,'blobs',page.bodySha256+'.body'));assert.equal(digest(raw),page.bodySha256);}
});

test('fresh whole-book reuse does not fetch, rewrite the pointer or advance original observation/validation times',async t=>{
  const f=await fixture(t),first=await f.run(async()=>response()),saved=await current(f.root);f.set(BASE+10000);
  const cached=await f.run(async()=>assert.fail('Fresh cache must not request ESI'));
  assert.equal(cached.status,'cached');assert.equal(cached.report.requests,0);assert.equal(cached.report.reused,1);
  assert.deepEqual(cached.packet,first.packet);assert.deepEqual(await current(f.root),saved);
});

test('304 reuse validates the exact cached body, preserves its original times and records the later validation',async t=>{
  const f=await fixture(t),first=await f.run(async()=>response());f.set(BASE+301000);
  const result=await f.run(async(url,options)=>{assert.equal(options.headers['If-None-Match'],'"synthetic-body"');return response(null,{
    'last-modified':headers()['last-modified'],'expires':new Date(BASE+601000).toUTCString()},BASE+301000,304);});
  assert.equal(result.status,'collected');assert.equal(result.report.revalidated,1);assert.equal(result.report.downloaded,0);
  assert.equal(result.packet.pages[0].bodyRetrievedAt,first.packet.pages[0].bodyRetrievedAt);
  assert.equal(result.packet.pages[0].lastModifiedAt,first.packet.pages[0].lastModifiedAt);
  assert.equal(result.packet.pages[0].bodySha256,first.packet.pages[0].bodySha256);
  assert.equal(result.packet.pages[0].validatedAt,new Date(BASE+301000).toISOString());
});

test('an unsolicited 304 has no body and never means a valid empty book',async t=>{
  const f=await fixture(t),result=await f.run(async()=>response(null,{},BASE,304));assert.equal(result.status,'incomplete');assert.equal(result.packet,null);
  assert.ok(codes(result).includes('orphan_304'));assert.equal((await readdir(join(f.root,'books'))).length,0);
});

test('a 304 cannot switch ETag or original generation while retaining old body bytes',async t=>{
  for(const change of [{etag:'"different"'},{'last-modified':new Date(BASE+300000).toUTCString()}]){
    const f=await fixture(t);await f.run(async()=>response());const saved=await current(f.root);f.set(BASE+301000);
    const result=await f.run(async()=>response(null,change,BASE+301000,304));assert.equal(result.status,'retained');assert.deepEqual(await current(f.root),saved);
    assert.equal(result.report.requests,change.etag?1:2);
    assert.deepEqual(codes(result),change.etag?['validator_mismatch']:['generation_changed_on_304','orphan_304']);
  }
});

test('advancing Last-Modified on every 304 recovers every window without relabelling the cached body',async t=>{
  const f=await fixture(t);await f.run(async()=>response());
  for(let cycle=1;cycle<=6;cycle++){
    const time=BASE+cycle*301000,calls=[];f.set(time);
    const result=await f.run(async(url,options)=>{
      const tag=options.headers['If-None-Match'];calls.push(tag);
      return tag?response(null,{},time,304):response([order(cycle+1)],{},time);
    });
    assert.deepEqual(calls,['"synthetic-body"',undefined]);assert.equal(result.status,'collected');
    assert.equal(result.report.downloaded,1);assert.equal(result.report.revalidated,0);assert.equal(result.report.notBefore,null);
    assert.equal(result.packet.pages[0].orders[0].order_id,cycle+1);
    assert.equal(result.packet.pages[0].bodyRetrievedAt,new Date(time).toISOString());
    assert.equal(result.packet.pages[0].lastModifiedAt,new Date(time-1000).toISOString());
    assert.deepEqual(JSON.parse(await readFile(join(f.root,'holds.json'),'utf8')).reload,{});
  }
});

test('an unchanged body gets a new observation only from a full response after a changed 304',async t=>{
  const f=await fixture(t),seed=await f.run(async()=>response()),time=BASE+301000;f.set(time);
  const result=await f.run(async(url,options)=>options.headers['If-None-Match']?response(null,{},time,304):response([order()],{},time));
  assert.equal(result.status,'collected');assert.equal(result.report.requests,2);assert.deepEqual(codes(result),['generation_changed_on_304']);
  assert.equal(result.packet.pages[0].bodySha256,seed.packet.pages[0].bodySha256);
  assert.equal(result.packet.pages[0].bodyRetrievedAt,new Date(time).toISOString());
  const reused=await f.run(async()=>assert.fail('The replacement is still fresh'));
  assert.equal(reused.status,'cached');assert.deepEqual(reused.packet,result.packet);
});

test('a changed 304 cannot trigger a restart with invalid pagination or an unreviewed version',async t=>{
  for(const [patch,code] of [[{'x-pages':'0'},'invalid_page_count'],[{'x-compatibility-date':'2026-11-19'},'unreviewed_response_version']]){
    const f=await fixture(t);await f.run(async()=>response());const saved=await current(f.root);f.set(BASE+301000);
    const result=await f.run(async()=>response(null,patch,BASE+301000,304));
    assert.equal(result.status,'retained');assert.equal(result.report.requests,1);assert.deepEqual(codes(result),[code]);
    assert.deepEqual(await current(f.root),saved);
  }
});

test('a changed generation on a later 304 restarts at page one without any validators',async t=>{
  const f=await pagedCache(t),time=BASE+301000,calls=[];
  const result=await f.run(async(url,options)=>{
    const page=Number(new URL(url).searchParams.get('page')),conditional=!!options.headers['If-None-Match'];
    calls.push([page,conditional]);const head={'x-pages':'2'};
    if(conditional&&page===2)return response(null,head,time,304);
    return response([order(conditional?page:page+10)],head,time);
  });
  assert.equal(result.status,'collected');assert.deepEqual(calls,[[1,true],[2,true],[1,false],[2,false]]);
  assert.deepEqual(result.packet.pages.map(page=>page.orders[0].order_id),[11,12]);
});

test('the immediate 304 restart honours rate holds and the shared request limit',async t=>{
  for(const limited of [true,false]){
    const f=await fixture(t);await f.run(async()=>response());const saved=await current(f.root);f.set(BASE+301000);
    const result=await f.run(async()=>response(null,limited?{'retry-after':'600'}:{},BASE+301000,304),
      {limits:{requests:limited?2:1}});
    assert.equal(result.status,'retained');assert.equal(result.report.requests,1);
    assert.ok(codes(result).includes(limited?'rate_hold':'request_limit'));assert.deepEqual(await current(f.root),saved);
    assert.equal(result.report.notBefore,new Date(BASE+(limited?901000:601000)).toISOString());
  }
});

test('a failed immediate restart keeps the recovery flag until a complete book is published',async t=>{
  const f=await fixture(t);await f.run(async()=>response());const saved=await current(f.root);f.set(BASE+301000);
  const write=async(path,...args)=>{if(dirname(path)===join(f.root,'books'))throw Error('injected');return writeFile(path,...args);};
  const result=await f.run(async(url,options)=>options.headers['If-None-Match']?response(null,{},BASE+301000,304):
    response([order(2)],{},BASE+301000),{writeFileImpl:write});
  assert.equal(result.status,'retained');assert.equal(result.report.requests,2);assert.ok(codes(result).includes('cache_io_error'));
  assert.deepEqual(await current(f.root),saved);
  f.set(BASE+601000);const tags=[];
  const recovered=await f.run(async(url,options)=>{tags.push(options.headers['If-None-Match']);return response([order(3)],{},BASE+601000);});
  assert.deepEqual(tags,[undefined]);assert.equal(recovered.status,'collected');
  assert.deepEqual(JSON.parse(await readFile(join(f.root,'holds.json'),'utf8')).reload,{});
});

test('an incomplete later page preserves the previous whole book without relabelling its age',async t=>{
  const f=await fixture(t),first=await f.run(async()=>response()),saved=await current(f.root);f.set(BASE+301000);
  const result=await f.run(async url=>new URL(url).searchParams.get('page')==='1'?response([order(2)],{'x-pages':'2'},BASE+301000):response([],{},BASE+301000,404));
  assert.equal(result.status,'retained');assert.ok(codes(result).includes('http_error'));assert.deepEqual(result.packet,first.packet);assert.deepEqual(await current(f.root),saved);
  const quote=quoteIndustrialOrders(result.packet,{version:1,basis:'acquisition',quantity:1,asOf:f.now().toISOString(),repackaged:true,
    station:{id:60000001,systemId:30000001,regionId:10000001,kind:'npc-station'}});
  assert.equal(quote.quote,null);assert.ok(quote.issues.some(issue=>issue.code==='expired_book'));
});

test('a second 304 on the unconditional pass defers recovery until expiry',async t=>{
  const f=await fixture(t);await f.run(async()=>response());const saved=await current(f.root);f.set(BASE+301000);
  const changed=await f.run(async()=>response(null,{},BASE+301000,304));assert.equal(changed.status,'retained');assert.deepEqual(await current(f.root),saved);
  assert.equal(changed.report.requests,2);assert.ok(codes(changed).includes('orphan_304'));
  assert.ok(codes(changed).includes('generation_changed_on_304'));assert.equal(changed.report.notBefore,new Date(BASE+601000).toISOString());
  f.set(BASE+302000);const held=await f.run(async()=>assert.fail('Do not refetch before the new server expiry'));assert.equal(held.report.requests,0);
  f.set(BASE+601000);const recovered=await f.run(async(url,options)=>{assert.equal(options.headers['If-None-Match'],undefined);return response([order()],{},BASE+601000);});
  assert.equal(recovered.status,'collected');assert.deepEqual(JSON.parse(await readFile(join(f.root,'holds.json'),'utf8')).reload,{});
  f.set(BASE+902000);const checked=await f.run(async(url,options)=>{assert.equal(options.headers['If-None-Match'],'"synthetic-body"');
    return response(null,{'last-modified':headers(BASE+601000)['last-modified']},BASE+902000,304);});
  assert.equal(checked.status,'collected');assert.equal(checked.report.revalidated,1);assert.equal(checked.packet.pages[0].bodyRetrievedAt,recovered.packet.pages[0].bodyRetrievedAt);
});

test('failed publication after an incompatible 304 keeps recovery unconditional until a book is committed',async t=>{
  const f=await fixture(t);await f.run(async()=>response());const saved=await current(f.root);
  f.set(BASE+301000);await f.run(async()=>response(null,{},BASE+301000,304));
  f.set(BASE+601000);
  const write=async(path,...args)=>{if(dirname(path)===join(f.root,'books'))throw Error('injected');return writeFile(path,...args);};
  const failed=await f.run(async()=>response([order(2)],{},BASE+601000),{writeFileImpl:write});
  assert.equal(failed.status,'retained');assert.deepEqual(await current(f.root),saved);
  f.set(BASE+901000);let sent;
  const recovered=await f.run(async(url,options)=>{sent=options.headers;return response([order(3)],{},BASE+901000);});
  assert.equal(sent['If-None-Match'],undefined);assert.equal(recovered.status,'collected');
  assert.deepEqual(JSON.parse(await readFile(join(f.root,'holds.json'),'utf8')).reload,{});
});

test('failure to clear recovery state after publication keeps the new book and reports the warning',async t=>{
  const f=await fixture(t);await f.run(async()=>response());f.set(BASE+301000);
  await f.run(async()=>response(null,{},BASE+301000,304));f.set(BASE+601000);
  const write=async(path,...args)=>{if(basename(path).startsWith('holds.json.'))throw Error('injected');return writeFile(path,...args);};
  const result=await f.run(async()=>response([order(2)],{},BASE+601000),{writeFileImpl:write});
  assert.equal(result.status,'collected');assert.ok(codes(result).includes('hold_write_failed'));
  const cached=await f.run(async()=>assert.fail('Published book must still be usable'));
  assert.equal(cached.status,'cached');assert.equal(cached.packet.pages[0].orders[0].order_id,2);
});

async function pagedCache(t){
  const f=await fixture(t);
  const seeded=await f.run(async url=>response([order(Number(new URL(url).searchParams.get('page')))],{'x-pages':'2'}));
  assert.equal(seeded.status,'collected');f.set(BASE+301000);return f;
}
function splitRefresh(f,calls,reused=1,changedCount=false,splitAgain=false){
  return async(url,options)=>{
    const page=Number(new URL(url).searchParams.get('page')),conditional=options.headers['If-None-Match']!==undefined;
    calls.push([page,conditional]);const time=f.now().getTime();
    if(conditional&&page===reused){
      const head=headers(time,{'x-pages':'2'});delete head['last-modified'];
      return new Response(null,{status:304,headers:head});
    }
    const count=changedCount&&(!conditional||page===2)?'3':'2';
    const price=page===reused?2:2+(time-BASE)/301000,etag=page===reused?'"synthetic-body"':'"price-'+price+'"';
    return response([order(page,{price})],{'x-pages':count,etag},time-(!conditional&&splitAgain&&page===2?1000:0));
  };
}

test('mixed pages after a 304 without Last-Modified recover in the same run in either page order',async t=>{
  const books=[await pagedCache(t),await pagedCache(t)];
  for(let cycle=1;cycle<=6;cycle++)for(const [index,f] of books.entries()){
    f.set(BASE+cycle*301000);const calls=[],result=await f.run(splitRefresh(f,calls,index+1),{limits:{orders:2}});
    assert.equal(result.status,'collected');assert.deepEqual(calls,[[1,true],[2,true],[1,false],[2,false]]);
    assert.equal(result.report.requests,4);assert.equal(result.report.revalidated,1);assert.equal(result.report.downloaded,3);
    assert.ok(result.packet.pages.every(page=>page.lastModifiedAt===new Date(f.now().getTime()-1000).toISOString()));
    assert.equal(result.packet.pages[index].orders[0].price,2);assert.equal(result.packet.pages[1-index].orders[0].price,2+cycle);
    const cached=await f.run(async()=>assert.fail('Recovered packet must be reusable'));
    assert.equal(cached.status,'cached');assert.deepEqual(cached.packet,result.packet);
  }
});

test('a page count split after 304 restarts pagination with the new count',async t=>{
  const f=await pagedCache(t),calls=[],result=await f.run(splitRefresh(f,calls,1,true));
  assert.equal(result.status,'collected');assert.equal(result.packet.pages.length,3);
  assert.deepEqual(calls,[[1,true],[2,true],[1,false],[2,false],[3,false]]);
});

test('a second split retains the prior book without a third pass',async t=>{
  const f=await pagedCache(t),saved=await current(f.root),calls=[],result=await f.run(splitRefresh(f,calls,1,false,true));
  assert.equal(result.status,'retained');assert.ok(codes(result).includes('mixed_page_generation'));
  assert.deepEqual(calls,[[1,true],[2,true],[1,false],[2,false]]);assert.deepEqual(await current(f.root),saved);
  assert.equal(result.report.notBefore,new Date(BASE+601000).toISOString());
});

test('unconditional recovery shares the original request budget and preserves the pointer on failure',async t=>{
  const f=await pagedCache(t),saved=await current(f.root),calls=[];
  const result=await f.run(splitRefresh(f,calls),{limits:{requests:3}});
  assert.equal(result.status,'retained');assert.ok(codes(result).includes('request_limit'));
  assert.deepEqual(calls,[[1,true],[2,true],[1,false]]);assert.deepEqual(await current(f.root),saved);
});

test('failed pointer publication after a mixed-page restart preserves the previous generation',async t=>{
  const f=await pagedCache(t),saved=await current(f.root),calls=[];
  const write=async(path,...args)=>{if(dirname(path)===join(f.root,'books'))throw Error('injected');return writeFile(path,...args);};
  const result=await f.run(splitRefresh(f,calls),{writeFileImpl:write});
  assert.equal(result.status,'retained');assert.ok(codes(result).includes('cache_io_error'));
  assert.equal(calls.length,4);assert.deepEqual(await current(f.root),saved);
});

test('a delayed validation preserves corrected HTTP age on disk reuse',async t=>{
  const f=await fixture(t),first=await f.run(async()=>{f.set(BASE+5000);return response([order()],{age:'60'});});
  assert.equal(first.packet.pages[0].expiresAt,new Date(BASE+240000).toISOString());
  f.set(BASE+200000);const reused=await f.run(async()=>assert.fail('Unexpired cache must remain valid'));
  assert.equal(reused.report.requests,0);assert.deepEqual(reused.packet,first.packet);
});

test('a short-lived middle page stops pagination and defers through the latest page expiry',async t=>{
  const f=await fixture(t);
  const result=await f.run(async url=>{
    const page=Number(new URL(url).searchParams.get('page'));
    return response([order(page)],{'x-pages':'3',expires:new Date(BASE+(page===2?2000:300000)).toUTCString()});
  });
  assert.equal(result.report.requests,2);assert.ok(codes(result).includes('near_expiry'));
  assert.equal(result.report.notBefore,new Date(BASE+300000).toISOString());assert.equal(result.packet,null);
});

test('changing page counts, generations or duplicate IDs never replace a complete generation',async t=>{
  for(const kind of ['count','generation','duplicate']){
    const f=await fixture(t);await f.run(async()=>response());const saved=await current(f.root);f.set(BASE+301000);
    const result=await f.run(async url=>{
      const page=Number(new URL(url).searchParams.get('page')),extra={'x-pages':kind==='count'&&page===2?'3':'2'};
      if(kind==='generation'&&page===2)extra['last-modified']=new Date(BASE+299000).toUTCString();
      return response([order(kind==='duplicate'?1:page)],extra,BASE+301000);
    });
    assert.equal(result.status,'retained',kind);assert.deepEqual(await current(f.root),saved);
    assert.ok(codes(result).some(code=>['changing_page_count','mixed_page_generation','duplicate_order'].includes(code)),kind);
  }
});

test('missing, zero, malformed or over-limit X-Pages metadata cannot establish completeness',async t=>{
  for(const value of [null,'0','1, 2','101']){
    const f=await fixture(t),head=headers();if(value===null)delete head['x-pages'];else head['x-pages']=value;
    const result=await f.run(async()=>new Response('[]',{headers:head}));assert.equal(result.status,'incomplete');assert.ok(codes(result).includes('invalid_page_count'));
  }
});

test('near-expiry observations defer recollection and do not repeatedly refresh the same fresh server page',async t=>{
  const f=await fixture(t),until=new Date(BASE+2000).toISOString();
  const result=await f.run(async()=>response([order()],{expires:new Date(BASE+2000).toUTCString()}));
  assert.equal(result.status,'incomplete');assert.ok(codes(result).includes('near_expiry'));assert.equal(result.report.notBefore,until);
  const held=await f.run(async()=>assert.fail('A deferred query must not fetch'));assert.ok(codes(held).includes('rate_hold'));assert.equal(held.report.requests,0);
});

test('Cache-Control maximum age and Age reduce freshness rather than resetting a CDN body age',async t=>{
  const f=await fixture(t),result=await f.run(async()=>response([order()],{'cache-control':'public, max-age=300',age:'180',
    date:new Date(BASE-120000).toUTCString(),'last-modified':new Date(BASE-200000).toUTCString(),expires:new Date(BASE+900000).toUTCString()}));
  assert.equal(result.status,'collected');assert.equal(result.packet.pages[0].expiresAt,new Date(BASE+120000).toISOString());
});

test('304 Cache-Control reuse can extend validation freshness without advancing Last-Modified',async t=>{
  const f=await fixture(t),first=await f.run(async()=>response([order()],{'cache-control':'public,max-age=300'}));f.set(BASE+301000);
  const head={'date':f.now().toUTCString(),'x-pages':'1','x-compatibility-date':'2020-01-01'};
  const result=await f.run(async()=>new Response(null,{status:304,headers:head}));assert.equal(result.status,'collected');
  assert.equal(result.packet.pages[0].expiresAt,new Date(BASE+601000).toISOString());assert.equal(result.packet.pages[0].lastModifiedAt,first.packet.pages[0].lastModifiedAt);
});

test('unknown/expired/private cache policy or unknown response compatibility cannot publish a new book',async t=>{
  for(const patch of [{'cache-control':'no-store'},{'cache-control':'private'},{'cache-control':'no-cache'},{expires:'invalid'},
    {expires:new Date(BASE).toUTCString()},{date:'Dec 2 2026 21:00Z'},{'cache-control':'max-age="300'},
    {'x-compatibility-date':'2026-11-19'}]){
    const f=await fixture(t),result=await f.run(async()=>response([order()],patch));assert.equal(result.status,'incomplete');assert.equal(result.packet,null);
  }
});

test('429 Retry-After persists across calls and query selections without sleeping or retrying inside a hold',async t=>{
  const f=await fixture(t),limited=await f.run(async()=>response([],{'retry-after':'90'},BASE,429));
  assert.equal(limited.report.requests,1);assert.equal(limited.report.notBefore,new Date(BASE+90000).toISOString());
  f.set(BASE+1000);const held=await f.run(async()=>assert.fail('No request during a shared-IP hold'),{selection:{...selection,typeId:35}});
  assert.equal(held.report.requests,0);assert.ok(codes(held).includes('rate_hold'));
  f.set(BASE+90000);assert.equal((await f.run(async()=>response([order()],{},BASE+90000))).status,'collected');
});

test('legacy error reset is honoured on 420 and exhausted successful responses',async t=>{
  for(const status of [420,200]){
    const f=await fixture(t),result=await f.run(async()=>response([order()],{'x-esi-error-limit-remain':'0','x-esi-error-limit-reset':'45'},BASE,status));
    assert.equal(result.report.notBefore,new Date(BASE+45000).toISOString());
    if(status===420)assert.ok(codes(result).includes('rate_limited'));else assert.equal(result.status,'collected');
  }
});

test('low market token budget pauses a multi-page collection for the observed full floating window',async t=>{
  const f=await fixture(t),result=await f.run(async()=>response([order()],{'x-pages':'2','x-ratelimit-group':'market-order',
    'x-ratelimit-limit':'12000/15m','x-ratelimit-remaining':'1','x-ratelimit-used':'2'}));
  assert.equal(result.report.requests,1);assert.equal(result.status,'incomplete');assert.ok(codes(result).includes('rate_hold'));
  assert.equal(result.report.notBefore,new Date(BASE+900000).toISOString());
});

test('missing Retry-After uses a documented conservative cooldown and unreviewed token headers fail closed',async t=>{
  for(const patch of [{},{'retry-after':'invalid'}]){
    const f=await fixture(t),result=await f.run(async()=>response([],patch,BASE,429));assert.equal(result.report.notBefore,new Date(BASE+900000).toISOString());
  }
  const f=await fixture(t),result=await f.run(async()=>response([order()],{'x-ratelimit-group':'new-group'}));
  assert.equal(result.status,'incomplete');assert.ok(codes(result).includes('unreviewed_rate_headers'));assert.equal(result.report.notBefore,new Date(BASE+900000).toISOString());
});

test('a server Retry-After prevents transient retries instead of being treated as a zero-cost unlimited 5xx',async t=>{
  const f=await fixture(t),result=await f.run(async()=>response([],{'retry-after':'120'},BASE,503));
  assert.equal(result.report.requests,1);assert.ok(codes(result).includes('server_hold'));assert.equal(result.report.notBefore,new Date(BASE+120000).toISOString());
});

test('network/5xx retries are bounded and can recover without cache-busting or credential headers',async t=>{
  for(const first of ['network','server']){
    const f=await fixture(t);let calls=0;
    const result=await f.run(async()=>{if(!calls++){if(first==='network')throw Error('private-url-must-not-leak');return response([],{},BASE,502);}return response();});
    assert.equal(result.status,'collected');assert.equal(result.report.requests,2);assert.equal(JSON.stringify(result.report).includes('private-url'),false);
  }
  const f=await fixture(t),result=await f.run(async()=>response([],{},BASE,500));assert.equal(result.report.requests,2);assert.ok(codes(result).includes('server_error'));
});

test('uncooperative response headers and stalled bodies are bounded by real timers',async t=>{
  for(const kind of ['headers','body']){
    const f=await fixture(t),start=performance.now();
    const result=await f.run(kind==='headers'?async()=>new Promise(()=>{}):async()=>new Response(new ReadableStream({pull:()=>new Promise(()=>{})}),{headers:headers()}),
      {limits:{attempts:1,headerMs:15,idleMs:15,resourceMs:40,collectionMs:100}});
    assert.equal(result.status,'incomplete');assert.ok(codes(result).includes('request_timeout'));assert.ok(performance.now()-start<1000);
  }
});

test('page/total byte limits and total request budgets cannot be bypassed with multiple pages or retries',async t=>{
  for(const limits of [{pageBytes:10},{totalBytes:300},{requests:1}]){
    const f=await fixture(t),result=await f.run(async url=>response([order(Number(new URL(url).searchParams.get('page')))],{'x-pages':'2'}),{limits});
    assert.equal(result.status,'incomplete');assert.ok(codes(result).some(code=>['size_limit','request_limit'].includes(code)));
  }
});

test('redirects and a fetch implementation that changes the approved URL are rejected without following them',async t=>{
  for(const mode of ['redirect','changed-url']){
    const f=await fixture(t),result=await f.run(async()=>{
      if(mode==='redirect')return new Response(null,{status:302,headers:{location:'https://elsewhere.invalid/orders'}});
      const value=response();Object.defineProperty(value,'url',{value:'https://elsewhere.invalid/orders'});return value;
    });assert.equal(result.report.requests,1);assert.ok(codes(result).includes('unsafe_redirect'));
  }
});

test('native schema/semantic changes and mixed type/side data cannot be stored as a complete source',async t=>{
  for(const row of [order(1,{price:'2'}),order(1,{range:'future-range'}),order(1,{volume_remain:-1}),order(1,{type_id:35}),order(1,{is_buy_order:'false'})]){
    const f=await fixture(t),result=await f.run(async()=>response([row]));assert.equal(result.status,'incomplete');assert.equal(result.packet,null);
  }
});

test('source numeric literals are checked before float precision loss can masquerade as safe cents or integer IDs',async t=>{
  for(const [field,literal] of [['price','1.0000000000000000001'],['order_id','9007199254740991.1'],['price','1e-3'],['order_id','1e9999']]){
    const f=await fixture(t),raw=JSON.stringify([order()]).replace(new RegExp('"'+field+'":\\d+'),'"'+field+'":'+literal);
    const result=await f.run(async()=>response(raw));assert.equal(result.status,'incomplete');assert.ok(codes(result).some(code=>['inexact_source_number','unsafe_source_number'].includes(code)),field);
  }
  const f=await fixture(t),raw=JSON.stringify([order()]).replace('"price":2','"price":1.0100').replace('"order_id":1','"order_id":1e0');
  assert.equal((await f.run(async()=>response(raw))).status,'collected');
});

test('invalid JSON/UTF-8, unexpected media types and invalid header validators remain failed updates',async t=>{
  for(const produce of [()=>response('{'),()=>new Response(Uint8Array.from([255]),{headers:headers()}),()=>response([],{'content-type':'text/html'}),()=>response([],{etag:'unquoted'})]){
    const f=await fixture(t),result=await f.run(async()=>produce());assert.equal(result.status,'incomplete');assert.equal(result.packet,null);
  }
});

test('additive nested metadata does not inherit order-price or ID units merely by reusing field names',async t=>{
  const f=await fixture(t),extra={order_id:1.25,is_buy_order:true,price:0.001},result=await f.run(async()=>response([order(1,{future_metadata:extra})]));
  assert.equal(result.status,'collected');assert.deepEqual(result.packet.pages[0].orders[0].future_metadata,extra);
});

test('cached descriptors cannot extend HTTP expiry or substitute another validator',async t=>{
  for(const patch of [{expiresAt:new Date(BASE+900000).toISOString()},{etag:'"other"'},{pageCount:2},{lastModifiedAt:new Date(BASE-2000).toISOString()}]){
    const f=await fixture(t);await f.run(async()=>response());const path=await pointer(f.root),doc=JSON.parse(await readFile(path));
    Object.assign(doc.pages[0],patch);await writeFile(path,JSON.stringify(doc));f.set(BASE+301000);
    let sent;const result=await f.run(async(url,options)=>{sent=options.headers;return response([order(2)],{},BASE+301000);});
    assert.equal(result.status,'collected');assert.ok(codes(result).includes('cache_rejected'));assert.equal(sent['If-None-Match'],undefined);
  }
});

test('a corrupted cached body is re-downloaded without a conditional validator and atomically repaired',async t=>{
  const f=await fixture(t),first=await f.run(async()=>response()),sha=first.packet.pages[0].bodySha256;
  await writeFile(join(f.root,'blobs',sha+'.body'),'invalid-cache');f.set(BASE+301000);
  const result=await f.run(async(url,options)=>{assert.equal(options.headers['If-None-Match'],undefined);return response([order()],{},BASE+301000);});
  assert.equal(result.status,'collected');assert.ok(codes(result).includes('cache_rejected'));assert.equal(digest(await readFile(join(f.root,'blobs',sha+'.body'))),sha);
});

test('a digest-consistent but schema-invalid legacy cache is not trusted for conditional requests',async t=>{
  const f=await fixture(t);await f.run(async()=>response());const path=await pointer(f.root),doc=JSON.parse(await readFile(path)),bad=Buffer.from(JSON.stringify([order(1,{price:'bad'})]));
  doc.pages[0].bodySha256=digest(bad);doc.pages[0].bytes=bad.length;await writeFile(join(f.root,'blobs',digest(bad)+'.body'),bad);await writeFile(path,JSON.stringify(doc));
  const result=await f.run(async(url,options)=>{assert.equal(options.headers['If-None-Match'],undefined);return response();});
  assert.equal(result.status,'collected');assert.ok(codes(result).includes('cache_rejected'));
});

test('a failed pointer write leaves the last complete book byte-for-byte intact',async t=>{
  const f=await fixture(t);await f.run(async()=>response());const saved=await current(f.root);f.set(BASE+301000);
  const write=async(path,...args)=>{if(dirname(path)===join(f.root,'books'))throw Object.assign(Error('injected'),{code:'EIO'});return writeFile(path,...args);};
  const result=await f.run(async()=>response([order(2)],{},BASE+301000),{writeFileImpl:write});
  assert.equal(result.status,'retained');assert.ok(codes(result).includes('cache_io_error'));assert.deepEqual(await current(f.root),saved);
  assert.equal((await readdir(join(f.root,'books'))).some(name=>name.endsWith('.pending')),false);
});

test('expiry during local blob writes still prevents replacing the previous complete pointer',async t=>{
  const f=await fixture(t);await f.run(async()=>response());const saved=await current(f.root);f.set(BASE+301000);
  const write=async(path,...args)=>{await writeFile(path,...args);if(dirname(path)===join(f.root,'blobs'))f.set(BASE+602000);};
  const result=await f.run(async()=>response([order(2)],{},BASE+301000),{writeFileImpl:write});
  assert.equal(result.status,'retained');assert.ok(codes(result).includes('near_expiry'));assert.deepEqual(await current(f.root),saved);
});

for(const code of ['near_expiry','cache_lock_changed'])test('pending pointer must still be publishable at rename: '+code,async t=>{
  const f=await fixture(t);await f.run(async()=>response());const saved=await current(f.root);f.set(BASE+301000);
  const write=async(path,...args)=>{
    await writeFile(path,...args);
    if(dirname(path)!==join(f.root,'books'))return;
    if(code==='near_expiry')f.set(BASE+602000);else await writeFile(join(f.root,'collector.lock'),'other-owner');
  };
  const result=await f.run(async()=>response([order(2)],{},BASE+301000),{writeFileImpl:write});
  assert.equal(result.status,'retained');assert.ok(codes(result).includes(code));assert.deepEqual(await current(f.root),saved);
  assert.equal((await readdir(join(f.root,'books'))).some(name=>name.endsWith('.pending')),false);
});

test('an existing lock is never stolen or deleted, and a changed lock owner cannot publish',async t=>{
  const f=await fixture(t);await f.run(async()=>response());const saved=await current(f.root),path=join(f.root,'collector.lock');
  await writeFile(path,'other-owner');await rejects(()=>f.run(async()=>assert.fail('Locked cache cannot fetch')),'cache_busy');assert.equal(await readFile(path,'utf8'),'other-owner');
  await rm(path);f.set(BASE+301000);
  const result=await f.run(async()=>{await writeFile(path,'new-owner');return response([order(2)],{},BASE+301000);});
  assert.equal(result.status,'retained');assert.ok(codes(result).includes('cache_lock_changed'));assert.equal(await readFile(path,'utf8'),'new-owner');assert.deepEqual(await current(f.root),saved);
});

test('a malformed persisted hold cannot become permission to send new requests',async t=>{
  const f=await fixture(t);await f.run(async()=>response());f.set(BASE+301000);await writeFile(join(f.root,'holds.json'),'{');
  const result=await f.run(async()=>assert.fail('Invalid hold must fail closed'));assert.equal(result.status,'retained');assert.equal(result.report.requests,0);
});

test('future cache validation and regressing clocks never become fresh observations',async t=>{
  const f=await fixture(t);await f.run(async()=>response());f.set(BASE-1000);
  const result=await f.run(async()=>assert.fail('Future cache needs clock review'));assert.ok(codes(result).includes('future_cache'));assert.equal(result.status,'retained');
  const g=await fixture(t);let calls=0;const bad=await g.run(async()=>response(),{now:()=>new Date(BASE-(calls++?1000:0))});assert.ok(codes(bad).includes('invalid_clock'));
});

test('distinct selections have distinct pointers, even when the complete body bytes happen to be identical',async t=>{
  const f=await fixture(t);await f.run(async()=>response());
  const result=await f.run(async(url,options)=>{assert.equal(options.headers['If-None-Match'],undefined);assert.equal(new URL(url).pathname,'/markets/10000002/orders');return response();},
    {selection:{...selection,regionId:10000002}});
  assert.equal(result.status,'collected');assert.equal((await readdir(join(f.root,'books'))).filter(name=>name.endsWith('.json')).length,2);
});

test('collector packets feed the market estimator while final declared charges remain explicitly required',async t=>{
  const f=await fixture(t),collected=await f.run(async url=>{
    const first=new URL(url).searchParams.get('page')==='1';return response([order(first?1:2,{price:first?1.01:1.25,volume_remain:first?3:7})],{'x-pages':'2'});
  });
  const request={version:1,basis:'acquisition',quantity:10,asOf:f.now().toISOString(),repackaged:true,
    station:{id:60000001,systemId:30000001,regionId:10000001,kind:'npc-station'}};
  const gross=quoteIndustrialOrders(collected.packet,request);assert.equal(gross.grossCents,1178);assert.equal(gross.totalCents,null);
  const value=quoteIndustrialOrders(collected.packet,{...request,charges:{id:'explicit',contextKey:gross.chargeContextKey,feesCents:11,alternativeTransportCents:0,
    observedAt:f.now().toISOString(),validUntil:collected.packet.pages[0].expiresAt}});assert.equal(value.totalCents,1189);assert.equal(value.quote.kind,'esi-orders-with-declared-charges');
});

test('invalid selections/options/limits and CLI arguments fail before any public request',async()=>{
  for(const badSelection of [{regionId:1,typeId:34},{...selection,regionId:2**53},{...selection,orderType:'default'},{...selection,url:'https://elsewhere.invalid'}]){
    await rejects(()=>collectIndustrialOrders({cacheDir:'unused',selection:badSelection}),'invalid_selection');
  }
  await rejects(()=>collectIndustrialOrders({cacheDir:'unused',selection,limits:{pages:101}}),'invalid_limits');
  await rejects(()=>collectIndustrialOrders({cacheDir:'unused',selection,credentials:'secret'}),'invalid_options');
  const file=fileURLToPath(new URL('../scripts/collect-industrial-orders.mjs',import.meta.url));
  const help=spawnSync(process.execPath,[file,'--help'],{encoding:'utf8'});assert.equal(help.status,0);assert.match(help.stdout,/Usage:/);
  const bad=spawnSync(process.execPath,[file,'--cache','unused','--region','1','--type','34'],{encoding:'utf8'});assert.equal(bad.status,1);assert.match(bad.stderr,/invalid_arguments/);
});

test('total resource and collection deadlines also bound bodies that keep producing small chunks',async t=>{
  const f=await fixture(t);let cancelled=false;
  const body=new ReadableStream({async pull(controller){await new Promise(done=>setTimeout(done,10));if(!cancelled)controller.enqueue(new Uint8Array([32]));},cancel(){cancelled=true;}});
  const result=await f.run(async()=>new Response(body,{headers:headers()}),{limits:{attempts:1,idleMs:30,resourceMs:45,collectionMs:100}});
  assert.equal(result.status,'incomplete');assert.ok(codes(result).includes('request_timeout'),JSON.stringify(result.report));
  const g=await fixture(t),collected=await g.run(async()=>{await new Promise(done=>setTimeout(done,20));return response([order()],{'x-pages':'2'});},
    {limits:{attempts:1,headerMs:25,resourceMs:30,collectionMs:30}});
  assert.equal(collected.status,'incomplete');assert.ok(codes(collected).some(code=>['request_timeout','collection_timeout'].includes(code)));
});

test('invalid 304 metadata schedules an unconditional full book after the hold',async t=>{
  for(const [name,code] of [['x-pages','invalid_page_count'],['x-compatibility-date','unreviewed_response_version'],['cache-control','unsupported_cache_policy']]){
    const f=await fixture(t);await f.run(async()=>response());const saved=await current(f.root);f.set(BASE+301000);
    const bad=await f.run(async()=>{
      const r=response(null,{'last-modified':headers()['last-modified']},BASE+301000,304);
      if(name==='cache-control')r.headers.set(name,'no-store');else r.headers.delete(name);
      return r;
    });
    assert.equal(bad.status,'retained');assert.deepEqual(codes(bad),[code]);assert.deepEqual(await current(f.root),saved);
    f.set(BASE+602000);const requests=[];
    const fresh=await f.run(async(url,options)=>{requests.push(options.headers['If-None-Match']);return response([order(2)],{},BASE+602000);});
    assert.deepEqual(requests,[undefined]);assert.equal(fresh.status,'collected');
    assert.deepEqual(JSON.parse(await readFile(join(f.root,'holds.json'),'utf8')).reload,{});
  }
});

test('corrupt holds block traffic, persist a recovery deadline and then allow collection',async t=>{
  for(const broken of ['', '{"version":1', '{"version":1,"queries":[],"notBefore":null}']){
    const f=await fixture(t);await writeFile(join(f.root,'holds.json'),broken);
    const first=await f.run(async()=>assert.fail());assert.deepEqual(codes(first),['invalid_hold_state']);
    assert.equal(first.report.notBefore,new Date(BASE+900000).toISOString());assert.equal(first.report.requests,0);
    f.set(BASE+899999);assert.deepEqual(codes(await f.run(async()=>assert.fail())),['rate_hold']);
    f.set(BASE+900000);assert.equal((await f.run(async()=>response([],{},BASE+900000))).status,'collected');
  }
});

test('server holds accept date Retry-After and fail closed on an invalid value',async t=>{
  for(const [value,wait] of [[new Date(BASE+66000).toUTCString(),66000],['broken',900000]]){
    const f=await fixture(t),result=await f.run(async()=>response([],{'retry-after':value},BASE,503));
    assert.equal(result.report.notBefore,new Date(BASE+wait).toISOString());assert.equal(result.report.requests,1);
    assert.ok(codes(result).includes('server_hold'));f.set(BASE+wait-1);
    assert.equal((await f.run(async()=>assert.fail())).report.requests,0);
  }
});

test('partial owner initialization releases only the lock we created',async t=>{
  for(const replace of [false,true]){
    const f=await fixture(t),path=join(f.root,'collector.lock');
    const writeLockImpl=async handle=>{
      await handle.writeFile('partial');
      if(replace){await handle.close();await rm(path);await writeFile(path,'someone-else');}
      throw Error('disk full');
    };
    await assert.rejects(f.run(async()=>assert.fail(),{writeLockImpl}),/disk full/);
    if(replace)assert.equal(await readFile(path,'utf8'),'someone-else');
    else assert.equal((await f.run(async()=>response())).status,'collected');
  }
});

test('a bounded server Date can anchor retrieval without extending expiry or admitting later orders',async t=>{
  const f=await fixture(t),result=await f.run(async()=>response([order()],{},BASE+120000));
  assert.equal(result.status,'collected');const page=result.packet.pages[0];
  assert.equal(page.bodyRetrievedAt,new Date(BASE+120000).toISOString());
  assert.equal(page.expiresAt,new Date(BASE+300000).toISOString());
  assert.equal((await f.run(async()=>assert.fail())).status,'cached');
  const g=await fixture(t),late=await g.run(async()=>response([],{},BASE+121000));
  assert.ok(codes(late).includes('invalid_page_window'));
  const h=await fixture(t),future=await h.run(async()=>response([order(1,{issued:new Date(BASE+119500).toISOString()})],{},BASE+120000));
  assert.ok(codes(future).includes('future_order'));
});

test('a transient projection read failure is retryable within the same process',async t=>{
  const fs=(await import('node:fs/promises')).default,{syncBuiltinESMExports}=await import('node:module');
  const read=fs.readFile,collector=await import('../scripts/lib/industrial-orders.mjs?retry-contract');
  const f=await fixture(t),run=()=>collector.collectIndustrialOrders({selection,cacheDir:f.root,now:f.now,fetchImpl:async()=>response([],{},+f.now())});
  try{
    fs.readFile=(file,...args)=>String(file).endsWith('/contracts.json')?Promise.reject(Error('EMFILE')):read(file,...args);
    syncBuiltinESMExports();assert.ok(codes(await run()).includes('cache_io_error'));
  }finally{fs.readFile=read;syncBuiltinESMExports();}
  f.set(BASE+301000);assert.equal((await run()).status,'collected');
});
