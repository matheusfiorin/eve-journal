// Official specification and labelled observed samples. Constructed payloads are SYNTHETIC, not quotes.
import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createHash} from 'node:crypto';
import Ajv2020 from 'ajv/dist/2020.js';
import addFormats from 'ajv-formats';

const fixture=JSON.parse(await readFile(new URL('./fixtures/industrial-esi/2026-11-19/contracts.json',import.meta.url),'utf8'));
const sde=JSON.parse(await readFile(new URL('./fixtures/industrial-sde/20261127T110709Z/provenance.json',import.meta.url),'utf8'));
const observed=JSON.parse(await readFile(new URL('./fixtures/industrial-esi/2026-11-19/responses.json',import.meta.url),'utf8'));
const spec=fixture.projection, date='2026-11-19';
const paths=['/industry/systems','/industry/facilities','/markets/prices','/markets/{region_id}/orders','/markets/{region_id}/history'];
const operation=path=>spec.paths[path].get;
function expand(value,active=new Set()){
  if(!value||typeof value!=='object')return value;
  if(value.$ref){
    assert.equal(Object.keys(value).length,1,'review new reference siblings instead of dropping their constraints');
    assert.ok(value.$ref.startsWith('#/components/'));assert.ok(!active.has(value.$ref),'cyclic reference');
    const target=value.$ref.slice(2).split('/').reduce((node,key)=>node?.[key.replace(/~1/g,'/').replace(/~0/g,'~')],spec);
    assert.ok(target,`unresolved ${value.$ref}`);return expand(target,new Set([...active,value.$ref]));
  }
  if(Array.isArray(value))return value.map(item=>expand(item,active));
  return Object.fromEntries(Object.entries(value).map(([key,item])=>[key,expand(item,active)]));
}
const ajv=new Ajv2020({strict:true,allErrors:true,coerceTypes:false,useDefaults:false,removeAdditional:false});
addFormats(ajv,{mode:'full'});
const validators=Object.fromEntries(paths.map(path=>[path,ajv.compile(expand(operation(path).responses['200'].content['application/json'].schema))]));
const params=path=>[...(spec.paths[path].parameters??[]),...(operation(path).parameters??[])].map(p=>expand(p));
const order=()=>({order_id:1,type_id:587,location_id:2,system_id:3,volume_total:10,volume_remain:7,min_volume:1,
  price:1234.5,is_buy_order:true,duration:90,issued:'2026-11-28T00:00:00Z',range:'station'});

test('selected ESI operations retain their captured source identity and close every internal reference offline',()=>{
  assert.equal(fixture.source.sha256,sde.esi.sha256);assert.equal(fixture.source.url,sde.esi.url);
  assert.equal(fixture.source.compatibilityDate,date);assert.equal(spec.info.version,date);assert.equal(spec.openapi,'3.1.0');
  assert.equal(createHash('sha256').update(JSON.stringify(spec)).digest('hex'),fixture.projectionSha256);
  assert.deepEqual(Object.keys(spec.paths),paths);assert.deepEqual(spec.servers,[{url:'https://esi.evetech.net'}]);
  for(const path of paths){expand(spec.paths[path]);assert.deepEqual(operation(path).security??spec.security??[],[]);}
});

test('request compatibility is explicit and differs from a route last-change date',()=>{
  for(const path of paths){
    const header=params(path).find(p=>p.name==='X-Compatibility-Date');
    assert.equal(header.required,true);assert.deepEqual(header.schema.enum,[date]);
    assert.equal(operation(path)['x-compatibility-date'],'2020-01-01');
    const validate=ajv.compile(header.schema);assert.ok(validate(date));assert.equal(validate('2020-01-01'),false);
    assert.ok(params(path).some(p=>p.name==='X-Tenant'&&p.schema.default==='tranquility'));
  }
});

test('optional adjusted and average prices remain independent and absent without zero defaults',()=>{
  const validate=validators['/markets/prices'];
  for(const value of [[{type_id:34}],[{type_id:34,average_price:1.5}],[{type_id:34,adjusted_price:2.5}]]){
    const before=JSON.stringify(value);assert.ok(validate(value));assert.equal(JSON.stringify(value),before);
  }
  for(const invalid of [[{adjusted_price:1}],[{type_id:34,adjusted_price:'1'}],[{type_id:34,average_price:null}]])assert.equal(validate(invalid),false);
});

