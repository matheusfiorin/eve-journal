// Versioned private estimates. No quote collection, implicit tax rate, inventory lookup or profit claim.
import {planIndustrialLot} from './industrial-lot.js';
import {quoteIndustrialOrders} from './industrial-market.js';
export const LOT_COST_VERSION=1;
export const MARKET_LOT_COST_VERSION=2;
export const LOT_MONEY_UNIT='ISK-cent';
const MAX=BigInt(Number.MAX_SAFE_INTEGER),LIMIT=1000;
const plain=value=>value!==null&&typeof value==='object'&&!Array.isArray(value);
const token=value=>typeof value==='string'&&/^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/.test(value);
const compare=(a,b)=>a<b?-1:a>b?1:0;
export class LotCostError extends Error{
  constructor(code,path){super(`Industrial costs: ${code} at ${path}.`);this.name='LotCostError';this.code=code;this.path=path;}
}
const fail=(code,path)=>{throw new LotCostError(code,path);};
function object(value,keys,path){if(!plain(value)||Object.keys(value).some(key=>!keys.includes(key)))fail('invalid_cost_input',path);}
function integer(value,min,path){
  if(value!=null&&(!Number.isSafeInteger(value)||value<min))fail('invalid_cost_input',path);
  return value??null;
}
function site(value,path){if(value!=null&&!token(value))fail('invalid_cost_input',path);return value??null;}
function instant(value,path){
  if(value==null)return null;
  const iso=/^\d{4}-\d{2}-\d{2}T([01]\d|2[0-3]):[0-5]\d:[0-5]\d(\.\d{1,3})?(Z|[+-](0\d|1[0-3]):[0-5]\d|[+-]14:00)$/;
  if(typeof value!=='string'||!iso.test(value)||!Number.isFinite(Date.parse(value)))fail('invalid_timestamp',path);
  const date=Date.parse(value.slice(0,10)+'T00:00:00Z');
  if(!Number.isFinite(date)||new Date(date).toISOString().slice(0,10)!==value.slice(0,10))fail('invalid_timestamp',path);
  return value;
}
function rows(value,path,read){
  if(value==null)return new Map();
  if(!Array.isArray(value)||value.length>LIMIT)fail('invalid_cost_input',path);
  const map=new Map();for(const row of value){const entry=read(row);if(map.has(entry.id))fail('duplicate_id',path);map.set(entry.id,entry);}return map;
}
function money(value,path){if(value<0n||value>MAX)fail('unsafe_money',path);return Number(value);}
function total(values,path){return values.includes(null)?null:money(values.reduce((sum,value)=>sum+BigInt(value),0n),path);}
function context(physical,version=LOT_COST_VERSION){
  // A consistency binding, not a signature. It deliberately includes every declared physical assumption.
  const key=JSON.stringify({version,physical});if(key.length>8*1024*1024)fail('work_limit','contextKey');return key;
}
export const lotCostContext=(snapshot,plan)=>context(planIndustrialLot(snapshot,plan));
export const marketLotCostContext=(snapshot,plan)=>context(planIndustrialLot(snapshot,plan),MARKET_LOT_COST_VERSION);

