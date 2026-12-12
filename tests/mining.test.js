import test from 'node:test';
import assert from 'node:assert/strict';
import {faction,oresAt,yieldRate,holdOf,refineYield,oreValue,sites,ledger,canFly,SKILL,iceAt,gasAt,harvestRate,fields,harvestPlan,gasBids,sellLoad,theraToJita,JITA,wormholeGas} from '../mining.js';
import {graph} from '../route.js';
import {book} from '../market.js';
const lv=map=>id=>map[id]||0;
test('ore spawns follow security band and empire faction',()=>{
 assert.equal(faction(10000002),'caldari');assert.equal(faction(10000043),'amarr');assert.equal(faction(10000999),null);
 assert.deepEqual(oresAt(1.0,10000002),['Veldspar','Scordite']);
 assert.deepEqual(oresAt(0.8,10000002),['Veldspar','Scordite','Pyroxeres']);
 assert.deepEqual(oresAt(0.6,10000002),['Veldspar','Scordite','Pyroxeres','Plagioclase']);
 assert.deepEqual(oresAt(0.6,10000032),['Veldspar','Scordite','Plagioclase']);
 assert.deepEqual(oresAt(0.3,10000030),['Kernite','Omber']);assert.deepEqual(oresAt(0.1,10000043),['Pyroxeres','Kernite','Jaspet','Hemorphite']);
 assert.deepEqual(oresAt(-0.2,10000043),[]);
});
test('yield follows hull, Mining and Astrogeology skills',()=>{
 assert.ok(Math.abs(yieldRate(32880,lv({}))-2*10/15*2)<1e-9,'two Miner I on a Venture with the role bonus');
 const skilled=lv({[SKILL.mining]:4,[SKILL.astrogeology]:2,[SKILL.miningFrigate]:3});
 assert.ok(Math.abs(yieldRate(32880,skilled)-2*15/15*2*1.15*1.2*1.1)<1e-9,'Miner II at Mining IV');
 assert.ok(Math.abs(yieldRate(17478,lv({[SKILL.miningBarge]:1}))-2*150/45*1.1*1.03)<1e-9);
 assert.ok(yieldRate(17476,lv({}))>yieldRate(17478,lv({})),'Covetor out-mines the Retriever');
 assert.equal(holdOf(17478,lv({[SKILL.miningBarge]:2})),22000*1.1);
 assert.equal(canFly(32880,lv({})),false);assert.equal(canFly(32880,lv({[SKILL.miningFrigate]:1})),true);
 assert.ok(Math.abs(refineYield('Veldspar',lv({[SKILL.reprocessing]:5,[SKILL.reprocessingEfficiency]:5,[SKILL.simpleOre]:5}))-0.5*1.15*1.1*1.1)<1e-9);
});
const veld={n:'Veldspar',ore:1230,comp:62516,vol:0.1,portion:100,m:[[34,400]],grades:{1230:0,17470:0.05}};
const market=book([{data:{name:'The Forge',stations:{1:[30000142,'Jita']},types:{1230:{d:1,s:[],b:[[1,10,1e6]]},62516:{d:1,s:[],b:[[1,12,1e6]]},34:{d:1,s:[],b:[[1,4,1e9]]}}}}]);
test('ore is valued at the best of raw, compressed and reprocessed sales',()=>{
 const v=oreValue(veld,market,{salesTax:0.05});
 assert.equal(v.how,'compressed');assert.ok(Math.abs(v.perUnit-11.4)<1e-9);assert.ok(Math.abs(v.perM3-114)<1e-9);assert.equal(v.at,1);
 assert.ok(Math.abs(v.refined-Math.floor(400*0.5)*4*0.95/100)<1e-9);
});
const universe={systems:{1:['Home',0.9,10000002,[2,3],3],2:['Rich',0.6,10000002,[1,4],5],3:['Empty',0.9,10000002,[1],0],4:['Low',0.3,10000002,[2],8]}};
test('sites rank reachable belts by ISK per hour, recent kills and traffic',()=>{
 const values=new Map([['Veldspar',{n:'Veldspar',perM3:100}],['Scordite',{n:'Scordite',perM3:150}],['Plagioclase',{n:'Plagioclase',perM3:300}],['Kernite',{n:'Kernite',perM3:900}]]);
 const g=graph(universe);
 const list=sites(g,1,{values,rate:2,hold:5000});
 assert.deepEqual(list.map(s=>s.system.name),['Rich','Home'],'no belts, no site; low-sec only on request');
 assert.equal(list[0].ores[0].n,'Plagioclase');assert.equal(list[0].jumps,1);
 const fill=2500;assert.ok(Math.abs(list[1].iskHour-2*3600*fill/(fill+240)*150)<1e-6);
 const hot=sites(g,1,{values,rate:2,hold:5000,activity:{2:[9,0,0]}});assert.equal(hot[0].system.name,'Home','nine kills last hour sink a site');
 const low=sites(g,1,{values,rate:2,hold:5000,lowsec:true});assert.equal(low[0].system.name,'Low');assert.ok(low[0].lowsec);
});
test('the ledger sums 30 days per system at today’s prices, with grade bonuses',()=>{
 const values=new Map([['Veldspar',{perUnit:10}]]);
 const r=ledger([{date:'2026-10-01',solar_system_id:1,type_id:1230,quantity:1000},{date:'2026-10-02',solar_system_id:1,type_id:17470,quantity:100},{date:'2026-10-02',solar_system_id:2,type_id:99,quantity:5}],[veld],values,id=>`S${id}`);
 assert.equal(r.units,1100);assert.ok(Math.abs(r.m3-110)<1e-9);assert.ok(Math.abs(r.isk-(10000+1050))<1e-9);assert.equal(r.days,2);
 assert.deepEqual(r.systems.map(s=>[s.name,s.days]),[['S1',2]]);
});
test('ice follows empire and security band, gas follows the region',()=>{
 assert.deepEqual(iceAt(0.9,10000002),['White Glaze']);assert.deepEqual(iceAt(0.3,10000043),['Clear Icicle','Glare Crust']);
 assert.deepEqual(iceAt(0.1,10000030),['Glacial Mass','Glare Crust','Dark Glitter']);assert.deepEqual(iceAt(-0.1,10000030),[]);
 assert.deepEqual(gasAt(0.9,'The Forge'),['Amber Mykoserocin']);assert.deepEqual(gasAt(0.4,'The Forge'),['Amber Mykoserocin','Amber Cytoserocin']);
 assert.deepEqual(gasAt(0.4,'Heimatar'),['Azure Mykoserocin','Vermillion Mykoserocin','Vermillion Cytoserocin']);assert.deepEqual(gasAt(0.9,'Nowhere'),[]);
});
test('ice needs a barge and Ice Harvesting; gas needs a scoop or harvester per Gas Cloud Harvesting level',()=>{
 assert.equal(harvestRate(32880,lv({[SKILL.iceHarvesting]:5}),'ice'),0,'no frigate fits an ice harvester');
 assert.equal(harvestRate(17476,lv({[SKILL.miningBarge]:1}),'ice'),0,'no Ice Harvesting, no ice');
 assert.ok(Math.abs(harvestRate(17476,lv({[SKILL.miningBarge]:1,[SKILL.iceHarvesting]:1}),'ice')-2000/(240*0.95*0.97*0.70))<1e-9);
 assert.ok(Math.abs(harvestRate(32880,lv({[SKILL.gasHarvesting]:1}),'gas')-20/30)<1e-9,'one scoop, doubled by the Venture');
 assert.ok(Math.abs(harvestRate(32880,lv({[SKILL.gasHarvesting]:4,[SKILL.miningFrigate]:2}),'gas')-2*20/(30*0.9))<1e-9,'two scoops at most');
 assert.ok(Math.abs(harvestRate(17480,lv({[SKILL.gasHarvesting]:2}),'gas')-1)<1e-9);assert.equal(harvestRate(17480,lv({}),'gas'),0);
});
test('fields give the nearest system for each ice or gas in reach, best ISK per hour first',()=>{
 const g=graph({...universe,regions:{10000002:'The Forge'}});
 const values=new Map([['White Glaze',{n:'White Glaze',perM3:300,perUnit:300000}],['Glare Crust',{n:'Glare Crust',perM3:900}],['Amber Mykoserocin',{n:'Amber Mykoserocin',perM3:2000}],['Amber Cytoserocin',{n:'Amber Cytoserocin',perM3:5000}]]);
 const ice=fields(g,1,{kind:'ice',values,rate:10,hold:20000});
 assert.deepEqual(ice.map(f=>[f.value.n,f.system.name,f.jumps,f.region]),[['White Glaze','Home',0,'The Forge']],'Glare Crust is low-sec, left out unless asked');
 const fill=2000;assert.ok(Math.abs(ice[0].iskHour-10*3600*fill/(fill+240)*300)<1e-6);
 const low=fields(g,1,{kind:'ice',values,rate:10,hold:20000,lowsec:true});assert.deepEqual(low.map(f=>[f.value.n,f.system.name,f.lowsec]),[['Glare Crust','Low',true],['White Glaze','Home',false]]);
 assert.deepEqual(fields(g,1,{kind:'gas',values,rate:1,hold:5000,lowsec:true}).map(f=>f.value.n),['Amber Cytoserocin','Amber Mykoserocin']);
 assert.deepEqual(fields(g,1,{kind:'gas',values,rate:0,hold:5000}),[],'a ship that cannot harvest gets nothing');
 const far=fields(g,1,{kind:'ice',values,rate:10,hold:20000,lowsec:true});assert.ok(Math.abs(far[0].iskHour-10*3600*fill/(fill+240)*900)<1e-6,'ISK per hour is at the field; travel only lowers the score');
 assert.ok(far[0].score<far[0].iskHour);
});
test('a pilot no ship of theirs harvests with is told what is missing',()=>{
 const g=graph({...universe,regions:{10000002:'The Forge'}}),values=new Map();
 assert.equal(harvestPlan(g,1,{kind:'gas',values,level:lv({})}).needs,'Gas Cloud Harvesting I');
 assert.equal(harvestPlan(g,1,{kind:'gas',values,level:lv({[SKILL.gasHarvesting]:1})}).needs,'Mining Frigate I or Mining Barge I');
 assert.equal(harvestPlan(g,1,{kind:'ice',values,level:lv({[SKILL.iceHarvesting]:1,[SKILL.miningFrigate]:5})}).needs,'Mining Barge I');
 assert.equal(harvestPlan(g,1,{kind:'ice',values,level:lv({})}).needs,'Ice Harvesting I and Mining Barge I');
 assert.equal(harvestPlan(g,1,{kind:'ice',values,level:lv({}),known:false}).ship,17476,'private skills: a barge is assumed');
});
test('wormhole gas sites hold two Fullerites each, and J-space is told apart by system id',async()=>{
 const {WH_GAS_SITES,isWormhole,SLEEPER_SECONDS}=await import('../mining.js');
 const {FULLERITES}=await import('../scripts/market-pipeline.mjs');
 assert.equal(WH_GAS_SITES.length,9);
 for(const s of WH_GAS_SITES){assert.equal(s.gas.length,2,s.n);assert.ok(s.gas.every(([n,u])=>FULLERITES.includes(n)&&u>0),s.n);assert.ok(s.gas[0][1]<s.gas[1][1],`${s.n}: smaller cloud first`);}
 assert.deepEqual(new Set(WH_GAS_SITES.flatMap(s=>s.gas.map(([n])=>n))),new Set(FULLERITES),'every Fullerite comes from some site');
 assert.equal(isWormhole(31000005),true,'Thera');assert.equal(isWormhole(30000142),false,'Jita');assert.equal(isWormhole(undefined),false);
 assert.equal(SLEEPER_SECONDS,900);
});
test('a wormhole gas site: richest cloud first, what fits before the Sleepers, holds and ISK per hour',async()=>{
 const {wormholeGas,WH_GAS_SITES}=await import('../mining.js');
 const v=(n,perM3)=>[n,{n,perM3,perUnit:0,how:'raw',at:60003760}];
 const values=new Map([v('Fullerite-C320',20000),v('Fullerite-C540',8000),v('Fullerite-C50',100),v('Fullerite-C60',300)]);
 assert.deepEqual(wormholeGas({values,rate:0,hold:10000}),[],'no harvester, no plan');
 const list=wormholeGas({values,rate:2,hold:10000});
 assert.equal(list.length,WH_GAS_SITES.length);
 const vital=list.find(s=>s.n==='Vital Core Reservoir');
 assert.deepEqual(vital.clouds.map(c=>c.n),['Fullerite-C320','Fullerite-C540'],'more ISK per m³ first, whatever the cloud size');
 assert.equal(vital.m3,2000*5+24000*10);assert.equal(vital.before.m3,1800,'2 m³/s for 15 minutes');
 assert.equal(vital.before.isk,1800*20000);assert.equal(vital.iskHour,2*3600*20000);
 assert.equal(vital.holds,25);assert.equal(vital.clearSeconds,250000/2);assert.equal(vital.sitesPerHold,5);
 assert.deepEqual(list.slice(0,2).map(s=>s.n),['Instrumental Core Reservoir','Vital Core Reservoir'],'best ISK before the Sleepers first, then the richer site');
 const capped=wormholeGas({values,rate:20,hold:5000}).find(s=>s.n==='Vital Core Reservoir');
 assert.equal(capped.before.m3,5000,'a full hold ends the run before the Sleepers');
 const barren=list.find(s=>s.n==='Barren Perimeter Reservoir');
 assert.deepEqual(barren.clouds.map(c=>c.n),['Fullerite-C60','Fullerite-C50']);
 assert.equal(barren.before.isk,1800*300,'the first cloud alone fills the window');
 const unpriced=list.find(s=>s.n==='Bountiful Frontier Reservoir');
 assert.equal(unpriced.priced,false);assert.equal(unpriced.before.isk,0);
 const esi=wormholeGas({values,rate:2,hold:10000,volumes:new Map([['Fullerite-C320',4]])}).find(s=>s.n==='Vital Core Reservoir');
 assert.equal(esi.clouds[0].m3,8000,'ESI volume wins over the table');
});

