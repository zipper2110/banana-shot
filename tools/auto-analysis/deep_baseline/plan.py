"""S5 deep search baseline (gap program 2026-12-24): the contexts, the fragments and the jobs. Light (no models).
Writes ctx_<mid>.json, jobs_<mid>.json, frags.json (all fragments with the truth), and prints the counts.
Fixed seed: SEED. The marked points are the truth (truth.py of auto-detect, s5-truth checkout); NONE marks are not
used (no fragment on them, and a no-serve fragment keeps away from them)."""
import json, os, random, sys
sys.path.insert(1, 'C:/w/banana-shot/.claude/worktrees/s5-truth/tools/auto-analysis')
import truth as T
B = 'D:/bananashot-lab/ws/s5/a_base'
SEED = 20261224
SHIFT = -0.3                  # RoughRows.END_SHIFT_S: row.end = whole end + SHIFT
BEFORE, AFTER = 8.0, 7.0      # a fragment around a serve: point start - 8 s .. + 7 s (15 s)
VIDEO = {'m1220': 'D:/PXL_20261219_101204998.mp4', 'm1116': 'D:/PXL_20261116_1_Igor.mp4', 'm1016': 'D:/PXL_20261016_2_Yana_Ilya_Masha.mp4',
         'm1001': 'D:/PXL_20261001_2_Yana_Ilya_Masha.mp4', 'm1015': 'D:/PXL_20261015_1_Vika.mp4', 'm1021': 'D:/PXL_20261021_1_Stas.mp4',
         'm1030': 'D:/PXL_20261030_1_Edvard.mp4'}
FIT6 = {q['match']: q for q in json.load(open('D:/bananashot-lab/ws/s3/dense/fit6_misses_after_r1.json'))['matches']}


def court(mid):
    c = json.load(open(f'D:/bananashot-lab/ws/s5/a_card/court_{mid}.json'))
    return [v for xy in c for v in xy]


def ctx_result(mid, path, doubles, crt=None, src=''):
    """A context from an app result.json: the rows = "rallies" and "removedRows" (the deep search input)."""
    R = json.load(open(path, encoding='utf-8'))
    rows = [dict(start=r['start'], end=r['end'], near=r.get('serverNear'), side=r.get('serveSide'), removed=False) for r in R['rallies']]
    rows += [dict(start=r['start'], end=r['end'], near=r.get('serverNear'), side=r.get('serveSide'), removed=True) for r in R['removedRows']]
    return dict(mid=mid, video=VIDEO[mid], doubles=doubles, range=R['settings']['range'], court=crt, source=src or path,
                rows=sorted(rows, key=lambda r: r['start']))


def ctx_whole(mid, rows, doubles, crt, src):
    """A context from rows with whole-second ends (FIT6, a_wrist replay)."""
    q = FIT6[mid]
    return dict(mid=mid, video=VIDEO[mid], doubles=doubles, range=[q['a0'], q['b0']], court=crt, source=src,
                rows=sorted([dict(start=r[0], end=r[1] + SHIFT, near=r[2], side=r[3], removed=r[4]) for r in rows], key=lambda r: r['start']))


def contexts():
    C = {}
    for m in ('m1220', 'm1116'):
        C[m] = ctx_result(m, f'D:/bananashot-lab/ws/s5/a_step/full/{m}_s0.1/result.json', False)
    C['m1016'] = ctx_result('m1016', 'D:/bananashot-lab/ws/s5/a_drive/m1016/result.json', True, court('m1016'))
    j = json.load(open('D:/bananashot-lab/ws/s5/a_wrist/replay_m1001.json'))
    C['m1001'] = ctx_whole('m1001', [(r['start'], r['end'], r['near'], r['side'], r['removed']) for r in j['rows']], True, court('m1001'),
                           'a_wrist/replay_m1001.json (app rows a_courtapp/app_m1001.json, serve reads of 18 Dec)')
    for m in ('m1015', 'm1021', 'm1030'):
        q = FIT6[m]
        rows = [(a, b, None, None, False) for a, b in q['rows']] + [(a, b, None, None, True) for a, b in q['removed']]
        C[m] = ctx_whole(m, rows, False, None, 'FIT6 rows (ws/s3/dense/fit6_misses_after_r1.json), no serve reads')
    return C


def gaps(c):
    """RoughDeepSearch.gaps (one file, range): the stretches with no row (to the whole end), MIN_GAP_S 4 or longer."""
    a0, b0 = c['range']
    out, cur = [], a0
    for r in c['rows']:
        s, e = r['start'], r['end'] - SHIFT
        if s - cur >= 4.0: out.append((cur, min(s, b0)))
        cur = max(cur, e)
    if b0 - cur >= 4.0: out.append((cur, b0))
    return [g for g in out if g[1] > g[0]]


def over(a0, a1, b0, b1): return min(a1, b1) - max(a0, b0) > 0


