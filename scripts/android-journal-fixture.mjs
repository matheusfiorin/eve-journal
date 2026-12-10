// Writes the Android Logbook tests' fixture (android/app/src/test/resources/journal-fixture.json): every journal call
// the app makes (android/js/journal.js), with its arguments and the answer the committed bundle gives under Node. The
// Kotlin test (JournalBridgeTest) runs the same calls through QuickJS and must get the same answers, so the phone
// validates and syncs entries exactly as the website does. tests/android-journal-fixture.test.js fails when this file
// is stale. Run after changing model.js, ui/syncplan.js or android/js/journal.js: node scripts/android-journal-fixture.mjs
import fs from 'node:fs';
import vm from 'node:vm';
import {fileURLToPath} from 'node:url';

export const FIXTURE = fileURLToPath(new URL('../android/app/src/test/resources/journal-fixture.json', import.meta.url));
const BUNDLE = fileURLToPath(new URL('../android/app/src/main/assets/planners.js', import.meta.url));
const FIOFKA = 2124810474, DECXUS = 2124815118, NOW = 1795000000000;
const owners = {Fiofka:FIOFKA, Decxus:DECXUS};

// Entries as the website stores them (key order id, title, pilot, date, body, category, updatedAt, then extras).
const entry = (id, title, pilot, date, extra = {}) => ({id, title, pilot, date, body:`Notes for ${title}.`, category:'Adventure', updatedAt:NOW - 1000, ...extra});
const a = entry('e-a', 'First trip into low-sec', 'Fiofka', '2026-12-01');
const b = entry('e-b', 'Wing fleet night', 'Both pilots', '2026-12-05', {category:'Fleet'});
const c = entry('e-c', 'Lost a Heron in Tama', 'Fiofka', '2026-12-08', {category:'Lesson learned', body:'Lost a Heron in Tama to 3 attackers.\nhttps://zkillboard.com/kill/123456/\n\nWhat happened, and what would I do differently?'});
const d = entry('e-d', 'Decxus builds a Venture', 'Decxus', '2026-11-20', {category:'Industry'});

// Run the calls through the bundle, as QuickJS does on the phone.
function engine() {
  const ctx = {}; vm.createContext(ctx); vm.runInContext(fs.readFileSync(BUNDLE, 'utf8'), ctx);
  return (name, args) => JSON.parse(ctx.EchelonPlanners.call(name, args));
}

