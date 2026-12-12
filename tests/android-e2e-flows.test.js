// The Android E2E flows (android/e2e/flows/, brief docs/briefs/android-e2e-ci.md): what the acceptance criteria need is
// there (shell navigation, the real sign-in, a demo), every flow drives the e2e build, and none waits on the clock.
import test from 'node:test';
import assert from 'node:assert/strict';
import {readdir, readFile} from 'node:fs/promises';
import {join} from 'node:path';
import {fileURLToPath} from 'node:url';
import {FLOWS, discoverFlows} from '../android/e2e/run.mjs';

const DIR = fileURLToPath(new URL('../android/e2e/flows/', import.meta.url));
const FIOFKA = 2124810474;
const yaml = async dir => (await readdir(dir, {withFileTypes: true})).filter(e => e.isFile() && e.name.endsWith('.yaml')).map(e => join(dir, e.name));

test('discoverFlows lists the flows in flows/, sorted, without the shared steps in common/', async () => {
  assert.equal(FLOWS, DIR);
  const flows = await discoverFlows(DIR);
  const names = flows.map(f => f.name);
  assert.deepEqual(names, [...names].sort());
  for (const want of ['navigation', 'sign-in']) assert.ok(names.includes(want), `${want} flow`);
  assert.ok(!names.some(n => n.startsWith('common')));
  assert.ok(flows.every(f => f.file.startsWith(DIR) && !f.file.includes('/common/')));
  assert.ok(flows.filter(f => f.demo).length >= 1, 'at least one demo flow');
});

test('every flow and shared step drives the e2e app and waits on elements, not on time', async () => {
  const files = [...await yaml(DIR), ...await yaml(join(DIR, 'common'))];
  assert.ok(files.length >= 4);
  for (const file of files) {
    const text = await readFile(file, 'utf8');
    assert.match(text, /^appId: com\.echelon\.eve\.e2e$/m, `${file}: appId`);
    assert.doesNotMatch(text, /waitForAnimationToEnd|\bsleep\b|setTimeout|- wait:/, `${file}: a fixed wait`);
    // Maestro refuses absolute output paths (T001): screenshots and recordings land in --test-output-dir.
    assert.doesNotMatch(text, /(takeScreenshot|startRecording):\s*["']?\//, `${file}: absolute output path`);
  }
});

test('navigation visits Plan, Fly, Pilot and Corp through the bottom bar and checks each one is selected', async () => {
  const text = await readFile(join(DIR, 'navigation.yaml'), 'utf8');
  // The bar's cell is the selected node; its label is a child (the hub's title shows the same word, never selected).
  for (const tab of ['Plan', 'Fly', 'Pilot', 'Corp']) assert.match(text, new RegExp(`selected: true\\n\\s+containsChild: "${tab}"`), `${tab} selected`);
  // A tab's label is tapped only from another tab: on its own hub the title shows the same word too.
  let on = null;
  for (const line of text.split('\n')) {
    const tap = line.match(/^- tapOn: "(Plan|Fly|Pilot|Corp)"$/);
    if (tap) { assert.notEqual(tap[1], on, `taps "${tap[1]}" while on the ${tap[1]} hub`); on = tap[1]; }
    const sel = line.match(/containsChild: "(\w+)"/);
    if (sel) on = sel[1];
  }
});

test('sign-in goes through the real path: /auth/start, then a 200 redeem for the same pilot, then connected', async () => {
  const flows = await discoverFlows(DIR);
  const f = flows.find(x => x.name === 'sign-in');
  assert.deepEqual(f.expect, [`GET /auth/start 302 pilot=${FIOFKA}`, `POST /api/mobile/redeem 200 pilot=${FIOFKA}`]);
  const text = await readFile(f.file, 'utf8');
  assert.doesNotMatch(text, /openLink/, 'the callback comes from the Custom Tab, not openLink (T001 decision)');
  assert.match(text, /Connected on this phone/);
});
