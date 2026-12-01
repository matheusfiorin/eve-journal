import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createHash} from 'node:crypto';
import Ajv2020 from 'ajv/dist/2020.js';

// Official factual projections. Mutations below are negative test cases, not additional CCP responses.
const root=new URL('./fixtures/industrial-sde/20261127T110709Z/',import.meta.url);
const read=path=>readFile(new URL(path,root),'utf8');
const records=JSON.parse(await read('records.json')), provenance=JSON.parse(await read('provenance.json'));
const hash=bytes=>createHash('sha256').update(bytes).digest('hex');
const ajv=new Ajv2020({strict:true,allErrors:true,coerceTypes:false,useDefaults:false,removeAdditional:false});
ajv.addKeyword({keyword:'x-sde-key',schemaType:'string',valid:true});
ajv.addKeyword({keyword:'x-enum-varnames',schemaType:'array',metaSchema:{type:'array',items:{type:'string'}},valid:true});
ajv.addFormat('int32',{type:'number',validate:n=>Number.isInteger(n)&&n>=-2147483648&&n<=2147483647});
ajv.addFormat('double',{type:'number',validate:Number.isFinite});
const schemas={}, validators={};
for(const [table,source] of Object.entries(provenance.schemas)){
  schemas[table]=JSON.parse(await read(source.file));validators[table]=ajv.compile(schemas[table]);
}
const row=file=>structuredClone(records[file].record);

test('official schema bytes and selected records retain independently verifiable provenance',async()=>{
  assert.equal(provenance.release,'20261127T110709Z');
  assert.equal(provenance.esi.compatibilityDate,'2026-11-19');
  assert.match(provenance.manifestSha256,/^[a-f0-9]{64}$/);
  for(const [table,source] of Object.entries(provenance.schemas)){
    assert.equal(hash(await readFile(new URL(source.file,root))),source.sha256,table);
    assert.equal(source.url,`https://sde.evetech.net/blobs/${source.tableVersion}.schema.json`);
    assert.ok(source.requestedUrl.includes(`/tranquility/${provenance.release}/`));
  }
  assert.deepEqual(Object.keys(provenance.records).sort(),Object.keys(records).sort());
  for(const [file,{table,record}] of Object.entries(records)){
    const source=provenance.records[file];
    assert.equal(hash(JSON.stringify(record)),source.projectionSha256,file);
    assert.equal(source.tableVersion,provenance.schemas[table].tableVersion,file);
    assert.match(source.sourceSha256,/^[a-f0-9]{64}$/);
    if(source.sourceArtifact){
      const artifact=provenance.artifacts[source.sourceArtifact];
      assert.equal(source.sourceSha256,artifact.sha256);assert.equal(source.url,artifact.url);assert.equal(source.tableVersion,artifact.tableVersion);
      assert.equal(artifact.requestedUrl,`https://sde.evetech.net/tranquility/${provenance.release}/${table}.jsonl`);
      assert.ok(artifact.url===artifact.requestedUrl||artifact.url===`https://sde.evetech.net/blobs/${artifact.tableVersion}.jsonl`);
    }else assert.equal(source.url,`https://sde.evetech.net/tranquility/${provenance.release}/${table}/${record[schemas[table]['x-sde-key']]}.json`);
  }
});

test('all selected native records validate against their actual draft-2020-12 schemas without mutation',()=>{
  const keys={types:'typeID',groups:'groupID',categories:'categoryID',blueprints:'blueprintTypeID',metaGroups:'metaGroupID',
    marketGroups:'marketGroupID',dogmaAttributes:'attributeID',dogmaUnits:'unitID',shipTreeGroups:'groupID',typeDogma:'typeID'};
  for(const [table,schema] of Object.entries(schemas)){
    assert.equal(schema.$schema,'https://json-schema.org/draft/2020-12/schema');assert.equal(schema['x-sde-key'],keys[table]);
  }
  for(const [file,{table,record}] of Object.entries(records)){
    const before=JSON.stringify(record),valid=validators[table];
    assert.ok(valid(record),`${file}: ${JSON.stringify(valid.errors)}`);assert.equal(JSON.stringify(record),before);
  }
});

test('the observed Rifter recipe references close over native IDs, names, material quantities and skills',()=>{
  const ship=row('types-587.json'), blueprint=row('types-691.json'), recipe=row('blueprints-691.json');
  assert.equal(recipe.blueprintTypeID,blueprint.typeID);assert.equal(blueprint.groupID,105);
  assert.equal(ship.groupID,25);assert.equal(row('groups-25.json').categoryID,6);assert.equal(row('groups-105.json').categoryID,9);
  assert.equal(row('categories-6.json').name.en,'Ship');assert.equal(row('categories-9.json').name.en,'Blueprint');
  assert.deepEqual(recipe.activities.manufacturing.products,[{quantity:1,typeID:ship.typeID}]);
  assert.deepEqual(recipe.activities.manufacturing.materials.map(m=>[m.typeID,m.quantity]),[[34,32000],[35,6000],[36,2500],[37,500]]);
  assert.deepEqual(recipe.activities.manufacturing.skills,[{level:1,typeID:3380}]);
  for(const r of [...recipe.activities.manufacturing.materials,...recipe.activities.manufacturing.skills])assert.ok(row(`types-${r.typeID}.json`).name.en);
  assert.equal(recipe.activities.manufacturing.time,6000,'raw source scalar; this assertion does not establish its unit');
});

