# Review 01: coverage proof

Scope: every file under `docs/specs/chain/` (README, requirements, decisions, S01-S15, tasks, traceability). Nothing outside it was read.
Script: `/tmp/claude-0/-home-user-eve-journal/bdd4f523-eb73-5e30-ba67-75664c0ff21c/scratchpad/audit/audit.py` (inline below, collapsed).
Line numbers refer to the files as of branch `spec/chain`. The body of this report is about 150 lines; the script block adds the rest.

## Method
The script parses each markdown table by header, then runs seven checks. It exits with a list of findings tagged by check.
- **Ids.** Requirements come from the `Id` tables in requirements.md (MC, FR, NFR, OPT). Traceability rows are split on commas
  so the combined `OPT-10, OPT-11` row counts as two.
- **Spec sets.** For each requirement three sets are compared: requirements.md `Spec`, traceability.md `Spec(s)`, and the union of
  spec files whose `**Covers:**` line (single or multi-line, up to `**Decisions:**`) names it. `all` rows (NFR-02/11/12/15) skip this.
- **Tasks.** Rows `T-Sxx-nn` come from tasks.md. S14 has no table, so T-S14-01..07 are synthesised from line 153.
  Deps tokens handled: `01` (same spec), `S01-03`, `04–07`, `S04 all`, `M2`/`M3`/`M4` (milestone gates, no edge), `—`.
  Traceability task cells handle `T-S01-02, 03`, `T-S05-02..05` and mixed forms.
- **Milestones.** Per README: S01/S02/S03/S05 = M0; S04/S06 = M1; S08/S09 = M2; S07 = M3; S10-S13 = M4; S14/S15 = M5. T-S09-08 is
  overridden to M4 (its title says so). Cycles by DFS.
- **Tests.** Every backticked string in the traceability Test cell (minus file names and `{tokens}`) is normalised, cut at `…`,
  and its first 25 characters are searched in the `## Tests` section of each cited spec (all of S14 for S14).
- **Decisions.** All `D-nn` in every file must be a heading in decisions.md. `Serves:` sets are compared with the traceability table.
- **Priority.** Each Must row's Verification text must name unit, worker, compat, golden, e2e or measurement.
- **Questions.** Each Q-nn is matched to the task titled `Resolve Q-nn`; every other task in the blocked spec must depend on it
  (directly or transitively).

## Results
Counts found: 60 requirements (12 MC, 22 FR, 15 NFR, 11 OPT), 15 specs, 93 tasks (86 tabulated + 7 synthesised), 18 decisions, 4 questions.

| # | Check | Items | Failures | Result |
|---|---|---|---|---|
| 1 | Requirement ids match traceability, no orphan or phantom | 60 | 0 | PASS |
| 2 | Spec agreement: requirements, traceability, `Covers:` | 60 | 13 | FAIL |
| 3 | Task ids, deps, cycles, milestone order | 193 | 4 | FAIL |
| 4 | Quoted test names exist in the cited spec's Tests | 40 | 5 | FAIL |
| 5 | Decisions exist; `Serves:` equals traceability table | 187 | 2 | FAIL |
| 6 | Every Must has an automated verification | 38 | 1 | FAIL |
| 7 | Each Q-nn resolved by a task before the spec it blocks | 4 | 4 | FAIL |

Positive results: no dangling task id or dep, no cycle, no phantom id, every D-nn cited exists, every requirement but OPT-10/11 has
at least one task and one test cell. Everything below is a consistency or sequencing defect, not a missing requirement.

## Findings

### Check 2: three-way spec disagreement (13)
All are one-sided additions. The traceability column is the most complete; fix requirements.md first, then the spec files.
Format: `req | trace | Covers`.

