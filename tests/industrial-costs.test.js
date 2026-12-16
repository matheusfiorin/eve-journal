import test from 'node:test';
import assert from 'node:assert/strict';
import {fileURLToPath} from 'node:url';
import {runInNewContext} from 'node:vm';
import {build} from 'esbuild';
import {planIndustrialLot} from '../industrial-lot.js';
import {valueIndustrialLot,lotCostContext,LotCostError} from '../industrial-costs.js';

// Synthetic internal snapshots and declared valuations. No captured quote or client fee is fabricated here.
function snapshot(){
  const release='20261126T120000Z',wrap=rows=>({release,version:'synthetic-v1',rows});
  return {source:{provider:'ccp-sde',tenant:'tranquility',release,retrievedAt:'2026-11-26T12:05:00Z'},tables:{
    categories:wrap([{id:6,kind:'ship',name:'Ship'},{id:9,kind:'blueprint'},{id:4,kind:'material'}]),
    groups:wrap([{id:25,categoryId:6,name:'Frigate',shipClass:'subcapital'},{id:99,categoryId:9},{id:18,categoryId:4}]),
    types:wrap([{id:1,groupId:25,name:'Synthetic hull',published:true,techLevel:1,variant:'standard'},
      {id:101,groupId:99,name:'Synthetic blueprint',published:true},{id:34,groupId:18,name:'Synthetic material',published:true}]),
    blueprints:wrap([{id:101,manufacturing:{products:[{typeId:1,quantity:1}],materials:[{typeId:34,quantity:31}],skills:[],timeSeconds:600}}])}};
}
function plan(){return {version:1,blueprintTypeId:101,productTypeId:1,blueprints:[{id:'original-a',kind:'bpo',mePercent:0,tePercent:0}],
  jobs:[{id:'job-a',blueprintId:'original-a',runs:1}],profile:{id:'synthetic-neutral',materialMultiplierBps:10000,timeMultiplierBps:10000},skills:[],slotCount:1};}
function quote(id,subject,basis,quantity,unitCents,site='buy-site'){
  return {id,kind:'declared',subject,basis,quantity,unitCents,site,observedAt:'2026-12-02T10:00:00Z',validUntil:'2026-12-02T12:00:00Z'};
}
function costs(s,p){
  const physical=planIndustrialLot(s,p);
  return {version:1,moneyUnit:'ISK-cent',contextKey:lotCostContext(s,p),asOf:'2026-12-02T11:00:00Z',manufacturingSite:'factory',
    materials:(physical.totals.materials??[]).map(row=>({typeId:row.typeId,ownedQuantity:10,inventorySite:'stock-site',
      purchase:row.quantity>10?quote('buy-'+row.typeId,'material:'+row.typeId,'acquisition',row.quantity-10,200):null,
      opportunity:quote('owned-'+row.typeId,'material:'+row.typeId,'net-sale',Math.min(10,row.quantity),150,'opportunity-site')})),
    blueprints:physical.blueprints.map(row=>({id:row.id,origin:'owned',inventorySite:'stock-site',
      value:quote('value-'+row.id,'blueprint:'+row.id,'net-sale',1,row.kind==='bpc'?9000:50000,'opportunity-site')})),
    jobFees:physical.jobs.map(row=>({id:row.id,quote:quote('fee-'+row.id,'job:'+row.id,'installation',1,100,'factory')})),
    logistics:{routes:[{from:'buy-site',to:'factory'},{from:'stock-site',to:'factory'}],quote:quote('haul','logistics:lot','logistics',1,200,'factory')}};
}
function fixture(editPlan,editSnapshot){const s=snapshot(),p=plan();editPlan?.(p);editSnapshot?.(s);return {s,p,c:costs(s,p)};}
const run=(editCosts,editPlan,editSnapshot)=>{const {s,p,c}=fixture(editPlan,editSnapshot);editCosts?.(c);return valueIndustrialLot(s,p,c);};
const codes=value=>value.issues.map(row=>row.code);
const freeze=value=>{if(value&&typeof value==='object'){Object.freeze(value);Object.values(value).forEach(freeze);}return value;};
const copy=p=>{p.blueprints[0].kind='bpc';p.blueprints[0].runsRemaining=3;};

