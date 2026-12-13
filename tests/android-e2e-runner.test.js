// The Android E2E runner (android/e2e/run.mjs, brief docs/briefs/android-e2e-ci.md): flows one by one, one retry that is
// reported as flaky (FR-008), demo recordings capped at 170 s (FR-007), server-log checks a flow declares (FR-005).
// The device side (adb, Maestro) runs only in CI; these tests drive the logic with a fake attempt, and deviceAttempt with
// stand-ins for adb and Maestro.
import test from 'node:test';
import assert from 'node:assert/strict';
import {mkdir, mkdtemp, readFile, readdir, rm, writeFile} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import {delimiter, join} from 'node:path';
import {fileURLToPath} from 'node:url';
import {annotations, artifacts, deviceAttempt, failed, flowInfo, forbiddenHosts, judge, mergeReports, parseShard, postChecks, resetBackend, runFlows, serverLogMissing, shardFlows, summary} from '../android/e2e/run.mjs';
import {mergeOutputs} from '../android/e2e/merge.mjs';
import {startServer} from '../android/e2e/server.mjs';

test('flowInfo reads the tags of the config header, inline or as a list', () => {
  assert.deepEqual(flowInfo('haul', 'appId: com.echelon.eve.e2e\ntags: [demo, plan]\n---\n- launchApp\n').tags, ['demo', 'plan']);
  assert.deepEqual(flowInfo('nav', 'appId: x\ntags:\n  - shell\n  - "demo"\nname: Nav\n---\n- launchApp\n').tags, ['shell', 'demo']);
  assert.deepEqual(flowInfo('none', 'appId: x\n---\n- launchApp\n').tags, []);
  // Commands after the header are not tags, even when they look like a list.
  assert.deepEqual(flowInfo('late', 'appId: x\n---\n- tags: [demo]\n').tags, []);
});

test('flowInfo reads the server-log lines a flow expects, in file order', () => {
  const f = flowInfo('sign-in', 'appId: x\n# server-log: GET /auth/start 302 pilot=1\n---\n- launchApp\n#   server-log:   POST /api/mobile/redeem 200 pilot=1  \n');
  assert.equal(f.name, 'sign-in');
  assert.equal(f.demo, false);
  assert.deepEqual(f.expect, ['GET /auth/start 302 pilot=1', 'POST /api/mobile/redeem 200 pilot=1']);
  assert.equal(flowInfo('d', 'appId: x\ntags: [demo]\n---\n').demo, true);
});

test('serverLogMissing names the first expected line not found after the previous one', () => {
  const log = '2026-12-08T10:00:00.000Z GET /api/public/pilots 200\n2026-12-08T10:00:01.000Z GET /auth/start 302 pilot=1\n2026-12-08T10:00:02.000Z POST /api/mobile/redeem 400\n2026-12-08T10:00:03.000Z POST /api/mobile/redeem 200 pilot=1\n';
  assert.equal(serverLogMissing(['GET /auth/start 302 pilot=1', 'POST /api/mobile/redeem 200 pilot=1'], log), null);
  assert.equal(serverLogMissing([], ''), null);
  // Order matters: a redeem before the start does not count.
  assert.equal(serverLogMissing(['POST /api/mobile/redeem 200 pilot=1', 'GET /auth/start 302 pilot=1'], log), 'GET /auth/start 302 pilot=1');
  // The other pilot, or a failed redeem, is not the line the flow asked for.
  assert.equal(serverLogMissing(['GET /auth/start 302 pilot=2'], log), 'GET /auth/start 302 pilot=2');
  // A line is matched whole after the timestamp, so "pilot=1" does not match "pilot=12".
  assert.equal(serverLogMissing(['GET /auth/start 302 pilot=1'], '2026-12-08T10:00:01.000Z GET /auth/start 302 pilot=12\n'), 'GET /auth/start 302 pilot=1');
});

const flow = (name, demo = false) => ({name, tags: demo ? ['demo'] : [], demo, expect: []});

