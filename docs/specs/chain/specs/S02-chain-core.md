# S02: chain.js, the chain model and ops (M0)

**Covers:**
- MC-03, MC-07, MC-08, MC-09, MC-12
- FR-03, FR-04 (inference), FR-05, FR-06, FR-07 (model), FR-09 (model), FR-11, FR-16 (struct ops), FR-20 (model), FR-21
- NFR-08, NFR-15
- OPT-01 (enum table)

**Decisions:** D-02, D-06, D-07, D-08, D-13, D-15, D-20, D-22, D-23, D-24, D-26, D-27. **Depends on:** S01 (types, classes) for validation of `whType`
and the J-space check.

## Scope
A pure ES module at the repo root, `chain.js`, used by the Worker (validation and apply), the app (through QuickJS) and the
web. It has no I/O.

## Model
```js
Chain = {seq, epoch, home|null, systems: {[id]: Sys}, links: {[lid]: Link}, sigs: {[sysId]: {[eveId]: Sig}}, passages: {[lid]: Passage[]}, structs: {[sysId]: {[sid]: Struct}}, tomb: {[key]: seq}}
Sys = {id, name?, temp?, tag?, status:'none'|'home'|'friendly'|'lookingFor'|'warning'|'target'|'dangerous', labels:[], notes:'', locked:false, x, y, at, by}
Link = {id, a, b, type:'wormhole'|'gate'|'bridge', wh?:'C247'|'K162', dest?:class, mass:'normal'|'half'|'verge', time:'fresh'|'decaying'|'eol'|'critical', timeAt, timeEstimated:false, born, size?:'S'|'M'|'L'|'XL'|'capital', saveMass:false, inferred:false, collapsed?:at, at, by}
Sig = {id:'ABC-123', kind, group, name, type?, link?:lid, at, by, gone?:at}
Passage = {id, pilot, shipType, mass|null, at, edited?:true}
Struct = {id, typeId, name, owner?, notes?, state?:'anchoring'|'reinforced', until?, at, by}
```
- The link id is `min(a,b)-max(a,b)-n`, so `n` allows a second hole between the same pair.
- `x`, `y` are grid units (MC-08).

## Ops
Each op is `{op, opId, base, epoch, ...}`. Here `base` is the room seq the client last saw, and `epoch` is the chain epoch (D-22). `apply(chain, op, {seq, by, now, data})` returns `{chain, emitted:[op], error?}`. It is
deterministic.

| op | fields | notes |
|---|---|---|
| `sys.add` | id, x?, y?, from? | Places the system with D-13's rule if no x/y is given. Adding an existing id is a no-op. |
| `sys.set` | id, fields (name, temp, tag, status, labels, notes, locked, x, y) | Field-level LWW. Moving a locked system is rejected. |
| `sys.move` | moves: [{id, x, y}] (≤ 50) | Batched drag end |
| `sys.del` | ids (≤ 50) | Cascades to links, sigs and passages. Locked systems are skipped and reported. |
| `link.add` | a, b, type, wh?, size?, second? | MC-09 check. Adds missing systems. On a pair with a live link it is a no-op returning that id, unless `second: true` (D-20). It brings a tombstoned link back. |
| `link.split` | id, via | Replaces a→b with a→via→b and keeps both ends' sig links (D-20 limitation) |
| `link.set` | id, fields (type, wh, dest, mass, time, size, saveMass), estimated? | Setting `time` also sets `timeAt`. Only the room's housekeeping sends `estimated: true`. A pilot's edit clears `inferred` and `timeEstimated`. |
| `link.del` | id | Unlinks sigs |
| `sig.paste` | sys, pasteId, chunk:{i, n}, rows, removed? (last chunk only) | Applies the S03 merge result. Removals become `gone: at` once every chunk of the paste has been applied (D-31). |
| `sig.set` | sys, id, fields (group, name, type, link) | Moving the group away from Wormhole clears `link`. |
| `sig.del` | sys, ids, after (lazy delay ms) | Sets `gone`. Housekeeping purges entries past `gone + after`. |
| `sig.undo` | sys, ids | Clears `gone` if not yet purged |
| `pass.add` | link, pilot, shipType, mass\|null | Caps at 20 per link and 2,000 per chain (MC-07, D-31), dropping the oldest |
| `pass.set` | link, id, mass | Marks it `edited` |
| `home.set` | id \| null | |
| `struct.set` | sys, id, fields (typeId, name, owner, notes, state, until) | Caps of 20 per system and 200 in total (S12) |
| `struct.del` | sys, id | |
| `chain.clear` | — | Asks for confirmation in the UI. Bumps `epoch` and empties the chain; no per-entity tombstones (D-22). |