test('required native identifiers and English names reject missing fields and ZIP/internal key spellings',()=>{
  for(const key of ['_key','typeId','id']){
    const value=row('types-587.json');value[key]=value.typeID;delete value.typeID;assert.equal(validators.types(value),false);
  }
  for(const field of ['typeID','groupID','name']){
    const value=row('types-587.json');delete value[field];assert.equal(validators.types(value),false);
  }
  const value=row('types-587.json');value.name={fr:'Rifter'};assert.equal(validators.types(value),false);
});

test('source type changes and additional fields fail closed without coercion or field removal',()=>{
  const quantity=row('blueprints-691.json');quantity.activities.manufacturing.materials[0].quantity='32000';
  assert.equal(validators.blueprints(quantity),false);assert.equal(quantity.activities.manufacturing.materials[0].quantity,'32000');
  const extra=row('types-587.json');extra.unreviewedField=true;assert.equal(validators.types(extra),false);assert.equal(extra.unreviewedField,true);
  const large=row('types-587.json');large.typeID=2**31;assert.equal(validators.types(large),false);
  const nullable=row('types-587.json');nullable.published=null;assert.equal(validators.types(nullable),false);
});

test('optional source fields stay absent: schema validation supplies no publication, tech or recipe-list defaults',()=>{
  for(const field of ['published','techLevel']){
    const value=row('types-587.json');delete value[field];assert.ok(validators.types(value));assert.equal(Object.hasOwn(value,field),false);
  }
  for(const field of ['materials','products','skills']){
    const value=row('blueprints-691.json');delete value.activities.manufacturing[field];
    assert.ok(validators.blueprints(value));assert.equal(Object.hasOwn(value.activities.manufacturing,field),false);
  }
});

test('source manufacturing absence differs from null and from a missing required time',()=>{
  const absent=row('blueprints-691.json');delete absent.activities.manufacturing;assert.ok(validators.blueprints(absent));
  const nullable=row('blueprints-691.json');nullable.activities.manufacturing=null;assert.equal(validators.blueprints(nullable),false);
  const missing=row('blueprints-691.json');delete missing.activities.manufacturing.time;assert.equal(validators.blueprints(missing),false);
});

test('source integer constraints do not establish positive business quantities',()=>{
  for(const quantity of [0,-1]){
    const value=row('blueprints-691.json');value.activities.manufacturing.materials[0].quantity=quantity;
    assert.ok(validators.blueprints(value),'the catalog must independently reject nonpositive recipe quantities');
  }
});

test('native metadata does not directly supply variant or capital class and faction affiliation alone is insufficient',()=>{
  const ship=row('types-587.json');assert.equal(ship.techLevel,1);assert.equal(ship.metaGroupID,1);assert.equal(ship.factionID,500002);
  assert.equal(row('metaGroups-1.json').name.en,'Tech I');
  assert.equal(Object.hasOwn(schemas.types.properties,'variant'),false);assert.equal(Object.hasOwn(schemas.groups.properties,'shipClass'),false);
  const group=row('groups-5120.json');assert.equal(group.categoryID,6);assert.equal(group.name.en,'Command Carrier');
  assert.equal(Object.hasOwn(group,'shipClass'),false,'new/unreviewed groups cannot be defaulted to subcapital');
});

test('official technology and faction metadata agree across representative native type and dogma records',()=>{
  for(const [id,tech,meta] of [[587,1,1],[11371,2,2],[29990,3,14],[17812,1,4],[33151,1,4],[17932,1,4]]){
    const type=row(`types-${id}.json`),dogma=row(`typeDogma-${id}.json`).dogmaAttributes;
    assert.equal(type.techLevel,tech);assert.equal(type.metaGroupID,meta);
    assert.equal(dogma.find(a=>a.attributeID===422).value,tech);
    if(meta===4)assert.equal(dogma.find(a=>a.attributeID===1692).value,4);
  }
  assert.equal(row('metaGroups-2.json').name.en,'Tech II');assert.equal(row('metaGroups-14.json').name.en,'Tech III');
  assert.equal(row('metaGroups-4.json').name.en,'Faction');
});

test('special-edition ancestry is independent of technology and optional meta group',()=>{
  const market=row('marketGroups-1620.json');assert.equal(market.parentGroupID,1612);
  assert.equal(row('marketGroups-1612.json').parentGroupID,4);
  const praxis=row('types-47466.json'),marshal=row('types-44996.json');
  assert.equal(praxis.techLevel,1);assert.equal(Object.hasOwn(praxis,'metaGroupID'),false);
  assert.equal(marshal.techLevel,2);assert.equal(marshal.metaGroupID,2);
  assert.equal(praxis.marketGroupID,1620);assert.equal(marshal.marketGroupID,1620);
});

