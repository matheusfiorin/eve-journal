import test from 'node:test';
import assert from 'node:assert/strict';
import {overlayValues, valueText, feedDown, legendFacts, listRows, sovOwner, passing, pct} from '../mapoverlay.js';
import {liveFrom} from '../map.js';
import {graph} from '../route.js';
import {systemRisk} from '../hauling.js';

const universe={systems:{
 1:['Jita',0.946,10,[2,4],0,[0,0,0],[0,0],100],
 2:['Perimeter',0.95,10,[1,3],2,[3,0,4],[4,0],100],
 3:['Niarja',0.5,10,[2],0,[6,0,8],[4,4],100],
 4:['Tama',0.3,20,[1],5,[0,0,7],[-4,0],200],
 5:['Nullish',-0.4,20,[],0,[0,0,9.5],null,200]},regions:{10:'The Forge',20:'Black Rise'},constellations:{100:['Kimotoro',10]},
 stations:[[60003760,1,7,'Jita IV - Moon 4'],[60000001,1,4,'Jita market'],[60000002,4,1,'Tama factory']]};
const g=graph(universe);
const live=liveFrom({at:1,failed:['incursions'],
 kills:[{system_id:1,ship_kills:3,pod_kills:1,npc_kills:40},{system_id:4,ship_kills:9,pod_kills:2,npc_kills:0}],
 jumps:[{system_id:1,ship_jumps:1200},{system_id:2,ship_jumps:300}],
 sov:[{system_id:5,alliance_id:99000001},{system_id:4,faction_id:500001},{system_id:3}],
 fw:[{solar_system_id:4,occupier_faction_id:500001,contested:'contested',victory_points:1500,victory_points_threshold:3000},{solar_system_id:2,occupier_faction_id:500002,contested:'uncontested',victory_points:0,victory_points_threshold:3000}],
 incursions:[{state:'established',infested_solar_systems:[3]}]});
const meta={risk:{s:{1:[12,80],4:[30,200]}},traffic:{s:{1:24000,4:480}},activity:{1:[0,0,900]}};
const costIndices=new Map([[1,{manufacturing:0.0412}],[4,{manufacturing:0.0011}]]);

