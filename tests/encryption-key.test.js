import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile,readdir} from 'node:fs/promises';
import {DatabaseSync} from 'node:sqlite';
import {encryptionKeyPlan,storedRows,ENCRYPTED_ROWS_SQL,KEY_LIST_ATTEMPTS} from '../scripts/encryption-key.mjs';

const KEY={name:'TOKEN_ENCRYPTION_KEY'},OTHER={name:'EVE_CLIENT_SECRET'};
const answer=n=>[{results:[{stored:n}],success:true}];
const plan=({lists,stored})=>{
 const calls={list:0,count:0,waits:[]};
 const run=encryptionKeyPlan({listSecrets:async()=>lists[Math.min(calls.list++,lists.length-1)],countStored:async()=>{calls.count++;return stored;},wait:async ms=>{calls.waits.push(ms);}});
 return {run,calls};
};

test('a listed key is kept, and D1 is not asked',async()=>{
 const {run,calls}=plan({lists:[[OTHER,KEY]],stored:3});
 assert.equal(await run,'present');assert.equal(calls.list,1);assert.equal(calls.count,0);
});
test('a key missing from one listing but present on the next is kept (the 2026-12-11 deploy made a new one here)',async()=>{
 const {run,calls}=plan({lists:[[OTHER],[OTHER,KEY]],stored:2});
 assert.equal(await run,'present');assert.equal(calls.list,2);assert.deepEqual(calls.waits,[5000]);assert.equal(calls.count,0);
});
test('a key is created only when no listing shows it and D1 holds nothing encrypted',async()=>{
 const {run,calls}=plan({lists:[[OTHER]],stored:0});
 assert.equal(await run,'create');assert.equal(calls.list,KEY_LIST_ATTEMPTS);assert.equal(calls.count,1);
});
test('with encrypted rows in D1 and no key listed, the deploy stops instead of making a new key',async()=>{
 await assert.rejects(plan({lists:[[OTHER]],stored:2}).run,/D1 holds 2 rows encrypted with a key.*none was created/);
 await assert.rejects(plan({lists:[[]],stored:null}).run,/D1 holds data encrypted with a key/,'an unreadable count is not zero');
});
test('storedRows reads the D1 query answer and refuses anything else',()=>{
 assert.equal(storedRows(answer(0)),0);assert.equal(storedRows(answer(7)),7);
 for(const bad of [undefined,[],[{results:[]}],answer(-1),answer('x'),answer(1.5)])assert.equal(storedRows(bad),null);
});
test('the count covers every table the Worker encrypts into, on the real migrations',async()=>{
 const dir=new URL('../worker/migrations/',import.meta.url),files=(await readdir(dir)).filter(f=>f.endsWith('.sql')).sort();
 const db=new DatabaseSync(':memory:');for(const f of files)db.exec(await readFile(new URL(f,dir),'utf8'));
 assert.equal(db.prepare(ENCRYPTED_ROWS_SQL).get().stored,0);
 db.prepare("INSERT INTO pilots (character_id, name, credentials) VALUES (1, 'A', 'x')").run();
 assert.equal(db.prepare(ENCRYPTED_ROWS_SQL).get().stored,1);
 // Every encrypt() call in the Worker writes to one of the counted tables.
 const worker=await readFile(new URL('../worker/index.js',import.meta.url),'utf8');
 const tables=[...worker.matchAll(/(?:INSERT INTO|UPDATE) (\w+)[^;\n]*?await encrypt\(/g)].map(m=>m[1]);
 assert.ok(tables.length>=3,'found the encrypting writes');
 // The journal is encrypted a line before its write, so it is named here.
 for(const t of new Set([...tables,'journal']))assert.match(ENCRYPTED_ROWS_SQL,new RegExp(`FROM ${t}\\)`),`${t} is counted`);
});
test('the deploy script plans the key with these helpers and creates it only on "create"',async()=>{
 const deploy=await readFile(new URL('../scripts/deploy-backend.mjs',import.meta.url),'utf8');
 assert.match(deploy,/const keyPlan=await encryptionKeyPlan\(/);assert.match(deploy,/if\(keyPlan==='create'\)\{/);
 assert.equal(deploy.match(/name:'TOKEN_ENCRYPTION_KEY'/g).length,1,'one place writes the key');
});
