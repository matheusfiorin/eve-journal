// The Android E2E PR report (android/e2e/report.mjs, FR-009 in docs/briefs/android-e2e-ci.md): one comment per PR, found
// by its hidden marker and updated in place, with each flow's result, the demo artifacts and the changed Paparazzi
// snapshots. Pushes, manual runs and fork PRs get the same report in the job summary only.
import test from 'node:test';
import assert from 'node:assert/strict';
import {MARKER, artifactLinks, changedSnapshots, githubApi, reportBody, publish, reportContext, upsertComment} from '../android/e2e/report.mjs';
import {mkdtemp, rm, writeFile} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import {join} from 'node:path';

const attempt = (ok, seconds, extra = {}) => ({ok, reason: ok ? null : 'Maestro failed (exit 1)', seconds, ...extra});
const report = {
  flows: [
    {name: 'haul-route', tags: ['demo'], demo: true, status: 'passed', attempts: [attempt(true, 67, {video: 'demos/haul-route.mp4', videoBytes: 3_400_000})]},
    {name: 'navigation', tags: [], demo: false, status: 'flaky', attempts: [attempt(false, 20), attempt(true, 34)]},
    {name: 'sign-in', tags: [], demo: false, status: 'failed', attempts: [attempt(false, 30), attempt(false, 31)]},
  ],
  checks: [{name: 'unknown-paths', ok: true, detail: null}],
  artifacts: [{name: 'demo-haul-route', path: 'demos/haul-route.mp4', days: 14},
    {name: 'e2e-failure-navigation', path: 'flows/navigation', days: 7}, {name: 'e2e-failure-sign-in', path: 'flows/sign-in', days: 7}],
};
const RUN = 'https://github.com/o/r/actions/runs/42';

test('reportBody starts with the marker and shows each flow as passed, flaky or failed', () => {
  const md = reportBody({report, runUrl: RUN, sha: 'abcdef1234567890', links: {}, snapshots: []});
  assert.equal(md.split('\n')[0], MARKER);
  assert.equal(MARKER, '<!-- echelon-android-e2e -->');
  assert.match(md, /\| haul-route \(demo\) \| passed \|/);
  assert.match(md, /\| navigation \| \*\*flaky\*\* \|/);
  assert.match(md, /\| sign-in \| \*\*failed\*\* \|/);
  assert.match(md, /1 failed, 1 flaky, 1 passed/);
  assert.match(md, /\[run 42\]\(https:\/\/github\.com\/o\/r\/actions\/runs\/42\)/);
  assert.match(md, /commit `abcdef1`/);
});

