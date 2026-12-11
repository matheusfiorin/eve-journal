// The outputs of CI's parallel e2e shards (run.mjs --shard k/n, one emulator each) as the one e2e output the
// e2e-artifacts and e2e-report jobs read: flows/<flow>/ and demos/<flow>.mp4 side by side (each flow ran in one shard
// only), each shard's own files (server logs, unknown-paths.log) under shards/<k>/, and report.json and artifacts.json
// merged (run.mjs mergeReports). Writes the merged summary to $GITHUB_STEP_SUMMARY and fails when a shard was lost or
// a flow in android/e2e/flows has no result.
//
// node android/e2e/merge.mjs <out-dir> <shard-1-dir> <shard-2-dir>... (in shard order; a missing dir is a lost shard)
import {appendFile, cp, mkdir, readFile, readdir, writeFile} from 'node:fs/promises';
import {join} from 'node:path';
import {fileURLToPath} from 'node:url';
import {annotations, discoverFlows, mergeReports, summary} from './run.mjs';

const SHARED = new Set(['flows', 'demos']), OWN = new Set(['report.json', 'artifacts.json']);

// expected: the flow names every shard together should report (all of android/e2e/flows in CI).
export async function mergeOutputs(out, shardDirs, expected = []) {
  await mkdir(out, {recursive: true});
  const reports = [];
  for (const [i, dir] of shardDirs.entries()) {
    const entries = await readdir(dir, {withFileTypes: true}).catch(() => null);
    // A missing or cut-off report.json (the step stopped while writing it) counts as a lost shard.
    reports.push(entries && await readFile(join(dir, 'report.json'), 'utf8').then(JSON.parse).catch(() => null));
    for (const e of entries || []) {
      if (OWN.has(e.name)) continue;
      if (!SHARED.has(e.name)) { await cp(join(dir, e.name), join(out, 'shards', String(i + 1), e.name), {recursive: true}); continue; }
      // A flow runs in one shard only, so two shards never write the same flows/<flow> or demos/<flow>.mp4.
      for (const item of await readdir(join(dir, e.name)))
        await cp(join(dir, e.name, item), join(out, e.name, item), {recursive: true, force: false, errorOnExist: true});
    }
  }
  const report = mergeReports(reports, expected);
  await writeFile(join(out, 'report.json'), JSON.stringify(report, null, 2));
  await writeFile(join(out, 'artifacts.json'), JSON.stringify(report.artifacts));
  return report;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const [out, ...shards] = process.argv.slice(2);
  if (!out || !shards.length) { console.error('node android/e2e/merge.mjs <out-dir> <shard-dir>...'); process.exit(2); }
  const report = await mergeOutputs(out, shards, (await discoverFlows()).map(f => f.name));
  const md = summary(report.flows, report.checks);
  console.log(md);
  for (const line of annotations(report.flows, report.checks).filter(l => l.includes('check failed (shards)'))) console.log(line);
  if (process.env.GITHUB_STEP_SUMMARY) await appendFile(process.env.GITHUB_STEP_SUMMARY, md);
  // A lost shard or a flow no shard reported fails this job too (its output is still uploaded).
  if (report.checks.some(c => c.name === 'shards' && !c.ok)) process.exit(1);
}
