// The Android E2E report for a pull request (FR-009, docs/briefs/android-e2e-ci.md).
import {execFile} from 'node:child_process';
import {appendFile, readFile} from 'node:fs/promises';
import {join} from 'node:path';
import {fileURLToPath} from 'node:url';
import {OUT, summary} from './run.mjs';

export const MARKER = '<!-- echelon-android-e2e -->';
export const SNAPSHOTS = 'android/app/src/test/snapshots/images/';
const SNAPSHOT_LIMIT = 50;
const CHANGE = {A: 'added', M: 'changed', D: 'deleted', R: 'renamed', C: 'copied', T: 'changed'};

// `git diff --name-status <base>...<head>` → the Paparazzi goldens it touches (a rename counts under its new path).
export function changedSnapshots(nameStatus) {
  return nameStatus.split('\n').map(l => l.split('\t')).filter(p => p.length > 1)
    .map(([s, ...paths]) => ({path: paths.at(-1), change: CHANGE[s[0]] || 'changed'}))
    .filter(s => s.path.startsWith(SNAPSHOTS)).sort((a, b) => a.path.localeCompare(b.path));
}

// Where the report goes and which range the snapshot diff covers (FR-009). Only a pull request from this repository gets
// a comment; a fork's PR (read-only token), a push and a manual run get the job summary only.
export function reportContext({eventName, event, repo, sha}) {
  const pr = event.pull_request;
  if (pr) {
    const own = pr.head.repo?.full_name === repo;
    return {comment: own ? pr.number : null, base: pr.base.sha, head: pr.head.sha,
      why: `pull request #${pr.number}${own ? '' : ' from a fork: job summary only'}`};
  }
  const base = eventName === 'push' ? (/^0+$/.test(event.before || '0') ? null : event.before)
    : event.repository?.default_branch ? `origin/${event.repository.default_branch}` : null;
  return {comment: null, base, head: event.after || sha, why: `${eventName}: job summary only`};
}

// The comment (and the dry-run summary): the marker, the runner's flow table and checks (run.mjs summary, so a flaky flow
// reads the same as in the job summary), the job result, the demo and failure artifacts, the changed snapshots. A job
// that stopped before the runner wrote report.json still gets a report that says so.
export function reportBody({report, runUrl, sha, e2eResult, links = {}, snapshots = [], unchecked = 'no base commit to diff against'}) {
  const run = runUrl.split('/').at(-1), repoUrl = runUrl.split('/actions/')[0];
  const item = a => `- [${a.name}](${links[a.name] || `${runUrl}#artifacts`}) (kept ${a.days} days)`;
  const list = report?.artifacts || [], demos = list.filter(a => a.name.startsWith('demo-')), evidence = list.filter(a => a.name.startsWith('e2e-failure-'));
  const shot = s => { const name = s.path.split('/').at(-1); return s.change === 'deleted' ? `- ${name} (deleted)` : `- [${name}](${repoUrl}/blob/${sha}/${s.path}) (${s.change})`; };
  const result = e2eResult ? `E2E job: ${e2eResult === 'success' ? e2eResult : `**${e2eResult}**`} · ` : '';
  return [MARKER, ...(report ? [summary(report.flows, report.checks)]
    : ['## Android E2E', '', 'The E2E job ended before it wrote a report (no flow result). See the run for its log.', '']),
    `${result}[run ${run}](${runUrl}) · commit \`${sha.slice(0, 7)}\``, '',
    ...(report ? ['### Demo videos', '', ...(demos.length ? demos.map(item) : ['No demo flow recorded a video in this run.']), ''] : []),
    ...(evidence.length ? ['### Failure evidence', '', ...evidence.map(item), ''] : []),
    `### Changed Paparazzi snapshots${snapshots?.length ? ` (${snapshots.length})` : ''}`, '',
    ...(!snapshots ? [`Not compared in this run (${unchecked}).`] : snapshots.length ? [...snapshots.slice(0, SNAPSHOT_LIMIT).map(shot), ...(snapshots.length > SNAPSHOT_LIMIT ? [`- and ${snapshots.length - SNAPSHOT_LIMIT} more.`] : [])]
      : ['No Paparazzi snapshot changed.']), ''].join('\n');
}

// One comment per PR (FR-009): the first comment the workflow's bot wrote that starts with the marker is updated in
// place; anyone else's comment that mentions the marker is left alone. api: {list(pr), create(pr, body), update(id, body)}.
export const BOT = 'github-actions[bot]';
export async function upsertComment(api, pr, body) {
  const mine = (await api.list(pr)).find(c => c.user?.login === BOT && c.body?.startsWith(MARKER));
  if (mine) return (await api.update(mine.id, body), {action: 'updated', id: mine.id});
  return {action: 'created', id: (await api.create(pr, body)).id};
}

