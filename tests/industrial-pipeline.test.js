import test from 'node:test';
import assert from 'node:assert/strict';
import {mkdtemp,readFile,writeFile,mkdir,readdir,rm,rename} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import {join,resolve,sep} from 'node:path';
import {SOURCE_TABLES} from '../scripts/lib/industrial-source.mjs';
import {collectIndustrialSource,sha256} from '../scripts/lib/industrial-cache.mjs';
import {buildIndustrialGeneration,readPublishedIndustrialCatalog} from '../scripts/lib/industrial-publication.mjs';
import {main} from '../scripts/build-industrial-catalog.mjs';
const root=new URL('./fixtures/industrial-sde/20261127T110709Z/',import.meta.url);
const read=async file=>JSON.parse(await readFile(new URL(file,root),'utf8'));
const native=await read('records.json'),provenance=await read('provenance.json');
const policy=JSON.parse(await readFile(new URL('../docs/briefs/industrial-classification-policy.json',import.meta.url),'utf8'));
const schemas=Object.fromEntries(await Promise.all(Object.keys(SOURCE_TABLES).map(async table=>[table,await read(`schemas/${table}.schema.json`)])));
// HTTP and failure mutations are synthetic. Bodies use the already audited factual row projections.
function server(){
  const state={release:provenance.release,versions:Object.fromEntries(Object.keys(SOURCE_TABLES).map(name=>[name,provenance.schemas[name].tableVersion])),
    bodies:{},calls:[],intercept:null};
  for(const table of Object.keys(SOURCE_TABLES)){
    state.bodies[`${table}.schema.json`]=JSON.stringify(schemas[table]);
    state.bodies[`${table}.jsonl`]=Object.values(native).filter(row=>row.table===table).map(row=>JSON.stringify(row.record)).join('\r\n')+'\r\n';
  }
  state.fetch=async(url,options)=>{
    const parsed=new URL(url);state.calls.push({url,headers:options.headers});
    assert.equal(parsed.origin,'https://sde.evetech.net');assert.equal(options.method,'GET');assert.equal(options.redirect,'manual');assert.equal(options.credentials,'omit');
    const intercepted=await state.intercept?.(url,options);if(intercepted)return intercepted;
    if(parsed.pathname.endsWith('/'))return Response.json({release:state.release,tables:Object.fromEntries(Object.entries(state.versions).map(([name,version])=>[name,{version}]))});
    const file=parsed.pathname.split('/').at(-1),table=file.split('.')[0],body=state.bodies[file];
    assert.ok(body!==undefined,`unexpected resource ${url}`);assert.ok(parsed.pathname.includes('/'+state.release+'/'));
    const etag=`"${state.versions[table]}-${file}"`;
    if(options.headers['If-None-Match']===etag)return new Response(null,{status:304,headers:{etag}});
    return new Response(body,{headers:{etag,'content-type':'application/json'}});
  };
  return state;
}
async function environment(t){
  const directory=await mkdtemp(join(tmpdir(),'eve-industrial-pipeline-'));
  t.after(async()=>{const absolute=resolve(directory),base=resolve(tmpdir())+sep;if(!absolute.startsWith(base)||!absolute.slice(base.length).startsWith('eve-industrial-pipeline-'))throw new Error('Unsafe test cleanup.');await rm(absolute,{recursive:true,force:true});});
  const state=server(),options={cacheDir:join(directory,'cache'),outputDir:join(directory,'published'),fetchImpl:state.fetch,policy,now:()=>new Date('2026-11-30T12:00:00Z')};
  return {directory,state,options,build:extra=>buildIndustrialGeneration({...options,...extra}),current:()=>readPublishedIndustrialCatalog(options)};
}
const resource=(result,table,suffix='jsonl')=>result.resources.find(row=>row.table===table&&row.suffix===suffix);

