"""Part B addition (2026-12-25): the wrist outside the pose crop in the serve time, count 2, and the cost table.
No model run: the saved app poses (with their grown boxes) and the saved baseline people of out/<id>.json."""
import json, sys, os, collections, statistics
sys.path.insert(0, 'D:/bananashot-lab/ws/s5/a_base')
import plan
T = plan.T
B = 'D:/bananashot-lab/ws/s5/a_base'
PAD, ASP, MIN, LOST, WRONG = 1.25, 192 / 256, 0.3, 0.3, 0.15
LAG = 0.8
HEAD, SHO, ELB, WRI = (0, 1, 2, 3, 4), (5, 6), (7, 8), (9, 10)
DOUBLES = {'m1016', 'm1001'}

F = [f for f in json.load(open(f'{B}/frags.json'))['frags'] if f['kind'] in ('miss', 'serve')]
PTS = {}


def prev_end(mid, start):
    if mid not in PTS: PTS[mid] = sorted(T.load(mid, winners_only=False), key=lambda p: p.start)
    e = [p.end for p in PTS[mid] if p.start < start - 0.5]
    return max(e) if e else start - 30


def crop(b, W, H):
    cx, cy = (b[0] + b[2]) / 2, (b[1] + b[3]) / 2
    sw, sh = (b[2] - b[0]) * PAD, (b[3] - b[1]) * PAD
    if sw > sh * ASP: sh = sw / ASP
    else: sw = sh * ASP
    return max(0, cx - sw / 2), max(0, cy - sh / 2), min(W, cx + sw / 2), min(H, cy + sh / 2)


def iou(a, b):
    ix = max(0, min(a[2], b[2]) - max(a[0], b[0])); iy = max(0, min(a[3], b[3]) - max(a[1], b[1]))
    u = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - ix * iy
    return ix * iy / u if u > 0 else 0


def ungrow(b):  # the app box before the 30 % growth (not exact at the picture edge)
    cx, cy, w, h = (b[0] + b[2]) / 2, (b[1] + b[3]) / 2, (b[2] - b[0]) / 1.3, (b[3] - b[1]) / 1.3
    return cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2


def kp(p, k): return p[5 + 3 * k], p[6 + 3 * k], p[7 + 3 * k]


def outside(x, y, c):
    """(side, how far in px) when (x, y) is outside the crop c, else None; the smallest edge distance (negative outside)."""
    d = {'left': c[0] - x, 'right': x - c[2], 'top': c[1] - y, 'bottom': y - c[3]}
    side = max(d, key=d.get)
    return (side, d[side]) if d[side] > 0 else None, -d[side]


def pct(v, q):
    if not v: return None
    v = sorted(v); return v[min(len(v) - 1, int(q * len(v)))]


def f2(x): return '-' if x is None else f'{x:.2f}'


