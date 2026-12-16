import test from 'node:test';
import assert from 'node:assert/strict';
import {runInNewContext} from 'node:vm';
import {fileURLToPath} from 'node:url';
import {build} from 'esbuild';
import {marketLotCostContext,valueIndustrialMarketLot,LotCostError} from '../industrial-costs.js';
import {IndustrialMarketError} from '../industrial-market.js';
import {estimateIndustrialSale,industrialSaleContext,IndustrialSaleError} from '../industrial-sales.js';

// Synthetic recipes, orders and explicit final charges, not current prices or a client-approved financial lot.
const OBS='2026-12-03T12:00:00.000Z',FETCHED='2026-12-03T12:01:00.000Z',ASOF='2026-12-03T12:02:00.000Z',UNTIL='2026-12-03T12:05:00.000Z';
const station={id:60000001,systemId:30000001,regionId:10000001,kind:'npc-station'},saleSite='station-60000001';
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
const declared=(id,subject,basis,quantity,unitCents,site='factory')=>({id,kind:'declared',subject,basis,quantity,unitCents,site,observedAt:OBS,validUntil:UNTIL});
function book(typeId=1){const query={regionId:station.regionId,typeId,orderType:'all',tenant:'tranquility',compatibilityDate:'2026-11-19',language:'en'};
  const order=(isBuy,price)=>({order_id:typeId*10+(isBuy?2:1),type_id:typeId,location_id:station.id,system_id:station.systemId,
    volume_total:100,volume_remain:100,min_volume:1,price,is_buy_order:isBuy,range:'station',duration:90,issued:'2026-12-02T12:00:00Z'});
  return {version:1,query,pages:[{query:{...query,page:1},pageCount:1,orders:[order(true,typeId===1?100:1.5),order(false,typeId===1?120:2)],
    bodyRetrievedAt:FETCHED,validationStartedAt:OBS,validatedAt:FETCHED,lastModifiedAt:OBS,expiresAt:UNTIL,etag:'"synthetic-'+typeId+'"',
    bodySha256:'a'.repeat(64),responseCompatibilityDate:'2020-01-01'}]};}
function fixture(){
  const s=snapshot(),p=plan(),c={version:2,moneyUnit:'ISK-cent',asOf:ASOF,manufacturingSite:'factory',
    materials:[{typeId:34,ownedQuantity:10,inventorySite:'stock',purchase:declared('buy','material:34','acquisition',21,200,saleSite),
      opportunity:declared('owned','material:34','net-sale',10,150,saleSite)}],
    blueprints:[{id:'original',origin:'owned',inventorySite:'stock',value:declared('bp','blueprint:original','net-sale',1,50000,saleSite)}],
    jobFees:[{id:'job',quote:declared('fee','job:job','installation',1,100)}],
    logistics:{routes:[{from:'stock',to:'factory'},{from:saleSite,to:'factory'}],quote:declared('haul','logistics:lot','logistics',1,200)}};
  c.contextKey=marketLotCostContext(s,p);
  return {s,p,c,sale:{version:1,moneyUnit:'ISK-cent',mode:'immediate-projection',id:'sale',book:book(),
    scenario:{station:{...station},repackaged:true,charges:null},transport:{from:'factory',to:saleSite}}};
}
const evaluate=f=>estimateIndustrialSale(f.s,f.p,f.c,f.sale),codes=result=>result.issues.map(row=>row.code);
function approve(f,charges={}){
  f.sale.contextKey=industrialSaleContext(f.s,f.p,f.c);const preview=evaluate(f);
  if(preview.sale.market)f.sale.scenario.charges={id:'sale-charges',contextKey:preview.sale.market.chargeContextKey,
    feesCents:500,alternativeTransportCents:300,observedAt:OBS,validUntil:UNTIL,...charges};return f;
}
const ready=(edit,charges)=>{const f=fixture();edit?.(f);return approve(f,charges);};
const reject=(fn,code)=>assert.throws(fn,error=>error instanceof IndustrialSaleError&&error.code===code);
const freeze=value=>{if(value&&typeof value==='object'){Object.freeze(value);Object.values(value).forEach(freeze);}return value;};

