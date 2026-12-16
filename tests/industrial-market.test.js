import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {fileURLToPath} from 'node:url';
import {runInNewContext} from 'node:vm';
import {build} from 'esbuild';
import {normalizeIndustrialOrderBook,quoteIndustrialOrders,IndustrialMarketError} from '../industrial-market.js';

// Synthetic books and declared charges. No fixture here claims an actual executable price or a captured complete book.
const stamp='2026-12-02T10:00:00.000Z',received='2026-12-02T10:01:00.000Z',asOf='2026-12-02T10:02:00.000Z',expiry='2026-12-02T10:05:00.000Z';
const station={id:60000001,systemId:30000001,regionId:10000001,kind:'npc-station'};
const identity={regionId:station.regionId,typeId:34,orderType:'all',tenant:'tranquility',compatibilityDate:'2026-11-19',language:'en'};
function order(id=1,edit={}){
  return {order_id:id,type_id:34,location_id:station.id,system_id:station.systemId,volume_total:100,volume_remain:100,min_volume:1,
    price:2,is_buy_order:false,duration:90,issued:'2026-12-01T10:00:00Z',range:'station',...edit};
}
function page(orders,number=1,count=1){
  return {query:{...identity,page:number},pageCount:count,orders,bodyRetrievedAt:received,validationStartedAt:stamp,validatedAt:received,
    lastModifiedAt:stamp,expiresAt:expiry,etag:'"synthetic-page-'+number+'"',bodySha256:String(number).padStart(64,'0'),responseCompatibilityDate:'2020-01-01'};
}
const book=(orders=[order()])=>({version:1,query:{...identity},pages:[page(orders)]});
const request=(edit={})=>({version:1,basis:'acquisition',quantity:10,asOf,station:{...station},repackaged:true,...edit});
function withCharges(packet,input,edit={}){
  const result=quoteIndustrialOrders(packet,input);
  return {...input,charges:{id:'declared-charges',contextKey:result.chargeContextKey,feesCents:0,alternativeTransportCents:0,
    observedAt:stamp,validUntil:expiry,...edit}};
}
const price=(packet=book(),input=request(),charges={})=>quoteIndustrialOrders(packet,withCharges(packet,input,charges));
const codes=result=>result.issues.map(issue=>issue.code);
const fails=(fn,code)=>assert.throws(fn,error=>error instanceof IndustrialMarketError&&error.code===code);
const freeze=value=>{if(value&&typeof value==='object'){Object.freeze(value);Object.values(value).forEach(freeze);}return value;};

test('normalization keeps native prices, depth, additive fields and dated request/response identities separately',()=>{
  const row=order(1,{price:1.01,future_field:{unreviewed:[1,'x',true]}}),packet=book([row]),result=normalizeIndustrialOrderBook(packet);
  assert.equal(result.status,'observed');assert.equal(result.orders[0].unitCents,101);assert.deepEqual(result.orders[0].native,row);
  assert.notEqual(result.orders[0].native.future_field,row.future_field);
  assert.equal(result.source.query.compatibilityDate,'2026-11-19');assert.equal(result.source.pages[0].responseCompatibilityDate,'2020-01-01');
  assert.equal(result.source.observedAt,stamp);assert.equal(result.source.validatedAt,received);
});

test('acquisition uses exact depth and explicit charges without an invented average or one-limit execution claim',()=>{
  const packet=book([order(2,{price:1.25,volume_remain:7}),order(1,{price:1.01,volume_remain:3})]);
  const result=price(packet,request(),{feesCents:11});
  assert.equal(result.status,'estimated');assert.equal(result.grossCents,1178);assert.equal(result.totalCents,1189);
  assert.deepEqual(result.fills.map(row=>[row.orderId,row.quantity,row.totalCents]),[[1,3,303],[2,7,875]]);
  assert.deepEqual(result.steps,[{unitCents:101,quantity:3,orderIds:[1]},{unitCents:125,quantity:7,orderIds:[2]}]);
  assert.equal(result.policy,'staged-price-levels-v1');assert.equal(result.quote.kind,'esi-orders-with-declared-charges');
  assert.equal(Object.hasOwn(result.quote,'unitCents'),false);assert.equal(result.quote.site,'station-'+station.id);
});

