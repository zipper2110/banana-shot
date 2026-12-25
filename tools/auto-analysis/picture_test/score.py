"""Picture test (plan version 3): the counts. Truth = truth.json (the user's serve labels in the label windows).
Sources: the baseline (base10/<id>_toss.json; base0 for the spans of A3) and the lab variants (a2/, b/: <id>.json).
Seen: a toss of the right end with contact - 2.0 s <= toss <= contact + 1.0 s; one toss for each serve (the toss nearest
to contact - 0.63 s first). Seen, wrong end: a toss of the other end in the same limits, no right-end toss. False find: a
toss that no serve takes, with toss + 0.63 s in the window (all tosses of the run, also in the run-up, can take a serve); rally = inside a point mark, else between points.
Version 6 (2026-12-25, the review of the manager): each source as a curve over the start limit ON (0.40 to 0.90, step
0.02; the ON 0.70 point must be equal to the main count): serves seen (all, near, far, each match) and false finds.
Main table (a): each source at ON 0.70. Main table (b): each source at an equal number of false finds: the most seen
serves at an ON with at most the false finds of the app copy at ON 0.70; the distance closed from (b). New and lost
serves of each variant against the app copy, for each match. The ON of (b) is chosen for each source on these 4 matches:
it is a comparison at equal false finds, not a setting for the app. All sources have the values for all their
pictures: the baseline for each picture of the window, the variants for each close-look picture (the quick-look groups
do not depend on ON).
Usage: score.py  (writes score.md and score.json)"""
import json, math, os, collections, glob
B = 'D:/bananashot-lab/ws/s5/a_pics'
S4 = json.load(open('D:/bananashot-lab/ws/s4/serve/serve_truth.json'))['matches']
LO, HI, LAG = -2.0, 1.0, 0.63   # the user, 2026-12-25 (before any result); version 3 had -1.5 .. +0.3
OLD = (-1.5, 0.3)
MIDS = ('m1015', 'm1020', 'm1021', 'm1030')
ONS = [f'{x / 100:.2f}' for x in range(40, 91, 2)]
CURVE = ('0.40', '0.50', '0.60', '0.70', '0.80', '0.90')   # the rows of the curve tables
APP = '1/s + 4/s, first toss only'   # the app copy: the missed-point search of the app (deep search), on whole windows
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


def counts(seen):
    """Seen serves: all, near, far, each match."""
    c = collections.Counter()
    for s in truth:
        if (s['piece'], s['t']) in seen:
            c['all'] += 1; c[s['end']] += 1; c[s['mid']] += 1
    return c