| Id | req.md | trace | Covers | Fix |
|---|---|---|---|---|
| MC-03 | S02 | S02,S08 | S02 | requirements.md:18 add S08; S08 `Covers:` (specs/S08:3) add MC-03 |
| MC-09 | S02 | S02 | S02,S05 | requirements.md:24 and traceability.md:16 add S05 (S05 Covers line 3 lists it; T-S05-03 `avoid` is its work) |
| FR-03 | S02,S04,S08,S09 | same | S02,S04,S08 | S09 `Covers:` (specs/S09:4) add FR-03 (T-S09-01 is cited for it) or drop S09 from both tables |
| FR-07 | S07,S09 | S02,S07,S09 | S07,S09 | requirements.md:39 add S02 and add FR-07 (pass.add) to S02 Covers (specs/S02:5) |
| FR-12 | S07,S08 | +S10 | +S10 | requirements.md:44 add S10 |
| FR-15 | S11 | +S08 | +S08 | requirements.md:47 add S08 |
| FR-16 | S12 | +S03 | +S03 | requirements.md:48 add S03 |
| FR-17 | S12 | +S04 | +S04 | requirements.md:49 add S04 |
| NFR-07 | S08,S10 | +S15 | +S15 | requirements.md:66 add S15 |
| NFR-08 | S02,S03,S05 | same | S02,S06 | specs/S02:6 has it; add NFR-08 to S03 and S05 `Covers:`, or drop S03/S05 from both tables. S06 `Covers:` (specs/S06:3) names it but neither table does: add S06 to requirements.md:67 and traceability.md:49 |
| NFR-14 | S10 | +S15 | +S15 | requirements.md:73 add S15 |
| OPT-01 | S14 | +S02 | S14 | requirements.md:80 add "S02 (enum table)"; S02 Covers is silent about `toWanderer` (specs/S02:55 says it belongs to S14) |
| OPT-03 | S14 | +S04 | S14 | requirements.md:82 add "S04 (REST)"; S04 Covers (specs/S04:3-6) does not list OPT-03 although it builds `/api/wing/chain` (specs/S04:49) |

### Check 3: milestone order (1 hard, 3 soft)
- **F3-1 (hard).** tasks.md:72 `T-S05-05` (M0) depends on `S06-02` (M1). M0 is "library only, no ship", and README line 49 says S05 "needs
  S01's fixture only". `chain.route` needs the engine-held snapshot, which only exists after S06. Fix: move T-S05-05 into S06 (rename
  `T-S06-08`), or re-home it as M1 and update S05 spec line 24-27 and README. Update traceability.md:32 (FR-13 cites T-S05-02..05).
- **F3-2 (soft).** requirements.md:18 MC-03 and :23 MC-08 are M0 but traceability.md:10 and :15 cite M2 tasks (T-S08-02, T-S08-04).
  Fix: say "M0 (model), M2 (UI mapping)" in the Verification text, or drop the S08 task from the row.
- **F3-3 (soft).** requirements.md:44 FR-12 is M3 but traceability.md:31 cites T-S10-02 (M4, jump travel). Fix: move FR-12 to M4 or
  state that the animation part lands in M4.
- **F3-4 (soft).** tasks.md:16 lane text says "S02 → S03", but T-S02-05 (line 36) depends on `S03-02`. The real order is S03-02 before
  S02-05. Fix: reword the lane note, and add the cross-dep to S02's "Depends on" (specs/S02:8).
- Info: 17 tasks are not cited by any requirement row (enablers such as T-S01-01, T-S02-09, T-S06-02, T-S06-05, T-S08-01, T-S15-02..04).
  Not a defect, but T-S02-09 (`snapshot`, `view()`) is the only carrier of FR-20's snapshot half; consider citing it in traceability.md:39.

### Check 4: quoted tests with no matching name in the spec (5)
All five are op names, not test names. S02 Tests (specs/S02:62-71) has no per-op tests for `sys.set`, `link.set`, `pass.add`, `sig.set`, `home.set`,
yet the spec acceptance (line 74) says "Every op in the table has a test".
- traceability.md:19 MC-12 `home.set`; :24 FR-05 `sys.set`; :25 FR-06 `link.set`; :26 FR-07 `pass.add`; :28 FR-09 `sig.set`.
- Fix: add to S02 Tests, one line each: `home.set sets and clears the root`, `sys.set field LWW, locked blocks move`, `link.set time sets
  timeAt and clears inferred`, `pass.add caps at 50 and drops oldest`, `sig.set group change clears link`. Then quote those names.
- Also unquoted but unverifiable: traceability.md:17 `chainPace table … cap 12/min` matched; FR-04 "trace replay" and FR-12 "wiring test"
  are plain words. Quote them against S07 Tests (specs/S07:41-44) so the next run can check them.

### Check 5: Serves lists (2) and cross-lists (info)
- decisions.md:28 D-01 omits OPT-11; decisions.md:72 D-03 omits OPT-06 and OPT-10. The traceability table (lines 71, 73) has them, and
  requirements.md:85, :89, :90 list the decision. Fix: add the ids to the two `Serves:` lines.