test('gross VWAP preserves fractional cents across levels and excludes fees and transport',()=>{
  for(const basis of ['acquisition','net-sale']){
    const is_buy_order=basis==='net-sale',packet=book([order(1,{is_buy_order,price:1.01,volume_remain:2}),
      order(2,{is_buy_order,price:1.02,volume_remain:1})]),input=request({basis,quantity:3});
    const before=quoteIndustrialOrders(packet,input),after=price(packet,input,{feesCents:5,alternativeTransportCents:is_buy_order?7:0});
    assert.deepEqual(before.fillsVwap,{numeratorCents:304,denominatorUnits:3});assert.equal(before.totalCents,null);
    assert.deepEqual(after.fillsVwap,before.fillsVwap);assert.equal(after.totalCents,is_buy_order?292:309);
    assert.equal(Object.hasOwn(after.quote,'unitCents'),false);
  }
});

test('partial VWAP covers only eligible fills and never prices the unfilled quantity',()=>{
  const packet=book([order(1,{price:1,volume_remain:1}),order(2,{price:2,volume_remain:3}),
    order(3,{price:0.5,location_id:60000002})]);
  const result=price(packet);
  assert.deepEqual(result.fillsVwap,{numeratorCents:700,denominatorUnits:4});
  assert.equal(result.depth.shortfallQuantity,6);assert.equal(result.grossCents,null);
  assert.equal(result.totalCents,null);assert.equal(result.quote,null);
  assert.equal(price(book([])).fillsVwap,null);assert.equal(price(packet,request({asOf:expiry})).fillsVwap,null);
});

test('unresolved buy range withholds VWAP even when other orders cover the whole sale',()=>{
  const packet=book([order(1,{is_buy_order:true,price:3,location_id:60000002,system_id:30000002,range:'1'}),order(2,{is_buy_order:true})]);
  const result=price(packet,request({basis:'net-sale'}));
  assert.equal(result.depth.filledQuantity,10);assert.equal(result.fillsVwap,null);assert.equal(result.quote,null);
});

test('net sale values owned materials after declared fees and alternative-sale transport',()=>{
  const packet=book([order(1,{is_buy_order:true,price:3,volume_remain:4}),order(2,{is_buy_order:true,price:2,volume_remain:6})]);
  const result=price(packet,request({basis:'net-sale'}),{feesCents:120,alternativeTransportCents:80});
  assert.equal(result.grossCents,2400);assert.equal(result.totalCents,2200);assert.equal(result.status,'estimated');
  assert.equal(result.quote.basis,'net-sale');assert.equal(result.fills[0].orderId,1);
});

test('no charges, unknown fees or unknown alternative transport never become a zero deduction',()=>{
  const packet=book(),input=request(),unpriced=quoteIndustrialOrders(packet,input);
  assert.equal(unpriced.grossCents,2000);assert.equal(unpriced.totalCents,null);assert.equal(unpriced.quote,null);
  assert.ok(codes(unpriced).includes('unknown_charges'));assert.ok(unpriced.chargeContextKey);
  for(const field of ['id','feesCents','alternativeTransportCents','observedAt','validUntil']){
    const result=price(packet,input,{[field]:null});assert.equal(result.totalCents,null);assert.ok(codes(result).includes('unknown_charge_input'),field);
  }
});

test('explicit zero charges are known, while negative net proceeds are retained without clamping',()=>{
  assert.equal(price().totalCents,2000);
  const result=price(book([order(1,{is_buy_order:true,price:0.01})]),request({basis:'net-sale'}),{feesCents:11});
  assert.equal(result.status,'estimated');assert.equal(result.grossCents,10);assert.equal(result.totalCents,-1);
});

