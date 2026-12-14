// Pure, private planning estimate. No installation, market lookup, taxes or financial result is implied.
import {buildIndustrialCatalog} from './industrial-catalog.js';
export const LOT_PLAN_VERSION=1;
export const LOT_FORMULA_VERSION='job-quantities-v2';
const SCALE=1000000n,MAX=BigInt(Number.MAX_SAFE_INTEGER),LIMIT=1000;
const HALF_HUNDREDTH=SCALE/200n;
const plain=value=>value!==null&&typeof value==='object'&&!Array.isArray(value);
const token=value=>typeof value==='string'&&/^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/.test(value);
const compare=(a,b)=>a<b?-1:a>b?1:0;
export class LotPlanError extends Error{
  constructor(code,path){super(`Industrial lot: ${code} at ${path}.`);this.name='LotPlanError';this.code=code;this.path=path;}
}
const fail=(code,path)=>{throw new LotPlanError(code,path);};
function object(value,keys,path){
  if(!plain(value)||Object.keys(value).some(key=>!keys.includes(key)))fail('invalid_plan',path);
}
function integer(value,min,max,path){
  if(value!==null&&value!==undefined&&(!Number.isSafeInteger(value)||value<min||value>max))fail('invalid_plan',path);
  return value??null;
}
function array(value,path,min=0){if(!Array.isArray(value)||value.length<min||value.length>LIMIT)fail('invalid_plan',path);}
function unique(rows,path,read){
  const map=new Map();
  for(const row of rows){const value=read(row);if(map.has(value.id))fail('duplicate_id',path);map.set(value.id,value);}
  return map;
}
function safe(value,path){if(value<0n||value>MAX)fail('unsafe_arithmetic',path);return Number(value);}
const sum=(values,path)=>safe(values.reduce((total,value)=>total+BigInt(value),0n),path);
function parse(plan){
  object(plan,['version','blueprintTypeId','productTypeId','blueprints','jobs','profile','skills','slotCount'],'plan');
  if(plan.version!==LOT_PLAN_VERSION)fail('unsupported_version','plan.version');
  for(const key of ['blueprintTypeId','productTypeId'])if(integer(plan[key],1,Number.MAX_SAFE_INTEGER,key)===null)fail('invalid_plan',key);
  array(plan.blueprints,'blueprints');array(plan.jobs,'jobs',1);
  const blueprints=unique(plan.blueprints,'blueprints',row=>{
    object(row,['id','kind','mePercent','tePercent','runsRemaining'],'blueprints');
    if(!token(row.id)||row.kind!=null&&!['bpo','bpc'].includes(row.kind))fail('invalid_plan','blueprints');
    const mePercent=integer(row.mePercent,0,10,'blueprints.mePercent'),tePercent=integer(row.tePercent,0,20,'blueprints.tePercent');
    if(tePercent!==null&&tePercent%2!==0)fail('invalid_plan','blueprints.tePercent');
    const runsRemaining=integer(row.runsRemaining,0,Number.MAX_SAFE_INTEGER,'blueprints.runsRemaining');
    if(row.kind==='bpo'&&runsRemaining!==null)fail('invalid_plan','blueprints.runsRemaining');
    return {id:row.id,kind:row.kind??null,mePercent,tePercent,runsRemaining};
  });
  const jobs=[...unique(plan.jobs,'jobs',row=>{
    object(row,['id','blueprintId','runs'],'jobs');
    if(!token(row.id)||!token(row.blueprintId))fail('invalid_plan','jobs');
    return {id:row.id,blueprintId:row.blueprintId,runs:integer(row.runs,1,Number.MAX_SAFE_INTEGER,'jobs.runs')};
  }).values()];
  let profile=null;
  if(plan.profile!=null){
    object(plan.profile,['id','materialMultiplierBps','timeMultiplierBps'],'profile');
    if(!token(plan.profile.id))fail('invalid_plan','profile.id');
    profile={id:plan.profile.id,materialMultiplierBps:integer(plan.profile.materialMultiplierBps,1,10000,'profile.materialMultiplierBps'),
      timeMultiplierBps:integer(plan.profile.timeMultiplierBps,1,10000,'profile.timeMultiplierBps')};
  }
  let skills=new Map();
  if(plan.skills!=null){array(plan.skills,'skills');skills=unique(plan.skills,'skills',row=>{
    object(row,['typeId','activeLevel'],'skills');
    const id=integer(row.typeId,1,Number.MAX_SAFE_INTEGER,'skills.typeId');if(id===null)fail('invalid_plan','skills.typeId');
    return {id,activeLevel:integer(row.activeLevel,0,5,'skills.activeLevel')};
  });}
  return {blueprintTypeId:plan.blueprintTypeId,productTypeId:plan.productTypeId,blueprints,jobs,profile,skills,
    slotCount:integer(plan.slotCount,0,128,'slotCount')};
}

