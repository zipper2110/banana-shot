"""S5 deep search baseline, part B: the score of the fragments (DeepBaselineLabMain frag: out/<id>.json, and
DeepBaselineReplayMain: out/<id>_replay.json). Light (reads JSON). Writes partB.md and partB.json.
Truth: truth.py (auto-detect, s5-truth checkout); points with a winner; the end of a doubles serve is the sure read of
the app row (the truth has no ends for doubles). A serve is found when a find of the deep search (app) or the baseline
has the point in the span rule of truth.serve_class (point start - 1 s <= toss + 0.8 s <= point end) and the right
end. "Replay" = the copy of the tracker with other search plans (lab, not the app)."""
import json, os, sys, math, collections
sys.path.insert(1, 'C:/w/banana-shot/.claude/worktrees/s5-truth/tools/auto-analysis')
import truth as T
B = 'D:/bananashot-lab/ws/s5/a_base'
OUT = f'{B}/out'
LOST, EDGE = 0.3, 0.05
TW = (-4.0, 1.0)           # the trigger window: point start - 4 s .. + 1 s
SW = (-3.0, 1.0)           # the serve window of the confidence: point start - 3 s .. + 1 s
PTS, NONES = {}, {}


def pts(m):
    if m not in PTS: PTS[m] = T.load(m); NONES[m] = T.nones(m)
    return PTS[m]


def on_point(toss, p): return p.start - T.TOL_S <= toss + T.SERVE_LAG_S <= p.end


def iou(a, b):
    ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0])); iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    u = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - ix * iy
    return ix * iy / u if u > 0 else 0.0


def edge(b, w, h): return b[0] < EDGE * w or b[2] > (1 - EDGE) * w or b[1] < EDGE * h or b[3] > (1 - EDGE) * h


def pct(v, q):
    if not v: return None
    s = sorted(v); k = (len(s) - 1) * q / 100; f = math.floor(k); c = min(f + 1, len(s) - 1)
    return s[f] + (s[c] - s[f]) * (k - f)


def app_result(f, R, p, near):
    """The step that lost the serve of point p in the app run (or "found")."""
    a = R['app']
    if a is None: return 'no gap'
    for x in a['finds']:
        if on_point(x['toss'], p): return 'found' if near is None or x['near'] == near else 'wrong player'
    for x in a['dropped']:
        if x['near'] is not None and on_point(x['toss'], p): return 'filter: ' + x['why']
    trig = [q for q in R['plans']['app']['pics'] if q[3] and p.start + TW[0] <= q[0] <= p.start + TW[1]]
    for x in a['dropped']:
        if x['near'] is None and trig and abs(x['toss'] - trig[0][0]) < 4.0: return 'filter: EDGE (group not read)'
    return 'no toss in the dense read' if trig else 'no trigger'


def base_result(r, p, near):
    if r['result'] == 'no toss': return 'no toss'
    if not on_point(r['toss'], p): return 'toss elsewhere'
    if r['near'] != near and near is not None: return 'wrong player'
    return 'found' if r['result'] == 'find' else 'filter: ' + r['result']


def players(R):
    """The baseline players of each saved picture, by time: (near box+score, far box+score); and all people."""
    P = {}
    for q in R['baseline']['people']:
        P[round(q[0], 6)] = q[2]
    return P


