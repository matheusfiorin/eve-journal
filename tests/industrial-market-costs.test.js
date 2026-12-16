import test from 'node:test';
import assert from 'node:assert/strict';
import {mkdtemp,rm} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import {join,dirname,basename,resolve} from 'node:path';
import {fileURLToPath} from 'node:url';
import {runInNewContext} from 'node:vm';
import {build} from 'esbuild';
import {lotCostContext,marketLotCostContext,valueIndustrialLot,valueIndustrialMarketLot,LotCostError} from '../industrial-costs.js';
import {collectIndustrialOrders} from '../scripts/lib/industrial-orders.mjs';

// Synthetic recipes, books and final charge declarations; no current game price/facility/client approval is claimed.
const OBS='2026-12-03T12:00:00.000Z',FETCHED='2026-12-03T12:01:00.000Z',ASOF='2026-12-03T12:02:00.000Z',UNTIL='2026-12-03T12:05:00.000Z';
const saleSite='station-60000001',station={id:60000001,systemId:30000001,regionId:10000001,kind:'npc-station'};
function snapshot(){
  const release='20261126T120000Z',wrap=rows=>({release,version:'synthetic-v1',rows});
  return {source:{provider:'ccp-sde',tenant:'tranquility',release,retrievedAt:'2026-11-26T12:05:00Z'},tables:{
    categories:wrap([{id:6,kind:'ship',name:'Ship'},{id:9,kind:'blueprint'},{id:4,kind:'material'}]),
    groups:wrap([{id:25,name:'Frigate',categoryId:6,shipClass:'subcapital'},{id:99,categoryId:9},{id:18,categoryId:4}]),
    types:wrap([{id:1,groupId:25,name:'Synthetic hull',published:true,techLevel:1,variant:'standard'},
      {id:101,name:'Synthetic blueprint',groupId:99,published:true},{id:34,groupId:18,published:true,name:'Synthetic material'}]),
    blueprints:wrap([{id:101,manufacturing:{products:[{typeId:1,quantity:1}],materials:[{typeId:34,quantity:31}],skills:[],timeSeconds:600}}])}};
}
function plan(){return {version:1,blueprintTypeId:101,productTypeId:1,blueprints:[{id:'original',kind:'bpo',mePercent:0,tePercent:0}],
  jobs:[{id:'job',blueprintId:'original',runs:1}],profile:{id:'synthetic',materialMultiplierBps:10000,timeMultiplierBps:10000},skills:[],slotCount:1};}
const order=(typeId,isBuy,extra={})=>({order_id:typeId*10+(isBuy?2:1),type_id:typeId,location_id:station.id,system_id:station.systemId,
  volume_total:100,volume_remain:100,min_volume:1,price:isBuy?1.5:2,is_buy_order:isBuy,range:'station',duration:90,issued:'2026-12-02T12:00:00Z',...extra});
function book(typeId=34){const query={regionId:station.regionId,typeId,orderType:'all',tenant:'tranquility',compatibilityDate:'2026-11-19',language:'en'};
  return {version:1,query,pages:[{query:{...query,page:1},pageCount:1,orders:[order(typeId,false),order(typeId,true)],bodyRetrievedAt:FETCHED,
    validationStartedAt:OBS,validatedAt:FETCHED,lastModifiedAt:OBS,expiresAt:UNTIL,etag:'"synthetic-'+typeId+'"',bodySha256:'a'.repeat(64),responseCompatibilityDate:'2020-01-01'}]};}
function envelope(id,b,owned=false){return {id,kind:'market-orders',book:b,scenario:{station:{...station},repackaged:true,charges:null},
  ...(owned?{transport:{from:'stock',to:saleSite}}:{})};}
