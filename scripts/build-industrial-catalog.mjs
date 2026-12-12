import {readFile} from 'node:fs/promises';
import {resolve,relative,isAbsolute,sep} from 'node:path';
import {pathToFileURL} from 'node:url';
import {buildIndustrialGeneration} from './lib/industrial-publication.mjs';

export async function main(args=process.argv.slice(2)){
  const options={};let policyPath=new URL('../docs/briefs/industrial-classification-policy.json',import.meta.url);
  for(let index=0;index<args.length;index++){
    const key=args[index];
    if(key==='--revalidate'){if(options.revalidate)throw new Error('Duplicate option.');options.revalidate=true;continue;}
    if(!['--cache','--output','--release','--policy'].includes(key)||!args[index+1]||args[index+1].startsWith('--'))throw new Error('Use --cache DIR --output DIR [--release RELEASE] [--revalidate] [--policy FILE].');
    const field=({'--cache':'cacheDir','--output':'outputDir','--release':'release','--policy':'policyPath'})[key];
    if(Object.hasOwn(options,field))throw new Error('Duplicate option.');options[field]=args[++index];
  }
  if(!options.cacheDir||!options.outputDir)throw new Error('Explicit --cache and --output directories are required.');
  options.cacheDir=resolve(options.cacheDir);options.outputDir=resolve(options.outputDir);
  const contains=(a,b)=>{const path=relative(a,b);return path===''||(path!=='..'&&!path.startsWith('..'+sep)&&!isAbsolute(path));};
  if(contains(options.cacheDir,options.outputDir)||contains(options.outputDir,options.cacheDir))throw new Error('Cache and output directories must be separate.');
  if(options.policyPath){policyPath=resolve(options.policyPath);delete options.policyPath;}
  options.policy=JSON.parse(await readFile(policyPath,'utf8'));
  const result=await buildIndustrialGeneration(options);
  process.stdout.write(JSON.stringify({status:'published',release:result.pointer.release,generation:result.pointer.generation,
    counts:result.catalog.counts,diagnostics:result.diagnostics.length,downloaded:result.resources.filter(r=>r.cache==='download').length,
    reused:result.resources.filter(r=>r.cache!=='download').length,output:options.outputDir})+'\n');
  return result;
}
if(process.argv[1]&&import.meta.url===pathToFileURL(resolve(process.argv[1])).href)main().catch(error=>{
  process.stderr.write(JSON.stringify({status:'failed',code:error.code??'local_error',message:error.message})+'\n');process.exitCode=1;
});