test('downloads one pinned manifest and nine complete tables; verified publication reproduces Rifter',async t=>{
  const env=await environment(t),result=await env.build(),published=await env.current();
  assert.equal(env.state.calls.length,19);assert.equal(result.resources.length,18);
  const rifter=published.catalog.entries.find(row=>row.productTypeId===587);assert.equal(rifter.status,'recipe-ready');assert.equal(rifter.baseSeconds,6000);
  assert.equal(published.provenance.resources.length,18);assert.equal(Object.keys(published.provenance.sourceTableVersions).length,9);
  assert.equal(published.provenance.policy.version,1);assert.equal(published.pointer.generation,result.pointer.generation);
  assert.equal((await readdir(env.options.outputDir)).includes('.publish.lock'),false);
});
test('latest can resolve once through a pinned manifest redirect without changing resource release',async t=>{
  const env=await environment(t);
  env.state.intercept=url=>url.endsWith('/latest/')?new Response(null,{status:302,headers:{location:`/tranquility/${env.state.release}/`}}):null;
  await env.build();const published=await env.current();
  assert.equal(env.state.calls.length,20);assert.equal(published.provenance.manifest.url,`https://sde.evetech.net/tranquility/${env.state.release}/`);
  assert.ok(published.provenance.resources.every(row=>row.confirmedForRelease===env.state.release));
});
test('unchanged versions reuse hash-verified bytes and retain original retrieval times across releases',async t=>{
  const env=await environment(t),first=await env.build();env.state.calls=[];env.state.release='20261128T110709Z';
  const next=await env.build({now:()=>new Date('2026-11-30T13:00:00Z')});
  assert.equal(env.state.calls.length,1);assert.ok(next.resources.every(row=>row.cache==='version-reuse'));
  assert.equal(resource(next,'types').retrievedAt,resource(first,'types').retrievedAt);
  assert.equal(resource(next,'types').confirmedForRelease,env.state.release);assert.equal(next.catalog.source.release,env.state.release);
});
test('concurrent collectors can share a cache while publishing separate complete generations',async t=>{
  const env=await environment(t),otherOutput=join(env.directory,'second-published');
  const outcomes=await Promise.allSettled([env.build(),env.build({outputDir:otherOutput})]);
  for(const outcome of outcomes)assert.equal(outcome.status,'fulfilled',outcome.reason?.message);
  const [first,second]=outcomes.map(outcome=>outcome.value);
  const [published,other]=await Promise.all([env.current(),readPublishedIndustrialCatalog({outputDir:otherOutput})]);
  assert.notEqual(first.pointer.generation,second.pointer.generation);
  assert.deepEqual(published.catalog,other.catalog);
  assert.equal(published.catalog.entries.find(row=>row.productTypeId===587).status,'recipe-ready');
  const reused=await env.build();assert.ok(reused.resources.every(row=>row.cache==='version-reuse'));
});
test('a changed table downloads only its schema and data with all tables tied to the selected manifest',async t=>{
  const env=await environment(t);await env.build();env.state.calls=[];env.state.release='20261128T110709Z';env.state.versions.types='a'.repeat(64);
  const result=await env.build();assert.equal(env.state.calls.length,3);assert.equal(result.resources.filter(row=>row.cache==='download').length,2);
  const published=await env.current();assert.ok(Object.values(published.snapshot.tables).every(table=>table.release===env.state.release));
});
test('conditional 304 responses require verified cached bytes and do not pretend to retrieve new bodies',async t=>{
  const env=await environment(t),first=await env.build();env.state.calls=[];
  const result=await env.build({revalidate:true,now:()=>new Date('2026-11-30T14:00:00Z')});
  assert.equal(env.state.calls.length,19);assert.ok(result.resources.every(row=>row.cache==='not-modified'));
  assert.equal(resource(result,'types').retrievedAt,resource(first,'types').retrievedAt);
  assert.equal(resource(result,'types').validatedAt,'2026-11-30T14:00:00.000Z');
});
test('an identical conditional 200 preserves acquisition identity and does not rewrite the alias',async t=>{
  const env=await environment(t),initial=resource(await env.build(),'types');
  const path=join(env.options.cacheDir,'entries','types-'+initial.version+'-jsonl.json'),before=await readFile(path);
  env.state.release='20261128T110709Z';env.state.intercept=url=>url.endsWith('/types.jsonl')?
    new Response(env.state.bodies['types.jsonl'],{headers:{etag:'"new-edge-tag"'}}):null;
  const row=resource(await env.build({revalidate:true,now:()=>new Date('2026-11-30T14:00:00Z')}),'types');
  for(const field of ['retrievedAt','requestedUrl','url','sha256','headers'])assert.deepEqual(row[field],initial[field]);
  assert.equal(row.cache,'not-modified');assert.equal(row.validatedAt,'2026-11-30T14:00:00.000Z');
  assert.equal(row.validatedUrl,'https://sde.evetech.net/tranquility/20261128T110709Z/types.jsonl');
  assert.equal(row.validationStatus,200);assert.equal(row.validationHeaders.etag,'"new-edge-tag"');assert.deepEqual(await readFile(path),before);
});