const declared=(id,subject,basis,quantity,unitCents,site='factory')=>({id,kind:'declared',subject,basis,quantity,unitCents,site,observedAt:OBS,validUntil:UNTIL});
function fixture(){
  const s=snapshot(),p=plan(),b=book();
  const c={version:2,moneyUnit:'ISK-cent',contextKey:marketLotCostContext(s,p),asOf:ASOF,manufacturingSite:'factory',
    materials:[{typeId:34,ownedQuantity:10,inventorySite:'stock',purchase:envelope('purchase-34',b),opportunity:envelope('owned-34',b,true)}],
    blueprints:[{id:'original',origin:'owned',inventorySite:'stock',value:declared('bp','blueprint:original','net-sale',1,50000,saleSite)}],
    jobFees:[{id:'job',quote:declared('fee','job:job','installation',1,100)}],
    logistics:{routes:[{from:'stock',to:'factory'},{from:saleSite,to:'factory'}],quote:declared('haul','logistics:lot','logistics',1,200)}};
  return {s,p,c};
}
const evaluate=f=>valueIndustrialMarketLot(f.s,f.p,f.c),codes=r=>r.issues.map(issue=>issue.code);
function approve(f,amounts={}){
  const preview=evaluate(f);
  for(const row of preview.marketEvidence){
    const material=f.c.materials.find(item=>'material:'+item.typeId===row.subject),q=row.basis==='acquisition'?material.purchase:material.opportunity;
    q.allocationKey=row.expectedAllocationKey;
    if(row.valuation)q.scenario.charges={id:q.id+'-charges',contextKey:row.valuation.chargeContextKey,feesCents:0,alternativeTransportCents:0,
      observedAt:OBS,validUntil:UNTIL,...amounts[q.id]};
  }
  return f;
}
const ready=edit=>{const f=fixture();edit?.(f);return approve(f);};
const reject=(fn,code)=>assert.throws(fn,error=>error instanceof LotCostError&&error.code===code);
const freeze=v=>{if(v&&typeof v==='object'){Object.freeze(v);Object.values(v).forEach(freeze);}return v;};

test('v2 recomputes market material quantities while preserving economic, cash and capital separation',()=>{
  const result=evaluate(ready());assert.equal(result.version,2);assert.equal(result.status,'estimated',JSON.stringify({issues:result.issues,physical:result.physical}));assert.equal(result.policy,'market-materials-upfront-v2');
  assert.deepEqual(result.totals,{economicCostCents:6000,cashOutlayCents:4500,capitalCommittedCents:56000});
  assert.deepEqual(result.marketEvidence.map(row=>[row.basis,row.quantity]),[['acquisition',21],['net-sale',10]]);
  assert.equal(result.materials[0].purchaseCents,4200);assert.equal(result.materials[0].opportunityCents,1500);
  assert.equal(result.evidence.filter(row=>row.kind==='market-orders').length,2);
  assert.ok(result.evidence.filter(row=>row.kind==='market-orders').every(row=>row.accepted));
  assert.equal(result.marketEvidence[0].valuation.quote.kind,'esi-orders-with-declared-charges');
});

test('v2 keeps exact per-unit costs for multiple runs and multiple outputs per run',()=>{
  const f=fixture();f.s.tables.blueprints.rows[0].manufacturing.products[0].quantity=3;f.p.jobs[0].runs=2;
  f.c.contextKey=marketLotCostContext(f.s,f.p);approve(f,{'purchase-34':{feesCents:1}});
  const result=evaluate(f);
  assert.equal(result.status,'estimated');assert.equal(result.physical.totals.units,6);
  assert.deepEqual(result.perUnit,{
    economicCost:{numeratorCents:12201,denominatorUnits:6},
    cashOutlay:{numeratorCents:10701,denominatorUnits:6},
    capitalCommitted:{numeratorCents:62201,denominatorUnits:6}
  });
});

test('per-unit cash remains independent of unresolved opportunity value and stale contexts',()=>{
  const f=ready();f.c.materials[0].opportunity.scenario.charges.feesCents=null;
  assert.deepEqual(evaluate(f).perUnit,{economicCost:null,cashOutlay:{numeratorCents:4500,denominatorUnits:1},capitalCommitted:null});
  f.p.jobs[0].runs=2;
  assert.deepEqual(evaluate(f).perUnit,{economicCost:null,cashOutlay:null,capitalCommitted:null});
  f.p.jobs[0].runs=null;f.c.contextKey=marketLotCostContext(f.s,f.p);
  assert.deepEqual(evaluate(f).perUnit,{economicCost:null,cashOutlay:null,capitalCommitted:null});
});

