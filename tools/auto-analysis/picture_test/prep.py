"""Picture test (plan version 3): the jobs. Label windows of m1015, m1020, m1021, m1030 (3 s run-up, 1 s after) and the
20 missed-point pieces of part B (the part B gap) for the check."""
import json, collections
S4 = 'D:/bananashot-lab/ws/s4/serve/serve_truth.json'
A = 'D:/bananashot-lab/ws/s5/a_base'
B = 'D:/bananashot-lab/ws/s5/a_pics'
VIDEO = {'m1015': 'D:/PXL_20261015_1_Vika.mp4', 'm1020': 'D:/PXL_20261020_1_Iliya.mp4', 'm1021': 'D:/PXL_20261021_1_Stas.mp4',
         'm1030': 'D:/PXL_20261030_1_Edvard.mp4'}
RUNUP, AFTER = 3.0, 1.0
T = json.load(open(S4))['matches']
truth = []
for m, v in VIDEO.items():
    W = T[m]['labelWindowsMerged']
    pieces = [dict(id=f'w-{m}-{i + 1:02d}', t0=round(a - RUNUP, 3), t1=round(b + AFTER, 3), w0=a, w1=b) for i, (a, b) in enumerate(W)]
    json.dump(dict(video=v, pieces=pieces), open(f'{B}/jobs_{m}.json', 'w'), indent=1)
    for s in T[m]['labelServes']:
        w = [p for p in pieces if p['w0'] <= s['t'] <= p['w1']]
        if w: truth.append(dict(mid=m, piece=w[0]['id'], t=s['t'], end=s['end'], fault=s['fault'], second=s['second']))
json.dump(truth, open(f'{B}/truth.json', 'w'), indent=0)
print('serves', len(truth), collections.Counter(s['end'] for s in truth), 'faults', sum(s['fault'] is True for s in truth))
# the missed-point pieces of part B: the gap of part B
F = [f for f in json.load(open(f'{A}/frags.json'))['frags'] if f['kind'] == 'miss']
by = collections.defaultdict(list)
for f in F:
    d = json.load(open(f'{A}/out/{f["id"]}.json'))
    if d['run']: by[f['mid']].append(dict(id=f['id'], t0=d['run'][0], t1=d['run'][1]))
for m, ps in by.items():
    v = json.load(open(f'{A}/ctx_{m}.json'))['video']
    json.dump(dict(video=v, pieces=ps), open(f'{B}/jobs_miss_{m}.json', 'w'), indent=1)
print('miss pieces', {m: len(p) for m, p in by.items()})
s = sum(p['t1'] - p['t0'] for m in VIDEO for p in json.load(open(f'{B}/jobs_{m}.json'))['pieces'])
print('window s with run-up', round(s))
