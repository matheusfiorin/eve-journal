import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {SOURCE_TABLES,normalizeIndustrialSource,projectSource} from '../scripts/lib/industrial-source.mjs';
import {buildIndustrialCatalog} from '../industrial-catalog.js';
const root=new URL('./fixtures/industrial-sde/20261127T110709Z/',import.meta.url);
const read=async file=>JSON.parse(await readFile(new URL(file,root),'utf8'));
const records=await read('records.json'),provenance=await read('provenance.json');
const policy=JSON.parse(await readFile(new URL('../docs/briefs/industrial-classification-policy.json',import.meta.url),'utf8'));
const schemas=Object.fromEntries(await Promise.all(Object.keys(SOURCE_TABLES).map(async name=>[name,await read(`schemas/${name}.schema.json`)])));
function input(){return {release:provenance.release,retrievedAt:'2026-11-30T12:00:00.000Z',policy:structuredClone(policy),schemas:structuredClone(schemas),
  tables:Object.fromEntries(Object.keys(SOURCE_TABLES).map(name=>[name,{release:provenance.release,version:provenance.schemas[name].tableVersion,
    rows:Object.values(records).filter(value=>value.table===name).map(value=>structuredClone(value.record))}]))};}
const find=(value,table,id)=>value.tables[table].rows.find(row=>row[SOURCE_TABLES[table]]===id);
const normalize=value=>normalizeIndustrialSource(value);
const ship=(result,id)=>result.snapshot.tables.types.rows.find(row=>row.id===id);
const group=(result,id)=>result.snapshot.tables.groups.rows.find(row=>row.id===id);
const rifter=result=>buildIndustrialCatalog(result.snapshot).entries.find(row=>row.productTypeId===587);

