"""S5 deep search baseline, part A: the tracker log of all app gaps (DeepBaselineLabMain track: track_<mid>.json).
Light (reads JSON). Writes partA.md. Rules (user and manager, 24 Dec):
- a picture = a keyframe of the trigger pass; its second = the seconds since the last search, rounded (second 0 = the
  picture of the search, the reference). These videos have keyframes 0.9998 s apart, so a planned range has the
  pictures of seconds 0 to 6 and the next search at 7 s (= second 0 of the next range); an early range has 0 to 3.
- the confidence of a player = the score of its crop pose (RoughPose.Person.score);
- a range = from one search to the next search in the same gap. It STARTS with a planned search (the gap start or the
  6 s search) or with an early search (after a missing or lost player). It ENDS with the planned search, an early
  search, or the gap end.
- main table: when an early search stops the following, the remaining seconds of the range up to second 6 count as
  confidence 0 for the player that was lost (named in the reason of that search); the other player is left out for
  those seconds; a range that the gap end stops is left out after its last picture; a player that the starting search
  did not find is out of the table for that range (counted apart). The low picture keeps its real value.
- second table: only the full ranges (ended by the planned search), no zeros."""
import json, sys, math, collections
B = 'D:/bananashot-lab/ws/s5/a_base'
LOST = 0.3
LAST = 6                      # the last second of a full range (the search comes at 7 s)
SIDES = (('near', 4), ('far', 5))


def pct(v, q):
    if not v: return None
    s = sorted(v); k = (len(s) - 1) * q / 100; f = math.floor(k); c = min(f + 1, len(s) - 1)
    return s[f] + (s[c] - s[f]) * (k - f)


def sec(p): return int(math.floor(p[1] + 0.5))


def f2(x): return '-' if x is None else f'{x:.2f}'


def ranges_of(T):
    """All ranges of a track file: dict(start kind, end kind, end reason, the search, the next search, pictures)."""
    out = []
    for gi, g in enumerate(T['gaps']):
        pics, S = g['pics'], g['searches']
        for i, s in enumerate(S):
            nxt = S[i + 1] if i + 1 < len(S) else None
            inr = [p for p in pics if p[0] >= s['t'] - 1e-9 and (nxt is None or p[0] < nxt['t'] - 1e-9)]
            start = 'planned' if s['reason'] in ('start', 'track') else 'early'
            end = 'gap end' if nxt is None else ('planned' if nxt['reason'] == 'track' else 'early')
            out.append(dict(gap=gi, i=i, start=start, end=end, reason=(nxt or {}).get('reason', ''), search=s, next=nxt, pics=inr,
                            length=(nxt['t'] - s['t']) if nxt else None))
    return out


def values(r, side, k, zeros=True):
    """{second: [values]} of one player in a range by the rules of the main table (None: the search did not find it)."""
    if not r['search'][side]: return None
    v = collections.defaultdict(list)
    for p in r['pics']:
        if p[k]: v[sec(p)].append(p[k][4])
    if zeros and r['end'] == 'early' and f'{side}:lost' in r['reason']:
        last = max((sec(p) for p in r['pics']), default=-1)
        for s in range(last + 1, LAST + 1): v[s].append(0.0)
    return v


def table(R, zeros, title):
    L = [f'### {title}', '',
         '| s | near pictures | near zeros | near P10 | near median | near P90 | far pictures | far zeros | far P10 | far median | far P90 |',
         '|---|---|---|---|---|---|---|---|---|---|---|']
    acc = {side: collections.defaultdict(list) for side, _ in SIDES}
    out = {side: 0 for side, _ in SIDES}
    for r in R:
        for side, k in SIDES:
            v = values(r, side, k, zeros)
            if v is None: out[side] += 1; continue
            for s, x in v.items(): acc[side][s] += x
    for s in range(0, LAST + 1):
        cells = []
        for side, _ in SIDES:
            v = acc[side][s]; z = sum(1 for x in v if x == 0.0)
            cells += [len(v), f'{100 * z / len(v):.0f} %' if v else '-', f2(pct(v, 10)), f2(pct(v, 50)), f2(pct(v, 90))]
        L.append(f'| {s} | ' + ' | '.join(str(c) for c in cells) + ' |')
    L += ['', f"Ranges: {len(R)}. Left out because the starting search did not find the player: near {out['near']}, far {out['far']} ranges."]
    L.append('With more than 10 % zeros in a second, its P10 is 0 and says nothing more.' if zeros else '')
    return L + ['']


