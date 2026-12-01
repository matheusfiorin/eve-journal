# S02: chain.js, the chain model and ops (M0)

**Covers:**
- MC-03, MC-07, MC-08, MC-09, MC-12
- FR-03, FR-04 (inference), FR-05, FR-06, FR-09 (model), FR-11, FR-20 (model), FR-21
- NFR-08

**Decisions:** D-02, D-06, D-07, D-08, D-11, D-13, D-15. **Depends on:** S01 (types, classes) for validation of `whType`
and the J-space check.

## Scope
A pure ES module at the repo root, `chain.js`, used by the Worker (validation and apply), the app (through QuickJS) and the
web. It has no I/O.

## Model
```js
Chain = {seq, home|null, systems: {[id]: Sys}, links: {[lid]: Link}, sigs: {[sysId]: {[eveId]: Sig}}, passages: {[lid]: Passage[]}, tomb: {[key]: at}}
Sys = {id, name?, temp?, tag?, status:'none'|'home'|'friendly'|'lookingFor'|'warning'|'target'|'dangerous', labels:[], notes:'', locked:false, x, y, at, by}
Link = {id, a, b, type:'wormhole'|'gate'|'bridge', wh?:'C247'|'K162', dest?:class, mass:'normal'|'half'|'verge', time:'fresh'|'eol'|'critical', timeAt, born, size?:'S'|'M'|'L'|'XL'|'capital', saveMass:false, inferred:false, collapsed?:at, at, by}
Sig = {id:'ABC-123', kind, group, name, type?, link?:lid, at, by, gone?:at}
Passage = {id, pilot, shipType, mass, at, edited?:true}
```
- The link id is `min(a,b)-max(a,b)-n`, so `n` allows a second hole between the same pair.
- `x`, `y` are grid units (MC-08).

## Ops
Each op is `{op, opId, ...}`. `apply(chain, op, {seq, by, now, data})` returns `{chain, emitted:[op], error?}`. It is
deterministic.

| op | fields | notes |
|---|---|---|
| `sys.add` | id, x?, y?, from? | Places the system with D-13's rule if no x/y is given. Adding an existing id is a no-op. |
| `sys.set` | id, fields (name, temp, tag, status, labels, notes, locked, x, y) | Field-level LWW. Moving a locked system is rejected. |
| `sys.move` | moves: [{id, x, y}] (≤ 50) | Batched drag end |
| `sys.del` | ids (≤ 50) | Cascades to links, sigs and passages. Locked systems are skipped and reported. |
| `link.add` | a, b, type, wh?, size? | MC-09 check. Adds missing systems. |
| `link.set` | id, fields (type, wh, dest, mass, time, size, saveMass) | Setting `time` also sets `timeAt`. Any edit clears `inferred`. |
| `link.del` | id | Unlinks sigs |
| `sig.paste` | sys, rows, mode: 'merge' (`rows` already parsed by sigs.js) | Applies the S03 merge result. Removals become `gone: at`. |
| `sig.set` | sys, id, fields (group, name, type, link) | Moving the group away from Wormhole clears `link`. |
| `sig.del` | sys, ids, after (lazy delay ms) | Sets `gone`. Housekeeping purges entries past `gone + after`. |
| `sig.undo` | sys, ids | Clears `gone` if not yet purged |
| `pass.add` | link, pilot, shipType, mass | Caps at 50 per link (MC-07), dropping the oldest |
| `pass.set` | link, id, mass | Marks it `edited` |
| `home.set` | id \| null | |
| `chain.clear` | — | Asks for confirmation in the UI. Tombstones everything. |

## Other functions
- `validate(op)`: shape, enum and length checks (MC-03, MC-07). Used by both the Worker and the client.
- `infer(prev, next, ctx)`: D-11's table. `ctx` holds `{adjacent(a,b), isJ(id), onChain(id), wasCapsule, nowCapsule, cloneSystem, docked}`. It returns `{kind:'gate'|'wormhole'|'none'|'ask', reason}`.
- `timeLeft(link, types, now)`: returns `{under: hours, estimated: bool, stage}` (D-07).
- `housekeep(chain, now)`: returns ops for FR-11 and the signature purge (D-15).
- `layout(chain, {root, pinned})`: returns positions (FR-21, D-13).
- `snapshot(chain)` and `fromSnapshot(json)` give the compact wire form. `diffSince(log, seq)` gives the ops after `seq`.
- `toWanderer(chain)` and `fromWanderer(json)`: these belong to S14 but sit here because of the enum table (D-06).

## Files
- `chain.js` (new, top level). Add it to the `pages.yml` copy line; it is not in `modulepreload` because it is lazy.
- `tests/chain.test.js`

## Tests
- `validate rejects unknown enums, long names, too many labels, positions out of range`
- `apply is deterministic and idempotent by opId`
- `sys.del cascades and skips locked`
- `link.add rejects a gate between non-adjacent systems and any link to Zarzakh`
- `LWW: later seq wins per field; delete beats later update inside 24 h`
- `infer: the D-11 table, one case per row, including pod death and jump clone`
- `timeLeft for fresh/eol/critical, estimated flag`
- `housekeep collapses and removes as FR-11, keeps locked and home`
- `layout keeps pinned systems and has no overlaps for a 300-system fixture`
- `snapshot round trip`

## Acceptance
- Every op in the table has a test.
- `apply` runs 10,000 random valid ops on a 300-system chain in under 1 s in Node.
