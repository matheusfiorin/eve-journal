// The Android E2E runner (docs/briefs/android-e2e-ci.md): runs every flow in flows/ (not common/) one at a time on the
// connected emulator, resets the fake backend before each attempt, retries a failed flow once and reports a pass on the
// retry as flaky (FR-008), records each attempt and keeps the recording of `demo` flows (FR-007), keeps the evidence of a
// failed attempt (FR-006), then fails the run on an unknown path, an E2E-BLOCKED line or a forbidden host in its outputs
// (FR-003, FR-012, FR-004) and writes $GITHUB_STEP_SUMMARY. A flow may declare server-log lines it needs, in order:
// `# server-log: POST /api/mobile/redeem 200`.
//
// node android/e2e/run.mjs [--only <flow>]... [--shard <k>/<n>] with the emulator on adb, the fake backend running (server.mjs, same
// E2E_OUT) and the e2e APK installed. Output in android/e2e/out/ (E2E_OUT): report.json, artifacts.json, demos/<flow>.mp4
// and flows/<flow>/attempt-<n>/ (maestro.txt, maestro/, logcat.txt, server.log; screen.mp4 and last.png when it failed).
import {spawn} from 'node:child_process';
import {createWriteStream} from 'node:fs';
import {appendFile, copyFile, mkdir, readdir, readFile, rm, stat, writeFile} from 'node:fs/promises';
import {join, relative, sep} from 'node:path';
import {fileURLToPath} from 'node:url';

export const FLOWS = fileURLToPath(new URL('./flows/', import.meta.url));
export const OUT = fileURLToPath(new URL('./out/', import.meta.url));
const MAESTRO_TIMEOUT_MS = 6 * 60_000;

// The flows to run: every flows/*.yaml (the shared steps in flows/common/ are not flows), by name.
export async function discoverFlows(dir = FLOWS) {
  const files = (await readdir(dir, {withFileTypes: true})).filter(e => e.isFile() && e.name.endsWith('.yaml')).map(e => e.name).sort();
  return Promise.all(files.map(async f => ({...flowInfo(f.slice(0, -'.yaml'.length), await readFile(join(dir, f), 'utf8')), file: join(dir, f)})));
}

// One of n parts of the flows for CI's parallel emulators (--shard k/n, k from 1): every n-th flow by name, from the
// k-th, so each flow runs in exactly one shard. merge.mjs puts the shards' outputs back into one.
export function parseShard(text) {
  const m = String(text ?? '').match(/^(\d+)\/(\d+)$/), k = Number(m?.[1]), n = Number(m?.[2]);
  if (!m || n < 1 || k < 1 || k > n) throw new Error(`--shard wants k/n with 1 <= k <= n, not "${text}"`);
  return {k, n};
}
export const shardFlows = (flows, {k, n}) => flows.filter((_, i) => i % n === k - 1);

// The shards' report.json files as one (merge.mjs): flows by name, each check failing when it failed in any shard (its
// details joined, each named by its shard), and the artifacts of all. A "shards" check fails for a shard that left no
// report (null) or one without checks (it stopped before its flows ended), and for any expected flow no shard reported.
export function mergeReports(reports, expected = []) {
  const flows = reports.flatMap(r => r?.flows || []).sort((a, b) => a.name.localeCompare(b.name));
  const checks = [];
  for (const [i, r] of reports.entries()) for (const c of r?.checks || []) {
    const detail = c.ok || !c.detail ? null : `shard ${i + 1}: ${c.detail}`, seen = checks.find(x => x.name === c.name);
    if (!seen) checks.push({...c, detail: c.ok ? c.detail : detail});
    else if (!c.ok) Object.assign(seen, {ok: false, detail: [seen.detail, detail].filter(Boolean).join('; ')});
  }
  const lost = reports.map((r, i) => r?.checks?.length ? null : `shard ${i + 1} of ${reports.length}`).filter(Boolean);
  const missing = expected.filter(name => !flows.some(f => f.name === name));
  const problems = [lost.length && `No full report from ${lost.join(', ')}: it stopped before its flows ended`,
    missing.length && `No result for ${missing.join(', ')}`].filter(Boolean);
  if (problems.length) checks.push({name: 'shards', ok: false, detail: problems.join('; ')});
  return {flows, checks, artifacts: artifacts(flows)};
}