test('sale estimates keep economic profit, gross-sales margin, cash change and production capital distinct',()=>{
  const result=evaluate(ready());assert.equal(result.status,'estimated',JSON.stringify(result.issues));assert.equal(result.outcome,'profit');
  assert.equal(result.policy,'observed-buy-orders-net-v1');assert.equal(result.mode,'immediate-projection');assert.equal(result.sale.accepted,true);
  assert.deepEqual(result.totals,{grossRevenueCents:10000,saleFeesCents:500,outboundTransportCents:300,netRevenueCents:9200,
    productionEconomicCostCents:6000,totalEconomicCostCents:6800,productionCashOutlayCents:4500,productionCapitalCommittedCents:56000,
    economicProfitCents:3200,netCashChangeCents:4700});
  assert.deepEqual(result.profitMargin,{basis:'economic-profit/gross-revenue',numeratorCents:3200,denominatorCents:10000});
  assert.equal(result.totals.grossRevenueCents-result.totals.totalEconomicCostCents,result.totals.economicProfitCents);
});

test('preview exposes gross depth and the charge binding without inventing zero fees or transport',()=>{
  const f=fixture();f.sale.contextKey=industrialSaleContext(f.s,f.p,f.c);const result=evaluate(f);
  assert.equal(result.status,'incomplete');assert.equal(result.outcome,'unknown');assert.equal(result.totals.grossRevenueCents,10000);
  assert.equal(result.totals.netRevenueCents,null);assert.equal(result.totals.economicProfitCents,null);assert.ok(result.sale.market.chargeContextKey);
  assert.ok(codes(result).includes('unknown_charges'));assert.equal(result.sale.market.quote,null);
});

test('each call recomputes cost inputs instead of trusting an earlier terminal result',()=>{
  const f=ready();f.c.jobFees[0].quote.unitCents=600;const result=evaluate(f);
  assert.equal(result.status,'estimated');assert.equal(result.totals.productionEconomicCostCents,6500);assert.equal(result.totals.economicProfitCents,2700);
  assert.throws(()=>estimateIndustrialSale(f.s,f.p,valueIndustrialMarketLot(f.s,f.p,f.c),f.sale),LotCostError);
});

test('required version and explicit projection mode prevent silently treating a future listing as a fill',()=>{
  for(const [field,value,code] of [['version',2,'unsupported_version'],['moneyUnit','ISK','unsupported_money_unit'],
    ['mode','sell-order','unsupported_sale_mode'],['mode',undefined,'unsupported_sale_mode']]){
    const f=ready();f.sale[field]=value;reject(()=>evaluate(f),code);
  }
  const f=ready();f.c.version=1;assert.throws(()=>evaluate(f),error=>error instanceof LotCostError&&error.code==='unsupported_version');
});

test('caller-supplied quantities, times, roles and terminal totals are rejected',()=>{
  for(const key of ['quantity','typeId','basis','asOf','version','totalCents']){const f=ready();f.sale.scenario[key]=1;reject(()=>evaluate(f),'invalid_sale_input');}
  for(const key of ['totals','revenueCents','costs']){const f=ready();f.sale[key]={};reject(()=>evaluate(f),'invalid_sale_input');}
});

test('product type and output quantity come from the physical recipe and job runs',()=>{
  const f=fixture();f.s.tables.blueprints.rows[0].manufacturing.products[0].quantity=2;f.p.jobs[0].runs=3;
  f.c.materials[0].purchase.quantity=83;f.c.contextKey=marketLotCostContext(f.s,f.p);approve(f);
  const result=evaluate(f);assert.equal(result.status,'estimated',JSON.stringify(result.issues));assert.equal(result.sale.productTypeId,1);
  assert.equal(result.sale.quantity,6);assert.equal(result.sale.market.quantity,6);assert.equal(result.totals.grossRevenueCents,60000);
  assert.equal(result.sale.market.fills[0].quantity,6);
});