test('a preview exposes exact charge and allocation contexts without accepting an unconfirmed amount',()=>{
  const result=evaluate(fixture());assert.equal(result.status,'incomplete');assert.equal(result.totals.economicCostCents,null);
  for(const row of result.marketEvidence){assert.ok(row.expectedAllocationKey);assert.ok(row.valuation.chargeContextKey);assert.notEqual(row.valuation.grossCents,null);}
  assert.ok(codes(result).includes('market_allocation_mismatch'));assert.ok(codes(result).includes('incomplete_market_quote'));
});

test('legacy v1 remains a separate entry point and does not accept the v2 format or market envelopes',()=>{
  const f=fixture();reject(()=>valueIndustrialLot(f.s,f.p,f.c),'unsupported_version');
  f.c.version=1;f.c.contextKey=lotCostContext(f.s,f.p);reject(()=>valueIndustrialLot(f.s,f.p,f.c),'unsupported_quote_kind');
  reject(()=>valueIndustrialMarketLot(f.s,f.p,f.c),'unsupported_version');
  assert.notEqual(lotCostContext(f.s,f.p),marketLotCostContext(f.s,f.p));
});

test('all-declared v2 valuations retain v1 arithmetic without changing declared evidence kinds',()=>{
  const f=fixture();f.c.materials[0].purchase=declared('purchase-34','material:34','acquisition',21,200,saleSite);
  f.c.materials[0].opportunity=declared('owned-34','material:34','net-sale',10,150,saleSite);
  const second=evaluate(f),old=structuredClone(f.c);old.version=1;old.contextKey=lotCostContext(f.s,f.p);
  const first=valueIndustrialLot(f.s,f.p,old);assert.deepEqual(second.totals,first.totals);assert.deepEqual(second.evidence,first.evidence);
  assert.deepEqual(second.marketEvidence,[]);assert.equal(first.marketEvidence,undefined);assert.equal(Object.hasOwn(first,'perUnit'),false);
});

test('declared and market material sources can be mixed explicitly without a fallback on failed markets',()=>{
  const f=ready(f=>{f.c.materials[0].opportunity=declared('owned-34','material:34','net-sale',10,150,saleSite);});
  assert.equal(evaluate(f).status,'estimated');assert.equal(evaluate(f).marketEvidence.length,1);
  f.c.materials[0].purchase.book.pages[0].orders=[];const result=evaluate(f);
  assert.equal(result.materials[0].purchaseCents,null);assert.equal(result.materials[0].opportunityCents,1500);assert.equal(result.totals.cashOutlayCents,null);
});

test('owned stock is valued at net opportunity, including explicit selling and alternative transport charges',()=>{
  const f=fixture();approve(f,{'owned-34':{feesCents:100,alternativeTransportCents:50}});const result=evaluate(f);
  assert.equal(result.materials[0].opportunityCents,1350);assert.deepEqual(result.totals,{economicCostCents:5850,cashOutlayCents:4500,capitalCommittedCents:55850});
});

test('acquisition fees enter cash/economic/capital once while production logistics remains a separate contribution',()=>{
  const f=fixture();approve(f,{'purchase-34':{feesCents:75}});const result=evaluate(f);
  assert.equal(result.materials[0].purchaseCents,4275);assert.equal(result.logistics.cashOutlayCents,200);
  assert.deepEqual(result.totals,{economicCostCents:6075,cashOutlayCents:4575,capitalCommittedCents:56075});
});

