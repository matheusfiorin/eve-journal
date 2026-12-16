import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {fileURLToPath} from 'node:url';
import {runInNewContext} from 'node:vm';
import {build} from 'esbuild';
import {planIndustrialLot,LotPlanError} from '../industrial-lot.js';
import {SOURCE_TABLES,normalizeIndustrialSource,projectSource} from '../scripts/lib/industrial-source.mjs';

// Synthetic normalized contract and declared profiles, not observations of real facilities or financial quotes.
function snapshot(){
  const release='20261126T120000Z',wrap=rows=>({release,version:'synthetic-v1',rows});
  return {source:{provider:'ccp-sde',tenant:'tranquility',release,retrievedAt:'2026-11-26T12:05:00Z'},tables:{
    categories:wrap([{id:6,kind:'ship',name:'Ship'},{id:9,kind:'blueprint',name:'Blueprint'},{id:4,kind:'material',name:'Material'},{id:16,kind:'skill',name:'Skill'}]),
    groups:wrap([{id:25,categoryId:6,name:'Frigate',shipClass:'subcapital'},{id:99,categoryId:9},{id:18,categoryId:4},{id:268,categoryId:16}]),
    types:wrap([{id:1,groupId:25,name:'Synthetic hull',published:true,techLevel:1,variant:'standard'},
      {id:101,groupId:99,name:'Synthetic blueprint',published:true},{id:34,groupId:18,name:'Synthetic material',published:true},
      {id:3380,groupId:268,name:'Synthetic required skill',published:true}]),
    blueprints:wrap([{id:101,manufacturing:{products:[{typeId:1,quantity:1}],materials:[{typeId:34,quantity:31}],skills:[],timeSeconds:600}}])}};
}
function plan(){return {version:1,blueprintTypeId:101,productTypeId:1,blueprints:[{id:'original-a',kind:'bpo',mePercent:0,tePercent:0}],
  jobs:[{id:'job-a',blueprintId:'original-a',runs:1}],profile:{id:'synthetic-neutral',materialMultiplierBps:10000,timeMultiplierBps:10000},skills:[],slotCount:1};}
const estimate=(editPlan,editSnapshot)=>{const p=plan(),s=snapshot();editPlan?.(p);editSnapshot?.(s);return planIndustrialLot(s,p);};
const codes=result=>result.issues.map(row=>row.code);
const job=s=>s.tables.blueprints.rows[0].manufacturing;
const freeze=value=>{if(value&&typeof value==='object'){Object.freeze(value);Object.values(value).forEach(freeze);}return value;};

test('one explicit job retains source and assumptions, base requirements and separate slot/elapsed time',()=>{
  const result=estimate();assert.equal(result.status,'estimated');assert.equal(result.source.release,'20261126T120000Z');
  assert.equal(result.formulaVersion,'job-quantities-v2');assert.equal(result.jobs[0].durationSeconds,600);
  assert.deepEqual(result.totals,{runs:1,units:1,materials:[{typeId:34,quantity:31}],slotSeconds:600,elapsedSeconds:600});
  assert.equal(result.jobs[0].slotIndex,0);assert.equal(result.jobs[0].startSeconds,0);assert.equal(result.jobs[0].endSeconds,600);
  for(const key of ['profit','price','economicCost','cashOutlay','capital'])assert.equal(Object.hasOwn(result,key),false);
});

test('materials round for each job: batching ten runs can save one unit compared with ten separate jobs',()=>{
  const batch=estimate(p=>{p.blueprints[0].mePercent=10;p.jobs[0].runs=10;});
  const split=estimate(p=>{p.blueprints[0].mePercent=10;p.jobs=Array.from({length:10},(_,i)=>({id:'job-'+i,blueprintId:'original-a',runs:1}));});
  assert.equal(batch.totals.materials[0].quantity,279);assert.equal(split.totals.materials[0].quantity,280);
  assert.equal(batch.totals.runs,split.totals.runs);assert.equal(batch.totals.slotSeconds,split.totals.slotSeconds);
});

test('minimum material is one per run, not per produced unit',()=>{
  const result=estimate(p=>{p.jobs[0].runs=10;p.blueprints[0].mePercent=10;p.profile.materialMultiplierBps=1;},s=>{
    job(s).materials[0].quantity=1;job(s).products[0].quantity=500;
  });
  assert.equal(result.totals.units,5000);assert.equal(result.totals.materials[0].quantity,10);
});

