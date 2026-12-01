// The wing room's coordination messages (worker/wingroom.js): live status, acknowledgements and shared sessions. The Durable
// Object is tested directly over SQLite, as in worker.test.js; these tests cover only the types added after timers, plans and pings.
import test from 'node:test';
import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import {readFile} from 'node:fs/promises';
import {generateKeyPairSync} from 'node:crypto';
import {mock} from 'node:test';
import {fromSnapshot,snapshot as chainSnapshot,apply as applyOp} from '../chain.js';
import {PROTOCOL,MAX_PART,MAX_CHAIN_MESSAGE,LINK_PUSH_GAP,parts} from '../worker/wingroom.js';
import {WingRoom,cleanStatus,cleanSession,cleanContrib,cleanOp,cleanAdd,sessionTotals,STATUS_TTL,DAY,MAX_SESSIONS,MAX_ROUTE,MAX_OPS,MAX_ADDS,MAX_ISK} from '../worker/wingroom.js';

const FIO=2124810474,DEC=2124815118,JITA=30000142,PERIMETER=30000144,AMARR=30002187;
function fakeState(){
 const raw=new DatabaseSync(':memory:'),sockets=[],alarms=[];
 return {raw,sockets,alarms,storage:{sql:{exec(text,...bind){const st=raw.prepare(text);return {toArray:()=>st.columns().length?st.all(...bind):(st.run(...bind),[])};}},setAlarm:async at=>{alarms.push(at);}},
  acceptWebSocket(ws){sockets.push(ws);},getWebSockets:()=>sockets.filter(w=>!w.closed)};
}
function fakeSocket(){return {sent:[],closed:false,att:null,send(m){this.sent.push(JSON.parse(m));},serializeAttachment(a){this.att=a;},deserializeAttachment(){return this.att;},close(){this.closed=true;},all(type){return this.sent.filter(m=>m.type===type);},last(type){return [...this.sent].reverse().find(m=>m.type===type);}};}
function room(env={},extra={}){const state=fakeState(),r=new WingRoom(state,env,extra);return {state,r,join(pilot,name){const ws=fakeSocket();r.attach(ws,pilot,name);return ws;}};}
const send=(r,ws,msg)=>r.webSocketMessage(ws,typeof msg==='string'?msg:JSON.stringify(msg));
// A D1 stand-in with only the push_tokens table (worker/migrations/0013_push_tokens.sql).
async function pushDb(){
 const db=new DatabaseSync(':memory:');db.exec(await readFile(new URL('../worker/migrations/0013_push_tokens.sql',import.meta.url),'utf8'));
 return {raw:db,prepare(sql){return {bind(...v){const st=db.prepare(sql);return {all:async()=>({results:st.all(...v)}),run:async()=>st.run(...v),first:async()=>st.get(...v)||null};}};}};
}
async function pushRoom(){
 const calls=[],fetchImpl=async(url,init)=>{calls.push({url:String(url),init});return String(url).includes('oauth2')?new Response(JSON.stringify({access_token:'at',expires_in:3600})):new Response('{}');};
 const DB=await pushDb();DB.raw.prepare('INSERT INTO push_tokens (token, character_id, updated_at) VALUES (?, ?, ?), (?, ?, ?)').run('t-dec',DEC,1,'t-fio',FIO,2);
 const key=generateKeyPairSync('rsa',{modulusLength:2048}).privateKey.export({type:'pkcs8',format:'pem'});
 const r=room({DB,FCM_SERVICE_ACCOUNT:JSON.stringify({client_email:'svc@x',private_key:key}),FCM_PROJECT_ID:'p'},{fetchImpl});
 return {...r,pushes:()=>calls.filter(c=>c.url.includes('messages:send')).map(c=>JSON.parse(c.init.body).message.data),calls};
}