test('production logistics cannot be smuggled into an acquisition quote as alternative-sale transport',()=>{
  fails(()=>price(book(),request(),{alternativeTransportCents:1}),'unexpected_alternative_transport');
});

test('partial depth retains only the observed partial arithmetic and cannot produce a complete monetary quote',()=>{
  const result=price(book([order(1,{volume_remain:4})]));
  assert.equal(result.status,'incomplete');assert.deepEqual(result.depth,{filledQuantity:4,shortfallQuantity:6,fillsGrossCents:800});
  assert.equal(result.grossCents,null);assert.equal(result.totalCents,null);assert.equal(result.quote,null);assert.equal(result.chargeContextKey,null);
});

test('a complete empty book is absence of depth, not a free acquisition or zero opportunity value',()=>{
  for(const basis of ['acquisition','net-sale']){const result=price(book([]),request({basis}));assert.equal(result.quote,null);assert.ok(codes(result).includes('insufficient_depth'));}
});

test('a multi-page book requires all numbered pages with a common generation, allowing distinct ETags',()=>{
  const packet={version:1,query:{...identity},pages:[page([order(2)],2,2),page([order(1)],1,2)]};
  assert.equal(normalizeIndustrialOrderBook(packet).status,'observed');assert.equal(price(packet).status,'estimated');
  const shuffled=structuredClone(packet);shuffled.pages.reverse();assert.deepEqual(price(packet),price(shuffled));
  packet.pages.pop();assert.ok(codes(normalizeIndustrialOrderBook(packet)).includes('missing_pages'));assert.equal(price(packet).totalCents,null);
});

test('missing or changing X-Pages metadata, extra pages and holes never establish completeness',()=>{
  for(const edit of [p=>p.pages[0].pageCount=null,p=>p.pages.push(page([order(2)],2,2)),
    p=>{p.pages[0].pageCount=2;p.pages.push(page([order(2)],3,2));},p=>p.pages.push(page([order(2)],2,1))]){
    const packet=book();edit(packet);assert.equal(normalizeIndustrialOrderBook(packet).status,'incomplete');assert.equal(price(packet).quote,null);
  }
});

test('mixed page generations remain incomplete even if all pages and quantities are present',()=>{
  const packet={version:1,query:{...identity},pages:[page([order(1)],1,2),page([order(2)],2,2)]};
  packet.pages[1].lastModifiedAt='2026-12-02T10:00:01Z';assert.ok(codes(normalizeIndustrialOrderBook(packet)).includes('mixed_page_generation'));
  assert.equal(price(packet).grossCents,null);
});

test('body retrieval and latest validation stay distinct after reuse; a missing reused body is not empty data',()=>{
  const packet=book();packet.pages[0].validationStartedAt='2026-12-02T10:01:10Z';packet.pages[0].validatedAt='2026-12-02T10:01:11Z';
  const result=price(packet);assert.equal(result.status,'estimated');assert.equal(result.source.pages[0].bodyRetrievedAt,received);
  assert.equal(result.quote.observedAt,stamp);assert.equal(result.quote.validUntil,expiry);
  packet.pages[0].orders=null;assert.ok(codes(normalizeIndustrialOrderBook(packet)).includes('missing_page_body'));assert.equal(price(packet).quote,null);
});

test('unknown page times/digest/version remain incomplete; invalid observed windows are never priced',()=>{
  for(const key of ['lastModifiedAt','expiresAt','validatedAt','bodyRetrievedAt','validationStartedAt','bodySha256','responseCompatibilityDate']){
    const packet=book();delete packet.pages[0][key];assert.equal(price(packet).totalCents,null,key);
  }
  for(const edit of [p=>p.bodyRetrievedAt='2026-12-02T09:59:00Z',p=>p.validatedAt=stamp,
    p=>p.validationStartedAt=expiry,p=>p.expiresAt=received]){
    const packet=book();edit(packet.pages[0]);assert.equal(price(packet).totalCents,null);
  }
});