test('304 provenance separates the current URL and public headers from the original download',async t=>{
  const env=await environment(t),initial=resource(await env.build(),'types');env.state.release='20261128T110709Z';
  env.state.intercept=url=>url.endsWith('/types.jsonl')?new Response(null,{status:304,headers:{'cache-control':'public','set-cookie':'private'}}):null;
  await env.build({revalidate:true});
  const row=resource((await env.current()).provenance,'types');
  assert.equal(row.url,initial.url);assert.equal(row.requestedUrl,initial.requestedUrl);assert.deepEqual(row.headers,initial.headers);
  assert.equal(row.validatedUrl,'https://sde.evetech.net/tranquility/20261128T110709Z/types.jsonl');
  assert.equal(row.validationStatus,304);assert.deepEqual(row.validationHeaders,{'cache-control':'public'});
});

test('a schema-valid record that cannot be projected reports invalid_projection',async t=>{
  const env=await environment(t),schema=JSON.parse(env.state.bodies['blueprints.schema.json']);
  schema.required=schema.required.filter(key=>key!=='activities');env.state.bodies['blueprints.schema.json']=JSON.stringify(schema);
  const row={...native['blueprints-691.json'].record};delete row.activities;env.state.bodies['blueprints.jsonl']=JSON.stringify(row);
  await assert.rejects(env.build(),{code:'invalid_projection'});await assert.rejects(env.current(),{code:'ENOENT'});
});

test('a failed owner write releases the new publication lock even after a partial write',async t=>{
  const env=await environment(t);
  const writeLockImpl=async(lock,owner)=>{await lock.writeFile(owner.slice(0,4));throw Object.assign(new Error('injected'),{code:'ENOSPC'});};
  await assert.rejects(env.build({writeLockImpl}),{code:'ENOSPC'});
  assert.equal((await readdir(env.options.outputDir)).includes('.publish.lock'),false);assert.equal(env.state.calls.length,0);
  assert.equal((await env.build()).pointer.release,env.state.release);
});

test('failed owner initialization preserves a replacement lock observed at the identity check',async t=>{
  const env=await environment(t),path=join(env.options.outputDir,'.publish.lock');
  const writeLockImpl=async()=>{
    await rename(path,path+'.old');await writeFile(path,'other owner',{flag:'wx'});
    throw Object.assign(new Error('injected'),{code:'EIO'});
  };
  await assert.rejects(env.build({writeLockImpl}),{code:'EIO'});
  assert.equal(await readFile(path,'utf8'),'other owner');assert.equal(env.state.calls.length,0);
});

