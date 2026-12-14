// Observed depth under a declared docked scenario. No HTTP, live execution, tax defaults or cost-quote promotion.
export const INDUSTRIAL_MARKET_VERSION=1;
export const INDUSTRIAL_MARKET_COMPATIBILITY='2026-11-19';
const MAX=BigInt(Number.MAX_SAFE_INTEGER),PAGE_LIMIT=100,ORDER_LIMIT=10000,DAY=86400000;
const ranges=['station','region','solarsystem','1','2','3','4','5','10','20','30','40'];
const plain=value=>value!==null&&typeof value==='object'&&!Array.isArray(value);
const compare=(a,b)=>a<b?-1:a>b?1:0;
const token=value=>typeof value==='string'&&/^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/.test(value);
export class IndustrialMarketError extends Error{
  constructor(code,path){super('Industrial market: '+code+' at '+path+'.');this.name='IndustrialMarketError';this.code=code;this.path=path;}
}
const fail=(code,path)=>{throw new IndustrialMarketError(code,path);};
function object(value,keys,path){if(!plain(value)||Object.keys(value).some(key=>!keys.includes(key)))fail('invalid_market_input',path);}
function integer(value,min,path){
  if(value!=null&&(!Number.isSafeInteger(value)||value<min))fail('invalid_market_input',path);
  return value??null;
}
function instant(value,path){
  if(value==null)return null;
  const iso=/^\d{4}-\d{2}-\d{2}T([01]\d|2[0-3]):[0-5]\d:[0-5]\d(\.\d{1,3})?(Z|[+-](0\d|1[0-3]):[0-5]\d|[+-]14:00)$/;
  if(typeof value!=='string'||!iso.test(value)||!Number.isFinite(Date.parse(value)))fail('invalid_timestamp',path);
  const day=Date.parse(value.slice(0,10)+'T00:00:00Z');
  if(new Date(day).toISOString().slice(0,10)!==value.slice(0,10))fail('invalid_timestamp',path);
  const result=new Date(Date.parse(value)).toISOString();if(!/^\d{4}-/.test(result))fail('invalid_timestamp',path);return result;
}
function money(value,path){if(value>MAX||value< -MAX)fail('unsafe_money',path);return Number(value);}
function priceCents(value,path){
  if(typeof value!=='number'||!Number.isFinite(value)||value<=0)fail('invalid_price',path);
  // Parse the decimal representation instead of rounding a binary float multiplied by 100.
  const match=/^(\d+)(?:\.(\d{1,2}))?$/.exec(String(value));if(!match)fail('unsupported_price_precision',path);
  return money(BigInt(match[1])*100n+BigInt((match[2]??'').padEnd(2,'0')),path);
}
function countText(value,budget){
  budget.characters+=value.length;if(budget.characters>2*1024*1024)fail('work_limit','orders.native');
}
function nativeClone(value,budget,depth=0){
  if(++budget.nodes>300000||depth>8)fail('work_limit','orders.native');
  if(value===null||typeof value==='boolean')return value;
  if(typeof value==='number'){if(!Number.isFinite(value))fail('invalid_native_extension','orders.native');return value;}
  if(typeof value==='string'){countText(value,budget);return value;}
  if(Array.isArray(value)){
    if(Object.keys(value).length!==value.length)fail('invalid_native_extension','orders.native');
    for(let index=0;index<value.length;index++)if(!Object.prototype.hasOwnProperty.call(value,index))fail('invalid_native_extension','orders.native');
    return value.map(row=>nativeClone(row,budget,depth+1));
  }
  if(!plain(value)||![Object.prototype,null].includes(Object.getPrototypeOf(value))||Object.keys(value).length>64)fail('invalid_native_extension','orders.native');
  const keys=Object.keys(value);for(const key of keys)countText(key,budget);
  return Object.fromEntries(keys.sort().map(key=>[key,nativeClone(value[key],budget,depth+1)]));
}
const queryKeys=['regionId','typeId','orderType','tenant','compatibilityDate','language'];
function query(value,path,paged=false){
  object(value,paged?[...queryKeys,'page']:queryKeys,path);
  const result={regionId:integer(value.regionId,1,path+'.regionId'),typeId:integer(value.typeId,1,path+'.typeId')};
  for(const key of queryKeys.slice(2)){
    if(value[key]!=null&&typeof value[key]!=='string')fail('invalid_market_input',path+'.'+key);result[key]=value[key]??null;
  }
  if(result.orderType!==null&&!['all','buy','sell'].includes(result.orderType))fail('unsupported_order_type',path+'.orderType');
  if(paged)result.page=integer(value.page,1,path+'.page');return result;
}