test('mixed inventory separates consumed economic value, new cash and gross upfront committed capital',()=>{
  const result=run();assert.equal(result.status,'estimated');assert.equal(result.moneyUnit,'ISK-cent');assert.equal(result.unitScale,100);
  assert.deepEqual(result.totals,{economicCostCents:6000,cashOutlayCents:4500,capitalCommittedCents:56000});
  assert.equal(result.materials[0].ownedQuantityUsed,10);assert.equal(result.materials[0].purchaseQuantity,21);
  assert.equal(result.materials[0].opportunityCents,1500);assert.equal(result.blueprints[0].economicCostCents,0);
  assert.equal(result.blueprints[0].retainedValueCents,50000);assert.equal(result.evidence.length,5);
  for(const key of ['profit','margin','revenue','ranking'])assert.equal(Object.hasOwn(result,key),false);
});

test('owned materials have opportunity cost even when all needed units are already available',()=>{
  const result=run(c=>{c.materials[0].ownedQuantity=80;c.materials[0].purchase=null;c.materials[0].opportunity.quantity=31;});
  assert.deepEqual(result.totals,{economicCostCents:4950,cashOutlayCents:300,capitalCommittedCents:54950});
  assert.equal(result.materials[0].ownedQuantityUsed,31);assert.equal(result.materials[0].purchaseQuantity,0);
});

test('used inventory origins remain auditable without copying the full on-hand balance',()=>{
  const result=run(c=>{c.materials[0].ownedQuantity=80;c.materials[0].purchase=null;c.materials[0].opportunity.quantity=31;});
  assert.equal(result.materials[0].inventorySite,'stock-site');assert.equal(result.blueprints[0].inventorySite,'stock-site');
  assert.equal(result.materials[0].ownedQuantityUsed,31);assert.equal(Object.hasOwn(result.materials[0],'ownedQuantity'),false);
  assert.equal(Object.hasOwn(result.materials[0],'ownedQuantityAvailable'),false);
  const unused=run(c=>{c.materials[0].ownedQuantity=0;c.materials[0].purchase.quantity=31;c.materials[0].opportunity=null;});
  assert.equal(unused.materials[0].inventorySite,null);
});

test('explicit zero owned quantity requires no opportunity quote and does not imply free purchases',()=>{
  const result=run(c=>{c.materials[0].ownedQuantity=0;c.materials[0].opportunity=null;c.materials[0].purchase.quantity=31;c.materials[0].inventorySite=null;});
  assert.equal(result.status,'estimated');assert.deepEqual(result.totals,{economicCostCents:6500,cashOutlayCents:6500,capitalCommittedCents:56500});
});

test('quantity-specific total quotes support mixed price depth without averaging or prorating',()=>{
  const result=run(c=>{delete c.materials[0].purchase.unitCents;c.materials[0].purchase.totalCents=4301;});
  assert.deepEqual(result.totals,{economicCostCents:6101,cashOutlayCents:4601,capitalCommittedCents:56101});
});

test('zero is accepted only as an explicit declared amount with the required evidence',()=>{
  const result=run(c=>{for(const q of [c.materials[0].purchase,c.materials[0].opportunity,c.blueprints[0].value,c.jobFees[0].quote,c.logistics.quote])q.unitCents=0;});
  assert.equal(result.status,'estimated');assert.deepEqual(result.totals,{economicCostCents:0,cashOutlayCents:0,capitalCommittedCents:0});
});

test('buying a reusable BPO changes cash, not full-value operating expense or double-counted capital',()=>{
  const result=run(c=>{c.blueprints[0].origin='purchase';c.blueprints[0].inventorySite=null;c.blueprints[0].value.basis='acquisition';c.blueprints[0].value.site='buy-site';});
  assert.deepEqual(result.totals,{economicCostCents:6000,cashOutlayCents:54500,capitalCommittedCents:56000});
  assert.equal(result.blueprints[0].economicCostCents,0);assert.equal(result.blueprints[0].cashOutlayCents,50000);
});