test('official native records normalize to the complete Rifter recipe without bonuses or pricing',()=>{
  const source=input(),before=structuredClone(source),result=normalize(source),entry=rifter(result);
  assert.equal(entry.status,'recipe-ready');assert.equal(entry.baseSeconds,6000);assert.equal(entry.unitsPerRun,1);
  assert.deepEqual(entry.materials.map(m=>[m.typeId,m.quantity]),[[34,32000],[35,6000],[36,2500],[37,500]]);
  assert.deepEqual(entry.skills,[{typeId:3380,level:1}]);assert.equal(group(result,25).shipClass,'subcapital');
  assert.deepEqual(source,before);assert.equal(Object.keys(result.sourceTableVersions).length,9);
  assert.equal(Object.hasOwn(entry,'profit'),false);
});
test('source metadata distinguishes ordinary, faction, special, T2/T3 and capital examples',()=>{
  const result=normalize(input());
  for(const id of [587,32880])assert.equal(ship(result,id).variant,'standard');
  for(const id of [17812,17932,33151])assert.equal(ship(result,id).variant,'faction');
  for(const id of [47466,44996])assert.equal(ship(result,id).variant,'special');
  assert.equal(ship(result,11371).techLevel,2);assert.equal(ship(result,29990).techLevel,3);
  assert.equal(group(result,485).shipClass,'capital');assert.equal(ship(result,19720).variant,'standard');
  assert.equal(group(result,513).shipClass,'capital');assert.equal(ship(result,34328).variant,null,'missing explicit meta group stays unknown');
  assert.equal(ship(result,596).variant,null,'starter ship is not implicitly ordinary');
});
test('projections remain schema-valid and preserve the recipe absence contract',()=>{
  const source=input();for(const [name,table] of Object.entries(source.tables))table.rows=table.rows.map(row=>projectSource(name,row));
  assert.equal(rifter(normalize(source)).status,'recipe-ready');
  delete find(source,'blueprints',691).activities.manufacturing.skills;
  assert.ok(rifter(normalize(source)).issues.includes('missing_skills'));
  delete find(source,'blueprints',691).activities.manufacturing;
  assert.equal(normalize(source).snapshot.tables.blueprints.rows.find(row=>row.id===691).manufacturing,null);
});
test('unknown or unpublished publication is never upgraded to ready',()=>{
  const source=input();delete find(source,'types',587).published;
  assert.equal(ship(normalize(source),587).published,null);assert.equal(rifter(normalize(source)).status,'incomplete');
  find(source,'groups',25).published=false;
  assert.equal(ship(normalize(source),587).published,false);assert.equal(rifter(normalize(source)),undefined);
});
test('tech and meta conflicts fail closed without poisoning unrelated family classification',()=>{
  const source=input();find(source,'typeDogma',587).dogmaAttributes.push({attributeID:422,value:2});
  const result=normalize(source);assert.equal(ship(result,587).techLevel,null);assert.equal(ship(result,587).variant,null);
  assert.equal(group(result,25).shipClass,'subcapital');assert.equal(rifter(result).status,'incomplete');
  const meta=input();find(meta,'typeDogma',587).dogmaAttributes.push({attributeID:1692,value:4});
  assert.equal(ship(normalize(meta),587).variant,null);
});
test('missing sparse capital flags are not zero and contradictory flags invalidate the shared family',()=>{
  const source=input();assert.equal(group(normalize(source),513).shipClass,'capital');
  find(source,'typeDogma',587).dogmaAttributes.push({attributeID:1785,value:1});
  const result=normalize(source);assert.equal(group(result,25).shipClass,null);assert.equal(rifter(result).status,'incomplete');
  for(const value of [2,0.5]){
    const bad=input();find(bad,'typeDogma',587).dogmaAttributes.push({attributeID:1785,value});
    assert.equal(group(normalize(bad),25).shipClass,null);
  }
});
test('absent dogma on a manufacturing candidate never inherits healthy sibling metadata',()=>{
  const source=input();source.tables.typeDogma.rows=source.tables.typeDogma.rows.filter(row=>row.typeID!==587);
  assert.equal(group(normalize(source),25).shipClass,null);assert.equal(rifter(normalize(source)).status,'incomplete');
});
test('duplicate classification attributes never choose the last value by source order',()=>{
  const source=input();find(source,'typeDogma',587).dogmaAttributes.push({attributeID:422,value:2});
  const first=normalize(source);find(source,'typeDogma',587).dogmaAttributes.reverse();
  assert.deepEqual(normalize(source),first);
});
test('cycles, missing market parents and unreviewed market branches stay unknown',()=>{
  for(const parent of [64,2147483647]){
    const source=input();find(source,'marketGroups',64).parentGroupID=parent;
    assert.equal(ship(normalize(source),587).variant,null);
  }
  const source=input();find(source,'types',587).marketGroupID=1361;
  assert.equal(ship(normalize(source),587).variant,null,'all frigates is broader than the reviewed ordinary branch');
});
test('group version drift requires policy review and cannot silently classify a new release',()=>{
  const source=input();source.tables.groups.version='a'.repeat(64);
  const result=normalize(source);assert.equal(group(result,25).shipClass,null);assert.equal(ship(result,587).variant,null);
  assert.ok(result.diagnostics.some(row=>row.code==='unreviewed_groups_version'));
});
test('schema-invalid rows, duplicate keys, mixed generations and changed attribute definitions reject the generation',()=>{
  const invalid=input();find(invalid,'types',587).unexpected=true;
  assert.throws(()=>normalize(invalid),{code:'invalid_record'});
  const duplicate=input();duplicate.tables.types.rows.push(structuredClone(find(duplicate,'types',587)));
  assert.throws(()=>normalize(duplicate),{code:'duplicate_or_invalid_id'});
  const mixed=input();mixed.tables.groups.release='20261128T110709Z';assert.throws(()=>normalize(mixed),{code:'mixed_release'});
  const definition=input();find(definition,'dogmaUnits',137).name='Unreviewed';assert.throws(()=>normalize(definition),{code:'invalid_classification_metadata'});
});
test('native sentinel primary keys are diagnosed and omitted from the positive-ID shared contract',()=>{
  const source=input(),row=structuredClone(find(source,'types',587));row.typeID=0;source.tables.types.rows.push(row);
  const result=normalize(source);assert.equal(result.snapshot.tables.types.rows.some(row=>row.id===0),false);
  assert.ok(result.diagnostics.some(row=>row.code==='nonpositive_source_id'&&row.id===0));assert.equal(rifter(result).status,'recipe-ready');
});
test('reversing native table order preserves catalog and classification diagnostics',()=>{
  const source=input();find(source,'typeDogma',587).dogmaAttributes.push({attributeID:1785,value:1});
  const expected=normalize(source);for(const table of Object.values(source.tables))table.rows.reverse();
  assert.deepEqual(normalize(source),expected);
});
test('schema-valid invalid recipe references stay visible and source timestamps require ISO calendar dates',()=>{
  const source=input();find(source,'blueprints',691).activities.manufacturing.materials[0].typeID=0;
  const entry=rifter(normalize(source));assert.equal(entry.status,'incomplete');assert.equal(entry.materials.length,4);
  assert.ok(entry.materials.some(row=>row.typeId===null&&row.quantity===32000));
  for(const retrievedAt of ['Nov 30 2026 12:00 Z','2026-02-30T12:00:00Z'])assert.throws(()=>normalize({...input(),retrievedAt}),{code:'invalid_source'});
});