// The REST calls the report needs, over fetch (Node 22 in CI; no dependency). Lists are read 100 at a time until a short
// page. Any non-2xx is an error naming the call, so the job shows what GitHub refused.
export function githubApi({token, repo, fetch = globalThis.fetch, apiUrl = 'https://api.github.com'}) {
  const call = async (method, path, body) => {
    const res = await fetch(`${apiUrl}${path}`, {method, body: body && JSON.stringify(body), headers: {
      authorization: `Bearer ${token}`, accept: 'application/vnd.github+json', 'x-github-api-version': '2022-11-28',
      ...(body ? {'content-type': 'application/json'} : {})}});
    if (!res.ok) throw new Error(`${method} ${path.split('?')[0]}: ${res.status} ${(await res.text()).slice(0, 200)}`);
    return res.json();
  };
  const all = async (path, key) => {
    const items = [];
    for (let page = 1; ; page++) {
      const got = await call('GET', `${path}?per_page=100&page=${page}`), batch = key ? got[key] : got;
      items.push(...batch);
      if (batch.length < 100) return items;
    }
  };
  return {
    list: pr => all(`/repos/${repo}/issues/${pr}/comments`),
    create: (pr, body) => call('POST', `/repos/${repo}/issues/${pr}/comments`, {body}),
    update: (id, body) => call('PATCH', `/repos/${repo}/issues/comments/${id}`, {body}),
    artifacts: run => all(`/repos/${repo}/actions/runs/${run}/artifacts`, 'artifacts'),
  };
}

// Each artifact's page in the run (download link), by name; expired ones are gone, so they keep the run-page fallback.
export const artifactLinks = (list, runUrl) => Object.fromEntries(list.filter(a => !a.expired).map(a => [a.name, `${runUrl}/artifacts/${a.id}`]));

// The report step (CI): out/report.json from the e2e job, the event, the snapshot diff, the run's artifact links, then
// the comment on a PR from this repository, or a dry run in the job summary otherwise. The body goes to the job summary
// in every case. git(args) → stdout; summary(md) appends to $GITHUB_STEP_SUMMARY.
export async function publish({env, out, api, git, summary: write, log = console.log}) {
  const report = JSON.parse(await readFile(join(out, 'report.json'), 'utf8').catch(() => 'null'));
  const event = JSON.parse(await readFile(env.GITHUB_EVENT_PATH, 'utf8'));
  const ctx = reportContext({eventName: env.GITHUB_EVENT_NAME, event, repo: env.GITHUB_REPOSITORY, sha: env.GITHUB_SHA});
  const runUrl = `${env.GITHUB_SERVER_URL}/${env.GITHUB_REPOSITORY}/actions/runs/${env.GITHUB_RUN_ID}`;
  let snapshots = null, unchecked;
  if (ctx.base) {
    try { snapshots = changedSnapshots(await git(['diff', '--name-status', `${ctx.base}...${ctx.head}`])); }
    catch (e) { unchecked = `git diff failed: ${e.message.split('\n')[0]}`; log(`::warning title=E2E report::${unchecked}`); }
  }
  const links = await api.artifacts(env.GITHUB_RUN_ID).then(list => artifactLinks(list, runUrl))
    .catch(e => (log(`::warning title=E2E report::artifact links unavailable (${e.message}); linking the run page`), {}));
  const body = reportBody({report, runUrl, sha: ctx.head, e2eResult: env.E2E_RESULT, links, snapshots, unchecked});
  log(body);
  if (!ctx.comment) {
    await write(['## PR comment (dry run)', '', `No comment was posted (${ctx.why}). The comment would read:`, '',
      `Marker (hidden in the comment): ${MARKER.replace('<', '&lt;')}`, '', '---', '', body, ''].join('\n'));
    return {comment: null};
  }
  const done = await upsertComment(api, ctx.comment, body);
  log(`PR #${ctx.comment}: comment ${done.action} (id ${done.id}).`);
  await write([body, '', `PR comment ${done.action} on #${ctx.comment}.`, ''].join('\n'));
  return {comment: ctx.comment, ...done};
}

// node android/e2e/report.mjs [out-dir] in the e2e-report job: GITHUB_TOKEN (pull-requests: write, actions: read),
// E2E_RESULT (needs.e2e.result) and the usual GITHUB_* variables; out-dir holds the e2e job's report.json.
if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const env = process.env;
  const git = args => new Promise((ok, fail) => execFile('git', args, {maxBuffer: 16 << 20}, (e, stdout, stderr) => e ? fail(new Error(stderr || e.message)) : ok(stdout)));
  await publish({env, out: process.argv[2] || env.E2E_OUT || OUT, git,
    api: githubApi({token: env.GITHUB_TOKEN, repo: env.GITHUB_REPOSITORY, apiUrl: env.GITHUB_API_URL}),
    summary: md => env.GITHUB_STEP_SUMMARY ? appendFile(env.GITHUB_STEP_SUMMARY, md) : undefined});
}