test('exact integer factors do not invent floating-point excess at whole-number material boundaries',()=>{
  const result=estimate(p=>{p.blueprints[0].mePercent=7;p.jobs[0].runs=100;});
  assert.equal(result.totals.materials[0].quantity,2883);
});

function materialTotal(quantity,runs,mePercent,materialMultiplierBps){
  const result=estimate(p=>{
    p.jobs[0].runs=runs;p.blueprints[0].mePercent=mePercent;p.profile.materialMultiplierBps=materialMultiplierBps;
  },s=>{job(s).materials[0].quantity=quantity;});
  return result.totals.materials[0].quantity;
}

test('client quantities on either side of a half hundredth distinguish rounding from truncation and direct ceiling',()=>{
  // Replay only the material inputs on a synthetic hull. The profile is inferred from the preview totals.
  assert.equal(materialTotal(7,9,7,9900),58); // 58.0041
  assert.equal(materialTotal(7,18,7,9900),117); // 116.0082
  assert.equal(materialTotal(2,25,7,9900),47); // 46.035
  assert.equal(materialTotal(2,25,1,9900),49); // 49.005
});

test('only a remainder strictly above half a hundredth needs the next unit',()=>{
  assert.equal(materialTotal(10001,1,0,49),49); // 49.0049
  assert.equal(materialTotal(10001,1,0,50),50); // 50.0050
  assert.equal(materialTotal(10001,1,0,51),52); // 51.0051
});

test('job rounding handles the review examples and preserves the minimum for each run',()=>{
  assert.equal(materialTotal(31,1,0,6452),20); // 20.0012
  assert.equal(materialTotal(41,5,10,9702),179); // 179.0019
  assert.equal(materialTotal(1,9,7,9900),9);
});

test('two separately rounded jobs can use less material than one combined job',()=>{
  const split=estimate(p=>{
    p.blueprints[0].mePercent=7;p.profile.materialMultiplierBps=9900;p.jobs[0].runs=9;
    p.jobs.push({...p.jobs[0],id:'job-b'});
  },s=>{job(s).materials[0].quantity=7;});
  assert.deepEqual(split.jobs.map(row=>row.materials[0].quantity),[58,58]);
  assert.equal(split.totals.materials[0].quantity,116);
  assert.equal(materialTotal(7,18,7,9900),117);
});

test('with a neutral profile ME savings are monotone and batching cannot cost more than single runs',()=>{
  for(let runs=1;runs<=10;runs++){
    let previous=Infinity;
    for(let me=0;me<=10;me++){
      const value=estimate(p=>{p.jobs[0].runs=runs;p.blueprints[0].mePercent=me;}).totals.materials[0].quantity;
      const single=estimate(p=>{p.blueprints[0].mePercent=me;}).totals.materials[0].quantity;
      assert.ok(value>=runs&&value<=previous&&value<=single*runs);previous=value;
    }
  }
});

test('TE is a percentage applied once and time profile does not inherit the material profile',()=>{
  const result=estimate(p=>{p.jobs[0].runs=2;p.blueprints[0].tePercent=20;p.profile.timeMultiplierBps=9600;p.profile.materialMultiplierBps=5000;});
  assert.equal(result.totals.slotSeconds,921.6);assert.equal(result.totals.materials[0].quantity,31);
});

test('fractional seconds remain unrounded and scheduling sums exact microseconds',()=>{
  const result=estimate(p=>{p.blueprints[0].tePercent=20;p.profile.timeMultiplierBps=1;
    p.jobs.push({id:'job-b',blueprintId:'original-a',runs:1});},s=>{job(s).timeSeconds=1;});
  assert.equal(result.jobs[0].durationSeconds,0.00008);assert.equal(result.jobs[1].startSeconds,0.00008);
  assert.equal(result.totals.elapsedSeconds,0.00016);assert.equal(result.totals.slotSeconds,0.00016);
});

test('two distinct originals can occupy two slots; slot time is not elapsed completion time',()=>{
  const result=estimate(p=>{p.slotCount=2;p.blueprints.push({...p.blueprints[0],id:'original-b'});
    p.jobs.push({id:'job-b',blueprintId:'original-b',runs:1},{id:'job-c',blueprintId:'original-a',runs:1});});
  assert.equal(result.totals.slotSeconds,1800);assert.equal(result.totals.elapsedSeconds,1200);
  assert.deepEqual(result.jobs.map(row=>[row.slotIndex,row.startSeconds,row.endSeconds]),[[0,0,600],[1,0,600],[0,600,1200]]);
});