def version6(srcs, R):
    """The curves, the table at equal false finds, the new and lost serves (version 6)."""
    L = ['## The sources as curves over the start limit ON (version 6)', '',
         'The app copy = 1/s + 4/s, first toss only: the missed-point search of the app (the deep search), on whole windows.',
         'The real app reads the serves of the found rows in the serve step, and runs this search only in the gaps.',
         'With a fixed ON, the baseline is "the same rule on all pictures", not "the best that is possible".', '']
    C = {}
    for name, src in srcs:
        for o in ONS:
            t = tosses_of(src, o)
            if t is None: continue
            r = score(t); C[(name, o)] = (r, counts(r[0]))
    names = [n for n, _ in srcs if (n, '0.70') in C]
    bad = [n for n in names if n in R and (len(C[(n, '0.70')][0][0]), len(C[(n, '0.70')][0][2])) != (len(R[n][0]), len(R[n][2]))]
    L += ['Check: the ON 0.70 point is equal to the main count: ' + ('yes' if not bad else 'NO for ' + ', '.join(bad)) + '.', '']
    hdr = '| ON | seen | near | far | ' + ' | '.join(MIDS) + ' | false |'
    nn = sum(s['end'] == 'near' for s in truth)
    tot = '| serves | ' + f'{len(truth)} | {nn} | {len(truth) - nn} | ' + ' | '.join(str(sum(s['mid'] == m for s in truth)) for m in MIDS) + ' | |'
    for n in names:
        L += [f'### {n}', '', hdr, '|' + '---|' * (5 + len(MIDS)), tot]
        for o in CURVE:
            if (n, o) not in C: continue
            r, c = C[(n, o)]
            L.append(f'| {o} | {c["all"]} | {c["near"]} | {c["far"]} | ' + ' | '.join(str(c[m]) for m in MIDS) + f' | {len(r[2])} |')
        L.append('')
    if (APP, '0.70') not in C: return L
    T = len(C[(APP, '0.70')][0][2])
    pick = {}
    for n in names:
        ok = [(len(C[(n, o)][0][0]), -abs(float(o) - 0.70), o) for o in ONS if (n, o) in C and len(C[(n, o)][0][2]) <= T]   # a tie: the ON nearest 0.70
        if ok: pick[n] = max(ok)[2]
    L += [f'## (b) At an equal number of false finds: at most {T} (the app copy at ON 0.70)', '',
          'For each source the ON of the grid with the most seen serves and at most this many false finds (a tie: the ON nearest 0.70).', '',
          '| source | ON | seen | near | far | false |', '|---|---|---|---|---|---|']
    for n in names:
        if n not in pick: L.append(f'| {n} | none of the grid | | | | |'); continue
        o = pick[n]; r, c = C[(n, o)]
        L.append(f'| {n} | {o}' + (' (grid end)' if o in (ONS[0], ONS[-1]) else '') + f' | {c["all"]} | {c["near"]} | {c["far"]} | {len(r[2])} |')
    L.append('')
    if 'baseline' in pick and APP in pick:
        base, app = len(C[('baseline', pick['baseline'])][0][0]), len(C[(APP, pick[APP])][0][0])
        L += [f'Distance at equal false finds: baseline {base} - app copy {app} = {base - app} serves.' + ('' if base > app else
              ' The baseline is not above the app copy: "the part of the distance" has no meaning here; the table gives the difference only.'), '',
              '| variant | seen | closes |', '|---|---|---|']
        for n in names:
            if n in ('baseline', APP) or n not in pick: continue
            v = len(C[(n, pick[n])][0][0])
            L.append(f'| {n} | {v} | {v - app} of {base - app}' + (f' ({100 * (v - app) / (base - app):.0f} %)' if base > app else '') + ' |')
        L.append('')
    # new and lost serves against the app copy, for each match: (a) at ON 0.70, (b) at the ON of (b)
    for label, on_of in (('(a) at ON 0.70', lambda n: '0.70'), ('(b) at equal false finds', lambda n: pick.get(n))):
        if on_of(APP) is None: continue
        A = set(C[(APP, on_of(APP))][0][0])
        L += [f'## New and lost serves against the app copy, {label}', '', '| source | ' + ' | '.join(f'{m} new / lost' for m in MIDS) + ' | all new / lost |',
              '|---|' + '---|' * (len(MIDS) + 1)]
        for n in names:
            if n == APP or on_of(n) is None: continue
            V = set(C[(n, on_of(n))][0][0])
            mid = {p: pieces[p]['mid'] for p in pieces}
            cells = [f'{sum(mid[k[0]] == m for k in V - A)} / {sum(mid[k[0]] == m for k in A - V)}' for m in MIDS]
            L.append(f'| {n} | ' + ' | '.join(cells) + f' | {len(V - A)} / {len(A - V)} |')
        L.append('')
    # the chance level: a random toss at the false-find rate of a source, in a 3 s range of the right end
    secs = sum(p['w1'] - p['w0'] for p in pieces.values())
    L += ['## Chance level', '', 'A second arm raise at one serve is a false find. A random toss at the false-find rate of a source falls into the',
          '3 s range of a serve with p = rate x 3 s; it has the right end in about half of the cases.', '']
    for n in names:
        f = len(C[(n, '0.70')][0][2]); p = f / secs * (LO * -1 + HI)
        L.append(f'- {n}, ON 0.70: {f} false finds in {secs / 60:.1f} min: about {len(truth) * p / 2:.1f} of {len(truth)} serves "seen" by chance.')
    L.append('')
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
    if 'baseline' in R and APP in R:
        base, app = len(R['baseline'][0]), len(R[APP][0])
        L += ['## The part of the distance that each variant closes: (variant - app) / (baseline - app)', '',
              f'Baseline {base}, app copy (1/s + 4/s, first toss only) {app}: distance {base - app} serves.', '', '| variant | seen | closes |', '|---|---|---|']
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
    L += version6(srcs, R)
    open(f'{B}/score.md', 'w', encoding='utf-8').write('\n'.join(L) + '\n')
    json.dump({n: dict(seen=[list(k) + [v] for k, v in r[0].items()], wrong=[list(k) + [v] for k, v in r[1].items()], false=r[2]) for n, r in R.items()},
              open(f'{B}/score.json', 'w'), indent=0)
    print('\n'.join(L))