test('orphan 304 and a changed 304 validator reject without publishing',async t=>{
  const env=await environment(t);env.state.intercept=url=>url.endsWith('/types.schema.json')?new Response(null,{status:304}):null;
  await assert.rejects(env.build(),{code:'orphan_304'});await assert.rejects(env.current(),{code:'ENOENT'});
  env.state.intercept=null;const first=await env.build();
  env.state.intercept=url=>url.endsWith('/types.schema.json')?new Response(null,{status:304,headers:{etag:'"different"'}}):null;
  await assert.rejects(env.build({revalidate:true}),{code:'invalid_304'});assert.equal((await env.current()).pointer.generation,first.pointer.generation);
});
test('a 304 cannot answer an unconditional request even when a body was previously cached',async t=>{
  const env=await environment(t);
  env.state.intercept=url=>url.endsWith('/types.schema.json')?new Response(env.state.bodies['types.schema.json']):null;
  const first=await env.build();
  env.state.intercept=url=>url.endsWith('/types.schema.json')?new Response(null,{status:304}):null;
  await assert.rejects(env.build({revalidate:true}),{code:'invalid_304'});assert.equal((await env.current()).pointer.generation,first.pointer.generation);
});
test('a failed partial update keeps the old pointer and catalog readable',async t=>{
  const env=await environment(t),first=await env.build();env.state.release='20261128T110709Z';env.state.versions.types='b'.repeat(64);env.state.versions.groups='c'.repeat(64);
  env.state.intercept=url=>url.endsWith('/groups.jsonl')?new Response('unavailable',{status:503,headers:{'Retry-After':'60'}}):null;
  await assert.rejects(env.build(),{code:'http_error'});assert.equal((await env.current()).pointer.generation,first.pointer.generation);
  assert.equal((await readdir(env.options.outputDir)).includes('.publish.lock'),false);
});
test('version identity changes, corrupt cached bytes and corrupt published artifacts cannot be silently reused',async t=>{
  const env=await environment(t),first=await env.build();
  env.state.intercept=url=>url.endsWith('/types.jsonl')?new Response(env.state.bodies['types.jsonl']+'\n'):null;
  await assert.rejects(env.build({revalidate:true}),{code:'version_identity_changed'});
  env.state.intercept=null;const body=resource(first,'types');await writeFile(join(env.options.cacheDir,'blobs',body.sha256+'.body'),'corrupt');
  await assert.rejects(env.build(),{code:'cache_corrupt'});assert.equal((await env.current()).pointer.generation,first.pointer.generation);
  await writeFile(join(env.options.outputDir,'generations',first.pointer.generation,'catalog.json'),'{}');
  await assert.rejects(env.current(),{code:'invalid_publication'});
});
test('only the exact version-addressed blob redirect is accepted',async t=>{
  const env=await environment(t),version=env.state.versions.types;
  env.state.intercept=url=>url.endsWith('/types.schema.json')?new Response(null,{status:302,headers:{location:`/blobs/${version}.schema.json`}}):
    url.includes('/blobs/')?new Response(env.state.bodies['types.schema.json']):null;
  assert.equal((await env.build()).resources[0].url,`https://sde.evetech.net/blobs/${version}.schema.json`);
  for(const location of ['https://example.org/stolen.json','/blobs/'+ 'f'.repeat(64)+'.schema.json','/tranquility/20261128T110709Z/types.schema.json']){
    env.state.calls=[];env.state.intercept=url=>url.endsWith('/types.schema.json')?new Response(null,{status:302,headers:{location}}):null;
    await assert.rejects(env.build({revalidate:true}),{code:'unsafe_redirect'});assert.equal(env.state.calls.length,2);
  }
});
test('malformed native JSONL, source type changes, unknown schema keys and duplicate native IDs abort publication',async t=>{
  for(const mode of ['json','type','duplicate','schema']){
    const env=await environment(t);
    if(mode==='json')env.state.bodies['types.jsonl']='{broken}\n';
    if(mode==='type')env.state.bodies['types.jsonl']=JSON.stringify({...native['types-587.json'].record,typeID:'587'})+'\n';
    if(mode==='duplicate')env.state.bodies['types.jsonl']+=env.state.bodies['types.jsonl'].split('\r\n')[0]+'\n';
    if(mode==='schema')env.state.bodies['types.schema.json']=JSON.stringify({...schemas.types,'x-sde-key':'id'});
    await assert.rejects(env.build(),{code:({json:'invalid_jsonl',type:'invalid_record',duplicate:'duplicate_or_invalid_id',schema:'invalid_schema'})[mode]});
    await assert.rejects(env.current(),{code:'ENOENT'});
  }
});
test('row, line, table and aggregate decoded-byte budgets are enforced',async t=>{
  for(const limits of [{rows:1},{lineBytes:20},{tableBytes:20},{totalBytes:20}]){
    const env=await environment(t);await assert.rejects(env.build({limits}),{code:'size_limit'});await assert.rejects(env.current(),{code:'ENOENT'});
  }
});
test('a new publisher cannot steal an existing lock or rewrite its owner',async t=>{
  const env=await environment(t);await mkdir(env.options.outputDir,{recursive:true});await writeFile(join(env.options.outputDir,'.publish.lock'),'other owner');
  await assert.rejects(env.build(),{code:'publication_busy'});assert.equal(await readFile(join(env.options.outputDir,'.publish.lock'),'utf8'),'other owner');assert.equal(env.state.calls.length,0);
});
test('untrusted pointer paths reject before reading outside the generations directory',async t=>{
  const env=await environment(t);await env.build();const path=join(env.options.outputDir,'current.json'),pointer=JSON.parse(await readFile(path,'utf8'));
  pointer.generation='../other';await writeFile(path,JSON.stringify(pointer));await assert.rejects(env.current(),{code:'invalid_publication'});
});
test('manifest release disagreement, invalid UTF-8 and transport failures abort with no publication',async t=>{
  const env=await environment(t);await assert.rejects(env.build({release:'20261128T110709Z'}),{code:'mixed_release'});
  env.state.intercept=url=>url.endsWith('/types.jsonl')?new Response(new Uint8Array([0xff,0xfe])):null;
  await assert.rejects(env.build(),{code:'invalid_jsonl'});
  env.state.intercept=()=>{throw new Error('network unavailable');};await assert.rejects(env.build(),{code:'network_error'});
});