test('negative net sale proceeds remain visible but cannot become free stock or negative committed capital',()=>{
  const f=fixture();approve(f,{'owned-34':{feesCents:1600}});const result=evaluate(f),entry=result.marketEvidence.find(row=>row.basis==='net-sale');
  assert.equal(entry.valuation.totalCents,-100);assert.ok(codes(result).includes('negative_market_opportunity'));
  assert.equal(result.materials[0].opportunityCents,null);assert.equal(result.totals.economicCostCents,null);assert.equal(result.totals.capitalCommittedCents,null);
  assert.equal(result.totals.cashOutlayCents,4500);assert.equal(result.evidence.find(row=>row.id==='owned-34').evaluatedTotalCents,-100);
});

test('explicit computed zero net proceeds differ from omitting fees or assuming owned materials are free',()=>{
  const f=fixture();approve(f,{'owned-34':{feesCents:1500}});assert.equal(evaluate(f).materials[0].opportunityCents,0);
  f.c.materials[0].opportunity.scenario.charges.feesCents=null;assert.equal(evaluate(f).materials[0].opportunityCents,null);
});

test('missing owned balance never means purchase everything and does not evaluate unused candidate books',()=>{
  const f=fixture();f.c.materials[0].ownedQuantity=null;const result=evaluate(f);assert.ok(codes(result).includes('unknown_owned_quantity'));
  assert.equal(result.materials[0].ownedQuantityUsed,null);assert.equal(result.materials[0].purchaseQuantity,null);assert.deepEqual(result.marketEvidence,[]);
  assert.equal(result.totals.cashOutlayCents,null);
});

test('known zero owned stock needs only acquisition; surplus stock exposes only the used quantity',()=>{
  const none=ready(f=>{f.c.materials[0].ownedQuantity=0;f.c.materials[0].opportunity=null;});
  assert.equal(evaluate(none).marketEvidence.length,1);assert.equal(evaluate(none).materials[0].opportunityCents,0);
  const owned=ready(f=>{f.c.materials[0].ownedQuantity=80;f.c.materials[0].purchase=null;});const result=evaluate(owned);
  assert.equal(result.marketEvidence.length,1);assert.equal(result.materials[0].ownedQuantityUsed,31);assert.equal(result.materials[0].purchaseCents,0);
  const allocation=JSON.parse(result.marketEvidence[0].expectedAllocationKey).allocation;assert.equal(allocation.ownedQuantityUsed,31);
  assert.equal(Object.hasOwn(allocation,'ownedQuantity'),false);assert.equal(Object.hasOwn(result.materials[0],'ownedQuantity'),false);
});

test('quantity-specific fees cannot be prorated after changing the owned/purchase split',()=>{
  const f=ready();f.c.materials[0].ownedQuantity=11;const result=evaluate(f);
  assert.ok(codes(result).includes('market_allocation_mismatch'));assert.equal(result.materials[0].purchaseCents,null);
  assert.deepEqual(result.marketEvidence.map(row=>row.quantity),[20,11]);
  assert.ok(result.marketEvidence.every(row=>row.valuation.issues.some(issue=>issue.code==='charge_context_mismatch')));
});

test('changing a used inventory origin invalidates the allocation even when prices and quantities do not change',()=>{
  const f=ready();f.c.materials[0].inventorySite='new-stock';const result=evaluate(f);
  assert.ok(codes(result).includes('market_allocation_mismatch'));assert.ok(codes(result).includes('market_transport_mismatch'));
  assert.equal(result.materials[0].opportunityCents,null);
});

test('unknown and uncovered alternative-sale transport cannot produce accepted opportunity costs',()=>{
  for(const transport of [null,{from:null,to:saleSite},{from:'stock',to:'wrong-sale'}]){
    const f=ready(f=>{f.c.materials[0].opportunity.transport=transport;});const result=evaluate(f);
    assert.equal(result.materials[0].opportunityCents,null);assert.ok(codes(result).some(code=>['unknown_market_transport','market_transport_mismatch'].includes(code)));
  }
  const f=ready(f=>{f.c.materials[0].inventorySite=null;});assert.ok(codes(evaluate(f)).includes('unknown_market_origin'));
});

