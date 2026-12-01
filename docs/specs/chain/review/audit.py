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
    if sect and "Open questions" in sect: continue
    if sect and "Decisions" in sect:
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
