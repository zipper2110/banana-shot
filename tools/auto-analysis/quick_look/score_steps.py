"""Quick look part 2: the score of each variant of a DeepSpeedCheckMain run with steps (for example "1-2-4 all every").
Truth: truth.py (s5-truth checkout), the user's marked points and marked faults: truth.serve_class (point, first_serve,
none_mark, none = a false find). Only the deep-search finds (no curve suggestions in this output). For each variant:
the points found, the false finds, and the cost in seconds (step 1 = triggerS + denseS of the run; a later step in a
gap = its model seconds + the decode of the gap, one time for "all" variants (one decode), one time for each step for
"stop" variants (each step decodes again); + the dense reads of its groups). Also: wrong stops (points of "all" that
"stop" loses) and hidden points (points of "every" that "open" loses). Reads only.
Usage: score_steps.py <mid> <run.json> [<today run.json>]"""
import json, sys
sys.dont_write_bytecode = True
sys.path.insert(1, 'C:/w/banana-shot/.claude/worktrees/s5-truth/tools/auto-analysis')
import truth as T

mid, f = sys.argv[1], sys.argv[2]
pts = T.load(mid)
nm = T.nones(mid)
mm = lambda t: f'{int(t // 60)}:{t % 60:04.1f}'
j = json.load(open(f))


def score(finds):
    found, false, other = set(), [], {}
    for x in finds:
        k, hit = T.serve_class(x['toss'], x['near'], x['side'], pts, nm)
        if k == 'point':
            found |= {p.n for p in hit}
        elif k == 'none':
            false.append(mm(x['toss']))
        else:
            other[k] = other.get(k, 0) + 1
    return found, false, other


looks, sg, open_ = j['looks'], j['stepGaps'], j['open']


def cost(name):
    parts = name.split()
    rates = [int(r) for r in parts[0].split('-')]
    stop = len(parts) > 1 and parts[1] == 'stop'
    op = len(parts) > 2 and parts[2] == 'open'
    order = {r: i for i, r in enumerate(rates)}
    dec = {}
    for s in sg:
        if s['rate'] != 1: dec[s['gap']] = dec.get(s['gap'], 0) + s['decodeS']
    sec = j['triggerS'] + j['denseS']
    gaps_dec = set()
    for r in rates[1:]:
        for s in sg:
            if s['rate'] != r: continue
            k = s['gap']
            if op and not open_[k]: continue
            if stop and any(l['gap'] == k and l['skip'] is None and l['toss'] and order.get(l['rate'], 99) < order[r] for l in looks): continue
            sec += s['modelS']
            if stop: sec += dec.get(k, 0)
            elif k not in gaps_dec: sec += dec.get(k, 0); gaps_dec.add(k)
            sec += sum(l['seconds'] for l in looks if l['rate'] == r and l['gap'] == k)
    return sec


hours = j['gapSeconds'] / 3600
print(f"{f.split('/')[-1]}: gaps {j['gaps']} ({j['gapSeconds']:.0f} s), run {j['seconds']:.0f} s, detector calls {j['detectorCalls']}")
if len(sys.argv) > 3:
    t = json.load(open(sys.argv[3]))
    a, b, c = score(t['finds'])
    print(f"  today (saved run): points {sorted(a)}, false {len(b)} {b}, other {c}, {t['triggerS'] + t['denseS']:.0f} s")
res = {}
for name, finds in j['variants'].items():
    a, b, c = score(finds)
    res[name] = a
    s = cost(name)
    print(f"  {name:20} points {sorted(a)}, false {len(b)} {b}, other {c}, cost {s:.0f} s ({s / 60 / hours:.1f} min per gap hour)")
for name in res:
    if ' stop ' in name + ' ':
        other = name.replace('stop', 'all')
        if other in res: print(f"  wrong stop {name}: {sorted(res[other] - res[name])}")
    if name.endswith('open'):
        other = name.replace('open', 'every')
        if other in res: print(f"  hidden by open {name}: {sorted(res[other] - res[name])}")
for r in sorted({s['rate'] for s in sg}):
    x = [s for s in sg if s['rate'] == r]
    print(f"  step {r}: gaps {len(x)}, pictures {sum(s['pictures'] for s in x)}, calls {sum(s['calls'] for s in x)}, "
          f"decode {sum(s['decodeS'] for s in x):.0f} s, models {sum(s['modelS'] for s in x):.0f} s, groups read "
          f"{sum(1 for l in looks if l['rate'] == r and l['skip'] is None)}, skipped {sum(1 for l in looks if l['rate'] == r and l['skip'])}")
