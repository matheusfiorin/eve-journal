// Writes the Android Plan tests' fixture (android/app/src/test/resources/plan-fixture.json) from the web's e2e fixture
// market, with every time pinned to NOW so the Kotlin tests' expected values never drift. It also holds the Crew map's
// calls (android/js/plan/crew.js): their arguments, what the engine has loaded, and the answer the committed bundle gives
// under Node. PlannerBridgeTest replays them through QuickJS; tests/android-crew.test.js fails when they are stale.
// Run after changing e2e/fixtures.js or a module the Crew map uses: node scripts/android-plan-fixture.mjs
import fs from 'node:fs';
import vm from 'node:vm';
import {fileURLToPath} from 'node:url';

export const FIXTURE = fileURLToPath(new URL('../android/app/src/test/resources/plan-fixture.json', import.meta.url));
const BUNDLE = fileURLToPath(new URL('../android/app/src/main/assets/planners.js', import.meta.url));
const NOW = 1795000000000;
const real = Date.now;
Date.now = () => NOW;
const {MARKET} = await import('../e2e/fixtures.js');
Date.now = real;
// generatedAt comes from new Date(), which the pin above does not reach.
export const market = () => ({now:NOW, universe:MARKET.universe, meta:{...MARKET.meta.data, generatedAt:new Date(NOW).toISOString()}, regions:MARKET.regions});

// Two pilots as the app's crew loader sends them: ESI skills and queue, wallet, where they are and in what, and the
// asset summary valued at ESI average prices (model.js assetHoldings rows).
const skill = (skill_id, level, sp) => ({skill_id, active_skill_level:level, trained_skill_level:level, skillpoints_in_skill:sp});
export const FIOFKA = {name:'Fiofka', id:2124810474, skills:{total_sp:12e6, skills:[skill(3386, 4, 1.2e6), skill(3410, 2, 9e4), skill(32918, 3, 2.2e5), skill(3380, 4, 4e5), skill(3387, 2, 4e4),
  skill(16622, 3, 1.3e5), skill(3300, 3, 1.3e5), skill(3327, 5, 2.56e5), skill(3412, 1, 1e4), skill(3330, 3, 4e4), skill(3301, 2, 1e4)]},
  queue:[{skill_id:3410, finished_level:3, queue_position:0, start_date:'2026-12-09T00:00:00Z', finish_date:'2026-12-14T00:00:00Z'}],
  wallet:1.2e8, location:30000144, ship:32880, shipName:'Venture', holdings:[{type:34, quantity:200000, value:1e6}, {type:32880, quantity:1, value:3e5}, {type:5008, quantity:100, value:5e5}]};
export const DECXUS = {name:'Decxus', id:2124815118, skills:{total_sp:6e6, skills:[skill(3380, 5, 1.28e6), skill(3402, 3, 4e4), skill(3388, 2, 6e4), skill(3446, 2, 2e4), skill(3443, 3, 4e4),
  skill(3342, 3, 4e4), skill(3453, 2, 1e4), skill(3455, 3, 4e4)]},
  queue:[], wallet:3e8, location:30002187, ship:649, shipName:'Tayra', holdings:[{type:649, quantity:1, value:1.5e6}, {type:35, quantity:50000, value:5e5}, {type:605, quantity:1, value:2e7}]};
export const COMMON = {
  names:{34:'Tritanium', 35:'Pyerite', 32880:'Venture', 605:'Heron', 5008:'Nanite Repair Paste'},
  categories:{34:'Material', 35:'Material', 32880:'Ship', 649:'Ship', 605:'Ship', 5008:'Charge'},
  // The skill groups as SkillGroups.json() sends them (and pilot.title takes them): [{name, types}].
  groups:[{name:'Resource Processing', types:[3386, 3410]}, {name:'Spaceship Command', types:[32918, 3327, 3330, 3342]}, {name:'Production', types:[3380, 3387, 3388]},
    {name:'Science', types:[3402]}, {name:'Trade', types:[16622, 3443]}, {name:'Social', types:[3446]}, {name:'Gunnery', types:[3300, 3301]}, {name:'Scanning', types:[3412]},
    {name:'Navigation', types:[3453, 3455]}],
  skillNames:{3327:'Spaceship Command', 3380:'Industry'},
  adjusted:{34:4, 35:9, 587:380000}, costIndices:{30000142:{manufacturing:0.02, researching_material_efficiency:0.01}, 30000144:{manufacturing:0.03, researching_material_efficiency:0.02}},
  goals:[{id:'g1', title:'Fly our first exploration fleet', pilot:'Fiofka', done:true}, {id:'g2', title:'Buy a Procurer', pilot:'Decxus', done:false}],
};
// [label, what the engine has loaded ('market': map, meta and book; 'universe': the map only), crew.plan arguments]
export const CREW = [
  ['two pilots sharing everything, market loaded', 'market', {...COMMON, me:'Fiofka', pilots:[DECXUS, FIOFKA]}],
  ['a wingmate who does not share counts with skills only', 'market', {...COMMON, me:'Fiofka', pilots:[FIOFKA, {...DECXUS, sharing:false}]}],
  ['no market loaded: no live picks', 'universe', {...COMMON, me:'Fiofka', pilots:[FIOFKA, DECXUS]}],
  ['one pilot', 'market', {...COMMON, me:'Fiofka', pilots:[FIOFKA]}],
];

// The bundle as QuickJS runs it on the phone, with the fixture's map (and for 'market', its meta and book) loaded.
export function engine(load) {
  const ctx = {}; vm.createContext(ctx); vm.runInContext(fs.readFileSync(BUNDLE, 'utf8'), ctx);
  const call = (name, args) => JSON.parse(ctx.EchelonPlanners.call(name, args)), m = market();
  call('universe.load', {universe:m.universe});
  if (load === 'market') { call('market.meta', {meta:m.meta}); call('market.book', {regions:m.regions}); }
  return call;
}
export const crewCalls = () => CREW.map(([label, load, args]) => ({label, load, args, expected:engine(load)('crew.plan', args)}));

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const text = JSON.stringify({...market(), crew:crewCalls()});
  fs.writeFileSync(FIXTURE, text);
  console.log('Wrote plan-fixture.json', text.length, 'bytes');
}