test('same-site opportunity transport requires explicit zero and preserves independent purchase cash',()=>{
  const f=fixture(),row=f.c.materials[0];row.inventorySite=saleSite;row.opportunity.transport.from=saleSite;
  approve(f,{'owned-34':{alternativeTransportCents:50}});
  const result=evaluate(f),entry=result.evidence.find(q=>q.id==='owned-34');
  assert.ok(codes(result).includes('market_transport_mismatch'));assert.equal(entry.accepted,false);
  assert.equal(entry.evaluatedTotalCents,1450);assert.equal(result.materials[0].opportunityCents,null);
  assert.equal(result.totals.cashOutlayCents,4500);assert.equal(result.logistics.cashOutlayCents,200);
  row.opportunity.scenario.charges.alternativeTransportCents=null;assert.equal(evaluate(f).status,'incomplete');
  row.opportunity.scenario.charges.alternativeTransportCents=0;assert.equal(evaluate(f).status,'estimated');
});

test('acquisition cannot take alternative-sale route declarations or bypass production-origin coverage',()=>{
  const f=fixture();f.c.materials[0].purchase.transport={from:saleSite,to:'factory'};reject(()=>evaluate(f),'unsupported_market_transport');
  const g=ready();g.c.logistics.routes=[{from:'stock',to:'factory'}];const result=evaluate(g);
  assert.equal(result.materials[0].purchaseCents,4200);assert.equal(result.logistics.economicCostCents,null);assert.ok(codes(result).includes('uncovered_logistics_origin'));
});

test('expiry is checked at the financial asOf, not at a caller-provided older quote instant',()=>{
  const f=ready();f.c.asOf=UNTIL;const result=evaluate(f);assert.equal(result.materials[0].purchaseCents,null);
  assert.ok(result.marketEvidence.every(row=>row.valuation.issues.some(issue=>issue.code==='expired_book')));
  assert.ok(codes(result).includes('market_allocation_mismatch'));
});

test('caller-supplied quantity/time/basis overrides and forged terminal quote totals reject',()=>{
  for(const [key,value] of [['quantity',1],['asOf',OBS],['basis','net-sale'],['version',1]]){
    const f=fixture();f.c.materials[0].purchase.scenario[key]=value;reject(()=>evaluate(f),'invalid_cost_input');
  }
  for(const patch of [{totalCents:1},{kind:'esi-orders-with-declared-charges',totalCents:1},{kind:'declared',book:book()}]){
    const f=fixture();Object.assign(f.c.materials[0].purchase,patch);assert.throws(()=>evaluate(f),LotCostError);
  }
});

test('missing books/scenarios/evidence IDs remain unresolved observations rather than invented prices',()=>{
  for(const [field,value] of [['book',null],['scenario',null],['id',null]]){
    const f=ready(f=>{f.c.materials[0].purchase[field]=value;});const result=evaluate(f);
    assert.equal(result.materials[0].purchaseCents,null);assert.equal(result.totals.cashOutlayCents,null);
  }
});

test('missing market inputs leave a rejected ledger entry linked to the unresolved role',()=>{
  for(const field of ['book','scenario']){
    const f=ready();f.c.materials[0].opportunity[field]=null;const result=evaluate(f);
    const entry=result.evidence.find(row=>row.id==='owned-34');
    assert.equal(entry.accepted,false);assert.equal(entry.marketEvidenceId,'owned-34');
    assert.equal(entry.totalCents,null);assert.equal(entry.evaluatedTotalCents,null);
    assert.equal(result.marketEvidence.find(row=>row.id===entry.marketEvidenceId).valuation,null);
    assert.equal(result.totals.cashOutlayCents,4500);
  }
});

test('a wrong material type stays visible in source evidence but cannot value another bill item',()=>{
  const f=ready(f=>{f.c.materials[0].purchase.book=book(35);});const result=evaluate(f);
  assert.ok(codes(result).includes('market_type_mismatch'));assert.equal(result.materials[0].purchaseCents,null);
  assert.equal(result.marketEvidence[0].valuation.source.query.typeId,35);
});