test('runFlows runs each flow once when it passes, in order', async () => {
  const calls = [];
  const results = await runFlows([flow('a'), flow('b')], async (f, n) => { calls.push(`${f.name}#${n}`); return {ok: true, seconds: 3}; });
  assert.deepEqual(calls, ['a#1', 'b#1']);
  assert.deepEqual(results.map(r => [r.name, r.status, r.attempts.length]), [['a', 'passed', 1], ['b', 'passed', 1]]);
});

test('runFlows retries a failed flow exactly once: a pass on the retry is flaky, two failures fail', async () => {
  const calls = [];
  const plan = {a: [false, true], b: [false, false], c: [true]};
  const results = await runFlows([flow('a'), flow('b'), flow('c')], async (f, n) => {
    calls.push(`${f.name}#${n}`);
    const ok = plan[f.name][n - 1];
    return {ok, seconds: 1, reason: ok ? null : `attempt ${n} failed`};
  });
  assert.deepEqual(calls, ['a#1', 'a#2', 'b#1', 'b#2', 'c#1']);
  assert.deepEqual(results.map(r => r.status), ['flaky', 'failed', 'passed']);
  // The first attempt's reason stays with a flaky flow (its evidence is kept too).
  assert.equal(results[0].attempts[0].reason, 'attempt 1 failed');
  assert.equal(results[1].attempts[1].reason, 'attempt 2 failed');
});

test('runFlows counts a thrown attempt as a failed one', async () => {
  let n = 0;
  const [r] = await runFlows([flow('boom')], async () => { if (++n === 1) throw new Error('adb: device offline'); return {ok: true, seconds: 1}; });
  assert.equal(r.status, 'flaky');
  assert.equal(r.attempts[0].ok, false);
  assert.match(r.attempts[0].reason, /device offline/);
});

// The fake backend lives for the whole run: without a reset a flow (or its retry) would see the sessions and journal
// rows an earlier attempt left there.
test('runFlows resets the fake backend before every attempt, retries included', async () => {
  const calls = [];
  const results = await runFlows([flow('a'), flow('b')], async (f, n) => { calls.push(`${f.name}#${n}`); return {ok: f.name === 'b' || n === 2, seconds: 1}; },
    null, {reset: async (f, n) => { calls.push(`reset ${f.name}#${n}`); }});
  assert.deepEqual(calls, ['reset a#1', 'a#1', 'reset a#2', 'a#2', 'reset b#1', 'b#1']);
  assert.deepEqual(results.map(r => r.status), ['flaky', 'passed']);
});

test('runFlows fails an attempt whose reset failed, without running it', async () => {
  const calls = [];
  let n = 0;
  const [r] = await runFlows([flow('a')], async (f, k) => { calls.push(`a#${k}`); return {ok: true, seconds: 1}; },
    null, {reset: async () => { if (++n === 1) throw new Error('reset answered 599'); }});
  assert.deepEqual(calls, ['a#2']);
  assert.equal(r.status, 'flaky');
  assert.match(r.attempts[0].reason, /Runner error: reset answered 599/);
});

test('resetBackend posts /_e2e/reset to the fake backend and throws when it does not answer 200', async t => {
  const out = await mkdtemp(join(tmpdir(), 'echelon-e2e-'));
  const s = await startServer({port: 0, out});
  t.after(async () => { await s.close(); await rm(out, {recursive: true, force: true}); });
  await resetBackend(s.url);
  assert.match(await readFile(join(out, 'server.log'), 'utf8'), /POST \/_e2e\/reset 200\n$/);
  await assert.rejects(resetBackend(`${s.url}/elsewhere`), /599/);
});

test('judge passes a flow only when Maestro passed and every server-log line is there', () => {
  assert.deepEqual(judge(flow('a'), {exit: 0, seconds: 20, missing: null}), {ok: true, reason: null});
  assert.deepEqual(judge(flow('a'), {exit: 1, seconds: 20, missing: null}), {ok: false, reason: 'Maestro failed (exit 1)'});
  assert.deepEqual(judge(flow('a'), {exit: 0, seconds: 20, missing: 'POST /api/mobile/redeem 200 pilot=1'}), {ok: false, reason: 'Server log has no "POST /api/mobile/redeem 200 pilot=1"'});
});