test('unknown owned BPO value leaves capital unknown while known operating cost and cash remain usable',()=>{
  const result=run(c=>{c.blueprints[0].value=null;});assert.equal(result.status,'incomplete');
  assert.deepEqual(result.totals,{economicCostCents:6000,cashOutlayCents:4500,capitalCommittedCents:null});
});

test('a partly consumed owned BPC uses explicit allocation and commits its entire declared value',()=>{
  const result=run(c=>{c.blueprints[0].allocation={runs:1,basisCents:9000,consumedCents:3000};},copy);
  assert.equal(result.status,'estimated');assert.deepEqual(result.totals,{economicCostCents:9000,cashOutlayCents:4500,capitalCommittedCents:15000});
  assert.equal(result.blueprints[0].retainedValueCents,6000);
});

test('a purchased BPC pays its entire acquisition cost even if this lot consumes only some runs',()=>{
  const result=run(c=>{const bp=c.blueprints[0];bp.origin='purchase';bp.value.basis='acquisition';bp.value.site='buy-site';bp.allocation={runs:1,basisCents:9000,consumedCents:3000};},copy);
  assert.deepEqual(result.totals,{economicCostCents:9000,cashOutlayCents:13500,capitalCommittedCents:15000});
});

test('partial BPC allocation is never invented from a linear price per run',()=>{
  const result=run(null,copy);assert.equal(result.status,'incomplete');assert.ok(codes(result).includes('unknown_copy_allocation'));
  assert.deepEqual(result.totals,{economicCostCents:null,cashOutlayCents:4500,capitalCommittedCents:15000});
});

test('unknown allocation observations and unresolved copy capacity retain independent known cash and capital',()=>{
  const unknown=run(c=>{c.blueprints[0].allocation={runs:1,basisCents:9000,consumedCents:null};},copy);
  assert.ok(codes(unknown).includes('unknown_copy_allocation'));assert.equal(unknown.totals.economicCostCents,null);
  const capacity=run(null,p=>{copy(p);p.blueprints[0].runsRemaining=null;});
  assert.ok(codes(capacity).includes('unresolved_blueprint_capacity'));
  assert.deepEqual(capacity.totals,{economicCostCents:null,cashOutlayCents:4500,capitalCommittedCents:15000});
});

test('exhausting a copy consumes its full declared basis without requiring a guessed allocation',()=>{
  const result=run(null,p=>{copy(p);p.jobs[0].runs=3;});
  assert.equal(result.status,'estimated');assert.equal(result.blueprints[0].consumedCents,9000);assert.equal(result.blueprints[0].retainedValueCents,0);
  assert.equal(result.totals.economicCostCents,27400);assert.equal(result.totals.capitalCommittedCents,27400);
});

test('copy allocation must match the used runs, current value basis and bounds',()=>{
  for(const allocation of [{runs:2,basisCents:9000,consumedCents:3000},{runs:1,basisCents:8000,consumedCents:3000},{runs:1,basisCents:9000,consumedCents:9001}]){
    const result=run(c=>{c.blueprints[0].allocation=allocation;},copy);assert.ok(codes(result).includes('invalid_copy_allocation'));
    assert.equal(result.totals.economicCostCents,null);assert.equal(result.totals.capitalCommittedCents,15000);
  }
  const full=run(c=>{c.blueprints[0].allocation={runs:3,basisCents:9000,consumedCents:8000};},p=>{copy(p);p.jobs[0].runs=3;});
  assert.ok(codes(full).includes('invalid_copy_allocation'));
});