rows = []
for f in F:
    d = json.load(open(f'{B}/out/{f["id"]}.json')); r = json.load(open(f'{B}/out/{f["id"]}_replay.json'))
    W, H = d['size']; near = f['near']; rate = f['rate'] or 0.0
    base = [x for x in r['rates'] if x['rate'] == rate][0]
    endFrom = 'truth or app row'
    if near is None:  # doubles missed points: the truth has no end and no app row exists; take the end of the baseline toss
        near = base.get('near') if base.get('toss') is not None else next((a['near'] for a in d['app']['finds']), None)
        endFrom = 'baseline toss'
    pe = prev_end(f['mid'], f['start'])
    ok2 = lambda toss, n: n is near and pe <= toss + LAG <= f['end']
    bfind1 = base['result'] == 'find' and base['near'] is near and f['start'] - 1.0 <= base['toss'] + LAG <= f['end']
    bfind2 = base['result'] == 'find' and ok2(base['toss'], base['near'])
    afinds = d['app']['finds']
    afind1 = any(a['near'] is near and f['start'] - 1.0 <= a['toss'] + LAG <= f['end'] for a in afinds)
    afind2 = any(ok2(a['toss'], a['near']) for a in afinds)
    toss = base['toss'] if base.get('toss') is not None and base['near'] is near and pe <= base['toss'] + LAG <= f['end'] else f['start'] - 1.8
    tossFrom = 'baseline' if toss != f['start'] - 1.8 else 'start - 1.8'
    # the baseline server person at each picture
    people = {round(p[0], 3): p[2] for p in d['baseline']['people']}
    times = sorted(people)
    srv = {}
    for t, key, nb, fb in r['players']:
        b = nb if near else fb
        if not b: continue
        for p in people.get(round(t, 3), []):
            if all(abs(p[i] - b[i]) < 0.5 for i in range(4)): srv[round(t, 3)] = p; break
    import bisect

    def base_at(t):
        i = bisect.bisect_left(times, t); c = [times[j] for j in (i - 1, i) if 0 <= j < len(times)]
        if not c: return None
        b = min(c, key=lambda x: abs(x - t))
        return srv.get(b) if abs(b - t) < 0.02 else 'nopic'

    def look(pics, lo, hi):
        out = []
        for t, pn, pf in pics:
            if not (toss + lo <= t <= toss + hi): continue
            a = pn if near else pf
            bp = base_at(t)
            e = dict(t=t, base=bp is not None and bp != 'nopic', app=bool(a))
            if bp == 'nopic': e['nopic'] = True
            if not a or not e['base']: out.append(e); continue
            ht = bp[3] - bp[1]; e['ht'] = ht
            e['same'] = iou(ungrow(a[:4]), bp[:4]) >= 0.3
            c = crop(a[:4], W, H); e['crop'] = c; e['box'] = a[:4]
            ws = [k for k in WRI if kp(bp, k)[2] > MIN]
            if not ws: out.append(e); continue
            k = min(ws, key=lambda k: kp(bp, k)[1]); x, y, _ = kp(bp, k)
            o, m = outside(x, y, c); e['wk'] = k; e['wxy'] = (x, y); e['margin'] = m / ht
            if o: e['wout'] = (o[0], o[1] / ht)
            e['other'] = [n for n, ks in (('elbow', ELB), ('shoulder', SHO), ('head', HEAD)) if any(kp(bp, j)[2] > MIN and outside(kp(bp, j)[0], kp(bp, j)[1], c)[0] for j in ks)]
            if not o:
                ax, ay, asc = kp(a, k)
                if asc < LOST: e['wfault'] = 'low score'
                elif ((ax - x) ** 2 + (ay - y) ** 2) ** 0.5 > WRONG * ht: e['wfault'] = 'wrong place'
            out.append(e)
        return out
    close = look(d['app']['dense'], -1.0, LAG)
    quick = look(d['app']['trigger'], -2.0, 1.0)
    trig = any(p[3] and toss - 4 <= p[0] <= toss + 1 for p in d['plans']['app']['pics'])
    dropped = [x for x in d['app']['dropped'] if x.get('near') in (near, None) and toss - 3 <= x['toss'] <= toss + 3]
    rows.append(dict(id=f['id'], endFrom=endFrom, kind=f['kind'], mid=f['mid'], fmt='doubles' if f['mid'] in DOUBLES else 'singles', near=near,
                     toss=toss, tossFrom=tossFrom, bfind1=bfind1, bfind2=bfind2, afind1=afind1, afind2=afind2, gap=bool(d['gap']),
                     close=close, quick=quick, trig=trig, dropped=dropped, wrongEnd=any(not a['near'] is near and abs(a['toss'] - toss) < 2 for a in afinds)))


