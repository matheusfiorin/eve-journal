// Public SDE reads and content-addressed cache. Nothing here publishes a generation or changes app settings.
import {mkdir,readFile,writeFile,open,rename,unlink} from 'node:fs/promises';
import {createReadStream} from 'node:fs';
import {createHash,randomUUID} from 'node:crypto';
import {join} from 'node:path';
import {SOURCE_TABLES,sourceValidator,projectSource,validRelease,fail,SourceError} from './industrial-source.mjs';
const ORIGIN='https://sde.evetech.net',HASH=/^[a-f0-9]{64}$/;
export const sha256=bytes=>createHash('sha256').update(bytes).digest('hex');
export const DEFAULT_LIMITS={tableBytes:256*1024*1024,totalBytes:768*1024*1024,lineBytes:8*1024*1024,rows:1000000,
  timeoutMs:30000,idleTimeoutMs:30000,downloadTimeoutMs:600000};
export async function atomicJSON(path,value){
  const temp=path+'.'+randomUUID()+'.pending';
  try{
    await writeFile(temp,JSON.stringify(value)+'\n',{flag:'wx'});
    // A Windows reader can briefly hold the destination open. Keep the old file until replacement succeeds.
    for(let attempt=0;;attempt++)try{await rename(temp,path);break;}catch(error){
      if(!['EPERM','EACCES','EBUSY'].includes(error.code)||attempt===5)throw error;
      await new Promise(resolve=>setTimeout(resolve,10*2**attempt));
    }
  }
  finally{await unlink(temp).catch(error=>{if(error.code!=='ENOENT')throw error;});}
}
async function digestFile(path,max){
  const hash=createHash('sha256');let bytes=0;
  for await(const chunk of createReadStream(path)){bytes+=chunk.length;if(bytes>max)fail('size_limit','Cached resource is oversized.');hash.update(chunk);}
  return {sha256:hash.digest('hex'),bytes};
}
function identity(value,initial,{manifest=false,release=null,version=null,suffix=null}={}){
  let url;try{url=new URL(value);}catch{fail('unsafe_redirect','Invalid source resource URL.');}
  if(url.origin!==ORIGIN||url.username||url.password||url.hash||url.protocol!=='https:')fail('unsafe_redirect','Source redirect left the public SDE origin.');
  if(manifest){
    const match=/^\/tranquility\/(latest|\d{8}T\d{6}Z)\/$/.exec(url.pathname);
    if(url.search||!match||(match[1]!=='latest'&&!validRelease(match[1]))||(release&&match[1]!==release))fail('unsafe_redirect','Unpinned manifest redirect.');
  }else if(url.href!==initial&&url.href!==`${ORIGIN}/blobs/${version}.${suffix}`)fail('unsafe_redirect','Resource identity changed.');
  return url.href;
}
function publicHeaders(response){
  const result={};for(const name of ['etag','cache-control','content-type','last-modified','content-encoding','retry-after']){
    const value=response.headers.get(name);if(value!==null)result[name]=value;
  }return result;
}
async function request(initial,{fetchImpl,timeoutMs,idleTimeoutMs,downloadTimeoutMs,...options},etag=null){
  let url=initial;const redirects=[],started=performance.now();
  const remaining=()=>downloadTimeoutMs-(performance.now()-started);
  const bounded=async(operation,ms,controller,label)=>{
    const budget=Math.min(ms,remaining());if(budget<=0)fail('timeout','Public SDE resource exceeded its total time budget.');
    let timer;try{return await Promise.race([Promise.resolve().then(operation),new Promise((resolve,reject)=>{
      timer=setTimeout(()=>{const error=new SourceError('timeout',`Public SDE ${label} timed out.`);reject(error);controller.abort(error);},budget);
    })]);}finally{clearTimeout(timer);}
  };
  for(let hop=0;hop<6;hop++){
    url=identity(url,initial,options);let response;const controller=new AbortController();
    try{response=await bounded(()=>fetchImpl(url,{method:'GET',redirect:'manual',credentials:'omit',signal:controller.signal,
      headers:{Accept:'application/json, application/x-ndjson','User-Agent':'eve-journal industrial source adapter (+https://github.com/matheusfiorin/eve-journal)',...(etag?{'If-None-Match':etag}:{})}}),timeoutMs,controller,'response headers');}
    catch(error){if(error instanceof SourceError)throw error;controller.abort();fail('network_error','Public SDE request failed.');}
    const cancel=()=>{controller.abort();response.body?.cancel().catch(()=>{});};
    if([301,302,303,307,308].includes(response.status)){
      const location=response.headers.get('location');cancel();
      if(!location)fail('unsafe_redirect','Missing redirect location.');
      let next;try{next=new URL(location,url).href;}catch{fail('unsafe_redirect','Invalid redirect location.');}
      identity(next,initial,options);redirects.push({url,to:next,status:response.status});url=next;continue;
    }
    if(![200,304].includes(response.status)){
      const retry=response.headers.get('retry-after');cancel();
      fail('http_error',`Public SDE HTTP ${response.status}; Retry-After: ${retry??'absent'}.`);
    }
    const body=async function*(){
      if(!response.body)return;const reader=response.body.getReader();let done=false;
      try{for(;;){
        const part=await bounded(()=>reader.read(),idleTimeoutMs,controller,'body read');
        if(part.done){done=true;break;}yield part.value;
      }}catch(error){if(error instanceof SourceError)throw error;fail('network_error','Public SDE body stream failed.');}
      finally{if(!done){controller.abort();reader.cancel().catch(()=>{});}try{reader.releaseLock();}catch{}}
    };
    return {response,url,redirects,body,cancel};
  }
  fail('redirect_limit','Too many SDE redirects.');
}
async function smallJSON(source,maxBytes){
  const chunks=[];let size=0;
  try{for await(const part of source){size+=part.length;if(size>maxBytes)fail('size_limit','Source JSON is oversized.');chunks.push(Buffer.from(part));}}
  catch(error){if(error instanceof SourceError)throw error;fail('network_error','Source stream failed.');}
  const bytes=Buffer.concat(chunks);let value;try{value=JSON.parse(new TextDecoder('utf-8',{fatal:true}).decode(bytes));}catch{fail('invalid_json','Malformed source JSON.');}
  return {bytes,value};
}
export async function readSourceRows(path,{table,validate,limits}){
  const decoder=new TextDecoder('utf-8',{fatal:true}),rows=[],seen=new Set();let pending='',bytes=0,line=0;
  const consume=text=>{
    if(text.endsWith('\r'))text=text.slice(0,-1);if(line++===0)text=text.replace(/^\uFEFF/,'');
    if(!text.trim())fail('invalid_jsonl','Empty source record.');
    if(Buffer.byteLength(text)>limits.lineBytes)fail('size_limit','Source record is oversized.');
    let row;try{row=JSON.parse(text);}catch{fail('invalid_jsonl','Malformed source record.');}
    validate(row);const id=row[SOURCE_TABLES[table]];
    if(seen.has(id))fail('duplicate_or_invalid_id',`Duplicate native key in ${table}.`);seen.add(id);
    if(rows.length>=limits.rows)fail('size_limit','Too many source records.');
    try{rows.push(projectSource(table,row));}catch(error){
      if(error instanceof SourceError)throw error;
      fail('invalid_projection',`Could not project a validated ${table} record.`);
    }
  };
  try{
    for await(const part of createReadStream(path)){
      bytes+=part.length;if(bytes>limits.tableBytes)fail('size_limit','Source table is oversized.');
      pending+=decoder.decode(part,{stream:true});let index;
      while((index=pending.indexOf('\n'))!==-1){consume(pending.slice(0,index));pending=pending.slice(index+1);}
      if(Buffer.byteLength(pending)>limits.lineBytes)fail('size_limit','Source record is oversized.');
    }
    pending+=decoder.decode();if(pending.length)consume(pending);
  }catch(error){if(error instanceof SourceError)throw error;if(error.code==='ERR_ENCODING_INVALID_ENCODED_DATA')fail('invalid_jsonl','Malformed source UTF-8.');fail('cache_read_error','Could not read a cached source table.');}
  return rows;
}