- Info (the requirements `Dec` column and the decision `Serves:` list disagree in 18 places, 3 of them the OPT rows above). Requirement lists D but D does not serve it:
  MC-06/D-04, FR-03/D-06, FR-03/D-03, FR-05/D-06. D serves R but R's row omits D: FR-11/D-07, FR-19/D-07, FR-07/D-11, NFR-07/D-13,
  FR-02/D-14, NFR-12/D-15, NFR-02/D-01, NFR-12/D-01, MC-02/D-16, MC-09/D-16, FR-20/D-03. Fix by making `Serves:` the master and
  regenerating the `Dec` column; the script's `[5i]` lines list each.
- Spec headers cite decisions their Decisions line omits: S01 uses D-09 for size thresholds (specs/S01:22) but lists D-05, D-14 only.

### Check 6: Must without automation (1)
- requirements.md:70 NFR-11 (licensing and branding) is `review` only. Add an automated guard: a unit test that greps `android/app/src/main/res`
  and `ui/` for `wanderer` (case-insensitive), allowing only the About credit string, and a check that `chain.js` and `sigs.js` begin with
  the MIT header. Cite it from S15 Tests (specs/S15:42-44 currently lists only package.test.js).
- Info: NFR-08 and NFR-15 say `CI` alone (requirements.md:67, :74). Acceptable, but name the tests (`android-bundle.test.js`, `package.test.js`, and a
  test that `chain.js` imports nothing from `node:`/DOM) so the verification is checkable.

### Check 7: open questions
Each Q has a resolving task in the right spec (T-S01-01, T-S02-01, T-S11-01, T-S07-01), but other tasks in the blocked spec do not wait on it.
- **F7-1 (important).** tasks.md:32 T-S02-01 (Q-02, time stages) is a root with no dependants. T-S02-02 (validate enums, line 33), T-S02-04
  (link.set time) and T-S02-07 (`timeLeft`, line 38) all rest on D-07. Fix: T-S02-02 deps `S01-03, 01`; T-S02-07 deps `04, 01`.
- **F7-2.** tasks.md:88 T-S07-01 (Q-04, tracking default) has no dependants. T-S07-03 (line 90, sets the default) must depend on it. Fix: `S08-03, 01`.
- **F7-3.** tasks.md:22 T-S01-01 (Q-01) is a prerequisite only of T-S01-03 (via the pipeline). T-S01-02 (fixture) does not need it; no change needed.
- **F7-4.** tasks.md:132 T-S11-01 (Q-03) gates T-S11-02 and T-S11-03 but not T-S11-04 (kills tab); the fallback in specs/S11:36-38 changes the kills
  tab too ("zKillboard count fetched with the list"). Fix: T-S11-04 deps `S09-01, 01`.
- **F7-5.** README line 26 and traceability.md:3 promise "and the open questions"; traceability.md has no Q section (they live at decisions.md:307-313).
  Fix: add a short table `Q-nn | Task | Blocks | Status` to traceability.md.
- S15 R3 (specs/S15:10) cites Q-04 correctly; no task closes the loop for R3's default.

## Judgment pass: does the Design deliver each FR?
Verdict key: OK, thin (delivered but under-specified), GAP (behaviour named in the requirement has no design).

