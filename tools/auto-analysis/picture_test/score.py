"""Picture test (plan version 3): the counts. Truth = truth.json (the user's serve labels in the label windows).
Sources: the baseline (base10/<id>_toss.json; base0 for the spans of A3) and the lab variants (a2/, b/: <id>.json).
Seen: a toss of the right end with contact - 2.0 s <= toss <= contact + 1.0 s; one toss for each serve (the toss nearest
to contact - 0.63 s first). Seen, wrong end: a toss of the other end in the same limits, no right-end toss. False find: a
toss that no serve takes, with toss + 0.63 s in the window (all tosses of the run, also in the run-up, can take a serve); rally = inside a point mark, else between points.
Version 5 (2026-12-25), exploration only: the same counts with the start limit ON 0.5, 0.6, 0.7, 0.8 (the main count
stays ON 0.7; the ON 0.7 row must be equal to it). All sources have the values for all their pictures: the baseline for
each picture of the window, the variants for each close-look picture (the quick-look groups do not depend on ON).
Usage: score.py  (writes score.md and score.json)"""
import json, math, os, collections, glob
B = 'D:/bananashot-lab/ws/s5/a_pics'
S4 = json.load(open('D:/bananashot-lab/ws/s4/serve/serve_truth.json'))['matches']
LO, HI, LAG = -2.0, 1.0, 0.63   # the user, 2026-12-25 (before any result); version 3 had -1.5 .. +0.3
OLD = (-1.5, 0.3)
MIDS = ('m1015', 'm1020', 'm1021', 'm1030')
ONS = ('0.5', '0.6', '0.7', '0.8')
truth = json.load(open(f'{B}/truth.json'))
pieces = {p['id']: dict(p, mid=m) for m in MIDS for p in json.load(open(f'{B}/jobs_{m}.json'))['pieces']}
marks = {m: [(p['start'], p['end']) for p in S4[m]['points']] for m in MIDS}


def tosses_of(src, on=None):
    """{piece: [(t, near)]} of a source (on: the ON exploration value, None: the main count), or None when a piece is missing."""
    out = {}
    for pid, p in pieces.items():
        if src == 'baseline':
            f = f'{B}/base10/{pid}_toss.json'
            if not os.path.exists(f): return None
            j = json.load(open(f))
            if on is not None and 'tossesOn' not in j: return None
            out[pid] = [(t, n) for t, n, s in (j['tossesOn'][on] if on else j['tosses'])]
        else:
            folder, q, d, mode = src  # ('a2', '1', '4', 'all' / 'first')
            f = f'{B}/{folder}/{pid}.json'
            if not os.path.exists(f): return None
            j = json.load(open(f))
            dense = {(round(g['a'], 6), round(g['b'], 6)): g for g in j['dense']}
            ts = []
            for a, b in j['quick'][q]['groups']:
                g = dense[(round(a, 6), round(b, 6))]
                if on is not None:
                    if 'on' not in g: return None
                    g = g['on'][on]
                if mode == 'all': ts += [(t, n) for t, n, s in g['all' + d]]
                elif g['first' + d]: ts.append(tuple(g['first' + d]))
            out[pid] = ts
    return out


def score(tosses):
    seen, wrong, false = {}, {}, []
    for pid, p in pieces.items():
        ts = list(tosses[pid])
        used = set()
        ss = [s for s in truth if s['piece'] == pid]
        pairs = sorted(((abs(t - (s['t'] - LAG)), i, k) for i, s in enumerate(ss) for k, (t, n) in enumerate(ts)
                        if LO <= t - s['t'] <= HI and n == (s['end'] == 'near')), key=lambda x: x[0])
        got = set()
        for _, i, k in pairs:
            if i in got or k in used: continue
            got.add(i); used.add(k); seen[(pid, ss[i]['t'])] = ts[k][0]
        for i, s in enumerate(ss):
            if i in got: continue
            o = [k for k, (t, n) in enumerate(ts) if k not in used and LO <= t - s['t'] <= HI]
            if o: used.add(o[0]); wrong[(pid, s['t'])] = ts[o[0]][0]
        for k, (t, n) in enumerate(ts):
            if k in used or not (p['w0'] <= t + LAG <= p['w1']): continue
            rally = any(a <= t + LAG <= b for a, b in marks[p['mid']])
            false.append((pid, t, n, rally))
    return seen, wrong, false


def pct(a, b): return f'{a} of {b} ({100 * a / b:.0f} %)' if b else '-'