test('reportBody links each demo and failure artifact, or the run page when its id is unknown', () => {
  const links = {'demo-haul-route': 'https://github.com/o/r/actions/runs/42/artifacts/7'};
  const md = reportBody({report, runUrl: RUN, sha: 'abcdef1', links, snapshots: []});
  assert.match(md, /^- \[demo-haul-route\]\(https:\/\/github\.com\/o\/r\/actions\/runs\/42\/artifacts\/7\) \(kept 14 days\)$/m);
  assert.match(md, /^- \[e2e-failure-navigation\]\(https:\/\/github\.com\/o\/r\/actions\/runs\/42#artifacts\) \(kept 7 days\)$/m);
  assert.match(md, /^- \[e2e-failure-sign-in\]\(https:\/\/github\.com\/o\/r\/actions\/runs\/42#artifacts\) \(kept 7 days\)$/m);
  assert.ok(md.indexOf('### Demo videos') < md.indexOf('demo-haul-route]'));
  assert.ok(md.indexOf('### Failure evidence') < md.indexOf('e2e-failure-navigation]'));
  const none = reportBody({report: {...report, artifacts: []}, runUrl: RUN, sha: 'abcdef1', links: {}, snapshots: []});
  assert.match(none, /^### Demo videos\n\nNo demo flow recorded a video in this run\.$/m);
  assert.doesNotMatch(none, /Failure evidence/);
});

const IMG = 'android/app/src/test/snapshots/images/';
test('changedSnapshots keeps the files under the Paparazzi images folder from git diff --name-status, sorted', () => {
  const diff = [`M\t${IMG}b.png`, 'M\tandroid/app/src/main/java/X.kt', `A\t${IMG}a.png`, `D\t${IMG}c.png`,
    `R087\t${IMG}old.png\t${IMG}new.png`, 'M\tandroid/app/src/test/snapshots/other.png', ''].join('\n');
  assert.deepEqual(changedSnapshots(diff), [
    {path: `${IMG}a.png`, change: 'added'}, {path: `${IMG}b.png`, change: 'changed'},
    {path: `${IMG}c.png`, change: 'deleted'}, {path: `${IMG}new.png`, change: 'renamed'}]);
  assert.deepEqual(changedSnapshots(''), []);
});

test('reportBody lists the changed snapshots, linked at the head commit unless deleted, and caps a long list', () => {
  const snapshots = [{path: `${IMG}a.png`, change: 'added'}, {path: `${IMG}c.png`, change: 'deleted'}];
  const md = reportBody({report, runUrl: RUN, sha: 'abcdef1234', links: {}, snapshots});
  assert.match(md, /^### Changed Paparazzi snapshots \(2\)$/m);
  assert.ok(md.includes(`\n- [a.png](https://github.com/o/r/blob/abcdef1234/${IMG}a.png) (added)\n`));
  assert.match(md, /^- c\.png \(deleted\)$/m);
  assert.match(reportBody({report, runUrl: RUN, sha: 'abcdef1', links: {}, snapshots: []}), /^### Changed Paparazzi snapshots\n\nNo Paparazzi snapshot changed\.$/m);
  const many = Array.from({length: 75}, (_, i) => ({path: `${IMG}s${String(i).padStart(2, '0')}.png`, change: 'changed'}));
  const long = reportBody({report, runUrl: RUN, sha: 'abcdef1', links: {}, snapshots: many});
  assert.match(long, /^### Changed Paparazzi snapshots \(75\)$/m);
  assert.equal((long.match(/^- \[s\d+\.png\]/gm) || []).length, 50);
  assert.match(long, /^- and 25 more\.$/m);
});

test('reportBody names the e2e job result, and still reports when the job left no report.json', () => {
  assert.match(reportBody({report, runUrl: RUN, sha: 'abcdef1', e2eResult: 'failure'}), /^E2E job: \*\*failure\*\* · \[run 42\]/m);
  assert.match(reportBody({report, runUrl: RUN, sha: 'abcdef1', e2eResult: 'success'}), /^E2E job: success · \[run 42\]/m);
  const md = reportBody({report: null, runUrl: RUN, sha: 'abcdef1', e2eResult: 'cancelled', snapshots: [{path: `${IMG}a.png`, change: 'added'}]});
  assert.equal(md.split('\n')[0], MARKER);
  assert.match(md, /^## Android E2E$/m);
  assert.match(md, /^The E2E job ended before it wrote a report \(no flow result\)\. See the run for its log\.$/m);
  assert.doesNotMatch(md, /\| Flow \|/);
  assert.doesNotMatch(md, /### Demo videos/);
  assert.match(md, /^### Changed Paparazzi snapshots \(1\)$/m);
});

test('reportContext comments only on a pull request from this repository, and picks the diff range for every event', () => {
  const pr = (headRepo, number = 7) => ({number, pull_request: {number, base: {sha: 'b'.repeat(40)}, head: {sha: 'h'.repeat(40), repo: {full_name: headRepo}}}});
  assert.deepEqual(reportContext({eventName: 'pull_request', event: pr('o/r'), repo: 'o/r', sha: 'm'.repeat(40)}),
    {comment: 7, base: 'b'.repeat(40), head: 'h'.repeat(40), why: 'pull request #7'});
  // A fork's PR: the token cannot write and FR-009 says summary only; the diff is still the PR's.
  assert.deepEqual(reportContext({eventName: 'pull_request', event: pr('someone/r'), repo: 'o/r', sha: 'm'.repeat(40)}),
    {comment: null, base: 'b'.repeat(40), head: 'h'.repeat(40), why: 'pull request #7 from a fork: job summary only'});
  assert.deepEqual(reportContext({eventName: 'push', event: {before: 'p'.repeat(40), after: 'a'.repeat(40)}, repo: 'o/r', sha: 'a'.repeat(40)}),
    {comment: null, base: 'p'.repeat(40), head: 'a'.repeat(40), why: 'push: job summary only'});
  // A new branch's first push has no "before"; nothing to diff against.
  assert.deepEqual(reportContext({eventName: 'push', event: {before: '0'.repeat(40), after: 'a'.repeat(40)}, repo: 'o/r', sha: 'a'.repeat(40)}),
    {comment: null, base: null, head: 'a'.repeat(40), why: 'push: job summary only'});
  // A manual run on a branch: what the branch changes against the default branch, as its PR would.
  assert.deepEqual(reportContext({eventName: 'workflow_dispatch', event: {repository: {default_branch: 'main'}}, repo: 'o/r', sha: 'a'.repeat(40)}),
    {comment: null, base: 'origin/main', head: 'a'.repeat(40), why: 'workflow_dispatch: job summary only'});
});

// An in-memory PR thread standing in for the GitHub API.
function thread(comments = []) {
  let next = 100;
  const calls = [];
  return {calls, comments,
    list: async n => { calls.push(['list', n]); return comments.map(c => ({...c})); },
    create: async (n, body) => { calls.push(['create', n]); const c = {id: next++, body, user: {login: 'github-actions[bot]'}}; comments.push(c); return c; },
    update: async (id, body) => { calls.push(['update', id]); comments.find(c => c.id === id).body = body; return {id}; }};
}

test('upsertComment creates the report comment once, then updates that same comment', async () => {
  const api = thread([{id: 1, body: 'LGTM', user: {login: 'matheusfiorin'}}]);
  assert.deepEqual(await upsertComment(api, 7, `${MARKER}\nfirst`), {action: 'created', id: 100});
  assert.deepEqual(await upsertComment(api, 7, `${MARKER}\nsecond`), {action: 'updated', id: 100});
  assert.equal(api.comments.length, 2);
  assert.equal(api.comments[1].body, `${MARKER}\nsecond`);
  assert.deepEqual(api.calls.map(c => c[0]), ['list', 'create', 'list', 'update']);
});

test('upsertComment only takes over a comment the workflow wrote, not one that quotes the marker', async () => {
  const api = thread([{id: 1, body: `look: ${MARKER}`, user: {login: 'matheusfiorin'}},
    {id: 2, body: `${MARKER}\nold`, user: {login: 'github-actions[bot]'}}, {id: 3, body: `${MARKER}\nolder copy`, user: {login: 'github-actions[bot]'}}]);
  assert.deepEqual(await upsertComment(api, 7, `${MARKER}\nnew`), {action: 'updated', id: 2});
  assert.equal(api.comments[0].body, `look: ${MARKER}`);
  assert.equal(api.comments[2].body, `${MARKER}\nolder copy`);
  const human = thread([{id: 1, body: `${MARKER}\nby hand`, user: {login: 'matheusfiorin'}}]);
  assert.deepEqual(await upsertComment(human, 7, `${MARKER}\nnew`), {action: 'created', id: 100});
});

// A fetch stand-in: answers by "METHOD path?query" and records every request.
function fakeFetch(routes) {
  const seen = [];
  const f = async (url, init = {}) => {
    const u = new URL(url), key = `${init.method || 'GET'} ${u.pathname}${u.search}`;
    seen.push({key, auth: init.headers?.authorization, body: init.body && JSON.parse(init.body)});
    const [status, json] = routes[key] || [404, {message: 'Not Found'}];
    return {ok: status < 300, status, json: async () => json, text: async () => JSON.stringify(json)};
  };
  return Object.assign(f, {seen});
}

test('githubApi pages through the comments and the run artifacts, and sends the token', async () => {
  const page1 = Array.from({length: 100}, (_, i) => ({id: i + 1, body: 'x', user: {login: 'u'}}));
  const fetch = fakeFetch({
    'GET /repos/o/r/issues/7/comments?per_page=100&page=1': [200, page1],
    'GET /repos/o/r/issues/7/comments?per_page=100&page=2': [200, [{id: 101, body: 'y', user: {login: 'u'}}]],
    'POST /repos/o/r/issues/7/comments': [201, {id: 102}],
    'PATCH /repos/o/r/issues/comments/101': [200, {id: 101}],
    'GET /repos/o/r/actions/runs/42/artifacts?per_page=100&page=1': [200, {total_count: 2, artifacts: [
      {id: 7, name: 'demo-haul-route', expired: false}, {id: 8, name: 'e2e-output', expired: true}]}],
  });
  const api = githubApi({token: 't0k', repo: 'o/r', fetch, apiUrl: 'https://api.github.com'});
  assert.equal((await api.list(7)).length, 101);
  assert.deepEqual(await api.create(7, 'hello'), {id: 102});
  assert.deepEqual(await api.update(101, 'again'), {id: 101});
  assert.deepEqual(await api.artifacts(42), [{id: 7, name: 'demo-haul-route', expired: false}, {id: 8, name: 'e2e-output', expired: true}]);
  assert.ok(fetch.seen.every(r => r.auth === 'Bearer t0k'));
  assert.deepEqual(fetch.seen.filter(r => r.body).map(r => r.body), [{body: 'hello'}, {body: 'again'}]);
  await assert.rejects(api.update(999, 'x'), /PATCH \/repos\/o\/r\/issues\/comments\/999: 404/);
});

test('artifactLinks points each uploaded artifact at its page in the run, skipping expired ones', () => {
  assert.deepEqual(artifactLinks([{id: 7, name: 'demo-haul-route', expired: false}, {id: 8, name: 'e2e-output', expired: true}], RUN),
    {'demo-haul-route': `${RUN}/artifacts/7`});
});

test('reportBody says when the snapshots were not compared', () => {
  assert.match(reportBody({report, runUrl: RUN, sha: 'abcdef1', snapshots: null}), /^### Changed Paparazzi snapshots\n\nNot compared in this run \(no base commit to diff against\)\.$/m);
});

// publish end to end with the runner's out/ folder, a stand-in git and the in-memory thread.
async function publishWith(t, {eventName, event, report: rep = report, api = thread(), git}) {
  const out = await mkdtemp(join(tmpdir(), 'echelon-e2e-report-'));
  t.after(() => rm(out, {recursive: true, force: true}));
  if (rep) await writeFile(join(out, 'report.json'), JSON.stringify(rep));
  await writeFile(join(out, 'event.json'), JSON.stringify(event));
  api.artifacts = async () => [{id: 7, name: 'demo-haul-route', expired: false}];
  const written = [], gitCalls = [];
  const env = {GITHUB_EVENT_NAME: eventName, GITHUB_EVENT_PATH: join(out, 'event.json'), GITHUB_REPOSITORY: 'o/r', GITHUB_SHA: 'm'.repeat(40),
    GITHUB_SERVER_URL: 'https://github.com', GITHUB_RUN_ID: '42', E2E_RESULT: 'success'};
  const result = await publish({env, out, api, git: git || (async args => { gitCalls.push(args); return `M\t${IMG}a.png\nM\tREADME.md\n`; }),
    summary: async md => written.push(md), log: () => {}});
  return {result, written: written.join(''), gitCalls, api};
}

test('publish comments on a pull request from this repository and updates the same comment on the next run', async t => {
  const event = {number: 7, pull_request: {number: 7, base: {sha: 'b'.repeat(40)}, head: {sha: 'h'.repeat(40), repo: {full_name: 'o/r'}}}};
  const api = thread();
  const first = await publishWith(t, {eventName: 'pull_request', event, api});
  assert.deepEqual(first.result, {comment: 7, action: 'created', id: 100});
  assert.deepEqual(first.gitCalls, [['diff', '--name-status', `${'b'.repeat(40)}...${'h'.repeat(40)}`]]);
  const body = api.comments[0].body;
  assert.ok(body.startsWith(MARKER));
  assert.ok(body.includes(`- [demo-haul-route](https://github.com/o/r/actions/runs/42/artifacts/7) (kept 14 days)`));
  assert.ok(body.includes(`- [a.png](https://github.com/o/r/blob/${'h'.repeat(40)}/${IMG}a.png) (changed)`));
  assert.match(first.written, /^## Android E2E/m);
  const second = await publishWith(t, {eventName: 'pull_request', event, api});
  assert.deepEqual(second.result, {comment: 7, action: 'updated', id: 100});
  assert.equal(api.comments.length, 1);
});

test('publish only writes a dry run to the job summary on a push, a manual run or a fork PR', async t => {
  for (const [eventName, event] of [['push', {before: 'p'.repeat(40), after: 'm'.repeat(40)}],
    ['workflow_dispatch', {repository: {default_branch: 'main'}}],
    ['pull_request', {number: 8, pull_request: {number: 8, base: {sha: 'b'.repeat(40)}, head: {sha: 'h'.repeat(40), repo: {full_name: 'x/r'}}}}]]) {
    const api = thread();
    const {result, written} = await publishWith(t, {eventName, event, api});
    assert.equal(result.comment, null, eventName);
    assert.deepEqual(api.calls, [], `${eventName}: no comment call`);
    assert.match(written, /^## PR comment \(dry run\)$/m);
    assert.match(written, /^No comment was posted \((push|workflow_dispatch|pull request #8 from a fork): job summary only\)\. The comment would read:$/m);
    assert.ok(written.includes(MARKER.replace('<', '&lt;')), 'the marker is shown, escaped, so the dry run can be checked');
    assert.ok(written.includes('- [demo-haul-route](https://github.com/o/r/actions/runs/42/artifacts/7) (kept 14 days)'));
  }
});

test('publish still reports when report.json is missing or git cannot diff', async t => {
  const {result, written} = await publishWith(t, {eventName: 'push', event: {before: 'p'.repeat(40), after: 'm'.repeat(40)}, report: null,
    git: async () => { throw new Error('fatal: bad revision'); }});
  assert.equal(result.comment, null);
  assert.match(written, /The E2E job ended before it wrote a report/);
  assert.match(written, /Not compared in this run \(git diff failed: fatal: bad revision\)\./);
});
