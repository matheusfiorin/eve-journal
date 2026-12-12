// Next up: the Bridge's short list of what to do now, as data. The website draws it (ui/screens/bridge.js); the
// Android app is to read the same rows through the planner bridge, so both show the same steps, in the same order, in
// the same words. Pure: every input comes in as an argument, and `now` is the clock. Missing inputs (no picks yet, a
// wing row without a next step) drop their rows instead of throwing.
//
// Order: training alerts, jobs to deliver, one passive pick (industry), the active picks (mining, exploration),
// a skill the wing's readiness asks for, the saved haul, then the next goal step. At most five rows.
import {queueState, format, left, plural} from './model.js';

export const MAX_STEPS = 5;
const DAY = 86400000;

/**
 * @param {object} input
 * @param {string} input.me          the flying pilot's key (lower-case name), as capabilities() names pilots
 * @param {string} input.name        the flying pilot's name
 * @param {Array}  [input.queue]     the flying pilot's ESI skill queue (absent: no training rows)
 * @param {Array}  [input.jobs]      industry jobs of every connected pilot, each with `who` (the pilot's name)
 * @param {object} [input.opportunities] {start, industry, mining, exploration}: picks from the market (bridge.js opportunities)
 * @param {Array}  [input.caps]      capabilities() rows; the training row needs them
 * @param {Array}  [input.haulStops] the saved Haul plan's stops
 * @param {Array}  [input.goals]     the journal's goal records
 * @param {(id:number)=>string} [input.nameOf] type id → name
 * @param {number} [input.now]       epoch ms
 * @returns {Array<{kind, act?, label, title, why, figure?, note?, go, button}>}
 */
export function nextUp({me, name, queue, jobs = [], opportunities = {}, caps = [], haulStops = [], goals = [], nameOf = id => `#${id}`, now = Date.now()}) {
  const o = opportunities || {}, steps = [];
  const q = queueState(queue, now);
  if (q?.kind === 'empty') steps.push({kind:'alert', label:'Training', title:'Add a skill to your queue', why:'Nothing is training. Every idle hour is skill points lost.', go:'training', button:'Open training'});
  if (q?.kind === 'paused') steps.push({kind:'alert', label:'Training', title:'Start your skill queue', why:'Skills are queued but paused. Start the queue in game.', go:'training', button:'Open training'});
  if (q?.kind === 'ending') steps.push({kind:'alert', label:'Training', title:'Queue more skills', why:`Your queue runs out in ${left(q.end, now)}.`, go:'training', button:'Open training'});
  // Industry jobs from either connected pilot that are done or finish within a day.
  const due = (jobs || []).filter(j => j.status === 'ready' || (j.status === 'active' && Date.parse(j.end_date) - now < DAY));
  if (due.length) {
    const ready = due.filter(j => j.status === 'ready' || Date.parse(j.end_date) <= now), soon = due.find(j => !ready.includes(j));
    steps.push({kind:'alert', label:'Jobs', title:ready.length ? `Deliver ${plural(ready.length, 'finished job')}` : `${nameOf(soon.product_type_id)} job finishes soon`,
      why:ready.length ? `${[...new Set(ready.map(j => j.who))].join(' and ')} can collect the output and start the next run.` : `${soon.who}’s ${plural(soon.runs, 'run')} ${soon.runs === 1 ? 'is' : 'are'} done in ${left(soon.end_date, now)}. Have the next job ready.`,
      figure:ready.length ? `${ready.length}` : left(soon.end_date, now), note:ready.length ? 'ready' : 'left', go:'earn/jobs', button:'Open jobs'});
  }
  if (o.industry) steps.push({kind:'passive', act:'industry', label:'Industry', title:`Start ${o.industry.plan}`, why:`${format(o.industry.invest, 'isk')} to start, pays back in ${o.industry.payback < 1 ? 'under a day' : `${o.industry.payback.toFixed(1)} days`}, and it builds while you fly.`, figure:`+${format(o.industry.profitDay, 'isk').replace(' ISK', '')}`, note:'ISK/day', go:'industry', button:'Plan the build'});
  if (o.mining) steps.push({kind:'active', act:'mining', label:'Mining', title:`Mine ${o.mining.plan}`, why:`${o.mining.jumps ? plural(o.mining.jumps, 'jump') : 'Right here'} in ${o.mining.flyable ? `your ${o.mining.ship}` : `a ${o.mining.ship} (train its hull skill first)`}${o.mining.kills ? ` · ${plural(o.mining.kills, 'ship')} killed there last hour` : ' · quiet last hour'}.`, figure:format(o.mining.iskHour, 'isk').replace(' ISK', ''), note:'ISK/hour', go:'mining', button:'Show the belts'});
  if (o.exploration) steps.push({kind:'active', act:'exploration', label:'Exploration', title:`Scan from ${o.exploration.best}`, why:`${o.exploration.best} is ${plural(o.exploration.jumps, 'jump')} out, the start of a quiet loop from ${o.start}.`, figure:String(o.exploration.quiet), note:'quiet systems', go:'exploration', button:'Plan the loop'});
  // The wing's best activity tells you which skill to queue next.
  const train = (caps || []).find(c => c.next?.kind === 'skill' && c.next.pilot === me && c.score >= 25);
  if (train) steps.push({kind:'training', act:train.activity, label:'Training', title:train.next.label.replace(`${name}: train`, 'Queue'), why:`${train.next.why} ${train.label} is one of the wing’s strengths tonight.`, figure:String(train.score), note:`${train.label} readiness`, go:'training', button:'Open training'});
  const haul = (haulStops || []).filter(Boolean);
  if (haul.length > 1) steps.push({kind:'together', act:'hauling', label:'Hauling', title:`Finish your haul to ${haul.at(-1)}`, why:`${plural(haul.length, 'stop')} saved in your haul plan.`, go:'hauling', button:'Resume'});
  const goal = (goals || []).filter(g => !g.done && g.steps?.some(st => !st.done)).sort((a, b) => (a.due || '9').localeCompare(b.due || '9'))[0];
  if (goal) steps.push({kind:'together', label:'Goal', title:goal.steps.find(st => !st.done).text, why:`Next step toward “${goal.title}”${goal.due ? `, due ${goal.due}` : ''}.`, figure:`${goal.steps.filter(st => st.done).length}/${goal.steps.length}`, note:'steps done', go:'goals', button:'Open goals'});
  return steps.slice(0, MAX_STEPS);
}