test('partial, missing-page or mixed-generation books cannot become complete financial inputs',()=>{
  for(const edit of [b=>b.pages[0].orders[0].volume_remain=2,b=>b.pages[0].pageCount=2,b=>b.pages[0].lastModifiedAt=null]){
    const f=ready(f=>{f.c.materials[0].purchase.book=book();edit(f.c.materials[0].purchase.book);});const result=evaluate(f);
    assert.equal(result.materials[0].purchaseCents,null);assert.ok(codes(result).includes('incomplete_market_quote'));
  }
});

test('only relevant unknown bids block the owned-stock opportunity value without affecting purchases',()=>{
  for(const price of [1.49,1.5,1.51]){
    const f=ready(f=>f.c.materials[0].opportunity.book.pages[0].orders.push(order(34,true,{
      order_id:343,price,range:'1',location_id:60000002,system_id:30000002})));
    const result=evaluate(f),covered=price<1.5;
    assert.equal(result.status,covered?'estimated':'incomplete');
    assert.equal(result.materials[0].opportunityCents,covered?1500:null);
    assert.equal(result.materials[0].purchaseCents,4200);assert.equal(result.totals.cashOutlayCents,4500);
    assert.equal(result.totals.economicCostCents,covered?6000:null);
    const opportunity=result.marketEvidence.find(row=>row.basis==='net-sale');
    assert.equal(codes(opportunity.valuation).includes('unknown_order_range'),!covered);
    assert.equal(codes(result).includes('incomplete_market_quote'),!covered);
  }
});

test('v2 keeps independent fees and blueprint evidence without a known material bill',()=>{
  const f=fixture();f.p.blueprints[0].mePercent=null;f.c.contextKey=marketLotCostContext(f.s,f.p);
  const result=evaluate(f);assert.equal(result.status,'incomplete');assert.equal(result.marketEvidence.length,0);
  assert.equal(result.blueprints[0].retainedValueCents,50000);assert.equal(result.jobFees[0].economicCostCents,100);
  assert.equal(result.perUnit.economicCost,null);assert.equal(result.totals.cashOutlayCents,null);
  f.c.jobFees.push({id:'unrelated'});reject(()=>evaluate(f),'unexpected_job_fee');
});

test('unresolved buy-order range or minimum volume cannot become a usable owned-material value',()=>{
  for(const change of [{range:'1',system_id:30000002,location_id:60000002},{min_volume:20}]){
    const f=ready(f=>{f.c.materials[0].opportunity.book=book();Object.assign(f.c.materials[0].opportunity.book.pages[0].orders[1],change);});
    assert.equal(evaluate(f).materials[0].opportunityCents,null);
  }
});

test('a changed physical source or job plan rejects all reuse before any market evidence is evaluated',()=>{
  for(const edit of [f=>f.p.jobs[0].runs=2,f=>f.s.tables.types.version='new-source']){
    const f=ready();edit(f);const result=evaluate(f);assert.ok(codes(result).includes('cost_context_mismatch'));assert.deepEqual(result.marketEvidence,[]);
    assert.ok(Object.values(result.totals).every(value=>value===null));
  }
});

test('changing manufacture location requires new allocation confirmation and matching declared logistics',()=>{
  const f=ready();f.c.manufacturingSite='other-factory';const result=evaluate(f);assert.ok(codes(result).includes('market_allocation_mismatch'));
  assert.equal(result.materials[0].purchaseCents,null);assert.equal(result.logistics.economicCostCents,null);
});

test('market evidence is limited to material roles; blueprints, installation and lot logistics stay declared',()=>{
  for(const edit of [f=>f.c.blueprints[0].value=envelope('not-bp',book()),f=>f.c.jobFees[0].quote=envelope('not-job',book()),
    f=>f.c.logistics.quote=envelope('not-haul',book())]){const f=fixture();edit(f);reject(()=>evaluate(f),'unsupported_market_subject');}
  const f=fixture();f.c.rates={alpha:0};reject(()=>evaluate(f),'invalid_cost_input');
});