test('changing the physical revision requires both cost and sale context confirmation',()=>{
  const f=ready();f.p.jobs[0].runs=2;let result=evaluate(f);assert.ok(codes(result).includes('sale_context_mismatch'));assert.equal(result.sale.market,null);
  f.sale.contextKey=industrialSaleContext(f.s,f.p,f.c);result=evaluate(f);assert.ok(codes(result).includes('unresolved_production'));assert.equal(result.sale.market,null);
  f.c.contextKey=marketLotCostContext(f.s,f.p);f.c.materials[0].purchase.quantity=52;result=evaluate(f);
  assert.ok(codes(result).includes('charge_context_mismatch'));assert.equal(result.totals.netRevenueCents,null);
});

test('a changed manufacturing site invalidates the sale binding and declared outbound coverage',()=>{
  const f=ready();f.c.manufacturingSite='other-factory';let result=evaluate(f);assert.ok(codes(result).includes('sale_context_mismatch'));
  f.sale.contextKey=industrialSaleContext(f.s,f.p,f.c);result=evaluate(f);assert.ok(codes(result).includes('sale_transport_mismatch'));
  assert.equal(result.sale.accepted,false);assert.equal(result.totals.netRevenueCents,null);
});

test('changing valuation time cannot reuse a previously confirmed sale or charge window',()=>{
  const f=ready();f.c.asOf='2026-12-03T12:03:00.000Z';let result=evaluate(f);assert.ok(codes(result).includes('sale_context_mismatch'));
  f.sale.contextKey=industrialSaleContext(f.s,f.p,f.c);result=evaluate(f);assert.ok(codes(result).includes('charge_context_mismatch'));
  assert.equal(result.totals.netRevenueCents,null);
});

test('source and fill changes invalidate the independent final charge binding',()=>{
  for(const change of [f=>f.sale.book.pages[0].bodySha256='b'.repeat(64),f=>f.sale.book.pages[0].orders[0].price=101]){
    const f=ready();change(f);const result=evaluate(f);assert.ok(codes(result).includes('charge_context_mismatch'));assert.equal(result.sale.accepted,false);
  }
});

test('a wrong product book remains visible as rejected evidence without becoming product revenue',()=>{
  const f=ready(f=>f.sale.book=book(34));const result=evaluate(f);assert.ok(codes(result).includes('sale_product_mismatch'));
  assert.notEqual(result.sale.market.grossCents,null);assert.equal(result.totals.grossRevenueCents,null);assert.equal(result.totals.netRevenueCents,null);
});

test('only eligible buy-order depth is sold; displayed sell listings do not establish proceeds',()=>{
  const f=ready();f.sale.book.query.orderType='sell';f.sale.book.pages[0].query.orderType='sell';f.sale.book.pages[0].orders.splice(0,1);
  const result=evaluate(f);assert.ok(codes(result).includes('book_side_mismatch'));assert.equal(result.totals.netRevenueCents,null);
});

test('insufficient full-lot depth does not prorate costs into a profitable partial sale',()=>{
  const f=ready();f.sale.book.pages[0].orders[0].volume_remain=0;const result=evaluate(f);
  assert.ok(codes(result).includes('insufficient_depth'));assert.equal(result.sale.market.depth.shortfallQuantity,1);
  assert.equal(result.totals.grossRevenueCents,null);assert.equal(result.totals.economicProfitCents,null);assert.equal(result.outcome,'unknown');
});

test('missing pages and stale source observations leave revenue unresolved',()=>{
  for(const change of [f=>f.sale.book.pages[0].pageCount=2,f=>f.sale.book.pages[0].expiresAt=ASOF,
    f=>f.sale.book.pages[0].responseCompatibilityDate=null]){
    const f=ready();change(f);const result=evaluate(f);assert.equal(result.status,'incomplete');assert.equal(result.totals.netRevenueCents,null);
    assert.equal(result.totals.economicProfitCents,null);
  }
});

test('expired, unknown and future final charges cannot become net revenue',()=>{
  for(const charges of [{feesCents:null},{alternativeTransportCents:null},{observedAt:UNTIL},{validUntil:ASOF}]){
    const result=evaluate(ready(undefined,charges));assert.equal(result.status,'incomplete');assert.equal(result.totals.netRevenueCents,null);
    assert.equal(result.totals.grossRevenueCents,10000);
  }
});

