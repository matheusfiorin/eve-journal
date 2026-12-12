// Plan → Crew for the Android app: the web's Crew map (ui/screens/wing.js renderCrew, fed by ui/screens/bridge.js
// crewInput) and the Goals summary (renderSummary) without the HTML. Rebuilds crewInput's pilots from JSON, prices the
// flying pilot's live picks (opportunities.js) when the map, meta and order book are loaded, then scores the wing
// (capabilities.js) and plans tonight (groupPlan). The site's tabs come back as the app's destinations.
import {levelOf, compactNumber, pilotTitle, pilotRoles, wingWorth, milestones} from '../../../model.js';
import {capabilities, groupPlan, shown, ACT} from '../../../capabilities.js';
import {opportunities} from '../../../opportunities.js';

// The site's tabs (ACT[act].tab and next.go.tab) as {destination, key, arg} of the app (spec crew-map.md, section B).
const TABS = {mining:['Plan', 'mining'], industry:['Plan', 'industry'], hauling:['Plan', 'haul'], market:['Plan', 'trade'], exploration:['Plan', 'explore'], training:['Fly', 'skills']};
const dest = go => { const t = go && TABS[go.tab], ship = go?.set?.['#mining-ship']; return t ? {destination:t[0], key:t[1], arg:ship ? `ship=${ship}` : null} : null; };
// "Plan this": the activity's own tab, with the next step's filters when that step is on the same tab (wing.js plan()).
const planOf = cap => dest({tab:ACT[cap.activity].tab, ...(cap.next.go.tab === ACT[cap.activity].tab ? {set:cap.next.go.set} : {})});

// The web's words (ui/screens/wing.js): WHY, the parts' notes, the partial note and the tier rule, as the site writes them.
const list = items => items.length < 2 ? items.join('') : `${items.slice(0, -1).join(', ')} and ${items.at(-1)}`;
const why = cap => cap.score < 25
  ? `Nobody’s set up for ${cap.label.toLowerCase()} yet. The quickest start: ${cap.next.label.replace(': train', ' trains')}.`
  : `${cap.score >= 50 ? 'You’re ready here' : 'This is coming together'} because ${list(shown(cap).slice(0, 3).map(c => c.label.replace(/^(\w+): /, '$1 has ')))}.`;
const PARTS = [['skills', 'Skills'], ['ships', 'Ships'], ['materials', 'Materials'], ['wallet', 'Wallet'], ['opportunity', 'Right now']];
const partNote = (cap, k) => {
  const of = kind => cap.contributors.filter(c => c.kind === kind).map(c => c.label);
  if (k === 'skills') return of('skill').slice(0, 2).join(', ') || 'No key skills trained yet';
  if (k === 'ships') return of('ship')[0] || 'No fitting hull on hand';
  if (k === 'materials') return cap.detail.materials ? `${compactNumber(cap.detail.materials)} ISK on hand` : 'Nothing useful on hand';
  if (k === 'wallet') return of('wallet')[0] || '';
  return cap.detail.opportunity?.label || 'Nothing live found nearby';
};
const partialNote = pilots => {
  const hidden = pilots.filter(p => !p.known || !p.holdings).map(p => p.name), rest = pilots.filter(p => !hidden.includes(p.name)).map(p => p.name);
  return hidden.length ? `${rest.length ? `Based on ${list(rest)}’s sheet only. ` : ''}${list(hidden)}’s ${hidden.length > 1 ? 'sheets aren’t' : 'ships and assets aren’t'} shared yet.` : null;
};
const fin = v => Number.isFinite(v) ? v : null;

