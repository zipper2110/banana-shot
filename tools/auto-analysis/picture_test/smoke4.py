"""Picture test version 4 smoke: the baseline with the player rule (players) against the saved persons baseline, the
app copy against part B, and the pictures against the version 3 smoke."""
import json, sys
sys.path.insert(0, r'D:\bananashot-lab\ws\s5\a_pics'); import run
B = run.B
j = json.load(open(B + r'\jobs_miss_m1015.json')); j['pieces'] = [p for p in j['pieces'] if p['id'] == 'miss-m1015-003']
json.dump(j, open(B + r'\jobs_smoke_miss.json', 'w'))
steps = [('base', run.N, B + r'\jobs_smoke.json', B + r'\smoke_base4', '10'), ('basetoss', B + r'\jobs_smoke.json', B + r'\smoke_base4'),
         ('pics', run.N, B + r'\jobs_smoke_miss.json', B + r'\smoke_miss4', '1'), ('pics', run.N, B + r'\jobs_smoke.json', B + r'\smoke_pics4', '1,2,4', 'read2')]
for s in steps:
    rc = run.java('DeepPictureLabMain', *s, log=B + r'\smoke4.log')
    print(s[0], 'rc', rc, flush=True)
    if rc: sys.exit(rc)
