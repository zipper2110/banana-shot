"""Picture test step A3: the baseline on each frame near (a) each serve that the baseline misses at 10/s with ON 0.50
(version 6; at most 40, a random choice with seed 20261225 when more) and (b) 20 serves that it sees at ON 0.70 (random,
seed 20261225); at most 60 spans. The score gives ON 0.50 and ON 0.70: contact - 3.0 s .. + 1.5 s (covers the seen range contact - 2.0 s .. + 1.0 s, 2026-12-25).
a3.py jobs  -> jobs_a3_<m>.json;  a3.py score -> a3_0.50.md, a3_0.70.md"""
import json, random, sys, os, collections
sys.path.insert(0, 'D:/bananashot-lab/ws/s5/a_pics')
import score as S
B = S.B
if sys.argv[1] == 'jobs':
    seen, wrong, false = S.score(S.tosses_of('baseline'))
    seen5 = S.score(S.tosses_of('baseline', '0.50'))[0]
    miss = [s for s in S.truth if (s['piece'], s['t']) not in seen5]
    if len(miss) > 40: miss = random.Random(20261225).sample(miss, 40)
    hit = sorted([s for s in S.truth if (s['piece'], s['t']) in seen], key=lambda s: (s['mid'], s['t']))
    sample = random.Random(20261225).sample(hit, min(20, len(hit)))
    for m in S.MIDS:
        ps = [dict(id=f's-{m}-{s["t"]:.3f}', t0=round(s['t'] - 3.0, 3), t1=round(s['t'] + 1.5, 3), t=s['t'], end=s['end'],
                   group='missed at 10/s, ON 0.50' if s in miss else 'seen at 10/s, ON 0.70') for s in miss + sample if s['mid'] == m]
        json.dump(dict(video=json.load(open(f'{B}/jobs_{m}.json'))['video'], pieces=ps), open(f'{B}/jobs_a3_{m}.json', 'w'), indent=1)
    print('A3 spans: missed', len(miss), 'sample', len(sample))
else:
  for on in ('0.50', '0.70'):
    L = [f'# A3: the baseline on each frame near the serves, ON {on}', '', '| group | spans | seen on each frame | seen, wrong end |', '|---|---|---|---|']
    c = collections.Counter()
    rows = []
    for m in S.MIDS:
        for p in json.load(open(f'{B}/jobs_a3_{m}.json'))['pieces']:
            f = f'{B}/base0/{p["id"]}_toss.json'
            if not os.path.exists(f): continue
            ts = [(t, n) for t, n, s in json.load(open(f))['tossesOn'][on] if S.LO <= t - p['t'] <= S.HI]
            ok = any(n == (p['end'] == 'near') for t, n in ts); wr = not ok and bool(ts)
            c[(p['group'], 'n')] += 1; c[(p['group'], 'seen')] += ok; c[(p['group'], 'wrong')] += wr
            rows.append((p['id'], p['end'], p['group'], ok, wr))
    for g in ('missed at 10/s, ON 0.50', 'seen at 10/s, ON 0.70'):
        L.append(f'| {g} | {c[(g, "n")]} | {c[(g, "seen")]} | {c[(g, "wrong")]} |')
    L += ['', '| span | end | group | seen | wrong end |', '|---|---|---|---|---|'] + [f'| {a} | {b} | {g} | {o} | {w} |' for a, b, g, o, w in rows]
    open(f'{B}/a3_{on}.md', 'w', encoding='utf-8').write('\n'.join(L) + '\n')
    print('\n'.join(L[:6]))
