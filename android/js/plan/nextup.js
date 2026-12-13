// Next up for the Android app: the website's Bridge list (nextup.js) with each row's link turned into an app screen
// (routes.js). The rows, their order and their words come from nextup.js unchanged; the app only draws them.
// Market picks and the wing's readiness come in when the app has them (opportunities, caps); without them those rows
// are simply absent and `pricing` is false, so the app can say the picks are still loading.
import {nextUp} from '../../../nextup.js';
import {open} from './routes.js';

export const api = () => ({
  /**
   * {me, pilots:[{key, name, queue?, jobs?}], haulStops?:[names], goals?:[goal records], names?:{typeId:name},
   *  opportunities?, caps?, now} → {steps:[{kind, act, label, title, why, figure, note, button, open}], pricing}
   * `me` is the flying pilot's key; every pilot's jobs count (each tagged with its pilot's name), as on the Bridge.
   */
  'nextup.steps': ({me, pilots = [], haulStops = [], goals = [], names = {}, opportunities = null, caps = [], now = Date.now()}) => {
    const list = (pilots || []).filter(Boolean), pilot = list.find(p => p.key === me) || {};
    const jobs = list.flatMap(p => (p.jobs || []).map(j => ({...j, who:p.name})));
    const steps = nextUp({me, name:pilot.name, queue:pilot.queue, jobs, opportunities, caps, haulStops, goals, nameOf:id => names?.[id] ?? `#${id}`, now});
    return {
      steps:steps.map(({go, ...row}) => ({kind:row.kind, act:row.act ?? null, label:row.label, title:row.title, why:row.why,
        figure:row.figure ?? null, note:row.note ?? null, button:row.button, open:open(go)})),
      pricing:Boolean(opportunities && Object.keys(opportunities).length),
    };
  },
});