function parse(input,version){
  object(input,['version','moneyUnit','contextKey','asOf','manufacturingSite','materials','blueprints','jobFees','logistics'],'costs');
  if(input.version!==version)fail('unsupported_version','version');
  if(input.moneyUnit!==LOT_MONEY_UNIT)fail('unsupported_money_unit','moneyUnit');
  if(input.contextKey!=null&&(typeof input.contextKey!=='string'||input.contextKey.length>8*1024*1024))fail('invalid_cost_input','contextKey');
  const quoteIds=new Set();
  function quote(value,path,marketBasis=null){
    if(value==null)return null;
    const market=value.kind==='market-orders';
    if(market&&version!==MARKET_LOT_COST_VERSION)fail('unsupported_quote_kind',path+'.kind');
    object(value,market?['id','kind','book','scenario','allocationKey','transport']:['id','kind','subject','basis','quantity','unitCents','totalCents','site','observedAt','validUntil'],path);
    const id=site(value.id,path+'.id');
    if(id!==null){if(quoteIds.has(id))fail('duplicate_quote_id',path);quoteIds.add(id);}
    if(market){
      if(marketBasis===null)fail('unsupported_market_subject',path);
      if(value.book!=null&&!plain(value.book))fail('invalid_cost_input',path+'.book');
      if(value.scenario!=null)object(value.scenario,['station','repackaged','distanceProfile','charges'],path+'.scenario');
      if(value.allocationKey!=null&&(typeof value.allocationKey!=='string'||value.allocationKey.length>4096))fail('invalid_cost_input',path+'.allocationKey');
      let transport=null;if(value.transport!=null){
        if(marketBasis==='acquisition')fail('unsupported_market_transport',path+'.transport');
        object(value.transport,['from','to'],path+'.transport');transport={from:site(value.transport.from,path+'.transport.from'),to:site(value.transport.to,path+'.transport.to')};
      }
      return {id,kind:'market-orders',book:value.book??null,scenario:value.scenario??null,allocationKey:value.allocationKey??null,transport};
    }
    if(value.kind!=null&&value.kind!=='declared')fail('unsupported_quote_kind',path+'.kind');
    if(value.subject!=null&&(typeof value.subject!=='string'||!/^[A-Za-z0-9][A-Za-z0-9:._-]{0,127}$/.test(value.subject)))fail('invalid_cost_input',path+'.subject');
    if(value.basis!=null&&!['acquisition','net-sale','installation','logistics'].includes(value.basis))fail('unsupported_quote_basis',path+'.basis');
    const unitCents=integer(value.unitCents,0,path+'.unitCents'),totalCents=integer(value.totalCents,0,path+'.totalCents');
    if(unitCents!==null&&totalCents!==null)fail('ambiguous_quote_amount',path);
    return {id,kind:value.kind??null,subject:value.subject??null,basis:value.basis??null,quantity:integer(value.quantity,1,path+'.quantity'),
      unitCents,totalCents,site:site(value.site,path+'.site'),observedAt:instant(value.observedAt,path+'.observedAt'),validUntil:instant(value.validUntil,path+'.validUntil')};
  }
  const materials=rows(input.materials,'materials',row=>{
    object(row,['typeId','ownedQuantity','inventorySite','purchase','opportunity'],'materials');
    const id=integer(row.typeId,1,'materials.typeId');if(id===null)fail('invalid_cost_input','materials.typeId');
    return {id,ownedQuantity:integer(row.ownedQuantity,0,'materials.ownedQuantity'),inventorySite:site(row.inventorySite,'materials.inventorySite'),
      purchase:quote(row.purchase,`materials.${id}.purchase`,'acquisition'),opportunity:quote(row.opportunity,`materials.${id}.opportunity`,'net-sale')};
  });
  const blueprints=rows(input.blueprints,'blueprints',row=>{
    object(row,['id','origin','inventorySite','value','allocation'],'blueprints');if(!token(row.id))fail('invalid_cost_input','blueprints.id');
    if(row.origin!=null&&!['owned','purchase'].includes(row.origin))fail('invalid_cost_input','blueprints.origin');
    let allocation=null;if(row.allocation!=null){object(row.allocation,['runs','basisCents','consumedCents'],'blueprints.allocation');
      allocation={runs:integer(row.allocation.runs,1,'blueprints.allocation.runs'),basisCents:integer(row.allocation.basisCents,0,'blueprints.allocation.basisCents'),
        consumedCents:integer(row.allocation.consumedCents,0,'blueprints.allocation.consumedCents')};}
    return {id:row.id,origin:row.origin??null,inventorySite:site(row.inventorySite,'blueprints.inventorySite'),value:quote(row.value,`blueprints.${row.id}.value`),allocation};
  });
  const jobFees=rows(input.jobFees,'jobFees',row=>{
    object(row,['id','quote'],'jobFees');if(!token(row.id))fail('invalid_cost_input','jobFees.id');return {id:row.id,quote:quote(row.quote,`jobFees.${row.id}`)};
  });
  let logistics=null;if(input.logistics!=null){
    object(input.logistics,['routes','quote'],'logistics');let routes=null;
    if(input.logistics.routes!=null){
      if(!Array.isArray(input.logistics.routes)||input.logistics.routes.length>LIMIT)fail('invalid_cost_input','logistics.routes');
      const seen=new Set();routes=input.logistics.routes.map(row=>{object(row,['from','to'],'logistics.routes');
        if(!token(row.from)||!token(row.to))fail('invalid_cost_input','logistics.routes');
        const key=row.from+'>'+row.to;if(seen.has(key))fail('duplicate_route','logistics.routes');seen.add(key);return {from:row.from,to:row.to};});
    }
    logistics={routes,quote:quote(input.logistics.quote,'logistics.quote')};
  }
  return {contextKey:input.contextKey??null,asOf:instant(input.asOf,'asOf'),manufacturingSite:site(input.manufacturingSite,'manufacturingSite'),materials,blueprints,jobFees,logistics};
}