test('production-to-sale transport must cover both declared endpoints even at one station',()=>{
  for(const transport of [null,{from:null,to:saleSite},{from:'stock',to:saleSite},{from:'factory',to:'other-site'}]){
    const f=ready();f.sale.transport=transport;const result=evaluate(f);assert.equal(result.sale.accepted,false);assert.equal(result.totals.netRevenueCents,null);
  }
  const f=fixture();f.c.manufacturingSite=saleSite;f.c.jobFees[0].quote.site=saleSite;f.c.logistics.quote.site=saleSite;
  f.c.logistics.routes=[{from:'stock',to:saleSite}];f.sale.transport={from:saleSite,to:saleSite};approve(f,{alternativeTransportCents:0});
  assert.equal(evaluate(f).status,'estimated');f.sale.transport=null;assert.equal(evaluate(f).sale.accepted,false);
});

test('same-station sale requires an explicitly zero outbound charge',()=>{
  const f=fixture();f.c.manufacturingSite=saleSite;f.c.jobFees[0].quote.site=saleSite;f.c.logistics.quote.site=saleSite;
  f.c.logistics.routes=[{from:'stock',to:saleSite}];f.sale.transport={from:saleSite,to:saleSite};
  for(const amount of [300,null]){
    const result=evaluate(approve(f,{alternativeTransportCents:amount}));
    assert.equal(result.sale.accepted,false);assert.equal(result.outcome,'unknown');assert.equal(result.totals.grossRevenueCents,10000);
    assert.equal(result.totals.netRevenueCents,null);assert.equal(result.totals.economicProfitCents,null);assert.equal(result.totals.netCashChangeCents,null);
    assert.ok(codes(result).includes(amount===null?'unknown_charge_input':'sale_transport_mismatch'));
  }
  const result=evaluate(approve(f,{alternativeTransportCents:0}));
  assert.equal(result.status,'estimated');assert.equal(result.totals.netRevenueCents,9500);
});

test('per-unit projections preserve signed cents over all produced units across runs',()=>{
  const f=ready(f=>{
    f.s.tables.blueprints.rows[0].manufacturing.products[0].quantity=2;f.p.jobs[0].runs=3;
    f.c.materials[0].purchase.quantity=83;f.c.contextKey=marketLotCostContext(f.s,f.p);
    f.sale.book.pages[0].orders[0].price=25;
  },{feesCents:501});
  const result=evaluate(f),ratio=numeratorCents=>({numeratorCents,denominatorUnits:6});
  assert.equal(result.outcome,'loss');
  assert.deepEqual(result.perUnit,{grossRevenue:ratio(15000),saleFees:ratio(501),outboundTransport:ratio(300),netRevenue:ratio(14199),
    totalEconomicCost:ratio(19201),economicProfit:ratio(-4201),netCashChange:ratio(-2701)});
  f.c.jobFees[0].quote=null;const incomplete=evaluate(f);
  assert.deepEqual(incomplete.perUnit.netRevenue,ratio(14199));assert.equal(incomplete.perUnit.economicProfit,null);
  f.sale.book.pages[0].orders[0].volume_remain=3;const partial=evaluate(f);
  assert.deepEqual(partial.sale.market.fillsVwap,{numeratorCents:7500,denominatorUnits:3});
  assert.equal(partial.perUnit.grossRevenue,null);assert.equal(partial.perUnit.netRevenue,null);
});

test('quote expiry at or before projected completion is visible without changing valuation-time proceeds',()=>{
  for(const [seconds,expires] of [[179,false],[180,true],[181,true]]){
    const f=ready(f=>{f.s.tables.blueprints.rows[0].manufacturing.timeSeconds=seconds;f.c.contextKey=marketLotCostContext(f.s,f.p);});
    const result=evaluate(f);assert.equal(result.sale.quoteExpiresByCompletion,expires);assert.equal(result.status,'estimated');
    assert.equal(result.totals.netRevenueCents,9200);
    f.sale.scenario.charges.validUntil='2026-12-03T12:03:00.000Z';assert.equal(evaluate(f).sale.quoteExpiresByCompletion,true);
    f.sale.scenario.charges=null;assert.equal(evaluate(f).sale.quoteExpiresByCompletion,null);
  }
});

test('a missing material book still reserves its evidence ID against the sale',()=>{
  const f=marketMaterials(fixture());f.c.materials[0].purchase.book=null;approve(f);f.sale.id='buy';
  reject(()=>evaluate(f),'duplicate_evidence_id');
});

