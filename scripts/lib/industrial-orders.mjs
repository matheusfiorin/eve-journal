// Private, bounded public-market collection. Only a complete validated book replaces the mutable cache pointer.
import {mkdir,open,readFile,writeFile,rename,unlink,lstat} from 'node:fs/promises';
import {randomUUID} from 'node:crypto';
import {atomicWrite as atomic,sha256 as sha} from './industrial-files.mjs';
import {join,resolve} from 'node:path';
import Ajv2020 from 'ajv/dist/2020.js';
import addFormats from 'ajv-formats';
import {normalizeIndustrialOrderBook,INDUSTRIAL_MARKET_COMPATIBILITY} from '../../industrial-market.js';

const ORIGIN='https://esi.evetech.net',HASH=/^[a-f0-9]{64}$/,MAX=BigInt(Number.MAX_SAFE_INTEGER);
const PROFILE='0fd74a7aaaafc210341770d398d8f6ff224be96f59a2f9fada7920c635065264';
const HEADER_NAMES=['cache-control','date','age','expires','last-modified','etag','content-type','content-encoding','x-pages','x-compatibility-date',
  'retry-after','x-ratelimit-group','x-ratelimit-limit','x-ratelimit-remaining','x-ratelimit-used','x-esi-error-limit-remain','x-esi-error-limit-reset'];
const NUMBER_FIELDS=new Set(['order_id','type_id','location_id','system_id','volume_total','volume_remain','min_volume','price','duration']);
export const ORDER_COLLECTION_LIMITS={pageBytes:2*1024*1024,totalBytes:16*1024*1024,pages:100,orders:10000,requests:120,attempts:2,
  headerMs:15000,idleMs:15000,resourceMs:30000,collectionMs:120000,intervalMs:100,minFreshnessMs:3000};
export class OrderCollectionError extends Error{
  constructor(code){super('Industrial orders: '+code+'.');this.name='OrderCollectionError';this.code=code;}
}
const fail=code=>{throw new OrderCollectionError(code);};
const plain=value=>value!==null&&typeof value==='object'&&!Array.isArray(value);
const safe=(n,min=0)=>Number.isSafeInteger(n)&&n>=min;
const iso=ms=>new Date(ms).toISOString();
const integerHeader=value=>typeof value==='string'&&/^\d{1,15}$/.test(value)&&safe(Number(value))?Number(value):null;
const timeHeader=value=>typeof value==='string'&&/^(Mon|Tue|Wed|Thu|Fri|Sat|Sun), \d{2} [A-Z][a-z]{2} \d{4} \d{2}:\d{2}:\d{2} GMT$/.test(value)
  &&Number.isFinite(Date.parse(value))&&new Date(Date.parse(value)).toUTCString()===value?Date.parse(value):null;