test('different resource expiries intersect, and valuation at expiry or before latest validation is incomplete',()=>{
  const packet={version:1,query:{...identity},pages:[page([order(1)],1,2),page([order(2)],2,2)]};
  packet.pages[1].expiresAt='2026-12-02T10:03:00Z';assert.equal(price(packet).quote.validUntil,'2026-12-02T10:03:00.000Z');
  for(const time of ['2026-12-02T10:03:00Z','2026-12-02T10:00:59Z'])assert.equal(price(packet,request({asOf:time})).quote,null);
});

test('future/expired charges and nonpositive declared validity windows cannot produce net or all-in amounts',()=>{
  for(const edit of [{observedAt:expiry},{validUntil:asOf},{observedAt:expiry,validUntil:stamp}])assert.equal(price(book(),request(),edit).totalCents,null);
  assert.equal(price(book(),request(),{validUntil:'2026-12-02T10:04:00Z'}).quote.validUntil,'2026-12-02T10:04:00.000Z');
});

test('changing quantity, location, price, provenance or distance assumptions invalidates reused declared charges',()=>{
  for(const mutate of [(p,r)=>r.quantity=9,(p,r)=>r.station.id=60000002,(p,r)=>p.pages[0].orders[0].price=3,
    (p,r)=>p.pages[0].etag='"new"',(p,r)=>r.distanceProfile={id:'new-map',distances:[]}]){
    const packet=book([order(1),order(2,{location_id:60000002})]),input=withCharges(packet,request());mutate(packet,input);
    const result=quoteIndustrialOrders(packet,input);assert.equal(result.totalCents,null);assert.ok(codes(result).includes('charge_context_mismatch'));
  }
});

test('acquisition uses sell orders only at the independently selected NPC station',()=>{
  const packet=book([order(1,{price:1,location_id:60000002}),order(2,{price:0.01,is_buy_order:true}),order(3,{price:3})]);
  const result=price(packet);assert.equal(result.totalCents,3000);assert.deepEqual(result.fills.map(row=>row.orderId),[3]);
});

test('station and system buy-order ranges do not reach other locations by assumption',()=>{
  const packet=book([order(1,{is_buy_order:true,price:20,location_id:60000002,range:'station'}),
    order(2,{is_buy_order:true,price:10,location_id:60000003,system_id:30000002,range:'solarsystem'}),
    order(3,{is_buy_order:true,price:2,location_id:60000004,range:'solarsystem'})]);
  assert.deepEqual(price(packet,request({basis:'net-sale'})).fills.map(row=>row.orderId),[3]);
});

test('regional and numeric buy ranges use the execution region and explicit shortest-jump observations',()=>{
  const packet=book([order(1,{is_buy_order:true,price:3,location_id:60000002,system_id:30000002,range:'2'}),
    order(2,{is_buy_order:true,price:2,location_id:60000003,system_id:30000003,range:'region'})]);
  for(const [jumps,expected] of [[2,1],[3,2]]){
    const result=price(packet,request({basis:'net-sale',distanceProfile:{id:'declared-map',distances:[{systemId:30000002,jumps}]}}));
    assert.equal(result.fills[0].orderId,expected);assert.equal(result.status,'estimated');
  }
});

test('unknown remote eligibility blocks a complete net quote instead of ignoring a possibly better buyer',()=>{
  const packet=book([order(1,{is_buy_order:true,price:3,location_id:60000002,system_id:30000002,range:'1'}),order(2,{is_buy_order:true})]);
  for(const distanceProfile of [undefined,{id:'unknown-map',distances:[{systemId:30000002,jumps:null}]}]){
    const result=price(packet,request({basis:'net-sale',distanceProfile}));assert.ok(codes(result).includes('unknown_order_range'));assert.equal(result.totalCents,null);
  }
});

const remoteBid=(id,price)=>order(id,{is_buy_order:true,price,location_id:60000002,system_id:30000002,range:'1'});