test('remote bids below the full sale price leave profit intact while ties and better bids block it',()=>{
  for(const price of [99.99,100,100.01]){
    const f=ready(f=>{
      const orders=f.sale.book.pages[0].orders;
      orders.push({...orders[0],order_id:123,price,range:'1',location_id:60000002,system_id:30000002});
    });
    const result=evaluate(f),covered=price<100;
    assert.equal(result.sale.accepted,covered);assert.equal(codes(result).includes('unknown_order_range'),!covered);
    assert.equal(result.totals.netRevenueCents,covered?9200:null);assert.equal(result.totals.economicProfitCents,covered?3200:null);
    assert.equal(result.outcome,covered?'profit':'unknown');
  }
});

test('sale transport and fees are deducted exactly once and do not change production capital',()=>{
  const result=evaluate(ready(undefined,{feesCents:700,alternativeTransportCents:900}));assert.equal(result.totals.netRevenueCents,8400);
  assert.equal(result.totals.totalEconomicCostCents,7600);assert.equal(result.totals.economicProfitCents,2400);
  assert.equal(result.totals.productionCapitalCommittedCents,56000);assert.equal(result.costs.logistics.economicCostCents,200);
});

test('explicit zero sale costs are different from missing cost assumptions',()=>{
  const result=evaluate(ready(undefined,{feesCents:0,alternativeTransportCents:0}));assert.equal(result.status,'estimated');
  assert.equal(result.totals.netRevenueCents,10000);assert.equal(result.totals.economicProfitCents,4000);
});

test('loss, break-even and signed negative sale proceeds are retained without a profitable label',()=>{
  const loss=evaluate(ready(f=>f.sale.book.pages[0].orders[0].price=50));assert.equal(loss.outcome,'loss');assert.equal(loss.totals.economicProfitCents,-1800);
  const even=evaluate(ready(f=>f.sale.book.pages[0].orders[0].price=68));assert.equal(even.outcome,'break-even');assert.equal(even.totals.economicProfitCents,0);
  const negative=evaluate(ready(undefined,{feesCents:12000}));assert.equal(negative.status,'estimated');assert.equal(negative.outcome,'loss');
  assert.equal(negative.totals.netRevenueCents,-2300);assert.equal(negative.totals.economicProfitCents,-8300);
  assert.deepEqual(negative.profitMargin,{basis:'economic-profit/gross-revenue',numeratorCents:-8300,denominatorCents:10000});
});

test('unknown production fees retain independent sale evidence without inventing profit',()=>{
  const f=ready();f.c.jobFees[0].quote=null;const result=evaluate(f);assert.equal(result.status,'incomplete');assert.equal(result.outcome,'unknown');
  assert.equal(result.sale.accepted,true);assert.equal(result.totals.netRevenueCents,9200);assert.equal(result.totals.economicProfitCents,null);
  assert.equal(result.totals.netCashChangeCents,null);
});

test('unknown retained BPO value does not turn independently known economic profit into an approved scenario',()=>{
  const f=ready();f.c.blueprints[0].value=null;const result=evaluate(f);assert.equal(result.status,'incomplete');assert.equal(result.outcome,'unknown');
  assert.equal(result.totals.productionCapitalCommittedCents,null);assert.equal(result.totals.economicProfitCents,3200);
});

test('buying a reusable BPO affects cash and production capital independently from operating profit',()=>{
  const result=evaluate(ready(f=>{f.c.blueprints[0].origin='purchase';f.c.blueprints[0].value.basis='acquisition';}));
  assert.equal(result.status,'estimated');assert.equal(result.totals.economicProfitCents,3200);assert.equal(result.totals.productionCashOutlayCents,54500);
  assert.equal(result.totals.netCashChangeCents,-45300);assert.equal(result.totals.productionCapitalCommittedCents,56000);
});