export function calls() {
  const call = engine(), out = [];
  const run = (label, name, args) => { const expected = call(name, args); out.push({label, name, args, expected}); return expected; };

  // Validation: the stored shape, extra fields from a newer build kept, the web's limits and messages.
  run('a valid entry keeps extras and gets the stored key order', 'journal.validateEntry', {entry:{mood:'proud', body:'We made it.', title:' Jita run ', date:'2026-12-02', pilot:'Fiofka', id:'e-x', updatedAt:NOW}});
  run('a title over 160 characters is refused', 'journal.validateEntry', {entry:{...a, title:'x'.repeat(161)}});
  run('an impossible date is refused', 'journal.validateEntry', {entry:{...a, date:'2026-02-30'}});
  run('an empty body is refused', 'journal.validateEntry', {entry:{...a, body:'   '}});
  run('duplicate ids are refused', 'journal.validate', {entries:[a, {...b, id:'e-a'}]});
  run('an edit is stamped after the prior stamp even with a slow clock', 'journal.editedAt', {prior:{updatedAt:NOW + 5000}, now:NOW});
  run('a new entry is stamped now', 'journal.editedAt', {prior:null, now:NOW});

  // Search and filters.
  run('search matches titles and notes, newest first', 'journal.filter', {entries:[a, b, c, d], query:'heron'});
  run('pilot and focus combine', 'journal.filter', {entries:[a, b, c, d], pilot:'Fiofka', category:'Adventure'});
  run('no filter lists everything newest first', 'journal.filter', {entries:[a, b, c, d]});

  // Sync: what each pilot's session sends on a first sync (Both pilots goes with the pilot flying here).
  const empty = {cursor:{}, known:{}};
  run('first sync: Fiofka sends her entries and the Both pilots one', 'journal.changes', {entries:[a, b, d], meta:empty, pilotId:FIOFKA, owners, flying:FIOFKA});
  run('first sync: Decxus sends only his', 'journal.changes', {entries:[a, b, d], meta:empty, pilotId:DECXUS, owners, flying:FIOFKA});
  run('a pilot not on this phone: their entry goes with the pilot flying here', 'journal.changes', {entries:[d], meta:empty, pilotId:FIOFKA, owners:{Fiofka:FIOFKA}, flying:FIOFKA});
  run('pending counts every pilot on this phone', 'journal.pending', {entries:[a, b, d], meta:empty, pilotIds:[FIOFKA, DECXUS], owners, flying:FIOFKA});

  // The server took Fiofka's two: they are now agreed, so nothing is pending for them.
  const sent = call('journal.changes', {entries:[a, b], meta:empty, pilotId:FIOFKA, owners, flying:FIOFKA});
  const agreed = run('applied changes become the agreed versions', 'journal.applied', {meta:{...empty, cursor:{[FIOFKA]:7}}, applied:[{kind:'entry', id:'e-a', rev:5}, {kind:'entry', id:'e-b', rev:6}], sent, pilotId:FIOFKA});
  run('nothing changed since: nothing to send', 'journal.changes', {entries:[a, b], meta:agreed, pilotId:FIOFKA, owners, flying:FIOFKA});
  const edited = {...a, body:'Edited on the phone.', updatedAt:NOW};
  run('an edit is sent at the agreed rev', 'journal.changes', {entries:[edited, b], meta:agreed, pilotId:FIOFKA, owners, flying:FIOFKA});
  run('a delete is sent as a null record', 'journal.changes', {entries:[b], meta:agreed, pilotId:FIOFKA, owners, flying:FIOFKA});
  run('a goal or pref in the meta is ignored', 'journal.changes', {entries:[a, b], meta:{...agreed, known:{...agreed.known, 'goal:g1':{rev:3, owner:0, fp:'x'}, 'pref:haul:1':{rev:4, owner:1, fp:'y'}}}, pilotId:FIOFKA, owners, flying:FIOFKA});

  // Pulling: the server's records folded in.
  const theirs = {...a, body:'Edited on the website.', updatedAt:NOW + 10};
  run('an unchanged entry takes the website edit', 'journal.remote', {entries:[a, b], meta:agreed, records:[{kind:'entry', id:'e-a', rev:8, record:theirs}], pilotId:FIOFKA, ids:['copy-1'], now:NOW});
  run('both sides edited: the website keeps the id, the phone keeps a conflict copy', 'journal.remote', {entries:[edited, b], meta:agreed, records:[{kind:'entry', id:'e-a', rev:8, record:theirs}], pilotId:FIOFKA, ids:['copy-1'], now:NOW + 100});
  run('deleted on the website, unchanged here: deleted here', 'journal.remote', {entries:[a, b], meta:agreed, records:[{kind:'entry', id:'e-a', rev:9, record:null}], pilotId:FIOFKA, ids:['copy-1'], now:NOW});
  run('deleted on the website, edited here: the edit stays', 'journal.remote', {entries:[edited, b], meta:agreed, records:[{kind:'entry', id:'e-a', rev:9, record:null}], pilotId:FIOFKA, ids:['copy-1'], now:NOW});
  run('a new entry from the website arrives; goals and prefs are dropped', 'journal.remote', {entries:[a, b], meta:agreed, records:[{kind:'entry', id:'e-c', rev:10, record:c}, {kind:'goal', id:'g1', rev:11, record:{id:'g1', title:'Goal', pilot:'Both pilots', done:false}}, {kind:'pref', id:'haul:2124810474', rev:12, record:{id:'haul:2124810474', stops:[], value:'', volume:'', avoid:'', updatedAt:1}}], pilotId:FIOFKA, ids:['copy-1'], now:NOW});
  run('a record this phone would not accept is left out', 'journal.remote', {entries:[a, b], meta:agreed, records:[{kind:'entry', id:'e-x', rev:13, record:{id:'e-x', title:'', pilot:'Fiofka', date:'not a date', body:''}}, {kind:'entry', id:'e-y', rev:14, record:{...c, id:'e-z'}}], pilotId:FIOFKA, ids:[], now:NOW});
  run('an older rev than the agreed one is skipped', 'journal.remote', {entries:[a, b], meta:agreed, records:[{kind:'entry', id:'e-a', rev:4, record:theirs}], pilotId:FIOFKA, ids:[], now:NOW});
  run('an entry the server says is the other pilot\'s is handed over', 'journal.handOver', {meta:empty, denied:[{kind:'entry', id:'e-d'}, {kind:'goal', id:'g1'}], owner:DECXUS});

  // Backups: merge keeps the newer copy and deletes nothing; goals in the file are left alone.
  const backup = {version:1, goals:[{id:'g1', title:'Goal', pilot:'Both pilots', done:false}], entries:[{...a, body:'Older copy.', updatedAt:NOW - 5000}, c]};
  run('merge keeps newer copies and adds new entries', 'journal.merge', {entries:[a, b], incoming:backup});
  run('merge summary counts the entries', 'journal.mergeSummary', {entries:[a, b], incoming:backup});
  run('a file that is not a backup is refused', 'journal.merge', {entries:[a], incoming:{version:2, goals:[], entries:[]}});
  run('a file the website would refuse for its goals is refused here too', 'journal.mergeSummary', {entries:[a], incoming:{version:1, goals:[{id:'g1', title:'Goal', pilot:'Both pilots'}], entries:[c]}});
  return out;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const text = `${JSON.stringify({now:NOW, calls:calls()}, null, 1)}\n`;
  fs.writeFileSync(FIXTURE, text);
  console.log(`Wrote ${FIXTURE} (${calls().length} calls)`);
}