test('unknown bids below the last filled price cannot change a complete multi-level sale',()=>{
  const bids=[order(1,{is_buy_order:true,price:4,volume_remain:3}),order(2,{is_buy_order:true,price:2})];
  const input=request({basis:'net-sale'}),expected=price(book(bids),input);
  for(const distanceProfile of [undefined,{id:'unknown-map',distances:[{systemId:30000002,jumps:null}]}]){
    const result=price(book([remoteBid(3,1.99),...bids,remoteBid(4,1)]),{...input,distanceProfile});
    assert.equal(result.status,'estimated');assert.deepEqual(result.issues,[]);
    for(const key of ['fills','steps','fillsVwap','grossCents','totalCents','quote'])assert.deepEqual(result[key],expected[key]);
  }
});

test('equal or better unknown bids block a full sale while cheaper ones do not add issues',()=>{
  for(const amount of [2,2.01]){
    const result=price(book([remoteBid(1,amount),remoteBid(2,1),order(3,{is_buy_order:true})]),request({basis:'net-sale'}));
    assert.deepEqual(result.issues,[{code:'unknown_order_range',path:'orders.1.range'}]);
    assert.equal(result.fillsVwap,null);assert.equal(result.grossCents,null);assert.equal(result.totalCents,null);
  }
});

test('any unknown range matters with a shortfall, including no known fills',()=>{
  for(const volume_remain of [0,3]){
    const packet=book([remoteBid(1,1),order(2,{is_buy_order:true,volume_remain})]);
    const result=price(packet,request({basis:'net-sale'}));
    assert.ok(codes(result).includes('unknown_order_range'));assert.ok(codes(result).includes('insufficient_depth'));
    assert.equal(result.fillsVwap,null);assert.equal(result.totalCents,null);
  }
});

test('numeric range covers the same system without a map while contradictory zero-jump declarations reject',()=>{
  assert.equal(price(book([order(1,{is_buy_order:true,range:'1'})]),request({basis:'net-sale'})).status,'estimated');
  for(const row of [{systemId:station.systemId,jumps:1},{systemId:30000002,jumps:0}]){
    const packet=book([order(1,{is_buy_order:true,range:'1',system_id:row.systemId,location_id:60000002})]);
    fails(()=>price(packet,request({basis:'net-sale',distanceProfile:{id:'bad',distances:[row]}})),'invalid_distance');
  }
});

test('minimum buy volume prevents invalid partial fills and shrinks to remaining volume on an exhausted order',()=>{
  const packet=book([order(1,{is_buy_order:true,price:9,min_volume:20}),order(2,{is_buy_order:true,price:3,min_volume:20,volume_remain:6}),
    order(3,{is_buy_order:true,price:2})]);
  const result=price(packet,request({basis:'net-sale'}));assert.deepEqual(result.fills.map(row=>[row.orderId,row.quantity]),[[2,6],[3,4]]);
  assert.equal(result.grossCents,2600);
});

test('greedy minimum-lot shortfalls remain incomplete even when another allocation could fill the whole request',()=>{
  const packet=book([order(1,{is_buy_order:true,price:3,volume_remain:6}),order(2,{is_buy_order:true,price:2,min_volume:5})]);
  const result=price(packet,request({basis:'net-sale'}));assert.equal(result.depth.shortfallQuantity,4);assert.equal(result.totalCents,null);
});

test('expired, depleted and future-issued orders cannot provide valid observed depth',()=>{
  const result=price(book([order(1,{volume_remain:0}),order(2,{issued:'2026-11-01T10:00:00Z',duration:1})]));assert.equal(result.quote,null);
  for(const issued of ['2026-12-02T10:00:01Z','2026-12-02T10:01:01Z']){const packet=book([order(1,{issued})]);assert.ok(codes(normalizeIndustrialOrderBook(packet)).includes('future_order'));}
});

test('an order expiry before the HTTP expiry bounds the resulting quote',()=>{
  const packet=book([order(1,{issued:'2026-12-01T10:03:00Z',duration:1})]);
  assert.equal(price(packet).quote.validUntil,'2026-12-02T10:03:00.000Z');
});

