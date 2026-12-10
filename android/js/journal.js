// The Logbook for the Android app: the web's journal rules (model.js) and sync protocol (ui/syncplan.js) as JSON calls,
// so an entry the phone saves is the exact record the website and the Worker accept, and the phone syncs it the same
// way (conflict copies, deletes, entries that belong to the other pilot). The app keeps only entries here: wing goals
// stay with plan/goals (GoalStore), so `data.goals` is always empty and goal and pref records are dropped on the way in.
//
// Everything that is random or time-based comes from Kotlin (`now`, `ids`), so the same call always gives the same answer
// and the tests can pin it to what Node prints (scripts/android-journal-fixture.mjs).
import {validateBackup, mergeBackups, mergeSummary, filterEntries, editedAt} from '../../model.js';
import {changesFor, markApplied, applyRemote, handOver, pendingCount, emptyMeta, keyOf} from '../../ui/syncplan.js';

// A journal with entries only, checked like a backup file; anything invalid throws with the web's message.
const journal = (entries = []) => validateBackup({version:1, goals:[], entries});
// A backup file checked whole, as the website checks it (goals included), with only its entries kept: goals are restored
// on the website.
const entriesOf = incoming => ({...validateBackup(incoming), goals:[]});
// The sync bookkeeping minus anything that isn't an entry (a meta written by an older build, or a hand-edited file).
function entryMeta(meta) {
  const base = {...emptyMeta(), ...(meta || {})};
  return {cursor:{...base.cursor}, known:Object.fromEntries(Object.entries(base.known || {}).filter(([k]) => k.startsWith('entry:')))};
}
// The pilot an entry is synced for when the server hasn't seen it yet: the one named on it if their session is on this
// phone, else the pilot flying here (journalsync.js ownerOf). `owners` maps pilot name to character id.
const ownerOf = (owners = {}, flying = null) => entry => owners[entry?.pilot] ?? flying;
// Kotlin hands over enough fresh ids for every possible conflict copy; running out is a bug on that side.
// What the server sends is folded in only when this phone would accept it from a backup file, as journalsync.js valid()
// does: a delete always, a record only when it is a valid entry whose id is the record's.
const valid = records => records.filter(r => {
  if (r?.kind !== 'entry') return false;
  if (r.record === null) return true;
  try { return journal([r.record]).entries[0].id === r.id; } catch { return false; }
});
const idSource = (ids = []) => { const left = [...ids]; return () => { if (!left.length) throw new Error('journal.remote needs one id per record.'); return left.shift(); }; };

export const api = () => ({
  /** {entry} → {entry}: the record as the website would store it (key order, extra fields kept), or {error}. */
  'journal.validateEntry': ({entry}) => { try { return {entry:journal([entry]).entries[0]}; } catch (error) { return {error:error.message}; } },
  /** {entries} → {entries}, or {error} when the file is not a journal the website would accept. */
  'journal.validate': ({entries = []}) => { try { return {entries:journal(entries).entries}; } catch (error) { return {error:error.message}; } },
  /** model.js editedAt: the stamp for an edit, never before the record's last one. */
  'journal.editedAt': ({prior = null, now}) => editedAt(prior, now),
  /** {entries, query, pilot, category} → the entries that match, newest first (filterEntries). */
  'journal.filter': ({entries = [], query = '', pilot = '', category = ''}) => filterEntries(entries, {query, pilot, category}),
  /** {entries, meta, pilotId, owners, flying} → the changes this pilot's session should send. */
  'journal.changes': ({entries = [], meta, pilotId, owners = {}, flying = null}) =>
    changesFor(journal(entries), entryMeta(meta), pilotId, {goals:false, ownerOf:ownerOf(owners, flying)}),
  /** {entries, meta, pilotIds, owners, flying} → how many changes wait to go out, over every pilot on this phone. */
  'journal.pending': ({entries = [], meta, pilotIds = [], owners = {}, flying = null}) =>
    pendingCount(journal(entries), entryMeta(meta), pilotIds, ownerOf(owners, flying)),
  /** {meta, applied, sent, pilotId} → meta: the server took these changes (`sent` is the list that was posted). */
  'journal.applied': ({meta, applied = [], sent = [], pilotId}) =>
    markApplied(entryMeta(meta), applied.filter(a => a.kind === 'entry'), new Map(sent.map(c => [keyOf(c.kind, c.id), c])), pilotId),
  /**
   * {entries, meta, records, pilotId, ids, now} → {entries, meta, copies}: the server's records folded in. A record
   * edited on both sides keeps the server's copy under its id and this phone's as a "(conflict copy)" with one of `ids`.
   */
  'journal.remote': ({entries = [], meta, records = [], pilotId, ids = [], now}) => {
    const r = applyRemote(journal(entries), entryMeta(meta), valid(records), pilotId, idSource(ids), now);
    return {entries:r.data.entries, meta:r.meta, copies:r.copies};
  },
  /** {meta, denied, owner} → meta: entries the server says belong to the other pilot are left for their session. */
  'journal.handOver': ({meta, denied = [], owner}) => handOver(entryMeta(meta), denied.filter(d => d.kind === 'entry'), owner),
  /** {entries, incoming} → {entries}: a backup merged in (newer copy wins, nothing deleted), or {error}. */
  'journal.merge': ({entries = [], incoming}) => { try { return {entries:mergeBackups(journal(entries), entriesOf(incoming)).entries}; } catch (error) { return {error:error.message}; } },
  /** {entries, incoming} → {added, newer, kept} for the entries of a backup, or {error}. */
  'journal.mergeSummary': ({entries = [], incoming}) => { try { return mergeSummary(journal(entries), entriesOf(incoming)); } catch (error) { return {error:error.message}; } },
});
