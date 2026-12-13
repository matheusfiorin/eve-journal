import test from 'node:test';
import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import {readFile} from 'node:fs/promises';
import {generateKeyPairSync,sign,createHmac,createHash} from 'node:crypto';
import {signPipelineRequest} from '../worker/pipeline-auth.js';
import {handleRequest,scheduled,cleanup,DAILY_CRON,INGEST_TYPES,logger,encrypt,decrypt,retryAt,syncPilot,scheduledSync,sampleActivity,pipelineToken,HUB_REGIONS,SYNC_EVERY,SAMPLE_EVERY,ESI_COMPAT,ESI_FLOOR,STATIC_META,joinObjects,resetLive,syncCorp,CORP_EVERY,CORP_RESUME,CORP_RETRY,assetTree,ASSET_TTL,resetJwks,JOURNAL_CHANGES,EXTRAS,SYNC_LIMIT,UNREADABLE} from '../worker/index.js';
import {EXTRA_MAX} from '../model.js';
import {HUBS} from '../scripts/market-pipeline.mjs';
import {REQUESTED_SCOPES,SCOPES,SOCIAL_SCOPES,ASK_SOCIAL} from '../auth.js';
const sql=(await Promise.all(['0001_initial.sql','0002_wing_sharing.sql','0003_market.sql','0004_journal.sql','0005_journal_prefs.sql','0006_refresh_holds.sql','0007_market_docs.sql','0008_cleanup_indexes.sql','0009_alerts.sql','0010_share_alerts.sql','0011_mobile_codes.sql','0012_corp_assets.sql','0013_push_tokens.sql'].map(f=>readFile(new URL(`../worker/migrations/${f}`,import.meta.url),'utf8')))).join('\n');
const pair=generateKeyPairSync('rsa',{modulusLength:2048});
const jwk={...pair.publicKey.export({format:'jwk'}),kid:'worker-test',alg:'RS256',use:'sig'};
const id=2124810474,P=`pilot:${id}`;
function token(character=id,scopes=REQUESTED_SCOPES){
 const enc=value=>Buffer.from(JSON.stringify(value)).toString('base64url');
 const body=`${enc({alg:'RS256',kid:jwk.kid})}.${enc({iss:'https://login.eveonline.com',aud:['test-client','EVE Online'],azp:'test-client',sub:`CHARACTER:EVE:${character}`,name:'Fiofka',exp:Math.floor(Date.now()/1000)+1200,scp:scopes})}`;
 return `${body}.${sign('RSA-SHA256',Buffer.from(body),pair.privateKey).toString('base64url')}`;
}
// A D1 stand-in over SQLite: a fresh database with every migration, or the one given.
function database(db){
 if(!db){db=new DatabaseSync(':memory:');db.exec(sql);}
 return {raw:db,prepare(sql){return {bind(...values){const statement=db.prepare(sql);return {first:async()=>statement.get(...values)||null,all:async()=>({results:statement.all(...values)}),run:async()=>{if(/\bRETURNING\b/i.test(sql)){const results=statement.all(...values);return {results,meta:{changes:results.length}};}const r=statement.run(...values);return {results:[],meta:{changes:Number(r.changes)}};}};},first:async()=>db.prepare(sql).get()||null,all:async()=>({results:db.prepare(sql).all()})};},async batch(statements){db.exec('BEGIN');try{const result=await Promise.all(statements.map(s=>s.run()));db.exec('COMMIT');return result;}catch(e){db.exec('ROLLBACK');throw e;}}};
}
function setup(options={}){
 resetLive();
 const env={DB:database(),FRONTEND_URL:'https://matheusfiorin.github.io/eve-journal/',EVE_CLIENT_ID:'test-client',EVE_CLIENT_SECRET:'test-client-secret',TOKEN_ENCRYPTION_KEY:Buffer.alloc(32,4).toString('base64')};
 const calls=[];const fetchImpl=async(url,init={})=>{
  calls.push({url:String(url),init});const path=new URL(url).pathname;
  const json=(body,status=200)=>new Response(JSON.stringify(body),{status,headers:{'Content-Type':'application/json'}});
  if(path.endsWith('/oauth/token')){assert.match(init.headers.Authorization,/^Basic /);if(options.limited&&String(init.body).includes('grant_type=refresh_token'))return new Response('{}',{status:429,headers:{'Retry-After':String(options.limited)}});if(options.revoked&&String(init.body).includes('grant_type=refresh_token'))return json({error:'invalid_grant',error_description:'Invalid refresh token. Token missing/expired.'},400);return json({access_token:token(options.character||id,options.scopes||REQUESTED_SCOPES),refresh_token:'private-rotating-refresh-token'});}
  if(path.endsWith('/oauth/jwks'))return options.jwksDown?json({},503):json({keys:[jwk]});
  if(path.endsWith('/oauth/revoke'))return new Response(null,{status:200});
  // ESI's public hourly feeds: options.feeds = {kills, jumps, modified, expires, fail} (a feed missing is a 503).
  if(path==='/universe/system_kills/'||path==='/universe/system_jumps/'){
   const f=options.feeds||{},key=path.includes('kills')?'kills':'jumps',rows=f[key];
   if(f.fail===key)return new Response('{}',{status:429,headers:{'Retry-After':'600'}});
   if(!rows)return json({},503);
   const tag=`"${key}-${f.modified}"`,headers={'Content-Type':'application/json',ETag:tag,'Last-Modified':new Date(f.modified).toUTCString(),Expires:new Date(f.expires).toUTCString()};
   if(init.headers?.['If-None-Match']===tag)return new Response(null,{status:304,headers});
   return new Response(JSON.stringify(rows),{headers});
  }
  // Public ESI routes the sync reads without a token: a killmail and the name lookup alerts use.
  if(/^\/killmails\/\d+\/\w+\/$/.test(path)){const kid=Number(path.split('/')[2]);return json(options.killmail?.(kid)||{killmail_id:kid,killmail_time:new Date(Date.now()-kid*60000).toISOString(),solar_system_id:30000142,victim:{ship_type_id:605,character_id:kid%2?id:99},attackers:[{final_blow:true,corporation_id:1000044},{corporation_id:5}]});}
  if(new URL(url).hostname==='discord.com'){if(options.webhookStatus>=400)return new Response('{}',{status:options.webhookStatus});(options.posts||=[]).push(JSON.parse(init.body));return new Response(null,{status:204});}
  if(path==='/universe/names/')return json(JSON.parse(init.body).map(i=>({id:i,name:options.typeNames?.[i]||`Type ${i}`,category:'inventory_type'})));
  // ESI's public character route (the sync reads the corporation id from it); options.corp is the id, none by default.
  if(/^\/characters\/\d+\/$/.test(path))return json({name:'Pilot',...(options.corp?{corporation_id:options.corp}:{})});
  assert.match(init.headers.Authorization,/^Bearer /);
  const res=await character(url,path,init);
  // options.cache = {ttl(path) -> ms until Expires, unchanged: answer 304 to a matching ETag}; options.limitPath answers
  // that path with a 429; options.remaining sets X-Ratelimit-Remaining on every answer.
  const headers=new Headers(res.headers);
  if(options.remaining!==undefined)headers.set('X-Ratelimit-Remaining',String(options.remaining));
  if(options.limitPath&&path.endsWith(options.limitPath))return new Response('{}',{status:429,headers:{'Retry-After':'120'}});
  if(!options.cache)return new Response(res.body,{status:res.status,headers});
  const tag=`"${path}"`;headers.set('ETag',tag);headers.set('Expires',new Date(Date.now()+options.cache.ttl(path)).toUTCString());headers.set('Last-Modified','Fri, 13 Nov 2026 10:00:00 GMT');
  if(options.cache.unchanged&&!options.cache.changed?.test(path)&&init.headers?.['If-None-Match']===tag)return new Response(null,{status:304,headers});
  return new Response(res.body,{status:res.status,headers});
 };
 const character=async(url,path)=>{
  const json=(body,status=200)=>new Response(JSON.stringify(body),{status,headers:{'Content-Type':'application/json'}});
  // Corporation routes: options.corpData = {starbases:[...], fuels:{id:[...]}, structures, wallets, divisions, members, jobs, customs, assets, pages};
  // options.deny lists sections ESI answers 403 (no in-game role); options.starbases404 answers the starbase list 404.
  const cm=path.match(/^\/corporations\/(\d+)\/(.*)$/);
  if(cm){
   const d=options.corpData||{},key={'starbases/':'starbases','structures/':'structures','wallets/':'wallets','divisions/':'divisions','members/':'members','industry/jobs/':'jobs','customs_offices/':'customs','assets/':'assets'}[cm[2]]||(cm[2].startsWith('starbases/')?'starbases':null);
   if(!key)throw new Error(`Unexpected corporation request ${path}`);
   if(options.deny?.includes(key))return json({error:'Character does not have required role(s)'},403);
   if(key==='starbases'&&cm[2]!=='starbases/'){const sid=Number(cm[2].split('/')[1]);return json({state:d.starbases.find(t=>t.starbase_id===sid)?.state||'online',fuels:d.fuels?.[sid]||[]});}
   if(key==='starbases'&&options.starbases404)return json({error:'gone'},404);
   const page=Number(new URL(url).searchParams.get('page')||1),paged=d.pages?.[key]>1;
   return new Response(JSON.stringify(paged?d[key]?.[page-1]??[]:d[key]??[]),{headers:{'Content-Type':'application/json','X-Pages':String(d.pages?.[key]||1)}});
  }
  if(path.endsWith('/skills/'))return json({total_sp:125000,unallocated_sp:5000,skills:[{skill_id:3300,trained_skill_level:4,active_skill_level:4}]});
  if(path.endsWith('/skillqueue/'))return json([{queue_position:0,skill_id:3300,finished_level:5,start_date:new Date(Date.now()-3600000).toISOString(),finish_date:new Date(Date.now()+3600000).toISOString()}]);
  if(path.endsWith('/wallet/'))return options.walletFail?json({},503):json(12345678.25);
  if(path.endsWith('/online/'))return options.onlineFail?json({},403):json({online:true,last_login:'2026-11-20T10:00:00Z',last_logout:'2026-11-20T08:00:00Z',logins:5});
  if(path.endsWith('/ship/'))return json({ship_type_id:605,ship_name:'Private ship name',ship_item_id:1001});
  if(path.endsWith('/location/'))return json({solar_system_id:30000142,...(options.dock?{station_id:options.dock}:{})});
  if(path.endsWith('/industry/jobs/'))return json(options.jobs||[]);
  if(path.endsWith('/wallet/journal/'))return json(Array.from({length:120},(_,i)=>({id:i,date:'2026-10-30T00:00:00Z',ref_type:'bounty_prizes',amount:1000+i,balance:5})));
  if(path.endsWith('/wallet/transactions/'))return json([{transaction_id:1,date:'2026-10-30T00:00:00Z',type_id:34,quantity:10,unit_price:5,is_buy:true,location_id:60003760}]);
  if(path.endsWith('/attributes/'))return json({charisma:19,intelligence:20,memory:20,perception:20,willpower:20,bonus_remaps:2});
  if(path.endsWith('/clones/'))return json({home_location:{location_id:60003760,location_type:'station'},jump_clones:[]});
  if(path.endsWith('/implants/'))return json([9899]);
  if(path.endsWith('/mining/'))return json([{date:'2026-11-01',solar_system_id:30000142,type_id:1230,quantity:100}]);
  if(path.endsWith('/assets/')&&options.assetRows){const page=Number(new URL(url).searchParams.get('page')||1);return new Response(JSON.stringify(options.assetRows[page-1]||[]),{headers:{'Content-Type':'application/json','X-Pages':String(options.assetPages||options.assetRows.length),'Last-Modified':'Fri, 13 Nov 2026 10:00:00 GMT'}});}
  if(path.endsWith('/assets/')){const page=Number(new URL(url).searchParams.get('page')||1);const rows=page===1?[{type_id:34,quantity:1000,location_id:1},{type_id:34,quantity:500,location_id:2},{type_id:605,quantity:1,location_id:1},{type_id:999,quantity:1,location_id:1,is_blueprint_copy:true},...(options.fit||[]),...(options.hangar||[])]:[{type_id:35,quantity:7,location_id:3}];return new Response(JSON.stringify(rows),{headers:{'Content-Type':'application/json','X-Pages':String(options.assetPages||2)}});}
  if(path.endsWith('/orders/history/'))return json(options.history||[]);
  if(path.endsWith('/orders/'))return json(options.orders||[]);
  if(path.endsWith('/contracts/'))return json(options.contracts||[]);
  if(/\/contracts\/\d+\/items\/$/.test(path))return options.contractItems?json(options.contractItems,options.contractItemsStatus||200):json({error:'none'},404);
  if(path.endsWith('/killmails/recent/'))return json(options.kills||[]);
  if(path.endsWith('/blueprints/'))return json(options.blueprints||[]);
  if(/\/planets\/\d+\/$/.test(path))return json(options.planetPins||{links:[],pins:[{pin_id:1,extractor_details:{product_type_id:2268,heads:[{head_id:1}]},expiry_time:'2026-12-01T00:00:00Z'},{pin_id:2,factory_details:{schematic_id:121}},{pin_id:3,contents:[{type_id:2268,amount:300}]}],routes:[]});
  if(path.endsWith('/planets/'))return json(options.planets||[]);
  if(path.endsWith('/standings/'))return json(options.standings||[]);
  // EVE mail: options.mails (headers), options.mailLabels, options.mailLists, options.mailBody(id) (null for a 404).
  if(path.endsWith('/mail/labels/'))return options.mailLabelsFail?json({},503):json(options.mailLabels||{labels:[],total_unread_count:0});
  if(path.endsWith('/mail/lists/'))return json(options.mailLists||[]);
  if(/\/mail\/\d+\/$/.test(path)){const body=options.mailBody?.(Number(path.split('/').at(-2)));return body?json(body):json({error:'Mail not found'},404);}
  if(path.endsWith('/mail/'))return json(options.mails||[]);
  // Contacts: options.contacts, options.contactLabels (options.contactLabelsFail answers 503).
  if(path.endsWith('/contacts/labels/'))return options.contactLabelsFail?json({},503):json(options.contactLabels||[]);
  if(path.endsWith('/contacts/'))return json(options.contacts||[]);
  // Calendar: options.calendar (the list), options.event(id) (a detail, or undefined for a 404; options.eventFail answers 503).
  if(/\/calendar\/\d+\/$/.test(path)){if(options.eventFail)return json({},503);const d=options.event?.(Number(path.split('/').at(-2)));return d?json(d):json({error:'Event not found'},404);}
  if(path.endsWith('/calendar/'))return json(options.calendar||[]);
  if(path.endsWith('/ui/autopilot/waypoint/'))return new Response(null,{status:options.gameOffline?404:204});
  throw new Error(`Unexpected request ${path}`);
 };
 const request=(path,init={})=>handleRequest(new Request(`https://api.example${path}`,init),env,{},fetchImpl);
 return {env,calls,request,fetchImpl};
}
// The hourly kills sample is not due, so a cron run goes to a pilot sync (see the sampling tests for the other case).
const sampled=(app,turns=0)=>app.env.DB.raw.prepare("INSERT INTO market_docs (name, data, updated_at, expires_at, turns) VALUES ('activity', '{}', ?, ?, ?) ON CONFLICT(name) DO UPDATE SET expires_at = excluded.expires_at, turns = excluded.turns").run(Date.now(),Date.now()+3600000,turns);
async function consent(app,{wing=true,wing3=false,alerts=false,character=id,mobile=null}={}){
 const page=await app.request(`/auth/start?pilot=${character}${mobile?`&client=android&challenge=${mobile}`:''}`);assert.equal(page.status,200);
 const body=await page.text(),csrf=body.match(/name="csrf" value="([^"]+)"/)[1];
 const start=await app.request('/auth/start',{method:'POST',headers:{Origin:'https://api.example',Cookie:page.headers.get('Set-Cookie').split(';')[0]},body:new URLSearchParams({pilot:String(character),csrf,share:'yes',...(wing?{wing:'yes'}:{}),...(wing3?{wing3:'yes'}:{}),...(alerts?{alerts:'yes'}:{}),...(mobile?{client:body.match(/name="client" value="([^"]+)"/)[1],challenge:body.match(/name="challenge" value="([^"]+)"/)[1]}:{})})});
 assert.equal(start.status,303);const login=new URL(start.headers.get('Location'));
 return {state:login.searchParams.get('state'),cookie:start.headers.get('Set-Cookie').split(';')[0],login};
}
async function connect(app,options){
 const pending=await consent(app,options);const callback=await app.request(`/auth/callback?code=test-code&state=${pending.state}`,{headers:{Cookie:pending.cookie}});
 return {callback,pending,bearer:callback.status===303?new URLSearchParams(new URL(callback.headers.get('Location')).hash.slice(1)).get('backend_session'):null};
}
test('health verifies database and required backend secrets',async()=>{
 const app=setup();assert.equal((await app.request('/health')).status,200);delete app.env.EVE_CLIENT_SECRET;assert.equal((await app.request('/health')).status,503);
});
test('OAuth start presents explicit public-sharing consent and requires CSRF',async()=>{
 const app=setup();const page=await app.request(`/auth/start?pilot=${id}`);assert.match(await page.text(),/visible on the public/);assert.match(page.headers.get('Content-Security-Policy'),/form-action 'self' https:\/\/login.eveonline.com/);
 const denied=await app.request('/auth/start',{method:'POST',headers:{Origin:'https://api.example'},body:new URLSearchParams({pilot:String(id),share:'yes'})});assert.equal(denied.status,403);
 const valid=await consent(app);assert.equal(valid.login.searchParams.get('code_challenge_method'),'S256');assert.equal(valid.login.searchParams.get('redirect_uri'),'https://api.example/auth/callback');
});
test('unknown pilots cannot enroll and arbitrary redirect parameters are ignored',async()=>{
 const app=setup();assert.equal((await app.request('/auth/start?pilot=999&redirect=https://evil.example')).status,403);
});
test('callback stores encrypted credentials, hashes the session and exposes only an opaque fragment token',async()=>{
 const app=setup();const {callback,bearer}=await connect(app);assert.equal(callback.status,303);assert.equal(bearer.length,43);
 const row=app.env.DB.raw.prepare('SELECT * FROM pilots').get();assert.ok(!row.credentials.includes('private-rotating-refresh-token'));assert.ok(!row.credentials.includes('eyJ'));
 assert.equal((await decrypt(row.credentials,app.env.TOKEN_ENCRYPTION_KEY,P)).refreshToken,'private-rotating-refresh-token');
 const saved=app.env.DB.raw.prepare('SELECT * FROM sessions').get();assert.notEqual(saved.token_hash,bearer);assert.equal(saved.token_hash.length,43);
 const payload=await(await app.request('/api/session',{headers:{Authorization:`Bearer ${bearer}`}})).json();assert.equal(payload.characterId,id);assert.equal(payload.operations.wallet.value,12345678.25);assert.ok(!JSON.stringify(payload).includes('private-rotating-refresh-token'));
});
test('public snapshots whitelist skills and queue and exclude private operations and credentials',async()=>{
 const app=setup();await connect(app);const publicData=await(await app.request('/api/public/pilots')).json();assert.equal(publicData.pilots[0].skills.total_sp,125000);
 const text=JSON.stringify(publicData);for(const secret of ['12345678.25','Private ship name','refreshToken','accessToken','operations','unallocated_sp'])assert.ok(!text.includes(secret));
});
test('state is bound to the browser cookie and callback cannot be replayed',async()=>{
 const app=setup();const pending=await consent(app);const path=`/auth/callback?code=test&state=${pending.state}`;
 assert.equal((await app.request(path)).status,403);assert.equal((await app.request(path,{headers:{Cookie:pending.cookie}})).status,303);assert.equal((await app.request(path,{headers:{Cookie:pending.cookie}})).status,403);
});
test('wrong-character consent never creates enrollment or session',async()=>{
 const app=setup({character:2124815118});const {callback}=await connect(app);assert.equal(callback.status,403);assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM pilots').get().n,0);
});
test('missing or expired session cannot access private snapshots',async()=>{
 const app=setup();assert.equal((await app.request('/api/session')).status,401);const {bearer}=await connect(app);app.env.DB.raw.exec('UPDATE sessions SET expires_at = 0');assert.equal((await app.request('/api/session',{headers:{Authorization:`Bearer ${bearer}`}})).status,401);
});
test('CORS permits the Pages origin and refuses unrelated origins',async()=>{
 const app=setup();const allowed=await app.request('/api/public/pilots',{headers:{Origin:'https://matheusfiorin.github.io'}});assert.equal(allowed.headers.get('Access-Control-Allow-Origin'),'https://matheusfiorin.github.io');
 const refused=await app.request('/api/public/pilots',{headers:{Origin:'https://evil.example'}});assert.equal(refused.status,403);assert.equal(refused.headers.get('Access-Control-Allow-Origin'),null);
});
test('optional permission failure does not destroy the training snapshot',async()=>{
 const app=setup({walletFail:true});await connect(app);const row=app.env.DB.raw.prepare('SELECT snapshot FROM pilots').get();const snap=JSON.parse(row.snapshot);assert.equal(snap.skills.total_sp,125000);assert.match(snap.operations.wallet.error,/temporarily unavailable/);assert.equal(snap.operations.ship.value.ship_type_id,605);
});
test('training-only consent does not fetch optional private endpoints',async()=>{
 const app=setup({scopes:SCOPES});await connect(app);assert.ok(!app.calls.some(call=>/\/(wallet|location|ship|industry\/jobs|clones|implants|assets|mining|orders|contracts|killmails|blueprints|planets|standings)\//.test(call.url)));
});
test('expired access token refreshes and persists encrypted rotation before ESI sync',async()=>{
 const app=setup();await connect(app);const row=app.env.DB.raw.prepare('SELECT * FROM pilots').get();const c=await decrypt(row.credentials,app.env.TOKEN_ENCRYPTION_KEY,P);c.expires=0;c.refreshToken='old-refresh';app.env.DB.raw.prepare('UPDATE pilots SET credentials = ?, updated_at = 0').run(await encrypt(c,app.env.TOKEN_ENCRYPTION_KEY,P));
 const synced=await syncPilot(id,app.env,app.fetchImpl,{force:true});assert.equal(synced.last_error,null);assert.equal((await decrypt(synced.credentials,app.env.TOKEN_ENCRYPTION_KEY,P)).refreshToken,'private-rotating-refresh-token');assert.ok(app.calls.some(call=>call.url.includes('/oauth/token')&&String(call.init.body).includes('grant_type=refresh_token')));
});
test('a failed key check after a refresh keeps the rotated refresh token, so the next sync recovers without a reconnect',async()=>{
 const options={},app=setup(options);await connect(app);
 const expire=async()=>{const row=app.env.DB.raw.prepare('SELECT * FROM pilots').get();const c=await decrypt(row.credentials,app.env.TOKEN_ENCRYPTION_KEY,P);c.expires=0;c.refreshToken='old-refresh';app.env.DB.raw.prepare('UPDATE pilots SET credentials = ?, updated_at = 0').run(await encrypt(c,app.env.TOKEN_ENCRYPTION_KEY,P));};
 await expire();resetJwks();options.jwksDown=true;
 const failed=await syncPilot(id,app.env,app.fetchImpl,{force:true});assert.match(failed.last_error,/temporarily unavailable/);
 const stored=await decrypt(app.env.DB.raw.prepare('SELECT credentials FROM pilots').get().credentials,app.env.TOKEN_ENCRYPTION_KEY,P);
 assert.equal(stored.refreshToken,'private-rotating-refresh-token','EVE already rotated the token, so the new one must be kept');assert.equal(stored.expires,0,'and the next sync refreshes again');
 options.jwksDown=false;const recovered=await syncPilot(id,app.env,app.fetchImpl,{force:true});assert.equal(recovered.last_error,null);
 // The keys are cached: another refresh within the hour doesn't fetch them again.
 const jwksCalls=()=>app.calls.filter(c=>c.url.endsWith('/oauth/jwks')).length,before=jwksCalls();await expire();await syncPilot(id,app.env,app.fetchImpl,{force:true});assert.equal(jwksCalls(),before);
});
test('a revoked refresh token asks the pilot to reconnect instead of blaming EVE',async()=>{
 const app=setup({revoked:true});const {bearer}=await connect(app);const row=app.env.DB.raw.prepare('SELECT * FROM pilots').get();const c=await decrypt(row.credentials,app.env.TOKEN_ENCRYPTION_KEY,P);c.expires=0;app.env.DB.raw.prepare('UPDATE pilots SET credentials = ?, updated_at = 0').run(await encrypt(c,app.env.TOKEN_ENCRYPTION_KEY,P));
 const synced=await syncPilot(id,app.env,app.fetchImpl,{force:true});assert.match(synced.last_error,/authorization expired or was revoked.*Reconnect/);
 const payload=await(await app.request('/api/session',{headers:{Authorization:`Bearer ${bearer}`}})).json();assert.match(payload.lastError,/Reconnect/);
});
test('disconnect removes enrollment, all sessions and public snapshot and requests EVE revocation',async()=>{
 const app=setup();const {bearer}=await connect(app);const disconnected=await app.request('/api/disconnect',{method:'POST',headers:{Authorization:`Bearer ${bearer}`}});assert.equal(disconnected.status,200);assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM pilots').get().n,0);assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM sessions').get().n,0);assert.ok(app.calls.some(call=>call.url.endsWith('/oauth/revoke')));assert.deepEqual((await(await app.request('/api/public/pilots')).json()).pilots,[]);
});
test('the 5 minute scheduler does not duplicate recent syncs',async()=>{
 const app=setup();await connect(app);sampled(app);const before=app.calls.length;await scheduledSync(app.env,app.fetchImpl);assert.equal(app.calls.length,before);
});
test('encryption rejects altered ciphertext and uses a fresh IV',async()=>{
 const secret=Buffer.alloc(32,9).toString('base64');const a=await encrypt({token:'private'},secret,P),b=await encrypt({token:'private'},secret,P);assert.notEqual(a,b);assert.deepEqual(await decrypt(a,secret,P),{token:'private'});const changed=JSON.parse(a);changed.data=(changed.data[0]==='A'?'B':'A')+changed.data.slice(1);await assert.rejects(decrypt(JSON.stringify(changed),secret,P));
});
// What encrypt() wrote before blobs were bound to their row: v:1, no additional data.
async function legacy(value,secret){
 const key=await crypto.subtle.importKey('raw',Buffer.from(secret,'base64'),'AES-GCM',false,['encrypt']),iv=crypto.getRandomValues(new Uint8Array(12));
 const data=await crypto.subtle.encrypt({name:'AES-GCM',iv},key,new TextEncoder().encode(JSON.stringify(value)));
 return JSON.stringify({v:1,iv:Buffer.from(iv).toString('base64url'),data:Buffer.from(data).toString('base64url')});
}
async function expireCredentials(app,write=c=>encrypt(c,app.env.TOKEN_ENCRYPTION_KEY,P)){
 const c=await decrypt(app.env.DB.raw.prepare('SELECT credentials FROM pilots WHERE character_id = ?').get(id).credentials,app.env.TOKEN_ENCRYPTION_KEY,P);c.expires=0;
 app.env.DB.raw.prepare('UPDATE pilots SET credentials = ?, updated_at = 0 WHERE character_id = ?').run(await write(c),id);
}
test('a blob is bound to its row: v:2 decrypts only with the same context, v:1 still decrypts without one',async()=>{
 const secret=Buffer.alloc(32,9).toString('base64'),v2=await encrypt({token:'private'},secret,'pilot:1');
 assert.equal(JSON.parse(v2).v,2);await assert.rejects(decrypt(v2,secret,'pilot:2'));await assert.rejects(decrypt(v2,secret),/could not be read/);
 await assert.rejects(encrypt({token:'private'},secret),/needs a context/,'every new write names its row');
 const v1=await legacy({token:'old'},secret);assert.deepEqual(await decrypt(v1,secret,'pilot:1'),{token:'old'});assert.deepEqual(await decrypt(v1,secret),{token:'old'});
});
test('v:1 credentials keep working and are rewritten as v:2 on the next refresh; credentials moved to another pilot do not decrypt',async()=>{
 const app=setup();await connect(app);const key=app.env.TOKEN_ENCRYPTION_KEY;
 assert.equal(JSON.parse(app.env.DB.raw.prepare('SELECT credentials FROM pilots').get().credentials).v,2,'the callback writes v:2');
 await expireCredentials(app,c=>legacy(c,key));
 const synced=await syncPilot(id,app.env,app.fetchImpl,{force:true});assert.equal(synced.last_error,null);
 assert.equal(JSON.parse(synced.credentials).v,2);assert.equal((await decrypt(synced.credentials,key,P)).refreshToken,'private-rotating-refresh-token');
 // Someone with write access to the table copies Fiofka's grant into Decxus's row.
 app.env.DB.raw.prepare("INSERT INTO pilots (character_id, name, credentials, share_training) SELECT 2124815118, 'Decxus', credentials, 1 FROM pilots WHERE character_id = ?").run(id);
 const before=app.calls.length,moved=await syncPilot(2124815118,app.env,app.fetchImpl,{force:true});
 assert.equal(moved.last_error,UNREADABLE,'the pilot is told to connect again');assert.equal(app.calls.length,before,'no EVE call is made with it');
});
test('after the encryption key is replaced, a sync and a private read both say to connect again, and connecting again fixes it',async()=>{
 const app=setup(),{bearer}=await connect(app);
 app.env.TOKEN_ENCRYPTION_KEY=Buffer.alloc(32,9).toString('base64');
 const before=app.calls.length,failed=await syncPilot(id,app.env,app.fetchImpl,{force:true});
 assert.equal(failed.last_error,UNREADABLE);assert.equal(app.calls.length,before,'no EVE call is made');
 const res=await app.request('/api/live',{headers:{Authorization:`Bearer ${bearer}`}});
 assert.equal(res.status,502);assert.match((await res.json()).error,/Connect this pilot again/);
 await connect(app);assert.equal((await syncPilot(id,app.env,app.fetchImpl,{force:true})).last_error,null,'a new login is stored with the new key');
});
test('journal records are bound to kind and id; v:1 rows are still served and become v:2 when next written',async()=>{
 const {app,a,call}=await wingRouteApp(),key=app.env.TOKEN_ENCRYPTION_KEY;
 await call(a,'POST',{changes:[{kind:'entry',id:'e1',base:0,record:entry}]});
 const stored=app.env.DB.raw.prepare("SELECT data FROM journal WHERE id = 'e1'").get().data;
 assert.deepEqual(await decrypt(stored,key,'entry:e1'),entry);await assert.rejects(decrypt(stored,key,'entry:e2'));await assert.rejects(decrypt(stored,key,'goal:e1'));
 app.env.DB.raw.prepare("INSERT INTO journal (kind, id, owner, data, rev, updated_at, updated_by) VALUES ('goal', 'g1', 0, ?, 7, 0, ?)").run(await legacy(goal,key),id);
 const pulled=await call(a,'GET',null,'?since=1');assert.deepEqual(pulled.body.records.map(r=>[r.id,r.record]),[['g1',goal]]);
 await call(a,'POST',{changes:[{kind:'goal',id:'g1',base:7,record:{...goal,done:true}}]});
 const upgraded=app.env.DB.raw.prepare("SELECT data FROM journal WHERE id = 'g1'").get().data;assert.equal(JSON.parse(upgraded).v,2);assert.equal((await decrypt(upgraded,key,'goal:g1')).done,true);
});
test('after EVE refuses the refresh token, syncs stop asking EVE until the pilot reconnects',async()=>{
 const options={revoked:true},app=setup(options);await connect(app);await expireCredentials(app);sampled(app);
 const tokenCalls=()=>app.calls.filter(c=>c.url.endsWith('/oauth/token')).length,before=tokenCalls();
 const failed=await syncPilot(id,app.env,app.fetchImpl,{force:true});assert.match(failed.last_error,/revoked.*Reconnect/);assert.ok(failed.grant_revoked_at>0);assert.equal(tokenCalls(),before+1);
 const again=await syncPilot(id,app.env,app.fetchImpl,{force:true});assert.match(again.last_error,/revoked.*Reconnect/);assert.equal(tokenCalls(),before+1,'a request does not try again');
 const calls=app.calls.length;await scheduledSync(app.env,app.fetchImpl,0);assert.equal(app.calls.length,calls,'nor does the cron: the pilot gets no turn');
 options.revoked=false;await connect(app);
 const back=app.env.DB.raw.prepare('SELECT grant_revoked_at, last_error FROM pilots').get();assert.equal(back.grant_revoked_at,null);assert.equal(back.last_error,null);
 await expireCredentials(app);assert.equal((await syncPilot(id,app.env,app.fetchImpl,{force:true})).last_error,null);assert.equal(tokenCalls(),before+3,'the callback and the refresh after it');
});
test('a 429 from EVE login holds refreshes until Retry-After has passed',async()=>{
 const options={limited:120},app=setup(options);await connect(app);await expireCredentials(app);
 const tokenCalls=()=>app.calls.filter(c=>c.url.endsWith('/oauth/token')).length,before=tokenCalls();
 const started=Date.now(),limited=await syncPilot(id,app.env,app.fetchImpl,{force:true});
 assert.match(limited.last_error,/rate limit/);assert.ok(limited.refresh_after>=started+120000&&limited.refresh_after<=Date.now()+120000);
 await syncPilot(id,app.env,app.fetchImpl,{force:true});assert.equal(tokenCalls(),before+1,'held');
 options.limited=0;app.env.DB.raw.prepare('UPDATE pilots SET refresh_after = ?').run(Date.now()-1);
 assert.equal((await syncPilot(id,app.env,app.fetchImpl,{force:true})).last_error,null);assert.equal(tokenCalls(),before+2);
 assert.equal(retryAt('30',1000),31000);assert.equal(retryAt(new Date(61000).toUTCString(),1000),61000);assert.equal(retryAt('86400',0),3600000,'at most an hour');
 for(const bad of [null,'','soon','-5'])assert.equal(retryAt(bad,1000),0);
});
test('a browser can end the one session it holds, leaving the pilot’s other devices signed in',async()=>{
 const app=setup();const phone=(await connect(app)).bearer,laptop=(await connect(app)).bearer;
 const revoke=auth=>app.request('/api/session/revoke',{method:'POST',headers:{Origin:'https://matheusfiorin.github.io',...(auth?{Authorization:`Bearer ${auth}`}:{})}});
 const ended=await revoke(phone);assert.equal(ended.status,200);assert.deepEqual(await ended.json(),{revoked:true});assert.equal(ended.headers.get('Access-Control-Allow-Origin'),'https://matheusfiorin.github.io');
 assert.equal((await app.request('/api/session',{headers:{Authorization:`Bearer ${phone}`}})).status,401);
 assert.equal((await app.request('/api/session',{headers:{Authorization:`Bearer ${laptop}`}})).status,200);
 assert.deepEqual(await(await revoke(phone)).json(),{revoked:false},'ending it twice is harmless');
 assert.equal((await revoke(null)).status,401);assert.equal((await app.request('/api/session/revoke',{headers:{Authorization:`Bearer ${laptop}`}})).status,404,'POST only');
 assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM pilots').get().n,1,'the pilot stays connected');
});
test('wallet history is trimmed to the latest 50 rows and clone data is stored privately',async()=>{
 const app=setup();const {bearer}=await connect(app);const payload=await(await app.request('/api/session',{headers:{Authorization:`Bearer ${bearer}`}})).json();
 assert.equal(payload.operations.journal.value.length,50);assert.equal(payload.operations.journal.value[0].id,0);assert.equal(payload.operations.attributes.value.bonus_remaps,2);assert.deepEqual(payload.operations.implants.value,[9899]);
 const text=JSON.stringify(await(await app.request('/api/public/pilots')).json());for(const secret of ['bounty_prizes','bonus_remaps','9899'])assert.ok(!text.includes(secret));
});
test('assets are paged, summed per type and exclude blueprint copies',async()=>{
 const app=setup();const {bearer}=await connect(app);const payload=await(await app.request('/api/session',{headers:{Authorization:`Bearer ${bearer}`}})).json();
 assert.deepEqual(payload.operations.assets.value,{items:4,locations:3,truncated:false,types:[[34,1500],[35,7],[605,1]]});
 assert.ok(app.calls.some(c=>c.url.includes('/assets/?page=2')));assert.ok(!JSON.stringify(await(await app.request('/api/public/pilots')).json()).includes('assets'));
});
test('wing summaries need a session and include only pilots who opted in',async()=>{
 const app=setup();assert.equal((await app.request('/api/wing')).status,401);
 const {bearer}=await connect(app,{wing:false});
 let wing=await(await app.request('/api/wing',{headers:{Authorization:`Bearer ${bearer}`}})).json();
 assert.equal(wing.pilots.length,1);assert.equal(wing.pilots[0].sharing,false);assert.equal(wing.pilots[0].wallet,12345678.25);
 app.env.DB.raw.prepare("INSERT INTO pilots (character_id,name,credentials,snapshot,share_wing) VALUES (2124815118,'Decxus','x',?,0)").run(JSON.stringify({operations:{wallet:{value:777},location:{value:{solar_system_id:30000142}},mining:{value:[{type_id:1230,quantity:5}]},jobs:{value:[{job_id:9,status:'active'}]}}}));
 wing=await(await app.request('/api/wing',{headers:{Authorization:`Bearer ${bearer}`}})).json();assert.equal(wing.pilots.length,1);
 app.env.DB.raw.exec('UPDATE pilots SET share_wing = 1 WHERE character_id = 2124815118');
 wing=await(await app.request('/api/wing',{headers:{Authorization:`Bearer ${bearer}`}})).json();assert.equal(wing.pilots.length,2);assert.equal(wing.pilots.find(p=>p.name==='Decxus').wallet,777);assert.ok(!JSON.stringify(wing).includes('credentials'));
 assert.equal(wing.pilots.find(p=>p.name==='Decxus').location,undefined,'the first consent did not cover location');
 app.env.DB.raw.exec('UPDATE pilots SET share_wing = 2 WHERE character_id = 2124815118');
 wing=await(await app.request('/api/wing',{headers:{Authorization:`Bearer ${bearer}`}})).json();const d=wing.pilots.find(p=>p.name==='Decxus');
 assert.equal(d.location.solar_system_id,30000142);assert.equal(d.mining[0].quantity,5);assert.equal(d.jobs[0].job_id,9);
});
test('consent records the wingmate choice',async()=>{
 const app=setup();await connect(app,{wing:true});assert.equal(app.env.DB.raw.prepare('SELECT share_wing FROM pilots').get().share_wing,2);
});
test('each scheduled run syncs one pilot, taking turns, to stay within the per-invocation subrequest limit',async()=>{
 const app=setup();await connect(app);const other=2124815118;sampled(app);
 app.env.DB.raw.prepare("INSERT INTO pilots (character_id, name, credentials, snapshot, share_training) SELECT ?, 'Decxus', credentials, snapshot, 1 FROM pilots WHERE character_id = ?").run(other,id);
 // Credentials are bound to their pilot, so the copy is sealed again for Decxus.
 const key=app.env.TOKEN_ENCRYPTION_KEY,copy=await decrypt(app.env.DB.raw.prepare('SELECT credentials FROM pilots WHERE character_id = ?').get(id).credentials,key,P);
 app.env.DB.raw.prepare('UPDATE pilots SET credentials = ? WHERE character_id = ?').run(await encrypt(copy,key,`pilot:${other}`),other);
 app.env.DB.raw.prepare('UPDATE pilots SET updated_at = 0, last_error = ?').run('still failing');
 let before;const synced=()=>[...new Set(app.calls.slice(before).map(c=>Number(c.url.match(/characters\/(\d+)\//)?.[1])).filter(Boolean))];
 const tick=n=>n*SYNC_EVERY;
 before=app.calls.length;await scheduledSync(app.env,app.fetchImpl,tick(100));assert.deepEqual(synced(),[id]);
 before=app.calls.length;await scheduledSync(app.env,app.fetchImpl,tick(101));assert.deepEqual(synced(),[other],'the next run takes the other pilot');
 app.env.DB.raw.prepare('UPDATE pilots SET updated_at = 0').run();
 before=app.calls.length;await scheduledSync(app.env,app.fetchImpl,tick(102));assert.deepEqual(synced(),[id]);
});
test('market pipeline must authenticate, stores snapshots per region and the public read returns them',async()=>{
 const app=setup();await connect(app);const token=await pipelineToken(app.env.EVE_CLIENT_SECRET);
 const ingest=(auth,body)=>app.request('/api/market/ingest',{method:'POST',headers:auth?{Authorization:`Bearer ${auth}`}:{},body:JSON.stringify(body)});
 assert.equal((await ingest(null,{region:1,data:{}})).status,401);assert.equal((await ingest('x'.repeat(43),{region:1,data:{}})).status,401);
 assert.equal((await ingest(token,{region:'x',data:{}})).status,400);
 assert.equal((await ingest(token,{region:0,data:{types:{34:{n:'Tritanium',v:0.01}}}})).status,200);
 assert.equal((await ingest(token,{region:10000002,data:{name:'The Forge',types:{34:{s:[[60003760,5,1000]]}}}})).status,200);
 assert.equal((await ingest(token,{region:10000002,data:{name:'The Forge',types:{}}})).status,200);
 assert.equal((await ingest(token,{region:2,data:{done:{10000002:1}}})).status,200);
 assert.equal((await app.request('/api/market/survey')).status,401);
 assert.deepEqual((await(await app.request('/api/market/survey',{headers:{Authorization:`Bearer ${token}`}})).json()).survey,{done:{10000002:1}});
 const market=await(await app.request('/api/market')).json();assert.equal(market.meta.data.types[34].n,'Tritanium');assert.equal(market.regions.length,1);assert.deepEqual(market.regions[0].data.types,{});
 assert.equal((await ingest(token,{region:10000043,data:{name:'Domain',types:{}}})).status,200);
 app.env.DB.raw.exec(`UPDATE market_snapshots SET updated_at = ${Date.now()-7*3600000} WHERE region_id IN (0, 10000043)`);
 const fresh=await(await app.request('/api/market')).json();assert.deepEqual(fresh.regions.map(r=>r.region),[10000002,10000043],'a trade hub is served however old');assert.ok(fresh.meta,'meta is kept however old');
 assert.equal((await app.request('/api/market/regions')).status,401);
 const regions=await(await app.request('/api/market/regions',{headers:{Authorization:`Bearer ${token}`}})).json();assert.deepEqual(regions.systems,[30000142]);
});
test('the public market read serves only trade hubs; a signed-in session also sees the pilots\' regions',async()=>{
 const app=setup();const {bearer}=await connect(app);const token=await pipelineToken(app.env.EVE_CLIENT_SECRET);
 const ingest=body=>app.request('/api/market/ingest',{method:'POST',headers:{Authorization:`Bearer ${token}`},body:JSON.stringify(body)});
 for(const body of [{region:0,data:{types:{}}},{region:1,data:{systems:{}}},{region:2,data:{done:{10000002:1}}},{region:10000002,data:{name:'The Forge',types:{34:{d:5,s:[[60003760,5.5,1000]]}}}},{region:10000020,data:{name:'Tash-Murkon',types:{}}}])assert.equal((await ingest(body)).status,200);
 const anonymous=await app.request('/api/market');const open=await anonymous.json();
 assert.deepEqual(open.regions.map(r=>r.region),[10000002],'a pilot region is not public');assert.match(anonymous.headers.get('Cache-Control'),/^public/);assert.equal(anonymous.headers.get('Vary'),'Authorization');
 assert.deepEqual(open.regions[0].data,{name:'The Forge',types:{34:{d:5,s:[[60003760,5.5,1000]]}}});assert.deepEqual(open.universe,{systems:{}});assert.equal(open.meta.region,0);assert.ok(Number.isFinite(open.meta.updatedAt));
 assert.ok(!JSON.stringify(open).includes('done'),'the blueprint survey is never served');
 const forged=await(await app.request('/api/market',{headers:{Authorization:`Bearer ${'x'.repeat(43)}`}})).json();assert.deepEqual(forged.regions.map(r=>r.region),[10000002],'an invalid session gets the public view');
 const signed=await app.request('/api/market',{headers:{Authorization:`Bearer ${bearer}`}});
 assert.deepEqual((await signed.json()).regions.map(r=>r.region).sort(),[10000002,10000020]);assert.match(signed.headers.get('Cache-Control'),/^private/);
 const signedRegions=async()=>(await(await app.request('/api/market',{headers:{Authorization:`Bearer ${bearer}`}})).json()).regions.map(r=>r.region).sort();
 app.env.DB.raw.exec(`UPDATE market_snapshots SET updated_at = ${Date.now()-15*3600000} WHERE region_id > 2`);
 assert.deepEqual(await signedRegions(),[10000002,10000020],'between pipeline runs the last scan is still served');
 app.env.DB.raw.exec(`UPDATE market_snapshots SET updated_at = ${Date.now()-22*3600000} WHERE region_id = 10000020`);
 assert.deepEqual(await signedRegions(),[10000002],'a pilot region 6 hours older than the newest scan is dropped');
 app.env.DB.raw.exec(`UPDATE market_snapshots SET updated_at = ${Date.now()-30*3600000} WHERE region_id = 10000002`);
 assert.deepEqual(await signedRegions(),[10000002,10000020],'the cutoff counts from the newest scan, and a hub is always served');
});
test('the Worker and the pipeline agree on the trade hubs',()=>{assert.deepEqual([...HUB_REGIONS].sort(),[...HUBS].sort());});
test('active sessions slide forward at most once a day and expire after 30 idle days',async()=>{
 const app=setup();const {bearer}=await connect(app);const read=()=>app.env.DB.raw.prepare('SELECT expires_at FROM sessions').get().expires_at;
 const first=read();assert.ok(first>Date.now()+29*86400000);
 await app.request('/api/session',{headers:{Authorization:`Bearer ${bearer}`}});assert.equal(read(),first,'no write when renewed within a day');
 app.env.DB.raw.prepare('UPDATE sessions SET expires_at = ?').run(Date.now()+86400000);
 const payload=await(await app.request('/api/session',{headers:{Authorization:`Bearer ${bearer}`}})).json();
 assert.ok(read()>Date.now()+29*86400000);assert.equal(payload.expires,read());
});
test('autopilot waypoints replace the in-game route in order, only with the permission',async()=>{
 const app=setup();const {bearer}=await connect(app);
 const send=(body,auth=bearer)=>app.request('/api/waypoints',{method:'POST',headers:{Authorization:`Bearer ${auth}`,'Content-Type':'application/json'},body:JSON.stringify(body)});
 assert.equal((await send({systems:[]})).status,400);assert.equal((await send({systems:[1]})).status,400);
 const ok=await send({systems:[30000142,30000144]});assert.equal(ok.status,200);assert.deepEqual(await ok.json(),{waypoints:2});
 const calls=app.calls.filter(c=>c.url.includes('/ui/autopilot/waypoint/'));
 assert.deepEqual(calls.map(c=>new URL(c.url).searchParams.get('clear_other_waypoints')),['true','false']);assert.deepEqual(calls.map(c=>new URL(c.url).searchParams.get('destination_id')),['30000142','30000144']);
 assert.equal(app.env.DB.raw.prepare('SELECT sync_lock_until FROM pilots').get().sync_lock_until,0,'the lock is released');
 const limited=setup({scopes:SCOPES});const s2=await connect(limited);
 assert.equal((await limited.request('/api/waypoints',{method:'POST',headers:{Authorization:`Bearer ${s2.bearer}`},body:JSON.stringify({systems:[30000142]})})).status,403);
 const offline=setup({gameOffline:true});const s3=await connect(offline);
 assert.equal((await offline.request('/api/waypoints',{method:'POST',headers:{Authorization:`Bearer ${s3.bearer}`},body:JSON.stringify({systems:[30000142]})})).status,502);
});
test('sync keeps a trail of visited systems without repeating the current one',async()=>{
 const app=setup();await connect(app);
 const trail=()=>JSON.parse(app.env.DB.raw.prepare('SELECT snapshot FROM pilots').get().snapshot).operations.trail.value;
 assert.deepEqual(trail().map(([id])=>id),[30000142]);
 await syncPilot(id,app.env,app.fetchImpl,{force:true});assert.equal(trail().length,1,'still in Jita');
 const limited=setup({scopes:SCOPES});await connect(limited);
 assert.equal(JSON.parse(limited.env.DB.raw.prepare('SELECT snapshot FROM pilots').get().snapshot).operations.trail,undefined,'no location permission, no trail');
});
test('disconnect waits for a running sync before revoking, so it revokes the latest refresh token',async()=>{
 const app=setup();const {bearer}=await connect(app);
 app.env.DB.raw.prepare('UPDATE pilots SET sync_lock_until = ?').run(Date.now()+1500);
 const started=Date.now();
 const res=await app.request('/api/disconnect',{method:'POST',headers:{Authorization:`Bearer ${bearer}`}});
 assert.equal(res.status,200);assert.ok(Date.now()-started>=1000,'it waited for the lock');
 assert.deepEqual(await res.json(),{disconnected:true,revoked:true});
 assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM pilots').get().n,0);
});
const other=2124815118;
async function wingRouteApp(){
 const options={};const app=setup(options);const a=(await connect(app)).bearer;
 options.character=other;const b=(await connect(app,{character:other})).bearer;options.character=id;
 const call=async(bearer,method,body,query='')=>{const res=await app.request(`/api/journal${query}`,{method,headers:{Authorization:`Bearer ${bearer}`,...(body?{'Content-Type':'application/json'}:{})},...(body?{body:JSON.stringify(body)}:{})});return {status:res.status,body:await res.json()};};
 return {app,a,b,call};
}
const goal={id:'g1',title:'Fly a Heron',pilot:'Both pilots',done:false};
const entry={id:'e1',title:'First trip',pilot:'Fiofka',date:'2026-11-01',body:'JOURNAL-SECRET-4411'};
test('journal sync: goals reach both pilots, entries only their author, and nothing is stored in plain text',async()=>{
 const {app,a,b,call}=await wingRouteApp();
 const put=await call(a,'POST',{changes:[{kind:'goal',id:'g1',base:0,record:goal},{kind:'entry',id:'e1',base:0,record:entry}]});
 assert.equal(put.status,200);assert.deepEqual(put.body.applied.map(x=>[x.kind,x.rev]),[['goal',1],['entry',2]]);
 const mine=await call(a,'GET',null,'?since=0');assert.deepEqual(mine.body.records.map(r=>r.id),['g1','e1']);assert.equal(mine.body.rev,2);assert.deepEqual(mine.body.records[1].record,entry);
 const theirs=await call(b,'GET',null,'?since=0');assert.deepEqual(theirs.body.records.map(r=>r.id),['g1']);
 assert.equal((await call(a,'GET',null,'?since=2')).body.records.length,0);
 assert.doesNotMatch(JSON.stringify(app.env.DB.raw.prepare('SELECT data FROM journal').all()),/JOURNAL-SECRET|Heron/);
 // The other pilot can neither read nor replace the entry.
 const steal=await call(b,'POST',{changes:[{kind:'entry',id:'e1',base:2,record:{...entry,body:'mine now'}}]});
 assert.deepEqual(steal.body.denied,[{kind:'entry',id:'e1'}]);assert.deepEqual(steal.body.conflicts,[]);
 assert.equal((await app.request('/api/journal')).status,401);
});
test('journal sync: a stale base is a conflict that returns the stored copy; deletes leave a tombstone; disconnect keeps the journal',async()=>{
 const {app,a,b,call}=await wingRouteApp();
 await call(a,'POST',{changes:[{kind:'goal',id:'g1',base:0,record:goal}]});
 const edit=await call(b,'POST',{changes:[{kind:'goal',id:'g1',base:1,record:{...goal,done:true}}]});assert.deepEqual(edit.body.applied,[{kind:'goal',id:'g1',rev:2}]);
 const stale=await call(a,'POST',{changes:[{kind:'goal',id:'g1',base:1,record:{...goal,title:'Fly a Buzzard'}}]});
 assert.deepEqual(stale.body.applied,[]);assert.equal(stale.body.conflicts[0].rev,2);assert.equal(stale.body.conflicts[0].record.done,true);
 const twice=await call(a,'POST',{changes:[{kind:'goal',id:'g1',base:0,record:goal}]});assert.equal(twice.body.conflicts[0].rev,2,'creating an id that exists is a conflict too');
 const gone=await call(a,'POST',{changes:[{kind:'goal',id:'g1',base:2,record:null}]});assert.deepEqual(gone.body.applied,[{kind:'goal',id:'g1',rev:3}]);
 const seen=await call(b,'GET',null,'?since=2');assert.deepEqual(seen.body.records.map(r=>[r.id,r.record]),[['g1',null]]);
 assert.equal((await call(a,'POST',{changes:[{kind:'goal',id:'g1',base:0,record:{...goal,title:'x'.repeat(200)}}]})).status,400);
 assert.equal((await call(a,'POST',{changes:[{kind:'entry',id:'other-id',base:0,record:entry}]})).status,400,'the record id must match');
 await app.request('/api/disconnect',{method:'POST',headers:{Authorization:`Bearer ${a}`}});
 assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM journal').get().n,1);
});
test('journal sync: a change based on a row the server no longer has is applied, not a 500, and purging never lowers the rev',async()=>{
 const {app,a,call}=await wingRouteApp();
 const ghost=await call(a,'POST',{changes:[{kind:'entry',id:'e9',base:7,record:{...entry,id:'e9'}},{kind:'goal',id:'g9',base:3,record:null}]});
 assert.equal(ghost.status,200);assert.deepEqual(ghost.body.applied.map(x=>[x.id,x.rev]).sort(),[['e9',1],['g9',0]]);
 await call(a,'POST',{changes:[{kind:'goal',id:'g1',base:0,record:goal}]});
 await call(a,'POST',{changes:[{kind:'goal',id:'g1',base:2,record:null}]});
 app.env.DB.raw.prepare('UPDATE journal SET updated_at = 0').run();
 await cleanup(app.env);
 assert.deepEqual(app.env.DB.raw.prepare('SELECT id, rev FROM journal ORDER BY rev').all().map(r=>[r.id,r.rev]),[['e9',1],['g1',3]],'the newest tombstone stays');
 const next=await call(a,'POST',{changes:[{kind:'goal',id:'g2',base:0,record:{...goal,id:'g2'}}]});assert.equal(next.body.applied[0].rev,4);
});
test('journal sync keeps fields a newer build added and edit times, within the same size limits',async()=>{
 const {a,call,app}=await wingRouteApp();
 const newer={...entry,updatedAt:1762000000000,mood:{stars:4,tags:['calm']}};
 assert.equal((await call(a,'POST',{changes:[{kind:'entry',id:'e1',base:0,record:newer}]})).status,200);
 assert.deepEqual((await call(a,'GET',null,'?since=0')).body.records[0].record,newer,'mood is not stripped');
 assert.equal((await call(a,'POST',{changes:[{kind:'entry',id:'e2',base:0,record:JSON.parse('{"id":"e2","title":"t","pilot":"p","date":"2026-11-01","body":"b","__proto__":{"x":1}}')}]})).status,400,'no prototype keys');
 assert.equal((await call(a,'POST',{changes:[{kind:'entry',id:'e2',base:0,record:{...entry,id:'e2',x:'x'.repeat(EXTRA_MAX)}}]})).status,400,'extras are capped per record');
 assert.equal((await call(a,'POST',{changes:[{kind:'entry',id:'e2',base:0,record:{...entry,id:'e2',updatedAt:'yesterday'}}]})).status,400);
 // The biggest valid batch still fits under the body limit, and a body over it is refused even without Content-Length.
 const big=Array.from({length:JOURNAL_CHANGES},(_,i)=>({kind:'entry',id:`big${i}`,base:0,record:{...entry,id:`big${i}`,body:'x'.repeat(20000),x:'y'.repeat(EXTRA_MAX-20)}}));
 const full=await call(a,'POST',{changes:big});assert.equal(full.status,200);assert.equal(full.body.applied.length,JOURNAL_CHANGES);
 const body=new ReadableStream({start(c){c.enqueue(new TextEncoder().encode(JSON.stringify({changes:[],pad:'z'.repeat(2000001)})));c.close();}});
 const res=await app.request('/api/journal',{method:'POST',headers:{Authorization:`Bearer ${a}`,'Content-Type':'application/json'},body,duplex:'half'});
 assert.equal(res.status,413);
});
const explored={id:`explored:${id}`,marks:{30000142:1762000000000,30003504:1762100000000}};
const haul={id:`haul:${id}`,stops:['Jita','Amarr'],value:'100000000',volume:'5000',avoid:'Uedama',updatedAt:1762000000000};
test('journal sync: a pilot\'s prefs reach only that pilot, only clients that ask, and only the pilot named in the id can write them',async()=>{
 const {app,a,b,call}=await wingRouteApp();
 const put=await call(a,'POST',{changes:[{kind:'pref',id:explored.id,base:0,record:explored},{kind:'pref',id:haul.id,base:0,record:haul},{kind:'goal',id:'g1',base:0,record:goal}]});
 assert.equal(put.status,200);assert.deepEqual(put.body.applied.map(x=>[x.id,x.rev]),[[explored.id,1],[haul.id,2],['g1',3]]);
 const mine=await call(a,'GET',null,'?since=0&prefs=1');assert.deepEqual(mine.body.records.map(r=>r.id),[explored.id,haul.id,'g1']);assert.deepEqual(mine.body.records[1].record,haul);
 const old=await call(a,'GET',null,'?since=0');assert.deepEqual(old.body.records.map(r=>r.id),['g1'],'an older client never sees prefs');assert.equal(old.body.rev,3);
 assert.deepEqual((await call(b,'GET',null,'?since=0&prefs=1')).body.records.map(r=>r.id),['g1']);
 assert.doesNotMatch(JSON.stringify(app.env.DB.raw.prepare("SELECT data FROM journal WHERE kind = 'pref'").all()),/Uedama|30003504/);
 // B can't write A's prefs, even with a fresh id.
 assert.equal((await call(b,'POST',{changes:[{kind:'pref',id:haul.id,base:2,record:{...haul,stops:['Rens','Hek']}}]})).status,403);
 assert.equal((await call(b,'POST',{changes:[{kind:'pref',id:'haul:999',base:0,record:{...haul,id:'haul:999'}}]})).status,403);
 // A stale base returns the stored copy for the browser to merge.
 const stale=await call(a,'POST',{changes:[{kind:'pref',id:haul.id,base:0,record:{...haul,updatedAt:5}}]});assert.equal(stale.body.conflicts[0].rev,2);assert.deepEqual(stale.body.conflicts[0].record,haul);
 const next=await call(a,'POST',{changes:[{kind:'pref',id:haul.id,base:2,record:{...haul,stops:['Rens','Hek'],extra:'dropped'}}]});assert.deepEqual(next.body.applied,[{kind:'pref',id:haul.id,rev:4}]);
 assert.equal((await call(a,'GET',null,'?since=3&prefs=1')).body.records[0].record.extra,undefined,'unknown fields are not stored');
});
test('journal sync: prefs are validated per kind with size caps, and never deleted',async()=>{
 const {call,a}=await wingRouteApp();const send=async(record,extra={})=>(await call(a,'POST',{changes:[{kind:'pref',id:record?.id??explored.id,base:0,record,...extra}]})).status;
 assert.equal(await send(null),400);
 assert.equal(await send({...explored,marks:{Jita:1}}),400);assert.equal(await send({...explored,marks:{30000142:-1}}),400);assert.equal(await send({...explored,marks:[1]}),400);
 assert.equal(await send({...explored,marks:Object.fromEntries(Array.from({length:1001},(_,i)=>[30000000+i,1]))}),400,'at most 1000 marks');
 assert.equal(await send({...haul,updatedAt:undefined}),400);assert.equal(await send({...haul,stops:Array(51).fill('Jita')}),400);assert.equal(await send({...haul,avoid:'x'.repeat(2001)}),400);
 assert.equal(await send({id:`notes:${id}`,text:'x'}),400,'unknown pref names are refused');
 assert.equal(await send({...explored,id:`explored:${id}`},{id:`haul:${id}`}),400,'the record id must match');
 assert.equal(await send(explored),200);
});
test('migration 0005 widens the journal kinds and keeps every row and rev',async()=>{
 const db=new DatabaseSync(':memory:');db.exec(sql.split('-- Journal kind \'pref\'')[0]);
 db.prepare("INSERT INTO journal VALUES ('entry','e1',?,'cipher',7,1,?)").run(id,id);
 assert.throws(()=>db.prepare("INSERT INTO journal VALUES ('pref','haul:1',1,'x',8,1,1)").run(),/CHECK/);
 db.exec(await readFile(new URL('../worker/migrations/0005_journal_prefs.sql',import.meta.url),'utf8'));
 assert.deepEqual({...db.prepare('SELECT * FROM journal').get()},{kind:'entry',id:'e1',owner:id,data:'cipher',rev:7,updated_at:1,updated_by:id});
 db.prepare("INSERT INTO journal VALUES ('pref','haul:1',1,'x',8,1,1)").run();
 assert.throws(()=>db.prepare("INSERT INTO journal VALUES ('note','n',1,'x',9,1,1)").run(),/CHECK/);
 assert.ok(db.prepare("SELECT name FROM sqlite_master WHERE name = 'journal_rev'").get(),'the rev index is back');
});
test('responses to the app keep Vary: Authorization next to Origin, preflights are cached, and ESI calls identify the app',async()=>{
 const app=setup();await connect(app);
 const res=await app.request('/api/market',{headers:{Origin:'https://matheusfiorin.github.io'}});
 assert.match(res.headers.get('Vary'),/Authorization/);assert.match(res.headers.get('Vary'),/Origin/);
 const pre=await app.request('/api/journal',{method:'OPTIONS',headers:{Origin:'https://matheusfiorin.github.io'}});assert.equal(pre.headers.get('Access-Control-Max-Age'),'7200');
 const esi=app.calls.find(c=>c.url.includes('esi.evetech.net'));assert.match(esi.init.headers['User-Agent'],/Echelon/);
});
// ESI caching in the pilot sync.
const characterCalls=(app,from)=>app.calls.slice(from).filter(c=>/\/characters\/\d+\//.test(c.url));
const snap=app=>JSON.parse(app.env.DB.raw.prepare('SELECT snapshot FROM pilots WHERE character_id = ?').get(id).snapshot);
test('ESI calls use unversioned routes with a pinned compatibility date and a user agent',async()=>{
 const app=setup();await connect(app);
 const esi=app.calls.filter(c=>c.url.startsWith('https://esi.evetech.net/'));assert.ok(esi.length>=13);
 for(const c of esi){assert.doesNotMatch(c.url,/\/latest\//);assert.equal(c.init.headers['X-Compatibility-Date'],ESI_COMPAT);assert.match(c.init.headers['User-Agent'],/Echelon/);}
 assert.match(ESI_COMPAT,/^\d{4}-\d\d-\d\d$/);
});
test('a sync skips endpoints whose Expires has not passed and keeps their stored data',async()=>{
 const options={cache:{ttl:path=>/\/(location|ship)\/$/.test(path)?-1000:3600000}},app=setup(options);await connect(app);
 const first=snap(app);assert.ok(first.esi.wallet.expires>Date.now()+3000000);assert.equal(first.esi.wallet.etag,'"/characters/2124810474/wallet/"');
 const before=app.calls.length;await syncPilot(id,app.env,app.fetchImpl,{force:true});
 assert.deepEqual(characterCalls(app,before).map(c=>new URL(c.url).pathname.split('/').at(-2)).sort(),['location','ship'],'only the expired endpoints are asked');
 const second=snap(app);
 assert.deepEqual(second.operations.assets,first.operations.assets);assert.equal(second.operations.wallet.value,12345678.25);assert.deepEqual(second.skills,first.skills);assert.equal(second.operations.journal.value.length,50);
 const res=await app.request('/api/session',{headers:{Authorization:`Bearer ${(await connect(app)).bearer}`}});assert.equal((await res.json()).esi,undefined,'cache hints are not sent to the browser');
});
test('after Expires a sync sends If-None-Match and reuses stored data on 304, without reading asset pages again',async()=>{
 const options={cache:{ttl:()=>-1000}},app=setup(options);await connect(app);
 const first=snap(app);options.cache.unchanged=true;
 const before=app.calls.length;const row=await syncPilot(id,app.env,app.fetchImpl,{force:true});assert.equal(row.last_error,null);
 const calls=characterCalls(app,before);assert.equal(calls.length,13+EXTRAS.filter(k=>ASK_SOCIAL||!SOCIAL_SCOPES[k]).length,'one per extra the login asks a scope for');
 for(const c of calls)assert.equal(c.init.headers['If-None-Match'],`"${new URL(c.url).pathname}"`);
 assert.ok(!calls.some(c=>c.url.includes('page=2')),'an unchanged first page means unchanged assets');
 const second=snap(app);
 for(const key of ['wallet','assets','journal','mining','clones'])assert.deepEqual(second.operations[key].value,first.operations[key].value,key);
 assert.deepEqual(second.queue,first.queue);assert.deepEqual(second.skills,first.skills);assert.equal(second.esi.wallet.etag,first.esi.wallet.etag);
});
test('a 429 from ESI keeps the last good data and holds the pilot\'s ESI calls until Retry-After',async()=>{
 const options={},app=setup(options);await connect(app);const first=snap(app);
 options.limitPath='/wallet/';const started=Date.now();
 const row=await syncPilot(id,app.env,app.fetchImpl,{force:true});
 assert.ok(row.esi_after>=started+120000&&row.esi_after<=Date.now()+120000,'held for Retry-After');
 const second=snap(app);assert.equal(second.operations.wallet.value,first.operations.wallet.value,'the last wallet stays');assert.match(second.operations.wallet.error,/rate limit/);
 const before=app.calls.length;options.limitPath=null;
 await syncPilot(id,app.env,app.fetchImpl,{force:true});await syncPilot(id,app.env,app.fetchImpl);
 assert.equal(app.calls.length,before,'nothing is asked of EVE meanwhile, not even a token');
 app.env.DB.raw.prepare('UPDATE pilots SET esi_after = ?').run(Date.now()-1);
 const back=await syncPilot(id,app.env,app.fetchImpl,{force:true});assert.equal(back.esi_after,0);assert.equal(snap(app).operations.wallet.error,undefined);
});
test('a 420 error limit backs off for X-ESI-Error-Limit-Reset, and a low remaining budget stops the sync early',async()=>{
 const options={},app=setup(options);await connect(app);const first=snap(app);
 const limited=(url,init)=>new URL(url).pathname.endsWith('/skills/')?Promise.resolve(new Response('{}',{status:420,headers:{'X-ESI-Error-Limit-Remain':'0','X-ESI-Error-Limit-Reset':'30'}})):app.fetchImpl(url,init);
 const t=Date.now(),row=await syncPilot(id,app.env,limited,{force:true});
 assert.ok(row.esi_after>=t+30000&&row.esi_after<=Date.now()+30000);assert.deepEqual(snap(app).skills,first.skills,'skills kept');
 app.env.DB.raw.prepare('UPDATE pilots SET esi_after = 0').run();
 options.remaining=ESI_FLOOR-1;const before=app.calls.length;
 const low=await syncPilot(id,app.env,app.fetchImpl,{force:true});
 const asked=characterCalls(app,before).length;assert.ok(asked<=4,`stopped after the first answers (${asked} asked)`);
 assert.equal(low.esi_after,0,'a low budget is not a hold');
 const kept=snap(app);for(const key of ['wallet','assets','journal','clones'])assert.deepEqual(kept.operations[key].value,first.operations[key].value,key);
});
test('assets are not mixed from two copies: a page newer than page 1 keeps the previous summary',async()=>{
 const app=setup();await connect(app);const first=snap(app).operations.assets.value;
 let n=0;const shifting=async(url,init)=>{const r=await app.fetchImpl(url,init);if(!new URL(url).pathname.endsWith('/assets/'))return r;const h=new Headers(r.headers);h.set('Last-Modified',new Date(Date.UTC(2026,10,13,10,n++)).toUTCString());return new Response(r.body,{status:r.status,headers:h});};
 await syncPilot(id,app.env,shifting,{force:true});const assets=snap(app).operations.assets;
 assert.deepEqual(assets.value,first);assert.match(assets.error,/changed while/);
});
// The cron's kills and jumps sample (item: the pipeline no longer keeps this history).
const H=3600000,T0=Date.UTC(2026,10,13,12,0,0);
const feeds=(modified,kills=[{system_id:30000142,ship_kills:3,pod_kills:1,npc_kills:5},{system_id:30002813,ship_kills:2,pod_kills:0,npc_kills:0}],jumps=[{system_id:30000142,ship_jumps:900},{system_id:30002813,ship_jumps:40}])=>({kills,jumps,modified,expires:modified+H});
const activityDoc=app=>app.env.DB.raw.prepare("SELECT * FROM market_docs WHERE name = 'activity'").get();
test('the cron samples ESI kills and jumps into decayed 24 h / 7 day history, once per new hour',async()=>{
 const options={feeds:feeds(T0)},app=setup(options);
 const map={systems:{30000142:['Jita',0.946,10000002,[],0],30002813:['Tama',0.3,10000002,[],0],30004000:['Null',-0.4,10000060,[],0]}};
 app.env.DB.raw.prepare('INSERT INTO market_snapshots VALUES (1, ?, 1)').run(JSON.stringify(map));
 options.feeds.kills.push({system_id:30004000,ship_kills:9,pod_kills:0,npc_kills:0});
 const first=await sampleActivity(app.env,app.fetchImpl,T0+60000);assert.equal(first.sampled,true);assert.equal(first.expires,T0+H,'next when ESI has a new hour');
 let d=JSON.parse(activityDoc(app).data);
 assert.deepEqual(d.risk.s,{30000142:[3,3],30002813:[2,2],30004000:[9,9]});assert.deepEqual(d.traffic.s,{30000142:900,30002813:40});
 assert.deepEqual(d.activity,{30000142:[4,5,900],30002813:[2,0,40]},'last hour only for high- and low-sec, as the pipeline did');
 // Same hour again: ESI answers 304 to the ETag, nothing is counted twice.
 const calls=app.calls.length,again=await sampleActivity(app.env,app.fetchImpl,T0+120000);assert.equal(again.sampled,false);
 assert.ok(app.calls.slice(calls).every(c=>c.init.headers['If-None-Match']));assert.deepEqual(JSON.parse(activityDoc(app).data),d);
 // An hour later: the old sums decay and the new hour is added.
 options.feeds=feeds(T0+H,[{system_id:30000142,ship_kills:1,pod_kills:0,npc_kills:0}],[{system_id:30000142,ship_jumps:100}]);
 await sampleActivity(app.env,app.fetchImpl,T0+H+60000);d=JSON.parse(activityDoc(app).data);
 assert.ok(Math.abs(d.risk.s[30000142][0]-Math.round((3*Math.exp(-1/24)+1)*100)/100)<0.011);assert.ok(Math.abs(d.risk.s[30000142][1]-Math.round((3*Math.exp(-1/168)+1)*100)/100)<0.011);
 assert.equal(d.traffic.s[30000142],Math.round(900*Math.exp(-1/24)+100));assert.equal(d.risk.since,T0+60000);
 assert.deepEqual(d.activity,{30000142:[1,0,100]});
});
test('a failed feed keeps its history and is asked again after Retry-After; the other feed still counts',async()=>{
 const options={feeds:{...feeds(T0),fail:'kills'}},app=setup(options);
 const r=await sampleActivity(app.env,app.fetchImpl,T0);assert.equal(r.sampled,true);assert.ok(r.expires>=Date.now()+590000,'Retry-After 600 s');
 const d=JSON.parse(activityDoc(app).data);assert.equal(d.risk,undefined);assert.deepEqual(d.traffic.s,{30000142:900,30002813:40});
 options.feeds={...feeds(T0)};await sampleActivity(app.env,app.fetchImpl,T0+600000);
 const e=JSON.parse(activityDoc(app).data);assert.deepEqual(e.risk.s[30000142],[3,3]);assert.deepEqual(e.traffic,d.traffic,'the jumps hour is not counted twice');
});
test('a cron run that samples syncs no pilot, and the pilot whose turn it took goes next',async()=>{
 const options={feeds:feeds(Date.now()-60000)},app=setup(options);await connect(app);const other=2124815118;
 app.env.DB.raw.prepare("INSERT INTO pilots (character_id, name, credentials, snapshot, share_training) SELECT ?, 'Decxus', credentials, snapshot, 1 FROM pilots WHERE character_id = ?").run(other,id);
 const key=app.env.TOKEN_ENCRYPTION_KEY,copy=await decrypt(app.env.DB.raw.prepare('SELECT credentials FROM pilots WHERE character_id = ?').get(id).credentials,key,P);
 app.env.DB.raw.prepare('UPDATE pilots SET credentials = ? WHERE character_id = ?').run(await encrypt(copy,key,`pilot:${other}`),other);
 app.env.DB.raw.prepare('UPDATE pilots SET updated_at = 0').run();
 let before=app.calls.length;const synced=()=>[...new Set(app.calls.slice(before).map(c=>Number(c.url.match(/characters\/(\d+)\//)?.[1])).filter(Boolean))];
 const tick=n=>n*SYNC_EVERY;
 await scheduledSync(app.env,app.fetchImpl,tick(100));
 assert.deepEqual(synced(),[],'no pilot this run');assert.deepEqual(app.calls.slice(before).map(c=>new URL(c.url).pathname).sort(),['/universe/system_jumps/','/universe/system_kills/']);
 assert.equal(activityDoc(app).turns,1);assert.ok(activityDoc(app).expires_at>=Date.now()+SAMPLE_EVERY-1000);
 before=app.calls.length;await scheduledSync(app.env,app.fetchImpl,tick(101));assert.deepEqual(synced(),[id],'Fiofka had tick 100, so she goes at 101');
 app.env.DB.raw.prepare('UPDATE pilots SET updated_at = 0').run();
 before=app.calls.length;await scheduledSync(app.env,app.fetchImpl,tick(102));assert.deepEqual(synced(),[other]);
});
// Migration 0007 moves the pipeline's history and static meta without losing either.
const LEGACY_META={generatedAt:'2026-11-13T10:00:00Z',types:{34:{n:'Tritanium',v:0.01}},recipes:{},regions:{10000002:'The Forge'},starters:[{type:587}],skillNames:{3327:'Spaceship Command'},
 ores:[{n:'Veldspar',ore:1230}],combat:{sb:[1],dictor:[2]},skills:{industry:3380},activity:{30000142:[1,2,3]},risk:{at:T0,since:T0-86400000,s:{30000142:[4,9]}},traffic:{at:T0,since:T0-86400000,s:{30000142:500}}};
const MAP={systems:{30000142:['Jita',0.946,10000002,[30000144],0]},stations:[],regions:{10000002:'The Forge'},constellations:{}};
function legacyDb(){
 const db=new DatabaseSync(':memory:');db.exec(sql.split('-- Market documents the Worker keeps')[0]);
 db.prepare('INSERT INTO market_snapshots VALUES (0, ?, ?)').run(JSON.stringify(LEGACY_META),T0+5);db.prepare('INSERT INTO market_snapshots VALUES (1, ?, ?)').run(JSON.stringify(MAP),T0+4);
 db.prepare('INSERT INTO market_snapshots VALUES (10000002, ?, ?)').run(JSON.stringify({name:'The Forge',types:{}}),Date.now());
 return db;
}
test('migration 0007 moves the pipeline\'s kill and jump history and static meta into documents, and old clients see the same market',async()=>{
 const db=legacyDb();const before={meta:LEGACY_META,universe:MAP};
 db.exec(await readFile(new URL('../worker/migrations/0007_market_docs.sql',import.meta.url),'utf8'));
 const live=JSON.parse(db.prepare("SELECT data FROM market_docs WHERE name = 'activity'").get().data);
 assert.deepEqual(live,{risk:LEGACY_META.risk,traffic:LEGACY_META.traffic,activity:LEGACY_META.activity});
 const fixed=db.prepare("SELECT version, data FROM market_docs WHERE name = 'universe'").get();assert.deepEqual(JSON.parse(fixed.data),{ores:LEGACY_META.ores,combat:LEGACY_META.combat,skills:LEGACY_META.skills});assert.ok(fixed.version);
 // Region 0 keeps its legacy keys: deploy runs migrations before the new Worker, and the old Worker still serves /api/market from that row.
 assert.deepEqual(JSON.parse(db.prepare('SELECT data FROM market_snapshots WHERE region_id = 0').get().data),LEGACY_META);
 // The new Worker on the migrated rows: an old client's /api/market is what the old Worker served.
 const app=setup();app.env.DB=database(db);
 const old=await(await app.request('/api/market')).json();
 assert.deepEqual(old.meta.data,before.meta);assert.deepEqual(old.universe,before.universe);assert.equal(old.meta.updatedAt,T0+5);
 // And the cron's first sample builds on the pipeline's history rather than starting over.
 const options={feeds:feeds(T0+H)};const sampler=setup(options);
 await sampleActivity(app.env,sampler.fetchImpl,T0+H);
 const next=JSON.parse(db.prepare("SELECT data FROM market_docs WHERE name = 'activity'").get().data);
 assert.equal(next.risk.since,T0-86400000);assert.ok(next.risk.s[30000142][1]>9);assert.equal(next.traffic.s[30000142],Math.round(500*Math.exp(-1/24)+900));
});
test('leftover legacy keys in region 0 are harmless: /api/market (v1 and v2) serves the activity document\'s history, not the stale copy',async()=>{
 const db=legacyDb();db.exec(await readFile(new URL('../worker/migrations/0007_market_docs.sql',import.meta.url),'utf8'));
 const stale=JSON.parse(db.prepare('SELECT data FROM market_snapshots WHERE region_id = 0').get().data);assert.ok(stale.risk&&stale.traffic&&stale.activity,'the migration leaves them in place');
 const risk={at:T0+H,since:T0-86400000,s:{30000142:[1,2]}},traffic={at:T0+H,since:T0-86400000,s:{30000142:7}};
 db.prepare("UPDATE market_docs SET data = ? WHERE name = 'activity'").run(JSON.stringify({risk,traffic,activity:{30000142:[9,9,9]}}));
 const app=setup();app.env.DB=database(db);
 for(const path of ['/api/market','/api/market?v=2']){const meta=(await(await app.request(path)).json()).meta.data;assert.deepEqual(meta.risk,risk,path);assert.deepEqual(meta.traffic,traffic,path);assert.deepEqual(meta.activity,{30000142:[9,9,9]},path);}
 // The next pipeline ingest drops the copy for good (it never wins over the cron's newer one).
 const token=await pipelineToken(app.env.EVE_CLIENT_SECRET);
 assert.equal((await app.request('/api/market/ingest',{method:'POST',headers:{Authorization:`Bearer ${token}`},body:JSON.stringify({region:0,data:LEGACY_META})})).status,200);
 const row=JSON.parse(db.prepare('SELECT data FROM market_snapshots WHERE region_id = 0').get().data);for(const k of ['risk','traffic','activity',...STATIC_META])assert.equal(row[k],undefined,k);
});
test('a pipeline still sending kill history only replaces the cron\'s copy when it is newer, and the sampler adopts a newer pipeline copy',async()=>{
 const app=setup(),token=await pipelineToken(app.env.EVE_CLIENT_SECRET);
 const ingest=body=>app.request('/api/market/ingest',{method:'POST',headers:{Authorization:`Bearer ${token}`},body:JSON.stringify(body)});
 app.env.DB.raw.prepare("INSERT INTO market_docs (name, data, updated_at) VALUES ('activity', ?, 1)").run(JSON.stringify({risk:{at:T0,since:T0,s:{1:[5,5]}},traffic:{at:T0,since:T0,s:{}}}));
 await ingest({region:0,data:{types:{},risk:{at:T0-H,since:T0-H,s:{1:[1,1]}}}});
 assert.deepEqual(JSON.parse(activityDoc(app).data).risk.s,{1:[5,5]},'an older copy is ignored');
 assert.equal(JSON.parse(app.env.DB.raw.prepare('SELECT data FROM market_snapshots WHERE region_id = 0').get().data).risk,undefined,'and never stored with the meta');
 await ingest({region:0,data:{types:{},risk:{at:T0+H,since:T0,s:{1:[7,7]}},traffic:{at:T0+H,since:T0,s:{1:3}},activity:{1:[1,0,3]}}});
 assert.deepEqual(JSON.parse(activityDoc(app).data),{risk:{at:T0+H,since:T0,s:{1:[7,7]}},traffic:{at:T0+H,since:T0,s:{1:3}},activity:{1:[1,0,3]}});
 // An old Worker wrote a newer pipeline copy straight into the meta row during the deploy: the next sample uses it.
 app.env.DB.raw.prepare('UPDATE market_snapshots SET data = ? WHERE region_id = 0').run(JSON.stringify({types:{},risk:{at:T0+2*H,since:T0,s:{1:[9,9]}}}));
 const options={feeds:feeds(T0+3*H,[],[])};await sampleActivity(app.env,setup(options).fetchImpl,T0+3*H);
 assert.ok(Math.abs(JSON.parse(activityDoc(app).data).risk.s[1][0]-Math.round(9*Math.exp(-1/24)*100)/100)<0.011);
});
// /api/market: ETag and 304, and the versioned universe document.
async function marketApp(){
 const app=setup();const {bearer}=await connect(app);const token=await pipelineToken(app.env.EVE_CLIENT_SECRET);
 const ingest=body=>app.request('/api/market/ingest',{method:'POST',headers:{Authorization:`Bearer ${token}`},body:JSON.stringify(body)});
 for(const body of [{region:1,data:MAP},{region:0,data:LEGACY_META},{region:10000002,data:{name:'The Forge',types:{}}},{region:10000020,data:{name:'Tash-Murkon',types:{}}}])assert.equal((await ingest(structuredClone(body))).status,200);
 return {app,bearer,ingest};
}
test('/api/market sends an ETag and answers a matching If-None-Match with 304 before reading the big rows',async()=>{
 const {app,bearer,ingest}=await marketApp();
 const first=await app.request('/api/market?v=2');assert.equal(first.status,200);const tag=first.headers.get('ETag');assert.match(tag,/^W\/".+"$/);
 const queries=[],prepare=app.env.DB.prepare;app.env.DB.prepare=q=>{queries.push(q);return prepare.call(app.env.DB,q);};
 const again=await app.request('/api/market?v=2',{headers:{'If-None-Match':tag,Origin:'https://matheusfiorin.github.io'}});
 assert.equal(again.status,304);assert.equal(await again.text(),'');assert.equal(again.headers.get('ETag'),tag);assert.match(again.headers.get('Cache-Control'),/^public/);
 assert.equal(again.headers.get('Access-Control-Allow-Origin'),'https://matheusfiorin.github.io');
 assert.ok(!queries.some(q=>/SELECT[^]*\bdata\b[^]*FROM market_snapshots/.test(q)),'no stored data was read');
 app.env.DB.prepare=prepare;
 const signed=await app.request('/api/market?v=2',{headers:{Authorization:`Bearer ${bearer}`,'If-None-Match':tag}});assert.equal(signed.status,200,'the signed-in view has its own ETag');assert.notEqual(signed.headers.get('ETag'),tag);
 assert.notEqual((await app.request('/api/market')).headers.get('ETag'),tag,'old clients\' full view too');
 await ingest({region:10000002,data:{name:'The Forge',types:{34:{d:1,s:[]}}}});
 const changed=await app.request('/api/market?v=2',{headers:{'If-None-Match':tag}});assert.equal(changed.status,200);assert.notEqual(changed.headers.get('ETag'),tag);
 const fresh=changed.headers.get('ETag');app.env.DB.raw.prepare("UPDATE market_docs SET updated_at = updated_at + 1 WHERE name = 'activity'").run();
 assert.equal((await app.request('/api/market?v=2',{headers:{'If-None-Match':fresh}})).status,200,'a new kills sample is a new view');
});
test('the split market response leaves the universe to a versioned document, and old clients still get everything inline',async()=>{
 const {app,bearer}=await marketApp();
 const split=await(await app.request('/api/market?v=2')).json();
 assert.equal(split.universe,null);assert.match(split.universeVersion,/^[\w-]{16}$/);
 for(const key of STATIC_META)assert.equal(split.meta.data[key],undefined,`${key} is in the universe document`);
 assert.deepEqual(split.meta.data.risk,LEGACY_META.risk);assert.deepEqual(split.meta.data.starters,LEGACY_META.starters);assert.deepEqual(split.regions.map(r=>r.region),[10000002]);
 const doc=await app.request(`/api/market/universe?v=${split.universeVersion}`);assert.equal(doc.status,200);
 assert.match(doc.headers.get('Cache-Control'),/max-age=31536000, immutable/);assert.equal(doc.headers.get('Vary'),null);
 const universe=await doc.json();assert.equal(universe.version,split.universeVersion);assert.deepEqual(universe.universe,MAP);assert.deepEqual(universe.meta,{ores:LEGACY_META.ores,combat:LEGACY_META.combat,skills:LEGACY_META.skills});
 assert.equal((await app.request(`/api/market/universe?v=${split.universeVersion}`,{headers:{'If-None-Match':doc.headers.get('ETag')}})).status,304);
 assert.match((await app.request('/api/market/universe?v=old')).headers.get('Cache-Control'),/max-age=300/,'an unknown version is not cached for long');
 // Merged, the split view is exactly what an old client gets.
 const old=await(await app.request('/api/market')).json();
 const {universeVersion,...rest}=split;
 assert.deepEqual(old,{...rest,universe:universe.universe,meta:{...split.meta,data:{...universe.meta,...split.meta.data}}});
 const privateOld=await(await app.request('/api/market',{headers:{Authorization:`Bearer ${bearer}`}})).json();assert.deepEqual(privateOld.regions.map(r=>r.region),[10000002,10000020]);
 assert.ok(!JSON.stringify(universe).includes('Tash-Murkon'),'the public universe document holds no pilot region');
});
test('the universe version changes only when the map or the static meta changes; a run without static data keeps the last',async()=>{
 const {app,ingest}=await marketApp();const version=async()=>(await(await app.request('/api/market?v=2')).json()).universeVersion;
 const v1=await version();
 await ingest(structuredClone({region:1,data:MAP}));await ingest(structuredClone({region:0,data:{...LEGACY_META,generatedAt:'later',types:{}}}));
 assert.equal(await version(),v1,'same content, same version');
 await ingest({region:0,data:{types:{},recipesError:'Blueprint data unavailable'}});assert.equal(await version(),v1);
 assert.deepEqual((await(await app.request('/api/market')).json()).meta.data.ores,LEGACY_META.ores,'the last ores stay');
 await ingest({region:1,data:{...MAP,regions:{10000002:'The Forge',10000043:'Domain'}}});const v2=await version();assert.notEqual(v2,v1);
 await ingest({region:0,data:{types:{},ores:[{n:'Scordite',ore:1228}]}});const v3=await version();assert.notEqual(v3,v2);
 assert.deepEqual((await(await app.request(`/api/market/universe?v=${v3}`)).json()).meta.ores,[{n:'Scordite',ore:1228}]);
});
test('the market catalog is stored only when it changed and served as a versioned document',async()=>{
 const {app,ingest}=await marketApp();
 assert.equal((await app.request('/api/market/catalog')).status,404,'nothing stored yet');
 const catalog={groups:{1520:['Hardwiring',27],27:['Implants',0]},types:[[22107,'Genolution Core Augmentation CA-1',1520]]};
 const first=await ingest({doc:'catalog',data:structuredClone(catalog)});assert.equal(first.status,200);assert.deepEqual(await first.json(),{stored:'catalog',changed:true});
 const res=await app.request('/api/market/catalog');assert.equal(res.status,200);
 const body=await res.json();assert.match(body.version,/^[\w-]{16}$/);assert.deepEqual(body,{version:body.version,...catalog});
 assert.equal(res.headers.get('ETag'),`"c-${body.version}"`);assert.match(res.headers.get('Cache-Control'),/max-age=300/);
 assert.equal((await app.request('/api/market/catalog',{headers:{'If-None-Match':res.headers.get('ETag')}})).status,304);
 assert.match((await app.request(`/api/market/catalog?v=${body.version}`)).headers.get('Cache-Control'),/immutable/);
 const at=app.env.DB.raw.prepare("SELECT updated_at FROM market_docs WHERE name = 'catalog'").get().updated_at;
 assert.deepEqual(await(await ingest({doc:'catalog',data:structuredClone(catalog)})).json(),{stored:'catalog',changed:false},'same content: no write');
 assert.equal(app.env.DB.raw.prepare("SELECT updated_at FROM market_docs WHERE name = 'catalog'").get().updated_at,at);
 await ingest({doc:'catalog',data:{...catalog,types:[...catalog.types,[10228,'Zainou Beancounter Industry BX-802',1520]]}});
 assert.notEqual((await(await app.request('/api/market/catalog')).json()).version,body.version,'new content, new version');
 for(const data of [null,{groups:{},types:{}},{groups:{x:['A',0]},types:[]},{groups:{},types:[[1,'',2]]},{groups:{},types:[[1,'A']]},{groups:{1:['A',-1]},types:[]},{groups:{'':['A',0]},types:[]}])
  assert.equal((await ingest({doc:'catalog',data})).status,400,JSON.stringify(data));
 assert.equal((await app.request('/api/market/ingest',{method:'POST',body:JSON.stringify({doc:'catalog',data:catalog})})).status,401,'only the pipeline stores it');
 const tag=(await app.request('/api/market?v=2')).headers.get('ETag');await ingest({doc:'catalog',data:{...catalog,types:[]}});
 assert.equal((await app.request('/api/market?v=2',{headers:{'If-None-Match':tag}})).status,304,'a new catalog is not a new market view');
});
test('joinObjects splices JSON objects without parsing them',()=>{
 assert.deepEqual(JSON.parse(joinObjects('{"a":1}',null,'{}',' {"b":[1,2]} ','{"a":3}')),{a:3,b:[1,2]});assert.equal(joinObjects(),'{}');
});

// ---- Observability, pipeline signing, rate limits, Delete my data, freshness, cron (items 6 and 7) ----
const LOGS=[];logger.sink=line=>LOGS.push(line);
const signedHeaders=(secret,method,path,body='',now=Date.now())=>signPipelineRequest(secret,method,path,body,now);
const ingestSigned=async(app,body,{path='/api/market/ingest',now,tamper,secret='pipeline-secret'}={})=>{
 const text=JSON.stringify(body),headers=await signedHeaders(secret,'POST',path,text,now);
 return app.request('/api/market/ingest',{method:'POST',headers,body:tamper?text.replace('Forge','Fargo'):text});
};
test('the pipeline signs each request: ts|method|path|body digest within a 5 minute window',async()=>{
 const app=setup();app.env.PIPELINE_SECRET='pipeline-secret';const forge={region:10000002,data:{name:'The Forge',types:{}}};
 assert.equal((await ingestSigned(app,forge)).status,200);
 // Everything the signature covers is checked, and the old fixed token no longer works once PIPELINE_SECRET is set.
 assert.equal((await ingestSigned(app,forge,{now:Date.now()-6*60000})).status,401,'a replay after the window');
 assert.equal((await ingestSigned(app,forge,{now:Date.now()+6*60000})).status,401,'a timestamp from the future');
 assert.equal((await ingestSigned(app,forge,{now:Date.now()-4*60000})).status,200,'inside the window');
 assert.equal((await ingestSigned(app,forge,{tamper:true})).status,401,'another body');
 assert.equal((await ingestSigned(app,forge,{path:'/api/market/regions'})).status,401,'a signature made for another route');
 assert.equal((await ingestSigned(app,forge,{secret:'other'})).status,401);
 const legacy=await pipelineToken(app.env.EVE_CLIENT_SECRET);
 assert.equal((await app.request('/api/market/ingest',{method:'POST',headers:{Authorization:`Bearer ${legacy}`},body:JSON.stringify(forge)})).status,401,'the legacy token is refused');
 assert.equal((await app.request('/api/market/ingest',{method:'POST',body:JSON.stringify(forge)})).status,401);
 assert.equal((await app.request('/api/market/ingest',{method:'POST',headers:{'X-Pipeline-Timestamp':String(Date.now()),'X-Pipeline-Signature':'x'.repeat(43)},body:JSON.stringify(forge)})).status,401);
 // GETs are signed too (empty body).
 assert.equal((await app.request('/api/market/regions',{headers:await signedHeaders('pipeline-secret','GET','/api/market/regions')})).status,200);
 assert.equal((await app.request('/api/market/survey',{headers:await signedHeaders('pipeline-secret','GET','/api/market/regions')})).status,401);
});
test('without PIPELINE_SECRET the legacy token still works and logs a warning',async()=>{
 const app=setup();LOGS.length=0;const token=await pipelineToken(app.env.EVE_CLIENT_SECRET);
 const res=await app.request('/api/market/ingest',{method:'POST',headers:{Authorization:`Bearer ${token}`},body:JSON.stringify({region:10000002,data:{name:'The Forge',types:{}}})});
 assert.equal(res.status,200);assert.ok(LOGS.some(l=>JSON.parse(l).what==='pipeline-legacy-token'));
 // A request signed for a Worker that has no PIPELINE_SECRET is not accepted either.
 const text=JSON.stringify({region:10000002,data:{types:{}}});
 assert.equal((await app.request('/api/market/ingest',{method:'POST',headers:await signedHeaders('pipeline-secret','POST','/api/market/ingest',text),body:text})).status,401);
});
test('the pipeline script signs the way the Worker verifies',async()=>{
 const headers=await signPipelineRequest('s3cret','post','/api/market/ingest','{"a":"é"}',1762000000000);
 assert.equal(headers['X-Pipeline-Timestamp'],'1762000000000');
 assert.equal(headers['X-Pipeline-Signature'],createHmac('sha256','s3cret').update(`1762000000000|POST|/api/market/ingest|${createHash('sha256').update('{"a":"é"}').digest('base64url')}`).digest('base64url'));
});
test('ingest accepts only known regions and well-shaped data, and measures its body in bytes',async()=>{
 const app=setup();const token=await pipelineToken(app.env.EVE_CLIENT_SECRET);
 const send=body=>app.request('/api/market/ingest',{method:'POST',headers:{Authorization:`Bearer ${token}`},body:typeof body==='string'?body:JSON.stringify(body)});
 for(const region of [0,1,2,10000002,10000001,10000043,10001000,11000005])assert.equal((await send({region,data:region===1?{systems:{},stations:[]}:{types:{}}})).status,200,`region ${region}`);
 for(const region of [-1,3,999,10000000,10001001,10999999,12000000,2**40,1.5,'10000002',null])assert.equal((await send({region,data:{types:{}}})).status,400,`region ${region}`);
 assert.equal((await send({region:10000002,data:[]})).status,400);
 assert.equal((await send({region:10000002,data:{types:[]}})).status,400,'types must be an object');
 assert.equal((await send({region:10000002,data:{name:'x'.repeat(101),types:{}}})).status,400);
 assert.equal((await send({region:10000002,data:{types:Object.fromEntries(Array.from({length:INGEST_TYPES+1},(_,i)=>[i,{}]))}})).status,400,'too many types');
 assert.equal((await send({region:1,data:{systems:[]}})).status,400);
 assert.equal((await send({region:2,data:{done:[]}})).status,400);
 // 1,000,000 two-byte characters is under 1.9 million characters but over 1.9 million bytes.
 const big=JSON.stringify({region:10000002,data:{name:'é'.repeat(1000000)}});assert.ok(big.length<1900000&&new TextEncoder().encode(big).length>1900000);
 assert.equal((await send(big)).status,413);
 assert.equal((await send('not json')).status,400);
});
function limiter(allow){const keys=[];return {keys,limit:async({key})=>{keys.push(key);return {success:keys.length<=allow};}};}
test('rate limits are a no-op without the binding, fail open when it breaks, and answer 429 when it says no',async()=>{
 const app=setup();
 for(let i=0;i<30;i++)assert.equal((await app.request(`/auth/start?pilot=${id}`)).status,200);
 const page=await app.request(`/auth/start?pilot=${id}`),csrf=(await page.text()).match(/name="csrf" value="([^"]+)"/)[1],cookie=page.headers.get('Set-Cookie').split(';')[0];
 const post=()=>app.request('/auth/start',{method:'POST',headers:{Origin:'https://api.example',Cookie:cookie,'CF-Connecting-IP':'203.0.113.9'},body:new URLSearchParams({pilot:String(id),csrf,share:'yes'})});
 app.env.RATE_AUTH={limit:async()=>{throw new Error('binding down');}};assert.equal((await post()).status,303,'a broken binding never blocks');
 const auth=app.env.RATE_AUTH=limiter(1);assert.equal((await post()).status,303);
 const blocked=await post();assert.equal(blocked.status,429);assert.equal(blocked.headers.get('Retry-After'),'60');
 assert.deepEqual(auth.keys,['203.0.113.9','203.0.113.9'],'keyed by CF-Connecting-IP');
 assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM oauth_states').get().n,2,'a refused request writes nothing');
 // Public market reads share one limiter; the journal has its own, keyed by session.
 const market=app.env.RATE_MARKET=limiter(2);
 assert.equal((await app.request('/api/market',{headers:{'CF-Connecting-IP':'198.51.100.1'}})).status,200);
 assert.equal((await app.request('/api/market/universe')).status,404,'under the limit: the real answer (no universe stored yet)');
 assert.equal((await app.request('/api/market')).status,429);assert.equal((await app.request('/api/market/universe')).status,429);assert.equal((await app.request('/health/freshness')).status,429);
 assert.equal(market.keys[0],'198.51.100.1');assert.equal(market.keys[1],'unknown','no address header, still one shared key');
 const journal=setup();const b2=(await connect(journal)).bearer;
 const jl=journal.env.RATE_JOURNAL=limiter(1);const get=()=>journal.request('/api/journal?since=0',{headers:{Authorization:`Bearer ${b2}`}});
 assert.equal((await get()).status,200);assert.equal((await get()).status,429);assert.ok(!jl.keys.join().includes(b2),'the session token is not the key');assert.equal(new Set(jl.keys).size,1);
});
test('small endpoints cap their bodies',async()=>{
 const app=setup();const {bearer}=await connect(app);
 const page=await app.request(`/auth/start?pilot=${id}`),cookie=page.headers.get('Set-Cookie').split(';')[0];
 const start=await app.request('/auth/start',{method:'POST',headers:{Origin:'https://api.example',Cookie:cookie},body:'x'.repeat(5000)});assert.equal(start.status,413);
 const waypoints=body=>app.request('/api/waypoints',{method:'POST',headers:{Authorization:`Bearer ${bearer}`},body});
 assert.equal((await waypoints(JSON.stringify({systems:[30000142],pad:'é'.repeat(3000)}))).status,413,'3000 two-byte characters are 6000 bytes');
 assert.equal((await waypoints(JSON.stringify({systems:[30000142]}))).status,200);
});
test('the consent page names journal sync and the market scan, states the public sharing plainly, and leaves wing sharing unticked',async()=>{
 const app=setup();const text=await (await app.request(`/auth/start?pilot=${id}`)).text();
 assert.match(text,/Journal sync/);assert.match(text,/market of the region you are in/);assert.match(text,/visible on the public two-pilot dashboard, to anyone/);assert.match(text,/Delete my data/);
 assert.match(text,/<input type="checkbox" name="share" value="yes" required>/);
 const wing=text.match(/<input type="checkbox" name="wing"[^>]*>/)[0];assert.doesNotMatch(wing,/checked/);assert.doesNotMatch(wing,/required/);
 for(const box of ['wing3','alerts']){const tag=text.match(new RegExp(`<input type="checkbox" name="${box}"[^>]*>`))[0];assert.doesNotMatch(tag,/checked|required/,box);}
 assert.match(text,/Post my alerts \(skill queue, jobs ready, orders, contracts, losses, planet extractors\) to the wing's Discord channel\. No places are named\./);
 assert.match(text,/fit, blueprints[^<]*planetary colonies/);assert.match(text,/market orders[^<]*contracts, standings and ship losses/);
 const kept=setup();await connect(kept,{wing:false});assert.equal(kept.env.DB.raw.prepare('SELECT share_wing, share_alerts FROM pilots').get().share_alerts,0);
});
test('consent records the three choices separately; level 3 needs the wing box, alerts stand alone and reconnecting resets them',async()=>{
 const row=async o=>{const a=setup();await connect(a,o);return a.env.DB.raw.prepare('SELECT share_wing, share_alerts FROM pilots').get();};
 assert.deepEqual({...await row({wing:true,wing3:true,alerts:true})},{share_wing:3,share_alerts:1});
 assert.deepEqual({...await row({wing:true})},{share_wing:2,share_alerts:0});
 assert.deepEqual({...await row({wing:false,wing3:true})},{share_wing:0,share_alerts:0},'level 3 without the wing box shares nothing');
 assert.deepEqual({...await row({wing:false,alerts:true})},{share_wing:0,share_alerts:1});
 const again=setup();await connect(again,{wing:true,wing3:true,alerts:true});await connect(again,{wing:false});assert.deepEqual({...again.env.DB.raw.prepare('SELECT share_wing, share_alerts FROM pilots').get()},{share_wing:0,share_alerts:0});
});
test('Delete my data removes the journal, prefs, grant, pilot and sessions; goals and the wingmate stay',async()=>{
 const {app,a,b,call}=await wingRouteApp();
 assert.equal((await call(a,'POST',{changes:[{kind:'goal',id:'g1',base:0,record:goal},{kind:'entry',id:'e1',base:0,record:entry},{kind:'pref',id:explored.id,base:0,record:explored}]})).status,200);
 assert.equal((await call(b,'POST',{changes:[{kind:'entry',id:'e2',base:0,record:{...entry,id:'e2',pilot:'Decxus'}}]})).status,200);
 const forget=(bearer,body)=>app.request('/api/forget',{method:'POST',headers:{Authorization:`Bearer ${bearer}`},...(body?{body:JSON.stringify(body)}:{})});
 assert.equal((await app.request('/api/forget',{method:'POST'})).status,401);assert.equal((await app.request('/api/forget',{headers:{Authorization:`Bearer ${a}`}})).status,405);
 const before=app.calls.length;
 const res=await forget(a);assert.equal(res.status,200);assert.deepEqual(await res.json(),{forgotten:true,revoked:true,goals:false});
 assert.ok(app.calls.slice(before).some(c=>c.url.endsWith('/oauth/revoke')&&String(c.init.body).includes('private-rotating-refresh-token')),'EVE is asked to revoke the grant');
 const rows=app.env.DB.raw.prepare('SELECT kind, id, owner, data FROM journal ORDER BY rev').all();
 assert.ok(!rows.some(r=>r.id==='e1'&&r.data),'the entry is gone');assert.ok(!rows.some(r=>r.kind==='pref'&&r.data),'the prefs are gone');
 assert.ok(rows.some(r=>r.id==='g1'&&r.data&&r.owner===0),'the wing goal stays');assert.ok(rows.some(r=>r.id==='e2'&&r.data),'the wingmate\'s entry stays');
 assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM pilots WHERE character_id = ?').get(id).n,0);
 assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM sessions WHERE character_id = ?').get(id).n,0);
 assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM pilots WHERE character_id = ?').get(other).n,1);
 assert.equal((await app.request('/api/session',{headers:{Authorization:`Bearer ${a}`}})).status,401,'the session is gone');
 // Revs never go back, so the other pilot's device keeps its place.
 const next=await call(b,'POST',{changes:[{kind:'entry',id:'e3',base:0,record:{...entry,id:'e3',pilot:'Decxus'}}]});assert.ok(next.body.applied[0].rev>3);
});
test('Delete my data: wing goals go only when asked and confirmed, as tombstones the wingmate learns of',async()=>{
 const {app,a,b,call}=await wingRouteApp();
 await call(a,'POST',{changes:[{kind:'goal',id:'g1',base:0,record:goal},{kind:'entry',id:'e1',base:0,record:entry}]});
 const forget=body=>app.request('/api/forget',{method:'POST',headers:{Authorization:`Bearer ${a}`},body:JSON.stringify(body)});
 assert.equal((await forget({goals:true})).status,400,'unconfirmed');
 assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM pilots').get().n,2);
 assert.equal((await app.request('/api/forget',{method:'POST',headers:{Authorization:`Bearer ${a}`},body:'{nope'})).status,400);
 assert.equal((await forget({goals:true,confirm:true})).status,200);
 const seen=await call(b,'GET',null,'?since=0');assert.deepEqual(seen.body.records.map(r=>[r.id,r.record]),[['g1',null]],'the goal is a tombstone');
});
test('Delete my data waits for a running sync like Disconnect, and a pilot who never synced is still removed',async()=>{
 const app=setup();const {bearer}=await connect(app);
 app.env.DB.raw.prepare('UPDATE pilots SET sync_lock_until = ?').run(Date.now()+60000);
 const real=globalThis.setTimeout;globalThis.setTimeout=(fn)=>real(fn,0);
 try{assert.equal((await app.request('/api/forget',{method:'POST',headers:{Authorization:`Bearer ${bearer}`}})).status,409);}finally{globalThis.setTimeout=real;}
 assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM pilots').get().n,1,'nothing was deleted');
});
const age=(app,sql,...values)=>app.env.DB.raw.prepare(sql).run(...values);
async function freshApp(){
 const app=setup();await connect(app);const now=Date.now();
 age(app,'INSERT INTO market_snapshots (region_id, data, updated_at) VALUES (0, ?, ?), (10000002, ?, ?), (10000043, ?, ?)','{}',now-600000,'{}',now-300000,'{}',now-900000);
 age(app,"INSERT INTO market_docs (name, data, updated_at) VALUES ('activity', '{}', ?), ('universe', '{}', ?)",now-1200000,now-30*86400000);
 return app;
}
test('/health/freshness reports ages only, 200 when fresh',async()=>{
 const app=await freshApp();const res=await app.request('/health/freshness');assert.equal(res.status,200);
 const body=await res.json();assert.equal(body.ok,true);assert.deepEqual(body.problems,[]);
 assert.ok(Math.abs(body.market.metaAge-600)<5);assert.equal(body.market.hubs.count,2);assert.ok(Math.abs(body.market.hubs.oldestAge-900)<5);assert.ok(body.market.universeAge>86400,'an old universe document is not an outage');
 assert.ok(Math.abs(body.activityAge-1200)<5);assert.deepEqual(body.pilots.map(p=>[p.pilot,p.error]),[[1,false]]);assert.ok(body.pilots[0].syncAge<60);
 const text=JSON.stringify(body);for(const secret of [String(id),'Fiofka','30000142','Private ship'])assert.ok(!text.includes(secret),`${secret} stays out`);
 assert.deepEqual(Object.keys(body.pilots[0]).sort(),['error','pilot','syncAge']);
 assert.equal(res.headers.get('Cache-Control'),'no-store');
});
test('/health/freshness is 503 for old market data, an old activity sample, a pilot not synced for an hour or missing data',async()=>{
 const H=3600000,now=Date.now(),check=async(fix)=>{const app=await freshApp();fix(app);const res=await app.request('/health/freshness');return {status:res.status,body:await res.json()};};
 let r=await check(app=>age(app,'UPDATE market_snapshots SET updated_at = ? WHERE region_id = 0',now-3*H-60000));assert.equal(r.status,503);assert.deepEqual(r.body.problems,['market']);
 r=await check(app=>age(app,'UPDATE market_snapshots SET updated_at = ? WHERE region_id = 10000043',now-4*H));assert.deepEqual(r.body.problems,['market'],'a stale hub row counts as market data');
 r=await check(app=>age(app,"UPDATE market_docs SET updated_at = ? WHERE name = 'activity'",now-2*H-60000));assert.equal(r.status,503);assert.deepEqual(r.body.problems,['activity']);
 r=await check(app=>age(app,'UPDATE pilots SET updated_at = ?',now-H-60000));assert.equal(r.status,503);assert.deepEqual(r.body.problems,['pilot 1']);
 r=await check(app=>age(app,'UPDATE pilots SET updated_at = NULL'));assert.deepEqual(r.body.problems,['pilot 1'],'never synced');
 r=await check(app=>age(app,"DELETE FROM market_docs WHERE name = 'activity'"));assert.deepEqual(r.body.problems,['activity']);assert.equal(r.body.activityAge,null);
 r=await check(app=>age(app,'DELETE FROM market_snapshots'));assert.deepEqual(r.body.problems,['market']);
 r=await check(app=>age(app,'UPDATE pilots SET last_error = ?','Some EVE data could not be refreshed.'));assert.equal(r.status,200);assert.equal(r.body.pilots[0].error,true,'an error flag alone is not an outage');
 r=await check(app=>age(app,'UPDATE pilots SET updated_at = ?, grant_revoked_at = ?',now-5*H,now));assert.equal(r.status,200,'a revoked grant waits for the pilot to reconnect');assert.equal(r.body.pilots[0].error,true);
 // No pilot connected: nothing to be late.
 r=await check(app=>age(app,'DELETE FROM pilots'));assert.equal(r.status,200);assert.deepEqual(r.body.pilots,[]);
});
test('the daily cron cleans up, any other cron syncs, and each logs one structured line',async()=>{
 const app=setup();await connect(app);sampled(app);
 const raw=app.env.DB.raw;raw.prepare('INSERT INTO sessions (token_hash, character_id, expires_at) VALUES (?, ?, ?)').run('old',id,1);raw.prepare('INSERT INTO oauth_states (state_hash, payload, expires_at) VALUES (?, ?, ?)').run('old','x',1);
 raw.prepare("INSERT INTO journal (kind, id, owner, data, rev, updated_at, updated_by) VALUES ('entry','dead',?,NULL,1,0,?),('entry','top',?,NULL,2,0,?)").run(id,id,id,id);
 LOGS.length=0;const before=app.calls.length;
 const daily=await scheduled({cron:DAILY_CRON,scheduledTime:Date.now()},app.env,Date.now(),app.fetchImpl);
 assert.deepEqual(daily,{job:'cleanup'});assert.equal(app.calls.length,before,'cleanup asks EVE for nothing');
 assert.equal(raw.prepare('SELECT COUNT(*) AS n FROM sessions WHERE token_hash = ?').get('old').n,0);assert.equal(raw.prepare('SELECT COUNT(*) AS n FROM oauth_states').get().n,0);
 assert.deepEqual(raw.prepare('SELECT id FROM journal').all().map(r=>r.id),['top'],'old tombstones go, the newest stays');
 assert.equal(raw.prepare('SELECT COUNT(*) AS n FROM sessions WHERE token_hash != ?').get('old').n>0,true,'live sessions stay');
 // The 5 minute cron no longer deletes.
 raw.prepare('INSERT INTO sessions (token_hash, character_id, expires_at) VALUES (?, ?, ?)').run('old2',id,1);
 const sync=await scheduled({cron:'*/5 * * * *',scheduledTime:Date.now()},app.env,Date.now(),app.fetchImpl);
 assert.deepEqual(sync,{job:'sync',pilot:'ok'});assert.equal(raw.prepare('SELECT COUNT(*) AS n FROM sessions WHERE token_hash = ?').get('old2').n,1);
 const events=LOGS.map(l=>JSON.parse(l));assert.deepEqual(events.map(e=>[e.e,e.job]),[['cron','cleanup'],['cron','sync']]);
 for(const e of events)assert.equal(typeof e.ms,'number');
});
test('cron logs say which job ran and whether the pilot sync and the kills sample worked, and never who or where',async()=>{
 const T0=Date.parse('2026-11-14T12:00:00Z');
 const app=setup({feeds:{kills:[{system_id:30000142,ship_kills:3,pod_kills:0,npc_kills:1}],jumps:[{system_id:30000142,ship_jumps:9}],modified:T0,expires:T0+3600000}});await connect(app);
 LOGS.length=0;
 assert.deepEqual(await scheduled({cron:'*/5 * * * *'},app.env,T0,app.fetchImpl),{job:'sample',kills:'ok'},'no sample stored yet: the first run samples');
 const down=setup({feeds:{fail:'kills',kills:[],jumps:[],modified:T0,expires:T0+3600000}});
 assert.deepEqual(await scheduled({cron:'*/5 * * * *'},down.env,T0,down.fetchImpl),{job:'sample',kills:'failed'});
 const failing=setup({revoked:true});await connect(failing);sampled(failing);
 failing.env.DB.raw.prepare('UPDATE pilots SET sync_lock_until = 0, updated_at = 0, last_error = NULL, credentials = ?').run(await encrypt({accessToken:'a',refreshToken:'r',expires:1,scopes:[]},failing.env.TOKEN_ENCRYPTION_KEY,P));
 assert.deepEqual(await scheduled({cron:'*/5 * * * *'},failing.env,Date.now(),failing.fetchImpl),{job:'sync',pilot:'failed'});
 const text=LOGS.join('\n');for(const secret of [String(id),'Fiofka','30000142','private-rotating','Bearer'])assert.ok(!text.includes(secret),`${secret} stays out of the logs`);
 const empty=setup();sampled(empty);assert.deepEqual(await scheduled({cron:'*/5 * * * *'},empty.env,Date.now(),empty.fetchImpl),{job:'sync',pilot:'none'});
 const boom=setup();boom.env.DB={prepare(){throw new Error('db down');},batch(){throw new Error('db down');}};LOGS.length=0;
 await assert.rejects(scheduled({cron:DAILY_CRON},boom.env));assert.equal(JSON.parse(LOGS[0]).failed,true);
});
test('each request logs its route, status and duration, and nothing about who or where',async()=>{
 const app=setup();const {bearer}=await connect(app);LOGS.length=0;
 await app.request('/health');await app.request(`/api/journal?since=0&secret=zzz`,{headers:{Authorization:`Bearer ${bearer}`,'CF-Connecting-IP':'203.0.113.7'}});await app.request('/api/session',{headers:{Authorization:'Bearer nope'}});await app.request('/some/odd/path/with-token-abc');
 const events=LOGS.map(l=>JSON.parse(l));
 assert.deepEqual(events.map(e=>[e.route,e.status]),[['/health',200],['/api/journal',200],['/api/session',401],['other',404]]);
 for(const e of events){assert.deepEqual(Object.keys(e).sort(),['e','method','ms','route','status']);assert.equal(typeof e.ms,'number');}
 const text=LOGS.join('\n');for(const secret of [bearer,'zzz','203.0.113.7','token-abc',String(id)])assert.ok(!text.includes(secret),`${secret} stays out`);
});
test('migration 0008 indexes the cleanup and Delete my data lookups',async()=>{
 const app=setup();const names=app.env.DB.raw.prepare("SELECT name FROM sqlite_master WHERE type = 'index'").all().map(r=>r.name);
 for(const n of ['oauth_states_expiry','sessions_character','journal_owner','journal_tombstones'])assert.ok(names.includes(n),n);
});

// ── Orders, contracts, losses, blueprints, planets, standings, the current fit and Discord alerts ──
const NEW_SCOPES=['esi-markets.read_character_orders.v1','esi-contracts.read_character_contracts.v1','esi-killmails.read_killmails.v1','esi-characters.read_blueprints.v1','esi-planets.manage_planets.v1','esi-characters.read_standings.v1'];
const hoursFromNow=h=>new Date(Date.now()+h*3600000).toISOString();
const WEBHOOK='https://discord.com/api/webhooks/123456/abc-DEF_ghi';
const expire=async app=>{const row=app.env.DB.raw.prepare('SELECT * FROM pilots').get();const c=await decrypt(row.credentials,app.env.TOKEN_ENCRYPTION_KEY,P);c.expires=0;app.env.DB.raw.prepare('UPDATE pilots SET credentials = ?, updated_at = 0, sync_lock_until = 0').run(await encrypt(c,app.env.TOKEN_ENCRYPTION_KEY,P));};
const readyJob=(job_id,extra={})=>({job_id,activity_id:1,blueprint_type_id:1234,product_type_id:605,runs:1,status:'ready',end_date:hoursFromNow(-1),...extra});
test('the new scopes are requested, optional, and a pilot without them keeps working',async()=>{
 for(const scope of NEW_SCOPES){assert.ok(REQUESTED_SCOPES.includes(scope),scope);assert.ok(!SCOPES.includes(scope),`${scope} is not required`);}
 const app=setup({scopes:REQUESTED_SCOPES.filter(s=>!NEW_SCOPES.includes(s))});await connect(app);
 const got=snap(app);assert.equal(got.skills.total_sp,125000);
 for(const key of ['orders','orderHistory','contracts','killmails','blueprints','planets','standings'])assert.deepEqual(got.operations[key],{permission:false},key);
 assert.ok(!app.calls.some(c=>/\/(orders|contracts|killmails|blueprints|planets|standings)\//.test(c.url)),'nothing is asked without the scope');
});
test('a sync keeps compact orders, history, contracts, losses, blueprints, planets and standings, and only the ship\'s own items',async()=>{
 const issued=hoursFromNow(-48);
 const app=setup({
  fit:[{type_id:2977,quantity:1,location_id:1001,location_flag:'HiSlot0'},{type_id:5973,quantity:1,location_id:1001,location_flag:'MedSlot0'},{type_id:2454,quantity:2,location_id:1001,location_flag:'DroneBay'},{type_id:34,quantity:900,location_id:1002,location_flag:'HiSlot0'},{type_id:34,quantity:5,location_id:1001,location_flag:'Cargo'}],
  orders:[{order_id:1,type_id:34,location_id:60003760,region_id:10000002,is_buy_order:false,price:5.5,volume_remain:10,volume_total:50,issued,duration:90,range:'region',min_volume:1,escrow:0,junk:'x'}],
  history:[{order_id:2,type_id:35,location_id:60003760,region_id:10000002,is_buy_order:true,price:9,volume_remain:0,volume_total:10,issued,duration:30,range:'station'},{order_id:3,type_id:35,price:9,volume_remain:5,volume_total:10,issued:hoursFromNow(-24*80),duration:30,state:'expired'}],
  contracts:[{contract_id:7,type:'courier',status:'outstanding',issuer_id:id,assignee_id:0,date_issued:issued,date_expired:hoursFromNow(10),reward:1e6,collateral:5e7,volume:100,start_location_id:60003760,end_location_id:60000001,days_to_complete:3,availability:'public',title:'Haul'},{contract_id:8,type:'item_exchange',status:'deleted',issuer_id:id,date_issued:issued,date_expired:hoursFromNow(10)}],
  kills:[{killmail_id:1,killmail_hash:'aaa'},{killmail_id:2,killmail_hash:'bbb'}],
  blueprints:[{item_id:1,type_id:1234,quantity:-1,runs:-1,material_efficiency:10,time_efficiency:20},{item_id:2,type_id:1234,quantity:-2,runs:5,material_efficiency:0,time_efficiency:0}],
  planets:[{planet_id:40000001,planet_type:'lava',solar_system_id:30000142,upgrade_level:3,num_pins:4,last_update:issued}],
  standings:[{from_id:500001,from_type:'faction',standing:0.5},{from_id:3009,from_type:'agent',standing:-3.4}]});
 await connect(app);const got=snap(app).operations;
 assert.deepEqual(got.fit.value,{ship:1001,items:[[2977,'HiSlot0',1],[5973,'MedSlot0',1],[2454,'DroneBay',2],[34,'Cargo',5]]},'items of the ship only, no full asset list');
 assert.equal(got.orders.value[0].junk,undefined);assert.equal(got.orders.value[0].price,5.5);
 assert.deepEqual(got.orderHistory.value.map(o=>o.order_id),[2],'history older than 30 days is dropped');
 assert.deepEqual(got.contracts.value.map(c=>c.contract_id),[7]);assert.equal(got.contracts.value[0].collateral,5e7);
 assert.deepEqual(got.killmails.value.losses.map(l=>l.id),[1],'losses are the kills whose victim is the pilot');assert.deepEqual(got.killmails.value.seen,[2]);assert.deepEqual(got.killmails.value.kills,[]);
 assert.equal(got.killmails.value.losses[0].corp,1000044);assert.equal(got.killmails.value.losses[0].attackers,2);
 assert.deepEqual(got.blueprints.value.types,[[1234,1,1,10,20,5]]);
 assert.equal(got.planets.value.planets[0].pins.ext[0][0],2268);assert.equal(got.planets.value.planets[0].pins.fac[0],121);
 assert.deepEqual(got.standings.value[0],[3009,'agent',-3.4]);
 const session=await(await app.request('/api/session',{headers:{Authorization:`Bearer ${(await connect(app)).bearer}`}})).json();
 for(const k of ['events','names','cursor','esi'])assert.equal(session[k],undefined,`${k} stays on the Worker`);
 assert.ok(JSON.stringify(got).length<60000,'the snapshot stays small');
});
test('killmails are read once: a later sync asks only for the ones it has not seen',async()=>{
 const options={kills:[{killmail_id:1,killmail_hash:'aaa'}],cache:{ttl:()=>-1000}},app=setup(options);await connect(app);
 const detail=()=>app.calls.filter(c=>/\/killmails\/\d+\/\w+\/$/.test(c.url)).length;assert.equal(detail(),1);
 options.kills=[{killmail_id:3,killmail_hash:'ccc'},{killmail_id:1,killmail_hash:'aaa'}];await expire(app);await syncPilot(id,app.env,app.fetchImpl,{force:true});
 assert.equal(detail(),2,'only the new one');assert.deepEqual(snap(app).operations.killmails.value.losses.map(l=>l.id).sort(),[1,3]);
});
test('kills the pilot attacked are kept beside the losses, and losses stored before that are upgraded once without the ETag',async()=>{
 const attack=kid=>({killmail_id:kid,killmail_time:new Date(Date.now()-kid*60000).toISOString(),solar_system_id:30000142,victim:{ship_type_id:587,character_id:9000000001,corporation_id:98000001,damage_taken:900},attackers:[{character_id:id,damage_done:900,ship_type_id:11198,final_blow:true,corporation_id:1000044}]});
 const options={kills:[{killmail_id:2,killmail_hash:'bbb'}],killmail:attack,cache:{ttl:()=>-1000}},app=setup(options);await connect(app);
 const km=snap(app).operations.killmails.value;assert.deepEqual(km.kills.map(k=>[k.id,k.hash,k.character_id,k.dealt,k.final]),[[2,'bbb',9000000001,900,true]]);assert.deepEqual(km.losses,[]);
 // An old value: losses and seen, no kills. The next sync reads the list without If-None-Match and the kill again.
 const stored=snap(app);stored.operations.killmails.value={losses:[],seen:[2],wait:[]};
 app.env.DB.raw.prepare('UPDATE pilots SET snapshot = ? WHERE character_id = ?').run(JSON.stringify(stored),id);
 const before=app.calls.length;await expire(app);await syncPilot(id,app.env,app.fetchImpl,{force:true});
 const list=app.calls.slice(before).filter(c=>c.url.includes('/killmails/recent/'));assert.equal(list.length,1);assert.equal(list[0].init?.headers?.['If-None-Match'],undefined);
 assert.deepEqual(snap(app).operations.killmails.value.kills.map(k=>k.id),[2]);
});
test('the 50 subrequest limit holds in the worst case: token refresh, 20 asset pages, 10 new killmails, 12 planets, alerts to send',async()=>{
 const T0=Date.now();
 const options={assetPages:25,posts:[],typeNames:{605:'Venture',1234:'Venture Blueprint'},
  jobs:Array.from({length:8},(_,i)=>readyJob(i+1,{activity_id:5,product_type_id:1234})),
  kills:Array.from({length:10},(_,i)=>({killmail_id:i*2+1,killmail_hash:`h${i}`})),
  planets:Array.from({length:12},(_,i)=>({planet_id:40000001+i,planet_type:'lava',solar_system_id:30000142,upgrade_level:3,num_pins:4,last_update:hoursFromNow(-2)})),
  orders:[{order_id:1,type_id:34,location_id:60003760,region_id:10000002,is_buy_order:false,price:5.5,volume_remain:10,volume_total:50,issued:hoursFromNow(-48),duration:90}],
  contracts:[{contract_id:7,type:'courier',status:'outstanding',issuer_id:id,date_issued:hoursFromNow(-48),date_expired:hoursFromNow(5)}],
  blueprints:[{item_id:1,type_id:1234,quantity:-1,runs:-1,material_efficiency:10,time_efficiency:20}],standings:[{from_id:1,from_type:'faction',standing:1}]};
 const app=setup(options);app.env.DISCORD_WEBHOOK_URL=WEBHOOK;await connect(app);
 sampled(app);
 let worst=0;const seen=new Set();
 for(let run=0;run<8;run++){
  await expire(app);app.env.DB.raw.exec('DELETE FROM alerts'); // every alert is due again, and the access token must be refreshed
  const before=app.calls.length;await scheduledSync(app.env,app.fetchImpl,T0+run*SYNC_EVERY);
  const used=app.calls.length-before;worst=Math.max(worst,used);assert.ok(used<=50,`run ${run} made ${used} subrequests`);
  const ops=snap(app).operations;for(const key of Object.keys(ops))if(ops[key].value!==undefined)seen.add(key);
 }
 assert.ok(worst>=44,`the scenario really is a worst case (${worst})`);
 for(const key of ['orders','orderHistory','contracts','killmails','blueprints','planets','standings','fit'])assert.ok(seen.has(key),`${key} arrives within a few runs`);
 assert.equal(snap(app).operations.killmails.value.wait.length,0,'every killmail detail is read in the end');
 assert.ok(snap(app).operations.planets.value.planets.every(p=>p.pins),'every planet\'s pins are read in the end');
});
test('a stored cursor past the last extra wraps instead of failing',async()=>{
 const app=setup({});await connect(app);const first=snap(app);assert.ok(Number.isInteger(first.cursor));
 app.env.DB.raw.prepare('UPDATE pilots SET snapshot = ?').run(JSON.stringify({...first,cursor:99}));await expire(app);
 assert.equal((await syncPilot(id,app.env,app.fetchImpl,{force:true})).last_error,null);
});
test('contract items are read on demand, only for the caller\'s own contracts',async()=>{
 const app=setup({contracts:[{contract_id:7,type:'item_exchange',status:'outstanding',issuer_id:id,date_issued:hoursFromNow(-1),date_expired:hoursFromNow(48),price:1000}],contractItems:[{type_id:34,quantity:100,is_included:true,record_id:1,junk:1}]});
 const {bearer}=await connect(app);const headers={Authorization:`Bearer ${bearer}`};
 assert.equal((await app.request('/api/contract-items?id=7')).status,401);
 assert.ok(!app.calls.some(c=>/contracts\/7\/items/.test(c.url)),'the cron never reads items');
 const ok=await(await app.request('/api/contract-items?id=7',{headers})).json();assert.deepEqual(ok,{contractId:7,items:[{type_id:34,quantity:100,is_included:true}]});
 assert.equal((await app.request('/api/contract-items?id=8',{headers})).status,404,'not in the pilot\'s list');
 assert.equal((await app.request('/api/contract-items?id=abc',{headers})).status,400);
 assert.equal(app.calls.filter(c=>/contracts\/8\/items/.test(c.url)).length,0,'a stranger\'s contract id never reaches ESI');
 assert.equal(app.env.DB.raw.prepare('SELECT sync_lock_until AS l FROM pilots').get().l,0,'the lock is released');
 const courier=setup({contracts:[{contract_id:9,type:'courier',status:'outstanding',issuer_id:id,date_issued:hoursFromNow(-1),date_expired:hoursFromNow(48)}]});const c=await connect(courier);
 assert.deepEqual(await(await courier.request('/api/contract-items?id=9',{headers:{Authorization:`Bearer ${c.bearer}`}})).json(),{contractId:9,items:[]},'a courier contract has none');
 const old=setup({scopes:REQUESTED_SCOPES.filter(s=>!NEW_SCOPES.includes(s))});const o=await connect(old);
 old.env.DB.raw.prepare('UPDATE pilots SET snapshot = ?').run(JSON.stringify({operations:{contracts:{permission:true,value:[{contract_id:5}]}}}));
 assert.equal((await old.request('/api/contract-items?id=5',{headers:{Authorization:`Bearer ${o.bearer}`}})).status,403,'without the contracts scope');
});
test('the wing summary carries the current fit only at consent level 3',async()=>{
 const app=setup({fit:[{type_id:2977,quantity:1,location_id:1001,location_flag:'HiSlot0'}]});const {bearer}=await connect(app,{wing3:true});
 const wing=async()=>(await(await app.request('/api/wing',{headers:{Authorization:`Bearer ${bearer}`}})).json()).pilots[0];
 app.env.DB.raw.prepare('UPDATE pilots SET share_wing = 3').run();assert.deepEqual((await wing()).fit,{ship:1001,items:[[2977,'HiSlot0',1]]});
 app.env.DB.raw.prepare('UPDATE pilots SET share_wing = 1').run();assert.equal((await wing()).fit.ship,1001,'the pilot always sees their own');
 // The other pilot, on level 2, sees ship and location but not the fit.
 app.env.DB.raw.prepare("INSERT INTO pilots (character_id,name,credentials,snapshot,share_wing) VALUES (2124815118,'Decxus','x',?,2)").run(JSON.stringify({operations:{ship:{value:{ship_type_id:1}},fit:{value:{ship:1,items:[]}}}}));
 const other=(await(await app.request('/api/wing',{headers:{Authorization:`Bearer ${bearer}`}})).json()).pilots.find(x=>x.name==='Decxus');assert.ok(other.ship);assert.equal(other.fit,undefined);
 const text=JSON.stringify(await(await app.request('/api/public/pilots')).json());assert.ok(!text.includes('2977'),'never public');
});
test('the wing summary carries blueprints and planets only at consent level 3, and never publicly',async()=>{
 const app=setup({blueprints:[{item_id:1,type_id:1234,quantity:-1,runs:-1,material_efficiency:10,time_efficiency:20,location_id:60003760}],planets:[{planet_id:40000001,planet_type:'lava',solar_system_id:30000142,upgrade_level:3,num_pins:4,last_update:hoursFromNow(-2)}]});const {bearer}=await connect(app,{wing3:true});
 const wing=async()=>(await(await app.request('/api/wing',{headers:{Authorization:`Bearer ${bearer}`}})).json()).pilots[0];
 app.env.DB.raw.prepare('UPDATE pilots SET share_wing = 3').run();const w=await wing();
 assert.deepEqual(w.blueprints.types,[[1234,1,0,10,20,0,60003760]]);assert.equal(w.planets.planets[0].type,'lava');
 const text=JSON.stringify(await(await app.request('/api/public/pilots')).json());assert.ok(!text.includes('1234')&&!text.includes('lava'),'never public');
 // Another pilot's consent level 1 leaves both out, and level 2 (agreed before blueprints and planets were shared) too.
 app.env.DB.raw.prepare("INSERT INTO pilots (character_id,name,credentials,snapshot,share_wing) VALUES (2124815118,'Decxus','x',?,1)").run(JSON.stringify({operations:{wallet:{value:1},blueprints:{value:{types:[[1,1,0,0,0,0]]}},planets:{value:{planets:[{id:1}]}}}}));
 const list=(await(await app.request('/api/wing',{headers:{Authorization:`Bearer ${bearer}`}})).json()).pilots,other=list.find(x=>x.name==='Decxus');
 assert.equal(other.wallet,1);assert.equal(other.blueprints,undefined);assert.equal(other.planets,undefined);
 app.env.DB.raw.prepare('UPDATE pilots SET share_wing = 2 WHERE character_id = 2124815118').run();
 const two=(await(await app.request('/api/wing',{headers:{Authorization:`Bearer ${bearer}`}})).json()).pilots.find(x=>x.name==='Decxus');assert.equal(two.blueprints,undefined);assert.equal(two.planets,undefined);
 app.env.DB.raw.prepare('UPDATE pilots SET share_wing = 3 WHERE character_id = 2124815118').run();
 assert.ok((await(await app.request('/api/wing',{headers:{Authorization:`Bearer ${bearer}`}})).json()).pilots.find(x=>x.name==='Decxus').blueprints);
});
const alertApp=async(options={})=>{
 const o={posts:[],typeNames:{1234:'Venture Blueprint',34:'Tritanium',605:'Venture'},...options},app=setup(o);app.posts=o.posts;app.env.DISCORD_WEBHOOK_URL=WEBHOOK;await connect(app,{alerts:true});app.env.DB.raw.exec('DELETE FROM alerts');return app;
};
test('Discord alerts: one message per new event, never repeated, and no place names',async()=>{
 const {sendAlerts}=await import('../worker/alerts.js');
 const app=await alertApp({
  jobs:[readyJob(1,{activity_id:5,product_type_id:1234,station_id:60003760})],
  contracts:[{contract_id:7,type:'courier',status:'outstanding',issuer_id:id,date_issued:hoursFromNow(-48),date_expired:hoursFromNow(5),start_location_id:60003760}]});
 const first=await sendAlerts(app.env,app.fetchImpl);
 const texts=app.posts?.map(p=>p.content)||[];
 assert.equal(first.sent,3,texts.join('|'));
 assert.ok(texts.includes("Fiofka's job (Venture blueprint copy) is ready"),texts.join('|'));
 assert.ok(texts.some(t=>/^Fiofka's courier contract expires in \d+ h$/.test(t)),texts.join('|'));
 assert.ok(texts.some(t=>/^Fiofka's skill queue ends in \d+ h$/.test(t)),texts.join('|'));
 for(const t of texts)for(const place of ['Jita','60003760','30000142','Forge','Caldari'])assert.ok(!t.includes(place),`${place} stays out of "${t}"`);
 assert.equal((await sendAlerts(app.env,app.fetchImpl)).sent,0,'the same events are not sent twice');
 assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM alerts').get().n,3);
});
test('Discord alerts: an extractor that ran out is reported once, with the planet type and no place',async()=>{
 const {sendAlerts}=await import('../worker/alerts.js');
 const app=await alertApp({planets:[{planet_id:40000001,planet_type:'lava',solar_system_id:30000142,upgrade_level:3,num_pins:4,last_update:hoursFromNow(-2)},{planet_id:40000002,planet_type:'gas',solar_system_id:30000142,upgrade_level:3,num_pins:4,last_update:hoursFromNow(-2)}],
  planetPins:{links:[],pins:[{pin_id:1,extractor_details:{product_type_id:2268,heads:[{head_id:1}]},expiry_time:hoursFromNow(-5)},{pin_id:2,extractor_details:{product_type_id:2268,heads:[]},expiry_time:hoursFromNow(48)}],routes:[]}});
 await sendAlerts(app.env,app.fetchImpl);
 const texts=app.posts.map(p=>p.content).filter(t=>/extractor/.test(t));
 assert.deepEqual(texts.sort(),["Fiofka's extractor on a gas planet expired","Fiofka's extractor on a lava planet expired"]);
 for(const t of texts)for(const place of ['Jita','30000142','40000001','Forge'])assert.ok(!t.includes(place),t);
 assert.equal((await sendAlerts(app.env,app.fetchImpl)).sent,0,'not repeated');
});
test('Discord alerts: an empty queue, an outbid order, orders that ended, contracts that moved and a new loss',async()=>{
 const {sendAlerts}=await import('../worker/alerts.js');
 const old=hoursFromNow(-48),order=(order_id,extra={})=>({order_id,type_id:34,location_id:60003760,region_id:10000002,is_buy_order:false,price:7,volume_remain:10,volume_total:50,issued:old,duration:90,...extra});
 const options={posts:[],typeNames:{34:'Tritanium',605:'Venture'},orders:[order(1),order(2,{price:5})],kills:[],contracts:[{contract_id:7,type:'item_exchange',status:'outstanding',issuer_id:id,date_issued:old,date_expired:hoursFromNow(200)}]};
 const app=setup(options);app.env.DISCORD_WEBHOOK_URL=WEBHOOK;await connect(app,{alerts:true});
 // The stored market says Tritanium sells at 5 in Jita: order 1 (7) is outbid, order 2 (5) is the best price.
 app.env.DB.raw.prepare('INSERT INTO market_snapshots (region_id, data, updated_at) VALUES (?, ?, ?)').run(10000002,JSON.stringify({name:'The Forge',types:{34:{d:1,s:[[60003760,5,100]],b:[]}}}),Date.now());
 app.env.DB.raw.prepare("UPDATE pilots SET snapshot = json_set(snapshot, '$.queue', json('[]'))").run();
 app.env.DB.raw.exec('DELETE FROM alerts');
 await sendAlerts(app.env,app.fetchImpl);
 const first=options.posts.splice(0).map(p=>p.content);
 assert.ok(first.includes("Fiofka's skill queue is empty"),first.join('|'));
 assert.ok(first.includes("Fiofka's sell order for Tritanium was outbid"),first.join('|'));
 assert.equal(first.filter(t=>/outbid/.test(t)).length,1,'only the order that is not the best');
 // Next sync: order 1 filled (in history), order 2 gone with no history, the contract accepted, a new loss.
 options.orders=[];options.history=[{...order(1),volume_remain:0}];options.contracts=[{contract_id:7,type:'item_exchange',status:'in_progress',issuer_id:id,date_issued:old,date_expired:hoursFromNow(200)}];options.kills=[{killmail_id:1,killmail_hash:'aaa'}];
 await expire(app);await syncPilot(id,app.env,app.fetchImpl,{force:true});
 await sendAlerts(app.env,app.fetchImpl);
 const second=options.posts.splice(0).map(p=>p.content);
 assert.ok(second.includes("Fiofka's sell order for Tritanium filled"),second.join('|'));
 assert.ok(second.includes("Fiofka's item exchange contract was accepted"),second.join('|'));
 assert.ok(second.includes('Fiofka lost a Venture'),second.join('|'));
 assert.ok(!second.some(t=>/outbid/.test(t)),'orders that are gone are not outbid');
 for(const t of [...first,...second])assert.ok(!/Jita|Forge|30000142/.test(t),t);
});
test('Discord alerts do nothing without the secret, reject a bad URL, release a key when the post fails, and cap a run',async()=>{
 const {sendAlerts,MAX_ALERTS}=await import('../worker/alerts.js');
 const plain=setup({posts:[],jobs:[readyJob(1)]});await connect(plain,{alerts:true});
 const before=plain.calls.length;assert.deepEqual(await sendAlerts(plain.env,plain.fetchImpl),{sent:0,skipped:true});assert.equal(plain.calls.length,before,'no request at all');
 plain.env.DISCORD_WEBHOOK_URL='https://evil.example/hook';assert.equal((await sendAlerts(plain.env,plain.fetchImpl)).sent,0);assert.equal(plain.calls.length,before);
 const down=await alertApp({webhookStatus:500,jobs:[readyJob(1)]});
 const r=await sendAlerts(down.env,down.fetchImpl);assert.equal(r.sent,0);assert.equal(r.failed,1);assert.equal(down.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM alerts').get().n,0,'a failed post can be tried again');
 const many=await alertApp({jobs:Array.from({length:9},(_,i)=>readyJob(i+1))});
 assert.equal((await sendAlerts(many.env,many.fetchImpl)).sent,MAX_ALERTS);assert.equal((await sendAlerts(many.env,many.fetchImpl)).sent,MAX_ALERTS,'the rest follows on the next runs');
});
test('the cron sends alerts after its sync, and a failing webhook never fails the run',async()=>{
 const app=await alertApp({jobs:[readyJob(1)]});sampled(app);
 app.env.DB.raw.exec('UPDATE pilots SET updated_at = 0');
 const result=await scheduled({cron:'*/5 * * * *'},app.env,Date.now(),app.fetchImpl);
 assert.equal(result.job,'sync');assert.ok(result.alerts>=1);
 assert.ok(!/Fiofka|Venture/.test(JSON.stringify(result)),'the cron log names nobody');
 const bad=await alertApp({webhookStatus:500,jobs:[readyJob(1)]});sampled(bad);bad.env.DB.raw.exec('UPDATE pilots SET updated_at = 0');
 assert.equal((await scheduled({cron:'*/5 * * * *'},bad.env,Date.now(),bad.fetchImpl)).job,'sync');
});
test('the daily cleanup purges alert keys older than 30 days',async()=>{
 const app=setup();const now=Date.now();
 app.env.DB.raw.prepare('INSERT INTO alerts (key, sent_at) VALUES (?, ?)').run('old',now-31*86400000);app.env.DB.raw.prepare('INSERT INTO alerts (key, sent_at) VALUES (?, ?)').run('new',now-86400000);
 await cleanup(app.env,now);assert.deepEqual(app.env.DB.raw.prepare('SELECT key FROM alerts').all().map(r=>r.key),['new']);
});
test('/api/market?v=2 and v1 are revalidated, never served from the browser cache; the versioned universe stays immutable',async()=>{
 const {app,bearer}=await marketApp();
 for(const path of ['/api/market?v=2','/api/market']){
  const open=await app.request(path),signed=await app.request(path,{headers:{Authorization:`Bearer ${bearer}`}});
  assert.equal(open.headers.get('Cache-Control'),'public, no-cache',path);assert.equal(signed.headers.get('Cache-Control'),'private, no-cache',path);
  const again=await app.request(path,{headers:{'If-None-Match':open.headers.get('ETag')}});assert.equal(again.status,304);assert.equal(again.headers.get('Cache-Control'),'public, no-cache');
 }
 const version=(await(await app.request('/api/market?v=2')).json()).universeVersion;
 assert.match((await app.request(`/api/market/universe?v=${version}`)).headers.get('Cache-Control'),/immutable/);
});
test('Discord alerts: a pilot who did not tick the alerts box gets no posts, and the consenting one still does',async()=>{
 const {sendAlerts}=await import('../worker/alerts.js');
 const app=await alertApp({jobs:[readyJob(1)]});
 app.env.DB.raw.prepare("INSERT INTO pilots (character_id,name,credentials,snapshot,share_wing,share_alerts) VALUES (2124815118,'Decxus','x',?,2,0)").run(JSON.stringify({queue:[],operations:{jobs:{value:[{job_id:9,activity_id:1,status:'ready',product_type_id:34,blueprint_type_id:1234,end_date:hoursFromNow(-1)}]}}}));
 await sendAlerts(app.env,app.fetchImpl);
 const texts=app.posts.map(p=>p.content);assert.ok(texts.length>=1&&texts.every(t=>t.startsWith('Fiofka')),texts.join('|'));assert.ok(!texts.some(t=>/Decxus/.test(t)));
 app.env.DB.raw.prepare('UPDATE pilots SET share_alerts = 0').run();app.env.DB.raw.exec('DELETE FROM alerts');app.posts.length=0;
 assert.deepEqual(await sendAlerts(app.env,app.fetchImpl),{sent:0,failed:0});assert.equal(app.posts.length,0,'nobody consented, nothing is posted');
 assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM alerts').get().n,0);
});
test('migration 0010 adds share_alerts, off for everyone who already connected',async()=>{
 const db=new DatabaseSync(':memory:');db.exec(sql.split('-- Explicit consent for the Discord channel')[0]);db.prepare("INSERT INTO pilots (character_id,name,credentials,share_wing) VALUES (1,'A','x',2)").run();
 db.exec(await readFile(new URL('../worker/migrations/0010_share_alerts.sql',import.meta.url),'utf8'));assert.equal(db.prepare('SELECT share_alerts FROM pilots').get().share_alerts,0);
});
test('Discord alerts: the queries per run stay bounded however many old candidates there are',async()=>{
 const {sendAlerts,MAX_ALERTS}=await import('../worker/alerts.js');
 const jobs=Array.from({length:60},(_,i)=>readyJob(i+1));
 const app=await alertApp({jobs});
 const count=async()=>{const seen=[],prepare=app.env.DB.prepare;app.env.DB.prepare=q=>{seen.push(q);return prepare.call(app.env.DB,q);};try{return {result:await sendAlerts(app.env,app.fetchImpl),seen};}finally{app.env.DB.prepare=prepare;}};
 for(let i=0;i<60/MAX_ALERTS+2;i++)await count();
 const known=app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM alerts').get().n;assert.ok(known>=60,`${known} keys claimed`);
 const {result,seen}=await count();
 assert.equal(result.sent,0);assert.ok(seen.length<=8,`${seen.length} queries with ${known} old keys: ${seen.map(q=>q.slice(0,30)).join(' | ')}`);
 assert.ok(!seen.some(q=>/INSERT OR IGNORE/.test(q)),'old candidates are not written again');
 // With new events as well, still one lookup per 90 keys and one claim per new post.
 app.env.DB.raw.exec('DELETE FROM alerts WHERE key LIKE \'job:%\' AND rowid % 2 = 0');
 const more=await count();assert.equal(more.result.sent,MAX_ALERTS);assert.ok(more.seen.length<=8,String(more.seen.length));
});
test('an order that vanishes waits for the hourly order history, then fires the right event once (filled vs expired), and unexplained ones are dropped after a day',async()=>{
 const day=86400000,at=h=>new Date(Date.now()+h*3600000).toISOString();
 const o=(order_id,issued,extra={})=>({order_id,type_id:34,location_id:60003760,region_id:10000002,is_buy_order:false,price:7,volume_remain:10,volume_total:50,issued,duration:90,...extra});
 const nearEnd=at(-90*24-0.1);// ran out six minutes ago
 const options={orders:[o(1,at(-48)),o(2,nearEnd),o(3,nearEnd),o(4,at(-48)),o(5,at(-48))],history:[],cache:{ttl:p=>/orders\/history/.test(p)?3600000:0}};
 const app=setup(options);await connect(app);
 const snap=()=>JSON.parse(app.env.DB.raw.prepare('SELECT snapshot FROM pilots').get().snapshot);
 const resync=async()=>{app.env.DB.raw.prepare('UPDATE pilots SET updated_at = 0, sync_lock_until = 0').run();await syncPilot(id,app.env,app.fetchImpl,{force:true});};
 const kinds=()=>(snap().events||[]).filter(e=>/^order-end/.test(e.k)).map(e=>`${e.k.split(':')[1]}:${e.kind}`).sort();
 // Every order vanishes at once while ESI still serves the history cached before they ended.
 options.orders=[];await resync();
 assert.deepEqual(kinds(),[],'no guess without the history: order 2 is not called expired because it was near its end');
 assert.deepEqual(snap().pendingOrders.map(p=>p.order_id).sort(),[1,2,3,4,5]);
 await resync();assert.deepEqual(kinds(),[],'still waiting while the history is cached');
 // The history cache runs out and lists what happened.
 options.history=[o(1,at(-48),{volume_remain:0,state:'expired'}),o(2,nearEnd,{volume_remain:0,state:'expired'}),o(3,nearEnd,{state:'expired'}),o(4,at(-48),{state:'cancelled'})];
 const row=snap();row.esi.orderHistory.expires=0;app.env.DB.raw.prepare('UPDATE pilots SET snapshot = ?').run(JSON.stringify(row));
 await resync();
 assert.deepEqual(kinds(),['1:order-filled','2:order-filled','3:order-expired'],'filled is filled even close to its end date; cancelled says nothing');
 assert.deepEqual(snap().pendingOrders.map(p=>p.order_id),[5],'only the unexplained one still waits');
 await resync();assert.equal(kinds().length,3,'each event once');
 // A day later it is dropped without an event.
 const later=snap();later.pendingOrders[0].vanishedAt=Date.now()-day-1000;app.env.DB.raw.prepare('UPDATE pilots SET snapshot = ?').run(JSON.stringify(later));
 await resync();assert.equal(snap().pendingOrders,undefined);assert.equal(kinds().length,3);
 const text=JSON.stringify(await(await app.request('/api/public/pilots')).json());assert.ok(!text.includes('pendingOrders'));
});
// ── Sell planner data: hangar stacks and the pickup station ──
const DOCK=60003760,OTHER=60008494,hangar=(type,quantity,at=DOCK,extra={})=>({type_id:type,quantity,location_id:at,location_flag:'Hangar',...extra});
test('hangar stacks: the docked station only, packaged stacks only, cargo and ships left out, capped at 300',async()=>{
 const rows=[hangar(34,1000),hangar(34,500),hangar(35,7),hangar(587,1,DOCK,{is_singleton:true}),hangar(3293,1,DOCK,{is_singleton:true}),hangar(999,1,DOCK,{is_blueprint_copy:true}),
  hangar(36,50,OTHER),{type_id:37,quantity:9,location_id:1001,location_flag:'Cargo'},{type_id:38,quantity:4,location_id:DOCK,location_flag:'Deliveries'},hangar(39,0)];
 const app=setup({dock:DOCK,hangar:rows}),{bearer}=await connect(app),payload=await(await app.request('/api/session',{headers:{Authorization:`Bearer ${bearer}`}})).json();
 assert.deepEqual(payload.operations.stacks,{permission:true,value:{[DOCK]:[[34,1500],[35,7]]},fetched:payload.fetchedAt});
 assert.equal(payload.operations.location.value.station_id,DOCK);assert.equal(payload.operations.ship.value.ship_type_id,605);
 assert.deepEqual(payload.operations.fit.value.items,[[37,'Cargo',9]],'cargo stays in the fit, not in the stacks');
 const many=setup({dock:DOCK,hangar:Array.from({length:400},(_,i)=>hangar(1000+i,i+1))}),b2=(await connect(many)).bearer;
 const big=(await(await many.request('/api/session',{headers:{Authorization:`Bearer ${b2}`}})).json()).operations.stacks.value[DOCK];
 assert.equal(big.length,300);assert.deepEqual(big[0],[1399,400],'the biggest stacks stay');
 const text=JSON.stringify(await(await many.request('/api/public/pilots')).json());assert.ok(!text.includes('1399'),'never public');
});
test('cargo is the fit, and undocked pilots have no stacks',async()=>{
 const app=setup({hangar:[hangar(34,5)],fit:[{type_id:37,quantity:9,location_id:1001,location_flag:'Cargo'}]});await connect(app);
 assert.deepEqual(snap(app).operations.stacks.value,{});assert.deepEqual(snap(app).operations.fit.value.items,[[37,'Cargo',9]]);
});
test('the stacks follow the docked station, and an unchanged assets answer keeps them',async()=>{
 const options={dock:DOCK,hangar:[hangar(34,5),hangar(35,6,OTHER)],cache:{ttl:()=>-1000}},app=setup(options);await connect(app);
 assert.deepEqual(snap(app).operations.stacks.value,{[DOCK]:[[34,5]]});
 options.cache.unchanged=true;let before=app.calls.length;await syncPilot(id,app.env,app.fetchImpl,{force:true});
 assert.ok(!characterCalls(app,before).some(c=>c.url.includes('page=2')),'unchanged assets are not read again');
 assert.deepEqual(snap(app).operations.stacks.value,{[DOCK]:[[34,5]]},'stored stacks stand on a 304');
 // The pilot docks elsewhere: the stored stacks do not cover it, so the whole list is read once more.
 options.dock=OTHER;options.cache.changed=/location/;before=app.calls.length;await syncPilot(id,app.env,app.fetchImpl,{force:true});
 const calls=characterCalls(app,before),first=calls.find(c=>/\/assets\/$/.test(c.url));
 assert.ok(first&&!first.init.headers['If-None-Match']&&calls.some(c=>c.url.includes('page=2')));
 assert.deepEqual(snap(app).operations.stacks.value,{[OTHER]:[[35,6]]});
 // Not expired: the pages are skipped, unless the stacks miss a station.
 options.cache.ttl=path=>/location/.test(path)?-1000:3600000;options.cache.unchanged=false;
 await syncPilot(id,app.env,app.fetchImpl,{force:true}); // refreshes the hints so the assets are fresh
 options.dock=DOCK;before=app.calls.length;await syncPilot(id,app.env,app.fetchImpl,{force:true});
 assert.ok(characterCalls(app,before).some(c=>/\/assets\/$/.test(c.url)),'a new dock forces a read');assert.deepEqual(snap(app).operations.stacks.value,{[DOCK]:[[34,5]]});
 before=app.calls.length;await syncPilot(id,app.env,app.fetchImpl,{force:true});assert.ok(!characterCalls(app,before).some(c=>/\/assets\/$/.test(c.url)),'covered and fresh: nothing is asked');
 assert.deepEqual(snap(app).operations.stacks.value,{[DOCK]:[[34,5]]});
});
test('a page newer than page 1 keeps the stored stacks too',async()=>{
 const app=setup({dock:DOCK,hangar:[hangar(34,5)]});await connect(app);
 let n=0;const shifting=async(url,init)=>{const r=await app.fetchImpl(url,init);if(!new URL(url).pathname.endsWith('/assets/'))return r;const h=new Headers(r.headers);h.set('Last-Modified',new Date(Date.UTC(2026,10,13,10,n++)).toUTCString());return new Response(r.body,{status:r.status,headers:h});};
 app.env.DB.raw.prepare('UPDATE pilots SET snapshot = json_set(snapshot, \'$.operations.stacks.value\', json(?))').run('{"1":[[1,1]]}');
 await syncPilot(id,app.env,shifting,{force:true});assert.deepEqual(snap(app).operations.stacks.value,{1:[[1,1]]},'not replaced by a mixed read');
});
test('without the assets scope there are no stacks',async()=>{
 const app=setup({scopes:SCOPES.filter(s=>!/read_assets/.test(s)),hangar:[hangar(34,5)],dock:DOCK});await connect(app);
 assert.deepEqual(snap(app).operations.stacks,{permission:false});
});
test('POST /api/sell-station needs a session, validates the id and is kept by the next sync',async()=>{
 const options={dock:DOCK,hangar:[hangar(34,5),hangar(35,6,OTHER)]},app=setup(options),{bearer}=await connect(app);
 const post=(body,auth=bearer,raw)=>app.request('/api/sell-station',{method:'POST',headers:{...(auth?{Authorization:`Bearer ${auth}`}:{}),'Content-Type':'application/json'},body:raw??JSON.stringify(body)});
 assert.equal((await post({station:OTHER},null)).status,401);assert.equal((await post({station:OTHER},'x'.repeat(43))).status,401);
 for(const station of [0,-5,1.5,'60008494',59999999,64000001,1e12,2**53,undefined,[],{},true])assert.equal((await post({station})).status,400,String(station));
 assert.equal((await post(null,bearer,'not json')).status,400);assert.equal((await post(null,bearer,JSON.stringify({station:OTHER,pad:'x'.repeat(1100)}))).status,413);
 assert.equal((await app.request('/api/sell-station',{headers:{Authorization:`Bearer ${bearer}`}})).status,404,'GET is not a route');
 const ok=await post({station:OTHER});assert.equal(ok.status,200);assert.deepEqual(await ok.json(),{sellStation:OTHER});assert.equal(snap(app).sellStation,OTHER);
 await syncPilot(id,app.env,app.fetchImpl,{force:true});
 const payload=await(await app.request('/api/session',{headers:{Authorization:`Bearer ${bearer}`}})).json();
 assert.equal(payload.sellStation,OTHER);assert.deepEqual(payload.operations.stacks.value,{[DOCK]:[[34,5]],[OTHER]:[[35,6]]});
 assert.equal((await post({station:1e12+1})).status,200,'structures are accepted');assert.equal(snap(app).sellStation,1e12+1);
 assert.equal((await post({station:null})).status,200);assert.equal(snap(app).sellStation,undefined);assert.equal(snap(app).operations.stacks.permission,true,'the rest of the snapshot stays');
 assert.ok(!JSON.stringify(await(await app.request('/api/public/pilots')).json()).includes(String(OTHER)),'never public');
});
test('a pickup station chosen while a sync runs is not lost',async()=>{
 const app=setup({dock:DOCK}),{bearer}=await connect(app);
 let done=false;const racing=async(url,init)=>{if(!done&&String(url).endsWith('/skills/')){done=true;await app.request('/api/sell-station',{method:'POST',headers:{Authorization:`Bearer ${bearer}`},body:JSON.stringify({station:OTHER})});}return app.fetchImpl(url,init);};
 await syncPilot(id,app.env,racing,{force:true});assert.equal(snap(app).sellStation,OTHER);
});
test('/api/sell-station is rate limited with the journal limiter',async()=>{
 const app=setup(),{bearer}=await connect(app);app.env.RATE_JOURNAL={limit:async()=>({success:false})};
 const r=await app.request('/api/sell-station',{method:'POST',headers:{Authorization:`Bearer ${bearer}`},body:JSON.stringify({station:null})});assert.equal(r.status,429);
});
test('the wing summary carries hangar stacks only at consent level 3',async()=>{
 const app=setup({dock:DOCK,hangar:[hangar(34,5)]}),{bearer}=await connect(app,{wing3:true});
 const wing=async()=>(await(await app.request('/api/wing',{headers:{Authorization:`Bearer ${bearer}`}})).json()).pilots;
 app.env.DB.raw.prepare('UPDATE pilots SET share_wing = 3').run();assert.deepEqual((await wing())[0].stacks,{[DOCK]:[[34,5]]});
 app.env.DB.raw.prepare('UPDATE pilots SET share_wing = 1').run();assert.deepEqual((await wing())[0].stacks,{[DOCK]:[[34,5]]},'the pilot always sees their own');
 app.env.DB.raw.prepare("INSERT INTO pilots (character_id,name,credentials,snapshot,share_wing) VALUES (2124815118,'Decxus','x',?,2)").run(JSON.stringify({sellStation:OTHER,operations:{ship:{value:{ship_type_id:1}},stacks:{value:{[OTHER]:[[34,1]]}}}}));
 const other=(await wing()).find(x=>x.name==='Decxus');assert.ok(other.ship);assert.equal(other.stacks,undefined);assert.ok(!JSON.stringify(other).includes('sellStation'));
 app.env.DB.raw.prepare('UPDATE pilots SET share_wing = 3 WHERE character_id = 2124815118').run();assert.deepEqual((await wing()).find(x=>x.name==='Decxus').stacks,{[OTHER]:[[34,1]]});
});

// Android sign-in (migration 0011): PKCE between the app and the Worker, a one-time code in the custom-scheme URL.
const sha=v=>createHash('sha256').update(v).digest('base64url');
const VERIFIER='v'.repeat(43),CHALLENGE=sha(VERIFIER);
async function mobileConnect(app,challenge=CHALLENGE){
 const pending=await consent(app,{mobile:challenge});
 const callback=await app.request(`/auth/callback?code=test-code&state=${pending.state}`,{headers:{Cookie:pending.cookie}});
 return {callback,location:callback.headers.get('Location')};
}
const redeem=(app,body,init={})=>app.request('/api/mobile/redeem',{method:'POST',body:typeof body==='string'?body:JSON.stringify(body),...init});
test('android sign-in: consent page, one-time code, redeem with the verifier, session works',async()=>{
 const app=setup(),{callback,location}=await mobileConnect(app);
 assert.equal(callback.status,303);assert.match(location,/^echelon:\/\/auth\/callback\?code=[\w-]{43}&pilot=2124810474$/);
 assert.ok(!location.includes('backend_session'),'the session is not in the URL');
 const code=new URL(location).searchParams.get('code'),row=app.env.DB.raw.prepare('SELECT * FROM mobile_codes').get();
 assert.notEqual(row.code_hash,code);assert.equal(row.challenge,CHALLENGE);assert.equal(JSON.parse(row.session_token_encrypted).v,2,'stored encrypted, bound to its row');
 assert.ok(row.expires_at>Date.now()&&row.expires_at<=Date.now()+300000);
 const ok=await redeem(app,{code,verifier:VERIFIER});assert.equal(ok.status,200);const body=await ok.json();
 assert.equal(body.pilot,id);assert.match(body.session,/^[\w-]{43}$/);assert.ok(body.expires>Date.now());
 assert.equal(ok.headers.get('Cache-Control'),'no-store');
 assert.equal((await app.request('/api/session',{headers:{Authorization:`Bearer ${body.session}`}})).status,200);
 assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM mobile_codes').get().n,0,'single use: the row is gone');
 assert.equal((await redeem(app,{code,verifier:VERIFIER})).status,400,'reuse is refused');
});
test('android sign-in: a wrong verifier is refused and spends the code',async()=>{
 const app=setup(),{location}=await mobileConnect(app),code=new URL(location).searchParams.get('code');
 const bad=await redeem(app,{code,verifier:'w'.repeat(43)});assert.equal(bad.status,400);assert.ok(!(await bad.text()).includes('verifier'),'generic error');
 assert.equal((await redeem(app,{code,verifier:VERIFIER})).status,400,'the right verifier no longer helps');
});
test('android sign-in: expired and malformed redeems are refused; the daily cleanup purges old codes',async()=>{
 const app=setup(),{location}=await mobileConnect(app),code=new URL(location).searchParams.get('code');
 for(const body of ['nope',{},{code:'short',verifier:VERIFIER},{code,verifier:'x'},{code:'a'.repeat(43)}])assert.equal((await redeem(app,body)).status,400);
 app.env.DB.raw.prepare('UPDATE mobile_codes SET expires_at = ?').run(Date.now()-1);
 assert.equal((await redeem(app,{code,verifier:VERIFIER})).status,400,'expired');
 const second=await mobileConnect(app);assert.equal(second.callback.status,303);
 app.env.DB.raw.prepare('UPDATE mobile_codes SET expires_at = ?').run(Date.now()-1);
 await cleanup(app.env);assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM mobile_codes').get().n,0);
 assert.equal((await redeem(app,'x'.repeat(2000))).status,413,'the body is capped');
 assert.equal((await app.request('/api/mobile/redeem')).status,404,'POST only');
});
test('android sign-in: redeem is rate limited with RATE_AUTH and a code cannot be used for another pilot or row',async()=>{
 const app=setup(),{location}=await mobileConnect(app),code=new URL(location).searchParams.get('code');
 app.env.RATE_AUTH=limiter(0);assert.equal((await redeem(app,{code,verifier:VERIFIER})).status,429);
 app.env.RATE_AUTH=undefined;
 // The encrypted session is bound to its own row: copied under another hash it does not decrypt.
 const row=app.env.DB.raw.prepare('SELECT * FROM mobile_codes').get(),other=sha('another-code');
 app.env.DB.raw.prepare('UPDATE mobile_codes SET code_hash = ? WHERE code_hash = ?').run(other,row.code_hash);
 assert.equal((await redeem(app,{code:'another-code'.padEnd(43,'a'),verifier:VERIFIER})).status,400);
});
test('android sign-in: the start request is validated, the browser flow is untouched, and the consent page keeps its CSP',async()=>{
 const app=setup();
 for(const q of ['client=android','client=android&challenge=short','client=ios&challenge='+CHALLENGE,'client=android&challenge='+'+'.repeat(43)])assert.equal((await app.request(`/auth/start?pilot=${id}&${q}`)).status,400);
 const page=await app.request(`/auth/start?pilot=${id}&client=android&challenge=${CHALLENGE}`),csp=page.headers.get('Content-Security-Policy');
 assert.equal(page.status,200);assert.match(await page.clone().text(),new RegExp(`<form method="post" action="/auth/start">.*name="challenge" value="${CHALLENGE}"`));
 assert.match(csp,/form-action 'self' https:\/\/login\.eveonline\.com(;|$)/);assert.match(csp,/frame-ancestors 'none'/);assert.match(csp,/default-src 'none'/);assert.match(csp,/base-uri 'none'/);
 assert.ok(!/echelon:/.test(csp),'the custom scheme is a redirect target, never a form target');
 // The POST without the app's fields is the browser flow, and its callback still ends in the fragment redirect.
 const plain=await connect(app);assert.equal(plain.callback.status,303);assert.match(plain.callback.headers.get('Location'),/^https:\/\/matheusfiorin\.github\.io\/eve-journal\/#backend_session=/);
 assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM mobile_codes').get().n,0);
 const browserPage=await(await app.request(`/auth/start?pilot=${id}`)).text();assert.ok(!browserPage.includes('name="challenge"'));
 // A POST that claims android without a valid challenge is refused.
 const p=await app.request(`/auth/start?pilot=${id}`),csrf=(await p.text()).match(/name="csrf" value="([^"]+)"/)[1];
 const forged=await app.request('/auth/start',{method:'POST',headers:{Origin:'https://api.example',Cookie:p.headers.get('Set-Cookie').split(';')[0]},body:new URLSearchParams({pilot:String(id),csrf,share:'yes',client:'android',challenge:'x'})});assert.equal(forged.status,400);
});

// GET /api/live: position, ship and online state, 3 ESI calls, 5 s cache per pilot, never logged.
test('live: returns location, ship and online state with three ESI calls, then serves the cache for 5 s',async()=>{
 const app=setup({dock:60003760}),{bearer}=await connect(app),auth={headers:{Authorization:`Bearer ${bearer}`}};
 const before=app.calls.length;
 const r=await app.request('/api/live',auth);assert.equal(r.status,200);assert.equal(r.headers.get('Cache-Control'),'no-store');
 const body=await r.json();
 assert.deepEqual({...body,at:undefined},{system:30000142,station:60003760,structure:null,shipType:605,shipItem:1001,shipName:'Private ship name',online:{online:true,lastLogin:'2026-11-20T10:00:00Z',lastLogout:'2026-11-20T08:00:00Z'},at:undefined});
 assert.ok(Number.isFinite(Date.parse(body.at)));
 const esi=app.calls.slice(before).filter(c=>c.url.includes('/characters/'));assert.deepEqual(esi.map(c=>new URL(c.url).pathname.split('/')[3]).sort(),['location','online','ship']);assert.equal(app.calls.length-before,3,'no token refresh needed');
 await app.request('/api/live',auth);assert.equal(app.calls.length-before,3,'cached');
 // After 5 s the next request asks ESI again (the cache entry is aged by hand).
 const realNow=Date.now;Date.now=()=>realNow()+6000;
 try{await app.request('/api/live',auth);}finally{Date.now=realNow;}
 assert.equal(app.calls.length-before,6);
 assert.equal((await app.request('/api/live')).status,401);
});
test('live: an expired access token is refreshed under the sync lock, which is released; a busy pilot answers 409',async()=>{
 const app=setup(),{bearer}=await connect(app),auth={headers:{Authorization:`Bearer ${bearer}`}};
 const old=await decrypt(app.env.DB.raw.prepare('SELECT credentials FROM pilots').get().credentials,app.env.TOKEN_ENCRYPTION_KEY,P);
 app.env.DB.raw.prepare('UPDATE pilots SET credentials = ?').run(await encrypt({...old,expires:1},app.env.TOKEN_ENCRYPTION_KEY,P));
 const before=app.calls.length;
 assert.equal((await app.request('/api/live',auth)).status,200);
 assert.ok(app.calls.slice(before).some(c=>c.url.endsWith('/oauth/token')&&String(c.init.body).includes('grant_type=refresh_token')),'refreshed');
 assert.equal(app.env.DB.raw.prepare('SELECT sync_lock_until AS l FROM pilots').get().l,0,'the lock is released');
 const rotated=await decrypt(app.env.DB.raw.prepare('SELECT credentials FROM pilots').get().credentials,app.env.TOKEN_ENCRYPTION_KEY,P);assert.ok(rotated.expires>Date.now()+60000,'the rotated credentials were saved');
 resetLive();
 app.env.DB.raw.prepare('UPDATE pilots SET credentials = ?, sync_lock_until = ?').run(await encrypt({...old,expires:1},app.env.TOKEN_ENCRYPTION_KEY,P),Date.now()+60000);
 assert.equal((await app.request('/api/live',auth)).status,409,'a refresh waits for the sync that holds the lock');
 // A valid token needs no lock at all: a running sync does not block the read.
 app.env.DB.raw.prepare('UPDATE pilots SET credentials = ?').run(await encrypt(old,app.env.TOKEN_ENCRYPTION_KEY,P));
 assert.equal((await app.request('/api/live',auth)).status,200);
 // A refused grant is not asked again.
 resetLive();app.env.DB.raw.prepare('UPDATE pilots SET credentials = ?, sync_lock_until = 0, grant_revoked_at = ?').run(await encrypt({...old,expires:1},app.env.TOKEN_ENCRYPTION_KEY,P),Date.now());
 assert.equal((await app.request('/api/live',auth)).status,502);
});
test('live: missing scopes, an unreadable online state and ESI failures degrade as described',async()=>{
 const noLoc=setup({scopes:SCOPES}),a=await connect(noLoc);assert.equal((await noLoc.request('/api/live',{headers:{Authorization:`Bearer ${a.bearer}`}})).status,403);
 const noOnline=setup({scopes:REQUESTED_SCOPES.filter(x=>x!=='esi-location.read_online.v1')}),b=await connect(noOnline);const before=noOnline.calls.length;
 const body=await(await noOnline.request('/api/live',{headers:{Authorization:`Bearer ${b.bearer}`}})).json();assert.equal(body.online,null);assert.equal(body.system,30000142);assert.equal(noOnline.calls.length-before,2);
 const flaky=setup({onlineFail:true}),c=await connect(flaky);const part=await(await flaky.request('/api/live',{headers:{Authorization:`Bearer ${c.bearer}`}})).json();assert.equal(part.online,null);assert.equal(part.shipType,605);
 const gone=setup({limitPath:'/ship/'}),e=await connect(gone);assert.equal((await gone.request('/api/live',{headers:{Authorization:`Bearer ${e.bearer}`}})).status,200,'one of the two core reads failing still answers');
});
test('live: rate limited per session (30 a minute binding), and no location reaches a log line',async()=>{
 const app=setup(),{bearer}=await connect(app),auth={headers:{Authorization:`Bearer ${bearer}`}};
 const lines=[];const sink=logger.sink;logger.sink=l=>lines.push(l);
 try{
  const rl=app.env.RATE_LIVE=limiter(1);
  assert.equal((await app.request('/api/live',auth)).status,200);assert.equal((await app.request('/api/live',auth)).status,429);
  assert.ok(!rl.keys.join().includes(bearer),'keyed by a hash of the session');assert.equal(new Set(rl.keys).size,1);
 }finally{logger.sink=sink;}
 const text=lines.join('\n');for(const secret of ['30000142','Private ship name',String(id),'60003760'])assert.ok(!text.includes(secret),`${secret} stays out of logs`);
 assert.ok(text.includes('/api/live'));
});

// Corporation data (migration 0012): the pilot's corporation id, the hourly corp sync, role errors, budget, /api/corp and alerts.
const CORP=98000001,H1=3600000;
const corpFixture=(extra={})=>({corp:CORP,typeNames:{16213:'Caldari Control Tower',20063:'Gallente Control Tower Medium',20066:'Minmatar Control Tower Small'},corpData:{
 starbases:[{starbase_id:501,type_id:20063,system_id:30000142,moon_id:40000001,state:'online',onlined_since:'2026-01-01T00:00:00Z'},{starbase_id:502,type_id:16213,system_id:30000142,state:'reinforced',reinforced_until:'2026-11-22T00:00:00Z'}],
 fuels:{501:[{type_id:4051,quantity:200},{type_id:16275,quantity:2000}],502:[{type_id:4246,quantity:4000},{type_id:16275,quantity:800}]},
 structures:[{structure_id:9001,type_id:35832,system_id:30000142,name:'Jita - Keepstar one',state:'shield_vulnerable',fuel_expires:new Date(Date.now()+2*86400000).toISOString(),services:[{name:'Market',state:'online'}]},{structure_id:9002,type_id:35826,system_id:30000142,name:'Fortress',state:'armor_reinforce',state_timer_end:'2026-11-22T10:00:00Z',fuel_expires:new Date(Date.now()+20*86400000).toISOString()}],
 wallets:[{division:1,balance:5e9},{division:2,balance:100}],divisions:{wallet:[{division:1,name:'Master wallet'}],hangar:[{division:1,name:'Hangar 1'}]},
 members:[id,2124815118,555],jobs:[{job_id:1,installer_id:id,activity_id:1,blueprint_type_id:1,product_type_id:2,status:'active',runs:1,start_date:'2026-11-20T00:00:00Z',end_date:'2026-11-23T00:00:00Z',location_id:60003760}],
 customs:[{office_id:7001,system_id:30000142,reinforce_exit_start:3,reinforce_exit_end:4,standing_level_tax_rates:{good:0.05}}],
 assets:[{item_id:1,type_id:27,quantity:1,location_id:60003760,location_type:'station',location_flag:'OfficeFolder'},{item_id:2,type_id:34,quantity:900,location_id:1,location_type:'item',location_flag:'CorpSAG1'},{item_id:3,type_id:35,quantity:100,location_id:60003760,location_type:'station',location_flag:'Hangar'}]},...extra});
async function corpApp(extra={}){const app=setup(corpFixture(extra)),c=await connect(app);return {app,bearer:c.bearer,auth:{headers:{Authorization:`Bearer ${c.bearer}`}}};}
const corpSnap=app=>JSON.parse(app.env.DB.raw.prepare('SELECT snapshot FROM corp_snapshots').get().snapshot);
const unlock=app=>app.env.DB.raw.prepare('UPDATE pilots SET sync_lock_until = 0, updated_at = ?').run(Date.now());
test('corp: the pilot corporation id is read from the public character route, at most every 6 hours, and exposed to its owner',async()=>{
 const app=setup({corp:CORP}),{bearer}=await connect(app),pilotCalls=()=>app.calls.filter(c=>/\/characters\/\d+\/$/.test(c.url));
 assert.equal(app.env.DB.raw.prepare('SELECT corporation_id AS c FROM pilots').get().c,CORP);assert.equal(pilotCalls().length,1);assert.ok(!pilotCalls()[0].init.headers.Authorization,'a public route: no token sent');
 const payload=await(await app.request('/api/session',{headers:{Authorization:`Bearer ${bearer}`}})).json();assert.equal(payload.corporationId,CORP);
 await syncPilot(id,app.env,app.fetchImpl,{force:true});assert.equal(pilotCalls().length,1,'not asked again within 6 hours');
 app.env.DB.raw.prepare('UPDATE pilots SET corp_checked_at = ?, sync_lock_until = 0').run(Date.now()-7*H1);await syncPilot(id,app.env,app.fetchImpl,{force:true});assert.equal(pilotCalls().length,2);
 const none=setup();await connect(none);assert.equal(none.env.DB.raw.prepare('SELECT corporation_id AS c FROM pilots').get().c,null,'no id from ESI: none stored');
 assert.ok(none.env.DB.raw.prepare('SELECT corp_checked_at AS t FROM pilots').get().t<Date.now()-5*H1,'a miss is retried in about 30 minutes');
});
test('corp sync: every section, derived health from the tower type, names resolved',async()=>{
 const {app}=await corpApp(),calls0=app.calls.length;
 assert.deepEqual(await syncCorp(CORP,app.env,app.fetchImpl),{corp:'ok'});
 const snap=corpSnap(app),row=app.env.DB.raw.prepare('SELECT * FROM corp_snapshots').get();
 assert.equal(row.source_pilot,id);assert.equal(row.error,null);assert.equal(snap.partial,false);assert.deepEqual(snap.errors,{});
 const [medium,large]=snap.starbases.value;
 assert.equal(medium.size,'medium');assert.equal(medium.fuelBlocks,200);assert.equal(medium.fuelHours,10,'200 blocks at 20 an hour');assert.equal(medium.strontiumHours,10,'2000 clathrates at 200 an hour');assert.ok(Math.abs(medium.fuelEmptyAt-(Date.now()+10*H1))<5000);
 assert.equal(large.size,'large');assert.equal(large.fuelHours,100);assert.equal(large.strontiumHours,2);assert.equal(large.fuelEmptyAt,null,'a reinforced tower is not burning fuel');assert.equal(large.state,'reinforced');
 assert.equal(snap.structures.value[0].services[0].name,'Market');
 assert.deepEqual(snap.wallets.value,[{division:1,balance:5e9},{division:2,balance:100}]);assert.equal(snap.divisions.value.wallet[0].name,'Master wallet');
 assert.equal(snap.members.value.count,3);assert.equal(snap.members.value.members[0][1],`Type ${id}`);
 assert.equal(snap.jobs.value[0].job_id,1);assert.equal(snap.customs.value[0].office_id,7001);
 assert.deepEqual(snap.assets.value.places.find(p=>p.id===60003760),{id:60003760,items:3,types:[[34,900],[35,100],[27,1]]},'the container contents roll up to the station');
 const detail=app.calls.slice(calls0).filter(c=>/starbases\/\d+\/\?system_id=30000142$/.test(c.url));assert.equal(detail.length,2,'one detail call per tower, with its system');
});
test('corp sync: a missing in-game role is a per-section note; the other sections and the last good copy stay',async()=>{
 const options=corpFixture({deny:['wallets','structures']}),app=setup(options);await connect(app);
 assert.deepEqual(await syncCorp(CORP,app.env,app.fetchImpl),{corp:'ok'});
 let snap=corpSnap(app);assert.equal(snap.errors.wallets,'needs role Accountant');assert.equal(snap.errors.structures,'needs role Station Manager');assert.equal(snap.starbases.value.length,2);assert.equal(snap.wallets.value,undefined);
 assert.equal(app.env.DB.raw.prepare('SELECT error FROM corp_snapshots').get().error,null,'the run itself did not fail');
 // The role arrives: the sections fill in. It leaves again: the good copy stays, with the note.
 delete options.deny;unlock(app);await syncCorp(CORP,app.env,app.fetchImpl,Date.now()+CORP_EVERY);
 snap=corpSnap(app);assert.deepEqual(snap.errors,{});assert.equal(snap.wallets.value.length,2);
 options.deny=['wallets'];unlock(app);await syncCorp(CORP,app.env,app.fetchImpl,Date.now()+2*CORP_EVERY);
 snap=corpSnap(app);assert.equal(snap.errors.wallets,'needs role Accountant');assert.equal(snap.wallets.value.length,2,'the last good copy is kept');
 // Without the scope at all: a reconnect note and no ESI call for it.
 const noScope=setup({...corpFixture(),scopes:REQUESTED_SCOPES.filter(x=>x!=='esi-wallet.read_corporation_wallets.v1')});await connect(noScope);const before=noScope.calls.length;
 await syncCorp(CORP,noScope.env,noScope.fetchImpl);assert.match(corpSnap(noScope).errors.wallets,/needs permission/);assert.ok(!noScope.calls.slice(before).some(c=>c.url.includes('/wallets/')));
 // No pilot with any corporation scope: one stored error, no ESI.
 const bare=setup({corp:CORP,scopes:SCOPES});await connect(bare);const n=bare.calls.length;assert.deepEqual(await syncCorp(CORP,bare.env,bare.fetchImpl),{corp:'failed'});
 assert.match(bare.env.DB.raw.prepare('SELECT error FROM corp_snapshots').get().error,/allowed corporation access/);assert.equal(bare.calls.length,n);
});
test('corp sync: a removed starbase endpoint (404) is an empty list, not a failure',async()=>{
 const {app}=await corpApp({starbases404:true});assert.deepEqual(await syncCorp(CORP,app.env,app.fetchImpl),{corp:'ok'});
 const snap=corpSnap(app);assert.deepEqual(snap.starbases.value,[]);assert.equal(snap.starbases.gone,true);assert.equal(snap.errors.starbases,undefined);assert.equal(snap.structures.value.length,2);
});
test('corp sync: the subrequest budget holds in the worst case (30 towers, every page, a token refresh)',async()=>{
 const towers=Array.from({length:30},(_,i)=>({starbase_id:600+i,type_id:20063,system_id:30000142,state:'online'}));
 const jobs=Array.from({length:10},(_,i)=>({job_id:i,installer_id:id,activity_id:1,blueprint_type_id:1,status:'active',runs:1,start_date:'x',end_date:'y',location_id:1}));
 const {app}=await corpApp({corpData:{...corpFixture().corpData,starbases:towers,fuels:{},pages:{structures:3,jobs:2,customs:2,assets:9},structures:[[],[],[]],jobs:[jobs,jobs],customs:[[],[]],assets:Array.from({length:9},(_,p)=>Array.from({length:1000},(_,i)=>({item_id:p*1000+i+10,type_id:34,quantity:1,location_id:60003760,location_type:'station',location_flag:'Hangar'})))}});
 const old=await decrypt(app.env.DB.raw.prepare('SELECT credentials FROM pilots').get().credentials,app.env.TOKEN_ENCRYPTION_KEY,P);
 app.env.DB.raw.prepare('UPDATE pilots SET credentials = ?').run(await encrypt({...old,expires:1},app.env.TOKEN_ENCRYPTION_KEY,P));
 const before=app.calls.length,r=await syncCorp(CORP,app.env,app.fetchImpl);
 assert.ok(app.calls.length-before<=SYNC_LIMIT,`${app.calls.length-before} requests`);assert.ok(app.calls.length-before>=38,'the worst case really was exercised');assert.equal(r.corp,'ok');
 const snap=corpSnap(app);assert.equal(snap.starbases.value.length,20,'capped at 20 towers');assert.equal(snap.starbases.truncated,true);assert.equal(snap.starbases.total,30);assert.equal(snap.assets.truncated,true);
 assert.equal(app.calls.slice(before).filter(c=>c.url.includes('/assets/')).length,5,'five asset pages at most');
});
test('corp sync: a run that ESI cuts short is partial, due again after a few minutes, and finishes the same cycle',async()=>{
 const options=corpFixture(),app=setup(options);await connect(app);sampled(app);options.remaining=ESI_FLOOR-1;
 assert.equal((await syncCorp(CORP,app.env,app.fetchImpl)).corp,'partial');
 const first=corpSnap(app);assert.equal(first.partial,true);assert.ok(first.starbases.value,'what was reached is kept');assert.equal(first.wallets,undefined,'the rest waits');
 // Too soon: the pilots' own syncs go on. After CORP_RESUME the corporation takes a run and carries on.
 unlock(app);assert.equal((await scheduledSync(app.env,app.fetchImpl,Date.now())).job,'sync');
 delete options.remaining;app.env.DB.raw.prepare('UPDATE corp_snapshots SET updated_at = ?').run(Date.now()-CORP_RESUME-1000);unlock(app);
 assert.deepEqual(await scheduledSync(app.env,app.fetchImpl,Date.now()),{job:'corp',corp:'ok'});
 const done=corpSnap(app);assert.equal(done.partial,false);assert.equal(done.cycleStart,first.cycleStart,'the same cycle');assert.equal(done.wallets.value.length,2);
});
test('corp turn on the cron: at most hourly per corporation, and only while the pilots are fresh',async()=>{
 const {app}=await corpApp();sampled(app);
 app.env.DB.raw.prepare('UPDATE pilots SET updated_at = ?').run(Date.now()-3600000);
 assert.equal((await scheduledSync(app.env,app.fetchImpl,Date.now())).job,'sync','a stale pilot is synced before the corporation');
 unlock(app);assert.deepEqual(await scheduledSync(app.env,app.fetchImpl,Date.now()),{job:'corp',corp:'ok'});
 unlock(app);assert.equal((await scheduledSync(app.env,app.fetchImpl,Date.now())).job,'sync','built less than an hour ago');
 app.env.DB.raw.prepare("UPDATE corp_snapshots SET snapshot = json_set(snapshot, '$.cycleStart', ?)").run(Date.now()-CORP_EVERY-1000);
 unlock(app);assert.equal((await scheduledSync(app.env,app.fetchImpl,Date.now())).job,'corp','an hour later it is due again');
 // A failed run is tried again after CORP_RETRY, not every five minutes.
 app.env.DB.raw.prepare("UPDATE corp_snapshots SET error = 'x', updated_at = ?").run(Date.now()-60000);unlock(app);
 assert.equal((await scheduledSync(app.env,app.fetchImpl,Date.now())).job,'sync');
 app.env.DB.raw.prepare('UPDATE corp_snapshots SET updated_at = ?').run(Date.now()-CORP_RETRY-1000);unlock(app);
 assert.equal((await scheduledSync(app.env,app.fetchImpl,Date.now())).job,'corp');
});
test('GET /api/corp: the snapshot of the caller\'s own corporation with age and errors; 404 without one; other corporations stay out',async()=>{
 const {app,auth}=await corpApp({deny:['members']});
 assert.equal((await app.request('/api/corp',auth)).status,404,'nothing built yet');assert.equal((await app.request('/api/corp')).status,401);
 await syncCorp(CORP,app.env,app.fetchImpl);
 const r=await app.request('/api/corp',auth);assert.equal(r.status,200);assert.equal(r.headers.get('Cache-Control'),'no-store');const body=await r.json();
 assert.equal(body.corporationId,CORP);assert.ok(body.age<5);assert.equal(body.partial,false);assert.equal(body.source,'Fiofka');assert.equal(body.errors.members,'needs role Director');
 assert.equal(body.starbases.value[0].fuelHoursLeft,10,'health is worked out for now');assert.ok(body.structures.value[0].fuelDaysLeft<=2&&body.structures.value[0].fuelDaysLeft>1.9);
 assert.ok(!('names' in body)&&!('cycleStart' in body),'bookkeeping stays inside');
 // The corporation comes from the caller's pilot row: another corporation's snapshot is never reachable.
 app.env.DB.raw.prepare('UPDATE pilots SET corporation_id = 98000002').run();assert.equal((await app.request(`/api/corp?corporation_id=${CORP}`,auth)).status,404);
 app.env.DB.raw.prepare('UPDATE pilots SET corporation_id = NULL').run();assert.equal((await app.request('/api/corp',auth)).status,404);
 app.env.RATE_JOURNAL=limiter(0);assert.equal((await app.request('/api/corp',auth)).status,429);
});
test('corp alerts: fuel, reinforcement, de-duplicated, no places, only with the source pilot\'s alert consent',async()=>{
 const {app}=await corpApp({corpData:{...corpFixture().corpData,fuels:{501:[{type_id:4051,quantity:100},{type_id:16275,quantity:2000}],502:[{type_id:4246,quantity:4000}]}}});
 app.env.DISCORD_WEBHOOK_URL='https://discord.com/api/webhooks/1/abc';
 app.env.DB.raw.prepare('INSERT INTO market_snapshots (region_id, data, updated_at) VALUES (1, ?, ?)').run(JSON.stringify({systems:{30000142:['Jita',0.9,10000002,[],0]}}),Date.now());
 await syncCorp(CORP,app.env,app.fetchImpl);
 const posts=[],send=(url,init)=>String(url).includes('discord.com')?(posts.push(JSON.parse(init.body).content),Promise.resolve(new Response(null,{status:204}))):app.fetchImpl(url,init);
 const {sendAlerts}=await import('../worker/alerts.js');
 await sendAlerts(app.env,send);assert.equal(posts.length,0,'the source pilot did not tick the alerts box');
 app.env.DB.raw.prepare('UPDATE pilots SET share_alerts = 1').run();
 await sendAlerts(app.env,send);await sendAlerts(app.env,send);
 assert.ok(posts.some(t=>/^A tower is low on fuel: about 5 h left$/.test(t)),posts.join('|'));
 assert.ok(posts.some(t=>/^A tower is reinforced/.test(t)));
 assert.ok(posts.some(t=>/^A structure is low on fuel: about 2 d left$/.test(t)),'a name with a system in it is not used');
 assert.ok(posts.some(t=>/^Structure Fortress is reinforced \(armor\)/.test(t)),'its own name, when it carries no place');
 for(const t of posts.filter(t=>/[Tt]ower|[Ss]tructure/.test(t)))for(const place of ['Jita','30000142','Keepstar','98000001','Fiofka','2124810474'])assert.ok(!t.includes(place),`${place} not in ${t}`);
 const n=posts.length;await sendAlerts(app.env,send);await sendAlerts(app.env,send);assert.equal(posts.length,n,'each event once');
 // A refuel moves the empty time out; the next dry spell alerts again.
 app.env.DB.raw.prepare("UPDATE corp_snapshots SET snapshot = json_set(snapshot, '$.starbases.value[0].fuelEmptyAt', ?)").run(Date.now()+10*86400000);
 await sendAlerts(app.env,send);assert.equal(posts.length,n);
 const later=Date.now()+10*86400000;
 app.env.DB.raw.prepare("UPDATE corp_snapshots SET snapshot = json_set(snapshot, '$.starbases.value[0].fuelEmptyAt', ?)").run(later+3*3600000);
 await sendAlerts(app.env,send,later);assert.equal(posts.length,n+1);assert.match(posts.at(-1),/about 3 h left/);
});
test('corp: the daily cleanup drops snapshots of corporations nobody belongs to; disconnect drops the asset cache',async()=>{
 const {app,auth}=await corpApp();await syncCorp(CORP,app.env,app.fetchImpl);
 app.env.DB.raw.prepare('UPDATE corp_snapshots SET updated_at = ?').run(Date.now()-8*86400000);await cleanup(app.env);assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM corp_snapshots').get().n,1,'a member still belongs to it');
 app.env.DB.raw.prepare('UPDATE pilots SET corporation_id = 5').run();await cleanup(app.env);assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM corp_snapshots').get().n,0);
 app.env.DB.raw.prepare('INSERT INTO asset_cache (character_id, data, fetched_at, expires_at) VALUES (?, ?, ?, ?)').run(id,'x',Date.now(),Date.now()+1000);
 assert.equal((await app.request('/api/disconnect',{method:'POST',...auth})).status,200);assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM asset_cache').get().n,0);
});

// GET /api/assets: the caller's own assets as a tree, read live, cached in D1 (migration 0012).
const STATION=60003760,STRUCT=1030000000001;
const assetRows=[[{item_id:10,type_id:605,quantity:1,location_id:STATION,location_type:'station',location_flag:'Hangar',is_singleton:true},
 {item_id:11,type_id:3293,quantity:1,location_id:10,location_type:'item',location_flag:'FighterBay',is_singleton:false},
 {item_id:12,type_id:34,quantity:500,location_id:STATION,location_type:'station',location_flag:'Hangar',is_singleton:false},
 {item_id:13,type_id:17363,quantity:1,location_id:STATION,location_type:'station',location_flag:'Hangar',is_singleton:true},
 {item_id:14,type_id:35,quantity:9,location_id:13,location_type:'item',location_flag:'Unlocked',is_singleton:false},
 {item_id:15,type_id:36,quantity:3,location_id:STRUCT,location_type:'other',location_flag:'Hangar',is_singleton:false},
 {item_id:16,type_id:37,quantity:2,location_id:30000142,location_type:'solar_system',location_flag:'Hangar',is_singleton:true},
 {item_id:17,type_id:38,quantity:1,location_id:999,location_type:'item',location_flag:'Hangar',is_singleton:false}]];
const assetApp=async(extra={})=>{const options={assetRows,...extra},app=setup(options),c=await connect(app);return {app,options,auth:{headers:{Authorization:`Bearer ${c.bearer}`}}};};
test('assets: a tree by location with containers nested, station names resolved, structures unnamed',async()=>{
 const {app,auth}=await assetApp();
 const r=await app.request('/api/assets?location=all',auth);assert.equal(r.status,200);const body=await r.json();
 assert.equal(body.cached,false);assert.equal(body.truncated,false);assert.equal(body.items,8);
 const at=lid=>body.locations.find(l=>l.id===lid);
 assert.deepEqual([at(STATION).kind,at(STATION).name,at(STATION).count],['station',`Type ${STATION}`,3]);
 const ship=at(STATION).items.find(i=>i.item_id===10);assert.equal(ship.singleton,true);assert.deepEqual(ship.contents,[{item_id:11,type_id:3293,quantity:1,flag:'FighterBay',singleton:false}]);
 assert.equal(at(STATION).items.find(i=>i.item_id===13).contents[0].quantity,9,'items in a container');
 assert.deepEqual([at(STRUCT).kind,at(STRUCT).name],['structure',null],'a structure has no name without its scope');
 assert.equal(at(30000142).kind,'solar_system');
 assert.equal(at(999).kind,'other','an item whose container was not listed is its own root, not dropped');
 const names=app.calls.filter(c=>c.url.endsWith('/universe/names/'));assert.equal(names.length,1);assert.deepEqual(JSON.parse(names[0].init.body),[STATION],'only stations are looked up');
 const one=await(await app.request(`/api/assets?location=${STATION}`,auth)).json();assert.equal(one.locations.length,1);assert.equal(one.locations[0].id,STATION);
 assert.equal((await app.request('/api/assets?location=12345',auth)).status,404);
 for(const q of ['','?location=abc','?location=-1'])assert.equal((await app.request(`/api/assets${q}`,auth)).status,q===''?200:400,q);
 assert.equal((await app.request('/api/assets?location=all')).status,401);
});
test('assets: cached in D1 (gzipped) for ten minutes at least and refetched after',async()=>{
 const {app,auth}=await assetApp(),base=app.calls.filter(c=>/\/assets\/$/.test(c.url)).length,count=()=>app.calls.filter(c=>/\/assets\/$/.test(c.url)).length-base;
 await app.request('/api/assets?location=all',auth);assert.equal(count(),1);
 const row=app.env.DB.raw.prepare('SELECT * FROM asset_cache').get();assert.ok(!row.data.includes('item_id')&&!row.data.includes('['),'compressed, not plain JSON');
 assert.ok(row.expires_at-row.fetched_at>=ASSET_TTL);assert.ok(row.expires_at-row.fetched_at<=3600000);
 const again=await(await app.request(`/api/assets?location=${STATION}`,auth)).json();assert.equal(again.cached,true);assert.equal(count(),1,'browsing another location costs no ESI call');assert.equal(again.fetchedAt,new Date(row.fetched_at).toISOString());
 app.env.DB.raw.prepare('UPDATE asset_cache SET expires_at = ?').run(Date.now()-1);
 assert.equal((await(await app.request('/api/assets?location=all',auth)).json()).cached,false);assert.equal(count(),2);
 assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM asset_cache').get().n,1);
});
test('assets: pages are capped (the request stays inside 50 subrequests), a missing scope is refused, a failed read caches nothing',async()=>{
 const pages=Array.from({length:30},(_,p)=>[{item_id:100+p,type_id:34,quantity:1,location_id:STATION,location_type:'station',location_flag:'Hangar',is_singleton:false}]);
 const {app,auth}=await assetApp({assetRows:pages,assetPages:30});
 const old=await decrypt(app.env.DB.raw.prepare('SELECT credentials FROM pilots').get().credentials,app.env.TOKEN_ENCRYPTION_KEY,P);
 app.env.DB.raw.prepare('UPDATE pilots SET credentials = ?').run(await encrypt({...old,expires:1},app.env.TOKEN_ENCRYPTION_KEY,P));
 const before=app.calls.length,body=await(await app.request('/api/assets?location=all',auth)).json();
 assert.equal(body.truncated,true);assert.equal(body.items,20);assert.equal(app.calls.slice(before).filter(c=>/assets\/(\?page=\d+)?$/.test(c.url)).length,20);assert.ok(app.calls.length-before<=30,'well inside the 50');
 assert.equal(app.env.DB.raw.prepare('SELECT sync_lock_until AS l FROM pilots').get().l,0);
 const noScope=setup({scopes:REQUESTED_SCOPES.filter(x=>x!=='esi-assets.read_assets.v1')}),c=await connect(noScope);
 assert.equal((await noScope.request('/api/assets?location=all',{headers:{Authorization:`Bearer ${c.bearer}`}})).status,403);
 const mid=await assetApp({assetRows:pages,assetPages:5,limitPath:'/assets/'});assert.equal((await mid.app.request('/api/assets?location=all',mid.auth)).status,502);assert.equal(mid.app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM asset_cache').get().n,0);
 app.env.RATE_JOURNAL=limiter(0);assert.equal((await app.request('/api/assets?location=all',auth)).status,429);
});
test('assetTree: nesting depth is bounded and roots keep every item',()=>{
 const rows=[[1,1,1,100,'Hangar',1,0,0]];for(let i=2;i<=12;i++)rows.push([i,1,1,i-1,'Unlocked',0,2,0]);
 const [loc]=assetTree(rows,{},100);let depth=0,n=loc.items[0];while(n.contents){depth++;n=n.contents[0];}assert.ok(depth<=7,'a chain deeper than the cap stops');
 assert.deepEqual(assetTree([],{}),[]);
});

// The wing room (worker/wingroom.js) and its routes. The Durable Object class is tested directly with a fake state over SQLite.
const wingMod=await import('../worker/wingroom.js');
const {WingRoom,cleanTimer,timerExpiry,fcmJwt,DAY,MAX_ITEMS}=wingMod;
const FIO=2124810474,DEC=2124815118;
function fakeState(){
 const raw=new DatabaseSync(':memory:'),sockets=[],alarms=[];
 return {raw,sockets,alarms,storage:{sql:{exec(text,...bind){const st=raw.prepare(text);return {toArray:()=>st.columns().length?st.all(...bind):(st.run(...bind),[])};}},setAlarm:async at=>{alarms.push(at);}},
  acceptWebSocket(ws){sockets.push(ws);},getWebSockets:()=>sockets.filter(w=>!w.closed)};
}
function fakeSocket(){const ws={sent:[],closed:false,att:null,send(m){this.sent.push(JSON.parse(m));},serializeAttachment(a){this.att=a;},deserializeAttachment(){return this.att;},close(){this.closed=true;},last(type){return [...this.sent].reverse().find(m=>m.type===type);}};return ws;}
function room(env={},extra={}){const state=fakeState(),r=new WingRoom(state,env,extra);return {state,r,join(pilot,name){const ws=fakeSocket();r.attach(ws,pilot,name);return ws;}};}
const send=(r,ws,msg)=>r.webSocketMessage(ws,typeof msg==='string'?msg:JSON.stringify(msg));
const gas={id:'t1',kind:'gas',label:'Gas site',startedAt:Date.now(),durationMs:3600000,owner:1,shared:true,meta:{system:'x'}};
test('wing room: a connecting app gets the state first, and presence is announced to both',()=>{
 const {join}=room(),a=join(FIO,'Fiofka');assert.equal(a.sent[0].type,'state');assert.deepEqual(a.sent[0].timers,[]);assert.deepEqual(a.sent[0].items,[]);
 const b=join(DEC,'Decxus');assert.equal(b.sent[0].type,'state');assert.deepEqual(b.last('presence').presence.map(p=>p.pilot).sort(),[FIO,DEC]);
 assert.deepEqual(a.last('presence').presence.map(p=>p.pilot).sort(),[FIO,DEC],'the first app hears the second join');
});
test('wing room: timers fan out to the other pilot only, `from` and `owner` are the authenticated pilot, private timers stay private',async()=>{
 const {r,join}=room(),a=join(FIO,'Fiofka'),b=join(DEC,'Decxus');a.sent.length=0;b.sent.length=0;
 await send(r,a,{type:'timer.upsert',from:DEC,id:'m1',timer:{...gas,owner:DEC}});
 const got=b.sent.find(m=>m.type==='timer.upsert');assert.equal(got.from,FIO);assert.equal(got.timer.owner,FIO);assert.equal(got.id,'m1');assert.ok(Math.abs(got.at-Date.now())<5000);
 assert.ok(!a.sent.some(m=>m.type==='timer.upsert'),'not echoed to the sender');
 // Another pilot cannot change or remove it.
 await send(r,b,{type:'timer.upsert',timer:{...gas,label:'mine now'}});assert.equal(b.last('error').code,'not_your_timer');
 await send(r,b,{type:'timer.remove',timer:{id:'t1'}});assert.equal(b.last('error').code,'not_your_timer');
 // A reconnecting app sees it in the snapshot.
 const c=join(DEC,'Decxus');assert.equal(c.sent[0].timers[0].id,'t1');
 await send(r,a,{type:'timer.upsert',timer:{...gas,shared:false}});assert.equal(b.last('timer.remove').timer.id,'t1','making a timer private removes it for the wingmate');
 assert.deepEqual(join(DEC,'Decxus').sent[0].timers,[]);
 await send(r,a,{type:'timer.upsert',id:'p',timer:{...gas,id:'private',shared:false}});assert.ok(!b.sent.some(m=>m.timer?.id==='private'));assert.deepEqual(room().r.snapshot().timers,[]);
 await send(r,a,{type:'timer.upsert',timer:gas});await send(r,a,{type:'timer.remove',timer:{id:'t1'}});assert.equal(b.last('timer.remove').timer.id,'t1');assert.deepEqual(r.snapshot().timers,[]);
});
test('wing room: plans and pings are delivered and kept (the last 50), pings may carry a system only when sent',async()=>{
 const {r,join}=room(),a=join(FIO,'Fiofka'),b=join(DEC,'Decxus');
 await send(r,a,{type:'ping',kind:'help',text:'tackled'});assert.deepEqual([b.last('ping').kind,b.last('ping').text,b.last('ping').system],['help','tackled',undefined]);
 await send(r,a,{type:'ping',kind:'omw',system:30000142});assert.equal(b.last('ping').system,30000142);
 await send(r,a,{type:'plan.share',plan:{kind:'haul',title:'Jita to Amarr',summary:'3 jumps',route:[30000142,30002187,5,'x']}});assert.deepEqual(b.last('plan.share').plan.route,[30000142,30002187]);
 for(let i=0;i<60;i++)await send(r,a,{type:'ping',kind:'custom',text:`n${i}`}),a.rates=null,r.rates=new WeakMap();
 const items=r.snapshot().items;assert.equal(items.length,MAX_ITEMS);assert.equal(items.at(-1).text,'n59');assert.equal(items[0].text,'n10');
 await send(r,a,{type:'ping',kind:'nope'});assert.equal(a.last('error').code,'invalid_ping');
 await send(r,a,{type:'plan.share',plan:{kind:'sell',title:''}});assert.equal(a.last('error').code,'invalid_plan');
 await send(r,a,{type:'wat'});assert.equal(a.last('error').code,'unknown_type');
 await send(r,a,'{nope');assert.equal(a.last('error').code,'bad_json');
 await send(r,a,'x'.repeat(9000));assert.equal(a.last('error').code,'too_large');
});
test('wing room: presence reports the timer count; a closed socket leaves; flooding is limited',async()=>{
 const {r,join}=room(),a=join(FIO,'Fiofka'),b=join(DEC,'Decxus');
 await send(r,a,{type:'presence',timers:3});assert.deepEqual(b.last('presence').presence.find(p=>p.pilot===FIO),{pilot:FIO,name:'Fiofka',online:true,timers:3});
 await r.webSocketClose(a);assert.deepEqual(b.last('presence').presence.map(p=>p.pilot),[DEC]);
 let limited=false;for(let i=0;i<50;i++){await send(r,b,{type:'ping',kind:'help'});if(b.last('error')?.code==='rate_limited')limited=true;}assert.ok(limited);
});
test('wing room: timers expire a day after they end; a timer is validated',()=>{
 const {r}=room(),now=Date.now();
 const old={...gas,id:'old',startedAt:now-3*DAY,durationMs:3600000},fresh={...gas,id:'new',startedAt:now-2*3600000};
 for(const t of [old,fresh,{...gas,id:'paused',startedAt:now-5*DAY,durationMs:1000,pausedAt:now-3600000}])r.apply({type:'timer.upsert',timer:t},FIO,'Fiofka',now);
 assert.deepEqual(r.snapshot(now).timers.map(t=>t.id).sort(),['new','paused']);
 assert.equal(timerExpiry(fresh),fresh.startedAt+fresh.durationMs+DAY);
 assert.equal(r.snapshot(now+2*DAY).timers.length,0);
 for(const bad of [null,{},{...gas,id:''},{...gas,durationMs:-1},{...gas,durationMs:8*DAY},{...gas,label:'x'.repeat(81)},{...gas,meta:{a:'x'.repeat(3000)}},{...gas,startedAt:'now'}])assert.equal(cleanTimer(bad,FIO),null);
 assert.equal(cleanTimer(gas,FIO).owner,FIO);
});
test('wing room: no push without the FCM secrets (nothing is fetched); with them a wingmate who is away gets a data message',async()=>{
 const calls=[];const fetchImpl=async(url,init)=>{calls.push({url:String(url),init});if(String(url).includes('oauth2'))return new Response(JSON.stringify({access_token:'at',expires_in:3600}));return new Response('{}',{status:calls.at(-1).init.body.includes('dead')?404:200});};
 const app=setup();app.env.DB.raw.prepare('INSERT INTO push_tokens (token, character_id, updated_at) VALUES (?, ?, ?), (?, ?, ?), (?, ?, ?)').run('t-dec-1',DEC,1,'t-dec-dead',DEC,2,'t-fio',FIO,3);
 const none=room({DB:app.env.DB},{fetchImpl}),a=none.join(FIO,'Fiofka');await send(none.r,a,{type:'ping',kind:'help'});assert.equal(calls.length,0,'a no-op without secrets');
 const pair=generateKeyPairSync('rsa',{modulusLength:2048}),account={client_email:'svc@x.iam',private_key:pair.privateKey.export({type:'pkcs8',format:'pem'}),token_uri:'https://oauth2.googleapis.com/token'};
 const env={DB:app.env.DB,FCM_SERVICE_ACCOUNT:JSON.stringify(account),FCM_PROJECT_ID:'proj'};
 const on=room(env,{fetchImpl}),f=on.join(FIO,'Fiofka');
 await send(on.r,f,{type:'ping',kind:'help',text:'tackled',system:30000142});
 const exchange=calls.find(c=>c.url.includes('oauth2'));assert.ok(exchange);const jwt=new URLSearchParams(String(exchange.init.body)).get('assertion'),[h,p,sig]=jwt.split('.');
 assert.equal(JSON.parse(Buffer.from(h,'base64url')).alg,'RS256');assert.equal(JSON.parse(Buffer.from(p,'base64url')).iss,'svc@x.iam');
 const {verify}=await import('node:crypto');assert.ok(verify('RSA-SHA256',Buffer.from(`${h}.${p}`),pair.publicKey,Buffer.from(sig,'base64url')),'a real RS256 signature');
 const pushes=calls.filter(c=>c.url.includes('fcm.googleapis.com/v1/projects/proj/messages:send'));assert.deepEqual(pushes.map(c=>JSON.parse(c.init.body).message.token).sort(),['t-dec-1','t-dec-dead'],'only the wingmate\'s devices');
 const msg=JSON.parse(pushes[0].init.body).message;assert.equal(msg.data.kind,'ping');assert.equal(msg.data.from,'Fiofka');assert.ok(!JSON.stringify(msg).includes('30000142'),'no location in a push');assert.equal(pushes[0].init.headers.Authorization,'Bearer at');
 assert.deepEqual(app.env.DB.raw.prepare('SELECT token FROM push_tokens ORDER BY token').all().map(r=>r.token),['t-dec-1','t-fio'],'a token FCM refused is dropped');
 // A connected wingmate is not pushed to; a timer start is.
 calls.length=0;const d=on.join(DEC,'Decxus');await send(on.r,f,{type:'ping',kind:'help'});assert.equal(calls.length,0,'the app is open: no push');on.r.webSocketClose(d);d.closed=true;
 await send(on.r,f,{type:'timer.upsert',timer:{...gas,startedAt:Date.now()-3000000,durationMs:3000500}});assert.equal(JSON.parse(calls.filter(c=>c.url.includes('messages:send')).at(-1).init.body).message.data.kind,'timer.start');
 assert.ok(on.state.alarms.length>0,'an alarm is set for the timer end');
 await new Promise(r=>setTimeout(r,1100));calls.length=0;await on.r.alarm();assert.equal(JSON.parse(calls.filter(c=>c.url.includes('messages:send')).at(-1).init.body).message.data.kind,'timer.end');
 calls.length=0;await on.r.alarm();assert.equal(calls.length,0,'one end push per timer');
 assert.ok((await fcmJwt(account)).split('.').length===3);
});
test('wing room: the REST paths of the room need the pilot header',async()=>{
 const {r}=room();assert.equal((await r.fetch(new Request('https://wing-room/state'))).status,403);
 const ok=await r.fetch(new Request('https://wing-room/state',{headers:{'X-Wing-Pilot':String(FIO)}}));assert.deepEqual(Object.keys(await ok.json()),['timers','items','presence','statuses','session','sessions']);
 assert.equal((await r.fetch(new Request('https://wing-room/nope',{headers:{'X-Wing-Pilot':String(FIO)}}))).status,404);
});
// The Worker's side: the ticket, the socket hand-over, the REST fallback and the device token.
function wingRoomApp(){
 const app=setup(),state=fakeState(),r=new WingRoom(state,{DB:app.env.DB}),forwarded=[];
 app.env.WING_ROOM={idFromName:n=>n,get:name=>({fetch:req=>{forwarded.push({name,url:req.url,pilot:req.headers.get('X-Wing-Pilot'),pilotName:req.headers.get('X-Wing-Name'),upgrade:req.headers.get('Upgrade')});return req.url.endsWith('/socket')?new Response('forwarded'):r.fetch(req);}})};
 return {app,forwarded,r};
}
test('wing routes: ticket, socket hand-over with a bearer or a ticket, upgrade required, expired and forged tickets refused',async()=>{
 const {app,forwarded}=wingRoomApp(),{bearer}=await connect(app),auth={headers:{Authorization:`Bearer ${bearer}`}};
 assert.equal((await app.request('/api/wing/ticket',{method:'POST'})).status,401);
 const {ticket,expires}=await(await app.request('/api/wing/ticket',{method:'POST',...auth})).json();assert.ok(expires>Date.now()&&expires<=Date.now()+60000);assert.ok(ticket.startsWith(`${id}.`));
 assert.equal((await app.request('/api/wing/socket',auth)).status,426,'a plain GET is not a socket');
 const up={Upgrade:'websocket'};
 assert.equal((await app.request('/api/wing/socket',{headers:{...up,...auth.headers}})).status,200);
 assert.deepEqual(forwarded.at(-1),{name:'wing',url:'https://wing-room/socket',pilot:String(id),pilotName:'Fiofka',upgrade:'websocket'});
 assert.equal((await app.request(`/api/wing/socket?ticket=${ticket}`,{headers:up})).status,200);assert.equal(forwarded.at(-1).pilot,String(id),'the ticket names the pilot');
 const [pilot,exp,mac]=ticket.split('.');
 for(const bad of [`${pilot}.${exp}.${mac.slice(1)}x`,`${DEC}.${exp}.${mac}`,`${pilot}.${Date.now()-1}.${mac}`,'garbage'])assert.equal((await app.request(`/api/wing/socket?ticket=${bad}`,{headers:up})).status,401,bad);
 const old=await(async()=>{const realNow=Date.now;Date.now=()=>realNow()-120000;try{return (await(await app.request('/api/wing/ticket',{method:'POST',...auth})).json()).ticket;}finally{Date.now=realNow;}})();
 assert.equal((await app.request(`/api/wing/socket?ticket=${old}`,{headers:up})).status,401,'expired');
 assert.equal((await app.request('/api/wing/socket',{headers:{...up,Authorization:`Bearer ${'a'.repeat(43)}`}})).status,401);
 delete app.env.WING_ROOM;assert.equal((await app.request('/api/wing/socket',{headers:{...up,...auth.headers}})).status,503);
});
test('wing routes: the REST fallback reads and changes the room timers; and nothing about the room reaches a log',async()=>{
 const {app,r}=wingRoomApp(),{bearer}=await connect(app),auth={headers:{Authorization:`Bearer ${bearer}`}};
 const lines=[];const sink=logger.sink;logger.sink=l=>lines.push(l);
 try{
  assert.deepEqual((await(await app.request('/api/wing/timers',auth)).json()).timers,[]);assert.equal((await app.request('/api/wing/timers')).status,401);
  const post=body=>app.request('/api/wing/timers',{method:'POST',...auth,body:JSON.stringify(body)});
  const set=await(await post({timer:{...gas,label:'Secret label'}})).json();assert.equal(set.timers[0].owner,id);assert.equal(set.timers[0].label,'Secret label');
  assert.equal((await post({timer:{...gas,durationMs:-5}})).status,400);
  assert.equal(r.snapshot().timers.length,1);
  assert.deepEqual((await(await post({remove:'t1'})).json()).timers,[]);
  assert.equal((await app.request('/api/wing/timers',{method:'POST',...auth,body:'x'.repeat(9000)})).status,413);
 }finally{logger.sink=sink;}
 const text=lines.join('\n');assert.ok(!text.includes('Secret label')&&!text.includes('t1'));assert.ok(text.includes('/api/wing/timers'));
});
test('push tokens: register, move between pilots, five per pilot, unregister, and removal with the pilot\'s data',async()=>{
 const app=setup(),{bearer}=await connect(app),auth={headers:{Authorization:`Bearer ${bearer}`}},reg=(token,path='register')=>app.request(`/api/push/${path}`,{method:'POST',...auth,body:JSON.stringify({token})});
 assert.equal((await app.request('/api/push/register',{method:'POST',body:'{}'})).status,401);
 assert.equal((await reg('short')).status,400);assert.equal((await app.request('/api/push/register',{method:'POST',...auth,body:'nope'})).status,400);
 for(let i=0;i<7;i++){assert.equal((await reg(`token-${i}-`.padEnd(30,'x'))).status,200);app.env.DB.raw.prepare('UPDATE push_tokens SET updated_at = updated_at + ? WHERE token LIKE ?').run(i,`token-${i}-%`);}
 const rows=app.env.DB.raw.prepare('SELECT token FROM push_tokens ORDER BY updated_at').all();assert.equal(rows.length,5,'five newest per pilot');
 const keep=rows.at(-1).token;assert.equal((await reg(keep,'unregister')).status,200);assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM push_tokens').get().n,4);
 app.env.DB.raw.prepare('UPDATE push_tokens SET character_id = ?').run(DEC);assert.equal((await reg(rows[0].token)).status,200);assert.equal(app.env.DB.raw.prepare('SELECT character_id AS c FROM push_tokens WHERE token = ?').get(rows[0].token).c,id,'a re-registered token moves to the new pilot');
 assert.equal((await app.request('/api/disconnect',{method:'POST',...auth})).status,200);assert.equal(app.env.DB.raw.prepare('SELECT COUNT(*) AS n FROM push_tokens WHERE character_id = ?').get(id).n,0);
});
test('the deploy config binds the wing room as a SQLite Durable Object and the Worker exports it',async()=>{
 const deploy=await readFile(new URL('../scripts/deploy-backend.mjs',import.meta.url),'utf8');
 assert.match(deploy,/durable_objects:\{bindings:\[\{name:'WING_ROOM',class_name:'WingRoom'\}\]\}/);assert.match(deploy,/migrations:\[\{tag:'v1',new_sqlite_classes:\['WingRoom'\]\}\]/);
 assert.equal(typeof (await import('../worker/index.js')).WingRoom,'function');
});
test('the wing room\'s 101 upgrade reaches the runtime untouched (rebuilding a 101 Response throws: the 500 the app saw)',async()=>{
 const {app}=wingRoomApp(),{bearer}=await connect(app);
 // What the Workers runtime returns from a WebSocket handshake: status 101 and a webSocket. A Response can't carry 101
 // outside Workers, so a plain object stands in; the Worker must return it as it is, not rebuild it.
 const socket={accept(){}},upgrade={status:101,webSocket:socket,headers:new Headers(),body:null};
 app.env.WING_ROOM={idFromName:n=>n,get:()=>({fetch:async()=>upgrade})};
 const res=await app.request('/api/wing/socket',{headers:{Upgrade:'websocket',Authorization:`Bearer ${bearer}`,Origin:'https://matheusfiorin.github.io'}});
 assert.equal(res,upgrade,'the handshake is passed through');assert.equal(res.webSocket,socket);
});

// ── EVE mail (Evanova port, spec 3.8) ──
const MAIL_SCOPES=[...REQUESTED_SCOPES,SOCIAL_SCOPES.mail];
const mailFixture=(extra={})=>({scopes:MAIL_SCOPES,
 mails:[{mail_id:11,from:2112000002,subject:'Fleet tonight',timestamp:'2026-12-08T20:00:00Z',labels:[1],is_read:false,recipients:[{recipient_id:id,recipient_type:'character'}]},
  {mail_id:10,from:id,subject:'x'.repeat(300),timestamp:'2026-12-07T10:00:00Z',labels:[2],is_read:true,recipients:[{recipient_id:145000001,recipient_type:'mailing_list'},{recipient_id:1,recipient_type:'bogus'}]}],
 mailLabels:{labels:[{label_id:1,name:'Inbox',unread_count:1,color:'#ffffff'},{label_id:2,name:'Sent',unread_count:0},{label_id:4,name:'[Corp]',unread_count:0,color:'not a colour'}],total_unread_count:1},
 mailLists:[{mailing_list_id:145000001,name:'Wing Ops'}],
 mailBody:mid=>mid===11?{body:'<font size="12">Form up at <b>Jita</b></font><br><a href="showinfo:5//30000142">Jita</a>',from:2112000002,subject:'Fleet tonight',timestamp:'2026-12-08T20:00:00Z',read:false,labels:[1],recipients:[{recipient_id:id,recipient_type:'character'}]}:null,...extra});
test('the social scopes are known, optional, and asked for at sign-in',()=>{
 assert.deepEqual(SOCIAL_SCOPES,{mail:'esi-mail.read_mail.v1',contacts:'esi-characters.read_contacts.v1',calendar:'esi-calendar.read_calendar_events.v1'});
 for(const scope of Object.values(SOCIAL_SCOPES)){assert.equal(REQUESTED_SCOPES.includes(scope),ASK_SOCIAL,scope);assert.ok(!SCOPES.includes(scope),`${scope} is not required`);}
});
test('a pilot without the mail scope keeps syncing, sees no permission, and mail is never asked for',async()=>{
 const app=setup({...mailFixture(),scopes:REQUESTED_SCOPES.filter(s=>s!==SOCIAL_SCOPES.mail)});const {bearer}=await connect(app);
 const got=snap(app);assert.equal(got.skills.total_sp,125000);assert.deepEqual(got.operations.mail,{permission:false});
 assert.ok(!app.calls.some(c=>/\/mail\//.test(c.url)),'nothing is asked without the scope');
 app.env.DB.raw.prepare('UPDATE pilots SET snapshot = ?').run(JSON.stringify({operations:{mail:{permission:true,value:{mails:[{id:11}]}}}}));
 assert.equal((await app.request('/api/mail?id=11',{headers:{Authorization:`Bearer ${bearer}`}})).status,403,'the reader needs the scope too');
});
test('a sync keeps compact mail headers, labels and mailing lists, never a body',async()=>{
 const app=setup(mailFixture());await connect(app);const mail=snap(app).operations.mail;
 assert.equal(mail.permission,true);
 assert.deepEqual(mail.value.mails[0],{id:11,from:2112000002,subject:'Fleet tonight',time:'2026-12-08T20:00:00Z',labels:[1],read:false,to:[[id,'character']]});
 assert.equal(mail.value.mails[1].subject.length,200,'long subjects are cut');assert.deepEqual(mail.value.mails[1].to,[[145000001,'mailing_list']],'unknown recipient kinds are dropped');
 assert.deepEqual(mail.value.labels,[{id:1,name:'Inbox',unread:1,color:'#ffffff'},{id:2,name:'Sent',unread:0},{id:4,name:'[Corp]',unread:0}]);
 assert.deepEqual(mail.value.lists,[{id:145000001,name:'Wing Ops'}]);
 assert.ok(!JSON.stringify(mail).includes('Form up'),'bodies stay out of the snapshot');
 assert.ok(!app.calls.some(c=>/\/mail\/\d+\//.test(c.url)),'the sync never reads a body');
});
test('unchanged mail headers keep the stored labels; a failed label read is asked again next time',async()=>{
 const app=setup({...mailFixture(),mailLabelsFail:true,cache:{ttl:()=>-1000,unchanged:true}});await connect(app);
 let mail=snap(app).operations.mail.value;assert.equal(mail.labels,undefined,'no labels rather than an empty list');assert.equal(mail.mails.length,2);
 await expire(app);await syncPilot(id,app.env,app.fetchImpl,{force:true});
 assert.ok(app.calls.filter(c=>c.url.endsWith('/mail/labels/')).length>=2,'labels asked again while missing');
});
test('one mail body is read on demand, only for the caller\'s own mails, and is passed on as text',async()=>{
 const app=setup(mailFixture());const {bearer}=await connect(app);const headers={Authorization:`Bearer ${bearer}`};
 assert.equal((await app.request('/api/mail?id=11')).status,401);
 const res=await app.request('/api/mail?id=11',{headers});assert.equal(res.status,200);assert.equal(res.headers.get('Cache-Control'),'no-store');
 const got=await res.json();
 assert.equal(got.mailId,11);assert.match(got.body,/^<font size="12">Form up/);assert.equal(got.truncated,false);assert.equal(got.subject,'Fleet tonight');assert.deepEqual(got.to,[[id,'character']]);assert.deepEqual(got.labels,[1]);
 assert.equal((await app.request('/api/mail?id=99',{headers})).status,404,'not in the pilot\'s headers');
 assert.equal(app.calls.filter(c=>/\/mail\/99\//.test(c.url)).length,0,'a stranger\'s mail id never reaches ESI');
 assert.equal((await app.request('/api/mail?id=abc',{headers})).status,400);
 assert.equal((await app.request('/api/mail?id=10',{headers})).status,404,'deleted in game');
 assert.ok(!app.calls.some(c=>c.init?.method==='PUT'),'reading never marks a mail read');
});
test('a long mail body is cut and says so',async()=>{
 const app=setup(mailFixture({mailBody:()=>({body:'a'.repeat(70000),subject:'s'})}));const {bearer}=await connect(app);
 const got=await(await app.request('/api/mail?id=11',{headers:{Authorization:`Bearer ${bearer}`}})).json();
 assert.equal(got.body.length,65536);assert.equal(got.truncated,true);
});
test('mail stays out of the wingmate\'s view',async()=>{
 const app=setup(mailFixture());const {bearer}=await connect(app,{wing3:true});
 const wing=await(await app.request('/api/wing',{headers:{Authorization:`Bearer ${bearer}`}})).text();
 assert.ok(!wing.includes('Fleet tonight')&&!wing.includes('Wing Ops'));
});

// ── Contacts (Evanova port, spec 3.9) ──
const contactFixture=(extra={})=>({scopes:[...REQUESTED_SCOPES,SOCIAL_SCOPES.contacts],
 contacts:[{contact_id:2112000002,contact_type:'character',standing:10,label_ids:[1],is_watched:true},{contact_id:98000001,contact_type:'corporation',standing:-7.556,is_blocked:false},
  {contact_id:99000001,contact_type:'alliance',standing:5},{contact_id:500001,contact_type:'faction',standing:0,label_ids:[2,'x']},
  {contact_id:1,contact_type:'bogus',standing:1},{contact_id:2,contact_type:'character',standing:'high'},{contact_id:3,contact_type:'character',standing:12}],
 contactLabels:[{label_id:1,label_name:'Fleet'},{label_id:2,label_name:'x'.repeat(60)},{label_name:'no id'}],...extra});
test('a pilot without the contacts scope keeps syncing, sees no permission, and contacts are never asked for',async()=>{
 const app=setup({...contactFixture(),scopes:REQUESTED_SCOPES.filter(s=>s!==SOCIAL_SCOPES.contacts)});await connect(app);
 const got=snap(app);assert.equal(got.skills.total_sp,125000);assert.deepEqual(got.operations.contacts,{permission:false});
 assert.ok(!app.calls.some(c=>/\/contacts\//.test(c.url)),'nothing is asked without the scope');
});
test('a sync keeps compact contacts and their labels',async()=>{
 const app=setup(contactFixture());await connect(app);const contacts=snap(app).operations.contacts;
 assert.equal(contacts.permission,true);
 assert.deepEqual(contacts.value.contacts,[{id:2112000002,type:'character',standing:10,labels:[1],watched:true},{id:98000001,type:'corporation',standing:-7.56},
  {id:99000001,type:'alliance',standing:5},{id:500001,type:'faction',standing:0,labels:[2]},{id:3,type:'character',standing:10}],'unknown kinds and bad standings are dropped; standings stay within -10 to 10');
 assert.deepEqual(contacts.value.labels,[{id:1,name:'Fleet'},{id:2,name:'x'.repeat(40)}]);
});
test('unchanged contacts keep the stored labels; a failed label read is asked again next time',async()=>{
 const app=setup({...contactFixture(),contactLabelsFail:true,cache:{ttl:()=>-1000,unchanged:true}});await connect(app);
 const value=snap(app).operations.contacts.value;assert.equal(value.labels,undefined,'no labels rather than an empty list');assert.equal(value.contacts.length,5);
 await expire(app);await syncPilot(id,app.env,app.fetchImpl,{force:true});
 assert.equal(snap(app).operations.contacts.value.contacts.length,5,'the stored contacts stand on an unchanged answer');
 assert.ok(app.calls.filter(c=>c.url.endsWith('/contacts/labels/')).length>=2,'labels asked again while missing');
});
test('contacts stay out of the wingmate\'s view',async()=>{
 const app=setup(contactFixture());const {bearer}=await connect(app,{wing3:true});
 const wing=await(await app.request('/api/wing',{headers:{Authorization:`Bearer ${bearer}`}})).text();
 assert.ok(!wing.includes('2112000002')&&!wing.includes('Fleet'));
});

// ── Calendar (Evanova port, spec 3.12) ──
const eventDetail=e=>({event_id:e,date:'2026-12-20T19:00:00Z',duration:90,importance:1,owner_id:98000001,owner_name:'Wing Corp',owner_type:'corporation',response:'accepted',title:'Fleet',text:`<b>Form up</b> ${e}`});
const calendarFixture=(extra={})=>({scopes:[...REQUESTED_SCOPES,SOCIAL_SCOPES.calendar],
 calendar:[{event_id:7,event_date:'2026-12-20T19:00:00Z',title:'Fleet',importance:1,event_response:'accepted'},{event_id:8,event_date:'2026-12-21T12:00:00Z',title:'x'.repeat(250),importance:0,event_response:'maybe'},
  {event_id:9,event_date:'not a date',title:'Broken'},{title:'No id',event_date:'2026-12-22T00:00:00Z'}],
 event:eventDetail,...extra});
test('stepCalendar keeps details while an event stands, reads ten a sync, and marks the gone ones',async()=>{
 const {stepCalendar,EVENT_DETAILS_PER_SYNC}=await import('../worker/pilotdata.js');
 const many=Array.from({length:12},(_,i)=>({event_id:100+i,event_date:`2026-12-${10+i}T00:00:00Z`,title:`E${i}`}));
 let asked=0;const get=async e=>{asked++;if(e===101){const error=new Error('gone');error.upstream=404;throw error;}return {duration:60,owner_id:1,owner_name:'CCP',owner_type:'eve_server',text:`t${e}`};};
 const first=await stepCalendar(many,undefined,{get,room:()=>40});
 assert.equal(asked,EVENT_DETAILS_PER_SYNC);assert.equal(first.pending,true);
 assert.deepEqual(first.events[0].detail,{duration:60,owner:{id:1,name:'CCP',type:'eve_server'},text:'t100'});
 assert.equal(first.events[1].detail,false,'a 404 is remembered');
 const second=await stepCalendar(undefined,first,{get,room:()=>40});
 assert.equal(asked,12,'only the two left are read');assert.equal(second.pending,undefined);
 const moved=await stepCalendar([{...many[0],event_date:'2026-12-30T00:00:00Z'},...many.slice(1)],second,{get,room:()=>40});
 assert.equal(asked,13,'a moved event is read again, the rest keep theirs');assert.equal(moved.events[1].detail,false);
 const broke=await stepCalendar([{event_id:5,event_date:'2026-12-10T00:00:00Z',title:'A'}],undefined,{get:async()=>{throw new Error('503');},room:()=>40});
 assert.equal(broke.pending,true);assert.equal(broke.events[0].detail,undefined,'a failed read is asked again next sync');
 assert.equal((await stepCalendar(many,undefined,{get,room:()=>0})).pending,true,'no budget: nothing read');
});
test('a pilot without the calendar scope keeps syncing, sees no permission, and the calendar is never asked for',async()=>{
 const app=setup({...calendarFixture(),scopes:REQUESTED_SCOPES.filter(s=>s!==SOCIAL_SCOPES.calendar)});await connect(app);
 const got=snap(app);assert.equal(got.skills.total_sp,125000);assert.deepEqual(got.operations.calendar,{permission:false});
 assert.ok(!app.calls.some(c=>/\/calendar\//.test(c.url)),'nothing is asked without the scope');
});
test('a sync keeps the upcoming events with their details',async()=>{
 const app=setup(calendarFixture());await connect(app);const calendar=snap(app).operations.calendar;
 assert.equal(calendar.permission,true);assert.equal(calendar.value.pending,undefined);
 assert.deepEqual(calendar.value.events,[
  {id:7,date:'2026-12-20T19:00:00Z',title:'Fleet',response:'accepted',important:true,detail:{duration:90,owner:{id:98000001,name:'Wing Corp',type:'corporation'},text:'<b>Form up</b> 7'}},
  {id:8,date:'2026-12-21T12:00:00Z',title:'x'.repeat(200),response:'not_responded',detail:{duration:90,owner:{id:98000001,name:'Wing Corp',type:'corporation'},text:'<b>Form up</b> 8'}}],
  'events without an id or a date are dropped; an unknown response reads as not responded');
});
test('an unchanged calendar keeps its details; a failed detail is read again next sync',async()=>{
 const options={...calendarFixture(),eventFail:true,cache:{ttl:()=>-1000,unchanged:true}},app=setup(options);await connect(app);
 let value=snap(app).operations.calendar.value;assert.equal(value.pending,true);assert.ok(value.events.every(e=>e.detail===undefined));
 options.eventFail=false;await expire(app);await syncPilot(id,app.env,app.fetchImpl,{force:true});
 value=snap(app).operations.calendar.value;assert.equal(value.pending,undefined);assert.equal(value.events.length,2,'the stored events stand on an unchanged answer');
 assert.equal(value.events[0].detail.text,'<b>Form up</b> 7');
 const before=app.calls.length;await expire(app);await syncPilot(id,app.env,app.fetchImpl,{force:true});
 assert.ok(!app.calls.slice(before).some(c=>/\/calendar\/\d+\/$/.test(new URL(c.url).pathname)),'details already read are not asked again');
});
test('the calendar stays out of the wingmate\'s view',async()=>{
 const app=setup(calendarFixture());const {bearer}=await connect(app,{wing3:true});
 const wing=await(await app.request('/api/wing',{headers:{Authorization:`Bearer ${bearer}`}})).text();
 assert.ok(!wing.includes('Form up')&&!wing.includes('Wing Corp'));
});
