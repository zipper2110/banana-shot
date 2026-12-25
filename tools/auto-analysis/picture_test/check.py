"""Picture test check (plan section 5): the 1/s quick look + the 4/s close look (first toss of each group) against part B
on the missed-point pieces: the same trigger pictures (wrist up of the crop poses) and the same tosses (finds + drops
with a toss, for each group that part B read)."""
import json, math, sys, glob, os
A = 'D:/bananashot-lab/ws/s5/a_base'
folder = sys.argv[1]
def up(p):
    if not p: return math.nan
    k = p[5:]; c = lambda i: k[3 * i + 2]; x = lambda i: k[3 * i]; y = lambda i: k[3 * i + 1]
    if min(c(5), c(6), c(11), c(12)) < 0.3 or max(c(9), c(10)) < 0.3: return math.nan
    torso = math.hypot((x(5) + x(6)) / 2 - (x(11) + x(12)) / 2, (y(5) + y(6)) / 2 - (y(11) + y(12)) / 2) + 1e-3
    return ((y(5) + y(6)) / 2 - min(y(i) for i in (9, 10) if c(i) > 0.3)) / torso
def same(a, b):
    a, b = float(a), float(b)
    return (math.isnan(a) and math.isnan(b)) or abs(a - b) < 1e-3
bad = 0; n = 0
for f in sorted(glob.glob(f'{folder}/miss-*.json')):
    d = json.load(open(f)); pid = d['id']; b = json.load(open(f'{A}/out/{pid}.json'))['app']
    mine = [(p[0], p[2], p[3]) for p in d['quick']['1']['pics']]
    theirs = [(t, up(pn), up(pf)) for t, pn, pf in b['trigger']]
    okp = len(mine) == len(theirs) and all(abs(x[0] - y[0]) < 1e-6 and same(x[1], y[1]) and same(x[2], y[2]) for x, y in zip(mine, theirs))
    tb = sorted(x['toss'] for x in b['finds'] + [x for x in b['dropped'] if x['why'] != 'EDGE'])
    edge = [x['toss'] for x in b['dropped'] if x['why'] == 'EDGE']  # part B did not read these groups (the toss = the group start)
    groups = d['quick']['1']['groups']
    dense = {(round(g['a'], 6), round(g['b'], 6)): g for g in d['dense']}
    tm = sorted(dense[(round(a, 6), round(c, 6))]['first4'][0] for a, c in groups
                if dense[(round(a, 6), round(c, 6))]['first4'] and not any(abs(a - e) < 1e-6 for e in edge))
    okt = len(tb) == len(tm) and all(abs(x - y) < 1e-6 for x, y in zip(tb, tm))
    n += 1; bad += not (okp and okt)
    print(pid, 'pictures', len(mine), len(theirs), 'same' if okp else 'DIFFERENT', '| tosses part B', [round(x, 3) for x in tb], 'lab', [round(x, 3) for x in tm], 'same' if okt else 'DIFFERENT')
print(f'check: {n - bad} of {n} pieces the same')
sys.exit(1 if bad else 0)