function valueLot(snapshot,plan,valuation,version){
  const input=parse(valuation,version),physical=planIndustrialLot(snapshot,plan),contextKey=context(physical,version),issues=[],evidence=[];
  const issue=(code,path)=>issues.push({code,path});
  const result={version,policy:version===LOT_COST_VERSION?'declared-upfront-v1':'market-materials-upfront-v2',kind:'industrial-lot-cost-estimate',moneyUnit:LOT_MONEY_UNIT,unitScale:100,
    contextKey,asOf:input.asOf,manufacturingSite:input.manufacturingSite,status:'incomplete',physical,materials:[],blueprints:[],jobFees:[],logistics:null,
    totals:{economicCostCents:null,cashOutlayCents:null,capitalCommittedCents:null},evidence,issues};
  if(version===MARKET_LOT_COST_VERSION)result.marketEvidence=[];
  const marketWork={quotes:0,pages:0,rows:0,units:0},marketSites=new Map(),filledOrders=new Set();
  const finish=()=>{
    if(version===MARKET_LOT_COST_VERSION){
      // Unit costs share the actual output count. Preserve fractional cents and independent unknowns.
      const units=physical.totals.units,perUnit=amount=>units>0&&amount!==null?{numeratorCents:amount,denominatorUnits:units}:null;
      result.perUnit={economicCost:perUnit(result.totals.economicCostCents),cashOutlay:perUnit(result.totals.cashOutlayCents),
        capitalCommitted:perUnit(result.totals.capitalCommittedCents)};
    }
    issues.sort((a,b)=>compare(a.path,b.path)||compare(a.code,b.code));return result;
  };
  if(input.contextKey!==contextKey){issue('cost_context_mismatch','contextKey');return finish();}
  if(physical.status==='unsupported'){result.status='unsupported';issue('physical_plan_unsupported','physical');return finish();}
  if(physical.status!=='estimated')issue('physical_plan_incomplete','physical');
  const materials=physical.totals.materials;
  if(input.asOf===null)issue('unknown_valuation_time','asOf');
  if(input.manufacturingSite===null)issue('unknown_manufacturing_site','manufacturingSite');
  const asOf=input.asOf===null?null:Date.parse(input.asOf),origins=new Set();let unknownOrigin=false;
  function origin(value,path){if(value===null){unknownOrigin=true;issue('unknown_inventory_site',path);}else origins.add(value);}
  function marketQuote(value,path,subject,basis,quantity,allocation){
    if(++marketWork.quotes>100)fail('market_work_limit',path);
    const record={id:value.id,path,subject,basis,quantity,expectedAllocationKey:null,suppliedAllocationKey:value.allocationKey,valuation:null};
    const entry={id:value.id,kind:'market-orders',subject,basis,quantity,site:null,observedAt:null,validUntil:null,
      totalCents:null,evaluatedTotalCents:null,accepted:false,marketEvidenceId:value.id,path};
    evidence.push(entry);
    result.marketEvidence.push(record);marketSites.set(path,null);let valid=true;
    const bad=code=>{valid=false;issue(code,path);};
    if(value.id===null)bad('unknown_quote_id');
    if(value.book===null)bad('unknown_market_book');if(value.scenario===null)bad('unknown_market_scenario');
    if(value.book===null||value.scenario===null)return null;
    if(Array.isArray(value.book.pages)){
      marketWork.pages+=value.book.pages.length;if(marketWork.pages>1000)fail('market_work_limit',path);
      for(const page of value.book.pages){marketWork.rows+=Array.isArray(page?.orders)?page.orders.length:0;if(marketWork.rows>20000)fail('market_work_limit',path);}
    }
    const market=quoteIndustrialOrders(value.book,{version:1,basis,quantity,asOf:input.asOf,...value.scenario});record.valuation=market;
    marketWork.units+=JSON.stringify(market).length;if(marketWork.units>8*1024*1024)fail('market_work_limit',path);
    const station=market.station,siteId=station?.kind==='npc-station'&&station.id>=60000000&&station.id<64000000
      &&station.regionId===market.source.query.regionId?'station-'+station.id:null;
    if(siteId===null)bad('unknown_market_site');
    if(market.source.query.typeId!==allocation.typeId)bad('market_type_mismatch');else marketSites.set(path,siteId);
    const expected=JSON.stringify({version:MARKET_LOT_COST_VERSION,asOf:market.asOf,manufacturingSite:input.manufacturingSite,subject,basis,quantity,allocation,site:siteId});
    record.expectedAllocationKey=expected;
    if(value.allocationKey!==expected)bad('market_allocation_mismatch');
    if(basis==='net-sale'){
      if(allocation.inventorySite===null)bad('unknown_market_origin');
      if(!value.transport||value.transport.from===null||value.transport.to===null)bad('unknown_market_transport');
      else if(value.transport.from!==allocation.inventorySite||siteId===null||value.transport.to!==siteId
        ||value.transport.from===siteId&&market.charges?.alternativeTransportCents>0)bad('market_transport_mismatch');
    }
    if(market.status!=='estimated')bad('incomplete_market_quote');
    if(market.totalCents!==null&&market.totalCents<0)bad('negative_market_opportunity');
    if(valid&&market.fills.some(fill=>filledOrders.has(fill.orderId)))bad('overlapping_market_depth');
    if(valid)for(const fill of market.fills)filledOrders.add(fill.orderId);
    Object.assign(entry,{site:siteId,observedAt:market.source.observedAt,validUntil:market.quote?.validUntil??market.source.validUntil,
      totalCents:valid?market.totalCents:null,evaluatedTotalCents:market.totalCents,accepted:valid});
    return entry.totalCents;
  }
  function quote(value,path,subject,basis,quantity,expectedSite=undefined,allocation=null){
    if(!value){issue('missing_quote',path);return null;}
    if(value.kind==='market-orders')return marketQuote(value,path,subject,basis,quantity,allocation);
    evidence.push({...value,path});let valid=true;
    const bad=(code,suffix='')=>{valid=false;issue(code,path+suffix);};
    if(value.id===null)bad('unknown_quote_id','.id');if(value.kind!=='declared')bad('unknown_quote_kind','.kind');
    if(value.subject!==subject)bad('quote_subject_mismatch','.subject');if(value.basis!==basis)bad('quote_basis_mismatch','.basis');
    if(value.quantity===null)bad('unknown_quote_quantity','.quantity');
    else if(value.quantity!==quantity)bad(value.quantity<quantity?'insufficient_quote_quantity':'quote_quantity_mismatch','.quantity');
    if(value.site===null)bad('unknown_quote_site','.site');
    if(expectedSite!==undefined&&(expectedSite===null||value.site!==expectedSite))bad('quote_site_mismatch','.site');
    if(value.observedAt===null||value.validUntil===null)bad('unknown_quote_validity');
    else{
      const observed=Date.parse(value.observedAt),expires=Date.parse(value.validUntil);
      if(observed>=expires)bad('invalid_quote_window');
      if(asOf!==null&&observed>asOf)bad('future_quote');if(asOf!==null&&expires<=asOf)bad('expired_quote');
    }
    if(value.unitCents===null&&value.totalCents===null)bad('unknown_quote_amount');
    if(!valid||asOf===null)return null;
    return value.totalCents??money(BigInt(value.unitCents)*BigInt(quantity),path+'.amount');
  }
  // An incomplete recipe returns before the planner emits jobs. The input jobs have already been validated.
  const expectedJobs=new Set(plan.jobs.map(row=>row.id));
  const expectedBlueprints=new Set(physical.jobs.length?physical.blueprints.map(row=>row.id):plan.jobs.map(row=>row.blueprintId));
  if(materials!==null){
    const expectedMaterials=new Set(materials.map(row=>row.typeId));
    for(const id of input.materials.keys())if(!expectedMaterials.has(id))fail('unexpected_material','materials');
  }
  for(const id of input.blueprints.keys())if(!expectedBlueprints.has(id))fail('unexpected_blueprint','blueprints');
  for(const id of input.jobFees.keys())if(!expectedJobs.has(id))fail('unexpected_job_fee','jobFees');
  for(const required of materials??[]){
    const row=input.materials.get(required.typeId),path=`materials.${required.typeId}`,available=row?.ownedQuantity??null;
    let owned=null,purchased=null,purchaseCents=null,opportunityCents=null;
    if(available===null){unknownOrigin=true;issue('unknown_owned_quantity',path+'.ownedQuantity');}
    else{
      owned=Math.min(required.quantity,available);purchased=required.quantity-owned;
      const allocation={typeId:required.typeId,requiredQuantity:required.quantity,ownedQuantityUsed:owned,purchaseQuantity:purchased,inventorySite:owned>0?row.inventorySite:null};
      if(owned>0)origin(row.inventorySite,path+'.inventorySite');
      purchaseCents=purchased===0?0:quote(row.purchase,path+'.purchase',`material:${required.typeId}`,'acquisition',purchased,undefined,allocation);
      opportunityCents=owned===0?0:quote(row.opportunity,path+'.opportunity',`material:${required.typeId}`,'net-sale',owned,undefined,allocation);
      if(purchased>0)origin(row.purchase?.kind==='market-orders'?marketSites.get(path+'.purchase')??null:row.purchase?.site??null,path+'.purchase.site');
    }
    const economic=total([purchaseCents,opportunityCents],path+'.economicCostCents');
    result.materials.push({typeId:required.typeId,requiredQuantity:required.quantity,ownedQuantityUsed:owned,purchaseQuantity:purchased,
      inventorySite:owned!==null&&owned>0?row?.inventorySite??null:null,
      purchaseCents,opportunityCents,economicCostCents:economic,cashOutlayCents:purchaseCents,capitalCommittedCents:economic});
  }
  for(const bp of physical.blueprints){
    const row=input.blueprints.get(bp.id),path=`blueprints.${bp.id}`,from=row?.origin??null;let full=null,consumed=null,cash=null,retained=null;
    if(from===null){unknownOrigin=true;issue('unknown_blueprint_origin',path+'.origin');}
    else{
      if(from==='owned')origin(row.inventorySite,path+'.inventorySite');else origin(row.value?.site??null,path+'.value.site');
      full=quote(row.value,path+'.value',`blueprint:${bp.id}`,from==='owned'?'net-sale':'acquisition',1);
      cash=from==='owned'?0:full;
    }
    if(bp.kind==='bpo'){
      if(row?.allocation)fail('unsupported_bpo_allocation',path+'.allocation');
      consumed=0;retained=full;
    }else if(bp.kind==='bpc'){
      const allocation=row?.allocation;
      if(bp.usedRuns===null||bp.runsRemaining===null||bp.usedRuns>bp.runsRemaining)issue('unresolved_blueprint_capacity',path);
      else if(full!==null){
        if(allocation&&Object.values(allocation).includes(null))issue('unknown_copy_allocation',path+'.allocation');
        else if(allocation&&(allocation.runs!==bp.usedRuns||allocation.basisCents!==full||allocation.consumedCents>full))issue('invalid_copy_allocation',path+'.allocation');
        else if(bp.usedRuns===bp.runsRemaining){
          if(allocation&&allocation.consumedCents!==full)issue('invalid_copy_allocation',path+'.allocation');else consumed=full;
        }else if(!allocation)issue('unknown_copy_allocation',path+'.allocation');else consumed=allocation.consumedCents;
        if(consumed!==null)retained=full-consumed;
      }
    }
    result.blueprints.push({id:bp.id,kind:bp.kind,origin:from,usedRuns:bp.usedRuns,fullValueCents:full,consumedCents:consumed,retainedValueCents:retained,
      inventorySite:from==='owned'?row.inventorySite:null,
      economicCostCents:consumed,cashOutlayCents:cash,capitalCommittedCents:full,allocation:row?.allocation??null});
  }
  for(const job of physical.jobs){
    const amount=quote(input.jobFees.get(job.id)?.quote,`jobFees.${job.id}`,`job:${job.id}`,'installation',1,input.manufacturingSite);
    result.jobFees.push({id:job.id,economicCostCents:amount,cashOutlayCents:amount,capitalCommittedCents:amount});
  }
  // Freight coverage and complete lot totals need the bill. Blueprint values and job fees do not.
  if(materials===null){issue('unknown_material_requirements','physical.totals.materials');return finish();}
  const routes=input.logistics?.routes??null;let routing=true;
  if(routes===null){routing=false;issue('unknown_logistics_routes','logistics.routes');}
  if(unknownOrigin||input.manufacturingSite===null)routing=false;
  if(routes!==null&&input.manufacturingSite!==null){
    // Reverse reachability checks declared origin/destination coverage, not an actual navigable EVE route.
    const reverse=new Map();for(const leg of routes){if(!reverse.has(leg.to))reverse.set(leg.to,[]);reverse.get(leg.to).push(leg.from);}
    const reached=new Set([input.manufacturingSite]),queue=[input.manufacturingSite];
    for(let i=0;i<queue.length;i++)for(const from of reverse.get(queue[i])??[])if(!reached.has(from)){reached.add(from);queue.push(from);}
    for(const from of [...origins].sort(compare))if(!reached.has(from)){routing=false;issue('uncovered_logistics_origin','logistics.routes.'+from);}
  }
  const quotedLogistics=quote(input.logistics?.quote,'logistics.quote','logistics:lot','logistics',1,input.manufacturingSite);
  const logistics=routing?quotedLogistics:null;
  result.logistics={routes,economicCostCents:logistics,cashOutlayCents:logistics,capitalCommittedCents:logistics};
  const contributions=[...result.materials,...result.blueprints,...result.jobFees,result.logistics];
  for(const key of Object.keys(result.totals))result.totals[key]=total(contributions.map(row=>row[key]),'totals.'+key);
  if(issues.length===0&&Object.values(result.totals).every(value=>value!==null))result.status='estimated';return finish();
}

// Separate entry points keep version-1 validation and callers unchanged.
export function valueIndustrialLot(snapshot,plan,valuation){return valueLot(snapshot,plan,valuation,LOT_COST_VERSION);}
export function valueIndustrialMarketLot(snapshot,plan,valuation){return valueLot(snapshot,plan,valuation,MARKET_LOT_COST_VERSION);}