def step(rw):
    """The first step that fails for a serve that the baseline finds (count 2) and the app does not."""
    if not rw['gap']: return 'no gap'
    q = [e for e in rw['quick'] if e['base']]
    if not rw['trig']:
        if not q: return 'no baseline player at the keyframes'
        if all(not e['app'] for e in q): return 'player not found'
        if all(not e.get('same', True) for e in q if e['app']): return 'wrong player'
        qq = [e for e in q if e['app'] and e.get('same') and 'wk' in e]
        if qq and all('wout' in e for e in qq): return 'wrist outside the crop'
        if qq and all('wout' in e or 'wfault' in e for e in qq): return 'wrist inside but not seen'
        return 'no trigger with the wrist seen'
    c = [e for e in rw['close'] if e['base']]
    if not rw['close']: return 'no dense pictures at the toss'
    if c and all(not e['app'] for e in c): return 'player not found (dense)'
    if c and all(not e.get('same', True) for e in c if e['app']): return 'wrong player (dense)'
    cc = [e for e in c if e['app'] and e.get('same') and 'wk' in e]
    if cc and sum('wout' in e for e in cc) >= len(cc) / 2: return 'wrist outside the crop (dense)'
    if cc and sum('wout' in e or 'wfault' in e for e in cc) >= len(cc) / 2: return 'wrist inside but not seen (dense)'
    if rw['dropped']: return 'filter: ' + ','.join(sorted({x.get('why') or '?' for x in rw['dropped']}))
    if rw['wrongEnd']: return 'wrong end'
    return 'toss rule'


L = ['# Part B addition: the wrist and the pose crop in the serve time; count 2; the cost', '']
L.append(f'Toss time: the baseline toss (right end, in the point by count 2) for '
         f'{sum(r["tossFrom"] == "baseline" for r in rows)} of {len(rows)} serves; else the point start - 1.8 s.')
L.append('Close look: the dense pictures in toss - 1 s .. toss + 0.8 s; quick look: the keyframes in toss - 2 s .. toss + 1 s. '
         'Crop = the app box (grown 30 %) with padding 1.25 and the shape 3:4, clamped to the picture. Reference: the raised '
         '(higher) wrist of the baseline server with a score over 0.3. Heights: the baseline box height.')
L.append(f'End of the server: from the baseline toss for {sum(r["endFrom"] == "baseline toss" for r in rows)} doubles missed points (the truth has no end there).')
L.append('')
for name in ('close', 'quick'):
    L += [f'## {"Close look (4 pictures each second, boxes between the anchors)" if name == "close" else "Quick look (1 picture each second, boxes moved by the keypoints)"}', '',
          '| group | serves | pictures with the wrist | serves: wrist outside | pictures: wrist outside | sides (top/left/right/bottom) | how far: median | serves: elbow/shoulder/head outside | serves: wrist inside, low score | serves: wrist inside, wrong place | wrong player pictures | reserve P10 | reserve median |',
          '|---|---|---|---|---|---|---|---|---|---|---|---|---|']
    groups = collections.OrderedDict()
    for rw in rows:
        for g in (f'{rw["kind"]} {rw["fmt"]} {"near" if rw["near"] else "far"}', f'all {"near" if rw["near"] else "far"}', 'all'):
            groups.setdefault(g, []).append(rw)
    order = sorted(groups, key=lambda g: (g.startswith('all'), g))
    for g in order:
        rs = groups[g]
        es = [e for rw in rs for e in rw[name] if e['app'] and e['base'] and e.get('same') and 'wk' in e]
        wrong = sum(1 for rw in rs for e in rw[name] if e['app'] and e['base'] and e.get('same') is False)
        so = sum(any('wout' in e for e in rw[name] if e.get('same')) for rw in rs)
        po = [e for e in es if 'wout' in e]
        sides = collections.Counter(e['wout'][0] for e in po)
        oth = collections.Counter(n for rw in rs for n in {n for e in rw[name] if e.get('same') for n in e.get('other', [])})
        low = sum(any(e.get('wfault') == 'low score' for e in rw[name] if e.get('same')) for rw in rs)
        wp = sum(any(e.get('wfault') == 'wrong place' for e in rw[name] if e.get('same')) for rw in rs)
        mg = [e['margin'] for e in es if 'wout' not in e]
        n = len(rs)
        L.append(f'| {g} | {n} | {len(es)} | {so} ({100 * so / n:.0f} %) | {len(po)} ({100 * len(po) / max(1, len(es)):.0f} %) | '
                 f'{sides["top"]}/{sides["left"]}/{sides["right"]}/{sides["bottom"]} | {f2(statistics.median([e["wout"][1] for e in po]) if po else None)} | '
                 f'{oth["elbow"]}/{oth["shoulder"]}/{oth["head"]} | {low} ({100 * low / n:.0f} %) | {wp} ({100 * wp / n:.0f} %) | {wrong} | {f2(pct(mg, 0.1))} | {f2(statistics.median(mg) if mg else None)} |')
    L.append('')