export async function collectIndustrialSource({cacheDir,fetchImpl=globalThis.fetch,release=null,revalidate=false,now=()=>new Date(),limits:requested={}}){
  if(typeof cacheDir!=='string'||!cacheDir.trim()||typeof fetchImpl!=='function'||(release!==null&&!validRelease(release)))fail('invalid_options','Explicit cache directory and a valid optional release are required.');
  const limits={...DEFAULT_LIMITS,...requested};
  for(const value of Object.values(limits))if(!Number.isSafeInteger(value)||value<=0)fail('invalid_options','Source limits must be positive safe integers.');
  for(const [key,value] of Object.entries(limits))if(key.endsWith('Ms')&&value>2147483647)fail('invalid_options','Timeout budgets exceed the supported timer range.');
  await mkdir(join(cacheDir,'blobs'),{recursive:true});await mkdir(join(cacheDir,'entries'),{recursive:true});
  const timing={timeoutMs:limits.timeoutMs,idleTimeoutMs:limits.idleTimeoutMs,downloadTimeoutMs:limits.downloadTimeoutMs};
  const initial=`${ORIGIN}/tranquility/${release??'latest'}/`,manifestRequest=await request(initial,{fetchImpl,...timing,manifest:true,release});
  if(manifestRequest.response.status!==200){manifestRequest.cancel();fail('orphan_304','A fresh manifest body is required.');}
  const manifestData=await smallJSON(manifestRequest.body(),Math.min(limits.totalBytes,2*1024*1024)),manifest=manifestData.value;
  const urlRelease=/\/tranquility\/(\d{8}T\d{6}Z)\/$/.exec(new URL(manifestRequest.url).pathname)?.[1];
  if(!manifest||!validRelease(manifest.release)||(release&&manifest.release!==release)||(urlRelease&&urlRelease!==manifest.release))fail('mixed_release','Manifest body and selected URL disagree.');
  release=manifest.release;let totalBytes=manifestData.bytes.length;
  // Do not download every table if the host clock would invalidate the entire generation.
  const local=now(),date=manifestRequest.response.headers.get('date'),server=Date.parse(date);
  const stamp=when=>when.toISOString().replace(/[-:]/g,'').slice(0,15)+'Z';
  let offset=0;
  if(stamp(local)<release){
    if(!Number.isFinite(server)||new Date(server).toUTCString()!==date||stamp(new Date(server))<release||server-local>120000)
      fail('invalid_source','Manifest retrieval precedes the release. Check the local clock and the server Date.');
    offset=server-local;
  }
  const observedAt=()=>new Date(now().getTime()+offset).toISOString();
  const tables={},schemas={},resources=[],compile=sourceValidator(),startedAt=new Date(local.getTime()+offset).toISOString();
  for(const name of Object.keys(SOURCE_TABLES)){
    const version=manifest.tables?.[name]?.version;if(!HASH.test(version??''))fail('invalid_manifest',`Missing ${name} version.`);
    for(const suffix of ['schema.json','jsonl']){
      const schema=suffix==='schema.json',max=schema?Math.min(limits.tableBytes,2*1024*1024):limits.tableBytes;
      const url=`${ORIGIN}/tranquility/${release}/${name}.${suffix}`,entryPath=join(cacheDir,'entries',`${name}-${version}-${suffix}.json`);
      let cached=null;
      try{
        const entry=JSON.parse(await readFile(entryPath,'utf8'));
        const prior=typeof entry?.requestedUrl==='string'?new RegExp(`^https://sde\\.evetech\\.net/tranquility/(\\d{8}T\\d{6}Z)/${name}\\.${suffix.replaceAll('.','\\.')}$`).exec(entry.requestedUrl):null;
        if(entry?.table===name&&entry.version===version&&entry.suffix===suffix&&HASH.test(entry.sha256)&&Number.isSafeInteger(entry.bytes)&&entry.bytes>0
          &&prior&&validRelease(prior[1])&&identity(entry.url,entry.requestedUrl,{version,suffix})&&typeof entry.retrievedAt==='string'
          &&Number.isFinite(Date.parse(entry.retrievedAt))&&entry.headers&&Object.values(entry.headers).every(value=>typeof value==='string')){
          const path=join(cacheDir,'blobs',entry.sha256+'.body'),actual=await digestFile(path,max);
          if(actual.sha256===entry.sha256&&actual.bytes===entry.bytes)cached={...entry,path};
        }
      }catch(error){if(error.code!=='ENOENT'&&!(error instanceof SyntaxError)&&!(error instanceof SourceError))fail('cache_read_error','Could not inspect source cache.');}
      const validateBody=async resource=>{
        if(!schema)return readSourceRows(resource.path,{table:name,validate:compile(name,schemas[name]),limits});
        let value;try{value=JSON.parse(new TextDecoder('utf-8',{fatal:true}).decode(await readFile(resource.path)));}
        catch(error){if(error.code&&error.code!=='ERR_ENCODING_INVALID_ENCODED_DATA')throw error;fail('invalid_schema','Malformed source schema.');}
        compile(name,value);return value;
      };
      let parsed,validated=false;
      if(cached)try{parsed=await validateBody(cached);validated=true;}catch(error){
        // Legacy invalid aliases are ignored, never sent as conditional validators or trusted version identities.
        if(!['invalid_schema','invalid_jsonl','invalid_record','duplicate_or_invalid_id'].includes(error.code))throw error;
        cached=null;
      }
      let resource=cached?{...cached,cache:'version-reuse'}:null,storeEntry=null;
      if(!cached||revalidate){
        // Keep acquisition aliases immutable. A rotated validator belongs to these verified bytes only.
        const validatorPath=entryPath+'.validator';
        let validator=cached?.headers.etag;
        if(cached)try{
          const latest=JSON.parse(await readFile(validatorPath,'utf8'));
          if(latest?.sha256===cached.sha256)validator=typeof latest.etag==='string'&&/^(W\/)?"[^"\r\n]*"$/.test(latest.etag)?latest.etag:null;
        }catch(error){if(error instanceof SyntaxError)validator=null;else if(error.code!=='ENOENT')throw error;}
        const received=await request(url,{fetchImpl,...timing,version,suffix},validator);
        const revalidated=headers=>({...cached,cache:'not-modified',validatedAt:observedAt(),
          validationRequestedUrl:url,validationRedirects:received.redirects,
          validatedUrl:received.url,validationStatus:received.response.status,validationHeaders:headers});
        if(received.response.status===304){
          received.cancel();if(!cached)fail('orphan_304','304 has no verified cached body.');
          if(!validator)fail('invalid_304','304 answered a request without a conditional validator.');
          const headers=publicHeaders(received.response);
          if(headers.etag&&headers.etag!==validator)fail('invalid_304','304 changed its body validator.');
          resource=revalidated(headers);
        }else{
          const temp=join(cacheDir,randomUUID()+'.pending'),hash=createHash('sha256');let bytes=0,handle,stage='temporary-open';
          try{
            handle=await open(temp,'wx');
            stage='body-read';
            for await(const chunk of received.body()){
              bytes+=chunk.length;if(bytes>max||totalBytes+bytes>limits.totalBytes)fail('size_limit','Source resource exceeded its decoded-byte budget.');
              hash.update(chunk);stage='temporary-write';await handle.writeFile(chunk);stage='body-read';
            }
            await handle.close();handle=null;const digest=hash.digest('hex');
            if(cached&&cached.sha256!==digest)fail('version_identity_changed','An unchanged table version returned different bytes.');
            const path=join(cacheDir,'blobs',digest+'.body');
            stage='blob-publication';
            // Closed-file rename also works in workspaces that disallow hard links. Never overwrite a known corrupt blob.
            let present=false;
            try{
              const existing=await digestFile(path,max);present=true;
              if(existing.sha256!==digest||existing.bytes!==bytes)fail('cache_corrupt','A content-addressed blob is corrupt.');
            }catch(error){if(error.code!=='ENOENT')throw error;}
            if(!present)try{await rename(temp,path);}catch(error){
              // Another collector may have inserted the same immutable content address in the meantime.
              let existing;try{existing=await digestFile(path,max);}catch{throw error;}
              if(existing.sha256!==digest||existing.bytes!==bytes)fail('cache_corrupt','A content-addressed blob is corrupt.');
            }
            // A full response with the same digest confirms the original acquisition even when the ETag changes.
            const headers=publicHeaders(received.response);
            if(cached){
              resource=revalidated(headers);
              if(headers.etag!==validator)await atomicJSON(validatorPath,{sha256:digest,etag:headers.etag??null});
            }
            else{
              resource={table:name,version,suffix,sha256:digest,bytes,path,url:received.url,requestedUrl:url,headers,
                redirects:received.redirects,retrievedAt:observedAt(),cache:'download'};
              const {path:localPath,cache,...stored}=resource;storeEntry=stored;
            }
          }catch(error){
            if(error instanceof SourceError)throw error;
            const code=error?.code??error?.cause?.code,safeCode=typeof code==='string'&&/^[A-Z0-9_]{1,40}$/.test(code)?` (${code})`:'';
            fail('download_write_error',`Source download or local cache write failed during ${stage}${safeCode}.`);
          }
          finally{await handle?.close();await unlink(temp).catch(error=>{if(error.code!=='ENOENT')throw error;});}
        }
      }
      totalBytes+=resource.bytes;if(totalBytes>limits.totalBytes)fail('size_limit','Source generation exceeded its byte budget.');
      if(!validated)parsed=await validateBody(resource);
      if(schema)schemas[name]=parsed;else tables[name]={release,version,rows:parsed};
      if(storeEntry)await atomicJSON(entryPath,storeEntry);
      const {path:localPath,...publicResource}=resource;resources.push({...publicResource,confirmedForRelease:release});
    }
  }
  return {release,retrievedAt:startedAt,tables,schemas,provenance:{version:1,provider:'ccp-sde',tenant:'tranquility',release,startedAt,
    manifest:{requestedUrl:initial,url:manifestRequest.url,sha256:sha256(manifestData.bytes),retrievedAt:startedAt,...(offset?{clockOffsetMs:offset}:{})},resources}};
}