export function normalizeIndustrialOrderBook(input){
  object(input,['version','query','pages'],'book');if(input.version!==INDUSTRIAL_MARKET_VERSION)fail('unsupported_version','book.version');
  const identity=query(input.query,'book.query'),issues=[],orders=[],pages=[],ids=new Set(),locations=new Map(),numbers=new Set();
  const issue=(code,path)=>issues.push({code,path}),budget={nodes:0,characters:0};
  for(const [key,value] of Object.entries(identity))if(value===null)issue('unknown_query','book.query.'+key);
  if(identity.tenant!==null&&identity.tenant!=='tranquility')fail('unsupported_tenant','book.query.tenant');
  if(identity.compatibilityDate!==null&&identity.compatibilityDate!==INDUSTRIAL_MARKET_COMPATIBILITY)fail('unreviewed_compatibility','book.query.compatibilityDate');
  if(identity.language!==null&&identity.language!=='en')fail('unsupported_language','book.query.language');
  if(!Array.isArray(input.pages)||input.pages.length>PAGE_LIMIT)fail('invalid_market_input','book.pages');
  if(!input.pages.length)issue('missing_pages','book.pages');
  for(const [index,value] of input.pages.entries()){
    const path='book.pages.'+index;object(value,['query','pageCount','orders','bodyRetrievedAt','validationStartedAt','validatedAt','lastModifiedAt','expiresAt','etag','bodySha256','responseCompatibilityDate'],path);
    const selected=query(value.query,path+'.query',true),page=selected.page,pageCount=integer(value.pageCount,1,path+'.pageCount');
    if(page===null||page>PAGE_LIMIT||pageCount!==null&&pageCount>PAGE_LIMIT)fail('invalid_page',path);
    if(numbers.has(page))fail('duplicate_page',path);numbers.add(page);
    for(const key of queryKeys)if(selected[key]!==identity[key])fail('mixed_query',path+'.query.'+key);
    if(pageCount===null)issue('unknown_page_count',path+'.pageCount');
    const metadata={page,pageCount};
    for(const key of ['bodyRetrievedAt','validationStartedAt','validatedAt','lastModifiedAt','expiresAt']){
      metadata[key]=instant(value[key],path+'.'+key);if(metadata[key]===null)issue('unknown_page_time',path+'.'+key);
    }
    if(value.etag!=null&&(typeof value.etag!=='string'||!value.etag.length||value.etag.length>512))fail('invalid_market_input',path+'.etag');
    metadata.etag=value.etag??null;
    if(value.bodySha256!=null&&(typeof value.bodySha256!=='string'||!/^[a-f0-9]{64}$/.test(value.bodySha256)))fail('invalid_market_input',path+'.bodySha256');
    metadata.bodySha256=value.bodySha256??null;if(metadata.bodySha256===null)issue('unknown_body_digest',path+'.bodySha256');
    metadata.responseCompatibilityDate=value.responseCompatibilityDate??null;
    if(metadata.responseCompatibilityDate===null)issue('unknown_response_version',path+'.responseCompatibilityDate');
    else if(metadata.responseCompatibilityDate!=='2020-01-01')fail('unreviewed_response_version',path+'.responseCompatibilityDate');
    const {lastModifiedAt:observed,bodyRetrievedAt:retrieved,validationStartedAt:started,validatedAt:validated,expiresAt:expires}=metadata;
    if(observed&&retrieved&&observed>retrieved||retrieved&&validated&&retrieved>validated||started&&validated&&started>validated
      ||observed&&expires&&observed>=expires)issue('invalid_page_window',path);
    if(validated&&expires&&validated>=expires)issue('expired_during_collection',path);
    pages.push(metadata);
    if(value.orders==null){issue('missing_page_body',path+'.orders');continue;}
    if(!Array.isArray(value.orders)||orders.length+value.orders.length>ORDER_LIMIT)fail('work_limit',path+'.orders');
    for(const [position,row] of value.orders.entries()){
      const at=path+'.orders.'+position;if(!plain(row))fail('invalid_order',at);
      const required=(key,min)=>{const n=integer(row[key],min,at+'.'+key);if(n===null)fail('invalid_order',at+'.'+key);return n;};
      const id=required('order_id',1),typeId=required('type_id',1),locationId=required('location_id',1),systemId=required('system_id',1),
        remaining=required('volume_remain',0),volume=required('volume_total',1),minimum=required('min_volume',1),duration=required('duration',1),
        issuedAt=instant(row.issued,at+'.issued'),unitCents=priceCents(row.price,at+'.price');
      if(issuedAt===null||typeof row.is_buy_order!=='boolean'||!ranges.includes(row.range)||remaining>volume||minimum>volume)fail('invalid_order',at);
      const expiry=BigInt(Date.parse(issuedAt))+BigInt(duration)*BigInt(DAY);
      if(expiry>253402300799999n)fail('invalid_order',at+'.duration');
      if(ids.has(id))fail('duplicate_order',at+'.order_id');ids.add(id);
      if(locations.has(locationId)&&locations.get(locationId)!==systemId)fail('conflicting_location',at+'.location_id');locations.set(locationId,systemId);
      if(identity.typeId!==null&&typeId!==identity.typeId)fail('mixed_type',at+'.type_id');
      if(identity.orderType==='buy'&&!row.is_buy_order||identity.orderType==='sell'&&row.is_buy_order)fail('mixed_side',at+'.is_buy_order');
      if(observed&&issuedAt>observed||validated&&issuedAt>validated)issue('future_order',at+'.issued');
      orders.push({id,typeId,locationId,systemId,remaining,volume,minimum,unitCents,isBuy:row.is_buy_order,range:row.range,issuedAt,
        expiresAt:new Date(Number(expiry)).toISOString(),page,native:nativeClone(row,budget)});
    }
  }
  pages.sort((a,b)=>a.page-b.page);orders.sort((a,b)=>a.id-b.id);
  const counts=new Set(pages.map(page=>page.pageCount));if(counts.size>1)issue('changing_page_count','book.pages');
  const expected=pages[0]?.pageCount??null;
  if(expected!==null&&(pages.length!==expected||pages.some((page,index)=>page.page!==index+1)))issue('missing_pages','book.pages');
  const observations=new Set(pages.map(page=>page.lastModifiedAt));if(observations.size>1)issue('mixed_page_generation','book.pages');
  const latest=key=>pages.every(page=>page[key]!==null)&&pages.length?pages.map(page=>page[key]).sort()[pages.length-1]:null;
  const earliest=key=>pages.every(page=>page[key]!==null)&&pages.length?pages.map(page=>page[key]).sort()[0]:null;
  issues.sort((a,b)=>compare(a.path,b.path)||compare(a.code,b.code));
  return {version:INDUSTRIAL_MARKET_VERSION,kind:'industrial-order-book',status:issues.length?'incomplete':'observed',
    source:{provider:'esi-orders',query:identity,pages,observedAt:observations.size===1?pages[0]?.lastModifiedAt??null:null,
      validatedAt:latest('validatedAt'),validUntil:earliest('expiresAt')},orders,issues};
}