test('judge fails a demo whose recording reached the 170 s cap, and only a demo', () => {
  assert.deepEqual(judge(flow('d', true), {exit: 0, seconds: 169.9, missing: null}), {ok: true, reason: null});
  assert.deepEqual(judge(flow('d', true), {exit: 0, seconds: 170, missing: null}), {ok: false, reason: 'Demo recording cut at 170 s (the flow ran 170 s)'});
  assert.deepEqual(judge(flow('a'), {exit: 0, seconds: 200, missing: null}), {ok: true, reason: null});
});

test('judge fails a demo whose recorder stopped early (adb lost the device), with the time the flow really ran', () => {
  // CI run 48118581746: the device went offline 26 s into the first flow and took the recorder with it; the summary
  // said "170 s" because a stopped recorder was taken for the time limit.
  assert.deepEqual(judge(flow('d', true), {exit: 0, seconds: 26.3, missing: null, recorderStopped: true}), {ok: false, reason: 'Demo recording stopped before the flow ended (the flow ran 26 s)'});
  assert.deepEqual(judge(flow('d', true), {exit: 0, seconds: 171, missing: null, recorderStopped: true}), {ok: false, reason: 'Demo recording cut at 170 s (the flow ran 171 s)'});
  assert.deepEqual(judge(flow('d', true), {exit: 1, seconds: 26.3, missing: null, recorderStopped: true}), {ok: false, reason: 'Maestro failed (exit 1)'});
  assert.deepEqual(judge(flow('a'), {exit: 0, seconds: 26.3, missing: null, recorderStopped: true}), {ok: true, reason: null});
});

const results = [
  {name: 'navigation', tags: [], demo: false, status: 'passed', attempts: [{ok: true, seconds: 31.2}]},
  {name: 'sign-in', tags: [], demo: false, status: 'flaky', attempts: [{ok: false, seconds: 40, reason: 'Maestro failed (exit 1)'}, {ok: true, seconds: 38}]},
  {name: 'haul-route', tags: ['demo'], demo: true, status: 'passed', attempts: [{ok: true, seconds: 90, video: 'demos/haul-route.mp4', videoBytes: 31 * 1024 * 1024}]},
  {name: 'corp', tags: [], demo: false, status: 'failed', attempts: [{ok: false, seconds: 12, reason: 'Maestro failed (exit 1)'}, {ok: false, seconds: 11, reason: 'Server log has no "GET /api/corp 200"'}]},
];