def frag_numbers(f, R, Y):
    w, h = R['size']
    pl = {round(q[0], 6): q for q in Y['players']}
    allp = players(R)
    res = dict(id=f['id'], kind=f['kind'], mid=f['mid'], n=f.get('n'), format=f.get('format') or ('doubles' if f['mid'] in ('m1016', 'm1001') else 'singles'))
    secs = f['t1'] - f['t0']
    res['baseline_cost'] = dict(pictures=R['baseline']['pictures'], decodeS=R['baseline']['decodeS'], modelS=R['baseline']['modelS'], videoS=secs)
    res['app_cost'] = None if R['app'] is None else dict(seconds=R['app']['seconds'], triggerS=R['app']['triggerS'], denseS=R['app']['denseS'],
                                                          videoS=R['run'][1] - R['run'][0], calls=R['app']['detectorCalls'])
    res['plan_cost'] = {k: dict(seconds=v['seconds'], calls=v['calls'], pictures=len(v['pics'])) for k, v in (R['plans'] or {}).items()}
    if f['kind'] in ('miss', 'serve'):
        p = next(q for q in pts(f['mid']) if q.n == f['n'])
        near = f['near']
        res['app'] = app_result(f, R, p, near)
        res['baseline'] = {str(r['rate']): base_result(r, p, near) for r in Y['rates']}
        # the replay plans at the trigger level: a trigger in the trigger window
        res['trigger'] = {k: any(q[3] and p.start + TW[0] <= q[0] <= p.start + TW[1] for q in v['pics']) for k, v in (R['plans'] or {}).items()}
        res['near'] = near
        win = (p.start + SW[0], p.start + SW[1])
    else:
        p, near, win = None, None, None
        cls = lambda t, n, s: T.serve_class(t, n, s, pts(f['mid']), none_marks=NONES[f['mid']])[0]
        res['app_finds'] = [cls(x['toss'], x['near'], x['side']) for x in (R['app'] or {}).get('finds', []) if f['t0'] <= x['toss'] <= f['t1']]
        res['baseline_finds'] = {str(r['rate']): (cls(r['toss'], r['near'], r['side']) if r['result'] == 'find' else None) for r in Y['rates']}
    # the copy (app plan) at each keyframe of the fragment against the baseline at the same picture
    rows = []
    for q in (R['plans'] or {}).get('app', {}).get('pics', []):
        t = round(q[0], 6)
        if t not in pl: continue
        for k, side, bk in ((4, 'near', 6), (5, 'far', 7)):
            base = pl[t][2 if side == 'near' else 3]
            crop = q[k]
            box = q[bk]
            if not box: state = 'missing'
            elif crop[4] < LOST: state = 'lost'
            else: state = 'ok'
            same = None
            if box and base:
                best = max(allp[t], key=lambda o: iou(box, o[:4])) if allp[t] else None
                same = best is not None and iou(box, best[:4]) > 0.1 and iou(best[:4], base[:4]) > 0.9
            where = 'edge' if (box and edge(box, w, h)) or (base and edge(base[:4], w, h)) else 'inside'
            rows.append(dict(t=q[0], since=int(math.floor(q[1] + 0.5)), side=side, state=state, crop=(crop[4] if crop else None),
                             base=(base[4] if base else None), same=same, where=where, serve=bool(win and win[0] <= q[0] <= win[1])))
    res['pics'] = rows
    # the baseline confidence of all saved pictures (and in the serve window), and the app dense pictures
    res['base_conf'] = [dict(t=q[0], side=s, v=(q[2 if s == 'near' else 3] or [None] * 5)[4], serve=bool(win and win[0] <= q[0] <= win[1]))
                        for q in Y['players'] for s in ('near', 'far')]
    res['dense_conf'] = [dict(t=q[0], side=s, v=(q[1 if s == 'near' else 2] or [None] * 5)[4], serve=bool(win and win[0] <= q[0] <= win[1]))
                         for q in (R['app'] or {}).get('dense', []) for s in ('near', 'far') if f['t0'] <= q[0] <= f['t1']]
    return res


def table(rows, head):
    return ['| ' + ' | '.join(head) + ' |', '|' + '---|' * len(head)] + ['| ' + ' | '.join(str(x) for x in r) + ' |' for r in rows]


