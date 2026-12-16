// The current pointer is the sole mutable publication. Partial generations remain unreachable.
import {mkdir,open,readFile,writeFile,unlink,realpath,rm,lstat} from 'node:fs/promises';
import {randomUUID} from 'node:crypto';
import {join,resolve,dirname,basename} from 'node:path';
import {collectIndustrialSource,atomicJSON,sha256} from './industrial-cache.mjs';
import {normalizeIndustrialSource,validRelease,fail} from './industrial-source.mjs';
import {buildIndustrialCatalog} from '../../industrial-catalog.js';
const FILES=['snapshot.json','catalog.json','provenance.json'];
const GENERATION=/^\d{8}T\d{6}Z-[a-f0-9-]{36}$/;
export async function readPublishedIndustrialCatalog({outputDir}){
  const pointer=JSON.parse(await readFile(join(outputDir,'current.json'),'utf8'));
  if(pointer.version!==1||!validRelease(pointer.release)||!GENERATION.test(pointer.generation)
      ||!pointer.generation.startsWith(pointer.release+'-'))fail('invalid_publication','Invalid generation pointer.');
  const values={};
  for(const name of FILES){
    const expected=pointer.artifacts?.[name];
    if(!expected||!/^[a-f0-9]{64}$/.test(expected.sha256)||!Number.isSafeInteger(expected.bytes)||expected.bytes<=0)fail('invalid_publication','Missing artifact digest.');
    const bytes=await readFile(join(outputDir,'generations',pointer.generation,name));
    if(bytes.length!==expected.bytes||sha256(bytes)!==expected.sha256)fail('invalid_publication','Published artifact digest mismatch.');
    values[name]=JSON.parse(bytes.toString('utf8'));
  }
  if(values['snapshot.json'].source?.release!==pointer.release||values['catalog.json'].source?.release!==pointer.release
      ||values['provenance.json'].release!==pointer.release)fail('invalid_publication','Published releases disagree.');
  return {pointer,snapshot:values['snapshot.json'],catalog:values['catalog.json'],provenance:values['provenance.json']};
}
export async function buildIndustrialGeneration({outputDir,policy,writeFileImpl=writeFile,writeLockImpl=writeFile,...sourceOptions}){
  if(typeof outputDir!=='string'||!outputDir.trim())fail('invalid_options','An explicit output directory is required.');
  await mkdir(outputDir,{recursive:true});
  const lockPath=join(outputDir,'.publish.lock'),owner=randomUUID();let lock;
  try{lock=await open(lockPath,'wx');}catch(error){if(error.code==='EEXIST')fail('publication_busy','Another publisher owns this output directory.');throw error;}
  try{
    try{await writeLockImpl(lock,owner);}catch(error){
      // A partial owner token cannot prove ownership. Check identity before cleanup. An external replacement between stat and unlink is still possible.
      try{
        const created=await lock.stat({bigint:true}),current=await lstat(lockPath,{bigint:true});
        if(created.dev===current.dev&&created.ino===current.ino)await unlink(lockPath);
      }catch{ /* Preserve the write failure if the path changed or cleanup failed. */ }
      throw error;
    }
    await lock.close();lock=null;
    const collected=await collectIndustrialSource(sourceOptions),normalized=normalizeIndustrialSource({...collected,policy});
    const catalog=buildIndustrialCatalog(normalized.snapshot);
    const provenance={...collected.provenance,policy:{version:policy.version,sha256:sha256(JSON.stringify(policy))},
      sourceTableVersions:normalized.sourceTableVersions,diagnostics:normalized.diagnostics};
    const generation=collected.release+'-'+randomUUID(),directory=join(outputDir,'generations',generation);
    await mkdir(dirname(directory),{recursive:true});await mkdir(directory);
    try{
      const values={'snapshot.json':normalized.snapshot,'catalog.json':catalog,'provenance.json':provenance},artifacts={};
      for(const name of FILES){
        const bytes=Buffer.from(JSON.stringify(values[name])+'\n');await writeFileImpl(join(directory,name),bytes,{flag:'wx'});
        artifacts[name]={sha256:sha256(bytes),bytes:bytes.length};
      }
      const pointer={version:1,generation,release:collected.release,createdAt:collected.retrievedAt,artifacts};
      // Read back all artifacts before replacing the old pointer; readers also verify their digests.
      for(const name of FILES)if(sha256(await readFile(join(directory,name)))!==artifacts[name].sha256)fail('invalid_publication','Generation write verification failed.');
      await atomicJSON(join(outputDir,'current.json'),pointer);
      return {pointer,catalog,diagnostics:normalized.diagnostics,resources:collected.provenance.resources};
    }catch(error){
      // Delete only this run's real generation directory, and only when the pointer proves it is unpublished.
      try{
        let current=null;
        try{current=JSON.parse(await readFile(join(outputDir,'current.json'),'utf8'));}catch(readError){if(readError.code!=='ENOENT')throw readError;}
        if(current?.generation!==generation){
          const root=await realpath(join(outputDir,'generations')),target=await realpath(directory);
          if(dirname(target)!==root||basename(target)!==generation||!GENERATION.test(generation)
            ||resolve(target)!==resolve(root,generation))throw new Error('Unsafe generation cleanup path.');
          await rm(target,{recursive:true});
        }
      }catch{ /* Leave evidence when ownership/publication cannot be proven; keep the original failure. */ }
      throw error;
    }
  }finally{
    await lock?.close();
    if(await readFile(lockPath,'utf8').catch(error=>{if(error.code==='ENOENT')return null;throw error;})===owner)await unlink(lockPath);
  }
}