test('ties use deterministic issuance/ID ordering and equal price fills are staged together',()=>{
  const rows=[order(3,{volume_remain:3}),order(1,{volume_remain:3,issued:'2026-12-01T11:00:00Z'}),order(2,{volume_remain:4})];
  const left=price(book(rows)),right=price(book([...rows].reverse()));assert.deepEqual(left,right);
  assert.deepEqual(left.fills.map(row=>row.orderId),[2,3,1]);assert.deepEqual(left.steps,[{unitCents:200,quantity:10,orderIds:[2,3,1]}]);
});

test('duplicates and conflicting IDs/pages/locations reject rather than deduplicating an ambiguous generation',()=>{
  fails(()=>normalizeIndustrialOrderBook(book([order(1),order(1)])),'duplicate_order');
  fails(()=>normalizeIndustrialOrderBook({version:1,query:{...identity},pages:[page([order(1)]),page([order(2)])]}),'duplicate_page');
  fails(()=>normalizeIndustrialOrderBook(book([order(1),order(2,{system_id:30000002})])),'conflicting_location');
  fails(()=>price(book(),request({station:{...station,systemId:30000002}})),'station_system_mismatch');
});

test('mixed query identities, types and native sides cannot be laundered into the selected book',()=>{
  for(const [key,value] of Object.entries({regionId:10000002,typeId:35,orderType:'buy',tenant:'serenity',compatibilityDate:'2020-01-01',language:'de'})){
    const packet=book();packet.pages[0].query[key]=value;fails(()=>normalizeIndustrialOrderBook(packet),'mixed_query');
  }
  fails(()=>normalizeIndustrialOrderBook(book([order(1,{type_id:35})])),'mixed_type');
  const packet=book();packet.query.orderType='buy';packet.pages[0].query.orderType='buy';fails(()=>normalizeIndustrialOrderBook(packet),'mixed_side');
});

test('the wrong side/region and unknown query observations cannot produce a quote',()=>{
  const packet=book();packet.query.orderType='sell';packet.pages[0].query.orderType='sell';
  assert.ok(codes(price(packet,request({basis:'net-sale'}))).includes('book_side_mismatch'));
  assert.ok(codes(price(book(),request({station:{...station,regionId:10000002}}))).includes('region_mismatch'));
  const unknown=book();unknown.query.typeId=null;unknown.pages[0].query.typeId=null;assert.equal(price(unknown).quote,null);
});

test('unreviewed compatibility/tenant/language/response versions reject without globally advancing consumers',()=>{
  for(const [field,value,code] of [['tenant','serenity','unsupported_tenant'],['compatibilityDate','2026-12-02','unreviewed_compatibility'],['language','de','unsupported_language']]){
    const packet=book();packet.query[field]=value;fails(()=>normalizeIndustrialOrderBook(packet),code);
  }
  const packet=book();packet.pages[0].responseCompatibilityDate='2026-11-19';fails(()=>normalizeIndustrialOrderBook(packet),'unreviewed_response_version');
});

test('structures, unpackaged items and unconfirmed locations remain unsupported or unknown',()=>{
  for(const edit of [{station:{...station,kind:'structure'}},{station:{...station,id:1000000000001}},{repackaged:false}])assert.equal(price(book(),request(edit)).status,'unsupported');
  for(const edit of [{station:null},{station:{...station,kind:null}},{repackaged:null},{quantity:null},{asOf:null}])assert.equal(price(book(),request(edit)).quote,null);
});

test('monetary conversion is exact for decimal cents and rejects rounding, coercion and unsafe magnitudes',()=>{
  for(const [native,cents] of [[0.01,1],[0.29,29],[1.01,101],[9.99,999],[100,10000]])assert.equal(price(book([order(1,{price:native})]),request({quantity:1})).grossCents,cents);
  for(const native of [0.001,1.0000000000000002,1e-7])fails(()=>price(book([order(1,{price:native})])),'unsupported_price_precision');
  for(const native of [0,-1,Infinity,NaN,'2',null])fails(()=>price(book([order(1,{price:native})])),'invalid_price');
  fails(()=>price(book([order(1,{price:90071992547409.92})])),'unsafe_money');
});