const etag=value=>typeof value==='string'&&value.length<=512&&/^(W\/)?"[^"\r\n]*"$/.test(value);
function selected(value){
  if(!plain(value)||Object.keys(value).some(key=>!['regionId','typeId','orderType'].includes(key))||!safe(value.regionId,1)||!safe(value.typeId,1)
    ||!['all','buy','sell'].includes(value.orderType))fail('invalid_selection');
  return {regionId:value.regionId,typeId:value.typeId,orderType:value.orderType,tenant:'tranquility',compatibilityDate:INDUSTRIAL_MARKET_COMPATIBILITY,language:'en'};
}
async function boundedFile(path,max){
  const stat=await lstat(path);if(!stat.isFile()||stat.isSymbolicLink()||stat.size>max)fail('invalid_cache_file');
  const bytes=await readFile(path);if(bytes.length>max)fail('size_limit');return bytes;
}
let contractPromise;
function contract(){
  return contractPromise??=Promise.resolve().then(async()=>{
    // The Node CLI ships with this pinned projection until the ESI contract has a separate runtime package.
    const document=JSON.parse(await readFile(new URL('../../tests/fixtures/industrial-esi/2026-11-19/contracts.json',import.meta.url),'utf8'));
    const spec=document.projection;if(document.projectionSha256!==PROFILE||sha(JSON.stringify(spec))!==PROFILE||spec.info.version!==INDUSTRIAL_MARKET_COMPATIBILITY)fail('unreviewed_contract');
    function expand(value,active=new Set()){
      if(!value||typeof value!=='object')return value;
      if(value.$ref){
        if(Object.keys(value).length!==1||!value.$ref.startsWith('#/components/')||active.has(value.$ref))fail('unreviewed_contract');
        const target=value.$ref.slice(2).split('/').reduce((node,key)=>node?.[key.replace(/~1/g,'/').replace(/~0/g,'~')],spec);
        if(!target)fail('unreviewed_contract');return expand(target,new Set([...active,value.$ref]));
      }
      return Array.isArray(value)?value.map(item=>expand(item,active)):Object.fromEntries(Object.entries(value).map(([key,item])=>[key,expand(item,active)]));
    }
    const ajv=new Ajv2020({strict:true,allErrors:false,coerceTypes:false,useDefaults:false,removeAdditional:false});addFormats(ajv,{mode:'full'});
    return ajv.compile(expand(spec.paths['/markets/{region_id}/orders'].get.responses['200'].content['application/json'].schema));
  }).catch(error=>{contractPromise=undefined;throw error;});
}
function scaledLiteral(source,scale){
  if(typeof source!=='string'||source.length>128)fail('unsafe_source_number');
  const match=/^(-?)(\d+)(?:\.(\d+))?(?:[eE]([+-]?\d+))?$/.exec(source);if(!match)fail('unsafe_source_number');
  const shift=scale+Number(match[4]??0)-(match[3]?.length??0);if(!Number.isSafeInteger(shift)||Math.abs(shift)>128)fail('unsafe_source_number');
  let value=BigInt(match[2]+(match[3]??''));
  if(shift>=0)value*=10n**BigInt(shift);else{const divisor=10n**BigInt(-shift);if(value%divisor!==0n)fail('inexact_source_number');value/=divisor;}
  if(match[1])value=-value;if(value>MAX||value< -MAX)fail('unsafe_source_number');return value;
}
async function nativeRows(bytes){
  let rows;const sources=new WeakMap();
  try{
    rows=JSON.parse(new TextDecoder('utf-8',{fatal:true}).decode(bytes),function(key,value,context){
      if(typeof value==='number'&&NUMBER_FIELDS.has(key)){
        if(!sources.has(this))sources.set(this,new Map());sources.get(this).set(key,context?.source);
      }
      return value;
    });
  }catch(error){if(error instanceof OrderCollectionError)throw error;fail('invalid_json');}
  // Only direct native order fields have reviewed units. Nested additive metadata remains uninterpreted.
  if(Array.isArray(rows))for(const row of rows)if(plain(row))for(const key of NUMBER_FIELDS)if(typeof row[key]==='number'){
    const exact=scaledLiteral(sources.get(row)?.get(key),key==='price'?2:0),value=row[key];
    if(key!=='price'&&(!Number.isSafeInteger(value)||BigInt(value)!==exact))fail('unsafe_source_number');
    if(key==='price'&&scaledLiteral(String(value),2)!==exact)fail('inexact_source_number');
  }
  const validate=await contract();if(!validate(rows))fail('invalid_source_schema');return rows;
}
function headersOf(response){
  const result={};for(const key of HEADER_NAMES){const value=response.headers.get(key);if(value!==null){if(value.length>4096)fail('invalid_headers');result[key]=value;}}
  return result;
}
function cacheTimes(headers,start,received){
  const date=timeHeader(headers.date),modified=timeHeader(headers['last-modified']),expires=timeHeader(headers.expires),age=integerHeader(headers.age??'0');
  const control=headers['cache-control']??'';
  if(date===null||modified===null||age===null||/(?:^|,)\s*(?:no-store|private|no-cache)(?:\s*(?:,|=|$))/i.test(control))fail('unsupported_cache_policy');
  const directives=control.split(',').map(value=>value.trim()),maxAge=directives.filter(value=>/^max-age\s*=/i.test(value));
  if(maxAge.length>1)fail('unsupported_cache_policy');
  let lifetime;if(maxAge.length){const m=/^max-age\s*=\s*(?:(\d{1,10})|"(\d{1,10})")$/i.exec(maxAge[0]);if(!m)fail('unsupported_cache_policy');lifetime=Number(m[1]??m[2])*1000;}
  else{if(expires===null)fail('unknown_expiry');lifetime=expires-date;}
  // RFC 9111 corrected age: a reused/CDN body does not become young when a response is received locally.
  const currentAge=Math.max(0,received-date,age*1000+Math.max(0,received-start));
  const until=received+lifetime-currentAge;if(!Number.isSafeInteger(until)||until<=received)fail('expired_response');
  return {lastModifiedAt:iso(modified),expiresAt:iso(until)};
}
const packetPage=entry=>({query:entry.query,pageCount:entry.pageCount,bodyRetrievedAt:entry.bodyRetrievedAt,validationStartedAt:entry.validationStartedAt,
  validatedAt:entry.validatedAt,lastModifiedAt:entry.lastModifiedAt,expiresAt:entry.expiresAt,etag:entry.etag,bodySha256:entry.bodySha256,
  responseCompatibilityDate:entry.responseCompatibilityDate,orders:entry.orders});