test('status: a pilot\'s live status reaches the wingmate, is kept for a rejoin, and sharing off clears it',async()=>{
 const {r,join}=room(),a=join(FIO,'Fiofka'),b=join(DEC,'Decxus');
 assert.deepEqual(a.sent[0].statuses,[],'the snapshot names statuses');
 await send(r,a,{type:'status',status:{system:JITA,docked:false,shipType:17478,ship:'Retriever',activity:'mining',destination:AMARR,route:[JITA,PERIMETER,AMARR]}});
 const got=b.last('status');assert.equal(got.from,FIO);
 assert.deepEqual({...got.status,at:0},{share:true,activity:'mining',system:JITA,docked:false,shipType:17478,ship:'Retriever',destination:AMARR,route:[JITA,PERIMETER,AMARR],pilot:FIO,name:'Fiofka',at:0});
 assert.ok(!a.sent.some(m=>m.type==='status'),'not echoed');
 // The wingmate's phone reconnects later and still sees it.
 const c=join(DEC,'Decxus');assert.equal(c.sent[0].statuses[0].system,JITA);assert.equal(c.sent[0].statuses[0].route.length,3);
 // A newer status replaces the old one: one per pilot.
 await send(r,a,{type:'status',status:{system:PERIMETER,docked:true}});assert.deepEqual(r.snapshot().statuses.map(s=>[s.pilot,s.system,s.docked,s.activity,s.route]),[[FIO,PERIMETER,true,'idle',undefined]]);
 await send(r,a,{type:'status',status:{share:false,system:JITA}});assert.equal(b.last('status').status,null);assert.deepEqual(r.snapshot().statuses,[]);
});
test('status: old statuses expire; every field is validated',()=>{
 const {r}=room(),now=Date.now();
 r.apply({type:'status',status:{system:JITA}},FIO,'Fiofka',now-STATUS_TTL-1);r.apply({type:'status',status:{system:AMARR}},DEC,'Decxus',now-60000);
 assert.deepEqual(r.snapshot(now).statuses.map(s=>s.pilot),[DEC]);
 for(const bad of [null,[],'x',{system:5},{system:'30000142'},{docked:'yes'},{shipType:-1},{shipType:1.5},{ship:'x'.repeat(65)},{activity:'afk'},{destination:1},{route:[JITA,'x']},{route:Array(MAX_ROUTE+1).fill(JITA)},{route:'x'}])
  assert.equal(cleanStatus(bad),null,JSON.stringify(bad));
 assert.deepEqual(cleanStatus({}),{share:true,activity:'idle'});assert.deepEqual(cleanStatus({ship:'',system:null,route:[]}),{share:true,activity:'idle'});
 assert.equal(r.apply({type:'status',status:{system:1}},FIO,'Fiofka').error,'invalid status');
});
test('ack: the wingmate answers a ping seen / on it / can\'t; the answer is kept on the item and only an answer pushes',async()=>{
 const {r,join,pushes}=await pushRoom(),a=join(FIO,'Fiofka');
 await send(r,a,{type:'ping',id:'p1',kind:'help',text:'tackled'});
 const b=join(DEC,'Decxus'),n0=pushes().length;a.sent.length=0;
 await send(r,b,{type:'ack',ref:'p1',kind:'seen'});
 assert.deepEqual([a.last('ack').ref,a.last('ack').kind,a.last('ack').from],['p1','seen',DEC]);
 assert.equal(pushes().length,n0,'a seen never pushes');
 r.webSocketClose(a);a.closed=true;
 await send(r,b,{type:'ack',ref:'p1',kind:'onit'});
 assert.deepEqual(r.snapshot().items.find(i=>i.id==='p1').acks[DEC].kind,'onit');
 const push=pushes().at(-1);assert.deepEqual([push.type,push.kind,push.ack,push.from,push.pilot],['ack','ack','onit','Decxus',String(DEC)]);
 // A later "seen" does not undo "on it", and a repeat sends nothing.
 const before=b.sent.length,n=pushes().length;await send(r,b,{type:'ack',ref:'p1',kind:'seen'});await send(r,b,{type:'ack',ref:'p1',kind:'onit'});
 assert.equal(b.sent.length,before,'no error, nothing to say');assert.equal(pushes().length,n);assert.equal(r.snapshot().items[0].acks[DEC].kind,'onit');
 await send(r,b,{type:'ack',ref:'p1',kind:'cant'});assert.equal(r.snapshot().items[0].acks[DEC].kind,'cant','an answer can change');
 // Plans can be acknowledged too; your own items, unknown refs and odd kinds cannot.
 const a2=join(FIO,'Fiofka');await send(r,a2,{type:'plan.share',id:'pl',plan:{kind:'haul',title:'Jita run'}});await send(r,b,{type:'ack',ref:'pl',kind:'onit'});assert.equal(pushes().length,n+1,'the pinger reconnected: the cant pushed, this one did not');
 await send(r,a2,{type:'ack',ref:'pl',kind:'seen'});assert.equal(a2.last('error').code,'own_item');
 await send(r,b,{type:'ack',ref:'nope',kind:'seen'});assert.equal(b.last('error').code,'unknown_ref');
 await send(r,b,{type:'ack',ref:'p1',kind:'maybe'});assert.equal(b.last('error').code,'invalid_ack');
 await send(r,b,{type:'ack',kind:'seen'});assert.equal(b.last('error').code,'invalid_ack');
});
test('session: start together, both contributions add up (timers, systems, ISK), end with a summary both phones keep',async()=>{
 const {r,join}=room(),a=join(FIO,'Fiofka'),b=join(DEC,'Decxus');
 assert.equal(a.sent[0].session,null);assert.deepEqual(a.sent[0].sessions,[]);
 await send(r,a,{type:'session.start',session:{activity:'mining',goal:500e6,where:JITA,title:'Ore run'}});
 const started=b.last('session.start').session;assert.equal(a.last('session.start').session.id,started.id,'the starter gets it too');
 assert.deepEqual([started.activity,started.goal,started.where,started.title,started.startedBy,started.contrib],['mining',500e6,JITA,'Ore run',FIO,{}]);
 await send(r,b,{type:'session.start',session:{activity:'hauling'}});assert.equal(b.last('error').code,'session_active');
 // Timers started during the session count for their owner; a status in a new system counts as visited.
 await send(r,a,{type:'timer.upsert',timer:{id:'t1',kind:'mining',startedAt:Date.now(),durationMs:60000}});
 assert.equal(b.last('session.update').session.contrib[FIO].timers,1);
 await send(r,a,{type:'timer.upsert',timer:{id:'t1',kind:'mining',startedAt:Date.now(),durationMs:90000}});assert.equal(r.snapshot().session.contrib[FIO].timers,1,'an edit is not a new timer');
 await send(r,a,{type:'status',status:{system:JITA}});await send(r,a,{type:'status',status:{system:JITA}});await send(r,b,{type:'status',status:{system:PERIMETER}});await send(r,b,{type:'status',status:{system:JITA}});
 assert.deepEqual(r.snapshot().session.contrib[FIO].systems,[JITA]);assert.deepEqual(r.snapshot().session.contrib[DEC].systems,[PERIMETER,JITA]);
 await send(r,b,{type:'session.contrib',contrib:{isk:120e6,units:9000}});await send(r,a,{type:'session.contrib',contrib:{isk:80.4e6}});await send(r,a,{type:'session.contrib',contrib:{isk:90e6}});
 assert.equal(a.last('session.update').session.contrib[DEC].isk,120e6,'everyone hears a contribution');assert.equal(b.last('session.update').session.contrib[FIO].isk,90e6,'a report replaces the last');
 // A phone that rejoins mid-session gets it in the snapshot.
 const again=join(DEC,'Decxus');assert.equal(again.sent[0].session.id,started.id);
 await send(r,b,{type:'session.end'});
 const ended=a.last('session.end').session;assert.equal(b.last('session.end').session.id,started.id);
 assert.deepEqual(ended.totals,{isk:210e6,units:9000,timers:1,systems:2,mined:0,added:0,value:0});assert.equal(ended.endedBy,DEC);assert.ok(ended.endedAt>=ended.startedAt);
 const snap=r.snapshot();assert.equal(snap.session,null);assert.equal(snap.sessions[0].id,started.id);
 await send(r,a,{type:'session.end'});assert.equal(a.last('error').code,'no_session');
 await send(r,a,{type:'session.contrib',contrib:{isk:1}});assert.equal(a.last('error').code,'no_session');
 await send(r,a,{type:'timer.upsert',timer:{id:'t2',kind:'gas',startedAt:Date.now(),durationMs:60000}});assert.ok(!a.sent.some(m=>m.type==='session.update'&&m.session.contrib[FIO].timers===2),'no session, nothing counted');
});
test('session: a forgotten session ends when a new one starts; ten ended sessions are kept; ending names the session',async()=>{
 const {r,join}=room(),a=join(FIO,'Fiofka'),now=Date.now();
 r.apply({type:'session.start',session:{activity:'exploring'}},DEC,'Decxus',now-DAY-1);
 await send(r,a,{type:'session.start',session:{activity:'ratting'}});
 assert.equal(a.last('session.start').session.activity,'ratting');const old=a.last('session.end').session;assert.equal(old.activity,'exploring');assert.equal(old.endedBy,0,'ended by the room');
 const current=r.snapshot().session.id;await send(r,a,{type:'session.end',session:{id:'someone-else'}});assert.equal(a.last('error').code,'no_session');assert.equal(r.snapshot().session.id,current);
 for(let i=0;i<MAX_SESSIONS+3;i++){r.apply({type:'session.end'},FIO,'Fiofka',now+i*2);r.apply({type:'session.start',session:{activity:'pvp'}},FIO,'Fiofka',now+i*2+1);}
 assert.equal(r.snapshot().sessions.length,MAX_SESSIONS);assert.equal(r.state.raw.prepare('SELECT COUNT(*) AS n FROM sessions WHERE active = 0').get().n,MAX_SESSIONS,'older ones are deleted');
});
test('session: inputs are validated',()=>{
 for(const bad of [null,{},{activity:'idle'},{activity:'afk'},{activity:'mining',goal:-1},{activity:'mining',goal:2e13},{activity:'mining',where:5},{activity:'mining',title:'x'.repeat(81)}])assert.equal(cleanSession(bad),null,JSON.stringify(bad));
 assert.deepEqual(cleanSession({activity:'hauling',goal:0,title:''}),{activity:'hauling'});
 for(const bad of [null,{},{isk:'1'},{isk:Infinity},{isk:2e13},{units:-1},{units:1.5}])assert.equal(cleanContrib(bad),null,JSON.stringify(bad));
 assert.deepEqual(cleanContrib({isk:-5.6}),{isk:-6},'a wallet can go down');
 assert.deepEqual(sessionTotals({contrib:{}}),{isk:0,units:0,timers:0,systems:0,mined:0,added:0,value:0});
 const {r}=room();assert.equal(r.apply({type:'session.start',session:{activity:'nap'}},FIO,'F').error,'invalid session');assert.equal(r.apply({type:'session.contrib',contrib:{}},FIO,'F').error,'invalid contrib');
});
test('session and timer pushes say what happened in a shape the app reads (type, the sender\'s id and name), never where',async()=>{
 const {r,join,pushes}=await pushRoom(),a=join(FIO,'Fiofka');
 await send(r,a,{type:'session.start',session:{activity:'mining',where:JITA}});
 const p=pushes().at(-1);assert.deepEqual([p.type,p.kind,p.activity,p.from,p.pilot],['session.start','session.start','mining','Fiofka',String(FIO)]);assert.ok(!JSON.stringify(p).includes(String(JITA)));
 await send(r,a,{type:'status',status:{system:JITA,activity:'mining'}});assert.equal(pushes().length,1,'a status never pushes');
 await send(r,a,{type:'session.end'});assert.equal(pushes().at(-1).type,'session.end');
 await send(r,a,{type:'ping',kind:'help'});assert.deepEqual([pushes().at(-1).type,pushes().at(-1).ping],['ping','help']);
});
test('the new types obey the size cap and the rate limit like the old ones',async()=>{
 const {r,join}=room(),a=join(FIO,'Fiofka');
 await send(r,a,JSON.stringify({type:'status',status:{ship:'x'.repeat(9000)}}));assert.equal(a.last('error').code,'too_large');
 let limited=false;for(let i=0;i<45;i++){await send(r,a,{type:'status',status:{system:JITA}});if(a.last('error')?.code==='rate_limited')limited=true;}assert.ok(limited);
});

