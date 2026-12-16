import {fileURLToPath} from 'node:url';
import {resolve} from 'node:path';
import {collectIndustrialOrders,OrderCollectionError} from './lib/industrial-orders.mjs';

export async function runOrderCollection(args=process.argv.slice(2)){
  if(args.length===1&&args[0]==='--help'){
    console.log('Usage: node scripts/collect-industrial-orders.mjs --cache <private-directory> --region <id> --type <id> --side <all|buy|sell>');return 0;
  }
  const values={};
  for(let index=0;index<args.length;index+=2){
    const key=args[index];if(!['--cache','--region','--type','--side'].includes(key)||values[key]!==undefined||typeof args[index+1]!=='string'||args[index+1].startsWith('--'))throw new OrderCollectionError('invalid_arguments');
    values[key]=args[index+1];
  }
  if(Object.keys(values).length!==4||!/^\d+$/.test(values['--region'])||!/^\d+$/.test(values['--type']))throw new OrderCollectionError('invalid_arguments');
  const result=await collectIndustrialOrders({cacheDir:values['--cache'],selection:{regionId:Number(values['--region']),typeId:Number(values['--type']),orderType:values['--side']}});
  // Selections can reveal a pilot's plans. Print operational counts/codes, never query IDs, paths, bodies or prices.
  const {requests,downloaded,revalidated,reused,notBefore,issues}=result.report;
  console.log(JSON.stringify({status:result.status,requests,downloaded,revalidated,reused,notBefore,issues:issues.map(issue=>issue.code)}));
  return ['collected','cached'].includes(result.status)?0:result.status==='retained'?2:1;
}
if(process.argv[1]&&fileURLToPath(import.meta.url)===resolve(process.argv[1])){
  try{process.exitCode=await runOrderCollection();}catch(error){console.error(JSON.stringify({status:'incomplete',code:error instanceof OrderCollectionError?error.code:'collection_failed'}));process.exitCode=1;}
}