test('capital flags and capital-market ancestry cover combat and hauling examples without a ship-name rule',()=>{
  const attribute=row('dogmaAttributes-1785.json');
  assert.equal(attribute.name,'isCapitalSize');assert.equal(attribute.unitID,137);assert.equal(attribute.defaultValue,0);
  assert.equal(row('dogmaUnits-137.json').name,'Boolean');
  for(const id of [19720,20183,34328]){
    const dogma=row(`typeDogma-${id}.json`).dogmaAttributes;
    assert.equal(dogma.find(a=>a.attributeID===1785).value,1);
    let current=row(`types-${id}.json`).marketGroupID;const ancestry=[],seen=new Set();
    while(current!==undefined){assert.ok(!seen.has(current));seen.add(current);ancestry.push(current);current=row(`marketGroups-${current}.json`).parentGroupID;}
    assert.ok(ancestry.includes(1381));assert.equal(ancestry.at(-1),4);
  }
  assert.equal(Object.hasOwn(row('types-34328.json'),'metaGroupID'),false);
});

test('absence of a capital override remains absence and does not become a synthetic zero or publication guarantee',()=>{
  for(const id of [587,28606,32880,596]){
    const dogma=row(`typeDogma-${id}.json`),before=JSON.stringify(dogma);
    assert.equal(dogma.dogmaAttributes.some(a=>a.attributeID===1785),false);assert.ok(validators.typeDogma(dogma));
    assert.equal(JSON.stringify(dogma),before);
  }
  assert.equal(Object.hasOwn(row('types-28606.json'),'metaGroupID'),false);
  assert.equal(row('marketGroups-2335.json').parentGroupID,1382);
  assert.equal(row('marketGroups-1382.json').parentGroupID,4);
});

test('inventory groups and ship-tree groups have distinct ID namespaces',()=>{
  assert.equal(row('groups-25.json').name.en,'Frigate');
  assert.equal(row('shipTreeGroups-25.json').name.en,'Navy Battlecruiser');
  assert.equal(row('types-587.json').groupID,25);assert.equal(row('types-587.json').shipTreeGroupID,8);
  assert.equal(row('shipTreeGroups-8.json').name.en,'Frigate');
});

test('documentary enum names do not weaken source enum, numeric or required-array constraints',()=>{
  const attribute=row('dogmaAttributes-1785.json');attribute.dataType=14;assert.equal(validators.dogmaAttributes(attribute),false);
  const invalid=row('typeDogma-19720.json');invalid.dogmaAttributes.find(a=>a.attributeID===1785).value='1';
  assert.equal(validators.typeDogma(invalid),false);assert.equal(invalid.dogmaAttributes.find(a=>a.attributeID===1785).value,'1');
  const missing=row('typeDogma-587.json');delete missing.dogmaEffects;assert.equal(validators.typeDogma(missing),false);
});

test('numeric dogma schema validity does not establish Boolean flags or unambiguous attribute overrides',()=>{
  const invalidFlag=row('typeDogma-19720.json');invalidFlag.dogmaAttributes.find(a=>a.attributeID===1785).value=2;
  assert.ok(validators.typeDogma(invalidFlag),'the future mapper must reject a non-Boolean capital indicator');
  const duplicate=row('typeDogma-19720.json');duplicate.dogmaAttributes.push({attributeID:1785,value:0});
  assert.ok(validators.typeDogma(duplicate),'the schema does not prevent conflicting duplicate overrides');
});

test('the reviewed family registry has unique IDs backed by published native ship groups and the captured version',async()=>{
  const policy=JSON.parse(await readFile(new URL('../docs/briefs/industrial-classification-policy.json',import.meta.url),'utf8'));
  assert.equal(policy.source.reviewedRelease,provenance.release);
  assert.equal(policy.source.groupsVersion,provenance.schemas.groups.tableVersion);
  assert.equal(policy.source.groupsBodySha256,provenance.artifacts.groups.sha256);
  const ids=new Set();
  for(const entry of policy.reviewedGroups){
    assert.ok(!ids.has(entry.groupId),'ambiguous group policy');ids.add(entry.groupId);
    const native=row(`groups-${entry.groupId}.json`);assert.equal(native.categoryID,policy.categoryId);assert.equal(native.published,true);
    assert.equal(entry.sourceName,native.name.en,'review source naming changes rather than silently reusing the policy');
  }
  for(const id of [19720,20183,34328]){
    const type=row(`types-${id}.json`),group=policy.reviewedGroups.find(g=>g.groupId===type.groupID);
    assert.equal(group.shipClass,'capital');assert.equal(row(`typeDogma-${id}.json`).dogmaAttributes.find(a=>a.attributeID===1785).value,1);
  }
});
