import test from 'node:test';
import assert from 'node:assert/strict';
import {createHmac} from 'node:crypto';
import {aggregate,recipes,starters,universe,npcSellers,highsecRegions,surveyQueue,mergeRegion,ores,harvestables,ICE,GAS,FULLERITES,combatTypes,marketCatalog,miningTypes,theraNames,THERA_REGION,HUBS} from '../scripts/market-pipeline.mjs';
import {decayRisk,decayTraffic,history} from '../worker/activity.js';
import {pipelineToken} from '../worker/index.js';
const day=n=>new Date(Date.now()-n*86400000).toISOString().slice(0,10);
const order=(location_id,price,volume_remain,is_buy_order=false)=>({location_id,system_id:30000142,price,volume_remain,is_buy_order});
test('aggregate keeps the best price per station with volume near that price, and skips structures',()=>{
 const r=aggregate([order(60003760,10,5),order(60003760,10.1,7),order(60003760,20,100),order(60008494,12,3),order(1035466617946,1,999),order(60003760,8,50,true),order(60003760,2,50,true)],[{date:day(2),volume:28},{date:day(1),volume:56}]);
 assert.deepEqual(r.s,[[60003760,10,12],[60008494,12,3]]);assert.deepEqual(r.b,[[60003760,8,50]]);assert.equal(r.d,12);assert.equal(r.systems.has(1035466617946),false);
});
test('daily volume spreads the last 7 calendar days over 7, counting days without trades',()=>{
 const now=Date.parse('2026-05-20T12:00:00Z');
 // ESI omits no-trade days: three trading days in the past week, plus older rows that must not count.
 const history=[{date:'2026-05-01',volume:9000,average:1},{date:'2026-05-12',volume:7000,average:1},{date:'2026-05-14',volume:70,average:2},{date:'2026-05-17',volume:140,average:3},{date:'2026-05-19',volume:210,average:4}];
 const r=aggregate([],history,now);
 assert.equal(r.d,60,'420 traded over 7 days, not 3 rows');assert.equal(r.p,3,'price averages the traded days');
 assert.equal(aggregate([],[{date:'2026-05-01',volume:9000,average:1}],now).d,0,'no trades this week');
});
test('aggregate handles a cheaper order arriving after a pricier one',()=>{
 assert.deepEqual(aggregate([order(60003760,10.1,7),order(60003760,10,5)]).s,[[60003760,10,12]]);
});
test('recipes keep manufacturing materials for wanted products only',()=>{
 const blueprints=[
  {_key:691,blueprintTypeID:691,activities:{manufacturing:{materials:[{typeID:34,quantity:32000},{typeID:35,quantity:6000}],products:[{typeID:587,quantity:1}],time:6000},invention:{products:[{typeID:999,quantity:1}]}}},
  {_key:700,activities:{manufacturing:{materials:[{typeID:34,quantity:1}],products:[{typeID:111,quantity:1}]}}},
  {_key:701,activities:{copying:{time:1}}}
 ];
 assert.deepEqual(recipes(blueprints,new Set([587,999])),{587:{bp:691,q:1,m:[[34,32000],[35,6000]]}});
});
test('the pipeline signs uploads exactly the way the Worker verifies them',async()=>{
 assert.equal(createHmac('sha256','secret').update('market-pipeline').digest('base64url'),await pipelineToken('secret'));
});
test('starters keep cheap published T1 blueprints whose materials cost less than the product',()=>{
 const mf=(product,mats,time=300)=>({manufacturing:{materials:mats.map(([typeID,quantity])=>({typeID,quantity})),products:[{typeID:product,quantity:1}],time},research_material:{time:105}});
 const blueprints=[
  {_key:2456,maxProductionLimit:300,activities:{...mf(2454,[[34,1000]]),manufacturing:{...mf(2454,[[34,1000]]).manufacturing,skills:[{typeID:3436,level:1}]}}},          // Hobgoblin I: cheap, profitable drone
  {_key:9001,activities:mf(9000,[[34,1000]])},                                   // T2 item: excluded
  {_key:691,activities:{...mf(587,[[34,30000]],6000),research_material:{time:2100}}}, // Rifter: frigate, rank 20
  {_key:24699,activities:mf(24698,[[34,10]])},                                   // Drake: battlecruiser, excluded
  {_key:5000,activities:mf(5001,[[34,99999]])},                                  // loses money: excluded
  {_key:7000,activities:mf(7001,[[34,1]])}                                       // BPO too expensive
 ];
 const types=new Map([[2456,{published:true,basePrice:250000}],[2454,{published:true,groupID:100,name:{en:'Hobgoblin I'}}],[9001,{published:true,basePrice:1}],[9000,{published:true,groupID:100,metaGroupID:2}],
  [691,{published:true,basePrice:2800000}],[587,{published:true,groupID:25,name:{en:'Rifter'}}],[24699,{published:true,basePrice:1}],[24698,{published:true,groupID:419,name:{en:'Drake'}}],
  [5000,{published:true,basePrice:1}],[5001,{published:true,groupID:100}],[7000,{published:true,basePrice:5e7}],[7001,{published:true,groupID:100}]]);
 const groups=new Map([[100,{categoryID:18,name:{en:'Combat Drone'}}],[25,{categoryID:6,name:{en:'Frigate'}}],[419,{categoryID:6,name:{en:'Combat Battlecruiser'}}]]);
 const categories=new Map([[18,{name:{en:'Drone'}}],[6,{name:{en:'Ship'}}]]);
 const prices=new Map([[34,{adjusted:4}],[2454,{average:10000}],[9000,{average:1e6}],[587,{average:400000}],[24698,{average:5e7}],[5001,{average:10}],[7001,{average:1e6}]]);
 const list=starters(blueprints,types,groups,categories,prices);
 assert.deepEqual(list.map(s=>s.n),['Rifter','Hobgoblin I'],'ranked by screened profit per second of build time');
 assert.deepEqual(list[1],{type:2454,bp:2456,n:'Hobgoblin I',cat:'Drone',q:1,t:300,rank:1,limit:300,price:250000,m:[[34,1000]],sk:[[3436,1]]});
 assert.deepEqual(list[0].sk,[]);assert.equal(list[0].rank,20);assert.equal(list[0].cat,'Frigate');
});
test('universe keeps known-space gates, security, positions, layout, names and NPC stations with services',()=>{
 const LY=9.4607e15;
 const map=universe({
  mapSolarSystems:[{_key:30000142,name:{en:'Jita'},securityStatus:0.9459,regionID:10000002,constellationID:20000020,position:{x:LY,y:-2*LY,z:0.5*LY},position2D:{x:4.1e15,y:-8.22e15}},{_key:30000144,name:{en:'Perimeter'},securityStatus:0.95,regionID:10000002,constellationID:20000020,position:{x:0,y:0,z:0}},{_key:31000005,name:{en:'Thera'},securityStatus:-1,regionID:11000031}],
  mapStargates:[{_key:1,solarSystemID:30000142,destination:{solarSystemID:30000144}},{_key:2,solarSystemID:30000144,destination:{solarSystemID:30000142}},{_key:3,solarSystemID:30000142,destination:{solarSystemID:30000144}}],
  npcStations:[{_key:60003760,solarSystemID:30000142,operationID:10},{_key:60003761,solarSystemID:30000144,operationID:11},{_key:60003762,solarSystemID:30000144,operationID:12},{_key:60009999,solarSystemID:31000005,operationID:10}],
  stationOperations:[{_key:10,services:[5,6,8]},{_key:11,services:[6]},{_key:12,services:[7]}],
  stationServices:[{_key:5,serviceName:{en:'Factory'}},{_key:6,serviceName:{en:'Laboratory'}},{_key:7,serviceName:{en:'Cloning'}},{_key:8,serviceName:{en:'Market'}}],
  mapRegions:[{_key:10000002,name:{en:'The Forge'}},{_key:11000031,name:{en:'G-R00031'}}],
  mapConstellations:[{_key:20000020,name:{en:'Kimotoro'},regionID:10000002}]
 });
 assert.deepEqual(map.systems[30000142],['Jita',0.946,10000002,[30000144],0,[1,-2,0.5],[4.1,-8.2],20000020]);
 assert.equal(map.systems[30000144][6],null,'no schematic position');assert.equal(map.systems[31000005],undefined,'wormholes are left out');
 assert.deepEqual(map.stations,[[60003760,30000142,7],[60003761,30000144,2],[60003762,30000144,16]]);
 assert.deepEqual(map.regions,{10000002:'The Forge'});assert.deepEqual(map.constellations,{20000020:['Kimotoro',10000002]});
});
test('npc sellers are 365-day sell orders in NPC stations, cheapest per station',()=>{
 const o=(location_id,price,duration,extra={})=>({location_id,system_id:30000142,price,duration,is_buy_order:false,...extra});
 assert.deepEqual(npcSellers([o(60003760,250000,365),o(60003760,240000,365),o(60008494,250000,365),o(60008494,100000,90),o(1035466617946,1,365),o(60011866,5,365,{is_buy_order:true})]),
  [[60003760,30000142,240000],[60008494,30000142,250000]]);
});
test('high-sec regions come from systems at 0.45 or better, ignoring wormhole space',()=>{
 assert.deepEqual(highsecRegions({systems:{1:['A',0.9,10000002,[]],2:['B',0.2,10000014,[]],3:['C',0.46,10000043,[]],4:['D',0.9,11000001,[]],5:['E',0.5,10000002,[]]}}),[10000002,10000043]);
});
test('aggregate keeps the 7-day average price',()=>{
 assert.equal(aggregate([],[{date:day(2),volume:1,average:10},{date:day(1),volume:1,average:20}]).p,15);
});