test('one physical original cannot run concurrent jobs even when another slot is free',()=>{
  const result=estimate(p=>{p.slotCount=2;p.jobs.push({id:'job-b',blueprintId:'original-a',runs:1});});
  assert.equal(result.totals.elapsedSeconds,1200);assert.equal(result.jobs[1].startSeconds,600);
});

test('copies keep their individual research, capacity and identity across multiple jobs',()=>{
  const result=estimate(p=>{p.slotCount=2;p.blueprints=[{id:'copy-a',kind:'bpc',mePercent:10,tePercent:20,runsRemaining:4},
    {id:'copy-b',kind:'bpc',mePercent:0,tePercent:0,runsRemaining:1}];
    p.jobs=[{id:'job-a',blueprintId:'copy-a',runs:2},{id:'job-b',blueprintId:'copy-b',runs:1},{id:'job-c',blueprintId:'copy-a',runs:2}];});
  assert.equal(result.status,'estimated');assert.deepEqual(result.blueprints.map(row=>row.remainingRuns),[0,0]);
  assert.deepEqual(result.jobs.map(row=>row.materials[0].quantity),[56,31,56]);assert.equal(result.jobs[2].startSeconds,960);
});

test('copy capacity cannot be pooled across distinct instances',()=>{
  const result=estimate(p=>{p.blueprints=[{id:'copy-a',kind:'bpc',mePercent:0,tePercent:0,runsRemaining:1},
    {id:'copy-b',kind:'bpc',mePercent:0,tePercent:0,runsRemaining:10}];p.jobs[0].blueprintId='copy-a';p.jobs[0].runs=2;});
  assert.equal(result.status,'incomplete');assert.ok(codes(result).includes('insufficient_blueprint_runs'));
  assert.equal(result.totals.elapsedSeconds,null);assert.equal(result.jobs[0].startSeconds,null);
});

test('unknown job runs cannot hide a definite copy shortage or invent exact totals',()=>{
  for(const [runsRemaining,runs] of [[1,[2,null]],[0,[null]],[2,[null,1,null]]]){
    const result=estimate(p=>{
      p.blueprints=[{id:'copy-a',kind:'bpc',mePercent:0,tePercent:0,runsRemaining}];
      p.jobs=runs.map((count,i)=>({id:'job-'+i,blueprintId:'copy-a',runs:count}));
    });
    assert.equal(result.status,'incomplete');
    assert.ok(codes(result).includes('unknown_runs'));
    assert.ok(codes(result).includes('insufficient_blueprint_runs'));
    assert.equal(result.blueprints[0].usedRuns,null);assert.equal(result.blueprints[0].remainingRuns,null);
    assert.deepEqual(result.totals,{runs:null,units:null,materials:null,slotSeconds:null,elapsedSeconds:null});
    assert.ok(result.jobs.every(row=>row.slotIndex===null));
  }
});

test('a copy that could fit an unknown job has no proven shortage',()=>{
  const result=estimate(p=>{
    Object.assign(p.blueprints[0],{kind:'bpc',runsRemaining:2});
    p.jobs.push({id:'job-b',blueprintId:'original-a',runs:null});
  });
  assert.deepEqual(codes(result),['unknown_runs']);
  assert.equal(result.blueprints[0].remainingRuns,null);assert.equal(result.totals.runs,null);
});

test('an original does not consume licensed runs',()=>{
  const result=estimate(p=>{p.jobs[0].runs=10000;});
  assert.equal(result.status,'estimated');assert.equal(result.blueprints[0].usedRuns,10000);assert.equal(result.blueprints[0].remainingRuns,null);
});

for(const [name,edit,code] of [
  ['missing ME',p=>{delete p.blueprints[0].mePercent;},'unknown_me'],
  ['missing TE',p=>{delete p.blueprints[0].tePercent;},'unknown_te'],
  ['missing kind',p=>{delete p.blueprints[0].kind;},'unknown_blueprint_kind'],
  ['unknown runs',p=>{p.jobs[0].runs=null;},'unknown_runs'],
  ['missing instance',p=>{p.jobs[0].blueprintId='missing';},'missing_blueprint_instance'],
  ['missing slots',p=>{delete p.slotCount;},'unknown_slot_count'],
  ['zero slots',p=>{p.slotCount=0;},'no_free_slots'],
  ['missing material profile',p=>{delete p.profile.materialMultiplierBps;},'unknown_material_profile'],
  ['missing time profile',p=>{delete p.profile.timeMultiplierBps;},'unknown_time_profile'],
  ['unknown copy runs',p=>{p.blueprints[0].kind='bpc';},'unknown_blueprint_runs'],
  ['exhausted copy',p=>{p.blueprints[0].kind='bpc';p.blueprints[0].runsRemaining=0;},'insufficient_blueprint_runs']
])test(name+' remains explicit and cannot yield a complete schedule',()=>{
  const result=estimate(edit);assert.equal(result.status,'incomplete');assert.ok(codes(result).includes(code));
  assert.equal(result.totals.elapsedSeconds,null);assert.ok(result.jobs.every(row=>row.slotIndex===null));
});