def table(name, res):
    seen, wrong, false = res
    L = [f'### {name}', '', '| group | serves | seen | seen, wrong end |', '|---|---|---|---|']
    groups = collections.OrderedDict([('all', truth)])
    for e in ('near', 'far'): groups[e] = [s for s in truth if s['end'] == e]
    groups['first-serve fault'] = [s for s in truth if s['fault'] is True]
    groups['other serve'] = [s for s in truth if s['fault'] is not True]
    for m in MIDS: groups[m] = [s for s in truth if s['mid'] == m]
    for g, ss in groups.items():
        a = sum((s['piece'], s['t']) in seen for s in ss); w = sum((s['piece'], s['t']) in wrong for s in ss)
        L.append(f'| {g} | {len(ss)} | {pct(a, len(ss))} | {w} |')
    wide = sum(1 for (pid, ct), t in seen.items() if not OLD[0] <= t - ct <= OLD[1])
    L.append(f'Seen only because of the wider range (the toss outside contact - 1.5 s .. + 0.3 s): {wide}.')
    r = sum(f[3] for f in false)
    L += ['', f'False finds: {len(false)} in {sum(p["w1"] - p["w0"] for p in pieces.values()) / 60:.1f} min (during a rally {r}, between points {len(false) - r}; near {sum(f[2] for f in false)}, far {sum(not f[2] for f in false)}).', '']
    return L


if __name__ == '__main__':
    srcs = [('baseline', 'baseline')]
    for folder, qs in (('a2', ('1',)), ('b', ('2', '4'))):
        for q in qs:
            for d in ('4', '10'):
                srcs.append((f'{q}/s + {d}/s', (folder, q, d, 'all')))
                srcs.append((f'{q}/s + {d}/s, first toss only', (folder, q, d, 'first')))
    R = {}
    L = ['# Picture test: the counts (score.py)', '', f'Truth: {len(truth)} serves in {len(pieces)} windows.', '']
    for name, src in srcs:
        t = tosses_of(src)
        if t is None: continue
        R[name] = score(t)
        L += table(name, R[name])
    APP = '1/s + 4/s, first toss only'   # the app of today: the first toss of each group (manager, 2026-12-25)
    if 'baseline' in R and APP in R:
        base, app = len(R['baseline'][0]), len(R[APP][0])
        L += ['## The part of the distance that each variant closes: (variant - app) / (baseline - app)', '',
              f'Baseline {base}, app of today (1/s + 4/s, first toss only) {app}: distance {base - app} serves.', '', '| variant | seen | closes |', '|---|---|---|']
        for name, r in R.items():
            if name in ('baseline', APP): continue
            v = len(r[0])
            L.append(f'| {name} | {v} | {v - app} of {base - app}' + (f' ({100 * (v - app) / (base - app):.0f} %)' if base != app else '') + ' |')
        L.append('')
        only_b = [k for k in R['baseline'][0] if k not in R[APP][0]]
        only_a = [k for k in R[APP][0] if k not in R['baseline'][0]]
        none = [(s['piece'], s['t']) for s in truth if all((s['piece'], s['t']) not in r[0] for n, r in R.items())]
        L += [f'Only the baseline sees: {len(only_b)}; only the app: {len(only_a)}; no source sees: {len(none)}.', '']
        json.dump(dict(only_base=only_b, only_app=only_a, none=none), open(f'{B}/score_sets.json', 'w'), indent=0)
    # exploration: the start limit ON (version 5); the main result above stays ON 0.7
    L += ['## Exploration: the start limit ON of the toss (not the main result)', '',
          'The main result uses ON 0.7. With a fixed limit, the baseline is "the same rule on all pictures", not "the best that is possible".',
          'Seen = serves seen (right end); false = false finds.', '', '| source | ' + ' | '.join(f'ON {o}: seen / false' for o in ONS) + ' |', '|---|' + '---|' * len(ONS)]
    EX = {}
    for name, src in srcs:
        row = []
        for o in ONS:
            t = tosses_of(src, o)
            if t is None: row.append('-'); continue
            r = score(t); EX[(name, o)] = (len(r[0]), len(r[2])); row.append(f'{len(r[0])} / {len(r[2])}')
        if any(x != '-' for x in row): L.append(f'| {name} | ' + ' | '.join(row) + ' |')
    bad = [n for n, r in R.items() if (n, '0.7') in EX and EX[(n, '0.7')] != (len(r[0]), len(r[2]))]
    L += ['', 'Check: the ON 0.7 column is equal to the main count: ' + ('yes' if not bad else 'NO for ' + ', '.join(bad)) + '.', '']
    open(f'{B}/score.md', 'w', encoding='utf-8').write('\n'.join(L) + '\n')
    json.dump({n: dict(seen=[list(k) + [v] for k, v in r[0].items()], wrong=[list(k) + [v] for k, v in r[1].items()], false=r[2]) for n, r in R.items()},
              open(f'{B}/score.json', 'w'), indent=0)
    print('\n'.join(L))