test('the survey refreshes unseen and stale regions first, pilot regions ahead of the rest',()=>{
 const now=100*3600000;
 assert.deepEqual(surveyQueue({1:now-3600000,2:now-30*3600000,3:now-50*3600000},[1,2,3,4,5],[5],now),[5,4,3,2]);
});
test('merging a region replaces only its sellers and keeps a few stations per region',()=>{
 const sellers={7:[[60000001,1,100,9],[60000002,2,100,8]],8:[[60000003,3,50,9]]};
 mergeRegion(sellers,9,[7,8],{7:[[60000004,4,90],[60000005,5,95],[60000006,6,99]]});
 assert.deepEqual(sellers,{7:[[60000004,4,90,9],[60000005,5,95,9],[60000002,2,100,8]]});
});
test('belts are counted per system and belt ores carry compressed form, grades and reprocessing output',()=>{
 const map=universe({mapSolarSystems:[{_key:30000142,name:{en:'Jita'},securityStatus:0.9,regionID:10000002}],mapStargates:[],npcStations:[],stationOperations:[],stationServices:[],
  mapAsteroidBelts:[{_key:1,solarSystemID:30000142},{_key:2,solarSystemID:30000142},{_key:3,solarSystemID:39999999}]});
 assert.equal(map.systems[30000142][4],2);
 const t=(k,name,extra={})=>[k,{_key:k,name:{en:name},published:true,volume:0.1,portionSize:100,...extra}];
 const types=new Map([t(1230,'Veldspar'),t(17470,'Veldspar II-Grade'),t(62516,'Compressed Veldspar',{volume:0.001}),t(1228,'Scordite',{volume:0.15}),t(18,'Plagioclase',{published:false})]);
 const list=ores(types,[{_key:1230,materials:[{materialTypeID:34,quantity:400}]},{_key:1228,materials:[{materialTypeID:34,quantity:150},{materialTypeID:35,quantity:110}]}]);
 assert.deepEqual(list.map(o=>o.n),['Veldspar','Scordite']);
 assert.deepEqual(list[0],{n:'Veldspar',ore:1230,comp:62516,vol:0.1,portion:100,m:[[34,400]],grades:{1230:0,17470:0.05}});
 assert.equal(list[1].comp,undefined);
});
test('ice and gas carry their compressed form and reprocessing output, and an unknown or unpublished name is skipped',()=>{
 const t=(k,name,extra={})=>[k,{_key:k,name:{en:name},published:true,volume:1000,portionSize:1,...extra}];
 const types=new Map([t(16262,'Clear Icicle'),t(28434,'Compressed Clear Icicle',{volume:100}),t(25275,'Amber Mykoserocin',{volume:10}),t(16263,'Glacial Mass',{published:false})]);
 const ice=harvestables(ICE,types,[{_key:16262,materials:[{materialTypeID:16274,quantity:69}]}]);
 assert.deepEqual(ice,[{n:'Clear Icicle',ore:16262,comp:28434,vol:1000,portion:1,m:[[16274,69]],grades:{16262:0}}]);
 assert.deepEqual(harvestables(GAS,types,[]),[{n:'Amber Mykoserocin',ore:25275,comp:undefined,vol:10,portion:1,m:[],grades:{25275:0}}]);
 assert.equal(GAS.length,16);assert.ok(GAS.includes('Vermillion Cytoserocin'));
 assert.equal(FULLERITES.length,9);assert.ok(FULLERITES.includes('Fullerite-C320'));
 assert.deepEqual(harvestables(FULLERITES,new Map([t(30377,'Fullerite-C320',{volume:5}),t(62379,'Compressed Fullerite-C320',{volume:0.5})]),[]),[{n:'Fullerite-C320',ore:30377,comp:62379,vol:5,portion:1,m:[],grades:{30377:0}}],'wormhole gas carries its compressed form');
});
test('kill history decays over a day and a week and fills missed hours',()=>{
 const t0=Date.UTC(2026,10,1);
 const first=decayRisk(null,[{system_id:1,ship_kills:4,pod_kills:2},{system_id:2,ship_kills:0}],t0);
 assert.deepEqual(first,{at:t0,since:t0,s:{1:[4,4]}});
 const next=decayRisk(first,[{system_id:1,ship_kills:2}],t0+3600000);
 assert.ok(Math.abs(next.s[1][0]-(Math.round((4*Math.exp(-1/24)+2)*100)/100))<1e-9);assert.equal(next.since,t0);
 const gap=decayRisk(first,[{system_id:3,ship_kills:1}],t0+10*3600000);assert.equal(gap.s[3][0],6,'ten missed hours count as six');
 const old=decayRisk({at:t0,s:{9:[0.01,0.06]}},[],t0+3600000*24*7);assert.equal(old.s[9],undefined,'faded systems are dropped');
});
test('combat types are smartbombs, interdictors and HICs',()=>{
 const types=new Map([[1,{_key:1,published:true,groupID:72}],[2,{_key:2,published:true,groupID:541}],[3,{_key:3,published:true,groupID:894}],[4,{_key:4,published:true,groupID:25}],[5,{_key:5,published:false,groupID:72}]]);
 const groups=new Map([[72,{name:{en:'Smart Bomb'}}],[541,{name:{en:'Interdictor'}}],[894,{name:{en:'Heavy Interdiction Cruiser'}}],[25,{name:{en:'Frigate'}}]]);
 assert.deepEqual(combatTypes(types,groups),{sb:[1],dictor:[2,3]});
});
test('traffic history decays over a day',()=>{
 const t0=Date.UTC(2026,10,1),first=decayTraffic(null,[{system_id:1,ship_jumps:100},{system_id:2,ship_jumps:0}],t0);
 assert.deepEqual(first,{at:t0,since:t0,s:{1:100}});
 assert.equal(decayTraffic(first,[{system_id:1,ship_jumps:50}],t0+3600000).s[1],Math.round(100*Math.exp(-1/24)+50));
 assert.equal(decayTraffic(first,[],t0+3600000*24*7).s[1],undefined,'a week later it has faded');
});
test('missing ESI activity carries the previous kill and traffic sums forward',()=>{
 const t0=Date.UTC(2026,10,1),previous={risk:{at:t0,since:t0-86400000,s:{1:[4,4]}},traffic:{at:t0,since:t0-86400000,s:{1:100}}};
 assert.deepEqual(history(previous,null,null,t0+3600000),{risk:previous.risk,traffic:previous.traffic});
 const next=history(previous,[{system_id:1,ship_kills:1}],[{system_id:1,ship_jumps:10}],t0+3600000);
 assert.equal(next.risk.since,t0-86400000);assert.equal(next.traffic.since,t0-86400000);
 assert.deepEqual(history(null,[],[],t0),{risk:{at:t0,since:t0,s:{}},traffic:{at:t0,since:t0,s:{}}},'no meta yet starts fresh');
});
test('the pipeline and the Worker pin the same ESI compatibility date',async()=>{
 const {ESI_COMPAT:pipeline}=await import('../scripts/market-pipeline.mjs'),{ESI_COMPAT:worker}=await import('../worker/index.js');
 assert.equal(pipeline,worker);
});
test('marketCatalog lists published market items by name with only the groups on their way to the root',()=>{
 const types=[{_key:10228,name:{en:'Zainou Beancounter Industry BX-802'},published:true,marketGroupID:1520},{_key:22107,name:{en:'Genolution Core Augmentation CA-1'},published:true,marketGroupID:1520},
  {_key:3,name:{en:'Unpublished'},published:false,marketGroupID:1520},{_key:4,name:{en:'Not on the market'},published:true},{_key:5,name:{en:'Lost group'},published:true,marketGroupID:9999},{_key:6,name:'Plain Name',published:true,marketGroupId:20}];
 const marketGroups=[{_key:24,name:{en:'Implants & Boosters'}},{_key:27,name:{en:'Implants'},parentGroupID:24},{_key:1520,name:{en:'Hardwiring'},parentGroupID:27},{_key:20,name:{en:'Unused parent?'},parentGroupID:404},{_key:777,name:{en:'Empty group'},parentGroupID:24}];
 assert.deepEqual(marketCatalog(types,marketGroups),{
  types:[[22107,'Genolution Core Augmentation CA-1',1520],[6,'Plain Name',20],[10228,'Zainou Beancounter Industry BX-802',1520]],
  groups:{1520:['Hardwiring',27],27:['Implants',24],24:['Implants & Boosters',0],20:['Unused parent?',0]}
 });
 assert.deepEqual(marketCatalog(types,[]),{types:[],groups:{}},'no group tree, no catalog rows');
});
test('Thera is read for mining goods only, apart from the hubs', () => {
  const meta = {ores:[{ore:1230, comp:62516, m:[[34, 400]]}], ice:[{ore:16265, comp:28434, m:[[16272, 69], [34, 0]]}], gas:[{ore:30377, comp:undefined, m:[]}]};
  assert.deepEqual(miningTypes(meta).sort((a, b) => a - b), [34, 1230, 16265, 16272, 28434, 30377, 62516], 'raw, compressed and minerals, each once');
  assert.deepEqual(miningTypes({}), []);
  assert.equal(THERA_REGION, 11000031);assert.ok(!HUBS.includes(THERA_REGION), 'not a hub: Trade, Build and Sell never route to it');
});

test('the Thera log line names the mining goods with buy orders and those with sell orders only', () => {
  const meta = {gas:[{n:'Fullerite-C50', ore:30370, comp:62396}], ores:[{n:'Veldspar', ore:1230}], types:{34:{n:'Tritanium'}}};
  const types = {30370:{s:[[1, 2]], b:[[3, 4]]}, 62396:{s:[[1, 2]], b:[]}, 34:{s:[], b:[[1, 1]]}, 999:{s:[[1, 1]], b:[]}};
  assert.equal(theraNames(meta, types), 'Thera buy orders: Fullerite-C50, Tritanium; sell orders only: Compressed Fullerite-C50, type 999');
  assert.equal(theraNames({}, {}), 'Thera buy orders: none; sell orders only: none');
});