test('duplicate ledger IDs and overlapping used order IDs cannot disguise double use of observed depth',()=>{
  const f=fixture();f.c.materials[0].opportunity.id=f.c.materials[0].purchase.id;reject(()=>evaluate(f),'duplicate_quote_id');
  const g=fixture();g.s.tables.types.rows.push({id:35,name:'Second material',groupId:18,published:true});g.s.tables.blueprints.rows[0].manufacturing.materials.push({typeId:35,quantity:1});
  const second=book(35);second.pages[0].orders[0].order_id=341;g.c.materials.push({typeId:35,ownedQuantity:0,purchase:envelope('purchase-35',second)});
  g.c.contextKey=marketLotCostContext(g.s,g.p);approve(g);const result=evaluate(g);
  assert.ok(codes(result).includes('overlapping_market_depth'));assert.equal(result.materials[1].purchaseCents,null);
});

test('BPO and partial-copy valuation rules remain independent of market material funding',()=>{
  const f=ready(f=>{f.c.blueprints[0].origin='purchase';f.c.blueprints[0].value.basis='acquisition';f.c.blueprints[0].value.site=saleSite;});
  assert.deepEqual(evaluate(f).totals,{economicCostCents:6000,cashOutlayCents:54500,capitalCommittedCents:56000});
  const g=ready(f=>{f.p.blueprints[0].kind='bpc';f.p.blueprints[0].runsRemaining=3;f.c.contextKey=marketLotCostContext(f.s,f.p);});
  assert.equal(evaluate(g).totals.economicCostCents,null);assert.equal(evaluate(g).totals.cashOutlayCents,4500);
});

test('unsupported/incomplete physical plans remain so even with otherwise complete market data',()=>{
  const f=fixture();f.s.tables.groups.rows[0].shipClass='capital';f.c.contextKey=marketLotCostContext(f.s,f.p);
  const result=evaluate(f);assert.equal(result.status,'unsupported');assert.deepEqual(result.marketEvidence,[]);
  const g=ready(f=>{f.s.tables.blueprints.rows[0].manufacturing.timeSeconds=null;f.c.contextKey=marketLotCostContext(f.s,f.p);});
  assert.equal(evaluate(g).status,'incomplete');assert.ok(codes(evaluate(g)).includes('physical_plan_incomplete'));
});

test('the bridge bounds aggregate quote work instead of multiplying per-book limits across many materials',()=>{
  const f=fixture();f.s.tables.blueprints.rows[0].manufacturing.materials=[];f.c.materials=[];
  for(let id=34;id<85;id++){
    if(id!==34)f.s.tables.types.rows.push({id,name:'Synthetic material '+id,groupId:18,published:true});
    f.s.tables.blueprints.rows[0].manufacturing.materials.push({typeId:id,quantity:2});
    f.c.materials.push({typeId:id,ownedQuantity:1,inventorySite:'stock',purchase:envelope('purchase-'+id,book(id)),opportunity:envelope('owned-'+id,book(id),true)});
  }
  f.c.contextKey=marketLotCostContext(f.s,f.p);reject(()=>evaluate(f),'market_work_limit');
  for(const row of f.c.materials){row.purchase.book=null;row.opportunity.scenario=null;}
  reject(()=>evaluate(f),'market_work_limit');
});

test('unsafe source-money arithmetic fails rather than returning a rounded or infinite financial amount',()=>{
  const f=fixture();f.c.materials[0].purchase.book.pages[0].orders[0].price=90071992547409.9;
  assert.throws(()=>evaluate(f),error=>error.code==='unsafe_money');
});

test('valuation preserves frozen inputs, JSON-safe evidence and independent acquisition/opportunity sources',()=>{
  const f=ready(),before=JSON.stringify(f);freeze(f);const result=evaluate(f);assert.equal(JSON.stringify(f),before);
  assert.deepEqual(JSON.parse(JSON.stringify(result)),result);assert.notEqual(result.marketEvidence[0].valuation,result.marketEvidence[1].valuation);
  for(const key of ['profit','margin','ranking','wallet','session'])assert.equal(Object.hasOwn(result,key),false);
});