test('invalid schemas and late invalid JSONL never become cache aliases and a fixed server recovers',async t=>{
  for(const suffix of ['schema.json','jsonl']){
    const env=await environment(t),key='types.'+suffix,good=env.state.bodies[key];
    const bad=suffix==='jsonl'?good+'{broken}\n':'{broken';env.state.bodies[key]=bad;
    await assert.rejects(env.build(),{code:suffix==='jsonl'?'invalid_jsonl':'invalid_schema'});
    const alias=join(env.options.cacheDir,'entries',`types-${env.state.versions.types}-${suffix}.json`);
    await assert.rejects(readFile(alias),{code:'ENOENT'});
    assert.equal(await readFile(join(env.options.cacheDir,'blobs',sha256(bad)+'.body'),'utf8'),bad);
    env.state.bodies[key]=good;assert.equal((await env.build()).catalog.entries.find(row=>row.productTypeId===587).status,'recipe-ready');
    assert.ok((await env.build({revalidate:true})).resources.every(row=>row.cache==='not-modified'));
  }
});
test('legacy semantically invalid cache aliases are not reused or sent with If-None-Match',async t=>{
  for(const suffix of ['schema.json','jsonl']){
    const env=await environment(t);await env.build();
    const path=join(env.options.cacheDir,'entries',`types-${env.state.versions.types}-${suffix}.json`),entry=JSON.parse(await readFile(path,'utf8'));
    const bad='{broken}',hash=sha256(bad);await writeFile(join(env.options.cacheDir,'blobs',hash+'.body'),bad);
    await writeFile(path,JSON.stringify({...entry,sha256:hash,bytes:Buffer.byteLength(bad)}));env.state.calls=[];
    const result=await env.build({revalidate:true});assert.equal(result.catalog.entries.find(row=>row.productTypeId===587).status,'recipe-ready');
    const request=env.state.calls.find(call=>call.url.endsWith('/types.'+suffix));assert.equal(request.headers['If-None-Match'],undefined);
    assert.notEqual(JSON.parse(await readFile(path,'utf8')).sha256,hash);assert.equal(await readFile(join(env.options.cacheDir,'blobs',hash+'.body'),'utf8'),bad);
  }
});
test('new native required fields validate before projection without becoming projection requirements',async t=>{
  const env=await environment(t),schema=structuredClone(schemas.types);schema.required.push('portionSize');schema.$defs.Localized.required.push('fr');
  env.state.bodies['types.schema.json']=JSON.stringify(schema);
  const rows=env.state.bodies['types.jsonl'].trim().split(/\r?\n/).map(text=>JSON.parse(text));
  for(const row of rows){row.portionSize??=1;row.name.fr='synthetic translated fixture';}
  env.state.bodies['types.jsonl']=rows.map(row=>JSON.stringify(row)).join('\n');
  assert.equal((await env.build()).catalog.entries.find(row=>row.productTypeId===587).status,'recipe-ready');
  delete rows[0].portionSize;env.state.versions.types='f'.repeat(64);env.state.bodies['types.jsonl']=rows.map(row=>JSON.stringify(row)).join('\n');
  await assert.rejects(env.build(),{code:'invalid_record'});
});
test('failed generation writes remove only the new unpublished directory and preserve older generations',async t=>{
  const env=await environment(t),first=await env.build(),generations=join(env.options.outputDir,'generations');
  await mkdir(join(generations,'unrelated-evidence'));const previous=(await readdir(generations)).sort();
  await assert.rejects(env.build({writeFileImpl:async(path,...args)=>{
    if(path.endsWith('catalog.json'))throw Object.assign(new Error('synthetic disk failure'),{code:'EIO'});
    return writeFile(path,...args);
  }}),{code:'EIO'});
  assert.deepEqual((await readdir(generations)).sort(),previous);assert.equal((await env.current()).pointer.generation,first.pointer.generation);
});
function delayedBody(text,{gap=30,parts=4,reset=false}={}){
  const bytes=new TextEncoder().encode(text),step=Math.ceil(bytes.length/parts);let position=0,cancelled=false;
  return new ReadableStream({async pull(controller){
    await new Promise(resolve=>setTimeout(resolve,gap));if(cancelled)return;
    if(reset){controller.error(new Error('synthetic socket reset; private detail'));return;}
    if(position>=bytes.length){controller.close();return;}controller.enqueue(bytes.slice(position,position+step));position+=step;
  },cancel(){cancelled=true;}});
}
test('a progressing body can exceed the response-header timeout while staying inside idle and total budgets',async t=>{
  const env=await environment(t);env.state.intercept=url=>url.endsWith('/types.jsonl')?new Response(delayedBody(env.state.bodies['types.jsonl'])):null;
  assert.equal((await env.build({limits:{timeoutMs:15,idleTimeoutMs:200,downloadTimeoutMs:2000}})).catalog.entries.find(row=>row.productTypeId===587).status,'recipe-ready');
});
test('socket resets are network errors, while idle, header and overall budget expiry are timeouts',async t=>{
  for(const mode of ['reset','idle','headers','total']){
    const env=await environment(t),baseline=await env.build();
    env.state.intercept=url=>mode==='headers'&&url.endsWith('/latest/')?new Promise(()=>{}):url.endsWith('/types.jsonl')
      ?new Response(delayedBody(env.state.bodies['types.jsonl'],{reset:mode==='reset',gap:mode==='idle'?80:15,parts:mode==='total'?50:4})):null;
    await assert.rejects(env.build({revalidate:true,limits:{timeoutMs:40,idleTimeoutMs:mode==='idle'?25:200,downloadTimeoutMs:mode==='total'?70:2000}}),{code:mode==='reset'?'network_error':'timeout'});
    assert.equal((await env.current()).pointer.generation,baseline.pointer.generation);
  }
});
test('the collector requires explicit valid options and the CLI rejects ambiguous directories',async()=>{
  await assert.rejects(collectIndustrialSource({cacheDir:'',release:'20260231T110709Z'}),{code:'invalid_options'});
  await assert.rejects(main([]),/Explicit --cache/);
  await assert.rejects(main(['--cache','same','--output','same']),/must be separate/);
  await assert.rejects(main(['--cache','same','--output','same/..nested']),/must be separate/);
  await assert.rejects(main(['--cache','one','--output','two','--release','x','--release','y']),/Duplicate option/);
});