test('liveFrom keys every live feed by system and keeps only owned sovereignty',()=>{
 assert.equal(live.kills[4].ship_kills,9);assert.equal(live.jumps[2],300);assert.deepEqual(Object.keys(live.sov).sort(),['4','5']);
 assert.equal(live.fw[4].occupier_faction_id,500001);assert.equal(live.incursions.get(3).state,'established');assert.deepEqual(live.failed,['incursions']);
 assert.deepEqual(liveFrom({at:5}),{at:5,failed:[],kills:{},jumps:{},sov:{},fw:{},incursions:new Map()},'missing feeds are empty');
});
test('overlay values per system from the live feeds, the market meta and the cost indices',()=>{
 const v=o=>overlayValues(g,o,{live,meta,costIndices});
 assert.deepEqual(v('shipKills'),{1:3,2:undefined,3:undefined,4:9,5:undefined});
 assert.equal(v('podKills')[4],2);assert.equal(v('npcKills')[1],40);assert.equal(v('jumps')[1],1200);
 assert.equal(v('kills24')[4],30);assert.equal(v('kills7')[1],80);assert.equal(v('jumps24')[1],24000);assert.equal(v('belts')[4],5);
 assert.deepEqual(v('sov'),{1:0,2:0,3:0,4:1,5:1});assert.equal(v('incursion')[3],1);
 assert.equal(v('fw')[2],0.3,'uncontested');assert.equal(v('fw')[4],0.6+0.4*0.5,'contested, half way to flipping');assert.equal(v('fw')[1],0);
 assert.equal(v('industry')[1],0.0412);assert.equal(v('industry')[2],undefined);
 assert.deepEqual(v('stations'),{1:2,2:0,3:0,4:1,5:0});assert.equal(v('security')[1],undefined);
 assert.deepEqual(overlayValues(g,'shipKills'),{1:undefined,2:undefined,3:undefined,4:undefined,5:undefined},'no feeds, no values');
});
test('the danger overlay prices one pass the way the Haul plan does, gate camps included',()=>{
 const now=1_795_000_000_000,camps=new Map([[4,{kills:3,gateKills:2,gates:{'1':{n:2,last:now-600000}}}]]),d=overlayValues(g,'danger',{meta,camps,now});
 assert.equal(passing(meta,1),900,'the activity feed first');assert.equal(passing(meta,4),20,'else a day of traffic over 24 hours');
 for(const id of [1,4])assert.equal(d[id],systemRisk(g.systems.get(id),{history:meta.risk.s,traffic:{[id]:passing(meta,id)},live:camps,value:1e8,hull:'t1',now}).p);
 assert.ok(d[4]>d[1],'a camped low-sec system is worse than Jita');
});
test('values in words, as the tooltip and the legend say them',()=>{
 const name=id=>({99000001:'Goonswarm',500001:'Caldari State',500002:'Gallente Federation'})[id];
 const t=(o,id,v)=>valueText(o,id,v,{live,name,camps:new Map([[4,{gateKills:1}]])});
 assert.equal(t('sov',5),'Goonswarm');assert.equal(t('sov',1),'');assert.equal(sovOwner(live,4),500001);
 assert.equal(t('fw',4),'Caldari State · contested 50%');assert.equal(t('fw',2),'Gallente Federation · uncontested');
 assert.equal(t('incursion',3),'established');assert.equal(t('industry',1,0.0412),'4.12%');assert.equal(t('industry',2,undefined),'');
 assert.equal(t('kills24',4,30.4),'~30');assert.equal(t('shipKills',4,9),'9');
 assert.equal(t('danger',4,0.0123),'1.2% per pass · live gate camp');assert.equal(t('danger',1,0.0004),'<0.1% per pass');
 assert.equal(pct(0.25),'25%');
});
test('a feed is down when the overlay needs it and it failed or never came',()=>{
 assert.equal(feedDown('incursions',{live}),'incursions');assert.equal(feedDown('kills',{live}),'');
 assert.equal(feedDown('risk',{meta}),'');assert.equal(feedDown('risk',{}),'risk');assert.equal(feedDown('traffic',{}),'traffic');
 assert.equal(feedDown('industry',{costIndices}),'');assert.equal(feedDown('industry',{}),'industry');assert.equal(feedDown(undefined,{}),'');
});
test('legend facts: the highest value in view, the biggest owners and an empty overlay',()=>{
 const values=overlayValues(g,'shipKills',{live});
 assert.deepEqual(legendFacts('shipKills',[1,2,3],values,{live}),{max:3,owners:[],ownerCount:0,empty:false,campCount:0});
 assert.equal(legendFacts('shipKills',[2,3],values,{live}).empty,true);assert.equal(legendFacts('security',[2,3],values,{live}).empty,false);
 const sov=legendFacts('sov',[1,2,3,4,5],overlayValues(g,'sov',{live}),{live});
 assert.deepEqual(sov.owners,[[500001,1],[99000001,1]]);assert.equal(sov.ownerCount,2);
 assert.equal(legendFacts('danger',[1,4],{},{camps:new Map([[4,{gateKills:1}],[1,{gateKills:0}]])}).campCount,1);
});
test('List view rows: every column of a region, stations and their services, incursions and faction warfare',()=>{
 const rows=listRows(g,10,{live,meta,costIndices});
 assert.deepEqual(rows.map(r=>r.name),['Jita','Perimeter','Niarja']);
 assert.deepEqual(rows[0],{id:1,name:'Jita',sec:0.946,shipKills:3,kills24:12,kills7:80,jumps:1200,belts:0,stations:2,services:'Factory, Lab, Market',industry:0.0412,special:''});
 assert.equal(rows[1].special,'FW uncontested');assert.equal(rows[2].special,'Incursion (established)');assert.equal(rows[2].shipKills,0);
 assert.equal(listRows(g,20,{live})[0].special,'FW 50%');
});