test('unsafe money products, sums and declared deductions fail without lossy floating arithmetic',()=>{
  fails(()=>price(book([order(1,{price:90071992547409.9})])),'unsafe_money');
  fails(()=>price(book(),request(),{feesCents:Number.MAX_SAFE_INTEGER}),'unsafe_money');
  fails(()=>price(book([order(1,{is_buy_order:true,price:0.01})]),request({basis:'net-sale'}),
    {feesCents:Number.MAX_SAFE_INTEGER,alternativeTransportCents:Number.MAX_SAFE_INTEGER}),'unsafe_money');
});

test('known native IDs, depth, range, booleans and required fields enforce semantic domains',()=>{
  for(const patch of [{order_id:2**53},{type_id:'34'},{volume_remain:-1},{volume_remain:101},{volume_total:0},{min_volume:101},
    {is_buy_order:'false'},{range:1},{range:'unknown'},{duration:0},{duration:Number.MAX_SAFE_INTEGER},{issued:null}]){
    assert.throws(()=>normalizeIndustrialOrderBook(book([order(1,patch)])),IndustrialMarketError);
  }
  for(const key of Object.keys(order())){const row=order();delete row[key];assert.throws(()=>normalizeIndustrialOrderBook(book([row])),IndustrialMarketError,key);}
});

test('real calendar dates, explicit zones, time precision and offsets are checked without Date.parse lenience',()=>{
  for(const time of ['Dec 2 2026 10:02Z','2026-02-30T10:02:00Z','2026-12-02T10:02:00','2026-12-02T24:00:00Z',
    '2026-12-02T10:02:00.0001Z','2026-12-02T10:02:00+14:01'])fails(()=>price(book(),request({asOf:time})),'invalid_timestamp');
  assert.deepEqual(price(book(),request({asOf:'2026-12-02T07:02:00-03:00'})),price());
});

test('unexpected fields, malformed charges and distance rows fail explicitly',()=>{
  for(const edit of [{version:2},{basis:'average'},{quantity:-1},{quantity:'10'},{repackaged:'true'},{unknown:true},
    {distanceProfile:{id:'map',distances:[{systemId:30000002,jumps:-1}]}},
    {distanceProfile:{id:'map',distances:[{systemId:30000002,jumps:1},{systemId:30000002,jumps:2}]}}]){
    assert.throws(()=>price(book(),request(edit)),IndustrialMarketError);
  }
  for(const edit of [{feesCents:1.1},{feesCents:-1},{feesCents:'1'},{rate:0.03},{kind:'esi'}])assert.throws(()=>price(book(),request(),edit),IndustrialMarketError);
});

test('sparse distance declarations fail with a typed market error',()=>{
  fails(()=>price(book(),request({distanceProfile:{id:'bad',distances:Array(1)}})),'invalid_market_input');
});

test('native field names count towards the same text budget as values',()=>{
  const extension={['x'.repeat(2*1024*1024)]:1};
  fails(()=>normalizeIndustrialOrderBook(book([order(1,{extension})])),'work_limit');
});

test('bounded work and native extension validation reject oversized or non-JSON inputs',()=>{
  const packet=book();packet.pages=Array.from({length:101},()=>page([]));fails(()=>normalizeIndustrialOrderBook(packet),'invalid_market_input');
  fails(()=>normalizeIndustrialOrderBook(book(Array.from({length:10001},(_,index)=>order(index+1)))),'work_limit');
  fails(()=>normalizeIndustrialOrderBook(book([order(1,{extension:undefined})])),'invalid_native_extension');
  for(const extension of [new Date(stamp),/native/,Array(1),Object.assign(Array(1),{extra:1})])fails(()=>normalizeIndustrialOrderBook(book([order(1,{extension})])),'invalid_native_extension');
  const cyclic={};cyclic.self=cyclic;fails(()=>normalizeIndustrialOrderBook(book([order(1,{extension:cyclic})])),'work_limit');
});