function requestInput(value){
  object(value,['version','basis','quantity','asOf','station','repackaged','distanceProfile','charges'],'request');
  if(value.version!==INDUSTRIAL_MARKET_VERSION)fail('unsupported_version','request.version');
  if(value.basis!=='acquisition'&&value.basis!=='net-sale')fail('unsupported_quote_basis','request.basis');
  if(value.repackaged!=null&&typeof value.repackaged!=='boolean')fail('invalid_market_input','request.repackaged');
  let station=null;if(value.station!=null){
    object(value.station,['id','systemId','regionId','kind'],'request.station');
    if(value.station.kind!=null&&!['npc-station','structure'].includes(value.station.kind))fail('invalid_market_input','request.station.kind');
    station={id:integer(value.station.id,1,'request.station.id'),systemId:integer(value.station.systemId,1,'request.station.systemId'),
      regionId:integer(value.station.regionId,1,'request.station.regionId'),kind:value.station.kind??null};
  }
  let distanceProfile=null;if(value.distanceProfile!=null){
    object(value.distanceProfile,['id','distances'],'request.distanceProfile');
    if(!token(value.distanceProfile.id)||!Array.isArray(value.distanceProfile.distances)||value.distanceProfile.distances.length>ORDER_LIMIT)fail('invalid_market_input','request.distanceProfile');
    const seen=new Set(),distances=Array.from(value.distanceProfile.distances,row=>{
      object(row,['systemId','jumps'],'request.distanceProfile.distances');const systemId=integer(row.systemId,1,'request.distanceProfile.systemId');
      if(systemId===null||seen.has(systemId))fail('invalid_distance','request.distanceProfile');seen.add(systemId);
      return {systemId,jumps:integer(row.jumps,0,'request.distanceProfile.jumps')};
    }).sort((a,b)=>a.systemId-b.systemId);distanceProfile={id:value.distanceProfile.id,distances};
  }
  let charges=null;if(value.charges!=null){
    object(value.charges,['id','contextKey','feesCents','alternativeTransportCents','observedAt','validUntil'],'request.charges');
    if(value.charges.id!=null&&!token(value.charges.id)||value.charges.contextKey!=null&&(typeof value.charges.contextKey!=='string'||value.charges.contextKey.length>2*1024*1024))fail('invalid_market_input','request.charges');
    charges={id:value.charges.id??null,contextKey:value.charges.contextKey??null,feesCents:integer(value.charges.feesCents,0,'request.charges.feesCents'),
      alternativeTransportCents:integer(value.charges.alternativeTransportCents,0,'request.charges.alternativeTransportCents'),
      observedAt:instant(value.charges.observedAt,'request.charges.observedAt'),validUntil:instant(value.charges.validUntil,'request.charges.validUntil')};
    if(value.basis==='acquisition'&&charges.alternativeTransportCents>0)fail('unexpected_alternative_transport','request.charges.alternativeTransportCents');
  }
  return {basis:value.basis,quantity:integer(value.quantity,1,'request.quantity'),asOf:instant(value.asOf,'request.asOf'),station,
    repackaged:value.repackaged??null,distanceProfile,charges};
}