def drop_of(c, p):
    """The rows that hold the point p (start - 1 .. end): not in the input (as if missed)."""
    return [i for i, r in enumerate(c['rows']) if over(r['start'], r['end'] - SHIFT, p.start - 1.0, p.end)]


def main():
    C = contexts()
    P = {m: T.load(m) for m in C}
    ALL = {m: T.load(m, winners_only=False) for m in C}
    for m, c in C.items():
        json.dump(c, open(f'{B}/ctx_{m}.json', 'w'), indent=0)
    frags = []
    # (1) the known missed points: the review cards (page/miss.js) and the m1220 points that the app of today misses
    s = open('D:/bananashot-lab/ws/s5/a_deep/rc/page/miss.js', encoding='utf-8').read()
    cards = json.loads(s[s.index('{'):s.rindex('}') + 1])['cards']
    known = sorted({(c['mid'], c['n']) for c in cards} | {('m1220', n) for n in (12, 28, 33, 71, 73, 100, 102, 104, 153)})
    for m, n in known:
        p = next(q for q in P[m] if q.n == n)
        frags.append(dict(id=f'miss-{m}-{n:03d}', kind='miss', mid=m, n=n, t0=round(p.start - BEFORE, 3), t1=round(p.start + AFTER, 3),
                          rate=0, drop=drop_of(C[m], p), start=p.start, end=p.end, near=p.serverNear, nearFrom='truth' if p.serverNear is not None else None, side=p.side,
                          card=any(c['mid'] == m and c['n'] == n for c in cards)))
    rnd = random.Random(SEED)
    used = {(f['mid'], f['n']) for f in frags}
    # (2) normal serves that the app has (a kept row on the point), as if missed: 15 near + 15 far for each format
    for fmt, mids in (('singles', ('m1220', 'm1116')), ('doubles', ('m1016', 'm1001'))):
        for near in (True, False):
            cand = []
            for m in mids:
                for p in P[m]:
                    if (m, p.n) in used: continue
                    d = drop_of(C[m], p)
                    kept = [C[m]['rows'][i] for i in d if not C[m]['rows'][i]['removed']]
                    if not kept: continue
                    # singles: the server end of the truth; doubles (the truth has no ends): the sure read of the app row
                    if fmt == 'singles': end, src = p.serverNear, 'truth'
                    else:
                        r = kept[0]
                        end, src = (r['near'] if r['near'] is not None and r['side'] is not None else None), 'app row read'
                    if end is near: cand.append((m, p, d, src))
            for m, p, d, src in rnd.sample(cand, 15):
                frags.append(dict(id=f'serve-{m}-{p.n:03d}', kind='serve', mid=m, n=p.n, t0=round(p.start - BEFORE, 3), t1=round(p.start + AFTER, 3),
                                  rate=10, drop=d, start=p.start, end=p.end, near=near, nearFrom=src, side=p.side, format=fmt, pool=len(cand)))
    # (3) no serve: 15 s in an app gap of 32 s or more (gap start + 5 s), no marked point (also NONE marks) from 2 s
    #     before to 12 s after (a first serve comes 5-12 s before its point); 10 for each of m1220, m1116, m1016
    for m in ('m1220', 'm1116', 'm1016'):
        cand = []
        for g0, g1 in gaps(C[m]):
            if g1 - g0 < 32: continue          # the next row (its serve) 12 s or more after the fragment end
            t0, t1 = g0 + 5.0, g0 + 20.0
            if any(over(p.start, p.end, t0 - 2.0, t1 + 12.0) for p in ALL[m]): continue
            cand.append((t0, t1, g0, g1))
        for t0, t1, g0, g1 in sorted(rnd.sample(cand, 10)):
            frags.append(dict(id=f'empty-{m}-{int(t0):05d}', kind='empty', mid=m, n=None, t0=round(t0, 3), t1=round(t1, 3), rate=10, drop=[],
                              gap=[g0, g1], pool=len(cand)))
    json.dump(dict(seed=SEED, frags=frags), open(f'{B}/frags.json', 'w'), indent=1)
    for m in C:
        fs = [f for f in frags if f['mid'] == m]
        if fs:
            json.dump(dict(context=f'{B}/ctx_{m}.json', frags=[dict(id=f['id'], t0=f['t0'], t1=f['t1'], rate=f['rate'], drop=f['drop']) for f in fs]),
                      open(f'{B}/jobs_{m}.json', 'w'), indent=1)
    import collections
    print('fragments', len(frags), collections.Counter((f['kind'], f['mid']) for f in frags))
    print('serve near/far', collections.Counter((f.get('format'), f['near']) for f in frags if f['kind'] == 'serve'))
    print('miss with a row now (dropped):', [f['id'] for f in frags if f['kind'] == 'miss' and f['drop']])
    for m, c in C.items():
        g = gaps(c)
        print(m, 'rows', len(c['rows']), 'gaps', len(g), round(sum(b - a for a, b in g), 1), 's')


if __name__ == '__main__':
    main()