L += ['## Serves found, count 1 (the plan rule) and count 2 (after the point before)', '',
      '| fragments | serves | baseline count 1 | baseline count 2 | app count 1 | app count 2 |', '|---|---|---|---|---|---|']
for k in ('miss', 'serve'):
    for fm in ('singles', 'doubles'):
        for nr in (True, False):
            rs = [r for r in rows if r['kind'] == k and r['fmt'] == fm and r['near'] is nr]
            if not rs: continue
            n = len(rs); c = lambda key: sum(r[key] for r in rs)
            L.append(f'| {k} {fm} {"near" if nr else "far"} | {n} | {c("bfind1")} | {c("bfind2")} | {c("afind1")} | {c("afind2")} |')
    rs = [r for r in rows if r['kind'] == k]; n = len(rs); c = lambda key: sum(r[key] for r in rs)
    L.append(f'| **{k} all** | {n} | {c("bfind1")} ({100 * c("bfind1") / n:.0f} %) | {c("bfind2")} ({100 * c("bfind2") / n:.0f} %) | {c("afind1")} ({100 * c("afind1") / n:.0f} %) | {c("afind2")} ({100 * c("afind2") / n:.0f} %) |')
L.append('')
L += ['## The cost: the serves that the baseline finds (count 2) and the app does not: the first step that fails', '',
      '| fragment | end | format | step | trigger pictures (base/app/same) | close pictures with the wrist: outside / not seen |', '|---|---|---|---|---|---|']
cost = collections.Counter()
for rw in rows:
    if rw['bfind2'] and not rw['afind2']:
        s = step(rw); cost[s] += 1; rw['step'] = s
        q = [e for e in rw['quick'] if e['base']]
        cc = [e for e in rw['close'] if e.get('same') and 'wk' in e]
        L.append(f'| {rw["id"]} | {"near" if rw["near"] else "far"} | {rw["fmt"]} | {s} | {len(q)}/{sum(e["app"] for e in q)}/{sum(bool(e.get("same")) for e in q)} | '
                 f'{sum("wout" in e for e in cc)} / {sum("wfault" in e for e in cc)} of {len(cc)} |')
L.append(''); L.append('Steps: ' + ', '.join(f'{k} {v}' for k, v in cost.most_common()))
L.append('')
also = [rw for rw in rows if rw['afind2'] and not rw['bfind2']]
L.append(f'The app finds and the baseline does not (count 2): {len(also)}: ' + ', '.join(r['id'] for r in also))
open(f'{B}/wrist.md', 'w', encoding='utf-8').write('\n'.join(L) + '\n')
json.dump([{k: v for k, v in r.items() if k not in ('close', 'quick')} | dict(
    wout=[(e['t'], e['wout'], e['wxy'], e['crop'], e['ht'], e.get('other')) for e in r['close'] + r['quick'] if 'wout' in e and e.get('same')])
    for r in rows], open(f'{B}/wrist.json', 'w'), indent=0)
print('\n'.join(L))
