"""S5 T3, the long window w-m1015-07 (Vika, 43:03 to 53:35): the rule of the middle (a_pics/base10) against the court
rule (t3/court_m1015). Truth = truth.json (labelServes). Reads only.
- One arm: the tosses (tossesOn) at ON 0.40, 0.50, 0.70, scored with a_pics/score.py (score(), read only).
- Two arms: a copy of the event rule of D:/bananashot-lab/ws/mgr/arms/seq.py (events, fixed: box 1.0 s, second arm
  0.30, higher arm 0.50, event 2.5 s or shorter; the wrists of ups() in feat.py), on the near and far players of each
  source. The manager's files are not changed; this copy reads the pose files of both sources.
Usage: score_long.py [court folder]"""
import json, math, sys
sys.dont_write_bytecode = True
sys.path.insert(0, 'D:/bananashot-lab/ws/s5/a_pics')
import score as S

PID = 'w-m1015-07'
NEW = sys.argv[1] if len(sys.argv) > 1 else 'D:/bananashot-lab/ws/s5/t3/court_m1015'
SRC = {'middle': S.B + '/base10', 'court': NEW}
S.pieces = {PID: S.pieces[PID]}
S.truth = [s for s in S.truth if s['piece'] == PID]
nan = float('nan')
mm = lambda t: f'{int(t // 60)}:{t % 60:04.1f}'


def one_arm(folder, on):
    j = json.load(open(f'{folder}/{PID}_toss.json'))
    return {PID: [(t, n) for t, n, s in j['tossesOn'][on]]}


def players(folder):
    """[(t, near pose row, far pose row)] as feat.persons."""
    out = []
    for p in json.load(open(f'{folder}/{PID}.json'))['people']:
        if len(p) <= 3:
            out.append((p[0], None, None)); continue
        g = lambda i: next((r for r in p[3] if r[0] == i), None)
        out.append((p[0], g(p[4]), g(p[5])))
    return out


def ups(r):
    """feat.ups: the wrist heights l, r in torso lengths above the shoulders (NaN: not seen); None: no torso."""
    k = r[6:]; X = lambda i: k[3 * i]; Y = lambda i: k[3 * i + 1]; C = lambda i: k[3 * i + 2]
    if min(C(5), C(6), C(11), C(12)) < .3: return None
    sx, sy = (X(5) + X(6)) / 2, (Y(5) + Y(6)) / 2
    T = math.hypot(sx - (X(11) + X(12)) / 2, sy - (Y(11) + Y(12)) / 2) + 1e-3
    w = lambda i: (sy - Y(i)) / T if C(i) > .3 else nan
    return dict(l=w(9), r=w(10))


def events(v, th, box, maxlen, top=None):
    """seq.events (copy)."""
    L = [a for a, l, r in v if l >= th]; R = [a for a, l, r in v if r >= th]
    pairs = []
    for a in L:
        for b in R:
            if abs(a - b) <= box + 1e-6: pairs.append((min(a, b), max(a, b)))
    if not pairs: return []
    pairs.sort(); G = [list(pairs[0])]
    for a, b in pairs[1:]:
        if a <= G[-1][1] + .35: G[-1][1] = max(G[-1][1], b)
        else: G.append([a, b])
    out = []
    for a, b in G:
        if b - a > maxlen: continue
        w = [(max(x for x in (l, r) if x == x), t) for t, l, r in v if a <= t <= b and (l == l or r == r)]
        m, t = max(w)
        if top is None or m >= top: out.append(t)
    return out


def two_arm(folder):
    P = players(folder)
    T = []
    for c, near in ((1, True), (2, False)):
        v = []
        for q in P:
            u = ups(q[c]) if q[c] else None
            v.append((q[0], u['l'] if u else nan, u['r'] if u else nan))
        T += [(t, near) for t in events(v, .3, 1.0, 2.5, .5)]
    return {PID: T}


def show(name, r):
    seen, wrong, false = r
    far = sum(1 for z in S.truth if z['end'] == 'far' and (z['piece'], z['t']) in seen)
    return f"{name:28} seen {len(seen):2}/{len(S.truth)} (far {far}/{sum(z['end'] == 'far' for z in S.truth)}) false {len(false)}"


def diff(a, b):
    """The serves and the false finds of b that a has not, and the reverse (false finds: no find of the other within 0.5 s)."""
    sa, sb = set(a[0]), set(b[0])
    fa, fb = [(t, n) for _, t, n, _ in a[2]], [(t, n) for _, t, n, _ in b[2]]
    new_f = [(mm(t), 'near' if n else 'far', rally) for _, t, n, rally in b[2] if not any(abs(t - u) <= .5 and n == m for u, m in fa)]
    lost_f = [(mm(t), 'near' if n else 'far', rally) for _, t, n, rally in a[2] if not any(abs(t - u) <= .5 and n == m for u, m in fb)]
    return ([mm(k[1]) for k in sorted(sb - sa)], [mm(k[1]) for k in sorted(sa - sb)], new_f, lost_f)


if __name__ == '__main__':
    L = [f'{PID}: {len(S.truth)} marked serves (near {sum(z["end"] == "near" for z in S.truth)}, far {sum(z["end"] == "far" for z in S.truth)}), '
         f'{(S.pieces[PID]["w1"] - S.pieces[PID]["w0"]) / 60:.1f} min. Court source: {NEW}']
    R = {}
    for on in ('0.40', '0.50', '0.70'):
        for name, f in SRC.items():
            R[name, on] = S.score(one_arm(f, on))
            L.append(show(f'one arm ON {on} {name}', R[name, on]))
        ns, ls, nf, lf = diff(R['middle', on], R['court', on])
        L.append(f'  ON {on} court against middle: new serves {ns}; lost serves {ls}; new false finds {nf}; false finds gone {lf}')
    for name, f in SRC.items():
        R[name, 'two'] = S.score(two_arm(f))
        L.append(show(f'two arms (fixed) {name}', R[name, 'two']))
    ns, ls, nf, lf = diff(R['middle', 'two'], R['court', 'two'])
    L.append(f'  two arms court against middle: new serves {ns}; lost serves {ls}; new false finds {nf}; false finds gone {lf}')
    for name in SRC:
        L.append(f'  not seen ({name}, ON 0.50): {[(mm(z["t"]), z["end"]) for z in S.truth if (z["piece"], z["t"]) not in R[name, "0.50"][0]]}')
    print('\n'.join(L))
    if NEW.endswith('court_m1015'):
        open('D:/bananashot-lab/ws/s5/t3/score_long.txt', 'w').write('\n'.join(L) + '\n')