def report(N):
    L = ['# Part B: the deep search against the baseline on the fragments', '']
    # costs
    L += ['## Work seconds for each video second', '']
    rows = []
    for kind in ('miss', 'serve', 'empty'):
        X = [n for n in N if n['kind'] == kind]
        if not X: continue
        vs = sum(n['baseline_cost']['videoS'] for n in X)
        d = sum(n['baseline_cost']['decodeS'] for n in X); mo = sum(n['baseline_cost']['modelS'] for n in X)
        A = [n['app_cost'] for n in X if n['app_cost']]
        av = sum(a['videoS'] for a in A); aw = sum(a['seconds'] for a in A)
        rows.append([kind, len(X), f'{vs:.0f}', f'{d / vs:.2f}', f'{mo / vs:.2f}', f'{(d + mo) / vs:.2f}', f'{av:.0f}', f'{aw / av:.2f}'])
    L += table(rows, ['fragments', 'count', 'baseline video s', 'baseline read', 'baseline models', 'baseline all', 'app gap s', 'app all (with model load)'])
    # serves
    L += ['', '## Serves found (marked points)', '']
    S = [n for n in N if n['kind'] in ('miss', 'serve')]
    for kind in ('miss', 'serve'):
        X = [n for n in S if n['kind'] == kind]
        if not X: continue
        rates = sorted({r for n in X for r in n['baseline']}, key=lambda r: -float(r) if float(r) else -1e9)
        L.append(f'### {kind} ({len(X)})')
        c = collections.Counter(n['app'] for n in X)
        L.append(f"App: found {c['found']} of {len(X)}; lost by step: " + ', '.join(f'{k} {v}' for k, v in c.most_common() if k != 'found'))
        for r in rates:
            c = collections.Counter(n['baseline'].get(r) for n in X)
            L.append(f"Baseline at {'each frame' if float(r) == 0 else r + '/s'}: found {c['found']}; " + ', '.join(f'{k} {v}' for k, v in c.most_common() if k != 'found'))
        tr = collections.defaultdict(int)
        for n in X:
            for k, v in n['trigger'].items(): tr[k] += v
        L.append('Replay (copy of the tracker), a trigger in the trigger window: ' + ', '.join(f'{k} {v} of {len(X)}' for k, v in tr.items()))
        for fmt in ('singles', 'doubles'):
            for end in (True, False):
                Z = [n for n in X if n['format'] == fmt and n['near'] is end]
                if Z: L.append(f"- {fmt} {'near' if end else 'far'}: app found {sum(n['app'] == 'found' for n in Z)} of {len(Z)}")
        L.append('')
        L += table([[n['id'], n['app'], *[n['baseline'].get(r, '') for r in rates]] for n in X if n['app'] != 'found' or any(v != 'found' for v in n['baseline'].values())],
                   ['fragment', 'app', *[('each frame' if float(r) == 0 else r + '/s') for r in rates]])
        L.append('')
    # false finds
    E = [n for n in N if n['kind'] == 'empty']
    if E:
        L += ['## False finds in the fragments with no serve', '']
        c = collections.Counter(x for n in E for x in n['app_finds'])
        L.append(f"App: {sum(c.values())} finds in {len(E)} fragments: " + ', '.join(f'{k} {v}' for k, v in c.items()))
        for r in sorted({r for n in E for r in n['baseline_finds']}):
            c = collections.Counter(n['baseline_finds'][r] for n in E if n['baseline_finds'].get(r))
            L.append(f"Baseline at {r}/s: {sum(c.values())} finds: " + ', '.join(f'{k} {v}' for k, v in c.items()))
        L.append('')
    # pictures
    P = [dict(r, kind=n['kind']) for n in N for r in n['pics']]
    L += ['## Tracked players against the baseline (keyframes of the trigger pass in the fragments)', '']
    rows = []
    for side in ('near', 'far'):
        for sec in sorted({r['since'] for r in P}):
            X = [r for r in P if r['side'] == side and r['since'] == sec]
            sm = [r['same'] for r in X if r['same'] is not None]
            rows.append([side, sec, len(X), sum(r['state'] == 'missing' for r in X), sum(r['state'] == 'lost' for r in X),
                         f"{sum(sm)} of {len(sm)}" + (f" ({100 * sum(sm) / len(sm):.0f} %)" if sm else '')])
    L += table(rows, ['player', 's since search', 'pictures', 'missing', 'lost', 'same person as the baseline'])
    L += ['', 'Confidence at the same keyframes for each second since the search: the app crop pose (the copy of the tracker,',
          'app plan) and the baseline (the pose of the person that the baseline takes as the player; no tracking). "No value" =',
          'no box (a separate count, not a zero).', '']
    rows = []
    f = lambda x: '-' if x is None else f'{x:.2f}'
    for side in ('near', 'far'):
        for sec in sorted({r['since'] for r in P}):
            X = [r for r in P if r['side'] == side and r['since'] == sec]
            c = [r['crop'] for r in X if r['crop'] is not None]; b = [r['base'] for r in X if r['base'] is not None]
            rows.append([side, sec, len(X), len(X) - len(c), f(pct(c, 10)), f(pct(c, 50)), f(pct(c, 90)), len(X) - len(b), f(pct(b, 10)), f(pct(b, 50)), f(pct(b, 90))])
    L += table(rows, ['player', 's', 'pictures', 'app no value', 'app P10', 'app median', 'app P90', 'baseline no value', 'baseline P10', 'baseline median', 'baseline P90'])
    L += ['', 'Time with no player (pictures of about 1 s): ']
    for side in ('near', 'far'):
        X = [r for r in P if r['side'] == side and r['state'] != 'ok']
        c = collections.Counter(r['where'] for r in X)
        L.append(f"- {side}: {len(X)} of {sum(r['side'] == side for r in P)} pictures; near the frame edge {c['edge']}, elsewhere {c['inside']}")
    # confidence
    L += ['', '## Confidence (score of the pose)', '']
    rows = []
    for name, get in (('app trigger crop', lambda n: [dict(side=r['side'], v=r['crop'], serve=r['serve']) for r in n['pics']]),
                      ('app dense crop', lambda n: n['dense_conf']), ('baseline', lambda n: n['base_conf'])):
        for side in ('near', 'far'):
            for inserve in (False, True):
                v = [x['v'] for n in S for x in get(n) if x['side'] == side and x['v'] is not None and (x['serve'] or not inserve)]
                nv = sum(1 for n in S for x in get(n) if x['side'] == side and x['v'] is None and (x['serve'] or not inserve))
                f = lambda x: '-' if x is None else f'{x:.2f}'
                rows.append([name, side, 'serve window' if inserve else 'all', len(v), nv, f(pct(v, 10)), f(pct(v, 50)), f(pct(v, 90))])
    L += table(rows, ['source', 'player', 'pictures', 'values', 'no value', 'P10', 'median', 'P90'])
    return '\n'.join(L) + '\n'


if __name__ == '__main__':
    F = {f['id']: f for f in json.load(open(f'{B}/frags.json'))['frags']}
    out = sys.argv[1] if len(sys.argv) > 1 else OUT
    if len(sys.argv) > 2:   # a test: <folder> <id>=<fragment id of frags.json> ...
        F = {a.split('=')[0]: dict(F[a.split('=')[1]], id=a.split('=')[0]) for a in sys.argv[2:]}
    N = []
    for i, f in F.items():
        if not os.path.exists(f'{out}/{i}.json') or not os.path.exists(f'{out}/{i}_replay.json'): continue
        N.append(frag_numbers(f, json.load(open(f'{out}/{i}.json')), json.load(open(f'{out}/{i}_replay.json'))))
    text = report(N)
    open(f'{out}/partB.md', 'w', encoding='utf-8').write(text)
    json.dump(N, open(f'{out}/partB.json', 'w'))
    print(text)
