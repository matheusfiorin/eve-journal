import test from 'node:test';
import assert from 'node:assert/strict';
import {nextUp, MAX_STEPS} from '../nextup.js';
import {duration, plural, left, format} from '../model.js';

const NOW = Date.parse('2026-12-10T12:00:00Z');
const at = h => new Date(NOW + h * 3600000).toISOString();
const base = {me:'fiofka', name:'Fiofka', now:NOW};
const queue = endsInHours => [{skill_id:3380, finished_level:4, start_date:at(-1), finish_date:at(endsInHours)}];
const opportunities = {
  start:'Jita',
  industry:{profitDay:1.25e6, payback:3.24, invest:4.5e6, plan:'a Hobgoblin I run'},
  mining:{iskHour:8.4e6, ship:'Venture', flyable:true, jumps:2, kills:0, plan:'Veldspar at Perimeter'},
  exploration:{quiet:7, best:'Sobaseki', jumps:1},
};
const titles = steps => steps.map(s => s.title);

test('an empty queue comes first and opens training', () => {
  const [first] = nextUp({...base, queue:[]});
  assert.deepEqual(first, {kind:'alert', label:'Training', title:'Add a skill to your queue', why:'Nothing is training. Every idle hour is skill points lost.', go:'training', button:'Open training'});
});

test('a queue that finished is empty; a paused queue and one ending within a day get their own rows', () => {
  assert.equal(nextUp({...base, queue:queue(-0.5)})[0].title, 'Add a skill to your queue');
  const paused = [{skill_id:3380, finished_level:4, start_date:at(2), finish_date:at(30)}];
  assert.equal(nextUp({...base, queue:paused})[0].title, 'Start your skill queue');
  const ending = nextUp({...base, queue:queue(5)})[0];
  assert.equal(ending.title, 'Queue more skills');
  assert.equal(ending.why, `Your queue runs out in ${left(at(5), NOW)}.`);
  assert.equal(ending.why, 'Your queue runs out in 5h.');
  assert.deepEqual(nextUp({...base, queue:queue(48)}), [], 'a healthy queue says nothing');
  assert.deepEqual(nextUp({...base}), [], 'no queue known: no training row');
});

test('finished jobs name who can collect them; a job ending within a day says how long is left', () => {
  const jobs = [
    {status:'active', end_date:at(-1), product_type_id:2454, runs:10, who:'Fiofka'},
    {status:'ready', end_date:at(-3), product_type_id:2454, runs:1, who:'Decxus'},
    {status:'active', end_date:at(40), product_type_id:2454, runs:1, who:'Decxus'},
  ];
  const [row] = nextUp({...base, jobs});
  assert.deepEqual(row, {kind:'alert', label:'Jobs', title:'Deliver 2 finished jobs', why:'Fiofka and Decxus can collect the output and start the next run.', figure:'2', note:'ready', go:'earn/jobs', button:'Open jobs'});
  const soon = nextUp({...base, jobs:[{status:'active', end_date:at(3.5), product_type_id:2454, runs:3, who:'Decxus'}], nameOf:id => ({2454:'Hobgoblin I'})[id]})[0];
  assert.equal(soon.title, 'Hobgoblin I job finishes soon');
  assert.equal(soon.why, 'Decxus’s 3 runs are done in 3h 30m. Have the next job ready.');
  assert.equal(soon.figure, '3h 30m');
  assert.equal(soon.note, 'left');
  assert.equal(nextUp({...base, jobs:[{status:'active', end_date:at(2), product_type_id:1, runs:1, who:'Decxus'}]})[0].why, 'Decxus’s 1 run is done in 2h. Have the next job ready.');
  const both = nextUp({...base, jobs:[{status:'ready', end_date:at(-1), who:'Fiofka', runs:1}, {status:'active', end_date:at(4), product_type_id:2454, runs:1, who:'Decxus'}]})[0];
  assert.equal(both.title, 'Deliver 1 finished job', 'a job still running does not count as finished');
  assert.equal(both.why, 'Fiofka can collect the output and start the next run.');
  assert.deepEqual(nextUp({...base, jobs:[{status:'active', end_date:at(25), runs:1, who:'Decxus'}, {status:'delivered', end_date:at(-5), who:'Decxus'}]}), [], 'later and delivered jobs wait');
});

test('the market picks come in order: build, mine, then scan, with their figures', () => {
  const steps = nextUp({...base, opportunities});
  assert.deepEqual(titles(steps), ['Start a Hobgoblin I run', 'Mine Veldspar at Perimeter', 'Scan from Sobaseki']);
  const [build, mine, scan] = steps;
  assert.deepEqual(build, {kind:'passive', act:'industry', label:'Industry', title:'Start a Hobgoblin I run', why:'4.5M ISK to start, pays back in 3.2 days, and it builds while you fly.', figure:'+1.3M', note:'ISK/day', go:'industry', button:'Plan the build'});
  assert.equal(mine.why, '2 jumps in your Venture · quiet last hour.');
  assert.equal(mine.figure, '8.4M');
  assert.equal(mine.note, 'ISK/hour');
  assert.equal(scan.why, 'Sobaseki is 1 jump out, the start of a quiet loop from Jita.');
  assert.equal(scan.figure, '7');
});

