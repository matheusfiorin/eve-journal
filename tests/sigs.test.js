import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile, readdir} from 'node:fs/promises';
import {parse,merge,rank,parseStructures,parseTimer,bookmark,sizeOf,lowestFree,DICTIONARY} from '../sigs.js';
const fixture=name=>readFile(new URL(`./fixtures/scanner/${name}`,import.meta.url),'utf8');
const row=(id,kind,group,name)=>[id,kind,group,name,'100.0%','1.00 AU'].join('\t');

test('parse accepts only 6-column rows with a valid id',async()=>{
  const en=parse(await fixture('en.txt'));
  assert.equal(en.rows.length,12);assert.equal(en.skipped,0);assert.equal(en.unsupportedLanguage,false);
  assert.deepEqual(en.rows[0],{id:'ABC-123',kind:'sig',group:'',name:'Unknown'});
  assert.deepEqual(en.rows[2],{id:'GHI-789',kind:'sig',group:'wormhole',name:'Unstable Wormhole'});
  assert.equal(en.rows[8].kind,'anomaly');
  assert.equal(en.rows[9].group,'','an unknown group stays unresolved, rank 0');
  const bad=['abc-123\tCosmic Signature\tWormhole\tx\t1%\t1 AU','AB-123\tCosmic Signature\tWormhole\tx\t1%\t1 AU','ABC-123\tCosmic Signature\tWormhole\tx\t1%','ABC-123\tCosmic Signature\tWormhole\tx\t1%\t1 AU\textra','',row('DEF-456','Cosmic Signature','Gas Site','Vent')].join('\n');
  const r=parse(bad);assert.deepEqual(r.rows.map(x=>x.id),['DEF-456']);assert.equal(r.skipped,4);
  assert.deepEqual(parse(`${row('DEF-456','Cosmic Signature','Gas Site','Old')}\r\n${row('DEF-456','Cosmic Signature','Gas Site','New')}`).rows.map(x=>x.name),['New'],'duplicates collapse by id');
  assert.deepEqual(parse('',{}),{rows:[],skipped:0,unsupportedLanguage:false});
});
test('parse maps kinds and groups in English, and in RU/FR/DE where fixtures exist',async()=>{
  const dir=await readdir(new URL('./fixtures/scanner/',import.meta.url));
  for(const f of dir.filter(f=>f.endsWith('.txt'))){const r=parse(await fixture(f));assert.equal(r.skipped,0,f);assert.equal(r.unsupportedLanguage,false,f);}
  const {kinds,groups}=DICTIONARY;
  for(const lang of ['en','ru','fr','de']){
    const text=[...Object.values(kinds).map((k,i)=>row(`AAA-00${i}`,k[lang],'','')),...Object.values(groups).map((g,i)=>row(`BBB-00${i}`,'Cosmic Signature'.replace(/.*/,kinds.sig[lang]),g[lang],'X'))].join('\n');
    const r=parse(text);
    assert.deepEqual(r.rows.slice(0,7).map(x=>x.kind),Object.keys(kinds),lang);
    assert.deepEqual(r.rows.slice(7).map(x=>x.group),Object.keys(groups),lang);
  }
  assert.deepEqual(['Starbase','Deployable','Drone','Ship','Structure'].map(k=>parse(row('AAA-111',k,'','')).rows[0].kind),['starbase','deployable','drone','ship','structure']);
  assert.deepEqual(parse(await fixture('en.txt'),{kinds:['sig']}).rows[8],{id:'YZA-567',kind:'sig',group:'combat',name:'Perimeter Haven'},'a kind the pilot turned off folds into sig');
});
test('parse flags unsupported language when ids outnumber parsed rows',()=>{
  const r=parse([row('ABC-123','Космический сигнал?','Gas','x'),row('DEF-456','Kosmik','x','y'),row('GHI-789','Cosmic Signature','Wormhole','W')].join('\n'));
  assert.equal(r.rows.length,1);assert.equal(r.skipped,2);assert.equal(r.unsupportedLanguage,true);
  assert.equal(parse('hello\nworld').unsupportedLanguage,false,'no ids at all is not a language problem');
});
test('merge only upgrades rank; keeps link and notes; missing sigs are removed unless removeMissing is off',()=>{
  const mk=(id,group,name,extra={})=>({id,kind:'sig',group,name,...extra});
  const existing=[mk('AAA-001','','Unknown'),mk('BBB-002','wormhole','Unknown',{type:'C247',link:'l1'}),mk('CCC-003','gas','Vent',{notes:'n'}),mk('DDD-004','data','Relay')];
  const rows=[mk('AAA-001','gas','Vent'),mk('BBB-002','wormhole','Unstable Wormhole'),mk('CCC-003','',  'Unknown'),mk('EEE-005','ore','Deposit')];
  assert.deepEqual([0,1,2].map(i=>rank(existing[i])),[0,1,2]);
  const m=merge(existing,rows,{});
  assert.deepEqual(m.added,[rows[3]]);
  assert.deepEqual(m.updated.map(s=>[s.id,s.name]),[['AAA-001','Vent'],['BBB-002','Unstable Wormhole']]);
  assert.equal(m.updated[1].type,'C247');assert.equal(m.updated[1].link,'l1');
  assert.deepEqual(m.unchanged.map(s=>s.id),['CCC-003'],'a downgrade is ignored and keeps notes');assert.equal(m.unchanged[0].notes,'n');
  assert.deepEqual(m.removed.map(s=>s.id),['DDD-004']);
  const off=merge(existing,rows,{removeMissing:false});
  assert.deepEqual(off.removed,[]);assert.ok(off.unchanged.some(s=>s.id==='DDD-004'),'a partial paste removes nothing');
  assert.deepEqual(merge(existing,rows).removed.map(s=>s.id),['DDD-004'],'removeMissing defaults on: a paste is a full scan');
  assert.deepEqual(merge(existing,[existing[2]],{}).updated,[],'an equal-rank re-paste changes nothing');
});
test('parseStructures accepts only structureTypes ids and strips the J-prefix',()=>{
  const types={35832:'Astrahus',47516:'Metenox'};
  const text=['35832\tJ123456 - Home Base\tAstrahus\t12 km','47516\tNo prefix\tMetenox\t3 km','99999\tJ123456 - Pod\tCapsule\t1 km','35832\tJ12345 - Short\tAstrahus\t1 km','35832\tToo few\tAstrahus','abc\tx\ty\tz',''].join('\n');
  assert.deepEqual(parseStructures(text,types),[{typeId:35832,name:'Home Base',typeName:'Astrahus'},{typeId:47516,name:'No prefix',typeName:'Metenox'},{typeId:35832,name:'J12345 - Short',typeName:'Astrahus'}]);
  assert.deepEqual(parseStructures(text),[],'without a table nothing is trusted');
});
test('parseTimer reads anchoring and reinforced times as UTC',()=>{
  assert.deepEqual(parseTimer('Home Base\nAstrahus\nReinforced until 2026.12.01 18:30'),{state:'reinforced',until:Date.UTC(2026,11,1,18,30)});
  assert.deepEqual(parseTimer('Home Base\nAstrahus\nAnchoring until 2026.01.31 00:05\n'),{state:'anchoring',until:Date.UTC(2026,0,31,0,5)});
  assert.equal(parseTimer('a\nb\nOnline until 2026.12.01 18:30'),null);
  assert.equal(parseTimer('Reinforced until 2026.12.01 18:30'),null,'the time is on the third line');
  assert.equal(parseTimer(''),null);
});
test('bookmark renders every token; size thresholds; unknown token left as is',()=>{
  const ctx={used:[1,2,4],parentIndex:3,sig:'ABC-123',type:'C247',dest:['c3'],temp:'Foo',jumpMass:3e8,totalMass:2e9,statics:['C247'],time:'eol',mass:'half'};
  const golden=[
    ['{index}','3'],['{chain}','3-3'],['{sig}','ABC-123'],['{sig3}','ABC'],['{type}','C247'],['{dest}','C3'],['{temp}','Foo'],['{size}',''],['{gt}','2.00'],['{dir}','Out'],['{spawn}','Static'],['{time}','EOL'],['{mass}','Destab'],
    ['{chain} {sig3} {type}>{dest} {size}{time}','3-3 ABC C247>C3 EOL'],['{nope} {index}','{nope} 3'],
  ];
  for(const [t,out] of golden)assert.equal(bookmark(t,ctx),out,t);
  assert.equal(bookmark('{chain} {dir} {spawn} {dest} {size} {gt} [{time}] [{mass}]',{used:[],sig:'XYZ-999',type:'K162',dest:['hs'],jumpMass:62e6,totalMass:3.3e9,statics:['U210'],time:'fresh',mass:'normal'}),'1 In Wandering HS M 3.30 [] []');
  assert.equal(bookmark('{time}/{mass}',{time:'critical',mass:'verge'}),'<1h/Crit');
  assert.equal(bookmark('{dest}',{dest:['c1_c2_c3']}),'C1/C2/C3');
  assert.equal(bookmark('{dest}{size}',{dest:'thera',jumpMass:2e9}),'TheraC');
  assert.equal(bookmark('{size}',{jumpMass:1e9}),'XL');
  assert.deepEqual([5e6,62e6,3e8,375e6,1e9,1.35e9,2e9,1e6,0,undefined].map(sizeOf),['S','M','L','L','XL','capital','capital','S','','']);
  assert.equal(lowestFree([1,2,4]),3);assert.equal(lowestFree([]),1);
  assert.equal(bookmark('{index}',{index:7}),'7');
});
test('sigs.js starts with the MIT credit header',async()=>{
  const head=(await readFile(new URL('../sigs.js',import.meta.url),'utf8')).split('\n').slice(0,4).join('\n');
  assert.match(head,/^\/\/.*\n\/\/.*Wanderer.*\n\/\/.*MIT/);
});
test('parse 500 rows under 20 ms in Node',()=>{
  const groups=['Wormhole','Gas Site','Relic Site','Data Site','Ore Site','Combat Site'],L='ABCDEFGHIJ';
  const text=Array.from({length:500},(_,i)=>row(`${L[i%10]}${L[(i/10|0)%10]}${L[(i/100|0)%10]}-${String(i%1000).padStart(3,'0')}`,i%5?'Cosmic Signature':'Cosmic Anomaly',groups[i%6],`Site number ${i}`)).join('\n');
  parse(text); // warm up
  const t=performance.now(),r=parse(text),ms=performance.now()-t;
  assert.equal(r.rows.length,500);assert.ok(ms<20,`${ms.toFixed(1)} ms`);
});