function observed(query,entries){
  const packet={version:1,query,pages:entries.map(packetPage)},book=normalizeIndustrialOrderBook(packet);
  if(book.status!=='observed')fail(book.issues[0]?.code??'incomplete_book');return {packet,book};
}
async function cachedBook(path,root,query,limits){
  const document=JSON.parse((await boundedFile(path,512*1024)).toString('utf8'));
  if(!plain(document)||document.version!==1||document.contractSha256!==PROFILE||JSON.stringify(document.query)!==JSON.stringify(query)
    ||!Array.isArray(document.pages)||document.pages.length>limits.pages)fail('invalid_cached_book');
  const entries=[];let total=0,rows=0;
  for(const entry of document.pages){
    if(!plain(entry)||!HASH.test(entry.bodySha256??'')||!safe(entry.bytes,1)||entry.bytes>limits.pageBytes
      ||!plain(entry.headers)||Object.keys(entry.headers).some(key=>!HEADER_NAMES.includes(key))||Object.values(entry.headers).some(value=>typeof value!=='string'||value.length>4096)
      ||entry.etag!==null&&!etag(entry.etag))fail('invalid_cached_book');
    // Corrected expiry is min(Date + lifetime, request start + lifetime - Age), independent of receipt time.
    const start=Date.parse(entry.validationStartedAt),headers=entry.headers;
    if(!Number.isFinite(start)||entry.etag!==(headers.etag??null)||entry.pageCount!==integerHeader(headers['x-pages'])
      ||entry.responseCompatibilityDate!==headers['x-compatibility-date'])fail('invalid_cached_book');
    const times=cacheTimes(headers,start,Date.parse(entry.validatedAt));
    if(entry.lastModifiedAt!==times.lastModifiedAt||entry.expiresAt!==times.expiresAt)fail('invalid_cached_book');
    total+=entry.bytes;if(total>limits.totalBytes)fail('size_limit');
    const bytes=await boundedFile(join(root,'blobs',entry.bodySha256+'.body'),limits.pageBytes);
    if(bytes.length!==entry.bytes||sha(bytes)!==entry.bodySha256)fail('cache_digest_mismatch');
    const orders=await nativeRows(bytes);rows+=orders.length;if(rows>limits.orders)fail('size_limit');
    entries.push({...entry,orders,body:bytes});
  }
  return {...observed(query,entries),entries};
}
async function holdState(path){
  let state;try{state=JSON.parse((await boundedFile(path,256*1024)).toString('utf8'));}catch(error){
    if(error.code==='ENOENT')return {version:1,notBefore:null,queries:{},reload:{}};
    if(error instanceof SyntaxError)fail('invalid_hold_state');throw error;
  }
  if(state?.version!==1||!plain(state.queries)||Object.keys(state.queries).length>1000
    ||state.notBefore!==null&&(!Number.isFinite(Date.parse(state.notBefore))||iso(Date.parse(state.notBefore))!==state.notBefore)
    ||Object.entries(state.queries).some(([key,value])=>!HASH.test(key)||typeof value!=='string'||!Number.isFinite(Date.parse(value))||iso(Date.parse(value))!==value))fail('invalid_hold_state');
  if(state.reload===undefined)state.reload={};
  if(!plain(state.reload)||Object.keys(state.reload).length>1000||Object.entries(state.reload).some(([key,value])=>!HASH.test(key)||value!==true))fail('invalid_hold_state');
  return state;
}