export const api = ({graph, meta, book}) => ({
  /**
   * In: {me?, pilots:[{name, id?, sharing = true, skills (ESI skills), queue (ESI queue), wallet, location (system id),
   *   ship (type id), shipName?, holdings:[{type, quantity, value}] | null, worth?, sp?, fives?}], names:{typeId: name},
   *   categories:{typeId: category}, groups:[{name, types:[skillId]}] (the skill groups as pilot.title takes them, the
   *   app's SkillGroups.json()), skillNames:{skillId: name}, adjusted:{typeId: price}, costIndices:{systemId: {activity:
   *   index}}, goals:[journal goals]}
   * Any input may be null, which counts as missing. The flying pilot comes first (`me` names them; else the list's order). A wingmate with sharing false counts with
   * skills and queue only, as the site's opsOf leaves out wallet, assets, ship and location. holdings are the asset
   * summary valued at ESI average prices (model.js assetHoldings rows); worth defaults to wallet + their total and sp
   * to skills.total_sp, but the app may send both when holdings are cut short. shipName names the pilot's current hull
   * when `names` lacks it. Live picks are the flying pilot's, as on the site; without the map, meta, book or cost
   * indices, or when `me` names none of the pilots (the site's mine() is null), there are none and the scores rest on
   * skills, ships, materials and wallets.
   *
   * Out: {ready, live, start, partial, activities:[{key, label, score, word, tier, confidence, parts:[{key, label, value,
   *   note}], why, brings:[{pilot, kind, text, typeId, finish}], stronger:{kind, pilot, label, why, typeId, button, plan},
   *   plan}], tonight:[{key, label, score, tier, reason, plan}], plan:{sentence, roles, assign, session}|null,
   *   worth:wingWorth (rows with plan), pilots:[{key, name, id, title, roles}], milestones, nextUp:{opportunities, caps:[{activity,
   *   label, score, next:{kind, pilot, label, why}}]}} (nextUp is what nextup.steps takes as its opportunities and caps)
   * A plan is {destination:'Plan'|'Fly', key, arg} or null. stronger.button is the drawer's second button ("Open
   * training", "Go there") or null when the next step is on the activity's own screen.
   */
  'crew.plan': ({me = null, pilots: raw, names, categories, groups, skillNames, adjusted, costIndices, goals} = {}) => {
    raw ??= []; names ??= {}; categories ??= {}; groups ??= []; skillNames ??= {}; adjusted ??= {}; costIndices ??= {}; goals ??= [];
    // The skill groups as the site keeps them (ui/esi.js setGroups): skill id → group name.
    const byType = new Map(); for (const gr of groups) for (const t of gr?.types || []) byType.set(t, gr.name);
    const groupOf = id => byType.get(id), hasGroups = byType.size > 0;
    const flying = me ? raw.find(p => p.name === me) || null : raw[0] || null;
    const ordered = me ? [...raw].sort((a, b) => (b.name === me) - (a.name === me)) : raw;
    // The site's summary(p) and crewInput: what counts of each pilot.
    const sums = ordered.map(p => {
      const shares = p.sharing !== false, skills = p.skills || null;
      const wallet = shares && Number.isFinite(p.wallet) ? p.wallet : undefined;
      const rows = shares && Array.isArray(p.holdings) ? [...p.holdings].sort((a, b) => b.value - a.value) : null;
      const assets = rows ? rows.reduce((t, r) => t + r.value, 0) : undefined;
      const worth = !(wallet !== undefined || rows) ? undefined : Number.isFinite(p.worth) ? p.worth : (wallet || 0) + (assets || 0);
      return {p, shares, skills, wallet, rows, worth, sp:Number.isFinite(p.sp) ? p.sp : skills?.total_sp,
        title:skills?.skills && hasGroups ? pilotTitle(skills, groupOf) : null, roles:skills?.skills && hasGroups ? pilotRoles(skills, groupOf) : null,
        ship:shares ? p.ship ?? null : null, location:shares ? p.location ?? null : null};
    });
    const shipNames = Object.fromEntries(sums.filter(x => x.ship && x.p.shipName).map(x => [x.ship, x.p.shipName]));
    // The site's one name(): every type the app named, then the hulls the pilots fly.
    const nameOf = id => names[id] || shipNames[id] || `#${id}`;
    const pilots = sums.map(({p, skills, wallet, rows, ship}) => {
      const holdings = rows ? rows.map(r => ({type:r.type, name:nameOf(r.type), qty:r.quantity, value:r.value, cat:categories[r.type] || 'Other'})) : null;
      const ships = [...new Set([...(holdings || []).filter(h => h.cat === 'Ship').map(h => h.type), ...(ship ? [ship] : [])])];
      return {key:p.name.toLowerCase(), name:p.name, id:p.id ?? null, known:Boolean(skills?.skills), level:id => levelOf(skills, id), ships, shipName:nameOf, holdings, wallet:wallet ?? null, queue:p.queue || []};
    });
    // Live picks near the flying pilot, when the engine holds the map, the meta and the order book and the app has the
    // cost indices (the site waits for S.costIndices before it prices anything).
    const held = fn => { try { return fn(); } catch { return null; } };
    const g = held(graph), m = held(meta), b = held(book), first = flying && sums[0], indexed = Object.keys(costIndices).length > 0;
    const o = g && m && b && first && indexed ? opportunities({graph:g, meta:m, book:b, name:nameOf,
      adjusted:new Map(Object.entries(adjusted).map(([k, v]) => [Number(k), v])), costIndices:new Map(Object.entries(costIndices).map(([k, v]) => [Number(k), v])),
      pilot:{skills:first.skills, wallet:first.wallet, location:first.location, ship:first.ship}}) : {};
    const caps = pilots.length ? capabilities({pilots, opportunities:o}) : [], plan = caps.length ? groupPlan(caps, pilots, o) : null;
    const sameTier = new Set(caps.map(c => c.word)).size === 1, tier = cap => sameTier ? '' : cap.word;
    const activities = caps.map(cap => {
      const next = cap.next, own = next.go.tab === ACT[cap.activity].tab;
      return {key:cap.activity, label:cap.label, score:cap.score, word:cap.word, tier:tier(cap), confidence:cap.confidence,
        parts:PARTS.filter(([k]) => cap.parts[k] !== null).map(([k, label]) => ({key:k, label, value:cap.parts[k], note:partNote(cap, k)})),
        why:why(cap),
        brings:cap.contributors.map(c => ({pilot:c.pilot, kind:c.kind, text:c.label, typeId:c.typeId ?? null, finish:c.finish ?? null})),
        stronger:{kind:next.kind, pilot:next.pilot, label:next.label, why:next.why, typeId:next.typeId ?? null, button:own ? null : next.kind === 'skill' ? 'Open training' : 'Go there', plan:dest(next.go)},
        plan:planOf(cap)};
    });
    const session = plan?.assign[pilots[0]?.key] || caps[0]?.activity;
    const worth = wingWorth(sums.map(x => ({name:x.p.name, title:x.title, worth:x.worth, sp:x.sp, holdings:x.rows ?? undefined})), type => categories[type]);
    const fives = x => Array.isArray(x.p.fives) ? x.p.fives : (x.skills?.skills || []).filter(s => s.trained_skill_level === 5).map(s => s.skill_id);
    return {
      ready:pilots.some(p => p.known), live:Object.values(o).some(v => v && typeof v === 'object'), start:o.start ?? null, partial:partialNote(pilots),
      activities,
      tonight:caps.slice(0, 3).map(cap => ({key:cap.activity, label:cap.label, score:cap.score, tier:tier(cap), reason:shown(cap).slice(0, 2).map(c => c.label).join(' · ') || cap.next.label, plan:planOf(cap)})),
      plan:plan && {sentence:plan.sentence, roles:plan.roles, assign:plan.assign, session:session ? planOf(caps.find(c => c.activity === session)) : null},
      worth:{...worth, total:fin(worth.total), sp:fin(worth.sp),
        groups:worth.groups.map(gr => ({cat:gr.cat, rows:gr.rows.map(r => ({...r, plan:{destination:'Fly', key:'items', arg:String(r.type)}}))}))},
      pilots:sums.map((x, i) => ({key:pilots[i].key, name:x.p.name, id:x.p.id ?? null, title:x.title, roles:x.roles})),
      milestones:milestones({pilots:sums.map(x => ({name:x.p.name, sp:x.sp, fives:fives(x)})), skillName:id => skillNames[id] || nameOf(id), worth:worth.total, goals}),
      // What Next up (nextup.steps) reads, as the Bridge hands nextUp its crew: the live picks and each activity's next step.
      nextUp:{opportunities:o, caps:caps.map(c => ({activity:c.activity, label:c.label, score:c.score, next:{kind:c.next.kind, pilot:c.next.pilot, label:c.next.label, why:c.next.why}}))},
    };
  },
});
