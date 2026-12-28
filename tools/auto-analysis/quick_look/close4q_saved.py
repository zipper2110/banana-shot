"""S5 quick look 4/s: the close look close4q on saved data, no run (2026-12-26). Reads only.
Saved data: ws/s5/a_pics b/<piece>.json (the quick look at 4/s: its groups and its pictures; the close look of each group
on the 10/s grid, "pics10" = [t, on the 4/s grid, near wrist, far wrist, ...]) and the marked points of the 4 lab matches,
as the manager's ws/mgr/step/step.py (each marked point as a missed point: its gap = end of the point before .. start of
the point after, cut at the window; a find = a toss with -2 <= toss - contact <= 1 s and the right end).
close4 = the 4/s grid pictures; close4q = these and the quick-look pictures of the group window (first trigger - 1 s ..
last trigger + 2 s) that are not within 0.02 s of a grid picture (RoughDeepSearch CLOSE_4Q). The toss rule is a port of
RoughServeDense.episodes/kept (ON 0.70, OFF 0.20, 2 pictures, BOTH_S 0.5); the check: the port on the close4 pictures
gives the saved all4 tosses of each group. Usage: close4q_saved.py"""
import json, math

B = 'D:/bananashot-lab/ws/s5/a_pics'
S4 = json.load(open('D:/bananashot-lab/ws/s4/serve/serve_truth.json'))['matches']
MID = ('m1015', 'm1020', 'm1021', 'm1030')
ON, OFF, MINP, BOTH = 0.70, 0.20, 2, 0.5
truth = json.load(open(B + '/truth.json'))
P = {p['id']: dict(p, mid=m) for m in MID for p in json.load(open(f'{B}/jobs_{m}.json'))['pieces']}


def num(x):
    return x if isinstance(x, (int, float)) and not (isinstance(x, float) and math.isnan(x)) else float('nan')


def kept(series):
    """series: [(t, near wrist, far wrist)] sorted. The episodes (start, near, peak) without a BOTH_S conflict."""
    eps = []
    for near in (True, False):
        k = 1 if near else 2
        on = -1
        for i in range(len(series) + 1):
            x = series[i][k] if i < len(series) else float('nan')
            if on < 0 and not math.isnan(x) and x >= ON:
                on = i
            elif on >= 0 and not (not math.isnan(x) and x >= OFF):
                seg = series[on:i]
                if len(seg) >= MINP:
                    eps.append((seg[0][0], near, max(seg, key=lambda u: u[k])[0]))
                on = -1
    eps.sort()
    return [e for e in eps if not any(o[1] != e[1] and abs(o[0] - e[0]) < BOTH for o in eps)]


def main():
    D = {}
    bad = checked = 0
    for i in P:
        j = json.load(open(f'{B}/b/{i}.json'))
        Q = j['quick']['4']
        qp = [(p[0], num(p[2]), num(p[3])) for p in Q['pics']]
        dense = {(round(g['a'], 6), round(g['b'], 6)): g for g in j['dense']}
        out = {'4': [], '4q': [], '10': []}
        for a, b in Q['groups']:
            g = dense[(round(a, 6), round(b, 6))]
            grid = [(p[0], num(p[2]), num(p[3])) for p in g['pics10'] if p[1]]
            t4 = kept(sorted(grid))
            saved = [(round(t, 3), n) for t, n, _ in g['all4']]
            mine = [(round(e[2], 3), e[1]) for e in t4]
            checked += 1
            if saved != mine:
                bad += 1
            lo, hi = a - 1.0, b + 2.0
            add = [q for q in qp if lo - 1e-6 <= q[0] <= hi + 1e-6 and all(abs(q[0] - x[0]) > 0.02 for x in grid)]
            t4q = kept(sorted(grid + add))
            out['4'] += [(e[2], e[1]) for e in t4]
            out['4q'] += [(e[2], e[1]) for e in t4q]
            out['10'] += [(t, n) for t, n, _ in g['all10']]
        D[i] = out
    print(f'port check: {checked - bad} of {checked} groups give the saved all4 tosses')

    def ok(s, t, n):
        return -2 <= t - s['t'] <= 1 and n == (s['end'] == 'near')
    pts, emp = [], []
    for i, p in P.items():
        M = sorted((q['start'], q['end']) for q in S4[p['mid']]['points'] if q['end'] > p['w0'] and q['start'] < p['w1'])
        S = [s for s in truth if s['piece'] == i]
        for k, (a, b) in enumerate(M):
            lo = max(p['w0'], M[k - 1][1]) if k else p['w0']
            hi = min(p['w1'], M[k + 1][0]) if k + 1 < len(M) else p['w1']
            ss = [s for s in S if lo <= s['t'] <= min(hi, b)]
            if ss:
                pts.append((i, lo, hi, ss))
            if k and a - lo >= 4:
                emp.append((i, lo, a, [s for s in S if lo <= s['t'] < a - 2]))
    E0 = [e for e in emp if not e[3]]
    res = {}
    for d in ('4', '4q', '10'):
        seen, miss, false = 0, [], 0
        for i, lo, hi, ss in pts:
            F = [x for x in D[i][d] if lo <= x[0] <= hi]
            g = any(ok(s, *x) for s in ss for x in F)
            seen += g
            if not g:
                s = ss[-1]
                miss.append(f"{P[i]['mid']} {int(s['t'] // 60)}:{s['t'] % 60:04.1f}")
        for i, lo, hi, ss in E0:
            false += sum(1 for x in D[i][d] if lo <= x[0] <= hi)
        res[d] = (seen, miss, false)
        print(f'close {d:3}: points seen {seen} of {len(pts)}, false finds in the {len(E0)} gaps with nothing: {false}')
    for d in ('4q', '10'):
        print(f'{d} sees and 4 not:', [x for x in res['4'][1] if x not in res[d][1]], '| 4 sees and', d, 'not:', [x for x in res[d][1] if x not in res['4'][1]])


if __name__ == '__main__':
    main()