test('normalization and quoting are immutable, JSON-safe and do not inspect clocks, credentials, DOM or inventory',()=>{
  const packet=freeze(book()),input=freeze(withCharges(packet,request()));const before=JSON.stringify({packet,input});
  const result=quoteIndustrialOrders(packet,input);assert.equal(JSON.stringify({packet,input}),before);assert.deepEqual(JSON.parse(JSON.stringify(result)),result);
  for(const field of ['wallet','inventory','characterId','profit','margin','ranking','storage'])assert.equal(Object.hasOwn(result,field),false);
});

test('retained observed native records preserve their original values without claiming the sampled subset is a complete book',async()=>{
  const evidence=JSON.parse(await readFile(new URL('./fixtures/industrial-esi/2026-11-19/responses.json',import.meta.url),'utf8'));
  const records=evidence.resources['orders-first-page'].samples.map(sample=>sample.record);
  const packet=book(records);packet.pages[0].lastModifiedAt='2026-11-30T12:57:16Z';packet.pages[0].bodyRetrievedAt='2026-11-30T13:00:33.328Z';
  packet.pages[0].validationStartedAt='2026-11-30T13:00:32Z';packet.pages[0].validatedAt='2026-11-30T13:00:33.328Z';
  packet.pages[0].expiresAt='2026-11-30T13:02:16Z';packet.pages[0].pageCount=null;
  const result=normalizeIndustrialOrderBook(packet);assert.equal(result.status,'incomplete');
  for(const row of records){const normalized=result.orders.find(item=>item.id===row.order_id);assert.deepEqual(normalized.native,row);assert.equal(normalized.unitCents,Number(row.price.toFixed(2).replace('.','')));}
});

test('the pure engine bundles for ES2020 without Node/DOM/network globals or newer Array.at',async()=>{
  const bundle=await build({entryPoints:[fileURLToPath(new URL('../industrial-market.js',import.meta.url))],bundle:true,platform:'neutral',target:'es2020',format:'iife',globalName:'Market',write:false});
  const context={packet:JSON.stringify(book()),input:JSON.stringify(withCharges(book(),request()))};
  runInNewContext('Array.prototype.at=undefined; Date.now=()=>{throw Error("No clock");};\n'+bundle.outputFiles[0].text+
    '\nresult=JSON.stringify(Market.quoteIndustrialOrders(JSON.parse(packet),JSON.parse(input)));',context,{timeout:3000});
  assert.equal(JSON.parse(context.result).totalCents,2000);assert.equal(JSON.parse(context.result).status,'estimated');
});

test('a full 10000-order book can confirm charges without embedding native rows in the key',()=>{
  const packet=book(Array.from({length:10000},(_,i)=>order(i+1,{volume_total:1,volume_remain:1})));
  const input=request({quantity:10000}),confirmed=withCharges(packet,input);
  const result=quoteIndustrialOrders(packet,confirmed);
  assert.equal(result.status,'estimated');assert.equal(result.fills.length,10000);
  assert.deepEqual(result.fills[0].native,packet.pages[0].orders[0]);
  const key=JSON.parse(result.chargeContextKey);
  assert.deepEqual(key.fills[0],{orderId:1,page:1,quantity:1,unitCents:200});
  packet.pages[0].bodySha256='b'.repeat(64);
  assert.ok(codes(quoteIndustrialOrders(packet,confirmed)).includes('charge_context_mismatch'));
});

test('every page must still be current when the final page is validated',()=>{
  for(const time of ['2026-12-02T10:01:30Z','2026-12-02T10:04:00Z']){
    const packet=book();packet.pages=[page([order(1)],1,2),page([order(2)],2,2)];
    packet.pages[0].expiresAt='2026-12-02T10:01:30Z';packet.pages[1].validatedAt=time;
    const result=normalizeIndustrialOrderBook(packet);
    assert.equal(result.status,'incomplete');assert.deepEqual(codes(result),['expired_during_collection']);
  }
});