const op=(id,extra={})=>({id,timer:id,gas:30375,startedAt:Date.now(),units:410,m3:41,value:14.8e6,...extra});
test('session ops: upserted by id, owned by the sender, summed into each pilot\'s mined and the session value; no push',async()=>{
 const {r,join,pushes}=await pushRoom(),a=join(FIO,'Fiofka'),b=join(DEC,'Decxus');
 await send(r,a,{type:'session.op',op:op('o1')});assert.equal(a.last('error').code,'no_session','an op needs a running session');
 await send(r,a,{type:'session.start',session:{activity:'mining',goal:500e6}});const n=pushes().length;
 await send(r,a,{type:'session.op',op:op('o1')});await send(r,b,{type:'session.op',op:op('o2',{value:10e6,units:300})});
 let s=a.last('session.update').session;assert.deepEqual(s.ops.map(o=>[o.id,o.by,o.value]),[['o1',FIO,14.8e6],['o2',DEC,10e6]]);
 assert.equal(b.last('session.update').session.contrib[FIO].mined,14.8e6,'the wingmate and the sender both hear it');
 // The same id updates in place: the estimate grows, the op ends.
 await send(r,a,{type:'session.op',op:op('o1',{units:820,m3:82,value:29.6e6,endedAt:Date.now()+1000})});
 s=r.snapshot().session;assert.equal(s.ops.length,2);assert.deepEqual([s.ops[0].units,s.ops[0].endedAt>0,s.contrib[FIO].mined,s.contrib[DEC].mined],[820,true,29.6e6,10e6]);
 // Only the owner may change an op; the room sets the owner, whatever the client says.
 await send(r,b,{type:'session.op',op:op('o1',{value:1})});assert.equal(b.last('error').code,'not_your_op');assert.equal(r.snapshot().session.ops[0].value,29.6e6);
 await send(r,b,{type:'session.op',op:{...op('o3'),by:FIO}});assert.equal(r.snapshot().session.ops[2].by,DEC);
 assert.deepEqual(r.snapshot().session.contrib[FIO].timers===undefined,false);
 assert.equal(pushes().length,n,'an op update never pushes');
 assert.deepEqual(sessionTotals(r.snapshot().session),{...sessionTotals(r.snapshot().session),mined:29.6e6+10e6+14.8e6,added:0,value:29.6e6+10e6+14.8e6});
 await send(r,a,{type:'session.end'});const ended=a.last('session.end').session;assert.equal(ended.totals.value,54.4e6);assert.equal(ended.ops.length,3,'the ended session keeps its operations');
});
test('session ops: at most 60 per session, and the numbers are validated',async()=>{
 const {r,join}=room(),a=join(FIO,'Fiofka');await send(r,a,{type:'session.start',session:{activity:'mining'}});
 for(let i=0;i<MAX_OPS;i++)assert.ok(!r.apply({type:'session.op',op:op('o'+i)},FIO,'F').error);
 assert.equal(r.apply({type:'session.op',op:op('extra')},FIO,'F').error,'too many ops');assert.ok(!r.apply({type:'session.op',op:op('o3',{units:5})},FIO,'F').error,'an existing op still updates at the cap');
 for(const bad of [null,{},op('x',{id:''}),op('x',{gas:0}),op('x',{gas:1.5}),op('x',{units:-1}),op('x',{units:1.5}),op('x',{m3:-1}),op('x',{m3:NaN}),op('x',{value:MAX_ISK+1}),op('x',{value:-1}),op('x',{value:'5'}),op('x',{startedAt:-1}),op('x',{endedAt:1}),op('x',{timer:''}),op('x',{timer:'t'.repeat(65)})])assert.equal(cleanOp(bad,FIO),null,JSON.stringify(bad));
 assert.deepEqual(cleanOp({id:'a',gas:30375,startedAt:5,units:3,m3:2.555,value:99.6,junk:1},FIO),{id:'a',by:FIO,gas:30375,startedAt:5,units:3,m3:2.56,value:100});
});
test('session adds: appended with who and when, summed per pilot and in the value, a short push for a positive amount only, capped at 50',async()=>{
 const {r,join,pushes}=await pushRoom(),a=join(FIO,'Fiofka'),b=join(DEC,'Decxus');
 await send(r,a,{type:'session.add',amount:1e6});assert.equal(a.last('error').code,'no_session');
 await send(r,a,{type:'session.start',session:{activity:'mining',goal:100e6}});b.closed=true;
 await send(r,a,{type:'session.add',id:'add1',amount:12e6,note:'Sold the paste'});
 const p=pushes().at(-1);assert.deepEqual([p.type,p.kind,p.amount,p.from],['session.add','session.add','12000000','Fiofka']);assert.ok(!/system|route|where/i.test(Object.keys(p).join()));
 b.closed=false;await send(r,a,{type:'session.add',id:'add1',amount:12e6,note:'Sold the paste'});assert.equal(r.snapshot().session.adds.length,1,'a resent add is not counted twice');
 await send(r,b,{type:'session.add',amount:-2e6});const s=a.last('session.update').session;
 assert.deepEqual(s.adds.map(x=>[x.id==='add1'||x.id.length>8,x.by,x.amount,x.note]),[[true,FIO,12e6,'Sold the paste'],[true,DEC,-2e6,'']]);assert.ok(s.adds.every(x=>x.at>0));
 assert.deepEqual([s.contrib[FIO].added,s.contrib[DEC].added],[12e6,-2e6]);b.closed=true;const n=pushes().length;
 await send(r,a,{type:'session.add',amount:-1e6});assert.equal(pushes().length,n,'a correction is silent');
 assert.deepEqual(sessionTotals(r.snapshot().session).added,9e6);assert.equal(sessionTotals(r.snapshot().session).value,9e6);
 for(const bad of [null,{},{amount:0},{amount:'5'},{amount:NaN},{amount:MAX_ISK+1},{amount:-MAX_ISK-1},{amount:5,note:'x'.repeat(81)},{amount:5,note:7}])assert.equal(cleanAdd(bad),null,JSON.stringify(bad));
 assert.deepEqual(cleanAdd({amount:12.5e6,note:''}),{amount:12.5e6});
 for(let i=0;i<MAX_ADDS;i++)r.apply({type:'session.add',amount:1},FIO,'F');assert.equal(r.apply({type:'session.add',amount:1},FIO,'F').error,'too many adds');assert.equal(r.snapshot().session.adds.length,MAX_ADDS);
});