test('unknown profile never defaults to unbonused material or time',()=>{
  const result=estimate(p=>{p.profile=null;});assert.equal(result.totals.materials,null);assert.equal(result.totals.slotSeconds,null);
  assert.equal(result.profile,null);assert.equal(result.status,'incomplete');
});

test('unknown job quantities never publish a partial aggregate as the whole bill',()=>{
  const result=estimate(p=>{p.jobs.push({id:'job-b',blueprintId:'original-a',runs:null});});
  assert.equal(result.jobs[0].materials[0].quantity,31);assert.equal(result.totals.materials,null);
  assert.equal(result.totals.runs,null);assert.equal(result.totals.units,null);assert.equal(result.totals.slotSeconds,null);
});

test('required active skill levels are explicit; absence is unknown and zero is insufficient',()=>{
  const requireSkill=s=>{job(s).skills=[{typeId:3380,level:1}];};
  assert.ok(codes(estimate(null,requireSkill)).includes('unknown_skill_level'));
  assert.ok(codes(estimate(p=>{p.skills=[{typeId:3380,activeLevel:0}];},requireSkill)).includes('insufficient_skill_level'));
  assert.equal(estimate(p=>{p.skills=[{typeId:3380,activeLevel:1}];},requireSkill).status,'estimated');
});

test('incomplete, unsupported and absent recipes cannot be promoted by a plan',()=>{
  for(const [edit,status,code] of [
    [s=>{s.tables.groups.rows[0].shipClass='capital';},'unsupported','recipe_unsupported'],
    [s=>{delete s.tables.types.rows[0].variant;},'incomplete','recipe_incomplete'],
    [s=>{s.tables.types.rows[0].techLevel=2;},'incomplete','recipe_not_found']
  ]){const result=estimate(null,edit);assert.equal(result.status,status);assert.ok(codes(result).includes(code));assert.equal(result.totals.materials,null);assert.equal(result.jobs.length,0);}
  assert.deepEqual(estimate(null,s=>{s.tables.groups.rows[0].shipClass='capital';}).recipeIssues,['capital_not_enabled']);
});

test('job-material work is bounded before producing an oversized bill',()=>{
  const p=plan(),s=snapshot();p.jobs=Array.from({length:201},(_,i)=>({id:'job-'+i,blueprintId:'original-a',runs:1}));
  job(s).materials=Array.from({length:500},(_,i)=>({typeId:10000+i,quantity:1}));
  s.tables.types.rows.push(...job(s).materials.map(row=>({id:row.typeId,groupId:18,name:'Synthetic material',published:true})));
  assert.throws(()=>planIndustrialLot(s,p),{code:'work_limit'});
});

test('malformed values, ambiguous identities and unsupported fields reject rather than coerce',()=>{
  for(const edit of [
    p=>{p.version=2;},p=>{p.jobs=[];},p=>{p.jobs[0].runs='1';},p=>{p.jobs[0].runs=0;},p=>{p.jobs[0].runs=Infinity;},
    p=>{p.blueprints[0].mePercent=-1;},p=>{p.blueprints[0].mePercent=11;},p=>{p.blueprints[0].tePercent=3;},
    p=>{p.blueprints[0].runsRemaining=1;},p=>{p.blueprints[0].kind='copy';},p=>{p.profile.timeMultiplierBps=0;},
    p=>{p.profile.materialMultiplierBps=10001;},p=>{p.slotCount=129;},p=>{p.skills=[{typeId:3380,activeLevel:6}];},
    p=>{p.jobs.push({...p.jobs[0]});},p=>{p.blueprints.push({...p.blueprints[0]});},
    p=>{p.skills=[{typeId:3380,activeLevel:1},{typeId:3380,activeLevel:2}];},p=>{p.prices={secret:'never-applied'};}
  ]){const p=plan();edit(p);assert.throws(()=>planIndustrialLot(snapshot(),p),error=>error instanceof LotPlanError);}
});