test('multiple jobs do not buy or commit the same physical blueprint more than once',()=>{
  const result=run(c=>{c.blueprints[0].allocation={runs:2,basisCents:9000,consumedCents:6000};},p=>{copy(p);p.jobs.push({id:'job-b',blueprintId:'original-a',runs:1});});
  assert.equal(result.blueprints.length,1);assert.equal(result.blueprints[0].capitalCommittedCents,9000);assert.equal(result.blueprints[0].consumedCents,6000);
  assert.deepEqual(result.totals,{economicCostCents:18300,cashOutlayCents:10800,capitalCommittedCents:21300});
});

for(const [name,edit,code] of [
  ['missing inventory balance',c=>{delete c.materials[0].ownedQuantity;},'unknown_owned_quantity'],
  ['missing owned-material price',c=>{c.materials[0].opportunity=null;},'missing_quote'],
  ['missing purchase price',c=>{c.materials[0].purchase=null;},'missing_quote'],
  ['missing installation fee',c=>{c.jobFees=[];},'missing_quote'],
  ['missing logistics amount',c=>{c.logistics.quote=null;},'missing_quote'],
  ['unknown quote amount',c=>{c.materials[0].purchase.unitCents=null;},'unknown_quote_amount'],
  ['unknown quote reference',c=>{c.materials[0].purchase.id=null;},'unknown_quote_id'],
  ['unknown quote site',c=>{c.materials[0].purchase.site=null;},'unknown_quote_site'],
  ['unknown valuation time',c=>{c.asOf=null;},'unknown_valuation_time'],
  ['unknown quote expiry',c=>{c.materials[0].purchase.validUntil=null;},'unknown_quote_validity'],
  ['wrong quote subject',c=>{c.materials[0].purchase.subject='material:35';},'quote_subject_mismatch'],
  ['wrong valuation basis',c=>{c.materials[0].opportunity.basis='acquisition';},'quote_basis_mismatch'],
  ['insufficient quote depth',c=>{c.materials[0].purchase.quantity=20;},'insufficient_quote_quantity'],
  ['larger quote total',c=>{c.materials[0].purchase.quantity=22;},'quote_quantity_mismatch'],
  ['wrong fee facility',c=>{c.jobFees[0].quote.site='another-factory';},'quote_site_mismatch'],
  ['unknown blueprint ownership',c=>{delete c.blueprints[0].origin;},'unknown_blueprint_origin']
])test(name+' remains incomplete instead of becoming zero',()=>{
  const result=run(edit);assert.equal(result.status,'incomplete');assert.ok(codes(result).includes(code));
  assert.ok(Object.values(result.totals).some(value=>value===null));
});

test('expired, future and invalid quote windows cannot price an estimate at the declared instant',()=>{
  for(const [edit,code] of [
    [q=>{q.validUntil='2026-12-02T11:00:00Z';},'expired_quote'],
    [q=>{q.observedAt='2026-12-02T11:00:01Z';},'future_quote'],
    [q=>{q.observedAt=q.validUntil;},'invalid_quote_window']
  ]){const result=run(c=>edit(c.materials[0].purchase));assert.ok(codes(result).includes(code));assert.equal(result.materials[0].purchaseCents,null);}
});

test('quote timestamps compare timezone-aware instants and remain independent of the SDE retrieval time',()=>{
  const result=run(c=>{c.materials[0].purchase.observedAt='2026-11-25T07:00:00-03:00';c.materials[0].purchase.validUntil='2026-12-02T09:00:00-03:00';});
  assert.equal(result.status,'estimated');assert.equal(result.evidence[0].observedAt,'2026-11-25T07:00:00-03:00');
});

test('valuation and quote timestamps reject precision lost by Date.parse and unsupported offsets',()=>{
  for(const edit of [
    c=>{c.materials[0].purchase.observedAt='2026-12-02T11:00:00.0001Z';},
    c=>{c.materials[0].purchase.validUntil='2026-12-02T11:00:00.0001Z';},
    c=>{c.asOf='2026-12-02T11:00:00.1234Z';},c=>{c.asOf='2026-12-02T11:00:00+14:01';}
  ])assert.throws(()=>run(edit),{code:'invalid_timestamp'});
  const result=run(c=>{c.asOf='2026-12-03T01:00:00.001+14:00';c.materials[0].purchase.observedAt='2026-12-02T11:00:00.002Z';});
  assert.ok(codes(result).includes('future_quote'));assert.equal(result.materials[0].purchaseCents,null);
});