test('BPC consumed value is included through the existing explicit run-allocation policy',()=>{
  const f=fixture();f.p.blueprints[0]={id:'original',kind:'bpc',mePercent:0,tePercent:0,runsRemaining:10};
  f.c.blueprints[0].allocation={runs:1,basisCents:50000,consumedCents:1000};f.c.contextKey=marketLotCostContext(f.s,f.p);approve(f);
  const result=evaluate(f);assert.equal(result.status,'estimated',JSON.stringify(result.issues));assert.equal(result.totals.productionEconomicCostCents,7000);
  assert.equal(result.totals.economicProfitCents,2200);assert.equal(result.totals.productionCapitalCommittedCents,56000);
});

test('physical incomplete and unsupported lots cannot be priced as a saleable finished quantity',()=>{
  for(const change of [f=>f.p.profile=null,f=>f.s.tables.groups.rows[0].shipClass='capital']){
    const f=fixture();change(f);f.c.contextKey=marketLotCostContext(f.s,f.p);approve(f);const result=evaluate(f);
    assert.notEqual(result.status,'estimated');assert.equal(result.sale.market,null);assert.equal(result.totals.netRevenueCents,null);
  }
});

test('structures and unrepackaged products retain the market engine unsupported state',()=>{
  for(const change of [f=>f.sale.scenario.station.kind='structure',f=>f.sale.scenario.repackaged=false]){
    const result=evaluate(ready(change));assert.equal(result.status,'unsupported');assert.equal(result.totals.netRevenueCents,null);
  }
});

test('ranged buys require explicit distance evidence and minimum volumes remain enforced',()=>{
  const f=fixture(),row=f.sale.book.pages[0].orders[0];row.range='5';row.system_id=30000002;row.location_id=60000002;approve(f);
  assert.ok(codes(evaluate(f)).includes('unknown_order_range'));
  f.sale.scenario.distanceProfile={id:'synthetic-distances',distances:[{systemId:30000002,jumps:2}]};approve(f);assert.equal(evaluate(f).status,'estimated');
  row.min_volume=2;approve(f);assert.ok(codes(evaluate(f)).includes('insufficient_depth'));
});

test('missing books, scenarios, IDs and item-state declarations remain explicit unknowns',()=>{
  for(const edit of [f=>f.sale.book=null,f=>f.sale.scenario=null,f=>f.sale.id=null,f=>f.sale.scenario.repackaged=null]){
    const f=ready();edit(f);const result=evaluate(f);assert.equal(result.status,'incomplete');assert.equal(result.totals.netRevenueCents,null);
  }
});

test('active sale and cost evidence cannot share an ID',()=>{
  const f=ready();f.sale.id='buy';reject(()=>evaluate(f),'duplicate_evidence_id');
});

function marketMaterials(f){
  const b=book(34),envelope=(id,owned)=>({id,kind:'market-orders',book:b,scenario:{station:{...station},repackaged:true,charges:null},
    ...(owned?{transport:{from:'stock',to:saleSite}}:{})});
  f.c.materials[0].purchase=envelope('buy',false);f.c.materials[0].opportunity=envelope('owned',true);
  const preview=valueIndustrialMarketLot(f.s,f.p,f.c);
  for(const row of preview.marketEvidence){const quote=row.basis==='acquisition'?f.c.materials[0].purchase:f.c.materials[0].opportunity;
    quote.allocationKey=row.expectedAllocationKey;quote.scenario.charges={id:quote.id+'-charges',contextKey:row.valuation.chargeContextKey,
      feesCents:0,alternativeTransportCents:0,observedAt:OBS,validUntil:UNTIL};}
  return f;
}

test('material-order packets and product orders preserve their distinct sources through the complete financial pipeline',()=>{
  const f=marketMaterials(fixture());approve(f);const result=evaluate(f);assert.equal(result.status,'estimated',JSON.stringify(result.issues));
  assert.equal(result.costs.marketEvidence.length,2);assert.equal(result.sale.market.quote.kind,'esi-orders-with-declared-charges');
  assert.equal(result.totals.economicProfitCents,3200);assert.deepEqual(result.costs.evidence.filter(row=>row.kind==='market-orders').map(row=>row.accepted),[true,true]);
});

test('product proceeds cannot reuse an accepted material fill even if the provided packets contradict order identity',()=>{
  const f=marketMaterials(fixture());approve(f);f.sale.book.pages[0].orders[0].order_id=341;approve(f);const result=evaluate(f);
  assert.ok(codes(result).includes('overlapping_market_depth'));assert.equal(result.totals.netRevenueCents,null);assert.equal(result.outcome,'unknown');
});