// ---- protocol 3: the chain (S04). Ops go through chain.js; these tests cover what the room adds: order, storage, fan-out, limits. ----
const J=n=>31000000+n,H=3600000,T=1800000000000;
let opN=0;
// An op as a client sends it; `base` is the room seq it had seen (here: everything, unless the test says otherwise).
const cop=(op,base=1e9,epoch=0)=>({opId:'c'+(++opN),base,epoch,...op});
const chainOp=(r,ws,ops,extra={})=>send(r,ws,{type:'chain.op',ops,...extra});
// Passage lists are keyed by link in whatever order storage returns them; nothing depends on that order (chain.js breaks time ties by
// link id), so a comparison sorts them.
const canon=c=>{const s=chainSnapshot(c);s.passages.sort((x,y)=>x[0]<y[0]?-1:1);return s;};
const rows=(state,t)=>state.raw.prepare(`SELECT COUNT(*) AS n FROM ${t}`).get().n;
const direct=(r,ops,by=FIO,now=Date.now())=>{const out={applied:[],rejected:[],dropped:[]};for(let i=0;i<ops.length;i+=50){const x=r.chainOps(ops.slice(i,i+50),by,now);for(const k in out)out[k].push(...x[k]);}return out;};
const sigIds=(s,n)=>Array.from({length:n},(_,i)=>`${String.fromCharCode(65+s%26)}${String.fromCharCode(65+Math.floor(s/26)%26)}Z-${String(i).padStart(3,'0')}`);
const paste=(sys,ids)=>cop({op:'sig.paste',sys,pasteId:'p'+(++opN),chunk:{i:0,n:1},added:ids.map(id=>({id,kind:'sig',group:'wormhole',name:'Unstable Wormhole'}))});
// A chain at every cap of D-23/D-31, built the way pilots would: 300 named systems, 600 typed links, 3,000 sigs, 2,000 passages,
// 20 KB of notes and 200 structures.
function atCaps(r,now=Date.now()-DAY){
 const ops=[];
 for(let i=1;i<=300;i++)ops.push(cop({op:'sys.add',id:J(i),x:(i%50)*14,y:Math.floor(i/50)*6}),cop({op:'sys.set',id:J(i),fields:{name:`J${String(100000+i)}`,status:'friendly',labels:['A']}}));
 for(let i=1;i<=300;i++)for(const d of [1,2])ops.push(cop({op:'link.add',a:J(i),b:J((i+d-1)%300+1),type:'wormhole',wh:'C247',size:'L'}));
 for(let s=1;s<=15;s++){const ids=sigIds(s,200);ops.push(paste(J(s),ids.slice(0,100)),paste(J(s),ids.slice(100)));}
 assert.deepEqual(direct(r,ops,FIO,now).rejected,[]);
 const more=[];
 for(let k=0;k<100;k++)for(let p=0;p<20;p++)more.push(cop({op:'pass.add',link:`${J(k+1)}-${J(k+2)}-0`,pilot:p%2?'Fiofka':'Decxus',shipType:587,mass:1e6}));
 for(let i=1;i<=10;i++)more.push(cop({op:'sys.set',id:J(i),fields:{notes:'n'.repeat(2000)}}));
 for(let s=1;s<=10;s++)for(let k=0;k<20;k++)more.push(cop({op:'struct.set',sys:J(s),id:'s'+k,fields:{typeId:81826,name:'Metenox Moon Drill',owner:'Some Corp'}}));
 assert.deepEqual(direct(r,more,FIO,now).rejected,[]);
}

test('chain.op applies, fans out to subscribed sockets with seq, acks sender, rejects with reasons',async()=>{
 const {state,r,join}=room(),a=join(FIO,'Fiofka'),b=join(DEC,'Decxus'),quiet=join(DEC,'Decxus');
 assert.deepEqual(a.sent[0].chain,{seq:0,systems:0,links:0},'the hello carries counts only');
 await send(r,a,{type:'chain.sync'});await send(r,b,{type:'chain.sync'});
 assert.equal(a.att.chain,true,'chain.sync subscribes the socket, in its attachment (it survives hibernation)');
 a.sent.length=0;b.sent.length=0;
 await chainOp(r,a,[cop({op:'sys.add',id:J(1),x:0,y:0}),cop({op:'link.add',a:J(1),b:J(2),type:'wormhole'}),cop({op:'sys.add',id:-1}),cop({op:'teleport'}),cop({op:'link.add',a:J(1),b:J(1),type:'wormhole'}),cop({op:'sys.add',id:J(1)})],{id:'m1'});
 const theirs=b.last('chain.ops'),mine=a.last('chain.ops');
 assert.deepEqual(theirs.ops.map(o=>[o.seq,o.op,o.by,o.at>0]),[[1,'sys.add',FIO,true],[2,'link.add',FIO,true]]);
 assert.deepEqual([theirs.id,theirs.from,'rejected' in theirs],['m1',FIO,false]);
 assert.equal(theirs.ops[1].id,`${J(1)}-${J(2)}-0`,'the room decides the link id and the new system\'s place, so replays agree');assert.equal(theirs.ops[1].sys[0].id,J(2));
 assert.deepEqual(mine.ops,theirs.ops);assert.equal(a.sent.filter(m=>m.type==='chain.ops').length,1,'the sender gets one frame: the fan-out and its acknowledgement');
 assert.deepEqual(mine.rejected.map(x=>x.error),['bad system id','unknown op','a link needs two different systems']);assert.ok(mine.rejected.every(x=>x.opId.startsWith('c')));
 assert.deepEqual(mine.dropped.map(x=>x.reason),['unchanged'],'adding a system that is there changes nothing, and says so');
 assert.ok(!quiet.sent.some(m=>m.type.startsWith('chain.')),'a socket that never sent chain.sync hears nothing');
 // Written through in the same turn.
 assert.deepEqual(['chain_systems','chain_links','chain_ops'].map(t=>rows(state,t)),[2,1,2]);
 assert.deepEqual(join(FIO,'Fiofka').sent[0].chain,{seq:2,systems:2,links:1});
 // A batch is 1 to 50 ops.
 for(const ops of [[],Array.from({length:51},()=>cop({op:'sys.add',id:J(9)})),'x',undefined]){await chainOp(r,a,ops);assert.equal(a.last('error').code,'invalid_ops');}
 assert.equal(r.loadChain().seq,2);
});