test('an unused purchase quote cannot contaminate the value of already owned material',()=>{
  const result=run(c=>{c.materials[0].ownedQuantity=31;c.materials[0].opportunity.quantity=31;c.materials[0].purchase.validUntil='2026-11-01T00:00:00Z';});
  assert.equal(result.status,'estimated');assert.ok(!result.evidence.some(row=>row.id==='buy-34'));
});

test('unknown routes or uncovered origins invalidate even an explicitly free transport estimate',()=>{
  for(const routes of [null,[],[{from:'buy-site',to:'depot'},{from:'depot',to:'buy-site'}]]){
    const result=run(c=>{c.logistics.routes=routes;c.logistics.quote.unitCents=0;});
    assert.equal(result.status,'incomplete');assert.equal(result.logistics.economicCostCents,null);
  }
});

for(const [name,edit,code] of [
  ['material split',c=>{c.materials[0].ownedQuantity=null;},'unknown_owned_quantity'],
  ['blueprint origin',c=>{c.blueprints[0].origin=null;},'unknown_blueprint_origin']
])test('unknown '+name+' prevents accepting a lot transport quote',()=>{
  for(const amount of [0,200]){
    const result=run(c=>{edit(c);c.logistics.quote.unitCents=amount;});
    assert.equal(result.status,'incomplete');assert.ok(codes(result).includes(code));
    assert.equal(result.logistics.economicCostCents,null);assert.equal(result.logistics.cashOutlayCents,null);
    assert.equal(result.logistics.capitalCommittedCents,null);
    assert.ok(Object.values(result.totals).every(value=>value===null));
    assert.equal(result.jobFees[0].economicCostCents,100);
  }
});

test('declared multi-leg coverage reaches the manufacturing site without implying a live navigation route',()=>{
  const result=run(c=>{c.logistics.routes=[{from:'buy-site',to:'depot'},{from:'depot',to:'factory'},{from:'stock-site',to:'factory'}];});
  assert.equal(result.status,'estimated');assert.equal(result.logistics.economicCostCents,200);
});

test('co-located stock and purchases permit explicit zero logistics with an explicit empty route set',()=>{
  const result=run(c=>{c.materials[0].inventorySite='factory';c.materials[0].purchase.site='factory';c.blueprints[0].inventorySite='factory';c.logistics.routes=[];c.logistics.quote.unitCents=0;});
  assert.equal(result.status,'estimated');assert.equal(result.totals.economicCostCents,5800);
});

test('changing plan inputs invalidates previous fees and quotes before any monetary value is used',()=>{
  for(const change of [({p})=>{p.jobs[0].runs=2;},({p})=>{p.blueprints[0].mePercent=10;},({p})=>{p.profile.id='changed-profile';},({s})=>{s.tables.types.version='changed';}]){
    const f=fixture();change(f);const result=valueIndustrialLot(f.s,f.p,f.c);
    assert.ok(codes(result).includes('cost_context_mismatch'));assert.ok(Object.values(result.totals).every(value=>value===null));assert.equal(result.evidence.length,0);
  }
});

test('unrelated blueprint and job rows are rejected even before material requirements are known',()=>{
  for(const edit of [undefined,p=>p.blueprints[0].mePercent=null,p=>p.jobs[0].runs=null]){
    for(const [key,code] of [['blueprints','unexpected_blueprint'],['jobFees','unexpected_job_fee']]){
      assert.throws(()=>run(c=>c[key].push({id:'unrelated'}),edit),error=>error instanceof LotCostError&&error.code===code);
    }
  }
});