def report(R, title):
    L = [f'## {title}', '']
    pics = sum(len(r['pics']) for r in R)
    L += [f'Pictures: {pics}; searches: {len(R)}.', '']
    # 1. confidence for each second
    L += table(R, True, 'Confidence for each second since the search (main table: the zeros of the rule)')
    L += table([r for r in R if r['end'] == 'planned'], False, 'Only the full ranges (ended by the planned search), no zeros')
    # 2. the planned ranges that an early search cuts short (by how the range ends)
    planned = [r for r in R if r['end'] == 'planned']; early = [r for r in R if r['end'] == 'early']; gapend = [r for r in R if r['end'] == 'gap end']
    L += ['### Ranges cut short by an early search', '',
          f"Ranges: {len(R)} = ended by the planned search {len(planned)}, by an early search {len(early)}, by the gap end {len(gapend)} (not counted).",
          f"Share of the planned ranges that an early search cuts short: {len(early)} of {len(early) + len(planned)} = {100 * len(early) / max(1, len(early) + len(planned)):.1f} %.",
          '', '| reason of the early search | 3 s | 4 s | 5 s | 6 s | 7 s | other | all |', '|---|---|---|---|---|---|---|---|']
    byr = collections.defaultdict(collections.Counter)
    for r in early: byr[r['reason']][int(round(r['length']))] += 1
    for reason, c in sorted(byr.items(), key=lambda kv: -sum(kv[1].values())):
        L.append(f"| {reason} | {c[3]} | {c[4]} | {c[5]} | {c[6]} | {c[7]} | {sum(v for k, v in c.items() if k not in (3, 4, 5, 6, 7))} | {sum(c.values())} |")
    lp = collections.Counter(int(round(r['length'])) for r in planned)
    L += ['', 'Length of the ranges that the planned search ends: ' + ', '.join(f'{k} s {v}' for k, v in sorted(lp.items())), '']
    L += ['| range ends with | ranges | 1 or more values under 0.3: near | far | either |', '|---|---|---|---|---|']
    for name, rs in (('the planned search', planned), ('an early search', early), ('the gap end', gapend)):
        ln = sum(any(p[4] and p[4][4] < LOST for p in r['pics']) for r in rs); lf = sum(any(p[5] and p[5][4] < LOST for p in r['pics']) for r in rs)
        le = sum(any((p[4] and p[4][4] < LOST) or (p[5] and p[5][4] < LOST) for p in r['pics']) for r in rs)
        L.append(f'| {name} | {len(rs)} | {ln} ({100 * ln / max(1, len(rs)):.0f} %) | {lf} ({100 * lf / max(1, len(rs)):.0f} %) | {le} ({100 * le / max(1, len(rs)):.0f} %) |')
    L.append('')
    for side, k in SIDES:
        n = b = 0
        for r in R:
            v = [p[k][4] if p[k] else None for p in r['pics']]
            for j, x in enumerate(v):
                if x is not None and x < LOST:
                    n += 1
                    if any(y is not None and y >= LOST for y in v[j + 1:]): b += 1
        nv = sum(1 for r in R for p in r['pics'] if not p[k]); allp = sum(len(r['pics']) for r in R)
        L.append(f'- {side}: {n} values under 0.3; {b} ({100 * b / max(1, n):.0f} %) come back to 0.3 or more before the next search. '
                 f'Pictures with no value (no box): {nv} of {allp} ({100 * nv / max(1, allp):.0f} %).')
    L.append('')
    # 3. the ranges grouped by the search that starts them
    L += ['### Ranges by the search that starts them', '',
          '| start | player | ranges | the search did not find the player | 1 or more values under 0.3 (of the found) |', '|---|---|---|---|---|']
    for start in ('planned', 'early'):
        G = [r for r in R if r['start'] == start]
        for side, k in SIDES:
            found = [r for r in G if r['search'][side]]
            low = sum(any(p[k] and p[k][4] < LOST for p in r['pics']) for r in found)
            L.append(f"| {start} | {side} | {len(G)} | {len(G) - len(found)} ({100 * (len(G) - len(found)) / max(1, len(G)):.0f} %) | "
                     f"{low} ({100 * low / max(1, len(found)):.0f} %) |")
    L.append('')
    for start in ('planned', 'early'):
        L += table([r for r in R if r['start'] == start], True, f'Confidence for each second, ranges that start with {'a planned' if start == 'planned' else 'an early'} search (zeros of the rule)')
    # 4. does the early search repair the loss?
    L += ['### Does the early search get the player back?', '',
          'For each early search and each player named in its reason: the player found again by the search (yes / no); back = found',
          'and a crop score of 0.3 or more at the search picture. Before = the score in the last picture before the search ("none":',
          'no box); after = the score at the search picture.', '',
          '| reason of the player | player | early searches | found again | back | before: median | after: median (of the found) |', '|---|---|---|---|---|---|---|']
    ev = []
    by_gap = collections.defaultdict(list)
    for r in R: by_gap[(r['mid'], r['gap'])].append(r)
    for key, rs in by_gap.items():
        for j, r in enumerate(rs):
            if r['end'] != 'early': continue
            n = rs[j + 1] if j + 1 < len(rs) else None
            for part in r['reason'].split('+'):
                side, why = part.split(':')
                k = 4 if side == 'near' else 5
                before = r['pics'][-1][k][4] if r['pics'] and r['pics'][-1][k] else None
                first = n['pics'][0] if n and n['pics'] else None
                after = first[k][4] if first and first[k] else None
                found = bool(r['next'][side])
                ev.append(dict(key=key, j=j, side=side, why=why, found=found, back=found and after is not None and after >= LOST, before=before, after=after))
    for why in ('missing', 'lost'):
        for side, _ in SIDES:
            E = [e for e in ev if e['why'] == why and e['side'] == side]
            if not E: continue
            L.append(f"| {why} | {side} | {len(E)} | {sum(e['found'] for e in E)} | {sum(e['back'] for e in E)} | "
                     f"{f2(pct([e['before'] for e in E if e['before'] is not None], 50))} | {f2(pct([e['after'] for e in E if e['after'] is not None], 50))} |")
    # chains: early searches in a row for the same player until the player is back
    chains = collections.Counter(); open_end = collections.Counter()
    for side, _ in SIDES:
        E = sorted([e for e in ev if e['side'] == side], key=lambda e: (e['key'], e['j']))
        cur = None
        for e in E:
            if cur and cur['key'] == e['key'] and cur['j'] == e['j'] - 1 and not cur['back']: cur = dict(e, n=cur['n'] + 1)
            else:
                if cur and not cur['back']: open_end[(side, cur['n'])] += 1
                cur = dict(e, n=1)
            if e['back']: chains[(side, cur['n'])] += 1
        if cur and not cur['back']: open_end[(side, cur['n'])] += 1
    L += ['', 'Early searches in a row for the same player until it is back (a run that ends with no return: at the gap end or',
          'after a planned search):', '']
    for side, _ in SIDES:
        L.append(f"- {side}: back after " + ', '.join(f"{n} search{'es' if n > 1 else ''}: {c}" for (s, n), c in sorted(chains.items()) if s == side)
                 + '; not back: ' + ', '.join(f"after {n}: {c}" for (s, n), c in sorted(open_end.items()) if s == side))
    return '\n'.join(L) + '\n'


def load(mids, src):
    R = []
    for m in mids:
        for r in ranges_of(json.load(open(f'{B}/' + src.format(m)))): R.append(dict(r, mid=m))
    return R


if __name__ == '__main__':
    mids = sys.argv[1:] or ['m1220', 'm1116']
    src, out = 'track_{}.json', f'{B}/partA.md'
    if mids == ['smoke']: mids, src, out = ['m1220'], 'smoke_check.json', f'{B}/partA_smoke.md'
    parts = [report(load([m], src), m) for m in mids]
    if len(mids) > 1: parts.append(report(load(mids, src), 'both matches'))
    text = '# Part A: the tracker of the deep search on all app gaps\n\n' + __doc__.split('Rules', 1)[1].split('\n', 1)[1] + '\n' + '\n'.join(parts)
    open(out, 'w', encoding='utf-8').write(text)
    print(text)