test('duplicate opId is acknowledged, not re-applied, after hibernation',async()=>{
 const {state,r,join}=room(),a=join(FIO,'Fiofka'),b=join(DEC,'Decxus');
 await send(r,a,{type:'chain.sync'});await send(r,b,{type:'chain.sync'});
 const o=cop({op:'sys.add',id:J(1)});await chainOp(r,a,[o]);
 // The Durable Object is evicted: a new instance over the same storage and the same (hibernated) sockets, nothing in memory.
 const again=new WingRoom(state,{});b.sent.length=0;
 await chainOp(again,a,[o,cop({op:'sys.add',id:J(2)})]);
 const ack=a.last('chain.ops');assert.deepEqual(ack.dropped,[{opId:o.opId,reason:'duplicate',seq:1}]);assert.deepEqual(ack.ops.map(x=>[x.seq,x.id]),[[2,J(2)]]);
 assert.deepEqual(b.last('chain.ops').ops.map(x=>x.id),[J(2)],'the wingmate gets only the new op');
 b.sent.length=0;await chainOp(new WingRoom(state,{}),a,[o]);
 assert.equal(b.sent.length,0,'a batch of repeats sends the wingmate nothing');assert.equal(a.last('chain.ops').dropped[0].reason,'duplicate');
 assert.deepEqual([rows(state,'chain_ops'),rows(state,'chain_systems'),new WingRoom(state,{}).loadChain().seq],[2,2,2]);
 // The log keeps the last 1,000 ops, and with them the opIds it remembers.
 direct(again,Array.from({length:1100},(_,i)=>cop({op:'sys.move',moves:[{id:J(1),x:i+1,y:0}]})));
 assert.equal(rows(state,'chain_ops'),1000);assert.equal(state.raw.prepare('SELECT MIN(seq) AS s FROM chain_ops').get().s,1102-1000+1);
});

test('causal tombstone: stale update dropped, add brings back',async()=>{
 const {state,r,join}=room(),a=join(FIO,'Fiofka');
 direct(r,[cop({op:'sys.add',id:J(1)},0),cop({op:'sys.del',ids:[J(1)]},1)]);
 assert.deepEqual(state.raw.prepare('SELECT key, seq FROM chain_tomb').all().map(x=>[x.key,x.seq]),[[`s${J(1)}`,2]]);
 // Written against seq 1, before the delete at seq 2: dropped, silently, also after a wake (the tombstone is stored).
 for(const rm of [r,new WingRoom(state,{})]){await chainOp(rm,a,[cop({op:'sys.set',id:J(1),fields:{name:'Old'}},1)]);assert.deepEqual(a.last('chain.ops').dropped.map(x=>x.reason),['deleted']);assert.deepEqual(a.last('chain.ops').rejected,[]);}
 const r2=new WingRoom(state,{});
 await chainOp(r2,a,[cop({op:'sys.set',id:J(1),fields:{name:'New'}},2)]);assert.equal(a.last('chain.ops').rejected[0].error,'unknown system','a client that saw the delete is told the system is gone');
 await chainOp(r2,a,[cop({op:'sys.add',id:J(1)},0)]);assert.equal(a.last('chain.ops').ops[0].op,'sys.add','an add brings it back, whatever the tombstone says');
 assert.equal(rows(state,'chain_tomb'),0);
 await chainOp(new WingRoom(state,{}),a,[cop({op:'sys.set',id:J(1),fields:{name:'Back'}},1)]);assert.equal(a.last('chain.ops').ops[0].fields.name,'Back');
});

test('chain.clear bumps epoch; old-epoch op dropped',async()=>{
 const {state,r,join}=room(),a=join(FIO,'Fiofka');
 await chainOp(r,a,[cop({op:'sys.add',id:J(1)}),cop({op:'link.add',a:J(1),b:J(2),type:'wormhole'}),cop({op:'chain.clear'})]);
 assert.equal(r.loadChain().epoch,1);assert.deepEqual(['chain_systems','chain_links','chain_tomb'].map(t=>rows(state,t)),[0,0,0]);
 await chainOp(r,a,[cop({op:'sys.add',id:J(3)},1e9,0),cop({op:'sys.add',id:J(4)},1e9,1),cop({op:'sys.add',id:J(5)},1e9,2)]);
 const ack=a.last('chain.ops');assert.deepEqual(ack.dropped.map(x=>x.reason),['old epoch']);assert.deepEqual(ack.rejected.map(x=>x.error),['unknown chain epoch']);assert.deepEqual(ack.ops.map(x=>x.id),[J(4)]);
 const back=new WingRoom(state,{}).loadChain();assert.deepEqual([back.epoch,back.seq,Object.keys(back.systems)],[1,4,[String(J(4))]]);
});

test('caps: 301st system, 601st link, 201st sig in a system, 3,001st sig in the chain, 21st passage on a link, 2,001st passage in the chain, notes over 20 KB, 21st structure',()=>{
 const {state,r}=room();atCaps(r);
 const err=op=>direct(r,[cop(op)]).rejected[0]?.error;
 assert.equal(err({op:'sys.add',id:J(301)}),'the chain is full (300 systems)');
 assert.equal(err({op:'link.add',a:J(1),b:J(4),type:'wormhole'}),'the chain is full (600 links)');
 assert.equal(direct(r,[paste(J(1),['ZZZ-999'])]).rejected[0].error,'too many signatures in this system (200)');
 assert.equal(direct(r,[paste(J(20),['ZZZ-999'])]).rejected[0].error,'too many signatures on the chain (3,000)');
 const first=`${J(1)}-${J(2)}-0`,oldest=r.loadChain().passages[first][0].id;
 assert.equal(direct(r,[cop({op:'pass.add',link:first,pilot:'Fiofka',shipType:587,mass:1e6})]).applied.length,1);
 let c=r.loadChain();assert.equal(c.passages[first].length,20);assert.ok(!c.passages[first].some(p=>p.id===oldest),'the 21st on a link drops its oldest');
 const all=()=>Object.values(r.loadChain().passages).flat(),minAt=Math.min(...all().map(p=>p.at)),oldestN=()=>all().filter(p=>p.at===minAt).length,n0=oldestN();
 direct(r,[cop({op:'pass.add',link:`${J(200)}-${J(201)}-0`,pilot:'Fiofka',shipType:587,mass:1e6})]);
 assert.equal(all().length,2000);assert.equal(oldestN(),n0-1,'the 2,001st drops one of the oldest in the chain');assert.equal(r.loadChain().passages[`${J(200)}-${J(201)}-0`].length,1);
 assert.equal(err({op:'sys.set',id:J(11),fields:{notes:'n'.repeat(2000)}}),'notes are full (20 KB per chain)');
 assert.equal(err({op:'struct.set',sys:J(1),id:'s20',fields:{typeId:81826,name:'Astrahus'}}),'too many structures in this system (20)');
 assert.equal(err({op:'struct.set',sys:J(11),id:'s0',fields:{typeId:81826,name:'Astrahus'}}),'too many structures on the chain (200)');
 // SQLite holds exactly what memory holds, and a wake rebuilds the same chain.
 assert.deepEqual(['chain_systems','chain_links','chain_sigs','chain_passages','chain_structs'].map(t=>rows(state,t)),[300,600,3000,2000,200]);
 assert.deepEqual(canon(new WingRoom(state,{}).loadChain()),canon(r.loadChain()));
});

