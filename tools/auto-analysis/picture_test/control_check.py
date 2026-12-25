"""The pass limit of the control block (version 6): w-m1015-01 + w-m1015-08 of Vika's match, 6 labeled serves (2 near,
4 far). The baseline (<folder>/base10) and the app copy (<folder>/app, 1/s + 4/s, first toss only) must give the
numbers of the control run of 2026-12-25 (EXPECT: seen, near, far, false finds for each ON). PASS: writes <folder>/PASS,
exit 0. FAIL: prints CONTROL FAIL, exit 1. Use: control_check.py <folder>"""
import sys, os
sys.path.insert(0, r'D:\bananashot-lab\ws\s5\a_pics')
import score as S
D = sys.argv[1]
IDS = ('w-m1015-01', 'w-m1015-08')
EXPECT = {
    'baseline': {'0.50': (6, 2, 4, 3), '0.60': (6, 2, 4, 3), '0.70': (3, 2, 1, 3)},
    'app copy': {'0.50': (5, 2, 3, 1), '0.60': (4, 2, 2, 1), '0.70': (4, 2, 2, 1)},   # the control run of version 6 (plan, 6e)
}
S.pieces = {k: v for k, v in S.pieces.items() if k in IDS}
S.truth = [s for s in S.truth if s['piece'] in IDS]
S.B = D.replace('\\', '/')
srcs = {'baseline': 'baseline', 'app copy': ('app', '1', '4', 'first')}
got, ok = {}, True
for name, src in srcs.items():
    for on in S.ONS:
        t = S.tosses_of(src, on)
        if t is None: print(f'{name}: no data'); sys.exit(1)
        seen, wrong, false = S.score(t)
        c = S.counts(seen)
        got[(name, on)] = (c['all'], c['near'], c['far'], len(false))
    for on, e in EXPECT[name].items():
        g = got[(name, on)]
        print(f'{name} ON {on}: got seen {g[0]} (near {g[1]}, far {g[2]}), false {g[3]}; expected {e}', 'OK' if g == e else 'DIFFERENT')
        ok &= g == e
print('curve:', {f'{n} {o}': v for (n, o), v in got.items() if o in S.CURVE})
if not ok:
    print('CONTROL FAIL'); sys.exit(1)
open(os.path.join(D, 'PASS'), 'w').write('control pass\n'); print('CONTROL PASS')