// The flow's config header (before `---`): its tags, inline (`tags: [demo]`) or as a list; and its server-log lines.
export function flowInfo(name, text) {
  const lines = text.split('\n'), end = lines.findIndex(l => l.trim() === '---');
  const head = end < 0 ? [] : lines.slice(0, end), tags = [];
  const unquote = s => s.trim().replace(/^(['"])(.*)\1$/, '$2');
  head.forEach((l, i) => {
    const m = l.match(/^tags:\s*(.*)$/); if (!m) return;
    if (m[1].trim().startsWith('[')) tags.push(...m[1].trim().slice(1, -1).split(',').map(unquote).filter(Boolean));
    else for (let j = i + 1; j < head.length && /^\s+-\s/.test(head[j]); j++) tags.push(unquote(head[j].replace(/^\s+-\s/, '')));
  });
  const expect = lines.map(l => l.match(/^\s*#\s*server-log:\s*(.*?)\s*$/)?.[1]).filter(Boolean);
  return {name, tags, demo: tags.includes('demo'), expect};
}

// The first expected line the server log lacks, each searched after the one before it (null: all there). A line is
// compared whole, without its timestamp: `<iso> METHOD path status [pilot=<id>]` (server.mjs).
export function serverLogMissing(expect, log) {
  const lines = log.split('\n').map(l => l.replace(/^\S+\s/, '').trim());
  let at = 0;
  for (const want of expect) {
    const i = lines.indexOf(want, at);
    if (i < 0) return want;
    at = i + 1;
  }
  return null;
}

// adb screenrecord stops at 180 s; a demo records at most this long, and one that reaches it was cut (FR-007).
export const DEMO_LIMIT_S = 170;

// One attempt's verdict from what happened on the device. recorderStopped: screenrecord ended before Maestro did, either
// at the time limit (cut) or with the device (adb lost it); a demo's video is incomplete either way.
export function judge(flow, {exit, seconds, missing, recorderStopped = false}) {
  if (exit !== 0) return {ok: false, reason: `Maestro failed (exit ${exit})`};
  if (missing) return {ok: false, reason: `Server log has no "${missing}"`};
  if (flow.demo && seconds >= DEMO_LIMIT_S) return {ok: false, reason: `Demo recording cut at ${DEMO_LIMIT_S} s (the flow ran ${Math.round(seconds)} s)`};
  if (flow.demo && recorderStopped) return {ok: false, reason: `Demo recording stopped before the flow ended (the flow ran ${Math.round(seconds)} s)`};
  return {ok: true, reason: null};
}

// Every flow in order, each retried once when it fails (FR-008): passed, flaky (passed on the retry) or failed.
// onFlow gets the results so far after each flow, so a run the job's time limit cuts short still leaves a report.
// reset runs before every attempt (the fake backend's POST /_e2e/reset); one that fails fails that attempt.
export async function runFlows(flows, attempt, onFlow, {reset = async () => {}} = {}) {
  const results = [];
  for (const f of flows) {
    const attempts = [];
    for (let n = 1; n <= 2; n++) {
      const a = await reset(f, n).then(() => attempt(f, n)).catch(e => ({ok: false, seconds: 0, reason: `Runner error: ${e.message}`}));
      attempts.push(a);
      if (a.ok) break;
    }
    const status = attempts.at(-1).ok ? (attempts.length === 1 ? 'passed' : 'flaky') : 'failed';
    results.push({name: f.name, tags: f.tags, demo: f.demo, status, attempts});
    await onFlow?.(results);
  }
  return results;
}

export const DEMO_WARN_BYTES = 30 * 1024 * 1024;
const mb = bytes => `${(bytes / 1024 / 1024).toFixed(1)} MB`;
const why = r => r.attempts.map((a, i) => a.ok ? null : `attempt ${i + 1}: ${a.reason}`).filter(Boolean).join('; ');
const video = r => r.attempts.find(a => a.ok && a.video);

// The artifacts the workflow uploads, one per name (upload-artifact takes a fixed name per step, so the e2e-artifacts
// job gets this list): demo-<flow> for a demo that passed (FR-007, 14 days), e2e-failure-<flow> with every attempt of a
// failed or flaky flow (FR-006, FR-008: a flaky flow's failed first attempt too; 7 days). Paths are relative to out/.
export function artifacts(results) {
  return results.flatMap(r => {
    const v = r.demo && video(r);
    return [...(v ? [{name: `demo-${r.name}`, path: v.video, days: 14}] : []),
      ...(r.status !== 'passed' ? [{name: `e2e-failure-${r.name}`, path: `flows/${r.name}`, days: 7}] : [])];
  });
}

// The hosts no e2e output may name (FR-004): the production Worker, read from the app's build file (the first, https
// API_BASE: debug and release), so this follows it if it moves; workers.dev; EVE SSO and ESI.
export const GRADLE = fileURLToPath(new URL('../app/build.gradle.kts', import.meta.url));
export function forbiddenHosts(gradle) {
  const m = gradle.match(/"API_BASE",\s*"\\"(https:\/\/[^\\"]+)\\""/);
  if (!m) throw new Error('No https API_BASE in build.gradle.kts: cannot tell which Worker host to scan for');
  return [new URL(m[1]).host, 'workers.dev', 'eveonline.com', 'evetech.net'];
}

// Run-wide checks after the flows; any one failing fails the job even when every flow passed, because the app may
// swallow the error. unknown-paths: the fake backend's 599 log (FR-003). e2e-blocked: the e2e host fence's line in any
// attempt's logcat (FR-012). forbidden-hosts: every text output (Maestro, logcat, server logs) scanned for the hosts
// above (FR-004); images and videos are not text. The runner's own report files are rewritten after this, so skipped.
const NOT_TEXT = /\.(mp4|png|jpe?g|gif|webp|zip)$/i, OWN = new Set(['report.json', 'artifacts.json']);
export async function postChecks(out, forbidden) {
  const unique = xs => [...new Set(xs)];
  const unknown = unique((await readFile(join(out, 'unknown-paths.log'), 'utf8').catch(() => '')).split('\n').map(l => l.trim()).filter(Boolean));
  const blocked = [], named = [];
  const files = (await readdir(out, {recursive: true, withFileTypes: true})).filter(e => e.isFile())
    .map(e => relative(out, join(e.parentPath ?? e.path, e.name)).split(sep).join('/')).filter(f => !NOT_TEXT.test(f) && !OWN.has(f)).sort();
  for (const f of files) {
    const text = await readFile(join(out, f), 'utf8');
    if (f.endsWith('/logcat.txt')) for (const m of text.matchAll(/E2E-BLOCKED (\S+)/g)) blocked.push(`${f.slice(0, -'/logcat.txt'.length)}: ${m[1]}`);
    const lower = text.toLowerCase(), hosts = forbidden.filter(h => lower.includes(h.toLowerCase()));
    if (hosts.length) named.push(`${f}: ${hosts.join(', ')}`);
  }
  const check = (name, found, say, glue = ', ') => ({name, ok: !found.length, detail: found.length ? `${say}: ${unique(found).join(glue)}` : null});
  return [check('unknown-paths', unknown, 'The app asked the fake backend for paths it does not know'),
    check('e2e-blocked', blocked, 'The app tried to leave the fake backend'),
    check('forbidden-hosts', named, 'Outputs name a host no e2e run may reach', '; ')];
}

// The job fails on a flow that failed twice or on a failed check; a flaky flow alone keeps it green (FR-008).
export const failed = (results, checks = []) => results.some(r => r.status === 'failed') || checks.some(c => !c.ok);

// The job summary: one row per flow (FR-008: a flaky flow is never shown as passed), then the run-wide checks.
export function summary(results, checks = []) {
  const count = s => results.filter(r => r.status === s).length;
  const rows = results.map(r => {
    const v = r.demo && video(r), notes = [why(r), v ? `video: demo-${r.name}, ${mb(v.videoBytes || 0)}` : ''].filter(Boolean).join('; ');
    const shown = r.status === 'passed' ? 'passed' : `**${r.status}**`;
    return `| ${r.name}${r.demo ? ' (demo)' : ''} | ${shown} | ${r.attempts.length} | ${Math.round(r.attempts.reduce((s, a) => s + (a.seconds || 0), 0))} s | ${notes} |`;
  });
  return [`## Android E2E`, '', `${count('failed')} failed, ${count('flaky')} flaky, ${count('passed')} passed.`, '',
    '| Flow | Result | Attempts | Time | Notes |', '| --- | --- | --- | --- | --- |', ...rows, '',
    ...(checks.length ? [`Checks: ${checks.map(c => c.ok ? `${c.name} passed` : `**${c.name} failed**`).join(', ')}.`,
      ...checks.filter(c => !c.ok).map(c => `- ${c.name}: ${c.detail}`), ''] : [])].join('\n');
}

// GitHub annotations: flaky flows and demos over 30 MB as warnings (FR-007, FR-008), failed flows and checks as errors.
export function annotations(results, checks = []) {
  const out = [];
  for (const r of results) {
    if (r.status === 'flaky') out.push(`::warning title=Flaky E2E flow::${r.name} passed only on the retry (${why(r)})`);
    const v = r.demo && video(r);
    if (v && v.videoBytes > DEMO_WARN_BYTES) out.push(`::warning title=Large demo video::demo-${r.name} is ${mb(v.videoBytes)} (over 30 MB)`);
    if (r.status === 'failed') out.push(`::error title=E2E flow failed::${r.name} failed twice (${r.attempts.at(-1).reason})`);
  }
  for (const c of checks) if (!c.ok) out.push(`::error title=E2E check failed (${c.name})::${c.detail}`);
  return out;
}

// ---- The device side (CI only: adb and Maestro on PATH) ----

// A command to its end: exit code, and its output into a file when one is given. Killed after timeoutMs.
function run(cmd, args, {file, timeoutMs = 60_000} = {}) {
  return new Promise(resolve => {
    const p = spawn(cmd, args, {stdio: ['ignore', 'pipe', 'pipe']});
    const chunks = [], sink = file ? createWriteStream(file) : null;
    const take = d => sink ? sink.write(d) : chunks.push(d);
    p.stdout.on('data', take); p.stderr.on('data', take);
    const timer = setTimeout(() => { take(`\n[run.mjs] ${cmd} killed after ${timeoutMs / 1000} s\n`); p.kill('SIGKILL'); }, timeoutMs);
    const done = code => { clearTimeout(timer); const finish = () => resolve({code: code ?? 1, out: Buffer.concat(chunks.map(c => Buffer.from(c))).toString('utf8')}); sink ? sink.end(finish) : finish(); };
    p.on('error', e => { take(`[run.mjs] ${cmd}: ${e.message}\n`); done(127); });
    p.on('close', done);
  });
}
const adb = (...args) => run('adb', args);
// A child is over once it has an exit code or was ended by a signal (then exitCode stays null).
const over = p => p.exitCode !== null || p.signalCode !== null;
const exited = (p, ms) => new Promise(ok => { if (over(p)) return ok(true); const t = setTimeout(() => ok(false), ms); p.on('close', () => { clearTimeout(t); ok(true); }); });

// The emulator reaches the runner at 10.0.2.2 a few seconds after boot at the earliest (T001): wait for the backend.
export async function waitForBackend(tries = 60) {
  for (let i = 0; i < tries; i++) {
    const {out} = await adb('shell', `printf 'GET /favicon.ico HTTP/1.0\\r\\n\\r\\n' | toybox nc -w 3 10.0.2.2 8787 | head -1`);
    if (out.startsWith('HTTP/')) return i;
    await new Promise(ok => setTimeout(ok, 1000));
  }
  throw new Error('The emulator cannot reach the fake backend at 10.0.2.2:8787');
}

// The fake backend as the runner reaches it, on the host's loopback (server.mjs listens on 127.0.0.1:8787).
export const BACKEND = 'http://127.0.0.1:8787';

// A clean fake backend for the next attempt: no session, sign-in code or journal row from an earlier one.
export async function resetBackend(base = BACKEND) {
  const r = await fetch(`${base}/_e2e/reset`, {method: 'POST'});
  await r.arrayBuffer();
  if (r.status !== 200) throw new Error(`The fake backend's reset answered ${r.status}`);
}

// One attempt of one flow, recorded, with its own logcat (a lost adb connection ends a running logcat, T001).
// The end of a failed attempt's Maestro output, for the job log: which command failed and why, without downloading the
// e2e-failure artifact. Colour codes are stripped; a missing file gives nothing.
export async function maestroTail(file, lines = 25) {
  const text = await readFile(file, 'utf8').catch(() => '');
  return text.replace(/\x1b\[[0-9;]*m/g, '').split('\n').map(l => l.trimEnd()).filter(Boolean).slice(-lines);
}

export async function deviceAttempt(f, n, {out = OUT} = {}) {
  const dir = join(out, 'flows', f.name, `attempt-${n}`), serverLog = join(out, 'server.log');
  await rm(dir, {recursive: true, force: true}); await mkdir(join(dir, 'maestro'), {recursive: true});
  const before = (await readFile(serverLog).catch(() => Buffer.alloc(0))).length;
  // A system dialog left over from the last flow or from boot (a busy launcher's "isn't responding") covers the app.
  await adb('shell', 'am', 'broadcast', '-a', 'android.intent.action.CLOSE_SYSTEM_DIALOGS');
  await adb('logcat', '-c');
  const logcat = spawn('adb', ['logcat', '-v', 'threadtime'], {stdio: ['ignore', 'pipe', 'pipe']}), logFile = createWriteStream(join(dir, 'logcat.txt'));
  logcat.stdout.pipe(logFile, {end: false}); logcat.stderr.pipe(logFile, {end: false});
  const remote = `/sdcard/e2e-${f.name}.mp4`, t0 = Date.now();
  const recorder = spawn('adb', ['shell', 'screenrecord', '--time-limit', String(DEMO_LIMIT_S), '--bit-rate', '4000000', remote], {stdio: 'ignore'});
  const m = await run('maestro', ['test', '--test-output-dir', join(dir, 'maestro'), '--debug-output', join(dir, 'maestro'), f.file], {file: join(dir, 'maestro.txt'), timeoutMs: MAESTRO_TIMEOUT_MS});
  // A recorder that already stopped on its own hit the time limit or lost the device: the recording is incomplete.
  const recorderStopped = over(recorder), seconds = (Date.now() - t0) / 1000;
  await adb('shell', 'pkill', '-INT', 'screenrecord');
  await exited(recorder, 15_000);
  await adb('pull', remote, join(dir, 'screen.mp4')); await adb('shell', 'rm', '-f', remote);
  logcat.kill(); await exited(logcat, 5_000); await new Promise(ok => logFile.end(ok));
  const log = (await readFile(serverLog).catch(() => Buffer.alloc(0))).subarray(before).toString('utf8');
  await writeFile(join(dir, 'server.log'), log);
  const verdict = judge(f, {exit: m.code, seconds, missing: serverLogMissing(f.expect, log), recorderStopped});
  const a = {...verdict, seconds: Math.round(seconds * 10) / 10, dir: relative(out, dir)};
  if (!verdict.ok) {
    // The screen as the flow left it (Maestro's own failure screenshot is in maestro/ too).
    const shot = createWriteStream(join(dir, 'last.png')), cap = spawn('adb', ['exec-out', 'screencap', '-p'], {stdio: ['ignore', 'pipe', 'ignore']});
    cap.stdout.pipe(shot);
    await new Promise(ok => { cap.on('error', ok); shot.on('close', ok); });
  } else if (f.demo) {
    await mkdir(join(out, 'demos'), {recursive: true});
    const video = join(out, 'demos', `${f.name}.mp4`);
    await copyFile(join(dir, 'screen.mp4'), video);
    Object.assign(a, {video: relative(out, video), videoBytes: (await stat(video)).size});
  } else await rm(join(dir, 'screen.mp4'), {force: true});
  return a;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const out = process.env.E2E_OUT || OUT, args = process.argv.slice(2);
  const only = args.flatMap((a, i) => a === '--only' ? [args[i + 1]] : []);
  const shardAt = args.indexOf('--shard'), shard = shardAt < 0 ? null : parseShard(args[shardAt + 1]);
  const named = (await discoverFlows()).filter(f => !only.length || only.includes(f.name));
  if (!named.length) { console.error(`No flows to run${only.length ? ` named ${only.join(', ')}` : ''}.`); process.exit(1); }
  const flows = shard ? shardFlows(named, shard) : named;
  if (shard) console.log(`Shard ${shard.k}/${shard.n}: ${flows.map(f => f.name).join(', ') || 'no flow (more shards than flows)'}.`);
  process.env.MAESTRO_CLI_NO_ANALYTICS = '1'; process.env.MAESTRO_CLI_ANALYTICS_NOTIFICATION_DISABLED = 'true'; process.env.MAESTRO_DISABLE_UPDATE_CHECK = 'true';
  await mkdir(out, {recursive: true});
  const forbidden = forbiddenHosts(await readFile(GRADLE, 'utf8'));
  // report.json for the PR report (T006) and artifacts.json for the e2e-artifacts job, rewritten after each flow.
  const report = async (results, checks = []) => {
    const list = artifacts(results);
    await writeFile(join(out, 'report.json'), JSON.stringify({flows: results, checks, artifacts: list}, null, 2));
    await writeFile(join(out, 'artifacts.json'), JSON.stringify(list));
  };
  await report([]);
  console.log(`Fake backend reachable from the emulator after ${await waitForBackend()} s.`);
  const results = await runFlows(flows, async (f, n) => {
    console.log(`▶ ${f.name}${f.demo ? ' (demo)' : ''}, attempt ${n}`);
    const a = await deviceAttempt(f, n, {out});
    console.log(`  ${a.ok ? 'passed' : `failed: ${a.reason}`} in ${a.seconds} s`);
    if (!a.ok) for (const line of await maestroTail(join(out, a.dir, 'maestro.txt'))) console.log(`    ${line}`);
    return a;
  }, report, {reset: () => resetBackend()});
  const checks = await postChecks(out, forbidden);
  await report(results, checks);
  const md = summary(results, checks);
  console.log(md);
  for (const line of annotations(results, checks)) console.log(line);
  if (process.env.GITHUB_STEP_SUMMARY) await appendFile(process.env.GITHUB_STEP_SUMMARY, md);
  process.exit(failed(results, checks) ? 1 : 0);
}