test('snapshot at the caps is under 1 MB and arrives in ≤ 256 KB parts',async()=>{
 const {r,join}=room();atCaps(r);
 const frames=r.chainSync(undefined,Date.now()),bytes=frames.map(f=>Buffer.byteLength(f));
 assert.ok(frames.length>1,'it takes several parts');assert.ok(bytes.every(n=>n<=MAX_PART),bytes.join());
 const text=frames.map(f=>JSON.parse(f).chunk).join('');assert.ok(Buffer.byteLength(text)<1e6,`${Buffer.byteLength(text)} bytes`);
 // A client applies it only once every part is in; reassembled, it is the room's chain.
 const a=join(FIO,'Fiofka');await send(r,a,{type:'chain.sync'});
 const got=a.sent.filter(m=>m.type==='chain.state');assert.deepEqual(got.map(p=>[p.part,p.parts]),got.map((_,i)=>[i,got.length]));
 const c=fromSnapshot(got.map(p=>p.chunk).join(''));assert.deepEqual([Object.keys(c.systems).length,Object.keys(c.links).length,got[0].seq,got[0].epoch],[300,600,r.loadChain().seq,0]);
 // A name with characters outside ASCII still splits under the byte budget.
 const wide=parts('"é€😀'.repeat(50000),MAX_PART-256);assert.ok(wide.every(p=>Buffer.byteLength(JSON.stringify(p))<=MAX_PART-256));assert.equal(wide.join(''),'"é€😀'.repeat(50000));
});

test('32 KB chain.op accepted; 33 KB rejected; other types still 8 KB',async()=>{
 const {r,join}=room(),a=join(FIO,'Fiofka');
 const sized=(msg,n)=>{const s=JSON.stringify({...msg,pad:''});return JSON.stringify({...msg,pad:'x'.repeat(n-s.length)});};
 const big=n=>sized({type:'chain.op',ops:[cop({op:'sys.add',id:J(1)})]},n);
 assert.equal(big(MAX_CHAIN_MESSAGE).length,32768);
 await send(r,a,big(32768));assert.ok(!a.last('error'));assert.ok(a.last('chain.ops'));
 await send(r,a,big(33*1024));assert.equal(a.last('error').code,'too_large');
 a.sent.length=0;await send(r,a,sized({type:'ping',kind:'help'},8193));assert.equal(a.last('error').code,'too_large','a ping over 8 KB is still too large');
 await send(r,a,sized({type:'chain.sync'},8193));assert.equal(a.last('error').code,'too_large','so is every chain type but chain.op');
 a.sent.length=0;await send(r,a,sized({type:'ping',kind:'help'},8192));assert.ok(!a.last('error'));
});

test('rate cost is ceil(bytes/8 KB)',async()=>{
 const {r,join}=room(),a=join(FIO,'Fiofka'),b=join(DEC,'Decxus');
 const sized=(msg,n)=>{const s=JSON.stringify({...msg,pad:''});return JSON.stringify({...msg,pad:'x'.repeat(n-s.length)});};
 // 32 KB costs 4: ten of them spend the 40 per 10 s, and the next message, however small, waits.
 for(let i=0;i<10;i++){await send(r,a,sized({type:'chain.op',ops:[cop({op:'sys.add',id:J(i+1)})]},32768));assert.ok(!a.last('error'),String(i));}
 await send(r,a,{type:'ping',kind:'help'});assert.equal(a.last('error').code,'rate_limited');
 // 8,193 characters cost 2 (refused as too large, but counted); 8,192 cost 1.
 for(let i=0;i<20;i++)await send(r,b,sized({type:'ping',kind:'help'},8193));
 assert.equal(b.last('error').code,'too_large');await send(r,b,{type:'ping',kind:'help'});assert.equal(b.last('error').code,'rate_limited');
 const c=join(DEC,'Decxus');for(let i=0;i<40;i++)await send(r,c,sized({type:'ping',kind:'omw'},8192));assert.ok(!c.sent.some(m=>m.type==='error'));
 await send(r,c,{type:'ping',kind:'help'});assert.equal(c.last('error').code,'rate_limited');
});

test('chain.sync since recent seq returns ops; since old seq returns parted state',async()=>{
 const {r,join}=room(),a=join(FIO,'Fiofka');
 direct(r,[cop({op:'sys.add',id:J(1)}),...Array.from({length:1004},(_,i)=>cop({op:'sys.move',moves:[{id:J(1),x:i+1,y:0}]}))]);
 const sync=async since=>{a.sent.length=0;await send(r,a,{type:'chain.sync',...(since===undefined?{}:{since})});return a.sent;};
 let got=await sync(1000);assert.deepEqual(got.map(m=>m.type),['chain.ops']);assert.deepEqual(got[0].ops.map(o=>o.seq),[1001,1002,1003,1004,1005]);assert.equal(got[0].from,0);
 got=await sync(1005);assert.deepEqual(got.map(m=>[m.type,m.ops.length]),[['chain.ops',0]],'up to date: an empty catch-up');
 got=await sync(5);assert.ok(got.every(m=>m.type==='chain.ops'));assert.deepEqual(got.flatMap(m=>m.ops.map(o=>o.seq)),Array.from({length:1000},(_,i)=>i+6),'the whole kept log, in order');
 for(const since of [3,0,undefined,2000]){got=await sync(since);assert.deepEqual([...new Set(got.map(m=>m.type))],['chain.state'],String(since));assert.equal(got[0].seq,1005);assert.equal(fromSnapshot(got.map(m=>m.chunk).join('')).systems[J(1)].x,1004);}
 await send(r,a,{type:'chain.sync',since:'x'});assert.equal(a.last('error').code,'invalid_sync');
 assert.ok(r.chainSync(5,0).every(f=>Buffer.byteLength(f)<=MAX_PART),'catch-up frames are parted too');
});

test('rally ping uses system; ping.cancel only from sender',async()=>{
 const {r,join}=room(),a=join(FIO,'Fiofka'),b=join(DEC,'Decxus');
 await send(r,a,{type:'ping',id:'r0',kind:'rally'});assert.equal(a.last('error').code,'invalid_ping','a rally needs a place');
 await send(r,a,{type:'ping',id:'r1',kind:'rally',system:J(1),text:'Form up'});assert.deepEqual([b.last('ping').kind,b.last('ping').system,b.last('ping').text],['rally',J(1),'Form up']);
 await send(r,a,{type:'ping',id:'al',kind:'alert'});assert.equal(b.last('ping').kind,'alert');assert.equal(b.last('ping').system,undefined);
 await send(r,b,{type:'ping.cancel',ref:'r1'});assert.equal(b.last('error').code,'not_your_ping');
 await send(r,a,{type:'ping.cancel',ref:'nope'});assert.equal(a.last('error').code,'unknown_ref');
 await send(r,a,{type:'ping.cancel'});assert.equal(a.last('error').code,'invalid_cancel');
 await send(r,a,{type:'plan.share',id:'pl',plan:{kind:'haul',title:'Run'}});await send(r,a,{type:'ping.cancel',ref:'pl'});assert.equal(a.last('error').code,'unknown_ref','only a ping can be cancelled');
 a.sent.length=0;await send(r,a,{type:'ping.cancel',ref:'r1'});
 assert.deepEqual([b.last('ping.cancel').ref,b.last('ping.cancel').from],['r1',FIO]);assert.ok(!a.sent.length,'not echoed');
 assert.ok(r.snapshot().items.find(i=>i.id==='r1').cancelled>0,'a rejoining phone sees it cancelled');
 const n=b.sent.length;await send(r,a,{type:'ping.cancel',ref:'r1'});assert.equal(b.sent.length,n,'a repeat is silent');
});