test('unsafe signed profit/cash arithmetic fails instead of losing integer precision',()=>{
  const f=ready(undefined,{feesCents:Number.MAX_SAFE_INTEGER,alternativeTransportCents:0});f.c.blueprints[0].origin='purchase';
  f.c.blueprints[0].value.basis='acquisition';f.c.blueprints[0].value.unitCents=Number.MAX_SAFE_INTEGER-10000;
  reject(()=>evaluate(f),'unsafe_money');
});

test('malformed envelopes and native records fail through the relevant boundary without coercion',()=>{
  const f=ready();f.sale.transport={from:4,to:saleSite};reject(()=>evaluate(f),'invalid_sale_input');
  f.sale.transport={from:'factory',to:saleSite};f.sale.book.pages[0].orders[0].price=1.001;
  assert.throws(()=>evaluate(f),error=>error instanceof IndustrialMarketError&&error.code==='unsupported_price_precision');
});

test('sale context input is bounded and cannot smuggle an unbounded confirmation payload',()=>{
  const f=ready();f.sale.contextKey='x'.repeat(8*1024*1024+1);reject(()=>evaluate(f),'invalid_sale_input');
});

test('frozen inputs are unmodified and JSON transport preserves signed money and exact margin operands',()=>{
  const f=ready(undefined,{feesCents:12000}),before=JSON.stringify(f),result=evaluate(freeze(f));
  assert.equal(JSON.stringify(f),before);assert.deepEqual(JSON.parse(JSON.stringify(result)),result);
});

test('the scenario runs as a neutral ES2020 JSON bundle without HTTP, persistence or a wall-clock lookup',async()=>{
  const f=ready(),bundle=await build({entryPoints:[fileURLToPath(new URL('../industrial-sales.js',import.meta.url))],
    bundle:true,write:false,platform:'neutral',format:'iife',globalName:'SaleCore',target:'es2020',logLevel:'silent'});
  class NoClockDate extends Date{constructor(...args){if(!args.length)throw new Error('Implicit clock');super(...args);}static now(){throw new Error('Implicit clock');}}
  const result=runInNewContext(bundle.outputFiles[0].text+'; JSON.stringify(SaleCore.estimateIndustrialSale(...JSON.parse(argsJson)))',
    {argsJson:JSON.stringify([f.s,f.p,f.c,f.sale]),Date:NoClockDate},{timeout:5000});
  assert.deepEqual(JSON.parse(result),evaluate(f));
});

test('reconfirming production and route endpoints cannot reuse freight from a different factory',()=>{
  const f=ready();f.c.manufacturingSite='far-factory';f.sale.transport.from='far-factory';
  f.c.jobFees[0].quote.site='far-factory';f.c.logistics.quote.site='far-factory';
  for(const route of f.c.logistics.routes)route.to='far-factory';
  f.sale.contextKey=industrialSaleContext(f.s,f.p,f.c);
  const stale=evaluate(f);assert.equal(stale.costs.status,'estimated');
  assert.ok(codes(stale).includes('charge_context_mismatch'));assert.equal(stale.sale.accepted,false);
  assert.equal(stale.totals.outboundTransportCents,null);assert.equal(stale.totals.economicProfitCents,null);
  f.sale.scenario.charges.contextKey=stale.sale.market.chargeContextKey;
  f.sale.scenario.charges.alternativeTransportCents=450;
  const current=evaluate(f);assert.equal(current.status,'estimated');assert.equal(current.totals.outboundTransportCents,450);
});

test('sale binding skips market depth while final valuation still checks the book',()=>{
  const f=ready(),packet=book(34);
  const invalid=()=>{throw Error('book evaluated');};
  Object.defineProperty(packet,'pages',{get:invalid});
  f.c.materials[0].purchase={kind:'market-orders',id:'new-buy',book:packet,scenario:{station,repackaged:true}};
  assert.equal(industrialSaleContext(f.s,f.p,f.c),f.sale.contextKey);
  assert.throws(()=>evaluate(f),/book evaluated/);
});
