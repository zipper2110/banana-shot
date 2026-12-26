"""S5 quick look 4/s: the score of each close-look variant of DeepSpeedCheckMain runs (run_q4.py). Truth: truth.py
(s5-truth checkout), the user's marked points and marked faults: truth.serve_class (point, first_serve, none_mark,
none = a false find: no marked point and no marked fault). Only the deep-search finds (no curve suggestions here).
Missed = marked points with a winner that no row holds (as in the plan). Lost = points of the saved run of today (in
the same ranges) that the variant does not find. With --points: the arm heights (wristUp) around the start of these
app points. Reads only. Usage: score_q4.py <mid> <ctx.json> <today.json> <run.json>... [--points 28,33,104]"""
import json, sys
sys.dont_write_bytecode = True
sys.path.insert(1, 'C:/w/banana-shot/.claude/worktrees/s5-truth/tools/auto-analysis')
import truth as T

args = sys.argv[1:]
pts_arg = []
if '--points' in args:
    i = args.index('--points'); pts_arg = [int(x) for x in args[i + 1].split(',')]; args = args[:i] + args[i + 2:]
mid, ctxf, todayf, runs = args[0], args[1], args[2], args[3:]
pts = T.load(mid); nm = T.nones(mid); byn = T.by_n(mid)
ctx = json.load(open(ctxf))
ranges = ctx.get('ranges') or [ctx['range']]
inr = lambda t: any(a - 1 <= t <= b + 1 for a, b in ranges)
rows = [r for r in ctx['rows']]
missed = sorted(p.n for p in pts if inr(p.start) and not any(r['start'] <= p.end and p.start - 1 <= r['end'] for r in rows))
mm = lambda t: f'{int(t // 60)}:{t % 60:04.1f}'


def score(finds):
    found, false, other = set(), [], {}
    for x in finds:
        if not inr(x['toss']): continue
        k, hit = T.serve_class(x['toss'], x['near'], x['side'], pts, nm)
        if k == 'point': found |= {p.n for p in hit}
        elif k == 'none': false.append(mm(x['toss']))
        else: other[k] = other.get(k, 0) + 1
    return found, false, other


today = json.load(open(todayf))
tf, tfa, _ = score(today['finds'])
print(f'{mid}: ranges {len(ranges)}, missed points (no row) {missed}')
print(f'  today (saved {todayf.split("/")[-1]}): points {sorted(tf)}, false {len(tfa)} {tfa}')
for f in runs:
    j = json.load(open(f))
    q = j['quick']
    print(f"{f.split(chr(92))[-1].split('/')[-1]}: rate {q['rate']}, gaps {j['gaps']} ({j['gapSeconds']:.0f} s), run {j['seconds']:.0f} s "
          f"(quick look {j['triggerS']:.0f} s, close look {j['denseS']:.0f} s), groups {j['groups']}, calls {j['detectorCalls']}, "
          f"close-look pictures 4/s {j['dense4']}, 10/s {j['dense10']}")
    for name, finds in j['variants'].items():
        a, b, c = score(finds)
        print(f"  {name:14} missed points found {sorted(a & set(missed))}, other points {sorted(a - set(missed))}, false {len(b)} {b}, "
              f"other {c}, lost vs today {sorted(tf - a)}")
    for n in pts_arg:
        p = byn[n]
        print(f'  #{n} start {mm(p.start)} server near {p.serverNear}:')
        for part in ('trigger', 'dense'):
            xs = [(round(x[0], 2), x[3], x[4] if x[4] == '' else round(x[4], 2), x[5] if x[5] == '' else round(x[5], 2))
                  for x in j[part] if p.start - 4 <= x[0] <= p.start + 1]
            print(f'    {part} (t, rate, near up, far up): {xs}')