test('unknown material requirements keep independent costs while deferring material checks and totals',()=>{
  for(const edit of [p=>p.blueprints[0].mePercent=null,p=>p.jobs[0].runs=null]){
    const result=run(c=>c.materials.push({typeId:35}),edit);
    assert.equal(result.status,'incomplete');assert.ok(codes(result).includes('unknown_material_requirements'));
    assert.equal(result.jobFees[0].economicCostCents,100);assert.equal(result.blueprints[0].retainedValueCents,50000);
    assert.equal(result.logistics,null);assert.ok(Object.values(result.totals).every(value=>value===null));
    const missing=run(c=>{c.asOf=null;c.manufacturingSite=null;},edit);
    assert.ok(codes(missing).includes('unknown_valuation_time'));assert.ok(codes(missing).includes('unknown_manufacturing_site'));
    assert.equal(missing.jobFees[0].economicCostCents,null);
  }
  assert.throws(()=>run(c=>c.materials.push({typeId:35})),error=>error instanceof LotCostError&&error.code==='unexpected_material');
});

test('an incomplete recipe validates declared job references without charging unplanned work',()=>{
  const {s,p,c}=fixture();s.tables.blueprints.rows[0].manufacturing.timeSeconds=null;c.contextKey=lotCostContext(s,p);
  const result=valueIndustrialLot(s,p,c);assert.equal(result.status,'incomplete');assert.deepEqual(result.evidence,[]);
  assert.ok(codes(result).includes('unknown_material_requirements'));
  c.blueprints[0].id='unrelated';assert.throws(()=>valueIndustrialLot(s,p,c),error=>error.code==='unexpected_blueprint');
  c.blueprints[0].id='original-a';c.jobFees[0].id='unrelated';
  assert.throws(()=>valueIndustrialLot(s,p,c),error=>error.code==='unexpected_job_fee');
});

test('a copy with unknown runs retains its full value without assuming consumption',()=>{
  const result=run(null,p=>{copy(p);p.jobs[0].runs=null;});
  assert.equal(result.blueprints[0].fullValueCents,9000);assert.equal(result.blueprints[0].consumedCents,null);
  assert.ok(codes(result).includes('unresolved_blueprint_capacity'));assert.equal(result.totals.economicCostCents,null);
});

test('lot freight is declared at the manufacturing destination even with complete routes',()=>{
  assert.equal(run().logistics.economicCostCents,200);
  for(const site of ['buy-site',null]){
    const result=run(c=>c.logistics.quote.site=site);
    assert.ok(codes(result).includes(site===null?'unknown_quote_site':'quote_site_mismatch'));
    assert.equal(result.logistics.economicCostCents,null);assert.ok(Object.values(result.totals).every(value=>value===null));
  }
});

test('known requested costs do not make an incomplete physical plan executable',()=>{
  const result=run(null,p=>{p.slotCount=null;});assert.equal(result.status,'incomplete');assert.ok(codes(result).includes('physical_plan_incomplete'));
  assert.deepEqual(result.totals,{economicCostCents:6000,cashOutlayCents:4500,capitalCommittedCents:56000});
  const unresolved=run(null,p=>{p.blueprints[0].mePercent=null;});assert.ok(codes(unresolved).includes('unknown_material_requirements'));
  assert.ok(Object.values(unresolved.totals).every(value=>value===null));
});

test('unsupported recipes never yield a financial estimate',()=>{
  const f=fixture(null,s=>{s.tables.groups.rows[0].shipClass='capital';});const result=valueIndustrialLot(f.s,f.p,f.c);
  assert.equal(result.status,'unsupported');assert.ok(Object.values(result.totals).every(value=>value===null));
});

