// The Android E2E runner (android/e2e/run.mjs, brief docs/briefs/android-e2e-ci.md): flows one by one, one retry that is
// reported as flaky (FR-008), demo recordings capped at 170 s (FR-007), server-log checks a flow declares (FR-005).
// The device side (adb, Maestro) runs only in CI; these tests drive the logic with a fake attempt, and deviceAttempt with
// stand-ins for adb and Maestro.
import test from 'node:test';
import assert from 'node:assert/strict';
import {mkdtemp, readFile, readdir, rm, writeFile} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import {delimiter, join} from 'node:path';
import {fileURLToPath} from 'node:url';
import {annotations, deviceAttempt, flowInfo, judge, runFlows, serverLogMissing, summary} from '../android/e2e/run.mjs';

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

test('deviceAttempt fails a demo whose recorder stopped on its own before the flow ended (the time limit)', unix, async t => {
  const out = await device(t, {FAKE_MAESTRO_EXIT: '0', FAKE_SERVER_LINE: '', FAKE_RECORDER_STOPS: '1', FAKE_MAESTRO_SECONDS: '0.5'});
  const a = await deviceAttempt({name: 'long-demo', tags: ['demo'], demo: true, expect: [], file: '/flows/long-demo.yaml'}, 1, {out});
  assert.deepEqual([a.ok, a.reason], [false, 'Demo recording cut at 170 s (the flow ran 170 s)']);
});

test('deviceAttempt closes system dialogs (a busy launcher\'s "isn\'t responding") before the flow starts', unix, async t => {
  const out = await device(t, {FAKE_MAESTRO_EXIT: '0', FAKE_SERVER_LINE: ''});
  await deviceAttempt({name: 'navigation', tags: [], demo: false, expect: [], file: '/flows/navigation.yaml'}, 1, {out});
  const calls = (await readFile(join(out, 'server.log.calls'), 'utf8')).split('\n');
  const close = calls.indexOf('adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS'), maestro = calls.findIndex(c => c.startsWith('maestro test'));
  assert.ok(close >= 0 && close < maestro, calls.join('\n'));
});