test('ESI additive response fields survive validation while known field type changes fail',()=>{
  const validate=validators['/markets/prices'],value=[{type_id:34,future_field:{unreviewed:true}}];
  const before=JSON.stringify(value);assert.ok(validate(value));assert.equal(JSON.stringify(value),before);
  value[0].type_id='34';assert.equal(validate(value),false);assert.equal(value[0].type_id,'34');
});

test('facility identifiers are required while a missing tax is distinct from an explicit received zero',()=>{
  const validate=validators['/industry/facilities'];
  const missing=[{facility_id:1,owner_id:2,type_id:3,solar_system_id:4,region_id:5}];
  assert.ok(validate(missing));assert.equal(Object.hasOwn(missing[0],'tax'),false);
  assert.ok(validate([{...missing[0],tax:0}]));assert.equal(validate([{...missing[0],tax:null}]),false);
  const invalid=structuredClone(missing);delete invalid[0].region_id;assert.equal(validate(invalid),false);
});

test('cost-index arrays permit empty, reordered and duplicate activities rather than guaranteeing a manufacturing index',()=>{
  const validate=validators['/industry/systems'],value=[{solar_system_id:1,cost_indices:[]}];
  assert.ok(validate(value));assert.deepEqual(value[0].cost_indices,[]);
  value[0].cost_indices=[{activity:'copying',cost_index:0.01},{activity:'manufacturing',cost_index:0.02}];
  assert.ok(validate(value));value[0].cost_indices.reverse();assert.ok(validate(value));
  value[0].cost_indices.push({activity:'manufacturing',cost_index:0.03});assert.ok(validate(value),'duplicate activity needs a separate domain check');
  value[0].cost_indices=[{activity:'future_activity',cost_index:0.02}];assert.equal(validate(value),false,'review newly introduced enum values');
  value[0].cost_indices=[{activity:'manufacturing',cost_index:'0.02'}];assert.equal(validate(value),false);
});

test('orders retain required depth and eligibility fields and validate real date-time and range formats',()=>{
  const validate=validators['/markets/{region_id}/orders'];assert.ok(validate([order()]));
  for(const field of ['min_volume','range','volume_remain','issued','is_buy_order']){
    const value=order();delete value[field];assert.equal(validate([value]),false,field);
  }
  for(const [field,value] of [['price','1234.5'],['is_buy_order','true'],['range',5],['range','unknown'],['issued','2026-02-30T12:00:00Z']]){
    const invalid={...order(),[field]:value};assert.equal(validate([invalid]),false,field);assert.equal(invalid[field],value);
  }
});

test('regional orders expose explicit query filters and one-based page metadata; other selected routes do not',()=>{
  const path='/markets/{region_id}/orders',parameters=params(path),page=parameters.find(p=>p.name==='page');
  const validate=ajv.compile(page.schema);assert.ok(validate(1));assert.equal(validate(0),false);assert.equal(validate('1'),false);
  const filter=parameters.find(p=>p.name==='order_type');assert.equal(filter.required,true);assert.equal(filter.schema.default,'all');
  assert.deepEqual(filter.schema.enum,['buy','sell','all']);assert.equal(parameters.find(p=>p.name==='type_id').required,undefined);
  const header=expand(operation(path).responses['200'].headers['X-Pages']);assert.equal(header.schema.type,'integer');
  for(const other of paths.filter(p=>p!==path))assert.equal(params(other).some(p=>p.name==='page'),false);
  assert.equal(params('/markets/{region_id}/history').find(p=>p.name==='type_id').required,true);
});

test('dated cache and token-budget metadata stay per operation, without inventing history TTL or unlimited routes',()=>{
  for(const path of ['/industry/systems','/industry/facilities','/markets/prices'])assert.equal(operation(path)['x-client-cache-ttl'],3600);
  assert.equal(operation('/markets/{region_id}/orders')['x-client-cache-ttl'],300);
  assert.equal(Object.hasOwn(operation('/markets/{region_id}/history'),'x-client-cache-ttl'),false);
  for(const path of ['/industry/systems','/industry/facilities'])assert.deepEqual(operation(path)['x-rate-limit'],{group:'industry','max-tokens':150,'window-size':'15m'});
  assert.deepEqual(operation('/markets/{region_id}/orders')['x-rate-limit'],{group:'market-order','max-tokens':12000,'window-size':'15m'});
  assert.equal(Object.hasOwn(operation('/markets/prices'),'x-rate-limit'),false);
  for(const path of paths){
    const headers=operation(path).responses['200'].headers;
    for(const name of ['Cache-Control','ETag','Last-Modified'])assert.equal(expand(headers[name]).schema.type,'string');
    assert.ok(params(path).some(p=>p.name==='If-None-Match'));
  }
});