test('push: data-only payload; only to an offline wingmate; chain.link coalesced to one per 5 min; per-kind setting',async()=>{
 mock.timers.enable({apis:['Date'],now:T});
 try{
  const {r,join,pushes,calls}=await pushRoom(),a=join(FIO,'Fiofka'),b=join(DEC,'Decxus'),at=ms=>mock.timers.setTime(T+ms);
  const messages=()=>calls.filter(c=>c.url.includes('messages:send')).map(c=>JSON.parse(c.init.body).message);
  await chainOp(r,a,[cop({op:'sys.add',id:J(1)}),cop({op:'home.set',id:J(1)}),cop({op:'link.add',a:J(5),b:J(6),type:'wormhole'})]);
  assert.equal(pushes().length,0,'a link away from home is not news, and the wingmate is online anyway');
  b.closed=true;
  await chainOp(r,a,[cop({op:'link.add',a:J(1),b:J(2),type:'wormhole'})]);
  const m=messages().at(-1);assert.deepEqual(Object.keys(m),['token','data','android'],'data only: no notification text through FCM');assert.equal(m.token,'t-dec','to the wingmate, never the sender');
  assert.deepEqual(m.data,{type:'chain.link',pilot:String(FIO),kind:'chain.link',ids:`${J(1)}-${J(2)}-0`});
  at(60000);await chainOp(r,a,[cop({op:'link.add',a:J(1),b:J(3),type:'wormhole'}),cop({op:'link.add',a:J(4),b:J(1),type:'wormhole'})]);
  assert.equal(pushes().length,1,'within 5 minutes: held');
  at(LINK_PUSH_GAP+1000);await r.alarm();
  assert.deepEqual(pushes().map(p=>p.ids),[`${J(1)}-${J(2)}-0`,`${J(1)}-${J(3)}-0,${J(1)}-${J(4)}-0`],'the held ones go out together when the 5 minutes are up');
  at(2*LINK_PUSH_GAP+2000);b.closed=false;await chainOp(r,a,[cop({op:'link.add',a:J(1),b:J(7),type:'wormhole'})]);assert.equal(pushes().length,2,'an online wingmate sees it live');
  // The wingmate turns chain.link off: only chain.critical is left.
  await send(r,b,{type:'chain.push',kinds:['chain.critical']});assert.deepEqual(b.last('chain.push').kinds,['chain.critical']);
  await send(r,b,{type:'chain.push',kinds:['chain.everything']});assert.equal(b.last('error').code,'invalid_push');
  b.closed=true;at(4*LINK_PUSH_GAP);await chainOp(r,a,[cop({op:'link.add',a:J(1),b:J(8),type:'wormhole'})]);assert.equal(pushes().length,2,'chain.link is off for them');
  // Housekeeping moves the home links to critical (48 h default lifetime, the last hour): one push, from the room, ids only.
  at(47.5*H);await r.alarm();
  const crit=pushes().at(-1);assert.deepEqual([crit.type,crit.pilot],['chain.critical','0']);
  assert.deepEqual(crit.ids.split(',').sort(),[2,3,4,7,8].map(n=>`${J(1)}-${J(n)}-0`).sort(),'home links only; J5-J6 is not joined to home');
  assert.equal(messages().at(-1).token,'t-dec','the room pushes only the pilot who is away');
  for(const p of pushes())assert.ok(!/name|text|label|from/.test(Object.keys(p).join()),'ids, never names or texts');
 }finally{mock.timers.reset();}
});

test('alarm runs timers and due housekeeping, re-arms to the earliest due',async()=>{
 mock.timers.enable({apis:['Date'],now:T});
 try{
  const {state,r,join}=room(),a=join(FIO,'Fiofka'),at=ms=>mock.timers.setTime(T+ms);
  await send(r,a,{type:'chain.sync'});
  await send(r,a,{type:'timer.upsert',timer:{id:'t30',kind:'gas',startedAt:T,durationMs:30*H}});
  await chainOp(r,a,[cop({op:'sys.add',id:J(1)}),cop({op:'home.set',id:J(1)}),cop({op:'link.add',a:J(1),b:J(2),type:'wormhole'}),cop({op:'sys.add',id:J(3)})]);
  // Due: the lone J3 goes 24 h after it was left, and the link turns "decaying" at 24 h of its 48: both before the timer at 30 h.
  assert.equal(state.alarms.at(-1),T+24*H);
  at(25*H);a.sent.length=0;await r.alarm();
  const hk=a.last('chain.ops');assert.equal(hk.from,0);assert.deepEqual(hk.ops.map(o=>[o.op,o.by,o.fields?.time??o.ids]),[['link.set','room','decaying'],['sys.del','room',[J(3)]]]);
  assert.ok(hk.ops.every(o=>o.seq>4&&o.estimated!==false));
  assert.equal(state.alarms.at(-1),T+30*H,'next: the timer');
  // An evicted room wakes for the timer; nothing on the chain is due, so the chain is not even loaded.
  const woke=new WingRoom(state,{});at(30*H+1);await woke.alarm();
  assert.equal(state.raw.prepare("SELECT notified FROM timers WHERE id = 't30'").get().notified,1);assert.equal(woke.chain,null);
  assert.equal(state.alarms.at(-1),T+44*H,'then the link turning EOL, 4 h before its 48 h end');
  // A pilot sitting in an idle system keeps it; the row is looked at again an hour later, not every second.
  await chainOp(woke,a,[cop({op:'sys.add',id:J(9)})]);
  at(55*H);woke.apply({type:'status',status:{system:J(9)}},FIO,'Fiofka');await woke.alarm();
  assert.ok(woke.loadChain().systems[J(9)]);assert.equal(state.alarms.at(-1),T+56*H);
 }finally{mock.timers.reset();}
});

test('logs contain no system ids or names',async()=>{
 const logged=mock.method(console,'log',()=>{}),warned=mock.method(console,'warn',()=>{}),failed=mock.method(console,'error',()=>{});
 try{
  const {r,join}=room(),a=join(FIO,'Fiofka');await send(r,a,{type:'chain.sync'});
  await chainOp(r,a,[cop({op:'sys.add',id:J(777)}),cop({op:'sys.set',id:J(777),fields:{name:'Home sweet',notes:'Hideout at J777777'}}),cop({op:'sys.set',id:J(777),fields:{[String(J(778))]:1}}),
   cop({op:'sys.set',id:J(777),fields:{name:'Secret Base Name That Is Too Long'}}),cop({op:'sys.set',id:J(779),fields:{name:'Nowhere'}}),cop({op:'link.add',a:J(777),b:J(777),type:'wormhole'}),{op:'sys.add',id:J(780)},cop({op:'warp',to:J(781)})]);
  await r.housekeepChain(Date.now()+30*DAY);
  const text=[...logged.mock.calls,...warned.mock.calls,...failed.mock.calls].map(c=>c.arguments.join(' ')).join('\n');
  assert.match(text,/wing\.chain\.rejects/,'refusals are counted');
  assert.ok(text.includes('sys.set:unknown field')&&text.includes('sys.set:invalid'),text);
  assert.doesNotMatch(text,/3\d{7}/,'no system id');assert.doesNotMatch(text,/Home sweet|Hideout|Secret|Nowhere|J777/,'no name or note');
 }finally{logged.mock.restore();warned.mock.restore();failed.mock.restore();}
});

