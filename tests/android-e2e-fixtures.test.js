// FR-004 (docs/briefs/android-e2e-ci.md): the Android E2E fake backend serves synthetic data only, because its output ends
// up in screenshots, videos and logs on a public repo. Every fixture is scanned for (a) production hosts, (b) secrets
// that are not obviously fake, (c) places that are not public NPC places (J-space never), and (d) real characters
// other than the two pilots, whose public ids and names are already in the repo.
import test from 'node:test';
import assert from 'node:assert/strict';
import {readdir, readFile} from 'node:fs/promises';

const DIR = new URL('../android/e2e/fixtures/', import.meta.url);
const SERVER = new URL('../android/e2e/server.mjs', import.meta.url);
const PILOTS = new Set([2124810474, 2124815118]);
const SYNTHETIC_CHARACTERS = 9000000000;
// The production Worker host is read from the app's own build file, so the test follows it if it moves.
const gradle = await readFile(new URL('../android/app/build.gradle.kts', import.meta.url), 'utf8');
const WORKER = new URL(gradle.match(/"API_BASE",\s*"\\"(https:\/\/[^\\"]+)\\""/)[1]).host;
export const FORBIDDEN = [WORKER, 'workers.dev', 'eveonline.com', 'evetech.net'];
const SECRET = /token|session|^code$|refresh|access/i;
// Id ranges that name a place (CCP's id ranges): solar systems (J-space is 31000000–31999999), celestials (planets,
// moons, stargates), NPC stations, and player structures (about 1.02e12–1.1e12; epoch ms sit far above).
const PLACES = [[30000000, 33999999], [40000000, 50999999], [60000000, 64999999], [1000000000000, 1099999999999]];
const JSPACE = [31000000, 31999999];
// A round ISK amount in these ranges is flagged too: give fixtures amounts outside them rather than narrowing the scan.
// Character ids: the old block below the NPC/corp ranges and the 2.1e9 block every character since 2016 gets.
const CHARACTERS = [[90000000, 97999999], [2100000000, 2199999999]];
const within = (n, [a, b]) => n >= a && n <= b;

// Every problem in one fixture value, as "path: reason" strings.
export function violations(value, allowed, path = '$') {
  const found = [];
  const number = (n, at) => {
    if (!Number.isInteger(n)) return;
    if (within(n, JSPACE)) found.push(`${at}: J-space system ${n}`);
    else if (PLACES.some(r => within(n, r)) && !allowed.has(n)) found.push(`${at}: location ${n} is not in allowed-locations.json`);
    if (n >= SYNTHETIC_CHARACTERS || PILOTS.has(n)) return;
    if (CHARACTERS.some(r => within(n, r))) found.push(`${at}: character ${n} is neither a pilot nor synthetic (>= ${SYNTHETIC_CHARACTERS})`);
  };
  const text = (s, at) => {
    for (const host of FORBIDDEN) if (s.toLowerCase().includes(host)) found.push(`${at}: mentions ${host}`);
    if (/^\d+$/.test(s)) number(Number(s), at);
  };
  const walk = (v, at, key) => {
    if (typeof v === 'string') { text(v, at); if (key !== undefined && SECRET.test(key) && !v.startsWith('e2e-')) found.push(`${at}: ${key} does not start with e2e-`); }
    else if (typeof v === 'number') number(v, at);
    else if (Array.isArray(v)) v.forEach((x, i) => walk(x, `${at}[${i}]`));
    else if (v && typeof v === 'object') for (const [k, x] of Object.entries(v)) { text(k, `${at} key ${k}`); walk(x, `${at}.${k}`, k); }
  };
  walk(value, path);
  return found;
}

const files = (await readdir(DIR)).filter(f => f.endsWith('.json')).sort();
const read = async f => JSON.parse(await readFile(new URL(f, DIR), 'utf8'));
const allowedList = files.includes('allowed-locations.json') ? (await read('allowed-locations.json')).locations : [];
const allowed = new Set(allowedList.map(l => l.id));

test('the checker catches each kind of leak', () => {
  const ok = new Set([30000142, 60003760]);
  const cases = {
    'a: Worker host':{url:`https://${WORKER}/api/session`}, 'a: SSO':{u:'https://login.eveonline.com/v2/oauth/authorize'}, 'a: ESI':{u:'https://esi.evetech.net/latest/'},
    'b: session':{session:'b'.repeat(43)}, 'b: token':{access_token:'abc'}, 'b: code':{code:'K'}, 'b: refresh':{refresh:'r'},
    'c: J-space':{solar_system_id:31000005}, 'c: J-space key':{stacks:{31000537:[]}}, 'c: unlisted station':{station_id:60000004}, 'c: structure':{location_id:1035466617946}, 'c: as text':{id:'30002659'},
    'd: real character':{issuer_id:2112625428}, 'd: old character':{members:[[91000001, 'Someone']]}};
  for (const [name, value] of Object.entries(cases)) assert.notDeepEqual(violations(value, ok), [], name);
  assert.deepEqual(violations({solar_system_id:30000142, station:60003760, at:Date.now(), corp:98999901, region:10000002, pilot:2124810474, other:9000000001, session:'e2e-x', type_id:34}, ok), []);
});

test('the fixtures exist and every place they name is a listed public one', async () => {
  for (const f of ['allowed-locations.json', 'session.json', 'public-pilots.json', 'wing.json', 'market.json', 'universe.json', 'esi.json']) assert.ok(files.includes(f), f);
  assert.ok(allowedList.length > 0);
  for (const l of allowedList) {
    assert.ok(Number.isInteger(l.id) && typeof l.name === 'string' && l.name, JSON.stringify(l));
    assert.ok(!within(l.id, JSPACE), `${l.name} is in J-space`);
  }
});

for (const f of files) test(`fixture ${f} is synthetic`, async () => {
  assert.deepEqual(violations(await read(f), allowed, f), []);
});

test('the fake server names no production host', async () => {
  const source = await readFile(SERVER, 'utf8');
  for (const host of FORBIDDEN) assert.ok(!source.toLowerCase().includes(host), host);
});