test('arithmetic outside safe output ranges rejects without infinity, wrapping or precision loss',()=>{
  for(const [editPlan,editSnapshot] of [
    [p=>{p.jobs[0].runs=2;},s=>{job(s).materials[0].quantity=Number.MAX_SAFE_INTEGER;}],
    [p=>{p.jobs[0].runs=2;},s=>{job(s).products[0].quantity=Number.MAX_SAFE_INTEGER;}],
    [null,s=>{job(s).timeSeconds=Number.MAX_SAFE_INTEGER;}],
    [p=>{p.jobs.push({id:'job-b',blueprintId:'original-a',runs:1});},s=>{job(s).materials[0].quantity=Number.MAX_SAFE_INTEGER;}]
  ]){const p=plan(),s=snapshot();editPlan?.(p);editSnapshot?.(s);assert.throws(()=>planIndustrialLot(s,p),{code:'unsafe_arithmetic'});}
});

test('source and plan remain immutable; blueprint registry order does not change a caller-ordered queue',()=>{
  const s=snapshot(),p=plan();p.blueprints.push({...p.blueprints[0],id:'unused'});s.source.privateValue='do-not-propagate';
  const original=JSON.stringify([s,p]),first=planIndustrialLot(freeze(s),freeze(p));
  assert.equal(JSON.stringify([s,p]),original);assert.deepEqual(planIndustrialLot(s,p),first);
  assert.deepEqual(JSON.parse(JSON.stringify(first)),first);assert.ok(!JSON.stringify(first).includes('do-not-propagate'));
  const reversed=JSON.parse(JSON.stringify(p));reversed.blueprints.reverse();assert.deepEqual(planIndustrialLot(s,reversed),first);
});

test('retained official source mapping reproduces the reported Rifter 6000 to 5760 second baseline',async()=>{
  const root=new URL('./fixtures/industrial-sde/20261127T110709Z/',import.meta.url),read=async path=>JSON.parse(await readFile(new URL(path,root),'utf8'));
  const records=await read('records.json'),provenance=await read('provenance.json');
  const policy=JSON.parse(await readFile(new URL('../docs/briefs/industrial-classification-policy.json',import.meta.url),'utf8'));
  const {snapshot:normalized}=normalizeIndustrialSource({release:provenance.release,retrievedAt:'2026-11-30T12:00:00Z',policy,
    tables:Object.fromEntries(Object.keys(SOURCE_TABLES).map(name=>[name,{release:provenance.release,version:provenance.schemas[name].tableVersion,
      rows:Object.values(records).filter(row=>row.table===name).map(row=>projectSource(name,row.record))}]))});
  const p=plan();p.blueprintTypeId=691;p.productTypeId=587;p.profile={id:'reported-industry-I-no-facility-bonus',materialMultiplierBps:10000,timeMultiplierBps:9600};p.skills=[{typeId:3380,activeLevel:1}];
  const result=planIndustrialLot(normalized,p);assert.equal(result.status,'estimated');assert.equal(result.totals.slotSeconds,5760);
  assert.deepEqual(result.totals.materials,[{typeId:34,quantity:32000},{typeId:35,quantity:6000},{typeId:36,quantity:2500},{typeId:37,quantity:500}]);
});

test('neutral ES2020 bundle runs with no Node, browser or I/O globals',async()=>{
  const bundled=await build({entryPoints:[fileURLToPath(new URL('../industrial-lot.js',import.meta.url))],bundle:true,write:false,
    format:'iife',globalName:'LotCore',platform:'neutral',target:'es2020',logLevel:'silent'});
  const context={};runInNewContext(bundled.outputFiles[0].text,context);
  const actual=context.LotCore.planIndustrialLot(snapshot(),plan());assert.deepEqual(JSON.parse(JSON.stringify(actual)),estimate());
});

test('known licence limits prove shortages even if the blueprint kind is missing',()=>{
  for(const runs of [5,1,null]){
    const result=estimate(p=>{
      delete p.blueprints[0].kind;p.blueprints[0].runsRemaining=1;p.jobs[0].runs=runs;
      if(runs===null)p.jobs.push({...p.jobs[0],id:'another'});
    });
    assert.ok(codes(result).includes('unknown_blueprint_kind'));
    assert.equal(codes(result).includes('insufficient_blueprint_runs'),runs!==1);
    assert.equal(result.blueprints[0].remainingRuns,null);
  }
});

test('synthetic large half-hundredth ties use the same integer policy as the small client observation',()=>{
  assert.equal(materialTotal(509,395,10,9900),179140); // 179140.005
  assert.equal(materialTotal(6088005,1,0,10),6088);
});