| FR | Verdict | Note |
|---|---|---|
| FR-01 | thin | `shattered` flag is a tuple field (specs/S01:21) with no stated derivation. Statics depend wholly on vendored data (Q-01). Add one design line: shattered = class 13 or SDE flag X. |
| FR-02 | OK | Tuple matches the required fields. |
| FR-03 | thin | "Add a system searched by name, k-space or J-space": S08 has a top-bar search that jumps to a system (specs/S08:34) and an "Add system" button (line 37-38), but no add-by-name picker over universe + jspace is designed. T-S08-06 covers "search" only. Add a picker spec and a test. |
| FR-04 | OK | `infer`, D-11 table, S07 wiring, replay test. |
| FR-05 | OK | `sys.set` fields, lock rules in `sys.set`, `sys.del`, housekeep. 24-char name cap lives only in `validate` text (specs/S02:62); fine. |
| FR-06 | OK | `link.set`, `timeLeft`, sheet. |
| FR-07 | OK | `pass.add/set`, wiring, mass bar. Ship mass source ("universe or fit data") is stated. |
| FR-08 | OK | `parse`, `merge`, preview, undo. Default 10 s is in D-09, not in S09 settings (specs/S09:41); add "default 10". Four real fixtures depend on T-S03-01 (human input); schedule risk. |
| FR-09 | GAP (small) | Link and unlink rules are modelled (S02:42 sig.set, link.del). "The link shows on the map" has no design: S08 edges and nodes (specs/S08:13-24) show only a "signature count". Add a link-chip or edge label showing the signature id, plus a golden. |
| FR-10 | GAP (small) | S03 defines `{index} {chain} {size} {mass} {dir} {spawn} {time}` (specs/S03:28-34). `{sig}`, `{sig3}`, `{type}`, `{dest}`, `{temp}` appear only in requirements.md:42. Define them in S03 and put them in the golden strings. |
| FR-11 | GAP | See F-J1. |
| FR-12 | OK | Presence via existing `status` frame, opt-in reused, animation in S10. The "own toggle" is the share-status switch; `chain.tracking` is a different one. Say so in S07 to avoid two toggles confusing users. |
| FR-13 | OK | Overlay, filters, `nearestBy`, routes sheet. Autopilot set-route relies on the existing `/api/waypoints`. |
| FR-14 | thin | "Set destination or add waypoint for one pilot": S09 allows "my wingmate if they are online" (specs/S09:16); the spec does not confirm the existing endpoint can target the wingmate. Add a note or a test on the body. |
| FR-15 | OK | Heat via meta, list via zKillboard + ESI; depends on Q-03 outcome (fallback designed). |
| FR-16 | thin | `struct.set/struct.del` are defined only in S12 (specs/S12:9); the S02 op table (specs/S02:30-46) and its acceptance ("every op has a test") omit them, T-S02-05 mentions "struct.* (S12 shape)". The 20-per-system cap is not in MC-07. Add the two ops to S02's table and the cap to MC-07/S04 caps test. |
| FR-17 | thin | Ping `target`, `kind`, expiry designed. "Cancelled by its sender" needs a cancel message; S04 lists none (specs/S04:37). Specify (e.g. `ping {cancel:id}`) or drop "cancelled". |
| FR-18 | OK | Statics from S01 plus links in S09. |
| FR-19 | GAP | See F-J1. The per-kind switches are stored (`push:<pilot>`) and rendered (S13), fine. |
| FR-20 | OK | Queue, replay, LWW, delete-wins, tests in S02/S04/S06. |
| FR-21 | OK | `layout` with pins and root. |
| FR-22 | OK | `ChainCard`; also shows statics when the flag is off. |

- **F-J1 (important). Nothing advances a link to critical.** D-07 (decisions.md:139-141) says "the map moves a stage on its own when the estimate
  crosses a threshold". S02 `housekeep` (specs/S02:52) returns only FR-11 removals and the signature purge, and its test (line 69) matches. Yet S04
  (specs/S04:43) pushes on "housekeeping moving a home-chain link to critical", and FR-19 and FR-11 rely on it. Fix: add to S02 `housekeep` an
  emitted `link.set {time}` (flagged `estimated`) when `timeLeft` crosses 4 h and 1 h, add a test `housekeep advances eol to critical once, marks
  estimated`, and cite it for FR-19 in traceability.md:38. Also settle what the app shows when an estimated stage conflicts with a pilot-set one.

## Verdict
**Not yet proven.** The plan is complete in breadth: all 60 requirements map to a spec, a task and a test, with no orphan, phantom, dangling or cyclic
reference. It is not yet internally consistent. Before implementation starts:
1. Fix the M0/M1 sequencing hole (F3-1) and the unguarded open questions (F7-1, F7-2).
2. Close the design gap F-J1 (critical stage has no producer), and add missing detail for FR-09, FR-10, FR-16, FR-17.
3. Add the five per-op S02 tests, the NFR-11 automated guard and the Q table in traceability.md.
4. Reconcile the 13 spec-column and 2 `Serves` mismatches (mechanical edits listed above).
Re-run the script after these edits; all seven checks should print PASS.

<details>
<summary>audit.py (run with <code>python3 audit.py [chain_dir]</code>)</summary>

