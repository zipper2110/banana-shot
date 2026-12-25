"""Part B addition: why the app loses the serves of the cost table (wristUp at the keyframes and in the dense read)."""
import json, math, sys
sys.path.insert(0, 'D:/bananashot-lab/ws/s5/a_base')
B = 'D:/bananashot-lab/ws/s5/a_base'
W = json.load(open(f'{B}/wrist.json')); FM = {f['id']: f for f in json.load(open(f'{B}/frags.json'))['frags']}
def up(p):
    if not p: return math.nan
    k = p[5:]; c = lambda i: k[3*i+2]; x = lambda i: k[3*i]; y = lambda i: k[3*i+1]
    if min(c(5), c(6), c(11), c(12)) < 0.3 or max(c(9), c(10)) < 0.3: return math.nan
    torso = math.hypot((x(5)+x(6))/2-(x(11)+x(12))/2, (y(5)+y(6))/2-(y(11)+y(12))/2) + 1e-3
    return ((y(5)+y(6))/2 - min(y(i) for i in (9, 10) if c(i) > 0.3)) / torso
def mx(v): v = [x for x in v if not math.isnan(x)]; return max(v) if v else math.nan
def f2(x): return '-' if math.isnan(x) else f'{x:.2f}'
print('| fragment | end | step | app keyframes: max up | baseline keyframes: max up | baseline all pictures: max up | app dense: pictures >= 0.7 | baseline same pictures: >= 0.7 | app dense max | baseline same max |')
print('|---|---|---|---|---|---|---|---|---|---|')
for r in W:
    if 'step' not in r: continue
    d = json.load(open(f'{B}/out/{r["id"]}.json')); rp = json.load(open(f'{B}/out/{r["id"]}_replay.json'))
    near = r['near']; t0 = r['toss']
    people = {round(p[0], 3): p for p in d['baseline']['people']}
    srv = {}
    for t, key, nb, fb in rp['players']:
        b = nb if near else fb
        if b:
            for p in people[round(t, 3)][2]:
                if all(abs(p[i]-b[i]) < 0.5 for i in range(4)): srv[round(t, 3)] = (key, p)
    kpics = [p for p in d['plans']['app']['pics'] if t0 - 4 <= p[0] <= t0 + 1]
    app_k = mx([up(p[4] if near else p[5]) for p in kpics])
    base_k = mx([up(v[1]) for t, v in srv.items() if v[0] and t0 - 4 <= t <= t0 + 1])
    base_a = mx([up(v[1]) for t, v in srv.items() if t0 - 4 <= t <= t0 + 1])
    dn = [(t, (pn if near else pf)) for t, pn, pf in d['app']['dense'] if t0 - 1.5 <= t <= t0 + 1]
    au = [up(p) for t, p in dn]; bu = [up(srv.get(round(t, 3), (0, None))[1]) for t, p in dn]
    print(f'| {r["id"]} | {"near" if near else "far"} | {r["step"]} | {f2(app_k)} | {f2(base_k)} | {f2(base_a)} | {sum(x >= 0.7 for x in au if not math.isnan(x))} of {len(au)} | {sum(x >= 0.7 for x in bu if not math.isnan(x))} | {f2(mx(au))} | {f2(mx(bu))} |')