test('historical statistics and native numeric validity do not establish safe IDs, positive quantities or financial readiness',()=>{
  const validate=validators['/markets/{region_id}/history'];
  const day={date:'2026-11-27',order_count:1,volume:10,highest:3,average:2,lowest:1};assert.ok(validate([day]));
  assert.equal(validate([{...day,date:'2026-02-30'}]),false);
  for(const field of ['order_count','volume','highest','average','lowest']){const value={...day};delete value[field];assert.equal(validate([value]),false);}
  const unsafe={...order(),order_id:2**53,volume_remain:-1};
  assert.ok(validators['/markets/{region_id}/orders']([unsafe]),'source schema has no safe-integer/positive-volume guarantee');
  assert.equal(Number.isSafeInteger(unsafe.order_id),false);
  assert.ok(validators['/industry/facilities']([{facility_id:1,owner_id:2,type_id:3,solar_system_id:4,region_id:5,tax:5}]),'source schema has no tax unit/range guarantee');
});

test('labelled observed ESI samples validate with exact record digests and actual request/response metadata',()=>{
  assert.equal(observed.compatibilityDate,date);assert.equal(observed.tenant,'tranquility');
  assert.equal(observed.bookCompleteness,'not-established');assert.equal(observed.regionIsDiagnosticExample,true);
  for(const resource of Object.values(observed.resources)){
    const url=new URL(resource.url),path=resource.path.replace('/10000002/','/{region_id}/');
    assert.equal(url.origin,'https://esi.evetech.net');assert.equal(url.searchParams.get('compatibility_date'),date);
    assert.equal(resource.status,200);assert.match(resource.sourceSha256,/^[a-f0-9]{64}$/);
    assert.ok(resource.sourceRows>=resource.samples.length&&resource.sourceBytes>0);
    // The actual response reports the operation's last-change date, not an echo of our request date.
    assert.equal(resource.headers['x-compatibility-date'],operation(path)['x-compatibility-date']);
    for(const sample of resource.samples){
      assert.ok(sample.index>=0&&sample.index<resource.sourceRows);
      assert.equal(createHash('sha256').update(JSON.stringify(sample.record)).digest('hex'),sample.recordSha256);
      const before=JSON.stringify(sample.record);assert.ok(validators[path]([sample.record]));assert.equal(JSON.stringify(sample.record),before);
    }
  }
});

test('observed tax omissions, filtered order pages and cache/rate headers remain distinct from business completeness',()=>{
  const facilities=observed.resources['industry-facilities'];assert.equal(facilities.observedTaxPresent,0);
  assert.equal(Object.hasOwn(facilities.samples[0].record,'tax'),false);
  const book=observed.resources['orders-first-page'];assert.equal(book.headers['x-pages'],'1');assert.equal(book.query.type_id,'34');
  assert.equal(book.query.order_type,'all');assert.ok(book.samples.some(s=>s.record.is_buy_order));assert.ok(book.samples.some(s=>!s.record.is_buy_order));
  for(const name of ['industry-systems','industry-facilities'])assert.equal(observed.resources[name].headers['x-ratelimit-group'],'industry');
  assert.ok(Object.hasOwn(observed.resources['reference-prices'].headers,'x-esi-error-limit-remain'));
  for(const [name,seconds] of [['industry-systems',3600],['industry-facilities',3600],['reference-prices',3600],['orders-first-page',300]]){
    const headers=observed.resources[name].headers;assert.equal(Date.parse(headers.expires)-Date.parse(headers['last-modified']),seconds*1000);
    assert.equal(headers['cache-control'],'public');assert.ok(headers.etag);
  }
  assert.ok(observed.resources['regional-history'].headers.expires,'observe a real expiry without inventing an OpenAPI TTL extension');
});
