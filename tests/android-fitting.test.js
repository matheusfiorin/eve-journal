// The Android fitting engine's JVM test (FittingEngineTest) reads the web's synthetic dogma pack as JSON. Keep that copy
// in step: when the fixture changes, regenerate it with
//   node -e "import('./tests/fixtures/dogma-pack.js').then(m => process.stdout.write(JSON.stringify(m.RAW)))" > android/app/src/test/resources/dogma-pack.json
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {RAW} from './fixtures/dogma-pack.js';

test('the Android test copy of the dogma pack matches the fixture', () => {
  assert.deepEqual(JSON.parse(readFileSync(new URL('../android/app/src/test/resources/dogma-pack.json', import.meta.url), 'utf8')), JSON.parse(JSON.stringify(RAW)));
});
