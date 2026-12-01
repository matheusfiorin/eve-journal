# S03: sigs.js, the scanner parser, merge and bookmark names (M0)

**Covers:**
- MC-04, MC-05
- FR-08, FR-09 (rules), FR-10, FR-16 (parse)
- NFR-03 (parse time), NFR-08, NFR-10, NFR-11 (credit header), NFR-15

**Decisions:** D-09, D-01 (credit), D-24, D-28, D-29. **Depends on:** S01 for type sizes in `{size}`.

## Scope
A pure module `sigs.js`. It parses scanner pastes, structure lines and timer lines; merges sigs; and formats bookmark names.

## Design
- `parse(text, {kinds})` returns `{rows:[{id, kind, group, name}], skipped, unsupportedLanguage}`. The rules are D-09.
  - Kind keys: `sig`, `anomaly`, `structure`, `ship`, `deployable`, `drone`, `starbase`.
  - Group keys: `wormhole`, `gas`, `relic`, `data`, `ore`, `combat`.
  - The dictionary covers EN (Must), and RU, FR and DE (Should, D-28) as table rows in the module, one row per key. EN
    has a fixture from the real client; the others get fixtures when available.
  - Kinds the pilot has turned off are folded into `sig`.
- `merge(existing, rows, {removeMissing = true})` returns `{added, updated, removed, unchanged}`. A paste is a full scan,
  so missing sigs are removed (the chain holds them for the lazy-delete delay, D-09). It uses ranks 0/1/2, upgrade-only
  updates, and keeps `type`, `link` and `notes`. With `removeMissing: false` (a partial paste) it removes nothing.
- `parseStructures(text, structureTypes)` returns `[{typeId, name, typeName}]`.
  - Lines must be 4 columns with a type id found in the jspace doc's `structureTypes` (D-24).
  - A `J\d{6} - ` name prefix is stripped.
- `parseTimer(text)` returns `{state:'anchoring'|'reinforced', until: ms}` or null.
  - It reads the third line against `(\w+)\s+until\s+(\d{4}\.\d\d\.\d\d \d\d:\d\d)`, in EVE time (UTC).
- `bookmark(template, ctx)`: the FR-10 tokens.
  - `{index}` is the lowest free number among the system's wormhole sigs. `{chain}` is the parent index, then `-`, then
    the index.
  - Every token:
    - `{sig}` is the full id (`ABC-123`), and `{sig3}` its three letters.
    - `{type}` is the wormhole type (`C247`, `K162`), and `{dest}` the destination class code shown short (`C3`, `HS`).
    - `{temp}` is the system's temporary name.
  - `{size}` uses the D-09 thresholds, with L shown as blank, XL as "XL" and capital as "C".
  - `{gt}` is the type's total mass in Gt, to 2 decimals. `{dir}` is In for K162 and Out otherwise.
  - `{spawn}` is Static or Wandering, by the source system's statics.
  - `{time}` shows Decay, EOL or <1h, and `{mass}` shows Destab or Crit. Normal and fresh print blank (D-29).
  - Unknown tokens are left as typed.
- The file header carries the MIT credit.

## Files
- `sigs.js` (new, top level, added to `pages.yml`)
- `tests/sigs.test.js`
- `tests/fixtures/scanner/{en,ru,fr,de}.txt`

## Tests
- `parse accepts only 6-column rows with a valid id`
- `parse maps kinds and groups in English, and in RU/FR/DE where fixtures exist`
- `parse flags unsupported language when ids outnumber parsed rows`
- `merge only upgrades rank; keeps link and notes; missing sigs are removed unless removeMissing is off`
- `parseStructures accepts only structureTypes ids and strips the J-prefix`
- `parseTimer reads anchoring and reinforced times as UTC`
- `bookmark renders every token; size thresholds; unknown token left as is`
- `sigs.js starts with the MIT credit header`
- `parse 500 rows under 20 ms in Node` (the QuickJS budget in NFR-03 is 100 ms, measured in S06)

## Acceptance
The English fixture (and any other present) parses with zero skipped rows. The bookmark examples in this spec are golden strings in the test.