test('CHAIN_DISABLED rejects chain ops',async()=>{
 const {state,r,join}=room({CHAIN_DISABLED:'1'}),a=join(FIO,'Fiofka');
 assert.ok(!('chain' in a.sent[0]),'the hello says nothing about a chain');assert.equal(a.sent[0].proto,PROTOCOL);
 for(const msg of [{type:'chain.sync'},{type:'chain.op',ops:[cop({op:'sys.add',id:J(1)})]},{type:'chain.push',kinds:[]}]){await send(r,a,msg);assert.equal(a.last('error').code,'chain_disabled',msg.type);}
 assert.equal(rows(state,'chain_ops'),0);
 const res=await r.fetch(new Request('https://wing-room/chain',{headers:{'X-Wing-Pilot':String(FIO)}}));assert.equal(res.status,503);assert.deepEqual(await res.json(),{error:'chain disabled'});
 a.sent.length=0;await send(r,a,{type:'ping',kind:'help'});assert.ok(!a.last('error'),'everything else works');assert.equal(r.snapshot().items.length,1);
});

test('soak: 2 sockets × 5,000 ops stay under 2 MB, under 5 ms per op, and a replica built from the frames matches the room',async t=>{
 // mulberry32: a plain LCG's low bits repeat too soon for picking an op and then a system with the next draw.
 let seed=7;const rnd=k=>{seed=(seed+0x6D2B79F5)|0;let x=Math.imul(seed^seed>>>15,1|seed);x=x+Math.imul(x^x>>>7,61|x)^x;return ((x^x>>>14)>>>0)%k;},pick=list=>list[rnd(list.length)];
 const {state,r,join}=room(),a=join(FIO,'Fiofka'),b=join(DEC,'Decxus'),watcher=join(DEC,'Decxus');
 for(const ws of [a,b,watcher])await send(r,ws,{type:'chain.sync'});
 const replica=fromSnapshot(watcher.last('chain.state').chunk);
 const c=()=>r.loadChain(),sys=()=>J(1+rnd(300)),link=()=>pick(Object.keys(c().links))||`${J(1)}-${J(2)}-0`,sig=()=>`S${'ABCDEFGHIJ'[rnd(10)]}Z-${String(rnd(40)).padStart(3,'0')}`;
 const make=[
  ()=>({op:'sys.add',id:sys()}),()=>({op:'sys.set',id:sys(),fields:{name:'N'+rnd(99),status:pick(['none','friendly','warning']),labels:[pick(['A','B'])]}}),
  ()=>({op:'sys.move',moves:[{id:sys(),x:rnd(9000)-4500,y:rnd(9000)-4500}]}),()=>({op:'sys.move',moves:[{id:sys(),x:rnd(9000)-4500,y:rnd(9000)-4500}]}),
  ()=>rnd(4)?{op:'sys.set',id:sys(),fields:{notes:'n'.repeat(rnd(60))}}:{op:'sys.del',ids:[sys()]},...Array(4).fill(()=>{const x=sys();return {op:'link.add',a:x,b:x===J(300)?J(1):x+1+rnd(J(300)-x),type:'wormhole'};}),
  ()=>({op:'link.set',id:link(),fields:{mass:pick(['normal','half','verge']),time:pick(['fresh','decaying','eol'])}}),()=>rnd(3)?{op:'link.set',id:link(),fields:{size:pick(['S','M','L'])}}:{op:'link.del',id:link()},
  ()=>({op:'pass.add',link:link(),pilot:pick(['Fiofka','Decxus']),shipType:587,mass:1e6}),
  ()=>({op:'sig.paste',sys:sys(),pasteId:'p'+rnd(1e6),chunk:{i:0,n:1},added:Array.from({length:1+rnd(8)},()=>({id:sig(),kind:'sig',group:pick(['wormhole','gas','data'])})),removed:[sig()]}),
  ()=>({op:'sig.del',sys:sys(),ids:[sig()],after:1000}),()=>({op:'struct.set',sys:sys(),id:'s'+rnd(30),fields:{typeId:35832,name:'Astra'}}),()=>({op:'home.set',id:sys()}),
 ];
 for(let i=0;i<3;i++){r.rates=new WeakMap();await chainOp(r,a,Array.from({length:50},(_,k)=>cop({op:'link.add',a:J(i*50+k+1),b:J(i*50+k+151),type:'wormhole'})));}
 const started=performance.now();let ops=0,messages=0,frames=0;
 for(let k=0;k<1000;k++)for(const ws of [a,b]){
  r.rates=new WeakMap();
  await chainOp(r,ws,Array.from({length:5},()=>cop(make[rnd(make.length)](),c().seq)));ops+=5;messages++;
 }
 const ms=performance.now()-started,perOp=ms/ops;
 for(const m of watcher.sent.filter(m=>m.type==='chain.ops')){frames++;for(const o of m.ops)applyOp(replica,o,{seq:o.seq,by:o.by,now:o.at});}
 const bytes=state.raw.prepare('PRAGMA page_count').get().page_count*state.raw.prepare('PRAGMA page_size').get().page_size;
 // Catch-up: a socket back after a gap gets the kept ops, and one back after a long gap gets the snapshot; both match the room.
 const late=join(FIO,'Fiofka');await send(r,late,{type:'chain.sync',since:c().seq-500});
 assert.equal(late.sent.filter(m=>m.type==='chain.ops').flatMap(m=>m.ops).length,500,JSON.stringify(late.sent.map(m=>m.type+(m.code||''))));
 const fresh=join(FIO,'Fiofka');await send(r,fresh,{type:'chain.sync',since:0});const parts=fresh.sent.filter(m=>m.type==='chain.state');
 const want=canon(c());
 assert.deepEqual(canon(replica),want,'the replica fed by the frames is the room\'s chain');
 assert.deepEqual(canon(fromSnapshot(parts.map(p=>p.chunk).join(''))),want);
 assert.deepEqual(canon(new WingRoom(state,{}).loadChain()),want,'SQLite holds the same chain');
 t.diagnostic(`soak: ${ops} ops in ${messages} messages, ${frames} fan-out frames, ${perOp.toFixed(3)} ms per op, storage ${(bytes/1024).toFixed(0)} KiB, ${Object.keys(c().systems).length} systems, ${Object.keys(c().links).length} links, log ${rows(state,'chain_ops')} ops, snapshot ${(Buffer.byteLength(JSON.stringify(want))/1024).toFixed(0)} KiB`);
 assert.ok(bytes<2*1024*1024,`${bytes} bytes`);assert.ok(perOp<5,`${perOp} ms per op`);
});
