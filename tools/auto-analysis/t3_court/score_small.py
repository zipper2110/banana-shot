"""S5 T3 small part: the count of the court rule (t3/small) against the baseline (a_pics/base10, the rule of the middle)
on 51:26-52:11 of Vika's match. The same match rule as a_pics/score.py (LO, HI, LAG; one toss for each serve, the
nearest to contact - LAG first). Truth = truth.json (labelServes). Also: the wrists of the far player at the serves,
the far pick of each source at the toss, the court rows and their time. Reads only. Usage: score_small.py
"""
import json, os
import numpy as np

B = 'D:/bananashot-lab/ws/s5/a_pics'
T = 'D:/bananashot-lab/ws/s5/t3'
LO, HI, LAG = -2.0, 1.0, 0.63
A, Z = 3086.0, 3131.0
truth = [s for s in json.load(open(f'{B}/truth.json')) if s['piece'] == 'w-m1015-07' and A + 2 <= s['t'] <= Z - 1]
S4 = json.load(open('D:/bananashot-lab/ws/s4/serve/serve_truth.json'))['matches']
marks = [(p['start'], p['end']) for p in S4['m1015']['points']]


def tosses(f, on):
    j = json.load(open(f))
    return [(t, n) for t, n, s in j['tossesOn'][on] if A <= t <= Z]


def score(ts):
    used, seen = set(), {}
    pairs = sorted(((abs(t - (s['t'] - LAG)), i, k) for i, s in enumerate(truth) for k, (t, n) in enumerate(ts)
                    if LO <= t - s['t'] <= HI and n == (s['end'] == 'near')), key=lambda x: x[0])
    for _, i, k in pairs:
        if i in seen or k in used: continue
        seen[i] = ts[k][0]; used.add(k)
    for i, s in enumerate(truth):
        if i in seen: continue
        o = [k for k, (t, n) in enumerate(ts) if k not in used and LO <= t - s['t'] <= HI]
        if o: used.add(o[0])
    false = [(round(t, 2), 'near' if n else 'far', any(a <= t + LAG <= b for a, b in marks))
             for k, (t, n) in enumerate(ts) if k not in used and A + 2 <= t + LAG <= Z - 1]
    return seen, false


def wrist(kp, i):
    """The height of wrist i (9, 10) above the shoulders in torso lengths (NaN: not seen), as RoughServe.wristUp."""
    x = lambda j: kp[3 * j]; y = lambda j: kp[3 * j + 1]; c = lambda j: kp[3 * j + 2]
    if min(c(5), c(6), c(11), c(12)) < 0.3 or c(i) < 0.3: return float('nan')
    torso = np.hypot((x(5) + x(6)) / 2 - (x(11) + x(12)) / 2, (y(5) + y(6)) / 2 - (y(11) + y(12)) / 2) + 1e-3
    return ((y(5) + y(6)) / 2 - y(i)) / torso


def far_of(f):
    """[(t, far box5 or None, kp or None)] of the saved pictures in A..Z."""
    out = []
    for p in json.load(open(f))['people']:
        if len(p) <= 3 or not (A <= p[0] <= Z): continue
        read = {r[0]: r[1:] for r in p[3]}
        q = read.get(p[5])
        out.append((p[0], q[:5] if q else None, q[5:] if q else None))
    return out


if __name__ == '__main__':
    L = []
    new = f'{T}/small/s-m1015-07a'
    old = f'{B}/base10/w-m1015-07'
    L.append(f'Truth: {len(truth)} marked serves in {A:.0f}-{Z:.0f} s: ' + ', '.join(f"{s['t']:.1f} {s['end']}" for s in truth))
    for on in ('0.40', '0.50', '0.70'):
        for name, f in (('middle (baseline)', old), ('court', new)):
            seen, false = score(tosses(f + '_toss.json', on))
            L.append(f'ON {on} {name}: seen {len(seen)} of {len(truth)} ' + str({round(truth[i]["t"], 1): round(t - truth[i]["t"], 2) for i, t in sorted(seen.items())})
                     + f'; false finds {len(false)} {false}')
    fo, fn = far_of(old + '.json'), far_of(new + '.json')
    for s in truth:
        L.append(f"serve {s['t']:.1f} ({s['end']}):")
        for name, fr in (('middle', fo), ('court', fn)):
            box = [(t, b, k) for t, b, k in fr if LO <= t - s['t'] <= HI]
            ws = [(t, wrist(k, 9), wrist(k, 10)) for t, b, k in box if k]
            both = [min(a, b) for t, a, b in ws if a == a and b == b]
            hi = [max(a, b) for t, a, b in ws if a == a or b == b]
            at = min(box, key=lambda x: abs(x[0] - (s['t'] - LAG)))
            L.append(f"  {name}: far pick at contact - {LAG}: box {[round(v) for v in at[1][:4]] if at[1] else None} height {round(at[1][3] - at[1][1]) if at[1] else None}; "
                     f"pictures with a far pose {len(ws)} of {len(box)}; max higher wrist {max(hi) if hi else float('nan'):.2f}; max second arm (lower wrist) {max(both) if both else float('nan'):.2f}")
    c = json.load(open(f'{T}/small/court.json'))
    rows = [r for p in c['pieces'] for r in p['rows']]
    secs = [r['seconds'] for r in rows]
    L.append(f"court: started {c['started']}, start {c['startS']:.1f} s, rows {len(rows)}, trusted {sum(r['ok'] for r in rows)}, hows {sorted(set(r['how'] for r in rows))}")
    L.append(f"court row seconds: median {np.median(secs):.2f}, p10 {np.percentile(secs, 10):.2f}, p90 {np.percentile(secs, 90):.2f}, steps {c['steps']}")
    small = [r for p in c['pieces'] if p['id'] == 's-m1015-07a' for r in p['rows']]
    L.append(f"court rows of the small piece: {[(r['t'], r['ok'], r['how'], round(r['cost'], 3)) for r in small]}")
    pts = S4['m1015']['points']
    L.append(f"m1015 marked points: {len(pts)}")
    print('\n'.join(L))
    open(f'{T}/score_small.txt', 'w').write('\n'.join(L) + '\n')