export async function collectIndustrialOrders(options={}){
  if(!plain(options)||Object.keys(options).some(key=>!['cacheDir','selection','fetchImpl','now','limits','writeFileImpl','writeLockImpl'].includes(key)))fail('invalid_options');
  const {cacheDir,fetchImpl=globalThis.fetch,now=()=>new Date(),writeFileImpl=writeFile,writeLockImpl=writeFile}=options,query=selected(options.selection);
  if(typeof cacheDir!=='string'||!cacheDir.trim()||typeof fetchImpl!=='function'||typeof now!=='function'||typeof writeFileImpl!=='function'||typeof writeLockImpl!=='function')fail('invalid_options');
  const limits={...ORDER_COLLECTION_LIMITS,...options.limits};
  if(Object.keys(limits).some(key=>!Object.hasOwn(ORDER_COLLECTION_LIMITS,key)||!safe(limits[key],['intervalMs','minFreshnessMs'].includes(key)?0:1)
    ||limits[key]>(['intervalMs','minFreshnessMs'].includes(key)?60000:ORDER_COLLECTION_LIMITS[key])))fail('invalid_limits');
  const root=resolve(cacheDir),key=sha(JSON.stringify(query)),pointer=join(root,'books',key+'.json'),statePath=join(root,'holds.json');
  for(const path of [root,join(root,'books'),join(root,'blobs')]){await mkdir(path,{recursive:true,mode:0o700});const stat=await lstat(path);if(!stat.isDirectory()||stat.isSymbolicLink())fail('unsafe_cache_directory');}
  const lockPath=join(root,'collector.lock'),owner=randomUUID();let lock,owned=false;
  try{lock=await open(lockPath,'wx',0o600);}catch(error){if(error.code==='EEXIST')fail('cache_busy');throw error;}
  const started=performance.now(),report={requests:0,downloaded:0,revalidated:0,reused:0,bytes:0,startedAt:null,finishedAt:null,notBefore:null,issues:[]};
  let prior=null,state=null,lastClock=-Infinity,attemptExpiry=0,pageExpiry=Infinity,lastRequest=-Infinity;
  const clock=()=>{const value=now();if(!(value instanceof Date)||!Number.isFinite(value.getTime())||value.getTime()<lastClock)fail('invalid_clock');return lastClock=value.getTime();};
  const result=(status,packet)=>{report.finishedAt=iso(lastClock);return {version:1,status,query,packet,report};};
  const assertOwner=async()=>{if((await boundedFile(lockPath,128)).toString('utf8')!==owner)fail('cache_lock_changed');};
  const persist=async()=>{await assertOwner();await atomic(statePath,Buffer.from(JSON.stringify(state)+'\n'),writeFileImpl,assertOwner);};
  const cooldown=()=>Math.max(Date.parse(state?.notBefore??'')||0,Date.parse(state?.queries[key]??'')||0);
  const defer=async(until,global=false)=>{
    if(!Number.isSafeInteger(until)||until>253402300799999)fail('invalid_rate_headers');
    const at=clock();for(const [id,time] of Object.entries(state.queries))if(Date.parse(time)<=at)delete state.queries[id];
    if(global)state.notBefore=iso(Math.max(Date.parse(state.notBefore??'')||0,until));
    else{if(!Object.hasOwn(state.queries,key)&&Object.keys(state.queries).length>=1000)fail('hold_limit');state.queries[key]=iso(Math.max(Date.parse(state.queries[key]??'')||0,until));}
    report.notBefore=cooldown()>at?iso(cooldown()):null;await persist();
  };
  const reload=async()=>{
    if(state.reload[key])return;
    if(Object.keys(state.reload).length>=1000)fail('hold_limit');
    state.reload[key]=true;await persist();
  };
  const remaining=()=>limits.collectionMs-(performance.now()-started);
  const pause=async ms=>{if(remaining()<=ms)fail('collection_timeout');if(ms>0)await new Promise(done=>setTimeout(done,ms));};
  async function rate(headers,status,at){
    let until=0;
    const raw=headers['retry-after'],seconds=integerHeader(raw),date=timeHeader(raw);
    const retry=seconds!==null?at+seconds*1000:date;
    const legacy=integerHeader(headers['x-esi-error-limit-remain']),reset=integerHeader(headers['x-esi-error-limit-reset']);
    if(raw!==undefined&&retry===null)report.issues.push({code:'invalid_retry_after'});
    if(retry!==null)until=retry;
    else if(status===420)until=at+(reset??60)*1000;
    else if(status===429||status>=500&&raw!==undefined)until=at+900000;
    if(legacy!==null&&legacy<5)until=Math.max(until,at+(reset??60)*1000);
    const group=headers['x-ratelimit-group'],budget=integerHeader(headers['x-ratelimit-remaining']),used=integerHeader(headers['x-ratelimit-used']);
    if(group!==undefined||headers['x-ratelimit-limit']!==undefined||headers['x-ratelimit-remaining']!==undefined||headers['x-ratelimit-used']!==undefined){
      const limit=/^(\d+)\/(\d+)(m|h)$/.exec(headers['x-ratelimit-limit']??'');
      if(group!=='market-order'||!limit||!safe(Number(limit[1]),1)||!safe(Number(limit[2]),1)||budget===null||used===null||budget>Number(limit[1])||used>Number(limit[1])){
        await defer(Math.max(until,at+900000),true);fail('unreviewed_rate_headers');
      }
      if(budget<5)until=Math.max(until,at+Number(limit[2])*(limit[3]==='h'?3600000:60000));
    }
    if(until>at)await defer(until,true);
  }
  async function request(page,cached){
    for(let attempt=0;attempt<limits.attempts;attempt++){
      if(state.notBefore&&Date.parse(state.notBefore)>clock())fail('rate_hold');
      if(report.requests>=limits.requests)fail('request_limit');
      await pause(Math.max(0,limits.intervalMs-(performance.now()-lastRequest)));
      const controller=new AbortController(),resourceStart=performance.now(),requestStart=clock();let response,reader,complete=false;
      if(pageExpiry-requestStart<=limits.minFreshnessMs)fail('near_expiry');
      const bound=async(operation,ms)=>{
        const totalLeft=remaining(),resourceLeft=limits.resourceMs-(performance.now()-resourceStart);
        if(totalLeft<=0)fail('collection_timeout');if(resourceLeft<=0)fail('request_timeout');
        const budget=Math.min(ms,totalLeft,resourceLeft),timeoutCode=totalLeft<=Math.min(ms,resourceLeft)?'collection_timeout':'request_timeout';
        let timer;try{return await Promise.race([Promise.resolve().then(operation),new Promise((resolve,reject)=>{timer=setTimeout(()=>{reject(new OrderCollectionError(timeoutCode));controller.abort();},budget);})]);}
        finally{clearTimeout(timer);}
      };
      try{
        const url=new URL('/markets/'+query.regionId+'/orders',ORIGIN);url.search=new URLSearchParams({order_type:query.orderType,type_id:String(query.typeId),page:String(page)}).toString();
        const headers={Accept:'application/json','User-Agent':'eve-journal-industrial-orders/1 (+https://github.com/matheusfiorin/eve-journal)',
          'X-Compatibility-Date':query.compatibilityDate,'X-Tenant':query.tenant,'Accept-Language':query.language,...(cached?.etag?{'If-None-Match':cached.etag}:{})};
        report.requests++;lastRequest=performance.now();
        try{response=await bound(()=>fetchImpl(url.href,{method:'GET',redirect:'manual',credentials:'omit',referrerPolicy:'no-referrer',signal:controller.signal,headers}),limits.headerMs);}
        catch(error){if(error instanceof OrderCollectionError)throw error;fail('network_error');}
        if(response.url&&response.url!==url.href)fail('unsafe_redirect');
        const received=clock(),freshHeaders=headersOf(response);await rate(freshHeaders,response.status,received);
        if(response.status!==200&&response.status!==304){
          if(response.status>=300&&response.status<400)fail('unsafe_redirect');
          if(response.status===429||response.status===420)fail('rate_limited');
          if(response.status>=500)fail(freshHeaders['retry-after']!==undefined?'server_hold':'server_error');
          fail('http_error');
        }
        if(response.status===304&&(!cached||!cached.etag))fail('orphan_304');
        const merged=response.status===304?{...cached.headers,...freshHeaders,age:freshHeaders.age??'0'}:freshHeaders;
        const times=cacheTimes(merged,requestStart,received);attemptExpiry=Math.max(attemptExpiry,Date.parse(times.expiresAt));
        const pageCount=integerHeader(freshHeaders['x-pages']);if(pageCount===null||pageCount<1||pageCount>limits.pages)fail('invalid_page_count');
        if(freshHeaders['x-compatibility-date']!=='2020-01-01')fail('unreviewed_response_version');
        if(response.status===304){
          const mismatch=freshHeaders.etag!==undefined&&freshHeaders.etag!==cached.etag?'validator_mismatch':
            freshHeaders['last-modified']!==undefined&&timeHeader(freshHeaders['last-modified'])!==Date.parse(cached.lastModifiedAt)?'generation_changed_on_304':null;
          if(mismatch){
            // Preserve unconditional recovery if the fresh pass or its publication fails.
            await reload();
            if(mismatch==='validator_mismatch')fail(mismatch);
            report.issues.push({code:mismatch});return null;
          }
        }
        if(merged.etag!==undefined&&!etag(merged.etag))fail('invalid_etag');
        // A slow host must not make a server-confirmed generation look newer than its own retrieval.
        const server=timeHeader(freshHeaders.date),modified=Date.parse(times.lastModifiedAt);
        const floor=modified>received&&modified<=server&&server-received<=120000?server:received;
        let body,orders,bodyRetrievedAt;
        if(response.status===304){body=cached.body;orders=cached.orders;bodyRetrievedAt=cached.bodyRetrievedAt;report.revalidated++;}
        else{
          if(!/^application\/json(?:\s*;|$)/i.test(freshHeaders['content-type']??''))fail('invalid_content_type');
          reader=response.body?.getReader();const chunks=[];let size=0;
          if(reader)for(;;){
            let part;try{part=await bound(()=>reader.read(),limits.idleMs);}catch(error){if(error instanceof OrderCollectionError)throw error;fail('network_error');}
            if(part.done){complete=true;break;}size+=part.value.byteLength;report.bytes+=part.value.byteLength;
            if(size>limits.pageBytes||report.bytes>limits.totalBytes)fail('size_limit');chunks.push(Buffer.from(part.value));
          }
          body=Buffer.concat(chunks);orders=await nativeRows(body);bodyRetrievedAt=iso(Math.max(clock(),floor));report.downloaded++;
        }
        const entry={query:{...query,page},pageCount,bodyRetrievedAt,validationStartedAt:iso(requestStart),validatedAt:iso(Math.max(clock(),floor)),...times,
          etag:merged.etag??null,bodySha256:sha(body),responseCompatibilityDate:freshHeaders['x-compatibility-date'],headers:merged,bytes:body.length,orders,body};
        const checked=normalizeIndustrialOrderBook({version:1,query,pages:[packetPage(entry)]});
        if(checked.issues.some(issue=>issue.code!=='missing_pages'))fail(checked.issues.find(issue=>issue.code!=='missing_pages').code);
        return entry;
      }catch(error){
        // A rejected conditional response must not trap this selection behind the same validator.
        if(response?.status===304&&cached?.etag)await reload();
        const retry=error instanceof OrderCollectionError&&['network_error','request_timeout','server_error'].includes(error.code);
        if(!retry||attempt+1===limits.attempts)throw error;await pause(250*2**attempt);
      }finally{
        if(reader){if(!complete)reader.cancel().catch(()=>{});try{reader.releaseLock();}catch{}}
        else response?.body?.cancel().catch(()=>{});controller.abort();
      }
    }
  }
  async function collectPages(cached){
    const entries=[];let expected=1,totalRows=0,totalBytes=0;pageExpiry=Infinity;
    for(let page=1;page<=expected;page++){
      const entry=await request(page,cached?.get(page));
      if(entry===null)return null; // A changed Last-Modified on 304 requires new bodies from page one.
      if(page===1)expected=entry.pageCount;
      pageExpiry=Math.min(pageExpiry,Date.parse(entry.expiresAt));
      const split=entry.pageCount!==expected?'changing_page_count':
        entries.length&&entry.lastModifiedAt!==entries[0].lastModifiedAt?'mixed_page_generation':null;
      if(split){
        // A 304 without Last-Modified can carry an old generation into an otherwise new book.
        if(cached&&report.revalidated)return null;
        fail(split);
      }
      entries.push(entry);totalRows+=entry.orders.length;totalBytes+=entry.bytes;
      if(totalRows>limits.orders||totalBytes>limits.totalBytes)fail('size_limit');
    }
    return entries;
  }
  try{
    const created=await lock.stat({bigint:true});
    // Pin the inode through cleanup even if the writer closes its handle before failing.
    let guard;
    try{
      guard=await open(lockPath,'r');
      const held=await guard.stat({bigint:true});
      if(held.dev!==created.dev||held.ino!==created.ino)fail('cache_lock_changed');
      await writeLockImpl(lock,owner);await lock.close();lock=null;owned=true;
    }catch(error){
      const current=await lstat(lockPath,{bigint:true}).catch(()=>null);
      if(current?.dev===created.dev&&current.ino===created.ino)await unlink(lockPath).catch(()=>{});
      throw error;
    }finally{await guard?.close();}
    report.startedAt=iso(clock());
    try{prior=await cachedBook(pointer,root,query,limits);}catch(error){
      if(error.code!=='ENOENT'&&!(error instanceof OrderCollectionError)&&!(error instanceof SyntaxError)&&error.name!=='IndustrialMarketError')throw error;
      if(error.code!=='ENOENT')report.issues.push({code:'cache_rejected'});
    }
    if(prior&&clock()<Date.parse(prior.book.source.validatedAt)){
      for(const entry of prior.entries)if(Date.parse(entry.validatedAt)>lastClock){
        const server=timeHeader(entry.headers.date);
        if(Date.parse(entry.validationStartedAt)>lastClock||server!==Date.parse(entry.validatedAt)
          ||server-lastClock>120000||Date.parse(entry.lastModifiedAt)<=Date.parse(entry.validationStartedAt))fail('future_cache');
      }
    }
    if(prior&&clock()<Date.parse(prior.book.source.validUntil)){
      report.reused=prior.entries.length;return result('cached',prior.packet);
    }
    try{state=await holdState(statePath);}catch(error){
      if(error.code!=='invalid_hold_state')throw error;
      state={version:1,notBefore:null,queries:{},reload:{[key]:true}};
      await defer(clock()+900000,true);throw error;
    }
    if(cooldown()>clock()){report.notBefore=iso(cooldown());fail('rate_hold');}
    const cached=prior&&!state.reload[key]?new Map(prior.entries.map(entry=>[entry.query.page,entry])):null;
    // Only the partial book resets. Both passes share the deadline, traffic budgets and rate holds.
    const entries=await collectPages(cached)??await collectPages(null);
    const ready=observed(query,entries);
    if(Date.parse(ready.book.source.validUntil)-clock()<=limits.minFreshnessMs)fail('near_expiry');
    for(const entry of entries){
      const path=join(root,'blobs',entry.bodySha256+'.body');let valid=false;
      try{valid=sha(await boundedFile(path,limits.pageBytes))===entry.bodySha256;}catch(error){if(error.code!=='ENOENT'&&!(error instanceof OrderCollectionError))throw error;}
      if(!valid)await atomic(path,entry.body,writeFileImpl);
      if(sha(await boundedFile(path,limits.pageBytes))!==entry.bodySha256)fail('cache_digest_mismatch');
    }
    const document={version:1,contractSha256:PROFILE,query,pages:entries.map(({body,orders,...entry})=>entry)};
    // Complete and read-back-verified bodies precede the sole pointer replacement; partial pages stay unreachable.
    const metadata=Buffer.from(JSON.stringify(document)+'\n');if(metadata.length>512*1024)fail('metadata_size_limit');
    await atomic(pointer,metadata,writeFileImpl,async()=>{
      await assertOwner();
      if(remaining()<=0)fail('collection_timeout');
      if(pageExpiry-clock()<=limits.minFreshnessMs)fail('near_expiry');
    });
    // A failed rename must leave the previous book flagged for unconditional recovery.
    if(state.reload[key]){
      delete state.reload[key];
      try{await persist();}catch{report.issues.push({code:'hold_write_failed'});}
    }
    return result('collected',ready.packet);
  }catch(error){
    if(!Number.isFinite(lastClock))throw error;
    const code=error instanceof OrderCollectionError||error.name==='IndustrialMarketError'?error.code:'cache_io_error';report.issues.push({code});
    if(state&&attemptExpiry>lastClock)try{await defer(attemptExpiry);}catch{report.issues.push({code:'hold_write_failed'});}
    return result(prior?'retained':'incomplete',prior?.packet??null);
  }finally{
    await lock?.close();
    if(owned&&await readFile(lockPath,'utf8').catch(error=>{if(error.code==='ENOENT')return null;throw error;})===owner)await unlink(lockPath);
  }
}