## Other functions
- `validate(op)`: shape, enum and length checks (MC-03, MC-07). Used by both the Worker and the client.
- `infer(prev, next, ctx)`: D-20's rules in order. `ctx` holds `{tracking, adjacent(a,b), isJ(id), onChain(id), shipItemChanged}`. It returns `{kind:'gate'|'wormhole'|'none'|'ask', reason}`.
- `timeLeft(link, types, now)`: returns `{under: hours, estimated: bool, stage}` (D-07, D-24). A link with no type uses the table's longest lifetime.
- `housekeep(chain, now)`: returns ops for FR-11, meaning estimated stage moves (`link.set {time, estimated:true}`), collapse and removal, plus the signature purge. It also returns `nextDue` (D-27).
- `layout(chain, {root, pinned})`: returns positions (FR-21, D-13).
- `snapshot(chain)` and `fromSnapshot(json)` give the compact wire form. `diffSince(log, seq)` gives the ops after `seq`.
- `view(chain)` is the render-ready form. `applyView(chain, ops)` returns D-26's `{seq, changed, removed}` delta.
- `search(names, query)` matches names over the universe and jspace documents for the add-system picker (FR-03).
- `toWanderer(chain)` and `fromWanderer(json)`: these belong to S14 but sit here because of the enum table (D-06).

## Files
- `chain.js` (new, top level). It starts with the MIT credit header (D-30). Add it to the `pages.yml` copy line. It is not in `modulepreload` because it is lazy, so `tests/package.test.js` gets an explicit assertion that lazy root modules are on the copy line (G-16).
- `tests/chain.test.js`

## Tests
- `validate rejects unknown enums, long names, too many labels, positions out of range`
- `home.set sets and clears home`
- `sys.set edits each field; locked rejects move`
- `link.set sets timeAt and clears inferred; estimated only from room`
- `pass.add caps at 20 per link and 2,000 per chain, and keeps mass null when unknown`
- `sig.paste in 2 chunks of 100 rows applies removals only after the last chunk`
- `sig.set clears link when group leaves Wormhole`
- `struct.set caps 20 per system and 200 per chain`
- `link.add on a live pair is a no-op; second:true adds a second`
- `link.split keeps sig links`
- `apply is deterministic and idempotent by opId`
- `sys.del cascades and skips locked`
- `link.add rejects a gate between non-adjacent systems and any wormhole link to Zarzakh (gates to Zarzakh allowed, D-24)`
- `LWW: later seq wins per field; an update with base older than the tombstone is dropped; add brings it back`
- `chain.clear bumps epoch; old-epoch ops dropped`
- `infer: D-20 rules in order, one case per row, including shipItem change in k-space and into J-space`
- `timeLeft for fresh/decaying/eol/critical, estimated flag, untyped link uses longest lifetime`
- `housekeep advances stages by estimate, collapses and removes as FR-11, keeps locked and home, returns nextDue`
- `layout keeps pinned systems and has no overlaps for a 300-system fixture`
- `snapshot round trip`
- `applyView returns only changed and removed entities`

## Acceptance
- Every op in the table has a test.
- `apply` runs 10,000 random valid ops on a 300-system chain in under 1 s in Node.
