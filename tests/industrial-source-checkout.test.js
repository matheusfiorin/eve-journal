import test from 'node:test';
import assert from 'node:assert/strict';
import {mkdtemp,readFile,writeFile,mkdir,rm} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import {join,resolve,sep} from 'node:path';
import {execFileSync} from 'node:child_process';

test('Git preserves captured schema bytes under Windows checkout conversion',async t=>{
  const directory=await mkdtemp(join(tmpdir(),'eve-source-checkout-'));
  t.after(async()=>{
    assert.ok(resolve(directory).startsWith(resolve(tmpdir())+sep));
    await rm(directory,{recursive:true,force:true});
  });
  const git=(...args)=>execFileSync('git',['-c','core.autocrlf=true','-c','core.eol=crlf',...args],{cwd:directory,stdio:'pipe'});
  git('init','--quiet');
  await writeFile(join(directory,'.gitattributes'),await readFile(new URL('../.gitattributes',import.meta.url)));
  const schemas='tests/fixtures/industrial-sde/20990101T000000Z/schemas';
  await mkdir(join(directory,schemas),{recursive:true});
  // Both line endings can be original response bytes. Neither may be rewritten by Git.
  const samples={'lf.schema.json':Buffer.from('{\n  "type": "object"\n}\n'),
    'crlf.schema.json':Buffer.from('{\r\n  "type": "object"\r\n}\r\n')};
  for(const [name,bytes] of Object.entries(samples))await writeFile(join(directory,schemas,name),bytes);
  git('add','--','.gitattributes',schemas);
  const output=join(directory,'checked-out');await mkdir(output);
  git('checkout-index','--all','--prefix='+output.replaceAll('\\','/')+'/');
  for(const [name,bytes] of Object.entries(samples)){
    assert.deepEqual(git('show',':'+schemas+'/'+name),bytes,'index must preserve '+name);
    assert.deepEqual(await readFile(join(output,schemas,name)),bytes,'checkout must preserve '+name);
  }
});
