// The Android Logbook runs the web's journal rules from the bundle (android/js/journal.js); its Kotlin tests compare
// against journal-fixture.json, so that file must be what the current bundle answers.
import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {calls, FIXTURE} from '../scripts/android-journal-fixture.mjs';

test('the Android journal fixture matches what the bundle answers', async () => {
  const saved = JSON.parse(await readFile(FIXTURE, 'utf8'));
  assert.deepEqual(saved.calls, calls(), 'run node scripts/android-journal-fixture.mjs and commit the result');
});

test('the journal calls behave like the website', () => {
  const by = Object.fromEntries(calls().map(c => [c.label, c.expected]));
  assert.equal(by['a file the website would refuse for its goals is refused here too'].error, 'Invalid goal.');
  const valid = by['a valid entry keeps extras and gets the stored key order'].entry;
  assert.deepEqual(Object.keys(valid), ['id', 'title', 'pilot', 'date', 'body', 'updatedAt', 'mood']);
  assert.match(by['a title over 160 characters is refused'].error, /Invalid record/);
  assert.match(by['an impossible date is refused'].error, /Invalid journal entry/);
  assert.equal(by['an edit is stamped after the prior stamp even with a slow clock'], 1795000005001);
  assert.deepEqual(by['first sync: Fiofka sends her entries and the Both pilots one'].map(c => c.id), ['e-a', 'e-b']);
  assert.deepEqual(by['first sync: Decxus sends only his'].map(c => c.id), ['e-d']);
  assert.equal(by['pending counts every pilot on this phone'], 3);
  assert.deepEqual(by['nothing changed since: nothing to send'], []);
  assert.deepEqual(by['a delete is sent as a null record'], [{kind:'entry', id:'e-a', base:5, record:null}]);
  assert.deepEqual(by['a goal or pref in the meta is ignored'], []);
  const conflict = by['both sides edited: the website keeps the id, the phone keeps a conflict copy'];
  assert.equal(conflict.copies, 1);
  assert.equal(conflict.entries.find(e => e.id === 'e-a').body, 'Edited on the website.');
  assert.equal(conflict.entries.find(e => e.id === 'copy-1').title, 'First trip into low-sec (conflict copy)');
  assert.deepEqual(by['deleted on the website, unchanged here: deleted here'].entries.map(e => e.id), ['e-b']);
  assert.equal(by['deleted on the website, edited here: the edit stays'].entries.find(e => e.id === 'e-a').body, 'Edited on the phone.');
  assert.deepEqual(by['a new entry from the website arrives; goals and prefs are dropped'].entries.map(e => e.id), ['e-a', 'e-b', 'e-c']);
  const refused = by['a record this phone would not accept is left out'];
  assert.deepEqual(refused.entries.map(e => e.id), ['e-a', 'e-b']);
  assert.deepEqual(Object.keys(refused.meta.known).sort(), ['entry:e-a', 'entry:e-b']);
  assert.deepEqual(Object.keys(by['an entry the server says is the other pilot\'s is handed over'].known), ['entry:e-d']);
  assert.deepEqual(by['merge summary counts the entries'], {added:1, newer:0, kept:1});
  assert.match(by['a file that is not a backup is refused'].error, /not a Flight Journal v1 backup/);
});