test('a rotated validator survives a redirect and a third run without changing acquisition evidence',async t=>{
  const env=await environment(t),first=resource(await env.build(),'types'),blob='https://sde.evetech.net/blobs/'+first.version+'.jsonl';
  env.state.release='20261128T110709Z';const seen=[];
  env.state.intercept=(url,options)=>{
    if(url.endsWith('/types.jsonl'))return new Response(null,{status:302,headers:{location:blob}});
    if(url!==blob)return;
    seen.push(options.headers['If-None-Match']);
    return new Response(seen.length===1?env.state.bodies['types.jsonl']:null,{status:seen.length===1?200:304,headers:{etag:'"rotated"'}});
  };
  for(const status of [200,304]){
    const row=resource(await env.build({revalidate:true}),'types');
    assert.equal(row.validationStatus,status);assert.deepEqual(row.headers,first.headers);assert.equal(row.validatedUrl,blob);
    assert.equal(row.validationRequestedUrl,'https://sde.evetech.net/tranquility/20261128T110709Z/types.jsonl');
    assert.deepEqual(row.validationRedirects,[{url:row.validationRequestedUrl,to:blob,status:302}]);
  }
  assert.deepEqual(seen,[first.headers.etag,'"rotated"']);
});

test('manifest Date can correct a slow clock only within two minutes',async t=>{
  const env=await environment(t),at=Date.parse('2026-11-27T11:07:09Z');
  env.state.intercept=url=>url.endsWith('/')?Response.json({release:env.state.release,tables:Object.fromEntries(
    Object.entries(env.state.versions).map(([name,version])=>[name,{version}]))},{headers:{date:new Date(at).toUTCString()}}):null;
  await assert.rejects(env.build({now:()=>new Date(at-121000)}),/local clock/);
  assert.equal(env.state.calls.length,1);
  await env.build({now:()=>new Date(at-120000)});
  const current=await env.current();assert.equal(current.provenance.manifest.clockOffsetMs,120000);
  assert.equal(current.snapshot.source.retrievedAt,new Date(at).toISOString());
});