test('summary lists every flow with its result, attempts, time and the reason a flaky or failed flow gave', () => {
  const md = summary(results);
  assert.match(md, /^## Android E2E/m);
  assert.match(md, /1 failed, 1 flaky, 2 passed/);
  assert.match(md, /\| navigation \| passed \| 1 \| 31 s \|/);
  assert.match(md, /\| sign-in \| \*\*flaky\*\* \| 2 \| 78 s \| attempt 1: Maestro failed \(exit 1\) \|/);
  assert.match(md, /\| haul-route \(demo\) \| passed \| 1 \| 90 s \| video: demo-haul-route, 31\.0 MB \|/);
  assert.match(md, /\| corp \| \*\*failed\*\* \| 2 \| 23 s \| attempt 1: Maestro failed \(exit 1\); attempt 2: Server log has no "GET \/api\/corp 200" \|/);
});

test('annotations warn about flaky flows and big demos, and mark failed flows as errors', () => {
  assert.deepEqual(annotations(results), [
    '::warning title=Flaky E2E flow::sign-in passed only on the retry (attempt 1: Maestro failed (exit 1))',
    '::warning title=Large demo video::demo-haul-route is 31.0 MB (over 30 MB)',
    '::error title=E2E flow failed::corp failed twice (Server log has no "GET /api/corp 200")',
  ]);
  assert.deepEqual(annotations([results[0]]), []);
});

test('runFlows hands the results so far to onFlow after each flow (the report survives a run cut short)', async () => {
  const seen = [];
  await runFlows([flow('a'), flow('b')], async () => ({ok: true, seconds: 1}), r => { seen.push(r.map(x => x.name)); });
  assert.deepEqual(seen, [['a'], ['a', 'b']]);
});

test('artifacts names one demo-<flow> per passing demo (14 days) and one e2e-failure-<flow> per failed or flaky flow (7 days)', () => {
  assert.deepEqual(artifacts(results), [
    {name: 'e2e-failure-sign-in', path: 'flows/sign-in', days: 7},
    {name: 'demo-haul-route', path: 'demos/haul-route.mp4', days: 14},
    {name: 'e2e-failure-corp', path: 'flows/corp', days: 7},
  ]);
  // A demo that failed twice has no video, only its evidence; a flaky demo has both.
  const demo = status => ({name: 'd', tags: ['demo'], demo: true, status, attempts: status === 'failed' ? [{ok: false}, {ok: false}] : [{ok: false}, {ok: true, video: 'demos/d.mp4', videoBytes: 1}]});
  assert.deepEqual(artifacts([demo('failed')]).map(a => a.name), ['e2e-failure-d']);
  assert.deepEqual(artifacts([demo('flaky')]).map(a => a.name), ['demo-d', 'e2e-failure-d']);
  assert.deepEqual(artifacts([results[0]]), []);
});

test('forbiddenHosts reads the production Worker host from the app build file, then the other hosts no output may name', () => {
  const gradle = 'buildConfigField("String", "API_BASE", "\\"https://api.example.workers.dev\\"")\nbuildConfigField("String", "API_BASE", "\\"http://10.0.2.2:8787\\"")\n';
  assert.deepEqual(forbiddenHosts(gradle), ['api.example.workers.dev', 'workers.dev', 'eveonline.com', 'evetech.net']);
  assert.throws(() => forbiddenHosts('buildConfigField("String", "API_BASE", "\\"http://10.0.2.2:8787\\"")'), /API_BASE/);
});

// An output folder as the runner leaves it, with the given files (path → content).
async function outDir(t, files) {
  const out = await mkdtemp(join(tmpdir(), 'echelon-e2e-checks-'));
  t.after(() => rm(out, {recursive: true, force: true}));
  for (const [p, text] of Object.entries(files)) { await mkdir(join(out, p, '..'), {recursive: true}); await writeFile(join(out, p), text); }
  return out;
}
const FORBIDDEN = ['api.example.workers.dev', 'workers.dev', 'eveonline.com', 'evetech.net'];
const clean = {
  'server.log': '2026-12-08T10:00:00.000Z GET /api/public/pilots 200\n',
  'flows/navigation/attempt-1/logcat.txt': '12-08 10:00:00.000  1  1 I Echelon: ok\n',
  'flows/navigation/attempt-1/maestro.txt': 'Flow passed\n',
};

test('postChecks passes a clean run: no unknown path, no E2E-BLOCKED, no forbidden host', async t => {
  const checks = await postChecks(await outDir(t, clean), FORBIDDEN);
  assert.deepEqual(checks.map(c => [c.name, c.ok, c.detail]), [['unknown-paths', true, null], ['e2e-blocked', true, null], ['forbidden-hosts', true, null]]);
  assert.equal(failed([], checks), false);
});

test('postChecks fails the run when the fake backend logged an unknown path, even if every flow passed (FR-003)', async t => {
  const out = await outDir(t, {...clean, 'unknown-paths.log': 'GET /api/new-thing\nGET /api/new-thing\nPOST /_esi/other/\n'});
  const c = (await postChecks(out, FORBIDDEN)).find(x => x.name === 'unknown-paths');
  assert.deepEqual([c.ok, c.detail], [false, 'The app asked the fake backend for paths it does not know: GET /api/new-thing, POST /_esi/other/']);
  assert.equal(failed([results[0]], [c]), true);
});

test('postChecks fails the run on an E2E-BLOCKED line in any attempt\'s logcat, naming the attempt and host (FR-012)', async t => {
  const out = await outDir(t, {...clean, 'flows/sign-in/attempt-2/logcat.txt': '12-08 10:00:01.000  1  2 W Echelon: E2E-BLOCKED tracker.example.com\n'});
  const c = (await postChecks(out, FORBIDDEN)).find(x => x.name === 'e2e-blocked');
  assert.deepEqual([c.ok, c.detail], [false, 'The app tried to leave the fake backend: flows/sign-in/attempt-2: tracker.example.com']);
});

test('postChecks scans every text file for the forbidden hosts, case-insensitively, and skips images and videos (FR-004)', async t => {
  const out = await outDir(t, {...clean,
    'flows/haul-route/attempt-1/maestro/commands-haul-route.json': '{"text":"https://ESI.EVETECH.NET/latest/"}',
    'server.out': 'listening, proxy for api.example.workers.dev\n',
    'flows/haul-route/attempt-1/last.png': 'eveonline.com', 'demos/haul-route.mp4': 'evetech.net'});
  const c = (await postChecks(out, FORBIDDEN)).find(x => x.name === 'forbidden-hosts');
  assert.equal(c.ok, false);
  assert.equal(c.detail, 'Outputs name a host no e2e run may reach: flows/haul-route/attempt-1/maestro/commands-haul-route.json: evetech.net; server.out: api.example.workers.dev, workers.dev');
});

test('summary and annotations report a failed check; failed() is true for a failed flow or check, not for a flaky one', () => {
  const checks = [{name: 'unknown-paths', ok: false, detail: 'The app asked the fake backend for paths it does not know: GET /x'}, {name: 'e2e-blocked', ok: true, detail: null}];
  const md = summary([results[0]], checks);
  assert.match(md, /^Checks: \*\*unknown-paths failed\*\*, e2e-blocked passed\.$/m);
  assert.match(md, /^- unknown-paths: The app asked the fake backend for paths it does not know: GET \/x$/m);
  assert.doesNotMatch(summary([results[0]]), /Checks:/);
  assert.deepEqual(annotations([results[0]], checks), ['::error title=E2E check failed (unknown-paths)::The app asked the fake backend for paths it does not know: GET /x']);
  assert.equal(failed([results[1]], [checks[1]]), false);
  assert.equal(failed([results[3]], []), true);
});

// deviceAttempt against stand-ins for adb and Maestro (tests/fixtures/android-e2e-bin): the files each attempt keeps.
const BIN = fileURLToPath(new URL('./fixtures/android-e2e-bin/', import.meta.url));
async function device(t, env) {
  const out = await mkdtemp(join(tmpdir(), 'echelon-e2e-run-'));
  await writeFile(join(out, 'server.log'), '2026-12-08T09:59:00.000Z GET /api/public/pilots 200\n');
  const set = {PATH: `${BIN}${delimiter}${process.env.PATH}`, FAKE_SERVER_LOG: join(out, 'server.log'), ...env};
  const saved = Object.fromEntries(Object.keys(set).map(k => [k, process.env[k]]));
  Object.assign(process.env, set);
  t.after(async () => {
    for (const [k, v] of Object.entries(saved)) if (v === undefined) delete process.env[k]; else process.env[k] = v;
    await rm(out, {recursive: true, force: true});
  });
  return out;
}
const unix = {skip: process.platform === 'win32' ? 'the adb and Maestro stand-ins are shell scripts' : false};

test('deviceAttempt keeps the evidence of a failed attempt: Maestro output, logcat, its server-log slice, screen and recording', unix, async t => {
  const out = await device(t, {FAKE_MAESTRO_EXIT: '1', FAKE_SERVER_LINE: 'GET /auth/start 302 pilot=1'});
  const a = await deviceAttempt({name: 'sign-in', tags: [], demo: false, expect: [], file: '/flows/sign-in.yaml'}, 1, {out});
  assert.equal(a.ok, false);
  assert.equal(a.reason, 'Maestro failed (exit 1)');
  assert.equal(a.dir, join('flows', 'sign-in', 'attempt-1'));
  const dir = join(out, a.dir);
  assert.deepEqual((await readdir(dir)).sort(), ['last.png', 'logcat.txt', 'maestro', 'maestro.txt', 'screen.mp4', 'server.log']);
  assert.match(await readFile(join(dir, 'maestro.txt'), 'utf8'), /fake maestro test --test-output-dir .*\/flows\/sign-in\.yaml/);
  assert.match(await readFile(join(dir, 'logcat.txt'), 'utf8'), /Echelon: fake logcat/);
  // Only what the server logged during this attempt.
  assert.equal(await readFile(join(dir, 'server.log'), 'utf8'), '2026-12-08T10:00:00.000Z GET /auth/start 302 pilot=1\n');
});

test('deviceAttempt fails a flow whose server-log line is missing even when Maestro passed', unix, async t => {
  const out = await device(t, {FAKE_MAESTRO_EXIT: '0', FAKE_SERVER_LINE: 'POST /api/mobile/redeem 400'});
  const a = await deviceAttempt({name: 'sign-in', tags: [], demo: false, expect: ['POST /api/mobile/redeem 200 pilot=1'], file: '/flows/sign-in.yaml'}, 2, {out});
  assert.deepEqual([a.ok, a.reason, a.dir], [false, 'Server log has no "POST /api/mobile/redeem 200 pilot=1"', join('flows', 'sign-in', 'attempt-2')]);
});

test('deviceAttempt keeps a passing demo\'s video in demos/ and drops the recording of a passing non-demo flow', unix, async t => {
  const out = await device(t, {FAKE_MAESTRO_EXIT: '0', FAKE_SERVER_LINE: ''});
  const demo = await deviceAttempt({name: 'haul-route', tags: ['demo'], demo: true, expect: [], file: '/flows/haul-route.yaml'}, 1, {out});
  assert.deepEqual([demo.ok, demo.video, demo.videoBytes], [true, join('demos', 'haul-route.mp4'), 'fake mp4\n'.length]);
  assert.equal(await readFile(join(out, 'demos', 'haul-route.mp4'), 'utf8'), 'fake mp4\n');
  const plain = await deviceAttempt({name: 'navigation', tags: [], demo: false, expect: [], file: '/flows/navigation.yaml'}, 1, {out});
  assert.equal(plain.ok, true);
  assert.deepEqual((await readdir(join(out, plain.dir))).sort(), ['logcat.txt', 'maestro', 'maestro.txt', 'server.log']);
});

test('deviceAttempt fails a demo whose recorder stopped on its own before the flow ended, with the real duration', unix, async t => {
  const out = await device(t, {FAKE_MAESTRO_EXIT: '0', FAKE_SERVER_LINE: '', FAKE_RECORDER_STOPS: '1', FAKE_MAESTRO_SECONDS: '0.5'});
  const a = await deviceAttempt({name: 'long-demo', tags: ['demo'], demo: true, expect: [], file: '/flows/long-demo.yaml'}, 1, {out});
  assert.equal(a.ok, false);
  assert.match(a.reason, /^Demo recording stopped before the flow ended \(the flow ran \d+ s\)$/);
  assert.ok(a.seconds >= 0.5 && a.seconds < 30, `seconds: ${a.seconds}`);
});

test('deviceAttempt closes system dialogs (a busy launcher\'s "isn\'t responding") before the flow starts', unix, async t => {
  const out = await device(t, {FAKE_MAESTRO_EXIT: '0', FAKE_SERVER_LINE: ''});
  await deviceAttempt({name: 'navigation', tags: [], demo: false, expect: [], file: '/flows/navigation.yaml'}, 1, {out});
  const calls = (await readFile(join(out, 'server.log.calls'), 'utf8')).split('\n');
  const close = calls.indexOf('adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS'), maestro = calls.findIndex(c => c.startsWith('maestro test'));
  assert.ok(close >= 0 && close < maestro, calls.join('\n'));
});

test('maestroTail gives the last lines of a failed attempt without colour codes, and nothing for a missing file', async () => {
  const dir = await mkdtemp(join(tmpdir(), 'tail-'));
  const file = join(dir, 'maestro.txt');
  await writeFile(file, ['one', '\x1b[31mtwo\x1b[0m', '', 'three   ', ...Array.from({length: 30}, (_, i) => `line ${i}`)].join('\n'));
  const tail = await (await import('../android/e2e/run.mjs')).maestroTail(file);
  assert.equal(tail.length, 25);
  assert.equal(tail.at(-1), 'line 29');
  assert.deepEqual((await (await import('../android/e2e/run.mjs')).maestroTail(file, 40)).slice(0, 3), ['one', 'two', 'three']);
  assert.deepEqual(await (await import('../android/e2e/run.mjs')).maestroTail(join(dir, 'none.txt')), []);
  await rm(dir, {recursive: true, force: true});
});

test('shardFlows puts every flow in exactly one shard, every n-th by name', () => {
  const flows = ['a', 'b', 'c', 'd', 'e', 'f', 'g'].map(name => ({name}));
  const parts = [1, 2, 3].map(k => shardFlows(flows, {k, n: 3}).map(f => f.name));
  assert.deepEqual(parts, [['a', 'd', 'g'], ['b', 'e'], ['c', 'f']]);
  assert.deepEqual(parts.flat().sort(), flows.map(f => f.name));
  assert.deepEqual(shardFlows(flows, {k: 1, n: 1}).map(f => f.name), flows.map(f => f.name));
  // More shards than flows: the extra shards run nothing.
  assert.deepEqual(shardFlows(flows.slice(0, 2), {k: 3, n: 3}), []);
});

test('parseShard reads k/n and refuses anything else', () => {
  assert.deepEqual(parseShard('2/3'), {k: 2, n: 3});
  for (const bad of ['0/3', '4/3', '3', '1/0', '', undefined, 'a/b']) assert.throws(() => parseShard(bad), /--shard wants k\/n/);
});

test('mergeReports joins the shards: flows by name, a check fails if any shard failed it, a lost or cut-short shard fails', () => {
  const pass = name => ({name, tags: [], demo: false, status: 'passed', attempts: [{ok: true, seconds: 1}]});
  const flaky = {name: 'b', tags: [], demo: false, status: 'flaky', attempts: [{ok: false, seconds: 1, reason: 'x'}, {ok: true, seconds: 1}]};
  const ok = name => ({name, ok: true, detail: null}), bad = (name, detail) => ({name, ok: false, detail});
  const one = {flows: [pass('c'), pass('a')], checks: [ok('unknown-paths'), bad('forbidden-hosts', 'x.txt: eveonline.com')]};
  const two = {flows: [flaky], checks: [bad('unknown-paths', 'GET /nope'), bad('forbidden-hosts', 'y.txt: evetech.net')]};
  const m = mergeReports([one, two]);
  assert.deepEqual(m.flows.map(f => f.name), ['a', 'b', 'c']);
  assert.deepEqual(m.checks, [bad('unknown-paths', 'shard 2: GET /nope'), bad('forbidden-hosts', 'shard 1: x.txt: eveonline.com; shard 2: y.txt: evetech.net')]);
  assert.deepEqual(m.artifacts, [{name: 'e2e-failure-b', path: 'flows/b', days: 7}]);
  assert.equal(failed(m.flows, m.checks), true);
  const clean = mergeReports([{flows: [pass('a')], checks: [ok('unknown-paths')]}, {flows: [pass('b')], checks: [ok('unknown-paths')]}]);
  assert.equal(failed(clean.flows, clean.checks), false);
  // Shard 2 left no report; shard 3 wrote one before its first flow and was stopped (no checks yet).
  const lost = mergeReports([one, null, {flows: [], checks: []}]);
  assert.deepEqual(lost.checks.at(-1), bad('shards', 'No full report from shard 2 of 3, shard 3 of 3: it stopped before its flows ended'));
  // A cut-short shard among passing ones still fails the merged run, and names the flows nobody reported.
  const short = mergeReports([{flows: [pass('a')], checks: [ok('unknown-paths')]}, {flows: [pass('b')], checks: []}], ['a', 'b', 'c', 'd']);
  assert.deepEqual(short.checks.at(-1), bad('shards', 'No full report from shard 2 of 2: it stopped before its flows ended; No result for c, d'));
  assert.equal(failed(short.flows, short.checks), true);
  assert.equal(mergeReports([{flows: [pass('a')], checks: [ok('unknown-paths')]}], ['a']).checks.some(c => c.name === 'shards'), false);
});

test('mergeOutputs puts the shards side by side: flows and demos together, the rest under shards/<k>', async () => {
  const root = await mkdtemp(join(tmpdir(), 'e2e-merge-')), out = join(root, 'out');
  try {
    const shard = async (k, flow, demo) => {
      const dir = join(root, `e2e-output-${k}`);
      await mkdir(join(dir, 'flows', flow, 'attempt-1'), {recursive: true});
      await writeFile(join(dir, 'flows', flow, 'attempt-1', 'maestro.txt'), `${flow} ok`);
      await writeFile(join(dir, 'server.log'), `server ${k}`);
      const attempt = {ok: true, seconds: 3, ...(demo ? {video: `demos/${flow}.mp4`, videoBytes: 4} : {})};
      if (demo) { await mkdir(join(dir, 'demos'), {recursive: true}); await writeFile(join(dir, 'demos', `${flow}.mp4`), 'mp4!'); }
      const flows = [{name: flow, tags: demo ? ['demo'] : [], demo, status: 'passed', attempts: [attempt]}];
      await writeFile(join(dir, 'report.json'), JSON.stringify({flows, checks: [{name: 'unknown-paths', ok: true, detail: null}], artifacts: artifacts(flows)}));
      await writeFile(join(dir, 'artifacts.json'), JSON.stringify(artifacts(flows)));
      return dir;
    };
    const cut = join(root, 'e2e-output-4');
    await mkdir(cut, {recursive: true}); await writeFile(join(cut, 'report.json'), '{"flows": [{"na');
    const dirs = [await shard(1, 'haul', true), await shard(2, 'nav', false), join(root, 'e2e-output-3'), cut];
    const report = await mergeOutputs(out, dirs, ['haul', 'nav']);
    assert.deepEqual(report.flows.map(f => f.name), ['haul', 'nav']);
    assert.deepEqual(JSON.parse(await readFile(join(out, 'artifacts.json'), 'utf8')), [{name: 'demo-haul', path: 'demos/haul.mp4', days: 14}]);
    assert.deepEqual(JSON.parse(await readFile(join(out, 'report.json'), 'utf8')), report);
    assert.equal(await readFile(join(out, 'demos', 'haul.mp4'), 'utf8'), 'mp4!');
    assert.equal(await readFile(join(out, 'flows', 'nav', 'attempt-1', 'maestro.txt'), 'utf8'), 'nav ok');
    assert.equal(await readFile(join(out, 'shards', '2', 'server.log'), 'utf8'), 'server 2');
    assert.deepEqual((await readdir(out)).sort(), ['artifacts.json', 'demos', 'flows', 'report.json', 'shards']);
    // The third shard never uploaded and the fourth's report was cut off mid-write: the merged report says so.
    assert.deepEqual(report.checks.find(c => c.name === 'shards'), {name: 'shards', ok: false, detail: 'No full report from shard 3 of 4, shard 4 of 4: it stopped before its flows ended'});
  } finally { await rm(root, {recursive: true, force: true}); }
});