```python
#!/usr/bin/env python3
"""Coverage proof for docs/specs/chain. Usage: python3 audit.py [chain_dir]"""
import re, sys, glob, os, collections
D = sys.argv[1] if len(sys.argv) > 1 else '/home/user/eve-journal/docs/specs/chain'
RID = re.compile(r'\b(?:MC|FR|NFR|OPT)-\d\d\b')
def lines(p): return open(os.path.join(D, p), encoding='utf-8').read().split('\n')
def cells(l): return [c.strip() for c in l.strip().strip('|').split('|')]
F = []  # findings: (check, file:line, msg)
def find(chk, loc, msg): F.append((chk, loc, msg))
res = collections.OrderedDict()
def result(chk, name, total, bad): res[chk] = (name, total, bad)

MS = {'S01':0,'S02':0,'S03':0,'S05':0,'S04':1,'S06':1,'S08':2,'S09':2,'S07':3,'S10':4,'S11':4,'S12':4,'S13':4,'S14':5,'S15':5}
def mnum(s):
    m = re.match(r'M(\d)', s.strip()); return int(m.group(1)) if m else None

# ---- requirements.md
REQ = {}  # id -> dict
rl = lines('requirements.md')
hdr = None
for i, l in enumerate(rl, 1):
    if not l.startswith('|'): hdr = None; continue
    c = cells(l)
    if c[0] == 'Id': hdr = [h.lower() for h in c]; continue
    if set(c[0]) <= set('-'): continue
    m = re.match(r'^((?:MC|FR|NFR|OPT)-\d\d)$', c[0])
    if not (m and hdr): continue
    row = dict(zip(hdr, c))
    specs = set(re.findall(r'S\d\d', row.get('spec', '')))
    REQ[c[0]] = dict(line=i, pri=row.get('pri', ''), m=row.get('m', ''), specs=specs,
                     all=('all' in row.get('spec', '').lower()),
                     decs=set(re.findall(r'D-\d\d', row.get('dec', ''))), ver=row.get('verification', ''))

# ---- traceability.md
TR = {}; trl = lines('traceability.md'); DT = {}
sect = None
for i, l in enumerate(trl, 1):
    if l.startswith('## '): sect = l
    if not l.startswith('|'): continue
    c = cells(l)
    if set(c[0]) <= set('-') or c[0] in ('Req', 'Decision'): continue
    if sect and 'Decisions' in sect:
        DT[c[0]] = dict(line=i, reqs=set(RID.findall(c[1]))); continue
    ids = RID.findall(c[0])
    tasks = []; cur = None
    for tok in [t.strip() for t in c[2].split(',')]:
        m = re.match(r'T-S(\d\d)-(\d\d)(?:\.\.(\d\d))?$', tok)
        if m: cur = m.group(1); a = int(m.group(2)); b = int(m.group(3) or a)
        else:
            m = re.match(r'(\d\d)(?:\.\.(\d\d))?$', tok)
            if m and cur: a = int(m.group(1)); b = int(m.group(2) or a)
            else: continue
        tasks += ['T-S%s-%02d' % (cur, n) for n in range(a, b + 1)]
    quoted = re.findall(r'`([^`]+)`', c[3])
    for rid in ids:
        TR[rid] = dict(line=i, specs=set(re.findall(r'S\d\d', c[1])), all=('all' in c[1].lower()),
                       tasks=tasks, quoted=quoted, test=c[3], rawtasks=c[2])

# ---- spec files
SPEC = {}
for p in sorted(glob.glob(os.path.join(D, 'specs', 'S*.md'))):
    sid = os.path.basename(p)[:3]; L = open(p, encoding='utf-8').read().split('\n')
    cov = []; start = None
    for i, l in enumerate(L, 1):
        if l.startswith('**Covers:**'):
            start = i
            j = i - 1
            while j < len(L):
                cov.append(L[j])
                if '**Decisions:**' in L[j] or (j > i - 1 and L[j].strip() == ''): break
                j += 1
            cov = ' '.join(cov).split('**Decisions:**')[0]
            break
    txt = '\n'.join(L)
    tests = ''
    m = re.search(r'^## Tests\n(.*?)(?=^## |\Z)', txt, re.S | re.M)
    if m: tests = m.group(1)
    if sid == 'S14': tests = txt
    SPEC[sid] = dict(path=p, covers=set(RID.findall(cov)), covline=start, tests=tests, text=txt,
                     decs=set(re.findall(r'D-\d\d', ' '.join(l for l in L if '**Decisions:**' in l))),
                     decline=next((i for i, l in enumerate(L, 1) if '**Decisions:**' in l), None))

# ---- tasks.md
TASK = {}; tl = lines('tasks.md'); cursec = None
for i, l in enumerate(tl, 1):
    m = re.match(r'^## (S\d\d):', l)
    if m: cursec = m.group(1)
    if l.startswith('## S14'):
        pass
    if l.startswith('|'):
        c = cells(l)
        m = re.match(r'^T-(S\d\d)-(\d\d)$', c[0])
        if m:
            TASK[c[0]] = dict(line=i, sec=cursec, spec=m.group(1), deps=c[3], text=c[1], done=c[4], size=c[2])
# S14 synthesized from the prose line
for n in range(1, 8):
    TASK['T-S14-%02d' % n] = dict(line=153, sec='S14', spec='S14', deps='M2', text='(prose)', done='', size='S/M', synth=True)

# =============== CHECK 1
ra, ta = set(REQ), set(TR)
bad = 0
for r in sorted(ra - ta): find(1, 'requirements.md:%d' % REQ[r]['line'], '%s missing from traceability.md (orphan)' % r); bad += 1
for r in sorted(ta - ra): find(1, 'traceability.md:%d' % TR[r]['line'], '%s in traceability but not in requirements.md (phantom)' % r); bad += 1
result(1, 'Ids requirements <-> traceability', len(ra | ta), bad)

# =============== CHECK 2
bad = 0; tot = 0
cov_by = collections.defaultdict(set)
for s, d in SPEC.items():
    for r in d['covers']:
        cov_by[r].add(s)
        if r not in REQ: find(2, 'specs/%s:%s' % (os.path.basename(d['path']), d['covline']), 'Covers cites unknown id %s' % r); bad += 1
for r in sorted(REQ):
    q = REQ[r]; t = TR.get(r)
    if not t: continue
    tot += 1
    if q['all'] or t['all']: continue
    A, B, C = q['specs'], t['specs'], cov_by.get(r, set())
    if A == B == C: continue
    bad += 1
    parts = ['req=%s trace=%s Covers=%s' % (sorted(A), sorted(B), sorted(C))]
    find(2, 'requirements.md:%d / traceability.md:%d' % (q['line'], t['line']), '%s: ' % r + '; '.join(parts))
# "all" rows: every spec cites it?
for r in ('NFR-02', 'NFR-11', 'NFR-12', 'NFR-15'): pass
result(2, 'Spec agreement (req / trace / Covers)', tot, bad)

# =============== CHECK 3
bad = 0
def expand(tid, tok):
    """return (list of task ids, kind) for a dep token"""
    sp = TASK[tid]['spec']; tok = tok.strip()
    if tok in ('—', '-', ''): return [], 'none'
    m = re.match(r'^(\d\d)$', tok);                      
    if m: return ['T-%s-%s' % (sp, m.group(1))], 'task'
    m = re.match(r'^(\d\d)[–-](\d\d)$', tok)
    if m: return ['T-%s-%02d' % (sp, n) for n in range(int(m.group(1)), int(m.group(2)) + 1)], 'task'
    m = re.match(r'^(S\d\d)-(\d\d)$', tok)
    if m: return ['T-%s-%s' % (m.group(1), m.group(2))], 'task'
    m = re.match(r'^(S\d\d) all$', tok)
    if m: return [t for t in TASK if t.startswith('T-%s-' % m.group(1))], 'task'
    m = re.match(r'^M(\d)$', tok)
    if m: return [], 'milestone:%s' % m.group(1)
    return [], 'unparsed'
DEPS = {}; nd = 0
for tid, t in TASK.items():
    DEPS[tid] = []
    if t.get('synth'): continue
    for tok in re.split(r',\s*', t['deps']):
        ids, kind = expand(tid, tok)
        if kind == 'unparsed': find(3, 'tasks.md:%d' % t['line'], '%s: Deps token %r not parseable' % (tid, tok)); bad += 1
        for x in ids:
            nd += 1
            if x not in TASK: find(3, 'tasks.md:%d' % t['line'], '%s: dep %s does not exist' % (tid, x)); bad += 1
            else: DEPS[tid].append(x)
    if t['spec'] != t['sec']: find(3, 'tasks.md:%d' % t['line'], '%s sits under section %s' % (tid, t['sec'])); bad += 1
    if t['spec'] not in SPEC: find(3, 'tasks.md:%d' % t['line'], '%s belongs to unknown spec' % tid); bad += 1
# traceability tasks exist
cited = set()
for r, t in TR.items():
    for x in t['tasks']:
        cited.add(x)
        if x not in TASK: find(3, 'traceability.md:%d' % t['line'], '%s cites missing task %s' % (r, x)); bad += 1
        elif t['specs'] and TASK[x]['spec'] not in t['specs'] and not t['all']:
            find(3, 'traceability.md:%d' % t['line'], '%s cites %s whose spec is not in its Spec(s) column' % (r, x)); bad += 1
orph = sorted(set(TASK) - cited - {t for t in TASK if TASK[t].get('synth')})
for x in orph: find('3i', 'tasks.md:%d' % TASK[x]['line'], '%s is not cited by any requirement row (info)' % x)
# cycles
state = {}; cyc = []
def dfs(u, stack):
    state[u] = 1
    for v in DEPS.get(u, []):
        if v == u or state.get(v) == 1: cyc.append(stack + [u, v])
        elif v not in state: dfs(v, stack + [u])
    state[u] = 2
for u in TASK:
    if u not in state: dfs(u, [])
for c in cyc: find(3, 'tasks.md', 'dependency cycle: ' + ' -> '.join(c)); bad += 1
# milestones
def tms(t):
    if t == 'T-S09-08': return 4
    return MS[TASK[t]['spec']]
for tid, ds in DEPS.items():
    for d in ds:
        if tms(d) > tms(tid):
            find(3, 'tasks.md:%d' % TASK[tid]['line'], '%s (M%d) depends on %s (M%d), a LATER milestone' % (tid, tms(tid), d, tms(d))); bad += 1
# requirement milestone vs cited tasks
for r, t in TR.items():
    rm = mnum(REQ[r]['m']) if r in REQ else None
    if rm is None: continue
    late = [x for x in t['tasks'] if x in TASK and tms(x) > rm]
    if late: find('3m', 'traceability.md:%d' % t['line'], '%s is %s but cites later-milestone task(s) %s' % (r, REQ[r]['m'], late)); bad += 1
result(3, 'Tasks, deps, cycles, milestones', len(TASK) + nd, bad)

# =============== CHECK 4
def norm(s): return re.sub(r'\s+', ' ', re.sub(r'[`*]', '', s.replace('→', '->').replace('×', 'x'))).strip().lower()
bad = 0; tot = 0; unq = 0
for r, t in sorted(TR.items()):
    for q in t['quoted']:
        if re.match(r'^[\w.]+\.(js|kt)$', q) or re.match(r'^[{?]', q): continue  # file names / tokens
        tot += 1; n = norm(q); frag = [f.strip() for f in n.split('…') if len(f.strip()) >= 4]
        pref = (frag[0] if frag else n)[:25]
        cs = t['specs'] or set(SPEC)
        hit = [s for s in cs if s in SPEC and pref in norm(SPEC[s]['tests'])]
        if not hit:
            other = [s for s in SPEC if pref in norm(SPEC[s]['tests'])]
            # fallback: any 2 words overlap
            find(4, 'traceability.md:%d' % t['line'], '%s: `%s` not in Tests of %s%s' % (r, q, sorted(cs), (' (found in %s)' % other) if other else '')); bad += 1
        else:
            missing = [f for f in frag[1:] if f not in norm(SPEC[hit[0]]['tests'])]
            if missing: find('4i', 'traceability.md:%d' % t['line'], '%s: `%s` prefix ok, fragments %s absent (info)' % (r, q, missing))
result(4, 'Quoted tests found in cited spec Tests', tot, bad)

# =============== CHECK 5
dl = lines('decisions.md'); DEC = {}; q = 0
for i, l in enumerate(dl, 1):
    m = re.match(r'^## (D-\d\d):', l)
    if m: cur = m.group(1); DEC[cur] = dict(line=i, serves=set())
    if l.startswith('**Serves:**'): DEC[cur]['serves'] = set(RID.findall(l)); DEC[cur]['sline'] = i
bad = 0; tot = 0
allf = ['README.md', 'requirements.md', 'decisions.md', 'tasks.md', 'traceability.md'] + ['specs/' + os.path.basename(p) for p in sorted(glob.glob(D + '/specs/S*.md'))]
for f in allf:
    for i, l in enumerate(lines(f), 1):
        for d in re.findall(r'\bD-\d\d\b', l):
            tot += 1
            if d not in DEC: find(5, '%s:%d' % (f, i), 'cites %s, which is not in decisions.md' % d); bad += 1
for d, v in DEC.items():
    dt = DT.get(d)
    if not dt: find(5, 'decisions.md:%d' % v['line'], '%s missing from traceability decision table' % d); bad += 1; continue
    if dt['reqs'] != v['serves']:
        find(5, 'decisions.md:%s / traceability.md:%d' % (v.get('sline'), dt['line']), '%s Serves differ: only decisions %s; only traceability %s' % (d, sorted(v['serves'] - dt['reqs']), sorted(dt['reqs'] - v['serves']))); bad += 1
for d in DT:
    if d not in DEC: find(5, 'traceability.md:%d' % DT[d]['line'], 'phantom decision %s' % d); bad += 1
# requirement Dec column vs Serves (info, both directions)
for r, q_ in sorted(REQ.items()):
    for d in q_['decs']:
        if d in DEC and r not in DEC[d]['serves']: find('5i', 'requirements.md:%d' % q_['line'], '%s lists %s but %s Serves omits it' % (r, d, d))
for d, v in DEC.items():
    for r in v['serves']:
        if r in REQ and d not in REQ[r]['decs']: find('5i', 'decisions.md:%s' % v.get('sline'), '%s Serves %s but its requirements row does not list %s' % (d, r, d))
for s, v in SPEC.items():
    for d in v['decs']:
        pass
result(5, 'Decisions exist; Serves = trace table', tot + len(DEC), bad)

# =============== CHECK 6
AUTO = re.compile(r'unit|worker|compat|golden|e2e|measurement|benchmark|ci\b', re.I)
bad = 0; must = 0
for r, q_ in sorted(REQ.items()):
    if q_['pri'] != 'Must': continue
    must += 1
    v = q_['ver']
    strong = re.search(r'unit|worker|compat|golden|e2e|measurement', v, re.I)
    if not strong and re.search(r'\bCI\b', v): find('6i', 'requirements.md:%d' % q_['line'], '%s verified by "CI" only (automated, but not a named test kind)' % r)
    elif not strong: find(6, 'requirements.md:%d' % q_['line'], '%s is Must with verification %r (no automated check)' % (r, v)); bad += 1
    t = TR.get(r)
    if t and not re.search(r'test|golden|bench|fixture|pace|table|round|e2e|CI|macro|measure|check', t['test'], re.I) and not t['quoted']:
        find('6i', 'traceability.md:%d' % t['line'], '%s trace test cell looks non-automated: %r' % (r, t['test']))
result(6, 'Must reqs with automated verification', must, bad)

# =============== CHECK 7
bad = 0; qs = {}
for i, l in enumerate(dl, 1):
    m = re.match(r'^\| (Q-\d\d) \|.*?\| (S\d\d) \|', l)
    if m: qs[m.group(1)] = dict(spec=m.group(2), line=i)
def anc(t, seen=None):
    seen = seen if seen is not None else set()
    for d in DEPS.get(t, []):
        if d not in seen: seen.add(d); anc(d, seen)
    return seen
for qid, v in qs.items():
    res_t = [t for t, x in TASK.items() if re.search(r'Resolve ' + qid + r'\b', x['text'])]
    if not res_t: find(7, 'decisions.md:%d' % v['line'], '%s has no resolving task' % qid); bad += 1; continue
    rt = res_t[0]
    if TASK[rt]['spec'] != v['spec']: find(7, 'tasks.md:%d' % TASK[rt]['line'], '%s resolved in %s but blocks %s' % (qid, TASK[rt]['spec'], v['spec'])); bad += 1
    unb = [t for t, x in TASK.items() if x['spec'] == v['spec'] and t != rt and rt not in anc(t) and not x.get('synth')]
    if unb:
        find(7, 'tasks.md:%d' % TASK[rt]['line'], '%s resolved by %s, but %s in %s do not depend on it (even transitively)' % (qid, rt, unb, v['spec'])); bad += 1
    refs = [f for f in allf if any(qid in l for l in lines(f))]
    find('7i', 'decisions.md:%d' % v['line'], '%s referenced in %s' % (qid, refs))
result(7, 'Open questions resolved before blocked spec', len(qs), bad)

# =============== print
print('RESULTS')
for k, (n, t, b) in res.items(): print('check %s | %s | items=%d | failures=%d | %s' % (k, n, t, b, 'PASS' if b == 0 else 'FAIL'))
print('counts: req=%d trace=%d specs=%d tasks=%d (S14 synthesized 7) decisions=%d questions=%d' % (len(REQ), len(TR), len(SPEC), len(TASK), len(DEC), len(qs)))
print('FINDINGS')
for c, loc, m in sorted(F, key=lambda x: (str(x[0]), x[1])): print('[%s] %s :: %s' % (c, loc, m))
```

</details>
