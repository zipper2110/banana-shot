"""Picture test version 5 smoke: the positive control (the baseline at 10/s on w-m1015-08, 5 labeled serves, near and
far: the tosses must be at the serves), the repeat of w-m1015-01 (the same as version 4, ref_v4/), and the pics of
w-m1015-01 (the same as smoke_pics4, with the new ON fields). Use: smoke5.py control|repeat|pics"""
import json, sys
sys.path.insert(0, r'D:\bananashot-lab\ws\s5\a_pics'); import run
B = run.B
j = json.load(open(B + r'\jobs_m1015.json')); j['pieces'] = [p for p in j['pieces'] if p['id'] == 'w-m1015-08']
json.dump(j, open(B + r'\jobs_control.json', 'w'))
steps = {'control': [('base', run.N, B + r'\jobs_control.json', B + r'\control', '10'), ('basetoss', B + r'\jobs_control.json', B + r'\control')],
         'repeat': [('base', run.N, B + r'\jobs_smoke.json', B + r'\base10', '10'), ('basetoss', B + r'\jobs_smoke.json', B + r'\base10')],
         'pics': [('pics', run.N, B + r'\jobs_smoke.json', B + r'\smoke_pics5', '1,2,4', 'read2')]}[sys.argv[1]]
for s in steps:
    rc = run.java('DeepPictureLabMain', *s, log=B + r'\smoke5.log')
    print(s[0], 'rc', rc, flush=True)
    if rc: sys.exit(rc)