export function quoteIndustrialOrders(packet,request){
  const book=normalizeIndustrialOrderBook(packet),input=requestInput(request),issues=book.issues.map(row=>({...row})),fills=[],steps=[];
  const issue=(code,path)=>issues.push({code,path});
  const result={version:INDUSTRIAL_MARKET_VERSION,kind:'industrial-market-estimate',policy:'staged-price-levels-v1',moneyUnit:'ISK-cent',unitScale:100,
    status:'incomplete',basis:input.basis,quantity:input.quantity,asOf:input.asOf,station:input.station,repackaged:input.repackaged,
    distanceProfile:input.distanceProfile,source:book.source,depth:{filledQuantity:0,shortfallQuantity:input.quantity,fillsGrossCents:0},
    fills,steps,fillsVwap:null,grossCents:null,totalCents:null,chargeContextKey:null,charges:input.charges,quote:null,issues};
  const finish=()=>{issues.sort((a,b)=>compare(a.path,b.path)||compare(a.code,b.code));return result;};
  if(input.station?.kind==='structure'||input.repackaged===false){result.status='unsupported';issue('unsupported_execution','request');return finish();}
  if(input.quantity===null)issue('unknown_quantity','request.quantity');if(input.asOf===null)issue('unknown_valuation_time','request.asOf');
  if(input.repackaged===null)issue('unknown_item_state','request.repackaged');
  if(!input.station||Object.values(input.station).includes(null))issue('unknown_execution_station','request.station');
  if(book.status!=='observed'||issues.length)return finish();
  const {station,asOf,basis}=input,identity=book.source.query;
  if(station.id<60000000||station.id>=64000000){result.status='unsupported';issue('unsupported_execution_station','request.station.id');return finish();}
  if(station.regionId!==identity.regionId)issue('region_mismatch','request.station.regionId');
  if(identity.orderType!=='all'&&identity.orderType!==(basis==='acquisition'?'sell':'buy'))issue('book_side_mismatch','book.query.orderType');
  if(asOf<book.source.validatedAt)issue('future_book','book.source.validatedAt');
  if(asOf>=book.source.validUntil)issue('expired_book','book.source.validUntil');
  if(issues.length)return finish();
  const distances=new Map(input.distanceProfile?.distances.map(row=>[row.systemId,row.jumps])??[]),candidates=[],unknownRange=[];
  if(distances.get(station.systemId)!=null&&distances.get(station.systemId)!==0)fail('invalid_distance','request.distanceProfile');
  for(const row of book.orders){
    if(row.locationId===station.id&&row.systemId!==station.systemId)fail('station_system_mismatch','request.station');
    if(!row.remaining||row.expiresAt<=asOf||row.isBuy!==(basis==='net-sale'))continue;
    let eligible;
    if(basis==='acquisition'||row.range==='station')eligible=row.locationId===station.id;
    else if(row.range==='region')eligible=true;
    else if(row.range==='solarsystem')eligible=row.systemId===station.systemId;
    else if(row.systemId===station.systemId)eligible=true;
    else{
      const jumps=distances.get(row.systemId);
      if(jumps==null){unknownRange.push(row);continue;}
      if(jumps===0)fail('invalid_distance','request.distanceProfile');eligible=jumps<=Number(row.range);
    }
    if(eligible)candidates.push(row);
  }
  candidates.sort((a,b)=>(basis==='acquisition'?compare(a.unitCents,b.unitCents):compare(b.unitCents,a.unitCents))||compare(a.issuedAt,b.issuedAt)||compare(a.id,b.id));
  let remaining=input.quantity,gross=0n,expiry=book.source.validUntil;
  for(const row of candidates){
    if(!remaining)break;
    const quantity=Math.min(remaining,row.remaining),minimum=row.isBuy?Math.min(row.minimum,row.remaining):row.minimum;
    // Never fabricate a fill below the order's effective minimum; this greedy baseline is not a minimum-lot optimiser.
    if(quantity<minimum)continue;
    const amount=BigInt(quantity)*BigInt(row.unitCents);gross+=amount;
    fills.push({orderId:row.id,page:row.page,quantity,unitCents:row.unitCents,totalCents:money(amount,'fills.totalCents'),native:row.native});
    const previous=steps[steps.length-1];if(previous?.unitCents===row.unitCents){previous.quantity+=quantity;previous.orderIds.push(row.id);}
    else steps.push({unitCents:row.unitCents,quantity,orderIds:[row.id]});
    remaining-=quantity;if(row.expiresAt<expiry)expiry=row.expiresAt;
  }
  // A cheaper bid sorts after a complete sale. Ties can still change fill identity and expiry.
  for(const row of unknownRange){
    if(remaining||row.unitCents>=fills[fills.length-1].unitCents)issue('unknown_order_range','orders.'+row.id+'.range');
  }
  result.depth={filledQuantity:input.quantity-remaining,shortfallQuantity:remaining,fillsGrossCents:money(gross,'depth.fillsGrossCents')};
  // Keep fractional cents exact and use only matched units. Unknown range can change which prices fill.
  if(!issues.length&&result.depth.filledQuantity>0)result.fillsVwap={numeratorCents:result.depth.fillsGrossCents,denominatorUnits:result.depth.filledQuantity};
  if(remaining)issue('insufficient_depth','depth');if(issues.length)return finish();
  result.grossCents=money(gross,'grossCents');
  const contextKey=JSON.stringify({version:INDUSTRIAL_MARKET_VERSION,policy:result.policy,basis,quantity:input.quantity,asOf,station,
    repackaged:input.repackaged,distanceProfile:input.distanceProfile,source:book.source,fills});
  if(contextKey.length>2*1024*1024)fail('work_limit','chargeContextKey');result.chargeContextKey=contextKey;
  const charges=input.charges;
  if(!charges){issue('unknown_charges','request.charges');return finish();}
  if(charges.contextKey!==contextKey)issue('charge_context_mismatch','request.charges.contextKey');
  for(const key of ['id','feesCents','alternativeTransportCents','observedAt','validUntil'])if(charges[key]===null)issue('unknown_charge_input','request.charges.'+key);
  if(charges.observedAt&&charges.validUntil){
    if(charges.observedAt>=charges.validUntil)issue('invalid_charge_window','request.charges');
    if(charges.observedAt>asOf)issue('future_charges','request.charges.observedAt');if(charges.validUntil<=asOf)issue('expired_charges','request.charges.validUntil');
  }
  if(issues.length)return finish();
  const deductions=BigInt(charges.feesCents)+BigInt(charges.alternativeTransportCents);
  result.totalCents=money(basis==='acquisition'?gross+deductions:gross-deductions,'totalCents');
  if(charges.validUntil<expiry)expiry=charges.validUntil;
  result.status='estimated';result.quote={kind:'esi-orders-with-declared-charges',basis,typeId:identity.typeId,quantity:input.quantity,
    totalCents:result.totalCents,site:'station-'+station.id,observedAt:book.source.observedAt,validUntil:expiry};return finish();
}
