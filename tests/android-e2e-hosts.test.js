// FR-012 (docs/briefs/android-e2e-ci.md): the e2e build sends every request to the fake backend, so the app may not
// hard-code a network URL. Hosts come from BuildConfig (API_BASE, ESI_BASE, IMAGES_BASE, EVESCOUT_BASE, ZKILL_BASE,
// set in android/app/build.gradle.kts); a URL literal in the Kotlin sources would skip the e2e build's redirection and
// reach the internet from CI. Comments may name URLs (they are not requests).
import test from 'node:test';
import assert from 'node:assert/strict';
import {readdir, readFile} from 'node:fs/promises';
import {join} from 'node:path';
import {fileURLToPath} from 'node:url';

const APP = fileURLToPath(new URL('../android/app/', import.meta.url));
const SRC = join(APP, 'src/main/java');
const BASES = ['API_BASE', 'ESI_BASE', 'IMAGES_BASE', 'EVESCOUT_BASE', 'ZKILL_BASE'];
const FAKE = 'http://10.0.2.2:8787';

// The string literals of a Kotlin source with their line numbers, comments skipped. A small scanner rather than a
// regex, because "https://…" inside a string must not read as a comment, and a URL in a comment is not a request.
function literals(src) {
  const out = [];
  let i = 0, line = 1;
  const bump = s => { line += (s.match(/\n/g) || []).length; };
  while (i < src.length) {
    if (src.startsWith('//', i)) { const end = src.indexOf('\n', i); i = end < 0 ? src.length : end; continue; }
    if (src.startsWith('/*', i)) { const end = src.indexOf('*/', i + 2); const stop = end < 0 ? src.length : end + 2; bump(src.slice(i, stop)); i = stop; continue; }
    if (src.startsWith('"""', i)) { const end = src.indexOf('"""', i + 3); const stop = end < 0 ? src.length : end + 3; out.push({line, text: src.slice(i + 3, stop - 3)}); bump(src.slice(i, stop)); i = stop; continue; }
    if (src[i] === '"') {
      let j = i + 1;
      while (j < src.length && src[j] !== '"' && src[j] !== '\n') j += src[j] === '\\' ? 2 : 1;
      out.push({line, text: src.slice(i + 1, j)}); i = j + 1; continue;
    }
    if (src[i] === "'") { let j = i + 1; while (j < src.length && src[j] !== "'" && src[j] !== '\n') j += src[j] === '\\' ? 2 : 1; i = j + 1; continue; }
    if (src[i] === '\n') line++;
    i++;
  }
  return out;
}
const urls = src => literals(src).filter(l => /\b(https?|wss?):\/\//i.test(l.text));

async function kotlinFiles(dir) {
  const found = [];
  for (const e of await readdir(dir, {withFileTypes: true})) {
    const p = join(dir, e.name);
    if (e.isDirectory()) found.push(...await kotlinFiles(p));
    else if (/\.(kt|java)$/.test(e.name)) found.push(p);
  }
  return found;
}

test('the scanner finds URL literals and ignores comments and other strings', () => {
  const src = [
    '// see https://esi.evetech.net/ui',
    '/* https://zkillboard.com',
    '   spans lines */',
    'val a = "https://api.eve-scout.com/v2"',
    'val b = "${BuildConfig.ESI_BASE}x" // https://not.a.request',
    "val c = '/'",
    'val d = """',
    'http://images.evetech.net"""',
    'val e = "say \\"hi\\" //not a comment"',
  ].join('\n');
  assert.deepEqual(urls(src).map(l => [l.line, l.text]), [[4, 'https://api.eve-scout.com/v2'], [7, '\nhttp://images.evetech.net']]);
  assert.ok(literals(src).some(l => l.text === 'say \\"hi\\" //not a comment'));
});

test('no hard-coded network URL in android/app/src/main/java (FR-012)', async () => {
  const files = await kotlinFiles(SRC);
  assert.ok(files.length > 50, `expected the app's sources under ${SRC}`);
  const found = [];
  for (const f of files) for (const l of urls(await readFile(f, 'utf8'))) found.push(`${f.slice(SRC.length + 1)}:${l.line}: "${l.text}"`);
  assert.deepEqual(found, [], 'Read the host from a BuildConfig base (build.gradle.kts) so the e2e build can point it at the fake backend');
});

test('every base URL is a BuildConfig field, and the e2e build type points all of them at the fake backend', async () => {
  const gradle = await readFile(join(APP, 'build.gradle.kts'), 'utf8');
  const field = (block, name) => block.match(new RegExp(`buildConfigField\\("String", "${name}", "\\\\"([^\\\\"]*)\\\\""\\)`))?.[1];
  const defaults = gradle.slice(gradle.indexOf('defaultConfig {'), gradle.indexOf('signingConfigs {'));
  for (const name of BASES) assert.match(field(defaults, name) ?? '', /^https:\/\//, `defaultConfig ${name}`);
  const start = gradle.indexOf('create("e2e") {');
  assert.ok(start > 0, 'build type e2e');
  const e2e = gradle.slice(start, gradle.indexOf('\n        }', start));
  for (const name of BASES) assert.ok((field(e2e, name) ?? '').startsWith(FAKE), `e2e ${name} → ${FAKE}`);
  assert.match(e2e, /initWith\(getByName\("debug"\)\)/);
  assert.match(e2e, /applicationIdSuffix = "\.e2e"/);
  assert.match(e2e, /val authScheme = "echelon-e2e"/);
  assert.match(e2e, /matchingFallbacks \+= "debug"/);
});

// The sign-in callback scheme is named once per build type: the manifest's callback filter and BuildConfig.AUTH_SCHEME
// (AuthManager.SCHEME) both read that one value, so they cannot drift apart (PR #28 review).
test('one auth scheme value per build type feeds both the manifest placeholder and BuildConfig.AUTH_SCHEME', async () => {
  const gradle = await readFile(join(APP, 'build.gradle.kts'), 'utf8');
  const defaults = gradle.slice(gradle.indexOf('defaultConfig {'), gradle.indexOf('signingConfigs {'));
  const start = gradle.indexOf('create("e2e") {'), e2e = gradle.slice(start, gradle.indexOf('\n        }', start));
  for (const [name, block, scheme] of [['defaultConfig', defaults, 'echelon'], ['e2e', e2e, 'echelon-e2e']]) {
    assert.equal(block.match(/val authScheme = "([^"]+)"/)?.[1], scheme, name);
    assert.match(block, /manifestPlaceholders\["authScheme"\] = authScheme\n/, name);
    assert.match(block, /buildConfigField\("String", "AUTH_SCHEME", "\\"\$authScheme\\""\)/, name);
  }
  assert.equal(gradle.match(/"authScheme"|"AUTH_SCHEME"/g).length, 4, 'one placeholder and one field in each of the two blocks, nowhere else');
});

test('the e2e build allows cleartext to 10.0.2.2 only, and only the e2e manifest turns that on', async () => {
  const manifest = await readFile(join(APP, 'src/e2e/AndroidManifest.xml'), 'utf8');
  assert.match(manifest, /android:networkSecurityConfig="@xml\/e2e_network_security_config"/);
  const config = await readFile(join(APP, 'src/e2e/res/xml/e2e_network_security_config.xml'), 'utf8');
  assert.match(config, /<base-config cleartextTrafficPermitted="false"/);
  const domains = [...config.matchAll(/<domain-config cleartextTrafficPermitted="true">([\s\S]*?)<\/domain-config>/g)];
  assert.equal(domains.length, 1);
  assert.deepEqual([...domains[0][1].matchAll(/<domain[^>]*>([^<]+)<\/domain>/g)].map(m => m[1].trim()), ['10.0.2.2']);
  assert.doesNotMatch(domains[0][1], /includeSubdomains="true"/);
  for (const dir of ['main', 'debug', 'release']) {
    const m = await readFile(join(APP, `src/${dir}/AndroidManifest.xml`), 'utf8').catch(() => '');
    assert.doesNotMatch(m, /networkSecurityConfig|usesCleartextTraffic/, `src/${dir}/AndroidManifest.xml`);
  }
});
