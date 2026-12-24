"""S5 deep search baseline, part A: the tracker log of all app gaps (DeepBaselineLabMain track: track_<mid>.json).
Light (reads JSON). Writes partA.md and partA.json.
Definitions:
- a picture = a keyframe of the trigger pass; "since" = seconds since the last search (rounded to whole seconds);
- the confidence of a player = the score of its crop pose (RoughPose.Person.score, the mean keypoint score); a player
  that the last search did not find has no value ("no value");
- a range = from one search to the next search in the same gap. It ends: "planned" (the next search is the 6 s
  search), "early" (a search after a missing or lost player, with the reason and the whole seconds of the range), or
  "gap end" (the gap ends first; not an early search)."""
import json, sys, math, collections, statistics
B = 'D:/bananashot-lab/ws/s5/a_base'
LOST = 0.3


def pct(v, q):
    """The q-th percentile (linear, as numpy's default)."""
    if not v: return None
    s = sorted(v); k = (len(s) - 1) * q / 100; f = math.floor(k); c = min(f + 1, len(s) - 1)
    return s[f] + (s[c] - s[f]) * (k - f)


def stats(v):
    return dict(n=len(v), p2=pct(v, 2), p10=pct(v, 10), median=pct(v, 50), p90=pct(v, 90), p98=pct(v, 98),
                mean=(sum(v) / len(v)) if v else None)


def analyse(mids, src='track_{}.json'):
    conf = {s: collections.defaultdict(list) for s in ('near', 'far')}
    novalue = {s: collections.Counter() for s in ('near', 'far')}
    ranges = []           # (mid, kind, reason, length s, low: {near: bool, far: bool}, back: {...})
    low_vals = {s: [0, 0] for s in ('near', 'far')}   # [low values, low values that come back with no search]
    pictures = 0
    for m in mids:
        T = json.load(open(f'{B}/' + src.format(m)))
        for g in T['gaps']:
            pics, S = g['pics'], g['searches']
            st = [s['t'] for s in S]
            for i, s in enumerate(S):
                end = st[i + 1] if i + 1 < len(S) else None
                inr = [p for p in pics if p[0] >= s['t'] - 1e-9 and (end is None or p[0] < end - 1e-9)]
                if end is None: kind, reason = 'gap end', ''
                elif S[i + 1]['reason'] == 'track': kind, reason = 'planned', 'track'
                else: kind, reason = 'early', S[i + 1]['reason']
                low, back = {}, {}
                for k, side in ((4, 'near'), (5, 'far')):
                    v = [p[k][4] if p[k] else None for p in inr]
                    low[side] = any(x is not None and x < LOST for x in v)
                    for j, x in enumerate(v):
                        if x is not None and x < LOST:
                            low_vals[side][0] += 1
                            if any(y is not None and y >= LOST for y in v[j + 1:]): low_vals[side][1] += 1
                    back[side] = None
                ranges.append(dict(mid=m, kind=kind, reason=reason, length=(end - s['t']) if end else (inr[-1][0] - s['t'] if inr else 0.0), low=low))
            for p in pics:
                pictures += 1
                sec = int(math.floor(p[1] + 0.5))
                for k, side in ((4, 'near'), (5, 'far')):
                    if p[k]: conf[side][sec].append(p[k][4])
                    else: novalue[side][sec] += 1
    return dict(conf=conf, novalue=novalue, ranges=ranges, low_vals=low_vals, pictures=pictures)


def report(a, title):
    L = [f'## {title}', '', f"Pictures: {a['pictures']}.", '']
    for side in ('near', 'far'):
        L += [f'Confidence of the {side} player by seconds since the search (P2 = the value that 98 % of the pictures reach):', '',
              '| s | pictures | no value | P2 | P10 | median | P90 | P98 | mean | under 0.3 |', '|---|---|---|---|---|---|---|---|---|---|']
        for sec in sorted(set(a['conf'][side]) | set(a['novalue'][side])):
            v = a['conf'][side][sec]; s = stats(v)
            f = lambda x: '-' if x is None else f'{x:.2f}'
            L.append(f"| {sec} | {len(v) + a['novalue'][side][sec]} | {a['novalue'][side][sec]} | {f(s['p2'])} | {f(s['p10'])} | {f(s['median'])} | {f(s['p90'])} | "
                     f"{f(s['p98'])} | {f(s['mean'])} | {sum(x < LOST for x in v)} |")
        L.append('')
    R = a['ranges']
    planned = [r for r in R if r['kind'] == 'planned']; early = [r for r in R if r['kind'] == 'early']; gapend = [r for r in R if r['kind'] == 'gap end']
    L += [f"Ranges: {len(R)} = planned (6 s) {len(planned)}, early {len(early)}, cut by the gap end {len(gapend)} (not counted as early).",
          f"Share of the planned 6 s ranges that an early search cuts short: {len(early)} of {len(early) + len(planned)} = "
          f"{100 * len(early) / max(1, len(early) + len(planned)):.1f} %.", '', '| reason of the early search | 3 s | 4 s | 5 s | other | all |', '|---|---|---|---|---|---|']
    byr = collections.defaultdict(collections.Counter)
    for r in early: byr[r['reason']][int(round(r['length']))] += 1
    for reason, c in sorted(byr.items(), key=lambda kv: -sum(kv[1].values())):
        L.append(f"| {reason} | {c[3]} | {c[4]} | {c[5]} | {sum(v for k, v in c.items() if k not in (3, 4, 5))} | {sum(c.values())} |")
    L += ['', '| ranges | count | with 1 or more confidences under 0.3: near | far | either |', '|---|---|---|---|---|']
    for name, rs in (('planned 6 s', planned), ('early', early), ('gap end', gapend)):
        L.append(f"| {name} | {len(rs)} | {sum(r['low']['near'] for r in rs)} | {sum(r['low']['far'] for r in rs)} | {sum(r['low']['near'] or r['low']['far'] for r in rs)} |")
    for side in ('near', 'far'):
        n, b = a['low_vals'][side]
        L.append(f"\n{side}: {n} values under 0.3; {b} of them come back to 0.3 or more before the next search (no search between).")
    nv = {s: sum(a['novalue'][s].values()) for s in ('near', 'far')}
    L.append(f"\nPictures with no value at all (the search did not find the player): near {nv['near']}, far {nv['far']}.")
    return '\n'.join(L) + '\n'


if __name__ == '__main__':
    mids = sys.argv[1:] or ['m1220', 'm1116']
    src = 'track_{}.json'
    if mids == ['smoke']: mids, src = ['m1220'], 'smoke_check.json'
    out = [report(analyse([m], src), m) for m in mids]
    if len(mids) > 1: out.append(report(analyse(mids, src), 'both matches'))
    text = '# Part A: the tracker of the deep search on all app gaps\n\n' + '\n'.join(out)
    open(f'{B}/partA.md' if src == 'track_{}.json' else f'{B}/partA_smoke.md', 'w', encoding='utf-8').write(text)
    print(text)