test('mining words follow the ship and the last hour; a quick payback reads as under a day', () => {
  const mine = {...opportunities.mining, jumps:0, flyable:false, ship:'Procurer', kills:3};
  assert.equal(nextUp({...base, opportunities:{mining:mine}})[0].why, 'Right here in a Procurer (train its hull skill first) · 3 ships killed there last hour.');
  assert.match(nextUp({...base, opportunities:{industry:{...opportunities.industry, payback:0.4}}})[0].why, /pays back in under a day,/);
});

test('the wing asks for a skill only when it is mine and the activity scores 25 or more', () => {
  const cap = (pilot, score) => ({activity:'mining', label:'Mining', score, next:{kind:'skill', pilot, label:'Fiofka: train Mining IV', why:'It adds 5% yield.'}});
  const [row] = nextUp({...base, caps:[cap('decxus', 80), cap('fiofka', 40)]});
  assert.deepEqual(row, {kind:'training', act:'mining', label:'Training', title:'Queue Mining IV', why:'It adds 5% yield. Mining is one of the wing’s strengths tonight.', figure:'40', note:'Mining readiness', go:'training', button:'Open training'});
  assert.deepEqual(nextUp({...base, caps:[cap('fiofka', 24)]}), []);
  assert.deepEqual(nextUp({...base, caps:[{...cap('fiofka', 90), next:{kind:'ship', pilot:'fiofka', label:'Buy a Venture'}}]}), []);
});

test('a saved haul with two stops or more, and the goal step due soonest', () => {
  assert.deepEqual(nextUp({...base, haulStops:['Jita', '']}), [], 'one stop is not a haul');
  assert.deepEqual(nextUp({...base, haulStops:['Jita', '', 'Amarr']})[0], {kind:'together', act:'hauling', label:'Hauling', title:'Finish your haul to Amarr', why:'2 stops saved in your haul plan.', go:'hauling', button:'Resume'});
  const goals = [
    {title:'Buy a Retriever', steps:[{text:'Save 30M', done:true}, {text:'Train Mining Barge I', done:false}]},
    {title:'Hulk by spring', due:'2027-03-01', steps:[{text:'Exhumers I', done:false}]},
    {title:'Done already', done:true, due:'2026-01-01', steps:[{text:'x', done:false}]},
    {title:'All steps done', due:'2026-01-01', steps:[{text:'x', done:true}]},
  ];
  assert.deepEqual(nextUp({...base, goals})[0], {kind:'together', label:'Goal', title:'Exhumers I', why:'Next step toward “Hulk by spring”, due 2027-03-01.', figure:'0/1', note:'steps done', go:'goals', button:'Open goals'});
  assert.equal(nextUp({...base, goals:goals.slice(0, 1)})[0].why, 'Next step toward “Buy a Retriever”.');
});

test('the order is fixed and the list stops at five', () => {
  const caps = [{activity:'mining', label:'Mining', score:60, next:{kind:'skill', pilot:'fiofka', label:'Fiofka: train Mining IV', why:'More yield.'}}];
  const steps = nextUp({...base, queue:[], jobs:[{status:'ready', end_date:at(-1), who:'Fiofka', runs:1}], opportunities, caps,
    haulStops:['Jita', 'Amarr'], goals:[{title:'G', steps:[{text:'S', done:false}]}]});
  assert.equal(MAX_STEPS, 5);
  assert.deepEqual(steps.map(s => s.label), ['Training', 'Jobs', 'Industry', 'Mining', 'Exploration']);
  const fewer = nextUp({...base, caps, haulStops:['Jita', 'Amarr'], goals:[{title:'G', steps:[{text:'S', done:false}]}]});
  assert.deepEqual(fewer.map(s => s.label), ['Training', 'Hauling', 'Goal']);
});

test('missing inputs give an empty list, never an error', () => {
  assert.deepEqual(nextUp({...base, queue:null, jobs:null, opportunities:null, caps:null, haulStops:null, goals:null}), []);
});

test('the shared text helpers keep the website’s wording', () => {
  assert.equal(duration(90 * 60), '1h 30m');
  assert.equal(duration(26 * 3600), '1d 2h');
  assert.equal(duration(20), '1 min');
  assert.equal(plural(1, 'run'), '1 run');
  assert.equal(plural(2, 'run'), '2 runs');
  assert.equal(left(at(-1), NOW), 'Finished');
  assert.equal(left('never', NOW), 'Not scheduled');
  assert.equal(format(1.25e6, 'isk'), '1.3M ISK');
  assert.equal(format(NaN, 'isk'), '—');
  assert.equal(format(30, 'h'), '1d 6h');
});