test('ambiguous amounts, raw rates, unsupported units, duplicates and unrelated rows reject',()=>{
  for(const edit of [
    c=>{c.moneyUnit='ISK';},c=>{c.version=2;},c=>{c.materials[0].purchase.unitCents=0.1;},c=>{c.materials[0].purchase.unitCents='200';},
    c=>{c.materials[0].purchase.unitCents=NaN;},c=>{c.materials[0].purchase.unitCents=Infinity;},c=>{c.materials[0].purchase.unitCents=-1;},
    c=>{c.materials[0].purchase.totalCents=4200;},c=>{c.materials[0].purchase.kind='esi';},c=>{c.materials[0].purchase.basis='adjusted-price';},
    c=>{c.materials[0].purchase.observedAt='2026-02-30T10:00:00Z';},c=>{c.materials[0].purchase.id=c.materials[0].opportunity.id;},
    c=>{c.materials.push({...c.materials[0]});},c=>{c.blueprints.push({...c.blueprints[0]});},c=>{c.jobFees.push({...c.jobFees[0]});},
    c=>{c.materials.push({typeId:999,ownedQuantity:0});},c=>{c.blueprints.push({id:'unrelated'});},c=>{c.jobFees.push({id:'unrelated'});},
    c=>{c.logistics.routes.push({...c.logistics.routes[0]});},c=>{c.blueprints[0].allocation={runs:1,basisCents:50000,consumedCents:100};},
    c=>{c.tax=0.02;}
  ]){const {s,p,c}=fixture();edit(c);assert.throws(()=>valueIndustrialLot(s,p,c),error=>error instanceof LotCostError);}
});

test('cents remain exact and unsafe quote multiplication or aggregate totals cannot wrap',()=>{
  for(const edit of [c=>{c.materials[0].purchase.unitCents=Number.MAX_SAFE_INTEGER;},c=>{c.blueprints[0].value.unitCents=Number.MAX_SAFE_INTEGER;}]){
    const {s,p,c}=fixture();edit(c);assert.throws(()=>valueIndustrialLot(s,p,c),{code:'unsafe_money'});
  }
  const result=run(c=>{c.materials[0].purchase.unitCents=3;c.materials[0].opportunity.unitCents=7;c.jobFees[0].quote.unitCents=1;c.logistics.quote.unitCents=2;c.blueprints[0].value.unitCents=100;});
  assert.deepEqual(result.totals,{economicCostCents:136,cashOutlayCents:66,capitalCommittedCents:236});
});

test('valuation is pure, reproducible and JSON-safe, with no arbitrary source metadata propagation',()=>{
  const {s,p,c}=fixture();s.source.walletSecret='never-propagate';const before=JSON.stringify([s,p,c]);
  const first=valueIndustrialLot(freeze(s),freeze(p),freeze(c));assert.equal(JSON.stringify([s,p,c]),before);
  assert.deepEqual(valueIndustrialLot(s,p,c),first);assert.deepEqual(JSON.parse(JSON.stringify(first)),first);
  assert.ok(!JSON.stringify(first).includes('never-propagate'));
});

test('neutral ES2020 valuation bundle runs without browser or Node I/O globals',async()=>{
  const bundled=await build({entryPoints:[fileURLToPath(new URL('../industrial-costs.js',import.meta.url))],bundle:true,write:false,
    format:'iife',globalName:'CostCore',platform:'neutral',target:'es2020',logLevel:'silent'});
  const ctx={};runInNewContext(bundled.outputFiles[0].text,ctx);const {s,p,c}=fixture();
  assert.deepEqual(JSON.parse(JSON.stringify(ctx.CostCore.valueIndustrialLot(s,p,c))),valueIndustrialLot(s,p,c));
});

test('a job reference alone cannot authorize a valuation of an undeclared blueprint',()=>{
  for(const incomplete of [true,false]){
    const {s,p,c}=fixture();p.jobs[0].blueprintId='ghost';c.blueprints[0].id='ghost';
    if(incomplete)s.tables.blueprints.rows[0].manufacturing.timeSeconds=null;
    c.contextKey=lotCostContext(s,p);
    assert.throws(()=>valueIndustrialLot(s,p,c),{code:'unexpected_blueprint'});
  }
});

test('an explicit zero allocation on a partial copy retains the full declared value',()=>{
  const result=run(c=>{c.blueprints[0].allocation={runs:1,basisCents:9000,consumedCents:0};},copy);
  assert.equal(result.status,'estimated');assert.equal(result.blueprints[0].consumedCents,0);
  assert.equal(result.blueprints[0].retainedValueCents,9000);
});