test('wormhole gas sold in Thera or Jita: buy orders after tax, richest first, and the exit nearest Jita', async () => {
  const gases = [{n:'Fullerite-C320', ore:30377, vol:5}, {n:'Fullerite-C540', ore:30378, vol:10}];
  const thera = book([{data:{name:'Thera', stations:{60015146:[31000005, 'Thera - The Sanctuary'], 60015147:[31000005, 'Thera - Sanctuary 2']},
    types:{30377:{d:1, s:[], b:[[60015146, 60000, 10], [60015147, 40000, 100]]}}}}]);
  const hubs = book([{data:{name:'The Forge', stations:{60003760:[JITA, 'Jita IV - Moon 4'], 60000001:[30000144, 'Perimeter']}, types:{
    30377:{d:1, s:[], b:[[60000001, 70000, 1e6], [60003760, 50000, 1e6]]}, 30378:{d:1, s:[], b:[[60003760, 30000, 1e6]]}}}}]);
  const bids = gasBids(gases, {thera, book:hubs, salesTax:0.1});
  assert.deepEqual([bids[0].thera.perUnit, bids[0].thera.units, bids[0].thera.orders.length], [54000, 110, 2], 'every Thera buy order, best first');
  assert.deepEqual([bids[0].jita.perUnit, bids[0].jita.units, bids[0].jita.at], [45000, 1e6, 60003760], 'Jita counts the Jita system only, not a richer order next door');
  assert.equal(bids[1].thera, null, 'no Thera buyer');
  const r = sellLoad([['Fullerite-C320', 1000], ['Fullerite-C540', 100]], bids); // 200 and 10 units
  assert.deepEqual(r.thera, {isk:10 * 54000 + 100 * 36000, short:true, priced:true, missing:['Fullerite-C540']}, 'the top order, then the next; no buyer for C540');
  assert.deepEqual(r.jita, {isk:200 * 45000 + 10 * 27000, short:false, priced:true, missing:[]});
  assert.equal(sellLoad([['Fullerite-C320', 50]], bids).thera.isk, 10 * 54000, 'ten units fill the richest order alone');
  const {market} = await import('../scripts/android-plan-fixture.mjs');
  const g = graph(market().universe);
  const sigs = [{signature_type:'wormhole', out_system_name:'Thera', in_system_id:30002813, max_ship_size:'large', remaining_hours:10},
    {signature_type:'wormhole', out_system_name:'Thera', in_system_id:30002187, max_ship_size:'medium', remaining_hours:3},
    {signature_type:'wormhole', out_system_name:'Turnur', in_system_id:30000144}, {signature_type:'combat', out_system_name:'Thera', in_system_id:30000144}];
  const exit = theraToJita(g, sigs);
  assert.deepEqual([exit.system.name, exit.jumps, exit.safeJumps, exit.lowsec, exit.size, exit.hours], ['Tama', 2, null, true, 'large', 10], 'the nearest Thera exit, low-sec itself');
  assert.equal(theraToJita(g, sigs.slice(2)), null, 'no Thera exit open');
  assert.equal(theraToJita(g, {error:'x'}), null, 'an answer that is not a list');
  const [site] = wormholeGas({values:new Map(), rate:1, hold:5000, sites:[{n:'S', band:'Core', classes:'C5', gas:[['Fullerite-C320', 100], ['Fullerite-C540', 1000]]}]});
  assert.deepEqual(site.before.load, [['Fullerite-C320', 500], ['Fullerite-C540', 400]], 'what the hold carries when the Sleepers come, cloud by cloud');
});
test('compressed gas: the same units sold at the compressed price', () => {
  const gases = [{n:'Fullerite-C320', ore:30377, comp:62000, vol:5}, {n:'Fullerite-C50', ore:30370, vol:1}];
  const hubs = book([{data:{name:'The Forge', stations:{60003760:[JITA, 'Jita IV - Moon 4']}, types:{30377:{d:1, s:[], b:[[60003760, 50000, 1e6]]}, 62000:{d:1, s:[], b:[[60003760, 52000, 50]]}}}}]);
  const bids = gasBids(gases, {thera:null, book:hubs, salesTax:0});
  assert.deepEqual([bids[0].jitaComp.perUnit, bids[0].theraComp, bids[1].jitaComp], [52000, null, null], 'no compressed type, no compressed bid');
  const c = sellLoad([['Fullerite-C320', 500]], bids, {compressed:true});
  assert.deepEqual(c.jita, {isk:50 * 52000, short:true, priced:true, missing:[]}, '100 units, 50 of them taken compressed');
  assert.equal(sellLoad([['Fullerite-C320', 500]], bids).jita.isk, 100 * 50000, 'raw by default');
});
