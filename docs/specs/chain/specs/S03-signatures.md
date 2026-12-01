# S03: sigs.js, the scanner parser, merge and bookmark names (M0)

**Covers:**
- MC-04, MC-05
- FR-08, FR-09 (rules), FR-10, FR-16 (parse)
- NFR-03 (parse time), NFR-10

**Decisions:** D-09, D-01 (credit). **Depends on:** S01 for type sizes in `{size}`.

## Scope
A pure module `sigs.js`. It parses scanner pastes, structure lines and timer lines; merges sigs; and formats bookmark names.

## Design
- `parse(text, {kinds})` returns `{rows:[{id, kind, group, name}], skipped, unsupportedLanguage}`. The rules are D-09.
  - Kind keys: `sig`, `anomaly`, `structure`, `ship`, `deployable`, `drone`, `starbase`.
  - Group keys: `wormhole`, `gas`, `relic`, `data`, `ore`, `combat`.
  - The dictionary covers EN, RU, FR and DE as table rows in the module (one row per key). Each language has a fixture
    copied from the real client.
  - Kinds the pilot has turned off are folded into `sig`.
- `merge(existing, rows, {lazyDelete})` returns `{added, updated, removed, unchanged}`. It uses ranks 0/1/2, upgrade-only
  updates, and keeps `type`, `link` and `notes`. With lazy delete off, it removes nothing.
- `parseStructures(text)` returns `[{typeId, name, typeName}]`.
  - Lines must be 4 columns with a type id from the Upwell list: 35825–35836, 40340, 47512–47516.
  - A `J\d{6} - ` name prefix is stripped.
- `parseTimer(text)` returns `{state:'anchoring'|'reinforced', until: ms}` or null.
  - It reads the third line against `(\w+)\s+until\s+(\d{4}\.\d\d\.\d\d \d\d:\d\d)`, in EVE time (UTC).
- `bookmark(template, ctx)`: the FR-10 tokens.
  - `{index}` is the lowest free number among the system's wormhole sigs. `{chain}` is the parent index, then `-`, then
    the index.
  - `{size}` uses the D-09 thresholds, with L shown as blank, XL as "XL" and capital as "C".
  - `{mass}` is total mass in Gt, to 2 decimals. `{dir}` is In for K162 and Out otherwise.
  - `{spawn}` is Static or Wandering, by the source system's statics.
  - `{time}` and `{mass}` states show as EOL, Crit, Destab or blank.
  - Unknown tokens are left as typed.
- The file header carries the MIT credit.

## Files
- `sigs.js` (new, top level, added to `pages.yml`)
- `tests/sigs.test.js`
- `tests/fixtures/scanner/{en,ru,fr,de}.txt`

## Tests
- `parse accepts only 6-column rows with a valid id`
- `parse maps kinds and groups in all four languages`
- `parse flags unsupported language when ids outnumber parsed rows`
- `merge only upgrades rank; keeps link and notes; removed honours lazyDelete`
- `parseStructures accepts only the Upwell list and strips the J-prefix`
- `parseTimer reads anchoring and reinforced times as UTC`
- `bookmark renders every token; size thresholds; unknown token left as is`
- `parse 500 rows under 20 ms in Node` (the QuickJS budget in NFR-03 is 100 ms, measured in S06)

## Acceptance
All four language fixtures parse with zero skipped rows. The bookmark examples in this spec are golden strings in the test.