test('a collected packet reaches financial valuation without promoting a supplied terminal estimate',async t=>{
  const root=await mkdtemp(join(tmpdir(),'eve-market-costs-test-'));
  t.after(async()=>{assert.equal(dirname(resolve(root)),resolve(tmpdir()));assert.ok(basename(root).startsWith('eve-market-costs-test-'));await rm(root,{recursive:true,force:true});});
  const packet=book(),b=packet.pages[0],body=JSON.stringify(b.orders);
  const collected=await collectIndustrialOrders({cacheDir:root,selection:{regionId:station.regionId,typeId:34,orderType:'all'},now:()=>new Date(FETCHED),
    fetchImpl:async()=>new Response(body,{headers:{'content-type':'application/json','date':new Date(FETCHED).toUTCString(),'last-modified':new Date(OBS).toUTCString(),
      expires:new Date(UNTIL).toUTCString(),etag:'"synthetic"','x-pages':'1','x-compatibility-date':'2020-01-01'}})});
  assert.equal(collected.status,'collected');const f=fixture();f.c.materials[0].purchase.book=collected.packet;f.c.materials[0].opportunity.book=collected.packet;approve(f);
  assert.equal(evaluate(f).status,'estimated');assert.deepEqual(evaluate(f).totals,{economicCostCents:6000,cashOutlayCents:4500,capitalCommittedCents:56000});
});

test('the v2 valuation runs in a neutral ES2020 bundle with JSON transport and no network/clock globals',async()=>{
  const f=ready(),bundle=await build({entryPoints:[fileURLToPath(new URL('../industrial-costs.js',import.meta.url))],bundle:true,platform:'neutral',target:'es2020',format:'iife',globalName:'Costs',write:false});
  const ctx={payload:JSON.stringify(f)};
  runInNewContext('Date.now=()=>{throw Error("No clock");}; Array.prototype.at=undefined;\n'+bundle.outputFiles[0].text+
    '\nconst input=JSON.parse(payload);output=JSON.stringify(Costs.valueIndustrialMarketLot(input.s,input.p,input.c));',ctx,{timeout:3000});
  assert.deepEqual(JSON.parse(ctx.output),evaluate(f));
});

test('changing the stock origin requires fresh freight confirmation even after reallocating',()=>{
  const f=approve(fixture(),{'owned-34':{alternativeTransportCents:300}}),row=f.c.materials[0];
  row.inventorySite='other-stock';row.opportunity.transport.from='other-stock';
  f.c.logistics.routes.push({from:'other-stock',to:'factory'});
  for(const role of evaluate(f).marketEvidence)
    row[role.basis==='acquisition'?'purchase':'opportunity'].allocationKey=role.expectedAllocationKey;
  const stale=evaluate(f),owned=stale.marketEvidence.find(r=>r.basis==='net-sale');
  assert.ok(owned.valuation.issues.some(issue=>issue.code==='charge_context_mismatch'));
  assert.equal(stale.materials[0].opportunityCents,null);
  row.opportunity.scenario.charges.contextKey=owned.valuation.chargeContextKey;
  assert.equal(evaluate(f).materials[0].opportunityCents,1200);
});

test('purchase and opportunity share one book budget per material while distinct packets remain bounded',()=>{
  const f=fixture();
  f.s.tables.types.rows.push({id:35,groupId:18,name:'Other',published:true});
  f.s.tables.blueprints.rows[0].manufacturing.materials.push({typeId:35,quantity:31});
  f.c.contextKey=marketLotCostContext(f.s,f.p);
  f.c.materials=[34,35].map(typeId=>{
    const b=book(typeId);
    b.pages[0].orders=Array.from({length:5100},(_,i)=>order(typeId,i%2===0,{order_id:typeId*10000+i}));
    return {typeId,ownedQuantity:10,inventorySite:'stock',purchase:envelope('purchase-'+typeId,b),opportunity:envelope('owned-'+typeId,b,true)};
  });
  assert.equal(evaluate(approve(f)).status,'estimated');
  for(const row of f.c.materials)row.opportunity.book=structuredClone(row.purchase.book);
  reject(()=>evaluate(f),'market_work_limit');
});
