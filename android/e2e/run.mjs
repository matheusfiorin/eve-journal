// The Android E2E runner (docs/briefs/android-e2e-ci.md): runs every flow in flows/ (not common/) one at a time on the
// connected emulator, retries a failed flow once and reports a pass on the retry as flaky (FR-008), records each attempt
// and keeps the recording of `demo` flows (FR-007), keeps the evidence of a failed attempt (FR-006) and writes
// $GITHUB_STEP_SUMMARY. A flow may declare server-log lines it needs, in order: `# server-log: POST /api/mobile/redeem 200`.
//
// node android/e2e/run.mjs [--only <flow>]... with the emulator on adb, the fake backend running (server.mjs, same
// E2E_OUT) and the e2e APK installed. Output in android/e2e/out/ (E2E_OUT): report.json, demos/<flow>.mp4 and
// flows/<flow>/attempt-<n>/ (maestro.txt, maestro/, logcat.txt, server.log, screen.mp4 and last.png when it failed).
import {spawn} from 'node:child_process';
import {createWriteStream} from 'node:fs';
import {appendFile, copyFile, mkdir, readdir, readFile, rm, stat, writeFile} from 'node:fs/promises';
import {join, relative} from 'node:path';
import {fileURLToPath} from 'node:url';

export const FLOWS = fileURLToPath(new URL('./flows/', import.meta.url));
export const OUT = fileURLToPath(new URL('./out/', import.meta.url));
const MAESTRO_TIMEOUT_MS = 6 * 60_000;

// The flows to run: every flows/*.yaml (the shared steps in flows/common/ are not flows), by name.
export async function discoverFlows(dir = FLOWS) {
  const files = (await readdir(dir, {withFileTypes: true})).filter(e => e.isFile() && e.name.endsWith('.yaml')).map(e => e.name).sort();
  return Promise.all(files.map(async f => ({...flowInfo(f.slice(0, -'.yaml'.length), await readFile(join(dir, f), 'utf8')), file: join(dir, f)})));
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

// One attempt's verdict from what happened on the device.
export function judge(flow, {exit, seconds, missing}) {
  if (exit !== 0) return {ok: false, reason: `Maestro failed (exit ${exit})`};
  if (missing) return {ok: false, reason: `Server log has no "${missing}"`};
  if (flow.demo && seconds >= DEMO_LIMIT_S) return {ok: false, reason: `Demo recording cut at ${DEMO_LIMIT_S} s (the flow ran ${Math.round(seconds)} s)`};
  return {ok: true, reason: null};
}

// Every flow in order, each retried once when it fails (FR-008): passed, flaky (passed on the retry) or failed.
export async function runFlows(flows, attempt) {
  const results = [];
  for (const f of flows) {
    const attempts = [];
    for (let n = 1; n <= 2; n++) {
      const a = await attempt(f, n).catch(e => ({ok: false, seconds: 0, reason: `Runner error: ${e.message}`}));
      attempts.push(a);
      if (a.ok) break;
    }
    const status = attempts.at(-1).ok ? (attempts.length === 1 ? 'passed' : 'flaky') : 'failed';
    results.push({name: f.name, tags: f.tags, demo: f.demo, status, attempts});
  }
  return results;
}

export const DEMO_WARN_BYTES = 30 * 1024 * 1024;
const mb = bytes => `${(bytes / 1024 / 1024).toFixed(1)} MB`;
const why = r => r.attempts.map((a, i) => a.ok ? null : `attempt ${i + 1}: ${a.reason}`).filter(Boolean).join('; ');
const video = r => r.attempts.find(a => a.ok && a.video);

// The job summary: one row per flow (FR-008: a flaky flow is never shown as passed).
export function summary(results) {
  const count = s => results.filter(r => r.status === s).length;
  const rows = results.map(r => {
    const v = r.demo && video(r), notes = [why(r), v ? `video: demo-${r.name}, ${mb(v.videoBytes || 0)}` : ''].filter(Boolean).join('; ');
    const shown = r.status === 'passed' ? 'passed' : `**${r.status}**`;
    return `| ${r.name}${r.demo ? ' (demo)' : ''} | ${shown} | ${r.attempts.length} | ${Math.round(r.attempts.reduce((s, a) => s + (a.seconds || 0), 0))} s | ${notes} |`;
  });
  return [`## Android E2E`, '', `${count('failed')} failed, ${count('flaky')} flaky, ${count('passed')} passed.`, '',
    '| Flow | Result | Attempts | Time | Notes |', '| --- | --- | --- | --- | --- |', ...rows, ''].join('\n');
}

// GitHub annotations: flaky flows and demos over 30 MB as warnings (FR-007, FR-008), failed flows as errors.
export function annotations(results) {
  const out = [];
  for (const r of results) {
    if (r.status === 'flaky') out.push(`::warning title=Flaky E2E flow::${r.name} passed only on the retry (${why(r)})`);
    const v = r.demo && video(r);
    if (v && v.videoBytes > DEMO_WARN_BYTES) out.push(`::warning title=Large demo video::demo-${r.name} is ${mb(v.videoBytes)} (over 30 MB)`);
    if (r.status === 'failed') out.push(`::error title=E2E flow failed::${r.name} failed twice (${r.attempts.at(-1).reason})`);
  }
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

// One attempt of one flow, recorded, with its own logcat (a lost adb connection ends a running logcat, T001).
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
  // A recorder that already stopped on its own hit the time limit: the recording is cut.
  const cut = over(recorder), seconds = cut ? DEMO_LIMIT_S : (Date.now() - t0) / 1000;
  await adb('shell', 'pkill', '-INT', 'screenrecord');
  await exited(recorder, 15_000);
  await adb('pull', remote, join(dir, 'screen.mp4')); await adb('shell', 'rm', '-f', remote);
  logcat.kill(); await exited(logcat, 5_000); await new Promise(ok => logFile.end(ok));
  const log = (await readFile(serverLog).catch(() => Buffer.alloc(0))).subarray(before).toString('utf8');
  await writeFile(join(dir, 'server.log'), log);
  const verdict = judge(f, {exit: m.code, seconds, missing: serverLogMissing(f.expect, log)});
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
  const flows = (await discoverFlows()).filter(f => !only.length || only.includes(f.name));
  if (!flows.length) { console.error(`No flows to run${only.length ? ` named ${only.join(', ')}` : ''}.`); process.exit(1); }
  process.env.MAESTRO_CLI_NO_ANALYTICS = '1'; process.env.MAESTRO_CLI_ANALYTICS_NOTIFICATION_DISABLED = 'true'; process.env.MAESTRO_DISABLE_UPDATE_CHECK = 'true';
  await mkdir(out, {recursive: true});
  console.log(`Fake backend reachable from the emulator after ${await waitForBackend()} s.`);
  const results = await runFlows(flows, async (f, n) => {
    console.log(`▶ ${f.name}${f.demo ? ' (demo)' : ''}, attempt ${n}`);
    const a = await deviceAttempt(f, n, {out});
    console.log(`  ${a.ok ? 'passed' : `failed: ${a.reason}`} in ${a.seconds} s`);
    return a;
  });
  await writeFile(join(out, 'report.json'), JSON.stringify({flows: results}, null, 2));
  const md = summary(results);
  console.log(md);
  for (const line of annotations(results)) console.log(line);
  if (process.env.GITHUB_STEP_SUMMARY) await appendFile(process.env.GITHUB_STEP_SUMMARY, md);
  process.exit(results.some(r => r.status === 'failed') ? 1 : 0);
}