// Jobs are a caller-ordered queue for one recipe/pilot/profile. This policy is deterministic, not an optimiser.
export function planIndustrialLot(snapshot,plan){
  const input=parse(plan),catalog=buildIndustrialCatalog(snapshot),issues=[];
  const issue=(code,path)=>issues.push({code,path});
  const recipe=catalog.entries.find(row=>row.blueprintTypeId===input.blueprintTypeId&&row.productTypeId===input.productTypeId);
  const result={version:LOT_PLAN_VERSION,formulaVersion:LOT_FORMULA_VERSION,kind:'manufacturing-lot-estimate',source:catalog.source,
    selection:{blueprintTypeId:input.blueprintTypeId,productTypeId:input.productTypeId},status:'incomplete',profile:input.profile,
    recipeIssues:recipe?[...recipe.issues]:catalog.issues.filter(row=>row.blueprintTypeId===input.blueprintTypeId).map(row=>row.code),
    slotCount:input.slotCount,skills:[],blueprints:[],jobs:[],totals:{runs:null,units:null,materials:null,slotSeconds:null,elapsedSeconds:null},issues};
  if(!recipe||recipe.status!=='recipe-ready'){
    issue(!recipe?'recipe_not_found':recipe.status==='unsupported'?'recipe_unsupported':'recipe_incomplete','selection');
    if(recipe?.status==='unsupported')result.status='unsupported';return result;
  }
  if(recipe.materials.length*input.jobs.length>100000)fail('work_limit','jobs.materials');
  if(input.profile?.materialMultiplierBps==null)issue('unknown_material_profile','profile.materialMultiplierBps');
  if(input.profile?.timeMultiplierBps==null)issue('unknown_time_profile','profile.timeMultiplierBps');
  if(input.slotCount===null)issue('unknown_slot_count','slotCount');else if(input.slotCount===0)issue('no_free_slots','slotCount');
  for(const required of recipe.skills){
    const activeLevel=input.skills.get(required.typeId)?.activeLevel??null;
    result.skills.push({typeId:required.typeId,requiredLevel:required.level,activeLevel});
    if(activeLevel===null)issue('unknown_skill_level',`skills.${required.typeId}`);
    else if(activeLevel<required.level)issue('insufficient_skill_level',`skills.${required.typeId}`);
  }
  const usage=new Map();
  for(const job of input.jobs){if(!usage.has(job.blueprintId))usage.set(job.blueprintId,[]);usage.get(job.blueprintId).push(job.runs);}
  for(const [id,runs] of [...usage].sort(([a],[b])=>compare(a,b))){
    const bp=input.blueprints.get(id),path=`blueprints.${id}`;
    if(!bp){issue('missing_blueprint_instance',path);continue;}
    // Each job needs at least one run. The lower bound can prove a shortage even when exact usage is unknown.
    const minimumRuns=runs.reduce((total,count)=>total+BigInt(count??1),0n);
    const usedRuns=runs.includes(null)?null:safe(minimumRuns,path+'.usedRuns');let remainingRuns=null;
    if(bp.kind===null)issue('unknown_blueprint_kind',path+'.kind');
    if(bp.mePercent===null)issue('unknown_me',path+'.mePercent');
    if(bp.tePercent===null)issue('unknown_te',path+'.tePercent');
    if(bp.kind==='bpc'){
      if(bp.runsRemaining===null)issue('unknown_blueprint_runs',path+'.runsRemaining');
      else if(minimumRuns>BigInt(bp.runsRemaining))issue('insufficient_blueprint_runs',path+'.runsRemaining');
      else if(usedRuns!==null)remainingRuns=bp.runsRemaining-usedRuns;
    }
    result.blueprints.push({...bp,usedRuns,remainingRuns});
  }
  const ticks=[];
  for(const job of input.jobs){
    const bp=input.blueprints.get(job.blueprintId),path=`jobs.${job.id}`;let materials=null,time=null;
    if(job.runs===null)issue('unknown_runs',path+'.runs');
    const units=job.runs===null?null:safe(BigInt(job.runs)*BigInt(recipe.unitsPerRun),path+'.units');
    if(job.runs!==null&&bp?.mePercent!=null&&input.profile?.materialMultiplierBps!=null){
      materials=recipe.materials.map(material=>{
        const runs=BigInt(job.runs),numerator=BigInt(material.quantity)*runs*BigInt(100-bp.mePercent)*BigInt(input.profile.materialMultiplierBps);
        // After rounding to hundredths, an exact .005 above a whole unit stays at that unit.
        const rounded=numerator/SCALE+(numerator%SCALE>HALF_HUNDREDTH?1n:0n);
        return {typeId:material.typeId,quantity:safe(rounded<runs?runs:rounded,path+'.materials')};
      });
    }
    if(job.runs!==null&&bp?.tePercent!=null&&input.profile?.timeMultiplierBps!=null){
      time=BigInt(recipe.baseSeconds)*BigInt(job.runs)*BigInt(100-bp.tePercent)*BigInt(input.profile.timeMultiplierBps);
      safe(time,path+'.durationMicroseconds');
    }
    ticks.push(time);
    result.jobs.push({...job,units,materials,durationSeconds:time===null?null:Number(time)/1000000,slotIndex:null,startSeconds:null,endSeconds:null});
  }
  if(result.jobs.every(job=>job.runs!==null))result.totals.runs=sum(result.jobs.map(job=>job.runs),'totals.runs');
  if(result.jobs.every(job=>job.units!==null))result.totals.units=sum(result.jobs.map(job=>job.units),'totals.units');
  if(result.jobs.every(job=>job.materials!==null)){
    const total=new Map();for(const job of result.jobs)for(const material of job.materials)total.set(material.typeId,(total.get(material.typeId)??0n)+BigInt(material.quantity));
    result.totals.materials=[...total].sort(([a],[b])=>a-b).map(([typeId,quantity])=>({typeId,quantity:safe(quantity,'totals.materials')}));
  }
  if(ticks.every(time=>time!==null))result.totals.slotSeconds=safe(ticks.reduce((a,b)=>a+b,0n),'totals.slotMicroseconds')/1000000;
  // A partial duration or unmet declaration cannot produce a seemingly complete elapsed-time schedule.
  if(issues.length===0){
    const slots=Array.from({length:input.slotCount},()=>0n),blueprintFree=new Map();let elapsed=0n;
    for(let i=0;i<result.jobs.length;i++){
      const job=result.jobs[i],free=blueprintFree.get(job.blueprintId)??0n;
      const starts=slots.map(at=>at>free?at:free);let slotIndex=0;
      for(let at=1;at<starts.length;at++)if(starts[at]<starts[slotIndex])slotIndex=at;
      const start=starts[slotIndex],end=start+ticks[i];safe(end,'schedule.endMicroseconds');
      slots[slotIndex]=end;blueprintFree.set(job.blueprintId,end);if(end>elapsed)elapsed=end;
      Object.assign(job,{slotIndex,startSeconds:Number(start)/1000000,endSeconds:Number(end)/1000000});
    }
    result.totals.elapsedSeconds=Number(elapsed)/1000000;result.status='estimated';
  }
  issues.sort((a,b)=>compare(a.path,b.path)||compare(a.code,b.code));return result;
}
